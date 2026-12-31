// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.astridstarr.cartridges.data.backup.BackupFileStore
import io.github.astridstarr.cartridges.data.backup.BackupImportMode
import io.github.astridstarr.cartridges.data.backup.BackupImportResult
import io.github.astridstarr.cartridges.data.backup.BackupImportSummary
import io.github.astridstarr.cartridges.data.backup.BackupManager
import io.github.astridstarr.cartridges.data.preferences.AppPreferences
import io.github.astridstarr.cartridges.data.remote.ProxyIgdbClient
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.MetadataProviderMode
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch


/**
 * UI state for the settings screen.
 *
 * The editable draft fields ([providerMode], [customProxyUrl], [byokClientId],
 * [byokClientSecret]) are loaded once from DataStore and only persisted when
 * the user saves. [byokCredentialsError] and [customProxyUrlError] carry inline validation feedback. [isExporting] and
 * [isImporting] guard SAF backup work while one-shot snackbar feedback flows
 * through [SettingsViewModel.message].
 */
data class SettingsUiState(
    val isLoading: Boolean = true,
    val providerMode: MetadataProviderMode = MetadataProviderMode.DEFAULT_PROXY,
    val customProxyUrl: String = "",
    val customProxyUrlError: String? = null,
    val byokClientId: String = "",
    val byokClientSecret: String = "",
    val byokCredentialsError: String? = null,
    val showNsfw: Boolean = false,
    val hapticsEnabled: Boolean = true,
    val defaultAddStatus: GameStatus? = null,
    val isSavingSettings: Boolean = false,
    val isExporting: Boolean = false,
    val isImporting: Boolean = false
) {
    val isBusy: Boolean
        get() = isSavingSettings || isExporting || isImporting

    val canEdit: Boolean
        get() = !isLoading && !isBusy

    val hasByokCredentialsInput: Boolean
        get() = byokClientId.isNotBlank() && byokClientSecret.isNotBlank()

    override fun toString(): String =
        "SettingsUiState(isLoading=$isLoading, providerMode=$providerMode, " +
            "customProxyUrl=$customProxyUrl, customProxyUrlError=$customProxyUrlError, " +
            "byokClientId=${if (byokClientId.isBlank()) "" else "REDACTED"}, " +
            "byokClientSecret=${if (byokClientSecret.isBlank()) "" else "REDACTED"}, " +
            "byokCredentialsError=$byokCredentialsError, showNsfw=$showNsfw, " +
            "hapticsEnabled=$hapticsEnabled, defaultAddStatus=$defaultAddStatus, " +
            "isSavingSettings=$isSavingSettings, isExporting=$isExporting, isImporting=$isImporting)"
}

/**
 * Coordinates provider settings persistence and SAF-backed JSON backup
 * export/import actions for the settings screen.
 */
