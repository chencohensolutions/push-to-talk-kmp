package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.CallStarts
import com.chencohen.ptt.talk.HandsFreeClock
import com.chencohen.ptt.talk.HungUp

// The floating window's content in shared code (2026-11-30, refactor step 3, the report's 3.4): what the floating
// window shows is worked out here from the live view and the front, and the window only draws it. Before, it was fed
// by hand-made calls from the notification, the chat, full screen and the app (show, burstEnded, liveRow, takeOver,
// handBack, backFromFull, leftApp, leftChat, cameToFront, windowClosed, chatOpened), each a moment late or early (P3),
// and it held the bar's target itself (D9).

/**
 * One item of the floating window's top row: someone talking to me in [chat] ([user], [device]), or my push there
 * ([mine]); on video or voice, hands-free and since when, urgent. [key] is (chat, who): an item the chat's own row
 * showed a moment ago, with the same key, comes over in place (a drawing matter: LiveHandoff).
 */
data class RowItem(
    val chat: String,
    val user: String,
    val device: Int,
    val mine: Boolean,
    val video: Boolean,
    val handsFree: Boolean,
    val since: Long,
    val handsFreeSince: Long,
    val urgent: Boolean,
    /** Mine, locked on video: while it is still a voice pill it shows no clock ([MyPush.clockOnVoicePill]). */
    val toVideo: Boolean = false,
    /**
     * Theirs in a chat I silenced (BarButtons.Silence.ON) while they go on talking: without the bar the pill stays, its
     * Silence lit, so a tap on it turns the silence off again (2026-12-19, "C, no bar").
     */
    val silenced: Boolean = false,
) {
    val key: String get() = if (mine) "$chat|" else "$chat|$user.$device"
}

/**
 * The floating bar: the chat Push talks to ([chat], the store's target), the faces of the chats live to me when two
 * or more are ([faces], in the order they started), who talks to me there ([theirs]) and my push there ([mine]) and its
 * buttons ([buttons], BarButtons).
 */
data class BarView(
    val chat: String,
    val faces: List<String>,
    val theirs: LiveTalker?,
    val mine: MyPush?,
    val buttons: BarButtons.Shown,
) {
    /** Something is live on it now (else it only stays for a reply). */
    val live: Boolean get() = theirs != null || mine != null
}

/**
 * What the floating window shows: the bar ([bar], null: none), the top row ([row]), whether the bar only stays after
 * a push or a call ended ([barStays]: for a reply, until it is swiped away or its chat comes on screen), and the
 * floating chat's chat whose live row the window draws ([rowChat]; that chat has its own buttons, so no bar for it).
 */
/**
 * The row's voice pills on the old bar's card, a level above or below its buttons ([BarCard]): where the bar is still the
 * bar though the card could form (the lock view or a ringing call at the top, the bottom dock). Where the bar is docked
 * is the window's own matter. The top dock itself is the merged card ([MergedTop]).
 */
data class TopCard(
    val pills: List<RowItem>,
    val buttons: BarButtons.Shown,
) {
    companion object {
        /** The card for [bar] over [row] (FloatingView.row); null: no card (nothing live on it, or a video). */
        fun of(bar: BarView, row: List<RowItem>): TopCard? =
            if (row.isEmpty() || row.any { it.video }) null else TopCard(row, bar.buttons)
    }
}

/**
 * What the merged floating bar holds at the top dock (hen 2026-12-02/03; [MergedCard] places it): the bar's chat, each
 * side's state ([her], [me]), the one timer's start ([timerSince], 0: no timer), the videos, the buttons, her face's
 * [circle], whether my audio goes out ([sending]: the rim) and whether I silenced the chat ([dimmed]: her face).
 */
