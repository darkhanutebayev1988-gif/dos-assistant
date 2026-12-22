package kz.utebayev.offlineassistant.core.voice

/** Minimal parser for Vosk's {"text": "..."} / {"partial": "..."} JSON (pure, unit-tested). */
object VoskJson {
    private val FIELD = Regex("\"(text|partial)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")

    fun text(json: String?): String = field(json, "text")
    fun partial(json: String?): String = field(json, "partial")

    private val ALT_TEXT = Regex("\"text\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    /** Best-first texts: the "alternatives" list when setMaxAlternatives is on, else the single "text". Blank ones are dropped. */
    fun alternatives(json: String?): List<String> {
        if (json == null) return emptyList()
        val all = ALT_TEXT.findAll(json).map { unescape(it.groupValues[1]).trim() }.filter { it.isNotEmpty() }.toList()
        return all.distinct()
    }

    /** v18: one word of Vosk's "result" array (needs Recognizer.setWords(true)); times are seconds since the recognizer started. */
    data class Word(val word: String, val conf: Double, val start: Double, val end: Double)

    private val OBJ = Regex("\\{[^{}]*\\}")
    private val NUM = { key: String -> Regex("\"" + key + "\"\\s*:\\s*(-?[0-9]+(?:\\.[0-9]+)?(?:[eE][-+]?[0-9]+)?)") }
    private val CONF = NUM("conf"); private val START = NUM("start"); private val END = NUM("end")
    private val WORD = Regex("\"word\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")

    /** Parses {"result":[{"conf":0.93,"end":1.2,"start":0.9,"word":"дос"}, …], "text":"…"}. Missing conf counts as 0. */
    fun words(json: String?): List<Word> {
        if (json == null) return emptyList()
        val at = json.indexOf("\"result\"")
        if (at < 0) return emptyList()
        val open = json.indexOf('[', at)
        val close = json.indexOf(']', open + 1)
        if (open < 0 || close < 0) return emptyList()
        return OBJ.findAll(json.substring(open, close + 1)).mapNotNull { m ->
            val o = m.value
            val w = WORD.find(o)?.let { unescape(it.groupValues[1]).trim() } ?: return@mapNotNull null
            Word(w, CONF.find(o)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0,
                START.find(o)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0, END.find(o)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0)
        }.toList()
    }

    private fun field(json: String?, key: String): String {
        if (json == null) return ""
        val m = FIELD.findAll(json).firstOrNull { it.groupValues[1] == key } ?: return ""
        return unescape(m.groupValues[2]).trim()
    }

    private fun unescape(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val d = s[i + 1]) {
                    'n' -> sb.append(' '); 't' -> sb.append(' '); 'r' -> {}
                    'u' -> if (i + 5 < s.length) { s.substring(i + 2, i + 6).toIntOrNull(16)?.let { sb.append(it.toChar()) }; i += 4 }
                    else -> sb.append(d)
                }
                i += 2
            } else { sb.append(c); i++ }
        }
        return sb.toString()
    }
}
