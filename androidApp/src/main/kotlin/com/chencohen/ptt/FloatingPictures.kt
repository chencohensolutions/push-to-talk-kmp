package com.chencohen.ptt

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView

import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.chencohen.ptt.OverlayTime.keepsTime
import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.FloatingPicture
import com.chencohen.ptt.messaging.MediaKind
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.ui.TalkTheme
import com.chencohen.ptt.ui.media.askedPart
import com.chencohen.ptt.ui.media.drawnPicture
import com.chencohen.ptt.ui.media.floatingPicture
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * An incoming picture over the floating chat (2026-12-22, then 2026-12-23 hen chose B of
 * docs/screens/mocks/floating-image/floating-image-top.png; its rules: shared FloatingPicture). With no drawer yet
 * ([before]) the picture comes alone at the top, in a window of its own only as large as it and its shadow, which takes
 * no touches ([rest]), under a pill with its sender's name in another such window ([pill]), where the drawer's header
 * will be: Android 12 and later drop a touch that passes through another app's window, so the app around them takes
 * taps meanwhile, and the drawer's window, already laid out off the screen, is unseen and untouchable. It rests a
 * second; then the drawer comes down (OverlayArrival) and on the same clock the picture shrinks in its window, grown to
 * hold the way, into its place in the list, and the pill fades as the header lands under it. Into a drawer already open
 * it rests over the list, clear of the bottom row, then moves home in 300 ms. At home the bubble shows the picture and
 * the window goes once the drawer has drawn it, both showing the same picture in the same place meanwhile. Main thread.
 */
internal object FloatingPictures {
    const val TAG = "FloatingPicture"
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val queue = FloatingPicture.Queue()

    /** The sender's name over a picture alone: where it is on the screen in dp, the header's start edge and centre. */
    class Pill(val start: Float, val top: Float, val rtl: Boolean, val chat: String, val author: String?)

    /** The picture showing (or on its way home): where it rests on the screen in dp, its clock in uptime ms. */
    class Centre(
        val message: TextMessage,
        val item: AttachmentContent,
        val more: Int,
        val place: FloatingPicture.Place,
        /** When it began to come in: its window's first frame (adding a window takes a moment). */
        var shownAt: Long,
        val arriveMs: Long,
        /** Alone at the top before the drawer, which comes as it goes home; else over an open drawer. */
        val alone: Boolean,
        val pill: Pill?,
    ) {
        val id: String get() = message.id

        /** Where it goes: its bubble on the screen in dp; null when there is none to go to (it fades where it is). */
        var to: FloatingPicture.Place? = null

        var reached = false
    }

    val centre = mutableStateOf<Centre?>(null)

    /** When it left for home (uptime ms); null still resting. */
    val leftAt = mutableStateOf<Long?>(null)

    /** How far home it is (0 to 1, eased): the pill fades by it. */
    private val moved = mutableFloatStateOf(0f)

    /** The messages whose bubble keeps its place empty: the one showing and those waiting. */
    val held = mutableStateOf<Set<String>>(emptySet())

    /** Where each picture bubble lies in the drawer, in pixels from its window's root (left, top, width, height). */
    val bubbles = HashMap<String, FloatArray>()

    private val waiting = HashMap<String, TextMessage>()
    private val shown = LinkedHashSet<String>()
    private var sharpAt: Long? = null
    private var leave: Runnable? = null

    /** The drawer has come (or is coming), or is open. */
    private var ready = false
    private var pending: TextMessage? = null
    private var app: Context? = null

    /** The drawer's arrival, held while a picture is alone at the top ([before]). */
    private var arrival: (() -> Unit)? = null

    /** The window it rests in, and the name pill's. */
    private var rest: FrameLayout? = null
    private var restOwner: QuickReplyWindow.Owner? = null

    /** The window of its way home, from where it rests to its bubble, which takes over from [rest] once drawn. */
    private var way: FrameLayout? = null
    private var wayOwner: QuickReplyWindow.Owner? = null
    private var pill: FrameLayout? = null
    private var pillOwner: QuickReplyWindow.Owner? = null

    /** A picture shows or moves: a touch outside the drawer doesn't close it then. */
    val active: Boolean get() = centre.value != null || pending != null

