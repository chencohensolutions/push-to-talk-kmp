package com.chencohen.ptt.talk.live

// Where the floating window's pieces rest (2026-11-27, hen: "drag the floating bar ... along the edges", "auto hide in
// a smart way", "make the videos stay at the top in original position, not attached to the bar unless they are at
// the same place; make the video also to be dragged"). Plain numbers in screen pixels from the screen's top left,
// whatever the language: nothing here is mirrored. docs/screens/notifications.md, "Floating window".

/** The screen edge the bar rests on. On the left and right edges it stands upright. */
enum class DockEdge { BOTTOM, TOP, LEFT, RIGHT;
    val upright: Boolean get() = this == LEFT || this == RIGHT
}

/** The bar's place: its [edge], and for the side edges how far down the screen its centre is (0 top, 1 bottom). */
data class Dock(val edge: DockEdge, val along: Float = 0.5f) {
    fun save(): String = "${edge.name}:$along"

    companion object {
        val DEFAULT = Dock(DockEdge.BOTTOM)

        fun parse(s: String?): Dock {
            val parts = s?.split(':') ?: return DEFAULT
            val edge = runCatching { DockEdge.valueOf(parts[0]) }.getOrNull() ?: return DEFAULT
            val along = parts.getOrNull(1)?.toFloatOrNull()?.coerceIn(FloatDock.ALONG_MIN, FloatDock.ALONG_MAX) ?: 0.5f
            return Dock(edge, along)
        }
    }
}

/** A rectangle on the screen. */
data class ScreenRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val w: Float get() = right - left
    val h: Float get() = bottom - top
    val centreX: Float get() = (left + right) / 2
    val centreY: Float get() = (top + bottom) / 2
}

/** Which way the videos lean across the screen. */
enum class Lean { LEFT, CENTRE, RIGHT }

/** Up and down: at the top (the original place), at the bottom, or where they were dropped ([VideoPlace.top]). */
enum class Height { TOP, BOTTOM, FREE }

/** Where the videos rest, on their own: [lean] across, [height] up and down ([top]: their top edge, for FREE). */
data class VideoPlace(val lean: Lean = Lean.CENTRE, val height: Height = Height.TOP, val top: Float = 0f) {
    companion object {
        val DEFAULT = VideoPlace()
    }
}

/**
 * The screen as the floating window sees it: its size, and the room the status and navigation bars take. [appBarTop]: the
 * top of the app's own Talk / Chats / Calls tab bar on the screen while it is in front (negative: not there); the videos
 * never cover it, [appBarGap] above it (2026-12-01, hen).
 */
data class FloatScreen(
    val w: Float, val h: Float, val topInset: Float, val bottomInset: Float, val margin: Float,
    val appBarTop: Float = -1f, val appBarGap: Float = 0f,
) {
    /** The lowest the videos' bottom edge may be: above the system's bar and, in front of the app's tab bar, above it. */
    val lowest: Float get() {
        val system = h - bottomInset - margin
        return if (appBarTop >= 0f) minOf(system, appBarTop - appBarGap) else system
    }
}

object FloatDock {
    const val ALONG_MIN = 0.12f
    const val ALONG_MAX = 0.88f
    /** The share of the screen's width at each side where a dropped bar goes to that edge. */
    const val SIDE_SHARE = 0.22f

    /** The edges' zones the dock guide draws while the bar is lifted: this deep (dp), this far in from the edge. */
    const val ZONE_DP = 92f
    const val ZONE_INSET_DP = 8f

    /**
     * Drop to close (2026-12-12, hen: "it is difficult to exit the floating bar"; Fable's mock B,
     * docs/screens/mocks/floating-bar-exit): while the bar is lifted a round ✕ [CLOSE_R_DP] across its radius shows at
     * the bottom centre, [CLOSE_ABOVE_DP] above the bottom edge's zone, and a bar let go with its centre within
     * [CLOSE_CATCH_DP] of it is put away (as a swipe off the edge did) instead of docking.
     */
    const val CLOSE_R_DP = 28f
    const val CLOSE_ABOVE_DP = 20f
    const val CLOSE_CATCH_DP = 64f

    /** The ✕'s centre on [screen], in pixels at [density]. */
    fun closeAt(screen: FloatScreen, density: Float): Pair<Float, Float> =
        screen.w / 2f to screen.h - screen.bottomInset - (ZONE_INSET_DP + ZONE_DP + CLOSE_ABOVE_DP + CLOSE_R_DP) * density

    /** A lifted bar with its centre at [x], [y] is over the ✕: let go now, it closes. */
    fun overClose(x: Float, y: Float, screen: FloatScreen, density: Float): Boolean {
        val (cx, cy) = closeAt(screen, density)
        return kotlin.math.hypot(x - cx, y - cy) <= CLOSE_CATCH_DP * density
    }

