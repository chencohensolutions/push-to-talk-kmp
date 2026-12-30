package com.chencohen.ptt.media

import com.chencohen.ptt.messaging.CropContent
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The crop editor's rules without any drawing (2026-12-01, hen: iOS's crop editor, as Android's CropEditor.kt): a picture
 * of shape [ratio] ([itemW] x [itemH] pixels of its own) in a [boxW] x [boxH] area, with a frame across it. The frame
 * has a width ([frameW]) and a top ([frameTop]) on screen; the picture is drawn behind it so the part [CropContent]
 * keeps is exactly in the frame. A drag on the frame's top or bottom line trims, a drag elsewhere moves the picture
 * under the frame, a pinch zooms in so the sides are trimmed too, a tap sets the point of interest; letting go glides
 * frame and picture so the frame is in the middle and as wide as the screen whenever the kept shape fits. The screens
 * (Compose, SwiftUI) draw what this says and pass the fingers in.
 */
class CropMath(val boxW: Float, val boxH: Float, val ratio: Float, val itemW: Int, val itemH: Int, val label: Float = 36f) {
    private val whole = CropContent.WHOLE.toFloat()

    /** What a drag that began at a given height does. */
    enum class Drag { TOP, BOTTOM, MOVE }

    /** The frame's width and top on screen; set by the screen from [fittedW] and [centred] and moved by the gestures. */
    var frameW: Float = boxW
        private set
    var frameTop: Float = 0f
        private set

    /** Starts (or restarts, after Reset) with the frame as [crop] wants it. */
    fun reset(crop: CropContent) {
        frameW = fittedW(crop)
        frameTop = centred(crop)
    }

    /** The frame's width: the screen's whenever the kept part's shape lets it fit in the height. */
    fun fittedW(c: CropContent): Float =
        minOf(boxW, (boxH - 2 * label).coerceAtLeast(boxH / 2) * ratio * c.keptWidth.coerceAtLeast(1) / c.kept.coerceAtLeast(1))

    fun frameLeft(): Float = (boxW - frameW) / 2

    fun drawnW(c: CropContent): Float = frameW * whole / c.keptWidth.coerceAtLeast(1)

    fun drawnH(c: CropContent): Float = drawnW(c) / ratio

    fun frameH(c: CropContent): Float = drawnH(c) * c.kept / whole

    /** Where the frame's top is when it is in the middle of the area. */
    fun centred(c: CropContent): Float = (boxH - frameH(c)) / 2

    /** The whole picture's left and top on screen, and its size ([drawnW], [drawnH]). */
    fun imageLeft(c: CropContent): Float = frameLeft() - drawnW(c) * c.left / whole

    fun imageTop(c: CropContent): Float = frameTop - drawnH(c) * c.top / whole

    /** Where a finger that went down at [y] grabs: a line near it, else the picture. */
    fun hit(y: Float, c: CropContent, grab: Float = 40f): Drag {
        val top = frameTop
        val bottom = frameTop + frameH(c)
        return when {
            abs(y - top) <= grab && abs(y - top) <= abs(y - bottom) -> Drag.TOP
            abs(y - bottom) <= grab -> Drag.BOTTOM
            else -> Drag.MOVE
        }
    }

    /** One finger moved by [dx], [dy] in a drag that [mode] says what it is. */
    fun drag(mode: Drag, c: CropContent, dx: Float, dy: Float): CropContent {
        val most = (CropContent.WHOLE - CropContent.MIN_KEPT).toFloat()
        val dh = drawnH(c)
        val dw = drawnW(c)
        val d = dy / dh * whole
        fun keepFocus(n: CropContent) = if (n.hasFocus) n.copy(focusY = n.focusY.coerceIn(n.top, CropContent.WHOLE - n.bottom)) else n
        return when (mode) {
            Drag.TOP -> {
                // The line follows the finger over a picture that stays put.
                val t = (c.top + d).coerceIn(0f, most - c.bottom).coerceAtLeast(c.top - frameTop / dh * whole)
                frameTop += (t - c.top) / whole * dh
                keepFocus(c.copy(top = t.roundToInt()))
            }
            Drag.BOTTOM -> {
                val room = (boxH - frameTop - frameH(c)) / dh * whole
                val b = (c.bottom - d).coerceIn(0f, most - c.top).coerceAtLeast(c.bottom - room)
                keepFocus(c.copy(bottom = b.roundToInt()))
            }
            Drag.MOVE -> {
                // The picture follows the finger under the frame.
                val my = (-d).coerceIn(-c.top.toFloat(), c.bottom.toFloat())
                val mx = (-dx / dw * whole).coerceIn(-c.left.toFloat(), c.right.toFloat())
                c.copy(top = (c.top + my).roundToInt(), bottom = (c.bottom - my).roundToInt(), left = (c.left + mx).roundToInt(), right = (c.right - mx).roundToInt())
            }
        }
    }

