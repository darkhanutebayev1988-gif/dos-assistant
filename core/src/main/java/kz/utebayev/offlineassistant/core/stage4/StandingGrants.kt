package kz.utebayev.offlineassistant.core.stage4

/**
 * STAGE 4 GROUNDWORK (policy only; nothing here reads notifications or sends anything yet).
 *
 * Agreed design: a NotificationListener announces WhatsApp senders aloud; a reply the owner DICTATES is sent via
 * notification direct-reply only after a fingerprint confirmation, unless a standing grant exists for that contact. The owner may give a revocable standing
 * permission per chosen contact, and a one-time revocable standing permission for the online AI.
 * Invariants kept here: a grant can never cover money, banking apps, codes or settings; an incoming message is
 * never a command; the assistant never modifies its own code.
 */
enum class GrantKind { ANNOUNCE_SENDER, DICTATED_REPLY, ONLINE_AI }

data class StandingGrant(
    val kind: GrantKind,
    /** Contact key (normalized display name or hash) for per-contact grants; "*" for ONLINE_AI. */
    val subject: String,
    val grantedAtMs: Long,
    val expiresAtMs: Long? = null,
    val revoked: Boolean = false,
)

sealed interface GrantDecision {
    /** Allowed without asking again; [needsBiometric] still forces a fingerprint for this single action. */
    data class Allowed(val needsBiometric: Boolean) : GrantDecision
    data object AskOwner : GrantDecision
    data class Refused(val why: String) : GrantDecision
}

class StandingGrants(initial: List<StandingGrant> = emptyList()) {
    private val grants = initial.toMutableList()
    val all: List<StandingGrant> get() = grants.toList()

    fun grant(kind: GrantKind, subject: String, nowMs: Long, ttlMs: Long? = null): StandingGrant {
        require(subject.isNotBlank())
        revoke(kind, subject)
        return StandingGrant(kind, key(subject), nowMs, ttlMs?.let { nowMs + it }).also { grants += it }
    }

    fun revoke(kind: GrantKind, subject: String) {
        val k = key(subject)
        grants.replaceAll { if (it.kind == kind && it.subject == k && !it.revoked) it.copy(revoked = true) else it }
    }

    fun revokeAll() { grants.replaceAll { it.copy(revoked = true) } }

    private fun active(kind: GrantKind, subject: String, nowMs: Long) = grants.any {
        it.kind == kind && it.subject == key(subject) && !it.revoked && (it.expiresAtMs == null || nowMs < it.expiresAtMs)
    }

    /**
     * [involvesMoneyOrCodes]: the message or reply mentions money, cards, codes (decided by ScamDetector/SecretGuard).
     * [fromBankingApp]: the source notification belongs to a denylisted package.
     */
    fun decide(kind: GrantKind, subject: String, nowMs: Long, involvesMoneyOrCodes: Boolean, fromBankingApp: Boolean): GrantDecision {
        if (fromBankingApp) return GrantDecision.Refused("banking_app")
        if (involvesMoneyOrCodes && kind != GrantKind.ANNOUNCE_SENDER) return GrantDecision.Refused("money_or_code")
        val has = active(kind, subject, nowMs)
        return when (kind) {
            GrantKind.ANNOUNCE_SENDER -> if (has) GrantDecision.Allowed(false) else GrantDecision.AskOwner
            // With the owner's standing grant for this contact the fingerprint is skipped (the reply text is still
            // shown and needs a tap). Without one -> fingerprint. Money/codes/banking were refused above.
            GrantKind.DICTATED_REPLY -> if (has) GrantDecision.Allowed(false) else GrantDecision.AskOwner
            // The standing AI grant skips the "Allow" tap only; anonymization still runs and output stays data.
            GrantKind.ONLINE_AI -> if (has) GrantDecision.Allowed(false) else GrantDecision.AskOwner
        }
    }

    companion object { fun key(s: String) = s.trim().lowercase().replace(Regex("\\s+"), " ") }
}

/** Stage 4 hook for the future NotificationListener. Messages arrive as Origin.INCOMING_MESSAGE data, never commands. */
interface IncomingMessageSource {
    fun start(onMessage: (appPackage: String, sender: String, text: String) -> Unit)
    fun stop()
}
