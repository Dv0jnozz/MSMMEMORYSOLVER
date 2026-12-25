package com.msm.memorysolver

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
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
    private val bg = 0xFF0D0918.toInt()
    private val panel = 0xFF1B1430.toInt()
    private val panelAlt = 0xFF241A3D.toInt()
    private val purple = 0xFF9B5CFF.toInt()
    private val textMain = 0xFFF7F1FF.toInt()
    private val textMuted = 0xFFB9A9D0.toInt()
    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var status: TextView
    private lateinit var stats: TextView
    private lateinit var log: TextView
    private lateinit var solver: MemorySolver
    private var currentTab = "Главная"

    private val logListener: (String) -> Unit = { message ->
        runOnUiThread {
            if (::status.isInitialized) status.text = message
            if (::log.isInitialized) log.append("\n$message")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        solver = MemorySolver()
        OpenCVLoader.initLocal()
        buildUi()
        AppState.subscribe(logListener)
        refreshStats()
    }

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(18), dp(16), dp(18), dp(10))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(4), dp(2), dp(18))
        }
        header.addView(label("MSM", 13f, purple, true))
        header.addView(label("Memory Assistant", 27f, textMain, true))
        header.addView(label("Твой помощник в игре «Перевёртыш»", 13f, textMuted))
        root.addView(header)

        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(2))
            background = rounded(panel, 20)
        }
        listOf("Главная", "Настройки", "Помощь", "О приложении").forEach { tab ->
            val item = MaterialButton(this).apply {
                text = when (tab) {
                    "О приложении" -> "О нас"
                    else -> tab
                }
                textSize = 10f
                isAllCaps = false
                cornerRadius = dp(14)
                insetTop = 0
                insetBottom = 0
                setPadding(dp(2), 0, dp(2), 0)
                backgroundTintList = ColorStateList.valueOf(if (tab == currentTab) purple else panel)
                setTextColor(textMain)
                setOnClickListener { currentTab = tab; renderTab() }
            }
            nav.addView(item, LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                marginStart = dp(2); marginEnd = dp(2)
            })
        }
        root.addView(nav, LinearLayout.LayoutParams(-1, dp(58)))
        setContentView(root)
        renderTab()
    }

    private fun renderTab() {
        content.removeAllViews()
        when (currentTab) {
            "Главная" -> renderHome()
            "Настройки" -> renderSettings()
            "Помощь" -> renderHelp()
            else -> renderAbout()
        }
        // Refresh the selected state of the bottom navigation.
        val nav = root.getChildAt(root.childCount - 1) as? LinearLayout ?: return
        for (i in 0 until nav.childCount) {
            val button = nav.getChildAt(i) as? MaterialButton ?: continue
            val tab = listOf("Главная", "Настройки", "Помощь", "О приложении")[i]
            button.backgroundTintList = ColorStateList.valueOf(if (tab == currentTab) purple else panel)
        }
    }

    private fun renderHome() {
        section("СОСТОЯНИЕ ПОМОЩНИКА") {
            status = label(AppState.status, 15f, textMain, true)
            addView(status)
            addView(label(if (AppState.running) "● Наблюдение активно" else "○ Ожидание запуска", 12f,
                if (AppState.running) 0xFF70E6A2.toInt() else textMuted).apply {
                setPadding(0, dp(8), 0, 0)
            })
        }
        section("ТЕКУЩИЙ ПРОГРЕСС") {
            stats = label("", 16f, textMain, true)
            addView(stats)
            addView(label("Подсказки появляются только после распознанной пары.", 12f, textMuted))
        }
        section("БЫСТРЫЙ ЗАПУСК") {
            addView(actionButton("НАЧАТЬ ЗАПОМИНАНИЕ", 0xFF7C3AED.toInt()) {
                if (AppState.latestFrame == null) {
                    AppState.log("Сначала разреши захват экрана")
                    requestScreenCapture()
                } else if (!Settings.canDrawOverlays(this@MainActivity)) {
                    AppState.log("Разреши отображение поверх других приложений")
                    enableOverlay()
                } else {
                    startService(Intent(this@MainActivity, OverlayService::class.java))
                    solver.start()
                    refreshStats()
                }
            })
            addView(actionButton("ОСТАНОВИТЬ", 0xFF9F315A.toInt()) {
                solver.stop()
                refreshStats()
            })
        }
        section("ПОСЛЕДНИЕ СОБЫТИЯ") {
            log = label(AppState.status, 12f, textMuted)
            log.maxLines = 7
            addView(log)
            addView(actionButton("ОТКРЫТЬ НАСТРОЙКИ", panelAlt) {
                currentTab = "Настройки"; renderTab()
            })
        }
    }

    private fun renderSettings() {
        section("РАЗРЕШЕНИЯ") {
            addView(label("Для работы помощника нужны два системных разрешения.", 13f, textMuted))
            addView(actionButton("1. РАЗРЕШИТЬ ЗАХВАТ ЭКРАНА", purple) { requestScreenCapture() })
            addView(actionButton("2. ПОКАЗ ПОВЕРХ ИГРЫ", panelAlt) { enableOverlay() })
            addView(label("Android покажет системные окна подтверждения. Это нормально.", 11f, textMuted))
        }
        section("РАБОТА ПОДСКАЗОК") {
            addView(label("• Приложение только наблюдает за экраном.\n• Оно не нажимает карточки за тебя.\n• Зелёная рамка появляется после найденной пары.\n• При остановке подсказки очищаются.", 13f, textMain))
        }
        section("СБРОС И СОСТОЯНИЕ") {
            addView(actionButton("ОСТАНОВИТЬ И ОЧИСТИТЬ ПОДСКАЗКИ", 0xFF9F315A.toInt()) {
                solver.stop()
                AppState.markers = emptyList()
                AppState.log("Подсказки очищены. Можно начать заново.")
                refreshStats()
            })
        }
    }

    private fun renderHelp() {
        section("КАК НАЧАТЬ") {
            addView(label("01  Подключи захват экрана", 15f, textMain, true))
            addView(label("Нажми кнопку разрешения и подтверди системный запрос Android.", 12f, textMuted))
            addView(label("02  Разреши отображение поверх игры", 15f, textMain, true))
            addView(label("Это нужно, чтобы рисовать рамки точно поверх карточек.", 12f, textMuted))
            addView(label("03  Запусти наблюдение", 15f, textMain, true))
            addView(label("Вернись в My Singing Monsters и открывай карточки самостоятельно.", 12f, textMuted))
            addView(label("04  Собирай пары", 15f, textMain, true))
            addView(label("Когда помощник распознает совпадение, он отметит обе карточки зелёной рамкой.", 12f, textMuted))
        }
        section("ВАЖНО") {
            addView(label("Помощник не играет вместо тебя и не отправляет нажатия. Если распознавание ошибается, останови наблюдение и запусти его снова.", 13f, textMain))
        }
    }

    private fun renderAbout() {
        section("MSM MEMORY ASSISTANT") {
            addView(label("Версия 1.0.0", 14f, purple, true))
            addView(label("Пассивный помощник для запоминания карточек в мини-игре «Перевёртыш» My Singing Monsters.", 13f, textMain))
        }
        section("ПРИНЦИП РАБОТЫ") {
            addView(label("Распознаёт игровое поле, запоминает открытые карточки и показывает найденные совпадения. Все игровые действия остаются за игроком.", 13f, textMuted))
        }
    }

    private fun section(title: String, body: LinearLayout.() -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = rounded(panel, 18)
        }
        card.addView(label(title, 11f, purple, true).apply { setPadding(0, 0, 0, dp(10)) })
        card.body()
        content.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(3), 0, dp(3))
        }

    private fun actionButton(value: String, color: Int, action: () -> Unit) =
        MaterialButton(this).apply {
            text = value
            textSize = 12f
            isAllCaps = false
            cornerRadius = dp(14)
            insetTop = dp(2)
            insetBottom = dp(2)
            setTextColor(textMain)
            backgroundTintList = ColorStateList.valueOf(color)
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply {
                topMargin = dp(6); bottomMargin = dp(3)
            }
        }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radius).toFloat()
        setColor(color)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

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
            AppState.log("Захват экрана подключается")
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
        AppState.log("Отображение поверх игры разрешено")
    }

    private fun refreshStats() {
        if (::stats.isInitialized) {
            stats.text = "УРОВЕНЬ  ${AppState.level}/9     •     ПАРЫ  ${AppState.pairsFound}\nПоле: ${AppState.cardsDetected} карточек • Запомнено: ${AppState.cardsRemembered}\nОсталось без пары: ${AppState.cardsLeft}\n${AppState.lastPairDescription}"
        }
    }

    override fun onResume() {
        super.onResume()
        window.decorView.postDelayed(object : Runnable {
            override fun run() {
                if (!isFinishing) {
                    refreshStats()
                    if (AppState.running) statusRefresh()
                    window.decorView.postDelayed(this, 1000)
                }
            }
        }, 1000)
    }

    private fun statusRefresh() {
        if (::status.isInitialized) status.text = AppState.status
    }

    override fun onDestroy() {
        AppState.unsubscribe(logListener)
        super.onDestroy()
    }
}