    /** A pinch: [zoom] times, around [cx], [cy] on screen, the centre moving by [panX], [panY]. The picture grows under a frame that keeps its size. */
    fun pinch(c: CropContent, zoom: Float, cx: Float, cy: Float, panX: Float, panY: Float): CropContent {
        val dw = drawnW(c)
        val dh = drawnH(c)
        val left = frameLeft() - dw * c.left / whole
        val top = frameTop - dh * c.top / whole
        val fh = frameH(c)
        var kw = (c.keptWidth / zoom).coerceIn(CropContent.MIN_KEPT.toFloat(), whole)
        var kh = (c.kept * kw / c.keptWidth.coerceAtLeast(1)).coerceAtMost(whole)
        if (kh < CropContent.MIN_KEPT) { kh = CropContent.MIN_KEPT.toFloat(); kw = c.keptWidth * kh / c.kept.coerceAtLeast(1) }
        val dw2 = frameW * whole / kw
        val dh2 = dw2 / ratio
        val u = (cx - left) / dw
        val v = (cy - top) / dh
        val left2 = cx + panX - u * dw2
        val top2 = cy + panY - v * dh2
        val l = ((frameLeft() - left2) / dw2 * whole).coerceIn(0f, whole - kw)
        val t = ((frameTop - top2) / dh2 * whole).coerceIn(0f, whole - kh)
        // A frame taller than the picture now shows: it shrinks to it.
        val khShown = minOf(kh, fh / dh2 * whole)
        var next = c.copy(left = l.roundToInt(), right = (whole - kw - l).roundToInt().coerceAtLeast(0), top = t.roundToInt(), bottom = (whole - khShown - t).roundToInt().coerceAtLeast(0))
        if (next.hasFocus) next = next.copy(focusX = next.focusX.coerceIn(next.left, CropContent.WHOLE - next.right), focusY = next.focusY.coerceIn(next.top, CropContent.WHOLE - next.bottom))
        return next
    }

    /** A tap at [x], [y] sets the point of interest. */
    fun tap(c: CropContent, x: Float, y: Float): CropContent {
        val left = imageLeft(c)
        val top = imageTop(c)
        val fx = ((x - left) / drawnW(c) * whole).roundToInt().coerceIn(c.left, CropContent.WHOLE - c.right)
        val fy = ((y - top) / drawnH(c) * whole).roundToInt().coerceIn(c.top, CropContent.WHOLE - c.bottom)
        return c.copy(focusX = fx, focusY = fy, hasFocus = true)
    }

    /** After a gesture: the width and top the frame glides to (set by [glideTo]); null when it is there already. */
    fun glideTarget(c: CropContent): FloatArray? {
        val toW = fittedW(c)
        val toTop = (boxH - toW * c.kept / (c.keptWidth.coerceAtLeast(1) * ratio)) / 2
        return if (abs(toTop - frameTop) > 0.5f || abs(toW - frameW) > 0.5f) floatArrayOf(toW, toTop) else null
    }

    /** The frame is at [w] wide and [top] down (a step of the glide). */
    fun glideTo(w: Float, top: Float) {
        frameW = w
        frameTop = top
    }

    /** The kept part's size in the original's own pixels. */
    fun sharpWidth(c: CropContent): Int = (itemW.toLong() * c.keptWidth / CropContent.WHOLE).toInt()

    fun sharpHeight(c: CropContent): Int = (itemH.toLong() * c.kept / CropContent.WHOLE).toInt()

    /** Narrower than a 1080p screen shows, though the original was wider: it is enlarged there. */
    fun blurry(c: CropContent): Boolean = itemW > SHARP_WIDTH && sharpWidth(c) < SHARP_WIDTH

    /** The widest screen (as its width, 1080 to 4320) the kept part fills without being enlarged; 0: none. */
    fun fills(c: CropContent): Int = SCREENS.lastOrNull { it <= sharpWidth(c) } ?: 0

    companion object {
        /** A preview this wide is what a 1080p screen shows. */
        const val SHARP_WIDTH = 1080
        val SCREENS = listOf(1080, 1440, 2160, 2880, 4320)
    }
}
