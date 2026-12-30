// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.GameVideo
import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.ProtonDbTier
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef

@Entity(
    tableName = "games",
    indices = [
        Index(value = ["steamAppId"]),
        Index(value = ["userStatus"])
    ]
)
data class GameEntity(
    @PrimaryKey val id: String,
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
)
