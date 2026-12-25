package com.msm.memorysolver

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.msm.memorysolver.automation.AccessibilityAutomationService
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
    private val logListener: (String) -> Unit = { message -> runOnUiThread { status.text = message; log.append("\n$message") } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        solver = MemorySolver()
        OpenCVLoader.initLocal()
        buildUi()
        AppState.subscribe(logListener)
        refreshStats()
        findViewById<MaterialButton>(R.id.captureButton).setOnClickListener { requestScreenCapture() }
        findViewById<MaterialButton>(R.id.accessButton).setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        findViewById<MaterialButton>(R.id.overlayButton).setOnClickListener { enableOverlay() }
        start.setOnClickListener {
            if (AppState.latestFrame == null) { status.text="Сначала разрешите захват экрана"; requestScreenCapture() }
            else if (!AccessibilityAutomationService.isConnected()) { status.text="Включите MSM Memory Solver в специальных возможностях"; startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            else solver.start()
        }
        stop.setOnClickListener { solver.stop() }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(22,28,22,18); setBackgroundColor(0xFF100B1D.toInt()) }
        val title = TextView(this).apply { text="MSM MEMORY SOLVER"; textSize=24f; setTextColor(0xFFF0ABFC.toInt()); gravity=Gravity.CENTER; typeface=android.graphics.Typeface.DEFAULT_BOLD }
        root.addView(title, LinearLayout.LayoutParams(-1,60))
        val subtitle=TextView(this).apply { text="Автоматический помощник для игры «Перевёртыш»"; textSize=13f; setTextColor(0xFFB9A8C9.toInt()); gravity=Gravity.CENTER }
        root.addView(subtitle)
        status=TextView(this).apply { text=AppState.status; textSize=15f; setTextColor(0xFFFFFFFF.toInt()); setPadding(14,18,14,18) }
        root.addView(status)
        stats=TextView(this).apply { setTextColor(0xFFE9D5FF.toInt()); textSize=16f; setPadding(14,8,14,18) }
        root.addView(stats)
        val capture=button("1 · Разрешить захват экрана"); capture.id=R.id.captureButton; root.addView(capture,lp())
        val access=button("2 · Включить управление касаниями"); access.id=R.id.accessButton; root.addView(access,lp())
        val overlay=button("Плавающая панель (необязательно)"); overlay.id=R.id.overlayButton; root.addView(overlay,lp())
        start=button("НАЧАТЬ АВТОПРОХОЖДЕНИЕ").apply { setBackgroundColor(0xFF7E22CE.toInt()) }; root.addView(start,lp(58))
        stop=button("ОСТАНОВИТЬ").apply { setBackgroundColor(0xFF9F1239.toInt()) }; root.addView(stop,lp(52))
        val speedLabel=TextView(this).apply { text="Задержка между действиями (мс): 550"; setTextColor(0xFFE9D5FF.toInt()); setPadding(0,14,0,0) }; root.addView(speedLabel)
        val seek=SeekBar(this).apply { max=1750; progress=300 }; root.addView(seek)
        seek.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s:SeekBar?,p:Int,u:Boolean) { AppState.tapDelayMs=(250+p).toLong(); speedLabel.text="Задержка между действиями (мс): ${AppState.tapDelayMs}" }
            override fun onStartTrackingTouch(s:SeekBar?) {}; override fun onStopTrackingTouch(s:SeekBar?) {}
        })
        val journalTitle=TextView(this).apply { text="ЖУРНАЛ БОТА"; setTextColor(0xFFF0ABFC.toInt()); textSize=13f; setPadding(0,18,0,6) }; root.addView(journalTitle)
        log=TextView(this).apply { text=AppState.status; setTextColor(0xFFB9A8C9.toInt()); textSize=12f; setPadding(12,10,12,10); setBackgroundColor(0xFF21152F.toInt()) }
        val scroll=ScrollView(this).apply { addView(log) }; root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root)
    }
    private fun button(text:String)=MaterialButton(this).apply { this.text=text; textSize=13f; setTextColor(0xFFFFFFFF.toInt()); cornerRadius=18 }
    private fun lp(h:Int=48)=LinearLayout.LayoutParams(-1,h).apply { bottomMargin=7 }

    private fun requestScreenCapture() {
        val manager=getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(),requestCapture)
    }
    @Deprecated("Deprecated in Android API but still supported")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==requestCapture && resultCode==Activity.RESULT_OK && data!=null) {
            val service=Intent(this,ScreenCaptureService::class.java).putExtra(ScreenCaptureService.EXTRA_RESULT_CODE,resultCode).putExtra(ScreenCaptureService.EXTRA_DATA,data)
            ContextCompat.startForegroundService(this,service)
        } else if(requestCode==requestCapture) AppState.log("Разрешение на захват отклонено")
    }
    private fun enableOverlay() {
        if(!Settings.canDrawOverlays(this)) { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))); return }
        startService(Intent(this,OverlayService::class.java))
    }
    private fun refreshStats() { stats.text="Уровень: ${AppState.level}/9     Найдено пар: ${AppState.pairsFound}\nОсталось карточек: ${AppState.cardsLeft}\nAccessibility: ${if(AccessibilityAutomationService.isConnected()) "подключён" else "не подключён"}" }
    override fun onResume() { super.onResume(); window.decorView.postDelayed(object:Runnable { override fun run(){ if(!isFinishing){ refreshStats(); window.decorView.postDelayed(this,800) } } },800) }
    override fun onDestroy() { AppState.unsubscribe(logListener); super.onDestroy() }
}