data class MergedTop(
    val chat: String,
    val her: SideState,
    val me: SideState,
    val timerSince: Long,
    val videoHers: RowItem?,
    val videoMine: RowItem?,
    val buttons: BarButtons.Shown,
    val circle: FaceCircle,
    val sending: Boolean,
    val dimmed: Boolean,
) {
    companion object {
        /**
         * The card for [bar] over [row] (FloatingView.row; only the bar's chat's items count) in [live]. A quiet bar,
         * as one that stays for a reply, is a card too.
         */
        fun of(bar: BarView, row: List<RowItem>, live: LiveView): MergedTop? {
            val chat = live.chat(bar.chat)
            val items = row.filter { it.chat == bar.chat }
            val theirs = items.filter { !it.mine }.maxByOrNull { it.since }
            val her = when {
                theirs == null -> SideState.QUIET
                !theirs.handsFree -> SideState.HOLD
                theirs.video -> SideState.VIDEO
                else -> SideState.HANDS_FREE
            }
            // Mine from the bar, not the row: the row leaves out a push still connecting.
            val mine = bar.mine
            val myItem = items.firstOrNull { it.mine }
            val me = when {
                mine == null -> SideState.QUIET
                !mine.handsFree -> SideState.HOLD
                myItem?.video == true -> SideState.VIDEO
                else -> SideState.HANDS_FREE
            }
            val timerSince = when (MergedCard.timer(her, me)) {
                MergedTimer.NONE -> 0L
                MergedTimer.HERS -> HandsFreeClock.single(theirs!!.handsFreeSince, theirs.since)
                MergedTimer.MINE -> HandsFreeClock.single(mine!!.handsFreeSince, mine.since)
                MergedTimer.JOINT -> chat.callSince
                    ?: HandsFreeClock.joined(listOf(theirs!!.handsFreeSince to theirs.since, mine!!.handsFreeSince to mine.since))
            }
            return MergedTop(
                chat = bar.chat,
                her = her,
                me = me,
                timerSince = timerSince,
                videoHers = theirs?.takeIf { her == SideState.VIDEO },
                videoMine = myItem?.takeIf { me == SideState.VIDEO },
                buttons = bar.buttons,
                circle = chat.faceCircle,
                sending = chat.sendingShown,
                dimmed = chat.muted,
            )
        }
    }
}

/**
 * Her side held over the gap between two of her hands-free pushes (2026-12-03: the card closed and opened again at a
 * renewal, and Hang up moved from under a tap). Her last hands-free or video side stays while the chat's call goes on
 * (ChatLive.callSince, kept through a renewal's gap), at most [CallStarts.GRACE_MS]: my own hands-free keeps that call
 * on after she stops. What shows of her for that moment as quiet, or as a push only held (her next one, before it says
 * it is hands-free), is not taken. A side that only just went quiet stays as long as its pill would. One per card, on
 * one thread.
 */
class HerHold {
    private var chat: String? = null
    private var side = SideState.QUIET
    private var goneAt = 0L

    /** [now] as the card shows it at [at]; [inCall]: the chat has a call time; [justTalked]: her push ended a moment ago. */
    fun of(chat: String?, now: SideState, inCall: Boolean, justTalked: Boolean, at: Long): SideState {
        if (chat != this.chat) {
            this.chat = chat
            side = SideState.QUIET
            goneAt = 0L
        }
        val wasOn = side == SideState.HANDS_FREE || side == SideState.VIDEO
        // Hands-free again, as before: the gap is over. Without video yet, a video side waits for it.
        val back = now == SideState.VIDEO || (now == SideState.HANDS_FREE && !(side == SideState.VIDEO && goneAt != 0L))
        if (!back && wasOn && inCall) {
            if (goneAt == 0L) goneAt = at
            if (at - goneAt <= CallStarts.GRACE_MS) return side
        }
        if (now == SideState.QUIET && justTalked && side != SideState.QUIET) return side
        side = now
        goneAt = 0L
        return now
    }
}

