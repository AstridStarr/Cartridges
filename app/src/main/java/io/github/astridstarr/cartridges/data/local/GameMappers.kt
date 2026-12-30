// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.local

import io.github.astridstarr.cartridges.domain.model.Game

fun Game.toEntity(): GameEntity = GameEntity(
    id = id,
    title = title,
    igdbId = igdbId,
    steamAppId = steamAppId,
    summary = summary,
    coverUrl = coverUrl,
    igdbUrl = igdbUrl,
    screenshotUrls = screenshotUrls,
    videos = videos,
    releaseYear = releaseYear,
    releaseDateEpochSec = releaseDateEpochSec,
    genres = genres,
    platforms = platforms,
    developers = developers,
    publishers = publishers,
    igdbRating = igdbRating,
    protonDbTier = protonDbTier,
    protonDbUpdatedAt = protonDbUpdatedAt,
    userStatus = userStatus,
    userRating = userRating,
    userNotes = userNotes,
    isPinned = isPinned,
    timeToBeat = timeToBeat,
    relatedGames = relatedGames,
    similarGames = similarGames,
    userCompletionHours = userCompletionHours,
    addedAt = addedAt,
    updatedAt = updatedAt
)

fun GameEntity.toDomain(): Game = Game(
    id = id,
    title = title,
    igdbId = igdbId,
    steamAppId = steamAppId,
    summary = summary,
    coverUrl = coverUrl,
    igdbUrl = igdbUrl,
    screenshotUrls = screenshotUrls,
    videos = videos,
    releaseYear = releaseYear,
    releaseDateEpochSec = releaseDateEpochSec,
    genres = genres,
    platforms = platforms,
    developers = developers,
    publishers = publishers,
    igdbRating = igdbRating,
    protonDbTier = protonDbTier,
    protonDbUpdatedAt = protonDbUpdatedAt,
    userStatus = userStatus,
    userRating = userRating,
    userNotes = userNotes,
    isPinned = isPinned,
    timeToBeat = timeToBeat,
    relatedGames = relatedGames,
    similarGames = similarGames,
    userCompletionHours = userCompletionHours,
    addedAt = addedAt,
    updatedAt = updatedAt
)
