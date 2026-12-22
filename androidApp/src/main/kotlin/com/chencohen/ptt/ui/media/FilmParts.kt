package com.chencohen.ptt.ui.media

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.media.live.FilmMap
import com.chencohen.ptt.media.live.LivePlace
import com.chencohen.ptt.media.live.LiveTimeline
import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.talk.clipLength
import com.chencohen.ptt.ui.talk.ticking
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Teal in both themes, dark enough for white words: what is live. */
private val LiveFill = Color(0xFF1E5F59)
private val LiveInk = Color(0xFFD9F5F1)

/** Whether film [item] is still filmed, by its message and by what was read of it. */
private fun going(item: AttachmentContent, play: FilmPlay?) = item.live?.endedAt == 0L && play?.timeline?.over != true

internal fun filmKey(message: TextMessage, item: AttachmentContent) = key(message, item)

private fun key(message: TextMessage, item: AttachmentContent) = "${message.id}/${item.id}/${item.live?.cut == true}"

/**
 * What a film of Film live has over its picture in the chat (docs/screens/film.md): the film itself once Play was
 * tapped, "LIVE 12:40" while it is filmed, "Streamed live" once it is over, and why nothing moves. It never plays by itself.
 */
@Composable
internal fun BoxScope.FilmOverPicture(message: TextMessage, item: AttachmentContent) {
    val live = item.live ?: return
    val play = FilmPlays.of(key(message, item))
    FilmPlays.Shows(key(message, item))
    if (play != null) {
        FilmPicture(play, onTop = !FilmPlays.full, Modifier.fillMaxSize().then(if (play.shown) Modifier else Modifier.size(1.dp)))
        Held(play, message)
    }
    // At the bottom: the top of an upright film is scrolled away when the chat opens on it.
    if (going(item, play) && play?.waiting != true) LiveChip(stringResource(R.string.live_chip, ticking(live.startedAt)), Modifier.align(Alignment.BottomStart).padding(8.dp))
    // Over: that it was live, where LIVE was, out of the way while it plays.
    else if (!going(item, play) && (play == null || !play.playing || play.ended)) WasLiveChip(Modifier.align(Alignment.BottomStart).padding(8.dp))
}

