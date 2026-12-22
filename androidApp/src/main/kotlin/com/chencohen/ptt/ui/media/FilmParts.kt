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
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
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
import com.chencohen.ptt.media.VideoTurns
import com.chencohen.ptt.media.live.FilmMap
import com.chencohen.ptt.media.live.LiveFilmWatch
import com.chencohen.ptt.media.live.LivePlace
import com.chencohen.ptt.media.live.LiveTimeline
import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.talk.ticking
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Whether film [item] is still filmed, by its message and by what was read of it. */
private fun going(item: AttachmentContent, play: FilmPlay?) = item.live?.endedAt == 0L && play?.timeline?.over != true

internal fun filmKey(message: TextMessage, item: AttachmentContent) = key(message, item)

private fun key(message: TextMessage, item: AttachmentContent) = "${message.id}/${item.id}/${item.live?.cut == true}"

/**
 * What a film of Film live has over its picture in the chat (docs/screens/film.md): the film itself once Play was
 * tapped or its turn came ([VideoAutoplay], in silence), "LIVE 12:40" while it is filmed, "Streamed live" once it is over, and why nothing moves.
 * [place]: where this is, as the controls under it know it ([FilmRow]): the film may be in the chat twice, and one has its picture.
 */
@Composable
internal fun BoxScope.FilmOverPicture(message: TextMessage, item: AttachmentContent, place: Any, top: Any? = null) {
    val live = item.live ?: return
    val play = FilmPlays.of(key(message, item))
    FilmPlays.Shows(key(message, item))
    val turns = LocalVideoAutoplay.current.takeIf { (place as? ClipPlay)?.auto == true && top == null }
    if (turns != null) {
        Watch(turns, place)
        FilmTurn(turns, place, message, item, play)
    }
    if (play != null) {
        FilmPlays.Seated(place, top)
        Box(Modifier.matchParentSize().onGloballyPositioned { at -> FilmPlays.seen(place, if (at.isAttached) at.boundsInWindow().let { maxOf(0f, it.width) * maxOf(0f, it.height) } else 0f) })
        FilmPicture(play, onTop = FilmPlays.has(place, top), Modifier.fillMaxSize().then(if (play.shown) Modifier else Modifier.size(1.dp)))
        Held(play, message)
    }
    // At the bottom: the top of an upright film is scrolled away when the chat opens on it.
    if (going(item, play) && play?.waiting != true) LiveChip(stringResource(R.string.live_chip, ticking(live.startedAt)), Modifier.align(Alignment.BottomStart).padding(8.dp))
    // Over: that it was live, where LIVE was, out of the way while it plays.
    else if (!going(item, play) && (play == null || !play.playing || play.ended)) WasLiveChip(Modifier.align(Alignment.BottomStart).padding(8.dp))
}

/** The film plays by itself while it is its turn, and nothing of it is downloaded once it isn't. */
@Composable
private fun FilmTurn(turns: VideoAutoplay, place: Any, message: TextMessage, item: AttachmentContent, play: FilmPlay?) {
    val clips = LocalClips.current
    val context = LocalContext.current
    val key = key(message, item)
    val now = when {
        play == null -> VideoTurns.Is.FREE
        play.ended || play.failed -> VideoTurns.Is.DONE
        !play.playing -> VideoTurns.Is.HELD
        !FilmPlays.off -> VideoTurns.Is.ASKED
        else -> VideoTurns.Is.FREE
    }
    LaunchedEffect(turns, now) { turns.says(place, now) }
    val turn = turns.current === place
    var had by remember(place) { mutableStateOf(false) }
    LaunchedEffect(turn, key) {
        if (turn) {
            // Not each one a fling passes: a film is downloaded.
            delay(SETTLED_MS)
            had = true
            FilmPlays.byItself(context, key) { clips.film(message.id, item.id) }
        } else if (had) {
            // The full screen may be taking it over.
            delay(SETTLED_MS)
            had = false
            if (FilmPlays.of(key)?.let { it.playing && !it.ended } == true) FilmPlays.rest(key)
        }
    }
}

private const val SETTLED_MS = 250L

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

/** A label over a picture: square, so it isn't taken for a button (2026-12-22). */
internal val TagShape = RoundedCornerShape(4.dp)

/** "● LIVE 12:40". */
@Composable
private fun LiveChip(words: String, modifier: Modifier) = Row(
    modifier.background(LiveFill, TagShape).padding(horizontal = 8.dp, vertical = 3.dp).testTag("film-live"),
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
    modifier.background(Color(0x99000000), TagShape).padding(horizontal = 8.dp, vertical = 3.dp).testTag("film-was-live"),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
) {
    Box(Modifier.size(7.dp).border(1.5.dp, Color.White, CircleShape))
    Text(stringResource(R.string.live_was), color = Color.White, style = LibraryType.Tiny, maxLines = 1)
}

/** What [play] shows on its controls; before it plays, its length is known from its message, or from the clock. */
private fun filmNow(item: AttachmentContent, play: FilmPlay?, going: Boolean): VideoNow {
    val length = play?.timeline?.lengthMs?.takeIf { it > 0 } ?: item.durationMs.takeIf { it > 0 }
        ?: if (going) (System.currentTimeMillis() - (item.live?.startedAt ?: 0)).coerceAtLeast(1) else 0L
    return VideoNow(
        on = play?.playing == true && !play.ended,
        at = if (play == null && going) length else if (play?.ended == true) length else play?.position ?: 0L,
        length = length,
        loading = play != null && !play.failed && play.playing && !play.ended && (play.loading || !play.shown),
        begun = play != null && !play.ended && (play.playing || play.position > 0),
        loaded = if (play != null && length > 0) (play.loaded.toFloat() / length).coerceIn(0f, 1f) else 0f,
        marks = play?.timeline?.marks.orEmpty(),
        live = if (!going) VideoNow.Live.NO else if (play == null || play.live) VideoNow.Live.NOW else VideoNow.Live.BEHIND,
    )
}

