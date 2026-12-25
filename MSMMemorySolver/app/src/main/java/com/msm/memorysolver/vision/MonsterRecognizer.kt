package com.msm.memorysolver.vision

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import kotlin.math.max

/** Perceptual card signature: HSV histogram plus a normalized grayscale thumbnail. */
class MonsterRecognizer {
    data class Signature(val histogram: Mat, val thumbnail: Mat) {
        fun release() { histogram.release(); thumbnail.release() }
    }

    fun signature(frame: Bitmap, bounds: Rect): Signature? {
        if (bounds.width < 8 || bounds.height < 8) return null
        val full = Mat(); Utils.bitmapToMat(frame, full)
        val x = (bounds.x + bounds.width*0.16).toInt().coerceIn(0, full.cols()-1)
        val y = (bounds.y + bounds.height*0.16).toInt().coerceIn(0, full.rows()-1)
        val w = (bounds.width*0.68).toInt().coerceAtLeast(1).coerceAtMost(full.cols()-x)
        val h = (bounds.height*0.68).toInt().coerceAtLeast(1).coerceAtMost(full.rows()-y)
        val crop = full.submat(Rect(x,y,w,h)); val hsv = Mat(); Imgproc.cvtColor(crop, hsv, Imgproc.COLOR_RGBA2RGB); Imgproc.cvtColor(hsv, hsv, Imgproc.COLOR_RGB2HSV)
        val hist = Mat(); Imgproc.calcHist(listOf(hsv), MatOfInt(0,1), Mat(), hist, MatOfInt(24,16), MatOfFloat(0f,180f,0f,256f)); Core.normalize(hist,hist,1.0,0.0,Core.NORM_L1)
        val gray = Mat(); Imgproc.cvtColor(crop, gray, Imgproc.COLOR_RGBA2GRAY); Imgproc.resize(gray,gray,Size(32.0,32.0)); Imgproc.GaussianBlur(gray,gray,Size(3.0,3.0),0.0)
        full.release(); crop.release(); hsv.release()
        return Signature(hist, gray)
    }

    fun similar(a: Signature, b: Signature): Boolean {
        val histDistance = Imgproc.compareHist(a.histogram,b.histogram,Imgproc.HISTCMP_BHATTACHARYYA)
        val diff = Mat(); Core.absdiff(a.thumbnail,b.thumbnail,diff)
        val pixelDistance = Core.mean(diff).`val`[0] / 255.0
        diff.release()
        // Histogram handles mild animation/lighting changes; thumbnail prevents same-colour false matches.
        return histDistance < 0.19 && pixelDistance < 0.16
    }
}
