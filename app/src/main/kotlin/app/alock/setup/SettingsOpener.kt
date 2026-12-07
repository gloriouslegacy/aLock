package app.alock.setup

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import app.alock.log.Level
import app.alock.log.RunLog

/** [action] 의 화면을 연다. 못 열면 설정 첫 화면을 열고, 그것도 못 열면 false. */
fun openScreen(activity: Activity, log: RunLog, run: String, action: SetupAction): Boolean =
    openInOrder(action) { start(activity, log, run, it) }

internal fun openInOrder(action: SetupAction, open: (SetupAction) -> Boolean): Boolean =
    listOf(action, SetupAction.OpenSettings(Settings.ACTION_SETTINGS)).distinct().any(open)

private fun start(activity: Activity, log: RunLog, run: String, action: SetupAction): Boolean {
    val intent = when (action) {
        is SetupAction.OpenSettings -> Intent(action.action)
        is SetupAction.OpenApp -> activity.packageManager.getLaunchIntentForPackage(action.packageName)
        SetupAction.GoHome ->
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        SetupAction.Close -> null
    }
    val error = try {
        if (intent == null) "no_intent" else null.also { activity.startActivity(intent) }
    } catch (e: ActivityNotFoundException) {
        e.javaClass.simpleName
    } catch (e: SecurityException) {
        // 제조사가 설정 화면을 다른 앱에 막아 둔 경우
        e.javaClass.simpleName
    }
    val target = intent?.action ?: "none"
    if (error == null) {
        log.write(Level.DEBUG, run, "open_screen", "target" to target, "result" to "opened")
    } else {
        log.write(Level.WARN, run, "open_screen", "target" to target, "result" to "failed", "error" to error)
    }
    return error == null
}
