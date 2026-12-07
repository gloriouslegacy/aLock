package app.alock.home

import app.alock.home.ElementKind.DOCK
import app.alock.home.ElementKind.GROUP
import app.alock.home.ElementKind.ICON
import app.alock.home.ElementKind.OTHER_WINDOW
import app.alock.home.ElementKind.PAGE_INDICATOR
import app.alock.home.ElementKind.WIDGET
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeClassifierTest {

    private val group = "android.view.ViewGroup"
    private val statusBar = Bounds(0, 0, 1080, 123)

    private fun node(
        bounds: Bounds,
        id: String? = null,
        className: String = group,
        clickable: Boolean = false,
        children: List<HomeNode> = emptyList(),
        allRead: Boolean = true,
    ) = HomeNode(bounds, className, id?.let { "com.android.launcher3:id/$it" }, clickable, children, allRead)

    private val widgetBounds = Bounds(27, 154, 423, 544)
    private val iconBounds = Bounds(434, 349, 643, 555)
    private val widget = node(
        widgetBounds,
        className = "com.android.launcher3.widget.LauncherAppWidgetHostView",
        children = listOf(node(Bounds(30, 160, 100, 200), className = "android.widget.TextView", clickable = true)),
    )
    private val icon = node(iconBounds, className = "android.widget.TextView", clickable = true)
    private val cells = node(Bounds(16, 143, 1060, 967), children = listOf(widget, icon))
    private val page = node(Bounds(0, 123, 1076, 987), children = listOf(cells))

    private fun titan(pages: List<HomeNode> = listOf(page), extra: List<HomeNode> = emptyList()) = node(
        Bounds(0, 0, 1080, 1200),
        children = listOf(
            node(
                Bounds(0, 0, 1080, 1200),
                id = "drag_layer",
                children = listOf(
                    node(Bounds(0, 0, 1080, 1200), id = "scrim_view", className = "android.view.View"),
                    node(
                        Bounds(0, 0, 1076, 1200),
                        id = "workspace",
                        className = "android.widget.ScrollView",
                        children = pages,
                    ),
                    node(Bounds(0, 967, 1076, 1012), id = "page_indicator"),
                    node(Bounds(0, 1012, 1076, 1200), id = "hotseat"),
                    node(Bounds(0, 123, 1076, 1155), id = "accessibility_action_view", className = "android.view.View"),
                    node(Bounds(0, 975, 1076, 1200), id = "overview_actions_view"),
                ) + extra,
            ),
        ),
    )

    private fun problem(home: HomeNode): HomeProblem? {
        val layout = HomeClassifier.classify(home, listOf(statusBar))
        if (layout.problem != null) assertEquals(null, layout.page)
        return layout.problem
    }

    @Test
    fun `Titan 2 구조는 칸 묶음이 페이지 영역이고 위젯 안은 세지 않음`() {
        val expected = listOf(
            HomeElement(statusBar, OTHER_WINDOW),
            HomeElement(Bounds(0, 0, 1080, 1200), GROUP),
            HomeElement(Bounds(0, 967, 1076, 1012), PAGE_INDICATOR),
            HomeElement(Bounds(0, 1012, 1076, 1200), DOCK),
            HomeElement(Bounds(0, 123, 1076, 1155), GROUP),
            HomeElement(Bounds(0, 975, 1076, 1200), ICON),
            HomeElement(page.bounds, GROUP),
            HomeElement(widgetBounds, WIDGET),
            HomeElement(iconBounds, ICON),
        )
        assertEquals(
            HomeLayout(expected, cells.bounds, null),
            HomeClassifier.classify(titan(), listOf(statusBar)),
        )
    }

    @Test
    fun `S10e 구조는 패키지 접두가 달라도 읽고 누를 수 있는 페이지는 묶음`() {
        fun id(name: String) = "com.sec.android.app.launcher:id/$name"
        val homeIcon = HomeNode(Bounds(39, 859, 285, 1203), "android.widget.TextView", id("home_icon"), true)
        val host = HomeNode(Bounds(291, 159, 789, 853), "android.appwidget.AppWidgetHostView", null, false)
        val samsungCells = HomeNode(Bounds(39, 159, 1041, 1903), group, null, false, listOf(host, homeIcon))
        val samsungPage = HomeNode(Bounds(27, 148, 1053, 1914), group, null, true, listOf(samsungCells))
        val workspace = HomeNode(Bounds(0, 0, 1080, 2280), "PagedView", id("workspace"), false, listOf(samsungPage))
        val expected = listOf(
            HomeElement(samsungPage.bounds, GROUP),
            HomeElement(host.bounds, WIDGET),
            HomeElement(homeIcon.bounds, ICON),
        )
        assertEquals(
            HomeLayout(expected, samsungCells.bounds, null),
            HomeClassifier.classify(node(workspace.bounds, children = listOf(workspace)), emptyList()),
        )
    }

    @Test
    fun `모르는 요소와 옆 페이지는 아이콘으로 보고 피함`() {
        val unknown = node(Bounds(700, 600, 800, 700))
        val nextPage = node(Bounds(1076, 123, 2152, 987))
        val elements = HomeClassifier.classify(titan(listOf(page, nextPage), listOf(unknown)), emptyList()).elements
        assertEquals(
            listOf(ICON, ICON),
            elements.filter { it.bounds == unknown.bounds || it.bounds == nextPage.bounds }.map { it.kind },
        )
    }

    @Test
    fun `페이지를 덮는 빈 요소도 자식이 있거나 못 읽었으면 피함`() {
        val cover = Bounds(0, 200, 1080, 900)
        val child = node(Bounds(100, 300, 200, 400), clickable = true)
        for (id in listOf("scrim_view", "accessibility_action_view")) {
            val kinds = listOf(
                node(cover, id = id),
                node(cover, id = id, children = listOf(child)),
                node(cover, id = id, allRead = false),
            ).map { extra ->
                HomeClassifier.classify(titan(extra = listOf(extra)), emptyList()).elements.single { it.bounds == cover }.kind
            }
            assertEquals(listOf(GROUP, ICON, ICON), kinds)
        }
    }

    @Test
    fun `아이콘이 하나도 없는 페이지는 읽은 것으로 봄`() {
        assertEquals(null, problem(titan(listOf(page.copy(children = listOf(cells.copy(children = emptyList())))))))
    }

    @Test
    fun `workspace 없음과 앱 서랍과 폴더는 페이지 영역 없음`() {
        val screen = Bounds(0, 0, 1080, 1200)
        assertEquals(HomeProblem.NO_WORKSPACE, problem(node(screen)))
        assertEquals(HomeProblem.APPS_OPEN, problem(titan(extra = listOf(node(screen, id = "apps_view")))))
        assertEquals(
            HomeProblem.APPS_OPEN,
            problem(node(screen, children = listOf(node(screen, id = "apps_list_view")))),
        )
        val folder = node(iconBounds, children = listOf(node(iconBounds, id = "folder_content")))
        assertEquals(HomeProblem.FOLDER_OPEN, problem(titan(extra = listOf(folder))))
    }

    @Test
    fun `페이지 안을 읽지 못하면 페이지 영역 없음`() {
        val unreadable = listOf(
            titan(pages = emptyList()),
            titan(listOf(page.copy(children = emptyList()))),
            titan(listOf(page.copy(children = listOf(icon)))),
            titan(listOf(page.copy(children = listOf(widget, icon)))),
            titan(listOf(page.copy(children = listOf(cells.copy(allChildrenRead = false))))),
            titan().copy(allChildrenRead = false),
        )
        assertEquals(unreadable.map { HomeProblem.PAGE_UNREADABLE }, unreadable.map(::problem))
    }
}
