package kz.utebayev.offlineassistant.core.voice

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * v18 «Тек иесінің дауысы»: 100 % offline speaker verification in pure Kotlin (no network, no native code, no model file).
 *
 * 16 kHz 16-bit mono PCM -> pre-emphasis -> 25 ms Hamming frames, 10 ms hop -> energy VAD (voiced frames only)
 * -> 512-FFT power spectrum -> 26 mel filters (80–7600 Hz) -> log -> DCT -> MFCC c1..c19 + deltas, plus pitch (F0).
 * Embedding = [mean MFCC | log-std MFCC (centred) | log-std delta (centred) | pitch], each block L2-normalised and
 * weighted, the whole vector L2-normalised. Comparison = cosine similarity against the owner's enrolled centroid.
 * The threshold adapts to how consistent the owner's own enrollment was (and is never below a floor).
 */
object SpeakerVerifier {
    const val SAMPLE_RATE = 16000
    const val FRAME = 400
    const val HOP = 160
    private const val NFFT = 512
    const val N_MEL = 26
    const val F_MIN = 80.0
    const val F_MAX = 7600.0
    const val N_CEP = 19 // c1..c19 (c0 = loudness is dropped)
    /** 0.3 s of voiced speech at least. */
    const val MIN_VOICED_FRAMES = 30
    private const val PRE_EMPHASIS = 0.97
    /** Absolute VAD floor: frame RMS below ~120 (of 32768) is silence whatever the noise estimate says. */
    private const val ABS_FLOOR_DB = 41.6
    const val DIM = N_CEP * 3 + 2

    enum class Sensitivity { NORMAL, STRICT }

    enum class Quality { OK, TOO_SHORT, TOO_QUIET, TOO_LOUD, NOISY }

    class Features(val mfcc: Array<DoubleArray>, val delta: Array<DoubleArray>, val pitchHz: DoubleArray,
                   val voicedFrames: Int, val totalFrames: Int, val voicedDb: Double, val noiseDb: Double)

    data class Result(val score: Double, val threshold: Double, val passed: Boolean, val reason: String)

    // ---------- precomputed tables ----------
    private val hamming = DoubleArray(FRAME) { 0.54 - 0.46 * cos(2 * PI * it / (FRAME - 1)) }
    private fun mel(f: Double) = 2595.0 * log10(1.0 + f / 700.0)
    private fun imel(m: Double) = 700.0 * (10.0.pow(m / 2595.0) - 1.0)
    private val melBank: Array<DoubleArray> = run {
        val nb = NFFT / 2 + 1
        val lo = mel(F_MIN); val hi = mel(F_MAX)
        val pts = DoubleArray(N_MEL + 2) { imel(lo + (hi - lo) * it / (N_MEL + 1)) * NFFT / SAMPLE_RATE } // in (fractional) bins
        Array(N_MEL) { m ->
            DoubleArray(nb) { k ->
                val l = pts[m]; val c = pts[m + 1]; val r = pts[m + 2]
                when { k < l || k > r -> 0.0; k <= c -> (k - l) / max(c - l, 1e-9); else -> (r - k) / max(r - c, 1e-9) }
            }
        }
    }
    private val dct: Array<DoubleArray> = Array(N_CEP + 1) { k -> DoubleArray(N_MEL) { m -> cos(PI * k * (m + 0.5) / N_MEL) } }

