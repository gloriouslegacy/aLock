package app.alock.lock

import app.alock.home.EmptySpot
import app.alock.home.SpotResult
import app.alock.setup.FailKind
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

sealed interface RunResult {

    /** 준비됨이 아니라 아무것도 하지 않았다. */
    data object NotReady : RunResult

    /** 앞의 실행이 끝나지 않아 무시했다. */
    data object Busy : RunResult

    /**
     * 끝까지 돌았다. [fail] 이 null 이면 화면이 꺼졌다. 거치지 않은 단계의 값은 null.
     * [reason] 은 `확인 실패` 의 이유, [readMs] 는 홈 페이지가 처음 읽힌 뒤 터치 직전까지, [offMs] 는 터치 시작부터.
     */
    data class Ended(
        val fail: FailKind? = null,
        val reason: String? = null,
        val connectMs: Long? = null,
        val homeMs: Long? = null,
        val readMs: Long? = null,
        val offMs: Long? = null,
        val elements: Int? = null,
        val spot: SpotResult? = null,
    ) : RunResult
}

/** 자물쇠 아이콘을 눌렀을 때의 순서. 앱에 하나만 둔다. [service] 는 연결되기 전에 null 이다. */
class LockRun(
    private val service: StateFlow<HomeScreen?>,
    private val time: TimeSource = TimeSource.Monotonic,
) {
    private val running = AtomicBoolean(false)

    suspend fun run(ready: Boolean): RunResult {
        if (!running.compareAndSet(false, true)) return RunResult.Busy
        try {
            return if (ready) lock() else RunResult.NotReady
        } finally {
            running.set(false)
        }
    }

    private suspend fun lock(): RunResult.Ended {
        var steps = RunResult.Ended()
        fun checkFailed(reason: String) = steps.copy(fail = FailKind.CHECK_FAILED, reason = reason)

        val connectStart = time.markNow()
        val screen = withTimeoutOrNull(CONNECT_LIMIT_MS) { service.filterNotNull().first() }
            ?: return checkFailed("no_service")
        steps = steps.copy(connectMs = connectStart.ms())

        val homeStart = time.markNow()
        if (!screen.goHome()) return checkFailed("home_refused")
        val home = waitForHome(screen, homeStart)
        steps = steps.copy(homeMs = home.homeMs, elements = home.last?.layout?.elements?.size)
        val read = home.last ?: return checkFailed("not_home")
        if (!home.settled) return checkFailed(read.layout.problem?.name?.lowercase() ?: "moving")

        val spot = EmptySpot.find(read.layout.elements, read.layout.page, read.screen, read.densityDpi)
        val same = screen.read() == read
        steps = steps.copy(readMs = homeStart.ms() - (home.homeMs ?: 0), spot = spot)
        if (!same) return checkFailed("changed")
        return when (spot) {
            is SpotResult.CheckFailed -> checkFailed("no_elements")
            is SpotResult.NoSpot -> steps.copy(fail = FailKind.NO_SPOT)
            is SpotResult.Found -> tap(screen, spot, steps)
        }
    }

    private class HomeWait(val settled: Boolean, val last: HomeRead?, val homeMs: Long?)

    /** 홈 페이지가 [HOME_LIMIT_MS] 안에 읽히고 [SETTLE_MS] 동안 그대로일 때까지 기다린다. */
    private suspend fun waitForHome(screen: HomeScreen, start: TimeMark): HomeWait {
        var homeMs: Long? = null
        var last: HomeRead? = null
        var since: TimeMark = start
        while (start.ms() < if (homeMs == null) HOME_LIMIT_MS else SETTLE_LIMIT_MS) {
            val read = screen.read()
            val hasPage = read?.layout?.page != null
            if (hasPage && homeMs == null) homeMs = start.ms()
            if (read != last) {
                last = read
                since = time.markNow()
            } else if (hasPage && since.ms() >= SETTLE_MS) {
                return HomeWait(true, last, homeMs)
            }
            delay(POLL_MS)
        }
        return HomeWait(false, last, homeMs)
    }

    private suspend fun tap(
        screen: HomeScreen,
        spot: SpotResult.Found,
        steps: RunResult.Ended,
    ): RunResult.Ended = coroutineScope {
        // 빠른 폰에서 놓치지 않게 터치 전 횟수부터 센다
        val before = screen.screenOffCount.value
        val start = time.markNow()
        val off = async {
            screen.screenOffCount.first { it > before }
            start.ms()
        }
        val gesture = async { screen.doubleTap(spot.x, spot.y) }
        val completed = withTimeoutOrNull(GESTURE_LIMIT_MS) {
            select<Boolean?> {
                off.onAwait { null }
                gesture.onAwait { it }
            }
        }
        // 끝을 모르면 GESTURE_LIMIT_MS 에 꺼짐을 기다리는 시간이 이미 들어 있다
        if (completed != null) withTimeoutOrNull(OFF_LIMIT_MS) { off.join() }
        val offMs = if (off.isCompleted) off.await() else null
        off.cancel()
        gesture.cancel()
        when {
            offMs != null -> steps.copy(offMs = offMs)
            completed == true -> steps.copy(fail = FailKind.STAYED_ON)
            completed == false -> steps.copy(fail = FailKind.CHECK_FAILED, reason = "gesture_cancelled")
            else -> steps.copy(fail = FailKind.CHECK_FAILED, reason = "gesture_unknown")
        }
    }

    private fun TimeMark.ms(): Long = elapsedNow().inWholeMilliseconds

    private companion object {
        const val CONNECT_LIMIT_MS = 2000L
        const val HOME_LIMIT_MS = 2000L
        const val OFF_LIMIT_MS = 2000L

        /** 홈 이동부터 멈춤 확인까지의 상한. 홈이 2초에 나와도 움직임 500ms 와 [SETTLE_MS] 가 들어간다. */
        const val SETTLE_LIMIT_MS = 3000L

        /** 터치 시작부터. 제스처 길이 200ms 에 [OFF_LIMIT_MS] 를 더했다. 시스템이 끝을 알려 주지 않을 때만 걸린다. */
        const val GESTURE_LIMIT_MS = 200 + OFF_LIMIT_MS

        const val POLL_MS = 50L

        /**
         * 같다고 볼 두 읽기 사이의 간격. Titan 2 시험에서 런처가 나온 뒤 500ms 를 기다려 10번 중 10번 꺼졌다.
         * 더 짧으면 움직임이 시작되기 전이나 좌표가 안 바뀌는 움직임 중에도 같게 읽힐 수 있다.
         */
        const val SETTLE_MS = 500L
    }
}
