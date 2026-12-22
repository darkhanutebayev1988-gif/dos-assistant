package kz.utebayev.offlineassistant.core.voice

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kz.utebayev.offlineassistant.core.android.CoreSettings
import kz.utebayev.offlineassistant.core.llm.LlmEngine
import kz.utebayev.offlineassistant.core.llm.LlmModelStore
import kz.utebayev.offlineassistant.core.llm.NativeLlm
import kz.utebayev.offlineassistant.ipc.IpcContract
import org.vosk.Recognizer
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** JNI bridge to whisper.cpp (libdoswhisper.so, linked to the same ggml as libdosllm, which is loaded first). */
object NativeWhisper {
    @Volatile private var state = 0

    fun ensure(nativeLibDir: String): Boolean {
        if (state != 0) return state == 1
        synchronized(this) {
            if (state != 0) return state == 1
            state = try {
                // dosllm loads ggml and registers the CPU backend variants once per process; whisper reuses them.
                if (!NativeLlm.ensure(nativeLibDir)) -1 else { System.loadLibrary("doswhisper"); 1 }
            } catch (_: Throwable) { -1 }
        }
        return state == 1
    }

    @JvmStatic external fun nativeLoad(modelPath: String): Long
    @JvmStatic external fun nativeTranscribe(handle: Long, pcm: FloatArray, lang: String, prompt: String, threads: Int): String
    @JvmStatic external fun nativeFree(handle: Long)
}

/** The pinned Whisper model in core's private storage (filesDir/whisper), installed only after the SHA-256 check. */
class WhisperModelStore(private val ctx: Context) {
    private val dir get() = File(ctx.filesDir, "whisper").also { it.mkdirs() }
    val file: File get() = File(dir, IpcContract.WHISPER_FILE)
    private val marker get() = File(dir, ".verified")

    fun isInstalled(): Boolean = file.isFile && file.length() == IpcContract.WHISPER_BYTES &&
        marker.isFile && marker.readText().trim() == IpcContract.WHISPER_SHA256

    fun importFromGateway(progress: (Long) -> Unit) {
        val uri = Uri.parse("content://" + IpcContract.MODELS_AUTHORITY + "/" + IpcContract.WHISPER_ID)
        install(ctx.contentResolver.openInputStream(uri) ?: throw ModelRejected("no_stream"), progress)
    }

    fun importFromFile(uri: Uri, progress: (Long) -> Unit) =
        install(ctx.contentResolver.openInputStream(uri) ?: throw ModelRejected("no_stream"), progress)

    fun install(input: java.io.InputStream, progress: (Long) -> Unit) {
        val tmp = File(dir, "incoming.part")
        try {
            val sha = LlmModelStore.copyHashing(input, tmp, IpcContract.WHISPER_BYTES, progress)
            if (sha != IpcContract.WHISPER_SHA256 || tmp.length() != IpcContract.WHISPER_BYTES) throw ModelRejected("sha_mismatch")
            WhisperEngine.release()
            marker.delete(); file.delete()
            if (!tmp.renameTo(file)) throw ModelRejected("rename_failed")
            marker.writeText(sha)
        } finally { tmp.delete() }
    }

    fun delete() { WhisperEngine.release(); marker.delete(); file.delete() }
}

/**
 * Loaded on demand, unloaded after [IDLE_MS] without use. If RAM is tight, the LLM is released before Whisper loads
 * (and Whisper before the LLM loads, see [releaseIfTight]), so both are never resident on a small phone.
 */
object WhisperEngine {
    data class Run(val text: String, val ms: Long, val loadMs: Long, val freedLlm: Boolean)

    const val IDLE_MS = 120_000L
    private var handle = 0L
    private var lastUse = 0L
    private val lock = Any()
    private val idle = Executors.newSingleThreadScheduledExecutor()

    fun isSupported(ctx: Context): Boolean = NativeWhisper.ensure(ctx.applicationInfo.nativeLibraryDir)
    fun isLoaded(): Boolean = synchronized(lock) { handle != 0L }

    fun ramTight(ctx: Context): Boolean = runCatching {
        val mi = ActivityManager.MemoryInfo()
        ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        mi.lowMemory || mi.availMem < 900L * 1024 * 1024 || mi.totalMem < 6L * 1024 * 1024 * 1024
    }.getOrDefault(true)

