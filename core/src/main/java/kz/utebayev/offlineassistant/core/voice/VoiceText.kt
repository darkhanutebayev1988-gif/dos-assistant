package kz.utebayev.offlineassistant.core.voice

import kz.utebayev.offlineassistant.core.identity.WakePhrases

/**
 * Turns Vosk's lowercase, number-as-words output into text the same IntentParser understands (pure, unit-tested):
 * strips a leading wake word ("дос, оятқыш ..."), converts number words (kk/ru/en) to digits, and in alarm
 * commands joins "сегіз отыз" -> "8:30".
 */
object VoiceText {
    private val UNITS = mapOf(
        "нөл" to 0, "ноль" to 0, "zero" to 0,
        "бір" to 1, "екі" to 2, "үш" to 3, "төрт" to 4, "бес" to 5, "алты" to 6, "жеті" to 7, "сегіз" to 8, "тоғыз" to 9,
        "один" to 1, "одна" to 1, "два" to 2, "две" to 2, "три" to 3, "четыре" to 4, "пять" to 5, "шесть" to 6, "семь" to 7, "восемь" to 8, "девять" to 9,
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9,
    )
    private val TEENS = mapOf(
        "десять" to 10, "одиннадцать" to 11, "двенадцать" to 12, "тринадцать" to 13, "четырнадцать" to 14, "пятнадцать" to 15,
        "шестнадцать" to 16, "семнадцать" to 17, "восемнадцать" to 18, "девятнадцать" to 19,
        "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "sixteen" to 16,
        "seventeen" to 17, "eighteen" to 18, "nineteen" to 19,
    )
    private val TENS = mapOf(
        "он" to 10, "жиырма" to 20, "отыз" to 30, "қырық" to 40, "елу" to 50,
        "двадцать" to 20, "тридцать" to 30, "сорок" to 40, "пятьдесят" to 50,
        "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
    )
    private val KK_SUFFIX = listOf("ге", "ға", "ке", "қа", "те", "та", "де", "да", "ге", "ден", "дан", "тен", "тан")
    private val ALARM_WORDS = setOf("оятқыш", "оят", "будильник", "разбуди", "alarm", "wake")

    private data class Num(val value: Int, val suffix: String, val fromTens: Boolean)

    private fun asNumber(tok: String): Num? {
        UNITS[tok]?.let { return Num(it, "", false) }
        TEENS[tok]?.let { return Num(it, "", false) }
        TENS[tok]?.let { return Num(it, "", true) }
        if (tok.length >= 4) for (suf in KK_SUFFIX) if (tok.endsWith(suf)) {
            val stem = tok.dropLast(suf.length)
            if (stem == "он") continue
            (UNITS[stem] ?: UNITS[stem + "і"] ?: UNITS[stem + "ы"])?.let { return Num(it, suf, false) }
            TENS[stem]?.let { return Num(it, suf, true) }
        }
        return null
    }

