// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.remote

/**
 * A Twitch OAuth2 app access token issued through the client-credentials flow.
 */
data class TwitchAccessToken(
    val accessToken: String,
    val expiresAtEpochSeconds: Long
) {
    fun isValid(
        nowEpochSeconds: Long,
        skewSeconds: Long = DEFAULT_SKEW_SECONDS
    ): Boolean = accessToken.isNotBlank() &&
        expiresAtEpochSeconds > nowEpochSeconds + skewSeconds

    override fun toString(): String =
        "TwitchAccessToken(accessToken=REDACTED, expiresAtEpochSeconds=$expiresAtEpochSeconds)"

    companion object {
        const val DEFAULT_SKEW_SECONDS = 60L
    }
}

/**
 * Local cache for the Twitch OAuth2 bearer token used by Tier 3 Direct IGDB.
 */
interface TwitchTokenCache {
    suspend fun getToken(): TwitchAccessToken?
    suspend fun saveToken(token: TwitchAccessToken)
    suspend fun clearToken()
}

/**
 * Non-persistent fallback cache used when no DataStore-backed cache is provided.
 */
class InMemoryTwitchTokenCache : TwitchTokenCache {
    @Volatile
    private var cached: TwitchAccessToken? = null

    override suspend fun getToken(): TwitchAccessToken? = cached

    override suspend fun saveToken(token: TwitchAccessToken) {
        cached = token
    }

    override suspend fun clearToken() {
        cached = null
    }
}
