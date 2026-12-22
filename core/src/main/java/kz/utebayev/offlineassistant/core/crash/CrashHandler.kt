package kz.utebayev.offlineassistant.core.crash

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Pure formatting, unit-testable. */
object CrashReportFormat {
    fun stackTrace(t: Throwable): String = StringWriter().also { t.printStackTrace(PrintWriter(it)) }.toString()

    fun format(time: Long, threadName: String, t: Throwable, device: String): String {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date(time))
        return "Time: " + ts + "\nThread: " + threadName + "\nDevice: " + device + "\n\n" + stackTrace(t)
    }
}

/**
 * Local-only crash capture. Writes the stack trace to app-private storage; shown on next launch by LaunchActivity.
 * Nothing is ever sent anywhere (core has no INTERNET).
 */
object CrashHandler {
    private const val CRASH = "last_crash.txt"
    private const val NONFATAL = "nonfatal.txt"
    private const val MAX_BYTES = 64 * 1024

    private fun dir(ctx: Context): File = File(ctx.applicationContext.filesDir ?: ctx.filesDir, "crash").also { it.mkdirs() }

    fun deviceInfo(): String =
        Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"

    fun install(ctx: Context) {
        val app = ctx.applicationContext ?: ctx
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val text = CrashReportFormat.format(System.currentTimeMillis(), thread.name, error, deviceInfo())
                File(dir(app), CRASH).writeText(text.take(MAX_BYTES))
                Log.e("OfflineAssistant", "Uncaught exception saved to " + CRASH, error)
            } catch (_: Throwable) {
            }
            if (previous != null) previous.uncaughtException(thread, error)
            else { android.os.Process.killProcess(android.os.Process.myPid()); System.exit(10) }
        }
    }

    fun readCrash(ctx: Context): String? = runCatching {
        File(dir(ctx), CRASH).takeIf { it.isFile && it.length() > 0 }?.readText()
    }.getOrNull()

    fun clearCrash(ctx: Context) {
        runCatching {
            val f = File(dir(ctx), CRASH)
            if (f.exists()) f.renameTo(File(dir(ctx), "previous_crash.txt"))
        }
    }

    /** A subsystem failed but the app keeps running in an error state. */
    fun recordNonFatal(ctx: Context, where: String, t: Throwable) {
        Log.e("OfflineAssistant", "Non-fatal failure in " + where, t)
        runCatching {
            val f = File(dir(ctx), NONFATAL)
            val entry = "== " + where + " @ " + System.currentTimeMillis() + "\n" + CrashReportFormat.stackTrace(t) + "\n"
            val old = if (f.exists() && f.length() < MAX_BYTES) f.readText() else ""
            f.writeText(old + entry)
        }
    }

    fun readNonFatal(ctx: Context): String? = runCatching {
        File(dir(ctx), NONFATAL).takeIf { it.isFile && it.length() > 0 }?.readText()
    }.getOrNull()
}
