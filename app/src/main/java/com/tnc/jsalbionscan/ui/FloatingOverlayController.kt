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
import android.widget.LinearLayout
import android.widget.TextView
import com.tnc.jsalbionscan.ScanStats
import com.tnc.jsalbionscan.SessionTracker
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

/**
 * Bảng nổi (Floating Overlay) đa tab kéo thả tự do + phóng to / thu nhỏ:
 * - Tab 1: 🏪 Chợ (Market scan + đổi nhanh thành phố)
 * - Tab 2: 🎒 Loot (Ai vừa loot vật phẩm gì)
 * - Tab 3: ⭐ Fame/💰 (Fame đỏ, Fame vàng, Fame/giờ, Silver, Silver/giờ)
 * - Tab 4: ⚔️ DPS (Damage / DPS & Heal / HPS từng thành viên trong party)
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

    private val numFmt = NumberFormat.getNumberInstance(Locale.US)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var rootView: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var expanded = true
    private var activeTab = 0 // 0=Chợ, 1=Loot, 2=Fame/Silver, 3=DPS

    private var bubbleView: TextView? = null
    private var panelContainer: LinearLayout? = null
    private var tabButtons: List<TextView> = emptyList()
    private var txtCityBtn: TextView? = null
    private var btnResetSession: TextView? = null
    private var txtBody: TextView? = null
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

    private fun fmt(value: Long): String = numFmt.format(value)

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
            x = dp(10)
            y = dp(80)
        }
        params = lp

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        // 1. Chế độ Thu nhỏ (Bong bóng kéo thả)
        val bubble = TextView(context).apply {
            text = "📡 JS Scan"
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = roundedBg("#E60F172A", 20, "#38BDF8")
            visibility = View.GONE
        }
        attachDragAndClick(bubble) { setExpanded(true) }
        bubbleView = bubble

        // 2. Chế độ Phóng to (Bảng 4 tab)
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#EA0F172A", 14, "#38BDF8")
            setPadding(dp(10), dp(8), dp(10), dp(10))
            minimumWidth = dp(260)
        }

        // Header kéo thả + Thu nhỏ + Dừng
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
            textSize = 13f
            setPadding(dp(6), dp(2), dp(6), dp(2))
            background = roundedBg("#334155", 6)
            setOnClickListener { setExpanded(false) }
        }
        val btnStop = TextView(context).apply {
            text = " ⏹️ "
            setTextColor(Color.WHITE)
            textSize = 13f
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

        // Hàng 4 Tab: Chợ | Loot | Fame/💰 | DPS
        val tabBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        val tabLabels = listOf("🏪Chợ", "🎒Loot", "⭐Fame", "⚔️DPS")
        val builtTabs = ArrayList<TextView>()
        tabLabels.forEachIndexed { idx, label ->
            val tv = TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 11f
                setTextColor(Color.WHITE)
                setPadding(dp(4), dp(5), dp(4), dp(5))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) leftMargin = dp(4)
                }
                setOnClickListener {
                    activeTab = idx
                    updateUi()
                }
            }
            builtTabs.add(tv)
            tabBar.addView(tv)
        }
        tabButtons = builtTabs

        // Nút phụ theo tab (Đổi thành phố ở tab Chợ / Reset phiên ở các tab khác)
        val cityBtn = TextView(context).apply {
            text = "🏙️ Chợ: ${ScanStats.currentCity} (chạm đổi)"
            setTextColor(Color.parseColor("#FDE047"))
            textSize = 11.5f
            setPadding(dp(8), dp(4), dp(8), dp(4))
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

        val resetBtn = TextView(context).apply {
            text = "🔄 Reset phiên (Fame / Silver / Loot / DPS)"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 11f
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = roundedBg("#1E293B", 8)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
            visibility = View.GONE
            setOnClickListener {
                SessionTracker.resetSession()
                updateUi()
            }
        }
        btnResetSession = resetBtn

        val body = TextView(context).apply {
            setTextColor(Color.parseColor("#F1F5F9"))
            textSize = 11.5f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        txtBody = body

        val logView = TextView(context).apply {
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 10f
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        txtLog = logView

        panel.addView(header)
        panel.addView(tabBar)
        panel.addView(cityBtn)
        panel.addView(resetBtn)
        panel.addView(body)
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
        val uploaded = ScanStats.pricesUploaded.get()
        val totalFame = SessionTracker.getTotalFame()
        bubbleView?.text = if (activeTab == 0) "📡 JS: $uploaded" else "⭐ ${fmt(totalFame)}"

        tabButtons.forEachIndexed { idx, tv ->
            tv.background = if (idx == activeTab) roundedBg("#0284C7", 6) else roundedBg("#1E293B", 6)
        }

        txtCityBtn?.visibility = if (activeTab == 0) View.VISIBLE else View.GONE
        btnResetSession?.visibility = if (activeTab != 0) View.VISIBLE else View.GONE
        txtCityBtn?.text = "🏙️ Chợ: ${ScanStats.currentCity} (chạm đổi)"

        txtBody?.text = when (activeTab) {
            0 -> buildMarketText()
            1 -> buildLootText()
            2 -> buildFameSilverText()
            else -> buildDpsText()
        }
        txtLog?.text = ScanStats.lastLog
    }

    private fun buildMarketText(): String {
        return "📡 Gói UDP: ${fmt(ScanStats.packetsScanned.get())}\n" +
            "💎 Giá bắt được: ${fmt(ScanStats.pricesCaptured.get())}\n" +
            "☁️ Đã gửi Bot JOY: ${fmt(ScanStats.pricesUploaded.get())}\n" +
            "🕒 Đồng bộ: ${ScanStats.lastSyncText}"
    }

    private fun buildLootText(): String {
        val logs = SessionTracker.lootLog.take(6)
        if (logs.isEmpty()) return "🎒 Chưa ghi nhận lượt loot nào trong phiên này."
        return logs.joinToString("\n") {
            "• [${it.timeText}] ${it.looter} ← ${it.quantity}× ${it.itemName}"
        }
    }

    private fun buildFameSilverText(): String {
        val elapsedMin = SessionTracker.getElapsedSeconds() / 60L
        return "🔴 Fame Đỏ (Combat): ${fmt(SessionTracker.redFame.get())}\n" +
            "🟡 Fame Vàng (Credit): ${fmt(SessionTracker.yellowFame.get())}\n" +
            "⚡ Tốc độ Fame: ${fmt(SessionTracker.getFamePerHour())} / giờ\n" +
            "💰 Silver nhặt: ${fmt(SessionTracker.silverGained.get())}\n" +
            "📈 Tốc độ Silver: ${fmt(SessionTracker.getSilverPerHour())} / giờ\n" +
            "⏱️ Thời gian phiên: ${elapsedMin} phút"
    }

    private fun buildDpsText(): String {
        val members = SessionTracker.getTopDamageMembers(6)
        if (members.isEmpty()) return "⚔️ Chưa có dữ liệu Dame / Heal của Party."
        val combatSec = SessionTracker.getCombatSeconds()
        val totalDmg = members.sumOf { it.damage }.coerceAtLeast(1L)
        return members.mapIndexed { idx, m ->
            val dps = m.damage / combatSec
            val hps = m.healing / combatSec
            val pct = (m.damage * 100L) / totalDmg
            val healTag = if (m.healing > 0L) " | 💚${fmt(m.healing)} (${fmt(hps)}/s)" else ""
            "${idx + 1}. ${m.name}: ⚔️${fmt(m.damage)} (${fmt(dps)}/s · $pct%)$healTag"
        }.joinToString("\n")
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
