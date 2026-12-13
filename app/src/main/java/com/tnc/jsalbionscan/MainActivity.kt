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
import com.tnc.jsalbionscan.ui.AppStrings
import com.tnc.jsalbionscan.ui.OverlayPrefs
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

    // New Language / Nav / Settings / Guide views
    private lateinit var btnLoginLangEn: TextView
    private lateinit var btnLoginLangVi: TextView
    private lateinit var btnLoginLangZh: TextView
    private lateinit var btnNavHome: TextView
    private lateinit var btnNavSettings: TextView
    private lateinit var btnNavGuide: TextView
    private lateinit var layoutHomePanel: LinearLayout
    private lateinit var layoutSettingsPanel: LinearLayout
    private lateinit var layoutGuidePanel: LinearLayout
    private lateinit var txtSettingsAccount: TextView
    private lateinit var edtSetVipKey: EditText
    private lateinit var btnSetRedeemKey: TextView
    private lateinit var btnSetBuyMoMo: TextView
    private lateinit var edtSetNewPass: EditText
    private lateinit var btnSetChangePass: TextView
    private lateinit var chkSetDiscordInspect: CheckBox
    private lateinit var edtSetRoomId: EditText
    private lateinit var edtSetRoomSecret: EditText
    private lateinit var edtSetMinIp: EditText
    private lateinit var edtSetMinSilver: EditText
    private lateinit var edtSetNapList: EditText
    private lateinit var edtSetCustomPos: EditText
    private lateinit var lblSetMinIp: TextView
    private lateinit var lblSetMinSilver: TextView
    private lateinit var btnSetLangEn: TextView
    private lateinit var btnSetLangVi: TextView
    private lateinit var btnSetLangZh: TextView
    private lateinit var btnSetSaveApp: TextView
    private lateinit var txtGuideBody: TextView
    private lateinit var btnOpenSbiForum: TextView

    // Home live sub-tabs & actions + In-app payment container
    private lateinit var btnSubDps: TextView
    private lateinit var btnSubGather: TextView
    private lateinit var btnSubInspect: TextView
    private lateinit var btnSubMap: TextView
    private lateinit var btnHomeCopyDps: TextView
    private lateinit var btnHomeCopyInspect: TextView
    private lateinit var btnHomeToggleDiscord: TextView
    private lateinit var btnHomeResetSession: TextView
    private lateinit var txtLiveTabBody: TextView
    private lateinit var layoutPlansContainer: LinearLayout
    private var activeLiveTab = 0
    private val payExecutor = Executors.newSingleThreadExecutor()

    private val numFmt = NumberFormat.getNumberInstance(Locale.US)
    private var selectedHistoryIndex = 0
    private var lastHistoryItemsSig = ""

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

        btnLoginLangEn = findViewById(R.id.btnLoginLangEn)
        btnLoginLangVi = findViewById(R.id.btnLoginLangVi)
        btnLoginLangZh = findViewById(R.id.btnLoginLangZh)
        btnNavHome = findViewById(R.id.btnNavHome)
        btnNavSettings = findViewById(R.id.btnNavSettings)
        btnNavGuide = findViewById(R.id.btnNavGuide)
        layoutHomePanel = findViewById(R.id.layoutHomePanel)
        layoutSettingsPanel = findViewById(R.id.layoutSettingsPanel)
        layoutGuidePanel = findViewById(R.id.layoutGuidePanel)
        txtSettingsAccount = findViewById(R.id.txtSettingsAccount)
        edtSetVipKey = findViewById(R.id.edtSetVipKey)
        btnSetRedeemKey = findViewById(R.id.btnSetRedeemKey)
        btnSetBuyMoMo = findViewById(R.id.btnSetBuyMoMo)
        edtSetNewPass = findViewById(R.id.edtSetNewPass)
        btnSetChangePass = findViewById(R.id.btnSetChangePass)
        chkSetDiscordInspect = findViewById(R.id.chkSetDiscordInspect)
        edtSetRoomId = findViewById(R.id.edtSetRoomId)
        edtSetRoomSecret = findViewById(R.id.edtSetRoomSecret)
        edtSetMinIp = findViewById(R.id.edtSetMinIp)
        edtSetMinSilver = findViewById(R.id.edtSetMinSilver)
        edtSetNapList = findViewById(R.id.edtSetNapList)
        edtSetCustomPos = findViewById(R.id.edtSetCustomPos)
        lblSetMinIp = findViewById(R.id.lblSetMinIp)
        lblSetMinSilver = findViewById(R.id.lblSetMinSilver)
        btnSetLangEn = findViewById(R.id.btnSetLangEn)
        btnSetLangVi = findViewById(R.id.btnSetLangVi)
        btnSetLangZh = findViewById(R.id.btnSetLangZh)
        btnSetSaveApp = findViewById(R.id.btnSetSaveApp)
        txtGuideBody = findViewById(R.id.txtGuideBody)
        btnOpenSbiForum = findViewById(R.id.btnOpenSbiForum)

        btnSubDps = findViewById(R.id.btnSubDps)
        btnSubGather = findViewById(R.id.btnSubGather)
        btnSubInspect = findViewById(R.id.btnSubInspect)
        btnSubMap = findViewById(R.id.btnSubMap)
        btnHomeCopyDps = findViewById(R.id.btnHomeCopyDps)
        btnHomeCopyInspect = findViewById(R.id.btnHomeCopyInspect)
        btnHomeToggleDiscord = findViewById(R.id.btnHomeToggleDiscord)
        btnHomeResetSession = findViewById(R.id.btnHomeResetSession)
        txtLiveTabBody = findViewById(R.id.txtLiveTabBody)
        layoutPlansContainer = findViewById(R.id.layoutPlansContainer)

        setupNewPanelsAndLanguage()

        AuthManager.init(this)
        val (rem, savedUser, savedPass) = AuthManager.getRememberedCredentials(this)
        chkRememberMe.isChecked = rem
        if (rem) {
            edtAuthUser.setText(savedUser)
            edtAuthPass.setText(savedPass)
        }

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
                    val msg = "⏳ Account expired or locked. Please renew VIP."
                    ScanStats.log(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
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

    private fun setupNewPanelsAndLanguage() {
        fun switchMainTab(tab: Int) {
            layoutHomePanel.visibility = if (tab == 0) View.VISIBLE else View.GONE
            layoutSettingsPanel.visibility = if (tab == 1) View.VISIBLE else View.GONE
            layoutGuidePanel.visibility = if (tab == 2) View.VISIBLE else View.GONE
            btnNavHome.setBackgroundResource(if (tab == 0) R.drawable.bg_btn_gold else R.drawable.bg_stat_tile)
            btnNavHome.setTextColor(Color.parseColor(if (tab == 0) "#090D16" else "#F8FAFC"))
            btnNavSettings.setBackgroundResource(if (tab == 1) R.drawable.bg_btn_gold else R.drawable.bg_stat_tile)
            btnNavSettings.setTextColor(Color.parseColor(if (tab == 1) "#090D16" else "#F8FAFC"))
            btnNavGuide.setBackgroundResource(if (tab == 2) R.drawable.bg_btn_gold else R.drawable.bg_stat_tile)
            btnNavGuide.setTextColor(Color.parseColor(if (tab == 2) "#090D16" else "#F8FAFC"))
            if (tab == 1) refreshSettingsCard()
        }

        btnNavHome.setOnClickListener { switchMainTab(0) }
        btnNavSettings.setOnClickListener { switchMainTab(1) }
        btnNavGuide.setOnClickListener { switchMainTab(2) }

        val langClick: (String) -> Unit = { code ->
            OverlayPrefs.setLanguage(this, code)
            applyLanguageUi()
        }
        btnLoginLangEn.setOnClickListener { langClick("en") }
        btnLoginLangVi.setOnClickListener { langClick("vi") }
        btnLoginLangZh.setOnClickListener { langClick("zh") }
        btnSetLangEn.setOnClickListener { langClick("en") }
        btnSetLangVi.setOnClickListener { langClick("vi") }
        btnSetLangZh.setOnClickListener { langClick("zh") }

        btnSetRedeemKey.setOnClickListener {
            val key = edtSetVipKey.text?.toString()?.trim().orEmpty()
            if (key.isEmpty()) return@setOnClickListener
            AuthManager.redeemKey(this, key) { ok, msg ->
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                if (ok) {
                    edtSetVipKey.setText("")
                    renderAuthState()
                    refreshSettingsCard()
                }
            }
        }

        btnSetBuyMoMo.setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://js-albion-online-scan-8vfd.onrender.com/")))
        }

        btnSetChangePass.setOnClickListener {
            val np = edtSetNewPass.text?.toString().orEmpty()
            val user = AuthManager.currentState.username
            if (np.length < 6 || user.isEmpty()) {
                Toast.makeText(this, AppStrings.t(this, "new_pass_hint"), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            AuthManager.forgotPassword(this, user, np) { ok, msg ->
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                if (ok) edtSetNewPass.setText("")
            }
        }

        btnSetSaveApp.setOnClickListener {
            val rId = edtSetRoomId.text?.toString()?.trim()?.uppercase().orEmpty()
            val rSec = edtSetRoomSecret.text?.toString()?.trim().orEmpty()
            val minIp = edtSetMinIp.text?.toString()?.trim()?.toIntOrNull() ?: 0
            val minSilver = edtSetMinSilver.text?.toString()?.trim()?.toLongOrNull() ?: 0L
            val napRaw = edtSetNapList.text?.toString()?.trim().orEmpty()
            val customPos = edtSetCustomPos.text?.toString()?.trim().orEmpty()
            val sendDisc = chkSetDiscordInspect.isChecked
            OverlayPrefs.setRoomCredentials(this, rId, rSec)
            OverlayPrefs.setMinIpFilter(this, minIp)
            OverlayPrefs.setMinSilverFilter(this, minSilver)
            OverlayPrefs.setNapList(this, napRaw)
            OverlayPrefs.setCustomScoutPos(this, customPos)
            OverlayPrefs.setDiscordInspectEnabled(this, sendDisc)
            SessionTracker.squadRoomId = rId
            SessionTracker.squadRoomSecret = rSec
            SessionTracker.minIpFilter = minIp
            SessionTracker.minSilverFilter = minSilver
            SessionTracker.updateNapList(napRaw)
            SessionTracker.customScoutPos = customPos
            SessionTracker.checkBotEnabled = sendDisc
            SessionTracker.syncNapToRoomAsync(napRaw)
            Toast.makeText(this, AppStrings.t(this, "saved"), Toast.LENGTH_SHORT).show()
        }

        btnOpenSbiForum.setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppStrings.SBI_FORUM_URL)))
        }

        val subBtns = listOf(btnSubDps, btnSubGather, btnSubInspect, btnSubMap)
        subBtns.forEachIndexed { idx, b ->
            b.setOnClickListener {
                activeLiveTab = idx
                subBtns.forEachIndexed { j, tv ->
                    tv.setBackgroundResource(if (j == idx) R.drawable.bg_btn_gold else R.drawable.bg_stat_tile)
                    tv.setTextColor(Color.parseColor(if (j == idx) "#090D16" else "#F8FAFC"))
                }
                renderStats()
            }
        }

        btnHomeCopyDps.setOnClickListener { copyDpsToClipboard() }
        btnHomeCopyInspect.setOnClickListener { copyInspectToClipboard() }
        btnHomeResetSession.setOnClickListener {
            if (activeLiveTab == 3) {
                MapRepository.clearAvaLinks()
            } else {
                SessionTracker.resetSession()
            }
            renderStats()
        }
        btnHomeToggleDiscord.setOnClickListener {
            val next = !OverlayPrefs.isDiscordInspectEnabled(this)
            OverlayPrefs.setDiscordInspectEnabled(this, next)
            SessionTracker.checkBotEnabled = next
            chkSetDiscordInspect.isChecked = next
            renderStats()
        }

        applyLanguageUi()
    }

    private fun copyDpsToClipboard() {
        val party = SessionTracker.getPartyCombatMembers(20)
        val others = SessionTracker.getOtherCombatMembers(20)
        val list = if (party.isNotEmpty()) party else others
        if (list.isEmpty()) {
            Toast.makeText(this, "No DPS data to copy", Toast.LENGTH_SHORT).show()
            return
        }
        val totalDmg = list.sumOf { it.damage }.coerceAtLeast(1L)
        val sb = StringBuilder()
        sb.appendLine(if (party.isNotEmpty()) "⚔️ PARTY DPS:" else "⚔️ DPS METER:")
        list.forEachIndexed { idx, m ->
            val pct = (m.damage * 100L) / totalDmg
            val heal = if (m.healing > 0L) " | 💚 ${fmt(m.healing)} (${fmt(m.getHps())}/s)" else ""
            sb.appendLine("${idx + 1}. ${m.name}: ${fmt(m.damage)} (${fmt(m.getDps())}/s · $pct%)$heal")
        }
        val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("JS TOOL DPS", sb.toString().trimEnd()))
        Toast.makeText(this, "Copied DPS!", Toast.LENGTH_SHORT).show()
    }

    private fun copyInspectToClipboard() {
        val list = SessionTracker.checkLog.take(8)
        if (list.isEmpty()) {
            Toast.makeText(this, "No Inspect data to copy", Toast.LENGTH_SHORT).show()
            return
        }
        val sb = StringBuilder()
        val curMap = com.tnc.jsalbionscan.data.MapRepository.currentZoneName.ifBlank { "Unknown" }
        for (c in list) {
            val allyGuild = listOfNotNull(
                c.allianceName.takeIf { it.isNotBlank() }?.let { "[$it]" },
                c.guildName.takeIf { it.isNotBlank() }
            ).joinToString(" ").ifBlank { "No Guild" }
            val cleanName = c.playerName.removePrefix("📡 ").replace(Regex("\\s*\\([^)]*\\)$"), "").trim()
            val est = c.getEstimatedGearValue()
            val estStr = if (est > 0L) fmt(est) else "0"
            val gearStr = if (c.equipmentUniqueNames.isNotEmpty()) c.equipmentUniqueNames.take(8).joinToString(", ") else "N/A"
            sb.appendLine("GUILD: $allyGuild | NAME: $cleanName | Map: $curMap | IP: ${c.itemPower} | EST: $estStr | GEAR: $gearStr")
        }
        val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("JS TOOL Inspect", sb.toString().trimEnd()))
        Toast.makeText(this, "Copied Inspect!", Toast.LENGTH_SHORT).show()
    }

    private fun loadPlansInApp() {
        payExecutor.execute {
            try {
                val conn = (URL("https://js-albion-online-scan-8vfd.onrender.com/api/payments/plans").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 6000
                }
                val respText = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val json = JSONObject(respText)
                val arr = json.optJSONArray("plans") ?: return@execute
                runOnUiThread {
                    layoutPlansContainer.removeAllViews()
                    for (i in 0 until arr.length()) {
                        val p = arr.optJSONObject(i) ?: continue
                        val id = p.optString("id")
                        val name = p.optString("name")
                        val amount = p.optLong("amount", 0L)
                        val type = p.optString("type", "user")

                        val row = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(16, 12, 16, 12)
                            setBackgroundResource(R.drawable.bg_stat_tile)
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = 8 }
                        }
                        val infoTv = TextView(this).apply {
                            setText("💎 $name\n${fmt(amount)} VND")
                            setTextColor(Color.parseColor("#F8FAFC"))
                            textSize = 12.5f
                            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        }
                        val buyBtn = TextView(this).apply {
                            setText("MoMo")
                            gravity = Gravity.CENTER
                            setTextColor(Color.WHITE)
                            typeface = Typeface.DEFAULT_BOLD
                            textSize = 12f
                            setBackgroundColor(Color.parseColor("#A50064"))
                            setPadding(24, 14, 24, 14)
                            setOnClickListener {
                                if (type == "guild") {
                                    val gidInput = EditText(this@MainActivity).apply { hint = "Discord Server ID (/getidguild)" }
                                    AlertDialog.Builder(this@MainActivity)
                                        .setTitle(name)
                                        .setView(gidInput)
                                        .setPositiveButton("MoMo") { _, _ ->
                                            val gid = gidInput.text?.toString()?.trim().orEmpty()
                                            if (gid.isNotEmpty()) startInAppMoMoCheckout(id, gid)
                                        }
                                        .setNegativeButton("Cancel", null)
                                        .show()
                                } else {
                                    startInAppMoMoCheckout(id, "")
                                }
                            }
                        }
                        row.addView(infoTv)
                        row.addView(buyBtn)
                        layoutPlansContainer.addView(row)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun startInAppMoMoCheckout(planId: String, discordGuildId: String) {
        val user = AuthManager.currentState.username
        payExecutor.execute {
            try {
                val payload = JSONObject().apply {
                    put("planId", planId)
                    put("username", user)
                    put("discordGuildId", discordGuildId)
                }
                val conn = (URL("https://js-albion-online-scan-8vfd.onrender.com/api/payments/create-order").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val respText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                conn.disconnect()
                val json = JSONObject(respText)
                if (code !in 200..299 || !json.optBoolean("ok", false)) {
                    val err = json.optString("error", "Order failed (HTTP $code)")
                    runOnUiThread { Toast.makeText(this, err, Toast.LENGTH_LONG).show() }
                    return@execute
                }
                val order = json.getJSONObject("order")
                val orderCode = order.optString("orderCode")
                val amount = order.optLong("amount", 0L)
                val momoPhone = order.optString("momoPhone")
                val momoName = order.optString("momoName")
                val momoPayUrl = order.optString("momoPayUrl")
                val qrData = URLEncoder.encode("2|99|$momoPhone|$momoName||0|0|$amount|$orderCode|transfer_myqr", "UTF-8")
                val qrUrl = "https://api.qrserver.com/v1/create-qr-code/?size=360x360&data=$qrData"
                var qrBmp: android.graphics.Bitmap? = null
                try {
                    val qc = URL(qrUrl).openConnection() as HttpURLConnection
                    qc.connectTimeout = 5000
                    qc.readTimeout = 5000
                    qrBmp = android.graphics.BitmapFactory.decodeStream(qc.inputStream)
                    qc.disconnect()
                } catch (_: Exception) {}

                runOnUiThread {
                    val box = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                        setPadding(32, 20, 32, 12)
                    }
                    if (qrBmp != null) {
                        val iv = ImageView(this).apply { setImageBitmap(qrBmp) }
                        box.addView(iv, LinearLayout.LayoutParams(420, 420))
                    }
                    val infoTv = TextView(this).apply {
                        setText("MoMo: $momoPhone ($momoName)\nAmount: ${fmt(amount)} VND\nNote: $orderCode\n\n⏳ Waiting for payment...")
                        textSize = 13.5f
                        setPadding(0, 16, 0, 8)
                    }
                    box.addView(infoTv)

                    var polling = true
                    val dlg = AlertDialog.Builder(this)
                        .setTitle("💳 MoMo Payment ($orderCode)")
                        .setView(box)
                        .setPositiveButton("Open MoMo App") { _, _ ->
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(momoPayUrl)))
                        }
                        .setNeutralButton("Copy Note") { _, _ ->
                            val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("MoMo Note", orderCode))
                            Toast.makeText(this, "Copied: $orderCode", Toast.LENGTH_SHORT).show()
                        }
                        .setNegativeButton("Close") { _, _ -> polling = false }
                        .setOnDismissListener { polling = false }
                        .show()

                    // Poll every 3 seconds until paid -> auto-display issuedKey & refresh VIP
                    payExecutor.execute {
                        while (polling && dlg.isShowing) {
                            try {
                                Thread.sleep(3000)
                                val sc = URL("https://js-albion-online-scan-8vfd.onrender.com/api/payments/order?code=$orderCode").openConnection() as HttpURLConnection
                                val sText = sc.inputStream.bufferedReader().use { it.readText() }
                                sc.disconnect()
                                val sJson = JSONObject(sText)
                                val ord = sJson.optJSONObject("order")
                                if (ord?.optString("status") == "paid") {
                                    polling = false
                                    val key = ord.optString("issuedKey", "VIP Activated")
                                    runOnUiThread {
                                        infoTv.setText("✅ PAID!\n🔑 Key: $key\nVIP has been activated automatically!")
                                        AuthManager.verifySession(this) { _, _ ->
                                            renderAuthState()
                                            refreshSettingsCard()
                                        }
                                    }
                                    break
                                }
                            } catch (_: Exception) {}
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Payment error: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun refreshSettingsCard() {
        val st = AuthManager.currentState
        val vipTxt = if (st.active) "✅ VIP: ${st.remainingText}" else "❌ Expired"
        txtSettingsAccount.text = "👤 ${st.username.ifEmpty { "-" }}\n💎 $vipTxt\n📱 Device ID: ${AuthManager.getDeviceId(this)}"
        chkSetDiscordInspect.isChecked = OverlayPrefs.isDiscordInspectEnabled(this)
        edtSetRoomId.setText(OverlayPrefs.getRoomId(this))
        edtSetRoomSecret.setText(OverlayPrefs.getRoomSecret(this))
        edtSetMinIp.setText(OverlayPrefs.getMinIpFilter(this).toString())
        edtSetMinSilver.setText(OverlayPrefs.getMinSilverFilter(this).toString())
        edtSetNapList.setText(OverlayPrefs.getNapList(this))
        edtSetCustomPos.setText(OverlayPrefs.getCustomScoutPos(this))
        loadPlansInApp()
    }

    private fun applyLanguageUi() {
        val cur = OverlayPrefs.getLanguage(this)
        val pairs = listOf(
            "en" to listOf(btnLoginLangEn, btnSetLangEn),
            "vi" to listOf(btnLoginLangVi, btnSetLangVi),
            "zh" to listOf(btnLoginLangZh, btnSetLangZh)
        )
        for ((code, btns) in pairs) {
            val sel = code == cur
            for (b in btns) {
                b.setBackgroundResource(if (sel) R.drawable.bg_btn_gold else R.drawable.bg_stat_tile)
                b.setTextColor(Color.parseColor(if (sel) "#090D16" else "#CBD5E1"))
            }
        }
        btnAuthLogin.text = AppStrings.t(this, "btn_login")
        btnAuthRegister.text = AppStrings.t(this, "btn_register")
        btnForgotPass.text = AppStrings.t(this, "btn_forgot")
        btnAuthLogout.text = AppStrings.t(this, "btn_logout")
        btnNavHome.text = AppStrings.t(this, "nav_home")
        btnNavSettings.text = AppStrings.t(this, "nav_settings")
        btnNavGuide.text = AppStrings.t(this, "nav_guide")
        btnSetRedeemKey.text = AppStrings.t(this, "btn_redeem")
        btnSetBuyMoMo.text = AppStrings.t(this, "btn_buy_momo")
        edtSetVipKey.hint = AppStrings.t(this, "key_hint")
        edtSetNewPass.hint = AppStrings.t(this, "new_pass_hint")
        btnSetChangePass.text = AppStrings.t(this, "btn_change_pass")
        chkSetDiscordInspect.text = AppStrings.t(this, "chk_discord_inspect")
        lblSetMinIp.text = AppStrings.t(this, "min_ip")
        lblSetMinSilver.text = AppStrings.t(this, "min_silver")
        btnSetSaveApp.text = AppStrings.t(this, "save")
        txtGuideBody.text = AppStrings.t(this, "guide_text")
        btnOpenSbiForum.text = AppStrings.t(this, "btn_open_forum")
        renderStats()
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
            btnToggleScan.text = AppStrings.t(this, "btn_stop")
            btnToggleScan.setBackgroundResource(R.drawable.bg_btn_danger)
            btnToggleScan.setTextColor(Color.WHITE)
        } else if (AuthManager.isSubscriptionActive()) {
            btnToggleScan.text = AppStrings.t(this, "btn_start")
            btnToggleScan.setBackgroundResource(R.drawable.bg_btn_gold)
            btnToggleScan.setTextColor(Color.parseColor("#090D16"))
        } else {
            btnToggleScan.text = "⏳ VIP EXPIRED"
            btnToggleScan.setBackgroundResource(R.drawable.bg_status_pill)
            btnToggleScan.setTextColor(Color.parseColor("#F87171"))
        }

        val discOn = OverlayPrefs.isDiscordInspectEnabled(this)
        btnHomeToggleDiscord.text = if (discOn) "🤖 Discord: ON" else "🤖 Discord: OFF"
        btnHomeToggleDiscord.setTextColor(Color.parseColor(if (discOn) "#4ADE80" else "#94A3B8"))

        txtLiveTabBody.text = when (activeLiveTab) {
            0 -> {
                val party = SessionTracker.getPartyCombatMembers(10)
                val others = SessionTracker.getOtherCombatMembers(10)
                if (party.isEmpty() && others.isEmpty()) "⚔️ No combat DPS/Heal data yet."
                else buildString {
                    if (party.isNotEmpty()) {
                        appendLine("👥 Party DPS:")
                        party.forEachIndexed { i, m ->
                            val heal = if (m.healing > 0L) " | 💚${fmt(m.getHps())}/s" else ""
                            appendLine("${i + 1}. ${m.name}: ${fmt(m.damage)} (${fmt(m.getDps())}/s)$heal")
                        }
                    }
                    if (others.isNotEmpty()) {
                        if (isNotEmpty()) appendLine()
                        appendLine("👤 Others:")
                        others.forEachIndexed { i, m ->
                            appendLine("${i + 1}. ${m.name}: ${fmt(m.damage)} (${fmt(m.getDps())}/s)")
                        }
                    }
                }.trimEnd()
            }
            1 -> buildString {
                appendLine("⛏️ Gather: ${fmt(SessionTracker.gatherCount.get())} · Fame: ${fmt(SessionTracker.gatherFame.get())}")
                appendLine("🎣 Fishing: ${fmt(SessionTracker.fishingCount.get())} · Fish Fame: ${fmt(SessionTracker.fishingFame.get())}")
                appendLine("💵 Gather Profit: ${fmt(SessionTracker.getGatherProfit())} (${fmt(SessionTracker.getGatherProfitPerHour())}/h)")
                val top = SessionTracker.getTopGatheredItems(6)
                for (g in top) appendLine("• ${g.displayName} x${fmt(g.quantity)}")
                val loot = SessionTracker.lootLog.take(6)
                if (loot.isNotEmpty()) {
                    appendLine("\n🎒 Recent Loot:")
                    for (l in loot) appendLine("• [${l.looter}] ${l.itemName} x${l.quantity}")
                }
            }.trimEnd()
            2 -> buildString {
                val roster = SessionTracker.getPartyRoster(12)
                if (roster.isNotEmpty()) {
                    appendLine("👥 Party (${roster.size}):")
                    for (p in roster) appendLine("• ${p.role} ${p.name} · ${p.itemPower} IP")
                    appendLine()
                }
                val checks = SessionTracker.getActiveCheckLog(10)
                appendLine("🔍 Inspect (${checks.size}):")
                if (checks.isEmpty()) appendLine("No inspect records yet.")
                for (c in checks) {
                    val g = if (c.guildName.isNotBlank()) " [${c.guildName}]" else ""
                    appendLine("• ${c.playerName}$g · ${c.itemPower} IP · ~${fmt(c.getEstimatedGearValue())}")
                }
            }.trimEnd()
            else -> buildString {
                val cid = MapRepository.currentClusterId
                val links = if (cid.isNotEmpty()) MapRepository.getDirectAvaConnections(cid) else emptyList()
                val totalAva = MapRepository.getTotalActiveAvaLinks()
                appendLine("📍 Zone: ${MapRepository.currentZoneName.ifEmpty { "-" }}")
                appendLine("🌀 Ava Roads (Active: $totalAva · Direct: ${links.size}):")
                if (links.isEmpty()) appendLine("No direct Ava portals here yet.")
                for ((node, _) in links.take(10)) {
                    appendLine("• ↔ ${node.name}")
                }
            }.trimEnd()
        }

        txtCityTile.text = ScanStats.currentCity
        txtMarketTile.text = "${fmt(ScanStats.pricesUploaded.get())} món"
        txtGatherTile.text = "${fmt(SessionTracker.getGatherProfitPerHour())} /h"
        txtFameTile.text = "${fmt(SessionTracker.getFamePerHour())} /h"

        txtStats.text = buildString {
            appendLine("⭐ Fame: ${fmt(SessionTracker.redFame.get())} (${fmt(SessionTracker.getFamePerHour())}/h) · Yellow: ${fmt(SessionTracker.yellowFame.get())}")
            append("💰 Silver: ${fmt(SessionTracker.silverGained.get())} (${fmt(SessionTracker.getSilverPerHour())}/h) · 📡 Packets: ${fmt(ScanStats.packetsScanned.get())}")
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
