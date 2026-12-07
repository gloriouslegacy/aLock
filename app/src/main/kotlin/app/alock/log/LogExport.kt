package app.alock.log

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** [message] 는 화면에 보일 문구. 공유 창이 열렸으면 null. */
enum class ExportResult(val message: String?) {
    OPENED(null),
    NO_LOG("내보낼 로그가 없습니다."),
    NO_APP("공유할 앱이 없습니다."),
}

/** 로그를 zip 하나로 묶어 공유 창을 연다. zip 을 못 쓰면(저장 공간 부족 등) IOException 을 던진다. */
fun exportLogs(activity: Activity, log: RunLog, run: String): ExportResult {
    val send = Intent(Intent.ACTION_SEND).setType("application/zip")
    // 공유 창은 받을 앱이 없어도 열리므로 먼저 센다
    val canShare = activity.packageManager
        .queryIntentActivities(send, PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty()
    // res/xml/export_paths.xml 이 이 폴더만 공유한다
    val zip = File(activity.cacheDir, "export/alock-logs.zip")
    val result = log.withFiles { files ->
        exportResult(files, canShare).also { if (it == ExportResult.OPENED) zipFiles(files, zip) }
    }
    if (result == ExportResult.OPENED) {
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.export", zip)
        send.putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        activity.startActivity(Intent.createChooser(send, null))
    }
    log.write(Level.INFO, run, "export", "result" to result.name.lowercase())
    return result
}

internal fun exportResult(files: List<File>, canShare: Boolean): ExportResult = when {
    files.isEmpty() -> ExportResult.NO_LOG
    !canShare -> ExportResult.NO_APP
    else -> ExportResult.OPENED
}

/** 다 쓴 뒤에 바꿔 넣어, 앞서 공유한 zip 을 읽는 앱이 쓰다 만 파일을 보지 않게 한다. */
internal fun zipFiles(files: List<File>, target: File) {
    Files.createDirectories(target.parentFile!!.toPath())
    val part = File(target.path + ".part")
    ZipOutputStream(part.outputStream().buffered()).use { zip ->
        for (file in files) {
            zip.putNextEntry(ZipEntry(file.name))
            file.inputStream().use { it.copyTo(zip) }
        }
    }
    Files.move(part.toPath(), target.toPath(), REPLACE_EXISTING)
}
