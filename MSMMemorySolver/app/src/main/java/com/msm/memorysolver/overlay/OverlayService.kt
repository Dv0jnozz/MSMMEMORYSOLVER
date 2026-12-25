package com.msm.memorysolver.overlay

import android.app.Service
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.msm.memorysolver.AppState

class OverlayService : Service() {
    private var window: WindowManager? = null
    private var panel: TextView? = null
    private var markerView: MarkerOverlayView? = null
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            markerView?.invalidate()
            updatePanel()
            if (markerView != null) handler.postDelayed(this, 180)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (markerView != null) return START_STICKY
        window = getSystemService(WINDOW_SERVICE) as WindowManager
        val type = if (Build.VERSION.SDK_INT >= 26)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE

        markerView = MarkerOverlayView().also { view ->
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
            window?.addView(view, params)
        }

        panel = TextView(this).apply {
            text = "MSM · НАБЛЮДЕНИЕ"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 12f
            setPadding(18, 12, 18, 12)
            setBackgroundColor(0xDD6B21A8.toInt())
            setOnClickListener {
                AppState.log(if (AppState.running) "Подсказки активны. Карточки открывай вручную." else "Запусти наблюдение в приложении.")
            }
        }
        val panelParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.END; x = 16; y = 120 }
        window?.addView(panel, panelParams)
        handler.post(refresh)
        return START_STICKY
    }

    private fun updatePanel() {
        panel?.text = if (AppState.running) {
            "MSM · ЗАПОМИНАЮ\nНайдено пар: ${AppState.pairsFound}"
        } else {
            "MSM · ПАУЗА"
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try { window?.removeView(markerView) } catch (_: Exception) {}
        try { window?.removeView(panel) } catch (_: Exception) {}
        markerView = null
        panel = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private inner class MarkerOverlayView : View(this@OverlayService) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 6f }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 25f
            style = Paint.Style.FILL
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        private val labelBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val fw = AppState.frameWidth
            val fh = AppState.frameHeight
            if (fw <= 0 || fh <= 0 || width <= 0 || height <= 0) return

            // The capture is in physical screen coordinates; account for any
            // window inset so the drawing origin matches the captured frame.
            val location = IntArray(2)
            getLocationOnScreen(location)
            val save = canvas.save()
            canvas.translate(-location[0].toFloat(), -location[1].toFloat())
            canvas.scale(width.toFloat() / fw, height.toFloat() / fh)

            AppState.markers.forEach { marker ->
                val r = RectF(marker.bounds)
                val color = marker.color
                fill.color = (color and 0x00FFFFFF) or 0x38000000
                stroke.color = color
                canvas.drawRoundRect(r, 14f, 14f, fill)
                canvas.drawRoundRect(r, 14f, 14f, stroke)
                val label = marker.label
                val tw = labelPaint.measureText(label)
                val top = (r.top - 34f).coerceAtLeast(0f)
                labelBg.color = color
                canvas.drawRoundRect(r.left, top, r.left + tw + 18f, top + 31f, 7f, 7f, labelBg)
                labelPaint.color = android.graphics.Color.WHITE
                canvas.drawText(label, r.left + 9f, top + 23f, labelPaint)
            }
            canvas.restoreToCount(save)
        }
    }
}
