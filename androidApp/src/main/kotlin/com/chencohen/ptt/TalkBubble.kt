package com.chencohen.ptt

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.asAndroidBitmap
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.ui.contacts.LiveKind
import com.chencohen.ptt.ui.contacts.LiveNow
import com.chencohen.ptt.ui.contacts.LivePretend
import com.chencohen.ptt.ui.live.LiveCast
import com.chencohen.ptt.ui.live.LiveGlide
import com.chencohen.ptt.ui.live.LiveGroupLayout
import com.chencohen.ptt.ui.live.LiveItem
import com.chencohen.ptt.ui.live.LiveLayout
import com.chencohen.ptt.ui.live.LivePerson
import com.chencohen.ptt.ui.live.LiveSlot
import com.chencohen.ptt.ui.live.LiveMotion
import com.chencohen.ptt.ui.live.LiveRect
import com.chencohen.ptt.ui.live.PillRings
import androidx.compose.ui.graphics.toArgb
import com.chencohen.ptt.ui.live.Dock
import com.chencohen.ptt.ui.live.DockEdge
import com.chencohen.ptt.ui.live.FloatDock
import com.chencohen.ptt.ui.live.FloatScreen
import com.chencohen.ptt.ui.live.Height
import com.chencohen.ptt.ui.live.Lean
import com.chencohen.ptt.ui.live.ScreenRect
import com.chencohen.ptt.ui.live.VideoPlace
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

/**
 * The floating window (docs/screens/notifications.md, "Floating window"; 2026-11-24, hen picked "A, a small pill at
 * the bottom"): with Settings › Talk › Reply bubble over other apps on and Android's "Display over other apps" allowed,
 * someone talking while the phone is in use (and the app isn't on screen) shows two small floating pieces, and the app
 * beneath stays usable (a touch outside closes nothing):
 *
 * - At the top centre, sliding down from the top edge: their video, 23.6% of the screen's height and as wide as the
 *   picture's own shape (no crop, no bars), rounded with a thin teal outline and "Name · 0:04" inside. While I send
 *   video my own picture shows there (coral outline, "You · LIVE 0:03"), side by side with theirs when both are live,
 *   with "You're both live · Make it a call" under them. Drag moves it, a swipe up puts it away, a tap opens the chat
 *   (the video goes on there without a break).
 * - Voice (2026-11-24, hen, "c, but remove the wave, make the green circle glow as the voice"): no top box; the pill
 *   grows to show the talker's face in a teal ring that glows with their voice (brightness, glow and thickness), their
 *   name and the time. My own voice push the same, with my face and my microphone.
 * - At the bottom, about 24 dp above the navigation bar: one pill, Chat · Push-to-talk · Close. Hold the push button
 *   for voice push-to-talk and let go to send (a quick tap is nothing). Sliding up while holding, to
 *   the camera-and-lock target above the button (2026-11-24, hen: "holding the button transmitting audio, sliding the
 *   button up open hands free video"), switches to hands-free video: the camera (warmed as the finger starts to slide)
 *   sends, my box shows at the top, and the button becomes a coral "■ Stop" until tapped (renewed every 55 s,
 *   as the server ends a floor at 60 s). There is no Voice | Video switch and no hands-free voice any more. A call
 *   ringing turns the pill into Answer and Decline.
 */
object TalkBubble {
    private const val TAG = "TalkBubble"
    private const val SLIDE_MS = 250L
    /** The top box's height: this share of the screen's (hen). */
    private const val TOP_SHARE = 0.236f
    /** How long their item stays after a burst ends, in case the next (voice into video) follows at once. */
    private const val BURST_HOLD_MS = 1_000L
    /** The pill window's fixed width. */
    private const val PILL_WINDOW_DP = 300
    /** Slid up this far while holding: hands-free. */
    private const val LOCK_DP = 56
    /** Held this long on the bar (not on Push): it lifts and can be dragged to another edge. */
    private const val LONG_PRESS_MS = 400L
    /** How long after its chat leaves the app's screen the top row takes its items over in place ([inPlace]). */
    private const val IN_PLACE_MS = 1_500L
    /** How long a press handed to the chat by Chat waits for the chat to take it. */
    private const val PENDING_BACK_MS = 5_000L
    /** Upright on a side edge: Stop is this tall (its icon over the time). */
    private const val STOP_UPRIGHT_DP = 84
    /** The room kept beside the bar for the lock while Push is held. */
    private const val HINTS_DP = 58
    /** Folded into its edge, this much of the bar still shows: a handle at the top or bottom, a tab at the sides. */
    private const val PEEK_DP = 20
    private const val PEEK_SIDE_DP = 24
    /** Over a system bar taller than the peek (three buttons), the handle that shows just above it. */
    private const val PEEK_ABOVE_DP = 8
    /** Folded, the handle or tab takes touches this much further in than it shows. */
    private const val PEEK_TOUCH_DP = 20
    /**
     * The grip (2026-11-27, hen: "make the gripper a little bigger, not visually, just to grip and drag more easily"):
     * a finger this close to the bar's inside edge, or up to [GRIP_OUT_DP] beyond it, moves the bar at once, no hold.
     */
    private const val GRIP_IN_DP = 18
    private const val GRIP_OUT_DP = 18

    // ---- Where the bar rests, and folding (2026-11-27, hen: "drag the floating bar ... along the edges", "auto hide in
    // a smart way", "if docked to the side edges ... hide and be able to return with a gesture") ----
    /** The edge the bar rests on (kept between showings); upright on the left and right edges. */
    private var dock = Dock.DEFAULT
    private var pillParams: WindowManager.LayoutParams? = null
    /** The system bar's room at the bar's edge (the navigation bar at the bottom, the status bar at the top). */
    private var edgeInset = 0
    /** Folded into its edge: only a slim handle or tab shows, and a tap or a swipe in brings it back. */
    private var folded = false
    /** How much of the bar's buttons show (1; 0 while folded): the fold fades them as it slides. */
    private var barShown = 1f
    private var foldMove: android.animation.ValueAnimator? = null
    /** When something last happened on the bar or in its chat (talk, a touch): it folds [FloatDock.QUIET_MS] after. */
    private var lastActive = 0L
    private var keyboardUp = false
    private var fullScreen = false
    /** Lifted by a long press: the bar follows the finger, and the edges it can go to show. */
    private var moving = false
    private var moveFrom = intArrayOf(0, 0)
    private var guide: DockGuide? = null
    /** Where the videos rest, on their own (2026-11-27, hen: "stay at the top in original position"). */
    private var videoPlace = VideoPlace.DEFAULT
    /**
     * The row's window on its way to where the videos rest ([anchorTop]): on the items' own curve, length and frames
     * (2026-11-29, hen: "fix animations"; it was 250 ms on another curve beside their 300 ms), so the window's move
     * and theirs are one move.
     */
    private val topGlide = LiveGlide()
    private var placesRead = false
    private var wasBusy = false

    private val main = Handler(Looper.getMainLooper())

    // The bottom pill (its own window).
    private var pillWindow: LinearLayout? = null
    private var pill: FrameLayout? = null
    /** The pill's frame now: how far its middle is Stop (0: Push) and how far the Chat button is there (0: not). */
    private var pillStop = 0f
    private var pillChat = 1f
    /** How far Decline is there (1 while a call rings, else 0: the bar has no ✕, it is swiped down; 2026-11-26, hen). */
    private var pillDecline = 0f
    /**
     * How far the bar's Hang up / Mute button is there (2026-11-29, hen: "add a hang-up button in the floating bar"; "or
     * mute, use a mute button"), and how far it is Hang up (1, red) rather than Mute (0, neutral): the bar's one move.
     */
    private var pillHang = 0f
    private var pillHangUp = 1f
    /** It belongs in the bar now ([updateHang]), and as Hang up. */
    private var hangShown = false
    private var hangIsUp = true
    /**
     * Mute is a toggle (2026-11-29, hen: "in the floating bar the mute button should be togglable"): how far it shows
     * the chat muted (1: filled white, the speaker crossed out; 0: the plain speaker), and whether it is now.
     */
    private var pillMuted = 0f
    private var hangMuted = false
    private var speakerIcon: ImageView? = null
    private var hangButton: FrameLayout? = null

    // ---- Two (or more) chats talking to me at once (2026-11-29, hen, option 2) ------------------------------------

    /** What the floating view last said for each chat ([showChat]): its title, live, with video, who. */
    private data class Shown(val title: String, val live: Boolean, val video: Boolean, val who: String?)
    private val shownFor = HashMap<String, Shown>()
    /** The chats shown as faces on the bar, in the order they started (two or more), else none. */
    private var faceChats: List<String> = emptyList()
    private val faceViews = LinkedHashMap<String, ImageView>()
    private var capsule: View? = null
    /** How far the bar shows its faces (0: the one chat button, 1: the faces), and the capsule's place (a face index). */
    private var pillFaces = 0f
    private var capsuleAt = 0f
    /** The faces' count and the capsule's goal as last laid out. */
    private var facesCount = 0
    private var capsuleGoal = 0f

    /** The live view now (refactor step 1: who talks to me, in each chat, is the shared code's). */
    private fun view(context: Context): com.chencohen.ptt.talk.live.LiveView = com.chencohen.ptt.liveView(context)

    /** The chosen chat, when two or more are live to me (the store's target: FloatingView.bar); null otherwise. */
    @Suppress("UNUSED_PARAMETER")
    private fun chosenChat(context: Context): String? = floating.bar?.takeIf { it.faces.size >= 2 }?.chat

    // ---- What the floating window shows: the shared FloatingView (refactor step 3) --------------------------------

    /**
     * The floating window's store (shared, FloatingViewTest): from the live view and what is on screen (MessagingState
     * .front), what shows here, the bar's target, and what stays for a reply. Main thread only.
     */
    private val store = com.chencohen.ptt.talk.live.FloatingStore()

    /** What the store said last, and the front it said it for. */
    private var floating = com.chencohen.ptt.talk.live.FloatingView.NONE
    private var frontNow = com.chencohen.ptt.talk.live.Front()
    private var following: kotlinx.coroutines.Job? = null
    private val floatLock = kotlinx.coroutines.sync.Mutex()
    /** The call end last said on the bar ("Dana hung up"), so it is said once. */
    private var hungUpSaid: com.chencohen.ptt.talk.HungUp? = null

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
    private fun refloat(app: TalkApp) {
        app.scope.launch { step(app) }
    }

