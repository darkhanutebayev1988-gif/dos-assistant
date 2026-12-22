package kz.utebayev.offlineassistant.core.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Android TextToSpeech (the phone's own engine). Prefers Kazakh, falls back to Russian and reports it via [onReady].
 * Never speaks while the mic is active; pauses the wake-word listener while speaking.
 */
class TtsSpeaker(ctx: Context, private val preferred: Locale, private val onReady: (VoiceLanguage.Choice) -> Unit) : SpeechOutput {
    private val app = ctx.applicationContext
    private var ready = false
    private var tts: TextToSpeech? = null

    init {
        SpeechActivity.register(this)
        tts = TextToSpeech(app) { status ->
            val t = tts
            if (status != TextToSpeech.SUCCESS || t == null) { onReady(VoiceLanguage.Choice(null, false)); return@TextToSpeech }
            val choice = VoiceLanguage.choose(preferred) { runCatching { t.isLanguageAvailable(it) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED) }
            if (choice.locale != null) { t.language = choice.locale; current = choice.locale; ready = true }
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { done() }
                @Deprecated("old api") override fun onError(id: String?) { done() }
                override fun onError(id: String?, code: Int) { done() }
                override fun onStop(id: String?, interrupted: Boolean) { done() }
            })
            onReady(choice)
        }
    }

    private fun done() {
        SpeechActivity.finished()
        if (!SpeechActivity.isSpeaking) WakeWordService.resume(app)
    }

    private var current: Locale? = null
    /** Switches the voice to the reply language (kk -> ru fallback). Returns the choice, or null before init. */
    fun setLocale(loc: Locale): VoiceLanguage.Choice? {
        val t = tts ?: return null
        if (!ready) return null
        val choice = VoiceLanguage.choose(loc) { runCatching { t.isLanguageAvailable(it) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED) }
        if (choice.locale != null && choice.locale != current) { t.language = choice.locale; current = choice.locale }
        return choice
    }

    override val isAvailable: Boolean get() = ready
    override fun speak(text: String) {
        val s = VoiceLanguage.speakable(text)
        if (!ready || s.isEmpty() || SpeechActivity.micActive) return
        WakeWordService.pause(app)
        SpeechActivity.queued(s)
        val r = tts?.speak(s, TextToSpeech.QUEUE_ADD, null, "dos-" + System.nanoTime())
        if (r != TextToSpeech.SUCCESS) done()
    }
    override fun stop() { runCatching { tts?.stop() }; SpeechActivity.allStopped() }
    fun shutdown() { stop(); runCatching { tts?.shutdown() }; tts = null; ready = false }
}
