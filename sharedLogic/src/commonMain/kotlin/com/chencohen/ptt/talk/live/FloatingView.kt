package com.chencohen.ptt.talk.live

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
 * The floating bar as one card, when it is docked at the top (2026-11-30, hen's "B", and option A of
 * mockups/top-dock/video-card.png for video): its top level is either the row's voice pills ([pills]) or ONE video
 * ([video], theirs or mine), the card widened to it, with [face]'s pill on the video's bottom corner at the start side
 * ("" mine) and the call clock under the video from [clockSince] (0: none, a held push); then the thin line and the
 * bar's buttons ([buttons]: the chat button and the one button, BarButtons). Where the bar is docked is the window's
 * own matter: this is what the card holds if it is at the top.
 */
data class TopCard(
    val video: RowItem?,
    val face: String?,
    val clockSince: Long,
    val pills: List<RowItem>,
    val buttons: BarButtons.Shown,
) {
    companion object {
        /**
         * The card for [bar] over [row] (FloatingView.row) in [live] at [now]; null: no card (nothing live on the bar,
         * or more than the one video option A holds: two videos, or another chat beside a video, which keep their own
         * place as before).
         */
        fun of(bar: BarView, row: List<RowItem>, live: LiveView): TopCard? {
            if (row.isEmpty()) return null
            val videos = row.filter { it.video }
            if (videos.isEmpty()) return TopCard(null, null, 0L, row, bar.buttons)
            val v = videos.singleOrNull() ?: return null
            // Only the video's chat, and nothing else of theirs: my voice push there is said by the one button.
            if (row.any { it.chat != v.chat } || row.any { !it.video && !it.mine }) return null
            // The call clock, as today's pills: the chat's call time, else from the hands-free starts (joined: the
            // first of them; one: its own); a held push has none.
            val handsFree = row.filter { it.handsFree }
            val clock = live.chat(v.chat).callSince
                ?: if (handsFree.isEmpty()) 0L else HandsFreeClock.joined(handsFree.map { it.handsFreeSince to it.since })
            return TopCard(v, if (v.mine) "" else v.user, clock, emptyList(), bar.buttons)
        }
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

data class FloatingView(
    val bar: BarView?,
    val row: List<RowItem>,
    val barStays: Boolean,
    val rowChat: String?,
    /** What the bar holds as one card if it is docked at the top ([TopCard]); null: no card. */
    val card: TopCard?,
    /** The row's call-ended pill ([CallEnded]); null: none. */
    val ended: EndedItem?,
    /** What the merged floating bar holds if it is docked at the top ([MergedTop]); null: no bar. Not drawn yet. */
    val merged: MergedTop? = null,
) {
    /** Anything shows. */
    val showing: Boolean get() = bar != null || row.isNotEmpty() || ended != null

    /** [chat]'s items in the row. */
    fun rowOf(chat: String): List<RowItem> = row.filter { it.chat == chat }

    companion object {
        val NONE = FloatingView(null, emptyList(), barStays = false, rowChat = null, card = null, ended = null)

        /** [chat]'s row items in [view]: everyone talking to me there (not muted), then my push while it is live. */
        fun itemsOf(view: LiveView, chat: String): List<RowItem> {
            val c = view.chat(chat)
            val theirs = c.talkers.map { t -> RowItem(chat, t.user, t.device, false, t.video, t.handsFree, t.since, t.handsFreeSince, t.urgent) }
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
 *   own row and buttons are there (the other chats as small pills in it: OtherChatPills).
 * - Every other chat live to me, and the chat of my push, shows: in the row, and on the bar (the target; faces when
 *   two or more). The floating chat's chat shows in the row only.
 * - The bar's chat that goes quiet off screen keeps the bar for a reply, until it is swiped away, its chat comes on
 *   screen, a chat screen opens, or the app comes to the front with nothing live elsewhere.
 * - A hands-free call off screen keeps its bar through its renewals' gaps, whatever showed before (leaving its open
 *   chat in such a gap shows it), and a call swiped away stays away through them (until its chat is opened in the app).
 * - Full screen left with nothing live: the bar again for its chat.
 */
class FloatingStore {
    private val target = TalkTarget()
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
        // Came to the front: what stayed for a reply goes (nothing live elsewhere keeps it).
        if (front.appOn && !prevFront.appOn) stays = null
        stays?.let { if (front.onScreen(it)) stays = null }
        // Live to me: talking to me, or their live push still playing here though they stopped (2026-12-01, hen: "when
        // leaving app, i don't see the floating layout, i still hear him").
        val theirs = (live.live.keys + live.chats.values.filter { HangUps.liveToMe(it) }.map { it.chat }).toSet()
        val mineChats = live.chats.values.filter { it.mine != null }.map { it.chat }
        // A hands-free call goes on through its renewals' gaps (TalkUiState.callSince, kept for a renewal's grace).
        val calls = live.chats.values.filter { it.callSince != null }.map { it.chat }
        // A chat swiped away comes back with its next push (once it is no longer live, nor in a call), or once it was opened in the app.
        away.retainAll { it in theirs || it in mineChats || it in calls }
        // Opened in the app since: no longer away. Leaving it again is a new exit, and its run floats as any other.
        away.removeAll { front.onScreen(it) }
        val covered = front.chatScreen != null
        if (covered) stays = null
        val candidates = (theirs + mineChats).distinct().filter { !front.onScreen(it) && it !in away }
        val floatingChat = front.floatingChat
        val barChats = if (covered) emptyList() else candidates.filter { it != floatingChat }
        // Each one's start: their newest push's, or my run's; a renewal keeps the first (TalkTarget).
        val starts = LinkedHashMap<String, Long>()
        for (c in barChats) starts[c] = live.live[c] ?: live.chat(c).mine?.since?.takeIf { it > 0 } ?: now
        val pinned = barChats.firstOrNull { live.chat(it).mine?.live == true }
        val runs = target.runs(starts, pinned, pinned?.let { starts[it] } ?: now, now)
        val (order, chosen) = LiveView.pick(starts, runs)
        if (chosen != null) stays = null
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
        val bar = barChat?.let { c ->
            val chat = live.chat(c)
            BarView(
                chat = c,
                faces = if (chosen != null && order.size >= 2) order else emptyList(),
                theirs = if (chosen != null) chat.them else null,
                mine = if (chosen != null) chat.mine else null,
                buttons = chat.bar,
            )
        }
        val rowChat = floatingChat?.takeIf { it in candidates }
        val row = (if (covered) emptyList() else order).flatMap { FloatingView.itemsOf(live, it) } +
            (rowChat?.let { FloatingView.itemsOf(live, it) } ?: emptyList())
        // The card's top level: the bar's own items (the floating chat's row isn't on it).
        val barItems = (if (covered) emptyList() else order).flatMap { FloatingView.itemsOf(live, it) }
        val card = bar?.let { b -> TopCard.of(b, barItems, live) }
        val merged = bar?.let { b -> MergedTop.of(b, barItems, live) }
        // The call-ended pill: of the newest call someone ended while I was live in it, its chat off screen.
        val ended = if (covered) null else live.hungUps.keys
            .filter { !front.onScreen(it) && it !in away }
            .mapNotNull { c -> CallEnded.showing(live.chat(c), now, endedTapped)?.let { EndedItem(c, it.by, it.at) } }
            .maxByOrNull { it.at }
        view = FloatingView(bar, row, barStays = bar != null && chosen == null, rowChat = rowChat, card = card, ended = ended, merged = merged)
        return view
    }
}