    // ---------- FFT (radix-2, in place) ----------
    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang); val wi = kotlin.math.sin(ang)
            var i = 0
            while (i < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) {
                    val ar = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val ai = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k + len / 2] = re[i + k] - ar; im[i + k + len / 2] = im[i + k] - ai
                    re[i + k] += ar; im[i + k] += ai
                    val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }

    private fun frameDb(x: ShortArray, off: Int): Double {
        var s = 0.0
        for (k in 0 until FRAME) { val v = x[off + k].toDouble(); s += v * v }
        return 10.0 * log10(s / FRAME + 1e-9)
    }

    private fun percentile(a: DoubleArray, p: Double): Double {
        if (a.isEmpty()) return 0.0
        val s = a.sortedArray(); return s[min(s.lastIndex, max(0, (p * s.lastIndex).toInt()))]
    }

    /** Energy VAD: which frames are voiced speech (above the noise floor and the absolute floor). */
    fun voicedMask(pcm: ShortArray, len: Int = pcm.size): BooleanArray {
        val n = if (len < FRAME) 0 else 1 + (len - FRAME) / HOP
        val db = DoubleArray(n) { frameDb(pcm, it * HOP) }
        if (n == 0) return BooleanArray(0)
        val noise = percentile(db, 0.10)
        val peak = db.max()
        val thr = maxOf(ABS_FLOOR_DB, noise + 8.0, peak - 40.0)
        return BooleanArray(n) { db[it] > thr }
    }

    /** F0 of one frame by normalised autocorrelation (60–400 Hz), or 0 if unvoiced. */
    private fun pitch(x: DoubleArray): Double {
        val minLag = SAMPLE_RATE / 400; val maxLag = min(SAMPLE_RATE / 60, x.size - 40)
        var e0 = 0.0; for (v in x) e0 += v * v
        if (e0 <= 1e-6) return 0.0
        var best = 0.0; var bestLag = 0
        for (lag in minLag..maxLag) {
            var s = 0.0; var e1 = 0.0; var e2 = 0.0
            for (k in 0 until x.size - lag) { s += x[k] * x[k + lag]; e1 += x[k] * x[k]; e2 += x[k + lag] * x[k + lag] }
            val r = s / sqrt(e1 * e2 + 1e-9)
            if (r > best) { best = r; bestLag = lag }
        }
        return if (best > 0.45 && bestLag > 0) SAMPLE_RATE.toDouble() / bestLag else 0.0
    }

    /** Full acoustic features of the voiced part, or null if there is not enough speech (silence / noise / too short). */
    fun features(pcm: ShortArray, len: Int = pcm.size): Features? {
        if (len < FRAME) return null
        val mask = voicedMask(pcm, len)
        val voiced = mask.count { it }
        if (voiced < MIN_VOICED_FRAMES) return null
        val dbAll = DoubleArray(mask.size) { frameDb(pcm, it * HOP) }
        val vDb = dbAll.filterIndexed { i, _ -> mask[i] }.average()
        val nDb = percentile(dbAll, 0.10)
        val re = DoubleArray(NFFT); val im = DoubleArray(NFFT)
        val raw = DoubleArray(FRAME)
        val ceps = ArrayList<DoubleArray>(voiced)
        val f0 = ArrayList<Double>()
        for (f in mask.indices) {
            if (!mask[f]) continue
            val off = f * HOP
            for (k in 0 until FRAME) {
                val prev = if (off + k > 0) pcm[off + k - 1].toDouble() else 0.0
                raw[k] = pcm[off + k].toDouble()
                re[k] = (raw[k] - PRE_EMPHASIS * prev) * hamming[k]; im[k] = 0.0
            }
            for (k in FRAME until NFFT) { re[k] = 0.0; im[k] = 0.0 }
            fft(re, im)
            val logMel = DoubleArray(N_MEL)
            for (m in 0 until N_MEL) {
                val w = melBank[m]; var e = 0.0
                for (k in w.indices) if (w[k] != 0.0) e += w[k] * (re[k] * re[k] + im[k] * im[k])
                logMel[m] = ln(max(e, 1e-10))
            }
            ceps += DoubleArray(N_CEP) { c -> var s = 0.0; val d = dct[c + 1]; for (m in 0 until N_MEL) s += d[m] * logMel[m]; s }
            val p = pitch(raw); if (p > 0) f0 += p
        }
        val t = ceps.size
        val delta = Array(t) { i ->
            DoubleArray(N_CEP) { c ->
                var s = 0.0
                for (n in 1..2) s += n * (ceps[min(t - 1, i + n)][c] - ceps[max(0, i - n)][c])
                s / 10.0
            }
        }
        return Features(ceps.toTypedArray(), delta, f0.toDoubleArray(), voiced, mask.size, vDb, nDb)
    }

    private fun normalized(v: DoubleArray): DoubleArray {
        var s = 0.0; for (x in v) s += x * x
        val n = sqrt(s); return if (n < 1e-12) v.copyOf() else DoubleArray(v.size) { v[it] / n }
    }

    private fun colMean(a: Array<DoubleArray>, c: Int): Double { var s = 0.0; for (r in a) s += r[c]; return s / a.size }
    private fun colStd(a: Array<DoubleArray>, c: Int, mean: Double): Double { var s = 0.0; for (r in a) s += (r[c] - mean).pow(2); return sqrt(s / a.size) }

    private const val W_MEAN = 1.0
    private const val W_STD = 0.55
    private const val W_DELTA = 0.35
    private const val W_PITCH = 1.2

    /** Fixed-length, L2-normalised speaker embedding (size [DIM]), or null without enough voiced speech. */
    fun embedding(f: Features): DoubleArray {
        // Liftering by (k+1) evens out the cepstral scales, so c1 (overall spectral tilt, similar in every voice) does not dominate.
        val mean = DoubleArray(N_CEP) { colMean(f.mfcc, it) * (it + 1) }
        val std = DoubleArray(N_CEP) { ln(colStd(f.mfcc, it, mean[it]) + 1e-3) }
        val dm = DoubleArray(N_CEP) { colMean(f.delta, it) }
        val dstd = DoubleArray(N_CEP) { ln(colStd(f.delta, it, dm[it]) + 1e-3) }
        val sm = std.average(); val dsm = dstd.average()
        val a = normalized(mean); val b = normalized(DoubleArray(N_CEP) { std[it] - sm }); val c = normalized(DoubleArray(N_CEP) { dstd[it] - dsm })
        val p = if (f.pitchHz.size >= 5) {
            val sorted = f.pitchHz.sortedArray(); val med = sorted[sorted.size / 2]
            val spread = log2(percentile(sorted, 0.8) / max(percentile(sorted, 0.2), 1.0) + 1e-9)
            doubleArrayOf((log2(med / 150.0)).coerceIn(-1.5, 1.5), spread.coerceIn(0.0, 1.0))
        } else doubleArrayOf(0.0, 0.0)
        val out = DoubleArray(DIM)
        for (i in 0 until N_CEP) { out[i] = W_MEAN * a[i]; out[N_CEP + i] = W_STD * b[i]; out[2 * N_CEP + i] = W_DELTA * c[i] }
        out[3 * N_CEP] = W_PITCH * p[0]; out[3 * N_CEP + 1] = W_PITCH * 0.5 * p[1]
        return normalized(out)
    }

    fun embed(pcm: ShortArray, len: Int = pcm.size): DoubleArray? = features(pcm, len)?.let { embedding(it) }

    fun cosine(a: DoubleArray, b: DoubleArray): Double {
        var s = 0.0; var na = 0.0; var nb = 0.0
        for (i in 0 until min(a.size, b.size)) { s += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        return if (na < 1e-12 || nb < 1e-12) 0.0 else s / sqrt(na * nb)
    }

    private fun centroid(ts: List<DoubleArray>): DoubleArray = normalized(DoubleArray(ts[0].size) { i -> ts.sumOf { it[i] } / ts.size })

    /** Recording quality for the enrollment / test UI. */
    fun quality(pcm: ShortArray, len: Int = pcm.size): Quality {
        var clipped = 0
        for (k in 0 until len) if (abs(pcm[k].toInt()) >= 32000) clipped++
        if (len > 0 && clipped > len / 200) return Quality.TOO_LOUD
        val f = features(pcm, len)
        if (f == null) {
            val mask = voicedMask(pcm, len)
            val peak = if (len >= FRAME) (0 until mask.size).maxOf { frameDb(pcm, it * HOP) } else 0.0
            return if (peak < 55.0) Quality.TOO_QUIET else Quality.TOO_SHORT
        }
        if (f.voicedDb < 55.0) return Quality.TOO_QUIET
        if (f.voicedDb - f.noiseDb < 12.0) return Quality.NOISY
        return Quality.OK
    }

    /** Build the owner's voiceprint from enrollment recordings (at least 2 usable ones). */
    fun enroll(samples: List<ShortArray>): Voiceprint? {
        val ts = samples.mapNotNull { embed(it) }
        return enrollEmbeddings(ts)
    }

    fun enrollEmbeddings(ts: List<DoubleArray>): Voiceprint? {
        if (ts.size < 2) return null
        // Leave-one-out self consistency: how close each recording is to the centroid of the others.
        val self = ts.indices.map { i -> cosine(ts[i], centroid(ts.filterIndexed { j, _ -> j != i })) }.average()
        return Voiceprint(ts, self)
    }

    fun threshold(vp: Voiceprint, s: Sensitivity): Double = when (s) {
        Sensitivity.NORMAL -> (vp.selfScore - 0.10).coerceIn(0.62, 0.90)
        Sensitivity.STRICT -> (vp.selfScore - 0.05).coerceIn(0.72, 0.94)
    }

    fun score(probe: DoubleArray, vp: Voiceprint): Double {
        val c = cosine(probe, centroid(vp.templates))
        val bestT = vp.templates.maxOf { cosine(probe, it) }
        return 0.6 * c + 0.4 * bestT
    }

    fun verify(pcm: ShortArray, vp: Voiceprint, s: Sensitivity = Sensitivity.NORMAL, len: Int = pcm.size): Result {
        val e = embed(pcm, len) ?: return Result(0.0, threshold(vp, s), false, "no_speech")
        val sc = score(e, vp); val th = threshold(vp, s)
        return Result(sc, th, sc >= th, if (sc >= th) "match" else "other_voice")
    }

}

/** The owner's enrolled voice (embeddings only — never raw audio). Stored only on the phone. */
class Voiceprint(val templates: List<DoubleArray>, val selfScore: Double) {
    fun encode(): String = "v1|" + String.format(java.util.Locale.US, "%.5f", selfScore) + "|" +
        templates.joinToString(";") { t -> t.joinToString(",") { String.format(java.util.Locale.US, "%.6f", it) } }

    companion object {
        fun decode(s: String?): Voiceprint? {
            if (s.isNullOrBlank()) return null
            val parts = s.split('|')
            if (parts.size != 3 || parts[0] != "v1") return null
            val self = parts[1].toDoubleOrNull() ?: return null
            val ts = parts[2].split(';').filter { it.isNotBlank() }.map { t -> t.split(',').map { it.toDoubleOrNull() ?: return null }.toDoubleArray() }
            if (ts.size < 2 || ts.any { it.size != SpeakerVerifier.DIM }) return null
            return Voiceprint(ts, self)
        }
    }
}
