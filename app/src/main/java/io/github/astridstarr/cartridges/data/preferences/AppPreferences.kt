// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.astridstarr.cartridges.data.remote.TwitchAccessToken
import io.github.astridstarr.cartridges.data.remote.TwitchTokenCache
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.MetadataProviderMode
import io.github.astridstarr.cartridges.domain.model.ThemeMode
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

data class AppSettings(
    val providerMode: MetadataProviderMode = MetadataProviderMode.DEFAULT_PROXY,
    val customProxyUrl: String = "",
    val byokTwitchClientId: String = "",
    val byokTwitchClientSecret: String = "",
    val showNsfw: Boolean = false,
    val hapticsEnabled: Boolean = true,
    val defaultAddStatus: GameStatus? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColorEnabled: Boolean = true
) {
    val hasByokCredentials: Boolean
        get() = byokTwitchClientId.isNotBlank() && byokTwitchClientSecret.isNotBlank()

    val hasCustomProxyUrl: Boolean
        get() = customProxyUrl.isNotBlank()

    override fun toString(): String =
        "AppSettings(providerMode=$providerMode, customProxyUrl=$customProxyUrl, " +
            "byokTwitchClientId=${if (byokTwitchClientId.isBlank()) "" else "REDACTED"}, " +
            "byokTwitchClientSecret=${if (byokTwitchClientSecret.isBlank()) "" else "REDACTED"}, showNsfw=$showNsfw, " +
            "hapticsEnabled=$hapticsEnabled, defaultAddStatus=$defaultAddStatus, " +
            "themeMode=$themeMode, dynamicColorEnabled=$dynamicColorEnabled)"
}

/**
 * DataStore-backed settings for the IGDB provider modes
 * ([MetadataProviderMode.DEFAULT_PROXY], [MetadataProviderMode.CUSTOM_PROXY],
 * and [MetadataProviderMode.BYOK_IGDB]), optional Twitch/IGDB BYOK credentials,
 * and the cached OAuth token.
 *
 * Sensitive values (`byok_twitch_client_secret` and `twitch_access_token`) are
 * encrypted at rest through [secretCipher] (AndroidKeyStore AES-256-GCM on
 * device).
 */
