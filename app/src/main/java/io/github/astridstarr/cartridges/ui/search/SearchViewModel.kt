// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.astridstarr.cartridges.data.preferences.AppPreferences
import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.MetadataSource
import io.github.astridstarr.cartridges.domain.model.SearchFilters
import io.github.astridstarr.cartridges.domain.model.SearchSort
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * UI state for the game search screen.
 *
 * [source] is the IGDB provider that produced [results] ([MetadataSource.DEFAULT_PROXY]
 * or [MetadataSource.BYOK_IGDB]). [savedGameIds] tracks games already in the
 * library so quick-add switches to "In library", while [addingGameIds] marks
 * quick-add requests currently in flight.
 */
data class SearchUiState(
    val query: String = "",
    val sort: SearchSort = SearchSort.RELEVANT,
    val isSearching: Boolean = false,
    val results: List<Game> = emptyList(),
    val source: MetadataSource? = null,
    val errorMessage: String? = null,
    val lastSearchedQuery: String = "",
    val savedGameIds: Set<String> = emptySet(),
    val addingGameIds: Set<String> = emptySet(),
    val filters: SearchFilters = SearchFilters(),
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val nextOffset: Int = 0,
    val loadMoreError: String? = null
) {
    /** Display label for the active metadata provider, if a search has resolved. */
    val tierLabel: String?
        get() = source?.displayName

    val showInitialPrompt: Boolean
        get() = !isSearching &&
            errorMessage == null &&
            query.trim().length < SearchViewModel.MIN_QUERY_LENGTH &&
            filters.isEmpty

    val showNoResults: Boolean
        get() = !isSearching &&
            errorMessage == null &&
            (lastSearchedQuery.isNotBlank() || !filters.isEmpty) &&
            results.isEmpty()

    fun isSaved(gameId: String): Boolean = gameId in savedGameIds

    fun isAdding(gameId: String): Boolean = gameId in addingGameIds
}

