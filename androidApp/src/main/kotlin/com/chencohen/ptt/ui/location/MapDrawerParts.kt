package com.chencohen.ptt.ui.location

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.chencohen.ptt.R
import com.chencohen.ptt.genderedString
import com.chencohen.ptt.location.MapCardLine
import com.chencohen.ptt.location.MapChatLine
import com.chencohen.ptt.location.MapDrawer
import com.chencohen.ptt.location.meet.MeetHead
import com.chencohen.ptt.ui.contacts.rowLineText
import com.chencohen.ptt.ui.live.CallTopRoom
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/*
 * The chat as a drawer under its full map (2026-12-31, hen chose "B. The chat as a drawer"; docs/screens/location.md, "The
 * chat under the map"). It is the chat's own screen, moved: laid out in the drawer and drawn over the map, never a second
 * one. The rules are the shared logic's (location/MapDrawer.kt).
 */

/** The map's title row, under the status bar. */
internal val MAP_TITLE = 64.dp

/** How high the drawer stands, in dp; it moves with the finger, and by itself once let go. */
internal class MapDrawerState(private val scope: CoroutineScope, private val pulled: MutableState<Boolean>) {
    /** Pulled up, or on its way there. */
    val up: Boolean get() = pulled.value

    /** 0 folded, 1 pulled up. */
    var shown by mutableFloatStateOf(if (pulled.value) 1f else 0f)
        private set

    /** As it was laid out last: the screen, its part over the map, and the drawer's two heights; 0: not yet. */
    var height by mutableFloatStateOf(0f)
    var top by mutableFloatStateOf(0f)
    var folded by mutableFloatStateOf(0f)
    var open by mutableFloatStateOf(0f)
    private var move: Job? = null

    /** How much of the screen it covers now, and once it rests. */
    val visible: Float get() = MapDrawer.visible(folded, open, shown)
    val resting: Float get() = if (up) open else folded

    /** The most the map's card takes over the folded drawer; higher, it scrolls. */
    val cardMost: Dp get() = if (height == 0f) Dp.Unspecified else (height - top - folded - 24f).coerceAtLeast(MapDrawer.CARD_ROOM).dp

    fun drag(by: Float) {
        move?.cancel()
        shown = MapDrawer.dragged(shown, by, folded, open)
    }

    fun letGo(speed: Float) = go(MapDrawer.settles(shown, speed), speed)
    fun pull() = go(true, 0f)
    fun fold() = go(false, 0f)

    /** The map closed: folded when it is opened again. */
    fun reset() {
        move?.cancel()
        pulled.value = false
        shown = 0f
    }

    private fun go(up: Boolean, speed: Float) {
        pulled.value = up
        move?.cancel()
        move = scope.launch {
            val way = (open - folded).coerceAtLeast(1f)
            animate(shown, if (up) 1f else 0f, speed / way, spring(dampingRatio = 1f, stiffness = 500f)) { at, _ -> shown = at.coerceIn(0f, 1f) }
        }
    }
}

@Composable
internal fun rememberMapDrawer(chat: String): MapDrawerState {
    val scope = rememberCoroutineScope()
    val pulled = rememberSaveable(chat) { mutableStateOf(false) }
    return remember(chat, pulled) { MapDrawerState(scope, pulled) }
}

