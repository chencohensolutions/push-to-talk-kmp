package com.chencohen.ptt.talk

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The echo catch (2026-12-10, hen: "or a way to identify the echo and stop the voice on other phone"; Together.kt).
 * While I push, my own microphone hears my voice come back from a phone next to me that plays it, a moment later
 * (the network's delay, 150 ms to 1.5 s). Between my words, where I am quiet, what the microphone hears then has the
 * spectral shape of what I said that moment earlier: the same lag every time. Room reverb is shorter than the
 * shortest lag looked at, and other voices (a TV, someone else talking) match no one lag for long. Caught once a lag
 * holds steady with a clear lead over the rest; [frame] then answers it, once per push.
 *
 * Fed the microphone's 20 ms frames at 48 kHz on the capture's thread ([MicTap]); pure arithmetic, no allocation per
 * frame. The thresholds are a first guess, to be tuned on phones: [summary] is logged at each release.
 */
class EchoCatch {
    private val fft = FloatArray(FFT * 2)
    private val window = FloatArray(SAMPLES16) { (0.5 - 0.5 * cos(2 * PI * it / (SAMPLES16 - 1))).toFloat() }
    private val edges = IntArray(BANDS + 1) { i -> (LOW_HZ * (HIGH_HZ / LOW_HZ).pow(i.toDouble() / BANDS) / BIN_HZ).toInt().coerceAtLeast(1) }

    /** The last [HISTORY] frames' band shapes (mean taken out, unit length) and levels (dB), in a ring. */
    private val shape = Array(HISTORY) { FloatArray(BANDS) }
    private val level = FloatArray(HISTORY)
    private var at = 0
    private var frames = 0
    private var noise = Float.NaN

    /** The voice's long-term spectral shape, taken out of each frame: what is left is what tells one sound from another. */
    private val average = FloatArray(BANDS)
    private var averaged = 0

    /** For each lag (frames): weight and weighted likeness of the quiet frames that heard something, fading. */
    private val weight = FloatArray(MAX_LAG + 1)
    private val likeness = FloatArray(MAX_LAG + 1)
    private var steadyLag = -1
    private var steadyFor = 0
    /** Caught already: it answers no more. */
    var caught = false
        private set
    private var bestSeen = 0f
    private var bestSeenLag = 0
    private var bestSeenLead = 0f

    /** One 20 ms frame of the microphone, 48 kHz mono ([count] samples of [pcm]): the lag in ms once the echo is caught (once). */
    fun frame(pcm: ShortArray, count: Int = pcm.size): Int? {
        if (caught || count < SAMPLES48) return null
        // 48 → 16 kHz: three samples averaged (a crude low-pass, enough below 4 kHz).
        for (i in 0 until FFT * 2) fft[i] = 0f
        for (i in 0 until SAMPLES16) {
            val s = (pcm[i * 3].toInt() + pcm[i * 3 + 1] + pcm[i * 3 + 2]) / 3f
            fft[i * 2] = s * window[i]
        }
        transform(fft)
        val slot = shape[at]
        var total = 0.0
        for (b in 0 until BANDS) {
            var e = 0.0
            for (k in edges[b] until edges[b + 1].coerceAtLeast(edges[b] + 1)) {
                val re = fft[k * 2].toDouble()
                val im = fft[k * 2 + 1].toDouble()
                e += re * re + im * im
            }
            total += e
            slot[b] = ln(e + 1.0).toFloat()
        }
        val db = (10 * kotlin.math.log10(total + 1.0)).toFloat()
        level[at] = db
        // The long-term shape follows the frames where I speak; every frame is measured against it.
        if (!noise.isNaN() && db > noise + SPOKE_DB) {
            val rate = if (averaged < 50) 1f / (averaged + 1) else AVERAGE_RATE
            for (b in 0 until BANDS) average[b] += (slot[b] - average[b]) * rate
            averaged++
        }
        if (averaged > 0) for (b in 0 until BANDS) slot[b] -= average[b]
        normalize(slot)
        // The noise floor follows the quietest frames, rising slowly when it was too low.
        noise = if (noise.isNaN() || db < noise) db else noise + NOISE_RISE_DB
        frames++
        val now = at
        at = (at + 1) % HISTORY
        // Fading, then this frame's evidence: quiet now (not my own voice), yet above the floor (something heard).
        for (lag in MIN_LAG..MAX_LAG) {
            weight[lag] *= FADE
            likeness[lag] *= FADE
        }
        if (frames <= MAX_LAG) return null
        val heard = db > noise + HEARD_DB
        if (heard) {
            for (lag in MIN_LAG..MAX_LAG) {
                val then = (now - lag + HISTORY) % HISTORY
                // Only where I spoke then, and louder than now (the echo is quieter than its source).
                if (level[then] < noise + SPOKE_DB || level[then] < db + LOUDER_DB) continue
                weight[lag] += 1f
                likeness[lag] += dot(slot, shape[then])
            }
        }
        // The best lag (its neighbours' evidence with it: the network's delay wavers by a frame).
        var best = -1
        var bestScore = 0f
        var sum = 0f
        var n = 0
        for (lag in MIN_LAG..MAX_LAG) {
            val score = score(lag)
            scores[lag] = score
            if (score.isNaN()) continue
            sum += score
            n++
            if (score > bestScore) {
                bestScore = score
                best = lag
            }
        }
        if (best < 0 || n < MIN_LAGS) {
            steadyFor = 0
            return null
        }
        val lead = bestScore - (sum - bestScore) / (n - 1)
        // An echo is one sharp lag; a room's reverb spreads over many short ones, fading: the lags a little before and
        // after must be clearly less alike.
        val around = maxOf(scores.getOrNull(best - SHARP_FRAMES)?.takeIf { best - SHARP_FRAMES >= MIN_LAG && !it.isNaN() } ?: 0f, scores.getOrNull(best + SHARP_FRAMES)?.takeIf { best + SHARP_FRAMES <= MAX_LAG && !it.isNaN() } ?: 0f)
        if (bestScore - around < SHARP) {
            steadyFor = 0
            return null
        }
        if (bestScore > bestSeen) {
            bestSeen = bestScore
            bestSeenLag = best
            bestSeenLead = lead
        }
        if (bestScore < LIKE || lead < LEAD) {
            steadyFor = 0
            return null
        }
        steadyFor = if (steadyLag >= 0 && kotlin.math.abs(best - steadyLag) <= 1) steadyFor + 1 else 1
        steadyLag = best
        if (steadyFor < STEADY) return null
        caught = true
        return best * FRAME_MS
    }

    /** What it saw, for the log: the best likeness, its lag and its lead over the rest. */
    fun summary(): String =
        "echo ${if (caught) "caught at ${steadyLag * FRAME_MS} ms" else "not caught"}; best likeness ${fmt(bestSeen)} at ${bestSeenLag * FRAME_MS} ms, lead ${fmt(bestSeenLead)}, $frames frames"

    private val scores = FloatArray(MAX_LAG + 1)

    /** How alike the frames [lag] apart were, with the lags beside it; NaN with too little to tell. */
    private fun score(lag: Int): Float {
        val lo = (lag - 1).coerceAtLeast(MIN_LAG)
        val hi = (lag + 1).coerceAtMost(MAX_LAG)
        var w = 0f
        var l = 0f
        for (k in lo..hi) {
            w += weight[k]
            l += likeness[k]
        }
        return if (w < MIN_WEIGHT) Float.NaN else l / w
    }

    private fun fmt(v: Float): String = ((v * 100).toInt() / 100f).toString()

    private fun normalize(v: FloatArray) {
        var mean = 0f
        for (x in v) mean += x
        mean /= v.size
        var norm = 0f
        for (i in v.indices) {
            v[i] -= mean
            norm += v[i] * v[i]
        }
        val len = sqrt(norm)
        if (len > 1e-6f) for (i in v.indices) v[i] /= len
    }

    private fun dot(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }

    /** In-place radix-2 FFT of [FFT] complex values (re, im interleaved). */
    private fun transform(x: FloatArray) {
        val n = FFT
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                var t = x[i * 2]; x[i * 2] = x[j * 2]; x[j * 2] = t
                t = x[i * 2 + 1]; x[i * 2 + 1] = x[j * 2 + 1]; x[j * 2 + 1] = t
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang).toFloat()
            val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cr = 1f
                var ci = 0f
                for (k in 0 until len / 2) {
                    val a = (i + k) * 2
                    val b = (i + k + len / 2) * 2
                    val tr = x[b] * cr - x[b + 1] * ci
                    val ti = x[b] * ci + x[b + 1] * cr
                    x[b] = x[a] - tr
                    x[b + 1] = x[a + 1] - ti
                    x[a] += tr
                    x[a + 1] += ti
                    val nr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }

    companion object {
        const val FRAME_MS = 20
        private const val SAMPLES48 = 960
        private const val SAMPLES16 = 320
        private const val FFT = 512
        private const val BIN_HZ = 16_000.0 / FFT
        private const val BANDS = 16
        private const val LOW_HZ = 200.0
        private const val HIGH_HZ = 4_000.0

        /** The lags looked at: 160 ms (past a room's reverb) to 1.5 s (a slow network, a clip played from the server). */
        const val MIN_LAG = 8
        const val MAX_LAG = 75
        private const val HISTORY = MAX_LAG + 2

        /** About a second and a half of memory. */
        private const val FADE = 0.985f
        private const val NOISE_RISE_DB = 0.02f
        private const val AVERAGE_RATE = 0.02f

        /** Something heard now: this far over the floor. */
        private const val HEARD_DB = 6f
        /** I spoke then: this far over the floor. */
        private const val SPOKE_DB = 15f
        /** Then was this much louder than now. */
        private const val LOUDER_DB = 6f

        /** Evidence needed at a lag (with its neighbours), lags to compare against. */
        private const val MIN_WEIGHT = 12f
        private const val MIN_LAGS = 8

        /** Likeness at the best lag, and its lead over the others' mean. */
        private const val LIKE = 0.65f
        private const val LEAD = 0.3f

        /** The lags this many frames either side, and how much less alike they must be. */
        private const val SHARP_FRAMES = 4
        private const val SHARP = 0.2f

        /** Frames the best lag must hold (±1 frame). */
        private const val STEADY = 10
    }
}

/**
 * The microphone's frames while I push, for the echo catch: the capture (Android's own recorder, or LiveKit's samples
 * in a room) hands each 20 ms frame here on its thread; Talk sets [sink] for its push and clears it at the end.
 */
object MicTap {
    @kotlin.concurrent.Volatile
    var sink: ((ShortArray, Int) -> Unit)? = null
}
