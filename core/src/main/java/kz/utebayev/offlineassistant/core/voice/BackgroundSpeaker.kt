package kz.utebayev.offlineassistant.core.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import kz.utebayev.offlineassistant.core.android.CoreSettings

/** v22: short spoken confirmation for commands run headless from ListenActivity (survives the overlay finishing). */
object BackgroundSpeaker {
    private val main = Handler(Looper.getMainLooper())
    private var tts: TtsSpeaker? = null
    private var pending: String? = null

    fun speak(ctx: Context, text: String) {
        if (text.isBlank()) return
        val app = ctx.applicationContext
        val loc = when (CoreSettings(app).voiceLang) {
            "ru" -> VoiceLanguage.RUSSIAN; "en" -> VoiceLanguage.ENGLISH; else -> VoiceLanguage.KAZAKH
        }
        main.post {
            val existing = tts
            if (existing != null && existing.isAvailable) { existing.setLocale(loc); existing.speak(text); return@post }
            pending = text
            if (existing == null) {
                tts = runCatching {
                    TtsSpeaker(app, loc) {
                        val p = pending; pending = null
                        if (p != null) main.post { tts?.speak(p) }
                    }
                }.getOrNull()
            }
        }
    }
}
