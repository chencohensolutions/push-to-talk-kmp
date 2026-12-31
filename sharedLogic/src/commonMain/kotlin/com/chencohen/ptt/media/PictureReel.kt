package com.chencohen.ptt.media

import kotlin.math.roundToInt

/**
 * A strip of small pictures as a reel under a ring that stays in its middle (2026-12-31, hen: "makes the selected image at the
 * middle of the screen and swiping will move the reel below the rectangle, when release the swipe the strip should snap as the
 * selected image in the middle"). The pictures are [widths] wide, side by side. How far the reel is moved is its offset: how
 * much of it, from its beginning, is past the middle. A place is a picture's number; 1.5 is halfway from the second to the
 * third. Offsets and lefts are counted from the reel's beginning: the left, in Hebrew the right.
 */
class PictureReel(private val widths: List<Int>) {
    private val starts = widths.runningFold(0) { all, w -> all + w }

    val isEmpty: Boolean get() = widths.isEmpty()

    private fun centre(i: Int): Float = starts[i] + widths[i] / 2f

    /** The offset that has [place] in the middle: a picture's own centre, or between two as far as it is between them. */
    fun offset(place: Float): Float = between(place, ::centre)

    /** The ring's width at [place]: the picture's under it, turning from one's into the next one's between them. */
    fun ring(place: Float): Float = between(place) { widths[it].toFloat() }

    /** The place in the middle at [offset]; past either end, the first or the last. */
    fun place(offset: Float): Float {
        if (isEmpty) return 0f
        for (i in 1..widths.lastIndex) {
            val before = centre(i - 1)
            if (offset < centre(i)) return i - 1 + ((offset - before) / (centre(i) - before)).coerceAtLeast(0f)
        }
        return widths.lastIndex.toFloat()
    }

    /** The picture that comes to the middle when the reel is let go and would stop at [offset]: the nearest one. */
    fun stop(offset: Float): Int = place(offset).roundToInt()

    /** The offset after a finger moved [by] to the right from [offset]; the ends stop at the middle. In Hebrew ([mirrored]) the reel goes the other way. */
    fun dragged(offset: Float, by: Float, mirrored: Boolean): Float =
        if (isEmpty) 0f else (offset + if (mirrored) by else -by).coerceIn(centre(0), centre(widths.lastIndex))

    /** Where picture [i] begins in a strip [room] wide whose middle has [offset] of the reel. */
    fun begins(i: Int, offset: Float, room: Int): Float = room / 2f - offset + starts[i]

    /** The pictures that show in a strip [room] wide at [offset], and those as near as [spare] to it. */
    fun seen(offset: Float, room: Int, spare: Int): IntRange {
        val on = widths.indices.filter { begins(it, offset, room) < room + spare && begins(it, offset, room) + widths[it] > -spare }
        return if (on.isEmpty()) IntRange.EMPTY else on.first()..on.last()
    }

    private inline fun between(place: Float, of: (Int) -> Float): Float {
        if (isEmpty) return 0f
        val at = place.coerceIn(0f, widths.lastIndex.toFloat())
        val before = at.toInt()
        val after = minOf(before + 1, widths.lastIndex)
        return of(before) + (of(after) - of(before)) * (at - before)
    }

    companion object {
        /** Page [at] of a viewer as a place in its strip, which leaves page [without] out (a file; under 0: none). */
        fun skipping(at: Float, without: Int): Float = if (without < 0) at else at - (at - without + 1f).coerceIn(0f, 1f)

        /** The viewer's page of picture [at] of its strip, which leaves page [without] out: the way back from [skipping]. */
        fun page(at: Int, without: Int): Int = if (without < 0 || at < without) at else at + 1

        /**
         * How far a picture [long] in a screen [room] long goes aside for a reel at the end of it (Journal's: "the photo is centred
         * between"): to the middle of what [before] and [after] leave, or nowhere when it doesn't fit in that.
         */
        fun aside(long: Float, room: Float, before: Float, after: Float): Float = if (long <= room - before - after) (before - after) / 2 else 0f
    }
}
