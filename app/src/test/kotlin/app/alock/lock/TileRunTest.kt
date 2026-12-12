package app.alock.lock

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TileRunTest {

    /** 시킨 일을 [events] 에 `시각 이름` 으로 남긴다. 타일을 누르면 [offAfter] ms 뒤에 꺼지고 null 이면 안 꺼진다. */
    private class FakePhone(private val test: TestScope, private val offAfter: Long? = 200) : TileScreen {
        override val screenOffCount = MutableStateFlow(0)
        val service = MutableStateFlow<TileScreen?>(this)
        val events = mutableListOf<String>()
        var coverShown = false
        var panelOpen = false

        var coverAllowed = true
        var panelAllowed = true
        var pressAccepted = true
        var onDraw: suspend () -> Unit = { delay(50) }
        var onFind: () -> Boolean = { true }
        var onClose: () -> Unit = { panelOpen = false }

        val names get() = events.map { it.substringAfter(' ') }

        private fun event(name: String) {
            events += "${test.currentTime} $name"
        }

        override suspend fun showCover(): Boolean {
            event("cover")
            coverShown = coverAllowed
            return coverAllowed
        }

        override suspend fun awaitCoverDrawn() = onDraw()

        override suspend fun hideCover() {
            // 취소된 뒤에도 끝까지 도는지 보려고 한 번 멈춘다
            delay(1)
            event("uncover")
            coverShown = false
        }

        override fun openPanel(): Boolean {
            event("open")
            panelOpen = panelAllowed
            return panelAllowed
        }

        override fun closePanel() {
            event("close")
            onClose()
        }

        override fun isPanelOpen() = panelOpen

        override fun findTile(): LockTile? = if (onFind()) LockTile(::press) else null

        private fun press(): Boolean {
            event("press")
            if (pressAccepted && offAfter != null) {
                test.backgroundScope.launch {
                    delay(offAfter)
                    screenOffCount.value++
                }
            }
            return pressAccepted
        }
    }

    private fun TestScope.tileRun(phone: FakePhone) = TileRun(phone.service, testTimeSource)

    private suspend fun TestScope.ended(phone: FakePhone) = tileRun(phone).run(target = true) as TileResult.Ended

    /** 끝과 그 뒤에 할 일이 맞고 가림막이 남지 않았다. */
    private fun assertEnd(end: TileEnd, next: TileNext, result: TileResult.Ended, phone: FakePhone) {
        assertEquals(end to next, result.end to result.end.next)
        assertEquals(false, phone.coverShown)
    }

    @Test
    fun `T7_1 타일 대상 조건이 하나라도 어긋나면 폰에 아무것도 시키지 않고 F2 로 감`() = runTest {
        val targets = listOf(
            isTileTarget("samsung", 31, accessibilityOn = true, hasLabel = true),
            isTileTarget("Unihertz", 30, accessibilityOn = true, hasLabel = true),
            isTileTarget("Unihertz", 31, accessibilityOn = false, hasLabel = true),
            isTileTarget("Unihertz", 31, accessibilityOn = true, hasLabel = false),
        )
        for (target in targets) {
            val phone = FakePhone(this)
            assertEquals(TileResult.NotTarget, tileRun(phone).run(target))
            assertEquals(emptyList<String>(), phone.events)
        }
    }

    @Test
    fun `T7_2 타일 대상이면 두 번 터치 기능을 묻지 않고 돎`() = runTest {
        for (manufacturer in listOf("Unihertz", "UNIHERTZ")) {
            val target = isTileTarget(manufacturer, 31, accessibilityOn = true, hasLabel = true)
            val phone = FakePhone(this)
            assertEnd(TileEnd.SCREEN_OFF, TileNext.DONE, tileRun(phone).run(target) as TileResult.Ended, phone)
        }
    }

    @Test
    fun `T7_3 가림막, 패널, 찾기, 한 번 누름, 꺼짐, 가림막 걷기 순서이고 단계별 시간이 남음`() = runTest {
        val phone = FakePhone(this)
        phone.onFind = { currentTime >= 170 }
        val expected = TileResult.Ended(
            TileEnd.SCREEN_OFF, covered = true, connectMs = 0, coverMs = 50, findMs = 120, offMs = 200,
        )
        assertEquals(expected, ended(phone))
        assertEquals(listOf("0 cover", "50 open", "170 press", "371 uncover"), phone.events)
        assertEquals(false, phone.coverShown)
    }

    @Test
    fun `T7_3 서비스가 늦게 연결돼도 2초 안이면 돎`() = runTest {
        val phone = FakePhone(this)
        phone.service.value = null
        backgroundScope.launch {
            delay(1900)
            phone.service.value = phone
        }
        val result = ended(phone)
        assertEnd(TileEnd.SCREEN_OFF, TileNext.DONE, result, phone)
        assertEquals(1900L, result.connectMs)
    }

    @Test
    fun `T7_3 가림막을 못 띄우면 가림막 없이 그대로 진행함`() = runTest {
        val phone = FakePhone(this).apply { coverAllowed = false }
        val result = ended(phone)
        assertEnd(TileEnd.SCREEN_OFF, TileNext.DONE, result, phone)
        assertEquals(false to null, result.covered to result.coverMs)
        assertEquals("0 open", phone.events[1])
    }

    @Test
    fun `T7_3 가림막이 0_3초 안에 안 그려지면 기다리지 않고 패널을 엶`() = runTest {
        val phone = FakePhone(this).apply { onDraw = { awaitCancellation() } }
        val result = ended(phone)
        assertEnd(TileEnd.SCREEN_OFF, TileNext.DONE, result, phone)
        assertEquals(true to null, result.covered to result.coverMs)
        assertEquals("300 open", phone.events[1])
    }

    @Test
    fun `T7_3 누르기 전에 화면이 꺼지면 누르지 않고 성공`() = runTest {
        val phone = FakePhone(this)
        phone.onFind = { phone.screenOffCount.value++; true }
        val result = ended(phone)
        assertEnd(TileEnd.SCREEN_OFF, TileNext.DONE, result, phone)
        assertEquals(null, result.offMs)
        assertEquals(listOf("cover", "open", "uncover"), phone.names)
    }

    @Test
    fun `T7_4 패널을 못 열면 닫고 걷은 뒤 F2 나 F3 으로 넘김`() = runTest {
        val phone = FakePhone(this).apply { panelAllowed = false }
        assertEnd(TileEnd.PANEL_FAILED, TileNext.FALL_BACK, ended(phone), phone)
        assertEquals(listOf("0 cover", "50 open", "50 close", "51 uncover"), phone.events)
    }

    @Test
    fun `T7_4 패널을 연 뒤 1초 안에 못 찾으면 닫고 걷은 뒤 F2 나 F3 으로 넘김`() = runTest {
        val phone = FakePhone(this).apply { onFind = { false } }
        assertEnd(TileEnd.NOT_FOUND, TileNext.FALL_BACK, ended(phone), phone)
        assertEquals(listOf("0 cover", "50 open", "1050 close", "1051 uncover"), phone.events)
    }

    @Test
    fun `T7_4 누르기가 거부되면 다시 누르지 않고 닫고 걷은 뒤 F2 나 F3 으로 넘김`() = runTest {
        val phone = FakePhone(this).apply { pressAccepted = false }
        assertEnd(TileEnd.CLICK_REFUSED, TileNext.FALL_BACK, ended(phone), phone)
        assertEquals(listOf("0 cover", "50 open", "50 press", "50 close", "51 uncover"), phone.events)
    }

    @Test
    fun `T7_4 누른 뒤 1초 동안 켜져 있으면 닫고 걷은 뒤 F2 나 F3 으로 넘김`() = runTest {
        val phone = FakePhone(this, offAfter = null)
        assertEnd(TileEnd.NOT_OFF, TileNext.FALL_BACK, ended(phone), phone)
        assertEquals(listOf("0 cover", "50 open", "50 press", "1050 close", "1051 uncover"), phone.events)
    }

    @Test
    fun `T7_4 가림막은 패널이 사라지거나 0_5초가 지난 뒤에 걷음`() = runTest {
        for ((goneAfter, uncoverAfter) in listOf(200L to 200L, 5000L to 500L)) {
            val phone = FakePhone(this).apply { pressAccepted = false }
            phone.onClose = {
                backgroundScope.launch {
                    delay(goneAfter)
                    phone.panelOpen = false
                }
            }
            val start = currentTime
            assertEnd(TileEnd.CLICK_REFUSED, TileNext.FALL_BACK, ended(phone), phone)
            assertEquals("${start + 50 + uncoverAfter + 1} uncover", phone.events.last())
        }
    }

    @Test
    fun `T7_4 패널이 사라지기를 기다리는 동안 늦게 꺼지면 성공`() = runTest {
        val phone = FakePhone(this, offAfter = 1200).apply { onClose = {} }
        assertEnd(TileEnd.SCREEN_OFF, TileNext.DONE, ended(phone), phone)
        assertEquals("1251 uncover", phone.events.last())
    }

    @Test
    fun `T7_5 서비스가 2초 안에 연결되지 않으면 가림막 없이 확인 실패`() = runTest {
        val phone = FakePhone(this)
        phone.service.value = null
        assertEnd(TileEnd.NO_SERVICE, TileNext.CHECK_FAILED, ended(phone), phone)
        assertEquals(2000, currentTime)
        assertEquals(emptyList<String>(), phone.events)
    }

    @Test
    fun `T7_5 찾기가 스레드를 막고 있어도 3초에 가림막을 걷고 그 뒤에 찾은 타일은 누르지 않음`() = runTest {
        val phone = FakePhone(this)
        // 막힌 스레드와 따로 다른 코루틴은 계속 도는 것을 가상 시간으로 흉내 낸다
        phone.onFind = { advanceTimeBy(5000); true }
        assertEnd(TileEnd.ABORTED, TileNext.CHECK_FAILED, ended(phone), phone)
        assertEquals(listOf("0 cover", "50 open", "3000 close", "3001 uncover"), phone.events)
    }

    @Test
    fun `T7_5 서비스가 도중에 끝나면 바로 닫고 걷은 뒤 확인 실패`() = runTest {
        val phone = FakePhone(this, offAfter = null)
        backgroundScope.launch {
            delay(400)
            phone.service.value = null
        }
        assertEnd(TileEnd.ABORTED, TileNext.CHECK_FAILED, ended(phone), phone)
        assertEquals(listOf("400 close", "401 uncover"), phone.events.takeLast(2))
    }

    @Test
    fun `T7_5 어느 단계에서 예외가 나도 닫고 걷은 뒤 확인 실패이고 예외를 넘겨줌`() = runTest {
        val failure = IllegalStateException("시험")
        val breaks = listOf<FakePhone.() -> Unit>(
            { onDraw = { throw failure } },
            { onFind = { throw failure } },
            { pressAccepted = false; onClose = { throw failure } },
        )
        for (breakAt in breaks) {
            val phone = FakePhone(this).apply(breakAt)
            val result = ended(phone)
            assertEnd(TileEnd.ABORTED, TileNext.CHECK_FAILED, result, phone)
            assertEquals("시험", result.error?.message)
            assertEquals(listOf("close", "uncover"), phone.names.takeLast(2))
        }
    }

    @Test
    fun `T7_5 실행이 취소돼도 닫고 걷음`() = runTest {
        val phone = FakePhone(this, offAfter = null)
        val run = launch { ended(phone) }
        advanceTimeBy(400)
        assertEquals(true, phone.coverShown)
        run.cancelAndJoin()
        assertEquals(listOf("close", "uncover"), phone.names.takeLast(2))
        assertEquals(false, phone.coverShown)
    }

    @Test
    fun `T7_6 처리 중 다시 누르면 무시하고 끝난 뒤에는 다시 돎`() = runTest {
        val phone = FakePhone(this)
        val run = tileRun(phone)
        val first = async { run.run(target = true) }
        runCurrent()
        assertEquals(TileResult.Busy, run.run(target = true))
        assertEquals(TileEnd.SCREEN_OFF, (first.await() as TileResult.Ended).end)
        assertEquals(1, phone.names.count { it == "press" })
        assertEquals(TileEnd.SCREEN_OFF, (run.run(target = true) as TileResult.Ended).end)
        assertEquals(2, phone.names.count { it == "press" })
    }
}
