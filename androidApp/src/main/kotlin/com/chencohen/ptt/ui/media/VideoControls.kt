package com.chencohen.ptt.ui.media

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.chencohen.ptt.R
import com.chencohen.ptt.media.SeekPicture
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.util.Elapsed
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged

/*
 * A video's controls, the same for a shared video, a push and a live film (hen, 2026-12-22, project files video-player/,
 * A "one row, one deck"): one row under its picture in the chat ([VideoRow]), and a deck at the thumb on the full screen
 * ([VideoDeck]). Both run from left to right in every language (hen: "the seeker should be left to right always even in
 * Hebrew"). They only show a [VideoNow] and say what was tapped: whose player it is, is their caller's.
 */

/** Live's teal in both themes, dark enough for white words, and its words where nothing is behind them. */
internal val LiveFill = Color(0xFF1E5F59)
internal val LiveInk = Color(0xFFD9F5F1)
private val LiveWords = Color(0xFF7FD1C7)

/** Where a video is now. */
internal data class VideoNow(
    /** It plays, or will as soon as it can. */
    val on: Boolean,
    val at: Long,
    /** 0: not known yet. */
    val length: Long,
    /** It waits for what it plays. */
    val loading: Boolean = false,
    /** It stands at a moment of its own, not at its start: that moment is shown. */
    val begun: Boolean = on || at > 0,
    /** How far it is read ahead, 0 to 1. */
    val loaded: Float = 0f,
    val marks: List<Long> = emptyList(),
    val live: Live = Live.NO,
) {
    /** A film: over, or still filmed and watched as it happens, or somewhere before. */
    enum class Live { NO, NOW, BEHIND }

    val fraction: Float get() = if (live == Live.NOW) 1f else if (length <= 0) 0f else (at.toFloat() / length).coerceIn(0f, 1f)
}

/** A finger on a video's bar. */
internal class Seeking {
    /** Where it is on the bar, 0 to 1; kept a moment after it let go, until the player is there. */
    var to by mutableStateOf<Float?>(null)
        private set
    var held by mutableStateOf(false)
        private set

    /** How many times it let go: a quick tap is over before anything saw it [held]. */
    var letGoes by mutableIntStateOf(0)
        private set

    fun drag(to: Float) {
        this.to = to
        held = true
    }

    fun letGo(seek: (Float) -> Unit) {
        held = false
        letGoes++
        to?.let(seek)
    }

    fun over() { if (!held) to = null }
}

@Composable
internal fun rememberSeeking(key: Any?): Seeking {
    val seeking = remember(key) { Seeking() }
    LaunchedEffect(seeking, seeking.held, seeking.letGoes) {
        if (seeking.held) return@LaunchedEffect
        delay(SETTLE_MS)
        seeking.over()
    }
    return seeking
}

/** [player]'s own place, read as it plays. [ended] stands at the end. */
@Composable
internal fun videoNow(player: Player, marks: List<Long> = emptyList()): VideoNow {
    fun read() = VideoNow(
        on = player.playWhenReady && player.playbackState != Player.STATE_ENDED,
        at = player.currentPosition,
        length = player.duration.coerceAtLeast(0L),
        loading = player.playWhenReady && player.playbackState == Player.STATE_BUFFERING,
        begun = true,
        loaded = player.duration.let { if (it > 0) (player.bufferedPosition.toFloat() / it).coerceIn(0f, 1f) else 0f },
        marks = marks,
    )
    val now by produceState(read(), player, marks) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) { value = read() }
        }
        player.addListener(listener)
        try {
            while (true) {
                value = read()
                delay(TICK_MS)
            }
        } finally {
            player.removeListener(listener)
        }
    }
    return now
}

/** Plays or pauses [player]; from its start once it ended. */
internal fun toggleVideo(player: Player) {
    if (player.playWhenReady && player.playbackState != Player.STATE_ENDED) return player.pause()
    if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
    player.play()
}

/** A video player's [content] from left to right in every language. */
@Composable
internal fun PlayerRow(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)

/**
 * The one row under a video in the chat: Play or Pause, where it is, the bar, how long it is, then Live for a film still
 * filmed or [sound] (null: none) on or off. [narrow]: under a small picture, where it is takes the length's place.
 */
