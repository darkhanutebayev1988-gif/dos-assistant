package kz.utebayev.offlineassistant.core.voice

/**
 * Process-wide coordination so TTS and the microphone are NEVER active together (echo bug: Vosk transcribed Dos's
 * own voice). Every TtsSpeaker registers here; every listener sets micActive and waits for quietWaitMs().
 */
object SpeechActivity {
    const val POST_TTS_DELAY_MS = 700L
    const val ECHO_WINDOW_MS = 20_000L
    @Volatile var micActive: Boolean = false
    @Volatile private var pending = 0
    @Volatile var lastEndMs: Long = 0L; private set
    private val recent = ArrayDeque<Pair<Long, String>>()
    private val speakers = java.util.Collections.newSetFromMap(java.util.WeakHashMap<SpeechOutput, Boolean>())

    val isSpeaking: Boolean get() = pending > 0

    @Synchronized fun register(s: SpeechOutput) { speakers += s }
    @Synchronized fun queued(text: String, now: Long = System.currentTimeMillis()) {
        pending++
        recent.addLast(now to text)
        while (recent.size > 10) recent.removeFirst()
    }
    @Synchronized fun finished(now: Long = System.currentTimeMillis()) {
        if (pending > 0) pending--
        lastEndMs = now
    }
    @Synchronized fun allStopped(now: Long = System.currentTimeMillis()) { pending = 0; lastEndMs = now }

    /** Stops every TTS voice in this process (mic tap, wake word, assistant button). */
    fun stopAllSpeech() {
        val list = synchronized(this) { speakers.toList() }
        list.forEach { runCatching { it.stop() } }
        allStopped()
    }

    /** How long a listener must still wait so the end of Dos's own speech is not recorded. */
    fun quietWaitMs(now: Long = System.currentTimeMillis()): Long =
        if (isSpeaking) POST_TTS_DELAY_MS else maxOf(0L, lastEndMs + POST_TTS_DELAY_MS - now)

    @Synchronized fun recentlySpoken(now: Long = System.currentTimeMillis()): List<String> =
        recent.filter { now - it.first <= ECHO_WINDOW_MS || isSpeaking }.map { it.second }
}

/** Pure (unit-tested): is a recognized utterance most likely Dos's own TTS picked up by the mic? */
object EchoFilter {
    private fun tokens(s: String): List<String> =
        s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 }

    fun isEcho(heard: String, spoken: List<String>): Boolean {
        val h = tokens(heard)
        if (h.size < 4 || spoken.isEmpty()) return false // short owner commands are never dropped
        val s = spoken.flatMap { tokens(it) }.toSet()
        val hit = h.count { it in s }
        return hit.toDouble() / h.size >= 0.75
    }
}
