package com.msm.memorysolver.vision

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Detects the board once, then tracks every slot while cards turn face-up. */
class GameBoardDetector {
    data class Card(val index: Int, val center: Point, val bounds: Rect, var faceUp: Boolean = false)
    data class Board(val cards: List<Card>, val columns: Int, val rows: Int, val width: Int, val height: Int)

    private data class Slot(val center: Point, val bounds: Rect)
    private var cachedSlots: List<Slot> = emptyList()
    private var cachedColumns = 0
    private var cachedRows = 0
    private var cachedWidth = 0
    private var cachedHeight = 0

    fun reset() {
        cachedSlots = emptyList()
        cachedColumns = 0
        cachedRows = 0
        cachedWidth = 0
        cachedHeight = 0
    }

    fun detect(bitmap: Bitmap): Board? {
        val src = Mat()
        val hsv = Mat()
        val mask = Mat()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0))
        val contours = ArrayList<MatOfPoint>()
        try {
            Utils.bitmapToMat(bitmap, src)
            Imgproc.cvtColor(src, hsv, Imgproc.COLOR_RGBA2RGB)
            Imgproc.cvtColor(hsv, hsv, Imgproc.COLOR_RGB2HSV)
            Core.inRange(hsv, Scalar(125.0, 85.0, 60.0), Scalar(170.0, 255.0, 255.0), mask)
            Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_CLOSE, kernel)
            Imgproc.findContours(mask, contours, Mat(), Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)

            val candidates = contours.mapNotNull { contour ->
                val r = Imgproc.boundingRect(contour)
                val area = r.width * r.height
                val ratio = r.width.toDouble() / max(1, r.height)
                if (area > bitmap.width * bitmap.height * 0.0015 &&
                    area < bitmap.width * bitmap.height * 0.04 && ratio in 0.72..1.30) r else null
            }.sortedByDescending { it.width * it.height }

            val unique = ArrayList<Rect>()
            for (r in candidates) {
                if (unique.none { abs(it.x - r.x) < r.width * 0.35 && abs(it.y - r.y) < r.height * 0.35 }) unique.add(r)
            }

            val cachedValid = cachedSlots.isNotEmpty() &&
                cachedWidth == bitmap.width && cachedHeight == bitmap.height
            // Lock the board only once. Rebuilding from remaining purple backs
            // after cards turn face-up creates a new, often incorrect grid.
            if (!cachedValid) {
                if (!buildGrid(unique, bitmap.width, bitmap.height)) return null
            }
            if (cachedSlots.size < 4) return null

            val cards = cachedSlots.mapIndexed { index, slot ->
                val x = slot.bounds.x.coerceIn(0, mask.cols() - 1)
                val y = slot.bounds.y.coerceIn(0, mask.rows() - 1)
                val w = slot.bounds.width.coerceAtMost(mask.cols() - x).coerceAtLeast(1)
                val h = slot.bounds.height.coerceAtMost(mask.rows() - y).coerceAtLeast(1)
                val roi = mask.submat(Rect(x, y, w, h))
                val purpleRatio = Core.countNonZero(roi).toDouble() / (w * h)
                roi.release()
                Card(index, slot.center, slot.bounds, purpleRatio < 0.20)
            }
            return Board(cards, cachedColumns, cachedRows, bitmap.width, bitmap.height)
        } finally {
            contours.forEach { it.release() }
            src.release()
            hsv.release()
            mask.release()
            kernel.release()
        }
    }

    private fun layoutChanged(found: List<Rect>): Boolean {
        if (cachedSlots.isEmpty()) return true
        val tolerance = cachedSlots.map { it.bounds.width }.average() * 0.42
        val unmatched = found.count { r ->
            val cx = r.x + r.width / 2.0
            val cy = r.y + r.height / 2.0
            cachedSlots.none { slot ->
                val dx = slot.center.x - cx
                val dy = slot.center.y - cy
                kotlin.math.sqrt(dx * dx + dy * dy) <= tolerance
            }
        }
        return unmatched >= max(2, (found.size * 0.35).toInt())
    }

    private fun buildGrid(rects: List<Rect>, width: Int, height: Int): Boolean {
        // A real memory board contains several similarly sized card backs.
        // Tiny UI decorations or a few purple buttons must never become a board.
        if (rects.size < 6) return false
        val medianW = rects.map { it.width }.sorted()[rects.size / 2].toDouble()
        val medianH = rects.map { it.height }.sorted()[rects.size / 2].toDouble()
        val xs = cluster(rects.map { it.x + it.width / 2.0 }, medianW * 0.55)
        val ys = cluster(rects.map { it.y + it.height / 2.0 }, medianH * 0.55)
        if (xs.size < 2 || ys.size < 2) return false
        val spacingX = medianSpacing(xs)
        val spacingY = if (ys.size > 1) medianSpacing(ys) else medianH * 1.2
        val cols = ((xs.last() - xs.first()) / spacingX).toInt() + 1
        val rows = if (ys.size > 1) ((ys.last() - ys.first()) / spacingY).toInt() + 1 else 1
        if (cols !in 2..10 || rows !in 2..6 || cols * rows !in 6..30) return false

        // Reject irregular or sparse arrangements instead of inventing missing
        // card positions across the whole screen.
        val expected = cols * rows
        val occupancy = rects.size.toDouble() / expected.toDouble()
        if (occupancy !in 0.72..1.20) return false

        val spacingXError = xs.zipWithNext { a, b -> abs((b - a) - spacingX) }.maxOrNull() ?: 0.0
        val spacingYError = ys.zipWithNext { a, b -> abs((b - a) - spacingY) }.maxOrNull() ?: 0.0
        if (spacingXError > medianW * 0.42 || spacingYError > medianH * 0.42) return false

        val slots = ArrayList<Slot>()
        for (row in 0 until rows) for (col in 0 until cols) {
            val cx = xs.first() + col * spacingX
            val cy = ys.first() + row * spacingY
            val left = (cx - medianW / 2).toInt().coerceAtLeast(0)
            val top = (cy - medianH / 2).toInt().coerceAtLeast(0)
            val right = (left + medianW.toInt()).coerceAtMost(width)
            val bottom = (top + medianH.toInt()).coerceAtMost(height)
            if (right <= left || bottom <= top) continue
            slots.add(Slot(Point(cx, cy), Rect(left, top, right - left, bottom - top)))
        }
        if (slots.size != expected) return false
        cachedSlots = slots
        cachedColumns = cols
        cachedRows = rows
        cachedWidth = width
        cachedHeight = height
        return true
    }

    private fun cluster(values: List<Double>, tolerance: Double): List<Double> {
        val sorted = values.sorted()
        val groups = ArrayList<MutableList<Double>>()
        sorted.forEach { value ->
            if (groups.isEmpty() || value - groups.last().average() > tolerance) groups.add(mutableListOf(value))
            else groups.last().add(value)
        }
        return groups.map { it.average() }
    }

    private fun medianSpacing(values: List<Double>): Double {
        val distances = values.zipWithNext { a, b -> b - a }.filter { it > 1.0 }.sorted()
        return if (distances.isEmpty()) 100.0 else distances[distances.size / 2]
    }
}
