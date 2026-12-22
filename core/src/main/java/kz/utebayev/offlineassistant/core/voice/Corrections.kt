package kz.utebayev.offlineassistant.core.voice

/**
 * v16 «Менің сөздігім»: the owner's own corrections of misrecognized speech ("heard" -> what he really said).
 *
 * Saved ONLY after the owner taps «Иә». A correction only rewrites the recognized TEXT before parsing; the corrected text then
 * takes the normal owner path (rule parser, ActionGate, cards, biometrics, trusted rules). Nothing here can act or approve.
 */
data class CorrectionPair(val heard: String, val correct: String, val at: Long = 0L)

object CorrectionEngine {
    data class Result(val text: String, val how: String?) { val applied: Boolean get() = how != null }
    data class WordRule(val from: List<String>, val to: List<String>)

    const val PHRASE_MIN = 0.8
    /** Two different words are never treated as one misrecognized word below this similarity. */
    const val WORD_MIN = 0.5
    const val MAX_PAIRS = 500
    const val MAX_LEN = 200

    private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")

    fun norm(s: String): String = s.lowercase().replace('ё', 'е').replace(NON_WORD, " ").trim()
    fun tokens(s: String): List<String> = norm(s).split(' ').filter { it.isNotEmpty() }

    fun distance(a: String, b: String): Int {
        if (a == b) return 0
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1); cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }

    fun wordSim(a: String, b: String): Double {
        val m = maxOf(a.length, b.length)
        return if (m == 0) 1.0 else 1.0 - distance(a, b).toDouble() / m
    }

    /**
     * Token-level similarity 0..1: alignment where a substitution costs (1 - word similarity) and is allowed only between
     * similar words (>= [WORD_MIN]); a missing or extra word costs 1. 1.0 = same words.
     */
    fun phraseSim(a: List<String>, b: List<String>): Double {
        val n = maxOf(a.size, b.size)
        if (n == 0) return 1.0
        val d = Array(a.size + 1) { DoubleArray(b.size + 1) }
        for (i in 0..a.size) d[i][0] = i.toDouble()
        for (j in 0..b.size) d[0][j] = j.toDouble()
        for (i in 1..a.size) for (j in 1..b.size) {
            val s = wordSim(a[i - 1], b[j - 1])
            val sub = if (s >= WORD_MIN) d[i - 1][j - 1] + (1.0 - s) else Double.MAX_VALUE
            d[i][j] = minOf(sub, d[i - 1][j] + 1.0, d[i][j - 1] + 1.0)
        }
        return (1.0 - d[a.size][b.size] / n).coerceAtLeast(0.0)
    }

    /**
     * Word substitutions learned from one pair by aligning its words: «жасы→жаса», «ванда→званда», «видео қоңырау→видеоқоңырау»,
     * and a heard-only noise word («түн→»). Two unrelated words (a different name) never become a rule.
     */
    fun wordRules(p: CorrectionPair): List<WordRule> {
        val a = tokens(p.heard); val b = tokens(p.correct)
        if (a.isEmpty() || b.isEmpty() || a.size > 12 || b.size > 12) return emptyList()
        val inf = Double.MAX_VALUE / 4
        val d = Array(a.size + 1) { DoubleArray(b.size + 1) { inf } }
        val op = Array(a.size + 1) { IntArray(b.size + 1) }
        d[0][0] = 0.0
        for (i in 0..a.size) for (j in 0..b.size) {
            val cur = d[i][j]; if (cur >= inf) continue
            fun relax(ni: Int, nj: Int, c: Double, o: Int) { if (ni <= a.size && nj <= b.size && cur + c < d[ni][nj]) { d[ni][nj] = cur + c; op[ni][nj] = o } }
            if (i < a.size && j < b.size) { val s = wordSim(a[i], b[j]); if (s >= WORD_MIN) relax(i + 1, j + 1, 1.0 - s, 1) }
            if (i + 1 < a.size && j < b.size) { val s = wordSim(a[i] + a[i + 1], b[j]); if (s >= 0.8) relax(i + 2, j + 1, 1.0 - s + 0.01, 2) }
            if (i < a.size && j + 1 < b.size) { val s = wordSim(a[i], b[j] + b[j + 1]); if (s >= 0.8) relax(i + 1, j + 2, 1.0 - s + 0.01, 3) }
            relax(i + 1, j, 1.0, 4) // heard-only word
            relax(i, j + 1, 1.0, 5) // word the recognizer missed (not a rule: nothing to anchor it on)
        }
        val out = ArrayList<WordRule>()
        var i = a.size; var j = b.size
        while (i > 0 || j > 0) {
            when (op[i][j]) {
                1 -> { if (a[i - 1] != b[j - 1]) out += WordRule(listOf(a[i - 1]), listOf(b[j - 1])); i--; j-- }
                2 -> { out += WordRule(listOf(a[i - 2], a[i - 1]), listOf(b[j - 1])); i -= 2; j-- }
                3 -> { out += WordRule(listOf(a[i - 1]), listOf(b[j - 2], b[j - 1])); i--; j -= 2 }
                4 -> { if (a[i - 1].length >= 2) out += WordRule(listOf(a[i - 1]), emptyList()); i-- }
                5 -> j--
                else -> break
            }
        }
        return out.reversed()
    }

    fun applyRules(toks: List<String>, rules: List<WordRule>): List<String> {
        val out = ArrayList<String>(); var i = 0
        loop@ while (i < toks.size) {
            for (r in rules) {
                if (i + r.from.size <= toks.size && toks.subList(i, i + r.from.size) == r.from) { out += r.to; i += r.from.size; continue@loop }
            }
            out += toks[i]; i++
        }
        return out
    }

    /**
     * Before parsing: exact saved phrase, then a near phrase (>= [PHRASE_MIN], only if the text is not already a strong command),
     * then learned word substitutions, used ONLY when they turn the text into a better (valid) command.
     * [quality]: 0 = not a command, 1 = weak, 2 = strong (AsrChooser.quality).
     */
    fun apply(text: String, pairs: List<CorrectionPair>, quality: (String) -> Int): Result {
        val toks = tokens(text)
        if (toks.isEmpty() || pairs.isEmpty()) return Result(text, null)
        val t = toks.joinToString(" ")
        pairs.lastOrNull { norm(it.heard) == t }?.let { return Result(it.correct, "exact") }
        val q0 = quality(text)
        if (q0 < 2) {
            var best: CorrectionPair? = null; var bestSim = 0.0
            for (p in pairs) {
                val ht = tokens(p.heard)
                if (kotlin.math.abs(ht.size - toks.size) > 1) continue
                val s = phraseSim(ht, toks)
                if (s >= PHRASE_MIN && s >= bestSim) { best = p; bestSim = s }
            }
            if (best != null) return Result(best.correct, "phrase")
        }
        val rules = pairs.flatMap { wordRules(it) }.distinct().sortedByDescending { it.from.size }
        if (rules.isEmpty()) return Result(text, null)
        val tries = LinkedHashSet<String>()
        tries += applyRules(toks, rules).joinToString(" ")
        for (r in rules) tries += applyRules(toks, listOf(r)).joinToString(" ")
        var bestT: String? = null; var bestQ = q0
        for (c in tries) {
            if (c == t || c.isBlank()) continue
            val q = quality(c)
            if (q > bestQ) { bestQ = q; bestT = c }
        }
        return if (bestT != null) Result(bestT, "words") else Result(text, null)
    }

    /** Words of the corrected texts (for the Vosk grammar when the model knows them, and for the Whisper prompt). */
    fun correctWords(pairs: List<CorrectionPair>): List<String> =
        pairs.flatMap { tokens(it.correct) }.filter { it.length >= 2 && !it.all { c -> c.isDigit() } }.distinct()

    /** Owner input sanity: trimmed, short, not identical. */
    fun valid(heard: String, correct: String): Boolean {
        val h = norm(heard); val c = norm(correct)
        return h.isNotEmpty() && c.isNotEmpty() && h != c && heard.length <= MAX_LEN && correct.length <= MAX_LEN
    }

    // ---- JSON (export / import / storage). Hand-written so it is pure Kotlin and unit-tested. ----

    fun toJson(pairs: List<CorrectionPair>): String = buildString {
        append("{\"format\":\"dos-corrections\",\"version\":1,\"pairs\":[")
        pairs.forEachIndexed { i, p ->
            if (i > 0) append(',')
            append("{\"heard\":").append(q(p.heard)).append(",\"correct\":").append(q(p.correct)).append(",\"at\":").append(p.at).append('}')
        }
        append("]}")
    }

    private fun q(s: String): String = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c < ' ' -> append(String.format("\\u%04x", c.code))
            else -> append(c)
        }
        append('"')
    }

    /** Parses [toJson] output (or a plain array of {heard, correct}). Invalid entries are skipped; throws on broken JSON. */
    fun fromJson(json: String): List<CorrectionPair> {
        val v = MiniJson(json).value()
        val arr = when (v) {
            is List<*> -> v
            is Map<*, *> -> (v["pairs"] as? List<*>) ?: throw IllegalArgumentException("no_pairs")
            else -> throw IllegalArgumentException("not_json_object")
        }
        val out = ArrayList<CorrectionPair>()
        for (e in arr) {
            val m = e as? Map<*, *> ?: continue
            val h = (m["heard"] as? String)?.trim() ?: continue
            val c = (m["correct"] as? String)?.trim() ?: continue
            if (!valid(h, c)) continue
            out += CorrectionPair(h, c, (m["at"] as? Number)?.toLong() ?: 0L)
            if (out.size >= MAX_PAIRS) break
        }
        return out
    }

    private class MiniJson(private val s: String) {
        private var i = 0
        fun value(): Any? {
            ws()
            if (i >= s.length) throw IllegalArgumentException("eof")
            return when (val c = s[i]) {
                '{' -> obj(); '[' -> arr(); '"' -> str()
                't' -> lit("true", true); 'f' -> lit("false", false); 'n' -> lit("null", null)
                else -> if (c == '-' || c.isDigit()) num() else throw IllegalArgumentException("bad_char")
            }
        }
        private fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        private fun lit(w: String, v: Any?): Any? { if (!s.startsWith(w, i)) throw IllegalArgumentException("bad_literal"); i += w.length; return v }
        private fun num(): Number {
            val st = i; i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            val t = s.substring(st, i)
            return t.toLongOrNull() ?: t.toDouble()
        }
        private fun str(): String {
            i++; val b = StringBuilder()
            while (true) {
                if (i >= s.length) throw IllegalArgumentException("eof_string")
                val c = s[i++]
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> {
                        if (i >= s.length) throw IllegalArgumentException("eof_escape")
                        when (val e = s[i++]) {
                            'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r'); 'b' -> b.append('\b'); 'f' -> b.append('\u000c')
                            'u' -> { if (i + 4 > s.length) throw IllegalArgumentException("bad_u"); b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                            else -> b.append(e)
                        }
                    }
                    else -> b.append(c)
                }
            }
        }
        private fun arr(): List<Any?> {
            i++; val out = ArrayList<Any?>(); ws()
            if (i < s.length && s[i] == ']') { i++; return out }
            while (true) {
                out += value(); ws()
                if (i >= s.length) throw IllegalArgumentException("eof_array")
                if (s[i] == ',') { i++; continue }
                if (s[i] == ']') { i++; return out }
                throw IllegalArgumentException("bad_array")
            }
        }
        private fun obj(): Map<String, Any?> {
            i++; val out = LinkedHashMap<String, Any?>(); ws()
            if (i < s.length && s[i] == '}') { i++; return out }
            while (true) {
                ws(); if (i >= s.length || s[i] != '"') throw IllegalArgumentException("bad_key")
                val k = str(); ws()
                if (i >= s.length || s[i] != ':') throw IllegalArgumentException("bad_colon")
                i++; out[k] = value(); ws()
                if (i >= s.length) throw IllegalArgumentException("eof_object")
                if (s[i] == ',') { i++; continue }
                if (s[i] == '}') { i++; return out }
                throw IllegalArgumentException("bad_object")
            }
        }
    }
}

