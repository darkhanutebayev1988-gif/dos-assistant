package kz.utebayev.offlineassistant.core.policy

import kz.utebayev.offlineassistant.core.security.AnonymizedText
import kz.utebayev.offlineassistant.core.security.Anonymizer
import kz.utebayev.offlineassistant.core.security.SecretGuard
import java.util.UUID

/** What the owner sees: exactly the text that will leave the phone. */
data class OutgoingPreview(val requestId: String, val providerId: String, val anonymized: AnonymizedText) {
    val exactText: String get() = anonymized.text
}

/** Can only be created by ApprovalFlow.approve(), i.e. after the owner tapped Allow. */
class ApprovedRequest internal constructor(val preview: OutgoingPreview) {
    val textToSend: String get() = preview.exactText
}

sealed interface PrepareResult {
    data class Ready(val preview: OutgoingPreview) : PrepareResult
    data object ContainsSecret : PrepareResult
    data object Empty : PrepareResult
}

class ApprovalFlow(private val anonymizer: Anonymizer) {
    fun prepare(ownerPrompt: String, providerId: String, requestId: String = UUID.randomUUID().toString()): PrepareResult {
        val trimmed = ownerPrompt.trim()
        if (trimmed.isEmpty()) return PrepareResult.Empty
        val head = trimmed.take(4000)
        // Phase 3: anything that looks like an OTP / PIN / CVV / card / IBAN is refused before it could leave the phone.
        if (SecretGuard.containsSecret(head) || kz.utebayev.offlineassistant.core.security.ScamAlertFormat.containsSecret(head)) return PrepareResult.ContainsSecret
        val a = anonymizer.anonymize(kz.utebayev.offlineassistant.core.security.ScamAlertFormat.redactSecrets(head))
        if (SecretGuard.containsSecret(a.text)) return PrepareResult.ContainsSecret
        return PrepareResult.Ready(OutgoingPreview(requestId, providerId, a))
    }

    companion object {
        fun approve(preview: OutgoingPreview): ApprovedRequest = ApprovedRequest(preview)
    }
}
