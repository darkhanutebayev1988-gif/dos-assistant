package kz.utebayev.offlineassistant.core.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.File

/**
 * v18: the owner's voiceprint (embeddings only, never audio) in the app's private no-backup storage.
 * Nothing leaves the phone: core has no INTERNET permission.
 */
class VoiceprintStore(context: Context) {
    private val file = File(context.applicationContext.noBackupFilesDir, "owner_voiceprint.txt")

    fun load(): Voiceprint? = runCatching { if (file.isFile) Voiceprint.decode(file.readText()) else null }.getOrNull()
    fun isEnrolled(): Boolean = load() != null
    fun save(vp: Voiceprint) { val tmp = File(file.parentFile, file.name + ".tmp"); tmp.writeText(vp.encode()); tmp.renameTo(file) }
    fun delete() { runCatching { file.delete() } }
}

/** v18: records one short phrase (enrollment / voice test) from the microphone, 16 kHz mono, stopping after silence. */
object PcmRecorder {
    const val MAX_MS = 5000L
    const val SILENCE_END_MS = 900L

    @SuppressLint("MissingPermission")
    fun record(maxMs: Long = MAX_MS, isCancelled: () -> Boolean = { false }): ShortArray {
        val sr = SpeakerVerifier.SAMPLE_RATE
        val minBuf = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, sr, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, 8000) * 2)
        try {
            if (rec.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("mic_unavailable")
            val out = ShortArray((sr * maxMs / 1000).toInt())
            var len = 0
            val buf = ShortArray(1600)
            val vad = EnergyVad()
            var heard = false; var lastSpeech = 0
            rec.startRecording()
            while (len < out.size && !isCancelled()) {
                val n = rec.read(buf, 0, minOf(buf.size, out.size - len))
                if (n < 0) throw IllegalStateException("mic_read_" + n)
                if (n == 0) continue
                System.arraycopy(buf, 0, out, len, n); len += n
                if (vad.isSpeech(buf, n)) { heard = true; lastSpeech = len }
                if (heard && (len - lastSpeech) > sr * SILENCE_END_MS / 1000) break
            }
            runCatching { rec.stop() }
            return out.copyOf(len)
        } finally { runCatching { rec.release() } }
    }
}