class SearchViewModel(
    private val repository: LibraryRepository,
    private val debounceMillis: Long = DEFAULT_DEBOUNCE_MILLIS,
    private val preferences: AppPreferences? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    val defaultAddStatus: StateFlow<GameStatus?> =
        preferences?.defaultAddStatus?.stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = null
        ) ?: MutableStateFlow<GameStatus?>(null).asStateFlow()

    private val messageIdCounter = AtomicLong(0L)

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _messageEvent = MutableStateFlow<Pair<Long, String>?>(null)
    val messageEvent: StateFlow<Pair<Long, String>?> = _messageEvent.asStateFlow()

    private var searchJob: Job? = null
    private var loadMoreJob: Job? = null

    init {
        viewModelScope.launch {
            repository.observeSavedGameIds().collect { ids ->
                _uiState.update { state -> state.copy(savedGameIds = ids) }
            }
        }
        viewModelScope.launch {
            repository.cacheVersion.drop(1).collect {
                val state = _uiState.value
                if (state.query.trim().length >= MIN_QUERY_LENGTH || !state.filters.isEmpty) {
                    retry()
                }
            }
        }
    }

    private fun hasActiveSearch(query: String, filters: SearchFilters): Boolean =
        query.length >= MIN_QUERY_LENGTH || !filters.isEmpty

    private fun emitMessage(text: String) {
        _messageEvent.value = messageIdCounter.incrementAndGet() to text
        _message.value = text
    }

    /** Updates the query and schedules a debounced metadata search once at least 2 chars are entered. */
    fun onQueryChange(rawQuery: String) {
        searchJob?.cancel()
        loadMoreJob?.cancel()
        val trimmed = rawQuery.trim()
        val activeFilters = _uiState.value.filters.normalized()
        if (!hasActiveSearch(trimmed, activeFilters)) {
            _uiState.update { state ->
                state.copy(
                    query = rawQuery,
                    isSearching = false,
                    results = emptyList(),
                    source = null,
                    errorMessage = null,
                    lastSearchedQuery = "",
                    isLoadingMore = false,
                    hasMore = false,
                    nextOffset = 0,
                    loadMoreError = null
                )
            }
            return
        }

        _uiState.update { state ->
            state.copy(
                query = rawQuery,
                isSearching = true,
                results = emptyList(),
                source = null,
                errorMessage = null,
                lastSearchedQuery = "",
                isLoadingMore = false,
                hasMore = false,
                nextOffset = 0,
                loadMoreError = null
            )
        }

        val activeSort = _uiState.value.sort
        searchJob = viewModelScope.launch {
            delay(debounceMillis.coerceAtLeast(0L))
            executeSearch(trimmed, activeSort, activeFilters, forceRefresh = false)
        }
    }

    /** Changes the search sort order and immediately re-runs the active query if present. */
    fun onSortChange(sort: SearchSort) {
        if (_uiState.value.sort == sort) return
        _uiState.update { it.copy(sort = sort) }
        val state = _uiState.value
        val trimmed = state.query.trim()
        val activeFilters = state.filters.normalized()
        if (!hasActiveSearch(trimmed, activeFilters)) return
        searchJob?.cancel()
        loadMoreJob?.cancel()
        _uiState.update { current ->
            current.copy(
                isSearching = true,
                results = emptyList(),
                source = null,
                errorMessage = null,
                isLoadingMore = false,
                hasMore = false,
                nextOffset = 0,
                loadMoreError = null
            )
        }
        searchJob = viewModelScope.launch {
            executeSearch(trimmed, sort, activeFilters, forceRefresh = false)
        }
    }

    /** Applies new filters and immediately re-runs the search when a query or filter is active. */
    fun onFiltersChange(filters: SearchFilters) {
        val normalized = filters.normalized()
        searchJob?.cancel()
        loadMoreJob?.cancel()
        _uiState.update { it.copy(filters = normalized) }
        val trimmed = _uiState.value.query.trim()
        if (!hasActiveSearch(trimmed, normalized)) {
            _uiState.update { state ->
                state.copy(
                    isSearching = false,
                    results = emptyList(),
                    source = null,
                    errorMessage = null,
                    lastSearchedQuery = "",
                    isLoadingMore = false,
                    hasMore = false,
                    nextOffset = 0,
                    loadMoreError = null
                )
            }
            return
        }
        _uiState.update { state ->
            state.copy(
                isSearching = true,
                results = emptyList(),
                source = null,
                errorMessage = null,
                lastSearchedQuery = "",
                isLoadingMore = false,
                hasMore = false,
                nextOffset = 0,
                loadMoreError = null
            )
        }
        val activeSort = _uiState.value.sort
        searchJob = viewModelScope.launch {
            executeSearch(trimmed, activeSort, normalized, forceRefresh = false)
        }
    }

    /** Clears all active filters and refreshes/clears the search accordingly. */
    fun clearFilters() {
        onFiltersChange(SearchFilters())
    }

    /** Clears the current query and any pending or displayed results. */
    fun clearQuery() {
        onQueryChange("")
    }

    /** Retries the current query or filters immediately, bypassing the repository cache. */
    fun retry() {
        val state = _uiState.value
        val trimmed = state.query.trim()
        val activeFilters = state.filters.normalized()
        if (!hasActiveSearch(trimmed, activeFilters)) return
        searchJob?.cancel()
        loadMoreJob?.cancel()
        _uiState.update { current ->
            current.copy(
                isSearching = true,
                results = emptyList(),
                source = null,
                errorMessage = null,
                isLoadingMore = false,
                hasMore = false,
                nextOffset = 0,
                loadMoreError = null
            )
        }
        searchJob = viewModelScope.launch {
            executeSearch(trimmed, state.sort, activeFilters, forceRefresh = true)
        }
    }

    /** Loads the next page of results using the active query, sort, and filters. */
    fun loadNextPage() {
        val state = _uiState.value
        if (state.isSearching || state.isLoadingMore || !state.hasMore) return
        val trimmed = state.query.trim()
        val activeFilters = state.filters.normalized()
        if (!hasActiveSearch(trimmed, activeFilters)) return
        val offset = state.nextOffset
        val sort = state.sort
        _uiState.update { it.copy(isLoadingMore = true, loadMoreError = null) }
        loadMoreJob = viewModelScope.launch {
            try {
                val result = repository.searchGames(
                    query = trimmed.take(MAX_QUERY_LENGTH),
                    limit = PAGE_SIZE,
                    offset = offset,
                    sort = sort,
                    filters = activeFilters
                )
                _uiState.update { current ->
                    current.copy(
                        results = (current.results + result.games).distinctBy { it.id },
                        source = result.source,
                        isLoadingMore = false,
                        hasMore = result.hasMore,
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
                            ?: DEFAULT_SEARCH_ERROR
                    )
                }
            }
        }
    }

    /**
     * Quick-adds [game] to the library with [status].
     * Duplicate and concurrent requests for the same game are ignored.
     */
    fun addToLibrary(
        game: Game,
        status: GameStatus = GameStatus.BACKLOG,
        setAsDefault: Boolean = false
    ) {
        val current = _uiState.value
        if (game.id in current.savedGameIds || game.id in current.addingGameIds) return

        _uiState.update { state ->
            state.copy(addingGameIds = state.addingGameIds + game.id)
        }
        viewModelScope.launch {
            try {
                repository.addToLibrary(game = game, status = status)
                if (setAsDefault) {
                    runCatching { preferences?.setDefaultAddStatus(status) }
                }
                _uiState.update { state ->
                    state.copy(savedGameIds = state.savedGameIds + game.id)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(
                    e.message?.trim()?.takeIf { it.isNotEmpty() }
                        ?: DEFAULT_ADD_ERROR
                )
            } finally {
                _uiState.update { state ->
                    state.copy(addingGameIds = state.addingGameIds - game.id)
                }
            }
        }
    }

    /** Clears the one-shot snackbar feedback message. */
    fun consumeMessage() {
        _messageEvent.value = null
        _message.value = null
    }

    private suspend fun executeSearch(
        query: String,
        sort: SearchSort,
        filters: SearchFilters,
        forceRefresh: Boolean
    ) {
        _uiState.update { state ->
            state.copy(
                isSearching = true,
                errorMessage = null,
                lastSearchedQuery = query,
                isLoadingMore = false,
                hasMore = false,
                nextOffset = 0,
                loadMoreError = null
            )
        }
        val boundedQuery = query.take(MAX_QUERY_LENGTH)
        try {
            val result = repository.searchGames(
                query = boundedQuery,
                limit = PAGE_SIZE,
                offset = 0,
                sort = sort,
                filters = filters,
                forceRefresh = forceRefresh
            )
            _uiState.update { state ->
                state.copy(
                    isSearching = false,
                    results = result.games,
                    source = result.source,
                    errorMessage = null,
                    lastSearchedQuery = query,
                    isLoadingMore = false,
                    hasMore = result.hasMore,
                    nextOffset = result.nextOffset,
                    loadMoreError = null
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _uiState.update { state ->
                state.copy(
                    isSearching = false,
                    results = emptyList(),
                    source = null,
                    errorMessage = e.message?.trim()?.takeIf { it.isNotEmpty() }
                        ?: DEFAULT_SEARCH_ERROR,
                    lastSearchedQuery = query,
                    isLoadingMore = false,
                    hasMore = false,
                    nextOffset = 0,
                    loadMoreError = null
                )
            }
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MILLIS = 350L
        const val MIN_QUERY_LENGTH = 2
        const val MAX_QUERY_LENGTH = 120
        const val PAGE_SIZE = 20

        private const val DEFAULT_SEARCH_ERROR =
            "Unable to search games. Check your connection and try again."
        private const val DEFAULT_ADD_ERROR = "Unable to add this game to your library."

        fun factory(
            repository: LibraryRepository,
            debounceMillis: Long = DEFAULT_DEBOUNCE_MILLIS,
            preferences: AppPreferences? = null
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { SearchViewModel(repository, debounceMillis, preferences) }
        }
    }
}
