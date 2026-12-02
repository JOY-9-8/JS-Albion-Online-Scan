package com.tnc.jsalbionscan.net

import android.app.Activity
import android.content.Intent
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Tự động kiểm tra và cập nhật phiên bản mới trực tiếp trong app (OTA 1 chạm)
 * từ GitHub Releases của JS Albion Online Scan.
 */
object OtaUpdater {

    private const val LATEST_RELEASE_API = "https://api.github.com/repos/JOY-9-8/JS-Albion-Online-Scan/releases/latest"
    private const val FALLBACK_APK_URL = "https://github.com/JOY-9-8/JS-Albion-Online-Scan/releases/download/latest/JS-Albion-Online-Scan.apk"
    private val executor = Executors.newSingleThreadExecutor()

    data class UpdateInfo(
        val latestVersion: String,
        val downloadUrl: String
    )

    private fun parseVersionTuple(v: String): List<Int> {
        val match = Regex("(\\d+)\\.(\\d+)\\.(\\d+)").find(v) ?: return listOf(0, 0, 0)
        return listOf(
            match.groupValues[1].toIntOrNull() ?: 0,
            match.groupValues[2].toIntOrNull() ?: 0,
            match.groupValues[3].toIntOrNull() ?: 0
        )
    }

    private fun isNewer(remote: String, current: String): Boolean {
        val r = parseVersionTuple(remote)
        val c = parseVersionTuple(current)
        for (i in 0..2) {
            if (r[i] > c[i]) return true
            if (r[i] < c[i]) return false
        }
        return false
    }

    fun checkForUpdate(activity: Activity, onAvailable: (UpdateInfo) -> Unit) {
        val currentVersion = try {
            activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: "0.0.0"
        } catch (_: Exception) {
            "0.0.0"
        }

        executor.execute {
            try {
                val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 7000
                    readTimeout = 7000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "JS-Albion-Online-Scan/$currentVersion")
                }
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val json = JSONObject(body)
                    val releaseName = json.optString("name", "")
                    val verMatch = Regex("v?(\\d+\\.\\d+\\.\\d+)").find(releaseName)
                    val remoteVer = verMatch?.groupValues?.getOrNull(1) ?: ""

                    var apkUrl = FALLBACK_APK_URL
                    val assets = json.optJSONArray("assets")
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.optJSONObject(i) ?: continue
                            val dl = asset.optString("browser_download_url", "")
                            if (dl.endsWith(".apk", ignoreCase = true)) {
                                apkUrl = dl
                                break
                            }
                        }
                    }

                    if (remoteVer.isNotEmpty() && isNewer(remoteVer, currentVersion)) {
                        activity.runOnUiThread {
                            onAvailable(UpdateInfo(remoteVer, apkUrl))
                        }
                    }
                }
                conn.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    fun downloadAndInstall(
        activity: Activity,
        downloadUrl: String,
        onProgress: (Int) -> Unit,
        onError: (String) -> Unit
    ) {
        executor.execute {
            try {
                val updateDir = File(activity.cacheDir, "updates").apply {
                    if (!exists()) mkdirs()
                }
                val apkFile = File(updateDir, "JS-Albion-Online-Scan-update.apk")

                val conn = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 10000
                    readTimeout = 20000
                    setRequestProperty("User-Agent", "JS-Albion-Online-Scan-Updater")
                }
                if (conn.responseCode !in 200..299) {
                    conn.disconnect()
                    activity.runOnUiThread { onError("Không tải được bản cập nhật (HTTP ${conn.responseCode})") }
                    return@execute
                }

                val total = conn.contentLengthLong
                var downloaded = 0L
                var lastPct = -1

                conn.inputStream.use { input ->
                    FileOutputStream(apkFile).use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            downloaded += read
                            if (total > 0L) {
                                val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    activity.runOnUiThread { onProgress(pct) }
                                }
                            }
                        }
                    }
                }
                conn.disconnect()

                val uri = FileProvider.getUriForFile(
                    activity,
                    "${activity.packageName}.fileprovider",
                    apkFile
                )
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                activity.runOnUiThread {
                    activity.startActivity(installIntent)
                }
            } catch (e: Exception) {
                activity.runOnUiThread { onError("Lỗi tải bản mới: ${e.message ?: "không xác định"}") }
            }
        }
    }
}
