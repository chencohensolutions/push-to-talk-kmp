package com.chencohen.ptt.face

import android.content.Context
import android.os.Build
import android.system.Os
import java.io.File

/**
 * One of the portrait's graphs on the Snapdragon 8 Elite's NPU (src/main/cpp/qnn_graph.cpp): a QAIRT 2.40 context
 * binary from hencohen83/talk-face-sd15-qnn-sm8750, run by Qualcomm's libraries in the APK's native folder, the NPU at
 * full clock while it is open. Float arrays in and out by the tensors' names (Portrait.Model).
 */
class QnnPortrait(libDir: String, private val model: Portrait.Model, file: File) : PortraitGraph {
    private var handle = library.let { nativeOpen(libDir, file.path) }.also { nativeBurst(it, true) }

    override fun run(inputs: List<FloatArray>): List<FloatArray> {
        val outputs = model.outputs.map { FloatArray(it.second) }
        nativeRun(handle, model.inputs.toTypedArray(), inputs.toTypedArray(), model.outputs.map { it.first }.toTypedArray(), outputs.toTypedArray())
        return outputs
    }

    override fun close() {
        if (handle == 0L) return
        nativeBurst(handle, false)
        nativeClose(handle)
        handle = 0L
    }

    companion object {
        /** Lets Portrait draw on the NPU, on the S25's chip only (SM8750, as the speech models). */
        fun register(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || Build.SOC_MODEL != "SM8750") return
            val libDir = context.applicationInfo.nativeLibraryDir
            Portrait.npu = { model, file ->
                Os.setenv("ADSP_LIBRARY_PATH", "$libDir;/vendor/dsp/cdsp;/vendor/lib/rfsa/adsp;/system/lib/rfsa/adsp;/dsp", true)
                QnnPortrait(libDir, model, file)
            }
        }

        /** The bridge, loaded the first time a graph opens (only on the S25). */
        private val library by lazy { System.loadLibrary("qnngraph") }

        @JvmStatic external fun nativeOpen(libDir: String, path: String): Long
        @JvmStatic external fun nativeBurst(handle: Long, on: Boolean)
        @JvmStatic external fun nativeRun(handle: Long, inNames: Array<String>, inputs: Array<FloatArray>, outNames: Array<String>, outputs: Array<FloatArray>)
        @JvmStatic external fun nativeClose(handle: Long)
    }
}
