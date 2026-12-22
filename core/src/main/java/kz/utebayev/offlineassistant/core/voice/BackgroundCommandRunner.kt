package kz.utebayev.offlineassistant.core.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kz.utebayev.offlineassistant.core.R
import kz.utebayev.offlineassistant.core.android.AndroidActionExecutor
import kz.utebayev.offlineassistant.core.android.AppLang
import kz.utebayev.offlineassistant.core.android.BackgroundDecision
import kz.utebayev.offlineassistant.core.android.BackgroundEligibility
import kz.utebayev.offlineassistant.core.android.CoreSettings
import kz.utebayev.offlineassistant.core.audit.AuditLogger
import kz.utebayev.offlineassistant.core.calls.CallLogFormat
import kz.utebayev.offlineassistant.core.calls.CallLogReader
import kz.utebayev.offlineassistant.core.calls.CallType
import kz.utebayev.offlineassistant.core.contacts.TrustedStore
import kz.utebayev.offlineassistant.core.llm.LearnedPhrases
import kz.utebayev.offlineassistant.core.llm.LlmDecision
import kz.utebayev.offlineassistant.core.llm.LlmIntentValidator
import kz.utebayev.offlineassistant.core.messages.Inbox
import kz.utebayev.offlineassistant.core.messages.MessengerListener
import kz.utebayev.offlineassistant.core.policy.ActionDispatcher
import kz.utebayev.offlineassistant.core.policy.CommandRouter
import kz.utebayev.offlineassistant.core.policy.DenyReason
import kz.utebayev.offlineassistant.core.policy.DispatchOutcome
import kz.utebayev.offlineassistant.core.policy.Input
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.policy.Origin
import kz.utebayev.offlineassistant.core.policy.RouteResult
import kz.utebayev.offlineassistant.core.security.BankingDenylist

/**
 * v21 headless background execution for wake-word commands.
 * Safe, non-biometric local intents run directly without opening MainActivity, speaking a short confirmation via TTS
 * and logging to the audit log. Anything needing biometrics, confirmation, or full UI returns false so
 * VoiceDelivery launches MainActivity as before. 100% offline.
 */
object BackgroundCommandRunner {
    private val auditScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun log(ctx: Context, cat: String, ev: String, detail: String = "") {
        val app = ctx.applicationContext
        auditScope.launch { runCatching { AuditLogger.get(app).log(cat, ev, detail) } }
    }

    /**
     * Returns true if the command was handled completely in the background (do NOT launch MainActivity).
     * Returns false if MainActivity should open to handle it (e.g., biometrics, UI card, or backgroundExec off).
     */
    fun tryRun(ctx: Context, raw: String, speak: (String) -> Unit): Boolean {
        val settings = CoreSettings(ctx)
        if (!settings.backgroundExecEnabled) return false
        val normalized = VoiceText.normalize(raw, settings.wakeWords).trim()
        if (normalized.isEmpty()) return false

        val denylist = BankingDenylist(settings.extraDenylist)
        val router = CommandRouter(IntentParser(), denylist)
        var routed = router.handle(Input.Owner(normalized, Origin.OWNER_VOICE))
        if (routed is RouteResult.NotUnderstood) {
            val learned = LearnedPhrases(
                load = { ctx.getSharedPreferences("llm_learned", 0).all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap() },
                save = {},
            )
            val hit = runCatching { learned.lookup(normalized) }.getOrNull() ?: return false
            val validated = LlmIntentValidator.validate(hit, normalized)
            if (validated is LlmDecision.Act) routed = router.interpreted(validated.option.intent, Origin.OWNER_VOICE)
            else return false
        }

        val lc = AppLang.context(ctx, settings.voiceLang)
        when (BackgroundEligibility.decide(routed)) {
            BackgroundDecision.OPEN_UI -> return false
            BackgroundDecision.SPEAK_BLOCKED -> {
                val reason = (routed as RouteResult.Blocked).reason
                val msg = lc.getString(when (reason) {
                    DenyReason.NOT_FROM_OWNER -> R.string.blocked_not_owner
                    DenyReason.BANKING_APP -> R.string.blocked_banking
                    DenyReason.SECRET_CODE -> R.string.blocked_secret
                    DenyReason.MONEY_NOT_SUPPORTED -> R.string.blocked_money
                })
                log(ctx, "bg_command", "blocked", reason.name)
                if (settings.ttsEnabled) speak(msg)
                return true
            }
            BackgroundDecision.RUN_HEADLESS -> {
                val exec = routed as RouteResult.Execute
                val msg = executeHeadless(ctx, lc, settings, denylist, exec) ?: return false
                log(ctx, "bg_command", "performed", exec.intent.javaClass.simpleName)
                if (settings.ttsEnabled && msg.isNotBlank()) speak(msg)
                return true
            }
        }
    }

