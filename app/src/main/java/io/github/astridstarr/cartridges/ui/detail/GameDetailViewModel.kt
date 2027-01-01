// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.astridstarr.cartridges.data.preferences.AppPreferences
import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameStatus
import java.math.BigDecimal
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * One-shot snackbar event with a unique [id] so identical consecutive messages
 * are never deduplicated and removals can expose an Undo action.
 */
data class DetailFeedback(
    val id: Long,
    val message: String,
    val canUndoRemoval: Boolean = false
)

/**
 * UI state for the game detail screen.
 *
 * [game] may be an unsaved metadata preview until the user adds it to the
 * library. [isSaved] gates personal library mutations, while [notesDirty] and
 * [completionHoursDirty] protect in-progress edits from Room emissions.
 */
data class GameDetailUiState(
    val gameId: String = "",
    val game: Game? = null,
    val isLoading: Boolean = true,
    val isHydrating: Boolean = false,
    val isRefreshing: Boolean = false,
    val isUpdatingLibrary: Boolean = false,
    val isSavingNotes: Boolean = false,
    val isSavingCompletionHours: Boolean = false,
    val isSaved: Boolean = false,
    val notesDraft: String = "",
    val notesDirty: Boolean = false,
    val completionHoursDraft: String = "",
    val completionHoursDirty: Boolean = false,
    val completionHoursError: Boolean = false,
    val errorMessage: String? = null
) {
    val hasScreenshots: Boolean
        get() = game?.screenshotUrls?.isNotEmpty() == true

    val canSaveNotes: Boolean
        get() = isSaved && notesDirty && !isSavingNotes

    val hasTimeToBeat: Boolean
        get() = game?.timeToBeat?.hasAnyEstimate == true

    val canSaveCompletionHours: Boolean
        get() = isSaved && completionHoursDirty && !completionHoursError && !isSavingCompletionHours

    val hasUserData: Boolean
        get() = game != null && (
            game.userRating != null ||
                !game.userNotes.isNullOrBlank() ||
                game.userCompletionHours != null
            )
}

