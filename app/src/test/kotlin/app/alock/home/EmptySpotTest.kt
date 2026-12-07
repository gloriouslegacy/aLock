package app.alock.home

import app.alock.home.ElementKind.DOCK
import app.alock.home.ElementKind.GROUP
import app.alock.home.ElementKind.ICON
import app.alock.home.ElementKind.OTHER_WINDOW
import app.alock.home.ElementKind.PAGE_INDICATOR
import app.alock.home.ElementKind.WIDGET
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

class EmptySpotTest {

    // 밀도 160 이라 1dp = 1px
    private val screen = Bounds(0, 0, 400, 500)
    private val page = Bounds(0, 0, 400, 400)
    private val dock = element(DOCK, 0, 400, 400, 500)

    private fun element(kind: ElementKind, left: Int, top: Int, right: Int, bottom: Int) =
        HomeElement(Bounds(left, top, right, bottom), kind)

    private fun find(vararg elements: HomeElement, page: Bounds? = this.page) =
        EmptySpot.find(elements.toList(), page, screen, 160)

    @Test
    fun `T1_1 Titan 2 배치는 빈 칸 안의 점`() {
        val elements = listOf(
            element(WIDGET, 27, 154, 423, 544),
            element(WIDGET, 654, 154, 1050, 544),
            element(ICON, 434, 349, 643, 555),
            element(ICON, 16, 555, 225, 761),
            element(ICON, 434, 555, 643, 761),
            element(ICON, 643, 555, 852, 761),
            element(ICON, 852, 555, 1060, 761),
            element(ICON, 16, 761, 225, 967),
            element(ICON, 434, 761, 643, 967),
            element(PAGE_INDICATOR, 0, 967, 1076, 1012),
            element(DOCK, 0, 1012, 1076, 1200),
        )
        val result = EmptySpot.find(elements, Bounds(16, 143, 1060, 967), Bounds(0, 0, 1080, 1200), 300)
        assertEquals(SpotResult.Found(329, 863, 0), result)
    }

    @Test
    fun `T1_2 S10e 배치는 누를 수 있는 묶음이 있어도 두 아이콘 줄 사이의 점`() {
        val elements = listOf(
            element(GROUP, 27, 148, 1053, 1914),
            element(WIDGET, 291, 159, 789, 853),
            element(ICON, 39, 859, 285, 1203),
            element(ICON, 291, 859, 537, 1203),
            element(ICON, 543, 859, 789, 1203),
            element(ICON, 795, 859, 1041, 1203),
            element(ICON, 39, 1559, 285, 1903),
            element(ICON, 291, 1559, 537, 1903),
            element(ICON, 543, 1559, 789, 1903),
            element(ICON, 795, 1559, 1041, 1903),
            element(PAGE_INDICATOR, 0, 1911, 1080, 1961),
            element(DOCK, 0, 1969, 1080, 2164),
        )
        val result = EmptySpot.find(elements, Bounds(39, 159, 1041, 1903), Bounds(0, 0, 1080, 2280), 420)
        // 아이콘 사이 6px 틈의 가운데가 모서리에서 가장 멀다
        assertEquals(SpotResult.Found(288, 1381, 0), result)
    }

    @Test
    fun `T1_3 가득 찬 페이지는 빈 곳 없음`() {
        val icons = (0 until 16).map {
            val left = it % 4 * 100
            val top = it / 4 * 100
            element(ICON, left, top, left + 100, top + 100)
        }
        assertEquals(SpotResult.NoSpot(0), find(dock, *icons.toTypedArray()))
    }

    @Test
    fun `T1_4 위젯 안쪽은 빈 곳이 아님`() {
        // 위젯 아래 100px 만 비어 있다
        assertEquals(SpotResult.Found(50, 350, 0), find(dock, element(WIDGET, 0, 0, 400, 300)))
    }

    @Test
    fun `T1_5 48dp 보다 좁은 틈은 고르지 않음`() {
        assertEquals(SpotResult.NoSpot(0), find(dock, element(ICON, 0, 0, 400, 353)))
        assertEquals(SpotResult.Found(24, 376, 0), find(dock, element(ICON, 0, 0, 400, 352)))
    }

