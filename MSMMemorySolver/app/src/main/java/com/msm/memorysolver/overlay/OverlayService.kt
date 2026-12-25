package com.msm.memorysolver.overlay
import android.app.Service
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.msm.memorysolver.AppState
import com.msm.memorysolver.solver.MemorySolver

class OverlayService:Service() {
 private var window:WindowManager?=null
 private var panel:TextView?=null
 private var marker:TargetMarker?=null
 private val solver=MemorySolver()
 private val refresh=object:Runnable {
  override fun run() {
   marker?.invalidate()
   panel?.text=if(AppState.running) "MSM · ПОДСКАЗКА\nНажми: стоп" else "MSM · ГОТОВ\nНажми: старт"
   panel?.postDelayed(this,180)
  }
 }
 override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
  if(panel!=null) return START_STICKY
  window=getSystemService(WINDOW_SERVICE) as WindowManager
  val type=if(Build.VERSION.SDK_INT>=26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
  marker=TargetMarker()
  val markerParams=WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.MATCH_PARENT,type,
   WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT)
   .apply { gravity=Gravity.TOP or Gravity.START }
  window?.addView(marker,markerParams)
  panel=TextView(this).apply {
   text="MSM · ГОТОВ\nНажми: старт"; setTextColor(0xFFFFFFFF.toInt()); textSize=12f
   setPadding(18,12,18,12); setBackgroundColor(0xDD6B21A8.toInt())
   setOnClickListener { if(AppState.running) solver.stop() else solver.start() }
  }
  val panelParams=WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.WRAP_CONTENT,type,
   WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT)
   .apply { gravity=Gravity.TOP or Gravity.END; x=16; y=120 }
  window?.addView(panel,panelParams); panel?.post(refresh)
  return START_STICKY
 }
 private inner class TargetMarker:View(this@OverlayService) {
  private val ring=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xFFFFD740.toInt(); style=Paint.Style.STROKE; strokeWidth=7f }
  private val fill=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0x55FFD740; style=Paint.Style.FILL }
  private val label=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xFFFFFFFF.toInt(); textSize=34f; textAlign=Paint.Align.CENTER; setShadowLayer(5f,1f,2f,0xFF000000.toInt()) }
  override fun onDraw(canvas:Canvas) {
   super.onDraw(canvas)
   val x=AppState.targetX; val y=AppState.targetY
   if(AppState.running && x>=0f && y>=0f) {
    canvas.drawCircle(x,y,48f,fill); canvas.drawCircle(x,y,48f,ring)
    canvas.drawText("НАЖМИ",x,y-62f,label)
   }
  }
 }
 override fun onDestroy() {
  panel?.removeCallbacks(refresh)
  try { window?.removeView(panel) } catch(_:Exception) {}
  try { window?.removeView(marker) } catch(_:Exception) {}
  panel=null; marker=null; super.onDestroy()
 }
 override fun onBind(intent:Intent?):IBinder?=null
}