class SettingsViewModel(
    private val preferences: AppPreferences,
    private val backupManager: BackupManager,
    private val backupFileStore: BackupFileStore,
    private val onSettingsSaved: () -> Unit = {}
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private val messageIdCounter = AtomicLong(0L)

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _messageEvent = MutableStateFlow<Pair<Long, String>?>(null)
    val messageEvent: StateFlow<Pair<Long, String>?> = _messageEvent.asStateFlow()

    private fun emitMessage(text: String) {
        _messageEvent.value = messageIdCounter.incrementAndGet() to text
        _message.value = text
    }

    init {
        loadSettings()
    }

    private fun loadSettings() {
        viewModelScope.launch {
            try {
                val settings = preferences.settings.first()
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        providerMode = settings.providerMode,
                        customProxyUrl = settings.customProxyUrl,
                        byokClientId = settings.byokTwitchClientId,
                        byokClientSecret = settings.byokTwitchClientSecret,
                        showNsfw = settings.showNsfw,
                        hapticsEnabled = settings.hapticsEnabled,
                        defaultAddStatus = settings.defaultAddStatus
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false) }
                emitMessage(
                    e.message?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { "Unable to load settings: $it" }
                        ?: LOAD_ERROR_MESSAGE
                )
            }
        }
    }

    fun onProviderModeChange(mode: MetadataProviderMode) {
        _uiState.update { state ->
            state.copy(
                providerMode = mode,
                byokCredentialsError = null,
                customProxyUrlError = null
            )
        }
    }

    fun onCustomProxyUrlChange(value: String) {
        _uiState.update { state ->
            state.copy(customProxyUrl = value, customProxyUrlError = null)
        }
    }

    fun onByokClientIdChange(value: String) {
        _uiState.update { state ->
            state.copy(byokClientId = value, byokCredentialsError = null)
        }
    }

    fun onByokClientSecretChange(value: String) {
        _uiState.update { state ->
            state.copy(byokClientSecret = value, byokCredentialsError = null)
        }
    }

    /** Persists the NSFW visibility toggle immediately and refreshes metadata caches. */
    fun onShowNsfwChange(enabled: Boolean) {
        val current = _uiState.value
        if (current.isLoading || current.showNsfw == enabled) return
        _uiState.update { it.copy(showNsfw = enabled) }
        viewModelScope.launch {
            try {
                preferences.setShowNsfw(enabled)
                onSettingsSaved()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(showNsfw = !enabled) }
                emitMessage(
                    e.message?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { "Unable to save settings: $it" }
                        ?: SAVE_ERROR_MESSAGE
                )
            }
        }
    }

    /** Persists the haptics toggle immediately; does not affect metadata caches. */
    fun onHapticsEnabledChange(enabled: Boolean) {
        val current = _uiState.value
        if (current.isLoading || current.hapticsEnabled == enabled) return
        _uiState.update { it.copy(hapticsEnabled = enabled) }
        viewModelScope.launch {
            try {
                preferences.setHapticsEnabled(enabled)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(hapticsEnabled = !enabled) }
                emitMessage(
                    e.message?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { "Unable to save settings: $it" }
                        ?: SAVE_ERROR_MESSAGE
                )
            }
        }
    }

    /** Persists the default status for newly added games; does not affect metadata caches. */
    fun onDefaultAddStatusChange(status: GameStatus?) {
        val current = _uiState.value
        if (current.isLoading || current.defaultAddStatus == status) return
        val previous = current.defaultAddStatus
        _uiState.update { it.copy(defaultAddStatus = status) }
        viewModelScope.launch {
            try {
                preferences.setDefaultAddStatus(status)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(defaultAddStatus = previous) }
                emitMessage(
                    e.message?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { "Unable to save settings: $it" }
                        ?: SAVE_ERROR_MESSAGE
                )
            }
        }
    }

    /**
     * Validates and persists the draft provider settings. Validation failures
     * set inline field errors and leave stored preferences untouched.
     */
    fun saveSettings() {
        val current = _uiState.value
        if (current.isLoading || current.isBusy) return

        val trimmedClientId = current.byokClientId.trim()
        val trimmedClientSecret = current.byokClientSecret.trim()
        val trimmedCustomProxyUrl = current.customProxyUrl.trim()

        val byokError = if (current.providerMode == MetadataProviderMode.BYOK_IGDB) {
            when {
                trimmedClientId.isNotEmpty() != trimmedClientSecret.isNotEmpty() ->
                    INCOMPLETE_BYOK_MESSAGE
                trimmedClientId.isEmpty() || trimmedClientSecret.isEmpty() ->
                    BYOK_REQUIRED_MESSAGE
                else -> null
            }
        } else {
            null
        }
        val normalizedCustomProxyUrl = ProxyIgdbClient.normalizeProxyBaseUrl(
            trimmedCustomProxyUrl
        )
        val customProxyError = if (current.providerMode == MetadataProviderMode.CUSTOM_PROXY) {
            when {
                trimmedCustomProxyUrl.isEmpty() -> CUSTOM_PROXY_REQUIRED_MESSAGE
                normalizedCustomProxyUrl == null -> INVALID_CUSTOM_PROXY_MESSAGE
                else -> null
            }
        } else {
            null
        }
        val effectiveCustomProxyUrl = when {
            current.providerMode == MetadataProviderMode.CUSTOM_PROXY ->
                normalizedCustomProxyUrl.orEmpty()

            trimmedCustomProxyUrl.isEmpty() || normalizedCustomProxyUrl != null ->
                normalizedCustomProxyUrl.orEmpty()

            // Drop an invalid hidden draft rather than blocking save with an
            // invisible validation error.
            else -> ""
        }
        // When saving any non-BYOK mode, clear any incomplete/partial hidden draft
        // rather than blocking save with an invisible validation error.
        val partialByokDraft =
            trimmedClientId.isNotEmpty() != trimmedClientSecret.isNotEmpty()
        val clearPartialByok =
            current.providerMode != MetadataProviderMode.BYOK_IGDB && partialByokDraft
        val effectiveClientId = if (clearPartialByok) "" else trimmedClientId
        val effectiveClientSecret = if (clearPartialByok) "" else trimmedClientSecret

        if (byokError != null) {
            _uiState.update { state ->
                state.copy(byokCredentialsError = byokError)
            }
            return
        }
        if (customProxyError != null) {
            _uiState.update { state ->
                state.copy(customProxyUrlError = customProxyError)
            }
            return
        }

        _uiState.update { state ->
            state.copy(
                isSavingSettings = true,
                byokCredentialsError = null,
                customProxyUrlError = null
            )
        }
        viewModelScope.launch {
            try {
                preferences.setProviderMode(current.providerMode)
                preferences.setCustomProxyUrl(effectiveCustomProxyUrl)
                preferences.saveByokCredentials(effectiveClientId, effectiveClientSecret)
                onSettingsSaved()
                _uiState.update { state ->
                    state.copy(
                        providerMode = current.providerMode,
                        customProxyUrl = effectiveCustomProxyUrl,
                        customProxyUrlError = null,
                        byokClientId = effectiveClientId,
                        byokClientSecret = effectiveClientSecret,
                        byokCredentialsError = null
                    )
                }
                emitMessage(SETTINGS_SAVED_MESSAGE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(
                    e.message?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { "Unable to save settings: $it" }
                        ?: SAVE_ERROR_MESSAGE
                )
            } finally {
                _uiState.update { it.copy(isSavingSettings = false) }
            }
        }
    }

    /** Clears stored Twitch/IGDB credentials and switches back to Default Proxy if needed. */
    fun clearByokCredentials() {
        val current = _uiState.value
        if (current.isLoading || current.isBusy) return
        val returnedToDefault =
            current.providerMode == MetadataProviderMode.BYOK_IGDB
        val nextProviderMode = if (returnedToDefault) {
            MetadataProviderMode.DEFAULT_PROXY
        } else {
            current.providerMode
        }
        _uiState.update { it.copy(isSavingSettings = true, byokCredentialsError = null) }
        viewModelScope.launch {
            try {
                preferences.clearByokCredentials()
                if (returnedToDefault) {
                    preferences.setProviderMode(MetadataProviderMode.DEFAULT_PROXY)
                }
                onSettingsSaved()
                _uiState.update { state ->
                    state.copy(
                        providerMode = nextProviderMode,
                        byokClientId = "",
                        byokClientSecret = "",
                        byokCredentialsError = null
                    )
                }
                emitMessage(CREDENTIALS_CLEARED_MESSAGE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(
                    e.message?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { "Unable to clear credentials: $it" }
                        ?: SAVE_ERROR_MESSAGE
                )
            } finally {
                _uiState.update { it.copy(isSavingSettings = false) }
            }
        }
    }

    /**
     * Serializes the library and writes the JSON backup to the SAF document
     * [targetUri]. Snackbar feedback reports success or failure.
     */
    fun exportBackup(targetUri: String) {
        val current = _uiState.value
        if (current.isBusy || targetUri.isBlank()) return

        _uiState.update { it.copy(isExporting = true) }
        viewModelScope.launch {
            try {
                val rawJson = backupManager.exportBackup()
                backupFileStore.writeText(targetUri, rawJson)
                emitMessage(EXPORT_SUCCESS_MESSAGE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(
                    e.message?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { "Unable to export backup: $it" }
                        ?: EXPORT_ERROR_MESSAGE
                )
            } finally {
                _uiState.update { it.copy(isExporting = false) }
            }
        }
    }

    /**
     * Reads the JSON backup from the SAF document [sourceUri] and imports it
     * using [mode]. Snackbar feedback summarizes merged/replaced games or
     * reports validation and IO failures without altering the library.
     */
    fun importBackup(sourceUri: String, mode: BackupImportMode) {
        val current = _uiState.value
        if (current.isBusy || sourceUri.isBlank()) return

        _uiState.update { it.copy(isImporting = true) }
        viewModelScope.launch {
            try {
                val rawJson = backupFileStore.readText(sourceUri)
                when (val result = backupManager.importBackup(rawJson, mode)) {
                    is BackupImportResult.Success -> {
                        emitMessage(importSuccessMessage(result.summary))
                    }

                    is BackupImportResult.Failure -> {
                        emitMessage("Import failed: ${result.message}")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(
                    e.message?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { "Unable to read backup: $it" }
                        ?: IMPORT_ERROR_MESSAGE
                )
            } finally {
                _uiState.update { it.copy(isImporting = false) }
            }
        }
    }

    /** Clears the one-shot snackbar feedback message. */
    fun consumeMessage() {
        _messageEvent.value = null
        _message.value = null
    }

    private fun importSuccessMessage(summary: BackupImportSummary): String =
        when (summary.mode) {
            BackupImportMode.MERGE ->
                "Backup merged: ${summary.addedCount} added, " +
                    "${summary.updatedCount} updated, ${summary.skippedCount} skipped"

            BackupImportMode.REPLACE ->
                "Backup restored: ${summary.addedCount} imported, " +
                    "${summary.removedCount} previous entries removed"
        }

    companion object {
        const val SETTINGS_SAVED_MESSAGE = "Settings saved"
        const val CREDENTIALS_CLEARED_MESSAGE = "BYOK credentials cleared"
        const val EXPORT_SUCCESS_MESSAGE = "Backup exported successfully"
        const val EXPORT_ERROR_MESSAGE = "Unable to export backup. Try again."
        const val IMPORT_ERROR_MESSAGE = "Unable to read the selected backup file."
        const val LOAD_ERROR_MESSAGE = "Unable to load saved settings."
        const val SAVE_ERROR_MESSAGE = "Unable to save settings. Try again."

        const val INCOMPLETE_BYOK_MESSAGE =
            "Enter both the Twitch Client ID and Client Secret, or leave both blank."
        const val BYOK_REQUIRED_MESSAGE =
            "Twitch Client ID and Client Secret are required for Direct IGDB (BYOK)."
        const val CUSTOM_PROXY_REQUIRED_MESSAGE =
            "Worker URL is required for Custom Proxy mode."
        const val INVALID_CUSTOM_PROXY_MESSAGE =
            "Enter a valid HTTPS Worker URL (HTTP is allowed only for local development hosts)."

        fun factory(
            preferences: AppPreferences,
            backupManager: BackupManager,
            backupFileStore: BackupFileStore,
            onSettingsSaved: () -> Unit = {}
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SettingsViewModel(
                    preferences = preferences,
                    backupManager = backupManager,
                    backupFileStore = backupFileStore,
                    onSettingsSaved = onSettingsSaved
                )
            }
        }
    }
}
