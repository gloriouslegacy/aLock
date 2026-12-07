package app.alock

import java.io.File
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
        val pure = listOf("home", "guide", "lock/LockRun.kt", "lock/HomeScreen.kt", "setup/SetupState.kt", "log/RunLog.kt")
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
