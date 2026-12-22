package kz.utebayev.offlineassistant.core.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kz.utebayev.offlineassistant.core.android.CoreSettings
import kz.utebayev.offlineassistant.core.android.WhatsAppCaller
import kz.utebayev.offlineassistant.core.audit.AuditLogger
import kz.utebayev.offlineassistant.core.contacts.TrustedStore
import kz.utebayev.offlineassistant.core.policy.IntentParser
import java.io.File

/**
 * Android side of grammar-assisted recognition: builds/caches the vocabulary, chooses between the free and the grammar
 * result with the rule parser, and journals the decision. Recognized text is DATA; it still goes through the normal owner path.
 */
object AsrPipeline {
    /** [freeText]: shown as "grammar corrected" note; [dictionary]: the owner's own dictionary rewrote [heard] into [chosen]. */
    data class Correction(val freeText: String, val chosen: String, val at: Long, val dictionary: Boolean = false, val heard: String = "")

    @Volatile private var app: Context? = null
    @Volatile var lastCorrection: Correction? = null; private set
    private val parser = IntentParser()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var namesCache: List<Pair<Long, String>> = emptyList()
    @Volatile private var namesAt = 0L

    fun init(ctx: Context) { app = ctx.applicationContext; scope.launch { runCatching { warmup() } } }

