package com.chencohen.ptt.messaging

/**
 * The one in-place writing box of a reply (2026-12-02, hen): the main writing box itself, which travels into a thread,
 * is written in there, and goes back or becomes the reply. One state machine for the chat and the message page, so
 * there is never more than one box and every move has one owner:
 *
 *     Closed → Opening → Open → Cancelling → Closed
 *                           ↘ Sending → Closed
 *
 * - [Phase.Opening]: the box, unseen in its slot, takes the focus and the keyboard rises first; then the slot in the
 *   thread grows (the tray's border with it) while the box travels from the composer's place into it, one eased
 *   progress 0 → 1 ([ReplyBoxMotion]).
 * - [Phase.Open]: the box has arrived and is written in.
 * - [Phase.Cancelling]: the reverse. The keyboard drops, then the progress goes back to 0: the box travels home and the
 *   border shortens.
 * - [Phase.Sending]: ONE move from the screen as it is (the keyboard up, the box in the thread with its words) to the
 *   screen as it ends (the reply's chip in the thread, the keyboard down, the main box at rest at the bottom), 2026-12-02,
 *   hen 15:44: "one move between the state with the keyboard open and the final state". The end is laid out at once and
 *   one progress 0 → 1 takes everything there: the box turns into the chip, the list goes from where it was to where it
 *   ends ([ReplyBoxMotion.listShift]), the keyboard drops with it ([ReplyBoxMotion.sendProgress]), and the main box, at
 *   its place all along, is uncovered as the keyboard goes. The box is closed after a Send.
 *
 * [target] is the thread it answers, [place] where it is drawn. [key] is its chip's key in the thread's tray
 * ([ChatRow.LiveDraft.key]), new at every opening and kept by the words it sends ([sent]) and then by the reply itself
 * ([ChatRows.chipKey]), so the box, its sent words and the reply are one chip, in place. [asks] counts every ask, so
 * asking where it is open focuses it again. An ask for another thread while one is open closes that one first and
 * opens the new one when it has settled ([next]).
 */
data class ReplyBox(
    val phase: Phase = Phase.Closed,
    val target: ReplyRef? = null,
    val place: Place = Place.Chat,
    val opening: Int = 0,
    val asks: Int = 0,
    val sent: SentBox? = null,
    val next: Ask? = null,
) {
    enum class Phase { Closed, Opening, Open, Cancelling, Sending }

    /** Where the box is drawn: in the chat's own list, or on the message page. */
    enum class Place { Chat, Page }

    /** A box asked for: message [id]'s thread on [item] ("" the whole message), in [place]. */
    data class Ask(val id: String, val item: String, val place: Place)

    /** Its chip's key; null while closed. */
    val key: String? get() = target?.let { keyOf(it.id, it.item, place, opening) }

    /** Whether a box stands (or is on its way) in [place]. */
    fun isIn(place: Place): Boolean = target != null && this.place == place

    /** Whether the box answers message [id]'s [item] in [place] and can be written in (or soon will). */
    fun answers(id: String, item: String, place: Place): Boolean =
        (phase == Phase.Opening || phase == Phase.Open) && this.place == place && target == ReplyRef(id, item)

    /** A double tap, a swipe to reply, a tap on a thread whose box is open. */
    fun ask(id: String, item: String, place: Place): ReplyBox {
        val ask = Ask(id, item, place)
        return when (phase) {
            Phase.Closed -> opened(ask)
            Phase.Opening, Phase.Open ->
                if (answers(id, item, place)) copy(asks = asks + 1)
                else copy(phase = Phase.Cancelling, next = ask)
            // On its way out: the ask is kept and answered once it has settled.
            Phase.Cancelling, Phase.Sending -> copy(next = ask)
        }
    }

    /** The box has landed in its slot (move one is over). */
    fun arrived(): ReplyBox = if (phase == Phase.Opening) copy(phase = Phase.Open) else this

    /** Back, a tap outside, the keyboard going down on an empty box. */
    fun cancel(): ReplyBox = if (phase == Phase.Opening || phase == Phase.Open) copy(phase = Phase.Cancelling) else this

    /** Send: [text] goes as the reply, stamped [at]; only an open box sends. */
    fun send(text: String, at: Long): ReplyBox {
        val t = target ?: return this
        val k = key ?: return this
        if (phase != Phase.Open || text.isBlank()) return this
        return copy(phase = Phase.Sending, sent = SentBox(k, t.id, t.item, text, at))
    }

    /** The phase's move is over (the move back, or the Send's one move): closed, or opening what was asked for meanwhile. */
    fun settled(): ReplyBox = when (phase) {
        Phase.Cancelling, Phase.Sending -> {
            val closed = ReplyBox(opening = opening, asks = asks)
            next?.let { closed.opened(it) } ?: closed
        }
        else -> this
    }

    /** Dropped with no move (its page closed, its message gone). */
    fun dropped(): ReplyBox = ReplyBox(opening = opening, asks = asks)

    private fun opened(ask: Ask): ReplyBox =
        ReplyBox(Phase.Opening, ReplyRef(ask.id, ask.item), ask.place, opening + 1, asks + 1)

    companion object {
        fun keyOf(id: String, item: String, place: Place, opening: Int): String =
            (if (place == Place.Chat) "chat/$id/$item" else "page/$item") + "#" + opening

        /** The key a thread's unsent words are kept under ([key] without its opening). */
        fun wordsKey(key: String): String = key.substringBefore('#')
    }
}

