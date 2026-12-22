package kz.utebayev.offlineassistant.core.android

import android.content.Context
import kz.utebayev.offlineassistant.core.identity.AssistantIdentity
import kz.utebayev.offlineassistant.core.identity.AssistantNames
import kz.utebayev.offlineassistant.core.identity.WakeWordSource

/** Non-secret local settings. API keys are NOT here: they live encrypted in the gateway app. */
class CoreSettings(context: Context) : AssistantIdentity, WakeWordSource {
    private val p = context.applicationContext.getSharedPreferences("core_settings", Context.MODE_PRIVATE)

    override val name: String? get() = p.getString("assistant_name", null)
    override fun setName(newName: String) {
        val n = AssistantNames.normalize(newName) ?: return
        p.edit().putString("assistant_name", n).apply()
    }
    override val wakeWords: List<String> get() = AssistantNames.wakeWordsFor(name)

    var providerId: String?
        get() = p.getString("provider", null)
        set(v) { p.edit().putString("provider", v).apply() }
    var useContactNames: Boolean
        get() = p.getBoolean("contacts", false)
        set(v) { p.edit().putBoolean("contacts", v).apply() }
    var scamWarnings: Boolean
        get() = p.getBoolean("scam", true)
        set(v) { p.edit().putBoolean("scam", v).apply() }
    /** Speech model / TTS language: "kk", "ru" or "en". */
    var voiceLang: String
        get() = p.getString("voice_lang", "kk") ?: "kk"
        set(v) { p.edit().putString("voice_lang", v).apply() }
    var ttsEnabled: Boolean
        get() = p.getBoolean("tts", true)
        set(v) { p.edit().putBoolean("tts", v).apply() }
    /** Optional wake word foreground service. OFF by default. */
    var wakeWordEnabled: Boolean
        get() = p.getBoolean("wake", false)
        set(v) { p.edit().putBoolean("wake", v).apply() }
    /** Stage 4: announce messages from allowlisted messengers. */
    var announceEnabled: Boolean
        get() = p.getBoolean("announce", true)
        set(v) { p.edit().putBoolean("announce", v).apply() }
    /** Read the message text aloud in announcements (otherwise only the sender). */
    var announceReadText: Boolean
        get() = p.getBoolean("announce_text", true)
        set(v) { p.edit().putBoolean("announce_text", v).apply() }
    var messengerAllowlist: Set<String>
        get() = p.getStringSet("messengers", kz.utebayev.offlineassistant.core.messages.MessengerApps.DEFAULT)?.toSet()
            ?: kz.utebayev.offlineassistant.core.messages.MessengerApps.DEFAULT
        set(v) { p.edit().putStringSet("messengers", v).apply() }
    /** v16 command recognizer: "vosk", "whisper" or "auto" (Whisper if installed and it covers the language, else Vosk). */
    var asrEngine: String
        get() = p.getString("asr_engine", "auto") ?: "auto"
        set(v) { p.edit().putString("asr_engine", v).apply() }
    /** v18: wake only on a two-word phrase («Ей, Дос», «Сәлем, Дос» …). ON by default; the owner may allow the bare name. */
    var twoWordWakeOnly: Boolean
        get() = p.getBoolean("wake_two_word", true)
        set(v) { p.edit().putBoolean("wake_two_word", v).apply() }
    /** Phrases the background wake recognizer listens for (lowercase, Vosk grammar). */
    val wakeGrammar: List<String> get() = kz.utebayev.offlineassistant.core.identity.WakePhrases.grammar(name, twoWordWakeOnly)
    /** v18: «1 сағат үнсіз» — the wake word does not listen until this wall-clock time (0 = not muted). */
    var wakeMutedUntilMs: Long
        get() = p.getLong("wake_muted_until", 0L)
        set(v) { p.edit().putLong("wake_muted_until", v).apply() }
    /** v18: wake only for the owner's enrolled voice (auto-enabled after enrollment). */
    var ownerVoiceEnabled: Boolean
        get() = p.getBoolean("owner_voice", false)
        set(v) { p.edit().putBoolean("owner_voice", v).apply() }
    /** v18: owner-voice sensitivity: false = «Қалыпты», true = «Қатаң». */
    var ownerVoiceStrict: Boolean
        get() = p.getBoolean("owner_voice_strict", false)
        set(v) { p.edit().putBoolean("owner_voice_strict", v).apply() }
    /** v21: execute safe local wake-word commands headless in the background without opening MainActivity. ON by default. */
    var backgroundExecEnabled: Boolean
        get() = p.getBoolean("bg_exec", true)
        set(v) { p.edit().putBoolean("bg_exec", v).apply() }
    var extraDenylist: Set<String>
        get() = p.getStringSet("deny_extra", emptySet())?.toSet() ?: emptySet()
        set(v) { p.edit().putStringSet("deny_extra", v).apply() }
}
