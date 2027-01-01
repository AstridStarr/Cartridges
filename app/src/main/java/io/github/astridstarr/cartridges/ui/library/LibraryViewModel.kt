// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.astridstarr.cartridges.R
import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.LibrarySort
import io.github.astridstarr.cartridges.domain.rules.filterByStatus
import io.github.astridstarr.cartridges.domain.rules.sortedForLibrary
import io.github.astridstarr.cartridges.ui.components.UiText
import io.github.astridstarr.cartridges.ui.components.mapThrowableToUiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * UI state for the main library screen.
 *
 * [pinnedGames] are the matching pinned favorites surfaced in their own
 * section, while [games] contains the remaining sorted matches. Both lists
 * respect the active search query and status filter. [totalCount] is the size
 * of the complete saved library before filtering so the UI can distinguish an
 * empty library from an empty filter result.
 */
data class LibraryUiState(
    val isLoading: Boolean = true,
    val totalCount: Int = 0,
    val pinnedGames: List<Game> = emptyList(),
    val games: List<Game> = emptyList(),
    val query: String = "",
    val statusFilter: GameStatus? = null,
    val sort: LibrarySort = LibrarySort.DATE_ADDED
) {
    val visibleCount: Int
        get() = pinnedGames.size + games.size

    val isEmptyLibrary: Boolean
        get() = !isLoading && totalCount == 0

    val isFilteredEmpty: Boolean
        get() = !isLoading && totalCount > 0 && visibleCount == 0

    val hasActiveFilters: Boolean
        get() = query.isNotBlank() || statusFilter != null
}

class LibraryViewModel(
    private val repository: LibraryRepository,
    computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {

    private data class FilterState(
        val query: String = "",
        val status: GameStatus? = null,
        val sort: LibrarySort = LibrarySort.DATE_ADDED
    )

    private val filterState = MutableStateFlow(FilterState())

    private val _errorMessage = MutableStateFlow<UiText?>(null)
    val errorMessage: StateFlow<UiText?> = _errorMessage.asStateFlow()

    val uiState: StateFlow<LibraryUiState> = combine(
        repository.observeLibrary(),
        filterState
    ) { allGames, filters ->
        buildUiState(allGames, filters.query, filters.status, filters.sort)
    }.flowOn(computeDispatcher).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = LibraryUiState()
    )

    fun onQueryChange(query: String) {
        filterState.update { it.copy(query = query) }
    }

    fun onStatusFilterChange(status: GameStatus?) {
        filterState.update { it.copy(status = status) }
    }

    fun onSortChange(sort: LibrarySort) {
        filterState.update { it.copy(sort = sort) }
    }

    fun clearFilters() {
        filterState.update { it.copy(query = "", status = null) }
    }

    fun togglePinned(gameId: String) {
        viewModelScope.launch {
            try {
                repository.togglePinned(gameId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _errorMessage.value = mapThrowableToUiText(e, R.string.library_error_action)
            }
        }
    }

    fun consumeError() {
        _errorMessage.value = null
    }

    companion object {
        fun factory(repository: LibraryRepository): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { LibraryViewModel(repository) }
            }

        internal fun buildUiState(
            allGames: List<Game>,
            query: String,
            status: GameStatus?,
            sort: LibrarySort
        ): LibraryUiState {
            val trimmedQuery = query.trim()
            val matching = allGames
                .filter { game -> game.matchesSearch(trimmedQuery) }
                .filterByStatus(status)
                .sortedForLibrary(sort)
            val (pinned, unpinned) = matching.partition { it.isPinned }
            return LibraryUiState(
                isLoading = false,
                totalCount = allGames.size,
                pinnedGames = pinned,
                games = unpinned,
                query = query,
                statusFilter = status,
                sort = sort
            )
        }
    }
}

private fun Game.matchesSearch(query: String): Boolean {
    if (query.isEmpty()) return true
    return title.contains(query, ignoreCase = true) ||
        developers.any { it.contains(query, ignoreCase = true) } ||
        publishers.any { it.contains(query, ignoreCase = true) } ||
        genres.any { it.contains(query, ignoreCase = true) } ||
        platforms.any { it.contains(query, ignoreCase = true) }
}
