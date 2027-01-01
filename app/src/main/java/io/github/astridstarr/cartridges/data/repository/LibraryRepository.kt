// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.repository

import io.github.astridstarr.cartridges.data.local.GameDao
import io.github.astridstarr.cartridges.data.local.toDomain
import io.github.astridstarr.cartridges.data.local.toEntity
import io.github.astridstarr.cartridges.data.remote.IgdbImageUrls
import io.github.astridstarr.cartridges.data.remote.MetadataGameResult
import io.github.astridstarr.cartridges.data.remote.MetadataOrchestrator
import io.github.astridstarr.cartridges.data.remote.MetadataSearchResult
import io.github.astridstarr.cartridges.data.remote.ProtonDbClient
import io.github.astridstarr.cartridges.data.remote.ProtonDbSummary
import io.github.astridstarr.cartridges.domain.model.BrowseSort
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.HomeDiscoveryFeed
import io.github.astridstarr.cartridges.domain.model.HomeSection
import io.github.astridstarr.cartridges.domain.model.LibrarySort
import io.github.astridstarr.cartridges.domain.model.SearchFilters
import io.github.astridstarr.cartridges.domain.model.SearchSort
import io.github.astridstarr.cartridges.domain.rules.filterByStatus
import io.github.astridstarr.cartridges.domain.rules.sortedForLibrary
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.round
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

data class CachedGamePreview(
    val game: Game,
    val isSaved: Boolean
)

/**
 * Single data-access facade for the Cartridges library.
 *
 * All mutations on existing rows execute through column-targeted SQL `UPDATE`
 * statements (`WHERE id = :id`) so concurrent deletes can never be resurrected
 * by in-flight metadata refreshes, ProtonDB enrichments, or user edits.
 */
