// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.remote

import io.github.astridstarr.cartridges.domain.model.BrowseSort
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.HomeDiscoveryFeed
import io.github.astridstarr.cartridges.domain.model.HomeSection
import io.github.astridstarr.cartridges.domain.model.SearchFilters
import io.github.astridstarr.cartridges.domain.model.SearchSort
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.round
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class DirectIgdbException(
    val statusCode: Int?,
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

/**
 * BYOK client that exchanges Twitch client credentials for an OAuth2 app
 * access token and queries the IGDB v4 API directly.
 *
 * Twitch OAuth2:
 * - `POST https://id.twitch.tv/oauth2/token`
 *
 * IGDB v4 (Apicalypse POST body):
 * - `POST https://api.igdb.com/v4/games`
 * - `POST https://api.igdb.com/v4/multiquery` (Home discovery, detail with
 *   time-to-beat and related games)
 *
 * The bearer token is cached through [TwitchTokenCache] until shortly before
 * expiry, and refreshed automatically if IGDB responds with HTTP 401.
 */
class DirectIgdbClient(
    private val clientId: String,
    private val clientSecret: String,
    private val tokenCache: TwitchTokenCache = InMemoryTwitchTokenCache(),
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val json: Json = defaultJson,
    private val nowEpochSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
    private val twitchAuthBaseUrl: String = DEFAULT_TWITCH_AUTH_BASE_URL,
    private val igdbBaseUrl: String = DEFAULT_IGDB_BASE_URL
) {
    val isConfigured: Boolean
        get() = clientId.isNotBlank() && clientSecret.isNotBlank()

    private val tokenMutex = Mutex()
    private val trendingPoolMutex = Mutex()
    private val trendingPoolCache = LinkedHashMap<String, TrendingPoolEntry>()

    private data class TrendingPoolEntry(
        val games: List<DirectIgdbGameDto>,
        val cachedAt: Long
    )

    suspend fun search(
        query: String,
        limit: Int = DEFAULT_LIMIT,
        offset: Int = DEFAULT_OFFSET,
        sort: SearchSort = SearchSort.RELEVANT,
        includeNsfw: Boolean = false,
        filters: SearchFilters = SearchFilters()
    ): DirectIgdbSearchResponse {
        require(limit >= 1) { "limit must be at least 1" }
        require(offset >= 0) { "offset must not be negative" }
        val trimmed = query.trim()
        val escaped = escapeApicalypse(trimmed)
        val normalizedFilters = filters.normalized()
        if (escaped.isEmpty() && normalizedFilters.isEmpty) {
            return DirectIgdbSearchResponse(limit = limit, offset = offset)
        }
        if (escaped.isEmpty()) {
            return searchWithFiltersOnly(limit, offset, sort, includeNsfw, normalizedFilters)
        }

        val fetchLimit = SEARCH_POOL_LIMIT
        val whereClauses = buildList {
            add(MAIN_GAME_WHERE)
            addAll(buildFilterClauses(normalizedFilters))
            if (!includeNsfw) add(NSFW_APICALYPSE_CLAUSE)
        }
        val body = buildString {
            append(SEARCH_FIELDS).appendLine()
            append("search \"").append(escaped).appendLine("\";")
            append("where ").append(whereClauses.joinToString(" & ")).appendLine(";")
            append("limit ").append(fetchLimit).appendLine(";")
        }
        val payload = requireNotNull(requestGames(body))
        val parsed = parseJsonPayload(payload, "IGDB") { element ->
            parseDirectSearchResponse(element, limit, offset)
        }
        val filtered = parsed.results.filter {
            isMainGame(it) && !isMobileOnlyGame(it) && (includeNsfw || !it.isNsfw)
        }
        val ranked = rankDirectSearchResults(filtered, trimmed, sort)
        val sliced = ranked.drop(offset).take(limit)
        return DirectIgdbSearchResponse(
            results = sliced,
            total = ranked.size,
            limit = limit,
            offset = offset,
            hasMore = offset + sliced.size < ranked.size,
            nextOffset = offset + sliced.size
        )
    }

    private suspend fun searchWithFiltersOnly(
        limit: Int,
        offset: Int,
        sort: SearchSort,
        includeNsfw: Boolean,
        filters: SearchFilters
    ): DirectIgdbSearchResponse {
        val whereClauses = buildList {
            add(MAIN_GAME_WHERE)
            add("cover != null")
            if (sort == SearchSort.NEWEST) add("first_release_date != null")
            addAll(buildFilterClauses(filters))
            if (!includeNsfw) add(NSFW_APICALYPSE_CLAUSE)
        }
        val orderClause = if (sort == SearchSort.NEWEST) {
            "first_release_date desc"
        } else {
            "total_rating_count desc"
        }
        val body = buildString {
            append(SEARCH_FIELDS).appendLine()
            append("where ").append(whereClauses.joinToString(" & ")).appendLine(";")
            append("sort ").append(orderClause).appendLine(";")
            append("limit ").append(limit + 1).appendLine(";")
            append("offset ").append(offset).appendLine(";")
        }
        val payload = requireNotNull(requestGames(body))
        val parsed = parseJsonPayload(payload, "IGDB") { element ->
            parseDirectSearchResponse(element, limit + 1, offset)
        }
        val raw = parsed.results
        val hasMore = raw.size > limit
        val results = raw.take(limit).filter {
            isMainGame(it) && !isMobileOnlyGame(it) && (includeNsfw || !it.isNsfw)
        }
        return DirectIgdbSearchResponse(
            results = results,
            total = parsed.total,
            limit = limit,
            offset = offset,
            hasMore = hasMore,
            nextOffset = offset + limit
        )
    }

    /**
     * Fetches full IGDB details including time-to-beat, related games, similar
     * games, and the extracted Steam app id. Returns null when IGDB returns no
     * game record or HTTP 404.
     */
    suspend fun getGame(id: Long, includeNsfw: Boolean = false): DirectIgdbGameDto? {
        require(id > 0L) { "IGDB game id must be positive" }

        val body = buildString {
            append("query games \"game\" {\n")
            append("  ").append(DETAIL_FIELDS).appendLine()
            append("  where id = ").append(id).appendLine(";")
            append("  limit 1;\n")
            append("};\n")
            append("query game_time_to_beats \"ttb\" {\n")
            appendLine("  fields game_id, hastily, normally, completely, count;")
            append("  where game_id = ").append(id).appendLine(";")
            append("  limit 1;\n")
            append("};\n")
            append("query games \"child_dlcs\" {\n")
            appendLine("  fields id, name, cover.image_id, first_release_date, game_type, themes;")
            append("  where parent_game = ").append(id).appendLine(" & game_type = (1,2,4,14);")
            appendLine("  sort first_release_date asc;")
            appendLine("  limit 20;")
            append("};")
        }
        val payload = requestIgdb("multiquery", body, allowNotFound = true) ?: return null
        return parseJsonPayload(payload, "IGDB") { element ->
            parseDirectGameDetail(element, includeNsfw = includeNsfw)
        }
    }

    /**
     * Fetches the Home discovery feed (Trending, Top Rated, Most Anticipated)
     * from IGDB using a multiquery, mirroring the default proxy.
     */
    suspend fun fetchHomeDiscovery(
        limit: Int = DEFAULT_HOME_LIMIT,
        includeNsfw: Boolean = false
    ): HomeDiscoveryFeed {
        require(limit >= 1) { "limit must be at least 1" }
        val safeLimit = limit.coerceIn(MIN_HOME_LIMIT, MAX_HOME_LIMIT)
        val fetchLimit = minOf(60, safeLimit * 3)
        val popularFetchLimit = minOf(100, safeLimit * 4)
        val nowSec = nowEpochSeconds()
        val anticipatedHorizonSec = nowSec + ANTICIPATED_HORIZON_DAYS * 86_400L
        val nsfwClause = if (includeNsfw) "" else " & $NSFW_APICALYPSE_CLAUSE"

        val body = buildString {
            appendLine("query popularity_primitives \"popular_ids\" {")
            appendLine("  fields game_id, value;")
            appendLine("  where popularity_type = 1;")
            appendLine("  sort value desc;")
            append("  limit ").append(popularFetchLimit).appendLine(";")
            appendLine("};")
            appendLine("query games \"top_rated\" {")
            append("  fields ").append(HOME_CARD_FIELDS).appendLine(";")
            append("  where cover != null & total_rating != null & total_rating_count >= 100 & ")
                .append(MAIN_GAME_WHERE).append(nsfwClause).appendLine(";")
            appendLine("  sort total_rating desc;")
            append("  limit ").append(fetchLimit).appendLine(";")
            appendLine("};")
            appendLine("query games \"most_anticipated\" {")
            append("  fields ").append(HOME_CARD_FIELDS).appendLine(";")
            append("  where cover != null & first_release_date > ").append(nowSec)
                .append(" & first_release_date <= ").append(anticipatedHorizonSec)
                .append(" & hypes != null & ").append(MAIN_GAME_WHERE)
                .append(nsfwClause).appendLine(";")
            appendLine("  sort hypes desc;")
            append("  limit ").append(fetchLimit).appendLine(";")
            appendLine("};")
        }

        val payload = requireNotNull(requestIgdb("multiquery", body))
        val blocks = parseJsonPayload(payload, "IGDB") { element ->
            parseMultiqueryBlocks(element)
        }

        val allow: (DirectIgdbGameDto) -> Boolean = {
            isMainGame(it) && !isMobileOnlyGame(it) && (includeNsfw || !it.isNsfw)
        }

        val popularIds = (blocks["popular_ids"] as? JsonArray)
            .orEmpty()
            .mapNotNull { item ->
                (item as? JsonObject)?.get("game_id")?.longValue()?.takeIf { it > 0L }
            }
            .distinct()
            .take(popularFetchLimit)

        var trending: List<DirectIgdbGameDto> = emptyList()
        if (popularIds.isNotEmpty()) {
            val trendingBody = buildString {
                append("fields ").append(HOME_CARD_FIELDS).appendLine(";")
                append("where id = (").append(popularIds.joinToString(","))
                    .append(") & cover != null & ").append(MAIN_GAME_WHERE)
                    .append(nsfwClause).appendLine(";")
                append("limit ").append(popularIds.size).append(";")
            }
            val trendingPayload = requestIgdb("games", trendingBody)
            if (trendingPayload != null) {
                val raw = parseJsonPayload(trendingPayload, "IGDB") { element ->
                    parseDirectSearchResponse(element, popularIds.size, 0).results
                }
                val byId = raw.associateBy { it.id }
                trending = popularIds.mapNotNull { byId[it] }.filter(allow).take(safeLimit)
            }
        }

        val topRatedGames = parseHomeList(blocks["top_rated"]).filter(allow).take(safeLimit)
        if (trending.isEmpty()) {
            trending = topRatedGames.take(safeLimit)
        }

        return HomeDiscoveryFeed(
            trending = trending.mapNotNull { it.toHomeGameRef() },
            topRated = topRatedGames.mapNotNull { it.toHomeGameRef() },
            mostAnticipated = parseHomeList(blocks["most_anticipated"])
                .filter(allow)
                .take(safeLimit)
                .mapNotNull { it.toHomeGameRef() },
            generatedAtEpochSec = nowSec
        )
    }

    suspend fun searchGames(
        query: String,
        limit: Int = DEFAULT_LIMIT,
        offset: Int = DEFAULT_OFFSET,
        sort: SearchSort = SearchSort.RELEVANT,
        includeNsfw: Boolean = false,
        filters: SearchFilters = SearchFilters()
    ): List<Game> =
        search(query, limit, offset, sort, includeNsfw, filters).results.map { it.toGame() }

    /**
     * Fetches a paginated browse page for a Home section or filtered/tag
     * browse query, enforcing main-game-only results.
     */
    suspend fun browse(
        section: HomeSection? = null,
        filters: SearchFilters = SearchFilters(),
        limit: Int = DEFAULT_LIMIT,
        offset: Int = DEFAULT_OFFSET,
        sort: BrowseSort = BrowseSort.POPULAR,
        includeNsfw: Boolean = false
    ): DirectIgdbSearchResponse {
        require(limit >= 1) { "limit must be at least 1" }
        require(offset >= 0) { "offset must not be negative" }

        val normalizedFilters = filters.normalized()
        return if (section == HomeSection.TRENDING) {
            browseTrending(limit, offset, includeNsfw, normalizedFilters)
        } else {
            browseGames(section, normalizedFilters, limit, offset, sort, includeNsfw)
        }
    }

    private suspend fun browseTrending(
        limit: Int,
        offset: Int,
        includeNsfw: Boolean,
        filters: SearchFilters
    ): DirectIgdbSearchResponse {
        val cacheKey = "nsfw=$includeNsfw|filters=${filters.cacheKey()}"
        val now = nowEpochSeconds()
        val ordered = trendingPoolMutex.withLock {
            val cached = trendingPoolCache[cacheKey]
            val age = cached?.let { now - it.cachedAt }
            if (cached != null && age != null && age in 0L until TRENDING_POOL_TTL_SECONDS) {
                cached.games
            } else {
                if (cached != null) trendingPoolCache.remove(cacheKey)
                val fetched = fetchTrendingPool(includeNsfw, filters)
                if (trendingPoolCache.size >= MAX_TRENDING_POOL_CACHE_ENTRIES) {
                    trendingPoolCache.minByOrNull { it.value.cachedAt }?.key
                        ?.let(trendingPoolCache::remove)
                }
                trendingPoolCache[cacheKey] = TrendingPoolEntry(fetched, now)
                fetched
            }
        }
        val sliced = ordered.drop(offset).take(limit)
        return DirectIgdbSearchResponse(
            results = sliced,
            total = ordered.size,
            limit = limit,
            offset = offset,
            hasMore = offset + sliced.size < ordered.size,
            nextOffset = offset + sliced.size
        )
    }

    private suspend fun fetchTrendingPool(
        includeNsfw: Boolean,
        filters: SearchFilters
    ): List<DirectIgdbGameDto> {
        val popularBody = buildString {
            appendLine("query popularity_primitives \"popular_ids\" {")
            appendLine("  fields game_id, value;")
            appendLine("  where popularity_type = 1;")
            appendLine("  sort value desc;")
            append("  limit ").append(TRENDING_POOL_LIMIT).appendLine(";")
            appendLine("};")
        }
        val payload = requireNotNull(requestIgdb("multiquery", popularBody))
        val blocks = parseJsonPayload(payload, "IGDB") { element ->
            parseMultiqueryBlocks(element)
        }
        val popularIds = (blocks["popular_ids"] as? JsonArray)
            .orEmpty()
            .mapNotNull { item ->
                (item as? JsonObject)?.get("game_id")?.longValue()?.takeIf { it > 0L }
            }
            .distinct()
            .take(TRENDING_POOL_LIMIT)
        if (popularIds.isEmpty()) return emptyList()

        val whereClauses = buildList {
            add("id = (${popularIds.joinToString(",")})")
            add("cover != null")
            add(MAIN_GAME_WHERE)
            addAll(buildFilterClauses(filters))
            if (!includeNsfw) add(NSFW_APICALYPSE_CLAUSE)
        }
        val hydrateBody = buildString {
            append(SEARCH_FIELDS).appendLine()
            append("where ").append(whereClauses.joinToString(" & ")).appendLine(";")
            append("limit ").append(popularIds.size).append(";")
        }
        val hydratePayload = requestIgdb("games", hydrateBody) ?: return emptyList()
        val raw = parseJsonPayload(hydratePayload, "IGDB") { element ->
            parseDirectSearchResponse(element, popularIds.size, 0).results
        }
        val byId = raw.associateBy { it.id }
        return popularIds
            .mapNotNull { byId[it] }
            .filter {
                isMainGame(it) && !isMobileOnlyGame(it) && (includeNsfw || !it.isNsfw)
            }
    }

    private suspend fun browseGames(
        section: HomeSection?,
        filters: SearchFilters,
        limit: Int,
        offset: Int,
        sort: BrowseSort,
        includeNsfw: Boolean
    ): DirectIgdbSearchResponse {
        val whereClauses = buildList {
            add(MAIN_GAME_WHERE)
            when (section) {
                HomeSection.TOP_RATED -> {
                    add("cover != null")
                    add("total_rating != null")
                    add("total_rating_count >= 100")
                }
                HomeSection.MOST_ANTICIPATED -> {
                    val nowSec = nowEpochSeconds()
                    val horizon = nowSec + ANTICIPATED_HORIZON_DAYS * 86_400L
                    add("cover != null")
                    add("first_release_date > $nowSec")
                    add("first_release_date <= $horizon")
                    add("hypes != null")
                }
                HomeSection.TRENDING -> Unit
                null -> {
                    add("cover != null")
                    when (sort) {
                        BrowseSort.POPULAR -> Unit
                        BrowseSort.RATING -> {
                            add("total_rating != null")
                            add("total_rating_count >= 10")
                        }
                        BrowseSort.NEWEST -> add("first_release_date != null")
                    }
                }
            }
            addAll(buildFilterClauses(filters))
            if (!includeNsfw) add(NSFW_APICALYPSE_CLAUSE)
        }
        val orderClause = when (section) {
            HomeSection.TOP_RATED -> "total_rating desc"
            HomeSection.MOST_ANTICIPATED -> "hypes desc"
            HomeSection.TRENDING -> "total_rating_count desc"
            null -> when (sort) {
                BrowseSort.POPULAR -> "total_rating_count desc"
                BrowseSort.RATING -> "total_rating desc"
                BrowseSort.NEWEST -> "first_release_date desc"
            }
        }
        val body = buildString {
            append(SEARCH_FIELDS).appendLine()
            append("where ").append(whereClauses.joinToString(" & ")).appendLine(";")
            append("sort ").append(orderClause).appendLine(";")
            append("limit ").append(limit + 1).appendLine(";")
            append("offset ").append(offset).appendLine(";")
        }
        val payload = requireNotNull(requestGames(body))
        val parsed = parseJsonPayload(payload, "IGDB") { element ->
            parseDirectSearchResponse(element, limit + 1, offset)
        }
        val raw = parsed.results
        val hasMore = raw.size > limit
        val results = raw.take(limit).filter {
            isMainGame(it) && !isMobileOnlyGame(it) && (includeNsfw || !it.isNsfw)
        }
        return DirectIgdbSearchResponse(
            results = results,
            total = parsed.total,
            limit = limit,
            offset = offset,
            hasMore = hasMore,
            nextOffset = offset + limit
        )
    }

    private fun buildFilterClauses(filters: SearchFilters): List<String> {
        val normalized = filters.normalized()
        val clauses = mutableListOf<String>()
        if (normalized.platformIds.isNotEmpty()) {
            clauses += "platforms = (${normalized.platformIds.sorted().joinToString(",")})"
        }
        if (normalized.genreIds.isNotEmpty()) {
            clauses += "genres = (${normalized.genreIds.sorted().joinToString(",")})"
        }
        normalized.platformName?.let {
            clauses += "platforms.name ~ \"${escapeApicalypse(it)}\""
        }
        normalized.genreName?.let {
            clauses += "genres.name ~ \"${escapeApicalypse(it)}\""
        }
        normalized.companyName?.let {
            clauses += "involved_companies.company.name ~ \"${escapeApicalypse(it)}\""
        }
        normalized.yearFrom?.let { year ->
            val epoch = LocalDate.of(year, 1, 1)
                .atStartOfDay(ZoneOffset.UTC)
                .toEpochSecond()
            clauses += "first_release_date >= $epoch"
        }
        normalized.yearTo?.let { year ->
            val epoch = LocalDate.of(year, 12, 31)
                .atTime(23, 59, 59)
                .toEpochSecond(ZoneOffset.UTC)
            clauses += "first_release_date <= $epoch"
        }
        normalized.minRating?.let { clauses += "total_rating >= $it" }
        return clauses
    }

    suspend fun getAccessToken(forceRefresh: Boolean = false): String =
        resolveAccessToken(forceRefresh)

    private fun parseMultiqueryBlocks(element: JsonElement): Map<String, JsonElement> {
        if (element !is JsonArray) {
            throw DirectIgdbException(null, "Malformed IGDB multiquery response")
        }
        val blocks = LinkedHashMap<String, JsonElement>()
        element.forEach { item ->
            val obj = item as? JsonObject ?: return@forEach
            val name = obj.stringValue("name") ?: return@forEach
            val result = obj["result"] ?: return@forEach
            blocks[name] = result
        }
        return blocks
    }

    private fun parseHomeList(element: JsonElement?): List<DirectIgdbGameDto> {
        val array = element as? JsonArray ?: return emptyList()
        return array.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            parseDirectIgdbGame(obj)
        }
    }

    private suspend fun resolveAccessToken(
        forceRefresh: Boolean,
        failedToken: String? = null
    ): String {
        ensureCredentials()
        if (!forceRefresh) {
            tokenCache.getToken()
                ?.takeIf { it.isValid(nowEpochSeconds()) }
                ?.let { return it.accessToken }
        }

        return tokenMutex.withLock {
            val cached = tokenCache.getToken()
            if (!forceRefresh) {
                cached
                    ?.takeIf { it.isValid(nowEpochSeconds()) }
                    ?.let { return@withLock it.accessToken }
            } else if (failedToken != null) {
                if (cached != null &&
                    cached.isValid(nowEpochSeconds()) &&
                    cached.accessToken != failedToken
                ) {
                    return@withLock cached.accessToken
                }
                if (cached?.accessToken == failedToken) {
                    tokenCache.clearToken()
                }
            }
            val payload = executeTokenRequest()
            val token = parseTokenResponse(payload)
            tokenCache.saveToken(token)
            token.accessToken
        }
    }

    private fun ensureCredentials() {
        if (!isConfigured) {
            throw DirectIgdbException(
                null,
                "Twitch Client ID and Client Secret are required for Direct IGDB"
            )
        }
    }

    private suspend fun executeTokenRequest(): HttpPayload {
        val url = endpointUrl(twitchAuthBaseUrl, "oauth2", "token")
        val form = FormBody.Builder()
            .add("client_id", clientId.trim())
            .add("client_secret", clientSecret.trim())
            .add("grant_type", "client_credentials")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .post(form)
            .build()

        return withContext(Dispatchers.IO) {
            try {
                httpClient.newCall(request).execute().use { response ->
                    val body = response.body?.readBoundedUtf8(MAX_TOKEN_RESPONSE_BYTES).orEmpty()
                    if (!response.isSuccessful) {
                        val detail = extractErrorDetail(body)
                        val message = buildString {
                            append("Twitch OAuth request failed with HTTP ${response.code}")
                            if (!detail.isNullOrBlank()) append(": $detail")
                        }
                        throw DirectIgdbException(response.code, message)
                    }
                    if (body.isBlank()) {
                        throw DirectIgdbException(
                            response.code,
                            "Twitch OAuth returned an empty response body"
                        )
                    }
                    HttpPayload(response.code, body)
                }
            } catch (e: DirectIgdbException) {
                throw e
            } catch (e: IOException) {
                throw DirectIgdbException(
                    statusCode = null,
                    message = "Twitch OAuth request failed: ${e.message ?: e.javaClass.simpleName}",
                    cause = e
                )
            }
        }
    }

    private suspend fun requestGames(
        body: String,
        allowNotFound: Boolean = false
    ): HttpPayload? = requestIgdb("games", body, allowNotFound)

    private suspend fun requestIgdb(
        endpoint: String,
        body: String,
        allowNotFound: Boolean = false
    ): HttpPayload? {
        val token = resolveAccessToken(forceRefresh = false)
        return try {
            executeIgdbPost(endpoint, body, token, allowNotFound)
        } catch (e: DirectIgdbException) {
            if (e.statusCode != HTTP_UNAUTHORIZED) throw e
            val refreshed = resolveAccessToken(forceRefresh = true, failedToken = token)
            executeIgdbPost(endpoint, body, refreshed, allowNotFound)
        }
    }

    private suspend fun executeIgdbPost(
        endpoint: String,
        body: String,
        accessToken: String,
        allowNotFound: Boolean
    ): HttpPayload? {
        val url = endpointUrl(igdbBaseUrl, endpoint)
        val request = Request.Builder()
            .url(url)
            .header("Client-ID", clientId.trim())
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
            .post(body.toRequestBody(IGDB_CONTENT_TYPE))
            .build()

        return withContext(Dispatchers.IO) {
            try {
                httpClient.newCall(request).execute().use { response ->
                    if (allowNotFound && response.code == HTTP_NOT_FOUND) {
                        return@withContext null
                    }
                    val responseBody = response.body?.readBoundedUtf8(MAX_IGDB_RESPONSE_BYTES).orEmpty()
                    if (!response.isSuccessful) {
                        val detail = extractErrorDetail(responseBody)
                        val message = buildString {
                            append("IGDB request failed with HTTP ${response.code}")
                            if (!detail.isNullOrBlank()) append(": $detail")
                        }
                        throw DirectIgdbException(response.code, message)
                    }
                    if (responseBody.isBlank()) {
                        throw DirectIgdbException(
                            response.code,
                            "IGDB returned an empty response body"
                        )
                    }
                    HttpPayload(response.code, responseBody)
                }
            } catch (e: DirectIgdbException) {
                throw e
            } catch (e: IOException) {
                throw DirectIgdbException(
                    statusCode = null,
                    message = "IGDB request failed: ${e.message ?: e.javaClass.simpleName}",
                    cause = e
                )
            }
        }
    }

    private fun parseTokenResponse(payload: HttpPayload): TwitchAccessToken {
        val element = parseRawJson(payload, "Twitch OAuth")
        val response = try {
            json.decodeFromJsonElement(TwitchTokenResponse.serializer(), element)
        } catch (e: SerializationException) {
            throw DirectIgdbException(
                payload.statusCode,
                "Malformed Twitch OAuth response",
                e
            )
        } catch (e: IllegalArgumentException) {
            throw DirectIgdbException(
                payload.statusCode,
                "Malformed Twitch OAuth response",
                e
            )
        }
        val accessToken = response.accessToken.trim()
        if (accessToken.isEmpty()) {
            throw DirectIgdbException(
                payload.statusCode,
                "Malformed Twitch OAuth response: missing access_token"
            )
        }
        val ttl = (response.expiresIn ?: DEFAULT_TOKEN_TTL_SECONDS)
            .coerceAtLeast(0L)
        return TwitchAccessToken(
            accessToken = accessToken,
            expiresAtEpochSeconds = nowEpochSeconds() + ttl
        )
    }

    private fun <T> parseJsonPayload(
        payload: HttpPayload,
        label: String,
        parser: (JsonElement) -> T
    ): T {
        val element = parseRawJson(payload, label)
        return try {
            parser(element)
        } catch (e: DirectIgdbException) {
            throw e
        } catch (e: Exception) {
            throw DirectIgdbException(
                payload.statusCode,
                "Malformed $label JSON",
                e
            )
        }
    }

    private fun parseRawJson(payload: HttpPayload, label: String): JsonElement {
        val element = try {
            json.parseToJsonElement(payload.body)
        } catch (e: SerializationException) {
            throw DirectIgdbException(
                payload.statusCode,
                "Malformed $label JSON",
                e
            )
        } catch (e: IllegalArgumentException) {
            throw DirectIgdbException(
                payload.statusCode,
                "Malformed $label JSON",
                e
            )
        }
        if (element !is JsonObject && element !is JsonArray) {
            throw DirectIgdbException(payload.statusCode, "Malformed $label JSON")
        }
        return element
    }

    private fun endpointUrl(baseUrl: String, vararg segments: String): HttpUrl {
        val parsedBase = baseUrl.trim().trimEnd('/').toHttpUrlOrNull()
            ?: throw DirectIgdbException(null, "Invalid base URL: $baseUrl")
        return parsedBase.newBuilder().apply {
            segments.forEach { addPathSegment(it) }
        }.build()
    }

    private fun extractErrorDetail(body: String): String? {
        if (body.isBlank()) return null
        return runCatching {
            val element = json.parseToJsonElement(body)
            val obj = element as? JsonObject
            obj?.stringValue("message")
                ?: obj?.stringValue("error_description")
                ?: obj?.stringValue("error")
        }.getOrNull()?.take(MAX_ERROR_DETAIL_LENGTH)
    }

    private fun escapeApicalypse(raw: String): String = raw
        .replace(CONTROL_CHARS_REGEX, " ")
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace(";", " ")
        .replace("\r", " ")
        .replace("\n", " ")
        .trim()

    private fun rankDirectSearchResults(
        games: List<DirectIgdbGameDto>,
        rawQuery: String,
        sort: SearchSort
    ): List<DirectIgdbGameDto> {
        if (games.size <= 1) return games
        val normalizedQuery = normalizeTitle(rawQuery)
        val queryTokens = normalizedQuery.split(' ').filter { it.isNotEmpty() }
        val scored = games.map { g ->
            val pop = popularityScore(g)
            val match = titleMatchScore(g.name, normalizedQuery, queryTokens)
            val relevance = if (sort == SearchSort.RELEVANT) {
                val coverBonus = if (!g.cover?.imageId.isNullOrBlank()) 3.0 else 0.0
                match.toDouble() + log10(1.0 + pop) * 18.0 + coverBonus
            } else {
                0.0
            }
            ScoredDirectGame(g, pop, match, relevance)
        }
        return when (sort) {
            SearchSort.POPULAR -> scored.sortedWith { a, b ->
                val popDiff = b.popularity - a.popularity
                if (abs(popDiff) > 0.01) {
                    if (popDiff > 0) 1 else -1
                } else {
                    b.titleMatch.compareTo(a.titleMatch)
                }
            }

            SearchSort.NEWEST -> scored.sortedWith { a, b ->
                val dateA = a.game.firstReleaseDate ?: Long.MIN_VALUE
                val dateB = b.game.firstReleaseDate ?: Long.MIN_VALUE
                if (dateB != dateA) {
                    dateB.compareTo(dateA)
                } else {
                    b.popularity.compareTo(a.popularity)
                }
            }

            SearchSort.RELEVANT -> scored.sortedByDescending { it.relevance }
        }.map { it.game }
    }

    private data class ScoredDirectGame(
        val game: DirectIgdbGameDto,
        val popularity: Double,
        val titleMatch: Int,
        val relevance: Double
    )

    private fun popularityScore(game: DirectIgdbGameDto): Double {
        val ratingCount = (game.totalRatingCount ?: game.ratingCount ?: 0).toDouble()
        val hypes = (game.hypes ?: 0).toDouble()
        val rating = (game.totalRating ?: game.rating ?: 0f).toDouble()
        return ratingCount * 10.0 + hypes * 8.0 + rating * 0.2
    }

    private fun titleMatchScore(
        gameName: String,
        normalizedQuery: String,
        queryTokens: List<String>
    ): Int {
        val name = normalizeTitle(gameName)
        if (name.isEmpty() || normalizedQuery.isEmpty()) return 0
        return when {
            name == normalizedQuery -> 100
            name.startsWith("$normalizedQuery ") -> 80
            name.startsWith(normalizedQuery) -> 70
            " $name ".contains(" $normalizedQuery ") -> 55
            name.contains(normalizedQuery) -> 35
            else -> {
                val matched = queryTokens.count { name.contains(it) }
                if (queryTokens.isNotEmpty()) {
                    round((matched.toDouble() / queryTokens.size) * 25.0).toInt()
                } else {
                    0
                }
            }
        }
    }

    private fun normalizeTitle(raw: String): String =
        raw.lowercase().replace(NON_ALNUM_REGEX, " ").trim()

    private fun isMainGame(game: DirectIgdbGameDto): Boolean =
        game.versionParent == null &&
            (game.gameType == null || game.gameType in MAIN_GAME_TYPE_IDS)

    private fun isMobileOnlyGame(game: DirectIgdbGameDto): Boolean =
        game.platforms.isNotEmpty() && game.platforms.all { it.trim().lowercase() in MOBILE_PLATFORM_NAMES }

    private data class HttpPayload(val statusCode: Int, val body: String)

    companion object {
        const val DEFAULT_LIMIT = 20
        const val DEFAULT_OFFSET = 0
        const val DEFAULT_HOME_LIMIT = 15
        const val DEFAULT_TWITCH_AUTH_BASE_URL = "https://id.twitch.tv"
        const val DEFAULT_IGDB_BASE_URL = "https://api.igdb.com/v4"
        const val DEFAULT_TOKEN_TTL_SECONDS = 3600L

        private const val MAX_TOKEN_RESPONSE_BYTES = 64L * 1024L
        private const val MAX_IGDB_RESPONSE_BYTES = 4L * 1024L * 1024L
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_UNAUTHORIZED = 401
        private const val MAX_ERROR_DETAIL_LENGTH = 200
        private const val MIN_HOME_LIMIT = 5
        private const val MAX_HOME_LIMIT = 25
        private const val SEARCH_ALLOWED_GAME_TYPES = "(0,8,9,10)"
        private const val MAIN_GAME_WHERE =
            "game_type = $SEARCH_ALLOWED_GAME_TYPES & version_parent = null"
        private val MAIN_GAME_TYPE_IDS = setOf(0, 8, 9, 10)
        private const val NSFW_APICALYPSE_CLAUSE = "(themes = null | themes != (42))"
        private const val SEARCH_POOL_LIMIT = 100
        private const val TRENDING_POOL_LIMIT = 200
        private const val TRENDING_POOL_TTL_SECONDS = 300L
        private const val MAX_TRENDING_POOL_CACHE_ENTRIES = 16
        private const val ANTICIPATED_HORIZON_DAYS = 730L
        private val IGDB_CONTENT_TYPE = "text/plain; charset=utf-8".toMediaType()
        private val CONTROL_CHARS_REGEX = Regex("[\u0000-\u001F\u007F]")
        private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")

        private const val SEARCH_FIELDS =
            "fields name,summary,cover.image_id,first_release_date," +
                "genres.name,themes,platforms.name,involved_companies.company.name," +
                "involved_companies.developer,involved_companies.publisher," +
                "game_type,version_parent,rating,rating_count,aggregated_rating,total_rating," +
                "total_rating_count,hypes,external_games.external_game_source," +
                "external_games.category,external_games.uid,external_games.url," +
                "websites.category,websites.url;"

        private const val DETAIL_FIELDS =
            "fields name,slug,summary,storyline,cover.image_id,screenshots.image_id," +
                "artworks.image_id,videos.name,videos.video_id,first_release_date,release_dates.y," +
                "release_dates.human,release_dates.date,genres.name,themes.id,themes.name," +
                "platforms.name,platforms.abbreviation," +
                "involved_companies.company.name,involved_companies.developer," +
                "involved_companies.publisher,game_type,rating,rating_count,aggregated_rating,total_rating,total_rating_count,hypes," +
                "external_games.external_game_source,external_games.category," +
                "external_games.uid,external_games.url,websites.category,websites.url," +
                "parent_game.id,parent_game.name,parent_game.cover.image_id," +
                "parent_game.first_release_date,parent_game.themes,version_parent.id,version_parent.name," +
                "version_parent.cover.image_id,version_parent.first_release_date,version_parent.themes," +
                "dlcs.id,dlcs.name,dlcs.cover.image_id,dlcs.first_release_date,dlcs.themes," +
                "expansions.id,expansions.name,expansions.cover.image_id," +
                "expansions.first_release_date,expansions.themes,standalone_expansions.id," +
                "standalone_expansions.name,standalone_expansions.cover.image_id," +
                "standalone_expansions.first_release_date,standalone_expansions.themes,remakes.id,remakes.name," +
                "remakes.cover.image_id,remakes.first_release_date,remakes.themes,remasters.id," +
                "remasters.name,remasters.cover.image_id,remasters.first_release_date,remasters.themes," +
                "collections.name,collections.games.id,collections.games.name,collections.games.game_type,collections.games.version_parent," +
                "collections.games.cover.image_id,collections.games.first_release_date,collections.games.platforms.name,collections.games.themes," +
                "similar_games.id,similar_games.name,similar_games.cover.image_id," +
                "similar_games.first_release_date,similar_games.platforms.name,similar_games.themes,similar_games.game_type,similar_games.version_parent,url;"

        private const val HOME_CARD_FIELDS =
            "id,name,first_release_date,cover.image_id,platforms.name,themes,game_type"

        val defaultJson: Json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            isLenient = true
            explicitNulls = false
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
