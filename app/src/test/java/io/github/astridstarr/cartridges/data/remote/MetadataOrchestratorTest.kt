package io.github.astridstarr.cartridges.data.remote

import io.github.astridstarr.cartridges.data.preferences.AppSettings
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.MetadataProviderMode
import io.github.astridstarr.cartridges.domain.model.MetadataSource
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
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

class MetadataOrchestratorTest {
    @Test
    fun defaultProxySearchAttributesSourceAndForwardsParams(): Unit = runBlocking {
        val harness = harness { request ->
            when {
                request.isDefaultProxy("/search") ->
                    200 to loadFixture("proxy_search_response.json")

                else -> 404 to "unexpected"
            }
        }

        val result = harness.orchestrator.search("Elden Ring")

        assertEquals(MetadataSource.DEFAULT_PROXY, result.source)
        assertEquals(2, result.games.size)
        assertEquals("Elden Ring", result.games[0].title)
        assertEquals(1245620, result.games[0].steamAppId)

        val request = harness.interceptor.requests.single()
        assertEquals("cartridges-igdb-proxy.cartridges.workers.dev", request.url.host)
        assertEquals("/search", request.url.encodedPath)
        assertEquals("Elden Ring", request.url.queryParameter("q"))
        assertEquals("20", request.url.queryParameter("limit"))
        assertEquals("0", request.url.queryParameter("offset"))
    }

    @Test
    fun defaultProxySearchFailureThrowsOrchestratorException() {
        val harness = harness { request ->
            when {
                request.isDefaultProxy("/search") -> 502 to "bad gateway"
                else -> 404 to "unexpected"
            }
        }

        val exception = assertThrows(MetadataOrchestratorException::class.java) {
            runBlocking { harness.orchestrator.search("Elden Ring") }
        }

        assertEquals(listOf(MetadataSource.DEFAULT_PROXY), exception.failures.map { it.source })
        assertEquals(502, (exception.failures.single().cause as ProxyIgdbException).statusCode)
        assertEquals(1, harness.interceptor.requests.size)
    }

    @Test
    fun defaultProxyHomeDiscoveryFetchesAndMapsFeed(): Unit = runBlocking {
        val harness = harness { request ->
            when {
                request.isDefaultProxy("/home") -> 200 to """
                    {
                      "trending": [{"id": 119133, "name": "Elden Ring", "cover": {"image_id": "co4jni"}}],
                      "top_rated": [],
                      "most_anticipated": [],
                      "generated_at": 1700000000
                    }
                """.trimIndent()
                else -> 404 to "unexpected"
            }
        }

        val feed = harness.orchestrator.fetchHomeDiscovery(limit = 15)

        assertEquals(1, feed.trending.size)
        assertEquals("Elden Ring", feed.trending.single().name)
        assertEquals("co4jni", feed.trending.single().coverImageId)
        assertEquals(1700000000L, feed.generatedAtEpochSec)
    }

    @Test
    fun directIgdbSearchExchangesTokenAndAttributesSource(): Unit = runBlocking {
        val harness = directHarness { request ->
            when {
                request.isTwitchToken() -> 200 to loadFixture("twitch_token_response.json")
                request.isIgdb("/v4/games") -> 200 to loadFixture("direct_igdb_search.json")
                else -> 404 to "unexpected"
            }
        }

        val result = harness.orchestrator.search("Elden Ring")

        assertEquals(MetadataSource.BYOK_IGDB, result.source)
        assertEquals(2, result.games.size)
        assertEquals(Game.igdbUnifiedId(119133L), result.games[0].id)
        assertEquals(1245620, result.games[0].steamAppId)

        assertEquals(2, harness.interceptor.requests.size)
        assertTrue(harness.interceptor.requests[0].isTwitchToken())
        val gamesRequest = harness.interceptor.requests[1]
        assertTrue(gamesRequest.isIgdb("/v4/games"))
        assertEquals("test-client-id", gamesRequest.header("Client-ID"))
        assertEquals("Bearer test-token-123", gamesRequest.header("Authorization"))
    }

    @Test
    fun directIgdbSearchReusesCachedTwitchToken(): Unit = runBlocking {
        val harness = directHarness { request ->
            when {
                request.isTwitchToken() -> 200 to loadFixture("twitch_token_response.json")
                request.isIgdb("/v4/games") -> 200 to loadFixture("direct_igdb_search.json")
                else -> 404 to "unexpected"
            }
        }

        harness.orchestrator.search("Elden Ring")
        harness.orchestrator.search("Dark Souls")

        assertEquals(1, harness.interceptor.requests.count { it.isTwitchToken() })
        assertEquals(2, harness.interceptor.requests.count { it.isIgdb("/v4/games") })
    }

