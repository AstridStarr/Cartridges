// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.remote

import io.github.astridstarr.cartridges.BuildConfig
import io.github.astridstarr.cartridges.domain.model.BrowseSort
import io.github.astridstarr.cartridges.domain.model.HomeDiscoveryFeed
import io.github.astridstarr.cartridges.domain.model.HomeSection
import io.github.astridstarr.cartridges.domain.model.SearchFilters
import io.github.astridstarr.cartridges.domain.model.SearchSort
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

class ProxyIgdbException(
    val statusCode: Int?,
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

/**
 * HTTP client for the Tier 1 zero-config Cloudflare Worker IGDB proxy.
 *
 * Endpoints:
 * - `GET /search?q=<query>&limit=20&offset=0`
 * - `GET /game/<id>`
 */
class ProxyIgdbClient(
    private val baseUrl: String = BuildConfig.DEFAULT_PROXY_URL,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val json: Json = defaultJson
) {
    suspend fun search(
        query: String,
        limit: Int = DEFAULT_LIMIT,
        offset: Int = DEFAULT_OFFSET,
        sort: SearchSort = SearchSort.RELEVANT,
        includeNsfw: Boolean = false,
        filters: SearchFilters = SearchFilters()
    ): ProxyIgdbSearchResponse {
        require(limit >= 1) { "limit must be at least 1" }
        require(offset >= 0) { "offset must not be negative" }

        val normalizedQuery = query.trim()
            .replace(WHITESPACE_REGEX, " ")
            .take(MAX_QUERY_LENGTH)
        val normalizedFilters = filters.normalized()
        val url = endpointUrl("search").newBuilder().apply {
            if (normalizedQuery.isNotEmpty()) {
                addQueryParameter("q", normalizedQuery)
            }
            addQueryParameter("limit", limit.toString())
            addQueryParameter("offset", offset.toString())
            addQueryParameter("sort", sort.apiValue)
            addQueryParameter("nsfw", if (includeNsfw) "1" else "0")
            addFilterQueryParameters(normalizedFilters)
        }.build()

        val payload = executeGet(url) ?: return ProxyIgdbSearchResponse()
        return parseJson(payload) { parseSearchResponse(it) }
    }

    /**
     * Fetches a paginated browse page from `GET /browse`, optionally scoped to
     * a Home section and/or search filters.
     */
    suspend fun browse(
        section: HomeSection? = null,
        filters: SearchFilters = SearchFilters(),
        limit: Int = DEFAULT_LIMIT,
        offset: Int = DEFAULT_OFFSET,
        sort: BrowseSort = BrowseSort.POPULAR,
        includeNsfw: Boolean = false
    ): ProxyIgdbSearchResponse {
        require(limit >= 1) { "limit must be at least 1" }
        require(offset >= 0) { "offset must not be negative" }

        val normalizedFilters = filters.normalized()
        val url = endpointUrl("browse").newBuilder().apply {
            section?.let { addQueryParameter("section", it.apiValue) }
            addQueryParameter("limit", limit.toString())
            addQueryParameter("offset", offset.toString())
            addQueryParameter("sort", sort.apiValue)
            addQueryParameter("nsfw", if (includeNsfw) "1" else "0")
            addFilterQueryParameters(normalizedFilters)
        }.build()

        val payload = executeGet(url) ?: return ProxyIgdbSearchResponse()
        return parseJson(payload) { parseSearchResponse(it) }
    }

    private fun HttpUrl.Builder.addFilterQueryParameters(filters: SearchFilters) {
        if (filters.platformIds.isNotEmpty()) {
            addQueryParameter(
                "platforms",
                filters.platformIds.sorted().joinToString(",")
            )
        }
        if (filters.genreIds.isNotEmpty()) {
            addQueryParameter(
                "genres",
                filters.genreIds.sorted().joinToString(",")
            )
        }
        filters.platformName?.let { addQueryParameter("platform", it) }
        filters.genreName?.let { addQueryParameter("genre", it) }
        filters.companyName?.let { addQueryParameter("company", it) }
        filters.yearFrom?.let { addQueryParameter("year_from", it.toString()) }
        filters.yearTo?.let { addQueryParameter("year_to", it.toString()) }
        filters.minRating?.let { addQueryParameter("min_rating", it.toString()) }
    }

    /**
     * Fetches full game details. Returns null when the proxy reports 404.
     */
    suspend fun getGame(id: Long, includeNsfw: Boolean = false): ProxyIgdbGameDto? {
        require(id > 0L) { "IGDB game id must be positive" }

        val url = endpointUrl("game", id.toString()).newBuilder()
            .addQueryParameter("nsfw", if (includeNsfw) "1" else "0")
            .build()
        val payload = executeGet(url, allowNotFound = true) ?: return null
        return parseJson(payload) { parseGameDetail(it) }
    }

    /**
     * Fetches the Home discovery feed from `GET /home?limit=<limit>&nsfw=<0|1>`.
     */
    suspend fun getHome(
        limit: Int = DEFAULT_HOME_LIMIT,
        includeNsfw: Boolean = false
    ): ProxyIgdbHomeResponse {
        require(limit >= 1) { "limit must be at least 1" }

        val url = endpointUrl("home").newBuilder()
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("nsfw", if (includeNsfw) "1" else "0")
            .build()
        val payload = executeGet(url) ?: return ProxyIgdbHomeResponse()
        return parseJson(payload) { parseHomeResponse(it) }
    }

    /**
     * Fetches and maps the Home discovery feed.
     */
    suspend fun fetchHomeDiscovery(
        limit: Int = DEFAULT_HOME_LIMIT,
        includeNsfw: Boolean = false
    ): HomeDiscoveryFeed =
        getHome(limit, includeNsfw).toFeed()

    /**
     * Sends `GET <baseUrl>/health` to verify that a proxy endpoint is reachable
     * and responding successfully. Throws [ProxyIgdbException] on invalid URLs,
     * non-2xx responses, or network failures.
     */
    suspend fun checkHealth() {
        val normalizedBase = normalizeProxyBaseUrl(baseUrl)
            ?: throw ProxyIgdbException(null, "Invalid proxy base URL: $baseUrl")
        val healthUrl = normalizedBase.toHttpUrlOrNull()
            ?.newBuilder()
            ?.addPathSegment("health")
            ?.build()
            ?: throw ProxyIgdbException(null, "Invalid proxy base URL: $baseUrl")
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(healthUrl)
                .header("Accept", "application/json")
                .get()
                .build()
            try {
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw ProxyIgdbException(
                            response.code,
                            "IGDB proxy health check failed with HTTP ${response.code}"
                        )
                    }
                }
            } catch (e: ProxyIgdbException) {
                throw e
            } catch (e: IOException) {
                throw ProxyIgdbException(
                    statusCode = null,
                    message = "IGDB proxy health check failed: ${e.message ?: e.javaClass.simpleName}",
                    cause = e
                )
            }
        }
    }

    private fun endpointUrl(vararg segments: String): HttpUrl {
        val parsedBase = baseUrl.trim().trimEnd('/').toHttpUrlOrNull()
            ?: throw ProxyIgdbException(null, "Invalid proxy base URL: $baseUrl")
        return parsedBase.newBuilder().apply {
            segments.forEach { addPathSegment(it) }
        }.build()
    }

    private suspend fun executeGet(
        url: HttpUrl,
        allowNotFound: Boolean = false
    ): HttpPayload? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                if (allowNotFound && response.code == HTTP_NOT_FOUND) {
                    return@withContext null
                }
                if (!response.isSuccessful) {
                    throw ProxyIgdbException(
                        response.code,
                        "IGDB proxy request failed with HTTP ${response.code}"
                    )
                }
                val body = response.body?.readBoundedUtf8(MAX_RESPONSE_BYTES).orEmpty()
                if (body.isBlank()) {
                    throw ProxyIgdbException(
                        response.code,
                        "IGDB proxy returned an empty response body"
                    )
                }
                HttpPayload(response.code, body)
            }
        } catch (e: ProxyIgdbException) {
            throw e
        } catch (e: IOException) {
            throw ProxyIgdbException(
                statusCode = null,
                message = "IGDB proxy request failed: ${e.message ?: e.javaClass.simpleName}",
                cause = e
            )
        }
    }

    private fun <T> parseJson(payload: HttpPayload, parser: (JsonElement) -> T): T {
        val element = try {
            json.parseToJsonElement(payload.body)
        } catch (e: SerializationException) {
            throw ProxyIgdbException(payload.statusCode, "Malformed IGDB proxy JSON", e)
        } catch (e: IllegalArgumentException) {
            throw ProxyIgdbException(payload.statusCode, "Malformed IGDB proxy JSON", e)
        }

        if (element !is JsonObject && element !is JsonArray) {
            throw ProxyIgdbException(payload.statusCode, "Malformed IGDB proxy JSON")
        }

        return try {
            parser(element)
        } catch (e: ProxyIgdbException) {
            throw e
        } catch (e: Exception) {
            throw ProxyIgdbException(payload.statusCode, "Malformed IGDB proxy JSON", e)
        }
    }

    internal fun parseSearchResponse(element: JsonElement): ProxyIgdbSearchResponse {
        return when (element) {
            is JsonArray -> ProxyIgdbSearchResponse(
                results = element.mapNotNull(::decodeGameOrNull).filter { it.isMainGame() }
            )
            is JsonObject -> {
                val listElement = SEARCH_LIST_KEYS
                    .asSequence()
                    .mapNotNull { element[it] }
                    .firstOrNull { it is JsonArray }
                if (listElement is JsonArray) {
                    ProxyIgdbSearchResponse(
                        results = listElement.mapNotNull(::decodeGameOrNull)
                            .filter { it.isMainGame() },
                        total = (element["total"] ?: element["count"])?.intValue(),
                        limit = element["limit"]?.intValue(),
                        offset = element["offset"]?.intValue(),
                        hasMore = (element["has_more"] ?: element["hasMore"])?.stringOrNull()
                            ?.equals("true", ignoreCase = true),
                        nextOffset = (element["next_offset"] ?: element["nextOffset"])?.intValue()
                    )
                } else {
                    ProxyIgdbSearchResponse()
                }
            }
            else -> ProxyIgdbSearchResponse()
        }
    }

    internal fun parseHomeResponse(element: JsonElement): ProxyIgdbHomeResponse {
        val obj = element as? JsonObject ?: return ProxyIgdbHomeResponse()
        fun listFor(vararg keys: String): List<ProxyIgdbGameDto> {
            val array = keys.asSequence()
                .mapNotNull { obj[it] as? JsonArray }
                .firstOrNull()
                ?: return emptyList()
            return array.mapNotNull(::decodeGameOrNull).filter { it.isMainGame() }
        }
        return ProxyIgdbHomeResponse(
            trending = listFor("trending"),
            topRated = listFor("top_rated", "topRated"),
            mostAnticipated = listFor("most_anticipated", "mostAnticipated"),
            generatedAt = (obj["generated_at"] ?: obj["generatedAt"])?.longValue()
        )
    }

    internal fun parseGameDetail(element: JsonElement): ProxyIgdbGameDto {
        val objectElement = when (element) {
            is JsonObject -> {
                val wrapped = element["game"] as? JsonObject
                    ?: element["data"] as? JsonObject
                wrapped ?: element
            }
            is JsonArray -> element.firstOrNull() as? JsonObject
            else -> null
        } ?: throw ProxyIgdbException(null, "Malformed IGDB game response")

        if (objectElement["data"] is JsonArray) {
            val first = (objectElement["data"] as JsonArray).firstOrNull() as? JsonObject
                ?: throw ProxyIgdbException(null, "Malformed IGDB game response")
            return try {
                json.decodeFromJsonElement(ProxyIgdbGameDto.serializer(), first)
            } catch (e: SerializationException) {
                throw ProxyIgdbException(null, "Malformed IGDB game response", e)
            } catch (e: IllegalArgumentException) {
                throw ProxyIgdbException(null, "Malformed IGDB game response", e)
            }
        }

        return try {
            json.decodeFromJsonElement(ProxyIgdbGameDto.serializer(), objectElement)
        } catch (e: SerializationException) {
            throw ProxyIgdbException(null, "Malformed IGDB game response", e)
        } catch (e: IllegalArgumentException) {
            throw ProxyIgdbException(null, "Malformed IGDB game response", e)
        }
    }

    private fun decodeGameOrNull(element: JsonElement): ProxyIgdbGameDto? {
        if (element !is JsonObject) return null
        return runCatching {
            json.decodeFromJsonElement(ProxyIgdbGameDto.serializer(), element)
        }.getOrNull()
    }

    private fun ProxyIgdbGameDto.isMainGame(): Boolean =
        gameType == null || gameType in MAIN_GAME_TYPES

    private data class HttpPayload(val statusCode: Int, val body: String)

    companion object {
        const val DEFAULT_LIMIT = 20
        const val DEFAULT_OFFSET = 0
        const val DEFAULT_HOME_LIMIT = 15
        const val MAX_QUERY_LENGTH = 120
        private const val MAX_RESPONSE_BYTES = 4L * 1024L * 1024L
        private const val HTTP_NOT_FOUND = 404
        private val WHITESPACE_REGEX = Regex("\\s+")

        private val SEARCH_LIST_KEYS = listOf("results", "games", "data", "items")
        private val MAIN_GAME_TYPES = setOf(0, 8, 9, 10)
        private val LOCAL_HTTP_DEV_HOSTS = setOf("localhost", "127.0.0.1", "10.0.2.2")

        val defaultJson: Json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            isLenient = true
            explicitNulls = false
        }

        fun normalizeProxyBaseUrl(raw: String): String? {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return null
            val parsed = trimmed.toHttpUrlOrNull() ?: return null
            if (parsed.query != null || parsed.fragment != null) return null
            if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
            val isAllowedScheme = parsed.scheme == "https" ||
                (parsed.scheme == "http" && parsed.host.lowercase() in LOCAL_HTTP_DEV_HOSTS)
            if (!isAllowedScheme) return null
            return parsed.toString().trimEnd('/')
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
