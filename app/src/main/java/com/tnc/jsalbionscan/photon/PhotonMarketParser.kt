package com.tnc.jsalbionscan.photon

import com.tnc.jsalbionscan.ScanStats
import com.tnc.jsalbionscan.net.MarketPriceUpdate
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

/**
 * Bộ giải mã thụ động gói tin Photon UDP (port 5056) của Albion Online.
 * Chỉ đọc danh sách đơn hàng chợ (AuctionGetOffers / AuctionGetRequests) gửi từ server về client.
 */
class PhotonMarketParser(
    private val fallbackCityProvider: () -> String,
    private val onPriceFound: (MarketPriceUpdate) -> Unit
) {
    private data class FragmentBuffer(
        val totalLength: Int,
        val fragmentCount: Int,
        val chunks: MutableMap<Int, ByteArray> = HashMap(),
        val createdAt: Long = System.currentTimeMillis()
    )

    private val fragmentStore = ConcurrentHashMap<Int, FragmentBuffer>()

    // Bản đồ mã LocationId chuẩn Albion Online sang tên thành phố
    private val locationIdToCity = mapOf(
        "0007" to "Thetford",
        "1002" to "Lymhurst",
        "2004" to "Bridgewatch",
        "3003" to "Black Market",
        "3005" to "Caerleon",
        "3008" to "Martlock",
        "4002" to "Fort Sterling",
        "5003" to "Brecilien",
        "7" to "Thetford",
        "1002" to "Lymhurst",
        "2004" to "Bridgewatch",
        "3003" to "Black Market",
        "3005" to "Caerleon",
        "3008" to "Martlock",
        "4002" to "Fort Sterling",
        "5003" to "Brecilien"
    )

    fun feedUdpPayload(payload: ByteArray) {
        if (payload.size < 12) return
        ScanStats.packetsScanned.incrementAndGet()

        val buf = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN)
        buf.short // peerId
        buf.get() // crcEnabled / flags
        val commandCount = buf.get().toInt() and 0xFF
        buf.int // timestamp
        buf.int // challenge

        for (i in 0 until commandCount) {
            if (buf.remaining() < 12) break
            val cmdType = buf.get().toInt() and 0xFF
            buf.get() // channelId
            buf.get() // flags
            buf.get() // reserved
            val cmdLength = buf.int
            buf.int // reliableSeqNum

            if (cmdLength < 12 || cmdLength - 12 > buf.remaining()) break
            val bodyLen = cmdLength - 12

            when (cmdType) {
                6 -> { // SendReliable
                    val msg = ByteArray(bodyLen)
                    buf.get(msg)
                    processPhotonMessage(msg)
                }
                7 -> { // SendUnreliable
                    if (bodyLen <= 4) {
                        buf.position(buf.position() + bodyLen)
                    } else {
                        buf.int // unreliableSeqNum
                        val msg = ByteArray(bodyLen - 4)
                        buf.get(msg)
                        processPhotonMessage(msg)
                    }
                }
                8 -> { // SendFragment
                    if (bodyLen < 20) {
                        buf.position(buf.position() + bodyLen)
                    } else {
                        val startSeq = buf.int
                        val fragCount = buf.int
                        val fragNum = buf.int
                        val totalLen = buf.int
                        val fragOffset = buf.int
                        val dataLen = bodyLen - 20
                        val chunk = ByteArray(dataLen)
                        buf.get(chunk)
                        handleFragment(startSeq, fragCount, fragNum, totalLen, fragOffset, chunk)
                    }
                }
                else -> {
                    buf.position(buf.position() + bodyLen)
                }
            }
        }
    }

    private fun handleFragment(
        startSeq: Int,
        fragCount: Int,
        fragNum: Int,
        totalLen: Int,
        fragOffset: Int,
        chunk: ByteArray
    ) {
        if (fragCount <= 0 || fragCount > 256 || totalLen <= 0 || totalLen > 2_000_000) return
        val holder = fragmentStore.computeIfAbsent(startSeq) { FragmentBuffer(totalLen, fragCount) }
        holder.chunks[fragOffset] = chunk

        if (holder.chunks.size >= holder.fragmentCount) {
            fragmentStore.remove(startSeq)
            val assembled = ByteArray(holder.totalLength)
            for ((offset, bytes) in holder.chunks) {
                if (offset >= 0 && offset + bytes.size <= assembled.size) {
                    System.arraycopy(bytes, 0, assembled, offset, bytes.size)
                }
            }
            processPhotonMessage(assembled)
        } else if (fragmentStore.size > 64) {
            val now = System.currentTimeMillis()
            fragmentStore.entries.removeIf { now - it.value.createdAt > 15_000L }
        }
    }

    /**
     * Trích xuất trực tiếp các chuỗi JSON đơn hàng chợ nằm trong gói tin Photon OperationResponse.
     * Albion Online gửi từng đơn hàng chợ dưới dạng JSON string chứa ItemTypeId, UnitPriceSilver, AuctionType, QualityLevel.
     */
    private fun processPhotonMessage(msg: ByteArray) {
        if (msg.size < 4) return
        val text = String(msg, Charsets.UTF_8)
        if (!text.contains("\"ItemTypeId\"") || !text.contains("\"UnitPriceSilver\"")) return

        val offersByKey = HashMap<String, Long>()
        val requestsByKey = HashMap<String, Long>()
        var detectedCity: String? = null

        var cursor = 0
        while (cursor < text.length) {
            val start = text.indexOf("{\"Id\":", cursor)
            if (start == -1) break
            val end = text.indexOf('}', start)
            if (end == -1) break
            cursor = end + 1

            val jsonSlice = text.substring(start, end + 1)
            try {
                val obj = JSONObject(jsonSlice)
                val itemId = obj.optString("ItemTypeId", "").trim()
                val quality = obj.optInt("QualityLevel", 1)
                if (itemId.isEmpty() || quality != 1) continue

                // Albion gửi UnitPriceSilver nhân 10,000 (fixed-point 4 số thập phân)
                val rawPrice = obj.optLong("UnitPriceSilver", 0L)
                val silverPrice = if (rawPrice >= 10_000L) rawPrice / 10_000L else rawPrice
                if (silverPrice <= 0L) continue

                val locRaw = obj.optString("LocationId", "").trim()
                val city = locationIdToCity[locRaw] ?: fallbackCityProvider()
                if (locationIdToCity.containsKey(locRaw)) {
                    detectedCity = city
                }
                if (city.isBlank() || city == "Tự động") continue

                val auctionType = obj.optString("AuctionType", "offer").lowercase()
                val key = "$itemId|$city"
                if (auctionType == "request") {
                    val prev = requestsByKey[key] ?: 0L
                    if (silverPrice > prev) requestsByKey[key] = silverPrice
                } else {
                    val prev = offersByKey[key] ?: Long.MAX_VALUE
                    if (silverPrice < prev) offersByKey[key] = silverPrice
                }
            } catch (_: Exception) {
                // Bỏ qua mảnh JSON không hoàn chỉnh
            }
        }

        if (detectedCity != null) {
            ScanStats.currentCity = detectedCity
        }

        val allKeys = HashSet<String>().apply {
            addAll(offersByKey.keys)
            addAll(requestsByKey.keys)
        }
        for (key in allKeys) {
            val parts = key.split('|')
            if (parts.size != 2) continue
            onPriceFound(
                MarketPriceUpdate(
                    itemId = parts[0],
                    city = parts[1],
                    sellPriceMin = offersByKey[key] ?: 0L,
                    buyPriceMax = requestsByKey[key] ?: 0L
                )
            )
        }
    }
}
