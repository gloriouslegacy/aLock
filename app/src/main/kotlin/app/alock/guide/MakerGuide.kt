package app.alock.guide

/**
 * 제조사마다 다른 잠금 기능 안내. [settingsAction] 은 설정 화면을 여는 인텐트 동작.
 * 켜짐 값은 [systemProperty] 나 [systemSetting] 에 있고, 둘 다 없으면 읽지 않는다.
 */
enum class MakerGuide(
    private val manufacturer: String?,
    val button: String,
    val settingsAction: String,
    val path: String,
    val systemProperty: String? = null,
    val systemSetting: String? = null,
) {
    UNIHERTZ(
        manufacturer = "Unihertz",
        button = "디스플레이 설정 열기",
        settingsAction = "android.settings.DISPLAY_SETTINGS",
        path = "설정 > 디스플레이",
        systemProperty = "persist.sys.touch_double_tap_key",
    ),
    SAMSUNG(
        manufacturer = "samsung",
        button = "설정 열기",
        settingsAction = "android.settings.SETTINGS",
        path = "설정 > 유용한 기능 > 모션 및 제스처",
        systemSetting = "double_tap_to_sleep",
    ),
    OTHER(
        manufacturer = null,
        button = "설정 열기",
        settingsAction = "android.settings.SETTINGS",
        path = "설정에서 '두 번 터치' 또는 '두 번 탭'을 검색해 주세요. 이 기능이 없는 폰에서는 화면이 꺼지지 않습니다.",
    );

    companion object {
        /** [manufacturer] 는 Build.MANUFACTURER. 대소문자는 가리지 않는다. */
        fun of(manufacturer: String): MakerGuide =
            entries.find { it.manufacturer.equals(manufacturer, ignoreCase = true) } ?: OTHER
    }
}
