package kz.utebayev.offlineassistant.core.contacts

/** One trusted contact as stored in the app's private storage. */
data class TrustedContact(val contactId: Long, val lookupKey: String?, val name: String, val numbers: List<String>)

/** Pure rules for «Сенімді контактілер» (unit-tested). */
object TrustedRules {
    /** Digits only; a leading 8 of an 11-digit Kazakh number becomes 7; compared by the last 10 digits. */
    fun normNumber(raw: String): String {
        var d = raw.filter { it.isDigit() }
        if (d.length == 11 && d.startsWith("8")) d = "7" + d.substring(1)
        return if (d.length > 10) d.takeLast(10) else d
    }

    fun isTrusted(list: List<TrustedContact>, contactId: Long?, lookupKey: String?): Boolean =
        list.any { (contactId != null && it.contactId == contactId) || (lookupKey != null && it.lookupKey != null && it.lookupKey == lookupKey) }

    /**
     * WhatsApp: the lookup must have resolved to exactly one confident contact and the spoken name must be the contact's
     * own name (every spoken word is a word of the name). Several matches, or a fuzzy/partial match only, are not exact.
     */
    fun waExact(query: String, found: List<ContactMatcher.Candidate>): ContactMatcher.Candidate? {
        if (found.size != 1) return null
        val c = found[0]
        if (c.score < 0.9) return null
        val q = ContactMatcher.queryTokens(query)
        val n = ContactMatcher.norm(c.name).split(' ').filter { it.isNotEmpty() }.toSet()
        if (q.isEmpty() || !q.all { it in n }) return null
        return c
    }

    /**
     * Normal dialer call: the number must belong to exactly one contact (by id). Several contacts sharing the number, or none,
     * are ambiguous. Returns that contact id or null.
     */
    fun numberOwner(number: String, owners: List<Pair<Long, String>>): Long? {
        val n = normNumber(number)
        if (n.length < 7) return null
        val ids = owners.filter { normNumber(it.second) == n }.map { it.first }.distinct()
        return if (ids.size == 1) ids[0] else null
    }

    /**
     * v15 «trusted priority»: deterministic case-ending stripping, then a WHOLE name-token match against the trusted list only.
     * Never edit distance. Returns every trusted contact whose name contains all the spoken words (as tokens, case endings removed).
     */
    fun stemMatch(query: String, trusted: List<TrustedContact>): List<TrustedContact> {
        val q = ContactMatcher.queryTokens(query)
        if (q.isEmpty()) return emptyList()
        return trusted.filter { t ->
            val tokens = ContactMatcher.norm(t.name).split(' ').filter { it.isNotEmpty() }.toSet()
            q.all { w -> CaseStem.stems(w).any { it in tokens } }
        }
    }

    /** Skip the confirm card and the biometric only for an exactly matched trusted contact while the phone is unlocked. */
    fun skipConfirm(exactTrusted: Boolean, keyguardLocked: Boolean): Boolean = exactTrusted && !keyguardLocked
}

/** Voice/text commands about the trusted list. */
object TrustedCommands {
    /** «айгерімді» → «айгерім»; the accusative ending is not part of the name. */
    private fun stripAccusative(w: String): String =
        Regex("^(\\p{L}{3,}?)(?:ді|ды|ті|ты|ні|ны)$").matchEntire(w)?.groupValues?.get(1) ?: w

    private fun stripRuGenitive(w: String): String =
        if (w.length >= 5 && w.endsWith("а") && w[w.length - 2] !in "аеёиоуыэюяьй") w.dropLast(1) else w

    private fun rx(p: String) = kz.utebayev.offlineassistant.core.util.rxI(p)
    private val WORD = rx("(?<!\\p{L})(?:сенімді|doveren|доверенн|trusted)")
    private val LIST = rx("(?:кім|көрсет|тізімде|список|покажи|кто|list|show)")
    private val REMOVE = rx("(?:алып\\s+таста|шығар|өшір|жой|убери|удали|исключи|remove|delete)")
    private val ADD = rx("(?<!\\p{L})(?:қос|добавь|добавить|add)\\p{L}*")
    private val NOISE = rx("(?<!\\p{L})(?:сенімді\\p{L}*|тізім\\p{L}*|контак\\p{L}*|доверенн\\p{L}*|trusted|contacts?|в|из|to|from|the|список|списка)(?!\\p{L})")

    sealed interface Cmd {
        data class Add(val name: String) : Cmd
        data class Remove(val name: String) : Cmd
        data object List : Cmd
    }

    fun parse(raw: String): Cmd? {
        val t = raw.lowercase().replace('ё', 'е').replace(Regex("\\s+"), " ").trim()
        if (!WORD.containsMatchIn(t)) return null
        val remove = REMOVE.containsMatchIn(t)
        val add = !remove && ADD.containsMatchIn(t)
        if (!remove && !add && LIST.containsMatchIn(t)) return Cmd.List
        if (!remove && !add) return null
        var name = t.replace(REMOVE, " ").replace(ADD, " ").replace(NOISE, " ")
        name = name.replace(Regex("[^\\p{L}\\p{N}\\s'-]"), " ")
        val russian = t.contains("доверен")
        name = name.split(' ').filter { it.isNotEmpty() }.joinToString(" ") { w -> stripAccusative(w).let { if (russian) stripRuGenitive(it) else it } }
        name = kz.utebayev.offlineassistant.core.contacts.NameWords.cleanName(name)
        if (name.isBlank()) return null
        return if (remove) Cmd.Remove(name) else Cmd.Add(name)
    }

}

/** Kazakh/Russian case endings in the folded alphabet of ContactMatcher.norm (қ->к, ғ->г, ң->н, і/ы->и, ү/ұ->у), longest first. */
object CaseStem {
    private val ENDINGS = listOf(
        "ниц", "нин", "дин", "тин", "нен", "нан", "ден", "дан", "тен", "тан", "мен", "бен", "пен",
        "ге", "га", "ке", "ка", "на", "не", "да", "де", "та", "те", "ни", "ди", "ти", "ин", "им", "ом", "ой", "ем", "ою",
        "и", "н", "м", "а", "е", "у",
    )

    /** The word itself plus the word without each matching ending (stem of 3+ letters). Input must already be folded. */
    fun stems(foldedToken: String): Set<String> {
        val out = LinkedHashSet<String>()
        out += foldedToken
        for (e in ENDINGS) if (foldedToken.endsWith(e) && foldedToken.length - e.length >= 3) out += foldedToken.dropLast(e.length)
        return out
    }
}
