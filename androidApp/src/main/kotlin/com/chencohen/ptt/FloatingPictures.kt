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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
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
 * An incoming picture over the floating chat (2026-12-22, hen chose A of docs/screens/mocks/floating-image; its rules:
 * shared FloatingPicture). The drawer (QuickReplyWindow) comes down with the picture's place open in its list (an empty
 * bubble, [held]); on the same clock the picture fades in whole in the middle of the room under it, in a window of its
 * own only as large as the picture and its shadow, which takes no touches ([rest]): Android 12 and later drop a touch
 * that passes through another app's window, so a window over the whole room would block the app around it. It rests a
 * second, then the drawer's own window draws it ([Flyer]) where it rests, the small window goes once that is drawn, and
 * it moves home in one straight move, becoming its bubble with nothing swapped. Main thread.
 */
internal object FloatingPictures {
    const val TAG = "FloatingPicture"
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val queue = FloatingPicture.Queue()

    /** The picture in the middle (or on its way home): its [place] on the screen in dp, its clock in uptime ms. */
    class Centre(
        val message: TextMessage,
        val item: AttachmentContent,
        val more: Int,
        val place: FloatingPicture.Place,
        /** When it began to come in: its window's first frame (adding a window takes a moment). */
        var shownAt: Long,
        val arriveMs: Long,
    ) {
        val id: String get() = message.id
    }

    val centre = mutableStateOf<Centre?>(null)

    /** The drawer's window draws it now (the move home, or the moment before it). */
    val handing = mutableStateOf(false)

    /** When it left for home (uptime ms); null still resting, or being handed over. */
    val leftAt = mutableStateOf<Long?>(null)

    /** The messages whose bubble keeps its place empty: the one in the middle and those waiting. */
    val held = mutableStateOf<Set<String>>(emptySet())

    /** Where each picture bubble lies in the drawer's window, in pixels (left, top, width, height): where it flies to. */
    val bubbles = HashMap<String, FloatArray>()

    private val waiting = HashMap<String, TextMessage>()
    private val shown = LinkedHashSet<String>()
    private var sharpAt: Long? = null
    private var leave: Runnable? = null

    /** The drawer has started to come (its full-screen probe found the screen free), or is open. */
    private var ready = false
    private var readyAt = 0L
    private var pending: TextMessage? = null
    private var app: Context? = null

    /** The small window it rests in. */
    private var rest: FrameLayout? = null
    private var restOwner: QuickReplyWindow.Owner? = null

