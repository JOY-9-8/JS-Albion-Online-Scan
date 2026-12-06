package com.tnc.jsalbionscan.photon

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Bộ giải mã nhị phân Photon Protocol18 (GpBinaryV18) chuẩn Albion Online
 * (port trực tiếp từ Triky313/AlbionOnline-StatisticsAnalysis Protocol18Deserializer.cs).
 */
object Protocol18Decoder {

    data class DecodedMessage(
        val msgType: Int, // 2 = OpRequest, 3 = OpResponse, 4 = EventData
        val code: Int,
        val params: Map<Int, Any?>
    )

    private class Reader(private val data: ByteArray) {
        var pos: Int = 0

        fun remaining(): Int = data.size - pos

        fun checkCount(len: Int, minBytesPerElem: Int = 1): Int {
            if (len < 0 || len > 8192) throw IllegalStateException("Invalid len: $len")
            if (minBytesPerElem > 0 && len > remaining() / minBytesPerElem) {
                throw IllegalStateException("Len $len exceeds remaining ${remaining()}")
            }
            return len
        }

        fun readByte(): Int {
            if (pos >= data.size) throw IllegalStateException("EOF")
            return data[pos++].toInt() and 0xFF
        }

        fun readBytes(len: Int): ByteArray {
            if (len < 0 || len > remaining()) throw IllegalStateException("EOF")
            val out = data.copyOfRange(pos, pos + len)
            pos += len
            return out
        }

        fun readShortLE(): Short {
            val b0 = readByte()
            val b1 = readByte()
            return (b0 or (b1 shl 8)).toShort()
        }

        fun readUShortLE(): Int {
            val b0 = readByte()
            val b1 = readByte()
            return b0 or (b1 shl 8)
        }

        fun readFloatLE(): Float {
            val bytes = readBytes(4)
            return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).float
        }

