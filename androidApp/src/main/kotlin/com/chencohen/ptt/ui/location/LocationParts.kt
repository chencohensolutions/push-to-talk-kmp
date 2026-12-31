package com.chencohen.ptt.ui.location

import android.content.res.Resources
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.genderedString
import com.chencohen.ptt.location.BubbleLine
import com.chencohen.ptt.location.BubbleTag
import com.chencohen.ptt.location.BubbleTitle
import com.chencohen.ptt.location.HeaderPlace
import com.chencohen.ptt.location.HowFar
import com.chencohen.ptt.location.LocationBubble
import com.chencohen.ptt.location.LocationPins
import com.chencohen.ptt.location.LocationRules
import com.chencohen.ptt.location.LocationState
import com.chencohen.ptt.location.LocationStrip
import com.chencohen.ptt.location.MapMarker
import com.chencohen.ptt.location.StopWhy
import com.chencohen.ptt.location.TimeLeft
import com.chencohen.ptt.messaging.ChatNames
import com.chencohen.ptt.messaging.ChatRow
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.messagingState
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.style.IconsOnAccent
import com.chencohen.ptt.ui.style.LIVE_CHIP_LIGHT
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryShapes
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.talk.SwitchRow
import java.text.DateFormat
import java.util.Date

/*
 * Sharing my location in a chat (2026-12-31, hen picked design A; docs/screens/location.md): the location's bubble, Keep
 * sharing under mine, the options' first row and its sheet, the pins, the header's line. What they say is worked out in
 * the shared logic (location/LocationView.kt); here are only the words and the drawing. The map is LocationMapScreen.kt.
 */

/** Location's own colour in +'s tray, the same in both themes. */
internal val LocationTeal = Color(0xFF1F8A80)

/** What a chat's parts ask about locations, and what they do: one instance per chat, made by ChatRoute. */
internal class LocationUi(
    val chat: String,
    val state: State<LocationState>,
    /** This phone's clock, each second while the chat is on screen. */
    val clock: State<Long>,
    /** Someone of the chat as this phone names them. */
    val nameOf: (user: String) -> String,
    /** Location in +'s tray: at once, no page in between. */
    val send: () -> Unit,
    val keep: (messageId: String, minutes: Int) -> Unit,
    val extend: (minutes: Int) -> Unit,
    val stop: () -> Unit,
    val keepGoing: () -> Unit,
    /** The map, from a location's bubble or (null) the header. */
    val openMap: (messageId: String?) -> Unit,
    val openSheet: () -> Unit,
    /** Someone's location that isn't live is on screen, or no more: this phone's place is read for it, if allowed. */
    val looksAt: (messageId: String, on: Boolean) -> Unit,
) {
    /** Now on the server's clock, as every time in a location is. */
    val now: Long get() = clock.value + state.value.clock

    /** [at] of the server's clock on this phone's. */
    fun here(at: Long): Long = at - state.value.clock
}

/** The open chat's locations; null where there are none to act on (the floating chat, a preview): bubbles still draw. */
internal val LocalLocation = staticCompositionLocalOf<LocationUi?> { null }

// --- Words ----------------------------------------------------------------------------------------------------------

/** "14:05", as this phone writes a time. */
internal fun clockTime(at: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at))

/** "58 min", "1 h 20 min", "1 hour". */
internal fun timeLeft(resources: Resources, left: TimeLeft): String = when {
    left.hours == 0 -> resources.getString(R.string.film_room_minutes, left.minutes)
    left.minutes > 0 -> resources.getString(R.string.film_room_hours, left.hours, left.minutes)
    left.hours == 1 -> resources.getString(R.string.location_one_hour)
    else -> resources.getString(R.string.location_hours, left.hours)
}

/** "📍 Location", or "📍 Live location · 1 hour" for one that was sent live for [lengthMs]: a notification's line and the chat list's. */
internal fun locationPreview(resources: Resources, lengthMs: Long): String =
    if (lengthMs <= 0) resources.getString(R.string.location_preview)
    else resources.getString(R.string.location_preview_live, timeLeft(resources, TimeLeft.of(lengthMs)))

