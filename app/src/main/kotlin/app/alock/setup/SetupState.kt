package app.alock.setup

import app.alock.guide.Launcher
import app.alock.guide.LauncherGuide
import app.alock.guide.MakerGuide

/** 켜짐·꺼짐·모름. */
enum class LockFeature {
    ON, OFF, UNKNOWN;

    companion object {
        /** [value] 는 폰에서 읽은 값 그대로. 값이 없거나 읽기를 거부당했으면 null. */
        fun of(value: String?): LockFeature = when (value) {
            "1" -> ON
            "0" -> OFF
            else -> UNKNOWN
        }
    }
}

/** 버튼이나 항목을 눌렀을 때 할 일. */
sealed interface SetupAction {
    data object Close : SetupAction
    data object GoHome : SetupAction

    /** [action] 은 설정 화면을 여는 인텐트 동작. */
    data class OpenSettings(val action: String) : SetupAction
    data class OpenApp(val packageName: String) : SetupAction
}

data class SetupButton(val text: String, val action: SetupAction)

/** [description] 이 null 이면 설명을 접는다. */
data class SetupItem(
    val title: String,
    val state: LockFeature,
    val description: String?,
    val action: SetupAction,
)

/**
 * 안내 화면에 보일 내용. [isReady] 는 자물쇠 아이콘이 화면 끄기를 시작해도 되는지이고,
 * 고리 모양([isShackleClosed])과 다를 수 있다.
 */
data class SetupState(
    val isReady: Boolean,
    val isShackleClosed: Boolean,
    val title: String,
    val text: String?,
    val items: List<SetupItem>,
    val primary: SetupButton,
) {
    companion object {
        private const val ANDROID_13 = 33
        private val CLOSE = SetupButton("닫기", SetupAction.Close)
        private val GO_HOME = SetupButton("홈 화면으로 가기", SetupAction.GoHome)
        private val HOME_SETTINGS = SetupAction.OpenSettings("android.settings.HOME_SETTINGS")
        private val ACCESSIBILITY =
            SetupButton("접근성 설정 열기", SetupAction.OpenSettings("android.settings.ACCESSIBILITY_SETTINGS"))

        /**
         * [makerFeature] 는 제조사 값에서 읽은 잠금 기능 상태. 시스템 앱이 아닌 런처면 쓰지 않는다.
         * [launcher] 는 기본 런처가 없거나 못 읽었으면 null.
         */
        fun of(
            accessibilityOn: Boolean,
            makerFeature: LockFeature,
            maker: MakerGuide,
            sdk: Int,
            launcher: Launcher?,
            fail: FailKind?,
        ): SetupState {
            val launcherGuide = launcher?.let(LauncherGuide::of)
            val feature = if (launcherGuide == null) makerFeature else LockFeature.UNKNOWN
            val refusesTouch = launcher?.refusesTouch == true
            val lockButton = lockButton(maker, launcherGuide)

            val lockDescription = launcherGuide?.description(maker)
                ?: "${maker.path}\n해당 기능이 활성화되어 있어야 잠금 기능이 작동합니다."
            val lockItem = SetupItem(
                title = "두 번 터치로 화면 끄기",
                state = feature,
                description = lockDescription.takeIf { feature != LockFeature.ON || fail == FailKind.STAYED_ON },
                action = lockButton.action,
            )
            val items = if (refusesTouch) listOf(lockItem) else listOf(lockItem, accessibilityItem(accessibilityOn, sdk))
            val isReady = accessibilityOn && feature != LockFeature.OFF && launcher != null && !refusesTouch

            fun state(closed: Boolean, title: String, text: String?, primary: SetupButton) =
                SetupState(isReady, closed, title, text, items, primary)

            return when {
                launcher == null ->
                    state(false, "기본 홈 앱을 먼저 정해 주세요", null, SetupButton("홈 앱 설정 열기", HOME_SETTINGS))
                fail == FailKind.NO_SPOT ->
                    state(true, "홈 화면에 빈 곳이 없습니다", "아이콘이나 위젯을 하나 옮겨 주세요.", GO_HOME)
                fail == FailKind.CHECK_FAILED ->
                    state(true, "홈 화면을 확인하지 못했습니다", "자물쇠 아이콘을 다시 눌러 주세요.", CLOSE)
                fail == FailKind.STAYED_ON -> state(
                    false,
                    "화면이 꺼지지 않았습니다",
                    "두 번 터치 기능이 켜져 있는지 확인해 주세요. " +
                        "이미 켜져 있으면 이 런처가 앱의 터치를 받지 않는 것일 수 있습니다.",
                    lockButton,
                )
                feature == LockFeature.OFF && (accessibilityOn || refusesTouch) ->
                    state(false, "두 번 터치를 켜 주세요", null, lockButton)
                refusesTouch -> state(
                    true,
                    "빈 곳을 직접 두 번 터치해 주세요",
                    "이 폰의 홈 화면은 앱이 대신 하는 터치를 받지 않습니다.",
                    GO_HOME,
                )
                feature == LockFeature.OFF -> state(false, "두 가지를 켜 주세요", null, lockButton)
                !accessibilityOn && feature == LockFeature.ON ->
                    state(false, "접근성 권한을 켜 주세요", null, ACCESSIBILITY)
                !accessibilityOn -> state(false, "두 가지를 확인해 주세요", null, ACCESSIBILITY)
                feature == LockFeature.ON -> state(true, "준비가 끝났습니다", null, CLOSE)
                else -> state(true, "준비가 끝났습니다", "화면이 꺼지지 않으면 두 번 터치 설정을 확인해 주세요.", CLOSE)
            }
        }

        private fun lockButton(maker: MakerGuide, launcherGuide: LauncherGuide?): SetupButton {
            if (launcherGuide == null) return SetupButton(maker.button, SetupAction.OpenSettings(maker.settingsAction))
            val action = launcherGuide.packageName?.let(SetupAction::OpenApp) ?: HOME_SETTINGS
            return SetupButton(launcherGuide.button, action)
        }

        private fun accessibilityItem(on: Boolean, sdk: Int): SetupItem {
            val description = listOfNotNull(
                "빠른 설정의 잠금 타일을 누르거나 홈 화면의 빈 곳을 두 번 터치하는 데만 씁니다. " +
                    "화면 내용을 저장하거나 보내지 않습니다. 바로가기는 켜지 않아도 됩니다.",
                "켤 수 없으면 앱 정보의 메뉴에서 '제한된 설정 허용'을 누른 뒤 다시 켜 주세요."
                    .takeIf { sdk >= ANDROID_13 },
            ).joinToString("\n")
            return SetupItem(
                title = "접근성 권한",
                state = if (on) LockFeature.ON else LockFeature.OFF,
                description = description.takeIf { !on },
                action = ACCESSIBILITY.action,
            )
        }
    }
}