        fun readDoubleLE(): Double {
            val bytes = readBytes(8)
            return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).double
        }

        fun readCompressedUInt32(): Long {
            var value = 0L
            var shift = 0
            while (shift != 35) {
                val cur = readByte()
                value = value or ((cur and 0x7F).toLong() shl shift)
                shift += 7
                if ((cur and 0x80) == 0) return value
            }
            return value
        }

        fun readCompressedUInt64(): Long {
            var value = 0L
            var shift = 0
            while (shift != 70) {
                val cur = readByte()
                value = value or ((cur and 0x7F).toLong() shl shift)
                shift += 7
                if ((cur and 0x80) == 0) return value
            }
            return value
        }

        fun readCompressedInt32(): Int {
            val u = readCompressedUInt32().toInt()
            return (u ushr 1) xor -(u and 1)
        }

        fun readCompressedInt64(): Long {
            val u = readCompressedUInt64()
            return (u ushr 1) xor -(u and 1L)
        }
    }

    fun decode(bytes: ByteArray): DecodedMessage? {
        if (bytes.size < 4) return null
        val r = Reader(bytes)
        return try {
            val magic = r.readByte()
            val rawType = if (magic == 0xF3 || magic == 0xFD) r.readByte() else magic
            // Bit 7 là cờ encrypted
            if ((rawType and 0x80) != 0) return null
            val msgType = rawType and 0x7F

            when (msgType) {
                2 -> { // OperationRequest
                    val opCode = r.readByte()
                    val params = readParameterTable(r)
                    DecodedMessage(2, opCode, params)
                }
                3, 7 -> { // OperationResponse / InternalOperationResponse
                    val opCode = r.readByte()
                    r.readShortLE() // returnCode
                    val debugType = r.readByte()
                    readValue(r, debugType) // debugMessage (thường là Null = 8)
                    val params = readParameterTable(r)
                    DecodedMessage(3, opCode, params)
                }
                4 -> { // EventData
                    val eventCode = r.readByte()
                    val params = readParameterTable(r)
                    DecodedMessage(4, eventCode, params)
                }
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun readParameterTable(r: Reader): Map<Int, Any?> {
        val size = r.checkCount(r.readByte(), 2)
        val map = HashMap<Int, Any?>(size)
        for (i in 0 until size) {
            val key = r.readByte()
            val typeCode = r.readByte()
            map[key] = readValue(r, typeCode)
        }
        return map
    }

    private fun readValue(r: Reader, typeCode: Int): Any? {
        if (typeCode in 128..228) {
            val len = r.readCompressedUInt32().toInt()
            return r.readBytes(len)
        }

        return when (typeCode) {
            0, 8 -> null // Unknown / Null
            2 -> r.readByte() != 0 // Boolean
            3 -> r.readByte() // Byte
            4 -> r.readShortLE().toInt() // Short
            5 -> r.readFloatLE() // Float
            6 -> r.readDoubleLE() // Double
            7 -> readString(r) // String
            9 -> r.readCompressedInt32() // CompressedInt
            10 -> r.readCompressedInt64() // CompressedLong
            11 -> r.readByte() // Int1
            12 -> -r.readByte() // Int1Negative
            13 -> r.readUShortLE() // Int2
            14 -> -r.readUShortLE() // Int2Negative
            15 -> r.readByte().toLong() // Long1
            16 -> -r.readByte().toLong() // Long1Negative
            17 -> r.readUShortLE().toLong() // Long2
            18 -> -r.readUShortLE().toLong() // Long2Negative
            19 -> { // Custom
                r.readByte() // customTypeCode
                val len = r.readCompressedUInt32().toInt()
                r.readBytes(len)
            }
            20 -> readDictionary(r) // Dictionary
            21 -> readHashtable(r) // Hashtable
            23 -> readObjectArray(r) // ObjectArray
            24 -> { // OperationRequest
                val op = r.readByte()
                DecodedMessage(2, op, readParameterTable(r))
            }
            25 -> { // OperationResponse
                val op = r.readByte()
                r.readShortLE()
                readValue(r, r.readByte())
                DecodedMessage(3, op, readParameterTable(r))
            }
            26 -> { // EventData
                val ev = r.readByte()
                DecodedMessage(4, ev, readParameterTable(r))
            }
            27 -> false // BooleanFalse
            28 -> true // BooleanTrue
            29 -> 0 // ShortZero
            30 -> 0 // IntZero
            31 -> 0L // LongZero
            32 -> 0f // FloatZero
            33 -> 0.0 // DoubleZero
            34 -> 0 // ByteZero
            64 -> readArrayInArray(r) // Array
            66 -> readBooleanArray(r) // BooleanArray
            67 -> r.readBytes(r.checkCount(r.readCompressedUInt32().toInt(), 1)) // ByteArray
            68 -> { // ShortArray
                val len = r.checkCount(r.readCompressedUInt32().toInt(), 2)
                List(len) { r.readShortLE().toInt() }
            }
            69 -> { // FloatArray
                val len = r.checkCount(r.readCompressedUInt32().toInt(), 4)
                List(len) { r.readFloatLE() }
            }
            70 -> { // DoubleArray
                val len = r.checkCount(r.readCompressedUInt32().toInt(), 8)
                List(len) { r.readDoubleLE() }
            }
            71 -> { // StringArray
                val len = r.checkCount(r.readCompressedUInt32().toInt(), 1)
                List(len) { readString(r) }
            }
            73 -> { // CompressedIntArray
                val len = r.checkCount(r.readCompressedUInt32().toInt(), 1)
                List(len) { r.readCompressedInt32() }
            }
            74 -> { // CompressedLongArray
                val len = r.checkCount(r.readCompressedUInt32().toInt(), 1)
                List(len) { r.readCompressedInt64() }
            }
            83 -> { // CustomTypeArray
                val len = r.checkCount(r.readCompressedUInt32().toInt(), 1)
                r.readByte() // customTypeCode
                List(len) { r.readBytes(r.checkCount(r.readCompressedUInt32().toInt(), 1)) }
            }
            84 -> readDictionaryArray(r) // DictionaryArray
            85 -> { // HashtableArray
                val len = r.checkCount(r.readCompressedUInt32().toInt(), 1)
                List(len) { readHashtable(r) }
            }
            else -> throw IllegalArgumentException("Unsupported Protocol18 type: $typeCode")
        }
    }

    private fun readString(r: Reader): String {
        val len = r.readCompressedUInt32().toInt()
        if (len < 0 || len > r.remaining()) throw IllegalStateException("Invalid string len: $len")
        if (len == 0) return ""
        return String(r.readBytes(len), Charsets.UTF_8)
    }

    private fun readBooleanArray(r: Reader): List<Boolean> {
        val len = r.checkCount(r.readCompressedUInt32().toInt(), 0)
        val neededBytes = (len + 7) / 8
        if (neededBytes > r.remaining()) throw IllegalStateException("BooleanArray EOF")
        val out = ArrayList<Boolean>(len)
        var idx = 0
        while (idx < len) {
            val b = r.readByte()
            for (bit in 0 until 8) {
                if (idx >= len) break
                out.add(((b ushr bit) and 1) == 1)
                idx++
            }
        }
        return out
    }

    private fun readObjectArray(r: Reader): List<Any?> {
        val len = r.checkCount(r.readCompressedUInt32().toInt(), 1)
        return List(len) { readValue(r, r.readByte()) }
    }

    private fun readArrayInArray(r: Reader): List<Any?> {
        val len = r.checkCount(r.readCompressedUInt32().toInt(), 1)
        return List(len) { readValue(r, r.readByte()) }
    }

    private fun readHashtable(r: Reader): Map<Any?, Any?> {
        val size = r.checkCount(r.readCompressedUInt32().toInt(), 2)
        val map = HashMap<Any?, Any?>(size)
        for (i in 0 until size) {
            val k = readValue(r, r.readByte())
            val v = readValue(r, r.readByte())
            if (k != null) map[k] = v
        }
        return map
    }

    private fun skipNestedDictionaryType(r: Reader) {
        r.readByte() // keyType
        val valType = r.readByte()
        if (valType == 20) {
            skipNestedDictionaryType(r)
        } else if (valType == 64) {
            var t = r.readByte()
            while (t == 64) t = r.readByte()
        }
    }

    private fun readDictionaryHeader(r: Reader): Pair<Int, Int> {
        val keyType = r.readByte()
        var valType = r.readByte()
        if (valType == 20) {
            skipNestedDictionaryType(r)
        } else if (valType == 64) {
            var t = r.readByte()
            while (t == 64) t = r.readByte()
            valType = 0 // Unknown -> read type per element
        }
        return keyType to valType
    }

    private fun readDictionaryElements(r: Reader, keyType: Int, valType: Int): Map<Any?, Any?> {
        val size = r.checkCount(r.readCompressedUInt32().toInt(), 1)
        val map = HashMap<Any?, Any?>(size)
        for (i in 0 until size) {
            val k = if (keyType == 0) readValue(r, r.readByte()) else readValue(r, keyType)
            val v = if (valType == 0) readValue(r, r.readByte()) else readValue(r, valType)
            if (k != null) map[k] = v
        }
        return map
    }

    private fun readDictionary(r: Reader): Map<Any?, Any?> {
        val (kt, vt) = readDictionaryHeader(r)
        return readDictionaryElements(r, kt, vt)
    }

    private fun readDictionaryArray(r: Reader): List<Map<Any?, Any?>> {
        val (kt, vt) = readDictionaryHeader(r)
        val len = r.checkCount(r.readCompressedUInt32().toInt(), 1)
        return List(len) { readDictionaryElements(r, kt, vt) }
    }
}
