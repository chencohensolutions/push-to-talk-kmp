package com.chencohen.ptt.talk

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * Kaldi's 80-band log mel filter bank, as sherpa-onnx feeds its streaming Zipformer (kaldi-native-fbank with sherpa's
 * FeatureExtractorConfig, 2026-11-30): 16 kHz samples in -1..1 as they are (normalize_samples), 25 ms frames every
 * 10 ms, snip_edges off (the first frame centred on 5 ms, the edges mirrored), no dither, the mean removed,
 * pre-emphasis 0.97, Povey's window, a 512-point FFT, power, 80 mel bands from 20 Hz to 7600 Hz (Nyquist − 400), the
 * log of each (at least float epsilon). Checked against kaldi-native-fbank in FbankTest.
 */
class Fbank {
    private val window = FloatArray(FRAME_LENGTH) { i ->
        (0.5 - 0.5 * cos(2 * PI * i / (FRAME_LENGTH - 1))).pow(0.85).toFloat()
    }

    /** Each band's weights over the FFT bins, from its first bin. */
    private val bandStart = IntArray(BANDS)
    private val bandWeights: Array<FloatArray>

    private val cosTable = DoubleArray(FFT / 2) { cos(2 * PI * it / FFT) }
    private val sinTable = DoubleArray(FFT / 2) { sin(2 * PI * it / FFT) }
    private val bitReversed = IntArray(FFT) { i ->
        var r = 0
        var v = i
        repeat(FFT_BITS) { r = (r shl 1) or (v and 1); v = v shr 1 }
        r
    }

    init {
        val binWidth = SAMPLE_RATE.toFloat() / FFT
        val melLow = mel(LOW_HZ)
        val melHigh = mel(SAMPLE_RATE / 2f + HIGH_HZ)
        val delta = (melHigh - melLow) / (BANDS + 1)
        bandWeights = Array(BANDS) { band ->
            val left = melLow + band * delta
            val centre = melLow + (band + 1) * delta
            val right = melLow + (band + 2) * delta
            val weights = FloatArray(FFT / 2)
            var first = -1
            var last = -1
            for (i in 0 until FFT / 2) {
                val m = mel(binWidth * i)
                if (m > left && m < right) {
                    weights[i] = if (m <= centre) (m - left) / (centre - left) else (right - m) / (right - centre)
                    if (first < 0) first = i
                    last = i
                }
            }
            bandStart[band] = max(first, 0)
            if (first < 0) FloatArray(0) else weights.copyOfRange(first, last + 1)
        }
    }

    /** How many frames [samples] samples make, all of them in (the input finished). */
    fun frames(samples: Int): Int = if (samples <= 0) 0 else (samples + FRAME_SHIFT / 2) / FRAME_SHIFT

    /** The features of [samples] (16 kHz, -1..1): [frames] rows of [BANDS], row after row. */
    fun compute(samples: FloatArray): FloatArray {
        val n = samples.size
        val count = frames(n)
        val out = FloatArray(count * BANDS)
        val frame = FloatArray(FRAME_LENGTH)
        val re = DoubleArray(FFT)
        val im = DoubleArray(FFT)
        val power = FloatArray(FFT / 2 + 1)
        for (f in 0 until count) {
            val start = f * FRAME_SHIFT + FRAME_SHIFT / 2 - FRAME_LENGTH / 2
            var sum = 0.0
            for (j in 0 until FRAME_LENGTH) {
                var s = start + j
                // Kaldi mirrors the samples past either end.
                while (s < 0 || s >= n) s = if (s < 0) -s - 1 else 2 * n - 1 - s
                frame[j] = samples[s]
                sum += frame[j]
            }
            val mean = (sum / FRAME_LENGTH).toFloat()
            for (j in 0 until FRAME_LENGTH) frame[j] -= mean
            for (j in FRAME_LENGTH - 1 downTo 1) frame[j] -= PREEMPHASIS * frame[j - 1]
            frame[0] -= PREEMPHASIS * frame[0]
            for (j in 0 until FFT) {
                re[j] = if (j < FRAME_LENGTH) (frame[j] * window[j]).toDouble() else 0.0
                im[j] = 0.0
            }
            fft(re, im)
            for (k in 0..FFT / 2) power[k] = (re[k] * re[k] + im[k] * im[k]).toFloat()
            for (b in 0 until BANDS) {
                val w = bandWeights[b]
                val s0 = bandStart[b]
                var e = 0f
                for (i in w.indices) e += w[i] * power[s0 + i]
                out[f * BANDS + b] = ln(max(e, FLOAT_EPSILON))
            }
        }
        return out
    }

    /** An in-place radix-2 FFT of [FFT] points. */
    private fun fft(re: DoubleArray, im: DoubleArray) {
        for (i in 0 until FFT) {
            val j = bitReversed[i]
            if (j > i) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var size = 2
        while (size <= FFT) {
            val half = size / 2
            val step = FFT / size
            var start = 0
            while (start < FFT) {
                for (k in 0 until half) {
                    val c = cosTable[k * step]
                    val s = -sinTable[k * step]
                    val a = start + k
                    val b = a + half
                    val tr = re[b] * c - im[b] * s
                    val ti = re[b] * s + im[b] * c
                    re[b] = re[a] - tr
                    im[b] = im[a] - ti
                    re[a] += tr
                    im[a] += ti
                }
                start += size
            }
            size *= 2
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val BANDS = 80
        const val FRAME_LENGTH = 400
        const val FRAME_SHIFT = 160
        private const val FFT = 512
        private const val FFT_BITS = 9
        private const val PREEMPHASIS = 0.97f
        private const val LOW_HZ = 20f
        private const val HIGH_HZ = -400f
        private const val FLOAT_EPSILON = 1.1920929E-7f

        private fun mel(hz: Float): Float = 1127f * ln(1f + hz / 700f)
    }
}
