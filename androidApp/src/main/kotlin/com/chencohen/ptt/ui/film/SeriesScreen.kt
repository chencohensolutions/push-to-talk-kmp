package com.chencohen.ptt.ui.film

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.awxkee.jxlcoder.JxlCoder
import com.chencohen.ptt.R
import com.chencohen.ptt.film.FilmBox
import com.chencohen.ptt.film.FilmRoom
import com.chencohen.ptt.film.HandSlide
import com.chencohen.ptt.film.SeriesPlaces
import com.chencohen.ptt.media.PhotoSeries
import com.chencohen.ptt.media.PhotoStep
import com.chencohen.ptt.media.SeriesPhoto
import com.chencohen.ptt.media.SeriesView
import com.chencohen.ptt.sentPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The photo series' camera (hen chose Fable's design A, 2026-12-28; docs/screens/series.md): a press takes a photo and it is on its
 * way; the strip over the shutter says how far each got, and the newest can be taken back. The button beside the shutter streams a
 * film for as long as it is held. What sets the camera is Film live's own. [view]: the series as it stands; [words]: what goes with
 * it; [online]: the server is connected. It lies left to right in every language, as cameras do.
 */
@Composable
internal fun SeriesScreen(
    state: FilmState, camera: FilmActions, view: SeriesView, online: Boolean, words: String, edges: FilmEdges,
    write: (String) -> Unit, takeBack: (source: String) -> Unit, hold: (Boolean) -> Unit, close: () -> Unit, light: suspend (FilmBox) -> Float?, picture: @Composable (Modifier) -> Unit,
) = CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    val density = LocalDensity.current.density
    var wide by remember { mutableFloatStateOf(0f) }
    var high by remember { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxSize().background(Color.Black).onSizeChanged { wide = it.width / density; high = it.height / density }) {
        if (wide > 0 && high > 0) {
            val places = remember(wide, high, edges, state.zooms.size) { SeriesPlaces(wide, high, edges.left, edges.top, edges.right, edges.bottom, state.zooms.size) }
            Series(state, camera, places, edges, view, online, words, write, takeBack, hold, close, light, picture)
        }
    }
}

