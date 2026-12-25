package com.msm.memorysolver.vision

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Detects real card-back contours and locks their individual bounds for the round. */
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
        val hierarchy = Mat()
        val contours = ArrayList<MatOfPoint>()
        try {
            Utils.bitmapToMat(bitmap, src)
            Imgproc.cvtColor(src, hsv, Imgproc.COLOR_RGBA2RGB)
            Imgproc.cvtColor(hsv, hsv, Imgproc.COLOR_RGB2HSV)
            Core.inRange(hsv, Scalar(125.0, 85.0, 60.0), Scalar(170.0, 255.0, 255.0), mask)
            Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_CLOSE, kernel)
            Imgproc.findContours(mask, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)

            val candidates = contours.mapNotNull { contour ->
                val r = Imgproc.boundingRect(contour)
                val area = r.width * r.height
                val ratio = r.width.toDouble() / max(1, r.height)
                if (area > bitmap.width * bitmap.height * 0.0015 &&
                    area < bitmap.width * bitmap.height * 0.12 && ratio in 0.42..2.20) r else null
            }.sortedByDescending { it.width * it.height }

            val cachedValid = cachedSlots.isNotEmpty() &&
                cachedWidth == bitmap.width && cachedHeight == bitmap.height
            // Card rows are staggered/irregular in some levels. Keep each detected
            // card contour; never synthesize missing cells from a rectangular grid.
            if (!cachedValid && !buildSlots(candidates, bitmap.width, bitmap.height)) return null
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
            hierarchy.release()
            src.release()
            hsv.release()
            mask.release()
            kernel.release()
        }
    }

    private fun buildSlots(rects: List<Rect>, width: Int, height: Int): Boolean {
        if (rects.size < 4) return false

        // Use the dominant card size to reject isolated purple UI decorations.
        val areas = rects.map { it.width * it.height }.sorted()
        val medianArea = areas[areas.size / 2].toDouble()
        val medianW = rects.map { it.width }.sorted()[rects.size / 2].toDouble()
        val medianH = rects.map { it.height }.sorted()[rects.size / 2].toDouble()
        val sizeMatched = rects.filter {
            val area = it.width * it.height.toDouble()
            val ratio = it.width.toDouble() / max(1, it.height)
            area in (medianArea * 0.55)..(medianArea * 1.8) &&
                abs(it.width - medianW) <= medianW * 0.35 &&
                abs(it.height - medianH) <= medianH * 0.35 &&
                ratio in 0.42..2.20
        }
        if (sizeMatched.size < 4) return false

        // Suppress duplicate contours by center distance, retaining the largest.
        val unique = ArrayList<Rect>()
        for (r in sizeMatched.sortedByDescending { it.width * it.height }) {
            val cx = r.x + r.width / 2.0
            val cy = r.y + r.height / 2.0
            val duplicate = unique.any { kept ->
                val kx = kept.x + kept.width / 2.0
                val ky = kept.y + kept.height / 2.0
                val dx = cx - kx
                val dy = cy - ky
                kotlin.math.sqrt(dx * dx + dy * dy) < min(r.width, r.height) * 0.42
            }
            if (!duplicate) unique.add(r)
        }
        if (unique.size < 4 || unique.size > 40) return false

        // Stable ordering gives each physical position a stable index for the round.
        val sorted = unique.sortedWith(compareBy<Rect> { it.y + it.height / 2 }.thenBy { it.x + it.width / 2 })
        val rowTolerance = max(medianH, medianW) * 0.42
        val rowCenters = ArrayList<MutableList<Double>>()
        for (r in sorted) {
            val cy = r.y + r.height / 2.0
            val row = rowCenters.minByOrNull { abs(it.average() - cy) }
            if (row == null || abs(row.average() - cy) > rowTolerance) rowCenters.add(mutableListOf(cy))
            else row.add(cy)
        }

        cachedSlots = sorted.map { r ->
            // Purple card backs can have a slightly inset contour after masking.
            // Expand the detected rectangle so the overlay surrounds the whole card,
            // not only its inner colored area. Keep the expansion proportional in landscape too.
            val padX = (r.width * 0.14).toInt()
            val padY = (r.height * 0.14).toInt()
            val left = (r.x - padX).coerceIn(0, width - 1)
            val top = (r.y - padY).coerceIn(0, height - 1)
            val right = (r.x + r.width + padX).coerceIn(left + 1, width)
            val bottom = (r.y + r.height + padY).coerceIn(top + 1, height)
            Slot(Point(left + (right - left) / 2.0, top + (bottom - top) / 2.0),
                Rect(left, top, right - left, bottom - top))
        }
        cachedRows = rowCenters.size
        cachedColumns = (rowCenters.maxOfOrNull { row ->
            sorted.count { r -> abs((r.y + r.height / 2.0) - row.average()) <= rowTolerance }
        } ?: 0)
        cachedWidth = width
        cachedHeight = height
        return true
    }
}
