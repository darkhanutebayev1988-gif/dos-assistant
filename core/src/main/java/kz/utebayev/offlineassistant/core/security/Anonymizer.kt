package kz.utebayev.offlineassistant.core.security

import kz.utebayev.offlineassistant.core.util.rxI

enum class PiiType(val tag: String) {
    EMAIL("EMAIL"), MEDICAL_ID("MED_ID"), IBAN("IBAN"), CARD("CARD"), IIN("IIN"),
    PHONE("PHONE"), LONG_NUMBER("NUMBER"), ADDRESS("ADDRESS"), NAME("NAME"),
}

data class Redaction(val type: PiiType, val original: String, val placeholder: String)

data class AnonymizedText(val text: String, val redactions: List<Redaction>) {
    val counts: Map<PiiType, Int> get() = redactions.groupingBy { it.type }.eachCount()
    fun summary(): String = counts.entries.joinToString(", ") { it.key.tag + "×" + it.value }
}

/**
 * Local, rule-based anonymizer. Runs before ANY text leaves the phone.
 * The mapping placeholder -> original stays in memory on the phone and is never sent.
 */
class Anonymizer(knownNames: Collection<String> = emptyList()) {
    private val nameRegexes: List<Regex> = buildNameRegexes(knownNames)

    fun anonymize(input: String): AnonymizedText {
        val redactions = mutableListOf<Redaction>()
        val counters = mutableMapOf<PiiType, Int>()
        var text = input
        fun apply(type: PiiType, regex: Regex, accept: (String) -> Boolean = { true }) {
            text = regex.replace(text) { m ->
                val value = m.value
                if (!accept(value)) {
                    value
                } else {
                    val existing = redactions.firstOrNull { it.type == type && it.original == value }
                    if (existing != null) {
                        existing.placeholder
                    } else {
                        val n = (counters[type] ?: 0) + 1
                        counters[type] = n
                        val ph = "[" + type.tag + "_" + n + "]"
                        redactions += Redaction(type, value, ph)
                        ph
                    }
                }
            }
        }
        apply(PiiType.EMAIL, EMAIL)
        apply(PiiType.MEDICAL_ID, MEDICAL_ID)
        apply(PiiType.IBAN, IBAN)
        apply(PiiType.CARD, CARD) { PiiChecks.luhnValid(PiiChecks.digitsOf(it)) }
        apply(PiiType.IIN, IIN)
        apply(PiiType.PHONE, PHONE) { PiiChecks.digitsOf(it).length in 10..15 }
        apply(PiiType.LONG_NUMBER, LONG_NUMBER)
        apply(PiiType.ADDRESS, ADDRESS)
        for (r in nameRegexes) apply(PiiType.NAME, r)
        apply(PiiType.NAME, PATRONYMIC_NAME)
        return AnonymizedText(text, redactions)
    }

    companion object {
        val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
        val MEDICAL_ID = rxI(
            "(?<!\\p{L})(?:мед\\.?\\s?карт[\\p{L}\\p{N}_]*|амбулаторн[\\p{L}\\p{N}_]*\\s+карт[\\p{L}\\p{N}_]*|истори[\\p{L}\\p{N}_]*\\s+болезни|ауру\\s+тарих[\\p{L}\\p{N}_]*|" +
                "карт[\\p{L}\\p{N}_]*\\s+пациента|науқас[\\p{L}\\p{N}_]*\\s+карта[\\p{L}\\p{N}_]*|полис[\\p{L}\\p{N}_]*|осмс|мсмс|patient\\s+id|mrn|medical\\s+record(?:\\s+number)?)" +
                "\\s*(?:№|n|#|no\\.?|номер[\\p{L}\\p{N}_]*|нөмір[\\p{L}\\p{N}_]*)?\\s*[:.]?\\s*[\\p{L}\\d/-]*\\d[\\p{L}\\d/-]*"
        )
        val IBAN = rxI("(?<![A-Za-z0-9])KZ\\d{2}(?:\\s?[A-Z0-9]){16}(?![A-Za-z0-9])")
        val CARD = Regex("(?<!\\d)(?:\\d[ -]?){12,18}\\d(?!\\d)")
        /** Kazakh IIN / ЖСН: 12 digits. Any standalone 12-digit number is treated as one (conservative). */
        val IIN = Regex("(?<!\\d)\\d{12}(?!\\d)")
        val PHONE = Regex("(?<![\\d+])(?:\\+?\\d{1,3}[\\s-]?)?\\(?\\d{3}\\)?[\\s-]?\\d{3}[\\s-]?\\d{2}[\\s-]?\\d{2}(?!\\d)")
        val LONG_NUMBER = Regex("(?<!\\d)\\d{8,}(?!\\d)")
        val ADDRESS = rxI(
            "(?:(?<!\\p{L})(?:ул\\.|улица|көшесі|көш\\.|пр\\.|просп\\.|проспект|даңғылы|мкр\\.?|микрорайон|шағынаудан[\\p{L}\\p{N}_]*)" +
                "\\s*[\\p{L}\\d .-]{0,30}?,?\\s*(?:д\\.|дом|үй)?\\s*\\d+\\p{L}?(?:/\\d+)?(?:\\s*,?\\s*(?:кв\\.?|квартира|пәтер)\\s*\\d+)?)" +
                "|(?:\\p{L}[\\p{L}-]+\\s+(?:көшесі|даңғылы|шағынауданы)\\s*,?\\s*\\d+\\p{L}?(?:\\s*-?\\s*үй)?" +
                "(?:\\s*,?\\s*(?:\\d+\\s*-?\\s*пәтер|пәтер\\s*\\d+|кв\\.?\\s*\\d+))?)"
        )
        val PATRONYMIC_NAME = Regex(
            "\\p{Lu}\\p{Ll}+(?:\\s+\\p{Lu}\\p{Ll}+)?\\s+\\p{Lu}\\p{Ll}+(?:ович|евич|овна|евна|ична)(?!\\p{L})" +
                "|\\p{Lu}\\p{Ll}+\\s+(?:ұлы|қызы|улы|кызы)(?!\\p{L})"
        )

        private fun buildNameRegexes(names: Collection<String>): List<Regex> {
            val clean = names.map { it.trim() }.filter { it.isNotEmpty() }.take(5000)
            val full = clean.filter { it.contains(' ') }.distinct().sortedByDescending { it.length }
            val tokens = clean.flatMap { it.split(Regex("[\\s,.;()]+")) }
                .map { it.trim() }
                .filter { t -> t.length >= 3 && t.any { it.isLetter() } }
                .distinct()
                .sortedByDescending { it.length }
            val fullRx = full.map { rxI("(?<!\\p{L})" + Regex.escape(it) + "(?!\\p{L})") }
            val tokenRx = tokens.map { t ->
                // allow short Kazakh/Russian case suffixes: Асанға, Асану, Асанның
                val suffix = if (t.length >= 4) "\\p{L}{0,5}" else ""
                rxI("(?<!\\p{L})" + Regex.escape(t) + suffix + "(?!\\p{L})")
            }
            return fullRx + tokenRx
        }
    }
}

object PiiChecks {
    fun digitsOf(s: String): String = s.filter { it in '0'..'9' }
    fun luhnValid(d: String): Boolean {
        if (d.length !in 13..19) return false
        var sum = 0
        var alt = false
        for (i in d.length - 1 downTo 0) {
            var n = d[i] - '0'
            if (alt) { n *= 2; if (n > 9) n -= 9 }
            sum += n
            alt = !alt
        }
        return sum % 10 == 0
    }
}