@Composable
private fun Series(
    state: FilmState, camera: FilmActions, places: SeriesPlaces, edges: FilmEdges, view: SeriesView, online: Boolean, words: String,
    write: (String) -> Unit, takeBack: (String) -> Unit, hold: (Boolean) -> Unit, close: () -> Unit, light: suspend (FilmBox) -> Float?, picture: @Composable (Modifier) -> Unit,
) {
    val base = places.base
    val density = LocalDensity.current.density
    val now by rememberUpdatedState(state)
    val touch = LocalHapticFeedback.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf<Dial?>(null) }
    var slid by remember { mutableStateOf<Dial?>(null) }
    var pull by remember { mutableStateOf<HandSlide.Pull?>(null) }
    var told by remember { mutableStateOf<String?>(null) }
    var telling by remember { mutableStateOf(0) }
    LaunchedEffect(telling) { if (told != null) { delay(3_000); told = null } }
    fun tell(what: String) { told = what; telling++ }
    // The photo looked at, by its address.
    var card by remember { mutableStateOf<String?>(null) }
    // While a film streams: its comments, and who pushes in the chat.
    val talk = if (state.filming && state.film.isNotEmpty()) rememberFilmTalk(state.chat, state.film, state.filmItem) else null
    val folk = rememberFilmFolk(state.chat)
    val pushes = if (talk != null) rememberPushes(state.chat) else null
    val fingers = remember { Fingers() }
    val taps = remember { Taps() }

    // Written here first; it goes to the message once the box is closed, not at every letter.
    var typed by remember { mutableStateOf<String?>(null) }
    val caption = remember { FilmCaption { typed = it } }
    LaunchedEffect(caption.writing) {
        if (caption.writing) return@LaunchedEffect
        typed?.let(write)
        typed = null
    }
    val writes = writePlaces(caption.writing, base, edges) { caption.close() }

    LaunchedEffect(Unit) {
        while (true) {
            delay(200)
            if (fingers.down) continue
            if (open != null && nanos() - fingers.last > 3_000_000_000) {
                open = null
                fingers.left = nanos()
            }
        }
    }
    LaunchedEffect(state.filming) { open = null; card = null }

    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                fingers.down = true
                fingers.last = nanos()
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    // While a finger slides, nothing answers another one.
                    val sliding = fingers.sliding
                    event.changes.forEach { if (sliding != null && it.id != sliding) it.consume() }
                    fingers.last = nanos()
                } while (event.changes.any { it.pressed })
                fingers.down = false
                fingers.sliding = null
            }
        },
    ) {
        Picture(state, camera, places.picture(state.tall), writes?.film, taps, picture) {
            val puts = open != null || nanos() - fingers.left < 600_000_000
            open = null
            talk?.change { pictureTapped(it) }
            puts
        }
        Box(Modifier.fillMaxSize().alpha(if (writes != null) 0f else 1f)) {
            // What a photo has and a 16:9 film doesn't.
            if (state.filming && !state.whole) places.outside(state.tall).forEach { Box(Modifier.at(it).background(Color(0x99000000))) }
            Shades(base)
            Top(state, camera, places, folk, pushes?.talkers?.isNotEmpty() == true, told, close)

            val buzz = buzzing()
            val hands = remember(camera, resources) { FilmHands({ now }, camera, buzz, resources::getString) }
            val leaving = remember { arrayOfNulls<Job>(1) }
            fun slideOf(dial: Dial, tap: (Long) -> Unit) = sliding(
                hands, dial, fingers, ::tell, slides = { slid = it }, pulls = { pull = it }, buzz = { touch.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                lifts = { gone -> leaving[0]?.cancel(); if (gone != null) { open = null; leaving[0] = scope.launch { delay(HandSlide.LINGER_MS); gone() } } }, tap = tap,
            )
            val faint = if (slid != null) Modifier.alpha(0.4f) else Modifier
            Hands(state, hands, base, slid ?: open, slid, Modifier, open, { open = it }, ::slideOf)
            Cleaning(state, camera, base.steady, faint, ::tell)
            Zooms(state, camera, base, slid, Modifier, { open = Dial.Zoom }, ::slideOf)
            if (state.flips) {
                val flip = stringResource(R.string.film_flip)
                RoundButton(FilmIcons.Flip, Modifier.at(base.flip).then(faint).testTag("series-flip").semantics { contentDescription = flip }) {
                    if (!state.ready) return@RoundButton
                    open = null
                    touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    camera.flip()
                }
            }
            Ruler(hands, base, slid ?: open, if (slid != null) pull else null)

            // Upright an open ruler lies over them.
            if (places.wide || open == null && slid == null) {
                if (view.photos.isEmpty() && state.coming == 0) {
                    Box(Modifier.at(places.strip), Alignment.Center) {
                        Words(stringResource(R.string.series_first), FilmType.Caption.copy(shadow = FilmType.Shade, textAlign = TextAlign.Center), Modifier.testTag("series-first"), lines = 2)
                    }
                } else {
                    Counts(places, view, state.coming, online)
                    Strip(state, places, view, online, takeBack) { card = it }
                }
            }

            Thumb(places, state, view, online, words, message = { caption.write(words) }, done = close, hold = hold, tell = ::tell) {
                open = null
                touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                camera.takePicture()
            }

            if (talk != null && (places.wide || open == null && slid == null)) {
                val list = places.talk.list
                FilmCommentList(talk, folk, brightness(talk, list, light), Modifier.at(list), tap = {}) { at -> taps.tap(Offset(at.x + list.x * density, at.y + list.y * density)) }
                FilmCommentsButton(talk, folk, Modifier.at(places.talk.hide))
            }
            if (pushes != null) FilmPeople(state.chat, pushes, folk, places.talk.push, places.talk.small, places.talk.more) {
                tell(resources.getString(if (now.choice.hear) R.string.film_hear_off else R.string.film_hear_on))
                camera.choose(now.choice.copy(hear = !now.choice.hear))
            }

            val shown = view.photos.firstOrNull { it.source == card }
            if (shown != null) PhotoCard(state, places, shown, online, keep = { card = null }) { card = null; takeBack(shown.source) }
        }
        if (writes != null) WritingCaption(caption, state, writes, R.string.series_goes)
    }
}

