package com.chencohen.ptt.media

/**
 * Where the ring lies that marks the big picture in a strip of small ones (2026-12-31, hen: "make the rectangle move with
 * animation to selected image"): one ring, sliding from picture to picture and taking each one's width on the way, wherever
 * the strip has been scrolled to.
 */
object StripRing {
    /** A piece of the strip: from [left], [width] wide. */
    data class Span(val left: Float, val width: Float) {
        /** The same in a strip of [room] that begins at its right (Hebrew). */
        fun mirrored(room: Float) = Span(room - left - width, width)
    }

    /**
     * The place of picture [at] of pictures [widths] wide, side by side; 1.5 is halfway from the second to the third.
     * [seen]: one that is laid out now, which begins at [seenAt]; the others' places follow from it. Null: there is none.
     */
    fun at(at: Float, widths: List<Int>, seen: Int, seenAt: Int): Span? {
        if (seen !in widths.indices) return null
        val place = at.coerceIn(0f, widths.lastIndex.toFloat())
        val before = place.toInt()
        val after = minOf(before + 1, widths.lastIndex)
        val left = if (before >= seen) seenAt + sum(widths, seen, before) else seenAt - sum(widths, before, seen)
        val on = place - before
        return Span(left + widths[before] * on, widths[before] + (widths[after] - widths[before]) * on)
    }

    private fun sum(widths: List<Int>, from: Int, until: Int): Int {
        var all = 0
        for (i in from until until) all += widths[i]
        return all
    }

    /** Page [at] of a viewer as a place in its strip, which leaves page [without] out (a file; under 0: none). */
    fun skipping(at: Float, without: Int): Float = if (without < 0) at else at - (at - without + 1f).coerceIn(0f, 1f)
}
