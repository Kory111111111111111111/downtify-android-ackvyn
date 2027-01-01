package com.henriquesebastiao.downtify.core.player.castv2

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * A CastV2 `CastMessage` protobuf packet (7 fields, wire-encoded without a protobuf runtime).
 */
internal data class CastV2Message(
    val sourceId: String,
    val destinationId: String,
    val namespace: String,
    val payloadUtf8: String? = null,
    val payloadBinary: ByteArray? = null,
    val protocolVersion: Int = PROTOCOL_VERSION_CASTV2_1_0,
) {
    val payloadType: Int get() = if (payloadBinary != null) PAYLOAD_TYPE_BINARY else PAYLOAD_TYPE_STRING

    companion object {
        const val PROTOCOL_VERSION_CASTV2_1_0 = 0
        const val PAYLOAD_TYPE_STRING = 0
        const val PAYLOAD_TYPE_BINARY = 1
    }
}

/**
 * Pure-Kotlin length-prefixed protobuf wire encoder/decoder for CastV2 `CastMessage`.
 *
 * Schema (`cast_channel.proto`):
 * - 1: protocol_version (varint / enum)
 * - 2: source_id (string)
 * - 3: destination_id (string)
 * - 4: namespace (string)
 * - 5: payload_type (varint / enum)
 * - 6: payload_utf8 (string)
 * - 7: payload_binary (bytes)
 */
internal object CastV2Framing {
    private const val WIRE_VARINT = 0
    private const val WIRE_LENGTH_DELIMITED = 2
    private const val MAX_FRAME_BYTES = 256 * 1024

    fun encode(message: CastV2Message): ByteArray {
        val out = ByteArrayOutputStream()
        writeVarintField(out, 1, message.protocolVersion)
        writeBytesField(out, 2, message.sourceId.toByteArray(Charsets.UTF_8))
        writeBytesField(out, 3, message.destinationId.toByteArray(Charsets.UTF_8))
        writeBytesField(out, 4, message.namespace.toByteArray(Charsets.UTF_8))
        writeVarintField(out, 5, message.payloadType)
        message.payloadUtf8?.let { writeBytesField(out, 6, it.toByteArray(Charsets.UTF_8)) }
        message.payloadBinary?.let { writeBytesField(out, 7, it) }
        return out.toByteArray()
    }

    fun writeFrame(output: OutputStream, message: CastV2Message) {
        val body = encode(message)
        if (body.size > MAX_FRAME_BYTES) {
            throw IOException("CastV2 frame exceeds max size (${body.size} bytes)")
        }
        val header = byteArrayOf(
            ((body.size ushr 24) and 0xFF).toByte(),
            ((body.size ushr 16) and 0xFF).toByte(),
            ((body.size ushr 8) and 0xFF).toByte(),
            (body.size and 0xFF).toByte(),
        )
        output.write(header)
        output.write(body)
        output.flush()
    }

    fun readFrame(input: InputStream): CastV2Message {
        val data = DataInputStream(input)
        val length = data.readInt()
        if (length <= 0 || length > MAX_FRAME_BYTES) {
            throw IOException("Invalid CastV2 frame length: $length")
        }
        val body = ByteArray(length)
        data.readFully(body)
        return decode(body)
    }

    fun decode(bytes: ByteArray): CastV2Message {
        var pos = 0
        var protocolVersion = CastV2Message.PROTOCOL_VERSION_CASTV2_1_0
        var sourceId = ""
        var destinationId = ""
        var namespace = ""
        var payloadType = CastV2Message.PAYLOAD_TYPE_STRING
        var payloadUtf8: String? = null
        var payloadBinary: ByteArray? = null

        while (pos < bytes.size) {
            val (tag, nextPos) = readVarint(bytes, pos)
            pos = nextPos
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            when (wireType) {
                WIRE_VARINT -> {
                    val (value, afterVal) = readVarint(bytes, pos)
                    pos = afterVal
                    when (fieldNumber) {
                        1 -> protocolVersion = value.toInt()
                        5 -> payloadType = value.toInt()
                    }
                }

                WIRE_LENGTH_DELIMITED -> {
                    val (lenLong, afterLen) = readVarint(bytes, pos)
                    val len = lenLong.toInt()
                    if (len < 0 || afterLen + len > bytes.size) {
                        throw IOException("Truncated CastV2 length-delimited field $fieldNumber")
                    }
                    val slice = bytes.copyOfRange(afterLen, afterLen + len)
                    pos = afterLen + len
                    when (fieldNumber) {
                        2 -> sourceId = slice.toString(Charsets.UTF_8)
                        3 -> destinationId = slice.toString(Charsets.UTF_8)
                        4 -> namespace = slice.toString(Charsets.UTF_8)
                        6 -> payloadUtf8 = slice.toString(Charsets.UTF_8)
                        7 -> payloadBinary = slice
                    }
                }

                else -> throw IOException("Unsupported CastV2 wire type: $wireType")
            }
        }
        return CastV2Message(
            sourceId = sourceId,
            destinationId = destinationId,
            namespace = namespace,
            payloadUtf8 = if (payloadType == CastV2Message.PAYLOAD_TYPE_STRING) payloadUtf8 else null,
            payloadBinary = if (payloadType == CastV2Message.PAYLOAD_TYPE_BINARY) payloadBinary else null,
            protocolVersion = protocolVersion,
        )
    }

    private fun writeVarintField(out: ByteArrayOutputStream, fieldNumber: Int, value: Int) {
        writeVarint(out, ((fieldNumber shl 3) or WIRE_VARINT).toLong())
        writeVarint(out, value.toLong() and 0xFFFFFFFFL)
    }

    private fun writeBytesField(out: ByteArrayOutputStream, fieldNumber: Int, value: ByteArray) {
        writeVarint(out, ((fieldNumber shl 3) or WIRE_LENGTH_DELIMITED).toLong())
        writeVarint(out, value.size.toLong())
        out.write(value)
    }

    private fun writeVarint(out: ByteArrayOutputStream, raw: Long) {
        var v = raw
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                out.write(v.toInt())
                return
            }
            out.write(((v and 0x7FL) or 0x80L).toInt())
            v = v ushr 7
        }
    }

    private fun readVarint(bytes: ByteArray, start: Int): Pair<Long, Int> {
        var result = 0L
        var shift = 0
        var pos = start
        while (pos < bytes.size && shift < 64) {
            val b = bytes[pos++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result to pos
            shift += 7
        }
        throw IOException("Malformed CastV2 varint")
    }
}