    /** Called before the LLM loads. */
    fun releaseIfTight(ctx: Context) { if (isLoaded() && ramTight(ctx)) release() }

    /** Blocking; off the main thread. Returns true if the LLM was released to make room. */
    fun load(ctx: Context, model: File): Boolean = synchronized(lock) {
        if (handle != 0L) return false
        check(isSupported(ctx)) { "unsupported_cpu" }
        var freed = false
        if (LlmEngine.isLoaded() && !LlmEngine.isBusy() && ramTight(ctx)) { LlmEngine.release(); freed = true }
        handle = NativeWhisper.nativeLoad(model.absolutePath)
        lastUse = SystemClock.elapsedRealtime()
        scheduleIdle()
        freed
    }

    fun transcribe(ctx: Context, model: File, pcm: FloatArray, lang: String, prompt: String): Run {
        val t0 = SystemClock.elapsedRealtime()
        val freed = load(ctx, model)
        val t1 = SystemClock.elapsedRealtime()
        return synchronized(lock) {
            check(handle != 0L) { "not_loaded" }
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            val text = NativeWhisper.nativeTranscribe(handle, pcm, lang, prompt, threads)
            lastUse = SystemClock.elapsedRealtime()
            scheduleIdle()
            Run(text, lastUse - t1, t1 - t0, freed)
        }
    }

    private fun scheduleIdle() {
        idle.schedule({
            synchronized(lock) { if (handle != 0L && SystemClock.elapsedRealtime() - lastUse >= IDLE_MS - 500) { runCatching { NativeWhisper.nativeFree(handle) }; handle = 0L } }
        }, IDLE_MS, TimeUnit.MILLISECONDS)
    }

    fun release() = synchronized(lock) { if (handle != 0L) { runCatching { NativeWhisper.nativeFree(handle) }; handle = 0L } }
}

/** Which recognizer a command uses. The wake word always stays on Vosk. */
object SpeechEngines {
    const val VOSK = "vosk"; const val WHISPER = "whisper"; const val AUTO = "auto"

    /** Pure rule: Whisper when chosen (or Auto) AND installed AND supported AND the model covers the language; else Vosk. */
    fun pick(mode: String, whisperInstalled: Boolean, supported: Boolean, lang: String): String =
        if (mode != VOSK && whisperInstalled && supported && lang in IpcContract.WHISPER_LANGS) WHISPER else VOSK

    fun current(ctx: Context): String {
        val s = CoreSettings(ctx)
        val store = WhisperModelStore(ctx)
        return pick(s.asrEngine, store.isInstalled(), runCatching { WhisperEngine.isSupported(ctx) }.getOrDefault(false), s.voiceLang)
    }

    /** [voskPath]: the installed Vosk model (partials + fallback). */
    fun create(ctx: Context, voskPath: File): OfflineSpeechInput =
        if (current(ctx) == WHISPER) WhisperSpeechInput(ctx.applicationContext, voskPath, WhisperModelStore(ctx).file, CoreSettings(ctx).voiceLang)
        else VoskSpeechInput(voskPath)
}

/** Energy voice-activity detection on 100 ms chunks (pure; unit-tested). */
class EnergyVad {
    private var noise = -1.0
    fun isSpeech(buf: ShortArray, n: Int): Boolean {
        if (n <= 0) return false
        var sum = 0.0
        for (k in 0 until n) { val v = buf[k].toDouble(); sum += v * v }
        val rms = kotlin.math.sqrt(sum / n)
        if (noise < 0) noise = rms
        val speech = rms > maxOf(noise * 3.0, 350.0)
        if (!speech) noise = noise * 0.95 + rms * 0.05
        return speech
    }
}

/**
 * v16 offline Whisper for one command: records with VAD (the same 1.8 s silence end as Vosk; Vosk, when installed, runs
 * alongside for live partial text and as a fallback), then transcribes ONCE. The result goes through the same chooser:
 * correction dictionary, then the rule parser. All audio stays on the phone.
 */