/** A rectangle on the screen, in pixels from the left and the top (never mirrored: Hebrew and English alike). */
data class BoxRect(val left: Float, val top: Float, val width: Float, val height: Float) {
    fun moved(dx: Float, dy: Float): BoxRect = copy(left = left + dx, top = top + dy)

    companion object {
        fun lerp(a: BoxRect, b: BoxRect, t: Float): BoxRect = BoxRect(
            a.left + (b.left - a.left) * t, a.top + (b.top - a.top) * t,
            a.width + (b.width - a.width) * t, a.height + (b.height - a.height) * t,
        )
    }
}

/**
 * What each part of the screen does at progress [p] (0 to 1, eased) of a [ReplyBox]'s phase: every part reads the one
 * progress, so a combined move is one move (2026-12-02, hen: "one move animation").
 */
object ReplyBoxMotion {
    /** The moves' length; ease in-out. */
    const val MS = 300

    /**
     * How much of its height the box's slot takes (and with it the tray's border, or the later part it starts): it grows
     * as the box comes and shrinks as it goes.
     */
    fun slot(phase: ReplyBox.Phase, p: Float): Float = when (phase) {
        ReplyBox.Phase.Opening, ReplyBox.Phase.Cancelling -> p.coerceIn(0f, 1f)
        else -> 1f
    }

    /**
     * The height of a chip's seat in a tray: [full] is what stands in it now, measured. The box's own seat ([isBox])
     * grows and shrinks with [slot] unless what holds it does ([held]: a tray of only the box, a part it starts); on Send
     * the seat goes from the box's height ([boxHeight], negative when it never held the box: from nothing) to the chip's,
     * and a box that stays beside its chip (the message page's) closes by as much.
     */
    fun seatHeight(phase: ReplyBox.Phase, p: Float, isBox: Boolean, held: Boolean, boxHeight: Int, full: Int): Int = when (phase) {
        ReplyBox.Phase.Opening, ReplyBox.Phase.Cancelling -> if (held) full else (full * slot(phase, p)).toInt()
        ReplyBox.Phase.Sending ->
            if (isBox) (full * (1f - p.coerceIn(0f, 1f))).toInt()
            else (boxHeight.coerceAtLeast(0) + (full - boxHeight.coerceAtLeast(0)) * p.coerceIn(0f, 1f)).toInt()
        else -> full
    }

    /**
     * How much of its room the main writing box keeps at the bottom: it gives it up as it goes into the thread, and takes
     * it again as it comes back. On Send it has it all from the start: the end is laid out at once, the main box at rest
     * under the keyboard, uncovered as the keyboard goes.
     */
    fun composerRoom(phase: ReplyBox.Phase, p: Float): Float = when (phase) {
        // Each move lays out its end at once (2026-12-02, hen 18:33: "minimum movement, no slide down slide up") and the
        // list is drawn from where it was (listShift): going back and Send end with the composer's room, opening without.
        ReplyBox.Phase.Closed, ReplyBox.Phase.Sending, ReplyBox.Phase.Cancelling -> 1f
        ReplyBox.Phase.Opening, ReplyBox.Phase.Open -> 0f
    }

