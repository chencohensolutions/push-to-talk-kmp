package com.chencohen.ptt.filmtest

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.film.FilmBox
import com.chencohen.ptt.film.FilmPlaces
import com.chencohen.ptt.film.FilmRoom
import com.chencohen.ptt.film.FilmSpot
import com.chencohen.ptt.film.HandScale
import com.chencohen.ptt.film.ZoomDial
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the phone keeps of the screen for its cutout and bars, in dp. */
data class FilmEdges(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f)

private enum class Dial { Focus, Light, Colour, Zoom }

/** Focus as it lies on its ruler: near at the left, far at the right (the camera counts the other way). */
private val FOCUS = HandScale(0f, 1f, rest = null)
private val SHARE = HandScale(-1f, 1f, rest = 0f)

private const val MOVE = 300

/**
 * Talk's camera (hen chose Fable's design A, 2026-12-22; docs/screens/film-test.md): the picture fills the screen, what a
 * thumb does again and again stands still at the bottom, and what is set once opens over it and leaves by itself. Left
 * to right in every language for now: the test's words are English. [picture] is the camera's own picture.
 */
@Composable
fun FilmScreen(state: FilmState, camera: FilmActions, edges: FilmEdges, film: () -> Unit, close: () -> Unit, picture: @Composable (Modifier) -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        val density = LocalDensity.current.density
        var wide by remember { mutableFloatStateOf(0f) }
        var high by remember { mutableFloatStateOf(0f) }
        Box(Modifier.fillMaxSize().background(Color.Black).onSizeChanged { wide = it.width / density; high = it.height / density }) {
            if (wide > 0 && high > 0) {
                val places = remember(wide, high, edges, state.zooms.size) { FilmPlaces(wide, high, edges.left, edges.top, edges.right, edges.bottom, state.zooms.size) }
                Screen(state, camera, places, film, close, picture)
            }
        }
    }

@Composable
private fun Screen(state: FilmState, camera: FilmActions, places: FilmPlaces, film: () -> Unit, close: () -> Unit, picture: @Composable (Modifier) -> Unit) {
    val choice = state.choice
    val now by rememberUpdatedState(state)
    val density = LocalDensity.current.density
    val touch = LocalHapticFeedback.current
    var open by remember { mutableStateOf<Dial?>(null) }
    var settings by remember { mutableStateOf(false) }
    var card by remember { mutableStateOf(false) }
    var grid by remember { mutableStateOf(false) }
    var numbers by remember { mutableStateOf(false) }
    var resting by remember { mutableStateOf(false) }
    // The last touch on the screen, and whether a finger is on it: rulers leave and the screen rests by them.
    val fingers = remember { Fingers() }
    val places0 by rememberUpdatedState(places)

    LaunchedEffect(Unit) {
        while (true) {
            delay(200)
            if (fingers.down) continue
            val idle = nanos() - fingers.last
            if (idle > 3_000_000_000 && open != null) {
                open = null
                fingers.left = nanos()
            }
            if (idle > 5_000_000_000 && card) card = false
            resting = now.filming && open == null && !card && idle > 4_000_000_000
        }
    }
    LaunchedEffect(state.filming) { settings = false; card = false; open = null; fingers.last = nanos() }

    val rest by animateFloatAsState(if (resting) 0.3f else 1f, tween(if (resting) 600 else 150))
    val dim = Modifier.graphicsLayer { alpha = rest }
    val less = Modifier.graphicsLayer { alpha = if (rest >= 1f) 1f else 0.55f + (rest - 0.3f) / 0.7f * 0.45f }
    val least = Modifier.graphicsLayer { alpha = if (rest >= 1f) 1f else 0.8f + (rest - 0.3f) / 0.7f * 0.2f }

    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val x = down.position.x / density
                val y = down.position.y / density
                // While resting the first touch only wakes the screen, but a moment can't wait for that: Stop, Photo, Mark and Resume answer.
                val p = places0
                val answers = p.stop.holds(x, y) || p.photo.holds(x, y) || p.mark.holds(x, y) || now.paused && y < p.row1 + 22 && x < p.rowStart + 220
                val swallow = resting && !answers
                fingers.down = true
                fingers.last = nanos()
                resting = false
                if (swallow) down.consume()
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (swallow) event.changes.forEach { it.consume() }
                    fingers.last = nanos()
                } while (event.changes.any { it.pressed })
                fingers.down = false
            }
        },
    ) {
        Picture(state, camera, places, picture) {
            // A tap beside an open ruler only puts it away, also when it left by itself just before the finger came.
            val puts = open != null || nanos() - fingers.left < 600_000_000
            open = null
            puts
        }
        Shades(places)
        if (grid) Grid()

        // Above: what it is doing, and for whom.
        Top(state, places, dim, least, settings, { settings = !settings }, { card = true }, { camera.pause(false) }, camera, close)
        if (numbers && state.filming && !card) {
            Words(state.numbers, FilmType.Small, Modifier.absoluteOffset(places.rowStart.dp, (places.notices + if (state.paused) 36 else 0).dp).widthIn(max = 300.dp).background(FilmColors.Panel, RoundedCornerShape(14.dp)).padding(10.dp, 7.dp).testTag("film-numbers"), lines = 8)
        }

        // Below: the thumb's.
        Hands(state, camera, places, open, dim, onOpen = { open = it })
        Zooms(state, camera, places, dim, onOpen = { open = Dial.Zoom })
        Ruler(state, camera, places, open)
        Strips(state, camera, places, hidden = open != null)
        GoAndStop(state, places, least, hinted = open == null, film)
        AnimatedVisibility(state.filming, enter = fadeIn(tween(MOVE)) + scaleIn(tween(MOVE), 0.6f), exit = fadeOut(tween(MOVE))) {
            Box(Modifier.fillMaxSize()) {
                Mark(state, places, less) { open = null; touch.performHapticFeedback(HapticFeedbackType.LongPress); camera.mark() }
                if (state.takesPictures) Photo(places, less) { open = null; touch.performHapticFeedback(HapticFeedbackType.TextHandleMove); camera.takePicture() }
            }
        }

        // Over it all: what opens at the top.
        val shade by animateFloatAsState(if (settings) 0.25f else if (card) 0.2f else 0f, tween(MOVE))
        if (shade > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = shade)))
        if (settings || card) Box(Modifier.fillMaxSize().press { settings = false; card = false })
        Opening(settings, TransformOrigin(1f, 0f), places.panel) { Settings(state, camera, grid, { grid = !grid }, numbers, { numbers = !numbers }) }
        Opening(card, TransformOrigin(0f, 0f), places.card) { LiveCard(state, camera, numbers, { numbers = !numbers }) { card = false } }
        // Its own pill over the shade, so it closes what it opened.
        if (settings) SettingsPill(state, true, Modifier.align(Alignment.TopStart), places) { settings = false }
    }
}

