package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.identity.AssistantNames
import kz.utebayev.offlineassistant.core.identity.WakePhrases
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.voice.PcmRing
import kz.utebayev.offlineassistant.core.voice.SpeakerVerifier
import kz.utebayev.offlineassistant.core.voice.VoiceText
import kz.utebayev.offlineassistant.core.voice.Voiceprint
import kz.utebayev.offlineassistant.core.voice.VoskJson
import kz.utebayev.offlineassistant.core.voice.WakeCommandFilter
import kz.utebayev.offlineassistant.core.voice.WakeCooldown
import kz.utebayev.offlineassistant.core.voice.WakeFilter
import kz.utebayev.offlineassistant.core.voice.WakeMute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp

class V18VoiceGuardTest {
    private val dos = AssistantNames.wakeWordsFor("Дос")
    private val names = WakePhrases.nameForms("Дос")

    // ---------- 1. two-word wake phrases ----------
    @Test fun twoWordPhrasesAreBuiltFromTheName() {
        val p = WakePhrases.twoWord("Дос")
        assertTrue(p.containsAll(listOf("ей дос", "сәлем дос", "тыңда дос", "hey дос")))
        val latin = WakePhrases.twoWord("Dos")
        assertTrue(latin.containsAll(listOf("ей dos", "hey dos", "ей дос", "сәлем дос")))
        val custom = WakePhrases.twoWord("Айгүл")
        assertTrue(custom.containsAll(listOf("ей айгүл", "сәлем айгүл", "тыңда айгүл")))
        assertTrue(WakePhrases.twoWord(null).isEmpty())
    }

    @Test fun grammarHasPhrasesAndBareName() {
        val g = WakePhrases.grammar("Дос", twoWordOnly = true)
        assertTrue("ей дос" in g && "дос" in g)
    }

    @Test fun displayedPhrasesFollowTheMode() {
        assertEquals(listOf("Ей, Дос", "Сәлем, Дос", "Тыңда, Дос", "Hey, Dos"), WakePhrases.display("Дос", true))
        assertEquals("Дос", WakePhrases.display("Дос", false).first())
    }

    @Test fun voiceTextStripsTwoWordWakePhrases() {
        assertEquals("оятқыш 7:30", VoiceText.normalize("ей дос оятқыш жеті отыз", dos))
        assertEquals("оятқыш 7:30", VoiceText.normalize("Сәлем, Дос, оятқыш 7:30", dos))
        assertEquals("сағат қанша", VoiceText.normalize("тыңда дос сағат қанша", dos))
        assertEquals("call mom", VoiceText.normalize("hey dos, call mom", AssistantNames.wakeWordsFor("Dos")))
        assertEquals("оятқыш 7:30", VoiceText.normalize("дос, оятқыш 7:30", dos)) // single word still stripped
        // «сәлем» alone is NOT stripped (it may be an SMS body)
        assertEquals("сәлем айгүл", VoiceText.normalize("сәлем айгүл", dos))
    }

    @Test fun bareWakePhraseIsBareName() {
        assertTrue(VoiceText.isBareName("ей, дос", dos))
        assertTrue(VoiceText.isBareName("Сәлем Дос!", dos))
        assertTrue(VoiceText.isBareName("дос", dos))
        assertFalse(VoiceText.isBareName("сәлем", dos))
        assertFalse(VoiceText.isBareName("ей дос оятқыш", dos))
    }

    // ---------- 2. strict Vosk filter ----------
    private fun w(word: String, conf: Double, s: Double, e: Double) = VoskJson.Word(word, conf, s, e)

    @Test fun voskWordArrayIsParsed() {
        val json = "{\n  \"result\" : [{\n      \"conf\" : 0.912345,\n      \"end\" : 1.230000,\n      \"start\" : 0.960000,\n      \"word\" : \"ей\"\n    }, {\n      \"conf\" : 1.000000,\n      \"end\" : 1.650000,\n      \"start\" : 1.230000,\n      \"word\" : \"дос\"\n    }],\n  \"text\" : \"ей дос\"\n}"
        val ws = VoskJson.words(json)
        assertEquals(2, ws.size)
        assertEquals("ей", ws[0].word); assertEquals(0.912345, ws[0].conf, 1e-6)
        assertEquals(1.23, ws[1].start, 1e-6); assertEquals(1.65, ws[1].end, 1e-6)
        assertTrue(VoskJson.words("{\"text\" : \"\"}").isEmpty())
    }

