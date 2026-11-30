package com.chencohen.ptt

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.chencohen.ptt.FloatingBar.Shown
import com.chencohen.ptt.FloatingBar.app
import com.chencohen.ptt.FloatingBar.barFace
import com.chencohen.ptt.FloatingBar.barLength
import com.chencohen.ptt.FloatingBar.bellHint
import com.chencohen.ptt.FloatingBar.busy
import com.chencohen.ptt.FloatingBar.button
import com.chencohen.ptt.FloatingBar.capsule
import com.chencohen.ptt.FloatingBar.capsuleAt
import com.chencohen.ptt.FloatingBar.capsuleGoal
import com.chencohen.ptt.FloatingBar.cardGoal
import com.chencohen.ptt.FloatingBar.cardOn
import com.chencohen.ptt.FloatingBar.cardVideo
import com.chencohen.ptt.FloatingBar.cardWidth
import com.chencohen.ptt.FloatingBar.cardWidthGoal
import com.chencohen.ptt.FloatingBar.chat
import com.chencohen.ptt.FloatingBar.chatButton
import com.chencohen.ptt.FloatingBar.chatFaceOf
import com.chencohen.ptt.FloatingBar.chosenChat
import com.chencohen.ptt.FloatingBar.closeButton
import com.chencohen.ptt.FloatingBar.closeOrDecline
import com.chencohen.ptt.FloatingBar.divider
import com.chencohen.ptt.FloatingBar.downX
import com.chencohen.ptt.FloatingBar.downY
import com.chencohen.ptt.FloatingBar.endCall
import com.chencohen.ptt.FloatingBar.endTalk
import com.chencohen.ptt.FloatingBar.faceChats
import com.chencohen.ptt.FloatingBar.faceViews
import com.chencohen.ptt.FloatingBar.facesCount
import com.chencohen.ptt.FloatingBar.facesGoal
import com.chencohen.ptt.FloatingBar.fitLocked
import com.chencohen.ptt.FloatingBar.from
import com.chencohen.ptt.FloatingBar.goingLive
import com.chencohen.ptt.FloatingBar.hangButton
import com.chencohen.ptt.FloatingBar.hangIcon
import com.chencohen.ptt.FloatingBar.hangIsUp
import com.chencohen.ptt.FloatingBar.hangMuted
import com.chencohen.ptt.FloatingBar.hangShown
import com.chencohen.ptt.FloatingBar.hintsFade
import com.chencohen.ptt.FloatingBar.hintsOn
import com.chencohen.ptt.FloatingBar.hintsRoom
import com.chencohen.ptt.FloatingBar.hintsShown
import com.chencohen.ptt.FloatingBar.intoChat
import com.chencohen.ptt.FloatingBar.letGoOfPress
import com.chencohen.ptt.FloatingBar.liveVideo
import com.chencohen.ptt.FloatingBar.lockHint
import com.chencohen.ptt.FloatingBar.locked
import com.chencohen.ptt.FloatingBar.micHint
import com.chencohen.ptt.FloatingBar.morphPill
import com.chencohen.ptt.FloatingBar.mute
import com.chencohen.ptt.FloatingBar.muteIcon
import com.chencohen.ptt.FloatingBar.pendingBack
import com.chencohen.ptt.FloatingBar.pill
import com.chencohen.ptt.FloatingBar.pillCard
import com.chencohen.ptt.FloatingBar.pillChat
import com.chencohen.ptt.FloatingBar.pillDecline
import com.chencohen.ptt.FloatingBar.pillFaces
import com.chencohen.ptt.FloatingBar.pillHang
import com.chencohen.ptt.FloatingBar.pillHangUp
import com.chencohen.ptt.FloatingBar.pillMorph
import com.chencohen.ptt.FloatingBar.pillMuted
import com.chencohen.ptt.FloatingBar.pillStop
import com.chencohen.ptt.FloatingBar.preview
import com.chencohen.ptt.FloatingBar.previewOn
import com.chencohen.ptt.FloatingBar.pulse
import com.chencohen.ptt.FloatingBar.pushBox
import com.chencohen.ptt.FloatingBar.ringing
import com.chencohen.ptt.FloatingBar.sendingVideo
import com.chencohen.ptt.FloatingBar.shapePill
import com.chencohen.ptt.FloatingBar.showChatFace
import com.chencohen.ptt.FloatingBar.showMode
import com.chencohen.ptt.FloatingBar.shownFor
import com.chencohen.ptt.FloatingBar.sideLabel
import com.chencohen.ptt.FloatingBar.sideVoice
import com.chencohen.ptt.FloatingBar.sideWatch
import com.chencohen.ptt.FloatingBar.speakerIcon
import com.chencohen.ptt.FloatingBar.stopIcon
import com.chencohen.ptt.FloatingBar.stopPill
import com.chencohen.ptt.FloatingBar.stopShown
import com.chencohen.ptt.FloatingBar.stopWidth
import com.chencohen.ptt.FloatingBar.takeOverNow
import com.chencohen.ptt.FloatingBar.talking
import com.chencohen.ptt.FloatingBar.title
import com.chencohen.ptt.FloatingBar.touch
import com.chencohen.ptt.FloatingBar.updateFaces
import com.chencohen.ptt.FloatingBar.updateHang
import com.chencohen.ptt.FloatingBar.urgent
import com.chencohen.ptt.FloatingLook.BAR
import com.chencohen.ptt.FloatingLook.BAR_DP
import com.chencohen.ptt.FloatingLook.BAR_LABEL_ROOM_DP
import com.chencohen.ptt.FloatingLook.BAR_SHADOW_ROOM_DP
import com.chencohen.ptt.FloatingLook.BURST_HOLD_MS
import com.chencohen.ptt.FloatingLook.GRIP_IN_DP
import com.chencohen.ptt.FloatingLook.GRIP_OUT_DP
import com.chencohen.ptt.FloatingLook.HINTS_DP
import com.chencohen.ptt.FloatingLook.LONG_PRESS_MS
import com.chencohen.ptt.FloatingLook.PEEK_ABOVE_DP
import com.chencohen.ptt.FloatingLook.PEEK_DP
import com.chencohen.ptt.FloatingLook.PEEK_SIDE_DP
import com.chencohen.ptt.FloatingLook.PEEK_TOUCH_DP
import com.chencohen.ptt.FloatingLook.PILL_WINDOW_DP
import com.chencohen.ptt.FloatingLook.PINK
import com.chencohen.ptt.FloatingLook.PLACES
import com.chencohen.ptt.FloatingLook.RIM
import com.chencohen.ptt.FloatingLook.SLIDE_MS
import com.chencohen.ptt.FloatingLook.TAG
import com.chencohen.ptt.FloatingLook.TEAL
import com.chencohen.ptt.FloatingLook.URGENT
import com.chencohen.ptt.FloatingLook.dp
import com.chencohen.ptt.FloatingLook.main
import com.chencohen.ptt.FloatingLook.rimPx
import com.chencohen.ptt.FloatingLook.statusBarHeight
import com.chencohen.ptt.FloatingLook.view
import com.chencohen.ptt.FloatingRow.anchorTop
import com.chencohen.ptt.FloatingRow.bothLive
import com.chencohen.ptt.FloatingRow.cardClock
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
import com.chencohen.ptt.ui.contacts.LiveKind
import com.chencohen.ptt.ui.contacts.LiveNow
import com.chencohen.ptt.talk.live.BarPose
import com.chencohen.ptt.talk.live.Dock
import com.chencohen.ptt.talk.live.DockEdge
import com.chencohen.ptt.talk.live.FloatDock
import com.chencohen.ptt.talk.live.FloatScreen
import com.chencohen.ptt.talk.live.Height
import com.chencohen.ptt.talk.live.Lean
import com.chencohen.ptt.ui.live.LiveLayout
import com.chencohen.ptt.ui.live.PillRings
import com.chencohen.ptt.talk.live.ScreenRect
import com.chencohen.ptt.talk.live.VideoPlace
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
    /** When something last happened on the bar or in its chat (talk, a touch): it folds [FloatDock.QUIET_MS] after. */
    internal var lastActive = 0L
    internal var keyboardUp = false
    internal var fullScreen = false
    /** Lifted by a long press: the bar follows the finger, and the edges it can go to show. */
    internal var moving = false
    internal var moveFrom = intArrayOf(0, 0)
    internal var guide: DockGuide? = null
    /** Where the videos rest, on their own (2026-11-27, hen: "stay at the top in original position"). */
    internal var videoPlace = VideoPlace.DEFAULT
    internal var placesRead = false
    internal var wasBusy = false

    // The bottom pill (its own window).
    internal var pillWindow: LinearLayout? = null
    /**
     * The floating window's store (shared, FloatingViewTest): from the live view and what is on screen (MessagingState
     * .front), what shows here, the bar's target, and what stays for a reply. Main thread only.
     */
    internal val store = com.chencohen.ptt.talk.live.FloatingStore()

    /** What the store said last, and the front it said it for. */
    internal var floating = com.chencohen.ptt.talk.live.FloatingView.NONE
    internal var frontNow = com.chencohen.ptt.talk.live.Front()
    internal var following: kotlinx.coroutines.Job? = null
    internal val floatLock = kotlinx.coroutines.sync.Mutex()
    /** The call end last said on the bar ("Dana hung up"), so it is said once. */
    internal var hungUpSaid: com.chencohen.ptt.talk.HungUp? = null

    /**
     * The floating window follows the shared state from now on (once; the app and the notification start it): each
     * change of the talk state, the front or the pictures arriving works out the FloatingView again, and the window
     * draws it. Nothing else tells it what to show.
     */
    fun follow(app: TalkApp) {
        if (following?.isActive == true) return
        following = app.scope.launch {
            kotlinx.coroutines.flow.combine(
                messagingState(app).map { Triple(it.talk, it.front, it.talkSettings) }.distinctUntilChanged(),
                com.chencohen.ptt.talk.LiveTalkVideo.arriving.map { it.keys }.distinctUntilChanged(),
            ) { _, _ -> Unit }.conflate().collect { step(app) }
        }
    }

    /** Again now, outside a change of the state (a face tapped, a hang-up's word over). */
    internal fun refloat(app: TalkApp) {
        app.scope.launch { step(app) }
    }

    internal suspend fun step(app: TalkApp): Unit = floatLock.withLock {
        val state = messagingState(app).value
        val next = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
            store.update(com.chencohen.ptt.liveView(app, state), state.front, System.currentTimeMillis())
        }
        // The words it needs (names are read from the store, off the main thread).
        val titles = HashMap<String, String>()
        next.bar?.let { bar ->
            for (c in bar.faces.ifEmpty { listOf(bar.chat) }) {
                val who = view(app).chat(c).them?.user ?: shownFor[c]?.who ?: c
                titles[c] = runCatching { titleOf(app, c, who) }.getOrDefault(c)
            }
            bar.hungUp?.let { h -> titles[HUNG_UP + h.by] = runCatching { chatName(app, h.by) }.getOrDefault(h.by) }
        }
        next.rowChat?.let { c ->
            val who = next.rowOf(c).lastOrNull { !it.mine }?.user ?: c
            titles[ROW + c] = if (Group.idOf(c) != null) who.let { runCatching { chatName(app, it) }.getOrDefault(it) }
            else runCatching { chatName(app, c) }.getOrDefault(c)
        }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { draw(app, next, state.front, titles) }
        // A hang-up's word is said for a moment: looked at again after it.
        if (next.bar?.hungUp != null) app.scope.launch {
            kotlinx.coroutines.delay(com.chencohen.ptt.talk.live.FloatingView.HUNG_UP_MS)
            step(app)
        }
    }

    internal const val HUNG_UP = "hungup:"
    internal const val ROW = "row:"

    /** The window as [next] says, from what it showed ([floating]). Main thread. */
    internal fun draw(app: TalkApp, next: com.chencohen.ptt.talk.live.FloatingView, front: com.chencohen.ptt.talk.live.Front, titles: Map<String, String>) {
        val prev = floating
        val prevFront = frontNow
        floating = next
        frontNow = front
        val now = System.currentTimeMillis()
        // A chat that just left the app's screen: its items come over in place ([inPlace]).
        for (c in listOfNotNull(prevFront.chatScreen, prevFront.chatInFront)) if (!front.onScreen(c)) frontLeftAt[c] = now
        // Chat tapped here while my press went on: the chat has it now that it is on screen.
        pendingBack?.takeIf { front.onScreen(it.chat) }?.let { pendingBack = null }
        // The floating chat's row ([outside]): its chat's items, as the floating chat itself used to say them.
        val rowChat = next.rowChat
        if (rowChat != null) liveRow(app, rowChat, liveNowOf(next, rowChat, titles[ROW + rowChat].orEmpty()))
        else outsideChat?.let { liveRow(app, it, null) }
        if (pretending && pillWindow != null) return
        pretending = false
        if (TalkPlaying.quiet) return
        val bar = next.bar
        if (bar == null) {
            // A call ringing on the bar is the call's (incoming, callGone).
            if (pillWindow == null || ringing != null) return
            val c = chat
            if (c != null && front.onScreen(c)) handBackNow(c)
            // My own held press from the bar goes on until it is let go.
            else if (!talking || locked) dismissNow()
            return
        }
        if (!allowed(app)) return
        // Put away here (Close, a call answered, the camera asked for): not again until something changes.
        if (pillWindow == null && next == prev) return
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
        // They ended the call (2026-11-30, hen: the floating window shows "hung up", as the chat does).
        val h = bar.hungUp
        if (h != null && h != hungUpSaid) {
            hungUpSaid = h
            val name = titles[HUNG_UP + h.by] ?: h.by
            runCatching { android.widget.Toast.makeText(app, Gendered.string(app, R.string.talk_hung_up, h.by, name), android.widget.Toast.LENGTH_SHORT).show() }
            Log.i(TAG, "${h.by} hung up")
        }
    }

    /** [chat]'s row items in [view] as the row's "outside" (the floating chat's chat), [theirName] theirs. */
    internal fun liveNowOf(view: com.chencohen.ptt.talk.live.FloatingView, chat: String, theirName: String): LiveNow {
        val items = view.rowOf(chat)
        val theirs = items.lastOrNull { !it.mine }
        val mine = items.firstOrNull { it.mine }
        fun kind(i: com.chencohen.ptt.talk.live.RowItem?) = when {
            i == null -> LiveKind.None
            i.video -> LiveKind.Video
            else -> LiveKind.Voice
        }
        return LiveNow(
            theirs = kind(theirs), mine = kind(mine),
            theirUser = theirs?.user.orEmpty(), theirName = theirName.ifEmpty { theirs?.user.orEmpty() },
            theirSince = theirs?.since ?: 0L, mySince = mine?.since ?: 0L,
            bothLive = theirs != null && mine != null,
            myUrgent = mine?.urgent == true,
            theirHandsFree = theirs?.let { !it.video && it.handsFree } == true,
            myHandsFree = mine?.let { !it.video && it.handsFree } == true,
            theirHandsFreeSince = theirs?.handsFreeSince ?: 0L,
            myHandsFreeSince = mine?.handsFreeSince ?: 0L,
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
    /** Their burst plays now; with video. */
    internal var burstLive = false
    internal var burstVideo = false
    internal var burstSince = 0L
    internal var burstEndedAt = 0L
    /** The floating window is on screen now. */
    val showing: Boolean get() = pillWindow != null

    /** The floating window may show now: the setting, Android's permission, the phone in use and unlocked. */
    fun allowed(context: Context): Boolean {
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
        val statusTop = maxOf(
            wm.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top,
            statusBarHeight(context),
        )
        // One frame that grows and shrinks about its centre in one move ([shapePill]; 2026-11-25, hen: "the bottom pill
        // transition is juggling when morphing"): Chat at its left end, Push or Stop after it, each put by its left
        // edge, the same in Hebrew and English. No LinearLayout and LayoutTransition any more. Upright on a side edge
        // (2026-11-27), the same from top to bottom: Chat above Push.
        //
        // The bar hen chose (2026-11-26, the floating-bar mock: "option A + button layout 1"): fully solid, a light rim
        // inside a dark hairline and a deep shadow, so one of its edges shows over any app, light or dark; two buttons
        // only, Chat (48 dp) and Push (60 dp), 12 dp apart, Push right of the middle for a right thumb; no ✕: the bar
        // is swiped toward its edge to fold it or flung to send it away ([dragBar], a small grab line hints at it).
        // While Push is held the Chat button's place is the slide target (hands-free voice, or the urgent bell).
        val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        val row = object : FrameLayout(context) {
            private var downX = 0f
            private var downY = 0f
            private var mine = false
            /** Down on the grip: a move lifts the bar at once. */
            private var grip = false

            /** How far in from the bar's inside edge (the grip's side) the finger is. */
            private fun inside(e: MotionEvent): Float = when (dock.edge) {
                DockEdge.BOTTOM -> e.y
                DockEdge.TOP -> height - e.y
                DockEdge.LEFT -> width - e.x
                DockEdge.RIGHT -> e.x
            }

            /** Lifted by the grip: counted from here, so the bar doesn't jump by the slop. */
            private fun liftHere(e: MotionEvent) {
                main.removeCallbacks(longPress)
                liftBar()
                downX = e.rawX
                downY = e.rawY
            }

            private fun away(e: MotionEvent) = along(e.rawX - downX, e.rawY - downY, awayDir())
            private fun across(e: MotionEvent) = kotlin.math.abs(along(e.rawX - downX, e.rawY - downY, acrossDir()))
            private fun far(e: MotionEvent) = kotlin.math.hypot(e.rawX - downX, e.rawY - downY) > slop

            /** A finger going toward the bar's edge, wherever it started on it (Push has its own: [touch]). */
            private fun swipes(e: MotionEvent): Boolean {
                val d = away(e)
                return !talking && ringing == null && d > slop && d > across(e)
            }

            /** The finger is on Push (which has its own touches): no long press to move the bar there. */
            private fun onPush(e: MotionEvent): Boolean {
                val p = pushBox ?: return false
                val x = p.left + p.translationX
                val y = p.top + p.translationY
                return e.x >= x && e.x <= x + p.width && e.y >= y && e.y <= y + p.height
            }

            override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = e.rawX
                        downY = e.rawY
                        mine = false
                        lastActive = System.currentTimeMillis()
                        dragSample(awayAt(e), e.eventTime, first = true)
                        // Folded: the whole tab is one target, a tap or a swipe in.
                        if (folded) return true
                        main.removeCallbacks(longPress)
                        grip = !onPush(e) && inside(e) < dp(context, GRIP_IN_DP)
                        if (canLift() && !onPush(e)) main.postDelayed(longPress, LONG_PRESS_MS)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (moving) return true
                        if (far(e)) main.removeCallbacks(longPress)
                        // From the grip, any way but toward the edge (that still folds it) moves the bar.
                        if (grip && far(e) && !swipes(e) && canLift()) {
                            liftHere(e)
                            return moving
                        }
                        if (!barDrag && swipes(e)) {
                            mine = true
                            return true
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        main.removeCallbacks(longPress)
                        // Lifted and let go without moving: Chat under the finger isn't opened.
                        if (moving) return true
                    }
                }
                return false
            }

            @SuppressLint("ClickableViewAccessibility")
            override fun onTouchEvent(e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_MOVE -> {
                        if (folded) {
                            // Swiped in from the edge: it comes out.
                            if (-away(e) > slop) unfold()
                            return true
                        }
                        if (moving) {
                            moveBar(e.rawX - downX, e.rawY - downY)
                            return true
                        }
                        if (far(e)) main.removeCallbacks(longPress)
                        if (!mine && swipes(e)) mine = true
                        if (mine) {
                            dragSample(awayAt(e), e.eventTime, first = false)
                            dragBar(away(e) - slop)
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        main.removeCallbacks(longPress)
                        val cancelled = e.actionMasked == MotionEvent.ACTION_CANCEL
                        when {
                            folded -> if (!cancelled && !far(e)) unfold()
                            moving -> dropMove(context, cancelled)
                            mine -> {
                                mine = false
                                dropBar(context, away(e) - slop, cancelled)
                            }
                        }
                    }
                }
                return true
            }
        }.apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            clipChildren = false
            val face = GradientDrawable().apply { cornerRadius = dp(44).toFloat(); setColor(BAR); setStroke(rimPx(context), RIM) }
            barFace = face
            // The dark hairline outside the light rim.
            background = android.graphics.drawable.LayerDrawable(
                arrayOf(GradientDrawable().apply { cornerRadius = dp(44).toFloat(); setColor(0xA6000000.toInt()) }, face),
            ).apply { setLayerInset(1, dp(1), dp(1), dp(1), dp(1)) }
            elevation = dp(12).toFloat()
        }
        fun round(icon: Int, label: Int, size: Int, color: Int, onClick: () -> Unit) = ImageView(context).apply {
            setImageResource(icon)
            val pad = size / 4
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
            contentDescription = context.getString(label)
            setOnClickListener { onClick() }
        }
        chatButton = round(R.drawable.ic_bubble_chat, R.string.talk_action_chat, dp(48), 0x33FFFFFF) { chat?.let { intoChat(context, it) } }
        // The push button: hold for voice, slide toward the screen's inside to the lock for hands-free video, onto
        // Chat's place for hands-free voice.
        val push = FrameLayout(context).apply { clipChildren = false; clipToPadding = false }
        button = ImageView(context).apply {
            setImageResource(R.drawable.ic_bubble_mic)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(15), dp(15), dp(15), dp(15))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(PINK) }
            contentDescription = context.getString(R.string.bubble_talk_hint)
            setOnTouchListener { v, e -> touch(context, v, e) }
        }
        push.addView(button, FrameLayout.LayoutParams(dp(60), dp(60), Gravity.CENTER))
        pushBox = push
        // Hands-free: the push button's place shows a coral "■ Stop" (upright: "■" over "Stop"); a tap stops. No time
        // (2026-11-29, hen: "remove the timer from the stop button"): the pills at the top have it.
        stopWidth = dp(60)
        fun white(res: Int) = ImageView(context).apply {
            setImageResource(res)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(17), dp(17), dp(17), dp(17))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        stopIcon = white(R.drawable.ic_bubble_mic_off)
        stopPill = FrameLayout(context).apply {
            visibility = View.INVISIBLE
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(com.chencohen.ptt.talk.live.BarButtons.STOP_GREY) }
            addView(stopIcon, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            contentDescription = context.getString(R.string.talk_stop_sending)
            setOnClickListener {
                // Stop my sending: my hands-free run ends; a call they are still on goes on (Push comes back, End
                // call beside it).
                locked = false
                endTalk(context, send = true)
                chat?.let { c -> updateHang(context) }
            }
        }
        // Decline, only while a call rings (the bar itself has no ✕).
        closeButton = round(R.drawable.ic_bubble_close, R.string.call_decline, dp(48), Color.RED) { closeOrDecline(context) }.apply { visibility = View.INVISIBLE }
        // End call (their bubble colour, a white handset) after I stop while they are still on the call (2026-11-30,
        // hen: "show also the record button when she is still transmitting"), or Mute (neutral, the speaker crossed
        // out) while they only hold Push to me (2026-11-29, hen): beside Push, smaller, with the bar's own move.
        fun icon(res: Int) = ImageView(context).apply {
            setImageResource(res)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        hangIcon = icon(R.drawable.ic_bubble_call)
        speakerIcon = icon(R.drawable.ic_bubble_speaker)
        // Muted: dark on the white fill.
        muteIcon = icon(R.drawable.ic_bubble_mute).apply { imageTintList = android.content.res.ColorStateList.valueOf(BAR) }
        hangButton = FrameLayout(context).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(PillRings.THEIRS_DEFAULT) }
            contentDescription = context.getString(R.string.talk_end_call)
            visibility = View.INVISIBLE
            addView(hangIcon, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(speakerIcon, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(muteIcon, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            setOnClickListener { if (hangIsUp) endCall(context) else mute(context) }
        }
        // The slide target, in the Chat button's own place while Push is held (2026-11-26, hen: no new target popping
        // up beside the bar): a teal microphone, "Hands-free" (voice until Stop), or, only while someone in the chat
        // can't hear now, the red bell, "Urgent". On the left of Push on the screen in either language (above it,
        // upright): a right thumb doesn't hide it.
        fun target(icon: Int, color: Int, ring: Int, label: Int) = ImageView(context).apply {
            setImageResource(icon)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color); setStroke(dp(2), ring) }
            contentDescription = context.getString(label)
            visibility = View.INVISIBLE
        }
        micHint = target(R.drawable.ic_bubble_mic, 0xFF1F8A75.toInt(), 0xFF7FE6D0.toInt(), R.string.talk_hands_free)
        bellHint = target(R.drawable.ic_bubble_bell, URGENT, 0xFFFFB3A8.toInt(), R.string.talk_urgent)
        sideLabel = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            maxLines = 1
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(7), dp(1), dp(7), dp(1))
            background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(0xC0000000.toInt()) }
            visibility = View.INVISIBLE
        }
        // The grab line, on the side facing the screen's inside (what still shows when the bar is folded): the bar can
        // be swiped toward its edge.
        val grab = View(context).apply { background = GradientDrawable().apply { cornerRadius = dp(2).toFloat(); setColor(0x66FFFFFF) } }
        val corner = Gravity.LEFT or Gravity.TOP
        row.addView(
            grab,
            when (edge) {
                DockEdge.BOTTOM -> FrameLayout.LayoutParams(dp(26), dp(3), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(5) }
                DockEdge.TOP -> FrameLayout.LayoutParams(dp(26), dp(3), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(5) }
                DockEdge.LEFT -> FrameLayout.LayoutParams(dp(3), dp(26), Gravity.RIGHT or Gravity.CENTER_VERTICAL).apply { rightMargin = dp(5) }
                DockEdge.RIGHT -> FrameLayout.LayoutParams(dp(3), dp(26), Gravity.LEFT or Gravity.CENTER_VERTICAL).apply { leftMargin = dp(5) }
            },
        )
        row.addView(chatButton, FrameLayout.LayoutParams(dp(48), dp(48), corner))
        row.addView(micHint, FrameLayout.LayoutParams(dp(48), dp(48), corner))
        row.addView(bellHint, FrameLayout.LayoutParams(dp(48), dp(48), corner))
        row.addView(push, FrameLayout.LayoutParams(dp(60), dp(60), corner))
        row.addView(stopPill, FrameLayout.LayoutParams(dp(60), dp(60), corner))
        row.addView(closeButton, FrameLayout.LayoutParams(dp(48), dp(48), corner))
        row.addView(hangButton, FrameLayout.LayoutParams(dp(48), dp(48), corner))
        // Beside the target (the window's own room around the bar).
        row.addView(sideLabel, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, corner))
        // The lock, on the screen's inside of the push button while it is held (above it at the bottom). Its room is
        // always there (unseen), so the window never changes size and the pill never moves when it shows.
        lockHint = ImageView(context).apply {
            setImageResource(R.drawable.ic_bubble_lock)
            setPadding(dp(9), dp(9), dp(9), dp(9))
            background = GradientDrawable().apply { cornerRadius = dp(21).toFloat(); setColor(BAR); setStroke(rimPx(context), RIM) }
            visibility = View.INVISIBLE
        }
        val hints = FrameLayout(context).apply {
            clipChildren = false
            // Out of the window until Push is held: a window bigger than what it draws blocks taps under it
            // (Android doesn't let a touch through another app's overlay, with its "isn't adapted to the latest
            // Android version" toast; 2026-11-29, hen: "when the floating bar is docked to the side I can't tap on the
            // screen around it at the same height", "also problems when docked to bottom").
            visibility = View.GONE
            addView(lockHint, if (upright) FrameLayout.LayoutParams(dp(58), dp(42), Gravity.CENTER) else FrameLayout.LayoutParams(dp(42), dp(58), Gravity.CENTER))
        }
        hintsRoom = hints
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
            // from the screen's top edge over the status bar.
            when (edge) {
                DockEdge.BOTTOM -> setPadding(dp(8), dp(8), dp(8), bars.bottom + dp(24))
                DockEdge.TOP -> setPadding(dp(8), statusTop + dp(12), dp(8), dp(8))
                DockEdge.LEFT -> setPadding(bars.left + dp(8), 0, dp(8), 0)
                DockEdge.RIGHT -> setPadding(dp(8), 0, bars.right + dp(8), 0)
            }
        }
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
            // The app beneath stays usable: touches outside the pill go to it, and nothing closes on them.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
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
            pillParams = params
            pill = row
            pillStop = 0f
            pillChat = 1f
            pillDecline = 0f
            pillHang = 0f
            pillHangUp = 1f
            hangShown = false
            hangIsUp = true
            pillMuted = 0f
            hangMuted = false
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
            lastActive = System.currentTimeMillis()
            shapePill()
            applySheet()
            // A new Chat button (the bar moved to another edge, or shown again): the chat's face on it again (2026-11-27,
            // hen: "when dragging the bar there is the chat icon instead of the avatar").
            chatFaceOf = null
            showChatFace(context)
            // Touches just beyond the bar (the grip's room, or a folded tab's): they move it, or bring it out.
            holder.setOnTouchListener { _, e -> edgeTouch(context, e) }
            // Only the pill takes touches (folded: the part of it that shows): the room kept for the lock beside it is
            // the app's beneath.
            row.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> if (pill === row) { touchArea = null; touchBar() } }
            // And before every frame: the bar moves by its translation too (arriving, folding, settling after a drag),
            // and not every move ended by asking for its touch area again. A stale area left the bar showing where it
            // took no touches; a tap there went on to the app under it, which Android blocks under an overlay, with
            // its "isn't adapted to the latest Android version" toast (2026-11-29, hen: "i can't interact with the
            // bottom bar"). [touchBar] tells Android only when the area changed.
            holder.viewTreeObserver.addOnPreDrawListener { if (pill === row) touchBar(); true }
            // The keyboard coming up, or an app going full screen, folds the bar (when nothing is going on in it).
            holder.setOnApplyWindowInsetsListener { _, insets ->
                val ime = insets.isVisible(WindowInsets.Type.ime())
                val full = !insets.isVisible(WindowInsets.Type.statusBars())
                if (ime != keyboardUp || full != fullScreen) {
                    Log.i(TAG, "keyboard ${if (ime) "up" else "down"}, ${if (full) "full screen" else "status bar shows"}")
                    val fold = (ime && !keyboardUp) || (full && !fullScreen)
                    keyboardUp = ime
                    fullScreen = full
                    if (fold && pill === row && !folded && FloatDock.folds(0, ime, full, busy(), liveVideo(), ringing != null)) fold()
                }
                insets
            }
            if (from == null) {
                // Slides in from its edge and fades in, untouchable for a moment (OverlayArrival).
                row.post {
                    val off = foldReach() + dp(16)
                    OverlayArrival.arrive(wm, holder, params, row, 0f) { a -> row.alpha = a }
                    row.animate().cancel()
                    val (ax, ay) = awayDir()
                    row.translationX = ax * off
                    row.translationY = ay * off
                    glide(row, 0f, 0f, OverlayArrival.ENTER_MS, android.view.animation.DecelerateInterpolator(1.5f), always = false)
                }
            } else {
                // Dragged here: from where it was let go into its place, in one move.
                row.post {
                    if (pill !== row) return@post
                    val at = IntArray(2).also { row.getLocationOnScreen(it) }
                    row.translationX = from[0] - (at[0] + row.width / 2f)
                    row.translationY = from[1] - (at[1] + row.height / 2f)
                    glide(row, 0f, 0f, 250, android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f), always = false, end = { touchBar() })
                }
            }
            // The videos may rest beside the bar ([anchorTop]).
            holder.post { if (pillWindow === holder) anchorTop(context) }
            Log.i(TAG, "shown at ${dock.save()}")
            main.removeCallbacks(pulse)
            main.post(pulse)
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
        val holder = pillWindow ?: return
        val params = pillParams ?: return
        barLength = length
        if (moving || length <= 0 || fitLocked) return
        val want = length + 2 * dp(context, if (hintsOn) BAR_LABEL_ROOM_DP else BAR_SHADOW_ROOM_DP)
        if (want == barLong) return
        if (dock.edge.upright) {
            val old = if (params.height > 0) params.height else barLong
            params.y += (old - want) / 2
            params.height = want
        } else {
            params.width = want
        }
        barLong = want
        touchArea = null
        runCatching { context.getSystemService(WindowManager::class.java).updateViewLayout(holder, params) }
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
        return FloatDock.foldReach(across.toFloat(), pad.toFloat(), edgeInset.toFloat(), peek.toFloat(), dp(context, PEEK_ABOVE_DP).toFloat())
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
        // Open: the grip takes touches a little past the bar's inside edge too ([edgeTouch]).
        if (!folded) {
            val more = dp(row.context, GRIP_OUT_DP)
            when (dock.edge) {
                DockEdge.LEFT -> r.right += more
                DockEdge.RIGHT -> r.left -= more
                DockEdge.BOTTOM -> r.top -= more
                DockEdge.TOP -> r.bottom += more
            }
        }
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
        if (pill == null || !ask(BarPose.Ask.FOLD)) return
        foldTo(1f)
        Log.i(TAG, "folded into the ${dock.edge.name.lowercase()} edge")
    }

    /** Back out of its edge, the same move the other way. */
    internal fun unfold() {
        if (!ask(BarPose.Ask.UNFOLD)) return
        lastActive = System.currentTimeMillis()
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
        glide(
            row, ax * reach * to, ay * reach * to, 250, android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f),
            frame = { f ->
                barShown = fromShown + (toShown - fromShown) * f
                row.alpha = fromAlpha + (1f - fromAlpha) * f
                shapePill()
            },
            end = { if (pill === row) touchBar() },
        )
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
    internal fun canLift(): Boolean = (!talking || locked) && ringing == null && !folded && pill != null

    /** Held on the bar: it lifts, and follows the finger to another edge ([moveBar], [dropMove]). */
    internal val longPress = Runnable { liftBar() }

    internal fun liftBar() {
        val row = pill ?: return
        val holder = pillWindow ?: return
        val params = pillParams ?: return
        if (!canLift() || moving) return
        moving = true
        lastActive = System.currentTimeMillis()
        row.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        // The window put by its top left where it is now, so it can follow the finger anywhere.
        val at = IntArray(2).also { holder.getLocationOnScreen(it) }
        params.gravity = Gravity.TOP or Gravity.LEFT
        params.x = at[0]
        params.y = at[1]
        moveFrom = at
        runCatching { holder.context.getSystemService(WindowManager::class.java).updateViewLayout(holder, params) }
        row.animate().scaleX(1.06f).scaleY(1.06f).setDuration(120).start()
        guide = DockGuide.show(holder.context)
        guide?.mark(barCentre()?.let { (x, y) -> FloatDock.nearest(x, y, floatScreen(holder.context)) })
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
        val (x, y) = (pill ?: return).let { row ->
            (params.x + row.left + row.width / 2f) to (params.y + row.top + row.height / 2f)
        }
        guide?.mark(FloatDock.nearest(x, y, floatScreen(holder.context)))
    }

    /** Let go: the bar goes to the nearest edge ([FloatDock.nearest]) and stays there next time too. */
    internal fun dropMove(context: Context, cancelled: Boolean) {
        moving = false
        guide?.remove()
        guide = null
        val row = pill ?: return
        val params = pillParams ?: return
        val centre = floatArrayOf(params.x + row.left + row.width / 2f, params.y + row.top + row.height / 2f)
        val to = if (cancelled) dock else FloatDock.nearest(centre[0], centre[1], floatScreen(context))
        dock = to
        savePlaces(context)
        redock(context, centre)
    }

    /** The bar's window again at [dock] (upright or not), gliding from [from] (its centre on the screen) into place. */
    internal fun redock(context: Context, from: FloatArray) {
        val old = pillWindow ?: return
        main.removeCallbacks(pulse)
        main.removeCallbacks(longPress)
        pillMorph?.cancel()
        poseMove?.cancel()
        pillWindow = null
        pill = null
        runCatching { context.getSystemService(WindowManager::class.java).removeView(old) }
        if (!addPill(context.applicationContext, from)) remove()
        else {
            // The bar's window is a new one now, and Android stacks windows of one type in the order they were added:
            // the row's window goes over it again, or the card's pills stay drawn under the card's top level until
            // the row is next made (2026-11-30, hen: "I tried to move the floating bar up when I was in a call and it
            // didn't merge").
            restackTop(context)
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
    internal var edgeFar = false

    /**
     * A finger on the bar's window beside the bar itself: in the grip's room past its inside edge, or past a folded
     * tab or handle ([touchBar] lets those in). A move lifts the bar (folded: a swipe in brings it out); a tap brings a
     * folded bar out.
     */
    internal fun edgeTouch(context: Context, e: MotionEvent): Boolean {
        val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                edgeX = e.rawX
                edgeY = e.rawY
                edgeFar = false
                lastActive = System.currentTimeMillis()
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - edgeX
                val dy = e.rawY - edgeY
                if (moving) {
                    moveBar(dx, dy)
                    return true
                }
                if (kotlin.math.hypot(dx, dy) <= slop) return true
                edgeFar = true
                if (folded) {
                    if (-along(dx, dy, awayDir()) > slop) unfold()
                } else if (canLift()) {
                    liftBar()
                    edgeX = e.rawX
                    edgeY = e.rawY
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val cancelled = e.actionMasked == MotionEvent.ACTION_CANCEL
                when {
                    moving -> dropMove(context, cancelled)
                    folded && !edgeFar && !cancelled -> unfold()
                }
            }
        }
        return true
    }

    /** The screen as the bar and the videos see it. */
    /**
     * The navigation bar and Android's own gesture area together: at the bottom, a touch that starts in the home and
     * back swipe's area goes to the system, not the bar (2026-11-27, hen: "when floating layout on bottom it is hard to
     * drag it or to close it"), so the bar rests above both.
     */
    internal fun navGestureInsets(insets: WindowInsets): android.graphics.Insets = android.graphics.Insets.max(
        insets.getInsets(WindowInsets.Type.navigationBars()),
        android.graphics.Insets.of(0, 0, 0, insets.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom),
    )

    internal fun floatScreen(context: Context): FloatScreen {
        val wm = context.getSystemService(WindowManager::class.java)
        val bounds = wm.currentWindowMetrics.bounds
        val insets = wm.currentWindowMetrics.windowInsets
        val status = maxOf(insets.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top, statusBarHeight(context))
        val nav = navGestureInsets(insets).bottom
        return FloatScreen(bounds.width().toFloat(), bounds.height().toFloat(), (status + dp(context, 2)).toFloat(), nav.toFloat(), dp(context, 12).toFloat())
    }

    /** Where the bar and the videos rest, as last left (kept on the phone). */
    internal fun readPlaces(context: Context) {
        if (placesRead) return
        placesRead = true
        val prefs = context.getSharedPreferences(PLACES, Context.MODE_PRIVATE)
        dock = Dock.parse(prefs.getString("dock", null))
        videoPlace = prefs.getString("videos", null)?.split(':')?.let { p ->
            runCatching { VideoPlace(Lean.valueOf(p[0]), Height.valueOf(p[1]), p[2].toFloat()) }.getOrNull()
        } ?: VideoPlace.DEFAULT
    }

    internal fun savePlaces(context: Context) {
        context.getSharedPreferences(PLACES, Context.MODE_PRIVATE).edit()
            .putString("dock", dock.save())
            .putString("videos", "${videoPlace.lean.name}:${videoPlace.height.name}:${videoPlace.top}")
            .apply()
    }

    /** The bar's resting frame on the screen with the room its lock takes beside it (null: no bar). */
    /**
     * The card holds a video now (2026-11-30, hen's option A of mockups/top-dock/video-card.png; the shared
     * FloatingView.card decides what it holds): docked at the top with the videos resting there, the bar showing.
     * Only the top dock: elsewhere the videos keep their own place.
     */
    internal fun videoCard(): com.chencohen.ptt.talk.live.TopCard? =
        floating.card?.takeIf { it.video != null && dock.edge == DockEdge.TOP && videoPlace.height == Height.TOP && pillWindow != null && !moving }

    /** The key of the cell the card's video is in (theirs or mine), while the card holds one. */
    internal fun videoCardKey(): String? = videoCard()?.video?.let { if (it.mine) LiveLayout.MINE else LiveLayout.THEIRS }

    /** The card's top on the screen (the bar's own top, docked at the top); null when not docked there or not laid out. */
    internal fun cardTop(): Float? {
        if (dock.edge != DockEdge.TOP || moving) return null
        val holder = pillWindow?.takeIf { it.isLaidOut } ?: return null
        val row = pill ?: return null
        val at = IntArray(2).also { holder.getLocationOnScreen(it) }
        return (at[1] + row.top).toFloat()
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
        com.chencohen.ptt.ui.live.LiveHandoff.fromFloating(topOnScreen(), System.currentTimeMillis())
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
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2 * density
            color = TEAL
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(8 * density, 6 * density), 0f)
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        fun mark(dock: Dock?) {
            if (dock == nearest) return
            nearest = dock
            invalidate()
        }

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
            // Where on the side it would rest.
            if (near != null && near.edge.upright) {
                val cy = h * near.along
                val x0 = if (near.edge == DockEdge.LEFT) 8 * d else w - 8 * d - 92 * d
                fill.color = 0x992BB3A3.toInt()
                canvas.drawRoundRect(RectF(x0 + 8 * d, cy - 60 * d, x0 + 84 * d, cy + 60 * d), r, r, fill)
            }
        }

        companion object {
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
    internal fun swipedAway(context: Context) {
        val row = pill ?: return remove()
        if (talking) endTalk(context, send = true)
        // Nothing of its chats until their next push (FloatingStore).
        store.swipedAway()
        chat?.let { QuickReplyWindow.dismissed(it) }
        val ease = android.view.animation.AccelerateInterpolator()
        // All the way past the screen's edge, in one move that nothing stops half way (slideOff).
        slideOff(row, 200, fade = true)
        if (outside == null) topCard?.let { card ->
            val up = restTop + (topMotion.rects.values.maxOfOrNull { it.bottom } ?: 0f) + dp(context, 12) + (topParams?.y ?: 0)
            card.animate().translationY(-up).alpha(0f).setDuration(200).setInterpolator(ease).start()
        }
        Log.i(TAG, "swiped away")
    }

    /** Both pieces slide away (the pill down, the top box up), then go. */
    internal fun dismissNow() {
        val row = pill ?: return remove()
        // The floating chat's row stays while that chat is live.
        if (outside == null) hideTop()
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

    internal fun remove() {
        val window = pillWindow
        val context = window?.context
        // The floating chat's row outlives the bottom pill.
        if (outside == null) removeTop()
        if (window == null || context == null) return
        pillWindow = null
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
        setHere(context, null)
        if (previewOn) preview(context, false)
        previewOn = false
        ringing = null
        chatButton = null
        chatFaceOf = null
        button = null
        closeButton = null
        hangButton = null
        faceViews.clear()
        faceChats = emptyList()
        capsule = null
        pillFaces = 0f
        capsuleAt = 0f
        facesCount = 0
        facesGoal = 0f
        capsuleGoal = 0f
        fitLocked = false
        theirShownChat = null
        hangIcon = null
        muteIcon = null
        speakerIcon = null
        pushBox = null
        stopPill = null
        divider = null
        pillCard = 0f
        cardGoal = 0f
        cardWidth = 0f
        cardWidthGoal = 0f
        cardOn = false
        cardVideo = false
        cardClock = null
        stopIcon = null
        lockHint = null
        bellHint = null
        micHint = null
        sideLabel = null
        barFace = null
        barDrag = false
        sideVoice = false
        urgent = false
        main.removeCallbacks(sideWatch)
        hintsFade?.cancel()
        hintsFade = null
        hintsOn = false
        hintsShown = 0f
        pillMorph?.cancel()
        pillMorph = null
        stopShown = false
        talking = false
        locked = false
        sendingVideo = false
        burstLive = false
        burstVideo = false
        burstSince = 0L
        topPutAway = false
        goingLive = false
        chat = null
        from = null
        runCatching { context.getSystemService(WindowManager::class.java).removeView(window) }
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
