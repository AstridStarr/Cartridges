package io.github.astridstarr.cartridges.data.remote

import io.github.astridstarr.cartridges.domain.model.BrowseSort
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.HomeSection
import io.github.astridstarr.cartridges.domain.model.SearchFilters
import io.github.astridstarr.cartridges.domain.model.SearchSort
import java.io.IOException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectIgdbClientTest {
    @Test
    fun searchExchangesTokenCachesItAndParsesFixture() = runBlocking {
        val interceptor = RecordingInterceptor { request ->
            when (request.url.encodedPath) {
                "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                "/v4/games" -> 200 to loadFixture("direct_igdb_search.json")
                else -> 404 to "unexpected"
            }
        }
        val client = clientWith(interceptor)

        val response = client.search("Elden Ring", limit = 20, offset = 0)

        assertEquals(2, interceptor.requests.size)
        val tokenRequest = interceptor.requests[0]
        assertEquals("POST", tokenRequest.method)
        assertEquals("https://id.twitch.tv/oauth2/token", tokenRequest.url.toString())
        val tokenBody = tokenRequest.bodyText()
        assertTrue(tokenBody.contains("client_id=test-client-id"))
        assertTrue(tokenBody.contains("client_secret=test-client-secret"))
        assertTrue(tokenBody.contains("grant_type=client_credentials"))

        val gamesRequest = interceptor.requests[1]
        assertEquals("POST", gamesRequest.method)
        assertEquals("https://api.igdb.com/v4/games", gamesRequest.url.toString())
        assertEquals("test-client-id", gamesRequest.header("Client-ID"))
        assertEquals("Bearer test-token-123", gamesRequest.header("Authorization"))
        assertEquals("application/json", gamesRequest.header("Accept"))
        val gamesBody = gamesRequest.bodyText()
        assertTrue(gamesBody.contains("search \"Elden Ring\";"))
        assertTrue(gamesBody.contains("where game_type = (0,8,9,10) & version_parent = null & (themes = null | themes != (42));"))
        assertTrue(gamesBody.contains("limit 100;"))
        assertTrue(gamesBody.contains("cover.image_id"))

        assertEquals(2, response.results.size)
        assertEquals(20, response.limit)
        assertEquals(0, response.offset)

        val eldenRing = response.results[0]
        assertEquals(119133L, eldenRing.id)
        assertEquals("Elden Ring", eldenRing.name)
        assertEquals("co4jni", eldenRing.cover?.imageId)
        assertEquals(1645747200L, eldenRing.firstReleaseDate)
        assertEquals(listOf("Role-playing (RPG)", "Adventure"), eldenRing.genres)
        assertEquals(
            listOf("PC (Microsoft Windows)", "PlayStation 5"),
            eldenRing.platforms
        )
        assertEquals(listOf("FromSoftware"), eldenRing.developers)
        assertEquals(listOf("Bandai Namco Entertainment"), eldenRing.publishers)
        assertEquals(94.5f, eldenRing.rating)
        assertEquals(95.0f, eldenRing.aggregatedRating)
        assertEquals(94.8f, eldenRing.totalRating)
        assertEquals(1245620, eldenRing.steamAppId)
        assertNotNull(eldenRing.summary)
        assertNotNull(eldenRing.storyline)

        val darkSouls = response.results[1]
        assertEquals(1020L, darkSouls.id)
        assertEquals("co1f3q", darkSouls.cover?.imageId)
        assertEquals(listOf("FromSoftware"), darkSouls.developers)
        assertEquals(374320, darkSouls.steamAppId)
    }

    @Test
    fun secondRequestReusesCachedToken() = runBlocking {
        val interceptor = RecordingInterceptor { request ->
            when (request.url.encodedPath) {
                "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                "/v4/multiquery" -> 200 to loadFixture("direct_igdb_game.json")
                "/v4/games" -> 200 to loadFixture("direct_igdb_search.json")
                else -> 404 to "unexpected"
            }
        }
        val client = clientWith(interceptor)

        client.getGame(119133L)
        client.search("Elden Ring")

        assertEquals(3, interceptor.requests.size)
        assertEquals(
            1,
            interceptor.requests.count { it.url.encodedPath == "/oauth2/token" }
        )
        assertEquals(
            listOf("Bearer test-token-123", "Bearer test-token-123"),
            interceptor.requests
                .filter { it.url.encodedPath == "/v4/multiquery" || it.url.encodedPath == "/v4/games" }
                .map { it.header("Authorization") }
        )
    }

    @Test
    fun cachedTokenNearExpiryIsRefreshed() = runBlocking {
        val cache = InMemoryTwitchTokenCache()
        cache.saveToken(TwitchAccessToken("expiring-token", expiresAtEpochSeconds = 1000L))
        val interceptor = RecordingInterceptor { request ->
            when (request.url.encodedPath) {
                "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                "/v4/games" -> 200 to loadFixture("direct_igdb_search.json")
                else -> 404 to "unexpected"
            }
        }
        val client = clientWith(interceptor, tokenCache = cache, now = 950L)

        client.search("Elden Ring")

        val gamesRequest = interceptor.requests.last()
        assertEquals("Bearer test-token-123", gamesRequest.header("Authorization"))
        assertEquals(2, interceptor.requests.size)
        assertEquals(
            TwitchAccessToken("test-token-123", 950L + 5184000L),
            cache.getToken()
        )
    }

    @Test
    fun igdbUnauthorizedTriggersTokenRefreshAndRetry() = runBlocking {
        var tokenCalls = 0
        val interceptor = RecordingInterceptor { request ->
            when (request.url.encodedPath) {
                "/oauth2/token" -> {
                    tokenCalls += 1
                    200 to """{"access_token":"fresh-token","expires_in":3600}"""
                }
                "/v4/games" -> {
                    if (request.header("Authorization") == "Bearer stale-token") {
                        401 to """{"message":"invalid bearer token"}"""
                    } else {
                        200 to loadFixture("direct_igdb_search.json")
                    }
                }
                else -> 404 to "unexpected"
            }
        }
        val cache = InMemoryTwitchTokenCache()
        cache.saveToken(TwitchAccessToken("stale-token", expiresAtEpochSeconds = 9999999999L))
        val client = clientWith(interceptor, tokenCache = cache)

        val response = client.search("Elden Ring")

        assertEquals(2, response.results.size)
        assertEquals(1, tokenCalls)
        val gameRequests = interceptor.requests.filter { it.url.encodedPath == "/v4/games" }
        assertEquals(2, gameRequests.size)
        assertEquals("Bearer stale-token", gameRequests[0].header("Authorization"))
        assertEquals("Bearer fresh-token", gameRequests[1].header("Authorization"))
        assertEquals("fresh-token", cache.getToken()?.accessToken)
    }

    @Test
    fun getGameBuildsExpectedRequestAndParsesFixture() = runBlocking {
        val interceptor = RecordingInterceptor { request ->
            when (request.url.encodedPath) {
                "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                "/v4/multiquery" -> 200 to loadFixture("direct_igdb_game.json")
                else -> 404 to "unexpected"
            }
        }
        val client = clientWith(interceptor)

        val game = client.getGame(119133L)

        val gamesRequest = interceptor.requests.last()
        val body = gamesRequest.bodyText()
        assertTrue(body.contains("where id = 119133;"))
        assertTrue(body.contains("limit 1;"))

        assertNotNull(game)
        requireNotNull(game)
        assertEquals(119133L, game.id)
        assertEquals("Elden Ring", game.name)
        assertEquals(2, game.screenshots.size)
        assertEquals("sc1", game.screenshots[0].imageId)
        assertEquals(
            "https://images.igdb.com/igdb/image/upload/t_screenshot_big/sc2.jpg",
            game.screenshots[1].url
        )
        assertEquals("ar1", game.artworks.single().imageId)
        assertEquals(1245620, game.steamAppId)
    }

    @Test
    fun getGameReturnsNullForEmptyListNotFoundOrMissingGame() = runBlocking {
        val emptyClient = clientWith(
            RecordingInterceptor { request ->
                if (request.url.encodedPath == "/oauth2/token") {
                    200 to loadFixture("twitch_token_response.json")
                } else {
                    200 to "[]"
                }
            }
        )
        assertNull(emptyClient.getGame(999999L))

        val notFoundClient = clientWith(
            RecordingInterceptor { request ->
                if (request.url.encodedPath == "/oauth2/token") {
                    200 to loadFixture("twitch_token_response.json")
                } else {
                    404 to """{"message":"not found"}"""
                }
            }
        )
        assertNull(notFoundClient.getGame(999999L))
    }

    @Test
    fun blankCredentialsFailBeforeAnyNetworkRequest() {
        val interceptor = RecordingInterceptor { 200 to "{}" }
        val client = DirectIgdbClient(
            clientId = "  ",
            clientSecret = "",
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
        )

        assertFalse(client.isConfigured)
        val exception = assertThrows(DirectIgdbException::class.java) {
            runBlocking { client.search("Elden Ring") }
        }
        assertNull(exception.statusCode)
        assertTrue(exception.message.orEmpty().contains("required"))
        assertTrue(interceptor.requests.isEmpty())
    }

    @Test
    fun blankSearchSkipsNetworkRequest() = runBlocking {
        val interceptor = RecordingInterceptor { 200 to "[]" }
        val client = clientWith(interceptor)

        val response = client.search("   ", limit = 5, offset = 2)

        assertTrue(response.results.isEmpty())
        assertEquals(5, response.limit)
        assertEquals(2, response.offset)
        assertTrue(interceptor.requests.isEmpty())
    }

    @Test
    fun searchEscapesApicalypseQueryAndParameters() = runBlocking {
        val interceptor = RecordingInterceptor { request ->
            if (request.url.encodedPath == "/oauth2/token") {
                200 to loadFixture("twitch_token_response.json")
            } else {
                200 to "[]"
            }
        }
        val client = clientWith(interceptor)

        client.search("Half-Life: Alyx \"Portal\" & \\test", limit = 5, offset = 10)

        val body = interceptor.requests.last().bodyText()
        assertTrue(
            body.contains("search \"Half-Life: Alyx \\\"Portal\\\" & \\\\test\";")
        )
        assertTrue(body.contains("where game_type = (0,8,9,10) & version_parent = null & (themes = null | themes != (42));"))
        assertTrue(body.contains("limit 100;"))
    }

    @Test
    fun searchToleratesMissingAndMalformedItems() = runBlocking {
        val json = """
            [
              { "id": 10, "name": null, "genres": "Action", "platforms": null },
              { "name": "Missing Id" },
              { "id": 0, "name": "Zero Id" },
              { "id": "not-a-number", "name": "Bad Id" },
              null,
              {
                "id": 20,
                "name": "Hades",
                "cover": { "id": 999 },
                "involved_companies": [
                  { "developer": true, "company": { "name": "Supergiant Games" } },
                  { "publisher": true, "company": { "name": "Private Division" } },
                  { "developer": false, "publisher": false, "company": { "name": "Support Studio" } }
                ],
                "websites": [
                  { "category": 13, "url": "https://store.steampowered.com/app/1145360/Hades/" }
                ]
              }
            ]
        """.trimIndent()
        val interceptor = RecordingInterceptor { request ->
            if (request.url.encodedPath == "/oauth2/token") {
                200 to loadFixture("twitch_token_response.json")
            } else {
                200 to json
            }
        }
        val client = clientWith(interceptor)

        val response = client.search("Hades")

        assertEquals(2, response.results.size)
        val byId = response.results.associateBy { it.id }

        val hades = requireNotNull(byId[20L])
        assertEquals("Hades", hades.name)
        assertNull(hades.cover)
        assertEquals(listOf("Supergiant Games"), hades.developers)
        assertEquals(listOf("Private Division"), hades.publishers)

        val unnamed = requireNotNull(byId[10L])
        assertEquals("", unnamed.name)
        assertEquals(listOf("Action"), unnamed.genres)
        assertTrue(unnamed.platforms.isEmpty())
        assertNull(unnamed.cover)
        assertEquals(1145360, hades.steamAppId)
    }

    @Test
    fun releasesUseReleaseDateFallbackAndWikiSteamWebsite() = runBlocking {
        val json = """
            {
              "results": [
                {
                  "id": 42,
                  "name": "Fallback Game",
                  "release_dates": [{ "human": "Mar 4, 2020" }],
                  "websites": [
                    { "category": 1, "url": "https://example.com" },
                    { "category": 13, "url": "https://store.steampowered.com/app/555/Fallback_Game/" }
                  ]
                }
              ],
              "count": 1
            }
        """.trimIndent()
        val interceptor = RecordingInterceptor { request ->
            if (request.url.encodedPath == "/oauth2/token") {
                200 to loadFixture("twitch_token_response.json")
            } else {
                200 to json
            }
        }
        val client = clientWith(interceptor)

        val result = client.search("Fallback").results.single()

        assertEquals("Mar 4, 2020", result.releaseDate)
        assertEquals(555, result.steamAppId)
        assertEquals(2020, result.toGame().releaseYear)
    }

    @Test
    fun detailDtoMapsToDomainGame() = runBlocking {
        val interceptor = RecordingInterceptor { request ->
            if (request.url.encodedPath == "/oauth2/token") {
                200 to loadFixture("twitch_token_response.json")
            } else {
                200 to loadFixture("direct_igdb_game.json")
            }
        }
        val client = clientWith(interceptor)

        val game = requireNotNull(client.getGame(119133L)).toGame()

        assertEquals(Game.igdbUnifiedId(119133L), game.id)
        assertEquals(119133L, game.igdbId)
        assertEquals("Elden Ring", game.title)
        assertEquals(1245620, game.steamAppId)
        assertEquals(
            "https://images.igdb.com/igdb/image/upload/t_cover_big/co4jni.jpg",
            game.coverUrl
        )
        assertEquals(
            listOf(
                "https://images.igdb.com/igdb/image/upload/t_screenshot_big/sc1.jpg",
                "https://images.igdb.com/igdb/image/upload/t_screenshot_big/sc2.jpg",
                "https://images.igdb.com/igdb/image/upload/t_screenshot_big/ar1.jpg"
            ),
            game.screenshotUrls
        )
        assertEquals(2022, game.releaseYear)
        assertEquals(listOf("Role-playing (RPG)", "Adventure"), game.genres)
        assertEquals(listOf("PC (Microsoft Windows)", "PlayStation 5"), game.platforms)
        assertEquals(listOf("FromSoftware"), game.developers)
        assertEquals(listOf("Bandai Namco Entertainment"), game.publishers)
        assertEquals(94.5f, game.igdbRating)
        assertTrue(game.summary.orEmpty().startsWith("A fantasy action-RPG"))
    }

    @Test
    fun searchGamesReturnsMappedDomainModels() = runBlocking {
        val interceptor = RecordingInterceptor { request ->
            if (request.url.encodedPath == "/oauth2/token") {
                200 to loadFixture("twitch_token_response.json")
            } else {
                200 to loadFixture("direct_igdb_search.json")
            }
        }
        val client = clientWith(interceptor)

        val games = client.searchGames("Elden Ring")

        assertEquals(2, games.size)
        assertEquals(Game.igdbUnifiedId(1020L), games[1].id)
        assertEquals(2016, games[1].releaseYear)
    }

    @Test
    fun tokenEndpointErrorThrowsDirectIgdbExceptionWithStatus() {
        val interceptor = RecordingInterceptor { request ->
            if (request.url.encodedPath == "/oauth2/token") {
                400 to """{"status":400,"message":"invalid client"}"""
            } else {
                200 to "[]"
            }
        }
        val client = clientWith(interceptor)

        val exception = assertThrows(DirectIgdbException::class.java) {
            runBlocking { client.search("Elden Ring") }
        }
        assertEquals(400, exception.statusCode)
        assertTrue(exception.message.orEmpty().contains("Twitch OAuth"))
        assertTrue(exception.message.orEmpty().contains("invalid client"))
    }

    @Test
    fun missingAccessTokenIsMalformedTokenResponse() {
        val interceptor = RecordingInterceptor { 200 to """{"token_type":"bearer"}""" }
        val client = clientWith(interceptor)

        val exception = assertThrows(DirectIgdbException::class.java) {
            runBlocking { client.getAccessToken() }
        }
        assertEquals(200, exception.statusCode)
        assertTrue(exception.message.orEmpty().contains("Malformed Twitch OAuth"))
    }

    @Test
    fun igdbServerErrorThrowsDirectIgdbExceptionWithStatus() {
        val interceptor = RecordingInterceptor { request ->
            if (request.url.encodedPath == "/oauth2/token") {
                200 to loadFixture("twitch_token_response.json")
            } else {
                429 to """{"message":"rate limited"}"""
            }
        }
        val client = clientWith(interceptor)

        val exception = assertThrows(DirectIgdbException::class.java) {
            runBlocking { client.search("Elden Ring") }
        }
        assertEquals(429, exception.statusCode)
        assertTrue(exception.message.orEmpty().contains("429"))
        assertTrue(exception.message.orEmpty().contains("rate limited"))
    }

    @Test
    fun unauthorizedTwiceThrowsUnauthorized() {
        val interceptor = RecordingInterceptor { request ->
            when (request.url.encodedPath) {
                "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                else -> 401 to """{"message":"unauthorized"}"""
            }
        }
        val client = clientWith(interceptor)

        val exception = assertThrows(DirectIgdbException::class.java) {
            runBlocking { client.search("Elden Ring") }
        }
        assertEquals(401, exception.statusCode)
        assertEquals(
            2,
            interceptor.requests.count { it.url.encodedPath == "/oauth2/token" }
        )
    }

    @Test
    fun malformedIgdbJsonThrowsDirectIgdbExceptionWithStatus() {
        val interceptor = RecordingInterceptor { request ->
            if (request.url.encodedPath == "/oauth2/token") {
                200 to loadFixture("twitch_token_response.json")
            } else {
                200 to "not-json"
            }
        }
        val client = clientWith(interceptor)

        val exception = assertThrows(DirectIgdbException::class.java) {
            runBlocking { client.search("Elden Ring") }
        }
        assertEquals(200, exception.statusCode)
        assertTrue(exception.message.orEmpty().contains("Malformed"))
    }

    @Test
    fun malformedDetailResponseThrowsDirectIgdbException() {
        val interceptor = RecordingInterceptor { request ->
            if (request.url.encodedPath == "/oauth2/token") {
                200 to loadFixture("twitch_token_response.json")
            } else {
                200 to """[{"name":"Missing Id"}]"""
            }
        }
        val client = clientWith(interceptor)

        assertThrows(DirectIgdbException::class.java) {
            runBlocking { client.getGame(119133L) }
        }
    }

    @Test
    fun networkFailureIsWrappedAsDirectIgdbException() {
        val tokenFailure = clientWith(
            RecordingInterceptor { throw IOException("connection reset") }
        )
        val tokenException = assertThrows(DirectIgdbException::class.java) {
            runBlocking { tokenFailure.search("Elden Ring") }
        }
        assertNull(tokenException.statusCode)
        assertTrue(tokenException.cause is IOException)

        val igdbFailure = clientWith(
            RecordingInterceptor { request ->
                if (request.url.encodedPath == "/oauth2/token") {
                    200 to loadFixture("twitch_token_response.json")
                } else {
                    throw IOException("timeout")
                }
            }
        )
        val igdbException = assertThrows(DirectIgdbException::class.java) {
            runBlocking { igdbFailure.search("Elden Ring") }
        }
        assertNull(igdbException.statusCode)
        assertTrue(igdbException.cause is IOException)
    }

    @Test
    fun steamAppIdExtractionSupportsExternalGamesAndWebsiteUrls() {
        assertEquals(1245620, extractSteamAppId("1245620"))
        assertEquals(
            1245620,
            extractSteamAppId("https://store.steampowered.com/app/1245620/Elden_Ring/")
        )
        assertNull(extractSteamAppId("0"))
        assertNull(extractSteamAppId("not-a-number"))
        assertNull(extractSteamAppId("  "))
        assertNull(extractSteamAppId(null))
    }

    @Test
    fun getGameParsesMultiqueryTimeToBeatVersionsAndExternalGameSourceSteamId() = runBlocking {
        val multiJson = """
            [
              {
                "name": "game",
                "result": [
                  {
                    "id": 119133,
                    "name": "Elden Ring",
                    "cover": { "image_id": "co4jni" },
                    "external_games": [
                      { "external_game_source": 1, "uid": "1245620" }
                    ],
                    "expansions": [
                      { "id": 250001, "name": "Shadow of the Erdtree", "cover": { "image_id": "co8abc" } }
                    ],
                    "similar_games": [
                      { "id": 11133, "name": "Dark Souls III", "cover": { "image_id": "co1vcf" } }
                    ]
                  }
                ]
              },
              {
                "name": "ttb",
                "result": [
                  { "game_id": 119133, "hastily": 180000, "normally": 360000, "completely": 540000, "count": 10 }
                ]
              },
              {
                "name": "versions",
                "result": [
                  {
                    "games": [
                      { "id": 300001, "name": "Elden Ring Deluxe Edition", "cover": { "image_id": "co9del" } }
                    ]
                  }
                ]
              }
            ]
        """.trimIndent()
        val interceptor = RecordingInterceptor { request ->
            when (request.url.encodedPath) {
                "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                "/v4/multiquery" -> 200 to multiJson
                else -> 404 to "unexpected"
            }
        }
        val client = clientWith(interceptor)

        val game = requireNotNull(client.getGame(119133L)).toGame()

        assertEquals(1245620, game.steamAppId)
        assertEquals(360000, game.timeToBeat?.normallySeconds)
        assertEquals(
            listOf("Shadow of the Erdtree" to "expansion"),
            game.relatedGames.map { it.name to it.relation }
        )
        assertEquals(listOf("Dark Souls III"), game.similarGames.map { it.name })
    }

    @Test
    fun searchRanksByRelevancePopularityAndNewestAndFiltersMainGames() = runBlocking {
        val searchJson = """
            [
              { "id": 1, "name": "Hollow", "first_release_date": 1500000000, "total_rating_count": 2 },
              { "id": 2, "name": "Hollow Knight", "cover": { "image_id": "co1" }, "first_release_date": 1487894400, "total_rating_count": 2300, "hypes": 3 },
              { "id": 3, "name": "Hollow Newest", "first_release_date": 1800000000, "total_rating_count": 0 }
            ]
        """.trimIndent()
        val client = clientWith(
            RecordingInterceptor { request ->
                when (request.url.encodedPath) {
                    "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                    "/v4/games" -> 200 to searchJson
                    else -> 404 to "unexpected"
                }
            }
        )

        val popular = client.search("hollow", sort = io.github.astridstarr.cartridges.domain.model.SearchSort.POPULAR)
        assertEquals(2L, popular.results.first().id)

        val newest = client.search("hollow", sort = io.github.astridstarr.cartridges.domain.model.SearchSort.NEWEST)
        assertEquals(3L, newest.results.first().id)

        val relevant = client.search("hollow", sort = io.github.astridstarr.cartridges.domain.model.SearchSort.RELEVANT)
        assertEquals(2L, relevant.results.first().id)
    }

    @Test
    fun getGameRequestsChildDlcsAndParsesReverseLinkedChildren() = runBlocking {
        val multiJson = """
            [
              {
                "name": "game",
                "result": [
                  {
                    "id": 119133,
                    "name": "Elden Ring",
                    "dlcs": [
                      { "id": 250001, "name": "Shadow of the Erdtree", "game_type": 2 }
                    ]
                  }
                ]
              },
              {
                "name": "child_dlcs",
                "result": [
                  { "id": 250001, "name": "Shadow of the Erdtree", "game_type": 2, "first_release_date": 1717027200 },
                  { "id": 250002, "name": "Bonus Expansion", "game_type": 4, "first_release_date": 1717113600 },
                  { "id": 250003, "name": "Reverse DLC", "game_type": 1, "first_release_date": 1717200000 },
                  { "id": 250004, "name": "Free Update", "game_type": 14, "first_release_date": 1717286400 }
                ]
              }
            ]
        """.trimIndent()
        val interceptor = RecordingInterceptor { request ->
            when (request.url.encodedPath) {
                "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                "/v4/multiquery" -> 200 to multiJson
                else -> 404 to "unexpected"
            }
        }
        val client = clientWith(interceptor)

        val game = requireNotNull(client.getGame(119133L))

        val body = interceptor.requests.first { it.url.encodedPath == "/v4/multiquery" }.bodyText()
        assertTrue(body.contains("query games \"child_dlcs\" {"))
        assertTrue(body.contains("where parent_game = 119133 & game_type = (1,2,4,14);"))
        assertTrue(body.contains("sort first_release_date asc;"))
        assertTrue(body.contains("limit 20;"))

        assertEquals(
            listOf(
                "Shadow of the Erdtree" to "expansion",
                "Bonus Expansion" to "expansion",
                "Reverse DLC" to "dlc",
                "Free Update" to "dlc"
            ),
            game.relatedGames.map { it.name to it.relation }
        )
    }

    @Test
    fun collectionGamesMapGameTypeToDlcSeriesAndSkipMods() = runBlocking {
        val multiJson = """
            [
              {
                "name": "game",
                "result": [
                  {
                    "id": 14593,
                    "name": "Hollow Knight",
                    "dlcs": [
                      { "id": 200001, "name": "Hollow Knight: Hidden Dreams", "first_release_date": 1500000000 }
                    ],
                    "collections": [
                      {
                        "name": "Hollow Knight",
                        "games": [
                          { "id": 105420, "name": "Hollow Knight: Godmaster", "game_type": 1, "first_release_date": 1534982400 },
                          { "id": 341658, "name": "Hollow Knight Gun Mod", "game_type": 5, "first_release_date": 1601683200 },
                          { "id": 115289, "name": "Hollow Knight: Silksong", "game_type": 0, "first_release_date": 1756944000 }
                        ]
                      }
                    ]
                  }
                ]
              }
            ]
        """.trimIndent()
        val client = clientWith(
            RecordingInterceptor { request ->
                when (request.url.encodedPath) {
                    "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                    "/v4/multiquery" -> 200 to multiJson
                    else -> 404 to "unexpected"
                }
            }
        )

        val game = requireNotNull(client.getGame(14593L)).toGame()
        assertEquals(
            listOf(
                "Hollow Knight: Hidden Dreams" to "dlc",
                "Hollow Knight: Silksong" to "series"
            ),
            game.relatedGames.map { it.name to it.relation }
        )
    }

    @Test
    fun fetchHomeDiscoveryBuildsValidApicalypseAndPreservesTrendingOrder() = runBlocking {
        val multiJson = """
            [
              { "name": "popular_ids", "result": [{ "game_id": 200, "value": 99.0 }, { "game_id": 100, "value": 50.0 }] },
              { "name": "top_rated", "result": [
                { "id": 600, "name": "Top Game", "cover": { "image_id": "co6" } },
                { "id": 601, "name": "Top DLC", "cover": { "image_id": "co7" }, "game_type": 1 }
              ] },
              { "name": "most_anticipated", "result": [
                { "id": 400, "name": "Hyped Game", "cover": { "image_id": "co4" } },
                { "id": 401, "name": "Hyped Expansion", "cover": { "image_id": "co8" }, "game_type": 2 }
              ] }
            ]
        """.trimIndent()
        val trendingJson = """
            [
              { "id": 100, "name": "Second Trending", "cover": { "image_id": "co1" } },
              { "id": 201, "name": "Trending DLC", "cover": { "image_id": "co3" }, "game_type": 1 },
              { "id": 200, "name": "First Trending", "cover": { "image_id": "co2" } }
            ]
        """.trimIndent()
        val interceptor = RecordingInterceptor { request ->
            when (request.url.encodedPath) {
                "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                "/v4/multiquery" -> 200 to multiJson
                "/v4/games" -> 200 to trendingJson
                else -> 404 to "unexpected"
            }
        }
        val client = clientWith(interceptor)

        val feed = client.fetchHomeDiscovery(limit = 10)

        val multiBody = interceptor.requests.first { it.url.encodedPath == "/v4/multiquery" }.bodyText()
        assertFalse(multiBody.contains("fields fields"))
        assertFalse(multiBody.contains(";;"))
        assertTrue(multiBody.contains("fields id,name,first_release_date,cover.image_id,platforms.name"))
        assertFalse(multiBody.contains("summary"))

        val trendingBody = interceptor.requests.first { it.url.encodedPath == "/v4/games" }.bodyText()
        assertFalse(trendingBody.contains("fields fields"))
        assertFalse(trendingBody.contains(";;"))
        assertTrue(
            multiBody.contains("game_type = (0,8,9,10) & version_parent = null")
        )
        assertTrue(
            trendingBody.contains(
                "where id = (200,100) & cover != null & game_type = (0,8,9,10) & version_parent = null & (themes = null | themes != (42));"
            )
        )

        assertEquals(listOf(200L, 100L), feed.trending.map { it.id })
        assertEquals("Top Game", feed.topRated.single().name)
        assertEquals("Hyped Game", feed.mostAnticipated.single().name)
        assertFalse(multiBody.contains("coming_soon"))
        assertFalse(multiBody.contains("\"recent\""))
    }

    @Test
    fun searchPaginationSlicesFixedPoolDeterministicallyAndStripsSemicolons() = runBlocking {
        val searchJson = """
            [
              { "id": 1, "name": "Hades", "total_rating_count": 500 },
              { "id": 2, "name": "Hades II", "total_rating_count": 300 },
              { "id": 3, "name": "Hades III", "total_rating_count": 100 }
            ]
        """.trimIndent()
        val interceptor = RecordingInterceptor { request ->
            when (request.url.encodedPath) {
                "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                "/v4/games" -> 200 to searchJson
                else -> 404 to "unexpected"
            }
        }
        val client = clientWith(interceptor)

        val page1 = client.search("Hades; drop", limit = 2, offset = 0, sort = io.github.astridstarr.cartridges.domain.model.SearchSort.POPULAR)
        val page2 = client.search("Hades; drop", limit = 2, offset = 2, sort = io.github.astridstarr.cartridges.domain.model.SearchSort.POPULAR)
        val beyond = client.search("Hades; drop", limit = 2, offset = 100, sort = io.github.astridstarr.cartridges.domain.model.SearchSort.POPULAR)

        val queryBody = interceptor.requests.first { it.url.encodedPath == "/v4/games" }.bodyText()
        assertTrue(queryBody.contains("search \"Hades  drop\";"))
        assertTrue(queryBody.contains("limit 100;"))

        assertEquals(listOf(1L, 2L), page1.results.map { it.id })
        assertEquals(listOf(3L), page2.results.map { it.id })
        assertTrue(beyond.results.isEmpty())
        assertEquals(3, page1.total)
        assertEquals(3, page2.total)
    }

    @Test
    fun collectionGamesMapAllSupportedTypesSortUndatedLastAndSkipModsPortsForks() = runBlocking {
        val multiJson = """
            [
              {
                "name": "game",
                "result": [
                  {
                    "id": 10,
                    "name": "Base Game",
                    "collections": [
                      {
                        "name": "Series",
                        "games": [
                          { "id": 100, "name": "Undated Sequel", "game_type": 0 },
                          { "id": 101, "name": "Expansion One", "game_type": 2, "first_release_date": 1500000000 },
                          { "id": 102, "name": "Standalone Exp", "game_type": 4, "first_release_date": 1510000000 },
                          { "id": 103, "name": "Remake One", "game_type": 8, "first_release_date": 1520000000 },
                          { "id": 104, "name": "Remaster One", "game_type": 9, "first_release_date": 1530000000 },
                          { "id": 105, "name": "Bundle Edition", "game_type": 3, "first_release_date": 1540000000 },
                          { "id": 106, "name": "Free Update", "game_type": 14, "first_release_date": 1550000000 },
                          { "id": 107, "name": "Skip Mod", "game_type": 5, "first_release_date": 1560000000 },
                          { "id": 108, "name": "Skip Port", "game_type": 11, "first_release_date": 1570000000 },
                          { "id": 109, "name": "Skip Fork", "game_type": 12, "first_release_date": 1580000000 }
                        ]
                      }
                    ]
                  }
                ]
              }
            ]
        """.trimIndent()
        val client = clientWith(
            RecordingInterceptor { request ->
                when (request.url.encodedPath) {
                    "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                    "/v4/multiquery" -> 200 to multiJson
                    else -> 404 to "unexpected"
                }
            }
        )

        val game = requireNotNull(client.getGame(10L)).toGame()
        assertEquals(
            listOf(
                "Remake One" to "remake",
                "Remaster One" to "remaster",
                "Undated Sequel" to "series"
            ),
            game.relatedGames.map { it.name to it.relation }
        )
    }

    @Test
    fun similarGamesExcludeDlcsAndVersionChildren() = runBlocking {
        val multiJson = """
            [
              {
                "name": "game",
                "result": [
                  {
                    "id": 119133,
                    "name": "Elden Ring",
                    "similar_games": [
                      { "id": 11133, "name": "Dark Souls III", "game_type": 0 },
                      { "id": 22222, "name": "Elden Ring DLC", "game_type": 1 },
                      { "id": 33333, "name": "Elden Ring Old Version", "game_type": 0, "version_parent": 119133 },
                      { "id": 44444, "name": "Demon's Souls Remake", "game_type": 8 }
                    ]
                  }
                ]
              }
            ]
        """.trimIndent()
        val client = clientWith(
            RecordingInterceptor { request ->
                when (request.url.encodedPath) {
                    "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                    "/v4/multiquery" -> 200 to multiJson
                    else -> 404 to "unexpected"
                }
            }
        )

        val game = requireNotNull(client.getGame(119133L)).toGame()
        assertEquals(
            listOf("Dark Souls III", "Demon's Souls Remake"),
            game.similarGames.map { it.name }
        )
    }

    @Test
    fun searchFiltersOutMobileOnlyGamesWhileKeepingMultiPlatformGames() = runBlocking {
        val searchJson = """
            [
              { "id": 1, "name": "Clash Slop", "platforms": [{ "id": 34, "name": "Android" }, { "id": 39, "name": "iOS" }] },
              { "id": 2, "name": "Balatro", "platforms": [{ "id": 6, "name": "PC (Microsoft Windows)" }, { "id": 34, "name": "Android" }] },
              { "id": 3, "name": "Phone Game", "platforms": [{ "id": 74, "name": "Windows Phone" }] }
            ]
        """.trimIndent()
        val client = clientWith(
            RecordingInterceptor { request ->
                when (request.url.encodedPath) {
                    "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                    "/v4/games" -> 200 to searchJson
                    else -> 404 to "unexpected"
                }
            }
        )

        val results = client.search("game").results
        assertEquals(listOf(2L), results.map { it.id })
    }

    @Test
    fun searchWithFiltersBuildsClausesAndExcludesNonMainGames() = runBlocking {
        val searchJson = """
            [
              { "id": 1, "name": "Elden Ring", "game_type": 0 },
              { "id": 2, "name": "Elden Ring DLC", "game_type": 1 },
              { "id": 3, "name": "Elden Ring Old Version", "game_type": 0, "version_parent": 99 },
              { "id": 4, "name": "Elden Ring Remake", "game_type": 8 }
            ]
        """.trimIndent()
        val interceptor = RecordingInterceptor { request ->
            when (request.url.encodedPath) {
                "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                "/v4/games" -> 200 to searchJson
                else -> 404 to "unexpected"
            }
        }
        val client = clientWith(interceptor)

        val response = client.search(
            query = "Elden Ring",
            limit = 10,
            offset = 0,
            sort = SearchSort.RELEVANT,
            includeNsfw = false,
            filters = SearchFilters(
                platformIds = setOf(167, 6),
                genreIds = setOf(12),
                platformName = "PC",
                genreName = "RPG",
                companyName = "FromSoftware",
                yearFrom = 2020,
                yearTo = 2024,
                minRating = 80
            )
        )

        val body = interceptor.requests.first { it.url.encodedPath == "/v4/games" }.bodyText()
        assertTrue(
            body.contains(
                """where game_type = (0,8,9,10) & version_parent = null & platforms = (6,167) & genres = (12) & platforms.name ~ "PC" & genres.name ~ "RPG" & involved_companies.company.name ~ "FromSoftware" & first_release_date >= 1577836800 & first_release_date <= 1735689599 & total_rating >= 80 & (themes = null | themes != (42));"""
            )
        )
        assertEquals(setOf(1L, 4L), response.results.map { it.id }.toSet())
        assertTrue(response.results.none { it.id == 2L || it.id == 3L })
    }

    @Test
    fun filterOnlySearchPaginatesWithApicalypseFilters() = runBlocking {
        val page1 = """
            [
              { "id": 1, "name": "Game One", "game_type": 0, "total_rating_count": 100 },
              { "id": 2, "name": "Game Two", "game_type": 8, "total_rating_count": 90 },
              { "id": 3, "name": "Game Three", "game_type": 9, "total_rating_count": 80 }
            ]
        """.trimIndent()
        val page2 = """
            [
              { "id": 4, "name": "Game Four", "game_type": 10, "total_rating_count": 70 }
            ]
        """.trimIndent()
        val interceptor = RecordingInterceptor { request ->
            when (request.url.encodedPath) {
                "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                "/v4/games" -> {
                    if (request.bodyText().contains("offset 2;")) 200 to page2 else 200 to page1
                }
                else -> 404 to "unexpected"
            }
        }
        val client = clientWith(interceptor)
        val filters = SearchFilters(
            platformIds = setOf(6),
            genreIds = setOf(12),
            yearFrom = 2020,
            minRating = 80
        )

        val first = client.search(
            query = "",
            limit = 2,
            offset = 0,
            sort = SearchSort.NEWEST,
            filters = filters
        )
        val second = client.search(
            query = "",
            limit = 2,
            offset = 2,
            sort = SearchSort.NEWEST,
            filters = filters
        )

        val gameRequests = interceptor.requests.filter { it.url.encodedPath == "/v4/games" }
        val firstBody = gameRequests[0].bodyText()
        assertFalse(firstBody.contains("search \""))
        assertTrue(
            firstBody.contains(
                "where game_type = (0,8,9,10) & version_parent = null & cover != null & first_release_date != null & platforms = (6) & genres = (12) & first_release_date >= 1577836800 & total_rating >= 80 & (themes = null | themes != (42));"
            )
        )
        assertTrue(firstBody.contains("sort first_release_date desc;"))
        assertTrue(firstBody.contains("limit 3;"))
        assertTrue(firstBody.contains("offset 0;"))

        assertEquals(listOf(1L, 2L), first.results.map { it.id })
        assertTrue(first.hasMore)
        assertEquals(2, first.nextOffset)

        assertTrue(gameRequests[1].bodyText().contains("offset 2;"))
        assertEquals(listOf(4L), second.results.map { it.id })
        assertFalse(second.hasMore)
        assertEquals(4, second.nextOffset)
    }

    @Test
    fun browseTopRatedPaginatesWithMainGameWhereClause() = runBlocking {
        val page1 = """
            [
              { "id": 1, "name": "Top One", "game_type": 0, "total_rating": 90 },
              { "id": 2, "name": "Top Two", "game_type": 0, "total_rating": 85 },
              { "id": 3, "name": "Top DLC", "game_type": 1, "total_rating": 80 }
            ]
        """.trimIndent()
        val page2 = """
            [
              { "id": 4, "name": "Top Remake", "game_type": 8, "total_rating": 70 }
            ]
        """.trimIndent()
        val interceptor = RecordingInterceptor { request ->
            when (request.url.encodedPath) {
                "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                "/v4/games" -> {
                    if (request.bodyText().contains("offset 2;")) 200 to page2 else 200 to page1
                }
                else -> 404 to "unexpected"
            }
        }
        val client = clientWith(interceptor)

        val first = client.browse(
            section = HomeSection.TOP_RATED,
            limit = 2,
            offset = 0,
            sort = BrowseSort.POPULAR
        )
        val second = client.browse(
            section = HomeSection.TOP_RATED,
            limit = 2,
            offset = 2,
            sort = BrowseSort.POPULAR
        )

        val gameRequests = interceptor.requests.filter { it.url.encodedPath == "/v4/games" }
        val firstBody = gameRequests[0].bodyText()
        assertTrue(
            firstBody.contains(
                "where game_type = (0,8,9,10) & version_parent = null & cover != null & total_rating != null & total_rating_count >= 100 & (themes = null | themes != (42));"
            )
        )
        assertTrue(firstBody.contains("sort total_rating desc;"))
        assertTrue(firstBody.contains("limit 3;"))
        assertTrue(firstBody.contains("offset 0;"))
        assertTrue(firstBody.contains("cover.image_id"))

        assertEquals(listOf(1L, 2L), first.results.map { it.id })
        assertTrue(first.hasMore)
        assertEquals(2, first.nextOffset)

        assertTrue(gameRequests[1].bodyText().contains("offset 2;"))
        assertEquals(listOf(4L), second.results.map { it.id })
        assertFalse(second.hasMore)
        assertEquals(4, second.nextOffset)
    }

    @Test
    fun browseAppliesSectionAndSortClausesAcrossAllSections() = runBlocking {
        val interceptor = RecordingInterceptor { request ->
            when (request.url.encodedPath) {
                "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                "/v4/games" -> 200 to "[]"
                else -> 404 to "unexpected"
            }
        }
        val client = clientWith(interceptor)

        client.browse(section = HomeSection.TOP_RATED, limit = 5, offset = 0)
        val topBody = interceptor.requests.last().bodyText()
        assertTrue(
            topBody.contains(
                "where game_type = (0,8,9,10) & version_parent = null & cover != null & total_rating != null & total_rating_count >= 100 & (themes = null | themes != (42));"
            )
        )
        assertTrue(topBody.contains("sort total_rating desc;"))

        client.browse(section = HomeSection.MOST_ANTICIPATED, limit = 5, offset = 0)
        val anticipatedBody = interceptor.requests.last().bodyText()
        val nowSec = 1_000_000_000L
        val horizon = nowSec + 730L * 86_400L
        assertTrue(
            anticipatedBody.contains(
                "where game_type = (0,8,9,10) & version_parent = null & cover != null & first_release_date > $nowSec & first_release_date <= $horizon & hypes != null & (themes = null | themes != (42));"
            )
        )
        assertTrue(anticipatedBody.contains("sort hypes desc;"))

        client.browse(section = null, sort = BrowseSort.RATING, limit = 5, offset = 0)
        val ratingBody = interceptor.requests.last().bodyText()
        assertTrue(
            ratingBody.contains(
                "where game_type = (0,8,9,10) & version_parent = null & cover != null & total_rating != null & total_rating_count >= 10 & (themes = null | themes != (42));"
            )
        )
        assertTrue(ratingBody.contains("sort total_rating desc;"))

        client.browse(section = null, sort = BrowseSort.NEWEST, limit = 5, offset = 0)
        val newestBody = interceptor.requests.last().bodyText()
        assertTrue(
            newestBody.contains(
                "where game_type = (0,8,9,10) & version_parent = null & cover != null & first_release_date != null & (themes = null | themes != (42));"
            )
        )
        assertTrue(newestBody.contains("sort first_release_date desc;"))
    }

    @Test
    fun browseTrendingCachesHydratedPoolAcrossPages() = runBlocking {
        val popularJson = """
            [
              {
                "name": "popular_ids",
                "result": [
                  { "game_id": 2, "value": 30.0 },
                  { "game_id": 1, "value": 20.0 },
                  { "game_id": 3, "value": 10.0 }
                ]
              }
            ]
        """.trimIndent()
        val hydrateJson = """
            [
              { "id": 1, "name": "Game One", "game_type": 0, "cover": { "image_id": "co1" } },
              { "id": 2, "name": "Game Two", "game_type": 0, "cover": { "image_id": "co2" } },
              { "id": 3, "name": "Game Three", "game_type": 0, "cover": { "image_id": "co3" } }
            ]
        """.trimIndent()
        val interceptor = RecordingInterceptor { request ->
            when (request.url.encodedPath) {
                "/oauth2/token" -> 200 to loadFixture("twitch_token_response.json")
                "/v4/multiquery" -> 200 to popularJson
                "/v4/games" -> 200 to hydrateJson
                else -> 404 to "unexpected"
            }
        }
        val client = clientWith(interceptor)

        val page1 = client.browse(
            section = HomeSection.TRENDING,
            limit = 2,
            offset = 0,
            includeNsfw = false
        )
        val page2 = client.browse(
            section = HomeSection.TRENDING,
            limit = 2,
            offset = 2,
            includeNsfw = false
        )

        assertEquals(listOf(2L, 1L), page1.results.map { it.id })
        assertTrue(page1.hasMore)
        assertEquals(2, page1.nextOffset)
        assertEquals(3, page1.total)

        assertEquals(listOf(3L), page2.results.map { it.id })
        assertFalse(page2.hasMore)
        assertEquals(3, page2.nextOffset)
        assertEquals(3, page2.total)

        assertEquals(
            1,
            interceptor.requests.count { it.url.encodedPath == "/v4/multiquery" }
        )
        assertEquals(
            1,
            interceptor.requests.count { it.url.encodedPath == "/v4/games" }
        )
    }

    @Test
    fun concurrentUnauthorizedResponsesDeduplicateTokenRefresh() = runBlocking {
        val tokenCalls = AtomicInteger(0)
        val staleRequestsArrived = CountDownLatch(2)
        val interceptor = RecordingInterceptor { request ->
            when (request.url.encodedPath) {
                "/oauth2/token" -> {
                    tokenCalls.incrementAndGet()
                    200 to """{"access_token":"fresh-token","expires_in":3600}"""
                }
                "/v4/games" -> {
                    if (request.header("Authorization") == "Bearer stale-token") {
                        staleRequestsArrived.countDown()
                        staleRequestsArrived.await(5, TimeUnit.SECONDS)
                        401 to """{"message":"invalid bearer token"}"""
                    } else {
                        200 to loadFixture("direct_igdb_search.json")
                    }
                }
                else -> 404 to "unexpected"
            }
        }
        val cache = InMemoryTwitchTokenCache()
        cache.saveToken(
            TwitchAccessToken("stale-token", expiresAtEpochSeconds = 9_999_999_999L)
        )
        val client = clientWith(interceptor, tokenCache = cache)

        val results = coroutineScope {
            listOf(
                async(Dispatchers.IO) { client.search("Elden Ring") },
                async(Dispatchers.IO) { client.search("Elden Ring") }
            ).awaitAll()
        }

        assertTrue(results.all { it.results.size == 2 })
        assertEquals(1, tokenCalls.get())
        assertEquals("fresh-token", cache.getToken()?.accessToken)
    }

    private fun clientWith(
        interceptor: RecordingInterceptor,
        tokenCache: TwitchTokenCache = InMemoryTwitchTokenCache(),
        now: Long = 1_000_000_000L
    ): DirectIgdbClient = DirectIgdbClient(
        clientId = "test-client-id",
        clientSecret = "test-client-secret",
        tokenCache = tokenCache,
        httpClient = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .build(),
        nowEpochSeconds = { now }
    )

    private fun loadFixture(name: String): String {
        val stream = requireNotNull(
            javaClass.classLoader?.getResourceAsStream("fixtures/$name")
        ) { "Missing test fixture: $name" }
        return stream.bufferedReader().use { it.readText() }
    }

    private fun Request.bodyText(): String {
        val body = requireNotNull(body) { "Request has no body" }
        val buffer = Buffer()
        body.writeTo(buffer)
        return buffer.readUtf8()
    }

    private class RecordingInterceptor(
        private val responseProvider: (Request) -> Pair<Int, String>
    ) : Interceptor {
        val requests: MutableList<Request> = Collections.synchronizedList(mutableListOf())

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            requests += request
            val (code, body) = responseProvider(request)
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code in 200..299) "OK" else "Error")
                .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
                .build()
        }
    }
}
