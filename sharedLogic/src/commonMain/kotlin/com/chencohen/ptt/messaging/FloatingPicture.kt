package com.chencohen.ptt.messaging

import com.chencohen.ptt.talk.live.DrawerMorph

/**
 * An incoming picture over the floating chat (2026-12-22, hen: "i want the image to shown centered fully visible, not
 * to big, for a second and then the floating chat window will added the image bubble"; 2026-12-23, after trying it:
 * "i want it to be at the upper area of the screen", and hen chose B of docs/screens/mocks/floating-image/
 * floating-image-top.png). With no drawer yet the picture comes alone at the top, whole, under a pill with its sender's
 * name where the drawer's header will be, rests a second, and the drawer comes down as it shrinks into its bubble on
 * the same clock, the pill becoming the header. Into a drawer already open it rests over the list, clear of the bottom
 * row, then moves home. The rules are here; the phone draws them (Android: FloatingPictures, QuickReplyWindow).
 *
 * Sizes are in dp, times in ms, the screen's geometry left to right (in Hebrew only the bubble's side differs).
 */
object FloatingPicture {
    /** The centre's box: the picture whole inside it, never enlarged past its own pixels. */
    const val CENTRE_W = 240f
    const val CENTRE_H = 280f
    const val CENTRE_CORNER = 18f
    const val CENTRE_SHADOW = 16f
    const val CENTRE_LINE = 1f

    /** The bubble in the drawer (until 2026-12-22 the word "Picture"): the picture whole inside this box. */
    const val BUBBLE_W = 176f
    const val BUBBLE_H = 104f
    const val BUBBLE_CORNER = 14f

    /** From the screen's sides and the navigation bar, at least. */
    const val MARGIN = 16f

    /** Over an open drawer, from the top of its bottom row (Silence, the text box, Push). */
    const val ROW_GAP = 8f

    /** Less room than this (a short list in an open drawer, a small screen): no centre, only the bubble. */
    const val LEAST_ROOM = 120f

    /** The sender's name over the picture while it is alone: a pill this high, centred where the header's will be. */
    const val PILL_H = 32f

    /** A caption is an ordinary bubble this far under the picture's, there from the start. */
    const val CAPTION_GAP = 2f

    /** It comes in from this share of its size to all of it, fading in: alone at the top, with no drawer, in 300 ms. */
    const val START_SCALE = 0.94f
    const val ARRIVE_MS = 300L

    /** Into a drawer already open: it comes in the 300 ms the list takes to make its room. */
    const val OPEN_ARRIVE_MS = 300L

    /** It rests this long, sharp; then home: in an open drawer in [HOME_MS] on the app's ease. */
    const val REST_MS = 1_000L
    const val HOME_MS = 300L

    /** Alone, home is the drawer's arrival (OverlayArrival's 400 ms, its curve): the drawer comes as it shrinks. */
    const val DRAWER_MS = 400L

    /** Still not sharp this long after it landed: it goes home blurry and sharpens there. */
    const val BLURRY_MOST_MS = 3_000L

    /** Pictures waiting for the one in the middle to land; more than this, the rest are bubbles only. */
    const val MOST_WAITING = 3

    /** A size in dp. */
    data class Size(val w: Float, val h: Float)

    /** A box on the screen in dp, its left and top edges and its size. */
    data class Place(val x: Float, val y: Float, val w: Float, val h: Float) {
        val right: Float get() = x + w
        val bottom: Float get() = y + h
    }

    /** What is drawn of it in a frame of its move home: its box, its corners and its shadow. */
    data class Look(val place: Place, val corner: Float, val shadow: Float)

    /**
     * The item that is drawn of [message], in the centre and as its bubble: its first item when that is a picture or a
     * video (its first frame); null for a file or a live film (as before: a bubble of one line), or none. A private
     * one ([PrivateMessages]) is never drawn over other apps: covered it has no picture here at all, and opened in its
     * chat it still isn't shown out here.
     */
    fun item(message: TextMessage): AttachmentContent? {
        if (message.secret) return null
        val first = message.media?.items?.firstOrNull() ?: return null
        if (first.kind != MediaKind.IMAGE && first.kind != MediaKind.VIDEO) return null
        if (first.live != null) return null
        return first
    }

    /** The "+2" on it: how many more items the message has. */
    fun more(message: TextMessage): Int = ((message.media?.items?.size ?: 0) - 1).coerceAtLeast(0)

    /** Its caption, the ordinary bubble under the picture's; null with none. */
    fun caption(message: TextMessage): String? = message.media?.caption?.takeIf { it.isNotBlank() }

    /**
     * Its own size in pixels as this phone has it: the biggest preview's (the composition the sender chose, nothing more
     * cut from it), else the shown part of the original. Null when nothing says.
     */
    fun pixels(item: AttachmentContent): Pair<Int, Int>? {
        val preview = item.previews.filter { it.width > 0 && it.height > 0 }.maxByOrNull { it.width }
        if (preview != null) return preview.width to preview.height
        val w = item.shownWidth
        val h = item.shownHeight
        return if (w > 0 && h > 0) w to h else null
    }

