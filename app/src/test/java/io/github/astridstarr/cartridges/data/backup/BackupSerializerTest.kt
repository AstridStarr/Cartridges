package io.github.astridstarr.cartridges.data.backup

import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.ProtonDbTier
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupSerializerTest {

    private val serializer = BackupSerializer()

    private fun fullGame() = Game(
        id = "igdb:119133",
        title = "Elden Ring: \"Shadow\" & Co.",
        igdbId = 119133L,
        steamAppId = 1245620,
        summary = "Open-world action RPG\nwith explicit line breaks",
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
            count = 15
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
        userCompletionHours = 92.5,
        addedAt = 1_700_000_001_000L,
        updatedAt = 1_700_000_002_000L
    )

    @Test
    fun serializeAndParse_fullRoundTripPreservesEveryField() {
        val games = listOf(
            fullGame(),
            Game(
                id = "igdb:10",
                title = "Counter-Strike",
                igdbId = 10L,
                steamAppId = 10,
                userStatus = GameStatus.WISHLIST
            )
        )

        val raw = serializer.serialize(games, exportedAt = 1_800_000_000_000L)

        assertTrue(raw.contains("\"schemaVersion\": 2"))
        assertTrue(raw.contains("\"isPinned\": true"))
        assertTrue(raw.contains("\"userCompletionHours\": 92.5"))
        assertTrue(raw.contains("\"userStatus\": \"COMPLETED\""))
        assertTrue(raw.contains("\"protonDbTier\": \"PLATINUM\""))

        val result = serializer.parse(raw)
        assertTrue(result is BackupParseResult.Success)
        val document = (result as BackupParseResult.Success).document
        assertEquals(2, document.schemaVersion)
        assertEquals(1_800_000_000_000L, document.exportedAt)
        assertEquals(games, document.toGames())
    }

    @Test
    fun parse_emptyLibraryRoundTrip() {
        val raw = serializer.serialize(emptyList(), exportedAt = 42L)

        val result = serializer.parse(raw)

        assertTrue(result is BackupParseResult.Success)
        val document = (result as BackupParseResult.Success).document
        assertEquals(emptyList<Game>(), document.toGames())
        assertEquals(42L, document.exportedAt)
    }

    @Test
    fun parse_minimalGamePreservesNullsAndDefaultLists() {
        val game = Game(id = "igdb:20", title = "Minimal Game")
        val raw = serializer.serialize(listOf(game), exportedAt = 1L)

        val result = serializer.parse(raw)

        assertTrue(result is BackupParseResult.Success)
        assertEquals(listOf(game), (result as BackupParseResult.Success).document.toGames())
    }

    @Test
    fun parse_acceptsLegacyV1BackupAndIgnoresRemovedSteamAndHltbFields() {
        val raw = """
            {
              "schemaVersion": 1,
              "exportedAt": 123,
              "futureTopLevel": "ignored",
              "games": [
                {
                  "id": "igdb:1",
                  "title": "Legacy Minimal",
                  "steamReviewScore": 92.0,
                  "hltbTimes": { "mainHours": 50.0 },
                  "hltbManualOverride": true,
                  "futureGameField": 99
                }
              ]
            }
        """.trimIndent()

        val result = serializer.parse(raw)

        assertTrue(result is BackupParseResult.Success)
        val game = (result as BackupParseResult.Success).document.toGames().single()
        assertEquals(Game(id = "igdb:1", title = "Legacy Minimal"), game)
    }

    @Test
    fun parse_acceptsCaseInsensitiveStatusAndTierNames() {
        val raw = serializer.serializeDocument(
            BackupDocument(
                schemaVersion = 2,
                exportedAt = 1L,
                games = listOf(
                    BackupGame(
                        id = "igdb:1",
                        title = "Case Insensitive",
                        protonDbTier = "gold",
                        userStatus = "completed"
                    )
                )
            )
        )

        val result = serializer.parse(raw)

        assertTrue(result is BackupParseResult.Success)
        val game = (result as BackupParseResult.Success).document.toGames().single()
        assertEquals(ProtonDbTier.GOLD, game.protonDbTier)
        assertEquals(GameStatus.COMPLETED, game.userStatus)
    }

    @Test
    fun parse_rejectsBlankAndMalformedJson() {
        assertTrue(serializer.parse("") is BackupParseResult.Failure)
        assertTrue(serializer.parse("   ") is BackupParseResult.Failure)
        assertTrue(serializer.parse("{not json") is BackupParseResult.Failure)
        assertTrue(serializer.parse("[]") is BackupParseResult.Failure)
    }

    @Test
    fun parse_rejectsMissingRequiredDocumentFields() {
        val missingVersion = """{"exportedAt":1,"games":[]}"""
        val missingTimestamp = """{"schemaVersion":2,"games":[]}"""
        val missingGames = """{"schemaVersion":2,"exportedAt":1}"""
        val missingGameId =
            """{"schemaVersion":2,"exportedAt":1,"games":[{"title":"No Id"}]}"""
        val missingTitle =
            """{"schemaVersion":2,"exportedAt":1,"games":[{"id":"igdb:1"}]}"""

        assertTrue(serializer.parse(missingVersion) is BackupParseResult.Failure)
        assertTrue(serializer.parse(missingTimestamp) is BackupParseResult.Failure)
        assertTrue(serializer.parse(missingGames) is BackupParseResult.Failure)
        assertTrue(serializer.parse(missingGameId) is BackupParseResult.Failure)
        assertTrue(serializer.parse(missingTitle) is BackupParseResult.Failure)
    }

    @Test
    fun parse_rejectsUnsupportedAndInvalidSchemaVersions() {
        val newer = """{"schemaVersion":3,"exportedAt":1,"games":[]}"""
        val zero = """{"schemaVersion":0,"exportedAt":1,"games":[]}"""

        val newerResult = serializer.parse(newer)
        val zeroResult = serializer.parse(zero)

        assertTrue(newerResult is BackupParseResult.Failure)
        assertTrue((newerResult as BackupParseResult.Failure).message.contains("Unsupported"))
        assertTrue(zeroResult is BackupParseResult.Failure)
        assertTrue(
            (zeroResult as BackupParseResult.Failure).message
                .contains("Invalid backup schema version")
        )
    }

    @Test
    fun parse_rejectsDuplicateGameIds() {
        val raw = serializer.serializeDocument(
            BackupDocument(
                schemaVersion = 2,
                exportedAt = 1L,
                games = listOf(
                    BackupGame(id = "igdb:1", title = "First"),
                    BackupGame(id = "igdb:1", title = "Duplicate")
                )
            )
        )

        val result = serializer.parse(raw)

        assertTrue(result is BackupParseResult.Failure)
        assertTrue((result as BackupParseResult.Failure).message.contains("Duplicate"))
    }

    @Test
    fun parse_rejectsBlankIdsTitlesAndInvalidEnums() {
        fun parseSingle(game: BackupGame): BackupParseResult =
            serializer.parse(
                serializer.serializeDocument(
                    BackupDocument(2, 1L, listOf(game))
                )
            )

        assertTrue(parseSingle(BackupGame(id = " ", title = "Title")) is BackupParseResult.Failure)
        assertTrue(parseSingle(BackupGame(id = "igdb:1", title = " ")) is BackupParseResult.Failure)
        assertTrue(
            parseSingle(
                BackupGame(id = "igdb:1", title = "Bad Status", userStatus = "NOPE")
            ) is BackupParseResult.Failure
        )
        assertTrue(
            parseSingle(
                BackupGame(id = "igdb:1", title = "Bad Tier", protonDbTier = "DIAMOND")
            ) is BackupParseResult.Failure
        )
    }

    @Test
    fun parse_rejectsInvalidRatingsCompletionHoursTimeToBeatAndRelations() {
        fun parseSingle(game: BackupGame): BackupParseResult =
            serializer.parse(
                serializer.serializeDocument(
                    BackupDocument(2, 1L, listOf(game))
                )
            )

        assertTrue(
            parseSingle(BackupGame(id = "igdb:1", title = "A", userRating = 4.3f))
                is BackupParseResult.Failure
        )
        assertTrue(
            parseSingle(BackupGame(id = "igdb:1", title = "A", userRating = 5.5f))
                is BackupParseResult.Failure
        )
        assertTrue(
            parseSingle(BackupGame(id = "igdb:1", title = "A", userCompletionHours = 0.0))
                is BackupParseResult.Failure
        )
        assertTrue(
            parseSingle(BackupGame(id = "igdb:1", title = "A", userCompletionHours = -5.0))
                is BackupParseResult.Failure
        )
        assertTrue(
            parseSingle(
                BackupGame(
                    id = "igdb:1",
                    title = "A",
                    timeToBeat = IgdbTimeToBeat(normallySeconds = -10)
                )
            ) is BackupParseResult.Failure
        )
        assertTrue(
            parseSingle(
                BackupGame(
                    id = "igdb:1",
                    title = "A",
                    userCompletionHours = 200_000.0
                )
            ) is BackupParseResult.Failure
        )
        assertTrue(
            parseSingle(
                BackupGame(
                    id = "igdb:1",
                    title = "A",
                    timeToBeat = IgdbTimeToBeat()
                )
            ) is BackupParseResult.Failure
        )
        assertTrue(
            parseSingle(
                BackupGame(
                    id = "igdb:1",
                    title = "A",
                    timeToBeat = IgdbTimeToBeat(normallySeconds = 0)
                )
            ) is BackupParseResult.Failure
        )
        assertTrue(
            parseSingle(
                BackupGame(
                    id = "igdb:1",
                    title = "A",
                    userCompletionHours = 200_000.0
                )
            ) is BackupParseResult.Failure
        )
        assertTrue(
            parseSingle(
                BackupGame(
                    id = "igdb:1",
                    title = "A",
                    timeToBeat = IgdbTimeToBeat()
                )
            ) is BackupParseResult.Failure
        )
        assertTrue(
            parseSingle(
                BackupGame(
                    id = "igdb:1",
                    title = "A",
                    timeToBeat = IgdbTimeToBeat(normallySeconds = 0)
                )
            ) is BackupParseResult.Failure
        )
        assertTrue(
            parseSingle(
                BackupGame(
                    id = "igdb:1",
                    title = "A",
                    relatedGames = listOf(RelatedGameRef(id = 2L, name = "X", relation = "unknown"))
                )
            ) is BackupParseResult.Failure
        )
    }

    @Test
    fun parse_rejectsNonHttpsImageUrlsAndUnsafeCoverImageIds() {
        fun parseSingle(game: BackupGame): BackupParseResult =
            serializer.parse(
                serializer.serializeDocument(
                    BackupDocument(2, 1L, listOf(game))
                )
            )

        assertTrue(
            parseSingle(BackupGame(id = "igdb:1", title = "A", coverUrl = "file:///etc/passwd"))
                is BackupParseResult.Failure
        )
        assertTrue(
            parseSingle(BackupGame(id = "igdb:1", title = "A", coverUrl = "content://media/1"))
                is BackupParseResult.Failure
        )
        assertTrue(
            parseSingle(BackupGame(id = "igdb:1", title = "A", coverUrl = "http://example.com/a.jpg"))
                is BackupParseResult.Failure
        )
        assertTrue(
            parseSingle(
                BackupGame(
                    id = "igdb:1",
                    title = "A",
                    screenshotUrls = listOf("https://img/ok.jpg", "file:///sdcard/secret.png")
                )
            ) is BackupParseResult.Failure
        )
        assertTrue(
            parseSingle(
                BackupGame(
                    id = "igdb:1",
                    title = "A",
                    relatedGames = listOf(
                        RelatedGameRef(
                            id = 2L,
                            name = "X",
                            coverImageId = "../../etc/passwd",
                            relation = "dlc"
                        )
                    )
                )
            ) is BackupParseResult.Failure
        )
        assertTrue(
            parseSingle(
                BackupGame(
                    id = "igdb:1",
                    title = "A",
                    similarGames = listOf(
                        RelatedGameRef(
                            id = 3L,
                            name = "Y",
                            coverImageId = "file:///sdcard/x.jpg",
                            relation = "similar"
                        )
                    )
                )
            ) is BackupParseResult.Failure
        )
    }
}
