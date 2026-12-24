package kz.utebayev.offlineassistant.core.voice

/**
 * Phase 1 (#4): built-in corrections of common Vosk / Whisper misrecognitions in Kazakh and Russian COMMAND words.
 *
 * Unlike the owner's dictionary («Менің сөздігім», [CorrectionEngine]) these are fixed rules shipped with the app.
 * They only rewrite recognized TEXT before parsing; the corrected text then takes the normal owner path (rule parser,
 * ActionGate, banking denylist, biometrics). Nothing here can act or approve.
 *
 * Safety rules:
 * - only whole words are replaced, and only command / question words (never contact names);
 * - the replacement keeps the grammatical form, so a negation stays a negation («окыма» -> «оқыма», never «оқы»);
 * - ambiguous words are corrected only in a command context («ким звонил» -> «кім звонил», but «Кимге хабарлама жаз» is untouched).
 */
object BuiltinCorrections {
    /** Unambiguous misrecognitions: the heard word is not a normal Kazakh/Russian word in commands. */
    private val WORDS: Map<String, String> = mapOf(
        // Kazakh «соңғы» (last) written with н instead of ң
        "сонгы" to "соңғы", "сонгысы" to "соңғысы", "сонгыларын" to "соңғыларын",
        // Kazakh «қоңырау» (call) without қ/ң
        "конырау" to "қоңырау", "конгырау" to "қоңырау", "қонгырау" to "қоңырау", "қонырау" to "қоңырау",
        "коныраулар" to "қоңыраулар", "конгыраулар" to "қоңыраулар", "қонгыраулар" to "қоңыраулар",
        "конырауларды" to "қоңырауларды", "конгырауларды" to "қоңырауларды", "қонгырауларды" to "қоңырауларды",
        "конырауды" to "қоңырауды", "қонгырауды" to "қоңырауды",
        // Kazakh «оқы» (read) with о instead of ө; negated forms keep the negation
        "окы" to "оқы", "оки" to "оқы", "окышы" to "оқышы", "окишы" to "оқышы",
        "окып" to "оқып", "окип" to "оқып",
        "окыма" to "оқыма", "окима" to "оқыма", "окымашы" to "оқымашы", "окимашы" to "оқымашы",
        "окымаңыз" to "оқымаңыз", "окымай" to "оқымай",
        // Kazakh «жазды»
        "жазди" to "жазды", "жазду" to "жазды",
        // Russian «звонил / звонили»
        "званил" to "звонил", "званили" to "звонили", "званила" to "звонила",
        // Russian «прочитай»
        "прачитай" to "прочитай", "прачитаи" to "прочитай",
    )

    /** «кім» (who) misrecognized as «ким»/«кым»: corrected only before a question verb. */
    private val WHO = setOf("ким", "кым", "кем")
    private val WHO_CONTEXT = setOf(
        "жазды", "жазди", "жазду", "звонил", "званил", "звондады", "қоңырау", "конырау", "хабарласты", "писал", "звондаған",
        "келді", "келген", "called",
    )


    private fun key(word: String): String = word.lowercase().replace('ё', 'е').trim { !it.isLetterOrDigit() }

    /** Returns [text] with known misrecognized command words replaced; unchanged if nothing applies. */
    fun apply(text: String): String {
        if (text.isBlank()) return text
        val parts = text.split(' ').toMutableList()
        var changed = false
        for (i in parts.indices) {
            val k = key(parts[i])
            if (k.isEmpty()) continue
            val repl = WORDS[k] ?: whoFix(parts, i, k) ?: continue
            parts[i] = parts[i].replace(k, repl, ignoreCase = true).let { if (it == parts[i]) repl else it }
            changed = true
        }
        return if (changed) parts.joinToString(" ") else text
    }

    private fun whoFix(parts: List<String>, i: Int, k: String): String? {
        // «кем» is a real Russian word («с кем»), so it is never rewritten; only «ким» / «кым».
        if (k !in WHO || k == "кем") return null
        val next = parts.drop(i + 1).map { key(it) }.firstOrNull { it.isNotEmpty() } ?: return null
        return if (next in WHO_CONTEXT) "кім" else null
    }
}
