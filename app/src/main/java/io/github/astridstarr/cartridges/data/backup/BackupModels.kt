// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.backup

import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.GameVideo
import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.ProtonDbTier
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef
import kotlinx.serialization.Serializable

/**
 * Versioned, self-describing JSON backup document for the whole library.
 *
 * [BackupGame] mirrors every persisted [Game] field so exporting and importing
 * is lossless, including pin state, IGDB time-to-beat, related/similar games,
 * user completion hours, and timestamps. Older schema versions remain readable:
 * unknown legacy fields (such as HowLongToBeat or Steam review data) are
 * ignored and new optional fields default gracefully.
 */
@Serializable
data class BackupDocument(
    val schemaVersion: Int,
    val exportedAt: Long,
    val games: List<BackupGame>
) {
    fun toGames(): List<Game> = games.map { it.toDomain() }
}

@Serializable
data class BackupGame(
    val id: String,
    val title: String,
    val igdbId: Long? = null,
    val steamAppId: Int? = null,
    val summary: String? = null,
    val coverUrl: String? = null,
    val igdbUrl: String? = null,
    val screenshotUrls: List<String> = emptyList(),
    val releaseYear: Int? = null,
    val releaseDateEpochSec: Long? = null,
    val genres: List<String> = emptyList(),
    val platforms: List<String> = emptyList(),
    val developers: List<String> = emptyList(),
    val publishers: List<String> = emptyList(),
    val igdbRating: Float? = null,
    val protonDbTier: String? = null,
    val protonDbUpdatedAt: Long? = null,
    val userStatus: String = GameStatus.BACKLOG.name,
    val userRating: Float? = null,
    val userNotes: String? = null,
    val isPinned: Boolean = false,
    val timeToBeat: IgdbTimeToBeat? = null,
    val relatedGames: List<RelatedGameRef> = emptyList(),
    val similarGames: List<RelatedGameRef> = emptyList(),
    val userCompletionHours: Double? = null,
    val addedAt: Long = 0L,
    val updatedAt: Long = 0L,
    val videos: List<GameVideo> = emptyList()
)

internal fun Game.toBackupGame(): BackupGame = BackupGame(
    id = id,
    title = title,
    igdbId = igdbId,
    steamAppId = steamAppId,
    summary = summary,
    coverUrl = coverUrl,
    igdbUrl = igdbUrl,
    screenshotUrls = screenshotUrls,
    releaseYear = releaseYear,
    releaseDateEpochSec = releaseDateEpochSec,
    genres = genres,
    platforms = platforms,
    developers = developers,
    publishers = publishers,
    igdbRating = igdbRating,
    protonDbTier = protonDbTier?.name,
    protonDbUpdatedAt = protonDbUpdatedAt,
    userStatus = userStatus.name,
    userRating = userRating,
    userNotes = userNotes,
    isPinned = isPinned,
    timeToBeat = timeToBeat,
    relatedGames = relatedGames,
    similarGames = similarGames,
    userCompletionHours = userCompletionHours,
    addedAt = addedAt,
    updatedAt = updatedAt,
    videos = videos
)

internal fun BackupGame.toDomain(): Game = Game(
    id = id,
    title = title,
    igdbId = igdbId,
    steamAppId = steamAppId,
    summary = summary,
    coverUrl = coverUrl?.trim()?.takeIf { it.isNotEmpty() },
    igdbUrl = igdbUrl?.trim()?.takeIf { it.isNotEmpty() },
    screenshotUrls = screenshotUrls.mapNotNull { it.trim().takeIf { url -> url.isNotEmpty() } },
    videos = videos,
    releaseYear = releaseYear,
    releaseDateEpochSec = releaseDateEpochSec,
    genres = genres,
    platforms = platforms,
    developers = developers,
    publishers = publishers,
    igdbRating = igdbRating,
    protonDbTier = parseProtonDbTier(protonDbTier),
    protonDbUpdatedAt = protonDbUpdatedAt,
    userStatus = parseGameStatus(userStatus) ?: GameStatus.BACKLOG,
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

internal fun parseGameStatus(raw: String): GameStatus? =
    GameStatus.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }

internal fun parseProtonDbTier(raw: String?): ProtonDbTier? {
    if (raw == null) return null
    return ProtonDbTier.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
}
