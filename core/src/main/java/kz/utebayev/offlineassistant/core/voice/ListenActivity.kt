package kz.utebayev.offlineassistant.core.voice

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kz.utebayev.offlineassistant.core.R
import kz.utebayev.offlineassistant.core.android.CoreSettings
import kz.utebayev.offlineassistant.core.crash.CrashHandler
import kz.utebayev.offlineassistant.core.ui.MainActivity

/**
 * Small "Тыңдап тұрмын…" overlay started by: long-press home/power (default digital assistant, ACTION_ASSIST /
 * VOICE_COMMAND), the Quick Settings tile and the home-screen widget. Records ONE command offline, then hands it
 * to MainActivity, which runs it through CommandRouter / ActionGate (biometric where required).
 */
class ListenActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private var input: OfflineSpeechInput? = null
    private lateinit var status: TextView
    private var finished = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { start() } catch (t: Throwable) { CrashHandler.recordNonFatal(this, "ListenActivity", t); openMain(null, true) }
    }

    private fun start() {
        val settings = CoreSettings(this)
        val m = ModelCatalog.byId(settings.voiceLang)
        val store = ModelStore(this)
        val micOk = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (m == null || !store.isInstalled(m) || !micOk || settings.name == null) { openMain(null, true); return }
        buildUi(settings.name ?: kz.utebayev.offlineassistant.core.android.AppLang.context(this).getString(R.string.app_name))
        SpeechActivity.stopAllSpeech()
        WakeWordService.pause(this)
        SpeechActivity.micActive = true
        main.postDelayed({
            if (finished) return@postDelayed
            Beep.play()
            main.postDelayed({
                if (finished) return@postDelayed
                input = SpeechEngines.create(this, store.path(m)).also {
                    it.listenOnce(
                        onPartial = { p -> status.text = kz.utebayev.offlineassistant.core.android.AppLang.context(this).getString(R.string.voice_listening) + " " + p },
                        onFinal = { raw ->
                            done()
                            if (raw.isBlank()) { status.text = kz.utebayev.offlineassistant.core.android.AppLang.context(this).getString(R.string.voice_nothing_heard); main.postDelayed({ finish() }, 1200) }
                            else {
                                // v22: safe commands run headless; Dos's main window must NOT open.
                                val handled = if (!CoreSettings(this).backgroundExecEnabled) false else try {
                                    BackgroundCommandRunner.tryRun(applicationContext, raw) { msg -> BackgroundSpeaker.speak(applicationContext, msg) }
                                } catch (t: Throwable) { CrashHandler.recordNonFatal(this, "ListenActivity.background", t); false }
                                if (handled) finish() else openMain(raw, false)
                            }
                        },
                        onError = { e -> done(); status.text = kz.utebayev.offlineassistant.core.android.AppLang.context(this).getString(R.string.voice_error, e); main.postDelayed({ finish() }, 1500) },
                    )
                }
            }, Beep.AFTER_BEEP_MS)
        }, SpeechActivity.quietWaitMs())
    }

    private fun buildUi(name: String) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 40, 48, 32)
            background = GradientDrawable().apply { cornerRadius = 36f; setColor(Color.WHITE) }
        }
        box.addView(TextView(this).apply { text = name; textSize = 14f; setTextColor(Color.DKGRAY) })
        status = TextView(this).apply { text = kz.utebayev.offlineassistant.core.android.AppLang.context(this@ListenActivity).getString(R.string.voice_listening); textSize = 20f; setTextColor(Color.BLACK); setPadding(0, 16, 0, 16) }
        box.addView(status)
        box.addView(Button(this).apply { text = kz.utebayev.offlineassistant.core.android.AppLang.context(this@ListenActivity).getString(R.string.mic_rationale_cancel); setOnClickListener { done(); finish() } })
        val root = LinearLayout(this).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; setPadding(32, 32, 32, 96); addView(box) }
        setContentView(root)
    }

    private fun done() {
        if (finished) return
        finished = true
        input?.stop(); input = null
        SpeechActivity.micActive = false
        WakeWordService.resume(this)
    }

    private fun openMain(raw: String?, listenThere: Boolean) {
        done()
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (raw != null) i.putExtra(MainActivity.EXTRA_VOICE_TEXT, raw)
        if (listenThere) i.putExtra(MainActivity.EXTRA_LISTEN, true)
        startActivity(i)
        finish()
    }

    override fun onStop() { super.onStop(); if (!isChangingConfigurations) { done(); if (!isFinishing) finish() } }
    override fun onDestroy() { main.removeCallbacksAndMessages(null); done(); super.onDestroy() }
}