/** [user] as this phone names them. */
@Composable
internal fun placeName(user: String): String {
    val ui = LocalLocation.current
    val context = LocalContext.current
    return ui?.nameOf?.invoke(user) ?: remember(user) { ChatNames.user(messagingState(context).value, user) }
}

/** "340 m", "1.2 km". */
@Composable
internal fun distanceWords(far: HowFar): String =
    if (far.kilometres) stringResource(R.string.location_kilometres, far.value) else stringResource(R.string.live_metres, far.value.toInt())

/** Live's teal for words and dots on the page: light enough to read on the dark one. */
internal val liveInk: Color
    @Composable get() = if (LibraryColors.Background.luminance() > 0.5f) LibraryColors.Accent else LIVE_CHIP_LIGHT

// --- The bubble -----------------------------------------------------------------------------------------------------

private val BUBBLE_MAP_WIDTH = 262.dp
private val BUBBLE_MAP_HEIGHT = 145.dp

/** How far the time stands from the second line's words: it is drawn at that line's end (Bubble). */
private val TIME_ROOM = 64.dp

/**
 * A location's bubble inside its frame: a small map with the sender's face, its label, a title and a line. The message's
 * own time is drawn at the end of the last line by the bubble. A tap opens the map; that is the bubble's, too.
 */
