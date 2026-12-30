// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.remote

import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.HomeGameRef
import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef

fun DirectIgdbGameDto.toGame(): Game {
    val resolvedCover = IgdbImageUrls.coverUrl(cover?.imageId)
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
        releaseYear = resolveIgdbReleaseYear(null, releaseDate, firstReleaseDate),
        releaseDateEpochSec = resolveIgdbReleaseDateEpochSec(firstReleaseDate, releaseDate),
        genres = genres,
        platforms = platforms,
        developers = developers,
        publishers = publishers,
        igdbRating = rating ?: aggregatedRating ?: totalRating,
        timeToBeat = timeToBeat?.toDomain(),
        relatedGames = relatedGames.mapNotNull { it.toDomain() },
        similarGames = similarGames.mapNotNull { it.toDomain() }
    )
}

fun DirectIgdbTimeToBeatDto.toDomain(): IgdbTimeToBeat? =
    mapIgdbTimeToBeat(hastilySeconds, normallySeconds, completelySeconds, count)

fun DirectIgdbRelatedGameDto.toDomain(): RelatedGameRef? =
    mapIgdbRelatedGame(id, name, coverImageId, firstReleaseDate, relation)

fun DirectIgdbGameDto.toHomeGameRef(): HomeGameRef? {
    if (id <= 0L) return null
    val normalizedName = name.trim()
    if (normalizedName.isEmpty()) return null
    return HomeGameRef(
        id = id,
        name = normalizedName,
        coverImageId = cover?.imageId ?: cover?.url,
        firstReleaseDateEpochSec = firstReleaseDate
    )
}