    /** A picture shows or moves over the drawer: a touch outside doesn't close it then. */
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
                if (ready) {
                    // Open already: after this layout pass, the list's room known.
                    pending = message
                    main.post { pending?.takeIf { it.id == message.id }?.let { pending = null; start(context, it, SystemClock.uptimeMillis(), FloatingPicture.OPEN_ARRIVE_MS) } }
                } else pending = message
            }
        }
    }

    /** The drawer starts to come down (QuickReplyWindow's arrival): one waiting for it comes on the same clock. */
    fun drawerArrives(context: Context) {
        ready = true
        readyAt = SystemClock.uptimeMillis()
        val p = pending ?: return
        pending = null
        // The drawer's height is known (its first fit came before its arrival): at once, so it comes with it.
        start(context, p, readyAt, FloatingPicture.ARRIVE_MS)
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

    private fun start(context: Context, message: TextMessage, shownAt: Long, arriveMs: Long) {
        val item = FloatingPicture.item(message)
        val room = QuickReplyWindow.pictureRoom(context)
        val px = item?.let { FloatingPicture.pixels(it) }
        val place = if (item == null || room == null || px == null) null
        else FloatingPicture.centre(room.width / room.density, room.drawerBottom / room.density, room.navTop / room.density, px.first, px.second, room.density)
        if (place == null || item == null) {
            Log.i(TAG, "${message.id.takeLast(6)}: no room for the centre (${room?.let { "drawer to ${it.drawerBottom}, bar at ${it.navTop}" } ?: "no drawer"}): the bubble only")
            home(message.id)
            return
        }
        // Its clock starts with its window's first frame ([Resting]); the drawer's has started a moment before.
        val c = Centre(message, item, FloatingPicture.more(message), place, Long.MAX_VALUE, arriveMs)
        sharpAt = if (drawnPicture(message.id, item) != null) shownAt else null
        handing.value = false
        leftAt.value = null
        centre.value = c
        if (!addRest(context, c, room!!.density)) {
            centre.value = null
            home(message.id)
            return
        }
        Log.i(TAG, "${message.id.takeLast(6)}: in the middle at ${place.x.toInt()},${place.y.toInt()} ${place.w.toInt()}x${place.h.toInt()} dp${if (sharpAt == null) ", blurry" else ""}")
        if (sharpAt == null) load(context, message)
    }

    /** Its window drew its first frame: its clock starts. */
    private fun begun(c: Centre) {
        if (centre.value !== c || c.shownAt != Long.MAX_VALUE) return
        c.shownAt = SystemClock.uptimeMillis()
        sharpAt?.let { sharpAt = c.shownAt }
        Log.i(TAG, "${c.id.takeLast(6)}: comes in")
        scheduleLeave()
        // In: the drawer's window is cut to the drawer meanwhile, so the app beside the picture takes taps.
        main.postDelayed({
            if (centre.value === c && !handing.value) app?.let { QuickReplyWindow.pictureRests(it, true) }
        }, c.arriveMs + 32)
    }

    private fun scheduleLeave() {
        val c = centre.value ?: return
        if (handing.value || c.shownAt == Long.MAX_VALUE) return
        leave?.let { main.removeCallbacks(it) }
        val at = FloatingPicture.homeAt(c.shownAt, sharpAt, c.arriveMs)
        val r = Runnable { goHome("its second is over") }
        leave = r
        main.postDelayed(r, (at - SystemClock.uptimeMillis()).coerceAtLeast(0L))
    }

    /**
     * It goes home now: the drawer's window draws it where it rests, and once that is drawn the small window goes and the
     * move starts.
     */
    fun goHome(why: String) {
        val c = centre.value ?: return
        if (handing.value) return
        leave?.let { main.removeCallbacks(it) }
        leave = null
        val drawer = QuickReplyWindow.drawerView()
        if (drawer == null) {
            drop("no drawer")
            return
        }
        Log.i(TAG, "${c.id.takeLast(6)}: home ($why)")
        // The move is drawn in the drawer's window: whole again first (its next draw has it).
        app?.let { QuickReplyWindow.pictureRests(it, false) }
        handing.value = true
        var done = false
        val go = {
            if (!done && centre.value === c) {
                done = true
                removeRest()
                leftAt.value = SystemClock.uptimeMillis()
            }
        }
        drawer.viewTreeObserver.addOnDrawListener(object : android.view.ViewTreeObserver.OnDrawListener {
            override fun onDraw() {
                main.post {
                    runCatching { drawer.viewTreeObserver.removeOnDrawListener(this) }
                    // The drawer's frame with the still picture is on its way, but another window's frame can reach the
                    // screen a frame or two later than a window's removal (a blank frame seen): the small window goes
                    // three frames on, both showing the same picture in the same place meanwhile.
                    afterFrames(3, go)
                }
            }
        })
        drawer.invalidate()
        main.postDelayed(go, 160)
    }

    private fun afterFrames(n: Int, then: () -> Unit) {
        if (n <= 0) then() else android.view.Choreographer.getInstance().postFrameCallback { afterFrames(n - 1, then) }
    }

    /** Something of mine began in the floating chat: the one in the middle goes home at once, the waiting are bubbles. */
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

    /** The move ended where its bubble is: it is the bubble. */
    fun landed(c: Centre) {
        if (centre.value !== c) return
        Log.i(TAG, "${c.id.takeLast(6)}: landed")
        centre.value = null
        handing.value = false
        leftAt.value = null
        sharpAt = null
        QuickReplyWindow.pictureLanded()
        home(c.id)
    }

    /** [id] is its bubble now; the next waiting comes. */
    private fun home(id: String) {
        held.value = held.value - id
        val next = queue.landed(id) ?: return
        val m = waiting.remove(next) ?: return home(next)
        val context = app ?: return
        start(context, m, SystemClock.uptimeMillis(), FloatingPicture.OPEN_ARRIVE_MS)
    }

    /** The drawer goes (or shows another chat, [keepReady]): the picture leaves with it, every bubble is as it is. */
    fun drop(why: String, keepReady: Boolean = false) {
        if (centre.value != null || held.value.isNotEmpty() || pending != null) Log.i(TAG, "dropped ($why)")
        leave?.let { main.removeCallbacks(it) }
        leave = null
        removeRest()
        queue.clear()
        waiting.clear()
        pending = null
        centre.value = null
        handing.value = false
        leftAt.value = null
        held.value = emptySet()
        sharpAt = null
        bubbles.clear()
        if (!keepReady) ready = false
        app?.let { QuickReplyWindow.pictureRests(it, false) }
    }

    private fun addRest(context: Context, c: Centre, density: Float): Boolean {
        removeRest()
        val wm = context.getSystemService(WindowManager::class.java)
        val pad = (PAD_DP * density).toInt()
        val w = (c.place.w * density).toInt()
        val h = (c.place.h * density).toInt()
        val o = QuickReplyWindow.Owner()
        val compose = ComposeView(context).apply {
            keepsTime(o)
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setViewTreeViewModelStoreOwner(o)
            setContent { TalkTheme { Resting(c) } }
        }
        val frame = FrameLayout(context)
        frame.setViewTreeLifecycleOwner(o)
        frame.setViewTreeSavedStateRegistryOwner(o)
        frame.setViewTreeViewModelStoreOwner(o)
        frame.addView(compose)
        val params = WindowManager.LayoutParams(
            w + 2 * pad, h + 2 * pad,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // It never takes the keys, and no touch ([noTouches]): a window flagged untouchable instead is drawn at 80%
            // at most by Android (an overlay that can't be touched is never wholly solid), and the picture must be.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = (c.place.x * density).toInt() - pad
            y = (c.place.y * density).toInt() - pad
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setCanPlayMoveAnimation(false)
            windowAnimations = R.style.NoWindowAnimation
            title = "Talk picture"
        }
        frame.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) = noTouches(v)
            override fun onViewDetachedFromWindow(v: android.view.View) = Unit
        })
        return try {
            wm.addView(frame, params)
            o.start()
            rest = frame
            restOwner = o
            true
        } catch (e: Exception) {
            Log.w(TAG, "can't show the picture", e)
            o.stop()
            false
        }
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

    /** Room round the picture in its window for its shadow. */
    private const val PAD_DP = 28f

    /** In the small window: coming in (94% to 100%, fading in, on the drawer's clock), then still. */
    @Composable
    private fun Resting(c: Centre) {
        var now by remember { mutableLongStateOf(0L) }
        LaunchedEffect(c) {
            // Its first frame is drawn wholly clear; the clock starts then.
            withFrameMillis { }
            begun(c)
            while (true) {
                withFrameMillis { now = SystemClock.uptimeMillis() }
                if (now >= c.shownAt + c.arriveMs) break
            }
        }
        val t = if (now == 0L) 0f else FloatingPicture.arrived(now, c.shownAt, c.arriveMs)
        // The drawer's own curve as it comes down (OverlayArrival: decelerating, 1.5).
        val e = 1f - Math.pow((1f - t).toDouble(), 3.0).toFloat()
        val s = FloatingPicture.scaleIn(e)
        Box(Modifier.fillMaxSize().padding(PAD_DP.dp).testTag("quick-picture-centre")) {
            Box(Modifier.fillMaxSize().graphicsLayer { scaleX = s; scaleY = s; alpha = e }) {
                Card(c.message, c.item, c.more, FloatingPicture.CENTRE_CORNER, FloatingPicture.CENTRE_SHADOW, line = 1f)
            }
        }
    }

    /**
     * In the drawer's window, over the drawer: the picture from where it rests to its bubble, place, size, corners and
     * shadow together on the app's ease; at the end it is exactly its bubble, which takes its place.
     */
    @Composable
    fun Flyer() {
        val c = centre.value ?: return
        if (!handing.value) return
        val left = leftAt.value
        var now by remember(c) { mutableLongStateOf(SystemClock.uptimeMillis()) }
        LaunchedEffect(c, left) {
            if (left == null) return@LaunchedEffect
            while (true) {
                withFrameMillis { now = SystemClock.uptimeMillis() }
                if (now >= left + FloatingPicture.HOME_MS) {
                    landed(c)
                    break
                }
            }
        }
        val view = LocalView.current
        val density = view.resources.displayMetrics.density
        val at = IntArray(2).also { view.getLocationOnScreen(it) }
        val from = c.place.copy(x = c.place.x - at[0] / density, y = c.place.y - at[1] / density)
        val b = bubbles[c.id]
        val to = b?.let { FloatingPicture.Place(it[0] / density, it[1] / density, it[2] / density, it[3] / density) }
        val t = left?.let { FloatingPicture.homing(now, it) } ?: 0f
        val look = FloatingPicture.flight(from, to ?: from, t)
        val p = look.place
        // Placed by the screen's own left and top, whatever the language (absolute, not from the start edge).
        Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.AbsoluteAlignment.TopLeft) {
        Box(
            Modifier.absoluteOffset(p.x.dp, p.y.dp).size(p.w.dp, p.h.dp)
                // No bubble to go to (scrolled away): it fades where it is.
                .graphicsLayer { alpha = if (to == null) 1f - t else 1f }
                .testTag("quick-picture-flying"),
        ) {
            Card(c.message, c.item, c.more, look.corner, look.shadow, line = 1f - t)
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

    /** Where the centre may be: the screen, the drawer's bottom once it has arrived, the navigation bar's top (px). */
    class Room(val width: Int, val drawerBottom: Int, val navTop: Int, val density: Float)
}
