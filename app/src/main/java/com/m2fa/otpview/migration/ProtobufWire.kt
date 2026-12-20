package com.m2fa.otpview.migration

import java.io.ByteArrayOutputStream

/**
 * Minimal zero-dependency Protobuf wire reader & writer for Google Authenticator
 * MigrationPayload (supports wire types 0, 1, 2, 5 and safely skips unknown fields).
 */
internal class ProtobufReader(
    private val data: ByteArray,
    private val start: Int = 0,
    private val end: Int = data.size
) {
    private var pos: Int = start

    fun hasNext(): Boolean = pos < end

    fun readTag(): Int {
        val raw = readVarint64()
        if (raw < 0 || raw > Int.MAX_VALUE.toLong()) {
            throw ProtobufException("Invalid protobuf tag")
        }
        return raw.toInt()
    }

    fun readVarint64(): Long {
        var result = 0L
        var shift = 0
        while (shift < 64) {
            if (pos >= end) throw ProtobufException("Truncated varint")
            val b = data[pos++].toInt() and 0xFF
            result = result or ((b.toLong() and 0x7FL) shl shift)
            if ((b and 0x80) == 0) {
                return result
            }
            shift += 7
        }
        throw ProtobufException("Malformed varint")
    }

    fun readVarint32(): Int = readVarint64().toInt()

    fun readBytes(): ByteArray {
        val length = readVarint32()
        if (length < 0 || pos + length > end) {
            throw ProtobufException("Invalid length-delimited field: $length")
        }
        val slice = data.copyOfRange(pos, pos + length)
        pos += length
        return slice
    }

    fun readString(): String = String(readBytes(), Charsets.UTF_8)

    fun skipField(wireType: Int) {
        when (wireType) {
            0 -> readVarint64()
            1 -> {
                if (pos + 8 > end) throw ProtobufException("Truncated 64-bit field")
                pos += 8
            }
            2 -> {
                val length = readVarint32()
                if (length < 0 || pos + length > end) {
                    throw ProtobufException("Truncated length-delimited field")
                }
                pos += length
            }
            5 -> {
                if (pos + 4 > end) throw ProtobufException("Truncated 32-bit field")
                pos += 4
            }
            else -> throw ProtobufException("Unsupported wire type: $wireType")
        }
    }
}

internal class ProtobufWriter {
    private val out = ByteArrayOutputStream()

    fun writeVarintField(fieldNumber: Int, value: Long) {
        writeTag(fieldNumber, 0)
        writeRawVarint64(value)
    }

    fun writeBytesField(fieldNumber: Int, bytes: ByteArray) {
        writeTag(fieldNumber, 2)
        writeRawVarint64(bytes.size.toLong())
        out.write(bytes)
    }

    fun writeStringField(fieldNumber: Int, text: String) {
        writeBytesField(fieldNumber, text.toByteArray(Charsets.UTF_8))
    }

    fun toByteArray(): ByteArray = out.toByteArray()

    private fun writeTag(fieldNumber: Int, wireType: Int) {
        writeRawVarint64(((fieldNumber shl 3) or wireType).toLong())
    }

    private fun writeRawVarint64(value: Long) {
        var v = value
        while ((v and 0x7FL.inv()) != 0L) {
            out.write(((v.toInt() and 0x7F) or 0x80))
            v = v ushr 7
        }
        out.write(v.toInt() and 0x7F)
    }
}

internal class ProtobufException(message: String) : Exception(message)