/** The way out, whether the place goes into the photos, and what they are told; while a film streams, its time. */
@Composable
private fun BoxScope.Top(state: FilmState, camera: FilmActions, places: SeriesPlaces, folk: FilmFolk, pushed: Boolean, told: String?, close: () -> Unit) {
    val base = places.base
    val from = base.rowStart
    val line = Modifier.absoluteOffset(from.dp).width((base.rowEnd - from).dp)
    if (state.filming) {
        Row(
            Modifier.absoluteOffset(from.dp, (base.row1 - 16).dp).height(32.dp).background(FilmColors.Live, CircleShape).border(1.dp, Color(0x2EFFFFFF), CircleShape).padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(8.dp).background(FilmColors.LiveDot, CircleShape))
            Words(stringResource(if (state.choice.live) R.string.film_live_time else R.string.film_filming_time, FilmRoom.clock(state.seconds)), FilmType.BodyStrong, Modifier.testTag("film-time"))
            if (state.to.isNotEmpty()) Words("· \u2068${state.to}\u2069", FilmType.Caption, Modifier.widthIn(max = 160.dp))
        }
        Box(line.absoluteOffset(y = (base.row2 - 22).dp).height(44.dp), Alignment.CenterStart) { state.sending?.let { Sending(it, Modifier) } }
    } else {
        RoundButton(FilmIcons.Close, Modifier.at(FilmBox.around(from + 18, base.row1, 44f)).testTag("series-close"), close)
        Row(line.absoluteOffset(y = (base.row1 - 22).dp).height(44.dp), Arrangement.End, Alignment.CenterVertically) { PlacePill(state, camera, Modifier) }
    }
    Column(line.absoluteOffset(y = (base.row1 + 28).dp).then(if (state.filming) Modifier.padding(top = 28.dp) else Modifier), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (state.filming) WatchBar(state.viewers, state.paused, if (places.wide || !pushed) 6 else 4, folk, open = null)
        if (told != null) Notice(told, "series-notice", lines = 3)
        if (state.message.isNotEmpty()) Notice(state.message, "film-message", lines = 6)
    }
}

/** Whether the camera's grain is cleaned out of the photos (hen, 2026-12-28: "make it optional, the cleaning on or off"): one tap. */
@Composable
private fun Cleaning(state: FilmState, camera: FilmActions, box: FilmBox, faint: Modifier, tell: (String) -> Unit) {
    val on = state.choice.clean
    val resources = LocalResources.current
    val touch = LocalHapticFeedback.current
    TurnButton(
        on, if (on) FilmIcons.Clean else FilmIcons.NoClean, stringResource(if (on) R.string.series_on else R.string.film_off), stringResource(R.string.series_clean),
        Modifier.at(box).then(faint).testTag("series-clean").press {
            touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            camera.choose(state.choice.copy(clean = !on))
            tell(resources.getString(if (on) R.string.series_clean_off else R.string.series_clean_on))
        },
    )
}

/** "3 sent · 1 going", and how many the message can still take. */
@Composable
private fun Counts(places: SeriesPlaces, view: SeriesView, coming: Int, online: Boolean) {
    val going = view.going + coming
    val failed = view.photos.count { it.step == PhotoStep.FAILED }
    Row(Modifier.at(places.counts).testTag("series-counts"), verticalAlignment = Alignment.CenterVertically) {
        val parts = listOfNotNull(
            view.sent.takeIf { it > 0 || going == 0 && failed == 0 }?.let { stringResource(R.string.series_sent, it) },
            going.takeIf { it > 0 && online }?.let { stringResource(R.string.series_going, it) },
        )
        if (parts.isNotEmpty()) Told(parts.joinToString(" · ") { "\u2068$it\u2069" })
        if (going > 0 && !online) Told((if (parts.isEmpty()) "" else " · ") + stringResource(R.string.series_waiting, going), ink = FilmColors.Warning)
        if (failed > 0) Told((if (parts.isEmpty()) "" else " · ") + stringResource(R.string.series_failed, failed), ink = FilmColors.Warning)
        Spacer(Modifier.weight(1f))
        if (view.inMessage > 0) Told(stringResource(R.string.series_of, view.inMessage, PhotoSeries.MOST))
    }
}