class AppPreferences(
    private val dataStore: DataStore<Preferences>,
    private val secretCipher: SecretCipher = NoOpSecretCipher,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : TwitchTokenCache {
    constructor(context: Context) : this(
        dataStore = context.applicationContext.settingsDataStore,
        secretCipher = AndroidKeyStoreSecretCipher()
    )

    val settings: Flow<AppSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map(::toSettings)
        .flowOn(ioDispatcher)

    val providerMode: Flow<MetadataProviderMode> =
        settings.map { it.providerMode }

    val customProxyUrl: Flow<String> =
        settings.map { it.customProxyUrl }

    val byokTwitchClientId: Flow<String> =
        settings.map { it.byokTwitchClientId }

    val byokTwitchClientSecret: Flow<String> =
        settings.map { it.byokTwitchClientSecret }

    val showNsfw: Flow<Boolean> =
        settings.map { it.showNsfw }

    val hapticsEnabled: Flow<Boolean> =
        settings.map { it.hapticsEnabled }

    val defaultAddStatus: Flow<GameStatus?> =
        settings.map { it.defaultAddStatus }

    val themeMode: Flow<ThemeMode> =
        settings.map { it.themeMode }

    val dynamicColorEnabled: Flow<Boolean> =
        settings.map { it.dynamicColorEnabled }

    suspend fun getSettings(): AppSettings = settings.first()

    suspend fun setProviderMode(mode: MetadataProviderMode) {
        dataStore.edit { prefs ->
            prefs[KEY_PROVIDER_MODE] = mode.name
        }
    }

    suspend fun setCustomProxyUrl(url: String) {
        val normalized = url.trim().trimEnd('/')
        dataStore.edit { prefs ->
            if (normalized.isBlank()) {
                prefs.remove(KEY_CUSTOM_PROXY_URL)
            } else {
                prefs[KEY_CUSTOM_PROXY_URL] = normalized
            }
        }
    }

    suspend fun setShowNsfw(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_SHOW_NSFW] = enabled
        }
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_HAPTICS_ENABLED] = enabled
        }
    }

    suspend fun setDefaultAddStatus(status: GameStatus?) {
        dataStore.edit { prefs ->
            if (status == null) {
                prefs.remove(KEY_DEFAULT_ADD_STATUS)
            } else {
                prefs[KEY_DEFAULT_ADD_STATUS] = status.name
            }
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.name
        }
    }

    suspend fun setDynamicColorEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_DYNAMIC_COLOR_ENABLED] = enabled
        }
    }

    suspend fun saveByokCredentials(clientId: String, clientSecret: String) {
        val normalizedId = clientId.trim()
        val normalizedSecret = clientSecret.trim()
        val encryptedSecret = if (normalizedSecret.isEmpty()) {
            null
        } else {
            withContext(ioDispatcher) { secretCipher.encrypt(normalizedSecret) }
        }
        dataStore.edit { prefs ->
            if (normalizedId.isEmpty()) {
                prefs.remove(KEY_BYOK_CLIENT_ID)
            } else {
                prefs[KEY_BYOK_CLIENT_ID] = normalizedId
            }
            if (encryptedSecret == null) {
                prefs.remove(KEY_BYOK_CLIENT_SECRET)
            } else {
                prefs[KEY_BYOK_CLIENT_SECRET] = encryptedSecret
            }
            prefs.remove(KEY_TWITCH_ACCESS_TOKEN)
            prefs.remove(KEY_TWITCH_TOKEN_EXPIRES_AT)
        }
    }

    suspend fun clearByokCredentials() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_BYOK_CLIENT_ID)
            prefs.remove(KEY_BYOK_CLIENT_SECRET)
            prefs.remove(KEY_TWITCH_ACCESS_TOKEN)
            prefs.remove(KEY_TWITCH_TOKEN_EXPIRES_AT)
        }
    }

    override suspend fun getToken(): TwitchAccessToken? {
        val prefs = dataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .first()
        val rawToken = prefs[KEY_TWITCH_ACCESS_TOKEN] ?: return null
        val token = withContext(ioDispatcher) {
            secretCipher.decrypt(rawToken)
        }?.trim().orEmpty()
        val expiresAt = prefs[KEY_TWITCH_TOKEN_EXPIRES_AT] ?: return null
        if (token.isEmpty()) return null
        return TwitchAccessToken(
            accessToken = token,
            expiresAtEpochSeconds = expiresAt
        )
    }

    override suspend fun saveToken(token: TwitchAccessToken) {
        val normalizedToken = token.accessToken.trim()
        if (normalizedToken.isEmpty()) {
            clearToken()
            return
        }
        val encryptedToken = withContext(ioDispatcher) {
            secretCipher.encrypt(normalizedToken)
        }
        dataStore.edit { prefs ->
            prefs[KEY_TWITCH_ACCESS_TOKEN] = encryptedToken
            prefs[KEY_TWITCH_TOKEN_EXPIRES_AT] = token.expiresAtEpochSeconds
        }
    }

    override suspend fun clearToken() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_TWITCH_ACCESS_TOKEN)
            prefs.remove(KEY_TWITCH_TOKEN_EXPIRES_AT)
        }
    }

    private fun toSettings(prefs: Preferences): AppSettings {
        val rawSecret = prefs[KEY_BYOK_CLIENT_SECRET]
        val decryptedSecret = if (rawSecret.isNullOrBlank()) {
            ""
        } else {
            secretCipher.decrypt(rawSecret)?.trim().orEmpty()
        }
        return AppSettings(
            providerMode = parseProviderMode(prefs[KEY_PROVIDER_MODE]),
            customProxyUrl = prefs[KEY_CUSTOM_PROXY_URL]?.trim()?.trimEnd('/').orEmpty(),
            byokTwitchClientId = prefs[KEY_BYOK_CLIENT_ID]?.trim().orEmpty(),
            byokTwitchClientSecret = decryptedSecret,
            showNsfw = prefs[KEY_SHOW_NSFW] ?: false,
            hapticsEnabled = prefs[KEY_HAPTICS_ENABLED] ?: true,
            defaultAddStatus = parseDefaultAddStatus(prefs[KEY_DEFAULT_ADD_STATUS]),
            themeMode = parseThemeMode(prefs[KEY_THEME_MODE]),
            dynamicColorEnabled = prefs[KEY_DYNAMIC_COLOR_ENABLED] ?: true
        )
    }

    /**
     * Only the current `DEFAULT_PROXY`, `CUSTOM_PROXY`, and `BYOK_IGDB` values
     * are honored. Legacy stored values (`AUTO`, `DIRECT_IGDB`, `STEAM_ONLY`)
     * and invalid values migrate safely to `DEFAULT_PROXY`.
     */
    private fun parseProviderMode(raw: String?): MetadataProviderMode {
        val normalized = raw?.trim()?.uppercase() ?: return MetadataProviderMode.DEFAULT_PROXY
        return when (normalized) {
            MetadataProviderMode.DEFAULT_PROXY.name -> MetadataProviderMode.DEFAULT_PROXY
            MetadataProviderMode.CUSTOM_PROXY.name -> MetadataProviderMode.CUSTOM_PROXY
            MetadataProviderMode.BYOK_IGDB.name -> MetadataProviderMode.BYOK_IGDB
            else -> MetadataProviderMode.DEFAULT_PROXY
        }
    }

    /**
     * Accepts any [GameStatus] stored by enum name (case-insensitively).
     * Null, blank, legacy `"ASK"`, and unknown values map to `null`
     * ("Ask each time").
     */
    private fun parseDefaultAddStatus(raw: String?): GameStatus? {
        val normalized = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (normalized.equals("ASK", ignoreCase = true)) return null
        return GameStatus.entries.firstOrNull { it.name.equals(normalized, ignoreCase = true) }
    }

    private fun parseThemeMode(raw: String?): ThemeMode {
        val normalized = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return ThemeMode.SYSTEM
        return ThemeMode.entries.firstOrNull { it.name.equals(normalized, ignoreCase = true) }
            ?: ThemeMode.SYSTEM
    }

    companion object {
        const val DATA_STORE_NAME = "cartridges_settings"

        private val KEY_PROVIDER_MODE = stringPreferencesKey("provider_mode")
        private val KEY_CUSTOM_PROXY_URL = stringPreferencesKey("custom_proxy_url")
        private val KEY_BYOK_CLIENT_ID = stringPreferencesKey("byok_twitch_client_id")
        private val KEY_BYOK_CLIENT_SECRET = stringPreferencesKey("byok_twitch_client_secret")
        private val KEY_TWITCH_ACCESS_TOKEN = stringPreferencesKey("twitch_access_token")
        private val KEY_TWITCH_TOKEN_EXPIRES_AT = longPreferencesKey("twitch_token_expires_at")
        private val KEY_SHOW_NSFW = booleanPreferencesKey("show_nsfw")
        private val KEY_HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        private val KEY_DEFAULT_ADD_STATUS = stringPreferencesKey("default_add_status")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_DYNAMIC_COLOR_ENABLED = booleanPreferencesKey("dynamic_color_enabled")
    }
}

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = AppPreferences.DATA_STORE_NAME
)
