package io.github.astridstarr.cartridges.ui.home

import io.github.astridstarr.cartridges.R
import io.github.astridstarr.cartridges.data.local.GameDao
import io.github.astridstarr.cartridges.data.local.GameEntity
import io.github.astridstarr.cartridges.data.preferences.AppSettings
import io.github.astridstarr.cartridges.data.remote.MetadataOrchestrator
import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.GameVideo
import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.ProtonDbTier
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef
import io.github.astridstarr.cartridges.ui.components.UiText
import io.github.astridstarr.cartridges.domain.model.HomeDiscoveryFeed
import io.github.astridstarr.cartridges.domain.model.HomeGameRef
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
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
class HomeViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class TestSetup {
        var fetchCalls = 0
        var onHome: suspend (Int) -> HomeDiscoveryFeed = { HomeDiscoveryFeed() }

        val repository = LibraryRepository(
            gameDao = NoOpGameDao(),
            metadataOrchestrator = MetadataOrchestrator(settingsProvider = { AppSettings() }),
            cacheTtlMs = 60_000L,
            homeDiscoveryFetcher = { limit ->
                fetchCalls++
                onHome(limit)
            }
        )
    }

    private fun sampleFeed(title: String = "Elden Ring") = HomeDiscoveryFeed(
        trending = listOf(HomeGameRef(id = 119133L, name = title, coverImageId = "co4jni")),
        topRated = listOf(HomeGameRef(id = 5L, name = "Top Rated Game")),
        mostAnticipated = listOf(HomeGameRef(id = 3L, name = "Anticipated Game")),
        generatedAtEpochSec = 1_700_000_000L
    )

    @Test
    fun initialLoadPopulatesFeedAndClearsLoading() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup()
        setup.onHome = { sampleFeed() }

        val viewModel = HomeViewModel(setup.repository)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertFalse(state.isRefreshing)
        assertNull(state.errorMessage)
        assertEquals("Elden Ring", state.feed?.trending?.single()?.name)
        assertEquals(1, setup.fetchCalls)
    }

    @Test
    fun initialFailureSetsErrorAndRefreshRecovers() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup()
        var fail = true
        setup.onHome = {
            if (fail) throw IOException("Proxy offline")
            sampleFeed("Recovered Game")
        }

        val viewModel = HomeViewModel(setup.repository)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isLoading)
        assertNull(viewModel.uiState.value.feed)
        assertEquals(UiText.StringResource(R.string.home_error_load), viewModel.uiState.value.errorMessage)

        fail = false
        viewModel.refresh()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertFalse(state.isRefreshing)
        assertNull(state.errorMessage)
        assertEquals("Recovered Game", state.feed?.trending?.single()?.name)
        assertEquals(2, setup.fetchCalls)
    }

    @Test
    fun refreshBypassesCacheUpdatesFeedAndClearsRefreshing() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            var version = 1
            setup.onHome = { sampleFeed("Game v${version++}") }

            val viewModel = HomeViewModel(setup.repository)
            advanceUntilIdle()
            assertEquals("Game v1", viewModel.uiState.value.feed?.trending?.single()?.name)

            viewModel.refresh()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isRefreshing)
            assertEquals("Game v2", state.feed?.trending?.single()?.name)
            assertEquals(2, setup.fetchCalls)
        }

    @Test
    fun refreshFailureWithExistingFeedKeepsFeedAndEmitsSnackbarMessage() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            var fail = false
            setup.onHome = {
                if (fail) throw IOException("Rate limited")
                sampleFeed("Cached Game")
            }

            val viewModel = HomeViewModel(setup.repository)
            advanceUntilIdle()

            fail = true
            viewModel.refresh()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isRefreshing)
            assertNull(state.errorMessage)
            assertEquals("Cached Game", state.feed?.trending?.single()?.name)
            assertEquals(UiText.StringResource(R.string.home_error_load), viewModel.message.value)

            viewModel.consumeMessage()
            assertNull(viewModel.message.value)
        }

    class MainDispatcherRule(
        val testDispatcher: TestDispatcher = StandardTestDispatcher()
    ) : TestWatcher() {
        override fun starting(description: Description) {
            Dispatchers.setMain(testDispatcher)
        }

        override fun finished(description: Description) {
            Dispatchers.resetMain()
        }
    }

    private class NoOpGameDao : GameDao {
        override fun observeAll(): Flow<List<GameEntity>> = flowOf(emptyList())
        override fun observeIds(): Flow<List<String>> = flowOf(emptyList())
        override suspend fun getAll(): List<GameEntity> = emptyList()
        override suspend fun getById(id: String): GameEntity? = null
        override fun observeById(id: String): Flow<GameEntity?> = flowOf(null)
        override fun observeByStatus(status: GameStatus): Flow<List<GameEntity>> = flowOf(emptyList())
        override fun observePinned(): Flow<List<GameEntity>> = flowOf(emptyList())
        override suspend fun upsert(game: GameEntity) = Unit
        override suspend fun upsertAll(games: List<GameEntity>) = Unit
        override suspend fun delete(game: GameEntity) = Unit
        override suspend fun deleteById(id: String): Int = 0
        override suspend fun deleteAll() = Unit
        override suspend fun updatePinned(id: String, isPinned: Boolean, updatedAt: Long): Int = 0
        override suspend fun togglePinned(id: String, updatedAt: Long): Int = 0
        override suspend fun updateStatus(id: String, status: GameStatus, updatedAt: Long): Int = 0
        override suspend fun updateRating(id: String, rating: Float?, updatedAt: Long): Int = 0
        override suspend fun updateNotes(id: String, notes: String?, updatedAt: Long): Int = 0
        override suspend fun updateCompletionHours(id: String, hours: Double?, updatedAt: Long): Int = 0
        override suspend fun updateProtonDb(id: String, tier: ProtonDbTier, updatedAt: Long): Int = 0
        override suspend fun updateMetadata(
            id: String, title: String, igdbId: Long?, steamAppId: Int?, summary: String?,
            coverUrl: String?, igdbUrl: String?, screenshotUrls: List<String>,
        videos: List<GameVideo>, releaseYear: Int?, releaseDateEpochSec: Long?, genres: List<String>,
            platforms: List<String>, developers: List<String>, publishers: List<String>,
            igdbRating: Float?, protonDbTier: ProtonDbTier?, protonDbUpdatedAt: Long?,
            timeToBeat: IgdbTimeToBeat?, relatedGames: List<RelatedGameRef>,
            similarGames: List<RelatedGameRef>
        ): Int = 0
    }
}
