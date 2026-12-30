// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.remote

import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.HomeDiscoveryFeed
import io.github.astridstarr.cartridges.domain.model.HomeGameRef
import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef

fun ProxyIgdbGameDto.toGame(): Game {
    val resolvedCover = IgdbImageUrls.coverUrl(coverImageId)
        ?: IgdbImageUrls.coverUrl(imageId)
        ?: IgdbImageUrls.coverUrl(cover?.imageId)
        ?: IgdbImageUrls.coverUrl(coverUrl)
        ?: IgdbImageUrls.coverUrl(cover?.url)

    val resolvedScreenshots = buildList {
        screenshots.forEach { image ->
            val built = IgdbImageUrls.screenshotUrl(image.imageId)
                ?: IgdbImageUrls.screenshotUrl(image.url)
            if (built != null) add(built)
        }
        artworks.forEach { image ->
            val built = IgdbImageUrls.artworkUrl(image.imageId)
                ?: IgdbImageUrls.artworkUrl(image.url)
            if (built != null) add(built)
        }
    }.distinct()

    val parsedVideos = mapIgdbVideos(videos.map { it.name to it.videoId })

    return Game(
        id = Game.igdbUnifiedId(id),
        title = name.trim().ifEmpty { "IGDB #$id" },
        igdbId = id,
        steamAppId = steamAppId,
        summary = summary?.trim()?.takeIf { it.isNotEmpty() }
            ?: storyline?.trim()?.takeIf { it.isNotEmpty() },
        coverUrl = resolvedCover,
        igdbUrl = normalizeHttpsUrl(url),
        screenshotUrls = resolvedScreenshots,
        videos = parsedVideos,
        releaseYear = resolveIgdbReleaseYear(year, releaseDate, firstReleaseDate),
        releaseDateEpochSec = resolveIgdbReleaseDateEpochSec(firstReleaseDate, releaseDate),
        genres = genres,
        platforms = platforms,
        developers = resolveDevelopers(),
        publishers = resolvePublishers(),
        igdbRating = rating ?: aggregatedRating ?: totalRating,
        timeToBeat = timeToBeat?.toDomain(),
        relatedGames = relatedGames.mapNotNull { it.toDomain() },
        similarGames = similarGames.mapNotNull { it.toDomain() }
    )
}

fun ProxyIgdbTimeToBeatDto.toDomain(): IgdbTimeToBeat? =
    mapIgdbTimeToBeat(hastily, normally, completely, count)

fun ProxyIgdbRelatedGameDto.toDomain(): RelatedGameRef? =
    mapIgdbRelatedGame(id, name, coverImageId, firstReleaseDate, relation)

fun ProxyIgdbGameDto.toHomeGameRef(): HomeGameRef? {
    if (id <= 0L) return null
    val normalizedName = name.trim()
    if (normalizedName.isEmpty()) return null
    return HomeGameRef(
        id = id,
        name = normalizedName,
        coverImageId = coverImageId
            ?: imageId
            ?: cover?.imageId
            ?: cover?.url,
        firstReleaseDateEpochSec = firstReleaseDate
    )
}

fun ProxyIgdbHomeResponse.toFeed(): HomeDiscoveryFeed = HomeDiscoveryFeed(
    trending = trending.mapNotNull { it.toHomeGameRef() },
    topRated = topRated.mapNotNull { it.toHomeGameRef() },
    mostAnticipated = mostAnticipated.mapNotNull { it.toHomeGameRef() },
    generatedAtEpochSec = generatedAt
)

fun ProxyIgdbHomeResponse.toHomeDiscoveryFeed(): HomeDiscoveryFeed = toFeed()

internal fun normalizeHttpsUrl(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it.isISOControl() }) return null
    val httpsPrefix = "https://"
    val httpPrefix = "http://"
    return when {
        trimmed.startsWith(httpsPrefix, ignoreCase = true) ->
            if (trimmed.length > httpsPrefix.length) {
                httpsPrefix + trimmed.substring(httpsPrefix.length)
            } else {
                null
            }

        trimmed.startsWith(httpPrefix, ignoreCase = true) ->
            if (trimmed.length > httpPrefix.length) {
                httpsPrefix + trimmed.substring(httpPrefix.length)
            } else {
                null
            }

        else -> null
    }
}

private fun ProxyIgdbGameDto.resolveDevelopers(): List<String> {
    if (developers.isNotEmpty()) return developers.distinct()
    return involvedCompanies.mapNotNull { entry ->
        val companyName = entry.company?.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: entry.companyName?.trim()?.takeIf { it.isNotEmpty() }
            ?: return@mapNotNull null
        if (entry.developer == true || (entry.developer == null && entry.publisher == null)) {
            companyName
        } else {
            null
        }
    }.distinct()
}

private fun ProxyIgdbGameDto.resolvePublishers(): List<String> {
    if (publishers.isNotEmpty()) return publishers.distinct()
    return involvedCompanies.mapNotNull { entry ->
        val companyName = entry.company?.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: entry.companyName?.trim()?.takeIf { it.isNotEmpty() }
            ?: return@mapNotNull null
        if (entry.publisher == true) companyName else null
    }.distinct()
}