    /** Returns the message to speak, or null to fall back to opening MainActivity (e.g. missing runtime permission). */
    private fun executeHeadless(
        ctx: Context,
        lc: Context,
        settings: CoreSettings,
        denylist: BankingDenylist,
        routed: RouteResult.Execute,
    ): String? {
        return when (val i = routed.intent) {
        is LocalIntent.SetAnnounce -> {
            settings.announceEnabled = i.on
            lc.getString(when {
                !i.on -> R.string.announce_off
                MessengerListener.accessGranted(ctx) -> R.string.announce_on
                else -> R.string.announce_on_no_access
            })
        }
        LocalIntent.ListMessages -> {
            val list = Inbox.inbox.recent(System.currentTimeMillis())
            if (list.isEmpty()) lc.getString(if (MessengerListener.accessGranted(ctx)) R.string.msg_none_wa else R.string.msg_no_access)
            else lc.getString(R.string.msg_list_title) + " " + list.takeLast(5).joinToString(". ") {
                it.sender + " (" + it.app + "): " + it.text.take(80)
            }
        }
        LocalIntent.ListCalls -> {
            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return null
            val hasContacts = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
            val entries = runCatching { CallLogReader.read(ctx, 20, hasContacts) }.getOrNull() ?: return null
            val shown = CallLogFormat.recent(entries, 3)
            if (shown.isEmpty()) lc.getString(R.string.calls_none)
            else lc.getString(R.string.calls_title) + " " + shown.joinToString(". ") { c ->
                val who = c.name ?: c.number
                val type = lc.getString(when (c.type) {
                    CallType.MISSED -> R.string.calls_missed; CallType.INCOMING -> R.string.calls_incoming
                    CallType.OUTGOING -> R.string.calls_outgoing; CallType.REJECTED -> R.string.calls_rejected; CallType.OTHER -> R.string.calls_other
                })
                "$who ($type)"
            }
        }
        is LocalIntent.CapabilityQuestion -> lc.getString(when (i.topic) {
            "wa_call" -> R.string.cap_wa_call; "messages" -> R.string.cap_messages; "calls" -> R.string.cap_calls
            "call" -> R.string.cap_call; "alarm" -> R.string.cap_alarm; "reminder" -> R.string.cap_reminder
            "sms" -> R.string.cap_sms; "open" -> R.string.cap_open; "screen" -> R.string.cap_screen
            "scam" -> R.string.cap_scam; "money" -> R.string.cap_money; "online" -> R.string.cap_online; else -> R.string.cap_other
        })
        LocalIntent.TrustedList -> {
            val list = runCatching { TrustedStore(ctx).all() }.getOrDefault(emptyList())
            if (list.isEmpty()) lc.getString(R.string.trusted_none)
            else lc.getString(R.string.trusted_list_title) + " " + list.joinToString(", ") { it.name }
        }
        else -> {
            val dispatcher = ActionDispatcher(AndroidActionExecutor(ctx.applicationContext, { denylist }, { lc }))
            when (val o = dispatcher.dispatch(routed, biometricPassed = false)) {
                is DispatchOutcome.Performed -> o.result.message
                DispatchOutcome.NeedsBiometric -> null
                else -> null
            }
        }
        }
    }
}
