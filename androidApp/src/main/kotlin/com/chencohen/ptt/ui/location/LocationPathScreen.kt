package com.chencohen.ptt.ui.location

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.chencohen.ptt.R
import com.chencohen.ptt.location.MapCard
import com.chencohen.ptt.location.MapDrawer
import com.chencohen.ptt.location.MapMarker
import com.chencohen.ptt.location.PathPerson
import com.chencohen.ptt.location.PathScene
import com.chencohen.ptt.location.PathSpan
import com.chencohen.ptt.location.PathTime
import com.chencohen.ptt.location.PersonLine
import com.chencohen.ptt.location.Place
import com.chencohen.ptt.location.SharePath
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.contacts.SafeBackHandler
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.chatHueLine
import com.chencohen.ptt.ui.style.statusBarRoom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * The paths of a live share after it is over (2026-12-31, hen: "see the path of each member after the share is over, save
 * path with time"; docs/screens/location.md, "Saved paths"), or so far, from the live map: everyone's way in their colour,
 * and a time bar that moves every face to where it was. What it shows is the shared logic's (location/PathView.kt).
 */
@Composable
internal fun LocationPathScreen(
    ui: LocationUi,
    name: String,
    /** The chat's messages: whose shares overlap. */
    messages: List<TextMessage>,
    /** The ended share it was opened from; null: whoever shares live now. */
    message: TextMessage?,
    /** A group's members' own colours, by user. */
    hues: Map<String, Int>,
    /** Reads these shares' paths, and asks for what this phone lacks; none: closed. */
    show: (Set<String>) -> Unit,
    /** Tells the rules that this chat's map is open, or (null) closed: a live path goes on each second. */
    open: (String?) -> Unit,
    noMaps: () -> Unit,
    /** The chat under it, and who talks there now, as on the live map. */
    drawer: MapDrawerState,
    talking: Set<String>,
    close: () -> Unit,
) {
    val back = { if (drawer.up) drawer.fold() else close() }
    SafeBackHandler(true, back)
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.clearFocus() }
    val messagesNow = rememberUpdatedState(messages)
    val messageNow = rememberUpdatedState(message)
    // Each second while it is live; once over it stays as it was, also with nobody live any more.
    val last = remember(ui) { arrayOfNulls<PathSpan>(1) }
    val span by remember(ui) { derivedStateOf { (PathSpan.of(messagesNow.value, messageNow.value, ui.now) ?: last[0]?.copy(live = false)).also { last[0] = it } } }
    val now = span
    if (now == null) {
        // The message went while it was on screen.
        LaunchedEffect(Unit) { close() }
        return
    }
    if (now.live) {
        val openNow = rememberUpdatedState(open)
        LifecycleStartEffect(ui.chat) {
            openNow.value(ui.chat)
            onStopOrDispose { openNow.value(null) }
        }
    }
    val showNow = rememberUpdatedState(show)
    LaunchedEffect(now.ids) { showNow.value(now.ids) }
    DisposableEffect(Unit) { onDispose { showNow.value(emptySet()) } }
    val kept = ui.state.value.paths
    // Off the main thread: a day's path is tens of thousands of places. Null: being read.
    var paths by remember(ui) { mutableStateOf<List<SharePath>?>(null) }
    LaunchedEffect(now, kept) {
        if (kept.keys.containsAll(now.ids)) paths = withContext(Dispatchers.Default) { SharePath.of(now, kept) }
    }
    // The moment shown; null: the end, which moves on while live.
    var at by remember(ui) { mutableStateOf<Long?>(null) }
    var playing by remember(ui) { mutableStateOf(false) }
    val spanNow = rememberUpdatedState(now)
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        if (at == null) at = spanNow.value.start
        var before = withFrameMillis { it }
        while (isActive) {
            val frame = withFrameMillis { it }
            at = at?.let { PathTime.played(spanNow.value, it, frame - before) }
            before = frame
            if (at == null) break
        }
        playing = false
    }
    val all = paths.orEmpty()
    val scene = remember(all, now, at) { PathScene.of(ui.chat, now, all, at ?: now.end) }
    val colors = colorsOf(now.shares.map { it.user }.distinct(), hues)
    val drawn = remember(all, colors) { all.map { DrawnPath(it.parts, colors[it.user] ?: Color.Gray) } }
    // A meeting's point where it was at the moment shown; in view all along.
    val meets = ui.state.value.pathMeets
    val flag = remember(now, meets, scene.at) { now.flag(meets, scene.at) }
    val fit = remember(all, now, meets) { SharePath.corners(all).let { corners -> if (corners.isEmpty()) corners else corners + listOfNotNull(now.flag(meets, now.end)?.let { Place(it.latitude, it.longitude) }) } }
    // With no path kept, at least where the share ended.
    val markers = scene.markers.ifEmpty {
        if (all.any { it.places.isNotEmpty() }) emptyList()
        else message?.location?.let { listOf(MapMarker(if (message.outgoing) "" else message.author ?: message.user, it.place, emptyList(), live = false)) }.orEmpty()
    }
    val density = LocalDensity.current
    val context = LocalContext.current
    var cardHeight by remember { mutableIntStateOf(0) }
    val hand = rememberMapHand(ui)
    val room = drawerRoom(drawer)
    val shape = MapCard.of(drawer.up)
    val fits by remember(drawer) { derivedStateOf { drawer.height == 0f || MapDrawer.cardFits(drawer.height, drawer.top, drawer.visible) } }
    val cardRoom = if (fits) with(density) { cardHeight.toDp() } else 0.dp
    BoxWithConstraints(Modifier.fillMaxSize().background(LibraryColors.Background).pointerInput(Unit) { detectTapGestures { } }.testTag("location-path")) {
        PlacesDrawing(
            markers = markers, width = maxWidth, height = maxHeight, face = 38.dp,
            top = 154.dp, bottom = MapDrawer.under(maxHeight.value, 154f, (room + cardRoom + 24.dp + CREDIT_ROOM).value).dp, least = 100.0,
            whole = false, scale = true, margin = 32.dp,
            paths = drawn, fit = fit.ifEmpty { null },
            live = true, creditUp = room + cardRoom + 2.dp, creditIn = 14.dp, openCredit = { openStreetCredit(context) },
            hand = hand, colorOf = colors::get, flag = flag, talking = talking,
        )
        if (fits) FitEveryone(hand, Modifier.align(AbsoluteAlignment.BottomRight).onDrawer(drawer).padding(bottom = cardRoom + 4.dp + CREDIT_ROOM).absolutePadding(right = 12.dp))
        Row(
            Modifier.fillMaxWidth().callUnder().background(LibraryColors.TopFade).statusBarRoom().height(MAP_TITLE).padding(start = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = back).testTag("location-path-back"), contentAlignment = Alignment.Center) {
                Icon(LibraryIcons.Back, stringResource(R.string.library_back), tint = LibraryColors.OnBackground)
            }
            Text(
                if (Group.idOf(ui.chat) != null) name else stringResource(R.string.location_map_title, name.substringBefore(' ')),
                color = LibraryColors.OnBackground, style = LibraryType.PageTitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
            )
            // The last place in the phone's map app, as before there were paths.
            val end = message?.location?.place
            if (end != null) {
                val words = stringResource(R.string.location_navigate)
                val label = if (message.outgoing) stringResource(R.string.location_mine) else placeName(message.author ?: message.user)
                Box(
                    Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = words) { navigate(context, end, label, noMaps) }.testTag("location-path-navigate"),
                    contentAlignment = Alignment.Center,
                ) { Icon(LibraryIcons.Pin, words, tint = LibraryColors.OnBackground) }
            }
        }
        val card = RoundedCornerShape(24.dp)
        if (fits) Column(
            Modifier.align(Alignment.BottomCenter).onDrawer(drawer).onSizeChanged { cardHeight = it.height }.padding(12.dp).fillMaxWidth()
                .heightIn(max = drawer.cardMost)
                .shadow(8.dp, card).background(LibraryColors.Raised, card)
                .then(if (shape == MapCard.LINE) Modifier.clip(card) else Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp)),
        ) {
            val long = timeLeft(LocalResources.current, now.length)
            if (shape == MapCard.LINE) {
                val whole = stringResource(R.string.location_path_when, dayAndTime(ui.here(now.start)), clockTime(ui.here(now.end)), long)
                LineRow(null, drawer::fold) { append(whole) }
                return@Column
            }
            Text(
                stringResource(R.string.location_path_when, dayAndTime(ui.here(now.start)), clockTime(ui.here(now.end)), long),
                color = LibraryColors.OnBackground, style = LibraryType.RowTitle, modifier = Modifier.testTag("location-path-when"),
            )
            // (Its line stays there while they aren't both known, so the card doesn't jump as it plays.)
            if (all.size == 2 && Group.idOf(ui.chat) == null) Text(
                scene.apart?.let { stringResource(R.string.location_path_apart, distanceWords(it)) }.orEmpty(),
                color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.testTag("location-path-apart"),
            )
            if (paths != null && all.none { it.places.isNotEmpty() }) Text(stringResource(R.string.location_path_none), color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.padding(top = 4.dp).testTag("location-path-none"))
            HorizontalDivider(Modifier.padding(vertical = 10.dp), color = LibraryColors.Muted.copy(alpha = 0.2f))
            Column(Modifier.heightIn(max = 216.dp).verticalScroll(rememberScrollState())) {
                scene.people.forEach { PathPersonRow(it, colors[it.user] ?: Color.Gray) }
            }
            TimeBar(
                part = PathTime.part(now, scene.at), clock = DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(ui.here(scene.at))), playing = playing,
                play = { playing = !playing },
                move = { part ->
                    playing = false
                    at = PathTime.at(now, part)
                },
            )
        }
    }
}

