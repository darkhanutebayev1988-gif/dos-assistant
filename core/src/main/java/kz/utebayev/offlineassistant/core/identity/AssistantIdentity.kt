package kz.utebayev.offlineassistant.core.identity

import kz.utebayev.offlineassistant.core.util.rxI

/**
 * The owner-chosen name of the assistant. Stored locally only.
 * Stage 2 uses it as the offline wake word (see WakeWordSource).
 */
interface AssistantIdentity {
    /** null until the owner has chosen a name on first launch. */
    val name: String?
    fun setName(newName: String)
}

/** Stage 2 hook: a wake-word engine (e.g. Vosk keyword spotting) listens for the identity's name. */
interface WakeWordSource {
    val wakeWords: List<String>
}

object AssistantNames {
    const val MAX_LEN = 24
    /** Letters (any script), digits, spaces and hyphens; 2..24 chars. */
    private val VALID = Regex("[\\p{L}\\d][\\p{L}\\d -]{0,22}[\\p{L}\\d]")

    fun normalize(raw: String): String? {
        val n = raw.trim().replace(Regex("\\s+"), " ")
        return if (n.length in 2..MAX_LEN && VALID.matches(n)) n else null
    }

    /**
     * Wake-word variants a speech engine should match: as written, lowercase, and a Cyrillic transliteration of a
     * Latin name (Vosk kk/ru vocabularies are Cyrillic: "Dos" -> "дос").
     */
    fun wakeWordsFor(name: String?): List<String> {
        if (name == null) return emptyList()
        val low = name.lowercase()
        return listOf(name, low, toCyrillic(low)).filter { it.isNotBlank() }.distinct()
    }

    private val DIGRAPHS = listOf("sh" to "ш", "ch" to "ч", "zh" to "ж", "kh" to "х", "ts" to "ц", "ya" to "я", "yu" to "ю", "yo" to "ё")
    private val SINGLE = mapOf('a' to "а", 'b' to "б", 'c' to "к", 'd' to "д", 'e' to "е", 'f' to "ф", 'g' to "г", 'h' to "х",
        'i' to "и", 'j' to "дж", 'k' to "к", 'l' to "л", 'm' to "м", 'n' to "н", 'o' to "о", 'p' to "п", 'q' to "қ", 'r' to "р",
        's' to "с", 't' to "т", 'u' to "у", 'v' to "в", 'w' to "у", 'x' to "кс", 'y' to "ы", 'z' to "з")

    fun toCyrillic(latinLower: String): String {
        var s = latinLower
        for ((a, b) in DIGRAPHS) s = s.replace(a, b)
        return buildString { for (c in s) append(SINGLE[c] ?: c.toString()) }
    }
}

/**
 * v18: two-word wake phrases built from the owner's chosen name («Дос» -> «ей дос», «сәлем дос», «тыңда дос», «hey dos» …).
 * A bare one-syllable name wakes on look-alikes in normal conversation («достар», «бос», «қос»), so by default the service
 * needs a call word in front of the name. Pure and unit-tested.
 */
object WakePhrases {
    /** Call words, in the spelling Vosk kk/ru/en vocabularies use. The first ones are shown to the owner. */
    val PREFIXES: List<String> = listOf("ей", "эй", "сәлем", "салем", "тыңда", "hey", "hi", "ok", "окей", "привет", "слушай")
    /** Shown in Settings («Ей, Дос», «Сәлем, Дос», «Тыңда, Дос», «Hey, Dos»). */
    private val SHOWN = listOf("ей", "сәлем", "тыңда")

    fun isPrefix(token: String): Boolean = token.lowercase().trim(',', '.', '!', '?', '—', '-') in PREFIXES

    /** Lowercase name variants (as written + Cyrillic form of a Latin name). */
    fun nameForms(name: String?): List<String> = AssistantNames.wakeWordsFor(name).map { it.lowercase() }.distinct()

    /** Every two-word phrase for every name form, lowercase («ей дос», «hey dos», «hey дос» …). */
    fun twoWord(name: String?): List<String> {
        val forms = nameForms(name)
        if (forms.isEmpty()) return emptyList()
        return PREFIXES.flatMap { p -> forms.map { f -> "$p $f" } }.distinct()
    }

    /** Vosk grammar entries for the wake recognizer: phrases + bare name forms (so a bare name never gets forced into a phrase). */
    fun grammar(name: String?, twoWordOnly: Boolean): List<String> =
        (if (twoWordOnly) twoWord(name) + nameForms(name) else nameForms(name) + twoWord(name)).distinct()

    /** Human-readable active phrases for the Settings card. */
    fun display(name: String?, twoWordOnly: Boolean): List<String> {
        val n = name?.trim()?.takeIf { it.isNotEmpty() } ?: return emptyList()
        val cap = n.replaceFirstChar { it.uppercase() }
        val latin = n.any { it in 'a'..'z' || it in 'A'..'Z' }
        val two = SHOWN.map { it.replaceFirstChar { c -> c.uppercase() } + ", " + cap } + ("Hey, " + (if (latin) cap else latinOf(cap)))
        return if (twoWordOnly) two else listOf(cap) + two
    }

    private val CYR = mapOf('а' to "a", 'ә' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'ғ' to "g", 'д' to "d", 'е' to "e", 'ё' to "yo",
        'ж' to "zh", 'з' to "z", 'и' to "i", 'й' to "y", 'к' to "k", 'қ' to "q", 'л' to "l", 'м' to "m", 'н' to "n", 'ң' to "ng",
        'о' to "o", 'ө' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u", 'ұ' to "u", 'ү' to "u", 'ф' to "f",
        'х' to "kh", 'һ' to "h", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'щ' to "sh", 'ы' to "y", 'і' to "i", 'э' to "e", 'ю' to "yu", 'я' to "ya")
    fun latinOf(s: String): String = buildString {
        for (c in s) { val l = CYR[c.lowercaseChar()]; if (l == null) append(c) else append(if (c.isUpperCase()) l.replaceFirstChar { it.uppercase() } else l) }
    }
}
