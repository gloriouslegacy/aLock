package app.alock

import android.app.Application
import android.content.pm.ApplicationInfo
import android.util.Log
import app.alock.log.HasRunLog
import app.alock.log.Level
import app.alock.log.RunLog
import app.alock.log.newRunId
import java.io.File

class AlockApp : Application(), HasRunLog {

    override lateinit var log: RunLog
        private set

    override fun onCreate() {
        super.onCreate()
        val debug = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        log = RunLog(File(filesDir, "logs"), debug) { Log.w("aLock", "log_write result=failed", it) }
        Thread.setDefaultUncaughtExceptionHandler(log.crashHandler(Thread.getDefaultUncaughtExceptionHandler()))
        log.write(Level.INFO, newRunId(), "app_start")
    }
}
