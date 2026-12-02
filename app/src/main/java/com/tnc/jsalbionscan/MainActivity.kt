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
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.tnc.jsalbionscan.data.ItemRepository
import com.tnc.jsalbionscan.data.MapRepository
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
    private lateinit var txtLog: TextView
    private val numFmt = NumberFormat.getNumberInstance(Locale.US)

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
        txtLog = findViewById(R.id.txtLog)

        btnToggleScan.setOnClickListener {
            if (ScanStats.isRunning.get()) {
                val stopIntent = Intent(this, AlbionVpnService::class.java).apply {
                    action = AlbionVpnService.ACTION_STOP
                }
                startService(stopIntent)
            } else {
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
        } else {
            btnToggleScan.text = "▶️ BẮT ĐẦU QUÉT"
            btnToggleScan.setBackgroundResource(R.drawable.bg_btn_gold)
            btnToggleScan.setTextColor(Color.parseColor("#090D16"))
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
    }
}
