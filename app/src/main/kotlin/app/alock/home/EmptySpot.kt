package app.alock.home

import kotlin.math.sqrt

/** [ignored] 는 크기가 0 이거나 뒤집혔거나 화면 밖이라 무시한 요소 수. */
sealed interface SpotResult {
    val ignored: Int

    data class Found(val x: Int, val y: Int, override val ignored: Int) : SpotResult
    data class NoSpot(override val ignored: Int) : SpotResult
    data class CheckFailed(override val ignored: Int) : SpotResult
}

object EmptySpot {

    /**
     * 48dp 정사각형이 [page] 안에서 어떤 요소와도 겹치지 않는 점 가운데
     * 가장 가까운 요소·페이지 가장자리에서 가장 먼 점. 같으면 아래쪽, 그다음 왼쪽.
     */
    fun find(elements: List<HomeElement>, page: Bounds?, screen: Bounds, densityDpi: Int): SpotResult {
        val usable = elements.filter { !it.bounds.isEmpty && it.bounds.overlaps(screen) }
        val ignored = elements.size - usable.size
        if (usable.isEmpty() || page == null || page.isEmpty || densityDpi <= 0) {
            return SpotResult.CheckFailed(ignored)
        }

        // 점마다 도는 반복이라 iterator 를 만들지 않는 배열로 둔다
        val obstacles = usable.filter { it.kind != ElementKind.GROUP }.map { it.bounds }.toTypedArray()
        val half = (densityDpi * 24 + 159) / 160 // 24dp, 올림
        var best = 0
        var found: SpotResult = SpotResult.NoSpot(ignored)
        // 아래쪽·왼쪽부터 보고 더 멀 때만 바꾸므로 거리가 같으면 먼저 본 점이 남는다
        for (y in page.bottom - half downTo page.top + half) {
            var x = page.left + half
            while (x <= page.right - half) {
                val edge = minOf(minOf(x - page.left, page.right - x), minOf(y - page.top, page.bottom - y))
                var distance = edge * edge // 거리는 모두 제곱으로 비교한다
                var next = x + 1
                if (distance > best) {
                    for (o in obstacles) {
                        val dx = maxOf(o.left - x, x - o.right, 0)
                        val dy = maxOf(o.top - y, y - o.bottom, 0)
                        distance = minOf(distance, dx * dx + dy * dy)
                        // 이 요소 때문에 고를 수 없는 구간의 끝으로 바로 간다
                        if (dx < half && dy < half) {
                            distance = 0
                            next = o.right + half
                            break
                        }
                        if (distance <= best) {
                            next = o.right + sqrt((best - dy * dy).toDouble()).toInt() + 1
                            break
                        }
                    }
                }
                if (distance > best) {
                    best = distance
                    found = SpotResult.Found(x, y, ignored)
                }
                x = next
            }
        }
        return found
    }
}
