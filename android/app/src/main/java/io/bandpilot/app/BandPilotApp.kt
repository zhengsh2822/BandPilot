package io.bandpilot.app

import android.app.Application
import android.os.Process
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 全局崩溃记录器。
 *
 * 目标：任何一次闪退都能在机器上留下可读的堆栈，而不是只能靠 adb logcat。
 * 落点：Android/data/io.bandpilot.app.custom/files/crash.txt（应用专属外部目录，无需任何权限；
 * 若外部目录不可用则退回内部 filesDir）。文件按时间累加，超过 256KB 自动滚掉旧内容。
 */
class BandPilotApp : Application() {

    override fun onCreate() {
        super.onCreate()
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { writeCrash(thread.name, error) }
            if (prev != null) {
                prev.uncaughtException(thread, error)
            } else {
                Process.killProcess(Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    private fun writeCrash(threadName: String, error: Throwable) {
        val dir = getExternalFilesDir(null) ?: filesDir
        if (!dir.exists()) dir.mkdirs()
        val f = File(dir, "crash.txt")

        val sw = StringWriter()
        error.printStackTrace(PrintWriter(sw))

        val body = buildString {
            append("===== ")
            append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
            append("  thread=").append(threadName)
            append(" =====\n")
            append(sw.toString())
            append("\n\n")
        }

        // 超过 256KB 就只保留最后一次
        if (f.exists() && f.length() > 256 * 1024) f.writeText(body) else f.appendText(body)
    }
}
