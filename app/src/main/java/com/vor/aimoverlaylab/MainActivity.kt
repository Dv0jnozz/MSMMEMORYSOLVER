package com.vor.aimoverlaylab

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var projectionManager: MediaProjectionManager
    private val captureRequest = 4102

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        projectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 28, 28, 28)
        }
        val title = TextView(this).apply {
            text = "Standoff Screen Analyzer"
            textSize = 24f
            gravity = Gravity.CENTER
        }
        val description = TextView(this).apply {
            text = "Этап 1: подключаем системный захват изображения экрана. Пока приложение проверяет поток кадров; распознавание противников ещё не подключено."
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 18, 0, 20)
        }
        val overlay = Button(this).apply {
            text = "Открыть плавающую панель"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } else {
                    startService(Intent(this@MainActivity, OverlayService::class.java))
                }
            }
        }
        val capture = Button(this).apply {
            text = "Запустить захват экрана"
            setOnClickListener { startActivityForResult(projectionManager.createScreenCaptureIntent(), captureRequest) }
        }
        val stop = Button(this).apply {
            text = "Остановить захват"
            setOnClickListener { stopService(Intent(this@MainActivity, ScreenCaptureService::class.java)) }
        }
        layout.addView(title)
        layout.addView(description)
        layout.addView(overlay)
        layout.addView(capture)
        layout.addView(stop)
        setContentView(layout)
    }

    @Deprecated("Use of startActivityForResult is required for broad Android compatibility here")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == captureRequest && resultCode == RESULT_OK && data != null) {
            val service = Intent(this, ScreenCaptureService::class.java).apply {
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
            }
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service)
        }
    }
}
