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

    private val byIndex = ConcurrentHashMap<Int, ItemEntry>()
    private val priceCache = ConcurrentHashMap<String, Long>()
    private val inFlightPrices = ConcurrentHashMap.newKeySet<String>()
    private val loaded = AtomicBoolean(false)
    private val ioExecutor = Executors.newFixedThreadPool(2)

    fun initAsync(context: Context) {
        if (!loaded.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        ioExecutor.execute {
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
        }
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

    fun getCachedPrice(uniqueName: String): Long = priceCache[uniqueName] ?: 0L

    fun fetchEstimatedPriceAsync(uniqueName: String, onUpdated: () -> Unit) {
        if (uniqueName.isBlank()) return
        if (priceCache.containsKey(uniqueName) || !inFlightPrices.add(uniqueName)) return

        ioExecutor.execute {
            try {
                val encodedId = URLEncoder.encode(uniqueName, "UTF-8")
                val locations = URLEncoder.encode(
                    "Bridgewatch,Fort Sterling,Lymhurst,Martlock,Thetford,Caerleon,Brecilien",
                    "UTF-8"
                )
                val url = "https://east.albion-online-data.com/api/v2/stats/prices/$encodedId.json?locations=$locations&qualities=1"
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 6000
                    readTimeout = 6000
                }
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val arr = JSONArray(body)
                    val prices = ArrayList<Long>()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val sell = obj.optLong("sell_price_min", 0L)
                        if (sell > 0L) prices.add(sell)
                    }
                    if (prices.isNotEmpty()) {
                        prices.sort()
                        val median = prices[prices.size / 2]
                        priceCache[uniqueName] = median
                        onUpdated()
                    }
                }
                conn.disconnect()
            } catch (_: Exception) {
            } finally {
                inFlightPrices.remove(uniqueName)
            }
        }
    }
}
