package kz.utebayev.offlineassistant.core.voice

/**
 * Phase 2: Kazakh suffix harmony for spoken/shown replies. Pure and unit-tested.
 *
 * Dative (-ға/-ге/-қа/-ке/-на/-не), chosen by the LAST sound of the word (or of the number as it is read aloud):
 * - after a vowel or a voiced consonant: -ға (back vowels) / -ге (front vowels): Айжанға, Берекеге, Гүлназға, Әселге;
 * - after a voiceless consonant (к, қ, п, с, т, ф, х, һ, ц, ч, ш, щ): -қа / -ке: Досқа, Бақытқа, Еркешке;
 * - after the 3rd-person possessive (-ы/-і/-сы/-сі is not detectable reliably, so names are treated as plain words).
 * Vowel harmony uses the last vowel of the word; «я» counts as «а» (Әлия → Әлияға), «ю» as «у», «у» is back.
 * Numbers and clock times use the Kazakh reading of the last pronounced number:
 * 06:30 → «алтыдан отыз» → отыз → ға; 07:00 → «жеті» → ге; 5 → «бес» → ке; 6 → «алты» → ға.
 */
object KkHarmony {
    private const val FRONT = "әеіөүэ"
    private const val BACK = "аоұыяюу"
    private const val VOICELESS = "кқпстфхһцчшщ"

    private val ONES = listOf("", "бір", "екі", "үш", "төрт", "бес", "алты", "жеті", "сегіз", "тоғыз")
    private val TENS = listOf("", "он", "жиырма", "отыз", "қырық", "елу", "алпыс", "жетпіс", "сексен", "тоқсан")

    /** Kazakh reading of 0..99 (enough for hours and minutes). */
    fun numberWord(n: Int): String = when {
        n == 0 -> "нөл"
        n < 10 -> ONES[n]
        n < 100 -> (TENS[n / 10] + " " + ONES[n % 10]).trim()
        else -> n.toString()
    }

    private fun lastVowelFront(word: String): Boolean {
        for (i in word.indices.reversed()) {
            val c = word[i].lowercaseChar()
            if (c in FRONT) return true
            if (c in BACK) return false
        }
        return false
    }

    /** Dative ending for [word] (without the hyphen). */
    fun dative(word: String): String {
        val w = word.trim().trim { !it.isLetterOrDigit() && it != ':' }
        if (w.isEmpty()) return "ге"
        // clock time HH:MM
        Regex("^(\\d{1,2}):(\\d{2})$").matchEntire(w)?.let { m ->
            val h = m.groupValues[1].toInt(); val min = m.groupValues[2].toInt()
            return dative(numberWord(if (min != 0) min else h))
        }
        if (w.all { it.isDigit() }) {
            val n = w.takeLast(9).toLong()
            // a long number (phone) is read in groups; use its last two digits when non-zero, else the whole
            val said = if (n <= 99) n.toInt() else { val last2 = (n % 100).toInt(); if (last2 != 0) last2 else 0 }
            return dative(numberWord(said))
        }
        val last = w.last().lowercaseChar()
        val front = lastVowelFront(w)
        val voiceless = last in VOICELESS || (last in 'a'..'z' && last in "kptfscxqh")
        val isFront = if (last in 'a'..'z') latinFront(w) else front
        return when {
            voiceless -> if (isFront) "ке" else "қа"
            else -> if (isFront) "ге" else "ға"
        }
    }

    private fun latinFront(w: String): Boolean {
        for (i in w.indices.reversed()) {
            val c = w[i].lowercaseChar()
            if (c in "ei") return true
            if (c in "aouy") return false
        }
        return false
    }

    /** [word] + «-» + dative ending: «Береке» → «Береке-ге», «Айжан» → «Айжан-ға». */
    fun withDative(word: String): String {
        val w = word.trim()
        if (w.isEmpty()) return w
        return w + "-" + dative(w)
    }

    /** For replies: in Kazakh the word with its harmonized dative ending, in Russian/English the word unchanged. */
    fun dativeArg(lang: String, word: String): String = if (lang == "kk") withDative(word) else word
}
