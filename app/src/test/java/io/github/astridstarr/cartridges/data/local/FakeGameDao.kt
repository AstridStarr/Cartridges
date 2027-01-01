package io.github.astridstarr.cartridges.data.local

import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.GameVideo
import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.ProtonDbTier
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class FakeGameDao : GameDao {
    private val state = MutableStateFlow(emptyMap<String, GameEntity>())

    override fun observeAll(): Flow<List<GameEntity>> =
        state.map { map -> sorted(map.values) }

    override fun observeIds(): Flow<List<String>> =
        state.map { map -> map.keys.toList() }

    override suspend fun getAll(): List<GameEntity> = sorted(state.value.values)

    override suspend fun getById(id: String): GameEntity? = state.value[id]

    override fun observeById(id: String): Flow<GameEntity?> =
        state.map { map -> map[id] }

    override fun observeByStatus(status: GameStatus): Flow<List<GameEntity>> =
        state.map { map ->
            sorted(map.values.filter { it.userStatus == status })
        }

    override fun observePinned(): Flow<List<GameEntity>> =
        state.map { map ->
            map.values
                .filter { it.isPinned }
                .sortedByDescending { it.updatedAt }
        }

    override suspend fun upsert(game: GameEntity) {
        state.update { current -> current + (game.id to game) }
    }

    override suspend fun upsertAll(games: List<GameEntity>) {
        state.update { current ->
            current + games.associateBy { it.id }
        }
    }

    override suspend fun delete(game: GameEntity) {
        state.update { current -> current - game.id }
    }

    override suspend fun deleteById(id: String): Int {
        var removed = 0
        state.update { current ->
            if (id in current) {
                removed = 1
                current - id
            } else {
                current
            }
        }
        return removed
    }

    override suspend fun deleteAll() {
        state.value = emptyMap()
    }

    override suspend fun updatePinned(id: String, isPinned: Boolean, updatedAt: Long): Int {
        var count = 0
        state.update { current ->
            val existing = current[id] ?: return@update current
            count = 1
            current + (id to existing.copy(isPinned = isPinned, updatedAt = updatedAt))
        }
        return count
    }

    override suspend fun togglePinned(id: String, updatedAt: Long): Int {
        var count = 0
        state.update { current ->
            val existing = current[id] ?: return@update current
            count = 1
            current + (id to existing.copy(isPinned = !existing.isPinned, updatedAt = updatedAt))
        }
        return count
    }

    override suspend fun updateStatus(
        id: String,
        status: GameStatus,
        updatedAt: Long
    ): Int {
        var count = 0
        state.update { current ->
            val existing = current[id] ?: return@update current
            count = 1
            current + (id to existing.copy(userStatus = status, updatedAt = updatedAt))
        }
        return count
    }

    override suspend fun updateRating(id: String, rating: Float?, updatedAt: Long): Int {
        var count = 0
        state.update { current ->
            val existing = current[id] ?: return@update current
            count = 1
            current + (id to existing.copy(userRating = rating, updatedAt = updatedAt))
        }
        return count
    }

    override suspend fun updateNotes(id: String, notes: String?, updatedAt: Long): Int {
        var count = 0
        state.update { current ->
            val existing = current[id] ?: return@update current
            count = 1
            current + (id to existing.copy(userNotes = notes, updatedAt = updatedAt))
        }
        return count
    }

    override suspend fun updateCompletionHours(id: String, hours: Double?, updatedAt: Long): Int {
        var count = 0
        state.update { current ->
            val existing = current[id] ?: return@update current
            count = 1
            current + (id to existing.copy(userCompletionHours = hours, updatedAt = updatedAt))
        }
        return count
    }

    override suspend fun updateProtonDb(id: String, tier: ProtonDbTier, updatedAt: Long): Int {
        var count = 0
        state.update { current ->
            val existing = current[id] ?: return@update current
            count = 1
            current + (id to existing.copy(protonDbTier = tier, protonDbUpdatedAt = updatedAt))
        }
        return count
    }

    override suspend fun updateMetadata(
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
    ): Int {
        var count = 0
        state.update { current ->
            val existing = current[id] ?: return@update current
            count = 1
            current + (
                id to existing.copy(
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
                    timeToBeat = timeToBeat,
                    relatedGames = relatedGames,
                    similarGames = similarGames
                )
            )
        }
        return count
    }

    private fun sorted(entities: Collection<GameEntity>): List<GameEntity> =
        entities.sortedWith(
            compareByDescending<GameEntity> { it.isPinned }
                .thenByDescending { it.updatedAt }
                .thenBy { it.id }
        )
}
