package com.msm.memorysolver.vision

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import kotlin.math.min

/** Scale-normalized signature with tolerance for small shifts inside a card. */
class MonsterRecognizer {
    data class Signature(val histogram: Mat, val thumbnail: Mat) {
        fun release() { histogram.release(); thumbnail.release() }
    }

    fun signature(frame: Bitmap, bounds: Rect): Signature? {
        if (bounds.width < 8 || bounds.height < 8) return null
        val full = Mat()
        Utils.bitmapToMat(frame, full)
        val x = (bounds.x + bounds.width * 0.13).toInt().coerceIn(0, full.cols() - 1)
        val y = (bounds.y + bounds.height * 0.13).toInt().coerceIn(0, full.rows() - 1)
        val w = (bounds.width * 0.74).toInt().coerceAtLeast(1).coerceAtMost(full.cols() - x)
        val h = (bounds.height * 0.74).toInt().coerceAtLeast(1).coerceAtMost(full.rows() - y)
        val crop = full.submat(Rect(x, y, w, h))
        val rgb = Mat()
        val hsv = Mat()
        Imgproc.cvtColor(crop, rgb, Imgproc.COLOR_RGBA2RGB)
        Imgproc.cvtColor(rgb, hsv, Imgproc.COLOR_RGB2HSV)

        val hist = Mat()
        val channels = MatOfInt(0, 1)
        val bins = MatOfInt(24, 16)
        val ranges = MatOfFloat(0f, 180f, 0f, 256f)
        val mask = Mat()
        Imgproc.calcHist(listOf(hsv), channels, mask, hist, bins, ranges)
        mask.release()
        Core.normalize(hist, hist, 1.0, 0.0, Core.NORM_L1)

        val gray = Mat()
        Imgproc.cvtColor(crop, gray, Imgproc.COLOR_RGBA2GRAY)
        Imgproc.resize(gray, gray, Size(48.0, 48.0))
        Imgproc.GaussianBlur(gray, gray, Size(3.0, 3.0), 0.0)
        Imgproc.equalizeHist(gray, gray)

        full.release()
        crop.release()
        rgb.release()
        hsv.release()
        channels.release()
        bins.release()
        ranges.release()
        return Signature(hist, gray)
    }

    fun similar(a: Signature, b: Signature): Boolean {
        val histDistance = Imgproc.compareHist(a.histogram, b.histogram, Imgproc.HISTCMP_BHATTACHARYYA)
        val pixelDistance = alignedPixelDistance(a.thumbnail, b.thumbnail)
        // The same monster can be rendered with small crop/scale differences
        // after a card flip. Use a tolerant joint test rather than requiring two
        // unusually strict distances at once.
        return (histDistance < 0.34 && pixelDistance < 0.34) ||
            (histDistance < 0.23 && pixelDistance < 0.43)
    }

    private fun alignedPixelDistance(a: Mat, b: Mat): Double {
        if (a.rows() != b.rows() || a.cols() != b.cols()) return 1.0
        var best = Double.POSITIVE_INFINITY
        val maxShift = min(3, min(a.rows(), a.cols()) / 10)
        for (dy in -maxShift..maxShift) {
            for (dx in -maxShift..maxShift) {
                val ax = maxOf(0, dx)
                val ay = maxOf(0, dy)
                val bx = maxOf(0, -dx)
                val by = maxOf(0, -dy)
                val width = a.cols() - kotlin.math.abs(dx)
                val height = a.rows() - kotlin.math.abs(dy)
                if (width <= 0 || height <= 0) continue
                val left = a.submat(Rect(ax, ay, width, height))
                val right = b.submat(Rect(bx, by, width, height))
                val diff = Mat()
                Core.absdiff(left, right, diff)
                best = min(best, Core.mean(diff).`val`[0] / 255.0)
                left.release()
                right.release()
                diff.release()
            }
        }
        return best
    }
}
