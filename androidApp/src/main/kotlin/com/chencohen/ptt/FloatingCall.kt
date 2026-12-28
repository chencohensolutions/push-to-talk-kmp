package com.chencohen.ptt

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.chencohen.ptt.calls.callStage
import com.chencohen.ptt.FloatingWindows.onHost
import com.chencohen.ptt.OverlayTime.keepsTime
import com.chencohen.ptt.talk.live.CallCard
import com.chencohen.ptt.talk.live.CallChatKeep
import com.chencohen.ptt.talk.live.CallEnded
import com.chencohen.ptt.talk.live.CallOfLive
import com.chencohen.ptt.talk.live.LockKind
import com.chencohen.ptt.talk.live.MuteGesture.Target

/**
 * The hands-free call in the floating window, over other apps (2026-12-09, hen: the floating window's top row draws
 * the same pill or one-row card as the app's call at the top, docs/screens/notifications.md): the app's own [CallTop]
 * in a window of its own, just under the status bar, taking only the screen the call needs (the rest of the screen's
 * touches go to the app under it). While it shows, the floating top row's own pills and boxes stay away
 * (FloatingRow.refreshTop). A tap on the call opens the floating chat's drawer with no bar (FloatingView.callTap), full
 * screen in the app with it, as the merged card's video did.
 *
 * It shows while the floating bar does, for the call the app would show (CallOfLive.shown) among the bar's and the
 * row's chats; a call that stops being one for a renewal's gap is kept a moment (CallChatKeep). On the lock view the same, in a
 * window inside the lock view's (LockHost), where a tap is only a touch (nothing opens the app there).
 */
internal object FloatingCall {
    private const val TAG = "FloatingCall"

    /** The chat drawn now (null: none). */
    var chat: String? = null
        private set

    /** [chat] is drawn by the floating chat showing it (CallInChat), not by this window. */
    private var drawnInChat = false

    /** The call shows here now, in its own window (not drawn by the floating chat). */
    val drawnHere: Boolean get() = chat != null && !drawnInChat

    /**
     * Under the bar docked at the top (FloatingMerged.shape): the line the call hangs under (dp on the screen; null:
     * the status bar's), and how far the bar is slid now (px; its fold): the call slides with it, in the same move.
     */
    private var underBar by mutableStateOf<Float?>(null)
    private var barShift by androidx.compose.runtime.mutableIntStateOf(0)

    /** The bar docked at the top stands so ([line] null: not docked there). Main thread, each frame of its moves. */
    fun followBar(line: Float?, shift: Int) {
        val l = line?.let { kotlin.math.round(it * 2f) / 2f }
        if (l != underBar) { underBar = l; android.util.Log.i("FloatingCall", "under the bar: $l") }
        if (shift != barShift) {
            barShift = shift
            target?.let { fit(shifted(it)) }
        }
    }

    private fun shifted(r: android.graphics.Rect) = android.graphics.Rect(r).apply { offset(0, barShift) }

    private var window: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var owner: QuickReplyWindow.Owner? = null
    private var chatState by mutableStateOf<String?>(null)
    /** The floating view as last synced: the chip and the silenced pills come from it (FloatingPush). */
    private var floatingNow by mutableStateOf(com.chencohen.ptt.talk.live.FloatingView.NONE)
    /**
     * Where the call's items rest now ([looks], dp, as this window draws them over the whole screen; [rtl]: drawn
     * mirrored), for the floating chat's move out of the pill and back (DrawerMorph).
     */
    data class Rest(
        val chat: String, val looks: Map<String, com.chencohen.ptt.ui.live.CallLook>, val rtl: Boolean, val originY: Int,
        /** The pill's frame itself (screen dp, left to right), when it is no call's (the row's pill or chip). */
        val frame: com.chencohen.ptt.talk.live.LiveRect? = null,
    )
    @Volatile var rest: Rest? = null
        private set
    /** The drawer moved back into the pill of this chat: the window comes back with these looks first. */
    internal var handBack: Pair<String, Map<String, com.chencohen.ptt.ui.live.CallLook>>? = null

    /** The call's window shows [chat]'s pill now (main thread). */
    fun showing(chat: String): Boolean = window != null && chatState == chat