/** Over a film that stands still: whose connection it waits for, that its live is paused, or that it can't be played. */
@Composable
internal fun BoxScope.Held(play: FilmPlay, message: TextMessage) {
    val name = LocalClips.current.name(message.author ?: message.user)
    val words = when {
        play.failed -> stringResource(R.string.live_failed)
        play.waiting && play.timeline.pausedAt != null -> stringResource(R.string.live_paused, name)
        play.waiting && !play.timeline.over -> stringResource(R.string.live_waiting_for, name)
        else -> return
    }
    Box(Modifier.matchParentSize().background(Color(0x99000000)).testTag("film-held"), contentAlignment = Alignment.Center) {
        Text(words, color = Color.White, style = LibraryType.Small, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
    }
}

/** "● LIVE 12:40". */
@Composable
private fun LiveChip(words: String, modifier: Modifier) = Row(
    modifier.background(LiveFill, CircleShape).padding(horizontal = 9.dp, vertical = 3.dp).testTag("film-live"),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
) {
    Box(Modifier.size(6.dp).background(LiveInk, CircleShape))
    Text(words, color = LiveInk, style = LibraryType.Tiny, maxLines = 1)
}

/**
 * "○ Streamed live" (2026-12-22, hen: "i want some indication in the bubble that it was a live stream"): the live chip
 * put out, dark with an empty dot, since teal is only for what is live now.
 */
@Composable
private fun WasLiveChip(modifier: Modifier) = Row(
    modifier.background(Color(0x99000000), CircleShape).padding(horizontal = 9.dp, vertical = 3.dp).testTag("film-was-live"),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
) {
    Box(Modifier.size(7.dp).border(1.5.dp, Color.White, CircleShape))
    Text(stringResource(R.string.live_was), color = Color.White, style = LibraryType.Tiny, maxLines = 1)
}

/** Under a film's picture in the chat: play or pause, the bar whose right end is now, and Live or how long it is. */
@Composable
internal fun FilmRow(message: TextMessage, item: AttachmentContent) {
    val clips = LocalClips.current
    val context = LocalContext.current
    val key = key(message, item)
    val play = FilmPlays.of(key)
    Row(
        Modifier.fillMaxWidth().background(LibraryColors.Raised).padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 4.dp).testTag("film-row"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        fun begin(start: FilmPlay.Start?) {
            val watch = clips.film(message.id, item.id)
            if (start == null) FilmPlays.play(context, key, watch) else FilmPlays.play(context, key, watch, start)
        }
        FilmControls(
            play, going(item, play), LibraryColors.OnBackground,
            // Before it plays, its length is known from its message, or from the clock.
            length = { play?.timeline?.lengthMs?.takeIf { it > 0 } ?: item.durationMs.takeIf { it > 0 } ?: (System.currentTimeMillis() - (item.live?.startedAt ?: 0)).coerceAtLeast(1) },
            begin = ::begin,
        )
    }
}

/** The controls of [play], the bubble's and the full screen's; [begin] when nothing plays yet, at a moment or (null) by itself. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.FilmControls(play: FilmPlay?, going: Boolean, ink: Color, length: () -> Long, begin: (FilmPlay.Start?) -> Unit) {
    val on = play?.playing == true && !play.ended
    val label = stringResource(if (on) R.string.media_video_pause else R.string.media_video_play)
    Box(
        Modifier.size(40.dp).clip(CircleShape).testTag("film-play").clickable(role = Role.Button, onClickLabel = label) { if (play == null || play.failed) { FilmPlays.stop(); begin(null) } else play.toggle() },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(32.dp).background(ink.copy(alpha = 0.15f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(if (on) LibraryIcons.Pause else LibraryIcons.Play, label, tint = ink, modifier = Modifier.size(16.dp))
        }
    }
    var dragging by remember(play) { mutableStateOf<Float?>(null) }
    val total = length()
    val live = play?.live == true
    val fraction = dragging ?: when {
        play == null -> if (going) 1f else 0f
        live -> 1f
        else -> (play.position.toFloat() / total).coerceIn(0f, 1f)
    }
    val marks = play?.timeline?.marks.orEmpty()
    Box(Modifier.weight(1f).height(36.dp).padding(horizontal = 8.dp)) {
        SlimSeekBar(
            fraction, onDrag = { dragging = it },
            onDone = {
                val to = dragging
                dragging = null
                if (to != null) {
                    val ms = (to * length()).toLong()
                    // All the way to the right is now.
                    if (going && to > 0.985f) play?.toLive() ?: begin(FilmPlay.Start())
                    else play?.seek(ms) ?: begin(FilmPlay.Start(ms))
                }
            },
            modifier = Modifier.fillMaxSize(), color = ink, tag = "film-seek",
        )
        if (marks.isNotEmpty()) Marks(marks, total, Modifier.matchParentSize())
    }
    val behind = going && play != null && !live
    if (dragging != null || behind) {
        Text(clipLength(((dragging ?: (play!!.position.toFloat() / total)) * total).toLong()), color = ink, style = LibraryType.Tiny, modifier = Modifier.padding(end = 6.dp))
    }
    if (going) {
        // Teal: this is now. White: it goes back to now.
        val back = stringResource(R.string.live_back)
        Text(
            stringResource(R.string.live_word), color = if (behind) Color.Black else LiveInk, style = LibraryType.Tiny,
            modifier = Modifier.clip(CircleShape).background(if (behind) Color.White else LiveFill)
                .then(if (behind) Modifier.border(1.dp, Color(0x33000000), CircleShape) else Modifier)
                .clickable(role = Role.Button, onClickLabel = back) { play?.toLive() ?: begin(FilmPlay.Start()) }
                .padding(horizontal = 11.dp, vertical = 6.dp).testTag("film-to-live"),
        )
    } else if (dragging == null) {
        Text(clipLength(if (play != null && !play.ended && play.position > 0) play.position else total), color = ink, style = LibraryType.Tiny)
    }
}

/** The moments who films marked, on the bar: a finger let go beside one lands on it. */
@Composable
private fun Marks(marks: List<Long>, total: Long, modifier: Modifier) {
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    Canvas(modifier) {
        for (at in marks) {
            val part = (at.toFloat() / total).coerceIn(0f, 1f)
            val x = size.width * if (rtl) 1f - part else part
            drawLine(Color(0xFFF0B429), Offset(x, size.height / 2 - 6.dp.toPx()), Offset(x, size.height / 2 + 6.dp.toPx()), 2.5.dp.toPx(), StrokeCap.Round)
        }
    }
}

// ---- the full screen ----

/** The film on the whole screen: the bubble's own if it plays already, at the same moment, playing or paused as it was. */
@Composable
internal fun FilmPage(message: TextMessage, item: AttachmentContent, poster: @Composable () -> Unit, tap: () -> Unit) {
    val clips = LocalClips.current
    val context = LocalContext.current
    val key = key(message, item)
    FilmPlays.Shows(key)
    FilmPlays.Full()
    LaunchedEffect(key) { FilmPlays.play(context, key, clips.film(message.id, item.id)) }
    val play = FilmPlays.of(key)
    // What the bubble showed, under it until the picture has come over.
    val still = remember(play) { play?.still() }
    val shape = if (item.width > 0 && item.height > 0) item.clip?.let { it.width.toFloat() / it.height.coerceAtLeast(1) } ?: (item.width.toFloat() / item.height) else 16f / 9
    val tapped by rememberUpdatedState(tap)
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { tapped() }) }, contentAlignment = Alignment.Center) {
        if (play?.shown != true) poster()
        if (play != null) {
            Box(Modifier.aspectRatio(shape, matchHeightConstraintsFirst = shape < 1f)) {
                still?.let { androidx.compose.foundation.Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.FillBounds) }
                FilmPicture(play, onTop = true, Modifier.fillMaxSize())
                Held(play, message)
            }
        }
    }
}

