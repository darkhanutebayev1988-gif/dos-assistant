package kz.utebayev.offlineassistant.core.ui

import android.content.Intent
import kz.utebayev.offlineassistant.core.voice.Beep

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kz.utebayev.offlineassistant.core.R
import kz.utebayev.offlineassistant.core.android.AndroidActionExecutor
import kz.utebayev.offlineassistant.core.android.ContactNames
import kz.utebayev.offlineassistant.core.android.CoreSettings
import kz.utebayev.offlineassistant.core.audit.AuditLogger
import kz.utebayev.offlineassistant.core.crash.CrashHandler
import kz.utebayev.offlineassistant.core.gateway.GatewayClient
import kz.utebayev.offlineassistant.core.gateway.GatewayUnavailable
import kz.utebayev.offlineassistant.core.identity.AssistantNames
import kz.utebayev.offlineassistant.core.policy.ActionDispatcher
import kz.utebayev.offlineassistant.core.policy.ApprovalFlow
import kz.utebayev.offlineassistant.core.policy.CloudData
import kz.utebayev.offlineassistant.core.policy.CloudFill
import kz.utebayev.offlineassistant.core.policy.CommandRouter
import kz.utebayev.offlineassistant.core.policy.DenyReason
import kz.utebayev.offlineassistant.core.policy.DispatchOutcome
import kz.utebayev.offlineassistant.core.policy.Input
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.policy.Origin
import kz.utebayev.offlineassistant.core.gateway.GatewayError
import kz.utebayev.offlineassistant.core.voice.ModelCatalog
import kz.utebayev.offlineassistant.core.voice.ModelRejected
import kz.utebayev.offlineassistant.core.voice.ModelStore
import kz.utebayev.offlineassistant.core.voice.SpeechModel
import kz.utebayev.offlineassistant.core.voice.TtsSpeaker
import kz.utebayev.offlineassistant.core.voice.VoiceLanguage
import kz.utebayev.offlineassistant.core.voice.VoiceText
import kz.utebayev.offlineassistant.core.voice.VoskModels
import kz.utebayev.offlineassistant.core.voice.VoskSpeechInput
import kz.utebayev.offlineassistant.core.voice.WakeWordService
import kz.utebayev.offlineassistant.core.voice.WakeCommandFilter
import kz.utebayev.offlineassistant.core.voice.WakeMute
import kz.utebayev.offlineassistant.core.voice.SpeakerVerifier
import kz.utebayev.offlineassistant.core.voice.VoiceprintStore
import kz.utebayev.offlineassistant.core.voice.PcmRecorder
import kz.utebayev.offlineassistant.core.identity.WakePhrases
import kz.utebayev.offlineassistant.core.voice.SpeechActivity
import kz.utebayev.offlineassistant.core.voice.EchoFilter
import kz.utebayev.offlineassistant.core.voice.ReplyLang
import kz.utebayev.offlineassistant.core.messages.GrantStore
import kz.utebayev.offlineassistant.core.messages.Inbox
import kz.utebayev.offlineassistant.core.messages.IncomingMessage
import kz.utebayev.offlineassistant.core.messages.MessengerListener
import kz.utebayev.offlineassistant.core.messages.ReplyExpired
import kz.utebayev.offlineassistant.core.stage4.GrantDecision
import kz.utebayev.offlineassistant.core.stage4.GrantKind
import kz.utebayev.offlineassistant.core.stage4.StandingGrant
import kz.utebayev.offlineassistant.core.stage4.StandingGrants
import kz.utebayev.offlineassistant.core.policy.OutgoingPreview
import kz.utebayev.offlineassistant.core.policy.PrepareResult
import kz.utebayev.offlineassistant.core.policy.RouteResult
import kz.utebayev.offlineassistant.core.security.Anonymizer
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import kz.utebayev.offlineassistant.core.security.Hashing
import kz.utebayev.offlineassistant.core.security.ScamDetector
import kz.utebayev.offlineassistant.core.security.ScamVerdict
import kz.utebayev.offlineassistant.core.security.SecretGuard
import java.util.UUID
import kz.utebayev.offlineassistant.core.contacts.ContactMatcher
import kz.utebayev.offlineassistant.core.policy.FollowUp
import kz.utebayev.offlineassistant.core.android.WhatsAppCaller
import kz.utebayev.offlineassistant.core.llm.LearnedPhrases
import kz.utebayev.offlineassistant.core.llm.LlmDecision
import kz.utebayev.offlineassistant.core.llm.LlmEngine
import kz.utebayev.offlineassistant.core.llm.LlmIntentValidator
import kz.utebayev.offlineassistant.core.llm.LlmModelStore
import kz.utebayev.offlineassistant.core.llm.LlmOption
import kz.utebayev.offlineassistant.ipc.IpcContract
import kotlinx.coroutines.withTimeoutOrNull
import kz.utebayev.offlineassistant.core.calls.CallEntry
import kz.utebayev.offlineassistant.core.calls.CallLogFormat
import kz.utebayev.offlineassistant.core.calls.CallLogReader
import kz.utebayev.offlineassistant.core.calls.CallType

fun newId(): String = UUID.randomUUID().toString()

sealed interface ChatItem {
    val id: String
    /** [heard]: v16, what the recognizer heard (before the owner's dictionary), for «Мен былай деп айтқан едім…». */
    data class Owner(override val id: String, val text: String, val voice: Boolean = false, val heard: String? = null) : ChatItem
    data class Info(override val id: String, val text: String, val warning: Boolean = false, val heard: String? = null) : ChatItem
    /** v16 «Есте сақтайын ба? heard → correct»: saved only on «Иә». */
    data class CorrectionOffer(override val id: String, val heard: String, val correct: String, val answered: Boolean = false) : ChatItem
    data class PendingCloud(override val id: String, val preview: OutgoingPreview, val smsDraftId: String?) : ChatItem
    data class CloudReply(override val id: String, val data: CloudData, val smsDraftId: String?) : ChatItem
    data class SmsDraft(override val id: String, val draft: LocalIntent.DraftSms, val sent: Boolean = false) : ChatItem
    data class PendingCall(override val id: String, val call: LocalIntent.Call, val done: Boolean = false,
        val fromCallLog: Boolean = false, val display: String? = null) : ChatItem
    /** Call-log summary: local only (no cloud button, never anonymized/sent). */
    data class CallList(override val id: String, val text: String) : ChatItem
    data class CallLogPermission(override val id: String, val action: String, val done: Boolean = false) : ChatItem
    data class Scam(override val id: String, val verdict: ScamVerdict) : ChatItem
    /** v24: a tapped incoming-SMS scam alert: sender, redacted SMS, reasons. Display only (never parsed or spoken as a command). */
    data class ScamAlert(override val id: String, val sender: String?, val body: String, val level: kz.utebayev.offlineassistant.core.security.ScamLevel, val reasons: List<String>, val timeMs: Long) : ChatItem
    /** Owner's unrecognized text; buttons offer to ask the cloud AI. Nothing is sent until the owner taps and approves. */
    /** Stage 4: incoming messenger message (DATA, never a command). */
    data class Incoming(override val id: String, val msg: IncomingMessage) : ChatItem
    data class ReplyDraft(override val id: String, val messageId: Long, val sender: String, val app: String, val text: String,
        val needsBiometric: Boolean, val grantable: Boolean, val sent: Boolean = false) : ChatItem
    data class CloudOffer(override val id: String, val text: String, val providerId: String, val answered: Boolean = false,
        val shownAtMs: Long = System.currentTimeMillis()) : ChatItem
    /** Stage 3: the local model's reading of a free-form command, shown before anything with an effect runs. */
    data class LlmConfirm(override val id: String, val intent: LocalIntent, val label: String, val phrase: String,
        val offerLearn: Boolean, val answered: Boolean = false, val alternatives: List<LlmOption> = emptyList(),
        val fromLearned: Boolean = false) : ChatItem
    /** WhatsApp call: one resolved contact, confirmed with the same fingerprint rule as a normal call. */
    data class WaCall(override val id: String, val contactId: Long, val name: String, val video: Boolean, val done: Boolean = false) : ChatItem
    /** v15: «Береке жаса» (no call word): WhatsApp / Видео / Жоқ. */
    data class CallHintCard(override val id: String, val contactId: Long, val name: String, val answered: Boolean = false) : ChatItem
    /** v13: add a trusted contact, confirmed with the fingerprint. */
    data class TrustedAddCard(override val id: String, val contact: kz.utebayev.offlineassistant.core.contacts.TrustedContact, val done: Boolean = false) : ChatItem
    /** v23: WhatsApp message draft to a contact; sent to WhatsApp (chat opened with the text) only after the fingerprint. */
    data class WaMsgDraft(override val id: String, val contactId: Long, val name: String, val phone: String, val text: String, val done: Boolean = false, val cancelled: Boolean = false) : ChatItem
    /** v13: several contacts matched a trusted add/remove command; the owner picks one. */
    data class TrustedChoices(override val id: String, val candidates: List<Pair<Long, String>>, val add: Boolean, val answered: Boolean = false) : ChatItem
    /** WhatsApp call: several contacts matched; the owner picks one. */
    data class WaChoices(override val id: String, val candidates: List<Pair<Long, String>>, val video: Boolean, val answered: Boolean = false,
        /** true = nothing matched confidently; these are only the closest guesses. */
        val guess: Boolean = false) : ChatItem
    /** Stage 3: the model was unsure; 1-3 allowlisted actions as buttons. */
    data class LlmChoices(override val id: String, val options: List<LlmOption>, val labels: List<String>, val phrase: String,
        val answered: Boolean = false) : ChatItem
    /** «Бұл сөзді осы командаға жаттап алайын ба?» */
    data class LearnOffer(override val id: String, val phrase: String, val json: String, val answered: Boolean = false) : ChatItem
}

private const val ONLINE_SUBJECT = "online_ai_auto"
private val YES_WORDS = setOf("иә", "ия", "иа", "да", "yes", "ok", "окей", "жарайды", "сұра", "спроси", "ask")
private val NO_WORDS = setOf("жоқ", "жок", "нет", "no", "керек емес", "не надо")

class AssistantViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx: Application get() = getApplication()
    val settings = CoreSettings(app)
    /** Non-null when a subsystem failed at startup; the UI shows it as an error banner instead of crashing. */
    var startupError by mutableStateOf<String?>(null); private set
    fun clearStartupError() { startupError = null }
    fun reportError(where: String, t: Throwable) {
        CrashHandler.recordNonFatal(ctx, where, t)
        startupError = where + ": " + (t.message ?: t.javaClass.simpleName) + "\n" + t.javaClass.name
    }
    private val errHandler = CoroutineExceptionHandler { _, t -> reportError("coroutine", t) }
    val audit: AuditLogger? = try { AuditLogger.get(app) } catch (t: Throwable) { reportError("audit-log init", t); null }
    private val gateway = GatewayClient(app)
    private var denylist = BankingDenylist(settings.extraDenylist)
    private var router = CommandRouter(IntentParser(), denylist)
    private val dispatcher = ActionDispatcher(AndroidActionExecutor(app, { denylist }, { langContext(replyLang) }))

    val items = mutableStateListOf<ChatItem>()
    var assistantName by mutableStateOf(settings.name); private set
    var gatewayProviders by mutableStateOf<List<String>?>(null); private set

    /** Language of the current command ("kk"/"ru"/"en"): replies, buttons and TTS follow it. */
    var replyLang by mutableStateOf(settings.voiceLang); private set
    private val langCtx = HashMap<String, android.content.Context>()

    init {
        try { assistantName?.let { greet(it) } } catch (t: Throwable) { reportError("init", t) }
        viewModelScope.launch(errHandler) { Inbox.events.collect { onIncoming(it) } }
    }

    fun langContext(lang: String): android.content.Context = langCtx.getOrPut(lang) {
        val cfg = android.content.res.Configuration(ctx.resources.configuration)
        cfg.setLocale(java.util.Locale(lang))
        ctx.createConfigurationContext(cfg)
    }
    private fun s(id: Int, vararg a: Any): String = langContext(replyLang).getString(id, *a)
    /** Item id -> language it was produced in (for card buttons). */
    val itemLang = mutableStateMapOf<String, String>()
    /** Animated "thinking…" indicator while the online AI answers. */
    var cloudThinking by mutableStateOf(false); private set
    private fun log(cat: String, ev: String, detail: String = "") {
        viewModelScope.launch(Dispatchers.IO + errHandler) { try { audit?.log(cat, ev, detail) } catch (t: Exception) { reportError("audit-log write", t) } }
    }
    /** v24: passive display of a scam-SMS alert. The SMS body is untrusted data: it never reaches IntentParser/CommandRouter/TTS. */
    fun showScamAlert(sender: String?, body: String, level: String, reasons: List<String>, timeMs: Long) {
        val lvl = runCatching { kz.utebayev.offlineassistant.core.security.ScamLevel.valueOf(level) }.getOrDefault(kz.utebayev.offlineassistant.core.security.ScamLevel.SUSPICIOUS)
        val safeBody = kz.utebayev.offlineassistant.core.security.ScamAlertFormat.preview(body)
        items += ChatItem.ScamAlert(newId(), sender?.takeIf { it.isNotBlank() }, safeBody, lvl, reasons, timeMs)
        log("scam", "alert_opened", "level=" + lvl)
    }

    private fun info(text: String, warning: Boolean = false) { items += ChatItem.Info(newId(), text, warning) }
    private fun mask(n: String): String = if (n.length <= 4) "****" else "***" + n.takeLast(4)
    private fun greet(name: String) = info(s(R.string.greeting, name))

    /** First launch or rename. Returns false if the name is invalid. */
    fun setAssistantName(raw: String, firstLaunch: Boolean): Boolean {
        val n = AssistantNames.normalize(raw) ?: return false
        settings.setName(n)
        assistantName = n
        log("settings", if (firstLaunch) "assistant_named" else "assistant_renamed", "name=" + n)
        if (firstLaunch) greet(n) else info(s(R.string.renamed, n))
        return true
    }

    private var lastOwnerText: String = ""
    private var lastOrigin: Origin = Origin.OWNER_TYPED

    /** Typed and spoken commands take the SAME path: IntentParser -> ActionGate (biometric for sensitive actions). */
    fun submit(text: String, origin: Origin = Origin.OWNER_TYPED) {
        val t = text.trim()
        if (t.isEmpty()) return
        lastOwnerText = t
        lastOrigin = origin
        pendingLearn = null
        val voice = origin == Origin.OWNER_VOICE
        replyLang = if (voice) voiceLang else ReplyLang.detect(t, replyLang)
        val openOffer = items.lastOrNull { it is ChatItem.CloudOffer && !it.answered } as? ChatItem.CloudOffer
        val word = t.lowercase().trim(' ', '.', '!', ',')
        val note = pendingOwnerNote; pendingOwnerNote = null
        val dictHeard = pendingDictHeard; pendingDictHeard = null
        val shown = when {
            voice && dictHeard != null -> t + "\n" + s(R.string.dict_corrected)
            note != null -> t + "\n" + s(R.string.asr_corrected, note)
            else -> t
        }
        items += ChatItem.Owner(newId(), shown, voice, heard = if (voice) (dictHeard ?: t) else null)
        if (openOffer != null && word in YES_WORDS) { acceptCloudOffer(openOffer, checkTiming = false); return }
        if (openOffer != null && word in NO_WORDS) { declineCloudOffer(openOffer, checkTiming = false); return }
        val openLlm = items.lastOrNull { it is ChatItem.LlmConfirm && !it.answered } as? ChatItem.LlmConfirm
        if (openLlm != null && word in YES_WORDS) { confirmLlm(openLlm); return }
        if (openLlm != null && word in NO_WORDS) { declineLlm(openLlm); return }
        val openLearn = items.lastOrNull { it is ChatItem.LearnOffer && !it.answered } as? ChatItem.LearnOffer
        if (openLearn != null && (word in YES_WORDS || word == "жатта" || word == "запомни")) { answerLearn(openLearn, true); return }
        if (openLearn != null && word in NO_WORDS) { answerLearn(openLearn, false); return }
        val openCorr = items.lastOrNull { it is ChatItem.CorrectionOffer && !it.answered } as? ChatItem.CorrectionOffer
        if (openCorr != null && word in YES_WORDS) { answerCorrection(openCorr, true); return }
        if (openCorr != null && word in NO_WORDS) { answerCorrection(openCorr, false); return }
        // A new command silently supersedes any unanswered offer (no "declined" text).
        for (k in items.indices) { val o = items[k]; if (o is ChatItem.CloudOffer && !o.answered) items[k] = o.copy(answered = true) }
        for (k in items.indices) { val o = items[k]; if (o is ChatItem.LearnOffer && !o.answered) items[k] = o.copy(answered = true) }
        for (k in items.indices) { val o = items[k]; if (o is ChatItem.CorrectionOffer && !o.answered) items[k] = o.copy(answered = true) }
        // A new command closes older unanswered model cards, so only one card belongs to the current input.
        for (k in items.indices) {
            val o = items[k]
            if (o is ChatItem.LlmConfirm && !o.answered) items[k] = o.copy(answered = true)
            if (o is ChatItem.LlmChoices && !o.answered) items[k] = o.copy(answered = true)
        }
        if (VoiceText.isBareName(t, settings.wakeWords)) { answerBareName(); return }
        if (FollowUp.isRetry(t) && lastFailedWaCall != null) { answerFollowUp(); return }
        if (FollowUp.isComplaint(t) && (lastFailedWaCall != null || lastFailedWa != null || items.any { it is ChatItem.Info && it.warning })) { answerFollowUp(); return }
        var cmd = t
        val nowMs = android.os.SystemClock.elapsedRealtime()
        val prevFrag = alarmFragment
        val merged = if (prevFrag != null) kz.utebayev.offlineassistant.core.policy.AlarmPhrase.merge(prevFrag.text, nowMs - prevFrag.at, t) else null
        if (merged != null) { cmd = merged; alarmFragment = null; log("command", "alarm_fragments_merged") }
        else {
            alarmFragment = null
            val frag = kz.utebayev.offlineassistant.core.policy.AlarmPhrase.fragment(t)
            if (frag != null) {
                alarmFragment = AlarmFragment(t, nowMs)
                log("command", "alarm_fragment", frag.name)
                info(s(if (frag == kz.utebayev.offlineassistant.core.policy.AlarmPhrase.Fragment.ALARM_ONLY) R.string.alarm_need_time else R.string.alarm_need_word))
                return
            }
        }
        log("command", if (voice) "owner_voice" else "owner_typed", cmd)
        handle(router.handle(Input.Owner(cmd, origin)))
    }

    // ---------------- Stage 2: voice ----------------
    val models = ModelStore(app)
    var voiceLang by mutableStateOf(settings.voiceLang); private set
    var ttsEnabled by mutableStateOf(settings.ttsEnabled); private set
    var wakeEnabled by mutableStateOf(settings.wakeWordEnabled); private set
    var listening by mutableStateOf(false); private set
    /** Set when opened from the wake-word notification: the Command screen starts listening (after the mic check). */
    var listenRequested by mutableStateOf(false)
    var partial by mutableStateOf(""); private set
    /** model id -> null (idle) or a progress / status text */
    val modelProgress = mutableStateMapOf<String, String>()
    var modelsVersion by mutableStateOf(0); private set
    private var speech: kz.utebayev.offlineassistant.core.voice.OfflineSpeechInput? = null
    private var tts: TtsSpeaker? = null
    private var ttsLocale: java.util.Locale? = null
    private var spoken = 0

    fun currentModel(): SpeechModel? = ModelCatalog.byId(voiceLang)
    fun isModelInstalled(m: SpeechModel): Boolean = try { models.isInstalled(m) } catch (_: Exception) { false }

    private fun preferredTtsLocale() = when (voiceLang) { "ru" -> VoiceLanguage.RUSSIAN; "en" -> VoiceLanguage.ENGLISH; else -> VoiceLanguage.KAZAKH }

    private fun ensureTts(): TtsSpeaker? {
        if (!ttsEnabled) return null
        val loc = preferredTtsLocale()
        if (tts != null) return tts
        ttsLocale = loc
        tts = try {
            TtsSpeaker(ctx, loc) { choice ->
                viewModelScope.launch(errHandler) {
                    when {
                        choice.locale == null -> info(s(R.string.tts_none), true)
                        choice.fellBackToRussian -> info(s(R.string.tts_fallback_ru))
                    }
                }
            }
        } catch (t: Throwable) { reportError("tts", t); null }
        return tts
    }

    /** Called by the UI when the chat grows: speaks new replies from Dos (never the owner's own text). */
    fun onItemsChanged() {
        if (spoken > items.size) spoken = items.size
        val new = items.subList(spoken, items.size).toList()
        spoken = items.size
        new.forEach { if (it.id !in itemLang) itemLang[it.id] = replyLang }
        // Never speak while any mic is open (echo fix); new items are still shown in the chat.
        if (!ttsEnabled || listening || SpeechActivity.micActive) return
        val sp = ensureTts() ?: return
        sp.setLocale(when (replyLang) { "ru" -> VoiceLanguage.RUSSIAN; "en" -> VoiceLanguage.ENGLISH; else -> VoiceLanguage.KAZAKH })
        for (it in new) when (it) {
            is ChatItem.Info -> sp.speak(it.text)
            is ChatItem.CloudReply -> sp.speak(it.data.text)
            is ChatItem.Scam -> sp.speak(s(R.string.tts_scam_alert))
            is ChatItem.CloudOffer -> sp.speak(s(R.string.fallback_offer, providerLabel(it.providerId)))
            is ChatItem.CallList -> sp.speak(it.text)
            is ChatItem.CallLogPermission -> sp.speak(s(R.string.calls_perm_short))
            else -> {}
        }
    }

    fun startListening() {
        val m = currentModel()
        if (m == null || !isModelInstalled(m)) { info(s(R.string.voice_no_model), true); return }
        if (listening) return
        // Echo fix: stop every TTS voice at once, pause the wake word, and wait until the speaker is quiet.
        SpeechActivity.stopAllSpeech()
        WakeWordService.pause(ctx)
        SpeechActivity.micActive = true
        listening = true; partial = ""
        val session = ++listenSession
        val input = kz.utebayev.offlineassistant.core.voice.SpeechEngines.create(ctx, models.path(m)).also { speech = it }
        log("voice", "listen_start", "lang=" + m.id + "; engine=" + (if (input is kz.utebayev.offlineassistant.core.voice.WhisperSpeechInput) "whisper" else "vosk"))
        viewModelScope.launch(errHandler) {
            kotlinx.coroutines.delay(SpeechActivity.quietWaitMs())
            if (!listening || speech !== input || session != listenSession) return@launch
            // A stale session (mic re-tapped, new request started) can never post a result or "nothing heard".
            input.listenOnce(
                onPartial = { if (session == listenSession) partial = it },
                onFinal = { raw -> if (session == listenSession) { endListening(); submitVoiceRaw(raw) } },
                onError = { e -> if (session == listenSession) { endListening(); info(s(R.string.voice_error, e), true); log("voice", "error", e) } },
            )
        }
    }

    private var listenSession = 0
    private fun endListening() {
        listening = false; partial = ""
        speech = null
        SpeechActivity.micActive = false
        WakeWordService.resume(ctx)
    }

    /** Recognized speech (mic button, wake word, assistant button, tile, widget) -> the normal owner path. */
    /** Set when the grammar recognizer's text was chosen over the free one; shown once under the next owner bubble. */
    private var pendingOwnerNote: String? = null

    /** Alarm phrase cut in two by a pause («сағат 6-ға» / «будильник қойшы»): the first half waits up to 10 s for the second. */
    private data class AlarmFragment(val text: String, val at: Long)
    private var alarmFragment: AlarmFragment? = null

    /** v16: set when the owner's dictionary rewrote the recognized text (the heard text before the rewrite). */
    private var pendingDictHeard: String? = null

    fun submitVoiceRaw(raw: String, fromWakeWord: Boolean = false) {
        // v18: after a background wake word only a real command gets through; chatter is dropped without a word
        // (no reply, no error, never the online AI). Mic-button presses keep the full behaviour.
        if (fromWakeWord && !isWakeCommand(raw)) { log("voice", "wake_chatter_dropped", "chars=" + raw.length); return }
        val corr = kz.utebayev.offlineassistant.core.voice.AsrPipeline.correctionFor(raw)
        pendingDictHeard = corr?.takeIf { it.dictionary }?.heard?.takeIf { it.isNotBlank() }
        pendingOwnerNote = corr?.takeIf { !it.dictionary }?.freeText?.takeIf { it.isNotBlank() }
        replyLang = voiceLang
        if (VoiceText.isBareName(raw, settings.wakeWords)) { items += ChatItem.Owner(newId(), raw.trim(), true); answerBareName(); return }
        val t = VoiceText.normalize(raw, settings.wakeWords)
        when {
            t.isBlank() -> if (!cloudThinking) info(s(R.string.voice_nothing_heard))
            EchoFilter.isEcho(t, SpeechActivity.recentlySpoken()) -> { info(s(R.string.voice_echo_dropped)); log("voice", "echo_dropped", "chars=" + t.length) }
            else -> submit(t, Origin.OWNER_VOICE)
        }
    }

    fun stopListening() { listenSession++; speech?.stop(); endListening() }

    private fun isWakeCommand(raw: String): Boolean = runCatching {
        val p = IntentParser()
        WakeCommandFilter.isActionable(raw, settings.wakeWords) { t -> p.parse(t) ?: learned.lookup(t) }
    }.getOrDefault(false)

    // ---------------- v18: voice guard ----------------
    var twoWordWake by mutableStateOf(settings.twoWordWakeOnly); private set
    var backgroundExec by mutableStateOf(settings.backgroundExecEnabled); private set
    var wakeMutedUntil by mutableStateOf(settings.wakeMutedUntilMs); private set
    fun refreshWakeMute() { wakeMutedUntil = settings.wakeMutedUntilMs }
    fun wakeMuted(): Boolean = WakeMute.isMuted(wakeMutedUntil, System.currentTimeMillis())
    fun wakePhrasesShown(twoWord: Boolean = twoWordWake): List<String> = WakePhrases.display(assistantName, twoWord)

    /** «1 сағат үнсіз»: the wake word's microphone is off for one hour, then listening resumes by itself. */
    fun muteWake1h() {
        val until = WakeMute.until(System.currentTimeMillis())
        settings.wakeMutedUntilMs = until; wakeMutedUntil = until
        WakeWordService.mute1h(ctx)
        log("voice", "wake_muted_1h", "until=" + WakeMute.clock(until))
    }
    fun unmuteWake() {
        settings.wakeMutedUntilMs = 0L; wakeMutedUntil = 0L
        WakeWordService.unmute(ctx)
        log("voice", "wake_unmuted")
    }

    private val voiceprints = VoiceprintStore(app)
    var ownerVoiceEnrolled by mutableStateOf(runCatching { voiceprints.isEnrolled() }.getOrDefault(false)); private set
    var ownerVoiceOn by mutableStateOf(settings.ownerVoiceEnabled); private set
    var ownerVoiceStrict by mutableStateOf(settings.ownerVoiceStrict); private set
    /** -1 = not enrolling; 0..3 = waiting for phrase N. */
    var enrollStep by mutableStateOf(-1); private set
    var voiceRecording by mutableStateOf(false); private set
    var enrollFeedback by mutableStateOf<String?>(null); private set
    var enrollFeedbackOk by mutableStateOf(true); private set
    var voiceTestText by mutableStateOf<String?>(null); private set
    var voiceTestPassed by mutableStateOf<Boolean?>(null); private set
    private val enrollSamples = ArrayList<DoubleArray>()
    val enrollTotal = 4

    fun enrollPhrases(): List<String> {
        val n = assistantName ?: "Дос"
        return listOf(s(R.string.owner_voice_p1, n), s(R.string.owner_voice_p2, n), s(R.string.owner_voice_p3, n), s(R.string.owner_voice_p4, n))
    }

    private fun qualityText(q: SpeakerVerifier.Quality): String = s(when (q) {
        SpeakerVerifier.Quality.OK -> R.string.owner_voice_q_ok
        SpeakerVerifier.Quality.TOO_SHORT -> R.string.owner_voice_q_short
        SpeakerVerifier.Quality.TOO_QUIET -> R.string.owner_voice_q_quiet
        SpeakerVerifier.Quality.TOO_LOUD -> R.string.owner_voice_q_loud
        SpeakerVerifier.Quality.NOISY -> R.string.owner_voice_q_noisy
    })

    /** Called after the fingerprint check (someone else must not enrol their voice). */
    fun startEnroll() { enrollSamples.clear(); enrollStep = 0; enrollFeedback = null; voiceTestText = null; voiceTestPassed = null; log("voice", "owner_voice_enroll_start") }
    fun cancelEnroll() { enrollSamples.clear(); enrollStep = -1; enrollFeedback = null }

    /** Records one phrase on the phone (never leaves it): wake word paused, TTS stopped, ends after a short silence. */
    private fun recordPhrase(onDone: (ShortArray) -> Unit) {
        if (voiceRecording || listening) return
        SpeechActivity.stopAllSpeech()
        WakeWordService.pause(ctx)
        SpeechActivity.micActive = true
        voiceRecording = true
        viewModelScope.launch(errHandler) {
            kotlinx.coroutines.delay(SpeechActivity.quietWaitMs())
            kz.utebayev.offlineassistant.core.voice.Beep.play()
            kotlinx.coroutines.delay(kz.utebayev.offlineassistant.core.voice.Beep.AFTER_BEEP_MS)
            val pcm = withContext(Dispatchers.IO) { runCatching { PcmRecorder.record() }.getOrNull() }
            voiceRecording = false
            SpeechActivity.micActive = false
            if (pcm == null) { enrollFeedback = s(R.string.voice_error, "mic"); enrollFeedbackOk = false; WakeWordService.resume(ctx); return@launch }
            onDone(pcm)
            WakeWordService.resume(ctx)
        }
    }

    fun recordEnrollStep() {
        if (enrollStep !in 0 until enrollTotal) return
        recordPhrase { pcm ->
            val q = SpeakerVerifier.quality(pcm)
            val e = if (q == SpeakerVerifier.Quality.OK || q == SpeakerVerifier.Quality.NOISY) SpeakerVerifier.embed(pcm) else null
            if (e == null) { enrollFeedback = qualityText(if (q == SpeakerVerifier.Quality.OK) SpeakerVerifier.Quality.TOO_SHORT else q); enrollFeedbackOk = false; return@recordPhrase }
            enrollSamples += e
            enrollFeedback = qualityText(q); enrollFeedbackOk = q == SpeakerVerifier.Quality.OK
            if (enrollSamples.size >= enrollTotal) finishEnroll() else enrollStep = enrollSamples.size
        }
    }

    private fun finishEnroll() {
        val vp = SpeakerVerifier.enrollEmbeddings(enrollSamples.toList())
        enrollStep = -1; enrollSamples.clear()
        if (vp == null) { enrollFeedback = s(R.string.owner_voice_failed); enrollFeedbackOk = false; return }
        runCatching { voiceprints.save(vp) }.onFailure { reportError("voiceprint save", it); enrollFeedback = s(R.string.owner_voice_failed); enrollFeedbackOk = false; return }
        settings.ownerVoiceEnabled = true; ownerVoiceOn = true; ownerVoiceEnrolled = true
        enrollFeedback = s(R.string.owner_voice_done); enrollFeedbackOk = true
        log("voice", "owner_voice_enrolled", "templates=" + vp.templates.size + "; self=" + String.format(java.util.Locale.US, "%.2f", vp.selfScore))
    }

    /** «Дауысты тексеру»: similarity % against the saved voiceprint with the current sensitivity. */
    fun testOwnerVoice() {
        val vp = runCatching { voiceprints.load() }.getOrNull() ?: return
        voiceTestText = null; voiceTestPassed = null
        recordPhrase { pcm ->
            val q = SpeakerVerifier.quality(pcm)
            val r = SpeakerVerifier.verify(pcm, vp, if (ownerVoiceStrict) SpeakerVerifier.Sensitivity.STRICT else SpeakerVerifier.Sensitivity.NORMAL)
            val pct = (r.score.coerceIn(0.0, 1.0) * 100).toInt(); val th = (r.threshold * 100).toInt()
            voiceTestPassed = r.passed
            voiceTestText = when {
                r.reason == "no_speech" -> qualityText(if (q == SpeakerVerifier.Quality.OK) SpeakerVerifier.Quality.TOO_SHORT else q)
                r.passed -> s(R.string.owner_voice_test_ok, pct, th)
                else -> s(R.string.owner_voice_test_fail, pct, th)
            }
            log("voice", "owner_voice_test", "score=" + pct + "; threshold=" + th + "; passed=" + r.passed)
        }
    }

    /** Behind the fingerprint (turning the check off or changing it is a security setting). */
    fun setOwnerVoice(enabled: Boolean, strict: Boolean) {
        val on = enabled && ownerVoiceEnrolled
        settings.ownerVoiceEnabled = on; ownerVoiceOn = on
        settings.ownerVoiceStrict = strict; ownerVoiceStrict = strict
        WakeWordService.pause(ctx); WakeWordService.resume(ctx) // reload the voiceprint / threshold
        log("settings", "owner_voice_changed", "on=" + on + "; strict=" + strict)
    }

    fun deleteVoiceprint() {
        voiceprints.delete()
        settings.ownerVoiceEnabled = false; ownerVoiceOn = false; ownerVoiceEnrolled = false
        voiceTestText = null; voiceTestPassed = null; enrollFeedback = s(R.string.owner_voice_deleted); enrollFeedbackOk = true
        WakeWordService.pause(ctx); WakeWordService.resume(ctx)
        log("settings", "owner_voice_deleted")
    }

    /** "Дос" alone: answer locally and open the mic again (no cloud offer). */
    private fun answerBareName() {
        info(s(R.string.listening_reply))
        log("voice", "bare_name", "")
        val m = currentModel()
        val micOk = androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (m != null && isModelInstalled(m) && micOk) viewModelScope.launch(errHandler) {
            kotlinx.coroutines.delay(150)
            kz.utebayev.offlineassistant.core.voice.Beep.play()
            kotlinx.coroutines.delay(kz.utebayev.offlineassistant.core.voice.Beep.AFTER_BEEP_MS)
            startListening()
        }
    }

    // ---------------- Stage 4: messages ----------------
    var announceEnabled by mutableStateOf(settings.announceEnabled); private set
    var messengerAllowlist by mutableStateOf(settings.messengerAllowlist); private set
    private val grantStore = GrantStore(app)
    private var grants: StandingGrants = runCatching { grantStore.load() }.getOrElse { StandingGrants() }
    var grantsVersion by mutableStateOf(0); private set
    fun activeReplyGrants(): List<StandingGrant> = grants.all.filter { !it.revoked && it.kind == GrantKind.DICTATED_REPLY }

    fun revokeGrant(g: StandingGrant) {
        grants.revoke(g.kind, g.subject); grantStore.save(grants); grantsVersion++
        log("grants", "revoked", g.kind.name + " " + g.subject)
    }

    var announceReadText by mutableStateOf(settings.announceReadText); private set

    /** Voice/typed command: persisted immediately (not a sensitive action), confirmed in the command's language. */
    private fun setAnnounce(on: Boolean) {
        settings.announceEnabled = on; announceEnabled = on
        log("messages", if (on) "announce_on" else "announce_off", "by_command")
        if (on && !MessengerListener.accessGranted(ctx)) { info(s(R.string.announce_on_no_access), true); return }
        info(s(if (on) R.string.announce_on else R.string.announce_off))
        noteSuccess(LocalIntent.SetAnnounce(on))
    }

    fun saveMessaging(announce: Boolean, allow: Set<String>, readText: Boolean = settings.announceReadText) {
        settings.announceReadText = readText; announceReadText = readText
        settings.announceEnabled = announce; announceEnabled = announce
        val clean = allow.filter { !denylist.isDenied(it, null) }.toSet()
        settings.messengerAllowlist = clean; messengerAllowlist = clean
        log("settings", "messaging_changed", "announce=" + announce + "; apps=" + clean.joinToString(","))
    }

    private fun onIncoming(m: IncomingMessage) {
        items += ChatItem.Incoming(newId(), m)
        if (Inbox.isWarning(m)) items += ChatItem.Scam(newId(), m.scam)
    }

    private fun listMessages() {
        val list = Inbox.inbox.recent(System.currentTimeMillis())
        if (list.isEmpty()) {
            info(s(if (MessengerListener.accessGranted(ctx)) R.string.msg_none_wa else R.string.msg_no_access)); return
        }
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
        info(s(R.string.msg_list_title) + "\n" + list.takeLast(10).joinToString("\n") {
            "• " + fmt.format(java.util.Date(it.timeMs)) + " " + it.sender + " (" + it.app + "): " + kz.utebayev.offlineassistant.core.security.ScamAlertFormat.redactSecrets(it.text).take(120)
        })
        log("messages", "listed", "count=" + list.size)
        noteSuccess(LocalIntent.ListMessages)
    }

    private fun prepareReply(i: LocalIntent.ReplyMessage) {
        val now = System.currentTimeMillis()
        val target = if (i.contact == null) Inbox.inbox.last(now) else Inbox.inbox.findBySender(i.contact, now)
        if (target == null) {
            info(if (i.contact == null) s(R.string.msg_reply_nobody) else s(R.string.msg_reply_no_contact, i.contact), true); return
        }
        if (target.reply == null) { info(s(R.string.msg_reply_no_action, target.sender), true); return }
        val money = IntentParser.mentionsMoney(i.text)
        val d = grants.decide(GrantKind.DICTATED_REPLY, target.sender, now, money || SecretGuard.containsSecret(i.text), denylist.isDenied(target.pkg, null))
        if (d is GrantDecision.Refused) { info(s(R.string.msg_reply_refused), true); log("messages", "reply_refused", d.why); return }
        val needsBio = d !is GrantDecision.Allowed || d.needsBiometric
        items += ChatItem.ReplyDraft(newId(), target.id, target.sender, target.app, i.text, needsBio, grantable = !money)
        log("messages", "reply_drafted", "to=" + target.sender + "; chars=" + i.text.length + "; grant=" + !needsBio)
    }

    /** Called only from the reply card: after the fingerprint (or tap, with a standing grant). */
    fun sendReply(item: ChatItem.ReplyDraft, text: String, biometricPassed: Boolean, remember: Boolean) {
        val body = text.trim()
        if (body.isEmpty()) return
        if (SecretGuard.containsSecret(body)) { info(s(R.string.blocked_secret), true); return }
        if (item.needsBiometric && !biometricPassed) return
        val m = Inbox.inbox.byId(item.messageId)
        val h = m?.reply
        if (m == null || h == null) { info(s(R.string.msg_reply_no_action, item.sender), true); return }
        viewModelScope.launch(errHandler) {
            val ok = try { withContext(Dispatchers.IO) { h.send(body) }; true }
            catch (e: ReplyExpired) { m.reply = null; info(s(R.string.msg_reply_no_action, item.sender), true); false }
            catch (e: Exception) { info(s(R.string.msg_reply_failed, e.message ?: e.javaClass.simpleName), true); false }
            log("messages", if (ok) "reply_sent" else "reply_failed", "to=" + item.sender + "; app=" + item.app + "; chars=" + body.length + "; biometric=" + biometricPassed)
            if (ok) {
                replace(item.id) { (it as ChatItem.ReplyDraft).copy(text = body, sent = true) }
                info(s(R.string.msg_reply_sent, kz.utebayev.offlineassistant.core.voice.KkHarmony.dativeArg(replyLang, item.sender)))
                noteSuccess(LocalIntent.ReplyMessage(null, body))
                if (remember && biometricPassed && item.grantable) {
                    grants.grant(GrantKind.DICTATED_REPLY, item.sender, System.currentTimeMillis()); grantStore.save(grants); grantsVersion++
                    log("grants", "granted", "DICTATED_REPLY " + item.sender)
                }
            }
        }
    }

    fun setVoice(lang: String, ttsOn: Boolean, wakeOn: Boolean, twoWord: Boolean = twoWordWake, bgExec: Boolean = backgroundExec) {
        settings.twoWordWakeOnly = twoWord; twoWordWake = twoWord
        settings.backgroundExecEnabled = bgExec; backgroundExec = bgExec
        if (lang != voiceLang) runCatching { VoskModels.release() }
        settings.voiceLang = lang; voiceLang = lang
        settings.ttsEnabled = ttsOn; ttsEnabled = ttsOn
        if (!ttsOn) { tts?.shutdown(); tts = null }
        settings.wakeWordEnabled = wakeOn; wakeEnabled = wakeOn
        WakeWordService.stop(ctx)
        if (wakeOn) {
            val m = currentModel()
            if (m != null && isModelInstalled(m)) WakeWordService.start(ctx) else info(s(R.string.voice_no_model), true)
        }
        log("settings", "voice_changed", "lang=" + lang + "; tts=" + ttsOn + "; wake=" + wakeOn + "; two_word=" + twoWord)
    }

    private fun modelError(e: Throwable): String = when {
        e is GatewayUnavailable -> s(R.string.model_err_gateway_missing)
        e is GatewayError && e.message == "gateway_too_old" -> s(R.string.model_err_gateway_old)
        e is ModelRejected -> s(R.string.model_err_rejected)
        else -> s(R.string.model_err_generic, e.message ?: e.javaClass.simpleName)
    }

    /** Owner tapped "download via gateway": the gateway fetches the pinned URL; core re-checks SHA-256 and unzips. */
    fun downloadModel(m: SpeechModel) {
        if (modelProgress[m.id] != null) return
        modelProgress[m.id] = s(R.string.model_starting)
        log("voice", "model_download_requested", m.id)
        viewModelScope.launch(errHandler) {
            try {
                gateway.downloadModel(m.id) { done, total ->
                    val pct = if (total > 0) (done * 100 / total).toInt() else 0
                    viewModelScope.launch { modelProgress[m.id] = s(R.string.model_downloading, pct) }
                }
                modelProgress[m.id] = s(R.string.model_verifying)
                withContext(Dispatchers.IO) { models.importFromGateway(m) {} }
                log("voice", "model_installed", m.id + " sha256=" + m.sha256)
                info(s(R.string.model_installed, m.dirName))
            } catch (e: Throwable) {
                info(modelError(e), true); log("voice", "model_failed", m.id + ": " + (e.message ?: ""))
            } finally { modelProgress.remove(m.id); modelsVersion++ }
        }
    }

    /** Manual fallback: a file the owner picked; accepted only if its SHA-256 equals a pinned model. */
    fun importModelFile(uri: android.net.Uri) {
        modelProgress["file"] = s(R.string.model_verifying)
        viewModelScope.launch(errHandler) {
            try {
                val m = withContext(Dispatchers.IO) { models.importFromFile(uri) {} }
                log("voice", "model_imported_file", m.id + " sha256=" + m.sha256)
                info(s(R.string.model_installed, m.dirName))
            } catch (e: Throwable) {
                info(modelError(e), true); log("voice", "model_import_failed", e.message ?: "")
            } finally { modelProgress.remove("file"); modelsVersion++ }
        }
    }

    fun deleteModel(m: SpeechModel) {
        runCatching { VoskModels.release(); models.installer.delete(m) }
        log("voice", "model_deleted", m.id); modelsVersion++
    }


    // ---------------- Stage 3: offline LLM for free-form commands (rule miss only) ----------------
    val llmStore = LlmModelStore(app)
    val learned = LearnedPhrases(
        load = { ctx.getSharedPreferences("llm_learned", 0).all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap() },
        save = { m -> ctx.getSharedPreferences("llm_learned", 0).edit().clear().apply { m.forEach { (k, v) -> putString(k, v) } }.apply() },
    )
    var llmThinking by mutableStateOf(false); private set
    var llmProgress by mutableStateOf<String?>(null); private set
    var llmVersion by mutableStateOf(0); private set
    fun llmInstalled(): Boolean = runCatching { llmStore.isInstalled() }.getOrDefault(false)
    fun llmSupported(): Boolean = runCatching { LlmEngine.isSupported(ctx) }.getOrDefault(false)
    fun learnedList(): List<Pair<String, String>> = runCatching { learned.all() }.getOrDefault(emptyList())

    /** Returns true if the local model (or a learned phrase) handled the sentence; false -> the usual online offer. */
    private var llmJob: kotlinx.coroutines.Job? = null
    private var llmTimedOut = false

    /** «Тоқтату» while the model thinks: the owner stops waiting (the native call may finish in the background, its result is dropped). */
    fun cancelLlm() {
        if (!llmThinking) return
        llmJob?.cancel()
        llmThinking = false
        log("llm", "cancelled_by_owner")
        info(s(R.string.llm_cancelled))
    }

    private suspend fun tryLocalModel(text: String, origin: Origin): Boolean {
        val hit = runCatching { learned.lookup(text) }.getOrNull()
        val raw: String
        val src: String
        var ms = 0L
        if (hit != null) { raw = hit; src = "learned" } else {
            if (!llmInstalled()) return false
            if (!llmSupported()) { log("llm", "skipped", "unsupported_cpu"); return false }
            if (LlmEngine.isBusy()) { log("llm", "skipped", "busy"); llmTimedOut = true; return false }
            llmThinking = true
            // The native call cannot be interrupted, so it runs in its own coroutine and we only wait for it (cancellable).
            val work = viewModelScope.async(Dispatchers.Default) {
                try { LlmEngine.load(ctx, llmStore.file); LlmEngine.run(text) } catch (t: Throwable) { log("llm", "error", (t.message ?: t.javaClass.simpleName).take(120)); null }
            }
            val run = try {
                withTimeoutOrNull(20_000L) { work.await() }
            } catch (c: kotlinx.coroutines.CancellationException) {
                llmThinking = false; throw c
            } finally { llmThinking = false }
            if (run == null) { log("llm", "no_result", "timeout_or_error"); llmTimedOut = true; return false }
            raw = run.json; src = "model"; ms = run.ms
        }
        val d = LlmIntentValidator.validate(raw, text)
        val summary = when (d) {
            is LlmDecision.Act -> "act=" + d.option.name
            is LlmDecision.Choose -> "choose=" + d.options.joinToString(",") { it.name }
            is LlmDecision.Fallback -> "fallback=" + d.reason
        }
        // Audit: source, latency and the decision (intent names only; the sentence itself is already in the command log).
        log("llm", "decision", "src=" + src + "; ms=" + ms + "; " + summary)
        when (d) {
            is LlmDecision.Fallback -> return false
            is LlmDecision.Choose -> {
                val usable = d.options.filter { it.intent !is LocalIntent.AskCloud }
                val top = usable.firstOrNull()
                if (top == null) return false
                val rest = usable.drop(1) + LlmOption("ask_online", LocalIntent.AskCloud(text))
                applyLlm(top.intent, text, origin, rest.distinctBy { it.name }, fromLearned = src == "learned")
            }
            is LlmDecision.Act -> applyLlm(d.option.intent, text, origin, d.alternatives, fromLearned = src == "learned")
        }
        return true
    }

    /** Every model reading is shown first: the owner must tap «Иә» (or say «иә»). Only money and online questions skip the card. */
    private fun applyLlm(i: LocalIntent, phrase: String, origin: Origin, alternatives: List<LlmOption>, fromLearned: Boolean) {
        when (i) {
            is LocalIntent.MoneyRequest -> handle(router.interpreted(i, origin))
            is LocalIntent.AskCloud -> viewModelScope.launch(errHandler) { offerCloudFallback(i.prompt) }
            else -> items += ChatItem.LlmConfirm(newId(), i, llmLabel(i), phrase, offerLearn = !fromLearned, alternatives = alternatives, fromLearned = fromLearned)
        }
    }

    /** The action the owner confirmed from an LLM reading; it may be offered for learning only after it succeeds. */
    private var pendingLearn: Pair<String, LocalIntent>? = null

    /** Called where an action really succeeded; offers «жаттап алайын ба?» only for a confirmed model parse of that kind. */
    private fun noteSuccess(done: LocalIntent) {
        val p = pendingLearn ?: return
        if (p.second.javaClass != done.javaClass) return
        pendingLearn = null
        offerLearning(p.first, p.second)
    }

    fun confirmLlm(item: ChatItem.LlmConfirm) {
        val cur = items.firstOrNull { it.id == item.id } as? ChatItem.LlmConfirm ?: return
        if (cur.answered) return
        replace(item.id) { (it as ChatItem.LlmConfirm).copy(answered = true) }
        log("llm", "confirmed_by_owner", item.intent.javaClass.simpleName)
        pendingLearn = if (item.offerLearn) item.phrase to item.intent else null
        handle(router.ownerConfirmed(item.intent))
    }

    fun declineLlm(item: ChatItem.LlmConfirm) {
        val cur = items.firstOrNull { it.id == item.id } as? ChatItem.LlmConfirm ?: return
        if (cur.answered) return
        replace(item.id) { (it as ChatItem.LlmConfirm).copy(answered = true) }
        log("llm", "declined_by_owner", item.intent.javaClass.simpleName)
        info(s(R.string.llm_declined))
    }

    /** «Бұл қате»: reject the parse, forget a wrongly learned phrase, show the other options. */
    fun rejectLlm(item: ChatItem.LlmConfirm) {
        val cur = items.firstOrNull { it.id == item.id } as? ChatItem.LlmConfirm ?: return
        if (cur.answered) return
        replace(item.id) { (it as ChatItem.LlmConfirm).copy(answered = true) }
        pendingLearn = null
        log("llm", "rejected_by_owner", item.intent.javaClass.simpleName + (if (item.fromLearned) "; learned" else ""))
        if (item.fromLearned) LearnedPhrases.key(item.phrase)?.let { forgetLearned(it) }
        val alts = item.alternatives.filter { it.intent.javaClass != item.intent.javaClass }
        if (alts.isEmpty()) { info(s(R.string.llm_wrong_none)); return }
        items += ChatItem.LlmChoices(newId(), alts, alts.map { llmLabel(it.intent) }, item.phrase)
    }

    fun chooseLlm(item: ChatItem.LlmChoices, index: Int) {
        val cur = items.firstOrNull { it.id == item.id } as? ChatItem.LlmChoices ?: return
        if (cur.answered) return
        val opt = cur.options.getOrNull(index) ?: return
        replace(item.id) { (it as ChatItem.LlmChoices).copy(answered = true) }
        log("llm", "choice_by_owner", opt.name)
        // A tap is the owner's own confirmation; the gate and fingerprint cards still apply.
        when (val i = opt.intent) {
            is LocalIntent.AskCloud -> viewModelScope.launch(errHandler) { offerCloudFallback(i.prompt) }
            else -> { pendingLearn = cur.phrase to i; handle(router.ownerConfirmed(i)) }
        }
    }

    private fun offerLearning(phrase: String, i: LocalIntent) {
        val json = LlmIntentValidator.encode(i) ?: return
        if (LearnedPhrases.key(phrase) == null) return
        items += ChatItem.LearnOffer(newId(), phrase, json)
    }

    fun answerLearn(item: ChatItem.LearnOffer, yes: Boolean) {
        val cur = items.firstOrNull { it.id == item.id } as? ChatItem.LearnOffer ?: return
        if (cur.answered) return
        replace(item.id) { (it as ChatItem.LearnOffer).copy(answered = true) }
        if (yes && runCatching { learned.learn(item.phrase, item.json) }.getOrDefault(false)) {
            log("llm", "phrase_learned", item.json.substringAfter("\"intent\":\"").substringBefore('"'))
            info(s(R.string.llm_learned, item.phrase)); llmVersion++
        }
    }

    fun forgetLearned(key: String) { runCatching { learned.forget(key) }; log("llm", "phrase_forgotten"); llmVersion++ }

    private fun llmLabel(i: LocalIntent): String = when (i) {
        LocalIntent.ListMessages -> s(R.string.llm_act_list_messages)
        is LocalIntent.SetAnnounce -> s(if (i.on) R.string.llm_act_announce_on else R.string.llm_act_announce_off)
        LocalIntent.ListCalls -> s(R.string.llm_act_list_calls)
        LocalIntent.CallBack -> s(R.string.llm_act_call_back)
        is LocalIntent.Call -> s(R.string.llm_act_call, mask(i.number))
        is LocalIntent.SetAlarm -> s(R.string.llm_act_alarm, "%02d:%02d".format(i.hour, i.minute))
        is LocalIntent.Reminder -> s(R.string.llm_act_reminder, i.delayMinutes.toInt(), i.text)
        is LocalIntent.DraftSms -> s(R.string.llm_act_sms, mask(i.to))
        is LocalIntent.OpenApp -> s(R.string.llm_act_open, i.query)
        is LocalIntent.ReplyMessage -> s(R.string.llm_act_reply, i.contact ?: "—", i.text)
        is LocalIntent.AskCloud -> s(R.string.llm_act_ask)
        is LocalIntent.CheckScam -> s(R.string.llm_act_scam)
        is LocalIntent.WhatsAppCall -> s(if (i.video) R.string.llm_act_wa_video else R.string.llm_act_wa_call, i.contact)
        LocalIntent.Help -> s(R.string.llm_act_help)
        else -> i.javaClass.simpleName
    }


    // ---------------- WhatsApp call through the contact's WhatsApp data row ----------------
    private fun capabilityText(topic: String): Int = when (topic) {
        "wa_call" -> R.string.cap_wa_call; "messages" -> R.string.cap_messages; "calls" -> R.string.cap_calls
        "call" -> R.string.cap_call; "alarm" -> R.string.cap_alarm; "reminder" -> R.string.cap_reminder
        "sms" -> R.string.cap_sms; "open" -> R.string.cap_open; "screen" -> R.string.cap_screen; "scam" -> R.string.cap_scam
        "money" -> R.string.cap_money; "online" -> R.string.cap_online; else -> R.string.cap_other
    }

    // ---------------- v13 «Сенімді контактілер» (trusted contacts; calls only) ----------------
    private val trustedStore by lazy { kz.utebayev.offlineassistant.core.contacts.TrustedStore(ctx) }
    var trustedVersion by mutableStateOf(0); private set
    fun trustedContacts(): List<kz.utebayev.offlineassistant.core.contacts.TrustedContact> = trustedStore.all()

    private fun isTrustedId(id: Long): Boolean {
        val list = trustedStore.all()
        if (list.isEmpty()) return false
        return kz.utebayev.offlineassistant.core.contacts.TrustedRules.isTrusted(list, id, kz.utebayev.offlineassistant.core.contacts.TrustedStore.lookupKeyOf(ctx, id))
    }

    private fun unlocked() = !kz.utebayev.offlineassistant.core.contacts.TrustedStore.isKeyguardLocked(ctx)

    /** WhatsApp: exact trusted contact + unlocked phone → no card, no biometric; the a11y token is armed as after a biometric. */
    private fun trustedAutoWa(card: ChatItem.WaCall, event: String = "trusted_skip_confirm") {
        viewModelScope.launch(errHandler) {
            val trusted = withContext(Dispatchers.IO) { runCatching { isTrustedId(card.contactId) }.getOrDefault(false) }
            val locked = !unlocked()
            if (!trusted) return@launch
            if (!kz.utebayev.offlineassistant.core.contacts.TrustedRules.skipConfirm(true, locked)) {
                log("call", "trusted_needs_biometric", "whatsapp; keyguard_locked"); return@launch
            }
            log("call", event, "whatsapp" + (if (card.video) "; video" else "; voice"))
            info(s(R.string.trusted_calling))
            waCallAfterBiometric(card)
        }
    }

    /** Normal dialer call: the number must belong to exactly one contact, and that contact must be trusted. */
    private fun trustedAutoDial(card: ChatItem.PendingCall) {
        if (trustedStore.all().isEmpty() || !hasPerm(android.Manifest.permission.READ_CONTACTS)) return
        viewModelScope.launch(errHandler) {
            val trusted = withContext(Dispatchers.IO) {
                runCatching {
                    val owner = kz.utebayev.offlineassistant.core.contacts.TrustedRules.numberOwner(card.call.number, kz.utebayev.offlineassistant.core.contacts.TrustedStore.phoneOwners(ctx))
                    owner != null && isTrustedId(owner)
                }.getOrDefault(false)
            }
            if (!trusted) return@launch
            if (!kz.utebayev.offlineassistant.core.contacts.TrustedRules.skipConfirm(true, !unlocked())) { log("call", "trusted_needs_biometric", "dialer; keyguard_locked"); return@launch }
            val cur = items.firstOrNull { it.id == card.id } as? ChatItem.PendingCall ?: return@launch
            if (cur.done) return@launch
            log("call", "trusted_skip_confirm", "dialer")
            info(s(R.string.trusted_calling))
            dialAfterBiometric(cur)
        }
    }

    private fun listTrusted() {
        val list = trustedStore.all()
        if (list.isEmpty()) info(s(R.string.trusted_none)) else info(s(R.string.trusted_list_title) + "\n" + list.joinToString("\n") { "• " + it.name })
        log("trusted", "listed", "count=" + list.size)
    }

    private fun prepareTrusted(name: String, add: Boolean) {
        if (!hasPerm(android.Manifest.permission.READ_CONTACTS)) { info(s(R.string.wa_need_contacts), true); return }
        viewModelScope.launch(errHandler) {
            val found = withContext(Dispatchers.IO) { runCatching { ContactMatcher.search(name, WhatsAppCaller.allNames(ctx)).confident }.getOrDefault(emptyList()) }
            when {
                found.size == 1 -> trustedResolved(found[0].id, found[0].name, add)
                found.size > 1 -> items += ChatItem.TrustedChoices(newId(), found.map { it.id to it.name }.distinctBy { it.first }, add)
                else -> info(s(R.string.wa_not_found, name), true)
            }
        }
    }

    private fun trustedResolved(id: Long, name: String, add: Boolean) {
        viewModelScope.launch(errHandler) {
            val c = withContext(Dispatchers.IO) { kz.utebayev.offlineassistant.core.contacts.TrustedStore.readContact(ctx, id, name) }
            if (c == null) { info(s(R.string.wa_not_found, name), true); return@launch }
            if (add) {
                if (trustedStore.contains(c)) { info(s(R.string.trusted_already, c.name)); return@launch }
                items += ChatItem.TrustedAddCard(newId(), c)
            } else removeTrusted(c)
        }
    }

    fun chooseTrusted(item: ChatItem.TrustedChoices, index: Int) {
        val cur = items.firstOrNull { it.id == item.id } as? ChatItem.TrustedChoices ?: return
        if (cur.answered) return
        val c = cur.candidates.getOrNull(index) ?: return
        replace(item.id) { (it as ChatItem.TrustedChoices).copy(answered = true) }
        trustedResolved(c.first, c.second, cur.add)
    }

    /** Called after the fingerprint on the card (or after biometric in Settings). */
    fun trustedAddAfterBiometric(item: ChatItem.TrustedAddCard) {
        val added = trustedStore.add(item.contact)
        replace(item.id) { (it as ChatItem.TrustedAddCard).copy(done = true) }
        trustedVersion++
        log("trusted", if (added) "added" else "already", "id=" + item.contact.contactId)
        info(s(if (added) R.string.trusted_added else R.string.trusted_already, item.contact.name))
    }

    /** Settings picker result: the UI asks for the fingerprint first, then calls this. */
    fun trustedAddPicked(uri: android.net.Uri) {
        viewModelScope.launch(errHandler) {
            val id = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.query(uri, arrayOf(android.provider.ContactsContract.Contacts._ID), null, null, null)?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
                }.getOrNull()
            }
            if (id == null) { info(s(R.string.trusted_pick_failed), true); return@launch }
            val c = withContext(Dispatchers.IO) { kz.utebayev.offlineassistant.core.contacts.TrustedStore.readContact(ctx, id) } ?: run { info(s(R.string.trusted_pick_failed), true); return@launch }
            val added = trustedStore.add(c)
            trustedVersion++
            log("trusted", if (added) "added" else "already", "id=" + c.contactId + "; via=settings")
            info(s(if (added) R.string.trusted_added else R.string.trusted_already, c.name))
        }
    }

    fun removeTrusted(c: kz.utebayev.offlineassistant.core.contacts.TrustedContact) {
        val removed = trustedStore.remove(c)
        trustedVersion++
        log("trusted", if (removed) "removed" else "not_in_list", "id=" + c.contactId)
        info(s(if (removed) R.string.trusted_removed else R.string.trusted_not_in_list, c.name))
    }


    // ---------------- v23: WhatsApp message to a contact ----------------
    private class PendingWaMsg(val contactId: Long, val name: String, val phone: String)
    private var pendingWaMsg: PendingWaMsg? = null
    private var waMsgDictation: kz.utebayev.offlineassistant.core.voice.OfflineSpeechInput? = null
    /** Card id the UI should confirm with BiometricPrompt right away (consumed by the UI). */
    var waMsgAutoConfirm by mutableStateOf<String?>(null); private set
    /** UI should ask for READ_CONTACTS, then call retryWaMessageAfterPermission(). */
    var waMsgNeedsContacts by mutableStateOf(false); private set
    private var waMsgAfterPerm: LocalIntent.WhatsAppMessage? = null

    fun consumeWaMsgAutoConfirm(): String? { val v = waMsgAutoConfirm; waMsgAutoConfirm = null; return v }
    fun contactsPermissionRequested() { waMsgNeedsContacts = false }
    fun retryWaMessageAfterPermission() {
        val i = waMsgAfterPerm ?: return
        waMsgAfterPerm = null
        if (hasPerm(android.Manifest.permission.READ_CONTACTS)) prepareWaMessage(i) else info(s(R.string.wa_need_contacts), true)
    }

    /** Speaks [text] with Dos's own voice and runs [then] after the speech ends (or soon if TTS is off). */
    private fun speakThen(text: String, then: () -> Unit) {
        info(text)
        val sp = ensureTts()
        if (sp == null || !sp.isAvailable) { viewModelScope.launch(errHandler) { kotlinx.coroutines.delay(300); then() }; return }
        sp.setLocale(when (replyLang) { "ru" -> VoiceLanguage.RUSSIAN; "en" -> VoiceLanguage.ENGLISH; else -> VoiceLanguage.KAZAKH })
        sp.speak(text)
        viewModelScope.launch(errHandler) {
            kotlinx.coroutines.delay(400)
            var waited = 0L
            while (SpeechActivity.isSpeaking && waited < 20_000) { kotlinx.coroutines.delay(150); waited += 150 }
            then()
        }
    }

    private fun prepareWaMessage(i: LocalIntent.WhatsAppMessage) {
        cancelWaMsgFollowUp()
        if (i.contact.isBlank()) { info(s(R.string.wa_who), true); return }
        if (!hasPerm(android.Manifest.permission.READ_CONTACTS)) {
            waMsgAfterPerm = i; waMsgNeedsContacts = true
            info(s(R.string.wa_need_contacts), true); return
        }
        if (i.text != null && kz.utebayev.offlineassistant.core.security.SecretGuard.containsSecret(i.text)) { info(s(R.string.blocked_secret), true); return }
        viewModelScope.launch(errHandler) {
            val clean = kz.utebayev.offlineassistant.core.contacts.NameWords.cleanName(i.contact)
            val res = try {
                withContext(Dispatchers.IO) { ContactMatcher.search(clean, WhatsAppCaller.allNames(ctx)) }
            } catch (e: Exception) { info(s(R.string.calls_error, e.message ?: e.javaClass.simpleName), true); return@launch }
            var pick: Pair<Long, String>? = null
            val knownIds = withContext(Dispatchers.IO) { runCatching { WhatsAppCaller.allNames(ctx).map { it.first }.toSet() }.getOrDefault(emptySet()) }
            val stem = kz.utebayev.offlineassistant.core.contacts.TrustedRules.stemMatch(clean, trustedStore.all()).filter { it.contactId in knownIds }
            val found = res.confident
            when {
                stem.size == 1 -> pick = stem[0].contactId to stem[0].name
                found.size == 1 -> pick = found[0].id to found[0].name
                stem.size > 1 || found.size > 1 -> {
                    val c = (if (stem.size > 1) stem.map { it.name } else found.map { it.name }).distinct()
                    info(s(R.string.wa_msg_several, i.contact, c.joinToString(", ")), true); return@launch
                }
                else -> { info(s(R.string.wa_not_found, i.contact), true); return@launch }
            }
            val p = pick!!
            val phone = withContext(Dispatchers.IO) { runCatching { WhatsAppCaller.phone(ctx, p.first) }.getOrNull() }
            if (phone == null || WhatsAppCaller.e164Digits(phone) == null) { info(s(R.string.wa_msg_no_phone, p.second), true); return@launch }
            log("whatsapp", "message_contact_resolved", "contact_id=" + p.first)
            val pending = PendingWaMsg(p.first, p.second, phone)
            if (i.text != null) showWaMsgDraft(pending, i.text)
            else {
                pendingWaMsg = pending
                speakThen(s(R.string.wa_msg_what, p.second)) { if (pendingWaMsg === pending) startWaMsgDictation() }
            }
        }
    }

    private fun startWaMsgDictation() {
        val pending = pendingWaMsg ?: return
        val m = currentModel()
        if (m == null || !isModelInstalled(m)) { pendingWaMsg = null; info(s(R.string.voice_no_model), true); return }
        if (checkSelfMicMissing()) { pendingWaMsg = null; return }
        SpeechActivity.stopAllSpeech()
        WakeWordService.pause(ctx)
        SpeechActivity.micActive = true
        listening = true; partial = ""
        val session = ++listenSession
        val input = kz.utebayev.offlineassistant.core.voice.SpeechEngines.create(ctx, models.path(m)).also { speech = it; waMsgDictation = it }
        var heardSomething = false
        viewModelScope.launch(errHandler) {
            kotlinx.coroutines.delay(SpeechActivity.quietWaitMs())
            if (session != listenSession || speech !== input) return@launch
            Beep.play()
            kotlinx.coroutines.delay(Beep.AFTER_BEEP_MS)
            if (session != listenSession || speech !== input) return@launch
            input.listenOnce(
                onPartial = { if (session == listenSession) { partial = it; if (it.isNotBlank()) heardSomething = true } },
                onFinal = { raw -> if (session == listenSession) { endListening(); waMsgDictation = null; onWaMsgDictated(raw) } },
                onError = { e -> if (session == listenSession) { endListening(); waMsgDictation = null; pendingWaMsg = null; info(s(R.string.voice_error, e), true) } },
            )
            // 7-second window: if nothing was heard, stop the mic so background chatter is never captured.
            kotlinx.coroutines.delay(7000)
            if (session == listenSession && speech === input && !heardSomething) {
                listenSession++
                runCatching { input.stop() }
                endListening(); waMsgDictation = null; pendingWaMsg = null
                info(s(R.string.wa_msg_nothing), true)
                log("whatsapp", "message_followup_timeout")
            }
        }
    }

    private fun checkSelfMicMissing(): Boolean {
        if (hasPerm(android.Manifest.permission.RECORD_AUDIO)) return false
        info(s(R.string.mic_denied), true); return true
    }

    private fun onWaMsgDictated(raw: String) {
        val pending = pendingWaMsg ?: return
        pendingWaMsg = null
        val t = raw.trim()
        if (t.isEmpty()) { info(s(R.string.wa_msg_nothing), true); return }
        if (kz.utebayev.offlineassistant.core.voice.FollowUpCancel.isCancel(t)) {
            info(s(R.string.wa_msg_cancelled)); log("whatsapp", "message_followup_cancelled"); return
        }
        if (kz.utebayev.offlineassistant.core.security.SecretGuard.containsSecret(t)) { info(s(R.string.blocked_secret), true); return }
        showWaMsgDraft(pending, t)
    }

    private fun cancelWaMsgFollowUp() {
        if (waMsgDictation != null) { listenSession++; runCatching { waMsgDictation?.stop() }; waMsgDictation = null; endListening() }
        pendingWaMsg = null
    }

    private fun showWaMsgDraft(p: PendingWaMsg, text: String) {
        val card = ChatItem.WaMsgDraft(newId(), p.contactId, p.name, p.phone, text.trim())
        items += card
        speakThen(s(R.string.wa_msg_confirm, p.name, text.trim())) { waMsgAutoConfirm = card.id }
        log("whatsapp", "message_drafted", "chars=" + text.trim().length)
    }

    fun cancelWaMsg(item: ChatItem.WaMsgDraft) {
        val cur = items.firstOrNull { it.id == item.id } as? ChatItem.WaMsgDraft ?: return
        if (cur.done || cur.cancelled) return
        if (waMsgAutoConfirm == cur.id) waMsgAutoConfirm = null
        replace(cur.id) { (it as ChatItem.WaMsgDraft).copy(cancelled = true) }
        info(s(R.string.wa_msg_cancelled))
    }

    /** Called by the UI only after BiometricPrompt succeeded. Opens the WhatsApp chat with the text filled in. */
    fun sendWaMsgAfterBiometric(item: ChatItem.WaMsgDraft, biometricPassed: Boolean) {
        val cur = items.firstOrNull { it.id == item.id } as? ChatItem.WaMsgDraft ?: return
        if (cur.done || cur.cancelled || !biometricPassed) return
        val digits = WhatsAppCaller.e164Digits(cur.phone)
        if (digits == null) { info(s(R.string.wa_msg_no_phone, cur.name), true); return }
        val url = "https://wa.me/" + digits + "?text=" + android.net.Uri.encode(cur.text)
        var ok = false
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b", null)) {
            val it = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (pkg != null) it.setPackage(pkg)
            if (runCatching { ctx.startActivity(it) }.isSuccess) { ok = true; break }
        }
        log("whatsapp", if (ok) "message_chat_opened" else "message_open_failed", "biometric=true; chars=" + cur.text.length)
        if (ok) { replace(cur.id) { (it as ChatItem.WaMsgDraft).copy(done = true) }; info(s(R.string.wa_msg_opened, cur.name)) }
        else info(s(R.string.wa_msg_failed), true)
    }

    private fun prepareWaCall(i: LocalIntent.WhatsAppCall) {
        if (i.contact.isBlank()) { info(s(R.string.wa_who), true); return }
        if (!hasPerm(android.Manifest.permission.READ_CONTACTS)) { info(s(R.string.wa_need_contacts), true); return }
        viewModelScope.launch(errHandler) {
            val res = try {
                withContext(Dispatchers.IO) { ContactMatcher.search(kz.utebayev.offlineassistant.core.contacts.NameWords.cleanName(i.contact), WhatsAppCaller.allNames(ctx)) }
            } catch (e: Exception) { info(s(R.string.calls_error, e.message ?: e.javaClass.simpleName), true); return@launch }
            log("whatsapp", "contact_resolved", "matches=" + res.confident.size + "; closest=" + res.closest.size + "; video=" + i.video)
            val found = res.confident
            // v15 trusted priority: case endings are stripped deterministically and matched on WHOLE name tokens of TRUSTED contacts only.
            val knownIds = withContext(Dispatchers.IO) { runCatching { WhatsAppCaller.allNames(ctx).map { it.first }.toSet() }.getOrDefault(emptySet()) }
            val stem = kz.utebayev.offlineassistant.core.contacts.TrustedRules.stemMatch(kz.utebayev.offlineassistant.core.contacts.NameWords.cleanName(i.contact), trustedStore.all())
                .filter { it.contactId in knownIds }
            if (stem.size == 1) {
                log("call", "trusted_stem_match", "whatsapp" + (if (i.video) "; video" else "; voice"))
                startWaCard(stem[0].contactId, stem[0].name, i.video, "trusted_skip_confirm")
                lastFailedWa = null
                return@launch
            }
            if (stem.size > 1) {
                log("call", "trusted_stem_several", "count=" + stem.size)
                showWaChoices(stem.map { it.contactId to it.name }, i.video, false)
                return@launch
            }
            val exact = kz.utebayev.offlineassistant.core.contacts.TrustedRules.waExact(kz.utebayev.offlineassistant.core.contacts.NameWords.cleanName(i.contact), found)
            when {
                found.size == 1 -> {
                    val card = ChatItem.WaCall(newId(), found[0].id, found[0].name, i.video)
                    items += card
                    if (exact != null) trustedAutoWa(card)
                }
                found.size > 1 -> showWaChoices(found.map { it.id to it.name }, i.video, false)
                else -> {
                    // Never just "not found": offer the closest contacts (or say there are none) and remember the lookup for follow-ups.
                    info(s(R.string.wa_not_found, i.contact), true)
                    if (res.closest.isNotEmpty()) showWaChoices(res.closest.map { it.id to it.name }, i.video, true)
                    lastFailedWa = LastWaLookup(i.contact, i.video, res.closest.map { it.id to it.name })
                }
            }
            if (found.isNotEmpty()) lastFailedWa = null
        }
    }

    private data class LastWaLookup(val query: String, val video: Boolean, val closest: List<Pair<Long, String>>)
    private var lastFailedWa: LastWaLookup? = null

    private fun showWaChoices(c: List<Pair<Long, String>>, video: Boolean, guess: Boolean) {
        // One card per lookup: close any earlier unanswered choice card.
        for (k in items.indices) { val o = items[k]; if (o is ChatItem.WaChoices && !o.answered) items[k] = o.copy(answered = true) }
        items += ChatItem.WaChoices(newId(), c.distinctBy { it.first }, video, guess = guess)
    }

    /** «ешқайсысы емес»: the owner says none of the offered contacts is right. */
    fun noneOfWa(item: ChatItem.WaChoices) {
        val cur = items.firstOrNull { it.id == item.id } as? ChatItem.WaChoices ?: return
        if (cur.answered) return
        replace(item.id) { (it as ChatItem.WaChoices).copy(answered = true) }
        info(s(R.string.wa_none_hint))
        log("whatsapp", "none_of_these")
    }

    fun chooseWa(item: ChatItem.WaChoices, index: Int) {
        val cur = items.firstOrNull { it.id == item.id } as? ChatItem.WaChoices ?: return
        if (cur.answered) return
        val c = cur.candidates.getOrNull(index) ?: return
        replace(item.id) { (it as ChatItem.WaChoices).copy(answered = true) }
        // The owner tapped one exact contact (by id). If it is trusted and the phone is unlocked the call starts at once.
        startWaCard(c.first, c.second, cur.video, "trusted_pick_skip_confirm")
    }

    private fun startWaCard(contactId: Long, name: String, video: Boolean, event: String) {
        val card = ChatItem.WaCall(newId(), contactId, name, video)
        items += card
        trustedAutoWa(card, event)
    }

    /** «Береке жаса» + a contact that exists: ask instead of guessing. */
    private fun prepareCallHint(i: LocalIntent.CallHint) {
        val text = lastOwnerText; val origin = lastOrigin
        if (!hasPerm(android.Manifest.permission.READ_CONTACTS)) { understandingFallback(text, origin); return }
        viewModelScope.launch(errHandler) {
            val names = withContext(Dispatchers.IO) { runCatching { WhatsAppCaller.allNames(ctx) }.getOrDefault(emptyList()) }
            val clean = kz.utebayev.offlineassistant.core.contacts.NameWords.cleanName(i.contact)
            val stem = kz.utebayev.offlineassistant.core.contacts.TrustedRules.stemMatch(clean, trustedStore.all()).filter { t -> names.any { it.first == t.contactId } }
            val conf = ContactMatcher.search(clean, names).confident
            val pick: Pair<Long, String>? = when {
                stem.size == 1 -> stem[0].contactId to stem[0].name
                conf.size == 1 -> conf[0].id to conf[0].name
                else -> null
            }
            log("call", "hint_card", "matches=" + conf.size + "; trusted_stem=" + stem.size)
            when {
                pick != null -> items += ChatItem.CallHintCard(newId(), pick.first, pick.second)
                conf.size > 1 -> showWaChoices(conf.map { it.id to it.name }, false, false)
                else -> understandingFallback(text, origin)
            }
        }
    }

    fun answerCallHint(item: ChatItem.CallHintCard, mode: String) {
        val cur = items.firstOrNull { it.id == item.id } as? ChatItem.CallHintCard ?: return
        if (cur.answered) return
        replace(item.id) { (it as ChatItem.CallHintCard).copy(answered = true) }
        log("call", "hint_answer", mode)
        if (mode == "wa") startWaCard(item.contactId, item.name, false, "trusted_pick_skip_confirm")
        else if (mode == "video") startWaCard(item.contactId, item.name, true, "trusted_pick_skip_confirm")
    }

    private var lastFailedWaCall: ChatItem.WaCall? = null
    /** Set once WhatsApp refused a call-row launch with a permission denial; later calls skip those rows. */
    private var callRowsDenied = false

    /** Called only from the WhatsApp card after the fingerprint (same rule as a normal call). */
    fun waCallAfterBiometric(item: ChatItem.WaCall) {
        waArmAllowed = true
        // Launch only after the biometric prompt has fully closed: on the main thread, ~450 ms later, from the visible Activity.
        val fg = kz.utebayev.offlineassistant.core.android.Foreground
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            val a = fg.lastActivity()
            log("whatsapp", "launch_context", (if (a == null) "none(app_context)" else if (a.hasWindowFocus()) "activity(focused)" else "activity(no_focus)") +
                "; resumed=" + (fg.activity() != null) + "; " + (a?.javaClass?.simpleName ?: "-"))
            fg.watch(3000)
            viewModelScope.launch(errHandler) { try { runWaCall(item) } finally { waArmAllowed = false } }
        }, 450)
    }

    /** Settings debug button «WhatsApp-ты тексеру»: plain launcher intent for WhatsApp, from the Activity. */
    fun debugOpenWhatsApp() {
        val fg = kz.utebayev.offlineassistant.core.android.Foreground
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            val a = fg.lastActivity()
            val li = ctx.packageManager.getLaunchIntentForPackage("com.whatsapp")
            if (li == null) { log("whatsapp", "debug_launch", "no launch intent (not installed or not visible)"); info(s(R.string.wa_debug_missing), true); return@post }
            fg.watch(3000)
            try {
                if (a != null) a.startActivity(li) else ctx.startActivity(li.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                log("whatsapp", "debug_launch", "ok; context=" + (if (a != null) "activity" else "app"))
            } catch (e: Exception) {
                log("whatsapp", "debug_launch", "fail " + e.javaClass.simpleName + ": " + (e.message ?: "").take(120))
            }
        }
    }

    private val bounce = kz.utebayev.offlineassistant.core.contacts.BounceTracker()
    private class WaSession(val item: ChatItem.WaCall, val steps: List<kz.utebayev.offlineassistant.core.contacts.WaPlan.Step>,
        val videoOf: Map<String, Boolean>, val attempts: ArrayList<WhatsAppCaller.Attempt>, var index: Int, var retries: Int, val rawPhone: String?,
        /** v12: this session came from a biometric-confirmed card, so the auto-press token may be armed. */
        val mayArm: Boolean = false) {
        /** 0 = no auto-press, 1 = armed and waiting for the click, 2 = clicked. */
        var assist = 0
        var armedAt = 0L
    }
    /** True only while a call started from the fingerprint-confirmed card is being launched; retries and follow-ups never arm. */
    @Volatile private var waArmAllowed = false
    private var waSession: WaSession? = null
    private var waWatching: kz.utebayev.offlineassistant.core.contacts.WaPlan.Step? = null
    private val waHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val waPrefs get() = ctx.getSharedPreferences("wa_state", 0)

    private fun waFlushLog(sess: WaSession) {
        val records = sess.attempts.map { it.step + "=" + (if (it.ok) "ok" else "fail") + "(" + it.detail + ")" }
        val lines = kz.utebayev.offlineassistant.core.contacts.WaPlan.journalLines(records)
        lines.forEachIndexed { n, line -> log("whatsapp", "attempts", (n + 1).toString() + "/" + lines.size + " " + line) }
        sess.attempts.clear()
    }

    /** Fallback chain: call rows, phone-number links (api.whatsapp.com, whatsapp://), then the contacts chat row; normal call offer at the end. */
    private suspend fun runWaCall(item: ChatItem.WaCall) {
        waSession = null; waWatching = null
        if (!callRowsDenied) callRowsDenied = waPrefs.getBoolean("call_rows_denied", false)
        val mimes = withContext(Dispatchers.IO) { runCatching { WhatsAppCaller.mimes(ctx, item.contactId) }.getOrDefault(emptyList()) }
        log("whatsapp", "rows", "mimes=" + mimes.joinToString(",") + "; foreground=" + (kz.utebayev.offlineassistant.core.android.Foreground.activity() != null))
        val nums = withContext(Dispatchers.IO) { runCatching { WhatsAppCaller.numbers(ctx, item.contactId) }.getOrDefault(emptyList()) }
        val digits = kz.utebayev.offlineassistant.core.contacts.WaPlan.chooseNumber(nums)
        val rawPhone = nums.firstOrNull()?.first
        val plan = withContext(Dispatchers.IO) { WhatsAppCaller.plan(ctx, item.contactId, item.video, digits, callRowsDenied) }
        val sess = WaSession(item, plan.steps, plan.videoOf, ArrayList(plan.notes), 0, 0, rawPhone, waArmAllowed)
        waSession = sess
        waNext(sess)
    }

    /** Tries steps from the current index until one launches; then watches 2.5 s for Dos coming back (bounce). */
    private fun waNext(sess: WaSession) {
        val host: android.content.Context = kz.utebayev.offlineassistant.core.android.Foreground.lastActivity() ?: ctx
        while (sess.index < sess.steps.size) {
            val st = sess.steps[sess.index++]
            val (ok, cls) = WhatsAppCaller.launchStep(host, st, sess.videoOf, sess.attempts)
            if (!ok) {
                if (st.kind == kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.CALL_ROW && cls == "SecurityException" && !callRowsDenied) {
                    callRowsDenied = true; waPrefs.edit().putBoolean("call_rows_denied", true).apply()
                    // skip the remaining call-row variants
                    while (sess.index < sess.steps.size && sess.steps[sess.index].kind == kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.CALL_ROW) sess.index++
                }
                continue
            }
            waWatching = st
            if (sess.mayArm && st.kind != kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.CALL_ROW) waArm(sess)
            bounce.launched(android.os.SystemClock.elapsedRealtime())
            kz.utebayev.offlineassistant.core.android.Foreground.watch(3000)
            waHandler.postDelayed({ if (waSession === sess && waWatching === st) waSettled(sess, st) }, 2600)
            return
        }
        waFinishNone(sess)
    }

    private fun waSettled(sess: WaSession, st: kz.utebayev.offlineassistant.core.contacts.WaPlan.Step) {
        waWatching = null
        waFlushLog(sess)
        log("whatsapp", "outcome", kz.utebayev.offlineassistant.core.contacts.WaPlan.outcome(st).name + " via " + st.label)
        waSuccess(sess, st)
    }

    private fun waSuccess(sess: WaSession, st: kz.utebayev.offlineassistant.core.contacts.WaPlan.Step) {
        waSession = null
        replace(sess.item.id) { (it as ChatItem.WaCall).copy(done = true) }
        lastFailedWaCall = null
        if (st.kind == kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.CALL_ROW) noteSuccess(LocalIntent.WhatsAppCall(sess.item.name, sess.item.video))
        else if (sess.assist == 1) { /* the auto-press result (click or timeout) will be announced */ }
        else if (sess.assist == 2) { /* already announced by the click callback */ }
        else {
            info(s(R.string.wa_chat_opened, sess.item.name))
            val n = waPrefs.getInt("a11y_hint_count", 0)
            if (!kz.utebayev.offlineassistant.core.android.DosCallAssistService.isEnabled(ctx) && n < 3) {
                waPrefs.edit().putInt("a11y_hint_count", n + 1).apply()
                info(s(R.string.wa_a11y_hint))
            }
        }
    }

    /** Arms the one-shot token (service enabled only) right after the biometric-confirmed launch of a WhatsApp chat. */
    private fun waArm(sess: WaSession) {
        if (!kz.utebayev.offlineassistant.core.android.DosCallAssistService.isEnabled(ctx)) return
        val now = android.os.SystemClock.elapsedRealtime()
        val digits = sess.rawPhone?.filter { it.isDigit() }
        kz.utebayev.offlineassistant.core.contacts.CallAssist.token.arm(sess.item.name, digits, sess.item.video, now)
        if (sess.assist == 0) log("a11y", "armed", if (sess.item.video) "video" else "voice")
        sess.assist = 1; sess.armedAt = now; assistSession = sess
        waHandler.postDelayed({
            if (sess.assist == 1 && sess.armedAt == now) {
                sess.assist = 0
                kz.utebayev.offlineassistant.core.contacts.CallAssist.token.disarm()
                log("a11y", "timeout", "")
                info(s(R.string.wa_a11y_timeout, kz.utebayev.offlineassistant.core.voice.KkHarmony.dativeArg(replyLang, sess.item.name)), true)
            }
        }, 8500)
    }

    private fun waDisarm(sess: WaSession) {
        if (sess.assist == 1) { sess.assist = 0; kz.utebayev.offlineassistant.core.contacts.CallAssist.token.disarm() }
    }

    /** Called by DosCallAssistService (any thread) after it pressed the call button. */
    private fun waAssistClicked() {
        waHandler.post {
            val sess = assistSession ?: return@post
            if (sess.assist != 1) return@post
            sess.assist = 2
            info(s(R.string.wa_a11y_calling, sess.item.name))
        }
    }
    private var assistSession: WaSession? = null

    private fun waFinishNone(sess: WaSession) {
        waDisarm(sess)
        waSession = null; waWatching = null
        waFlushLog(sess)
        log("whatsapp", "outcome", "NONE")
        replace(sess.item.id) { (it as ChatItem.WaCall).copy(done = true) }
        lastFailedWaCall = sess.item.copy(done = false)
        info(s(R.string.wa_all_failed, sess.item.name), true)
        sess.rawPhone?.let { items += ChatItem.PendingCall(newId(), LocalIntent.Call(it.filter { c -> c.isDigit() || c == '+' }), display = sess.item.name) }
    }

    private fun waAllBounced(sess: WaSession) {
        waDisarm(sess)
        waSession = null; waWatching = null
        waFlushLog(sess)
        log("whatsapp", "outcome", "BOUNCED_ALL")
        replace(sess.item.id) { (it as ChatItem.WaCall).copy(done = true) }
        lastFailedWaCall = sess.item.copy(done = false)
        info(s(R.string.wa_bounced_all), true)
        sess.rawPhone?.let { items += ChatItem.PendingCall(newId(), LocalIntent.Call(it.filter { c -> c.isDigit() || c == '+' }), display = sess.item.name) }
    }

    /** Lifecycle hook from Foreground: detect Dos coming back soon after a launch. */
    private fun onLifecycle(ev: String, detail: String) {
        log("lifecycle", ev, detail)
        val sess = waSession ?: return
        val st = waWatching ?: return
        if (!detail.startsWith("MainActivity")) return
        if (ev == "onPause") { bounce.paused(); return }
        if (ev != "onResume") return
        when (bounce.resumed(android.os.SystemClock.elapsedRealtime())) {
            kz.utebayev.offlineassistant.core.contacts.BounceTracker.Verdict.RETRY -> {
                log("whatsapp", "bounced", st.label + "; retry " + bounce.retries + "/3")
                waWatching = null
                sess.retries++
                waHandler.postDelayed({ if (waSession === sess) waNext(sess) }, 300)
            }
            kz.utebayev.offlineassistant.core.contacts.BounceTracker.Verdict.GIVE_UP -> {
                log("whatsapp", "bounced", st.label + "; no retries left")
                waAllBounced(sess)
            }
            kz.utebayev.offlineassistant.core.contacts.BounceTracker.Verdict.STUCK -> { waWatching = null; waFlushLog(sess); log("whatsapp", "outcome", kz.utebayev.offlineassistant.core.contacts.WaPlan.outcome(st).name + " via " + st.label); waSuccess(sess, st) }
            null -> {}
        }
    }

    fun debugOpenWhatsAppChat(number: String) {
        val digits = kz.utebayev.offlineassistant.core.contacts.WaPlan.e164(number)
        if (digits == null) { info(s(R.string.wa_debug_bad_number), true); return }
        val fg = kz.utebayev.offlineassistant.core.android.Foreground
        waHandler.post {
            val a = fg.lastActivity()
            val i = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://api.whatsapp.com/send?phone=" + digits)).setPackage("com.whatsapp")
            fg.watch(3000)
            try {
                if (a != null) a.startActivity(i) else ctx.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                log("whatsapp", "debug_chat", "ok; context=" + (if (a != null) "activity" else "app"))
            } catch (e: Exception) {
                log("whatsapp", "debug_chat", "fail " + e.javaClass.simpleName + ": " + (e.message ?: "").take(120))
            }
        }
    }


    /** A complaint about the previous result («ватсаптан бар ғой, қалай табылмады»): help, never a random action. */
    private fun answerFollowUp() {
        log("command", "follow_up_complaint")
        val failedCall = lastFailedWaCall
        if (failedCall != null) {
            info(s(R.string.followup_retry))
            viewModelScope.launch(errHandler) { runWaCall(failedCall) }
            return
        }
        val last = lastFailedWa
        if (last != null) {
            info(s(R.string.followup_wa, last.query))
            if (last.closest.isNotEmpty()) showWaChoices(last.closest, last.video, true)
        } else info(s(R.string.followup_generic))
    }

    /** «ИИ модельді жүктеу»: the gateway downloads the pinned file; core re-checks size + SHA-256 and keeps it privately. */
    fun downloadLlm() {
        if (llmProgress != null) return
        llmProgress = s(R.string.model_starting)
        log("llm", "model_download_requested", IpcContract.LLM_FILE)
        viewModelScope.launch(errHandler) {
            try {
                if (gateway.apiVersion() < 3) throw GatewayError("gateway_too_old")
                gateway.downloadModel(IpcContract.LLM_ID) { done, total ->
                    val pct = if (total > 0) (done * 100 / total).toInt() else 0
                    viewModelScope.launch { llmProgress = s(R.string.model_downloading, pct) }
                }
                llmProgress = s(R.string.llm_copying, 0)
                withContext(Dispatchers.IO) {
                    llmStore.importFromGateway { n -> viewModelScope.launch { llmProgress = s(R.string.llm_copying, (n * 100 / IpcContract.LLM_BYTES).toInt()) } }
                }
                log("llm", "model_installed", IpcContract.LLM_FILE + " sha256=" + IpcContract.LLM_SHA256)
                info(s(R.string.llm_installed))
                preloadLlm()
            } catch (e: Throwable) {
                info(modelError(e), true); log("llm", "model_failed", e.message ?: "")
            } finally { llmProgress = null; llmVersion++ }
        }
    }

    fun importLlmFile(uri: android.net.Uri) {
        if (llmProgress != null) return
        llmProgress = s(R.string.model_verifying)
        viewModelScope.launch(errHandler) {
            try {
                withContext(Dispatchers.IO) { llmStore.importFromFile(uri) { n -> viewModelScope.launch { llmProgress = s(R.string.llm_copying, (n * 100 / IpcContract.LLM_BYTES).toInt()) } } }
                log("llm", "model_imported_file", "sha256=" + IpcContract.LLM_SHA256)
                info(s(R.string.llm_installed)); preloadLlm()
            } catch (e: Throwable) {
                info(modelError(e), true); log("llm", "model_import_failed", e.message ?: "")
            } finally { llmProgress = null; llmVersion++ }
        }
    }

    fun deleteLlm() { runCatching { llmStore.delete() }; log("llm", "model_deleted"); llmVersion++ }

    /** Loads the model in the background so the first free-form command is fast. */
    private fun preloadLlm() {
        if (!llmInstalled()) return
        viewModelScope.launch(Dispatchers.Default) {
            runCatching { if (llmSupported()) LlmEngine.load(ctx, llmStore.file) }
                .onFailure { log("llm", "preload_failed", (it.message ?: "").take(120)) }
        }
    }

    init {
        kz.utebayev.offlineassistant.core.android.Foreground.journal = { ev, detail -> onLifecycle(ev, detail) }
        kz.utebayev.offlineassistant.core.contacts.CallAssist.onClicked = { waAssistClicked() }
        preloadLlm()
    }


    override fun onCleared() {
        runCatching { LlmEngine.release() }
        runCatching { kz.utebayev.offlineassistant.core.voice.WhisperEngine.release() }
        runCatching { speech?.stop() }
        runCatching { tts?.shutdown() }
        super.onCleared()
    }

    private fun blockedText(r: DenyReason): String = when (r) {
        DenyReason.NOT_FROM_OWNER -> s(R.string.blocked_not_owner)
        DenyReason.BANKING_APP -> s(R.string.blocked_banking)
        DenyReason.SECRET_CODE -> s(R.string.blocked_secret)
        DenyReason.MONEY_NOT_SUPPORTED -> s(R.string.blocked_money)
    }

    private fun handle(r: RouteResult) {
        when (r) {
            is RouteResult.Execute -> onExecute(r)
            is RouteResult.Blocked -> { info(blockedText(r.reason), true); log("action", "blocked", r.reason.name) }
            is RouteResult.ShowCloudText -> items += ChatItem.CloudReply(newId(), r.data, null)
            is RouteResult.ShowScamVerdict -> items += ChatItem.Scam(newId(), r.verdict)
            RouteResult.NotUnderstood -> understandingFallback(lastOwnerText, lastOrigin)
        }
    }

    /** Rules missed: try the offline model (or a learned phrase) first, then the usual online offer (or «Түсінбедім»). */
    private fun understandingFallback(text: String, origin: Origin) {
                llmJob?.cancel()
                llmJob = viewModelScope.launch(errHandler) {
                    llmTimedOut = false
                    val voice = origin == Origin.OWNER_VOICE
                    if (!kz.utebayev.offlineassistant.core.voice.AsrText.meaningful(text)) {
                        // Too short / no verb: the model would only guess. Voice: ask to repeat; typed: the usual online offer.
                        log("llm", "skipped", "meaningless_input")
                        if (voice) notUnderstoodVoice(text) else offerCloudFallback(text)
                        return@launch
                    }
                    if (!tryLocalModel(text, origin)) {
                        if (voice || llmTimedOut) { if (voice) notUnderstoodVoice(text) else info(s(R.string.not_understood_text, text), true); log("command", "not_understood", "voice=" + voice) }
                        else offerCloudFallback(text)
                    }
                }
    }

    /** «Түсінбедім: "<heard>"» with the «Мен былай деп айтқан едім…» action under it. */
    private fun notUnderstoodVoice(text: String) {
        val heard = items.lastOrNull { it is ChatItem.Owner && it.voice }?.let { (it as ChatItem.Owner).heard } ?: text
        items += ChatItem.Info(newId(), s(R.string.not_understood_text, text), true, heard = heard)
    }

    // ---------------- v16: «Менің сөздігім» (owner's corrections) ----------------
    private val corrections = kz.utebayev.offlineassistant.core.voice.CorrectionStore(app)
    var dictVersion by mutableStateOf(0); private set
    fun dictList(): List<kz.utebayev.offlineassistant.core.voice.CorrectionPair> = runCatching { corrections.all().reversed() }.getOrDefault(emptyList())

    /**
     * «Мен былай деп айтқан едім…»: the owner's typed text runs as a normal TYPED command (same rules, cards, biometrics),
     * then Dos offers to remember the pair. Nothing is saved without «Иә».
     */
    fun correctVoice(heard: String, correct: String) {
        val h = heard.trim(); val c = correct.trim()
        if (c.isEmpty()) return
        log("dictionary", "owner_correction", "heard=\"" + h.take(120) + "\" correct=\"" + c.take(120) + "\"")
        submit(c, Origin.OWNER_TYPED)
        if (!kz.utebayev.offlineassistant.core.voice.CorrectionEngine.valid(h, c)) return
        val n: (String) -> String = { kz.utebayev.offlineassistant.core.voice.CorrectionEngine.norm(it) }
        if (corrections.all().any { n(it.heard) == n(h) && n(it.correct) == n(c) }) return
        items += ChatItem.CorrectionOffer(newId(), h, c)
    }

    fun answerCorrection(item: ChatItem.CorrectionOffer, yes: Boolean) {
        if (item.answered) return
        replace(item.id) { (it as ChatItem.CorrectionOffer).copy(answered = true) }
        if (!yes) { log("dictionary", "pair_declined"); info(s(R.string.dict_not_saved)); return }
        val ok = runCatching { corrections.add(kz.utebayev.offlineassistant.core.voice.CorrectionPair(item.heard, item.correct, System.currentTimeMillis())) }.getOrDefault(false)
        if (ok) {
            log("dictionary", "pair_saved", "heard=\"" + item.heard.take(120) + "\" correct=\"" + item.correct.take(120) + "\"")
            info(s(R.string.dict_saved))
        } else info(s(R.string.dict_import_failed, "invalid"), true)
        dictVersion++
    }

    fun deleteDict(heard: String) {
        runCatching { corrections.delete(heard) }
        log("dictionary", "pair_deleted", "heard=\"" + heard.take(120) + "\"")
        dictVersion++
    }

    fun exportDict(uri: android.net.Uri) {
        viewModelScope.launch(errHandler) {
            val n = runCatching {
                withContext(Dispatchers.IO) {
                    val list = corrections.all()
                    ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(kz.utebayev.offlineassistant.core.voice.CorrectionEngine.toJson(list).toByteArray(Charsets.UTF_8)) }
                    list.size
                }
            }
            n.onSuccess { log("dictionary", "exported", "pairs=" + it); android.widget.Toast.makeText(ctx, s(R.string.dict_exported, it), android.widget.Toast.LENGTH_SHORT).show() }
             .onFailure { android.widget.Toast.makeText(ctx, s(R.string.dict_import_failed, it.message ?: ""), android.widget.Toast.LENGTH_LONG).show() }
        }
    }

    fun importDict(uri: android.net.Uri) {
        viewModelScope.launch(errHandler) {
            val n = runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = ctx.contentResolver.openInputStream(uri)!!.use { inp ->
                        val out = java.io.ByteArrayOutputStream(); val b = ByteArray(16 * 1024)
                        while (true) { val r = inp.read(b); if (r < 0) break; out.write(b, 0, r); if (out.size() > 1_000_000) throw IllegalArgumentException("too_large") }
                        out.toByteArray()
                    }
                    corrections.importJson(String(bytes, Charsets.UTF_8))
                }
            }
            n.onSuccess { log("dictionary", "imported", "pairs=" + it); android.widget.Toast.makeText(ctx, s(R.string.dict_imported, it), android.widget.Toast.LENGTH_SHORT).show() }
             .onFailure { log("dictionary", "import_failed", (it.message ?: "").take(80)); android.widget.Toast.makeText(ctx, s(R.string.dict_import_failed, it.message ?: ""), android.widget.Toast.LENGTH_LONG).show() }
            dictVersion++
        }
    }

    // ---------------- v16: offline Whisper ----------------
    private val whisperStore = kz.utebayev.offlineassistant.core.voice.WhisperModelStore(app)
    var whisperProgress by mutableStateOf<String?>(null); private set
    var whisperVersion by mutableStateOf(0); private set
    var asrEngine by mutableStateOf(settings.asrEngine); private set
    fun whisperInstalled(): Boolean = runCatching { whisperStore.isInstalled() }.getOrDefault(false)
    fun whisperSupported(): Boolean = runCatching { kz.utebayev.offlineassistant.core.voice.WhisperEngine.isSupported(ctx) }.getOrDefault(false)
    fun activeEngine(): String = runCatching { kz.utebayev.offlineassistant.core.voice.SpeechEngines.current(ctx) }.getOrDefault("vosk")

    fun setEngine(mode: String) {
        if (mode !in listOf("vosk", "whisper", "auto")) return
        settings.asrEngine = mode; asrEngine = mode
        log("settings", "asr_engine", "mode=" + mode + "; active=" + activeEngine())
        whisperVersion++
    }

    fun downloadWhisper() {
        if (whisperProgress != null) return
        whisperProgress = s(R.string.model_starting)
        log("asr", "whisper_download_requested", IpcContract.WHISPER_FILE)
        viewModelScope.launch(errHandler) {
            try {
                if (gateway.apiVersion() < 4) throw GatewayError("gateway_too_old")
                gateway.downloadModel(IpcContract.WHISPER_ID) { done, total ->
                    val pct = if (total > 0) (done * 100 / total).toInt() else 0
                    viewModelScope.launch { whisperProgress = s(R.string.model_downloading, pct) }
                }
                whisperProgress = s(R.string.llm_copying, 0)
                withContext(Dispatchers.IO) {
                    whisperStore.importFromGateway { n -> viewModelScope.launch { whisperProgress = s(R.string.llm_copying, (n * 100 / IpcContract.WHISPER_BYTES).toInt()) } }
                }
                log("asr", "whisper_installed", IpcContract.WHISPER_FILE + " sha256=" + IpcContract.WHISPER_SHA256)
                info(s(R.string.whisper_installed))
            } catch (e: Throwable) {
                info(modelError(e), true); log("asr", "whisper_failed", e.message ?: "")
            } finally { whisperProgress = null; whisperVersion++ }
        }
    }

    fun importWhisperFile(uri: android.net.Uri) {
        if (whisperProgress != null) return
        whisperProgress = s(R.string.model_verifying)
        viewModelScope.launch(errHandler) {
            try {
                withContext(Dispatchers.IO) { whisperStore.importFromFile(uri) { n -> viewModelScope.launch { whisperProgress = s(R.string.llm_copying, (n * 100 / IpcContract.WHISPER_BYTES).toInt()) } } }
                log("asr", "whisper_imported_file", "sha256=" + IpcContract.WHISPER_SHA256)
                info(s(R.string.whisper_installed))
            } catch (e: Throwable) {
                info(modelError(e), true); log("asr", "whisper_import_failed", e.message ?: "")
            } finally { whisperProgress = null; whisperVersion++ }
        }
    }

    fun deleteWhisper() { runCatching { whisperStore.delete() }; log("asr", "whisper_deleted"); whisperVersion++ }

    private fun onExecute(r: RouteResult.Execute) {
        when (val i = r.intent) {
            LocalIntent.Help -> info(s(R.string.help_text))
            LocalIntent.AskNeedsQuestion -> info(s(R.string.ask_needs_question))
            LocalIntent.ListMessages -> listMessages()
            is LocalIntent.SetAnnounce -> setAnnounce(i.on)
            LocalIntent.ListCalls -> listCalls()
            LocalIntent.CallBack -> callBack()
            is LocalIntent.ReplyMessage -> prepareReply(i)
            is LocalIntent.WhatsAppCall -> prepareWaCall(i)
            is LocalIntent.WhatsAppMessage -> prepareWaMessage(i)
            is LocalIntent.CallHint -> prepareCallHint(i)
            is LocalIntent.TrustedAdd -> prepareTrusted(i.name, true)
            is LocalIntent.TrustedRemove -> prepareTrusted(i.name, false)
            LocalIntent.TrustedList -> listTrusted()
            is LocalIntent.CapabilityQuestion -> { info(s(capabilityText(i.topic))); log("command", "capability_answer", i.topic) }
            is LocalIntent.CheckScam -> {
                val v = ScamDetector.analyze(i.text)
                items += ChatItem.Scam(newId(), v)
                log("scam", "manual_check", "level=" + v.level)
            }
            is LocalIntent.AskCloud -> prepareCloud(i.prompt, null)
            is LocalIntent.DraftSms -> {
                items += ChatItem.SmsDraft(newId(), i)
                log("action", "sms_drafted", "to=" + mask(i.to))
            }
            is LocalIntent.Call -> {
                val card = ChatItem.PendingCall(newId(), i)
                items += card
                trustedAutoDial(card)
            }
            else -> perform(r, false)
        }
    }

    private fun describe(r: RouteResult): String =
        if (r is RouteResult.Execute) {
            when (val i = r.intent) {
                is LocalIntent.DraftSms -> "send_sms to=" + mask(i.to) + " chars=" + i.body.length
                is LocalIntent.Call -> "dial " + mask(i.number)
                is LocalIntent.SetAlarm -> "alarm " + i.hour + ":" + i.minute
                is LocalIntent.OpenApp -> "open_app " + i.query
                is LocalIntent.Reminder -> "reminder +" + i.delayMinutes + "min"
                else -> i.javaClass.simpleName
            }
        } else r.javaClass.simpleName

    private fun perform(r: RouteResult, biometricPassed: Boolean, auditDetail: String? = null): Boolean =
        when (val o = dispatcher.dispatch(r, biometricPassed)) {
            is DispatchOutcome.Performed -> {
                if (o.result.message.isNotEmpty()) info(o.result.message, !o.result.ok)
                log("action", if (o.result.ok) "performed" else "failed", auditDetail ?: describe(r))
                if (o.result.ok && r is RouteResult.Execute) noteSuccess(r.intent)
                o.result.ok
            }
            DispatchOutcome.NeedsBiometric -> { info(s(R.string.biometric_failed), true); false }
            is DispatchOutcome.Refused -> { handle(RouteResult.Blocked(o.reason)); false }
            DispatchOutcome.DisplayOnly, DispatchOutcome.NoOp -> false
        }

    private fun replace(id: String, f: (ChatItem) -> ChatItem) {
        val idx = items.indexOfFirst { it.id == id }
        if (idx >= 0) items[idx] = f(items[idx])
    }

    fun biometricResult(ok: Boolean, what: String) = log("biometric", if (ok) "passed" else "failed", what)

    fun sendSmsAfterBiometric(item: ChatItem.SmsDraft, body: String) {
        val draft = item.draft.copy(body = body.trim())
        if (draft.body.isEmpty()) { info(s(R.string.sms_empty), true); return }
        val ok = perform(router.ownerConfirmed(draft), biometricPassed = true)
        replace(item.id) { (it as ChatItem.SmsDraft).copy(draft = draft, sent = ok) }
    }

    fun cancelDraft(item: ChatItem) {
        items.removeAll { it.id == item.id }
        log("action", "draft_cancelled", item.javaClass.simpleName)
    }

    fun dialAfterBiometric(item: ChatItem.PendingCall) {
        // A call-back from the call log is audited without the number.
        val ok = perform(router.ownerConfirmed(item.call), biometricPassed = true, auditDetail = if (item.fromCallLog) "dial call_back_from_call_log" else null)
        replace(item.id) { (it as ChatItem.PendingCall).copy(done = ok) }
        if (ok && item.fromCallLog) noteSuccess(LocalIntent.CallBack)
    }

    private fun providerLabel(id: String): String = when (id) {
        "openai" -> "OpenAI (ChatGPT)"; "gemini" -> "Google Gemini"; "anthropic" -> "Anthropic Claude"
        "xai" -> "xAI Grok"; "deepseek" -> "DeepSeek"; else -> id
    }

    /** Checks locally (via IPC to the gateway app) whether an online question is possible, then only OFFERS it. */
    private suspend fun offerCloudFallback(text: String) {
        val availability = try {
            kz.utebayev.offlineassistant.core.policy.GatewayAvailability.Reachable(gateway.configuredProviders())
        } catch (_: Exception) {
            kz.utebayev.offlineassistant.core.policy.GatewayAvailability.Missing
        }
        when (val d = kz.utebayev.offlineassistant.core.policy.CloudFallback.decide(settings.providerId, availability)) {
            is kz.utebayev.offlineassistant.core.policy.OfferDecision.Offer -> if (onlineAuto(text)) {
                log("command", "cloud_fallback_auto", "provider=" + d.providerId + "; grant=online_ai_auto")
                prepareCloud(text, null)
            } else {
                items += ChatItem.CloudOffer(newId(), text, d.providerId)
                log("command", "cloud_fallback_offered", "provider=" + d.providerId)
            }
            kz.utebayev.offlineassistant.core.policy.OfferDecision.GatewayMissing -> { info(s(R.string.fallback_gateway_missing), true); log("command", "cloud_fallback_unavailable", "gateway") }
            kz.utebayev.offlineassistant.core.policy.OfferDecision.NoProviderSelected -> { info(s(R.string.fallback_no_provider), true); log("command", "cloud_fallback_unavailable", "no_provider") }
            is kz.utebayev.offlineassistant.core.policy.OfferDecision.NoKeyForProvider -> { info(s(R.string.fallback_no_key, providerLabel(d.providerId)), true); log("command", "cloud_fallback_unavailable", "no_key") }
        }
    }

    /** Owner tapped «Иә, сұра»: go to the normal approval card (anonymize + exact text + Allow). */
    fun acceptCloudOffer(item: ChatItem.CloudOffer, checkTiming: Boolean = true) {
        if (item.answered || (checkTiming && tooSoon(item))) return
        replace(item.id) { (it as ChatItem.CloudOffer).copy(answered = true) }
        log("command", "cloud_fallback_accepted_by_owner", "provider=" + item.providerId)
        prepareCloud(item.text, null)
    }

    /** Only an explicit «Жоқ» (tap or spoken) posts the decline text; the offer itself stays visible. */
    fun declineCloudOffer(item: ChatItem.CloudOffer, checkTiming: Boolean = true) {
        val cur = items.firstOrNull { it.id == item.id } as? ChatItem.CloudOffer ?: return
        if (cur.answered || (checkTiming && tooSoon(cur))) return
        replace(item.id) { (it as ChatItem.CloudOffer).copy(answered = true) }
        info(s(R.string.fallback_declined))
        log("command", "cloud_fallback_declined_by_owner")
    }

    /** A tap within 700 ms of the card appearing is a mis-tap while the list scrolls (it landed on a button). */
    private fun tooSoon(o: ChatItem.CloudOffer): Boolean {
        val soon = System.currentTimeMillis() - o.shownAtMs < 700
        if (soon) log("command", "cloud_offer_tap_ignored", "too_soon")
        return soon
    }

    // ---- standing online-AI grant ("online_ai_auto"): skips the offer and the Allow card only ----
    fun onlineGrant(): StandingGrant? = grants.all.firstOrNull { !it.revoked && it.kind == GrantKind.ONLINE_AI }
    private fun onlineAuto(prompt: String): Boolean =
        grants.decide(GrantKind.ONLINE_AI, ONLINE_SUBJECT, System.currentTimeMillis(),
            IntentParser.mentionsMoney(prompt) || SecretGuard.containsSecret(prompt), fromBankingApp = false) is GrantDecision.Allowed

    /** Called only after a BIOMETRIC_STRONG success on «Әрдайым рұқсат». */
    fun grantOnlineAlways(item: ChatItem.CloudOffer) {
        val cur = items.firstOrNull { it.id == item.id } as? ChatItem.CloudOffer ?: return
        if (cur.answered) return
        replace(item.id) { (it as ChatItem.CloudOffer).copy(answered = true) }
        grants.grant(GrantKind.ONLINE_AI, ONLINE_SUBJECT, System.currentTimeMillis()); grantStore.save(grants); grantsVersion++
        log("grants", "granted", "ONLINE_AI online_ai_auto (biometric)")
        info(s(R.string.online_grant_given))
        prepareCloud(item.text, null)
    }

    fun revokeOnlineGrant() {
        grants.revoke(GrantKind.ONLINE_AI, ONLINE_SUBJECT); grantStore.save(grants); grantsVersion++
        log("grants", "revoked", "ONLINE_AI online_ai_auto")
        info(s(R.string.online_grant_revoked))
    }

    // ---------------- Call log (offline only) ----------------
    private fun hasPerm(p: String) = androidx.core.content.ContextCompat.checkSelfPermission(ctx, p) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun withCallLog(action: String, f: (List<CallEntry>) -> Unit) {
        if (!hasPerm(android.Manifest.permission.READ_CALL_LOG)) {
            items += ChatItem.CallLogPermission(newId(), action); log("calls", "permission_needed", action); return
        }
        viewModelScope.launch(errHandler) {
            val entries = try {
                withContext(Dispatchers.IO) { CallLogReader.read(ctx, 30, hasPerm(android.Manifest.permission.READ_CONTACTS)) }
            } catch (e: Exception) { info(s(R.string.calls_error, e.message ?: e.javaClass.simpleName), true); log("calls", "error", e.javaClass.simpleName); return@launch }
            f(entries)
        }
    }

    private fun listCalls() = withCallLog("list") { entries ->
        val shown = CallLogFormat.recent(entries, 5)
        if (shown.isEmpty()) { info(s(R.string.calls_none)); log("calls", "listed", "count=0"); return@withCallLog }
        items += ChatItem.CallList(newId(), s(R.string.calls_title) + "\n" + shown.joinToString("\n") { callLine(it) })
        // Audit: counts only, never numbers or names.
        log("calls", "listed", "count=" + shown.size + "; missed=" + shown.count { it.type == CallType.MISSED })
        noteSuccess(LocalIntent.ListCalls)
    }

    private fun callBack() = withCallLog("callback") { entries ->
        val c = CallLogFormat.lastCaller(entries)
        if (c == null) { info(s(R.string.calls_no_caller), true); return@withCallLog }
        val label = if (c.name != null) c.name + " (" + c.number + ")" else c.number
        val card = ChatItem.PendingCall(newId(), LocalIntent.Call(c.number), fromCallLog = true, display = label)
        items += card
        trustedAutoDial(card)
        log("calls", "callback_drafted", "type=" + c.type.name)
    }

    private fun callLine(c: CallEntry): String {
        val cal = java.util.Calendar.getInstance()
        val today = cal.get(java.util.Calendar.DAY_OF_YEAR) to cal.get(java.util.Calendar.YEAR)
        cal.timeInMillis = c.timeMs
        val day = cal.get(java.util.Calendar.DAY_OF_YEAR) to cal.get(java.util.Calendar.YEAR)
        cal.timeInMillis = System.currentTimeMillis() - 86_400_000L
        val yest = cal.get(java.util.Calendar.DAY_OF_YEAR) to cal.get(java.util.Calendar.YEAR)
        val hm = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(c.timeMs))
        val whenTxt = when (day) {
            today -> s(R.string.calls_today) + " " + hm
            yest -> s(R.string.calls_yesterday) + " " + hm
            else -> java.text.SimpleDateFormat("dd.MM", java.util.Locale.getDefault()).format(java.util.Date(c.timeMs)) + " " + hm
        }
        val type = s(when (c.type) {
            CallType.MISSED -> R.string.calls_missed; CallType.INCOMING -> R.string.calls_incoming
            CallType.OUTGOING -> R.string.calls_outgoing; CallType.REJECTED -> R.string.calls_rejected; CallType.OTHER -> R.string.calls_other
        })
        val who = when {
            c.number.isBlank() -> s(R.string.calls_unknown)
            c.name != null -> c.name + ", " + c.number
            else -> c.number
        }
        return "• " + whenTxt + " — " + who + " — " + type
    }

    fun callLogPermissionResult(item: ChatItem.CallLogPermission, granted: Boolean) {
        replace(item.id) { (it as ChatItem.CallLogPermission).copy(done = true) }
        log("calls", if (granted) "permission_granted" else "permission_denied")
        if (!granted) { info(s(R.string.calls_perm_denied), true); return }
        if (item.action == "callback") callBack() else listCalls()
    }

    fun prepareCloud(prompt: String, smsDraftId: String?) {
        val provider = settings.providerId
        if (provider == null) { info(s(R.string.no_provider), true); return }
        viewModelScope.launch(errHandler) {
            val names = if (settings.useContactNames) withContext(Dispatchers.IO) { ContactNames.load(ctx) } else emptyList()
            val withLang = prompt.trim() + "\n\n" + ReplyLang.cloudInstruction(replyLang)
            when (val p = ApprovalFlow(Anonymizer(names)).prepare(withLang, provider)) {
                is PrepareResult.Ready -> if (smsDraftId == null && onlineAuto(prompt)) {
                    log("outgoing", "prepared", "provider=" + provider + "; redactions=" + p.preview.anonymized.summary() + "; grant=online_ai_auto")
                    sendApproved(p.preview, null, auto = true)
                } else {
                    items += ChatItem.PendingCloud(newId(), p.preview, smsDraftId)
                    log("outgoing", "prepared", "provider=" + provider + "; redactions=" + p.preview.anonymized.summary())
                }
                PrepareResult.ContainsSecret -> { info(s(R.string.blocked_secret), true); log("outgoing", "blocked_secret", provider) }
                PrepareResult.Empty -> {}
            }
        }
    }

    fun approveCloud(item: ChatItem.PendingCloud) {
        replace(item.id) { ChatItem.Info(it.id, s(R.string.outgoing_sending, kz.utebayev.offlineassistant.core.voice.KkHarmony.dativeArg(replyLang, providerLabel(item.preview.providerId)))) }
        sendApproved(item.preview, item.smsDraftId, auto = false)
    }

    /** Sends an anonymized preview. [auto]: covered by the standing "online_ai_auto" grant (no card, one short line). */
    private fun sendApproved(preview: OutgoingPreview, smsDraftId: String?, auto: Boolean) {
        val approved = ApprovalFlow.approve(preview)
        if (auto) info(s(R.string.online_auto_sent))
        log("outgoing", "approved_and_sent",
            "provider=" + preview.providerId + (if (auto) "; grant=online_ai_auto" else "; owner_tap") + "; sha256=" + Hashing.sha256Hex(approved.textToSend) + "; text=" + approved.textToSend)
        viewModelScope.launch(errHandler) {
            cloudThinking = true
            try {
                val data = gateway.complete(approved)
                items += ChatItem.CloudReply(newId(), data, smsDraftId)
                log("incoming", "cloud_reply_data_only", "provider=" + data.providerId + "; chars=" + data.text.length + "; sha256=" + Hashing.sha256Hex(data.text))
            } catch (e: kz.utebayev.offlineassistant.core.gateway.CloudTimeout) {
                info(s(R.string.cloud_timeout), true)
                log("outgoing", "timeout", "provider=" + preview.providerId)
            } catch (e: GatewayUnavailable) {
                info(s(R.string.gateway_missing), true)
                log("outgoing", "gateway_unavailable")
            } catch (e: Exception) {
                val m = e.message ?: e.javaClass.simpleName
                val unavailable = m.contains("HTTP 404") || m.contains("no longer available", ignoreCase = true) ||
                    m.contains("NOT_FOUND") || (m.contains("model", ignoreCase = true) && m.contains("not found", ignoreCase = true))
                if (unavailable) info(s(R.string.cloud_model_unavailable, preview.providerId), true)
                else info(s(R.string.cloud_error, m.take(160)), true)
                log("outgoing", "error", e.message ?: "")
            } finally { cloudThinking = false }
        }
    }

    fun denyCloud(item: ChatItem.PendingCloud) {
        replace(item.id) { ChatItem.Info(it.id, s(R.string.outgoing_denied)) }
        log("outgoing", "denied_by_owner", "provider=" + item.preview.providerId)
    }

    /** Owner tapped "use this text" on a cloud reply tied to their own SMS draft. */
    fun useCloudInDraft(reply: ChatItem.CloudReply) {
        val draftItem = items.firstOrNull { it.id == reply.smsDraftId } as? ChatItem.SmsDraft ?: return
        val accepted = CloudFill.acceptByOwner(CloudFill.proposeSmsBody(draftItem.draft, reply.data))
        if (SecretGuard.containsSecret(accepted.body)) { info(s(R.string.blocked_secret), true); return }
        replace(draftItem.id) { (it as ChatItem.SmsDraft).copy(draft = accepted) }
        log("action", "cloud_text_filled_owner_draft", "chars=" + accepted.body.length)
        info(s(R.string.cloud_filled))
    }

    fun refreshGateway() {
        viewModelScope.launch(errHandler) {
            gatewayProviders = try { gateway.configuredProviders() } catch (_: Exception) { null }
        }
    }

    fun saveSettings(provider: String?, contacts: Boolean, scam: Boolean, extra: String, name: String) {
        settings.providerId = provider
        settings.useContactNames = contacts
        settings.scamWarnings = scam
        settings.extraDenylist = extra.split(',', '\n', ' ', ';').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        denylist = BankingDenylist(settings.extraDenylist)
        router = CommandRouter(IntentParser(), denylist)
        log("settings", "changed", "provider=" + provider + "; contacts=" + contacts + "; scam=" + scam + "; extraDeny=" + settings.extraDenylist.size)
        if (AssistantNames.normalize(name) != null && AssistantNames.normalize(name) != assistantName) setAssistantName(name, false)
    }
}
