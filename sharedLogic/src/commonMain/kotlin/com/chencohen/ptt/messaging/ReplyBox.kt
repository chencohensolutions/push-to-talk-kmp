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
     * Whether an opening in [place] keeps the screen laid out as it started until the move is over (2026-12-02, hen's
     * recording of 19:05). The chat's does: the keyboard's room and the bottom's fold are taken only in the frame the move
     * ends, and until then the rows are drawn going up to where that layout will have them ([openShift]). Laid out at its
     * end from the start, the list was already as short as it ends, so the rows above it were not there to draw (a black
     * band over the chat for the whole move), the buttons stood over the keyboard's place before it came, and the main box
     * was not at rest to leave from. Going back and Send end in the tall layout, so they lay their end out at once.
     */
    fun opensHeld(place: ReplyBox.Place): Boolean = place == ReplyBox.Place.Chat

    /**
     * How much of its room the main writing box keeps at the bottom. An opening that keeps its start ([opensHeld]) has it
     * until the box has arrived; while the box is open there is none; going back and Send lay out their end, with it.
     */
    fun composerRoom(phase: ReplyBox.Phase, place: ReplyBox.Place): Float = when (phase) {
        ReplyBox.Phase.Closed, ReplyBox.Phase.Sending, ReplyBox.Phase.Cancelling -> 1f
        ReplyBox.Phase.Opening -> if (opensHeld(place)) 1f else 0f
        ReplyBox.Phase.Open -> 0f
    }

    /**
     * How much what stands beside the main writing box (the + button) shows: it fades as the box leaves for the thread and
     * comes back as it comes home, in the same move (it used to vanish at the tap and pop back at the end).
     */
    fun composerSide(phase: ReplyBox.Phase, p: Float, place: ReplyBox.Place): Float = when (phase) {
        ReplyBox.Phase.Closed, ReplyBox.Phase.Sending -> 1f
        ReplyBox.Phase.Open -> 0f
        ReplyBox.Phase.Opening -> if (opensHeld(place)) 1f - p.coerceIn(0f, 1f) else 0f
        ReplyBox.Phase.Cancelling -> 1f - p.coerceIn(0f, 1f)
    }

    /**
     * The keyboard's room a move lays out, in pixels ([target]: the keyboard's whole height where its move is going,
     * nothing as it goes down); null: the keyboard's own, frame by frame. None on Send and going back (their end); what it
     * had as the box was asked for ([from]: nothing, or a keyboard already up for the main box) through an opening that
     * keeps its start ([opensHeld]); the whole height while the box is open and the keyboard is up ([now]: its inset; one
     * that comes late, after the box has opened without it, is followed as it comes).
     */
    fun keyboardRoom(phase: ReplyBox.Phase, place: ReplyBox.Place, target: Int, from: Int, now: Int): Int? = when (phase) {
        ReplyBox.Phase.Closed -> null
        ReplyBox.Phase.Sending, ReplyBox.Phase.Cancelling -> 0
        ReplyBox.Phase.Opening -> if (opensHeld(place)) from else target.takeIf { it > 0 }
        ReplyBox.Phase.Open -> target.takeIf { it > 0 && now >= it * (1f - LANDED) }
    }

    /**
     * How far up the chat's rows end when a box has opened, in pixels: the room the keyboard takes over the bottom of the
     * screen ([keyboardTo], less what it had already, [keyboardFrom]), less what the bottom gives up under them (the main
     * box's seat, [composer], and, folded under a keyboard, the button row as it stands now, [buttons]). With no keyboard
     * (another window's), or one that was up already, only the main box's room goes, and the rows come down by it.
     */
    fun openRise(keyboardFrom: Int, keyboardTo: Int, composer: Int, buttons: Int): Float =
        ((keyboardTo - keyboardFrom).coerceAtLeast(0) - composer - (if (keyboardTo > 0) buttons else 0)).toFloat()

    /**
     * An opening's progress from the keyboard's own: how far it has come ([now]) from where it was ([from]) to its whole
     * height ([full]), its last [LANDED] counting as come.
     */
    fun openProgress(now: Int, from: Int, full: Int): Float =
        if (full <= from) 1f else ((now - from).toFloat() / (full - from) / (1f - LANDED)).coerceIn(0f, 1f)

    /** How far the rows are drawn from where they are laid out through an opening that keeps its start: up by [rise] at its end. */
    fun openShift(p: Float, rise: Float): Float = -rise * p.coerceIn(0f, 1f)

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
        // (An opening laid out at its end, the message page's; the chat's keeps its start: openShift.)
        ReplyBox.Phase.Sending, ReplyBox.Phase.Opening -> (from - now) * (1f - p.coerceIn(0f, 1f))
        // Going back reads its progress from 1 to 0.
        ReplyBox.Phase.Cancelling -> (from - now) * p.coerceIn(0f, 1f)
        else -> 0f
    }

    /**
     * How far down the screen what the travelling box goes to (the box in its seat as it opens, its reply's chip on Send)
     * still has to go before the move is over, in pixels (negative: up), so the box can go to where that WILL be, on one
     * straight line by the one progress (2026-12-02, hen 19:24: "all objects should move only in straight line, not
     * jumping or curve movements"): going to where it is in each frame, itself on its way, bent the path. What is left
     * of: the rows' drawn shift ([shiftNow] to [shiftEnd]), the growing of its seat and of what holds the seat
     * ([growLeft]: what they still gain in height, which lifts what stands on top in them), the line of faces under it
     * ([facesNow] to [facesEnd], its height; 0 and 0 where it is not under the box), and the list's glide to the box
     * ([glideLeft]).
     */
    fun ahead(shiftNow: Float, shiftEnd: Float, growLeft: Int, facesNow: Int, facesEnd: Int, glideLeft: Float): Float =
        (shiftEnd - shiftNow) - growLeft - (facesEnd - facesNow) + glideLeft

    /**
     * The travelling box on its straight line: from where it leaves ([from]) to where it lands ([to], fixed through the
     * move), every edge by the same progress. Going back reads the progress from 1 to 0 on the same line.
     */
    fun straight(p: Float, from: BoxRect?, to: BoxRect?): BoxRect? = when {
        from != null && to != null -> BoxRect.lerp(from, to, p.coerceIn(0f, 1f))
        else -> to ?: from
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