    @Test fun confidentTwoWordPhraseWakes() {
        val d = WakeFilter.evaluate(listOf(w("ей", 0.93, 1.0, 1.25), w("дос", 0.97, 1.25, 1.6)), names, twoWordOnly = true)
        assertTrue(d is WakeFilter.Decision.Hit)
        assertEquals("ей дос", (d as WakeFilter.Decision.Hit).phrase)
        assertEquals(1.0, d.startSec, 1e-9); assertEquals(1.6, d.endSec, 1e-9)
    }

    @Test fun bareNameNeedsTheCallWordByDefault() {
        val bare = listOf(w("дос", 0.99, 1.0, 1.3))
        assertEquals("bare_name", (WakeFilter.evaluate(bare, names, true) as WakeFilter.Decision.Reject).reason)
        assertTrue(WakeFilter.evaluate(bare, names, twoWordOnly = false) is WakeFilter.Decision.Hit)
    }

    @Test fun mumbledLookAlikeIsRejected() {
        val d = WakeFilter.evaluate(listOf(w("ей", 0.95, 1.0, 1.2), w("дос", 0.55, 1.2, 1.5)), names, true)
        assertEquals("low_conf", (d as WakeFilter.Decision.Reject).reason)
        val d2 = WakeFilter.evaluate(listOf(w("ей", 0.70, 1.0, 1.2), w("дос", 0.99, 1.2, 1.5)), names, true)
        assertTrue(d2 is WakeFilter.Decision.Reject)
    }

    @Test fun midSentenceAndLongConversationAreRejected() {
        val mid = listOf(w("[unk]", 1.0, 0.5, 0.8), w("ей", 0.95, 0.8, 1.0), w("дос", 0.95, 1.0, 1.3), w("[unk]", 1.0, 1.3, 1.7))
        assertEquals("mid_sentence", (WakeFilter.evaluate(mid, names, true) as WakeFilter.Decision.Reject).reason)
        val long = listOf("[unk]", "[unk]", "[unk]", "[unk]", "ей", "дос").mapIndexed { i, s -> w(s, 0.99, i * 0.3, i * 0.3 + 0.3) }
        assertEquals("long_utterance", (WakeFilter.evaluate(long, names, true) as WakeFilter.Decision.Reject).reason)
        val atEnd = listOf(w("[unk]", 1.0, 0.5, 0.8), w("ей", 0.95, 0.9, 1.1), w("дос", 0.95, 1.1, 1.4))
        assertTrue(WakeFilter.evaluate(atEnd, names, true) is WakeFilter.Decision.Hit)
        val atStart = listOf(w("сәлем", 0.9, 0.2, 0.6), w("дос", 0.9, 0.6, 0.9), w("[unk]", 1.0, 1.0, 1.4))
        assertTrue(WakeFilter.evaluate(atStart, names, true) is WakeFilter.Decision.Hit)
    }

    @Test fun ringBufferSlicesTheWakePhrase() {
        val ring = PcmRing(16000 * 3)
        val chunk = ShortArray(1600)
        for (i in 0 until 50) { java.util.Arrays.fill(chunk, i.toShort()); ring.write(chunk, chunk.size) } // 5 s, keeps the last 3 s
        assertEquals(80_000L, ring.total)
        val s = ring.slice(4.0, 4.5, padSec = 0.0)
        assertEquals(8000, s.size)
        assertEquals(40.toShort(), s[0]); assertEquals(44.toShort(), s.last())
        assertEquals(40_000, ring.slice(0.5, 0.8, padSec = 0.0).size) // too old -> last 2.5 s
    }

    @Test fun cooldownDebouncesWakeAttempts() {
        val c = WakeCooldown(2500)
        assertTrue(c.tryAcquire(10_000)); assertFalse(c.tryAcquire(11_000)); assertTrue(c.tryAcquire(12_600))
    }

