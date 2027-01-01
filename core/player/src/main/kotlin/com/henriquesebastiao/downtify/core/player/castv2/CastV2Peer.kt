package com.henriquesebastiao.downtify.core.player.castv2

import java.net.InetAddress

/** Cast receivers use self-signed TLS; only connect to unicast LAN addresses. */
internal object CastV2Peer {
    fun isLanAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isMulticastAddress) return false
        val bytes = address.address
        val uniqueLocalIpv6 = bytes.size == 16 && (bytes[0].toInt() and 0xfe) == 0xfc
        return address.isSiteLocalAddress || address.isLinkLocalAddress || uniqueLocalIpv6
    }

    fun accepts(message: CastV2Message, senderId: String, transportId: String?): Boolean {
        if (message.destinationId != senderId && message.destinationId != "*") return false
        if (message.protocolVersion != CastV2Message.PROTOCOL_VERSION_CASTV2_1_0) return false
        return when (message.namespace) {
            CastV2Protocol.NS_HEARTBEAT, CastV2Protocol.NS_RECEIVER -> message.sourceId == CastV2Protocol.RECEIVER_ID

            CastV2Protocol.NS_MEDIA -> transportId != null && message.sourceId == transportId

            CastV2Protocol.NS_CONNECTION ->
                message.sourceId == CastV2Protocol.RECEIVER_ID ||
                    (transportId != null && message.sourceId == transportId)

            else -> false
        }
    }
}
