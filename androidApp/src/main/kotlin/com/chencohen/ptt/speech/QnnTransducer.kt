package com.chencohen.ptt.speech

import com.chencohen.ptt.talk.TransducerGraphs
import java.io.File

/**
 * The Zipformer's graphs on the Snapdragon 8 Elite's NPU through Qualcomm's QNN directly (src/main/cpp,
 * qnn_transducer.cpp; 2026-11-30, hen: "Qualcomm NPU directly", in place of sherpa-onnx and onnxruntime). [dir] holds
 * encoder.bin, decoder.bin and joiner.bin, context binaries compiled for the chip with QAIRT 2.40; [libDir], the APK's
 * native folder, Qualcomm's libraries (ADSP_LIBRARY_PATH must point there before loading). The NPU runs at full clock
 * from [resetEncoder] to [done], one push.
 */
class QnnTransducer(libDir: String, dir: File) : TransducerGraphs {
    private var handle = nativeOpen(libDir, File(dir, "encoder.bin").path, File(dir, "decoder.bin").path, File(dir, "joiner.bin").path)
    private val info = nativeInfo(handle)

    override val chunkFrames = info[0]
    override val chunkShift = info[1]
    override val contextSize = info[2]
    private val width = info[3]
    private val vocab = info[4]

    override fun resetEncoder() {
        nativeBurst(handle, true)
        nativeReset(handle)
    }

    override fun done() = nativeBurst(handle, false)

    override fun encoder(features: FloatArray): FloatArray =
        FloatArray(chunkShift / 4 * width).also { nativeEncoder(handle, features, it) }

    override fun decoder(context: IntArray): FloatArray = FloatArray(width).also { nativeDecoder(handle, context, it) }

    override fun joiner(encoder: FloatArray, offset: Int, decoder: FloatArray): FloatArray =
        FloatArray(vocab).also { nativeJoiner(handle, encoder, offset, width, decoder, it) }

    override fun close() {
        if (handle != 0L) nativeClose(handle)
        handle = 0L
    }

    private companion object {
        init {
            System.loadLibrary("qnntransducer")
        }

        @JvmStatic external fun nativeOpen(libDir: String, encoder: String, decoder: String, joiner: String): Long
        @JvmStatic external fun nativeInfo(handle: Long): IntArray
        @JvmStatic external fun nativeReset(handle: Long)
        @JvmStatic external fun nativeBurst(handle: Long, on: Boolean)
        @JvmStatic external fun nativeEncoder(handle: Long, features: FloatArray, out: FloatArray)
        @JvmStatic external fun nativeDecoder(handle: Long, context: IntArray, out: FloatArray)
        @JvmStatic external fun nativeJoiner(handle: Long, encoder: FloatArray, offset: Int, width: Int, decoder: FloatArray, out: FloatArray)
        @JvmStatic external fun nativeClose(handle: Long)
    }
}