/** Whisper initial prompt: a short command-like text with the vocabulary, trusted names and the owner's corrected words. */
object WhisperPrompt {
    const val MAX_CHARS = 220
    private val BASE = mapOf(
        "kk" to "Ватсаптан видеоқоңырау жаса. Қоңырау шал. Будильник қойшы, сағат жетіге. Хабарлама жаз. Кім жазды?",
        "ru" to "Позвони в ватсап. Видеозвонок. Поставь будильник на семь. Напиши сообщение. Кто писал?",
        "en" to "Call on WhatsApp. Video call. Set an alarm for seven. Send a message. Who wrote?",
    )

    fun build(lang: String, trustedNames: List<String>, dictWords: List<String>): String {
        val sb = StringBuilder(BASE[lang] ?: BASE.getValue("kk"))
        val extra = LinkedHashSet<String>()
        trustedNames.forEach { n -> n.split(Regex("\\s+")).firstOrNull()?.takeIf { it.length >= 2 }?.let { extra += it } }
        dictWords.forEach { extra += it }
        for (w in extra) {
            if (sb.length + w.length + 2 > MAX_CHARS) break
            sb.append(if (sb.endsWith(".") || sb.endsWith("?")) " " else ", ").append(w)
        }
        return sb.toString()
    }
}
