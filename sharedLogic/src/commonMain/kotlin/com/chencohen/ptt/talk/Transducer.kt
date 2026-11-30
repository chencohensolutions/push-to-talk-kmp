package com.chencohen.ptt.talk

/**
 * The three graphs of a streaming Zipformer2 transducer (icefall's export, as ivrit.ai's Hebrew model is), on whatever
 * runs them: Qualcomm's NPU directly (Android, QnnTransducer) or LiteRT on the CPU (Android, LiteRtTransducer). The
 * encoder keeps its own state between chunks (98 tensors: each `new_x` is the next chunk's `x`); [resetEncoder] starts
 * a new clip.
 */
interface TransducerGraphs {
    /** Feature frames the encoder takes at once (141: 1.28 s, and 13 more it looks at). */
    val chunkFrames: Int

    /** Feature frames from one chunk to the next (128). */
    val chunkShift: Int

    /** Tokens the decoder looks back at (2). */
    val contextSize: Int

    /** Zeroes the encoder's state: a new clip. */
    fun resetEncoder()

    /** The clip is done (the NPU may slow down again). */
    fun done() {}

    /** One chunk: [features] are [chunkFrames] rows of 80 bands; the answer, its output frames, rows of the joiner's width. */
    fun encoder(features: FloatArray): FloatArray

    /** The decoder's output for the last [contextSize] tokens (-1: none yet). */
    fun decoder(context: IntArray): FloatArray

    /** The joiner's logits for one encoder frame ([encoder] from [offset]) and the decoder's output. */
    fun joiner(encoder: FloatArray, offset: Int, decoder: FloatArray): FloatArray

    fun close()
}

/**
 * Speech to tokens with a streaming Zipformer2, as sherpa-onnx does it (2026-11-30: sherpa-onnx and onnxruntime left
 * Talk; its OnlineRecognizer with the QNN Zipformer and greedy search): fbank features of the whole clip and 1.5 s of
 * quiet after it (that pushes the last words through), the encoder over chunks of [TransducerGraphs.chunkFrames]
 * frames every [TransducerGraphs.chunkShift], and greedy search over each output frame: the joiner's best token, blank
 * (0) or a token that moves the decoder on. A token's time is its output frame's (40 ms each).
 */
class ZipformerTranscriber(private val tokens: List<String>) {
    private val fbank = Fbank()

    /** The tokens said in [samples] (16 kHz, -1..1), with their times. */
    fun transcribe(graphs: TransducerGraphs, samples: FloatArray): List<TimedToken> {
        val padded = samples.copyOf(samples.size + TAIL_SAMPLES)
        val features = fbank.compute(padded)
        val frames = features.size / Fbank.BANDS
        val chunk = FloatArray(graphs.chunkFrames * Fbank.BANDS)
        val context = IntArray(graphs.contextSize) { -1 }.also { it[it.lastIndex] = BLANK }
        val found = mutableListOf<TimedToken>()
        graphs.resetEncoder()
        try {
            decode(graphs, features, frames, chunk, context, found)
        } finally {
            graphs.done()
        }
        return found
    }

    private fun decode(graphs: TransducerGraphs, features: FloatArray, frames: Int, chunk: FloatArray, context: IntArray, found: MutableList<TimedToken>) {
        var decoderOut = graphs.decoder(context)
        var processed = 0
        while (processed + graphs.chunkFrames <= frames) {
            features.copyInto(chunk, 0, processed * Fbank.BANDS, (processed + graphs.chunkFrames) * Fbank.BANDS)
            val encoderOut = graphs.encoder(chunk)
            val width = encoderOut.size / (graphs.chunkShift / SUBSAMPLING)
            val outFrames = encoderOut.size / width
            for (t in 0 until outFrames) {
                val logits = graphs.joiner(encoderOut, t * width, decoderOut)
                val y = argmax(logits)
                if (y == BLANK) continue
                val frame = processed / SUBSAMPLING + t
                found += TimedToken(tokens.getOrElse(y) { "" }, frame * SECONDS_PER_FRAME)
                context.copyInto(context, 0, 1)
                context[context.lastIndex] = y
                decoderOut = graphs.decoder(context)
            }
            processed += graphs.chunkShift
        }
    }

    private fun argmax(values: FloatArray): Int {
        var best = 0
        for (i in 1 until values.size) if (values[i] > values[best]) best = i
        return best
    }

    companion object {
        const val BLANK = 0
        const val SUBSAMPLING = 4
        const val SECONDS_PER_FRAME = 0.04f
        const val TAIL_SAMPLES = Fbank.SAMPLE_RATE * 3 / 2

        /** tokens.txt: a token and its id on each line. */
        fun tokens(text: String): List<String> {
            val pairs = text.lineSequence().mapNotNull { line ->
                val at = line.trimEnd().lastIndexOf(' ')
                if (at <= 0) null else line.substring(0, at) to line.substring(at + 1).trim().toIntOrNull()
            }.filter { it.second != null }.toList()
            val size = (pairs.maxOfOrNull { it.second!! } ?: -1) + 1
            val list = MutableList(size) { "" }
            for ((token, id) in pairs) list[id!!] = token
            return list
        }
    }
}
