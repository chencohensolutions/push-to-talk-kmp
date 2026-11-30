package com.chencohen.ptt.talk

import org.tensorflow.lite.InterpreterApi
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The Zipformer's graphs on the CPU through LiteRT from Google Play services (2026-11-30, hen: "support cpu for phones
 * without Qualcomm"): no runtime in the APK, the same one Silero runs on (LiteRtSpeechDetector). The graphs are
 * hencohen83/zipformer2-66m-streaming-he-litert: encoder.int8.tflite (int8 weights), decoder.tflite and joiner.tflite,
 * converted with litert-torch from ivrit.ai's checkpoint. Their inputs are named by position (args_0: x, args_1..98:
 * the states in icefall's ONNX order; output_k is args_k's next value).
 */
class LiteRtTransducer private constructor(
    private val encoderApi: InterpreterApi,
    private val decoderApi: InterpreterApi,
    private val joinerApi: InterpreterApi,
) : TransducerGraphs {
    override val chunkFrames = 141
    override val chunkShift = 128
    override val contextSize = 2

    private val encoderInputs: List<String> = encoderApi.getSignatureInputs(KEY).sortedBy { it.substringAfterLast('_').toInt() }
    private val states: MutableList<ByteBuffer> = encoderInputs.map { buffer(encoderApi.getInputTensorFromSignature(it, KEY).numBytes()) }.toMutableList()
    private val nextStates: MutableList<ByteBuffer> = encoderInputs.indices.map { i ->
        buffer(encoderApi.getOutputTensorFromSignature("output_$i", KEY).numBytes())
    }.toMutableList()

    private val context = buffer(contextSize * 4)
    private val decoderOut = buffer(decoderApi.getOutputTensorFromSignature("output_0", KEY).numBytes())
    private val joinerEncoder = buffer(decoderOut.capacity())
    private val joinerDecoder = buffer(decoderOut.capacity())
    private val logits = buffer(joinerApi.getOutputTensorFromSignature("output_0", KEY).numBytes())

    init {
        require(encoderInputs.size == 99) { "an encoder with ${encoderInputs.size} inputs" }
    }

    override fun resetEncoder() {
        for (b in states) {
            b.clear()
            while (b.hasRemaining()) b.put(0)
            b.clear()
        }
    }

    override fun encoder(features: FloatArray): FloatArray {
        val x = states[0]
        x.clear()
        x.asFloatBuffer().put(features)
        val inputs = HashMap<String, Any>(encoderInputs.size)
        val outputs = HashMap<String, Any>(encoderInputs.size)
        for (i in encoderInputs.indices) {
            states[i].rewind()
            nextStates[i].rewind()
            inputs[encoderInputs[i]] = states[i]
            outputs["output_$i"] = nextStates[i]
        }
        encoderApi.runSignature(inputs, outputs, KEY)
        // The new states are the next chunk's: swap the buffers (0 is x in, encoder_out out).
        for (i in 1 until encoderInputs.size) {
            val t = states[i]
            states[i] = nextStates[i]
            nextStates[i] = t
        }
        return floats(nextStates[0])
    }

    override fun decoder(context: IntArray): FloatArray {
        this.context.clear()
        this.context.asIntBuffer().put(context)
        decoderOut.clear()
        decoderApi.runSignature(mapOf("args_0" to this.context.rewind()), mapOf("output_0" to decoderOut), KEY)
        return floats(decoderOut)
    }

    override fun joiner(encoder: FloatArray, offset: Int, decoder: FloatArray): FloatArray {
        joinerEncoder.clear()
        joinerEncoder.asFloatBuffer().put(encoder, offset, decoder.size)
        joinerDecoder.clear()
        joinerDecoder.asFloatBuffer().put(decoder)
        logits.clear()
        joinerApi.runSignature(mapOf("args_0" to joinerEncoder, "args_1" to joinerDecoder), mapOf("output_0" to logits), KEY)
        return floats(logits)
    }

    override fun close() {
        encoderApi.close()
        decoderApi.close()
        joinerApi.close()
    }

    private fun floats(b: ByteBuffer): FloatArray {
        b.rewind()
        val f = b.asFloatBuffer()
        return FloatArray(f.remaining()).also { f.get(it) }
    }

    companion object {
        private const val KEY = "serving_default"
        const val ENCODER = "encoder.int8.tflite"
        const val DECODER = "decoder.tflite"
        const val JOINER = "joiner.tflite"

        private fun buffer(bytes: Int): ByteBuffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())

        /** The graphs in [dir], on LiteRT from Play services (LiteRtSpeechDetector.available) with [threads] threads. */
        fun open(dir: File, threads: Int = 4): LiteRtTransducer {
            val options = InterpreterApi.Options()
                .setRuntime(InterpreterApi.Options.TfLiteRuntime.FROM_SYSTEM_ONLY)
                .setNumThreads(threads)
            val encoder = InterpreterApi.create(File(dir, ENCODER), options)
            return try {
                LiteRtTransducer(encoder, InterpreterApi.create(File(dir, DECODER), options), InterpreterApi.create(File(dir, JOINER), options))
            } catch (e: Throwable) {
                encoder.close()
                throw e
            }
        }
    }
}
