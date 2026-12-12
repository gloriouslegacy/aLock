package app.alock.lock

import app.alock.home.EmptySpot
import app.alock.home.SpotResult
import app.alock.setup.FailKind
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.time.TimedValue
import kotlin.time.measureTimedValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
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
     * [readMs] 안에 멈춤 확인 [settleMs] 와 터치 직전 다시 읽기 [rereadMs] 가 들어 있다.
     * 빈 곳 계산 [spotMs] 는 멈춤 확인과 겹쳐 돈다.
     */
    data class Ended(
        val fail: FailKind? = null,
        val reason: String? = null,
        val connectMs: Long? = null,
        val homeMs: Long? = null,
        val settleMs: Long? = null,
        val spotMs: Long? = null,
        val rereadMs: Long? = null,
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

    /**
     * [fromLauncher] 는 기본 런처가 이 실행을 시작했는지. 아니면 홈이 다른 앱을 밀어내며 나온다.
     * [offCountBeforeTile] 은 잠금 타일(F7)이 넘긴 실행이면 타일 순서를 시작하기 전의 [HomeScreen.screenOffCount], 아니면 null.
     * 타일이 늦게 화면을 끌 수 있어, 터치 전에 이보다 늘면 터치하지 않고 성공으로 끝낸다.
     */
    suspend fun run(ready: Boolean, fromLauncher: Boolean, offCountBeforeTile: Int? = null): RunResult {
        if (!running.compareAndSet(false, true)) return RunResult.Busy
        try {
            return if (ready) coroutineScope { lock(fromLauncher, offCountBeforeTile) } else RunResult.NotReady
        } finally {
            running.set(false)
        }
    }

    private suspend fun CoroutineScope.lock(fromLauncher: Boolean, offCountBeforeTile: Int?): RunResult.Ended {
        var steps = RunResult.Ended()
        fun checkFailed(reason: String) = steps.copy(fail = FailKind.CHECK_FAILED, reason = reason)

        val connectStart = time.markNow()
        val screen = withTimeoutOrNull(CONNECT_LIMIT_MS) { service.filterNotNull().first() }
            ?: return checkFailed("no_service")
        steps = steps.copy(connectMs = connectStart.ms())
        fun tileTurnedOff() = offCountBeforeTile != null && screen.screenOffCount.value > offCountBeforeTile
        if (tileTurnedOff()) return steps

        val homeStart = time.markNow()
        if (!screen.goHome()) return checkFailed("home_refused")
        val settleMs = if (fromLauncher && offCountBeforeTile == null) SETTLE_MS else APP_SETTLE_MS
        val home = waitForHome(screen, homeStart, settleMs, ::tileTurnedOff)
        val homeMs = home.homeMs ?: 0
        steps = steps.copy(homeMs = home.homeMs, elements = home.last?.layout?.elements?.size)
        if (tileTurnedOff()) return steps
        val read = home.last ?: return checkFailed("not_home")
        val finding = home.spot ?: return checkFailed(read.layout.problem?.name?.lowercase() ?: "moving")
        steps = steps.copy(settleMs = homeStart.ms() - homeMs)

        val (spot, spotTime) = finding.await()
        val rereadStart = time.markNow()
        val same = screen.read() == read
        steps = steps.copy(
            spotMs = spotTime.inWholeMilliseconds,
            rereadMs = rereadStart.ms(),
            readMs = homeStart.ms() - homeMs,
            spot = spot,
        )
        if (tileTurnedOff()) return steps
        if (!same) return checkFailed("changed")
        return when (spot) {
            is SpotResult.CheckFailed -> checkFailed("no_elements")
            is SpotResult.NoSpot -> steps.copy(fail = FailKind.NO_SPOT)
            is SpotResult.Found -> tap(screen, spot, steps)
        }
    }

    /** [spot] 은 멈춘 [last] 의 빈 곳. 멈추지 않았으면 null. */
    private class HomeWait(val spot: Deferred<TimedValue<SpotResult>>?, val last: HomeRead?, val homeMs: Long?)

    /** 홈 페이지가 [HOME_LIMIT_MS] 안에 읽히고 [settleMs] 동안 그대로이거나 [turnedOff] 일 때까지 기다린다. */
    private suspend fun CoroutineScope.waitForHome(
        screen: HomeScreen,
        start: TimeMark,
        settleMs: Long,
        turnedOff: () -> Boolean,
    ): HomeWait {
        var homeMs: Long? = null
        var last: HomeRead? = null
        var spot: Deferred<TimedValue<SpotResult>>? = null
        var since: TimeMark = start
        while (!turnedOff() && start.ms() < if (homeMs == null) HOME_LIMIT_MS else SETTLE_LIMIT_MS) {
            val read = screen.read()
            val hasPage = read?.layout?.page != null
            if (hasPage && homeMs == null) homeMs = start.ms()
            if (read != last) {
                last = read
                since = time.markNow()
                spot?.cancel()
                spot = if (read != null && hasPage) async { time.measureTimedValue { findSpot(read) } } else null
            } else if (hasPage && since.ms() >= settleMs && start.ms() >= MOVE_START_MS) {
                return HomeWait(spot, last, homeMs)
            }
            delay(POLL_MS)
        }
        spot?.cancel()
        return HomeWait(null, last, homeMs)
    }

    private fun findSpot(read: HomeRead): SpotResult =
        EmptySpot.find(read.layout.elements, read.layout.page, read.screen, read.densityDpi)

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

        /** 홈 이동부터 멈춤 확인까지의 상한. 홈이 2초에 나와도 움직임 500ms 와 [APP_SETTLE_MS] 가 들어간다. */
        const val SETTLE_LIMIT_MS = 3000L

        /** 터치 시작부터. 제스처 길이 130ms 에 [OFF_LIMIT_MS] 를 더했다. 시스템이 끝을 알려 주지 않을 때만 걸린다. */
        const val GESTURE_LIMIT_MS = 130 + OFF_LIMIT_MS

        const val POLL_MS = 50L

        /** 런처에서 실행했을 때의 멈춤 확인. 런처가 이미 앞에 있어 남은 움직임은 요소 좌표가 바뀌는 것뿐이다. */
        const val SETTLE_MS = 150L

        /**
         * 다른 앱 위에서 실행했거나 빠른 설정 패널이 막 닫힌(F7) 때의 멈춤 확인. 홈 창이 나오는 움직임은 요소 좌표가
         * 안 바뀌어 같게 읽힐 수 있다.
         * Titan 2 시험에서 런처가 나온 뒤 500ms 를 기다려 10번 중 10번 꺼졌다.
         */
        const val APP_SETTLE_MS = 500L

        /** 홈 이동부터 이때까지는 멈췄다고 보지 않는다. 첫 페이지로 넘어가는 움직임이 아직 시작되지 않았을 수 있다. */
        const val MOVE_START_MS = 300L
    }
}
