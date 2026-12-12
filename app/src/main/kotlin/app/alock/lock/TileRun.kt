package app.alock.lock

import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 타일로 끄는 순서가 폰에 시키는 일. 타일 이름 같은 글은 주고받지 않는다. */
interface TileScreen {

    /** 서비스가 연결된 때부터 화면이 꺼진 횟수. 줄어들지 않는다. */
    val screenOffCount: StateFlow<Int>

    /** 가림막을 띄운다. 못 띄우면 false. */
    suspend fun showCover(): Boolean

    /** 띄운 가림막이 화면에 그려질 때까지 기다린다. */
    suspend fun awaitCoverDrawn()

    /** 가림막을 걷는다. 안 띄웠거나 이미 걷었어도, 서비스가 끊긴 뒤에도 부른다. */
    suspend fun hideCover()

    /** 빠른 설정 패널을 연다. 시스템이 받지 않으면 false. */
    fun openPanel(): Boolean

    /** 패널을 닫는다. 안 열었거나 이미 닫았어도, 서비스가 끊긴 뒤에도, [findTile] 이 도는 중에도 부른다. */
    fun closePanel()

    /** 빠른 설정이 시스템 UI 창에 남아 있는지. */
    fun isPanelOpen(): Boolean

    /** 지금 보이는 빠른 설정에서 잠금 타일을 한 번 찾는다. 없거나 누를 수 없으면 null. */
    fun findTile(): LockTile?
}

fun interface LockTile {

    /** 한 번 누른다. 시스템이 받지 않으면 false. */
    fun press(): Boolean
}

/** 타일 실행이 끝난 뒤에 할 일. */
enum class TileNext {

    /** 화면이 꺼졌다. */
    DONE,

    /** 준비됨이면 두 번 터치, 아니면 실패 종류 없이 안내 화면. */
    FALL_BACK,

    /** 두 번 터치로 넘기지 않고 `확인 실패` 안내 화면. */
    CHECK_FAILED,
}

/** 로그의 결과 이름은 소문자로 바꾼 것. */
enum class TileEnd(val next: TileNext) {
    SCREEN_OFF(TileNext.DONE),
    PANEL_FAILED(TileNext.FALL_BACK),
    NOT_FOUND(TileNext.FALL_BACK),
    CLICK_REFUSED(TileNext.FALL_BACK),
    NOT_OFF(TileNext.FALL_BACK),
    NO_SERVICE(TileNext.CHECK_FAILED),
    ABORTED(TileNext.CHECK_FAILED),
}

sealed interface TileResult {

    /** 타일 대상이 아니라 아무것도 하지 않았다. 할 일은 [TileNext.FALL_BACK] 과 같다. */
    data object NotTarget : TileResult

    /** 앞의 실행이 끝나지 않아 무시했다. */
    data object Busy : TileResult

    /**
     * 끝까지 돌았다. 거치지 않은 단계의 값은 null. [covered] 는 가림막을 띄웠는지.
     * [coverMs] 는 가림막을 띄우기 시작해 그려질 때까지, [findMs] 는 패널을 연 뒤 타일을 찾을 때까지, [offMs] 는 누르기부터.
     * [error] 는 [TileEnd.ABORTED] 로 끝낸 처리 안 된 예외. 여기서 로그를 쓰지 않으므로 부른 쪽이 남긴다.
     */
    data class Ended(
        val end: TileEnd,
        val covered: Boolean = false,
        val connectMs: Long? = null,
        val coverMs: Long? = null,
        val findMs: Long? = null,
        val offMs: Long? = null,
        val error: Exception? = null,
    ) : TileResult
}

/** [manufacturer] 는 Build.MANUFACTURER, [hasLabel] 은 시스템 UI 에서 잠금 타일 이름을 읽었는지. */
fun isTileTarget(manufacturer: String, sdk: Int, accessibilityOn: Boolean, hasLabel: Boolean): Boolean =
    manufacturer.equals("Unihertz", ignoreCase = true) && sdk >= 31 && accessibilityOn && hasLabel

