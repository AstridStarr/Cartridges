// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.remote

import java.time.Instant
import java.time.ZoneOffset
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

@Serializable
data class TwitchTokenResponse(
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("expires_in") val expiresIn: Long? = null,
    @SerialName("token_type") val tokenType: String? = null
)

data class DirectIgdbImageDto(
    val imageId: String? = null,
    val url: String? = null
)

data class DirectIgdbVideoDto(
    val name: String? = null,
    val videoId: String? = null
)

data class DirectIgdbGameDto(
    val id: Long,
    val name: String = "",
    val summary: String? = null,
    val storyline: String? = null,
    val cover: DirectIgdbImageDto? = null,
    val screenshots: List<DirectIgdbImageDto> = emptyList(),
    val artworks: List<DirectIgdbImageDto> = emptyList(),
    val firstReleaseDate: Long? = null,
    val releaseDate: String? = null,
    val genres: List<String> = emptyList(),
    val platforms: List<String> = emptyList(),
    val developers: List<String> = emptyList(),
    val publishers: List<String> = emptyList(),
    val rating: Float? = null,
    val aggregatedRating: Float? = null,
    val totalRating: Float? = null,
    val ratingCount: Int? = null,
    val totalRatingCount: Int? = null,
    val hypes: Int? = null,
    val steamAppId: Int? = null,
    val timeToBeat: DirectIgdbTimeToBeatDto? = null,
    val relatedGames: List<DirectIgdbRelatedGameDto> = emptyList(),
    val similarGames: List<DirectIgdbRelatedGameDto> = emptyList(),
    val gameType: Int? = null,
    val versionParent: Long? = null,
    val url: String? = null,
    val isNsfw: Boolean = false,
    val videos: List<DirectIgdbVideoDto> = emptyList()
)

data class DirectIgdbTimeToBeatDto(
    val hastilySeconds: Int? = null,
    val normallySeconds: Int? = null,
    val completelySeconds: Int? = null,
    val count: Int? = null
)

data class DirectIgdbRelatedGameDto(
    val id: Long,
    val name: String,
    val coverImageId: String? = null,
    val firstReleaseDate: Long? = null,
    val relation: String
)

data class DirectIgdbSearchResponse(
    val results: List<DirectIgdbGameDto> = emptyList(),
    val total: Int? = null,
    val limit: Int? = null,
    val offset: Int? = null,
    val hasMore: Boolean = false,
    val nextOffset: Int = (offset ?: 0) + results.size
)

internal fun parseDirectSearchResponse(
    element: JsonElement,
    limit: Int,
    offset: Int
): DirectIgdbSearchResponse {
    val array: JsonArray
    var total: Int? = null
    when (element) {
        is JsonArray -> array = element
        is JsonObject -> {
            val wrapped = SEARCH_LIST_KEYS
                .asSequence()
                .mapNotNull { key -> element[key] as? JsonArray }
                .firstOrNull()
            if (wrapped != null) {
                array = wrapped
                total = element["total"]?.intValue() ?: element["count"]?.intValue()
            } else if (element["id"] != null) {
                array = JsonArray(listOf(element))
            } else {
                array = JsonArray(emptyList())
            }
        }
        else -> return DirectIgdbSearchResponse(limit = limit, offset = offset)
    }

    return DirectIgdbSearchResponse(
        results = array.mapNotNull(::parseDirectIgdbGame),
        total = total,
        limit = limit,
        offset = offset
    )
}

internal fun parseDirectGameDetail(
    element: JsonElement,
    includeNsfw: Boolean = false
): DirectIgdbGameDto? =
    parseDirectGameDetail(element, emptyList(), includeNsfw)

