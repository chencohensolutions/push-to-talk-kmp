package com.chencohen.ptt

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.chencohen.ptt.OverlayTime.stopGlide
import com.chencohen.ptt.FloatingBar.Shown
import com.chencohen.ptt.FloatingBar.app
import com.chencohen.ptt.FloatingBar.barLength
import com.chencohen.ptt.FloatingBar.chatMuted
import com.chencohen.ptt.FloatingBar.muteShown
import com.chencohen.ptt.FloatingBar.pillMute
import com.chencohen.ptt.FloatingBar.pillHang
import com.chencohen.ptt.FloatingBar.busy
import com.chencohen.ptt.FloatingBar.chat
import com.chencohen.ptt.FloatingBar.chatFaceOf
import com.chencohen.ptt.FloatingBar.chosenChat
import com.chencohen.ptt.FloatingBar.endTalk
import com.chencohen.ptt.FloatingBar.fitLocked
import com.chencohen.ptt.FloatingBar.forget
import com.chencohen.ptt.FloatingBar.from
import com.chencohen.ptt.FloatingBar.hintsFade
import com.chencohen.ptt.FloatingBar.hintsOn
import com.chencohen.ptt.FloatingBar.hintsShown
import com.chencohen.ptt.FloatingBar.letGoOfPress
import com.chencohen.ptt.FloatingBar.liveVideo
import com.chencohen.ptt.FloatingBar.locked
import com.chencohen.ptt.FloatingBar.makeBar
import com.chencohen.ptt.FloatingBar.morphPill
import com.chencohen.ptt.FloatingBar.pendingBack
import com.chencohen.ptt.FloatingBar.pill
import com.chencohen.ptt.FloatingBar.pillChat
import com.chencohen.ptt.FloatingBar.pillDecline
import com.chencohen.ptt.FloatingBar.pillMorph
import com.chencohen.ptt.FloatingBar.pillMuted
import com.chencohen.ptt.FloatingBar.pillStop
import com.chencohen.ptt.FloatingBar.pulse
import com.chencohen.ptt.FloatingBar.ringing
import com.chencohen.ptt.FloatingBar.shapePill
import com.chencohen.ptt.FloatingBar.showChatFace
import com.chencohen.ptt.FloatingBar.showMode
import com.chencohen.ptt.FloatingBar.shownFor
import com.chencohen.ptt.FloatingBar.stopShown
import com.chencohen.ptt.FloatingBar.takeOverNow
import com.chencohen.ptt.FloatingBar.talking
import com.chencohen.ptt.FloatingBar.title
import com.chencohen.ptt.FloatingBar.updateFaces
import com.chencohen.ptt.FloatingBar.urgent
import com.chencohen.ptt.FloatingLook.BAR_DP
import com.chencohen.ptt.FloatingLook.BAR_LABEL_ROOM_DP
import com.chencohen.ptt.FloatingLook.BAR_SHADOW_ROOM_DP
import com.chencohen.ptt.FloatingLook.BURST_HOLD_MS
import com.chencohen.ptt.FloatingLook.INSIDE_ROOM_DP
import com.chencohen.ptt.FloatingLook.HINTS_DP
import com.chencohen.ptt.FloatingLook.PEEK_ABOVE_DP
import com.chencohen.ptt.FloatingLook.PEEK_DP
import com.chencohen.ptt.FloatingLook.PEEK_SIDE_DP
import com.chencohen.ptt.FloatingLook.PEEK_TOUCH_DP
import com.chencohen.ptt.FloatingLook.PILL_WINDOW_DP
import com.chencohen.ptt.FloatingLook.IDLE_PUSH_DP
import com.chencohen.ptt.FloatingLook.LOCK_WORDS_ROOM_DP
import com.chencohen.ptt.FloatingLook.PLACES
import com.chencohen.ptt.FloatingLook.SLIDE_MS
import com.chencohen.ptt.FloatingLook.TAG
import com.chencohen.ptt.FloatingLook.TEAL
import com.chencohen.ptt.FloatingLook.dp
import com.chencohen.ptt.FloatingLook.main
import com.chencohen.ptt.FloatingLook.statusBarHeight
import com.chencohen.ptt.FloatingLook.view
import com.chencohen.ptt.FloatingRow.anchorTop
import com.chencohen.ptt.FloatingRow.bothLive
import com.chencohen.ptt.FloatingRow.frontLeftAt
import com.chencohen.ptt.FloatingRow.hideSoon
import com.chencohen.ptt.FloatingRow.hideTop
import com.chencohen.ptt.FloatingRow.liveRow
import com.chencohen.ptt.FloatingRow.mySince
import com.chencohen.ptt.FloatingRow.outside
import com.chencohen.ptt.FloatingRow.outsideChat
import com.chencohen.ptt.FloatingRow.refreshTop
import com.chencohen.ptt.FloatingRow.removeTop
import com.chencohen.ptt.FloatingRow.restTop
import com.chencohen.ptt.FloatingRow.rowChat
import com.chencohen.ptt.FloatingRow.size
import com.chencohen.ptt.FloatingRow.thaw
import com.chencohen.ptt.FloatingRow.theirBox
import com.chencohen.ptt.FloatingRow.theirShownChat
import com.chencohen.ptt.FloatingRow.theirSince
import com.chencohen.ptt.FloatingRow.topCard
import com.chencohen.ptt.FloatingRow.topMotion
import com.chencohen.ptt.FloatingRow.topOnScreen
import com.chencohen.ptt.FloatingRow.topParams
import com.chencohen.ptt.FloatingRow.topPutAway
import com.chencohen.ptt.FloatingRow.topReal
import com.chencohen.ptt.FloatingRow.topWindow
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.talk.live.BarPose
import com.chencohen.ptt.talk.live.Dock
import com.chencohen.ptt.talk.live.DockEdge
import com.chencohen.ptt.talk.live.FloatDock
import com.chencohen.ptt.talk.live.FloatScreen
import com.chencohen.ptt.talk.live.Height
import com.chencohen.ptt.talk.live.Lean
import com.chencohen.ptt.talk.live.ScreenRect
import com.chencohen.ptt.talk.live.VideoPlace
import com.chencohen.ptt.ui.contacts.LiveKind
import com.chencohen.ptt.ui.contacts.LiveNow
import com.chencohen.ptt.talk.live.LiveLayout
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

/**
 * The floating window's windows (refactor step 5; docs/screens/notifications.md, "Floating window"): it follows the
 * shared FloatingView ([follow], [draw]), owns the bar's window, where it docks ([dock], the places kept on the phone),
 * its folding, lifting and swiping, and the one animator that moves the bar between its poses (BarPose: shown,
 * folded, away, dragging). What the bar shows is [FloatingBar]'s, the live row at the top [FloatingRow]'s.
 */
internal object FloatingWindows {
    // ---- Where the bar rests, and folding (2026-11-27, hen: "drag the floating bar ... along the edges", "auto hide in
    // a smart way", "if docked to the side edges ... hide and be able to return with a gesture") ----
    /** The edge the bar rests on (kept between showings); upright on the left and right edges. */
    internal var dock = Dock.DEFAULT
    internal var pillParams: WindowManager.LayoutParams? = null
    /** The system bar's room at the bar's edge (the navigation bar at the bottom, the status bar at the top). */
    internal var edgeInset = 0
    /**
     * Where the bar is (BarPose, shared and tested: shown, folded into its edge, on its way away, following a finger),
     * and the one animator that takes it from one pose to the next ([glide]): nothing else moves the bar's place, so
     * no move can stop another half way (P5, the half-out fold).
     */
    internal var pose = BarPose.SHOWN
    internal var poseMove: android.animation.ValueAnimator? = null
    /** Folded into its edge: only a slim handle or tab shows, and a tap or a swipe in brings it back. */
    internal val folded: Boolean get() = pose == BarPose.FOLDED
    /** Sent away ([swipedAway], [slideOff]): nothing else moves the bar on its way out. */
    internal val goingAway: Boolean get() = pose == BarPose.AWAY
    /** How much of the bar's buttons show (1; 0 while folded): the fold fades them as it slides. */
    internal var barShown = 1f
    internal var keyboardUp = false
    internal var fullScreen = false
    /** Lifted by a long press: the bar follows the finger, and the edges it can go to show. */
    internal var moving = false
    internal var moveFrom = intArrayOf(0, 0)

    /** The bar's window gravity, x and y as docked when it was lifted ([liftBar]); null when not lifted. */
    internal var liftedFrom: IntArray? = null
    internal var guide: DockGuide? = null
    /** Where the videos rest, on their own (2026-11-27, hen: "stay at the top in original position"). */
    internal var videoPlace = VideoPlace.DEFAULT
    internal var placesRead = false

    // The bottom pill (its own window).
    internal var pillWindow: LinearLayout? = null
    /**
     * The floating window's store (shared, FloatingViewTest): from the live view and what is on screen (MessagingState
     * .front), what shows here, the bar's target, and what stays for a reply. Main thread only.
     */
    internal val store = com.chencohen.ptt.talk.live.FloatingStore()

    /** What the store said last, and the front it said it for. */
    internal var floating = com.chencohen.ptt.talk.live.FloatingView.NONE
        set(value) {
            field = value
            FloatingCall.caughtUp()
        }
    internal var frontNow = com.chencohen.ptt.talk.live.Front()
    internal var following: kotlinx.coroutines.Job? = null
    internal val floatLock = kotlinx.coroutines.sync.Mutex()
    /**
     * The floating window follows the shared state from now on (once; the app and the notification start it): each
     * change of the talk state, the front or the pictures arriving works out the FloatingView again, and the window
     * draws it. Nothing else tells it what to show.
     */
    fun follow(app: TalkApp) {
        watchUnlock(app)
        OverlayTime.begin(app)
        if (following?.isActive == true) return
        following = app.scope.launch {
            kotlinx.coroutines.flow.combine(
                // The unread counts too: the chip after their voice carries its chat's (FloatChip).
                messagingState(app).map { listOf(it.talk, it.front, it.talkSettings, it.unread) }.distinctUntilChanged(),
                com.chencohen.ptt.talk.LiveTalkVideo.arriving.map { it.keys }.distinctUntilChanged(),
            ) { _, _ -> Unit }.conflate().collect { step(app) }
        }
        // The hands-free call over other apps follows the talk state on its own, at once: a step can take seconds on
        // a slow phone (the names read first), and someone going hands-free came that much late (2026-12-09).
        if (callFollowing?.isActive != true) callFollowing = app.scope.launch(kotlinx.coroutines.Dispatchers.Main) {
            messagingState(app).map { it.talk }.distinctUntilChanged().conflate().collect {
                // Their voice's end and the chip in its place are one change: a step comes a moment later, and the pill had begun to leave.
                look(app, messagingState(app).value)
                FloatingCall.sync(app)
            }
        }
    }

    private var callFollowing: kotlinx.coroutines.Job? = null

