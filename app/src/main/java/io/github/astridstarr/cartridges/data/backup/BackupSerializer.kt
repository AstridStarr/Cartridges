// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.backup

import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameVideo
import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef
import kotlin.math.abs
import kotlin.math.round
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

sealed interface BackupParseResult {
    data class Success(val document: BackupDocument) : BackupParseResult
    data class Failure(val message: String) : BackupParseResult
}

/**
 * Encodes and decodes the versioned Cartridges JSON backup format.
 *
 * Decoding is defensive: malformed JSON, missing required fields, unsupported
 * schema versions, duplicate game ids, unknown statuses, invalid half-star
 * ratings, invalid completion hours, unsafe image URLs/ids, and malformed
 * time-to-beat or related/similar game data all produce a
 * [BackupParseResult.Failure] instead of partially loading corrupt data.
 */
class BackupSerializer(
    private val json: Json = defaultJson()
) {
    fun serialize(
        games: List<Game>,
        exportedAt: Long = System.currentTimeMillis()
    ): String = serializeDocument(
        BackupDocument(
            schemaVersion = CURRENT_SCHEMA_VERSION,
            exportedAt = exportedAt,
            games = games.map { it.toBackupGame() }
        )
    )

    fun serializeDocument(document: BackupDocument): String =
        json.encodeToString(document)

    fun parse(rawJson: String): BackupParseResult {
        if (rawJson.isBlank()) {
            return BackupParseResult.Failure("Backup file is empty")
        }
        val document = try {
            json.decodeFromString<BackupDocument>(rawJson)
        } catch (e: SerializationException) {
            return BackupParseResult.Failure(
                "Invalid backup JSON: ${e.message ?: "malformed document"}"
            )
        } catch (e: IllegalArgumentException) {
            return BackupParseResult.Failure(
                "Invalid backup JSON: ${e.message ?: "malformed document"}"
            )
        }

        val error = validateDocument(document)
        return if (error == null) {
            BackupParseResult.Success(document)
        } else {
            BackupParseResult.Failure(error)
        }
    }

    private fun validateDocument(document: BackupDocument): String? {
        if (document.schemaVersion > CURRENT_SCHEMA_VERSION) {
            return "Unsupported backup schema version ${document.schemaVersion}; " +
                "this app supports up to version $CURRENT_SCHEMA_VERSION"
        }
        if (document.schemaVersion < MIN_SCHEMA_VERSION) {
            return "Invalid backup schema version ${document.schemaVersion}"
        }
        if (document.exportedAt < 0L) {
            return "Invalid backup timestamp ${document.exportedAt}"
        }

        val seenIds = HashSet<String>()
        document.games.forEachIndexed { index, game ->
            val id = game.id
            if (id.isBlank()) {
                return "Game at index $index is missing a non-blank id"
            }
            if (!seenIds.add(id)) {
                return "Duplicate game id in backup: $id"
            }
            if (game.title.isBlank()) {
                return "Game '$id' is missing a non-blank title"
            }
            if (parseGameStatus(game.userStatus) == null) {
                return "Game '$id' has unknown status '${game.userStatus}'"
            }
            if (game.protonDbTier != null && parseProtonDbTier(game.protonDbTier) == null) {
                return "Game '$id' has unknown ProtonDB tier '${game.protonDbTier}'"
            }
            val rating = game.userRating
            if (rating != null && !isValidRating(rating)) {
                return "Game '$id' has invalid rating $rating"
            }
            validateHttpsImageUrl(id, "coverUrl", game.coverUrl)?.let { return it }
            validateHttpsImageUrl(id, "igdbUrl", game.igdbUrl)?.let { return it }
            game.screenshotUrls.forEachIndexed { shotIndex, url ->
                validateHttpsImageUrl(id, "screenshotUrls[$shotIndex]", url)?.let { return it }
            }
            validateCompletionHours(id, game.userCompletionHours)?.let { return it }
            game.timeToBeat?.let { timeToBeat ->
                validateTimeToBeat(id, timeToBeat)?.let { return it }
            }
            validateVideos(id, game.videos)?.let { return it }
            validateRelatedGames(id, "relatedGames", game.relatedGames)?.let { return it }
            validateRelatedGames(id, "similarGames", game.similarGames)?.let { return it }
        }
        return null
    }

    private fun isValidRating(rating: Float): Boolean {
        if (!rating.isFinite()) return false
        if (rating < MIN_RATING || rating > MAX_RATING) return false
        val doubled = rating * 2f
        return abs(doubled - round(doubled)) <= RATING_EPSILON
    }

    private fun validateHttpsImageUrl(gameId: String, field: String, url: String?): String? {
        if (url.isNullOrBlank()) return null
        val trimmed = url.trim()
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) {
            return "Game '$gameId' has invalid $field URL (HTTPS required)"
        }
        val parsed = trimmed.toHttpUrlOrNull()
        if (parsed == null || !parsed.isHttps) {
            return "Game '$gameId' has invalid $field URL (HTTPS required)"
        }
        return null
    }

    private fun validateCompletionHours(gameId: String, value: Double?): String? {
        if (value == null) return null
        if (!value.isFinite() || value <= 0.0 || value > MAX_COMPLETION_HOURS) {
            return "Game '$gameId' has invalid userCompletionHours $value"
        }
        return null
    }

    private fun validateTimeToBeat(gameId: String, timeToBeat: IgdbTimeToBeat): String? {
        if (!timeToBeat.hasAnyEstimate) {
            return "Game '$gameId' has empty timeToBeat object"
        }
        val fields = listOf(
            "hastily" to timeToBeat.hastilySeconds,
            "normally" to timeToBeat.normallySeconds,
            "completely" to timeToBeat.completelySeconds,
            "count" to timeToBeat.count
        )
        fields.forEach { (name, value) ->
            if (value != null && value <= 0) {
                return "Game '$gameId' has invalid timeToBeat $name value $value"
            }
        }
        return null
    }

    private fun validateVideos(gameId: String, videos: List<GameVideo>): String? {
        videos.forEachIndexed { index, video ->
            if (video.name.isBlank()) {
                return "Game '$gameId' has invalid videos[$index] blank name"
            }
            if (!GameVideo.isValidVideoId(video.videoId)) {
                return "Game '$gameId' has invalid videos[$index] videoId"
            }
        }
        return null
    }

    private fun validateRelatedGames(
        gameId: String,
        field: String,
        refs: List<RelatedGameRef>
    ): String? {
        refs.forEachIndexed { index, ref ->
            if (ref.id <= 0L) {
                return "Game '$gameId' has invalid $field[$index] game id ${ref.id}"
            }
            if (ref.name.isBlank()) {
                return "Game '$gameId' has invalid $field[$index] blank name"
            }
            if (ref.relation.isBlank()) {
                return "Game '$gameId' has invalid $field[$index] blank relation"
            }
            if (ref.relation.trim().lowercase() !in ALLOWED_RELATIONS) {
                return "Game '$gameId' has unknown $field[$index] relation '${ref.relation}'"
            }
            val coverId = ref.coverImageId?.trim()
            if (!coverId.isNullOrEmpty() && !isValidCoverImageId(coverId)) {
                return "Game '$gameId' has invalid $field[$index] coverImageId"
            }
        }
        return null
    }

    private fun isValidCoverImageId(value: String): Boolean {
        if (value.startsWith("https://", ignoreCase = true)) {
            if (value.any { it.isWhitespace() || it.isISOControl() }) return false
            val parsed = value.toHttpUrlOrNull() ?: return false
            return parsed.isHttps
        }
        return !value.contains("..") && VALID_COVER_ID_REGEX.matches(value)
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 2
        const val MIN_SCHEMA_VERSION = 1

        private const val MIN_RATING = 0.5f
        private const val MAX_RATING = 5.0f
        private const val RATING_EPSILON = 0.0001f
        private const val MAX_COMPLETION_HOURS = 100_000.0
        private val VALID_COVER_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,120}(\\.[A-Za-z0-9]{1,8})?$")

        private val ALLOWED_RELATIONS = setOf(
            "parent",
            "expansion",
            "dlc",
            "remake",
            "remaster",
            "edition",
            "series",
            "similar"
        )

        fun defaultJson(): Json = Json {
            prettyPrint = true
            encodeDefaults = true
            ignoreUnknownKeys = true
        }
    }
}
