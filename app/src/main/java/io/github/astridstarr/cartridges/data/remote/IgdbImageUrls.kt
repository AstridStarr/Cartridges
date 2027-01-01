// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.remote

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Builders for IGDB image CDN URLs exposed through the Tier 1 proxy and BYOK
 * IGDB responses.
 *
 * IGDB serves images from a fixed CDN path using the image identifier returned
 * by the API, e.g. `t_cover_big/co4jni.jpg`.
 */
object IgdbImageUrls {
    private const val BASE_URL = "https://images.igdb.com/igdb/image/upload"
    private val VALID_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,120}(\\.[A-Za-z0-9]{1,8})?$")
    private val VALID_SIZE_REGEX = Regex("^[A-Za-z0-9_-]{1,32}$")

    const val COVER_SMALL_SIZE = "t_cover_small"
    const val COVER_BIG_SIZE = "t_cover_big"
    const val SCREENSHOT_MED_SIZE = "t_screenshot_med"
    const val SCREENSHOT_BIG_SIZE = "t_screenshot_big"

    /**
     * Builds a full HTTPS IGDB image URL from an image id or an already-absolute
     * HTTP(S) URL (upgrading `http://` to `https://`). Returns null for blank,
     * malformed, or non-HTTP(S) URI schemes (such as `file://` or `content://`).
     */
    fun url(imageId: String?, size: String = COVER_BIG_SIZE): String? {
        val raw = imageId?.trim().orEmpty()
        if (raw.isEmpty() || raw.any { it.isWhitespace() || it.isISOControl() }) return null
        if (raw.startsWith("https://", ignoreCase = true)) {
            val parsed = raw.toHttpUrlOrNull() ?: return null
            return raw.takeIf { parsed.isHttps }
        }
        if (raw.startsWith("http://", ignoreCase = true)) {
            val upgraded = "https://" + raw.substring("http://".length)
            val parsed = upgraded.toHttpUrlOrNull() ?: return null
            return upgraded.takeIf { parsed.isHttps }
        }
        if (raw.contains("://") || raw.contains("..")) return null

        val normalizedSize = size.trim().trim('/').takeIf { VALID_SIZE_REGEX.matches(it) }
            ?: COVER_BIG_SIZE
        val candidate = raw.trimStart('/')
        if (!VALID_ID_REGEX.matches(candidate)) return null
        val fileName = if (candidate.endsWith(".jpg", ignoreCase = true)) {
            candidate
        } else {
            "$candidate.jpg"
        }
        return "$BASE_URL/$normalizedSize/$fileName"
    }

    fun coverUrl(imageId: String?, size: String = COVER_BIG_SIZE): String? = url(imageId, size)

    fun screenshotUrl(
        imageId: String?,
        size: String = SCREENSHOT_BIG_SIZE
    ): String? = url(imageId, size)

    fun artworkUrl(
        imageId: String?,
        size: String = SCREENSHOT_BIG_SIZE
    ): String? = url(imageId, size)
}
