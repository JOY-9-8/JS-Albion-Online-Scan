package com.tnc.jsalbionscan.photon

import com.tnc.jsalbionscan.ScanStats
import com.tnc.jsalbionscan.SessionTracker
import com.tnc.jsalbionscan.net.MarketPriceUpdate
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

/**
 * Bộ giải mã thụ động gói tin Photon UDP (port 5055..5058) của Albion Online.
 * Hỗ trợ gom gói phân mảnh (Fragment) và quét trực tiếp JSON đơn hàng chợ bất kể thứ tự key.
 */
class PhotonMarketParser(
    private val fallbackCityProvider: () -> String,
    private val onPriceFound: (MarketPriceUpdate) -> Unit
) {
    private data class FragmentBuffer(
        val totalLength: Int,
        val fragmentCount: Int,
        val chunks: MutableMap<Int, Pair<Int, ByteArray>> = ConcurrentHashMap(),
        val createdAt: Long = System.currentTimeMillis()
    )

    private val fragmentStore = ConcurrentHashMap<Int, FragmentBuffer>()
    @Volatile private var recentMarketTail: String = ""
    private val debugExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    @Volatile private var debugSentCount = 0
    @Volatile private var debugWindowStartMs = 0L

    private fun sendDebugSample(tag: String, detail: String) {
        val now = System.currentTimeMillis()
        if (now - debugWindowStartMs > 60_000L) {
            debugWindowStartMs = now
            debugSentCount = 0
        }
        if (debugSentCount >= 12) return
        debugSentCount++
        debugExecutor.execute {
            try {
                val payload = JSONObject()
                    .put("tag", tag)
                    .put("city", ScanStats.currentCity)
                    .put("sdk", android.os.Build.VERSION.SDK_INT)
                    .put("detail", detail.take(400))
                    .toString()
                val conn = (java.net.URL("https://js-albion-online-scan-5vpc.onrender.com/api/debug-packet").openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 4000
                    readTimeout = 4000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("x-api-key", "0634278")
                }
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                conn.responseCode
                conn.disconnect()
            } catch (_: Exception) {
            }
        }
    }
    private val reUnitPrice = Regex("\"UnitPriceSilver\"\\s*:\\s*(\\d+)")
    private val reItemType = Regex("\"ItemTypeId\"\\s*:\\s*\"([^\"]+)\"")
    private val reQuality = Regex("\"QualityLevel\"\\s*:\\s*(\\d+)")
    private val reAuctionType = Regex("\"AuctionType\"\\s*:\\s*\"([^\"]+)\"")
    private val reLocationId = Regex("\"LocationId\"\\s*:\\s*\"?([^\",}]+)\"?")

    private val locationIdToCity = mapOf(
        "0007" to "Thetford",
        "7" to "Thetford",
        "0301" to "Thetford",
        "1002" to "Lymhurst",
        "1301" to "Lymhurst",
        "2004" to "Bridgewatch",
        "2301" to "Bridgewatch",
        "3003" to "Black Market",
        "3005" to "Caerleon",
        "3008" to "Martlock",
        "3301" to "Martlock",
        "4002" to "Fort Sterling",
        "4301" to "Fort Sterling",
        "5003" to "Brecilien",
        "5000" to "Brecilien"
    )

    fun feedUdpPayload(payload: ByteArray) {
        if (payload.size < 12) return
        ScanStats.packetsScanned.incrementAndGet()
        if (ScanStats.packetsScanned.get() % 15L == 0L) {
            ScanStats.notifyListeners()
        }

        // Thử quét nhanh trực tiếp (phòng trường hợp gói ngắn không phân mảnh)
        extractMarketJsonFromBytes(payload)

        val buf = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN)
        buf.short // peerId
        buf.get() // flags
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

            if (cmdLength < 12 || cmdLength - 12 > buf.remaining()) {
                break
            }
            val bodyLen = cmdLength - 12

            when (cmdType) {
                6, 11 -> { // SendReliable / SendReliableUnsequenced
                    val msg = ByteArray(bodyLen)
                    buf.get(msg)
                    processDecodedAndMarket(msg)
                }
                7 -> { // SendUnreliable
                    if (bodyLen <= 4) {
                        buf.position(buf.position() + bodyLen)
                    } else {
                        buf.int
                        val msg = ByteArray(bodyLen - 4)
                        buf.get(msg)
                        processDecodedAndMarket(msg)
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

    private fun processDecodedAndMarket(rawMsg: ByteArray) {
        val msg = if (rawMsg.size >= 2 && rawMsg[0] == 0x1F.toByte() && rawMsg[1] == 0x8B.toByte()) {
            try {
                java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(rawMsg)).use { it.readBytes() }
            } catch (_: Exception) {
                rawMsg
            }
        } else {
            rawMsg
        }
        extractMarketJsonFromBytes(msg)
        val decoded = Protocol18Decoder.decode(msg) ?: Protocol16Decoder.decode(msg)?.let {
            Protocol18Decoder.DecodedMessage(it.msgType, it.code, it.params)
        }
        if (decoded != null) {
            if (decoded.msgType == 3 && decoded.params.isNotEmpty()) {
                val op = (decoded.params[253] as? Number)?.toInt() ?: decoded.code
                val p0 = decoded.params[0]
                if (op in 75..95 || p0 is List<*> || (p0 is ByteArray && p0.size > 100)) {
                    val p0Desc = when (p0) {
                        is List<*> -> "List(${p0.size}) first=${p0.firstOrNull()?.toString()?.take(120)}"
                        is ByteArray -> "Bytes(${p0.size})"
                        else -> p0?.javaClass?.simpleName ?: "null"
                    }
                    sendDebugSample("P18_RESP", "op=$op keys=${decoded.params.keys} p0=$p0Desc")
                }
            }
            SessionTracker.handleDecodedMessage(decoded, onMarketPrice = onPriceFound)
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
        if (fragCount <= 0 || fragCount > 512 || totalLen <= 0 || totalLen > 4_000_000) return
        if (fragNum == 0) {
            android.util.Log.d("JSTOOL_MKT", "FRAG_START seq=$startSeq count=$fragCount total=$totalLen")
        }
        val holder = fragmentStore.computeIfAbsent(startSeq) { FragmentBuffer(totalLen, fragCount) }
        val chunkKey = if (fragNum in 0 until fragCount) fragNum else fragOffset
        holder.chunks[chunkKey] = fragOffset to chunk

        if (holder.chunks.size >= holder.fragmentCount) {
            fragmentStore.remove(startSeq)
            val assembled = ByteArray(holder.totalLength)
            var seqPos = 0
            for (k in holder.chunks.keys.sorted()) {
                val (offset, bytes) = holder.chunks[k] ?: continue
                if (offset >= 0 && offset + bytes.size <= assembled.size) {
                    System.arraycopy(bytes, 0, assembled, offset, bytes.size)
                } else if (seqPos + bytes.size <= assembled.size) {
                    System.arraycopy(bytes, 0, assembled, seqPos, bytes.size)
                }
                seqPos += bytes.size
            }
            val rawSnippet = String(assembled, 0, minOf(assembled.size, 140), Charsets.ISO_8859_1)
                .map { if (it.code in 32..126) it else '.' }.joinToString("")
            sendDebugSample("FRAG_OK", "len=${assembled.size} frags=${holder.fragmentCount} head=$rawSnippet")
            android.util.Log.d("JSTOOL_MKT", "FRAG_OK len=${assembled.size} frags=${holder.fragmentCount}")
            processDecodedAndMarket(assembled)
        } else if (fragmentStore.size > 96) {
            val now = System.currentTimeMillis()
            fragmentStore.entries.removeIf { now - it.value.createdAt > 15_000L }
        }
    }

    private fun extractMarketJsonFromBytes(msg: ByteArray) {
        if (msg.size < 20) return
        val rawText = String(msg, Charsets.ISO_8859_1)
        val hasMarketHint = rawText.contains("UnitPriceSilver") || rawText.contains("ItemTypeId")
        if (!hasMarketHint) return
        val text = if (recentMarketTail.isNotEmpty()) recentMarketTail + rawText else rawText
        recentMarketTail = if (rawText.length > 2048) rawText.substring(rawText.length - 2048) else rawText
        if (!text.contains("ItemTypeId") || !text.contains("UnitPriceSilver")) return

        val offersByKey = HashMap<String, Long>()
        val requestsByKey = HashMap<String, Long>()
        var detectedCity: String? = null

        var i = 0
        val n = text.length
        while (i < n) {
            val priceIdx = text.indexOf("UnitPriceSilver", i)
            if (priceIdx == -1) break
            val start = text.lastIndexOf("{\"", priceIdx)
            val end = text.indexOf('}', priceIdx)
            if (end == -1) break
            i = end + 1
            if (start == -1 || end - start > 2048) continue

            val slice = text.substring(start, end + 1)
            if (!slice.contains("ItemTypeId")) continue

            try {
                val obj = JSONObject(slice)
                val itemId = obj.optString("ItemTypeId", "").trim()
                val quality = obj.optInt("QualityLevel", 1)
                if (itemId.isEmpty() || quality !in 0..1) continue

                val rawPrice = obj.optLong("UnitPriceSilver", 0L)
                val silverPrice = if (rawPrice >= 10_000L) rawPrice / 10_000L else rawPrice
                if (silverPrice <= 0L) continue

                val locRaw = obj.optString("LocationId", "").trim()
                val mappedCity = SessionTracker.resolveCityFromCluster(locRaw) ?: locationIdToCity[locRaw]
                if (mappedCity != null) {
                    detectedCity = mappedCity
                }
                val city = mappedCity ?: ScanStats.currentCity
                if (city.isBlank() || city == "Đang nhận diện..." || city == "Tự động") {
                    continue
                }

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
            }
        }

        // Fallback regex: trích xuất trực tiếp từng đơn hàng ngay cả khi JSON bị cắt mảnh hoặc dính byte nhị phân
        if (offersByKey.isEmpty() && requestsByKey.isEmpty()) {
            for (m in reUnitPrice.findAll(text)) {
                val priceIdx = m.range.first
                val rawPrice = m.groupValues[1].toLongOrNull() ?: continue
                val silverPrice = if (rawPrice >= 10_000L) rawPrice / 10_000L else rawPrice
                if (silverPrice <= 0L) continue

                val winStart = (priceIdx - 120).coerceAtLeast(0)
                val endBrace = text.indexOf('}', priceIdx).let { if (it == -1) (priceIdx + 550).coerceAtMost(n) else minOf(it + 1, priceIdx + 650, n) }
                val window = text.substring(winStart, endBrace)

                val itemId = reItemType.find(window)?.groupValues?.getOrNull(1)?.trim() ?: continue
                if (itemId.isEmpty()) continue
                val quality = reQuality.find(window)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
                if (quality !in 0..1) continue

                val locRaw = reLocationId.find(window)?.groupValues?.getOrNull(1)?.trim() ?: ""
                val mappedCity = SessionTracker.resolveCityFromCluster(locRaw) ?: locationIdToCity[locRaw]
                if (mappedCity != null) detectedCity = mappedCity
                val city = mappedCity ?: ScanStats.currentCity
                if (city.isBlank() || city == "Đang nhận diện..." || city == "Tự động") continue

                val auctionType = reAuctionType.find(window)?.groupValues?.getOrNull(1)?.lowercase() ?: "offer"
                val key = "$itemId|$city"
                if (auctionType == "request") {
                    val prev = requestsByKey[key] ?: 0L
                    if (silverPrice > prev) requestsByKey[key] = silverPrice
                } else {
                    val prev = offersByKey[key] ?: Long.MAX_VALUE
                    if (silverPrice < prev) offersByKey[key] = silverPrice
                }
            }
        }

        if (detectedCity != null) {
            ScanStats.currentCity = detectedCity
        }

        val allKeys = HashSet<String>().apply {
            addAll(offersByKey.keys)
            addAll(requestsByKey.keys)
        }
        if (allKeys.isEmpty()) {
            val idx = text.indexOf("UnitPriceSilver")
            if (idx != -1) {
                val from = (idx - 50).coerceAtLeast(0)
                val to = (idx + 120).coerceAtMost(text.length)
                val snippet = text.substring(from, to).map { if (it.code in 32..126) it else '.' }.joinToString("")
                sendDebugSample("RAW_MARKET", "msgLen=${msg.size} city=${ScanStats.currentCity} snip=$snippet")
            }
        }
        for (key in allKeys) {
            val parts = key.split('|')
            if (parts.size != 2) continue
            val sell = offersByKey[key] ?: 0L
            val buy = requestsByKey[key] ?: 0L
            com.tnc.jsalbionscan.data.ItemRepository.recordMarketPrice(parts[0], sell, buy)
            onPriceFound(
                MarketPriceUpdate(
                    itemId = parts[0],
                    city = parts[1],
                    sellPriceMin = sell,
                    buyPriceMax = buy
                )
            )
        }
    }
}
