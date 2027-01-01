// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.settings

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import io.github.astridstarr.cartridges.ui.theme.EmphasizedAccelerateEasing
import io.github.astridstarr.cartridges.ui.theme.EmphasizedDecelerateEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.astridstarr.cartridges.BuildConfig
import io.github.astridstarr.cartridges.R
import io.github.astridstarr.cartridges.data.backup.BackupFileStore
import io.github.astridstarr.cartridges.data.backup.BackupImportMode
import io.github.astridstarr.cartridges.data.backup.BackupManager
import io.github.astridstarr.cartridges.data.preferences.AppPreferences
import io.github.astridstarr.cartridges.di.ConnectionTester
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.MetadataProviderMode
import io.github.astridstarr.cartridges.domain.model.ThemeMode
import io.github.astridstarr.cartridges.ui.components.UiText
import io.github.astridstarr.cartridges.ui.components.asString
import io.github.astridstarr.cartridges.ui.components.localizedDescription
import io.github.astridstarr.cartridges.ui.components.localizedLabel
import io.github.astridstarr.cartridges.ui.theme.LocalAppHaptics
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun SettingsRoute(
    preferences: AppPreferences,
    backupManager: BackupManager,
    backupFileStore: BackupFileStore,
    onSettingsSaved: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    connectionTester: ConnectionTester? = null
) {
    val viewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(
            preferences = preferences,
            backupManager = backupManager,
            backupFileStore = backupFileStore,
            onSettingsSaved = onSettingsSaved,
            connectionTester = connectionTester
        )
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val messageEvent by viewModel.messageEvent.collectAsStateWithLifecycle()

    var pendingImportUri by rememberSaveable { mutableStateOf<String?>(null) }
    var importModeName by rememberSaveable { mutableStateOf(BackupImportMode.MERGE.name) }
    val importMode = BackupImportMode.entries.firstOrNull { it.name == importModeName }
        ?: BackupImportMode.MERGE

    val createBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            viewModel.exportBackup(uri.toString())
        }
    }
    val openBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingImportUri = uri.toString()
            importModeName = BackupImportMode.MERGE.name
        }
    }

    SettingsScreen(
        state = state,
        messageEvent = messageEvent,
        onMessageShown = viewModel::consumeMessage,
        onBack = onBack,
        onProviderModeChange = viewModel::onProviderModeChange,
        onCustomProxyUrlChange = viewModel::onCustomProxyUrlChange,
        onByokClientIdChange = viewModel::onByokClientIdChange,
        onByokClientSecretChange = viewModel::onByokClientSecretChange,
        onShowNsfwChange = viewModel::onShowNsfwChange,
        onHapticsEnabledChange = viewModel::onHapticsEnabledChange,
        onDefaultAddStatusChange = viewModel::onDefaultAddStatusChange,
        onThemeModeChange = viewModel::onThemeModeChange,
        onDynamicColorChange = viewModel::onDynamicColorChange,
        onSaveSettings = viewModel::saveSettings,
        onTestConnection = viewModel::testConnection,
        onClearByokCredentials = viewModel::clearByokCredentials,
        onExportBackup = { createBackupLauncher.launch(defaultBackupFileName()) },
        onImportBackup = { openBackupLauncher.launch(arrayOf("*/*")) },
        importDialogUri = pendingImportUri,
        importMode = importMode,
        onImportModeChange = { mode -> importModeName = mode.name },
        onConfirmImport = {
            pendingImportUri?.let { uri -> viewModel.importBackup(uri, importMode) }
            pendingImportUri = null
        },
        onDismissImport = { pendingImportUri = null },
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    messageEvent: Pair<Long, UiText>?,
    onMessageShown: () -> Unit,
    onBack: () -> Unit,
    onProviderModeChange: (MetadataProviderMode) -> Unit,
    onCustomProxyUrlChange: (String) -> Unit = {},
    onByokClientIdChange: (String) -> Unit,
    onByokClientSecretChange: (String) -> Unit,
    onShowNsfwChange: (Boolean) -> Unit,
    onHapticsEnabledChange: (Boolean) -> Unit,
    onDefaultAddStatusChange: (GameStatus?) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    onDynamicColorChange: (Boolean) -> Unit = {},
    onSaveSettings: () -> Unit,
    onTestConnection: () -> Unit = {},
    onClearByokCredentials: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    importDialogUri: String?,
    importMode: BackupImportMode,
    onImportModeChange: (BackupImportMode) -> Unit,
    onConfirmImport: () -> Unit,
    onDismissImport: () -> Unit,
    modifier: Modifier = Modifier,
    versionName: String = BuildConfig.VERSION_NAME,
    versionCode: Int = BuildConfig.VERSION_CODE
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val haptics = LocalAppHaptics.current
    var showClientSecret by rememberSaveable { mutableStateOf(false) }
    var showDefaultAddDialog by rememberSaveable { mutableStateOf(false) }
    var showThemeDialog by rememberSaveable { mutableStateOf(false) }
    val messageText = messageEvent?.second?.asString()

    LaunchedEffect(messageEvent?.first) {
        if (messageText != null) {
            try {
                snackbarHostState.showSnackbar(messageText)
            } finally {
                onMessageShown()
            }
        }
    }

    if (importDialogUri != null) {
        ImportModeDialog(
            importMode = importMode,
            onImportModeChange = onImportModeChange,
            isImporting = state.isImporting,
            onConfirm = onConfirmImport,
            onDismiss = onDismissImport
        )
    }

    if (showDefaultAddDialog) {
        DefaultAddStatusDialog(
            selected = state.defaultAddStatus,
            onSelect = { choice ->
                haptics.confirm()
                onDefaultAddStatusChange(choice)
                showDefaultAddDialog = false
            },
            onDismiss = { showDefaultAddDialog = false }
        )
    }

    if (showThemeDialog) {
        ThemeModeDialog(
            selected = state.themeMode,
            onSelect = { mode ->
                haptics.confirm()
                onThemeModeChange(mode)
                showThemeDialog = false
            },
            onDismiss = { showThemeDialog = false }
        )
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                scrollBehavior = scrollBehavior,
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back)
                        )
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Crossfade(
            targetState = state.isLoading,
            animationSpec = tween(220, easing = EmphasizedDecelerateEasing),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            label = "settings_loading_crossfade"
        ) { loading ->
            if (loading) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = 32.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item(key = "metadata_provider") {
                        MetadataProviderCard(
                            state = state,
                            showClientSecret = showClientSecret,
                            onToggleClientSecretVisibility = {
                                showClientSecret = !showClientSecret
                            },
                            onProviderModeChange = onProviderModeChange,
                            onCustomProxyUrlChange = onCustomProxyUrlChange,
                            onByokClientIdChange = onByokClientIdChange,
                            onByokClientSecretChange = onByokClientSecretChange,
                            onSaveSettings = onSaveSettings,
                            onTestConnection = onTestConnection,
                            onClearByokCredentials = onClearByokCredentials
                        )
                    }
                    item(key = "content_preferences") {
                        ContentPreferencesCard(
                            showNsfw = state.showNsfw,
                            enabled = state.canEdit,
                            onShowNsfwChange = onShowNsfwChange
                        )
                    }
                    item(key = "appearance_preferences") {
                        AppearanceCard(
                            state = state,
                            enabled = state.canEdit,
                            onOpenThemeDialog = {
                                haptics.click()
                                showThemeDialog = true
                            },
                            onDynamicColorChange = { enabled ->
                                haptics.toggle(enabled)
                                onDynamicColorChange(enabled)
                            }
                        )
                    }
                    item(key = "general_preferences") {
                        GeneralPreferencesCard(
                            state = state,
                            enabled = state.canEdit,
                            onHapticsEnabledChange = { enabled ->
                                haptics.toggle(enabled)
                                onHapticsEnabledChange(enabled)
                            },
                            onOpenDefaultAddDialog = {
                                haptics.click()
                                showDefaultAddDialog = true
                            }
                        )
                    }
                    item(key = "backup_restore") {
                        BackupCard(
                            state = state,
                            onExportBackup = onExportBackup,
                            onImportBackup = onImportBackup
                        )
                    }
                    item(key = "about") {
                        AboutCard(
                            versionName = versionName,
                            versionCode = versionCode
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetadataProviderCard(
    state: SettingsUiState,
    showClientSecret: Boolean,
    onToggleClientSecretVisibility: () -> Unit,
    onProviderModeChange: (MetadataProviderMode) -> Unit,
    onCustomProxyUrlChange: (String) -> Unit,
    onByokClientIdChange: (String) -> Unit,
    onByokClientSecretChange: (String) -> Unit,
    onSaveSettings: () -> Unit,
    onTestConnection: () -> Unit,
    onClearByokCredentials: () -> Unit
) {
    val haptics = LocalAppHaptics.current
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(tween(240, easing = EmphasizedDecelerateEasing))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_metadata_section),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = stringResource(R.string.settings_metadata_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = stringResource(R.string.settings_provider_mode_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp)
            )
            MetadataProviderMode.entries.forEach { mode ->
                ProviderModeOption(
                    mode = mode,
                    selected = state.providerMode == mode,
                    enabled = state.canEdit,
                    onSelect = {
                        haptics.click()
                        onProviderModeChange(mode)
                    }
                )
            }

            AnimatedVisibility(
                visible = state.providerMode == MetadataProviderMode.CUSTOM_PROXY,
                enter = fadeIn(tween(220, easing = EmphasizedDecelerateEasing)) +
                    expandVertically(tween(260, easing = EmphasizedDecelerateEasing)),
                exit = fadeOut(tween(150, easing = EmphasizedAccelerateEasing)) +
                    shrinkVertically(tween(200, easing = EmphasizedAccelerateEasing))
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_custom_proxy_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    OutlinedTextField(
                        value = state.customProxyUrl,
                        onValueChange = onCustomProxyUrlChange,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = state.canEdit,
                        singleLine = true,
                        isError = state.customProxyUrlError != null,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            autoCorrectEnabled = false
                        ),
                        label = {
                            Text(stringResource(R.string.settings_custom_proxy_url_label))
                        },
                        placeholder = {
                            Text(stringResource(R.string.settings_custom_proxy_url_placeholder))
                        },
                        supportingText = {
                            Text(
                                text = state.customProxyUrlError?.asString()
                                    ?: stringResource(R.string.settings_custom_proxy_helper)
                            )
                        }
                    )
                }
            }
            AnimatedVisibility(
                visible = state.providerMode == MetadataProviderMode.BYOK_IGDB,
                enter = fadeIn(tween(220, easing = EmphasizedDecelerateEasing)) +
                    expandVertically(tween(260, easing = EmphasizedDecelerateEasing)),
                exit = fadeOut(tween(150, easing = EmphasizedAccelerateEasing)) +
                    shrinkVertically(tween(200, easing = EmphasizedAccelerateEasing))
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_byok_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    OutlinedTextField(
                        value = state.byokClientId,
                        onValueChange = onByokClientIdChange,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = state.canEdit,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Ascii,
                            autoCorrectEnabled = false
                        ),
                        label = { Text(stringResource(R.string.settings_client_id_label)) }
                    )
                    OutlinedTextField(
                        value = state.byokClientSecret,
                        onValueChange = onByokClientSecretChange,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = state.canEdit,
                        singleLine = true,
                        isError = state.byokCredentialsError != null,
                        label = { Text(stringResource(R.string.settings_client_secret_label)) },
                        visualTransformation = if (showClientSecret) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false
                        ),
                        trailingIcon = {
                            IconButton(onClick = onToggleClientSecretVisibility) {
                                Icon(
                                    imageVector = if (showClientSecret) {
                                        Icons.Filled.VisibilityOff
                                    } else {
                                        Icons.Filled.Visibility
                                    },
                                    contentDescription = stringResource(
                                        if (showClientSecret) {
                                            R.string.settings_hide_secret
                                        } else {
                                            R.string.settings_show_secret
                                        }
                                    )
                                )
                            }
                        },
                        supportingText = {
                            Text(
                                text = state.byokCredentialsError?.asString()
                                    ?: stringResource(R.string.settings_byok_helper)
                            )
                        }
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            if (state.providerMode == MetadataProviderMode.CUSTOM_PROXY ||
                state.providerMode == MetadataProviderMode.BYOK_IGDB
            ) {
                OutlinedButton(
                    onClick = {
                        haptics.click()
                        onTestConnection()
                    },
                    enabled = state.canEdit,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (state.isTestingConnection) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = LocalContentColor.current
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        text = stringResource(
                            if (state.isTestingConnection) {
                                R.string.settings_testing_connection
                            } else {
                                R.string.settings_test_connection
                            }
                        )
                    )
                }
            }
            Button(
                onClick = {
                    haptics.confirm()
                    onSaveSettings()
                },
                enabled = state.canEdit,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (state.isSavingSettings) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = stringResource(
                        if (state.isSavingSettings) {
                            R.string.settings_saving
                        } else {
                            R.string.settings_save
                        }
                    )
                )
            }
            if (state.byokClientId.isNotBlank() || state.byokClientSecret.isNotBlank()) {
                TextButton(
                    onClick = onClearByokCredentials,
                    enabled = state.canEdit,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.settings_clear_credentials))
                }
            }
        }
    }
}

