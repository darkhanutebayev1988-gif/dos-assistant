package kz.utebayev.offlineassistant.core.ui

import android.os.Bundle
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import kz.utebayev.offlineassistant.core.R
import kz.utebayev.offlineassistant.core.android.AppLang
import kz.utebayev.offlineassistant.core.crash.CrashHandler
import kz.utebayev.offlineassistant.core.crash.CrashReportFormat

class MainActivity : FragmentActivity() {
    private var vm: AssistantViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val model = ViewModelProvider(this)[AssistantViewModel::class.java]
            vm = model
            if (intent?.getBooleanExtra(EXTRA_LISTEN, false) == true) model.listenRequested = true
            intent?.getStringExtra(EXTRA_VOICE_TEXT)?.let {
                model.submitVoiceRaw(it, fromWakeWord = intent.getBooleanExtra(EXTRA_FROM_WAKE_WORD, false))
                intent.removeExtra(EXTRA_VOICE_TEXT); intent.removeExtra(EXTRA_FROM_WAKE_WORD)
            }
            // v24: cold start from a tapped scam-SMS alert. After rotation (savedInstanceState != null) it is not repeated.
            if (savedInstanceState == null) handleScamAlert(intent, model)
            setContent { AppTheme { AppLanguage(model) { MainScreen(model, ::requireBiometric) } } }
        } catch (t: Throwable) {
            // Error state instead of a crash; the trace is also kept for the diagnostics screen.
            CrashHandler.recordNonFatal(this, "MainActivity.onCreate", t)
            setContentView(TextView(this).apply {
                text = AppLang.context(this@MainActivity).getString(R.string.startup_failed) + "\n\n" + CrashReportFormat.stackTrace(t)
                setTextIsSelectable(true)
                textSize = 12f
                setPadding(32, 64, 32, 32)
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            })
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_LISTEN, false)) vm?.listenRequested = true
        intent.getStringExtra(EXTRA_VOICE_TEXT)?.let { vm?.submitVoiceRaw(it, fromWakeWord = intent.getBooleanExtra(EXTRA_FROM_WAKE_WORD, false)) }
        vm?.let { handleScamAlert(intent, it) }
    }

    /** v24: shows the scam alert card (display only) and clears the extras so they are not handled twice. */
    private fun handleScamAlert(intent: android.content.Intent?, model: AssistantViewModel) {
        intent ?: return
        val level = intent.getStringExtra(EXTRA_SCAM_LEVEL) ?: return
        try {
            model.showScamAlert(
                sender = intent.getStringExtra(EXTRA_SCAM_SENDER),
                body = intent.getStringExtra(EXTRA_SCAM_BODY).orEmpty(),
                level = level,
                reasons = intent.getStringArrayExtra(EXTRA_SCAM_REASONS)?.toList() ?: emptyList(),
                timeMs = intent.getLongExtra(EXTRA_SCAM_TIME, System.currentTimeMillis()),
            )
        } catch (t: Throwable) { CrashHandler.recordNonFatal(this, "MainActivity.scamAlert", t) }
        for (k in listOf(EXTRA_SCAM_SENDER, EXTRA_SCAM_BODY, EXTRA_SCAM_LEVEL, EXTRA_SCAM_REASONS, EXTRA_SCAM_TIME)) intent.removeExtra(k)
        setIntent(intent)
    }

    companion object {
        const val EXTRA_LISTEN = "listen"
        /** Raw text recognized outside the app (wake word / assistant / tile / widget). Runs through the normal gate. */
        const val EXTRA_VOICE_TEXT = "voice_text"
        /** v18: the text came from the background wake word (not a mic-button press): chatter is dropped silently. */
        const val EXTRA_FROM_WAKE_WORD = "from_wake_word"
        /** v24: scam-SMS alert details (already redacted). Display only, never a command. */
        const val EXTRA_SCAM_SENDER = "scam_sender"
        const val EXTRA_SCAM_BODY = "scam_body"
        const val EXTRA_SCAM_LEVEL = "scam_level"
        const val EXTRA_SCAM_REASONS = "scam_reasons"
        const val EXTRA_SCAM_TIME = "scam_time"
    }

    /** Gate for every sensitive action: SMS, calls, settings changes (and money, which stage 1 refuses anyway). */
    fun requireBiometric(subtitle: String, onSuccess: () -> Unit) {
        try {
            if (BiometricManager.from(this).canAuthenticate(BIOMETRIC_STRONG) != BiometricManager.BIOMETRIC_SUCCESS) {
                Toast.makeText(this, R.string.biometric_unavailable, Toast.LENGTH_LONG).show()
                vm?.biometricResult(false, subtitle + " (unavailable)")
                return
            }
            val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    vm?.biometricResult(true, subtitle)
                    onSuccess()
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    vm?.biometricResult(false, subtitle)
                    Toast.makeText(this@MainActivity, R.string.biometric_failed, Toast.LENGTH_SHORT).show()
                }
            })
            prompt.authenticate(
                BiometricPrompt.PromptInfo.Builder()
                    .setTitle(AppLang.context(this).getString(R.string.biometric_title))
                    .setSubtitle(subtitle)
                    .setNegativeButtonText(AppLang.context(this).getString(R.string.biometric_cancel))
                    .setAllowedAuthenticators(BIOMETRIC_STRONG)
                    .build()
            )
        } catch (t: Throwable) {
            // A broken biometric stack must never kill the app, and must never silently allow the action.
            CrashHandler.recordNonFatal(this, "biometric", t)
            vm?.reportError("biometric", t)
            Toast.makeText(this, R.string.biometric_unavailable, Toast.LENGTH_LONG).show()
        }
    }
}