/** [chat] as it is; with its map open ([map]) in the drawer over it, [line] and [push] on it while it is folded. */
@Composable
internal fun ChatUnderMap(map: Boolean, drawer: MapDrawerState, colors: @Composable (@Composable () -> Unit) -> Unit, line: @Composable () -> Unit, chat: @Composable () -> Unit) {
    Box(if (map) Modifier.zIndex(1f).inDrawer(drawer) else Modifier) {
        val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        // A touch on the drawer is its own, never the map's behind it.
        if (map) colors { Box(Modifier.matchParentSize().shadow(16.dp, shape).background(LibraryColors.Background, shape).pointerInput(Unit) { detectTapGestures { } }) }
        // Folded, the chat keeps its place in the list and its written words, and takes no touch and is not read out.
        Box(
            if (map) Modifier.padding(top = MapDrawer.GRIP.dp).clipToBounds().layout { measurable, constraints ->
                val placed = measurable.measure(constraints)
                layout(placed.width, placed.height) { if (drawer.shown > 0f) placed.place(0, 0) }
            }.then(if (drawer.up) Modifier.testTag("location-map-chat-open") else Modifier) else Modifier,
        ) { chat() }
        if (map) colors {
            val folded by remember(drawer) { derivedStateOf { drawer.shown < FADED } }
            // One part takes the pull and stays through it: the folded line lies over the grip and goes on the way up, and a
            // pull that began on a part that goes was cut off there, the drawer left where it was (seen 2026-12-31).
            Box(Modifier.fillMaxWidth().height(if (folded) MapDrawer.FOLDED.dp else MapDrawer.GRIP.dp).pulls(drawer)) {
                Grip(drawer)
                if (folded) Box(Modifier.fillMaxWidth().height(MapDrawer.FOLDED.dp).graphicsLayer { alpha = 1f - drawer.shown / FADED }.testTag("location-map-chat")) { line() }
            }
        }
    }
}

/** From here on nothing of the folded line shows over the chat. */
private const val FADED = 0.25f

/** At the bottom of the screen, as high as it is pulled; laid out once for its whole height, so a pull only moves it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Modifier.inDrawer(drawer: MapDrawerState): Modifier {
    val bars = WindowInsets.navigationBarsIgnoringVisibility.union(WindowInsets.mandatorySystemGestures.only(WindowInsetsSides.Bottom))
    val status = WindowInsets.statusBarsIgnoringVisibility
    val keyboard = WindowInsets.ime
    return layout { measurable, constraints ->
        drawer.height = constraints.maxHeight / density
        drawer.top = status.getTop(this) / density + MAP_TITLE.value
        drawer.folded = MapDrawer.FOLDED + bars.getBottom(this) / density
        drawer.open = MapDrawer.open(drawer.height, drawer.top, keyboard.getBottom(this) / density).coerceAtLeast(drawer.folded)
        val high = (drawer.open * density).roundToInt().coerceAtMost(constraints.maxHeight)
        val placed = measurable.measure(constraints.copy(minWidth = constraints.maxWidth, minHeight = high, maxHeight = high))
        layout(constraints.maxWidth, constraints.maxHeight) { placed.place(0, constraints.maxHeight - (drawer.visible * density).roundToInt()) }
    }
}

/** Stands on the drawer, wherever it is now. */
internal fun Modifier.onDrawer(drawer: MapDrawerState): Modifier = offset { IntOffset(0, -(drawer.visible * density).roundToInt()) }

/** Pulls the drawer up and down with a finger. */
@Composable
private fun Modifier.pulls(drawer: MapDrawerState): Modifier {
    val density = LocalDensity.current.density
    return draggable(rememberDraggableState { drawer.drag(-it / density) }, Orientation.Vertical, onDragStopped = { drawer.letGo(-it / density) })
}

@Composable
private fun Grip(drawer: MapDrawerState) {
    val words = stringResource(if (drawer.up) R.string.location_map_chat_fold else R.string.location_map_chat_open)
    Box(
        Modifier.fillMaxWidth().height(MapDrawer.GRIP.dp).clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = words) { if (drawer.up) drawer.fold() else drawer.pull() }
            .semantics { contentDescription = words }.testTag("location-map-chat-grip"),
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.size(36.dp, 4.dp).background(LibraryColors.Muted.copy(alpha = 0.4f), CircleShape)) }
}