    /**
     * [w] x [h] (its own pixels, which are [density] pixels a dp) fitted whole in [maxW] x [maxH] dp, keeping its shape,
     * never enlarged past its own pixels.
     */
    fun fit(w: Int, h: Int, maxW: Float, maxH: Float, density: Float): Size {
        if (w <= 0 || h <= 0 || maxW <= 0f || maxH <= 0f) return Size(0f, 0f)
        val ownW = w / density.coerceAtLeast(0.1f)
        val ownH = h / density.coerceAtLeast(0.1f)
        val scale = minOf(maxW / ownW, maxH / ownH, 1f)
        return Size(ownW * scale, ownH * scale)
    }

    /** The bubble's size for a picture of [w] x [h] pixels. */
    fun bubble(w: Int, h: Int, density: Float): Size = fit(w, h, BUBBLE_W, BUBBLE_H, density)

    /**
     * Where it rests, whole in [CENTRE_W] x [CENTRE_H]: across, the screen's middle ([screenW] wide); its top at [top],
     * where the drawer's list begins, and its bottom by [bottom] at most. A smaller room makes it smaller; under
     * [LEAST_ROOM] there is no centre (null).
     */
    fun rest(screenW: Float, top: Float, bottom: Float, w: Int, h: Int, density: Float): Place? {
        val room = bottom - top
        if (room < LEAST_ROOM) return null
        val size = fit(w, h, minOf(CENTRE_W, screenW - 2 * MARGIN), minOf(CENTRE_H, room), density)
        if (size.w <= 0f || size.h <= 0f) return null
        return Place((screenW - size.w) / 2f, top, size.w, size.h)
    }

    /**
     * Alone, before the drawer: its top where the drawer's list will begin ([listTop]), as tall as [CENTRE_H] even
     * over where Push will be, clear of the navigation bar ([navTop]) by [MARGIN].
     */
    fun alone(screenW: Float, listTop: Float, navTop: Float, w: Int, h: Int, density: Float): Place? =
        rest(screenW, listTop, navTop - MARGIN, w, h, density)

    /** Over a drawer already open: under its header, at its list's top ([listTop]), clear of its bottom row ([rowTop]). */
    fun overOpen(screenW: Float, listTop: Float, rowTop: Float, w: Int, h: Int, density: Float): Place? =
        rest(screenW, listTop, rowTop - ROW_GAP, w, h, density)

    /** The name pill's top, centred on the header's centre ([headerCentre]): it becomes the header as the drawer comes. */
    fun pillTop(headerCentre: Float): Float = headerCentre - PILL_H / 2f

    /**
     * Whether a message that came in just now gets the centre: theirs, not deleted, its first item a picture or a video
     * ([item]), and nothing of mine going on in the floating chat ([busy]). The drawer's own rules (it comes, or is
     * open; never over a full-screen app, dismissed until quiet, Floating chat off, the screen off) are QuickReply's.
     */
    fun centres(message: TextMessage, busy: Boolean): Boolean =
        !message.outgoing && !message.deleted && message.call == null && item(message) != null && !busy

    /**
     * Something of mine goes on in the floating chat: words written or being written (its keyboard up), Push held,
     * hands-free, or a call live. No centre then: the bubble comes by the list's usual move; one resting goes home.
     */
    fun busy(typed: String, keyboard: Boolean, pushHeld: Boolean, handsFree: Boolean, callLive: Boolean): Boolean =
        typed.isNotBlank() || keyboard || pushHeld || handsFree || callLive

    /** Where one is in its time. */
    enum class Stage { ARRIVING, RESTING, HOMING, HOME }

    /**
     * When it leaves for home, for one shown at [shownAt] that comes in over [arriveMs]: a second after the later of
     * landing and sharpening ([sharpAt]: its picture came; null not yet), and never later than [BLURRY_MOST_MS] after
     * landing.
     */
    fun homeAt(shownAt: Long, sharpAt: Long?, arriveMs: Long = ARRIVE_MS): Long {
        val landed = shownAt + arriveMs
        val most = landed + BLURRY_MOST_MS
        if (sharpAt == null) return most
        return minOf(maxOf(landed, sharpAt) + REST_MS, most)
    }

    /** How long its move home takes: alone, the drawer's arrival; into an open drawer, [HOME_MS]. */
    fun homeMs(alone: Boolean): Long = if (alone) DRAWER_MS else HOME_MS

