package com.chencohen.ptt.film

import kotlin.math.roundToInt

/** How long the phone's free space lasts while filming, and the words for it. */
object FilmRoom {
    /** Never filmed into: at this much left the film ends by itself. */
    const val KEPT = 3_000_000_000L

    /** From here down the time left is shown, and further down it is urgent. */
    const val SHORT = 15 * 60L
    const val URGENT = 5 * 60L

    /** Seconds of film [free] bytes hold at [bitsPerSecond], everything that is written together. */
    fun seconds(free: Long, bitsPerSecond: Long): Long = if (bitsPerSecond <= 0) 0 else (free - KEPT).coerceAtLeast(0) * 8 / bitsPerSecond

    /** What an hour of a film at [bitsPerSecond] weighs, sound and all, in whole GB. */
    fun gbAnHour(bitsPerSecond: Long): Int = ((bitsPerSecond + SOUND) * 3600.0 / 8 / 1_000_000_000).roundToInt()

    /** "2 h 10 min", "12 min". */
    fun words(seconds: Long): String = if (seconds >= 3600) "${seconds / 3600} h ${seconds % 3600 / 60} min" else "${seconds / 60} min"

    /** A film's length: "12:40", "1:02:05". */
    fun clock(seconds: Int): String {
        val rest = "${two(seconds / 60 % 60)}:${two(seconds % 60)}"
        return if (seconds >= 3600) "${seconds / 3600}:$rest" else rest.removePrefix("0")
    }

    private fun two(n: Int) = n.toString().padStart(2, '0')

    /** The original's sound. */
    const val SOUND = 512_000L
}