@Composable
internal fun VideoRow(
    now: VideoNow,
    seeking: Seeking,
    ink: Color,
    toggle: () -> Unit,
    seek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    toLive: () -> Unit = {},
    sound: Boolean? = null,
    turnSound: () -> Unit = {},
    narrow: Boolean = false,
    playTag: String = "video-play",
    seekTag: String = "video-seek",
) = PlayerRow {
    Row(modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        PlayDisc(now, ink, ink.copy(alpha = 0.17f), touch = 40.dp, disc = 32.dp, playTag, toggle)
        val moved = seeking.to != null || now.begun
        val at = @Composable { Text(clock(seeking.to?.let { (it * now.length).toLong() } ?: now.at), color = ink, style = LibraryType.Tiny, maxLines = 1) }
        if (moved && !narrow) at()
        SeekBar(now, seeking, seek, Modifier.weight(1f).fillMaxHeight().padding(horizontal = 10.dp), ink, tag = seekTag)
        when {
            now.live == VideoNow.Live.NOW -> LiveNow(ink)
            now.live == VideoNow.Live.BEHIND -> ToLive(toLive, Modifier)
            moved && narrow -> at()
            now.length > 0 -> Text(clock(now.length), color = ink.copy(alpha = 0.7f), style = LibraryType.Tiny, maxLines = 1)
        }
        if (sound != null) Sound(sound, ink, 40.dp, Modifier, turnSound)
        else Spacer(Modifier.width(6.dp))
    }
}

/**
 * The full screen's controls: the bar with where it is and how long it is, and under it a large Play, 15 seconds back and
 * on, Live to go back to it, and the sound; one row on a phone lying on its side. While a finger is on the bar the rest
 * dims and a small picture of that moment rides over the finger, from [frames] (null: the time alone), of [shape].
 */
@Composable
internal fun VideoDeck(
    now: VideoNow,
    seeking: Seeking,
    toggle: () -> Unit,
    seek: (Float) -> Unit,
    skip: (Long) -> Unit,
    modifier: Modifier = Modifier,
    toLive: () -> Unit = {},
    sound: Boolean? = null,
    turnSound: () -> Unit = {},
    frames: VideoFrames? = null,
    shape: Float = 0f,
    playTag: String = "video-play",
    seekTag: String = "video-seek",
) = PlayerRow {
    val dim by animateFloatAsState(if (seeking.held) 0.3f else 1f, tween(120), label = "deck")
    var wide by remember { mutableFloatStateOf(0f) }
    var left by remember { mutableFloatStateOf(0f) }
    var bar by remember { mutableFloatStateOf(0f) }
    val at = @Composable { Text(clock(seeking.to?.let { (it * now.length).toLong() } ?: now.at), color = Color.White, style = LibraryType.Small, maxLines = 1) }
    val line = @Composable { m: Modifier ->
        Box(m.height(48.dp).onPlaced { left = it.positionInParent().x; bar = it.size.width.toFloat() }) {
            SeekBar(now, seeking, seek, Modifier.fillMaxSize(), Color.White, dot = 14.dp, tag = seekTag)
            if (seeking.held && now.length > 0) SeekPictureOver(seeking, now.length, frames, shape, bar, from = -left, to = wide - left)
        }
    }
    val length = @Composable {
        if (now.live == VideoNow.Live.NOW) LiveNow(Color.White)
        else if (now.length > 0) Text(clock(now.length), color = Color.White.copy(alpha = 0.8f), style = LibraryType.Small, maxLines = 1)
    }
    val turns: @Composable RowScope.() -> Unit = {
        Turn(LibraryIcons.TurnBack, stringResource(R.string.media_video_back)) { skip(-SeekPicture.SKIP_MS) }
        Turn(LibraryIcons.TurnOn, stringResource(R.string.media_video_on)) { skip(SeekPicture.SKIP_MS) }
    }
    val screen = LocalConfiguration.current
    if (screen.screenWidthDp > screen.screenHeightDp) {
        Row(modifier.fillMaxWidth().onPlaced { wide = it.size.width.toFloat() }, verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.alpha(dim), verticalAlignment = Alignment.CenterVertically) {
                PlayDisc(now, Color.Black, Color.White, touch = 48.dp, disc = 48.dp, playTag, toggle)
                turns()
            }
            Spacer(Modifier.width(8.dp))
            at()
            line(Modifier.weight(1f).padding(horizontal = 14.dp))
            length()
            Row(Modifier.alpha(dim).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (now.live == VideoNow.Live.BEHIND) ToLive(toLive, Modifier)
                if (sound != null) Sound(sound, Color.White, 48.dp, Modifier, turnSound)
            }
        }
    } else Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().onPlaced { wide = it.size.width.toFloat() }, verticalAlignment = Alignment.CenterVertically) {
            at()
            line(Modifier.weight(1f).padding(horizontal = 14.dp))
            length()
        }
        Row(Modifier.fillMaxWidth().alpha(dim), verticalAlignment = Alignment.CenterVertically) {
            PlayDisc(now, Color.Black, Color.White, touch = 56.dp, disc = 56.dp, playTag, toggle)
            Spacer(Modifier.width(8.dp))
            turns()
            Spacer(Modifier.weight(1f))
            if (now.live == VideoNow.Live.BEHIND) ToLive(toLive, Modifier.padding(end = 4.dp))
            if (sound != null) Sound(sound, Color.White, 48.dp, Modifier, turnSound)
        }
    }
}