class LibraryRepository(
    private val gameDao: GameDao,
    private val metadataOrchestrator: MetadataOrchestrator,
    private val protonDbClient: ProtonDbClient = ProtonDbClient(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val cacheTtlMs: Long = DEFAULT_CACHE_TTL_MS,
    private val metadataSearcher: suspend (query: String, limit: Int, offset: Int, sort: SearchSort) -> MetadataSearchResult =
        { query, limit, offset, sort ->
            metadataOrchestrator.search(query, limit, offset, sort)
        },
    private val metadataDetailFetcher: suspend (Game) -> MetadataGameResult? =
        { game -> metadataOrchestrator.getGame(game) },
    private val homeDiscoveryFetcher: suspend (Int) -> HomeDiscoveryFeed =
        { limit -> metadataOrchestrator.fetchHomeDiscovery(limit) },
    private val protonDbFetcher: suspend (steamAppId: Int) -> ProtonDbSummary? =
        { steamAppId -> protonDbClient.getSummary(steamAppId) },
    private val filteredMetadataSearcher: (suspend (
        query: String,
        limit: Int,
        offset: Int,
        sort: SearchSort,
        filters: SearchFilters
    ) -> MetadataSearchResult)? = null,
    private val browseFetcher: suspend (
        section: HomeSection?,
        filters: SearchFilters,
        limit: Int,
        offset: Int,
        sort: BrowseSort
    ) -> MetadataSearchResult = { section, filters, limit, offset, sort ->
        metadataOrchestrator.browse(section, filters, limit, offset, sort)
    }
) {
    private val cacheLock = Any()

    private val searchCache = LinkedHashMap<String, CacheEntry<MetadataSearchResult>>()
    private val browseCache = LinkedHashMap<String, CacheEntry<MetadataSearchResult>>()
    private val detailCache = LinkedHashMap<String, CacheEntry<MetadataGameResult>>()
    private val metadataCache = LinkedHashMap<String, CacheEntry<Game>>()
    private val homeCache = LinkedHashMap<String, CacheEntry<HomeDiscoveryFeed>>()
    private val protonDbNegativeCache = LinkedHashMap<Int, CacheEntry<Unit>>()

    @Volatile
    private var librarySnapshotById: Map<String, Game> = emptyMap()

    private val _cacheVersion = MutableStateFlow(0L)
    /** Increments whenever [clearCaches] is called so mounted screens can re-fetch. */
    val cacheVersion: StateFlow<Long> = _cacheVersion.asStateFlow()

    /** Clears all in-memory metadata caches (e.g. when provider settings change). */
    fun clearCaches() {
        synchronized(cacheLock) {
            searchCache.clear()
            browseCache.clear()
            detailCache.clear()
            metadataCache.clear()
            homeCache.clear()
            protonDbNegativeCache.clear()
        }
        _cacheVersion.update { it + 1L }
    }

    // region Observers

    fun observeLibrary(): Flow<List<Game>> =
        gameDao.observeAll().map { entities ->
            val games = entities.map { it.toDomain() }
            librarySnapshotById = games.associateBy { it.id }
            games
        }

    /**
     * Returns an already-cached metadata preview synchronously so the Game Detail
     * screen can render the cover, title, and release year on frame 0 with zero
     * spinner flash during the opening transition.
     */
    fun getCachedGamePreview(gameId: String): Game? =
        getCachedGamePreviewState(gameId)?.game

    fun getCachedGamePreviewState(gameId: String): CachedGamePreview? {
        librarySnapshotById[gameId]?.let { saved ->
            return CachedGamePreview(saved, isSaved = true)
        }
        val now = clock()
        val preview = cacheGet(detailCache, gameId, now)?.game
            ?: cacheGet(metadataCache, gameId, now)
            ?: return null
        return CachedGamePreview(preview, isSaved = false)
    }

    fun observeSavedGameIds(): Flow<Set<String>> =
        gameDao.observeIds().map { it.toSet() }

    fun observeLibrary(
        status: GameStatus?,
        sort: LibrarySort
    ): Flow<List<Game>> = observeLibrary().map { games ->
        games.filterByStatus(status).sortedForLibrary(sort)
    }

    fun observeGame(id: String): Flow<Game?> =
        gameDao.observeById(id).map { it?.toDomain() }

    fun observePinnedGames(): Flow<List<Game>> =
        gameDao.observePinned().map { entities -> entities.map { it.toDomain() } }

    fun observeGamesByStatus(status: GameStatus): Flow<List<Game>> =
        gameDao.observeByStatus(status).map { entities -> entities.map { it.toDomain() } }

    // endregion

    // region Reads

    suspend fun getGame(id: String): Game? = gameDao.getById(id)?.toDomain()

    suspend fun getAllGames(): List<Game> = gameDao.getAll().map { it.toDomain() }

    suspend fun getLibrary(
        status: GameStatus? = null,
        sort: LibrarySort = LibrarySort.DATE_ADDED
    ): List<Game> = getAllGames()
        .filterByStatus(status)
        .sortedForLibrary(sort)

    suspend fun isGameSaved(id: String): Boolean = gameDao.getById(id) != null

    // endregion

    // region Metadata search, home, and detail caching

    suspend fun searchGames(
        query: String,
        limit: Int = MetadataOrchestrator.DEFAULT_SEARCH_LIMIT,
        offset: Int = MetadataOrchestrator.DEFAULT_SEARCH_OFFSET,
        sort: SearchSort = SearchSort.RELEVANT,
        filters: SearchFilters = SearchFilters(),
        forceRefresh: Boolean = false
    ): MetadataSearchResult {
        require(limit >= 1) { "limit must be at least 1" }
        require(offset >= 0) { "offset must not be negative" }

        val trimmedQuery = query.trim()
        val normalizedFilters = filters.normalized()
        if (trimmedQuery.isEmpty() && normalizedFilters.isEmpty) {
            return metadataSearcher(query, limit, offset, sort)
        }

        val key = searchCacheKey(trimmedQuery, limit, offset, sort, normalizedFilters)
        val now = clock()
        if (!forceRefresh) {
            cacheGet(searchCache, key, now)?.let { return it }
        }

        val result = when {
            filteredMetadataSearcher != null ->
                filteredMetadataSearcher(trimmedQuery, limit, offset, sort, normalizedFilters)

            normalizedFilters.isEmpty ->
                metadataSearcher(trimmedQuery, limit, offset, sort)

            else -> metadataOrchestrator.search(
                trimmedQuery,
                limit,
                offset,
                sort,
                normalizedFilters
            )
        }
        cachePut(searchCache, key, result, now, MAX_SEARCH_CACHE_ENTRIES)
        result.games.forEach { rememberMetadata(it, now) }
        return result
    }

    suspend fun browseGames(
        section: HomeSection? = null,
        filters: SearchFilters = SearchFilters(),
        limit: Int = MetadataOrchestrator.DEFAULT_SEARCH_LIMIT,
        offset: Int = MetadataOrchestrator.DEFAULT_SEARCH_OFFSET,
        sort: BrowseSort = BrowseSort.POPULAR,
        forceRefresh: Boolean = false
    ): MetadataSearchResult {
        require(limit >= 1) { "limit must be at least 1" }
        require(offset >= 0) { "offset must not be negative" }

        val normalizedFilters = filters.normalized()
        val key = browseCacheKey(section, normalizedFilters, limit, offset, sort)
        val now = clock()
        if (!forceRefresh) {
            cacheGet(browseCache, key, now)?.let { return it }
        }

        val result = browseFetcher(section, normalizedFilters, limit, offset, sort)
        cachePut(browseCache, key, result, now, MAX_SEARCH_CACHE_ENTRIES)
        result.games.forEach { rememberMetadata(it, now) }
        return result
    }

    suspend fun fetchHomeDiscovery(forceRefresh: Boolean = false): HomeDiscoveryFeed {
        val now = clock()
        if (!forceRefresh) {
            cacheGet(homeCache, HOME_CACHE_KEY, now)?.let { cached ->
                rememberHomeFeedPreviews(cached, now)
                return cached
            }
        }
        val feed = homeDiscoveryFetcher(MetadataOrchestrator.DEFAULT_HOME_LIMIT)
        cachePut(homeCache, HOME_CACHE_KEY, feed, now, 1)
        rememberHomeFeedPreviews(feed, now)
        return feed
    }

    suspend fun fetchGameDetails(
        game: Game,
        forceRefresh: Boolean = false
    ): MetadataGameResult? {
        val now = clock()
        val cached = if (!forceRefresh) cacheGet(detailCache, game.id, now) else null
        val remoteResult = cached ?: run {
            val fetched = metadataDetailFetcher(game) ?: run {
                if (forceRefresh) cacheRemove(detailCache, game.id)
                return null
            }
            cachePut(detailCache, game.id, fetched, now, MAX_DETAIL_CACHE_ENTRIES)
            if (fetched.game.id != game.id) {
                cachePut(detailCache, fetched.game.id, fetched, now, MAX_DETAIL_CACHE_ENTRIES)
            }
            fetched
        }

        rememberMetadata(remoteResult.game, now)
        rememberRelatedPreviews(remoteResult.game, now)
        val existing = gameDao.getById(game.id)?.toDomain()
            ?: gameDao.getById(remoteResult.game.id)?.toDomain()
            ?: return remoteResult

        val merged = existing.mergeMetadataFrom(remoteResult.game)
        if (merged != existing) {
            val updatedRows = persistMetadataOnly(merged)
            if (updatedRows == 0) {
                return remoteResult
            }
        }
        val latest = gameDao.getById(existing.id)?.toDomain() ?: return remoteResult
        return remoteResult.copy(game = latest)
    }

    suspend fun getGameDetailByIgdbId(
        igdbId: Long,
        forceRefresh: Boolean = false
    ): Game? {
        require(igdbId > 0L) { "IGDB game id must be positive" }
        val unifiedId = Game.igdbUnifiedId(igdbId)
        val now = clock()
        val seed = gameDao.getById(unifiedId)?.toDomain()
            ?: cacheGet(metadataCache, unifiedId, now)
            ?: Game(
                id = unifiedId,
                title = "IGDB #$igdbId",
                igdbId = igdbId
            )
        return fetchGameDetails(seed, forceRefresh)?.game
    }

    suspend fun fetchGameDetails(
        gameId: String,
        forceRefresh: Boolean = false
    ): MetadataGameResult? {
        val now = clock()
        val saved = gameDao.getById(gameId)?.toDomain()
        val seed = saved
            ?: cacheGet(metadataCache, gameId, now)
            ?: seedFromUnifiedId(gameId)
            ?: return null
        return fetchGameDetails(seed, forceRefresh)
    }

    // endregion

    // region Persistence and library mutations

    suspend fun saveGame(game: Game): Game {
        val normalized = normalizeForSave(game)
        val existing = gameDao.getById(normalized.id)?.toDomain()
        val now = clock()
        val prepared = normalized.copy(
            addedAt = when {
                normalized.addedAt > 0L -> normalized.addedAt
                existing != null -> existing.addedAt
                else -> now
            },
            updatedAt = normalized.updatedAt.takeIf { it > 0L } ?: now
        )
        return persist(prepared)
    }

    suspend fun saveGames(games: List<Game>): List<Game> {
        if (games.isEmpty()) return emptyList()
        val now = clock()
        val existingById = gameDao.getAll().associateBy { it.id }
        val prepared = games.map { game ->
            val normalized = normalizeForSave(game)
            val existing = existingById[normalized.id]
            normalized.copy(
                addedAt = when {
                    normalized.addedAt > 0L -> normalized.addedAt
                    existing != null -> existing.addedAt
                    else -> now
                },
                updatedAt = normalized.updatedAt.takeIf { it > 0L } ?: now
            )
        }
        gameDao.upsertAll(prepared.map { it.toEntity() })
        return prepared
    }

    suspend fun replaceAllGames(games: List<Game>): List<Game> {
        val now = clock()
        val prepared = games.map { game ->
            val normalized = normalizeForSave(game)
            normalized.copy(
                addedAt = normalized.addedAt.takeIf { it > 0L } ?: now,
                updatedAt = normalized.updatedAt.takeIf { it > 0L } ?: now
            )
        }
        gameDao.replaceAll(prepared.map { it.toEntity() })
        return prepared
    }

    suspend fun addToLibrary(
        game: Game,
        status: GameStatus = GameStatus.BACKLOG,
        pinned: Boolean = false,
        enrich: Boolean = false
    ): Game {
        val normalized = normalizeForSave(game)
        val existing = gameDao.getById(normalized.id)?.toDomain()
        if (existing != null) {
            val merged = existing.mergeMetadataFrom(normalized)
            if (merged != existing) {
                persistMetadataOnly(merged)
            }
            if (pinned && !existing.isPinned) {
                gameDao.updatePinned(existing.id, true, clock())
            }
            val saved = gameDao.getById(existing.id)?.toDomain() ?: existing
            return if (enrich) enrichGame(saved) else saved
        }

        val now = clock()
        val created = normalized.copy(
            userStatus = status,
            isPinned = pinned,
            addedAt = normalized.addedAt.takeIf { it > 0L } ?: now,
            updatedAt = normalized.updatedAt.takeIf { it > 0L } ?: now
        )
        val saved = persist(created)
        return if (enrich) enrichGame(saved) else saved
    }

    suspend fun removeGame(id: String): Boolean = gameDao.deleteById(id) > 0

    suspend fun clearLibrary() {
        gameDao.deleteAll()
    }

    suspend fun updateStatus(id: String, status: GameStatus): Game? {
        val updated = gameDao.updateStatus(id, status, clock())
        if (updated == 0) return null
        return gameDao.getById(id)?.toDomain()
    }

    suspend fun setPinned(id: String, pinned: Boolean): Game? {
        val updated = gameDao.updatePinned(id, pinned, clock())
        if (updated == 0) return null
        return gameDao.getById(id)?.toDomain()
    }

    suspend fun togglePinned(id: String): Game? {
        val updated = gameDao.togglePinned(id, clock())
        if (updated == 0) return null
        return gameDao.getById(id)?.toDomain()
    }

    suspend fun updateRating(id: String, rating: Float?): Game? {
        val validated = validateRating(rating)
        val updated = gameDao.updateRating(id, validated, clock())
        if (updated == 0) return null
        return gameDao.getById(id)?.toDomain()
    }

    suspend fun updateNotes(id: String, notes: String?): Game? {
        val normalized = normalizeNotes(notes)
        val updated = gameDao.updateNotes(id, normalized, clock())
        if (updated == 0) return null
        return gameDao.getById(id)?.toDomain()
    }

    suspend fun updateUserCompletionHours(id: String, hours: Double?): Game? {
        val validated = validateCompletionHours(hours)
        val now = clock()
        val updatedRows = gameDao.updateCompletionHours(id, validated, now)
        if (updatedRows == 0) return null
        val updated = gameDao.getById(id)?.toDomain() ?: return null
        rememberMetadata(updated, now)
        return updated
    }

    // endregion

    // region Enrichment

    suspend fun enrichGame(game: Game, forceRefresh: Boolean = false): Game {
        val now = clock()
        var enriched = game

        val steamAppId = game.steamAppId
        if (steamAppId != null && steamAppId > 0) {
            if (forceRefresh) {
                synchronized(cacheLock) { protonDbNegativeCache.remove(steamAppId) }
            }
            if (cacheGet(protonDbNegativeCache, steamAppId, now) == null) {
                val summary = bestEffort { protonDbFetcher(steamAppId) }
                if (summary != null) {
                    enriched = enriched.copy(
                        protonDbTier = summary.tier,
                        protonDbUpdatedAt = now
                    )
                } else {
                    cachePut(protonDbNegativeCache, steamAppId, Unit, now, MAX_METADATA_CACHE_ENTRIES)
                }
            }
        }

        rememberMetadata(enriched, now)
        val newTier = enriched.protonDbTier
        if (newTier != null) {
            val updatedRows = gameDao.updateProtonDb(
                id = game.id,
                tier = newTier,
                updatedAt = enriched.protonDbUpdatedAt ?: now
            )
            if (updatedRows > 0) {
                return gameDao.getById(game.id)?.toDomain() ?: enriched
            }
        }
        return gameDao.getById(game.id)?.toDomain() ?: enriched
    }

    suspend fun enrichSavedGame(id: String, forceRefresh: Boolean = false): Game? {
        val existing = gameDao.getById(id)?.toDomain() ?: return null
        return enrichGame(existing, forceRefresh = forceRefresh)
    }

    // endregion

    // region Internal helpers

    private suspend fun persistMetadataOnly(game: Game): Int =
        gameDao.updateMetadata(
            id = game.id,
            title = game.title,
            igdbId = game.igdbId,
            steamAppId = game.steamAppId,
            summary = game.summary,
            coverUrl = game.coverUrl,
            igdbUrl = game.igdbUrl,
            screenshotUrls = game.screenshotUrls,
            videos = game.videos,
            releaseYear = game.releaseYear,
            releaseDateEpochSec = game.releaseDateEpochSec,
            genres = game.genres,
            platforms = game.platforms,
            developers = game.developers,
            publishers = game.publishers,
            igdbRating = game.igdbRating,
            protonDbTier = game.protonDbTier,
            protonDbUpdatedAt = game.protonDbUpdatedAt,
            timeToBeat = game.timeToBeat,
            relatedGames = game.relatedGames,
            similarGames = game.similarGames
        )

    private suspend fun persist(game: Game): Game {
        gameDao.upsert(game.toEntity())
        return game
    }

    private fun normalizeForSave(game: Game): Game {
        val id = resolveUnifiedId(game)
        require(game.title.isNotBlank()) { "Game title must not be blank" }
        return game.copy(
            id = id,
            title = game.title.trim(),
            userRating = validateRating(game.userRating),
            userNotes = normalizeNotes(game.userNotes),
            userCompletionHours = validateCompletionHours(game.userCompletionHours)
        )
    }

    private fun resolveUnifiedId(game: Game): String {
        val trimmedId = game.id.trim()
        if (trimmedId.isNotEmpty()) return trimmedId
        val igdbId = game.igdbId
        if (igdbId != null && igdbId > 0L) return Game.igdbUnifiedId(igdbId)
        val steamAppId = game.steamAppId
        if (steamAppId != null && steamAppId > 0) return Game.steamUnifiedId(steamAppId)
        throw IllegalArgumentException("Game must have a non-blank id or IGDB id")
    }

    private fun seedFromUnifiedId(unifiedId: String): Game? {
        val igdbId = Game.parseIgdbId(unifiedId) ?: return null
        return Game(
            id = Game.igdbUnifiedId(igdbId),
            title = "IGDB #$igdbId",
            igdbId = igdbId
        )
    }

    private fun validateRating(rating: Float?): Float? {
        if (rating == null) return null
        require(rating.isFinite()) { "Rating must be finite" }
        require(rating in MIN_RATING..MAX_RATING) {
            "Rating must be between $MIN_RATING and $MAX_RATING"
        }
        val doubled = rating * 2f
        val rounded = round(doubled)
        require(abs(doubled - rounded) <= RATING_EPSILON) {
            "Rating must be in 0.5 increments"
        }
        return rounded / 2f
    }

    private fun validateCompletionHours(hours: Double?): Double? {
        if (hours == null) return null
        require(hours.isFinite() && hours > 0.0 && hours <= MAX_COMPLETION_HOURS) {
            "Completion time must be a positive number of hours (up to ${MAX_COMPLETION_HOURS.toInt()})"
        }
        return hours
    }

    private fun normalizeNotes(notes: String?): String? =
        notes?.trim()?.takeIf { it.isNotEmpty() }

    private fun Game.mergeMetadataFrom(remote: Game): Game {
        val keepExistingProton = protonDbTier != null
        return copy(
            id = id,
            igdbId = remote.igdbId ?: igdbId,
            steamAppId = remote.steamAppId ?: steamAppId,
            title = remote.title.trim().ifBlank { title },
            summary = remote.summary?.takeIf { it.isNotBlank() } ?: summary,
            coverUrl = remote.coverUrl?.takeIf { it.isNotBlank() } ?: coverUrl,
            igdbUrl = remote.igdbUrl?.takeIf { it.isNotBlank() } ?: igdbUrl,
            screenshotUrls = remote.screenshotUrls.ifEmpty { screenshotUrls },
            videos = remote.videos.ifEmpty { videos },
            releaseYear = remote.releaseYear ?: releaseYear,
            releaseDateEpochSec = remote.releaseDateEpochSec ?: releaseDateEpochSec,
            genres = remote.genres.ifEmpty { genres },
            platforms = remote.platforms.ifEmpty { platforms },
            developers = remote.developers.ifEmpty { developers },
            publishers = remote.publishers.ifEmpty { publishers },
            igdbRating = remote.igdbRating ?: igdbRating,
            protonDbTier = if (keepExistingProton) protonDbTier else remote.protonDbTier,
            protonDbUpdatedAt = when {
                keepExistingProton -> protonDbUpdatedAt ?: remote.protonDbUpdatedAt
                remote.protonDbTier != null -> remote.protonDbUpdatedAt
                else -> protonDbUpdatedAt
            },
            userStatus = userStatus,
            userRating = userRating,
            userNotes = userNotes,
            isPinned = isPinned,
            timeToBeat = remote.timeToBeat ?: timeToBeat,
            relatedGames = remote.relatedGames.ifEmpty { relatedGames },
            similarGames = remote.similarGames.ifEmpty { similarGames },
            userCompletionHours = userCompletionHours,
            addedAt = addedAt,
            updatedAt = updatedAt
        )
    }

    private suspend fun <T> bestEffort(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun searchCacheKey(
        query: String,
        limit: Int,
        offset: Int,
        sort: SearchSort,
        filters: SearchFilters
    ): String =
        "${query.lowercase()}|$limit|$offset|${sort.apiValue}|${filters.cacheKey()}"

    private fun browseCacheKey(
        section: HomeSection?,
        filters: SearchFilters,
        limit: Int,
        offset: Int,
        sort: BrowseSort
    ): String =
        "${section?.apiValue.orEmpty()}|$limit|$offset|${sort.apiValue}|${filters.cacheKey()}"

    private fun <K, T> cacheGet(
        cache: LinkedHashMap<K, CacheEntry<T>>,
        key: K,
        now: Long
    ): T? {
        if (cacheTtlMs <= 0L) return null
        val entry = synchronized(cacheLock) { cache[key] } ?: return null
        val age = now - entry.cachedAt
        if (age < 0L || age > cacheTtlMs) {
            synchronized(cacheLock) { cache.remove(key) }
            return null
        }
        return entry.value
    }

    private fun <K, T> cachePut(
        cache: LinkedHashMap<K, CacheEntry<T>>,
        key: K,
        value: T,
        now: Long,
        maxEntries: Int
    ) {
        if (cacheTtlMs <= 0L || maxEntries <= 0) return
        synchronized(cacheLock) {
            cache.remove(key)
            cache[key] = CacheEntry(value, now)
            val iterator = cache.entries.iterator()
            while (cache.size > maxEntries && iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
    }

    private fun <T> cacheRemove(
        cache: LinkedHashMap<String, CacheEntry<T>>,
        key: String
    ) {
        synchronized(cacheLock) { cache.remove(key) }
    }

    private fun rememberMetadata(game: Game, now: Long) {
        cachePut(metadataCache, game.id, game, now, MAX_METADATA_CACHE_ENTRIES)
    }

    private fun rememberPreviewsIfMissing(previews: List<Game>, now: Long) {
        if (cacheTtlMs <= 0L || previews.isEmpty()) return
        synchronized(cacheLock) {
            previews.forEach { preview ->
                val existing = metadataCache[preview.id]
                val isFresh = existing != null && (now - existing.cachedAt) in 0L..cacheTtlMs
                if (!isFresh) {
                    metadataCache.remove(preview.id)
                    metadataCache[preview.id] = CacheEntry(preview, now)
                }
            }
            val iterator = metadataCache.entries.iterator()
            while (metadataCache.size > MAX_METADATA_CACHE_ENTRIES && iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
    }

    private fun rememberHomeFeedPreviews(feed: HomeDiscoveryFeed, now: Long) {
        val previews = (feed.trending + feed.topRated + feed.mostAnticipated).map { ref ->
            val epoch = ref.firstReleaseDateEpochSec
            Game(
                id = Game.igdbUnifiedId(ref.id),
                title = ref.name,
                igdbId = ref.id,
                coverUrl = IgdbImageUrls.coverUrl(ref.coverImageId),
                releaseDateEpochSec = epoch,
                releaseYear = epoch?.let {
                    Instant.ofEpochSecond(it).atZone(ZoneOffset.UTC).year
                }
            )
        }
        rememberPreviewsIfMissing(previews, now)
    }

    private fun rememberRelatedPreviews(game: Game, now: Long) {
        val previews = (game.relatedGames + game.similarGames).map { ref ->
            val epoch = ref.firstReleaseDateEpochSec
            Game(
                id = Game.igdbUnifiedId(ref.id),
                title = ref.name,
                igdbId = ref.id,
                coverUrl = IgdbImageUrls.coverUrl(ref.coverImageId),
                releaseDateEpochSec = epoch,
                releaseYear = epoch?.let {
                    Instant.ofEpochSecond(it).atZone(ZoneOffset.UTC).year
                }
            )
        }
        rememberPreviewsIfMissing(previews, now)
    }

    private data class CacheEntry<T>(val value: T, val cachedAt: Long)

    companion object {
        const val DEFAULT_CACHE_TTL_MS = 5 * 60 * 1000L
        const val MAX_COMPLETION_HOURS = 100_000.0

        private const val HOME_CACHE_KEY = "home"
        private const val MAX_SEARCH_CACHE_ENTRIES = 32
        private const val MAX_DETAIL_CACHE_ENTRIES = 64
        private const val MAX_METADATA_CACHE_ENTRIES = 128

        private const val MIN_RATING = 0.5f
        private const val MAX_RATING = 5.0f
        private const val RATING_EPSILON = 0.0001f
    }

    // endregion
}