data class FloatingView(
    val bar: BarView?,
    val row: List<RowItem>,
    /** Only with the bar ([FloatingView.BAR_SHOWN]); without it the [chip] is the way back for a reply. */
    val barStays: Boolean,
    val rowChat: String?,
    /** The voice pills on the old bar's card ([TopCard]); null: no card. */
    val card: TopCard?,
    /** The row's call-ended pill ([CallEnded]); null: none. */
    val ended: EndedItem?,
    /** What the merged floating bar holds if it is docked at the top ([MergedTop]); null: no bar. Not drawn yet. */
    val merged: MergedTop? = null,
    /** Their voice ended a moment ago: their pill, still there for my answer ([FloatChip]); null: none. */
    val chip: ChipItem? = null,
    /**
     * Without the bar: the chats whose hands-free call goes on off screen, through its renewals' gaps too (the bar held
     * them before: FloatingStore's "a hands-free call off screen keeps its bar"), so the call's pill keeps them.
     */
    val calls: List<String> = emptyList(),
) {
    /** Anything shows. */
    val showing: Boolean get() = bar != null || row.isNotEmpty() || ended != null || chip != null

    /** The view with nothing of [chat] (null: as it is), which another screen of Talk shows by itself: the camera, of the chat it films live for. */
    fun without(chat: String?): FloatingView {
        if (chat == null) return this
        val others = row.filter { it.chat != chat }
        return copy(
            bar = bar?.takeIf { it.chat != chat }, row = others, rowChat = if (rowChat == chat) others.lastOrNull()?.chat else rowChat,
            card = card.takeIf { rowChat != chat }, ended = ended?.takeIf { it.chat != chat }, merged = merged?.takeIf { it.chat != chat },
            chip = chip?.takeIf { it.chat != chat }, calls = calls - chat,
        )
    }

    /** [chat]'s items in the row. */
    fun rowOf(chat: String): List<RowItem> = row.filter { it.chat == chat }

    companion object {
        val NONE = FloatingView(null, emptyList(), barStays = false, rowChat = null, card = null, ended = null)

        /**
         * The floating bar shows over other apps (2026-12-19, hen chose "C, no bar" of
         * docs/screens/mocks/floating-bar-rethink: false). Off, nothing of the bar (its face, its half moon, the merged card
         * at the top) shows; their voice pill at the top has Silence, a tap on it opens the floating chat's drawer, and a
         * chip stays 10 s after their voice with a Push to answer ([FloatChip]). The lock view keeps its bar. The bar's code stays until it is
         * deleted in a follow-up.
         */
        const val BAR_SHOWN: Boolean = false

        /**
         * What a tap on the call's pill or card at the top opens over other apps (2026-12-20, hen: "i thought that no bar
         * is with option to expand the pill into floating window with hangout and chat"): with no bar, the floating
         * chat's drawer for that chat (its messages, text box, Silence, Push, Hang up, the call under its header, a tap
         * there full screen); with the bar, full screen as before; on the lock view, nothing (a touch on its pieces).
         * Inside the app the call's tap is full screen whatever this says.
         */
        fun callTap(barShown: Boolean = BAR_SHOWN, lockView: Boolean): CallTap = when {
            lockView -> CallTap.TOUCH
            barShown -> CallTap.FULL_SCREEN
            else -> CallTap.DRAWER
        }

        /** [chat]'s row items in [view]: everyone talking to me there (not muted), then my push while it is live. */
        fun itemsOf(view: LiveView, chat: String): List<RowItem> = itemsOf(view, chat, false)

        /**
         * As above; [silencedToo]: in a chat I silenced, those still talking there too, as [RowItem.silenced] (without
         * the bar, so the pill's Silence can be turned off).
         */
        fun itemsOf(view: LiveView, chat: String, silencedToo: Boolean): List<RowItem> {
            val c = view.chat(chat)
            val talking = if (silencedToo && c.muted && c.silenced.isNotEmpty()) c.everyone else c.talkers
            val theirs = talking.map { t -> RowItem(chat, t.user, t.device, false, t.video, t.handsFree, t.since, t.handsFreeSince, t.urgent, silenced = t in c.silenced) }
            val mine = c.mine?.takeIf { it.live }?.let { m -> RowItem(chat, "", 0, true, m.video, m.handsFree, m.since, m.handsFreeSince, m.urgent, toVideo = m.mode == PushMode.HANDS_FREE_VIDEO) }
            // Their sound still playing after they stopped talking here (played from behind): an item for it too, so
            // what I hear is always seen.
            val playing = c.playing?.takeIf { theirs.isEmpty() && HangUps.liveToMe(c) }
                ?.let { p -> RowItem(chat, p.from, 0, false, p.video, false, view.live[chat] ?: 0L, 0L, false) }
            return theirs + listOfNotNull(playing, mine)
        }
    }
}

/**
 * The floating window's store (one per app, on one thread): [update] works out the [FloatingView] from the live view
 * and the front, with what it remembers between two changes: each live chat's first start (TalkTarget, so a renewal
 * doesn't move the target), the face tapped ([tap]), the chats swiped away ([swipedAway]: nothing of theirs until
 * their next push, or until their chat is opened in the app), and the chat the bar stays for after its push ended.
 *
 * The rules (FloatingViewTest):
 * - A chat on the app's screen, and every chat while a chat screen, the Talk tab or full screen is in front, shows nothing here: its
 *   own row and buttons are there (the other chats as small pills in it: OtherChatPills). So does every chat while the
 *   app is in front with a hands-free call on (the call at the top of its screens draws it: CallOfLive).
 * - Every other chat live to me, and the chat of my push, shows: in the row, and on the bar (the target; faces when
 *   two or more). The floating chat's chat shows in the row only.
 * - The bar's chat that goes quiet off screen keeps the bar for a reply, until it is swiped away, its chat comes on
 *   screen, a chat screen opens, or the app comes to the front with nothing live elsewhere.
 * - A hands-free call off screen keeps its bar through its renewals' gaps, whatever showed before (leaving its open
 *   chat in such a gap shows it), and a call swiped away stays away through them (until its chat is opened in the app).
 * - Full screen left with nothing live: the bar again for its chat.
 *
 * Without the bar ([barShown] false, [FloatingView.BAR_SHOWN]; the lock view keeps it): nothing stays for a reply but
 * the chip ([FloatChip]); the row's own chat is the floating chat's, else the newest to start, else the chip's; a chat
 * I silenced while they go on talking keeps its pill ([RowItem.silenced]); and a hands-free call off screen is kept
 * through its gaps in [FloatingView.calls] for the call's pill.
 */
