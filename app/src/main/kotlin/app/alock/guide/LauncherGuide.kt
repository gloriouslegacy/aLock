package app.alock.guide

/** 현재 기본 런처. */
data class Launcher(val packageName: String, val isSystemApp: Boolean) {
    /** 접근성 제스처의 두 번 터치를 받지 않는 것을 실기기에서 확인한 런처. */
    val refusesTouch: Boolean get() = packageName == "com.sec.android.app.launcher"
}

/** 시스템 앱이 아닌 런처의 잠금 기능 안내. [packageName] 이 없으면 버튼이 기본 홈 앱 설정을 연다. */
enum class LauncherGuide(val packageName: String?, val button: String, private val text: String) {
    NOVA(
        "com.teslacoilsw.launcher",
        "런처 열기",
        "Nova 설정의 제스처에서 두 번 탭을 화면 잠금으로 정해 주세요.",
    ),
    LAWNCHAIR(
        "app.lawnchair",
        "런처 열기",
        "Lawnchair 설정의 제스처에서 두 번 탭을 화면 끄기로 정해 주세요.",
    ),
    OTHER(
        null,
        "홈 앱 설정 열기",
        "런처 설정에서 두 번 터치 잠금을 찾아 켜 주세요. 없으면 기본 런처로 바꿔 주세요.",
    );

    fun description(maker: MakerGuide): String = listOfNotNull(
        text,
        "런처의 잠금 방식에 따라 지문·얼굴로 풀리지 않을 수 있습니다.",
        "삼성 기본 런처에서는 빈 곳을 직접 두 번 터치해야 합니다."
            .takeIf { this == OTHER && maker == MakerGuide.SAMSUNG },
    ).joinToString("\n")

    companion object {
        /** 시스템 런처면 null. 제조사 안내를 그대로 쓴다. */
        fun of(launcher: Launcher): LauncherGuide? =
            if (launcher.isSystemApp) null else entries.find { it.packageName == launcher.packageName } ?: OTHER
    }
}
