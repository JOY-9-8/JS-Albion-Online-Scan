package com.tnc.jsalbionscan

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.tnc.jsalbionscan.data.DailyStatsRepository
import com.tnc.jsalbionscan.data.ItemIconLoader
import com.tnc.jsalbionscan.data.ItemRepository
import com.tnc.jsalbionscan.data.MapRepository
import com.tnc.jsalbionscan.net.AuthManager
import com.tnc.jsalbionscan.net.OtaUpdater
import com.tnc.jsalbionscan.vpn.AlbionVpnService
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var layoutLoginScreen: LinearLayout
    private lateinit var layoutMainScreen: LinearLayout
    private lateinit var edtAuthUser: EditText
    private lateinit var edtAuthPass: EditText
    private lateinit var chkRememberMe: CheckBox
    private lateinit var btnAuthLogin: TextView
    private lateinit var btnAuthRegister: TextView
    private lateinit var btnForgotPass: TextView

    private lateinit var txtAuthInfo: TextView
    private lateinit var txtStatus: TextView
    private lateinit var btnAuthLogout: TextView
    private lateinit var layoutExpiredActions: LinearLayout
    private lateinit var txtExpiredMsg: TextView
    private lateinit var btnCheckRenew: TextView
    private lateinit var btnOtaUpdate: TextView
    private lateinit var btnToggleScan: TextView
    private lateinit var txtCityTile: TextView
    private lateinit var txtMarketTile: TextView
    private lateinit var txtGatherTile: TextView
    private lateinit var txtFameTile: TextView
    private lateinit var txtStats: TextView
    private lateinit var txtLog: TextView
    private lateinit var txtHistoryTitle: TextView
    private lateinit var txtDailyHistory: TextView
    private lateinit var btnPrevDay: TextView
    private lateinit var btnNextDay: TextView
    private lateinit var historyItemsContainer: LinearLayout

    private lateinit var spFlipBuyCity: Spinner
    private lateinit var spFlipSellCity: Spinner
    private lateinit var spFlipSort: Spinner
    private lateinit var btnScanFlip: TextView
    private lateinit var txtFlipStatus: TextView
    private lateinit var flipResultsContainer: LinearLayout

    private val numFmt = NumberFormat.getNumberInstance(Locale.US)
    private val flipExecutor = Executors.newSingleThreadExecutor()
    private var selectedHistoryIndex = 0
    private var lastHistoryItemsSig = ""

    private val buyCities = listOf("Bridgewatch", "Fort Sterling", "Lymhurst", "Martlock", "Thetford", "Caerleon", "Brecilien")
    private val sellCities = listOf("Fort Sterling", "Bridgewatch", "Lymhurst", "Martlock", "Thetford", "Caerleon", "Brecilien", "Black Market")
    private val sortOptions = listOf("💰 Giá cao đến thấp", "⏱️ Thời gian mới update gần nhất")

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            launchVpnService()
        } else {
            ScanStats.log("Bạn chưa cấp quyền VPN nên chưa thể bắt đầu quét.")
        }
    }

    private val statsListener: () -> Unit = {
        runOnUiThread { renderStats() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        DailyStatsRepository.init(this)
        ItemRepository.initAsync(this)
        MapRepository.initAsync(this)

        layoutLoginScreen = findViewById(R.id.layoutLoginScreen)
        layoutMainScreen = findViewById(R.id.layoutMainScreen)
        edtAuthUser = findViewById(R.id.edtAuthUser)
        edtAuthPass = findViewById(R.id.edtAuthPass)
        chkRememberMe = findViewById(R.id.chkRememberMe)
        btnAuthLogin = findViewById(R.id.btnAuthLogin)
        btnAuthRegister = findViewById(R.id.btnAuthRegister)
        btnForgotPass = findViewById(R.id.btnForgotPass)

        txtAuthInfo = findViewById(R.id.txtAuthInfo)
        txtStatus = findViewById(R.id.txtStatus)
        btnAuthLogout = findViewById(R.id.btnAuthLogout)
        layoutExpiredActions = findViewById(R.id.layoutExpiredActions)
        txtExpiredMsg = findViewById(R.id.txtExpiredMsg)
        btnCheckRenew = findViewById(R.id.btnCheckRenew)
        btnOtaUpdate = findViewById(R.id.btnOtaUpdate)
        btnToggleScan = findViewById(R.id.btnToggleScan)
        txtCityTile = findViewById(R.id.txtCityTile)
        txtMarketTile = findViewById(R.id.txtMarketTile)
        txtGatherTile = findViewById(R.id.txtGatherTile)
        txtFameTile = findViewById(R.id.txtFameTile)
        txtStats = findViewById(R.id.txtStats)
        txtLog = findViewById(R.id.txtLog)
        txtHistoryTitle = findViewById(R.id.txtHistoryTitle)
        txtDailyHistory = findViewById(R.id.txtDailyHistory)
        btnPrevDay = findViewById(R.id.btnPrevDay)
        btnNextDay = findViewById(R.id.btnNextDay)
        historyItemsContainer = findViewById(R.id.historyItemsContainer)

        spFlipBuyCity = findViewById(R.id.spFlipBuyCity)
        spFlipSellCity = findViewById(R.id.spFlipSellCity)
        spFlipSort = findViewById(R.id.spFlipSort)
        btnScanFlip = findViewById(R.id.btnScanFlip)
        txtFlipStatus = findViewById(R.id.txtFlipStatus)
        flipResultsContainer = findViewById(R.id.flipResultsContainer)

        AuthManager.init(this)
        val (rem, savedUser, savedPass) = AuthManager.getRememberedCredentials(this)
        chkRememberMe.isChecked = rem
        if (rem) {
            edtAuthUser.setText(savedUser)
            edtAuthPass.setText(savedPass)
        }

        setupAuthActions()
        setupFlipSection()
        renderAuthState()

        if (AuthManager.currentState.loggedIn) {
            AuthManager.verifySession(this) { _, msg ->
                if (msg.isNotBlank()) ScanStats.log(msg)
                if (!AuthManager.isSubscriptionActive() && ScanStats.isRunning.get()) {
                    stopService(Intent(this, AlbionVpnService::class.java).apply { action = AlbionVpnService.ACTION_STOP })
                }
                renderAuthState()
                renderStats()
            }
        }

        btnPrevDay.setOnClickListener {
            val maxIdx = DailyStatsRepository.getAllDaysDescending().size
            if (selectedHistoryIndex < maxIdx) {
                selectedHistoryIndex++
                lastHistoryItemsSig = ""
                renderDailyHistory()
            }
        }
        btnNextDay.setOnClickListener {
            if (selectedHistoryIndex > 0) {
                selectedHistoryIndex--
                lastHistoryItemsSig = ""
                renderDailyHistory()
            }
        }

        btnToggleScan.setOnClickListener {
            if (ScanStats.isRunning.get()) {
                val stopIntent = Intent(this, AlbionVpnService::class.java).apply {
                    action = AlbionVpnService.ACTION_STOP
                }
                startService(stopIntent)
            } else {
                if (!AuthManager.isSubscriptionActive()) {
                    val msg = "⏳ Tài khoản đã hết hạn hoặc bị khóa. Vui lòng liên hệ Admin."
                    ScanStats.log(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                if (!Settings.canDrawOverlays(this)) {
                    ScanStats.log("Hãy bật quyền 'Hiển thị trên ứng dụng khác' rồi bấm lại BẮT ĐẦU QUÉT!")
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                    return@setOnClickListener
                }
                val prepareIntent = VpnService.prepare(this)
                if (prepareIntent != null) {
                    vpnPermissionLauncher.launch(prepareIntent)
                } else {
                    launchVpnService()
                }
            }
        }

        ScanStats.addListener(statsListener)
        renderStats()

        OtaUpdater.checkForUpdate(this) { info ->
            btnOtaUpdate.text = "⚡ Đã có bản v${info.latestVersion} — Bấm để cập nhật ngay"
            btnOtaUpdate.visibility = View.VISIBLE
            btnOtaUpdate.setOnClickListener {
                btnOtaUpdate.isEnabled = false
                btnOtaUpdate.text = "⏳ Đang tải bản v${info.latestVersion}..."
                OtaUpdater.downloadAndInstall(
                    activity = this,
                    downloadUrl = info.downloadUrl,
                    onProgress = { pct -> btnOtaUpdate.text = "⏳ Đang tải bản v${info.latestVersion}... ($pct%)" },
                    onError = { err ->
                        btnOtaUpdate.isEnabled = true
                        btnOtaUpdate.text = "⚠️ $err · Bấm thử lại"
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        ScanStats.removeListener(statsListener)
        super.onDestroy()
    }

    private fun setupAuthActions() {
        btnAuthLogin.setOnClickListener {
            val u = edtAuthUser.text?.toString()?.trim().orEmpty()
            val p = edtAuthPass.text?.toString().orEmpty()
            btnAuthLogin.isEnabled = false
            btnAuthLogin.text = "⏳ Đang xử lý..."
            AuthManager.login(this, u, p) { ok, msg ->
                btnAuthLogin.isEnabled = true
                btnAuthLogin.text = "ĐĂNG NHẬP"
                if (ok) {
                    AuthManager.saveRememberedCredentials(this, chkRememberMe.isChecked, u, p)
                    if (!chkRememberMe.isChecked) edtAuthPass.setText("")
                }
                if (msg.isNotBlank()) Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                renderAuthState()
                renderStats()
            }
        }

        btnAuthRegister.setOnClickListener {
            val u = edtAuthUser.text?.toString()?.trim().orEmpty()
            val p = edtAuthPass.text?.toString().orEmpty()
            btnAuthRegister.isEnabled = false
            btnAuthRegister.text = "⏳ Đang tạo..."
            AuthManager.register(this, u, p) { ok, msg ->
                btnAuthRegister.isEnabled = true
                btnAuthRegister.text = "ĐĂNG KÝ"
                if (ok) {
                    AuthManager.saveRememberedCredentials(this, chkRememberMe.isChecked, u, p)
                }
                if (msg.isNotBlank()) Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                renderAuthState()
                renderStats()
            }
        }

        btnForgotPass.setOnClickListener {
            showForgotPasswordDialog()
        }

        btnCheckRenew.setOnClickListener {
            btnCheckRenew.isEnabled = false
            AuthManager.verifySession(this) { _, msg ->
                btnCheckRenew.isEnabled = true
                if (msg.isNotBlank()) Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                renderAuthState()
                renderStats()
            }
        }

        btnAuthLogout.setOnClickListener {
            if (ScanStats.isRunning.get()) {
                stopService(Intent(this, AlbionVpnService::class.java).apply { action = AlbionVpnService.ACTION_STOP })
            }
            AuthManager.logout(this)
            renderAuthState()
            renderStats()
        }
    }

    private fun showForgotPasswordDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 24, 44, 12)
        }
        val uInput = EditText(this).apply {
            hint = "Tên tài khoản"
            setText(edtAuthUser.text?.toString()?.trim().orEmpty())
        }
        val pInput = EditText(this).apply {
            hint = "Mật khẩu mới (tối thiểu 4 ký tự)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        box.addView(uInput)
        box.addView(pInput)

        AlertDialog.Builder(this)
            .setTitle("🔑 Quên mật khẩu")
            .setMessage("Nhập tên tài khoản và mật khẩu mới để đặt lại (hoặc gửi yêu cầu về Admin nếu đổi máy).")
            .setView(box)
            .setPositiveButton("Xác nhận") { _, _ ->
                val u = uInput.text?.toString()?.trim().orEmpty()
                val np = pInput.text?.toString().orEmpty()
                AuthManager.forgotPassword(this, u, np) { _, msg ->
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun renderAuthState() {
        val st = AuthManager.currentState
        if (!st.loggedIn) {
            layoutLoginScreen.visibility = View.VISIBLE
            layoutMainScreen.visibility = View.GONE
            return
        }
        layoutLoginScreen.visibility = View.GONE
        layoutMainScreen.visibility = View.VISIBLE

        if (st.active) {
            val tag = if (st.isTrial) "Dùng thử 24h" else "Đã kích hoạt"
            txtAuthInfo.text = "👤 ${st.username} · $tag · Còn ${st.remainingText}"
            txtAuthInfo.setTextColor(Color.parseColor("#4ADE80"))
            layoutExpiredActions.visibility = View.GONE
        } else {
            txtAuthInfo.text = "👤 ${st.username} · ${if (st.banned) "🔒 Bị khóa" else "⏳ Hết hạn"}"
            txtAuthInfo.setTextColor(Color.parseColor("#F87171"))
            txtExpiredMsg.text = if (st.banned) {
                "Tài khoản đã bị khóa bởi Admin."
            } else {
                "Tài khoản đã hết hạn. Nhắn Admin gia hạn cho '${st.username}' trên Discord rồi bấm Kiểm tra."
            }
            layoutExpiredActions.visibility = View.VISIBLE
        }
    }

    private fun setupFlipSection() {
        val adapterBuy = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, buyCities)
        val adapterSell = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, sellCities)
        val adapterSort = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, sortOptions)
        spFlipBuyCity.adapter = adapterBuy
        spFlipSellCity.adapter = adapterSell
        spFlipSort.adapter = adapterSort
        spFlipBuyCity.setSelection(buyCities.indexOf("Thetford").coerceAtLeast(0))
        spFlipSellCity.setSelection(sellCities.indexOf("Fort Sterling").coerceAtLeast(0))

        btnScanFlip.setOnClickListener {
            val bCity = spFlipBuyCity.selectedItem?.toString() ?: "Thetford"
            val sCity = spFlipSellCity.selectedItem?.toString() ?: "Fort Sterling"
            if (bCity == sCity) {
                Toast.makeText(this, "Vui lòng chọn 2 thành phố khác nhau!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val sortKey = if (spFlipSort.selectedItemPosition == 1) "newest" else "profit_desc"
            btnScanFlip.isEnabled = false
            txtFlipStatus.text = "⏳ Đang tải giá mới nhất từ $bCity → $sCity..."
            flipResultsContainer.removeAllViews()

            flipExecutor.execute {
                try {
                    val url = "https://joy-6apy.onrender.com/api/albion-flip?buyCity=${URLEncoder.encode(bCity, "UTF-8")}&sellCity=${URLEncoder.encode(sCity, "UTF-8")}&sort=$sortKey"
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 12000
                        readTimeout = 15000
                        setRequestProperty("x-api-key", "0634278")
                    }
                    val code = conn.responseCode
                    val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    conn.disconnect()
                    val json = JSONObject(body)
                    val arr = json.optJSONArray("items")
                    runOnUiThread {
                        btnScanFlip.isEnabled = true
                        if (code !in 200..299 || arr == null) {
                            txtFlipStatus.text = "⚠️ Lỗi tải Flip (HTTP $code)."
                            return@runOnUiThread
                        }
                        txtFlipStatus.text = "✅ Tìm thấy ${arr.length()} món: Mua $bCity → Bán $sCity"
                        flipResultsContainer.removeAllViews()
                        val maxShow = minOf(arr.length(), 30)
                        for (i in 0 until maxShow) {
                            val it = arr.optJSONObject(i) ?: continue
                            flipResultsContainer.addView(buildFlipRow(it))
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        btnScanFlip.isEnabled = true
                        txtFlipStatus.text = "⚠️ Lỗi mạng: ${e.message ?: "timeout"}"
                    }
                }
            }
        }
    }

    private fun formatAgeShort(ms: Long): String {
        if (ms <= 0L) return "chưa rõ"
        val diffMin = ((System.currentTimeMillis() - ms).coerceAtLeast(0L)) / 60_000L
        return when {
            diffMin < 60L -> "${diffMin}p trước"
            diffMin < 48L * 60L -> "${diffMin / 60L}h trước"
            else -> "${diffMin / (24L * 60L)}d trước"
        }
    }

    private fun buildFlipRow(obj: JSONObject): View {
        val itemId = obj.optString("itemId", "")
        val label = obj.optString("label", itemId)
        val bCity = obj.optString("buyCity", "")
        val sCity = obj.optString("sellCity", "")
        val bSell = obj.optLong("buySellPrice", 0L)
        val bBuy = obj.optLong("buyBuyPrice", 0L)
        val sBuy = obj.optLong("sellBuyPrice", 0L)
        val sSell = obj.optLong("sellSellPrice", 0L)
        val profit = obj.optLong("profit", 0L)
        val roi = obj.optDouble("roi", 0.0)
        val bSrc = if (obj.optString("buySource") == "tnc_live") "JS Scan" else "AODP"
        val sSrc = if (obj.optString("sellSource") == "tnc_live") "JS Scan" else "AODP"
        val bAge = formatAgeShort(obj.optLong("buyDateMs", 0L))
        val sAge = formatAgeShort(obj.optLong("sellDateMs", 0L))

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(16, 12, 16, 12)
            setBackgroundResource(R.drawable.bg_stat_tile)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 8 }
        }
        val iv = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(68, 68).apply { marginEnd = 12 }
        }
        val bmp = ItemIconLoader.getOrLoad(this, itemId) {
            runOnUiThread { ItemIconLoader.getCached(itemId)?.let { iv.setImageBitmap(it) } }
        }
        if (bmp != null) iv.setImageBitmap(bmp)

        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleTv = TextView(this).apply {
            text = label
            setTextColor(Color.parseColor("#F3D77D"))
            typeface = Typeface.DEFAULT_BOLD
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val buyLine = "🛒 $bCity: Bán ${fmt(bSell)}${if (bBuy > 0L) " | Mua ${fmt(bBuy)}" else ""} ($bSrc · $bAge)"
        val sellLine = "💰 $sCity: Mua ${if (sBuy > 0L) fmt(sBuy) else "--"}${if (sSell > 0L) " | Bán ${fmt(sSell)}" else ""} ($sSrc · $sAge)"
        val profitSign = if (profit >= 0L) "+" else ""
        val profitColor = if (profit >= 0L) "#4ADE80" else "#F87171"
        val detailTv = TextView(this).apply {
            text = "$buyLine\n$sellLine"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 11.2f
        }
        val profitTv = TextView(this).apply {
            text = "Lãi ròng (mua bán → bán mua): $profitSign${fmt(profit)} Silver ($profitSign${String.format(Locale.US, "%.1f", roi)}%)"
            setTextColor(Color.parseColor(profitColor))
            typeface = Typeface.DEFAULT_BOLD
            textSize = 11.5f
        }
        info.addView(titleTv)
        info.addView(detailTv)
        info.addView(profitTv)
        card.addView(iv)
        card.addView(info)
        return card
    }

    private fun launchVpnService() {
        val intent = Intent(this, AlbionVpnService::class.java).apply {
            action = AlbionVpnService.ACTION_START
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(this, intent)
        } else {
            startService(intent)
        }
    }

    private fun fmt(v: Long): String = numFmt.format(v)

    private fun renderStats() {
        val active = ScanStats.isRunning.get()
        txtStatus.text = if (active) "🟢 ONLINE" else "🔴 OFFLINE"
        if (active) {
            btnToggleScan.text = "⏹️ DỪNG QUÉT"
            btnToggleScan.setBackgroundResource(R.drawable.bg_btn_danger)
            btnToggleScan.setTextColor(Color.WHITE)
        } else if (AuthManager.isSubscriptionActive()) {
            btnToggleScan.text = "▶️ BẮT ĐẦU QUÉT"
            btnToggleScan.setBackgroundResource(R.drawable.bg_btn_gold)
            btnToggleScan.setTextColor(Color.parseColor("#090D16"))
        } else {
            btnToggleScan.text = "⏳ HẾT HẠN — CẦN GIA HẠN"
            btnToggleScan.setBackgroundResource(R.drawable.bg_status_pill)
            btnToggleScan.setTextColor(Color.parseColor("#F87171"))
        }

        txtCityTile.text = ScanStats.currentCity
        txtMarketTile.text = "${fmt(ScanStats.pricesUploaded.get())} món"
        txtGatherTile.text = "${fmt(SessionTracker.getGatherProfitPerHour())} /h"
        txtFameTile.text = "${fmt(SessionTracker.getFamePerHour())} /h"

        txtStats.text = buildString {
            appendLine("📡 Gói tin đã đọc: ${fmt(ScanStats.packetsScanned.get())} · 💎 Giá bắt: ${fmt(ScanStats.pricesCaptured.get())}")
            appendLine("⛏️ Đã thu hoạch: ${fmt(SessionTracker.gatherCount.get())} · Fame Gather: ${fmt(SessionTracker.gatherFame.get())}")
            appendLine("💵 Profit Gather: ${fmt(SessionTracker.getGatherProfit())} Silver (${fmt(SessionTracker.getGatherProfitPerHour())}/giờ)")
            appendLine("🔴 Fame Đỏ: ${fmt(SessionTracker.redFame.get())} · 🟡 Fame Vàng: ${fmt(SessionTracker.yellowFame.get())}")
            appendLine("💰 Silver nhặt: ${fmt(SessionTracker.silverGained.get())} (${fmt(SessionTracker.getSilverPerHour())}/giờ)")
            append("🎒 Loot: ${SessionTracker.lootLog.size} lượt · ⚔️ DPS Party: ${SessionTracker.getPartyCombatMembers(8).size} người")
        }
        txtLog.text = ScanStats.lastLog
        renderDailyHistory()
    }

    private fun renderDailyHistory() {
        val days = DailyStatsRepository.getAllDaysDescending()
        val totals = DailyStatsRepository.get30DayTotals()
        val totalDays = days.size

        if (totalDays == 0) {
            txtHistoryTitle.text = "📅 LỊCH SỬ NGÀY (0/30 NGÀY)"
            txtDailyHistory.text = "Chưa có dữ liệu lưu theo ngày. Bấm BẮT ĐẦU QUÉT để tự động ghi nhận."
            historyItemsContainer.visibility = View.GONE
            return
        }

        selectedHistoryIndex = selectedHistoryIndex.coerceIn(0, totalDays)
        val rec = if (selectedHistoryIndex == totalDays) {
            txtHistoryTitle.text = "📅 TỔNG $totalDays NGÀY GẦN NHẤT (TỐI ĐA 30)"
            totals
        } else {
            val d = days[selectedHistoryIndex]
            val tag = if (selectedHistoryIndex == 0) " · Hôm nay" else ""
            txtHistoryTitle.text = "📅 NGÀY ${d.date}$tag ($totalDays/30)"
            d
        }

        txtDailyHistory.text = buildString {
            appendLine("⛏️ Đã thu hoạch: ${fmt(rec.gatherCount)} · Fame Gather: ${fmt(rec.gatherFame)}")
            appendLine("💵 Profit Gather: ${fmt(rec.gatherProfit)} Silver")
            appendLine("🔴 Fame Đỏ: ${fmt(rec.redFame)} · 🟡 Fame Vàng: ${fmt(rec.yellowFame)}")
            append("💰 Silver nhặt: ${fmt(rec.silverGained)} · 🎒 Loot: ${fmt(rec.lootCount)} món")
        }

        if (rec.gatherItems.isEmpty() && rec.lootItems.isEmpty()) {
            historyItemsContainer.visibility = View.GONE
            return
        }

        val sig = buildString {
            append(rec.date).append(":")
            for ((u, p) in rec.gatherItems) append("G$u=${p.second}#${ItemIconLoader.getCached(u) != null};")
            for ((u, p) in rec.lootItems) append("L$u=${p.second}#${ItemIconLoader.getCached(u) != null};")
        }
        historyItemsContainer.visibility = View.VISIBLE
        if (sig == lastHistoryItemsSig) return
        lastHistoryItemsSig = sig

        historyItemsContainer.removeAllViews()
        if (rec.gatherItems.isNotEmpty()) {
            historyItemsContainer.addView(createHistoryHeader("⛏️ Vật phẩm Gather (${rec.gatherItems.size}):"))
            for ((uid, pair) in rec.gatherItems.entries.sortedByDescending { it.value.second }.take(20)) {
                historyItemsContainer.addView(createHistoryItemRow(uid, pair.first, pair.second))
            }
        }
        if (rec.lootItems.isNotEmpty()) {
            historyItemsContainer.addView(createHistoryHeader("🎒 Vật phẩm Loot (${rec.lootItems.size}):"))
            for ((uid, pair) in rec.lootItems.entries.sortedByDescending { it.value.second }.take(20)) {
                historyItemsContainer.addView(createHistoryItemRow(uid, pair.first, pair.second))
            }
        }
    }

    private fun createHistoryHeader(title: String): TextView = TextView(this).apply {
        text = title
        setTextColor(Color.parseColor("#F3D77D"))
        typeface = Typeface.DEFAULT_BOLD
        textSize = 12f
        setPadding(0, 8, 0, 4)
    }

    private fun createHistoryItemRow(uniqueName: String, displayName: String, qty: Long): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(10, 6, 10, 6)
            setBackgroundResource(R.drawable.bg_stat_tile)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 4 }
        }
        val iv = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(52, 52).apply { marginEnd = 10 }
        }
        val bmp = ItemIconLoader.getOrLoad(this, uniqueName) {
            runOnUiThread {
                lastHistoryItemsSig = ""
                renderDailyHistory()
            }
        }
        if (bmp != null) iv.setImageBitmap(bmp)

        val nameTv = TextView(this).apply {
            text = displayName
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 12f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val qtyTv = TextView(this).apply {
            text = "×${fmt(qty)}"
            setTextColor(Color.parseColor("#4ADE80"))
            typeface = Typeface.DEFAULT_BOLD
            textSize = 12f
        }
        row.addView(iv)
        row.addView(nameTv)
        row.addView(qtyTv)
        return row
    }
}
