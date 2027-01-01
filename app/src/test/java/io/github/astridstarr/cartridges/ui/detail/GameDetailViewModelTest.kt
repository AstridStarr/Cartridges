package io.github.astridstarr.cartridges.ui.detail

import io.github.astridstarr.cartridges.ui.components.UiText
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import io.github.astridstarr.cartridges.R
import androidx.datastore.preferences.core.emptyPreferences
import io.github.astridstarr.cartridges.data.local.GameDao
import io.github.astridstarr.cartridges.data.local.GameEntity
import io.github.astridstarr.cartridges.data.preferences.AppPreferences
import io.github.astridstarr.cartridges.data.preferences.AppSettings
import io.github.astridstarr.cartridges.data.remote.MetadataGameResult
import io.github.astridstarr.cartridges.data.remote.MetadataOrchestrator
import io.github.astridstarr.cartridges.data.remote.MetadataSearchResult
import io.github.astridstarr.cartridges.data.remote.ProtonDbSummary
import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.GameVideo
import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef
import io.github.astridstarr.cartridges.domain.model.MetadataSource
import io.github.astridstarr.cartridges.domain.model.ProtonDbTier
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class GameDetailViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class TestSetup {
        val dao = FakeGameDao()
        var now: Long = 1_000L
        var onSearch: suspend (String, Int, Int) -> MetadataSearchResult = { _, _, _ ->
            MetadataSearchResult(emptyList(), MetadataSource.DEFAULT_PROXY)
        }
        var onDetail: suspend (Game) -> MetadataGameResult? = { null }
        var onProton: suspend (Int) -> ProtonDbSummary? = { null }

        val repository = LibraryRepository(
            gameDao = dao,
            metadataOrchestrator = MetadataOrchestrator(
                settingsProvider = { AppSettings() }
            ),
            clock = { now },
            metadataSearcher = { query, limit, offset, _ -> onSearch(query, limit, offset) },
            metadataDetailFetcher = { game -> onDetail(game) },
            protonDbFetcher = { steamAppId -> onProton(steamAppId) }
        )

        suspend fun seed(vararg games: Game) {
            games.forEach { repository.saveGame(it) }
        }
    }

    private fun game(
        id: String = "igdb:1",
        title: String = "Elden Ring",
        igdbId: Long? = 1L,
        steamAppId: Int? = 1245620,
        summary: String? = "Open world action RPG",
        coverUrl: String? = "https://images.example/cover.jpg",
        screenshots: List<String> = listOf("https://images.example/shot1.jpg"),
        igdbRating: Float? = 96f,
        protonDbTier: ProtonDbTier? = null,
        timeToBeat: IgdbTimeToBeat? = null,
        userCompletionHours: Double? = null,
        userStatus: GameStatus = GameStatus.BACKLOG,
        userRating: Float? = null,
        userNotes: String? = null,
        isPinned: Boolean = false
    ) = Game(
        id = id,
        title = title,
        igdbId = igdbId,
        steamAppId = steamAppId,
        summary = summary,
        coverUrl = coverUrl,
        screenshotUrls = screenshots,
        igdbRating = igdbRating,
        protonDbTier = protonDbTier,
        timeToBeat = timeToBeat,
        userCompletionHours = userCompletionHours,
        userStatus = userStatus,
        userRating = userRating,
        userNotes = userNotes,
        isPinned = isPinned
    )

    private fun viewModel(
        setup: TestSetup,
        gameId: String = "igdb:1",
        preferences: AppPreferences? = null
    ) = GameDetailViewModel(setup.repository, gameId, preferences)

    private fun preferences(): AppPreferences = AppPreferences(
        InMemoryPreferencesDataStore(),
        ioDispatcher = mainDispatcherRule.testDispatcher
    )

    private class InMemoryPreferencesDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow<Preferences>(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(
            transform: suspend (t: Preferences) -> Preferences
        ): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }
    }

    @Test
    fun cachedSavedPreviewInitializesSavedStateAndDraftsBeforeLoad() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.seed(
                game(
                    userStatus = GameStatus.PLAYING,
                    userNotes = "Saved note",
                    userCompletionHours = 12.5
                )
            )
            setup.repository.observeLibrary().first()

            val viewModel = viewModel(setup)
            val initial = viewModel.uiState.value

            assertFalse(initial.isLoading)
            assertTrue(initial.isSaved)
            assertEquals("Saved note", initial.notesDraft)
            assertEquals("12.5", initial.completionHoursDraft)
            assertEquals(GameStatus.PLAYING, initial.game?.userStatus)
            assertFalse(initial.notesDirty)
            assertFalse(initial.completionHoursDirty)

            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.isSaved)
        }

    @Test
    fun loadsSavedGameWithFullMetadataAndUserState() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup()
        setup.seed(
            game(
                protonDbTier = ProtonDbTier.GOLD,
                timeToBeat = IgdbTimeToBeat(hastilySeconds = 180_000, normallySeconds = 360_000),
                userCompletionHours = 85.5,
                userStatus = GameStatus.COMPLETED,
                userRating = 4.5f,
                userNotes = "Loving it",
                isPinned = true
            )
        )
        val viewModel = viewModel(setup)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertNull(state.errorMessage)
        assertTrue(state.isSaved)
        assertTrue(state.hasScreenshots)
        assertTrue(state.hasTimeToBeat)
        val loaded = state.game
        assertNotNull(loaded)
        assertEquals("Elden Ring", loaded!!.title)
        assertEquals(96f, loaded.igdbRating)
        assertEquals(ProtonDbTier.GOLD, loaded.protonDbTier)
        assertEquals(GameStatus.COMPLETED, loaded.userStatus)
        assertEquals(4.5f, loaded.userRating)
        assertEquals("85.5", state.completionHoursDraft)
        assertTrue(loaded.isPinned)
        assertEquals("Loving it", state.notesDraft)
        assertFalse(state.notesDirty)
    }

    @Test
    fun missingGameReportsLoadErrorAndRetryCanRecover() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup()
        val viewModel = viewModel(setup)
        advanceUntilIdle()

        val failed = viewModel.uiState.value
        assertFalse(failed.isLoading)
        assertNull(failed.game)
        assertNotNull(failed.errorMessage)

        setup.onDetail = { MetadataGameResult(it.copy(title = "Recovered"), MetadataSource.DEFAULT_PROXY) }
        viewModel.retryLoad()
        advanceUntilIdle()

        val recovered = viewModel.uiState.value
        assertFalse(recovered.isLoading)
        assertNull(recovered.errorMessage)
        assertEquals("Recovered", recovered.game?.title)
        assertFalse(recovered.isSaved)
    }

    @Test
    fun unsavedPreviewCanBeAddedToLibrary() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup()
        setup.onDetail = { requested ->
            MetadataGameResult(
                requested.copy(
                    title = "Elden Ring",
                    summary = "Full description",
                    screenshotUrls = listOf("s1"),
                    igdbRating = 95f
                ),
                MetadataSource.DEFAULT_PROXY
            )
        }
        val viewModel = viewModel(setup, "igdb:119133")
        advanceUntilIdle()

        val previewState = viewModel.uiState.value
        assertFalse(previewState.isSaved)
        assertEquals("Full description", previewState.game?.summary)

        viewModel.updateStatus(GameStatus.PLAYING)
        advanceUntilIdle()
        assertNull(setup.repository.getGame("igdb:119133"))
        assertNotNull(viewModel.message.value)
        viewModel.consumeMessage()

        viewModel.addToLibrary()
        advanceUntilIdle()

        val savedState = viewModel.uiState.value
        assertTrue(savedState.isSaved)
        val persisted = setup.repository.getGame("igdb:119133")
        assertNotNull(persisted)
        assertEquals("Full description", persisted!!.summary)
        assertEquals(GameStatus.BACKLOG, persisted.userStatus)
        assertNull(viewModel.message.value)
    }

    @Test
    fun addToLibraryHonorsCustomStatusAndPersistsDefault() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            val prefs = preferences()
            setup.onDetail = { requested ->
                MetadataGameResult(requested.copy(title = "Hades"), MetadataSource.DEFAULT_PROXY)
            }
            val viewModel = viewModel(setup, "igdb:2", prefs)
            advanceUntilIdle()

            viewModel.addToLibrary(GameStatus.PLAYING, setAsDefault = true)
            advanceUntilIdle()

            val persisted = setup.repository.getGame("igdb:2")
            assertNotNull(persisted)
            assertEquals(GameStatus.PLAYING, persisted!!.userStatus)
            assertEquals(GameStatus.PLAYING, prefs.getSettings().defaultAddStatus)
            assertEquals(GameStatus.PLAYING, viewModel.defaultAddStatus.first { it != null })
            assertNull(viewModel.message.value)
            advanceTimeBy(5_001)
            advanceUntilIdle()
        }

    @Test
    fun hasUserDataOnlyCountsRatingNotesOrCompletionHours() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.seed(
                game(
                    userStatus = GameStatus.PLAYING,
                    isPinned = true
                )
            )
            val viewModel = viewModel(setup)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.hasUserData)
            assertEquals(GameStatus.PLAYING, viewModel.uiState.value.game?.userStatus)
            assertTrue(viewModel.uiState.value.game!!.isPinned)

            viewModel.updateRating(3.5f)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.hasUserData)
        }

    @Test
    fun savedGameWithBlankIgdbUrlBackfillsSilently() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.seed(
                game().copy(
                    developers = listOf("FromSoftware"),
                    igdbUrl = null
                )
            )
            val canonicalUrl = "https://www.igdb.com/games/elden-ring"
            setup.onDetail = { requested ->
                MetadataGameResult(
                    requested.copy(igdbUrl = canonicalUrl),
                    MetadataSource.DEFAULT_PROXY
                )
            }
            val viewModel = viewModel(setup)
            advanceUntilIdle()

            assertEquals(canonicalUrl, setup.repository.getGame("igdb:1")?.igdbUrl)
            assertEquals(canonicalUrl, viewModel.uiState.value.game?.igdbUrl)
            assertFalse(viewModel.uiState.value.isHydrating)
            assertNull(viewModel.message.value)
        }

    @Test
    fun statusRatingAndPinMutationsPersistToRepository() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup()
        setup.seed(game())
        val viewModel = viewModel(setup)
        advanceUntilIdle()

        viewModel.updateStatus(GameStatus.COMPLETED)
        advanceUntilIdle()
        assertEquals(GameStatus.COMPLETED, setup.repository.getGame("igdb:1")?.userStatus)

        viewModel.updateRating(4.5f)
        advanceUntilIdle()
        assertEquals(4.5f, setup.repository.getGame("igdb:1")?.userRating)

        viewModel.updateRating(null)
        advanceUntilIdle()
        assertNull(setup.repository.getGame("igdb:1")?.userRating)

        viewModel.togglePinned()
        advanceUntilIdle()
        assertTrue(setup.repository.getGame("igdb:1")!!.isPinned)

        viewModel.togglePinned()
        advanceUntilIdle()
        assertFalse(setup.repository.getGame("igdb:1")!!.isPinned)
    }

    @Test
    fun notesDraftTracksDirtyStateAndSavesNormalizedText() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup()
        setup.seed(game(userNotes = "Old note"))
        val viewModel = viewModel(setup)
        advanceUntilIdle()

        viewModel.onNotesChange("  Brand new note  ")
        assertTrue(viewModel.uiState.value.notesDirty)
        assertTrue(viewModel.uiState.value.canSaveNotes)

        advanceUntilIdle()

        val saved = viewModel.uiState.value
        assertFalse(saved.notesDirty)
        assertEquals("Brand new note", saved.notesDraft)
        assertEquals("Brand new note", setup.repository.getGame("igdb:1")?.userNotes)

        viewModel.onNotesChange("   ")
        advanceUntilIdle()
        assertNull(setup.repository.getGame("igdb:1")?.userNotes)
    }

    @Test
    fun completionHoursDraftValidatesSavesAndClears() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup()
        setup.seed(game(userStatus = GameStatus.COMPLETED))
        val viewModel = viewModel(setup)
        advanceUntilIdle()

        viewModel.onCompletionHoursChange("42,5")
        assertFalse(viewModel.uiState.value.completionHoursError)
        viewModel.saveCompletionHours()
        advanceUntilIdle()

        assertEquals(42.5, setup.repository.getGame("igdb:1")?.userCompletionHours!!, 0.001)
        assertEquals("42.5", viewModel.uiState.value.completionHoursDraft)

        viewModel.onCompletionHoursChange("-5")
        assertTrue(viewModel.uiState.value.completionHoursError)
        viewModel.saveCompletionHours()
        advanceUntilIdle()
        assertEquals(42.5, setup.repository.getGame("igdb:1")?.userCompletionHours!!, 0.001)

        viewModel.onCompletionHoursChange("")
        assertFalse(viewModel.uiState.value.completionHoursError)
        viewModel.saveCompletionHours()
        advanceUntilIdle()
        assertNull(setup.repository.getGame("igdb:1")?.userCompletionHours)
    }

    @Test
    fun refreshMergesFreshMetadataAndProtonEnrichment() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup()
        setup.seed(game(summary = "Old summary"))
        setup.onDetail = { requested ->
            MetadataGameResult(
                requested.copy(
                    summary = "Fresh summary",
                    screenshotUrls = listOf("https://images.example/new.jpg")
                ),
                MetadataSource.DEFAULT_PROXY
            )
        }
        setup.onProton = { ProtonDbSummary(1245620, ProtonDbTier.PLATINUM) }

        val viewModel = viewModel(setup)
        advanceUntilIdle()

        assertEquals(ProtonDbTier.PLATINUM, viewModel.uiState.value.game?.protonDbTier)

        viewModel.refresh()
        advanceUntilIdle()

        val refreshed = setup.repository.getGame("igdb:1")
        assertEquals("Fresh summary", refreshed?.summary)
        assertEquals(listOf("https://images.example/new.jpg"), refreshed?.screenshotUrls)
        assertEquals(UiText.StringResource(R.string.detail_refresh_success), viewModel.message.value)
        assertFalse(viewModel.uiState.value.isRefreshing)
    }

    @Test
    fun thinSavedGameAutoHydratesFullDetailsWhilePreservingUserFields() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.seed(
                Game(
                    id = "igdb:1",
                    title = "Elden Ring",
                    igdbId = 1L,
                    userStatus = GameStatus.PLAYING,
                    userRating = 4.5f,
                    userNotes = "Keep my note",
                    isPinned = true
                )
            )
            setup.onDetail = { requested ->
                MetadataGameResult(
                    requested.copy(
                        summary = "Hydrated summary",
                        developers = listOf("FromSoftware"),
                        screenshotUrls = listOf("https://images.example/shot.jpg"),
                        timeToBeat = IgdbTimeToBeat(normallySeconds = 360_000)
                    ),
                    MetadataSource.DEFAULT_PROXY
                )
            }

            val viewModel = viewModel(setup)
            advanceUntilIdle()

            val loaded = viewModel.uiState.value.game!!
            assertEquals("Hydrated summary", loaded.summary)
            assertEquals(listOf("FromSoftware"), loaded.developers)
            assertEquals(360_000, loaded.timeToBeat?.normallySeconds)
            assertEquals(GameStatus.PLAYING, loaded.userStatus)
            assertEquals(4.5f, loaded.userRating)
            assertEquals("Keep my note", loaded.userNotes)
            assertTrue(loaded.isPinned)
        }

    @Test
    fun completionHoursDraftIsNotOverwrittenByConcurrentRoomUpdatesWhileDirty() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.seed(game(userStatus = GameStatus.COMPLETED, userCompletionHours = 30.0))
            val viewModel = viewModel(setup)
            advanceUntilIdle()

            viewModel.onCompletionHoursChange("45.5")
            assertTrue(viewModel.uiState.value.completionHoursDirty)

            viewModel.togglePinned()
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.game!!.isPinned)
            assertEquals("45.5", viewModel.uiState.value.completionHoursDraft)
            assertTrue(viewModel.uiState.value.completionHoursDirty)
        }

    @Test
    fun refreshOnLegacyNonIgdbGameFailsGracefullyWithoutThrowing() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.seed(
                game(
                    id = "steam:1245620",
                    igdbId = null,
                    steamAppId = 1245620,
                    protonDbTier = ProtonDbTier.GOLD
                )
            )
            val viewModel = viewModel(setup, "steam:1245620")
            advanceUntilIdle()

            viewModel.refresh()
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isRefreshing)
            assertNotNull(viewModel.uiState.value.game)
            assertEquals(UiText.StringResource(R.string.detail_refresh_legacy), viewModel.message.value)
        }

    @Test
    fun removeFromLibraryDeletesSavedGameAndKeepsUnsavedPreviewOpen() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.seed(
                game(
                    userStatus = GameStatus.BACKLOG,
                    userRating = 4.0f,
                    userNotes = "My note",
                    isPinned = true
                )
            )
            val viewModel = viewModel(setup)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.isSaved)

            viewModel.removeFromLibrary()
            advanceUntilIdle()

            assertNull(setup.repository.getGame("igdb:1"))
            val state = viewModel.uiState.value
            assertFalse(state.isSaved)
            assertNotNull(state.game)
            assertEquals("Elden Ring", state.game?.title)
            assertNull(state.game?.userRating)
            assertNull(state.game?.userNotes)
            assertFalse(state.game!!.isPinned)
            assertEquals("", state.notesDraft)
            val expectedRemoval = UiText.StringResource(
                R.string.detail_removed_from_library,
                listOf("Elden Ring")
            )
            assertEquals(expectedRemoval, viewModel.feedback.value?.message)
            assertTrue(viewModel.feedback.value?.canUndoRemoval == true)
            assertEquals(expectedRemoval, viewModel.message.value)
        }

    @Test
    fun removeFromLibraryDuringInFlightHydrationDoesNotResurrectRow() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.seed(
                Game(
                    id = "igdb:1",
                    title = "Elden Ring",
                    igdbId = 1L,
                    userStatus = GameStatus.PLAYING,
                    userNotes = "In progress"
                )
            )
            val hydrationGate = CompletableDeferred<MetadataGameResult?>()
            setup.onDetail = { hydrationGate.await() }

            val viewModel = viewModel(setup)
            testScheduler.runCurrent()
            assertTrue(viewModel.uiState.value.isSaved)

            viewModel.removeFromLibrary()
            testScheduler.runCurrent()
            assertFalse(viewModel.uiState.value.isSaved)
            assertNull(setup.repository.getGame("igdb:1"))

            hydrationGate.complete(
                MetadataGameResult(
                    game(summary = "Late hydrated summary").copy(developers = listOf("FromSoftware")),
                    MetadataSource.DEFAULT_PROXY
                )
            )
            advanceUntilIdle()

            assertNull(setup.repository.getGame("igdb:1"))
            assertFalse(viewModel.uiState.value.isSaved)
        }

    @Test
    fun undoRemoveFromLibraryRestoresFullUserSnapshot() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.seed(
                game(
                    userStatus = GameStatus.COMPLETED,
                    userRating = 4.5f,
                    userNotes = "Masterpiece",
                    userCompletionHours = 64.25,
                    isPinned = true
                )
            )
            val viewModel = viewModel(setup)
            advanceUntilIdle()

            viewModel.removeFromLibrary()
            advanceUntilIdle()
            assertNull(setup.repository.getGame("igdb:1"))
            assertEquals(
                UiText.StringResource(R.string.detail_removed_from_library, listOf("Elden Ring")),
                viewModel.feedback.value?.message
            )
            assertTrue(viewModel.feedback.value?.canUndoRemoval == true)

            viewModel.undoRemoveFromLibrary()
            advanceUntilIdle()

            val restored = setup.repository.getGame("igdb:1")
            assertNotNull(restored)
            assertEquals(GameStatus.COMPLETED, restored!!.userStatus)
            assertEquals(4.5f, restored.userRating)
            assertEquals("Masterpiece", restored.userNotes)
            assertEquals(64.25, restored.userCompletionHours!!, 0.0001)
            assertTrue(restored.isPinned)
            assertTrue(viewModel.uiState.value.isSaved)
            assertEquals("64.25", viewModel.uiState.value.completionHoursDraft)
        }

    @Test
    fun externalDeletionTransitionsDetailScreenToUnsavedPreview() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.seed(game(userStatus = GameStatus.PLAYING, userNotes = "Keep"))
            val viewModel = viewModel(setup)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.isSaved)

            setup.dao.deleteById("igdb:1")
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isSaved)
            assertNotNull(viewModel.uiState.value.game)
            assertEquals("", viewModel.uiState.value.notesDraft)
        }

    @Test
    fun completionHoursPreservesSubTenthPrecisionAndRejectsExcessiveValues() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.seed(game(userStatus = GameStatus.COMPLETED))
            val viewModel = viewModel(setup)
            advanceUntilIdle()

            viewModel.onCompletionHoursChange("0.04")
            assertFalse(viewModel.uiState.value.completionHoursError)
            viewModel.saveCompletionHours()
            advanceUntilIdle()
            assertEquals("0.04", viewModel.uiState.value.completionHoursDraft)

            viewModel.onCompletionHoursChange("999999")
            assertTrue(viewModel.uiState.value.completionHoursError)
            assertFalse(viewModel.uiState.value.canSaveCompletionHours)
        }

    class MainDispatcherRule(
        val testDispatcher: TestDispatcher = StandardTestDispatcher()
    ) : TestWatcher() {
        override fun starting(description: Description) {
            Dispatchers.setMain(testDispatcher)
        }

        override fun finished(description: Description) {
            // Drain any WhileSubscribed stop-timeout cleanup while Main is still set.
            testDispatcher.scheduler.advanceUntilIdle()
            Dispatchers.resetMain()
        }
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
            state.update { current -> current + games.associateBy { it.id } }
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
