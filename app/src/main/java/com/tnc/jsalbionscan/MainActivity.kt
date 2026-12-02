package com.tnc.jsalbionscan

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.tnc.jsalbionscan.vpn.AlbionVpnService
import java.text.NumberFormat
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var btnToggleScan: Button
    private lateinit var txtStatus: TextView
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

        btnToggleScan = findViewById(R.id.btnToggleScan)
        txtStatus = findViewById(R.id.txtStatus)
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

    private fun renderStats() {
        val active = ScanStats.isRunning.get()
        txtStatus.text = if (active) "🟢 ONLINE" else "🔴 OFFLINE"
        btnToggleScan.text = if (active) "⏹️ DỪNG QUÉT" else "▶️ BẮT ĐẦU QUÉT"
        txtStats.text = buildString {
            appendLine("🏙️ Thành phố (Auto): ${ScanStats.currentCity}")
            appendLine("📡 Gói tin đã đọc: ${numFmt.format(ScanStats.packetsScanned.get())}")
            appendLine("💎 Giá chợ đã bắt: ${numFmt.format(ScanStats.pricesCaptured.get())}")
            appendLine("☁️ Đã đồng bộ Bot: ${numFmt.format(ScanStats.pricesUploaded.get())} (${ScanStats.lastSyncText})")
            appendLine("🔴 Fame Đỏ: ${numFmt.format(SessionTracker.redFame.get())} · 🟡 Fame Vàng: ${numFmt.format(SessionTracker.yellowFame.get())}")
            appendLine("⚡ Fame/giờ: ${numFmt.format(SessionTracker.getFamePerHour())} · 💰 Silver/giờ: ${numFmt.format(SessionTracker.getSilverPerHour())}")
            append("🎒 Lượt Loot: ${SessionTracker.lootLog.size} · ⚔️ Party DPS: ${SessionTracker.getTopDamageMembers(8).size} người")
        }
        txtLog.text = ScanStats.lastLog
    }
}
