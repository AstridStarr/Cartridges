// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.remote

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

@Serializable
data class ProxyIgdbVideoDto(
    val name: String? = null,
    @SerialName("video_id") val videoId: String? = null
)

@Serializable
data class ProxyIgdbImageDto(
    @SerialName("image_id") val imageId: String? = null,
    val url: String? = null
)

@Serializable
data class ProxyIgdbGameDto(
    val id: Long,
    val name: String = "",
    val summary: String? = null,
    val storyline: String? = null,
    @SerialName("cover_image_id") val coverImageId: String? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
    @SerialName("image_id") val imageId: String? = null,
    @Serializable(with = FlexibleImageSerializer::class)
    val cover: ProxyIgdbImageDto? = null,
    @Serializable(with = FlexibleImageListSerializer::class)
    val screenshots: List<ProxyIgdbImageDto> = emptyList(),
    @Serializable(with = FlexibleImageListSerializer::class)
    val artworks: List<ProxyIgdbImageDto> = emptyList(),
    val videos: List<ProxyIgdbVideoDto> = emptyList(),
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("first_release_date") val firstReleaseDate: Long? = null,
    val year: Int? = null,
    @Serializable(with = FlexibleNameListSerializer::class)
    val genres: List<String> = emptyList(),
    @Serializable(with = FlexibleNameListSerializer::class)
    val platforms: List<String> = emptyList(),
    @Serializable(with = FlexibleNameListSerializer::class)
    val developers: List<String> = emptyList(),
    @Serializable(with = FlexibleNameListSerializer::class)
    val publishers: List<String> = emptyList(),
    @SerialName("involved_companies")
    val involvedCompanies: List<ProxyIgdbInvolvedCompanyDto> = emptyList(),
    val rating: Float? = null,
    @SerialName("aggregated_rating") val aggregatedRating: Float? = null,
    @SerialName("total_rating") val totalRating: Float? = null,
    @SerialName("steam_app_id")
    @Serializable(with = FlexibleNullableIntSerializer::class)
    val steamAppId: Int? = null,
    @SerialName("time_to_beat")
    val timeToBeat: ProxyIgdbTimeToBeatDto? = null,
    @SerialName("related_games")
    @Serializable(with = FlexibleRelatedGameListSerializer::class)
    val relatedGames: List<ProxyIgdbRelatedGameDto> = emptyList(),
    @SerialName("similar_games")
    @Serializable(with = FlexibleRelatedGameListSerializer::class)
    val similarGames: List<ProxyIgdbRelatedGameDto> = emptyList(),
    @SerialName("game_type") val gameType: Int? = null,
    val url: String? = null
)


@Serializable
data class ProxyIgdbCompanyDto(
    val name: String? = null
)

@Serializable
data class ProxyIgdbInvolvedCompanyDto(
    val company: ProxyIgdbCompanyDto? = null,
    @SerialName("company_name") val companyName: String? = null,
    val developer: Boolean? = null,
    val publisher: Boolean? = null
)

@Serializable
data class ProxyIgdbTimeToBeatDto(
    @Serializable(with = FlexibleNullableIntSerializer::class)
    val hastily: Int? = null,
    @Serializable(with = FlexibleNullableIntSerializer::class)
    val normally: Int? = null,
    @Serializable(with = FlexibleNullableIntSerializer::class)
    val completely: Int? = null,
    @Serializable(with = FlexibleNullableIntSerializer::class)
    val count: Int? = null
)

@Serializable
data class ProxyIgdbRelatedGameDto(
    val id: Long = 0L,
    val name: String = "",
    @SerialName("cover_image_id") val coverImageId: String? = null,
    @SerialName("first_release_date") val firstReleaseDate: Long? = null,
    val relation: String = ""
)

@Serializable
data class ProxyIgdbSearchResponse(
    val results: List<ProxyIgdbGameDto> = emptyList(),
    val total: Int? = null,
    val limit: Int? = null,
    val offset: Int? = null,
    @SerialName("has_more") val hasMore: Boolean? = null,
    @SerialName("next_offset") val nextOffset: Int? = null
)

