package kz.utebayev.offlineassistant.core.security

import kz.utebayev.offlineassistant.core.util.rxI

/**
 * v24: formats incoming-SMS scam alerts for the notification shade and the in-app card.
 * Pure Kotlin (JVM-testable). SMS text is untrusted DATA: it is only displayed, never parsed as a command or spoken.
 */
object ScamAlertFormat {
    const val MASK = "••••"
    const val CARD_MASK = "•••• •••• •••• ••••"
    const val MAX_PREVIEW = 300

    data class ScamAlertPayload(
        val sender: String,
        val redactedBody: String,
        val level: ScamLevel,
        val reasons: List<String>,
        val timestampMs: Long,
    )

    private const val KEYWORDS = "(?:код|коды|кодыңыз|кодың|code|pin|пин|cvv|cvc|пароль|құпия|otp|sms|смс|растау|подтвержд\\p{L}*|verification)"

    /** 13–19 digit card numbers (Visa/MC 16, Amex 15, some 13/19), optionally grouped by spaces, dashes or dots. */
    private val CARD = Regex("(?<!\\d)(?:\\d[ -.\\u00A0]?){12,18}\\d(?!\\d)")
    /** Keyword ... 4–8 digit code (within a short distance). */
    private val KW_THEN_CODE = rxI("(" + KEYWORDS + "[^\\d\\n]{0,25}?)(?<!\\d)(\\d{4,8})(?!\\d)")
    /** 4–8 digit code ... keyword. */
    private val CODE_THEN_KW = rxI("(?<!\\d)(\\d{4,8})(?!\\d)([^\\d\\n]{0,15}?" + KEYWORDS + ")")
    /** OTP-style SMS: mentions a code/password word at all. */
    private val OTP_STYLE = rxI("(?<!\\p{L})" + KEYWORDS)
    private val ANY_CODE = Regex("(?<!\\d)(\\d{4,8})(?!\\d)")

    /** Phase 3: a 4–8 digit code whose digits are split by single spaces, dashes or dots ("4 8 2 9", "482-913", "12 34 56"). */
    private const val SEP_DIGITS = "(?:\\d[ \\-\\u00A0]){3,7}\\d|\\d{2,4}(?:[ \\-\\u00A0]\\d{2,4}){1,3}"
    private val KW_THEN_SEP = rxI("(" + KEYWORDS + "[^\\d\\n]{0,25}?)(?<![\\d\\-.])(" + SEP_DIGITS + ")(?![\\d\\-]?\\d)")
    private val SEP_THEN_KW = rxI("(?<![\\d\\-.])(" + SEP_DIGITS + ")(?![\\d\\-]?\\d)([^\\d\\n]{0,15}?" + KEYWORDS + ")")
    private val ANY_SEP = Regex("(?<![\\d\\-.])(" + SEP_DIGITS + ")(?![\\d\\-]?\\d)")
    /** Phase 3: CVV / CVC with separated digits ("CVV: 1 2 3"). */
    private val CVV_SEP = rxI("((?:cvv|cvc|cvv2)\\D{0,5})(?<!\\d)(\\d(?:[ -]\\d){2,3})(?!\\d)")

    /** Phase 3: digit words (ru / kk / en) used to dictate a code aloud or in writing. */
    private const val NUMWORD = "(?:ноль|нуль|один|одна|два|две|три|четыре|пять|шесть|семь|восемь|девять|" +
        "нөл|нол|бір|бир|екі|еки|үш|уш|төрт|торт|бес|алты|жеті|жети|сегіз|сегиз|тоғыз|тогыз|" +
        "zero|oh|one|two|three|four|five|six|seven|eight|nine)"
    private val WORDS_CODE = rxI("(?<!\\p{L})" + NUMWORD + "(?:[\\s,\\-]+" + NUMWORD + "){2,}(?!\\p{L})")
    private val KW_THEN_WORDS = rxI("(" + KEYWORDS + "[^\\d\\n]{0,25}?)((?<!\\p{L})" + NUMWORD + "(?:[\\s,\\-]+" + NUMWORD + "){2,}(?!\\p{L}))")

    /** Phase 3: Kazakh IBAN (KZ + 18 letters/digits), compact or in groups of four. */
    private val IBAN_KZ = rxI("(?<![A-Za-z0-9])KZ\\d{2}(?:[ \\u00A0]?[A-Z0-9]){16}(?![A-Za-z0-9])")

    /** Phase 3: alphanumeric one-time password / login password ("пароль: Ab12cd", "құпия сөз: x7Kp2"). */
    private val ALNUM_PASSWORD = rxI("((?:пароль|password|passcode|құпия\\s*сөз|құпиясөз|купия\\s*соз)(?:[^\\d\\n]{0,20}?[\\s:=-–])\\s*)((?=[A-Za-z0-9]*\\d)(?=[A-Za-z0-9]*[A-Za-z])[A-Za-z0-9]{4,20})(?![A-Za-z0-9])")

    /** True if the digits at [start, end) belong to a date (21.12.2026, 2026-12-21) or a time (12:30). */
    private fun isDateOrTime(text: String, start: Int, end: Int): Boolean {
        val before = if (start > 0) text[start - 1] else ' '
        val after = if (end < text.length) text[end] else ' '
        val beforeDigit = start > 1 && text[start - 2].isDigit()
        val afterDigit = end + 1 < text.length && text[end + 1].isDigit()
        if ((before == '.' || before == '/' || before == '-' || before == ':') && beforeDigit) return true
        if ((after == '.' || after == '/' || after == '-' || after == ':') && afterDigit) return true
        return false
    }

