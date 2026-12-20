package com.chencohen.ptt.talk.live

/**
 * The one move between a pill at the top of the screen and the floating chat's drawer (2026-12-20, hen: "the entrance
 * of the floating chat window is with transparent to indicate clicking below, it shouldn't, also i want transition
 * between the pill and the floating chat window"):
 * - Opened by a tap ([solid]): the drawer is solid and takes touches from its first frame; only a drawer that comes
 *   by itself with an arriving message keeps the short see-through, untouchable arrival (OverlayArrival).
 * - With the tapped pill on screen ([morphs]): in [MS] the drawer's surface grows out of the pill's frame to its own
 *   ([surface], its corners from the pill's round ends to the drawer's, [corner]); the call's items travel from the
 *   pill to their header places (CallMotion, the same clock and curve); the rest of the drawer (header words,
 *   messages, the bottom row) fades in over the second half ([content]). Closing runs it backwards, ending on the
 *   pill's resting frames, where the pill's own window takes over.
 * Every frame of an item travelling between a frame inside the pill and one inside the drawer stays inside the
 * surface at the same t, so nothing of the call is cut while it moves.
 */
object DrawerMorph {
    /** The move's length: the call's own (CallMotion). */
    const val MS = 300

    /** The drawer's corners when it rests (its bottom ones). */
    const val DRAWER_CORNER = 26f

    /** Solid and touchable from its first frame: opened by the user's tap. An arrival by itself keeps its see-through. */
    fun solid(asked: Boolean): Boolean = asked

    /** The move from the pill: a tap with the pill's frames known (on screen a moment before). */
    fun morphs(asked: Boolean, pillOnScreen: Boolean): Boolean = asked && pillOnScreen

    /** Back into the pill on closing: the drawer drew the call and its pill comes back at the top. */
    fun morphsBack(drawsCall: Boolean, pillComesBack: Boolean, restKnown: Boolean): Boolean = drawsCall && pillComesBack && restKnown

    /** The app's ease (FastOutSlowIn: cubic-bezier 0.4, 0, 0.2, 1) of linear time [t]. */
    fun ease(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        if (x == 0f || x == 1f) return x
        // Solve bezierX(u) = x for u, then return bezierY(u).
        fun bx(u: Float) = 3 * (1 - u) * (1 - u) * u * 0.4f + 3 * (1 - u) * u * u * 0.2f + u * u * u
        fun by(u: Float) = 3 * (1 - u) * u * u * 1f + u * u * u
        var lo = 0f
        var hi = 1f
        repeat(30) {
            val mid = (lo + hi) / 2
            if (bx(mid) < x) lo = mid else hi = mid
        }
        return by((lo + hi) / 2)
    }

    private fun l(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** The surface's frame at eased [t]: from the pill's [from] (0) to the drawer's [to] (1). */
    fun surface(t: Float, from: LiveRect, to: LiveRect): LiveRect =
        LiveRect(l(from.x, to.x, t), l(from.y, to.y, t), l(from.w, to.w, t), l(from.h, to.h, t), 0f)

    /** Its corners at eased [t]: the pill's round ends ([from]) to the drawer's. */
    fun corner(t: Float, from: Float, to: Float = DRAWER_CORNER): Float = l(from, to, t)

    /** The drawer's own contents (header words, messages, the bottom row) over the second half; 0 before. */
    fun content(t: Float): Float = ((t - 0.5f) / 0.5f).coerceIn(0f, 1f)

    /** One item between [a] (in the pill) and [b] (in the drawer) at eased [t]. */
    fun item(t: Float, a: LiveRect, b: LiveRect): LiveRect = surface(t, a, b)

    /** The frame round all of [rects] (the pill's items: where the surface starts). */
    fun bounds(rects: Collection<LiveRect>): LiveRect? {
        if (rects.isEmpty()) return null
        val x0 = rects.minOf { it.x }
        val y0 = rects.minOf { it.y }
        val x1 = rects.maxOf { it.x + it.w }
        val y1 = rects.maxOf { it.y + it.h }
        return LiveRect(x0, y0, x1 - x0, y1 - y0, 0f)
    }
}
