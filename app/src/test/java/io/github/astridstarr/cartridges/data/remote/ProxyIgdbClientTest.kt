package io.github.astridstarr.cartridges.data.remote

import io.github.astridstarr.cartridges.domain.model.Game
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyIgdbClientTest {
    @Test
    fun searchBuildsExpectedRequestAndParsesRecordedFixture() = runBlocking {
        val interceptor = RecordingInterceptor {
            200 to loadFixture("proxy_search_response.json")
        }
        val client = clientWith(interceptor)

        val response = client.search("Elden Ring", limit = 20, offset = 0)

        val request = interceptor.requests.single()
        assertEquals("GET", request.method)
        assertEquals("/search", request.url.encodedPath)
        assertEquals("Elden Ring", request.url.queryParameter("q"))
        assertEquals("20", request.url.queryParameter("limit"))
        assertEquals("0", request.url.queryParameter("offset"))
        assertEquals("relevant", request.url.queryParameter("sort"))
        assertEquals("application/json", request.header("Accept"))

        assertEquals(2, response.results.size)
        assertEquals(2, response.total)
        assertEquals(20, response.limit)
        assertEquals(0, response.offset)

        val eldenRing = response.results[0]
        assertEquals(119133L, eldenRing.id)
        assertEquals("Elden Ring", eldenRing.name)
        assertEquals("co4jni", eldenRing.coverImageId)
        assertEquals("2022-02-25", eldenRing.releaseDate)
        assertEquals(1645747200L, eldenRing.firstReleaseDate)
        assertEquals(listOf("Role-playing (RPG)", "Adventure"), eldenRing.genres)
        assertEquals(
            listOf("PC (Microsoft Windows)", "PlayStation 5", "Xbox Series X|S"),
            eldenRing.platforms
        )
        assertEquals(94.5f, eldenRing.rating)
        assertEquals(95.0f, eldenRing.aggregatedRating)
        assertEquals(1245620, eldenRing.steamAppId)
        assertNotNull(eldenRing.summary)

        val darkSouls = response.results[1]
        assertEquals(1020L, darkSouls.id)
        assertEquals("co1f3q", darkSouls.cover?.imageId)
        assertEquals(374320, darkSouls.steamAppId)
    }

    @Test
    fun searchEncodesQueryParameters() = runBlocking {
        val interceptor = RecordingInterceptor { 200 to "[]" }
        val client = clientWith(interceptor)

        client.search("Half-Life: Alyx & Portal", limit = 5, offset = 10)

        val request = interceptor.requests.single()
        assertEquals("Half-Life: Alyx & Portal", request.url.queryParameter("q"))
        assertEquals("5", request.url.queryParameter("limit"))
        assertEquals("10", request.url.queryParameter("offset"))
    }

    @Test
    fun getGameBuildsExpectedRequestAndParsesRecordedFixture() = runBlocking {
        val interceptor = RecordingInterceptor {
            200 to loadFixture("proxy_game_detail.json")
        }
        val client = clientWith(interceptor)

        val game = client.getGame(119133L)

        val request = interceptor.requests.single()
        assertEquals("GET", request.method)
        assertEquals("/game/119133", request.url.encodedPath)

        assertNotNull(game)
        requireNotNull(game)
        assertEquals(119133L, game.id)
        assertEquals("Elden Ring", game.name)
        assertNotNull(game.summary)
        assertNotNull(game.storyline)
        assertEquals("co4jni", game.cover?.imageId)
        assertEquals(2, game.screenshots.size)
        assertEquals("sc1", game.screenshots[0].imageId)
        assertEquals(
            "https://images.igdb.com/igdb/image/upload/t_screenshot_big/sc2.jpg",
            game.screenshots[1].url
        )
        assertEquals("ar1", game.artworks.single().imageId)
        assertEquals("2022-02-25", game.releaseDate)
        assertEquals(1645747200L, game.firstReleaseDate)
        assertEquals(listOf("Role-playing (RPG)", "Adventure"), game.genres)
        assertEquals(listOf("PC (Microsoft Windows)", "PlayStation 5"), game.platforms)
        assertEquals(listOf("FromSoftware"), game.developers)
        assertEquals(listOf("Bandai Namco Entertainment", "FromSoftware"), game.publishers)
        assertEquals(94.5f, game.rating)
        assertEquals(95.0f, game.aggregatedRating)
        assertEquals(94.8f, game.totalRating)
        assertEquals(1245620, game.steamAppId)
        assertEquals("https://www.igdb.com/games/elden-ring", game.url)
    }

    @Test
    fun getGameReturnsNullOnNotFound() = runBlocking {
        val interceptor = RecordingInterceptor { 404 to """{"error":"not found"}""" }
        val client = clientWith(interceptor)

        val result = client.getGame(999999L)

        assertNull(result)
        assertEquals("/game/999999", interceptor.requests.single().url.encodedPath)
    }

    @Test
    fun searchThrowsProxyExceptionOnRateLimit() {
        val interceptor = RecordingInterceptor { 429 to """{"error":"rate limited"}""" }
        val client = clientWith(interceptor)

        val exception = assertThrows(ProxyIgdbException::class.java) {
            runBlocking { client.search("Elden Ring") }
        }
        assertEquals(429, exception.statusCode)
        assertTrue(exception.message.orEmpty().contains("429"))
    }

    @Test
    fun getGameThrowsProxyExceptionOnServerError() {
        val interceptor = RecordingInterceptor { 502 to "bad gateway" }
        val client = clientWith(interceptor)

        val exception = assertThrows(ProxyIgdbException::class.java) {
            runBlocking { client.getGame(119133L) }
        }
        assertEquals(502, exception.statusCode)
    }

    @Test
    fun malformedJsonThrowsProxyExceptionWithStatus() {
        val interceptor = RecordingInterceptor { 200 to "not-json" }
        val client = clientWith(interceptor)

        val exception = assertThrows(ProxyIgdbException::class.java) {
            runBlocking { client.search("Elden Ring") }
        }
        assertEquals(200, exception.statusCode)
        assertTrue(exception.message.orEmpty().contains("Malformed"))
    }

    @Test
    fun networkFailureIsWrappedAsProxyException() {
        val interceptor = RecordingInterceptor { throw IOException("connection reset") }
        val client = clientWith(interceptor)

        val exception = assertThrows(ProxyIgdbException::class.java) {
            runBlocking { client.search("Elden Ring") }
        }
        assertNull(exception.statusCode)
        assertTrue(exception.cause is IOException)
    }

    @Test
    fun searchAcceptsRawArrayAndAlternateWrapperKeys() = runBlocking {
        val arrayClient = clientWith(
            RecordingInterceptor { 200 to """[{"id":1,"name":"Hades","cover":"co1"}]""" }
        )
        val arrayResponse = arrayClient.search("Hades")
        assertEquals(1, arrayResponse.results.size)
        assertEquals("co1", arrayResponse.results.single().cover?.imageId)

        val wrappedClient = clientWith(
            RecordingInterceptor {
                200 to """{"games":[{"id":2,"name":"Bastion"}],"count":1,"limit":10}"""
            }
        )
        val wrappedResponse = wrappedClient.search("Bastion")
        assertEquals(1, wrappedResponse.results.size)
        assertEquals("Bastion", wrappedResponse.results.single().name)
        assertEquals(1, wrappedResponse.total)
        assertEquals(10, wrappedResponse.limit)
    }

    @Test
    fun getGameUnwrapsWrappedDetailResponse() = runBlocking {
        val fixture = loadFixture("proxy_game_detail.json")
        val client = clientWith(
            RecordingInterceptor { 200 to """{"game":$fixture}""" }
        )

        val game = client.getGame(119133L)

        assertNotNull(game)
        assertEquals("Elden Ring", game?.name)
    }

    @Test
    fun imageUrlBuildersProduceExpectedCdnUrls() {
        assertEquals(
            "https://images.igdb.com/igdb/image/upload/t_cover_big/co4jni.jpg",
            IgdbImageUrls.coverUrl("co4jni")
        )
        assertEquals(
            "https://images.igdb.com/igdb/image/upload/t_cover_big/co4jni.jpg",
            IgdbImageUrls.coverUrl("co4jni.jpg")
        )
        assertEquals(
            "https://images.igdb.com/igdb/image/upload/t_screenshot_big/sc1.jpg",
            IgdbImageUrls.screenshotUrl("sc1")
        )
        assertEquals(
            "https://images.igdb.com/igdb/image/upload/t_1080p/ar1.jpg",
            IgdbImageUrls.artworkUrl(" ar1 ", size = "t_1080p")
        )
        assertEquals(
            "https://images.igdb.com/igdb/image/upload/t_cover_big/co4jni.jpg",
            IgdbImageUrls.url("co4jni")
        )
        assertEquals(
            "https://images.igdb.com/igdb/image/upload/t_cover_big/co4jni.jpg",
            IgdbImageUrls.url("co4jni", size = "  ")
        )
        assertEquals(
            "https://cdn.example.com/cover.jpg",
            IgdbImageUrls.coverUrl("https://cdn.example.com/cover.jpg")
        )
        assertNull(IgdbImageUrls.coverUrl(null))
        assertNull(IgdbImageUrls.coverUrl("   "))
    }

    @Test
    fun detailDtoMapsToDomainGame() = runBlocking {
        val client = clientWith(
            RecordingInterceptor { 200 to loadFixture("proxy_game_detail.json") }
        )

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
        assertEquals(listOf("Bandai Namco Entertainment", "FromSoftware"), game.publishers)
        assertEquals(94.5f, game.igdbRating)
        assertTrue(game.summary.orEmpty().startsWith("A fantasy action-RPG"))
    }

    @Test
    fun searchResultDtoDerivesReleaseYearFromEpochWhenDateMissing() = runBlocking {
        val client = clientWith(
            RecordingInterceptor { 200 to loadFixture("proxy_search_response.json") }
        )

        val darkSouls = client.search("Dark Souls").results[1].toGame()

        assertEquals(Game.igdbUnifiedId(1020L), darkSouls.id)
        assertEquals(2016, darkSouls.releaseYear)
        assertEquals(
            "https://images.igdb.com/igdb/image/upload/t_cover_big/co1f3q.jpg",
            darkSouls.coverUrl
        )
    }

    @Test
    fun liveWorkerGameDetailParsesInvolvedCompaniesTimeToBeatRelatedAndSimilar() = runBlocking {
        val workerJson = """
            {
              "id": 119133,
              "name": "Elden Ring",
              "summary": "Action RPG",
              "cover": { "image_id": "co4jni" },
              "first_release_date": 1645747200,
              "genres": [{ "id": 12, "name": "Role-playing (RPG)" }],
              "platforms": [{ "id": 6, "name": "PC (Microsoft Windows)", "abbreviation": "PC" }],
              "involved_companies": [
                { "company": { "id": 1, "name": "FromSoftware" }, "developer": true, "publisher": false },
                { "company": { "id": 2, "name": "Bandai Namco Entertainment" }, "developer": false, "publisher": true }
              ],
              "steam_app_id": 1245620,
              "time_to_beat": { "hastily": 180000, "normally": 360000, "completely": 540000, "count": 25 },
              "related_games": [
                {
                  "id": 250001,
                  "name": "Shadow of the Erdtree",
                  "cover_image_id": "co8abc",
                  "first_release_date": 1718928000,
                  "relation": "expansion"
                }
              ],
              "similar_games": [
                {
                  "id": 11133,
                  "name": "Dark Souls III",
                  "cover_image_id": "co1vcf",
                  "first_release_date": 1458777600,
                  "relation": "similar"
                }
              ]
            }
        """.trimIndent()
        val client = clientWith(RecordingInterceptor { 200 to workerJson })

        val game = requireNotNull(client.getGame(119133L)).toGame()

        assertEquals(listOf("FromSoftware"), game.developers)
        assertEquals(listOf("Bandai Namco Entertainment"), game.publishers)
        assertEquals(1245620, game.steamAppId)
        assertEquals(180000, game.timeToBeat?.hastilySeconds)
        assertEquals(360000, game.timeToBeat?.normallySeconds)
        assertEquals(540000, game.timeToBeat?.completelySeconds)
        assertEquals(25, game.timeToBeat?.count)
        assertEquals(1, game.relatedGames.size)
        assertEquals("Shadow of the Erdtree", game.relatedGames.single().name)
        assertEquals("expansion", game.relatedGames.single().relation)
        assertEquals(1, game.similarGames.size)
        assertEquals("Dark Souls III", game.similarGames.single().name)
        assertEquals("similar", game.similarGames.single().relation)
    }

    @Test
    fun fetchHomeDiscoveryRequestsHomeEndpointAndMapsSections() = runBlocking {
        val homeJson = """
            {
              "trending": [{ "id": 1, "name": "Trending One", "cover": { "image_id": "co1" }, "first_release_date": 1700000000 }],
              "top_rated": [{ "id": 5, "name": "Top One", "cover": { "image_id": "co5" } }],
              "most_anticipated": [{ "id": 3, "name": "Hype One", "cover": { "image_id": "co3" } }],
              "generated_at": 1735000000
            }
        """.trimIndent()
        val interceptor = RecordingInterceptor { 200 to homeJson }
        val client = clientWith(interceptor)

        val feed = client.fetchHomeDiscovery(limit = 12)

        val request = interceptor.requests.single()
        assertEquals("/home", request.url.encodedPath)
        assertEquals("12", request.url.queryParameter("limit"))
        assertEquals("0", request.url.queryParameter("nsfw"))
        assertEquals("Trending One", feed.trending.single().name)
        assertEquals("co1", feed.trending.single().coverImageId)
        assertEquals("Top One", feed.topRated.single().name)
        assertEquals("Hype One", feed.mostAnticipated.single().name)
        assertEquals(1735000000L, feed.generatedAtEpochSec)
    }

    private fun clientWith(interceptor: RecordingInterceptor): ProxyIgdbClient =
        ProxyIgdbClient(
            baseUrl = "https://cartridges-igdb-proxy.cartridges.workers.dev/",
            httpClient = OkHttpClient.Builder()
                .addInterceptor(interceptor)
                .build()
        )

    private fun loadFixture(name: String): String {
        val stream = requireNotNull(
            javaClass.classLoader?.getResourceAsStream("fixtures/$name")
        ) { "Missing test fixture: $name" }
        return stream.bufferedReader().use { it.readText() }
    }

    private class RecordingInterceptor(
        private val responseProvider: (Request) -> Pair<Int, String>
    ) : Interceptor {
        val requests = mutableListOf<Request>()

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
