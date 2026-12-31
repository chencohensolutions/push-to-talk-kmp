package com.chencohen.ptt.ui.location

import android.content.Context
import android.content.Intent
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.chencohen.ptt.R
import com.chencohen.ptt.genderedString
import com.chencohen.ptt.location.Closing
import com.chencohen.ptt.location.Compass
import com.chencohen.ptt.location.Geo
import com.chencohen.ptt.location.LocationMapView
import com.chencohen.ptt.location.MapCard
import com.chencohen.ptt.location.MapCardLine
import com.chencohen.ptt.location.MapDrawer
import com.chencohen.ptt.location.MapHead
import com.chencohen.ptt.location.MapMarker
import com.chencohen.ptt.location.MapPerson
import com.chencohen.ptt.location.MapStyle
import com.chencohen.ptt.location.PersonLine
import com.chencohen.ptt.location.Place
import com.chencohen.ptt.location.ShareButton
import com.chencohen.ptt.location.TrailPoint
import com.chencohen.ptt.location.Way
import com.chencohen.ptt.location.meet.MeetHead
import com.chencohen.ptt.location.meet.MeetView
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.contacts.SafeBackHandler
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryShapes
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.statusBarRoom
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * The chat's map (2026-12-31, hen: "see the map and show full information for navigating to each other by direction and
 * distance and speed, updates each second when map is open"; docs/screens/location.md): over the chat, which stays where
 * it was. Everyone who shares and I, drawn by the phone alone, and a card: an arrow to the one chosen, how far, which way
 * and whether we get closer, a row for each, and Navigate in the maps app. What it says is LocationMapView's; while it is
 * open the others' phones send their place each second.
 */
