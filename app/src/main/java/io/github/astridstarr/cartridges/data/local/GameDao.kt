// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.GameVideo
import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.ProtonDbTier
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef
import kotlinx.coroutines.flow.Flow

@Dao
interface GameDao {
    @Query("SELECT * FROM games ORDER BY isPinned DESC, updatedAt DESC")
    fun observeAll(): Flow<List<GameEntity>>

    @Query("SELECT id FROM games")
    fun observeIds(): Flow<List<String>>

    @Query("SELECT * FROM games ORDER BY isPinned DESC, updatedAt DESC")
    suspend fun getAll(): List<GameEntity>

    @Query("SELECT * FROM games WHERE id = :id")
    suspend fun getById(id: String): GameEntity?

    @Query("SELECT * FROM games WHERE id = :id")
    fun observeById(id: String): Flow<GameEntity?>

    @Query("SELECT * FROM games WHERE userStatus = :status ORDER BY isPinned DESC, updatedAt DESC")
    fun observeByStatus(status: GameStatus): Flow<List<GameEntity>>

    @Query("SELECT * FROM games WHERE isPinned = 1 ORDER BY updatedAt DESC")
    fun observePinned(): Flow<List<GameEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(game: GameEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(games: List<GameEntity>)

    @Delete
    suspend fun delete(game: GameEntity)

    @Query("DELETE FROM games WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query("DELETE FROM games")
    suspend fun deleteAll()

    @Transaction
    suspend fun replaceAll(games: List<GameEntity>) {
        deleteAll()
        upsertAll(games)
    }

    @Query("UPDATE games SET isPinned = :isPinned, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updatePinned(id: String, isPinned: Boolean, updatedAt: Long): Int

    @Query("UPDATE games SET isPinned = NOT isPinned, updatedAt = :updatedAt WHERE id = :id")
    suspend fun togglePinned(id: String, updatedAt: Long): Int

    @Query("UPDATE games SET userStatus = :status, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateStatus(id: String, status: GameStatus, updatedAt: Long): Int

    @Query("UPDATE games SET userRating = :rating, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateRating(id: String, rating: Float?, updatedAt: Long): Int

    @Query("UPDATE games SET userNotes = :notes, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateNotes(id: String, notes: String?, updatedAt: Long): Int

    @Query("UPDATE games SET userCompletionHours = :hours, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateCompletionHours(id: String, hours: Double?, updatedAt: Long): Int

    @Query("UPDATE games SET protonDbTier = :tier, protonDbUpdatedAt = :updatedAt WHERE id = :id")
    suspend fun updateProtonDb(id: String, tier: ProtonDbTier, updatedAt: Long): Int

    @Query(
        """
        UPDATE games SET
            title = :title,
            igdbId = :igdbId,
            steamAppId = :steamAppId,
            summary = :summary,
            coverUrl = :coverUrl,
            igdbUrl = :igdbUrl,
            screenshotUrls = :screenshotUrls,
            videos = :videos,
            releaseYear = :releaseYear,
            releaseDateEpochSec = :releaseDateEpochSec,
            genres = :genres,
            platforms = :platforms,
            developers = :developers,
            publishers = :publishers,
            igdbRating = :igdbRating,
            protonDbTier = :protonDbTier,
            protonDbUpdatedAt = :protonDbUpdatedAt,
            timeToBeat = :timeToBeat,
            relatedGames = :relatedGames,
            similarGames = :similarGames
        WHERE id = :id
        """
    )
    suspend fun updateMetadata(
        id: String,
        title: String,
        igdbId: Long?,
        steamAppId: Int?,
        summary: String?,
        coverUrl: String?,
        igdbUrl: String?,
        screenshotUrls: List<String>,
        videos: List<GameVideo>,
        releaseYear: Int?,
        releaseDateEpochSec: Long?,
        genres: List<String>,
        platforms: List<String>,
        developers: List<String>,
        publishers: List<String>,
        igdbRating: Float?,
        protonDbTier: ProtonDbTier?,
        protonDbUpdatedAt: Long?,
        timeToBeat: IgdbTimeToBeat?,
        relatedGames: List<RelatedGameRef>,
        similarGames: List<RelatedGameRef>
    ): Int
}
