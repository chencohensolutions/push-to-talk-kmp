package com.chencohen.ptt.ui.live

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

/** The screen as the floating window sees it: its size, and the room the status and navigation bars take. */
data class FloatScreen(val w: Float, val h: Float, val topInset: Float, val bottomInset: Float, val margin: Float)

/**
 * The other chats' pills in the floating window's row (2026-11-29, hen: the row shows every live chat): every chat
 * live to me but the row's own ([rowChat]) and the one whose pill is the row's "theirs" now or still going up
 * ([theirShown]), in a steady order (by name, not by whose push renewed last). The chosen chat never shows twice.
 */
object OtherChatPills {
    fun of(live: Collection<String>, rowChat: String?, theirShown: String?): List<String> =
        live.filter { it != rowChat && it != theirShown }.distinct().sorted()
}

/**
 * Which buttons the floating bar shows (2026-11-30, hen: one button in place of Stop and Hang up; "the red button is
 * alarming"): Push; while I send hands-free, a calm grey "stop my sending" (a crossed microphone); after I stop, while
 * the other side is still on the call (hands-free, or still live after a hands-free call), the same button in their
 * colour with a white handset, ending the call. Beside it the Mute toggle while they only hold Push, or while the chat
 * is muted. Per chat, a call is "on" from someone going hands-free until nobody else is live any more.
 */
class BarButtons {
    enum class Main { PUSH, STOP_MINE, END_CALL }
    enum class Side { NONE, MUTE, MUTED }
    data class Shown(val main: Main, val side: Side)

    private var callChat: String? = null
    private var call = false

    fun decide(chat: String?, meHandsFree: Boolean, othersLive: Boolean, othersHandsFree: Boolean, muted: Boolean): Shown {
        if (chat != callChat) {
            callChat = chat
            call = false
        }
        if (meHandsFree || othersHandsFree) call = true
        if (!othersLive && !meHandsFree) call = false
        val main = when {
            meHandsFree -> Main.STOP_MINE
            othersLive && call -> Main.END_CALL
            else -> Main.PUSH
        }
        val side = when {
            muted -> Side.MUTED
            othersLive && main == Main.PUSH -> Side.MUTE
            else -> Side.NONE
        }
        return Shown(main, side)
    }
}

object FloatDock {
    const val ALONG_MIN = 0.12f
    const val ALONG_MAX = 0.88f
    /** The share of the screen's width at each side where a dropped bar goes to that edge. */
    const val SIDE_SHARE = 0.22f
    /** Nobody has talked for this long: the bar folds into its edge. */
    const val QUIET_MS = 8_000L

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
     * How far a folded bar goes into its edge, in pixels: all of its depth [across] and the window's room beyond it on
     * that side ([pad], down to the screen's edge), but what still shows from the screen's edge (2026-11-29, hen: "when
     * the call ended, the bar went half way out"): the slim [peek] (20 dp; 24 dp on the sides), counted from the
     * screen's own edge. The system bar's height [inset] used to be added to it, so over a gesture bar half the bar's
     * body showed; only a system bar taller than the peek (three buttons) keeps the handle just above it.
     */
    fun foldReach(across: Float, pad: Float, inset: Float, peek: Float, above: Float): Float {
        val shows = if (inset > peek) inset + above else peek
        return (across + pad - shows).coerceAtLeast(0f)
    }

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
     * The bar folds into its edge now: nobody has talked for [quietMs] (or the keyboard is up, or an app went full
     * screen), and nothing that must stay in view is going on: my push held or hands-free, live video, a call ringing.
     */
    fun folds(quietMs: Long, keyboard: Boolean, fullScreen: Boolean, holding: Boolean, liveVideo: Boolean, ringing: Boolean): Boolean {
        if (holding || liveVideo || ringing) return false
        return keyboard || fullScreen || quietMs >= QUIET_MS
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
            Height.BOTTOM -> screen.h - screen.bottomInset - m - h
            Height.FREE -> place.top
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