@Composable
internal fun LocationMapScreen(
    ui: LocationUi,
    /** The group's name, or the contact's. */
    name: String,
    /** The chat's other people, by user. */
    others: List<String>,
    /** The location it was opened from; null: from the header. */
    message: TextMessage?,
    /** Tells the rules that this chat's map is open, or (null) closed. */
    open: (String?) -> Unit,
    /** No maps app took it. */
    noMaps: () -> Unit,
    /** The paths of who shares live now, with their time bar. */
    openPaths: () -> Unit,
    /** A group's members' own colours, by user: their ways to the meeting point. */
    hues: Map<String, Int>,
    /** The chat under it. */
    drawer: MapDrawerState,
    /** Who talks in the chat now ("" me). */
    talking: Set<String>,
    /** Whose place was tapped in the chat meanwhile ("" me): into the middle, once ([centred]). */
    centre: String?,
    centred: () -> Unit,
    close: () -> Unit,
) {
    val back = { if (drawer.up) drawer.fold() else close() }
    SafeBackHandler(true, back)
    // A message being written keeps its words; its keyboard goes.
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.clearFocus() }
    val openNow = rememberUpdatedState(open)
    LifecycleStartEffect(ui.chat) {
        openNow.value(ui.chat)
        onStopOrDispose { openNow.value(null) }
    }
    var chosenRow by rememberSaveable(ui.chat) { mutableStateOf<String?>(null) }
    val meet by remember(ui) { derivedStateOf { MeetView.of(ui.chat, ui.state.value, ui.now) } }
    val button by remember(ui) { derivedStateOf { ShareButton.of(ui.chat, ui.state.value, ui.now, ui.writable.value) } }
    val canMeet by remember(ui) { derivedStateOf { MeetView.canMeet(ui.chat, ui.state.value, ui.now) } }
    // Nearly at the meeting point, the arrow is for the one nearest to me.
    val wanted = meet?.nearest ?: chosenRow
    val closing = remember(ui.chat) { Closing() }
    val messageNow = rememberUpdatedState(message)
    val othersNow = rememberUpdatedState(others)
    val look = { wantedUser: String? -> LocationMapView.of(ui.chat, othersNow.value, messageNow.value, wantedUser, ui.state.value, System.currentTimeMillis() + ui.state.value.clock, closing, ui.paths.value) }
    var view by remember(ui.chat) { mutableStateOf(look(wanted)) }
    // Each second, and at once when someone else is chosen (getting closer is worked out anew for them), a path is turned on or off, or I stop or start.
    val drawnPaths = ui.paths.value
    LaunchedEffect(ui.chat, wanted, drawnPaths, button, message?.id) {
        var chosen = view.chosen
        while (true) {
            var next = look(wanted)
            if (next.chosen != chosen) {
                closing.forget()
                chosen = next.chosen
                next = look(wanted)
            }
            view = next
            delay(1_000)
        }
    }
    val context = LocalContext.current
    val density = LocalDensity.current
    val group = Group.idOf(ui.chat) != null
    var cardHeight by remember { mutableIntStateOf(0) }
    val hand = rememberMapHand(ui.chat)
    val markers = gliding(view.markers)
    val here = markers.firstOrNull { it.user.isEmpty() }?.place
    val there = view.chosen?.let { c -> markers.firstOrNull { it.user == c }?.place }
    val meeting = meet?.takeIf { it.on }
    val onMap = markers.map { it.user }
    val colors = colorsOf((onMap + meeting?.people.orEmpty().map { it.user }).distinct(), hues)
    LaunchedEffect(hand, onMap.toSet()) { hand.lost(onMap.toSet()) }
    // Their face or row: they are in the middle, and the arrow and Navigate are for them.
    val tap = { user: String ->
        if (user.isNotEmpty()) chosenRow = user
        hand.tap(user)
    }
    val centredNow = rememberUpdatedState(centred)
    LaunchedEffect(centre, centre in onMap) {
        if (centre == null || centre !in onMap) return@LaunchedEffect
        if (centre.isNotEmpty()) chosenRow = centre
        hand.follow(centre)
        centredNow.value()
    }
    val room = drawerRoom(drawer)
    // Whole, or one line while the chat has the room; none where the keyboard and the chat leave the map too little.
    val shape = MapCard.of(drawer.up)
    val fits by remember(drawer) { derivedStateOf { drawer.height == 0f || MapDrawer.cardFits(drawer.height, drawer.top, drawer.visible) } }
    val cardRoom = if (fits) with(density) { cardHeight.toDp() } else 0.dp
    // A spot of the map held, to meet there.
    var held by remember(ui.chat) { mutableStateOf<TrailPoint?>(null) }
    if (held != null && meeting?.canMove != true) held = null
    // A touch on the map is its own, never the chat's behind it.
    BoxWithConstraints(Modifier.fillMaxSize().background(LibraryColors.Background).pointerInput(Unit) { detectTapGestures { } }.testTag("location-map")) {
        PlacesDrawing(
            markers = markers, width = maxWidth, height = maxHeight, face = 44.dp,
            top = 160.dp, bottom = MapDrawer.under(maxHeight.value, 160f, (room + cardRoom + 24.dp + CREDIT_ROOM).value).dp, least = 100.0,
            whole = false, scale = true, margin = 36.dp,
            between = if (here != null && there != null && (meeting == null || meeting.nearest != null)) here to there else null,
            paths = remember(meeting?.lines, colors) { meeting?.drawn(colors).orEmpty() },
            fit = meeting?.takeIf { it.fit.isNotEmpty() }?.let { m -> markers.map { it.place } + m.fit },
            flag = meeting?.point, held = held, onHold = if (meeting?.canMove == true) ({ held = it }) else null,
            meetHere = { held = null; ui.meetHere(it) },
            live = true, creditUp = room + cardRoom + 2.dp, creditIn = 14.dp, openCredit = { openStreetCredit(context) },
            hand = hand, onFace = tap, colorOf = { user -> colors[user].takeIf { user in view.sharers } }, talking = talking,
        )
        // Over the card, at the right in every language, as the scale is at the left.
        if (fits) Row(
            Modifier.align(AbsoluteAlignment.BottomRight).onDrawer(drawer).padding(bottom = cardRoom + 4.dp + CREDIT_ROOM).absolutePadding(right = 12.dp),
            horizontalArrangement = Arrangement.Absolute.Right, verticalAlignment = Alignment.CenterVertically,
        ) {
            FitEveryone(hand)
            if (view.sharers.isNotEmpty()) PathsButton(view.anyPath, Modifier.absolutePadding(left = 8.dp)) { ui.setPaths(ui.paths.value.all(view.sharers)) }
        }
        Row(
            Modifier.fillMaxWidth().callUnder().background(LibraryColors.TopFade).statusBarRoom().height(MAP_TITLE).padding(start = 4.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = back).testTag("location-map-back"), contentAlignment = Alignment.Center) {
                Icon(LibraryIcons.Back, stringResource(R.string.library_back), tint = LibraryColors.OnBackground)
            }
            Text(
                if (group) name else stringResource(R.string.location_map_title, name.substringBefore(' ')),
                color = LibraryColors.OnBackground, style = LibraryType.PageTitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
            )
            if (view.anyLive) {
                val words = stringResource(R.string.location_path_open)
                Box(
                    Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = words, onClick = openPaths).testTag("location-map-history"),
                    contentAlignment = Alignment.Center,
                ) { Icon(LibraryIcons.Clock, words, tint = LibraryColors.OnBackground) }
            }
        }
        val card = RoundedCornerShape(24.dp)
        if (fits) Column(
            Modifier.align(Alignment.BottomCenter).onDrawer(drawer).onSizeChanged { cardHeight = it.height }.padding(12.dp).fillMaxWidth()
                .heightIn(max = drawer.cardMost)
                .shadow(8.dp, card).background(LibraryColors.Raised, card).testTag("location-map-card").animateContentSize(tween(220))
                .then(if (shape == MapCard.LINE) Modifier.clip(card) else Modifier.verticalScroll(rememberScrollState()).padding(16.dp)),
        ) {
            if (shape == MapCard.LINE) {
                val toward = view.head as? MapHead.Toward
                val line = MapCardLine.of(view, meet)
                CardLine(
                    line, otherwise = headWords(view.head, view.target != null).first,
                    arrow = if (toward == null || line.user == null) null else ({ WayArrow(turning(toward.bearing - (phoneHeading(here) ?: 0f)), liveInk, 22.dp) }),
                    open = drawer::fold,
                )
                return@Column
            }
            val target = view.target
            val label = view.chosen?.let { placeName(it) } ?: stringResource(R.string.location_mine)
            val over = meet?.head as? MeetHead.Over
            if (over != null) Text(
                stringResource(if (over.together) R.string.location_meet_together else R.string.location_meet_ended),
                color = liveInk, style = LibraryType.RowTitle, modifier = Modifier.padding(bottom = 10.dp).testTag("location-meet-over"),
            )
            // In a meeting the point is what matters, until the last steps to each other.
            if (meeting == null || meeting.nearest != null) Head(view.head, target != null, here) {
                if (target != null) navigate(context, target, label, noMaps)
            }
            if (meeting != null) {
                if (meeting.nearest != null) HorizontalDivider(Modifier.padding(vertical = 12.dp), color = LibraryColors.Muted.copy(alpha = 0.2f))
                MeetCard(ui, meeting, colors, noMaps, tap)
                if (ui.writable.value && MeetView.canJoin(ui.chat, null, ui.state.value)) MeetButton(stringResource(R.string.location_meet_join), "location-meet-join-map", Modifier.padding(top = 8.dp), onClick = ui.join)
                else if (button == ShareButton.STOP) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) { ShareButtonOf(ui, button) }
                return@Column
            }
            // Beside each other, or under each other where the words are too wide.
            if (canMeet || button != ShareButton.NONE) FlowRow(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareButtonOf(ui, button)
                if (canMeet) CardButton(stringResource(R.string.location_meet), LocationTeal, Color.White, "location-meet", onClick = ui.meet)
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = LibraryColors.Muted.copy(alpha = 0.2f))
            Column(Modifier.heightIn(max = 232.dp).verticalScroll(rememberScrollState())) {
                view.people.forEach { person ->
                    PersonRow(
                        // Whom the map follows; else, in a group, whom the arrow is for.
                        person, chosen = person.user == (hand.following ?: view.chosen.takeIf { group }),
                        choose = if (person.user in onMap) ({ tap(person.user) }) else null,
                        color = colors[person.user] ?: LocationTeal, path = { ui.setPaths(ui.paths.value.toggled(person.user)) },
                    )
                }
            }
            if (view.anyLive) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.padding(end = 6.dp).size(7.dp).background(liveInk, CircleShape))
                Text(stringResource(R.string.location_every_second), color = liveInk, style = LibraryType.Small)
            }
        }
    }
}