/**
 * The shade behind the controls over a video on the whole screen: from a little over them, dark enough where the times and
 * the bar are for white to be read on a white picture (2026-12-22). [shown]: how much of them there is.
 */
internal fun Modifier.deckShade(shown: () -> Float): Modifier = graphicsLayer {
    alpha = shown()
    // Drawn over the box's own top, which a layer of its own would cut off.
    compositingStrategy = CompositingStrategy.ModulateAlpha
}.drawBehind {
    val over = 32.dp.toPx()
    val full = (over + 24.dp.toPx()) / (size.height + over)
    drawRect(
        Brush.verticalGradient(
            0f to Color.Transparent, full.coerceAtMost(1f) to Color(0x99000000), 1f to Color(0xB8000000),
            startY = -over, endY = size.height,
        ),
        Offset(0f, -over), Size(size.width, size.height + over),
    )
}

/** A small picture of the moment under the finger, over the bar, with its time; it stays on the screen as the dot nears its side. */
@Composable
private fun SeekPictureOver(seeking: Seeking, length: Long, frames: VideoFrames?, shape: Float, bar: Float, from: Float, to: Float) {
    val total by rememberUpdatedState(length)
    val picture by produceState<android.graphics.Bitmap?>(null, frames) {
        if (frames == null) return@produceState
        // The latest moment only: those the finger passed while one was read are skipped.
        snapshotFlow { seeking.to?.let { SeekPicture.moment((it * total).toLong(), total) } }.distinctUntilChanged().collect { ms ->
            if (ms != null) frames.at(ms)?.let { value = it }
        }
    }
    val at = seeking.to ?: return
    Column(
        Modifier.layout { measurable, constraints ->
            val placed = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0, maxWidth = androidx.compose.ui.unit.Constraints.Infinity, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
            layout(0, 0) { placed.place(SeekPicture.left(at * bar, placed.width.toFloat(), from, to).roundToInt(), -placed.height - 2.dp.roundToPx()) }
        }.testTag("video-seek-picture"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val corner = RoundedCornerShape(10.dp)
        picture?.let {
            val (w, h) = SeekPicture.size(if (shape > 0) shape else it.width.toFloat() / it.height)
            Image(
                remember(it) { it.asImageBitmap() }, null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(w.dp, h.dp).clip(corner).background(Color.Black).border(2.dp, Color.White, corner).testTag("video-seek-frame"),
            )
        }
        Text(clock((at * length).toLong()), color = Color.White, style = LibraryType.Small, maxLines = 1, modifier = Modifier.background(Color(0xC70F1413), corner).padding(horizontal = 10.dp, vertical = 4.dp))
    }
}

@Composable
private fun PlayDisc(now: VideoNow, ink: Color, fill: Color, touch: Dp, disc: Dp, tag: String, toggle: () -> Unit) {
    val label = stringResource(if (now.on) R.string.media_video_pause else R.string.media_video_play)
    // Each short wait would blink: the ring comes only for a longer one.
    var waits by remember { mutableStateOf(false) }
    LaunchedEffect(now.loading) {
        if (now.loading) delay(RING_MS)
        waits = now.loading
    }
    Box(Modifier.size(touch).clip(CircleShape).testTag(tag).clickable(role = Role.Button, onClickLabel = label, onClick = toggle), contentAlignment = Alignment.Center) {
        Box(Modifier.size(disc).background(fill, CircleShape), contentAlignment = Alignment.Center) {
            if (waits) CircularProgressIndicator(Modifier.size(disc * 0.56f), color = ink, strokeWidth = 2.dp)
            else Icon(if (now.on) LibraryIcons.Pause else LibraryIcons.Play, label, tint = ink, modifier = Modifier.size(disc * 0.5f))
        }
    }
}

/** 15 seconds back or on. */
@Composable
private fun Turn(icon: ImageVector, label: String, onClick: () -> Unit) =
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(32.dp))
        Text("${SeekPicture.SKIP_MS / 1000}", color = Color.White, style = LibraryType.Tiny.copy(fontSize = 9.sp, lineHeight = 9.sp), modifier = Modifier.offset(y = 1.5.dp))
    }