    @Test fun backgroundChatterIsNotActionable() {
        val p = IntentParser()
        val parse: (String) -> Any? = { p.parse(it) }
        assertTrue(WakeCommandFilter.isActionable("оятқыш жеті отыз", dos, parse))
        assertTrue(WakeCommandFilter.isActionable("ей дос оятқыш жеті отыз", dos, parse))
        assertFalse(WakeCommandFilter.isActionable("иә ертең барамыз ғой әрине", dos, parse))
        assertFalse(WakeCommandFilter.isActionable("ей дос", dos, parse))
        assertFalse(WakeCommandFilter.isActionable("   ", dos, parse))
    }

    // ---------- 3. speaker verification ----------
    private val VOWELS = listOf(doubleArrayOf(730.0, 1090.0, 2440.0), doubleArrayOf(570.0, 840.0, 2410.0),
        doubleArrayOf(530.0, 1840.0, 2480.0), doubleArrayOf(270.0, 2290.0, 3010.0), doubleArrayOf(300.0, 870.0, 2240.0))

    /** Synthetic voiced speech: glottal pulses at f0 through 3 formant resonators (scaled by vocal-tract factor). */
    private fun voice(f0: Double, tract: Double, seed: Long, vowels: List<Int>, segSec: Double = 0.22): ShortArray {
        val rnd = java.util.Random(seed)
        val sr = 16000; val pad = (0.25 * sr).toInt(); val seg = (segSec * sr).toInt()
        val out = DoubleArray(pad * 2 + seg * vowels.size)
        val y1 = DoubleArray(3); val y2 = DoubleArray(3)
        var next = 0.0; var src = 0.0
        for ((vi, v) in vowels.withIndex()) {
            val fm = VOWELS[v]
            for (k in 0 until seg) {
                val n = pad + vi * seg + k
                val f = f0 * (1.0 + 0.04 * kotlin.math.sin(2 * PI * n / sr * 3.0))
                var x = 0.0
                if (n >= next) { x = 1.0; next = n + sr / f * (1.0 + 0.01 * rnd.nextGaussian()) }
                src = 0.9 * src + x
                var s = src
                for (j in 0 until 3) {
                    val fr = fm[j] * tract; val bw = 60.0 + 40.0 * j
                    val c = -exp(-2 * PI * bw / sr); val b = 2 * exp(-PI * bw / sr) * cos(2 * PI * fr / sr); val a = 1 - b - c
                    val yy = a * s + b * y1[j] + c * y2[j]; y2[j] = y1[j]; y1[j] = yy; s = yy
                }
                out[n] = s
            }
        }
        val peak = out.maxOf { kotlin.math.abs(it) }.coerceAtLeast(1e-9)
        return ShortArray(out.size) { (out[it] / peak * 11000 + rnd.nextGaussian() * 25).toInt().coerceIn(-32768, 32767).toShort() }
    }

    private fun owner(seed: Long, vowels: List<Int>) = voice(118.0, 1.0, seed, vowels)
    private fun other(seed: Long, vowels: List<Int>) = voice(205.0, 1.17, seed, vowels)
    private val phrases = listOf(listOf(2, 4), listOf(2, 0, 4), listOf(2, 4, 0, 1, 0), listOf(2, 4, 1, 3, 0))

    @Test fun silenceAndNoiseAreRejected() {
        val silence = ShortArray(16000)
        assertNull(SpeakerVerifier.features(silence))
        assertNull(SpeakerVerifier.embed(silence))
        assertEquals(SpeakerVerifier.Quality.TOO_QUIET, SpeakerVerifier.quality(silence))
        val rnd = java.util.Random(1)
        val hiss = ShortArray(16000) { (rnd.nextGaussian() * 40).toInt().toShort() }
        assertNull(SpeakerVerifier.embed(hiss))
    }

