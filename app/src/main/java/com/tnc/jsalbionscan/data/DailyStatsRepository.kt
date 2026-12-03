package com.tnc.jsalbionscan.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lưu lịch sử thống kê theo từng ngày (yyyy-MM-dd), tự động giữ tối đa 30 ngày gần nhất.
 * Nút Rest chỉ reset phiên hiện tại, KHÔNG xóa lịch sử 30 ngày.
 */
object DailyStatsRepository {

    data class DailyRecord(
        val date: String,
        var gatherCount: Long = 0L,
        var gatherFame: Long = 0L,
        var gatherProfit: Long = 0L,
        var redFame: Long = 0L,
        var yellowFame: Long = 0L,
        var silverGained: Long = 0L,
        var lootCount: Long = 0L
    )

    private const val PREFS_NAME = "js_albion_daily_stats_prefs"
    private const val KEY_RECORDS = "daily_records_v1"
    private const val KEY_SESSION_LOGS = "session_logs_v1"
    private const val MAX_DAYS = 30
    private const val MAX_SESSION_LOGS = 50

    private val lock = Any()
    private val records = LinkedHashMap<String, DailyRecord>()
    private val initialized = AtomicBoolean(false)
    private val savePending = AtomicBoolean(false)
    private val ioExecutor = Executors.newSingleThreadExecutor()

    @Volatile private var appContext: Context? = null

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun init(context: Context) {
        appContext = context.applicationContext
        if (!initialized.compareAndSet(false, true)) return
        val ctx = context.applicationContext
        synchronized(lock) {
            try {
                val raw = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_RECORDS, null) ?: return
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val date = obj.optString("date", "").trim()
                    if (date.isEmpty()) continue
                    records[date] = DailyRecord(
                        date = date,
                        gatherCount = obj.optLong("gatherCount", 0L),
                        gatherFame = obj.optLong("gatherFame", 0L),
                        gatherProfit = obj.optLong("gatherProfit", 0L),
                        redFame = obj.optLong("redFame", 0L),
                        yellowFame = obj.optLong("yellowFame", 0L),
                        silverGained = obj.optLong("silverGained", 0L),
                        lootCount = obj.optLong("lootCount", 0L)
                    )
                }
                pruneToMaxDaysLocked()
            } catch (_: Exception) {
            }
        }
    }

    private fun getOrCreateTodayLocked(): DailyRecord {
        val key = todayKey()
        val existing = records[key]
        if (existing != null) return existing
        val created = DailyRecord(date = key)
        records[key] = created
        pruneToMaxDaysLocked()
        return created
    }

    private fun pruneToMaxDaysLocked() {
        if (records.size <= MAX_DAYS) return
        val sortedKeys = records.keys.sortedDescending()
        val keep = sortedKeys.take(MAX_DAYS).toSet()
        val it = records.keys.iterator()
        while (it.hasNext()) {
            if (!keep.contains(it.next())) it.remove()
        }
    }

    fun addGather(qty: Long, estProfit: Long) {
        if (qty <= 0L && estProfit <= 0L) return
        synchronized(lock) {
            val rec = getOrCreateTodayLocked()
            if (qty > 0L) rec.gatherCount += qty
            if (estProfit > 0L) rec.gatherProfit += estProfit
        }
        scheduleSave()
    }

    fun addGatherFame(fame: Long) {
        if (fame <= 0L) return
        synchronized(lock) {
            getOrCreateTodayLocked().gatherFame += fame
        }
        scheduleSave()
    }

    fun addRedFame(fame: Long) {
        if (fame <= 0L) return
        synchronized(lock) {
            getOrCreateTodayLocked().redFame += fame
        }
        scheduleSave()
    }

    fun addYellowFame(fame: Long) {
        if (fame <= 0L) return
        synchronized(lock) {
            getOrCreateTodayLocked().yellowFame += fame
        }
        scheduleSave()
    }

    fun addSilver(silver: Long) {
        if (silver <= 0L) return
        synchronized(lock) {
            getOrCreateTodayLocked().silverGained += silver
        }
        scheduleSave()
    }

    fun addLoot(qty: Long) {
        if (qty <= 0L) return
        synchronized(lock) {
            getOrCreateTodayLocked().lootCount += qty
        }
        scheduleSave()
    }

    fun getTodaySnapshot(): DailyRecord {
        synchronized(lock) {
            val rec = getOrCreateTodayLocked()
            return rec.copy()
        }
    }

    fun getAllDaysDescending(): List<DailyRecord> {
        synchronized(lock) {
            pruneToMaxDaysLocked()
            return records.values
                .sortedByDescending { it.date }
                .map { it.copy() }
        }
    }

    fun get30DayTotals(): DailyRecord {
        synchronized(lock) {
            pruneToMaxDaysLocked()
            val total = DailyRecord(date = "30 ngày")
            for (r in records.values) {
                total.gatherCount += r.gatherCount
                total.gatherFame += r.gatherFame
                total.gatherProfit += r.gatherProfit
                total.redFame += r.redFame
                total.yellowFame += r.yellowFame
                total.silverGained += r.silverGained
                total.lootCount += r.lootCount
            }
            return total
        }
    }

    private fun scheduleSave() {
        if (!savePending.compareAndSet(false, true)) return
        ioExecutor.execute {
            try {
                Thread.sleep(1200L)
            } catch (_: InterruptedException) {
            }
            savePending.set(false)
            flushNow()
        }
    }

    fun flushNow() {
        val ctx = appContext ?: return
        val jsonStr = synchronized(lock) {
            pruneToMaxDaysLocked()
            val arr = JSONArray()
            for (r in records.values.sortedByDescending { it.date }) {
                arr.put(
                    JSONObject().apply {
                        put("date", r.date)
                        put("gatherCount", r.gatherCount)
                        put("gatherFame", r.gatherFame)
                        put("gatherProfit", r.gatherProfit)
                        put("redFame", r.redFame)
                        put("yellowFame", r.yellowFame)
                        put("silverGained", r.silverGained)
                        put("lootCount", r.lootCount)
                    }
                )
            }
            arr.toString()
        }
        try {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_RECORDS, jsonStr)
                .apply()
        } catch (_: Exception) {
        }
    }

    fun appendSessionLog(summaryText: String) {
        val ctx = appContext ?: return
        if (summaryText.isBlank()) return
        flushNow()
        ioExecutor.execute {
            try {
                val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val existing = prefs.getString(KEY_SESSION_LOGS, null)
                val arr = if (!existing.isNullOrBlank()) JSONArray(existing) else JSONArray()
                val updated = JSONArray()
                updated.put(summaryText)
                val keep = minOf(arr.length(), MAX_SESSION_LOGS - 1)
                for (i in 0 until keep) {
                    updated.put(arr.optString(i, ""))
                }
                prefs.edit().putString(KEY_SESSION_LOGS, updated.toString()).apply()

                val logFile = java.io.File(ctx.filesDir, "js_albion_session_logs.txt")
                logFile.appendText(summaryText + "\n" + "=".repeat(42) + "\n", Charsets.UTF_8)
            } catch (_: Exception) {
            }
        }
    }
}
