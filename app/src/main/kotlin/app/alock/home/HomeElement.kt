package app.alock.home

/** 화면 좌표 px. right·bottom 은 포함하지 않는다. */
data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {

    /** 크기가 0 이거나 좌표가 뒤집혔다. */
    val isEmpty: Boolean get() = left >= right || top >= bottom

    fun overlaps(other: Bounds): Boolean =
        left < other.right && other.left < right && top < other.bottom && other.top < bottom
}

/** 종류를 모르는 요소는 [ICON] 으로 넣는다. */
enum class ElementKind {
    ICON,
    FOLDER,
    WIDGET,
    DOCK,
    PAGE_INDICATOR,
    SEARCH,
    OTHER_WINDOW,

    /** 페이지를 덮는 컨테이너. 누를 수 있어도 빈 곳을 막지 않는다. */
    GROUP,
}

/** 홈 화면 요소. 글자·이름 칸은 두지 않는다(Q4). */
data class HomeElement(val bounds: Bounds, val kind: ElementKind)
