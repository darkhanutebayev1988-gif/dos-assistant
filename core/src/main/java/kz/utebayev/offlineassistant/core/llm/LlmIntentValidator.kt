package kz.utebayev.offlineassistant.core.llm

import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.util.rxI
import kz.utebayev.offlineassistant.core.policy.LocalIntent

/** One action the local model proposed, already mapped onto core's own allowlist. */
data class LlmOption(val name: String, val intent: LocalIntent)

sealed interface LlmDecision {
    /** Clear proposal. It still goes through ActionGate, confirmation cards and biometrics like any command. */
    data class Act(val option: LlmOption, val alternatives: List<LlmOption> = emptyList()) : LlmDecision
    /** Model was unsure: Dos shows these 1-3 options as buttons; nothing runs until the owner taps one. */
    data class Choose(val options: List<LlmOption>) : LlmDecision
    /** Invalid / unknown output: core falls back to the usual "ask online?" offer. */
    data class Fallback(val reason: String) : LlmDecision
}

/**
 * Validates the local model's JSON (untrusted data) against core's allowlist schema and maps it to a LocalIntent.
 * The model never produces code or free-form actions: only these intent names, with type/range-checked slots.
 */
object LlmIntentValidator {
    val ALLOWED = setOf(
        "list_messages", "reply_message", "announce_on", "announce_off", "list_calls", "call_back", "call",
        "set_alarm", "reminder", "send_sms", "open_app", "ask_online", "check_scam", "help", "unknown", "whatsapp_call", "whatsapp_video_call",
    )
    /** A scam check needs an explicit request (or a long pasted text); the model may not pick it for a casual sentence. */
    private val SCAM_EXPLICIT = rxI("(алаяқ|мошенн|scam|fraud|фишинг|phish|спам|тексер|проверь|проверить|check|күдікті|подозрит)")
    private val SLOT_KEYS = setOf("contact", "text", "app", "number", "hour", "minute", "minutes")
    private val NUMBER = Regex("^\\+?[0-9]{3,15}$")
    /** Intents that need no slots, so the model's "alternatives" can be offered as buttons on their own. */
    private val SLOTLESS = mapOf(
        "list_messages" to LocalIntent.ListMessages,
        "announce_on" to LocalIntent.SetAnnounce(true),
        "announce_off" to LocalIntent.SetAnnounce(false),
        "list_calls" to LocalIntent.ListCalls,
        "call_back" to LocalIntent.CallBack,
        "help" to LocalIntent.Help,
    )

    fun validate(raw: String, original: String): LlmDecision {
        val orig = original.trim()
        // Money is decided by core, never by the model: always the refused MoneyRequest.
        if (IntentParser.mentionsMoney(orig)) return LlmDecision.Act(LlmOption("money", LocalIntent.MoneyRequest(orig)))
        val root = LlmJson.parse(raw.trim()) as? Map<*, *> ?: return LlmDecision.Fallback("invalid_json")
        val name = root["intent"] as? String ?: return LlmDecision.Fallback("invalid_json")
        if (name !in ALLOWED) return LlmDecision.Fallback("unknown_intent")
        val slotsAny = root["slots"] ?: emptyMap<String, Any?>()
        val slots = slotsAny as? Map<*, *> ?: return LlmDecision.Fallback("invalid_slots")
        if (slots.keys.any { it !is String || it !in SLOT_KEYS }) return LlmDecision.Fallback("invalid_slots")
        val conf = root["confidence"] as? String ?: "low"
        if (conf != "high" && conf != "low") return LlmDecision.Fallback("invalid_json")
        val alts = (root["alternatives"] as? List<*>).orEmpty().filterIsInstance<String>().filter { it in ALLOWED }

        val primary = if (name == "unknown") null else toIntent(name, slots, orig)?.let { LlmOption(name, it) }
        // "Бұл қате": what to show if the owner rejects the parse (the model's other guesses, then the online question).
        val altOptions = ArrayList<LlmOption>()
        for (a in alts) {
            if (a == name || altOptions.size >= 2) continue
            val i = SLOTLESS[a] ?: if (a == "ask_online") LocalIntent.AskCloud(orig) else null
            if (i != null && altOptions.none { it.name == a }) altOptions += LlmOption(a, i)
        }
        if (name != "ask_online" && altOptions.none { it.name == "ask_online" }) altOptions += LlmOption("ask_online", LocalIntent.AskCloud(orig))
        if (primary != null && conf == "high") return LlmDecision.Act(primary, altOptions)

        val options = ArrayList<LlmOption>()
        primary?.let { options += it }
        for (a in alts) {
            if (options.size >= 3) break
            if (options.any { it.name == a }) continue
            val i = SLOTLESS[a] ?: if (a == "ask_online") LocalIntent.AskCloud(orig) else null
            if (i != null) options += LlmOption(a, i)
        }
        return when {
            options.isEmpty() -> LlmDecision.Fallback(if (name == "unknown") "unknown" else "invalid_slots")
            options.size == 1 && primary == null && conf == "high" -> LlmDecision.Choose(options)
            else -> LlmDecision.Choose(options)
        }
    }

