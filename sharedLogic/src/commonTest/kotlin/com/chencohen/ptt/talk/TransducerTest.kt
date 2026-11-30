package com.chencohen.ptt.talk

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TransducerTest {
    /** 0.25 s: 440 Hz, a chirp from 300 Hz and a quiet 3.1 kHz, as made for the fixture below. */
    private fun signal(): FloatArray = FloatArray(4000) { i ->
        val t = i / 16000.0
        (0.3 * sin(2 * PI * 440 * t) + 0.2 * sin(2 * PI * (300 + 2000 * t) * t) + 0.05 * sin(2 * PI * 3100 * t)).toFloat()
    }

    @Test
    fun fbankMatchesKaldiNativeFbank() {
        val fbank = Fbank()
        val features = fbank.compute(signal())
        assertEquals(25, fbank.frames(4000))
        assertEquals(25 * Fbank.BANDS, features.size)
        var worst = 0f
        for ((k, row) in expectedRows.withIndex()) {
            for (b in 0 until Fbank.BANDS) worst = maxOf(worst, abs(features[row * Fbank.BANDS + b] - expected[k * Fbank.BANDS + b]))
        }
        assertTrue(worst < 1e-3f, "worst difference $worst")
    }

    @Test
    fun framesAsKaldiCountsThem() {
        val fbank = Fbank()
        assertEquals(0, fbank.frames(0))
        assertEquals(1, fbank.frames(80))
        assertEquals(0, fbank.frames(79))
        assertEquals(100, fbank.frames(16000))
    }

    /** Fake graphs: each chunk gives 32 frames; the joiner says token 5 on frame 3 of each chunk, else blank. */
    private class FakeGraphs : TransducerGraphs {
        override val chunkFrames = 141
        override val chunkShift = 128
        override val contextSize = 2
        var chunks = 0
        var resets = 0
        val contexts = mutableListOf<List<Int>>()

        override fun resetEncoder() { resets++ }

        override fun encoder(features: FloatArray): FloatArray {
            assertEquals(141 * 80, features.size)
            val out = FloatArray(32 * 4)
            for (t in 0 until 32) out[t * 4] = if (t == 3) 1f else 0f
            chunks++
            return out
        }

        override fun decoder(context: IntArray): FloatArray {
            contexts += context.toList()
            return floatArrayOf(context.last().toFloat())
        }

        override fun joiner(encoder: FloatArray, offset: Int, decoder: FloatArray): FloatArray =
            FloatArray(10).also { if (encoder[offset] == 1f) it[5] = 1f else it[0] = 1f }

        override fun close() = Unit
    }

    @Test
    fun chunksAndGreedySearchAsSherpa() {
        val graphs = FakeGraphs()
        val tokens = List(10) { if (it == 5) "▁שלום" else "t$it" }
        // 2 s: with the 1.5 s of quiet after it, 3.5 s = 350 frames: chunks at 0, 128 (256 + 141 > 350).
        val found = ZipformerTranscriber(tokens).transcribe(graphs, FloatArray(32000))
        assertEquals(1, graphs.resets)
        assertEquals(2, graphs.chunks)
        assertEquals(listOf("▁שלום", "▁שלום"), found.map { it.text })
        // Frame 3 of the first chunk, and of the second: 128 / 4 + 3 = 35; 40 ms each.
        assertEquals(listOf(0.12f, 1.4f), found.map { it.seconds })
        assertEquals(listOf(listOf(-1, 0), listOf(0, 5), listOf(5, 5)), graphs.contexts)
    }

    @Test
    fun tokensFile() {
        val list = ZipformerTranscriber.tokens("<blk> 0\n▁של 1\nום 2\n\n")
        assertEquals(listOf("<blk>", "▁של", "ום"), list)
    }

    private val expectedRows = intArrayOf(0, 1, 12, 24)
    private val expected = floatArrayOf(
        -4.31897f, -3.59977f, -3.32087f, -2.96314f, -2.45264f, -1.91976f, -1.26348f, -0.53285f,
        -0.02722f, 0.80917f, 0.99976f, 0.71856f, 1.42879f, 2.16536f, 2.62639f, 2.93673f,
        1.92101f, 0.67712f, 0.19272f, -0.29677f, -0.47600f, -0.90802f, -1.08019f, -1.21986f,
        -1.50501f, -1.54897f, -1.80815f, -1.90264f, -2.00992f, -2.20641f, -2.31159f, -2.42156f,
        -2.53011f, -2.69171f, -2.81252f, -2.94400f, -3.05404f, -3.22223f, -3.38477f, -3.55491f,
        -3.68942f, -3.97960f, -4.16432f, -4.53675f, -4.91385f, -5.49425f, -6.48834f, -8.04973f,
        -6.51506f, -4.86983f, -3.60736f, -2.50353f, -1.22363f, 1.21778f, 3.79468f, 2.74536f,
        -0.08956f, -0.90914f, -1.40824f, -1.77222f, -2.05087f, -2.30011f, -2.50195f, -2.70005f,
        -2.87306f, -3.04064f, -3.20491f, -3.35427f, -3.52899f, -3.68564f, -3.85307f, -4.03245f,
        -4.22587f, -4.43256f, -4.66030f, -4.91729f, -5.21967f, -5.58347f, -6.03523f, -6.63948f,
        -11.91894f, -11.29008f, -11.92178f, -11.42609f, -10.10098f, -9.04367f, -7.94532f, -7.03684f,
        -4.96070f, -2.42665f, -0.16702f, 1.67509f, 1.82812f, 2.13263f, 3.42140f, 2.94980f,
        0.11622f, -3.67894f, -6.41235f, -8.84029f, -8.24771f, -9.51337f, -11.72197f, -11.06215f,
        -11.50000f, -13.29950f, -12.86464f, -13.09475f, -14.87236f, -13.99547f, -14.73277f, -15.46337f,
        -14.96186f, -15.94238f, -15.63187f, -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.94238f,
        -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.66551f, -15.64233f, -14.67258f, -14.11880f,
        -13.58608f, -12.39796f, -11.11020f, -9.60378f, -7.26770f, 0.70903f, 3.98285f, 2.25365f,
        -6.79745f, -9.61551f, -11.38726f, -12.70735f, -13.77428f, -14.70897f, -15.48576f, -15.94238f,
        -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.94238f,
        -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.94238f,
        -12.78897f, -12.18408f, -12.82713f, -13.75864f, -12.01489f, -10.67425f, -9.36541f, -8.89206f,
        -9.80492f, -8.88914f, -5.89880f, -3.93168f, -2.18477f, 2.08098f, 3.32576f, 2.88618f,
        0.15774f, -3.45815f, -6.27039f, -5.43803f, -3.76760f, -1.12761f, 1.98133f, 3.71947f,
        3.28288f, 1.16485f, -2.74858f, -4.95633f, -7.57965f, -8.63654f, -9.84769f, -11.25417f,
        -11.44720f, -13.23111f, -12.97362f, -14.26737f, -14.31957f, -15.19570f, -15.52954f, -15.94238f,
        -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.75711f, -15.74637f, -14.74252f, -14.16176f,
        -13.61519f, -12.41358f, -11.11716f, -9.60634f, -7.26834f, 0.70902f, 3.98285f, 2.25365f,
        -6.79737f, -9.61538f, -11.38714f, -12.70737f, -13.77453f, -14.70954f, -15.48698f, -15.94238f,
        -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.94238f,
        -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.94238f, -15.94238f,
        -5.07705f, -4.02733f, -3.82572f, -3.67229f, -3.33852f, -2.96257f, -2.50810f, -2.07889f,
        -1.85023f, -1.32265f, -0.72466f, -0.03422f, 1.02988f, 2.42784f, 2.69817f, 2.63187f,
        1.58723f, 0.04041f, -0.61458f, -1.41703f, -1.92431f, -2.77266f, -3.55536f, -4.63398f,
        -5.85038f, -4.25375f, -3.12362f, -2.27809f, -1.30339f, -0.63177f, 0.44501f, 2.32646f,
        4.62013f, 3.95225f, 2.66123f, 1.60119f, 0.81773f, 0.29466f, -0.11280f, -0.42599f,
        -0.65648f, -0.98357f, -1.14911f, -1.43640f, -1.64033f, -1.87471f, -2.17347f, -2.49638f,
        -2.92972f, -3.58587f, -4.80251f, -4.66073f, -2.09623f, 1.63729f, 3.81523f, 2.31059f,
        0.21793f, -0.47922f, -0.89174f, -1.19119f, -1.41950f, -1.62877f, -1.79849f, -1.97016f,
        -2.12144f, -2.27077f, -2.41970f, -2.55598f, -2.71955f, -2.86667f, -3.02589f, -3.19821f,
        -3.38551f, -3.58703f, -3.81028f, -4.06347f, -4.36263f, -4.72377f, -5.17346f, -5.77610f,
    )
}