    fun stage(now: Long, shownAt: Long, sharpAt: Long?, arriveMs: Long = ARRIVE_MS, alone: Boolean = true): Stage {
        val home = homeAt(shownAt, sharpAt, arriveMs)
        return when {
            now < shownAt + arriveMs -> Stage.ARRIVING
            now < home -> Stage.RESTING
            now < home + homeMs(alone) -> Stage.HOMING
            else -> Stage.HOME
        }
    }

    /** How far it has come in (0 to 1, linear: the drawer's own curve is the phone's); 1 once it has. */
    fun arrived(now: Long, shownAt: Long, arriveMs: Long = ARRIVE_MS): Float = ((now - shownAt).toFloat() / arriveMs).coerceIn(0f, 1f)

    /** Its scale and its opacity as it comes in, at [t] of the way (eased). */
    fun scaleIn(t: Float): Float = START_SCALE + (1f - START_SCALE) * t.coerceIn(0f, 1f)

    /**
     * How far home it has gone at [now] (0 still resting, 1 home), for one that left at [leftAt]: alone on the drawer's
     * own curve as it comes down (OverlayArrival: decelerating, 1.5), into an open drawer on the app's ease.
     */
    fun homing(now: Long, leftAt: Long, alone: Boolean): Float {
        val t = ((now - leftAt).toFloat() / homeMs(alone)).coerceIn(0f, 1f)
        return if (alone) drawerCurve(t) else DrawerMorph.ease(t)
    }

    /** The drawer's arrival curve (Android's DecelerateInterpolator(1.5)): 1 - (1 - t)^3. */
    fun drawerCurve(t: Float): Float {
        val k = 1f - t.coerceIn(0f, 1f)
        return 1f - k * k * k
    }

    /** The name pill's opacity at [t] of the move (eased): gone as the header it becomes lands under it. */
    fun pillAlpha(t: Float): Float = (1f - t.coerceIn(0f, 1f) * 1.25f).coerceIn(0f, 1f)

    /**
     * Its look at [t] (eased) of the straight move from the centre ([from]) to its bubble ([to]): place, size, corners
     * ([CENTRE_CORNER] to [BUBBLE_CORNER]) and shadow ([CENTRE_SHADOW] to none) together.
     */
    fun flight(from: Place, to: Place, t: Float): Look {
        val k = t.coerceIn(0f, 1f)
        fun l(a: Float, b: Float) = a + (b - a) * k
        return Look(
            Place(l(from.x, to.x), l(from.y, to.y), l(from.w, to.w), l(from.h, to.h)),
            corner = l(CENTRE_CORNER, BUBBLE_CORNER),
            shadow = l(CENTRE_SHADOW, 0f),
        )
    }

    /** What an arriving picture does. */
    enum class Turn {
        /** It shows in the middle now. */
        SHOW,

        /** Another is in the middle: it waits for that one to land. */
        WAIT,

        /** Too many wait already: it is a bubble only. */
        BUBBLE,
    }

    /**
     * The pictures over the drawer, one at a time: [offer] one that came in; another while one shows waits for it to
     * land ([landed]); more than [MOST_WAITING] waiting, the rest are bubbles only. Not thread-safe (the main thread's).
     */
    class Queue {
        var showing: String? = null
            private set
        private val waiting = ArrayDeque<String>()

        /** The ones waiting, oldest first. */
        val queue: List<String> get() = waiting.toList()

        fun offer(id: String): Turn {
            if (showing == id || id in waiting) return if (showing == id) Turn.SHOW else Turn.WAIT
            if (showing == null) {
                showing = id
                return Turn.SHOW
            }
            if (waiting.size >= MOST_WAITING) return Turn.BUBBLE
            waiting.addLast(id)
            return Turn.WAIT
        }

        /** [id] landed in its bubble (or went home at once): the next waiting shows, if any. */
        fun landed(id: String): String? {
            if (showing == id) showing = null else waiting.remove(id)
            if (showing != null) return null
            showing = waiting.removeFirstOrNull()
            return showing
        }

        /** Something of mine began: the one showing goes home, and those waiting are bubbles only (returned). */
        fun dropWaiting(): List<String> {
            val all = waiting.toList()
            waiting.clear()
            return all
        }

        /** The drawer went: none shows, none waits; those that were are bubbles. */
        fun clear(): List<String> {
            val all = listOfNotNull(showing) + waiting
            showing = null
            waiting.clear()
            return all
        }
    }

    /**
     * Of what the drawer lists now ([listed], oldest first), the messages that came in just now: those it didn't list
     * before ([before], their ids), theirs, oldest first. A drawer that comes for a message ([opening]) has its newest
     * as the one that came, if it is theirs; one opened by a tap ([asked]) has none.
     */
    fun arrivals(before: Set<String>?, listed: List<TextMessage>, asked: Boolean): List<TextMessage> {
        if (before == null) {
            if (asked) return emptyList()
            return listOfNotNull(listed.lastOrNull()?.takeIf { !it.outgoing })
        }
        return listed.filter { it.id !in before && !it.outgoing }
    }
}
