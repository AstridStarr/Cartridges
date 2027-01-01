// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.remote

import io.github.astridstarr.cartridges.domain.model.GameVideo
import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private val RELEASE_YEAR_REGEX = Regex("""\b(\d{4})\b""")

internal fun mapIgdbTimeToBeat(
    hastilySeconds: Int?,
    normallySeconds: Int?,
    completelySeconds: Int?,
    count: Int?
): IgdbTimeToBeat? {
    val result = IgdbTimeToBeat(
        hastilySeconds = hastilySeconds?.takeIf { it > 0 },
        normallySeconds = normallySeconds?.takeIf { it > 0 },
        completelySeconds = completelySeconds?.takeIf { it > 0 },
        count = count?.takeIf { it > 0 }
    )
    return result.takeIf { it.hasAnyEstimate }
}

internal fun mapIgdbRelatedGame(
    id: Long,
    name: String,
    coverImageId: String?,
    firstReleaseDate: Long?,
    relation: String
): RelatedGameRef? {
    if (id <= 0L) return null
    val normalizedName = name.trim()
    if (normalizedName.isEmpty()) return null
    val normalizedRelation = relation.trim().lowercase()
    if (normalizedRelation.isEmpty()) return null
    return RelatedGameRef(
        id = id,
        name = normalizedName,
        coverImageId = coverImageId?.trim()?.takeIf { it.isNotEmpty() },
        firstReleaseDateEpochSec = firstReleaseDate,
        relation = normalizedRelation
    )
}

internal fun mapIgdbVideos(rawVideos: List<Pair<String?, String?>>): List<GameVideo> =
    rawVideos.mapNotNull { (name, videoId) ->
        val code = videoId?.trim()?.takeIf { GameVideo.isValidVideoId(it) } ?: return@mapNotNull null
        GameVideo(
            name = name?.trim()?.takeIf { it.isNotEmpty() } ?: "Trailer",
            videoId = code
        )
    }.distinctBy { it.videoId }
        .sortedBy { videoSortPriority(it.name) }
        .take(8)

private fun videoSortPriority(name: String): Int {
    val normalized = name.trim().lowercase()
    return when {
        normalized.contains("launch trailer") -> 0
        normalized.contains("official trailer") -> 1
        normalized.contains("gameplay trailer") -> 2
        normalized.contains("trailer") -> 3
        normalized.contains("teaser") -> 4
        else -> 5
    }
}

internal fun resolveIgdbReleaseYear(
    explicitYear: Int?,
    releaseDate: String?,
    firstReleaseDate: Long?
): Int? {
    explicitYear?.let { return it }
    releaseDate?.trim()?.let { raw ->
        raw.take(4).toIntOrNull()?.let { return it }
        RELEASE_YEAR_REGEX.find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
    }
    val epochSeconds = firstReleaseDate ?: return null
    return Instant.ofEpochSecond(epochSeconds).atZone(ZoneOffset.UTC).year
}

internal fun resolveIgdbReleaseDateEpochSec(
    firstReleaseDate: Long?,
    releaseDate: String?
): Long? {
    firstReleaseDate?.let { return it }
    val raw = releaseDate?.trim().orEmpty()
    if (raw.length >= 10) {
        runCatching {
            LocalDate.parse(raw.substring(0, 10)).atStartOfDay(ZoneOffset.UTC).toEpochSecond()
        }.getOrNull()?.let { return it }
    }
    return null
}
