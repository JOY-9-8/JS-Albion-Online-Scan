package com.tnc.jsalbionscan.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.min

/**
 * Tâm Crosshair mở rộng N · E · S · W (hoàn toàn xuyên cảm ứng FLAG_NOT_TOUCHABLE)
 * giúp người chơi nhận dạng nhanh 4 hướng chính Bắc / Đông / Nam / Tây và 4 hướng phụ.
 */
class CompassCrosshairOverlay(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var crosshairView: CrosshairCanvasView? = null

    fun setVisible(visible: Boolean) {
        if (visible) show() else hide()
    }

    fun show() {
        if (!Settings.canDrawOverlays(context)) return
        mainHandler.post {
            if (crosshairView != null) {
                crosshairView?.invalidate()
                return@post
            }
            val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER
            }

            val view = CrosshairCanvasView(context)
            crosshairView = view
            try {
                windowManager.addView(view, lp)
            } catch (_: Exception) {
                crosshairView = null
            }
        }
    }

    fun hide() {
        mainHandler.post {
            crosshairView?.let {
                try {
                    windowManager.removeView(it)
                } catch (_: Exception) {
                }
            }
            crosshairView = null
        }
    }

    private class CrosshairCanvasView(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density

        private val lineShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, 0, 0, 0)
            strokeWidth = 3.2f * density
            strokeCap = Paint.Cap.ROUND
        }

        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 212, 175, 55) // Royal Gold mờ gọn
            strokeWidth = 1.4f * density
            strokeCap = Paint.Cap.ROUND
        }

        private val diagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(110, 212, 175, 55)
            strokeWidth = 1.1f * density
            strokeCap = Paint.Cap.ROUND
        }

        private val centerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 243, 215, 125)
            style = Paint.Style.FILL
        }

        private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(165, 9, 13, 22)
            style = Paint.Style.FILL
        }

        private val badgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 212, 175, 55)
            style = Paint.Style.STROKE
            strokeWidth = 1.1f * density
        }

        private val northTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F3D77D")
            textSize = 12.5f * density
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }

        private val dirTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F8FAFC")
            textSize = 11.5f * density
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }

        private val subDirPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(170, 203, 213, 225)
            textSize = 9f * density
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val minDim = min(width, height).toFloat()
            val innerGap = 12f * density
            val armLen = (minDim * 0.34f).coerceIn(95f * density, 165f * density)
            val diagStart = 28f * density
            val diagEnd = 46f * density
            val badgeRadius = 11.5f * density

            // 4 trục mở rộng N / E / S / W
            val arms = arrayOf(
                floatArrayOf(cx, cy - innerGap, cx, cy - armLen), // N
                floatArrayOf(cx + innerGap, cy, cx + armLen, cy), // E
                floatArrayOf(cx, cy + innerGap, cx, cy + armLen), // S
                floatArrayOf(cx - innerGap, cy, cx - armLen, cy)  // W
            )
            for (a in arms) {
                canvas.drawLine(a[0], a[1], a[2], a[3], lineShadowPaint)
                canvas.drawLine(a[0], a[1], a[2], a[3], linePaint)
            }

            // 4 vạch chéo phụ NE / SE / SW / NW
            val d1 = diagStart * 0.707f
            val d2 = diagEnd * 0.707f
            canvas.drawLine(cx + d1, cy - d1, cx + d2, cy - d2, diagPaint)
            canvas.drawLine(cx + d1, cy + d1, cx + d2, cy + d2, diagPaint)
            canvas.drawLine(cx - d1, cy + d1, cx - d2, cy + d2, diagPaint)
            canvas.drawLine(cx - d1, cy - d1, cx - d2, cy - d2, diagPaint)

            val subOffset = (diagEnd + 11f * density) * 0.707f
            canvas.drawText("NE", cx + subOffset, cy - subOffset + 3f * density, subDirPaint)
            canvas.drawText("SE", cx + subOffset, cy + subOffset + 3f * density, subDirPaint)
            canvas.drawText("SW", cx - subOffset, cy + subOffset + 3f * density, subDirPaint)
            canvas.drawText("NW", cx - subOffset, cy - subOffset + 3f * density, subDirPaint)

            // Điểm tâm chính giữa
            canvas.drawCircle(cx, cy, 2.4f * density, centerDotPaint)

            // Nhãn hướng N, E, S, W có vòng tròn nền tối gọn gàng
            val labelOffset = armLen + badgeRadius + 3f * density
            drawDirBadge(canvas, cx, cy - labelOffset, badgeRadius, "N", northTextPaint)
            drawDirBadge(canvas, cx + labelOffset, cy, badgeRadius, "E", dirTextPaint)
            drawDirBadge(canvas, cx, cy + labelOffset, badgeRadius, "S", dirTextPaint)
            drawDirBadge(canvas, cx - labelOffset, cy, badgeRadius, "W", dirTextPaint)
        }

        private fun drawDirBadge(canvas: Canvas, x: Float, y: Float, r: Float, label: String, textPaint: Paint) {
            canvas.drawCircle(x, y, r, badgeBgPaint)
            canvas.drawCircle(x, y, r, badgeStrokePaint)
            val fm = textPaint.fontMetrics
            val textY = y - (fm.ascent + fm.descent) / 2f
            canvas.drawText(label, x, textY, textPaint)
        }
    }
}