class WhisperSpeechInput(
    private val ctx: Context,
    private val voskPath: File?,
    private val model: File,
    private val lang: String,
) : OfflineSpeechInput {
    override val isAvailable: Boolean get() = model.isFile
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var generation = 0

    @SuppressLint("MissingPermission")
    override fun listenOnce(onPartial: (String) -> Unit, onFinal: (String) -> Unit, onError: (String) -> Unit) {
        stop()
        val gen = generation
        // Load the model while the owner speaks (first use after idle).
        warm.execute { runCatching { WhisperEngine.load(ctx, model) } }
        VoskSpeechInput.loader.execute {
            var free: Recognizer? = null
            var ar: AudioRecord? = null
            try {
                free = runCatching { voskPath?.takeIf { it.isDirectory }?.let { Recognizer(VoskModels.get(it), VoskSpeechInput.SAMPLE_RATE).also { r -> r.setMaxAlternatives(3) } } }.getOrNull()
                if (gen != generation) return@execute
                val rate = VoskSpeechInput.SAMPLE_RATE.toInt()
                val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, 8000) * 2)
                ar = rec
                if (rec.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("mic_unavailable")
                rec.startRecording()
                val vad = EnergyVad()
                val maxSamples = (rate * VoskSpeechInput.MAX_MS / 1000).toInt()
                val pcm = ShortArray(maxSamples)
                var len = 0
                var lastSpeechAt = 0
                val freeSegs = ArrayList<List<String>>()
                val buf = ShortArray(1600)
                val start = SystemClock.elapsedRealtime()
                var lastActivity = start
                var heard = false
                var lastPartial = ""
                while (gen == generation) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n < 0) throw IllegalStateException("mic_read_" + n)
                    if (n == 0) continue
                    val now = SystemClock.elapsedRealtime()
                    val take = minOf(n, maxSamples - len)
                    if (take > 0) { System.arraycopy(buf, 0, pcm, len, take); len += take }
                    if (vad.isSpeech(buf, n)) { lastActivity = now; heard = true; lastSpeechAt = len }
                    free?.let { f ->
                        if (f.acceptWaveForm(buf, n)) {
                            val alts = VoskJson.alternatives(f.result)
                            if (alts.isNotEmpty()) { freeSegs += alts; lastActivity = now; heard = true; lastSpeechAt = len }
                            lastPartial = ""
                        } else {
                            val p = VoskJson.partial(f.partialResult)
                            if (p.isNotEmpty() && p != lastPartial) {
                                lastPartial = p; lastActivity = now; heard = true; lastSpeechAt = len
                                val shown = (freeSegs.map { it[0] } + p).joinToString(" ")
                                main.post { if (gen == generation) onPartial(shown) }
                            }
                        }
                    }
                    if (heard && now - lastActivity > VoskSpeechInput.SILENCE_MS) break
                    if (!heard && now - start > VoskSpeechInput.NO_SPEECH_MS) break
                    if (len >= maxSamples) break
                }
                runCatching { rec.stop() }
                if (gen != generation) return@execute
                free?.let { f -> val ff = VoskJson.alternatives(f.finalResult); if (ff.isNotEmpty()) freeSegs += ff }
                val voskCands = AsrChooser.candidates(freeSegs)
                if (!heard) { main.post { if (gen == generation) onFinal("") }; return@execute }
                // Trailing silence makes Whisper invent words: keep 0.4 s after the last speech.
                val end = minOf(len, lastSpeechAt + rate * 4 / 10)
                val f = FloatArray(maxOf(end, rate)) // at least 1 s
                for (k in 0 until end) f[k] = pcm[k] / 32768f
                main.post { if (gen == generation) onPartial(lastPartial.ifEmpty { freeSegs.joinToString(" ") { it[0] } } + " …") }
                val text = try {
                    val run = WhisperEngine.transcribe(ctx, model, f, lang, WHISPER_PROMPT /* empty: the command prompt made the Kazakh model hallucinate (host test) */)
                    AsrPipeline.resolveWhisper(run, voskCands, end * 1000L / rate).text
                } catch (t: Throwable) {
                    AsrPipeline.whisperFailed(t.message ?: t.javaClass.simpleName)
                    AsrPipeline.resolve(voskCands, emptyList()).text
                }
                if (gen != generation) return@execute
                main.post { if (gen == generation) onFinal(text) }
            } catch (t: Throwable) {
                main.post { if (gen == generation) onError(t.message ?: t.javaClass.simpleName) }
            } finally {
                runCatching { ar?.release() }
                runCatching { free?.close() }
            }
        }
    }

    override fun stop() { generation++ }

    companion object {
        const val WHISPER_PROMPT = ""
        private val warm = Executors.newSingleThreadExecutor() }
}
