package io.github.astridstarr.cartridges.ui.settings

import io.github.astridstarr.cartridges.ui.components.UiText
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import io.github.astridstarr.cartridges.R
import androidx.datastore.preferences.core.emptyPreferences
import io.github.astridstarr.cartridges.data.backup.BackupFileStore
import io.github.astridstarr.cartridges.data.backup.BackupImportMode
import io.github.astridstarr.cartridges.data.backup.BackupManager
import io.github.astridstarr.cartridges.data.backup.BackupParseResult
import io.github.astridstarr.cartridges.data.backup.BackupSerializer
import io.github.astridstarr.cartridges.data.local.GameDao
import io.github.astridstarr.cartridges.data.local.GameEntity
import io.github.astridstarr.cartridges.data.preferences.AppPreferences
import io.github.astridstarr.cartridges.data.preferences.AppSettings
import io.github.astridstarr.cartridges.data.remote.DirectIgdbException
import io.github.astridstarr.cartridges.data.remote.MetadataOrchestrator
import io.github.astridstarr.cartridges.data.remote.ProxyIgdbException
import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import io.github.astridstarr.cartridges.di.ConnectionTester
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.GameVideo
import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.ProtonDbTier
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef
import io.github.astridstarr.cartridges.domain.model.MetadataProviderMode
import io.github.astridstarr.cartridges.domain.model.ThemeMode
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private inner class TestSetup {
        val dataStore = FakePreferencesDataStore()
        val preferences = AppPreferences(
            dataStore = dataStore,
            ioDispatcher = mainDispatcherRule.testDispatcher
        )
        val dao = FakeGameDao()
        val repository = LibraryRepository(
            gameDao = dao,
            metadataOrchestrator = MetadataOrchestrator(
                settingsProvider = { AppSettings() }
            ),
            clock = { 1_000L }
        )
        val backupManager = BackupManager(
            repository = repository,
            clock = { 2_000L }
        )
        val fileStore = FakeBackupFileStore()
        val connectionTester = FakeConnectionTester()

        var savedCallbackCount = 0

        fun viewModel() = SettingsViewModel(
            preferences = preferences,
            backupManager = backupManager,
            backupFileStore = fileStore,
            onSettingsSaved = { savedCallbackCount++ },
            connectionTester = connectionTester
        )
    }

    private class FakeConnectionTester : ConnectionTester {
        var customProxyResult: Result<Unit> = Result.success(Unit)
        var directIgdbResult: Result<Unit> = Result.success(Unit)
        var lastCustomProxyUrl: String? = null
        var lastDirectIgdbCredentials: Pair<String, String>? = null

        override suspend fun testCustomProxy(baseUrl: String) {
            lastCustomProxyUrl = baseUrl
            customProxyResult.getOrThrow()
        }

        override suspend fun testDirectIgdb(clientId: String, clientSecret: String) {
            lastDirectIgdbCredentials = clientId to clientSecret
            directIgdbResult.getOrThrow()
        }
    }

    private fun game(
        id: String,
        title: String,
        userStatus: GameStatus = GameStatus.BACKLOG,
        userRating: Float? = null,
        userNotes: String? = null,
        isPinned: Boolean = false,
        updatedAt: Long = 100L
    ) = Game(
        id = id,
        title = title,
        userStatus = userStatus,
        userRating = userRating,
        userNotes = userNotes,
        isPinned = isPinned,
        addedAt = 100L,
        updatedAt = updatedAt
    )

    @Test
    fun loadsPersistedSettingsOnInit() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup()
        setup.preferences.setProviderMode(MetadataProviderMode.BYOK_IGDB)
        setup.preferences.saveByokCredentials("  client-id  ", "  client-secret  ")
        setup.preferences.setHapticsEnabled(false)
        setup.preferences.setDefaultAddStatus(GameStatus.PLAYING)

        val viewModel = setup.viewModel()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertEquals(MetadataProviderMode.BYOK_IGDB, state.providerMode)
        assertEquals("client-id", state.byokClientId)
        assertEquals("client-secret", state.byokClientSecret)
        assertFalse(state.hapticsEnabled)
        assertEquals(GameStatus.PLAYING, state.defaultAddStatus)
        assertNull(state.byokCredentialsError)
        assertTrue(state.canEdit)
        assertFalse(state.isBusy)
    }

    @Test
    fun loadsPersistedCustomProxySettingsOnInit() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup()
        setup.preferences.setProviderMode(MetadataProviderMode.CUSTOM_PROXY)
        setup.preferences.setCustomProxyUrl("  https://my-proxy.workers.dev/  ")

        val viewModel = setup.viewModel()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertEquals(MetadataProviderMode.CUSTOM_PROXY, state.providerMode)
        assertEquals("https://my-proxy.workers.dev", state.customProxyUrl)
        assertNull(state.customProxyUrlError)
    }

    @Test
    fun customProxyModeRequiresValidUrlBeforeSaving() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.onProviderModeChange(MetadataProviderMode.CUSTOM_PROXY)
            viewModel.saveSettings()
            advanceUntilIdle()
            assertEquals(
                SettingsViewModel.CUSTOM_PROXY_REQUIRED_MESSAGE,
                viewModel.uiState.value.customProxyUrlError
            )
            assertEquals(0, setup.savedCallbackCount)
            assertEquals(
                MetadataProviderMode.DEFAULT_PROXY,
                setup.preferences.getSettings().providerMode
            )
            assertNull(viewModel.message.value)

            viewModel.onCustomProxyUrlChange("http://example.com")
            assertNull(viewModel.uiState.value.customProxyUrlError)
            viewModel.saveSettings()
            advanceUntilIdle()
            assertEquals(
                SettingsViewModel.INVALID_CUSTOM_PROXY_MESSAGE,
                viewModel.uiState.value.customProxyUrlError
            )
            assertEquals(0, setup.savedCallbackCount)
            assertEquals(
                MetadataProviderMode.DEFAULT_PROXY,
                setup.preferences.getSettings().providerMode
            )
            assertEquals("", setup.preferences.getSettings().customProxyUrl)

            viewModel.onProviderModeChange(MetadataProviderMode.CUSTOM_PROXY)
            assertNull(viewModel.uiState.value.customProxyUrlError)
            viewModel.onCustomProxyUrlChange("  https://my-proxy.workers.dev/  ")
            viewModel.saveSettings()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertNull(state.customProxyUrlError)
            assertEquals("https://my-proxy.workers.dev", state.customProxyUrl)
            assertEquals(SettingsViewModel.SETTINGS_SAVED_MESSAGE, viewModel.message.value)
            val stored = setup.preferences.getSettings()
            assertEquals(MetadataProviderMode.CUSTOM_PROXY, stored.providerMode)
            assertEquals("https://my-proxy.workers.dev", stored.customProxyUrl)
            assertEquals(1, setup.savedCallbackCount)
        }

    @Test
    fun savingOtherModeClearsInvalidHiddenCustomProxyDraftAndKeepsValidOne() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.preferences.setCustomProxyUrl("https://old-proxy.workers.dev")
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.onProviderModeChange(MetadataProviderMode.CUSTOM_PROXY)
            viewModel.onCustomProxyUrlChange("http://example.com")
            viewModel.onProviderModeChange(MetadataProviderMode.DEFAULT_PROXY)
            viewModel.saveSettings()
            advanceUntilIdle()

            assertNull(viewModel.uiState.value.customProxyUrlError)
            assertEquals("", viewModel.uiState.value.customProxyUrl)
            assertEquals(SettingsViewModel.SETTINGS_SAVED_MESSAGE, viewModel.message.value)
            assertEquals(MetadataProviderMode.DEFAULT_PROXY, setup.preferences.getSettings().providerMode)
            assertEquals("", setup.preferences.getSettings().customProxyUrl)

            viewModel.onProviderModeChange(MetadataProviderMode.CUSTOM_PROXY)
            viewModel.onCustomProxyUrlChange("  https://new-proxy.workers.dev/  ")
            viewModel.onProviderModeChange(MetadataProviderMode.DEFAULT_PROXY)
            viewModel.saveSettings()
            advanceUntilIdle()

            assertNull(viewModel.uiState.value.customProxyUrlError)
            assertEquals("https://new-proxy.workers.dev", viewModel.uiState.value.customProxyUrl)
            assertEquals(
                "https://new-proxy.workers.dev",
                setup.preferences.getSettings().customProxyUrl
            )
            assertEquals(2, setup.savedCallbackCount)
        }

    @Test
    fun savingCustomProxyWithPartialByokDraftClearsPartialByokAndDoesNotBlockSave() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.onProviderModeChange(MetadataProviderMode.BYOK_IGDB)
            viewModel.onByokClientIdChange("partial-id-only")
            viewModel.onProviderModeChange(MetadataProviderMode.CUSTOM_PROXY)
            viewModel.onCustomProxyUrlChange("https://my-proxy.workers.dev")
            viewModel.saveSettings()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertNull(state.byokCredentialsError)
            assertNull(state.customProxyUrlError)
            assertEquals(SettingsViewModel.SETTINGS_SAVED_MESSAGE, viewModel.message.value)
            val stored = setup.preferences.getSettings()
            assertEquals(MetadataProviderMode.CUSTOM_PROXY, stored.providerMode)
            assertEquals("https://my-proxy.workers.dev", stored.customProxyUrl)
            assertEquals("", stored.byokTwitchClientId)
            assertEquals("", stored.byokTwitchClientSecret)
            assertEquals(1, setup.savedCallbackCount)
        }

    @Test
    fun clearByokCredentialsPreservesCustomProxyMode() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.preferences.setProviderMode(MetadataProviderMode.CUSTOM_PROXY)
            setup.preferences.setCustomProxyUrl("https://my-proxy.workers.dev")
            setup.preferences.saveByokCredentials("cid", "csecret")
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.clearByokCredentials()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(MetadataProviderMode.CUSTOM_PROXY, state.providerMode)
            assertEquals("https://my-proxy.workers.dev", state.customProxyUrl)
            assertEquals("", state.byokClientId)
            assertEquals("", state.byokClientSecret)
            assertNull(state.byokCredentialsError)
            assertEquals(SettingsViewModel.CREDENTIALS_CLEARED_MESSAGE, viewModel.message.value)
            val stored = setup.preferences.getSettings()
            assertEquals(MetadataProviderMode.CUSTOM_PROXY, stored.providerMode)
            assertEquals("https://my-proxy.workers.dev", stored.customProxyUrl)
            assertFalse(stored.hasByokCredentials)
            assertEquals(1, setup.savedCallbackCount)
        }

    @Test
    fun saveSettingsPersistsTrimmedFieldsAndShowsSnackbar() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.onProviderModeChange(MetadataProviderMode.BYOK_IGDB)
            viewModel.onByokClientIdChange("  my-id  ")
            viewModel.onByokClientSecretChange("  my-secret  ")
            viewModel.saveSettings()

            assertTrue(viewModel.uiState.value.isSavingSettings)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isSavingSettings)
            assertEquals(MetadataProviderMode.BYOK_IGDB, state.providerMode)
            assertEquals("my-id", state.byokClientId)
            assertEquals("my-secret", state.byokClientSecret)
            assertEquals(SettingsViewModel.SETTINGS_SAVED_MESSAGE, viewModel.message.value)

            val stored = setup.preferences.getSettings()
            assertEquals(MetadataProviderMode.BYOK_IGDB, stored.providerMode)
            assertEquals("my-id", stored.byokTwitchClientId)
            assertEquals("my-secret", stored.byokTwitchClientSecret)

            viewModel.consumeMessage()
            assertNull(viewModel.message.value)
        }

    @Test
    fun byokModeRequiresBothCredentials() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.onProviderModeChange(MetadataProviderMode.BYOK_IGDB)
            viewModel.saveSettings()
            advanceUntilIdle()
            assertEquals(
                SettingsViewModel.BYOK_REQUIRED_MESSAGE,
                viewModel.uiState.value.byokCredentialsError
            )
            assertEquals(
                MetadataProviderMode.DEFAULT_PROXY,
                setup.preferences.getSettings().providerMode
            )

            viewModel.onByokClientIdChange("only-id")
            viewModel.saveSettings()
            advanceUntilIdle()
            assertEquals(
                SettingsViewModel.INCOMPLETE_BYOK_MESSAGE,
                viewModel.uiState.value.byokCredentialsError
            )

            viewModel.onByokClientSecretChange("secret")
            viewModel.saveSettings()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertNull(state.byokCredentialsError)
            assertEquals(SettingsViewModel.SETTINGS_SAVED_MESSAGE, viewModel.message.value)
            val stored = setup.preferences.getSettings()
            assertEquals(MetadataProviderMode.BYOK_IGDB, stored.providerMode)
            assertTrue(stored.hasByokCredentials)
            assertEquals("only-id", stored.byokTwitchClientId)
            assertEquals("secret", stored.byokTwitchClientSecret)
        }

    @Test
    fun saveSettingsInvokesCallbackOnlyWhenValidationPasses() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.onProviderModeChange(MetadataProviderMode.BYOK_IGDB)
            viewModel.saveSettings()
            advanceUntilIdle()
            assertEquals(0, setup.savedCallbackCount)

            viewModel.onByokClientIdChange("id")
            viewModel.onByokClientSecretChange("secret")
            viewModel.saveSettings()
            advanceUntilIdle()
            assertEquals(1, setup.savedCallbackCount)
        }

    @Test
    fun exportBackupWritesVersionedJsonAndShowsSnackbar() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.repository.saveGame(
                game(
                    id = "igdb:119133",
                    title = "Elden Ring",
                    userStatus = GameStatus.PLAYING,
                    userRating = 4.5f,
                    userNotes = "Pinned favourite",
                    isPinned = true
                )
            )
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.exportBackup("content://test/export/backup.json")
            assertTrue(viewModel.uiState.value.isExporting)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isExporting)
            assertEquals(SettingsViewModel.EXPORT_SUCCESS_MESSAGE, viewModel.message.value)
            val raw = setup.fileStore.files["content://test/export/backup.json"]
            assertNotNull(raw)

            val parsed = BackupSerializer().parse(raw!!)
            assertTrue(parsed is BackupParseResult.Success)
            val document = (parsed as BackupParseResult.Success).document
            assertEquals(BackupSerializer.CURRENT_SCHEMA_VERSION, document.schemaVersion)
            val exported = document.games.single()
            assertEquals("igdb:119133", exported.id)
            assertEquals("Elden Ring", exported.title)
            assertTrue(exported.isPinned)
        }

    @Test
    fun exportBackupFailureShowsErrorMessage() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup()
        setup.fileStore.writeError = IOException("Disk full")
        val viewModel = setup.viewModel()
        advanceUntilIdle()

        viewModel.exportBackup("content://test/export/backup.json")
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isExporting)
        assertEquals(UiText.StringResource(R.string.settings_error_export), viewModel.message.value)
        assertTrue(setup.fileStore.files.isEmpty())
    }

    @Test
    fun importMergeAddsUpdatesAndReportsSummary() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.repository.saveGame(
                game(
                    id = "igdb:1",
                    title = "Local Older",
                    userStatus = GameStatus.BACKLOG,
                    updatedAt = 100L
                )
            )
            val backupJson = BackupSerializer().serialize(
                games = listOf(
                    game(
                        id = "igdb:1",
                        title = "Elden Ring",
                        userStatus = GameStatus.PLAYING,
                        isPinned = true,
                        updatedAt = 200L
                    ),
                    game(id = "igdb:2", title = "Hades", updatedAt = 250L)
                ),
                exportedAt = 500L
            )
            val uri = "content://test/import/merge.json"
            setup.fileStore.files[uri] = backupJson
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.importBackup(uri, BackupImportMode.MERGE)
            assertTrue(viewModel.uiState.value.isImporting)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isImporting)
            assertEquals(
                UiText.StringResource(
                    R.string.settings_import_merge_success,
                    listOf(1, 1, 0)
                ),
                viewModel.message.value
            )
            assertEquals("Elden Ring", setup.repository.getGame("igdb:1")?.title)
            assertEquals("Hades", setup.repository.getGame("igdb:2")?.title)
        }

    @Test
    fun importReplaceClearsLibraryAndReportsSummary() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.repository.saveGame(game(id = "igdb:old", title = "Old Game", updatedAt = 100L))
            val backupJson = BackupSerializer().serialize(
                games = listOf(
                    game(
                        id = "igdb:new",
                        title = "New Game",
                        userStatus = GameStatus.COMPLETED,
                        isPinned = true,
                        updatedAt = 300L
                    )
                ),
                exportedAt = 500L
            )
            val uri = "content://test/import/replace.json"
            setup.fileStore.files[uri] = backupJson
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.importBackup(uri, BackupImportMode.REPLACE)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isImporting)
            assertEquals(
                UiText.StringResource(
                    R.string.settings_import_replace_success,
                    listOf(1, 1)
                ),
                viewModel.message.value
            )
            assertNull(setup.repository.getGame("igdb:old"))
            assertEquals("New Game", setup.repository.getGame("igdb:new")?.title)
        }

    @Test
    fun invalidBackupShowsImportFailureAndLeavesLibraryUntouched() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.repository.saveGame(game(id = "igdb:keep", title = "Keep Me", updatedAt = 100L))
            val uri = "content://test/import/broken.json"
            setup.fileStore.files[uri] = "{not valid json"
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.importBackup(uri, BackupImportMode.REPLACE)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isImporting)
            assertEquals(UiText.StringResource(R.string.settings_error_import_failed), viewModel.message.value)
            assertNotNull(setup.repository.getGame("igdb:keep"))
        }

    @Test
    fun unreadableBackupFileShowsErrorMessage() = runTest(mainDispatcherRule.testDispatcher) {
        val setup = TestSetup()
        setup.fileStore.readError = IOException("Permission denied")
        val viewModel = setup.viewModel()
        advanceUntilIdle()

        viewModel.importBackup("content://test/import/blocked.json", BackupImportMode.MERGE)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isImporting)
        assertEquals(UiText.StringResource(R.string.settings_error_import_read), viewModel.message.value)
    }

    @Test
    fun switchingBackToDefaultProxyWithPartialByokDraftDoesNotBlockSave() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.onProviderModeChange(MetadataProviderMode.BYOK_IGDB)
            viewModel.onByokClientIdChange("partial-id-only")
            viewModel.onProviderModeChange(MetadataProviderMode.DEFAULT_PROXY)
            viewModel.saveSettings()
            advanceUntilIdle()

            assertNull(viewModel.uiState.value.byokCredentialsError)
            assertEquals(SettingsViewModel.SETTINGS_SAVED_MESSAGE, viewModel.message.value)
            assertEquals(MetadataProviderMode.DEFAULT_PROXY, setup.preferences.getSettings().providerMode)
            assertEquals("", setup.preferences.getSettings().byokTwitchClientId)
            assertEquals(1, setup.savedCallbackCount)
        }

    @Test
    fun clearByokCredentialsWipesStoredSecretsAndResetsToDefaultProxy() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.preferences.setProviderMode(MetadataProviderMode.BYOK_IGDB)
            setup.preferences.saveByokCredentials("cid", "csecret")
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.clearByokCredentials()
            advanceUntilIdle()

            assertEquals(MetadataProviderMode.DEFAULT_PROXY, viewModel.uiState.value.providerMode)
            assertEquals("", viewModel.uiState.value.byokClientId)
            assertEquals("", viewModel.uiState.value.byokClientSecret)
            assertEquals(SettingsViewModel.CREDENTIALS_CLEARED_MESSAGE, viewModel.message.value)
            assertFalse(setup.preferences.getSettings().hasByokCredentials)
            assertEquals(1, setup.savedCallbackCount)
        }

    @Test
    fun toggleShowNsfwPersistsImmediatelyAndInvalidatesCaches() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            val viewModel = setup.viewModel()
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.showNsfw)

            viewModel.onShowNsfwChange(true)
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.showNsfw)
            assertTrue(setup.preferences.getSettings().showNsfw)
            assertEquals(1, setup.savedCallbackCount)

            viewModel.onShowNsfwChange(false)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.showNsfw)
            assertFalse(setup.preferences.getSettings().showNsfw)
            assertEquals(2, setup.savedCallbackCount)
        }

    @Test
    fun hapticsEnabledChangePersistsImmediatelyWithoutCacheInvalidation() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            val viewModel = setup.viewModel()
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.hapticsEnabled)

            viewModel.onHapticsEnabledChange(false)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.hapticsEnabled)
            assertFalse(setup.preferences.getSettings().hapticsEnabled)
            assertEquals(0, setup.savedCallbackCount)

            viewModel.onHapticsEnabledChange(true)
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.hapticsEnabled)
            assertTrue(setup.preferences.getSettings().hapticsEnabled)
            assertEquals(0, setup.savedCallbackCount)
        }

    @Test
    fun defaultAddStatusChangePersistsImmediatelyWithoutCacheInvalidation() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            val viewModel = setup.viewModel()
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.defaultAddStatus)

            viewModel.onDefaultAddStatusChange(GameStatus.BACKLOG)
            advanceUntilIdle()

            assertEquals(GameStatus.BACKLOG, viewModel.uiState.value.defaultAddStatus)
            assertEquals(GameStatus.BACKLOG, setup.preferences.getSettings().defaultAddStatus)
            assertEquals(0, setup.savedCallbackCount)

            viewModel.onDefaultAddStatusChange(null)
            advanceUntilIdle()

            assertNull(viewModel.uiState.value.defaultAddStatus)
            assertNull(setup.preferences.getSettings().defaultAddStatus)
            assertEquals(0, setup.savedCallbackCount)
        }

    @Test
    fun themeModeChangePersistsImmediatelyWithoutCacheInvalidation() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            val viewModel = setup.viewModel()
            advanceUntilIdle()
            assertEquals(ThemeMode.SYSTEM, viewModel.uiState.value.themeMode)

            viewModel.onThemeModeChange(ThemeMode.DARK)
            advanceUntilIdle()

            assertEquals(ThemeMode.DARK, viewModel.uiState.value.themeMode)
            assertEquals(ThemeMode.DARK, setup.preferences.getSettings().themeMode)
            assertEquals(0, setup.savedCallbackCount)

            viewModel.onThemeModeChange(ThemeMode.LIGHT)
            advanceUntilIdle()

            assertEquals(ThemeMode.LIGHT, viewModel.uiState.value.themeMode)
            assertEquals(ThemeMode.LIGHT, setup.preferences.getSettings().themeMode)
            assertEquals(0, setup.savedCallbackCount)
        }

    @Test
    fun dynamicColorChangePersistsImmediatelyWithoutCacheInvalidation() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            val viewModel = setup.viewModel()
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.dynamicColorEnabled)

            viewModel.onDynamicColorChange(false)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.dynamicColorEnabled)
            assertFalse(setup.preferences.getSettings().dynamicColorEnabled)
            assertEquals(0, setup.savedCallbackCount)

            viewModel.onDynamicColorChange(true)
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.dynamicColorEnabled)
            assertTrue(setup.preferences.getSettings().dynamicColorEnabled)
            assertEquals(0, setup.savedCallbackCount)
        }

    @Test
    fun loadsPersistedThemePreferencesOnInit() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.preferences.setThemeMode(ThemeMode.LIGHT)
            setup.preferences.setDynamicColorEnabled(false)

            val viewModel = setup.viewModel()
            advanceUntilIdle()

            assertEquals(ThemeMode.LIGHT, viewModel.uiState.value.themeMode)
            assertFalse(viewModel.uiState.value.dynamicColorEnabled)
        }

    @Test
    fun testCustomProxyValidatesInputBeforeTesting() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.onProviderModeChange(MetadataProviderMode.CUSTOM_PROXY)
            viewModel.testConnection()
            advanceUntilIdle()
            assertEquals(
                SettingsViewModel.CUSTOM_PROXY_REQUIRED_MESSAGE,
                viewModel.uiState.value.customProxyUrlError
            )
            assertNull(setup.connectionTester.lastCustomProxyUrl)
            assertNull(viewModel.message.value)

            viewModel.onCustomProxyUrlChange("http://example.com")
            viewModel.testConnection()
            advanceUntilIdle()
            assertEquals(
                SettingsViewModel.INVALID_CUSTOM_PROXY_MESSAGE,
                viewModel.uiState.value.customProxyUrlError
            )
            assertNull(setup.connectionTester.lastCustomProxyUrl)
            assertNull(viewModel.message.value)
        }

    @Test
    fun testCustomProxySucceedsAndReportsSnackbar() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.onProviderModeChange(MetadataProviderMode.CUSTOM_PROXY)
            viewModel.onCustomProxyUrlChange("  https://my-proxy.workers.dev/  ")
            viewModel.testConnection()
            assertTrue(viewModel.uiState.value.isTestingConnection)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isTestingConnection)
            assertNull(viewModel.uiState.value.customProxyUrlError)
            assertEquals(
                "https://my-proxy.workers.dev",
                setup.connectionTester.lastCustomProxyUrl
            )
            assertEquals(
                UiText.StringResource(R.string.settings_test_connection_success),
                viewModel.message.value
            )
            assertEquals(0, setup.savedCallbackCount)
        }

    @Test
    fun testCustomProxyFailureMapsNetworkError() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.connectionTester.customProxyResult =
                Result.failure(ProxyIgdbException(null, "network down", IOException("offline")))
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.onProviderModeChange(MetadataProviderMode.CUSTOM_PROXY)
            viewModel.onCustomProxyUrlChange("https://my-proxy.workers.dev")
            viewModel.testConnection()
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isTestingConnection)
            assertEquals(
                UiText.StringResource(R.string.settings_test_connection_failed),
                viewModel.message.value
            )
        }

    @Test
    fun testDirectIgdbValidatesCredentialsBeforeTesting() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.onProviderModeChange(MetadataProviderMode.BYOK_IGDB)
            viewModel.testConnection()
            advanceUntilIdle()
            assertEquals(
                SettingsViewModel.BYOK_REQUIRED_MESSAGE,
                viewModel.uiState.value.byokCredentialsError
            )
            assertNull(setup.connectionTester.lastDirectIgdbCredentials)
            assertNull(viewModel.message.value)

            viewModel.onByokClientIdChange("client-id")
            viewModel.onByokClientSecretChange("   ")
            viewModel.testConnection()
            advanceUntilIdle()
            assertEquals(
                SettingsViewModel.INCOMPLETE_BYOK_MESSAGE,
                viewModel.uiState.value.byokCredentialsError
            )
            assertNull(setup.connectionTester.lastDirectIgdbCredentials)
        }

    @Test
    fun testDirectIgdbSucceedsWithTrimmedCredentials() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.onProviderModeChange(MetadataProviderMode.BYOK_IGDB)
            viewModel.onByokClientIdChange("  client-id  ")
            viewModel.onByokClientSecretChange("  client-secret  ")
            viewModel.testConnection()
            assertTrue(viewModel.uiState.value.isTestingConnection)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isTestingConnection)
            assertNull(viewModel.uiState.value.byokCredentialsError)
            assertEquals(
                "client-id" to "client-secret",
                setup.connectionTester.lastDirectIgdbCredentials
            )
            assertEquals(
                UiText.StringResource(R.string.settings_test_connection_success),
                viewModel.message.value
            )
        }

    @Test
    fun testDirectIgdbAuthFailureMapsToIgdbAuthMessage() =
        runTest(mainDispatcherRule.testDispatcher) {
            val setup = TestSetup()
            setup.connectionTester.directIgdbResult =
                Result.failure(DirectIgdbException(401, "invalid client"))
            val viewModel = setup.viewModel()
            advanceUntilIdle()

            viewModel.onProviderModeChange(MetadataProviderMode.BYOK_IGDB)
            viewModel.onByokClientIdChange("client-id")
            viewModel.onByokClientSecretChange("bad-secret")
            viewModel.testConnection()
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isTestingConnection)
            assertEquals(
                UiText.StringResource(R.string.error_igdb_auth),
                viewModel.message.value
            )
        }

    @Test
    fun defaultBackupFileNameUsesTimestampedJsonPattern() {
        val name = defaultBackupFileName(1_700_000_000_000L)
        assertTrue(Regex("""cartridges-backup-\d{8}-\d{6}\.json""").matches(name))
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

    private class FakePreferencesDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow<Preferences>(emptyPreferences())
        override val data: Flow<Preferences> = state

        override suspend fun updateData(
            transform: suspend (t: Preferences) -> Preferences
        ): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }
    }

    private class FakeBackupFileStore : BackupFileStore {
        val files = mutableMapOf<String, String>()
        var readError: Exception? = null
        var writeError: Exception? = null

        override suspend fun readText(uri: String): String {
            readError?.let { throw it }
            return files[uri] ?: throw IOException("No backup found for $uri")
        }

        override suspend fun writeText(uri: String, content: String) {
            writeError?.let { throw it }
            files[uri] = content
        }
    }

    private class FakeGameDao : GameDao {
        private val state = MutableStateFlow(emptyMap<String, GameEntity>())

        override fun observeAll(): Flow<List<GameEntity>> =
            state.map { map -> sorted(map.values) }

        override fun observeIds(): Flow<List<String>> =
            state.map { map -> map.keys.toList() }

        override suspend fun getAll(): List<GameEntity> = sorted(state.value.values)

        override suspend fun getById(id: String): GameEntity? = state.value[id]

        override fun observeById(id: String): Flow<GameEntity?> =
            state.map { map -> map[id] }

        override fun observeByStatus(status: GameStatus): Flow<List<GameEntity>> =
            state.map { map -> sorted(map.values.filter { it.userStatus == status }) }

        override fun observePinned(): Flow<List<GameEntity>> =
            state.map { map ->
                map.values
                    .filter { it.isPinned }
                    .sortedByDescending { it.updatedAt }
            }

        override suspend fun upsert(game: GameEntity) {
            state.update { current -> current + (game.id to game) }
        }

        override suspend fun upsertAll(games: List<GameEntity>) {
            state.update { current -> current + games.associateBy { it.id } }
        }

        override suspend fun delete(game: GameEntity) {
            state.update { current -> current - game.id }
        }

        override suspend fun deleteById(id: String): Int {
            var removed = 0
            state.update { current ->
                if (id in current) {
                    removed = 1
                    current - id
                } else {
                    current
                }
            }
            return removed
        }

        override suspend fun deleteAll() {
            state.value = emptyMap()
        }

        override suspend fun updatePinned(id: String, isPinned: Boolean, updatedAt: Long): Int {
            var count = 0
            state.update { current ->
                val existing = current[id] ?: return@update current
                count = 1
                current + (id to existing.copy(isPinned = isPinned, updatedAt = updatedAt))
            }
            return count
        }

        override suspend fun togglePinned(id: String, updatedAt: Long): Int {
            var count = 0
            state.update { current ->
                val existing = current[id] ?: return@update current
                count = 1
                current + (id to existing.copy(isPinned = !existing.isPinned, updatedAt = updatedAt))
            }
            return count
        }

        override suspend fun updateStatus(
            id: String,
            status: GameStatus,
            updatedAt: Long
        ): Int {
            var count = 0
            state.update { current ->
                val existing = current[id] ?: return@update current
                count = 1
                current + (id to existing.copy(userStatus = status, updatedAt = updatedAt))
            }
            return count
        }

        override suspend fun updateRating(id: String, rating: Float?, updatedAt: Long): Int {
            var count = 0
            state.update { current ->
                val existing = current[id] ?: return@update current
                count = 1
                current + (id to existing.copy(userRating = rating, updatedAt = updatedAt))
            }
            return count
        }

        override suspend fun updateNotes(id: String, notes: String?, updatedAt: Long): Int {
            var count = 0
            state.update { current ->
                val existing = current[id] ?: return@update current
                count = 1
                current + (id to existing.copy(userNotes = notes, updatedAt = updatedAt))
            }
            return count
        }

        override suspend fun updateCompletionHours(id: String, hours: Double?, updatedAt: Long): Int {
            var count = 0
            state.update { current ->
                val existing = current[id] ?: return@update current
                count = 1
                current + (id to existing.copy(userCompletionHours = hours, updatedAt = updatedAt))
            }
            return count
        }

        override suspend fun updateProtonDb(id: String, tier: ProtonDbTier, updatedAt: Long): Int {
            var count = 0
            state.update { current ->
                val existing = current[id] ?: return@update current
                count = 1
                current + (id to existing.copy(protonDbTier = tier, protonDbUpdatedAt = updatedAt))
            }
            return count
        }

        override suspend fun updateMetadata(
            id: String,
            title: String,
            igdbId: Long?,
            steamAppId: Int?,
            summary: String?,
            coverUrl: String?,
            igdbUrl: String?,
            screenshotUrls: List<String>,
        videos: List<GameVideo>,
            releaseYear: Int?,
            releaseDateEpochSec: Long?,
            genres: List<String>,
            platforms: List<String>,
            developers: List<String>,
            publishers: List<String>,
            igdbRating: Float?,
            protonDbTier: ProtonDbTier?,
            protonDbUpdatedAt: Long?,
            timeToBeat: IgdbTimeToBeat?,
            relatedGames: List<RelatedGameRef>,
            similarGames: List<RelatedGameRef>
        ): Int {
            var count = 0
            state.update { current ->
                val existing = current[id] ?: return@update current
                count = 1
                current + (
                    id to existing.copy(
                        title = title,
                        igdbId = igdbId,
                        steamAppId = steamAppId,
                        summary = summary,
                        coverUrl = coverUrl,
                        igdbUrl = igdbUrl,
                        screenshotUrls = screenshotUrls,
                        releaseYear = releaseYear,
                        releaseDateEpochSec = releaseDateEpochSec,
                        genres = genres,
                        platforms = platforms,
                        developers = developers,
                        publishers = publishers,
                        igdbRating = igdbRating,
                        protonDbTier = protonDbTier,
                        protonDbUpdatedAt = protonDbUpdatedAt,
                        timeToBeat = timeToBeat,
                        relatedGames = relatedGames,
                        similarGames = similarGames
                    )
                )
            }
            return count
        }

        private fun sorted(entities: Collection<GameEntity>): List<GameEntity> =
            entities.sortedWith(
                compareByDescending<GameEntity> { it.isPinned }
                    .thenByDescending { it.updatedAt }
                    .thenBy { it.id }
            )
    }
}
