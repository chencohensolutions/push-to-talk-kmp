package com.chencohen.ptt.ui.media

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.chencohen.ptt.media.VideoTurns

/**
 * Which video of a chat plays by itself now, in silence ([VideoTurns]): pushes, shared videos and films of Film live
 * alike. A video is known by its seat, as the same one can stand twice in a chat.
 */
internal class VideoAutoplay {
    private val turns = VideoTurns()

    /** The chat's list on the screen, and how much of its bottom is under what floats there. */
    var viewport: Rect? = null
        set(value) {
            if (field == value) return
            field = value
            look()
        }
    var under = 0
        set(value) {
            if (field == value) return
            field = value
            look()
        }

    /** Where each video is: its top and its bottom. */
    private val places = HashMap<Any, Pair<Float, Float>>()

    var current by mutableStateOf<Any?>(null)
        private set

    private fun tell() { if (current !== turns.current) current = turns.current }

    fun seen(seat: Any, at: LayoutCoordinates) {
        if (at.isAttached) {
            val top = at.positionInWindow().y
            places[seat] = top to top + at.size.height
        } else places.remove(seat)
        look(seat)
        tell()
    }

    private fun look(seat: Any) {
        val view = viewport ?: return
        val (top, bottom) = places[seat] ?: return turns.seen(seat, 0f, Float.MAX_VALUE)
        turns.seen(seat, VideoTurns.share(top, bottom, view.top, view.bottom - under), top)
    }

    /** The room changed around them, with none of them moved: the keyboard went. */
    private fun look() {
        places.keys.toList().forEach(::look)
        tell()
    }

    fun says(seat: Any, now: VideoTurns.Is) { turns.says(seat, now); tell() }

    fun gone(seat: Any) { places.remove(seat); turns.gone(seat); tell() }

    /** Nothing plays by itself under the full screen, or with the app left. */
    @Composable
    fun Watched() {
        val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
        val on = resumed && covers == 0
        LaunchedEffect(on) { turns.active = on; tell() }
    }

    companion object {
        private var covers by mutableIntStateOf(0)

        /** What this is composed in covers the chat: the full screen. */
        @Composable
        fun Covered() = DisposableEffect(Unit) {
            covers++
            onDispose { covers-- }
        }
    }
}

internal val LocalVideoAutoplay = staticCompositionLocalOf<VideoAutoplay?> { null }

/** Tells [turns] how much of the picture this fills is on the screen, for [seat]. */
@Composable
internal fun BoxScope.Watch(turns: VideoAutoplay, seat: Any) {
    DisposableEffect(turns, seat) { onDispose { turns.gone(seat) } }
    Box(Modifier.matchParentSize().onGloballyPositioned { turns.seen(seat, it) })
}
