package com.msm.memorysolver.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AccessibilityAutomationService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onServiceConnected() { instance = this }
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    fun tap(x: Float, y: Float, durationMs: Long = 70): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, durationMs.coerceAtLeast(40))).build()
        return dispatchGesture(gesture, null, null)
    }

    companion object {
        @Volatile private var instance: AccessibilityAutomationService? = null
        fun isConnected() = instance != null
        fun tapScreen(x: Float, y: Float): Boolean = instance?.tap(x, y) ?: false
    }
}
