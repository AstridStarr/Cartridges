// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectIgdbNsfwFilterTest {

    private fun parseObj(raw: String) = Json.parseToJsonElement(raw).jsonObject

    @Test
    fun detectsEroticThemeAndUntaggedNsfwTitlesWithoutFlaggingMainstreamGames() {
        assertTrue(isNsfwJsonGame(parseObj("""{"id": 1, "name": "Some Game", "themes": [42]}""")))
        assertTrue(isNsfwJsonGame(parseObj("""{"id": 2, "name": "Some Game", "themes": [{"id": 42, "name": "Erotic"}]}""")))
        assertTrue(isNsfwJsonGame(parseObj("""{"id": 3, "name": "Hentai World", "themes": [{"id": 40, "name": "Party"}]}""")))
        assertTrue(isNsfwJsonGame(parseObj("""{"id": 4, "name": "Anime Puzzle (18+)"}""")))
        assertTrue(isNsfwJsonGame(parseObj("""{"id": 5, "name": "Strip Poker Night"}""")))

        assertFalse(isNsfwJsonGame(parseObj("""{"id": 10, "name": "The Sexy Brutale", "themes": [{"id": 1, "name": "Action"}]}""")))
        assertFalse(isNsfwJsonGame(parseObj("""{"id": 11, "name": "Baldur's Gate III"}""")))
        assertFalse(isNsfwJsonGame(parseObj("""{"id": 12, "name": "Grand Theft Auto VI"}""")))
    }
}
