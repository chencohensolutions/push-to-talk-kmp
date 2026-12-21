package com.chencohen.ptt.film

import kotlin.math.abs
import kotlin.math.round

/**
 * A camera slider's scale, for focus, light and colour (2026-12-22, hen: "tappable to set exactly on the scale, and
 * also with gestures left and right to tweak the current value more or less"). A tap sets the value under the finger;
 * a drag, from anywhere on it, moves the value it has by [DRAG] of the finger's way, so small changes are easy.
 * Values go by [step]; [rest], when there is one, is the middle a finger catches on (0: as the camera has it).
 */
class HandScale(val min: Float, val max: Float, val step: Float, val rest: Float?) {
    /** The value at [at], 0 the scale's left end and 1 its right. */
    fun tapped(at: Float): Float = settled(min + (max - min) * at.coerceIn(0f, 1f))

    /** Where [value] is on the scale, 0 to 1. */
    fun place(value: Float): Float = ((value - min) / (max - min)).coerceIn(0f, 1f)

    /**
     * The value while a drag goes on: [from] as it began, [moved] the finger's whole way since, as a share of the
     * scale's width (left is less). Counted from the beginning, so slow drags aren't lost between steps.
     */
    fun dragged(from: Float, moved: Float): Float = settled((from + (max - min) * moved * DRAG).coerceIn(min, max))

    /** Where a finger feels a tick: the ends and [rest]. */
    fun ticks(value: Float): Boolean = value == min || value == max || value == rest

    private fun settled(value: Float): Float {
        if (rest != null && abs(value - rest) <= (max - min) * CATCH) return rest
        return (min + round((value - min) / step) * step).coerceIn(min, max)
    }

    companion object {
        /** A drag across the whole scale changes the value by this much of it. */
        const val DRAG = 0.4f

        /** How near [rest] counts as on it, as a share of the scale. */
        const val CATCH = 0.02f
    }
}
