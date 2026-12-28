package com.chencohen.ptt.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.awxkee.jxlcoder.JxlCoder
import java.io.ByteArrayOutputStream

/**
 * A preview's picture. One of an HDR photo keeps the HDR (hen, 2026-12-28: "i want the preview to keep the hdr, the previews should be
 * jpeg-xl"): it is an Ultra HDR JPEG packed losslessly into a JPEG XL ([JxlBoxes.fromJpeg]), so the gain map goes with it, and an app that
 * doesn't know of it decodes the same file as an ordinary picture.
 */
object PreviewPicture {
    /** [picture], which has a gain map, as a JPEG XL that keeps it; null when it can't be made. */
    fun glowing(picture: Bitmap, quality: Int): ByteArray? = runCatching {
        val jpeg = ByteArrayOutputStream().also { check(picture.compress(Bitmap.CompressFormat.JPEG, quality, it)) { "no JPEG" } }.toByteArray()
        JxlCoder.Convenience.construct(jpeg)
    }.onFailure { Log.w("TalkMedia", "a preview without its HDR", it) }.getOrNull()

    /** A preview's [bytes], JPEG XL or JPEG, with its gain map when it has one. [hardware]: in graphics memory, to be drawn only. Null: not a picture. */
    fun decode(bytes: ByteArray, hardware: Boolean = false): Bitmap? = runCatching {
        if (!JxlCoder.isJXL(bytes)) return@runCatching jpeg(bytes, hardware)
        val glowing = if (JxlBoxes.fromJpeg(bytes)) runCatching { jpeg(JxlCoder.Convenience.reconstructJPEG(bytes), hardware) }.getOrNull() else null
        glowing ?: JxlCoder.decode(bytes)
    }.getOrNull()

    private fun jpeg(bytes: ByteArray, hardware: Boolean): Bitmap? =
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { if (hardware) inPreferredConfig = Bitmap.Config.HARDWARE })
}