internal fun parseDirectGameDetail(
    element: JsonElement,
    versionBlocks: List<JsonElement>,
    includeNsfw: Boolean = false,
    childDlcBlocks: List<JsonElement> = emptyList()
): DirectIgdbGameDto? {
    if (element is JsonArray) {
        if (element.isEmpty()) return null
        if (element.any(::isMultiqueryBlock)) {
            val blocks = element.mapNotNull { it as? JsonObject }
            val gameBlock = blocks.firstOrNull { it.stringValue("name") == "game" }
                ?: blocks.firstOrNull { it.stringValue("name") in listOf("games", "game_detail") }
            val gameArray = gameBlock?.get("result") as? JsonArray
            if (gameArray.isNullOrEmpty()) return null
            val gameObj = gameArray.firstOrNull() as? JsonObject
                ?: throw DirectIgdbException(null, "Malformed IGDB game response")
            val ttbBlock = blocks.firstOrNull { it.stringValue("name") == "ttb" }
            val ttbObj = (ttbBlock?.get("result") as? JsonArray)
                ?.firstOrNull() as? JsonObject
            val allVersions = versionBlocks + blocks
                .firstOrNull { it.stringValue("name") == "versions" }
                ?.get("result")
                ?.let { result ->
                    when (result) {
                        is JsonArray -> result.toList()
                        is JsonObject -> listOf(result)
                        else -> emptyList()
                    }
                }.orEmpty()
            val allChildDlcs = childDlcBlocks + blocks
                .firstOrNull { it.stringValue("name") == "child_dlcs" }
                ?.get("result")
                ?.let { result ->
                    when (result) {
                        is JsonArray -> result.toList()
                        is JsonObject -> listOf(result)
                        else -> emptyList()
                    }
                }.orEmpty()
            return parseDirectIgdbGame(
                obj = gameObj,
                parsedTimeToBeat = parseDirectTimeToBeat(ttbObj),
                versionBlocks = allVersions,
                includeNsfw = includeNsfw,
                childDlcBlocks = allChildDlcs
            )
        }
    }

    val candidate: JsonElement? = when (element) {
        is JsonArray -> element.firstOrNull()
        is JsonObject -> {
            if (element["id"] != null) {
                element
            } else {
                DETAIL_WRAPPER_KEYS
                    .asSequence()
                    .mapNotNull { key -> element[key] }
                    .map { value -> if (value is JsonArray) value.firstOrNull() else value }
                    .firstOrNull { it is JsonObject && it["id"] != null }
            }
        }
        else -> null
    }

    val obj = candidate as? JsonObject
        ?: throw DirectIgdbException(null, "Malformed IGDB game response")
    val embeddedTtb = parseDirectTimeToBeat(obj["time_to_beat"] as? JsonObject)
    return parseDirectIgdbGame(
        obj = obj,
        parsedTimeToBeat = embeddedTtb,
        versionBlocks = versionBlocks,
        includeNsfw = includeNsfw,
        childDlcBlocks = childDlcBlocks
    ) ?: throw DirectIgdbException(null, "Malformed IGDB game response")
}

internal fun isMultiqueryBlock(element: JsonElement): Boolean {
    val obj = element as? JsonObject ?: return false
    return obj.containsKey("name") && obj.containsKey("result")
}

internal fun parseDirectIgdbGame(element: JsonElement): DirectIgdbGameDto? {
    val obj = element as? JsonObject ?: return null
    return parseDirectIgdbGame(obj)
}