class FloatingStore(private val barShown: Boolean) {
    /** As [FloatingView.BAR_SHOWN] says. */
    constructor() : this(FloatingView.BAR_SHOWN)

    private val target = TalkTarget()
    private val chips = FloatChip()

    /** The chip's Push is held, or was let go ([FloatChip.hold]). */
    fun chipHold(on: Boolean, send: Boolean = true) {
        chips.hold(on, send)
    }

    /** The chip was swiped up ([FloatChip.away]). */
    fun chipAway() {
        chips.away()
    }

    private var stays: String? = null
    private val away = HashSet<String>()
    private var lastFront = Front()

    /** The call-ended pill tapped away: that call end's [HungUp.at]. */
    var endedTapped = 0L
        private set

    /** The call-ended pill was tapped: it goes now. */
    fun tapEnded(at: Long) {
        endedTapped = at
    }

    /** What the floating window shows now. */
    var view: FloatingView = FloatingView.NONE
        private set

    /** The face of [chat] was tapped on the bar: it is the target while it is live with another. */
    fun tap(chat: String) {
        target.tap(chat)
    }

    /** The bar was swiped away: nothing of its chats shows until their next push, or until its chat is opened in the app. */
    fun swipedAway() {
        view.bar?.let { bar ->
            away += bar.faces.ifEmpty { listOf(bar.chat) }
            away += bar.chat
        }
        away += view.row.map { it.chat }
        stays = null
    }

