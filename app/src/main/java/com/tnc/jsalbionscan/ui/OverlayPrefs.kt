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
}
