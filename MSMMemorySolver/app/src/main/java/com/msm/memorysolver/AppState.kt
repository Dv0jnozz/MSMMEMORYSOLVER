package com.msm.memorysolver

import android.graphics.Bitmap
import android.graphics.RectF
import java.util.concurrent.CopyOnWriteArrayList

object AppState {
    data class CardMarker(val bounds: RectF, val color: Int, val label: String)

    @Volatile var latestFrame: Bitmap? = null
    @Volatile var frameWidth: Int = 0
    @Volatile var frameHeight: Int = 0
    @Volatile var markers: List<CardMarker> = emptyList()

    private val frameLock = Any()
    fun publishFrame(frame: Bitmap) {
        synchronized(frameLock) {
            val old = latestFrame
            latestFrame = frame
            frameWidth = frame.width
            frameHeight = frame.height
            old?.recycle()
        }
    }
    fun frameSnapshot(): Bitmap? = synchronized(frameLock) { latestFrame?.copy(Bitmap.Config.ARGB_8888, false) }
    fun clearFrame() {
        synchronized(frameLock) {
            latestFrame?.recycle()
            latestFrame = null
            frameWidth = 0
            frameHeight = 0
        }
    }

    @Volatile var running: Boolean = false
    @Volatile var boardDetected: Boolean = false
    @Volatile var level: Int = 1
    @Volatile var pairsFound: Int = 0
    @Volatile var cardsLeft: Int = 0
    @Volatile var cardsDetected: Int = 0
    @Volatile var cardsRemembered: Int = 0
    @Volatile var lastPairDescription: String = "Пока нет совпадений"
    @Volatile var status: String = "Ожидание подключения"

    private val listeners = CopyOnWriteArrayList<(String) -> Unit>()
    fun log(message: String) {
        status = message
        listeners.forEach { it(message) }
    }
    fun subscribe(listener: (String) -> Unit) { listeners.add(listener) }
    fun unsubscribe(listener: (String) -> Unit) { listeners.remove(listener) }
}
