package com.tnc.jsalbionscan.net

import com.tnc.jsalbionscan.ScanStats
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

data class MarketPriceUpdate(
    val itemId: String,
    val city: String,
    val sellPriceMin: Long = 0L,
    val buyPriceMax: Long = 0L,
    val sellAmount: Int = 0,
    val sellOrders: Int = 0,
    val buyAmount: Int = 0,
    val buyOrders: Int = 0
)

class PriceUploader(
    private val serverUrl: String,
    private val apiKey: String
) {
    private val pending = ConcurrentHashMap<String, MarketPriceUpdate>()
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private var task: ScheduledFuture<*>? = null

    fun start() {
        task = scheduler.scheduleWithFixedDelay(
            { flush() },
            5L,
            5L,
            TimeUnit.SECONDS
        )
    }

    fun stop() {
        flush()
        task?.cancel(false)
        scheduler.shutdownNow()
    }

    fun enqueue(update: MarketPriceUpdate) {
        if (update.itemId.isBlank() || update.city.isBlank()) return
        if (update.sellPriceMin <= 0L && update.buyPriceMax <= 0L) return

        val key = "${update.itemId}|${update.city}"
        pending.compute(key) { _, prev ->
            if (prev == null) {
                update
            } else {
                val bestSell = when {
                    prev.sellPriceMin <= 0L -> update.sellPriceMin
                    update.sellPriceMin <= 0L -> prev.sellPriceMin
                    else -> minOf(prev.sellPriceMin, update.sellPriceMin)
                }
                val bestBuy = maxOf(prev.buyPriceMax, update.buyPriceMax)
                MarketPriceUpdate(
                    itemId = update.itemId,
                    city = update.city,
                    sellPriceMin = bestSell,
                    buyPriceMax = bestBuy,
                    sellAmount = maxOf(prev.sellAmount, update.sellAmount),
                    sellOrders = maxOf(prev.sellOrders, update.sellOrders),
                    buyAmount = maxOf(prev.buyAmount, update.buyAmount),
                    buyOrders = maxOf(prev.buyOrders, update.buyOrders)
                )
            }
        }
        ScanStats.pricesCaptured.incrementAndGet()
        ScanStats.notifyListeners()
    }

    fun flush() {
        if (pending.isEmpty()) return
        val snapshot = ArrayList<MarketPriceUpdate>()
        val keys = pending.keys.toList()
        for (k in keys) {
            pending.remove(k)?.let { snapshot.add(it) }
        }
        if (snapshot.isEmpty()) return

        try {
            val arr = JSONArray()
            for (item in snapshot) {
                val obj = JSONObject()
                obj.put("item_id", item.itemId)
                obj.put("city", item.city)
                obj.put("sell_price_min", item.sellPriceMin)
                obj.put("buy_price_max", item.buyPriceMax)
                obj.put("sell_amount", item.sellAmount)
                obj.put("sell_orders", item.sellOrders)
                obj.put("buy_amount", item.buyAmount)
                obj.put("buy_orders", item.buyOrders)
                arr.put(obj)
            }
            val payload = JSONObject().put("prices", arr).toString()

            val conn = (URL(serverUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8000
                readTimeout = 8000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("x-api-key", apiKey)
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload)
                writer.flush()
            }

            val code = conn.responseCode
            conn.disconnect()

            if (code in 200..299) {
                ScanStats.markSyncSuccess(snapshot.size)
                ScanStats.log("Đã đồng bộ ${snapshot.size} mức giá lên Bot JOY.")
            } else {
                for (item in snapshot) enqueue(item)
                ScanStats.log("Lỗi đồng bộ HTTP $code (đang thử lại).")
            }
        } catch (e: Exception) {
            for (item in snapshot) enqueue(item)
            ScanStats.log("Lỗi kết nối server: ${e.message ?: "network error"}")
        }
    }
}