    fun update(live: LiveView, front: Front, now: Long): FloatingView {
        val prevFront = lastFront
        lastFront = front
        val prev = view
        val noBar = !barShown && !front.lockView
        val awayBefore = away.toSet()
        // Came to the front: what stayed for a reply goes (nothing live elsewhere keeps it).
        if (front.appOn && !prevFront.appOn) stays = null
        stays?.let { if (front.onScreen(it)) stays = null }
        // Live to me: talking to me, or their live push still playing here though they stopped (2026-12-01, hen: "when
        // leaving app, i don't see the floating layout, i still hear him").
        // Without the bar, a chat I silenced while they go on talking there keeps its pill, Silence lit on it.
        val silencedChats = if (noBar) live.chats.values.filter { it.muted && it.silenced.isNotEmpty() }.map { it.chat } else emptyList()
        val theirs = (live.live.keys + live.chats.values.filter { HangUps.liveToMe(it) }.map { it.chat } + silencedChats).toSet()
        val mineChats = live.chats.values.filter { it.mine != null }.map { it.chat }
        // A hands-free call goes on through its renewals' gaps (TalkUiState.callSince, kept for a renewal's grace).
        val calls = live.chats.values.filter { it.callSince != null }.map { it.chat }
        // A chat swiped away comes back with its next push (once it is no longer live, nor in a call), or once it was opened in the app.
        away.retainAll { it in theirs || it in mineChats || it in calls }
        // Opened in the app since: no longer away. Leaving it again is a new exit, and its run floats as any other.
        away.removeAll { front.onScreen(it) }
        // The app in front while a hands-free call is on anywhere: the call at the top of its screens draws it
        // (CallOfLive; 2026-12-09, hen), so nothing floats over the app for any chat either.
        val covered = front.chatScreen != null || (front.appOn && !front.lockView && CallOfLive.shown(live, pushes = false) != null)
        if (covered) stays = null
        val candidates = (theirs + mineChats).distinct().filter { !front.onScreen(it) && it !in away }
        val floatingChat = front.floatingChat
        val barChats = if (covered) emptyList() else candidates.filter { it != floatingChat }
        // Each one's start: their newest push's, or my run's; a renewal keeps the first (TalkTarget).
        val starts = LinkedHashMap<String, Long>()
        for (c in barChats) starts[c] = live.live[c] ?: live.chat(c).mine?.since?.takeIf { it > 0 } ?: live.chat(c).silenced.firstOrNull()?.since ?: now
        val pinned = barChats.firstOrNull { live.chat(it).mine?.live == true }
        val runs = target.runs(starts, pinned, pinned?.let { starts[it] } ?: now, now)
        val (order, chosen) = LiveView.pick(starts, runs)
        if (chosen != null || noBar) stays = null
        else if (!covered) {
            // A hands-free call off screen between two of its pushes (a renewal's gap): its bar all the same (2026-11-30,
            // hen: back in the chat their run was handed to it, and going home while they were still hands-free showed
            // no bar when the app left in such a gap: nothing was live that moment and nothing had shown before, the
            // chat being open, so nothing stayed for a reply either, until their next push came, if it did).
            calls.firstOrNull { !front.onScreen(it) && it !in away && it != floatingChat }?.let { stays = it }
            // Nothing live off screen: the bar that showed for a chat that just went quiet stays for a reply.
            // Silenced, it stays too, whatever showed live: its Silence is where it is turned off.
            prev.bar?.takeIf { it.live || live.chat(it.chat).muted }?.chat?.let { was ->
                if (!front.onScreen(was) && was !in away && was != floatingChat) stays = was
            }
            // Full screen left with nothing live (back, or home): the bar again for its chat.
            val full = prevFront.shown[Surface.FULL_SCREEN]
            if (full != null && front.shown[Surface.FULL_SCREEN] == null && !front.onScreen(full) && full !in away) stays = full
        }
        val barChat = chosen ?: stays
        val bar = barChat?.takeIf { !noBar }?.let { c ->
            val chat = live.chat(c)
            BarView(
                chat = c,
                faces = if (chosen != null && order.size >= 2) order else emptyList(),
                theirs = if (chosen != null) chat.them else null,
                mine = if (chosen != null) chat.mine else null,
                buttons = chat.bar,
            )
        }
        val floatingRow = floatingChat?.takeIf { it in candidates }
        val row = (if (covered) emptyList() else order).flatMap { FloatingView.itemsOf(live, it, noBar) } +
            (floatingRow?.let { FloatingView.itemsOf(live, it, noBar) } ?: emptyList())
        // Their voice that ended outside the app: its chip, without the bar.
        // Not after a hang up there (mine, or theirs with its call-ended pill): there is nobody to answer.
        val chip = if (!noBar) null else chips.update(
            row, now, drawer = floatingChat != null,
            inCall = { c ->
                // Someone still hands-free, or maybe only a renewal's gap; once they said they stopped it is over at once.
                val chat = live.chat(c)
                CallOfLive.plan(chat).kind != CallCard.Kind.NONE || (chat.callSince != null && !CallChatKeep.over(chat, now))
            },
        ) { c ->
            covered || front.onScreen(c) || c in awayBefore || c in away || live.chat(c).hungUp?.let { now - it.at < FloatChip.SHOW_MS } == true
        }
        // The row's own chat: the floating chat's; without the bar, else the newest to start, else the chip's.
        val rowChat = floatingRow ?: if (noBar && !covered) chosen ?: chip?.chat else null
        // The card's top level: the bar's own items (the floating chat's row isn't on it).
        val barItems = (if (covered) emptyList() else order).flatMap { FloatingView.itemsOf(live, it) }
        val card = bar?.let { b -> TopCard.of(b, barItems) }
        val merged = bar?.let { b -> MergedTop.of(b, barItems, live) }
        // The call-ended pill: of the newest call someone ended while I was live in it, its chat off screen.
        val ended = if (covered) null else live.hungUps.keys
            .filter { !front.onScreen(it) && it !in away }
            .mapNotNull { c -> CallEnded.showing(live.chat(c), now, endedTapped)?.let { EndedItem(c, it.by, it.at) } }
            .maxByOrNull { it.at }
        // Without the bar, the calls it kept through their gaps: the call's pill keeps them (FloatingCall).
        val kept = if (!noBar || covered) emptyList() else calls.filter { !front.onScreen(it) && it !in away }
        view = FloatingView(bar, row, barStays = bar != null && chosen == null, rowChat = rowChat, card = card, ended = ended, merged = merged, chip = chip, calls = kept)
        return view
    }
}

/** What a tap on the call at the top opens over other apps ([FloatingView.callTap]). */
enum class CallTap { DRAWER, FULL_SCREEN, TOUCH }
