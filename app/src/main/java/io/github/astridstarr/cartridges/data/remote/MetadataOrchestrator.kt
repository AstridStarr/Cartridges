// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.remote

import io.github.astridstarr.cartridges.data.preferences.AppPreferences
import io.github.astridstarr.cartridges.data.preferences.AppSettings
import io.github.astridstarr.cartridges.domain.model.BrowseSort
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.HomeDiscoveryFeed
import io.github.astridstarr.cartridges.domain.model.HomeSection
import io.github.astridstarr.cartridges.domain.model.MetadataProviderMode
import io.github.astridstarr.cartridges.domain.model.MetadataSource
import io.github.astridstarr.cartridges.domain.model.SearchFilters
import io.github.astridstarr.cartridges.domain.model.SearchSort
import java.io.IOException
import kotlinx.coroutines.CancellationException

/**
 * Result of a metadata search, including which IGDB provider produced it.
 */
data class MetadataSearchResult(
    val games: List<Game>,
    val source: MetadataSource,
    val hasMore: Boolean = false,
    val nextOffset: Int = games.size
)

/**
 * Result of a metadata detail lookup with provider attribution.
 */
data class MetadataGameResult(
    val game: Game,
    val source: MetadataSource
)

/**
 * A single provider failure recorded while routing a metadata request.
 */
data class MetadataAttemptFailure(
    val source: MetadataSource,
    val message: String,
    val cause: Throwable? = null
)

/**
 * Thrown when the configured metadata provider fails or is misconfigured.
 */
class MetadataOrchestratorException(
    val failures: List<MetadataAttemptFailure>
) : IOException(
    "Metadata request failed: " + failures.joinToString("; ") {
        "${it.source.displayName}: ${it.message}"
    },
    failures.lastOrNull()?.cause
)

/**
 * Coordinates the IGDB metadata providers according to [MetadataProviderMode]:
 *
 * - [MetadataProviderMode.DEFAULT_PROXY]: Cloudflare Worker IGDB proxy ([ProxyIgdbClient])
 * - [MetadataProviderMode.CUSTOM_PROXY]: Self-hosted Worker IGDB proxy ([ProxyIgdbClient])
 * - [MetadataProviderMode.BYOK_IGDB]: Direct Twitch OAuth2 + IGDB v4 ([DirectIgdbClient])
 */