/** The photos, the newest at the end with its ✕; how many more there are stands before the first shown. */
@Composable
private fun Strip(state: FilmState, places: SeriesPlaces, view: SeriesView, online: Boolean, takeBack: (String) -> Unit, look: (String) -> Unit) {
    val all = view.photos.size + state.coming
    val room = places.fits(all)
    val shown = view.photos.takeLast((room - state.coming).coerceAtLeast(0))
    val before = view.photos.size - shown.size
    val gone = stringResource(R.string.series_take_back)
    Row(Modifier.at(places.strip).testTag("series-strip"), Arrangement.spacedBy(SeriesPlaces.GAP.dp, Alignment.End)) {
        if (before > 0) Box(Modifier.size(SeriesPlaces.THUMB.dp).background(FilmColors.Deep, ThumbShape), Alignment.Center) { Words("+$before", FilmType.BodyStrong) }
        shown.forEach { photo ->
            val newest = state.coming == 0 && photo === view.photos.last()
            Box(Modifier.size(SeriesPlaces.THUMB.dp)) {
                Thumbnail(state, photo, online, Modifier.fillMaxSize().press { look(photo.source) })
                // A film that is still streamed is let go first.
                if (newest && !(photo.film && state.filming)) {
                    Box(Modifier.align(Alignment.TopEnd).absoluteOffset(8.dp, (-8).dp).size(32.dp).testTag("series-take-back").semantics { contentDescription = gone }.press { takeBack(photo.source) }, Alignment.Center) {
                        Box(Modifier.size(22.dp).background(FilmColors.Hand, CircleShape), Alignment.Center) { FilmIcon(FilmIcons.Close, 13.dp, FilmColors.Ink) }
                    }
                }
            }
        }
        // Taken, and still in the camera.
        repeat(minOf(state.coming, room)) {
            Box(Modifier.size(SeriesPlaces.THUMB.dp).background(FilmColors.Deep, ThumbShape).border(1.dp, FilmColors.Outline, ThumbShape), Alignment.Center) { Going(18f) }
        }
    }
}

private val ThumbShape = RoundedCornerShape(10.dp)

@Composable
private fun Thumbnail(state: FilmState, photo: SeriesPhoto, online: Boolean, modifier: Modifier) {
    val waits = !online && (photo.step == PhotoStep.READING || photo.step == PhotoStep.GOING)
    val said = stringResource(stepWords(photo, waits))
    Box(modifier.clip(ThumbShape).background(FilmColors.Deep).border(1.dp, FilmColors.Outline, ThumbShape).semantics { stateDescription = said }) {
        val small = state.shots[photo.source] ?: sentPicture(photo)
        if (small != null) Image(small, null, Modifier.fillMaxSize().alpha(if (waits) 0.5f else 1f), contentScale = ContentScale.Crop)
        else if (photo.film) FilmIcon(FilmIcons.Whole, 22.dp, modifier = Modifier.align(Alignment.Center))
        Box(Modifier.align(Alignment.BottomEnd).padding(3.dp).size(18.dp).background(Color(0xB3000000), CircleShape), Alignment.Center) {
            when {
                photo.step == PhotoStep.SENT -> FilmIcon(FilmIcons.Check, 12.dp, FilmColors.LiveDot)
                photo.step == PhotoStep.FAILED -> FilmIcon(FilmIcons.Close, 11.dp, FilmColors.Warning)
                waits -> FilmIcon(FilmIcons.Clock, 12.dp, FilmColors.Warning)
                else -> Going(14f)
            }
        }
    }
}

/** On its way: an arrow, and a ring that goes round it. */
@Composable
private fun Going(size: Float) {
    val turn by rememberInfiniteTransition(label = "going").animateFloat(0f, 360f, infiniteRepeatable(tween(1_100, easing = LinearEasing), RepeatMode.Restart), label = "turn")
    Box(Modifier.size(size.dp), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) { drawArc(FilmColors.LiveDot, turn, 270f, false, style = Stroke(1.6.dp.toPx())) }
        FilmIcon(FilmIcons.Send, (size * 0.62f).dp)
    }
}

