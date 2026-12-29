// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.local

import androidx.room.TypeConverter
import io.github.astridstarr.cartridges.domain.model.GameVideo
import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class Converters {
    @TypeConverter
    fun stringListToJson(value: List<String>): String = sharedJson.encodeToString(value)

    @TypeConverter
    fun jsonToStringList(value: String): List<String> {
        if (value.isBlank()) return emptyList()
        return runCatching {
            sharedJson.decodeFromString<List<String>>(value)
        }.getOrDefault(emptyList())
    }

    @TypeConverter
    fun timeToBeatToJson(value: IgdbTimeToBeat?): String? {
        if (value == null) return null
        return sharedJson.encodeToString(value)
    }

    @TypeConverter
    fun jsonToTimeToBeat(value: String?): IgdbTimeToBeat? {
        if (value.isNullOrBlank()) return null
        return runCatching {
            sharedJson.decodeFromString<IgdbTimeToBeat>(value)
        }.getOrNull()
    }

    @TypeConverter
    fun relatedGameRefListToJson(value: List<RelatedGameRef>): String {
        return sharedJson.encodeToString(value)
    }

    @TypeConverter
    fun jsonToRelatedGameRefList(value: String?): List<RelatedGameRef> {
        if (value.isNullOrBlank()) return emptyList()
        return runCatching {
            sharedJson.decodeFromString<List<RelatedGameRef>>(value)
        }.getOrDefault(emptyList())
    }

    @TypeConverter
    fun gameVideoListToJson(value: List<GameVideo>): String = sharedJson.encodeToString(value)

    @TypeConverter
    fun jsonToGameVideoList(value: String?): List<GameVideo> {
        if (value.isNullOrBlank()) return emptyList()
        return runCatching {
            sharedJson.decodeFromString<List<GameVideo>>(value)
        }.getOrDefault(emptyList())
    }

    private companion object {
        val sharedJson = Json { ignoreUnknownKeys = true }
    }
}
