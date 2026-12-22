package com.chencohen.ptt.ui.contacts

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.media.SeekPicture
import com.chencohen.ptt.talk.NowPlaying
import com.chencohen.ptt.ui.media.PushFrames
import com.chencohen.ptt.ui.media.VideoDeck
import com.chencohen.ptt.ui.media.VideoFrames
import com.chencohen.ptt.ui.media.VideoNow
import com.chencohen.ptt.ui.media.rememberSeeking
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.talk.InlineVideoFrames
import com.chencohen.ptt.ui.talk.TalkVideoView
import kotlinx.coroutines.delay

/**
 * A push's video on the whole screen, over its chat, with the controls every video has there ([VideoDeck]; hen,
 * 2026-12-22). A tap hides and shows them, ✕ and Back close it, and it closes by itself once it was played. One still
 * being said has none: a tap closes it.
 */
@Composable
internal fun PushFullScreen(id: String, lengthMs: Long, playing: NowPlaying?, playFrom: (String, Long) -> Unit, stop: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val now = playing?.takeIf { it.clip == id }
    // Where it was paused; what plays is gone from Talk meanwhile.
    var stands by remember(id) { mutableStateOf<Long?>(null) }
    LaunchedEffect(now == null, stands) {
        if (now != null || stands != null) return@LaunchedEffect
        // Moved to another place it stops for a moment first.
        delay(400)
        close()
    }
    var said by remember(id) { mutableStateOf(false) }
    if (now?.live == true) said = true
    val deck = !said && lengthMs > 0
    var bars by remember(id) { mutableStateOf(true) }
    var touches by remember(id) { mutableIntStateOf(0) }
    val seeking = rememberSeeking(id)
    LaunchedEffect(bars, touches, seeking.held, stands) {
        if (!bars || seeking.held || stands != null) return@LaunchedEffect
        if (context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.isTouchExplorationEnabled == true) return@LaunchedEffect
        delay(3_000)
        bars = false
    }
    val frames by produceState<VideoFrames?>(null, id, deck) {
        if (deck) value = InlineVideoFrames.load(context, id).takeIf { it.isNotEmpty() }?.let { PushFrames(it) }
    }
    // Paused: the picture it stands at.
    val still by produceState<Bitmap?>(null, frames, stands) { value = stands?.let { frames?.at(it) } }
    val shown by animateFloatAsState(if (bars && deck) 1f else 0f, tween(200), label = "push bars")
    val end = { stop(); close() }
    Box(
        Modifier.fillMaxSize().background(Color.Black).clickable(remember { MutableInteractionSource() }, indication = null) { if (deck) bars = !bars else end() }.testTag("push-full"),
        contentAlignment = Alignment.Center,
    ) {
        TalkVideoView(Modifier.fillMaxSize(), cover = false)
        if (stands != null) still?.let { Image(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize().background(Color.Black), contentScale = ContentScale.Fit) }
        if (shown == 0f) return@Box
        val label = stringResource(R.string.media_back)
        Box(
            Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp).size(48.dp).graphicsLayer { alpha = shown }.clip(CircleShape)
                .clickable(role = Role.Button, onClickLabel = label, onClick = end).testTag("push-full-close"),
            contentAlignment = Alignment.Center,
        ) { Icon(LibraryIcons.Close, label, tint = Color.White) }
        val at = stands ?: now?.playedMs ?: 0L
        fun go(ms: Long) {
            touches++
            if (stands != null) stands = ms else playFrom(id, ms)
        }
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().graphicsLayer { alpha = shown }
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA000000))))
                .navigationBarsPadding().padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
        ) {
            VideoDeck(
                VideoNow(on = stands == null, at = at, length = lengthMs), seeking,
                toggle = {
                    touches++
                    val from = stands
                    if (from == null) {
                        stands = at
                        stop()
                    } else {
                        playFrom(id, from)
                        stands = null
                    }
                },
                seek = { go((it * lengthMs).toLong()) },
                skip = { by -> SeekPicture.skip(at, by, lengthMs, going = false)?.let(::go) },
                frames = frames, playTag = "push-full-play", seekTag = "push-full-seek",
            )
        }
    }
}
