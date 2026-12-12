package app.alock.setup

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import app.alock.guide.Launcher
import app.alock.guide.MakerGuide
import app.alock.log.Level
import app.alock.log.RunLog
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val GETPROP_LIMIT_MS = 1_000L

/** 폰 상태를 지금 읽어 안내 화면 내용과 준비됨을 정한다. */
suspend fun readSetupState(context: Context, log: RunLog, run: String, fail: FailKind?): SetupState =
    withContext(Dispatchers.IO) {
        val start = SystemClock.elapsedRealtime()
        val maker = MakerGuide.of(Build.MANUFACTURER)
        val feature = LockFeature.of(readMakerValue(context, log, run, maker))
        val accessibilityOn = isAccessibilityOn(context)
        val launcher = defaultLauncher(context.packageManager)
        val state = SetupState.of(accessibilityOn, feature, maker, Build.VERSION.SDK_INT, launcher, fail)
        log.write(
            Level.INFO, run, "setup_state",
            "ready" to state.isReady,
            "fail" to (fail?.name ?: "none"),
            "maker" to maker.name,
            "feature" to feature.name,
            "accessibility" to accessibilityOn,
            "launcher" to (launcher?.packageName ?: "none"),
            "ms" to SystemClock.elapsedRealtime() - start,
        )
        state
    }

/** 값이 없거나 못 읽으면 null 이나 빈 글. 둘 다 모름이 된다. */
private fun readMakerValue(context: Context, log: RunLog, run: String, maker: MakerGuide): String? = try {
    when {
        maker.systemProperty != null ->
            systemProperty(log, run, maker.systemProperty).ifEmpty { getprop(maker.systemProperty) }
        maker.systemSetting != null -> Settings.System.getString(context.contentResolver, maker.systemSetting)
        else -> null
    }
} catch (e: IOException) {
    log.write(Level.WARN, run, "maker_value", "result" to "failed", "error" to e.javaClass.simpleName)
    null
} catch (e: SecurityException) {
    log.write(Level.WARN, run, "maker_value", "result" to "denied", "error" to e.javaClass.simpleName)
    null
}

/** getprop 프로세스(Titan 2 에서 약 100ms)보다 빠르다. 공개 API 가 아니라 막히면 빈 글. */
private fun systemProperty(log: RunLog, run: String, name: String): String = try {
    val get = Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
    (get.invoke(null, name) as String).trim()
} catch (e: ReflectiveOperationException) {
    log.write(Level.WARN, run, "maker_value", "result" to "use_getprop", "error" to e.javaClass.simpleName)
    ""
}

private fun getprop(name: String): String {
    val process = ProcessBuilder("getprop", name).start()
    try {
        if (!process.waitFor(GETPROP_LIMIT_MS, TimeUnit.MILLISECONDS)) throw IOException("getprop timeout")
        return process.inputStream.bufferedReader().readText().trim()
    } finally {
        process.destroy()
    }
}

/** 시스템이 서비스를 아직 연결하지 않았어도 설정에서 켜져 있으면 true. */
internal fun isAccessibilityOn(context: Context): Boolean =
    Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        .orEmpty()
        .split(':')
        .any { ComponentName.unflattenFromString(it)?.packageName == context.packageName }

private fun defaultLauncher(packages: PackageManager): Launcher? {
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    val app = packages.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.applicationInfo
    // 기본 런처가 없으면 런처가 아니라 앱을 고르는 시스템 창이 나온다
    val isLauncher = packages.queryIntentActivities(home, PackageManager.MATCH_DEFAULT_ONLY)
        .any { it.activityInfo.packageName == app?.packageName }
    if (app == null || !isLauncher) return null
    return Launcher(app.packageName, app.flags and ApplicationInfo.FLAG_SYSTEM != 0)
}