    private suspend fun step(app: TalkApp): Unit = floatLock.withLock {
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

    private const val HUNG_UP = "hungup:"
    private const val ROW = "row:"

    /** The window as [next] says, from what it showed ([floating]). Main thread. */
    private fun draw(app: TalkApp, next: com.chencohen.ptt.talk.live.FloatingView, front: com.chencohen.ptt.talk.live.Front, titles: Map<String, String>) {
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
    private fun liveNowOf(view: com.chencohen.ptt.talk.live.FloatingView, chat: String, theirName: String): LiveNow {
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

    /**
     * The bar's faces as the chats live to me are now: one per chat when two or more are (the chosen one in the
     * capsule, the others dimmed), else the one chat button. The bar's chat follows the chosen one. Only a change moves
     * the bar, in one move.
     */
    private fun updateFaces(context: Context) {
        val row = pill ?: return
        // In the order they started, each run of renewals one start (the store's TalkTarget): the faces don't swap
        // places; the chosen one is the store's target (FloatingView.bar).
        val faces = floating.bar?.faces.orEmpty()
        val chosen = if (faces.isNotEmpty()) floating.bar?.chat else null
        // The bar talks to the chosen chat.
        if (chosen != null && chosen != chat) {
            val s = shownFor[chosen]
            val app = context.applicationContext
            setHere(app, chosen)
            chat = chosen
            title = s?.title ?: chosen
            if (s?.who != null) from = s.who
            burstLive = s?.live == true
            burstVideo = s?.live == true && s.video
            chatFaceOf = null
            showChatFace(context)
            refreshTop(app)
            Log.i(TAG, "two or more talking: Push talks to $chosen")
        }
        if (faces != faceChats) {
            faceChats = faces
            // A face for each, made once; the gone ones' views stay until the move ends (they fade with it).
            for (c in faces) if (c !in faceViews) faceViews[c] = faceView(context, row, c)
        }
        val goal = chosen?.let { faces.indexOf(it).toFloat() } ?: capsuleGoal
        val count = if (faces.isNotEmpty()) faces.size else facesCount
        val toFaces = if (faces.isNotEmpty()) 1f else 0f
        if (toFaces == facesGoal && goal == capsuleGoal && count == facesCount) return
        // Part of the bar's one move (morphPill), with whatever else changes in it at the same time.
        capsuleGoal = goal
        facesGoal = toFaces
        if (count > facesCount || toFaces > 0f) facesCount = maxOf(count, 1)
        morphPill()
    }

    /** A row cell's chat call time (TalkUiState.callSince): another chat's ([OTHER_CHAT]) or the row's own. */
    private fun callSinceOf(context: Context, key: String): Long? {
        val chat = if (key.startsWith(OTHER_CHAT)) key.removePrefix(OTHER_CHAT) else rowChat() ?: return null
        return messagingState(context).value.talk.callSince[chat]
    }

    /** The chat whose pill is the row's "theirs" now, or still going up. */
    private var theirShownChat: String? = null

    /** Where the faces are going ([morphPill]): shown (1) or not, the capsule's face. */
    private var facesGoal = 0f

    /** The faces' move ended: the faces of chats no longer live go, once the bar is back without them. */
    private fun facesSettled() {
        faceViews.keys.filter { it !in faceChats }.forEach { k -> faceViews.remove(k)?.let { v -> (v.parent as? android.view.ViewGroup)?.removeView(v) } }
        if (faceChats.isEmpty() && pillFaces == 0f) facesCount = 0
    }

    /** [chat]'s face on the bar: its picture (or letter) in a ring of its bubble colour; a tap chooses it, or opens it. */
    private fun faceView(context: Context, row: FrameLayout, chat: String): ImageView {
        fun dp(v: Int) = dp(context, v)
        val title = shownFor[chat]?.title ?: chat
        val state = messagingState(context).value
        val ring = PillRings.ringOf(state.talkSettings, chat, false, chat.takeIf { Group.idOf(it) == null }, emptyList(), lightPage(context))
        val v = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33FFFFFF); setStroke(dp(2), ring) }
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            setImageBitmap(letterFace(context, title))
            contentDescription = title
            alpha = 0f
            setOnClickListener {
                if (this@TalkBubble.chat == chat) intoChat(context, chat)
                else {
                    store.tap(chat)
                    (context.applicationContext as? TalkApp)?.let { refloat(it) }
                }
            }
        }
        // Over the capsule, under the bar's other buttons.
        row.addView(v, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.LEFT or Gravity.TOP))
        if (Group.idOf(chat) == null) (context.applicationContext as? TalkApp)?.let { app ->
            app.scope.launch {
                val id = kotlinx.coroutines.withTimeoutOrNull(1_000) { com.chencohen.ptt.ui.face.Faces.ids(app).first { it.containsKey(chat) } }?.get(chat) ?: return@launch
                val bitmap = runCatching { com.chencohen.ptt.ui.face.Faces.load(app, chat, id) }.getOrNull() ?: return@launch
                main.post { v.setImageBitmap(bitmap.asAndroidBitmap()) }
            }
        }
        return v
    }

    private var hangIcon: ImageView? = null
    private var muteIcon: ImageView? = null
    /** The bar's own face (solid, with its light rim): the voice's ring is drawn on it. */
    private var barFace: GradientDrawable? = null
    /** Under the Chat button's place while Push is held: what sliding onto it does ("Hands-free", "Urgent"). */
    private var sideLabel: TextView? = null
    /** The bar follows a finger swiping it down: where the swipe is, and how fast it last moved (pixels a millisecond). */
    private var barDrag = false
    private var dragLastY = 0f
    private var dragLastAt = 0L
    private var dragSpeed = 0f
    /** The swipe's last moment of touches (time, position toward the edge): its speed as it lets go (FloatDock.swipeSpeed). */
    private val dragSamples = ArrayList<Pair<Long, Float>>()
    /** Sent away ([swipedAway]): nothing else moves the bar on its way out. */
    private var goingAway = false
    private var pillMorph: android.animation.ValueAnimator? = null
    /** The slide targets are there (Push is held): the lock, and the microphone or the bell in Chat's place. */
    private var hintsOn = false
    /** How far the side target has Chat's place, 0 to 1: Chat's face fades out under it and back in after it. */
    private var hintsShown = 0f
    private var hintsFade: android.animation.ValueAnimator? = null
    /** "■ Stop": the Stop pill's width. */
    private var stopWidth = 0
    private var chatButton: ImageView? = null
    private var button: ImageView? = null
    private var closeButton: ImageView? = null
    /** The finger started sliding up: the camera opens, so the video starts fast at the lock. */
    private var warming = false
    private var pushBox: FrameLayout? = null
    /**
     * Stop sending in Push's place while I send hands-free (2026-11-30, hen: in place of Stop and Hang up; no red): grey
     * with a crossed microphone, a tap stops my sending. End call is beside Push after that (BarButtons, [hangButton]).
     */
    private var stopPill: FrameLayout? = null
    private var stopIcon: ImageView? = null

    // ---- Docked at the top: the bar and the voice pills, one card (2026-11-30, hen picked "B: card with two levels")
    // The live voice pills on the card's top level (drawn by the row's own window, over the card), a thin divider, and
    // the bar's buttons on the level below. Idle: the buttons only. Videos rest in their own place under the card.

    /** The card's top level now (pixels, the divider in it) and its goal; its width the pills need, now and its goal. */
    private var pillCard = 0f
    private var cardGoal = 0f
    private var cardWidth = 0f
    private var cardWidthGoal = 0f
    /** The row is on the card's top level now (docked at the top, voice pills only). */
    private var cardOn = false

    /** The card holds a video now (option A): its clock under it, the face pill on its corner. */
    private var cardVideo = false
    private var divider: View? = null
    /** What the bar shows now (ChatLive.bar), decided in [updateHang]. */
    private var barMain = com.chencohen.ptt.talk.live.BarButtons.Main.PUSH
    private var lockHint: ImageView? = null
    /** The lock's room on the screen's inside of the bar: in the window only while the targets show ([showLockHint]). */
    private var hintsRoom: View? = null
    /** The bar's window's length along its edge now (fitted to the bar: [fitBar]). */
    private var barLong = 0
    /** The bar's own length along its edge, last shaped ([shapePill]): [fitBar] fits the window to it. */
    private var barLength = 0
    /** The red bell beside Push while it is held: slid onto it, the push is urgent (2026-11-25, hen). */
    private var bellHint: ImageView? = null
    /**
     * The microphone in the bell's place while everyone can hear (2026-11-26, hen: "the urgent indicator should be only
     * if the user didn't hear; until then it should be a microphone icon, and sliding to it turns into hands-free voice
     * transmission"): slid onto it and let go, the push goes on hands-free, voice, until Stop.
     */
    private var micHint: ImageView? = null
    /** The side target is the bell now (someone can't hear), not the microphone. */
    private var sideBell = false
    /** This press is urgent. */
    private var urgent = false
    /** Slid onto the microphone: this press goes on hands-free, voice, when let go (and until Stop). */
    private var sideVoice = false
    private var downX = 0f
    // The live row at the top (its own window, as wide as the screen; what shows in it never moves or resizes it):
    // one cell for each side, a voice pill or a video box, placed by LiveLayout and moved by LiveMotion.
    private var topWindow: FrameLayout? = null
    private var topCard: FrameLayout? = null
    private var theirCell: LiveCell? = null
    private var myCell: LiveCell? = null
    private val topMotion = LiveMotion()
    /** The cells' resting top in the window: just below the status bar. */
    private var restTop = 0
    /** The language reads right to left: theirs rests at the right. Only the order; the geometry is left to right. */
    private var topRtl = false
    /** Voice pills (2026-11-24, hen: "both voice pushing then side by side pills"): theirs and mine, each in its cell. */
    /** Both hands-free on voice: one pill in their cell (2026-11-29, hen), and how far it is joined, 0 to 1. */
    private var joinedNow = false
    private var joinMerge = 0f
    private var joinAnim: android.animation.ValueAnimator? = null
    private var theirPill: VoicePill? = null
    private var myPill: VoicePill? = null
    private var theirBox: FrameLayout? = null
    private var theirTag: TextView? = null
    private var theirFace: ImageView? = null
    private var theirFaceOf: String? = null
    private var videoSurface: android.view.Surface? = null
    /** Their video through the talk room, while its frames come (LiveTalkVideo): shown instead of the clip's. */
    private var roomRenderer: io.livekit.android.renderer.TextureViewRenderer? = null
    private var roomTrack: io.livekit.android.room.track.VideoTrack? = null
    private var roomLive: com.chencohen.ptt.talk.LiveTalkVideo.Live? = null
    private var myBox: FrameLayout? = null
    private var mySurface: android.view.Surface? = null
    private var myTag: TextView? = null
    private var myFace: ImageView? = null
    private var bothChip: TextView? = null

    /** The call clock under the card's video (option A); placed under the video's cell ([showTop]). */
    private var cardClock: TextView? = null
    private var topHiding = false
    // Several talking at once in a group (2026-11-25, hen): in a group chat's row, a cell for each member live, by their
    // "user.device" (their pictures through the room, else their face; the clip path's one decoder can't show
    // several), placed with mine by LiveGroupLayout; LiveCast keeps the four who spoke last in view, the chip offers
    // the rest.
    private val groupCells = LinkedHashMap<String, GroupCell>()
    private var groupCast = LiveCast()
    private var moreChip: TextView? = null
    /** Who the chip would bring into view. */
    private var moreKey: String? = null
    private var topTouch: TopTouch? = null
    /** Test builds only (TestBubble): the group chat whose pretended members (LivePretend.members) the row shows. */
    private var pretendChat: String? = null

    private var chat: String? = null
    private var title: String = ""
    private var from: String? = null
    /** Their burst plays now; with video. */
    private var burstLive = false
    private var burstVideo = false
    private var burstSince = 0L
    private var burstEndedAt = 0L
    /** Swiped up: the top box stays away until their next burst. */
    private var topPutAway = false
    private var talking = false
    private var talkStarted = 0L
    /** When the finger went down on Push: a quick tap is nothing ([touch]). */
    private var pressedAt = 0L
    /**
     * The bar draws my push as hands-free (Stop shown). Only a drawing of it: my push's run, hands-free and its renewals
     * are the shared store's (PushRuns, refactor step 2), told by [lockPush] and [stopPush]; [followRun] keeps this in
     * step with it.
     */
    private var locked = false
    /** When the bar last began drawing a press of mine (its own, or the chat's taken over): the store's grace. */
    private var drawnSince = 0L
    /** The application (the store's state, the joined pill's clock). */
    private var app: Context? = null
    /** Slid up to the lock: between the voice burst's end and the video one's start, the pill is already the box. */
    private var goingLive = false
    /** When this run of mine began (voice, then video): one time that keeps counting. */
    private var runStarted = 0L
    private var lockSince = 0L
    private var downY = 0f
    private var sendingVideo = false
    private var previewOn = false
    private var ringing: com.chencohen.ptt.calls.CallUi? = null
    /** The last picture's shape and turn, kept when the burst ends (no sideways frame as it goes). */
    private var lastShown: com.chencohen.ptt.talk.AndroidTalkVideoOut.Shown? = null
    /**
     * What a chat drawn elsewhere says is live (the floating chat, 2026-11-25, hen: "the video and pills should appear
     * from the top of the screen, not in the chat floating window"): shown in the row with the window's own.
     */
    private var outside: LiveNow? = null
    private var outsideChat: String? = null
    /** Test builds only (TestBubble): their picture's shape as if they had said it. */
    internal var pretendShape: Float? = null

    /**
     * The live row's bottom edge on the screen while it shows, else 0 (the floating chat keeps below it): a Compose
     * state, read there.
     */
    val topRoom = androidx.compose.runtime.mutableIntStateOf(0)

    /** The floating window is on screen now. */
    val showing: Boolean get() = pillWindow != null

    /** Test builds only (TestBubble): [chat]'s pretended members (LivePretend.members) show in the row, or no more. */
    internal fun pretendMembers(context: Context, chat: String) = main.post {
        val app = context.applicationContext
        pretendChat = if (LivePretend.members.value.isEmpty()) null else chat
        if (pretendChat != null && !Settings.canDrawOverlays(app)) return@post
        refreshTop(app)
    }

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
    private fun showChat(context: Context, chat: String, title: String, live: Boolean, video: Boolean = false, who: String? = null) = run {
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
        if (this.chat != chat) setHere(app, chat)
        this.chat = chat
        this.title = title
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

    private var burstOverApp: Context? = null

    /** Their burst in [chat] ended while its chat was in front: the row's live state ends, nothing new shows. */
    private fun burstEnded(context: Context, chat: String) {
        if (this.chat != chat || !burstLive) return
        burstOverApp = context.applicationContext
        main.removeCallbacks(burstOver)
        main.postDelayed(burstOver, BURST_HOLD_MS)
    }

    /** Their burst ended and no other followed within [BURST_HOLD_MS]: now it goes. */
    private val burstOver = Runnable {
        val app = burstOverApp ?: return@Runnable
        burstLive = false
        burstVideo = false
        burstEndedAt = System.currentTimeMillis()
        refreshTop(app)
        showMode(app)
    }

    /**
     * [chat], drawn elsewhere (the floating chat), says what is live in it ([now]; null or nothing live: no more): the
     * row at the top shows it, alone or with the window's own, without the bottom pill.
     */
    private fun liveRow(context: Context, chat: String, now: LiveNow?) {
        val app = context.applicationContext
        val live = now?.takeIf { it.theirs != LiveKind.None || it.mine != LiveKind.None }
        if (live == null && (outside == null || outsideChat != chat)) return
        if (live != null && !Settings.canDrawOverlays(app)) return
        // Their next burst: the row comes back even if it was put away.
        if (live != null && live.theirs != LiveKind.None && outside?.theirs.let { it == null || it == LiveKind.None }) topPutAway = false
        outside = live
        outsideChat = if (live != null) chat else null
        refreshTop(app)
    }

    /** Test builds only (TestBubble, DebugTriggers): the floating window as if the view said [chat] is live or not. */
    internal fun pretendShow(context: Context, chat: String, live: Boolean, video: Boolean) = main.post {
        pretending = true
        showChat(context.applicationContext, chat, chat, live, video, who = chat)
    }

    /** Test builds only: the row as if the floating chat said [now] is live in [chat]. */
    internal fun pretendRow(context: Context, chat: String, now: LiveNow) = main.post {
        pretending = true
        liveRow(context.applicationContext, chat, now)
    }

    /** Pretended (test builds): the floating view leaves it be until it goes. */
    private var pretending = false

    /**
     * The video box's height: 23.6% of the screen's height as the app's own screens count it (the chat's boxes use the
     * same), so the two are the same size (2026-11-25, hen: the floating one looked taller).
     */
    private fun topHeight(context: Context): Int =
        (context.resources.configuration.screenHeightDp * TOP_SHARE * context.resources.displayMetrics.density).toInt()

    @SuppressLint("InternalInsetResource", "DiscouragedApi")
    private fun statusBarHeight(context: Context): Int {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else dp(context, 24)
    }

    private fun dp(context: Context, v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()

    // ---- The bottom pill ----------------------------------------------------------------------------------------

    // Left, not start: the pill's buttons are put by their left edge whatever the language ([shapePill]).
    /**
     * The bar's window at [dock]. [from]: the bar was just dragged here, its centre was there on the screen (it glides
     * from there into its new place instead of sliding in from the edge).
     */
    @SuppressLint("ClickableViewAccessibility", "RtlHardcoded")
    private fun addPill(context: Context, from: FloatArray? = null): Boolean {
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
            folded = false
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
                    row.animate().translationX(0f).translationY(0f).setDuration(OverlayArrival.ENTER_MS)
                        .setInterpolator(android.view.animation.DecelerateInterpolator(1.5f)).start()
                }
            } else {
                // Dragged here: from where it was let go into its place, in one move.
                row.post {
                    if (pill !== row) return@post
                    val at = IntArray(2).also { row.getLocationOnScreen(it) }
                    row.translationX = from[0] - (at[0] + row.width / 2f)
                    row.translationY = from[1] - (at[1] + row.height / 2f)
                    row.animate().translationX(0f).translationY(0f).setDuration(250)
                        .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f))
                        .withEndAction { touchBar() }.start()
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

    /** A camera preview's TextureView: [surface] is told its Surface (null when it goes). */
    private fun ownTexture(context: Context, surface: (android.view.Surface?) -> Unit) = android.view.TextureView(context).apply {
        surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
            private var mine: android.view.Surface? = null
            override fun onSurfaceTextureAvailable(texture: android.graphics.SurfaceTexture, width: Int, height: Int) {
                texture.setDefaultBufferSize(com.chencohen.ptt.talk.AndroidTalkVideoCapture.WIDTH, com.chencohen.ptt.talk.AndroidTalkVideoCapture.HEIGHT)
                mine = android.view.Surface(texture).also(surface)
                main.post { pickPreview() }
            }

            override fun onSurfaceTextureSizeChanged(texture: android.graphics.SurfaceTexture, width: Int, height: Int) {}
            override fun onSurfaceTextureDestroyed(texture: android.graphics.SurfaceTexture): Boolean {
                val gone = mine ?: return true
                mine = null
                surface(null)
                val capture = com.chencohen.ptt.talkVideoCapture ?: run { gone.release(); return true }
                capture.clearPreview(gone) {
                    gone.release()
                    texture.release()
                }
                return false
            }

            override fun onSurfaceTextureUpdated(texture: android.graphics.SurfaceTexture) {}
        }
    }

    private fun cameraAllowed(context: Context) =
        context.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** The push button's icon, and the camera kept open while warming or sending video. */
    private fun showMode(context: Context) {
        // Not while locked: between the lock and the video's own push the button keeps its check, which Stop grows out
        // of (2026-11-29, hen: "fix animations"; the check had snapped to the microphone one frame before the move).
        if (!talking && ringing == null && !locked) {
            button?.setImageResource(R.drawable.ic_bubble_mic)
            button?.contentDescription = context.getString(R.string.bubble_talk_hint)
        }
        val wantCamera = (warming || sendingVideo) && ringing == null
        if (wantCamera && !previewOn) preview(context, true) else if (!wantCamera && previewOn) preview(context, false)
        pickPreview()
        showChatFace(context)
    }

    /** My press, handed to [chat]'s screen by a tap on Chat [at], until that screen takes it ([handBack]). */
    private class PendingBack(val chat: String, val video: Boolean, val urgent: Boolean, val at: Long)
    private var pendingBack: PendingBack? = null

    /** The chat whose face [chatButton] shows. */
    private var chatFaceOf: String? = null

    /**
     * Chat's button is the other person's face (2026-11-27, hen: "replace the chat icon with the recipient avatar"):
     * their picture, else the first letter of the chat's name on the button's circle (a group's always).
     */
    private fun showChatFace(context: Context) {
        val button = chatButton ?: return
        val chat = chat ?: return
        val key = "$chat|$title"
        if (chatFaceOf == key) return
        chatFaceOf = key
        button.setPadding(0, 0, 0, 0)
        button.scaleType = ImageView.ScaleType.CENTER_CROP
        button.clipToOutline = true
        button.setImageBitmap(letterFace(context, title))
        if (com.chencohen.ptt.messaging.Group.idOf(chat) != null) return
        val app = context.applicationContext as? TalkApp ?: return
        app.scope.launch {
            val id = kotlinx.coroutines.withTimeoutOrNull(1_000) { com.chencohen.ptt.ui.face.Faces.ids(app).first { it.containsKey(chat) } }?.get(chat) ?: return@launch
            val bitmap = runCatching { com.chencohen.ptt.ui.face.Faces.load(app, chat, id) }.getOrNull() ?: return@launch
            main.post { if (chatButton === button && chatFaceOf == key) button.setImageBitmap(bitmap.asAndroidBitmap()) }
        }
    }

    /** The first letter of [name], white on the button's circle. */
    private fun letterFace(context: Context, name: String): android.graphics.Bitmap {
        val size = dp(context, 48)
        val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val letter = name.trim().takeIf { it.isNotEmpty() }?.let { String(Character.toChars(it.codePointAt(0))).uppercase() } ?: "?"
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size * 0.42f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val canvas = Canvas(bitmap)
        canvas.drawText(letter, size / 2f, size / 2f - (paint.descent() + paint.ascent()) / 2, paint)
        return bitmap
    }

    /**
     * The camera draws into my box at the top while I send video; while the talk room reads the camera, my box shows
     * the room's own track instead (the camera has no separate preview output then).
     */
    private fun pickPreview() {
        val local = com.chencohen.ptt.talk.LiveTalkVideo.local.value
        val box = myBox
        if ((sendingVideo || goingLive || outside?.mine == LiveKind.Video) && local != null && box != null) {
            if (myRoomTrack !== local) {
                dropMyRoomVideo()
                val r = io.livekit.android.renderer.TextureViewRenderer(box.context)
                if (com.chencohen.ptt.talk.LiveTalkVideo.initRenderer(r)) {
                    r.setScalingType(livekit.org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                    r.setMirror(true)
                    box.addView(r, 1, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                    local.addRenderer(r)
                    myRoomRenderer = r
                    myRoomTrack = local
                    thaw(box)
                }
            }
        } else if (myRoomTrack != null) {
            // The room let my camera go: my box keeps its last picture while it is still there.
            freezeMine()
            dropMyRoomVideo()
        }
        // My face until my camera's picture really comes through the room (2026-11-25: a black box while waiting for
        // the floor), as theirs has their face until their first picture.
        myFace?.visibility = if (local != null && !com.chencohen.ptt.talk.LiveTalkVideo.localPicture.value && box?.findViewWithTag<View>("frozen") == null) View.VISIBLE else View.GONE
        val capture = com.chencohen.ptt.talkVideoCapture ?: return
        val mine = mySurface ?: return
        if (sendingVideo || outside?.mine == LiveKind.Video) capture.setPreview(mine) else capture.clearPreview(mine) {}
    }

    private var myRoomRenderer: io.livekit.android.renderer.TextureViewRenderer? = null
    private var myRoomTrack: io.livekit.android.room.track.VideoTrack? = null

    private fun dropMyRoomVideo() {
        val r = myRoomRenderer ?: return
        myRoomTrack?.removeRenderer(r)
        (r.parent as? android.view.ViewGroup)?.removeView(r)
        r.release()
        myRoomRenderer = null
        myRoomTrack = null
    }

    /** Asks Talk's service to keep the camera open for the window's preview ([on]) or let it go. */
    private fun preview(context: Context, on: Boolean) {
        val chat = chat ?: return
        previewOn = on
        runCatching {
            context.startForegroundService(
                Intent(context, TalkReadyService::class.java).setAction(TalkReadyService.ACTION_PREVIEW)
                    .putExtra(TalkReadyService.EXTRA_CHAT, chat).putExtra(TalkReadyService.EXTRA_VIDEO, on),
            )
        }.onFailure { Log.w(TAG, "no camera preview", it) }
    }

    private fun touch(context: Context, v: View, e: MotionEvent): Boolean {
        // Ringing: the button answers.
        ringing?.let {
            if (e.actionMasked == MotionEvent.ACTION_UP) answer(context)
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                barDrag = false
                lastActive = System.currentTimeMillis()
                // Folded: Push isn't there to press; the bar comes out first.
                if (folded) {
                    unfold()
                    return true
                }
                dragSample(awayAt(e), e.eventTime, first = true)
                if (talking) {
                    // A tap (or the lock) started it; this one sends.
                    locked = false
                    endTalk(context, send = true)
                } else {
                    locked = false
                    main.removeCallbacks(coolCamera)
                    // Get camera ready while talking (on by default): the camera opens now, unseen.
                    warming = messagingState(context).value.talkSettings.cameraReady && cameraAllowed(context)
                    downY = e.rawY
                    downX = e.rawX
                    urgent = false
                    sideVoice = false
                    goingLive = false
                    pressedAt = System.currentTimeMillis()
                    startTalk(context, video = false)
                    runStarted = talkStarted
                    showLockHint(true)
                }
                v.isPressed = true
            }
            MotionEvent.ACTION_MOVE -> {
                if (folded) return true
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                // Toward the screen's inside (up at the bottom, left at the right edge): toward the lock.
                val up = along(dx, dy, inwardDir())
                // Toward Chat's place, in either language (left, or up when upright): toward the side target.
                val side = along(dx, dy, sideDir())
                // Toward the bar's edge: the bar is being swiped, though the finger started on Push. What was said so
                // far goes (a press shorter than a hold is nothing said); the microphone is off from here.
                val down = -up
                if (!barDrag && talking && !locked && !urgent && !sideVoice && down > dp(context, 16) && down > kotlin.math.abs(side)) {
                    barDrag = true
                    v.isPressed = false
                    showLockHint(false)
                    // A press shorter than a hold is nothing said: the store's tap rule (PushRuns).
                    endTalk(context, send = true)
                }
                if (barDrag) {
                    dragSample(awayAt(e), e.eventTime, first = false)
                    dragBar(down - dp(context, 16))
                    return true
                }
                // Slid left onto the side target. The bell (someone can't hear now): this push is urgent from here.
                // The microphone (everyone hears): it goes on hands-free, voice, once let go.
                if (talking && !locked && !urgent && !sideVoice && side > dp(context, URGENT_DP - 8)) {
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    if (sideBell) {
                        urgent = true
                        markUrgent(context)
                        showUrgent(context)
                    } else sideVoice = true
                    // Taken: the target swells a little.
                    (if (sideBell) bellHint else micHint)?.animate()?.scaleX(1.15f)?.scaleY(1.15f)?.setDuration(120)?.start()
                }
                // Starting to slide up: the camera opens now, so the video starts fast at the lock.
                if (talking && !locked && !warming && !urgent && !sideVoice && up > side && up > dp(context, 16) && cameraAllowed(context)) {
                    warming = true
                    showMode(context)
                }
                // At the lock: hands-free video until Stop. The voice so far goes as it is; the video burst follows.
                // Not when heading for the side target, or on it already: the same push goes on (2026-11-26, hen).
                if (talking && !locked && !urgent && !sideVoice && up > side && up > dp(context, LOCK_DP)) {
                    if (!cameraAllowed(context)) {
                        chat?.let { askCamera(context, it) }
                        return true
                    }
                    locked = true
                    lockSince = System.currentTimeMillis()
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                    showLockHint(false)
                    showLocked(true)
                    // The voice so far goes as it is and the video burst follows, one run (the store's: it renews it).
                    sendingVideo = messagingState(context).value.call == null
                    goingLive = false
                    com.chencohen.ptt.lockPush(context, com.chencohen.ptt.talk.live.LockKind.VIDEO)
                    showMode(context)
                    refreshTop(context)
                    Log.i(TAG, "hands-free video")
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (folded) return true
                if (barDrag) {
                    barDrag = false
                    dropBar(context, -along(e.rawX - downX, e.rawY - downY, inwardDir()) - dp(context, 16), e.actionMasked == MotionEvent.ACTION_CANCEL)
                    return true
                }
                v.isPressed = false
                showLockHint(false)
                // Let go 2 s after the finger lifts without the slide up: a quick press again reuses it.
                if (warming && !locked) {
                    main.removeCallbacks(coolCamera)
                    main.postDelayed(coolCamera, 2_000)
                }
                // Let go on the side target: hands-free voice until Stop (2026-11-26, hen), urgent when it was the bell.
                if (talking && !locked && (urgent || sideVoice)) {
                    locked = true
                    lockSince = System.currentTimeMillis()
                    showLocked(true)
                    com.chencohen.ptt.lockPush(context, if (urgent) com.chencohen.ptt.talk.live.LockKind.URGENT else com.chencohen.ptt.talk.live.LockKind.VOICE)
                    refreshTop(context)
                    Log.i(TAG, if (urgent) "urgent lock: hands-free voice until Stop" else "voice lock: hands-free voice until Stop")
                }
                // Held: letting go sends. A quick tap is nothing (2026-11-29, hen: "tap shouldn't do anything"): the
                // store decides (PushRuns: let go unsent, nothing kept).
                else if (talking && !locked) {
                    endTalk(context, send = true)
                }
            }
        }
        return true
    }

    /** The push button red with a bell while my push is urgent; Pink again after. */
    private fun showUrgent(context: Context) {
        (button?.background as? GradientDrawable)?.setColor(if (urgent) URGENT else PINK)
        if (urgent) button?.setImageResource(R.drawable.ic_bubble_bell)
        refreshTop(context)
    }

    /** The lock on the screen's inside of the push button while it is held (above it at the bottom). */
    private fun showLockHint(on: Boolean) {
        val lock = lockHint ?: return
        val push = pushBox ?: return
        val upright = dock.edge.upright
        if (on) {
            // Level with the push button, wherever it sits in the pill.
            val holder = pillWindow ?: return
            hintsOn = true
            // The label's room at the bar's ends, while it shows.
            fitBar(holder.context)
            hintsRoom?.visibility = View.VISIBLE
            lock.animate().cancel()
            sideLabel?.animate()?.cancel()
            val at = IntArray(2).also { push.getLocationInWindow(it) }
            if (upright) {
                lock.translationX = 0f
                lock.translationY = (at[1] + push.height / 2 - holder.height / 2).toFloat()
            } else {
                lock.translationX = (at[0] + push.width / 2 - holder.width / 2).toFloat()
                lock.translationY = 0f
            }
            lock.alpha = 0f
            lock.visibility = View.VISIBLE
            lock.animate().alpha(1f).setDuration(150).start()
            // The slide target, in Chat's place: the bell only while someone can't hear now. Chat gives way to it in the
            // same 150 ms.
            sideBell = someoneCantHear(push.context)
            val chatX = chatButton?.translationX ?: 0f
            val chatY = chatButton?.translationY ?: 0f
            listOf(micHint to !sideBell, bellHint to sideBell).forEach { (hint, shown) ->
                hint ?: return@forEach
                hint.animate().cancel()
                hint.translationX = chatX
                hint.translationY = chatY
                hint.scaleX = 1f
                hint.scaleY = 1f
                hint.alpha = 0f
                hint.visibility = View.VISIBLE
                if (shown) hint.animate().alpha(1f).setDuration(150).start()
            }
            fadeHints(1f, 150, null)
            sideLabel?.let { label ->
                label.setText(if (sideBell) R.string.talk_urgent else R.string.talk_hands_free)
                label.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
                val c = push.context
                if (upright) {
                    // Above the target, centred on the bar.
                    label.translationX = (dp(c, BAR_DP) - label.measuredWidth) / 2f
                    label.translationY = chatY - label.measuredHeight - dp(c, 6)
                } else {
                    // Centred under the target, 9 dp below it (above it when the bar is at the top).
                    label.translationX = chatX + dp(c, 24) - label.measuredWidth / 2f
                    label.translationY = if (dock.edge == DockEdge.TOP) chatY - label.measuredHeight - dp(c, 9)
                    else (dp(c, BAR_DP) + dp(c, 48)) / 2f + dp(c, 9)
                }
                label.alpha = 0f
                label.visibility = View.VISIBLE
                label.animate().alpha(1f).setDuration(150).start()
            }
            main.removeCallbacks(sideWatch)
            main.postDelayed(sideWatch, 300)
        } else if (hintsOn) {
            // They go as they came, faded, and Chat's face comes back under the target, in the 300 ms and curve of the
            // bar's own move ([morphPill]): at a lock, the targets going and Push growing into Stop are one move
            // (2026-11-29, hen: "fix animations"; they had vanished in one frame).
            hintsOn = false
            val ease = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
            listOf(lock, micHint, bellHint, sideLabel).forEach { v ->
                v ?: return@forEach
                v.animate().cancel()
                v.animate().alpha(0f).setDuration(300).setInterpolator(ease).withEndAction { if (!hintsOn) v.visibility = View.INVISIBLE }.start()
            }
            fadeHints(0f, 300, ease)
            main.removeCallbacks(sideWatch)
            main.postDelayed({
                if (hintsOn) return@postDelayed
                hintsRoom?.visibility = View.GONE
                // Faded out: the window back to the bar and its shadow.
                pillWindow?.let { fitBar(it.context) }
            }, 320)
        }
    }

    /** Chat's face gives its place to the side target ([to] 1) or takes it back (0), in [ms]. */
    private fun fadeHints(to: Float, ms: Long, ease: android.animation.TimeInterpolator?) {
        hintsFade?.cancel()
        hintsFade = android.animation.ValueAnimator.ofFloat(hintsShown, to).apply {
            duration = ms
            if (ease != null) interpolator = ease
            addUpdateListener {
                hintsShown = it.animatedValue as Float
                chatButton?.alpha = pillChat * barShown * (1f - hintsShown)
            }
            start()
        }
    }

    /**
     * Someone in this chat can't hear a push now (ChatLive.cantHear, as the chat's own side target and chips): this push
     * was saved there, or, told nothing, their phone says Do Not Disturb, silent, a call, or a mute of my pushes.
     */
    private fun someoneCantHear(context: Context): Boolean = chat?.let { view(context).chat(it).cantHear.isNotEmpty() } == true

    /**
     * While Push is held: the side target follows who can hear, the microphone and the bell changing places in one
     * move (a cross-fade, 220 ms). Once slid onto it, it stays what it was.
     */
    private val sideWatch = object : Runnable {
        override fun run() {
            val lock = lockHint ?: return
            if (!hintsOn || pillWindow == null) return
            val bell = someoneCantHear(lock.context)
            if (bell != sideBell && !urgent && !sideVoice) {
                sideBell = bell
                micHint?.animate()?.alpha(if (bell) 0f else 1f)?.setDuration(220)?.start()
                bellHint?.animate()?.alpha(if (bell) 1f else 0f)?.setDuration(220)?.start()
                sideLabel?.let { label ->
                    val middle = label.translationX + label.width / 2f
                    label.setText(if (bell) R.string.talk_urgent else R.string.talk_hands_free)
                    label.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
                    label.translationX = middle - label.measuredWidth / 2f
                }
            }
            main.postDelayed(this, 300)
        }
    }

    /** Hands-free: the push button's place is "■ Stop". */
    private fun showLocked(on: Boolean) {
        stopShown = on
        updateStop()
        morphPill()
    }

    private var stopShown = false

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
    private fun fitBar(context: Context, length: Int = barLength) {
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

    private fun shapePill() {
        val row = pill ?: return
        val context = row.context
        val upright = dock.edge.upright
        val pad = dp(context, 8)
        val gap = dp(context, 12)
        val side = dp(context, 48)
        val bar = dp(context, BAR_DP)
        val stopLength = dp(context, 60)
        val middle = dp(context, 60) + (stopLength - dp(context, 60)) * pillStop
        // The faces when several chats talk to me: one per chat, 6 dp apart, where the one chat button was.
        val faceGap = dp(context, 6)
        val faces = (side + faceGap) * (facesCount - 1).coerceAtLeast(0) * pillFaces * pillChat
        val chat = (side + gap) * pillChat + faces
        // Docked at the top with voice pills on the card: the card's top level above the buttons, as wide as they need.
        val card = if (dock.edge == DockEdge.TOP) pillCard else 0f
        val length = maxOf(barLength(context, pillStop, pillChat, pillDecline, pillHang, pillFaces), if (dock.edge == DockEdge.TOP) (cardWidth.toInt() / 2) * 2 else 0)
        fitBar(context, length)
        val lp = row.layoutParams
        val (w, h) = if (upright) bar to length else length to (bar + card.toInt())
        if (lp.width != w || lp.height != h) {
            lp.width = w
            lp.height = h
            row.layoutParams = lp
        }
        // [at] along the bar (left to right, or top to bottom upright), centred across it.
        fun put(v: View, at: Float, across: Int) {
            if (upright) {
                v.translationX = (bar - across) / 2f
                v.translationY = at
            } else {
                v.translationX = at + (length - barLength(context, pillStop, pillChat, pillDecline, pillHang, pillFaces)) / 2f
                v.translationY = card + (bar - across) / 2f
            }
        }
        // The card's divider between its two levels.
        val line = divider ?: View(context).apply {
            setBackgroundColor(CARD_DIVIDER)
            row.addView(this, FrameLayout.LayoutParams(1, maxOf(1, dp(context, 1) / 2), Gravity.LEFT or Gravity.TOP))
        }.also { divider = it }
        if (card > 0.5f) {
            val lineLp = line.layoutParams
            val lineW = (length - 2 * dp(context, 16)).coerceAtLeast(1)
            if (lineLp.width != lineW) {
                lineLp.width = lineW
                line.layoutParams = lineLp
            }
            line.translationX = dp(context, 16).toFloat()
            line.translationY = card - line.height
            line.alpha = (card / maxOf(cardGoal, card)).coerceIn(0f, 1f) * barShown
            line.visibility = View.VISIBLE
        } else line.visibility = View.INVISIBLE
        val centre = pad + chat + middle / 2
        chatButton?.let {
            put(it, pad.toFloat(), side)
            // While Push is held the slide target has its place ([showLockHint]). The faces take its place.
            it.alpha = pillChat * barShown * (1f - hintsShown) * (1f - pillFaces)
            it.visibility = if (pillChat > 0f && pillFaces < 1f) View.VISIBLE else View.INVISIBLE
        }
        // The capsule behind the chosen face, sliding to another on a tap (one move); the others dimmed.
        val cap = capsule ?: View(context).apply {
            background = GradientDrawable().apply { cornerRadius = dp(context, 28).toFloat(); setColor(CAPSULE) }
            row.addView(this, 0, FrameLayout.LayoutParams(dp(context, 56), dp(context, 56), Gravity.LEFT or Gravity.TOP))
        }.also { capsule = it }
        put(cap, pad - dp(context, 4) + (side + faceGap) * capsuleAt, dp(context, 56))
        cap.alpha = pillFaces * pillChat * barShown * (1f - hintsShown)
        cap.visibility = if (pillFaces > 0f) View.VISIBLE else View.INVISIBLE
        val order = faceChats.ifEmpty { faceViews.keys.toList() }
        faceViews.forEach { (c, v) ->
            val i = order.indexOf(c).coerceAtLeast(0)
            put(v, pad + (side + faceGap) * i * pillFaces, side)
            val chosen = c == this.chat
            v.alpha = pillFaces * pillChat * barShown * (1f - hintsShown) * (if (chosen) 1f else FACE_DIM) * (if (c in faceChats) 1f else pillFaces)
            v.visibility = if (pillFaces > 0f) View.VISIBLE else View.INVISIBLE
        }
        // Stop comes in over the button it grows out of, over the whole of the move: the button stays whole under
        // it until Stop is all there, so the red is never thinner on the way (2026-11-29, hen: "fix animations"; the
        // two had cross-faded in the move's first third, each half gone at its middle: the button went dark for a
        // moment and Stop was there before its shape had grown).
        pushBox?.let {
            put(it, centre - dp(context, 30), dp(context, 60))
            it.alpha = barShown
            it.visibility = if (pillStop < 1f) View.VISIBLE else View.INVISIBLE
        }
        stopPill?.let {
            put(it, centre - stopLength / 2f, dp(context, 60))
            it.alpha = pillStop * barShown
            it.visibility = if (pillStop > 0f) View.VISIBLE else View.INVISIBLE
        }
        closeButton?.let {
            put(it, (length - pad - side).toFloat(), side)
            it.alpha = pillDecline * barShown
            it.visibility = if (pillDecline > 0f) View.VISIBLE else View.INVISIBLE
        }
        // Right after Push (under it, upright), as far in as the bar has grown for it; End call and Mute cross-fade.
        hangButton?.let {
            put(it, pad + chat + middle + gap * pillHang, side)
            it.alpha = pillHang * barShown
            it.visibility = if (pillHang > 0f) View.VISIBLE else View.INVISIBLE
            val mute = androidx.core.graphics.ColorUtils.blendARGB(MUTE_FILL, MUTED_FILL, pillMuted)
            (it.background as? GradientDrawable)?.setColor(androidx.core.graphics.ColorUtils.blendARGB(mute, theirPill?.ringColor ?: PillRings.THEIRS_DEFAULT, pillHangUp))
            hangIcon?.alpha = pillHangUp
            speakerIcon?.alpha = (1f - pillHangUp) * (1f - pillMuted)
            muteIcon?.alpha = (1f - pillHangUp) * pillMuted
        }
    }

    // ---- Directions: everything about the bar's gestures is counted from its edge, not from the screen's bottom ----

    /** [dx], [dy] along the unit [dir]. */
    private fun along(dx: Float, dy: Float, dir: Pair<Float, Float>) = dx * dir.first + dy * dir.second

    /** Toward the bar's edge (down at the bottom, left at the left edge): folding, and sending it away. */
    private fun awayDir(): Pair<Float, Float> = when (dock.edge) {
        DockEdge.BOTTOM -> 0f to 1f
        DockEdge.TOP -> 0f to -1f
        DockEdge.LEFT -> -1f to 0f
        DockEdge.RIGHT -> 1f to 0f
    }

    /** Toward the screen's inside: the lock (hands-free video) is that way from Push. */
    private fun inwardDir(): Pair<Float, Float> = awayDir().let { (x, y) -> -x to -y }

    /** Along the bar: from Push toward Chat's place (the side target): left, or up when upright. */
    private fun sideDir(): Pair<Float, Float> = if (dock.edge.upright) 0f to -1f else -1f to 0f

    private fun acrossDir(): Pair<Float, Float> = if (dock.edge.upright) 0f to 1f else 1f to 0f

    /** Where a finger is, counted toward the bar's edge (for how fast it goes that way). */
    private fun awayAt(e: MotionEvent): Float = along(e.rawX, e.rawY, awayDir())

    /** How far the bar goes into its edge to fold: all of it but [PEEK_DP] (a tab of [PEEK_SIDE_DP] at the sides). */
    private fun foldReach(): Float {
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
    private var touchArea: android.graphics.Rect? = null
    private var touchAreaOf: View? = null

    private fun touchBar() {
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

    /** Someone is talking in the bar's chat, or I am, or a call rings, or the bar is in my hand. */
    private fun busy(): Boolean = talking || locked || stopShown || burstLive || ringing != null || moving || barDrag ||
        outside?.let { it.theirs != LiveKind.None || it.mine != LiveKind.None } == true ||
        groupCells.values.any { it.cell.on }

    private fun liveVideo(): Boolean = burstVideo || sendingVideo || goingLive || outside?.let { it.theirs == LiveKind.Video || it.mine == LiveKind.Video } == true

    /**
     * Folds the bar into its edge (2026-11-27, hen: "auto hide in a smart way"): it slides in until only a slim handle
     * (a tab at the sides) shows, its buttons fading in the same move, 250 ms. A tap or a swipe in brings it back.
     */
    private fun fold() {
        if (folded || pill == null || goingAway) return
        folded = true
        foldTo(1f)
        Log.i(TAG, "folded into the ${dock.edge.name.lowercase()} edge")
    }

    /** Back out of its edge, the same move the other way. */
    private fun unfold() {
        if (!folded) return
        folded = false
        lastActive = System.currentTimeMillis()
        foldTo(0f)
        Log.i(TAG, "out of its edge")
    }

    private fun foldTo(to: Float) {
        val row = pill ?: return
        val reach = foldReach()
        val (ax, ay) = awayDir()
        foldMove?.cancel()
        row.animate().cancel()
        val fromX = row.translationX
        val fromY = row.translationY
        val fromShown = barShown
        val fromAlpha = row.alpha
        // Its content folds with it, as it is (2026-11-29: an emptied half bar was left showing).
        val toShown = 1f
        foldMove = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 250
            interpolator = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener {
                val f = it.animatedValue as Float
                row.translationX = fromX + (ax * reach * to - fromX) * f
                row.translationY = fromY + (ay * reach * to - fromY) * f
                barShown = fromShown + (toShown - fromShown) * f
                row.alpha = fromAlpha + (1f - fromAlpha) * f
                shapePill()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (pill === row) touchBar()
                }
            })
            start()
        }
    }

    /**
     * The bar can be lifted to move: not while Push is held (the finger is on it) or a call rings, but while I talk
     * hands-free, yes (2026-11-27, hen: "when transmitting, I can't drag the bar").
     */
    private fun canLift(): Boolean = (!talking || locked) && ringing == null && !folded && pill != null

    /** Held on the bar: it lifts, and follows the finger to another edge ([moveBar], [dropMove]). */
    private val longPress = Runnable { liftBar() }

    private fun liftBar() {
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

    private fun barCentre(): Pair<Float, Float>? {
        val row = pill ?: return null
        val at = IntArray(2).also { row.getLocationOnScreen(it) }
        return (at[0] + row.width / 2f) to (at[1] + row.height / 2f)
    }

    private fun moveBar(dx: Float, dy: Float) {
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
    private fun dropMove(context: Context, cancelled: Boolean) {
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
    private fun redock(context: Context, from: FloatArray) {
        val old = pillWindow ?: return
        main.removeCallbacks(pulse)
        main.removeCallbacks(longPress)
        pillMorph?.cancel()
        foldMove?.cancel()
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
    private fun restackTop(context: Context) {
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
    @Volatile private var sheetOpen = false

    fun sheetOpen(open: Boolean) = main.post {
        if (sheetOpen == open) return@post
        sheetOpen = open
        applySheet()
    }

    private fun applySheet() {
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

    private var edgeX = 0f
    private var edgeY = 0f
    private var edgeFar = false

    /**
     * A finger on the bar's window beside the bar itself: in the grip's room past its inside edge, or past a folded
     * tab or handle ([touchBar] lets those in). A move lifts the bar (folded: a swipe in brings it out); a tap brings a
     * folded bar out.
     */
    private fun edgeTouch(context: Context, e: MotionEvent): Boolean {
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
    private fun navGestureInsets(insets: WindowInsets): android.graphics.Insets = android.graphics.Insets.max(
        insets.getInsets(WindowInsets.Type.navigationBars()),
        android.graphics.Insets.of(0, 0, 0, insets.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom),
    )

    private fun floatScreen(context: Context): FloatScreen {
        val wm = context.getSystemService(WindowManager::class.java)
        val bounds = wm.currentWindowMetrics.bounds
        val insets = wm.currentWindowMetrics.windowInsets
        val status = maxOf(insets.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top, statusBarHeight(context))
        val nav = navGestureInsets(insets).bottom
        return FloatScreen(bounds.width().toFloat(), bounds.height().toFloat(), (status + dp(context, 2)).toFloat(), nav.toFloat(), dp(context, 12).toFloat())
    }

    /** Where the bar and the videos rest, as last left (kept on the phone). */
    private fun readPlaces(context: Context) {
        if (placesRead) return
        placesRead = true
        val prefs = context.getSharedPreferences(PLACES, Context.MODE_PRIVATE)
        dock = Dock.parse(prefs.getString("dock", null))
        videoPlace = prefs.getString("videos", null)?.split(':')?.let { p ->
            runCatching { VideoPlace(Lean.valueOf(p[0]), Height.valueOf(p[1]), p[2].toFloat()) }.getOrNull()
        } ?: VideoPlace.DEFAULT
    }

    private fun savePlaces(context: Context) {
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
    private fun videoCard(): com.chencohen.ptt.talk.live.TopCard? =
        floating.card?.takeIf { it.video != null && dock.edge == DockEdge.TOP && videoPlace.height == Height.TOP && pillWindow != null && !moving }

    /** The key of the cell the card's video is in (theirs or mine), while the card holds one. */
    private fun videoCardKey(): String? = videoCard()?.video?.let { if (it.mine) LiveLayout.MINE else LiveLayout.THEIRS }

    /** The card's top on the screen (the bar's own top, docked at the top); null when not docked there or not laid out. */
    private fun cardTop(): Float? {
        if (dock.edge != DockEdge.TOP || moving) return null
        val holder = pillWindow?.takeIf { it.isLaidOut } ?: return null
        val row = pill ?: return null
        val at = IntArray(2).also { holder.getLocationOnScreen(it) }
        return (at[1] + row.top).toFloat()
    }

    /**
     * Docked at the top, the row's voice pills go on the card's top level (2026-11-30, hen's "B"): its height and width
     * for [targets] (the row's resting frames), or none (another dock, a video, the chip, nothing live). The bar's one
     * move ([morphPill]) takes it there, beside the row's own move.
     */
    private fun cardFor(context: Context, targets: Map<String, LiveRect>) {
        val pills = targets.filterKeys { !topMotion.leaving(it) }.values
        // One video on it (option A): the card widens to the video, the clock's line under it; else voice pills only.
        val withVideo = videoCard() != null && pills.isNotEmpty() && pills.count { it.video > 0f } == 1
        val on = dock.edge == DockEdge.TOP && pillWindow != null && !moving && videoPlace.height == Height.TOP && floating.card != null &&
            pills.isNotEmpty() && (withVideo || (!chipOn && pills.all { it.video == 0f }))
        if (on != cardOn || withVideo != cardVideo) Log.i(TAG, "card: ${if (on) "on" else "off"}${if (withVideo) " with video" else ""} (dock ${dock.edge}, moving $moving, videos ${videoPlace.height}, chip $chipOn, pills ${pills.size})")
        cardOn = on
        val wasVideo = cardVideo
        cardVideo = on && withVideo
        if (cardVideo != wasVideo) {
            paintCard(context)
            // The chip goes as the card takes the video, and comes back when it lets it go.
            showChip(chipWanted)
        }
        val clockRoom = if (cardVideo && (videoCard()?.clockSince ?: 0L) > 0L) dp(context, CARD_CLOCK_DP).toFloat() else 0f
        val h = if (on) (pills.maxOf { it.bottom } - pills.minOf { it.y }) + clockRoom + 2 * dp(context, CARD_PAD_DP) else 0f
        val w = if (on) (pills.maxOf { it.x + it.w } - pills.minOf { it.x }) + 2 * dp(context, 16) else 0f
        if (h == cardGoal && w == cardWidthGoal) return
        cardGoal = h
        cardWidthGoal = w
        morphPill()
    }

    private fun barRest(): ScreenRect? {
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
     * Where the row's window belongs ([topParams]' x and y) for items resting at [goals] (2026-11-27, hen: "make the
     * videos stay at the top in original position, not attached to the bar unless they are at the same place"):
     * [videoPlace], or beside the bar when that is the same place ([FloatDock.videosAt]). Null: nothing to place.
     */
    private fun anchorGoal(context: Context, goals: Collection<LiveRect>): Pair<Int, Int>? {
        if (goals.isEmpty()) return null
        val minX = goals.minOf { it.x }
        val maxX = goals.maxOf { it.x + it.w }
        val minY = goals.minOf { it.y }
        var maxY = goals.maxOf { it.bottom }
        if (chipOn) chipRect()?.let { maxY += dp(context, 8) + it.height() }
        val at = windowAt()
        val left0 = at[0] + minX
        val top0 = at[1] + restTop + minY
        val (x, y) = FloatDock.videosAt(videoPlace, maxX - minX, maxY - minY, floatScreen(context), pillWindow?.let { dock }, barRest(), dp(context, 8).toFloat())
        // On the card's top level: at the card's top, centred on it (the bar is centred on the screen too).
        cardTop()?.let { top -> if (cardOn) return (x - left0).toInt() to (top + dp(context, CARD_PAD_DP) - top0).toInt() }
        return (x - left0).toInt() to (y - top0).toInt()
    }

    /**
     * The videos to where they rest ([anchorGoal]). The row's window moves (its items keep their own places and moves
     * in it): it glides there in the items' own 300 ms and curve ([topGlide]), or is there at once ([animate] false:
     * nothing shows yet that could be seen moving).
     */
    private fun anchorTop(context: Context, animate: Boolean = true) {
        topWindow?.takeIf { it.isLaidOut } ?: return
        val params = topParams ?: return
        if (topHiding || topTouch?.dragging == true) return
        val (toX, toY) = anchorGoal(context, topMotion.goals.filter { !topMotion.leaving(it.key) }.values) ?: return
        if (!animate) {
            topGlide.jump(toX.toFloat(), toY.toFloat())
            if (params.x != toX || params.y != toY) {
                params.x = toX
                params.y = toY
                layoutTop()
            }
            return
        }
        if (topGlide.to(toX.toFloat(), toY.toFloat())) frames()
    }

    /**
     * How far the items' resting top is below the screen's top edge, wherever the row's window is now or is going
     * ([toY]: its params' y at rest): what comes in or goes out through the top starts or ends that far up, above the
     * edge itself (2026-11-29, hen: pills and videos "enter from and leave through the very top edge of the screen").
     */
    private fun topDrop(context: Context, toY: Int = topParams?.y ?: 0): Float =
        (restTop + windowAt()[1] + maxOf(topParams?.y ?: 0, toY, 0) + dp(context, 12)).toFloat()

    /**
     * The screen edge the videos rest at, which they come in and go out through (2026-11-27, hen: "if the video is
     * docked to any edge it should exit and enter from that edge"): the bottom when they rest there, a side when
     * dropped against it partway down, else the top (null: the row's own way, up through the top).
     */
    private fun awayEdge(context: Context, window: IntArray): ((com.chencohen.ptt.ui.live.LiveRect) -> com.chencohen.ptt.ui.live.LiveRect)? {
        val params = topParams ?: return null
        val screen = floatScreen(context)
        val left = (window[0] + params.x).toFloat()
        val top = (window[1] + params.y + restTop).toFloat()
        val pad = dp(context, 16).toFloat()
        return when {
            videoPlace.height == Height.BOTTOM -> { r -> r.copy(y = screen.h - top + pad) }
            videoPlace.height == Height.FREE && videoPlace.lean == Lean.LEFT -> { r -> r.copy(x = -left - r.w - pad) }
            videoPlace.height == Height.FREE && videoPlace.lean == Lean.RIGHT -> { r -> r.copy(x = screen.w - left + pad) }
            else -> null
        }
    }

    /** The videos were let go here ([at]: their frame on the screen): they rest there from now on. */
    private fun droppedVideos(context: Context, at: ScreenRect) {
        videoPlace = FloatDock.dropVideos(at, floatScreen(context))
        savePlaces(context)
        Log.i(TAG, "videos rest at ${videoPlace.lean.name.lowercase()}, ${videoPlace.height.name.lowercase()}")
        anchorTop(context)
    }

    /** The videos' frame on the screen now (with what a drag added). */
    private fun videosNow(): ScreenRect? {
        val params = topParams ?: return null
        val goals = topMotion.goals.filter { !topMotion.leaving(it.key) }.values
        if (goals.isEmpty()) return null
        val at = windowAt()
        val l = at[0] + params.x + goals.minOf { it.x }
        val t = at[1] + params.y + restTop + goals.minOf { it.y }
        return ScreenRect(l, t, at[0] + params.x + goals.maxOf { it.x + it.w }, at[1] + params.y + restTop + goals.maxOf { it.bottom })
    }

    /**
     * The chat's hands-free push goes on here (2026-11-27, hen: "when I'm transmitting hands-free from the chat screen
     * and exit to the home screen it should keep transmitting with the floating layout"): my run, the shared store's
     * (PushRuns: its renewals, the microphone and camera kept since the lock), is drawn here from now, Stop in Push's
     * place, as the floating view says ([follow]: its chat is off the screen and my run there goes on). [video]: my
     * camera; [urgent]: the bell's. Nothing is pressed or let go here. Main thread.
     */
    private fun takeOverNow(app: Context, chat: String, title: String, video: Boolean, urgent: Boolean) {
        this.app = app
        if (pillWindow == null && !addPill(app)) return
        if (this.chat != chat) setHere(app, chat)
        this.chat = chat
        this.title = title
        // Mine shows in its place, one item (it came over in place: [inPlace]).
        this.urgent = urgent
        sideVoice = !video && !urgent
        locked = true
        lockSince = System.currentTimeMillis()
        showLocked(true)
        sendingVideo = video && cameraAllowed(app)
        goingLive = false
        talking = true
        drawnSince = System.currentTimeMillis()
        val run = messagingState(app).value.talk.runs[chat]
        talkStarted = run?.since?.takeIf { it > 0 } ?: System.currentTimeMillis()
        runStarted = talkStarted
        (button?.background as? GradientDrawable)?.apply { setColor(PINK); setStroke(dp(app, 4), 0x80FFB3A8.toInt()) }
        if (urgent) showUrgent(app)
        showMode(app)
        refreshTop(app)
        Log.i(TAG, "hands-free ${if (video) "video" else "voice"} drawn here, the same run")
    }

    /**
     * What comes into the top row is simply there in its place, not dropped in from the screen's edge, while its chat
     * left the app's screen less than [IN_PLACE_MS] ago (2026-11-27, hen: "when moving out to home screen the videos or
     * voices should stay put, not exit and enter"): the chat's live row became this one. Keyed by the chat (refactor
     * step 3: no call says so; [follow] sees the chat leave the front).
     */
    private val frontLeftAt = HashMap<String, Long>()

    private fun inPlace(): Boolean = rowChat()?.let { System.currentTimeMillis() - (frontLeftAt[it] ?: 0L) < IN_PLACE_MS } == true

    /**
     * Where an item handed over by the chat starts in the top row: where it was in the chat's row, in this window's
     * frames (2026-11-27, hen: "when leaving, the video should move to the new position without leaving the screen").
     */
    private fun fromChat(window: IntArray): ((String, LiveRect) -> LiveRect?)? {
        if (!inPlace()) return null
        val params = topParams ?: return null
        val rows = com.chencohen.ptt.ui.live.LiveHandoff.chat.takeIf { it.isNotEmpty() } ?: return null
        val left = (window[0] + params.x).toFloat()
        val top = (window[1] + params.y + restTop).toFloat()
        return { key, t -> rows[key]?.let { s -> LiveRect(s.left - left, s.top - top, s.w, s.h, t.video, t.mark) } }
    }

    /** The top row's items where they are now on the screen. */
    private fun topOnScreen(): Map<String, ScreenRect> {
        val params = topParams ?: return emptyMap()
        val at = windowAt()
        val left = (at[0] + params.x).toFloat()
        val top = (at[1] + params.y + restTop).toFloat()
        return topMotion.rects.filterKeys { !topMotion.leaving(it) }.mapValues { (_, r) -> ScreenRect(left + r.x, top + r.y, left + r.x + r.w, top + r.y + r.h) }
    }

    /**
     * [chat]'s screen came to the front (2026-11-27, hen: "if I have the floating layout and enter the same user's chat
     * screen, the floating layout should close"; "the video should move to the in-chat position, at the moment I see
     * two camera videos"): the floating window goes at once, its items handed to the chat's row from where they are
     * ([LiveHandoff]). My run goes on there as it is (the store's): this window only stops drawing it. Main thread.
     */
    private fun handBackNow(chat: String) {
        if (this.chat != chat || pillWindow == null) return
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
    private class DockGuide(context: Context) : View(context) {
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
    private fun dragSample(y: Float, at: Long, first: Boolean) {
        if (first) dragSamples.clear()
        dragSamples += at to y
        while (dragSamples.size > 2 && at - dragSamples[1].first >= FloatDock.WINDOW_MS) dragSamples.removeAt(0)
        dragSpeed = FloatDock.swipeSpeed(dragSamples)
        dragLastY = y
        dragLastAt = at
    }

    /** The bar follows a finger [d] pixels toward its edge, fading a little. */
    private fun dragBar(d: Float) {
        if (goingAway) return
        val row = pill ?: return
        val far = d.coerceAtLeast(0f)
        val across = if (dock.edge.upright) row.width else row.height
        val (ax, ay) = awayDir()
        row.animate().cancel()
        foldMove?.cancel()
        row.translationX = ax * far
        row.translationY = ay * far
        row.alpha = 1f - 0.45f * (far / across).coerceIn(0f, 1f)
    }

    /**
     * The finger let go [d] pixels toward the bar's edge. Flung (2026-11-27, hen: "how to hide it completely?"): the
     * bar is sent away ([swipedAway]), nothing left behind. Pushed past a third of its depth, slowly: it folds into its
     * edge ([fold]). Else (or [cancelled]) it settles back, 200 ms.
     */
    private fun dropBar(context: Context, d: Float, cancelled: Boolean) {
        val row = pill ?: return
        val across = if (dock.edge.upright) row.width else row.height
        when (FloatDock.drop(d, dragSpeed, across.toFloat(), context.resources.displayMetrics.density, cancelled)) {
            FloatDock.Drop.AWAY -> return swipedAway(context)
            FloatDock.Drop.FOLD -> {
                row.animate().alpha(1f).setDuration(200).start()
                folded = false
                fold()
                return
            }
            FloatDock.Drop.BACK -> Unit
        }
        val ease = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
        row.animate().translationX(0f).translationY(0f).alpha(1f).setDuration(200).setInterpolator(ease).withEndAction { touchBar() }.start()
    }

    /**
     * Sent away: the bar goes on off the screen through its edge and the live row up, both fading, one move of 200 ms;
     * what was being said is sent first. It comes back when someone talks again. From here that chat's texts are
     * notifications until it goes quiet (QuickReplyQuiet).
     */
    private fun swipedAway(context: Context) {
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

    /**
     * Someone else is live to me in [chat] now (their push plays, is heard in the room, or holds the floor there; or the
     * floating chat says so), not already muted here: (live, hands-free).
     */
    private fun othersLive(context: Context, chat: String): Pair<Boolean, Boolean> {
        val live = view(context).chat(chat)
        if (live.muted) return false to false
        val (held, heldFree) = heldLive(chat)
        return (live.othersLive || held) to (live.othersHandsFree || heldFree)
    }

    /**
     * What the bar still holds itself of someone else live in [chat] beside the shared view (step 3 moves it in): their
     * burst kept a moment over a renewal's gap ([burstLive]), the floating chat's row ([outside]): (live, hands-free).
     */
    private fun heldLive(chat: String): Pair<Boolean, Boolean> {
        val out = outside?.takeIf { outsideChat == chat }
        return ((out != null && out.theirs != LiveKind.None) || (this.chat == chat && burstLive)) to (out?.theirHandsFree == true)
    }

    /**
     * The bar's buttons (the chat's live view decides: ChatLive.bar, BarButtons, shared and tested): Push, or Stop
     * sending in its place while I send hands-free; beside Push, smaller, End call after I stop while they are still on
     * the call (2026-11-30, hen: "show also the record button when she is still transmitting"), else the Mute toggle
     * while anyone else is live to me (2026-11-29, hen). While the chat is muted here (by Mute, the notification or a
     * volume key) the toggle stays, shown muted, for the whole mute (hen: "the mute button should be togglable"). Only a
     * change moves the bar (morphPill).
     */
    private fun updateHang(context: Context) {
        val chat = chat
        val shownNow = chat?.let { c ->
            val live = view(context).chat(c)
            val (held, heldFree) = heldLive(c).takeIf { !live.muted } ?: (false to false)
            live.barWith(held, heldFree)
        } ?: com.chencohen.ptt.talk.live.BarButtons.NONE
        // End call beside Push (BarButtons.END_CALL_LOOK: BESIDE), in the Mute toggle's place; the toggle while muted.
        val endNow = shownNow.endCallShown && shownNow.side != com.chencohen.ptt.talk.live.BarButtons.Side.MUTED
        val shown = endNow || shownNow.side != com.chencohen.ptt.talk.live.BarButtons.Side.NONE
        val mutedNow = if (shown && !endNow) shownNow.side == com.chencohen.ptt.talk.live.BarButtons.Side.MUTED else hangMuted
        if (shown == hangShown && endNow == hangIsUp && mutedNow == hangMuted && shownNow.main == barMain) return
        barMain = shownNow.main
        hangShown = shown
        hangIsUp = endNow
        hangMuted = mutedNow
        morphPill()
    }

    /**
     * End the call (the one button in their colour, 2026-11-30): Talk.endCall, the one shared call, does it all in its
     * own order (2026-11-30, hen: "just end the call with her, not mutes her"): my push let go, what of theirs plays here
     * stopped, the room left, they told so their hands-free ends; nobody muted. The bar only puts its own press away
     * first, without letting go itself (refactor step 0: a second let-go by the service raced it). The bar stays, idle.
     */
    private fun endCall(context: Context) {
        val chat = chat ?: return
        Log.i(TAG, "end the call")
        dropMine(context)
        com.chencohen.ptt.endCall(context, chat)
        refreshTop(context)
        updateHang(context)
    }

    /** My press here and its hands-free put away, the shared code letting it go (Talk.endCall, a hang-up that came). */
    private fun dropMine(context: Context) {
        if (!locked && !talking) return
        locked = false
        endTalk(context, send = true, release = false)
    }

    /**
     * The bar's drawing of my press follows my push's run in the shared store (PushRuns): ended there (Stop elsewhere,
     * refused, the server's limit, a call), it stops drawing it here, after a moment for a press of its own to reach
     * the store through Talk is ready.
     */
    private fun followRun(context: Context) {
        val chat = chat ?: return
        if (!talking && !locked) return
        if (System.currentTimeMillis() - drawnSince < com.chencohen.ptt.talk.live.LiveRun.GAP_MS) return
        if (messagingState(context).value.talk.runs[chat] != null) return
        Log.i(TAG, "my run ended in the shared store: the bar stops drawing it")
        dropMine(context)
    }

    /** The last call end seen for the bar's chat (TalkUiState.hungUp): a new one drops my hands-free here. */
    private var hungUpSeen: com.chencohen.ptt.talk.HungUp? = null

    /** They (or I, elsewhere) ended the call in the bar's chat: my hands-free here ends too. */
    private fun followHangUp(context: Context) {
        val chat = chat ?: return
        val h = messagingState(context).value.talk.hungUp[chat]
        if (h == hungUpSeen) return
        val first = hungUpSeen == null && h != null && System.currentTimeMillis() - h.at > 5_000
        hungUpSeen = h
        if (h == null || first) return
        if (locked || talking) Log.i(TAG, "the call ended (${h.by.ifEmpty { "me" }}): my hands-free here ends")
        // Talk let my push go already (Talk.endCall, takeHungUp).
        dropMine(context)
    }

    /**
     * Mute, the button beside Push (2026-11-29, hen): everyone else live to me in the chat is muted with the dismiss
     * flow (TalkDismiss: 5 minutes, told unless I chose not to tell, urgent still comes through), and the chat's room is
     * left too when nothing of mine goes on in it. Muted, a tap unmutes. Ending a call is End call's ([endCall]); the
     * side button's own Hang up went with the one button (2026-11-30, refactor step 0).
     */
    private fun mute(context: Context) {
        val chat = chat ?: return
        val app = context.applicationContext as? TalkApp ?: return
        // Muted: a tap unmutes at once, as the countdown's Undo (TalkDismiss.undo: the notification goes, and they are
        // told when this chat tells them).
        if (hangMuted) {
            Log.i(TAG, "unmute")
            TalkDismiss.undo(app, chat)
            return
        }
        Log.i(TAG, "mute")
        if (othersLive(context, chat).first) TalkDismiss.dismiss(app, chat, "mute")
        if (!talking && !locked) app.scope.launch { com.chencohen.ptt.hangUpTalk(app, chat) }
        // The bar stays, its toggle shown muted (updateHang, as the mute takes) so it can be undone there.
        refreshTop(context)
        talkStarted = 0L
        runStarted = 0L
    }

    /** The pill to what it should be now (Push or Stop, with or without Chat), in one eased move. */
    private fun morphPill() {
        // Stop sending in Push's place while I send hands-free.
        val toStop = if (stopShown || barMain == com.chencohen.ptt.talk.live.BarButtons.Main.STOP_MINE) 1f else 0f
        // A call rings: Answer (the push button) and Decline, no Chat.
        val toChat = if (ringing == null) 1f else 0f
        val toDecline = 1f - toChat
        // Hang up or Mute: never while a call rings (Decline is there).
        val toHang = if (hangShown && ringing == null) 1f else 0f
        // While it comes in, it is already what it will be; while it goes, it stays what it was.
        val toHangUp = if (hangShown) (if (hangIsUp) 1f else 0f) else pillHangUp
        val toMuted = if (hangShown) (if (hangMuted) 1f else 0f) else pillMuted
        if (pillHang == 0f && toHang > 0f) {
            pillHangUp = toHangUp
            pillMuted = toMuted
        }
        val toFaces = facesGoal
        val toAt = capsuleGoal
        pillMorph?.cancel()
        pillMorph = null
        if (pill == null || (pillStop == toStop && pillChat == toChat && pillDecline == toDecline && pillHang == toHang && pillHangUp == toHangUp && pillMuted == toMuted &&
                pillFaces == toFaces && capsuleAt == toAt && pillCard == cardGoal && cardWidth == cardWidthGoal)) {
            fitLocked = false
            return
        }
        val fromFaces = pillFaces
        val fromAt = capsuleAt
        val fromCard = pillCard
        val toCard = cardGoal
        val fromCardW = cardWidth
        val toCardW = cardWidthGoal
        // The window as long as the longer of where the bar is and where it is going, once, for the whole move; it is
        // fitted to the bar again when the move ends (2026-11-29: the window refitted on every frame of a move).
        pill?.context?.let { c ->
            fitLocked = false
            fitBar(c, maxOf(barLength(c, pillStop, pillChat, pillDecline, pillHang, pillFaces), barLength(c, toStop, toChat, toDecline, toHang, toFaces), cardWidth.toInt(), cardWidthGoal.toInt()))
            fitLocked = true
        }
        val fromStop = pillStop
        val fromChat = pillChat
        val fromDecline = pillDecline
        val fromHang = pillHang
        val fromHangUp = pillHangUp
        val fromMuted = pillMuted
        pillMorph = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 300
            interpolator = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener {
                val f = it.animatedValue as Float
                pillStop = fromStop + (toStop - fromStop) * f
                pillChat = fromChat + (toChat - fromChat) * f
                pillDecline = fromDecline + (toDecline - fromDecline) * f
                pillHang = fromHang + (toHang - fromHang) * f
                pillHangUp = fromHangUp + (toHangUp - fromHangUp) * f
                pillMuted = fromMuted + (toMuted - fromMuted) * f
                pillFaces = fromFaces + (toFaces - fromFaces) * f
                capsuleAt = fromAt + (toAt - fromAt) * f
                pillCard = fromCard + (toCard - fromCard) * f
                cardWidth = fromCardW + (toCardW - fromCardW) * f
                updateStop()
                hangButton?.let { b ->
                    b.contentDescription = b.context.getString(if (pillHangUp >= 0.5f) R.string.talk_end_call else if (pillMuted >= 0.5f) R.string.talk_unmute else R.string.talk_mute)
                }
                shapePill()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: android.animation.Animator) {
                    // Cancelled: the next move carries on from here, the window still held for it.
                    if (cancelled) return
                    fitLocked = false
                    facesSettled()
                    shapePill()
                }
            })
            start()
        }
    }

    /** During a move of the bar ([morphPill]): the window keeps the size it was given for the move. */
    private var fitLocked = false

    /** The bar's length along its edge for these shares of its parts (shapePill's sum). */
    private fun barLength(context: Context, stop: Float, chatShown: Float, decline: Float, hang: Float, faces: Float): Int {
        val pad = dp(context, 8)
        val gap = dp(context, 12)
        val side = dp(context, 48)
        val stopLength = dp(context, 60)
        val middle = dp(context, 60) + (stopLength - dp(context, 60)) * stop
        val faceRoom = (side + dp(context, 6)) * (facesCount - 1).coerceAtLeast(0) * faces * chatShown
        val chat = (side + gap) * chatShown + faceRoom
        return ((pad + chat + middle + (gap + side) * hang + (gap + side) * decline + pad) / 2).toInt() * 2
    }

    /** Test builds only (TestBubble): the pill as if locked hands-free ([on]) or not, nothing sent. */
    internal fun pretendLocked(on: Boolean) = main.post {
        if (pill == null) return@post
        lockSince = System.currentTimeMillis()
        showLocked(on)
    }

    /** The one button's words for TalkBack, as it is now (it has no words of its own). */
    private fun updateStop() {
        val stop = stopPill ?: return
        stop.contentDescription = stop.context.getString(R.string.talk_stop_sending)
    }

    private val coolCamera = Runnable {
        val root = pillWindow ?: return@Runnable
        if (!locked && !sendingVideo) {
            warming = false
            showMode(root.context)
        }
    }

    /** The camera isn't allowed yet: the chat opens, where Android asks. */
    private fun askCamera(context: Context, chat: String) {
        if (talking) endTalk(context, send = true)
        runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java).setAction(TalkNotifications.ACTION_TALK).putExtra(Notifications.EXTRA_USER, chat)
                    .putExtra(MainActivity.EXTRA_ASK_CAMERA, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        dismissNow()
    }

    private fun startTalk(context: Context, video: Boolean) {
        val chat = chat ?: return
        app = context.applicationContext
        // Video (hands-free): the camera too, unless a call has it (then voice only).
        val wantVideo = video && cameraAllowed(context)
        val callOn = messagingState(context).value.call != null
        sendingVideo = wantVideo && !callOn
        if (sendingVideo) goingLive = false
        talking = true
        drawnSince = System.currentTimeMillis()
        // The run's own time is the store's (MyPush.since, mySince); this is only until it has one.
        talkStarted = System.currentTimeMillis()
        // Glows while held.
        (button?.background as? GradientDrawable)?.apply { setColor(PINK); setStroke(dp(context, 4), 0x80FFB3A8.toInt()) }
        button?.setImageResource(R.drawable.ic_bubble_send)
        button?.contentDescription = context.getString(R.string.bubble_send)
        showMode(context)
        refreshTop(context)
        runCatching {
            context.startForegroundService(
                Intent(context, TalkReadyService::class.java).setAction(TalkReadyService.ACTION_TALK_BACK).putExtra(TalkReadyService.EXTRA_CHAT, chat)
                    .putExtra(TalkReadyService.EXTRA_VIDEO, sendingVideo),
            )
        }.onFailure {
            Log.w(TAG, "can't talk back from the floating window: the Talk screen opens", it)
            talking = false
            openTalk(context, chat)
            dismissNow()
        }
    }

    /** My press goes on elsewhere (full screen): this window stops holding it, without letting it go. */
    private fun letGoOfPress(context: Context) {
        talking = false
        locked = false
        sendingVideo = false
        goingLive = false
        talkStarted = 0L
        runStarted = 0L
        runCatching { context.startService(Intent(context, TalkReadyService::class.java).setAction(TalkReadyService.ACTION_HAND_BACK)) }
    }

    /**
     * My sending here ends; [release] false: the bar only stops drawing it, as the shared code lets it go. Released, it
     * goes through Talk is ready (after the press it began there, in order): a held press is let go (the store's tap
     * rule: a quick one sends nothing), a hands-free run stops.
     */
    private fun endTalk(context: Context, send: Boolean, release: Boolean = true) {
        if (!talking) return
        // Stop: sending ends at once, and my box goes up showing my camera live: the room's track keeps reading it for
        // its linger, after the box is gone (2026-11-25, hen). With no room track, its last picture instead.
        if (sendingVideo) freezeMineUnlessLive()
        talking = false
        talkStarted = 0L
        locked = false
        warming = false
        goingLive = false
        runStarted = 0L
        showLocked(false)
        val c = chat
        val action = when {
            !release -> TalkReadyService.ACTION_HAND_BACK
            send -> TalkReadyService.ACTION_SEND
            else -> TalkReadyService.ACTION_CANCEL_TALK
        }
        val told = runCatching {
            context.startService(Intent(context, TalkReadyService::class.java).setAction(action).putExtra(TalkReadyService.EXTRA_CHAT, c))
        }.isSuccess
        // Talk is ready couldn't be reached: the store is told here, so a Stop is never lost.
        if (!told && release) (context.applicationContext as? TalkApp)?.let { a -> a.scope.launch { com.chencohen.ptt.endPush(a, c, send) } }
        (button?.background as? GradientDrawable)?.apply { setColor(PINK); setStroke(0, Color.TRANSPARENT) }
        urgent = false
        sideVoice = false
        sendingVideo = false
        showMode(context)
        refreshTop(context)
    }

    /** Close; while a call rings, Decline. */
    private fun closeOrDecline(context: Context) {
        if (ringing != null) {
            context.sendBroadcast(Intent(context, CallActionReceiver::class.java).setAction(CallNotifications.ACTION_DECLINE))
            callGone(context)
            return
        }
        if (talking) endTalk(context, send = true)
        store.swipedAway()
        dismissNow()
    }

    // ---- The live row at the top -------------------------------------------------------------------------------

    /** The conversation the row is about, whose face and name theirs is, and since when each side is live. */
    private fun rowChat(): String? = chat ?: outsideChat ?: pretendChat

    /** The row is a group chat's: everyone live in it shows (several at once), placed by LiveGroupLayout. */
    private fun groupRow(): Boolean = rowChat()?.let { Group.idOf(it) != null } == true

    /** A member live in the row's group chat: [key] their "user.device", on video or voice, since when, hands-free. */
    private data class GroupMember(val key: String, val user: String, val video: Boolean, val since: Long, val handsFree: Boolean = false, val handsFreeSince: Long = 0L)

    /** Everyone live in the row's group chat now but me (Talk's talking; the test builds' pretended members too). */
    private fun groupMembers(context: Context): List<GroupMember> {
        val chat = rowChat()?.takeIf { Group.idOf(it) != null } ?: return emptyList()
        // A muted member's pushes don't show (an urgent one does: ChatLive.talkers).
        val real = view(context).chat(chat).talkers.map { t -> GroupMember(t.identity, t.user, t.video, t.since, t.handsFree, t.handsFreeSince) }
        val pretend = if (pretendChat == chat) LivePretend.members.value.map { GroupMember("${it.user}.1", it.user, it.video, it.since, handsFree = true) } else emptyList()
        return real + pretend
    }
    private fun rowFrom(): String = (if (burstLive) from else null) ?: outside?.theirUser?.takeIf { it.isNotEmpty() } ?: from ?: ""
    private fun rowTitle(): String = if (chat != null) title else outside?.theirName ?: title
    private fun theirSince(): Long = burstSince.takeIf { it > 0 } ?: outside?.theirSince?.takeIf { it > 0 } ?: System.currentTimeMillis()
    /** My run's start (the store's: kept through renewals and the switch to video), else what the bar drew from. */
    private fun mySince(): Long = myRunSince() ?: runStarted.takeIf { it > 0 } ?: talkStarted.takeIf { talking && it > 0 } ?: outside?.mySince?.takeIf { it > 0 } ?: talkStarted

    private fun myRunSince(): Long? {
        val c = app ?: return null
        val chat = chat ?: return null
        return messagingState(c).value.talk.runs[chat]?.since?.takeIf { it > 0 }
    }

    /**
     * When the joined pill joined (2026-11-29, hen: "time starting from the last hands free, this is the call time"):
     * the later of their hands-free start and mine (Talker.handsFreeSince, TalkUiState.myHandsFreeSince, or the
     * floating chat's), each side's own start if that isn't known.
     */
    private fun joinedSince(): Long {
        val talk = app?.let { messagingState(it).value.talk }
        val chat = rowChat()
        talk?.let { t -> chat?.let { t.callSince[it] } }?.let { return it }
        val theirs = app?.let { theirTalker(it) }?.handsFreeSince?.takeIf { it > 0 } ?: outside?.theirHandsFreeSince ?: 0L
        val mine = chat?.let { talk?.myHandsFreeSince?.get(it) }?.takeIf { it > 0 } ?: outside?.myHandsFreeSince ?: 0L
        // From the first of the two hands-free starts, when the call began (2026-11-29, hen's "A").
        return com.chencohen.ptt.talk.HandsFreeClock.joined(listOf(theirs to theirSince(), mine to mySince()))
    }

    /** What [paintPills] last painted for: the settings, the chat, the theme, who is in the group's cells. */
    private var paintedFor: List<Any?>? = null

    /**
     * Each voice pill's ring in its person's chat bubble colour (PillRings: mine my bubbles' in this chat, theirs the
     * chat's or a group member's own), and the pills in the theme's colours, as the chat's are. Worked out only when
     * the chat, the person, the settings or the theme changed, not on every frame.
     */
    private fun paintPills(context: Context) {
        val chat = rowChat() ?: return
        val state = messagingState(context).value
        val settings = state.talkSettings
        val light = lightPage(context)
        val theirUser = rowFrom()
        val key = listOf(settings, chat, light, theirUser, groupCells.keys.toList())
        if (key == paintedFor) return
        paintedFor = key
        val me = com.chencohen.ptt.myUser(context)
        val others = Group.idOf(chat)?.let { id -> state.groups.firstOrNull { it.id == id }?.readers?.map { it.user }?.filter { it != me } }.orEmpty()
        val mine = PillRings.ringOf(settings, chat, true, null, others, light)
        val theirs = PillRings.ringOf(settings, chat, false, theirUser.takeIf { it.isNotEmpty() }, others, light)
        // The letter circle as the chat's: my bubbles' fill, its ink (only the ring takes the person's colour).
        val letterFill = mine
        val letterInk = if (settings.colorsOf(chat).first < 0) LETTER_INK else com.chencohen.ptt.ui.style.inkOn(androidx.compose.ui.graphics.Color(mine)).toArgb()
        val raised = if (light) RAISED_LIGHT else RAISED_DARK
        val dash = if (light) DASH_INK_LIGHT else DASH_INK
        myPill?.ringColor = mine
        theirPill?.ringColor = theirs
        theirCell?.edgeColor(theirs)
        theirCell?.both?.let { j ->
            j.theirs.ring.color = theirs
            j.mine.ring.color = mine
            j.ink(if (light) ON_RAISED_LIGHT else ON_RAISED_DARK)
            listOf(j.theirs, j.mine).forEach { it.letterColors(letterFill, letterInk); it.ring.dashInk = dash }
        }
        listOfNotNull(myPill, theirPill).forEach { it.face.letterColors(letterFill, letterInk); it.face.ring.dashInk = dash; it.timerInk(if (light) ON_RAISED_LIGHT else ON_RAISED_DARK) }
        listOfNotNull(myCell, theirCell).forEach { it.raised = raised; it.dashInk = dash }
        groupCells.values.forEach { g ->
            // Another chat's pill (OTHER_CHAT): that chat's own colours.
            val other = g.member.key.removePrefix(OTHER_CHAT).takeIf { g.member.key.startsWith(OTHER_CHAT) }
            val ring = if (other != null) PillRings.ringOf(settings, other, false, other.takeIf { Group.idOf(it) == null } ?: g.member.user, emptyList(), light)
            else PillRings.ringOf(settings, chat, false, g.member.user, others, light)
            g.cell.pill.ringColor = ring
            g.cell.edgeColor(ring)
            g.cell.pill.face.letterColors(letterFill, letterInk)
            g.cell.pill.face.ring.dashInk = dash
            g.cell.pill.timerInk(if (light) ON_RAISED_LIGHT else ON_RAISED_DARK)
            g.cell.raised = raised
            g.cell.dashInk = dash
        }
    }

    /**
     * Each of their faces' one ring as the shared model says (ChatLive.ringOf; 2026-11-30, hen): their colour, or the
     * same ring in grey dashes while they can't hear me. Mine is never: it is mine. Cheap: read on every tick.
     */
    private fun paintRings(context: Context) {
        val chat = rowChat() ?: return
        val view = view(context)
        fun cant(c: String, user: String?) =
            !user.isNullOrEmpty() && view.chat(c).ringOf(user) == com.chencohen.ptt.talk.live.FaceRing.CANT_HEAR
        val theirs = cant(chat, rowFrom())
        theirPill?.face?.ring?.cantHear = theirs
        theirCell?.both?.theirs?.ring?.cantHear = theirs
        groupCells.values.forEach { g ->
            val other = g.member.key.removePrefix(OTHER_CHAT).takeIf { g.member.key.startsWith(OTHER_CHAT) }
            g.cell.pill.face.ring.cantHear = cant(other ?: chat, g.member.user)
        }
    }

    /**
     * Theirs in the row's chat now (ChatLive.them): never mine, though my push is the newer (2026-11-29, hen: both
     * hands-free, only mine came over), and them rather than my other phone.
     */
    private fun theirTalker(context: Context): com.chencohen.ptt.talk.live.LiveTalker? = rowChat()?.let { view(context).chat(it).them }

    /**
     * The other chats talking to me now, beside the row's own (2026-11-29, hen: the row shows every live chat's pills):
     * each one's newest talker, as a member of the row ([OTHER_CHAT] and the chat as its key), on voice.
     */
    private fun otherChatsLive(context: Context): List<GroupMember> {
        val own = rowChat()
        // Never the chat the row's own pills are of, nor the one whose pill is still there from just before a switch
        // (2026-11-29, S25 log: the chosen chat showed twice, as "theirs" and as its own pill).
        val shownAsTheirs = theirShownChat
        val view = view(context)
        return com.chencohen.ptt.talk.live.OtherChatPills.of(view.live.keys, own, shownAsTheirs).mapNotNull { c ->
            view.chat(c).newest?.let { t -> GroupMember(OTHER_CHAT + c, t.user, false, t.since, t.handsFree, t.handsFreeSince) }
        }
    }

    /** Their side is on video (the window's own burst, or the floating chat's). */
    private fun theirVideoWanted(): Boolean = burstVideo || outside?.theirs == LiveKind.Video

    /**
     * The two pills join into one ([on]) or come apart: their insides cross-fade and mine fades as it glides into
     * theirs, in 300 ms on the row's curve, while the frames move (placeTop, LiveMotion): one move.
     */
    private fun joinTop(on: Boolean) {
        if (joinedNow == on) return
        joinedNow = on
        Log.i(TAG, if (on) "both hands-free: the pills join" else "the joined pill comes apart")
        joinAnim?.cancel()
        joinAnim = android.animation.ValueAnimator.ofFloat(joinMerge, if (on) 1f else 0f).apply {
            duration = 300
            interpolator = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener {
                joinMerge = it.animatedValue as Float
                theirCell?.merge = joinMerge
                myCell?.fade = 1f - joinMerge
                showTop()
            }
            start()
        }
    }

    /**
     * What the row shows now: for each side nothing, a voice pill or a video box (side by side when both, with the
     * both-live chip under two boxes). Whatever changed, everything moves to its new place in one move ([placeTop]).
     */
    private fun refreshTop(context: Context) {
        val out = outside
        // Their video shows once its picture's shape is known: until then their pill stays, so the pill grows once,
        // straight to the right size (2026-11-25, hen: "the video size aspect ratio that comes in delay").
        val theirWasPill = theirCell?.let { it.on && !it.video } == true
        // A group's row shows every member live as their own cell (groupCells), not the window's one burst.
        val group = groupRow()
        val members = if (group && !topPutAway) groupMembers(context) else if (!topPutAway) otherChatsLive(context) else emptyList()
        val theirOn = !group && (burstLive || (out != null && out.theirs != LiveKind.None)) && !topPutAway
        val theirsVideo = theirOn && theirVideoWanted() && (theirPictureReady(context) || !theirWasPill)
        // Mine stays a box from the lock to Stop, through the moment between a hands-free floor and its renewal.
        // Nothing waits for a floor (2026-11-27, hen: "remove this logic"; before: "only when the UI
        // says it's transmitting, then transmit"): no pill or box of mine until its turn comes.
        // A lock from the side target is voice: my pill, staying through its renewals, never a box.
        val voiceLock = locked && (urgent || sideVoice)
        val mine = (sendingVideo || goingLive || (locked && !voiceLock)) || out?.mine == LiveKind.Video
        val myVoice = !mine && !topPutAway && ((talking || voiceLock) || out?.mine == LiveKind.Voice)
        main.removeCallbacks(hideSoon)
        val groupOn = members.isNotEmpty() || groupCells.values.any { it.cell.on }
        if (!theirOn && !mine && !myVoice && !groupOn) {
            // Nothing live: what shows goes up at once (2026-11-25, hen: "it should stop transmitting, slide up
            // immediately and then close the camera"); only the emptied window waits a moment before it goes, so the
            // next push doesn't have to bring it back.
            main.postDelayed(hideSoon, 900)
            if (topWindow == null) return
        } else if (!addTop(context)) return
        topHiding = false
        // Their box that goes: its last picture fades to black while it slides up, in the same move (2026-11-25, hen);
        // one that comes back shows anew.
        theirCell?.let { cell ->
            if (cell.on && cell.video && !theirOn) {
                freeze(theirBox, roomRenderer ?: theirBox?.findViewWithTag<View>("video") as? android.view.TextureView, theirTag)
                fadeToBlack(theirBox, theirTag)
            }
            if (!cell.on && theirOn) thaw(theirBox)
            cell.on = theirOn
            cell.video = theirsVideo
        }
        myCell?.let { cell ->
            if (cell.on && cell.video && !(mine || myVoice)) freezeMineUnlessLive()
            if (!cell.on && (mine || myVoice)) thaw(myBox)
            cell.on = mine || myVoice
            cell.video = mine
        }
        theirPill?.show(context, if (theirOn) rowFrom() else null, rowTitle())
        // Whose pill "theirs" is now (kept while it goes up): no other-chat pill of the same chat beside it.
        theirShownChat = if (theirOn) rowChat() else theirShownChat.takeIf { theirCell?.let { it.on || topMotion.rects.containsKey(LiveLayout.THEIRS) } == true }
        myPill?.show(context, if (mine || myVoice) "" else null, rowTitle())
        // Hands-free (2026-11-29, hen): theirs from their push's beats, mine locked here or in the chat on screen. Only
        // said to the pills here: the handset itself shows as far as each pill's frame has it (LiveRect.mark), so it
        // comes with the frame's widening and a pill sent away goes up as it looked, handset and all (hen: "fix
        // animations"; at Stop it had vanished at once and the pill went up wide and empty).
        val theirFree = theirOn && (theirTalker(context)?.handsFree == true || out?.theirHandsFree == true)
        val myFree = myVoice && (voiceLock || out?.myHandsFree == true)
        theirPill?.handsFree = theirFree
        myPill?.handsFree = myFree
        // Each timer from its own hands-free start (HandsFreeClock.single).
        // Every timer the chat's one call time (TalkUiState.callSince; 2026-11-30, hen: "it should respect the first
        // timer that started, that's the call time"), the same as the chat's and the call screen's.
        val call = rowChat()?.let { messagingState(context).value.talk.callSince[it] } ?: 0L
        theirPill?.timerSince = call.takeIf { it > 0 } ?: theirTalker(context)?.handsFreeSince?.takeIf { it > 0 } ?: out?.theirHandsFreeSince ?: 0L
        theirPill?.timerFallback = theirSince()
        myPill?.timerSince = call.takeIf { it > 0 } ?: rowChat()?.let { messagingState(context).value.talk.myHandsFreeSince[it] } ?: out?.myHandsFreeSince ?: 0L
        myPill?.timerFallback = mySince()
        // Both hands-free on voice: one pill (theirs grows into it, mine glides in and fades), in the row's one move.
        joinTop(!group && com.chencohen.ptt.talk.live.Joined.of(theirs = theirOn && !theirsVideo && theirFree, mine = myFree))
        if (joinedNow) theirCell?.both?.show(context, rowFrom(), rowTitle())
        // My push urgent: "You · Urgent" in red (2026-11-25, hen).
        val urgentNow = urgent || outside?.myUrgent == true
        myPill?.urgent = urgentNow
        myCell?.edgeColor(if (urgentNow) URGENT else myPill?.ringColor ?: PillRings.MINE_DEFAULT)
        // Their words as they are now, before the pills are measured: a pill comes in at its real width.
        theirPill?.tick(0f)
        myPill?.tick(0f)
        // A group's members; else the other chats talking to me now, each its own pill beside this chat's (2026-11-29,
        // hen: the row shows every live chat), a little fainter than the chosen chat's.
        syncGroup(context, members)
        if (!group) groupCells.values.forEach { it.cell.fade = OTHER_CHAT_FADE }
        // Each ring in its person's bubble colour, the pills in the theme's own (the chat's look; 2026-11-29, hen).
        paintPills(context)
        paintRings(context)
        paintCard(context)
        myCell?.edgeColor(if (urgentNow) URGENT else myPill?.ringColor ?: PillRings.MINE_DEFAULT)
        // Full screen while both are live or a video shows.
        showChip(bothLive(context) || theirCell?.let { it.on && it.video } == true || myCell?.let { it.on && it.video } == true)
        placeTop(context)
        pickPreview()
        main.removeCallbacks(topTick)
        main.post(topTick)
    }

    /** Their video's shape is known (said with their key, or from a first picture, through the room or the clip). */
    private fun theirPictureReady(context: Context): Boolean {
        val talker = theirTalker(context)
        val room = talker?.let { com.chencohen.ptt.talk.LiveTalkVideo.arriving.value["${it.user}.${it.device}"] }
        val said = talker?.let { com.chencohen.ptt.talk.LiveTalkVideo.shapes.value["${it.user}.${it.device}"] }
        return room != null || said != null || pretendShape != null || com.chencohen.ptt.talk.AndroidTalkVideoOut.shown.value != null
    }

    /** The row goes once nothing has been live for a moment. */
    private val hideSoon = Runnable { hideTop() }

    /** Both live: I send while their video plays, or while they wait for my floor. */
    private fun bothLive(context: Context): Boolean {
        // Only while both sides' items show (2026-11-25, hen: "it says that we both are transmitting and I see only
        // myself": the other was only waiting for the floor).
        if (theirCell?.on != true || myCell?.on != true) return false
        // Both items show, so both are live (one to one, both can talk at once since 2026-11-25): voice or video,
        // the room can become the call.
        return chat != null
    }

    /**
     * Where the window's full frame sits on the screen with nothing added (no drag, no anchor, no crop): [topOrigin],
     * read once at the window's first layout and checked again only while nothing has moved the window for a moment
     * ([topTick]). Asked of the window each time, its place lagged a frame or two behind what had just been asked of
     * it (a crop, a step of its glide), and whatever was placed by that jumped (2026-11-29, hen: "fix animations").
     */
    private fun windowAt(): IntArray = intArrayOf(topOrigin[0], topOrigin[1])

    private var topOrigin = intArrayOf(0, 0)
    /** When the window's frame was last asked to change (uptime): its place on the screen is true a moment after. */
    private var topLaidAt = 0L

    /**
     * Where everything in the row rests now (LiveLayout: side by side, centred on the screen, theirs at the language's
     * start side) and the ONE move there (LiveMotion; 2026-11-25, hen: "every combined animation in one move"): a new
     * item drops in from the screen's top edge into its own place while the other glides aside, one leaving goes back
     * up while the other glides to the centre, a pill grows into its box about its own centre. Counted in pixels from
     * the screen's left edge, whatever the language and wherever the system put the window.
     */
    private fun placeTop(context: Context) {
        // Not on screen yet (just added): its first layout calls this again, so the first move is seen from its start.
        if (topWindow?.isLaidOut != true) return
        val theirs = theirCell ?: return
        val mine = myCell ?: return
        val screen = context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds.width().toFloat()
        val window = windowAt()
        val gap = dp(context, 6).toFloat()
        if (groupRow()) return placeGroup(context, mine, screen, window, gap)
        theirs.slides = false
        mine.slides = false
        // Their picture's shape: said with their key, else the first picture's; mine is the camera's, upright.
        val shown = com.chencohen.ptt.talk.AndroidTalkVideoOut.shown.value ?: lastShown
        lastShown = shown
        val rotation = shown?.rotation ?: 0
        val aspect = if (shown != null && shown.width > 0 && shown.height > 0) shown.width.toFloat() / shown.height else 3f / 4f
        val turned = rotation % 180 != 0
        val talker = theirTalker(context)
        val said = talker?.let { com.chencohen.ptt.talk.LiveTalkVideo.shapes.value["${it.user}.${it.device}"] }?.let { it / 1000f }
        val theirShape = roomLive?.aspect ?: said ?: pretendShape ?: if (turned) 1f / aspect else aspect
        val myShape = com.chencohen.ptt.talk.AndroidTalkVideoCapture.HEIGHT.toFloat() / com.chencohen.ptt.talk.AndroidTalkVideoCapture.WIDTH
        fun shape(cell: LiveCell) = if (cell === theirs) theirShape else myShape
        // Reading order: theirs, then mine. On the video card (option A) only the video: my voice push there is said by
        // the one button (the grey crossed microphone).
        val cardKey = videoCardKey()
        val cells = listOf(theirs, mine).filter { it.on && (cardKey == null || it.key == cardKey) }
        val pills = cells.filter { !it.video }.associateWith { it.pillSize(screen.toInt()) }
        // 23.6% of the screen high, all shrunk together only if side by side they'd be wider than the screen
        // (2026-11-25, hen: testbot's box was cut at the edge).
        val h = LiveLayout.boxHeight(
            topHeight(context).toFloat(), cells.filter { it.video }.map { shape(it) }, pills.values.map { it.first.toFloat() },
            screen - dp(context, 40), gap,
        )
        // Each box's inside at its full size, centred in its cell: the growing frame uncovers it.
        if (theirs.on && theirs.video) {
            val w = (h * theirShape).toInt()
            size(theirs.box, w, h.toInt())
            theirs.box.findViewWithTag<View>("video")?.let { v ->
                val (vw, vh) = if (turned) h.toInt() to w else w to h.toInt()
                val lp = v.layoutParams
                if (lp.width != vw || lp.height != vh) {
                    lp.width = vw
                    lp.height = vh
                    v.layoutParams = lp
                }
                v.rotation = rotation.toFloat()
            }
        }
        if (mine.on && mine.video) size(mine.box, (h * myShape).toInt(), h.toInt())
        // Joined: one item, theirs, as wide as the joined pill; mine rests where it does (glides into it).
        val joinedSize = if (joinedNow) theirs.both?.size(screen.toInt()) else null
        val items = cells.filter { joinedSize == null || it !== mine }.map { cell ->
            if (cell.video) LiveItem(cell.key, h * shape(cell), h, true)
            else if (joinedSize != null && cell === theirs) LiveItem(cell.key, joinedSize.first.toFloat(), joinedSize.second.toFloat(), false)
            else pills.getValue(cell).let { (w, ph) -> LiveItem(cell.key, w.toFloat(), ph.toFloat(), false, mark = cell.pill.marked) }
        } + groupCells.values.filter { it.cell.on }.map { g ->
            // The other chats talking to me now (not a group's row): a voice pill each, after this chat's, in the same row
            // and the same move; they come and go with it.
            g.cell.slides = false
            g.cell.pillSize(screen.toInt()).let { (w, ph) -> LiveItem(g.cell.key, w.toFloat(), ph.toFloat(), false, mark = g.cell.pill.marked) }
        }
        // The screen's own left edge and width, as the window sees them.
        val placed = LiveLayout.place(items, screen, gap, topRtl, left = -window[0].toFloat())
        val targets = if (joinedSize != null && mine.on) placed + listOfNotNull(placed[LiveLayout.THEIRS]?.let { LiveLayout.MINE to it }) else placed
        cardFor(context, targets)
        val moved = moveTop(context, targets, window)
        if (moved) Log.i(TAG, "row: " + targets.entries.joinToString { (k, r) -> "$k ${if (r.video > 0f) "video" else "voice"}${if (r.mark > 0f) " hands-free" else ""} x=${r.x.toInt()} w=${r.w.toInt()} h=${r.h.toInt()}" } + " (screen ${screen.toInt()}, window at ${window[0]},${window[1]}, ${if (topRtl) "right to left" else "left to right"})")
    }

    /**
     * The row's ONE move to [targets] (2026-11-25, hen: "every combined animation in one move"): the items in the
     * window (LiveMotion) and the window itself to where they rest ([anchorTop], [topGlide]), begun together and given
     * the same frames. With nothing in the row yet, the window is at its place first, so what comes in drops straight
     * into its own place. True: a move of the items began.
     */
    private fun moveTop(context: Context, targets: Map<String, LiveRect>, window: IntArray): Boolean {
        val goal = anchorGoal(context, targets.values)
        val params = topParams
        if (goal != null && params != null && topMotion.rects.isEmpty() && !topHiding && topTouch?.dragging != true) {
            topGlide.jump(goal.first.toFloat(), goal.second.toFloat())
            if (params.x != goal.first || params.y != goal.second) {
                params.x = goal.first
                params.y = goal.second
                layoutTop()
            }
        }
        // From above the screen's top edge, the shadow too.
        val moved = topMotion.target(
            targets, topDrop(context, goal?.second ?: params?.y ?: 0), dp(context, 16).toFloat(),
            inPlace = inPlace(), away = awayEdge(context, window), from = fromChat(window),
        )
        topRoom.intValue = if (targets.isEmpty()) 0 else window[1] + restTop + targets.values.maxOf { it.bottom }.toInt() + dp(context, 8)
        // The window's goal before its frame is asked for: the frame reaches the screen's top edge from wherever the
        // window is on the way ([topAbove]).
        anchorTop(context)
        showTop()
        touchTop()
        if (topMotion.running || topGlide.running) frames()
        return moved
    }

    /**
     * A group's row (2026-11-25, hen: several talking at once): the members live and mine, the four who spoke last in
     * view (LiveCast), the videos in one row of equal boxes, each picture cropped to fill, the voices' pills under them
     * (face only when the names don't fit), "+N talking · Name" under all; placed by LiveGroupLayout, moved in ONE move
     * by LiveMotion as the one-to-one row is.
     */
    private fun placeGroup(context: Context, mine: LiveCell, screen: Float, window: IntArray, gap: Float) {
        val myShape = com.chencohen.ptt.talk.AndroidTalkVideoCapture.HEIGHT.toFloat() / com.chencohen.ptt.talk.AndroidTalkVideoCapture.WIDTH
        val cells = LinkedHashMap<String, LiveCell>()
        val since = HashMap<String, Long>()
        groupCells.forEach { (k, g) -> if (g.cell.on) { cells[k] = g.cell; since[k] = g.member.since } }
        if (mine.on) {
            cells[LiveLayout.MINE] = mine
            since[LiveLayout.MINE] = mySince()
        }
        val shown = groupCast.update(cells.keys.map { LivePerson(it, since.getValue(it)) })
        val hidden = groupCast.hidden
        val margin = dp(context, 12).toFloat()
        val width = screen - 2 * margin
        val pills = shown.filter { !cells.getValue(it).video }.associateWith { cells.getValue(it).pillSize(screen.toInt()) }
        val slots = shown.map { k ->
            val cell = cells.getValue(k)
            if (cell.video) LiveSlot(k, true) else pills.getValue(k).let { (w, h) -> LiveSlot(k, false, w.toFloat(), h.toFloat(), mark = cell.pill.marked) }
        }
        // "+2 talking · Dana": the newest of those not in view.
        val chip = moreChip
        moreKey = hidden.firstOrNull()?.key
        val chipSize = if (chip != null && moreKey != null) {
            val who = moreKey?.let { k -> if (k == LiveLayout.MINE) context.getString(R.string.talk_panel_you) else groupCells[k]?.member?.user } ?: ""
            val words = context.getString(R.string.talk_more_talking, hidden.size, android.text.BidiFormatter.getInstance().unicodeWrap(who))
            if (chip.text.toString() != words) chip.text = words
            chip.visibility = View.VISIBLE
            chip.measure(View.MeasureSpec.makeMeasureSpec(screen.toInt(), View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            chip.measuredWidth.toFloat() to chip.measuredHeight.toFloat()
        } else null
        val (bw, bh) = LiveGroupLayout.boxSize(slots.count { it.video }, topHeight(context).toFloat(), myShape, width, gap)
        // Each box's inside at the box's own size: the pictures fill it, cropped (equal widths whatever their shapes).
        for (k in shown) {
            val cell = cells.getValue(k)
            cell.slides = true
            if (cell.video) size(cell.box, bw.toInt(), bh.toInt())
        }
        val targets = LiveGroupLayout.place(slots, width, gap, topHeight(context).toFloat(), myShape, topRtl, left = -window[0].toFloat() + margin, chip = chipSize)
        val moved = moveTop(context, targets, window)
        if (moved) Log.i(TAG, "group row: " + targets.entries.joinToString { (k, r) -> "$k ${if (r.video > 0f) "video" else "voice"} x=${r.x.toInt()} y=${r.y.toInt()} w=${r.w.toInt()} h=${r.h.toInt()}" } + " (${hidden.size} more; ${if (topRtl) "right to left" else "left to right"})")
    }

    /** Each cell where the motion has it now, and the chip under them. */
    private fun showTop() {
        val rects = topMotion.rects
        theirCell?.place(rects[LiveLayout.THEIRS], restTop)
        myCell?.place(rects[LiveLayout.MINE], restTop)
        groupCells.forEach { (k, g) -> g.cell.place(rects[k], restTop) }
        moreChip?.let { chip ->
            val r = rects[LiveGroupLayout.MORE]
            if (r == null) {
                if (chip.visibility != View.GONE) chip.visibility = View.GONE
            } else {
                chip.translationX = r.x
                chip.translationY = restTop + r.y
                if (chip.visibility != View.VISIBLE) chip.visibility = View.VISIBLE
            }
        }
        bothChip?.takeIf { it.visibility == View.VISIBLE }?.translationY = restTop + (rects.values.maxOfOrNull { it.bottom } ?: 0f) + dp(topCard?.context ?: return, 8)
        // The card's clock under its video, centred on it, as far as the video is there.
        cardClock?.let { clock ->
            val r = videoCardKey()?.let { rects[it] }?.takeIf { cardVideo && (videoCard()?.clockSince ?: 0L) > 0L }
            if (r == null) {
                if (clock.visibility != View.GONE) clock.visibility = View.GONE
            } else {
                if (clock.visibility != View.VISIBLE) clock.visibility = View.VISIBLE
                clock.translationX = r.centreX - clock.width / 2f
                clock.translationY = restTop + r.bottom + dp(clock.context, 4)
                clock.alpha = r.video.coerceIn(0f, 1f)
            }
        }
    }

    /**
     * What the card holds beside the row's own (option A; FloatingView.card): the talker's face pill on the video's
     * corner, in their ring's colour, and the clock's time. Read on each change and each tick.
     */
    private fun paintCard(context: Context) {
        val card = videoCard()?.takeIf { cardVideo }
        val key = card?.video?.let { if (it.mine) LiveLayout.MINE else LiveLayout.THEIRS }
        val light = lightPage(context)
        for (cell in listOfNotNull(theirCell, myCell)) {
            val on = cell.key == key && card?.face != null
            cell.cornerOn = on
            if (!on) continue
            val voice = if (cell === myCell) myPill else theirPill
            cell.corner.show(context, card!!.face!!, if (card.face!!.isEmpty()) context.getString(R.string.talk_panel_you) else rowTitle())
            cell.corner.ring.color = voice?.ringColor ?: if (cell === myCell) PillRings.MINE_DEFAULT else PillRings.THEIRS_DEFAULT
            cell.corner.ring.cantHear = voice?.face?.ring?.cantHear == true
            cell.cornerRaised(if (light) RAISED_LIGHT else RAISED_DARK)
        }
        cardClock?.let { clock ->
            val since = card?.clockSince ?: 0L
            if (since > 0L) {
                // On the bar's own dark card (BAR) in either theme: white, as the bar's own words.
                clock.setTextColor(Color.WHITE)
                val s = ((System.currentTimeMillis() - since) / 1000).coerceAtLeast(0)
                val t = "%d:%02d".format(s / 60, s % 60)
                if (clock.text.toString() != t) clock.text = t
            }
        }
    }

    /** "Full screen" under the row belongs there now ([showChip]); how far it shows, 0 to 1. */
    private var chipOn = false

    /** The chip is wanted by the row (both live, or a video), whether or not the video card keeps it off. */
    private var chipWanted = false
    private var chipShown = 0f
    private var chipFade: android.animation.ValueAnimator? = null

    /**
     * "Full screen" under the row comes ([on]) or goes: it fades in or out in the row's own 300 ms and curve while it
     * rides under the items ([showTop]), so it is part of their move (2026-11-29, hen: "fix animations"; it had popped
     * in under the pill at once, before the pill grew into the box). Where it counts for the row's place and touches
     * is [chipOn], from the move's first frame.
     */
    private fun showChip(want: Boolean) {
        chipWanted = want
        // Not on the card with a video (option A): the card is the whole of it there.
        val on = want && !cardVideo
        if (chipOn == on) return
        chipOn = on
        val chip = bothChip ?: return
        chipFade?.cancel()
        if (on) chip.visibility = View.VISIBLE
        chipFade = android.animation.ValueAnimator.ofFloat(chipShown, if (on) 1f else 0f).apply {
            duration = 300
            interpolator = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener {
                chipShown = it.animatedValue as Float
                if (bothChip !== chip) return@addUpdateListener
                chip.alpha = chipShown
                if (!chipOn && chipShown <= 0f) chip.visibility = View.GONE
            }
            // Gone with nothing else moving: the window gives up the chip's room now ([cropTop] kept it while it faded).
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (!cancelled && chipFade === animation && topWindow != null && !topHiding && !topMotion.running && !topGlide.running) touchTop()
                }
            })
            start()
        }
    }

    /** The chip's frame in the row where it is now (null: none); measured by hand before its first layout. */
    private fun chipRect(): android.graphics.Rect? {
        val chip = bothChip ?: return null
        val across = topFull?.width() ?: return null
        if (chip.width == 0) chip.measure(View.MeasureSpec.makeMeasureSpec(across, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val w = if (chip.width > 0) chip.width else chip.measuredWidth
        val h = if (chip.height > 0) chip.height else chip.measuredHeight
        if (w <= 0 || h <= 0) return null
        val left = if (chip.width > 0) chip.left else (across - w) / 2
        val top = chip.top + chip.translationY.toInt()
        return android.graphics.Rect(left, top, left + w, top + h)
    }

    private var topFrames = false

    /** A move's frames, in step with the display; the system's animation speed counts (Remove animations: at once). */
    private val topFrame = object : android.view.Choreographer.FrameCallback {
        override fun doFrame(nanos: Long) {
            topFrames = false
            if (topWindow == null) return
            val now = nanos / 1_000_000
            val scale = android.animation.ValueAnimator.getDurationScale()
            topMotion.frame(now, scale)
            // The window's own step of the same move, on the same clock.
            if (topGlide.running) {
                topGlide.frame(now, scale)
                val params = topParams
                if (params != null && topTouch?.dragging != true) {
                    params.x = kotlin.math.round(topGlide.x).toInt()
                    params.y = kotlin.math.round(topGlide.y).toInt()
                    layoutTop()
                }
            }
            showTop()
            // `adb shell setprop log.tag.TalkBubble VERBOSE`: each frame of a move, to check it is one move.
            if (Log.isLoggable(TAG, Log.VERBOSE)) Log.v(TAG, "frame ${nanos / 1_000_000}: " + topMotion.rects.entries.joinToString { (k, r) -> "$k cx=%.1f top=%.1f w=%.1f h=%.1f".format(r.centreX, restTop + r.y, r.w, r.h) })
            if (topMotion.running || topGlide.running) frames() else settled()
        }
    }

    private fun frames() {
        if (topFrames) return
        topFrames = true
        android.view.Choreographer.getInstance().postFrameCallback(topFrame)
    }

    /** A move ended: touches go only to what is there now, and a row asked to go, goes. */
    private fun settled() {
        // Members gone and up out of the row: their cells go.
        groupCells.entries.removeAll { (k, g) ->
            val gone = !g.cell.on && k !in topMotion.rects
            if (gone) dropGroupCell(g)
            gone
        }
        touchTop()
        if (topHiding && topMotion.rects.isEmpty()) removeTop()
    }

    /**
     * Only the items take touches (where they are and where they are going, and the chip), and the window is only as
     * big as they need: the rest goes to the app beneath, which stays usable. Android drops a touch that reaches
     * another app through an overlay's frame, whatever region it takes touches in (2026-11-27, hen: "on floating
     * layout I can't touch anywhere the same height on the screen"), so the window is cut down to the items ([cropTop]).
     */
    private fun touchTop() {
        val window = topWindow?.takeIf { it.isAttachedToWindow } ?: return
        val region = android.graphics.Region()
        // Up to the screen's own top edge, which what comes in and goes out passes through; nothing shows above it.
        val edge = -topAbove()
        for (r in topMotion.rects.values + topMotion.goals.values) {
            region.union(android.graphics.Rect(r.x.toInt(), (restTop + r.y).toInt().coerceAtLeast(edge), (r.x + r.w).toInt() + 1, (restTop + r.bottom).toInt().coerceAtLeast(edge) + 1))
        }
        // The group's "+N talking" chip is one of the rects (LiveGroupLayout.MORE), so it takes touches already.
        // "Full screen": where it is and where it will rest under the items, while it belongs there.
        val chipAt = if (chipOn) chipRect() else null
        if (chipAt != null) {
            region.union(chipAt)
            topMotion.goals.filterKeys { !topMotion.leaving(it) }.values.maxOfOrNull { it.bottom }?.let { bottom ->
                region.union(android.graphics.Rect(chipAt).apply { offsetTo(left, (restTop + bottom).toInt() + dp(window.context, 8)) })
            }
        }
        val crop = cropTop(window.context, region)
        val inWindow = android.graphics.Region(region).also { it.translate(-crop.left, -crop.top) }
        // Only when it changed: setting it asks the window for a layout.
        if (inWindow == touchable) return
        touchable = inWindow
        window.rootSurfaceControl?.setTouchableRegion(inWindow)
    }

    /**
     * How far the screen's top edge is above the window's full frame, where the window is now or where it is going,
     * whichever is lower (0: the frame's top is at the edge, as it is with the videos in their place at the top).
     */
    private fun topAbove(): Int = (windowAt()[1] + maxOf(topParams?.y ?: 0, kotlin.math.round(topGlide.toY).toInt())).coerceAtLeast(0)

    /**
     * The part of the row's full frame the window keeps: what [region] needs, with room for shadows. While items move
     * it only grows (their goals are in [region] from the move's start, so it holds the whole way); at rest it shrinks
     * to them, once. It reaches up to the screen's own top edge wherever the full frame is (above the frame's top when
     * the videos rest lower down), so what comes in or goes out through the top is cut by the screen's edge and by
     * nothing under it (2026-11-29, hen: pills and videos "enter from and leave through the very top edge").
     */
    private fun cropTop(context: Context, region: android.graphics.Region): android.graphics.Rect {
        val full = topFull ?: return android.graphics.Rect()
        val pad = dp(context, 24)
        val want = android.graphics.Rect(region.bounds)
        if (want.isEmpty) want.set(0, 0, 1, 1) else want.inset(-pad, -pad)
        val bounds = android.graphics.Rect(full).also { it.top = -topAbove() }
        if (!want.intersect(bounds)) want.set(0, 0, 1, 1)
        val now = topCrop
        val next = when {
            // Nothing showed (the window just added, or emptied and waiting to go): only what is wanted now.
            now == null || (now.width() <= 1 && now.height() <= 1) -> want
            topMotion.running || topGlide.running || chipFade?.isRunning == true || topTouch?.dragging == true -> android.graphics.Rect(now).also { it.union(want) }
            // At rest: down to the items, unless that only saves a little.
            now.contains(want) && now.width() - want.width() < pad / 3 && now.height() - want.height() < pad / 3 -> now
            // A new frame is always a new size too: Android then puts the window in its new place together with the
            // first picture drawn for it ([layoutTop]). Only moved, the window could be there a frame before the items
            // were shifted in it.
            want.width() != now.width() || want.height() != now.height() -> want
            else -> android.graphics.Rect(now).also { it.union(want) }
        }
        if (next != now) {
            topCrop = next
            layoutTop()
        }
        return next
    }

    /**
     * The row's window where [topParams] puts its full frame, cut to [topCrop] ([topShift] keeps the items in place).
     * The window's new frame and the items' shift in it show in the same frame: the window never plays Android's own
     * move animation ([addTop], setCanPlayMoveAnimation), and a window like that, given a new size, is put in its new
     * place by Android together with the first picture drawn at that size, which is the one with the new shift.
     */
    private fun layoutTop() {
        val window = topWindow ?: return
        val params = topParams ?: return
        val real = topReal ?: return
        val full = topFull ?: return
        val crop = topCrop ?: full
        topShift?.let {
            it.translationX = -crop.left.toFloat()
            it.translationY = -crop.top.toFloat()
        }
        val x = params.x + crop.left
        val y = params.y + crop.top
        if (real.x == x && real.y == y && real.width == crop.width() && real.height == crop.height()) return
        real.x = x
        real.y = y
        real.width = crop.width()
        real.height = crop.height()
        topLaidAt = android.os.SystemClock.uptimeMillis()
        runCatching { window.context.getSystemService(WindowManager::class.java).updateViewLayout(window, real) }
    }

    /**
     * Where the system really keeps the window, looked at only while nothing has asked it to move for a moment (its
     * place lags behind what was just asked of it): if that isn't where [topOrigin] has it, the row is placed by the
     * true one from now on.
     */
    private fun checkOrigin(window: View): Boolean {
        val real = topReal ?: return false
        if (topMotion.running || topGlide.running || topTouch?.dragging == true || !window.isAttachedToWindow) return false
        if (android.os.SystemClock.uptimeMillis() - topLaidAt < 600) return false
        val at = IntArray(2).also { window.getLocationOnScreen(it) }
        val x = at[0] - real.x
        val y = at[1] - real.y
        if (x == topOrigin[0] && y == topOrigin[1]) return false
        Log.i(TAG, "top row: the window's own place is $x,$y, not ${topOrigin[0]},${topOrigin[1]}")
        topOrigin = intArrayOf(x, y)
        return true
    }

    private var topReal: WindowManager.LayoutParams? = null
    private var topShift: FrameLayout? = null
    private var topFull: android.graphics.Rect? = null
    private var topCrop: android.graphics.Rect? = null

    private var touchable: android.graphics.Region? = null

    private var topParams: WindowManager.LayoutParams? = null

    private fun size(v: View, w: Int, h: Int) {
        val lp = v.layoutParams
        if (lp.width != w || lp.height != h) {
            lp.width = w
            lp.height = h
            v.layoutParams = lp
        }
    }

    /** The tags' time, the pictures' sources and shape, while the row shows. */
    private val topTick = object : Runnable {
        override fun run() {
            val window = topWindow ?: return
            if (topHiding) return
            // Someone's "can hear" changed while they show: their ring follows; the card's clock ticks.
            paintRings(window.context)
            paintCard(window.context)
            // Who only, at the box's top centre, no time (2026-11-25, hen).
            theirTag?.text = android.text.BidiFormatter.getInstance().unicodeWrap(rowTitle())
            useRoomVideo(window.context)
            showTheirFace(window.context)
            useGroupVideo(window.context)
            // Who is live in the group changed (Talk's talking): the row follows.
            if (groupRow() && groupMembers(window.context).map { it.key to it.video } != groupCells.filterValues { it.cell.on && it.goneAt == 0L }.map { (k, g) -> k to g.cell.video }) refreshTop(window.context)
            // The other chats talking to me changed (one started or stopped): the row follows.
            // As sets: their order isn't a change (it had refreshed the row every 250 ms, its pills flipping).
            else if (!groupRow() && otherChatsLive(window.context).map { it.key }.toSet() != groupCells.filterValues { it.cell.on && it.goneAt == 0L }.keys) refreshTop(window.context)
            // Their picture's shape came while their pill waited for it: now the pill grows into the box.
            if (theirVideoWanted() && theirCell?.let { it.on && !it.video } == true && theirPictureReady(window.context)) refreshTop(window.context)
            pickPreview()
            myTag?.text = "● " + window.context.getString(R.string.talk_panel_you)
            checkOrigin(window)
            // A pill's words got wider, their picture's shape changed: everything to its place again.
            placeTop(window.context)
            main.postDelayed(this, 250)
        }
    }

    /** The voice pills' rings glow with the voice, theirs and mine, and their times count. */
    private val topPulse = object : Runnable {
        override fun run() {
            if (topWindow == null) return
            theirPill?.tick(com.chencohen.ptt.talk.TalkAudio.playLevel)
            // My push still connecting (its room isn't ready; 2026-11-27, hen: shown in the pill, without words, nothing
            // spinning): my pill and its frame in still grey dashes, no time, until the push is live.
            val connecting = topWindow?.context?.let { c -> messagingState(c).value.talk.own?.takeIf { it.chat == chat }?.connecting } == true
            val marked = myPill?.marked
            myPill?.connecting = connecting
            myCell?.connecting(connecting)
            // Live now, and hands-free: the handset comes in, its pill widening for it, in one move.
            if (myPill?.marked != marked && !topHiding) topWindow?.context?.let { placeTop(it) }
            myPill?.tick(com.chencohen.ptt.talk.TalkAudio.micLevel)
            theirCell?.both?.tick(com.chencohen.ptt.talk.TalkAudio.playLevel, com.chencohen.ptt.talk.TalkAudio.micLevel, joinedSince())
            groupCells.values.forEach { it.cell.pill.tick(com.chencohen.ptt.talk.TalkAudio.playLevel) }
            main.postDelayed(this, 60)
        }
    }

    /** Their face in their box until its first picture comes (room or clip), then gone. */
    private fun showTheirFace(context: Context) {
        val faceView = theirFace ?: return
        val picture = roomLive != null || com.chencohen.ptt.talk.AndroidTalkVideoOut.shown.value != null
        faceView.visibility = if (picture) View.GONE else View.VISIBLE
        val who = rowFrom().takeIf { it.isNotEmpty() } ?: return
        if (picture || theirFaceOf == who) return
        theirFaceOf = who
        Log.i(TAG, "their face until the first picture ($who)")
        val app = context.applicationContext as? TalkApp ?: return
        app.scope.launch {
            // In a process just woken the faces' list may not be published yet: waited for a moment, then the picture
            // is read directly.
            val id = kotlinx.coroutines.withTimeoutOrNull(1_000) { com.chencohen.ptt.ui.face.Faces.ids(app).first { it.containsKey(who) } }?.get(who) ?: "-"
            val bitmap = runCatching { com.chencohen.ptt.ui.face.Faces.load(app, who, id) }.getOrNull() ?: run { Log.i(TAG, "no face for $who"); return@launch }
            main.post { if (theirFace === faceView) faceView.setImageBitmap(bitmap.asAndroidBitmap()) }
        }
    }

    /** Their video through the talk room while its frames come, else the clip's (never both). */
    private fun useRoomVideo(context: Context) {
        val box = theirBox ?: return
        val talker = theirTalker(context)
        val live = talker?.let { com.chencohen.ptt.talk.LiveTalkVideo.arriving.value["${it.user}.${it.device}"] }?.takeIf { theirVideoWanted() }
        roomLive = live
        if (live != null && roomTrack !== live.track) {
            dropRoomVideo()
            val r = io.livekit.android.renderer.TextureViewRenderer(context)
            if (!com.chencohen.ptt.talk.LiveTalkVideo.initRenderer(r)) return
            r.setScalingType(livekit.org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FILL)
            box.addView(r, 1, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            live.track.addRenderer(r)
            roomRenderer = r
            roomTrack = live.track
            box.findViewWithTag<View>("video")?.visibility = View.INVISIBLE
            thaw(box)
        } else if (live == null && roomTrack != null) {
            // Their track went (the burst ended): its last picture stays while their box is still there.
            freeze(box, roomRenderer, theirTag)
            dropRoomVideo()
            box.findViewWithTag<View>("video")?.visibility = View.VISIBLE
        }
    }

    /**
     * [box] keeps the picture [from] shows now, over whatever its video views turn to (2026-11-25, hen: "when stopping
     * video the camera turns black and then slides up"): put just under [above], the box's tag.
     */
    private fun freeze(box: FrameLayout?, from: android.view.TextureView?, above: View?) {
        box ?: return
        if (box.findViewWithTag<View>("frozen") != null) return
        val picture = runCatching { from?.takeIf { it.isAvailable && it.width > 0 && it.height > 0 }?.bitmap }.getOrNull() ?: return
        val still = ImageView(box.context).apply {
            tag = "frozen"
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageBitmap(picture)
        }
        val at = above?.let { box.indexOfChild(it) }?.takeIf { it >= 0 } ?: box.childCount
        box.addView(still, at, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    /** My box keeps its last picture: the room's while it read the camera, else the camera's own preview. */
    private fun freezeMine() = freeze(myBox, myRoomRenderer ?: myBox?.getChildAt(0) as? android.view.TextureView, myFace ?: myTag)

    /** My box keeps its last picture only when nothing live feeds it (the room's track goes on reading the camera). */
    private fun freezeMineUnlessLive() {
        if (myRoomTrack == null) freezeMine()
    }

    /** [box]'s picture fades to black over the slide's length, under [above] (the tag); thaw takes it away. */
    private fun fadeToBlack(box: FrameLayout?, above: View?) {
        box ?: return
        if (box.findViewWithTag<View>("fade") != null) return
        val black = View(box.context).apply {
            tag = "fade"
            setBackgroundColor(android.graphics.Color.BLACK)
            alpha = 0f
        }
        val at = above?.let { box.indexOfChild(it) }?.takeIf { it >= 0 } ?: box.childCount
        box.addView(black, at, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        black.animate().alpha(1f).setDuration(300).start()
    }

    /** [box] shows its live picture again. */
    private fun thaw(box: FrameLayout?) {
        box?.findViewWithTag<View>("frozen")?.let { box.removeView(it) }
        box?.findViewWithTag<View>("fade")?.let { box.removeView(it) }
    }

    private fun dropRoomVideo() {
        val r = roomRenderer ?: return
        roomTrack?.removeRenderer(r)
        (r.parent as? android.view.ViewGroup)?.removeView(r)
        r.release()
        roomRenderer = null
        roomTrack = null
    }

    /** The row's window, once (true: it is there). Nothing shows in it until [placeTop] brings the items in. */
    // Left, not start: the cells are placed by their left edge whatever the language (LiveLayout).
    @SuppressLint("ClickableViewAccessibility", "RtlHardcoded")
    private fun addTop(context: Context): Boolean {
        if (topWindow != null) return true
        // New cells: painted afresh (paintPills).
        paintedFor = null
        readPlaces(context)
        val wm = context.getSystemService(WindowManager::class.java)
        fun dp(v: Int) = dp(context, v)
        val bars = wm.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout())
        // An overlay window may be told no insets (2026-11-25, hen: the box sat over the status bar): the status bar's
        // own height then.
        val statusTop = maxOf(bars.top, statusBarHeight(context))
        // Just under the status bar (2026-11-24, hen: "enter from the edge of the screen and start just below the
        // notification bar").
        restTop = statusTop + dp(2)
        // The language's order (theirs at its start side: the right in Hebrew, the left in English), decided here once
        // and said outright to everything below; no view in the row takes its direction from where it happens to sit.
        val rtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        topRtl = rtl
        val inside = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        fun tag() = TextView(context).apply {
            textDirection = View.TEXT_DIRECTION_LOCALE
            setTextColor(Color.WHITE)
            textSize = 12f
            maxLines = 1
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(0x80000000.toInt()) }
        }
        fun tagAt() = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) }
        // Their video, drawn in step with the voice (AndroidTalkVideoOut); the same decoder moves to the chat on a tap.
        val theirs = FrameLayout(context).apply {
            layoutDirection = inside
            addView(
                android.view.TextureView(context).apply {
                    tag = "video"
                    surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(texture: android.graphics.SurfaceTexture, width: Int, height: Int) {
                            videoSurface = android.view.Surface(texture).also { com.chencohen.ptt.talk.AndroidTalkVideoOut.attach(it) }
                        }

                        override fun onSurfaceTextureSizeChanged(texture: android.graphics.SurfaceTexture, width: Int, height: Int) {}
                        override fun onSurfaceTextureDestroyed(texture: android.graphics.SurfaceTexture): Boolean {
                            videoSurface?.let { com.chencohen.ptt.talk.AndroidTalkVideoOut.detach(it); it.release() }
                            videoSurface = null
                            return true
                        }

                        override fun onSurfaceTextureUpdated(texture: android.graphics.SurfaceTexture) {}
                    }
                },
                FrameLayout.LayoutParams(dp(120), dp(160), Gravity.CENTER),
            )
            // Their face, large, until the first picture (2026-11-25, hen: the box is never black).
            theirFace = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            addView(theirFace, FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER))
            theirTag = tag()
            addView(theirTag, tagAt())
        }
        // Mine while I send video: "● You · LIVE 0:03".
        val mine = FrameLayout(context).apply {
            layoutDirection = inside
            addView(ownTexture(context) { s -> mySurface = s }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            // My face, large, until my camera's picture comes (never a black box).
            myFace = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER; visibility = View.GONE; setBackgroundColor(Color.BLACK) }
            addView(myFace, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT).apply { setMargins(0, dp(40), 0, dp(40)) })
            myTag = tag()
            addView(myTag, tagAt())
        }
        val theirVoice = VoicePill(context, mine = false, rtl = rtl)
        val myVoice = VoicePill(context, mine = true, rtl = rtl)
        // One cell a side: a voice pill that grows into a video box and back (teal theirs, coral mine).
        val both = JoinedPill(context, rtl)
        val theirItem = LiveCell(context, LiveLayout.THEIRS, PillRings.THEIRS_DEFAULT, theirVoice, theirs, both).also { it.tag = theirTag }
        val myItem = LiveCell(context, LiveLayout.MINE, PillRings.MINE_DEFAULT, myVoice, mine).also { it.tag = myTag }
        // The stage: as large as the window, its children put by their left edge and top (never start or end).
        val stage = FrameLayout(context).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            clipChildren = false
            clipToPadding = false
            addView(theirItem.view, FrameLayout.LayoutParams(0, 0, Gravity.TOP or Gravity.LEFT))
            addView(myItem.view, FrameLayout.LayoutParams(0, 0, Gravity.TOP or Gravity.LEFT))
        }
        // "⤢ Full screen" under the boxes (2026-11-27, hen: it's not "make it a call", two people talking already is
        // one; "'Full screen' is enough"): a tap opens the same live talk full screen in the app, nothing dialled, me
        // muted there; shrinking it brings this floating layout back.
        val chip = TextView(context).apply {
            visibility = View.GONE
            alpha = 0f
            text = "⤢  " + context.getString(R.string.talk_full_screen)
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0xF2191D1C.toInt()); setStroke(dp(1), TEAL) }
            setOnClickListener {
                val chat = rowChat() ?: return@setOnClickListener
                // Live now: the same press goes on in full screen, my microphone (and camera) still on (2026-11-27,
                // hen); this window only stops holding it.
                val mic = talking && this@TalkBubble.chat == chat
                val camera = mic && sendingVideo
                if (mic) letGoOfPress(context)
                else if (talking) {
                    locked = false
                    endTalk(context, send = true)
                }
                com.chencohen.ptt.ui.calls.LiveFull.open(chat, fromFloating = true, mic = mic, camera = camera)
                openChat(context, chat)
                if (outside != null) QuickReplyWindow.close(context)
                dismissNow()
            }
        }
        stage.addView(chip, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        // A group's "+2 talking · Dana" (2026-11-25, hen): a tap brings Dana into view in the quietest one's place.
        val more = TextView(context).apply {
            visibility = View.GONE
            textDirection = View.TEXT_DIRECTION_LOCALE
            setTextColor(Color.WHITE)
            textSize = 13f
            maxLines = 1
            elevation = 6 * resources.displayMetrics.density
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0xF2191D1C.toInt()) }
            setOnClickListener {
                val key = moreKey ?: return@setOnClickListener
                groupCast.choose(key, System.currentTimeMillis())
                placeTop(context)
            }
        }
        stage.addView(more, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.LEFT))
        // The row as wide as the screen in [shift], which the window shows only the part of that holds the items
        // ([cropTop]).
        val fullHeight = restTop + statusTop + topHeight(context) + dp(176)
        val shift = FrameLayout(context).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            clipChildren = false
            addView(stage, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        val holder = FrameLayout(context).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            clipChildren = false
            addView(shift, FrameLayout.LayoutParams(wm.currentWindowMetrics.bounds.width(), fullHeight, Gravity.TOP or Gravity.LEFT))
        }
        val params = WindowManager.LayoutParams(
            // As wide as the screen and tall enough for the tallest row, once: nothing that shows in it moves or
            // resizes the window (2026-11-25, hen: "symmetrical, in one move"; a window resizing each frame nudged the
            // items). Only the items take touches ([touchTop]).
            WindowManager.LayoutParams.MATCH_PARENT,
            // A group's: the boxes' row, the pills' and the chip under them.
            fullHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = 0
            y = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            fitInsetsTypes = 0
            // The window's frame follows the items ([cropTop]) and where the videos rest ([anchorTop]). Android slides
            // a window whose place changed (its own "move animation", some 250 ms on its own curve), while the items
            // in it are already shifted for the new frame: at every change what showed jumped by the change and slid
            // back, and the window's edge, still on its way, cut what was coming in or going out along a straight line
            // (2026-11-29, hen's recording: the pill drifting in from the side, jumping 41 px as it settled and again
            // as it left, cut flat under the status bar; the same in QuickReplyWindow, 2026-11-26). Never: its moves
            // are the row's own. Without that animation Android also puts a resized window in its new place together
            // with the first picture drawn for it ([layoutTop]).
            setCanPlayMoveAnimation(false)
            title = "Talk video"
        }
        val touch = TopTouch(context, wm, holder, params)
        topTouch = touch
        theirItem.view.setOnTouchListener(touch)
        myItem.view.setOnTouchListener(touch)
        val real = WindowManager.LayoutParams().apply { copyFrom(params) }
        try {
            wm.addView(holder, real)
        } catch (e: Exception) {
            Log.w(TAG, "can't show the top row", e)
            return false
        }
        topParams = params
        topReal = real
        topShift = shift
        topFull = android.graphics.Rect(0, 0, wm.currentWindowMetrics.bounds.width(), fullHeight)
        topCrop = null
        topOrigin = intArrayOf(0, 0)
        topGlide.jump(0f, 0f)
        chipFade?.cancel()
        chipOn = false
        chipWanted = false
        chipShown = 0f
        topWindow = holder
        topCard = stage
        theirCell = theirItem
        myCell = myItem
        theirPill = theirVoice
        myPill = myVoice
        theirBox = theirs
        myBox = mine
        bothChip = chip
        moreChip = more
        // The card's call clock (option A): under the video, the pills' timer type, the page's text.
        cardClock = TextView(context).apply {
            visibility = View.GONE
            setTextColor(Color.WHITE)
            textSize = 11.5f
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 600, false)
            fontFeatureSettings = "tnum"
            includeFontPadding = false
            maxLines = 1
        }.also { stage.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.LEFT)) }
        topHiding = false
        // Wherever the system put the window (the S25 drew it at the screen's very top, under the status bar;
        // 2026-11-25), the items rest just below the status bar and are centred on the screen: at the window's first
        // layout, with its full frame where it was asked for and nothing moved or cut yet, where it really is is
        // taken into the places ([topOrigin]). Only then: later its place lags behind what was just asked of it
        // ([windowAt]; [checkOrigin] looks again while it rests).
        var first = true
        holder.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            if (topWindow !== holder || !first) return@addOnLayoutChangeListener
            first = false
            val at = IntArray(2).also { holder.getLocationOnScreen(it) }
            topOrigin = intArrayOf(at[0] - real.x, at[1] - real.y)
            val low = statusTop + dp(2) - (topOrigin[1] + restTop)
            if (low > 0) restTop += low
            Log.i(TAG, "top row: window at ${topOrigin[0]},${topOrigin[1]}, ${right - left} wide, rests at ${topOrigin[1] + restTop}, status bar $statusTop, ${if (rtl) "right to left" else "left to right"}")
            holder.post { if (topWindow === holder && !topHiding) placeTop(context) }
        }
        main.removeCallbacks(topPulse)
        main.post(topPulse)
        // My own face, for my box while it waits for my camera's picture.
        (context.applicationContext as? TalkApp)?.let { app ->
            app.scope.launch {
                val id = kotlinx.coroutines.withTimeoutOrNull(1_000) { com.chencohen.ptt.ui.face.Faces.ids(app).first { it.containsKey("") } }?.get("") ?: "-"
                val bitmap = runCatching { com.chencohen.ptt.ui.face.Faces.load(app, "", id) }.getOrNull() ?: return@launch
                main.post { if (topWindow === holder) myFace?.setImageBitmap(bitmap.asAndroidBitmap()) }
            }
        }
        return true
    }

    /**
     * Drag moves the videos, and where they are let go they stay ([droppedVideos]: the top, the bottom, or where they
     * were, beside the bar when that is its place; 2026-11-27, hen: "make the video also to be dragged"); a swipe up at
     * the top puts them away (until their next burst); a tap opens the chat.
     */
    private class TopTouch(val context: Context, val wm: WindowManager, val window: View, val params: WindowManager.LayoutParams) : View.OnTouchListener {
        private var x0 = 0f
        private var y0 = 0f
        private var px = 0
        private var py = 0
        private var moved = false
        private var t0 = 0L
        private var atTop = false
        /** A drag is moving the window now: nothing else moves it meanwhile. */
        var dragging = false

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x0 = e.rawX
                    y0 = e.rawY
                    topGlide.stop()
                    px = params.x
                    py = params.y
                    moved = false
                    t0 = System.currentTimeMillis()
                    atTop = (videosNow()?.top ?: 0f) < floatScreen(context).topInset + dp(context, 40)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - x0
                    val dy = e.rawY - y0
                    if (!moved && kotlin.math.hypot(dx, dy) > slop) {
                        moved = true
                        dragging = true
                    }
                    if (moved) {
                        params.x = px + dx.toInt()
                        params.y = py + dy.toInt()
                        // Let go, it glides on from here.
                        topGlide.jump(params.x.toFloat(), params.y.toFloat())
                        layoutTop()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val dy = e.rawY - y0
                    val fast = System.currentTimeMillis() - t0 < 400
                    dragging = false
                    val now = videosNow()
                    when {
                        !moved -> if (e.actionMasked == MotionEvent.ACTION_UP) rowChat()?.let { intoChat(context, it) }
                        // Flicked up from the top, or dragged up past the screen's top: put away.
                        (atTop && fast && dy < -dp(context, 40)) || (now != null && now.top < floatScreen(context).topInset - dp(context, 24)) -> {
                            topPutAway = true
                            hideTop()
                        }
                        now != null -> droppedVideos(context, now)
                    }
                }
            }
            return true
        }
    }

    /** A group member's cell: their pill or box, their face until a picture comes through the room, their name. */
    private class GroupCell(val cell: LiveCell, val face: ImageView, val tag: TextView, var member: GroupMember) {
        var renderer: io.livekit.android.renderer.TextureViewRenderer? = null
        var track: io.livekit.android.room.track.VideoTrack? = null
        /** When their push ended (0: live): kept [BURST_HOLD_MS], so voice turning into video is one cell that grows. */
        var goneAt = 0L
    }

    private var groupHoldApp: Context? = null

    /** A member's push ended a moment ago and no other of theirs followed: now their cell goes. */
    private val groupHold = Runnable { groupHoldApp?.let { refreshTop(it) } }

    /** The group's cells as [members] are now: new ones made, gone ones held a moment, then let go (up and out). */
    private fun syncGroup(context: Context, members: List<GroupMember>) {
        val stage = topCard ?: return
        val now = System.currentTimeMillis()
        val keys = members.map { it.key }.toSet()
        for (m in members) {
            val g = groupCells[m.key] ?: addGroupCell(context, stage, m).also { groupCells[m.key] = it }
            if (!g.cell.on) thaw(g.cell.box)
            g.member = m
            g.goneAt = 0L
            g.cell.on = true
            g.cell.video = m.video
            g.cell.pill.show(context, m.user, m.user)
            g.cell.pill.handsFree = m.handsFree
            g.cell.pill.timerSince = callSinceOf(context, g.member.key) ?: m.handsFreeSince
            g.cell.pill.timerFallback = m.since
            g.cell.pill.tick(0f)
            val name = android.text.BidiFormatter.getInstance().unicodeWrap(m.user)
            if (g.tag.text.toString() != name) g.tag.text = name
        }
        for ((k, g) in groupCells) {
            if (k in keys || !g.cell.on) continue
            if (g.goneAt == 0L) {
                g.goneAt = now
                groupHoldApp = context.applicationContext
                main.removeCallbacks(groupHold)
                main.postDelayed(groupHold, BURST_HOLD_MS)
            } else if (now - g.goneAt >= BURST_HOLD_MS - 50) {
                // Up and out, its picture fading to black in the same move (as theirs one to one).
                if (g.cell.video) {
                    freeze(g.cell.box, g.renderer, g.tag)
                    fadeToBlack(g.cell.box, g.tag)
                }
                g.cell.on = false
            }
        }
    }

    /** A member's cell, in the row's stage (not in view until placed). */
    @SuppressLint("ClickableViewAccessibility", "RtlHardcoded")
    private fun addGroupCell(context: Context, stage: FrameLayout, m: GroupMember): GroupCell {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val face = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val tag = TextView(context).apply {
            textDirection = View.TEXT_DIRECTION_LOCALE
            setTextColor(Color.WHITE)
            textSize = 12f
            maxLines = 1
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(0x80000000.toInt()) }
        }
        val box = FrameLayout(context).apply {
            layoutDirection = if (topRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setBackgroundColor(Color.BLACK)
            // Their face, large, until a picture comes through the room (never a black box); their letter until the face
            // is read, or if they have none.
            addView(TextView(context).apply {
                setTag("letter")
                text = m.user.take(1).uppercase()
                setTextColor(Color.WHITE)
                textSize = 28f
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33FFFFFF) }
            }, FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER))
            addView(face, FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER))
            addView(tag, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) })
        }
        val cell = LiveCell(context, m.key, PillRings.THEIRS_DEFAULT, VoicePill(context, mine = false, rtl = topRtl), box).also { it.tag = tag }
        // Under the chip, so the chip stays on top.
        stage.addView(cell.view, (stage.indexOfChild(moreChip).takeIf { it >= 0 } ?: stage.childCount), FrameLayout.LayoutParams(0, 0, Gravity.TOP or Gravity.LEFT))
        topTouch?.let { cell.view.setOnTouchListener(it) }
        val g = GroupCell(cell, face, tag, m)
        (context.applicationContext as? TalkApp)?.let { app ->
            app.scope.launch {
                val id = kotlinx.coroutines.withTimeoutOrNull(1_000) { com.chencohen.ptt.ui.face.Faces.ids(app).first { it.containsKey(m.user) } }?.get(m.user) ?: "-"
                val bitmap = runCatching { com.chencohen.ptt.ui.face.Faces.load(app, m.user, id) }.getOrNull() ?: return@launch
                main.post {
                    face.setImageBitmap(bitmap.asAndroidBitmap())
                    box.findViewWithTag<View>("letter")?.visibility = View.GONE
                }
            }
        }
        return g
    }

    /** Each member's picture through the room while it comes (their face until then, and after). */
    private fun useGroupVideo(context: Context) {
        val arriving = com.chencohen.ptt.talk.LiveTalkVideo.arriving.value
        for ((k, g) in groupCells) {
            val live = arriving[k]?.takeIf { g.cell.on }
            if (live != null && g.track !== live.track) {
                dropGroupVideo(g)
                val r = io.livekit.android.renderer.TextureViewRenderer(context)
                if (!com.chencohen.ptt.talk.LiveTalkVideo.initRenderer(r)) continue
                r.setScalingType(livekit.org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                g.cell.box.addView(r, 1, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                live.track.addRenderer(r)
                g.renderer = r
                g.track = live.track
                thaw(g.cell.box)
            } else if (live == null && g.track != null) {
                freeze(g.cell.box, g.renderer, g.tag)
                dropGroupVideo(g)
            }
            g.face.visibility = if (g.renderer != null) View.GONE else View.VISIBLE
            g.cell.box.findViewWithTag<View>("letter")?.let { if (g.renderer != null || g.face.drawable != null) it.visibility = View.GONE else it.visibility = View.VISIBLE }
        }
    }

    private fun dropGroupVideo(g: GroupCell) {
        val r = g.renderer ?: return
        runCatching { g.track?.removeRenderer(r) }
        (r.parent as? android.view.ViewGroup)?.removeView(r)
        r.release()
        g.renderer = null
        g.track = null
    }

    private fun dropGroupCell(g: GroupCell) {
        dropGroupVideo(g)
        (g.cell.view.parent as? android.view.ViewGroup)?.removeView(g.cell.view)
    }

    /** Every item goes back up through the screen's top edge, in one move; then the window goes. */
    private fun hideTop() {
        val window = topWindow ?: return
        if (topHiding) return
        topHiding = true
        main.removeCallbacks(topTick)
        theirCell?.on = false
        myCell?.on = false
        groupCells.values.forEach { it.cell.on = false }
        showChip(false)
        topRoom.intValue = 0
        // The window stays where it is on the screen while they go.
        topGlide.stop()
        topMotion.target(emptyMap(), topDrop(window.context))
        if (topMotion.running) frames() else removeTop()
    }

    private fun removeTop() {
        val window = topWindow ?: return
        topWindow = null
        main.removeCallbacks(topTick)
        main.removeCallbacks(topPulse)
        topMotion.clear()
        topGlide.jump(0f, 0f)
        chipFade?.cancel()
        chipFade = null
        chipOn = false
        chipWanted = false
        chipShown = 0f
        touchable = null
        topRoom.intValue = 0
        videoSurface?.let { com.chencohen.ptt.talk.AndroidTalkVideoOut.detach(it) }
        videoSurface = null
        dropRoomVideo()
        dropMyRoomVideo()
        roomLive = null
        topCard = null
        topParams = null
        topReal = null
        topShift = null
        topFull = null
        topCrop = null
        theirCell = null
        myCell = null
        theirBox = null
        theirTag = null
        theirFace = null
        theirFaceOf = null
        myBox = null
        myTag = null
        myFace = null
        theirPill = null
        myPill = null
        bothChip = null
        groupCells.values.forEach { dropGroupCell(it) }
        groupCells.clear()
        groupCast = LiveCast()
        moreChip = null
        moreKey = null
        topTouch = null
        topHiding = false
        runCatching { window.context.getSystemService(WindowManager::class.java).removeView(window) }
    }

    /**
     * One side's item in the row (2026-11-25, hen: "the voice pill should transform to a video box"): ONE view whose
     * frame is the voice pill or the video box and grows from one into the other about its centre, its corners, colour
     * and inside changing with it: the pill's face and words fade as the box's picture and tag show. It never leaves
     * and comes back for that. Put by its left edge and top (LiveMotion's frame), never by start or end.
     */
    private class LiveCell(context: Context, val key: String, color: Int, val pill: VoicePill, val box: FrameLayout, val both: JoinedPill? = null) {
        val view = FrameLayout(context)
        /** How far this cell shows the joined pill instead of its own (theirs, both hands-free; 2026-11-29, hen). */
        var merge = 0f
        /** How far this cell shows at all: mine fades as it glides into theirs, the joined pill. */
        var fade = 1f
        /** In the row now; as a video box (else a voice pill). */
        var on = false
        var video = false
        /**
         * In a group's row: a frame narrower than its pill (face only: the names don't fit) keeps the face, at the
         * language's start side, in view, the pill sliding to that edge and the frame covering the words.
         */
        var slides = false
        /** The box's tag (who): it keeps under the frame's top edge while the frame is smaller than the box. */
        var tag: View? = null

        /**
         * On the top-docked card's video (option A): the talker's face pill on the video's bottom corner at the start
         * side, left whatever the language (the row is laid out left to right). It shows as far as the frame is a box.
         */
        val corner = FaceRing(context)
        private val cornerPill = FrameLayout(context).apply {
            visibility = View.GONE
            alpha = 0f
            elevation = 4 * context.resources.displayMetrics.density
            background = GradientDrawable().apply { cornerRadius = PILL_CORNER_DP * context.resources.displayMetrics.density; setColor(RAISED_DARK) }
        }

        /** The card's face pill is on (and its pill's grey, the theme's raised colour). */
        var cornerOn = false
        fun cornerRaised(color: Int) = (cornerPill.background as? GradientDrawable)?.setColor(color)
        /** The pill's own width now (with its handset only when it has one), and with the handset's room, last measured. */
        private var pillW = 0
        private var pillFull = 0
        private val density = context.resources.displayMetrics.density
        private val fill = GradientDrawable()
        private val edge = GradientDrawable()
        private var radius = -1f

        /** Its outline's colour: the person's bubble colour (PillRings), mine red while my push is urgent (2026-11-25, hen). */
        fun edgeColor(color: Int) {
            if (edgeInk == color) return
            edgeInk = color
            drawEdge()
        }

        private var edgeInk = color

        /** The outline's strength: whole on a pill, fainter as it grows into a box (the chat's, 1 - 0.6 of the way). */
        private var edgeAlpha = 1f

        /**
         * The pill's own fill, the chat's (the page's raised colour in the theme: 2026-11-29, hen: "the pills on
         * floating and in chat should look the same"), and the outline's dashes' grey (the page's Muted).
         */
        var raised = RAISED_DARK
        var dashInk = DASH_INK
            set(value) {
                if (field == value) return
                field = value
                drawEdge()
            }

        /** How far the outline's dashes have joined into its line: 0 while my push connects, 1 otherwise. */
        private var joined = 1f
        private var connectingNow = false
        private var joining: android.animation.ValueAnimator? = null

        /**
         * My push still connects ([on]): the outline in still grey dashes (6 dp of every 11), which lengthen until they
         * meet and take its colour when the push is live, in one 300 ms move. Nothing turns.
         */
        fun connecting(on: Boolean) {
            if (connectingNow == on) return
            connectingNow = on
            joining?.cancel()
            joining = android.animation.ValueAnimator.ofFloat(joined, if (on) 0f else 1f).apply {
                duration = 300
                addUpdateListener {
                    joined = it.animatedValue as Float
                    drawEdge()
                }
                start()
            }
        }

        private fun drawEdge() {
            // 1 dp, as the chat's.
            val w = kotlin.math.round(density).toInt().coerceAtLeast(1)
            val a = (255 * edgeAlpha).toInt().coerceIn(0, 255)
            // No coloured outline (2026-11-29, hen picked "A"); only my push still connecting shows its grey dashes.
            if (joined >= 1f && !PILL_OUTLINE) edge.setStroke(0, Color.TRANSPARENT)
            else if (joined >= 1f) edge.setStroke(w, androidx.core.graphics.ColorUtils.setAlphaComponent(edgeInk, a))
            else {
                val on = (6f + 5f * joined) * density
                edge.setStroke(w, androidx.core.graphics.ColorUtils.setAlphaComponent(androidx.core.graphics.ColorUtils.blendARGB(dashInk, edgeInk, joined), a), on, 11f * density - on)
            }
        }

        init {
            view.layoutDirection = View.LAYOUT_DIRECTION_LTR
            view.visibility = View.GONE
            // The chat's shadow (6 dp).
            view.elevation = 6 * density
            view.background = fill
            edge.setColor(Color.TRANSPARENT)
            edge.setStroke(kotlin.math.round(density).toInt().coerceAtLeast(1), color)
            view.foreground = edge
            view.outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, outline: android.graphics.Outline) = outline.setRoundRect(0, 0, v.width, v.height, radius.coerceAtLeast(0f))
            }
            view.clipToOutline = true
            view.addView(box, FrameLayout.LayoutParams((120 * density).toInt(), (160 * density).toInt(), Gravity.CENTER))
            // At the frame's top (its top edge stays put in every move): a pill growing down for its timer keeps its face.
            view.addView(pill.view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            both?.let { view.addView(it.view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)) }
            val pad = (PILL_PAD_DP * density).toInt()
            cornerPill.setPadding(pad, pad, pad, pad)
            cornerPill.addView(corner.view, FrameLayout.LayoutParams((FACE_BOX_DP * density).toInt(), (FACE_BOX_DP * density).toInt()))
            view.addView(cornerPill, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.LEFT).apply {
                val m = (6 * density).toInt()
                setMargins(m, m, m, m)
            })
        }

        /** The pill's own size, whatever the cell's is now ([most]: the screen's width). */
        fun pillSize(most: Int): Pair<Int, Int> {
            // Asked afresh, as a window would ask it (a text keeps the width it was last laid out at otherwise).
            pill.forceLayout()
            pill.view.measure(View.MeasureSpec.makeMeasureSpec(most, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            // The handset's room is always in the pill's own layout; the pill counts as wide as what belongs in it now.
            pillFull = pill.view.measuredWidth
            pillW = pillFull - if (pill.marked) 0 else pill.markRoom
            // A timer only fading out doesn't count: the frame shrinks over it as it goes.
            return pillW to pill.view.measuredHeight - pill.timerRoomNotCounted
        }

        /** The cell at [rect] (null: not in the row), [rest] below the window's top. */
        fun place(rect: LiveRect?, rest: Int) {
            if (rect == null) {
                if (view.visibility != View.GONE) view.visibility = View.GONE
                return
            }
            // Both edges from the centre: growing, the frame's centre stays where it is to the pixel.
            val left = kotlin.math.round(rect.centreX - rect.w / 2).toInt()
            val right = kotlin.math.round(rect.centreX + rect.w / 2).toInt()
            val h = kotlin.math.round(rect.h).toInt()
            val lp = view.layoutParams
            if (lp.width != right - left || lp.height != h) {
                lp.width = right - left
                lp.height = h
                view.layoutParams = lp
            }
            view.translationX = left.toFloat()
            view.translationY = rest + rect.y
            val p = rect.video.coerceIn(0f, 1f)
            val r = (PILL_CORNER_DP - 14 * p) * density
            if (r != radius) {
                radius = r
                fill.cornerRadius = r
                edge.cornerRadius = r
                view.invalidateOutline()
            }
            // The hands-free handset as far as the frame has it by now (2026-11-29, hen: "fix animations"; it had
            // switched on and off at once, uncovered or left behind by the frame): it fades and grows in beside the
            // face as the frame widens for it, and out as the frame narrows, in the frame's own move.
            val mark = rect.mark.coerceIn(0f, 1f)
            pill.showMark(mark)
            val a = 1f - 0.6f * p
            if (a != edgeAlpha) {
                edgeAlpha = a
                drawEdge()
            }
            // The pill always at its own full width, the handset's room in it (never squeezed into the frame), slid
            // so that what shows of it, the face and as much of the handset as is there, sits in the frame's middle:
            // the face keeps its place in the frame while the handset comes in beside it. Face only (a group's frame
            // narrower than its pill): slid so its face shows; less so as it grows into a box.
            val pillLp = pill.view.layoutParams
            val wantW = if (pillFull > 0) pillFull else FrameLayout.LayoutParams.WRAP_CONTENT
            if (pillLp.width != wantW) {
                pillLp.width = wantW
                pill.view.layoutParams = pillLp
            }
            val own = pillFull - pill.markRoom * (1f - mark)
            val fit = if (slides && rect.w < own - 0.5f) rect.w + (own - rect.w) * p else own
            val dir = if (pill.view.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1
            pill.view.translationX = if (pillFull > 0) (pillFull - fit) / 2 * dir else 0f
            fill.setColor(androidx.core.graphics.ColorUtils.blendARGB(raised, Color.BLACK, p))
            box.alpha = p
            // The box's inside is at its full size, centred, so its top is above the frame's while the frame is still
            // (or again) smaller: the tag keeps its place under the frame's top edge and fades with the box, where the
            // frame's edge used to cut it off before the rest (2026-11-29, hen: "fix animations").
            tag?.translationY = ((box.layoutParams.height - rect.h) / 2f).coerceAtLeast(0f)
            val boxShows = if (p > 0f) View.VISIBLE else View.GONE
            if (box.visibility != boxShows) box.visibility = boxShows
            // The face pill on the card's video: as far as the frame is a box (the video grows out of the face and back).
            val c = if (cornerOn) p else 0f
            cornerPill.alpha = c
            val cornerShows = if (c > 0f) View.VISIBLE else View.GONE
            if (cornerPill.visibility != cornerShows) cornerPill.visibility = cornerShows
            tag?.alpha = if (cornerOn) 0f else 1f
            pill.view.alpha = (1f - p) * (1f - merge)
            val pillShows = if (p < 1f) View.VISIBLE else View.GONE
            if (pill.view.visibility != pillShows) pill.view.visibility = pillShows
            both?.let { pair ->
                val j = pair.view
                // At its own width, not squeezed into a frame still growing to it: the frame uncovers it.
                val at = j.layoutParams
                val w = if (pair.natural > 0) pair.natural else FrameLayout.LayoutParams.WRAP_CONTENT
                if (at.width != w) {
                    at.width = w
                    j.layoutParams = at
                }
                j.alpha = merge * (1f - p)
                val shows = if (merge > 0f && p < 1f) View.VISIBLE else View.GONE
                if (j.visibility != shows) j.visibility = shows
            }
            view.alpha = fade
            if (view.visibility != View.VISIBLE) view.visibility = View.VISIBLE
        }
    }

    // ---- The pulse, calls, leaving --------------------------------------------------------------------------------

    /** A ring around the pill pulses with the voice (teal; green while a call rings). */
    private val pulse = object : Runnable {
        override fun run() {
            val row = pill ?: return
            val context = row.context
            val state = messagingState(context).value
            val theirs = state.talk.playing?.takeIf { it.chat == chat }
            val level = when {
                talking -> com.chencohen.ptt.talk.TalkAudio.micLevel
                theirs != null -> com.chencohen.ptt.talk.TalkAudio.playLevel
                else -> 0f
            }.coerceIn(0f, 1f)
            val density = context.resources.displayMetrics.density
            val active = talking || theirs != null || ringing != null
            // Folding (2026-11-27, hen: "auto hide in a smart way"): out of its edge the moment anyone talks (the tab
            // glows with their voice as it comes), into it once nobody has for a while; never while Push is held,
            // video is live or a call rings.
            val now = System.currentTimeMillis()
            val busy = busy() || theirs != null
            if (busy) lastActive = now
            // Out when talk starts (folded by hand while someone talks, it stays in until the next).
            val started = busy && !wasBusy
            wasBusy = busy
            if (folded && started) unfold()
            else if (!folded && !moving && !barDrag && foldMove?.isRunning != true &&
                FloatDock.folds(now - lastActive, keyboard = false, fullScreen = false, holding = busy, liveVideo = liveVideo(), ringing = ringing != null)
            ) fold()
            // The voice's ring on the bar's face; at rest, its light rim.
            if (active) barFace?.setStroke((density * (1.5f + 4 * level)).toInt().coerceAtLeast(rimPx(context)), if (ringing != null) HERE else TEAL)
            else barFace?.setStroke(rimPx(context), RIM)
            val scale = 1f + 0.15f * (if (talking) level else 0f)
            button?.scaleX = scale
            button?.scaleY = scale
            updateStop()
            updateFaces(context)
            followHangUp(context)
            followRun(context)
            updateHang(context)
            main.postDelayed(this, 60)
        }
    }

    /** A call rings while the floating window shows: the pill becomes Answer (the push button) and Decline (Close). */
    fun incoming(context: Context, call: com.chencohen.ptt.calls.CallUi, @Suppress("UNUSED_PARAMETER") name: String) = main.post {
        if (pillWindow == null) return@post
        if (talking) endTalk(context, send = true)
        ringing = call
        (button?.background as? GradientDrawable)?.setColor(HERE)
        button?.setImageResource(if (call.video) R.drawable.ic_bubble_video else R.drawable.ic_bubble_call)
        button?.contentDescription = context.getString(R.string.call_answer)
        morphPill()
        showMode(context)
    }

    /** The call stopped ringing (answered, declined, missed): the pill is Chat · Push · Close again. */
    fun callGone(context: Context) = main.post {
        if (ringing == null) return@post
        ringing = null
        (button?.background as? GradientDrawable)?.setColor(PINK)
        morphPill()
        showMode(context)
    }

    private fun answer(context: Context) {
        ringing ?: return
        runCatching {
            context.startActivity(Intent(context, MainActivity::class.java).setAction(CallNotifications.ACTION_ANSWER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        callGone(context)
        dismissNow()
    }

    /**
     * To the chat: it opens under the floating window with their video already in its top panel (the same decoder
     * moves there), and the top box grows a little and fades into it (200 ms) instead of sliding away.
     */
    private fun intoChat(context: Context, chat: String) {
        // My push in this chat goes on in the chat's screen as it is (2026-11-27, hen: "when returning from floating to
        // the chat screen the stream turned off, it should stay on"); one in another chat ends (sent).
        if (talking && this.chat == chat) {
            com.chencohen.ptt.ui.live.LiveHandoff.fromFloating(topOnScreen(), System.currentTimeMillis())
            val back = PendingBack(chat, sendingVideo, urgent, System.currentTimeMillis())
            pendingBack = back
            letGoOfPress(context)
            // Not taken by the chat after all (it didn't open): let go, so nothing goes on unseen.
            val app = context.applicationContext as? TalkApp
            main.postDelayed({
                if (pendingBack === back) {
                    pendingBack = null
                    Log.i(TAG, "the chat didn't take my press back: let go")
                    app?.scope?.launch { com.chencohen.ptt.endPush(app, chat, send = true) }
                }
            }, PENDING_BACK_MS)
        } else if (talking) {
            locked = false
            endTalk(context, send = true)
        }
        val row = pill
        if (outside != null) {
            // The floating chat's row: the floating chat grows into the app's chat (or, showing another, closes and
            // the chat opens the plain way), and the row goes with it.
            if (!QuickReplyWindow.intoChat(context, chat)) {
                openChat(context, chat)
                QuickReplyWindow.close(context)
            }
            row?.animate()?.alpha(0f)?.setDuration(200)?.withEndAction { remove() }?.start() ?: remove()
            return
        }
        // The pill itself grows into the chat (2026-11-26, hen: "an expanding transformation"): a window in its exact
        // place, shape and colour takes over and grows to the whole screen, the chat showing through; the pill's
        // buttons go in its first moments.
        val at = IntArray(2)
        val grows = row != null && row.isLaidOut && run {
            row.getLocationOnScreen(at)
            QuickReplyWindow.growFrom(
                context, chat, at[0], at[1] + row.translationY.toInt().coerceAtMost(0), at[0] + row.width, at[1] + row.height,
                radius = minOf(row.width, row.height) / 2f, color = BAR,
            )
        }
        if (!grows) openChat(context, chat)
        topCard?.let { card ->
            // About the row's own middle.
            card.pivotX = card.width / 2f
            card.pivotY = restTop + (topMotion.rects.values.maxOfOrNull { it.bottom } ?: 0f) / 2
            card.animate().scaleX(1.1f).scaleY(1.1f).alpha(0f).setDuration(200).start()
        }
        row?.animate()?.alpha(0f)?.setStartDelay(if (grows) 80 else 0)?.setDuration(if (grows) 120 else 200)?.withEndAction { remove() }?.start() ?: remove()
    }

    private fun openChat(context: Context, chat: String) = runCatching {
        context.startActivity(
            Intent(context, MainActivity::class.java).setAction(Notifications.ACTION_OPEN).putExtra(Notifications.EXTRA_USER, chat)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    private fun openTalk(context: Context, chat: String) {
        runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java).setAction(TalkNotifications.ACTION_TALK).putExtra(Notifications.EXTRA_USER, chat)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
    }

    /** Both pieces slide away (the pill down, the top box up), then go. */
    private fun dismissNow() {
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
    private fun slideOff(row: FrameLayout, ms: Long, fade: Boolean) {
        val context = row.context
        val (ax, ay) = awayDir()
        val off = foldReach() + dp(context, if (dock.edge.upright) PEEK_SIDE_DP else PEEK_DP) + edgeInset + dp(context, 16) +
            (if (dock.edge.upright) row.width else row.height)
        goingAway = true
        foldMove?.cancel()
        row.animate().cancel()
        val fromX = row.translationX
        val fromY = row.translationY
        val fromAlpha = row.alpha
        android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            interpolator = android.view.animation.AccelerateInterpolator()
            addUpdateListener {
                val f = it.animatedValue as Float
                row.translationX = fromX + (ax * off - fromX) * f
                row.translationY = fromY + (ay * off - fromY) * f
                if (fade) row.alpha = fromAlpha * (1f - f)
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    goingAway = false
                    if (pill === row) remove()
                }
            })
            start()
        }
    }

    private fun remove() {
        goingAway = false
        val window = pillWindow
        val context = window?.context
        // The floating chat's row outlives the bottom pill.
        if (outside == null) removeTop()
        if (window == null || context == null) return
        pillWindow = null
        pill = null
        pillParams = null
        main.removeCallbacks(longPress)
        foldMove?.cancel()
        foldMove = null
        folded = false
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

    /**
     * A voice pill at the top (2026-11-24, hen, "B"): the talker's face in a ring glowing with the voice, the ring in
     * their chat bubble colour (2026-11-29, hen: "the circle around the avatar in the pill should be the same colour
     * as in chat"; [ringColor], red for mine while urgent); no name and no time (hen: "remove the text and time from
     * pills"). Hands-free, the ring fills into a disc of its colour under the face ([showMark]; hen picked "B", no
     * handset: [HANDS_FREE_MARK] off). Only the inside: its frame (shape, colour, outline, shadow) is its LiveCell's, which grows into the
     * video box. Every size is the chat's (LivePanels' VoicePillRow and TalkingFace), in the same dp.
     */
    private class VoicePill(context: Context, val mine: Boolean, rtl: Boolean) {
        private fun dp(v: Int) = dp(view.context, v)
        val view = LinearLayout(context)
        val face = FaceRing(context)
        /**
         * Hands-free (2026-11-29, hen: "a phone icon"): a small teal handset after the face. Its room is always in the
         * pill's layout; how far it shows is the frame's to say ([showMark], LiveRect.mark), so it comes and goes with
         * the frame's own widening and narrowing, in the same move, and a pill on its way out keeps it.
         */
        private val mark = handsFreeMark(context).apply {
            visibility = if (HANDS_FREE_MARK) View.VISIBLE else View.GONE
            alpha = 0f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        /** Their push (or mine) goes on hands-free: said by the row; its timer shows as far as the frame's move has it. */
        var handsFree = false
            set(value) {
                if (field == value) return
                field = value
                showTimer()
            }

        /** The face and (off) the handset, side by side; the timer under them. */
        private val faceRow = LinearLayout(context)

        /**
         * Hands-free (2026-11-29, hen picked "A"): a timer just below the face, in the pill, from that person's own
         * hands-free start ([timerSince]; HandsFreeClock.single). It is in the pill's layout only while hands-free, so
         * the pill grows down for it; it fades in as far as the frame's move has it ([showMark]). The chat's look.
         */
        private val timer = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 11.5f
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 600, false)
            fontFeatureSettings = "tnum"
            includeFontPadding = false
            maxLines = 1
            visibility = View.GONE
            translationY = -dp(context, PILL_TIMER_UP_DP).toFloat()
        }

        /** When the timer counts from (0: the push's own start, [timerFallback]). */
        var timerSince = 0L
        var timerFallback = 0L

        /** The timer's colour: the page's text on the pill. */
        fun timerInk(color: Int) = timer.setTextColor(color)

        /**
         * The timer is in the pill while hands-free, and while it still fades out after (its alpha going to 0 with the
         * frame's move); then it goes. Its room counts in the pill's size only while hands-free ([timerRoomNotCounted]),
         * so the frame shrinks over it as it fades: one move, never an empty bottom (2026-11-29).
         */
        private fun showTimer() {
            val on = HANDS_FREE_TIMER && (marked || timer.alpha > 0f)
            val shows = if (on) View.VISIBLE else View.GONE
            if (timer.visibility != shows) timer.visibility = shows
        }

        /** The timer's room in the pill's measured height that doesn't count now (it is only fading out). */
        val timerRoomNotCounted: Int get() = if (timer.visibility == View.VISIBLE && !marked) timer.measuredHeight else 0

        /** The handset belongs in the pill now: hands-free, and not while my push still connects. */
        val marked: Boolean get() = handsFree && !connecting

        /** The room the handset takes in the pill's width: itself and the space after it (the chat's 13 + 4 + 10 dp). */
        val markRoom: Int get() = if (HANDS_FREE_MARK) dp(MARK_DP) + dp(MARK_END_DP) else 0
        private var markShown = 0f

        /**
         * The handset [shown] of the way in, 0 to 1: it fades in and grows to its size as it comes out from beside
         * the face to its place (half its room's width), so it is inside the frame all the way while the frame
         * widens for it, never cut by the frame's edge. (With [HANDS_FREE_FILL], the ring fills as far instead.)
         */
        fun showMark(shown: Float) {
            face.fill(if (HANDS_FREE_FILL) shown else 0f)
            timer.alpha = shown
            if (shown == 0f && !marked && timer.visibility != View.GONE) timer.visibility = View.GONE
            if (markShown == shown || !HANDS_FREE_MARK) return
            // Said aloud only while it is there.
            if ((shown > 0f) != (markShown > 0f)) mark.importantForAccessibility = if (shown > 0f) View.IMPORTANT_FOR_ACCESSIBILITY_YES else View.IMPORTANT_FOR_ACCESSIBILITY_NO
            markShown = shown
            mark.alpha = shown
            mark.scaleX = 0.6f + 0.4f * shown
            mark.scaleY = 0.6f + 0.4f * shown
            // Toward the face: the pill's start side (the right in Hebrew).
            val toFace = if (faceRow.layoutDirection == View.LAYOUT_DIRECTION_RTL) 1 else -1
            mark.translationX = toFace * (1f - shown) * markRoom / 2f
        }

        /** Whose face shows ("" mine); null: hidden. */
        var shown: String? = null
            private set

        /** Mine, while my push still connects: the ring in still dashes. */
        var connecting = false
            set(value) {
                if (field == value) return
                field = value
                face.ring.connecting = value
                showTimer()
            }

        /** The person's chat bubble colour, for the ring (PillRings). */
        var ringColor: Int = if (mine) PillRings.MINE_DEFAULT else PillRings.THEIRS_DEFAULT
            set(value) {
                field = value
                if (!urgent) face.ring.color = value
            }

        /** Mine, urgent (the red bell; 2026-11-25, hen): the ring red. */
        var urgent = false
            set(value) {
                if (field == value) return
                field = value
                face.ring.color = if (value) URGENT else ringColor
            }

        init {
            face.ring.color = ringColor
            view.orientation = LinearLayout.VERTICAL
            view.gravity = Gravity.CENTER_HORIZONTAL
            view.clipChildren = false
            view.setPaddingRelative(dp(PILL_PAD_DP), dp(PILL_PAD_DP), dp(PILL_PAD_DP), dp(PILL_PAD_DP))
            faceRow.orientation = LinearLayout.HORIZONTAL
            faceRow.gravity = Gravity.CENTER_VERTICAL
            faceRow.clipChildren = false
            // Its inside in the language's direction, said outright (the cell around it is laid out left to right): the
            // face at the start, the handset after it.
            faceRow.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            faceRow.addView(face.view, LinearLayout.LayoutParams(dp(FACE_BOX_DP), dp(FACE_BOX_DP)))
            faceRow.addView(mark, LinearLayout.LayoutParams(dp(MARK_DP), dp(MARK_DP)).apply { marginEnd = dp(MARK_END_DP) })
            view.addView(faceRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            view.addView(timer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        /** Shows [user]'s face ("" mine; null hides), titled [title] (theirs). */
        fun show(context: Context, user: String?, title: String) {
            shown = user
            if (user == null) return
            face.show(context, user, if (mine) context.getString(R.string.talk_panel_you) else title)
        }

        /** It measures itself anew at the next measure. */
        fun forceLayout() {
            view.forceLayout()
        }

        /** The voice's [level] on the ring, and the timer's time. */
        fun tick(level: Float) {
            if (view.visibility == View.VISIBLE) face.ring.level(level)
            if (timer.visibility == View.VISIBLE) {
                val since = com.chencohen.ptt.talk.HandsFreeClock.single(timerSince, timerFallback.takeIf { it > 0 } ?: System.currentTimeMillis())
                val s = ((System.currentTimeMillis() - since) / 1000).coerceAtLeast(0)
                val t = "%d:%02d".format(s / 60, s % 60)
                if (timer.text.toString() != t) timer.text = t
            }
        }
    }

    /**
     * A face in its glowing ring ([FACE_BOX_DP]), the picture loaded for [show]'s user ("" mine), on its letter circle
     * until then (the chat's: my bubbles' colour, its ink; [letterColors]).
     */
    private class FaceRing(context: Context) {
        private fun dp(v: Int) = dp(view.context, v)
        val view = FrameLayout(context).apply { clipChildren = false }
        val ring = GlowRing(context)
        private val face = ImageView(context).apply { visibility = View.GONE; scaleType = ImageView.ScaleType.FIT_CENTER }
        private val letterFill = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(PillRings.MINE_DEFAULT) }
        private val letter = TextView(context).apply {
            setTextColor(LETTER_INK)
            textSize = 12f
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = letterFill
        }
        private var shown: String? = null

        init {
            view.addView(ring, FrameLayout.LayoutParams(dp(FACE_BOX_DP), dp(FACE_BOX_DP), Gravity.CENTER))
            view.addView(letter, FrameLayout.LayoutParams(dp(FACE_LETTER_DP), dp(FACE_LETTER_DP), Gravity.CENTER))
            view.addView(face, FrameLayout.LayoutParams(dp(FACE_PHOTO_DP), dp(FACE_PHOTO_DP), Gravity.CENTER))
            fill(0f)
        }

        /**
         * The disc [f] of the way filled (hands-free), and the face as large as its circle lets it with it (2026-11-29,
         * hen: "the face should be bigger"): the ring's inside held, the disc less 1 dp hands-free (LivePanels' faceScale).
         */
        fun fill(f: Float) {
            ring.fill = f
            val s = com.chencohen.ptt.ui.contacts.faceScale(f)
            if (face.scaleX != s) {
                face.scaleX = s
                face.scaleY = s
                letter.scaleX = s
                letter.scaleY = s
            }
        }

        /** The letter circle's fill and its letter's colour. */
        fun letterColors(fill: Int, ink: Int) {
            letterFill.setColor(fill)
            letter.setTextColor(ink)
        }

        fun show(context: Context, user: String, title: String) {
            letter.text = title.take(1).uppercase()
            if (shown == user) return
            shown = user
            letter.visibility = View.VISIBLE
            face.visibility = View.GONE
            val app = context.applicationContext as? TalkApp ?: return
            app.scope.launch {
                val id = kotlinx.coroutines.withTimeoutOrNull(1_000) { com.chencohen.ptt.ui.face.Faces.ids(app).first { it.containsKey(user) } }?.get(user) ?: "-"
                val bitmap = runCatching { com.chencohen.ptt.ui.face.Faces.load(app, user, id) }.getOrNull() ?: return@launch
                main.post {
                    if (shown != user) return@post
                    face.setImageBitmap(bitmap.asAndroidBitmap())
                    face.visibility = View.VISIBLE
                    letter.visibility = View.GONE
                }
            }
        }
    }

    /**
     * Both of us hands-free on voice, in one pill (2026-11-29, hen: "one pill with both avatars", the faces side by
     * side, never overlapping): their face, then mine, each in its filled disc, and under them one clock, the call's
     * time (hen: "add timer centered below the avatars, time starting from the last hands free, this is the call
     * time"): from when the later of us went hands-free. Drawn in their cell, which grows to it while mine glides into
     * it and fades (one move); the clock comes with it. The chat's JoinedPillRow, in the same dp.
     */
    private class JoinedPill(context: Context, rtl: Boolean) {
        private fun dp(v: Int) = dp(view.context, v)
        val view = LinearLayout(context)
        val theirs = FaceRing(context)
        val mine = FaceRing(context)
        private val faces = LinearLayout(context)
        private val time = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 11.5f
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 600, false)
            fontFeatureSettings = "tnum"
            includeFontPadding = false
            maxLines = 1
            translationY = -dp(context, PILL_TIMER_UP_DP).toFloat()
        }

        init {
            view.orientation = LinearLayout.VERTICAL
            view.gravity = Gravity.CENTER_HORIZONTAL
            view.setPadding(dp(PILL_PAD_DP), dp(PILL_PAD_DP), dp(PILL_PAD_DP), dp(JOINED_CLOCK_BOTTOM_DP))
            view.visibility = View.GONE
            view.clipChildren = false
            // Theirs at the language's start side.
            faces.orientation = LinearLayout.HORIZONTAL
            faces.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            faces.clipChildren = false
            faces.addView(theirs.view, LinearLayout.LayoutParams(dp(FACE_BOX_DP), dp(FACE_BOX_DP)))
            // The rings 6 dp apart: the boxes are wider than the rings.
            faces.addView(mine.view, LinearLayout.LayoutParams(dp(FACE_BOX_DP), dp(FACE_BOX_DP)).apply { marginStart = -dp(JOINED_OVERLAP_DP) })
            // The handset after the faces (the chat's: 6 dp before it, 4 after, 6 more to the pill's end).
            faces.gravity = Gravity.CENTER_VERTICAL
            if (HANDS_FREE_MARK) faces.addView(
                handsFreeMark(context).apply { visibility = View.VISIBLE },
                LinearLayout.LayoutParams(dp(MARK_DP), dp(MARK_DP)).apply { marginStart = dp(6); marginEnd = dp(4 + 6) },
            )
            view.addView(faces, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            view.addView(time, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            theirs.fill(if (HANDS_FREE_FILL) 1f else 0f)
            mine.fill(if (HANDS_FREE_FILL) 1f else 0f)
        }

        /** [user] titled [title] and me. */
        fun show(context: Context, user: String, title: String) {
            theirs.show(context, user, title)
            mine.show(context, "", context.getString(R.string.talk_panel_you))
        }

        /** The clock's colour: the page's text on the pill (the chat's OnBackground). */
        fun ink(color: Int) = time.setTextColor(color)

        /** The rings glow with each voice; the clock counts from [since], the moment the pill joined. */
        fun tick(theirLevel: Float, myLevel: Float, since: Long) {
            if (view.visibility == View.VISIBLE) {
                theirs.ring.level(theirLevel)
                mine.ring.level(myLevel)
            }
            val s = ((System.currentTimeMillis() - since) / 1000).coerceAtLeast(0)
            val t = "%d:%02d".format(s / 60, s % 60)
            if (time.text.toString() != t) time.text = t
        }

        /** Its own width, last measured ([size]). */
        var natural = 0
            private set

        /** Its own size ([most]: the screen's width). */
        fun size(most: Int): Pair<Int, Int> {
            time.forceLayout()
            view.forceLayout()
            view.measure(View.MeasureSpec.makeMeasureSpec(most, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            natural = view.measuredWidth
            return view.measuredWidth to view.measuredHeight
        }
    }

    /**
     * A ring around the talker's face that glows with the voice (2026-11-24, hen: "make the green circle glow as the
     * voice"): brightness, glow and thickness follow the level, smoothed 60 ms up and 200 ms down (VoiceLevel). [fill]
     * of the way, the circle inside it is filled with its colour, under the face (hands-free).
     */
    private class GlowRing(context: Context) : View(context) {
        private var level = 0f
        private var target = 0f
        private var last = 0L
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = PillRings.THEIRS_DEFAULT }
        private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        /** The person's bubble colour (PillRings), red for my urgent push. */
        var color: Int
            get() = paint.color
            set(value) {
                if (paint.color == value) return
                paint.color = value
                invalidate()
            }

        /** How far the circle is filled with the colour, 0 to 1 (hands-free). */
        var fill = 0f
            set(value) {
                if (field == value) return
                field = value
                invalidate()
            }

        /** The dashes' grey while my push connects (the page's Muted). */
        var dashInk = DASH_INK
        private val density = context.resources.displayMetrics.density

        /**
         * My push still connects: the ring in twelve still grey dashes with no glow, which lengthen until they meet and
         * take its colour when the push is live (300 ms). Nothing turns.
         */
        var connecting = false
            set(value) {
                if (field == value) return
                field = value
                postInvalidateOnAnimation()
            }

        /**
         * They can't hear me now (ChatLive.ringOf; 2026-11-30, hen): the same ring in still grey dashes with no glow, as
         * a push that connects, morphing there and back in place (300 ms).
         */
        var cantHear = false
            set(value) {
                if (field == value) return
                field = value
                postInvalidateOnAnimation()
            }
        private var joined = 1f

        fun level(v: Float) {
            target = v.coerceIn(0f, 1f)
            postInvalidateOnAnimation()
        }

        override fun onDraw(canvas: Canvas) {
            val now = android.os.SystemClock.uptimeMillis()
            val dt = if (last == 0L) 16f else (now - last).toFloat().coerceIn(1f, 100f)
            last = now
            val to = if (connecting || cantHear) 0f else 1f
            joined = if (joined < to) (joined + dt / 300f).coerceAtMost(to) else (joined - dt / 300f).coerceAtLeast(to)
            level = com.chencohen.ptt.talk.VoiceLevel.smooth(level, target * joined, dt)
            val ink = paint.color
            val cx = width / 2f
            val cy = height / 2f
            // The ring just outside the face, as the chat's.
            val r = RING_RADIUS_DP * density
            val thick = (2f + 2.5f * level) * density
            // The glow: rings further out, fainter, as far as the voice is loud.
            val glow = 7f * density * level
            var g = glow
            while (g > 0.5f * density) {
                paint.strokeWidth = 2f * density
                paint.alpha = (255 * 0.35f * level * (1 - g / (glow + 0.01f))).toInt().coerceIn(0, 255)
                canvas.drawCircle(cx, cy, r + thick / 2 + g, paint)
                g -= 1.5f * density
            }
            // Hands-free: the whole circle in the colour, the face drawn on it.
            if (fill > 0f) {
                disc.color = ink
                disc.alpha = (255 * fill.coerceIn(0f, 1f)).toInt()
                canvas.drawCircle(cx, cy, r + thick / 2, disc)
            }
            paint.strokeWidth = thick
            if (joined < 1f) {
                val period = (2 * Math.PI * r / 12).toFloat()
                val on = period * (0.53f + 0.47f * joined)
                paint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(on, period - on), 0f)
                paint.color = androidx.core.graphics.ColorUtils.blendARGB(dashInk, ink, joined)
            }
            paint.alpha = (255 * (0.55f + 0.45f * level + 0.35f * (1f - joined))).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, r, paint)
            paint.pathEffect = null
            paint.color = ink
            if (kotlin.math.abs(level - target * joined) > 0.005f || joined != to) postInvalidateOnAnimation()
        }
    }

    // A voice pill's sizes, the chat's own (LivePanels: PILL_PAD, FACE_BOX, RING_RADIUS, FACE_PHOTO, FACE_LETTER,
    // JOINED_FACE_GAP, JOINED_CLOCK_BOTTOM), in the same dp.
    private const val PILL_PAD_DP = 2
    private const val FACE_BOX_DP = 52
    private const val RING_RADIUS_DP = 18f
    private const val FACE_PHOTO_DP = 36
    private const val FACE_LETTER_DP = 36
    private const val JOINED_OVERLAP_DP = 10
    private const val JOINED_CLOCK_BOTTOM_DP = 2
    /** The hands-free timer under a face: up into the face box's room under its ring. */
    private const val PILL_TIMER_UP_DP = 4
    private const val HANDS_FREE_TIMER = com.chencohen.ptt.ui.contacts.HANDS_FREE_TIMER
    private const val PILL_CORNER_DP = 32f
    /** The letter circle's letter on my bubbles' default green (LibraryPalette.OnMine). */
    private const val LETTER_INK = 0xFFF2FBF5.toInt()

    /**
     * Hands-free as the face's ring filled into a disc (LivePanels' HANDS_FREE_FILL), and as a handset beside the face:
     * off (2026-11-29, hen: "keep the fill color circle, without handsfree icon"; the chat has no handset at all now).
     * On, the handset comes back here with its room in the pill (markRoom) and in the joined pill.
     */
    private const val HANDS_FREE_FILL = com.chencohen.ptt.ui.contacts.HANDS_FREE_FILL
    private const val HANDS_FREE_MARK = false

    /** A voice pill's handset (the chat's HANDS_FREE_ICON), and the room after it (HANDS_FREE_GAP + HANDS_FREE_END). */
    private const val MARK_DP = 13
    private const val MARK_END_DP = 14

    /** The hands-free mark: a small teal handset (ic_bubble_call), hidden until set. */
    private fun handsFreeMark(context: Context) = ImageView(context).apply {
        setImageResource(R.drawable.ic_bubble_call)
        imageTintList = android.content.res.ColorStateList.valueOf(TEAL)
        contentDescription = context.getString(R.string.talk_hands_free_mark)
        visibility = View.GONE
    }

    private const val PINK = 0xFFE9504F.toInt()

    /** My pill's dashes while my push still connects (the palette's muted grey): dark theme, light theme. */
    private const val DASH_INK = 0xFFA9B4B1.toInt()
    private const val DASH_INK_LIGHT = 0xFF5E6866.toInt()
    /** A voice pill's fill (the palette's Raised), and the text on it (OnBackground): dark theme, light theme. */
    private const val RAISED_DARK = 0xFF24272B.toInt()
    private const val RAISED_LIGHT = 0xFFECEAEF.toInt()
    /** A voice pill's coloured outline (before 2026-11-29, hen's "A": none). */
    private const val PILL_OUTLINE = false
    private const val ON_RAISED_DARK = 0xFFFFFFFF.toInt()
    private const val ON_RAISED_LIGHT = 0xFF17201F.toInt()

    /** The system's theme is the light one (the app's screens follow it: LibraryTheme). */
    private fun lightPage(context: Context): Boolean =
        (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) != android.content.res.Configuration.UI_MODE_NIGHT_YES
    /** The bar: solid, whatever is behind it; a light rim inside a dark hairline (2026-11-26, hen's pick from the mock). */
    private const val BAR = 0xFF191D1C.toInt()
    private const val RIM = 0x59FFFFFF
    private const val BAR_DP = 76
    /** Mute's fill: the bar's neutral round button (Chat's). */
    private const val MUTE_FILL = 0x33FFFFFF
    /** The card's divider between the pills and the buttons, and the room round its pills. */
    private const val CARD_DIVIDER = 0x33FFFFFF
    private const val CARD_PAD_DP = 6

    /** The call clock's line under the card's video (option A). */
    private const val CARD_CLOCK_DP = 22
    /** The one button while I send hands-free: the bar's calm grey (2026-11-30, hen: "the red button is alarming"). */
    /** Another chat's pill in the row (two or more talking to me): its key's prefix, and how faint beside the chosen chat's. */
    private const val OTHER_CHAT = "chat:"
    private const val OTHER_CHAT_FADE = 0.85f
    /** The light capsule behind the chosen face on the dark bar, and how dim the other faces are. */
    private const val CAPSULE = 0xFF3A3940.toInt()
    private const val FACE_DIM = 0.7f
    /** The toggle muted: filled white, the crossed speaker dark on it. */
    private const val MUTED_FILL = 0xFFFFFFFF.toInt()
    /** Room at each end of the bar's window: for the side target's label while it shows, else only for the shadow. */
    private const val BAR_LABEL_ROOM_DP = 24
    private const val BAR_SHADOW_ROOM_DP = 8
    private fun rimPx(context: Context) = (1.5f * context.resources.displayMetrics.density).toInt().coerceAtLeast(2)
    /** An urgent push's red (2026-11-25, hen). */
    private const val URGENT = 0xFFD93025.toInt()
    /** How far sideways from Push the bell is, and the slide that reaches it. */
    private const val URGENT_DP = 56
    private const val TEAL = 0xFF2BB3A3.toInt()
    /** Where the bar and the videos rest (SharedPreferences). */
    private const val PLACES = "talk_bubble_places"
    private const val HERE = 0xFF34C759.toInt()
}
