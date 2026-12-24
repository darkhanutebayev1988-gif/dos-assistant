package kz.utebayev.offlineassistant.core.voice

/**
 * Phase 2: restores Kazakh-specific letters in recognized COMMAND words when the recognizer (or a Russian keyboard)
 * wrote them with the plain Russian letter: «сагат жетиде оят» -> «сағат жетіде оят», «телеграмга кир» -> «телеграмға кір».
 *
 * How it works: a word is reduced to a "folded" key in which the Kazakh/Russian pairs are merged
 * (ә/а, ғ/г, қ/к, ң/н and «нг», ө/о, ұ/ү/у, і/и/ы, һ/х). If the key of a heard word equals the key of exactly one
 * known command word (including its case forms), the heard word is replaced by that command word.
 * There is no edit-distance guessing here: only letter confusions are repaired, and only for command words.
 *
 * Safety rules:
 * - only whole words are replaced, and only words from the command vocabulary below (never contact names:
 *   «Береке», «Гулназ», «Айгерим» are not in it, and a word that folds like a name but is not a command word stays);
 * - a negation keeps its negation («окима» -> «оқыма», never «оқы»);
 * - forms that are also ordinary Russian words or very short («ким», «бир», «аш», «кой») are NOT in the list, so
 *   Russian sentences and names are untouched; ambiguous «ким» stays with the context rule in [BuiltinCorrections];
 * - no bank or payment app name is in the vocabulary, so nothing here can turn a word into a banking app name;
 *   the corrected text still goes through the normal owner path (rule parser, ActionGate, BankingDenylist, biometrics).
 *
 * Pure and unit-tested.
 */
object KazakhLetters {
    /** Command words (base forms). Case forms are generated for the noun-like ones. */
    private val BASE: List<String> = listOf(
        // time / numbers
        "сағат", "минут", "секунд", "жеті", "сегіз", "тоғыз", "жиырма", "қырық", "жарым", "жарты",
        "кейін", "ертең", "таңертең", "таңғы", "кешкі", "кеште", "түнгі", "түнде", "түскі",
        // alarm / reminder
        "оятқыш", "оятшы", "оятыңдар", "еске",
        // calls / messages
        "қоңырау", "соңғы", "оқышы", "оқып", "оқыңыз", "хабарлама", "хабарландыру", "жазды",
        // apps / screen
        "қолданба", "қолданбасы", "ашыңыз", "ашшы", "жауып", "экран", "экрандағы", "сырғыт", "төмен", "жоғары",
        "батырма", "батырмасы", "түйме", "түймесі", "артқа",
        // questions / other
        "көмек", "сұрақ", "сұрашы", "тексер", "қанша", "қайта", "сенімді", "тізім", "тізімі", "көрсет", "көрсетші",
        "бейнеқоңырау", "видеоқоңырау", "дауыс", "дауыстық", "өшір", "қосшы",
    )

    /** Noun-like bases that take Kazakh case endings (generated forms). */
    private val NOUNS: List<String> = listOf(
        "сағат", "минут", "секунд", "жеті", "сегіз", "тоғыз", "жиырма", "қырық", "жарым", "жарты", "ертең",
        "қоңырау", "хабарлама", "қолданба", "экран", "батырма", "түйме", "тізім", "оятқыш", "дауыс", "сұрақ",
        "ватсап", "телеграм", "инстаграм", "ютуб", "камера", "галерея", "калькулятор", "күнтізбе", "параметр", "баптау",
    )
    private val ENDINGS: List<String> = listOf(
        "да", "де", "та", "те", "ға", "ге", "қа", "ке", "на", "не", "ды", "ді", "ты", "ті", "ны", "ні",
        "дан", "ден", "тан", "тен", "нан", "нен", "дың", "дің", "тың", "тің", "ның", "нің", "дар", "дер", "тар", "тер",
        "лар", "лер", "дарды", "дерді", "ларды", "лерді", "тарды", "терді", "дары", "дері", "лары", "лері",
        "ы", "і", "сы", "сі", "ын", "ін", "сын", "сін", "ына", "іне", "на",
        "дарға", "дерге", "ларға", "лерге", "тарға", "терге",
    )