/** The bottom of the full screen for a film: the place, then the controls; [original]: its original plays instead, by its own player. */
@Composable
internal fun FilmBar(message: TextMessage, item: AttachmentContent, original: androidx.media3.common.Player?, controls: @Composable () -> Unit) {
    val clips = LocalClips.current
    val context = LocalContext.current
    val key = key(message, item)
    val play = FilmPlays.of(key)
    // The original's own places aren't read: the live film's say the same.
    val watch = remember(key) { clips.film(message.id, item.id) }
    var timeline by remember(key) { mutableStateOf<LiveTimeline?>(null) }
    LaunchedEffect(watch, original != null) {
        if (original == null || watch == null) return@LaunchedEffect
        launch { watch.timeline.collect { timeline = it } }
        try {
            watch.follow()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // Without the server the original still plays; only its places aren't known.
        }
    }
    var at by remember(original) { mutableStateOf(0L) }
    LaunchedEffect(original) { while (original != null) { at = original.currentPosition; delay(250) } }
    val places = if (original != null) timeline?.places.orEmpty() else play?.timeline?.places.orEmpty()
    val now = if (original != null) at else play?.position ?: 0L

    val going = going(item, play)
    // Ended while it was watched: said for a few seconds.
    var was by remember(key) { mutableStateOf(going) }
    var over by remember(key) { mutableStateOf(false) }
    LaunchedEffect(going) {
        if (was && !going) { over = true; delay(5_000); over = false }
        was = going
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (over) Text(stringResource(R.string.live_finished, clips.name(message.author ?: message.user)), color = Color.White, style = LibraryType.Small, modifier = Modifier.padding(bottom = 6.dp))
        if (places.isNotEmpty()) PlaceLine(places, now) { ms -> if (original != null) original.seekTo(ms) else play?.seek(ms) }
        if (original != null) controls() else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FilmControls(
                play, going, Color.White,
                length = { play?.timeline?.lengthMs?.takeIf { it > 0 } ?: item.durationMs.takeIf { it > 0 } ?: 1L },
                begin = { start -> if (start == null) FilmPlays.play(context, key, watch) else FilmPlays.play(context, key, watch, start) },
            )
        }
    }
}