/** Someone's row: their colour and face, their whole way; under it how far they were and how they moved at the moment shown. */
@Composable
private fun PathPersonRow(person: PathPerson, color: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).testTag("location-path-person-${person.user.ifEmpty { "me" }}"), verticalAlignment = Alignment.CenterVertically) {
        val name = if (person.user.isEmpty()) stringResource(R.string.location_me) else placeName(person.user)
        Box(Modifier.width(4.dp).height(34.dp).background(color, CircleShape))
        Box(Modifier.padding(start = 8.dp)) { Avatar(person.user, 34.dp, name) }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, color = LibraryColors.OnBackground, style = LibraryType.Body.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                val whole = distanceWords(person.whole)
                Text(person.averageKmh?.let { stringResource(R.string.location_path_average, whole, it) } ?: whole, color = LibraryColors.OnBackground, style = LibraryType.Caption, maxLines = 1)
            }
            val moving = when (val line = person.line) {
                null -> stringResource(R.string.location_path_not_yet)
                is PersonLine.Moving -> line.heading?.let { stringResource(R.string.location_moving_to, line.kmh, stringResource(it.word)) } ?: stringResource(R.string.location_moving, line.kmh)
                is PersonLine.Updated -> stringResource(R.string.location_updated_minutes, line.minutes)
                else -> stringResource(R.string.location_still)
            }
            // How exact their place was at that moment, as on the live map.
            RowLine(if (person.line == null) moving else stringResource(R.string.location_path_gone, distanceWords(person.gone)) + " · " + moving, person.exact)
        }
    }
}