class MetadataOrchestrator(
    private val preferences: AppPreferences? = null,
    private val defaultProxyClient: ProxyIgdbClient = ProxyIgdbClient(),
    private val directIgdbClientFactory: (
        clientId: String,
        clientSecret: String,
        tokenCache: TwitchTokenCache
    ) -> DirectIgdbClient = { clientId, clientSecret, tokenCache ->
        DirectIgdbClient(
            clientId = clientId,
            clientSecret = clientSecret,
            tokenCache = tokenCache
        )
    },
    private val tokenCache: TwitchTokenCache = preferences ?: InMemoryTwitchTokenCache(),
    private val settingsProvider: suspend () -> AppSettings = {
        preferences?.getSettings() ?: AppSettings()
    },
    private val customProxyClientFactory: (baseUrl: String) -> ProxyIgdbClient = { baseUrl ->
        ProxyIgdbClient(baseUrl = baseUrl)
    }
) {
    @Volatile
    private var cachedDirectIgdb: Triple<String, String, DirectIgdbClient>? = null

    @Volatile
    private var cachedCustomProxy: Pair<String, ProxyIgdbClient>? = null

    /** Evicts any cached BYOK IGDB client and custom proxy client from memory. */
    fun clearCachedClients() {
        cachedDirectIgdb = null
        cachedCustomProxy = null
    }

    suspend fun search(
        query: String,
        limit: Int = DEFAULT_SEARCH_LIMIT,
        offset: Int = DEFAULT_SEARCH_OFFSET,
        sort: SearchSort = SearchSort.RELEVANT,
        filters: SearchFilters = SearchFilters()
    ): MetadataSearchResult {
        require(limit >= 1) { "limit must be at least 1" }
        require(offset >= 0) { "offset must not be negative" }

        val normalizedFilters = filters.normalized()
        val settings = settingsProvider()
        if (query.isBlank() && normalizedFilters.isEmpty) {
            return MetadataSearchResult(
                games = emptyList(),
                source = primarySource(settings.providerMode)
            )
        }

        return when (settings.providerMode) {
            MetadataProviderMode.DEFAULT_PROXY -> execute(MetadataSource.DEFAULT_PROXY) {
                val response = defaultProxyClient.search(
                    query = query,
                    limit = limit,
                    offset = offset,
                    sort = sort,
                    includeNsfw = settings.showNsfw,
                    filters = normalizedFilters
                )
                MetadataSearchResult(
                    games = response.results.map { it.toGame() },
                    source = MetadataSource.DEFAULT_PROXY,
                    hasMore = response.hasMore ?: (response.results.size >= limit),
                    nextOffset = response.nextOffset ?: (offset + response.results.size)
                )
            }

            MetadataProviderMode.CUSTOM_PROXY -> {
                val client = requireCustomProxyClient(settings)
                execute(MetadataSource.CUSTOM_PROXY) {
                    val response = client.search(
                        query = query,
                        limit = limit,
                        offset = offset,
                        sort = sort,
                        includeNsfw = settings.showNsfw,
                        filters = normalizedFilters
                    )
                    MetadataSearchResult(
                        games = response.results.map { it.toGame() },
                        source = MetadataSource.CUSTOM_PROXY,
                        hasMore = response.hasMore ?: (response.results.size >= limit),
                        nextOffset = response.nextOffset ?: (offset + response.results.size)
                    )
                }
            }

            MetadataProviderMode.BYOK_IGDB -> {
                val client = requireDirectIgdbClient(settings)
                execute(MetadataSource.BYOK_IGDB) {
                    val response = client.search(
                        query = query,
                        limit = limit,
                        offset = offset,
                        sort = sort,
                        includeNsfw = settings.showNsfw,
                        filters = normalizedFilters
                    )
                    MetadataSearchResult(
                        games = response.results.map { it.toGame() },
                        source = MetadataSource.BYOK_IGDB,
                        hasMore = response.hasMore,
                        nextOffset = response.nextOffset
                    )
                }
            }
        }
    }

    suspend fun browse(
        section: HomeSection? = null,
        filters: SearchFilters = SearchFilters(),
        limit: Int = DEFAULT_SEARCH_LIMIT,
        offset: Int = DEFAULT_SEARCH_OFFSET,
        sort: BrowseSort = BrowseSort.POPULAR
    ): MetadataSearchResult {
        require(limit >= 1) { "limit must be at least 1" }
        require(offset >= 0) { "offset must not be negative" }

        val normalizedFilters = filters.normalized()
        val settings = settingsProvider()
        return when (settings.providerMode) {
            MetadataProviderMode.DEFAULT_PROXY -> execute(MetadataSource.DEFAULT_PROXY) {
                val response = defaultProxyClient.browse(
                    section = section,
                    filters = normalizedFilters,
                    limit = limit,
                    offset = offset,
                    sort = sort,
                    includeNsfw = settings.showNsfw
                )
                MetadataSearchResult(
                    games = response.results.map { it.toGame() },
                    source = MetadataSource.DEFAULT_PROXY,
                    hasMore = response.hasMore ?: (response.results.size >= limit),
                    nextOffset = response.nextOffset ?: (offset + response.results.size)
                )
            }

            MetadataProviderMode.CUSTOM_PROXY -> {
                val client = requireCustomProxyClient(settings)
                execute(MetadataSource.CUSTOM_PROXY) {
                    val response = client.browse(
                        section = section,
                        filters = normalizedFilters,
                        limit = limit,
                        offset = offset,
                        sort = sort,
                        includeNsfw = settings.showNsfw
                    )
                    MetadataSearchResult(
                        games = response.results.map { it.toGame() },
                        source = MetadataSource.CUSTOM_PROXY,
                        hasMore = response.hasMore ?: (response.results.size >= limit),
                        nextOffset = response.nextOffset ?: (offset + response.results.size)
                    )
                }
            }

            MetadataProviderMode.BYOK_IGDB -> {
                val client = requireDirectIgdbClient(settings)
                execute(MetadataSource.BYOK_IGDB) {
                    val response = client.browse(
                        section = section,
                        filters = normalizedFilters,
                        limit = limit,
                        offset = offset,
                        sort = sort,
                        includeNsfw = settings.showNsfw
                    )
                    MetadataSearchResult(
                        games = response.results.map { it.toGame() },
                        source = MetadataSource.BYOK_IGDB,
                        hasMore = response.hasMore,
                        nextOffset = response.nextOffset
                    )
                }
            }
        }
    }

    suspend fun fetchHomeDiscovery(limit: Int = DEFAULT_HOME_LIMIT): HomeDiscoveryFeed {
        val settings = settingsProvider()
        return when (settings.providerMode) {
            MetadataProviderMode.DEFAULT_PROXY -> execute(MetadataSource.DEFAULT_PROXY) {
                defaultProxyClient.fetchHomeDiscovery(limit, settings.showNsfw)
            }

            MetadataProviderMode.CUSTOM_PROXY -> {
                val client = requireCustomProxyClient(settings)
                execute(MetadataSource.CUSTOM_PROXY) {
                    client.fetchHomeDiscovery(limit, settings.showNsfw)
                }
            }

            MetadataProviderMode.BYOK_IGDB -> {
                val client = requireDirectIgdbClient(settings)
                execute(MetadataSource.BYOK_IGDB) {
                    client.fetchHomeDiscovery(limit, settings.showNsfw)
                }
            }
        }
    }

    /**
     * Fetches full game details by IGDB id. Returns null when the provider
     * reports the game as not found; throws [MetadataOrchestratorException] on errors.
     */
    suspend fun getGame(igdbId: Long): MetadataGameResult? {
        require(igdbId > 0L) { "IGDB game id must be positive" }

        val settings = settingsProvider()
        return when (settings.providerMode) {
            MetadataProviderMode.DEFAULT_PROXY -> execute(MetadataSource.DEFAULT_PROXY) {
                defaultProxyClient.getGame(igdbId, settings.showNsfw)?.toGame()
            }?.let { MetadataGameResult(game = it, source = MetadataSource.DEFAULT_PROXY) }

            MetadataProviderMode.CUSTOM_PROXY -> {
                val client = requireCustomProxyClient(settings)
                execute(MetadataSource.CUSTOM_PROXY) {
                    client.getGame(igdbId, settings.showNsfw)?.toGame()
                }?.let { MetadataGameResult(game = it, source = MetadataSource.CUSTOM_PROXY) }
            }

            MetadataProviderMode.BYOK_IGDB -> {
                val client = requireDirectIgdbClient(settings)
                execute(MetadataSource.BYOK_IGDB) {
                    client.getGame(igdbId, settings.showNsfw)?.toGame()
                }?.let { MetadataGameResult(game = it, source = MetadataSource.BYOK_IGDB) }
            }
        }
    }

    suspend fun getGame(game: Game): MetadataGameResult? {
        val igdbId = game.igdbId ?: Game.parseIgdbId(game.id)
            ?: throw IllegalArgumentException("Game has no IGDB identifier")
        return getGame(igdbId)
    }

    private fun requireDirectIgdbClient(settings: AppSettings): DirectIgdbClient {
        if (!settings.hasByokCredentials) {
            throw MetadataOrchestratorException(
                listOf(
                    MetadataAttemptFailure(
                        source = MetadataSource.BYOK_IGDB,
                        message = MISSING_BYOK_MESSAGE
                    )
                )
            )
        }
        val clientId = settings.byokTwitchClientId.trim()
        val clientSecret = settings.byokTwitchClientSecret.trim()
        val cached = cachedDirectIgdb
        if (cached != null && cached.first == clientId && cached.second == clientSecret) {
            return cached.third
        }
        val created = directIgdbClientFactory(clientId, clientSecret, tokenCache)
        cachedDirectIgdb = Triple(clientId, clientSecret, created)
        return created
    }

    private fun requireCustomProxyClient(settings: AppSettings): ProxyIgdbClient {
        val rawUrl = settings.customProxyUrl.trim()
        val normalizedUrl = ProxyIgdbClient.normalizeProxyBaseUrl(rawUrl)
        if (normalizedUrl == null) {
            val message = if (rawUrl.isEmpty()) {
                MISSING_CUSTOM_PROXY_MESSAGE
            } else {
                INVALID_CUSTOM_PROXY_MESSAGE
            }
            throw MetadataOrchestratorException(
                listOf(
                    MetadataAttemptFailure(
                        source = MetadataSource.CUSTOM_PROXY,
                        message = message
                    )
                )
            )
        }
        val cached = cachedCustomProxy
        if (cached != null && cached.first == normalizedUrl) {
            return cached.second
        }
        val created = customProxyClientFactory(normalizedUrl)
        cachedCustomProxy = normalizedUrl to created
        return created
    }

    private fun primarySource(mode: MetadataProviderMode): MetadataSource =
        when (mode) {
            MetadataProviderMode.DEFAULT_PROXY -> MetadataSource.DEFAULT_PROXY
            MetadataProviderMode.CUSTOM_PROXY -> MetadataSource.CUSTOM_PROXY
            MetadataProviderMode.BYOK_IGDB -> MetadataSource.BYOK_IGDB
        }

    private suspend fun <T> execute(
        source: MetadataSource,
        block: suspend () -> T
    ): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val message = e.message?.trim()?.takeIf { it.isNotEmpty() }
            ?: e.javaClass.simpleName
        throw MetadataOrchestratorException(
            listOf(MetadataAttemptFailure(source = source, message = message, cause = e))
        )
    }

    companion object {
        const val DEFAULT_SEARCH_LIMIT = ProxyIgdbClient.DEFAULT_LIMIT
        const val DEFAULT_SEARCH_OFFSET = ProxyIgdbClient.DEFAULT_OFFSET
        const val DEFAULT_HOME_LIMIT = ProxyIgdbClient.DEFAULT_HOME_LIMIT
        private const val MISSING_BYOK_MESSAGE =
            "Twitch Client ID and Client Secret are required for Direct IGDB (BYOK)"
        private const val MISSING_CUSTOM_PROXY_MESSAGE =
            "Worker URL is required for Custom Proxy"
        private const val INVALID_CUSTOM_PROXY_MESSAGE =
            "Worker URL must be a valid HTTPS URL (or HTTP on localhost)"
    }
}