    /** The last view couldn't be drawn (not [allowed] then, or quiet): the next step draws it whatever it says. */
    private var blocked = false
    private var unlockWatch: android.content.BroadcastReceiver? = null

    /**
     * The screen on or unlocked again: what couldn't be drawn is drawn now. Before, someone talking since the phone was
     * locked was heard with nothing floating until the talk state next changed (2026-12-01, hen: "i don't see the
     * floating layout, i still hear him").
     */
    private fun watchUnlock(app: TalkApp) {
        if (unlockWatch != null) return
        val watch = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (blocked) refloat(app)
            }
        }
        val filter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching { app.registerReceiver(watch, filter) }.onSuccess { unlockWatch = watch }
    }

    /** Again now, outside a change of the state (a face tapped, the call-ended pill tapped away). */
    internal fun refloat(app: TalkApp) {
        app.scope.launch { step(app) }
    }

    /** What the floating window shows for [state], told to the call's pill at once ([FloatingCall.ahead]). Main thread. */
    private fun look(app: TalkApp, state: com.chencohen.ptt.messaging.MessagingState): com.chencohen.ptt.talk.live.FloatingView {
        // The camera shows who pushes in the chat it films live for by itself (OnFilm): nothing of it floats, but its room is held.
        val onFilm = com.chencohen.ptt.ui.film.OnFilm.chat
        // Their pill at the top turns ended (or live) at once, before the names are read (FloatChip).
        val all = store.update(com.chencohen.ptt.liveView(app, state), state.front, System.currentTimeMillis())
        onFilmLive = onFilm?.takeIf { c -> c == all.rowChat || c in all.calls || all.row.any { it.chat == c } }
        return all.without(onFilm).also { FloatingCall.ahead(it) }
    }

    internal suspend fun step(app: TalkApp): Unit = floatLock.withLock {
        val state = messagingState(app).value
        val next = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { look(app, state) }
        // The words it needs (names are read from the store, off the main thread).
        val titles = HashMap<String, String>()
        next.bar?.let { bar ->
            for (c in bar.faces.ifEmpty { listOf(bar.chat) }) {
                val who = view(app).chat(c).them?.user ?: shownFor[c]?.who ?: c
                titles[c] = runCatching { titleOf(app, c, who) }.getOrDefault(c)
            }
        }
        next.rowChat?.let { c ->
            val who = next.rowOf(c).lastOrNull { !it.mine }?.user ?: next.chip?.takeIf { it.chat == c }?.user ?: c
            titles[ROW + c] = if (Group.idOf(c) != null) who.let { runCatching { chatName(app, it) }.getOrDefault(it) }
            else runCatching { chatName(app, c) }.getOrDefault(c)
        }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
            // A call ended while the names were read: what was worked out before it would take my ended push over again
            // and put my pill back over the call-ended one (seen on a slow emulator, 2026-12-01). The change that ended
            // it brings the next step.
            if (messagingState(app).value.talk.hungUp == state.talk.hungUp) draw(app, next, state.front, titles)
        }
    }

    internal const val ROW = "row:"

    private var chipApp: TalkApp? = null
    private val chipOver = Runnable { chipApp?.let { refloat(it) } }

    /** The window as [next] says, from what it showed ([floating]). Main thread. */
    internal fun draw(app: TalkApp, next: com.chencohen.ptt.talk.live.FloatingView, front: com.chencohen.ptt.talk.live.Front, titles: Map<String, String>) {
        drawBar(app, next, front, titles)
        // The hands-free call over other apps, as the bar now stands (FloatingCall).
        FloatingCall.sync(app)
        holdWhileFloating(app, next, front)
    }

    /** The camera's chat while someone pushes in it: held like what floats, though nothing of it does. */
    private var onFilmLive: String? = null

    /** The chat held for what floats without the bar ([holdWhileFloating]), null: none. */
    private var heldNoBar: String? = null

    /**
     * Without the bar (FloatingView.BAR_SHOWN off) nothing held the connection while a voice, a call or the chip floats
     * over other apps, so a wake-up closed /ws under a hands-free talker and the pill went to the chip while they still
     * talked (2026-12-20, emulators). While anything floats for a chat (the floating chat's drawer first, then the row's
     * chat, the call, the chip) its room and /ws are held, as the bar's Push held them (Messaging.pushShowing); let go
     * when nothing floats. The lock view keeps the bar, which holds its own.
     */
    private fun holdWhileFloating(app: TalkApp, next: com.chencohen.ptt.talk.live.FloatingView, front: com.chencohen.ptt.talk.live.Front) {
        if (com.chencohen.ptt.talk.live.FloatingView.BAR_SHOWN || lockHost != null) return
        val chat = front.floatingChat ?: onFilmLive ?: next.rowChat ?: FloatingCall.chat ?: next.chip?.chat
        if (chat == heldNoBar) return
        heldNoBar = chat
        Log.i(TAG, "no bar: holding ${chat ?: "nothing"} (room and connection) while it floats")
        pushShowing(app, chat)
    }

    private fun drawBar(app: TalkApp, next: com.chencohen.ptt.talk.live.FloatingView, front: com.chencohen.ptt.talk.live.Front, titles: Map<String, String>) {
        val prev = floating
        val prevFront = frontNow
        floating = next
        frontNow = front
        if (next != prev || front != prevFront) {
            Log.d(TAG, "view: bar ${next.bar?.chat}${if (next.bar?.live == true) " live" else ""}${if (next.barStays) " stays" else ""}, row ${next.row.size}, app ${if (front.appOn) "on" else "off"} ${front.shown}")
        }
        val now = System.currentTimeMillis()
        // A chat that just left the app's screen: its items come over in place ([inPlace]).
        for (c in listOfNotNull(prevFront.chatScreen, prevFront.chatInFront)) if (!front.onScreen(c)) frontLeftAt[c] = now
        // Chat tapped here while my press went on: the chat has it now that it is on screen, the app's or the floating
        // chat (2026-11-30: the floating chat took the chat but not the press, which was let go 5 s later).
        pendingBack?.takeIf { front.onScreen(it.chat) || front.floatingChat == it.chat }?.let { pendingBack = null }
        // The floating chat's row ([outside]): its chat's items, as the floating chat itself used to say them.
        // Without the bar the row is the floating window itself: only where it may show ([allowed]; drawn once it
        // may, [watchUnlock]). The floating chat's own row shows with the floating chat.
        val rowChat = next.rowChat?.takeIf { it == front.floatingChat || allowed(app) || lockHost != null }
        if (next.rowChat != null && rowChat == null) blocked = true
        if (rowChat != null) {
            if (next.bar == null) blocked = false
            liveRow(app, rowChat, liveNowOf(next, rowChat, titles[ROW + rowChat].orEmpty()))
        }
        else outsideChat?.let { liveRow(app, it, null) }
        // The chip after their voice goes by itself (FloatChip.SHOW_MS): looked at again then.
        main.removeCallbacks(chipOver)
        next.chip?.takeIf { !it.holding }?.let { chipApp = app; main.postDelayed(chipOver, (it.until - now + 50).coerceAtLeast(0L)) }
        // They ended the call while I was live: the row's call-ended pill comes, or goes (CallEnded).
        if (next.ended != prev.ended) refreshTop(app)
        if (pretending && pillWindow != null) return
        pretending = false
        // (A push that woke the screen, TalkPlaying.quiet, no longer keeps the window away by itself: over the lock
        // screen nothing floats anyway ([allowed]), and it stayed on for as long as they were heard, so a hands-free
        // call whose renewal woke the screen had no bar and no call pill over other apps until it ended. 2026-12-14,
        // hen's S25: "why i don't see the call pill".)
        val bar = next.bar
        if (bar == null) {
            // Nothing floats: a top row left with no bar (its last pill came as the call's window closed) goes too.
            if (pillWindow == null && next.row.isEmpty() && outside == null && topWindow != null) hideTop()
            // A call ringing on the bar is the call's (incoming, callGone).
            if (pillWindow == null || ringing != null) return
            val c = chat
            if (c != null && front.onScreen(c)) handBackNow(c)
            // My own held press from the bar goes on until it is let go.
            else if (!talking || locked) dismissNow()
            return
        }
        if (!allowed(app)) {
            // Not drawn (the screen off or locked): drawn once it may be, though the view is the same ([watchUnlock]).
            blocked = true
            return
        }
        // Put away here (Close, a call answered, the camera asked for): not again until something changes.
        // The merged card's content isn't drawn yet (step 2), so a change of it alone isn't one: it must not bring back
        // a bar that was put away.
        if (pillWindow == null && next.copy(merged = null) == prev.copy(merged = null) && !blocked) return
        blocked = false
        val chats = bar.faces.ifEmpty { listOf(bar.chat) }
        // Each chat's news, the chosen one's last (the bar and its row follow it).
        for (c in chats.sortedBy { it == bar.chat }) {
            val them = view(app).chat(c).them?.takeIf { bar.live || c != bar.chat }
            val title = titles[c] ?: shownFor[c]?.title ?: c
            // Nothing new of it: nothing to do (a burst's end held a moment isn't put off again by other news).
            if (pillWindow != null && shownFor[c] == Shown(title, them != null, them?.video == true, them?.user) && (c != bar.chat || chat == c)) continue
            showChat(app, c, title, live = them != null, video = them?.video == true, who = them?.user)
        }
        // Chats that were on the bar and are no more: their push ended.
        val before = prev.bar?.let { b -> b.faces.ifEmpty { listOf(b.chat) } }.orEmpty()
        for (c in before) if (c !in chats) {
            if (front.onScreen(c)) burstEnded(app, c)
            else shownFor[c]?.let { shownFor[c] = it.copy(live = false) }
        }
        // My run there, drawn here (it went on as its chat left the screen).
        val mine = bar.mine
        if (mine != null && mine.handsFree && !talking && !locked && pendingBack == null) {
            takeOverNow(app, bar.chat, titles[bar.chat] ?: title, mine.video, mine.urgent)
        }
        // A change of the merged card's own content alone redraws the open bar too.
        pill?.let { FloatingMerged.update(it.context) }
    }

    /** [chat]'s row items in [view] as the row's "outside" (the floating chat's chat), [theirName] theirs. */
    internal fun liveNowOf(view: com.chencohen.ptt.talk.live.FloatingView, chat: String, theirName: String): LiveNow {
        val items = view.rowOf(chat)
        val theirs = items.lastOrNull { !it.mine }
        val mine = items.firstOrNull { it.mine }
        // Their voice ended: the chip in its place (FloatChip), their face only.
        val chip = view.chip?.takeIf { it.chat == chat && theirs == null }
        fun kind(i: com.chencohen.ptt.talk.live.RowItem?) = when {
            i == null -> LiveKind.None
            i.video -> LiveKind.Video
            else -> LiveKind.Voice
        }
        return LiveNow(
            theirs = kind(theirs), mine = kind(mine),
            theirUser = theirs?.user ?: chip?.user.orEmpty(), theirName = theirName.ifEmpty { theirs?.user ?: chip?.user.orEmpty() },
            theirSince = theirs?.since ?: 0L, mySince = mine?.since ?: 0L,
            bothLive = theirs != null && mine != null,
            myUrgent = mine?.urgent == true,
            chip = chip != null,
            silenced = theirs?.silenced == true,
        )
    }

    /** The bar follows a finger swiping it down: where the swipe is, and how fast it last moved (pixels a millisecond). */
    internal var barDrag = false
    internal var dragLastY = 0f
    internal var dragLastAt = 0L
    internal var dragSpeed = 0f
    /** The swipe's last moment of touches (time, position toward the edge): its speed as it lets go (FloatDock.swipeSpeed). */
    internal val dragSamples = ArrayList<Pair<Long, Float>>()
    /** The bar's window's length along its edge now (fitted to the bar: [fitBar]). */
    internal var barLong = 0
    /** The bar's window's start on the screen along its edge ([fitWindow]), and a side edge's room (status bar, bottom). */
    private var windowAt = 0
    private var sideTop = 0
    private var sideBottom = 0
    /** Their burst plays now; with video. */
    internal var burstLive = false
    internal var burstVideo = false
    internal var burstSince = 0L
    internal var burstEndedAt = 0L
    /** The floating window is on screen now. */
    val showing: Boolean get() = pillWindow != null

    /**
     * The lock view's window (LockWake; 2026-12-01, hen): while it is set the bar and the row are windows inside the
     * app's own ([token]), which shows over the lock screen; windows over other apps are hidden there. The bar is then
     * docked at the bottom and stays there, nothing opens the app, [touched] hears a finger on the pieces and [acted]
     * a Dismiss or Hang up.
     */
    internal class LockHost(val token: android.os.IBinder, val touched: () -> Unit, val acted: () -> Unit)

    @Volatile internal var lockHost: LockHost? = null

    /** A window over other apps, or, on the lock view, one inside the app's window. */
    internal fun WindowManager.LayoutParams.onHost() = apply {
        lockHost?.let {
            type = WindowManager.LayoutParams.TYPE_APPLICATION_PANEL
            token = it.token
        }
    }

    /**
     * The lock view was answered with its slide (LockPushScreen; 2026-12-21, hen: "maybe swipe to answer first?", "the
     * hangup and silent buttons should be available without swiping first"): until then the bar shows Quiet and Hang up
     * but not Push, so nothing on the locked phone talks by accident. Answered from the start when my own push already
     * runs.
     */
    internal var lockAnswered by androidx.compose.runtime.mutableStateOf(true)

    /** The slide to answer was done: Push shows on the bar. Main thread. */
    internal fun answerLock() {
        if (lockAnswered) return
        lockAnswered = true
        Log.i(TAG, "lock view answered: Push shows")
        FloatingBar.shapePill()
    }

    /** Push isn't on the bar now: the lock view isn't answered yet. */
    internal fun pushHeldBack(): Boolean = lockHost != null && !lockAnswered

    /** The lock view is up: what shows over other apps goes, and the pieces come again inside [host]. Main thread. */
    internal fun enterLock(context: Context, host: LockHost) {
        takeDown(context)
        lockAnswered = com.chencohen.ptt.liveView(context.applicationContext).chats.values.any { it.mine != null || it.meHandsFree }
        lockHost = host
        showAfresh(context)
        Log.i(TAG, "on the lock view")
    }

    /** The lock view goes: its windows at once, before the app's window does. Main thread. */
    internal fun leaveLock(context: Context) {
        if (lockHost == null) return
        takeDown(context)
        lockHost = null
        lockAnswered = true
        showAfresh(context)
        Log.i(TAG, "off the lock view")
    }

    private fun takeDown(context: Context) {
        // A press held here ends, sent; a hands-free run goes on in the store, drawn wherever it shows next.
        if (talking && !locked) endTalk(context, send = true)
        letGoOfPress(context)
        pretending = false
        remove()
        removeTop()
        FloatingCall.drop()
    }

    private fun showAfresh(context: Context) {
        placesRead = false
        floating = com.chencohen.ptt.talk.live.FloatingView.NONE
        (context.applicationContext as? TalkApp)?.let { refloat(it) }
    }

    /** The floating window may show now: the setting, Android's permission, the phone in use and unlocked. */
    fun allowed(context: Context): Boolean {
        if (lockHost != null) return true
        if (!messagingState(context).value.talkSettings.replyBubble) return false
        if (!Settings.canDrawOverlays(context)) return false
        if (!context.getSystemService(android.os.PowerManager::class.java).isInteractive) return false
        return !context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
    }

    /**
     * [who] talks in [chat] now ([live], with [video]) or just did (the pill stays for a reply): as the floating view
     * says ([follow]; refactor step 3, nobody calls this by hand any more). Main thread.
     */
    internal fun showChat(context: Context, chat: String, title: String, live: Boolean, video: Boolean = false, who: String? = null) = run {
        val app = context.applicationContext
        // Several chats talking to me at once (2026-11-29, hen, option 2): each one's news is kept, and only the chosen
        // one's drives the bar and its row (TalkTarget; the others show as faces on the bar).
        shownFor[chat] = Shown(title, live, video, who)
        val chosen = chosenChat(app)
        if (chosen != null && chosen != chat && pillWindow != null) {
            updateFaces(app)
            return@run
        }
        if (pillWindow == null) {
            if (!allowed(app)) return@run
            if (!addPill(app)) return@run
        }
        if (FloatingBar.chat != chat) setHere(app, chat)
        FloatingBar.chat = chat
        FloatingBar.title = title
        if (who != null) from = who
        main.removeCallbacks(burstOver)
        if (!live && burstLive) {
            // Their burst ended: its pill (or box) stays a moment, so voice turning into video is one item that
            // changes, not one leaving and another coming (2026-11-25, hen: "move up out of screen and down again").
            burstOverApp = app
            main.postDelayed(burstOver, BURST_HOLD_MS)
            showMode(app)
            return@run
        }
        if (live && !burstLive) {
            // Their next burst: the top box comes back even if it was put away.
            // The same run if their last burst ended moments ago (a slide up to video): its time keeps counting.
            if (burstSince == 0L || System.currentTimeMillis() - burstEndedAt > com.chencohen.ptt.talk.live.LiveRun.GAP_MS) burstSince = System.currentTimeMillis()
            topPutAway = false
            thaw(theirBox)
        }
        burstLive = live
        burstVideo = live && video
        if (!live) burstEndedAt = System.currentTimeMillis()
        refreshTop(app)
        showMode(app)
    }

    internal var burstOverApp: Context? = null

    /** Their burst in [chat] ended while its chat was in front: the row's live state ends, nothing new shows. */
    internal fun burstEnded(context: Context, chat: String) {
        if (FloatingBar.chat != chat || !burstLive) return
        burstOverApp = context.applicationContext
        main.removeCallbacks(burstOver)
        main.postDelayed(burstOver, BURST_HOLD_MS)
    }

    /** Their burst ended and no other followed within [BURST_HOLD_MS]: now it goes. */
    internal val burstOver = Runnable {
        val app = burstOverApp ?: return@Runnable
        burstLive = false
        burstVideo = false
        burstEndedAt = System.currentTimeMillis()
        // The merged card first says whether her video is held over this gap.
        FloatingMerged.update(app)
        refreshTop(app)
        showMode(app)
    }

    /** Test builds only (TestBubble, DebugTriggers): the floating window as if the view said [chat] is live or not. */
    internal fun pretendShow(context: Context, chat: String, live: Boolean, video: Boolean) = main.post {
        pretending = true
        showChat(context.applicationContext, chat, chat, live, video, who = chat)
    }

    /** Pretended (test builds): the floating view leaves it be until it goes. */
    internal var pretending = false

    // Left, not start: the pill's buttons are put by their left edge whatever the language ([shapePill]).
    /**
     * The bar's window at [dock]. [from]: the bar was just dragged here, its centre was there on the screen (it glides
     * from there into its new place instead of sliding in from the edge).
     */
    @SuppressLint("ClickableViewAccessibility", "RtlHardcoded")
    internal fun addPill(context: Context, from: FloatArray? = null): Boolean {
        val wm = context.getSystemService(WindowManager::class.java)
        fun dp(v: Int) = dp(context, v)
        readPlaces(context)
        val edge = dock.edge
        val upright = edge.upright
        val bars = navGestureInsets(wm.currentWindowMetrics.windowInsets)
        Log.i(TAG, "bottom: navigation bar ${wm.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.navigationBars()).bottom} px, " +
            "gesture area ${wm.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom} px, " +
            "the bar's bottom edge ${bottomRoom(context, wm.currentWindowMetrics.windowInsets)} px above the screen's")
        val statusTop = maxOf(
            wm.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top,
            statusBarHeight(context),
        )
        val (row, hints) = makeBar(context, edge)
        // At the top dock the lock is drawn over the card: it hangs on its lower level (shapePill).
        hints.translationZ = row.elevation + dp(1)
        val holder = LinearLayout(context).apply {
            orientation = if (upright) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = if (upright) Gravity.CENTER_VERTICAL else Gravity.CENTER_HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            clipChildren = false
            clipToPadding = false
            val hintsAt = if (upright) {
                LinearLayout.LayoutParams(dp(HINTS_DP), LinearLayout.LayoutParams.MATCH_PARENT)
            } else {
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(HINTS_DP))
            }
            val rowAt = if (upright) LinearLayout.LayoutParams(dp(BAR_DP), dp(PILL_WINDOW_DP)) else LinearLayout.LayoutParams(dp(PILL_WINDOW_DP), dp(BAR_DP))
            // The lock's room on the screen's inside of the bar.
            when (edge) {
                DockEdge.BOTTOM -> { hintsAt.bottomMargin = dp(8); addView(hints, hintsAt); addView(row, rowAt) }
                DockEdge.TOP -> { hintsAt.topMargin = dp(8); addView(row, rowAt); addView(hints, hintsAt) }
                DockEdge.LEFT -> { hintsAt.leftMargin = dp(8); addView(row, rowAt); addView(hints, hintsAt) }
                DockEdge.RIGHT -> { hintsAt.rightMargin = dp(8); addView(hints, hintsAt); addView(row, rowAt) }
            }
            // Room for the shadow; at the bottom, down to the screen's own bottom edge over the navigation bar, so the
            // pill comes in from the very bottom and leaves there, never cut at the bar (2026-11-25, hen). At the top,
            // from the screen's top edge over the status bar. The bar rests right above the gesture area
            // (FloatDock.bottomRoom: 4 dp; 2026-11-30, hen: "i think its too far", it was 24 dp).
            when (edge) {
                // The side facing the screen's inside keeps some room (INSIDE_ROOM_DP), for the shadow and the side label.
                DockEdge.BOTTOM -> setPadding(dp(8), dp(INSIDE_ROOM_DP), dp(8), bottomRoom(context, wm.currentWindowMetrics.windowInsets))
                DockEdge.TOP -> setPadding(dp(8), statusTop + dp(12), dp(8), dp(INSIDE_ROOM_DP))
                DockEdge.LEFT -> setPadding(bars.left + dp(8), 0, dp(INSIDE_ROOM_DP), 0)
                DockEdge.RIGHT -> setPadding(dp(INSIDE_ROOM_DP), 0, bars.right + dp(8), 0)
            }
        }
        sideTop = statusTop
        sideBottom = bars.bottom
        edgeInset = when (edge) {
            DockEdge.BOTTOM -> bars.bottom
            DockEdge.TOP -> statusTop
            DockEdge.LEFT -> bars.left
            DockEdge.RIGHT -> bars.right
        }
        val screen = wm.currentWindowMetrics.bounds
        val params = WindowManager.LayoutParams(
            // As long as the pill gets (with Stop): the window doesn't change size, so the pill grows and shrinks
            // about its centre instead of the window jumping to a new one.
            if (upright) WindowManager.LayoutParams.WRAP_CONTENT else dp(PILL_WINDOW_DP),
            if (upright) dp(PILL_WINDOW_DP) else WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // The app beneath stays usable: touches outside the pill go to it, and nothing closes on them, but the
            // face's menu (FloatingFace) folds: the window hears of them (ACTION_OUTSIDE), not where they were.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).onHost().apply {
            when (edge) {
                DockEdge.BOTTOM -> { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = 0 }
                DockEdge.TOP -> { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = 0 }
                DockEdge.LEFT, DockEdge.RIGHT -> {
                    gravity = Gravity.TOP or (if (edge == DockEdge.LEFT) Gravity.LEFT else Gravity.RIGHT)
                    x = 0
                    y = (screen.height() * dock.along - dp(PILL_WINDOW_DP) / 2f).toInt()
                        .coerceIn(statusTop, (screen.height() - bars.bottom - dp(PILL_WINDOW_DP)).coerceAtLeast(statusTop))
                }
            }
            // To the screen's edge (over the system bars): the holder's padding keeps the pill where it was.
            flags = flags or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
            // Resized with the bar ([fitBar]): put at once, never slid by Android to its new frame.
            setCanPlayMoveAnimation(false)
            title = "Talk pill"
        }
        barLong = dp(PILL_WINDOW_DP)
        return try {
            wm.addView(holder, params)
            pillWindow = holder
            watchScreen(context.applicationContext)
            pillParams = params
            pill = row
            pillStop = 0f
            // As the face bar, Chat's share is the menu's (morphPill): it starts as the menu is now, folded unless a
            // voice or a call holds it out. It had started at 1 and folded on every new window, so the bar came in
            // open and closed by itself on each showing and each move (2026-12-12, hen: "when floating bar is on or
            // moved there is unwanted transition between expanded to collapsed, it should appear as collapsed").
            val faceMenu = if (FloatingFace.on()) (if (FloatingFace.menuOut()) 1f else 0f) else null
            pillChat = faceMenu ?: 1f
            pillDecline = 0f
            pillMute = faceMenu ?: 0f
            if (faceMenu != null) pillHang = faceMenu
            muteShown = false
            pillMuted = 0f
            chatMuted = false
            hintsFade?.cancel()
            hintsOn = false
            hintsShown = 0f
            barDrag = false
            // A new window: the bar arrives, shown (BarPose.Ask.ARRIVE).
            pose = BarPose.SHOWN
            poseMove?.cancel()
            poseMove = null
            barShown = 1f
            moving = false
            shapePill()
            applySheet()
            // A new Chat button (the bar moved to another edge, or shown again): the chat's face on it again (2026-11-27,
            // hen: "when dragging the bar there is the chat icon instead of the avatar").
            chatFaceOf = null
            showChatFace(context)
            // Touches just beyond a folded bar: they bring it out.
            holder.setOnTouchListener { _, e -> edgeTouch(context, e) }
            // Only the pill takes touches (folded: the part of it that shows): the room kept for the lock beside it is
            // the app's beneath.
            row.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
                if (pill === row) {
                    touchArea = null
                    touchBar()
                    // At the bottom the buttons sit at the row's laid-out bottom ([shapePill]): put them again when the
                    // row's height has changed (the layout is a frame behind the card's own).
                    if (dock.edge == DockEdge.BOTTOM && bottom - top != oldBottom - oldTop) shapePill()
                }
            }
            // And before every frame: the bar moves by its translation too (arriving, folding, settling after a drag),
            // and not every move ended by asking for its touch area again. A stale area left the bar showing where it
            // took no touches; a tap there went on to the app under it, which Android blocks under an overlay, with
            // its "isn't adapted to the latest Android version" toast (2026-11-29, hen: "i can't interact with the
            // bottom bar"). [touchBar] tells Android only when the area changed.
            holder.viewTreeObserver.addOnPreDrawListener {
                if (pill === row) {
                    touchBar()
                    FloatingFace.trace(context, "frame")
                    // The merged card's videos go with it however it moves.
                    FloatingMerged.follow(context)
                }
                true
            }
            // The keyboard coming up, or an app going full screen, folds the bar (when nothing is going on in it).
            holder.setOnApplyWindowInsetsListener { _, insets ->
                // At the bottom, the gesture area as the bar's own window gets it: the app's window metrics read when
                // the bar was made can come short of it (2026-11-30, the S25's lower Push took the home swipe), and
                // the bar goes up above it.
                val below = navGestureInsets(insets).bottom
                if (dock.edge == DockEdge.BOTTOM && pill === row && below > edgeInset) {
                    Log.i(TAG, "bottom inset $edgeInset -> $below px: the bar goes up")
                    edgeInset = below
                    holder.setPadding(holder.paddingLeft, holder.paddingTop, holder.paddingRight, bottomRoom(context, insets))
                }
                val ime = insets.isVisible(WindowInsets.Type.ime())
                val full = !insets.isVisible(WindowInsets.Type.statusBars())
                if (ime != keyboardUp || full != fullScreen) {
                    Log.i(TAG, "keyboard ${if (ime) "up" else "down"}, ${if (full) "full screen" else "status bar shows"}")
                    val fold = (ime && !keyboardUp) || (full && !fullScreen)
                    keyboardUp = ime
                    fullScreen = full
                    // Not under its own chat's keyboard.
                    if (fold && pill === row && !folded && QuickReplyWindow.cardChat == null && FloatDock.folds(ime, full, busy(), liveVideo(), ringing != null)) fold()
                }
                insets
            }
            // Both moves start before the window's first frame (2026-12-12, hen: "it still seem a small glitch on
            // appears"): started from a post they came a frame late, so the bar showed once in its place, then jumped
            // to the start of the move and slid back (the S25's log: at rest, then 64 px or 191 px away, then gliding).
            if (from == null) {
                // Slides in from its edge and fades in, untouchable for a moment (OverlayArrival).
                beforeFirstFrame(holder) {
                    if (pill !== row) return@beforeFirstFrame
                    firstPaint()
                    val off = foldReach() + dp(16)
                    OverlayArrival.arrive(wm, holder, params, row, 0f) { a -> row.alpha = a }
                    row.stopGlide()
                    val (ax, ay) = awayDir()
                    row.translationX = ax * off
                    row.translationY = ay * off
                    glide(row, 0f, 0f, OverlayArrival.ENTER_MS, android.view.animation.DecelerateInterpolator(1.5f), always = false)
                }
            } else {
                // Dragged here: from where it was let go into its place, in one move.
                beforeFirstFrame(holder) {
                    if (pill !== row) return@beforeFirstFrame
                    firstPaint()
                    val at = IntArray(2).also { row.getLocationOnScreen(it) }
                    row.translationX = from[0] - (at[0] + row.width / 2f)
                    row.translationY = from[1] - (at[1] + row.height / 2f)
                    glide(row, 0f, 0f, 250, android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f), always = false, end = { touchBar() })
                }
            }
            // The videos may rest beside the bar ([anchorTop]).
            holder.post { if (pillWindow === holder) anchorTop(context) }
            Log.i(TAG, "shown at ${dock.save()}")
            // At the top the call joins the bar's card (FloatingMerged), elsewhere it is its own pill again.
            FloatingCall.sync(context)
            main.removeCallbacks(pulse)
            main.post(pulse)
            // Android stacks windows of one type in the order they were added: the row's window goes over the new bar
            // again, or the card's pills stay drawn under it (2026-11-30, hen: "I tried to move the floating bar up when I
            // was in a call and it didn't merge"; the bar's window is new on every dock, and when it comes back).
            restackTop(context.applicationContext)
            true
        } catch (e: Exception) {
            Log.w(TAG, "can't show the floating window", e)
            false
        }
    }

    /**
     * The pill's frame for [pillStop] and [pillChat]: as wide as what is in it, about its centre (its width kept
     * even, so the centre is a whole pixel), Chat at its left end, Close at its right, and in the middle the Push
     * button giving way to Stop, which widens out of the button's own circle.
     */
    /**
     * The bar's window as long as the bar is now along its edge, with room for its shadow, about the same centre: the
     * room for Stop isn't kept while Push shows (2026-11-29, hen: taps beside the bar, under the window's empty ends,
     * were blocked). The side target's label, which reaches past the bar's end, gets its room only while it shows
     * ([hintsOn]); at rest only the shadow's (InputDispatcher still said "partially obscured by Talk pill" for taps
     * just beside the bar).
     */
    internal fun fitBar(context: Context, length: Int = barLength) {
        barLength = length
        if (FloatingBar.mergedTop()) return FloatingMerged.fitRest(context)
        if (moving || length <= 0 || fitLocked) return
        val start = barStart(context, length, FloatingBar.pushNow(context))
        if (FloatingFace.shape()) {
            // The face bar: the window always holds the hold's slot before the face, so a hold only grows the bar inside
            // it and the window's start never moves. A window whose start moves shows its old drawing at the new place
            // for a few frames (2026-12-10, hen's video on the S25: the face jumped 40 px up and back on every hold).
            // The label's room round it and the hold targets' beside it stay too, held or not.
            val face = start + length / 2f + FloatingBar.pushNow(context)
            FloatingBar.hintsRoom?.let { if (it.visibility != View.VISIBLE && !FloatingBar.mergedTop()) it.visibility = View.VISIBLE }
            return fitWindow(context, minOf(start, maxOf(0f, face - FloatingFace.heldBefore(context))), start + length, labelRoom = true)
        }
        // Out of the face mode the room is there only while the hold targets show.
        if (!FloatingBar.hintsOn && FloatingBar.hintsShown == 0f) FloatingBar.hintsRoom?.let { if (it.visibility == View.VISIBLE) it.visibility = View.GONE }
        fitWindow(context, start, start + length)
    }

    /** The bar's start and end on the screen, along its edge, [length] long with Push [push] from its centre. */
    internal fun barSpan(context: Context, length: Int, push: Float): Pair<Float, Float> {
        val start = barStart(context, length, push)
        return start to start + length
    }

    /**
     * The merged card's window: [width] with the shadow's (or the side label's) room, about the screen's middle, which
     * is where the card is in it, so a resize never moves what is under the finger. [height]: the card's tallest in a
     * move; null: as the row is.
     */
    internal fun fitMerged(width: Int, height: Int?) {
        val holder = pillWindow ?: return
        val params = pillParams ?: return
        if (moving) return
        val context = holder.context
        val room = dp(context, if (hintsOn) BAR_LABEL_ROOM_DP else BAR_SHADOW_ROOM_DP)
        val want = (width + 1) / 2 * 2 + 2 * room
        val tall = if (height == null) WindowManager.LayoutParams.WRAP_CONTENT else holder.paddingTop + height + holder.paddingBottom
        val screen = context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
        windowAt = (screen.width() - want) / 2
        if (params.x == 0 && params.width == want && params.height == tall) return
        params.x = 0
        params.width = want
        params.height = tall
        barLong = want
        touchArea = null
        runCatching { context.getSystemService(WindowManager::class.java).updateViewLayout(holder, params) }
    }

    /** The merged card rests 8 dp under the status bar, the bar 12; its window's height is the row's own. */
    internal fun mergedPadding(merged: Boolean) {
        val holder = pillWindow ?: return
        val params = pillParams ?: return
        if (dock.edge != DockEdge.TOP) return
        val top = sideTop + dp(holder.context, if (merged) 8 else 12)
        if (holder.paddingTop != top) holder.setPadding(holder.paddingLeft, top, holder.paddingRight, holder.paddingBottom)
        if (!merged && params.height != WindowManager.LayoutParams.WRAP_CONTENT) {
            params.height = WindowManager.LayoutParams.WRAP_CONTENT
            runCatching { holder.context.getSystemService(WindowManager::class.java).updateViewLayout(holder, params) }
        }
    }

    /** One window for a whole move of the bar, from [from] to [to] ([barSpan]s). */
    internal fun holdWindow(context: Context, from: Pair<Float, Float>, to: Pair<Float, Float>) {
        if (moving) return
        fitWindow(context, minOf(from.first, to.first), maxOf(from.second, to.second))
    }

    /**
     * Where the bar starts along its edge ([BarAnchor]: Push keeps its place on the screen, whatever comes and goes on
     * either side of it): the screen's middle at the top and bottom, and on a side edge where the bar was put.
     */
    private fun barStart(context: Context, length: Int, push: Float): Float {
        val screen = context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
        val upright = dock.edge.upright
        val room = dp(context, BAR_SHADOW_ROOM_DP).toFloat()
        // Push's place is the idle bar's (Chat, Silence and Push) centre put at the screen's middle, or at `along` on a
        // side, so the bar at rest is centred at the top and bottom (2026-12-02, hen: "why i can't center the bar at
        // top?": Push itself had been put at the middle, the bar's left part hanging left of it).
        // The merged card is centred on the screen's middle itself.
        if (FloatingBar.mergedTop()) return (screen.width() - length) / 2f
        // The face bar at the bottom: the folded capsule (the face and its half moon) centred, wherever the menu then
        // grows (2026-12-12, hen: "i can't dock it down in the middle, it seems on the right": its face had taken the
        // old bar's Push place, 60 dp right of the middle).
        val anchor = if (!upright && FloatingFace.on()) screen.width() / 2f + FloatingFace.pushFromCentre(context, 0f)
        // The lock view's bar: Push itself in the middle, Dismiss and Hang up on either side of it alike (2026-12-21, hen's
        // S25: the bar sat right of the middle there, Hang up half out of it).
        else if (!upright && lockHost != null) screen.width() / 2f
        else (if (upright) screen.height() * dock.along else screen.width() / 2f) + dp(context, IDLE_PUSH_DP)
        val from = if (upright) maxOf(sideTop.toFloat(), room) else room
        val to = if (upright) (screen.height() - sideBottom).toFloat() else screen.width() - room
        return com.chencohen.ptt.talk.live.BarAnchor.start(anchor, length / 2f + push, length.toFloat(), from, to)
    }

    /** The bar's window around [start] to [end] along its edge, with the shadow's (or the side label's) room. */
    private fun fitWindow(context: Context, start: Float, end: Float, labelRoom: Boolean = false) {
        val holder = pillWindow ?: return
        val params = pillParams ?: return
        // The lock view's words under the end buttons are wider than the buttons: room for them.
        val room = dp(context, if (lockHost != null) LOCK_WORDS_ROOM_DP else if (hintsOn || labelRoom) BAR_LABEL_ROOM_DP else BAR_SHADOW_ROOM_DP)
        val at = kotlin.math.floor(start).toInt() - room
        val want = kotlin.math.ceil(end).toInt() + room - at
        windowAt = at
        val screen = context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
        // At the top and bottom the window is placed from the screen's middle (its gravity), on a side from the top.
        val place = if (dock.edge.upright) at else at - (screen.width() - want) / 2
        val upright = dock.edge.upright
        if (want == barLong && place == (if (upright) params.y else params.x)) return
        if (upright) {
            params.y = place
            params.height = want
        } else {
            params.x = place
            params.width = want
        }
        barLong = want
        touchArea = null
        runCatching { context.getSystemService(WindowManager::class.java).updateViewLayout(holder, params) }
    }

    /**
     * The row ([length] long now) in its window: where the bar is on the screen, in the same layout as its size, so
     * Push doesn't move while the window holds one size for a move.
     */
    internal fun placeRow(context: Context, length: Int) {
        val holder = pillWindow ?: return
        val row = pill ?: return
        // The merged card is centred in its window ([FloatingMerged.shape]).
        if (moving || FloatingBar.mergedTop()) return
        val lp = row.layoutParams as? LinearLayout.LayoutParams ?: return
        val upright = dock.edge.upright
        // Half up, always (Math.round): kotlin.math.round is half-even, so a face half a pixel off moved one pixel by turns.
        val at = Math.round(barStart(context, length, FloatingBar.pushNow(context))) - windowAt
        val margin = at - (if (upright) holder.paddingTop else holder.paddingLeft)
        val gravity = if (upright) Gravity.TOP else Gravity.LEFT
        if (lp.gravity == gravity && (if (upright) lp.topMargin else lp.leftMargin) == margin) return
        lp.gravity = gravity
        if (upright) lp.topMargin = margin else lp.leftMargin = margin
        row.layoutParams = lp
    }

    /** [dx], [dy] along the unit [dir]. */
    internal fun along(dx: Float, dy: Float, dir: Pair<Float, Float>) = dx * dir.first + dy * dir.second

    /** Toward the bar's edge (down at the bottom, left at the left edge): folding, and sending it away. */
    internal fun awayDir(): Pair<Float, Float> = when (dock.edge) {
        DockEdge.BOTTOM -> 0f to 1f
        DockEdge.TOP -> 0f to -1f
        DockEdge.LEFT -> -1f to 0f
        DockEdge.RIGHT -> 1f to 0f
    }

    /** Toward the screen's inside: the lock (hands-free video) is that way from Push. */
    internal fun inwardDir(): Pair<Float, Float> = awayDir().let { (x, y) -> -x to -y }

    /** Along the bar: from Push toward Chat's place (the side target): left, or up when upright. */
    internal fun sideDir(): Pair<Float, Float> = if (dock.edge.upright) 0f to -1f else -1f to 0f

    internal fun acrossDir(): Pair<Float, Float> = if (dock.edge.upright) 0f to 1f else 1f to 0f

    /** Where a finger is, counted toward the bar's edge (for how fast it goes that way). */
    internal fun awayAt(e: MotionEvent): Float = along(e.rawX, e.rawY, awayDir())

    /** How far the bar goes into its edge to fold: all of it but [PEEK_DP] (a tab of [PEEK_SIDE_DP] at the sides). */
    internal fun foldReach(): Float {
        val row = pill ?: return 0f
        val holder = pillWindow ?: return 0f
        val context = row.context
        val across = if (dock.edge.upright) row.width else row.height
        val pad = when (dock.edge) {
            DockEdge.BOTTOM -> holder.paddingBottom
            DockEdge.TOP -> holder.paddingTop
            DockEdge.LEFT -> holder.paddingLeft
            DockEdge.RIGHT -> holder.paddingRight
        }
        val peek = dp(context, if (dock.edge.upright) PEEK_SIDE_DP else PEEK_DP)
        return FloatDock.foldReach(across.toFloat(), pad.toFloat(), edgeInset.toFloat(), peek.toFloat(), dp(context, PEEK_ABOVE_DP).toFloat(), dock.edge)
    }

    /**
     * Only the bar takes touches, where it is now (folded: the part that shows, never the system bar it went into);
     * the rest of the window is the app's beneath.
     */
    /** The touch area last given to Android, and the window it was given for. */
    internal var touchArea: android.graphics.Rect? = null
    internal var touchAreaOf: View? = null

    internal fun touchBar() {
        val row = pill ?: return
        val holder = pillWindow ?: return
        val r = android.graphics.Rect(
            (row.left + row.translationX).toInt(), (row.top + row.translationY).toInt(),
            (row.right + row.translationX).toInt(), (row.bottom + row.translationY).toInt(),
        )
        val inside = android.graphics.Rect(0, 0, holder.width, holder.height)
        when (dock.edge) {
            DockEdge.BOTTOM -> inside.bottom -= edgeInset
            DockEdge.TOP -> inside.top += edgeInset
            DockEdge.LEFT -> inside.left += edgeInset
            DockEdge.RIGHT -> inside.right -= edgeInset
        }
        // Folded: the tab or handle takes touches a little further in than it shows, and at a side Android's back
        // gesture leaves it alone there (2026-11-27, hen: "on the edge and minimized it's hard to interact with because
        // of the Android gesture"; "when floating layout on bottom it is hard to drag it or to close it").
        // Open, only the bar itself (no grip past its inside edge since 2026-12-10).
        if (folded) {
            val more = dp(row.context, PEEK_TOUCH_DP)
            when (dock.edge) {
                DockEdge.LEFT -> r.right += more
                DockEdge.RIGHT -> r.left -= more
                DockEdge.BOTTOM -> r.top -= more
                DockEdge.TOP -> r.bottom += more
            }
        }
        if (!r.intersect(inside) || sheetOpen) r.setEmpty()
        if (touchArea == r && touchAreaOf === holder) return
        touchArea = android.graphics.Rect(r)
        touchAreaOf = holder
        holder.rootSurfaceControl?.setTouchableRegion(android.graphics.Region(r))
        holder.systemGestureExclusionRects = if (dock.edge.upright && !r.isEmpty) listOf(android.graphics.Rect(r)) else emptyList()
    }

    /**
     * Folds the bar into its edge (2026-11-27, hen: "auto hide in a smart way"): it slides in until only a slim handle
     * (a tab at the sides) shows, its buttons fading in the same move, 250 ms. A tap or a swipe in brings it back.
     */
    internal fun fold() {
        if (lockHost != null || pill == null || !ask(BarPose.Ask.FOLD)) return
        FloatingHangMenu.close()
        foldTo(1f)
        Log.i(TAG, "folded into the ${dock.edge.name.lowercase()} edge")
    }

    /** Back out of its edge, the same move the other way. */
    internal fun unfold() {
        if (!ask(BarPose.Ask.UNFOLD)) return
        foldTo(0f)
        Log.i(TAG, "out of its edge")
    }

    /** The bar's pose to what [a] takes it to (BarPose.next): false when this pose doesn't move for it. */
    internal fun ask(a: BarPose.Ask): Boolean {
        val next = pose.next(a) ?: return false
        pose = next
        return true
    }

    internal fun foldTo(to: Float) {
        val row = pill ?: return
        val reach = foldReach()
        val (ax, ay) = awayDir()
        val fromShown = barShown
        val fromAlpha = row.alpha
        // Its content folds with it, as it is (2026-11-29: an emptied half bar was left showing).
        val toShown = 1f
        // At the top it slides up under the status bar's lower edge, nothing of it drawn over the status bar, where a tap
        // reaches the status bar (FloatDock.hidesUnderInset): only the handle below it shows, and takes the tap.
        if (to > 0f) underInset(true)
        glide(
            row, ax * reach * to, ay * reach * to, 250, android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f),
            // Only once it got there: an unfold taken over by a fold keeps the bar cut at the status bar.
            always = false,
            frame = { f ->
                barShown = fromShown + (toShown - fromShown) * f
                row.alpha = fromAlpha + (1f - fromAlpha) * f
                shapePill()
            },
            end = {
                if (pill === row) {
                    // Out: whole again, now that it is below the status bar (shown, nothing of it is above it anyway).
                    if (!folded) underInset(false)
                    touchBar()
                }
            },
        )
    }

    /**
     * The bar's window cut at its system bar's inner edge ([on]) while the bar folds, is folded and unfolds, at an edge
     * where FloatDock.hidesUnderInset says so (the top); else whole.
     */
    internal fun underInset(on: Boolean) {
        val holder = pillWindow ?: return
        holder.clipBounds = if (on && FloatDock.hidesUnderInset(dock.edge) && edgeInset > 0) {
            android.graphics.Rect(0, edgeInset, Int.MAX_VALUE / 2, Int.MAX_VALUE / 2)
        } else {
            null
        }
    }

    /**
     * The bar's ONE animator (refactor step 5, P5): every move of the bar's place (arriving, folding, settling after a
     * swipe, gliding into a new edge, going away) goes from wherever it is now to ([x], [y]) in [ms] on [ease],
     * [frame] told each step's share (0 to 1) for what changes with it (its alpha, its buttons). A new move takes over
     * from the old one where it is; [end] runs once the move is done, or (with [always]) also when another took over.
     */
    internal fun glide(
        row: View, x: Float, y: Float, ms: Long, ease: android.animation.TimeInterpolator, delay: Long = 0L,
        always: Boolean = true, frame: ((Float) -> Unit)? = null, end: (() -> Unit)? = null,
    ) {
        poseMove?.cancel()
        row.animate().cancel()
        row.stopGlide()
        val fromX = row.translationX
        val fromY = row.translationY
        poseMove = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            startDelay = delay
            interpolator = ease
            addUpdateListener {
                val f = it.animatedValue as Float
                row.translationX = fromX + (x - fromX) * f
                row.translationY = fromY + (y - fromY) * f
                frame?.invoke(f)
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (!cancelled || always) end?.invoke()
                }
            })
            start()
        }
    }

    /**
     * The bar can be lifted to move: not while Push is held (the finger is on it) or a call rings, but while I talk
     * hands-free, yes (2026-11-27, hen: "when transmitting, I can't drag the bar").
     */
    internal fun canLift(): Boolean = lockHost == null && (!talking || locked) && ringing == null && !folded && pill != null

    /** Held on the bar: it lifts, and follows the finger to another edge ([moveBar], [dropMove]). */
    internal val longPress = Runnable {
        if (rowTouch?.time(android.os.SystemClock.uptimeMillis(), canLift() && !moving)?.isNotEmpty() == true) liftBar()
    }

    /** The bar's own touches, the shared rule (BarTouch; [FloatingBar.makeBar] makes it with the bar). */
    internal var rowTouch: com.chencohen.ptt.talk.live.BarTouch? = null

    /** A folded bar's touches beside it ([edgeTouch]), the same rule. */
    internal var besideTouch: com.chencohen.ptt.talk.live.BarTouch? = null

    internal fun liftBar() {
        val row = pill ?: return
        val holder = pillWindow ?: return
        val params = pillParams ?: return
        if (!canLift() || moving) return
        FloatingHangMenu.close()
        QuickReplyWindow.dropCard(holder.context)
        moving = true
        // The card closes at once: the bar alone is what is moved.
        FloatingBar.closeCardNow()
        row.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        // The window put by its top left where it is now, so it can follow the finger anywhere; its place as docked kept,
        // to go back to exactly if it is let go unmoved.
        liftedFrom = intArrayOf(params.gravity, params.x, params.y)
        val at = IntArray(2).also { holder.getLocationOnScreen(it) }
        params.gravity = Gravity.TOP or Gravity.LEFT
        params.x = at[0]
        params.y = at[1]
        moveFrom = at
        runCatching { holder.context.getSystemService(WindowManager::class.java).updateViewLayout(holder, params) }
        row.animate().scaleX(1.06f).scaleY(1.06f).setDuration(120).start()
        guide = DockGuide.show(holder.context)
        overClose = false
        guide?.mark(barCentre()?.let { (x, y) -> FloatDock.nearest(x, y, floatScreen(holder.context)) }, false)
        Log.i(TAG, "lifted to move")
    }

    internal fun barCentre(): Pair<Float, Float>? {
        val row = pill ?: return null
        val at = IntArray(2).also { row.getLocationOnScreen(it) }
        return (at[0] + row.width / 2f) to (at[1] + row.height / 2f)
    }

    internal fun moveBar(dx: Float, dy: Float) {
        val holder = pillWindow ?: return
        val params = pillParams ?: return
        params.x = moveFrom[0] + dx.toInt()
        params.y = moveFrom[1] + dy.toInt()
        runCatching { holder.context.getSystemService(WindowManager::class.java).updateViewLayout(holder, params) }
        FloatingRow.followCard(holder.context)
        val row = pill ?: return
        val (x, y) = (params.x + row.left + row.width / 2f) to (params.y + row.top + row.height / 2f)
        val screen = floatScreen(holder.context)
        // Over the ✕ (2026-12-12, hen: "it is difficult to exit the floating bar"): one tick as it gets there, the bar
        // shrinks a little toward it; let go now, it closes.
        val over = FloatDock.overClose(x, y, screen, holder.context.resources.displayMetrics.density)
        if (over != overClose) {
            overClose = over
            if (over) row.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            val scale = if (over) 0.85f else 1.06f
            row.animate().scaleX(scale).scaleY(scale).setDuration(120).start()
        }
        guide?.mark(if (over) null else FloatDock.nearest(x, y, screen), over)
    }

    /** The lifted bar is over the drop-to-close ✕ now (FloatDock.overClose). */
    internal var overClose = false

    /** Let go: the bar goes to the nearest edge ([FloatDock.nearest]) and stays there next time too. */
    internal fun dropMove(context: Context, cancelled: Boolean) {
        moving = false
        guide?.remove()
        guide = null
        val row = pill ?: return
        val params = pillParams ?: return
        // Let go on the ✕: put away, as a swipe off its edge does (it shrinks into the ✕ instead of sliding off).
        val close = overClose && !cancelled
        overClose = false
        if (close) {
            liftedFrom = null
            swipedAway(context, intoClose = true)
            return
        }
        // Let go where it was lifted (a long press, no move): the window back to exactly where it was, no new window and
        // no glide in, so nothing under the finger moves (2026-12-10, hen).
        val was = liftedFrom
        liftedFrom = null
        if (cancelled && was != null) {
            params.gravity = was[0]
            params.x = was[1]
            params.y = was[2]
            runCatching { context.getSystemService(WindowManager::class.java).updateViewLayout(pillWindow, params) }
            row.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            touchArea = null
            shapePill()
            return
        }
        val centre = floatArrayOf(params.x + row.left + row.width / 2f, params.y + row.top + row.height / 2f)
        var to = if (cancelled) dock else FloatDock.nearest(centre[0], centre[1], floatScreen(context))
        // Moved along a side: its place is Push's ([barStart]), whatever the bar holds now, so counted as if it held
        // only Chat, Silence and Push.
        if (!cancelled && to.edge.upright && dock.edge.upright) {
            to = FloatDock.nearest(centre[0], centre[1] + FloatingBar.pushNow(context) - dp(context, IDLE_PUSH_DP), floatScreen(context))
        }
        dock = to
        savePlaces(context)
        redock(context, centre)
    }

    /** The bar's window again at [dock] (upright or not), gliding from [from] (its centre on the screen) into place. */
    internal fun redock(context: Context, from: FloatArray) {
        val old = pillWindow ?: return
        FloatingHangMenu.close()
        main.removeCallbacks(pulse)
        main.removeCallbacks(longPress)
        pillMorph?.cancel()
        poseMove?.cancel()
        pillWindow = null
        pill = null
        runCatching { context.getSystemService(WindowManager::class.java).removeView(old) }
        if (!addPill(context.applicationContext, from)) remove()
        else {
            // (addPill put the row's window over the new bar's again.)
            // Moved while talking hands-free: Stop again as it was.
            if (stopShown) morphPill()
        }
    }

    /** The row's window taken out and put back with what it holds, so it is above the bar's window again. */
    internal fun restackTop(context: Context) {
        val holder = topWindow ?: return
        val real = topReal ?: return
        val wm = context.getSystemService(WindowManager::class.java)
        runCatching {
            wm.removeViewImmediate(holder)
            wm.addView(holder, real)
        }.onFailure { Log.w(TAG, "the row's window couldn't go over the bar", it) }
        Log.i(TAG, "row's window over the bar again")
    }

    /**
     * The floating chat is open: the bar is out of sight and takes no touches until it closes (2026-11-27, hen: "when
     * using the floating chat, don't show the bar"). Its window stays, at no opacity, so nothing it holds is lost.
     */
    @Volatile internal var sheetOpen = false

    fun sheetOpen(open: Boolean) = main.post {
        if (sheetOpen == open) return@post
        if (open) FloatingHangMenu.close()
        sheetOpen = open
        applySheet()
    }

    internal fun applySheet() {
        val holder = pillWindow ?: return
        val params = pillParams ?: return
        touchArea = null
        val alpha = if (sheetOpen) 0f else 1f
        if (params.alpha != alpha) {
            params.alpha = alpha
            runCatching { holder.context.getSystemService(WindowManager::class.java).updateViewLayout(holder, params) }
        }
        touchBar()
    }

    internal var edgeX = 0f
    internal var edgeY = 0f

    /**
     * A finger on the bar's window beside the bar itself: past a folded bar's edge ([touchBar] lets those in): a tap
     * or a swipe in brings it out. Open, nothing beside the bar is its (the grip went 2026-12-10).
     */
    internal fun edgeTouch(context: Context, e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            FloatingFace.fold()
            return false
        }
        val density = context.resources.displayMetrics.density
        val touch = besideTouch ?: com.chencohen.ptt.talk.live.BarTouch(android.view.ViewConfiguration.get(context).scaledTouchSlop / density).also { besideTouch = it }
        val dx = (e.rawX - edgeX) / density
        val dy = (e.rawY - edgeY) / density
        val steps = when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                edgeX = e.rawX
                edgeY = e.rawY
                touch.down(e.eventTime, dock.edge, folded, com.chencohen.ptt.talk.live.BarSpot.EMPTY, canLift = false)
                Log.i(TAG, "touch down beside the bar: ${if (folded) "folded" else "open"}")
                emptyList()
            }
            MotionEvent.ACTION_MOVE -> touch.move(dx, dy, canLift() && !moving, false)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touch.up(dx, dy, e.actionMasked == MotionEvent.ACTION_CANCEL)
            else -> emptyList()
        }
        for (step in steps) when (step) {
            com.chencohen.ptt.talk.live.BarTouch.Step.Lift -> liftBar()
            is com.chencohen.ptt.talk.live.BarTouch.Step.Move -> if (moving) moveBar(step.dx * density, step.dy * density)
            is com.chencohen.ptt.talk.live.BarTouch.Step.DropMove -> if (moving) dropMove(context, step.cancelled)
            com.chencohen.ptt.talk.live.BarTouch.Step.Unfold -> unfold()
            // Nothing beside the bar swipes it.
            is com.chencohen.ptt.talk.live.BarTouch.Step.Swipe, is com.chencohen.ptt.talk.live.BarTouch.Step.DropSwipe -> Unit
        }
        return true
    }

    private var screenWatch: android.content.BroadcastReceiver? = null

    /**
     * While the bar is there, its Push holds its chat's talk room and the connection (pushShowing: a press goes out at
     * once, and the ring says so). Only while it can be pressed: with the screen off or locked under it, it lets go of
     * them, so a bar left there doesn't keep the phone in a room all night; unlocked again, it has them back (the ring
     * is grey for the moment the room takes).
     */
    private fun watchScreen(app: Context) {
        if (screenWatch != null) return
        val watch = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (pillWindow == null) return
                if (i.action == Intent.ACTION_SCREEN_OFF) FloatingHangMenu.close()
                val chat = FloatingBar.chat ?: return
                val usable = i.action != Intent.ACTION_SCREEN_OFF &&
                    (lockHost != null || !c.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked)
                Log.i(TAG, "screen ${if (usable) "on and unlocked: Push holds its room again" else "off or locked: Push lets go of its room"}")
                pushShowing(c.applicationContext, if (usable) chat else null)
            }
        }
        val filter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching { app.registerReceiver(watch, filter) }.onSuccess { screenWatch = watch }
    }

    private fun unwatchScreen(app: Context) {
        screenWatch?.let { runCatching { app.unregisterReceiver(it) } }
        screenWatch = null
    }

    /** The screen as the bar and the videos see it. */
    /**
     * The navigation bar and Android's own gesture area together: at the bottom, a touch that starts in the home and
     * back swipe's area goes to the system, not the bar (2026-11-27, hen: "when floating layout on bottom it is hard to
     * drag it or to close it"), so the bar rests above both.
     */
    internal fun navGestureInsets(insets: WindowInsets): android.graphics.Insets {
        val nav = insets.getInsets(WindowInsets.Type.navigationBars())
        val gestures = insets.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom
        return android.graphics.Insets.of(nav.left, nav.top, nav.right, FloatDock.bottomInset(nav.bottom.toFloat(), gestures.toFloat()).toInt())
    }

    /**
     * The room under a bar docked at the bottom, from the screen's bottom edge: the navigation bar or the gesture area,
     * the taller ([navGestureInsets]), and the shared rule's small gap above it (FloatDock.bottomRoom), nothing more.
     */
    internal fun bottomRoom(context: Context, insets: WindowInsets): Int = FloatDock.bottomRoom(
        insets.getInsets(WindowInsets.Type.navigationBars()).bottom.toFloat(),
        insets.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom.toFloat(),
        context.resources.displayMetrics.density,
    ).toInt()

    internal fun floatScreen(context: Context): FloatScreen {
        val wm = context.getSystemService(WindowManager::class.java)
        val bounds = wm.currentWindowMetrics.bounds
        val insets = wm.currentWindowMetrics.windowInsets
        val status = maxOf(insets.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top, statusBarHeight(context))
        val nav = navGestureInsets(insets).bottom
        return FloatScreen(
            bounds.width().toFloat(), bounds.height().toFloat(), (status + dp(context, 2)).toFloat(), nav.toFloat(), dp(context, 12).toFloat(),
            appBarTop = AppBottomBar.top, appBarGap = dp(context, 8).toFloat(),
        )
    }

    /** Where the bar and the videos rest, as last left (kept on the phone). */
    internal fun readPlaces(context: Context) {
        if (placesRead) return
        placesRead = true
        val prefs = context.getSharedPreferences(PLACES, Context.MODE_PRIVATE)
        // The lock view's places are fixed: the bar at the bottom, the pills at the top.
        if (lockHost != null) {
            dock = Dock.DEFAULT
            videoPlace = VideoPlace.DEFAULT
            return
        }
        dock = Dock.parse(prefs.getString("dock", null))
        videoPlace = prefs.getString("videos", null)?.split(':')?.let { p ->
            runCatching { VideoPlace(Lean.valueOf(p[0]), Height.valueOf(p[1]), p[2].toFloat()) }.getOrNull()
        } ?: VideoPlace.DEFAULT
    }

    internal fun savePlaces(context: Context) {
        if (lockHost != null) return
        context.getSharedPreferences(PLACES, Context.MODE_PRIVATE).edit()
            .putString("dock", dock.save())
            .putString("videos", "${videoPlace.lean.name}:${videoPlace.height.name}:${videoPlace.top}")
            .apply()
    }

    /** The bar's resting frame on the screen with the room its lock takes beside it (null: no bar). */
    /**
     * The card's top on the screen, where it will rest: the bar's own top at the top dock, and at the bottom (the card
     * grows upward from the buttons) the row's bottom less the bar and the card's goal; null when there is no card there or
     * the window isn't laid out.
     */
    internal fun cardTop(): Float? {
        if (FloatDock.card(dock, videoPlace) == com.chencohen.ptt.talk.live.CardSide.NONE || moving) return null
        val holder = pillWindow?.takeIf { it.isLaidOut } ?: return null
        val row = pill ?: return null
        val at = IntArray(2).also { holder.getLocationOnScreen(it) }
        if (dock.edge == DockEdge.BOTTOM) return at[1] + row.bottom - dp(holder.context, BAR_DP) - FloatingBar.cardGoal
        return (at[1] + row.top).toFloat()
    }

    /** The card's centre across the screen (the bar is centred in its window). */
    internal fun cardCentreX(): Float? {
        val holder = pillWindow?.takeIf { it.isLaidOut } ?: return null
        val row = pill ?: return null
        val at = IntArray(2).also { holder.getLocationOnScreen(it) }
        return at[0] + row.left + row.width / 2f
    }

    internal fun barRest(): ScreenRect? {
        val holder = pillWindow?.takeIf { it.isLaidOut } ?: return null
        val row = pill ?: return null
        if (moving) return null
        val at = IntArray(2).also { holder.getLocationOnScreen(it) }
        var l = (at[0] + row.left).toFloat()
        var t = (at[1] + row.top).toFloat()
        var r = l + row.width
        var b = t + row.height
        val room = dp(holder.context, HINTS_DP + 8).toFloat()
        when (dock.edge) {
            DockEdge.BOTTOM -> t -= room
            DockEdge.TOP -> b += room
            DockEdge.LEFT -> r += room
            DockEdge.RIGHT -> l -= room
        }
        return ScreenRect(l, t, r, b)
    }

    /**
     * [chat]'s screen came to the front (2026-11-27, hen: "if I have the floating layout and enter the same user's chat
     * screen, the floating layout should close"; "the video should move to the in-chat position, at the moment I see
     * two camera videos"): the floating window goes at once, its items handed to the chat's row from where they are
     * ([LiveHandoff]). My run goes on there as it is (the store's): this window only stops drawing it. Main thread.
     */
    internal fun handBackNow(chat: String) {
        if (FloatingBar.chat != chat || pillWindow == null) return
        com.chencohen.ptt.talk.live.LiveHandoff.fromFloating(topOnScreen(), System.currentTimeMillis())
        val context = pillWindow?.context
        val mine = talking && context != null
        if (mine) letGoOfPress(context!!)
        if (outside == null) removeTop()
        dismissNow()
        Log.i(TAG, "back in the chat: the floating window goes" + if (mine) ", my run is drawn there" else "")
    }

    /**
     * While the bar is lifted: the edges it can go to, dashed, the one it would go to now filled (an overlay that
     * takes no touches).
     */
    internal class DockGuide(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        private var nearest: Dock? = null

        /** The bar is over the ✕ (FloatDock.overClose): let go now, it closes; no edge is marked. */
        private var closing = false
        private val closeWords = context.getString(R.string.float_drop_close)
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 13 * density
            textAlign = Paint.Align.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setShadowLayer(4 * density, 0f, 1 * density, 0xAA000000.toInt())
        }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * density }
        private val cross = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f * density
            strokeCap = Paint.Cap.ROUND
            color = android.graphics.Color.WHITE
        }

        fun mark(dock: Dock?, over: Boolean) {
            if (dock == nearest && over == closing) return
            nearest = dock
            closing = over
            invalidate()
        }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2 * density
            color = TEAL
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(8 * density, 6 * density), 0f)
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }


        fun remove() {
            runCatching { context.getSystemService(WindowManager::class.java).removeView(this) }
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val d = density
            val r = 24 * d
            val near = nearest
            fun zone(edge: DockEdge, rect: RectF) {
                val on = near?.edge == edge
                fill.color = if (on) 0x552BB3A3 else 0x1A2BB3A3
                canvas.drawRoundRect(rect, r, r, fill)
                canvas.drawRoundRect(rect, r, r, line)
            }
            val inset = rootWindowInsets
            val top = (inset?.getInsets(WindowInsets.Type.statusBars())?.top ?: (24 * d).toInt()) + 8 * d
            val bottom = h - (inset?.let { navGestureInsets(it).bottom } ?: 0) - 8 * d
            zone(DockEdge.TOP, RectF(w * 0.15f, top, w * 0.85f, top + 92 * d))
            zone(DockEdge.BOTTOM, RectF(w * 0.15f, bottom - 92 * d, w * 0.85f, bottom))
            zone(DockEdge.LEFT, RectF(8 * d, h * 0.14f, 8 * d + 92 * d, h * 0.86f))
            zone(DockEdge.RIGHT, RectF(w - 8 * d - 92 * d, h * 0.14f, w - 8 * d, h * 0.86f))
            drawClose(canvas)
            // Where on the side it would rest.
            if (near != null && near.edge.upright) {
                val cy = h * near.along
                val x0 = if (near.edge == DockEdge.LEFT) 8 * d else w - 8 * d - 92 * d
                fill.color = 0x992BB3A3.toInt()
                canvas.drawRoundRect(RectF(x0 + 8 * d, cy - 60 * d, x0 + 84 * d, cy + 60 * d), r, r, fill)
            }
        }

        /**
         * The ✕ to drop the bar on (FloatDock.closeAt): the bar's dark disc with a light ring and its words under it;
         * red and a little bigger while the bar is over it.
         */
        private fun drawClose(canvas: Canvas) {
            val (cx, cy) = FloatDock.closeAt(floatScreen(context), density)
            val r = FloatDock.CLOSE_R_DP * density * (if (closing) 1.18f else 1f)
            fill.color = if (closing) URGENT_RED else 0xF0191D1C.toInt()
            canvas.drawCircle(cx, cy, r, fill)
            ring.color = if (closing) 0xFFFFB3A8.toInt() else 0x66FFFFFF
            canvas.drawCircle(cx, cy, r, ring)
            val a = 9 * density
            canvas.drawLine(cx - a, cy - a, cx + a, cy + a, cross)
            canvas.drawLine(cx - a, cy + a, cx + a, cy - a, cross)
            canvas.drawText(closeWords, cx, cy + r + 20 * density, text)
        }

        companion object {
            private const val URGENT_RED = 0xFFE5484D.toInt()

            fun show(context: Context): DockGuide? {
                val view = DockGuide(context)
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.LEFT
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    fitInsetsTypes = 0
                    title = "Talk dock guide"
                }
                return runCatching { context.getSystemService(WindowManager::class.java).addView(view, params); view }
                    .onFailure { Log.w(TAG, "no dock guide", it) }.getOrNull()
            }
        }
    }

    /** Where the swipe is now ([y] toward the bar's edge, at [at]) and how fast it moves; [first]: it starts here. */
    internal fun dragSample(y: Float, at: Long, first: Boolean) {
        if (first) dragSamples.clear()
        dragSamples += at to y
        while (dragSamples.size > 2 && at - dragSamples[1].first >= FloatDock.WINDOW_MS) dragSamples.removeAt(0)
        dragSpeed = FloatDock.swipeSpeed(dragSamples)
        dragLastY = y
        dragLastAt = at
    }

    /** The bar follows a finger [d] pixels toward its edge, fading a little. */
    internal fun dragBar(d: Float) {
        val row = pill ?: return
        if (!ask(BarPose.Ask.DRAG)) return
        val far = BarPose.offset(BarPose.DRAGGING, 0f, 0f, drag = d)
        val across = if (dock.edge.upright) row.width else row.height
        val (ax, ay) = awayDir()
        // In the finger's hand: the pose's move stops where it is.
        row.animate().cancel()
        poseMove?.cancel()
        row.translationX = ax * far
        row.translationY = ay * far
        row.alpha = 1f - 0.45f * (far / across).coerceIn(0f, 1f)
    }

    /**
     * The finger let go [d] pixels toward the bar's edge. Flung (2026-11-27, hen: "how to hide it completely?"): the
     * bar is sent away ([swipedAway]), nothing left behind. Pushed past a third of its depth, slowly: it folds into its
     * edge ([fold]). Else (or [cancelled]) it settles back, 200 ms.
     */
    internal fun dropBar(context: Context, d: Float, cancelled: Boolean) {
        val row = pill ?: return
        val across = if (dock.edge.upright) row.width else row.height
        when (FloatDock.drop(d, dragSpeed, across.toFloat(), context.resources.displayMetrics.density, cancelled)) {
            FloatDock.Drop.AWAY -> return swipedAway(context)
            // From the finger's place into its edge, its alpha back to whole on the way (foldTo).
            FloatDock.Drop.FOLD -> return fold()
            FloatDock.Drop.BACK -> Unit
        }
        if (!ask(BarPose.Ask.SETTLE)) return
        val fromAlpha = row.alpha
        glide(
            row, 0f, 0f, 200, android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f), always = false,
            frame = { f -> row.alpha = fromAlpha + (1f - fromAlpha) * f },
            end = { touchBar() },
        )
    }

    /**
     * Sent away: the bar goes on off the screen through its edge and the live row up, both fading, one move of 200 ms;
     * what was being said is sent first. It comes back when someone talks again. From here that chat's texts are
     * notifications until it goes quiet (QuickReplyQuiet).
     */
    internal fun swipedAway(context: Context, intoClose: Boolean = false) {
        // The lock view's bar is not swiped away: Dismiss and Hang up are how it goes.
        if (lockHost != null) return
        val row = pill ?: return remove()
        if (talking) endTalk(context, send = true)
        // Nothing of its chats until their next push (FloatingStore).
        store.swipedAway()
        chat?.let { QuickReplyWindow.dismissed(it) }
        val ease = android.view.animation.AccelerateInterpolator()
        if (intoClose) {
            // Dropped on the ✕ (or Close in the menu): it shrinks and fades where it is, nothing stopping it half way.
            if (ask(BarPose.Ask.AWAY)) {
                row.animate().cancel()
                row.animate().scaleX(0.3f).scaleY(0.3f).alpha(0f).setDuration(180).setInterpolator(ease)
                    .withEndAction { if (pill === row) remove() }.start()
            }
        } else {
            // All the way past the screen's edge, in one move that nothing stops half way (slideOff).
            slideOff(row, 200, fade = true)
        }
        // The merged card's videos go with the card itself.
        if (outside == null && !FloatingRow.onCard) topCard?.let { card ->
            val up = restTop + (topMotion.rects.values.maxOfOrNull { it.bottom } ?: 0f) + dp(context, 12) + (topParams?.y ?: 0)
            card.animate().translationY(-up).alpha(0f).setDuration(200).setInterpolator(ease).start()
        }
        Log.i(TAG, "swiped away")
    }

    /** Both pieces slide away (the pill down, the top box up), then go. */
    internal fun dismissNow() {
        val row = pill ?: return remove()
        // The floating chat's row stays while that chat is live; the merged card's videos slide off with the card.
        if (outside == null && !FloatingRow.onCard) hideTop()
        // Off the screen's very edge, past the system bar.
        slideOff(row, SLIDE_MS, fade = false)
    }

    /**
     * The bar goes all the way past its edge from where it is, its content as it is, in one move, and the window goes
     * (every way out: Close, a call or push ending with nothing left, sent away). On its own animator, so nothing that
     * moves the bar meanwhile (a fold, its shape) can stop it half way (2026-11-29, hen: "the bar went half way out").
     */
    internal fun slideOff(row: FrameLayout, ms: Long, fade: Boolean) {
        val context = row.context
        val (ax, ay) = awayDir()
        val off = foldReach() + dp(context, if (dock.edge.upright) PEEK_SIDE_DP else PEEK_DP) + edgeInset + dp(context, 16) +
            (if (dock.edge.upright) row.width else row.height)
        // Already on its way: that move goes on (nothing moves a bar on its way away, BarPose).
        if (!ask(BarPose.Ask.AWAY)) return
        val fromAlpha = row.alpha
        glide(
            row, ax * off, ay * off, ms, android.view.animation.AccelerateInterpolator(),
            frame = { f -> if (fade) row.alpha = fromAlpha * (1f - f) },
            end = { if (pill === row) remove() },
        )
    }

    /**
     * Into the chat ([FloatingBar.intoChat]): the bar fades where it is ([delay], then [ms]) and the window goes, on the
     * pose's one animator, so a fold meanwhile can't leave it half faded.
     */
    internal fun fadeOff(row: View, delay: Long, ms: Long) {
        if (!ask(BarPose.Ask.AWAY)) return
        val fromAlpha = row.alpha
        glide(
            row, row.translationX, row.translationY, ms, android.view.animation.AccelerateDecelerateInterpolator(), delay = delay,
            always = false, frame = { f -> row.alpha = fromAlpha * (1f - f) }, end = { remove() },
        )
    }

    /**
     * The bar's look before its first frame: the face, its size and the hands-free state are put by the pulse, which
     * had first run after that frame, so a coral microphone at 0.83 of its size showed for a frame before the chat's
     * face (2026-12-12, the S25's screen recording). One pulse now, and it goes on from here.
     */
    private fun firstPaint() {
        main.removeCallbacks(pulse)
        pulse.run()
    }

    /** [block] once, after the window's first layout and before its first frame is drawn. */
    private fun beforeFirstFrame(window: View, block: () -> Unit) {
        window.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                window.viewTreeObserver.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
                block()
                return true
            }
        })
    }

    internal fun remove() {
        val window = pillWindow
        val context = window?.context
        // The floating chat's row outlives the bottom pill.
        if (outside == null) removeTop()
        if (window == null || context == null) return
        QuickReplyWindow.dropCard(context)
        pillWindow = null
        FloatingCall.sync(context)
        pill = null
        pillParams = null
        main.removeCallbacks(longPress)
        poseMove?.cancel()
        poseMove = null
        pose = BarPose.SHOWN
        barShown = 1f
        moving = false
        guide?.remove()
        guide = null
        main.removeCallbacks(pulse)
        main.removeCallbacks(burstOver)
        main.removeCallbacks(hideSoon)
        // The bar's own views and what it drew go with it.
        forget(context)
        theirShownChat = null
        barDrag = false
        burstLive = false
        burstVideo = false
        burstSince = 0L
        topPutAway = false
        runCatching { context.getSystemService(WindowManager::class.java).removeView(window) }
        unwatchScreen(context.applicationContext)
        Log.i(TAG, "gone")
        if (outside != null) refreshTop(context.applicationContext)
        // What shows now, after it went (a chat that came back on the bar while it slid away shows again; one put
        // away stays away: FloatingStore).
        pretending = false
        (context.applicationContext as? TalkApp)?.let { refloat(it) }
    }

    /** The title for a burst from [from] in [chat]: their name, and the group's. */
    suspend fun titleOf(context: Context, chat: String, from: String): String {
        val who = runCatching { chatName(context, from) }.getOrDefault(from)
        return if (Group.idOf(chat) != null) {
            context.getString(R.string.playing_group, who, runCatching { chatName(context, chat) }.getOrDefault(chat))
        } else {
            who
        }
    }
}
