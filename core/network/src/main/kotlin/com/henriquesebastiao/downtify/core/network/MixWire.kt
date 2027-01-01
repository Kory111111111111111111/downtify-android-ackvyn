package com.henriquesebastiao.downtify.core.network

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** Wire-only helpers: download objects remain untouched; lookup alone adds normalized names. */
object MixWire {
    fun lookup(songs: List<String>): JsonObject = buildJsonObject {
        put("detailed", true)
        put(
            "songs",
            JsonArray(
                songs.map { raw ->
                    val obj = NetworkJson.parseToJsonElement(raw) as JsonObject
                    val song = requireNotNull(CatalogJson.song(obj))
                    JsonObject(obj + mapOf("artist" to JsonPrimitive(song.artist), "name" to JsonPrimitive(song.title)))
                },
            ),
        )
    }

    fun matches(answer: JsonObject, count: Int): Map<Int, String> {
        val matches = answer["matches"] as? JsonArray ?: error("Detailed library lookup is unavailable")
        return matches.mapNotNull { match(it, count) }.toMap()
    }

    private fun match(item: JsonElement, count: Int): Pair<Int, String>? {
        val obj = item as? JsonObject ?: return null
        val index = (obj["input_index"] as? JsonPrimitive)?.intOrNull ?: return null
        val row = obj["row"] as? JsonObject ?: return null
        val file = (row["file"] as? JsonPrimitive)?.content.orEmpty()
        return if (index in 0 until count && file.isNotBlank()) index to file else null
    }

    fun fetch(songs: List<String>): JsonObject = buildJsonObject {
        put("songs", JsonArray(songs.map(NetworkJson::parseToJsonElement)))
        put("generate_m3u", false)
        put("skip_if_in_library", true)
    }
}
