package com.henriquesebastiao.downtify.core.player.castv2

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CastV2ProtocolTest {
    @Test fun `builds QUEUE_LOAD with signed cover art, MIME type, and queue name`() {
        val payload = CastV2Protocol.queueLoad(
            requestId = 4,
            items = listOf(
                CastV2QueueItem(
                    streamUrl = "http://192.168.1.20:8000/api/v1/tracks/t1/stream?sig=abc",
                    contentType = "audio/flac",
                    title = "Big Tymers",
                    artist = "88GLAM",
                    album = "Reloaded",
                    coverUrl = "http://192.168.1.20:8000/api/v1/tracks/t1/cover?size=600&sig=xyz",
                ),
            ),
            startIndex = 0,
            startPositionSec = 42.5,
            repeatMode = "REPEAT_ALL",
            queueTitle = "CHILLIN",
        )
        val json = JSONObject(payload)
        assertEquals("QUEUE_LOAD", json.getString("type"))
        assertEquals(4, json.getInt("requestId"))
        assertEquals("REPEAT_ALL", json.getString("repeatMode"))
        assertEquals(42.5, json.getDouble("currentTime"), 0.001)
        assertEquals("CHILLIN", json.getJSONObject("queueData").getString("name"))

        val item = json.getJSONArray("items").getJSONObject(0)
        val media = item.getJSONObject("media")
        assertEquals("audio/flac", media.getString("contentType"))
        val meta = media.getJSONObject("metadata")
        assertEquals(3, meta.getInt("metadataType"))
        assertEquals("Big Tymers", meta.getString("title"))
        assertEquals(
            "http://192.168.1.20:8000/api/v1/tracks/t1/cover?size=600&sig=xyz",
            meta.getJSONArray("images").getJSONObject(0).getString("url"),
        )
    }

    @Test fun `parses RECEIVER_STATUS and MEDIA_STATUS with receiver itemIds`() {
        val receiverJson = """
            {
              "type": "RECEIVER_STATUS",
              "status": {
                "volume": { "level": 0.65, "muted": false },
                "applications": [
                  { "appId": "CC1AD845", "sessionId": "sess-1", "transportId": "web-42" }
                ]
              }
            }
        """.trimIndent()
        val receiver = CastV2Protocol.parseReceiverStatus(receiverJson)
        assertNotNull(receiver)
        requireNotNull(receiver)
        assertEquals("web-42", receiver.transportId)
        assertEquals("sess-1", receiver.sessionId)
        assertEquals(0.65f, receiver.volumeLevel, 0.001f)
        assertFalse(receiver.muted)

        val mediaJson = """
            {
              "type": "MEDIA_STATUS",
              "status": [
                {
                  "mediaSessionId": 99,
                  "playerState": "PLAYING",
                  "currentTime": 18.25,
                  "currentItemId": 102,
                  "media": { "duration": 210.0 },
                  "items": [
                    { "itemId": 101 },
                    { "itemId": 102 },
                    { "itemId": 103 }
                  ]
                }
              ]
            }
        """.trimIndent()
        val media = CastV2Protocol.parseMediaStatus(mediaJson)
        assertNotNull(media)
        requireNotNull(media)
        assertEquals(99L, media.mediaSessionId)
        assertEquals("PLAYING", media.playerState)
        assertEquals(102, media.currentItemId)
        assertEquals(listOf(101, 102, 103), media.itemIds)
        assertEquals(210.0, media.durationSec ?: 0.0, 0.001)
    }
}
