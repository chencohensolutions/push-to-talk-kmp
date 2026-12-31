package com.chencohen.ptt.media

import com.chencohen.ptt.messaging.CropContent
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Crop and focus's 1:1 (2026-12-31, hen: "add 1:1 ratio square assistant to crop into square"; "the auto square crop should be
 * centered in the image or video as much bigger as can fit the image"): the largest square in a picture of w by h pixels,
 * and a crop that stays a square as its lines are dragged. A crop is in parts of each side of the picture, so a square is one
 * in pixels only. A point of interest that was set stays inside. w and h are known (over 0).
 */
object CropSquare {
    /** [crop] made the largest square there is, in the picture's middle. */
    fun largest(crop: CropContent, w: Int, h: Int): CropContent {
        val side = minOf(w, h).toFloat()
        return at(crop, w, h, (w - side) / 2, (h - side) / 2, side)
    }

    /** Whether [crop] trims the picture, and to a square. */
    fun isOne(crop: CropContent, w: Int, h: Int): Boolean {
        if (w <= 0 || h <= 0 || crop.top + crop.bottom + crop.left + crop.right == 0) return false
        val across = w * parts(crop.keptWidth)
        val down = h * parts(crop.kept)
        // A crop's own steps, a ten-thousandth of a side, and the rounding at both ends.
        return abs(across - down) <= 2f * maxOf(w, h) / CropContent.WHOLE
    }

    /** The side of square [crop] in the picture's pixels. */
    fun side(crop: CropContent, w: Int): Float = w * parts(crop.keptWidth)

    /** [side] as near as a square in the picture may be: not over its shorter side, nor under what a crop has to keep. */
    fun allowed(side: Float, w: Int, h: Int): Float {
        val most = minOf(w, h).toFloat()
        return side.coerceIn(minOf(most, maxOf(w, h) * parts(CropContent.MIN_KEPT)), most)
    }

    /**
     * Square [crop] with its top line dragged ([byTop]), else its bottom one, until it is [side] high: the other line
     * stays, the sides open or close alike round their middle, and it slides aside where the picture ends.
     */
    fun dragged(crop: CropContent, w: Int, h: Int, side: Float, byTop: Boolean): CropContent {
        val top = h * parts(crop.top)
        val bottom = h * parts(CropContent.WHOLE - crop.bottom)
        val to = minOf(allowed(side, w, h), if (byTop) bottom else h - top)
        val middle = w * (parts(crop.left) + parts(CropContent.WHOLE - crop.right)) / 2
        return at(crop, w, h, middle - to / 2, if (byTop) bottom - to else top, to)
    }

    /** Square [crop] of a picture of [w] by [h], as large in its room and as far along it in one of [toW] by [toH]. */
    fun sameIn(crop: CropContent, w: Int, h: Int, toW: Int, toH: Int): CropContent {
        val side = side(crop, w)
        val to = allowed(side / minOf(w, h) * minOf(toW, toH), toW, toH)
        fun along(from: Float, room: Float) = if (room < 1f) 0.5f else (from / room).coerceIn(0f, 1f)
        return at(crop, toW, toH, along(w * parts(crop.left), w - side) * (toW - to), along(h * parts(crop.top), h - side) * (toH - to), to)
    }

    private fun parts(of: Int) = of.toFloat() / CropContent.WHOLE

    private fun at(crop: CropContent, w: Int, h: Int, left: Float, top: Float, side: Float): CropContent {
        val across = (side / w * CropContent.WHOLE).roundToInt().coerceIn(1, CropContent.WHOLE)
        val down = (side / h * CropContent.WHOLE).roundToInt().coerceIn(1, CropContent.WHOLE)
        val l = (left / w * CropContent.WHOLE).roundToInt().coerceIn(0, CropContent.WHOLE - across)
        val t = (top / h * CropContent.WHOLE).roundToInt().coerceIn(0, CropContent.WHOLE - down)
        val made = crop.copy(top = t, bottom = CropContent.WHOLE - t - down, left = l, right = CropContent.WHOLE - l - across)
        return if (!made.hasFocus) made else made.copy(focusX = made.focusX.coerceIn(l, l + across), focusY = made.focusY.coerceIn(t, t + down))
    }
}
