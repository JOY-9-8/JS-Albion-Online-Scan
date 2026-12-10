package com.tnc.jsalbionscan.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.tnc.jsalbionscan.ScanStats
import com.tnc.jsalbionscan.SessionTracker
import com.tnc.jsalbionscan.data.DailyStatsRepository
import com.tnc.jsalbionscan.data.ItemIconLoader
import com.tnc.jsalbionscan.data.ItemRepository
import com.tnc.jsalbionscan.data.MapRepository
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Bảng nổi (Floating Overlay) phong cách Obsidian & Royal Gold sang trọng:
 * - 5 Tab: 🏪 Chợ · ⛏️ Gather · 🎒 Loot · ⭐ Fame · ⚔️ DPS
 * - Kích thước cố định gọn gàng + ScrollView cuộn lên xuống mượt khi danh sách dài
 * - Nút ⚙️ Setting UI trực tiếp: Chỉnh kích thước UI, Chỉnh độ mờ UI, Bật/Tắt tâm Crosshair N·E·S·W
 * - Nút Rest ở dưới cùng, kéo thả tự do + thu gọn thành bong bóng
 */
class FloatingOverlayController(
    private val context: Context,
    private val onStopRequested: () -> Unit
) {
    private val numFmt = NumberFormat.getNumberInstance(Locale.US)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val crosshairOverlay = CompassCrosshairOverlay(context)

    private var rootView: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var expanded = true
    private var settingsOpen = false
    private var activeTab = 0 // 0=DPS, 1=Farm, 2=Gath, 3=Flip, 4=Map, 5=Check

    private var uiScale = OverlayPrefs.getScale(context)
    private var uiAlpha = OverlayPrefs.getAlpha(context)
    private var crosshairEnabled = OverlayPrefs.isCrosshairEnabled(context)

    private var bubbleView: TextView? = null
    private var txtHeaderTitle: TextView? = null
    private var panelContainer: LinearLayout? = null
    private var tabBarView: LinearLayout? = null
    private var tabButtons: List<TextView> = emptyList()
    private var bodyCardView: LinearLayout? = null
    private var bodyScrollView: ScrollView? = null
    private var settingsCardView: LinearLayout? = null
    private var btnSettingsView: TextView? = null
    private var btnCrosshairToggle: TextView? = null
    private var txtScaleLabel: TextView? = null
    private var txtAlphaLabel: TextView? = null
    private var btnResetSession: TextView? = null
    private var btnCopyDps: TextView? = null
    private var btnCheckBot: TextView? = null
    private var actionRowView: LinearLayout? = null
    private var txtBody: TextView? = null
    private var itemListContainer: LinearLayout? = null
    private var txtLog: TextView? = null
    private var quickAlertContainer: LinearLayout? = null
    private var txtQuickAlertHeader: TextView? = null
    private var quickAlertIconRow: LinearLayout? = null
    private var txtQuickAlertFooter: TextView? = null
    private var lastQuickAlertSig: String = ""
    private var lastItemsSignature: String = ""
    private var flipControlsView: LinearLayout? = null
    private var btnFlipBuyCity: TextView? = null
    private var btnFlipSellCity: TextView? = null
    private var btnFlipSort: TextView? = null
    private var btnFlipScan: TextView? = null
    private var flipBuyCity = "Thetford"
    private var flipSellCity = "Fort Sterling"
    private var flipSortMode = "profit_desc"
    private var flipLoading = false
    private var flipStatusMsg = "Chọn Mua → Bán rồi bấm 🔍 Quét"
    private data class FlipResultItem(
        val itemId: String,
        val label: String,
        val buyCity: String,
        val sellCity: String,
        val buySellPrice: Long,
        val buyBuyPrice: Long,
        val sellBuyPrice: Long,
        val sellSellPrice: Long,
        val profit: Long,
        val roi: Double,
        val buySource: String,
        val sellSource: String,
        val buyDateMs: Long,
        val sellDateMs: Long
    )
    private var flipItems: List<FlipResultItem> = emptyList()
    private val flipExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()

    private val uiUpdatePending = java.util.concurrent.atomic.AtomicBoolean(false)
    private val statsListener: () -> Unit = {
        if (uiUpdatePending.compareAndSet(false, true)) {
            mainHandler.post {
                uiUpdatePending.set(false)
                updateUi()
            }
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (rootView != null) {
                SessionTracker.pollRemoteQuickChecksIfNeeded()
                updateUi()
                mainHandler.postDelayed(this, 1000L)
            }
        }
    }

    fun show() {
        if (!Settings.canDrawOverlays(context)) return
        mainHandler.post {
            if (rootView != null) return@post
            uiScale = OverlayPrefs.getScale(context)
            uiAlpha = OverlayPrefs.getAlpha(context)
            crosshairEnabled = OverlayPrefs.isCrosshairEnabled(context)
            SessionTracker.squadRoomId = OverlayPrefs.getRoomId(context)
            SessionTracker.squadRoomSecret = OverlayPrefs.getRoomSecret(context)
            SessionTracker.minIpFilter = OverlayPrefs.getMinIpFilter(context)
            SessionTracker.minSilverFilter = OverlayPrefs.getMinSilverFilter(context)
            SessionTracker.ignoreSameGuildFilter = OverlayPrefs.isIgnoreSameGuild(context)
            createOverlayView()
            crosshairOverlay.setVisible(crosshairEnabled)
            ScanStats.addListener(statsListener)
            updateUi()
            mainHandler.postDelayed(ticker, 1000L)
        }
    }

    fun hide() {
        ScanStats.removeListener(statsListener)
        mainHandler.removeCallbacks(ticker)
        crosshairOverlay.hide()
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
    private fun sdp(value: Int): Int = (value * uiScale * context.resources.displayMetrics.density).roundToInt()
    private fun sp(value: Float): Float = value * uiScale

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
            alpha = uiAlpha
        }
        attachDragAndClick(bubble) { setExpanded(true) }
        bubbleView = bubble

        // Bảng nổi chính Obsidian & Royal Gold (kích thước cố định theo uiScale)
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#F20B1120", 16, "#D4AF37")
            setPadding(dp(11), dp(9), dp(11), dp(10))
            layoutParams = LinearLayout.LayoutParams(sdp(312), LinearLayout.LayoutParams.WRAP_CONTENT)
            alpha = uiAlpha
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = "🟢 ${ScanStats.currentCity} · ☁️ 0 giá"
            setTextColor(Color.parseColor("#D4AF37"))
            typeface = Typeface.DEFAULT_BOLD
            textSize = 11.2f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        txtHeaderTitle = title
        val btnSettings = TextView(context).apply {
            text = " ⚙️ "
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(dp(5), dp(3), dp(5), dp(3))
            background = roundedBg("#1E293B", 8, "#334155")
            setOnClickListener { toggleSettingsPanel() }
        }
        btnSettingsView = btnSettings

        val btnMin = TextView(context).apply {
            text = " ➖ "
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(dp(5), dp(3), dp(5), dp(3))
            background = roundedBg("#1E293B", 8, "#334155")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(5) }
            setOnClickListener { setExpanded(false) }
        }
        val btnStop = TextView(context).apply {
            text = " ⏹️ "
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(dp(5), dp(3), dp(5), dp(3))
            background = roundedBg("#B91C1C", 8)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(5) }
            setOnClickListener { onStopRequested() }
        }
        header.addView(title)
        header.addView(btnSettings)
        header.addView(btnMin)
        header.addView(btnStop)
        attachDragAndClick(header, null)

        // 7 Tab trong HorizontalScrollView: Chợ | Gather | Loot | Chest | Fame | DPS | Map
        val tabScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val tabBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val tabLabels = listOf("⚔️DPS", "🏰Farm", "⛏️Gath", "🔥Flip", "🗺️Map", "🔍Check")
        val builtTabs = ArrayList<TextView>()
        tabLabels.forEachIndexed { idx, label ->
            val tv = TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 9.8f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                setPadding(dp(7), dp(6), dp(7), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (idx > 0) leftMargin = dp(4)
                }
                setOnClickListener {
                    activeTab = idx
                    settingsOpen = false
                    lastItemsSignature = ""
                    applySettingsVisibility()
                    updateUi()
                }
            }
            builtTabs.add(tv)
            tabBar.addView(tv)
        }
        tabScroll.addView(tabBar)
        tabButtons = builtTabs
        tabBarView = tabBar

        // Thẻ nội dung chính có kích thước cố định + ScrollView cuộn lên xuống
        val bodyCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(7), dp(6), dp(7))
            background = roundedBg("#CC131B2E", 10, "#24324D")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(7) }
        }
        bodyCardView = bodyCard

        val flipCtrl = createFlipControlsBar()
        flipControlsView = flipCtrl
        bodyCard.addView(flipCtrl)

        val scrollView = ScrollView(context).apply {
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                sdp(170)
            )
        }
        bodyScrollView = scrollView

        val scrollInner = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, dp(4), 0)
        }

        val body = TextView(context).apply {
            setTextColor(Color.parseColor("#F1F5F9"))
            textSize = sp(11.2f)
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

        scrollInner.addView(body)
        scrollInner.addView(itemList)
        scrollView.addView(scrollInner)
        bodyCard.addView(scrollView)

        // Panel Cài đặt UI (Kích thước UI · Độ mờ UI · Tâm Crosshair N-E-S-W)
        val settingsCard = createSettingsCard()
        settingsCardView = settingsCard

        val logView = TextView(context).apply {
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 9.8f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(5) }
        }
        txtLog = logView

        val quickAlertBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = roundedBg("#7C2D12", 8, "#F59E0B")
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(5) }
        }
        val qaHeader = TextView(context).apply {
            setTextColor(Color.parseColor("#FEF08A"))
            textSize = 10.2f
            typeface = Typeface.DEFAULT_BOLD
        }
        val qaIconScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4); bottomMargin = dp(3) }
        }
        val qaIconRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        qaIconScroll.addView(qaIconRow)
        val qaFooter = TextView(context).apply {
            setTextColor(Color.parseColor("#FDE68A"))
            textSize = 9.8f
            typeface = Typeface.DEFAULT_BOLD
        }
        quickAlertBox.addView(qaHeader)
        quickAlertBox.addView(qaIconScroll)
        quickAlertBox.addView(qaFooter)
        quickAlertContainer = quickAlertBox
        txtQuickAlertHeader = qaHeader
        quickAlertIconRow = qaIconRow
        txtQuickAlertFooter = qaFooter

        // Hàng nút chức năng ở dưới cùng (📋 Sao chép DPS + Rest)
        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(7) }
            visibility = View.GONE
        }
        actionRowView = actionRow

        val copyDpsBtn = TextView(context).apply {
            text = "📋 Sao chép DPS"
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            textSize = 11.2f
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = roundedBg("#0F766E", 9, "#2DD4BF")
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1.3f
            ).apply { rightMargin = dp(6) }
            visibility = View.GONE
            setOnClickListener { copyPartyDpsReport() }
        }
        btnCopyDps = copyDpsBtn

        val checkBotBtn = TextView(context).apply {
            text = "🤖 Bot: OFF"
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            textSize = 11.2f
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = roundedBg("#334155", 9, "#64748B")
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1.3f
            ).apply { rightMargin = dp(6) }
            visibility = View.GONE
            setOnClickListener {
                SessionTracker.checkBotEnabled = !SessionTracker.checkBotEnabled
                ScanStats.log(if (SessionTracker.checkBotEnabled) "🤖 Bot Check Discord: BẬT" else "🤖 Bot Check Discord: TẮT")
                updateUi()
            }
        }
        btnCheckBot = checkBotBtn

        val resetBtn = TextView(context).apply {
            text = "Rest"
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#090D16"))
            textSize = 11.5f
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = roundedBg("#D4AF37", 9)
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
            setOnClickListener {
                if (activeTab == 4) {
                    MapRepository.clearAvaLinks()
                    ScanStats.log("Đã xóa liên kết cổng Ava Road đã quét.")
                } else {
                    SessionTracker.resetSession()
                }
                lastItemsSignature = ""
                updateUi()
            }
        }
        btnResetSession = resetBtn
        actionRow.addView(copyDpsBtn)
        actionRow.addView(checkBotBtn)
        actionRow.addView(resetBtn)

        panel.addView(header)
        panel.addView(tabScroll)
        panel.addView(bodyCard)
        panel.addView(settingsCard)
        panel.addView(logView)
        panel.addView(quickAlertBox)
        panel.addView(actionRow)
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

    private fun createSettingsCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = roundedBg("#E6131B2E", 10, "#D4AF37")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(7) }
            visibility = View.GONE
        }

        val headerTitle = TextView(context).apply {
            text = "⚙️ CÀI ĐẶT GIAO DIỆN (UI)"
            setTextColor(Color.parseColor("#D4AF37"))
            typeface = Typeface.DEFAULT_BOLD
            textSize = 11.5f
        }
        card.addView(headerTitle)

        // 1. Chỉnh kích thước UI (75% - 125%)
        val scaleLbl = TextView(context).apply {
            text = "📏 Kích thước UI: ${(uiScale * 100).roundToInt()}%"
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        txtScaleLabel = scaleLbl
        val scaleBar = SeekBar(context).apply {
            max = 50
            progress = ((uiScale - 0.75f) * 100f).roundToInt().coerceIn(0, 50)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    uiScale = 0.75f + (progress / 100f)
                    txtScaleLabel?.text = "📏 Kích thước UI: ${(uiScale * 100).roundToInt()}%"
                    OverlayPrefs.setScale(context, uiScale)
                    applyScaleAndAlpha()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        card.addView(scaleLbl)
        card.addView(scaleBar)

        // 2. Chỉnh độ mờ UI (35% - 100%)
        val alphaLbl = TextView(context).apply {
            text = "🌫️ Độ mờ UI: ${(uiAlpha * 100).roundToInt()}%"
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        txtAlphaLabel = alphaLbl
        val alphaBar = SeekBar(context).apply {
            max = 65
            progress = ((uiAlpha - 0.35f) * 100f).roundToInt().coerceIn(0, 65)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    uiAlpha = 0.35f + (progress / 100f)
                    txtAlphaLabel?.text = "🌫️ Độ mờ UI: ${(uiAlpha * 100).roundToInt()}%"
                    OverlayPrefs.setAlpha(context, uiAlpha)
                    applyScaleAndAlpha()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        card.addView(alphaLbl)
        card.addView(alphaBar)

        // 3. Bật/tắt tâm Crosshair mở rộng N · E · S · W
        val crosshairRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        val crosshairLbl = TextView(context).apply {
            text = "🧭 Tâm Crosshair N·E·S·W"
            setTextColor(Color.parseColor("#F8FAFC"))
            typeface = Typeface.DEFAULT_BOLD
            textSize = 11.5f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val crosshairBtn = TextView(context).apply {
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            textSize = 11f
            setPadding(dp(12), dp(5), dp(12), dp(5))
            setOnClickListener {
                crosshairEnabled = !crosshairEnabled
                OverlayPrefs.setCrosshairEnabled(context, crosshairEnabled)
                crosshairOverlay.setVisible(crosshairEnabled)
                refreshCrosshairButton()
            }
        }
        btnCrosshairToggle = crosshairBtn
        refreshCrosshairButton()

        crosshairRow.addView(crosshairLbl)
        crosshairRow.addView(crosshairBtn)
        card.addView(crosshairRow)

        // 4. Chọn Ngôn ngữ (VI / EN / ZH)
        val langLbl = TextView(context).apply {
            text = AppStrings.t(context, "language")
            setTextColor(Color.parseColor("#F8FAFC"))
            typeface = Typeface.DEFAULT_BOLD
            textSize = 11.5f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        val langRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(5) }
        }
        val langBtns = ArrayList<Pair<String, TextView>>()
        fun refreshLangButtons() {
            val cur = OverlayPrefs.getLanguage(context)
            for ((code, b) in langBtns) {
                val sel = code == cur
                b.setTextColor(if (sel) Color.parseColor("#090D16") else Color.parseColor("#CBD5E1"))
                b.background = if (sel) roundedBg("#D4AF37", 7) else roundedBg("#1E293B", 7, "#334155")
            }
            langLbl.text = AppStrings.t(context, "language")
            btnCopyDps?.text = AppStrings.t(context, "copy_dps")
            val tabKeys = listOf("tab_dps", "tab_farm", "tab_gath", "tab_flip", "tab_map", "tab_check")
            tabButtons.forEachIndexed { i, tv -> if (i < tabKeys.size) tv.text = AppStrings.t(context, tabKeys[i]) }
        }
        for ((code, label) in listOf("vi" to "Tiếng Việt", "en" to "English", "zh" to "中文")) {
            val b = TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 10.5f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(8), dp(5), dp(8), dp(5))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    rightMargin = dp(4)
                }
                setOnClickListener {
                    OverlayPrefs.setLanguage(context, code)
                    refreshLangButtons()
                    updateUi()
                }
            }
            langBtns.add(code to b)
            langRow.addView(b)
        }
        refreshLangButtons()
        card.addView(langLbl)
        card.addView(langRow)

        // 5. Phòng Squad / Guild (2 lớp) & Bộ lọc IP
        val roomLbl = TextView(context).apply {
            text = AppStrings.t(context, "squad_room")
            setTextColor(Color.parseColor("#F3D77D"))
            typeface = Typeface.DEFAULT_BOLD
            textSize = 11.5f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        val roomRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        val edtRoomId = android.widget.EditText(context).apply {
            hint = AppStrings.t(context, "room_id")
            setText(OverlayPrefs.getRoomId(context))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            textSize = 11f
            background = roundedBg("#0F172A", 6, "#334155")
            setPadding(dp(6), dp(5), dp(6), dp(5))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(4) }
        }
        val edtRoomSecret = android.widget.EditText(context).apply {
            hint = AppStrings.t(context, "room_secret")
            setText(OverlayPrefs.getRoomSecret(context))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            textSize = 11f
            background = roundedBg("#0F172A", 6, "#334155")
            setPadding(dp(6), dp(5), dp(6), dp(5))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f)
        }
        roomRow.addView(edtRoomId)
        roomRow.addView(edtRoomSecret)

        val filterRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(5) }
        }
        val edtMinIp = android.widget.EditText(context).apply {
            hint = AppStrings.t(context, "min_ip")
            setText(OverlayPrefs.getMinIpFilter(context).toString())
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            textSize = 11f
            background = roundedBg("#0F172A", 6, "#334155")
            setPadding(dp(6), dp(5), dp(6), dp(5))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) }
        }
        val btnSaveRoom = TextView(context).apply {
            text = AppStrings.t(context, "save")
            gravity = Gravity.CENTER
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#090D16"))
            background = roundedBg("#10B981", 7)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener {
                val rId = edtRoomId.text.toString().trim().uppercase()
                val rSec = edtRoomSecret.text.toString().trim()
                val mIp = edtMinIp.text.toString().trim().toIntOrNull() ?: 0
                OverlayPrefs.setRoomCredentials(context, rId, rSec)
                OverlayPrefs.setMinIpFilter(context, mIp)
                SessionTracker.squadRoomId = rId
                SessionTracker.squadRoomSecret = rSec
                SessionTracker.minIpFilter = mIp
                Toast.makeText(context, AppStrings.t(context, "saved"), Toast.LENGTH_SHORT).show()
            }
        }
        filterRow.addView(edtMinIp)
        filterRow.addView(btnSaveRoom)
        card.addView(roomLbl)
        card.addView(roomRow)
        card.addView(filterRow)

        return card
    }

    private fun refreshCrosshairButton() {
        val btn = btnCrosshairToggle ?: return
        if (crosshairEnabled) {
            btn.text = "BẬT"
            btn.setTextColor(Color.parseColor("#090D16"))
            btn.background = roundedBg("#D4AF37", 8)
        } else {
            btn.text = "TẮT"
            btn.setTextColor(Color.parseColor("#CBD5E1"))
            btn.background = roundedBg("#1E293B", 8, "#334155")
        }
    }

    private fun toggleSettingsPanel() {
        settingsOpen = !settingsOpen
        applySettingsVisibility()
        updateUi()
    }

    private fun applySettingsVisibility() {
        settingsCardView?.visibility = if (settingsOpen) View.VISIBLE else View.GONE
        bodyCardView?.visibility = if (settingsOpen) View.GONE else View.VISIBLE
        btnSettingsView?.background = if (settingsOpen) {
            roundedBg("#D4AF37", 8)
        } else {
            roundedBg("#1E293B", 8, "#334155")
        }
        btnSettingsView?.setTextColor(if (settingsOpen) Color.parseColor("#090D16") else Color.WHITE)
    }

    private fun applyScaleAndAlpha() {
        panelContainer?.let { panel ->
            panel.alpha = uiAlpha
            val lp = panel.layoutParams
            lp.width = sdp(312)
            panel.layoutParams = lp
        }
        bubbleView?.alpha = uiAlpha
        bodyScrollView?.let { sv ->
            val lp = sv.layoutParams
            lp.height = sdp(170)
            sv.layoutParams = lp
        }
        txtBody?.textSize = sp(11.2f)
        lastItemsSignature = ""
        updateUi()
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

        val iconSize = sdp(22).coerceIn(dp(18), dp(28))
        val icon = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(iconSize, iconSize).apply {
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
            textSize = sp(10.8f)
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
                textSize = sp(10.2f)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { leftMargin = dp(6) }
            }
            row.addView(sub)
        }
        return row
    }

    private fun createSectionHeader(title: String, addTopSpace: Boolean = false): TextView {
        return TextView(context).apply {
            text = title
            setTextColor(Color.parseColor("#D4AF37"))
            typeface = Typeface.DEFAULT_BOLD
            textSize = sp(10.8f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                if (addTopSpace) topMargin = dp(6)
                bottomMargin = dp(2)
            }
        }
    }

    private fun updateUi() {
        val uploaded = ScanStats.pricesUploaded.get()
        val captured = ScanStats.pricesCaptured.get()
        txtHeaderTitle?.text = "🟢 ${ScanStats.currentCity} · 💎${fmt(captured)} ☁️${fmt(uploaded)}"
        bubbleView?.text = when (activeTab) {
            0 -> "🟢 JS: $uploaded"
            1 -> "🏰 ${fmt(SessionTracker.getTotalFame())}"
            2 -> "⛏️ ${fmt(SessionTracker.getGatherProfitPerHour())}/h"
            else -> "⭐ ${fmt(SessionTracker.getTotalFame())}"
        }

        tabButtons.forEachIndexed { idx, tv ->
            if (!settingsOpen && idx == activeTab) {
                tv.background = roundedBg("#D4AF37", 7)
                tv.setTextColor(Color.parseColor("#090D16"))
            } else {
                tv.background = roundedBg("#162033", 7, "#24324D")
                tv.setTextColor(Color.parseColor("#CBD5E1"))
            }
        }

        val showActions = !settingsOpen
        actionRowView?.visibility = if (showActions) View.VISIBLE else View.GONE
        btnResetSession?.visibility = if (showActions) View.VISIBLE else View.GONE
        btnCopyDps?.visibility = if (!settingsOpen && activeTab == 0) View.VISIBLE else View.GONE
        btnCheckBot?.visibility = if (!settingsOpen && activeTab == 5) View.VISIBLE else View.GONE
        flipControlsView?.visibility = if (!settingsOpen && activeTab == 3) View.VISIBLE else View.GONE
        btnCheckBot?.apply {
            val on = SessionTracker.checkBotEnabled
            text = if (on) "🤖 Bot: ON" else "🤖 Bot: OFF"
            background = if (on) roundedBg("#15803D", 9, "#4ADE80") else roundedBg("#334155", 9, "#64748B")
        }
        txtLog?.text = ScanStats.lastLog
        val qAlert = SessionTracker.getActiveQuickCheckAlert()
        if (qAlert != null) {
            val allyGuild = when {
                qAlert.allianceName.isNotBlank() && qAlert.guildName.isNotBlank() -> "[${qAlert.allianceName}] | ${qAlert.guildName}"
                qAlert.guildName.isNotBlank() -> qAlert.guildName
                qAlert.allianceName.isNotBlank() -> "[${qAlert.allianceName}]"
                else -> "No Guild"
            }
            val ip = if (qAlert.itemPower > 0) "${fmt(qAlert.itemPower.toLong())} IP" else "-- IP"
            val est = if (qAlert.estValue > 0L) " · 💰 ${fmt(qAlert.estValue)}" else ""
            val mapDir = if (qAlert.direction.isNotBlank()) "${qAlert.zoneName} | ${qAlert.direction}" else qAlert.zoneName
            txtQuickAlertHeader?.text = "Inspect : ${qAlert.playerName} · $allyGuild · $ip$est"
            txtQuickAlertFooter?.text = "📍 $mapDir"

            val sig = buildString {
                append(qAlert.id).append(":")
                for (u in qAlert.equipmentUniqueNames) {
                    append(u).append("#").append(ItemIconLoader.getCached(u) != null).append(",")
                }
            }
            if (sig != lastQuickAlertSig) {
                lastQuickAlertSig = sig
                val row = quickAlertIconRow
                if (row != null) {
                    row.removeAllViews()
                    val iconSize = sdp(22).coerceIn(dp(18), dp(26))
                    for (uid in qAlert.equipmentUniqueNames) {
                        val iv = ImageView(context).apply {
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            layoutParams = LinearLayout.LayoutParams(iconSize, iconSize).apply {
                                rightMargin = dp(3)
                            }
                        }
                        val bmp = ItemIconLoader.getOrLoad(context, uid) {
                            mainHandler.post {
                                lastQuickAlertSig = ""
                                updateUi()
                            }
                        }
                        if (bmp != null) iv.setImageBitmap(bmp) else iv.background = roundedBg("#1E293B", 4, "#334155")
                        row.addView(iv)
                    }
                    row.visibility = if (qAlert.equipmentUniqueNames.isEmpty()) View.GONE else View.VISIBLE
                }
            }
            quickAlertContainer?.visibility = View.VISIBLE
        } else {
            quickAlertContainer?.visibility = View.GONE
            lastQuickAlertSig = ""
        }

        if (settingsOpen) return

        when (activeTab) {
            0 -> {
                txtBody?.visibility = View.VISIBLE
                txtBody?.text = buildDpsText()
                itemListContainer?.visibility = View.GONE
            }
            1 -> renderFarmTab()
            2 -> renderGatherTab()
            3 -> renderFlipTab()
            4 -> {
                txtBody?.visibility = View.VISIBLE
                txtBody?.text = buildMapText()
                itemListContainer?.visibility = View.GONE
            }
            else -> renderCheckTab()
        }
    }

    private fun createFlipControlsBar(): LinearLayout {
        val buyCities = listOf("Bridgewatch", "Fort Sterling", "Lymhurst", "Martlock", "Thetford", "Caerleon", "Brecilien")
        val sellCities = listOf("Fort Sterling", "Bridgewatch", "Lymhurst", "Martlock", "Thetford", "Caerleon", "Brecilien", "Black Market")

        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(5) }
        }
        val row1 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val buyBtn = TextView(context).apply {
            text = "🛒 Mua: $flipBuyCity ▾"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = sp(10.0f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(5), dp(6), dp(5))
            background = roundedBg("#1E293B", 7, "#334155")
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(4) }
            setOnClickListener { v ->
                val pop = android.widget.PopupMenu(context, v)
                buyCities.forEachIndexed { i, c -> pop.menu.add(0, i, i, c) }
                pop.setOnMenuItemClickListener { mi ->
                    flipBuyCity = buyCities[mi.itemId]
                    text = "🛒 Mua: $flipBuyCity ▾"
                    true
                }
                pop.show()
            }
        }
        val sellBtn = TextView(context).apply {
            text = "💰 Bán: $flipSellCity ▾"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = sp(10.0f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(5), dp(6), dp(5))
            background = roundedBg("#1E293B", 7, "#334155")
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { v ->
                val pop = android.widget.PopupMenu(context, v)
                sellCities.forEachIndexed { i, c -> pop.menu.add(0, i, i, c) }
                pop.setOnMenuItemClickListener { mi ->
                    flipSellCity = sellCities[mi.itemId]
                    text = "💰 Bán: $flipSellCity ▾"
                    true
                }
                pop.show()
            }
        }
        row1.addView(buyBtn)
        row1.addView(sellBtn)
        btnFlipBuyCity = buyBtn
        btnFlipSellCity = sellBtn

        val row2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        val sortBtn = TextView(context).apply {
            text = "💰 Giá cao → thấp"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = sp(9.8f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(5), dp(6), dp(5))
            background = roundedBg("#162033", 7, "#24324D")
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f).apply { rightMargin = dp(4) }
            setOnClickListener {
                flipSortMode = if (flipSortMode == "profit_desc") "newest" else "profit_desc"
                text = if (flipSortMode == "newest") "⏱️ Mới update" else "💰 Giá cao → thấp"
                if (flipItems.isNotEmpty()) fetchOverlayFlip()
            }
        }
        val scanBtn = TextView(context).apply {
            text = "🔍 Quét Flip"
            setTextColor(Color.parseColor("#090D16"))
            textSize = sp(10.0f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(5), dp(8), dp(5))
            background = roundedBg("#D4AF37", 7)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f)
            setOnClickListener { fetchOverlayFlip() }
        }
        row2.addView(sortBtn)
        row2.addView(scanBtn)
        btnFlipSort = sortBtn
        btnFlipScan = scanBtn

        box.addView(row1)
        box.addView(row2)
        return box
    }

    private fun fetchOverlayFlip() {
        if (flipBuyCity == flipSellCity) {
            flipStatusMsg = "⚠️ Chọn 2 thành phố khác nhau!"
            lastItemsSignature = ""
            updateUi()
            return
        }
        if (flipLoading) return
        flipLoading = true
        flipStatusMsg = "⏳ Đang quét $flipBuyCity → $flipSellCity..."
        lastItemsSignature = ""
        updateUi()

        val bCity = flipBuyCity
        val sCity = flipSellCity
        val sort = flipSortMode
        flipExecutor.execute {
            try {
                val url = "https://js-albion-online-scan-8vfd.onrender.com/api/albion-flip?buyCity=${java.net.URLEncoder.encode(bCity, "UTF-8")}&sellCity=${java.net.URLEncoder.encode(sCity, "UTF-8")}&sort=$sort"
                val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10000
                    readTimeout = 15000
                    setRequestProperty("x-api-key", "0634278")
                }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                conn.disconnect()
                val json = org.json.JSONObject(body)
                val arr = json.optJSONArray("items")
                val parsed = ArrayList<FlipResultItem>()
                if (arr != null) {
                    val maxN = minOf(arr.length(), 30)
                    for (i in 0 until maxN) {
                        val o = arr.optJSONObject(i) ?: continue
                        parsed.add(
                            FlipResultItem(
                                itemId = o.optString("itemId", ""),
                                label = o.optString("label", ""),
                                buyCity = o.optString("buyCity", bCity),
                                sellCity = o.optString("sellCity", sCity),
                                buySellPrice = o.optLong("buySellPrice", 0L),
                                buyBuyPrice = o.optLong("buyBuyPrice", 0L),
                                sellBuyPrice = o.optLong("sellBuyPrice", 0L),
                                sellSellPrice = o.optLong("sellSellPrice", 0L),
                                profit = o.optLong("profit", 0L),
                                roi = o.optDouble("roi", 0.0),
                                buySource = if (o.optString("buySource") == "tnc_live") "JS" else "AODP",
                                sellSource = if (o.optString("sellSource") == "tnc_live") "JS" else "AODP",
                                buyDateMs = o.optLong("buyDateMs", 0L),
                                sellDateMs = o.optLong("sellDateMs", 0L)
                            )
                        )
                    }
                }
                mainHandler.post {
                    flipLoading = false
                    flipItems = parsed
                    flipStatusMsg = if (code in 200..299) "✅ ${parsed.size} món: $bCity → $sCity" else "⚠️ Lỗi HTTP $code"
                    lastItemsSignature = ""
                    updateUi()
                }
            } catch (e: Exception) {
                mainHandler.post {
                    flipLoading = false
                    flipStatusMsg = "⚠️ Lỗi mạng: ${e.message ?: "timeout"}"
                    lastItemsSignature = ""
                    updateUi()
                }
            }
        }
    }

    private fun formatShortAge(ms: Long): String {
        if (ms <= 0L) return "--"
        val m = ((System.currentTimeMillis() - ms).coerceAtLeast(0L)) / 60_000L
        return when {
            m < 60L -> "${m}p"
            m < 48L * 60L -> "${m / 60L}h"
            else -> "${m / (24L * 60L)}d"
        }
    }

    private fun renderFlipTab() {
        txtBody?.visibility = View.VISIBLE
        txtBody?.text = flipStatusMsg
        val container = itemListContainer ?: return
        if (flipItems.isEmpty()) {
            container.visibility = View.GONE
            return
        }
        val sig = buildString {
            append("FLP:${uiScale}:${flipSortMode}:${flipBuyCity}:${flipSellCity}:")
            for (it in flipItems) {
                append("${it.itemId}=${it.profit}#${ItemIconLoader.getCached(it.itemId) != null};")
            }
        }
        container.visibility = View.VISIBLE
        if (sig == lastItemsSignature) return
        lastItemsSignature = sig

        container.removeAllViews()
        val iconSz = sdp(26).coerceIn(dp(22), dp(32))
        for (it in flipItems) {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(7), dp(5), dp(7), dp(5))
                background = roundedBg("#990B1120", 7, "#1E2D47")
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            val iv = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(iconSz, iconSz).apply { rightMargin = dp(7) }
            }
            val bmp = ItemIconLoader.getOrLoad(context, it.itemId) {
                mainHandler.post {
                    lastItemsSignature = ""
                    updateUi()
                }
            }
            if (bmp != null) iv.setImageBitmap(bmp) else iv.background = roundedBg("#1E293B", 4, "#334155")

            val info = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val titleTv = TextView(context).apply {
                text = it.label
                setTextColor(Color.parseColor("#F3D77D"))
                typeface = Typeface.DEFAULT_BOLD
                textSize = sp(10.2f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val bLine = "🛒 ${it.buyCity}: Bán ${fmt(it.buySellPrice)}${if (it.buyBuyPrice > 0L) " | Mua ${fmt(it.buyBuyPrice)}" else ""} (${it.buySource} ${formatShortAge(it.buyDateMs)})"
            val sLine = "💰 ${it.sellCity}: Mua ${if (it.sellBuyPrice > 0L) fmt(it.sellBuyPrice) else "--"}${if (it.sellSellPrice > 0L) " | Bán ${fmt(it.sellSellPrice)}" else ""} (${it.sellSource} ${formatShortAge(it.sellDateMs)})"
            val pSign = if (it.profit >= 0L) "+" else ""
            val pColor = if (it.profit >= 0L) "#4ADE80" else "#F87171"
            val subTv = TextView(context).apply {
                text = "$bLine\n$sLine"
                setTextColor(Color.parseColor("#CBD5E1"))
                textSize = sp(9.4f)
            }
            val profTv = TextView(context).apply {
                text = "Lãi: $pSign${fmt(it.profit)} ($pSign${String.format(Locale.US, "%.1f", it.roi)}%)"
                setTextColor(Color.parseColor(pColor))
                typeface = Typeface.DEFAULT_BOLD
                textSize = sp(9.8f)
            }
            info.addView(titleTv)
            info.addView(subTv)
            info.addView(profTv)
            card.addView(iv)
            card.addView(info)
            container.addView(card)
        }
    }

    private fun renderCheckTab() {
        val partyRoster = SessionTracker.getPartyRoster(12)
        val logs = SessionTracker.getActiveCheckLog(30)
        val container = itemListContainer ?: return

        if (partyRoster.isEmpty() && logs.isEmpty()) {
            txtBody?.visibility = View.VISIBLE
            txtBody?.text = "🔍 Chưa có Party hoặc lịch sử Inspect.\n👉 Vào Party để xem Role/IP hoặc bấm Inspect (Y) vào người chơi để kiểm tra trang bị."
            container.visibility = View.GONE
            return
        }

        txtBody?.visibility = View.GONE
        val sig = buildString {
            append("CHK:${uiScale}:P:")
            for (p in partyRoster) {
                append("${p.name}|${p.role}|${p.itemPower}|")
                for (u in p.equipmentUniqueNames) {
                    append("$u#${ItemIconLoader.getCached(u) != null},")
                }
                append(";")
            }
            append("L:")
            for (c in logs) {
                append("${c.guid}|${c.timeText}|${c.itemPower}|${c.getEstimatedGearValue()}|")
                for (u in c.equipmentUniqueNames) {
                    val hasIcon = ItemIconLoader.getCached(u) != null
                    append("$u#$hasIcon,")
                }
                append(";")
            }
        }
        container.visibility = View.VISIBLE
        if (sig == lastItemsSignature) return
        lastItemsSignature = sig

        container.removeAllViews()
        if (partyRoster.isNotEmpty()) {
            container.addView(createSectionHeader("👥 Party (${partyRoster.size}):"))
            val pIconSize = sdp(22).coerceIn(dp(18), dp(26))
            for (p in partyRoster) {
                val ipStr = if (p.itemPower > 0) "⚡ ${fmt(p.itemPower.toLong())} IP" else "⚡ -- IP"
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(7), dp(5), dp(7), dp(5))
                    background = roundedBg("#990F172A", 7, "#1E293B")
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(3) }
                }
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val nameTv = TextView(context).apply {
                    text = "👤 ${p.name} · ${p.role}"
                    setTextColor(Color.parseColor("#E2E8F0"))
                    typeface = Typeface.DEFAULT_BOLD
                    textSize = sp(10.5f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val ipTv = TextView(context).apply {
                    text = ipStr
                    setTextColor(Color.parseColor("#FDE047"))
                    textSize = sp(10.2f)
                    typeface = Typeface.DEFAULT_BOLD
                }
                row.addView(nameTv)
                row.addView(ipTv)
                card.addView(row)

                if (p.equipmentUniqueNames.isNotEmpty()) {
                    val iconScroll = HorizontalScrollView(context).apply {
                        isHorizontalScrollBarEnabled = false
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(3) }
                    }
                    val iconRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    for (uid in p.equipmentUniqueNames) {
                        val iv = ImageView(context).apply {
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            layoutParams = LinearLayout.LayoutParams(pIconSize, pIconSize).apply { rightMargin = dp(3) }
                        }
                        val bmp = ItemIconLoader.getOrLoad(context, uid) {
                            mainHandler.post {
                                lastItemsSignature = ""
                                updateUi()
                            }
                        }
                        if (bmp != null) iv.setImageBitmap(bmp) else iv.background = roundedBg("#1E293B", 4, "#334155")
                        iconRow.addView(iv)
                    }
                    iconScroll.addView(iconRow)
                    card.addView(iconScroll)
                }
                container.addView(card)
            }
        }
        if (logs.isEmpty()) return
        container.addView(createSectionHeader("🔍 Lịch sử Inspect (${logs.size}):", addTopSpace = partyRoster.isNotEmpty()))
        val iconSize = sdp(26).coerceIn(dp(22), dp(32))
        for (c in logs) {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(7), dp(6), dp(7), dp(6))
                background = roundedBg("#990B1120", 8, "#1E2D47")
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            val allyTag = if (c.allianceName.isNotBlank()) "[${c.allianceName}] " else ""
            val guildText = if (c.guildName.isNotBlank()) "$allyTag${c.guildName}" else "Không Guild"
            val ipText = if (c.itemPower > 0) "${fmt(c.itemPower.toLong())} IP" else "-- IP"
            val gearVal = c.getEstimatedGearValue()
            val estText = if (gearVal > 0L) " · 💰 Est: ${fmt(gearVal)}" else ""
            val headerTv = TextView(context).apply {
                text = "👤 ${c.playerName}  ·  🛡️ $guildText"
                setTextColor(Color.parseColor("#F3D77D"))
                typeface = Typeface.DEFAULT_BOLD
                textSize = sp(10.8f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val subTv = TextView(context).apply {
                text = "⚡ $ipText$estText"
                setTextColor(Color.parseColor("#E2E8F0"))
                textSize = sp(10.2f)
                maxLines = 1
            }
            card.addView(headerTv)
            card.addView(subTv)

            val iconScroll = HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            val iconRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            for (uid in c.equipmentUniqueNames) {
                val iv = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    layoutParams = LinearLayout.LayoutParams(iconSize, iconSize).apply {
                        rightMargin = dp(4)
                    }
                }
                val bmp = ItemIconLoader.getOrLoad(context, uid) {
                    mainHandler.post {
                        lastItemsSignature = ""
                        updateUi()
                    }
                }
                if (bmp != null) {
                    iv.setImageBitmap(bmp)
                } else {
                    iv.background = roundedBg("#1E293B", 5, "#334155")
                }
                iconRow.addView(iv)
            }
            iconScroll.addView(iconRow)
            card.addView(iconScroll)
            container.addView(card)
        }
    }

    private fun renderGatherTab() {
        val qty = SessionTracker.gatherCount.get()
        val gFame = SessionTracker.gatherFame.get()
        val fishQty = SessionTracker.fishingCount.get()
        val fishFame = SessionTracker.fishingFame.get()
        val profit = SessionTracker.getGatherProfit()
        val profitH = SessionTracker.getGatherProfitPerHour()
        val topItems = SessionTracker.getTopGatheredItems(20)

        val fishLine = if (fishQty > 0L || fishFame > 0L) {
            "\n🎣 Câu cá: ${fmt(fishQty)} · Fame cá: ${fmt(fishFame)}"
        } else ""

        txtBody?.visibility = View.VISIBLE
        txtBody?.text = "⛏️ Đã thu hoạch: ${fmt(qty)}\n" +
            "⭐ Fame Gather: ${fmt(gFame)}$fishLine\n" +
            "💵 Profit Gather: ${fmt(profit)} Silver\n" +
            "📈 Profit / giờ: ${fmt(profitH)} Silver/h"

        val container = itemListContainer ?: return
        if (topItems.isEmpty()) {
            container.visibility = View.GONE
            return
        }

        val sig = buildString {
            append("G:${uiScale}:")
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

    private fun renderFarmTab() {
        val sb = StringBuilder()
        val curRun = SessionTracker.currentFarmRun
        if (curRun != null) {
            val runSec = ((System.currentTimeMillis() - curRun.startMs).coerceAtLeast(1000L)) / 1000L
            val mm = runSec / 60L
            val ss = runSec % 60L
            sb.appendLine("🏰 CHUYẾN ĐANG FARM:")
            sb.appendLine("  📍 ${curRun.runName} (${curRun.runType}) · ⏱️ ${mm}m${ss}s")
            sb.appendLine("  ⭐ +${fmt(curRun.fame)} Fame · 💰 +${fmt(curRun.silver)} Silver · 📦 ${curRun.chests} Rương · 🎒 ${curRun.lootCount} Loot")
            sb.appendLine()
        }

        val runs = SessionTracker.farmRunHistory.take(4)
        if (runs.isNotEmpty()) {
            sb.appendLine("📜 CHUYẾN GẦN ĐÂY (${SessionTracker.farmRunHistory.size}):")
            for (r in runs) {
                val dur = ((r.endMs - r.startMs).coerceAtLeast(1000L)) / 1000L
                val mm = dur / 60L
                val ss = dur % 60L
                sb.appendLine("• ${r.runName} (${mm}m${ss}s): ⭐${fmt(r.fame)} · 💰${fmt(r.silver)} · 📦${r.chests}")
            }
            sb.appendLine()
        }

        sb.appendLine(buildChestText())
        sb.appendLine()
        sb.append(buildFameSilverText())

        txtBody?.visibility = View.VISIBLE
        txtBody?.text = sb.toString().trimEnd()

        renderLootTabItemsOnly()
    }

    private fun renderLootTabItemsOnly() {
        val selfLogs = SessionTracker.getSelfLootLog(40)
        val otherLogs = SessionTracker.getOtherLootLog(40)
        val container = itemListContainer ?: return

        if (selfLogs.isEmpty() && otherLogs.isEmpty()) {
            container.visibility = View.GONE
            return
        }

        val sig = buildString {
            append("LS:${uiScale}:")
            for (it in selfLogs) {
                val hasIcon = ItemIconLoader.getCached(it.uniqueName) != null
                append("${it.timeText}|${it.uniqueName}|${it.quantity}|${it.source}#$hasIcon;")
            }
            append("LO:")
            for (it in otherLogs) {
                val hasIcon = ItemIconLoader.getCached(it.uniqueName) != null
                append("${it.timeText}|${it.looter}|${it.uniqueName}|${it.quantity}|${it.source}#$hasIcon;")
            }
        }
        container.visibility = View.VISIBLE
        if (sig == lastItemsSignature) return
        lastItemsSignature = sig

        container.removeAllViews()
        val allLoot = ArrayList<SessionTracker.LootEntry>(selfLogs.size + otherLogs.size).apply {
            addAll(selfLogs)
            addAll(otherLogs)
        }
        val grouped = LinkedHashMap<String, MutableList<SessionTracker.LootEntry>>()
        for (it in allLoot) {
            grouped.getOrPut(it.looter.ifBlank { "Tôi" }) { ArrayList() }.add(it)
        }
        val sortedLooters = grouped.entries.sortedWith(
            compareByDescending<Map.Entry<String, MutableList<SessionTracker.LootEntry>>> { entry ->
                entry.value.any { it.isSelf }
            }.thenByDescending { entry ->
                entry.value.sumOf { e ->
                    val p = if (e.uniqueName.isNotBlank()) ItemRepository.getCachedPrice(e.uniqueName) else 0L
                    p * e.quantity
                }
            }
        )

        val totalAllQty = allLoot.sumOf { it.quantity }
        val totalAllSilver = allLoot.sumOf { e ->
            val p = if (e.uniqueName.isNotBlank()) ItemRepository.getCachedPrice(e.uniqueName) else 0L
            p * e.quantity
        }
        val totalSilverStr = if (totalAllSilver > 0L) " · ~${fmt(totalAllSilver)}" else ""
        container.addView(createSectionHeader("🎒 Loot (${fmt(totalAllQty.toLong())} món$totalSilverStr):", addTopSpace = true))

        val iconSz = sdp(20).coerceIn(dp(18), dp(24))
        for ((looterName, entries) in sortedLooters) {
            val isSelfLooter = entries.any { it.isSelf }
            val looterTotal = entries.sumOf { it.quantity }
            val merged = LinkedHashMap<String, Triple<String, String, Int>>() // key -> (uniqueName, displayName, qty)
            for (e in entries) {
                val key = e.uniqueName.ifBlank { e.itemName }
                val prev = merged[key]
                if (prev == null) {
                    merged[key] = Triple(e.uniqueName, e.itemName, e.quantity)
                } else {
                    merged[key] = Triple(prev.first, prev.second, prev.third + e.quantity)
                }
            }
            val sortedItems = merged.values.sortedByDescending { (uid, _, qty) ->
                val unit = if (uid.isNotBlank()) ItemRepository.getCachedPrice(uid) else 0L
                unit * qty
            }
            val looterSilver = sortedItems.sumOf { (uid, _, qty) ->
                val unit = if (uid.isNotBlank()) ItemRepository.getCachedPrice(uid) else 0L
                unit * qty
            }

            val box = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(7), dp(5), dp(7), dp(5))
                background = roundedBg("#990F172A", 7, if (isSelfLooter) "#14532D" else "#1E293B")
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            val looterValTag = if (looterSilver > 0L) " · ~${fmt(looterSilver)}" else ""
            val headTv = TextView(context).apply {
                text = "${if (isSelfLooter) "🟢 " else "🟡 "}$looterName (${fmt(looterTotal.toLong())} món$looterValTag)"
                setTextColor(Color.parseColor(if (isSelfLooter) "#4ADE80" else "#F3D77D"))
                typeface = Typeface.DEFAULT_BOLD
                textSize = sp(10.5f)
            }
            box.addView(headTv)

            val maxShow = 6
            val topItems = sortedItems.take(maxShow)
            for ((uid, displayName, qty) in topItems) {
                val unit = if (uid.isNotBlank()) ItemRepository.getCachedPrice(uid) else 0L
                val itemTotal = unit * qty
                val lineRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(3) }
                }
                val iv = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    layoutParams = LinearLayout.LayoutParams(iconSz, iconSz).apply { rightMargin = dp(6) }
                }
                val bmp = if (uid.contains("_")) ItemIconLoader.getOrLoad(context, uid) {
                    mainHandler.post {
                        lastItemsSignature = ""
                        updateUi()
                    }
                } else null
                if (bmp != null) iv.setImageBitmap(bmp) else iv.background = roundedBg("#1E293B", 4, "#334155")

                val shortName = if (displayName.length > 22) displayName.take(20) + "…" else displayName
                val valStr = if (itemTotal > 0L) " · ~${fmt(itemTotal)}" else ""
                val itemTv = TextView(context).apply {
                    text = "$shortName x$qty$valStr"
                    setTextColor(Color.parseColor(if (itemTotal >= 50_000L) "#FBBF24" else "#E2E8F0"))
                    textSize = sp(9.8f)
                    maxLines = 1
                }
                lineRow.addView(iv)
                lineRow.addView(itemTv)
                box.addView(lineRow)
            }
            if (sortedItems.size > maxShow) {
                val extraCount = sortedItems.drop(maxShow).sumOf { it.third }
                val extraTv = TextView(context).apply {
                    text = "+${fmt(extraCount.toLong())} món nhỏ khác..."
                    setTextColor(Color.parseColor("#94A3B8"))
                    textSize = sp(9.2f)
                    setPadding(dp(26), dp(2), 0, 0)
                }
                box.addView(extraTv)
            }
            container.addView(box)
        }
    }

    private fun buildChestText(): String {
        val g = SessionTracker.chestGreenCount.get()
        val b = SessionTracker.chestBlueCount.get()
        val p = SessionTracker.chestPurpleCount.get()
        val y = SessionTracker.chestGoldCount.get()
        val logs = SessionTracker.getActiveChestLog(25)

        val sb = StringBuilder()
        val totalChestProfit = logs.filter { it.quality != "PENDING" }.sumOf { it.getEstimatedProfit() }
        sb.appendLine("📦 TỔNG PHẨM CHẤT RƯƠNG:")
        sb.appendLine("🟢 Green: $g · 🔵 Blue: $b · 🟣 Purple: $p · 🟡 Gold: $y")
        if (totalChestProfit > 0L) {
            sb.appendLine("💰 Tổng Profit Rương: ~${fmt(totalChestProfit)} Silver")
        }

        if (logs.isEmpty()) {
            sb.appendLine()
            sb.append("👉 Khi gặp rương trong Dungeon/Open World, tool sẽ hiện Loại rương, Phẩm chất và Tổng Profit rương.")
            return sb.toString().trimEnd()
        }

        val latest = logs.first()
        val latestProfit = latest.getEstimatedProfit()
        sb.appendLine()
        sb.appendLine("✨ RƯƠNG GẦN NHẤT:")
        sb.appendLine("  Loại: ${latest.chestColor} (${latest.chestType})")
        sb.appendLine("  Phẩm chất: ${latest.qualityLabel}")
        if (latest.quality != "PENDING" && latestProfit > 0L) {
            sb.appendLine("  💰 Profit rương: ~${fmt(latestProfit)} Silver")
        }
        sb.appendLine("  ⏱️ [${latest.timeText}]")

        if (logs.size > 1) {
            sb.appendLine()
            sb.appendLine("📋 Lịch sử rương (${logs.size}):")
            for (c in logs) {
                val qTag = when (c.quality) {
                    "GOLD" -> "🟡Gold"
                    "PURPLE" -> "🟣Purple"
                    "BLUE" -> "🔵Blue"
                    "GREEN" -> "🟢Green"
                    else -> "⏳Chờ"
                }
                val pVal = c.getEstimatedProfit()
                val profitStr = if (c.quality != "PENDING" && pVal > 0L) " · 💰~${fmt(pVal)}" else ""
                sb.appendLine("• [${c.timeText}] ${c.chestColor} (${c.chestType}) → $qTag$profitStr")
            }
        }
        return sb.toString().trimEnd()
    }

    private fun buildFameSilverText(): String {
        val elapsedMin = SessionTracker.getElapsedSeconds() / 60L
        val today = DailyStatsRepository.getTodaySnapshot()
        return "🔴 Fame Đỏ (Combat): ${fmt(SessionTracker.redFame.get())}\n" +
            "🟡 Fame Vàng (Credit): ${fmt(SessionTracker.yellowFame.get())}\n" +
            "⚡ Fame / giờ: ${fmt(SessionTracker.getFamePerHour())}\n" +
            "💰 Silver nhặt: ${fmt(SessionTracker.silverGained.get())}\n" +
            "📈 Silver / giờ: ${fmt(SessionTracker.getSilverPerHour())}\n" +
            "⏱️ Phiên: ${elapsedMin} phút\n" +
            "─────────────\n" +
            "📅 Hôm nay (${today.date}):\n" +
            "⭐ Fame: ${fmt(today.redFame + today.yellowFame)} · 💰 Silver: ${fmt(today.silverGained)}\n" +
            "⛏️ Gather: ${fmt(today.gatherCount)} (~${fmt(today.gatherProfit)} Silver)"
    }

    private fun buildDpsText(): String {
        val party = SessionTracker.getPartyCombatMembers(10)
        val others = SessionTracker.getOtherCombatMembers(10)
        if (party.isEmpty() && others.isEmpty()) {
            return "⚔️ Chưa có dữ liệu Dame / Heal của người chơi trong map."
        }

        val combatSec = SessionTracker.getCombatSeconds()
        val allDmg = (party.sumOf { it.damage } + others.sumOf { it.damage }).coerceAtLeast(1L)
        val sb = StringBuilder()

        if (party.isNotEmpty()) {
            sb.appendLine("👥 Party của tôi:")
            party.forEachIndexed { idx, m ->
                val dps = m.getDps()
                val hps = m.getHps()
                val pct = (m.damage * 100L) / allDmg
                val healTag = if (m.healing > 0L) " | 💚${fmt(m.healing)} (${fmt(hps)}/s)" else ""
                sb.appendLine("${idx + 1}. ${m.name}: ⚔️${fmt(m.damage)} (${fmt(dps)}/s · $pct%)$healTag")
            }
        }

        if (others.isNotEmpty()) {
            if (sb.isNotEmpty()) sb.appendLine()
            sb.appendLine("👤 Ngoài Party (trong map):")
            others.forEachIndexed { idx, m ->
                val dps = m.getDps()
                val hps = m.getHps()
                val pct = (m.damage * 100L) / allDmg
                val healTag = if (m.healing > 0L) " | 💚${fmt(m.healing)} (${fmt(hps)}/s)" else ""
                sb.appendLine("${idx + 1}. ${m.name}: ⚔️${fmt(m.damage)} (${fmt(dps)}/s · $pct%)$healTag")
            }
        }

        return sb.toString().trimEnd()
    }

    private fun copyPartyDpsReport() {
        val party = SessionTracker.getPartyCombatMembers(20)
        val others = SessionTracker.getOtherCombatMembers(20)
        val list = if (party.isNotEmpty()) party else others
        if (list.isEmpty()) {
            ScanStats.log("⚠️ Chưa có dữ liệu DPS để sao chép.")
            Toast.makeText(context, "Chưa có dữ liệu DPS", Toast.LENGTH_SHORT).show()
            return
        }
        val combatSec = SessionTracker.getCombatSeconds()
        val totalDmg = list.sumOf { it.damage }.coerceAtLeast(1L)
        val totalHeal = list.sumOf { it.healing }
        val timeText = String.format("%02d:%02d", combatSec / 60L, combatSec % 60L)
        val title = if (party.isNotEmpty()) "DPS PARTY" else "DPS METER"

        val sb = StringBuilder()
        sb.appendLine(title)
        sb.appendLine("Time: $timeText")
        list.forEach { m ->
            val role = SessionTracker.getPlayerRolePlain(m.name)
            val dps = m.damage / combatSec
            val hps = m.healing / combatSec
            val pct = (m.damage * 100L) / totalDmg
            val healTag = if (m.healing > 0L) " | Heal: ${fmt(m.healing)} (${fmt(hps)}/s)" else ""
            sb.appendLine("${m.name}: $role - ${fmt(m.damage)} (${fmt(dps)}/s | $pct%)$healTag")
        }
        val totalDmgSum = list.sumOf { it.damage }
        val totalHealTag = if (totalHeal > 0L) " | Heal Total: ${fmt(totalHeal)}" else ""
        sb.append("Dame Total: ${fmt(totalDmgSum)} (${fmt(totalDmgSum / combatSec)}/s)$totalHealTag")

        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("DPS Meter Report", sb.toString()))
        ScanStats.log("✅ Đã sao chép log DPS Meter (${list.size} người)!")
        Toast.makeText(context, "✅ Đã sao chép log DPS Meter!", Toast.LENGTH_SHORT).show()
    }

    private fun buildMapText(): String {
        val curId = MapRepository.currentClusterId
        val curNode = MapRepository.getZone(curId)
        val curName = curNode?.name ?: MapRepository.currentZoneName
        val curType = curNode?.type ?: MapRepository.currentZoneType
        val curBadge = MapRepository.getZoneBadge(curType)
        val tierSuffix = if (!curNode?.tier.isNullOrEmpty()) " [${curNode?.tier}]" else ""
        val totalAva = MapRepository.getTotalActiveAvaLinks()

        val sb = StringBuilder()
        sb.appendLine("📍 Hiện tại: $curBadge $curName$tierSuffix")
        sb.appendLine("🟣 Cổng Ava đã nối hôm nay: $totalAva")

        val objectives = MapRepository.getActiveZoneObjectives()
        if (objectives.isNotEmpty()) {
            val nowMs = System.currentTimeMillis()
            sb.appendLine()
            sb.appendLine("⚡ SỰ KIỆN TRONG MAP NÀY (${objectives.size}):")
            for (obj in objectives.take(20)) {
                val timeStr = if (obj.unlockAtMs > nowMs) {
                    val remSec = (obj.unlockAtMs - nowMs) / 1000L
                    String.format("mở sau %02d:%02d", remSec / 60L, remSec % 60L)
                } else {
                    "Đang mở"
                }
                sb.appendLine("  ${obj.icon} ${obj.title} — $timeStr")
            }
        }

        if (curId.isEmpty() || curNode == null) {
            sb.append("👉 Di chuyển qua 1 map bất kỳ để tự nhận diện & gợi ý đường thoát an toàn.")
            return sb.toString().trimEnd()
        }

        // 1) Chi tiết map Ava Road (Rương Green/Blue/Gold, Bãi Gather Lớn|Nhỏ, Cổng Brecilien, Tier)
        if (curNode.type == "AVA") {
            val hasBrec = MapRepository.hasBrecilienPortal(curId)
            sb.appendLine()
            sb.appendLine("🟣 THÔNG TIN AVA ROAD (${curNode.tier.ifEmpty { "Ava" }}):")
            sb.appendLine("  📦 Rương: 🟢Green ${curNode.greenChests} · 🔵Blue ${curNode.blueChests} · 🟡Gold ${curNode.goldChests}")
            sb.appendLine("  ⛏️ Gather: ${MapRepository.formatGatherSpots(curNode.gatherSpots)}")
            sb.appendLine("  🌀 Cổng Brecilien: ${if (hasBrec) "✅ CÓ cổng về Brecilien" else "❌ Chưa thấy trong map"}")
        }

        // 2) Tuyến đường thoát gank an toàn gần nhất (KHÔNG BAO GIỜ chỉ vào Static Dungeon)
        val routes = MapRepository.findSafeEscapeRoutes(curId)
        if (routes.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("🛡️ TUYẾN ĐƯỜNG AN TOÀN:")
            for (r in routes) {
                val hopText = if (r.hops == 0) "đang an toàn" else "${r.hops} map"
                sb.appendLine("${r.label} ($hopText):")
                val chain = r.steps.joinToString(" → ") { st ->
                    val prefix = if (st.viaAvaPortal) "🟣" else MapRepository.getZoneBadge(st.zoneType)
                    "$prefix${st.zoneName}"
                }
                sb.appendLine("  $chain")
            }
        }

        // 3) Cổng Ava Road đang nối trực tiếp với map hiện tại (kèm sẵn Tier/Rương/Gather trước khi vào!)
        val directAva = MapRepository.getDirectAvaConnections(curId)
        if (directAva.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("🟣 Cổng Ava nối với map này:")
            val now = System.currentTimeMillis()
            for ((node, link) in directAva) {
                val remMin = ((link.expiresAtMs - now) / 60_000L).coerceAtLeast(1L)
                val h = remMin / 60L
                val m = remMin % 60L
                val b = MapRepository.getZoneBadge(node.type)
                val tag = MapRepository.formatAvaCompactTag(node)
                val tagStr = if (tag.isNotEmpty()) " [$tag]" else ""
                sb.appendLine("  ↔ $b ${node.name}$tagStr (~${h}h${m}p)")
            }
        }

        // 4) Tách riêng Cổng Open World (sắp xếp từ AN TOÀN nhất -> NGUY HIỂM nhất) và Static Dungeon
        val smartNeighbors = MapRepository.getSmartNeighbors(curId)
        if (smartNeighbors.isNotEmpty()) {
            val openWorldExits = ArrayList<String>()
            val staticExits = ArrayList<String>()
            for (n in smartNeighbors) {
                when (n.type) {
                    "STATIC" -> {
                        val t = if (n.tier.isNotEmpty()) " (${n.tier})" else ""
                        staticExits.add("Static: ${n.name}$t")
                    }
                    "OTHER" -> continue
                    else -> {
                        val b = if (MapRepository.isHideoutZone(n.id)) "🏠" else MapRepository.getZoneBadge(n.type)
                        openWorldExits.add("$b${n.name}")
                    }
                }
            }
            if (openWorldExits.isNotEmpty()) {
                sb.appendLine()
                sb.appendLine("🚪 Lối ra (xếp theo độ an toàn): ${openWorldExits.take(6).joinToString(", ")}")
            }
            if (staticExits.isNotEmpty()) {
                sb.append("⚔️ ${staticExits.joinToString(" · ")}")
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
