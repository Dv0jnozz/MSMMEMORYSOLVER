package com.msm.memorysolver.overlay

import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import com.msm.memorysolver.AppState
import com.msm.memorysolver.solver.MemorySolver

class OverlayService : Service() {
    private var window: WindowManager?=null
    private var panel: TextView?=null
    private val solver=MemorySolver()
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(panel!=null) return START_STICKY
        window=getSystemService(WINDOW_SERVICE) as WindowManager
        panel=TextView(this).apply { text="MSM · READY\nНажми для старта"; setTextColor(0xFFFFFFFF.toInt()); textSize=12f; setPadding(18,12,18,12); setBackgroundColor(0xDD6B21A8.toInt()); setOnClickListener { if(AppState.running) solver.stop() else solver.start(); updateText() } }
        val type=if(Build.VERSION.SDK_INT>=26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val params=WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.WRAP_CONTENT,type,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT).apply { gravity=Gravity.TOP or Gravity.END; x=16; y=120 }
        window?.addView(panel,params); updateText(); return START_STICKY
    }
    private fun updateText(){ panel?.text=if(AppState.running) "MSM · RUNNING\nНажми: стоп" else "MSM · READY\nНажми: старт"; panel?.postDelayed({ if(panel!=null) updateText() },1000) }
    override fun onDestroy(){ try{window?.removeView(panel)}catch(_:Exception){}; panel=null; super.onDestroy() }
    override fun onBind(intent:Intent?):IBinder?=null
}
