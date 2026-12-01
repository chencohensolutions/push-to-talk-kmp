package com.chencohen.ptt

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.PixelFormat
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import com.chencohen.ptt.messaging.FloatingBubbles
import com.chencohen.ptt.ui.TalkTheme

/**
 * The floating chat's top part (2026-12-01, hen: no card behind the messages): the name pill and up to four bubbles,
 * each in a window of its own, only as big as itself, so the app in use takes the touches beside and between them
 * (Android drops a touch that reaches another app through an overlay window's frame, whatever is drawn there). They
 * move as one: one animator, placing every window on each of its frames, from where all are to where all rest
 * (FloatingBubbles.move). What each draws is [content]; where they rest and which fit is shared (FloatingBubbles).
 */
internal class QuickReplyBubbles(
    private val context: Context,
    /** Sets a Compose lifecycle on a window's root view. */
    private val dress: (android.view.View) -> Unit,
    private val content: @Composable (key: String) -> Unit,
    /** A finger went down on one of them. */
    private val touched: () -> Unit,
    /** The pill was tapped. */
    private val tapped: () -> Unit,
    /** The pill is pulled up by dy pixels so far (negative); done: let go. */
    private val pulled: (dy: Float, done: Boolean) -> Unit,
    /** Where the stack rests now: its top and bottom on the screen. */
    private val rests: (top: Int, bottom: Int) -> Unit,
) {
    private class Item(val key: String, val frame: FrameLayout, val view: ComposeView, val params: WindowManager.LayoutParams) {
        var height = 0
        var pose: FloatingBubbles.Pose? = null
    }

    private val wm = context.getSystemService(WindowManager::class.java)
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density
    private val items = LinkedHashMap<String, Item>()
    /** The pill's key first, then the messages' ids, oldest first. */
    private var wanted = listOf<String>()
    private var right: (String) -> Boolean = { false }
    private var top = 0
    private var bottom = 0
    private var moving: ValueAnimator? = null
    private var moves = emptyList<FloatingBubbles.Move>()
    private var gone = false

    /** Before the arrival: nothing shows until [arrive]; [ready] is told once every piece is measured. */
    private var held = true
    private var ready: (() -> Unit)? = null

    /** All of them together: pulled up by a finger, still on the way in or out, and how solid. */
    private var pull = 0f
    private var shift = 0f
    private var veil = 1f
    private var solid = 1f
    private var untouchable = false

    /** The stack's resting top and bottom, in screen pixels. */
    var restTop = 0
        private set
    var restBottom = 0
        private set

    private fun px(dp: Float) = (dp * density).toInt()

    /** Calls [then] once all the pieces asked for ([show]) are measured. */
    fun whenReady(then: () -> Unit) {
        ready = then
        plan()
    }

    /** The pieces to show: the pill, then [messages] (oldest first); [onRight] says which sit against the right edge. */
    fun show(messages: List<String>, onRight: (String) -> Boolean) {
        if (gone) return
        val next = listOf(PILL) + messages
        right = onRight
        val sidesChanged = items.values.map { it.key }.filter { it != PILL && it in next }.any { gravityOf(it) != items.getValue(it).params.gravity }
        if (next == wanted && !sidesChanged) return
        wanted = next
        next.forEach { key ->
            val item = items[key] ?: add(key) ?: return@forEach
            val gravity = gravityOf(key)
            if (item.params.gravity != gravity) {
                item.params.gravity = gravity
                update(item)
            }
        }
        plan()
    }

    /** The room: from [top] down to [bottom] on the screen. */
    fun bounds(top: Int, bottom: Int) {
        if (top == this.top && bottom == this.bottom) return
        this.top = top
        this.bottom = bottom
        plan()
    }

    private fun gravityOf(key: String): Int =
        Gravity.TOP or if (key == PILL) Gravity.CENTER_HORIZONTAL else if (right(key)) Gravity.RIGHT else Gravity.LEFT

    private fun add(key: String): Item? {
        val view = ComposeView(context).apply {
            dress(this)
            setContent { TalkTheme { content(key) } }
        }
        val frame = object : FrameLayout(context) {
            private var downY = 0f
            private var dragging = false

            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    ownDownAt = SystemClock.uptimeMillis()
                    touched()
                }
                if (key != PILL) return super.dispatchTouchEvent(event)
                // The pill's own touches, by the screen's coordinates: its window moves under the finger.
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downY = event.rawY
                        dragging = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!dragging && downY - event.rawY > ViewConfiguration.get(context).scaledTouchSlop) dragging = true
                        if (dragging) pulled(minOf(0f, event.rawY - downY), false)
                    }
                    MotionEvent.ACTION_UP -> {
                        if (dragging) pulled(minOf(0f, event.rawY - downY), true)
                        else if (kotlin.math.abs(event.rawY - downY) <= ViewConfiguration.get(context).scaledTouchSlop) tapped()
                    }
                    MotionEvent.ACTION_CANCEL -> if (dragging) pulled(0f, true)
                }
                return true
            }
        }
        dress(frame)
        frame.addView(view)
        view.alpha = 0f
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Never the keys; past the screen's top edge on the way in and out.
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = gravityOf(key)
            x = if (key == PILL) 0 else px(EDGE_DP - PAD_SIDE_DP)
            y = PARKED
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setCanPlayMoveAnimation(false)
            windowAnimations = R.style.NoWindowAnimation
            title = "Talk quick reply bubble"
        }
        val item = Item(key, frame, view, params)
        frame.addOnLayoutChangeListener { _, _, t, _, b, _, _, _, _ ->
            val height = b - t - px(PAD_TOP_DP) - px(PAD_BOTTOM_DP)
            if (height > 0 && height != item.height) {
                item.height = height
                frame.post { plan() }
            }
        }
        return try {
            wm.addView(frame, params)
            items[key] = item
            item
        } catch (e: Exception) {
            android.util.Log.w("QuickReply", "can't show a bubble", e)
            null
        }
    }

    /** One move from where everything is to where it rests now, once all that is wanted is measured. */
    private fun plan() {
        if (gone || top <= 0 && bottom <= 0) return
        val pieces = wanted.map { key -> FloatingBubbles.Piece(key, items[key]?.height ?: 0) }
        if (pieces.isEmpty() || pieces.any { it.height <= 0 }) return
        val rest = FloatingBubbles.rest(pieces, top, px(GAP_DP), bottom)
        restTop = rest.first().second
        restBottom = rest.last().let { it.second + it.first.height }
        rests(restTop, restBottom)
        if (held) {
            // Resting at once, unseen, for the arrival to bring in.
            rest.forEach { (piece, y) -> items[piece.key]?.pose = FloatingBubbles.Pose(y.toFloat(), 1f) }
            ready?.let { ready = null; it() }
            return
        }
        val now = items.values.mapNotNull { item -> item.pose?.let { item.key to it } }.toMap()
        val next = FloatingBubbles.move(now, rest, px(ENTER_DP).toFloat())
        // Nothing to move.
        if (next.all { !it.leaves && it.from == it.to } && moving == null) {
            settle(next)
            return
        }
        moving?.cancel()
        moves = next
        step(0f)
        moving = animate(MOVE_MS, PathInterpolator(0.2f, 0f, 0f, 1f), ::step) { settle(moves) }
    }

    private fun step(t: Float) {
        moves.forEach { move ->
            val item = items[move.key] ?: return@forEach
            item.pose = move.at(t)
            place(item)
        }
    }

    /** The move is done: what left goes (or waits out of sight for room). */
    private fun settle(done: List<FloatingBubbles.Move>) {
        moving = null
        done.forEach { move ->
            val item = items[move.key] ?: return@forEach
            if (!move.leaves) {
                item.pose = move.to
            } else if (move.key in wanted) {
                item.pose = null
            } else {
                remove(item)
                return@forEach
            }
            place(item)
        }
        // Wanted no more, never shown.
        items.values.filter { it.key !in wanted && it.pose == null }.forEach { remove(it) }
    }

    private fun place(item: Item) {
        val pose = item.pose
        val y = if (pose == null) PARKED else (pose.y + pull + shift).toInt() - px(PAD_TOP_DP)
        item.view.alpha = if (pose == null) 0f else pose.alpha * veil * solid
        val idle = pose == null || untouchable || held
        val flags = if (idle) item.params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        else item.params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        if (item.params.y == y && item.params.flags == flags) return
        item.params.y = y
        item.params.flags = flags
        update(item)
    }

    private fun placeAll() = items.values.forEach { place(it) }

    private fun update(item: Item) {
        runCatching { wm.updateViewLayout(item.frame, item.params) }
    }

    private fun remove(item: Item) {
        items.remove(item.key)
        runCatching { wm.removeView(item.frame) }
    }

    /**
     * All come down from above the screen's top edge together, in [ms], untouchable and a little see-through until
     * [OverlayArrival.LOCK_MS], as the bottom bar's arrival (the caller starts both at once).
     */
    fun arrive(ms: Long) {
        if (!held || gone) return
        ready = null
        held = false
        untouchable = true
        solid = OverlayArrival.LOCKED_ALPHA
        val from = -restBottom.toFloat() - px(PAD_BOTTOM_DP)
        shift = from
        // Not measured yet (a slow frame): they come in as new ones do.
        if (items.values.none { it.pose != null }) shift = 0f
        placeAll()
        if (shift != 0f) animate(ms, DecelerateInterpolator(1.5f), { t -> shift = from * (1f - t); placeAll() }) { }
        main.postDelayed({
            if (gone) return@postDelayed
            untouchable = false
            placeAll()
            animate(150, DecelerateInterpolator(), { t -> solid = OverlayArrival.LOCKED_ALPHA + (1f - OverlayArrival.LOCKED_ALPHA) * t; placeAll() }) { }
        }, OverlayArrival.LOCK_MS)
        plan()
    }

    /** Shown at once where they rest, without an arrival (back from the chat: the grow move brings them in). */
    fun stand() {
        if (gone) return
        held = false
        plan()
    }

    /** How solid they all are (the grow move into the chat takes them out, and back). */
    fun veil(alpha: Float) {
        if (alpha == veil) return
        veil = alpha
        placeAll()
    }

    /** Pulled up by [dy] pixels (negative) by a finger. */
    fun pull(dy: Float) {
        pull = dy
        placeAll()
    }

    /** Let go before the end: back down. */
    fun letGo(ms: Long) {
        val from = pull
        animate(ms, DecelerateInterpolator(), { t -> pull(from * (1f - t)) }) { }
    }

    /** Everything goes up and away through the screen's top edge, in [ms]. */
    fun leave(ms: Long) {
        moving?.cancel()
        moving = null
        // Still touchable: Android thins an untouchable overlay, which would show as a dimming before the move.
        val distance = restBottom + pull + px(PAD_BOTTOM_DP)
        animate(ms, AccelerateInterpolator(), { t -> shift = -distance * t; placeAll() }) { }
    }

    /** The windows go. */
    fun destroy() {
        if (gone) return
        gone = true
        ready = null
        moving?.cancel()
        moving = null
        items.values.toList().forEach { remove(it) }
    }

    private fun animate(ms: Long, ease: android.animation.TimeInterpolator, each: (Float) -> Unit, done: () -> Unit): ValueAnimator =
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            interpolator = ease
            addUpdateListener { if (!gone) each(it.animatedValue as Float) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (!cancelled && !gone) done()
                }
            })
            start()
        }

    /** When a finger last went down on one of them (SystemClock.uptimeMillis). */
    var ownDownAt = 0L
        private set

    companion object {
        const val PILL = "pill"
        /** The room each window leaves round its bubble for the shadow: little, since a touch there is the window's. */
        const val PAD_SIDE_DP = 5f
        const val PAD_TOP_DP = 1f
        const val PAD_BOTTOM_DP = 4f
        /** Between bubbles, and from the screen's sides. */
        const val GAP_DP = 8f
        const val EDGE_DP = 12f
        /** A new bubble glides down this far into its place. */
        private const val ENTER_DP = 24f
        private const val MOVE_MS = 300L
        /** Out of sight, above any screen. */
        private const val PARKED = -20_000
    }
}