    private fun isAmount(text: String, end: Int): Boolean =
        Regex("^\\s*(?:тг|тнг|тенге|₸|kzt|руб|rub|usd|\\$|eur)", RegexOption.IGNORE_CASE).containsMatchIn(text.substring(end, minOf(text.length, end + 8)))

    private fun isPhone(text: String, start: Int): Boolean = start > 0 && text[start - 1] == '+'

    /**
     * Phase 3: true if the separated digits at [start, end) are part of a longer digit run (9+ digits: phone numbers,
     * card fragments) or directly follow a '+'. Such runs are not treated as OTP codes.
     */
    private fun partOfLongRun(text: String, start: Int, end: Int): Boolean {
        var a = start
        while (a > 0 && (text[a - 1].isDigit() || text[a - 1] == ' ' || text[a - 1] == '-' || text[a - 1] == '\u00A0')) a--
        var b = end
        while (b < text.length && (text[b].isDigit() || text[b] == ' ' || text[b] == '-' || text[b] == '\u00A0')) b++
        if (a > 0 && text[a - 1] == '+') return true
        return digitsIn(text.substring(a, b)) > 8
    }

    private val CVV = rxI("((?:cvv|cvc|cvv2)\\D{0,5})(?<!\\d)(\\d{3,4})(?!\\d)")
    private val CVV_AFTER = rxI("(?<!\\d)(\\d{3,4})(?!\\d)(\\D{0,5}(?:cvv|cvc))")

    private fun digitsIn(s: String) = s.count { it.isDigit() }

    /**
     * Masks OTP / PIN / CVV / card numbers / KZ IBANs / passwords. Phase 3 widened coverage (spaced, dashed and
     * dictated-in-words codes, 13–19 digit cards, IBAN, alphanumeric passwords); nothing that was masked before is unmasked.
     */
    fun redactSecrets(text: String): String {
        // Cards: every 16-digit group (as before) plus any Luhn-valid 13–19 digit number.
        var t = CARD.replace(text) { m ->
            val d = PiiChecks.digitsOf(m.value)
            if (d.length == 16 || PiiChecks.luhnValid(d)) CARD_MASK else m.value
        }
        t = IBAN_KZ.replace(t) { MASK }
        t = CVV.replace(t) { it.groupValues[1] + MASK }
        t = CVV_AFTER.replace(t) { MASK + it.groupValues[2] }
        t = CVV_SEP.replace(t) { it.groupValues[1] + MASK }
        t = ALNUM_PASSWORD.replace(t) { it.groupValues[1] + MASK }
        t = KW_THEN_CODE.replace(t) { m ->
            val codeStart = m.range.first + m.groupValues[1].length
            if (isDateOrTime(t, codeStart, m.range.last + 1)) m.value else m.groupValues[1] + MASK
        }
        t = CODE_THEN_KW.replace(t) { m ->
            if (isDateOrTime(t, m.range.first, m.range.first + m.groupValues[1].length)) m.value else MASK + m.groupValues[2]
        }
        // Separated digits next to a keyword.
        t = KW_THEN_SEP.replace(t) { m ->
            val s = m.range.first + m.groupValues[1].length
            if (digitsIn(m.groupValues[2]) !in 4..8 || isDateOrTime(t, s, m.range.last + 1) || partOfLongRun(t, s, m.range.last + 1)) m.value else m.groupValues[1] + MASK
        }
        t = SEP_THEN_KW.replace(t) { m ->
            val e = m.range.first + m.groupValues[1].length
            if (digitsIn(m.groupValues[1]) !in 4..8 || isDateOrTime(t, m.range.first, e) || partOfLongRun(t, m.range.first, e)) m.value else MASK + m.groupValues[2]
        }
        // Codes dictated in words, next to a keyword.
        t = KW_THEN_WORDS.replace(t) { it.groupValues[1] + MASK }
        if (OTP_STYLE.containsMatchIn(text)) {
            var src = t
            t = ANY_CODE.replace(src) { m ->
                val s = m.range.first; val e = m.range.last + 1
                if (isDateOrTime(src, s, e) || isAmount(src, e)) m.value else MASK
            }
            src = t
            t = ANY_SEP.replace(src) { m ->
                val s = m.range.first; val e = m.range.last + 1
                val n = digitsIn(m.value)
                if (n !in 4..8 || isDateOrTime(src, s, e) || isAmount(src, e) || partOfLongRun(src, s, e)) m.value else MASK
            }
            src = t
            t = WORDS_CODE.replace(src) { MASK }
        }
        return t
    }

    /** True if [text] contains something [redactSecrets] would mask (used to decide whether text may be spoken). */
    fun containsSecret(text: String): Boolean = redactSecrets(text) != text

    fun preview(body: String, max: Int = MAX_PREVIEW): String {
        val r = redactSecrets(body).replace(Regex("\\s+"), " ").trim()
        return if (r.length <= max) r else r.take(max - 1).trimEnd() + "…"
    }

    fun cleanSender(sender: String?, unknown: String): String = sender?.trim()?.takeIf { it.isNotEmpty() }?.take(64) ?: unknown

    /** Concise notification text: sender line + redacted preview. Never contains unredacted OTP/PIN/CVV/card numbers. */
    fun notificationText(senderLabel: String, sender: String, payload: ScamAlertPayload, advice: String): String =
        senderLabel + " " + sender + "\n" + (if (payload.redactedBody.isNotBlank()) payload.redactedBody + "\n" else "") + advice

    /** Localized, human-readable reason: strips the language prefix ("kk: ", "ru: ", "en: "). */
    fun reasonLabel(reason: String): String = reason.substringAfter(": ", reason).trim()
}
