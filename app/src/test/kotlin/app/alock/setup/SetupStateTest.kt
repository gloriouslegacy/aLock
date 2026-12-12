package app.alock.setup

import app.alock.guide.Launcher
import app.alock.guide.MakerGuide
import app.alock.setup.LockFeature.OFF
import app.alock.setup.LockFeature.ON
import app.alock.setup.LockFeature.UNKNOWN
import app.alock.setup.SetupAction.Close
import app.alock.setup.SetupAction.GoHome
import app.alock.setup.SetupAction.OpenApp
import app.alock.setup.SetupAction.OpenSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SetupStateTest {

    private val systemLauncher = Launcher("com.android.launcher3", isSystemApp = true)
    private val samsungLauncher = Launcher("com.sec.android.app.launcher", isSystemApp = true)

    private val display = SetupButton("디스플레이 설정 열기", OpenSettings("android.settings.DISPLAY_SETTINGS"))
    private val settings = SetupButton("설정 열기", OpenSettings("android.settings.SETTINGS"))
    private val accessibility = SetupButton("접근성 설정 열기", OpenSettings("android.settings.ACCESSIBILITY_SETTINGS"))
    private val homeApp = SetupButton("홈 앱 설정 열기", OpenSettings("android.settings.HOME_SETTINGS"))
    private val close = SetupButton("닫기", Close)
    private val goHome = SetupButton("홈 화면으로 가기", GoHome)

    private val lockText = "설정 > 디스플레이\n해당 기능이 활성화되어 있어야 잠금 기능이 작동합니다."
    private val accessibilityText = "빠른 설정의 잠금 타일을 누르거나 홈 화면의 빈 곳을 두 번 터치하는 데만 씁니다. " +
        "화면 내용을 저장하거나 보내지 않습니다. 바로가기는 켜지 않아도 됩니다."

    private fun state(
        feature: LockFeature,
        accessibilityOn: Boolean,
        launcher: Launcher? = systemLauncher,
        maker: MakerGuide = MakerGuide.UNIHERTZ,
        fail: FailKind? = null,
        sdk: Int = 32,
    ) = SetupState.of(accessibilityOn, feature, maker, sdk, launcher, fail)

    private fun SetupState.assertShows(
        ready: Boolean,
        closed: Boolean,
        title: String,
        text: String?,
        primary: SetupButton,
    ) {
        assertEquals(ready, isReady)
        assertEquals(closed, isShackleClosed)
        assertEquals(title, this.title)
        assertEquals(text, this.text)
        assertEquals(primary, this.primary)
    }

    @Test
    fun `T3_1 상태 조합 6개`() {
        state(OFF, false).assertShows(false, false, "두 가지를 켜 주세요", null, display)
        state(OFF, true).assertShows(false, false, "두 번 터치를 켜 주세요", null, display)
        state(ON, false).assertShows(false, false, "접근성 권한을 켜 주세요", null, accessibility)
        state(UNKNOWN, false).assertShows(false, false, "두 가지를 확인해 주세요", null, accessibility)
        state(ON, true).assertShows(true, true, "준비가 끝났습니다", null, close)
        state(UNKNOWN, true).assertShows(
            true, true, "준비가 끝났습니다", "화면이 꺼지지 않으면 두 번 터치 설정을 확인해 주세요.", close,
        )
    }

    @Test
    fun `T3_1 항목은 켜짐이면 설명을 접고 누르면 그 설정을 엶`() {
        assertEquals(
            listOf(
                SetupItem("두 번 터치로 화면 끄기", OFF, lockText, display.action),
                SetupItem("접근성 권한", OFF, accessibilityText, accessibility.action),
            ),
            state(OFF, false).items,
        )
        assertEquals(
            listOf(
                SetupItem("두 번 터치로 화면 끄기", ON, null, display.action),
                SetupItem("접근성 권한", ON, null, accessibility.action),
            ),
            state(ON, true).items,
        )
        assertEquals(lockText, state(UNKNOWN, true).items[0].description)
    }

    @Test
    fun `T3_2 값 없음·거부·예상 밖 값은 모름`() {
        assertEquals(ON, LockFeature.of("1"))
        assertEquals(OFF, LockFeature.of("0"))
        for (value in listOf(null, "", "2", "-1", "true")) assertEquals(UNKNOWN, LockFeature.of(value))
    }

    @Test
    fun `T3_4 실패 종류 3개는 상태 표보다 앞섬`() {
        for (feature in listOf(ON, UNKNOWN)) {
            state(feature, true, fail = FailKind.NO_SPOT).assertShows(
                true, true, "홈 화면에 빈 곳이 없습니다", "아이콘이나 위젯을 하나 옮겨 주세요.", goHome,
            )
            state(feature, true, fail = FailKind.CHECK_FAILED).assertShows(
                true, true, "홈 화면을 확인하지 못했습니다", "자물쇠 아이콘을 다시 눌러 주세요.", close,
            )
            val stayedOn = state(feature, true, fail = FailKind.STAYED_ON)
            stayedOn.assertShows(
                true,
                false,
                "화면이 꺼지지 않았습니다",
                "두 번 터치 기능이 켜져 있는지 확인해 주세요. 이미 켜져 있으면 이 런처가 앱의 터치를 받지 않는 것일 수 있습니다.",
                display,
            )
            assertEquals(lockText, stayedOn.items[0].description)
        }
        assertNull(state(ON, true, fail = FailKind.NO_SPOT).items[0].description)
    }

    @Test
    fun `T3_4 돌아와서 실패 종류를 지우면 상태 표로 돌아감`() {
        state(ON, true, fail = FailKind.STAYED_ON).assertShows(
            true,
            false,
            "화면이 꺼지지 않았습니다",
            "두 번 터치 기능이 켜져 있는지 확인해 주세요. 이미 켜져 있으면 이 런처가 앱의 터치를 받지 않는 것일 수 있습니다.",
            display,
        )
        val returned = state(ON, true, fail = null)
        returned.assertShows(true, true, "준비가 끝났습니다", null, close)
        assertNull(returned.items[0].description)
    }

    @Test
    fun `T3_5 잠금 기능 설정 버튼과 설명은 제조사를 따름`() {
        assertEquals(display, state(OFF, true).primary)
        val samsung = state(OFF, true, maker = MakerGuide.SAMSUNG)
        assertEquals(settings, samsung.primary)
        assertEquals(
            "설정 > 유용한 기능 > 모션 및 제스처\n해당 기능이 활성화되어 있어야 잠금 기능이 작동합니다.",
            samsung.items[0].description,
        )
        assertEquals(settings.action, state(UNKNOWN, true, maker = MakerGuide.OTHER).items[0].action)
    }

    @Test
    fun `T3_6 제한된 설정 글은 Android 13 이상이고 접근성이 꺼졌을 때만`() {
        assertEquals(accessibilityText, state(ON, false, sdk = 32).items[1].description)
        assertEquals(
            "$accessibilityText\n켤 수 없으면 앱 정보의 메뉴에서 '제한된 설정 허용'을 누른 뒤 다시 켜 주세요.",
            state(ON, false, sdk = 33).items[1].description,
        )
        assertNull(state(ON, true, sdk = 33).items[1].description)
    }

    @Test
    fun `T3_7 자동 터치 불가 런처의 두 줄은 접근성과 상관없고 접근성 항목을 숨김`() {
        for (accessibilityOn in listOf(false, true)) {
            fun samsung(feature: LockFeature) =
                state(feature, accessibilityOn, samsungLauncher, MakerGuide.SAMSUNG, sdk = 33)

            samsung(OFF).assertShows(false, false, "두 번 터치를 켜 주세요", null, settings)
            for (feature in listOf(ON, UNKNOWN)) {
                samsung(feature).assertShows(
                    false,
                    true,
                    "빈 곳을 직접 두 번 터치해 주세요",
                    "이 폰의 홈 화면은 앱이 대신 하는 터치를 받지 않습니다.",
                    goHome,
                )
            }
            for (feature in LockFeature.entries) {
                assertEquals(listOf("두 번 터치로 화면 끄기"), samsung(feature).items.map { it.title })
            }
        }
    }

    @Test
    fun `T4_1 시스템 런처는 제조사 값과 안내를 그대로 씀`() {
        val item = state(OFF, true).items[0]
        assertEquals(OFF, item.state)
        assertEquals(lockText, item.description)
    }

    @Test
    fun `T4_2 Nova 와 Lawnchair 는 제조사 값이 꺼짐이어도 모름이고 런처를 엶`() {
        for (packageName in listOf("com.teslacoilsw.launcher", "app.lawnchair")) {
            val launcher = Launcher(packageName, isSystemApp = false)
            val state = state(OFF, true, launcher)
            state.assertShows(
                true, true, "준비가 끝났습니다", "화면이 꺼지지 않으면 두 번 터치 설정을 확인해 주세요.", close,
            )
            assertEquals(UNKNOWN, state.items[0].state)
            assertEquals(OpenApp(packageName), state.items[0].action)
            assertEquals(
                SetupButton("런처 열기", OpenApp(packageName)),
                state(OFF, true, launcher, fail = FailKind.STAYED_ON).primary,
            )
        }
    }

    @Test
    fun `T4_3 모르는 런처는 홈 앱 설정을 엶`() {
        val launcher = Launcher("com.example.launcher", isSystemApp = false)
        val state = state(ON, true, launcher, MakerGuide.SAMSUNG, FailKind.STAYED_ON)
        assertEquals(homeApp, state.primary)
        assertEquals(UNKNOWN, state.items[0].state)
        assertEquals(
            "런처 설정에서 두 번 터치 잠금을 찾아 켜 주세요. 없으면 기본 런처로 바꿔 주세요.\n" +
                "런처의 잠금 방식에 따라 지문·얼굴로 풀리지 않을 수 있습니다.\n" +
                "삼성 기본 런처에서는 빈 곳을 직접 두 번 터치해야 합니다.",
            state.items[0].description,
        )
    }

    @Test
    fun `T4_4 기본 런처가 없으면 준비됨이 아니고 홈 앱부터 정함`() {
        for (feature in LockFeature.entries) {
            for (accessibilityOn in listOf(false, true)) {
                state(feature, accessibilityOn, launcher = null)
                    .assertShows(false, false, "기본 홈 앱을 먼저 정해 주세요", null, homeApp)
            }
        }
    }
}
