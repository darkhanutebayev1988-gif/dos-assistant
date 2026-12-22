package kz.utebayev.offlineassistant.core.policy

import kz.utebayev.offlineassistant.core.security.BankingDenylist
import kz.utebayev.offlineassistant.core.security.ScamDetector
import kz.utebayev.offlineassistant.core.security.ScamVerdict

sealed interface Input {
    /** Text the owner typed (stage 2: said). Never wrap cloud or SMS text in this. */
    data class Owner(val text: String, val origin: Origin = Origin.OWNER_TYPED) : Input {
        init { require(origin.isOwner) { "Owner input must have an owner origin" } }
    }
    data class Cloud(val data: CloudData) : Input
    data class IncomingSms(val text: String) : Input
}

sealed interface RouteResult {
    /** Only created by CommandRouter for owner input that passed ActionGate. */
    class Execute internal constructor(val intent: LocalIntent, val needsBiometric: Boolean) : RouteResult
    data class Blocked(val reason: DenyReason) : RouteResult
    data class ShowCloudText(val data: CloudData) : RouteResult
    data class ShowScamVerdict(val verdict: ScamVerdict) : RouteResult
    data object NotUnderstood : RouteResult
}

/**
 * The single entry point from text to action. Cloud text is NEVER parsed for intents: it can only be displayed.
 */
class CommandRouter(
    private val parser: IntentParser = IntentParser(),
    private val denylist: BankingDenylist = BankingDenylist(),
) {
    fun handle(input: Input): RouteResult = when (input) {
        is Input.Owner -> {
            val intent = parser.parse(input.text)
            if (intent == null) RouteResult.NotUnderstood else decide(intent, input.origin)
        }
        is Input.Cloud -> RouteResult.ShowCloudText(input.data)
        is Input.IncomingSms -> RouteResult.ShowScamVerdict(ScamDetector.analyze(input.text))
    }

    /** The owner confirmed an on-screen draft (possibly with cloud-filled text). Re-checked by the gate. */
    fun ownerConfirmed(intent: LocalIntent): RouteResult = decide(intent, Origin.OWNER_CONFIRMED)

    /**
     * Stage 3: the offline model classified the owner's OWN sentence into an allowlisted, validated intent.
     * It is gated exactly like a rule match from the same owner origin (biometric/deny rules unchanged).
     */
    fun interpreted(intent: LocalIntent, ownerOrigin: Origin): RouteResult =
        decide(intent, if (ownerOrigin.isOwner) ownerOrigin else Origin.LOCAL_MODEL_PROPOSAL)

    private fun decide(intent: LocalIntent, origin: Origin): RouteResult =
        when (val d = ActionGate.evaluate(intent, origin, denylist)) {
            GateDecision.Allow -> RouteResult.Execute(intent, needsBiometric = false)
            GateDecision.RequireBiometric -> RouteResult.Execute(intent, needsBiometric = true)
            is GateDecision.Deny -> RouteResult.Blocked(d.reason)
        }
}

data class ExecResult(val ok: Boolean, val message: String)

fun interface ActionSink { fun perform(intent: LocalIntent): ExecResult }

sealed interface DispatchOutcome {
    data class Performed(val result: ExecResult) : DispatchOutcome
    data object NeedsBiometric : DispatchOutcome
    data class Refused(val reason: DenyReason) : DispatchOutcome
    data object DisplayOnly : DispatchOutcome
    data object NoOp : DispatchOutcome
}

/** The only thing that calls the phone-action sink. */
class ActionDispatcher(private val sink: ActionSink) {
    fun dispatch(result: RouteResult, biometricPassed: Boolean = false): DispatchOutcome = when (result) {
        is RouteResult.Execute ->
            if (result.needsBiometric && !biometricPassed) DispatchOutcome.NeedsBiometric
            else DispatchOutcome.Performed(sink.perform(result.intent))
        is RouteResult.Blocked -> DispatchOutcome.Refused(result.reason)
        is RouteResult.ShowCloudText, is RouteResult.ShowScamVerdict -> DispatchOutcome.DisplayOnly
        RouteResult.NotUnderstood -> DispatchOutcome.NoOp
    }
}

data class SmsBodyProposal(val draft: LocalIntent.DraftSms, val source: CloudData)

/** Cloud text may only fill the BODY of an SMS the owner already drafted; the recipient never changes. */
object CloudFill {
    fun proposeSmsBody(ownerDraft: LocalIntent.DraftSms, cloud: CloudData): SmsBodyProposal =
        SmsBodyProposal(ownerDraft.copy(body = cloud.text.trim().take(1000)), cloud)

    /** Owner tapped "use this text". Sending still needs router.ownerConfirmed(...) + biometrics. */
    fun acceptByOwner(p: SmsBodyProposal): LocalIntent.DraftSms = p.draft
}
