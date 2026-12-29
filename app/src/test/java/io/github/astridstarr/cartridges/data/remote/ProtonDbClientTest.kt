package io.github.astridstarr.cartridges.data.remote

import io.github.astridstarr.cartridges.domain.model.ProtonDbTier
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
import org.junit.Test

class ProtonDbClientTest {
    @Test
    fun getSummaryBuildsExpectedRequestAndParsesFixture() = runBlocking {
        val interceptor = RecordingInterceptor {
            200 to loadFixture("proton_db_summary_elden_ring.json")
        }
        val client = clientWith(interceptor)

        val summary = client.getSummary(1245620)

        val request = interceptor.requests.single()
        assertEquals("GET", request.method)
        assertEquals("www.protondb.com", request.url.host)
        assertEquals(
            "/api/v1/reports/summaries/1245620.json",
            request.url.encodedPath
        )
        assertEquals("application/json", request.header("Accept"))

        assertNotNull(summary)
        requireNotNull(summary)
        assertEquals(1245620, summary.steamAppId)
        assertEquals(ProtonDbTier.GOLD, summary.tier)
        assertEquals(ProtonDbTier.PLATINUM, summary.bestReportedTier)
        assertEquals("strong", summary.confidence)
        assertEquals(0.89f, summary.score)
        assertEquals(342, summary.totalReports)
    }

    @Test
    fun getTierReturnsParsedTier() = runBlocking {
        val client = clientWith(
            RecordingInterceptor {
                200 to loadFixture("proton_db_summary_elden_ring.json")
            }
        )

        assertEquals(ProtonDbTier.GOLD, client.getTier(1245620))
    }

    @Test
    fun getSummaryFallsBackToBestReportedTierWhenTierMissingOrInvalid() = runBlocking {
        val client = clientWith(
            RecordingInterceptor {
                200 to """{"tier":"unknown","bestReportedTier":"platinum"}"""
            }
        )

        val summary = client.getSummary(42)

        assertNotNull(summary)
        assertEquals(ProtonDbTier.PLATINUM, summary?.tier)
        assertEquals(ProtonDbTier.PLATINUM, summary?.bestReportedTier)
        assertNull(summary?.confidence)
        assertNull(summary?.score)
        assertNull(summary?.totalReports)
    }

    @Test
    fun getSummaryReturnsNullOn404() = runBlocking {
        val client = clientWith(RecordingInterceptor { 404 to """{"error":"not found"}""" })

        assertNull(client.getSummary(999999999))
    }

    @Test
    fun getSummaryReturnsNullOnServerErrorOrRateLimit() = runBlocking {
        val serverError = clientWith(RecordingInterceptor { 502 to "bad gateway" })
        assertNull(serverError.getSummary(1245620))

        val rateLimited = clientWith(RecordingInterceptor { 429 to """{"error":"rate limited"}""" })
        assertNull(rateLimited.getSummary(1245620))
    }

    @Test
    fun getSummaryReturnsNullOnMalformedJson() = runBlocking {
        val notJson = clientWith(RecordingInterceptor { 200 to "not-json" })
        assertNull(notJson.getSummary(1245620))

        val badShape = clientWith(RecordingInterceptor { 200 to "[1,2,3]" })
        assertNull(badShape.getSummary(1245620))

        val missingTier = clientWith(RecordingInterceptor { 200 to """{"confidence":"strong"}""" })
        assertNull(missingTier.getSummary(1245620))

        val invalidTier = clientWith(RecordingInterceptor { 200 to """{"tier":"ultra"}""" })
        assertNull(invalidTier.getSummary(1245620))

        val emptyBody = clientWith(RecordingInterceptor { 200 to "   " })
        assertNull(emptyBody.getSummary(1245620))
    }

    @Test
    fun getSummaryReturnsNullOnNetworkFailure() = runBlocking {
        val client = clientWith(RecordingInterceptor { throw IOException("connection reset") })

        assertNull(client.getSummary(1245620))
    }

    @Test
    fun parseSummaryResponseAcceptsWrappedAndStringNumericValues() {
        val client = clientWith(RecordingInterceptor { 200 to "{}" })

        val summary = client.parseSummaryResponse(
            ProtonDbClient.defaultJson.parseToJsonElement(
                """
                {
                  "summary": {
                    "tier": " SILVER ",
                    "bestReportedTier": "gold",
                    "confidence": "moderate",
                    "score": "0.75",
                    "totalReports": "128"
                  }
                }
                """.trimIndent()
            ),
            777
        )

        assertNotNull(summary)
        assertEquals(ProtonDbTier.SILVER, summary?.tier)
        assertEquals(ProtonDbTier.GOLD, summary?.bestReportedTier)
        assertEquals(0.75f, summary?.score)
        assertEquals(128, summary?.totalReports)
    }

    @Test
    fun nonPositiveAppIdIsRejected() {
        val client = clientWith(RecordingInterceptor { 200 to "{}" })

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { client.getSummary(0) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { client.getTier(-5) }
        }
    }

    private fun clientWith(interceptor: RecordingInterceptor): ProtonDbClient =
        ProtonDbClient(
            baseUrl = "https://www.protondb.com/",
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
