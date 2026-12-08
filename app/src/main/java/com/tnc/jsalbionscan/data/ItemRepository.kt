package com.tnc.jsalbionscan.data

import android.content.Context
import org.json.JSONArray
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Từ điển 12,255+ vật phẩm Albion Online (tải offline từ assets/items_index.tsv)
 * + Bộ tra giá ước tính tự động từ Albion Asia API cho thống kê Profit Gather / Câu cá.
 */
object ItemRepository {

    data class ItemEntry(
        val uniqueName: String,
        val englishName: String
    )

    private data class CachedPrice(
        val price: Long,
        val updatedAtMs: Long,
        val isFromMarket: Boolean
    )

    private val byIndex = ConcurrentHashMap<Int, ItemEntry>()
    private val spellByIndex = ConcurrentHashMap<Int, String>()
    private val priceCache = ConcurrentHashMap<String, CachedPrice>()
    private val inFlightPrices = ConcurrentHashMap.newKeySet<String>()
    private val loaded = AtomicBoolean(false)
    private val ioExecutor = Executors.newFixedThreadPool(2)
    @Volatile private var prefs: android.content.SharedPreferences? = null

    private const val API_TTL_MS = 30L * 60L * 1000L
    private const val MARKET_TTL_MS = 24L * 60L * 60L * 1000L

