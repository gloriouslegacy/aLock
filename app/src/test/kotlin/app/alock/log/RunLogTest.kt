package app.alock.log

import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RunLogTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val dir by lazy { File(temp.root, "logs") }
    private val current by lazy { File(dir, "alock.log") }

    private fun log(debug: Boolean = false, maxBytes: Long = 1000, maxFiles: Int = 5) =
        RunLog(dir, debug, maxBytes, maxFiles) { throw it }

    /** 한 줄이 상한보다 커서 줄마다 회전한다. */
    private fun rotatedLog(lines: Int) = log(maxBytes = 10, maxFiles = 3).also { log ->
        for (n in 1..lines) log.write(Level.INFO, "3f2a", "tap", "n" to n)
    }

    @Test
    fun `T6_1 상한을 넘으면 회전하고 초과분은 지운다`() {
        rotatedLog(lines = 5)

        assertEquals(setOf("alock.log", "alock.1.log", "alock.2.log"), dir.list()!!.toSet())
        assertTrue(current.readText().endsWith(" n=5\n"))
        assertTrue(File(dir, "alock.1.log").readText().endsWith(" n=4\n"))
        assertTrue(File(dir, "alock.2.log").readText().endsWith(" n=3\n"))
    }

    @Test
    fun `T6_1 상한까지는 같은 파일에 쓴다`() {
        val time = LocalDateTime.of(2026, 12, 7, 19, 40)
        val lineBytes = "2026-12-07T19:40:00 INFO run=3f2a tap\n".length
        val log = log(maxBytes = lineBytes * 2L)

        repeat(3) { log.write(Level.INFO, "3f2a", "tap", time = time) }

        assertEquals(lineBytes * 2L, File(dir, "alock.1.log").length())
        assertEquals(lineBytes.toLong(), current.length())
    }

    @Test
    fun `T6_3 릴리스에는 DEBUG 가 없고 디버그에는 있다`() {
        log(debug = false).write(Level.DEBUG, "3f2a", "ignored")
        assertFalse(current.exists())

        log(debug = true).write(Level.DEBUG, "3f2a", "ignored")
        assertTrue(current.readText().contains(" DEBUG run=3f2a ignored"))
    }

    @Test
    fun `T6_4 처리 안 된 예외를 마지막 줄에 쓴 뒤 원래 처리기로 넘긴다`() {
        val log = log(maxBytes = 100_000)
        log.write(Level.INFO, "3f2a", "tap")
        val error = IllegalStateException("화면 글자", IOException("화면 글자"))
        var lastLine = ""
        var passed: Throwable? = null
        val handler = log.crashHandler { _, e ->
            lastLine = current.readLines().last()
            passed = e
        }

        Thread { throw error }.apply { uncaughtExceptionHandler = handler }.apply { start() }.join()

        assertEquals(error, passed)
        assertTrue(lastLine, lastLine.contains(" ERROR run=3f2a crash stack=java.lang.IllegalStateException<"))
        assertTrue(lastLine, lastLine.contains("|java.io.IOException<"))
        assertFalse(lastLine, lastLine.contains("글자"))
    }

    @Test
    fun `T6_5 첫 실행에 폴더와 파일을 만들고 명세 형식으로 쓴다`() {
        assertFalse(dir.exists())

        log().write(
            Level.INFO, "3f2a", "tap", "result" to "screen_off",
            time = LocalDateTime.of(2026, 12, 7, 19, 40, 12, 345),
        )

        assertEquals("2026-12-07T19:40:12 INFO run=3f2a tap result=screen_off\n", current.readText())
    }

    @Test
    fun `T6_6 내보낸 zip 에 현재 파일이 모두 들어간다`() {
        val zip = File(temp.root, "export/alock-logs.zip")

        rotatedLog(lines = 3).withFiles { zipFiles(it, zip) }

        val zipped = ZipFile(zip).use { file ->
            file.entries().asSequence().associate { it.name to file.getInputStream(it).reader().readText() }
        }
        assertEquals(3, zipped.size)
        assertEquals(dir.listFiles()!!.associate { it.name to it.readText() }, zipped)
        assertEquals(listOf(zip.name), zip.parentFile!!.list()!!.toList())
    }

    @Test
    fun `T6_7 로그 없음과 공유할 앱 없음의 문구`() {
        val log = log()
        assertEquals("내보낼 로그가 없습니다.", log.withFiles { exportResult(it, canShare = true) }.message)

        log.write(Level.INFO, "3f2a", "tap")
        assertEquals("공유할 앱이 없습니다.", log.withFiles { exportResult(it, canShare = false) }.message)
        assertNull(log.withFiles { exportResult(it, canShare = true) }.message)
    }

    @Test
    fun `어느 칸에 줄바꿈과 제어문자와 공백이 와도 한 줄이고 값은 200자까지다`() {
        val log = log(maxBytes = 100_000)
        val time = LocalDateTime.of(2026, 12, 7, 19, 40)
        val unsafe = listOf("\n", "\r\n", " ", " ", "\u0085", "\u0000", "\u001b", "\t", " ", " ", "　")

        for (c in unsafe) log.write(Level.INFO, "3f${c}2a", "t${c}ap", "k${c}ey" to "12,-3${c}b", time = time)
        log.write(Level.INFO, "3f2a", "tap", "key" to "a".repeat(201), time = time)

        val line = "2026-12-07T19:40:00 INFO run=3f_2a t_ap k_ey=12,-3_b\n"
        val longLine = "2026-12-07T19:40:00 INFO run=3f2a tap key=${"a".repeat(200)}\n"
        assertEquals(line.repeat(unsafe.size) + longLine, current.readText())
    }

    @Test
    fun `쓰기에 실패해도 계속하고 한 번만 알린다`() {
        dir.writeText("폴더 자리에 파일")
        var failures = 0
        val log = RunLog(dir, debug = false) { failures++ }

        repeat(2) { log.write(Level.INFO, "3f2a", "tap") }

        assertEquals(1, failures)
    }
}
