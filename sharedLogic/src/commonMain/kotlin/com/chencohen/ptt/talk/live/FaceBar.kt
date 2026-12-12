package com.chencohen.ptt.talk.live

/**
 * The floating bar over other apps as one round face (2026-12-09, hen chose mock B3: docs/screens/mocks/floating-layout,
 * "implement just the bar and how the merged bar with calls at the top"): the chat's face (a group's face for a group)
 * is Push and nothing else; a small "···" next to it opens the menu (Silence, Chat, Hang up, and Close after a hairline,
 * 2026-12-12). The call's pill, video
 * card and voice-push pills are not this bar's: they stay as they are (CallCard, CallOfLive).
 *
 * - The face: hold = talk (PushGesture, unchanged), drag = move the bar (BarTouch), a short tap does nothing, except
 *   while I'm hands-free: it wears the teal microphone and a tap stops my hands-free.
 * - The menu: opens on a tap on "···", by itself while a voice comes in and [AFTER_VOICE_MS] after it ends, and stays
 *   out during a call; it closes on a tap elsewhere, a tap on "···" again, or when it goes quiet (what opened it ended).
 * - It grows away from the face, so the face never moves or resizes under the thumb ([grow]).
 * - Silenced (the 5 minutes' Silence, as today): the face dims and its badge is an amber crossed bell.
 * - At the top it joins the call's pill: "···" beside the face, the menu a row under it ([Grow.ROW]).
 */
object FaceBar {
    /** The menu stays this long after an incoming voice ends. */
    const val AFTER_VOICE_MS = 3_000L

    /** The face's size and the "···" button's (dp); the menu's buttons and their gap. */
    const val FACE_DP = 62f
    const val MORE_W_DP = 42f
    const val MORE_H_DP = 22f
    const val ITEM_DP = 42f
    const val GAP_DP = 9f
    const val PAD_DP = 8f

    /**
     * The menu's items, in this order from the face. [CLOSE] puts the bar away, as a swipe off the edge did (2026-12-12,
     * hen: "it is difficult to exit the floating bar"; Fable's mock A, docs/screens/mocks/floating-bar-exit): it is the
     * farthest item from Push, [CLOSE_GAP_DP] further than the others, past a hairline, so it isn't next to Hang up.
     * Only on an edge: at the top the menu row keeps its three ([TOP_ITEMS]).
     */
    enum class Item { SILENCE, CHAT, HANG_UP, CLOSE }

    /** The extra room before Close (dp), the hairline in its middle. */
    const val CLOSE_GAP_DP = 12f

    /** The items of the menu row at the top (no Close there: the call's capsule). */
    val TOP_ITEMS: List<Item> = listOf(Item.SILENCE, Item.CHAT, Item.HANG_UP)

    /** The face's ring: [REST] coral, [CALL] teal (I'm hands-free), [QUIET] the grey dashed one (nobody can hear). */
    enum class Ring { REST, CALL, QUIET }

    /** The badge at the face's corner: Push's coral microphone, the teal one (a tap stops my hands-free), or silenced. */
    enum class Badge { MIC, MIC_LIVE, SILENCED }

    /** Where the menu grows: under the face, over it (near the screen's bottom), or as a row under it at the top. */
    enum class Grow { DOWN, UP, ROW }

    /** What a tap on the face does: nothing (it is only Push), or stops my hands-free. */
    enum class FaceTap { NOTHING, STOP_HANDS_FREE }

    /** How the face and its menu look now. [hangUp]: Hang up can end something (faint otherwise, as today). */
    data class Look(
        val ring: Ring,
        val badge: Badge,
        val dim: Boolean,
        val menu: Boolean,
        val grow: Grow,
        val hangUp: Boolean,
        val tap: FaceTap,
    )

    /**
     * What the face shows: [handsFree] I am hands-free (my run, voice or video); [call] two or more are (I'm one of
     * them); [cantHear] nobody in the chat can hear a push now (the grey dashed state); [silenced] the bar's Silence is
     * on; [menu] as [Menu.shown]; [hangUp] something to hang up on.
     */
    fun look(handsFree: Boolean, call: Boolean, cantHear: Boolean, silenced: Boolean, menu: Boolean, grow: Grow, hangUp: Boolean): Look = Look(
        ring = when {
            handsFree || call -> Ring.CALL
            cantHear -> Ring.QUIET
            else -> Ring.REST
        },
        badge = when {
            silenced -> Badge.SILENCED
            handsFree -> Badge.MIC_LIVE
            else -> Badge.MIC
        },
        dim = silenced,
        menu = menu,
        grow = grow,
        hangUp = hangUp,
        tap = if (handsFree) FaceTap.STOP_HANDS_FREE else FaceTap.NOTHING,
    )