class GameDetailViewModel(
    private val repository: LibraryRepository,
    private val gameId: String,
    private val preferences: AppPreferences? = null
) : ViewModel() {

    private data class ParsedHours(val value: Double?, val isValid: Boolean)

    private val messageIdCounter = AtomicLong(0L)

    private val initialPreviewState = repository.getCachedGamePreviewState(gameId)

    private val _uiState = MutableStateFlow(
        if (initialPreviewState != null) {
            val initialPreview = initialPreviewState.game
            val isSaved = initialPreviewState.isSaved
            GameDetailUiState(
                gameId = gameId,
                game = initialPreview,
                isLoading = false,
                isHydrating = initialPreview.needsDetailHydration(),
                isSaved = isSaved,
                notesDraft = if (isSaved) initialPreview.userNotes.orEmpty() else "",
                completionHoursDraft = if (isSaved) {
                    formatCompletionHours(initialPreview.userCompletionHours)
                } else {
                    ""
                }
            )
        } else {
            GameDetailUiState(gameId = gameId)
        }
    )
    val uiState: StateFlow<GameDetailUiState> = _uiState.asStateFlow()

    private val _feedback = MutableStateFlow<DetailFeedback?>(null)
    val feedback: StateFlow<DetailFeedback?> = _feedback.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val defaultAddStatus: StateFlow<GameStatus?> =
        preferences?.defaultAddStatus?.stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = null
        ) ?: MutableStateFlow<GameStatus?>(null).asStateFlow()

    private var hydrationJob: Job? = null
    private var notesSaveJob: Job? = null
    private var lastRemovedSnapshot: Game? = null

    init {
        observeSavedGame()
        loadInitial()
    }

    private fun observeSavedGame() {
        viewModelScope.launch {
            repository.observeGame(gameId).collect { saved ->
                if (saved == null) {
                    _uiState.update { state ->
                        if (!state.isSaved) return@update state
                        state.copy(
                            game = state.game?.asMetadataPreview(),
                            isSaved = false,
                            notesDraft = "",
                            notesDirty = false,
                            completionHoursDraft = "",
                            completionHoursDirty = false,
                            completionHoursError = false
                        )
                    }
                    return@collect
                }
                _uiState.update { state ->
                    state.copy(
                        game = saved,
                        isSaved = true,
                        isLoading = false,
                        errorMessage = null,
                        notesDraft = if (state.notesDirty) {
                            state.notesDraft
                        } else {
                            saved.userNotes.orEmpty()
                        },
                        completionHoursDraft = if (state.completionHoursDirty) {
                            state.completionHoursDraft
                        } else {
                            formatCompletionHours(saved.userCompletionHours)
                        }
                    )
                }
            }
        }
    }

    private fun loadInitial() {
        hydrationJob?.cancel()
        hydrationJob = viewModelScope.launch {
            try {
                val saved = repository.getGame(gameId)
                if (saved != null) {
                    val needsHydration = saved.hasIgdbIdentifier() && saved.needsDetailHydration()
                    _uiState.update { state ->
                        state.copy(
                            game = saved,
                            isSaved = true,
                            isLoading = false,
                            isHydrating = needsHydration,
                            errorMessage = null,
                            notesDraft = if (state.notesDirty) state.notesDraft else saved.userNotes.orEmpty(),
                            completionHoursDraft = if (state.completionHoursDirty) {
                                state.completionHoursDraft
                            } else {
                                formatCompletionHours(saved.userCompletionHours)
                            }
                        )
                    }
                    if (!needsHydration && saved.hasIgdbIdentifier() && saved.igdbUrl.isNullOrBlank()) {
                        viewModelScope.launch {
                            val backfilled = runCatching {
                                repository.fetchGameDetails(saved, forceRefresh = false)
                            }.getOrNull()?.game?.igdbUrl?.takeIf { it.isNotBlank() } ?: return@launch
                            _uiState.update { latest ->
                                val current = latest.game
                                if (latest.isSaved && current != null && current.id == saved.id && current.igdbUrl.isNullOrBlank()) {
                                    latest.copy(game = current.copy(igdbUrl = backfilled))
                                } else {
                                    latest
                                }
                            }
                        }
                    }
                    val hydrated = try {
                        hydrateIfThin(saved)
                    } finally {
                        _uiState.update { it.copy(isHydrating = false) }
                    }
                    enrichIfNeeded(hydrated)
                    return@launch
                }

                if (_uiState.value.game != null) {
                    _uiState.update { it.copy(isHydrating = true) }
                }
                val detail = repository.fetchGameDetails(gameId, forceRefresh = false)
                if (detail == null) {
                    _uiState.update { state ->
                        if (state.isSaved) return@update state.copy(isLoading = false, isHydrating = false)
                        if (state.game != null) {
                            state.copy(isLoading = false, isHydrating = false)
                        } else {
                            state.copy(
                                isLoading = false,
                                isHydrating = false,
                                errorMessage = DEFAULT_NOT_FOUND
                            )
                        }
                    }
                    return@launch
                }
                val enriched = repository.enrichGame(detail.game)
                _uiState.update { state ->
                    if (state.isSaved) {
                        state.copy(isLoading = false, isHydrating = false, errorMessage = null)
                    } else {
                        state.copy(
                            game = enriched,
                            isSaved = false,
                            isLoading = false,
                            isHydrating = false,
                            errorMessage = null,
                            notesDraft = "",
                            notesDirty = false,
                            completionHoursDraft = "",
                            completionHoursDirty = false,
                            completionHoursError = false
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_LOAD_ERROR
                var emittedFallbackToast = false
                _uiState.update { state ->
                    if (state.isSaved) return@update state.copy(isLoading = false, isHydrating = false)
                    if (state.game != null) {
                        emittedFallbackToast = true
                        state.copy(isLoading = false, isHydrating = false)
                    } else {
                        state.copy(
                            isLoading = false,
                            isHydrating = false,
                            errorMessage = msg
                        )
                    }
                }
                if (emittedFallbackToast) {
                    emitMessage(msg)
                }
            }
        }
    }

    /** Retries loading the game when the initial lookup failed. */
    fun retryLoad() {
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        loadInitial()
    }

    /** Refreshes metadata from IGDB and ProtonDB when an IGDB identifier is available. */
    fun refresh() {
        val state = _uiState.value
        if (state.isRefreshing) return
        val currentGame = state.game
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }
            try {
                val hasIgdbId = currentGame == null || currentGame.hasIgdbIdentifier()
                val detail = if (hasIgdbId) {
                    repository.fetchGameDetails(gameId, forceRefresh = true)
                } else {
                    null
                }
                val isCurrentlySaved = _uiState.value.isSaved
                val enriched = if (isCurrentlySaved) {
                    repository.enrichSavedGame(gameId, forceRefresh = true)
                } else {
                    detail?.game?.let { repository.enrichGame(it, forceRefresh = true) }
                }
                if (enriched != null) {
                    _uiState.update { latest ->
                        // Guard against a concurrent removeFromLibrary while refresh was running.
                        if (isCurrentlySaved && !latest.isSaved) {
                            latest.copy(game = enriched.asMetadataPreview(), errorMessage = null)
                        } else if (!isCurrentlySaved && latest.isSaved) {
                            latest.copy(errorMessage = null)
                        } else {
                            latest.copy(game = enriched, errorMessage = null)
                        }
                    }
                }
                when {
                    !hasIgdbId -> emitMessage(DEFAULT_LEGACY_REFRESH_MESSAGE)
                    detail == null && enriched == null ->
                        _uiState.update { it.copy(errorMessage = DEFAULT_NOT_FOUND) }
                    else -> emitMessage(DEFAULT_REFRESH_SUCCESS)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(
                    e.message?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_REFRESH_ERROR
                )
            } finally {
                _uiState.update { it.copy(isRefreshing = false) }
            }
        }
    }

    /** Saves an unsaved metadata preview into the library. */
    fun addToLibrary(
        status: GameStatus = GameStatus.BACKLOG,
        setAsDefault: Boolean = false
    ) {
        val state = _uiState.value
        val game = state.game ?: return
        if (state.isSaved || state.isUpdatingLibrary) return
        _uiState.update { it.copy(isUpdatingLibrary = true) }
        viewModelScope.launch {
            try {
                lastRemovedSnapshot = null
                val saved = repository.addToLibrary(
                    game = game,
                    status = status
                )
                if (setAsDefault) {
                    runCatching { preferences?.setDefaultAddStatus(status) }
                }
                _uiState.update { latest ->
                    latest.copy(
                        game = saved,
                        isSaved = true,
                        isUpdatingLibrary = false,
                        errorMessage = null,
                        notesDraft = saved.userNotes.orEmpty(),
                        notesDirty = false,
                        completionHoursDraft = formatCompletionHours(saved.userCompletionHours),
                        completionHoursDirty = false,
                        completionHoursError = false
                    )
                }
                enrichIfNeeded(saved)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isUpdatingLibrary = false) }
                emitMessage(e.message?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_ADD_ERROR)
            }
        }
    }

    /** Updates the play status of the saved game. */
    fun updateStatus(status: GameStatus) {
        requireSaved {
            repository.updateStatus(gameId, status)
        }
    }

    /** Removes the game from the library while keeping the detail preview open and enabling Undo. */
    fun removeFromLibrary() {
        val state = _uiState.value
        val game = state.game ?: return
        if (!state.isSaved || state.isUpdatingLibrary) return
        hydrationJob?.cancel()
        _uiState.update { it.copy(isUpdatingLibrary = true) }
        viewModelScope.launch {
            try {
                val snapshot = repository.getGame(gameId) ?: game
                val removed = repository.removeGame(gameId)
                if (removed) {
                    lastRemovedSnapshot = snapshot
                    _uiState.update { latest ->
                        val current = latest.game ?: snapshot
                        latest.copy(
                            game = current.asMetadataPreview(),
                            isSaved = false,
                            isUpdatingLibrary = false,
                            notesDraft = "",
                            notesDirty = false,
                            completionHoursDraft = "",
                            completionHoursDirty = false,
                            completionHoursError = false
                        )
                    }
                } else {
                    _uiState.update { it.copy(isUpdatingLibrary = false) }
                    emitMessage(DEFAULT_NOT_FOUND)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isUpdatingLibrary = false) }
                emitMessage(e.message?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_REMOVE_ERROR)
            }
        }
    }

    /** Restores the exact snapshot captured by the most recent [removeFromLibrary]. */
    fun undoRemoveFromLibrary() {
        val snapshot = lastRemovedSnapshot ?: return
        val state = _uiState.value
        if (state.isSaved || state.isUpdatingLibrary) return
        lastRemovedSnapshot = null
        _uiState.update { it.copy(isUpdatingLibrary = true) }
        viewModelScope.launch {
            try {
                val restored = repository.saveGame(snapshot)
                _uiState.update { latest ->
                    latest.copy(
                        game = restored,
                        isSaved = true,
                        isUpdatingLibrary = false,
                        errorMessage = null,
                        notesDraft = restored.userNotes.orEmpty(),
                        notesDirty = false,
                        completionHoursDraft = formatCompletionHours(restored.userCompletionHours),
                        completionHoursDirty = false,
                        completionHoursError = false
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isUpdatingLibrary = false) }
                emitMessage(e.message?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_ADD_ERROR)
            }
        }
    }

    /** Updates the half-star rating of the saved game. */
    fun updateRating(rating: Float?) {
        requireSaved {
            repository.updateRating(gameId, rating)
        }
    }

    /** Toggles whether the saved game is pinned atomically. */
    fun togglePinned() {
        if (!_uiState.value.isSaved) {
            emitMessage(DEFAULT_NOT_SAVED)
            return
        }
        requireSaved {
            repository.togglePinned(gameId)
        }
    }

    /** Updates the in-progress notes draft and schedules debounced auto-save. */
    fun onNotesChange(text: String) {
        _uiState.update { state ->
            val savedNotes = state.game?.userNotes.orEmpty()
            state.copy(
                notesDraft = text,
                notesDirty = text != savedNotes
            )
        }
        notesSaveJob?.cancel()
        if (_uiState.value.isSaved && _uiState.value.notesDirty) {
            notesSaveJob = viewModelScope.launch {
                delay(NOTES_AUTOSAVE_DEBOUNCE_MS)
                persistNotesInternal(emitFeedback = false)
            }
        }
    }

    /** Persists the current personal notes draft without clobbering concurrent typing. */
    fun saveNotes() {
        notesSaveJob?.cancel()
        val state = _uiState.value
        if (!state.isSaved) {
            emitMessage(DEFAULT_NOT_SAVED)
            return
        }
        if (!state.notesDirty || state.isSavingNotes) return
        viewModelScope.launch {
            persistNotesInternal(emitFeedback = true)
        }
    }

    /** Flushes any pending notes edit before the ViewModel is torn down. */
    fun flushNotesOnExit() {
        notesSaveJob?.cancel()
        val state = _uiState.value
        if (!state.isSaved || !state.notesDirty) return
        val draft = state.notesDraft
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching { repository.updateNotes(gameId, draft) }
        }
    }

    private suspend fun persistNotesInternal(emitFeedback: Boolean) {
        val state = _uiState.value
        if (!state.isSaved || !state.notesDirty || state.isSavingNotes) return
        val draft = state.notesDraft
        _uiState.update { it.copy(isSavingNotes = true) }
        try {
            val updated = repository.updateNotes(gameId, draft)
            if (updated != null) {
                val savedText = updated.userNotes.orEmpty()
                _uiState.update { latest ->
                    if (!latest.isSaved) {
                        latest.copy(isSavingNotes = false)
                    } else if (latest.notesDraft == draft) {
                        latest.copy(
                            game = updated,
                            notesDraft = savedText,
                            notesDirty = false,
                            isSavingNotes = false
                        )
                    } else {
                        latest.copy(
                            game = updated,
                            notesDirty = latest.notesDraft != savedText,
                            isSavingNotes = false
                        )
                    }
                }
                if (emitFeedback) emitMessage(DEFAULT_NOTES_SAVED)
            } else {
                _uiState.update { it.copy(isSavingNotes = false) }
                if (emitFeedback) emitMessage(DEFAULT_NOT_FOUND)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _uiState.update { it.copy(isSavingNotes = false) }
            emitMessage(e.message?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_SAVE_ERROR)
        }
    }

    override fun onCleared() {
        flushNotesOnExit()
    }

    /**
     * Updates the user's completion time draft in hours for the saved game.
     * [text] is validated as a positive decimal number; blank clears the value.
     */
    fun onCompletionHoursChange(text: String) {
        _uiState.update { state ->
            val savedText = formatCompletionHours(state.game?.userCompletionHours)
            val completionHoursError = text.isNotBlank() && !parseCompletionHours(text).isValid
            state.copy(
                completionHoursDraft = text,
                completionHoursDirty = text != savedText,
                completionHoursError = completionHoursError
            )
        }
    }

    /** Persists the completion hours draft without clobbering concurrent typing. */
    fun saveCompletionHours() {
        val state = _uiState.value
        if (!state.isSaved) {
            emitMessage(DEFAULT_NOT_SAVED)
            return
        }
        if (state.isSavingCompletionHours) return
        val draft = state.completionHoursDraft
        val parsed = parseCompletionHours(draft)
        if (!parsed.isValid) {
            _uiState.update { it.copy(completionHoursError = true) }
            emitMessage(DEFAULT_COMPLETION_INVALID)
            return
        }
        val hours = parsed.value
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingCompletionHours = true) }
            try {
                val updated = repository.updateUserCompletionHours(gameId, hours)
                if (updated != null) {
                    val savedText = formatCompletionHours(updated.userCompletionHours)
                    _uiState.update { latest ->
                        if (!latest.isSaved) {
                            latest.copy(isSavingCompletionHours = false)
                        } else if (latest.completionHoursDraft == draft) {
                            latest.copy(
                                game = updated,
                                completionHoursDraft = savedText,
                                completionHoursDirty = false,
                                completionHoursError = false,
                                isSavingCompletionHours = false
                            )
                        } else {
                            latest.copy(
                                game = updated,
                                completionHoursDirty = latest.completionHoursDraft != savedText,
                                isSavingCompletionHours = false
                            )
                        }
                    }
                    emitMessage(DEFAULT_COMPLETION_SAVED)
                } else {
                    _uiState.update { it.copy(isSavingCompletionHours = false) }
                    emitMessage(DEFAULT_NOT_FOUND)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSavingCompletionHours = false) }
                emitMessage(e.message?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_SAVE_ERROR)
            }
        }
    }

    /** Clears the one-shot snackbar feedback message. */
    fun consumeMessage() {
        _feedback.value = null
        _message.value = null
    }

    private fun emitMessage(text: String, canUndoRemoval: Boolean = false) {
        _feedback.value = DetailFeedback(
            id = messageIdCounter.incrementAndGet(),
            message = text,
            canUndoRemoval = canUndoRemoval
        )
        _message.value = text
    }

    private fun requireSaved(action: suspend () -> Game?) {
        if (!_uiState.value.isSaved) {
            emitMessage(DEFAULT_NOT_SAVED)
            return
        }
        viewModelScope.launch {
            try {
                val updated = action()
                if (updated != null) {
                    _uiState.update { state ->
                        if (!state.isSaved) state else state.copy(game = updated)
                    }
                } else {
                    emitMessage(DEFAULT_NOT_FOUND)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(e.message?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_SAVE_ERROR)
            }
        }
    }

    private suspend fun hydrateIfThin(saved: Game): Game {
        if (!saved.hasIgdbIdentifier() || !saved.needsDetailHydration()) {
            return saved
        }
        val hydrated = try {
            repository.fetchGameDetails(saved, forceRefresh = false)?.game
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return saved
        _uiState.update { state ->
            if (!state.isSaved) state.copy(game = hydrated.asMetadataPreview()) else state.copy(game = hydrated)
        }
        return hydrated
    }

    private suspend fun enrichIfNeeded(game: Game) {
        val needsProton = game.protonDbTier == null && (game.steamAppId ?: 0) > 0
        if (!needsProton) return
        val wasSaved = _uiState.value.isSaved
        val enriched = if (wasSaved) {
            repository.enrichSavedGame(game.id)
        } else {
            repository.enrichGame(game)
        } ?: return
        _uiState.update { state ->
            if (wasSaved && !state.isSaved) state else state.copy(game = enriched)
        }
    }

    private fun Game.hasIgdbIdentifier(): Boolean =
        (igdbId != null && igdbId > 0L) || Game.parseIgdbId(id) != null

    private fun Game.needsDetailHydration(): Boolean =
        screenshotUrls.isEmpty() &&
            videos.isEmpty() &&
            developers.isEmpty() &&
            timeToBeat == null &&
            relatedGames.isEmpty() &&
            similarGames.isEmpty()

    private fun formatCompletionHours(hours: Double?): String {
        if (hours == null || !hours.isFinite()) return ""
        return BigDecimal.valueOf(hours).stripTrailingZeros().toPlainString()
    }

    private fun parseCompletionHours(text: String): ParsedHours =
        when (val normalized = text.trim().replace(',', '.')) {
            "" -> ParsedHours(null, true)
            else -> {
                val value = normalized.toDoubleOrNull()
                if (value == null || !value.isFinite() || value <= 0.0 || value > LibraryRepository.MAX_COMPLETION_HOURS) {
                    ParsedHours(null, false)
                } else {
                    ParsedHours(value, true)
                }
            }
        }

    companion object {
        private const val DEFAULT_NOT_FOUND =
            "This game could not be found. Try refreshing or search again."
        private const val DEFAULT_LOAD_ERROR =
            "Unable to load game details. Check your connection and try again."
        private const val DEFAULT_REFRESH_ERROR =
            "Unable to refresh game details."
        private const val DEFAULT_REFRESH_SUCCESS = "Game details refreshed"
        private const val DEFAULT_LEGACY_REFRESH_MESSAGE =
            "Remote IGDB refresh is unavailable for legacy non-IGDB entries."
        private const val DEFAULT_ADD_ERROR = "Unable to add this game to your library."
        private const val DEFAULT_REMOVE_ERROR = "Unable to remove this game from your library."
        private const val DEFAULT_SAVE_ERROR = "Unable to save your changes. Try again."
        private const val DEFAULT_NOTES_SAVED = "Notes saved"
        private const val DEFAULT_NOT_SAVED = "Add this game to your library first."
        private const val DEFAULT_COMPLETION_SAVED = "Completion time saved"
        private const val NOTES_AUTOSAVE_DEBOUNCE_MS = 600L
        private const val DEFAULT_COMPLETION_INVALID =
            "Enter a positive number of hours."

        fun factory(
            repository: LibraryRepository,
            gameId: String,
            preferences: AppPreferences? = null
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { GameDetailViewModel(repository, gameId, preferences) }
            }
    }
}
