package kz.utebayev.offlineassistant.core.contacts

import kotlin.math.max
import kotlin.math.min

/**
 * Pure fuzzy contact matching (unit-tested). Names are folded so that emoji/symbols, Latin/Cyrillic spellings, і/ы/и, ү/ұ/у, қ/к,
 * ғ/г, ң/н, ө/о, ә/а and Kazakh/Russian case endings do not matter. Voice garbles («берейік», «де кей») are tolerated by edit distance.
 */
object ContactMatcher {
    data class Candidate(val id: Long, val name: String, val score: Double)

    private val LATIN_DI = listOf("sh" to "ш", "ch" to "ч", "zh" to "ж", "ts" to "ц", "kh" to "х", "ya" to "а", "yu" to "у", "yo" to "е", "ye" to "е", "ou" to "у")
    private val LATIN = mapOf('a' to "а", 'b' to "б", 'c' to "к", 'd' to "д", 'e' to "е", 'f' to "ф", 'g' to "г", 'h' to "х", 'i' to "и", 'j' to "ж",
        'k' to "к", 'l' to "л", 'm' to "м", 'n' to "н", 'o' to "о", 'p' to "п", 'q' to "к", 'r' to "р", 's' to "с", 't' to "т", 'u' to "у",
        'v' to "в", 'w' to "в", 'x' to "кс", 'y' to "и", 'z' to "з")
    private val FOLD = mapOf('і' to 'и', 'ы' to 'и', 'й' to 'и', 'ү' to 'у', 'ұ' to 'у', 'ө' to 'о', 'ә' to 'а', 'қ' to 'к', 'ғ' to 'г',
        'ң' to 'н', 'һ' to 'х', 'ё' to 'е', 'э' to 'е', 'я' to 'а', 'ю' to 'у', 'щ' to 'ш', 'ц' to 'с', 'ч' to 'ш')
    /** Case endings in the folded alphabet (қ->к, ғ->г, ң->н, і/ы->и, ү/ұ->у), longest first. */
    private val CASE_ENDINGS = listOf("ниц", "нин", "дин", "тин", "нен", "нан", "ден", "дан", "тен", "тан", "мен", "бен", "пен", "ге", "га", "ке", "ка", "ди", "ти", "ни", "да", "де", "та", "те", "ом", "ой", "ем", "ою", "у", "а", "е", "н", "м", "и")
    private val NOISE = Regex("^(?:деген|атты|аты|контакт\\p{L}*|контакты|контактіге|номер|нөмір\\p{L}*|мой|мою|менің)$")

    /** Folded, lower-case, Cyrillic-only form of [s]; emoji, symbols and punctuation become spaces. */
    fun norm(s: String): String {
        var t = s.lowercase()
        for ((a, b) in LATIN_DI) t = t.replace(a, b)
        val sb = StringBuilder()
        for (c in t) {
            val lat = LATIN[c]
            when {
                lat != null -> sb.append(lat)
                c == 'ъ' || c == 'ь' || c == '\'' -> {}
                c.isLetterOrDigit() -> sb.append(c)
                else -> sb.append(' ')
            }
        }
        val folded = sb.toString().map { FOLD[it] ?: it }.joinToString("")
        return folded.split(' ').filter { it.isNotEmpty() }.joinToString(" ")
    }

    private fun tokens(s: String) = norm(s).split(' ').filter { it.isNotEmpty() }
    fun queryTokens(s: String) = tokens(s).filter { !NOISE.matches(it) && !NameWords.isJunk(it) }

