// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import io.github.astridstarr.cartridges.domain.model.BrowseSort
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.HomeSection
import io.github.astridstarr.cartridges.domain.model.SearchFilters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * UI state for the reusable paginated Browse screen.
 */
data class BrowseUiState(
    val title: String,
    val section: HomeSection?,
    val filters: SearchFilters = SearchFilters(),
    val sort: BrowseSort = BrowseSort.POPULAR,
    val games: List<Game> = emptyList(),
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val nextOffset: Int = 0,
    val errorMessage: String? = null,
    val loadMoreError: String? = null
)

/**
 * Coordinates paginated browsing for Home section expansions and future
 * tag/studio/genre/platform browsing.
 */
class BrowseViewModel(
    private val repository: LibraryRepository,
    title: String,
    private val section: HomeSection?,
    filters: SearchFilters = SearchFilters()
) : ViewModel() {

    private val normalizedFilters: SearchFilters = filters.normalized()

    private val _uiState = MutableStateFlow(
        BrowseUiState(
            title = title,
            section = section,
            filters = normalizedFilters,
            sort = BrowseSort.POPULAR,
            isLoading = true
        )
    )
    val uiState: StateFlow<BrowseUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var loadMoreJob: Job? = null

    init {
        loadInitial(forceRefresh = false)
        viewModelScope.launch {
            repository.cacheVersion.drop(1).collect {
                loadInitial(forceRefresh = true)
            }
        }
    }

    private fun loadInitial(forceRefresh: Boolean = false, isRefresh: Boolean = false) {
        loadJob?.cancel()
        loadMoreJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update { state ->
                val refreshInPlace = isRefresh && state.games.isNotEmpty()
                state.copy(
                    isLoading = !refreshInPlace,
                    isRefreshing = refreshInPlace,
                    isLoadingMore = false,
                    errorMessage = null,
                    loadMoreError = null
                )
            }
            try {
                val result = repository.browseGames(
                    section = section,
                    filters = normalizedFilters,
                    limit = PAGE_SIZE,
                    offset = 0,
                    sort = _uiState.value.sort,
                    forceRefresh = forceRefresh
                )
                _uiState.update { state ->
                    state.copy(
                        games = result.games,
                        isLoading = false,
                        isRefreshing = false,
                        isLoadingMore = false,
                        hasMore = result.hasMore,
                        nextOffset = result.nextOffset,
                        errorMessage = null,
                        loadMoreError = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        isRefreshing = false,
                        isLoadingMore = false,
                        errorMessage = e.message?.trim()?.takeIf { it.isNotEmpty() }
                            ?: DEFAULT_ERROR_MESSAGE
                    )
                }
            }
        }
    }

    /** Loads the next page of browse results, appending deduplicated games. */
    fun loadNextPage() {
        val state = _uiState.value
        if (state.isLoading || state.isLoadingMore || !state.hasMore) return
        val requestOffset = state.nextOffset
        if (requestOffset <= 0) return
        val sort = state.sort
        _uiState.update { it.copy(isLoadingMore = true, loadMoreError = null) }
        loadMoreJob = viewModelScope.launch {
            try {
                val result = repository.browseGames(
                    section = section,
                    filters = normalizedFilters,
                    limit = PAGE_SIZE,
                    offset = requestOffset,
                    sort = sort
                )
                _uiState.update { current ->
                    val merged = (current.games + result.games).distinctBy { it.id }
                    val advanced = result.nextOffset > requestOffset
                    current.copy(
                        games = merged,
                        isLoadingMore = false,
                        hasMore = result.hasMore && result.games.isNotEmpty() && advanced,
                        nextOffset = result.nextOffset,
                        loadMoreError = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { current ->
                    current.copy(
                        isLoadingMore = false,
                        loadMoreError = e.message?.trim()?.takeIf { it.isNotEmpty() }
                            ?: DEFAULT_ERROR_MESSAGE
                    )
                }
            }
        }
    }

    /** Retries the initial browse load, bypassing the repository cache. */
    fun retry() {
        loadInitial(forceRefresh = true)
    }

    /** Refreshes the current browse results in place, bypassing the cache. */
    fun refresh() {
        val state = _uiState.value
        if (state.isLoading || state.isRefreshing) return
        loadInitial(forceRefresh = true, isRefresh = true)
    }

    /** Changes the sort order and reloads from the first page. */
    fun onSortChange(sort: BrowseSort) {
        if (_uiState.value.sort == sort) return
        _uiState.update { it.copy(sort = sort) }
        loadInitial(forceRefresh = false)
    }

    companion object {
        const val PAGE_SIZE = 24
        private const val DEFAULT_ERROR_MESSAGE =
            "Unable to load games. Check your connection and try again."

        fun factory(
            repository: LibraryRepository,
            title: String,
            section: HomeSection?,
            filters: SearchFilters = SearchFilters()
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                BrowseViewModel(
                    repository = repository,
                    title = title,
                    section = section,
                    filters = filters
                )
            }
        }
    }
}
