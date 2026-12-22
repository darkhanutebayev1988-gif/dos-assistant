package kz.utebayev.offlineassistant.core.voice

import java.util.Locale

/** Pure TTS language choice (unit-tested). availability returns TextToSpeech.isLanguageAvailable codes: >= 0 ok. */
object VoiceLanguage {
    val KAZAKH: Locale = Locale("kk", "KZ")
    val RUSSIAN: Locale = Locale("ru", "RU")
    val ENGLISH: Locale = Locale("en", "US")

    data class Choice(val locale: Locale?, val fellBackToRussian: Boolean)

    fun choose(preferred: Locale, availability: (Locale) -> Int): Choice {
        if (availability(preferred) >= 0) return Choice(preferred, false)
        if (preferred.language == "kk" && availability(RUSSIAN) >= 0) return Choice(RUSSIAN, true)
        if (availability(ENGLISH) >= 0) return Choice(ENGLISH, false)
        return Choice(null, false)
    }

    /** Text that TTS should read (long cloud answers are cut, links and markdown dropped). */
    fun speakable(text: String, max: Int = 400): String {
        val t = text.replace(Regex("https?://[^\\s]+"), "").replace(Regex("[*#_\\u0060>]+"), " ").replace(Regex("\\s+"), " ").trim()
        return if (t.length <= max) t else t.take(max).substringBeforeLast(' ') + "…"
    }
}