@Composable
private fun ProviderModeOption(
    mode: MetadataProviderMode,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onSelect
            )
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            enabled = enabled
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = mode.localizedLabel(),
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                text = mode.localizedDescription(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ContentPreferencesCard(
    showNsfw: Boolean,
    enabled: Boolean,
    onShowNsfwChange: (Boolean) -> Unit
) {
    val haptics = LocalAppHaptics.current
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_content_section),
                style = MaterialTheme.typography.titleMedium
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .toggleable(
                        value = showNsfw,
                        enabled = enabled,
                        role = Role.Switch,
                        onValueChange = { enabledValue ->
                            haptics.toggle(enabledValue)
                            onShowNsfwChange(enabledValue)
                        }
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_show_nsfw_title),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        text = stringResource(R.string.settings_show_nsfw_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = showNsfw,
                    onCheckedChange = null,
                    enabled = enabled
                )
            }
        }
    }
}

@Composable
private fun GeneralPreferencesCard(
    state: SettingsUiState,
    enabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    onOpenDefaultAddDialog: () -> Unit
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_general_section),
                style = MaterialTheme.typography.titleMedium
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        enabled = enabled,
                        role = Role.Button,
                        onClick = onOpenDefaultAddDialog
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_default_add_title),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        text = stringResource(R.string.settings_default_add_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = state.defaultAddStatus?.localizedLabel()
                            ?: stringResource(R.string.settings_default_add_ask),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .toggleable(
                        value = state.hapticsEnabled,
                        enabled = enabled,
                        role = Role.Switch,
                        onValueChange = onHapticsEnabledChange
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_haptics_title),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        text = stringResource(R.string.settings_haptics_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = state.hapticsEnabled,
                    onCheckedChange = null,
                    enabled = enabled
                )
            }
        }
    }
}