/** 제조사 잠금 타일로 화면을 끄는 순서. 앱에 하나만 둔다. [service] 는 연결되기 전에 null 이다. */
class TileRun(
    private val service: StateFlow<TileScreen?>,
    private val time: TimeSource = TimeSource.Monotonic,
) {
    private val running = AtomicBoolean(false)

    /** 타일 찾기가 스레드를 막는 동안에도 가림막을 걷어야 하므로 스레드가 둘 이상인 디스패처에서 부른다. */
    suspend fun run(target: Boolean): TileResult {
        if (!running.compareAndSet(false, true)) return TileResult.Busy
        try {
            return if (target) turnOff() else TileResult.NotTarget
        } finally {
            running.set(false)
        }
    }

    private suspend fun turnOff(): TileResult.Ended {
        val start = time.markNow()
        val screen = withTimeoutOrNull(CONNECT_LIMIT_MS) { service.filterNotNull().first() }
            ?: return TileResult.Ended(TileEnd.NO_SERVICE)
        val steps = Steps(time.markNow())
        val connectMs = start.ms()
        var error: Exception? = null
        val end = try {
            underCover(screen, steps)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
            TileEnd.ABORTED
        }
        val offMs = steps.pressedAt?.let { pressed -> steps.offAt?.minus(pressed) }
        return TileResult.Ended(end, steps.covered, connectMs, steps.coverMs, steps.findMs, offMs, error)
    }

    /** 서비스가 연결된 [start] 부터 단계마다 남기는 값. 끝이 다른 코루틴에서 정해져도 그때까지의 값이 남는다. */
    private class Steps(val start: TimeMark) {
        var covered = false
        var coverMs: Long? = null
        var findMs: Long? = null
        var pressedAt: Long? = null
        var offAt: Long? = null
    }

    /** 가림막을 띄우고 끝이 정해지면 걷는다. 걷은 뒤에도 스레드를 막고 있는 찾기가 끝나야 돌아온다. */
    private suspend fun underCover(screen: TileScreen, steps: Steps): TileEnd = coroutineScope {
        val offBefore = screen.screenOffCount.value
        var end = TileEnd.ABORTED
        try {
            steps.covered = screen.showCover()
            val off = launch {
                screen.screenOffCount.first { it > offBefore }
                steps.offAt = steps.start.ms()
            }
            val lost = launch { service.first { it !== screen } }
            val work = async { pressAndClose(screen, steps, offBefore) }
            withTimeoutOrNull(COVER_LIMIT_MS) {
                select {
                    off.onJoin { TileEnd.SCREEN_OFF }
                    lost.onJoin { TileEnd.ABORTED }
                    work.onAwait { it }
                }
            }?.let { end = it }
        } finally {
            coroutineContext.cancelChildren()
            withContext(NonCancellable) {
                try {
                    if (end == TileEnd.ABORTED) screen.closePanel()
                } finally {
                    screen.hideCover()
                }
            }
        }
        end
    }

    /** 두 번 터치로 넘길 끝이면 패널이 사라질 때까지 [CLOSE_LIMIT_MS] 안에서 기다린다. */
    private suspend fun pressAndClose(screen: TileScreen, steps: Steps, offBefore: Int): TileEnd {
        val end = pressTile(screen, steps, offBefore)
        if (end.next == TileNext.FALL_BACK) {
            screen.closePanel()
            val closing = time.markNow()
            while (closing.ms() < CLOSE_LIMIT_MS && screen.isPanelOpen()) delay(POLL_MS)
        }
        return end
    }

    private suspend fun pressTile(screen: TileScreen, steps: Steps, offBefore: Int): TileEnd {
        if (steps.covered) {
            withTimeoutOrNull(DRAW_LIMIT_MS) {
                screen.awaitCoverDrawn()
                steps.coverMs = steps.start.ms()
            }
        }
        if (!screen.openPanel()) return TileEnd.PANEL_FAILED
        val opened = time.markNow()
        val tile = findTile(screen, opened) ?: return TileEnd.NOT_FOUND
        steps.findMs = opened.ms()
        // 찾기가 스레드를 막는 동안 실행이 끝났거나 화면이 꺼졌을 수 있다
        currentCoroutineContext().ensureActive()
        if (screen.screenOffCount.value > offBefore) return TileEnd.SCREEN_OFF
        steps.pressedAt = steps.start.ms()
        if (!tile.press()) return TileEnd.CLICK_REFUSED
        // 꺼지면 underCover 가 이 기다림을 끊는다
        delay(OFF_LIMIT_MS)
        return TileEnd.NOT_OFF
    }

    private suspend fun findTile(screen: TileScreen, opened: TimeMark): LockTile? {
        while (opened.ms() < FIND_LIMIT_MS) {
            screen.findTile()?.let { return it }
            delay(POLL_MS)
        }
        return null
    }

    private fun TimeMark.ms(): Long = elapsedNow().inWholeMilliseconds

    private companion object {
        const val CONNECT_LIMIT_MS = 2000L

        /** 가림막을 띄운 뒤 무조건 걷을 때까지. 아래 네 상한을 더한 2.8초보다 길다. */
        const val COVER_LIMIT_MS = 3000L

        const val DRAW_LIMIT_MS = 300L
        const val FIND_LIMIT_MS = 1000L
        const val OFF_LIMIT_MS = 1000L
        const val CLOSE_LIMIT_MS = 500L

        /** 찾기 한 번이 Titan 2 에서 이미 약 150ms 라 사이는 짧게 둔다. */
        const val POLL_MS = 10L
    }
}
