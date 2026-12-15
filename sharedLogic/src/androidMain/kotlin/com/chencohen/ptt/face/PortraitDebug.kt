package com.chencohen.ptt.face

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import java.io.File

/**
 * A debug build keeps each portrait's steps as PNGs (the head cut-out, the canvas, the reference, the drawing, the
 * matte, the result) in Android/data/<app>/files/portrait/, so they can be pulled with adb and set beside the Mac's
 * reference run (tools/face/sd/litert_pipeline.py) of the same inputs. Release builds keep nothing.
 */
internal class PortraitDebug(context: Context) {
    private val dir: File? = if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
        context.getExternalFilesDir("portrait")?.apply { listFiles()?.forEach { it.delete() } }
    } else null

    fun save(name: String, pixels: IntArray, side: Int, alpha: Boolean = name == "1-head") {
        val d = dir ?: return
        runCatching {
            val px = if (alpha) pixels else IntArray(pixels.size) { pixels[it] or 0xff000000.toInt() }
            val b = Bitmap.createBitmap(px, side, side, Bitmap.Config.ARGB_8888)
            File(d, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            b.recycle()
        }
    }
}
