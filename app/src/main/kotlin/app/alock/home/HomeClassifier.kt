package app.alock.home

/**
 * 런처 창의 화면 요소 하나. 보이는 요소만 넣는다. 글자·이름 칸은 두지 않는다(Q4).
 * 자식을 하나라도 읽지 못했으면 [allChildrenRead] 가 false 다.
 */
data class HomeNode(
    val bounds: Bounds,
    val className: String?,
    val viewId: String?,
    val clickable: Boolean,
    val children: List<HomeNode> = emptyList(),
    val allChildrenRead: Boolean = true,
) {
    /** 런처마다 패키지 접두가 달라 `:id/` 뒤만 본다. */
    val idName: String? get() = viewId?.substringAfterLast('/')
}

enum class HomeProblem { NO_WORKSPACE, APPS_OPEN, FOLDER_OPEN, PAGE_UNREADABLE }

/** [problem] 이 있으면 [page] 는 null 이다. */
data class HomeLayout(val elements: List<HomeElement>, val page: Bounds?, val problem: HomeProblem?)

/** 홈 구조: workspace → 페이지 → 칸 묶음 → 아이콘·위젯. Titan 2 와 S10e 에서 확인했다. */
object HomeClassifier {

    private val APPS_IDS = setOf("apps_view", "apps_list_view")
    private const val FOLDER_ID = "folder_content"

    /** [home] 은 런처 창의 맨 위 요소, [otherWindows] 는 상태 표시줄처럼 런처가 아닌 창의 자리. */
    fun classify(home: HomeNode, otherWindows: List<Bounds>): HomeLayout {
        val windows = otherWindows.map { HomeElement(it, ElementKind.OTHER_WINDOW) }
        val path = home.pathToWorkspace()
        val outside = path?.dropLast(1)?.flatMap { it.children }?.filter { child -> path.none { it === child } }
            ?: listOf(home)
        val problem = when {
            outside.any { it.has(::isApps) } -> HomeProblem.APPS_OPEN
            outside.any { node -> node.has { it.idName == FOLDER_ID } } -> HomeProblem.FOLDER_OPEN
            path == null -> HomeProblem.NO_WORKSPACE
            else -> null
        }
        if (path == null || problem != null) return HomeLayout(windows, null, problem)

        val workspace = path.last()
        val centerX = (workspace.bounds.left + workspace.bounds.right) / 2
        val page = workspace.children.singleOrNull {
            !it.bounds.isEmpty && centerX in it.bounds.left until it.bounds.right
        }
        val cells = page?.children?.singleOrNull()
            ?.takeIf { it.className == "android.view.ViewGroup" && !it.clickable }
        if (page == null || cells == null || !(path + page + cells).all { it.allChildrenRead }) {
            return HomeLayout(windows, null, HomeProblem.PAGE_UNREADABLE)
        }

        val elements = windows +
            outside.map { HomeElement(it.bounds, outsideKind(it)) } +
            workspace.children.filter { it !== page }.map { HomeElement(it.bounds, ElementKind.ICON) } +
            HomeElement(page.bounds, ElementKind.GROUP) +
            cells.children.map { HomeElement(it.bounds, cellKind(it)) }
        return HomeLayout(elements, cells.bounds, null)
    }

    private fun outsideKind(node: HomeNode): ElementKind = when (node.idName) {
        "hotseat" -> ElementKind.DOCK
        "page_indicator" -> ElementKind.PAGE_INDICATOR
        // 페이지를 덮는 빈 요소. Titan 2 시험에서 이 위의 빈 곳 터치로 화면이 꺼졌다. 안에 뭔가 있으면 피한다
        "scrim_view", "accessibility_action_view" ->
            if (node.children.isEmpty() && node.allChildrenRead) ElementKind.GROUP else ElementKind.ICON
        else -> ElementKind.ICON
    }

    private fun cellKind(node: HomeNode): ElementKind = if (isWidget(node)) ElementKind.WIDGET else ElementKind.ICON

    /** 위젯과 앱 서랍은 안을 보지 않으므로 자식을 읽지 않고 넘겨도 된다. */
    fun isLeaf(node: HomeNode): Boolean = isWidget(node) || isApps(node)

    /** 제조사 클래스 이름도 `AppWidgetHostView` 로 끝난다. */
    private fun isWidget(node: HomeNode) = node.className?.endsWith("AppWidgetHostView") == true

    private fun isApps(node: HomeNode) = node.idName in APPS_IDS

    private fun HomeNode.pathToWorkspace(): List<HomeNode>? =
        if (idName == "workspace") listOf(this)
        else children.firstNotNullOfOrNull { it.pathToWorkspace() }?.let { listOf(this) + it }

    private fun HomeNode.has(match: (HomeNode) -> Boolean): Boolean = match(this) || children.any { it.has(match) }
}
