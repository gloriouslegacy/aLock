package app.alock

import app.alock.home.Bounds
import app.alock.home.HomeElement
import app.alock.home.HomeLayout
import app.alock.home.SpotResult
import app.alock.lock.HomeRead
import app.alock.lock.LockTile
import app.alock.lock.RunResult
import app.alock.lock.TileResult
import app.alock.lock.TileScreen
import java.io.File
import java.lang.reflect.Modifier
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** baseline 의 자동 검사. 시험은 app/ 에서 돈다. */
class BoundaryTest {

    private val code = File("src/main/kotlin/app/alock")

    /** 시험을 뺀 모든 빌드 종류의 코드와 매니페스트. */
    private val appFiles = File("src").listFiles().orEmpty()
        .filter { it.name != "test" }
        .flatMap { it.walk() }
        .filter { it.extension in setOf("kt", "java", "xml") }

    private fun files(path: String): List<File> =
        File(code, path).walk().filter { it.isFile }.toList().also { assertTrue("$path 없음", it.isNotEmpty()) }

    private fun assertNoImport(files: List<File>, vararg prefixes: String) {
        val found = files.flatMap { file ->
            file.readLines().filter { line -> prefixes.any { line.startsWith("import $it") } }.map { "${file.name}: $it" }
        }
        assertEquals(emptyList<String>(), found)
    }

    @Test
    fun `판단 코드는 android 를 import 하지 않음`() {
        val pure = listOf(
            "home", "guide", "lock/LockRun.kt", "lock/TileRun.kt", "lock/HomeScreen.kt", "setup/SetupState.kt", "log/RunLog.kt",
        )
        assertNoImport(pure.flatMap(::files), "android.", "androidx.")
    }

    @Test
    fun `setup 은 lock 을 import 하지 않음`() = assertNoImport(files("setup"), "app.alock.lock.")

    @Test
    fun `잠금 명령과 기기 관리자와 인터넷 권한이 없음`() {
        val banned = listOf(
            "GLOBAL_ACTION_LOCK_SCREEN",
            "DevicePolicyManager",
            "DeviceAdmin",
            "DEVICE_ADMIN",
            "android.permission.INTERNET",
        )
        assertTrue(File("src/main/AndroidManifest.xml") in appFiles)
        val found = appFiles.flatMap { file ->
            val text = file.readText()
            banned.filter { it in text }.map { "${file.name}: $it" }
        }
        assertEquals(emptyList<String>(), found)
    }

    /** 예외는 타일 이름과 비교하려고 설명을 읽는 TilePanel 의 한 곳. */
    @Test
    fun `T6_2 화면 요소의 글자와 설명을 읽지 않음`() {
        val banned = Regex(
            "\\b(get)?(text|beforeText|contentDescription|hintText|stateDescription|supplementalDescription|" +
                "tooltipText|paneTitle|containerTitle|title|error|extras|findAccessibilityNodeInfosByText)\\b",
            RegexOption.IGNORE_CASE,
        )
        val readers = appFiles.filter { file ->
            file.extension != "xml" &&
                file.readText().let { "android.view.accessibility" in it || "rootInActiveWindow" in it }
        }
        assertTrue(File(code, "lock/AlockService.kt") in readers)
        val found = readers.flatMap { file -> banned.findAll(file.readText()).map { "${file.name}: ${it.value}" } }
        assertEquals(listOf("TilePanel.kt: contentDescription"), found)
    }

    /** 화면 끄기 순서가 받는 값에 글이 없으므로 `reason` 에도 요소 이름이 들어갈 수 없다. */
    @Test
    fun `T6_2 로그로 가는 결과에 요소 이름을 담을 칸이 없음`() {
        val read = listOf(HomeRead::class.java, HomeLayout::class.java, HomeElement::class.java, Bounds::class.java)
        val results = RunResult::class.java.declaredClasses + SpotResult::class.java.declaredClasses
        assertTrue(RunResult.Ended::class.java in results && SpotResult.Found::class.java in results)
        val safe = setOf(
            "int", "java.lang.Integer", "java.lang.Long", "java.util.List<app.alock.home.HomeElement>",
            "app.alock.home.Bounds", "app.alock.home.ElementKind", "app.alock.home.HomeLayout",
            "app.alock.home.HomeProblem", "app.alock.home.SpotResult", "app.alock.setup.FailKind",
        )
        val others = (read + results).flatMap { type ->
            type.declaredFields.filter { !Modifier.isStatic(it.modifiers) && it.genericType.typeName !in safe }
                .map { "${type.simpleName}.${it.name}" }
        }
        assertEquals(listOf("Ended.reason"), others)
    }