    private fun lev(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]; d[0] = i
            for (j in 1..b.length) { val tmp = d[j]; d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1); prev = tmp }
        }
        return d[b.length]
    }

    /** Fuzzy name match: "тос", "дос", "dos", "доз" all mean "Дос" (edit distance <= 1 for names of 3+ letters). */
    fun isName(token: String, wakeWords: List<String>): Boolean {
        val t = token.lowercase().trim(',', '.', '!', '?')
        if (t.isEmpty()) return false
        return wakeWords.map { it.lowercase() }.any { w -> t == w || (w.length >= 3 && t.length >= 2 && lev(t, w) <= 1) }
    }

    /** The owner said only the assistant's name (possibly twice, with punctuation), or only a wake phrase («ей, дос»). */
    fun isBareName(text: String, wakeWords: List<String>): Boolean {
        val toks = text.trim().split(Regex("[\\s,.!?]+")).filter { it.isNotEmpty() }
        if (toks.isEmpty() || toks.size > 3) return false
        if (toks.size <= 2 && toks.all { isName(it, wakeWords) }) return true
        // v18: «ей дос», «сәлем дос», «ей дос дос»
        return toks.any { isName(it, wakeWords) } && toks.all { isName(it, wakeWords) || WakePhrases.isPrefix(it) }
    }

    /** v18: a leading two-word wake phrase («ей дос, …», «сәлем, дос …», «тыңда дос …», «hey dos …»), or null. */
    private fun stripPhrase(t: String, wakeWords: List<String>): String? {
        val m = LEAD2.find(t) ?: return null
        if (!WakePhrases.isPrefix(m.groupValues[1]) || !isName(m.groupValues[2], wakeWords)) return null
        return t.substring(m.range.last + 1).trimStart(' ', ',', '.', '!', '—', '-')
    }
    private val LEAD2 = Regex("^\\s*([\\p{L}]+)[\\s,.!—-]+([\\p{L}]+)(?=$|[\\s,.!?—-])")

    fun stripWakeWord(text: String, wakeWords: List<String>): String {
        val t = text.trim()
        if (wakeWords.isNotEmpty()) stripPhrase(t, wakeWords)?.let { return it }
        val first = t.split(' ').firstOrNull().orEmpty()
        if (first.isNotEmpty() && t.length > first.length && isName(first, wakeWords)) return t.substring(first.length).trimStart(' ', ',', '.', '!', '—', '-')
        for (w in wakeWords.map { it.lowercase() }.sortedByDescending { it.length }) {
            if (t.lowercase().startsWith(w) && (t.length == w.length || !t[w.length].isLetterOrDigit())) {
                return t.substring(w.length).trimStart(' ', ',', '.', '!', '—', '-')
            }
        }
        return t
    }

    fun normalize(text: String, wakeWords: List<String> = emptyList()): String {
        val toks = stripWakeWord(text, wakeWords).split(' ').filter { it.isNotEmpty() }
        val out = ArrayList<String>()
        val nums = ArrayList<Int?>() // parallel: numeric value of out[i] if it came from a number group
        var i = 0
        while (i < toks.size) {
            val n = asNumber(toks[i].lowercase())
            if (n == null) { out += toks[i]; nums += if (DIG.matches(toks[i])) toks[i].toInt() else null; i++; continue }
            var value = n.value
            var suffix = n.suffix
            if (n.fromTens && n.suffix.isEmpty() && i + 1 < toks.size) {
                val u = asNumber(toks[i + 1].lowercase())
                if (u != null && !u.fromTens && u.value in 1..9) { value += u.value; suffix = u.suffix; i++ }
            }
            out += if (suffix.isEmpty()) value.toString() else value.toString() + "-" + suffix
            nums += if (suffix.isEmpty()) value else -1
            i++
        }
        val lower = out.map { it.lowercase() }
        val timeCue = lower.any { w -> w in ALARM_WORDS || w.startsWith("оятқыш") || w.startsWith("будильник") || w == "сағат" } ||
            (lower.any { it.startsWith("қоңырау") } && lower.any { it.startsWith("қой") })
        if (timeCue) joinTime(out, nums)
        return out.joinToString(" ")
    }

    private val DIG = Regex("^\\d{1,2}$")
    private val MM = Regex("^(\\d{1,2})(-?\\p{L}+)?$")
    private fun suf(x: String) = if (x.isEmpty() || x.startsWith("-")) x else "-" + x

    /** Vosk digit groups in time commands: "12 0 0-ге" -> "12:00-ге", "7 30" -> "7:30", "7 0 5" -> "7:05", "12 0-ге" -> "12:00-ге". */
    private fun joinTime(out: ArrayList<String>, nums: ArrayList<Int?>) {
        for (k in 0 until out.size - 1) {
            val h = nums[k] ?: continue
            if (h !in 0..23) continue
            val a = MM.find(out[k + 1]) ?: continue
            val av = a.groupValues[1]; val asuf = a.groupValues[2]
            if (av == "0" && asuf.isEmpty() && k + 2 < out.size) {
                val b = MM.find(out[k + 2])
                if (b != null && b.groupValues[1].length == 1) {
                    out[k] = h.toString() + ":0" + b.groupValues[1] + suf(b.groupValues[2])
                    repeat(2) { out.removeAt(k + 1); nums.removeAt(k + 1) }
                    return
                }
            }
            if ((av.length == 2 && av.toInt() in 0..59) || av == "0") {
                out[k] = h.toString() + ":" + (if (av.length == 1) "00" else av) + suf(asuf)
                out.removeAt(k + 1); nums.removeAt(k + 1)
                return
            }
        }
    }
}