    /** Debug builds: the made-up pictures' previews (DebugTriggers "picture_add"); null for a real message. */
    @Volatile var debugPreview: (suspend (String, String) -> ByteArray?)? = null

    /** A picture's preview, fetched as the chat fetches it (on its data and Wi-Fi rules). */
    fun preview(context: Context): suspend (String, String) -> ByteArray? {
        val c = context.applicationContext
        return { m, i -> debugPreview?.invoke(m, i) ?: mediaPreview(c, m, i) }
    }

    /** [message] came in just now and gets the centre (FloatingPicture.centres): it shows, waits, or is a bubble only. */
    fun offer(context: Context, message: TextMessage) {
        app = context.applicationContext
        // Once each: the drawer coming again for the same newest picture (no new message) doesn't show it again.
        if (message.id in shown && queue.showing != message.id && message.id !in waiting) return
        shown += message.id
        if (shown.size > 200) shown.remove(shown.first())
        val turn = queue.offer(message.id)
        Log.i(TAG, "${message.id.takeLast(6)} came: $turn")
        when (turn) {
            FloatingPicture.Turn.BUBBLE -> return
            FloatingPicture.Turn.WAIT -> {
                if (message.id !in held.value) held.value = held.value + message.id
                waiting[message.id] = message
                load(context, message)
            }
            FloatingPicture.Turn.SHOW -> {
                if (centre.value?.id == message.id || pending?.id == message.id) return
                held.value = held.value + message.id
                load(context, message)
                pending = message
                // Open already: over it, after this layout pass (the list's room known). Else it waits for the drawer.
                if (ready) main.post {
                    pending?.takeIf { it.id == message.id }?.let {
                        pending = null
                        if (!start(context, it, FloatingPicture.OPEN_ARRIVE_MS, alone = false)) home(it.id)
                    }
                }
            }
        }
    }

    /**
     * The drawer is about to come down for a message (its full-screen probe found the screen free, it is laid out off
     * the screen): a picture waiting for it comes alone at the top first, and [drawer], its arrival, waits for the
     * picture's second (true). False: nothing waits, the drawer comes now.
     */
    fun before(context: Context, drawer: () -> Unit): Boolean {
        app = context.applicationContext
        val p = pending ?: return false
        pending = null
        ready = true
        if (!start(context, p, FloatingPicture.ARRIVE_MS, alone = true)) {
            home(p.id)
            return false
        }
        arrival = drawer
        return true
    }

    /** The drawer has come down, or opened by a tap: what comes from now shows over it. */
    fun drawerArrives(context: Context) {
        app = context.applicationContext
        ready = true
        // Opened by a tap: bubbles only; one left waiting (none should be) is a bubble.
        pending?.let { pending = null; home(it.id) }
    }

    private fun load(context: Context, message: TextMessage) {
        val item = FloatingPicture.item(message) ?: return
        if (drawnPicture(message.id, item) != null) return
        val preview = preview(context)
        scope.launch {
            val got = runCatching { floatingPicture(message.id, item, preview) }.getOrNull()
            if (got == null) {
                Log.i(TAG, "${message.id.takeLast(6)}: no picture yet")
                return@launch
            }
            if (centre.value?.id == message.id && sharpAt == null) {
                sharpAt = SystemClock.uptimeMillis()
                Log.i(TAG, "${message.id.takeLast(6)}: sharp")
                scheduleLeave()
            }
        }
    }