private fun parseDirectIgdbGame(
    obj: JsonObject,
    parsedTimeToBeat: DirectIgdbTimeToBeatDto? = null,
    versionBlocks: List<JsonElement> = emptyList(),
    includeNsfw: Boolean = false,
    childDlcBlocks: List<JsonElement> = emptyList()
): DirectIgdbGameDto? {
    val id = obj["id"]?.longValue()?.takeIf { it > 0L } ?: return null

    val developers = mutableListOf<String>()
    val publishers = mutableListOf<String>()
    (obj["involved_companies"] as? JsonArray)?.forEach { item ->
        val company = item as? JsonObject ?: return@forEach
        val companyName = (company["company"] as? JsonObject)?.stringValue("name")
            ?: company.stringValue("company_name")
            ?: return@forEach
        val developerFlag = company["developer"]?.booleanValue()
        val publisherFlag = company["publisher"]?.booleanValue()
        if (developerFlag == true || (developerFlag == null && publisherFlag == null)) {
            developers += companyName
        }
        if (publisherFlag == true) {
            publishers += companyName
        }
    }
    if (developers.isEmpty()) {
        developers += parseDirectNameList(obj["developers"])
    }
    if (publishers.isEmpty()) {
        publishers += parseDirectNameList(obj["publishers"])
    }

    return DirectIgdbGameDto(
        id = id,
        name = obj.stringValue("name").orEmpty(),
        summary = obj.stringValue("summary"),
        storyline = obj.stringValue("storyline"),
        cover = parseDirectImage(obj["cover"]),
        screenshots = parseDirectImageList(obj["screenshots"]),
        artworks = parseDirectImageList(obj["artworks"]),
        firstReleaseDate = obj["first_release_date"]?.longValue(),
        releaseDate = parseDirectReleaseDate(obj),
        genres = parseDirectNameList(obj["genres"]),
        platforms = parseDirectNameList(obj["platforms"]),
        developers = developers.distinct(),
        publishers = publishers.distinct(),
        rating = obj["rating"]?.floatValue(),
        aggregatedRating = obj["aggregated_rating"]?.floatValue(),
        totalRating = obj["total_rating"]?.floatValue(),
        ratingCount = obj["rating_count"]?.intValue(),
        totalRatingCount = obj["total_rating_count"]?.intValue(),
        hypes = obj["hypes"]?.intValue(),
        steamAppId = parseDirectSteamAppId(obj),
        timeToBeat = parsedTimeToBeat ?: parseDirectTimeToBeat(obj["time_to_beat"] as? JsonObject),
        relatedGames = parseDirectRelatedGames(obj, versionBlocks, includeNsfw, childDlcBlocks),
        similarGames = parseDirectSimilarGames(obj, includeNsfw),
        gameType = obj["game_type"]?.intValue(),
        versionParent = obj["version_parent"]?.longValue(),
        url = obj.stringValue("url"),
        isNsfw = isNsfwJsonGame(obj),
        videos = parseDirectVideoList(obj["videos"])
    )
}

private fun parseDirectTimeToBeat(obj: JsonObject?): DirectIgdbTimeToBeatDto? {
    if (obj == null) return null
    val hastily = obj["hastily"]?.intValue()?.takeIf { it > 0 }
    val normally = obj["normally"]?.intValue()?.takeIf { it > 0 }
    val completely = obj["completely"]?.intValue()?.takeIf { it > 0 }
    val count = obj["count"]?.intValue()?.takeIf { it > 0 }
    if (hastily == null && normally == null && completely == null) return null
    return DirectIgdbTimeToBeatDto(
        hastilySeconds = hastily,
        normallySeconds = normally,
        completelySeconds = completely,
        count = count
    )
}