@Composable
private fun Sound(on: Boolean, ink: Color, touch: Dp, modifier: Modifier, turn: () -> Unit) {
    val label = stringResource(if (on) R.string.media_clip_mute else R.string.media_clip_unmute)
    Box(modifier.size(touch).clip(CircleShape).testTag("video-sound").clickable(role = Role.Button, onClickLabel = label, onClick = turn), contentAlignment = Alignment.Center) {
        Icon(if (on) LibraryIcons.Speaker else LibraryIcons.SpeakerOff, label, tint = ink, modifier = Modifier.size(20.dp))
    }
}

/** Words, not a button: what plays is live. */
@Composable
private fun LiveNow(ink: Color) =
    Text(stringResource(R.string.live_word), color = if (ink.luminance() > 0.5f) LiveWords else LiveFill, style = LibraryType.Tiny, maxLines = 1, modifier = Modifier.testTag("film-now"))

/** White: it goes back to now. */
@Composable
private fun ToLive(toLive: () -> Unit, modifier: Modifier) {
    val back = stringResource(R.string.live_back)
    Box(modifier.height(48.dp).clip(CircleShape).testTag("film-to-live").clickable(role = Role.Button, onClickLabel = back, onClick = toLive), contentAlignment = Alignment.Center) {
        Box(Modifier.height(28.dp).background(Color.White, CircleShape).border(1.dp, Color(0x33000000), CircleShape).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.live_word), color = Color.Black, style = LibraryType.Tiny, maxLines = 1)
        }
    }
}

/**
 * The bar: a thin line, what is read ahead and what was played over it, a dot where it is, and a film's marks. Its whole
 * height takes the finger: a tap or a drag moves the dot, which grows meanwhile, and letting go seeks.
 */
@Composable
private fun SeekBar(now: VideoNow, seeking: Seeking, seek: (Float) -> Unit, modifier: Modifier, ink: Color, dot: Dp = 12.dp, tag: String) {
    val move by rememberUpdatedState(seek)
    val finger by rememberUpdatedState(seeking)
    val known by rememberUpdatedState(now.length > 0)
    val round by animateDpAsState(if (seeking.held) 22.dp else dot, tween(120), label = "dot")
    val thick by animateDpAsState(if (seeking.held) 6.dp else 4.dp, tween(120), label = "line")
    val fraction = seeking.to ?: now.fraction
    Canvas(
        modifier.testTag(tag).semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
            setProgress { to -> known.also { if (it) move(to.coerceIn(0f, 1f)) } }
        }.pointerInput(Unit) {
            fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
            awaitEachGesture {
                val down = awaitFirstDown()
                if (!known) return@awaitEachGesture
                down.consume()
                finger.drag(at(down.position.x))
                try {
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        finger.drag(at(change.position.x))
                        change.consume()
                    }
                } finally {
                    finger.letGo(move)
                }
            }
        },
    ) {
        val y = size.height / 2
        val x = size.width * fraction
        val line = thick.toPx()
        drawLine(ink.copy(alpha = 0.28f), Offset(0f, y), Offset(size.width, y), strokeWidth = line, cap = StrokeCap.Round)
        if (now.loaded > fraction) drawLine(ink.copy(alpha = 0.3f), Offset(x, y), Offset(size.width * now.loaded, y), strokeWidth = line, cap = StrokeCap.Round)
        drawLine(ink, Offset(0f, y), Offset(x, y), strokeWidth = line, cap = StrokeCap.Round)
        if (now.length > 0) for (mark in now.marks) {
            val to = size.width * (mark.toFloat() / now.length).coerceIn(0f, 1f)
            drawLine(Mark, Offset(to, y - 6.dp.toPx()), Offset(to, y + 6.dp.toPx()), 2.5.dp.toPx(), StrokeCap.Round)
        }
        drawCircle(ink, radius = round.toPx() / 2, center = Offset(x, y))
    }
}

private val Mark = Color(0xFFF0B429)

/** "1:05", "12:40", "1:02:03". */
private fun clock(ms: Long): String = Elapsed.long((ms.coerceAtLeast(0) + 500) / 1000)

private const val TICK_MS = 250L

/** How long the dot stays where the finger left it, until the player is there. */
private const val SETTLE_MS = 350L
private const val RING_MS = 400L