    private fun str(slots: Map<*, *>, k: String, max: Int): String? =
        (slots[k] as? String)?.trim()?.takeIf { it.isNotEmpty() && it.length <= max }

    private fun int(slots: Map<*, *>, k: String): Long? = slots[k] as? Long

    private fun digits(s: String) = s.filter { it.isDigit() }

    /** A phone number must literally appear in what the owner said (the model may not invent one). */
    private fun groundedNumber(n: String?, orig: String): String? {
        if (n == null || !NUMBER.matches(n)) return null
        return if (digits(orig).contains(digits(n))) n else null
    }

    fun toIntent(name: String, slots: Map<*, *>, orig: String): LocalIntent? = when (name) {
        "list_messages", "announce_on", "announce_off", "list_calls", "call_back", "help" -> SLOTLESS[name]
        "reply_message" -> str(slots, "text", 500)?.let { LocalIntent.ReplyMessage(str(slots, "contact", 60), it) }
        "call" -> groundedNumber(slots["number"] as? String, orig)?.let { LocalIntent.Call(it) }
        "send_sms" -> {
            val n = groundedNumber(slots["number"] as? String, orig)
            val t = str(slots, "text", 1000)
            if (n != null && t != null) LocalIntent.DraftSms(n, t) else null
        }
        "set_alarm" -> {
            val h = int(slots, "hour"); val m = if (slots.containsKey("minute")) int(slots, "minute") else 0L
            if (h != null && m != null && h in 0..23 && m in 0..59) LocalIntent.SetAlarm(h.toInt(), m.toInt(), null) else null
        }
        "reminder" -> {
            val m = int(slots, "minutes")
            if (m != null && m in 1..43_200) LocalIntent.Reminder(m, str(slots, "text", 200) ?: orig.take(200)) else null
        }
        "whatsapp_call", "whatsapp_video_call" -> {
            val c = str(slots, "contact", 80)?.let { kz.utebayev.offlineassistant.core.contacts.NameWords.cleanName(it) }?.takeIf { it.isNotEmpty() }
            if (c != null && kz.utebayev.offlineassistant.core.contacts.ContactMatcher.grounded(c, orig)) LocalIntent.WhatsAppCall(c, name == "whatsapp_video_call") else null
        }
        "open_app" -> str(slots, "app", 60)?.let { LocalIntent.OpenApp(it) }
        // The online question is always the owner's ORIGINAL sentence, never model-written text.
        "ask_online" -> if (orig.isEmpty()) null else LocalIntent.AskCloud(orig)
        "check_scam" -> if (!SCAM_EXPLICIT.containsMatchIn(orig) && orig.length < 80) null else {
            val t = str(slots, "text", 1000)
            LocalIntent.CheckScam(if (t != null && orig.contains(t, ignoreCase = true)) t else orig)
        }
        else -> null
    }

    /** Canonical JSON for a validated intent (stored in the learned-phrase list). Null = not learnable. */
    fun encode(i: LocalIntent): String? {
        fun j(name: String, slots: String = "") =
            "{\"intent\":\"" + name + "\",\"slots\":{" + slots + "},\"confidence\":\"high\",\"alternatives\":[]}"
        val q = LlmJson::quote
        return when (i) {
            LocalIntent.ListMessages -> j("list_messages")
            is LocalIntent.SetAnnounce -> j(if (i.on) "announce_on" else "announce_off")
            is LocalIntent.TrustedAdd, is LocalIntent.TrustedRemove, LocalIntent.TrustedList, is LocalIntent.CallHint -> null
            LocalIntent.ListCalls -> j("list_calls")
            LocalIntent.CallBack -> j("call_back")
            is LocalIntent.ReplyMessage -> j("reply_message", (if (i.contact != null) "\"contact\":" + q(i.contact) + "," else "") + "\"text\":" + q(i.text))
            is LocalIntent.Call -> j("call", "\"number\":" + q(i.number))
            is LocalIntent.DraftSms -> j("send_sms", "\"number\":" + q(i.to) + ",\"text\":" + q(i.body))
            is LocalIntent.SetAlarm -> j("set_alarm", "\"hour\":" + i.hour + ",\"minute\":" + i.minute)
            is LocalIntent.Reminder -> j("reminder", "\"minutes\":" + i.delayMinutes + ",\"text\":" + q(i.text))
            is LocalIntent.OpenApp -> j("open_app", "\"app\":" + q(i.query))
            is LocalIntent.WhatsAppCall -> j(if (i.video) "whatsapp_video_call" else "whatsapp_call", "\"contact\":" + q(i.contact))
            // Not learnable: online questions, money and the rest stay with the normal path.
            else -> null
        }
    }
}
