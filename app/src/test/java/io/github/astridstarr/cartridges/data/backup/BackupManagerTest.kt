package io.github.astridstarr.cartridges.data.backup

import io.github.astridstarr.cartridges.data.local.GameDao
import io.github.astridstarr.cartridges.data.local.GameEntity
import io.github.astridstarr.cartridges.data.preferences.AppSettings
import io.github.astridstarr.cartridges.data.remote.MetadataOrchestrator
import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.GameVideo
import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.ProtonDbTier
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupManagerTest {

    private fun game(
        id: String,
        title: String,
        igdbId: Long? = null,
        steamAppId: Int? = null,
        summary: String? = null,
        userStatus: GameStatus = GameStatus.BACKLOG,
        userRating: Float? = null,
        userNotes: String? = null,
        isPinned: Boolean = false,
        protonDbTier: ProtonDbTier? = null,
        protonDbUpdatedAt: Long? = null,
        timeToBeat: IgdbTimeToBeat? = null,
        relatedGames: List<RelatedGameRef> = emptyList(),
        similarGames: List<RelatedGameRef> = emptyList(),
        userCompletionHours: Double? = null,
        addedAt: Long = 100L,
        updatedAt: Long = 100L
    ) = Game(
        id = id,
        title = title,
        igdbId = igdbId,
        steamAppId = steamAppId,
        summary = summary,
        userStatus = userStatus,
        userRating = userRating,
        userNotes = userNotes,
        isPinned = isPinned,
        protonDbTier = protonDbTier,
        protonDbUpdatedAt = protonDbUpdatedAt,
        timeToBeat = timeToBeat,
        relatedGames = relatedGames,
        similarGames = similarGames,
        userCompletionHours = userCompletionHours,
        addedAt = addedAt,
        updatedAt = updatedAt
    )

    private class Harness(startNow: Long = 1_000L) {
        var now: Long = startNow
        val dao = FakeGameDao()
        val repository = LibraryRepository(
            gameDao = dao,
            metadataOrchestrator = MetadataOrchestrator(
                settingsProvider = { AppSettings() }
            ),
            clock = { now }
        )
        val serializer = BackupSerializer()
        val manager = BackupManager(
            repository = repository,
            serializer = serializer,
            clock = { now }
        )
    }

    @Test
    fun exportBackup_serializesAllStoredGamesWithClockTimestamp(): Unit = runBlocking {
        val harness = Harness(startNow = 9_500L)
        val pinnedGame = Game(
            id = "igdb:119133",
            title = "Elden Ring",
            igdbId = 119133L,
            steamAppId = 1245620,
            summary = "Open-world action RPG",
            coverUrl = "https://images.igdb.com/cover.jpg",
            screenshotUrls = listOf("https://img/1.jpg"),
            releaseYear = 2022,
            genres = listOf("RPG"),
            platforms = listOf("PC"),
            developers = listOf("FromSoftware"),
            publishers = listOf("Bandai Namco"),
            igdbRating = 94.5f,
            protonDbTier = ProtonDbTier.PLATINUM,
            protonDbUpdatedAt = 900L,
            userStatus = GameStatus.COMPLETED,
            userRating = 4.5f,
            userNotes = "Pinned favourite",
            isPinned = true,
            timeToBeat = IgdbTimeToBeat(hastilySeconds = 180_000, normallySeconds = 360_000),
            relatedGames = listOf(RelatedGameRef(id = 250001L, name = "DLC", relation = "expansion")),
            similarGames = listOf(RelatedGameRef(id = 11133L, name = "Dark Souls III", relation = "similar")),
            userCompletionHours = 95.5,
            addedAt = 200L,
            updatedAt = 800L
        )
        val backlogGame = game(
            id = "igdb:10",
            title = "Counter-Strike",
            igdbId = 10L,
            steamAppId = 10,
            userStatus = GameStatus.BACKLOG,
            addedAt = 100L,
            updatedAt = 150L
        )
        harness.repository.saveGame(pinnedGame)
        harness.repository.saveGame(backlogGame)

        harness.now = 9_500L
        val raw = harness.manager.exportBackup()

        val result = harness.serializer.parse(raw)
        assertTrue(result is BackupParseResult.Success)
        val document = (result as BackupParseResult.Success).document
        assertEquals(BackupSerializer.CURRENT_SCHEMA_VERSION, document.schemaVersion)
        assertEquals(9_500L, document.exportedAt)
        val exportedById = document.toGames().associateBy { it.id }
        assertEquals(pinnedGame, exportedById["igdb:119133"])
        assertEquals(backlogGame, exportedById["igdb:10"])
        assertTrue(raw.contains("\"userCompletionHours\": 95.5"))
        assertTrue(raw.contains("\"isPinned\": true"))
    }

    @Test
    fun replaceImport_restoresFullLibraryLosslessly(): Unit = runBlocking {
        val source = Harness()
        val imported = Game(
            id = "igdb:119133",
            title = "Elden Ring",
            igdbId = 119133L,
            steamAppId = 1245620,
            summary = "Open-world action RPG",
            coverUrl = "https://images.igdb.com/cover.jpg",
            screenshotUrls = listOf("https://img/1.jpg", "https://img/2.jpg"),
            releaseYear = 2022,
            genres = listOf("RPG", "Adventure"),
            platforms = listOf("PC", "PlayStation 5"),
            developers = listOf("FromSoftware"),
            publishers = listOf("Bandai Namco"),
            igdbRating = 94.5f,
            protonDbTier = ProtonDbTier.PLATINUM,
            protonDbUpdatedAt = 900L,
            userStatus = GameStatus.COMPLETED,
            userRating = 4.5f,
            userNotes = "Finished all bosses",
            isPinned = true,
            timeToBeat = IgdbTimeToBeat(normallySeconds = 360_000, count = 12),
            userCompletionHours = 110.0,
            addedAt = 200L,
            updatedAt = 800L
        )
        source.repository.saveGame(imported)
        val raw = source.manager.exportBackup()

        val target = Harness()
        val result = target.manager.importBackup(raw, BackupImportMode.REPLACE)

        assertTrue(result is BackupImportResult.Success)
        val summary = (result as BackupImportResult.Success).summary
        assertEquals(BackupImportMode.REPLACE, summary.mode)
        assertEquals(1, summary.addedCount)
        assertEquals(0, summary.updatedCount)
        assertEquals(0, summary.skippedCount)
        assertEquals(0, summary.removedCount)
        assertEquals(1, summary.totalGames)
        assertEquals(imported, target.repository.getGame("igdb:119133"))
        assertTrue(target.repository.getGame("igdb:119133")!!.isPinned)
        assertEquals(110.0, target.repository.getGame("igdb:119133")!!.userCompletionHours!!, 0.001)
    }

    @Test
    fun mergeImport_addsNewUpdatesNewerSkipsOlderAndKeepsLocalOnly(): Unit = runBlocking {
        val harness = Harness()
        val localA = game(
            id = "igdb:1",
            title = "A local old",
            userStatus = GameStatus.BACKLOG,
            addedAt = 100L,
            updatedAt = 100L
        )
        val localB = game(
            id = "igdb:2",
            title = "B local newer",
            isPinned = true,
            userCompletionHours = 40.0,
            addedAt = 150L,
            updatedAt = 300L
        )
        val localC = game(
            id = "igdb:3",
            title = "C local only",
            addedAt = 120L,
            updatedAt = 150L
        )
        harness.repository.saveGame(localA)
        harness.repository.saveGame(localB)
        harness.repository.saveGame(localC)

        val incomingA = game(
            id = "igdb:1",
            title = "A backup newer",
            userStatus = GameStatus.COMPLETED,
            userRating = 5f,
            addedAt = 100L,
            updatedAt = 200L
        )
        val incomingB = game(
            id = "igdb:2",
            title = "B backup older",
            addedAt = 150L,
            updatedAt = 200L
        )
        val incomingD = game(
            id = "igdb:4",
            title = "D new from backup",
            isPinned = true,
            userCompletionHours = 12.5,
            addedAt = 250L,
            updatedAt = 260L
        )
        val raw = harness.serializer.serialize(
            listOf(incomingA, incomingB, incomingD),
            exportedAt = 500L
        )

        val result = harness.manager.importBackup(raw, BackupImportMode.MERGE)

        assertTrue(result is BackupImportResult.Success)
        val summary = (result as BackupImportResult.Success).summary
        assertEquals(BackupImportMode.MERGE, summary.mode)
        assertEquals(1, summary.addedCount)
        assertEquals(1, summary.updatedCount)
        assertEquals(1, summary.skippedCount)
        assertEquals(0, summary.removedCount)
        assertEquals(4, summary.totalGames)

        assertEquals(incomingA, harness.repository.getGame("igdb:1"))
        assertEquals(localB, harness.repository.getGame("igdb:2"))
        assertEquals(localC, harness.repository.getGame("igdb:3"))
        assertEquals(incomingD, harness.repository.getGame("igdb:4"))
        assertTrue(harness.repository.getGame("igdb:4")!!.isPinned)
        assertEquals(12.5, harness.repository.getGame("igdb:4")!!.userCompletionHours!!, 0.001)
    }

    @Test
    fun mergeImport_tieOnUpdatedAtPrefersBackupEntry(): Unit = runBlocking {
        val harness = Harness()
        harness.repository.saveGame(
            game(
                id = "igdb:1",
                title = "Local",
                userStatus = GameStatus.BACKLOG,
                updatedAt = 200L
            )
        )
        val incoming = game(
            id = "igdb:1",
            title = "Backup",
            userStatus = GameStatus.DROPPED,
            updatedAt = 200L
        )
        val raw = harness.serializer.serialize(listOf(incoming), exportedAt = 300L)

        val result = harness.manager.importBackup(raw, BackupImportMode.MERGE)

        assertTrue(result is BackupImportResult.Success)
        val summary = (result as BackupImportResult.Success).summary
        assertEquals(0, summary.addedCount)
        assertEquals(1, summary.updatedCount)
        assertEquals(0, summary.skippedCount)
        assertEquals(incoming, harness.repository.getGame("igdb:1"))
    }

    @Test
    fun replaceImport_clearsExistingGamesBeforeRestoringBackup(): Unit = runBlocking {
        val harness = Harness()
        val oldA = game(id = "igdb:1", title = "Old A", updatedAt = 100L)
        val oldB = game(id = "igdb:2", title = "Old B", updatedAt = 110L)
        val oldC = game(id = "igdb:3", title = "Old C", updatedAt = 120L)
        harness.repository.saveGame(oldA)
        harness.repository.saveGame(oldB)
        harness.repository.saveGame(oldC)

        val replacementA = game(
            id = "igdb:1",
            title = "Replacement A",
            userStatus = GameStatus.COMPLETED,
            isPinned = true,
            updatedAt = 500L
        )
        val replacementX = game(
            id = "igdb:9",
            title = "Replacement X",
            userCompletionHours = 8.0,
            updatedAt = 510L
        )
        val raw = harness.serializer.serialize(
            listOf(replacementA, replacementX),
            exportedAt = 1_000L
        )

        val result = harness.manager.importBackup(raw, BackupImportMode.REPLACE)

        assertTrue(result is BackupImportResult.Success)
        val summary = (result as BackupImportResult.Success).summary
        assertEquals(BackupImportMode.REPLACE, summary.mode)
        assertEquals(2, summary.addedCount)
        assertEquals(0, summary.updatedCount)
        assertEquals(0, summary.skippedCount)
        assertEquals(3, summary.removedCount)
        assertEquals(2, summary.totalGames)
        val all = harness.repository.getAllGames().associateBy { it.id }
        assertEquals(setOf("igdb:1", "igdb:9"), all.keys)
        assertEquals(replacementA, all["igdb:1"])
        assertEquals(replacementX, all["igdb:9"])
        assertNull(harness.repository.getGame("igdb:2"))
        assertNull(harness.repository.getGame("igdb:3"))
    }

    @Test
    fun replaceImport_emptyBackupClearsLibrary(): Unit = runBlocking {
        val harness = Harness()
        harness.repository.saveGame(game(id = "igdb:1", title = "Existing"))
        val raw = harness.serializer.serialize(emptyList(), exportedAt = 10L)

        val result = harness.manager.importBackup(raw, BackupImportMode.REPLACE)

        assertTrue(result is BackupImportResult.Success)
        val summary = (result as BackupImportResult.Success).summary
        assertEquals(0, summary.addedCount)
        assertEquals(1, summary.removedCount)
        assertEquals(0, summary.totalGames)
        assertTrue(harness.repository.getAllGames().isEmpty())
    }

    @Test
    fun invalidBackup_returnsFailureAndLeavesLibraryUntouched(): Unit = runBlocking {
        val harness = Harness()
        val existing = game(id = "igdb:1", title = "Keep Me", isPinned = true)
        harness.repository.saveGame(existing)

        val malformed = harness.manager.importBackup("{broken", BackupImportMode.REPLACE)
        val unsupported = harness.manager.importBackup(
            """{"schemaVersion":99,"exportedAt":1,"games":[]}""",
            BackupImportMode.REPLACE
        )

        assertTrue(malformed is BackupImportResult.Failure)
        assertTrue(unsupported is BackupImportResult.Failure)
        assertEquals(listOf(existing), harness.repository.getAllGames())
    }

    @Test
    fun exportEmptyLibrary_producesValidEmptyBackup(): Unit = runBlocking {
        val harness = Harness(startNow = 77L)

        val raw = harness.manager.exportBackup()

        val result = harness.serializer.parse(raw)
        assertTrue(result is BackupParseResult.Success)
        val document = (result as BackupParseResult.Success).document
        assertEquals(77L, document.exportedAt)
        assertTrue(document.games.isEmpty())
    }

    private class FakeGameDao : GameDao {
        private val state = MutableStateFlow(emptyMap<String, GameEntity>())

        override fun observeAll(): Flow<List<GameEntity>> =
            state.map { map -> sorted(map.values) }

        override fun observeIds(): Flow<List<String>> =
            state.map { map -> map.keys.toList() }

        override suspend fun getAll(): List<GameEntity> = sorted(state.value.values)

        override suspend fun getById(id: String): GameEntity? = state.value[id]

        override fun observeById(id: String): Flow<GameEntity?> =
            state.map { map -> map[id] }

        override fun observeByStatus(status: GameStatus): Flow<List<GameEntity>> =
            state.map { map ->
                sorted(map.values.filter { it.userStatus == status })
            }

        override fun observePinned(): Flow<List<GameEntity>> =
            state.map { map ->
                map.values
                    .filter { it.isPinned }
                    .sortedByDescending { it.updatedAt }
            }

        override suspend fun upsert(game: GameEntity) {
            state.update { current -> current + (game.id to game) }
        }

        override suspend fun upsertAll(games: List<GameEntity>) {
            state.update { current ->
                current + games.associateBy { it.id }
            }
        }

        override suspend fun delete(game: GameEntity) {
            state.update { current -> current - game.id }
        }

        override suspend fun deleteById(id: String): Int {
            var removed = 0
            state.update { current ->
                if (id in current) {
                    removed = 1
                    current - id
                } else {
                    current
                }
            }
            return removed
        }

        override suspend fun deleteAll() {
            state.value = emptyMap()
        }

        override suspend fun updatePinned(id: String, isPinned: Boolean, updatedAt: Long): Int {
            var count = 0
            state.update { current ->
                val existing = current[id] ?: return@update current
                count = 1
                current + (id to existing.copy(isPinned = isPinned, updatedAt = updatedAt))
            }
            return count
        }

        override suspend fun togglePinned(id: String, updatedAt: Long): Int {
            var count = 0
            state.update { current ->
                val existing = current[id] ?: return@update current
                count = 1
                current + (id to existing.copy(isPinned = !existing.isPinned, updatedAt = updatedAt))
            }
            return count
        }

        override suspend fun updateStatus(
            id: String,
            status: GameStatus,
            updatedAt: Long
        ): Int {
            var count = 0
            state.update { current ->
                val existing = current[id] ?: return@update current
                count = 1
                current + (id to existing.copy(userStatus = status, updatedAt = updatedAt))
            }
            return count
        }

        override suspend fun updateRating(id: String, rating: Float?, updatedAt: Long): Int {
            var count = 0
            state.update { current ->
                val existing = current[id] ?: return@update current
                count = 1
                current + (id to existing.copy(userRating = rating, updatedAt = updatedAt))
            }
            return count
        }

        override suspend fun updateNotes(id: String, notes: String?, updatedAt: Long): Int {
            var count = 0
            state.update { current ->
                val existing = current[id] ?: return@update current
                count = 1
                current + (id to existing.copy(userNotes = notes, updatedAt = updatedAt))
            }
            return count
        }

        override suspend fun updateCompletionHours(id: String, hours: Double?, updatedAt: Long): Int {
            var count = 0
            state.update { current ->
                val existing = current[id] ?: return@update current
                count = 1
                current + (id to existing.copy(userCompletionHours = hours, updatedAt = updatedAt))
            }
            return count
        }

        override suspend fun updateProtonDb(id: String, tier: ProtonDbTier, updatedAt: Long): Int {
            var count = 0
            state.update { current ->
                val existing = current[id] ?: return@update current
                count = 1
                current + (id to existing.copy(protonDbTier = tier, protonDbUpdatedAt = updatedAt))
            }
            return count
        }

        override suspend fun updateMetadata(
            id: String,
            title: String,
            igdbId: Long?,
            steamAppId: Int?,
            summary: String?,
            coverUrl: String?,
            igdbUrl: String?,
            screenshotUrls: List<String>,
        videos: List<GameVideo>,
            releaseYear: Int?,
            releaseDateEpochSec: Long?,
            genres: List<String>,
            platforms: List<String>,
            developers: List<String>,
            publishers: List<String>,
            igdbRating: Float?,
            protonDbTier: ProtonDbTier?,
            protonDbUpdatedAt: Long?,
            timeToBeat: IgdbTimeToBeat?,
            relatedGames: List<RelatedGameRef>,
            similarGames: List<RelatedGameRef>
        ): Int {
            var count = 0
            state.update { current ->
                val existing = current[id] ?: return@update current
                count = 1
                current + (
                    id to existing.copy(
                        title = title,
                        igdbId = igdbId,
                        steamAppId = steamAppId,
                        summary = summary,
                        coverUrl = coverUrl,
                        igdbUrl = igdbUrl,
                        screenshotUrls = screenshotUrls,
                        releaseYear = releaseYear,
                        releaseDateEpochSec = releaseDateEpochSec,
                        genres = genres,
                        platforms = platforms,
                        developers = developers,
                        publishers = publishers,
                        igdbRating = igdbRating,
                        protonDbTier = protonDbTier,
                        protonDbUpdatedAt = protonDbUpdatedAt,
                        timeToBeat = timeToBeat,
                        relatedGames = relatedGames,
                        similarGames = similarGames
                    )
                )
            }
            return count
        }

        private fun sorted(entities: Collection<GameEntity>): List<GameEntity> =
            entities.sortedWith(
                compareByDescending<GameEntity> { it.isPinned }
                    .thenByDescending { it.updatedAt }
                    .thenBy { it.id }
            )
    }
}
