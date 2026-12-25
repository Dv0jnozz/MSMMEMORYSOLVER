package com.msm.memorysolver

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.msm.memorysolver.capture.ScreenCaptureService
import com.msm.memorysolver.overlay.OverlayService
import com.msm.memorysolver.solver.MemorySolver
import org.opencv.android.OpenCVLoader

class MainActivity : AppCompatActivity() {
    private val requestCapture = 7101
    private lateinit var status: TextView
    private lateinit var stats: TextView
    private lateinit var log: TextView
    private lateinit var start: MaterialButton
    private lateinit var stop: MaterialButton
    private lateinit var solver: MemorySolver

    private val logListener: (String) -> Unit = { message ->
        runOnUiThread {
            status.text = message
            log.append("\n$message")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        solver = MemorySolver()
        OpenCVLoader.initLocal()
        buildUi()
        AppState.subscribe(logListener)
        refreshStats()

        findViewById<MaterialButton>(R.id.captureButton).setOnClickListener { requestScreenCapture() }
        findViewById<MaterialButton>(R.id.overlayButton).setOnClickListener { enableOverlay() }
        start.setOnClickListener {
            if (AppState.latestFrame == null) {
                status.text = "Сначала разреши захват экрана"
                requestScreenCapture()
            } else if (!Settings.canDrawOverlays(this)) {
                status.text = "Разреши показ поверх других приложений, затем нажми старт ещё раз."
                enableOverlay()
            } else {
                startService(Intent(this, OverlayService::class.java))
                solver.start()
            }
        }
        stop.setOnClickListener { solver.stop() }
    }

    private fun buildUi() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 24, 20, 20)
            setBackgroundColor(0xFF100B1D.toInt())
        }

        val title = TextView(this).apply {
            text = "MSM MEMORY SOLVER"
            textSize = 23f
            setTextColor(0xFFF0ABFC.toInt())
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        page.addView(title, LinearLayout.LayoutParams(-1, 48))

        val subtitle = TextView(this).apply {
            text = "Помощник для игры «Перевёртыш»"
            textSize = 14f
            setTextColor(0xFFB9A8C9.toInt())
            gravity = Gravity.CENTER
        }
        page.addView(subtitle, LinearLayout.LayoutParams(-1, 30))

        val statusCard = section()
        val statusTitle = TextView(this).apply {
            text = "СОСТОЯНИЕ"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFC084FC.toInt())
        }
        statusCard.addView(statusTitle)
        status = TextView(this).apply {
            text = AppState.status
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(0, 8, 0, 2)
        }
        statusCard.addView(status)
        page.addView(statusCard, lp(-2))

        val statsCard = section()
        stats = TextView(this).apply {
            textSize = 15f
            setTextColor(0xFFE9D5FF.toInt())
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(4, 6, 4, 6)
        }
        statsCard.addView(stats)
        page.addView(statsCard, lp(-2))

        val setupTitle = sectionTitle("ПОДКЛЮЧЕНИЕ")
        page.addView(setupTitle, lp(28))
        val capture = button("1. Разрешить захват экрана")
        capture.id = R.id.captureButton
        page.addView(capture, lp(50))
        val overlay = button("2. Разрешить отображение поверх игры")
        overlay.id = R.id.overlayButton
        page.addView(overlay, lp(50))

        val actionTitle = sectionTitle("УПРАВЛЕНИЕ")
        page.addView(actionTitle, lp(34))
        start = button("НАЧАТЬ ЗАПОМИНАНИЕ").apply {
            setBackgroundColor(0xFF7E22CE.toInt())
        }
        page.addView(start, lp(56))
        stop = button("ОСТАНОВИТЬ").apply {
            setBackgroundColor(0xFF9F1239.toInt())
        }
        page.addView(stop, lp(50))

        val help = TextView(this).apply {
            text = "Как пользоваться\n1. Разреши захват экрана.\n2. Разреши отображение поверх игры.\n3. Нажми «Начать запоминание» и вернись в игру.\n4. Открывай карточки сам. Зелёная рамка появится только после найденной пары. Приложение не нажимает за тебя."
            textSize = 13f
            setTextColor(0xFFD8C7E8.toInt())
            setPadding(14, 14, 14, 14)
            setBackgroundColor(0xFF21152F.toInt())
        }
        page.addView(help, lp(-2))

        page.addView(sectionTitle("ЖУРНАЛ СОБЫТИЙ"), lp(34))
        log = TextView(this).apply {
            text = AppState.status
            setTextColor(0xFFB9A8C9.toInt())
            textSize = 12f
            setPadding(12, 10, 12, 10)
            setBackgroundColor(0xFF21152F.toInt())
        }
        val logScroll = ScrollView(this).apply { addView(log) }
        page.addView(logScroll, LinearLayout.LayoutParams(-1, 150))

        val pageScroll = ScrollView(this).apply { addView(page) }
        setContentView(pageScroll)
    }

    private fun section() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(16, 13, 16, 13)
        setBackgroundColor(0xFF21152F.toInt())
    }

    private fun sectionTitle(value: String) = TextView(this).apply {
        text = value
        textSize = 11f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFFC084FC.toInt())
        setPadding(2, 8, 2, 4)
    }

    private fun button(value: String) = MaterialButton(this).apply {
        text = value
        textSize = 13f
        setTextColor(0xFFFFFFFF.toInt())
        cornerRadius = 16
    }

    private fun lp(height: Int) = LinearLayout.LayoutParams(-1, height).apply {
        bottomMargin = 7
    }

    private fun requestScreenCapture() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), requestCapture)
    }

    @Deprecated("Deprecated in Android API but still supported")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == requestCapture && resultCode == Activity.RESULT_OK && data != null) {
            val service = Intent(this, ScreenCaptureService::class.java)
                .putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                .putExtra(ScreenCaptureService.EXTRA_DATA, data)
            ContextCompat.startForegroundService(this, service)
        } else if (requestCode == requestCapture) {
            AppState.log("Разрешение на захват отклонено")
        }
    }

    private fun enableOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        startService(Intent(this, OverlayService::class.java))
    }

    private fun refreshStats() {
        stats.text = "УРОВЕНЬ  ${AppState.level}/9       НАЙДЕНО ПАР  ${AppState.pairsFound}\nОсталось карточек: ${AppState.cardsLeft}"
    }

    override fun onResume() {
        super.onResume()
        window.decorView.postDelayed(object : Runnable {
            override fun run() {
                if (!isFinishing) {
                    refreshStats()
                    window.decorView.postDelayed(this, 800)
                }
            }
        }, 800)
    }

    override fun onDestroy() {
        AppState.unsubscribe(logListener)
        super.onDestroy()
    }
}
