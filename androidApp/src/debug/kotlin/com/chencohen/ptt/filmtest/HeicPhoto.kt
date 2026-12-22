package com.chencohen.ptt.filmtest

import android.graphics.ImageFormat
import android.media.Image
import android.os.SystemClock
import android.util.Log
import androidx.heifwriter.HeifWriter
import java.io.FileDescriptor

/**
 * A photo as HEIC (hen, 2026-12-22: "but do not reencode"). The S25's camera gives apps no HEIC, so it is asked for the
 * picture before any compression, and the phone's own encoder compresses it here, once.
 */
class HeicPhoto(image: Image) {
    private val width = image.width
    private val height = image.height

    // The three planes one after the other, with none of the camera's padding.
    private val picture = ByteArray(width * height * 3 / 2)

    init {
        var to = 0
        image.planes.forEachIndexed { n, plane ->
            val wide = if (n == 0) width else width / 2
            val high = if (n == 0) height else height / 2
            val from = plane.buffer
            val row = ByteArray(plane.rowStride)
            for (y in 0 until high) {
                from.position(y * plane.rowStride)
                if (plane.pixelStride == 1) {
                    from.get(picture, to, wide)
                    to += wide
                } else {
                    // The last row may end with its last sample.
                    from.get(row, 0, minOf(row.size, from.remaining()))
                    for (x in 0 until wide) picture[to++] = row[x * plane.pixelStride]
                }
            }
        }
    }

    /** Compresses it into [file], turned by [turn] degrees when shown. */
    fun write(file: FileDescriptor, turn: Int, exif: ByteArray) {
        HeifWriter.Builder(file, width, height, HeifWriter.INPUT_MODE_BUFFER).setQuality(QUALITY).setRotation(turn).build().use {
            val began = SystemClock.elapsedRealtime()
            it.start()
            it.addYuvBuffer(ImageFormat.YUV_420_888, picture)
            it.addExifData(0, exif, 0, exif.size)
            val given = SystemClock.elapsedRealtime()
            it.stop(10_000)
            Log.i("FilmTest", "HEIC: ${given - began} ms to hand it in, ${SystemClock.elapsedRealtime() - given} ms to compress and write")
        }
    }

    private companion object {
        const val QUALITY = 92
    }
}