    @Test
    fun `T1_6 빈 목록과 페이지 영역 없음은 확인 실패`() {
        assertEquals(SpotResult.CheckFailed(0), find())
        assertEquals(SpotResult.CheckFailed(0), find(dock, page = null))
        assertEquals(SpotResult.CheckFailed(0), find(dock, page = Bounds(0, 0, 0, 0)))
        // 쓸 수 있는 요소가 하나도 없으면 빈 목록과 같다
        assertEquals(SpotResult.CheckFailed(1), find(element(ICON, 400, 0, 500, 100)))
    }

    @Test
    fun `T1_7 크기 0과 화면 밖 요소는 세고 무시하며 다른 창은 피함`() {
        val result = find(
            dock,
            element(ICON, 200, 200, 200, 200),
            element(ICON, 300, 300, 100, 100),
            element(ICON, 400, 0, 800, 400),
            element(OTHER_WINDOW, 0, 200, 400, 500),
        )
        assertEquals(SpotResult.Found(100, 100, 3), result)
    }

    @Test
    fun `T1_8 페이지를 덮는 위젯은 빈 곳 없음`() {
        assertEquals(SpotResult.NoSpot(0), find(dock, element(WIDGET, 0, 0, 400, 400)))
    }

    @Test
    fun `거리가 같으면 아래쪽 다음 왼쪽`() {
        // 가운데 십자가 막아 같은 크기의 빈 칸 네 개가 남는다
        val result = find(
            dock,
            element(WIDGET, 150, 0, 250, 400),
            element(WIDGET, 0, 150, 400, 250),
        )
        assertEquals(SpotResult.Found(75, 325, 0), result)
    }

    @Test
    fun `밀도가 0 이하면 확인 실패`() {
        assertEquals(SpotResult.CheckFailed(0), EmptySpot.find(listOf(dock), page, screen, 0))
        assertEquals(SpotResult.CheckFailed(0), EmptySpot.find(listOf(dock), page, screen, -160))
    }

    @Test
    fun `건너뛰며 찾아도 모든 점을 본 결과와 같음`() {
        val random = Random(1)
        val page = Bounds(0, 0, 150, 150)
        repeat(300) {
            val icons = List(random.nextInt(1, 7)) {
                val left = random.nextInt(-20, 150)
                val top = random.nextInt(-20, 150)
                element(ICON, left, top, left + random.nextInt(21, 60), top + random.nextInt(21, 60))
            }
            assertEquals("$icons", findByEveryPoint(icons, page), find(*icons.toTypedArray(), page = page))
        }
    }

    /** 밀도 160 기준. 명세의 규칙을 건너뛰기 없이 그대로 옮긴 비교용 계산. */
    private fun findByEveryPoint(icons: List<HomeElement>, page: Bounds): SpotResult {
        var best = 0
        var found: SpotResult = SpotResult.NoSpot(0)
        for (y in page.bottom - 24 downTo page.top + 24) {
            for (x in page.left + 24..page.right - 24) {
                val square = Bounds(x - 24, y - 24, x + 24, y + 24)
                if (icons.any { it.bounds.overlaps(square) }) continue
                val edge = minOf(minOf(x - page.left, page.right - x), minOf(y - page.top, page.bottom - y))
                val distance = icons.minOf { (bounds) ->
                    val dx = x - x.coerceIn(bounds.left, bounds.right)
                    val dy = y - y.coerceIn(bounds.top, bounds.bottom)
                    dx * dx + dy * dy
                }.coerceAtMost(edge * edge)
                if (distance > best) {
                    best = distance
                    found = SpotResult.Found(x, y, 0)
                }
            }
        }
        return found
    }

    @Test
    fun `큰 화면에서 요소 40개가 다 막은 페이지`() {
        val icons = List(40) {
            val left = it % 5 * 288
            val top = it / 5 * 400
            element(ICON, left, top, left + 288, top + 400)
        }
        assertEquals(SpotResult.NoSpot(0), EmptySpot.find(icons, bigPage, bigPage, 560))
    }

    @Test
    fun `큰 화면의 빈 페이지`() {
        val dock = element(DOCK, 0, 3200, 1440, 3400)
        assertEquals(
            SpotResult.Found(720, 2480, 0),
            EmptySpot.find(listOf(dock), bigPage, Bounds(0, 0, 1440, 3400), 560),
        )
    }

    private val bigPage = Bounds(0, 0, 1440, 3200)
}
