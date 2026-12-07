package com.chencohen.ptt.face

import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Where a face sits in its picture (2026-12-07, hen: "center the face in the circle so the eyes of every face will be at
 * the same position in the circle and make the face big enough to fit the circle, same face size for all"): the photo
 * is turned so the eyes are level, scaled so they are [EYE_DIST] of the picture apart, and moved so the point between
 * them is at the middle, [EYE_Y] from the top. A tilted head comes out upright. Without eyes found, the old crop: the
 * face's box, 1.9 times its size, a little above its middle.
 */
data class FaceFrame(
    /** The photo's point that lands on the picture's [toX], [toY]. */
    val fromX: Float,
    val fromY: Float,
    /** Degrees the photo turns (clockwise on screen) around that point. */
    val turn: Float,
    val scale: Float,
    val toX: Float,
    val toY: Float,
) {
    /** Where the photo's point ([x], [y]) is in the picture. */
    fun map(x: Float, y: Float): Pair<Float, Float> {
        val r = turn * kotlin.math.PI.toFloat() / 180f
        val dx = x - fromX
        val dy = y - fromY
        val c = kotlin.math.cos(r)
        val s = kotlin.math.sin(r)
        return toX + (dx * c - dy * s) * scale to toY + (dx * s + dy * c) * scale
    }

    companion object {
        /** The eyes' distance, as a part of the picture's side: the head (hair to chin, about 3.8 of it) fills it. */
        const val EYE_DIST = 0.25f

        /** How far down the picture the eyes are. */
        const val EYE_Y = 0.45f

        /** A face narrower than this, in the photo's pixels, is too small to draw well. */
        const val MIN_FACE = 64

        /** The frame for a picture [size] px square, from the two eyes' middles (in any order), in the photo's pixels. */
        fun fromEyes(ax: Float, ay: Float, bx: Float, by: Float, size: Int): FaceFrame {
            // The eye on the left of the photo first, so a level face has no turn.
            val (lx, ly, rx, ry) = if (ax <= bx) listOf(ax, ay, bx, by) else listOf(bx, by, ax, ay)
            val dist = max(hypot(rx - lx, ry - ly), 1f)
            val angle = atan2(ry - ly, rx - lx) * 180f / kotlin.math.PI.toFloat()
            return FaceFrame((lx + rx) / 2, (ly + ry) / 2, -angle, EYE_DIST * size / dist, size / 2f, EYE_Y * size)
        }

        /** The old crop, for a face whose eyes weren't found: its box ([left], [top], [width], [height]). */
        fun fromBox(left: Float, top: Float, width: Float, height: Float, size: Int): FaceFrame {
            val side = max(width, height) * 1.9f
            return FaceFrame(left + width / 2, top + height / 2 - height * 0.12f, 0f, size / side, size / 2f, size / 2f)
        }

        /**
         * Which of the faces found ([boxes]: left, top, width, height) a tap at ([x], [y]) picks: one the tap is inside,
         * the nearest centre where they overlap; -1: none.
         */
        fun hit(boxes: List<List<Float>>, x: Float, y: Float): Int {
            var best = -1
            var bestDist = Float.MAX_VALUE
            for ((i, b) in boxes.withIndex()) {
                val (l, t, w, h) = b
                // A little around the face counts too: faces are small targets in a group photo.
                val pad = min(w, h) * 0.15f
                if (x < l - pad || x > l + w + pad || y < t - pad || y > t + h + pad) continue
                val d = hypot(x - (l + w / 2), y - (t + h / 2))
                if (d < bestDist) { best = i; bestDist = d }
            }
            return best
        }
    }
}