    /** 예외의 글이 로그에 남지 않는 것은 RunLogTest 의 T6_4 가 본다. */
    @Test
    fun `T7_7 타일 실행의 결과와 폰에 시키는 일에 글을 담을 칸이 없음`() {
        val fields = TileResult::class.java.declaredClasses.flatMap { type ->
            type.declaredFields.filter { !Modifier.isStatic(it.modifiers) }.map { it.name to it.type.name }
        }
        val safe = setOf("app.alock.lock.TileEnd", "boolean", "java.lang.Long")
        assertTrue("covered" to "boolean" in fields)
        assertEquals(listOf("error" to "java.lang.Exception"), fields.filter { (_, type) -> type !in safe })

        val methods = listOf(TileScreen::class.java, LockTile::class.java).flatMap { it.declaredMethods.toList() }
        val types = methods.flatMap { it.parameterTypes.toList() + it.returnType }.map { it.name }.toSet()
        val allowed = setOf(
            // 중단 함수의 자리. 실제 결과는 Boolean 이나 Unit
            "kotlin.coroutines.Continuation", "java.lang.Object",
            "boolean", "void", "kotlinx.coroutines.flow.StateFlow", "app.alock.lock.LockTile",
        )
        assertEquals(emptySet<String>(), types - allowed)
    }

    @Test
    fun `T7_7 타일 이름은 TilePanel 안에서 비교에만 쓰고 로그에 넘기지 않음`() {
        val panel = File(code, "lock/TilePanel.kt").readText()
        val nameReader = "private fun tileLabel("
        assertTrue(nameReader in panel)
        assertEquals(listOf("TilePanel.kt"), appFiles.filter { "tileLabel" in it.readText() }.map { it.name })
        val logged = Regex("\\.write\\((.*)\\)").findAll(panel).map { it.groupValues[1].substringAfter("newRunId(), ") }
        val values = "\"result\" to \"failed\", \"reason\" to e.javaClass.simpleName"
        assertEquals(listOf("\"tile_label\", $values", "\"tile_cover\", $values"), logged.toList())
        // 위에서는 한 줄짜리만 잡힌다
        assertEquals(2, Regex("\\.write\\w*\\(|\\bLog\\.").findAll(panel).count())
    }

    /** 안내 화면은 lock 을 모르고(위 시험) 화면 끄기는 LockActivity 만 시작하므로, 바로 열면 F2 와 F7 이 돌지 않는다. */
    @Test
    fun `T5_1 길게 누르기와 접근성 설정은 안내 화면을 바로 엶`() {
        val starters = appFiles.filter { Regex("\\b(lockRun|tileRun)\\.run\\(") in it.readText() }
        assertEquals(listOf("LockActivity.kt"), starters.map { it.name })

        fun values(file: String, tag: String, attribute: String): List<String> {
            val tags = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main", file))
                .getElementsByTagName(tag)
            return (0 until tags.length).map { (tags.item(it) as Element).getAttribute(attribute) }
        }
        val setup = listOf("app.alock.setup.SetupActivity")
        assertEquals(setup, values("res/xml/shortcuts.xml", "intent", "android:targetClass"))
        assertEquals(setup, values("res/xml/accessibility_service.xml", "accessibility-service", "android:settingsActivity"))
        assertTrue("@xml/shortcuts" in values("AndroidManifest.xml", "meta-data", "android:resource"))
    }

    @Test
    fun `T5_2 LAUNCHER 진입점은 LockActivity 하나`() {
        val launchers = appFiles.filter { it.name == "AndroidManifest.xml" }.flatMap { manifest ->
            val categories = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(manifest)
                .getElementsByTagName("category")
            (0 until categories.length).map { categories.item(it) as Element }
                .filter { it.getAttribute("android:name") == "android.intent.category.LAUNCHER" }
                .map { (it.parentNode.parentNode as Element).getAttribute("android:name") }
        }
        assertEquals(listOf(".lock.LockActivity"), launchers)
    }
}