/** The card's top: the arrow and how far, or what there is to say without them; Navigate when there is a place to go to. */
@Composable
private fun Head(head: MapHead, canNavigate: Boolean, here: Place?, navigate: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val toward = head as? MapHead.Toward
        if (toward != null) {
            val heading = phoneHeading(here)
            Box(Modifier.padding(end = 12.dp).size(52.dp).background(LocationTeal, CircleShape), contentAlignment = Alignment.Center) {
                // From the way the phone points when that is known, else on the map's north.
                WayArrow(turning(toward.bearing - (heading ?: 0f)), Color.White, 28.dp)
            }
        }
        Column(Modifier.weight(1f)) {
            val (title, second) = headWords(head, canNavigate)
            Text(title, color = LibraryColors.OnBackground, style = if (toward != null) LibraryType.ScreenTitle else LibraryType.RowTitle, modifier = Modifier.testTag("location-map-title"))
            if (second != null) Text(second, color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.testTag("location-map-line"))
        }
        if (canNavigate) CardButton(stringResource(R.string.location_navigate), LibraryColors.Inverse, LibraryColors.OnInverse, "location-navigate", onClick = navigate)
    }
}

/** The card's big words, and the line under them. */
@Composable
private fun headWords(head: MapHead, canNavigate: Boolean): Pair<String, String?> = when (head) {
    is MapHead.Toward -> {
        val of = stringResource(R.string.location_of_me, stringResource(head.way.word))
        val moving = when (head.closing.kind) {
            Closing.Kind.CLOSER -> stringResource(R.string.location_closer)
            Closing.Kind.APART -> stringResource(R.string.location_apart)
            Closing.Kind.NEITHER -> null
        }
        val minutes = head.closing.minutes?.let { stringResource(R.string.location_about, it) }
        distanceWords(head.away) to listOfNotNull(of, moving, minutes).joinToString(" · ")
    }
    is MapHead.Place -> (if (head.user.isEmpty()) stringResource(R.string.location_mine) else stringResource(R.string.location_theirs, placeName(head.user))) to null
    is MapHead.Close -> genderedString(R.string.location_close_title, head.user, placeName(head.user)) to stringResource(R.string.location_close_line)
    is MapHead.OnlyMe -> {
        val user = head.user
        if (user == null) stringResource(R.string.location_group_sees) to null
        else stringResource(R.string.location_only_me, placeName(user)) to genderedString(R.string.location_only_me_line, user)
    }
    // My own place opened after it ended, or one of those that were never live.
    MapHead.Nobody -> stringResource(if (canNavigate) R.string.location_mine else R.string.location_nobody) to null
}

