// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.astridstarr.cartridges.R
import io.github.astridstarr.cartridges.data.backup.BackupFileStore
import io.github.astridstarr.cartridges.data.backup.BackupImportMode
import io.github.astridstarr.cartridges.data.backup.BackupImportResult
import io.github.astridstarr.cartridges.data.backup.BackupImportSummary
import io.github.astridstarr.cartridges.data.backup.BackupManager
import io.github.astridstarr.cartridges.data.preferences.AppPreferences
import io.github.astridstarr.cartridges.data.remote.ProxyIgdbClient
import io.github.astridstarr.cartridges.di.ConnectionTester
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.MetadataProviderMode
import io.github.astridstarr.cartridges.domain.model.ThemeMode
import io.github.astridstarr.cartridges.ui.components.UiText
import io.github.astridstarr.cartridges.ui.components.mapThrowableToUiText
import io.github.astridstarr.cartridges.ui.components.uiText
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
    val customProxyUrlError: UiText? = null,
    val byokClientId: String = "",
    val byokClientSecret: String = "",
    val byokCredentialsError: UiText? = null,
    val showNsfw: Boolean = false,
    val hapticsEnabled: Boolean = true,
    val defaultAddStatus: GameStatus? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColorEnabled: Boolean = true,
    val isSavingSettings: Boolean = false,
    val isExporting: Boolean = false,
    val isImporting: Boolean = false,
    val isTestingConnection: Boolean = false
) {
    val isBusy: Boolean
        get() = isSavingSettings || isExporting || isImporting || isTestingConnection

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
            "themeMode=$themeMode, dynamicColorEnabled=$dynamicColorEnabled, " +
            "isSavingSettings=$isSavingSettings, isExporting=$isExporting, " +
            "isImporting=$isImporting, isTestingConnection=$isTestingConnection)"
}

/**
 * Coordinates provider settings persistence and SAF-backed JSON backup
 * export/import actions for the settings screen.
 */
