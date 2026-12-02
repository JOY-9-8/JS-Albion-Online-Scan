package com.tnc.jsalbionscan.ui

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.tnc.jsalbionscan.ScanStats
import com.tnc.jsalbionscan.SessionTracker
import com.tnc.jsalbionscan.data.ItemIconLoader
import com.tnc.jsalbionscan.data.ItemRepository
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

/**
 * Bảng nổi (Floating Overlay) phong cách Obsidian & Royal Gold sang trọng:
 * - 5 Tab: 🏪 Chợ · ⛏️ Gather · 🎒 Loot · ⭐ Fame · ⚔️ DPS
 * - Hiển thị đúng Icon vật phẩm chính chủ từ Albion Online Render API cho tab Gather & Loot
 * - Nút Rest ở dưới cùng, kéo thả tự do + thu gọn thành bong bóng
 */
class FloatingOverlayController(
    private val context: Context,
    private val onStopRequested: () -> Unit
) {
    private val numFmt = NumberFormat.getNumberInstance(Locale.US)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var rootView: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var expanded = true
    private var activeTab = 0 // 0=Chợ, 1=Gather, 2=Loot, 3=Fame, 4=DPS

    private var bubbleView: TextView? = null
    private var panelContainer: LinearLayout? = null
    private var tabButtons: List<TextView> = emptyList()
    private var btnResetSession: TextView? = null
    private var txtBody: TextView? = null
    private var itemListContainer: LinearLayout? = null
    private var txtLog: TextView? = null
    private var lastItemsSignature: String = ""

    private val statsListener: () -> Unit = {
        mainHandler.post { updateUi() }
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (rootView != null) {
                updateUi()
                mainHandler.postDelayed(this, 1000L)
            }
        }
    }

    fun show() {
        if (!Settings.canDrawOverlays(context)) return
        mainHandler.post {
            if (rootView != null) return@post
            createOverlayView()
            ScanStats.addListener(statsListener)
            updateUi()
            mainHandler.postDelayed(ticker, 1000L)
        }
    }

    fun hide() {
        ScanStats.removeListener(statsListener)
        mainHandler.removeCallbacks(ticker)
        mainHandler.post {
            rootView?.let {
                try {
                    windowManager.removeView(it)
                } catch (_: Exception) {
                }
            }
            rootView = null
            params = null
            lastItemsSignature = ""
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    private fun roundedBg(colorHex: String, radiusDp: Int, strokeHex: String? = null): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(colorHex))
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeHex != null) setStroke(dp(1), Color.parseColor(strokeHex))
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
            y = dp(76)
        }
        params = lp

        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        // Bong bóng thu gọn viền vàng Royal Gold
        val bubble = TextView(context).apply {
            text = "🟢 JS"
            setTextColor(Color.parseColor("#F8FAFC"))
            typeface = Typeface.DEFAULT_BOLD
            textSize = 12f
            setPadding(dp(13), dp(8), dp(13), dp(8))
            background = roundedBg("#EB090D16", 20, "#D4AF37")
            visibility = View.GONE
        }
        attachDragAndClick(bubble) { setExpanded(true) }
        bubbleView = bubble

        // Bảng nổi chính Obsidian & Royal Gold
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#F00B1120", 16, "#D4AF37")
            setPadding(dp(11), dp(9), dp(11), dp(10))
            minimumWidth = dp(296)
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = "🟢 ONLINE · JS SCAN"
            setTextColor(Color.parseColor("#D4AF37"))
            typeface = Typeface.DEFAULT_BOLD
            textSize = 12.5f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnMin = TextView(context).apply {
            text = " ➖ "
            setTextColor(Color.WHITE)
            textSize = 12.5f
            setPadding(dp(6), dp(3), dp(6), dp(3))
            background = roundedBg("#1E293B", 8, "#334155")
            setOnClickListener { setExpanded(false) }
        }
        val btnStop = TextView(context).apply {
            text = " ⏹️ "
            setTextColor(Color.WHITE)
            textSize = 12.5f
            setPadding(dp(6), dp(3), dp(6), dp(3))
            background = roundedBg("#B91C1C", 8)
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

        // 5 Tab: Chợ | Gather | Loot | Fame | DPS
        val tabBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val tabLabels = listOf("🏪Chợ", "⛏️Gather", "🎒Loot", "⭐Fame", "⚔️DPS")
        val builtTabs = ArrayList<TextView>()
        tabLabels.forEachIndexed { idx, label ->
            val tv = TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 10.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                setPadding(dp(3), dp(6), dp(3), dp(6))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) leftMargin = dp(3)
                }
                setOnClickListener {
                    activeTab = idx
                    lastItemsSignature = ""
                    updateUi()
                }
            }
            builtTabs.add(tv)
            tabBar.addView(tv)
        }
        tabButtons = builtTabs

        // Thẻ nội dung chính (chứa text thống kê + danh sách vật phẩm có icon)
        val bodyCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = roundedBg("#CC131B2E", 10, "#24324D")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(7) }
        }

        val body = TextView(context).apply {
            setTextColor(Color.parseColor("#F1F5F9"))
            textSize = 11.5f
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        txtBody = body

        val itemList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(5) }
        }
        itemListContainer = itemList

        bodyCard.addView(body)
        bodyCard.addView(itemList)

        val logView = TextView(context).apply {
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 10f
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(5) }
        }
        txtLog = logView

        // Nút Rest đặt ở dưới cùng
        val resetBtn = TextView(context).apply {
            text = "Rest"
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#090D16"))
            textSize = 11.5f
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = roundedBg("#D4AF37", 9)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(7) }
            visibility = View.GONE
            setOnClickListener {
                SessionTracker.resetSession()
                lastItemsSignature = ""
                updateUi()
            }
        }
        btnResetSession = resetBtn

        panel.addView(header)
        panel.addView(tabBar)
        panel.addView(bodyCard)
        panel.addView(logView)
        panel.addView(resetBtn)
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

    private fun createItemRow(uniqueName: String, label: String, subLabel: String? = null): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(3), dp(4), dp(3))
            background = roundedBg("#990B1120", 7, "#1E2D47")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(3) }
        }

        val icon = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply {
                rightMargin = dp(6)
            }
        }
        val bmp = ItemIconLoader.getOrLoad(context, uniqueName) {
            mainHandler.post {
                lastItemsSignature = ""
                updateUi()
            }
        }
        if (bmp != null) {
            icon.setImageBitmap(bmp)
        } else {
            icon.background = roundedBg("#1E293B", 5, "#334155")
        }

        val txt = TextView(context).apply {
            text = label
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        row.addView(icon)
        row.addView(txt)

        if (!subLabel.isNullOrEmpty()) {
            val sub = TextView(context).apply {
                text = subLabel
                setTextColor(Color.parseColor("#F3D77D"))
                typeface = Typeface.DEFAULT_BOLD
                textSize = 10.5f
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { leftMargin = dp(6) }
            }
            row.addView(sub)
        }
        return row
    }

    private fun updateUi() {
        val uploaded = ScanStats.pricesUploaded.get()
        bubbleView?.text = when (activeTab) {
            0 -> "🟢 JS: $uploaded"
            1 -> "⛏️ ${fmt(SessionTracker.getGatherProfitPerHour())}/h"
            else -> "⭐ ${fmt(SessionTracker.getTotalFame())}"
        }

        tabButtons.forEachIndexed { idx, tv ->
            if (idx == activeTab) {
                tv.background = roundedBg("#D4AF37", 7)
                tv.setTextColor(Color.parseColor("#090D16"))
            } else {
                tv.background = roundedBg("#162033", 7, "#24324D")
                tv.setTextColor(Color.parseColor("#CBD5E1"))
            }
        }

        btnResetSession?.visibility = if (activeTab != 0) View.VISIBLE else View.GONE

        when (activeTab) {
            0 -> {
                txtBody?.visibility = View.VISIBLE
                txtBody?.text = buildMarketText()
                itemListContainer?.visibility = View.GONE
            }
            1 -> renderGatherTab()
            2 -> renderLootTab()
            3 -> {
                txtBody?.visibility = View.VISIBLE
                txtBody?.text = buildFameSilverText()
                itemListContainer?.visibility = View.GONE
            }
            else -> {
                txtBody?.visibility = View.VISIBLE
                txtBody?.text = buildDpsText()
                itemListContainer?.visibility = View.GONE
            }
        }
        txtLog?.text = ScanStats.lastLog
    }

    private fun renderGatherTab() {
        val qty = SessionTracker.gatherCount.get()
        val gFame = SessionTracker.gatherFame.get()
        val profit = SessionTracker.getGatherProfit()
        val profitH = SessionTracker.getGatherProfitPerHour()
        val topItems = SessionTracker.getTopGatheredItems(5)

        txtBody?.visibility = View.VISIBLE
        txtBody?.text = "⛏️ Đã thu hoạch: ${fmt(qty)}\n" +
            "⭐ Fame Gather: ${fmt(gFame)}\n" +
            "💵 Profit Gather: ${fmt(profit)} Silver\n" +
            "📈 Profit / giờ: ${fmt(profitH)} Silver/h"

        val container = itemListContainer ?: return
        if (topItems.isEmpty()) {
            container.visibility = View.GONE
            return
        }

        val sig = buildString {
            append("G:")
            for (it in topItems) {
                val p = ItemRepository.getCachedPrice(it.uniqueName)
                val hasIcon = ItemIconLoader.getCached(it.uniqueName) != null
                append("${it.uniqueName}=${it.quantity}@$p#$hasIcon;")
            }
        }
        container.visibility = View.VISIBLE
        if (sig == lastItemsSignature) return
        lastItemsSignature = sig

        container.removeAllViews()
        for (it in topItems) {
            val unit = ItemRepository.getCachedPrice(it.uniqueName)
            val valText = if (unit > 0L) "~${fmt(unit * it.quantity)}" else null
            container.addView(
                createItemRow(
                    uniqueName = it.uniqueName,
                    label = "${it.displayName} ×${fmt(it.quantity)}",
                    subLabel = valText
                )
            )
        }
    }

    private fun createSectionHeader(title: String, addTopSpace: Boolean = false): TextView {
        return TextView(context).apply {
            text = title
            setTextColor(Color.parseColor("#D4AF37"))
            typeface = Typeface.DEFAULT_BOLD
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                if (addTopSpace) topMargin = dp(6)
                bottomMargin = dp(2)
            }
        }
    }

    private fun renderLootTab() {
        val selfLogs = SessionTracker.getSelfLootLog(4)
        val otherLogs = SessionTracker.getOtherLootLog(4)
        val container = itemListContainer ?: return

        if (selfLogs.isEmpty() && otherLogs.isEmpty()) {
            txtBody?.visibility = View.VISIBLE
            txtBody?.text = "🎒 Chưa ghi nhận lượt loot nào trong phiên."
            container.visibility = View.GONE
            return
        }

        txtBody?.visibility = View.GONE
        val sig = buildString {
            append("LS:")
            for (it in selfLogs) {
                val hasIcon = ItemIconLoader.getCached(it.uniqueName) != null
                append("${it.timeText}|${it.uniqueName}|${it.quantity}#$hasIcon;")
            }
            append("LO:")
            for (it in otherLogs) {
                val hasIcon = ItemIconLoader.getCached(it.uniqueName) != null
                append("${it.timeText}|${it.looter}|${it.uniqueName}|${it.quantity}#$hasIcon;")
            }
        }
        container.visibility = View.VISIBLE
        if (sig == lastItemsSignature) return
        lastItemsSignature = sig

        container.removeAllViews()
        if (selfLogs.isNotEmpty()) {
            container.addView(createSectionHeader("🎒 Tôi đã loot:"))
            for (it in selfLogs) {
                container.addView(
                    createItemRow(
                        uniqueName = it.uniqueName,
                        label = "[${it.timeText}] ${it.itemName}",
                        subLabel = "×${it.quantity}"
                    )
                )
            }
        }
        if (otherLogs.isNotEmpty()) {
            container.addView(createSectionHeader("👥 Người khác loot:", addTopSpace = selfLogs.isNotEmpty()))
            for (it in otherLogs) {
                container.addView(
                    createItemRow(
                        uniqueName = it.uniqueName,
                        label = "[${it.timeText}] ${it.looter} ← ${it.itemName}",
                        subLabel = "×${it.quantity}"
                    )
                )
            }
        }
    }

    private fun buildMarketText(): String {
        return "🏙️ Thành phố: ${ScanStats.currentCity}\n" +
            "📡 Gói UDP: ${fmt(ScanStats.packetsScanned.get())}\n" +
            "💎 Giá bắt được: ${fmt(ScanStats.pricesCaptured.get())}\n" +
            "☁️ Đã gửi Bot: ${fmt(ScanStats.pricesUploaded.get())} · ${ScanStats.lastSyncText}"
    }

    private fun buildFameSilverText(): String {
        val elapsedMin = SessionTracker.getElapsedSeconds() / 60L
        return "🔴 Fame Đỏ (Combat): ${fmt(SessionTracker.redFame.get())}\n" +
            "🟡 Fame Vàng (Credit): ${fmt(SessionTracker.yellowFame.get())}\n" +
            "⚡ Fame / giờ: ${fmt(SessionTracker.getFamePerHour())}\n" +
            "💰 Silver nhặt: ${fmt(SessionTracker.silverGained.get())}\n" +
            "📈 Silver / giờ: ${fmt(SessionTracker.getSilverPerHour())}\n" +
            "⏱️ Phiên: ${elapsedMin} phút"
    }

    private fun buildDpsText(): String {
        val party = SessionTracker.getPartyCombatMembers(5)
        val others = SessionTracker.getOtherCombatMembers(5)
        if (party.isEmpty() && others.isEmpty()) {
            return "⚔️ Chưa có dữ liệu Dame / Heal của người chơi trong map."
        }

        val combatSec = SessionTracker.getCombatSeconds()
        val allDmg = (party.sumOf { it.damage } + others.sumOf { it.damage }).coerceAtLeast(1L)
        val sb = StringBuilder()

        if (party.isNotEmpty()) {
            sb.appendLine("👥 Party của tôi:")
            party.forEachIndexed { idx, m ->
                val dps = m.damage / combatSec
                val hps = m.healing / combatSec
                val pct = (m.damage * 100L) / allDmg
                val healTag = if (m.healing > 0L) " | 💚${fmt(m.healing)} (${fmt(hps)}/s)" else ""
                sb.appendLine("${idx + 1}. ${m.name}: ⚔️${fmt(m.damage)} (${fmt(dps)}/s · $pct%)$healTag")
            }
        }

        if (others.isNotEmpty()) {
            if (sb.isNotEmpty()) sb.appendLine()
            sb.appendLine("👤 Ngoài Party (trong map):")
            others.forEachIndexed { idx, m ->
                val dps = m.damage / combatSec
                val hps = m.healing / combatSec
                val pct = (m.damage * 100L) / allDmg
                val healTag = if (m.healing > 0L) " | 💚${fmt(m.healing)} (${fmt(hps)}/s)" else ""
                sb.appendLine("${idx + 1}. ${m.name}: ⚔️${fmt(m.damage)} (${fmt(dps)}/s · $pct%)$healTag")
            }
        }

        return sb.toString().trimEnd()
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
