// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.MetadataSource
import io.github.astridstarr.cartridges.domain.model.SearchSort
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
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
    val addingGameIds: Set<String> = emptySet()
) {
    /** Display label for the active metadata provider, if a search has resolved. */
    val tierLabel: String?
        get() = source?.displayName

    val showInitialPrompt: Boolean
        get() = !isSearching && errorMessage == null && query.trim().length < SearchViewModel.MIN_QUERY_LENGTH

    val showNoResults: Boolean
        get() = !isSearching && errorMessage == null && lastSearchedQuery.isNotBlank() && results.isEmpty()

    fun isSaved(gameId: String): Boolean = gameId in savedGameIds

    fun isAdding(gameId: String): Boolean = gameId in addingGameIds
}

class SearchViewModel(
    private val repository: LibraryRepository,
    private val debounceMillis: Long = DEFAULT_DEBOUNCE_MILLIS
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private val messageIdCounter = AtomicLong(0L)

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _messageEvent = MutableStateFlow<Pair<Long, String>?>(null)
    val messageEvent: StateFlow<Pair<Long, String>?> = _messageEvent.asStateFlow()

    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            repository.observeSavedGameIds().collect { ids ->
                _uiState.update { state -> state.copy(savedGameIds = ids) }
            }
        }
        viewModelScope.launch {
            repository.cacheVersion.drop(1).collect {
                if (_uiState.value.query.trim().length >= MIN_QUERY_LENGTH) {
                    retry()
                }
            }
        }
    }

    private fun emitMessage(text: String) {
        _messageEvent.value = messageIdCounter.incrementAndGet() to text
        _message.value = text
    }

    /** Updates the query and schedules a debounced metadata search once at least 2 chars are entered. */
    fun onQueryChange(rawQuery: String) {
        searchJob?.cancel()
        val trimmed = rawQuery.trim()
        if (trimmed.length < MIN_QUERY_LENGTH) {
            _uiState.update { state ->
                state.copy(
                    query = rawQuery,
                    isSearching = false,
                    results = emptyList(),
                    source = null,
                    errorMessage = null,
                    lastSearchedQuery = ""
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
                lastSearchedQuery = ""
            )
        }

        val activeSort = _uiState.value.sort
        searchJob = viewModelScope.launch {
            delay(debounceMillis.coerceAtLeast(0L))
            executeSearch(trimmed, activeSort, forceRefresh = false)
        }
    }

    /** Changes the search sort order and immediately re-runs the active query if present. */
    fun onSortChange(sort: SearchSort) {
        if (_uiState.value.sort == sort) return
        _uiState.update { it.copy(sort = sort) }
        val trimmed = _uiState.value.query.trim()
        if (trimmed.length < MIN_QUERY_LENGTH) return
        searchJob?.cancel()
        _uiState.update { state ->
            state.copy(
                isSearching = true,
                results = emptyList(),
                source = null,
                errorMessage = null
            )
        }
        searchJob = viewModelScope.launch {
            executeSearch(trimmed, sort, forceRefresh = false)
        }
    }

    /** Clears the current query and any pending or displayed results. */
    fun clearQuery() {
        onQueryChange("")
    }

    /** Retries the current query immediately, bypassing the repository cache. */
    fun retry() {
        val trimmed = _uiState.value.query.trim()
        if (trimmed.length < MIN_QUERY_LENGTH) return
        searchJob?.cancel()
        _uiState.update { state ->
            state.copy(
                isSearching = true,
                results = emptyList(),
                source = null,
                errorMessage = null
            )
        }
        val activeSort = _uiState.value.sort
        searchJob = viewModelScope.launch {
            executeSearch(trimmed, activeSort, forceRefresh = true)
        }
    }

    /**
     * Quick-adds [game] to the library with the default backlog status.
     * Duplicate and concurrent requests for the same game are ignored.
     */
    fun addToLibrary(game: Game) {
        val current = _uiState.value
        if (game.id in current.savedGameIds || game.id in current.addingGameIds) return

        _uiState.update { state ->
            state.copy(addingGameIds = state.addingGameIds + game.id)
        }
        viewModelScope.launch {
            try {
                repository.addToLibrary(game = game, status = GameStatus.BACKLOG)
                _uiState.update { state ->
                    state.copy(savedGameIds = state.savedGameIds + game.id)
                }
                emitMessage("\"${game.title}\" added to your library")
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
        forceRefresh: Boolean
    ) {
        _uiState.update { state ->
            state.copy(
                isSearching = true,
                errorMessage = null,
                lastSearchedQuery = query
            )
        }
        val boundedQuery = query.take(MAX_QUERY_LENGTH)
        try {
            val result = repository.searchGames(
                query = boundedQuery,
                sort = sort,
                forceRefresh = forceRefresh
            )
            _uiState.update { state ->
                state.copy(
                    isSearching = false,
                    results = result.games,
                    source = result.source,
                    errorMessage = null,
                    lastSearchedQuery = query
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
                    lastSearchedQuery = query
                )
            }
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MILLIS = 350L
        const val MIN_QUERY_LENGTH = 2
        const val MAX_QUERY_LENGTH = 120

        private const val DEFAULT_SEARCH_ERROR =
            "Unable to search games. Check your connection and try again."
        private const val DEFAULT_ADD_ERROR = "Unable to add this game to your library."

        fun factory(
            repository: LibraryRepository,
            debounceMillis: Long = DEFAULT_DEBOUNCE_MILLIS
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { SearchViewModel(repository, debounceMillis) }
        }
    }
}
