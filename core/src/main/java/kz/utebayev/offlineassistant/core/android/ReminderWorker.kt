package kz.utebayev.offlineassistant.core.android

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import kotlinx.coroutines.runBlocking
import kz.utebayev.offlineassistant.core.R
import kz.utebayev.offlineassistant.core.audit.AuditLogger

class ReminderWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        return try { run() } catch (t: Throwable) {
            kz.utebayev.offlineassistant.core.crash.CrashHandler.recordNonFatal(applicationContext, "ReminderWorker", t)
            Result.failure()
        }
    }

    private fun run(): Result {
        val text = inputData.getString(KEY_TEXT).orEmpty()
        val name = CoreSettings(applicationContext).name
        val title = kz.utebayev.offlineassistant.core.android.AppLang.context(applicationContext).getString(R.string.reminder_notification_title) + (if (name != null) " — " + name else "")
        Notifications.show(applicationContext, Notifications.CH_REMINDERS, title, text)
        runBlocking { AuditLogger.get(applicationContext).log("action", "reminder_fired", "chars=" + text.length) }
        return Result.success()
    }
    companion object { const val KEY_TEXT = "text" }
}
