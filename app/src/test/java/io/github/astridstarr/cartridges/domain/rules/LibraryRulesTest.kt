package io.github.astridstarr.cartridges.domain.rules

import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.LibrarySort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRulesTest {
    private fun game(
        id: String,
        title: String,
        status: GameStatus = GameStatus.BACKLOG,
        rating: Float? = null,
        pinned: Boolean = false,
        addedAt: Long = 0L
    ) = Game(
        id = id,
        title = title,
        userStatus = status,
        userRating = rating,
        isPinned = pinned,
        addedAt = addedAt
    )

    @Test
    fun pinnedGamesAlwaysSortBeforeUnpinnedForEverySort() {
        val unpinnedA = game(id = "a", title = "Aaa", rating = 5f, addedAt = 100L)
        val pinnedZ = game(
            id = "z",
            title = "Zzz",
            status = GameStatus.WISHLIST,
            rating = 1f,
            pinned = true,
            addedAt = 1L
        )

        LibrarySort.entries.forEach { sort ->
            val sorted = listOf(unpinnedA, pinnedZ).sortedForLibrary(sort)
            assertEquals("Pinned game should be first for $sort", "z", sorted.first().id)
            assertEquals("a", sorted.last().id)
        }
    }

    @Test
    fun titleSortIsCaseInsensitiveAndDeterministic() {
        val games = listOf(
            game("3", "gamma"),
            game("1", "Alpha"),
            game("2", "beta"),
            game("4", "alpha")
        )

        val sorted = games.sortedForLibrary(LibrarySort.TITLE)

        assertEquals(listOf("1", "4", "2", "3"), sorted.map { it.id })
    }

    @Test
    fun dateAddedSortShowsNewestFirst() {
        val games = listOf(
            game("old", "Old", addedAt = 10L),
            game("new", "New", addedAt = 30L),
            game("mid", "Mid", addedAt = 20L)
        )

        assertEquals(
            listOf("new", "mid", "old"),
            games.sortedForLibrary(LibrarySort.DATE_ADDED).map { it.id }
        )
    }

    @Test
    fun ratingSortDescendingPlacesUnratedLast() {
        val games = listOf(
            game("unrated", "Unrated", rating = null),
            game("four", "Four", rating = 4.0f),
            game("five", "Five", rating = 5.0f),
            game("two", "Two", rating = 2.0f)
        )

        assertEquals(
            listOf("five", "four", "two", "unrated"),
            games.sortedForLibrary(LibrarySort.RATING).map { it.id }
        )
    }

    @Test
    fun statusSortGroupsByStatusOrderThenTitle() {
        val games = listOf(
            game("wish", "A", status = GameStatus.WISHLIST),
            game("playing2", "Beta", status = GameStatus.PLAYING),
            game("completed", "C", status = GameStatus.COMPLETED),
            game("backlog", "B", status = GameStatus.BACKLOG),
            game("playing1", "Alpha", status = GameStatus.PLAYING),
            game("dropped", "D", status = GameStatus.DROPPED),
            game("hold", "E", status = GameStatus.ON_HOLD)
        )

        assertEquals(
            listOf("backlog", "playing1", "playing2", "completed", "hold", "dropped", "wish"),
            games.sortedForLibrary(LibrarySort.STATUS).map { it.id }
        )
    }

    @Test
    fun filterByStatusReturnsMatchingGamesOrAllWhenNull() {
        val games = listOf(
            game("1", "One", status = GameStatus.BACKLOG),
            game("2", "Two", status = GameStatus.PLAYING),
            game("3", "Three", status = GameStatus.BACKLOG)
        )

        assertEquals(listOf("1", "3"), games.filterByStatus(GameStatus.BACKLOG).map { it.id })
        assertEquals(listOf("2"), games.filterByStatus(GameStatus.PLAYING).map { it.id })
        assertEquals(games, games.filterByStatus(null))
    }

    @Test
    fun statusUpdatesPreservePinningAndUserData() {
        val original = Game(
            id = "1",
            title = "Pinned Game",
            userStatus = GameStatus.PLAYING,
            userRating = 4.5f,
            userNotes = "Keep notes",
            isPinned = true,
            addedAt = 100L,
            updatedAt = 100L
        )

        val updated = original.withStatus(GameStatus.COMPLETED, updatedAt = 200L)

        assertEquals(GameStatus.COMPLETED, updated.userStatus)
        assertTrue(updated.isPinned)
        assertEquals(4.5f, updated.userRating)
        assertEquals("Keep notes", updated.userNotes)
        assertEquals(100L, updated.addedAt)
        assertEquals(200L, updated.updatedAt)
    }

    @Test
    fun pinTogglesIndependentlyOfStatus() {
        val original = Game(
            id = "1",
            title = "Game",
            userStatus = GameStatus.ON_HOLD,
            isPinned = false,
            updatedAt = 50L
        )

        val pinned = original.togglePinned(updatedAt = 60L)
        assertTrue(pinned.isPinned)
        assertEquals(GameStatus.ON_HOLD, pinned.userStatus)
        assertEquals(60L, pinned.updatedAt)

        val unpinned = pinned.togglePinned(updatedAt = 70L)
        assertFalse(unpinned.isPinned)
        assertEquals(GameStatus.ON_HOLD, unpinned.userStatus)
        assertEquals(70L, unpinned.updatedAt)
    }

    @Test
    fun withPinnedSetsExplicitStateWithoutChangingStatus() {
        val original = Game(
            id = "1",
            title = "Game",
            userStatus = GameStatus.DROPPED,
            isPinned = false,
            updatedAt = 10L
        )

        val pinned = original.withPinned(true, updatedAt = 20L)
        assertTrue(pinned.isPinned)
        assertEquals(GameStatus.DROPPED, pinned.userStatus)
        assertEquals(20L, pinned.updatedAt)

        val unchangedPin = pinned.withPinned(true)
        assertEquals(pinned, unchangedPin)
    }
}
