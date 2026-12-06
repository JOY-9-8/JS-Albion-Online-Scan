package com.tnc.jsalbionscan.photon

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Bộ giải mã nhị phân Photon Protocol16 (Albion Online).
 * Giải mã EventData (msgType = 4) và OperationResponse (msgType = 3) thành Map<Int, Any?>.
 */
object Protocol16Decoder {

    data class DecodedMessage(
        val msgType: Int, // 2 = OpReq, 3 = OpResp, 4 = EventData
        val code: Int,
        val params: Map<Int, Any?>
    )

    fun decode(bytes: ByteArray): DecodedMessage? {
        if (bytes.size < 4) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)

        // Byte 0 thường là 0xF3 (Photon magic), byte 1 là msgType
        val first = buf.get().toInt() and 0xFF
        val msgType = if (first == 0xF3 || first == 0xFD) {
            (buf.get().toInt() and 0x7F)
        } else {
            first and 0x7F
        }

        return try {
            when (msgType) {
                2 -> { // OperationRequest
                    if (buf.remaining() < 3) return null
                    val opCode = buf.get().toInt() and 0xFF
                    val params = readParameterTable(buf)
                    DecodedMessage(msgType, opCode, params)
                }
                3 -> { // OperationResponse
                    if (buf.remaining() < 6) return null
                    val opCode = buf.get().toInt() and 0xFF
                    buf.short // returnCode
                    val debugType = buf.get().toInt() and 0xFF
                    if (debugType != 0 && debugType != 42) {
                        readValue(buf, debugType)
                    }
                    val params = readParameterTable(buf)
                    DecodedMessage(msgType, opCode, params)
                }
                4 -> { // EventData
                    if (buf.remaining() < 3) return null
                    val eventCode = buf.get().toInt() and 0xFF
                    val params = readParameterTable(buf)
                    DecodedMessage(msgType, eventCode, params)
                }
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun readParameterTable(buf: ByteBuffer): Map<Int, Any?> {
        if (buf.remaining() < 2) return emptyMap()
        val count = buf.short.toInt() and 0xFFFF
        if (count > 256) return emptyMap()
        val map = HashMap<Int, Any?>(count)
        for (i in 0 until count) {
            if (buf.remaining() < 2) break
            val key = buf.get().toInt() and 0xFF
            val typeCode = buf.get().toInt() and 0xFF
            map[key] = readValue(buf, typeCode)
        }
        return map
    }

    private fun readValue(buf: ByteBuffer, typeCode: Int): Any? {
        return when (typeCode) {
            0, 42 -> null // Unknown / Null
            98 -> buf.get().toInt() and 0xFF // 'b' Byte
            111 -> buf.get().toInt() != 0 // 'o' Boolean
            107 -> buf.short.toInt() // 'k' Short
            105 -> buf.int // 'i' Integer
            108 -> buf.long // 'l' Long
            102 -> buf.float // 'f' Float
            100 -> buf.double // 'd' Double
            115 -> { // 's' String
                val len = buf.short.toInt() and 0xFFFF
                if (len > buf.remaining()) return ""
                val arr = ByteArray(len)
                buf.get(arr)
                String(arr, Charsets.UTF_8)
            }
            120 -> { // 'x' ByteArray
                val len = buf.int
                if (len < 0 || len > buf.remaining()) return ByteArray(0)
                val arr = ByteArray(len)
                buf.get(arr)
                arr
            }
            110 -> { // 'n' IntArray
                val len = buf.int
                if (len < 0 || len > buf.remaining() / 4) return IntArray(0)
                IntArray(len) { buf.int }
            }
            97 -> { // 'a' StringArray
                val len = buf.short.toInt() and 0xFFFF
                val list = ArrayList<String>(len.coerceAtMost(256))
                for (i in 0 until len) {
                    val sLen = buf.short.toInt() and 0xFFFF
                    if (sLen > buf.remaining()) break
                    val arr = ByteArray(sLen)
                    buf.get(arr)
                    list.add(String(arr, Charsets.UTF_8))
                }
                list
            }
            121 -> { // 'y' Typed Array
                val len = buf.short.toInt() and 0xFFFF
                val elemType = buf.get().toInt() and 0xFF
                val list = ArrayList<Any?>(len.coerceAtMost(512))
                for (i in 0 until len) {
                    if (!buf.hasRemaining()) break
                    list.add(readValue(buf, elemType))
                }
                list
            }
            122 -> { // 'z' ObjectArray
                val len = buf.short.toInt() and 0xFFFF
                val list = ArrayList<Any?>(len.coerceAtMost(512))
                for (i in 0 until len) {
                    if (!buf.hasRemaining()) break
                    val elemType = buf.get().toInt() and 0xFF
                    list.add(readValue(buf, elemType))
                }
                list
            }
            104 -> { // 'h' Hashtable
                val len = buf.short.toInt() and 0xFFFF
                val map = HashMap<Any?, Any?>()
                for (i in 0 until len) {
                    if (buf.remaining() < 2) break
                    val kt = buf.get().toInt() and 0xFF
                    val k = readValue(buf, kt)
                    val vt = buf.get().toInt() and 0xFF
                    val v = readValue(buf, vt)
                    map[k] = v
                }
                map
            }
            68 -> { // 'D' Dictionary
                val keyType = buf.get().toInt() and 0xFF
                val valType = buf.get().toInt() and 0xFF
                val len = buf.short.toInt() and 0xFFFF
                val map = HashMap<Any?, Any?>()
                for (i in 0 until len) {
                    if (!buf.hasRemaining()) break
                    val kt = if (keyType == 0 || keyType == 42) (buf.get().toInt() and 0xFF) else keyType
                    val k = readValue(buf, kt)
                    val vt = if (valType == 0 || valType == 42) (buf.get().toInt() and 0xFF) else valType
                    val v = readValue(buf, vt)
                    map[k] = v
                }
                map
            }
            99 -> { // 'c' Custom
                buf.get() // customType
                val len = buf.short.toInt() and 0xFFFF
                if (len > 0 && len <= buf.remaining()) {
                    buf.position(buf.position() + len)
                }
                null
            }
            else -> null
        }
    }
}
