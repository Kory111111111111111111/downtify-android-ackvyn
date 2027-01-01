package com.henriquesebastiao.downtify.core.network

import com.henriquesebastiao.downtify.core.network.dto.ServerInfoDto
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MixContractTest {
    private val raw = """
        {"song_id":"source-a","name":"Song","artists":["Artist"],"source":"youtube",
         "future":{"keep":true}}
    """.trimIndent()

    @Test
    fun `fetch preserves opaque source payload and never creates an imported playlist`() {
        val body = MixWire.fetch(listOf(raw))
        assertEquals(NetworkJson.parseToJsonElement(raw), body.getValue("songs").jsonArray.single())
        assertEquals("false", body.getValue("generate_m3u").jsonPrimitive.content)
        assertEquals("true", body.getValue("skip_if_in_library").jsonPrimitive.content)
        assertFalse(body.containsKey("playlist_url"))
        assertFalse(body.containsKey("playlist_name"))
    }

    @Test
    fun `lookup carries source identity plus normalized title artist and explicit detailed flag`() {
        val body = MixWire.lookup(listOf(raw))
        val song = body.getValue("songs").jsonArray.single().jsonObject
        assertEquals("source-a", song.getValue("song_id").jsonPrimitive.content)
        assertEquals("Artist", song.getValue("artist").jsonPrimitive.content)
        assertEquals("Song", song.getValue("name").jsonPrimitive.content)
        assertEquals("true", body.getValue("detailed").jsonPrimitive.content)
        val reply = NetworkJson.parseToJsonElement(
            """{"matches":[{"input_index":0,"row":{"file":"Artist/Song.opus"}},
                {"input_index":4,"row":{"file":"other"}}]}""",
        ) as JsonObject
        assertEquals(mapOf(0 to "Artist/Song.opus"), MixWire.matches(reply, 1))
    }

    @Test(expected = IllegalStateException::class)
    fun `older lookup shapes fail closed instead of trusting a positional guess`() {
        MixWire.matches(JsonObject(mapOf("rows" to JsonArray(emptyList()))), 1)
    }

    @Test
    fun `capability and library policy survive persisted server info round trip`() {
        val dto = NetworkJson.decodeFromString<ServerInfoDto>(
            """{"library_only":true,"capabilities":{"playlist_editing":true}}""",
        )
        val model = dto.toModel()
        assertTrue(model.libraryOnly)
        assertTrue(model.capabilities.playlistEditing)
        val restored = NetworkJson.decodeFromString<ServerInfoDto>(
            NetworkJson.encodeToString(ServerInfoDto.from(model)),
        ).toModel()
        assertEquals(model, restored)
        assertFalse(NetworkJson.decodeFromString<ServerInfoDto>("{}").toModel().capabilities.playlistEditing)
    }
}
