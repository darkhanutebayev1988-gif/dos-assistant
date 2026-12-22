package kz.utebayev.offlineassistant.core.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.util.concurrent.Executors

/** Shared loaded Vosk model (one at a time; loading a 50 MB model takes a few seconds). */
object VoskModels {
    private var loadedPath: String? = null
    private var model: Model? = null
    private val lock = Any()

    fun get(path: File): Model = synchronized(lock) {
        if (loadedPath == path.absolutePath && model != null) return model!!
        model?.close()
        model = null; loadedPath = null
        val m = Model(path.absolutePath)
        model = m; loadedPath = path.absolutePath
        m
    }
    fun release() = synchronized(lock) { model?.close(); model = null; loadedPath = null }
}

/**
 * One-utterance offline recognition. All audio stays on the phone; Vosk has no network code.
 *
 * v14: one microphone loop feeds TWO recognizers at once (free + vocabulary-limited grammar). Pauses inside a sentence do not end
 * the utterance: segments are joined, and listening ends after [SILENCE_MS] without new speech. The two texts are then chosen
 * between by AsrPipeline (rule parser), and the caller gets ONE final text.
 */
class VoskSpeechInput(private val modelPath: File) : OfflineSpeechInput {
    override val isAvailable: Boolean get() = modelPath.isDirectory
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var generation = 0

    @SuppressLint("MissingPermission")
    override fun listenOnce(onPartial: (String) -> Unit, onFinal: (String) -> Unit, onError: (String) -> Unit) {
        stop()
        val gen = generation
        loader.execute {
            var free: Recognizer? = null
            var gram: Recognizer? = null
            var ar: AudioRecord? = null
            try {
                val model = VoskModels.get(modelPath)
                free = Recognizer(model, SAMPLE_RATE).also { it.setMaxAlternatives(3) }
                gram = runCatching {
                    AsrPipeline.vocabularyJson(modelPath)?.let { j -> Recognizer(model, SAMPLE_RATE, j).also { it.setMaxAlternatives(3) } }
                }.getOrNull()
                if (gen != generation) return@execute
                val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE.toInt(), AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE.toInt(), AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, 8000) * 2)
                ar = rec
                if (rec.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("mic_unavailable")
                rec.startRecording()
                val freeSegs = ArrayList<List<String>>()
                val gramSegs = ArrayList<List<String>>()
                val buf = ShortArray(1600) // 100 ms
                val start = SystemClock.elapsedRealtime()
                var lastActivity = start
                var heard = false
                var lastPartial = ""
                while (gen == generation) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n < 0) throw IllegalStateException("mic_read_" + n)
                    if (n == 0) continue
                    val now = SystemClock.elapsedRealtime()
                    if (free.acceptWaveForm(buf, n)) {
                        val alts = VoskJson.alternatives(free.result)
                        if (alts.isNotEmpty()) { freeSegs += alts; lastActivity = now; heard = true }
                        lastPartial = ""
                    } else {
                        val p = VoskJson.partial(free.partialResult)
                        if (p.isNotEmpty() && p != lastPartial) {
                            lastPartial = p; lastActivity = now; heard = true
                            val shown = (freeSegs.map { it[0] } + p).joinToString(" ")
                            main.post { if (gen == generation) onPartial(shown) }
                        }
                    }
                    gram?.let { g ->
                        if (g.acceptWaveForm(buf, n)) { val alts = VoskJson.alternatives(g.result); if (alts.isNotEmpty()) gramSegs += alts }
                    }
                    if (heard && now - lastActivity > SILENCE_MS) break
                    if (!heard && now - start > NO_SPEECH_MS) break
                    if (now - start > MAX_MS) break
                }
                runCatching { rec.stop() }
                if (gen != generation) return@execute
                // flush what is still buffered inside both recognizers
                val ff = VoskJson.alternatives(free.finalResult); if (ff.isNotEmpty()) freeSegs += ff
                gram?.let { g -> val gf = VoskJson.alternatives(g.finalResult); if (gf.isNotEmpty()) gramSegs += gf }
                val choice = AsrPipeline.resolve(AsrChooser.candidates(freeSegs), AsrChooser.candidates(gramSegs))
                main.post { if (gen == generation) onFinal(choice.text) }
            } catch (t: Throwable) {
                main.post { if (gen == generation) onError(t.message ?: t.javaClass.simpleName) }
            } finally {
                runCatching { ar?.release() }
                runCatching { free?.close() }
                runCatching { gram?.close() }
            }
        }
    }

    override fun stop() { generation++ }

    companion object {
        val loader = Executors.newSingleThreadExecutor()
        const val SAMPLE_RATE = 16000f
        /** End of speech: this long without new words (pauses inside a sentence are shorter). */
        const val SILENCE_MS = 1800L
        const val NO_SPEECH_MS = 8000L
        const val MAX_MS = 25_000L
    }
}
