package app.alock.lock

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import app.alock.home.Bounds
import app.alock.home.HomeClassifier
import app.alock.home.HomeNode
import app.alock.log.HasRunLog
import app.alock.log.Level
import app.alock.log.newRunId
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine

internal fun defaultLauncher(packages: PackageManager): String? = packages
    .resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
    ?.activityInfo?.packageName

/** 화면 요소의 글자·설명은 읽지 않는다(Q4). */
class AlockService : AccessibilityService(), HomeScreen {

    private val offCount = MutableStateFlow(0)
    override val screenOffCount = offCount.asStateFlow()

    private val offReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = offCount.update { it + 1 }
    }

    private var receiving = false

    private val tilePanel = TilePanel(this, screenOffCount)

    override fun onServiceConnected() {
        if (!receiving) registerReceiver(offReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        receiving = true
        connection.value = this
        panelConnection.value = tilePanel
        (application as HasRunLog).log.write(Level.INFO, newRunId(), "service_connected")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    /** 끊길 때 onUnbind 와 onDestroy 에서 두 번 불려도 한 번만 정리한다. */
    private fun disconnect() {
        connection.compareAndSet(this, null)
        panelConnection.compareAndSet(tilePanel, null)
        tilePanel.removeCover()
        if (!receiving) return
        receiving = false
        unregisterReceiver(offReceiver)
        (application as HasRunLog).log.write(Level.INFO, newRunId(), "service_disconnected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    override fun read(): HomeRead? {
        val launcher = defaultLauncher(packageManager) ?: return null
        val root = rootInActiveWindow ?: return null
        if (root.packageName?.toString() != launcher || !root.refresh()) return null
        val home = root.toHomeNode()
        val (own, others) = windows.partition { it.id == root.windowId }
        if (own.isEmpty()) return null
        val otherBounds = others.map { window -> Rect().also(window::getBoundsInScreen).toBounds() }
        // 화면 크기를 따로 읽으면 회전 중에 요소 좌표와 어긋날 수 있어 런처 창의 자리를 쓴다
        return HomeRead(HomeClassifier.classify(home, otherBounds), home.bounds, resources.configuration.densityDpi)
    }

    /**
     * [AccessibilityNodeInfo.refresh] 한 요소에만 부른다. 움직이는 중에는 이벤트가 없어 시스템이 저장해 둔
     * 좌표가 그대로일 수 있고, 그러면 두 번 읽어 비교하는 것이 소용없다.
     * [HomeClassifier.isLeaf] 인 요소는 안에 요소가 많아 그 요소만 읽는다.
     */
    private fun AccessibilityNodeInfo.toHomeNode(): HomeNode {
        val bounds = Rect().also(::getBoundsInScreen).toBounds()
        val node = HomeNode(bounds, className?.toString(), viewIdResourceName, isClickable)
        if (HomeClassifier.isLeaf(node)) return node
        val children = mutableListOf<HomeNode>()
        var allChildrenRead = true
        for (index in 0 until childCount) {
            val child = getChild(index)
            if (child == null || !child.refresh()) {
                allChildrenRead = false
            } else if (child.isVisibleToUser) {
                children += child.toHomeNode()
            }
        }
        return node.copy(children = children, allChildrenRead = allChildrenRead)
    }

    private fun Rect.toBounds() = Bounds(left, top, right, bottom)

    override suspend fun doubleTap(x: Int, y: Int): Boolean = suspendCancellableCoroutine { result ->
        val point = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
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
        private const val TAP_MS = 30L
        private const val TAP_INTERVAL_MS = 100L

        private val connection = MutableStateFlow<AlockService?>(null)

        /** 시스템이 연결한 서비스. 연결 전이거나 꺼져 있으면 null. */
        val connected = connection.asStateFlow()

        private val panelConnection = MutableStateFlow<TilePanel?>(null)

        /** 앱에 하나만 있는 화면 끄기 순서. */
        val lockRun = LockRun(connected)

        /** 앱에 하나만 있는 타일로 끄는 순서. */
        val tileRun = TileRun(panelConnection)
    }
}
