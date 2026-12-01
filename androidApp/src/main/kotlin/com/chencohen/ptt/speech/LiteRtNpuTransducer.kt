package com.chencohen.ptt.speech

import com.chencohen.ptt.talk.TransducerGraphs
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.TensorBuffer
import com.google.ai.edge.litert.TensorType
import java.io.File

/**
 * The Zipformer's graphs on the Snapdragon 8 Elite's NPU through LiteRT (2026-12-01, hen: "add litert on npu too, i want
 * to compare them both"): encoder.tflite, decoder.tflite and joiner.tflite in [dir], compiled ahead for the chip with
 * QAIRT 2.52, run by LiteRT's CompiledModel through Qualcomm's dispatch library at the NPU's burst clock. The graphs'
 * names are the CPU build's (LiteRtTransducer): args_0 is x, args_1..98 the states, and output_k is args_k's next
 * value. NPU only: what the NPU can't run throws, and PushSpeech turns to the CPU. [libDir], the APK's native folder,
 * has the dispatch library (ADSP_LIBRARY_PATH must point there before loading).
 */
class LiteRtNpuTransducer(libDir: String, dir: File) : TransducerGraphs {
    override val chunkFrames = 141
    override val chunkShift = 128
    override val contextSize = 2

    private val environment = Environment.create(mapOf(Environment.Option.DispatchLibraryDir to libDir))
    private val models = mutableListOf<CompiledModel>()
    private val buffers = mutableListOf<TensorBuffer>()

    private val encoderModel: CompiledModel
    private val decoderModel: CompiledModel
    private val joinerModel: CompiledModel

    private val states: Array<TensorBuffer>
    private val stateTypes: List<TensorType.ElementType>
    private val stateSizes: IntArray
    private val nextStates: Array<TensorBuffer>

    private val contextIn: TensorBuffer
    private val decoderResult: TensorBuffer
    private val joinerEncoder: TensorBuffer
    private val joinerDecoder: TensorBuffer
    private val logits: TensorBuffer

    init {
        try {
            encoderModel = open(File(dir, ENCODER))
            decoderModel = open(File(dir, DECODER))
            joinerModel = open(File(dir, JOINER))
            states = Array(ENCODER_INPUTS) { input(encoderModel, "args_$it") }
            nextStates = Array(ENCODER_INPUTS) { output(encoderModel, "output_$it") }
            stateTypes = List(ENCODER_INPUTS) { encoderModel.getInputTensorType("args_$it", KEY).elementType }
            stateSizes = IntArray(ENCODER_INPUTS) { i ->
                encoderModel.getInputTensorType("args_$i", KEY).layout!!.dimensions.fold(1) { a, b -> a * b }
            }
            contextIn = input(decoderModel, "args_0")
            decoderResult = output(decoderModel, "output_0")
            joinerEncoder = input(joinerModel, "args_0")
            joinerDecoder = input(joinerModel, "args_1")
            logits = output(joinerModel, "output_0")
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    private fun open(file: File): CompiledModel {
        val options = CompiledModel.Options(Accelerator.NPU)
        options.qualcommOptions = CompiledModel.QualcommOptions(htpPerformanceMode = CompiledModel.QualcommOptions.HtpPerformanceMode.BURST)
        return CompiledModel.create(file.path, options, environment).also { models += it }
    }

    private fun input(model: CompiledModel, name: String) = model.createInputBuffer(name, KEY).also { buffers += it }

    private fun output(model: CompiledModel, name: String) = model.createOutputBuffer(name, KEY).also { buffers += it }

    override fun resetEncoder() {
        // 0 is x, written for each chunk.
        for (i in 1 until ENCODER_INPUTS) zero(states[i], stateTypes[i], stateSizes[i])
    }

    private fun zero(buffer: TensorBuffer, type: TensorType.ElementType, size: Int) {
        when (type) {
            TensorType.ElementType.FLOAT -> buffer.writeFloat(FloatArray(size))
            TensorType.ElementType.INT -> buffer.writeInt(IntArray(size))
            TensorType.ElementType.INT64 -> buffer.writeLong(LongArray(size))
            TensorType.ElementType.INT8 -> buffer.writeInt8(ByteArray(size))
            TensorType.ElementType.INT16 -> buffer.writeInt16(ShortArray(size))
            TensorType.ElementType.BOOLEAN -> buffer.writeBoolean(BooleanArray(size))
        }
    }

    override fun encoder(features: FloatArray): FloatArray {
        states[0].writeFloat(features)
        run(encoderModel, List(ENCODER_INPUTS) { "args_$it" to states[it] }, List(ENCODER_INPUTS) { "output_$it" to nextStates[it] })
        val out = nextStates[0].readFloat()
        // The new states are the next chunk's: swap the buffers (0 is x in, encoder_out out).
        for (i in 1 until ENCODER_INPUTS) {
            val t = states[i]
            states[i] = nextStates[i]
            nextStates[i] = t
        }
        return out
    }

    override fun decoder(context: IntArray): FloatArray {
        contextIn.writeInt(context)
        run(decoderModel, listOf("args_0" to contextIn), listOf("output_0" to decoderResult))
        return decoderResult.readFloat()
    }

    override fun joiner(encoder: FloatArray, offset: Int, decoder: FloatArray): FloatArray {
        joinerEncoder.writeFloat(encoder.copyOfRange(offset, offset + decoder.size))
        joinerDecoder.writeFloat(decoder)
        run(joinerModel, listOf("args_0" to joinerEncoder, "args_1" to joinerDecoder), listOf("output_0" to logits))
        return logits.readFloat()
    }

    private fun run(model: CompiledModel, inputs: List<Pair<String, TensorBuffer>>, outputs: List<Pair<String, TensorBuffer>>) =
        model.run(inputs.toMap(), outputs.toMap(), KEY)

    override fun close() {
        buffers.forEach { runCatching { it.close() } }
        buffers.clear()
        models.forEach { runCatching { it.close() } }
        models.clear()
        runCatching { environment.close() }
    }

    companion object {
        private const val KEY = "serving_default"
        private const val ENCODER_INPUTS = 99
        const val ENCODER = "encoder.tflite"
        const val DECODER = "decoder.tflite"
        const val JOINER = "joiner.tflite"
    }
}
