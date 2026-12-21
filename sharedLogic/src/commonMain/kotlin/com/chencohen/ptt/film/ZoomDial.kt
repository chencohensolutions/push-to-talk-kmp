package com.chencohen.ptt.film

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.round

/**
 * The zoom's scale, from [min] to [max]: each doubling takes the same room, so 1 to 2 is as easy to set as 5 to 10. It
 * catches on the [STEPS] and on both ends. Touched as [HandScale] is: a tap sets, a drag moves what it has.
 */
class ZoomDial(val min: Float, val max: Float) {
    /** The zooms with their own number on the scale. */
    val steps: List<Float> = (listOf(min) + STEPS.filter { it > min && it < max } + max).distinct()

    /** Where [zoom] is on the scale, 0 to 1. */
    fun place(zoom: Float): Float = if (max <= min) 0f else (ln(zoom.coerceIn(min, max) / min) / ln(max / min))

    fun tapped(at: Float): Float = settled(at.coerceIn(0f, 1f))

    fun dragged(from: Float, moved: Float): Float = settled((place(from) + moved * HandScale.DRAG).coerceIn(0f, 1f))

    /** Two fingers on the picture: [by] is how much further apart they are now than when [from] was the zoom. */
    fun pinched(from: Float, by: Float): Float = (from * by).coerceIn(min, max)

    /** Where a finger feels a tick. */
    fun ticks(zoom: Float): Boolean = zoom in steps

    private fun settled(at: Float): Float {
        steps.firstOrNull { abs(place(it) - at) <= HandScale.CATCH }?.let { return it }
        return (round(min * exp(at * ln(max / min)) * 20) / 20).coerceIn(min, max)
    }

    companion object {
        val STEPS = listOf(1f, 2f, 3f, 5f, 10f)

        /** "2.4×", "1×", ".6×". */
        fun words(zoom: Float): String {
            val tenths = round(zoom * 10).toInt()
            return (if (tenths < 10) "" else "${tenths / 10}") + (if (tenths % 10 == 0) "" else ".${tenths % 10}") + "×"
        }
    }
}
