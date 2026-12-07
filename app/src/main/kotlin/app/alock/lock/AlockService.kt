package app.alock.lock

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.content.Intent
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

class AlockService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    fun isInFront(packageName: String): Boolean =
        rootInActiveWindow?.packageName?.toString() == packageName

    /** 두 번 터치가 끝까지 들어가면 true, 취소되거나 시스템이 받지 않으면 false. */
    suspend fun doubleTap(x: Float, y: Float): Boolean = suspendCancellableCoroutine { result ->
        val point = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(StrokeDescription(point, 0, TAP_MS))
            .addStroke(StrokeDescription(point, TAP_INTERVAL_MS, TAP_MS))
            .build()
        val callback = object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) = result.resume(true)
            override fun onCancelled(gestureDescription: GestureDescription?) = result.resume(false)
        }
        if (!dispatchGesture(gesture, callback, null)) result.resume(false)
    }

    companion object {
        private const val TAP_MS = 50L
        private const val TAP_INTERVAL_MS = 150L

        /** 시스템이 연결한 서비스. 연결 전이거나 꺼져 있으면 null. */
        var instance: AlockService? = null
            private set
    }
}