/** What went of [photo], from this phone's own preview: a film's first picture, or a photo of before the camera was opened again. */
@Composable
private fun sentPicture(photo: SeriesPhoto): ImageBitmap? {
    if (photo.item.isEmpty()) return null
    val context = LocalContext.current.applicationContext
    val found by produceState<ImageBitmap?>(null, photo.item, photo.step) {
        if (value != null) return@produceState
        value = withContext(Dispatchers.Default) {
            runCatching {
                sentPreview(context, photo.message, photo.item)?.let { if (JxlCoder.isJXL(it)) JxlCoder.decode(it) else android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap()
            }.getOrNull()
        }
    }
    return found
}

private fun stepWords(photo: SeriesPhoto, waits: Boolean): Int = when {
    photo.step == PhotoStep.SENT -> R.string.series_card_sent
    photo.step == PhotoStep.FAILED -> R.string.series_card_failed
    waits -> R.string.series_card_waits
    else -> R.string.series_card_going
}

/** A photo looked at: what became of it, and its way out. */
@Composable
private fun PhotoCard(state: FilmState, places: SeriesPlaces, photo: SeriesPhoto, online: Boolean, keep: () -> Unit, remove: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = keep)
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).press(press = keep), Alignment.Center) {
        val waits = !online && photo.step != PhotoStep.SENT && photo.step != PhotoStep.FAILED
        Column(
            Modifier.width(minOf(places.width - 48, if (places.wide) places.height - 40 else 340f).dp).clip(CardShape).background(FilmColors.Card).border(1.dp, FilmColors.Hairline, CardShape).press {}.padding(14.dp).testTag("series-card"),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val whole = sentPicture(photo) ?: state.shots[photo.source]
            Box(Modifier.fillMaxWidth().aspectRatio(if (places.wide) 16f / 9 else 1f).clip(ThumbShape).background(Color.Black), Alignment.Center) {
                if (whole != null) Image(whole, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
            Spacer(Modifier.height(10.dp))
            Words(stringResource(stepWords(photo, waits)), FilmType.Body, color = if (waits || photo.step == PhotoStep.FAILED) FilmColors.Warning else FilmColors.Second, lines = 2)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                CardButton(stringResource(R.string.series_keep), Color(0x24FFFFFF), "series-keep", Modifier.weight(1f), keep)
                if (!(photo.film && state.filming)) CardButton(stringResource(R.string.series_remove), FilmColors.Stop, "series-remove", Modifier.weight(1f), remove)
            }
        }
    }
}

@Composable
private fun CardButton(words: String, ground: Color, tag: String, modifier: Modifier, press: () -> Unit) =
    Box(modifier.height(46.dp).background(ground, CircleShape).testTag(tag).press(press = press).padding(horizontal = 8.dp), Alignment.Center) {
        Words(words, FilmType.CaptionStrong.copy(textAlign = TextAlign.Center), lines = 2)
    }