    /** The menu's length along the way it grows (dp): its items and gaps, past the face. */
    val MENU_DP: Float = Item.entries.size * ITEM_DP + Item.entries.size * GAP_DP + CLOSE_GAP_DP

    /**
     * Where the menu grows on [edge]: at the top a row under the face; elsewhere down from the face, unless that would
     * pass the screen's [bottomDp] (less [marginDp]) from the face's centre at [faceYDp], then up. All in dp.
     */
    fun grow(edge: DockEdge, faceYDp: Float, bottomDp: Float, marginDp: Float = 16f): Grow = when {
        edge == DockEdge.TOP -> Grow.ROW
        edge == DockEdge.BOTTOM -> Grow.UP
        faceYDp + FACE_DP / 2 + MENU_DP + PAD_DP > bottomDp - marginDp -> Grow.UP
        else -> Grow.DOWN
    }

    /**
     * The face's centre in the bar's own frame (dp from its top left), kept where it is whatever the menu does: the
     * menu grows away from it ([grow]), so the window only grows on the other side. [w] and [h]: the bar's size
     * folded (the face and "···"); opened it is longer by [MENU_DP] on its growing side.
     */
    fun faceAt(grow: Grow, menu: Float): Pair<Float, Float> {
        val c = PAD_DP + FACE_DP / 2
        return when (grow) {
            Grow.UP -> c to c + MENU_DP * menu
            Grow.DOWN, Grow.ROW -> c to c
        }
    }

    /**
     * The floating window's face bar along its edge (dp from its start: left, or top upright), the one rule its window
     * and views follow (2026-12-10, hen: "the bar is still jumping when tapping"; FloatingFace). The face is [push]
     * long; the menu ([menu] out, 0..1) is its four [item]s [GAP_DP] apart (Close [CLOSE_GAP_DP] further) after the face
     * or, [back], before it; the menu
     * button's half moon ([Moon]) takes [more] after the face while the menu is folded, and gives way to it as it opens (2026-12-10, hen: "remove the
     * menu button when expanded, it was better before"). While Push is held ([held], 0..1, the hold targets' share) the slide target takes a slot
     * [item] long, [HOLD_GAP_DP] before the face (Chat's place, as the old bar had it), and the menu is away. Whatever
     * comes or goes, it comes before or after the face: the window is placed by the face ([faceCentre]), so the face
     * never moves.
     */
    data class Along(val length: Float, val faceStart: Float, val face: Float, val more: Float, val items: List<Float>, val slot: Float) {
        val faceCentre: Float get() = faceStart + face / 2
        /** The face's centre from the bar's centre (where the window puts the bar round the face). */
        val faceFromCentre: Float get() = faceCentre - length / 2
        /** How far the bar reaches after the face's centre: its end edge, for the face kept put. */
        val afterFace: Float get() = length - faceCentre
    }

    const val HOLD_GAP_DP = 12f

    fun along(menu: Float, back: Boolean, held: Float, push: Float, item: Float, more: Float = Moon.D_DP): Along {
        val n = Item.entries.size
        val items = ((item + GAP_DP) * n + CLOSE_GAP_DP) * menu
        val folded = more * (1f - menu)
        val slot = (item + HOLD_GAP_DP) * held
        val before = slot + if (back) items else 0f
        val after = if (back) folded else maxOf(items, folded)
        // The capsule's ends are [Moon.G_DP] from what they hold (the face in one round end, the moon or the menu in
        // the other); the hold's slot gets [PAD_DP] before it.
        val startPad = Moon.G_DP + (PAD_DP - Moon.G_DP) * held
        val endPad = Moon.G_DP
        val faceStart = startPad + before
        val itemAt = (0 until n).map { k ->
            val extra = if (Item.entries[k] == Item.CLOSE) CLOSE_GAP_DP else 0f
            if (back) faceStart - ((GAP_DP + item) * (k + 1) + extra) * menu else faceStart + push + GAP_DP + ((item + GAP_DP) * k + extra) * menu
        }
        return Along(startPad + before + push + after + endPad, faceStart, push, faceStart + push, itemAt, faceStart - HOLD_GAP_DP - item)
    }

