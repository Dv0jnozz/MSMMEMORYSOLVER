package com.msm.memorysolver.vision

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Color-independent card edge detector with a per-position face-down image baseline. */
class GameBoardDetector {
    data class Card(val index: Int, val center: Point, val bounds: Rect, var faceUp: Boolean = false)
    data class Board(val cards: List<Card>, val columns: Int, val rows: Int, val width: Int, val height: Int)
    private data class Slot(val center: Point, val bounds: Rect)

    private var cachedSlots: List<Slot> = emptyList()
    private var cachedColumns = 0
    private var cachedRows = 0
    private var cachedWidth = 0
    private var cachedHeight = 0
    private val faceDownReference = HashMap<Int, Mat>()
    private var invalidLayoutFrames = 0

    fun reset() {
        faceDownReference.values.forEach { it.release() }
        faceDownReference.clear()
        cachedSlots = emptyList()
        cachedColumns = 0
        cachedRows = 0
        cachedWidth = 0
        cachedHeight = 0
        invalidLayoutFrames = 0
    }

    fun detect(bitmap: Bitmap): Board? {
        val src = Mat()
        val gray = Mat()
        val edges = Mat()
        val closed = Mat()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0))
        val hierarchy = Mat()
        val contours = ArrayList<MatOfPoint>()
        try {
            Utils.bitmapToMat(bitmap, src)
            Imgproc.cvtColor(src, gray, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.GaussianBlur(gray, gray, Size(5.0, 5.0), 0.0)
            // Detect outer card borders from luminance edges, not purple fill.
            Imgproc.Canny(gray, edges, 35.0, 110.0)
            Imgproc.morphologyEx(edges, closed, Imgproc.MORPH_CLOSE, kernel)
            Imgproc.findContours(closed, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)

            val candidates = contours.mapNotNull { contour ->
                val r = Imgproc.boundingRect(contour)
                val rectArea = r.width.toDouble() * r.height
                val ratio = r.width.toDouble() / max(1, r.height)
                if (r.width < bitmap.width * 0.018 || r.height < bitmap.height * 0.030 ||
                    rectArea < bitmap.width * bitmap.height * 0.0007 ||
                    rectArea > bitmap.width * bitmap.height * 0.18 ||
                    ratio !in 0.38..2.5) return@mapNotNull null

                val curve = MatOfPoint2f(*contour.toArray())
                val approx = MatOfPoint2f()
                Imgproc.approxPolyDP(curve, approx, Imgproc.arcLength(curve, true) * 0.035, true)
                val points = approx.total()
                val contourArea = abs(Imgproc.contourArea(contour))
                curve.release()
                approx.release()
                if (points !in 4L..10L || contourArea / rectArea < 0.42) null else r
            }

            // Re-evaluate the layout continuously: later levels change card count,
            // dimensions and spacing even though the captured screen resolution stays fixed.
            val oldSlots = cachedSlots
            val oldColumns = cachedColumns
            val oldRows = cachedRows
            val oldWidth = cachedWidth
            val oldHeight = cachedHeight
            val hadLayout = oldSlots.size >= 4 && oldWidth == bitmap.width && oldHeight == bitmap.height
            val proposed = buildSlots(candidates, bitmap.width, bitmap.height)
            if (!proposed) {
                invalidLayoutFrames++
                // Never keep drawing or sampling the previous level indefinitely.
                // A few missed frames are tolerated, but a sustained layout change
                // invalidates all cached positions and their face-down references.
                if (invalidLayoutFrames >= 4) {
                    faceDownReference.values.forEach { it.release() }
                    faceDownReference.clear()
                    cachedSlots = emptyList()
                    cachedColumns = 0
                    cachedRows = 0
                    cachedWidth = 0
                    cachedHeight = 0
                    return null
                }
                cachedSlots = oldSlots
                cachedColumns = oldColumns
                cachedRows = oldRows
                cachedWidth = oldWidth
                cachedHeight = oldHeight
                if (!hadLayout) return null
            } else {
                invalidLayoutFrames = 0
                if (hadLayout && sameGeometry(oldSlots, cachedSlots)) {
                // Keep stable coordinates while contours jitter by a few pixels.
                cachedSlots = oldSlots
                cachedColumns = oldColumns
                cachedRows = oldRows
                } else if (hadLayout || oldSlots.isNotEmpty()) {
                    // A new count, resolution or materially different card geometry
                    // invalidates per-position face-down samples from the previous grid.
                    faceDownReference.values.forEach { it.release() }
                    faceDownReference.clear()
                }
            }
            if (cachedSlots.size < 4) return null

            val cards = cachedSlots.mapIndexed { index, slot ->
                val sample = sampleCard(src, slot.bounds)
                val baseline = faceDownReference[index]
                val faceUp = if (baseline == null) {
                    faceDownReference[index] = sample
                    false
                } else {
                    val difference = normalizedDifference(baseline, sample)
                    sample.release()
                    difference > 0.145
                }
                Card(index, slot.center, slot.bounds, faceUp)
            }
            return Board(cards, cachedColumns, cachedRows, bitmap.width, bitmap.height)
        } finally {
            contours.forEach { it.release() }
            hierarchy.release()
            src.release()
            gray.release()
            edges.release()
            closed.release()
            kernel.release()
        }
    }

    private fun sameGeometry(old: List<Slot>, fresh: List<Slot>): Boolean {
        if (old.size != fresh.size) return false
        if (old.isEmpty()) return false
        val reference = old.map { it.bounds.width }.sorted()[old.size / 2].toDouble()
        return old.indices.all { i ->
            val a = old[i].bounds
            val b = fresh[i].bounds
            abs(a.x - b.x) <= reference * 0.12 &&
                abs(a.y - b.y) <= reference * 0.12 &&
                abs(a.width - b.width) <= reference * 0.12 &&
                abs(a.height - b.height) <= reference * 0.12
        }
    }

    private fun sampleCard(source: Mat, bounds: Rect): Mat {
        val insetX = (bounds.width * 0.12).toInt()
        val insetY = (bounds.height * 0.12).toInt()
        val x = (bounds.x + insetX).coerceIn(0, source.cols() - 1)
        val y = (bounds.y + insetY).coerceIn(0, source.rows() - 1)
        val w = (bounds.width - insetX * 2).coerceAtLeast(1).coerceAtMost(source.cols() - x)
        val h = (bounds.height - insetY * 2).coerceAtLeast(1).coerceAtMost(source.rows() - y)
        val crop = source.submat(Rect(x, y, w, h))
        val resized = Mat()
        Imgproc.resize(crop, resized, Size(24.0, 24.0))
        crop.release()
        return resized
    }

    private fun normalizedDifference(a: Mat, b: Mat): Double {
        val diff = Mat()
        Core.absdiff(a, b, diff)
        val mean = Core.mean(diff)
        diff.release()
        return mean.`val`.take(3).average() / 255.0
    }

    private fun buildSlots(rects: List<Rect>, width: Int, height: Int): Boolean {
        if (rects.size < 4) return false
        // Find the strongest repeated width/height cluster; nested edges are collapsed.
        var bestCluster = emptyList<Rect>()
        for (seed in rects.sortedByDescending { it.width * it.height }) {
            val cluster = rects.filter { candidate ->
                abs(candidate.width - seed.width) <= seed.width * 0.30 &&
                    abs(candidate.height - seed.height) <= seed.height * 0.30
            }
            if (cluster.size > bestCluster.size) bestCluster = cluster
        }
        if (bestCluster.size < 4) return false

        val unique = ArrayList<Rect>()
        for (r in bestCluster.sortedByDescending { it.width * it.height }) {
            val duplicate = unique.any { kept ->
                val cx = r.x + r.width / 2.0
                val cy = r.y + r.height / 2.0
                val kx = kept.x + kept.width / 2.0
                val ky = kept.y + kept.height / 2.0
                val closeCenter = kotlin.math.hypot(cx - kx, cy - ky) < min(r.width, r.height) * 0.28
                val intersection = max(0, min(r.x + r.width, kept.x + kept.width) - max(r.x, kept.x)) *
                    max(0, min(r.y + r.height, kept.y + kept.height) - max(r.y, kept.y))
                val union = r.width * r.height + kept.width * kept.height - intersection
                closeCenter || (union > 0 && intersection.toDouble() / union > 0.62)
            }
            if (!duplicate) unique.add(r)
        }
        if (unique.size !in 4..40) return false

        val medianW = unique.map { it.width }.sorted()[unique.size / 2].toDouble()
        val medianH = unique.map { it.height }.sorted()[unique.size / 2].toDouble()
        val stable = unique.filter {
            abs(it.width - medianW) <= medianW * 0.32 &&
                abs(it.height - medianH) <= medianH * 0.32
        }
        if (stable.size < 4) return false

        val sorted = stable.sortedWith(compareBy<Rect> { it.y + it.height / 2 }.thenBy { it.x + it.width / 2 })
        // A genuine board is a repeated grid, not unrelated UI rectangles.
        val rowTolerance = medianH * 0.38
        val rows = ArrayList<MutableList<Rect>>()
        for (r in sorted) {
            val cy = r.y + r.height / 2.0
            val row = rows.minByOrNull { group -> abs(group.map { it.y + it.height / 2.0 }.average() - cy) }
            if (row == null || abs(row.map { it.y + it.height / 2.0 }.average() - cy) > rowTolerance) rows.add(mutableListOf(r))
            else row.add(r)
        }
        if (rows.size < 2 || rows.any { it.size < 2 }) return false
        val columnCount = rows.maxOf { it.size }
        if (rows.any { it.size != columnCount }) return false
        val referenceXs = rows.first().sortedBy { it.x }.map { it.x + it.width / 2.0 }
        if (rows.drop(1).any { row ->
            val xs = row.sortedBy { it.x }.map { it.x + it.width / 2.0 }
            xs.indices.any { i -> abs(xs[i] - referenceXs[i]) > medianW * 0.38 }
        }) return false
        val rowCenters = rows.map { it.map { r -> r.y + r.height / 2.0 }.average() }.sorted()
        if (rowCenters.zipWithNext().any { (x, y) -> y - x < medianH * 0.65 }) return false

        // Edge contours trace the perimeter; only a small margin is added.
        val gridRects = rows.flatMap { it.sortedBy { r -> r.x } }.sortedWith(compareBy<Rect> { it.y + it.height / 2 }.thenBy { it.x + it.width / 2 })
        cachedSlots = gridRects.map { r ->
            val padX = (r.width * 0.025).toInt()
            val padY = (r.height * 0.025).toInt()
            val left = (r.x - padX).coerceIn(0, width - 1)
            val top = (r.y - padY).coerceIn(0, height - 1)
            val right = (r.x + r.width + padX).coerceIn(left + 1, width)
            val bottom = (r.y + r.height + padY).coerceIn(top + 1, height)
            Slot(Point((left + right) / 2.0, (top + bottom) / 2.0), Rect(left, top, right - left, bottom - top))
        }
        cachedRows = rows.size
        cachedColumns = columnCount
        cachedWidth = width
        cachedHeight = height
        return true
    }
}
