package com.tnc.jsalbionscan.ui

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import com.tnc.jsalbionscan.R
import com.tnc.jsalbionscan.data.ItemIconLoader
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Hiển thị thông báo Inspect kiểu Messenger (Heads-up Notification) kèm Icon trang bị thay vì tên chữ.
 */
object MessengerNotificationHelper {
    private const val CHANNEL_ID = "js_tool_inspect_msg"
    private const val NOTIF_ID_BASE = 7001
    private val executor = Executors.newFixedThreadPool(4)
    private val iconPool = Executors.newFixedThreadPool(8)

    fun showInspectNotification(
        context: Context,
        title: String,
        subtitle: String,
        equipmentUniqueNames: List<String>,
        notifKey: String = title
    ) {
        val appCtx = context.applicationContext
        val equipList = equipmentUniqueNames.filter { it.isNotBlank() }.take(8)
        val notifId = NOTIF_ID_BASE + ((notifKey.hashCode() and 0x7FFFFFFF) % 1000)
        executor.execute {
            val stripBitmap = buildEquipmentStripBitmap(appCtx, equipList)
            val nm = appCtx.getSystemService(NotificationManager::class.java) ?: return@execute
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "JS TOOL Inspect Messenger",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Messenger-style inspect alerts with equipment icons"
                }
                nm.createNotificationChannel(ch)
            }

            val rv = RemoteViews(appCtx.packageName, R.layout.notif_inspect_messenger).apply {
                setTextViewText(R.id.txtNotifTitle, title)
                setTextViewText(R.id.txtNotifSub, subtitle)
                if (stripBitmap != null) {
                    setViewVisibility(R.id.imgNotifEquip, View.VISIBLE)
                    setImageViewBitmap(R.id.imgNotifEquip, stripBitmap)
                } else {
                    setViewVisibility(R.id.imgNotifEquip, View.GONE)
                }
            }

            val builder = NotificationCompat.Builder(appCtx, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(subtitle)
                .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .setCustomContentView(rv)
                .setCustomBigContentView(rv)
                .setCustomHeadsUpContentView(rv)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setTimeoutAfter(8000L)

            nm.notify(notifId, builder.build())
        }
    }

    private fun buildEquipmentStripBitmap(context: Context, uniqueNames: List<String>): Bitmap? {
        if (uniqueNames.isEmpty()) return null
        val iconSize = 84
        val pad = 12
        val gap = 8
        val count = uniqueNames.size
        val width = (pad * 2 + count * iconSize + (count - 1) * gap).coerceAtLeast(320)
        val height = iconSize + pad * 2

        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.parseColor("#0F172A"))

        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }

        val bitmaps = arrayOfNulls<Bitmap>(uniqueNames.size)
        val latch = CountDownLatch(uniqueNames.size)
        for ((idx, uid) in uniqueNames.withIndex()) {
            iconPool.execute {
                try {
                    bitmaps[idx] = ItemIconLoader.getOrLoadBlocking(context, uid)
                } finally {
                    latch.countDown()
                }
            }
        }
        try {
            latch.await(2500L, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
        }

        for (idx in uniqueNames.indices) {
            val left = (pad + idx * (iconSize + gap)).toFloat()
            val top = pad.toFloat()
            val rect = RectF(left, top, left + iconSize, top + iconSize)
            canvas.drawRoundRect(rect, 12f, 12f, boxPaint)
            canvas.drawRoundRect(rect, 12f, 12f, borderPaint)

            val iconBmp = bitmaps[idx]
            if (iconBmp != null) {
                val dst = RectF(left + 6f, top + 6f, left + iconSize - 6f, top + iconSize - 6f)
                canvas.drawBitmap(iconBmp, null, dst, null)
            }
        }
        return bmp
    }
}
