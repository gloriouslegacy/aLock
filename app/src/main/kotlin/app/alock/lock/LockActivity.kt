package app.alock.lock

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import app.alock.home.SpotResult
import app.alock.log.HasRunLog
import app.alock.log.Level
import app.alock.log.newRunId
import app.alock.setup.FailKind
import app.alock.setup.SetupActivity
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
                report(run, lockOrFail(run, fromLauncher))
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
        RunResult.Ended(FailKind.CHECK_FAILED, "error")
    }

    private fun report(run: String, result: RunResult) {
        writeResult(run, result)
        val fail = (result as? RunResult.Ended)?.fail
        if (fail != null || result == RunResult.NotReady) {
            // 홈으로 간 뒤에는 서비스만 화면을 열 수 있다. 서비스가 없으면 이 화면이 아직 떠 있다
            SetupActivity.open(AlockService.connected.value ?: application, fail, run)
        }
    }

    /** 서비스가 연결되면 바로 닫는다. 먼저 닫으면 연결되지 않았을 때 안내 화면을 못 열 수 있다. */
    private suspend fun lock(run: String, fromLauncher: Boolean): RunResult = coroutineScope {
        val start = SystemClock.elapsedRealtime()
        val ready = readSetupState(application, log, run, fail = null).isReady
        if (ready && fromLauncher) delay(start + LAUNCH_MS - SystemClock.elapsedRealtime())
        val closing = launch {
            if (ready) {
                AlockService.connected.filterNotNull().first()
                finish()
            }
        }
        // 홈 화면 읽기가 스레드를 막는다
        withContext(Dispatchers.Default) { AlockService.lockRun.run(ready, fromLauncher) }.also { closing.cancel() }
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
    }
}
