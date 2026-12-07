package app.alock

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import app.alock.lock.AlockService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.withTimeoutOrNull

/** baseline §7 확인용. F2 가 끝나면 지운다. cmd 없이 열리면 open 확인에서 서비스가 연 화면이다. */
class SpikeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        if (hasFocus && !isFinishing) shownAt?.complete(now())
    }

    private fun handle(intent: Intent) {
        val cmd = intent.getStringExtra("cmd") ?: return
        val x = intent.getIntExtra("x", -1)
        val y = intent.getIntExtra("y", -1)
        val delayMs = intent.getIntExtra("delay", -1).toLong()
        val service = AlockService.instance
        when {
            cmd == "read" -> readAll(contentResolver)
            service == null -> log("$cmd result=no_service")
            cmd == "tap" && x >= 0 && y >= 0 -> scope.launch { tap(service, x.toFloat(), y.toFloat()) }
            cmd == "open" && delayMs >= 0 -> scope.launch { open(service, delayMs) }
            else -> log("$cmd result=bad_args")
        }
        finish()
    }

    private companion object {
        const val HOME_LIMIT_MS = 2_000L
        const val SETTLE_MS = 500L
        const val OFF_LIMIT_MS = 2_000L
        const val SHOWN_LIMIT_MS = 10_000L

        // 화면이 닫힌 뒤에도 확인이 이어져야 해서 Activity 에 묶지 않는다
        val scope = MainScope()
        var shownAt: CompletableDeferred<Long>? = null

        fun now() = SystemClock.elapsedRealtime()

        fun log(line: String) {
            Log.i("AlockSpike", line)
        }

        fun readAll(resolver: ContentResolver) {
            read("system double_tap_to_sleep") { Settings.System.getString(resolver, "double_tap_to_sleep") }
            read("secure double_tap_to_wake") { Settings.Secure.getString(resolver, "double_tap_to_wake") }
            read("secure double_tap_to_sleep") { Settings.Secure.getString(resolver, "double_tap_to_sleep") }
        }

        fun read(name: String, get: () -> String?) {
            val value = try {
                "value=${get()}"
            } catch (e: SecurityException) {
                "error=${e.javaClass.simpleName}"
            }
            log("read $name $value")
        }

        /** 홈으로 보내고 기본 런처가 앞에 나올 때까지 걸린 ms. 2초 안에 안 나오면 null. */
        suspend fun goHome(service: AlockService, launcher: String): Long? {
            val start = now()
            service.goHome()
            return withTimeoutOrNull(HOME_LIMIT_MS) {
                while (!service.isInFront(launcher)) delay(50)
                now() - start
            }
        }

        fun launcherOf(context: Context): String {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            return context.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName.orEmpty()
        }

        suspend fun tap(service: AlockService, x: Float, y: Float) {
            val launcher = launcherOf(service)
            val homeMs = goHome(service, launcher)
            delay(SETTLE_MS) // 홈으로 가는 움직임이 끝난 뒤 다시 확인한다
            if (homeMs == null || !service.isInFront(launcher)) {
                log("tap result=not_home touched=false")
                return
            }
            val offAt = CompletableDeferred<Long>()
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    offAt.complete(now())
                }
            }
            service.registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
            try {
                coroutineScope {
                    val start = now()
                    val gesture = async { (if (service.doubleTap(x, y)) "completed" else "cancelled") to now() }
                    val off = withTimeoutOrNull(OFF_LIMIT_MS) { offAt.await() }
                    val end = withTimeoutOrNull(OFF_LIMIT_MS) { gesture.await() }
                    gesture.cancel()
                    val first = when {
                        off == null -> "gesture"
                        end == null || off < end.second -> "off"
                        else -> "gesture"
                    }
                    log(
                        "tap result=${if (off == null) "still_on" else "off"} offMs=${off?.minus(start)} " +
                            "gesture=${end?.first} gestureMs=${end?.second?.minus(start)} " +
                            "first=$first homeMs=$homeMs",
                    )
                }
            } finally {
                service.unregisterReceiver(receiver)
            }
        }

        suspend fun open(service: AlockService, delayMs: Long) {
            val homeAt = now()
            if (goHome(service, launcherOf(service)) == null) {
                log("open delayMs=$delayMs result=not_home")
                return
            }
            delay(homeAt + delayMs - now())
            val shown = CompletableDeferred<Long>()
            shownAt = shown
            val startAt = now()
            service.startActivity(
                Intent(service, SpikeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            val at = withTimeoutOrNull(SHOWN_LIMIT_MS) { shown.await() }
            log(
                "open delayMs=$delayMs result=${if (at == null) "not_shown" else "shown"} " +
                    "startedAfterHomeMs=${startAt - homeAt} shownAfterStartMs=${at?.minus(startAt)}",
            )
        }
    }
}
