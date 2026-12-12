package com.chencohen.ptt.media

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * The viewer's zoom rules without any drawing (2026-12-01, hen: iOS's viewer, as Android's ViewerZoom.kt): a picture
 * of shape [ratio] (width over height) fitted in a [viewW] x [viewH] screen, whose longer side has [pixelSide] pixels of
 * its own (0: not known). A zoom is [scale] times the fitted size (1 is fitted) moved by an offset in screen pixels from
 * the screen's centre. The screens do the gestures and the animation; every number they use comes from here.
 */
class ZoomMath(val viewW: Float, val viewH: Float, ratio: Float, val pixelSide: Int) {
    val fittedW: Float
    val fittedH: Float

    init {
        if (viewH <= 0f || viewW <= 0f || ratio <= 0f) {
            fittedW = 0f
            fittedH = 0f
        } else if (viewW / viewH > ratio) {
            fittedW = viewH * ratio
            fittedH = viewH
        } else {
            fittedW = viewW
            fittedH = viewW / ratio
        }
    }

    private val laidOut get() = fittedW > 0f && fittedH > 0f

    /** The scale at which the picture exactly fills the screen. */
    val fill: Float get() = if (laidOut) max(viewW / fittedW, viewH / fittedH) else 1f

    private val original: Float get() = if (laidOut && pixelSide > 0) pixelSide / max(fittedW, fittedH) else 1f

    /** Twice past the original's own pixels, and never less than filling the screen. */
    val maxScale: Float get() = if (!laidOut) 1f else max(max(2 * original, fill), 1f)

    /** Fitted, filling the screen and the original's own size: what a pinch snaps to (those too close are left out). */
    val levels: List<Float> get() {
        if (!laidOut) return listOf(1f)
        return listOf(1f, fill, original).filter { it >= 1f && it <= maxScale }.sorted()
            .fold(emptyList()) { kept, level -> if (kept.isNotEmpty() && level < kept.last() * SNAP_APART) kept else kept + level }
    }

    /** An offset inside the picture's edges: a side smaller than the screen stays centred. */
    fun clampX(x: Float, scale: Float): Float {
        val limit = max(0f, (fittedW * scale - viewW) / 2)
        return x.coerceIn(-limit, limit)
    }

    fun clampY(y: Float, scale: Float): Float {
        val limit = max(0f, (fittedH * scale - viewH) / 2)
        return y.coerceIn(-limit, limit)
    }

    /** A zoom: its scale and offset. */
    class Zoom(val scale: Float, val x: Float, val y: Float)

    /**
     * A pinch or a drag in progress: [zoom] times bigger around [focusX], [focusY] (from the screen's centre), moved by
     * [panX], [panY]. Below fitted is allowed while pinching (it springs back); past the maximum is not.
     */
    fun transform(scale: Float, x: Float, y: Float, focusX: Float, focusY: Float, zoom: Float, panX: Float, panY: Float): Zoom {
        val next = (scale * zoom).coerceIn(0.7f, maxScale)
        val k = next / scale
        return Zoom(next, clampX(focusX - (focusX - x) * k + panX, next), clampY(focusY - (focusY - y) * k + panY, next))
    }

    /** The zoom a gesture ends in when it holds [scale] around [focusX], [focusY]: that scale kept, zoomed in or out to [target]. */
    fun zoomTo(target: Float, scale: Float, x: Float, y: Float, focusX: Float, focusY: Float): Zoom {
        val k = target / scale
        return Zoom(target, clampX(focusX - (focusX - x) * k, target), clampY(focusY - (focusY - y) * k, target))
    }

    /** Where fingers lifted after a pinch settle: fitted when smaller, else the level within 15% of [scale], else null (stay). */
    fun settleScale(scale: Float): Float? {
        if (scale < 1f) return 1f
        val near = levels.minByOrNull { abs(ln(scale / it)) } ?: return null
        return near.takeIf { abs(ln(scale / it)) < ln(SNAP) && abs(scale - it) > 0.001f }
    }

    /** The scale a double tap goes to: fitted when zoomed (or laid out wrongly), else exactly filling the screen. */
    fun doubleTapScale(scale: Float): Float {
        if (!laidOut || scale > 1.01f) return 1f
        return if (fill > 1.02f) fill else 1f
    }

    /**
     * The part of the picture on screen as fractions (left, top, right, bottom) of its width and height, for the minimap
     * and for decoding the detail again; widened by [margin] of its size on each side.
     */
    fun visible(scale: Float, x: Float, y: Float, margin: Float): FloatArray? {
        if (!laidOut) return null
        val cx = viewW / 2
        val cy = viewH / 2
        val photoLeft = cx - fittedW / 2
        val photoTop = cy - fittedH / 2
        fun across(px: Float) = (cx + (px - cx - x) / scale - photoLeft) / fittedW
        fun down(py: Float) = (cy + (py - cy - y) / scale - photoTop) / fittedH
        val left = across(0f)
        val right = across(viewW)
        val top = down(0f)
        val bottom = down(viewH)
        val dx = (right - left) * margin
        val dy = (bottom - top) * margin
        val out = floatArrayOf(
            min(max(left - dx, 0f), 1f), min(max(top - dy, 0f), 1f), min(max(right + dx, 0f), 1f), min(max(bottom + dy, 0f), 1f),
        )
        return if (out[2] > out[0] && out[3] > out[1]) out else null
    }

    companion object {
        /** Let go within 15% of a level and it snaps there. */
        const val SNAP = 1.15f
        private const val SNAP_APART = 1.05f
    }
}