@Composable
private fun PersonRow(person: MapPerson, chosen: Boolean, choose: (() -> Unit)?, color: Color, path: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(LibraryShapes.Tile)
            .then(if (chosen) Modifier.background(LocationTeal.copy(alpha = 0.16f)) else Modifier)
            .then(if (choose != null) Modifier.clickable(role = Role.Button, onClick = choose) else Modifier)
            .testTag("location-person-${person.user.ifEmpty { "me" }}")
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val name = if (person.user.isEmpty()) stringResource(R.string.location_me) else placeName(person.user)
        Avatar(person.user, 34.dp, name)
        Column(Modifier.weight(1f)) {
            Text(name, color = LibraryColors.OnBackground, style = LibraryType.Body.copy(fontWeight = FontWeight.SemiBold))
            RowLine(
                when (val line = person.line) {
                    is PersonLine.Moving -> line.heading?.let { stringResource(R.string.location_moving_to, line.kmh, stringResource(it.word)) } ?: stringResource(R.string.location_moving, line.kmh)
                    PersonLine.Still -> stringResource(R.string.location_still)
                    is PersonLine.Updated -> stringResource(R.string.location_updated_minutes, line.minutes)
                    PersonLine.SeesMine -> genderedString(R.string.location_sees_mine, person.user)
                    PersonLine.NotShared -> stringResource(R.string.location_not_shared)
                },
                person.exact, Modifier.testTag("location-person-line-${person.user.ifEmpty { "me" }}"),
            )
        }
        val drawn = person.path
        if (drawn != null) {
            val words = stringResource(R.string.location_path_toggle, name)
            Box(
                Modifier.size(48.dp).clip(CircleShape).toggleable(drawn, role = Role.Switch) { path() }.semantics { contentDescription = words }
                    .testTag("location-path-toggle-${person.user.ifEmpty { "me" }}"),
                contentAlignment = Alignment.Center,
            ) { PathMark(if (drawn) color else LibraryColors.Muted, drawn) }
        }
    }
}

/** Everyone's whole path on or off. */
@Composable
private fun PathsButton(on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.heightIn(min = 48.dp).shadow(4.dp, LibraryShapes.Pill).background(LibraryColors.Raised, LibraryShapes.Pill).clip(LibraryShapes.Pill)
            .toggleable(on, role = Role.Switch) { onClick() }.testTag("location-map-paths").padding(start = 12.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PathMark(if (on) liveInk else LibraryColors.Muted, on)
        Text(stringResource(R.string.location_map_paths), color = if (on) LibraryColors.OnBackground else LibraryColors.Muted, style = LibraryType.Caption.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, modifier = Modifier.padding(start = 6.dp))
    }
}

/** Stop sharing, which leaves the map open, or Start sharing: live for an hour, in one tap. */
@Composable
private fun ShareButtonOf(ui: LocationUi, button: ShareButton) {
    when (button) {
        ShareButton.STOP -> CardButton(stringResource(R.string.location_banner_stop), STOP_RED, Color.White, "location-map-stop", onClick = ui.stop)
        ShareButton.START, ShareButton.STARTING ->
            CardButton(stringResource(R.string.location_banner_start), LocationTeal, Color.White, "location-map-start", enabled = button == ShareButton.START, onClick = ui.join)
        ShareButton.NONE -> Unit
    }
}

