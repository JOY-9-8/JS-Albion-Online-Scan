package com.tnc.jsalbionscan.net

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

object AuthManager {

    data class AuthState(
        val loggedIn: Boolean = false,
        val active: Boolean = false,
        val banned: Boolean = false,
        val username: String = "",
        val isTrial: Boolean = false,
        val expiresAtMs: Long = 0L,
        val remainingText: String = "",
        val message: String = ""
    )

    private const val BASE_URL = "https://js-albion-online-scan-8vfd.onrender.com/api/albion-auth"
    private const val API_KEY = "0634278"
    private const val PREFS_NAME = "js_albion_auth_prefs"
    private const val KEY_USER = "auth_username"
    private const val KEY_ACTIVE = "auth_active"
    private const val KEY_EXPIRES = "auth_expires_ms"
    private const val KEY_TRIAL = "auth_is_trial"
    private const val KEY_BANNED = "auth_banned"
    private const val KEY_REMEMBER = "auth_remember_me"
    private const val KEY_SAVED_USER = "auth_saved_user"
    private const val KEY_SAVED_PASS = "auth_saved_pass"
    private const val KEY_TOKEN = "auth_jwt_token"

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile var currentState = AuthState()
        private set

    fun init(context: Context): AuthState {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val user = prefs.getString(KEY_USER, "").orEmpty()
        val exp = prefs.getLong(KEY_EXPIRES, 0L)
        val banned = prefs.getBoolean(KEY_BANNED, false)
        val isTrial = prefs.getBoolean(KEY_TRIAL, false)
        val now = System.currentTimeMillis()
        val active = user.isNotEmpty() && !banned && exp > now
        currentState = AuthState(
            loggedIn = user.isNotEmpty(),
            active = active,
            banned = banned,
            username = user,
            isTrial = isTrial,
            expiresAtMs = exp,
            remainingText = formatRemaining(exp, now)
        )
        return currentState
    }

