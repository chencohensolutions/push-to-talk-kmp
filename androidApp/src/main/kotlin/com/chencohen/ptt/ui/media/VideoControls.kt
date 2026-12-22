package com.chencohen.ptt.ui.media

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.chencohen.ptt.R
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import kotlinx.coroutines.delay

/**
 * The video shown's controls, Journal's (2026-12-11, hen: "play the video the same way journal app is playing ... take
 * the player ui"): one slim row with play or pause, where it is, a bar to move it, how long it is, and sound on or off.
 * Journal's VideoControls, SlimSeekBar and formatClock (journal-client-kmp ViewerScreen.kt), kept recognisable.
 */
@Composable
internal fun VideoControls(player: Player, muted: Boolean, onToggleMute: () -> Unit, modifier: Modifier = Modifier) {
    var position by remember(player) { mutableLongStateOf(player.currentPosition) }
    var duration by remember(player) { mutableLongStateOf(player.duration.coerceAtLeast(0L)) }
    var playingNow by remember(player) { mutableStateOf(player.isPlaying || player.playWhenReady) }
    var dragging by remember(player) { mutableStateOf<Float?>(null) }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            duration = player.duration.coerceAtLeast(0L)
            playingNow = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            delay(VIDEO_CONTROLS_TICK_MILLIS)
        }
    }
    PlayerRow { Row(modifier.fillMaxWidth().height(32.dp).testTag("viewer_video_controls"), verticalAlignment = Alignment.CenterVertically) {
        SmallControl(
            if (playingNow) LibraryIcons.Pause else LibraryIcons.Play,
            stringResource(if (playingNow) R.string.media_video_pause else R.string.media_video_play),
        ) {
            if (playingNow) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                player.play()
            }
            playingNow = player.playWhenReady
        }
        Text(formatClock(dragging?.toLong() ?: position), color = Color.White, style = LibraryType.Tiny)
        val length = duration.toFloat().coerceAtLeast(1f)
        SlimSeekBar(
            fraction = ((dragging ?: position.toFloat()) / length).coerceIn(0f, 1f),
            onDrag = { dragging = it * length },
            onDone = {
                dragging?.let { player.seekTo(it.toLong()); position = it.toLong() }
                dragging = null
            },
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
        )
        Text(formatClock(duration), color = Color.White.copy(alpha = 0.8f), style = LibraryType.Tiny)
        SmallControl(
            if (muted) LibraryIcons.SpeakerOff else LibraryIcons.Speaker,
            stringResource(if (muted) R.string.media_clip_unmute else R.string.media_clip_mute),
            Modifier.padding(start = 4.dp),
            onClick = onToggleMute,
        )
    } }
}

/** A video player's [content] from left to right in every language: play, where it is, the bar, how long it is. */
@Composable
internal fun PlayerRow(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)

/** A small white icon button of the video controls (32 dp, the icon 18 dp). */
@Composable
private fun SmallControl(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.size(32.dp).clip(CircleShape).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(18.dp))
    }
}

/**
 * A thin seek bar: a 3 dp line, the part played white ([color]), a 10 dp dot where it is. The whole row's height takes
 * the finger: a tap or a drag moves along it ([onDrag], 0 to 1), letting go seeks ([onDone]). Also under a video
 * bubble in the chat (2026-12-20, hen's B), in the bubble's ink. From left to right in every language, as its row is
 * ([PlayerRow]; 2026-12-22, hen: "the seeker should be left to right always even in Hebrew").
 */
@Composable
internal fun SlimSeekBar(fraction: Float, onDrag: (Float) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier, color: Color = Color.White, tag: String = "viewer_video_seek") {
    val drag by rememberUpdatedState(onDrag)
    val done by rememberUpdatedState(onDone)
    Canvas(
        modifier.fillMaxHeight().testTag(tag).pointerInput(Unit) {
            fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                drag(at(down.position.x))
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    drag(at(change.position.x))
                    change.consume()
                }
                done()
            }
        },
    ) {
        val line = 3.dp.toPx()
        val y = size.height / 2
        val x = size.width * fraction
        drawLine(color.copy(alpha = 0.3f), Offset(0f, y), Offset(size.width, y), strokeWidth = line, cap = StrokeCap.Round)
        drawLine(color, Offset(0f, y), Offset(x, y), strokeWidth = line, cap = StrokeCap.Round)
        drawCircle(color, radius = 5.dp.toPx(), center = Offset(x, y))
    }
}

/** How often the video controls read where the video is. */
private const val VIDEO_CONTROLS_TICK_MILLIS = 250L

/** "1:05", "12:40", "1:02:03". */
private fun formatClock(millis: Long): String {
    val seconds = millis / 1000
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
