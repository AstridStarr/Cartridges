// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.remote

import io.github.astridstarr.cartridges.domain.model.ProtonDbTier
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Parsed ProtonDB summary for a Steam app.
 */
data class ProtonDbSummary(
    val steamAppId: Int,
    val tier: ProtonDbTier,
    val bestReportedTier: ProtonDbTier? = null,
    val confidence: String? = null,
    val score: Float? = null,
    val totalReports: Int? = null
)

/**
 * Best-effort HTTP client for the public ProtonDB summary endpoint:
 *
 * `GET https://www.protondb.com/api/v1/reports/summaries/<steamAppId>.json`
 *
 * Enrichment failures are never fatal to library flows: HTTP 404, non-success
 * status codes, network errors, empty bodies, and malformed payloads all
 * resolve to `null`.
 */
class ProtonDbClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val json: Json = defaultJson
) {
    /** Fetches the parsed ProtonDB summary, or null when unavailable. */
    suspend fun getSummary(steamAppId: Int): ProtonDbSummary? {
        require(steamAppId > 0) { "Steam app id must be positive" }
        val url = endpointUrl(steamAppId) ?: return null
        val body = executeGet(url) ?: return null
        val element = parseJson(body) ?: return null
        return parseSummaryResponse(element, steamAppId)
    }

    /** Convenience lookup returning only the reported compatibility tier. */
    suspend fun getTier(steamAppId: Int): ProtonDbTier? =
        getSummary(steamAppId)?.tier

    internal fun parseSummaryResponse(
        element: JsonElement,
        steamAppId: Int
    ): ProtonDbSummary? {
        val root = element as? JsonObject ?: return null
        val summary = (root["summary"] as? JsonObject) ?: root
        val tierRaw = summary.stringValue("tier")
            ?: summary.stringValue("reportedTier")
        val bestReportedRaw = summary.stringValue("bestReportedTier")
            ?: summary.stringValue("best_reported_tier")
        val tier = ProtonDbTier.fromApiValue(tierRaw)
            ?: ProtonDbTier.fromApiValue(bestReportedRaw)
            ?: return null

        return ProtonDbSummary(
            steamAppId = steamAppId,
            tier = tier,
            bestReportedTier = ProtonDbTier.fromApiValue(bestReportedRaw),
            confidence = summary.stringValue("confidence"),
            score = (summary["score"] ?: summary["protonScore"])?.floatValue(),
            totalReports = (summary["total"]
                ?: summary["totalReports"]
                ?: summary["reports"])?.intValue()
        )
    }

    private fun endpointUrl(steamAppId: Int): HttpUrl? {
        val parsedBase = baseUrl.trim().trimEnd('/').toHttpUrlOrNull() ?: return null
        return parsedBase.newBuilder()
            .addPathSegment("api")
            .addPathSegment("v1")
            .addPathSegment("reports")
            .addPathSegment("summaries")
            .addPathSegment("$steamAppId.json")
            .build()
    }

    private suspend fun executeGet(url: HttpUrl): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()
        try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body?.readBoundedUtf8(MAX_RESPONSE_BYTES)?.takeIf { it.isNotBlank() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            null
        }
    }

    private fun parseJson(body: String): JsonElement? = try {
        json.parseToJsonElement(body)
    } catch (e: SerializationException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://www.protondb.com"
        private const val MAX_RESPONSE_BYTES = 512L * 1024L

        val defaultJson: Json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            isLenient = true
            explicitNulls = false
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
    }
}
