package com.chencohen.ptt

import android.content.Context
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import com.chencohen.ptt.OverlayTime.glideTo
import com.chencohen.ptt.OverlayTime.keepsTime
import com.chencohen.ptt.OverlayTime.startKept
import com.chencohen.ptt.OverlayTime.stopGlide
import com.chencohen.ptt.ui.style.LibraryShapes
import com.chencohen.ptt.messaging.DrawerResize
import com.chencohen.ptt.messaging.FloatingBubbles
import com.chencohen.ptt.messaging.FloatingPicture
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imeAnimationSource
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.chencohen.ptt.messaging.ClipKind
import com.chencohen.ptt.messaging.QuickReply
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.ui.TalkTheme
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.contacts.ConversationActions
import com.chencohen.ptt.ui.contacts.ConversationHeader
import com.chencohen.ptt.ui.contacts.ConversationScreen
import com.chencohen.ptt.ui.contacts.GroupChat
import com.chencohen.ptt.ui.home.liveDrafts
import com.chencohen.ptt.ui.home.liveCarets
import com.chencohen.ptt.ui.home.liveReplies
import com.chencohen.ptt.ui.home.viewingIn
import androidx.compose.ui.draw.clip
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * The quick-reply window (2026-11-23, hen; Settings › Talk › Quick reply window, on by default; needs "Display over
 * other apps", like the reply bubble): a message that comes in while the phone is in use shows its conversation in a
 * drawer that comes down from the top of the screen (2026-12-01, hen picked A of mockups/floating-drawer/drawer.png):
 * the sender (a tap opens the chat), the messages of the last 15 minutes, the writing line with Push, and a handle to
 * pull it up. One window, closing when it loses the keys (a tap on the app below, another app, the shade, screen off,
 * Back) unless something is being written or Push is held. Which conversation it shows: QuickReply. The notification
 * shows as well when it closes unanswered.
 */
/** The drawer's header pill (2026-12-20, A): its margin from the drawer's sides, and its inner room at each end. */
private const val HEADER_MARGIN = 8f
private const val HEADER_INSET = 6f

object QuickReplyWindow {
    private const val TAG = "QuickReply"
    private val main = Handler(Looper.getMainLooper())
    private val logic = QuickReply()
    /** Dismissed conversations: their messages are notifications until they go quiet (QuickReplyQuiet). */
    private val quiet = com.chencohen.ptt.messaging.QuickReplyQuiet()

    /** The user opened [chat] in the app themselves: the window may come for it again. */
    fun chatOpened(chat: String) = synchronized(quiet) { quiet.opened(chat) }

    /** The floating window's bar was swiped away for [chat]: as this window dismissed. */
    fun dismissed(chat: String) = synchronized(quiet) { quiet.dismissed(chat, System.currentTimeMillis()) }

    /** A message of mine went out in [chat] from outside the window (a notification's Reply): the conversation goes on. */
    fun sent(chat: String) {
        synchronized(quiet) { quiet.message(chat, System.currentTimeMillis()) }
    }
    private var view: FrameLayout? = null
        set(value) {
            field = value
            tellFront()
        }

    /** The application, for telling the store what the window shows. */
    private var frontApp: Context? = null
    private var frontSaid: String? = null

    /**
     * The store is told which chat the window shows (refactor step 3, Showing(FLOATING_CHAT)): the floating window then
     * draws that chat's live row at the top, without a bar (FloatingStore). Nothing else asks the window what it shows.
     */
    private fun tellFront() {
        val app = frontApp ?: return
        // Not while it grows into the app's chat or shrinks out of it: the chat draws its own row then.
        // Not in the merged card either: the bar keeps the chat, with its videos.
        val now = chat.value.takeIf { view != null && !morphing.value && !inMerged.value }
        if (now == frontSaid) return
        frontSaid = now
        showing(app, com.chencohen.ptt.talk.live.Surface.FLOATING_CHAT, now)
    }
    private var owner: Owner? = null
    /**
     * The conversation screen itself, in a window of its own over the whole screen, unseen and untouchable while the
     * chat floats: it composes the writing line and Push for the drawer ([view], at the top; [split] hands them over)
     * and says which messages the drawer lists ([Feed]). Growing into the app's chat, or back, it shows ([screenShows]).
     */
    private var card: FrameLayout? = null
    private var cardLayout: WindowManager.LayoutParams? = null
    /** The messages the drawer lists (FloatingBubbles.shown), oldest first. */
    private val drawerMessages = mutableStateOf<List<TextMessage>>(emptyList())
    /** Opened past its newest three (FloatingBubbles.CLOSED; 2026-12-12, hen picked B): a pull down or its pill. */
    private val opened = mutableStateOf(false)
    /**
     * Sized by hand on its grabber (DrawerResize; 2026-12-21, hen: "in floating chat window i want to be able to resize
     * the window with the grabber"): [handPx] tall, all its messages listed; kept as a share of the screen for the next
     * time it is opened by a tap (one that came by itself for a message keeps its compact size until resized).
     */
    private val handSized = mutableStateOf(false)
    private val handPx = androidx.compose.runtime.mutableIntStateOf(0)
    /** The drawer but its messages (its header, writing row, handle, and the videos' row): its least height. */
    private val chromePx = androidx.compose.runtime.mutableIntStateOf(0)
    /** The most it may be now (DrawerResize.most), as last drawn. */
    private var handMostPx = 0
    private var resizeStart = 0

    /**
     * The messages of the chat it shows that the drawer revealed (FloatingReads: half a bubble in its list for half a
     * second, landed, the screen on): what sending or a push from here reads (2026-12-10, hen, option A).
     */
    private val revealed = mutableStateOf<Set<String>>(emptySet())

    /** It shows no chat any more (closed, another chat, the app's chat took over): nothing it revealed counts. */
    private fun forgetRevealed(context: Context) {
        revealed.value = emptySet()
        floatingRevealed(context, null, emptySet())
    }
    /** Debug builds only (DebugTriggers "bubble_add"): messages shown here and nowhere else, never sent or kept. */
    internal val debugMessages = mutableStateOf<List<TextMessage>>(emptyList())
    /** The floating chat's writing line and Push come from the conversation screen's composition; null: not floating. */
    private val split = mutableStateOf<com.chencohen.ptt.ui.contacts.SplitBottom?>(null)
    /** The drawer's place on the screen (top and height, in pixels): what the chat grows out of, and back into. */
    private val cardTop = androidx.compose.runtime.mutableIntStateOf(0)
    private val cardHeight = androidx.compose.runtime.mutableIntStateOf(0)
    /** How tall the writing line was last drawn, so the drawer keeps its room for it while the chat grows over it. */
    private var composerHeight = 0
    /** The drawer's place at rest (its window's top), and what it is pulled up by a finger (negative). */
    private var drawerTop = 0
    private var pulled = 0f
    /** The drawer has been given its first height (it comes in once it has). */
    private var drawerSized = false
    private var drawerAnim: android.animation.ValueAnimator? = null
    /**
     * Floating, the window is as tall as the drawer can ever be (to the screen's bottom) and the drawer is drawn
     * [cardHeight] tall at its top, touchable there only: its height moves inside the window, never the window's
     * (2026-12-21, hen: "when resizing from the grabber it flicker": a window resized every frame showed its old
     * picture at the new size for a frame).
     */
    private val sizedInside = mutableStateOf(false)
    private var firstFit: (() -> Unit)? = null
    /** It has had the keys: losing them closes it (a window that never took them can only be told of touches outside). */
    private var hadFocus = false
    private var screenOff: android.content.BroadcastReceiver? = null
    /** The last touch on either window, or message: it closes by itself 20 s after, untouched (QuickReply.idle). */
    private val touchedAt = mutableLongStateOf(0L)
    private var screenHeight = 0
    private val chat = mutableStateOf<String?>(null)
    private val typed = mutableStateOf("")
    private val talking = mutableStateOf(false)
    /** How solid the window is but for an incoming video (OverlayArrival: 0.5 for its first second). */
    private val seeThrough = androidx.compose.runtime.mutableFloatStateOf(1f)

    /**
     * The move between the pill at the top and the drawer (DrawerMorph, 2026-12-20, hen: "i want transition between the
     * pill and the floating chat window"): its linear time ([morphT], 0 the pill, 1 the drawer), the pill's resting
     * looks it grew out of ([morphFrom]) or goes back into ([morphBack]).
     */
    private val morphT = androidx.compose.runtime.mutableFloatStateOf(1f)
    private val morphFrom = mutableStateOf<FloatingCall.Rest?>(null)
    private val morphBack = mutableStateOf<FloatingCall.Rest?>(null)
    private var morphAnim: android.animation.ValueAnimator? = null

    /** The chat whose call the drawer draws now (CallInChat): the call's own window leaves it to the drawer. Main thread. */
    @Volatile var callDrawn: String? = null
        private set

    private fun runMorph(to: Float, end: () -> Unit) {
        morphAnim?.cancel()
        val from = morphT.floatValue
        morphAnim = android.animation.ValueAnimator.ofFloat(from, to).apply {
            duration = (com.chencohen.ptt.talk.live.DrawerMorph.MS * kotlin.math.abs(to - from)).toLong()
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { morphT.floatValue = it.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    morphT.floatValue = to
                    if (!cancelled) end()
                }
            })
            startKept()
        }
    }

    /** The drawer draws [chat]'s call ([yes]) or stopped: told a frame later, once it is on the screen. */
    private fun callShown(context: Context, chat: String, yes: Boolean) {
        main.postDelayed({
            val next = when {
                yes && morphBack.value == null && view != null && this.chat.value == chat -> chat
                !yes && callDrawn == chat -> null
                else -> callDrawn
            }
            if (next != callDrawn) {
                callDrawn = next
                // Waiting to grow out of the pill: it shows now, on the frame the pill's window lets it go.
                growing?.let { main.removeCallbacks(it); it.run() }
                FloatingCall.sync(context.applicationContext)
            }
        }, 20)
    }

    /** The drawer waiting to show and grow out of the pill ([show]), once it drew the call, or after [GROW_WAIT_MS]. */
    private var growing: Runnable? = null
    private const val GROW_WAIT_MS = 700L

    private fun releaseCall(app: Context) {
        if (callDrawn == null) return
        callDrawn = null
        FloatingCall.sync(app)
    }

    /**
     * Growing into the app's chat and back (2026-11-26, hen: "the navigation from floating to chat screen should feel
     * seamless, an expanding transformation"). [Phase.Floating]: the window as it floats. [Phase.Growing]: it grows,
     * from where and what it is, over the whole screen. [Phase.Full]: it covers the screen, showing the chat as the app
     * does, while the app opens under it, unseen (or, on the way back, leaves). [Phase.Handing]: the app's chat is
     * drawn, the window goes. [Phase.Shrinking]: back to floating.
     */
    private enum class Phase { Floating, Growing, Full, Handing, Shrinking }
    private var phase = Phase.Floating
    /** How far it has grown: 0 floating, 1 the whole screen. Read while placing and drawing only (no recomposition). */
    private val grow = androidx.compose.runtime.mutableFloatStateOf(0f)
    /** Not floating: growing, covering or shrinking. */
    private val morphing = mutableStateOf(false)
    /** It covers the screen: the chat's own header shows, as in the app. */
    private val full = mutableStateOf(false)
    /** What it grows out of when that isn't the floating chat (the floating window's pill): where on the screen, how round, what colour. */
    private class Origin(val left: Int, val top: Int, val right: Int, val bottom: Int, val radius: Float, val color: Int)
    private val origin = mutableStateOf<Origin?>(null)
    private var morph: android.animation.ValueAnimator? = null
    /** Debug builds only: growing stops at this share of the way and stays (null: as always). */
    internal var debugHold: Float? = null
    private const val MORPH_MS = 380L

    // ---- The chat inside the floating bar's merged card (2026-12-03; docs/screens/notifications.md) ----------------
    // At the top dock the drawer's window is the card's lower part: no shape or header of its own, put on the card's chat
    // area and sized by [FloatingMerged], which draws the card round it and moves both.

    /** The drawer is the merged card's lower part. */
    private val inMerged = mutableStateOf(false)
    /** Its content has been measured with its messages and writing line: the card may open. */
    private var cardReady = false
    /** The window as it shrinks back into the card, gone once the card's move is over. */
    private var closingView: FrameLayout? = null
    /** The content's height now, in pixels, and the most the card gives it. */
    private var cardWantPx = 0
    internal val cardMost = androidx.compose.runtime.mutableIntStateOf(0)

    /** The chat held in the card (opening, open or closing), else null. */
    internal val cardChat: String? get() = chat.value.takeIf { inMerged.value }

    /** The card is open on [which] now (not while it is measured first, or closing). */
    internal fun cardOpen(which: String?): Boolean = which != null && cardChat == which && cardReady && view != null && closingView == null

    /** The content's height, pixels. */
    internal fun cardHeightWanted(): Int = cardWantPx

    /** A finger on the card or its videos: not a touch "outside" the chat. */
    internal fun ownTouch() {
        ownDownAt = android.os.SystemClock.uptimeMillis()
        touchedAt.longValue = System.currentTimeMillis()
    }

    /** [which]'s chat belongs in the card now: docked at the top with the bar on it. */
    private fun takesCard(which: String): Boolean = FloatingBar.mergedTop() && FloatingBar.pill != null && FloatingBar.chat == which

    /**
     * Opens [which] inside the card ([tapped]: by a tap on her face or the handle, else a message came). False when it
     * can't.
     */
    internal fun openInCard(context: Context, which: String, tapped: Boolean): Boolean {
        val app = context.applicationContext
        closingView?.let { gone(app, it) }
        if (phase != Phase.Floating || view != null || !android.provider.Settings.canDrawOverlays(app)) return false
        if (tapped) {
            synchronized(quiet) { quiet.opened(which) }
            synchronized(logic) {
                if (logic.shown != null && logic.shown != which) logic.closed()
                logic.arrived(which, true, null, false)
            }
        }
        FloatingWindows.unfold()
        if (chat.value != which) opened.value = false
        chat.value = which
        typed.value = ""
        frontApp = app
        inMerged.value = true
        cardReady = false
        cardWantPx = 0
        seeThrough.floatValue = 1f
        split.value = com.chencohen.ptt.ui.contacts.SplitBottom(close = { dismiss(app) }, card = true)
        val screen = addCard(app, whole = false)
        val frame = addDrawer(app)
        if (frame == null || screen == null) {
            removeAll(app)
            inMerged.value = false
            chat.value = null
            synchronized(logic) { logic.closed() }
            return false
        }
        watchScreenOff(app)
        main.postDelayed({ if (view === frame) cardMeasured(app) }, ARRIVE_WAIT_MS)
        Log.i(TAG, "in the card for $which")
        return true
    }

    /** The content is there to be seen: the card opens to it. */
    private fun cardMeasured(context: Context) {
        if (!inMerged.value || cardReady || view == null) return
        cardReady = true
        FloatingMerged.update(context.applicationContext)
    }

    /** A tap on her face while the chat is open: it closes (not "sent away": the next message may open it again). */
    internal fun closeInCard(context: Context) {
        if (inMerged.value) close(context)
    }

    /** The card goes, or changes under the chat (another chat, lifted, a call): the chat's windows go at once. */
    internal fun dropCard(context: Context) {
        if (!inMerged.value) return
        val app = context.applicationContext
        closingView?.let { return gone(app, it) }
        val v = view ?: return
        if (talking.value) endTalk(app, send = false)
        leaving(app)
        view = null
        gone(app, v)
    }

    /** The card's chat window on the screen: its top, [width] by [height], centred. */
    internal fun fitCard(context: Context, y: Int, width: Int, height: Int) {
        if (!inMerged.value) return
        val v = view ?: closingView ?: return
        val p = layout ?: return
        v.alpha = if (cardReady) 1f else 0f
        if (!cardReady || (p.y == y && p.width == width && p.height == height)) return
        p.y = y
        p.width = width
        p.height = height
        runCatching { context.getSystemService(WindowManager::class.java).updateViewLayout(v, p) }
    }

    /** One frame of the card's move: the content [down] in its window, seen only where the card is now ([seen]). */
    internal fun clipCard(down: Float, seen: android.graphics.Rect) {
        if (!inMerged.value) return
        val v = view ?: closingView ?: return
        v.getChildAt(0)?.translationY = down
        v.clipBounds = seen
    }

    /** Where unanswered messages go back to (a silent notification) and answered ones are dropped. */
    @Volatile var notifications: Notifications? = null

    /** The conversation shown was answered (a reply, a burst, or the chat opened): no notification for it after (shared rules). */
    private val answer = com.chencohen.ptt.messaging.QuickReplyAnswer()

    /**
     * A message came into [chat] (Notifications): shows, updates or queues the window; true when the window has it (no
     * notification then).
     */
    fun takes(context: Context, chat: String): Boolean = arrive(context, chat) != QuickReply.Step.None

    /**
     * As [takes], and what it did: [QuickReply.Step.Show] opens the window (the message's sound plays, 2026-11-23,
     * hen: "only on the first"); [QuickReply.Step.Update] (open already) and [QuickReply.Step.Wait] are silent.
     */
    fun arrive(context: Context, chat: String): QuickReply.Step {
        val app = context.applicationContext
        // Dismissed, and the conversation still going on (2026-11-26, hen): a notification, not the window.
        if (synchronized(quiet) { quiet.message(chat, System.currentTimeMillis()) }) {
            Log.i(TAG, "quick reply for $chat: None (dismissed, until the chat is quiet for 5 minutes)")
            return QuickReply.Step.None
        }
        val setting = messagingState(app).value.talkSettings.quickReplyIn(chat)
        val overlay = android.provider.Settings.canDrawOverlays(app)
        val screenOn = app.getSystemService(android.os.PowerManager::class.java).isInteractive
        val inFront = chatInFront(app)
        // Growing into the chat or shrinking back counts as busy: another conversation waits its turn.
        val busy = typed.value.isNotBlank() || talking.value || phase != Phase.Floating
        // A game or a video has the whole screen (2026-12-12, hen: "if the user is playing a game or something full
        // screen then the floating chat should fallback to normal notification"). The floating bar's window knows it
        // already; without the bar, the drawer's own window finds out before it comes down ([fullScreenProbe]).
        val full = FloatingWindows.pillWindow != null && FloatingWindows.fullScreen && view == null
        val step = synchronized(logic) { logic.arrived(chat, setting && overlay && screenOn && !full, inFront, busy) }
        Log.i(TAG, "quick reply for $chat: $step (setting $setting, over other apps $overlay, screen on $screenOn, open in front $inFront, busy $busy, full screen $full)")
        if (step is QuickReply.Step.Show) main.post { show(app, step.chat) }
        if (step is QuickReply.Step.Update) main.post { answer.more() }
        return step
    }

    /**
     * A tap on [which]'s voice pill or its chip at the top (2026-12-19, hen chose "C, no bar"): the drawer opens on it.
     * It is my own ask: whatever the Floating chat setting says, though it was dismissed until quiet (that ends here),
     * and over a full-screen app too ([askedFor]: the drawer's probe doesn't send it back to a notification).
     */
    /** The pill a tap opened the drawer from, when the row's (FloatingRow): it grows out of it. */
    private var askedFrom: FloatingCall.Rest? = null

    internal fun ask(context: Context, which: String, from: FloatingCall.Rest? = null) = main.post {
        askedFrom = from
        val app = context.applicationContext
        if (!android.provider.Settings.canDrawOverlays(app)) return@post
        chatOpened(which)
        if (phase != Phase.Floating) return@post
        val step = synchronized(logic) { logic.asked(which) }
        Log.i(TAG, "quick reply for $which: $step (asked from the row at the top)")
        askedFor = which
        if (step is QuickReply.Step.Show) show(app, which)
    }

    /** The chat the drawer was asked for by a tap ([ask]): no full-screen fallback for it. */
    private var askedFor: String? = null

    /** The window is open on [chat] now (TalkBubble: no bottom pill over it; the window tells the live row itself). */
    fun showing(chat: String): Boolean = view != null && this.chat.value == chat

    /** Debug builds: as [takes] for a message from [chat]; [fresh]: as if it hadn't been dismissed before. */
    fun arrived(context: Context, chat: String, fresh: Boolean = true) {
        if (fresh) chatOpened(chat)
        takes(context, chat)
    }

    /**
     * Whether the screen was free for the drawer that is on its way ([show]), for [probeChat]: the drawer's window is
     * added unseen above the screen, and its first insets say whether the status bar shows. Hidden, a game or a video
     * has the whole screen: the drawer goes before it is seen and the message is a normal notification
     * ([fullScreenFallback]). Main thread.
     */
    private enum class Probe { WAITING, FREE, FULL }
    private var probe: Probe? = null
    private var probeChat: String? = null
    /** The opening message's sound waits for the probe ([alertWhenShown]). */
    private var alertWaiting = false

    /**
     * The message that opened the window sounds (MessageAlert), once the window is sure to show: at once, or when the
     * drawer's probe found the screen free; not at all when it fell back to a notification, which sounds itself.
     */
    fun alertWhenShown(context: Context) = main.post {
        val app = context.applicationContext
        when (probe) {
            Probe.WAITING -> alertWaiting = true
            Probe.FULL -> Unit
            null, Probe.FREE -> MessageAlert.play(app)
        }
    }

    /** The drawer's window got its first insets: the screen is free, or a full-screen app has it. */
    private fun fullScreenProbe(app: Context, frame: android.view.View, which: String, insets: android.view.WindowInsets) {
        if (probe != Probe.WAITING || probeChat != which || view !== frame) return
        // Asked for by a tap: it shows, full screen or not.
        val full = !insets.isVisible(android.view.WindowInsets.Type.statusBars()) && askedFor != which
        Log.i(TAG, "drawer for $which: ${if (full) "a full-screen app has the screen, a notification instead" else "the screen is free"}")
        if (!full) {
            probeFree(app)
            return
        }
        probe = Probe.FULL
        alertWaiting = false
        main.post { fullScreenFallback(app, frame, which) }
    }

    private fun probeFree(app: Context) {
        if (probe != Probe.WAITING) return
        probe = Probe.FREE
        if (alertWaiting) MessageAlert.play(app)
        alertWaiting = false
    }

    /** The drawer goes before it was seen, and [which]'s messages are a normal notification, sounding as always. */
    private fun fullScreenFallback(app: Context, frame: android.view.View, which: String) {
        if (view !== frame || chat.value != which || phase != Phase.Floating) return
        setWindowChat(app, null)
        forgetRevealed(app)
        answer.answer()
        notifications?.fullScreen(which)
        gone(app, frame)
    }

    private fun show(context: Context, which: String) {
        // A new drawer probes again; one already there (another message, another chat) was found free already.
        if (view == null) {
            probe = null
            alertWaiting = false
        }
        if (phase != Phase.Floating) return
        // Held in the card: another chat's message takes the drawer's own window, as ever.
        if (inMerged.value && chat.value != which) dropCard(context)
        if (takesCard(which)) {
            if (view == null) openInCard(context, which, tapped = false)
            return
        }
        // Switching away from one left unanswered: its notification, silent.
        answer.switching(chat.value, which)?.let { notifications?.unanswered(it) }
        if (chat.value != which) {
            setWindowChat(context, null)
            forgetRevealed(context)
            opened.value = false
            FloatingPictures.drop("another chat", keepReady = view != null)
        }
        typed.value = ""
        chat.value = which
        frontApp = context.applicationContext
        tellFront()
        if (view != null) return
        val wm = context.getSystemService(WindowManager::class.java)
        val app = context.applicationContext
        split.value = com.chencohen.ptt.ui.contacts.SplitBottom(close = { dismiss(app) })
        // The conversation screen first, so the drawer is over it (as it grows into the chat, the drawer goes under it).
        val screen = addCard(context, whole = false)
        val frame = addDrawer(context)
        val params = layout
        if (frame == null || params == null || screen == null) {
            removeAll(app)
            synchronized(logic) { logic.closed() }
            return
        }
        // Unseen above the screen until its first insets say no full-screen app has it ([fullScreenProbe]).
        probe = Probe.WAITING
        probeChat = which
        frame.setOnApplyWindowInsetsListener { v, insets ->
            fullScreenProbe(app, frame, which, insets)
            v.onApplyWindowInsets(insets)
        }
        // It comes down from the top edge, gently, untouchable and a little see-through for a moment (OverlayArrival),
        // once it knows how tall it is (a frame or two), or after a moment without; the keyboard waits for a tap.
        // Opened by a tap: solid and touchable from its first frame (DrawerMorph.solid; 2026-12-20, hen: "the entrance
        // ... is with transparent to indicate clicking below, it shouldn't"); with the pill on screen it grows out of
        // it (DrawerMorph.morphs), else it comes down from the top, solid.
        val asked = askedFor == which
        val kept = DrawerResize.fromShare(keptShare(app), screenHeight)
        handSized.value = asked && kept != null
        handPx.intValue = if (asked) kept ?: 0 else 0
        if (com.chencohen.ptt.talk.live.DrawerMorph.solid(asked)) {
            seeThrough.floatValue = 1f
            firstFit = null
            val from = askedFrom?.takeIf { it.chat == which }
                ?: FloatingCall.rest?.takeIf { it.chat == which && FloatingCall.showing(which) }
            askedFrom = null
            morphBack.value = null
            if (com.chencohen.ptt.talk.live.DrawerMorph.morphs(asked, from != null)) {
                // Unseen until it has laid itself out and drawn itself, the call at the pill's very place (the first
                // frame of a drawer can take a while): then it shows and grows.
                frame.translationY = 0f
                frame.alpha = 0f
                morphFrom.value = from
                morphT.floatValue = 0f
                val grow = Runnable {
                    if (view !== frame || growing == null) return@Runnable
                    growing = null
                    frame.alpha = 1f
                    runMorph(1f) {}
                }
                growing = grow
                main.postDelayed(grow, GROW_WAIT_MS)
                // It grows once it has drawn itself unseen, a frame later: the call's window lets its pill go on
                // that frame ([callShown]); the row's pill stays over the drawer.
                frame.viewTreeObserver.addOnDrawListener(object : android.view.ViewTreeObserver.OnDrawListener {
                    private var done = false
                    override fun onDraw() {
                        if (done) return
                        done = true
                        main.post {
                            runCatching { frame.viewTreeObserver.removeOnDrawListener(this) }
                            if (growing === grow) { main.removeCallbacks(grow); grow.run() }
                        }
                    }
                })
                Log.i(TAG, "grows out of the pill for $which")
            } else {
                morphFrom.value = null
                morphT.floatValue = 1f
                frame.translationY = -(drawnHeight(frame) + params.y).toFloat()
                frame.glideTo(y = 0f, ms = OverlayArrival.ENTER_MS, ease = android.view.animation.DecelerateInterpolator(1.5f))
            }
            watchScreenOff(app)
            FloatingPictures.drawerArrives(app)
            Log.i(TAG, "shown for $which (asked)")
            return
        }
        morphFrom.value = null
        morphBack.value = null
        morphT.floatValue = 1f
        // The message it comes for, if it is a picture of theirs: it comes alone at the top first, and the drawer comes
        // down as it goes home (FloatingPictures).
        run {
            val newest = (messagingState(app).value.conversations[which].orEmpty() + debugMessages.value.filter { it.user == which })
                .lastOrNull { !it.deleted && it.call == null }
            // A new drawer: nothing of an earlier one's pictures is left waiting or showing.
            FloatingPictures.drop("a new drawer")
            // Words left in the box: I'm writing here, the picture is a bubble only.
            if (newest != null && FloatingBubbles.fresh(newest, System.currentTimeMillis()) && FloatingPicture.centres(newest, busy = typed.value.isNotBlank())) {
                FloatingPictures.offer(app, newest)
            }
        }
        frame.translationY = -screenHeight.toFloat()
        var arrived = false
        val arrive = {
            if (!arrived && view === frame && phase == Phase.Floating && probe != Probe.FULL) {
                arrived = true
                // No insets came (never seen so far): it shows, and the message sounds.
                if (probeChat == which) probeFree(app)
                firstFit = null
                val come = {
                    if (view === frame && phase == Phase.Floating) {
                        // Seen again, after a picture alone ([pictureAlone]); OverlayArrival makes it untouchable a moment.
                        params.alpha = 1f
                        arriveFrom = -(drawnHeight(frame) + params.y).toFloat()
                        OverlayArrival.arrive(wm, frame, params, frame, arriveFrom) { a -> seeThrough.floatValue = a }
                        FloatingPictures.drawerArrives(app)
                    }
                }
                // A picture of theirs comes alone at the top first, and the drawer as it goes home (FloatingPictures).
                if (FloatingPictures.before(app, come)) pictureAlone(wm, frame, params) else come()
            }
        }
        firstFit = { main.post(arrive) }
        main.postDelayed(arrive, ARRIVE_WAIT_MS)
        watchScreenOff(app)
        Log.i(TAG, "shown for $which")
    }

    /**
     * The window over the whole screen the floating bar's pill grows into the chat in ([growFrom]). Null when Android
     * wouldn't add it.
     */
    private fun addWindow(context: Context): FrameLayout? {
        val wm = context.getSystemService(WindowManager::class.java)
        val metrics = wm.currentWindowMetrics
        val o = owner ?: Owner().also { owner = it }
        val compose = ComposeView(context).apply {
            keepsTime(o)
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setViewTreeViewModelStoreOwner(o)
            setContent { TalkTheme { Window(context, inCard = false) } }
        }
        val frame = FrameLayout(context)
        // Compose looks for its lifecycle from the window's root view: set on the ComposeView alone, it crashed the
        // app as the window attached (2026-11-23, hen: "the window doesn't appear").
        frame.setViewTreeLifecycleOwner(o)
        frame.setViewTreeSavedStateRegistryOwner(o)
        frame.setViewTreeViewModelStoreOwner(o)
        frame.addView(compose)
        statusBar = metrics.windowInsets.getInsets(android.view.WindowInsets.Type.statusBars()).top
        screenHeight = metrics.bounds.height()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            metrics.bounds.height(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or NO_KEYS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            fitInsetsTypes = 0
            // Up to the screen's very top when it grows into the chat, under the status bar and the camera's cutout.
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setCanPlayMoveAnimation(false)
            windowAnimations = R.style.NoWindowAnimation
            title = "Talk quick reply"
        }
        layout = params
        return try {
            wm.addView(frame, params)
            view = frame
            TalkBubble.sheetOpen(true)
            o.start()
            frame
        } catch (e: Exception) {
            Log.w(TAG, "can't show the quick-reply window", e)
            if (card == null) {
                o.stop()
                owner = null
            }
            layout = null
            null
        }
    }

    /**
     * Under the open drawer, a clear window over the whole screen that takes a touch outside the drawer: it closes the
     * drawer and the touch goes no further, so nothing below is tapped or scrolled (2026-12-20, hen: "i want that
     * tapping outside the chat will hide the chat without passing the tap"). Touchable only while the drawer would
     * close on blur (shared QuickReply.outsideEats: nothing written, Push not held) and is floating; otherwise a touch
     * outside passes as before. It never takes the keys, so Back and the system's gestures are as they were.
     */
    private var catcher: android.view.View? = null
    private var catcherLayout: WindowManager.LayoutParams? = null

    private fun addCatcher(context: Context) {
        if (catcher != null) return
        val wm = context.getSystemService(WindowManager::class.java)
        val v = object : android.view.View(context) {
            override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
                if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                    Log.i(TAG, "a touch outside, taken: sent away")
                    dismiss(context)
                }
                return true
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSPARENT,
        ).apply {
            gravity = Gravity.TOP
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setCanPlayMoveAnimation(false)
            windowAnimations = R.style.NoWindowAnimation
            title = "Talk quick reply outside"
            // Clear while it takes no touches ([syncCatcher]).
            alpha = 0f
        }
        runCatching { wm.addView(v, params) }.onSuccess { catcher = v; catcherLayout = params }
            .onFailure { Log.w(TAG, "can't add the outside catcher", it) }
    }

    /** The catcher takes touches only while a touch outside would close the drawer (see [addCatcher]). */
    private fun syncCatcher(context: Context) {
        val c = catcher ?: return
        val p = catcherLayout ?: return
        if (view == null) return dropCatcher(context)
        val eats = phase == Phase.Floating && !morphing.value && closingView == null && !FloatingPictures.active &&
            QuickReply.outsideEats(typed.value, talking.value || (inMerged.value && FloatingBar.heldHere()))
        val flags = if (eats) p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv() else p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        // Not taking touches it is wholly clear (alpha 0): Android 12 and later drop a touch that passes through another
        // app's window that is seen, and this one covers the whole screen (an incoming picture's app beside it,
        // FloatingPictures; something written in the drawer and a tap on the app below).
        val alpha = if (eats) 1f else 0f
        if (flags == p.flags && alpha == p.alpha) return
        p.flags = flags
        p.alpha = alpha
        runCatching { context.getSystemService(WindowManager::class.java).updateViewLayout(c, p) }
    }

    private fun dropCatcher(context: Context) {
        val c = catcher ?: return
        catcher = null
        catcherLayout = null
        runCatching { context.getSystemService(WindowManager::class.java).removeView(c) }
    }

    /**
     * The drawer, at the top of the screen (2026-12-01, hen): one window, as tall as what it holds ([fitDrawer]),
     * under the live row when there is one ([TalkBubble.topRoom]), else against the screen's edge. It doesn't take the
     * keys as it comes (2026-11-26, hen's recording: it took the focus while he typed in another app, and that app's
     * keyboard closed under his fingers); the app in use keeps its keyboard, and a touch on the drawer gives it the keys
     * ([takeKeys]). Without the keys a touch outside it sends it away ([outside]); with them, losing them does ([focused]).
     */
    private fun addDrawer(context: Context): FrameLayout? {
        val wm = context.getSystemService(WindowManager::class.java)
        val metrics = wm.currentWindowMetrics
        val o = owner ?: Owner().also { owner = it }
        val compose = ComposeView(context).apply {
            keepsTime(o)
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setViewTreeViewModelStoreOwner(o)
            // In the merged card, on the card's dark whatever the phone's theme is.
            setContent {
                if (inMerged.value) {
                    com.chencohen.ptt.ui.style.LibraryTheme(dark = true) {
                        Box(Modifier.semantics { testTagsAsResourceId = true }) { Drawer(context) }
                    }
                } else TalkTheme { Drawer(context) }
            }
        }
        val frame = object : FrameLayout(context) {
            // Back closes it (the window takes keys once it was touched).
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    dismiss(context)
                    return true
                }
                return super.dispatchKeyEvent(event)
            }

            // The first touch makes it the window in use. As the finger lifts, not under it: the window changes then,
            // and a touch in progress isn't disturbed.
            override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
                // In the card only what the card shows of it takes touches.
                if (event.actionMasked == android.view.MotionEvent.ACTION_OUTSIDE) {
                    outside(context)
                    return true
                }
                if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) ownDownAt = android.os.SystemClock.uptimeMillis()
                touchRawY = event.rawY
                val handled = super.dispatchTouchEvent(event)
                if (event.actionMasked == android.view.MotionEvent.ACTION_UP || event.actionMasked == android.view.MotionEvent.ACTION_CANCEL) post { takeKeys(context) }
                // A touch on the drawer while a picture rests (the box tapped, before its keyboard is up): it goes home now.
                if (event.actionMasked == android.view.MotionEvent.ACTION_UP && FloatingPictures.active) FloatingPictures.busy("a touch on the drawer")
                return handled
            }

            override fun onWindowFocusChanged(hasFocus: Boolean) {
                super.onWindowFocusChanged(hasFocus)
                focused(context, this, hasFocus)
            }
        }
        frame.setViewTreeLifecycleOwner(o)
        frame.setViewTreeSavedStateRegistryOwner(o)
        frame.setViewTreeViewModelStoreOwner(o)
        frame.addView(compose)
        statusBar = metrics.windowInsets.getInsets(android.view.WindowInsets.Type.statusBars()).top
        screenHeight = metrics.bounds.height()
        val d = context.resources.displayMetrics.density
        drawerTop = TalkBubble.topRoom.intValue.takeIf { it > 0 }?.let { it + (CARD_GAP_DP * d).toInt() } ?: 0
        pulled = 0f
        arriveFrom = 0f
        drawerSized = false
        sizedInside.value = false
        pictureShort = false
        touchHeight = -1
        hadFocus = false
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            (DRAWER_GUESS_DP * d).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // With "alt focusable" it still counts as a window that uses the keyboard (it stays clear of it); the
            // frame reaches past the screen's top edge on the way in and out.
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or NO_KEYS or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP
            y = drawerTop
            // The keyboard is at the bottom: the drawer stays where it is.
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            // Its height changes with what it holds; Android would slide a window whose place changed (2026-11-26).
            setCanPlayMoveAnimation(false)
            windowAnimations = R.style.NoWindowAnimation
            title = "Talk quick reply"
        }
        if (inMerged.value) {
            // The card's lower part: its width and place are the card's ([fitCard]); unseen until it opens.
            params.width = metrics.bounds.width() - (2 * com.chencohen.ptt.talk.live.MergedCard.SIDE_MARGIN * d).toInt()
            params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            frame.alpha = 0f
        }
        layout = params
        // Under the drawer (added first, so the drawer is above it).
        addCatcher(context)
        return try {
            wm.addView(frame, params)
            view = frame
            if (!inMerged.value) TalkBubble.sheetOpen(true)
            o.start()
            frame
        } catch (e: Exception) {
            Log.w(TAG, "can't show the quick-reply drawer", e)
            if (card == null) {
                o.stop()
                owner = null
            }
            layout = null
            null
        }
    }

    /**
     * The conversation screen's window ([card]), over the whole screen, never taking the keys: unseen and untouchable
     * while the chat floats, or seen ([whole]: coming back from the app's chat). Null when Android wouldn't add it.
     */
    private fun addCard(context: Context, whole: Boolean): FrameLayout? {
        val wm = context.getSystemService(WindowManager::class.java)
        val metrics = wm.currentWindowMetrics
        val o = owner ?: Owner().also { owner = it }
        val dress = { v: android.view.View ->
            v.setViewTreeLifecycleOwner(o)
            v.setViewTreeSavedStateRegistryOwner(o)
            v.setViewTreeViewModelStoreOwner(o)
        }
        val compose = ComposeView(context).apply {
            keepsTime(o)
            dress(this)
            // The writing line it draws for the merged card takes the card's dark with it.
            setContent {
                if (inMerged.value) com.chencohen.ptt.ui.style.LibraryTheme(dark = true) { Window(context, inCard = true) }
                else TalkTheme { Window(context, inCard = true) }
            }
        }
        val frame = FrameLayout(context)
        dress(frame)
        frame.addView(compose)
        val insets = metrics.windowInsets
        statusBar = insets.getInsets(android.view.WindowInsets.Type.statusBars()).top
        screenHeight = metrics.bounds.height()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            screenHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setCanPlayMoveAnimation(false)
            windowAnimations = R.style.NoWindowAnimation
            title = "Talk quick reply chat"
        }
        screenShows(params, whole)
        cardLayout = params
        return try {
            wm.addView(frame, params)
            card = frame
            if (!inMerged.value) TalkBubble.sheetOpen(true)
            o.start()
            drawerMessages.value = emptyList()
            frame
        } catch (e: Exception) {
            Log.w(TAG, "can't show the quick-reply chat", e)
            cardLayout = null
            null
        }
    }

    /**
     * Whether the conversation screen's window [shows] (growing into the chat, or back). Unseen it is wholly clear
     * (alpha 0) and untouchable, so Android lets every touch through it to the app below.
     */
    private fun screenShows(params: WindowManager.LayoutParams, shows: Boolean) {
        params.alpha = if (shows) 1f else 0f
        params.flags = if (shows) params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    }

    private fun setScreenShows(context: Context, shows: Boolean) {
        val c = card ?: return
        val p = cardLayout ?: return
        screenShows(p, shows)
        runCatching { context.getSystemService(WindowManager::class.java).updateViewLayout(c, p) }
    }

    /** Both windows go at once (Android wouldn't add one of them). */
    private fun removeAll(app: Context) {
        val wm = app.getSystemService(WindowManager::class.java)
        view?.let { runCatching { wm.removeView(it) } }
        card?.let { runCatching { wm.removeView(it) } }
        dropCatcher(app)
        releaseCall(app)
        drawerAnim?.cancel()
        unwatchScreenOff(app)
        view = null
        card = null
        layout = null
        cardLayout = null
        split.value = null
        owner?.stop()
        owner = null
        TalkBubble.sheetOpen(false)
    }

    /** When a finger last went down on the drawer, or on a window of the screen's own over it (the Hang up's menu). */
    private var ownDownAt = 0L
    /**
     * The finger's height on the screen in the touch being handled: a pull on the handle moves the window, and the
     * window's place read back while it moves lags the finger's place in it, so the two never add up (2026-12-21, hen's
     * recording: the drawer jumped between two places ~25 times a second as the handle was dragged).
     */
    private var touchRawY = 0f

    /**
     * A touch outside the drawer (2026-11-29, hen: "tapping outside the floating window should dismiss"): sent away,
     * and the touch goes on to the app under it. Android says nothing of where it was (a tap on a keyboard is outside
     * too, and a window with the keys keeps them when the app below is tapped), so not while a keyboard is up, which
     * is the writing line in use, nor while something is written or Push is held.
     */
    private fun outside(context: Context) {
        if (phase != Phase.Floating || morphing.value) return
        // A picture shows over the app or goes home (FloatingPictures): a touch outside is the app's, the drawer stays.
        if (FloatingPictures.active) return
        val v = view ?: return
        val at = android.os.SystemClock.uptimeMillis()
        main.postDelayed({
            if (view !== v || phase != Phase.Floating || morphing.value) return@postDelayed
            if (ownDownAt != 0L && kotlin.math.abs(ownDownAt - at) < OUTSIDE_TOGETHER_MS) return@postDelayed
            if (v.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true) return@postDelayed
            if (!QuickReply.closesOnBlur(typed.value, talking.value || (inMerged.value && FloatingBar.heldHere()))) return@postDelayed
            if (FloatingPictures.active) return@postDelayed
            Log.i(TAG, "a touch outside: sent away")
            dismiss(context)
        }, OUTSIDE_WAIT_MS)
    }

    /**
     * The drawer's window gained or lost the keys (2026-12-01, hen: "close on blur"). Losing them (another app coming to
     * the front, the notification shade) sends it away, unless something is written or Push is held, or a
     * window of its own over it (the Hang up's menu) has the keys now, or it is growing into the chat.
     */
    private fun focused(context: Context, v: android.view.View, has: Boolean) {
        if (v !== view) return
        if (has) {
            hadFocus = true
            return
        }
        if (!hadFocus || phase != Phase.Floating) return
        hadFocus = false
        main.postDelayed({
            if (view !== v || v.hasWindowFocus() || phase != Phase.Floating || morphing.value) return@postDelayed
            if (android.os.SystemClock.uptimeMillis() - ownDownAt < OWN_TOUCH_MS) return@postDelayed
            if (!QuickReply.closesOnBlur(typed.value, talking.value || (inMerged.value && FloatingBar.heldHere()))) return@postDelayed
            Log.i(TAG, "lost the keys: sent away")
            dismiss(context)
        }, BLUR_WAIT_MS)
    }

    /** The screen going off closes it (not as a dismissal: it isn't "not now"). */
    private fun watchScreenOff(app: Context) {
        if (screenOff != null) return
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                Log.i(TAG, "screen off: closed")
                close(app)
            }
        }
        screenOff = receiver
        runCatching { app.registerReceiver(receiver, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF)) }
    }

    private fun unwatchScreenOff(app: Context) {
        screenOff?.let { runCatching { app.unregisterReceiver(it) } }
        screenOff = null
    }

    /** The keyboard goes down (the chat grows over the drawer). */
    private fun keyboardDown() {
        val parts = split.value ?: return
        parts.focusManager?.clearFocus()
        parts.keyboard?.hide()
    }

    /** The window takes the keys (a touch on it): its field can be written in, and Back closes it. */
    private fun takeKeys(context: Context) {
        val v = view ?: return
        val p = layout ?: return
        if (phase != Phase.Floating || p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0) return
        p.flags = p.flags and NO_KEYS.inv()
        runCatching { context.getSystemService(WindowManager::class.java).updateViewLayout(v, p) }
    }

    /**
     * The user sends the window away (×, a swipe down, Back): closed, and that conversation's next messages are
     * notifications until it goes quiet (QuickReplyQuiet). Closing by itself, untouched, isn't that.
     */
    private fun dismiss(context: Context) {
        if (phase == Phase.Floating && view != null) chat.value?.let { c -> synchronized(quiet) { quiet.dismissed(c, System.currentTimeMillis()) } }
        close(context)
    }

    /**
     * The call opens in full screen from the drawer (its expand button, the far end, a tile): the drawer goes at once,
     * not as a dismissal. Left there under the app it kept the keys, so Back went to it, not to full screen
     * (2026-12-20, emulator: three Backs to get back to the floating window).
     */
    fun forFullScreen(context: Context) = main.post {
        val app = context.applicationContext
        if (phase != Phase.Floating) return@post
        val v = view ?: return@post
        leaving(app)
        view = null
        gone(app, v)
    }

    /** Closes the window, sliding it down off the screen; the next conversation waiting shows. */
    fun close(context: Context) = main.post {
        val app = context.applicationContext
        // Growing into the chat or shrinking back: that ends it, not this.
        if (phase != Phase.Floating) return@post
        if (talking.value) endTalk(app, send = false)
        val v = view ?: return@post
        val which = chat.value
        // Grown out of the row's pill or chip, which stayed over it: back into it, if it is still there.
        val rowBack = morphFrom.value?.takeIf { it.frame != null && it.chat == which && FloatingRow.pillShows(it.chat) }
        if (!inMerged.value && rowBack != null) {
            leaving(app)
            view = null
            closingView = v
            TalkBubble.sheetOpen(false)
            morphBack.value = rowBack
            Log.i(TAG, "back into the row's pill for $which")
            runMorph(0f) { if (closingView === v) gone(app, v) }
            return@post
        }
        val back = FloatingCall.rest?.takeIf { it.chat == which }
        if (!inMerged.value && which != null && com.chencohen.ptt.talk.live.DrawerMorph.morphsBack(callDrawn == which, FloatingCall.returnsTo(app, which), back != null)) {
            // Back into the pill (DrawerMorph): the contents fade, the surface shrinks into the header, the call's items
            // go back to the pill's resting frames; there the pill's own window takes over (with those very looks)
            // and the drawer goes a moment later, so no frame has two pills or none.
            leaving(app)
            view = null
            closingView = v
            TalkBubble.sheetOpen(false)
            morphBack.value = back
            Log.i(TAG, "back into the pill for $which")
            runMorph(0f) {
                FloatingCall.handBack = which to back!!.looks
                callDrawn = null
                FloatingCall.sync(app)
                main.postDelayed({ if (closingView === v) gone(app, v) }, 80)
                main.postDelayed({ if (FloatingCall.handBack?.first == which) FloatingCall.handBack = null }, 800)
            }
            return@post
        }
        leaving(app)
        view = null
        if (inMerged.value) {
            // The card shrinks back over it in its own move; then the windows go.
            closingView = v
            FloatingMerged.update(app)
            main.postDelayed({ if (closingView === v) gone(app, v) }, MOVE_MS + 80)
            return@post
        }
        TalkBubble.sheetOpen(false)
        // Someone still live in it: the floating window takes over (FloatingStore: the chat isn't the floating chat's
        // any more), its row at the top staying as it is.
        // The drawer goes up and away through the top edge, in one move.
        drawerAnim?.cancel()
        v.glideTo(y = -(drawnHeight(v) + (layout?.y ?: 0)).toFloat(), ms = SLIDE_MS, ease = android.view.animation.AccelerateInterpolator()) { gone(app, v) }
    }

    /** What closing the chat says and keeps, before its window goes. */
    private fun leaving(app: Context) {
        dropCatcher(app)
        // A picture over it leaves with it.
        FloatingPictures.drop("the drawer goes")
        val which = chat.value
        setWindowChat(app, null)
        forgetRevealed(app)
        which?.let {
            if (typed.value.isNotBlank()) {
                sendTyping(app, it, false)
                sendDraft(app, it, "")
            }
        }
        answer.closing(which)?.let { notifications?.unanswered(it) }
        Log.i(TAG, "closed $which (answered ${answer.answered})")
    }

    /** [v], the window, leaves the screen for good; the next conversation waiting shows. */
    private fun gone(app: Context, v: android.view.View) {
        askedFor = null
        FloatingPictures.drop("the drawer went")
        runCatching { app.getSystemService(WindowManager::class.java).removeView(v) }
        if (view === v) view = null
        dropCatcher(app)
        growing?.let { main.removeCallbacks(it) }
        growing = null
        v.alpha = 1f
        morphAnim?.cancel()
        morphFrom.value = null
        morphBack.value = null
        morphT.floatValue = 1f
        releaseCall(app)
        closingView = null
        inMerged.value = false
        cardReady = false
        card?.let { c -> runCatching { app.getSystemService(WindowManager::class.java).removeView(c) } }
        card = null
        cardLayout = null
        drawerAnim?.cancel()
        unwatchScreenOff(app)
        drawerMessages.value = emptyList()
        opened.value = false
        handSized.value = false
        forgetRevealed(app)
        split.value = null
        pulled = 0f
        drawerSized = false
        sizedInside.value = false
        touchHeight = -1
        firstFit = null
        if (view == null) TalkBubble.sheetOpen(false)
        owner?.stop()
        owner = null
        layout = null
        chat.value = null
        typed.value = ""
        answer.gone()
        morph?.cancel()
        morph = null
        phase = Phase.Floating
        grow.floatValue = 0f
        morphing.value = false
        full.value = false
        origin.value = null
        synchronized(logic) { logic.closed(chatInFront(app)) }?.let { show(app, it) }
    }

    /**
     * The drawer pulled up by [dy] pixels so far (negative) by a finger on its handle or header; [done]: let go. Past
     * [PULL_DP] it goes; else it comes back down.
     */
    private fun dragDrawer(context: Context, dy: Float, done: Boolean) {
        val v = view ?: return
        val p = layout ?: return
        if (phase != Phase.Floating) return
        val wm = context.getSystemService(WindowManager::class.java)
        val enough = PULL_DP * context.resources.displayMetrics.density
        // In the card the window stays where the card is: a pull far enough closes it.
        if (inMerged.value) {
            if (done && -dy > enough) dismiss(context)
            return
        }
        if (!done) {
            pulled = dy.coerceAtMost(0f)
            p.y = drawerTop + pulled.toInt()
            runCatching { wm.updateViewLayout(v, p) }
        } else if (-dy > enough) {
            dismiss(context)
        } else {
            val from = pulled
            drawerAnim?.cancel()
            drawerAnim = android.animation.ValueAnimator.ofFloat(from, 0f).apply {
                duration = SLIDE_MS
                addUpdateListener {
                    pulled = it.animatedValue as Float
                    p.y = drawerTop + pulled.toInt()
                    runCatching { wm.updateViewLayout(v, p) }
                }
                startKept()
            }
        }
    }

    /** A pull on the grabber or the header starts: from the height it is drawn at. */
    private fun startResize() {
        drawerAnim?.cancel()
        drawerAnim = null
        resizeStart = cardHeight.intValue
        handPx.intValue = resizeStart
        handSized.value = true
    }

    /**
     * The drawer resized by a pull of [dy] pixels (down grows it), 1:1 inside its window, which never changes size
     * ([sizedInside]): its drawn height and the touchable part move together in one frame. Past its least it goes up
     * with the finger; let go there by [DrawerResize.CLOSE_DP], or flung up at its least, it closes; else it comes back
     * and its height is kept. In the card the card's own pull stays ([dragDrawer]).
     */
    private fun resizeDrawer(context: Context, dy: Float, done: Boolean, velocity: Float = 0f) {
        if (inMerged.value) {
            dragDrawer(context, dy, done)
            return
        }
        val v = view ?: return
        if (phase != Phase.Floating) return
        val least = chromePx.intValue.takeIf { it > 0 } ?: resizeStart
        val h = DrawerResize.height(resizeStart, dy, least, handMostPx)
        val beyond = DrawerResize.beyond(resizeStart, dy, least)
        if (!done) {
            handPx.intValue = h
            cardHeight.intValue = h
            touchOnly(v, h)
            moveDrawer(context, -beyond)
            return
        }
        Log.i(TAG, "resized to $h (least $least, most $handMostPx, screen $screenHeight, top $drawerTop)")
        val dp = context.resources.displayMetrics.density
        if (DrawerResize.closes(beyond / dp, velocity, atLeast = h <= least)) {
            dismiss(context)
            return
        }
        DrawerResize.share(h, screenHeight)?.let { share ->
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putFloat(KEY_SHARE, share).apply()
            savedShare = share
        }
        if (pulled != 0f) slideBack(context)
    }

    private var savedShare: Float? = null
    private var shareRead = false
    private fun keptShare(context: Context): Float? {
        if (!shareRead) {
            shareRead = true
            savedShare = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat(KEY_SHARE, 0f).takeIf { it > 0f }
        }
        return savedShare
    }

    /** The drawer's window [dy] pixels above its place (0 or less). */
    private fun moveDrawer(context: Context, dy: Float) {
        val v = view ?: return
        val p = layout ?: return
        pulled = dy.coerceAtMost(0f)
        p.y = drawerTop + pulled.toInt()
        runCatching { context.getSystemService(WindowManager::class.java).updateViewLayout(v, p) }
    }

    /** Back to its place, in [SLIDE_MS]. */
    private fun slideBack(context: Context) {
        val v = view ?: return
        val p = layout ?: return
        val wm = context.getSystemService(WindowManager::class.java)
        val from = pulled
        drawerAnim?.cancel()
        drawerAnim = android.animation.ValueAnimator.ofFloat(from, 0f).apply {
            duration = SLIDE_MS
            addUpdateListener {
                pulled = it.animatedValue as Float
                p.y = drawerTop + pulled.toInt()
                runCatching { wm.updateViewLayout(v, p) }
            }
            startKept()
        }
    }

    /**
     * The drawer's window is [wanted] pixels tall, its content's height: the first time at once, then in one move
     * (300 ms, eased) as messages come and go.
     */
    private fun fitDrawer(context: Context, wanted: Int) {
        val v = view ?: return
        val p = layout ?: return
        // While it grows into the chat it keeps what it grows out of; back from the chat (not floating yet) it is
        // sized at once, so the chat shrinks to its place.
        if (phase == Phase.Growing || phase == Phase.Handing || wanted <= 0 || split.value == null) return
        if (inMerged.value) {
            if (cardWantPx != wanted) {
                cardWantPx = wanted
                // After this layout pass: the card works out its move from it.
                main.post { if (cardReady) FloatingMerged.update(context.applicationContext) }
            }
            return
        }
        val wm = context.getSystemService(WindowManager::class.java)
        // Cut short under a resting picture: whole again before it grows or shrinks.
        if (pictureShort) pictureRests(context, false)
        cardTop.intValue = drawerTop
        wantedPx = wanted
        val tall = (screenHeight - drawerTop).coerceAtLeast(wanted)
        if (!drawerSized || phase != Phase.Floating || !sizedInside.value) {
            // First (or back from the chat): the window takes its whole height once; the drawer comes in at its own.
            val from = if (drawerSized && phase == Phase.Floating) p.height.coerceAtMost(tall) else wanted
            val first = !drawerSized || phase != Phase.Floating
            drawerSized = true
            sizedInside.value = true
            p.height = tall
            tallPx = tall
            pictureShort = false
            cardHeight.intValue = if (first) wanted else from
            touchOnly(v, if (first) wanted else maxOf(from, wanted))
            runCatching { wm.updateViewLayout(v, p) }
            if (first) {
                firstFit?.invoke()
                return
            }
        }
        if (cardHeight.intValue == wanted && drawerAnim == null) return
        val from = cardHeight.intValue
        drawerAnim?.cancel()
        // Touchable over the larger of the two while it moves; its own height once it is there.
        touchOnly(v, maxOf(from, wanted))
        drawerAnim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = MOVE_MS
            interpolator = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener { cardHeight.intValue = (from + (wanted - from) * it.animatedFraction).toInt() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (drawerAnim === animation) {
                        drawerAnim = null
                        touchOnly(v, cardHeight.intValue)
                    }
                }
            })
            startKept()
        }
    }

    /** The height the drawer goes to (its content's), as last laid out: where an incoming picture's room starts. */
    private var wantedPx = 0

    /** Where the drawer's header row, list and bottom row are, from its root, as last laid out (FloatingPictures). */
    private var headerAt: FloatArray? = null
    private var listTopAt = 0
    private var rowTopAt = 0
    private var drawnRtl = false

    /**
     * Where an incoming picture may be shown (FloatingPictures): the drawer's list, its bottom row and its header, as
     * laid out (it may be off the screen yet, about to come). Null when the drawer isn't floating on its own (gone, in
     * the card, growing into the chat) or not laid out.
     */
    internal fun pictureRoom(context: Context): FloatingPictures.Room? {
        if (view == null || phase != Phase.Floating || inMerged.value || closingView != null || morphing.value) return null
        if (listTopAt <= 0 || rowTopAt <= 0) return null
        val wm = context.getSystemService(WindowManager::class.java)
        val metrics = wm.currentWindowMetrics
        val navBar = metrics.windowInsets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
        return FloatingPictures.Room(
            metrics.bounds.width(), metrics.bounds.height() - navBar, context.resources.displayMetrics.density, drawerTop,
            listTopAt, rowTopAt, headerAt, drawnRtl,
        )
    }

    /**
     * The drawer, laid out off the screen, waits while a picture is alone at the top: unseen by Android too (a window
     * drawn at 0 is no cover for the app's touches) and untouchable, until its arrival makes it seen again.
     */
    private fun pictureAlone(wm: WindowManager, frame: android.view.View, params: WindowManager.LayoutParams) {
        params.alpha = 0f
        params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        runCatching { wm.updateViewLayout(frame, params) }
        Log.i(TAG, "waits unseen while a picture is alone")
    }

    /** The window's whole height (to the screen's bottom), as fitDrawer gave it. */
    private var tallPx = 0
    private var pictureShort = false

    /**
     * While a picture rests under the drawer ([rests]), the drawer's window is cut to the drawer and its shadow, and
     * whole again for the picture's move home (drawn in it) or the drawer's next fit. Android 12 and later drops a touch
     * under another app's opaque window by the window's frame, not its touchable part: screen-tall, it would block a
     * tap on the app beside the picture, which the catcher lets through then.
     */
    internal fun pictureRests(context: Context, rests: Boolean) {
        val v = view ?: return
        val p = layout ?: return
        if (rests == pictureShort) return
        if (rests && (phase != Phase.Floating || inMerged.value || !sizedInside.value || drawerAnim != null || closingView != null || morphing.value)) return
        val d = context.resources.displayMetrics.density
        val h = if (rests) (maxOf(cardHeight.intValue, wantedPx) + (PICTURE_SHADOW_ROOM_DP * d).toInt()).coerceAtMost(tallPx) else tallPx
        if (h <= 0 || (rests && h >= p.height)) return
        pictureShort = rests
        p.height = h
        runCatching { context.getSystemService(WindowManager::class.java).updateViewLayout(v, p) }
        Log.i(TAG, "drawer window ${if (rests) "cut to the drawer" else "whole again"} ($h px)")
    }

    /** Under the drawer's drawn height, what its shadow and handle may still take while the window is cut short. */
    private const val PICTURE_SHADOW_ROOM_DP = 24

    /** Where the drawer came down from in its last arrival (its slide's start, pixels above its place). */
    private var arriveFrom = 0f

    /**
     * How far the drawer has come down in its arrival, 0 to 1, as drawn this frame: a picture alone shrinks home by it
     * (FloatingPictures). Null with no drawer or no arrival.
     */
    internal fun drawerCame(): Float? {
        val v = view ?: return null
        if (arriveFrom >= 0f) return null
        return (1f - v.translationY / arriveFrom).coerceIn(0f, 1f)
    }

    /** The drawer's window, which shows an incoming picture in its bubble once it is home. */
    internal fun drawerView(): android.view.View? = view?.takeIf { phase == Phase.Floating && !inMerged.value }

    /** An incoming picture landed in its bubble: the drawer's 20 s start now. */
    internal fun pictureLanded() {
        touchedAt.longValue = System.currentTimeMillis()
    }

    /** How tall the drawer is drawn: its own height when sized inside its window, else the window's. */
    private fun drawnHeight(v: android.view.View) =
        if (sizedInside.value && cardHeight.intValue > 0) cardHeight.intValue else v.height.takeIf { it > 0 } ?: (layout?.height ?: 0)

    /** The drawer's window takes touches over its top [height] pixels only; below, they reach the window under it. */
    private var touchHeight = -1
    private fun touchOnly(v: android.view.View, height: Int) {
        if (height == touchHeight) return
        touchHeight = height
        v.rootSurfaceControl?.setTouchableRegion(android.graphics.Region(0, 0, screenWidthPx(v), height))
    }

    private fun screenWidthPx(v: android.view.View) =
        v.context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds.width()

    private const val SLIDE_MS = 250L
    private const val PREFS = "floating_chat"
    private const val KEY_SHARE = "drawer_share"
    private const val OUTSIDE_TOGETHER_MS = 150L
    /** The window takes no keys, yet keeps its place under the keyboard. */
    private const val NO_KEYS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
    /** Space above the first message and the drawer's gap under the live row; the pull on its handle that sends it away. */
    private const val CARD_GAP_DP = 8f
    private const val PULL_DP = 40f
    /** How long the arrival waits for the drawer to know its height. */
    private const val ARRIVE_WAIT_MS = 600L
    private const val OUTSIDE_WAIT_MS = 80L
    private const val BLUR_WAIT_MS = 120L
    /** A touch on a window of its own this recently explains the keys having moved. */
    private const val OWN_TOUCH_MS = 500L
    private const val DRAWER_GUESS_DP = 220f


    /** The first unseen one the pill opened the drawer for: it glides there once the whole list is in. */
    private val pendingJump = mutableStateOf<String?>(null)
    private const val MOVE_MS = 300L
    /** The messages' first layout, before the card opens to it. */
    private const val CARD_SETTLE_MS = 60L
    private var statusBar = 0
    private var layout: WindowManager.LayoutParams? = null

    // ---- Into the app's chat, and back ------------------------------------------------------------------------

    /** [grow] from [from] to [to] in one eased move; [done] once it got there. */
    private fun morphTo(from: Float, to: Float, done: () -> Unit) {
        morph?.cancel()
        growTo(from)
        // Debug builds (DebugTriggers "morph_hold"): the move stops part of the way, to be looked at.
        debugHold?.let { held ->
            growTo(held)
            return
        }
        morph = android.animation.ValueAnimator.ofFloat(from, to).apply {
            duration = MORPH_MS
            interpolator = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener { growTo(it.animatedValue as Float) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (cancelled) return
                    growTo(to)
                    done()
                }
            })
            startKept()
        }
    }

    /** Grown this far: the drawer fades away as the chat comes in behind it, and back the same way. */
    private fun growTo(g: Float) {
        grow.floatValue = g
        // It goes first, in the move's first quarter, so its writing line and Push don't show beside the chat's own.
        if (split.value != null) view?.alpha = 1f - (g / 0.25f).coerceIn(0f, 1f)
    }

    /** How solid the conversation screen is, grown [g] of the way. */
    private fun screenFade(g: Float) = (g / 0.4f).coerceIn(0f, 1f)

    /** [then], once what [v] shows now is on the screen (its next frame drawn), or after 300 ms without one. */
    private fun afterDrawn(v: android.view.View, then: () -> Unit) {
        var done = false
        val once = Runnable {
            if (!done) {
                done = true
                then()
            }
        }
        v.post {
            runCatching { v.viewTreeObserver.registerFrameCommitCallback { main.post(once) } }
            v.invalidate()
        }
        main.postDelayed(once, 300)
    }

    /**
     * The floating chat grows into the app's chat, one move: its top edge rises to the top of the screen, its corners
     * flatten and its header becomes the chat's, while the draft and the buttons stay where they are; the keyboard,
     * if open, goes down in the same move. Then, covered by it, the app opens on that chat ([launch]).
     */
    private fun expand(context: Context, which: String) {
        val app = context.applicationContext
        val v = view ?: return
        val p = layout ?: return
        if (phase != Phase.Floating) return
        FloatingPictures.drop("into the chat")
        phase = Phase.Growing
        sizedInside.value = false
        touchHeight = -1
        v.rootSurfaceControl?.setTouchableRegion(null)
        if (talking.value) endTalk(app, send = false)
        v.stopGlide()
        v.translationY = 0f
        seeThrough.floatValue = 1f
        origin.value = null
        morphing.value = true
        com.chencohen.ptt.ui.contacts.ChatHandover.landing.value = com.chencohen.ptt.ui.contacts.ChatHandover.Landing(which, typed.value, System.currentTimeMillis())
        val wm = app.getSystemService(WindowManager::class.java)
        val c = card
        val cp = cardLayout
        if (split.value != null && c != null && cp != null) {
            // Split: the conversation screen shows, grown out of the drawer's place ([Window]) down over the screen, as
            // the drawer fades away; it has its own writing line and Push at the bottom then (no keyboard stays up).
            drawerAnim?.cancel()
            if (pulled != 0f) {
                pulled = 0f
                p.y = drawerTop
            }
            keyboardDown()
            growTo(0f)
            setScreenShows(app, true)
            p.flags = p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            runCatching { wm.updateViewLayout(v, p) }
        } else {
            // The whole screen is the window's from here, in one change; what it shows doesn't move by it (placed from
            // the bottom, [Window]).
            p.height = wm.currentWindowMetrics.bounds.height()
            p.flags = p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            runCatching { wm.updateViewLayout(v, p) }
        }
        Log.i(TAG, "grows into the chat $which")
        morphTo(0f, 1f) {
            phase = Phase.Full
            full.value = true
            launch(app, which)
        }
    }

    /**
     * The floating window's pill grows into the app's chat (TalkBubble's Chat button): from the pill's own place,
     * shape and colour on the screen, to the whole screen, the chat showing through as it grows. False when it can't
     * (no window allowed, or the floating chat is busy): the chat then opens the plain way.
     */
    fun growFrom(context: Context, which: String, left: Int, top: Int, right: Int, bottom: Int, radius: Float, color: Int): Boolean {
        val app = context.applicationContext
        frontApp = app
        if (view != null || phase != Phase.Floating || !android.provider.Settings.canDrawOverlays(app)) return false
        synchronized(logic) {
            if (logic.shown != null) return false
            logic.arrived(which, true, null, false)
        }
        chat.value = which
        typed.value = ""
        answer.answer()
        seeThrough.floatValue = 1f
        // One window over the whole screen (not split): it grows out of the pill.
        split.value = null
        origin.value = Origin(left, top, right, bottom, radius, color)
        grow.floatValue = 0f
        morphing.value = true
        full.value = false
        phase = Phase.Growing
        val v = addWindow(app)
        if (v == null) {
            phase = Phase.Floating
            morphing.value = false
            origin.value = null
            chat.value = null
            synchronized(logic) { logic.closed() }
            return false
        }
        notifications?.answered(which)
        com.chencohen.ptt.ui.contacts.ChatHandover.landing.value = com.chencohen.ptt.ui.contacts.ChatHandover.Landing(which, "", System.currentTimeMillis())
        Log.i(TAG, "the pill grows into the chat $which")
        // Its first frame is the pill's own shape over the pill: then it grows.
        afterDrawn(v) {
            if (view === v && phase == Phase.Growing) {
                morphTo(0f, 1f) {
                    phase = Phase.Full
                    full.value = true
                    launch(app, which)
                }
            }
        }
        return true
    }

    /**
     * The app opens on [which] under the window, which covers the whole screen and shows the same chat: nothing of
     * the app's coming is seen. When the app says its chat is drawn ([landed]), the window goes.
     */
    private fun launch(app: Context, which: String) {
        com.chencohen.ptt.ui.contacts.ChatHandover.onLanded = { c -> if (c == which) main.post { landed(app) } }
        val started = runCatching {
            app.startActivity(
                Intent(app, MainActivity::class.java).setAction(Notifications.ACTION_OPEN).putExtra(Notifications.EXTRA_USER, which)
                    .putExtra(MainActivity.EXTRA_FROM_WINDOW, true)
                    // Over another app: the app has a way in to wait out, and Back from the chat comes back here.
                    .putExtra(MainActivity.EXTRA_OVER_ANOTHER, !MainActivity.onScreen)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION),
                android.app.ActivityOptions.makeCustomAnimation(app, 0, 0).toBundle(),
            )
        }.onFailure { Log.w(TAG, "can't open the chat from the window", it) }.isSuccess
        main.removeCallbacks(landLate)
        landLateApp = app
        // The app never said so (it couldn't open, or is slow): the window goes anyway.
        main.postDelayed(landLate, if (started) 2_500L else 0L)
    }

    private var landLateApp: Context? = null
    private val landLate = Runnable { landLateApp?.let { landed(it) } }

    /** The app's chat is drawn under the window: the window goes (120 ms, so the little that differs dissolves). */
    private fun landed(app: Context) {
        if (phase != Phase.Full) return
        val v = view ?: return
        phase = Phase.Handing
        main.removeCallbacks(landLate)
        com.chencohen.ptt.ui.contacts.ChatHandover.onLanded = null
        setWindowChat(app, null)
        forgetRevealed(app)
        Log.i(TAG, "the app's chat took over")
        card?.glideTo(alpha = 0f, ms = 120)
        v.glideTo(alpha = 0f, ms = 120) { gone(app, v) }
    }

    /**
     * Back from the app's chat to the floating chat (the chat was opened from it, over another app): the window
     * covers the screen showing the same chat, the app leaves under it ([leave]), unseen, and the window shrinks to
     * floating, the app that was in use showing again behind it. False when it can't: Back does what it always did.
     */
    fun shrinkFrom(context: Context, which: String, leave: () -> Unit): Boolean {
        val app = context.applicationContext
        frontApp = app
        if (view != null || phase != Phase.Floating || !android.provider.Settings.canDrawOverlays(app)) return false
        if (!messagingState(app).value.talkSettings.quickReplyIn(which)) return false
        synchronized(logic) {
            if (logic.shown != null) return false
            logic.arrived(which, true, null, false)
        }
        chat.value = which
        typed.value = ""
        answer.answer()
        seeThrough.floatValue = 1f
        origin.value = null
        grow.floatValue = 1f
        morphing.value = true
        full.value = true
        phase = Phase.Full
        // Split: the conversation screen over the whole screen showing the chat, the buttons at the bottom where the
        // chat has them; then it shrinks to the drawer's place as the drawer comes back.
        split.value = com.chencohen.ptt.ui.contacts.SplitBottom(close = { dismiss(app) })
        val top = addCard(app, whole = true)
        val v = addDrawer(app)
        if (v == null || top == null) {
            removeAll(app)
            phase = Phase.Floating
            morphing.value = false
            full.value = false
            grow.floatValue = 0f
            chat.value = null
            synchronized(logic) { logic.closed() }
            return false
        }
        // Unseen until the chat has shrunk to it ([growTo]).
        v.alpha = 0f
        Log.i(TAG, "back to floating from the chat $which")
        afterDrawn(top) {
            if (view !== v || card !== top || phase != Phase.Full) return@afterDrawn
            com.chencohen.ptt.ui.contacts.ChatHandover.onLeft = { main.post(shrink) }
            runCatching(leave)
            // The app never said it left: shrinks anyway.
            main.postDelayed(shrink, 900)
        }
        return true
    }

    private val shrink = Runnable { shrinkNow() }

    private fun shrinkNow() {
        main.removeCallbacks(shrink)
        com.chencohen.ptt.ui.contacts.ChatHandover.onLeft = null
        if (phase != Phase.Full || view == null) return
        phase = Phase.Shrinking
        full.value = false
        morphTo(1f, 0f) {
            // Floating again: the window is its own size, the rest of the screen the app's.
            val v = view
            val p = layout
            phase = Phase.Floating
            morphing.value = false
            if (v != null && p != null && split.value != null) {
                // The conversation screen unseen again, the drawer where it rests (its own height when it measures it).
                setScreenShows(v.context, false)
                v.alpha = 1f
            }
        }
    }

    /**
     * Sending or talking from the window reads [chat]: only what the window revealed (Messaging.floatingRevealed); the
     * receipt goes at once.
     */
    private fun readNow(context: Context, chat: String) {
        // From here on, what comes in is read at once, and they're told it's in view (Messaging.windowChat).
        setWindowChat(context, chat)
        answer.answer()
        notifications?.answered(chat)
        HeardNotices.clear(context, chat)
        CoroutineScope(Dispatchers.Default).launch { runCatching { readFromWindow(context, chat) } }
    }

    private fun startTalk(context: Context, chat: String, video: Boolean) {
        readNow(context, chat)
        talking.value = true
        answer.answer()
        notifications?.answered(chat)
        runCatching {
            context.startForegroundService(Intent(context, TalkReadyService::class.java).setAction(TalkReadyService.ACTION_TALK_BACK).putExtra(TalkReadyService.EXTRA_CHAT, chat)
                    .putExtra(TalkReadyService.EXTRA_VIDEO, video),
            )
        }.onFailure {
            Log.w(TAG, "can't talk from the window", it)
            talking.value = false
        }
    }

    private fun endTalk(context: Context, send: Boolean) {
        if (!talking.value) return
        talking.value = false
        runCatching {
            context.startService(Intent(context, TalkReadyService::class.java).setAction(if (send) TalkReadyService.ACTION_SEND else TalkReadyService.ACTION_CANCEL_TALK))
        }
    }

    /** The chat itself is asked for (the header, or something only the chat can do): the window grows into it. */
    private fun openChat(context: Context, chat: String) {
        answer.answer()
        notifications?.answered(chat)
        // In the card: the chat's windows go, and the card itself grows into the app's chat.
        if (inMerged.value) {
            val app = context.applicationContext
            dropCard(app)
            FloatingBar.intoChat(app, chat)
            return
        }
        expand(context, chat)
    }

    /** The floating window's Chat button, while this window shows [which]: as a tap on its header. */
    fun intoChat(context: Context, which: String): Boolean {
        if (view == null || chat.value != which || phase != Phase.Floating) return false
        openChat(context, which)
        return true
    }

    /**
     * The drawer's content (2026-12-01, hen picked A of mockups/floating-drawer/drawer.png): the sender (a tap opens the
     * chat), the messages of the last 15 minutes in the chat's own bubbles (mine on the other side, solid), the writing
     * line and Push from the conversation screen ([SplitBottom]), and a handle to pull it up. As tall as that, up to
     * [FloatingBubbles.MAX_SHARE] of the screen, then the messages scroll ([fitDrawer] sizes the window from it).
     */
    @Composable
    private fun Drawer(context: Context) {
        // The outside catcher follows whether a touch outside would close it (typing, Push held, growing).
        LaunchedEffect(Unit) { while (true) { syncCatcher(context); delay(150) } }
        val parts = split.value ?: return
        val current = chat.value ?: return
        val state by messagingState(context).collectAsStateWithLifecycle()
        val focus = androidx.compose.ui.platform.LocalFocusManager.current
        val keys = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        androidx.compose.runtime.SideEffect {
            parts.focusManager = focus
            parts.keyboard = keys
        }
        var title by remember(current) { mutableStateOf(current) }
        LaunchedEffect(current) { title = runCatching { chatName(context, current) }.getOrDefault(current) }
        // Where its header ends (dp from the drawer's top): the call hangs under it.
        var headerBottom by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
        // The call in the header (2026-12-20, hen chose C of docs/screens/mocks/floating-header-call): the width its
        // pill takes at the header line's far end, and the videos' row under the header (dp, moving in the call's 300 ms).
        var callRoom by remember(current) { androidx.compose.runtime.mutableFloatStateOf(0f) }
        var callPill by remember(current) { androidx.compose.runtime.mutableFloatStateOf(0f) }
        var contactRinged by remember(current) { mutableStateOf(false) }
        var headerCentre by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
        var headerWidth by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
        var pillTop by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
        val typingUntil = if (Group.idOf(current) != null) state.typing.filterKeys { it.startsWith("$current/") }.values.maxOrNull() else state.typing[current]
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(typingUntil) {
            now = System.currentTimeMillis()
            if (typingUntil != null && typingUntil > now) {
                delay(typingUntil - now)
                now = System.currentTimeMillis()
            }
        }
        val density = androidx.compose.ui.platform.LocalDensity.current
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        val imeMost = maxOf(
            androidx.compose.foundation.layout.WindowInsets.imeAnimationTarget.getBottom(density),
            androidx.compose.foundation.layout.WindowInsets.ime.getBottom(density),
        )
        val gapPx = with(density) { CARD_GAP_DP.dp.roundToPx() }
        val merged = inMerged.value
        // In the card: what the card gives it (its share of the screen, less the row and videos), clear of the keyboard.
        val most = with(density) {
            if (merged) minOf(cardMost.intValue, screenHeight - (layout?.y ?: 0) - imeMost - gapPx).coerceAtLeast(0).toDp()
            else FloatingBubbles.mostHeight(screenHeight, drawerTop, imeMost, gapPx).toDp()
        }
        // The writing line is drawn by the conversation screen: kept while the chat grows over it (it isn't there then).
        val live = parts.content.value
        var held by remember { mutableStateOf(live) }
        androidx.compose.runtime.SideEffect { if (live != null) held = live }
        val composer = live ?: held
        val phone = androidx.compose.ui.platform.LocalLayoutDirection.current
        val direction = com.chencohen.ptt.ui.talk.chatLayout(state.talkSettings.directionOf(current), phone)
        val colors = state.talkSettings.colorsOf(current)
        val all = drawerMessages.value
        // An incoming picture (2026-12-22, hen chose A of docs/screens/mocks/floating-image; FloatingPictures): what came
        // in just now gets the centre, unless something of mine goes on here (words, the keyboard, Push, hands-free, a
        // call); if one begins, the picture goes home at once.
        val pictureBusy = FloatingPicture.busy(typed.value, imeMost > 0, talking.value, state.talk.own != null, callDrawn == current)
        val busyNow by androidx.compose.runtime.rememberUpdatedState(pictureBusy)
        var listedBefore by remember(current) { mutableStateOf<Set<String>?>(null) }
        val askedHere = remember(current) { askedFor == current }
        LaunchedEffect(current, all.map { it.id }) {
            if (all.isEmpty()) return@LaunchedEffect
            val came = FloatingPicture.arrivals(listedBefore, all, askedHere)
            listedBefore = all.mapTo(HashSet()) { it.id }
            if (merged) return@LaunchedEffect
            for (m in came) {
                if (FloatingPicture.centres(m, busyNow)) FloatingPictures.offer(context, m)
                else if (FloatingPicture.item(m) != null) Log.i(FloatingPictures.TAG, "${m.id.takeLast(6)}: a bubble only (${if (busyNow) "busy here" else "not a picture to show"})")
            }
        }
        LaunchedEffect(pictureBusy) { if (pictureBusy) FloatingPictures.busy("something of mine began") }
        val hand = handSized.value && !merged
        val isOpen = opened.value || hand
        // The window over other apps is given no insets of its own: the screen's navigation bar, from its metrics.
        val navBar = remember {
            context.getSystemService(WindowManager::class.java).currentWindowMetrics.windowInsets
                .getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
        }
        val handMost = DrawerResize.most(screenHeight, drawerTop, imeMost, navBar, gapPx)
        androidx.compose.runtime.SideEffect { handMostPx = handMost }
        // Sized by hand: the list is what is left of that height once the rest is drawn (never less than nothing).
        val handList = if (!hand) null else with(density) {
            (minOf(handPx.intValue, handMost) - chromePx.intValue).coerceAtLeast(0).toDp()
        }
        var columnPx by remember { mutableIntStateOf(0) }
        var listPx by remember { mutableIntStateOf(0) }
        androidx.compose.runtime.SideEffect { if (columnPx > 0) chromePx.intValue = columnPx - listPx }
        // Closed, only the newest three (2026-12-12, hen picked Fable's B, project files floating-chat-compact/).
        val list = androidx.compose.foundation.lazy.rememberLazyListState()
        // The chat's rows: the faces under my messages (the chat screen works them out).
        val chatRows = parts.rows.value
        val messages = FloatingBubbles.listed(all, isOpen)
        val hidden = FloatingBubbles.hidden(all, isOpen)
        val drawerHomes = remember(current) { com.chencohen.ptt.ui.contacts.MarkHomes() }
        // My newest message in the chat (its faces row: FaceRows).
        val newestMineId = state.conversations[current].orEmpty().lastOrNull { it.outgoing && !it.deleted && it.call == null }?.id
        // To the end as one comes.
        LaunchedEffect(messages.lastOrNull()?.id) { if (messages.isNotEmpty() && pendingJump.value == null) list.animateScrollToItem(messages.size - 1, Int.MAX_VALUE / 2) }
        // Resized by hand: its newest stay in view at its foot.
        LaunchedEffect(handList) { if (handList != null && messages.isNotEmpty() && pendingJump.value == null) list.scrollToItem(messages.size - 1, Int.MAX_VALUE / 2) }
        // Opened by its pill: once the whole list is in, it glides to the first unseen one.
        LaunchedEffect(isOpen, messages.size) {
            val to = pendingJump.value ?: return@LaunchedEffect
            if (!isOpen) return@LaunchedEffect
            pendingJump.value = null
            val at = messages.indexOfFirst { it.id == to }
            if (at >= 0) list.animateScrollToItem(at)
        }
        Revealing(context, current, list)
        // The card opens once there is a writing line and the messages are in: one move, to its real height.
        if (merged && composer != null && messages.isNotEmpty()) LaunchedEffect(Unit) {
            delay(CARD_SETTLE_MS)
            cardMeasured(context)
        }
        val top = if (drawerTop > 0) 6.dp else with(density) { statusBar.toDp() } + 2.dp
        val round = if (drawerTop > 0) 18.dp else 0.dp
        val shape = RoundedCornerShape(topStart = round, topEnd = round, bottomStart = 26.dp, bottomEnd = 26.dp)
        val view = androidx.compose.ui.platform.LocalView.current
        // A pull up by the handle or the header, by the screen's own coordinates: the window moves under the finger.
        val pull = Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var start = touchRawY
                var dragging = false
                var last = 0f
                val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                drag(down.id) { change ->
                    tracker.addPosition(change.uptimeMillis, androidx.compose.ui.geometry.Offset(0f, touchRawY))
                    // Past the slop it follows the finger, the slop behind it, so it doesn't jump by the slop.
                    if (!dragging && kotlin.math.abs(touchRawY - start) > viewConfiguration.touchSlop) {
                        dragging = true
                        start += kotlin.math.sign(touchRawY - start) * viewConfiguration.touchSlop
                        startResize()
                    }
                    last = touchRawY - start
                    if (dragging) {
                        change.consume()
                        resizeDrawer(context, last, done = false)
                    }
                }
                if (dragging) resizeDrawer(context, last, done = true, velocity = tracker.calculateVelocity().y / density.density)
            }
        }
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides direction) {
            com.chencohen.ptt.ui.style.ChatColors(colors.first, colors.second, state.talkSettings.brightOf(current)) {
                // The move between the pill and the drawer (DrawerMorph): the surface from the pill's frame to its own.
                val rest = morphBack.value ?: morphFrom.value
                val m = com.chencohen.ptt.talk.live.DrawerMorph.ease(morphT.floatValue)
                val screenW = remember { context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds.width() / density.density }
                val topDp = (layout?.y ?: 0) / density.density
                val drawerRtl = direction == androidx.compose.ui.unit.LayoutDirection.Rtl
                drawnRtl = drawerRtl
                // The rest's looks as drawn on the screen (left to right), then as the drawer's call places them.
                fun drawnX(l: com.chencohen.ptt.ui.live.CallLook, rtl: Boolean) = if (rtl) screenW - l.x - l.w else l.x
                fun inDrawer(r: FloatingCall.Rest): Map<String, com.chencohen.ptt.ui.live.CallLook> = r.looks.mapValues { (_, l) ->
                    val sx = drawnX(l, r.rtl)
                    l.copy(x = if (drawerRtl) screenW - sx - l.w else sx, y = l.y - topDp)
                }
                val pillRect = rest?.let { r ->
                    r.frame?.let { f -> return@let f.copy(y = f.y - topDp) }
                    val seen = r.looks.filterValues { it.alpha > 0.01f }
                    val shell = seen[com.chencohen.ptt.ui.live.CallMotion.SHELL]
                    val rects = (if (shell != null) listOf(shell) else seen.values.toList()).map { l ->
                        com.chencohen.ptt.talk.live.LiveRect(drawnX(l, r.rtl), l.y - topDp, l.w, l.h, 0f)
                    }
                    com.chencohen.ptt.talk.live.DrawerMorph.bounds(rects)
                }
                val morphing = pillRect != null && m < 0.999f
                val inside = sizedInside.value && !merged
                val drawnPx = cardHeight.intValue
                Box(
                    (if (inside && drawnPx > 0) Modifier.fillMaxWidth().height(with(density) { drawnPx.toDp() }) else Modifier.fillMaxSize())
                        .graphicsLayer { alpha = seeThrough.floatValue }
                        .then(
                            if (!morphing) Modifier else Modifier.graphicsLayer {
                                val full = com.chencohen.ptt.talk.live.LiveRect(0f, 0f, this.size.width / this.density, this.size.height / this.density, 0f)
                                val r = com.chencohen.ptt.talk.live.DrawerMorph.surface(m, pillRect!!, full)
                                val c = com.chencohen.ptt.talk.live.DrawerMorph.corner(m, pillRect.h / 2)
                                this.clip = true
                                this.shape = object : androidx.compose.ui.graphics.Shape {
                                    override fun createOutline(
                                        size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                                        density: androidx.compose.ui.unit.Density,
                                    ): androidx.compose.ui.graphics.Outline {
                                        val d = density.density
                                        return androidx.compose.ui.graphics.Outline.Rounded(
                                            androidx.compose.ui.geometry.RoundRect(
                                                r.x * d, r.y * d, (r.x + r.w) * d, (r.y + r.h) * d,
                                                androidx.compose.ui.geometry.CornerRadius(c * d),
                                            ),
                                        )
                                    }
                                }
                            },
                        )
                        // In the card the bar draws the card, this part of it too.
                        .then(
                            if (merged) Modifier else Modifier.background(LibraryColors.Background, shape)
                                .border(0.5.dp, LibraryColors.OnBackground.copy(alpha = 0.10f), shape)
                                .clip(shape),
                        )
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent(PointerEventPass.Initial)
                                    touchedAt.longValue = System.currentTimeMillis()
                                }
                            }
                        },
                ) {
                    Column(
                        Modifier.fillMaxWidth()
                            .wrapContentHeight(Alignment.Top, unbounded = true)
                            .then(if (handList != null) Modifier else Modifier.heightIn(max = most))
                            .onSizeChanged {
                                columnPx = it.height
                                fitDrawer(context, it.height)
                            }
                            // Its own contents over the move's second half (DrawerMorph.content).
                            .graphicsLayer { alpha = if (morphing) com.chencohen.ptt.talk.live.DrawerMorph.content(m) else 1f },
                    ) {
                        Spacer(Modifier.height(if (merged) 8.dp else top))
                        // In the card there is no header: her face is above.
                        // The header is one grey pill (2026-12-20: hen chose C, then A of
                        // docs/screens/mocks/floating-header-call, "the header is the pill"): the face, the name and
                        // "· typing…" at its start, the unread pill after them; while anything is hands-free, the time and
                        // the ringed faces at its far end (CallInChat with a HeaderLine draws those), the one-to-one
                        // contact's own face taking their ring where it sits; with a camera on it grows down into a card
                        // holding the videos (callRoom). One 300 ms move between its heights.
                        val inCall = callPill > 0.5f
                        val headerTall by androidx.compose.animation.core.animateDpAsState(
                            if (inCall) com.chencohen.ptt.talk.live.CallCard.PILL_H.dp else 40.dp,
                            androidx.compose.animation.core.tween(300), label = "header",
                        )
                        val faceSize by androidx.compose.animation.core.animateDpAsState(
                            if (contactRinged) com.chencohen.ptt.talk.live.CallCard.PILL_FACE.dp else 24.dp,
                            androidx.compose.animation.core.tween(300), label = "face",
                        )
                        val pillRoom = if (inCall) callPill + com.chencohen.ptt.talk.live.CallCard.HEADER_GAP else 0f
                        if (!merged) Column(
                            Modifier.fillMaxWidth().then(pull).padding(horizontal = HEADER_MARGIN.dp)
                                .onGloballyPositioned { pillTop = it.positionInParent().y / density.density }
                                .background(com.chencohen.ptt.ui.contacts.pillGrey(), RoundedCornerShape(minOf(headerTall.value / 2f, 24f).dp))
                                .testTag("quick-header-pill"),
                        ) {
                        Row(
                            Modifier.fillMaxWidth().onSizeChanged { headerWidth = it.width / density.density }
                                // Where an incoming picture's name pill is, alone before the drawer (FloatingPictures).
                                .onGloballyPositioned { val at = it.positionInRoot(); headerAt = floatArrayOf(at.x, at.y, it.size.width.toFloat(), it.size.height.toFloat()) }
                                .height(headerTall).padding(start = HEADER_INSET.dp, end = (HEADER_INSET + pillRoom).dp)
                                .then(Modifier.onGloballyPositioned {
                                    val h = it.size.height / density.density
                                    headerBottom = pillTop + h
                                    headerCentre = pillTop + h / 2f
                                }),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val open = stringResource(R.string.quick_reply_open)
                            Row(
                                Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = open) { openChat(context, current) }.testTag("quick-header"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // Ringed, the call draws their face here (CallInChat); the slot grows to its size.
                                Box(Modifier.size(faceSize), contentAlignment = Alignment.Center) {
                                    if (!contactRinged) Avatar(current, size = 24.dp, name = title)
                                }
                                Text(
                                    title, color = LibraryColors.OnBackground,
                                    style = LibraryType.RowTitle.copy(fontSize = 14.sp),
                                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 8.dp).weight(1f, fill = false),
                                )
                                val typing = (typingUntil ?: 0L) > now
                                // The status word only while nobody is hands-free (CallCard.headerStatus).
                                if ((typing || state.presence[current]?.online == true) && !inCall) {
                                    Text(
                                        "· " + if (typing) Gendered.string(context, R.string.chat_typing, current) else stringResource(R.string.chat_online),
                                        color = LibraryColors.Accent, style = LibraryType.Small, maxLines = 1,
                                        modifier = Modifier.padding(start = 6.dp),
                                    )
                                }
                            }
                            UnreadPill(context, current, state, messages, hidden, list, Modifier.padding(start = 8.dp), inHeader = true)
                        }
                        // The videos' part of the pill grown into a card (A): their tiles in one row, centred.
                        if (callRoom > 0.5f) Spacer(Modifier.fillMaxWidth().height(callRoom.dp).testTag("quick-call-row"))
                        }
                        Spacer(Modifier.height(if (merged) 0.dp else 6.dp))
                        val openLabel = stringResource(R.string.quick_reply_open)
                        Box(
                            (if (handList != null) Modifier.height(handList) else Modifier.weight(1f, fill = false)).fillMaxWidth().onSizeChanged { listPx = it.height }
                                .onGloballyPositioned { listTopAt = it.positionInRoot().y.toInt() }
                                // A tap anywhere on the messages' part opens the chat, not only on the header or a bubble
                                // (2026-12-26, hen): beside the bubbles, between them, on the faces. A bubble, its play
                                // button and a scroll take their own touches first; the writing row is outside it. No
                                // semantics of its own: TalkBack has the header and the bubbles for it.
                                .then(if (merged) Modifier else Modifier.pointerInput(current) { detectTapGestures { openChat(context, current) } }),
                            // Sized by hand and more than its messages need: they sit at its foot, by the writing row.
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                        androidx.compose.foundation.lazy.LazyColumn(
                            state = list,
                            // In the card a tap on the empty part opens the chat, as the header does.
                            modifier = Modifier
                                .then(if (merged) Modifier.heightIn(min = 36.dp).clickable(onClickLabel = openLabel) { openChat(context, current) } else Modifier)
                                .testTag("quick-messages"),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(messages, key = { it.id }) { message ->
                                Box(Modifier.animateItem()) { DrawerBubble(context, current, state, message, if (isOpen) FloatingBubbles.OPEN_LINES else FloatingBubbles.CLOSED_LINES, faces = chatRows?.marks?.get(message.id).orEmpty(), newestMine = message.id == newestMineId, homes = drawerHomes) }
                            }
                        }
                        // In the card there is no header: the pill stays over the top of the list.
                        if (merged) UnreadPill(context, current, state, messages, hidden, list, Modifier.align(Alignment.TopCenter).padding(top = 4.dp), inHeader = false)
                        }
                        // The writing line and Push, from the conversation screen (kept as it was while the chat grows over it).
                        Box(
                            Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 2.dp, bottom = 0.dp)
                                .onSizeChanged { if (it.height > 0 && composer != null) composerHeight = it.height }
                                .onGloballyPositioned { rowTopAt = it.positionInRoot().y.toInt() }
                                .then(if (composer == null && composerHeight > 0) Modifier.height(with(density) { composerHeight.toDp() }) else Modifier),
                        ) {
                            // Push at its full size, 60 dp (PushRing.SIZE_DP), as everywhere: without the floating bar
                            // it is the one Push over other apps (2026-12-19, hen chose "C, no bar"; 48 dp before).
                            composer?.invoke()
                        }
                        Box(Modifier.fillMaxWidth().height(12.dp).then(pull).testTag("quick-handle"), contentAlignment = Alignment.Center) {
                            Box(
                                Modifier.size(width = 28.dp, height = 3.dp)
                                    .background(if (merged) Color.White.copy(alpha = 0.5f) else LibraryColors.Muted.copy(alpha = 0.4f), CircleShape),
                            )
                        }
                    }
                    // The call of the chat it shows (2026-12-09, hen: every screen on the new call pill): in the header
                    // pill (2026-12-20, A): the time and ringed faces at its far end, the videos in it grown into a
                    // card; a tap there opens full screen in the app. The window over other apps leaves it to the drawer (FloatingCall).
                    if (!merged && headerBottom > 0f && headerWidth > 0f) {
                        val live = liveView(context, state).chat(current)
                        com.chencohen.ptt.ui.live.CallInChat(
                            chat = current, live = live, title = title,
                            nameOf = { u -> com.chencohen.ptt.messaging.ChatNames.user(state, u) },
                            line = headerBottom,
                            onOpen = { FloatingCall.openFull(context, current) },
                            onRoom = { callRoom = it },
                            header = com.chencohen.ptt.talk.live.CallCard.HeaderLine(
                                headerCentre, HEADER_MARGIN + HEADER_INSET, HEADER_MARGIN + headerWidth - HEADER_INSET, headerBottom,
                                contact = current.takeIf { Group.idOf(it) == null },
                            ),
                            onPill = { w, ringed -> callPill = w; contactRinged = ringed },
                            morph = if (rest != null && morphing) inDrawer(rest) to m else null,
                            onDrawn = { yes -> callShown(context, current, yes) },
                        )
                    }
                }
            }
        }
    }

    /**
     * Follows what the drawer's [list] reveals of [current] (FloatingReads): a bubble at least half in the list for
     * [FloatingReads.MS], the window landed and the screen on. Told to the shared logic as it grows.
     */
    @Composable
    private fun Revealing(context: Context, current: String, list: androidx.compose.foundation.lazy.LazyListState) {
        val power = remember { context.getSystemService(android.os.PowerManager::class.java) }
        LaunchedEffect(current, list) {
            floatingRevealed(context, current, revealed.value)
            androidx.compose.runtime.snapshotFlow {
                val info = list.layoutInfo
                info.visibleItemsInfo
                    .filter { com.chencohen.ptt.messaging.FloatingReads.shows(it.offset, it.offset + it.size, info.viewportStartOffset, info.viewportEndOffset) }
                    .mapNotNull { it.key as? String }
                    // A picture's bubble still waiting for it (FloatingPictures) isn't seen yet.
                    .filter { it !in FloatingPictures.held.value }.toSet()
            }.collectLatest { ids ->
                if (ids.isEmpty()) return@collectLatest
                delay(com.chencohen.ptt.messaging.FloatingReads.MS)
                // Growing into the chat, or the screen off: not seen here (yet).
                while (phase != Phase.Floating || power?.isInteractive == false) delay(250)
                if (chat.value != current) return@collectLatest
                val now = revealed.value + ids
                if (now != revealed.value) {
                    revealed.value = now
                    floatingRevealed(context, current, now)
                }
            }
        }
    }

    /**
     * The drawer's pill (2026-12-10, hen, option A; compact since 2026-12-12, B): "↑ 2 unread" in teal while theirs
     * still unread aren't revealed, else "↑ 3 earlier", quiet, while the closed drawer leaves some out. In the sender
     * row's end ([inHeader]), or over the top of the list in the card. A tap opens the drawer to all it holds and glides
     * to the first unseen one, or opens the chat (at its unread line) when the drawer doesn't hold it (older than 15
     * minutes).
     */
    @Composable
    private fun UnreadPill(
        context: Context, current: String, state: com.chencohen.ptt.messaging.MessagingState, messages: List<TextMessage>, hidden: Int,
        list: androidx.compose.foundation.lazy.LazyListState, modifier: Modifier, inHeader: Boolean,
    ) {
        val seen = revealed.value
        val unseen = remember(state.conversations[current], seen) { com.chencohen.ptt.messaging.FloatingReads.unseen(state.conversations[current].orEmpty(), seen) }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val count = unseen.size
        val shows = count > 0 || hidden > 0
        androidx.compose.animation.AnimatedVisibility(shows, modifier = modifier, enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()) {
            val unread = count > 0
            val n = (if (unread) count else hidden).coerceAtLeast(1)
            val words = if (unread) androidx.compose.ui.res.pluralStringResource(R.plurals.float_unread, n, n)
            else androidx.compose.ui.res.pluralStringResource(R.plurals.float_earlier, n, n)
            Text(
                "↑ $words", color = if (unread) LibraryColors.Accent else LibraryColors.Muted,
                style = LibraryType.Small.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), maxLines = 1,
                modifier = Modifier
                    .then(
                        if (inHeader) Modifier.background(LibraryColors.Raised, CircleShape).border(0.5.dp, LibraryColors.OnBackground.copy(alpha = 0.12f), CircleShape)
                        else Modifier.shadow(3.dp, CircleShape).background(LibraryColors.Raised, CircleShape),
                    )
                    .clip(CircleShape)
                    .clickable(role = Role.Button) {
                        val all = drawerMessages.value
                        when (val jump = com.chencohen.ptt.messaging.FloatingReads.jump(unseen, all.map { it.id })) {
                            is com.chencohen.ptt.messaging.FloatingReads.Jump.ToItem -> {
                                val to = all[jump.index].id
                                if (opened.value || messages.any { it.id == to }) {
                                    val at = messages.indexOfFirst { it.id == to }
                                    if (at >= 0) scope.launch { list.animateScrollToItem(at) }
                                } else {
                                    pendingJump.value = to
                                    opened.value = true
                                }
                            }
                            com.chencohen.ptt.messaging.FloatingReads.Jump.OpenChat ->
                                // Nothing unseen it holds: "earlier" opens it; unseen older ones open the chat.
                                if (unseen.isEmpty() && !opened.value) opened.value = true else openChat(context, current)
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 3.dp)
                    .testTag("quick-unread-above"),
            )
        }
    }

    /** One message as the chat's own bubble, solid, on its side of the drawer; a tap opens the chat (a voice's play button plays it there). */
    @Composable
    private fun DrawerBubble(
        context: Context, current: String, state: com.chencohen.ptt.messaging.MessagingState, message: TextMessage, lines: Int,
        /** Their faces under it, as the chat shows them (ChatRows' marks): who read up to here, whose phone got it. */
        faces: List<com.chencohen.ptt.messaging.ReadMarks.Mark> = emptyList(),
        /** My newest message (its faces row: FaceRows). */
        newestMine: Boolean = false,
        /** Where the drawer's faces are, for their glides between rows (the chat's MarkHomes). */
        homes: com.chencohen.ptt.ui.contacts.MarkHomes? = null,
    ) {
        // Shared media is a bubble of one line here, in the words the chat list says it with.
        val line = if (message.media != null) com.chencohen.ptt.ui.contacts.previewOf(message) else null
        val group = Group.idOf(current) != null
        // How far mine got, as the chat works it out.
        val chatMessages = state.conversations[current].orEmpty()
        val me = remember { myUser(context) }
        val members = Group.idOf(current)?.let { id -> state.groups.firstOrNull { it.id == id }?.readers?.map { it.user }?.filter { it != me } }
        val reach = remember(chatMessages, members) { com.chencohen.ptt.messaging.ReadMarks.reaches(chatMessages, members) }[message.id]
        val author = message.author?.let { user -> state.contacts.firstOrNull { it.user == user }?.name ?: user }
        val shownAs = message.copy(media = null, body = line ?: message.body, author = author, reactions = if (line != null) emptyMap() else message.reactions)
        val actions = ConversationActions(
            playClip = { id -> CoroutineScope(Dispatchers.Default).launch { runCatching { playClip(context, id) } } },
            stopClip = { CoroutineScope(Dispatchers.Default).launch { runCatching { stopTalkPlayback(context) } } },
            retry = { openChat(context, current) },
        )
        val calls = com.chencohen.ptt.ui.contacts.BubbleCalls(playVideo = { openChat(context, current) }, removeItem = { _, _ -> }, playing = { state.talk.playing })
        val open = stringResource(R.string.quick_reply_open)
        // A picture or a video is itself (2026-12-22, A; until then the word "Picture"): FloatingPictures.
        val picture = if (message.deleted) null else FloatingPicture.item(message)
        Column(Modifier.fillMaxWidth()) {
        if (picture != null) PictureBubble(context, current, message, picture, author, group, lines, actions, calls, reach, open)
        else Box(Modifier.fillMaxWidth()) {
            Box(
                Modifier.align(if (message.outgoing) Alignment.BottomEnd else Alignment.BottomStart)
                    .clip(LibraryShapes.Card)
                    .clickable(onClickLabel = open) { openChat(context, current) }
                    .testTag("quick-bubble-${message.id}"),
            ) {
                com.chencohen.ptt.ui.contacts.Bubble(
                    shownAs, actions, calls, showAuthor = group && !message.outgoing, group = group, reach = reach, fit = true, maxLines = lines, dense = true,
                )
            }
        }
        // Their faces under mine (2026-12-21, hen: "i don't see the face", "i don't see the dashed face", "and no
        // animation"): the chat's own faces row (MarkGap): the same marks (ChatRows), the same faces (ringed read, dashed has it), the
        // same glides between rows ([homes], one per drawer) and the same room rules (FaceRows).
        if (homes != null && (faces.isNotEmpty() || newestMine)) {
            com.chencohen.ptt.ui.contacts.MarkGap(
                message.id, faces, homes, 3, { who -> state.contacts.firstOrNull { it.user == who }?.name ?: who },
                Modifier.testTag("quick-faces-${message.id}"),
            )
        }
        }
    }

    /**
     * A picture or a video in the drawer (2026-12-22, hen chose A of docs/screens/mocks/floating-image): the picture
     * itself, whole, fitted in 176 x 104 dp with 14 dp corners, on its sender's side (a video's first frame with its play
     * mark, "+N" for more); its place empty while it is in the middle or waiting ([FloatingPictures.held]). Its caption
     * an ordinary bubble 2 dp under it. A tap opens the chat; in a group who sent it is over it.
     */
    @Composable
    private fun PictureBubble(
        context: Context, current: String, message: TextMessage, item: com.chencohen.ptt.messaging.AttachmentContent, author: String?, group: Boolean,
        lines: Int, actions: ConversationActions, calls: com.chencohen.ptt.ui.contacts.BubbleCalls, reach: com.chencohen.ptt.messaging.ReadMarks.Reach?, open: String,
    ) {
        val density = androidx.compose.ui.platform.LocalDensity.current.density
        val px = FloatingPicture.pixels(item) ?: (4 to 3)
        val size = FloatingPicture.bubble(px.first, px.second, density)
        val held = message.id in FloatingPictures.held.value
        val shape = RoundedCornerShape(FloatingPicture.BUBBLE_CORNER.dp)
        Column(Modifier.fillMaxWidth(), horizontalAlignment = if (message.outgoing) Alignment.End else Alignment.Start) {
            if (group && !message.outgoing && author != null) {
                Text(author, color = LibraryColors.Accent, style = LibraryType.Small, modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
            }
            Box(
                Modifier.size(size.w.dp, size.h.dp)
                    .onGloballyPositioned { c ->
                        val at = c.positionInRoot()
                        FloatingPictures.bubbles[message.id] = floatArrayOf(at.x, at.y, c.size.width.toFloat(), c.size.height.toFloat())
                    }
                    .clip(shape)
                    .clickable(onClickLabel = open) { openChat(context, current) }
                    .testTag(if (held) "quick-picture-place-${message.id}" else "quick-picture-${message.id}"),
            ) {
                // Its place, in the received bubble's grey, while the picture is over the drawer.
                if (held) Box(Modifier.fillMaxSize().background(LibraryColors.Theirs))
                else FloatingPictures.Card(message, item, FloatingPicture.more(message), FloatingPicture.BUBBLE_CORNER, 0f, 0f, small = true)
            }
            FloatingPicture.caption(message)?.let { words ->
                Spacer(Modifier.height(FloatingPicture.CAPTION_GAP.dp))
                Box(Modifier.clip(LibraryShapes.Card).clickable(onClickLabel = open) { openChat(context, current) }) {
                    com.chencohen.ptt.ui.contacts.Bubble(
                        message.copy(media = null, body = words), actions, calls, group = group, reach = reach, fit = true, maxLines = lines, dense = true,
                    )
                }
            }
        }
    }

    @Composable
    private fun Window(context: Context, inCard: Boolean) {
        val current = chat.value ?: return
        val state by messagingState(context).collectAsStateWithLifecycle()
        var title by remember(current) { mutableStateOf(current) }
        LaunchedEffect(current) { title = runCatching { chatName(context, current) }.getOrDefault(current) }
        val messages = state.conversations[current].orEmpty() + debugMessages.value.filter { it.user == current }
        // Closes by itself: untouched, nothing typed, nobody talking.
        LaunchedEffect(current) {
            touchedAt.longValue = System.currentTimeMillis()
            while (true) {
                delay(1_000)
                if (phase == Phase.Floating && QuickReply.idle(System.currentTimeMillis(), touchedAt.longValue, typed.value, talking.value)) {
                    close(context)
                    return@LaunchedEffect
                }
            }
        }
        // A new message counts as a touch: the window stays for it.
        LaunchedEffect(messages.lastOrNull()?.id) { touchedAt.longValue = System.currentTimeMillis() }
        // A burst of this phone's ended (the service's): the button is free again.
        val own = state.talk.own
        LaunchedEffect(own?.chat, own?.phase) { if (own == null && talking.value) talking.value = false }
        val group = Group.idOf(current)?.let { id -> state.groups.firstOrNull { it.id == id } }
        val groupTyping = state.typing.filterKeys { it.startsWith("$current/") }
        val typingUntil = if (Group.idOf(current) != null) groupTyping.values.maxOrNull() else state.typing[current]
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(typingUntil, state.drafts[current]?.at) {
            now = System.currentTimeMillis()
            val until = maxOf(typingUntil ?: 0L, (state.drafts[current]?.at ?: 0L) + com.chencohen.ptt.messaging.Draft.FRESH_MS)
            if (until > now) {
                delay(until - now)
                now = System.currentTimeMillis()
            }
        }
        val me = remember { myUser(context) }
        if (inCard) Feed(current, state, messages)
        val nameOf: (String) -> String = { u -> state.contacts.firstOrNull { it.user == u }?.name ?: u }
        val canVideo = context.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val pushVideo = state.talkSettings.pushVideoFor(current) && canVideo
        // The conversation screen itself (2026-11-24, hen: the same design and ways as the chat), unseen while the
        // drawer floats. Growing into the app's chat ([grow]), it rises out of the drawer's place over the whole
        // screen, its corners flattening; out of the floating bar's pill ([origin]), all four edges go, the chat laid
        // out for the whole screen and showing through. Left to right whatever the language.
        val from = origin.value
        val calm = morphing.value
        LaunchedEffect(calm) { tellFront() }
        val ground = LibraryColors.Background
        fun edges(width: Int, height: Int): IntArray {
            val g = grow.floatValue
            return if (from == null) {
                intArrayOf(0, 0, width, height)
            } else {
                intArrayOf(
                    (from.left * (1f - g)).toInt(), (from.top * (1f - g)).toInt(),
                    (from.right + (width - from.right) * g).toInt(), (from.bottom + (height - from.bottom) * g).toInt(),
                )
            }
        }
        // Split: out of the drawer's place ([cardTop], [cardHeight], the screen's whole width); growing into the app's
        // chat ([grow]), its top rises to the screen's and its corners go, and its bottom comes down to the screen's,
        // the chat drawing its own writing line and Push there; the drawer fades away as it comes in.
        fun cardEdges(width: Int): IntArray {
            val g = grow.floatValue
            val top = cardTop.intValue * (1f - g)
            val bottom0 = (cardTop.intValue + cardHeight.intValue).toFloat()
            val bottom = bottom0 + (screenHeight - bottom0) * g
            return intArrayOf(0, top.toInt(), width, bottom.toInt())
        }
        // Unseen while the chat floats: nothing of it for TalkBack either.
        Box(Modifier.fillMaxSize().then(if (inCard && !calm) Modifier.clearAndSetSemantics { } else Modifier)) {
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val e = if (inCard) cardEdges(constraints.maxWidth) else edges(constraints.maxWidth, constraints.maxHeight)
                    val placed = measurable.measure(androidx.compose.ui.unit.Constraints.fixed((e[2] - e[0]).coerceAtLeast(0), (e[3] - e[1]).coerceAtLeast(0)))
                    layout(constraints.maxWidth, constraints.maxHeight) { placed.place(e[0], e[1]) }
                }
                .graphicsLayer {
                    val g = grow.floatValue
                    clip = true
                    if (inCard) {
                        shape = RoundedCornerShape(bottomStart = 26.dp * (1f - g), bottomEnd = 26.dp * (1f - g))
                        alpha = screenFade(g)
                    } else shape = if (from == null) RoundedCornerShape(topStart = 20.dp * (1f - g), topEnd = 20.dp * (1f - g))
                    else RoundedCornerShape((from.radius * (1f - g)).coerceAtLeast(0f))
                }
                .drawBehind {
                    drawRect(if (from == null) ground.copy(alpha = seeThrough.floatValue) else androidx.compose.ui.graphics.lerp(androidx.compose.ui.graphics.Color(from.color), ground, (grow.floatValue * 2f).coerceAtMost(1f)))
                }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial)
                            touchedAt.longValue = System.currentTimeMillis()
                        }
                    }
                },
        ) {
          Box(
              if (from == null || inCard) Modifier.fillMaxSize()
              else Modifier
                  .layout { measurable, constraints ->
                      // The whole screen's chat, still on the screen while the frame around it grows.
                      val screen = context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
                      val e = edges(screen.width(), screen.height())
                      val placed = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(screen.width(), screen.height()))
                      layout(constraints.maxWidth, constraints.maxHeight) { placed.place(-e[0], -e[1]) }
                  }
                  .graphicsLayer { alpha = ((grow.floatValue - 0.15f) / 0.5f).coerceIn(0f, 1f) },
          ) {
            val hangUps = androidx.compose.runtime.remember(context, current) { com.chencohen.ptt.hangUpLookFlow(context, drawer = current) }
            androidx.compose.runtime.CompositionLocalProvider(com.chencohen.ptt.ui.media.LocalSquares provides state.talkSettings.squares) {
            ConversationScreen(
                user = current,
                contact = state.contacts.firstOrNull { it.user == current },
                messages = messages,
                header = ConversationHeader(typing = (typingUntil ?: 0L) > now, presence = state.presence[current]),
                drafts = liveDrafts(state.drafts, current, now, Group.idOf(current) != null),
                pushVideo = pushVideo,
                presences = state.presence,
                liveEdits = state.liveEdits,
                viewing = viewingIn(state.viewing, current, System.currentTimeMillis(), Group.idOf(current) != null),
                direction = state.talkSettings.directionOf(current),
                bright = state.talkSettings.brightOf(current),
                colors = state.talkSettings.colorsOf(current).also { com.chencohen.ptt.ui.style.ChatShade.take(state.talkSettings.colorsFor[com.chencohen.ptt.ui.style.ChatShade.KEY]) },
                live = com.chencohen.ptt.ui.contacts.ChatLive(
                    keepVoice = current in state.talkSettings.keepVoice,
                    keepVideo = current in state.talkSettings.keepVideo,
                    // Who is live and waiting for this phone's floor, as in the chat itself.
                    liveWaiting = viewingIn(state.liveWaiting, current, System.currentTimeMillis(), Group.idOf(current) != null),
                    // Live pills and videos aren't drawn in this window (2026-11-25, hen: "should appear from the top
                    // of the screen, not in the chat floating window"): the floating window's row at the top has them.
                    // Grown into the chat, it draws them itself, as the app's chat does.
                    liveElsewhere = !calm,
                ),
                draftCarets = liveCarets(state.drafts, current, Group.idOf(current) != null),
                draftVoices = com.chencohen.ptt.messaging.ByChat.voices(state.drafts, current, Group.idOf(current) != null),
                draftReplies = liveReplies(state.drafts, current, Group.idOf(current) != null),
                warmCamera = { which -> preview(context, which) },
                group = Group.idOf(current)?.let {
                    GroupChat(
                        name = title,
                        picture = group?.picture,
                        members = group?.readers?.map { it.user }?.filter { it != me }.orEmpty(),
                        people = group?.let { com.chencohen.ptt.messaging.GroupRing.people(it) }.orEmpty(),
                        line = "",
                        note = when (com.chencohen.ptt.messaging.GroupPage.note(group, me)) {
                            com.chencohen.ptt.messaging.GroupNote.MISSING -> context.getString(R.string.group_missing)
                            com.chencohen.ptt.messaging.GroupNote.GONE -> context.getString(R.string.group_gone)
                            com.chencohen.ptt.messaging.GroupNote.INVITATION -> context.getString(R.string.group_invitation_note)
                            com.chencohen.ptt.messaging.GroupNote.WAITING_OWNER -> context.getString(R.string.group_waiting_owner)
                            null -> null
                        },
                    )
                },
                talk = state.talk,
                talkLine = com.chencohen.ptt.ui.talk.talkLine(current, state.talk, nameOf, me),
                actions = ConversationActions(
                    back = { dismiss(context) },
                    openContact = { openChat(context, current) },
                    // Leaving the floating chat (closed, or opened into the app's chat) keeps a hands-free run going.
                    floatingChat = true,
                    // No face of mine to send here (2026-11-29, hen: "remove my avatar button from there").
                    sendFace = null,
                    // Only sending from the window (a text, or Push) reads what came before (2026-12-10, hen: "only if
                    // the user will interact and send message from the floating then the previous messages on his
                    // window will mark as read"); a reaction, a reply's start or playing doesn't (they did from
                    // 2026-12-07).
                    react = { id, code -> com.chencohen.ptt.react(context, id, code) },
                replyTo = { id, item -> com.chencohen.ptt.replyTo(context, current, id, item) },
                replying = state.replying[current],
                foldReplies = { id, item, folded -> com.chencohen.ptt.foldReplies(context, id, item, folded) },
                    send = { body ->
                        typed.value = ""
                        readNow(context, current)
                        CoroutineScope(Dispatchers.Default).launch { runCatching { replyFromNotification(context, current, body) } }
                    },
                    retry = { openChat(context, current) },
                    typing = { on -> sendTyping(context, current, on) },
                    draft = { text, s, e ->
                        // Typing is using it: the window doesn't close by itself right after a Send (QuickReply.idle).
                        touchedAt.longValue = System.currentTimeMillis()
                        typed.value = text
                        sendDraft(context, current, text, s, e)
                    },
                    playClip = { id ->
                        CoroutineScope(Dispatchers.Default).launch { runCatching { playClip(context, id) } }
                    },
                    stopClip = { CoroutineScope(Dispatchers.Default).launch { runCatching { stopTalkPlayback(context) } } },
                    // The Hang up beside Push (HangUps), as the floating bar's: Talk.endCall.
                    hangUps = hangUps,
                    hangUp = { if (!endPretended(it)) com.chencohen.ptt.endCall(context, it) },
                    // Its own touch, though in another window: not a tap outside, and the window is in use.
                    ownTouch = {
                        ownDownAt = android.os.SystemClock.uptimeMillis()
                        touchedAt.longValue = System.currentTimeMillis()
                    },
                    silence = { on -> com.chencohen.ptt.silence(context, current, on) },
                    startVoice = { startTalk(context, current, pushVideo) },
                    // A voice message needs the chat (its recording, its send).
                    startVoiceMessage = { openChat(context, current) },
                    finishVoice = { send -> endTalk(context, send) },
                    // Hands-free and Stop: my push's store (PushRuns) renews and ends it.
                    lockPush = { kind -> com.chencohen.ptt.lockPush(context, kind) },
                    markUrgent = { com.chencohen.ptt.markUrgent(context) },
                    stopPush = {
                        talking.value = false
                        com.chencohen.ptt.stopPush(context, current)
                        runCatching { context.startService(Intent(context, TalkReadyService::class.java).setAction(TalkReadyService.ACTION_HAND_BACK)) }
                    },
                    micDenied = { openChat(context, current) },
                    call = { video -> call(context, current, video) },
                    // "Make it a call": the talk room becomes the call, no ringing, and the chat opens with it;
                    // without a room to turn, a short word (2026-11-25, hen).
                    callInChat = {
                        startRoomCall(context, current, pushVideo) { ok ->
                            if (ok) openChat(context, current)
                            else android.widget.Toast.makeText(context, R.string.talk_call_no_room, android.widget.Toast.LENGTH_SHORT).show()
                        }
                    },
                    shareCall = { openChat(context, current) },
                    playKept = { openChat(context, current) },
                    // Starting to write doesn't read them; sending does (send, above; 2026-12-10, hen).
                    answering = { answer.answer() },
                    edit = { id, body -> editText(context, id, body) },
                    editLive = { id, text, s, e -> editLive(context, id, text, s, e) },
                    delete = { ids, everyone -> deleteMessages(context, ids, everyone) },
                    undoDelete = { ids, item -> undoDelete(context, ids, item) },
                    deleteNow = { ids, item -> deleteNow(context, ids, item) },
                ),
                seeThrough = seeThrough.floatValue,
                embeddedHeader = {
                    WindowHeader(context, current, title, typing = (typingUntil ?: 0L) > now, online = state.presence[current]?.online == true, inCard = inCard)
                },
                // The card: its writing bubble and buttons go to the bottom window.
                // Floating, the writing line and Push are the drawer's; growing, the chat has its own.
                split = if (inCard && !calm) split.value else null,
                // Over the whole screen, or out of the pill: the chat as the app shows it.
                embeddedFull = full.value || from != null,
                embeddedCalm = calm,
            )
            }
          }
        }
        }
    }

    /**
     * Which messages the drawer lists (FloatingBubbles.shown: the last 15 minutes, mine and theirs), told to it; looked
     * at again as one turns too old.
     */
    @Composable
    private fun Feed(current: String, state: com.chencohen.ptt.messaging.MessagingState, messages: List<TextMessage>) {
        val talk = state.talk
        // Being said now: the row at the top has it.
        val live = buildSet {
            talk.own?.takeIf { it.chat == current }?.clip?.let { add(it) }
            talk.talking[current]?.forEach { add(it.clip) }
            talk.playing?.takeIf { it.chat == current && it.live }?.clip?.let { add(it) }
        }
        var looked by remember(current) { mutableLongStateOf(0L) }
        val keepVoice = current in state.talkSettings.keepVoice
        val keepVideo = current in state.talkSettings.keepVideo
        val shown = remember(messages, live, keepVoice, keepVideo, looked) {
            FloatingBubbles.shown(messages, System.currentTimeMillis(), keepVoice, keepVideo, live)
        }
        val expiry = FloatingBubbles.nextExpiry(shown)
        LaunchedEffect(current, expiry) {
            if (expiry == null) return@LaunchedEffect
            delay((expiry - System.currentTimeMillis()).coerceAtLeast(0L) + 20)
            looked = System.currentTimeMillis()
        }
        // Read here, so a message that came during the grow move shows once it floats again.
        val grown = morphing.value
        androidx.compose.runtime.SideEffect {
            if (grown && phase != Phase.Full) return@SideEffect
            if (drawerMessages.value != shown) drawerMessages.value = shown
        }
    }

    /**
     * The grab bar, the sender (a tap opens the chat; typing or online under the name) and ×. Growing into the app's
     * chat ([grow]) it becomes the chat's header in the same move: it rises under the status bar, the grab bar and ×
     * go, Back comes in before the face, and the face and the name land where the chat has them.
     */
    @Composable
    private fun WindowHeader(context: Context, current: String, title: String, typing: Boolean, online: Boolean, inCard: Boolean = false) {
        val g = grow.floatValue
        val density = androidx.compose.ui.platform.LocalDensity.current
        val status = with(density) { androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(density).toDp() }
        fun mix(a: androidx.compose.ui.unit.Dp, b: androidx.compose.ui.unit.Dp) = a + (b - a) * g
        Column(
            Modifier.fillMaxWidth().padding(top = mix(8.dp, status)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Split, the pill is at the top and × beside Push.
            if (!inCard) Box(Modifier.size(width = 36.dp, height = 4.dp * (1f - g)).graphicsLayer { alpha = 1f - g }.background(LibraryColors.Muted.copy(alpha = 0.4f), CircleShape))
            Row(
                Modifier.fillMaxWidth().padding(top = if (inCard) 0.dp else 6.dp * (1f - g)).height(mix(44.dp, 48.dp)).padding(start = mix(12.dp, 4.dp), end = mix(12.dp, 16.dp)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Back, as in the chat's header: it takes its room as the window grows.
                Box(Modifier.size(width = 48.dp * g, height = 44.dp).clipToBounds().graphicsLayer { alpha = g }, contentAlignment = Alignment.Center) {
                    if (g > 0f) Icon(LibraryIcons.Back, null, tint = LibraryColors.OnBackground, modifier = Modifier.requiredSize(24.dp))
                }
                Row(
                    Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = stringResource(R.string.quick_reply_open)) { openChat(context, current) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(mix(36.dp, 40.dp)), contentAlignment = Alignment.Center) {
                        Box(Modifier.requiredSize(36.dp).graphicsLayer { val s = 1f - g * (4f / 36f); scaleX = s; scaleY = s }) { Avatar(current, size = 36.dp, name = title) }
                    }
                    Column(Modifier.padding(start = mix(10.dp, 8.dp))) {
                        Text(title, color = LibraryColors.OnBackground, style = LibraryType.RowTitle)
                        androidx.compose.animation.AnimatedVisibility(typing || online) {
                            Text(
                                if (typing) Gendered.string(context, R.string.chat_typing, current) else stringResource(R.string.chat_online),
                                color = LibraryColors.Accent,
                                style = LibraryType.Caption,
                                // The chat's header says only "typing…": "online" goes as the window grows.
                                modifier = Modifier.graphicsLayer { alpha = if (typing) 1f else 1f - g },
                            )
                        }
                    }
                }
                // In the card, × is beside Push, at the bottom.
                if (!inCard) Box(
                    Modifier.size(width = 44.dp * (1f - g), height = 44.dp).clipToBounds().graphicsLayer { alpha = 1f - g }
                        .clickable(role = Role.Button, onClickLabel = stringResource(R.string.quick_reply_close)) { dismiss(context) },
                    contentAlignment = Alignment.Center,
                ) { Icon(LibraryIcons.Close, stringResource(R.string.quick_reply_close), tint = LibraryColors.Muted, modifier = Modifier.requiredSize(24.dp)) }
            }
        }
    }

    /** Push-to-video from the window: the camera kept open (Talk's service) while its chat shows; null lets it go. */
    private fun preview(context: Context, which: String?) {
        val target = which ?: chat.value ?: return
        runCatching {
            context.startForegroundService(
                Intent(context, TalkReadyService::class.java).setAction(TalkReadyService.ACTION_PREVIEW)
                    .putExtra(TalkReadyService.EXTRA_CHAT, target).putExtra(TalkReadyService.EXTRA_VIDEO, which != null),
            )
        }.onFailure { Log.w(TAG, "no camera preview", it) }
    }

    private fun call(context: Context, chat: String, video: Boolean) {
        answer.answer()
        notifications?.answered(chat)
        runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_CALL).putExtra(Notifications.EXTRA_USER, chat)
                    .putExtra(MainActivity.EXTRA_VIDEO, video)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        close(context)
    }

    /** A lifecycle for Compose in a window of its own (no activity). */
    internal class Owner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
        override val viewModelStore = ViewModelStore()

        init {
            saved.performRestore(null)
        }

        fun start() {
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun stop() {
            registry.currentState = Lifecycle.State.DESTROYED
            viewModelStore.clear()
        }
    }
}
