package kz.utebayev.offlineassistant.core.crash

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kz.utebayev.offlineassistant.core.R
import kz.utebayev.offlineassistant.core.ui.MainActivity

/**
 * Launcher activity. Deliberately plain Android Views: no Compose, no ViewModel, no Room, nothing that could fail.
 * If the previous run crashed it shows the saved stack trace (with a Copy button); otherwise it starts MainActivity.
 */
class LaunchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val report = CrashHandler.readCrash(this)
        if (report == null) startMain() else showReport(report)
    }

    private fun startMain() {
        try {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        } catch (t: Throwable) {
            CrashHandler.recordNonFatal(this, "LaunchActivity.startMain", t)
            showReport(CrashReportFormat.stackTrace(t))
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun showReport(report: String) {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(32), dp(16), dp(16)) }
        root.addView(TextView(this).apply { text = kz.utebayev.offlineassistant.core.android.AppLang.context(this@LaunchActivity).getString(R.string.crash_title); textSize = 20f; setTypeface(typeface, Typeface.BOLD) })
        root.addView(TextView(this).apply { text = kz.utebayev.offlineassistant.core.android.AppLang.context(this@LaunchActivity).getString(R.string.crash_hint); setPadding(0, dp(8), 0, dp(8)) })
        val body = TextView(this).apply {
            text = report; typeface = Typeface.MONOSPACE; textSize = 11f; setTextIsSelectable(true)
        }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val copy = Button(this).apply {
            text = kz.utebayev.offlineassistant.core.android.AppLang.context(this@LaunchActivity).getString(R.string.crash_copy)
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("crash", CrashHandler.deviceInfo() + "\n\n" + report))
                Toast.makeText(this@LaunchActivity, R.string.crash_copied, Toast.LENGTH_SHORT).show()
            }
        }
        val cont = Button(this).apply {
            text = kz.utebayev.offlineassistant.core.android.AppLang.context(this@LaunchActivity).getString(R.string.crash_continue)
            setOnClickListener { CrashHandler.clearCrash(this@LaunchActivity); startMain() }
        }
        root.addView(copy)
        root.addView(cont)
        setContentView(root)
    }
}
