package kz.utebayev.offlineassistant.core.voice

import android.media.AudioManager
import android.media.ToneGenerator

/** Short "I'm listening" beep. Listening starts only after it has finished, so it is not recorded. */
object Beep {
    const val AFTER_BEEP_MS = 350L
    fun play() {
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ tg.release() }, 400)
        }
    }
}
