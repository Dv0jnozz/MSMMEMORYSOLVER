package com.msm.memorysolver

import android.graphics.Bitmap
import java.util.concurrent.CopyOnWriteArrayList

object AppState {
    @Volatile var latestFrame: Bitmap? = null
    private val frameLock = Any()
    fun publishFrame(frame: Bitmap) { synchronized(frameLock) { val old = latestFrame; latestFrame = frame; old?.recycle() } }
    fun frameSnapshot(): Bitmap? = synchronized(frameLock) { latestFrame?.copy(Bitmap.Config.ARGB_8888, false) }
    fun clearFrame() { synchronized(frameLock) { latestFrame?.recycle(); latestFrame = null } }
    @Volatile var running: Boolean = false
    @Volatile var level: Int = 1
    @Volatile var pairsFound: Int = 0
    @Volatile var cardsLeft: Int = 0
    @Volatile var tapDelayMs: Long = 550
    @Volatile var status: String = "Ожидание подключения"
    private val listeners = CopyOnWriteArrayList<(String) -> Unit>()
    fun log(message: String) {
        status = message
        listeners.forEach { it(message) }
    }
    fun subscribe(listener: (String) -> Unit) { listeners.add(listener) }
    fun unsubscribe(listener: (String) -> Unit) { listeners.remove(listener) }
}
