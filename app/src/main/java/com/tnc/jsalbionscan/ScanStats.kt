package com.tnc.jsalbionscan

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

object ScanStats {
    val isRunning = AtomicBoolean(false)
    val packetsScanned = AtomicLong(0)
    val pricesCaptured = AtomicLong(0)
    val pricesUploaded = AtomicLong(0)

    @Volatile
    var currentCity: String = "Đang nhận diện..."

    @Volatile
    var lastSyncText: String = "Chưa đồng bộ"

    @Volatile
    var lastLog: String = "Sẵn sàng quét dữ liệu Albion Online."

    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun log(message: String) {
        lastLog = "[${timeFormat.format(Date())}] $message"
        notifyListeners()
    }

    fun markSyncSuccess(count: Int) {
        pricesUploaded.addAndGet(count.toLong())
        lastSyncText = "${timeFormat.format(Date())} (+$count món)"
        notifyListeners()
    }

    fun notifyListeners() {
        for (l in listeners) {
            try {
                l()
            } catch (_: Exception) {
            }
        }
    }
}
