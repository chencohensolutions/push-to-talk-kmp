package com.chencohen.ptt.media

/**
 * The small picture over a video's bar while a finger moves it (hen, 2026-12-22: "in full screen i want to see a small
 * thumbnail when seeking above the ticker"), and the 15 seconds back and on: which moments get a picture, how large it is
 * and where it stands.
 */
object SeekPicture {
    /** The room a picture may take, in dp: an upright video fills the height, a wide one the width. */
    const val WIDE = 132f
    const val TALL = 135f

    const val SKIP_MS = 15_000L

    /** The moments [ms] of a video [lengthMs] long is near enough to: about 200 pictures over the bar, two a second at most. */
    fun moment(ms: Long, lengthMs: Long): Long {
        val step = (lengthMs / 200).coerceIn(500, 10_000)
        return ((ms + step / 2) / step * step).coerceIn(0, maxOf(0, lengthMs - 1))
    }

    /** Width and height in dp for a video of [shape] (width over height; 0: not known, taken as upright). */
    fun size(shape: Float): Pair<Float, Float> {
        val s = (if (shape > 0) shape else 9f / 16).coerceIn(0.4f, 3f)
        val width = minOf(WIDE, TALL * s)
        return width to width / s
    }

    /** The left of something [width] wide centred on [dot], kept between [from] and [to]. */
    fun left(dot: Float, width: Float, from: Float, to: Float): Float =
        if (to - from <= width) from + (to - from - width) / 2 else (dot - width / 2).coerceIn(from, to - width)

    /** Where [by] from [at] is; null: past the end of a film still filmed ([going]), which is live. */
    fun skip(at: Long, by: Long, lengthMs: Long, going: Boolean): Long? {
        val to = at + by
        return if (going && by > 0 && to >= lengthMs) null else to.coerceIn(0, maxOf(0, lengthMs - 1))
    }
}
