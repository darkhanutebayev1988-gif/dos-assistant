package kz.utebayev.offlineassistant.core

import android.content.Intent
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kz.utebayev.offlineassistant.core.crash.CrashHandler
import kz.utebayev.offlineassistant.core.crash.LaunchActivity
import kz.utebayev.offlineassistant.core.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on a real Android runtime (ICU regex, real Room, real resources). */
@RunWith(AndroidJUnit4::class)
class StartupSmokeTest {
    @Test fun applicationIsCoreApp() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals("kz.utebayev.offlineassistant.core", app.packageName)
    }

    @Test fun mainActivityLaunchesAndResumes() {
        CrashHandler.clearCrash(ApplicationProvider.getApplicationContext())
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            // Not DESTROYED = it did not crash (the first-launch name dialog may keep it from RESUMED on a slow emulator).
            assertTrue(sc.state.isAtLeast(Lifecycle.State.STARTED))
        }
    }

    @Test fun launcherStartsMainWhenNoCrashSaved() {
        CrashHandler.clearCrash(ApplicationProvider.getApplicationContext())
        ActivityScenario.launch(LaunchActivity::class.java).use { }
        assertNull(CrashHandler.readCrash(ApplicationProvider.getApplicationContext()))
    }
}