    fun initAsync(context: Context) {
        if (!loaded.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        prefs = appCtx.getSharedPreferences("js_albion_market_prices", Context.MODE_PRIVATE)
        ioExecutor.execute {
            try {
                // Khôi phục giá đã quét chợ từ phiên trước (ưu tiên hàng đầu)
                val now = System.currentTimeMillis()
                prefs?.all?.forEach { (k, v) ->
                    val raw = v as? String ?: return@forEach
                    val parts = raw.split('|')
                    val p = parts.getOrNull(0)?.toLongOrNull() ?: return@forEach
                    val ts = parts.getOrNull(1)?.toLongOrNull() ?: now
                    if (p > 0L && now - ts <= MARKET_TTL_MS) {
                        priceCache[k] = CachedPrice(p, ts, isFromMarket = true)
                    }
                }
            } catch (_: Exception) {
            }
            try {
                appCtx.assets.open("items_index.tsv").use { stream ->
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).useLines { lines ->
                        for (line in lines) {
                            val parts = line.split('\t')
                            if (parts.size < 3) continue
                            val idx = parts[0].toIntOrNull() ?: continue
                            byIndex[idx] = ItemEntry(parts[1], parts[2])
                        }
                    }
                }
            } catch (_: Exception) {
            }
            try {
                appCtx.assets.open("spells_index.tsv").use { stream ->
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).useLines { lines ->
                        for (line in lines) {
                            val parts = line.split('\t')
                            if (parts.size < 2) continue
                            val idx = parts[0].toIntOrNull() ?: continue
                            val u = parts[1].trim()
                            if (u.isNotEmpty()) spellByIndex[idx] = u
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    fun getSpellUniqueName(index: Int?): String? {
        if (index == null || index <= 0) return null
        return spellByIndex[index]
    }

    fun getEntry(index: Int?): ItemEntry? {
        if (index == null || index <= 0) return null
        return byIndex[index]
    }

    fun getUniqueName(index: Int?): String? = getEntry(index)?.uniqueName

    fun getDisplayName(index: Int?): String {
        val entry = getEntry(index) ?: return "Item #${index ?: "?"}"
        return formatTieredName(entry.uniqueName, entry.englishName)
    }

    fun formatTieredName(uniqueName: String, englishName: String): String {
        val tierMatch = Regex("^T(\\d)_").find(uniqueName)
        val tier = tierMatch?.groupValues?.getOrNull(1)
        val enchantMatch = Regex("@(\\d)$").find(uniqueName)
        val enchant = enchantMatch?.groupValues?.getOrNull(1)
        val prefix = when {
            tier != null && enchant != null -> "T$tier.$enchant "
            tier != null -> "T$tier "
            else -> ""
        }
        return "$prefix$englishName".trim()
    }

    fun isFishOrGatherResource(uniqueName: String?): Boolean {
        if (uniqueName.isNullOrBlank()) return false
        return uniqueName.contains("_FISH_") ||
            uniqueName.contains("_WOOD") ||
            uniqueName.contains("_ORE") ||
            uniqueName.contains("_HIDE") ||
            uniqueName.contains("_FIBER") ||
            uniqueName.contains("_ROCK") ||
            uniqueName.contains("_SEAWEED")
    }

    fun recordMarketPrice(uniqueName: String, sellPriceMin: Long, buyPriceMax: Long) {
        val unit = if (sellPriceMin > 0L) sellPriceMin else buyPriceMax
        if (uniqueName.isBlank() || unit <= 0L) return
        val now = System.currentTimeMillis()
        priceCache[uniqueName] = CachedPrice(unit, now, isFromMarket = true)
        try {
            prefs?.edit()?.putString(uniqueName, "$unit|$now")?.apply()
        } catch (_: Exception) {
        }
    }

    fun getCachedPrice(uniqueName: String): Long = priceCache[uniqueName]?.price ?: 0L

    fun fetchEstimatedPriceAsync(uniqueName: String, onUpdated: () -> Unit) {
        if (uniqueName.isBlank()) return
        val now = System.currentTimeMillis()
        val existing = priceCache[uniqueName]
        if (existing != null) {
            val ttl = if (existing.isFromMarket) MARKET_TTL_MS else API_TTL_MS
            if (now - existing.updatedAtMs < ttl) return
        }
        if (!inFlightPrices.add(uniqueName)) return

        ioExecutor.execute {
            try {
                val encodedId = URLEncoder.encode(uniqueName, "UTF-8")
                // Chỉ lấy 5 thành phố Royal trên server Asia (East) để tránh giá ảo Black Market / Brecilien
                val locations = URLEncoder.encode(
                    "Bridgewatch,Fort Sterling,Lymhurst,Martlock,Thetford",
                    "UTF-8"
                )
                val url = "https://east.albion-online-data.com/api/v2/stats/prices/$encodedId.json?locations=$locations&qualities=1"
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Accept-Encoding", "gzip")
                    setRequestProperty("User-Agent", "JS-Albion-Online-Scan/2.13")
                    connectTimeout = 6000
                    readTimeout = 6000
                }
                if (conn.responseCode in 200..299) {
                    val rawStream = if ("gzip".equals(conn.contentEncoding, ignoreCase = true)) {
                        java.util.zip.GZIPInputStream(conn.inputStream)
                    } else {
                        conn.inputStream
                    }
                    val body = rawStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val arr = JSONArray(body)
                    val sellCandidates = ArrayList<Pair<String, Long>>()
                    val buyCandidates = ArrayList<Pair<String, Long>>()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val sell = obj.optLong("sell_price_min", 0L)
                        val sellDate = obj.optString("sell_price_min_date", "")
                        if (sell > 0L && sellDate.isNotEmpty() && !sellDate.startsWith("0001")) {
                            sellCandidates.add(sellDate to sell)
                        }
                        val buy = obj.optLong("buy_price_max", 0L)
                        val buyDate = obj.optString("buy_price_max_date", "")
                        if (buy > 0L && buyDate.isNotEmpty() && !buyDate.startsWith("0001")) {
                            buyCandidates.add(buyDate to buy)
                        }
                    }
                    val chosen = (if (sellCandidates.isNotEmpty()) sellCandidates else buyCandidates)
                        .sortedByDescending { it.first }
                        .take(3)
                        .map { it.second }
                        .sorted()
                    if (chosen.isNotEmpty()) {
                        val median = chosen[chosen.size / 2]
                        val cur = priceCache[uniqueName]
                        // Không ghi đè nếu đã có giá quét chợ trực tiếp còn mới
                        if (cur == null || !cur.isFromMarket) {
                            priceCache[uniqueName] = CachedPrice(median, System.currentTimeMillis(), isFromMarket = false)
                            onUpdated()
                        }
                    }
                }
                conn.disconnect()

                // Nếu vẫn chưa có giá hoặc cần bổ sung từ dữ liệu Tool JOY
                val curAfter = priceCache[uniqueName]
                if (curAfter == null || curAfter.price <= 0L) {
                    val joyUrl = "https://js-albion-online-scan-8vfd.onrender.com/api/albion-price?item_id=$encodedId"
                    val jConn = (URL(joyUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 5000
                        readTimeout = 5000
                    }
                    if (jConn.responseCode in 200..299) {
                        val jText = jConn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                        val jObj = org.json.JSONObject(jText)
                        val jPrice = jObj.optLong("price", 0L)
                        if (jPrice > 0L) {
                            priceCache[uniqueName] = CachedPrice(jPrice, System.currentTimeMillis(), isFromMarket = false)
                            onUpdated()
                        }
                    }
                    jConn.disconnect()
                }
            } catch (_: Exception) {
            } finally {
                inFlightPrices.remove(uniqueName)
            }
        }
    }
}
