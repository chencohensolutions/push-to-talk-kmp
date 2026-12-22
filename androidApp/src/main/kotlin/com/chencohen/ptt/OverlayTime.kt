package com.chencohen.ptt

import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Choreographer
import android.view.Display
import android.view.View
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.lifecycle.LifecycleOwner
import com.chencohen.ptt.talk.live.OwnTime

/**
 * The frames of Talk's windows over other apps (shared [OwnTime], 2026-12-22): Samsung stops the display's frames
 * (Choreographer's callbacks) for an app about 4 s after its last screen is left, and Compose and every ValueAnimator
 * run on them, so a pill opened in the background stood still on its entrance's first frame. Drawing itself goes on
 * (a window's layout and draw), only the moves need their time from here: [keepsTime] for a window's Compose content,
 * [startKept] for an animator, [glideTo] for a view's slide or fade, [post] for a frame. On other phones, and while Talk
 * is in front, they are the display's frames as ever. Main thread.
 */
internal object OverlayTime {
    private const val TAG = "OverlayTime"
    private val main = Handler(Looper.getMainLooper())
    private var display: Display? = null
    private var said = false

    private val onSystem = Choreographer.FrameCallback {
        if (said) {
            said = false
            Log.i(TAG, "the display's frames come again")
        }
        time.system(it)
    }
    private val onOwn = object : Runnable {
        override fun run() {
            // The screen is off (or dimmed to its clock): nobody sees a frame, so they wait for it.
            if (display?.state.let { it != null && it != Display.STATE_ON && it != Display.STATE_UNKNOWN }) {
                main.postDelayed(this, SCREEN_OFF_MS)
                return
            }
            time.own(System.nanoTime())
            if (time.stopped && !said) {
                said = true
                Log.i(TAG, "the display's frames don't come: our own from now on")
            }
        }
    }
    private val time: OwnTime = OwnTime(
        askSystem = {
            Choreographer.getInstance().run {
                removeFrameCallback(onSystem)
                postFrameCallback(onSystem)
            }
        },
        askOwn = { main.postDelayed(onOwn, it) },
        dropOwn = { main.removeCallbacks(onOwn) },
        period = { (1000f / (display?.refreshRate?.takeIf { it > 1f } ?: 60f)).toLong().coerceIn(4L, 33L) },
    )
    private const val SCREEN_OFF_MS = 500L

    /** The screen it keeps time for: how fast it draws, and whether it is on. Once, before anything floats. */
    fun begin(context: Context) {
        if (display == null) display = context.applicationContext.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
    }

    /** [frame] at the next frame, the display's or our own: its time, and which. */
    fun post(frame: (nanos: Long, own: Boolean) -> Unit) = time.post(frame)

    /** Compose's clock over [post]. */
    private class Clock : MonotonicFrameClock {
        private var asked = false
        private val frames: BroadcastFrameClock = BroadcastFrameClock { if (Looper.myLooper() == Looper.getMainLooper()) ask() else main.post { ask() } }

        private fun ask() {
            if (asked) return
            asked = true
            post { nanos, _ ->
                asked = false
                frames.sendFrame(nanos)
                // Asked for from inside the frame, before it was over.
                if (frames.hasAwaiters) ask()
            }
        }

        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = frames.withFrameNanos(onFrame)
    }

    /**
     * This window's Compose content runs on [post]'s frames; [owner] is the window's lifecycle. Before the window is
     * added, once: the content ends as its view leaves the window, as it would with Compose's own.
     */
    @OptIn(ExperimentalComposeUiApi::class)
    fun ComposeView.keepsTime(owner: LifecycleOwner) {
        begin(context)
        setParentCompositionContext(createLifecycleAwareWindowRecomposer(AndroidUiDispatcher.Main + Clock(), owner.lifecycle))
    }

    /** As start(), and its frames go on when the display's don't come. */
    fun ValueAnimator.startKept() {
        val from = System.nanoTime()
        start()
        fun next() {
            if (!isStarted) return
            post { nanos, own ->
                if (isStarted && own) {
                    // The system's animation speed counts, as in Android's own frames.
                    val scale = ValueAnimator.getDurationScale()
                    val at = if (scale <= 0f) duration else ((nanos - from) / 1_000_000 / scale).toLong()
                    if (at >= duration) end() else currentPlayTime = at.coerceAtLeast(0L)
                }
                next()
            }
        }
        next()
    }

    /** As animate() to [y] (translationY) and [alpha] (null: as it is), with [end] once there (not when stopped). */
    fun View.glideTo(y: Float? = null, alpha: Float? = null, ms: Long, ease: TimeInterpolator? = null, end: () -> Unit = {}) {
        stopGlide()
        val fromY = translationY
        val fromAlpha = this.alpha
        val move = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            ease?.let { interpolator = it }
            addUpdateListener { a ->
                val t = a.animatedValue as Float
                y?.let { translationY = fromY + (it - fromY) * t }
                alpha?.let { this@glideTo.alpha = fromAlpha + (it - fromAlpha) * t }
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) { if (!cancelled) end() }
            })
        }
        setTag(R.id.overlay_glide, move)
        move.startKept()
    }

    /** [glideTo] stops where it is. */
    fun View.stopGlide() {
        (getTag(R.id.overlay_glide) as? ValueAnimator)?.cancel()
        setTag(R.id.overlay_glide, null)
    }
}