    /**
     * Where a bar let go with its centre at [x], [y] rests: the left or right edge if it is near one (and there at
     * that height), else the top or bottom, whichever half it is in.
     */
    fun nearest(x: Float, y: Float, screen: FloatScreen): Dock {
        val along = (y / screen.h).coerceIn(ALONG_MIN, ALONG_MAX)
        return when {
            x < screen.w * SIDE_SHARE -> Dock(DockEdge.LEFT, along)
            x > screen.w * (1 - SIDE_SHARE) -> Dock(DockEdge.RIGHT, along)
            y < screen.h / 2 -> Dock(DockEdge.TOP)
            else -> Dock(DockEdge.BOTTOM)
        }
    }

    /**
     * The room kept below a bar docked at the bottom: the navigation bar or Android's bottom gesture area
     * (mandatorySystemGestures), whichever is taller. A touch that starts in the gesture area goes to the home swipe,
     * whatever is drawn there, and Android doesn't let an app exclude it (2026-11-30, hen on the S25, gesture
     * navigation: touches on Push's lower part went to the system; its navigation bar is 42 px, the gesture area 90 px).
     */
    fun bottomInset(navBar: Float, gestures: Float): Float = maxOf(navBar, gestures)

    /**
     * How far above [bottomInset] a bar docked at the bottom rests, and the chat's Push row (dp): right above the
     * gesture area, with only this breathing room (2026-11-30, hen on the S25: "make the button right above the
     * gesture area, i think its too far"; it was 24 dp on the bar, 6 dp in the chat). Nothing else is stacked under
     * it: not the navigation bar beside the gesture area, no padding of the bar's own.
     */
    const val BOTTOM_GAP_DP = 4f

    /**
     * The room below a bar docked at the bottom, from the screen's bottom edge, in pixels at [density]:
     * [bottomInset] and [BOTTOM_GAP_DP] above it. The bar's window keeps exactly this under the bar.
     */
    fun bottomRoom(navBar: Float, gestures: Float, density: Float): Float =
        bottomInset(navBar, gestures) + BOTTOM_GAP_DP * density

    /** Where a bar docked at the bottom of a screen [screenH] tall has its bottom edge: [bottomRoom] above the screen's. */
    fun bottomEdge(screenH: Float, navBar: Float, gestures: Float, density: Float): Float =
        screenH - bottomRoom(navBar, gestures, density)

    /**
     * How far a folded bar at [edge] goes into it, in pixels: all of its depth [across] and the window's room beyond it
     * on that side ([pad], down to the screen's edge), but what still shows from the screen's edge (2026-11-29, hen:
     * "when the call ended, the bar went half way out"): the slim [peek] (20 dp; 24 dp on the sides), counted from the
     * screen's own edge. The system bar's height [inset] used to be added to it, so over a gesture bar half the bar's
     * body showed; only a system bar taller than the peek (three buttons) keeps the handle [above] it.
     *
     * At the top the peek hangs below the status bar ([inset]), and nothing of the bar is drawn over it
     * ([hidesUnderInset]; 2026-11-30, hen: "only the small tab should peek"): the handle was kept 8 dp below a status bar
     * taller than the peek, so the bar's whole body (some 160 px) showed over the status bar, where a tap reaches the
     * status bar, not the bar.
     */
    fun foldReach(across: Float, pad: Float, inset: Float, peek: Float, above: Float, edge: DockEdge): Float {
        val shows = when {
            hidesUnderInset(edge) -> inset + peek
            inset > peek -> inset + above
            else -> peek
        }
        return (across + pad - shows).coerceAtLeast(0f)
    }

    /**
     * The bar at [edge] isn't drawn over that edge's system bar while it folds, is folded and unfolds: at the top only,
     * where the status bar takes the touches that land on it (the bar's window is cut at the status bar's lower edge).
     */
    fun hidesUnderInset(edge: DockEdge): Boolean = edge == DockEdge.TOP

    /** What a swipe of the bar toward its edge does when the finger lets go ([drop]). */
    enum class Drop { AWAY, FOLD, BACK }

    /** A fling faster than this (dp a millisecond) toward the edge sends the bar away. */
    const val FLING_DP_PER_MS = 0.5f

    /**
     * The bar let go [d] pixels toward its edge, moving [speed] pixels a millisecond that way over the last moment of
     * the swipe ([density]: pixels a dp; [depth]: the bar's depth across its edge). Flung, or pushed most of the way out
     * (two thirds of its depth): sent away, all the way off the screen (2026-11-29, hen: "when swiping down the floating
     * bar it gets stuck half out of the screen, it shouldn't, it should go away"; the speed had been the last two touch
     * samples', which a finger slowing as it lifts kept under the fling's, and the bar folded instead). Past a third,
     * slowly: it folds into its edge, a handle showing. Less, or [cancelled]: back.
     */
    fun drop(d: Float, speed: Float, depth: Float, density: Float, cancelled: Boolean): Drop = when {
        cancelled -> Drop.BACK
        speed > FLING_DP_PER_MS * density && d > 8 * density -> Drop.AWAY
        d > depth * 2f / 3f -> Drop.AWAY
        d > depth / 3f -> Drop.FOLD
        else -> Drop.BACK
    }