class SettingsViewModel(
    private val preferences: AppPreferences,
    private val backupManager: BackupManager,
    private val backupFileStore: BackupFileStore,
    private val onSettingsSaved: () -> Unit = {},
    private val connectionTester: ConnectionTester? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private val messageIdCounter = AtomicLong(0L)

    private val _message = MutableStateFlow<UiText?>(null)
    val message: StateFlow<UiText?> = _message.asStateFlow()

    private val _messageEvent = MutableStateFlow<Pair<Long, UiText>?>(null)
    val messageEvent: StateFlow<Pair<Long, UiText>?> = _messageEvent.asStateFlow()

    private fun emitMessage(text: UiText) {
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
                        defaultAddStatus = settings.defaultAddStatus,
                        themeMode = settings.themeMode,
                        dynamicColorEnabled = settings.dynamicColorEnabled
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false) }
                emitMessage(mapThrowableToUiText(e, R.string.settings_error_load))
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
                emitMessage(mapThrowableToUiText(e, R.string.settings_error_save))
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
                emitMessage(mapThrowableToUiText(e, R.string.settings_error_save))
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
                emitMessage(mapThrowableToUiText(e, R.string.settings_error_save))
            }
        }
    }

    /** Persists the theme override immediately; does not affect metadata caches. */
    fun onThemeModeChange(mode: ThemeMode) {
        val current = _uiState.value
        if (current.isLoading || current.themeMode == mode) return
        val previous = current.themeMode
        _uiState.update { it.copy(themeMode = mode) }
        viewModelScope.launch {
            try {
                preferences.setThemeMode(mode)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(themeMode = previous) }
                emitMessage(mapThrowableToUiText(e, R.string.settings_error_save))
            }
        }
    }

    /** Persists the dynamic color toggle immediately; does not affect metadata caches. */
    fun onDynamicColorChange(enabled: Boolean) {
        val current = _uiState.value
        if (current.isLoading || current.dynamicColorEnabled == enabled) return
        val previous = current.dynamicColorEnabled
        _uiState.update { it.copy(dynamicColorEnabled = enabled) }
        viewModelScope.launch {
            try {
                preferences.setDynamicColorEnabled(enabled)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(dynamicColorEnabled = previous) }
                emitMessage(mapThrowableToUiText(e, R.string.settings_error_save))
            }
        }
    }

    /**
     * Validates the currently typed provider draft and probes the configured
     * endpoint without persisting it. Reports success or a humanized failure
     * through the one-shot snackbar message.
     */
    fun testConnection() {
        val current = _uiState.value
        if (current.isLoading || current.isBusy) return
        if (current.providerMode == MetadataProviderMode.DEFAULT_PROXY) return

        val trimmedClientId = current.byokClientId.trim()
        val trimmedClientSecret = current.byokClientSecret.trim()
        val trimmedCustomProxyUrl = current.customProxyUrl.trim()

        val byokError = if (current.providerMode == MetadataProviderMode.BYOK_IGDB) {
            when {
                trimmedClientId.isEmpty() || trimmedClientSecret.isEmpty() -> {
                    if (trimmedClientId.isNotEmpty() != trimmedClientSecret.isNotEmpty()) {
                        INCOMPLETE_BYOK_MESSAGE
                    } else {
                        BYOK_REQUIRED_MESSAGE
                    }
                }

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

        if (byokError != null) {
            _uiState.update { it.copy(byokCredentialsError = byokError) }
            return
        }
        if (customProxyError != null) {
            _uiState.update { it.copy(customProxyUrlError = customProxyError) }
            return
        }

        _uiState.update { state ->
            state.copy(
                isTestingConnection = true,
                byokCredentialsError = null,
                customProxyUrlError = null
            )
        }
        viewModelScope.launch {
            try {
                val tester = connectionTester
                if (tester != null) {
                    when (current.providerMode) {
                        MetadataProviderMode.CUSTOM_PROXY ->
                            tester.testCustomProxy(requireNotNull(normalizedCustomProxyUrl))

                        MetadataProviderMode.BYOK_IGDB ->
                            tester.testDirectIgdb(trimmedClientId, trimmedClientSecret)

                        MetadataProviderMode.DEFAULT_PROXY -> Unit
                    }
                }
                emitMessage(uiText(R.string.settings_test_connection_success))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(
                    mapThrowableToUiText(e, R.string.settings_test_connection_failed)
                )
            } finally {
                _uiState.update { it.copy(isTestingConnection = false) }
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
                emitMessage(mapThrowableToUiText(e, R.string.settings_error_save))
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
                emitMessage(mapThrowableToUiText(e, R.string.settings_error_clear_credentials))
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
                emitMessage(mapThrowableToUiText(e, R.string.settings_error_export))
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
                        emitMessage(uiText(R.string.settings_error_import_failed))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(mapThrowableToUiText(e, R.string.settings_error_import_read))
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

    private fun importSuccessMessage(summary: BackupImportSummary): UiText =
        when (summary.mode) {
            BackupImportMode.MERGE -> UiText.StringResource(
                R.string.settings_import_merge_success,
                listOf(summary.addedCount, summary.updatedCount, summary.skippedCount)
            )

            BackupImportMode.REPLACE -> UiText.StringResource(
                R.string.settings_import_replace_success,
                listOf(summary.addedCount, summary.removedCount)
            )
        }

    companion object {
        val SETTINGS_SAVED_MESSAGE: UiText = uiText(R.string.settings_saved)
        val CREDENTIALS_CLEARED_MESSAGE: UiText = uiText(R.string.settings_credentials_cleared)
        val EXPORT_SUCCESS_MESSAGE: UiText = uiText(R.string.settings_export_success)

        val INCOMPLETE_BYOK_MESSAGE: UiText = uiText(R.string.settings_error_byok_incomplete)
        val BYOK_REQUIRED_MESSAGE: UiText = uiText(R.string.settings_error_byok_required)
        val CUSTOM_PROXY_REQUIRED_MESSAGE: UiText = uiText(R.string.settings_error_custom_proxy_required)
        val INVALID_CUSTOM_PROXY_MESSAGE: UiText = uiText(R.string.settings_error_custom_proxy_invalid)

        fun factory(
            preferences: AppPreferences,
            backupManager: BackupManager,
            backupFileStore: BackupFileStore,
            onSettingsSaved: () -> Unit = {},
            connectionTester: ConnectionTester? = null
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SettingsViewModel(
                    preferences = preferences,
                    backupManager = backupManager,
                    backupFileStore = backupFileStore,
                    onSettingsSaved = onSettingsSaved,
                    connectionTester = connectionTester
                )
            }
        }
    }
}
