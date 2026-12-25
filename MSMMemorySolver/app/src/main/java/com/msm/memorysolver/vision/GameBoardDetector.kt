package com.msm.memorysolver.vision

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.max

/** Detects the board from card backs and caches its geometry while cards are face-up. */
class GameBoardDetector {
 data class Card(val index:Int,val center:Point,val bounds:Rect,var faceUp:Boolean=false)
 data class Board(val cards:List<Card>,val columns:Int,val rows:Int,val width:Int,val height:Int)
 private var cached:Board?=null

 fun detect(bitmap:Bitmap):Board? {
  val src=Mat(); Utils.bitmapToMat(bitmap,src)
  val hsv=Mat(); Imgproc.cvtColor(src,hsv,Imgproc.COLOR_RGBA2RGB); Imgproc.cvtColor(hsv,hsv,Imgproc.COLOR_RGB2HSV)
  val mask=Mat(); Core.inRange(hsv,Scalar(125.0,85.0,60.0),Scalar(170.0,255.0,255.0),mask)
  val kernel=Imgproc.getStructuringElement(Imgproc.MORPH_RECT,Size(3.0,3.0))
  Imgproc.morphologyEx(mask,mask,Imgproc.MORPH_CLOSE,kernel)
  val contours=ArrayList<MatOfPoint>()
  Imgproc.findContours(mask,contours,Mat(),Imgproc.RETR_EXTERNAL,Imgproc.CHAIN_APPROX_SIMPLE)
  val candidates=contours.mapNotNull { c ->
   val r=Imgproc.boundingRect(c); val area=r.width*r.height
   val ratio=r.width.toDouble()/max(1,r.height)
   if(area>bitmap.width*bitmap.height*0.0015 && area<bitmap.width*bitmap.height*0.04 && ratio in 0.72..1.30) r else null
  }.sortedByDescending { it.width*it.height }
  val unique=ArrayList<Rect>()
  for(r in candidates) if(unique.none { abs(it.x-r.x)<r.width*0.35 && abs(it.y-r.y)<r.height*0.35 }) unique.add(r)

  // With 0–2 backs visible, their coordinates cannot define a grid. Reuse the
  // last complete layout and classify each cached slot against the current frame.
  if(unique.size<3) {
   val result=fromCache(mask,bitmap.width,bitmap.height)
   src.release(); hsv.release(); mask.release(); kernel.release()
   return result
  }

  val medianW=unique.map { it.width }.sorted()[unique.size/2].toDouble()
  val medianH=unique.map { it.height }.sorted()[unique.size/2].toDouble()
  val xs=cluster(unique.map { it.x+it.width/2.0 },medianW*0.55)
  val ys=cluster(unique.map { it.y+it.height/2.0 },medianH*0.55)
  if(xs.size<2 || ys.size<1) {
   val result=fromCache(mask,bitmap.width,bitmap.height)
   src.release(); hsv.release(); mask.release(); kernel.release()
   return result
  }
  val spacingX=medianSpacing(xs)
  val spacingY=if(ys.size>1) medianSpacing(ys) else medianH*1.2
  val minX=xs.first(); val maxX=xs.last(); val minY=ys.first(); val maxY=ys.last()
  val cols=((maxX-minX)/spacingX).toInt()+1
  val rows=if(ys.size>1) ((maxY-minY)/spacingY).toInt()+1 else 1
  if(cols !in 2..20 || rows !in 1..15 || cols*rows>200) {
   val result=fromCache(mask,bitmap.width,bitmap.height)
   src.release(); hsv.release(); mask.release(); kernel.release()
   return result
  }
  val grid=ArrayList<Card>()
  for(row in 0 until rows) for(col in 0 until cols) {
   val cx=minX+col*spacingX; val cy=minY+row*spacingY
   val x=(cx-medianW/2).toInt().coerceAtLeast(0)
   val y=(cy-medianH/2).toInt().coerceAtLeast(0)
   val w=medianW.toInt().coerceAtMost(bitmap.width-x)
   val h=medianH.toInt().coerceAtMost(bitmap.height-y)
   if(w<=0 || h<=0) continue
   val rect=Rect(x,y,w,h)
   val roi=mask.submat(rect)
   val purple=Core.countNonZero(roi).toDouble()/(w*h)
   roi.release()
   grid.add(Card(row*cols+col,Point(cx,cy),rect,purple<0.20))
  }
  val result=if(grid.size>=4) Board(grid,cols,rows,bitmap.width,bitmap.height) else fromCache(mask,bitmap.width,bitmap.height)
  if(result!=null && grid.size>=4) cached=copyGeometry(result)
  src.release(); hsv.release(); mask.release(); kernel.release()
  return result
 }

 private fun fromCache(mask:Mat,width:Int,height:Int):Board? {
  val old=cached ?: return null
  if(old.width!=width || old.height!=height) return null
  val cards=old.cards.map { card ->
   val r=card.bounds
   if(r.x<0 || r.y<0 || r.x+r.width>width || r.y+r.height>height) card.copyCard(true)
   else {
    val roi=mask.submat(r)
    val purple=Core.countNonZero(roi).toDouble()/(r.width*r.height)
    roi.release()
    Card(card.index,Point(card.center.x,card.center.y),Rect(r.x,r.y,r.width,r.height),purple<0.20)
   }
  }
  return Board(cards,old.columns,old.rows,width,height)
 }
 private fun copyGeometry(board:Board)=Board(board.cards.map { Card(it.index,Point(it.center.x,it.center.y),Rect(it.bounds.x,it.bounds.y,it.bounds.width,it.bounds.height),it.faceUp) },board.columns,board.rows,board.width,board.height)
 private fun Card.copyCard(face:Boolean)=Card(index,Point(center.x,center.y),Rect(bounds.x,bounds.y,bounds.width,bounds.height),face)
 private fun cluster(values:List<Double>,tolerance:Double):List<Double> {
  val sorted=values.sorted(); val groups=ArrayList<MutableList<Double>>()
  sorted.forEach { v -> if(groups.isEmpty() || v-groups.last().average()>tolerance) groups.add(mutableListOf(v)) else groups.last().add(v) }
  return groups.map { it.average() }
 }
 private fun medianSpacing(values:List<Double>):Double {
  val d=values.zipWithNext { a,b -> b-a }.filter { it>1.0 }.sorted()
  return if(d.isEmpty()) 100.0 else d[d.size/2]
 }
}