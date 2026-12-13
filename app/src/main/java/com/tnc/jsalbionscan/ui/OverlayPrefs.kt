package com.tnc.jsalbionscan.ui

import android.content.Context

/**
 * Lưu cấu hình giao diện Floating Overlay & Crosshair N-E-S-W vào SharedPreferences.
 */
object OverlayPrefs {
    private const val PREFS_NAME = "js_albion_overlay_prefs"
    private const val KEY_SCALE = "ui_scale"
    private const val KEY_ALPHA = "ui_alpha"
    private const val KEY_CROSSHAIR = "crosshair_nesw"
    private const val KEY_LANG = "app_language"
    private const val KEY_ROOM_ID = "squad_room_id"
    private const val KEY_ROOM_SECRET = "squad_room_secret"
    private const val KEY_MIN_IP = "filter_min_ip"
    private const val KEY_MIN_SILVER = "filter_min_silver"
    private const val KEY_IGNORE_SAME_GUILD = "filter_ignore_same_guild"
    private const val KEY_DISCORD_INSPECT = "discord_inspect_enabled"
    private const val KEY_NAP_LIST = "nap_list"
    private const val KEY_CUSTOM_POS = "custom_scout_pos"

    fun getScale(context: Context): Float {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getFloat(KEY_SCALE, 1.0f)
            .coerceIn(0.75f, 1.25f)
    }

    fun setScale(context: Context, scale: Float) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_SCALE, scale.coerceIn(0.75f, 1.25f))
            .apply()
    }

    fun getAlpha(context: Context): Float {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getFloat(KEY_ALPHA, 0.94f)
            .coerceIn(0.35f, 1.0f)
    }

    fun setAlpha(context: Context, alpha: Float) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_ALPHA, alpha.coerceIn(0.35f, 1.0f))
            .apply()
    }

    fun isCrosshairEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CROSSHAIR, false)
    }

    fun setCrosshairEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CROSSHAIR, enabled)
            .apply()
    }

    fun getLanguage(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LANG, "en") ?: "en"
    }

    fun setLanguage(context: Context, lang: String) {
        val norm = when (lang.lowercase()) {
            "en", "zh", "vi" -> lang.lowercase()
            else -> "en"
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANG, norm)
            .apply()
    }

    fun getRoomId(context: Context): String =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_ROOM_ID, "").orEmpty()

    fun getRoomSecret(context: Context): String =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_ROOM_SECRET, "").orEmpty()

    fun setRoomCredentials(context: Context, roomId: String, roomSecret: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ROOM_ID, roomId.trim().uppercase())
            .putString(KEY_ROOM_SECRET, roomSecret.trim())
            .apply()
    }

    fun getMinIpFilter(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_MIN_IP, 0)

    fun setMinIpFilter(context: Context, minIp: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt(KEY_MIN_IP, minIp.coerceAtLeast(0)).apply()
    }

    fun getMinSilverFilter(context: Context): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getLong(KEY_MIN_SILVER, 0L)

    fun setMinSilverFilter(context: Context, minSilver: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putLong(KEY_MIN_SILVER, minSilver.coerceAtLeast(0L)).apply()
    }

    fun isIgnoreSameGuild(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_IGNORE_SAME_GUILD, true)

    fun setIgnoreSameGuild(context: Context, ignore: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_IGNORE_SAME_GUILD, ignore).apply()
    }

    fun isDiscordInspectEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_DISCORD_INSPECT, true)

    fun getNapList(context: Context): String =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_NAP_LIST, "").orEmpty()

    fun setNapList(context: Context, napRaw: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_NAP_LIST, napRaw.trim()).apply()
    }

    fun getCustomScoutPos(context: Context): String =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_CUSTOM_POS, "").orEmpty()

    fun setCustomScoutPos(context: Context, pos: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_CUSTOM_POS, pos.trim()).apply()
    }

    fun setDiscordInspectEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_DISCORD_INSPECT, enabled).apply()
    }
}
