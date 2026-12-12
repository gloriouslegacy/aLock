package app.alock.lock

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import app.alock.home.SpotResult
import app.alock.log.HasRunLog
import app.alock.log.Level
import app.alock.log.newRunId
import app.alock.setup.FailKind
import app.alock.setup.SetupActivity
import app.alock.setup.isAccessibilityOn
import app.alock.setup.readSetupState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 자물쇠 아이콘. 보이는 것 없이 화면 끄기를 시작하고, 안 되면 안내 화면을 연다. */
class LockActivity : Activity() {

    private val log get() = (application as HasRunLog).log

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        press()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        press()
    }

    private fun press() {
        val run = newRunId()
        // onNewIntent 안에서만 새 값이라 여기서 읽는다
        val from = referrer?.host
        val fromLauncher = from != null && from == defaultLauncher(packageManager)
        log.write(Level.INFO, run, "lock_start", "fromLauncher" to fromLauncher)
        scope.launch {
            // 여기서 앱이 죽으면 접근성 서비스도 함께 죽는다
            try {
                openSetupIfFailed(run, lockOrFail(run, fromLauncher))
            } catch (e: Exception) {
                log.writeCrash(e)
            } finally {
                finish()
            }
        }
    }

    private suspend fun lockOrFail(run: String, fromLauncher: Boolean): RunResult = try {
        lock(run, fromLauncher)
    } catch (e: Exception) {
        log.writeCrash(e)
        // 홈 이동 직후에 안내 화면을 열면 늦게 나온 홈이 덮는다
        delay(HOME_SETTLE_MS)
        RunResult.Ended(FailKind.CHECK_FAILED, "error").also { writeResult(run, it) }
    }

    private fun openSetupIfFailed(run: String, result: RunResult) {
        val fail = (result as? RunResult.Ended)?.fail
        if (fail != null || result == RunResult.NotReady) {
            // 홈으로 간 뒤에는 서비스만 화면을 열 수 있다. 서비스가 없으면 이 화면이 아직 떠 있다
            SetupActivity.open(AlockService.connected.value ?: application, fail, run)
        }
    }

    /**
     * 잠금 타일로 끄고(F7) 안 되면 두 번 터치로 끈다(F2). 둘을 합쳐 한 번에 하나만 돈다. 나누면 두 번 터치가 도는
     * 동안 다시 눌렀을 때 가림막과 패널이 또 뜬다.
     */
    private suspend fun lock(run: String, fromLauncher: Boolean): RunResult {
        if (running) return RunResult.Busy.also { writeResult(run, it) }
        running = true
        try {
            val start = SystemClock.elapsedRealtime()
            val ready = readSetupState(application, log, run, fail = null).isReady
            val offCount = AlockService.connected.value?.screenOffCount?.value ?: 0
            val tile = runTile(run)
            when (tile?.end?.next) {
                TileNext.DONE -> return RunResult.Ended()
                TileNext.CHECK_FAILED -> return RunResult.Ended(FailKind.CHECK_FAILED)
                TileNext.FALL_BACK, null -> Unit
            }
            if (ready && fromLauncher) delay(start + LAUNCH_MS - SystemClock.elapsedRealtime())
            val offCountBeforeTile = offCount.takeIf { tile != null }
            return closingOnConnect(ready) { AlockService.lockRun.run(ready, fromLauncher, offCountBeforeTile) }
                .also { writeResult(run, it) }
        } finally {
            running = false
        }
    }

    /** 타일 대상이 아니면 null. */
    private suspend fun runTile(run: String): TileResult.Ended? {
        val target = withContext(Dispatchers.IO) {
            isTileTarget(
                Build.MANUFACTURER,
                Build.VERSION.SDK_INT,
                accessibilityOn = isAccessibilityOn(application),
                hasLabel = hasTileLabel(application),
            )
        }
        val tile = closingOnConnect(target) { AlockService.tileRun.run(target) } as? TileResult.Ended ?: return null
        writeTile(run, tile)
        return tile
    }

    /**
     * [active] 면 서비스가 연결되는 대로 이 화면을 닫는다. 먼저 닫으면 연결되지 않았을 때 안내 화면을 못 열 수 있다.
     * 화면 읽기가 스레드를 막으므로 [block] 은 메인 스레드 밖에서 돈다.
     */
    private suspend fun <T> closingOnConnect(active: Boolean, block: suspend () -> T): T = coroutineScope {
        val closing = launch {
            if (active) {
                AlockService.connected.filterNotNull().first()
                finish()
            }
        }
        withContext(Dispatchers.Default) { block() }.also { closing.cancel() }
    }

    private fun writeTile(run: String, tile: TileResult.Ended) {
        val times = listOf(
            "connectMs" to tile.connectMs,
            "coverMs" to tile.coverMs,
            "findMs" to tile.findMs,
            "offMs" to tile.offMs,
        ).mapNotNull { (key, value) -> value?.let { key to it } }
        log.write(
            if (tile.end == TileEnd.SCREEN_OFF) Level.INFO else Level.WARN, run, "tile",
            "result" to tile.end.name.lowercase(),
            "cover" to tile.covered,
            *times.toTypedArray(),
        )
        tile.error?.let(log::writeCrash)
    }

    private fun writeResult(run: String, result: RunResult) {
        val ended = result as? RunResult.Ended
        val level = when {
            result == RunResult.Busy -> Level.DEBUG
            ended?.fail == FailKind.CHECK_FAILED || ended?.fail == FailKind.STAYED_ON -> Level.WARN
            else -> Level.INFO
        }
        val name = when (result) {
            RunResult.NotReady -> "not_ready"
            RunResult.Busy -> "busy"
            is RunResult.Ended -> result.fail?.name?.lowercase() ?: "screen_off"
        }
        val spot = ended?.spot
        val found = spot as? SpotResult.Found
        if (spot != null && spot.ignored > 0) log.write(Level.DEBUG, run, "spot", "ignored" to spot.ignored)
        val fields = listOf(
            "result" to name,
            "reason" to ended?.reason,
            "connectMs" to ended?.connectMs,
            "homeMs" to ended?.homeMs,
            "settleMs" to ended?.settleMs,
            "spotMs" to ended?.spotMs,
            "rereadMs" to ended?.rereadMs,
            "readMs" to ended?.readMs,
            "offMs" to ended?.offMs,
            "elements" to ended?.elements,
            "x" to found?.x,
            "y" to found?.y,
        ).mapNotNull { (key, value) -> value?.let { key to it } }
        log.write(level, run, "lock", *fields.toTypedArray())
    }

    private companion object {
        const val HOME_SETTLE_MS = 1000L

        /** 이보다 먼저 홈으로 가면 런처의 앱 여는 움직임이 앱 서랍 닫기를 취소해 서랍이 열린 채 남을 수 있다. */
        const val LAUNCH_MS = 100L

        /** 이 화면이 닫힌 뒤에도 실행이 이어져야 해서 화면에 묶지 않는다. */
        val scope = MainScope()

        /** 화면 끄기가 도는 중인지. 메인 스레드에서만 읽고 쓴다. */
        var running = false
    }
}
