package kz.utebayev.offlineassistant.core.voice

/** v23: pure helper — cancel words for the 7-second WhatsApp-message follow-up dictation. */
object FollowUpCancel {
    private val WORDS = setOf(
        "тоқта", "токта", "тоқтат", "тоқташы", "керек емес", "керекмес", "болды", "жоқ", "жок", "қойшы",
        "отмена", "отмени", "отменить", "стоп", "не надо", "не нужно", "нет",
        "cancel", "stop", "no", "never mind",
    )

    fun isCancel(heard: String): Boolean {
        val t = heard.lowercase().replace('ё', 'е').replace(Regex("[^\\p{L}\\s]"), " ").replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty()) return false
        if (t in WORDS) return true
        val toks = t.split(' ')
        // short utterance (<= 3 words) that contains a cancel phrase, e.g. «жоқ керек емес», «дос тоқта»
        if (toks.size > 3) return false
        return WORDS.any { w -> if (w.contains(' ')) t.contains(w) else toks.contains(w) }
    }
}
