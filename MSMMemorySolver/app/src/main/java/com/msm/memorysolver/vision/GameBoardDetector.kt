package com.msm.memorysolver.vision

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Finds purple card backs, then reconstructs missing grid slots (e.g. a face-up card). */
class GameBoardDetector {
    data class Card(val index: Int, val center: Point, val bounds: Rect, var faceUp: Boolean = false)
    data class Board(val cards: List<Card>, val columns: Int, val rows: Int, val width: Int, val height: Int)

    fun detect(bitmap: Bitmap): Board? {
        val src = Mat(); Utils.bitmapToMat(bitmap, src)
        val hsv = Mat(); Imgproc.cvtColor(src, hsv, Imgproc.COLOR_RGBA2RGB); Imgproc.cvtColor(hsv, hsv, Imgproc.COLOR_RGB2HSV)
        val mask = Mat(); Core.inRange(hsv, Scalar(125.0, 85.0, 60.0), Scalar(170.0, 255.0, 255.0), mask)
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0))
        Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_CLOSE, kernel)
        val contours = ArrayList<MatOfPoint>(); Imgproc.findContours(mask, contours, Mat(), Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        val candidates = contours.mapNotNull { c ->
            val r = Imgproc.boundingRect(c); val area = r.width * r.height
            val ratio = r.width.toDouble() / max(1, r.height)
            if (area > bitmap.width * bitmap.height * 0.0015 && area < bitmap.width * bitmap.height * 0.04 && ratio in 0.72..1.30) r else null
        }.sortedByDescending { it.width * it.height }
        val unique = ArrayList<Rect>()
        for (r in candidates) if (unique.none { abs(it.x-r.x) < r.width*0.35 && abs(it.y-r.y) < r.height*0.35 }) unique.add(r)
        if (unique.size < 2) { src.release(); hsv.release(); mask.release(); return null }
        val medianW = unique.map { it.width }.sorted()[unique.size/2].toDouble()
        val medianH = unique.map { it.height }.sorted()[unique.size/2].toDouble()
        val xs = cluster(unique.map { it.x + it.width/2.0 }, medianW*0.55)
        val ys = cluster(unique.map { it.y + it.height/2.0 }, medianH*0.55)
        if (xs.size < 2 || ys.size < 1) { src.release(); hsv.release(); mask.release(); return null }
        val spacingX = medianSpacing(xs); val spacingY = if (ys.size > 1) medianSpacing(ys) else medianH*1.2
        val minX = xs.first(); val maxX = xs.last(); val minY = ys.first(); val maxY = ys.last()
        val cols = ((maxX-minX)/spacingX).toInt()+1
        val rows = if (ys.size > 1) ((maxY-minY)/spacingY).toInt()+1 else 1
        if (cols !in 1..20 || rows !in 1..15 || cols*rows > 200) { src.release(); hsv.release(); mask.release(); return null }
        val grid = ArrayList<Card>()
        for (row in 0 until rows) for (col in 0 until cols) {
            val cx = minX + col*spacingX; val cy = minY + row*spacingY
            val rect = Rect((cx-medianW/2).toInt().coerceAtLeast(0), (cy-medianH/2).toInt().coerceAtLeast(0), medianW.toInt().coerceAtMost(bitmap.width), medianH.toInt().coerceAtMost(bitmap.height))
            if (rect.x+rect.width > bitmap.width || rect.y+rect.height > bitmap.height) continue
            val roi = mask.submat(rect); val purple = Core.countNonZero(roi).toDouble() / (rect.width*rect.height); roi.release()
            // The lattice itself is authoritative: include even a back partly obscured by effects.
            grid.add(Card(row*cols+col, Point(cx,cy), rect, purple < 0.20))
        }
        src.release(); hsv.release(); mask.release(); kernel.release()
        // Include reconstructed slots for face-up cards whose purple backs are hidden.
        return if (grid.size >= 4) Board(grid, cols, rows, bitmap.width, bitmap.height) else null
    }

    private fun cluster(values: List<Double>, tolerance: Double): List<Double> {
        val sorted = values.sorted(); val groups = ArrayList<MutableList<Double>>()
        sorted.forEach { v -> if (groups.isEmpty() || v-groups.last().average() > tolerance) groups.add(mutableListOf(v)) else groups.last().add(v) }
        return groups.map { it.average() }
    }
    private fun medianSpacing(values: List<Double>): Double {
        val d = values.zipWithNext { a,b -> b-a }.filter { it > 1.0 }.sorted()
        return if (d.isEmpty()) 100.0 else d[d.size/2]
    }
}