    /** It shows: alone at the top before the drawer, or over the open drawer. False: no room, only the bubble. */
    private fun start(context: Context, message: TextMessage, arriveMs: Long, alone: Boolean): Boolean {
        val item = FloatingPicture.item(message)
        val room = QuickReplyWindow.pictureRoom(context)
        val px = item?.let { FloatingPicture.pixels(it) }
        val d = room?.density ?: 1f
        val place = if (item == null || room == null || px == null) null
        else if (alone) FloatingPicture.alone(room.width / d, (room.originY + room.listTop) / d, room.navTop / d, px.first, px.second, d)
        else FloatingPicture.overOpen(room.width / d, (room.originY + room.listTop) / d, (room.originY + room.rowTop) / d, px.first, px.second, d)
        if (place == null || item == null || room == null) {
            Log.i(TAG, "${message.id.takeLast(6)}: no room for it (${room?.let { "list from ${it.originY + it.listTop}, row at ${it.originY + it.rowTop}, bar at ${it.navTop}" } ?: "no drawer"}): the bubble only")
            return false
        }
        val name = if (!alone) null else room.header?.let { h ->
            val author = if (com.chencohen.ptt.messaging.Group.idOf(message.user) != null) message.author else null
            Pill(
                start = (if (room.rtl) h[0] + h[2] else h[0]) / d,
                top = FloatingPicture.pillTop((room.originY + h[1] + h[3] / 2f) / d),
                rtl = room.rtl, chat = message.user, author = author,
            )
        }
        val c = Centre(message, item, FloatingPicture.more(message), place, Long.MAX_VALUE, arriveMs, alone, name)
        sharpAt = if (drawnPicture(message.id, item) != null) 0L else null
        leftAt.value = null
        moved.floatValue = 0f
        centre.value = c
        if (!addRest(context, c, d)) {
            centre.value = null
            return false
        }
        name?.let { addPill(context, it, d) }
        // Should its first frame never come, its clock starts anyway: the drawer waits for it.
        main.postDelayed({ begun(c) }, FIRST_FRAME_MS)
        Log.i(TAG, "${message.id.takeLast(6)}: ${if (alone) "alone at the top" else "over the drawer"} at ${place.x.toInt()},${place.y.toInt()} ${place.w.toInt()}x${place.h.toInt()} dp${if (sharpAt == null) ", blurry" else ""}")
        if (sharpAt == null) load(context, message)
        return true
    }

    /** Its window drew its first frame: its clock starts. */
    private fun begun(c: Centre) {
        if (centre.value !== c || c.shownAt != Long.MAX_VALUE) return
        c.shownAt = SystemClock.uptimeMillis()
        sharpAt?.let { sharpAt = c.shownAt }
        Log.i(TAG, "${c.id.takeLast(6)}: comes in")
        scheduleLeave()
        // Over an open drawer: its window is cut to the drawer meanwhile, so the app beside the picture takes taps.
        if (!c.alone) main.postDelayed({
            if (centre.value === c && leftAt.value == null) app?.let { QuickReplyWindow.pictureRests(it, true) }
        }, c.arriveMs + 32)
    }

    private fun scheduleLeave() {
        val c = centre.value ?: return
        if (leftAt.value != null || c.shownAt == Long.MAX_VALUE) return
        leave?.let { main.removeCallbacks(it) }
        val at = FloatingPicture.homeAt(c.shownAt, sharpAt, c.arriveMs)
        val r = Runnable { goHome("its second is over") }
        leave = r
        main.postDelayed(r, (at - SystemClock.uptimeMillis()).coerceAtLeast(0L))
    }

    /**
     * It goes home now: its window grows to hold the way to its bubble, and it moves; alone, the drawer comes down on
     * the same clock.
     */
    fun goHome(why: String) {
        val c = centre.value ?: return
        if (leftAt.value != null) return
        leave?.let { main.removeCallbacks(it) }
        leave = null
        val context = app
        val room = context?.let { QuickReplyWindow.pictureRoom(it) }
        if (context == null || room == null) {
            drop("no drawer")
            return
        }
        val d = room.density
        c.to = bubbles[c.id]?.let { b -> FloatingPicture.Place(b[0] / d, (room.originY + b[1]) / d, b[2] / d, b[3] / d) }
        Log.i(TAG, "${c.id.takeLast(6)}: home ($why)${c.to?.let { " to ${it.x.toInt()},${it.y.toInt()} ${it.w.toInt()}x${it.h.toInt()} dp" } ?: ", no bubble to go to"}")
        leftAt.value = SystemClock.uptimeMillis()
        if (!addWay(context, c, d)) {
            // No window for its way: it is its bubble at once, and the drawer comes.
            moving(c)
            reached(c)
            return
        }
        // Should its frames never come, the drawer comes all the same, with the picture in its bubble.
        main.postDelayed({
            if (centre.value === c && !c.reached) {
                moving(c)
                reached(c)
            }
        }, FloatingPicture.homeMs(c.alone) + LATE_MS + FIRST_FRAME_MS)
    }

