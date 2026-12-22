package kz.utebayev.offlineassistant.core.policy

/**
 * Typo and mishearing tolerance for command KEYWORDS only (never for contact names): «вмдеоқоңырау» -> «видеоқоңырау».
 * The whole word is compared (so a contact like «Қоңыраубек» is untouched); edit distance is relative to the keyword length;
 * words shorter than 5 letters are left alone. Pure and unit-tested.
 */
object CommandFuzzy {
    private val KEYWORDS = listOf(
        "видеоқоңырау", "видеозвонок", "видеозванок", "қоңырау", "ватсап", "будильник", "оятқыш", "хабарлама", "звонок",
    )

    fun distance(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]; d[0] = i
            for (j in 1..b.length) { val tmp = d[j]; d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1); prev = tmp }
        }
        return d[b.length]
    }

    /** Allowed edits for a keyword of this length: under 5 letters none, 5..8 one, longer two. */
    fun tolerance(len: Int): Int = if (len < 5) 0 else if (len <= 8) 1 else 2

    /** The canonical keyword this word is a misspelling of; null for exact keywords and for everything else. */
    fun canonical(token: String): String? {
        val t = token.lowercase().trim('-')
        if (t.length < 5 || t in KEYWORDS) return null
        for (c in KEYWORDS) {
            val k = tolerance(c.length)
            if (kotlin.math.abs(t.length - c.length) > k) continue
            if (t.first() != c.first()) continue
            if (distance(t, c) <= k) return c
        }
        return null
    }

    /** Word by word; unknown words stay as they are. */
    fun fix(text: String): String =
        text.split(' ').joinToString(" ") { tok -> if (tok.isEmpty()) tok else (canonical(tok) ?: tok) }
}