    /**
     * How much the line of faces under my last message shows (2026-12-02, hen: "in writing a reply, don't show the
     * avatars line"): it folds away in the box's opening move, stays away while the box is open, and is back with the
     * move that ends it (going back, or Send's one move), never a step of its own.
     */
    fun facesShown(phase: ReplyBox.Phase, p: Float): Float = when (phase) {
        ReplyBox.Phase.Closed -> 1f
        ReplyBox.Phase.Opening, ReplyBox.Phase.Cancelling -> 1f - p.coerceIn(0f, 1f)
        ReplyBox.Phase.Open -> 0f
        ReplyBox.Phase.Sending -> p.coerceIn(0f, 1f)
    }

    /** Whether the main writing box is drawn at its own place (else it is the box in the thread, or on its way). */
    fun composerShown(phase: ReplyBox.Phase): Boolean = phase == ReplyBox.Phase.Closed || phase == ReplyBox.Phase.Sending

    /**
     * The Send's one progress: the time's eased progress ([timeEased]), never ahead of the keyboard's own ([imeNow] of the
     * [imeFrom] it had when Send was pressed), so the list, which comes down with it, is never under the keyboard, and
     * never faster than the move's own length when the keyboard goes at once.
     */
    fun sendProgress(timeEased: Float, imeNow: Int, imeFrom: Int): Float {
        // Its last [LANDED] of the way counts as landed: the progress is 1 exactly there, so the move ends at its very end
        // (it ended at 0.98 and crept the rest on a clock of its own: the last frame stuck, a few pixels off, 17:42-17:49).
        val keyboard = if (imeFrom > 0) {
            val cut = imeFrom * LANDED
            1f - ((imeNow.coerceIn(0, imeFrom) - cut).coerceAtLeast(0f) / (imeFrom - cut))
        } else 1f
        return minOf(timeEased.coerceIn(0f, 1f), keyboard)
    }

    /** How much of the keyboard's way counts as landed (its last pixels, which some keyboards take long to give). */
    const val LANDED = 0.02f

    /**
     * How far the list is drawn from where it is laid out, on Send: it is laid out where it ends at once (the keyboard's
     * room gone, the main box's room back), and drawn from where it was ([from], the bottom edge of its rows on the screen
     * then) to there ([now], that edge as laid out now) by the one progress, so it moves once, straight.
     */
    /**
     * Where the box is on Send, riding with the list (2026-12-02, hen 16:35: "it feels like the box move slower than the
     * feed, can you make the box move together with the feed"): where it was ([sent], on the screen when Send was
     * pressed) is carried with the list's own move ([from] and [now] as in [listShift]), and from there it goes to its
     * reply's [chip] (as drawn, moving with the list already), so only its own turn into the chip is on top of the list's
     * move. A plain line from the screen's old place to the moving chip trailed the list by up to a quarter of its move.
     */
    fun sendFrame(p: Float, sent: BoxRect?, chip: BoxRect?, from: Float, now: Float): BoxRect? {
        val t = p.coerceIn(0f, 1f)
        val riding = sent?.moved(0f, -(from - now) * t) ?: return chip
        return if (chip == null) riding else BoxRect.lerp(riding, chip, t)
    }

    fun listShift(phase: ReplyBox.Phase, p: Float, from: Float, now: Float): Float = when (phase) {
        ReplyBox.Phase.Sending, ReplyBox.Phase.Opening -> (from - now) * (1f - p.coerceIn(0f, 1f))
        // Going back reads its progress from 1 to 0.
        ReplyBox.Phase.Cancelling -> (from - now) * p.coerceIn(0f, 1f)
        else -> 0f
    }

    /** How far the box has turned into its chip (its fill, outline, corners and words): only on Send. */
    fun morph(phase: ReplyBox.Phase, p: Float): Float = if (phase == ReplyBox.Phase.Sending) p.coerceIn(0f, 1f) else 0f

    /**
     * Where the travelling box is: between the [composer]'s bubble and the box's place in its [slot] while it opens and
     * goes back, between the slot and the reply's [chip] on Send. A place not known (not laid out yet, another window)
     * is left out: the box stays at the one that is. Null: nowhere to draw it.
     */
    fun frame(phase: ReplyBox.Phase, p: Float, composer: BoxRect?, slot: BoxRect?, chip: BoxRect?): BoxRect? {
        val t = p.coerceIn(0f, 1f)
        return when (phase) {
            ReplyBox.Phase.Opening, ReplyBox.Phase.Cancelling -> when {
                composer != null && slot != null -> BoxRect.lerp(composer, slot, t)
                else -> slot ?: composer
            }
            ReplyBox.Phase.Sending -> when {
                slot != null && chip != null -> BoxRect.lerp(slot, chip, t)
                else -> slot
            }
            else -> null
        }
    }
}