@Composable
private fun CardButton(text: String, color: Color, ink: Color, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.testTag(tag).padding(start = 8.dp).alpha(if (enabled) 1f else 0.5f).clip(LibraryShapes.Pill).background(color).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = ink, style = LibraryType.Body.copy(fontWeight = FontWeight.SemiBold), maxLines = 1) }
}

/** The way, in words. */
internal val Way.word: Int
    get() = when (this) {
        Way.NORTH -> R.string.location_way_n
        Way.NORTH_EAST -> R.string.location_way_ne
        Way.EAST -> R.string.location_way_e
        Way.SOUTH_EAST -> R.string.location_way_se
        Way.SOUTH -> R.string.location_way_s
        Way.SOUTH_WEST -> R.string.location_way_sw
        Way.WEST -> R.string.location_way_w
        Way.NORTH_WEST -> R.string.location_way_nw
    }

/** The phone's maps app at [place], with [label] on its pin; it does the streets. */
internal fun navigate(context: Context, place: Place, label: String, none: () -> Unit) {
    val spot = "%.6f,%.6f".format(java.util.Locale.US, place.latitude, place.longitude)
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$spot?q=$spot(${Uri.encode(label)})"))) }.onFailure { none() }
}

/** Who made the streets, and their licence. */
internal fun openStreetCredit(context: Context) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(MapStyle.CREDIT_URL))) }
}

/** [markers] on their way from where they were to where they are now, through the second until the next: nothing jumps. */
@Composable
internal fun gliding(markers: List<MapMarker>): List<MapMarker> {
    val progress = remember { Animatable(1f) }
    // From where, and to where: what is drawn at the start of a move is what was drawn last.
    val from = remember { mutableStateOf(markers) }
    val to = remember { mutableStateOf(markers) }
    LaunchedEffect(markers) {
        if (markers == to.value) return@LaunchedEffect
        from.value = between(from.value, to.value, progress.value)
        progress.snapTo(0f)
        to.value = markers
        progress.animateTo(1f, tween(900, easing = LinearEasing))
    }
    return between(from.value, to.value, progress.value)
}

private fun between(from: List<MapMarker>, to: List<MapMarker>, t: Float): List<MapMarker> = if (t >= 1f) to else to.map { m ->
    val old = from.firstOrNull { it.user == m.user }?.place ?: return@map m
    m.copy(
        place = m.place.copy(
            latitude = old.latitude + (m.place.latitude - old.latitude) * t,
            longitude = old.longitude + (m.place.longitude - old.longitude) * t,
            accuracy = old.accuracy + (m.place.accuracy - old.accuracy) * t,
        ),
    )
}

/** [degrees] reached the short way round, softly. */
@Composable
private fun turning(degrees: Float): Float {
    val shown = remember { Animatable(degrees) }
    LaunchedEffect(degrees) {
        val way = ((degrees - shown.value) % 360f + 540f) % 360f - 180f
        shown.animateTo(shown.value + way, tween(180))
    }
    return shown.value
}

/**
 * Which way the phone points, in degrees from true north, from its rotation sensor; null while not known. Listened to
 * only while this is on screen. [here]: how far magnetic north is off there.
 */
@Composable
private fun phoneHeading(here: Place?): Float? {
    val context = LocalContext.current
    val view = LocalView.current
    var magnetic by remember { mutableFloatStateOf(Float.NaN) }
    LifecycleStartEffect(context, view) {
        val sensors = context.getSystemService(SensorManager::class.java)
        val rotation = sensors?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val matrix = FloatArray(9)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                // In steps of two degrees: a phone lying still doesn't draw all the time.
                val heading = Compass.heading(matrix, view.display?.rotation ?: 0)
                magnetic = (heading / 2).roundToInt() * 2f
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        if (rotation != null) sensors.registerListener(listener, rotation, SensorManager.SENSOR_DELAY_UI)
        onStopOrDispose {
            sensors?.unregisterListener(listener)
            magnetic = Float.NaN
        }
    }
    if (magnetic.isNaN()) return null
    // Magnetic north moves by a hair over a chat's distances: worked out once for a tenth of a degree.
    val off = remember(here?.let { (it.latitude * 10).roundToInt() to (it.longitude * 10).roundToInt() }) {
        here?.let { GeomagneticField(it.latitude.toFloat(), it.longitude.toFloat(), 0f, System.currentTimeMillis()).declination } ?: 0f
    }
    return Geo.turn((magnetic + off).toDouble()).toFloat()
}
