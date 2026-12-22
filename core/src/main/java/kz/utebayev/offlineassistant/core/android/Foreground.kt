package kz.utebayev.offlineassistant.core.android

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.lang.ref.WeakReference

/** The Activity currently in the foreground, so phone actions start from an Activity context (MIUI blocks background starts). */
object Foreground {
    private var ref: WeakReference<Activity>? = null
    fun activity(): Activity? = ref?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
    /** Last activity that was resumed, even if it is paused now (e.g. while a system prompt closes). */
    private var last: WeakReference<Activity>? = null
    fun lastActivity(): Activity? = activity() ?: last?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }

    /** Journal sink set by the ViewModel: (event, detail). */
    @Volatile var journal: ((String, String) -> Unit)? = null
    @Volatile private var watchUntil = 0L
    @Volatile private var watchStart = 0L
    /** Log onPause/onResume of our activities for the next [ms] milliseconds. */
    fun watch(ms: Long) { watchStart = android.os.SystemClock.elapsedRealtime(); watchUntil = watchStart + ms }
    private fun note(ev: String, a: Activity) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now <= watchUntil) journal?.invoke(ev, a.javaClass.simpleName + " +" + (now - watchStart) + "ms")
    }

    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: Activity) { ref = WeakReference(a); last = WeakReference(a); note("onResume", a) }
            override fun onActivityPaused(a: Activity) { if (ref?.get() === a) ref = null; note("onPause", a) }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) { if (ref?.get() === a) ref = null }
        })
    }
}