private fun parseDirectRelatedGames(
    game: JsonObject,
    versionBlocks: List<JsonElement>,
    includeNsfw: Boolean = false,
    childDlcBlocks: List<JsonElement> = emptyList()
): List<DirectIgdbRelatedGameDto> {
    val gameId = game["id"]?.longValue() ?: 0L
    val seen = mutableSetOf(gameId)
    val out = mutableListOf<DirectIgdbRelatedGameDto>()

    fun push(item: JsonElement?, relation: String) {
        val obj = item as? JsonObject ?: return
        if (!includeNsfw && isNsfwJsonGame(obj)) return
        val ref = parseDirectRelatedGame(obj, relation) ?: return
        if (!seen.add(ref.id)) return
        out += ref
    }

    push(game["parent_game"], "parent")
    push(game["version_parent"], "parent")
    (game["expansions"] as? JsonArray)?.forEach { push(it, "expansion") }
    (game["standalone_expansions"] as? JsonArray)?.forEach { push(it, "expansion") }
    // Process child_dlcs first so game_type-based relation takes precedence over generic "dlc"
    childDlcBlocks.forEach { item ->
        val obj = item as? JsonObject ?: return@forEach
        val gameType = obj["game_type"]?.intValue()
        val relation = if (gameType == 2 || gameType == 4) "expansion" else "dlc"
        push(obj, relation)
    }
    (game["dlcs"] as? JsonArray)?.forEach { push(it, "dlc") }
    (game["remakes"] as? JsonArray)?.forEach { push(it, "remake") }
    (game["remasters"] as? JsonArray)?.forEach { push(it, "remaster") }
    (game["collections"] as? JsonArray)?.forEach { collection ->
        val col = collection as? JsonObject ?: return@forEach
        val games = (col["games"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }
            ?.sortedBy { it["first_release_date"]?.longValue() ?: Long.MAX_VALUE }
            .orEmpty()
        games.forEach { item ->
            if (!isMainJsonGame(item) || isMobileOnlyJsonGame(item)) return@forEach
            val relation = relationFromCollectionGameType(item["game_type"]?.intValue())
                ?: return@forEach
            push(item, relation)
        }
    }
    return out.take(MAX_RELATED_GAMES)
}

private fun parseDirectSimilarGames(
    game: JsonObject,
    includeNsfw: Boolean = false
): List<DirectIgdbRelatedGameDto> {
    val gameId = game["id"]?.longValue() ?: 0L
    val seen = mutableSetOf(gameId)
    val out = mutableListOf<DirectIgdbRelatedGameDto>()
    (game["similar_games"] as? JsonArray)?.forEach { item ->
        val obj = item as? JsonObject ?: return@forEach
        if (!isMainJsonGame(obj) || isMobileOnlyJsonGame(obj)) return@forEach
        if (!includeNsfw && isNsfwJsonGame(obj)) return@forEach
        val ref = parseDirectRelatedGame(obj, "similar") ?: return@forEach
        if (!seen.add(ref.id)) return@forEach
        out += ref
    }
    return out.take(MAX_SIMILAR_GAMES)
}

private fun parseDirectRelatedGame(
    obj: JsonObject,
    relation: String
): DirectIgdbRelatedGameDto? {
    val id = obj["id"]?.longValue()?.takeIf { it > 0L } ?: return null
    val name = obj.stringValue("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val cover = parseDirectImage(obj["cover"])
    return DirectIgdbRelatedGameDto(
        id = id,
        name = name,
        coverImageId = cover?.imageId,
        firstReleaseDate = obj["first_release_date"]?.longValue(),
        relation = relation
    )
}

private fun parseDirectReleaseDate(obj: JsonObject): String? {
    obj.stringValue("release_date")?.let { return it }
    val dates = obj["release_dates"] as? JsonArray ?: return null
    val first = dates.firstOrNull { it is JsonObject } as? JsonObject ?: return null
    first.stringValue("human")?.let { return it }
    first["y"]?.intValue()?.let { return it.toString() }
    first["date"]?.let { date ->
        val epoch = date.longValue() ?: return@let
        return Instant.ofEpochSecond(epoch).atZone(ZoneOffset.UTC).year.toString()
    }
    return null
}

private fun parseDirectImage(element: JsonElement?): DirectIgdbImageDto? = when (element) {
    null, is JsonNull -> null
    is JsonPrimitive -> element.stringOrNull()?.let { raw ->
        if (raw.startsWith("http://", ignoreCase = true) ||
            raw.startsWith("https://", ignoreCase = true)
        ) {
            DirectIgdbImageDto(url = raw)
        } else {
            DirectIgdbImageDto(imageId = raw)
        }
    }
    is JsonObject -> {
        val imageId = element.stringValue("image_id")
            ?: element.stringValue("imageId")
        val url = element.stringValue("url")
        if (imageId == null && url == null) null else DirectIgdbImageDto(imageId, url)
    }
    is JsonArray -> element.firstOrNull()?.let(::parseDirectImage)
}

private fun parseDirectVideoList(element: JsonElement?): List<DirectIgdbVideoDto> {
    val array = element as? JsonArray ?: return emptyList()
    return array.mapNotNull { item ->
        val obj = item as? JsonObject ?: return@mapNotNull null
        val videoId = obj.stringValue("video_id")
            ?: obj.stringValue("videoId")
            ?: return@mapNotNull null
        DirectIgdbVideoDto(
            name = obj.stringValue("name"),
            videoId = videoId
        )
    }
}

private fun parseDirectImageList(element: JsonElement?): List<DirectIgdbImageDto> =
    when (element) {
        null, is JsonNull -> emptyList()
        is JsonArray -> element.mapNotNull(::parseDirectImage)
        is JsonObject, is JsonPrimitive -> listOfNotNull(parseDirectImage(element))
    }

private fun parseDirectNameList(element: JsonElement?): List<String> =
    when (element) {
        null, is JsonNull -> emptyList()
        is JsonArray -> element.mapNotNull(::parseDirectName)
        is JsonObject, is JsonPrimitive -> listOfNotNull(parseDirectName(element))
    }

private fun parseDirectName(element: JsonElement): String? = when (element) {
    is JsonNull -> null
    is JsonPrimitive -> element.stringOrNull()
    is JsonObject -> element.stringValue("name")
        ?: element.stringValue("title")
        ?: element.stringValue("value")
    is JsonArray -> element.firstOrNull()?.let(::parseDirectName)
}

private fun parseDirectSteamAppId(obj: JsonObject): Int? {
    obj["steam_app_id"]?.intValue()?.takeIf { it > 0 }?.let { return it }

    (obj["external_games"] as? JsonArray)?.forEach { item ->
        val external = item as? JsonObject ?: return@forEach
        val source = external["external_game_source"]?.intValue()
        val category = external["category"]?.intValue()
        val url = external.stringValue("url")
        val isSteam = source == STEAM_EXTERNAL_GAME_CATEGORY ||
            category == STEAM_EXTERNAL_GAME_CATEGORY ||
            external.stringValue("name")?.equals("Steam", ignoreCase = true) == true
        if (isSteam) {
            val uid = external.stringValue("uid") ?: url
            extractSteamAppId(uid)?.let { return it }
        }
        if (url?.contains("store.steampowered.com/app/", ignoreCase = true) == true) {
            extractSteamAppId(url)?.let { return it }
        }
    }

    (obj["websites"] as? JsonArray)?.forEach { item ->
        val website = item as? JsonObject ?: return@forEach
        val category = website["category"]?.intValue()
        val url = website.stringValue("url")
        val isSteam = category == STEAM_WEBSITE_CATEGORY ||
            url?.contains("store.steampowered.com", ignoreCase = true) == true ||
            url?.contains("steampowered.com/app/", ignoreCase = true) == true
        if (isSteam) {
            extractSteamAppId(url)?.let { return it }
        }
    }

    return null
}

internal fun extractSteamAppId(raw: String?): Int? {
    val value = raw?.trim().orEmpty()
    if (value.isEmpty()) return null
    if (value.all { it.isDigit() }) return value.toIntOrNull()?.takeIf { it > 0 }
    val marker = "/app/"
    val markerIndex = value.indexOf(marker, ignoreCase = true)
    if (markerIndex >= 0) {
        val digits = value.substring(markerIndex + marker.length)
            .takeWhile { it.isDigit() }
        return digits.toIntOrNull()?.takeIf { it > 0 }
    }
    return null
}

private fun JsonElement.booleanValue(): Boolean? = when (this) {
    is JsonNull -> null
    is JsonPrimitive -> when (contentOrNull?.trim()?.lowercase()) {
        "true", "1" -> true
        "false", "0" -> false
        else -> null
    }
    else -> null
}

private val SEARCH_LIST_KEYS = listOf("results", "games", "data", "items")
private val DETAIL_WRAPPER_KEYS = listOf("game", "data", "games", "results")
private const val STEAM_EXTERNAL_GAME_CATEGORY = 1
private const val STEAM_WEBSITE_CATEGORY = 13
private const val MAX_RELATED_GAMES = 24
private const val MAX_SIMILAR_GAMES = 16

private fun isMainJsonGame(obj: JsonObject): Boolean {
    val versionParent = obj["version_parent"]
    if (versionParent != null && versionParent !is JsonNull) return false
    val gameType = obj["game_type"]?.intValue()
    if (gameType != null && gameType !in MAIN_GAME_TYPE_IDS) return false
    return true
}

private val MAIN_GAME_TYPE_IDS = setOf(0, 8, 9, 10)

private fun relationFromCollectionGameType(gameType: Int?): String? = when (gameType) {
    0, 10, null -> "series"
    8 -> "remake"
    9 -> "remaster"
    else -> null
}

private val MOBILE_PLATFORM_IDS = setOf(34, 39, 55, 73, 74, 405, 415, 417)
internal val MOBILE_PLATFORM_NAMES = setOf(
    "android",
    "ios",
    "legacy mobile device",
    "mobile",
    "windows phone",
    "windows mobile",
    "blackberry os",
    "palm os",
    "watchos",
    "symbian",
    "j2me"
)

private fun isMobileOnlyJsonGame(obj: JsonObject): Boolean {
    val platforms = obj["platforms"] as? JsonArray ?: return false
    if (platforms.isEmpty()) return false
    return platforms.all { entry ->
        when (entry) {
            is JsonPrimitive -> {
                val id = entry.intValue()
                val name = entry.stringOrNull()?.lowercase()
                (id != null && id in MOBILE_PLATFORM_IDS) ||
                    (name != null && name in MOBILE_PLATFORM_NAMES)
            }
            is JsonObject -> {
                val id = entry["id"]?.intValue()
                val name = entry.stringValue("name")?.lowercase()
                (id != null && id in MOBILE_PLATFORM_IDS) ||
                    (name != null && name in MOBILE_PLATFORM_NAMES)
            }
            else -> false
        }
    }
}

private const val EROTIC_THEME_ID = 42

private val NSFW_TITLE_SUBSTRING_REGEX = Regex(
    "(?:hentai|futanari|ahegao|nukige|eroge)",
    RegexOption.IGNORE_CASE
)

private val NSFW_TITLE_WORD_REGEX = Regex(
    "(?:^|[^a-z0-9])(?:porn(?:o|ography)?|oppai|yiff|milf|bdsm|nsfw|xxx|lewd|ecchi|18\\+|adults?\\s+only|strip\\s+(?:poker|blackjack|mahjong|puzzle)|sex\\s+(?:with|simulator|game|chess|puzzle|clicker|fantasy|hotel|shop|club|party|beach|island|stories?|dungeon|academy|school|world|life|room|doll|toys?))(?=\$|[^a-z0-9])",
    RegexOption.IGNORE_CASE
)

internal fun isNsfwTitle(name: String?): Boolean {
    if (name.isNullOrBlank()) return false
    return NSFW_TITLE_SUBSTRING_REGEX.containsMatchIn(name) ||
        NSFW_TITLE_WORD_REGEX.containsMatchIn(name)
}

internal fun isNsfwJsonGame(obj: JsonObject): Boolean {
    val themes = obj["themes"] as? JsonArray
    val hasEroticTheme = themes?.any { entry ->
        when (entry) {
            is JsonPrimitive -> {
                entry.intValue() == EROTIC_THEME_ID ||
                    entry.stringOrNull()?.equals("erotic", ignoreCase = true) == true
            }
            is JsonObject -> {
                entry["id"]?.intValue() == EROTIC_THEME_ID ||
                    entry.stringValue("name")?.equals("erotic", ignoreCase = true) == true
            }
            else -> false
        }
    } == true
    return hasEroticTheme || isNsfwTitle(obj.stringValue("name"))
}
