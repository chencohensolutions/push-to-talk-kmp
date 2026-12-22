package com.chencohen.ptt.film

import kotlin.math.abs

/**
 * A camera slider's scale, for focus, light and colour (2026-12-22, hen: "tappable to set exactly on the scale, and
 * also with gestures left and right to tweak the current value more or less"). A tap sets the value under the finger;
 * a drag, from anywhere on it, moves the value's place as far as the finger goes, and a slide from its button does too
 * ([HandSlide]). There are no steps ("the sliders should
 * feel continuous", hen the same day): the camera takes the nearest value it has. [rest], when there is one, is the
 * middle a finger catches on (0: as the camera has it).
 */
class HandScale(val min: Float, val max: Float, val rest: Float?) {
    /** The value at [at], 0 the scale's left end and 1 its right. */
    fun tapped(at: Float): Float = settled(min + (max - min) * at.coerceIn(0f, 1f))

    /** Where [value] is on the scale, 0 to 1. */
    fun place(value: Float): Float = ((value - min) / (max - min)).coerceIn(0f, 1f)

    /** Where a finger feels a tick: the ends and [rest]. */
    fun ticks(value: Float): Boolean = value == min || value == max || value == rest

    private fun settled(value: Float): Float {
        if (rest != null && abs(value - rest) <= (max - min) * CATCH) return rest
        return value.coerceIn(min, max)
    }

    companion object {
        /** How near [rest] counts as on it, as a share of the scale. */
        const val CATCH = 0.012f
    }
}
