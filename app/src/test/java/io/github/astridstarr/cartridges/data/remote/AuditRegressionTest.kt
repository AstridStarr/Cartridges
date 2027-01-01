// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.remote

import io.github.astridstarr.cartridges.data.backup.BackupDocument
import io.github.astridstarr.cartridges.data.backup.BackupGame
import io.github.astridstarr.cartridges.data.backup.BackupParseResult
import io.github.astridstarr.cartridges.data.backup.BackupSerializer
import io.github.astridstarr.cartridges.data.local.toDomain
import io.github.astridstarr.cartridges.data.local.toEntity
import io.github.astridstarr.cartridges.data.preferences.AppSettings
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameVideo
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef
import io.github.astridstarr.cartridges.domain.model.SearchFilters
import io.github.astridstarr.cartridges.ui.settings.SettingsUiState
import java.io.IOException
import kotlinx.serialization.json.Json
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditRegressionTest {

    @Test
    fun roomMapperPreservesVideosRoundTrip() {
        val videos = listOf(
            GameVideo(name = "Launch Trailer", videoId = "dQw4w9WgXcQ"),
            GameVideo(name = "Gameplay", videoId = "abcDEF_1234")
        )
        val original = Game(
            id = "igdb:42",
            title = "Test Game",
            igdbId = 42L,
            videos = videos
        )
        val restored = original.toEntity().toDomain()
        assertEquals(videos, restored.videos)
    }

    @Test
    fun backupSerializerRoundTripsAndValidatesVideos() {
        val serializer = BackupSerializer()
        val videos = listOf(GameVideo(name = "Official Trailer", videoId = "dQw4w9WgXcQ"))
        val game = Game(
            id = "igdb:99",
            title = "Hollow Knight",
            igdbId = 99L,
            videos = videos
        )

        val encoded = serializer.serialize(listOf(game), exportedAt = 1_700_000_000L)
        val parsed = serializer.parse(encoded)
        assertTrue(parsed is BackupParseResult.Success)
        val restoredGames = (parsed as BackupParseResult.Success).document.toGames()
        assertEquals(videos, restoredGames.single().videos)

        val badVideoDoc = BackupDocument(
            schemaVersion = BackupSerializer.CURRENT_SCHEMA_VERSION,
            exportedAt = 1L,
            games = listOf(
                BackupGame(
                    id = "igdb:99",
                    title = "Bad Video",
                    videos = listOf(GameVideo(name = "Evil", videoId = "../../evil?x=1"))
                )
            )
        )
        assertTrue(
            serializer.parse(serializer.serializeDocument(badVideoDoc)) is BackupParseResult.Failure
        )

        val blankNameDoc = BackupDocument(
            schemaVersion = BackupSerializer.CURRENT_SCHEMA_VERSION,
            exportedAt = 1L,
            games = listOf(
                BackupGame(
                    id = "igdb:99",
                    title = "Blank Video Name",
                    videos = listOf(GameVideo(name = "   ", videoId = "dQw4w9WgXcQ"))
                )
            )
        )
        assertTrue(
            serializer.parse(serializer.serializeDocument(blankNameDoc)) is BackupParseResult.Failure
        )
    }

    @Test
    fun mappersRejectUnsafeFallbackImageUrlsAndUpgradeHttp() {
        val proxyUnsafe = ProxyIgdbGameDto(
            id = 1L,
            name = "Unsafe",
            coverUrl = "file:///etc/passwd",
            cover = ProxyIgdbImageDto(url = "content://media/1"),
            screenshots = listOf(
                ProxyIgdbImageDto(url = "file:///sdcard/secret.png"),
                ProxyIgdbImageDto(url = "https://"),
                ProxyIgdbImageDto(url = "http://images.igdb.com/shot.jpg")
            )
        ).toGame()

        assertNull(proxyUnsafe.coverUrl)
        assertEquals(listOf("https://images.igdb.com/shot.jpg"), proxyUnsafe.screenshotUrls)

        val directUnsafe = DirectIgdbGameDto(
            id = 2L,
            name = "Unsafe Direct",
            cover = DirectIgdbImageDto(url = "file:///etc/hosts"),
            screenshots = listOf(
                DirectIgdbImageDto(url = "content://contacts/1"),
                DirectIgdbImageDto(url = "http://images.igdb.com/direct.jpg")
            ),
            videos = listOf(
                DirectIgdbVideoDto(name = "Trailer", videoId = "dQw4w9WgXcQ"),
                DirectIgdbVideoDto(name = "Bad", videoId = "not-valid")
            )
        ).toGame()

        assertNull(directUnsafe.coverUrl)
        assertEquals(listOf("https://images.igdb.com/direct.jpg"), directUnsafe.screenshotUrls)
        assertEquals(
            listOf(GameVideo(name = "Trailer", videoId = "dQw4w9WgXcQ")),
            directUnsafe.videos
        )
    }

    @Test
    fun searchFiltersDropOutOfRangeYearsBeforeSwapping() {
        val outOfRange = SearchFilters(yearFrom = 1900, yearTo = 2200).normalized()
        assertNull(outOfRange.yearFrom)
        assertNull(outOfRange.yearTo)
        assertEquals(0, SearchFilters(yearFrom = 1900, yearTo = 2200).activeFilterCount)

        val partiallyValid = SearchFilters(yearFrom = 1800, yearTo = 2020).normalized()
        assertNull(partiallyValid.yearFrom)
        assertEquals(2020, partiallyValid.yearTo)

        val reversed = SearchFilters(yearFrom = 2024, yearTo = 2020).normalized()
        assertEquals(2020, reversed.yearFrom)
        assertEquals(2024, reversed.yearTo)
    }

    @Test
    fun strictHttpsUrlValidationRejectsMalformedUrls() {
        assertNull(IgdbImageUrls.coverUrl("https:///"))
        assertNull(IgdbImageUrls.coverUrl("https://:bad"))
        assertNull(IgdbImageUrls.coverUrl("https://"))
        assertEquals(
            "https://images.igdb.com/ok.jpg",
            IgdbImageUrls.coverUrl("http://images.igdb.com/ok.jpg")
        )

        assertNull(normalizeHttpsUrl("https:///"))
        assertNull(normalizeHttpsUrl("https://:bad"))
        assertNull(normalizeHttpsUrl("https://"))
        assertEquals(
            "https://images.igdb.com/ok.jpg",
            normalizeHttpsUrl("http://images.igdb.com/ok.jpg")
        )

        val serializer = BackupSerializer()
        fun parseSingle(game: BackupGame): BackupParseResult =
            serializer.parse(
                serializer.serializeDocument(
                    BackupDocument(
                        schemaVersion = BackupSerializer.CURRENT_SCHEMA_VERSION,
                        exportedAt = 1L,
                        games = listOf(game)
                    )
                )
            )

        assertTrue(
            parseSingle(
                BackupGame(id = "igdb:1", title = "A", coverUrl = "https:///")
            ) is BackupParseResult.Failure
        )
        assertTrue(
            parseSingle(
                BackupGame(id = "igdb:1", title = "A", coverUrl = "https://:bad")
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
                            coverImageId = "https:///",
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
                    relatedGames = listOf(
                        RelatedGameRef(
                            id = 2L,
                            name = "X",
                            coverImageId = "https://:bad",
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
                    coverUrl = "https://images.igdb.com/ok.jpg"
                )
            ) is BackupParseResult.Success
        )
    }

    @Test
    fun mapIgdbVideosSortsTrailersByWorkerPriorityBeforeLimiting() {
        val raw = listOf(
            "Teaser" to "aaaaaaaaaaa",
            "Official Trailer" to "bbbbbbbbbbb",
            "Other Video" to "ccccccccccc",
            "Launch Trailer" to "ddddddddddd",
            "Gameplay Trailer" to "eeeeeeeeeee",
            "Trailer" to "fffffffffff"
        ) + (1..4).map { index ->
            "Extra Clip $index" to "gggggggggg$index"
        }

        val mapped = mapIgdbVideos(raw)

        assertEquals(8, mapped.size)
        assertEquals(
            listOf(
                "Launch Trailer",
                "Official Trailer",
                "Gameplay Trailer",
                "Trailer",
                "Teaser",
                "Other Video",
                "Extra Clip 1",
                "Extra Clip 2"
            ),
            mapped.map { it.name }
        )
    }

    @Test
    fun directIgdbParserExtractsVideosFromDetailJson() {
        val json = Json.parseToJsonElement(
            """
            [
              {
                "name": "game",
                "result": [
                  {
                    "id": 123,
                    "name": "Celeste",
                    "videos": [
                      { "name": "Launch Trailer", "video_id": "70d9irlxiB4" },
                      { "name": "Invalid", "video_id": "bad" }
                    ]
                  }
                ]
              }
            ]
            """.trimIndent()
        )
        val dto = parseDirectGameDetail(json)!!
        val game = dto.toGame()
        assertEquals(
            listOf(GameVideo(name = "Launch Trailer", videoId = "70d9irlxiB4")),
            game.videos
        )
    }

    @Test
    fun secretHoldingModelsRedactValuesInToString() {
        val settings = AppSettings(
            byokTwitchClientId = "my-client-id-123",
            byokTwitchClientSecret = "super-secret-value-456"
        )
        assertFalse(settings.toString().contains("my-client-id-123"))
        assertFalse(settings.toString().contains("super-secret-value-456"))

        val uiState = SettingsUiState(
            byokClientId = "ui-client-id-789",
            byokClientSecret = "ui-secret-value-000"
        )
        assertFalse(uiState.toString().contains("ui-client-id-789"))
        assertFalse(uiState.toString().contains("ui-secret-value-000"))

        val token = TwitchAccessToken(
            accessToken = "bearer-token-xyz",
            expiresAtEpochSeconds = 1_800_000_000L
        )
        assertFalse(token.toString().contains("bearer-token-xyz"))
    }

    @Test
    fun readBoundedUtf8EnforcesSizeLimit() {
        val withinLimit = "hello world".toResponseBody("text/plain".toMediaType())
        assertEquals("hello world", withinLimit.readBoundedUtf8(64L))

        val tooLargeDeclared = ByteArray(128) { 'a'.code.toByte() }
            .toResponseBody("application/json".toMediaType())
        var declaredFailed = false
        try {
            tooLargeDeclared.readBoundedUtf8(64L)
        } catch (_: IOException) {
            declaredFailed = true
        }
        assertTrue(declaredFailed)

        val tooLargeStreaming = object : ResponseBody() {
            override fun contentType(): MediaType = "application/json".toMediaType()
            override fun contentLength(): Long = -1L
            override fun source(): BufferedSource = Buffer().write(ByteArray(128) { 'b'.code.toByte() })
        }
        var streamingFailed = false
        try {
            tooLargeStreaming.readBoundedUtf8(64L)
        } catch (_: IOException) {
            streamingFailed = true
        }
        assertTrue(streamingFailed)
    }
}