    @Test
    fun directIgdbTimeoutThrowsOrchestratorException() {
        val harness = directHarness { request ->
            when {
                request.isTwitchToken() -> 200 to loadFixture("twitch_token_response.json")
                request.isIgdb("/v4/games") -> throw SocketTimeoutException("timeout")
                else -> 404 to "unexpected"
            }
        }

        val exception = assertThrows(MetadataOrchestratorException::class.java) {
            runBlocking { harness.orchestrator.search("Elden Ring") }
        }

        assertEquals(listOf(MetadataSource.BYOK_IGDB), exception.failures.map { it.source })
        assertTrue(exception.message.orEmpty().contains("timeout"))
    }

    @Test
    fun blankQueryReturnsEmptyWithoutNetworkRequest(): Unit = runBlocking {
        val cases = listOf(
            MetadataProviderMode.DEFAULT_PROXY to MetadataSource.DEFAULT_PROXY,
            MetadataProviderMode.CUSTOM_PROXY to MetadataSource.CUSTOM_PROXY,
            MetadataProviderMode.BYOK_IGDB to MetadataSource.BYOK_IGDB
        )

        cases.forEach { (mode, expectedSource) ->
            val harness = harness(
                settings = AppSettings(providerMode = mode)
            ) { _ -> 500 to "should not be called" }

            val result = harness.orchestrator.search("   ")

            assertTrue(result.games.isEmpty())
            assertEquals(expectedSource, result.source)
            assertTrue(harness.interceptor.requests.isEmpty())
        }
    }

    @Test
    fun searchValidatesPaginationArguments() {
        val harness = harness { _ -> 500 to "should not be called" }

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { harness.orchestrator.search("Elden Ring", limit = 0) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { harness.orchestrator.search("Elden Ring", offset = -1) }
        }
        assertTrue(harness.interceptor.requests.isEmpty())
    }

    @Test
    fun cancellationIsNotSwallowedAsProviderFailure() {
        val harness = harness { _ -> throw CancellationException("cancelled") }

        assertThrows(CancellationException::class.java) {
            runBlocking { harness.orchestrator.search("Elden Ring") }
        }
    }

    @Test
    fun defaultProxyGameDetailAttributesSource(): Unit = runBlocking {
        val harness = harness { request ->
            when {
                request.isDefaultProxy("/game/119133") ->
                    200 to loadFixture("proxy_game_detail.json")

                else -> 404 to "unexpected"
            }
        }

        val result = harness.orchestrator.getGame(119133L)

        assertNotNull(result)
        requireNotNull(result)
        assertEquals(MetadataSource.DEFAULT_PROXY, result.source)
        assertEquals(Game.igdbUnifiedId(119133L), result.game.id)
        assertEquals("Elden Ring", result.game.title)
        assertEquals(1245620, result.game.steamAppId)
    }

    @Test
    fun defaultProxyGameDetailNotFoundReturnsNull(): Unit = runBlocking {
        val harness = harness { request ->
            when {
                request.isDefaultProxy("/game/119133") -> 404 to "not found"
                else -> 404 to "unexpected"
            }
        }

        assertNull(harness.orchestrator.getGame(119133L))
    }

    @Test
    fun directIgdbGameDetailUsesMultiqueryAndByok(): Unit = runBlocking {
        val harness = directHarness { request ->
            when {
                request.isTwitchToken() -> 200 to loadFixture("twitch_token_response.json")
                request.isIgdb("/v4/multiquery") -> 200 to loadFixture("direct_igdb_game.json")
                else -> 404 to "unexpected"
            }
        }

        val result = harness.orchestrator.getGame(119133L)

        assertNotNull(result)
        requireNotNull(result)
        assertEquals(MetadataSource.BYOK_IGDB, result.source)
        assertEquals("Elden Ring", result.game.title)
        assertEquals(1245620, result.game.steamAppId)
    }

    @Test
    fun directIgdbMissingCredentialsThrowsOnSearchDetailAndHome() {
        val harness = harness(
            settings = AppSettings(providerMode = MetadataProviderMode.BYOK_IGDB)
        ) { _ -> 500 to "should not be called" }

        assertThrows(MetadataOrchestratorException::class.java) {
            runBlocking { harness.orchestrator.search("Elden Ring") }
        }
        assertThrows(MetadataOrchestratorException::class.java) {
            runBlocking { harness.orchestrator.getGame(119133L) }
        }
        assertThrows(MetadataOrchestratorException::class.java) {
            runBlocking { harness.orchestrator.fetchHomeDiscovery() }
        }
        assertTrue(harness.interceptor.requests.isEmpty())
    }

