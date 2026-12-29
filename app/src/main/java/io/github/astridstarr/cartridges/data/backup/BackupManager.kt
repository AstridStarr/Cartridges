// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.backup

import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import io.github.astridstarr.cartridges.domain.model.Game

enum class BackupImportMode {
    /** Adds new games and updates matching ids with newer backup entries. */
    MERGE,

    /** Deletes the current library before importing every game in the backup. */
    REPLACE
}

data class BackupImportSummary(
    val mode: BackupImportMode,
    val addedCount: Int,
    val updatedCount: Int,
    val skippedCount: Int,
    val removedCount: Int,
    val totalGames: Int
)

sealed interface BackupImportResult {
    data class Success(val summary: BackupImportSummary) : BackupImportResult
    data class Failure(val message: String) : BackupImportResult
}

/**
 * Coordinates library-wide versioned JSON backup export and import.
 *
 * All backup content is fully parsed and validated before any row is written,
 * so malformed or unsupported backups leave the existing library untouched.
 * Merge imports preserve local games that are not in the backup, update
 * matching ids when the backup entry is at least as recent, and keep newer
 * local edits. Replace imports clear the library and restore the backup as-is.
 * Both import paths write through a single transactional batch operation.
 */
class BackupManager(
    private val repository: LibraryRepository,
    private val serializer: BackupSerializer = BackupSerializer(),
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    suspend fun exportBackup(): String =
        serializer.serialize(
            games = repository.getAllGames(),
            exportedAt = clock()
        )

    suspend fun importBackup(
        rawJson: String,
        mode: BackupImportMode = BackupImportMode.MERGE
    ): BackupImportResult {
        val document = when (val parsed = serializer.parse(rawJson)) {
            is BackupParseResult.Success -> parsed.document
            is BackupParseResult.Failure -> return BackupImportResult.Failure(parsed.message)
        }
        val importedGames = document.toGames()

        return when (mode) {
            BackupImportMode.REPLACE -> importReplace(importedGames)
            BackupImportMode.MERGE -> importMerge(importedGames)
        }
    }

    private suspend fun importReplace(games: List<Game>): BackupImportResult {
        val existingCount = repository.getAllGames().size
        repository.replaceAllGames(games)
        return BackupImportResult.Success(
            BackupImportSummary(
                mode = BackupImportMode.REPLACE,
                addedCount = games.size,
                updatedCount = 0,
                skippedCount = 0,
                removedCount = existingCount,
                totalGames = games.size
            )
        )
    }

    private suspend fun importMerge(games: List<Game>): BackupImportResult {
        val existingById = repository.getAllGames().associateBy { it.id }
        var added = 0
        var updated = 0
        var skipped = 0
        val toWrite = mutableListOf<Game>()

        games.forEach { incoming ->
            val current = existingById[incoming.id]
            when {
                current == null -> {
                    toWrite += incoming
                    added++
                }

                current.updatedAt > incoming.updatedAt -> {
                    skipped++
                }

                else -> {
                    toWrite += incoming
                    updated++
                }
            }
        }

        repository.saveGames(toWrite)

        return BackupImportResult.Success(
            BackupImportSummary(
                mode = BackupImportMode.MERGE,
                addedCount = added,
                updatedCount = updated,
                skippedCount = skipped,
                removedCount = 0,
                totalGames = existingById.size + added
            )
        )
    }
}