    fun getDeviceId(context: Context): String {
        return try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
                ?.takeIf { it.isNotBlank() } ?: "android-unknown"
        } catch (_: Exception) {
            "android-unknown"
        }
    }

    fun saveRememberedCredentials(context: Context, remember: Boolean, username: String, password: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        prefs.putBoolean(KEY_REMEMBER, remember)
        if (remember) {
            prefs.putString(KEY_SAVED_USER, username.trim())
            prefs.putString(KEY_SAVED_PASS, password)
        } else {
            prefs.remove(KEY_SAVED_USER)
            prefs.remove(KEY_SAVED_PASS)
        }
        prefs.apply()
    }

    fun getRememberedCredentials(context: Context): Triple<Boolean, String, String> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rem = prefs.getBoolean(KEY_REMEMBER, false)
        val u = prefs.getString(KEY_SAVED_USER, "").orEmpty()
        val p = prefs.getString(KEY_SAVED_PASS, "").orEmpty()
        return Triple(rem, u, p)
    }

    fun forgotPassword(
        context: Context,
        username: String,
        newPassword: String,
        onResult: (Boolean, String) -> Unit
    ) {
        val body = JSONObject().apply {
            put("username", username.trim())
            put("newPassword", newPassword)
            put("deviceId", getDeviceId(context))
        }
        val appCtx = context.applicationContext
        executor.execute {
            try {
                val conn = (URL("$BASE_URL/forgot").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("x-api-key", API_KEY)
                    val savedToken = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .getString(KEY_TOKEN, "").orEmpty()
                    if (savedToken.isNotEmpty()) {
                        setRequestProperty("Authorization", "Bearer $savedToken")
                    }
                }
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                conn.disconnect()
                val json = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
                val ok = code in 200..299 && json.optBoolean("ok", false)
                val msg = if (ok) json.optString("message", "Đã xử lý quên mật khẩu.") else json.optString("error", "Không thể xử lý (HTTP $code)")
                mainHandler.post { onResult(ok, msg) }
            } catch (_: Exception) {
                mainHandler.post { onResult(false, "Lỗi kết nối mạng tới máy chủ.") }
            }
        }
    }

    fun logout(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rem = prefs.getBoolean(KEY_REMEMBER, false)
        val su = prefs.getString(KEY_SAVED_USER, "").orEmpty()
        val sp = prefs.getString(KEY_SAVED_PASS, "").orEmpty()
        prefs.edit().clear().apply()
        if (rem) {
            saveRememberedCredentials(context, true, su, sp)
        }
        currentState = AuthState()
    }

    fun isSubscriptionActive(): Boolean {
        val st = currentState
        return st.loggedIn && !st.banned && st.expiresAtMs > System.currentTimeMillis()
    }

    fun register(
        context: Context,
        username: String,
        password: String,
        onResult: (Boolean, String) -> Unit
    ) {
        val body = JSONObject().apply {
            put("username", username.trim())
            put("password", password)
            put("deviceId", getDeviceId(context))
            put("deviceName", "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim())
            put("platform", "android")
        }
        postAuth(context, "/register", body, onResult)
    }

    fun login(
        context: Context,
        username: String,
        password: String,
        onResult: (Boolean, String) -> Unit
    ) {
        val body = JSONObject().apply {
            put("username", username.trim())
            put("password", password)
            put("deviceId", getDeviceId(context))
            put("deviceName", "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim())
            put("platform", "android")
        }
        postAuth(context, "/login", body, onResult)
    }

    fun redeemKey(context: Context, keyCode: String, onResult: (Boolean, String) -> Unit) {
        val st = init(context)
        val body = JSONObject().apply {
            put("username", st.username)
            put("keyCode", keyCode.trim().uppercase())
        }
        postAuth(context, "/redeem-key", body, onResult)
    }

    fun unlinkDevice(
        context: Context,
        username: String,
        password: String,
        targetDeviceId: String,
        onResult: (Boolean, String) -> Unit
    ) {
        val body = JSONObject().apply {
            put("username", username.trim())
            put("password", password)
            put("targetDeviceId", targetDeviceId.trim())
        }
        postAuth(context, "/unlink-device", body, onResult)
    }

    fun verifySession(context: Context, onResult: (Boolean, String) -> Unit) {
        val st = init(context)
        if (!st.loggedIn) {
            mainHandler.post { onResult(false, "Chưa đăng nhập") }
            return
        }
        val body = JSONObject().apply {
            put("username", st.username)
            put("deviceId", getDeviceId(context))
        }
        postAuth(context, "/verify", body, onResult)
    }

    private fun postAuth(
        context: Context,
        endpoint: String,
        payload: JSONObject,
        onResult: (Boolean, String) -> Unit
    ) {
        val appCtx = context.applicationContext
        executor.execute {
            try {
                val conn = (URL(BASE_URL + endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("x-api-key", API_KEY)
                    val savedToken = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .getString(KEY_TOKEN, "").orEmpty()
                    if (savedToken.isNotEmpty()) {
                        setRequestProperty("Authorization", "Bearer $savedToken")
                    }
                }
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                conn.disconnect()

                val json = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
                if (code in 200..299 && json.optBoolean("ok", false)) {
                    val user = json.optString("username", payload.optString("username"))
                    val active = json.optBoolean("active", false)
                    val banned = json.optBoolean("banned", false)
                    val isTrial = json.optBoolean("isTrial", false)
                    val exp = json.optLong("expiresAtMs", 0L)
                    val rem = json.optString("remainingText", formatRemaining(exp, System.currentTimeMillis()))
                    val msg = json.optString("message", "")
                    val token = json.optString("token", "")
                    if (token.isNotEmpty()) {
                        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                            .edit().putString(KEY_TOKEN, token).apply()
                    }

                    saveState(appCtx, user, active, banned, isTrial, exp)
                    currentState = AuthState(
                        loggedIn = true,
                        active = active,
                        banned = banned,
                        username = user,
                        isTrial = isTrial,
                        expiresAtMs = exp,
                        remainingText = rem,
                        message = msg
                    )
                    mainHandler.post { onResult(true, msg) }
                } else {
                    val err = json.optString("error", "Không thể kết nối máy chủ (HTTP $code)")
                    if (code == 403 || code == 404) {
                        val banned = json.optBoolean("banned", false)
                        if (banned) {
                            saveState(appCtx, currentState.username, false, true, false, 0L)
                            currentState = currentState.copy(active = false, banned = true)
                        }
                    }
                    mainHandler.post { onResult(false, err) }
                }
            } catch (_: Exception) {
                mainHandler.post { onResult(false, "Lỗi kết nối mạng tới máy chủ bản quyền.") }
            }
        }
    }

    private fun saveState(
        context: Context,
        username: String,
        active: Boolean,
        banned: Boolean,
        isTrial: Boolean,
        expiresAtMs: Long
    ) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_USER, username)
            .putBoolean(KEY_ACTIVE, active)
            .putBoolean(KEY_BANNED, banned)
            .putBoolean(KEY_TRIAL, isTrial)
            .putLong(KEY_EXPIRES, expiresAtMs)
            .apply()
    }

    private fun formatRemaining(expiresAtMs: Long, now: Long): String {
        val diff = expiresAtMs - now
        if (diff <= 0L) return "Đã hết hạn"
        val mins = diff / 60_000L
        val days = mins / (60L * 24L)
        val hours = (mins % (60L * 24L)) / 60L
        val remMins = mins % 60L
        return when {
            days > 0L -> "$days ngày $hours giờ"
            hours > 0L -> "$hours giờ $remMins phút"
            else -> "${remMins.coerceAtLeast(1L)} phút"
        }
    }
}
