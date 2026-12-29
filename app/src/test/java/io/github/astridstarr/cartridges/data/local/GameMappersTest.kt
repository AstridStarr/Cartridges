package io.github.astridstarr.cartridges.data.local

import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.ProtonDbTier
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameMappersTest {
    @Test
    fun gameToEntityAndBack_preservesAllFields() {
        val game = Game(
            id = Game.igdbUnifiedId(119133),
            title = "Elden Ring",
            igdbId = 119133L,
            steamAppId = 1245620,
            summary = "Open-world action RPG",
            coverUrl = "https://images.igdb.com/igdb/image/upload/t_cover_big/co4jni.jpg",
            screenshotUrls = listOf("https://img/1.jpg", "https://img/2.jpg"),
            releaseYear = 2022,
            genres = listOf("Role-playing (RPG)", "Adventure"),
            platforms = listOf("PC", "PlayStation 5"),
            developers = listOf("FromSoftware"),
            publishers = listOf("Bandai Namco"),
            igdbRating = 94.5f,
            protonDbTier = ProtonDbTier.PLATINUM,
            protonDbUpdatedAt = 1_700_000_000_000L,
            userStatus = GameStatus.COMPLETED,
            userRating = 4.5f,
            userNotes = "Still exploring the Lands Between.",
            isPinned = true,
            timeToBeat = IgdbTimeToBeat(
                hastilySeconds = 180_000,
                normallySeconds = 360_000,
                completelySeconds = 540_000,
                count = 42
            ),
            relatedGames = listOf(
                RelatedGameRef(
                    id = 250001L,
                    name = "Shadow of the Erdtree",
                    coverImageId = "co8abc",
                    firstReleaseDateEpochSec = 1718928000L,
                    relation = "expansion"
                )
            ),
            similarGames = listOf(
                RelatedGameRef(
                    id = 11133L,
                    name = "Dark Souls III",
                    coverImageId = "co1vcf",
                    firstReleaseDateEpochSec = 1458777600L,
                    relation = "similar"
                )
            ),
            userCompletionHours = 95.5,
            addedAt = 1_700_000_001_000L,
            updatedAt = 1_700_000_002_000L
        )

        val entity = game.toEntity()

        assertEquals("igdb:119133", entity.id)
        assertEquals(ProtonDbTier.PLATINUM, entity.protonDbTier)
        assertEquals(GameStatus.COMPLETED, entity.userStatus)
        assertEquals(95.5, entity.userCompletionHours!!, 0.001)
        assertEquals(game.timeToBeat, entity.timeToBeat)
        assertEquals(game.relatedGames, entity.relatedGames)
        assertEquals(game.similarGames, entity.similarGames)
        assertEquals(game, entity.toDomain())
    }

    @Test
    fun minimalGameRoundTrip_keepsDefaults() {
        val game = Game(
            id = Game.igdbUnifiedId(10),
            title = "Minimal Game",
            igdbId = 10L
        )

        val entity = game.toEntity()

        assertNull(entity.timeToBeat)
        assertNull(entity.userCompletionHours)
        assertEquals(emptyList<RelatedGameRef>(), entity.relatedGames)
        assertEquals(emptyList<RelatedGameRef>(), entity.similarGames)
        assertEquals(GameStatus.BACKLOG, entity.userStatus)
        assertEquals(game, entity.toDomain())
    }

    @Test
    fun unifiedIdHelpers_formatAndParseIgdbIds() {
        assertEquals("igdb:123", Game.igdbUnifiedId(123L))
        assertEquals(123L, Game.parseIgdbId("igdb:123"))
        assertEquals(123L, Game.parseIgdbId("  IGDB:123 "))
        assertNull(Game.parseIgdbId("steam:456"))
        assertNull(Game.parseIgdbId("igdb:0"))
        assertNull(Game.parseIgdbId("igdb:abc"))
    }
}