    /** Whether the call's window will show [chat] again once the floating chat goes (its pill to go back to). */
    fun returnsTo(context: Context, chat: String): Boolean {
        val app = context.applicationContext
        val view = FloatingWindows.floating
        if (FloatingWindows.frontNow.appOn && FloatingWindows.lockHost == null) return false
        if (!FloatingWindows.allowed(app)) return false
        val listed = chat in view.row.map { it.chat } || chat in view.calls || view.chip?.chat == chat
        return listed || CallOfLive.plan(liveView(app).chat(chat)).kind != CallCard.Kind.NONE
    }

    /** Where the window really is on the screen (px): the call is drawn that much to the left and up. */
    private var origin by mutableStateOf(IntOffset(0, 0))
    /** The chat the call is drawn for, kept a moment through a renewal's gap. */
    private val keeping = CallChatKeep()
    private var target: android.graphics.Rect? = null
    private val main = Handler(Looper.getMainLooper())
    private val shrink = Runnable { target?.let { fit(shifted(it)) } }
    private val again = Runnable { window?.context?.let { sync(it) } }

    /**
     * [chat]'s live side as this pill draws it: without the bar, their push still playing after they stopped counts too
     * (CallOfLive.withPlaying). Not on the lock view, nor for the drawer's own chat: those draw it themselves.
     */
    fun heardLive(live: com.chencohen.ptt.talk.live.LiveView, chat: String): com.chencohen.ptt.talk.live.ChatLive {
        val c = live.chat(chat)
        val asIs = com.chencohen.ptt.talk.live.FloatingView.BAR_SHOWN || FloatingWindows.lockHost != null || FloatingWindows.frontNow.floatingChat == chat
        return if (asIs) c else CallOfLive.withPlaying(c)
    }

    /** What the floating window will show in a moment ([next], main thread): the pill drawn now takes its chip from it already. */
    fun ahead(next: com.chencohen.ptt.talk.live.FloatingView) {
        coming = next
        if (window != null) floatingNow = next
    }

    /**
     * Worked out ([ahead]) and not drawn by the floating window yet: a [sync] meanwhile goes by it. By the view drawn
     * last, which still had their voice and no chip, their pill left as they stopped and came back (2026-12-28).
     */
    private var coming: com.chencohen.ptt.talk.live.FloatingView? = null

    /** The floating window's own view is the newest again (FloatingWindows.floating was set). */
    fun caughtUp() {
        coming = null
    }

