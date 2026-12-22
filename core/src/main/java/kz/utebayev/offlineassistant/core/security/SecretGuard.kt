package kz.utebayev.offlineassistant.core.security

import kz.utebayev.offlineassistant.core.util.rxI

/** The assistant never types or sends PINs, SMS codes, CVVs or card numbers. */
object SecretGuard {
    private val CODE_WITH_CONTEXT = rxI(
        "(?<!\\p{L})(?:pin|пин|cvv2?|cvc2?|код[\\p{L}\\p{N}_]*|code|otp|пароль|password|құпиясөз|құпия\\s+сөз)[^\\p{L}\\p{N}_]{0,15}\\d{3,8}(?!\\d)"
    )
    fun containsSecret(text: String): Boolean {
        if (CODE_WITH_CONTEXT.containsMatchIn(text)) return true
        return Anonymizer.CARD.findAll(text).any { PiiChecks.luhnValid(PiiChecks.digitsOf(it.value)) }
    }
}
