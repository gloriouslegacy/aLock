package app.alock.guide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideTest {

    private val fingerprint = "런처의 잠금 방식에 따라 지문·얼굴로 풀리지 않을 수 있습니다."

    private fun guide(packageName: String) = LauncherGuide.of(Launcher(packageName, isSystemApp = false))!!

    @Test
    fun `T3_5 Unihertz 줄`() {
        val guide = MakerGuide.of("Unihertz")
        assertEquals("디스플레이 설정 열기", guide.button)
        assertEquals("android.settings.DISPLAY_SETTINGS", guide.settingsAction)
        assertEquals("설정 > 디스플레이", guide.path)
        assertEquals("persist.sys.touch_double_tap_key", guide.systemProperty)
        assertNull(guide.systemSetting)
    }

    @Test
    fun `T3_5 삼성 줄은 대소문자를 가리지 않음`() {
        assertEquals(MakerGuide.SAMSUNG, MakerGuide.of("SAMSUNG"))
        val guide = MakerGuide.of("samsung")
        assertEquals("설정 열기", guide.button)
        assertEquals("android.settings.SETTINGS", guide.settingsAction)
        assertEquals("설정 > 유용한 기능 > 모션 및 제스처", guide.path)
        assertEquals("double_tap_to_sleep", guide.systemSetting)
        assertNull(guide.systemProperty)
    }

    @Test
    fun `T3_5 그 밖 줄은 상태 값을 읽지 않음`() {
        val guide = MakerGuide.of("Google")
        assertEquals("설정 열기", guide.button)
        assertEquals("android.settings.SETTINGS", guide.settingsAction)
        assertEquals(
            "설정에서 '두 번 터치' 또는 '두 번 탭'을 검색해 주세요. 이 기능이 없는 폰에서는 화면이 꺼지지 않습니다.",
            guide.path,
        )
        assertNull(guide.systemProperty)
        assertNull(guide.systemSetting)
    }

    @Test
    fun `T3_7 자동 터치 불가 런처는 삼성 기본 런처 하나`() {
        assertTrue(Launcher("com.sec.android.app.launcher", isSystemApp = true).refusesTouch)
        assertFalse(Launcher("com.android.launcher3", isSystemApp = true).refusesTouch)
    }

    @Test
    fun `T4_1 시스템 런처는 런처 안내가 없음`() {
        assertNull(LauncherGuide.of(Launcher("com.android.launcher3", isSystemApp = true)))
    }

    @Test
    fun `T4_2 Nova 와 Lawnchair 는 제조사와 상관없이 자기 줄`() {
        val nova = guide("com.teslacoilsw.launcher")
        assertEquals("런처 열기", nova.button)
        assertEquals("com.teslacoilsw.launcher", nova.packageName)
        val lawnchair = guide("app.lawnchair")
        assertEquals("런처 열기", lawnchair.button)
        assertEquals("app.lawnchair", lawnchair.packageName)
        for (maker in MakerGuide.entries) {
            assertEquals(
                "Nova 설정의 제스처에서 두 번 탭을 화면 잠금으로 정해 주세요.\n$fingerprint",
                nova.description(maker),
            )
            assertEquals(
                "Lawnchair 설정의 제스처에서 두 번 탭을 화면 끄기로 정해 주세요.\n$fingerprint",
                lawnchair.description(maker),
            )
        }
    }

    @Test
    fun `T4_3 모르는 런처는 그 밖 줄이고 삼성이면 한 줄 더함`() {
        val other = guide("com.example.launcher")
        val text = "런처 설정에서 두 번 터치 잠금을 찾아 켜 주세요. 없으면 기본 런처로 바꿔 주세요.\n$fingerprint"
        assertEquals("홈 앱 설정 열기", other.button)
        assertNull(other.packageName)
        assertEquals(text, other.description(MakerGuide.UNIHERTZ))
        assertEquals(
            "$text\n삼성 기본 런처에서는 빈 곳을 직접 두 번 터치해야 합니다.",
            other.description(MakerGuide.SAMSUNG),
        )
    }
}