    /** As the floating window stands now (main thread): shown for its call, or gone. */
    fun sync(context: Context) {
        val app = context.applicationContext
        val view = coming ?: FloatingWindows.floating
        val bar = view.bar
        // The floating chat stands in for the bar while it shows (its chat's call drawn in it, CallInChat).
        val floatingChat = FloatingWindows.frontNow.floatingChat
        // Without the bar, the calls it kept through their gaps are the store's (FloatingView.calls).
        val chats = (bar?.let { b -> b.faces.ifEmpty { listOf(b.chat) } }.orEmpty() + view.row.map { it.chat } + view.calls + listOfNotNull(floatingChat, view.chip?.chat)).distinct()
        // Not on the lock view since 2026-12-21 (its middle is a call screen, LockPushScreen); it was there from 2026-12-09.
        // Wherever the floating window shows anything: the bar, the floating chat, or the top row alone (the bar swiped
        // away; the row draws no call of its own, FloatingRow.refreshTop).
        val shows = (FloatingWindows.pillWindow != null || floatingChat != null || view.row.isNotEmpty() || view.calls.isNotEmpty() || view.chip != null) &&
            !FloatingWindows.frontNow.appOn.and(FloatingWindows.lockHost == null) &&
            // Where the floating window may show at all (not over the lock screen, where the bar doesn't come either:
            // the call's window flashed there alone as the phone was unlocked, 2026-12-14).
            FloatingWindows.allowed(app) && chats.isNotEmpty() &&
            // Not on the lock view: its own middle shows who talks, big, as a call screen (2026-12-21, hen chose
            // Fable's B of lock-screen-call; LockPushScreen).
            FloatingWindows.lockHost == null
        val live = liveView(app)
        val now = System.currentTimeMillis()
        val called = if (!shows) null else
            CallOfLive.shown(live)?.takeIf { it in chats }
                ?: chats.firstOrNull { CallOfLive.plan(live.chat(it)).kind != CallCard.Kind.NONE }
                ?: chats.firstOrNull { CallOfLive.onTop(heardLive(live, it)) }
                // Without the bar: their push in a chat I silenced keeps its pill, and their voice that ended its chip.
                ?: view.row.firstOrNull { it.silenced && it.chat in chats }?.chat
                ?: view.chip?.chat
        // The bar docked at the top holds its own chat's call in its card: one capsule, no pill under it (2026-12-10,
        // hen: "isn't it supposed to be merged?"; FloatingMerged).
        val merged = FloatingBar.mergedTop() && FloatingWindows.pillWindow != null && floatingChat == null
        val call = called?.takeUnless { merged && it == FloatingBar.chat }
        val keep = keeping.at(
            call, now,
            theirs = { CallChatKeep.theirs(live.chat(it)) },
            keepable = { shows && it in chats && !(merged && it == FloatingBar.chat) && !CallChatKeep.over(live.chat(it), now) },
            over = { CallChatKeep.ended(live.chat(it), now) },
        )
        main.removeCallbacks(again)
        if (keeping.holding) main.postDelayed(again, keeping.nextLook(now))
        // Its call-ended pill drawn: looked at again once it has left.
        keep?.let { CallEnded.drawn(live.chat(it), now) }?.let { end ->
            main.postDelayed(again, (end.at + CallEnded.SHOW_MS + CallEnded.LATE_MS + CallEnded.LEAVE_MS + 50 - now).coerceAtLeast(0L))
        }
        // The floating chat showing it draws it under its own header (CallInChat): no window of it here then.
        // Only once the drawer really draws it (its first frame): until then the pill stays here, so there is never a
        // frame with none; and while the drawer moves back into the pill on closing it is still the drawer's
        // (QuickReplyWindow.callDrawn, DrawerMorph).
        val inChat = keep != null && QuickReplyWindow.callDrawn == keep
        floatingNow = view
        followRun(app, live, now)
        if (keep == chat && inChat == drawnInChat) return
        val was = chat
        chat = keep
        drawnInChat = inChat
        Log.i(TAG, "call over other apps: ${keep ?: "none"}${if (inChat) " (in the floating chat)" else ""} (was ${was ?: "none"})")
        if (keep == null || inChat) close() else if (window == null) open(app, keep) else chatState = keep
        // The top row's own items for it come or go.
        FloatingRow.refreshTop(app)
    }

