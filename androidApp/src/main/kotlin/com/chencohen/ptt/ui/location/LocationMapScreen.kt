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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.chencohen.ptt.R
import com.chencohen.ptt.location.CardAction
import com.chencohen.ptt.location.Closing
import com.chencohen.ptt.location.Compass
import com.chencohen.ptt.location.Geo
import com.chencohen.ptt.location.LocationMapView
import com.chencohen.ptt.location.MapCard
import com.chencohen.ptt.location.MapCardLine
import com.chencohen.ptt.location.MapDrawer
import com.chencohen.ptt.location.MapMarker
import com.chencohen.ptt.location.MapStyle
import com.chencohen.ptt.location.PeopleCard
import com.chencohen.ptt.location.Place
import com.chencohen.ptt.location.ShareButton
import com.chencohen.ptt.location.TrailPoint
import com.chencohen.ptt.location.Way
import com.chencohen.ptt.location.meet.MeetHead
import com.chencohen.ptt.location.meet.MeetView
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.ui.contacts.SafeBackHandler
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryShapes
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.statusBarRoom
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * The chat's map (2026-12-31, hen: "see the map and show full information for navigating to each other by direction and
 * distance and speed, updates each second when map is open"; docs/screens/location.md): over the chat, which stays where
 * it was. Everyone who shares and I, drawn by the phone alone, and a card (PeopleCardParts.kt): everyone's face in a row, a
 * line for the one chosen, and Navigate, Meet, and Stop or Start sharing as round buttons. What it says is LocationMapView's and
 * PeopleCard's; while it is open the others' phones send their place each second.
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
    val colors = colorsOf((onMap + view.people.map { it.user } + meeting?.people.orEmpty().map { it.user }).distinct(), hues)
    LaunchedEffect(hand, onMap.toSet()) { hand.lost(onMap.toSet()) }
    // Their face, on the map or in the card: they are in the middle if they are on it, and the card's line is about them.
    val tap = { user: String ->
        chosenRow = user
        hand.tap(user)
    }
    val centredNow = rememberUpdatedState(centred)
    LaunchedEffect(centre, centre in onMap) {
        if (centre == null || centre !in onMap) return@LaunchedEffect
        chosenRow = centre
        hand.follow(centre)
        centredNow.value()
    }
    val room = drawerRoom(drawer)
    // In a meeting Stop sharing stands in the meeting's own card, and Join is what starts.
    val people = PeopleCard.of(view, wanted, canMeet, if (meeting == null) button else ShareButton.NONE)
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
                .then(if (shape == MapCard.LINE) Modifier.clip(card) else Modifier.verticalScroll(rememberScrollState()).padding(if (meeting == null) 12.dp else 16.dp)),
        ) {
            if (shape == MapCard.LINE) {
                val line = MapCardLine.of(people, meet)
                CardLine(line, arrow = people.chosen.bearing.takeIf { line.meet == null }?.let { bearing -> { WayArrow(turning(bearing - (phoneHeading(here) ?: 0f)), liveInk, 22.dp) } }, open = drawer::fold)
                return@Column
            }
            val target = view.target
            val label = view.chosen?.let { placeName(it) } ?: stringResource(R.string.location_mine)
            val over = meet?.head as? MeetHead.Over
            if (over != null) Text(
                stringResource(if (over.together) R.string.location_meet_together else R.string.location_meet_ended),
                color = liveInk, style = LibraryType.RowTitle, modifier = Modifier.padding(bottom = 10.dp).testTag("location-meet-over"),
            )
            val line = @Composable {
                ChosenLine(people, here) { action ->
                    when (action) {
                        CardAction.NAVIGATE -> if (target != null) navigate(context, target, label, noMaps)
                        CardAction.MEET -> ui.meet()
                        CardAction.STOP -> ui.stop()
                        CardAction.START, CardAction.STARTING -> ui.join()
                    }
                }
            }
            if (meeting == null) {
                FacesRow(people.faces, colors, scrollTo = chosenRow, tap = tap, path = { ui.setPaths(ui.paths.value.toggled(it)) })
                HorizontalDivider(Modifier.padding(top = 8.dp, bottom = 4.dp), color = LibraryColors.Muted.copy(alpha = 0.2f))
                line()
                return@Column
            }
            // In a meeting the point is what matters, until the last steps to each other.
            if (meeting.nearest != null) {
                line()
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = LibraryColors.Muted.copy(alpha = 0.2f))
            }
            MeetCard(ui, meeting, colors, noMaps, tap) {
                if (button == ShareButton.STOP) RoundAction(CardAction.STOP, onClick = ui.stop)
            }
            if (ui.writable.value && MeetView.canJoin(ui.chat, null, ui.state.value)) MeetButton(stringResource(R.string.location_meet_join), "location-meet-join-map", Modifier.padding(top = 8.dp), onClick = ui.join)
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
internal fun turning(degrees: Float): Float {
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
internal fun phoneHeading(here: Place?): Float? {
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