    private fun hasContacts(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun deviceNames(force: Boolean = false): List<Pair<Long, String>> {
        val ctx = app ?: return emptyList()
        if (!hasContacts(ctx)) return emptyList()
        val now = System.currentTimeMillis()
        if (!force && now - namesAt < 60_000 && namesCache.isNotEmpty()) return namesCache
        val n = runCatching { WhatsAppCaller.allNames(ctx) }.getOrDefault(emptyList())
        namesCache = n; namesAt = now
        return n
    }

    fun lang(): String {
        val ctx = app ?: return "kk"
        return runCatching { CoreSettings(ctx).voiceLang }.getOrDefault("kk").ifBlank { "kk" }
    }

    /** Vocabulary JSON for the grammar recognizer; rebuilt when the contact names, trusted names or language change, cached on disk. */
    private val lexCache = HashMap<String, Set<String>?>()
    private fun lexicon(dir: File?): Set<String>? {
        if (dir == null) return null
        return synchronized(lexCache) { lexCache.getOrPut(dir.absolutePath) { VoskLexicon.load(dir) } }
    }

    fun vocabularyJson(modelDir: File? = null): String? {
        val ctx = app ?: return null
        val lang = lang()
        val names = deviceNames().map { it.second }.distinct().sorted()
        val trusted = runCatching { TrustedStore(ctx).all().map { it.name } }.getOrDefault(emptyList()).sorted()
        val lex = lexicon(modelDir)
        val dict = CorrectionEngine.correctWords(corrections())
        val key = (AsrVocab.VERSION.toString() + "|" + (lex?.size ?: -1) + "|" + lang + "|" + names.joinToString("\n") + "|" + trusted.joinToString("\n") + "|" + dict.joinToString(" ")).hashCode().toString()
        val file = File(ctx.filesDir, "asr_vocab_" + lang + ".json")
        val keyFile = File(ctx.filesDir, "asr_vocab_" + lang + ".key")
        runCatching {
            if (file.isFile && keyFile.isFile && keyFile.readText() == key) return file.readText()
        }
        val json = AsrVocab.grammarJson(AsrVocab.build(lang, names, trusted, lex, dict))
        AsrVocab.lastStats?.let { st ->
            scope.launch { runCatching { AuditLogger.get(ctx).log("asr", "vocab", "lexicon=" + (lex?.size ?: 0) + "; words=" + st.kept + "; oov=" + st.oov + "; replaced=" + st.replaced) } }
        }
        runCatching { file.writeText(json); keyFile.writeText(key) }
        return json
    }

    fun warmup() {
        val ctx = app ?: return
        val m = ModelCatalog.byId(lang())
        val store = ModelStore(ctx)
        vocabularyJson(if (m != null && store.isInstalled(m)) store.path(m) else null)
    }

    /** The owner's saved corrections («Менің сөздігім»). */
    fun corrections(): List<CorrectionPair> {
        val ctx = app ?: return emptyList()
        return runCatching { CorrectionStore(ctx).all() }.getOrDefault(emptyList())
    }

    /** Whisper initial prompt: command words, trusted names, the owner's corrected words. */
    fun whisperPrompt(lang: String): String {
        val ctx = app
        val trusted = if (ctx == null) emptyList() else runCatching { TrustedStore(ctx).all().map { it.name } }.getOrDefault(emptyList())
        return WhisperPrompt.build(lang, trusted, CorrectionEngine.correctWords(corrections()))
    }

    /**
     * The correction dictionary on every candidate, BEFORE the chooser: candidate -> (text to parse, heard text if rewritten).
     * Wake words are removed first, so saved pairs never depend on the name the owner called.
     */
    private fun withDictionary(list: List<String>, wake: List<String>, quality: (String) -> Int, origin: HashMap<String, String>): List<String> {
        val pairs = corrections()
        if (pairs.isEmpty()) return list
        return list.map { raw ->
            val c = AsrChooser.clean(raw)
            val n = VoiceText.normalize(c, wake)
            if (n.isBlank()) return@map raw
            val r = CorrectionEngine.apply(n, pairs, quality)
            if (r.applied) { origin[AsrChooser.clean(r.text)] = n; dictHow = r.how; r.text } else raw
        }
    }
    @Volatile private var dictHow: String? = null

    /** Free and grammar candidates (best first) -> the text to use. Journals one line. */
    fun resolve(free: List<String>, grammar: List<String>, engine: String = "vosk"): AsrChooser.Choice {
        val ctx = app
        val wake = runCatching { CoreSettings(ctx!!).wakeWords }.getOrDefault(emptyList())
        val names = deviceNames()
        val quality: (String) -> Int = { text -> runCatching { AsrChooser.quality(text, { parser.parse(VoiceText.normalize(it, wake)) }, names) }.getOrDefault(0) }
        val origin = HashMap<String, String>()
        dictHow = null
        val f2 = withDictionary(free, wake, quality, origin)
        val g2 = withDictionary(grammar, wake, quality, origin)
        val choice = AsrChooser.choose(f2, g2, quality)
        val heard = origin[choice.text]
        val now = System.currentTimeMillis()
        lastCorrection = when {
            heard != null -> Correction(choice.freeText, choice.text, now, dictionary = true, heard = heard)
            choice.corrected -> Correction(choice.freeText, choice.text, now)
            else -> null
        }
        if (heard != null && ctx != null) scope.launch {
            runCatching { AuditLogger.get(ctx).log("asr", "dictionary_applied", "how=" + dictHow + " heard=\"" + heard.take(120) + "\" text=\"" + choice.text.take(120) + "\"") }
        }
        if (ctx != null) scope.launch {
            runCatching {
                AuditLogger.get(ctx).log("asr", "choice", "engine=" + engine + " free=\"" + choice.freeText.take(160) + "\" grammar=\"" + choice.grammarText.take(160) + "\" chosen=" + choice.source)
            }
        }
        return choice
    }

    private val WHISPER_JUNK = Regex("[.,!?;«»\"“”()\\[\\]…]+")
    fun cleanWhisper(t: String): String = t.replace(WHISPER_JUNK, " ").replace(Regex("\\s+"), " ").trim()

    /** Whisper's one text first, then the Vosk free alternatives recorded alongside (fallback only). Journals the engine line. */
    fun resolveWhisper(run: WhisperEngine.Run, vosk: List<String>, audioMs: Long): AsrChooser.Choice {
        val w = cleanWhisper(run.text)
        val ctx = app
        if (ctx != null) scope.launch {
            runCatching {
                AuditLogger.get(ctx).log("asr", "engine", "engine=whisper ms=" + run.ms + " load_ms=" + run.loadMs + " audio_ms=" + audioMs +
                    (if (run.freedLlm) " llm_unloaded=1" else "") + " text=\"" + w.take(160) + "\"")
            }
        }
        return resolve(listOfNotNull(w.takeIf { it.isNotEmpty() }) + vosk, emptyList(), engine = "whisper")
    }

    fun whisperFailed(reason: String) {
        val ctx = app ?: return
        scope.launch { runCatching { AuditLogger.get(ctx).log("asr", "engine", "engine=whisper error=" + reason.take(80) + " fallback=vosk") } }
    }

    /** The grammar correction that belongs to this recognized text, if it is recent. */
    fun correctionFor(text: String): Correction? {
        val c = lastCorrection ?: return null
        if (System.currentTimeMillis() - c.at > 60_000) return null
        return if (c.chosen.trim().equals(text.trim(), ignoreCase = true)) c else null
    }
}