@Composable
private fun AppearanceCard(
    state: SettingsUiState,
    enabled: Boolean,
    onOpenThemeDialog: () -> Unit,
    onDynamicColorChange: (Boolean) -> Unit
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_appearance_section),
                style = MaterialTheme.typography.titleMedium
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        enabled = enabled,
                        role = Role.Button,
                        onClick = onOpenThemeDialog
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_theme_title),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        text = stringResource(R.string.settings_theme_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = state.themeMode.localizedLabel(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .toggleable(
                            value = state.dynamicColorEnabled,
                            enabled = enabled,
                            role = Role.Switch,
                            onValueChange = onDynamicColorChange
                        )
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_dynamic_color_title),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = stringResource(R.string.settings_dynamic_color_description),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = state.dynamicColorEnabled,
                        onCheckedChange = null,
                        enabled = enabled
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemeModeDialog(
    selected: ThemeMode,
    onSelect: (ThemeMode) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_theme_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ThemeMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .selectable(
                                selected = selected == mode,
                                role = Role.RadioButton,
                                onClick = { onSelect(mode) }
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selected == mode,
                            onClick = null
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = mode.localizedLabel(),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.settings_theme_cancel))
            }
        }
    )
}

@Composable
private fun DefaultAddStatusDialog(
    selected: GameStatus?,
    onSelect: (GameStatus?) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_default_add_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                DefaultAddStatusOption(
                    title = stringResource(R.string.settings_default_add_ask),
                    selected = selected == null,
                    onSelect = { onSelect(null) }
                )
                GameStatus.entries.forEach { status ->
                    DefaultAddStatusOption(
                        title = status.localizedLabel(),
                        selected = selected == status,
                        onSelect = { onSelect(status) }
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.settings_default_add_cancel))
            }
        }
    )
}

