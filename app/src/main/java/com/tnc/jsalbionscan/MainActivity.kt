package com.tnc.jsalbionscan

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.tnc.jsalbionscan.vpn.AlbionVpnService

class MainActivity : AppCompatActivity() {

    private lateinit var edtServerUrl: EditText
    private lateinit var edtApiKey: EditText
    private lateinit var spnCity: Spinner
    private lateinit var btnToggleScan: Button
    private lateinit var txtStatus: TextView
    private lateinit var txtStats: TextView
    private lateinit var txtLog: TextView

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

        edtServerUrl = findViewById(R.id.edtServerUrl)
        edtApiKey = findViewById(R.id.edtApiKey)
        spnCity = findViewById(R.id.spnCity)
        btnToggleScan = findViewById(R.id.btnToggleScan)
        txtStatus = findViewById(R.id.txtStatus)
        txtStats = findViewById(R.id.txtStats)
        txtLog = findViewById(R.id.txtLog)

        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, cities)
        spnCity.adapter = adapter

        val prefs = getSharedPreferences("js_albion_scan_prefs", Context.MODE_PRIVATE)
        edtServerUrl.setText(
            prefs.getString("server_url", "https://joy-6apy.onrender.com/api/albion-prices")
        )
        edtApiKey.setText(prefs.getString("api_key", "0634278"))
        val savedCityIdx = cities.indexOf(prefs.getString("fallback_city", "Bridgewatch")).coerceAtLeast(0)
        spnCity.setSelection(savedCityIdx)

        btnToggleScan.setOnClickListener {
            if (ScanStats.isRunning.get()) {
                val stopIntent = Intent(this, AlbionVpnService::class.java).apply {
                    action = AlbionVpnService.ACTION_STOP
                }
                startService(stopIntent)
            } else {
                saveConfig()
                if (!Settings.canDrawOverlays(this)) {
                    ScanStats.log("Hãy bật quyền 'Hiển thị trên ứng dụng khác' để hiện bảng nổi rồi bấm lại BẮT ĐẦU QUÉT!")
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

    private fun saveConfig() {
        val prefs = getSharedPreferences("js_albion_scan_prefs", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("server_url", edtServerUrl.text.toString().trim())
            .putString("api_key", edtApiKey.text.toString().trim())
            .putString("fallback_city", spnCity.selectedItem?.toString() ?: "Bridgewatch")
            .apply()
    }

    private fun launchVpnService() {
        val intent = Intent(this, AlbionVpnService::class.java).apply {
            action = AlbionVpnService.ACTION_START
            putExtra(AlbionVpnService.EXTRA_SERVER_URL, edtServerUrl.text.toString().trim())
            putExtra(AlbionVpnService.EXTRA_API_KEY, edtApiKey.text.toString().trim())
            putExtra(AlbionVpnService.EXTRA_FALLBACK_CITY, spnCity.selectedItem?.toString() ?: "Bridgewatch")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(this, intent)
        } else {
            startService(intent)
        }
    }

    private fun renderStats() {
        val active = ScanStats.isRunning.get()
        txtStatus.text = if (active) "🟢 ĐANG CHẠY NỀN + BẢNG NỔI" else "⚪ ĐANG DỪNG"
        btnToggleScan.text = if (active) "⏹️ DỪNG QUÉT" else "▶️ BẮT ĐẦU QUÉT"
        txtStats.text = buildString {
            appendLine("🏙️ Thành phố: ${ScanStats.currentCity}")
            appendLine("📡 Gói tin đã đọc: ${ScanStats.packetsScanned.get()}")
            appendLine("💎 Mức giá đã bắt: ${ScanStats.pricesCaptured.get()}")
            appendLine("☁️ Đã đẩy lên Bot JOY: ${ScanStats.pricesUploaded.get()}")
            append("🕒 Đồng bộ gần nhất: ${ScanStats.lastSyncText}")
        }
        txtLog.text = ScanStats.lastLog
    }
}