/** The thumb's row: the message, the shutter, the button that streams while it is held, and Done. */
@Composable
private fun Thumb(places: SeriesPlaces, state: FilmState, view: SeriesView, online: Boolean, words: String, message: () -> Unit, done: () -> Unit, hold: (Boolean) -> Unit, tell: (String) -> Unit, shoot: () -> Unit) {
    val scope = rememberCoroutineScope()
    val pressed = remember { Animatable(1f) }
    val shutter = stringResource(R.string.film_photo)
    val ring = if (online) Color.White else FilmColors.Warning
    Box(
        Modifier.at(places.shutter).testTag("series-shutter").semantics { contentDescription = shutter }.press {
            scope.launch { pressed.animateTo(0.86f, tween(60)); pressed.animateTo(1f, tween(90)) }
            shoot()
        },
        Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Color(0x59000000))
            drawCircle(ring, size.width / 2 - 1.75.dp.toPx(), style = Stroke(3.5.dp.toPx()))
            drawCircle(if (online) FilmColors.Hand else FilmColors.Warning, 28.dp.toPx() * pressed.value)
        }
        FilmIcon(if (online) FilmIcons.Send else FilmIcons.Clock, 26.dp, FilmColors.Ink)
    }
    Label(places.shutter, if (online) stringResource(R.string.series_sends_to, "\u2068${state.to}\u2069") else stringResource(R.string.series_waits), 100f, if (online) FilmColors.Text else FilmColors.Warning)

    if (!state.filming) {
        val name = stringResource(R.string.series_message)
        val written = words.isNotBlank()
        Box(Modifier.at(places.message).testTag("series-message").semantics { contentDescription = name; if (written) stateDescription = words }.press(press = message), Alignment.Center) {
            Box(Modifier.fillMaxSize().background(if (written) FilmColors.Hand else FilmColors.Deep, CircleShape).border(1.2.dp, FilmColors.Outline, CircleShape), Alignment.Center) { FilmIcon(if (written) FilmIcons.Check else FilmIcons.Pen, 21.dp, if (written) FilmColors.Ink else FilmColors.Text) }
        }
        if (!places.wide) Label(places.message, name, 62f)
        if (view.photos.isNotEmpty() || state.coming > 0) {
            val end = stringResource(R.string.series_done)
            Box(Modifier.at(places.done).testTag("series-done").semantics { contentDescription = end }.press(press = done), Alignment.Center) {
                Box(Modifier.fillMaxSize().background(FilmColors.Deep, CircleShape).border(1.2.dp, FilmColors.Outline, CircleShape), Alignment.Center) { FilmIcon(FilmIcons.Check, 22.dp) }
            }
            if (!places.wide) Label(places.done, end, 54f)
        }
    }
    HoldButton(places, state, hold, tell)
}

/**
 * Streams a film for as long as it is held (hen, 2026-12-28: "while holding it will stream a film until i releases"). The finger may wander
 * from it; only letting go ends the film. A tap says how it works.
 */
@Composable
private fun HoldButton(places: SeriesPlaces, state: FilmState, hold: (Boolean) -> Unit, tell: (String) -> Unit) {
    val touch = LocalHapticFeedback.current
    val holds by rememberUpdatedState(hold)
    val tells by rememberUpdatedState(tell)
    var held by remember { mutableStateOf(false) }
    val name = stringResource(R.string.series_hold)
    val hint by rememberUpdatedState(stringResource(R.string.series_hold_told, state.to))
    Box(
        Modifier.at(places.hold).testTag("series-hold").semantics { contentDescription = name; role = androidx.compose.ui.semantics.Role.Button; onClick { tells(hint); true } }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    if (withTimeoutOrNull(SeriesPlaces.HOLD_MS) { up(down.id); true } != null) {
                        tells(hint)
                        return@awaitEachGesture
                    }
                    held = true
                    touch.performHapticFeedback(HapticFeedbackType.LongPress)
                    holds(true)
                    try {
                        up(down.id)
                    } finally {
                        held = false
                        holds(false)
                    }
                }
            },
        Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(FilmColors.Deep)
            drawCircle(if (held) FilmColors.Go else Color.White, size.width / 2 - 1.25.dp.toPx(), style = Stroke((if (held) 4f else 2.5f).dp.toPx()))
            drawCircle(FilmColors.Go, (if (held) 22 else 15).dp.toPx(), Offset(size.width / 2, size.height / 2))
        }
    }
    if (!places.wide) Label(places.hold, if (held || state.filming) stringResource(R.string.series_let_go) else name, 68f, lines = 2)
}

/** Until finger [id] is up. */
private suspend fun AwaitPointerEventScope.up(id: PointerId) {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: return
        change.consume()
        if (!change.pressed) return
    }
}

/** A button's word, under it. */
@Composable
private fun Label(under: FilmBox, words: String, width: Float, ink: Color = FilmColors.Second, lines: Int = 1) = Box(Modifier.at(FilmBox(under.centreX - width / 2, under.bottom + 3, width, 30f)), Alignment.TopCenter) {
    Words(words, FilmType.Tiny.copy(shadow = FilmType.Shade, textAlign = TextAlign.Center), color = ink, lines = lines)
}
