package com.henriquesebastiao.downtify.core.player.castv2

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CastV2FramingTest {
    @Test fun `round-trips UTF-8 JSON CastV2 frame cleanly`() {
        val original = CastV2Message(
            sourceId = "sender-1234",
            destinationId = "receiver-0",
            namespace = CastV2Protocol.NS_MEDIA,
            payloadUtf8 = """{"type":"QUEUE_LOAD","requestId":7,"title":"CHILLIN ♪"}""",
        )
        val buffer = ByteArrayOutputStream()
        CastV2Framing.writeFrame(buffer, original)

        val decoded = CastV2Framing.readFrame(ByteArrayInputStream(buffer.toByteArray()))
        assertEquals(original.sourceId, decoded.sourceId)
        assertEquals(original.destinationId, decoded.destinationId)
        assertEquals(original.namespace, decoded.namespace)
        assertEquals(original.payloadUtf8, decoded.payloadUtf8)
        assertNull(decoded.payloadBinary)
        assertEquals(CastV2Message.PROTOCOL_VERSION_CASTV2_1_0, decoded.protocolVersion)
    }

    @Test fun `round-trips binary CastV2 frame cleanly`() {
        val bytes = byteArrayOf(0x01, 0x02, 0x7F, 0x42)
        val original = CastV2Message(
            sourceId = "sender-0",
            destinationId = "receiver-0",
            namespace = "urn:x-cast:com.google.cast.tp.deviceauth",
            payloadBinary = bytes,
        )
        val encoded = CastV2Framing.encode(original)
        val decoded = CastV2Framing.decode(encoded)
        assertArrayEquals(bytes, decoded.payloadBinary)
        assertNull(decoded.payloadUtf8)
    }

    @Test(expected = IOException::class)
    fun `rejects oversized frame header`() {
        val bogus = byteArrayOf(0x7F, 0x00, 0x00, 0x00)
        CastV2Framing.readFrame(ByteArrayInputStream(bogus))
    }
}
