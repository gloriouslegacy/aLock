package app.alock.log

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME
import java.time.temporal.ChronoUnit.SECONDS
import kotlin.random.Random

enum class Level { DEBUG, INFO, WARN, ERROR }

/** 아이콘을 누를 때마다 하나씩 만드는 4자리 16진수 실행 ID. */
fun newRunId(): String = "%04x".format(Random.nextInt(0x10000))

/** 앱 객체가 구현한다. 다른 패키지는 앱 클래스를 모르고 이 타입으로 로그를 얻는다. */
interface HasRunLog {
    val log: RunLog
}

/**
 * 한 줄에 `시각 레벨 run=<ID> 이벤트 key=value`. 홈 화면 요소의 이름·글자는 넘기지 않는다.
 * [onWriteFailure] 는 처음 쓰기에 실패했을 때 한 번만 불린다.
 */
class RunLog(
    private val dir: File,
    debug: Boolean,
    private val maxBytes: Long = 2L * 1024 * 1024,
    private val maxFiles: Int = 5,
    private val onWriteFailure: (IOException) -> Unit,
) {
    private val minLevel = if (debug) Level.DEBUG else Level.INFO
    private var lastRun = "0000"
    private var failureReported = false

    @Synchronized
    fun write(
        level: Level,
        run: String,
        event: String,
        vararg fields: Pair<String, Any>,
        time: LocalDateTime = LocalDateTime.now(),
    ) {
        lastRun = run
        if (level < minLevel) return
        writeLine(level, run, event, fields.joinToString("") { (key, value) -> " ${clean(key)}=${clean("$value")}" }, time)
    }

    /** [values] 는 [clean] 을 거친 ` key=value` 들. */
    private fun writeLine(level: Level, run: String, event: String, values: String, time: LocalDateTime) {
        val stamp = time.truncatedTo(SECONDS).format(ISO_LOCAL_DATE_TIME)
        try {
            append("$stamp $level run=${clean(run)} ${clean(event)}$values\n".toByteArray())
        } catch (e: IOException) {
            if (!failureReported) onWriteFailure(e)
            failureReported = true
        }
    }

    /** 마지막 실행 ID 로 남긴다. 예외 메시지에는 화면 글자가 섞일 수 있어 종류와 위치만 적는다. */
    @Synchronized
    fun writeCrash(error: Throwable) {
        val causes = generateSequence(error) { it.cause }.take(MAX_CAUSES)
        val stack = causes.joinToString("|") { cause ->
            (listOf(cause.javaClass.name) + cause.stackTrace.take(MAX_FRAMES)).joinToString("<")
        }
        writeLine(Level.ERROR, lastRun, "crash", " stack=${clean(stack, maxLength = Int.MAX_VALUE)}", LocalDateTime.now())
    }

    /** 허용 문자만 남겨 무엇이 와도 한 줄, 한 칸이 되게 한다. */
    private fun clean(text: String, maxLength: Int = MAX_LENGTH) = text.replace(UNSAFE, "_").take(maxLength)

    /** 처리 안 된 예외를 적은 뒤 원래 처리기([next])로 넘긴다. */
    fun crashHandler(next: Thread.UncaughtExceptionHandler?) = Thread.UncaughtExceptionHandler { thread, error ->
        try {
            writeCrash(error)
        } finally {
            next?.uncaughtException(thread, error)
        }
    }

    /** 지금 있는 로그 파일을 넘긴다. [block] 이 끝날 때까지 쓰기와 회전이 멈춘다. */
    @Synchronized
    fun <T> withFiles(block: (List<File>) -> T): T = block((0 until maxFiles).map(::file).filter { it.length() > 0 })

    /** 0 이 현재 파일, 숫자가 클수록 오래된 파일. */
    private fun file(index: Int) = File(dir, if (index == 0) "alock.log" else "alock.$index.log")

    private fun append(line: ByteArray) {
        Files.createDirectories(dir.toPath())
        val current = file(0)
        if (current.length() > 0 && current.length() + line.size > maxBytes) rotate()
        current.appendBytes(line)
    }

    private fun rotate() {
        for (index in maxFiles - 2 downTo 0) {
            val from = file(index)
            if (from.exists()) Files.move(from.toPath(), file(index + 1).toPath(), REPLACE_EXISTING)
        }
    }

    private companion object {
        val UNSAFE = Regex("[^A-Za-z0-9_.:/$,@()<>|-]+")
        const val MAX_LENGTH = 200
        const val MAX_CAUSES = 5
        const val MAX_FRAMES = 20
    }
}