    @Test
    fun getGameFromDomainModelRequiresIgdbId(): Unit = runBlocking {
        val harness = harness { request ->
            when {
                request.isDefaultProxy("/game/119133") ->
                    200 to loadFixture("proxy_game_detail.json")
                else -> 404 to "unexpected"
            }
        }

        val igdbGame = harness.orchestrator.getGame(
            Game(id = Game.igdbUnifiedId(119133L), title = "Elden Ring", igdbId = 119133L)
        )
        assertNotNull(igdbGame)
        assertEquals(MetadataSource.DEFAULT_PROXY, igdbGame?.source)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                harness.orchestrator.getGame(Game(id = "orphan", title = "No ID"))
            }
        }
    }

    @Test
    fun invalidIdsAreRejectedBeforeNetworkCalls() {
        val harness = harness { _ -> 500 to "should not be called" }

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { harness.orchestrator.getGame(0L) }
        }
        assertTrue(harness.interceptor.requests.isEmpty())
    }

    @Test
    fun customProxyRoutesSearchBrowseHomeAndDetailThroughConfiguredHost(): Unit = runBlocking {
        val factoryUrls = mutableListOf<String>()
        val harness = harness(
            settings = AppSettings(
                providerMode = MetadataProviderMode.CUSTOM_PROXY,
                customProxyUrl = "  $CUSTOM_PROXY_BASE_URL///  "
            ),
            customProxyFactoryUrls = factoryUrls
        ) { request ->
            when (request.url.encodedPath) {
                "/search" -> 200 to loadFixture("proxy_search_response.json")
                "/browse" -> 200 to """
                    {
                      "results": [{ "id": 1, "name": "Hades" }],
                      "has_more": true,
                      "next_offset": 24
                    }
                """.trimIndent()
                "/home" -> 200 to """
                    {
                      "trending": [{ "id": 2, "name": "Bastion" }]
                    }
                """.trimIndent()
                "/game/119133" -> 200 to loadFixture("proxy_game_detail.json")
                else -> 404 to "unexpected"
            }
        }

        val search = harness.orchestrator.search("Elden Ring")
        assertEquals(MetadataSource.CUSTOM_PROXY, search.source)
        assertEquals("Elden Ring", search.games.first().title)

        val browse = harness.orchestrator.browse(limit = 24, offset = 0)
        assertEquals(MetadataSource.CUSTOM_PROXY, browse.source)
        assertEquals("Hades", browse.games.single().title)
        assertTrue(browse.hasMore)
        assertEquals(24, browse.nextOffset)

        val feed = harness.orchestrator.fetchHomeDiscovery(limit = 10)
        assertEquals("Bastion", feed.trending.single().name)

        val detail = harness.orchestrator.getGame(119133L)
        assertNotNull(detail)
        assertEquals(MetadataSource.CUSTOM_PROXY, detail?.source)
        assertEquals("Elden Ring", detail?.game?.title)

        assertTrue(harness.interceptor.requests.isNotEmpty())
        assertTrue(
            harness.interceptor.requests.all { it.url.host == CUSTOM_PROXY_HOST }
        )
        assertEquals(listOf(CUSTOM_PROXY_BASE_URL), factoryUrls)

        harness.orchestrator.search("Dark Souls")
        assertEquals(1, factoryUrls.size)

        harness.orchestrator.clearCachedClients()
        harness.orchestrator.search("Sekiro")
        assertEquals(2, factoryUrls.size)
    }

    @Test
    fun customProxyRejectsBlankAndInvalidUrlsWithoutNetworkRequest(): Unit = runBlocking {
        val invalidUrls = listOf(
            "",
            "   ",
            "http://example.com",
            "https://example.com?foo=bar",
            "https://example.com/#fragment",
            "https://user:pass@example.com",
            "ftp://example.com",
            "not a url"
        )

        invalidUrls.forEach { rawUrl ->
            val harness = harness(
                settings = AppSettings(
                    providerMode = MetadataProviderMode.CUSTOM_PROXY,
                    customProxyUrl = rawUrl
                )
            ) { _ -> 500 to "should not be called" }

            val calls: List<suspend () -> Unit> = listOf(
                { harness.orchestrator.search("Elden Ring") },
                { harness.orchestrator.browse() },
                { harness.orchestrator.fetchHomeDiscovery() },
                { harness.orchestrator.getGame(119133L) }
            )
            calls.forEach { call ->
                var failure: MetadataOrchestratorException? = null
                try {
                    call()
                } catch (e: MetadataOrchestratorException) {
                    failure = e
                }
                assertNotNull(failure)
                assertEquals(
                    listOf(MetadataSource.CUSTOM_PROXY),
                    failure?.failures?.map { it.source }
                )
            }
            assertTrue(harness.interceptor.requests.isEmpty())
        }
    }

    @Test
    fun clearCachedClientsForcesNewDirectClientCreation(): Unit = runBlocking {
        var factoryCalls = 0
        val interceptor = RecordingInterceptor { request ->
            when {
                request.isTwitchToken() -> 200 to loadFixture("twitch_token_response.json")
                request.isIgdb("/v4/games") -> 200 to loadFixture("direct_igdb_search.json")
                else -> 404 to "unexpected"
            }
        }
        val httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val orchestrator = MetadataOrchestrator(
            settingsProvider = {
                AppSettings(
                    providerMode = MetadataProviderMode.BYOK_IGDB,
                    byokTwitchClientId = "cid",
                    byokTwitchClientSecret = "csec"
                )
            },
            tokenCache = InMemoryTwitchTokenCache(),
            directIgdbClientFactory = { id, secret, cache ->
                factoryCalls++
                DirectIgdbClient(id, secret, cache, httpClient)
            }
        )

        orchestrator.search("Elden Ring")
        orchestrator.search("Dark Souls")
        assertEquals(1, factoryCalls)

        orchestrator.clearCachedClients()
        orchestrator.search("Sekiro")
        assertEquals(2, factoryCalls)
    }

    private fun harness(
        settings: AppSettings = AppSettings(),
        customProxyFactoryUrls: MutableList<String>? = null,
        router: (Request) -> Pair<Int, String>
    ): Harness {
        val interceptor = RecordingInterceptor(router)
        val httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val tokenCache = InMemoryTwitchTokenCache()
        val orchestrator = MetadataOrchestrator(
            settingsProvider = { settings },
            tokenCache = tokenCache,
            defaultProxyClient = ProxyIgdbClient(
                baseUrl = DEFAULT_PROXY_BASE_URL,
                httpClient = httpClient
            ),
            directIgdbClientFactory = { clientId, clientSecret, cache ->
                DirectIgdbClient(
                    clientId = clientId,
                    clientSecret = clientSecret,
                    tokenCache = cache,
                    httpClient = httpClient
                )
            },
            customProxyClientFactory = { baseUrl ->
                customProxyFactoryUrls?.add(baseUrl)
                ProxyIgdbClient(baseUrl = baseUrl, httpClient = httpClient)
            }
        )
        return Harness(orchestrator, interceptor)
    }

    private fun directHarness(
        router: (Request) -> Pair<Int, String>
    ): Harness = harness(
        settings = AppSettings(
            providerMode = MetadataProviderMode.BYOK_IGDB,
            byokTwitchClientId = "test-client-id",
            byokTwitchClientSecret = "test-client-secret"
        ),
        router = router
    )

    private fun Request.isDefaultProxy(path: String = ""): Boolean =
        url.host == "cartridges-igdb-proxy.cartridges.workers.dev" &&
            (path.isEmpty() || url.encodedPath == path)

    private fun Request.isTwitchToken(): Boolean =
        url.host == "id.twitch.tv" && url.encodedPath == "/oauth2/token"

    private fun Request.isIgdb(path: String): Boolean =
        url.host == "api.igdb.com" && url.encodedPath == path

    private fun loadFixture(name: String): String {
        val stream = requireNotNull(
            javaClass.classLoader?.getResourceAsStream("fixtures/$name")
        ) { "Missing test fixture: $name" }
        return stream.bufferedReader().use { it.readText() }
    }

    private data class Harness(
        val orchestrator: MetadataOrchestrator,
        val interceptor: RecordingInterceptor
    )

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

    companion object {
        private const val DEFAULT_PROXY_BASE_URL =
            "https://cartridges-igdb-proxy.cartridges.workers.dev"
        private const val CUSTOM_PROXY_HOST = "my-igdb-proxy.example.workers.dev"
        private const val CUSTOM_PROXY_BASE_URL = "https://$CUSTOM_PROXY_HOST"
    }
}