    /**
     * A swipe's speed toward the edge as the finger lets go: over the last [WINDOW_MS] of its [samples] (time in ms,
     * position in pixels toward the edge, oldest first), not only the last two, so a finger slowing as it lifts still
     * counts as the fling it was.
     */
    fun swipeSpeed(samples: List<Pair<Long, Float>>): Float {
        val last = samples.lastOrNull() ?: return 0f
        val from = samples.lastOrNull { last.first - it.first >= WINDOW_MS } ?: samples.first()
        val dt = last.first - from.first
        return if (dt <= 0) 0f else (last.second - from.second) / dt
    }

    const val WINDOW_MS = 100L

    /**
     * The bar folds into its edge now: the keyboard is up or an app went full screen, and nothing that must stay in
     * view is going on: my push held or hands-free, live video, a call ringing. Quiet alone never folds it (2026-11-30,
     * hen: "remove this auto hide feature"): it stays whole where it was docked.
     */
    fun folds(keyboard: Boolean, fullScreen: Boolean, holding: Boolean, liveVideo: Boolean, ringing: Boolean): Boolean {
        if (holding || liveVideo || ringing) return false
        return keyboard || fullScreen
    }

    /**
     * Where videos let go at [at] (their bounding box now) rest: the top or bottom when near either (the top is the
     * original place, just below the status bar), else where they were dropped; leaning to the side they are nearer
     * to, or centred.
     */
    fun dropVideos(at: ScreenRect, screen: FloatScreen): VideoPlace {
        val lean = when {
            at.centreX < screen.w / 3 -> Lean.LEFT
            at.centreX > screen.w * 2 / 3 -> Lean.RIGHT
            else -> Lean.CENTRE
        }
        val near = screen.h * 0.12f
        val height = when {
            at.top < screen.topInset + near -> Height.TOP
            at.bottom > screen.h - screen.bottomInset - near -> Height.BOTTOM
            else -> Height.FREE
        }
        val top = at.top.coerceIn(screen.topInset, (screen.h - screen.bottomInset - at.h).coerceAtLeast(screen.topInset))
        return VideoPlace(lean, height, if (height == Height.FREE) top else 0f)
    }

    /**
     * The bar is one card with the live pills (BarCard) only when they rest at its own edge (2026-12-01, hen): at the top
     * with the videos' place at the top, or at the bottom with their place at the bottom. Any other pair: the bar alone,
     * the pills in their own place.
     */
    fun card(dock: Dock, videoPlace: VideoPlace): CardSide = when {
        dock.edge == DockEdge.TOP && videoPlace.height == Height.TOP -> CardSide.TOP
        dock.edge == DockEdge.BOTTOM && videoPlace.height == Height.BOTTOM -> CardSide.BOTTOM
        else -> CardSide.NONE
    }

    /**
     * The videos are at the bar's place, so they go with it: beside it on a side edge (when they lean to that side and
     * overlap it up and down), under it at the top, above it at the bottom.
     */
    fun joined(place: VideoPlace, alone: ScreenRect, dock: Dock, bar: ScreenRect): Boolean = when (dock.edge) {
        DockEdge.TOP -> place.height == Height.TOP
        DockEdge.BOTTOM -> place.height == Height.BOTTOM
        DockEdge.LEFT -> place.lean == Lean.LEFT && alone.top < bar.bottom && alone.bottom > bar.top
        DockEdge.RIGHT -> place.lean == Lean.RIGHT && alone.top < bar.bottom && alone.bottom > bar.top
    }

    /**
     * Where videos [w] by [h] rest (their top left on the screen) at [place], with the bar at [dock] taking [bar] (its
     * resting frame with the room its hints need; null: no bar). Joined to the bar ([joined]), they sit beside it
     * [gap] away; else where [place] says, whatever the bar does.
     */
    fun videosAt(place: VideoPlace, w: Float, h: Float, screen: FloatScreen, dock: Dock?, bar: ScreenRect?, gap: Float): Pair<Float, Float> {
        val m = screen.margin
        val x = when (place.lean) {
            Lean.LEFT -> m
            Lean.CENTRE -> (screen.w - w) / 2
            Lean.RIGHT -> screen.w - m - w
        }
        val y = when (place.height) {
            Height.TOP -> screen.topInset
            Height.BOTTOM -> screen.lowest - h
            // Where it was left, but not over the app's tab bar.
            Height.FREE -> if (screen.appBarTop >= 0f) minOf(place.top, screen.lowest - h).coerceAtLeast(screen.topInset) else place.top
        }
        val alone = ScreenRect(x, y, x + w, y + h)
        if (dock == null || bar == null || !joined(place, alone, dock, bar)) return x to y
        val lowest = (screen.h - screen.bottomInset - h).coerceAtLeast(screen.topInset)
        return when (dock.edge) {
            DockEdge.TOP -> x to bar.bottom + gap
            DockEdge.BOTTOM -> x to bar.top - gap - h
            DockEdge.LEFT -> bar.right + gap to (bar.centreY - h / 2).coerceIn(screen.topInset, lowest)
            DockEdge.RIGHT -> bar.left - gap - w to (bar.centreY - h / 2).coerceIn(screen.topInset, lowest)
        }
    }
}
