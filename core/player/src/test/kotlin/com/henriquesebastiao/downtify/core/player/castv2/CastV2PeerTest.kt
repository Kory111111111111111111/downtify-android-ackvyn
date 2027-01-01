package com.henriquesebastiao.downtify.core.player.castv2

import java.net.InetAddress
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CastV2PeerTest {
    @Test fun `only unicast LAN addresses are accepted`() {
        listOf("192.168.1.2", "10.0.0.2", "172.16.0.2", "169.254.1.2", "fe80::1", "fd12::1").forEach {
            assertTrue(it, CastV2Peer.isLanAddress(InetAddress.getByName(it)))
        }
        listOf("8.8.8.8", "127.0.0.1", "0.0.0.0", "224.0.0.1", "::1", "::", "ff02::1", "2001:4860:4860::8888").forEach {
            assertFalse(it, CastV2Peer.isLanAddress(InetAddress.getByName(it)))
        }
    }

    @Test fun `status frames must come from their namespace peer and target this sender`() {
        val media = CastV2Message("transport-1", "sender-1", CastV2Protocol.NS_MEDIA, "{}")
        assertTrue(CastV2Peer.accepts(media, "sender-1", "transport-1"))
        assertFalse(CastV2Peer.accepts(media.copy(sourceId = "other-app"), "sender-1", "transport-1"))
        assertFalse(CastV2Peer.accepts(media.copy(destinationId = "other-sender"), "sender-1", "transport-1"))
        assertFalse(CastV2Peer.accepts(media, "sender-1", null))
        val receiver = media.copy(sourceId = CastV2Protocol.RECEIVER_ID, namespace = CastV2Protocol.NS_RECEIVER)
        assertTrue(CastV2Peer.accepts(receiver, "sender-1", null))
        assertFalse(CastV2Peer.accepts(receiver.copy(sourceId = "other-app"), "sender-1", "transport-1"))
    }
}
