package com.chencohen.ptt.ui.film

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imeAnimationTarget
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.film.FilmBox
import com.chencohen.ptt.film.FilmHeat
import com.chencohen.ptt.film.FilmPlaces
import com.chencohen.ptt.film.FilmRoom
import com.chencohen.ptt.film.FilmSpot
import com.chencohen.ptt.film.FilmSteady
import com.chencohen.ptt.film.FilmWritePlaces
import com.chencohen.ptt.film.HandScale
import com.chencohen.ptt.film.HandSlide
import com.chencohen.ptt.film.LightScale
import com.chencohen.ptt.film.ZoomDial
import com.chencohen.ptt.media.live.LiveSending
import com.chencohen.ptt.media.live.LiveViewer
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the phone keeps of the screen for its cutout and bars, in dp. */
data class FilmEdges(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f)

internal enum class Dial { Focus, Light, Colour, Iso, Shutter, Zoom }

/** Focus as it lies on its ruler: near at the left, far at the right (the camera counts the other way). */
private val FOCUS = HandScale(0f, 1f, rest = null)
private val SHARE = HandScale(-1f, 1f, rest = 0f)

private const val MOVE = 300

/** A press on a zoom button this long leaves the dial open. */
private const val HOLD_MS = 500L

/** Stop's hold: a second felt slow (hen, 2026-12-22). */
private const val STOP_MS = 400

/**
 * Talk's camera (hen chose Fable's design A, 2026-12-22; docs/screens/film-test.md): the picture fills the screen, what a
 * thumb does again and again stands still at the bottom, and what is set once opens over it and leaves by itself. It lies left
 * to right in every language, as cameras do. [picture] is the camera's own picture, and [light] says how bright a part of it is
 * on the screen, 0 to 1. While it films live, the film's comments and who pushes are on it too (FilmComments, FilmPeople).
 */
@Composable
fun FilmScreen(state: FilmState, camera: FilmActions, edges: FilmEdges, film: () -> Unit, close: () -> Unit, light: suspend (FilmBox) -> Float? = { null }, picture: @Composable (Modifier) -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        val density = LocalDensity.current.density
        var wide by remember { mutableFloatStateOf(0f) }
        var high by remember { mutableFloatStateOf(0f) }
        Box(Modifier.fillMaxSize().background(Color.Black).onSizeChanged { wide = it.width / density; high = it.height / density }) {
            if (wide > 0 && high > 0) {
                // A message can go with it only when it goes to a chat live.
                val message = state.chat.isNotEmpty() && state.choice.live
                val places = remember(wide, high, edges, state.zooms.size, message) { FilmPlaces(wide, high, edges.left, edges.top, edges.right, edges.bottom, state.zooms.size, message) }
                Screen(state, camera, places, edges, film, close, light, picture)
            }
        }
    }

@Composable
private fun Screen(state: FilmState, camera: FilmActions, places: FilmPlaces, edges: FilmEdges, film: () -> Unit, close: () -> Unit, light: suspend (FilmBox) -> Float?, picture: @Composable (Modifier) -> Unit) {
    val choice = state.choice
    val now by rememberUpdatedState(state)
    val density = LocalDensity.current.density
    val touch = LocalHapticFeedback.current
    val resources = LocalResources.current
    var open by remember { mutableStateOf<Dial?>(null) }
    // The ruler a finger slides from its button, and what it is pulling at.
    var slid by remember { mutableStateOf<Dial?>(null) }
    var pull by remember { mutableStateOf<HandSlide.Pull?>(null) }
    var told by remember { mutableStateOf<String?>(null) }
    var telling by remember { mutableStateOf(0) }
    LaunchedEffect(telling) { if (told != null) { delay(3_000); told = null } }
    fun tell(words: String) { told = words; telling++ }
    var settings by remember { mutableStateOf(false) }
    var card by remember { mutableStateOf(false) }
    var grid by remember { mutableStateOf(false) }
    var numbers by remember { mutableStateOf(false) }
    var resting by remember { mutableStateOf(false) }
    // The last touch on the screen, and whether a finger is on it: rulers leave and the screen rests by them.
    val fingers = remember { Fingers() }
    val places0 by rememberUpdatedState(places)

    // Its comments and who pushes, while it is live.
    val talk = if (state.filming && state.film.isNotEmpty()) rememberFilmTalk(state.chat, state.film, state.filmItem) else null
    val folk = rememberFilmFolk(state.chat)
    val pushes = if (talk != null) rememberPushes(state.chat) else null
    val talk0 by rememberUpdatedState(talk)
    // The message that goes with it, before filming.
    val caption = remember(camera) { FilmCaption(camera::caption) }
    val writes = writePlaces(talk?.writing == true || caption.writing, places, edges) { talk?.stopWriting(); caption.close() }
    val taps = remember { Taps() }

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
            resting = now.filming && open == null && slid == null && !card && talk0?.writing != true && idle > 4_000_000_000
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
                // While resting the first touch only wakes the screen, but a moment can't wait for that: the buttons below and Resume answer.
                val p = places0
                val answers = p.hands.any { it.holds(x, y) } || p.steady.holds(x, y) || p.zoom.any { it.holds(x, y) } || p.stop.holds(x, y) || p.photo.holds(x, y) || p.mark.holds(x, y) || now.paused && y < p.row1 + 22 && x < p.rowStart + 220 ||
                    talk0?.let { t -> p.talk.hide.holds(x, y) || p.talk.write.holds(x, y) || p.talk.push.holds(x, y) || p.talk.small.any { it.holds(x, y) } || t.seen && p.talk.list.holds(x, y) } == true
                val swallow = resting && !answers
                fingers.down = true
                fingers.last = nanos()
                resting = false
                if (swallow) {
                    down.consume()
                    talk0?.change { pictureTapped(it) }
                }
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    // While a finger slides, nothing answers another one.
                    val sliding = fingers.sliding
                    event.changes.forEach { if (swallow || sliding != null && it.id != sliding) it.consume() }
                    fingers.last = nanos()
                } while (event.changes.any { it.pressed })
                fingers.down = false
                fingers.sliding = null
            }
        },
    ) {
        Picture(state, camera, places.picture(choice.whole), writes?.film, taps, picture) {
            // A tap beside an open ruler only puts it away, also when it left by itself just before the finger came.
            val puts = open != null || nanos() - fingers.left < 600_000_000
            open = null
            // It sends the comments away too, and still does its own.
            talk?.change { pictureTapped(it) }
            puts
        }
        // While a comment or the film's message is written only the film, the comments and the box are there; the rest waits as it was.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (writes != null) 0f else 1f }) {
        Shades(places)
        if (grid) Grid(places.picture(choice.whole))

        // Above: what it is doing, and for whom.
        Top(state, places, told, ::tell, dim, least, settings, { settings = !settings }, { card = true }, { camera.pause(false) }, camera, close)
        if (numbers && state.filming && !card) {
            Words(state.numbers, FilmType.Small, Modifier.absoluteOffset(places.rowStart.dp, (places.notices + if (state.paused) 36 else 0).dp).widthIn(max = 300.dp).background(FilmColors.Panel, RoundedCornerShape(14.dp)).padding(10.dp, 7.dp).testTag("film-numbers"), lines = 8)
        }

        // Below: the thumb's.
        val buzz = buzzing()
        val byHand = stringResource(R.string.film_light_by_hand)
        LaunchedEffect(state.choice.hand.exposure != null) { if (now.choice.hand.exposure != null) tell(byHand) }
        val hands = remember(camera, resources) { FilmHands({ now }, camera, buzz, resources::getString) }
        val scope = rememberCoroutineScope()
        val leaving = remember { arrayOfNulls<Job>(1) }
        fun slideOf(dial: Dial, tap: (Long) -> Unit) = sliding(
            hands, dial, fingers, ::tell, slides = { slid = it }, pulls = { pull = it }, buzz = { touch.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
            lifts = { gone -> leaving[0]?.cancel(); if (gone != null) { open = null; leaving[0] = scope.launch { delay(HandSlide.LINGER_MS); gone() } } }, tap = tap,
        )
        Hands(state, hands, places, slid ?: open, slid, dim, open, { open = it }, ::slideOf)
        SteadyButton(state, camera, places.steady, if (slid != null) Modifier.alpha(0.4f) else dim, ::tell) { open = null; if (state.filming) card = true else settings = true }
        Zooms(state, camera, places, slid, dim, { open = Dial.Zoom }, ::slideOf)
        if (state.flips) {
            val resources = LocalResources.current
            RoundButton(FilmIcons.Flip, Modifier.at(places.flip).then(if (slid != null) Modifier.alpha(0.4f) else dim).testTag("film-flip").semantics { contentDescription = resources.getString(R.string.film_flip) }) {
                if (!state.ready) return@RoundButton
                open = null
                touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                camera.flip()
            }
        }
        Ruler(hands, places, slid ?: open, if (slid != null) pull else null)
        Strips(state, camera, places, if (talk != null) places.talk.list.y - 4 else places.stripsBottom, hidden = open != null || slid != null)
        GoAndStop(state, places, least, hinted = open == null && slid == null && (places.wide || !places.message), film)
        if (places.message && !state.filming && !state.ending && writes == null) {
            FilmCaptionBox(caption, state.caption, state.to, folk, places.messages, brightness(state.caption.isNotBlank(), places.messages.written, light)) { camera.caption("") }
        }
        AnimatedVisibility(state.filming, enter = fadeIn(tween(MOVE)) + scaleIn(tween(MOVE), 0.6f), exit = fadeOut(tween(MOVE))) {
            Box(Modifier.fillMaxSize()) {
                Mark(state, places, less) { open = null; touch.performHapticFeedback(HapticFeedbackType.LongPress); camera.mark() }
                if (state.takesPictures) Photo(places, less) { open = null; touch.performHapticFeedback(HapticFeedbackType.TextHandleMove); camera.takePicture() }
            }
        }

        // Upright a ruler lies where they are.
        if (talk != null && writes == null && (places.wide || open == null && slid == null)) {
            val list = places.talk.list
            FilmCommentList(talk, folk, brightness(talk, list, light), Modifier.at(list), tap = talk::write) { at -> taps.tap(Offset(at.x + list.x * density, at.y + list.y * density)) }
            FilmCommentsButton(talk, folk, Modifier.at(places.talk.hide).then(less))
            FilmWriteButton(talk, Modifier.at(places.talk.write).then(less))
        }
        if (pushes != null && writes == null) FilmPeople(state.chat, pushes, folk, places.talk.push, places.talk.small, places.talk.more, touch = true)

        // Over it all: what opens at the top.
        val shade by animateFloatAsState(if (settings) 0.25f else if (card) 0.2f else 0f, tween(MOVE))
        if (shade > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = shade)))
        if (settings || card) Box(Modifier.fillMaxSize().press { settings = false; card = false })
        Opening(settings, TransformOrigin(1f, 0f), places.panel) { Settings(state, camera, grid, { grid = !grid }, numbers, { numbers = !numbers }) }
        Opening(card, TransformOrigin(0f, 0f), places.card) { LiveCard(state, camera, talk, numbers, { numbers = !numbers }) { card = false } }
        // Its own pill over the shade, so it closes what it opened.
        if (settings) SettingsPill(state, true, Modifier.align(Alignment.TopStart), places) { settings = false }
        }
        if (writes != null) {
            if (talk != null) Writing(talk, folk, pushes, state, writes) else WritingCaption(caption, state, writes)
        }
    }
}

