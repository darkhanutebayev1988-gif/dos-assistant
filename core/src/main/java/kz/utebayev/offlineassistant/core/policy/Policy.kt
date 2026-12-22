package kz.utebayev.offlineassistant.core.policy

import kz.utebayev.offlineassistant.core.security.BankingDenylist
import kz.utebayev.offlineassistant.core.security.SecretGuard

/** Where a piece of text came from. Only owner origins may ever produce an action. */
enum class Origin(val isOwner: Boolean) {
    OWNER_TYPED(true),
    /** Owner explicitly confirmed a draft on screen (e.g. tapped Send). */
    OWNER_CONFIRMED(true),
    /** Stage 2: offline voice. Sensitive actions still need biometrics, voice alone never unlocks them. */
    OWNER_VOICE(true),
    CLOUD_RESPONSE(false),
    INCOMING_MESSAGE(false),
    /** Stage 3: a local LLM may PROPOSE an intent; the owner must confirm it (-> OWNER_CONFIRMED). */
    LOCAL_MODEL_PROPOSAL(false),
}

/** Untrusted text from a cloud AI. There is intentionally no API that turns it into a command. */
class CloudData(val providerId: String, text: String) {
    val text: String = text.take(MAX_CHARS)
    override fun toString(): String = "CloudData(provider=" + providerId + ", chars=" + text.length + ")"
    companion object { const val MAX_CHARS = 8000 }
}

sealed interface LocalIntent {
    data class SetAlarm(val hour: Int, val minute: Int, val label: String?) : LocalIntent
    data class OpenApp(val query: String) : LocalIntent
    data class DraftSms(val to: String, val body: String) : LocalIntent
    data class Call(val number: String) : LocalIntent
    data class Reminder(val delayMinutes: Long, val text: String) : LocalIntent
    data class AskCloud(val prompt: String) : LocalIntent
    data class CheckScam(val text: String) : LocalIntent
    data class MoneyRequest(val text: String) : LocalIntent
    data object Help : LocalIntent
    /** A bare "сұра" / "ask" with no question: the UI asks the owner to type the question. */
    data object AskNeedsQuestion : LocalIntent
    /** Stage 4: list messages captured by the notification listener. */
    data object ListMessages : LocalIntent
    /** Read the phone's call log (offline only; never sent to the online AI). */
    data object ListCalls : LocalIntent
    /** Turn spoken announcements of new messenger messages on/off. */
    data class SetAnnounce(val on: Boolean) : LocalIntent
    /** Call back the last caller from the call log (dialer after fingerprint). */
    data object CallBack : LocalIntent
    /** Voice/video call to a contact through WhatsApp's own contact row (resolved on the phone, then confirmed). */
    data class WhatsAppCall(val contact: String, val video: Boolean) : LocalIntent
    /** v23: new WhatsApp message to a contact; text null = ask for the text by voice (7 s follow-up). Always fingerprint-confirmed. */
    data class WhatsAppMessage(val contact: String, val text: String? = null) : LocalIntent
    /** «...аласың ба?»: answers what Dos can do; never an action. topic = Capability.topic(). */
    data class CapabilityQuestion(val topic: String) : LocalIntent
    /** v13 «Сенімді контактілер»: add (after biometric), remove, list. Calls only are affected by the list. */
    data class TrustedAdd(val name: String) : LocalIntent
    data class TrustedRemove(val name: String) : LocalIntent
    data object TrustedList : LocalIntent
    /** v15: «Береке жаса» - a contact and a "make" verb but no call word: Dos asks WhatsApp / Видео / Жоқ instead of guessing. */
    data class CallHint(val contact: String) : LocalIntent
    /** Stage 4: direct reply; contact null = the last sender. Always shown first, then fingerprint (or standing grant). */
    data class ReplyMessage(val contact: String?, val text: String) : LocalIntent
    /** v21 offline screen navigation, reading and safe tap via AccessibilityService (never in banking apps). */
    data object ScreenBack : LocalIntent
    data object ScreenHome : LocalIntent
    data object ScreenRecents : LocalIntent
    data class ScreenScroll(val down: Boolean) : LocalIntent
    data object ReadScreen : LocalIntent
    data class ScreenTap(val label: String) : LocalIntent
}

enum class DenyReason { NOT_FROM_OWNER, BANKING_APP, SECRET_CODE, MONEY_NOT_SUPPORTED }

/** Kinds of action that always require BiometricPrompt(BIOMETRIC_STRONG). */
enum class SensitiveKind { SEND_SMS, CALL, DELETE, SETTINGS_CHANGE, MONEY }

sealed interface GateDecision {
    data object Allow : GateDecision
    data object RequireBiometric : GateDecision
    data class Deny(val reason: DenyReason) : GateDecision
}

object ActionGate {
    fun evaluate(intent: LocalIntent, origin: Origin, denylist: BankingDenylist): GateDecision {
        if (!origin.isOwner) return GateDecision.Deny(DenyReason.NOT_FROM_OWNER)
        return when (intent) {
            is LocalIntent.MoneyRequest -> GateDecision.Deny(DenyReason.MONEY_NOT_SUPPORTED)
            is LocalIntent.OpenApp ->
                if (denylist.matchesQuery(intent.query)) GateDecision.Deny(DenyReason.BANKING_APP) else GateDecision.Allow
            is LocalIntent.DraftSms ->
                if (SecretGuard.containsSecret(intent.body)) GateDecision.Deny(DenyReason.SECRET_CODE) else GateDecision.RequireBiometric
            is LocalIntent.Call -> GateDecision.RequireBiometric
            is LocalIntent.ReplyMessage ->
                if (SecretGuard.containsSecret(intent.text)) GateDecision.Deny(DenyReason.SECRET_CODE) else GateDecision.RequireBiometric
            LocalIntent.ListMessages, LocalIntent.ListCalls, is LocalIntent.SetAnnounce -> GateDecision.Allow
            LocalIntent.CallBack, is LocalIntent.WhatsAppCall, is LocalIntent.WhatsAppMessage -> GateDecision.RequireBiometric
            is LocalIntent.CapabilityQuestion -> GateDecision.Allow
            is LocalIntent.TrustedAdd -> GateDecision.RequireBiometric
            is LocalIntent.TrustedRemove, LocalIntent.TrustedList, is LocalIntent.CallHint -> GateDecision.Allow
            is LocalIntent.AskCloud ->
                if (SecretGuard.containsSecret(intent.prompt)) GateDecision.Deny(DenyReason.SECRET_CODE) else GateDecision.Allow
            is LocalIntent.Reminder, is LocalIntent.SetAlarm, is LocalIntent.CheckScam, LocalIntent.Help, LocalIntent.AskNeedsQuestion -> GateDecision.Allow
            LocalIntent.ScreenBack, LocalIntent.ScreenHome, LocalIntent.ScreenRecents, is LocalIntent.ScreenScroll, LocalIntent.ReadScreen -> GateDecision.Allow
            is LocalIntent.ScreenTap ->
                if (kz.utebayev.offlineassistant.core.android.ScreenPaymentGuard.isPaymentLabel(intent.label) || denylist.matchesQuery(intent.label))
                    GateDecision.Deny(DenyReason.MONEY_NOT_SUPPORTED) else GateDecision.Allow
        }
    }
}
