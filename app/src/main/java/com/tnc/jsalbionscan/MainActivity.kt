package com.tnc.jsalbionscan

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.tnc.jsalbionscan.data.DailyStatsRepository
import com.tnc.jsalbionscan.data.ItemRepository
import com.tnc.jsalbionscan.data.MapRepository
import com.tnc.jsalbionscan.net.AuthManager
import com.tnc.jsalbionscan.net.OtaUpdater
import com.tnc.jsalbionscan.vpn.AlbionVpnService
import java.text.NumberFormat
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var btnToggleScan: TextView
    private lateinit var btnOtaUpdate: TextView
    private lateinit var txtStatus: TextView
    private lateinit var txtCityTile: TextView
    private lateinit var txtMarketTile: TextView
    private lateinit var txtGatherTile: TextView
    private lateinit var txtFameTile: TextView
    private lateinit var txtStats: TextView
    private lateinit var txtHistoryTitle: TextView
    private lateinit var txtDailyHistory: TextView
    private lateinit var btnPrevDay: TextView
    private lateinit var btnNextDay: TextView
    private lateinit var txtLog: TextView
    private lateinit var txtAuthHeader: TextView
    private lateinit var txtAuthInfo: TextView
    private lateinit var btnAuthRefreshOrLogout: TextView
    private lateinit var layoutAuthForm: LinearLayout
    private lateinit var layoutExpiredActions: LinearLayout
    private lateinit var edtAuthUser: EditText
    private lateinit var edtAuthPass: EditText
    private lateinit var btnAuthLogin: TextView
    private lateinit var btnAuthRegister: TextView
    private lateinit var btnCheckRenew: TextView
    private lateinit var btnAuthLogoutSmall: TextView
    private val numFmt = NumberFormat.getNumberInstance(Locale.US)
    private var selectedHistoryIndex = 0 // 0 = Hôm nay, 1..N = các ngày trước, cuối = Tổng 30 ngày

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

        btnToggleScan = findViewById(R.id.btnToggleScan)
        btnOtaUpdate = findViewById(R.id.btnOtaUpdate)
        txtStatus = findViewById(R.id.txtStatus)
        txtCityTile = findViewById(R.id.txtCityTile)
        txtMarketTile = findViewById(R.id.txtMarketTile)
        txtGatherTile = findViewById(R.id.txtGatherTile)
        txtFameTile = findViewById(R.id.txtFameTile)
        txtStats = findViewById(R.id.txtStats)
        txtHistoryTitle = findViewById(R.id.txtHistoryTitle)
        txtDailyHistory = findViewById(R.id.txtDailyHistory)
        btnPrevDay = findViewById(R.id.btnPrevDay)
        btnNextDay = findViewById(R.id.btnNextDay)
        txtLog = findViewById(R.id.txtLog)
        txtAuthHeader = findViewById(R.id.txtAuthHeader)
        txtAuthInfo = findViewById(R.id.txtAuthInfo)
        btnAuthRefreshOrLogout = findViewById(R.id.btnAuthRefreshOrLogout)
        layoutAuthForm = findViewById(R.id.layoutAuthForm)
        layoutExpiredActions = findViewById(R.id.layoutExpiredActions)
        edtAuthUser = findViewById(R.id.edtAuthUser)
        edtAuthPass = findViewById(R.id.edtAuthPass)
        btnAuthLogin = findViewById(R.id.btnAuthLogin)
        btnAuthRegister = findViewById(R.id.btnAuthRegister)
        btnCheckRenew = findViewById(R.id.btnCheckRenew)
        btnAuthLogoutSmall = findViewById(R.id.btnAuthLogoutSmall)

        AuthManager.init(this)
        setupAuthActions()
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
                renderDailyHistory()
            }
        }
        btnNextDay.setOnClickListener {
            if (selectedHistoryIndex > 0) {
                selectedHistoryIndex--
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
                    val msg = if (!AuthManager.currentState.loggedIn) {
                        "🔐 Vui lòng Đăng nhập hoặc Đăng ký (tặng 24h dùng thử) trước khi quét!"
                    } else {
                        "⏳ Tài khoản đã hết hạn. Vui lòng liên hệ Admin gia hạn để tiếp tục."
                    }
                    ScanStats.log(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }

                if (!Settings.canDrawOverlays(this)) {
                    ScanStats.log("Hãy bật quyền 'Hiển thị trên ứng dụng khác' rồi bấm lại BẮT ĐẦU QUÉT!")
                    val overlayIntent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(overlayIntent)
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

        // Tự động kiểm tra bản cập nhật mới từ xa
        OtaUpdater.checkForUpdate(this) { info ->
            btnOtaUpdate.text = "⚡ Đã có bản v${info.latestVersion} — Bấm để cập nhật ngay"
            btnOtaUpdate.visibility = View.VISIBLE
            btnOtaUpdate.setOnClickListener {
                btnOtaUpdate.isEnabled = false
                btnOtaUpdate.text = "⏳ Đang tải bản v${info.latestVersion}..."
                OtaUpdater.downloadAndInstall(
                    activity = this,
                    downloadUrl = info.downloadUrl,
                    onProgress = { pct ->
                        btnOtaUpdate.text = "⏳ Đang tải bản v${info.latestVersion}... ($pct%)"
                    },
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
                if (msg.isNotBlank()) {
                    ScanStats.log(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
                if (ok) edtAuthPass.setText("")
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
                btnAuthRegister.text = "ĐĂNG KÝ (24H)"
                if (msg.isNotBlank()) {
                    ScanStats.log(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
                if (ok) edtAuthPass.setText("")
                renderAuthState()
                renderStats()
            }
        }

        val refreshAction: () -> Unit = {
            btnCheckRenew.isEnabled = false
            AuthManager.verifySession(this) { _, msg ->
                btnCheckRenew.isEnabled = true
                if (msg.isNotBlank()) {
                    ScanStats.log(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
                renderAuthState()
                renderStats()
            }
        }
        btnCheckRenew.setOnClickListener { refreshAction() }

        btnAuthRefreshOrLogout.setOnClickListener {
            if (AuthManager.isSubscriptionActive()) {
                AuthManager.logout(this)
                if (ScanStats.isRunning.get()) {
                    stopService(Intent(this, AlbionVpnService::class.java).apply { action = AlbionVpnService.ACTION_STOP })
                }
                renderAuthState()
                renderStats()
            } else {
                refreshAction()
            }
        }

        btnAuthLogoutSmall.setOnClickListener {
            AuthManager.logout(this)
            renderAuthState()
            renderStats()
        }
    }

    private fun renderAuthState() {
        val st = AuthManager.currentState
        if (!st.loggedIn) {
            txtAuthHeader.text = "🔐 ĐĂNG NHẬP / ĐĂNG KÝ"
            txtAuthInfo.text = "Tài khoản mới được tặng 24 giờ dùng thử miễn phí (1 lần/thiết bị)."
            txtAuthInfo.setTextColor(Color.parseColor("#CBD5E1"))
            layoutAuthForm.visibility = View.VISIBLE
            layoutExpiredActions.visibility = View.GONE
            btnAuthRefreshOrLogout.visibility = View.GONE
        } else if (st.active) {
            val tag = if (st.isTrial) " (Dùng thử 24h)" else " (VIP)"
            txtAuthHeader.text = "✅ TÀI KHOẢN: ${st.username}$tag"
            txtAuthInfo.text = "⏳ Thời hạn còn lại: ${st.remainingText}"
            txtAuthInfo.setTextColor(Color.parseColor("#4ADE80"))
            layoutAuthForm.visibility = View.GONE
            layoutExpiredActions.visibility = View.GONE
            btnAuthRefreshOrLogout.visibility = View.VISIBLE
            btnAuthRefreshOrLogout.text = "Đăng xuất"
        } else {
            txtAuthHeader.text = if (st.banned) "🔒 TÀI KHOẢN BỊ KHÓA (${st.username})" else "⏳ HẾT HẠN (${st.username})"
            txtAuthInfo.text = if (st.banned) {
                "Tài khoản đã bị khóa bởi Admin."
            } else {
                "Tài khoản đã hết hạn. Hãy nhắn Admin gia hạn cho '${st.username}' trên Discord rồi bấm Kiểm tra."
            }
            txtAuthInfo.setTextColor(Color.parseColor("#F87171"))
            layoutAuthForm.visibility = View.GONE
            layoutExpiredActions.visibility = View.VISIBLE
            btnAuthRefreshOrLogout.visibility = View.GONE
        }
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
            btnToggleScan.text = if (!AuthManager.currentState.loggedIn) "🔐 ĐĂNG NHẬP ĐỂ QUÉT" else "⏳ HẾT HẠN — CẦN GIA HẠN"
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
    }
}