    /**
     * The menu button as a half moon in the folded capsule's far end (2026-12-10, hen: "make the menu button a bit
     * slimmer with rounded edges"; docs/screens/notifications.md). The capsule is 2 (r + [G_DP]) across, r the face's
     * outer radius with its ring; the face sits in one round end and the far end's centre is [D_DP] from the face's
     * centre. The moon's outer edge is a circle of radius r round the far end's centre, its inner edge the circle of
     * r + [G_DP] round the face's centre, so it is [THICK_DP] thick on the axis, [G_DP] from the face's ring and from the
     * capsule's edge; its tips are rounded ([TIP_DP]); three dots [DOT_DEG] apart lie on its middle arc.
     */
    object Moon {
        const val G_DP = 4f
        const val THICK_DP = 14f
        const val D_DP = THICK_DP + G_DP
        const val TIP_DP = 3f
        const val DOT_DEG = 14f
        const val DOT_DP = 3.4f

        /** The capsule's width round a face of outer radius [r]. */
        fun width(r: Float): Float = 2 * (r + G_DP)

        /** The dots' distance from the face's centre: the middle of the moon on the axis. */
        fun dotsFromFace(r: Float): Float = r + G_DP + THICK_DP / 2
    }

    /**
     * How far the bar reaches before the face's centre while Push is held (dp; [along] fully held, the menu away). The
     * floating window always holds this much before the face, so a hold grows the bar inside the window and the
     * window's start never moves: Android shows a window's old drawing at its new place for a few frames, and the face
     * jumped up and back on every hold (2026-12-10, hen's video on the S25).
     */
    fun heldBefore(back: Boolean, push: Float, item: Float, more: Float = Moon.D_DP): Float = along(0f, back, 1f, push, item, more).faceCentre

    /** A menu opened by hand folds by itself after this long untouched (ms), while no voice comes in. */
    const val HAND_MS = 5_000L

    /**
     * The menu's state: opened by a tap on "···" (until a tap elsewhere, or [HAND_MS] untouched
     * while quiet: 2026-12-10, hen: "how to collapse the bar after extending?"), by an incoming voice (while it comes
     * in and [AFTER_VOICE_MS] after), or by a call (while it lasts). Times in ms.
     */
    class Menu {
        private var tapped = false
        private var touchedAt = Long.MIN_VALUE
        private var voiceEndedAt = Long.MIN_VALUE
        private var voiceOn = false

        /** Folded by hand while a voice still came in: that voice no longer holds it out (the next one does). */
        private var putAway = false

        /** A tap on "···" at [now]: opens it, or folds it when it is out (a call still keeps it out). */
        fun tapMore(shownNow: Boolean, now: Long) {
            if (shownNow) tapElsewhere() else {
                tapped = true
                touchedAt = now
            }
        }

        /** A finger on the bar at [now]: an open menu waits [HAND_MS] again before it folds. */
        fun touched(now: Long) {
            // Only while it is still out by hand: one that already folded by itself stays folded (a touch on "···" then
            // opens it, never folds what it had just brought back).
            if (byHand(now)) touchedAt = now else if (!voiceOn) tapped = false
        }

        /** A tap anywhere else (outside the bar, or a menu item done): it folds back now. */
        fun tapElsewhere() {
            tapped = false
            voiceEndedAt = Long.MIN_VALUE
            putAway = voiceOn
        }

        /** Whether a voice comes in now ([incoming]), at [now]. */
        fun voice(incoming: Boolean, now: Long) {
            if (incoming && !voiceOn) putAway = false
            if (voiceOn && !incoming && !putAway) voiceEndedAt = now
            if (!incoming) putAway = false
            if (!incoming && voiceOn && tapped) touchedAt = maxOf(touchedAt, now)
            voiceOn = incoming
        }

        /** Opened by hand and not yet folded by itself at [now]. */
        private fun byHand(now: Long): Boolean = tapped && (voiceOn || now - touchedAt < HAND_MS)

        /** Is it out at [now] ([call]: a call goes on, it stays out)? */
        fun shown(now: Long, call: Boolean): Boolean =
            byHand(now) || call || (voiceOn && !putAway) || (voiceEndedAt != Long.MIN_VALUE && now - voiceEndedAt < AFTER_VOICE_MS)

        /** When to look again (ms from [now]) for it to fold by itself; null: nothing timed. */
        fun nextLook(now: Long): Long? {
            if (voiceOn) return null
            val afterVoice = if (voiceEndedAt != Long.MIN_VALUE && now - voiceEndedAt < AFTER_VOICE_MS) AFTER_VOICE_MS - (now - voiceEndedAt) else null
            val hand = if (tapped && now - touchedAt < HAND_MS) HAND_MS - (now - touchedAt) else null
            return listOfNotNull(afterVoice, hand).maxOrNull()
        }
    }
}