/** Play, and the time from the share's start to its end, left to right as any clip's; the clock over the thumb. */
@Composable
private fun TimeBar(part: Float, clock: String, playing: Boolean, play: () -> Unit, move: (Float) -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.Bottom) {
            val label = stringResource(if (playing) R.string.kept_pause else R.string.kept_play)
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(LibraryColors.Inverse).clickable(role = Role.Button, onClickLabel = label, onClick = play).testTag("location-path-play"),
                contentAlignment = Alignment.Center,
            ) { Icon(if (playing) LibraryIcons.Pause else LibraryIcons.Play, label, tint = LibraryColors.OnInverse) }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Box(Modifier.fillMaxWidth()) {
                    Text(clock, color = LibraryColors.OnBackground, style = LibraryType.Small.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.align(BiasAlignment(2 * part - 1, 0f)).testTag("location-path-clock"))
                }
                val words = stringResource(R.string.location_path_bar)
                Slider(
                    value = part, onValueChange = move,
                    modifier = Modifier.fillMaxWidth().height(40.dp).testTag("location-path-time").semantics {
                        contentDescription = words
                        stateDescription = clock
                    },
                )
            }
        }
    }
}

/** Each one's line: their colour in the chat, mine my bubbles'. In a group with no colours chosen, each a different one, the same wherever the same people are drawn. */
@Composable
internal fun colorsOf(users: List<String>, hues: Map<String, Int>): Map<String, Color> {
    val mine = LibraryColors.MineLine
    // The page's own teal is too dark for a line on the dark map.
    val theirs = if (LibraryColors.TheirLine == LibraryColors.Accent) liveInk else LibraryColors.TheirLine
    val group = LocalLocation.current?.let { Group.idOf(it.chat) != null } == true
    return remember(users, hues, mine, theirs, group) {
        (users + "").distinct().sorted().withIndex().associate { (i, user) -> user to (if (user.isEmpty()) mine else hues[user]?.let(::chatHueLine) ?: if (group) chatHueLine(i) ?: theirs else theirs) }
    }
}

/** "21:08" today, else with its date. */
private fun dayAndTime(at: Long): String {
    val day = DateFormat.getDateInstance(DateFormat.SHORT)
    val date = Date(at)
    return if (day.format(date) == day.format(Date())) clockTime(at) else day.format(date) + " " + clockTime(at)
}