/** Where the film was at [now], named; a tap opens the way it was filmed along. */
@Composable
private fun PlaceLine(places: List<LivePlace>, now: Long, seek: (Long) -> Unit) {
    val place = places.lastOrNull { it.atMs <= now } ?: places.first()
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val name by androidx.compose.runtime.produceState<String?>(null, (place.latitude * 1000).toInt(), (place.longitude * 1000).toInt()) { value = placeNamed(context, place.latitude, place.longitude) }
    val label = stringResource(R.string.live_place)
    if (open) FilmWay(places, now, seek)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClickLabel = label) { open = !open }.padding(horizontal = 10.dp, vertical = 8.dp).testTag("film-place-line"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(LibraryIcons.Pin, null, tint = Color.White, modifier = Modifier.size(14.dp))
        // Always left to right: digits and signs.
        val numbers = "\u2066%.4f, %.4f\u2069".format(java.util.Locale.US, place.latitude, place.longitude)
        Text(name ?: numbers, color = Color.White, style = LibraryType.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (open) {
            val maps = stringResource(R.string.live_open_maps)
            Text(
                maps, color = Color(0xFF7FD1C7), style = LibraryType.Tiny,
                modifier = Modifier.clickable(role = Role.Button, onClickLabel = maps) {
                    val spot = "%.6f,%.6f".format(java.util.Locale.US, place.latitude, place.longitude)
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$spot?q=$spot"))) }
                }.padding(6.dp),
            )
        }
    }
}

/** The way, with a dot where the film is; a tap on it goes to that moment. */
@Composable
private fun FilmWay(places: List<LivePlace>, now: Long, seek: (Long) -> Unit) {
    val to by rememberUpdatedState(seek)
    val label = stringResource(R.string.live_place)
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(180.dp).padding(bottom = 4.dp).background(Color(0xE61B1F20), RoundedCornerShape(14.dp)).testTag("film-way")) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val wide = with(density) { maxWidth.toPx() }
        val high = with(density) { maxHeight.toPx() }
        val map = remember(places, wide, high) { FilmMap(places, wide, high, with(density) { 26.dp.toPx() }) }
        val shown by rememberUpdatedState(map)
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = label }.pointerInput(Unit) { detectTapGestures { at -> shown.moment(at.x, at.y, 32.dp.toPx())?.let { to(it) } } }) {
            val way = map.way
            for (i in 1 until way.size) drawLine(Color(0xFF7FD1C7), Offset(way[i - 1].x, way[i - 1].y), Offset(way[i].x, way[i].y), 3.dp.toPx(), StrokeCap.Round)
            way.firstOrNull()?.let { drawCircle(Color(0xFF7FD1C7), 4.dp.toPx(), Offset(it.x, it.y)) }
            map.at(now)?.let {
                drawCircle(Color.White, 8.dp.toPx(), Offset(it.x, it.y))
                drawCircle(LiveFill, 5.5.dp.toPx(), Offset(it.x, it.y))
            }
            drawLine(Color(0x99FFFFFF), Offset(12.dp.toPx(), size.height - 12.dp.toPx()), Offset(12.dp.toPx() + map.length(map.round.toDouble()), size.height - 12.dp.toPx()), 2.dp.toPx())
        }
        Text(stringResource(R.string.live_metres, map.round), color = Color(0x99FFFFFF), style = LibraryType.Tiny, modifier = Modifier.align(androidx.compose.ui.AbsoluteAlignment.BottomLeft).absolutePadding(left = 12.dp, bottom = 15.dp))
    }
}
