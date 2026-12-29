// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.domain.rules

import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.LibrarySort

fun List<Game>.filterByStatus(status: GameStatus?): List<Game> =
    if (status == null) this else filter { it.userStatus == status }

/**
 * Sorts library games for display. Pinned games always surface before unpinned
 * games, regardless of the selected [LibrarySort]; each group is then ordered
 * using the chosen sort with deterministic title/id tie-breakers.
 */
fun List<Game>.sortedForLibrary(sort: LibrarySort): List<Game> {
    val pinnedFirst = compareByDescending<Game> { it.isPinned }
    val sortComparator = when (sort) {
        LibrarySort.TITLE -> compareBy<Game, String>(String.CASE_INSENSITIVE_ORDER) { it.title }
            .thenBy { it.id }

        LibrarySort.DATE_ADDED -> compareByDescending<Game> { it.addedAt }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            .thenBy { it.id }

        LibrarySort.RATING -> compareBy<Game> { it.userRating == null }
            .thenByDescending { it.userRating ?: 0f }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            .thenBy { it.id }

        LibrarySort.STATUS -> compareBy<Game> { it.userStatus.ordinal }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            .thenBy { it.id }
    }
    return sortedWith(pinnedFirst.then(sortComparator))
}

fun Game.withStatus(status: GameStatus, updatedAt: Long = this.updatedAt): Game =
    copy(userStatus = status, updatedAt = updatedAt)

fun Game.withPinned(pinned: Boolean, updatedAt: Long = this.updatedAt): Game =
    copy(isPinned = pinned, updatedAt = updatedAt)

fun Game.togglePinned(updatedAt: Long = this.updatedAt): Game =
    withPinned(!isPinned, updatedAt)