@Composable
internal fun LocationContent(message: TextMessage) {
    val ui = LocalLocation.current
    val none = remember { LocationState() }
    // Each second looked at, drawn again only when what it says changed.
    val shown by remember(message, ui) {
        derivedStateOf { LocationBubble.of(message, ui?.state?.value ?: none, ui?.now ?: System.currentTimeMillis()) }
    }
    val bubble = shown ?: return
    if (ui != null && bubble.asksMine) DisposableEffect(ui, message.id) {
        ui.looksAt(message.id, true)
        onDispose { ui.looksAt(message.id, false) }
    }
    val mine = message.outgoing
    val ink = if (mine) LibraryColors.OnMine else LibraryColors.OnTheirs
    val muted = if (mine) LibraryColors.OnMineMuted else LibraryColors.OnTheirsMuted
    val user = if (mine) "" else message.author ?: message.user
    // Its circle shrinks as the place gets better in the minute after it went.
    val accuracy by animateFloatAsState(bubble.place.accuracy, tween(600), label = "accuracy")
    val drawn = if (bubble.live || bubble.ended) bubble.place else bubble.place.copy(accuracy = accuracy)
    Column(Modifier.width(BUBBLE_MAP_WIDTH).testTag("location-bubble")) {
        Box(Modifier.clip(RoundedCornerShape(13.dp))) {
            PlacesDrawing(
                markers = listOf(MapMarker(user, drawn, bubble.trail, live = !bubble.ended)),
                width = BUBBLE_MAP_WIDTH, height = BUBBLE_MAP_HEIGHT,
                face = 36.dp, top = 40.dp, bottom = 4.dp, least = maxOf(120.0, drawn.accuracy * 3.0),
                whole = true, scale = false,
                // Its last place, no longer true: grey.
                modifier = if (bubble.ended) Modifier.alpha(0.55f) else Modifier,
            )
            AnimatedContent(bubble.tag, contentKey = { it::class }, transitionSpec = { fadeIn(tween(220)).togetherWith(fadeOut(tween(180))) }, label = "location tag", modifier = Modifier.padding(8.dp)) { tag ->
                when (tag) {
                    BubbleTag.None -> Unit
                    is BubbleTag.Live -> Tag(stringResource(R.string.location_tag_live, timeLeft(LocalResources.current, tag.left)), LocationTeal, dot = true)
                    is BubbleTag.Ended -> Tag(stringResource(R.string.location_tag_ended, clockTime(ui?.here(tag.at) ?: tag.at)), Color(0xCC3A4442), dot = false)
                }
            }
        }
        val second = when (val line = bubble.line) {
            BubbleLine.None -> null
            is BubbleLine.Exact -> stringResource(if (line.improving) R.string.location_exact_improving else R.string.location_exact, line.metres)
            is BubbleLine.From ->
                if (line.exact > 0) stringResource(R.string.location_away_exact, distanceWords(line.away), line.exact) else stringResource(R.string.location_away, distanceWords(line.away))
            is BubbleLine.StopsAt -> stringResource(R.string.location_stops_at, clockTime(ui?.here(line.at) ?: line.at))
            is BubbleLine.Stopped -> stringResource(if (line.why == StopWhy.HOME) R.string.location_stopped_home else R.string.location_stopped_met)
            is BubbleLine.Away -> {
                val updated = if (line.minutes <= 0) stringResource(R.string.location_updated_now) else stringResource(R.string.location_updated_minutes, line.minutes)
                line.away?.let { stringResource(R.string.location_away, distanceWords(it)) + " · " + updated } ?: updated
            }
        }
        Row(Modifier.padding(start = 7.dp, end = if (second == null) TIME_ROOM else 7.dp, top = 6.dp, bottom = if (second == null) 4.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(LibraryIcons.Pin, null, tint = ink, modifier = Modifier.size(16.dp))
            Text(
                when (bubble.title) {
                    BubbleTitle.IM_HERE -> stringResource(R.string.location_im_here)
                    BubbleTitle.MINE_LIVE -> stringResource(R.string.location_mine_live)
                    BubbleTitle.MINE -> stringResource(R.string.location_mine)
                    BubbleTitle.THEIRS -> stringResource(R.string.location_theirs, placeName(user))
                    BubbleTitle.THEIRS_LIVE -> stringResource(R.string.location_theirs_live, placeName(user))
                },
                color = ink, style = LibraryType.Body.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(start = 5.dp),
            )
        }
        if (second != null) Text(second, color = muted, style = LibraryType.Caption, modifier = Modifier.padding(start = 7.dp, end = TIME_ROOM, top = 1.dp, bottom = 3.dp))
    }
}

/** The label on a location's small map. */
@Composable
private fun Tag(text: String, color: Color, dot: Boolean) {
    Row(Modifier.background(color, LibraryShapes.Pill).padding(horizontal = 9.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (dot) Box(Modifier.padding(end = 6.dp).size(7.dp).background(Color.White, CircleShape))
        Text(text, color = Color.White, style = LibraryType.Tiny.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
}

// --- Under it, and in the chat --------------------------------------------------------------------------------------

/** Keep sharing: 15 min, 1 hour, 8 hours, right under my location [id] for a minute, while it is my newest message. */
@Composable
internal fun KeepSharing(id: String, messages: State<List<TextMessage>>) {
    val ui = LocalLocation.current ?: return
    val offered by remember(id, ui) { derivedStateOf { LocationRules.offer(messages.value, ui.now)?.id == id } }
    AnimatedVisibility(offered, enter = fadeIn(tween(220)) + expandVertically(tween(220)), exit = fadeOut(tween(180)) + shrinkVertically(tween(220))) {
        Row(Modifier.fillMaxWidth().padding(top = 2.dp).testTag("location-keep"), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.location_keep), color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.weight(1f, fill = false).padding(end = 2.dp))
            LocationRules.KEEP_MINUTES.forEach { minutes ->
                val words = timeLeft(LocalResources.current, TimeLeft(minutes / 60, minutes % 60))
                // The touch is taller than the pill.
                Box(
                    Modifier.testTag("location-keep-$minutes").clip(LibraryShapes.Pill).clickable(role = Role.Button) { ui.keep(id, minutes) }
                        .heightIn(min = 44.dp).padding(horizontal = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        words, color = liveInk, style = LibraryType.Caption.copy(fontWeight = FontWeight.SemiBold), maxLines = 1,
                        modifier = Modifier.border(1.dp, liveInk.copy(alpha = 0.6f), LibraryShapes.Pill).padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}

/** A line in the chat at its time: someone came close to the one who shares, or the share ended and why. */
@Composable
internal fun LocationLineRow(row: ChatRow.LocationLine, modifier: Modifier = Modifier) {
    val note = row.note
    val words = note.closeBy?.let { user -> genderedString(R.string.location_line_close, user, placeName(user)) }
        ?: stringResource(
            when (note.why) {
                StopWhy.NONE -> R.string.location_line_ended
                StopWhy.MET -> R.string.location_line_met
                StopWhy.HOME -> R.string.location_line_home
            },
        )
    // In a group, whose it was.
    val whose = row.author?.takeIf { !row.outgoing }?.let { placeName(it) + " · " }.orEmpty()
    Text(whose + words, color = LibraryColors.Muted, style = LibraryType.Tiny, textAlign = TextAlign.Center, modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp).testTag("location-line"))
}

// --- Mine, live here ------------------------------------------------------------------------------------------------

/** "Finding your place…" over the writing box, while Location in +'s tray waits for one. */
@Composable
internal fun LocationFindingLine() {
    val ui = LocalLocation.current ?: return
    val finding by remember(ui) { derivedStateOf { ui.chat in ui.state.value.finding && ui.chat !in ui.state.value.mine } }
    AnimatedVisibility(finding, enter = fadeIn(tween(220, delayMillis = 300)) + expandVertically(tween(220, delayMillis = 300)), exit = fadeOut(tween(150)) + shrinkVertically(tween(200))) {
        Row(Modifier.padding(start = 6.dp, bottom = 8.dp).testTag("location-finding"), verticalAlignment = Alignment.CenterVertically) {
            Icon(LibraryIcons.Pin, null, tint = liveInk, modifier = Modifier.size(16.dp))
            Text(stringResource(R.string.location_finding), color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

/** Whether my location goes out live from this phone in the chat on screen: the options button's pin, its drawer's first row. */
@Composable
internal fun sharingHere(): Boolean {
    val ui = LocalLocation.current ?: return false
    val sharing by remember(ui) { derivedStateOf { LocationStrip.of(ui.state.value.mine[ui.chat], ui.now) != null } }
    return sharing
}

/** "1:40". */
internal fun countdown(seconds: Int): String = "%d:%02d".format(java.util.Locale.US, seconds / 60, seconds % 60)

/**
 * The first row of the chat's options while I share here: that I do, with Stop (2026-12-31, hen: "move the banner to the
 * menu"; it stood over the writing box). A tap elsewhere opens the sheet ([close] puts the options away first). Before
 * it stops by itself it counts down, with Keep going, as Android's notification does (LocationService).
 */
@Composable
internal fun LocationShareRow(close: () -> Unit) {
    val ui = LocalLocation.current ?: return
    val strip by remember(ui) { derivedStateOf { LocationStrip.of(ui.state.value.mine[ui.chat], ui.now) } }
    AnimatedVisibility(strip != null, enter = fadeIn(tween(220)) + expandVertically(tween(220)), exit = fadeOut(tween(180)) + shrinkVertically(tween(220))) {
        // Kept while it leaves.
        val last = remember { arrayOfNulls<LocationStrip>(1) }
        if (strip != null) last[0] = strip
        val now = last[0] ?: return@AnimatedVisibility
        val dark = LibraryColors.Background.luminance() <= 0.5f
        Row(
            Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp).fillMaxWidth().clip(LibraryShapes.Pill)
                .background(if (dark) Color(0xFF14312E) else Color(0xFFDCEDEA))
                .border(1.dp, LocationTeal.copy(alpha = 0.7f), LibraryShapes.Pill)
                .clickable(role = Role.Button) { close(); ui.openSheet() }
                .testTag("location-strip")
                .heightIn(min = 48.dp).padding(start = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar("", 30.dp, stringResource(R.string.location_me))
            Box(Modifier.padding(start = 8.dp).size(8.dp).background(liveInk, CircleShape))
            val stopsIn = now.stopsIn
            Text(
                if (stopsIn != null) stringResource(R.string.location_same_place, countdown(stopsIn))
                else stringResource(R.string.location_strip, timeLeft(LocalResources.current, now.left)),
                color = LibraryColors.OnBackground, style = LibraryType.Caption, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            if (stopsIn != null) StripButton(stringResource(R.string.location_keep_going), LocationTeal, "location-keep-going", ui.keepGoing)
            else StripButton(stringResource(R.string.location_stop), STOP_RED, "location-stop", ui.stop)
        }
    }
}

/**
 * A live location's pin on a face in the chat's header, or on the options button (2026-12-31, hen): teal as Live, a white
 * pin, rimmed in the page's colour as the faces' other badges; it comes and goes as they do, scaling with a fade.
 */
@Composable
internal fun LocationPin(shown: Boolean, size: Dp, tag: String, modifier: Modifier = Modifier) {
    AnimatedVisibility(shown, modifier.testTag(tag), enter = scaleIn(tween(220)) + fadeIn(tween(220)), exit = scaleOut(tween(220)) + fadeOut(tween(220))) {
        Box(Modifier.size(size).background(LibraryColors.Background, CircleShape).padding(1.5.dp).background(LocationTeal, CircleShape), contentAlignment = Alignment.Center) {
            IconsOnAccent { Icon(LibraryIcons.Pin, null, tint = Color.White, modifier = Modifier.size(size * 0.62f)) }
        }
    }
}

/** Who shares live in the chat on screen ("" me), for the pins on the header's faces. */
@Composable
internal fun locationPins(): Set<String> {
    val ui = LocalLocation.current ?: return emptySet()
    val pins by remember(ui) { derivedStateOf { LocationPins.of(ui.chat, ui.state.value, ui.now) } }
    return pins
}

/** Stop's red: white reads on it in both themes. */
private val STOP_RED = Color(0xFFC4403F)

@Composable
private fun StripButton(text: String, color: Color, tag: String, onClick: () -> Unit) {
    Box(
        Modifier.testTag(tag).clip(LibraryShapes.Pill).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, style = LibraryType.Caption.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, modifier = Modifier.background(color, LibraryShapes.Pill).padding(horizontal = 14.dp, vertical = 9.dp))
    }
}

/** That row's sheet: how long is left, more of it, Stop, and what stops it by itself. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LocationSheet(ui: LocationUi, name: String, settings: TalkSettings, change: (TalkSettings) -> Unit, close: () -> Unit) {
    val strip by remember(ui) { derivedStateOf { LocationStrip.of(ui.state.value.mine[ui.chat], ui.now) } }
    // It ended while the sheet was open.
    if (strip == null) androidx.compose.runtime.LaunchedEffect(Unit) { close() }
    val last = remember { arrayOfNulls<LocationStrip>(1) }
    if (strip != null) last[0] = strip
    val now = last[0] ?: return
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = LibraryColors.Raised,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 20.dp).testTag("location-sheet")) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.padding(end = 9.dp).size(9.dp).background(liveInk, CircleShape))
                Text(stringResource(R.string.location_sheet_title, name), color = LibraryColors.OnBackground, style = LibraryType.RowTitle, modifier = Modifier.semantics { heading() })
            }
            Text(
                stringResource(R.string.location_sheet_left, timeLeft(LocalResources.current, now.left), clockTime(ui.here(now.until))),
                color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 3.dp),
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SheetButton(stringResource(R.string.location_more_15), "location-more-15", LibraryColors.Background, LibraryColors.OnBackground, Modifier.weight(1f)) { ui.extend(15) }
                SheetButton(stringResource(R.string.location_more_hour), "location-more-60", LibraryColors.Background, LibraryColors.OnBackground, Modifier.weight(1f)) { ui.extend(60) }
                SheetButton(stringResource(R.string.location_stop), "location-sheet-stop", STOP_RED, Color.White, Modifier.weight(1f)) { ui.stop(); close() }
            }
            Text(stringResource(R.string.location_by_itself), color = LibraryColors.Muted, style = LibraryType.SectionLabel, modifier = Modifier.padding(horizontal = 20.dp).semantics { heading() })
            Box(Modifier.padding(horizontal = 4.dp).testTag("location-stop-met")) {
                SwitchRow(stringResource(R.string.location_stop_met), stringResource(R.string.location_stop_met_body), settings.locationStopsMet) { change(settings.copy(locationStopsMet = it)) }
            }
            Box(Modifier.padding(horizontal = 4.dp).testTag("location-stop-home")) {
                if (settings.homeWifi.isNotEmpty()) SwitchRow(stringResource(R.string.location_stop_home), stringResource(R.string.location_stop_home_body), settings.locationStopsHome) { change(settings.copy(locationStopsHome = it)) }
                // No home Wi-Fi chosen: the switch is grey and says where to choose it.
                else Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.location_stop_home), color = LibraryColors.Muted, style = LibraryType.RowTitle)
                        Text(stringResource(R.string.status_no_home_wifi), color = LibraryColors.Muted, style = LibraryType.Caption)
                    }
                    androidx.compose.material3.Switch(checked = false, onCheckedChange = null, enabled = false, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
    }
}

@Composable
private fun SheetButton(text: String, tag: String, color: Color, ink: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.testTag(tag).clip(LibraryShapes.Pill).background(color).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = ink, style = LibraryType.Body.copy(fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center) }
}

// --- The header -----------------------------------------------------------------------------------------------------

/** Whether someone shares live here, for the header's line; read where the header is drawn. */
@Composable
internal fun headerPlace(): HeaderPlace? {
    val ui = LocalLocation.current ?: return null
    val place by remember(ui) { derivedStateOf { HeaderPlace.of(ui.chat, ui.state.value, ui.now) } }
    return place
}

/**
 * Someone shares live here (2026-12-31, hen: "show her location in header ... because the message can become out of
 * view"): how far and which way, north up, under the name; in a group who shares. A tap opens the map.
 */
@Composable
internal fun HeaderPlaceLine(place: HeaderPlace, modifier: Modifier = Modifier) {
    val ui = LocalLocation.current ?: return
    val open = stringResource(R.string.location_open_map)
    Row(
        modifier.clip(LibraryShapes.Pill).clickable(role = Role.Button, onClickLabel = open) { ui.openMap(null) }.testTag("chat-header-location").padding(end = 6.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.padding(end = 5.dp).size(7.dp).background(liveInk, CircleShape))
        when (place) {
            is HeaderPlace.One -> {
                val away = place.away
                Text(if (away != null) stringResource(R.string.location_header, distanceWords(away)) else stringResource(R.string.location_header_live), color = liveInk, style = LibraryType.Caption, maxLines = 1)
                if (away != null) WayArrow(place.bearing, liveInk, 13.dp, Modifier.padding(start = 4.dp))
            }
            is HeaderPlace.Group -> {
                val names = place.users.map { placeName(it).substringBefore(' ') }.joinToString(", ") + if (place.more > 0) " +${place.more}" else ""
                Text(stringResource(R.string.location_header_group, names), color = liveInk, style = LibraryType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** An arrow that points [degrees] from straight up, clockwise; the same on a right-to-left screen. */
@Composable
internal fun WayArrow(degrees: Float, color: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val arrow = Path().apply {
            moveTo(w * 0.5f, h * 0.04f)
            lineTo(w * 0.86f, h * 0.94f)
            lineTo(w * 0.5f, h * 0.72f)
            lineTo(w * 0.14f, h * 0.94f)
            close()
        }
        rotate(degrees) { drawPath(arrow, color) }
    }
}
