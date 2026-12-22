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

    private const val KEYWORDS = "(?:код|коды|кодыңыз|code|pin|пин|cvv|cvc|пароль|құпия|otp|sms|смс|растау|подтвержд\\p{L}*|verification)"

    /** 16-digit card numbers, optionally grouped by spaces or dashes. */
    private val CARD = Regex("(?<!\\d)(?:\\d[ -]?){15}\\d(?!\\d)")
    /** Keyword ... 4–8 digit code (within a short distance). */
    private val KW_THEN_CODE = rxI("(" + KEYWORDS + "[^\\d\\n]{0,25}?)(?<!\\d)(\\d{4,8})(?!\\d)")
    /** 4–8 digit code ... keyword. */
    private val CODE_THEN_KW = rxI("(?<!\\d)(\\d{4,8})(?!\\d)([^\\d\\n]{0,15}?" + KEYWORDS + ")")
    /** OTP-style SMS: mentions a code/password word at all. */
    private val OTP_STYLE = rxI("(?<!\\p{L})" + KEYWORDS)
    private val ANY_CODE = Regex("(?<!\\d)(\\d{4,8})(?!\\d)")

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

    private val CVV = rxI("((?:cvv|cvc|cvv2)\\D{0,5})(?<!\\d)(\\d{3,4})(?!\\d)")
    private val CVV_AFTER = rxI("(?<!\\d)(\\d{3,4})(?!\\d)(\\D{0,5}(?:cvv|cvc))")

    fun redactSecrets(text: String): String {
        var t = CARD.replace(text) { CARD_MASK }
        t = CVV.replace(t) { it.groupValues[1] + MASK }
        t = CVV_AFTER.replace(t) { MASK + it.groupValues[2] }
        t = KW_THEN_CODE.replace(t) { m ->
            val codeStart = m.range.first + m.groupValues[1].length
            if (isDateOrTime(t, codeStart, m.range.last + 1)) m.value else m.groupValues[1] + MASK
        }
        t = CODE_THEN_KW.replace(t) { m ->
            if (isDateOrTime(t, m.range.first, m.range.first + m.groupValues[1].length)) m.value else MASK + m.groupValues[2]
        }
        if (OTP_STYLE.containsMatchIn(text)) {
            val src = t
            t = ANY_CODE.replace(src) { m ->
                val s = m.range.first; val e = m.range.last + 1
                if (isDateOrTime(src, s, e) || isAmount(src, e)) m.value else MASK
            }
        }
        return t
    }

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