/** The picture's own tap, for a tap that lands between the comments over it. */
internal class Taps {
    var tap: (Offset) -> Unit = {}
}

/** How bright the picture under the comments is, looked at once a second while they are seen. */
@Composable
internal fun brightness(talk: FilmTalk, box: FilmBox, look: suspend (FilmBox) -> Float?): Float = brightness(talk.seen && talk.shown.isNotEmpty(), box, look)

/** The same under anything in [box], while it is [seen]. */
@Composable
private fun brightness(seen: Boolean, box: FilmBox, look: suspend (FilmBox) -> Float?): Float {
    var found by remember { mutableFloatStateOf(0.5f) }
    val asks by rememberUpdatedState(look)
    LaunchedEffect(seen, box) {
        while (seen) {
            asks(box)?.let { found = it }
            delay(1_000)
        }
    }
    val shown by animateFloatAsState(found, tween(400), label = "brightness")
    return shown
}

/**
 * Where all is while a comment, or the message that goes with the film, is written ([writing]), null while none is: by how much
 * the keyboard takes in the end, so the film's picture moves once. The keyboard put away puts the box away too ([stop]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun writePlaces(writing: Boolean, places: FilmPlaces, edges: FilmEdges, stop: () -> Unit): FilmWritePlaces? {
    val density = LocalDensity.current
    val keyboard = WindowInsets.imeAnimationTarget.getBottom(density) / density.density
    val stops by rememberUpdatedState(stop)
    var up by remember(writing) { mutableStateOf(false) }
    LaunchedEffect(writing, keyboard > 0) { if (writing) { if (keyboard > 0) up = true else if (up) stops() } }
    BackHandler(writing) { stops() }
    if (!writing) return null
    return remember(places, edges, keyboard) { FilmWritePlaces.of(places.width, places.height, edges.left, edges.top, edges.right, keyboard) }
}

/** A comment is written: the whole film small, what is said beside it, and the box over the keyboard. Filming goes on. */
@Composable
private fun Writing(talk: FilmTalk, folk: FilmFolk, pushes: FilmPushes?, state: FilmState, at: FilmWritePlaces) {
    SmallFilm(at.film, { talk.stopWriting() }) {
        Row(
            Modifier.align(Alignment.TopStart).padding(6.dp).height(22.dp).background(if (state.paused) FilmColors.Deep else FilmColors.Live, CircleShape).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            val time = FilmRoom.clock(state.seconds)
            if (!state.paused) Box(Modifier.size(6.dp).background(FilmColors.LiveDot, CircleShape))
            Words(stringResource(if (state.paused) R.string.film_paused else R.string.film_live_time, time), FilmType.Tiny)
        }
    }
    // Black under them: no picture to read against.
    FilmCommentList(
        talk, folk, 0f, Modifier.at(at.list), lines = 1, picked = talk.answers?.id,
        tap = talk::answer, beside = {},
    )
    FilmWriteBox(talk, folk, Modifier.at(FilmBox(at.box.x, at.box.bottom - 100, at.box.width, 100f)))
    if (pushes != null) FilmPeople(state.chat, pushes, folk, at.push, at.small, null, touch = true)
}

/** The message that goes with the film is written: the whole picture small and the box over the keyboard. The slide isn't there, so nothing starts by mistake. */
@Composable
internal fun WritingCaption(caption: FilmCaption, state: FilmState, at: FilmWritePlaces, goes: Int = R.string.film_caption_goes) {
    SmallFilm(at.film, caption::close) {}
    FilmCaptionWrite(caption, state.to, FilmBox(at.box.x, at.box.bottom - 126, at.box.width, 126f), goes)
}

/** The camera's whole picture small, over the keyboard: a tap on it goes [back]. [over]: what stands on it. */
@Composable
private fun SmallFilm(small: FilmBox, back: () -> Unit, over: @Composable BoxScope.() -> Unit) {
    // What waits under this answers nothing, Stop least of all.
    Box(Modifier.fillMaxSize().press {})
    // The camera's picture has square corners and can't be cut: what is round it is drawn over them.
    Canvas(Modifier.at(small)) {
        val round = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(12.dp.toPx()))) }
        clipPath(round, ClipOp.Difference) { drawRect(Color.Black) }
        drawPath(round, FilmColors.Outline, style = Stroke(1.dp.toPx()))
    }
    val label = stringResource(R.string.film_comment_back)
    Box(Modifier.at(small).testTag("film-write-back").semantics { contentDescription = label }.press(press = back)) {
        over()
        Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(26.dp).background(FilmColors.Deep, CircleShape), Alignment.Center) { FilmIcon(FilmIcons.Grow, 15.dp) }
    }
}

