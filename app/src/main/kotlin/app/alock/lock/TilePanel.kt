package app.alock.lock

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE
import android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.annotation.RequiresApi
import app.alock.log.HasRunLog
import app.alock.log.Level
import app.alock.log.newRunId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

private const val SYSTEM_UI = "com.android.systemui"

/** 시스템 UI 에서 잠금 타일 이름을 읽을 수 있는지. 이름은 이 파일 밖으로 내보내지 않는다. */
internal fun hasTileLabel(context: Context): Boolean = tileLabel(context) != null

/** 폰 언어로 된 잠금 타일 이름. 시스템 UI 에 그 글이 없으면 null. */
private fun tileLabel(context: Context): String? = try {
    val resources = context.createPackageContext(SYSTEM_UI, 0).resources
    // 다른 앱의 리소스라 이름으로만 찾을 수 있다
    val id = resources.getIdentifier("quick_settings_lock_screen_label", "string", SYSTEM_UI)
    // 빈 이름이면 설명이 빈 아무 노드와 같아진다
    if (id == 0) null else resources.getString(id).ifEmpty { null }
} catch (e: PackageManager.NameNotFoundException) {
    (context.applicationContext as HasRunLog).log
        .write(Level.WARN, newRunId(), "tile_label", "result" to "failed", "reason" to e.javaClass.simpleName)
    null
}

/**
 * 가림막과 빠른 설정 패널. 화면 요소의 설명은 여기서 타일 이름과 비교만 하고 넘기거나 남기지 않는다(Q4).
 * 서비스가 끊기면 [service] 가 [removeCover] 를 부른다.
 */
class TilePanel(
    private val service: AccessibilityService,
    override val screenOffCount: StateFlow<Int>,
) : TileScreen {

    private val windowManager get() = service.getSystemService(WindowManager::class.java)

    /** 메인 스레드에서만 읽고 쓴다. */
    private var cover: View? = null

    /** 마지막으로 띄운 가림막이 그려졌는지. */
    private var drawn = CompletableDeferred<Unit>()

    override suspend fun showCover(): Boolean = withContext(Dispatchers.Main.immediate) {
        val view = View(service).apply { setBackgroundColor(Color.BLACK) }
        try {
            windowManager.addView(view, coverParams())
        } catch (e: WindowManager.BadTokenException) {
            (service.application as HasRunLog).log
                .write(Level.WARN, newRunId(), "tile_cover", "result" to "failed", "reason" to e.javaClass.simpleName)
            return@withContext false
        }
        cover = view
        val committed = CompletableDeferred<Unit>()
        view.viewTreeObserver.registerFrameCommitCallback { committed.complete(Unit) }
        drawn = committed
        true
    }

    /** 상태 표시줄과 카메라 구멍까지 화면 전체를 덮는다. */
    private fun coverParams() = LayoutParams(
        LayoutParams.MATCH_PARENT,
        LayoutParams.MATCH_PARENT,
        LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or
            LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.OPAQUE,
    ).apply {
        layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        windowAnimations = 0
    }

    override suspend fun awaitCoverDrawn() = drawn.await()

    override suspend fun hideCover() = withContext(Dispatchers.Main.immediate) { removeCover() }

    /** 메인 스레드에서 부른다. */
    fun removeCover() {
        val view = cover ?: return
        cover = null
        windowManager.removeViewImmediate(view)
    }

    override fun openPanel(): Boolean = service.performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)

    @RequiresApi(Build.VERSION_CODES.S)
    override fun closePanel() {
        service.performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
    }

    override fun isPanelOpen(): Boolean = containers().any()

    override fun findTile(): LockTile? {
        val label = tileLabel(service) ?: return null
        val button = containers().firstNotNullOfOrNull { it.findButton(label) } ?: return null
        return LockTile { button.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
    }

    /** 지금 보이는 빠른 설정 묶음. 알림이 함께 들어 있는 창을 훑지 않으려고 id 로 바로 얻는다. */
    private fun containers(): Sequence<AccessibilityNodeInfo> = service.windows.asSequence()
        .filter { it.type == AccessibilityWindowInfo.TYPE_SYSTEM }
        .mapNotNull { it.rootOnly() }
        .filter { it.packageName?.toString() == SYSTEM_UI }
        .flatMap { it.findAccessibilityNodeInfosByViewId("$SYSTEM_UI:id/quick_settings_container") }

    /** 맨 위 노드 하나만 받는다. 그냥 `root` 는 아래 노드(알림 포함)를 미리 받아 온다. */
    private fun AccessibilityWindowInfo.rootOnly(): AccessibilityNodeInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) getRoot(0) else root

    /**
     * 안쪽에서 설명이 [label] 인 노드를 찾아 그 노드나 가장 가까운 누를 수 있는 부모를 준다.
     * [nearest] 는 여기까지 내려오며 지난 것 중 마지막 누를 수 있는 노드. 묶음 자신은 누르지 않는다.
     */
    private fun AccessibilityNodeInfo.findButton(
        label: String,
        nearest: AccessibilityNodeInfo? = null,
    ): AccessibilityNodeInfo? = (0 until childCount).firstNotNullOfOrNull { index ->
        val child = child(index) ?: return@firstNotNullOfOrNull null
        val button = if (child.isClickable) child else nearest
        if (child.contentDescription?.toString() == label) button else child.findButton(label, button)
    }

    /** 안쪽 노드를 함께 받아 오면 시스템에 묻는 횟수가 준다. */
    private fun AccessibilityNodeInfo.child(index: Int): AccessibilityNodeInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getChild(index, AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_DEPTH_FIRST)
        } else {
            getChild(index)
        }
}
