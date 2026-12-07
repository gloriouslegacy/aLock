package app.alock.lock

import app.alock.home.Bounds
import app.alock.home.HomeLayout
import kotlinx.coroutines.flow.StateFlow

/** 한 번 읽은 홈 화면. 두 번 읽은 것이 같은지 통째로 비교한다. */
data class HomeRead(val layout: HomeLayout, val screen: Bounds, val densityDpi: Int)

/** 화면 끄기 순서가 폰에 시키는 일. */
interface HomeScreen {

    /** 서비스가 연결된 때부터 화면이 꺼진 횟수. 줄어들지 않는다. */
    val screenOffCount: StateFlow<Int>

    /** 시스템이 받지 않으면 false. */
    fun goHome(): Boolean

    /** 기본 런처가 앞에 없거나 창을 읽지 못하면 null. */
    fun read(): HomeRead?

    /** 두 번 터치가 끝까지 들어가면 true, 취소되거나 시스템이 받지 않으면 false. */
    suspend fun doubleTap(x: Int, y: Int): Boolean
}
