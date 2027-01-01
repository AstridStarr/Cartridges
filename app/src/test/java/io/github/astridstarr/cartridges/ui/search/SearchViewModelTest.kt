package io.github.astridstarr.cartridges.ui.search

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import io.github.astridstarr.cartridges.R
import io.github.astridstarr.cartridges.data.local.GameDao
import io.github.astridstarr.cartridges.data.local.GameEntity
import io.github.astridstarr.cartridges.data.preferences.AppPreferences
import io.github.astridstarr.cartridges.data.preferences.AppSettings
import io.github.astridstarr.cartridges.data.remote.MetadataOrchestrator
import io.github.astridstarr.cartridges.data.remote.MetadataSearchResult
import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.GameVideo
import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.ProtonDbTier
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef
import io.github.astridstarr.cartridges.ui.components.UiText
import io.github.astridstarr.cartridges.domain.model.MetadataSource
import io.github.astridstarr.cartridges.domain.model.SearchFilters
import io.github.astridstarr.cartridges.domain.model.SearchSort
import java.io.IOException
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
import kotlinx.coroutines.test.runCurrent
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
class SearchViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class TestSetup(
        filteredSearcher: (suspend (
            query: String,
            limit: Int,
            offset: Int,
            sort: SearchSort,
            filters: SearchFilters
        ) -> MetadataSearchResult)? = null,
        searcher: suspend (String, Int, Int, SearchSort) -> MetadataSearchResult = { _, _, _, _ ->
            MetadataSearchResult(
                games = emptyList(),
                source = MetadataSource.DEFAULT_PROXY
            )
        }
    ) {
        val dao = FakeGameDao()
        val repository = LibraryRepository(
            gameDao = dao,
            metadataOrchestrator = MetadataOrchestrator(
                settingsProvider = { AppSettings() }
            ),
            metadataSearcher = searcher,
            filteredMetadataSearcher = filteredSearcher
        )

        suspend fun seed(vararg games: Game) {
            games.forEach { repository.saveGame(it) }
        }
    }

    private fun game(
        id: String = "igdb:1",
        title: String = "Elden Ring",
        steamAppId: Int? = null,
        igdbId: Long? = 1L
    ) = Game(
        id = id,
        title = title,
        steamAppId = steamAppId,
        igdbId = igdbId
    )

    private fun viewModel(
        setup: TestSetup,
        preferences: AppPreferences? = null
    ) = SearchViewModel(setup.repository, preferences = preferences)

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
    fun initialPromptShowsWhenQueryIsBlank() = runTest(mainDispatcherRule.testDispatcher) {
        val viewModel = viewModel(TestSetup())
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.showInitialPrompt)
        assertFalse(state.isSearching)
        assertFalse(state.showNoResults)
        assertTrue(state.results.isEmpty())
        assertNull(state.source)
        assertNull(state.errorMessage)
    }

    @Test
    fun debounceCoalescesRapidQueriesIntoOneSearch() = runTest(mainDispatcherRule.testDispatcher) {
        val calls = mutableListOf<String>()
        val setup = TestSetup { query, _, _, _ ->
            calls += query
            MetadataSearchResult(
                games = listOf(game(title = "Elden Ring")),
                source = MetadataSource.DEFAULT_PROXY
            )
        }
        val viewModel = viewModel(setup)
        advanceUntilIdle()

        viewModel.onQueryChange("e")
        runCurrent()
        advanceTimeBy(150)
        viewModel.onQueryChange("el")
        runCurrent()
        advanceTimeBy(150)
        viewModel.onQueryChange("elden")
        runCurrent()
        advanceTimeBy(SearchViewModel.DEFAULT_DEBOUNCE_MILLIS - 1)
        runCurrent()

        assertTrue(calls.isEmpty())
        assertTrue(viewModel.uiState.value.isSearching)
        assertTrue(viewModel.uiState.value.query == "elden")

        advanceTimeBy(1)
        runCurrent()

        assertEquals(listOf("elden"), calls)
        val state = viewModel.uiState.value
        assertFalse(state.isSearching)
        assertEquals(listOf("Elden Ring"), state.results.map { it.title })
        assertEquals(MetadataSource.DEFAULT_PROXY, state.source)
        assertEquals(UiText.StringResource(R.string.provider_default_proxy_title), state.tierLabel)
    }

    @Test
    fun searchShowsLoadingUntilProviderReturns() = runTest(mainDispatcherRule.testDispatcher) {
        val gate = CompletableDeferred<MetadataSearchResult>()
        val calls = mutableListOf<String>()
        val setup = TestSetup { query, _, _, _ ->
            calls += query
            gate.await()
        }
        val viewModel = viewModel(setup)
        advanceUntilIdle()

        viewModel.onQueryChange("elden ring")
        advanceTimeBy(SearchViewModel.DEFAULT_DEBOUNCE_MILLIS)
        runCurrent()

        assertEquals(listOf("elden ring"), calls)
        assertTrue(viewModel.uiState.value.isSearching)
        assertTrue(viewModel.uiState.value.results.isEmpty())

        gate.complete(
            MetadataSearchResult(
                games = listOf(game(title = "Elden Ring")),
                source = MetadataSource.DEFAULT_PROXY
            )
        )
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isSearching)
        assertEquals(listOf("Elden Ring"), viewModel.uiState.value.results.map { it.title })
    }

    @Test
    fun clearingQueryCancelsPendingSearch() = runTest(mainDispatcherRule.testDispatcher) {
        val calls = mutableListOf<String>()
        val setup = TestSetup { query, _, _, _ ->
            calls += query
            MetadataSearchResult(
                games = listOf(game()),
                source = MetadataSource.DEFAULT_PROXY
            )
        }
        val viewModel = viewModel(setup)
        advanceUntilIdle()

        viewModel.onQueryChange("elden")
        advanceTimeBy(100)
        viewModel.onQueryChange("")
        advanceUntilIdle()

        assertTrue(calls.isEmpty())
        val state = viewModel.uiState.value
        assertEquals("", state.query)
        assertFalse(state.isSearching)
        assertTrue(state.results.isEmpty())
        assertTrue(state.showInitialPrompt)
    }

    @Test
    fun singleCharacterQueryDoesNotCallProvider() = runTest(mainDispatcherRule.testDispatcher) {
        val calls = mutableListOf<String>()
        val setup = TestSetup { query, _, _, _ ->
            calls += query
            MetadataSearchResult(emptyList(), MetadataSource.DEFAULT_PROXY)
        }
        val viewModel = viewModel(setup)
        advanceUntilIdle()

        viewModel.onQueryChange("e")
        advanceUntilIdle()

        assertTrue(calls.isEmpty())
        val state = viewModel.uiState.value
        assertTrue(state.showInitialPrompt)
        assertFalse(state.isSearching)
        assertNull(state.errorMessage)
    }

    @Test
    fun blankQueryDoesNotCallProvider() = runTest(mainDispatcherRule.testDispatcher) {
        val calls = mutableListOf<String>()
        val setup = TestSetup { query, _, _, _ ->
            calls += query
            MetadataSearchResult(emptyList(), MetadataSource.DEFAULT_PROXY)
        }
        val viewModel = viewModel(setup)
        advanceUntilIdle()

        viewModel.onQueryChange("   ")
        advanceUntilIdle()

        assertTrue(calls.isEmpty())
        assertTrue(viewModel.uiState.value.showInitialPrompt)
        assertFalse(viewModel.uiState.value.isSearching)
    }

    @Test
    fun defaultProxyAndByokSourcesUpdateTierIndicator() = runTest(mainDispatcherRule.testDispatcher) {
        var nextResult = MetadataSearchResult(
            games = listOf(game(title = "Hades")),
            source = MetadataSource.DEFAULT_PROXY
        )
        val setup = TestSetup { _, _, _, _ -> nextResult }
        val viewModel = viewModel(setup)
        advanceUntilIdle()

        viewModel.onQueryChange("hades")
        advanceUntilIdle()

        val proxyState = viewModel.uiState.value
        assertEquals(MetadataSource.DEFAULT_PROXY, proxyState.source)
        assertEquals(UiText.StringResource(R.string.provider_default_proxy_title), proxyState.tierLabel)

        nextResult = MetadataSearchResult(
            games = listOf(game(title = "Celeste")),
            source = MetadataSource.BYOK_IGDB
        )
        viewModel.onQueryChange("celeste")
        advanceUntilIdle()

        val byokState = viewModel.uiState.value
        assertEquals(MetadataSource.BYOK_IGDB, byokState.source)
        assertEquals(UiText.StringResource(R.string.provider_byok_title), byokState.tierLabel)
        assertEquals(listOf("Celeste"), byokState.results.map { it.title })
    }

    @Test
    fun failedSearchShowsErrorAndRetryRecovers() = runTest(mainDispatcherRule.testDispatcher) {
        var failing = true
        val calls = mutableListOf<String>()
        val setup = TestSetup { query, _, _, _ ->
            calls += query
            if (failing) throw IOException("Network down")
            MetadataSearchResult(
                games = listOf(game(title = "Elden Ring")),
                source = MetadataSource.DEFAULT_PROXY
            )
        }
        val viewModel = viewModel(setup)
        advanceUntilIdle()

        viewModel.onQueryChange("elden")
        advanceUntilIdle()

        val errorState = viewModel.uiState.value
        assertFalse(errorState.isSearching)
        assertTrue(errorState.results.isEmpty())
        assertEquals(UiText.StringResource(R.string.search_error_default), errorState.errorMessage)
        assertNull(errorState.source)
        assertFalse(errorState.showNoResults)
        assertEquals(listOf("elden"), calls)

        failing = false
        viewModel.retry()
        advanceUntilIdle()

        val recovered = viewModel.uiState.value
        assertNull(recovered.errorMessage)
        assertFalse(recovered.isSearching)
        assertEquals(listOf("Elden Ring"), recovered.results.map { it.title })
        assertEquals(MetadataSource.DEFAULT_PROXY, recovered.source)
        assertEquals(listOf("elden", "elden"), calls)
    }

    @Test
    fun emptyResultsReportNoResultsForSearchedQuery() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup { _, _, _, _ ->
            MetadataSearchResult(emptyList(), MetadataSource.DEFAULT_PROXY)
        }
        val viewModel = viewModel(setup)
        advanceUntilIdle()

        viewModel.onQueryChange("nonexistent game")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isSearching)
        assertTrue(state.showNoResults)
        assertEquals("nonexistent game", state.lastSearchedQuery)
        assertEquals(MetadataSource.DEFAULT_PROXY, state.source)
        assertNull(state.errorMessage)
    }

    @Test
    fun quickAddSavesGameAndMarksItSaved() = runTest(mainDispatcherRule.testDispatcher) {
        val resultGame = game(
            id = "steam:1245620",
            title = "Elden Ring",
            igdbId = null,
            steamAppId = 1245620
        )
        val setup = TestSetup { _, _, _, _ ->
            MetadataSearchResult(listOf(resultGame), MetadataSource.DEFAULT_PROXY)
        }
        val viewModel = viewModel(setup)
        advanceUntilIdle()

        viewModel.onQueryChange("elden")
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isSaved(resultGame.id))

        viewModel.addToLibrary(resultGame)
        advanceUntilIdle()

        val saved = setup.repository.getGame(resultGame.id)
        assertNotNull(saved)
        assertEquals("Elden Ring", saved!!.title)
        assertEquals(GameStatus.BACKLOG, saved.userStatus)
        assertTrue(viewModel.uiState.value.isSaved(resultGame.id))
        assertFalse(viewModel.uiState.value.isAdding(resultGame.id))
        assertNull(viewModel.message.value)

        // A second quick-add for an already-saved game is ignored.
        viewModel.addToLibrary(resultGame)
        advanceUntilIdle()
        assertNull(viewModel.message.value)
    }

    @Test
    fun quickAddHonorsCustomStatusAndPersistsDefault() =
        runTest(mainDispatcherRule.testDispatcher) {
            val resultGame = game(id = "igdb:42", title = "Hades")
            val setup = TestSetup()
            setup.seed()
            val prefs = preferences()
            val viewModel = viewModel(setup, prefs)
            advanceUntilIdle()

            viewModel.addToLibrary(resultGame, GameStatus.PLAYING, setAsDefault = true)
            advanceUntilIdle()

            val saved = setup.repository.getGame(resultGame.id)
            assertNotNull(saved)
            assertEquals(GameStatus.PLAYING, saved!!.userStatus)
            assertEquals(GameStatus.PLAYING, prefs.getSettings().defaultAddStatus)
            assertEquals(GameStatus.PLAYING, viewModel.defaultAddStatus.first { it != null })
            assertNull(viewModel.message.value)
            advanceTimeBy(5_001)
            advanceUntilIdle()
        }

    @Test
    fun savedIdsAreObservedFromLibrary() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup()
        setup.seed(
            game(id = "steam:10", title = "Hades", igdbId = null, steamAppId = 10)
        )
        val viewModel = viewModel(setup)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isSaved("steam:10"))
        assertFalse(viewModel.uiState.value.isSaved("steam:11"))
    }

    @Test
    fun quickAddFailureShowsMessageAndClearsAddingState() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            val viewModel = viewModel(setup)
            advanceUntilIdle()

            val invalid = Game(id = "steam:99", title = " ")
            viewModel.addToLibrary(invalid)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isAdding(invalid.id))
            assertFalse(state.isSaved(invalid.id))
            assertNotNull(viewModel.message.value)
            assertNull(setup.repository.getGame(invalid.id))
        }

    @Test
    fun changingSortReQueriesImmediatelyWithSelectedSort() =
        runTest(mainDispatcherRule.testDispatcher) {
            val calls = mutableListOf<Pair<String, SearchSort>>()
            val setup = TestSetup { query, _, _, sort ->
                calls += query to sort
                MetadataSearchResult(
                    games = listOf(game(title = "Hollow Knight")),
                    source = MetadataSource.DEFAULT_PROXY
                )
            }
            val viewModel = viewModel(setup)
            advanceUntilIdle()

            viewModel.onQueryChange("hollow")
            advanceUntilIdle()
            assertEquals(listOf("hollow" to SearchSort.RELEVANT), calls)

            viewModel.onSortChange(SearchSort.POPULAR)
            advanceUntilIdle()
            assertEquals(SearchSort.POPULAR, viewModel.uiState.value.sort)
            assertEquals(
                listOf("hollow" to SearchSort.RELEVANT, "hollow" to SearchSort.POPULAR),
                calls
            )
        }

    @Test
    fun filterOnlySearchRunsImmediatelyAndClearingFiltersRestoresPrompt() =
        runTest(mainDispatcherRule.testDispatcher) {
            data class FilterCall(
                val query: String,
                val limit: Int,
                val offset: Int,
                val filters: SearchFilters
            )
            val calls = mutableListOf<FilterCall>()
            val filters = SearchFilters(
                platformIds = setOf(6),
                genreIds = setOf(12)
            )
            val setup = TestSetup(
                filteredSearcher = { query, limit, offset, _, activeFilters ->
                    calls += FilterCall(query, limit, offset, activeFilters)
                    MetadataSearchResult(
                        games = listOf(game(title = "Filtered Result")),
                        source = MetadataSource.DEFAULT_PROXY
                    )
                }
            )
            val viewModel = viewModel(setup)
            advanceUntilIdle()

            viewModel.onFiltersChange(filters)
            advanceUntilIdle()

            val filteredState = viewModel.uiState.value
            assertEquals(filters, filteredState.filters)
            assertFalse(filteredState.showInitialPrompt)
            assertFalse(filteredState.showNoResults)
            assertEquals(listOf("Filtered Result"), filteredState.results.map { it.title })
            assertEquals(
                listOf(
                    FilterCall(
                        query = "",
                        limit = SearchViewModel.PAGE_SIZE,
                        offset = 0,
                        filters = filters
                    )
                ),
                calls
            )

            viewModel.clearFilters()
            advanceUntilIdle()

            val cleared = viewModel.uiState.value
            assertTrue(cleared.filters.isEmpty)
            assertTrue(cleared.results.isEmpty())
            assertTrue(cleared.showInitialPrompt)
            assertEquals(1, calls.size)
        }

    @Test
    fun queryAndFilterSearchPassesBothToFilteredProvider() =
        runTest(mainDispatcherRule.testDispatcher) {
            val calls = mutableListOf<Pair<String, SearchFilters>>()
            val filters = SearchFilters(genreIds = setOf(12), minRating = 80)
            val setup = TestSetup(
                filteredSearcher = { query, _, _, _, activeFilters ->
                    calls += query to activeFilters
                    MetadataSearchResult(
                        games = listOf(game(title = "Elden Ring")),
                        source = MetadataSource.DEFAULT_PROXY
                    )
                }
            )
            val viewModel = viewModel(setup)
            advanceUntilIdle()

            viewModel.onFiltersChange(filters)
            advanceUntilIdle()
            calls.clear()

            viewModel.onQueryChange("elden")
            advanceTimeBy(SearchViewModel.DEFAULT_DEBOUNCE_MILLIS - 1)
            runCurrent()
            assertTrue(calls.isEmpty())

            advanceTimeBy(1)
            advanceUntilIdle()

            assertEquals(listOf("elden" to filters), calls)
            assertEquals(listOf("Elden Ring"), viewModel.uiState.value.results.map { it.title })
            assertEquals(filters, viewModel.uiState.value.filters)
        }

    @Test
    fun loadNextPageAppendsDeduplicatedResults() =
        runTest(mainDispatcherRule.testDispatcher) {
            val requests = mutableListOf<Pair<Int, Int>>()
            val setup = TestSetup { _, limit, offset, _ ->
                requests += limit to offset
                if (offset == 0) {
                    MetadataSearchResult(
                        games = listOf(
                            game(id = "igdb:1", title = "One"),
                            game(id = "igdb:2", title = "Two")
                        ),
                        source = MetadataSource.DEFAULT_PROXY,
                        hasMore = true,
                        nextOffset = 2
                    )
                } else {
                    MetadataSearchResult(
                        games = listOf(
                            game(id = "igdb:2", title = "Two"),
                            game(id = "igdb:3", title = "Three")
                        ),
                        source = MetadataSource.DEFAULT_PROXY,
                        hasMore = false,
                        nextOffset = 4
                    )
                }
            }
            val viewModel = viewModel(setup)
            advanceUntilIdle()

            viewModel.onQueryChange("elden")
            advanceUntilIdle()

            val first = viewModel.uiState.value
            assertTrue(first.hasMore)
            assertEquals(2, first.nextOffset)
            assertEquals(listOf("igdb:1", "igdb:2"), first.results.map { it.id })
            assertEquals(listOf(SearchViewModel.PAGE_SIZE to 0), requests)

            viewModel.loadNextPage()
            advanceUntilIdle()

            val second = viewModel.uiState.value
            assertFalse(second.isLoadingMore)
            assertFalse(second.hasMore)
            assertNull(second.loadMoreError)
            assertEquals(4, second.nextOffset)
            assertEquals(listOf("igdb:1", "igdb:2", "igdb:3"), second.results.map { it.id })
            assertEquals(
                listOf(
                    SearchViewModel.PAGE_SIZE to 0,
                    SearchViewModel.PAGE_SIZE to 2
                ),
                requests
            )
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
        private val state = MutableStateFlow<Map<String, GameEntity>>(emptyMap())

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