/**
 * One button's finger: press and slide on, or a tap ([tap]). [slides]: the ruler it slides now; [lifts]: a finger is down again
 * (null), or up, and what to do once the ruler has lingered a moment.
 */
internal fun sliding(hands: FilmHands, dial: Dial, fingers: Fingers, tell: (String) -> Unit, slides: (Dial?) -> Unit, pulls: (HandSlide.Pull?) -> Unit, buzz: () -> Unit, lifts: ((() -> Unit)?) -> Unit, tap: (Long) -> Unit) = object : SlideTold {
    override fun look() = if (hands.refusal(dial) == null) hands.look(dial) else null
    override fun refused() = tell(hands.refusal(dial).orEmpty())
    override fun shown(finger: PointerId) {
        lifts(null)
        fingers.sliding = finger
        pulls(null)
        slides(dial)
    }
    override fun pulled(pull: HandSlide.Pull?) {
        pulls(pull)
        buzz()
    }
    override fun lifted() {
        fingers.sliding = null
        lifts { slides(null); pulls(null) }
    }
    override fun tapped(ms: Long) {
        fingers.sliding = null
        slides(null)
        tap(ms)
    }
}

internal class Fingers {
    @Volatile var down = false
    @Volatile var last = System.nanoTime()

    /** When a ruler last left by itself. */
    @Volatile var left = 0L

    /** The finger that slides from a button. */
    @Volatile var sliding: PointerId? = null
}

internal fun nanos() = System.nanoTime()

@Composable
private fun Opening(open: Boolean, from: TransformOrigin, box: FilmBox, content: @Composable () -> Unit) =
    AnimatedVisibility(open, enter = fadeIn(tween(MOVE)) + scaleIn(tween(MOVE), 0.85f, from), exit = fadeOut(tween(MOVE)) + scaleOut(tween(MOVE), 0.85f, from), modifier = Modifier.absoluteOffset(box.x.dp, box.y.dp)) {
        Column(
            Modifier.width(box.width.dp).heightIn(max = box.height.dp).clip(CardShape).background(FilmColors.Card).border(1.dp, FilmColors.Hairline, CardShape)
                .press {}.verticalScroll(rememberScrollState()).padding(16.dp, 14.dp),
        ) { content() }
    }

// ---- the picture ----

