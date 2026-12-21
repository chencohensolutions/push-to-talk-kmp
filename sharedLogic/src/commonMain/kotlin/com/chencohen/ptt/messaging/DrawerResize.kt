package com.chencohen.ptt.messaging

/**
 * The floating chat's height set by hand on its grabber (2026-12-21, hen: "in floating chat window i want to be able
 * to resize the window with the grabber"). The drawer follows the finger 1:1, by the screen's own coordinates, between
 * [least] (its header and writing row, and the videos' row while a camera is on: no messages) and [most] (the
 * keyboard's top, or above the navigation bar, less a gap), with no snapping. Pulled up on past [least] by [CLOSE_DP],
 * or flung up, it closes into the pill. The height is kept as a share of the screen, for every chat and across
 * restarts; a drawer that came by itself for a new message keeps its compact size until it is resized.
 */
object DrawerResize {
    /** How far past its least height a pull up closes it (dp). */
    const val CLOSE_DP = 48f
    /** A flick up this fast closes it (dp a second). */
    const val FLING_DP_S = 1_200f

    /** The most it may be, in pixels, from its [top] on the [screen]: clear of the [keyboard] (0 closed) or the [navBar], less [gap]. */
    fun most(screen: Int, top: Int, keyboard: Int, navBar: Int, gap: Int): Int =
        (screen - top - maxOf(keyboard, navBar) - gap).coerceAtLeast(0)

    /** The height for a pull of [dy] pixels (down is positive) from [start], between [least] and [most]. */
    fun height(start: Int, dy: Float, least: Int, most: Int): Int =
        (start + dy).toInt().coerceIn(least, maxOf(least, most))

    /** How far past [least] the finger has gone up (pixels, 0 or more): the drawer goes up with it by that much. */
    fun beyond(start: Int, dy: Float, least: Int): Float = (least - (start + dy)).coerceAtLeast(0f)

    /**
     * Let go: it closes when pulled [beyond] its least by [CLOSE_DP], or flung up ([velocity] in dp a second, up
     * negative) once it is at its least ([atLeast]); a quick pull that only makes it smaller doesn't close it.
     */
    fun closes(beyondDp: Float, velocity: Float, atLeast: Boolean): Boolean =
        beyondDp >= CLOSE_DP || (atLeast && velocity <= -FLING_DP_S)

    /** The height kept: a share of the [screen]; null for none. */
    fun share(height: Int, screen: Int): Float? = if (screen <= 0 || height <= 0) null else height.toFloat() / screen

    /** The height a kept [share] gives on this [screen], or null with none kept. */
    fun fromShare(share: Float?, screen: Int): Int? = share?.takeIf { it > 0f && screen > 0 }?.let { (it * screen).toInt() }
}
