package io.github.astridstarr.cartridges.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.astridstarr.cartridges.data.remote.TwitchAccessToken
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.MetadataProviderMode
import io.github.astridstarr.cartridges.domain.model.ThemeMode
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppPreferencesTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var preferences: AppPreferences

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + Job())
        val file = File(tempFolder.newFolder(), "test_settings.preferences_pb")
        dataStore = PreferenceDataStoreFactory.create(scope = scope) { file }
        preferences = AppPreferences(dataStore)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun defaultsAreSafeWhenNothingStored() = runBlocking {
        val settings = preferences.getSettings()

        assertEquals(MetadataProviderMode.DEFAULT_PROXY, settings.providerMode)
        assertEquals("", settings.customProxyUrl)
        assertFalse(settings.hasCustomProxyUrl)
        assertEquals("", settings.byokTwitchClientId)
        assertEquals("", settings.byokTwitchClientSecret)
        assertFalse(settings.hasByokCredentials)
        assertTrue(settings.hapticsEnabled)
        assertNull(settings.defaultAddStatus)
        assertEquals(MetadataProviderMode.DEFAULT_PROXY, preferences.providerMode.first())
        assertEquals("", preferences.customProxyUrl.first())
        assertTrue(preferences.hapticsEnabled.first())
        assertNull(preferences.defaultAddStatus.first())
        assertNull(preferences.getToken())
    }

    @Test
    fun providerModeRoundTripsAndLegacyOrInvalidValuesMigrateToDefaultProxy() = runBlocking {
        preferences.setProviderMode(MetadataProviderMode.BYOK_IGDB)
        assertEquals(MetadataProviderMode.BYOK_IGDB, preferences.providerMode.first())

        preferences.setProviderMode(MetadataProviderMode.CUSTOM_PROXY)
        assertEquals(MetadataProviderMode.CUSTOM_PROXY, preferences.providerMode.first())
        assertEquals(MetadataProviderMode.CUSTOM_PROXY, preferences.getSettings().providerMode)

        preferences.setProviderMode(MetadataProviderMode.DEFAULT_PROXY)
        assertEquals(MetadataProviderMode.DEFAULT_PROXY, preferences.providerMode.first())

        listOf("AUTO", "DIRECT_IGDB", "STEAM_ONLY", "NOT_A_MODE").forEach { raw ->
            dataStore.edit { prefs ->
                prefs[stringPreferencesKey("provider_mode")] = raw
            }
            assertEquals(MetadataProviderMode.DEFAULT_PROXY, preferences.providerMode.first())
        }
    }

    @Test
    fun customProxyUrlIsTrimmedPersistedAndClearable() = runBlocking {
        preferences.setCustomProxyUrl("  https://my-proxy.example.workers.dev///  ")

        val settings = preferences.getSettings()
        assertEquals("https://my-proxy.example.workers.dev", settings.customProxyUrl)
        assertTrue(settings.hasCustomProxyUrl)
        assertEquals(
            "https://my-proxy.example.workers.dev",
            preferences.customProxyUrl.first()
        )

        preferences.setCustomProxyUrl("   ")
        val cleared = preferences.getSettings()
        assertEquals("", cleared.customProxyUrl)
        assertFalse(cleared.hasCustomProxyUrl)
        assertEquals("", preferences.customProxyUrl.first())
    }

    @Test
    fun customProxyUrlReadsStoredValueTrimmedWithoutTrailingSlash() = runBlocking {
        dataStore.edit { prefs ->
            prefs[stringPreferencesKey("custom_proxy_url")] =
                "  https://self-hosted.example.com/api/  "
        }
        assertEquals(
            "https://self-hosted.example.com/api",
            preferences.getSettings().customProxyUrl
        )
    }

    @Test
    fun byokCredentialsAreTrimmedPersistedAndClearable() = runBlocking {
        preferences.saveByokCredentials("  my-client-id  ", "  my-secret  ")

        val settings = preferences.getSettings()
        assertEquals("my-client-id", settings.byokTwitchClientId)
        assertEquals("my-secret", settings.byokTwitchClientSecret)
        assertTrue(settings.hasByokCredentials)
        assertEquals("my-client-id", preferences.byokTwitchClientId.first())
        assertEquals("my-secret", preferences.byokTwitchClientSecret.first())

        preferences.clearByokCredentials()
        val cleared = preferences.getSettings()
        assertEquals("", cleared.byokTwitchClientId)
        assertEquals("", cleared.byokTwitchClientSecret)
        assertFalse(cleared.hasByokCredentials)
    }

    @Test
    fun partialByokCredentialsDoNotCountAsConfigured() = runBlocking {
        preferences.saveByokCredentials("only-id", "   ")
        val settings = preferences.getSettings()
        assertEquals("only-id", settings.byokTwitchClientId)
        assertEquals("", settings.byokTwitchClientSecret)
        assertFalse(settings.hasByokCredentials)
    }

    @Test
    fun tokenCacheRoundTripsAndClears() = runBlocking {
        assertNull(preferences.getToken())

        val token = TwitchAccessToken(
            accessToken = "  cached-token  ",
            expiresAtEpochSeconds = 1_700_000_000L
        )
        preferences.saveToken(token)

        assertEquals(
            TwitchAccessToken("cached-token", 1_700_000_000L),
            preferences.getToken()
        )

        preferences.clearToken()
        assertNull(preferences.getToken())
    }

    @Test
    fun changingByokCredentialsInvalidatesCachedToken() = runBlocking {
        preferences.saveByokCredentials("client-a", "secret-a")
        preferences.saveToken(TwitchAccessToken("token-a", 1_700_000_000L))

        preferences.saveByokCredentials("client-b", "secret-b")

        assertNull(preferences.getToken())
        assertEquals("client-b", preferences.byokTwitchClientId.first())
    }

    @Test
    fun clearingByokCredentialsAlsoClearsCachedToken() = runBlocking {
        preferences.saveByokCredentials("client-a", "secret-a")
        preferences.saveToken(TwitchAccessToken("token-a", 1_700_000_000L))

        preferences.clearByokCredentials()

        assertNull(preferences.getToken())
    }

    @Test
    fun updatesToDistinctSettingsDoNotClobberEachOther() = runBlocking {
        preferences.setProviderMode(MetadataProviderMode.BYOK_IGDB)
        preferences.saveByokCredentials("id", "secret")

        val settings = preferences.getSettings()
        assertEquals(MetadataProviderMode.BYOK_IGDB, settings.providerMode)
        assertEquals("id", settings.byokTwitchClientId)
        assertEquals("secret", settings.byokTwitchClientSecret)
    }

    @Test
    fun encryptsByokSecretAndTokenAtRestAndReadsLegacyPlaintext() = runBlocking {
        val cipher = object : SecretCipher {
            override fun encrypt(plaintext: String): String = "enc:v1:" + plaintext.reversed()
            override fun decrypt(stored: String): String? = when {
                stored == "enc:v1:CORRUPT" -> null
                stored.startsWith("enc:v1:") -> stored.removePrefix("enc:v1:").reversed()
                else -> stored
            }
        }
        val encryptedPrefs = AppPreferences(dataStore, cipher)

        encryptedPrefs.saveByokCredentials("client-id", "super-secret")
        encryptedPrefs.saveToken(TwitchAccessToken("bearer-xyz", 1_800_000_000L))

        val rawPrefs = dataStore.data.first()
        assertEquals("enc:v1:terces-repus", rawPrefs[stringPreferencesKey("byok_twitch_client_secret")])
        assertEquals("enc:v1:zyx-reraeb", rawPrefs[stringPreferencesKey("twitch_access_token")])

        assertEquals("super-secret", encryptedPrefs.getSettings().byokTwitchClientSecret)
        assertEquals("bearer-xyz", encryptedPrefs.getToken()?.accessToken)

        // Legacy unencrypted values stored prior to encryption remain readable
        dataStore.edit { prefs ->
            prefs[stringPreferencesKey("byok_twitch_client_secret")] = "legacy-plain"
        }
        assertEquals("legacy-plain", encryptedPrefs.getSettings().byokTwitchClientSecret)

        // Corrupted ciphertext fails closed without crashing
        dataStore.edit { prefs ->
            prefs[stringPreferencesKey("byok_twitch_client_secret")] = "enc:v1:CORRUPT"
            prefs[stringPreferencesKey("twitch_access_token")] = "enc:v1:CORRUPT"
        }
        assertEquals("", encryptedPrefs.getSettings().byokTwitchClientSecret)
        assertNull(encryptedPrefs.getToken())
    }

    @Test
    fun showNsfwDefaultsOffAndRoundTrips() = runBlocking {
        assertFalse(preferences.getSettings().showNsfw)
        assertFalse(preferences.showNsfw.first())

        preferences.setShowNsfw(true)
        assertTrue(preferences.getSettings().showNsfw)
        assertTrue(preferences.showNsfw.first())

        preferences.setShowNsfw(false)
        assertFalse(preferences.getSettings().showNsfw)
    }

    @Test
    fun hapticsEnabledDefaultsOnAndRoundTrips() = runBlocking {
        assertTrue(preferences.getSettings().hapticsEnabled)
        assertTrue(preferences.hapticsEnabled.first())

        preferences.setHapticsEnabled(false)
        assertFalse(preferences.getSettings().hapticsEnabled)
        assertFalse(preferences.hapticsEnabled.first())

        preferences.setHapticsEnabled(true)
        assertTrue(preferences.getSettings().hapticsEnabled)
        assertTrue(preferences.hapticsEnabled.first())
    }

    @Test
    fun defaultAddStatusDefaultsNullAndRoundTripsAllStatuses() = runBlocking {
        assertNull(preferences.getSettings().defaultAddStatus)
        assertNull(preferences.defaultAddStatus.first())

        GameStatus.entries.forEach { status ->
            preferences.setDefaultAddStatus(status)
            assertEquals(status, preferences.getSettings().defaultAddStatus)
            assertEquals(status, preferences.defaultAddStatus.first())
        }

        preferences.setDefaultAddStatus(null)
        assertNull(preferences.getSettings().defaultAddStatus)
        assertNull(preferences.defaultAddStatus.first())
    }

    @Test
    fun defaultAddStatusParsesCaseInsensitivelyAndFallsBackToNull() = runBlocking {
        dataStore.edit { prefs ->
            prefs[stringPreferencesKey("default_add_status")] = "playing"
        }
        assertEquals(GameStatus.PLAYING, preferences.getSettings().defaultAddStatus)

        listOf("ASK", "ask", "", "   ", "NOT_A_STATUS").forEach { raw ->
            dataStore.edit { prefs ->
                prefs[stringPreferencesKey("default_add_status")] = raw
            }
            assertNull(preferences.getSettings().defaultAddStatus)
        }
    }

    @Test
    fun themeModeDefaultsToSystemAndRoundTrips() = runBlocking {
        assertEquals(ThemeMode.SYSTEM, preferences.getSettings().themeMode)
        assertEquals(ThemeMode.SYSTEM, preferences.themeMode.first())

        ThemeMode.entries.forEach { mode ->
            preferences.setThemeMode(mode)
            assertEquals(mode, preferences.getSettings().themeMode)
            assertEquals(mode, preferences.themeMode.first())
        }
    }

    @Test
    fun themeModeParsesCaseInsensitivelyAndFallsBackToSystem() = runBlocking {
        dataStore.edit { prefs ->
            prefs[stringPreferencesKey("theme_mode")] = "dark"
        }
        assertEquals(ThemeMode.DARK, preferences.getSettings().themeMode)

        listOf("", "   ", "NOT_A_THEME").forEach { raw ->
            dataStore.edit { prefs ->
                prefs[stringPreferencesKey("theme_mode")] = raw
            }
            assertEquals(ThemeMode.SYSTEM, preferences.getSettings().themeMode)
        }
    }

    @Test
    fun dynamicColorEnabledDefaultsOnAndRoundTrips() = runBlocking {
        assertTrue(preferences.getSettings().dynamicColorEnabled)
        assertTrue(preferences.dynamicColorEnabled.first())

        preferences.setDynamicColorEnabled(false)
        assertFalse(preferences.getSettings().dynamicColorEnabled)
        assertFalse(preferences.dynamicColorEnabled.first())

        preferences.setDynamicColorEnabled(true)
        assertTrue(preferences.getSettings().dynamicColorEnabled)
        assertTrue(preferences.dynamicColorEnabled.first())
    }
}