/** The camera's picture, in [whole], filling the screen or all of it, with its touches: a tap, a long press, two fingers. [small]: where it is instead while a comment is written. [onTap]: true when the tap was for something else. */
@Composable
internal fun Picture(state: FilmState, camera: FilmActions, whole: FilmBox, small: FilmBox?, taps: Taps, picture: @Composable (Modifier) -> Unit, onTap: () -> Boolean) {
    val now by rememberUpdatedState(state)
    val taken by rememberUpdatedState(onTap)
    val touch = LocalHapticFeedback.current
    var at by remember { mutableStateOf<Offset?>(null) }
    var hold by remember { mutableStateOf(false) }
    var turn by remember { mutableStateOf(0) }
    val box = small ?: whole
    val density = LocalDensity.current.density
    fun set(p: Offset, long: Boolean) {
        if (taken() && !long) return
        val spot = FilmSpot.touched(p.x / density, p.y / density, box) ?: return
        at = p
        hold = long
        turn++
        if (long) touch.performHapticFeedback(HapticFeedbackType.LongPress)
        camera.touch(spot, long)
    }
    SideEffect { taps.tap = { set(it, false) } }
    Box(
        Modifier.fillMaxSize().testTag("film-view")
            .pointerInput(box) {
                // Small, a tap on it only brings the whole screen back.
                if (small == null) detectTapGestures(onLongPress = { set(it, true) }, onTap = { set(it, false) })
            }
            .pointerInput(whole) {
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
    if (p != null && small == null && seen.value > 0f) {
        Box(Modifier.at(FilmBox.around(p.x / density, p.y / density, 72f)).graphicsLayer { alpha = seen.value; scaleX = size.value; scaleY = size.value }, Alignment.Center) {
            Box(Modifier.fillMaxSize().border(if (hold) 5.5.dp else 4.dp, Color(0x59000000), RoundedCornerShape(15.dp)))
            Box(Modifier.fillMaxSize().padding(1.dp).border(if (hold) 3.5.dp else 2.dp, Color.White, RoundedCornerShape(14.dp)))
            if (hold) FilmIcon(FilmIcons.Lock, 22.dp)
        }
    }
}

/** What makes the words readable over a bright picture. */
@Composable
internal fun Shades(places: FilmPlaces) = Canvas(Modifier.fillMaxSize()) {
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

/** Lines at the golden ratio of the film, not of the screen, which may show less of it. */
@Composable
private fun Grid(picture: FilmBox) = Canvas(Modifier.at(picture).testTag("film-golden")) {
    FilmPlaces.GOLDEN.forEach {
        drawLine(Color(0x6BFFFFFF), Offset(size.width * it, 0f), Offset(size.width * it, size.height), 1.dp.toPx())
        drawLine(Color(0x6BFFFFFF), Offset(0f, size.height * it), Offset(size.width, size.height * it), 1.dp.toPx())
    }
}

// ---- the top ----

@Composable
private fun BoxScope.Top(
    state: FilmState, places: FilmPlaces, told: String?, tell: (String) -> Unit, dim: Modifier, least: Modifier, settings: Boolean, onSettings: () -> Unit, onCard: () -> Unit, onResume: () -> Unit, camera: FilmActions, close: () -> Unit,
) {
    val choice = state.choice
    val room = FilmRoom.seconds(state.free, choice.written)
    val line = Modifier.absoluteOffset(places.rowStart.dp).width((places.rowEnd - places.rowStart).dp)
    // Upright, who pushes is at their end.
    val said = if (state.film.isNotEmpty() && !places.wide) Modifier.absoluteOffset(places.rowStart.dp).width((places.talk.small[0].x - 4 - places.rowStart).dp) else line
    if (!state.filming) {
        RoundButton(FilmIcons.Close, Modifier.at(FilmBox.around(places.rowStart + 18, places.row1, 44f)).testTag("film-close"), close)
        if (!settings) SettingsPill(state, false, Modifier.align(Alignment.TopStart), places, onSettings)
        Row(line.absoluteOffset(y = (places.row2 - 22).dp).height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            PlacePill(state, camera, Modifier)
            Spacer(Modifier.weight(1f))
            if (state.free > 0) {
                Told(stringResource(R.string.film_room_for, roomWords(room)), Modifier.testTag("film-room"), FilmIcons.Clock, if (room < FilmRoom.SHORT) FilmColors.Warning else FilmColors.Second, lines = 2)
            }
        }
        ThirdRow(state, camera, places, Modifier, tell) { ToPill(state, camera) }
        Column(line.absoluteOffset(y = places.notices.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (told != null) Notice(told, "film-notice")
            if (state.test && state.camera.isNotEmpty()) Notice(state.camera, "film-camera")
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
            Words(stringResource(R.string.film_paused, time), FilmType.BodyStrong)
            Box(Modifier.padding(start = 4.dp).height(34.dp).background(FilmColors.Hand, CircleShape).padding(horizontal = 14.dp), Alignment.Center) { Words(stringResource(R.string.film_resume), FilmType.CaptionStrong, color = FilmColors.Ink) }
        }
    } else {
        Box(Modifier.absoluteOffset(places.rowStart.dp, (places.row1 - 22).dp).height(44.dp).then(least).testTag("film-live-chip").press(press = onCard), Alignment.Center) {
            // The line's other end says the quality or the time left.
            Row(Modifier.widthIn(max = (places.rowEnd - places.rowStart - 100).dp).height(32.dp).background(FilmColors.Live, CircleShape).border(1.dp, Color(0x2EFFFFFF), CircleShape).padding(start = 11.dp, end = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(8.dp).background(FilmColors.LiveDot, CircleShape))
                Words(stringResource(if (choice.live) R.string.film_live_time else R.string.film_filming_time, time), FilmType.BodyStrong, Modifier.testTag("film-time"))
                // Whom it is streamed to (hen, 2026-12-26: "it said only live"); a long name is cut, the card has it whole.
                if (choice.live && state.to.isNotEmpty()) Words("· \u2068${state.to}\u2069", FilmType.Caption, Modifier.weight(1f, fill = false).testTag("film-live-to"))
                FilmIcon(FilmIcons.Down, 14.dp)
            }
        }
    }
    Row(line.absoluteOffset(y = (places.row1 - 14).dp).height(28.dp), Arrangement.End, Alignment.CenterVertically) {
        if (room < FilmRoom.SHORT && state.free > 0) {
            Told(stringResource(R.string.film_minutes_left, (room / 60).toInt()), Modifier.testTag("film-time-left"), FilmIcons.Clock, FilmColors.Warning)
        } else {
            Told(quality(state, bitrate = false), dim)
        }
    }
    Row(line.absoluteOffset(y = (places.row2 - 22).dp).height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        PlacePill(state, camera, dim)
        Spacer(Modifier.weight(1f))
        SoundLevel(camera, choice.natural, dim, onCard)
    }
    // How it goes to the server, under the time: orange once it falls behind more and more (hen, 2026-12-22).
    // Paused, nothing goes: whom it is for stands there, as Resume takes the name's room above.
    ThirdRow(state, camera, places, dim, tell) {
        if (!state.paused) state.sending?.let { Sending(it, if (it.late) Modifier else dim) }
        else if (state.to.isNotEmpty()) Told(stringResource(R.string.film_goes_to, state.to), Modifier.testTag("film-live-to"))
    }
    Column(said.absoluteOffset(y = places.notices.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        state.heat?.let { Heat(it, if (it.hot) Modifier else dim) }
        if (state.viewers.isNotEmpty()) Viewers(state, dim, if (places.wide) 2 else 1)
        if (told != null) Notice(told, "film-notice")
        else if (state.paused) Notice(stringResource(R.string.film_still_filming), "film-notice", icon = true)
        else if (choice.held) Passing(choice.spot) { Notice(stringResource(R.string.film_locked_tap), "film-notice") }
    }
}

/** "0.6", from ten seconds on "12": live is a second or two, where a tenth says something. */
private fun seconds(ms: Long): String = if (ms < 9_950) "%.1f".format(ms / 1000.0) else "${(ms + 500) / 1000}"

/** "4.8 Mbit/s · 0.6 s behind". */
@Composable
internal fun Sending(going: LiveSending, modifier: Modifier) {
    val behind = seconds(going.behindMs)
    val words = when {
        going.refused != null -> stringResource(R.string.film_refused)
        !going.playable -> stringResource(R.string.film_connecting)
        going.late && going.mbits < 0.05 -> stringResource(R.string.film_no_connection, behind)
        else -> stringResource(R.string.film_speed, "%.1f".format(going.mbits), behind)
    }
    val ink = if (going.late || going.refused != null) FilmColors.Warning else FilmColors.Second
    Told(words, modifier.testTag("film-sending"), ink = ink, lines = 2)
}

/** "Battery 38.5°C · 72% of the heat limit", orange near it (hen, 2026-12-22). */
@Composable
private fun Heat(heat: FilmHeat, modifier: Modifier) {
    val battery = heat.battery?.let { stringResource(R.string.film_heat_battery, "%.1f".format(it)) }
    val limit = heat.limit?.let { stringResource(R.string.film_heat_limit, it) }
    val words = listOfNotNull(battery, limit)
    if (words.isEmpty()) return
    Told(words.joinToString(" · ") { "\u2068$it\u2069" }, modifier.testTag("film-heat"), FilmIcons.Heat, if (heat.hot) FilmColors.Warning else FilmColors.Second, lines = 2)
}

/**
 * Who watches, a line each, with how far behind the stage they are (hen, 2026-12-22); the live card has them all. Sideways in two
 * [columns], over the comments and who pushes.
 */
@Composable
private fun Viewers(state: FilmState, dim: Modifier, columns: Int) = Row(dim.testTag("film-viewers")) {
    Box(Modifier.height(18.dp), Alignment.Center) { FilmIcon(FilmIcons.Eye, 15.dp, FilmColors.Second) }
    Spacer(Modifier.width(6.dp))
    Column {
        val shown = state.viewers.take(VIEWERS)
        // Each part by its own direction: Hebrew words would pull the next part's number to them.
        shown.chunked(columns).forEach { row ->
            Row(Modifier.height(18.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                row.forEach { Told(listOfNotNull(it.name, behind(it, state.paused), missing(it)).joinToString(" · ") { part -> "\u2068$part\u2069" }) }
            }
        }
        // The rest in one line: how many, and the furthest behind of them.
        val rest = state.viewers.drop(VIEWERS)
        val far = rest.filter { !it.paused }.maxOfOrNull { it.behindMs }
        if (rest.isNotEmpty()) Box(Modifier.height(18.dp), Alignment.CenterStart) {
            Told(if (far != null && !state.paused) stringResource(R.string.film_more_behind, rest.size, seconds(far)) else stringResource(R.string.film_more_watching, rest.size))
        }
    }
}

private const val VIEWERS = 4

/** "1.8 s behind", "4:50 behind", "Paused". [held]: the live is paused, so they all wait for it. */
@Composable
private fun behind(viewer: LiveViewer, held: Boolean): String {
    val seconds = ((viewer.behindMs + 500) / 1000).toInt()
    return when {
        viewer.paused -> stringResource(R.string.film_viewer_paused)
        held -> stringResource(R.string.film_viewer_waits)
        seconds < 60 -> stringResource(R.string.film_viewer_behind, seconds(viewer.behindMs))
        else -> stringResource(R.string.film_viewer_far, FilmRoom.clock(seconds))
    }
}

/** The megabytes of the film their phone never downloaded; under one is only what is on its way. */
@Composable
private fun missing(viewer: LiveViewer): String? =
    ((viewer.missing ?: 0) / 1_000_000).toInt().takeIf { it > 0 }?.let { stringResource(R.string.film_viewer_missing, it) }

/** "2 h 10 min", "12 min". */
@Composable
private fun roomWords(seconds: Long): String =
    if (seconds >= 3600) stringResource(R.string.film_room_hours, (seconds / 3600).toInt(), (seconds % 3600 / 60).toInt()) else stringResource(R.string.film_room_minutes, (seconds / 60).toInt())

/** Something said for three seconds after [key] changes. */
@Composable
private fun Passing(key: Any?, content: @Composable () -> Unit) {
    var on by remember(key) { mutableStateOf(true) }
    LaunchedEffect(key) { delay(3_000); on = false }
    AnimatedVisibility(on, enter = fadeIn(tween(200)), exit = fadeOut(tween(MOVE))) { content() }
}

@Composable
internal fun Notice(words: String, tag: String, icon: Boolean = false, lines: Int = 2) = Row(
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

/** Whether the place goes into the films, and to within how many metres it is known; a tap turns it (hen, 2026-12-22). */
@Composable
internal fun PlacePill(state: FilmState, camera: FilmActions, dim: Modifier) {
    val on = state.choice.placed && state.placeAllowed
    val words = when {
        !on -> stringResource(R.string.film_off)
        state.placeWithin == null -> stringResource(R.string.film_looking)
        else -> stringResource(R.string.film_within, state.placeWithin)
    }
    val name = stringResource(R.string.film_location)
    Box(
        dim.height(44.dp).testTag("film-place").semantics { contentDescription = name; toggleableState = ToggleableState(on) }
            .press { if (state.placeAllowed) camera.choose(state.choice.copy(placed = !state.choice.placed)) else camera.askPlace() }.padding(end = 6.dp),
        Alignment.Center,
    ) {
        TurnPill(on, if (on) FilmIcons.Place else FilmIcons.NoPlace, words)
    }
}

/** What it is told ([first]: whom it goes to, or how it goes up), and how much of the film the screen shows, on a line of their own: a group's name needs the room. */
@Composable
private fun ThirdRow(state: FilmState, camera: FilmActions, places: FilmPlaces, dim: Modifier, tell: (String) -> Unit, first: @Composable () -> Unit) = Row(
    Modifier.absoluteOffset(places.rowStart.dp, (places.row3 - 20).dp).width((places.rowEnd - places.rowStart).dp).height(40.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.weight(1f).padding(end = 8.dp), Alignment.CenterStart) { first() }
    if (places.cuts) WholePill(state, camera, places.wide, dim, tell)
}

/** Whether the film is streamed to the chat too: teal while it will be; a tap turns it (hen, 2026-12-22: the name looked like a button and wasn't). */
@Composable
private fun ToPill(state: FilmState, camera: FilmActions) {
    val live = state.choice.live
    val name = stringResource(R.string.film_stream)
    Box(
        Modifier.height(40.dp).testTag("film-to").semantics { contentDescription = name; toggleableState = ToggleableState(live) }.press { camera.choose(state.choice.copy(live = !live)) },
        Alignment.Center,
    ) {
        TopPill(ground = if (live) FilmColors.Live else Color(0x47000000)) {
            Box(Modifier.size(8.dp).then(if (live) Modifier.background(FilmColors.LiveDot, CircleShape) else Modifier.border(1.5.dp, FilmColors.Muted, CircleShape)))
            Spacer(Modifier.width(6.dp))
            Words(if (live) stringResource(R.string.film_goes_to, state.to) else stringResource(R.string.film_no_live), FilmType.SmallStrong, color = if (live) FilmColors.Text else FilmColors.Muted)
        }
    }
}

/** All of the film on the screen, or the screen filled and the film's edges out of sight (hen, 2026-12-22: "add a way to toggle and show the full video"). */
@Composable
private fun WholePill(state: FilmState, camera: FilmActions, wide: Boolean, dim: Modifier, tell: (String) -> Unit) {
    val whole = state.choice.whole
    val resources = LocalResources.current
    Box(
        dim.height(40.dp).testTag("film-whole").semantics { stateDescription = resources.getString(if (whole) R.string.film_whole_note else if (wide) R.string.film_filled_note_wide else R.string.film_filled_note) }.press {
            camera.choose(state.choice.copy(whole = !whole))
            tell(resources.getString(if (!whole) R.string.film_whole_note else if (wide) R.string.film_filled_note_wide else R.string.film_filled_note))
        },
        Alignment.Center,
    ) {
        TopPill {
            FilmIcon(if (whole) FilmIcons.Whole else FilmIcons.Filled, 15.dp)
            Spacer(Modifier.width(5.dp))
            Words(stringResource(if (whole) R.string.film_whole else R.string.film_filled), FilmType.SmallStrong)
        }
    }
}

/**
 * What steadies the pictures, after the five: a tap turns it off, or the optical one on (hen, 2026-12-22: "always toggle
 * between optical and off"); holding it opens the panel, where the digital one is chosen.
 */
@Composable
private fun SteadyButton(state: FilmState, camera: FilmActions, box: FilmBox, faint: Modifier, tell: (String) -> Unit, more: () -> Unit) {
    if (state.steadies.size < 2) return
    val steady = state.choice.steady.within(state.steadies)
    // This lens doesn't move: nothing steadies it now.
    val lacks = steady == FilmSteady.OPTICAL && !state.lensSteadies
    val on = steady != FilmSteady.OFF && !lacks
    val resources = LocalResources.current
    val touch = LocalHapticFeedback.current
    TurnButton(
        on, if (on) FilmIcons.Steady else FilmIcons.NoSteady, stringResource(if (lacks) R.string.film_steady_none else steadyName(steady)), stringResource(R.string.film_steady),
        Modifier.at(box).then(faint).testTag("film-steady-button").press(hold = { touch.performHapticFeedback(HapticFeedbackType.LongPress); more() }) {
            touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            val next = if (lacks) steady else steady.turned(state.steadies)
            if (next != steady) camera.choose(state.choice.copy(steady = next))
            tell(resources.getString(when {
                next == FilmSteady.OFF -> R.string.film_steady_is_off
                next == FilmSteady.DIGITAL -> R.string.film_steady_digital_note
                state.lensSteadies -> R.string.film_steady_optical_note
                else -> R.string.film_steady_no_lens
            }))
        },
    )
}

private fun steadyName(steady: FilmSteady) = when (steady) {
    FilmSteady.OFF -> R.string.film_off
    FilmSteady.OPTICAL -> R.string.film_steady_optical
    FilmSteady.DIGITAL -> R.string.film_steady_digital
}

/** How loud it is, left over right, ten times a second; orange once it distorts. */
@Composable
private fun SoundLevel(camera: FilmActions, natural: Boolean, dim: Modifier, press: () -> Unit) {
    var level by remember { mutableStateOf<List<FilmLevel>?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            level = camera.level()
            delay(100)
        }
    }
    val hot = level.orEmpty().any { it.hot }
    TopPill((if (hot) Modifier else dim).testTag("film-sound").press(press = press), if (hot) Color(0xA8000000) else FilmColors.Scrim, if (hot) FilmColors.Warning else FilmColors.Outline, 34.dp) {
        val ink = if (hot) FilmColors.Warning else FilmColors.Text
        FilmIcon(FilmIcons.Mic, 16.dp, ink)
        Spacer(Modifier.width(6.dp))
        if (natural) {
            Words(stringResource(R.string.film_natural), FilmType.SmallStrong, color = ink)
            Spacer(Modifier.width(6.dp))
        }
        Column {
            listOf(stringResource(R.string.film_left), stringResource(R.string.film_right)).forEachIndexed { i, side ->
                val one = level?.getOrNull(i)
                val colour = if (one?.hot == true) FilmColors.Warning else FilmColors.Text
                val share by animateFloatAsState(one?.share ?: 0f, tween(100))
                Row(Modifier.height(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Words(side, FilmType.Side, Modifier.width(11.dp), color = colour)
                    Canvas(Modifier.size(56.dp, 5.dp)) {
                        val round = CornerRadius(size.height / 2)
                        drawRoundRect(Color(0x3DFFFFFF), cornerRadius = round)
                        if (share > 0f) drawRoundRect(colour, size = Size(maxOf(size.width * share, size.height), size.height), cornerRadius = round)
                    }
                }
            }
        }
    }
}

// ---- the panels ----

@Composable
private fun Rule() = Box(Modifier.fillMaxWidth().height(1.dp).background(FilmColors.Hairline))

@Composable
private fun SettingRow(name: String, note: String? = null, touch: Modifier = Modifier, control: @Composable () -> Unit) {
    Rule()
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).then(touch), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Words(name, FilmType.Row)
            if (note != null) Words(note, FilmType.Small, color = FilmColors.Muted, lines = 2)
        }
        control()
    }
}

/** On or off, by a tap anywhere on the row (hen, 2026-12-22). */
@Composable
private fun SwitchRow(name: String, note: String?, on: Boolean, tag: String, turn: () -> Unit) =
    SettingRow(name, note, Modifier.testTag(tag).semantics { toggleableState = ToggleableState(on) }.press(press = turn)) { FilmSwitch(on) }

/** What is set before filming, and stays for the whole film. */
@Composable
private fun Settings(state: FilmState, camera: FilmActions, grid: Boolean, onGrid: () -> Unit, numbers: Boolean, onNumbers: () -> Unit) {
    val choice = state.choice
    Words(stringResource(R.string.film_before), FilmType.Caption, color = FilmColors.Muted)
    Spacer(Modifier.height(12.dp))
    SwitchRow(stringResource(R.string.film_stream), if (choice.live) stringResource(R.string.film_stream_on, state.to) else stringResource(R.string.film_stream_off), choice.live, "film-live") { camera.choose(choice.copy(live = !choice.live)) }
    Rule()
    Spacer(Modifier.height(12.dp))
    Words(stringResource(R.string.film_quality), FilmType.Row)
    Words(stringResource(R.string.film_quality_note), FilmType.Small, color = FilmColors.Muted)
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilmRoom.ORIGINALS.forEach { rate ->
            val on = choice.originalBitrate == rate * 1_000_000
            val ink = if (on) FilmColors.Ink else FilmColors.Text
            Column(
                Modifier.weight(1f).height(84.dp).clip(RoundedCornerShape(12.dp)).background(if (on) FilmColors.Hand else Color(0x1AFFFFFF)).testTag("film-original-$rate")
                    .press { camera.choose(choice.copy(originalBitrate = rate * 1_000_000)) },
                Arrangement.Center, Alignment.CenterHorizontally,
            ) {
                Words("$rate", FilmType.Title, color = ink)
                Words("Mbit/s", FilmType.Tiny, color = if (on) FilmColors.Ink else FilmColors.Second)
                Words(stringResource(R.string.film_gb_hour, FilmRoom.gbAnHour(rate * 1_000_000L)), FilmType.SmallStrong, color = ink)
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Row {
        Words(stringResource(R.string.film_room_for, roomWords(FilmRoom.seconds(state.free, choice.written))), FilmType.BodyStrong)
        Words(stringResource(R.string.film_gb_free, (state.free / 1_000_000_000).toInt()), FilmType.Body, color = FilmColors.Muted)
    }
    Spacer(Modifier.height(10.dp))
    SwitchRow("HDR", stringResource(R.string.film_hdr_note), choice.hdr, "film-hdr") { camera.choose(choice.copy(hdr = !choice.hdr)) }
    SettingRow(stringResource(R.string.film_fps), touch = Modifier.press { camera.choose(choice.copy(fps = if (choice.fps == 30) 60 else 30)) }) {
        FilmChoiceRow(listOf(30 to "30", 60 to "60"), choice.fps, { Modifier.testTag("film-fps-$it") }) { camera.choose(choice.copy(fps = it)) }
    }
    Steadies(state, camera, stringResource(R.string.film_steady_note))
    SettingRow(stringResource(R.string.film_sound_quality), stringResource(R.string.film_sound_note)) {
        FilmChoiceRow(state.sounds.map { it to "${it / 1000}" }, choice.soundBitrate, { Modifier.testTag("film-sound-${if (it == state.sounds.last()) "best" else "${it / 1000}"}") }) { camera.choose(choice.copy(soundBitrate = it)) }
    }
    NaturalSound(state, camera)
    SwitchRow(stringResource(R.string.film_grid), null, grid, "film-grid", onGrid)
    if (state.test) SwitchRow("Test numbers", null, numbers, "film-show-numbers", onNumbers)
}

/** What steadies the pictures, in the panels: the button's choice with its words. */
@Composable
private fun Steadies(state: FilmState, camera: FilmActions, note: String) {
    if (state.steadies.size < 2) return
    SettingRow(stringResource(R.string.film_steady), note) {
        FilmChoiceRow(state.steadies.map { it to stringResource(steadyName(it)) }, state.choice.steady.within(state.steadies), { Modifier.testTag("film-steady-${it.name.lowercase()}") }, 60.dp) {
            camera.choose(state.choice.copy(steady = it))
        }
    }
}

/** Before filming and during it. */
@Composable
private fun NaturalSound(state: FilmState, camera: FilmActions) = SwitchRow(stringResource(R.string.film_natural_sound), stringResource(R.string.film_natural_note), state.choice.natural, "film-natural") {
    camera.choose(state.choice.copy(natural = !state.choice.natural))
}

/** The live side, from its chip: pausing it, and what the test lets be tried while filming. */
@Composable
private fun LiveCard(state: FilmState, camera: FilmActions, talk: FilmTalk?, numbers: Boolean, onNumbers: () -> Unit, close: () -> Unit) {
    val choice = state.choice
    Words(if (choice.live) stringResource(R.string.film_the_live) else stringResource(R.string.film_only_original), FilmType.Row)
    Words(if (choice.live) stringResource(R.string.film_goes_to, state.to) else stringResource(R.string.film_nothing_streamed), FilmType.Caption, color = FilmColors.Muted, lines = 2)
    if (choice.live) {
        Spacer(Modifier.height(8.dp))
        if (state.viewers.isEmpty()) Words(stringResource(R.string.film_nobody), FilmType.Body, color = FilmColors.Second)
        state.viewers.forEach {
            val missing = missing(it)
            Row(Modifier.fillMaxWidth().height(if (missing == null) 26.dp else 42.dp).testTag("film-viewer-${it.user}"), verticalAlignment = Alignment.CenterVertically) {
                FilmIcon(FilmIcons.Eye, 15.dp, FilmColors.Second)
                Spacer(Modifier.width(7.dp))
                Column(Modifier.weight(1f)) {
                    Words(it.name, FilmType.Body)
                    if (missing != null) Words(missing, FilmType.Caption, color = FilmColors.Muted)
                }
                Words(behind(it, state.paused), FilmType.Caption, color = FilmColors.Second)
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    if (choice.live) Row(
        Modifier.fillMaxWidth().height(48.dp).border(1.5.dp, Color(0xCCFFFFFF), CircleShape).testTag("film-live-pause").press { camera.pause(true); close() },
        Arrangement.Center, Alignment.CenterVertically,
    ) {
        FilmIcon(FilmIcons.Pause, 17.dp)
        Spacer(Modifier.width(8.dp))
        Words(stringResource(R.string.film_pause), FilmType.Row)
    }
    if (choice.live) {
        Spacer(Modifier.height(7.dp))
        Words(stringResource(R.string.film_you_keep), FilmType.Small, color = FilmColors.Muted)
        Spacer(Modifier.height(10.dp))
    }
    if (talk != null) SwitchRow(stringResource(R.string.film_comments), stringResource(R.string.film_comments_note), !talk.view.hidden, "film-comments-switch") {
        talk.change { if (hidden) button(it) else copy(hidden = true).away() }
    }
    Steadies(state, camera, stringResource(R.string.film_steady_now))
    NaturalSound(state, camera)
    if (choice.live) SettingRow(stringResource(R.string.film_live_quality), stringResource(R.string.film_live_quality_note)) {
        FilmChoiceRow(listOf(5_000_000 to "5", 3_000_000 to "3", 1_500_000 to "1.5"), choice.liveBitrate, { Modifier.testTag("film-live-$it") }) { camera.choose(choice.copy(liveBitrate = it)) }
    }
    if (state.test) SwitchRow("Test numbers", null, numbers, "film-show-numbers", onNumbers)
}

// ---- the bottom ----

/** Focus, Light, Colour, ISO and Shutter: press and slide, or tap to leave the ruler open. */
@Composable
internal fun Hands(state: FilmState, hands: FilmHands, places: FilmPlaces, shown: Dial?, slid: Dial?, dim: Modifier, open: Dial?, onOpen: (Dial?) -> Unit, told: (Dial, (Long) -> Unit) -> SlideTold) {
    val last = remember { LongArray(Dial.entries.size) }
    val opened by rememberUpdatedState(open)
    // The camera's own values change by themselves.
    var beat by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(300); beat++ } }
    Dial.entries.forEach { dial ->
        if (dial == Dial.Zoom || state.isos == null && (dial == Dial.Iso || dial == Dial.Shutter)) return@forEach
        val look = beat.let { hands.look(dial, state) }
        val box = places.hands[dial.ordinal]
        val rests = if (slid != null && slid != dial) Modifier.alpha(0.4f) else if (look.own && shown != dial) dim else Modifier
        HandButton(
            look, box, shown == dial, hands.refusal(dial) != null,
            rests,
            Modifier.slides(places, box) {
                told(dial) {
                    // A second tap soon after the first gives a white button back to the camera.
                    val twice = nanos() - last[dial.ordinal] < 300_000_000
                    last[dial.ordinal] = nanos()
                    val at = hands.look(dial)
                    if (twice && !at.own) {
                        at.free?.invoke()
                        onOpen(null)
                    } else {
                        onOpen(if (opened == dial) null else dial)
                    }
                }
            },
        )
    }
}

/** What each of the five and the zoom can do, and how its ruler looks; [now] is the screen's state at any moment. */
internal class FilmHands(val now: () -> FilmState, val camera: FilmActions, val buzz: (Boolean) -> Unit, val say: (Int) -> String) {
    /** Why [dial] can't do anything now, or null. */
    fun refusal(dial: Dial): String? = when {
        dial == Dial.Light && now().choice.hand.exposure != null -> say(R.string.film_light_by_hand)
        dial == Dial.Focus && !now().focuses -> say(R.string.film_lens_no_focus)
        else -> null
    }

    private fun set(next: FilmChoice, notch: Boolean) {
        if (next == now().choice) return
        buzz(notch)
        camera.choose(next)
    }

    private fun hand(notch: Boolean, change: (FilmHand) -> FilmHand) = now().choice.let { set(it.copy(hand = change(it.hand)), notch) }

    fun look(dial: Dial, state: FilmState = now()): RulerLook {
        val choice = state.choice
        val hand = choice.hand
        return when (dial) {
            Dial.Focus -> {
                val locked = choice.held && hand.focus == null
                val own = hand.focus == null && !choice.held
                RulerLook(
                    say(R.string.film_focus), FilmIcons.Focus, if (own) say(R.string.film_auto) else if (locked) say(R.string.film_locked) else share(hand.focus?.let { 1 - it } ?: 1f), "film-focus",
                    List(17) { Tick(it / 16f, if (it % 4 == 0) 1 else 0) }, say(R.string.film_near) to say(R.string.film_far), 1 - (hand.focus ?: camera.focusNow), own, locked,
                    now = share(1 - (hand.focus ?: camera.focusNow)),
                    set = { at ->
                        val place = FOCUS.tapped(at)
                        now().choice.let { set(it.copy(hand = it.hand.copy(focus = 1 - place), spot = if (it.held) it.spot else null), FOCUS.ticks(place)) }
                    },
                    free = { camera.choose(now().choice.focusFreed()) },
                )
            }
            Dial.Light -> {
                val locked = choice.held && hand.light == 0f
                val own = hand.light == 0f && !choice.held
                RulerLook(
                    say(R.string.film_light), FilmIcons.Light, if (own) say(R.string.film_auto) else if (locked) say(R.string.film_locked) else signed(hand.light * 2), "film-light",
                    List(17) { Tick(it / 16f, if (it == 8) 2 else if (it % 4 == 0) 1 else 0, if (it % 4 == 0) signed(it / 4f - 2).removeSuffix(".0") else null) },
                    at = SHARE.place(hand.light), own = own, locked = locked, now = signed(hand.light * 2), fromMiddle = true,
                    set = { at -> SHARE.tapped(at).let { v -> hand(SHARE.ticks(v)) { it.copy(light = v) } } },
                    free = { camera.choose(now().choice.lightFreed()) },
                )
            }
            Dial.Colour -> {
                val locked = choice.colourLock && hand.warmth == 0f
                val own = hand.warmth == 0f && !choice.colourLock
                RulerLook(
                    say(R.string.film_colour), FilmIcons.Colour, if (locked) say(R.string.film_locked) else if (own) say(R.string.film_auto) else sided(hand.warmth), "film-warmth",
                    List(5) { Tick(it / 4f, if (it == 2) 2 else 1) }, say(R.string.film_cooler) to say(R.string.film_warmer), SHARE.place(hand.warmth), own, locked, now = sided(hand.warmth), colours = true,
                    set = { at -> SHARE.tapped(at).let { v -> hand(SHARE.ticks(v)) { it.copy(warmth = v) } } },
                    free = { camera.choose(now().choice.colourFreed()) },
                    lock = { now().choice.let { camera.choose(it.copy(colourLock = true, hand = it.hand.copy(warmth = 0f))) } },
                )
            }
            Dial.Iso, Dial.Shutter -> exposure(dial, state)
            Dial.Zoom -> {
                val scale = ZoomDial(state.least, state.most)
                RulerLook(
                    say(R.string.film_zoom), FilmIcons.Zoom, ZoomDial.words(choice.zoom), "film-zoom",
                    scale.steps.map { Tick(scale.place(it), 1, ZoomDial.words(it).removeSuffix("×")) }, at = scale.place(choice.zoom),
                    set = { at -> scale.tapped(at).let { set(now().choice.copy(zoom = it), scale.ticks(it)) } },
                )
            }
        }
    }

    private fun exposure(dial: Dial, state: FilmState): RulerLook {
        val isos = state.isos ?: 100..100
        val iso = LightScale(isos.first.toDouble(), isos.last.toDouble())
        val time = LightScale.shutter(state.shutters ?: 1_000_000L..1_000_000L, state.choice.fps)
        val own = state.choice.hand.exposure == null
        val is0 = state.choice.hand.exposure ?: camera.exposureNow
        // Taking one takes both: the other starts as the camera has it, inside what can be set.
        fun take(at: Float, change: (FilmExposure) -> FilmExposure) = hand(iso.ends(at)) { was ->
            val from = was.exposure ?: camera.exposureNow.let { FilmExposure(it.iso.coerceIn(isos), it.shutter.coerceIn(time.min.toLong(), time.max.toLong())) }
            was.copy(exposure = change(from))
        }
        val free = { camera.choose(now().choice.let { it.copy(hand = it.hand.copy(exposure = null)) }) }
        return if (dial == Dial.Iso) {
            // A line each third of a stop.
            val lines = kotlin.math.round(kotlin.math.log2(iso.max / iso.min) * 3).toInt().coerceAtLeast(1)
            val numbers = listOf(25, 100, 400, 1600, 3200)
            RulerLook(
                "ISO", null, if (own) say(R.string.film_auto) else "${is0.iso}", "film-iso",
                List(lines + 1) { i ->
                    val value = iso.tapped(i / lines.toFloat())
                    Tick(i / lines.toFloat(), if (i % 3 == 0) 1 else 0, numbers.firstOrNull { i % 3 == 0 && kotlin.math.abs(value / it - 1) < 0.05 }?.toString())
                },
                at = iso.place(is0.iso.toDouble()), own = own, now = "${is0.iso}",
                set = { at -> take(at) { it.copy(iso = iso.tapped(at).roundToInt()) } }, free = free,
            )
        } else {
            val numbers = mapOf(20_000 to "20k", 8_000 to "8k", 2_000 to "2k", 500 to "500", 125 to "125", 30 to "30")
            RulerLook(
                say(R.string.film_shutter), FilmIcons.Shutter, if (own) say(R.string.film_auto) else say(R.string.film_shutter_value).format(LightScale.words(is0.shutter)), "film-shutter",
                listOf(20_000, 8_000, 4_000, 2_000, 1_000, 500, 250, 125, 60, 30).map { it to 1e9 / it }.filter { (_, ns) -> ns >= time.min * 0.97 && ns <= time.max * 1.01 }
                    .map { (part, ns) -> Tick(time.place(ns), 1, numbers[part]) },
                at = time.place(is0.shutter.toDouble()), own = own, now = LightScale.short(is0.shutter),
                set = { at -> take(at) { it.copy(shutter = time.tapped(at).toLong()) } }, free = free,
            )
        }
    }
}

/** Back to the camera's own; a tap on the picture sets focus and light together, so either lets both go. */
private fun FilmChoice.focusFreed() = copy(hand = hand.copy(focus = null), spot = null, held = false)
private fun FilmChoice.lightFreed() = copy(hand = hand.copy(light = 0f), spot = null, held = false)
private fun FilmChoice.colourFreed() = copy(hand = hand.copy(warmth = 0f), colourLock = false)

/** Focus on its button and ruler: 0 the nearest, 100 the furthest. Phones don't give true metres. */
private fun share(value: Float) = "${(value * 100).roundToInt()}"

/** Colour: -100 the coolest, +100 the warmest. */
private fun sided(value: Float): String {
    val v = (value * 100).roundToInt()
    return if (v > 0) "+$v" else if (v < 0) "−${-v}" else "0"
}

private fun signed(value: Float): String {
    val tenths = kotlin.math.round(value * 10).toInt()
    return (if (tenths > 0) "+" else if (tenths < 0) "−" else "") + if (tenths == 0) "0" else "${kotlin.math.abs(tenths) / 10}.${kotlin.math.abs(tenths) % 10}"
}

/** The zoom buttons: a tap jumps, a slide from any of them moves the zoom there is, a long hold leaves the dial open. */
@Composable
internal fun Zooms(state: FilmState, camera: FilmActions, places: FilmPlaces, slid: Dial?, dim: Modifier, onOpen: () -> Unit, told: (Dial, (Long) -> Unit) -> SlideTold) {
    val choice = state.choice
    val now by rememberUpdatedState(state)
    val chosen = state.zooms.indexOfLast { it <= choice.zoom + 0.01f }.coerceAtLeast(0)
    places.zoom.forEachIndexed { i, box ->
        val on = i == chosen
        val rests = if (slid != null && slid != Dial.Zoom) Modifier.alpha(0.4f) else if (on) Modifier else dim
        Box(
            Modifier.at(box).then(rests).testTag("film-zoom-${state.zooms[i]}").slides(places, box) {
                told(Dial.Zoom) { ms -> if (ms >= HOLD_MS) onOpen() else now.let { camera.choose(it.choice.copy(zoom = it.zooms[i])) } }
            },
            Alignment.Center,
        ) {
            Box(Modifier.size(if (on) 44.dp else 36.dp).background(if (on) FilmColors.Hand else FilmColors.Deep, CircleShape), Alignment.Center) {
                Words(if (on) ZoomDial.words(choice.zoom) else ZoomDial.words(state.zooms[i]).removeSuffix("×"), if (on) FilmType.CaptionStrong else FilmType.Caption, color = if (on) FilmColors.Ink else FilmColors.Text)
            }
        }
    }
}

/** The one ruler: whichever button is open or slides, or the zoom's dial. It grows out of its button. */
@Composable
internal fun Ruler(hands: FilmHands, places: FilmPlaces, open: Dial?, pull: HandSlide.Pull?) {
    var shown by remember { mutableStateOf(Dial.Focus) }
    if (open != null) shown = open
    val from = if (shown == Dial.Zoom) places.zoom.first() else places.hands[shown.ordinal]
    val band = places.ruler
    val origin = TransformOrigin((from.centreX - band.x) / band.width, (from.centreY - band.y) / band.height)
    // On Auto the knob follows the camera.
    var beat by remember { mutableStateOf(0) }
    LaunchedEffect(open != null) { while (open != null) { delay(100); beat++ } }
    AnimatedVisibility(open != null, enter = fadeIn(tween(150)) + scaleIn(tween(150), 0.6f, origin), exit = fadeOut(tween(200)) + scaleOut(tween(200), 0.6f, origin), modifier = Modifier.at(band)) {
        val look = beat.let { hands.look(shown) }
        // Another control's ruler is another one, with its own touches.
        key(shown) { FilmRuler(look, places.wide, pull, Modifier.fillMaxSize()) }
    }
}

/** "Marked · Undo" for three seconds, and the picture just taken for five. */
@Composable
private fun Strips(state: FilmState, camera: FilmActions, places: FilmPlaces, bottom: Float, hidden: Boolean) {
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
    val base = Modifier.absoluteOffset(places.rowStart.dp).width(((if (places.wide) places.ruler.right else places.width) - places.rowStart - 12).dp).height(bottom.dp)
    Row(base, if (places.wide) Arrangement.spacedBy(8.dp) else Arrangement.SpaceBetween, Alignment.Bottom) {
        AnimatedVisibility(marked && !hidden && state.filming, enter = fadeIn(tween(200)) + scaleIn(tween(200), 0.9f), exit = fadeOut(tween(200))) {
            Row(
                Modifier.height(40.dp).background(FilmColors.Panel, CircleShape).border(1.dp, FilmColors.Hairline, CircleShape).testTag("film-mark-undo").press { camera.unmark() }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilmIcon(FilmIcons.Flag, 17.dp, FilmColors.LiveDot)
                Words(stringResource(R.string.film_marked), FilmType.Caption)
                Words(stringResource(R.string.film_undo), FilmType.CaptionStrong.copy(textDecoration = TextDecoration.Underline))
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
                    Words(stringResource(R.string.film_saved), FilmType.CaptionStrong)
                    Words(stringResource(R.string.film_in_gallery), FilmType.Tiny, color = FilmColors.Second)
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
    Under(places.labelled(places.mark), stringResource(R.string.film_mark), dim)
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
    Under(places.labelled(places.photo), stringResource(R.string.film_photo), dim)
}

/**
 * The slide that starts and the Stop it becomes: one shape. The slide's end past 85% starts the film; the knob turns
 * into Stop's square and the track into its ring. Stop has to be held a moment, so a finger that brushes it ends nothing.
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
        val words = if (!state.ready) stringResource(R.string.film_opening) else if (places.wide) "" else stringResource(if (state.choice.live) R.string.film_slide else R.string.film_slide_only)
        Box(Modifier.at(FilmBox(box.x + 46, box.y, box.width - 56, box.height)), Alignment.Center) {
            if (!places.wide) Words(words, FilmType.Row, Modifier.graphicsLayer { alpha = 1 - slid.value })
        }
        val hint = stringResource(R.string.film_hint)
        val hintAt = if (places.wide) FilmBox(places.rowStart, places.hint, places.rowEnd - places.rowStart, 18f) else FilmBox(places.rowStart, places.hint, places.width - 2 * places.rowStart, 18f)
        if (hinted) Box(Modifier.at(hintAt), if (places.wide) Alignment.TopEnd else Alignment.TopCenter) {
            Words(if (places.wide) stringResource(if (!state.ready) R.string.film_opening else if (state.choice.live) R.string.film_slide_up else R.string.film_slide_up_only) + " · " + hint else hint, FilmType.Caption.copy(shadow = FilmType.Shade))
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
                    held.animateTo(1f, tween(STOP_MS, easing = LinearEasing))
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
    Under(stop, if (state.ending) stringResource(R.string.film_saving) else stringResource(R.string.film_hold), least)
}

/** Something reached a place worth feeling. */
@Composable
internal fun buzzing(): (Boolean) -> Unit {
    val touch = LocalHapticFeedback.current
    return { notch -> if (notch) touch.performHapticFeedback(HapticFeedbackType.LongPress) }
}