    /** Its move's first frame, in its grown window: alone, the drawer starts down now, on the same clock. */
    private fun moving(c: Centre) {
        if (centre.value !== c) return
        val drawer = arrival
        arrival = null
        drawer?.invoke()
    }

    /**
     * The window of its way home, from where it rests to its bubble, over the drawer: it shows the picture where it
     * rests first, and once that is on the screen the resting window goes and the move starts ([wayDrawn]). A window
     * resized instead was seen a frame out of place. With no bubble to go to, the resting window's size.
     */
    private fun addWay(context: Context, c: Centre, density: Float): Boolean {
        val to = c.to ?: c.place
        val left = minOf(c.place.x, to.x) - PAD_DP
        val top = minOf(c.place.y, to.y) - PAD_DP
        val right = maxOf(c.place.right, to.right) + PAD_DP
        val bottom = maxOf(c.place.bottom, to.bottom) + PAD_DP
        val x = (left * density).toInt()
        val y = (top * density).toInt()
        val added = addWindow(
            context, x, y, ((right - left) * density).toInt(), ((bottom - top) * density).toInt(),
            "Talk picture home", Gravity.TOP or Gravity.LEFT,
        ) { Picture(c, x / density to y / density, home = true) } ?: return false
        way = added.first
        wayOwner = added.second
        return true
    }

    /** The way's window is on the screen, the picture where it rests in it: the resting window goes. */
    private fun wayDrawn(c: Centre) {
        if (centre.value === c) removeRest()
    }

    /** Something of mine began in the floating chat: the one showing goes home at once, the waiting are bubbles. */
    fun busy(why: String) {
        val dropped = queue.dropWaiting()
        if (dropped.isNotEmpty()) {
            dropped.forEach { waiting.remove(it) }
            held.value = held.value - dropped.toSet()
        }
        pending?.let { p ->
            pending = null
            home(p.id)
        }
        if (centre.value != null) goHome(why)
    }

    /**
     * The move ended where its bubble is: the bubble shows the picture, and once the drawer has drawn it (three frames
     * on: another window's frame can reach the screen a frame or two after a window's removal) the window goes.
     */
    private fun reached(c: Centre) {
        if (centre.value !== c || c.reached) return
        c.reached = true
        held.value = held.value - c.id
        app?.let { QuickReplyWindow.pictureRests(it, false) }
        val drawer = QuickReplyWindow.drawerView()
        if (drawer == null || c.to == null) {
            landed(c)
            return
        }
        var done = false
        val go = { if (!done) { done = true; landed(c) } }
        drawer.viewTreeObserver.addOnDrawListener(object : android.view.ViewTreeObserver.OnDrawListener {
            override fun onDraw() {
                main.post {
                    runCatching { drawer.viewTreeObserver.removeOnDrawListener(this) }
                    afterFrames(3, go)
                }
            }
        })
        drawer.invalidate()
        main.postDelayed(go, 160)
    }

    /** [then] after [n] frames, on Talk's own clock over other apps (OverlayTime: Samsung may stop the display's). */
    private fun afterFrames(n: Int, then: () -> Unit) {
        if (n <= 0) then() else OverlayTime.post { _, _ -> afterFrames(n - 1, then) }
    }

    /** It is its bubble: its windows go, the drawer's 20 s start, and the next waiting comes. */
    private fun landed(c: Centre) {
        if (centre.value !== c) return
        Log.i(TAG, "${c.id.takeLast(6)}: landed")
        removeRest()
        removeWay()
        removePill()
        centre.value = null
        leftAt.value = null
        moved.floatValue = 0f
        sharpAt = null
        QuickReplyWindow.pictureLanded()
        home(c.id)
    }

    /** [id] is its bubble now; the next waiting comes, over the drawer. */
    private fun home(id: String) {
        held.value = held.value - id
        val next = queue.landed(id) ?: return
        val m = waiting.remove(next) ?: return home(next)
        val context = app ?: return
        if (!start(context, m, FloatingPicture.OPEN_ARRIVE_MS, alone = false)) home(m.id)
    }