    /** Extra inflected / multi-part forms that the generator does not produce. */
    private val EXTRA: List<String> = listOf(
        "жетіде", "сегізде", "тоғызда", "бірде", "екіде", "үште", "төртте", "бесте", "алтыда", "онда",
        "жарымда", "жарымнан", "кейінгі", "соңғысы", "соңғыларын", "соңғыларды",
        "қоңырауларды", "қоңыраулар", "қоңырауды", "қоңырауға", "қоңырауларын",
        "хабарламаларды", "хабарламалар", "хабарламаны", "хабарламаға", "хабарламасы",
        "оқыма", "оқымашы", "оқымаңыз", "оқымай",
        "кірші", "кіріңіз", "кірсеңші", "кірме", "кірмеңіз", "кірмей",
        "салшы", "салма", "қойшы", "қойыңыз", "қойма", "оятпа",
        "көрсетпе", "көрсетпеші", "ашпа", "ашпаңыз", "жаппа",
    )

    internal fun foldChar(c: Char): Char = when (c) {
        'ә' -> 'а'; 'ғ' -> 'г'; 'қ' -> 'к'; 'ң' -> 'н'; 'ө' -> 'о'; 'ұ', 'ү' -> 'у'; 'і' -> 'и'; 'һ' -> 'х'
        else -> c
    }

    /** Folded key of a word: lowercase, «нг» -> «н», Kazakh letters -> their Russian-keyboard counterparts. */
    fun fold(word: String): String {
        val w = word.lowercase().replace('ё', 'е')
        return buildString { for (c in w) append(foldChar(c)) }
    }

    private val VOCAB: Map<String, String?> by lazy {
        val all = LinkedHashSet<String>()
        all += BASE; all += EXTRA
        for (n in NOUNS) { all += n; for (e in ENDINGS) all += n + e }
        val m = HashMap<String, String?>()
        fun put(k: String, w: String) {
            if (k.length < 4) return
            if (m.containsKey(k)) { if (m[k] != w) m[k] = null /* ambiguous: never rewrite */ } else m[k] = w
        }
        for (w in all) put(fold(w), w)
        // «ң» is often written «нг» by a recognizer («сонгы» = «соңғы»): add those spellings as extra keys only.
        for (w in all) if ('ң' in w) put(fold(w.lowercase().replace("ң", "нг")), w)
        // Words whose folded key is a normal spelling of another vocabulary word are fine; keys that fold to the
        // same thing as a DIFFERENT word are removed above (value null).
        m
    }

    private fun key(word: String): String = word.lowercase().replace('ё', 'е').trim { !it.isLetterOrDigit() && it != '-' }

    /** Returns [text] with command words that lost their Kazakh letters restored; unchanged if nothing applies. */
    fun apply(text: String): String {
        if (text.isBlank()) return text
        val parts = text.split(' ')
        var changed = false
        val out = parts.map { tok ->
            val k = key(tok)
            if (k.length < 4 || k.any { it in 'a'..'z' } || k.any { it.isDigit() } || '-' in k) return@map tok
            val canon = VOCAB[fold(k)] ?: return@map tok
            if (canon == k) return@map tok
            changed = true
            tok.replace(k, canon, ignoreCase = true).let { if (it == tok) canon else it }
        }
        var result = if (changed) out.joinToString(" ") else text
        // Short verb «кір» (3 letters, below the length limit): only right after a word with a Kazakh dative ending,
        // «телеграмға кир» -> «телеграмға кір». «кир» elsewhere (names, other words) is untouched.
        result = KIR.replace(result) { m -> m.groupValues[1] + "кір" + m.groupValues[2] }
        // Short numeral «бір» (3 letters): only directly before «жарым», «бир жарым сағаттан кейін» -> «бір жарым …».
        result = BIR_ZHARYM.replace(result) { m -> "бір" + m.groupValues[1] }
        return result
    }

    private val BIR_ZHARYM = Regex("(?<!\\p{L})бир(\\s+жарым\\p{L}*)(?!\\p{L})", RegexOption.IGNORE_CASE)
    private val KIR = Regex("(\\p{L}{2,}(?:ға|ге|қа|ке|на|не)\\s+)кир(ші|іңіз|сеңші)?(?!\\p{L})", RegexOption.IGNORE_CASE)
}
