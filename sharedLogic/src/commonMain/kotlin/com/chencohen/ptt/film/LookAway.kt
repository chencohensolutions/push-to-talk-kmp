package com.chencohen.ptt.film

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Whether the phone still points at what was tapped for focus and light, at [zoom] times: once it has pointed elsewhere for
 * a moment, the tap is over and the whole picture is measured again. Without this a tap on something dark went on deciding
 * the light of whatever came after it (hen, 2026-12-22: "over exposed or too dimmed").
 */
class LookAway(zoom: Float) {
    // About a third of what the picture is wide: the place tapped is near its edge by then, or out of it.
    private val limit = (WIDE / zoom).coerceIn(LEAST, WIDE)
    private var from: FloatArray? = null
    private var sinceMs: Long? = null

    /** The phone's turn at [nowMs] as a unit quaternion's x, y and z (Android's rotation vector); true once it looks elsewhere. */
    fun turned(x: Float, y: Float, z: Float, nowMs: Long): Boolean {
        val w = sqrt((1 - x * x - y * y - z * z).coerceAtLeast(0f))
        // Where the phone's back points: turning it about that line changes what is upright, not what is seen.
        val to = floatArrayOf(2 * (x * z + w * y), 2 * (y * z - w * x), 1 - 2 * (x * x + y * y))
        val was = from ?: run { from = to; return false }
        val angle = acos((was[0] * to[0] + was[1] * to[1] + was[2] * to[2]).coerceIn(-1f, 1f)) * 180 / PI.toFloat()
        if (angle <= limit) {
            sinceMs = null
            return false
        }
        val since = sinceMs ?: nowMs.also { sinceMs = it }
        return nowMs - since >= HOLD_MS
    }

    companion object {
        /** Degrees, at zoom 1. */
        private const val WIDE = 24f
        private const val LEAST = 3f

        /** A knock or a quick look aside doesn't count. */
        const val HOLD_MS = 700L

        /** How much of the picture's width a tap sets the focus by, and how much the light: by the little spot alone the light swung too far. */
        const val FOCUS_SHARE = 0.1f
        const val LIGHT_SHARE = 0.35f
    }
}
