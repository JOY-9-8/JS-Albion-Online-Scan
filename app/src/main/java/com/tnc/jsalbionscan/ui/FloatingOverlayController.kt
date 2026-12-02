package com.tnc.jsalbionscan.ui

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.tnc.jsalbionscan.ScanStats
import kotlin.math.abs

/**
 * Bảng nổi (Floating Overlay) hiển thị trên màn hình game:
 * - Kéo thả tự do mọi vị trí trên màn hình
 * - Phóng to (xem chi tiết + đổi nhanh thành phố + dừng quét) / Thu nhỏ thành bong bóng gọn nhẹ
 */
class FloatingOverlayController(
    private val context: Context,
    private val onStopRequested: () -> Unit,
    private val onCityChanged: (String) -> Unit
) {
    private val cities = listOf(
        "Bridgewatch",
        "Fort Sterling",
        "Lymhurst",
        "Martlock",
        "Thetford",
        "Caerleon",
        "Brecilien",
        "Black Market"
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var rootView: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var expanded = true

    private var bubbleView: TextView? = null
    private var panelContainer: LinearLayout? = null
    private var txtCityBtn: TextView? = null
    private var txtStats: TextView? = null
    private var txtLog: TextView? = null

    private val statsListener: () -> Unit = {
        mainHandler.post { updateUi() }
    }

    fun show() {
        if (!Settings.canDrawOverlays(context)) return
        mainHandler.post {
            if (rootView != null) return@post
            createOverlayView()
            ScanStats.addListener(statsListener)
            updateUi()
        }
    }

    fun hide() {
        ScanStats.removeListener(statsListener)
        mainHandler.post {
            rootView?.let {
                try {
                    windowManager.removeView(it)
                } catch (_: Exception) {
                }
            }
            rootView = null
            params = null
        }
    }

    private fun dp(value: Int): Int {
        return (value * context.resources.displayMetrics.density).toInt()
    }

    private fun roundedBg(colorHex: String, radiusDp: Int, strokeHex: String? = null): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(colorHex))
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeHex != null) {
                setStroke(dp(1), Color.parseColor(strokeHex))
            }
        }
    }

    private fun createOverlayView() {
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(90)
        }
        params = lp

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        // ===== 1. CHẾ ĐỘ THU NHỎ (BONG BÓNG KÉO THẢ) =====
        val bubble = TextView(context).apply {
            text = "📡 JS: 0"
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = roundedBg("#E60F172A", 20, "#38BDF8")
            visibility = View.GONE
        }
        attachDragAndClick(bubble) {
            setExpanded(true)
        }
        bubbleView = bubble

        // ===== 2. CHẾ ĐỘ PHÓNG TO (BẢNG CHI TIẾT) =====
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#E60F172A", 14, "#38BDF8")
            setPadding(dp(10), dp(8), dp(10), dp(10))
            minimumWidth = dp(220)
        }

        // Thanh tiêu đề kéo thả + nút Thu nhỏ + nút Dừng
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = "📡 JS Albion Scan"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnMin = TextView(context).apply {
            text = " ➖ "
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(dp(6), dp(2), dp(6), dp(2))
            background = roundedBg("#334155", 6)
            setOnClickListener { setExpanded(false) }
        }
        val btnStop = TextView(context).apply {
            text = " ⏹️ "
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(dp(6), dp(2), dp(6), dp(2))
            background = roundedBg("#DC2626", 6)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(6) }
            setOnClickListener { onStopRequested() }
        }
        header.addView(title)
        header.addView(btnMin)
        header.addView(btnStop)
        attachDragAndClick(header, null)

        // Nút đổi nhanh thành phố ngay trên bảng nổi
        val cityBtn = TextView(context).apply {
            text = "🏙️ Chợ: ${ScanStats.currentCity} (chạm đổi)"
            setTextColor(Color.parseColor("#FDE047"))
            textSize = 12f
            setPadding(dp(8), dp(5), dp(8), dp(5))
            background = roundedBg("#1E293B", 8)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
            setOnClickListener {
                val curIdx = cities.indexOf(ScanStats.currentCity)
                val nextCity = cities[(curIdx + 1) % cities.size]
                ScanStats.currentCity = nextCity
                onCityChanged(nextCity)
                updateUi()
            }
        }
        txtCityBtn = cityBtn

        val stats = TextView(context).apply {
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 11.5f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        txtStats = stats

        val logView = TextView(context).apply {
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 10.5f
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        txtLog = logView

        panel.addView(header)
        panel.addView(cityBtn)
        panel.addView(stats)
        panel.addView(logView)
        panelContainer = panel

        root.addView(bubble)
        root.addView(panel)
        rootView = root

        try {
            windowManager.addView(root, lp)
        } catch (_: Exception) {
            rootView = null
        }
    }

    private fun setExpanded(isExpanded: Boolean) {
        expanded = isExpanded
        bubbleView?.visibility = if (isExpanded) View.GONE else View.VISIBLE
        panelContainer?.visibility = if (isExpanded) View.VISIBLE else View.GONE
        updateUi()
    }

    private fun updateUi() {
        val captured = ScanStats.pricesCaptured.get()
        val uploaded = ScanStats.pricesUploaded.get()
        val packets = ScanStats.packetsScanned.get()

        bubbleView?.text = "📡 JS: $uploaded"
        txtCityBtn?.text = "🏙️ Chợ: ${ScanStats.currentCity} (chạm đổi)"
        txtStats?.text = "📡 Gói UDP: $packets · 💎 Bắt: $captured\n☁️ Đã gửi Bot: $uploaded · 🕒 ${ScanStats.lastSyncText}"
        txtLog?.text = ScanStats.lastLog
    }

    private fun attachDragAndClick(view: View, onClick: (() -> Unit)?) {
        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        view.setOnTouchListener { _, event ->
            val lp = params ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = lp.x
                    initY = lp.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    lp.x = initX + dx
                    lp.y = initY + dy
                    rootView?.let {
                        try {
                            windowManager.updateViewLayout(it, lp)
                        } catch (_: Exception) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) onClick?.invoke()
                    true
                }
                else -> false
            }
        }
    }
}
