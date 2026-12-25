package com.vor.aimoverlaylab

import android.app.Service
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class OverlayService : Service() {
    private lateinit var windowManager: WindowManager
    private var panel: View? = null
    private var reticle: View? = null
    private var reticleVisible = true

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        showReticle()
        showPanel()
    }

    private fun overlayParams(width: Int, height: Int, flags: Int, gravity: Int) =
        WindowManager.LayoutParams(
            width, height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply { this.gravity = gravity }

    private fun showPanel() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14, 10, 14, 10)
            setBackgroundColor(Color.argb(230, 25, 28, 36))
        }
        val header = TextView(this).apply {
            text = "AIM LAB  •  перетащи панель"
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(4, 4, 4, 10)
        }
        header.setOnTouchListener(DragTouchListener())
        val toggle = Button(this).apply {
            text = "Метка: ВКЛ"
            setOnClickListener {
                reticleVisible = !reticleVisible
                if (reticleVisible) showReticle() else hideReticle()
                text = if (reticleVisible) "Метка: ВКЛ" else "Метка: ВЫКЛ"
            }
        }
        val close = Button(this).apply {
            text = "Закрыть"
            setOnClickListener { stopSelf() }
        }
        content.addView(header)
        content.addView(toggle)
        content.addView(close)
        panel = content
        windowManager.addView(content, overlayParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            Gravity.TOP or Gravity.START
        ).apply { x = 24; y = 120 })
    }

    private fun showReticle() {
        if (reticle != null) return
        val view = ReticleView()
        reticle = view
        windowManager.addView(view, overlayParams(
            72, 72,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            Gravity.CENTER
        ))
    }

    private fun hideReticle() {
        reticle?.let { windowManager.removeView(it) }
        reticle = null
    }

    override fun onDestroy() {
        panel?.let { windowManager.removeView(it) }
        panel = null
        hideReticle()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private inner class DragTouchListener : View.OnTouchListener {
        private var startX = 0
        private var startY = 0
        private var touchX = 0f
        private var touchY = 0f
        override fun onTouch(view: View, event: MotionEvent): Boolean {
            val params = panel?.layoutParams as? WindowManager.LayoutParams ?: return false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x; startY = params.y
                    touchX = event.rawX; touchY = event.rawY
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (event.rawX - touchX).toInt()
                    params.y = startY + (event.rawY - touchY).toInt()
                    panel?.let { windowManager.updateViewLayout(it, params) }
                    return true
                }
            }
            return event.action == MotionEvent.ACTION_UP
        }
    }

    private inner class ReticleView : View(this@OverlayService) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.GREEN
            strokeWidth = 3f
            style = Paint.Style.STROKE
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            canvas.drawCircle(cx, cy, 7f, paint)
            canvas.drawLine(cx - 22, cy, cx - 11, cy, paint)
            canvas.drawLine(cx + 11, cy, cx + 22, cy, paint)
            canvas.drawLine(cx, cy - 22, cx, cy - 11, paint)
            canvas.drawLine(cx, cy + 11, cx, cy + 22, paint)
        }
    }
}
