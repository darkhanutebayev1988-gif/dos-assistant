package kz.utebayev.offlineassistant.core.voice

import kz.utebayev.offlineassistant.core.identity.WakePhrases

/**
 * v18 strict wake filter (pure, unit-tested). Input: the word list of ONE Vosk grammar-recognizer result
 * (setWords(true): word + confidence + times). A hit needs:
 *  - the name, preceded by a call word («ей», «сәлем», «тыңда», «hey» …) when [twoWordOnly] is on;
 *  - every wake word at or above [minConf] (mumbled look-alikes such as «бос», «қос», «достар» score lower);
 *  - the phrase standalone, or at the very start / very end of a SHORT utterance (never buried mid-sentence);
 *  - a plausible duration (a cough or a clipped syllable is too short, a drawn-out word inside speech too long).
 */
object WakeFilter {
    const val MIN_CONF_DEFAULT = 0.80
    /** Words in the whole utterance (wake words + [unk] chatter) above which it counts as a conversation, not a call. */
    const val MAX_UTTERANCE_WORDS = 5
    const val MIN_NAME_SEC = 0.12
    const val MAX_PHRASE_SEC = 2.2

    sealed interface Decision {
        /** Wake phrase found; [startSec]..[endSec] locate it in the recognizer's stream (for owner-voice check). */
        data class Hit(val phrase: String, val conf: Double, val startSec: Double, val endSec: Double) : Decision
        data class Reject(val reason: String) : Decision
    }

    fun evaluate(
        words: List<VoskJson.Word>,
        names: List<String>,
        twoWordOnly: Boolean,
        minConf: Double = MIN_CONF_DEFAULT,
    ): Decision {
        val ws = words.filter { it.word.isNotBlank() }
        if (ws.isEmpty()) return Decision.Reject("empty")
        val forms = names.map { it.lowercase() }.toSet()
        if (forms.isEmpty()) return Decision.Reject("no_name")
        val nameIdx = ws.indices.filter { ws[it].word.lowercase() in forms }
        if (nameIdx.isEmpty()) return Decision.Reject("no_name")
        if (ws.size > MAX_UTTERANCE_WORDS) return Decision.Reject("long_utterance")
        var best: Decision.Reject = Decision.Reject("not_phrase")
        for (i in nameIdx) {
            val hasPrefix = i >= 1 && WakePhrases.isPrefix(ws[i - 1].word)
            val first = if (hasPrefix) i - 1 else i
            if (twoWordOnly && !hasPrefix) { best = Decision.Reject("bare_name"); continue }
            val phrase = ws.subList(first, i + 1)
            val conf = phrase.minOf { it.conf }
            if (conf < minConf) { best = Decision.Reject("low_conf"); continue }
            val atStart = first == 0
            val atEnd = i == ws.lastIndex
            if (!atStart && !atEnd) { best = Decision.Reject("mid_sentence"); continue }
            val nameDur = ws[i].end - ws[i].start
            val dur = phrase.last().end - phrase.first().start
            if (ws[i].end > 0 && (nameDur < MIN_NAME_SEC || dur > MAX_PHRASE_SEC)) { best = Decision.Reject("duration"); continue }
            return Decision.Hit(phrase.joinToString(" ") { it.word.lowercase() }, conf, phrase.first().start, phrase.last().end)
        }
        return best
    }
}

/** Debounce between wake attempts (accepted or rejected), so one noisy moment cannot fire several times. */
class WakeCooldown(private val cooldownMs: Long = DEFAULT_MS) {
    private var last = Long.MIN_VALUE / 2
    @Synchronized fun tryAcquire(nowMs: Long): Boolean {
        if (nowMs - last < cooldownMs) return false
        last = nowMs; return true
    }
    companion object { const val DEFAULT_MS = 2500L }
}

/** v18 «1 сағат үнсіз»: pure timestamp logic for the temporary mute. */
object WakeMute {
    const val HOUR_MS = 60L * 60L * 1000L
    fun until(nowMs: Long, durationMs: Long = HOUR_MS): Long = nowMs + durationMs
    fun isMuted(untilMs: Long, nowMs: Long): Boolean = untilMs > nowMs
    /** ms left until listening resumes (0 when not muted). */
    fun remainingMs(untilMs: Long, nowMs: Long): Long = if (untilMs > nowMs) untilMs - nowMs else 0L
    /** "HH:mm" in the phone's time zone. */
    fun clock(untilMs: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        val c = java.util.Calendar.getInstance(zone).apply { timeInMillis = untilMs }
        return String.format(java.util.Locale.US, "%02d:%02d", c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
    }
}

/**
 * v18: after a BACKGROUND wake word, only a real command may reach the app. Casual chatter, unknown text or a bare
 * «Дос» is dropped silently (no reply, no error, never the online AI). Manual mic presses are not filtered.
 */
object WakeCommandFilter {
    fun isActionable(raw: String, wakeWords: List<String>, parse: (String) -> Any?): Boolean {
        val t = raw.trim()
        if (t.isEmpty()) return false
        if (VoiceText.isBareName(t, wakeWords)) return false
        val n = VoiceText.normalize(t, wakeWords).trim()
        if (n.isEmpty()) return false
        return runCatching { parse(n) }.getOrNull() != null
    }
}

/**
 * Rolling buffer of the last [capacity] PCM samples, addressed by the absolute sample index since the recognizer
 * started (Vosk word times are seconds on that same clock). Pure, unit-tested.
 */
class PcmRing(val capacity: Int, private val sampleRate: Int = 16000) {
    private val data = ShortArray(capacity)
    /** Samples written in total. */
    var total = 0L; private set

    fun write(buf: ShortArray, n: Int) {
        for (k in 0 until n) data[((total + k) % capacity).toInt()] = buf[k]
        total += n
    }

    fun range(fromAbs: Long, toAbs: Long): ShortArray {
        val lo = maxOf(fromAbs, total - capacity, 0L); val hi = minOf(toAbs, total)
        if (hi <= lo) return ShortArray(0)
        return ShortArray((hi - lo).toInt()) { data[((lo + it) % capacity).toInt()] }
    }

    /** Audio of [startSec]..[endSec] padded by [padSec]; the last 2.5 s if the times are unusable. */
    fun slice(startSec: Double, endSec: Double, padSec: Double = 0.25): ShortArray {
        val from = ((startSec - padSec) * sampleRate).toLong(); val to = ((endSec + padSec) * sampleRate).toLong()
        val r = if (endSec > startSec && endSec > 0) range(from, to) else ShortArray(0)
        return if (r.size >= sampleRate / 4) r else range(total - (sampleRate * 5 / 2), total)
    }
}