    fun editDistance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1); cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            prev = cur
        }
        return prev[b.length]
    }

    private fun prefix(a: String, b: String): Int { var i = 0; while (i < a.length && i < b.length && a[i] == b[i]) i++; return i }

    /** Similarity of one query token to one contact token, 0..1. */
    fun tokenScore(q0: String, c0: String): Double {
        val q = q0; val c = c0
        if (q == c) return 1.0
        val m = min(q.length, c.length)
        if (m < 3) return 0.0
        val p = prefix(q, c)
        if (p == m && q.length - c.length in 1..4) return 0.92 // query has a case ending: айгулге / айгул
        if (p >= m - 1 && m >= 4 && kotlin.math.abs(q.length - c.length) <= 3) return 0.85
        // Kazakh/Russian case endings with an edit-distance tolerance: берекеге / берекемен / берекең / береккеге -> береке
        if (q.length > c.length) {
            for (suf in CASE_ENDINGS) {
                if (!q.endsWith(suf) || q.length - suf.length < 3) continue
                val stem = q.dropLast(suf.length)
                if (stem == c) return 0.9
                if (c.length >= 5 && editDistance(stem, c) <= 1) return 0.82
            }
        }
        val d = editDistance(q, c)
        val n = max(q.length, c.length)
        return when {
            d == 1 && n >= 4 -> 0.84
            d == 2 && n >= 5 -> 0.70
            d == 3 && n >= 8 -> 0.55 // voice garble
            // garbled first letters but the same ending
            else -> 0.0
        }
    }

    /** 0..1 score of how well [query] matches contact [name]. */
    fun score(query: String, name: String): Double {
        val q = queryTokens(query)
        val c = tokens(name).filter { !NameWords.isJunk(it) }
        if (q.isEmpty() || c.isEmpty()) return 0.0
        var sum = 0.0
        for (t in q) sum += c.maxOf { tokenScore(t, it) }
        var s = sum / q.size
        // substring: the whole query inside the name (or the name inside the query)
        val qj = q.joinToString(" "); val cj = c.joinToString(" ")
        if (qj.length >= 4 && (cj.contains(qj) || qj.contains(cj))) s = max(s, 0.9)
        // fewer extra words in the contact name is better
        val extra = max(0, c.size - q.size)
        return (s - 0.03 * extra).coerceIn(0.0, 1.0)
    }

    data class Result(val confident: List<Candidate>, val closest: List<Candidate>)

    /**
     * confident: clear matches (one = use it, several = buttons). closest: top contacts by score for the "did you mean" buttons,
     * shown when nothing is confident. Both are de-duplicated by contact id, best alias wins.
     */
    fun search(query: String, contacts: List<Pair<Long, String>>, limit: Int = 4): Result {
        val best = HashMap<Long, Candidate>()
        val names = HashMap<Long, String>()
        for ((id, name) in contacts) {
            val s = score(query, name)
            if (s <= 0.0) continue
            val old = best[id]
            if (old == null || s > old.score) { best[id] = Candidate(id, name, s); }
            if (id !in names || name.length < names[id]!!.length) names[id] = name
        }
        val ranked = best.values.map { it.copy(name = names[it.id] ?: it.name) }.sortedWith(compareByDescending<Candidate> { it.score }.thenBy { it.name })
        val conf = ranked.filter { it.score >= 0.78 }
        val confident = if (conf.size > 1 && conf[0].score >= 0.97 && conf[1].score < 0.9) listOf(conf[0]) else conf.take(limit)
        return Result(confident, ranked.filter { it.score >= 0.3 }.take(3))
    }

    /** Kept for the older callers: confident matches only. */
    fun match(query: String, contacts: List<Pair<Long, String>>, limit: Int = 4): List<Candidate> = search(query, contacts, limit).confident

    fun grounded(contact: String, original: String): Boolean {
        val o = norm(original)
        val toks = queryTokens(contact)
        return toks.isNotEmpty() && toks.all { t ->
            o.contains(t.take(min(t.length, 4))) || o.split(' ').any { editDistance(t, it) <= 2 }
        }
    }
}

/** Tokens that are verbs, particles or messenger words, never part of a contact name. */
object NameWords {
    private val JUNK = Regex(
        "^(?:ватсап\\p{L}*|whatsapp\\p{L}*|(?:по)?(?:звон|званд|звонит)\\p{L}*|звонок|вызов\\p{L}*|қоңырау|қонырау|qonyrau\\p{L}*|" +
            "шал(?:шы|ші|ыңыз|ындар|ып)?|сал(?:шы|ші|ыңыз)?|соқ(?:шы|ші|ыңыз)?|хабарлас\\p{L}*|хабарласыңыз|" +
            "call|calling|ring|dial|video|видео\\p{L}*|make|a|the|please|пожалуйста|в|во|на|по|через|via|on|to|" +
            "жасы|жаса(?:шы|ші|ңыз|ңызшы|у|п)?|сделай|сделайте|түн|" +
            "маған|мне|me|ші|шы|ше|ші|мен|менің|дос|dos)$"
    )
    fun isJunk(token: String) = JUNK.matches(token.lowercase()) || JUNK.matches(ContactMatcher.norm(token))

    /** Removes leading/trailing verb and particle words from a contact phrase. */
    fun cleanName(name: String): String {
        val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
        fun junk(w: String) = isJunk(w) || Regex("^(?:деген|атты|контакт\\p{L}*)$", RegexOption.IGNORE_CASE).matches(w)
        while (words.isNotEmpty() && junk(words.first())) words.removeAt(0)
        while (words.isNotEmpty() && junk(words.last())) words.removeAt(words.size - 1)
        return words.joinToString(" ")
    }
}
