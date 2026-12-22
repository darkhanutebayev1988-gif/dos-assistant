package kz.utebayev.offlineassistant.core.voice

/** Pure (unit-tested): which language should Dos answer in? "kk", "ru" or "en". */
object ReplyLang {
    private val KK_LETTERS = Regex("[әғқңөұүһіӘҒҚҢӨҰҮҺІ]")
    private val CYR = Regex("[а-яёА-ЯЁ]")
    private val LAT = Regex("[a-zA-Z]")
    private val KK_WORDS = setOf("аш", "ашшы", "бер", "жаз", "оят", "кім", "жазды", "мен", "сен", "не", "иә", "жоқ", "сәлем", "рахмет", "қой", "айт", "тексер")
    private val RU_WORDS = setOf("что", "как", "где", "кто", "это", "мне", "привет", "открой", "позвони", "напомни", "напиши", "спроси",
        "проверь", "поставь", "будильник", "ответь", "помощь", "написал", "последние", "сообщения", "почему", "сколько", "можно", "нужно", "пожалуйста", "через")
    private val EN_WORDS = setOf("the", "what", "how", "open", "call", "alarm", "remind", "ask", "reply", "who", "help", "is", "are", "please", "set")

    fun detect(text: String, fallback: String): String {
        val words = text.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
        if (KK_LETTERS.containsMatchIn(text) || words.any { it in KK_WORDS }) return "kk"
        if (words.any { it in RU_WORDS }) return "ru"
        val cyr = CYR.findAll(text).count()
        val lat = LAT.findAll(text).count()
        if (cyr == 0 && lat > 0) return if (words.any { it in EN_WORDS } || fallback == "kk" || fallback == "ru") { if (words.any { it in EN_WORDS }) "en" else fallback } else "en"
        if (cyr > 0) return if (fallback == "kk" || fallback == "ru") fallback else "ru"
        return fallback
    }

    /** Instruction added to the visible outgoing text, so the online AI answers in the owner's language. */
    fun cloudInstruction(lang: String): String = when (lang) {
        "ru" -> "(Ответь по-русски, кратко.)"
        "en" -> "(Answer in English, briefly.)"
        else -> "(Қазақ тілінде қысқа жауап бер.)"
    }
}
