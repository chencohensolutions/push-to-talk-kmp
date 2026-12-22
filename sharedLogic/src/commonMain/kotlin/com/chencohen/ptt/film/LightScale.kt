package com.chencohen.ptt.film

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * The scale of ISO and of the shutter's time, from [min] to [max]: twice the light takes the same room everywhere.
 * More is brighter on both. A camera without light by hand has neither.
 */
class LightScale(val min: Double, val max: Double) {
    fun tapped(at: Float): Double = (min * exp(at.coerceIn(0f, 1f) * ln(max / min))).coerceIn(min, max)

    fun place(value: Double): Float = if (max <= min) 0f else (ln(value.coerceIn(min, max) / min) / ln(max / min)).toFloat()

    /** Where a finger feels a tick. */
    fun ends(at: Float): Boolean = at <= 0f || at >= 1f

    companion object {
        private const val SECOND = 1_000_000_000.0

        /** The shutter can't be open longer than one picture's time. */
        fun shutter(range: LongRange, fps: Int) = LightScale(range.first.toDouble(), minOf(range.last.toDouble(), SECOND / fps).coerceAtLeast(range.first.toDouble()))

        /** "1/60". */
        fun words(shutter: Long): String = "1/${(SECOND / shutter).roundToInt()}"

        /** For a small button: "1/60", "1/20k". */
        fun short(shutter: Long): String {
            val part = (SECOND / shutter).roundToInt()
            return if (part < 10_000) "1/$part" else "1/${(part / 1000.0).roundToInt()}k"
        }
    }
}