data class ProxyIgdbHomeResponse(
    val trending: List<ProxyIgdbGameDto> = emptyList(),
    val topRated: List<ProxyIgdbGameDto> = emptyList(),
    val mostAnticipated: List<ProxyIgdbGameDto> = emptyList(),
    val generatedAt: Long? = null
)

internal object FlexibleImageSerializer : KSerializer<ProxyIgdbImageDto?> {
    override val descriptor: SerialDescriptor =
        ProxyIgdbImageDto.serializer().descriptor.nullable

    override fun deserialize(decoder: Decoder): ProxyIgdbImageDto? {
        val input = decoder as? JsonDecoder
            ?: throw SerializationException("FlexibleImageSerializer requires JSON")
        return decodeImage(input.decodeJsonElement())
    }

    override fun serialize(encoder: Encoder, value: ProxyIgdbImageDto?) {
        val output = encoder as? JsonEncoder
            ?: throw SerializationException("FlexibleImageSerializer requires JSON")
        output.encodeJsonElement(
            if (value == null) {
                JsonNull
            } else {
                buildJsonObject {
                    value.imageId?.let { put("image_id", it) }
                    value.url?.let { put("url", it) }
                }
            }
        )
    }
}

internal object FlexibleImageListSerializer : KSerializer<List<ProxyIgdbImageDto>> {
    override val descriptor: SerialDescriptor =
        ListSerializer(ProxyIgdbImageDto.serializer()).descriptor

    override fun deserialize(decoder: Decoder): List<ProxyIgdbImageDto> {
        val input = decoder as? JsonDecoder
            ?: throw SerializationException("FlexibleImageListSerializer requires JSON")
        return when (val element = input.decodeJsonElement()) {
            is JsonNull -> emptyList()
            is JsonArray -> element.mapNotNull(::decodeImage)
            else -> listOfNotNull(decodeImage(element))
        }
    }

    override fun serialize(encoder: Encoder, value: List<ProxyIgdbImageDto>) {
        val output = encoder as? JsonEncoder
            ?: throw SerializationException("FlexibleImageListSerializer requires JSON")
        output.encodeJsonElement(
            buildJsonArray {
                value.forEach { image ->
                    add(
                        buildJsonObject {
                            image.imageId?.let { put("image_id", it) }
                            image.url?.let { put("url", it) }
                        }
                    )
                }
            }
        )
    }
}

internal object FlexibleNameListSerializer : KSerializer<List<String>> {
    override val descriptor: SerialDescriptor =
        ListSerializer(String.serializer()).descriptor

    override fun deserialize(decoder: Decoder): List<String> {
        val input = decoder as? JsonDecoder
            ?: throw SerializationException("FlexibleNameListSerializer requires JSON")
        return when (val element = input.decodeJsonElement()) {
            is JsonNull -> emptyList()
            is JsonArray -> element.mapNotNull(::decodeName)
            is JsonPrimitive -> element.stringOrNull()?.let(::listOf).orEmpty()
            is JsonObject -> decodeName(element)?.let(::listOf).orEmpty()
        }
    }

    override fun serialize(encoder: Encoder, value: List<String>) {
        val output = encoder as? JsonEncoder
            ?: throw SerializationException("FlexibleNameListSerializer requires JSON")
        output.encodeJsonElement(JsonArray(value.map(::JsonPrimitive)))
    }
}

internal object FlexibleRelatedGameListSerializer : KSerializer<List<ProxyIgdbRelatedGameDto>> {
    override val descriptor: SerialDescriptor =
        ListSerializer(ProxyIgdbRelatedGameDto.serializer()).descriptor

    override fun deserialize(decoder: Decoder): List<ProxyIgdbRelatedGameDto> {
        val input = decoder as? JsonDecoder
            ?: throw SerializationException("FlexibleRelatedGameListSerializer requires JSON")
        return when (val element = input.decodeJsonElement()) {
            is JsonNull -> emptyList()
            is JsonArray -> element.mapNotNull(::decodeRelatedGame)
            is JsonObject -> listOfNotNull(decodeRelatedGame(element))
            else -> emptyList()
        }
    }