    @Test fun featuresAreFixedLengthAndNormalised() {
        val f = SpeakerVerifier.features(owner(1, listOf(0, 2, 4)))
        assertNotNull(f)
        assertTrue(f!!.voicedFrames >= SpeakerVerifier.MIN_VOICED_FRAMES)
        assertEquals(SpeakerVerifier.N_CEP, f.mfcc[0].size)
        assertTrue("pitch near 118 Hz", f.pitchHz.isNotEmpty() && f.pitchHz.sorted()[f.pitchHz.size / 2] in 100.0..140.0)
        val e = SpeakerVerifier.embedding(f)
        assertEquals(SpeakerVerifier.DIM, e.size)
        assertEquals(1.0, kotlin.math.sqrt(e.sumOf { it * it }), 1e-9)
        assertEquals(SpeakerVerifier.Quality.OK, SpeakerVerifier.quality(owner(1, listOf(0, 2, 4))))
    }

    @Test fun ownerScoresHigherThanAnotherVoice() {
        val vp = SpeakerVerifier.enroll(phrases.mapIndexed { i, p -> owner(10L + i, p) })
        assertNotNull(vp)
        val probeOwner = owner(99, listOf(2, 4))
        val probeOther = other(98, listOf(2, 4))
        val so = SpeakerVerifier.score(SpeakerVerifier.embed(probeOwner)!!, vp!!)
        val sx = SpeakerVerifier.score(SpeakerVerifier.embed(probeOther)!!, vp)
        println("owner=" + so + " other=" + sx + " self=" + vp.selfScore + " thrN=" + SpeakerVerifier.threshold(vp, SpeakerVerifier.Sensitivity.NORMAL))
        assertTrue("owner $so vs other $sx", so > sx + 0.1)
        assertTrue(SpeakerVerifier.verify(probeOwner, vp, SpeakerVerifier.Sensitivity.NORMAL).passed)
        assertTrue(SpeakerVerifier.verify(probeOwner, vp, SpeakerVerifier.Sensitivity.STRICT).passed)
        assertFalse(SpeakerVerifier.verify(probeOther, vp, SpeakerVerifier.Sensitivity.NORMAL).passed)
        assertFalse(SpeakerVerifier.verify(ShortArray(32000), vp).passed)
        // pitch-only and formant-only impostors are also below the owner
        val pitchOnly = SpeakerVerifier.score(SpeakerVerifier.embed(voice(205.0, 1.0, 97, listOf(2, 4)))!!, vp)
        val tractOnly = SpeakerVerifier.score(SpeakerVerifier.embed(voice(118.0, 1.17, 96, listOf(2, 4)))!!, vp)
        println("pitchOnly=" + pitchOnly + " tractOnly=" + tractOnly)
        assertTrue(so > pitchOnly && so > tractOnly)
    }

    @Test fun enrollmentNeedsTwoUsableSamplesAndRoundTrips() {
        assertNull(SpeakerVerifier.enroll(listOf(owner(1, listOf(0, 2)), ShortArray(16000))))
        val vp = SpeakerVerifier.enroll(phrases.mapIndexed { i, p -> owner(20L + i, p) })!!
        assertEquals(4, vp.templates.size)
        val back = Voiceprint.decode(vp.encode())!!
        assertEquals(vp.selfScore, back.selfScore, 1e-4)
        assertEquals(vp.templates[2][5], back.templates[2][5], 1e-5)
        assertNull(Voiceprint.decode("garbage"))
        assertTrue(SpeakerVerifier.threshold(vp, SpeakerVerifier.Sensitivity.STRICT) >= SpeakerVerifier.threshold(vp, SpeakerVerifier.Sensitivity.NORMAL))
    }

    // ---------- 4. 1-hour mute ----------
    @Test fun muteUntilTimestamp() {
        val now = 1_000_000L
        val until = WakeMute.until(now)
        assertEquals(now + 3_600_000L, until)
        assertTrue(WakeMute.isMuted(until, now + 59 * 60_000L))
        assertFalse(WakeMute.isMuted(until, until))
        assertFalse(WakeMute.isMuted(0L, now))
        assertEquals(60_000L, WakeMute.remainingMs(until, until - 60_000L))
        assertEquals(0L, WakeMute.remainingMs(until, until + 1))
        val utc5 = java.util.TimeZone.getTimeZone("GMT+05:00")
        assertEquals("17:30", WakeMute.clock(12L * 3_600_000L + 30 * 60_000L, utc5))
    }
}