private class Fingers {
    @Volatile var down = false
    @Volatile var last = System.nanoTime()

    /** When a ruler last left by itself. */
    @Volatile var left = 0L
}

private fun nanos() = System.nanoTime()

@Composable
private fun Opening(open: Boolean, from: TransformOrigin, box: FilmBox, content: @Composable () -> Unit) =
    AnimatedVisibility(open, enter = fadeIn(tween(MOVE)) + scaleIn(tween(MOVE), 0.85f, from), exit = fadeOut(tween(MOVE)) + scaleOut(tween(MOVE), 0.85f, from), modifier = Modifier.absoluteOffset(box.x.dp, box.y.dp)) {
        Column(
            Modifier.width(box.width.dp).heightIn(max = box.height.dp).clip(CardShape).background(FilmColors.Card).border(1.dp, FilmColors.Hairline, CardShape)
                .press {}.verticalScroll(rememberScrollState()).padding(16.dp, 14.dp),
        ) { content() }
    }

// ---- the picture ----

/** The camera's picture, filling the screen, with its touches: a tap, a long press, two fingers. [onTap]: true when the tap was for something else. */
@Composable
private fun Picture(state: FilmState, camera: FilmActions, places: FilmPlaces, picture: @Composable (Modifier) -> Unit, onTap: () -> Boolean) {
    val now by rememberUpdatedState(state)
    val taken by rememberUpdatedState(onTap)
    val touch = LocalHapticFeedback.current
    var at by remember { mutableStateOf<Offset?>(null) }
    var hold by remember { mutableStateOf(false) }
    var turn by remember { mutableStateOf(0) }
    val across = if (places.wide) 16f else 9f
    val down = if (places.wide) 9f else 16f
    val scale = maxOf(places.width / across, places.height / down)
    val box = FilmBox.around(places.width / 2, places.height / 2, across * scale, down * scale)
    Box(
        Modifier.fillMaxSize().testTag("film-view")
            .pointerInput(places) {
                fun set(p: Offset, long: Boolean) {
                    if (taken() && !long) return
                    val spot = FilmSpot.touched(p.x, p.y, size.width.toFloat(), size.height.toFloat(), across, down) ?: return
                    at = p
                    hold = long
                    turn++
                    if (long) touch.performHapticFeedback(HapticFeedbackType.LongPress)
                    camera.touch(spot, long)
                }
                detectTapGestures(onLongPress = { set(it, true) }, onTap = { set(it, false) })
            }
            .pointerInput(places) {
                detectTransformGestures { _, _, by, _ ->
                    val s = now
                    if (by != 1f) camera.choose(s.choice.copy(zoom = ZoomDial(s.least, s.most).pinched(s.choice.zoom, by)))
                }
            },
    ) { picture(Modifier.at(box)) }
    // The place touched, for two seconds.
    val seen = remember { Animatable(0f) }
    val size = remember { Animatable(1f) }
    LaunchedEffect(turn) {
        if (turn == 0) return@LaunchedEffect
        launch { size.snapTo(1.2f); size.animateTo(1f, tween(150)) }
        seen.animateTo(1f, tween(100))
        delay(2_000)
        seen.animateTo(0f, tween(MOVE))
    }
    val p = at
    val density = LocalDensity.current.density
    if (p != null && seen.value > 0f) {
        Box(Modifier.at(FilmBox.around(p.x / density, p.y / density, 72f)).graphicsLayer { alpha = seen.value; scaleX = size.value; scaleY = size.value }, Alignment.Center) {
            Box(Modifier.fillMaxSize().border(if (hold) 5.5.dp else 4.dp, Color(0x59000000), RoundedCornerShape(15.dp)))
            Box(Modifier.fillMaxSize().padding(1.dp).border(if (hold) 3.5.dp else 2.dp, Color.White, RoundedCornerShape(14.dp)))
            if (hold) FilmIcon(FilmIcons.Lock, 22.dp)
        }
    }
}

/** What makes the words readable over a bright picture. */
@Composable
private fun Shades(places: FilmPlaces) = Canvas(Modifier.fillMaxSize()) {
    val top = (if (places.wide) 100 else 170).dp.toPx()
    drawRect(Brush.verticalGradient(listOf(Color(0xA8000000), Color.Transparent), 0f, top), size = Size(size.width, top))
    if (places.wide) {
        val from = size.width - 330.dp.toPx()
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color(0xCC000000)), from, size.width), Offset(from, 0f), Size(size.width - from, size.height))
    } else {
        val from = size.height - 330.dp.toPx()
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD1000000)), from, size.height), Offset(0f, from), Size(size.width, size.height - from))
    }
}

@Composable
private fun Grid() = Canvas(Modifier.fillMaxSize()) {
    for (i in 1..2) {
        drawLine(Color(0x6BFFFFFF), Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), 1.dp.toPx())
        drawLine(Color(0x6BFFFFFF), Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), 1.dp.toPx())
    }
}

// ---- the top ----

