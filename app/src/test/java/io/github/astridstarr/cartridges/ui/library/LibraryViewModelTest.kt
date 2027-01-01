package io.github.astridstarr.cartridges.ui.library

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
import io.github.astridstarr.cartridges.domain.model.LibrarySort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class TestSetup {
        val dao = FakeGameDao()
        val repository = LibraryRepository(
            gameDao = dao,
            metadataOrchestrator = MetadataOrchestrator(
                settingsProvider = { AppSettings() }
            )
        )

        suspend fun seed(vararg games: Game) {
            games.forEach { repository.saveGame(it) }
        }
    }

    private fun game(
        id: String,
        title: String,
        status: GameStatus = GameStatus.BACKLOG,
        pinned: Boolean = false,
        rating: Float? = null,
        completionHours: Double? = null,
        genres: List<String> = emptyList(),
        developers: List<String> = emptyList(),
        addedAt: Long = 1_000L,
        updatedAt: Long = 1_000L
    ) = Game(
        id = id,
        title = title,
        userStatus = status,
        isPinned = pinned,
        userRating = rating,
        userCompletionHours = completionHours,
        genres = genres,
        developers = developers,
        addedAt = addedAt,
        updatedAt = updatedAt
    )

    private fun TestScope.viewModel(setup: TestSetup): LibraryViewModel {
        val viewModel = LibraryViewModel(setup.repository, mainDispatcherRule.testDispatcher)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        return viewModel
    }

    @Test
    fun initialStateReportsEmptyLibraryAfterLoading() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup()
        val viewModel = viewModel(setup)

        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertTrue(state.isEmptyLibrary)
        assertFalse(state.isFilteredEmpty)
        assertEquals(0, state.totalCount)
        assertTrue(state.pinnedGames.isEmpty())
        assertTrue(state.games.isEmpty())
    }

    @Test
    fun pinnedGamesAreSurfacedSeparatelyAndSortedWithSelectedSort() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.seed(
                game("igdb:1", "Zelda", pinned = false, addedAt = 300L),
                game("igdb:2", "Hades", pinned = true, addedAt = 200L),
                game("igdb:3", "Celeste", pinned = true, addedAt = 100L),
                game("igdb:4", "Arise", pinned = false, addedAt = 400L)
            )
            val viewModel = viewModel(setup)
            advanceUntilIdle()

            viewModel.onSortChange(LibrarySort.TITLE)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(4, state.totalCount)
            assertEquals(listOf("Celeste", "Hades"), state.pinnedGames.map { it.title })
            assertEquals(listOf("Arise", "Zelda"), state.games.map { it.title })
            assertEquals(LibrarySort.TITLE, state.sort)
            // Pinned games are excluded from the main section to avoid duplicates.
            assertTrue(state.games.none { it.isPinned })
        }

    @Test
    fun statusFilterAndSearchQueryNarrowVisibleGames() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup()
        setup.seed(
            game(
                id = "igdb:1",
                title = "Elden Ring",
                status = GameStatus.PLAYING,
                genres = listOf("RPG"),
                developers = listOf("FromSoftware")
            ),
            game(
                id = "igdb:2",
                title = "Hades",
                status = GameStatus.COMPLETED,
                genres = listOf("Roguelike"),
                developers = listOf("Supergiant")
            ),
            game(
                id = "igdb:3",
                title = "Hollow Knight",
                status = GameStatus.PLAYING,
                genres = listOf("Metroidvania")
            )
        )
        val viewModel = viewModel(setup)
        advanceUntilIdle()

        viewModel.onStatusFilterChange(GameStatus.PLAYING)
        advanceUntilIdle()
        assertEquals(
            listOf("Elden Ring", "Hollow Knight"),
            viewModel.uiState.value.let { (it.pinnedGames + it.games).map { g -> g.title } }
        )

        viewModel.onQueryChange("  fromsoftware ")
        advanceUntilIdle()
        assertEquals(
            listOf("Elden Ring"),
            viewModel.uiState.value.let { (it.pinnedGames + it.games).map { g -> g.title } }
        )
        assertTrue(viewModel.uiState.value.hasActiveFilters)

        viewModel.clearFilters()
        advanceUntilIdle()
        val cleared = viewModel.uiState.value
        assertNull(cleared.statusFilter)
        assertEquals("", cleared.query)
        assertEquals(3, cleared.visibleCount)
    }

    @Test
    fun queryMatchesTitleGenreDeveloperPublisherAndPlatform() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup()
        setup.seed(
            game("igdb:1", "Elden Ring", genres = listOf("Action RPG")),
            game("igdb:2", "Outer Wilds", developers = listOf("Mobius Digital")),
            game("igdb:3", "Baldur's Gate 3")
        )
        val viewModel = viewModel(setup)
        advanceUntilIdle()

        viewModel.onQueryChange("action rpg")
        advanceUntilIdle()
        assertEquals(
            listOf("Elden Ring"),
            viewModel.uiState.value.let { (it.pinnedGames + it.games).map { g -> g.title } }
        )

        viewModel.onQueryChange("MOBIUS")
        advanceUntilIdle()
        assertEquals(
            listOf("Outer Wilds"),
            viewModel.uiState.value.let { (it.pinnedGames + it.games).map { g -> g.title } }
        )
    }

    @Test
    fun noMatchesDistinguishesFilteredEmptyFromEmptyLibrary() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.seed(game("igdb:1", "Elden Ring"))
            val viewModel = viewModel(setup)
            advanceUntilIdle()

            viewModel.onQueryChange("not in library")
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isEmptyLibrary)
            assertTrue(state.isFilteredEmpty)
            assertEquals(0, state.visibleCount)
            assertEquals(1, state.totalCount)
        }

    @Test
    fun togglePinnedUpdatesRepositoryAndRefreshesSections() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.seed(game("igdb:1", "Elden Ring"))
            val viewModel = viewModel(setup)
            advanceUntilIdle()

            viewModel.togglePinned("igdb:1")
            advanceUntilIdle()

            assertTrue(setup.repository.getGame("igdb:1")!!.isPinned)
            assertEquals(listOf("Elden Ring"), viewModel.uiState.value.pinnedGames.map { it.title })
            assertTrue(viewModel.uiState.value.games.isEmpty())

            viewModel.togglePinned("igdb:1")
            advanceUntilIdle()

            assertFalse(setup.repository.getGame("igdb:1")!!.isPinned)
            assertTrue(viewModel.uiState.value.pinnedGames.isEmpty())
            assertEquals(listOf("Elden Ring"), viewModel.uiState.value.games.map { it.title })
        }

    @Test
    fun statsSummarizeCountsCompletionHoursAndAverageRating() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.seed(
                game(
                    id = "igdb:1",
                    title = "Elden Ring",
                    status = GameStatus.PLAYING,
                    rating = 4.5f,
                    completionHours = 120.5
                ),
                game(
                    id = "igdb:2",
                    title = "Hades",
                    status = GameStatus.COMPLETED,
                    rating = 4.0f,
                    completionHours = 22.0
                ),
                game(
                    id = "igdb:3",
                    title = "Celeste",
                    status = GameStatus.BACKLOG
                ),
                game(
                    id = "igdb:4",
                    title = "Hollow Knight",
                    status = GameStatus.BACKLOG,
                    rating = 5.0f
                )
            )
            val viewModel = viewModel(setup)
            advanceUntilIdle()

            val stats = viewModel.uiState.value.stats
            assertEquals(4, stats.totalGames)
            assertEquals(1, stats.playingCount)
            assertEquals(1, stats.completedCount)
            assertEquals(2, stats.backlogCount)
            assertEquals(142.5, stats.totalHours, 0.0001)
            assertEquals(4.5f, stats.averageRating!!, 0.0001f)
        }

    @Test
    fun statsAreEmptyWhenLibraryEmpty() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup()
        val viewModel = viewModel(setup)
        advanceUntilIdle()

        val stats = viewModel.uiState.value.stats
        assertEquals(0, stats.totalGames)
        assertEquals(0, stats.playingCount)
        assertEquals(0, stats.completedCount)
        assertEquals(0, stats.backlogCount)
        assertEquals(0.0, stats.totalHours, 0.0001)
        assertNull(stats.averageRating)
    }

    @Test
    fun sortByRatingOrdersRatedGamesHighestFirstWithUnratedLast() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.seed(
                game("igdb:1", "Unrated"),
                game("igdb:2", "Great", rating = 5.0f),
                game("igdb:3", "Good", rating = 3.5f)
            )
            val viewModel = viewModel(setup)
            advanceUntilIdle()

            viewModel.onSortChange(LibrarySort.RATING)
            advanceUntilIdle()

            assertEquals(
                listOf("Great", "Good", "Unrated"),
                viewModel.uiState.value.let { (it.pinnedGames + it.games).map { g -> g.title } }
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
