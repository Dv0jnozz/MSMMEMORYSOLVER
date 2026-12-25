package com.msm.memorysolver.solver

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.regex.Pattern

/** Reads the level counter at the top-center of the game screen. */
class RoundLevelReader {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    @Volatile private var processing = false
    private var lastScanAt = 0L
    private var candidateLevel: Int? = null
    private var candidateCount = 0
    private var reportedLevel: Int? = null
    private val levelPattern = Pattern.compile("([1-9])\\s*[/|\\\\-:]\\s*9")

    fun reset() {
        lastScanAt = 0L
        candidateLevel = null
        candidateCount = 0
        reportedLevel = null
    }

    fun scan(frame: Bitmap, onLevel: (Int) -> Unit) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (processing || now - lastScanAt < 900L) return
        lastScanAt = now

        // Use a wider upper-screen crop: the counter shifts slightly across devices/UI layouts.
        val left = (frame.width * 0.12f).toInt().coerceIn(0, frame.width - 1)
        val width = (frame.width * 0.76f).toInt().coerceAtLeast(1).coerceAtMost(frame.width - left)
        val height = (frame.height * 0.28f).toInt().coerceAtLeast(1).coerceAtMost(frame.height)
        val crop = try { Bitmap.createBitmap(frame, left, 0, width, height) } catch (_: Exception) { return }
        val inputBitmap = Bitmap.createScaledBitmap(crop, crop.width * 2, crop.height * 2, true)
        if (inputBitmap !== crop) crop.recycle()

        processing = true
        try {
            recognizer.process(InputImage.fromBitmap(inputBitmap, 0))
                .addOnSuccessListener { result ->
                    val matcher = levelPattern.matcher(result.text.replace('\n', ' '))
                    if (matcher.find()) {
                        val level = matcher.group(1)?.toIntOrNull() ?: return@addOnSuccessListener
                        if (candidateLevel == level) candidateCount++ else {
                            candidateLevel = level
                            candidateCount = 1
                        }
                        if (candidateCount >= 2 && reportedLevel != level) {
                            reportedLevel = level
                            onLevel(level)
                        }
                    }
                }
                .addOnCompleteListener {
                    inputBitmap.recycle()
                    processing = false
                }
        } catch (_: Exception) {
            inputBitmap.recycle()
            processing = false
        }
    }

    fun close() {
        recognizer.close()
    }
}