    private fun open(context: Context, first: String) {
        val wm = context.getSystemService(WindowManager::class.java)
        val screen = wm.currentWindowMetrics.bounds
        val density = context.resources.displayMetrics.density
        val o = QuickReplyWindow.Owner()
        chatState = first
        origin = IntOffset(0, 0)
        target = null
        val holder = FrameLayout(context)
        val params = WindowManager.LayoutParams(
            screen.width(), FloatingLook.statusBarHeight(context) + (120 * density).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).onHost().apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = 0
            y = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            fitInsetsTypes = 0
            // Its moves are the call's own (FloatingRow's top window: Android's own slide jumped what showed).
            setCanPlayMoveAnimation(false)
            title = "Talk call"
        }
        val statusLine = FloatingLook.statusBarHeight(context) / density
        val compose = ComposeView(context).apply {
            // Samsung stops the display's frames behind other apps: the pill stood still on its first (OverlayTime).
            keepsTime(o)
            setContent {
                com.chencohen.ptt.ui.TalkTheme {
                    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
                    val state by messagingState(context).collectAsState()
                    val c = chatState
                    val at = origin
                    if (c != null) Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier.wrapContentSize(AbsoluteAlignment.TopLeft, unbounded = true)
                                .absoluteOffset { IntOffset(-at.x, -at.y + barShift) }
                                .requiredSize((screen.width() / density).dp, (screen.height() / density).dp),
                        ) {
                            com.chencohen.ptt.ui.live.CallTop(
                                chat = c,
                                live = heardLive(liveView(context, state), c),
                                title = com.chencohen.ptt.messaging.ChatNames.chat(state, c, c),
                                nameOf = { u -> com.chencohen.ptt.messaging.ChatNames.user(state, u) },
                                line = underBar ?: statusLine,
                                full = false,
                                onOpen = { tapped(context, c) },
                                onClose = {},
                                onHangUp = {},
                                setOpen = { _, _ -> },
                                inWindow = { l, t, r, b ->
                                    wanted(android.graphics.Rect((l * density).toInt(), (t * density).toInt(), (r * density).toInt(), (b * density).toInt()))
                                },
                                floating = floatingPush(context, state, c),
                                // Back from the drawer's move (DrawerMorph): from where the drawer left the items, the
                                // pill's own resting looks, so the hand-over shows no move.
                                startFrom = handBack?.takeIf { it.first == c }?.second,
                                onLooks = { looks -> rest = Rest(c, looks, rtl, origin.y) },
                            )
                        }
                    }
                }
            }
        }
        // Compose looks for its lifecycle from the window's root view.
        holder.setViewTreeLifecycleOwner(o)
        holder.setViewTreeSavedStateRegistryOwner(o)
        holder.setViewTreeViewModelStoreOwner(o)
        holder.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // Wherever the system really put the window, the call is drawn from there (the S25 put the top row's window
        // elsewhere than asked, 2026-11-25).
        holder.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val xy = IntArray(2).also { holder.getLocationOnScreen(it) }
                val now = IntOffset(xy[0], xy[1])
                if (now != origin) {
                    origin = now
                    return false
                }
                return true
            }
        })
        o.start()
        runCatching { wm.addView(holder, params) }
            .onSuccess {
                window = holder
                this.params = params
                owner = o
            }
            .onFailure {
                o.stop()
                chat = null
                keeping.forget()
                Log.w(TAG, "can't show the call over other apps", it)
            }
    }

    /** Where the call rests and goes now (px on the screen): the window grows to hold it at once, and shrinks after the move. */
    private fun wanted(rect: android.graphics.Rect) {
        if (rect == target) return
        val before = target
        target = rect
        main.removeCallbacks(shrink)
        if (before == null) fit(shifted(rect)) else {
            fit(shifted(android.graphics.Rect(before).apply { union(rect) }))
            main.postDelayed(shrink, 400)
        }
    }

    private fun fit(rect: android.graphics.Rect) {
        val w = window ?: return
        val p = params ?: return
        val r = android.graphics.Rect(rect).apply { if (left < 0) left = 0; if (top < 0) top = 0 }
        if (p.x == r.left && p.y == r.top && p.width == r.width() && p.height == r.height()) return
        p.x = r.left
        p.y = r.top
        p.width = r.width().coerceAtLeast(1)
        p.height = r.height().coerceAtLeast(1)
        runCatching { w.context.getSystemService(WindowManager::class.java).updateViewLayout(w, p) }
    }

    /**
     * Without the floating bar (FloatingView.BAR_SHOWN; 2026-12-19, hen chose "C, no bar"), off the lock view: the push
     * pill's Silence, its tap into the floating chat's drawer, its swipe up, and the chip after their voice
     * (com.chencohen.ptt.ui.live.FloatingPush). Null with the bar.
     */
    private fun floatingPush(context: Context, state: com.chencohen.ptt.messaging.MessagingState, c: String): com.chencohen.ptt.ui.live.FloatingPush? {
        if (com.chencohen.ptt.talk.live.FloatingView.BAR_SHOWN || FloatingWindows.lockHost != null) return null
        val view = floatingNow
        val here = liveView(context, state).chat(c)
        val run = runChat == c
        return com.chencohen.ptt.ui.live.FloatingPush(
            chip = view.chip?.takeIf { it.chat == c },
            silenced = here.bar.silence == com.chencohen.ptt.talk.live.BarButtons.Silence.ON,
            unread = state.unread[c] ?: 0,
            onPill = { chat ->
                Log.i(TAG, "the drawer from the call's pill: $chat")
                QuickReplyWindow.ask(context, chat)
            },
            onSilence = { chat, on ->
                Log.i(TAG, if (on) "silence from the call's pill: $chat" else "unsilence from the call's pill: $chat")
                com.chencohen.ptt.silence(context, chat, on)
            },
            onAway = { chat, chip ->
                Log.i(TAG, "${if (chip) "chip" else "pill"} swiped away: $chat")
                if (chip) FloatingWindows.store.chipAway() else FloatingWindows.store.swipedAway()
                (context.applicationContext as? TalkApp)?.let { FloatingWindows.refloat(it) }
            },
            onHold = { chat, on, send -> answer(context, chat, on, send) },
            cantHear = here.cantHear.isNotEmpty(),
            run = run,
            // Before the run is in the state, what it will offer.
            mute = if (!run) null else if (!here.meHandsFree) (if (runVideo) Target.CAMERA_OFF else Target.CAMERA_ON)
                else com.chencohen.ptt.talk.live.MuteGesture.offerFor(true, here.mine?.state, here.mine?.video == true, state.callStage.going),
            onLock = { chat, kind -> lock(context, chat, kind) },
            onCamera = { chat, on -> switchCamera(context, chat, on) },
            onStop = { chat -> stopRun(context, chat) },
            onWarm = { chat, on -> warming = on; camera(context, chat) },
            onAskCamera = { chat -> askCamera(context, chat) },
        )
    }

    /**
     * Push beside their pill after they stopped (FloatChip): [on] my push to [chat] starts, through Talk is ready as the
     * floating chat's; let go it is sent, or dropped ([send] false: a tap). The pill's time stands still meanwhile.
     */
    private fun answer(context: Context, chat: String, on: Boolean, send: Boolean) {
        val app = context.applicationContext as? TalkApp ?: return
        Log.i(TAG, if (on) "answering from the pill: $chat" else if (send) "answer from the pill let go: $chat" else "a tap on the pill's Push: nothing sent")
        FloatingWindows.store.chipHold(on, send)
        runCatching {
            if (on) {
                pushedFromWindow(app, chat)
                app.startForegroundService(
                    android.content.Intent(app, TalkReadyService::class.java).setAction(TalkReadyService.ACTION_TALK_BACK).putExtra(TalkReadyService.EXTRA_CHAT, chat),
                )
            } else {
                app.startService(android.content.Intent(app, TalkReadyService::class.java).setAction(if (send) TalkReadyService.ACTION_SEND else TalkReadyService.ACTION_CANCEL_TALK))
            }
        }.onFailure {
            Log.w(TAG, "can't talk from the pill", it)
            FloatingWindows.store.chipHold(false, send = false)
        }
        FloatingWindows.refloat(app)
    }

    // My hands-free started from the pill's Push (the shared PillRun): its capsule stays while it goes on.
    private val pillRun = com.chencohen.ptt.talk.live.PillRun()
    private var runChat by mutableStateOf<String?>(null)
    /** My camera goes with it. */
    private var runVideo by mutableStateOf(false)
    /** The finger nears the camera half: it opens now, so the video starts fast. */
    private var warming = false
    private var previewOn = false

    /** The run as [live] has it at [now] (main thread). */
    private fun followRun(app: Context, live: com.chencohen.ptt.talk.live.LiveView, now: Long) {
        val was = runChat ?: return
        runChat = pillRun.update(now) { live.chat(it).meHandsFree }
        if (runChat == null) {
            Log.i(TAG, "hands-free from the pill is over: $was")
            runVideo = false
            warming = false
            camera(app, was)
        } else if (pillRun.pending) main.postDelayed(again, com.chencohen.ptt.talk.live.PillRun.WAIT_MS)
    }

    /** Let go on a half of the pill's Push: the push goes on hands-free (the store's Lock), as in the floating chat. */
    private fun lock(context: Context, chat: String, kind: LockKind) {
        val app = context.applicationContext as? TalkApp ?: return
        Log.i(TAG, "hands-free from the pill: $chat ($kind)")
        if (kind == LockKind.VIDEO) cameraBusy(context)
        runVideo = kind == LockKind.VIDEO
        pillRun.locked(chat, System.currentTimeMillis())
        runChat = chat
        lockPush(app, kind)
        FloatingWindows.store.chipHold(false, send = true)
        camera(context, chat)
        FloatingWindows.refloat(app)
    }

    /** The camera on or off while it goes on. */
    private fun switchCamera(context: Context, chat: String, on: Boolean) {
        Log.i(TAG, "camera ${if (on) "on" else "off"} from the pill: $chat")
        if (on) cameraBusy(context)
        runVideo = on
        camera(context, chat)
        lockPush(context.applicationContext, if (on) LockKind.VIDEO else LockKind.VOICE)
    }

    /** A tap on the teal microphone: my sending ends. */
    private fun stopRun(context: Context, chat: String) {
        val app = context.applicationContext as? TalkApp ?: return
        Log.i(TAG, "stop from the pill: $chat")
        pillRun.stopped()
        runChat = null
        runVideo = false
        warming = false
        stopPush(app, chat)
        runCatching { app.startService(android.content.Intent(app, TalkReadyService::class.java).setAction(TalkReadyService.ACTION_HAND_BACK)) }
        camera(app, chat)
        FloatingWindows.refloat(app)
    }

    /** The camera is another app's: voice only, and said so, as in the chat. */
    private fun cameraBusy(context: Context) {
        if (talkVideoCapture?.cameraBusy?.value == true) android.widget.Toast.makeText(context, R.string.talk_camera_busy, android.widget.Toast.LENGTH_SHORT).show()
    }

    /** Talk's service keeps the camera open while the finger nears its half and while my video goes on from here. */
    private fun camera(context: Context, chat: String) {
        val on = warming || runVideo
        if (on == previewOn) return
        previewOn = on
        runCatching {
            context.startForegroundService(
                android.content.Intent(context, TalkReadyService::class.java).setAction(TalkReadyService.ACTION_PREVIEW)
                    .putExtra(TalkReadyService.EXTRA_CHAT, chat).putExtra(TalkReadyService.EXTRA_VIDEO, on),
            )
        }.onFailure { Log.w(TAG, "no camera from the pill", it) }
    }

    /** The camera isn't allowed yet: the chat opens, where Android asks. */
    private fun askCamera(context: Context, chat: String) {
        warming = false
        camera(context, chat)
        runCatching {
            context.startActivity(
                android.content.Intent(context, MainActivity::class.java).setAction(TalkNotifications.ACTION_TALK).putExtra(Notifications.EXTRA_USER, chat)
                    .putExtra(MainActivity.EXTRA_ASK_CAMERA, true)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }.onFailure { Log.w(TAG, "can't ask for the camera", it) }
    }

    /**
     * A tap on the call over other apps (FloatingView.callTap): with no bar, the floating chat's drawer for it (the call
     * under its header, a tap there full screen; closing it leaves the pill and ends nothing); with the bar, full screen.
     */
    private fun tapped(context: Context, chat: String) {
        when (com.chencohen.ptt.talk.live.FloatingView.callTap(lockView = FloatingWindows.lockHost != null)) {
            com.chencohen.ptt.talk.live.CallTap.DRAWER -> {
                Log.i(TAG, "the drawer from the call over other apps: $chat")
                QuickReplyWindow.ask(context, chat)
            }
            else -> openFull(context, chat)
        }
    }

    /** A tap on the call: full screen in the app, my run going on there, as the merged card's video did. */
    internal fun openFull(context: Context, chat: String) {
        // On the lock view nothing opens the app: a tap is a touch on its pieces, as the old row's was.
        FloatingWindows.lockHost?.let { it.touched(); return }
        Log.i(TAG, "full screen from the call over other apps: $chat")
        QuickReplyWindow.forFullScreen(context)
        if (FloatingBar.chat == chat) FloatingBar.openFull(context)
        else {
            openFullScreen(context, chat, fromFloating = true)
            FloatingBar.openChat(context, chat)
        }
    }

    /** The window goes at once (the lock view comes or goes: it comes again in the right host at the next sync). */
    fun drop() {
        main.removeCallbacks(again)
        close()
        chat = null
        drawnInChat = false
        keeping.forget()
    }

    private fun close() {
        main.removeCallbacks(shrink)
        val w = window ?: return
        window = null
        params = null
        target = null
        chatState = null
        runCatching { w.context.getSystemService(WindowManager::class.java).removeView(w) }
        owner?.stop()
        owner = null
    }
}
