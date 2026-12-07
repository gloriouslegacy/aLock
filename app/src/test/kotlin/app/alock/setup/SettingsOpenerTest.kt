package app.alock.setup

import app.alock.setup.SetupAction.OpenApp
import app.alock.setup.SetupAction.OpenSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsOpenerTest {

    private val display = OpenSettings("android.settings.DISPLAY_SETTINGS")
    private val settings = OpenSettings("android.settings.SETTINGS")
    private val tried = mutableListOf<SetupAction>()

    /** [openable] 만 열리는 폰에서 [action] 을 연다. */
    private fun open(action: SetupAction, vararg openable: SetupAction): Boolean {
        tried.clear()
        return openInOrder(action) {
            tried += it
            it in openable
        }
    }

    @Test
    fun `T3_3 열리면 설정 첫 화면은 열지 않음`() {
        assertEquals(true, open(display, display, settings))
        assertEquals(listOf(display), tried)
    }

    @Test
    fun `T3_3 설정 화면이나 런처를 못 열면 설정 첫 화면을 엶`() {
        for (action in listOf(display, OpenApp("app.lawnchair"))) {
            assertEquals(true, open(action, settings))
            assertEquals(listOf(action, settings), tried)
        }
    }

    @Test
    fun `T3_3 설정 첫 화면도 못 열면 실패이고 같은 화면을 두 번 시도하지 않음`() {
        assertEquals(false, open(display))
        assertEquals(listOf(display, settings), tried)
        assertEquals(false, open(settings))
        assertEquals(listOf<SetupAction>(settings), tried)
    }
}