/** The folded drawer: the chat's newest message as the chat list says it, when, how many are unread, and [push] at its end. */
@Composable
internal fun FoldedChat(drawer: MapDrawerState, view: MapChatLine, push: @Composable () -> Unit) {
    val words = stringResource(R.string.location_map_chat_open)
    Row(Modifier.fillMaxWidth().fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).fillMaxHeight().clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = words) { drawer.pull() }
                .padding(start = 18.dp, end = 8.dp, top = 14.dp).testTag("location-map-chat-line"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val line = view.line
            Text(
                if (line == null) "" else rowLineText(line), color = if (line?.warning == true) LibraryColors.Warning else LibraryColors.OnBackground,
                style = if (view.badge != null) LibraryType.Body.copy(fontWeight = FontWeight.SemiBold) else LibraryType.Body, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            view.at?.let { Text(clockTime(it), color = LibraryColors.Muted, style = LibraryType.Small, maxLines = 1, modifier = Modifier.padding(start = 8.dp)) }
            view.badge?.let {
                Box(Modifier.padding(start = 8.dp).background(LibraryColors.Inverse, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp).testTag("location-map-chat-unread")) {
                    Text(it, color = LibraryColors.OnInverse, style = LibraryType.Small, maxLines = 1)
                }
            }
        }
        if (view.push) Box(Modifier.align(Alignment.Bottom).padding(end = 4.dp).testTag("location-map-chat-push")) { push() }
    }
}

/** What of the map's bottom is covered once the drawer rests, moved there softly; a map just opened begins with it. */
@Composable
internal fun drawerRoom(drawer: MapDrawerState): Dp {
    var laidOut by remember(drawer) { mutableStateOf(false) }
    LaunchedEffect(drawer, drawer.height > 0f) { if (drawer.height > 0f) laidOut = true }
    val room by animateFloatAsState(drawer.resting, if (laidOut) tween(220) else snap(), label = "map over the chat")
    return room.dp
}

/** The call at the top hangs under the map's title while the map is open (CallTop). */
@Composable
internal fun Modifier.callUnder(): Modifier {
    val density = LocalDensity.current.density
    return onGloballyPositioned { CallTopRoom.chatLine = (it.positionInWindow().y + it.size.height) / density }
}

/** The card while the chat is pulled up: whom it is about, how far, how fast, how exact. A tap opens it again. */
@Composable
internal fun CardLine(line: MapCardLine, arrow: (@Composable () -> Unit)?, open: () -> Unit) {
    val bold = SpanStyle(color = LibraryColors.OnBackground, fontWeight = FontWeight.SemiBold)
    val warning = LibraryColors.Warning
    val meet = line.meet
    if (meet != null) {
        val words = meetWords(meet)
        return LineRow(arrow, open) { withStyle(bold) { append(words) } }
    }
    val main = listOfNotNull(if (line.user.isEmpty()) stringResource(R.string.location_me) else placeName(line.user), line.away?.let { distanceWords(it) }).joinToString(" · ")
    val how = line.kmh?.let { stringResource(R.string.location_moving, it) } ?: if (line.silent) genderedString(R.string.location_not_sharing, line.user) else null
    val exact = line.exact?.let { stringResource(R.string.location_row_exact, it.metres) }
    LineRow(arrow, open) {
        withStyle(bold) { append(main) }
        if (how != null) append(" · $how")
        if (exact != null) {
            append(" · ")
            withStyle(SpanStyle(color = if (line.exact?.vague == true) warning else Color.Unspecified)) { append(exact) }
        }
    }
}

/** A card as one line of [words]; a tap opens it. */
@Composable
internal fun LineRow(arrow: (@Composable () -> Unit)?, open: () -> Unit, words: androidx.compose.ui.text.AnnotatedString.Builder.() -> Unit) {
    val label = stringResource(R.string.location_map_card_open)
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = label, onClick = open).height(48.dp).padding(horizontal = 14.dp).testTag("location-map-card-line"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (arrow != null) Box(Modifier.padding(end = 10.dp)) { arrow() }
        Text(buildAnnotatedString(words), color = LibraryColors.Muted, style = LibraryType.Body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Icon(LibraryIcons.ChevronDown, null, tint = LibraryColors.Muted, modifier = Modifier.padding(start = 8.dp).size(20.dp).rotate(180f))
    }
}

/** A meeting's big words. */
@Composable
internal fun meetWords(head: MeetHead): String = when (head) {
    MeetHead.Looking -> stringResource(R.string.location_meet_looking)
    is MeetHead.In -> stringResource(R.string.location_meet_in, timeLeft(LocalResources.current, head.left))
    MeetHead.There -> stringResource(R.string.location_meet_all_there)
    is MeetHead.Over -> stringResource(if (head.together) R.string.location_meet_together else R.string.location_meet_ended)
}