    /**
     * The drawer goes (or shows another chat, [keepReady]): the picture leaves with it, every bubble is as it is. A
     * drawer held for a picture alone comes now if it stays.
     */
    fun drop(why: String, keepReady: Boolean = false) {
        if (centre.value != null || held.value.isNotEmpty() || pending != null) Log.i(TAG, "dropped ($why)")
        leave?.let { main.removeCallbacks(it) }
        leave = null
        removeRest()
        removeWay()
        removePill()
        queue.clear()
        waiting.clear()
        pending = null
        centre.value = null
        leftAt.value = null
        moved.floatValue = 0f
        held.value = emptySet()
        sharpAt = null
        bubbles.clear()
        val drawer = arrival
        arrival = null
        if (!keepReady) ready = false
        app?.let { QuickReplyWindow.pictureRests(it, false) }
        if (keepReady) drawer?.invoke()
    }

    /** A window over other apps at [x], [y] (pixels), [w] x [h] (or wrapping its content), which takes no touch. */
    private fun addWindow(context: Context, x: Int, y: Int, w: Int, h: Int, title: String, gravity: Int, content: @Composable () -> Unit): Triple<FrameLayout, QuickReplyWindow.Owner, WindowManager.LayoutParams>? {
        val wm = context.getSystemService(WindowManager::class.java)
        val o = QuickReplyWindow.Owner()
        val compose = ComposeView(context).apply {
            keepsTime(o)
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setViewTreeViewModelStoreOwner(o)
            setContent { TalkTheme { content() } }
        }
        val frame = FrameLayout(context)
        frame.setViewTreeLifecycleOwner(o)
        frame.setViewTreeSavedStateRegistryOwner(o)
        frame.setViewTreeViewModelStoreOwner(o)
        frame.addView(compose)
        val params = WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // It never takes the keys, and no touch ([noTouches]): a window flagged untouchable instead is drawn at 80%
            // at most by Android (an overlay that can't be touched is never wholly solid), and the picture must be.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            this.gravity = gravity
            this.x = x
            this.y = y
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setCanPlayMoveAnimation(false)
            windowAnimations = R.style.NoWindowAnimation
            this.title = title
        }
        frame.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) = noTouches(v)
            override fun onViewDetachedFromWindow(v: android.view.View) = Unit
        })
        return try {
            wm.addView(frame, params)
            o.start()
            Triple(frame, o, params)
        } catch (e: Exception) {
            Log.w(TAG, "can't show $title", e)
            o.stop()
            null
        }
    }

    private fun addRest(context: Context, c: Centre, density: Float): Boolean {
        removeRest()
        val x = ((c.place.x - PAD_DP) * density).toInt()
        val y = ((c.place.y - PAD_DP) * density).toInt()
        val added = addWindow(
            context, x, y, ((c.place.w + 2 * PAD_DP) * density).toInt(), ((c.place.h + 2 * PAD_DP) * density).toInt(),
            "Talk picture", Gravity.TOP or Gravity.LEFT,
        ) { Picture(c, x / density to y / density, home = false) } ?: return false
        rest = added.first
        restOwner = added.second
        return true
    }

    private fun addPill(context: Context, p: Pill, density: Float) {
        removePill()
        val width = context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds.width()
        val start = (p.start * density).toInt()
        val added = addWindow(
            context, if (p.rtl) width - start else start, (p.top * density).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT, (FloatingPicture.PILL_H * density).toInt(),
            "Talk picture name", Gravity.TOP or if (p.rtl) Gravity.RIGHT else Gravity.LEFT,
        ) { NamePill(p) } ?: return
        pill = added.first
        pillOwner = added.second
    }

    /** The window takes no touch at all: every one goes on to the app under it. */
    private fun noTouches(v: android.view.View) {
        v.rootSurfaceControl?.setTouchableRegion(android.graphics.Region())
    }

    private fun removeRest() {
        val r = rest ?: return
        rest = null
        runCatching { r.context.getSystemService(WindowManager::class.java).removeView(r) }
        restOwner?.stop()
        restOwner = null
    }

    private fun removeWay() {
        val r = way ?: return
        way = null
        runCatching { r.context.getSystemService(WindowManager::class.java).removeView(r) }
        wayOwner?.stop()
        wayOwner = null
    }

    private fun removePill() {
        val r = pill ?: return
        pill = null
        runCatching { r.context.getSystemService(WindowManager::class.java).removeView(r) }
        pillOwner?.stop()
        pillOwner = null
    }

    /**
     * How far home it is at [now], for a move that began at [from]: alone, exactly as far as the drawer has come down
     * (its arrival's curve, frame by frame), so the two never part however its frames come; else on the clock.
     */
    private fun progress(c: Centre, now: Long, from: Long): Float {
        if (c.alone) QuickReplyWindow.drawerCame()?.let { return it }
        return FloatingPicture.homing(now, from, c.alone)
    }

    /** Alone, how much longer than the drawer's 400 ms its move may wait for the drawer to be down. */
    private const val LATE_MS = 300L

    /** The longest a window's first frame is waited for (about 200 ms was seen on an emulator). */
    private const val FIRST_FRAME_MS = 800L

    /** Room round the picture in its window for its shadow. */
    private const val PAD_DP = 28f

    /**
     * In its window: coming in (94% to 100%, fading in), resting, then its straight move home, place, size, corners
     * and shadow together; at the end exactly its bubble.
     */
    @Composable
    private fun Picture(c: Centre, origin: Pair<Float, Float>, home: Boolean) {
        var now by remember { mutableLongStateOf(0L) }
        var from by remember(c) { mutableLongStateOf(0L) }
        if (!home) LaunchedEffect(c) {
            // Its first frame is drawn wholly clear; the clock starts then.
            withFrameMillis { }
            begun(c)
            while (true) {
                withFrameMillis { now = SystemClock.uptimeMillis() }
                if (now >= c.shownAt + c.arriveMs) break
            }
        } else LaunchedEffect(c) {
            // Drawn where it rests, and on the screen a frame or two later (another window's frame can come later than
            // a window's removal): then the resting window goes, and the move starts, the drawer with it.
            repeat(3) { withFrameMillis { } }
            wayDrawn(c)
            withFrameMillis { from = SystemClock.uptimeMillis(); now = from }
            moving(c)
            val ms = FloatingPicture.homeMs(c.alone)
            while (true) {
                withFrameMillis { now = SystemClock.uptimeMillis() }
                moved.floatValue = progress(c, now, from)
                // Alone it ends with the drawer's arrival (a moment more at most, should its frames lag).
                if (moved.floatValue >= 1f || now >= from + ms + LATE_MS) {
                    moved.floatValue = 1f
                    reached(c)
                    break
                }
            }
        }
        val (ox, oy) = origin
        Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.AbsoluteAlignment.TopLeft) {
            if (!home) {
                val t = if (now == 0L) 0f else FloatingPicture.arrived(now, c.shownAt, c.arriveMs)
                // Decelerating, as the drawer's own arrival.
                val e = FloatingPicture.drawerCurve(t)
                val s = FloatingPicture.scaleIn(e)
                val p = c.place
                Box(
                    Modifier.absoluteOffset((p.x - ox).dp, (p.y - oy).dp).size(p.w.dp, p.h.dp)
                        .graphicsLayer { scaleX = s; scaleY = s; alpha = e }
                        .testTag("quick-picture-centre"),
                ) {
                    Card(c.message, c.item, c.more, FloatingPicture.CENTRE_CORNER, FloatingPicture.CENTRE_SHADOW, line = 1f)
                }
            } else {
                val t = if (from == 0L) 0f else moved.floatValue
                val to = c.to
                val look = FloatingPicture.flight(c.place, to ?: c.place, t)
                val p = look.place
                Box(
                    Modifier.absoluteOffset((p.x - ox).dp, (p.y - oy).dp).size(p.w.dp, p.h.dp)
                        // No bubble to go to (scrolled away): it fades where it is.
                        .graphicsLayer { alpha = if (to == null) 1f - t else 1f }
                        .testTag("quick-picture-flying"),
                ) {
                    Card(c.message, c.item, c.more, look.corner, look.shadow, line = 1f - t)
                }
            }
        }
    }

    /**
     * The sender's name over a picture alone, where the drawer's header will be: the header's grey, its face and name
     * at the very places the header draws them, so it becomes the header as that lands under it. A group: the group's
     * name, and who sent it.
     */
    @Composable
    private fun NamePill(p: Pill) {
        val context = androidx.compose.ui.platform.LocalContext.current
        var title by remember(p.chat) { mutableStateOf(p.chat) }
        LaunchedEffect(p.chat) { title = runCatching { chatName(context, p.chat) }.getOrDefault(p.chat) }
        val author = p.author?.let { a ->
            val state by messagingState(context).collectAsState()
            state.contacts.firstOrNull { it.user == a }?.name ?: a
        }
        val direction = if (p.rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides direction) {
            androidx.compose.foundation.layout.Row(
                Modifier.height(FloatingPicture.PILL_H.dp)
                    .graphicsLayer { alpha = FloatingPicture.pillAlpha(moved.floatValue) }
                    .background(com.chencohen.ptt.ui.contacts.pillGrey(), CircleShape)
                    .padding(start = 6.dp, end = 12.dp)
                    .testTag("quick-picture-name"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                com.chencohen.ptt.ui.contacts.Avatar(p.chat, size = 24.dp, name = title)
                Text(
                    title, color = LibraryColors.OnBackground,
                    style = LibraryType.RowTitle.copy(fontSize = 14.sp), maxLines = 1,
                    modifier = Modifier.padding(start = 8.dp),
                )
                if (author != null) Text("· $author", color = LibraryColors.Accent, style = LibraryType.Small, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }

    /**
     * The picture as the centre, the move and the bubble draw it: whole in its box (the box has its shape), on the
     * received bubble's grey until it comes, a video's play mark, "+N" for more, the centre's light line ([line]).
     */
    @Composable
    fun Card(message: TextMessage, item: AttachmentContent, more: Int, corner: Float, shadow: Float, line: Float, small: Boolean = false) {
        val shape = RoundedCornerShape(corner.dp)
        val context = androidx.compose.ui.platform.LocalContext.current
        val bitmap by androidx.compose.runtime.produceState(drawnPicture(message.id, item), message.id, item.id) {
            if (value != null) return@produceState
            floatingPicture(message.id, item, preview(context))?.let { value = it }
        }
        val shown by androidx.compose.animation.core.animateFloatAsState(if (bitmap != null) 1f else 0f, label = "sharp")
        Box(
            Modifier.fillMaxSize()
                .then(if (shadow > 0.05f) Modifier.shadow(shadow.dp, shape, clip = false) else Modifier)
                .clip(shape)
                .background(LibraryColors.Theirs),
        ) {
            bitmap?.let { b -> PictureImage(b, item, Modifier.fillMaxSize().graphicsLayer { alpha = shown }) }
            if (item.kind == MediaKind.VIDEO) {
                val size = if (small) 32.dp else 48.dp
                Box(Modifier.align(Alignment.Center).size(size).background(Color(0x99000000), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(LibraryIcons.Play, null, tint = Color.White, modifier = Modifier.size(size / 2))
                }
            }
            if (more > 0) {
                Text(
                    "+$more", color = Color.White, style = LibraryType.Tiny,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        .background(Color(0x99000000), CircleShape).padding(horizontal = 6.dp, vertical = 1.dp)
                        .testTag("quick-picture-more"),
                )
            }
            if (line > 0.01f) Box(Modifier.fillMaxSize().border(FloatingPicture.CENTRE_LINE.dp, Color.White.copy(alpha = 0.55f * line), shape))
        }
    }

    /** The preview as the chat draws it: the composition the sender chose, or the part asked of it, whole in its box. */
    @Composable
    private fun PictureImage(b: Bitmap, item: AttachmentContent, modifier: Modifier) {
        val part = remember(b, item.previewCrop, item.crop) { askedPart(item, b.width, b.height) }
        val painter = remember(b, part) {
            if (part == null) BitmapPainter(b.asImageBitmap()) else BitmapPainter(b.asImageBitmap(), part.first, part.second)
        }
        Image(painter, null, modifier, contentScale = ContentScale.Crop)
    }

    /**
     * The drawer as an incoming picture needs it, in pixels: the screen's width and the navigation bar's top; the
     * drawer window's top on the screen at rest ([originY]); from its root, where its list begins, where its bottom row
     * (Silence, the text box, Push) begins, and its header's row (left, top, width, height); its direction.
     */
    class Room(
        val width: Int, val navTop: Int, val density: Float, val originY: Int,
        val listTop: Int, val rowTop: Int, val header: FloatArray?, val rtl: Boolean,
    )
}