/** What the controls of film [key] do; it begins with [watch] when it doesn't play yet. */
private class FilmHands(private val context: android.content.Context, private val key: String, private val watch: () -> LiveFilmWatch?) {
    private fun play() = FilmPlays.of(key)?.takeIf { !it.failed }

    private fun begin(start: FilmPlay.Start?) {
        FilmPlays.asked()
        FilmPlays.of(key)?.let { if (it.failed) FilmPlays.stop() }
        if (start == null) FilmPlays.play(context, key, watch()) else FilmPlays.play(context, key, watch(), start)
    }

    fun toggle() {
        val play = play()
        // Played by hand, with its sound; paused while it played by itself, it stays silent.
        if (play == null || !play.playing || play.ended) FilmPlays.asked()
        if (play != null) play.toggle() else begin(null)
    }

    fun toLive() = play()?.toLive() ?: begin(FilmPlay.Start())

    fun seek(to: Float, length: Long, going: Boolean) {
        val ms = (to * length).toLong()
        // All the way to the right is now.
        if (going && to > 0.985f) toLive() else play()?.seek(ms) ?: begin(FilmPlay.Start(ms))
    }

    fun skip(by: Long) = play()?.skip(by) ?: Unit
}

/** Under a film's picture in the chat: play or pause, the bar whose right end is now, and Live or how long it is. */
@Composable
internal fun FilmRow(message: TextMessage, item: AttachmentContent, place: Any, ink: Color) {
    val clips = LocalClips.current
    val context = LocalContext.current
    val key = key(message, item)
    val play = FilmPlays.of(key)
    val going = going(item, play)
    val hands = remember(key) { FilmHands(context, key) { clips.film(message.id, item.id) } }
    // Before it plays, the clock is how long it is.
    if (going && play == null) ticking(item.live?.startedAt ?: 0)
    val now = filmNow(item, play, going)
    VideoRow(
        now, rememberSeeking(play), ink, toggle = { FilmPlays.claim(place); hands.toggle() }, seek = { FilmPlays.claim(place); hands.seek(it, now.length, going) },
        Modifier.testTag("film-row"), toLive = { FilmPlays.claim(place); hands.toLive() },
        sound = if (play != null) !FilmPlays.off else null, turnSound = { FilmPlays.claim(place); if (FilmPlays.off) FilmPlays.mute(false) else FilmPlays.hush() },
        playTag = "film-play", seekTag = "film-seek",
    )
}

// ---- the full screen ----

/** The film on the whole screen: the bubble's own if it plays already, at the same moment, playing or paused as it was. */
@Composable
internal fun FilmPage(message: TextMessage, item: AttachmentContent, poster: @Composable () -> Unit, tap: () -> Unit) {
    val clips = LocalClips.current
    val context = LocalContext.current
    val key = key(message, item)
    FilmPlays.Shows(key)
    FilmPlays.over()
    LaunchedEffect(key) {
        FilmPlays.asked()
        FilmPlays.play(context, key, clips.film(message.id, item.id))
    }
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

/** The bottom of the full screen for a film: the place, then the controls; [original]: its original plays instead, by its own player and with its [controls]. */
@Composable
internal fun FilmBar(message: TextMessage, item: AttachmentContent, original: androidx.media3.common.Player?, seeking: Seeking, frames: VideoFrames?, shape: Float, opened: (Boolean) -> Unit, touched: () -> Unit, controls: @Composable (marks: List<Long>) -> Unit) {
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
        if (places.isNotEmpty()) PlaceLine(places, now, opened) { ms -> if (original != null) original.seekTo(ms) else play?.seek(ms) }
        if (original != null) controls(timeline?.marks.orEmpty()) else {
            val hands = remember(key) { FilmHands(context, key) { watch } }
            val shown = filmNow(item, play, going)
            VideoDeck(
                shown, seeking, toggle = { touched(); hands.toggle() }, seek = { touched(); hands.seek(it, shown.length, going) },
                skip = { touched(); hands.skip(it) }, toLive = { touched(); hands.toLive() },
                sound = !FilmPlays.off, turnSound = { touched(); FilmPlays.mute(!FilmPlays.off) },
                frames = frames, shape = shape, playTag = "film-play", seekTag = "film-seek",
            )
        }
    }
}

/** Where the film was at [now], named; a tap opens the way it was filmed along. */
@Composable
private fun PlaceLine(places: List<LivePlace>, now: Long, opened: (Boolean) -> Unit, seek: (Long) -> Unit) {
    val place = places.lastOrNull { it.atMs <= now } ?: places.first()
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { opened(false) } }
    val name by androidx.compose.runtime.produceState<String?>(null, (place.latitude * 1000).toInt(), (place.longitude * 1000).toInt()) { value = placeNamed(context, place.latitude, place.longitude) }
    val label = stringResource(R.string.live_place)
    if (open) FilmWay(places, now, seek)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClickLabel = label) { open = !open; opened(open) }.padding(horizontal = 10.dp, vertical = 8.dp).testTag("film-place-line"),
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
