// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.domain.model

@kotlinx.serialization.Serializable
data class GameVideo(
    val name: String,
    val videoId: String
) {
    companion object {
        val YOUTUBE_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")

        fun isValidVideoId(videoId: String): Boolean = YOUTUBE_ID_REGEX.matches(videoId)
    }
}

data class Game(
    val id: String,
    val title: String,
    val igdbId: Long? = null,
    val steamAppId: Int? = null,
    val summary: String? = null,
    val coverUrl: String? = null,
    val igdbUrl: String? = null,
    val screenshotUrls: List<String> = emptyList(),
    val videos: List<GameVideo> = emptyList(),
    val releaseYear: Int? = null,
    val releaseDateEpochSec: Long? = null,
    val genres: List<String> = emptyList(),
    val platforms: List<String> = emptyList(),
    val developers: List<String> = emptyList(),
    val publishers: List<String> = emptyList(),
    val igdbRating: Float? = null,
    val protonDbTier: ProtonDbTier? = null,
    val protonDbUpdatedAt: Long? = null,
    val userStatus: GameStatus = GameStatus.BACKLOG,
    val userRating: Float? = null,
    val userNotes: String? = null,
    val isPinned: Boolean = false,
    val timeToBeat: IgdbTimeToBeat? = null,
    val relatedGames: List<RelatedGameRef> = emptyList(),
    val similarGames: List<RelatedGameRef> = emptyList(),
    val userCompletionHours: Double? = null,
    val addedAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    /** Strips personal library fields while preserving game metadata for unsaved previews. */
    fun asMetadataPreview(): Game = copy(
        userStatus = GameStatus.BACKLOG,
        userRating = null,
        userNotes = null,
        isPinned = false,
        userCompletionHours = null,
        addedAt = 0L,
        updatedAt = 0L
    )

    companion object {
        fun igdbUnifiedId(igdbId: Long): String = "igdb:$igdbId"

        fun steamUnifiedId(steamAppId: Int): String = "steam:$steamAppId"

        /**
         * Parses an IGDB unified id (`igdb:<positive id>`) into its numeric
         * identifier, or returns null when the id has another format.
         */
        fun parseIgdbId(unifiedId: String): Long? {
            val trimmed = unifiedId.trim()
            val prefix = "igdb:"
            if (!trimmed.startsWith(prefix, ignoreCase = true)) return null
            return trimmed.substring(prefix.length).toLongOrNull()?.takeIf { it > 0L }
        }
    }
}
