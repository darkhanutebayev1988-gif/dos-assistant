package kz.utebayev.offlineassistant.core

import android.app.Application
import android.content.Context
import kz.utebayev.offlineassistant.core.android.Notifications
import kz.utebayev.offlineassistant.core.crash.CrashHandler

class CoreApp : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // As early as possible so that even ContentProvider/androidx.startup failures are captured.
        runCatching { CrashHandler.install(base) }
    }

    override fun onCreate() {
        super.onCreate()
        runCatching { kz.utebayev.offlineassistant.core.android.Foreground.install(this) }
        runCatching { kz.utebayev.offlineassistant.core.voice.AsrPipeline.init(this) }
        try {
            Notifications.ensureChannels(this)
        } catch (t: Throwable) {
            CrashHandler.recordNonFatal(this, "Application.onCreate/notification channels", t)
        }
    }
}
