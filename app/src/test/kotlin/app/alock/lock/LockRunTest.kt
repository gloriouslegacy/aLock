package app.alock.lock

import app.alock.home.Bounds
import app.alock.home.ElementKind
import app.alock.home.HomeElement
import app.alock.home.HomeLayout
import app.alock.home.HomeProblem
import app.alock.home.SpotResult
import app.alock.setup.FailKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LockRunTest {

    // 밀도 160 이라 1dp = 1px
    private val page = Bounds(0, 0, 400, 400)

    private fun home(widgetBottom: Int) = HomeRead(
        HomeLayout(listOf(HomeElement(Bounds(0, 0, 400, widgetBottom), ElementKind.WIDGET)), page, null),
        Bounds(0, 0, 400, 500),
        160,
    )

    private val normal = home(300)
    private val full = home(400)
    private val drawer = HomeRead(HomeLayout(emptyList(), null, HomeProblem.APPS_OPEN), Bounds(0, 0, 400, 500), 160)

    private class FakeScreen(
        private val onTap: suspend FakeScreen.() -> Boolean = { true },
        private val onRead: () -> HomeRead?,
    ) : HomeScreen {
        override val screenOffCount = MutableStateFlow(0)
        val taps = mutableListOf<Pair<Int, Int>>()
        var homes = 0
        var homeAccepted = true

        override fun goHome(): Boolean {
            homes++
            return homeAccepted
        }

        override fun read() = onRead()

        override suspend fun doubleTap(x: Int, y: Int): Boolean {
            taps += x to y
            return onTap()
        }
    }

    private fun TestScope.lockRun(screen: HomeScreen?) = LockRun(MutableStateFlow(screen), testTimeSource)

    private suspend fun TestScope.ended(
        screen: HomeScreen?,
        fromLauncher: Boolean = true,
        offCountBeforeTile: Int? = null,
    ) = lockRun(screen).run(ready = true, fromLauncher, offCountBeforeTile) as RunResult.Ended

    /** [onRead] 대로 보이는 홈에서 [tapAt] ms 에 [normal] 의 빈 곳을 한 번만 터치한다. */
    private suspend fun TestScope.assertTapped(
        tapAt: Long,
        fromLauncher: Boolean = true,
        offCountBeforeTile: Int? = null,
        onRead: () -> HomeRead?,
    ) {
        val screen = FakeScreen(onTap = { screenOffCount.value++; true }, onRead)
        assertEquals(null, ended(screen, fromLauncher, offCountBeforeTile).fail)
        assertEquals(tapAt, currentTime)
        assertEquals(listOf(50 to 350), screen.taps)
    }

    private fun TestScope.moving() = home(currentTime.toInt() % 300 + 1)

    private fun assertFailed(reason: String, result: RunResult.Ended) =
        assertEquals(FailKind.CHECK_FAILED to reason, result.fail to result.reason)

    @Test
    fun `T2_1 준비됨이 아니면 홈 이동도 터치도 없음`() = runTest {
        val screen = FakeScreen { normal }
        assertEquals(RunResult.NotReady, lockRun(screen).run(ready = false, fromLauncher = true))
        assertEquals(0, screen.homes)
        assertEquals(emptyList<Any>(), screen.taps)
    }

    @Test
    fun `T2_2 빈 곳 없음이면 터치 없음`() = runTest {
        val screen = FakeScreen { full }
        val result = ended(screen)
        assertEquals(FailKind.NO_SPOT, result.fail)
        assertEquals(null, result.reason)
        assertEquals(emptyList<Any>(), screen.taps)
    }

    @Test
    fun `T2_3 서비스가 2초 안에 연결되지 않으면 확인 실패`() = runTest {
        assertFailed("no_service", ended(null))
        assertEquals(2000, currentTime)
    }

    @Test
    fun `T2_3 홈이 확인되지 않으면 터치 없이 확인 실패`() = runTest {
        var bottom = 0
        val cases = listOf<Triple<String, Long, () -> HomeRead?>>(
            Triple("not_home", 2000) { null },
            Triple("apps_open", 2000) { drawer },
            Triple("moving", 3000) { home(100 + bottom++) },
        )
        for ((reason, limit, read) in cases) {
            val start = currentTime
            val screen = FakeScreen(onRead = read)
            assertFailed(reason, ended(screen))
            assertEquals(limit, currentTime - start)
            assertEquals(emptyList<Any>(), screen.taps)
        }
        val refused = FakeScreen { normal }.apply { homeAccepted = false }
        assertFailed("home_refused", ended(refused))
        assertEquals(emptyList<Any>(), refused.taps)
    }

    @Test
    fun `T2_3 터치 직전에 다시 읽은 요소가 다르면 확인 실패`() = runTest {
        var reads = 0
        // 0~300ms 를 50ms 마다 읽은 7번 다음이 터치 직전 읽기
        val screen = FakeScreen { if (++reads <= 7) normal else home(200) }
        assertFailed("changed", ended(screen))
        assertEquals(8, reads)
        assertEquals(emptyList<Any>(), screen.taps)
    }

    @Test
    fun `T2_3 제스처가 취소되고 2초 동안 켜져 있으면 확인 실패`() = runTest {
        val screen = FakeScreen(onTap = { false }) { normal }
        assertFailed("gesture_cancelled", ended(screen))
        assertEquals(2300, currentTime)
        assertEquals(1, screen.taps.size)
    }

    @Test
    fun `T2_3 제스처의 끝을 모르면 터치 시작부터 2_13초에 확인 실패`() = runTest {
        assertFailed("gesture_unknown", ended(FakeScreen(onTap = { awaitCancellation() }) { normal }))
        assertEquals(300 + 2130, currentTime)
    }

    @Test
    fun `T2_4 제스처가 완료되고 2초 동안 켜져 있으면 꺼지지 않음이고 다시 터치하지 않음`() = runTest {
        val screen = FakeScreen(onTap = { delay(130); true }) { normal }
        assertEquals(FailKind.STAYED_ON, ended(screen).fail)
        assertEquals(300 + 130 + 2000, currentTime)
        assertEquals(1, screen.taps.size)
    }

    @Test
    fun `T2_4 꺼졌다 켜지면 취소로 끝나도 성공이고 단계별 시간이 남음`() = runTest {
        val screen = FakeScreen(
            onTap = {
                backgroundScope.launch {
                    delay(400)
                    screenOffCount.value++
                }
                false
            },
        ) { if (currentTime < 300) null else normal }
        val expected = RunResult.Ended(
            connectMs = 0,
            homeMs = 300,
            settleMs = 150,
            spotMs = 0,
            rereadMs = 0,
            readMs = 150,
            offMs = 400,
            elements = 1,
            spot = SpotResult.Found(50, 350, 0),
        )
        assertEquals(expected, ended(screen))
        assertEquals(listOf(50 to 350), screen.taps)
    }

    @Test
    fun `T2_4 터치가 끝나기 전에 꺼져도 성공`() = runTest {
        val screen = FakeScreen(onTap = { screenOffCount.value++; awaitCancellation() }) { normal }
        assertEquals(null, ended(screen).fail)
        assertEquals(300, currentTime)
    }

    @Test
    fun `홈 첫 페이지에서 실행하면 홈 이동 0_3초 뒤에 터치함`() = runTest { assertTapped(300) { normal } }

    @Test
    fun `앱 서랍에서 실행하면 서랍이 닫히고 홈이 멈춘 뒤에 터치함`() = runTest {
        assertTapped(450 + 150) { if (currentTime < 250) drawer else if (currentTime < 450) moving() else normal }
    }

    @Test
    fun `다른 페이지에서 실행하면 늦게 시작한 페이지 이동이 멈춘 뒤에 터치함`() = runTest {
        assertTapped(600 + 150) { if (currentTime < 300) home(100) else if (currentTime < 600) moving() else normal }
    }

    @Test
    fun `다른 앱 위에서 실행하면 홈이 0_5초 동안 그대로여야 터치함`() = runTest {
        assertTapped(200 + 500, fromLauncher = false) { if (currentTime < 200) null else normal }
    }

    @Test
    fun `다른 앱 위에서 실행하면 홈이 나온 뒤 늦게 시작한 움직임도 기다림`() = runTest {
        assertTapped(900 + 500, fromLauncher = false) {
            if (currentTime < 200) null else if (currentTime < 600) home(100) else if (currentTime < 900) moving() else normal
        }
    }

    @Test
    fun `홈이 2초 직전에 나와도 멈춤을 확인하고 터치함`() = runTest {
        assertTapped(1950 + 500, fromLauncher = false) { if (currentTime < 1950) null else normal }
    }

    @Test
    fun `T2_5 처리 중 다시 누르면 무시하고 끝난 뒤에는 다시 돎`() = runTest {
        val screen = FakeScreen(onTap = { screenOffCount.value++; true }) { normal }
        val run = lockRun(screen)
        val first = async { run.run(ready = true, fromLauncher = true) }
        runCurrent()
        assertEquals(RunResult.Busy, run.run(ready = true, fromLauncher = true))
        assertEquals(null, (first.await() as RunResult.Ended).fail)
        assertEquals(1, screen.taps.size)
        assertEquals(null, (run.run(ready = true, fromLauncher = true) as RunResult.Ended).fail)
        assertEquals(2, screen.taps.size)
    }

    @Test
    fun `T2_7 F7 이 넘긴 실행은 런처에서 눌렀어도 홈이 0_5초 동안 그대로여야 터치함`() = runTest {
        assertTapped(500, fromLauncher = true, offCountBeforeTile = 0) { normal }
    }

    @Test
    fun `T2_7 넘겨받기 전에 이미 꺼졌으면 홈 이동도 터치도 없이 성공`() = runTest {
        val screen = FakeScreen { normal }.apply { screenOffCount.value = 1 }
        assertEquals(null, ended(screen, offCountBeforeTile = 0).fail)
        assertEquals(0, screen.homes)
        assertEquals(emptyList<Any>(), screen.taps)
    }

    @Test
    fun `T2_7 홈을 기다리는 동안 꺼지면 홈이 읽히든 아니든 터치 없이 성공`() = runTest {
        for (read in listOf(normal, null)) {
            val start = currentTime
            val screen = FakeScreen { read }
            backgroundScope.launch {
                delay(320)
                screen.screenOffCount.value++
            }
            assertEquals(null, ended(screen, offCountBeforeTile = 0).fail)
            assertEquals(350, currentTime - start)
            assertEquals(emptyList<Any>(), screen.taps)
        }
    }

    @Test
    fun `T2_7 터치 직전 다시 읽는 동안 꺼지면 요소가 달라도 터치 없이 성공`() = runTest {
        val offCount = MutableStateFlow(0)
        var reads = 0
        // 0~500ms 를 50ms 마다 읽은 11번 다음이 터치 직전 읽기
        val screen = object : HomeScreen by FakeScreen(onTap = { error("터치함") }, onRead = { null }) {
            override val screenOffCount = offCount
            override fun read(): HomeRead? {
                if (++reads <= 11) return normal
                offCount.value++
                return null
            }
        }
        assertEquals(null, ended(screen, offCountBeforeTile = 0).fail)
        assertEquals(12, reads)
    }

    @Test
    fun `실행 중 예외가 나도 다음 누름은 돎`() = runTest {
        var broken = true
        val run = lockRun(FakeScreen(onTap = { screenOffCount.value++; true }) { if (broken) error("읽기 실패") else normal })
        assertEquals("읽기 실패", runCatching { run.run(ready = true, fromLauncher = true) }.exceptionOrNull()?.message)
        broken = false
        assertEquals(null, (run.run(ready = true, fromLauncher = true) as RunResult.Ended).fail)
    }
}
