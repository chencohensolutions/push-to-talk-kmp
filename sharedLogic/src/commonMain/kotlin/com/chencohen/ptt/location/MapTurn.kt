package com.chencohen.ptt.location

import kotlin.math.abs
import kotlin.math.exp

/**
 * How the live map turns with the phone (2026-12-31, hen: "add an option to rotate the map consistently with compass so i
 * could navigate more easily, I'll point to that direction and procceed"): what is ahead of the phone is up. The compass
 * trembles by a degree or two in a still hand and jumps now and then: the map goes after it softly, and stands until the
 * phone has really turned. [shown]: what the map shows as it begins, in degrees from north.
 */
class MapTurn(shown: Float = 0f) {
    /** What is up on the map now, 0 to 360. */
    var shown: Float = shown
        private set

    private var going = false
    private var last = 0L

    /** The phone points to [heading] at [now] (any steady clock); what is up on the map then. */
    fun take(heading: Float, now: Long): Float {
        val passed = if (last == 0L) FIRST_MS else (now - last).coerceAtLeast(0)
        last = now
        val left = way(shown, heading)
        if (!going && abs(left) < STARTS) return shown
        val step = (left * (1 - exp(-passed / SOFT_MS))).toFloat()
        shown = Geo.turn((shown + step).toDouble()).toFloat()
        going = abs(left - step) > STOPS
        return shown
    }

    companion object {
        /** Turned less than this, the map stands. */
        const val STARTS = 3f

        /** Once it goes, it goes on until it is this near. */
        const val STOPS = 0.5f

        /** Two thirds of the way in this long, however often the compass speaks. */
        const val SOFT_MS = 150.0
        private const val FIRST_MS = 20L

        /** The short way round from [from] to [to], in degrees: clockwise more than 0. */
        fun way(from: Float, to: Float): Float = (Geo.turn((to - from).toDouble() + 180) - 180).toFloat()
    }
}