    override fun serialize(encoder: Encoder, value: List<ProxyIgdbRelatedGameDto>) {
        val output = encoder as? JsonEncoder
            ?: throw SerializationException("FlexibleRelatedGameListSerializer requires JSON")
        output.encodeJsonElement(
            buildJsonArray {
                value.forEach { ref ->
                    add(
                        buildJsonObject {
                            put("id", ref.id)
                            put("name", ref.name)
                            ref.coverImageId?.let { put("cover_image_id", it) }
                            ref.firstReleaseDate?.let { put("first_release_date", it) }
                            put("relation", ref.relation)
                        }
                    )
                }
            }
        )
    }
}

private fun decodeRelatedGame(element: JsonElement): ProxyIgdbRelatedGameDto? {
    val obj = element as? JsonObject ?: return null
    val id = obj["id"]?.longValue()?.takeIf { it > 0L } ?: return null
    val name = obj.stringValue("name") ?: return null
    val coverImageId = obj.stringValue("cover_image_id")
        ?: obj.stringValue("image_id")
        ?: (obj["cover"] as? JsonObject)?.stringValue("image_id")
    val firstReleaseDate = obj["first_release_date"]?.longValue()
    val relation = obj.stringValue("relation").orEmpty()
    return ProxyIgdbRelatedGameDto(
        id = id,
        name = name,
        coverImageId = coverImageId,
        firstReleaseDate = firstReleaseDate,
        relation = relation
    )
}

internal object FlexibleNullableIntSerializer : KSerializer<Int?> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleNullableInt", PrimitiveKind.INT).nullable

    override fun deserialize(decoder: Decoder): Int? {
        val input = decoder as? JsonDecoder
            ?: throw SerializationException("FlexibleNullableIntSerializer requires JSON")
        return decodeInt(input.decodeJsonElement())
    }

    override fun serialize(encoder: Encoder, value: Int?) {
        val output = encoder as? JsonEncoder
            ?: throw SerializationException("FlexibleNullableIntSerializer requires JSON")
        output.encodeJsonElement(if (value == null) JsonNull else JsonPrimitive(value))
    }
}

private fun decodeImage(element: JsonElement): ProxyIgdbImageDto? = when (element) {
    is JsonNull -> null
    is JsonPrimitive -> element.stringOrNull()?.let { value ->
        if (value.startsWith("http://", ignoreCase = true) ||
            value.startsWith("https://", ignoreCase = true)
        ) {
            ProxyIgdbImageDto(url = value)
        } else {
            ProxyIgdbImageDto(imageId = value)
        }
    }
    is JsonObject -> {
        val imageId = element.stringValue("image_id")
            ?: element.stringValue("imageId")
            ?: element.stringValue("id")
        val url = element.stringValue("url")
        if (imageId == null && url == null) null else ProxyIgdbImageDto(imageId, url)
    }
    is JsonArray -> element.firstOrNull()?.let(::decodeImage)
}

private fun decodeName(element: JsonElement): String? = when (element) {
    is JsonNull -> null
    is JsonPrimitive -> element.stringOrNull()
    is JsonObject -> element.stringValue("name")
        ?: element.stringValue("title")
        ?: element.stringValue("value")
    is JsonArray -> element.firstOrNull()?.let(::decodeName)
}

private fun decodeInt(element: JsonElement): Int? = when (element) {
    is JsonNull -> null
    is JsonPrimitive -> element.intOrNull
        ?: element.contentOrNull?.trim()?.toIntOrNull()
        ?: element.contentOrNull?.trim()?.toDoubleOrNull()?.toInt()
    else -> null
}

internal fun JsonElement.floatValue(): Float? = when (this) {
    is JsonNull -> null
    is JsonPrimitive -> floatOrNull ?: contentOrNull?.trim()?.toFloatOrNull()
    else -> null
}

internal fun JsonElement.intValue(): Int? = decodeInt(this)

internal fun JsonElement.longValue(): Long? = when (this) {
    is JsonNull -> null
    is JsonPrimitive -> contentOrNull?.trim()?.toLongOrNull()
        ?: contentOrNull?.trim()?.toDoubleOrNull()?.toLong()
    else -> null
}

internal fun JsonElement.stringOrNull(): String? = when (this) {
    is JsonNull -> null
    is JsonPrimitive -> contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    else -> null
}

internal fun JsonObject.stringValue(key: String): String? = this[key]?.stringOrNull()
