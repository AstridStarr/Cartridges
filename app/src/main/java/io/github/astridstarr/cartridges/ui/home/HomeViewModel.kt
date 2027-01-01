// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.astridstarr.cartridges.R
import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import io.github.astridstarr.cartridges.ui.components.UiText
import io.github.astridstarr.cartridges.ui.components.mapThrowableToUiText
import io.github.astridstarr.cartridges.domain.model.HomeDiscoveryFeed
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * UI state for the Home discovery screen.
 *
 * [feed] holds the latest Home discovery feed. [isLoading] is true while the
 * initial fetch is in flight, [isRefreshing] is true during manual/pull
 * refreshes, and [errorMessage] is set when initial loading fails.
 */
data class HomeUiState(
    val feed: HomeDiscoveryFeed? = null,
    val isLoading: Boolean = true,
    val errorMessage: UiText? = null,
    val isRefreshing: Boolean = false
)

/**
 * Coordinates Home discovery loading, pull-to-refresh, and retry.
 */
class HomeViewModel(
    private val repository: LibraryRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState(isLoading = true))
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val messageIdCounter = AtomicLong(0L)

    private val _message = MutableStateFlow<UiText?>(null)
    val message: StateFlow<UiText?> = _message.asStateFlow()

    private val _messageEvent = MutableStateFlow<Pair<Long, UiText>?>(null)
    val messageEvent: StateFlow<Pair<Long, UiText>?> = _messageEvent.asStateFlow()

    private var loadJob: Job? = null

    init {
        load(forceRefresh = false)
        viewModelScope.launch {
            repository.cacheVersion.drop(1).collect {
                load(forceRefresh = true)
            }
        }
    }

    /** Loads the Home discovery feed, using the repository cache by default. */
    fun load(forceRefresh: Boolean = false) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val hasExistingFeed = _uiState.value.feed?.isEmpty == false
            _uiState.update { state ->
                state.copy(
                    isLoading = !hasExistingFeed,
                    isRefreshing = forceRefresh && hasExistingFeed,
                    errorMessage = null
                )
            }
            try {
                val feed = repository.fetchHomeDiscovery(forceRefresh = forceRefresh)
                _uiState.update { state ->
                    state.copy(
                        feed = feed,
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val err = mapThrowableToUiText(e, R.string.home_error_load)
                if (hasExistingFeed) {
                    _uiState.update { state ->
                        state.copy(isLoading = false, isRefreshing = false)
                    }
                    _messageEvent.value = messageIdCounter.incrementAndGet() to err
                    _message.value = err
                } else {
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            isRefreshing = false,
                            errorMessage = err
                        )
                    }
                }
            }
        }
    }

    /** Forces a fresh Home discovery fetch bypassing the repository cache. */
    fun refresh() {
        val current = _uiState.value
        if (current.isRefreshing || current.isLoading) return
        load(forceRefresh = true)
    }

    /** Clears the one-shot snackbar feedback message. */
    fun consumeMessage() {
        _messageEvent.value = null
        _message.value = null
    }

    companion object {
        fun factory(repository: LibraryRepository): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { HomeViewModel(repository) }
            }
    }
}
