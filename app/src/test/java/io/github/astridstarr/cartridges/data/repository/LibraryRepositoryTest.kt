package io.github.astridstarr.cartridges.data.repository

import io.github.astridstarr.cartridges.data.local.GameDao
import io.github.astridstarr.cartridges.data.local.GameEntity
import io.github.astridstarr.cartridges.data.preferences.AppSettings
import io.github.astridstarr.cartridges.data.remote.MetadataGameResult
import io.github.astridstarr.cartridges.data.remote.MetadataOrchestrator
import io.github.astridstarr.cartridges.data.remote.MetadataSearchResult
import io.github.astridstarr.cartridges.data.remote.ProtonDbSummary
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.GameVideo
import io.github.astridstarr.cartridges.domain.model.HomeDiscoveryFeed
import io.github.astridstarr.cartridges.domain.model.HomeGameRef
import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef
import io.github.astridstarr.cartridges.domain.model.LibrarySort
import io.github.astridstarr.cartridges.domain.model.MetadataSource
import io.github.astridstarr.cartridges.domain.model.ProtonDbTier
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRepositoryTest {

    private fun game(
        id: String = "igdb:119133",
        title: String = "Elden Ring",
        igdbId: Long? = 119133L,
        steamAppId: Int? = 1245620,
        summary: String? = "Open world action RPG",
        coverUrl: String? = "https://images.igdb.com/cover.jpg",
        userStatus: GameStatus = GameStatus.BACKLOG,
        userRating: Float? = null,
        userNotes: String? = null,
        isPinned: Boolean = false,
        protonDbTier: ProtonDbTier? = null,
        protonDbUpdatedAt: Long? = null,
        timeToBeat: IgdbTimeToBeat? = null,
        userCompletionHours: Double? = null,
        addedAt: Long = 0L,
        updatedAt: Long = 0L
    ) = Game(
        id = id,
        title = title,
        igdbId = igdbId,
        steamAppId = steamAppId,
        summary = summary,
        coverUrl = coverUrl,
        userStatus = userStatus,
        userRating = userRating,
        userNotes = userNotes,
        isPinned = isPinned,
        protonDbTier = protonDbTier,
        protonDbUpdatedAt = protonDbUpdatedAt,
        timeToBeat = timeToBeat,
        userCompletionHours = userCompletionHours,
        addedAt = addedAt,
        updatedAt = updatedAt
    )

    private class TestHarness(
        var now: Long = 1_000L,
        cacheTtlMs: Long = LibraryRepository.DEFAULT_CACHE_TTL_MS
    ) {
        val dao = FakeGameDao()
        var searchCalls = 0
        var detailCalls = 0
        var homeCalls = 0
        var protonCalls = 0

        var onSearch: suspend (String, Int, Int) -> MetadataSearchResult = { _, _, _ ->
            MetadataSearchResult(
                games = emptyList(),
                source = MetadataSource.DEFAULT_PROXY
            )
        }
        var onDetail: suspend (Game) -> MetadataGameResult? = { null }
        var onHome: suspend (Int) -> HomeDiscoveryFeed = { HomeDiscoveryFeed() }
        var onProton: suspend (Int) -> ProtonDbSummary? = { null }

        val repository = LibraryRepository(
            gameDao = dao,
            metadataOrchestrator = MetadataOrchestrator(
                settingsProvider = { AppSettings() }
            ),
            clock = { now },
            cacheTtlMs = cacheTtlMs,
            metadataSearcher = { query, limit, offset, _ ->
                searchCalls++
                onSearch(query, limit, offset)
            },
            metadataDetailFetcher = { game ->
                detailCalls++
                onDetail(game)
            },
            homeDiscoveryFetcher = { limit ->
                homeCalls++
                onHome(limit)
            },
            protonDbFetcher = { steamAppId ->
                protonCalls++
                onProton(steamAppId)
            }
        )
    }

    @Test
    fun saveGamePersistsAllFieldsAndAssignsTimestamps(): Unit = runBlocking {
        val harness = TestHarness(now = 5_000L)
        val input = game(
            title = "  Elden Ring  ",
            userStatus = GameStatus.COMPLETED,
            userRating = 4.5f,
            userNotes = "  Great game  ",
            userCompletionHours = 82.5,
            isPinned = true
        )

        val saved = harness.repository.saveGame(input)

        assertEquals("Elden Ring", saved.title)
        assertEquals("Great game", saved.userNotes)
        assertEquals(4.5f, saved.userRating)
        assertEquals(82.5, saved.userCompletionHours!!, 0.001)
        assertEquals(5_000L, saved.addedAt)
        assertEquals(5_000L, saved.updatedAt)

        val fromDao = harness.repository.getGame("igdb:119133")
        assertNotNull(fromDao)
        assertEquals(saved, fromDao)
        assertTrue(harness.repository.isGameSaved("igdb:119133"))
    }

    @Test
    fun saveGamePreservesOriginalAddedAtAndNormalizesBlankNotes(): Unit = runBlocking {
        val harness = TestHarness(now = 9_000L)
        harness.repository.saveGame(game(addedAt = 100L, updatedAt = 200L))

        val updated = harness.repository.saveGame(
            game(userNotes = "   ", userStatus = GameStatus.COMPLETED)
        )

        assertEquals(100L, updated.addedAt)
        assertEquals(9_000L, updated.updatedAt)
        assertEquals(GameStatus.COMPLETED, updated.userStatus)
        assertNull(updated.userNotes)
    }

    @Test
    fun saveGameDerivesMissingUnifiedIdFromIdentifiers(): Unit = runBlocking {
        val harness = TestHarness()
        val igdbSaved = harness.repository.saveGame(
            Game(id = "", title = "IGDB Only", igdbId = 42L, steamAppId = null)
        )
        assertEquals("igdb:42", igdbSaved.id)
    }

    @Test
    fun saveGameRejectsBlankTitleAndMissingIdentifiers() {
        val harness = TestHarness()
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { harness.repository.saveGame(Game(id = "x", title = "  ")) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { harness.repository.saveGame(Game(id = "  ", title = "No ids")) }
        }
    }

    @Test
    fun ratingValidationEnforcesRangeAndHalfSteps(): Unit = runBlocking {
        val harness = TestHarness()
        harness.repository.saveGame(game())

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { harness.repository.saveGame(game(userRating = 4.3f)) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { harness.repository.saveGame(game(userRating = 0f)) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { harness.repository.saveGame(game(userRating = 5.5f)) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { harness.repository.saveGame(game(userRating = Float.NaN)) }
        }

        val rated = harness.repository.updateRating("igdb:119133", 5.0f)
        assertEquals(5.0f, rated?.userRating)
        val cleared = harness.repository.updateRating("igdb:119133", null)
        assertNull(cleared?.userRating)
    }

    @Test
    fun updateUserCompletionHoursPersistsClearsAndValidates(): Unit = runBlocking {
        val harness = TestHarness(now = 7_000L)
        harness.repository.saveGame(game(userStatus = GameStatus.COMPLETED))

        val updated = harness.repository.updateUserCompletionHours("igdb:119133", 64.5)!!
        assertEquals(64.5, updated.userCompletionHours!!, 0.001)
        assertEquals(7_000L, updated.updatedAt)

        val cleared = harness.repository.updateUserCompletionHours("igdb:119133", null)!!
        assertNull(cleared.userCompletionHours)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { harness.repository.updateUserCompletionHours("igdb:119133", 0.0) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { harness.repository.updateUserCompletionHours("igdb:119133", -3.0) }
        }
    }

    @Test
    fun addToLibrarySetsStatusAndPinAndPreservesUserDataOnReAdd(): Unit = runBlocking {
        val harness = TestHarness(now = 2_000L)
        val first = harness.repository.addToLibrary(
            game(),
            status = GameStatus.PLAYING,
            pinned = true
        )

        val rated = harness.repository.updateRating(first.id, 4.0f)!!
        val noted = harness.repository.updateNotes(first.id, "Personal note")!!
        assertEquals(4.0f, rated.userRating)
        assertEquals("Personal note", noted.userNotes)

        harness.now = 4_000L
        val reAdded = harness.repository.addToLibrary(
            game(title = "Elden Ring Refreshed", summary = "Updated summary"),
            status = GameStatus.COMPLETED,
            pinned = false
        )

        assertEquals(first.id, reAdded.id)
        assertEquals("Elden Ring Refreshed", reAdded.title)
        assertEquals("Updated summary", reAdded.summary)
        assertEquals(GameStatus.PLAYING, reAdded.userStatus)
        assertEquals(4.0f, reAdded.userRating)
        assertEquals("Personal note", reAdded.userNotes)
        assertTrue(reAdded.isPinned)
        assertEquals(1, harness.dao.getAll().size)
    }

    @Test
    fun addToLibraryCanPinExistingGameAndOptionallyEnrichProton(): Unit = runBlocking {
        val harness = TestHarness(now = 1_000L)
        harness.onProton = { ProtonDbSummary(1245620, ProtonDbTier.GOLD) }

        val saved = harness.repository.addToLibrary(
            game(),
            pinned = false,
            enrich = true
        )

        assertFalse(saved.isPinned)
        assertEquals(ProtonDbTier.GOLD, saved.protonDbTier)
        assertEquals(1_000L, saved.protonDbUpdatedAt)

        val pinned = harness.repository.addToLibrary(game(), pinned = true)
        assertTrue(pinned.isPinned)
        assertEquals(ProtonDbTier.GOLD, pinned.protonDbTier)
    }

    @Test
    fun libraryMutationsUpdateTimestampAndPreserveOtherUserData(): Unit = runBlocking {
        val harness = TestHarness(now = 10L)
        harness.repository.saveGame(
            game(
                userStatus = GameStatus.BACKLOG,
                userRating = 3.5f,
                userNotes = "Keep",
                isPinned = false,
                addedAt = 1L,
                updatedAt = 2L
            )
        )

        harness.now = 20L
        val statusUpdated = harness.repository.updateStatus("igdb:119133", GameStatus.PLAYING)!!
        assertEquals(GameStatus.PLAYING, statusUpdated.userStatus)
        assertEquals(20L, statusUpdated.updatedAt)

        harness.now = 30L
        val pinned = harness.repository.setPinned("igdb:119133", true)!!
        assertTrue(pinned.isPinned)

        harness.now = 40L
        val toggled = harness.repository.togglePinned("igdb:119133")!!
        assertFalse(toggled.isPinned)

        harness.now = 50L
        val noted = harness.repository.updateNotes("igdb:119133", "  Updated note  ")!!
        assertEquals("Updated note", noted.userNotes)
        assertNull(harness.repository.updateNotes("igdb:119133", null)?.userNotes)
    }

    @Test
    fun mutationsOnMissingGameReturnNullAndRemoveReportsDeletion(): Unit = runBlocking {
        val harness = TestHarness()

        assertNull(harness.repository.updateStatus("missing", GameStatus.PLAYING))
        assertNull(harness.repository.setPinned("missing", true))
        assertNull(harness.repository.togglePinned("missing"))
        assertNull(harness.repository.updateRating("missing", 4.0f))
        assertNull(harness.repository.updateNotes("missing", "note"))
        assertNull(harness.repository.updateUserCompletionHours("missing", 10.0))
        assertNull(harness.repository.enrichSavedGame("missing"))
        assertFalse(harness.repository.removeGame("missing"))
        assertNull(harness.repository.getGame("missing"))

        harness.repository.saveGame(game())
        assertTrue(harness.repository.removeGame("igdb:119133"))
        assertFalse(harness.repository.isGameSaved("igdb:119133"))
    }

    @Test
    fun observeLibraryFiltersAndSortsPinnedFirst(): Unit = runBlocking {
        val harness = TestHarness()
        harness.repository.saveGame(
            game(id = "igdb:1", title = "Zeta", userStatus = GameStatus.BACKLOG, userRating = 5f, addedAt = 100L)
        )
        harness.repository.saveGame(
            game(id = "igdb:2", title = "Alpha", userStatus = GameStatus.BACKLOG, isPinned = true, addedAt = 10L)
        )
        harness.repository.saveGame(
            game(id = "igdb:3", title = "Beta", userStatus = GameStatus.PLAYING, addedAt = 50L)
        )

        val sorted = harness.repository.observeLibrary(status = null, sort = LibrarySort.TITLE).first()
        assertEquals(listOf("igdb:2", "igdb:3", "igdb:1"), sorted.map { it.id })

        val backlog = harness.repository.observeLibrary(status = GameStatus.BACKLOG, sort = LibrarySort.RATING).first()
        assertEquals(listOf("igdb:2", "igdb:1"), backlog.map { it.id })

        assertEquals(listOf("igdb:2"), harness.repository.observePinnedGames().first().map { it.id })
        assertEquals(listOf("igdb:3"), harness.repository.observeGamesByStatus(GameStatus.PLAYING).first().map { it.id })
        assertEquals("Beta", harness.repository.observeGame("igdb:3").first()?.title)
    }

    @Test
    fun fetchHomeDiscoveryCachesWithTtlAndSupportsForceRefresh(): Unit = runBlocking {
        val harness = TestHarness(now = 1_000L, cacheTtlMs = 1_000L)
        harness.onHome = {
            HomeDiscoveryFeed(
                trending = listOf(HomeGameRef(id = 119133L, name = "Elden Ring")),
                generatedAtEpochSec = 100L
            )
        }

        val first = harness.repository.fetchHomeDiscovery()
        assertEquals(1, first.trending.size)
        assertEquals(1, harness.homeCalls)

        harness.now = 1_500L
        harness.repository.fetchHomeDiscovery()
        assertEquals(1, harness.homeCalls)

        harness.repository.fetchHomeDiscovery(forceRefresh = true)
        assertEquals(2, harness.homeCalls)

        harness.now = 3_000L
        harness.repository.fetchHomeDiscovery()
        assertEquals(3, harness.homeCalls)
    }

    @Test
    fun searchGamesCachesResultsWithTtlAndSupportsForceRefresh(): Unit = runBlocking {
        val harness = TestHarness(now = 1_000L, cacheTtlMs = 1_000L)
        harness.onSearch = { _, _, _ ->
            MetadataSearchResult(
                games = listOf(game(id = "igdb:119133", title = "Elden Ring")),
                source = MetadataSource.DEFAULT_PROXY
            )
        }

        val first = harness.repository.searchGames("  Elden Ring  ", limit = 20, offset = 0)
        assertEquals(1, first.games.size)
        assertEquals(1, harness.searchCalls)

        harness.now = 1_500L
        assertEquals(first, harness.repository.searchGames("elden ring", limit = 20, offset = 0))
        assertEquals(1, harness.searchCalls)

        harness.now = 2_001L
        harness.repository.searchGames("Elden Ring", limit = 20, offset = 0)
        assertEquals(2, harness.searchCalls)

        harness.repository.searchGames("Elden Ring", limit = 20, offset = 0, forceRefresh = true)
        assertEquals(3, harness.searchCalls)
    }

    @Test
    fun getGameDetailByIgdbIdAllowsViewingUnsavedGames(): Unit = runBlocking {
        val harness = TestHarness()
        harness.onDetail = { seed ->
            MetadataGameResult(
                game = seed.copy(title = "Elden Ring", summary = "Detailed summary"),
                source = MetadataSource.DEFAULT_PROXY
            )
        }

        val detail = harness.repository.getGameDetailByIgdbId(119133L)

        assertNotNull(detail)
        assertEquals("Elden Ring", detail!!.title)
        assertEquals("Detailed summary", detail.summary)
        assertNull(harness.repository.getGame("igdb:119133"))
    }

    @Test
    fun fetchGameDetailsMergesRemoteMetadataWithSavedUserData(): Unit = runBlocking {
        val harness = TestHarness(now = 1_000L)
        val saved = harness.repository.addToLibrary(
            game(
                id = "igdb:119133",
                title = "ELDEN RING",
                summary = "Old summary",
                coverUrl = null,
                userStatus = GameStatus.COMPLETED,
                userRating = 4.5f,
                userNotes = "My notes",
                isPinned = true,
                protonDbTier = ProtonDbTier.GOLD,
                protonDbUpdatedAt = 500L,
                userCompletionHours = 99.0,
                addedAt = 100L,
                updatedAt = 200L
            ),
            status = GameStatus.COMPLETED,
            pinned = true
        )

        val remote = game(
            id = "igdb:119133",
            title = "Elden Ring",
            summary = "Fresh summary",
            coverUrl = "https://images.igdb.com/fresh.jpg",
            timeToBeat = IgdbTimeToBeat(normallySeconds = 360_000),
            protonDbTier = ProtonDbTier.PLATINUM,
            protonDbUpdatedAt = 999L
        )
        harness.onDetail = {
            MetadataGameResult(game = remote, source = MetadataSource.DEFAULT_PROXY)
        }

        val result = harness.repository.fetchGameDetails(saved)!!
        val merged = result.game
        assertEquals("Elden Ring", merged.title)
        assertEquals("Fresh summary", merged.summary)
        assertEquals(GameStatus.COMPLETED, merged.userStatus)
        assertEquals(4.5f, merged.userRating)
        assertEquals("My notes", merged.userNotes)
        assertEquals(99.0, merged.userCompletionHours!!, 0.001)
        assertEquals(360_000, merged.timeToBeat?.normallySeconds)
        assertTrue(merged.isPinned)
        assertEquals(ProtonDbTier.GOLD, merged.protonDbTier)
        assertEquals(500L, merged.protonDbUpdatedAt)
    }

    @Test
    fun enrichGameAppliesProtonDbAndSwallowsFailures(): Unit = runBlocking {
        val harness = TestHarness(now = 6_000L)
        val saved = harness.repository.addToLibrary(game())
        harness.onProton = { steamAppId ->
            ProtonDbSummary(steamAppId = steamAppId, tier = ProtonDbTier.PLATINUM)
        }

        val enriched = harness.repository.enrichSavedGame(saved.id)!!
        assertEquals(ProtonDbTier.PLATINUM, enriched.protonDbTier)
        assertEquals(6_000L, enriched.protonDbUpdatedAt)
        assertEquals(1, harness.protonCalls)

        harness.onProton = { throw IOException("proton offline") }
        val afterFailure = harness.repository.enrichSavedGame(saved.id)!!
        assertEquals(ProtonDbTier.PLATINUM, afterFailure.protonDbTier)
    }

    @Test
    fun enrichGameSkipsProtonWithoutSteamAppId(): Unit = runBlocking {
        val harness = TestHarness(now = 4_000L)
        val input = game(id = "igdb:7", igdbId = 7L, steamAppId = null, title = "Console Only")

        val enriched = harness.repository.enrichGame(input)

        assertNull(enriched.protonDbTier)
        assertEquals(0, harness.protonCalls)
    }

    @Test
    fun enrichGamePropagatesCancellation() {
        val harness = TestHarness()
        runBlocking { harness.repository.saveGame(game()) }
        harness.onProton = { throw CancellationException("cancelled") }

        assertThrows(CancellationException::class.java) {
            runBlocking { harness.repository.enrichSavedGame("igdb:119133") }
        }
    }

    @Test
    fun clearCachesForcesFreshSearchHomeAndDetailLookups(): Unit = runBlocking {
        val harness = TestHarness(now = 1_000L, cacheTtlMs = 60_000L)
        harness.onSearch = { _, _, _ ->
            MetadataSearchResult(listOf(game()), MetadataSource.DEFAULT_PROXY)
        }
        harness.onHome = {
            HomeDiscoveryFeed(trending = listOf(HomeGameRef(id = 119133L, name = "Elden Ring")))
        }
        harness.onDetail = { seed ->
            MetadataGameResult(seed, MetadataSource.DEFAULT_PROXY)
        }

        harness.repository.searchGames("Elden Ring")
        harness.repository.fetchHomeDiscovery()
        harness.repository.fetchGameDetails(game())
        assertEquals(1, harness.searchCalls)
        assertEquals(1, harness.homeCalls)
        assertEquals(1, harness.detailCalls)

        harness.repository.clearCaches()

        harness.repository.searchGames("Elden Ring")
        harness.repository.fetchHomeDiscovery()
        harness.repository.fetchGameDetails(game())
        assertEquals(2, harness.searchCalls)
        assertEquals(2, harness.homeCalls)
        assertEquals(2, harness.detailCalls)
    }

    @Test
    fun enrichSavedGameReturnsLatestRowAfterConcurrentEditAndCachesProtonMisses(): Unit = runBlocking {
        val harness = TestHarness(now = 1_000L, cacheTtlMs = 60_000L)
        harness.repository.saveGame(game(id = "igdb:119133", isPinned = false))
        harness.onProton = { steamAppId ->
            // Simulate a concurrent user edit happening while ProtonDB fetch is in flight.
            harness.dao.updatePinned("igdb:119133", true, 1_500L)
            ProtonDbSummary(steamAppId, ProtonDbTier.PLATINUM)
        }

        val fresh = harness.repository.enrichSavedGame("igdb:119133")!!
        assertTrue(fresh.isPinned)
        assertEquals(ProtonDbTier.PLATINUM, fresh.protonDbTier)

        // Negative cache avoids repeated calls for games with no ProtonDB report within TTL.
        harness.repository.saveGame(game(id = "igdb:2", steamAppId = 999999))
        harness.protonCalls = 0
        harness.onProton = { null }
        harness.repository.enrichSavedGame("igdb:2")
        harness.repository.enrichSavedGame("igdb:2")
        assertEquals(1, harness.protonCalls)

        harness.now = 70_000L
        harness.repository.enrichSavedGame("igdb:2")
        assertEquals(2, harness.protonCalls)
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