@Composable
private fun BoxScope.Top(
    state: FilmState, places: FilmPlaces, dim: Modifier, least: Modifier, settings: Boolean, onSettings: () -> Unit, onCard: () -> Unit, onResume: () -> Unit, camera: FilmActions, close: () -> Unit,
) {
    val choice = state.choice
    val room = FilmRoom.seconds(state.free, choice.written)
    val line = Modifier.absoluteOffset(places.rowStart.dp).width((places.rowEnd - places.rowStart).dp)
    if (!state.filming) {
        RoundButton(FilmIcons.Close, Modifier.at(FilmBox.around(places.rowStart + 18, places.row1, 44f)).testTag("film-close"), close)
        if (!settings) SettingsPill(state, false, Modifier.align(Alignment.TopStart), places, onSettings)
        Row(line.absoluteOffset(y = (places.row2 - 14).dp), verticalAlignment = Alignment.CenterVertically) {
            TopPill { Words("Nothing is sent", FilmType.Caption) }
            Spacer(Modifier.weight(1f))
            if (state.free > 0) {
                val short = room < FilmRoom.SHORT
                TopPill(Modifier.testTag("film-room"), edge = if (short) FilmColors.Warning else null) { Words("Room for ${FilmRoom.words(room)}", FilmType.SmallStrong, color = if (short) FilmColors.Warning else FilmColors.Text) }
            }
        }
        Column(line.absoluteOffset(y = places.notices.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (state.camera.isNotEmpty()) Notice(state.camera, "film-camera")
            if (state.message.isNotEmpty()) Notice(state.message, "film-message", lines = 6)
        }
        return
    }
    val time = FilmRoom.clock(state.seconds)
    if (state.paused) {
        Row(
            Modifier.absoluteOffset(places.rowStart.dp, (places.row1 - 22).dp).height(44.dp).background(Color(0xB8000000), CircleShape).border(1.5.dp, FilmColors.Warning, CircleShape)
                .testTag("film-live-resume").press(press = onResume).padding(start = 12.dp, end = 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilmIcon(FilmIcons.Pause, 16.dp, FilmColors.Warning)
            Words("PAUSED $time", FilmType.BodyStrong)
            Box(Modifier.padding(start = 4.dp).height(34.dp).background(FilmColors.Hand, CircleShape).padding(horizontal = 14.dp), Alignment.Center) { Words("Resume", FilmType.CaptionStrong, color = FilmColors.Ink) }
        }
    } else {
        Box(Modifier.absoluteOffset(places.rowStart.dp, (places.row1 - 22).dp).height(44.dp).then(least).testTag("film-live-chip").press(press = onCard), Alignment.Center) {
            Row(Modifier.height(32.dp).background(FilmColors.Live, CircleShape).border(1.dp, Color(0x2EFFFFFF), CircleShape).padding(start = 11.dp, end = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(8.dp).background(FilmColors.LiveDot, CircleShape))
                // Not "LIVE": nothing leaves the phone in the test.
                Words("FILMING $time", FilmType.BodyStrong, Modifier.testTag("film-time"))
                FilmIcon(FilmIcons.Down, 14.dp)
            }
        }
    }
    Row(line.absoluteOffset(y = (places.row1 - 14).dp).height(28.dp), Arrangement.End, Alignment.CenterVertically) {
        if (room < FilmRoom.SHORT && state.free > 0) {
            val urgent = room < FilmRoom.URGENT
            val ink = if (urgent) FilmColors.Ink else FilmColors.Warning
            TopPill(Modifier.testTag("film-time-left"), if (urgent) FilmColors.Warning else Color(0xA8000000), FilmColors.Warning) {
                FilmIcon(FilmIcons.Clock, 15.dp, ink)
                Spacer(Modifier.width(5.dp))
                Words("${room / 60} min left", FilmType.CaptionStrong, color = ink)
            }
        } else {
            Words(quality(state, bitrate = false), FilmType.Tiny, dim.border(1.2.dp, Color(0xBFFFFFFF), RoundedCornerShape(5.dp)).padding(6.dp, 2.dp))
        }
    }
    Row(line.absoluteOffset(y = (places.row2 - 14).dp), verticalAlignment = Alignment.CenterVertically) {
        TopPill(dim) { Words("Nothing is sent", FilmType.Caption) }
        Spacer(Modifier.weight(1f))
        SoundLevel(camera, choice.natural, dim, onCard)
    }
    if (state.paused) Box(Modifier.absoluteOffset(places.rowStart.dp, places.notices.dp)) { Notice("Still filming · the live film waits", "film-notice", icon = true) }
    else if (choice.held) Box(Modifier.absoluteOffset(places.rowStart.dp, places.notices.dp)) { Passing(choice.spot) { Notice("Locked · tap the picture to free", "film-notice") } }
}

/** Something said for three seconds after [key] changes. */
@Composable
private fun Passing(key: Any?, content: @Composable () -> Unit) {
    var on by remember(key) { mutableStateOf(true) }
    LaunchedEffect(key) { delay(3_000); on = false }
    AnimatedVisibility(on, enter = fadeIn(tween(200)), exit = fadeOut(tween(MOVE))) { content() }
}

@Composable
private fun Notice(words: String, tag: String, icon: Boolean = false, lines: Int = 2) = Row(
    Modifier.testTag(tag).clip(RoundedCornerShape(14.dp)).background(FilmColors.Panel).border(1.dp, FilmColors.Hairline, RoundedCornerShape(14.dp)).padding(10.dp, 5.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (icon) {
        FilmIcon(FilmIcons.Pause, 16.dp, FilmColors.Warning)
        Spacer(Modifier.width(6.dp))
    }
    Words(words, FilmType.Caption, lines = lines)
}

private fun quality(state: FilmState, bitrate: Boolean) = listOfNotNull(
    if (state.choice.hdr) "4K HDR" else "4K", "${state.choice.fps}", if (bitrate) "${state.choice.originalBitrate / 1_000_000} Mbit" else null,
).joinToString(" · ")

@Composable
private fun SettingsPill(state: FilmState, open: Boolean, modifier: Modifier, places: FilmPlaces, press: () -> Unit) = Row(
    modifier.absoluteOffset(places.rowStart.dp, (places.row1 - 22).dp).width((places.rowEnd - places.rowStart).dp).height(44.dp), Arrangement.End, Alignment.CenterVertically,
) {
    val ink = if (open) FilmColors.Ink else FilmColors.Text
    Row(
        Modifier.height(36.dp).background(if (open) FilmColors.Hand else FilmColors.Scrim, CircleShape).then(if (open) Modifier else Modifier.border(1.2.dp, FilmColors.Outline, CircleShape))
            .testTag("film-settings").press(press = press).padding(start = 13.dp, end = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Words(quality(state, bitrate = true), FilmType.CaptionStrong, color = ink)
        FilmIcon(FilmIcons.Down, 15.dp, ink)
    }
}

/** How loud it is, ten times a second; orange once it distorts. */
@Composable
private fun SoundLevel(camera: FilmActions, natural: Boolean, dim: Modifier, press: () -> Unit) {
    var level by remember { mutableStateOf<FilmLevel?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            level = camera.level()
            delay(100)
        }
    }
    val hot = level?.hot == true
    TopPill((if (hot) Modifier else dim).testTag("film-sound").press(press = press), if (hot) Color(0xA8000000) else FilmColors.Scrim, if (hot) FilmColors.Warning else null) {
        val ink = if (hot) FilmColors.Warning else FilmColors.Text
        FilmIcon(FilmIcons.Mic, 16.dp, ink)
        Spacer(Modifier.width(6.dp))
        if (natural) {
            Words("Natural", FilmType.SmallStrong, color = ink)
            Spacer(Modifier.width(6.dp))
        }
        val share by animateFloatAsState(level?.share ?: 0f, tween(100))
        Canvas(Modifier.size(40.dp, 6.dp)) {
            val round = CornerRadius(size.height / 2)
            drawRoundRect(Color(0x3DFFFFFF), cornerRadius = round)
            if (share > 0f) drawRoundRect(ink, size = Size(maxOf(size.width * share, size.height), size.height), cornerRadius = round)
        }
    }
}

// ---- the panels ----

@Composable
private fun Rule() = Box(Modifier.fillMaxWidth().height(1.dp).background(FilmColors.Hairline))

@Composable
private fun SettingRow(name: String, note: String? = null, control: @Composable () -> Unit) {
    Rule()
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Words(name, FilmType.Row)
            if (note != null) Words(note, FilmType.Small, color = FilmColors.Muted, lines = 2)
        }
        control()
    }
}

/** What is set before filming, and stays for the whole film. */
@Composable
private fun Settings(state: FilmState, camera: FilmActions, grid: Boolean, onGrid: () -> Unit, numbers: Boolean, onNumbers: () -> Unit) {
    val choice = state.choice
    Words("Before filming", FilmType.Caption, color = FilmColors.Muted)
    Spacer(Modifier.height(12.dp))
    Words("The original's quality", FilmType.Row)
    Words("The 4K film kept on this phone. Mbit/s.", FilmType.Small, color = FilmColors.Muted)
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(10, 30, 50, 80).forEach { rate ->
            val on = choice.originalBitrate == rate * 1_000_000
            val ink = if (on) FilmColors.Ink else FilmColors.Text
            Column(
                Modifier.weight(1f).height(84.dp).clip(RoundedCornerShape(12.dp)).background(if (on) FilmColors.Hand else Color(0x1AFFFFFF)).testTag("film-original-$rate")
                    .press { camera.choose(choice.copy(originalBitrate = rate * 1_000_000)) },
                Arrangement.Center, Alignment.CenterHorizontally,
            ) {
                Words("$rate", FilmType.Title, color = ink)
                Words("Mbit/s", FilmType.Tiny, color = if (on) FilmColors.Ink else FilmColors.Second)
                Words("${FilmRoom.gbAnHour(rate * 1_000_000L)} GB/h", FilmType.SmallStrong, color = ink)
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Row {
        Words("Room for ${FilmRoom.words(FilmRoom.seconds(state.free, choice.written))}", FilmType.BodyStrong)
        Words(" · ${state.free / 1_000_000_000} GB free", FilmType.Body, color = FilmColors.Muted)
    }
    Spacer(Modifier.height(10.dp))
    SettingRow("HDR", "Truer stage lights") { FilmSwitch(choice.hdr, Modifier.testTag("film-hdr")) { camera.choose(choice.copy(hdr = !choice.hdr)) } }
    SettingRow("Pictures a second") {
        FilmChoiceRow(listOf(30 to "30", 60 to "60"), choice.fps, { Modifier.testTag("film-fps-$it") }) { camera.choose(choice.copy(fps = it)) }
    }
    if (state.steadies) SettingRow("Stabilizer", "Steadier, a little closer in") { FilmSwitch(choice.steady, Modifier.testTag("film-steady")) { camera.choose(choice.copy(steady = !choice.steady)) } }
    SettingRow("Sound quality", "The original's, kbit/s") {
        FilmChoiceRow(state.sounds.map { it to "${it / 1000}" }, choice.soundBitrate, { Modifier.testTag("film-sound-${if (it == state.sounds.last()) "best" else "${it / 1000}"}") }) { camera.choose(choice.copy(soundBitrate = it)) }
    }
    NaturalSound(state, camera)
    SettingRow("Grid") { FilmSwitch(grid, Modifier.testTag("film-grid"), turn = onGrid) }
    SettingRow("Test numbers") { FilmSwitch(numbers, Modifier.testTag("film-show-numbers"), turn = onNumbers) }
}

/** Before filming and during it. */
@Composable
private fun NaturalSound(state: FilmState, camera: FilmActions) = SettingRow("Natural sound", "As the microphone hears it, best for music") {
    FilmSwitch(state.choice.natural, Modifier.testTag("film-natural")) { camera.choose(state.choice.copy(natural = !state.choice.natural)) }
}

/** The live side, from its chip: pausing it, and what the test lets be tried while filming. */
@Composable
private fun LiveCard(state: FilmState, camera: FilmActions, numbers: Boolean, onNumbers: () -> Unit, close: () -> Unit) {
    val choice = state.choice
    Words("The live film", FilmType.Row)
    Words("In this test it is saved beside the original", FilmType.Caption, color = FilmColors.Muted, lines = 2)
    Spacer(Modifier.height(12.dp))
    Row(
        Modifier.fillMaxWidth().height(48.dp).border(1.5.dp, Color(0xCCFFFFFF), CircleShape).testTag("film-live-pause").press { camera.pause(true); close() },
        Arrangement.Center, Alignment.CenterVertically,
    ) {
        FilmIcon(FilmIcons.Pause, 17.dp)
        Spacer(Modifier.width(8.dp))
        Words("Pause the live", FilmType.Row)
    }
    Spacer(Modifier.height(7.dp))
    Words("You keep filming.", FilmType.Small, color = FilmColors.Muted)
    Spacer(Modifier.height(10.dp))
    if (state.steadies) SettingRow("Stabilizer", "Turning it stops the film for half a second") { FilmSwitch(choice.steady, Modifier.testTag("film-steady")) { camera.choose(choice.copy(steady = !choice.steady)) } }
    NaturalSound(state, camera)
    SettingRow("Live quality", "Mbit/s") {
        FilmChoiceRow(listOf(5_000_000 to "5", 3_000_000 to "3", 1_500_000 to "1.5"), choice.liveBitrate, { Modifier.testTag("film-live-$it") }) { camera.choose(choice.copy(liveBitrate = it)) }
    }
    SettingRow("Test numbers") { FilmSwitch(numbers, Modifier.testTag("film-show-numbers"), turn = onNumbers) }
}

// ---- the bottom ----

@Composable
private fun Hands(state: FilmState, camera: FilmActions, places: FilmPlaces, open: Dial?, dim: Modifier, onOpen: (Dial?) -> Unit) {
    val choice = state.choice
    val hand = choice.hand
    val last = remember { LongArray(3) }
    // A second tap soon after the first gives a white button back to the camera.
    fun press(dial: Dial, own: Boolean, back: FilmChoice) {
        val twice = nanos() - last[dial.ordinal] < 300_000_000
        last[dial.ordinal] = nanos()
        if (twice && !own) {
            camera.choose(back)
            onOpen(null)
        } else {
            onOpen(if (open == dial) null else dial)
        }
    }
    val focusOwn = hand.focus == null && !choice.held
    HandPill("Focus", FilmIcons.Focus, "film-focus", places.hands[0], if (choice.held && hand.focus == null) "Locked" else if (focusOwn) "Auto" else "By hand", focusOwn, choice.held && hand.focus == null, open == Dial.Focus, dim, hand.focus?.let { 1 - it }) {
        press(Dial.Focus, focusOwn, choice.focusFreed())
    }
    val lightLocked = choice.held && hand.light == 0f
    val lightOwn = hand.light == 0f && !choice.held
    HandPill("Light", FilmIcons.Light, "film-light", places.hands[1], if (lightLocked) "Locked" else if (lightOwn) "Auto" else signed(hand.light * 2), lightOwn, lightLocked, open == Dial.Light, dim, null) {
        press(Dial.Light, lightOwn, choice.lightFreed())
    }
    val colourLocked = choice.colourLock && hand.warmth == 0f
    val colourOwn = hand.warmth == 0f && !choice.colourLock
    HandPill("Colour", FilmIcons.Colour, "film-warmth", places.hands[2], if (colourLocked) "Locked" else "Auto", colourOwn, colourLocked, open == Dial.Colour, dim, if (hand.warmth == 0f) null else SHARE.place(hand.warmth), colours = true) {
        press(Dial.Colour, colourOwn, choice.colourFreed())
    }
}

/** Back to the camera's own; a lock on the picture holds focus and light together, so either lets both go. */
private fun FilmChoice.focusFreed() = copy(hand = hand.copy(focus = null), spot = null, held = false)
private fun FilmChoice.lightFreed() = copy(hand = hand.copy(light = 0f), spot = if (held) null else spot, held = false)
private fun FilmChoice.colourFreed() = copy(hand = hand.copy(warmth = 0f), colourLock = false)

private fun signed(value: Float): String {
    val tenths = kotlin.math.round(value * 10).toInt()
    return (if (tenths > 0) "+" else if (tenths < 0) "−" else "") + if (tenths == 0) "0" else "${kotlin.math.abs(tenths) / 10}.${kotlin.math.abs(tenths) % 10}"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Zooms(state: FilmState, camera: FilmActions, places: FilmPlaces, dim: Modifier, onOpen: () -> Unit) {
    val choice = state.choice
    val now by rememberUpdatedState(state)
    val chosen = state.zooms.indexOfLast { it <= choice.zoom + 0.01f }.coerceAtLeast(0)
    val first = places.zoom.first()
    val lastBox = places.zoom.last()
    val all = FilmBox(minOf(first.x, lastBox.x), minOf(first.y, lastBox.y), maxOf(first.right, lastBox.right) - minOf(first.x, lastBox.x), maxOf(first.bottom, lastBox.bottom) - minOf(first.y, lastBox.y))
    Box(
        // A drag across the buttons is the dial already.
        Modifier.at(all).testTag("film-zoom").pointerInput(places) {
            var from = 1f
            var moved = 0f
            detectDragGestures(onDragStart = { from = now.choice.zoom; moved = 0f; onOpen() }) { change, by ->
                change.consume()
                moved += (if (places.wide) -by.y else by.x) / (232 * density)
                val s = now
                camera.choose(s.choice.copy(zoom = ZoomDial(s.least, s.most).dragged(from, moved)))
            }
        },
    ) {
        places.zoom.forEachIndexed { i, box ->
            val on = i == chosen
            Box(
                Modifier.at(box.copy(x = box.x - all.x, y = box.y - all.y)).then(if (on) Modifier else dim).testTag("film-zoom-${state.zooms[i]}")
                    .combinedClickable(remember { MutableInteractionSource() }, null, onLongClick = onOpen) { camera.choose(choice.copy(zoom = state.zooms[i])) },
                Alignment.Center,
            ) {
                Box(Modifier.size(if (on) 44.dp else 36.dp).background(if (on) FilmColors.Hand else FilmColors.Deep, CircleShape), Alignment.Center) {
                    Words(if (on) ZoomDial.words(choice.zoom) else ZoomDial.words(state.zooms[i]).removeSuffix("×"), if (on) FilmType.CaptionStrong else FilmType.Caption, color = if (on) FilmColors.Ink else FilmColors.Text)
                }
            }
        }
    }
}

/** The one ruler: whichever button is open, or the zoom's dial. */
@Composable
private fun Ruler(state: FilmState, camera: FilmActions, places: FilmPlaces, open: Dial?) {
    var shown by remember { mutableStateOf(Dial.Focus) }
    if (open != null) shown = open
    val from = when (shown) {
        Dial.Zoom -> 0.5f
        else -> ((places.hands[shown.ordinal].centreX - places.ruler.x) / places.ruler.width).coerceIn(0f, 1f)
    }
    val origin = TransformOrigin(from, if (places.wide) 0.5f else 1f)
    val buzz = buzzing()
    val now by rememberUpdatedState(state)
    var began by remember { mutableFloatStateOf(0f) }
    fun set(next: FilmChoice, notch: Boolean) {
        if (next == now.choice) return
        buzz(notch)
        camera.choose(next)
    }
    AnimatedVisibility(open != null, enter = fadeIn(tween(MOVE)) + scaleIn(tween(MOVE), 0.6f, origin), exit = fadeOut(tween(MOVE)) + scaleOut(tween(MOVE), 0.6f, origin), modifier = Modifier.at(places.ruler)) {
        val choice = state.choice
        val hand = choice.hand
        when (shown) {
            Dial.Focus -> {
                fun to(place: Float) = set(now.choice.copy(hand = now.choice.hand.copy(focus = 1 - place), spot = if (now.choice.held) now.choice.spot else null), FOCUS.ticks(place))
                val own = hand.focus == null && !choice.held
                // On Auto the knob follows the lens.
                var lens by remember { mutableFloatStateOf(1 - camera.focusNow) }
                LaunchedEffect(own) { while (own) { lens = 1 - camera.focusNow; delay(100) } }
                FilmRuler(
                    RulerLook(
                        "Focus", FilmIcons.Focus, if (own) "Auto" else if (hand.focus == null) "Locked" else "By hand", "film-focus-scale",
                        List(17) { Tick(it / 16f, if (it % 4 == 0) 1 else 0) }, "Near" to "Far", hand.focus?.let { 1 - it } ?: lens, auto = hand.focus == null,
                        tapped = { to(FOCUS.tapped(it)) }, dragBegan = { began = 1 - (now.choice.hand.focus ?: camera.focusNow) }, dragged = { to(FOCUS.dragged(began, it)) },
                    ), Modifier.fillMaxSize(),
                ) { RulerChip("Auto", "film-focus-auto", own) { camera.choose(choice.focusFreed()) } }
            }
            Dial.Light -> {
                fun to(value: Float) = set(now.choice.copy(hand = now.choice.hand.copy(light = value)), SHARE.ticks(value))
                val own = hand.light == 0f && !choice.held
                FilmRuler(
                    RulerLook(
                        "Light", FilmIcons.Light, if (own) "Auto" else if (hand.light == 0f) "Locked" else signed(hand.light * 2), "film-light-scale",
                        List(17) { Tick(it / 16f, if (it == 8) 2 else if (it % 4 == 0) 1 else 0, if (it % 4 == 0) signed(it / 4f - 2).removeSuffix(".0") else null) },
                        at = SHARE.place(hand.light), auto = hand.light == 0f, fromMiddle = true,
                        tapped = { to(SHARE.tapped(it)) }, dragBegan = { began = now.choice.hand.light }, dragged = { to(SHARE.dragged(began, it)) },
                    ), Modifier.fillMaxSize(),
                ) { RulerChip("Auto", "film-light-auto", own) { camera.choose(choice.lightFreed()) } }
            }
            Dial.Colour -> {
                fun to(value: Float) = set(now.choice.copy(hand = now.choice.hand.copy(warmth = value)), SHARE.ticks(value))
                val locked = choice.colourLock && hand.warmth == 0f
                val own = hand.warmth == 0f && !choice.colourLock
                FilmRuler(
                    RulerLook(
                        "Colour", FilmIcons.Colour, if (locked) "Locked" else if (own) "Auto" else if (hand.warmth > 0) "Warmer" else "Cooler", "film-warmth-scale",
                        List(5) { Tick(it / 4f, if (it == 2) 2 else 1) }, "Cooler" to "Warmer", SHARE.place(hand.warmth), auto = own, locked = locked, colours = true,
                        tapped = { to(SHARE.tapped(it)) }, dragBegan = { began = now.choice.hand.warmth }, dragged = { to(SHARE.dragged(began, it)) },
                    ), Modifier.fillMaxSize(),
                ) {
                    RulerChip("Lock", "film-colour-lock", locked, FilmIcons.Lock) { camera.choose(if (locked) choice.colourFreed() else choice.copy(colourLock = true, hand = hand.copy(warmth = 0f))) }
                    RulerChip("Auto", "film-warmth-auto", own) { camera.choose(choice.colourFreed()) }
                }
            }
            Dial.Zoom -> {
                val dial = remember(state.least, state.most) { ZoomDial(state.least, state.most) }
                fun to(value: Float) = set(now.choice.copy(zoom = value), dial.ticks(value))
                FilmRuler(
                    RulerLook(
                        "Zoom", FilmIcons.Zoom, ZoomDial.words(choice.zoom), "film-zoom-scale",
                        dial.steps.map { Tick(dial.place(it), 1, ZoomDial.words(it).removeSuffix("×")) }, at = dial.place(choice.zoom),
                        tapped = { to(dial.tapped(it)) }, dragBegan = { began = now.choice.zoom }, dragged = { to(dial.dragged(began, it)) },
                    ), Modifier.fillMaxSize(),
                ) {}
            }
        }
    }
}

/** "Marked · Undo" for three seconds, and the picture just taken for five. */
@Composable
private fun Strips(state: FilmState, camera: FilmActions, places: FilmPlaces, hidden: Boolean) {
    var marked by remember { mutableStateOf(false) }
    var known by remember { mutableStateOf(0) }
    LaunchedEffect(state.marks.size) {
        val more = state.marks.size > known
        known = state.marks.size
        marked = more
        if (more) { delay(3_000); marked = false }
    }
    var taken by remember { mutableStateOf(false) }
    LaunchedEffect(state.pictures) {
        taken = state.pictures > 0
        if (taken) { delay(5_000); taken = false }
    }
    val base = Modifier.absoluteOffset(places.rowStart.dp).width(((if (places.wide) places.ruler.right else places.width) - places.rowStart - 12).dp).height(places.stripsBottom.dp)
    Row(base, if (places.wide) Arrangement.spacedBy(8.dp) else Arrangement.SpaceBetween, Alignment.Bottom) {
        AnimatedVisibility(marked && !hidden && state.filming, enter = fadeIn(tween(200)) + scaleIn(tween(200), 0.9f), exit = fadeOut(tween(200))) {
            Row(
                Modifier.height(40.dp).background(FilmColors.Panel, CircleShape).border(1.dp, FilmColors.Hairline, CircleShape).testTag("film-mark-undo").press { camera.unmark() }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilmIcon(FilmIcons.Flag, 17.dp, FilmColors.LiveDot)
                Words("Marked ·", FilmType.Caption)
                Words("Undo", FilmType.CaptionStrong.copy(textDecoration = TextDecoration.Underline))
            }
        }
        if (!places.wide && !(marked && !hidden)) Spacer(Modifier.width(0.dp))
        AnimatedVisibility(taken && !hidden && state.filming, enter = fadeIn(tween(200)) + scaleIn(tween(200), 0.9f), exit = fadeOut(tween(200))) {
            Row(
                Modifier.height(56.dp).background(FilmColors.Panel, CardShape).border(1.dp, FilmColors.Hairline, CardShape).testTag("film-picture-saved").press { taken = false }.padding(start = 6.dp, end = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                state.picture?.let { Image(it, null, Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).border(1.5.dp, Color(0xF0FFFFFF), RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop) }
                FilmIcon(FilmIcons.Check, 18.dp)
                Column {
                    Words("Saved", FilmType.CaptionStrong)
                    Words("in gallery", FilmType.Tiny, color = FilmColors.Second)
                }
            }
        }
    }
}

/** A word under a round button, straight on the picture. */
@Composable
private fun Under(box: FilmBox, words: String, dim: Modifier) = Box(Modifier.at(FilmBox(box.centreX - 50, if (box.width > 60) box.bottom + 3 else box.bottom + 3, 100f, 18f)).then(dim), Alignment.TopCenter) {
    Words(words, FilmType.SmallStrong.copy(shadow = FilmType.Shade))
}

@Composable
private fun Mark(state: FilmState, places: FilmPlaces, dim: Modifier, press: () -> Unit) {
    val last = remember { LongArray(1) }
    Box(
        Modifier.at(places.mark).then(dim).testTag("film-mark").press {
            // A second tap at once is the same moment.
            if (nanos() - last[0] > 1_000_000_000) { last[0] = nanos(); press() }
        },
        Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize().background(FilmColors.Deep, CircleShape).border(1.2.dp, FilmColors.Outline, CircleShape), Alignment.Center) { FilmIcon(FilmIcons.Flag, 23.dp) }
        if (state.marks.isNotEmpty()) {
            Box(Modifier.align(Alignment.TopEnd).absoluteOffset(4.dp, (-4).dp).size(20.dp).background(FilmColors.Live, CircleShape).border(1.5.dp, Color(0x80FFFFFF), CircleShape), Alignment.Center) {
                Words("${state.marks.size}", FilmType.Tiny)
            }
        }
    }
    Under(places.labelled(places.mark), "Mark", dim)
}

/** Upright, the three words stand on one line, under the largest button. */
private fun FilmPlaces.labelled(box: FilmBox) = if (wide) box else box.copy(y = stop.y, height = stop.height)

@Composable
private fun Photo(places: FilmPlaces, dim: Modifier, press: () -> Unit) {
    val scope = rememberCoroutineScope()
    val disc = remember { Animatable(18f) }
    Canvas(
        Modifier.at(places.photo).then(dim).testTag("film-picture").press {
            scope.launch { disc.animateTo(15f, tween(60)); disc.animateTo(18f, tween(60)) }
            press()
        },
    ) {
        drawCircle(Color(0x59000000))
        drawCircle(Color.White, size.width / 2 - 1.25.dp.toPx(), style = Stroke(2.5.dp.toPx()))
        drawCircle(FilmColors.Hand, disc.value.dp.toPx())
    }
    Under(places.labelled(places.photo), "Photo", dim)
}

/**
 * The slide that starts and the Stop it becomes: one shape. The slide's end past 85% starts the film; the knob turns
 * into Stop's square and the track into its ring. Stop has to be held a second.
 */
@Composable
private fun GoAndStop(state: FilmState, places: FilmPlaces, least: Modifier, hinted: Boolean, film: () -> Unit) {
    val touch = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val on = state.filming || state.ending
    val go by animateFloatAsState(if (on) 1f else 0f, tween(MOVE, easing = FastOutSlowInEasing))
    val slid = remember { Animatable(0f) }
    val held = remember { Animatable(0f) }
    LaunchedEffect(state.filming, state.ready) { if (!state.filming && !state.ending) slid.animateTo(0f, tween(200)) }
    LaunchedEffect(state.filming) { held.snapTo(0f) }
    val begin by rememberUpdatedState(film)
    val now by rememberUpdatedState(state)
    val box = places.slide
    val stop = places.stop
    val way = (if (places.wide) box.height else box.width) - 56
    // The canvas holds both shapes.
    val area = FilmBox(minOf(box.x, stop.x), minOf(box.y, stop.y), maxOf(box.right, stop.right) - minOf(box.x, stop.x), maxOf(box.bottom, stop.bottom) - minOf(box.y, stop.y))
    val gone = if (state.ready || on) 1f else 0.4f
    Canvas(Modifier.at(area).then(if (on) least else Modifier.alpha(gone))) {
        fun mix(a: Float, b: Float) = (a + (b - a) * go).dp.toPx()
        val x = mix(box.x - area.x, stop.x - area.x + 2)
        val y = mix(box.y - area.y, stop.y - area.y + 2)
        val w = mix(box.width, stop.width - 4)
        val h = mix(box.height, stop.height - 4)
        val round = CornerRadius(minOf(w, h) / 2)
        drawRoundRect(Color(0f, 0f, 0f, 0.6f - 0.25f * go), Offset(x, y), Size(w, h), round)
        drawRoundRect(Color.White.copy(alpha = 0.4f + 0.6f * go), Offset(x, y), Size(w, h), round, Stroke(mix(1.5f, 4f)))
        val knobX = mix((if (places.wide) box.centreX else box.x + 28 + way * slid.value) - area.x, stop.centreX - area.x)
        val knobY = mix((if (places.wide) box.bottom - 28 - way * slid.value else box.centreY) - area.y, stop.centreY - area.y)
        val side = mix(46f, 26f)
        drawRoundRect(lerp(FilmColors.Go, FilmColors.Stop, go), Offset(knobX - side / 2, knobY - side / 2), Size(side, side), CornerRadius(mix(23f, 7f)))
        if (go < 0.5f) {
            // The knob's arrow, the way it goes.
            val a = 4.dp.toPx()
            val white = Color.White.copy(alpha = 1 - 2 * go)
            val line = 2.2.dp.toPx()
            if (places.wide) {
                drawLine(white, Offset(knobX - 1.4f * a, knobY + 0.7f * a), Offset(knobX, knobY - 0.7f * a), line, StrokeCap.Round)
                drawLine(white, Offset(knobX, knobY - 0.7f * a), Offset(knobX + 1.4f * a, knobY + 0.7f * a), line, StrokeCap.Round)
            } else {
                drawLine(white, Offset(knobX - 0.7f * a, knobY - 1.4f * a), Offset(knobX + 0.7f * a, knobY), line, StrokeCap.Round)
                drawLine(white, Offset(knobX + 0.7f * a, knobY), Offset(knobX - 0.7f * a, knobY + 1.4f * a), line, StrokeCap.Round)
            }
        }
        if (held.value > 0f) drawArc(FilmColors.Stop, -90f, 360 * held.value, false, Offset(x, y), Size(w, h), style = Stroke(4.dp.toPx()))
    }
    if (!on) {
        val words = if (!state.ready) "Opening the camera…" else if (places.wide) "" else "Slide to film"
        Box(Modifier.at(FilmBox(box.x + 46, box.y, box.width - 56, box.height)), Alignment.Center) {
            if (!places.wide) Words(words, FilmType.Row, Modifier.graphicsLayer { alpha = 1 - slid.value })
        }
        val hint = "Both films stay on this phone"
        val hintAt = if (places.wide) FilmBox(places.rowStart, places.hint, places.rowEnd - places.rowStart, 18f) else FilmBox(places.rowStart, places.hint, places.width - 2 * places.rowStart, 18f)
        if (hinted) Box(Modifier.at(hintAt), if (places.wide) Alignment.TopEnd else Alignment.TopCenter) {
            Words(if (places.wide) "${if (state.ready) "Slide up to film" else "Opening the camera…"} · $hint" else hint, FilmType.Caption.copy(shadow = FilmType.Shade))
        }
        Box(
            Modifier.at(box).testTag("film-start").pointerInput(places) {
                detectDragGestures(
                    onDragEnd = {
                        if (slid.value > 0.85f && now.ready) {
                            touch.performHapticFeedback(HapticFeedbackType.LongPress)
                            scope.launch { slid.animateTo(1f, tween(60)) }
                            begin()
                        } else {
                            scope.launch { slid.animateTo(0f, tween(200)) }
                        }
                    },
                    onDragCancel = { scope.launch { slid.animateTo(0f, tween(200)) } },
                ) { change, by ->
                    change.consume()
                    if (now.ready) scope.launch { slid.snapTo((slid.value + (if (places.wide) -by.y else by.x) / (way * density)).coerceIn(0f, 1f)) }
                }
            },
        )
        return
    }
    Box(
        Modifier.at(stop).clip(CircleShape).testTag("film-stop").pointerInput(places) {
            awaitEachGesture {
                awaitFirstDown().consume()
                val fill = scope.launch {
                    held.animateTo(1f, tween(1_000, easing = LinearEasing))
                    touch.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (now.filming) begin()
                }
                waitForUpOrCancellation()
                if (held.value < 1f) {
                    fill.cancel()
                    scope.launch { held.animateTo(0f, tween(200)) }
                }
            }
        },
    )
    Under(stop, if (state.ending) "Saving…" else "Hold to end", least)
}