@Composable
private fun DefaultAddStatusOption(
    title: String,
    selected: Boolean,
    onSelect: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onSelect
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
private fun AboutCard(
    versionName: String,
    versionCode: Int
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_about_section),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.bodyLarge
            )
            Column {
                Text(
                    text = stringResource(R.string.settings_version_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(
                        R.string.settings_version_value,
                        versionName,
                        versionCode
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

@Composable
private fun BackupCard(
    state: SettingsUiState,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_backup_section),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = stringResource(R.string.settings_backup_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            Button(
                onClick = onExportBackup,
                enabled = !state.isBusy,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (state.isExporting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(
                        if (state.isExporting) {
                            R.string.settings_exporting
                        } else {
                            R.string.settings_export
                        }
                    )
                )
            }
            OutlinedButton(
                onClick = onImportBackup,
                enabled = !state.isBusy,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (state.isImporting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Upload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(
                        if (state.isImporting) {
                            R.string.settings_importing
                        } else {
                            R.string.settings_import
                        }
                    )
                )
            }
        }
    }
}

@Composable
private fun ImportModeDialog(
    importMode: BackupImportMode,
    onImportModeChange: (BackupImportMode) -> Unit,
    isImporting: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!isImporting) onDismiss() },
        title = { Text(stringResource(R.string.settings_import_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.settings_import_dialog_body),
                    style = MaterialTheme.typography.bodyMedium
                )
                ImportModeOption(
                    title = stringResource(R.string.settings_import_merge_title),
                    description = stringResource(R.string.settings_import_merge_description),
                    selected = importMode == BackupImportMode.MERGE,
                    enabled = !isImporting,
                    onSelect = { onImportModeChange(BackupImportMode.MERGE) }
                )
                ImportModeOption(
                    title = stringResource(R.string.settings_import_replace_title),
                    description = stringResource(R.string.settings_import_replace_description),
                    selected = importMode == BackupImportMode.REPLACE,
                    enabled = !isImporting,
                    onSelect = { onImportModeChange(BackupImportMode.REPLACE) }
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !isImporting
            ) {
                Text(stringResource(R.string.settings_import_confirm))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isImporting
            ) {
                Text(stringResource(R.string.settings_import_cancel))
            }
        }
    )
}

@Composable
private fun ImportModeOption(
    title: String,
    description: String,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onSelect
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            enabled = enabled
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private val BACKUP_FILENAME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US)

internal fun defaultBackupFileName(nowMillis: Long = System.currentTimeMillis()): String {
    val formatted = BACKUP_FILENAME_FORMATTER
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(nowMillis))
    return "cartridges-backup-$formatted.json"
}
