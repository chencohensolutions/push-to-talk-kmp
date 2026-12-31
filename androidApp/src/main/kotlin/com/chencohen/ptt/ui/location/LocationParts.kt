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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.genderedString
import com.chencohen.ptt.location.BubbleAsk
import com.chencohen.ptt.location.BubbleBox
import com.chencohen.ptt.location.BubbleHead
import com.chencohen.ptt.location.BubbleLine
import com.chencohen.ptt.location.BubblePaths
import com.chencohen.ptt.location.BubbleTitle
import com.chencohen.ptt.location.HowExact
import com.chencohen.ptt.location.HowFar
import com.chencohen.ptt.location.LocationBubble
import com.chencohen.ptt.location.LocationPins
import com.chencohen.ptt.location.LocationRules
import com.chencohen.ptt.location.LocationState
import com.chencohen.ptt.location.LocationStrip
import com.chencohen.ptt.location.MapMarker
import com.chencohen.ptt.location.MapPaths
import com.chencohen.ptt.location.PathSpan
import com.chencohen.ptt.location.Place
import com.chencohen.ptt.location.ShareEnd
import com.chencohen.ptt.location.StopWhy
import com.chencohen.ptt.location.TimeLeft
import com.chencohen.ptt.location.TrailPoint
import com.chencohen.ptt.location.meet.MoveBy
import com.chencohen.ptt.location.meet.RoadsState
import com.chencohen.ptt.messaging.ChatNames
import com.chencohen.ptt.messaging.ChatRow
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.messagingState
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.contacts.LocalMemberHues
import com.chencohen.ptt.ui.contacts.bubbleMaxWidth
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
 * Sharing my location in a chat (2026-12-31, hen picked design A; docs/screens/location.md): the location's bubble, Share
 * live in mine, the options' first row and its sheet, the pins. What they say is worked out in the shared logic
 * (location/LocationView.kt); here are only the words and the drawing. The banner under the header is LocationBannerRow.kt,
 * the full one LocationMapScreen.kt.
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
    /** Whether Share live stands in my location's bubble; [open]: its menu is ([LocationRules.offer]). */
    val offered: (messageId: String, open: Boolean) -> Boolean,
    /** What a live share here can go on until besides a time; Share live until then; and mine that is live goes on until then instead. */
    val ends: State<List<ShareEnd>>,
    val keepUntil: (messageId: String, ends: ShareEnd) -> Unit,
    val runUntil: (ShareEnd) -> Unit,
    val extend: (minutes: Int) -> Unit,
    val stop: () -> Unit,
    val keepGoing: () -> Unit,
    /** The map, from a location's bubble or (null) the banner under the header. */
    val openMap: (messageId: String?) -> Unit,
    val openSheet: () -> Unit,
    /** Someone's location that isn't live is on screen, or no more: this phone's place is read for it, if allowed. */
    val looksAt: (messageId: String, on: Boolean) -> Unit,
    /** The chat's live shares, over or not. */
    val shares: State<List<TextMessage>>,
    /** An ended bubble's map: made already (else null); made, off the screen's thread; and its paths are on screen. */
    val keptPaths: (BubbleAsk) -> BubblePaths?,
    val makePaths: (BubbleAsk, (BubblePaths) -> Unit) -> Unit,
    val looksAtPaths: (messageIds: Set<String>) -> Unit,
    /** Whether I can write in this chat, so share there too. */
    val writable: State<Boolean>,
    /** Whose whole paths the live map draws, in every chat on this phone; and changes that. */
    val paths: State<MapPaths>,
    val setPaths: (MapPaths) -> Unit,
    /** The live map turns with the phone, in every chat on this phone; and changes that. */
    val turns: State<Boolean>,
    val setTurns: (Boolean) -> Unit,
    /** Meet, and then: where the point is, how I move, that it is over (docs/screens/location.md, "Meeting"). */
    val meet: () -> Unit,
    val meetHere: (TrailPoint) -> Unit,
    val meetBest: () -> Unit,
    val meetBy: (MoveBy) -> Unit,
    val meetStop: () -> Unit,
    /** Shares my location live for an hour: Start sharing on the banner, or to be in the meeting. */
    val join: () -> Unit,
    /** The roads on this phone, for the ways there ("Roads"): got by a tap, and given up. */
    val roads: State<RoadsState>,
    val roadsGet: () -> Unit,
    val roadsStop: () -> Unit,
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

/** "📍 Location", or "📍 Live location · 1 hour" for one that was sent live for [lengthMs], "· until home" by its [ends]: a notification's line and the chat list's. */
internal fun locationPreview(resources: Resources, lengthMs: Long, ends: ShareEnd): String =
    if (ends == ShareEnd.HOME) resources.getString(R.string.location_preview_home)
    else if (ends == ShareEnd.BACK_HOME) resources.getString(R.string.location_preview_back_home)
    else if (ends == ShareEnd.TOGETHER) resources.getString(R.string.location_preview_together)
    else if (lengthMs <= 0) resources.getString(R.string.location_preview)
    else resources.getString(R.string.location_preview_live, timeLeft(resources, TimeLeft.of(lengthMs)))

/** "until I'm home", "until Dana is home", "until I'm back home", "until we're together": what ends the live share of [user] ("" me); null: its time. */
@Composable
internal fun untilWords(ends: ShareEnd, user: String): String? = when (ends) {
    ShareEnd.TIME -> null
    ShareEnd.HOME -> if (user.isEmpty()) stringResource(R.string.location_until_home) else genderedString(R.string.location_until_home_theirs, user, placeName(user))
    ShareEnd.BACK_HOME -> if (user.isEmpty()) stringResource(R.string.location_until_back_home) else genderedString(R.string.location_until_back_home_theirs, user, placeName(user))
    ShareEnd.TOGETHER -> stringResource(R.string.location_until_together)
}

/** The same as a choice: "Until I'm home", "Until I'm back home", "Until we're all together". */
internal fun untilChoice(ends: ShareEnd): Int = when (ends) {
    ShareEnd.HOME -> R.string.location_keep_home
    ShareEnd.BACK_HOME -> R.string.location_keep_back_home
    else -> R.string.location_keep_together
}

/** Of a test tag; the two homes stand in one place, by where I am. */
private fun untilTag(ends: ShareEnd): String = if (ends.home) "home" else "together"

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

/** "± 8 m" after a row's own words, in the warning colour when it is a rough place. */
@Composable
internal fun RowLine(words: String, exact: HowExact?, modifier: Modifier = Modifier) {
    val circle = exact?.let { stringResource(R.string.location_row_exact, it.metres) }
    val warning = LibraryColors.Warning
    Text(
        buildAnnotatedString {
            append(words)
            if (circle != null) {
                append(" · ")
                withStyle(SpanStyle(color = if (exact.vague) warning else Color.Unspecified)) { append(circle) }
            }
        },
        color = LibraryColors.Muted, style = LibraryType.Caption, modifier = modifier,
    )
}

/** Live's teal for words and dots on the page: light enough to read on the dark one. */
internal val liveInk: Color
    @Composable get() = if (LibraryColors.Background.luminance() > 0.5f) LibraryColors.Accent else LIVE_CHIP_LIGHT

// --- The bubble -----------------------------------------------------------------------------------------------------

/** The bubble's frame around it (Bubble), and the map's height for its width, up to [BUBBLE_MAP_TALLEST] on a tablet. */
private val BUBBLE_FRAME = 5.dp
private const val BUBBLE_MAP_SHAPE = 145f / 262f
private val BUBBLE_MAP_TALLEST = 220.dp

/** How far the time stands from the second line's words: it is drawn at that line's end (Bubble). */
private val TIME_ROOM = 64.dp

/** The faces on a bubble's map, and the room round what it shows: a face stands over its place, and as far to each side. */
private val BUBBLE_FACE = 36.dp
private val BUBBLE_TOP = 40.dp
private val BUBBLE_FLAG = 28.dp
private val BUBBLE_BOTTOM = 4.dp
private val BUBBLE_MARGIN = 14.dp
private val BUBBLE_SIDE = 26.dp

/** A bubble's map is never closer than this many metres across. */
private const val BUBBLE_LEAST_M = 120.0

/**
 * A location's bubble inside its frame: whether it is live or when it ended, a small map, a title and a line. An ended live
 * share's map is everyone's way in the time of it, in colour (2026-12-31, hen). The message's own time is drawn at the end
 * of the last line by the bubble. A tap opens the map; that is the bubble's, too.
 */
@Composable
internal fun LocationContent(message: TextMessage) {
    val ui = LocalLocation.current
    val none = remember { LocationState() }
    // Each second looked at, drawn again only when what it says changed.
    val shown by remember(message, ui) {
        derivedStateOf { LocationBubble.of(message, ui?.state?.value ?: none, ui?.now ?: System.currentTimeMillis()) }
    }
    val now = shown ?: return
    if (ui != null && now.asksMine) DisposableEffect(ui, message.id) {
        ui.looksAt(message.id, true)
        onDispose { ui.looksAt(message.id, false) }
    }
    val mine = message.outgoing
    val ink = if (mine) LibraryColors.OnMine else LibraryColors.OnTheirs
    val muted = if (mine) LibraryColors.OnMineMuted else LibraryColors.OnTheirsMuted
    val user = if (mine) "" else message.author ?: message.user
    // As wide as the widest bubble (2026-12-31, hen: "make the location message bubble as width as the max bubble width").
    val wide = bubbleMaxWidth() - BUBBLE_FRAME * 2
    val high = (wide * BUBBLE_MAP_SHAPE).coerceAtMost(BUBBLE_MAP_TALLEST)
    val span = if (now.ended && ui != null) endedSpan(ui, message) else null
    val paths = if (span != null && ui != null) bubblePaths(ui, span, message.id, user, now.place, wide, high) else null
    val bubble = now.with(paths)
    Column(Modifier.width(wide).testTag("location-bubble")) {
        AnimatedContent(bubble.head, contentKey = { it::class }, transitionSpec = { fadeIn(tween(220)).togetherWith(fadeOut(tween(180))) }, label = "location head") { head ->
            when (head) {
                BubbleHead.None -> Unit
                is BubbleHead.Live -> Head(untilWords(head.ends, user)?.let { stringResource(R.string.location_tag_live_until, it) } ?: stringResource(R.string.location_tag_live, timeLeft(LocalResources.current, head.left)), ink, dot = true)
                is BubbleHead.Ended -> {
                    val why = when (head.why) {
                        StopWhy.MET -> stringResource(R.string.location_over_met)
                        StopWhy.HOME -> stringResource(R.string.location_over_home)
                        StopWhy.NONE -> null
                    }
                    Head(listOfNotNull(stringResource(R.string.location_tag_ended, clockTime(ui?.here(head.at) ?: head.at)), why).joinToString(" · "), muted, dot = false)
                }
            }
        }
        Box(Modifier.clip(RoundedCornerShape(13.dp))) {
            if (span != null && paths?.none != true) {
                val hues = LocalMemberHues.current
                val colors = colorsOf(span.shares.map { it.user }.distinct(), hues)
                PlacesDrawing(
                    markers = paths?.markers.orEmpty(), width = wide, height = high,
                    // With room for a meeting's flag over the faces of those who met there.
                    face = BUBBLE_FACE, top = if (paths?.flag != null) BUBBLE_TOP + BUBBLE_FLAG * FLAG_SHAPE else BUBBLE_TOP, bottom = BUBBLE_BOTTOM, least = BUBBLE_LEAST_M, whole = false, scale = false,
                    margin = BUBBLE_MARGIN, side = BUBBLE_SIDE,
                    paths = remember(paths, colors) { paths?.paths.orEmpty().map { DrawnPath(it.parts, colors[it.user] ?: Color.Gray) } },
                    fit = paths?.fit, beside = true, flag = paths?.flag, flagSize = BUBBLE_FLAG,
                    // Still being read, for a moment: empty paper, and no streets asked for that would then be others.
                    ready = paths != null,
                )
            } else {
                // Its circle shrinks as the place gets better in the minute after it went.
                val accuracy by animateFloatAsState(bubble.place.accuracy, tween(600), label = "accuracy")
                val drawn = if (bubble.live || bubble.ended) bubble.place else bubble.place.copy(accuracy = accuracy)
                PlacesDrawing(
                    // (Ended with no path kept here: its last place, in colour as any other.)
                    // Live, it moves through each second as on the big map.
                    markers = listOf(MapMarker(user, drawn, bubble.trail, live = true)).let { if (bubble.live) gliding(it) else it }, width = wide, height = high,
                    face = BUBBLE_FACE, top = BUBBLE_TOP, bottom = BUBBLE_BOTTOM, least = maxOf(BUBBLE_LEAST_M, drawn.accuracy * 3.0),
                    whole = true, scale = false,
                )
            }
        }
        val second = when (val line = bubble.line) {
            BubbleLine.None -> null
            is BubbleLine.Exact -> stringResource(if (line.improving) R.string.location_exact_improving else R.string.location_exact, line.metres)
            is BubbleLine.From ->
                if (line.exact > 0) stringResource(R.string.location_away_exact, distanceWords(line.away), line.exact) else stringResource(R.string.location_away, distanceWords(line.away))
            is BubbleLine.StopsAt -> stringResource(R.string.location_stops_at, clockTime(ui?.here(line.at) ?: line.at))
            is BubbleLine.StopsWhen -> stringResource(
                when {
                    line.ends == ShareEnd.HOME -> R.string.location_waits_home
                    line.ends == ShareEnd.BACK_HOME -> R.string.location_back_home_note
                    line.alone -> R.string.location_waits_share
                    else -> R.string.location_waits_together
                },
            )
            is BubbleLine.Over -> listOfNotNull(timeLeft(LocalResources.current, line.length), line.gone?.let { distanceWords(it) }).joinToString(" · ")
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
                    BubbleTitle.MINE -> stringResource(R.string.location_mine)
                    BubbleTitle.THEIRS -> stringResource(R.string.location_theirs, placeName(user))
                },
                color = ink, style = LibraryType.Body.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(start = 5.dp),
            )
        }
        if (second != null) Text(second, color = muted, style = LibraryType.Caption, modifier = Modifier.padding(start = 7.dp, end = TIME_ROOM, top = 1.dp, bottom = 3.dp))
    }
}

/** The time of ended share [message] and whose shares were in it; null: it isn't among the chat's messages. */
@Composable
private fun endedSpan(ui: LocationUi, message: TextMessage): PathSpan? {
    val span by remember(ui, message) { derivedStateOf { PathSpan.of(ui.shares.value, message, ui.now) } }
    return span
}

/** An ended bubble's map, read and worked out off the screen's thread; null: not yet. A path that came later is drawn once it is here. */
@Composable
private fun bubblePaths(ui: LocationUi, span: PathSpan, id: String, user: String, place: Place, width: Dp, height: Dp): BubblePaths? {
    val density = LocalDensity.current
    val came by remember(ui, span.ids) { derivedStateOf { span.ids.sumOf { ui.state.value.pathsCame[it] ?: 0 } } }
    val box = with(density) {
        BubbleBox(width.toPx(), height.toPx(), BUBBLE_MARGIN.toPx(), BUBBLE_SIDE.toPx(), BUBBLE_TOP.toPx(), BUBBLE_BOTTOM.toPx(), BUBBLE_LEAST_M)
    }
    val ask = BubbleAsk(span, user, place, box, came)
    var paths by remember(ui, id) { mutableStateOf(ui.keptPaths(ask)) }
    DisposableEffect(ui, ask) {
        var on = true
        ui.makePaths(ask) { if (on) paths = it }
        onDispose { on = false }
    }
    LaunchedEffect(ui, span.ids) { ui.looksAtPaths(span.ids) }
    return paths
}

/** The line over a location's small map. */
@Composable
private fun Head(text: String, color: Color, dot: Boolean) {
    Row(Modifier.padding(start = 7.dp, end = 7.dp, top = 2.dp, bottom = 5.dp).testTag("location-bubble-head"), verticalAlignment = Alignment.CenterVertically) {
        // Ringed in the words' own colour: a bubble may be teal, too.
        if (dot) Box(Modifier.padding(end = 6.dp).size(10.dp).background(color, CircleShape).padding(1.5.dp).background(LocationTeal, CircleShape))
        Text(text, color = color, style = LibraryType.Caption.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// --- In mine, and in the chat ---------------------------------------------------------------------------------------

/**
 * Share live, the last row in the bubble of my location [id] for a minute, while it is my newest message (2026-12-31, hen: "i
 * don't like the bar below the message", and chose "One button inside the bubble"; until then chips under it). A tap opens
 * its menu there: 15 minutes, 1 hour, 8 hours, until I'm home or back home, until we're all together ([LocationUi.ends]).
 * [taps]: messages aren't being selected.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun ShareLiveRow(id: String, taps: Boolean) {
    val ui = LocalLocation.current ?: return
    var open by remember(id) { mutableStateOf(false) }
    val offered by remember(id, ui) { derivedStateOf { ui.offered(id, open) } }
    // Its height goes with the bubble's own easing.
    AnimatedVisibility(offered, enter = fadeIn(tween(220)), exit = fadeOut(tween(180))) {
        val ink = LibraryColors.OnMine
        Box {
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.padding(horizontal = 4.dp).padding(top = 2.dp).fillMaxWidth().height(1.dp).background(ink.copy(alpha = 0.25f)))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = taps, role = Role.Button) { open = true }.testTag("location-keep")
                        .heightIn(min = 44.dp).padding(horizontal = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Ringed in the words' own colour, as Live's: the bubble may be teal, too.
                    Box(Modifier.size(10.dp).background(ink, CircleShape).padding(1.5.dp).background(LocationTeal, CircleShape))
                    Text(
                        stringResource(R.string.location_share_live), color = ink, style = LibraryType.Body.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    )
                    Icon(LibraryIcons.ChevronRight, null, tint = ink, modifier = Modifier.size(18.dp))
                }
            }
            DropdownMenu(open && offered, onDismissRequest = { open = false }, shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.semantics { testTagsAsResourceId = true }.testTag("location-keep-menu")) {
                    Text(
                        stringResource(R.string.location_share_live_title), color = LibraryColors.Muted, style = LibraryType.Caption,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
                    )
                    LocationRules.KEEP_MINUTES.forEach { minutes ->
                        val words = if (minutes < 60) stringResource(R.string.location_minutes, minutes) else timeLeft(LocalResources.current, TimeLeft(minutes / 60, minutes % 60))
                        LiveChoice(words, null, "location-keep-$minutes") { open = false; ui.keep(id, minutes) }
                    }
                    ui.ends.value.forEach { ends ->
                        LiveChoice(
                            stringResource(untilChoice(ends)), if (ends == ShareEnd.BACK_HOME) stringResource(R.string.location_back_home_note) else null, "location-keep-" + untilTag(ends),
                        ) { open = false; ui.keepUntil(id, ends) }
                    }
                }
            }
        }
    }
}

/** One of Share live's choices, with what it does under it where its name doesn't say that. */
@Composable
private fun LiveChoice(words: String, note: String?, tag: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Column(Modifier.padding(vertical = if (note == null) 0.dp else 6.dp)) {
                Text(words, color = LibraryColors.OnBackground, style = LibraryType.Body)
                if (note != null) Text(note, color = LibraryColors.Muted, style = LibraryType.Caption)
            }
        },
        modifier = Modifier.testTag(tag), onClick = onClick,
    )
}

/** A line in the chat at its time: someone came close to the one who shares, or the share ended and why. */
@Composable
internal fun LocationLineRow(row: ChatRow.LocationLine, modifier: Modifier = Modifier) {
    val note = row.note
    note.meet?.let { return MeetLineRow(it, row.outgoing, row.author, modifier.testTag("location-line")) }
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
                else untilWords(now.ends, "")?.let { stringResource(R.string.location_strip_until, it) }
                    ?: stringResource(R.string.location_strip, timeLeft(LocalResources.current, now.left)),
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
internal val STOP_RED = Color(0xFFC4403F)

@Composable
private fun StripButton(text: String, color: Color, tag: String, onClick: () -> Unit) {
    Box(
        Modifier.testTag(tag).clip(LibraryShapes.Pill).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, style = LibraryType.Caption.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, modifier = Modifier.background(color, LibraryShapes.Pill).padding(horizontal = 14.dp, vertical = 9.dp))
    }
}

/** That row's sheet: how long is left, more of it, Stop, until when else, and what stops it by itself; one with no time has neither more nor those switches. */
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
                if (now.ends != ShareEnd.TIME) stringResource(R.string.location_until_most, stringResource(untilChoice(now.ends)))
                else stringResource(R.string.location_sheet_left, timeLeft(LocalResources.current, now.left), clockTime(ui.here(now.until))),
                color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 3.dp),
            )
            val others = LocationRules.instead(now.ends, ui.ends.value)
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp, bottom = if (others.isEmpty()) 16.dp else 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (now.ends == ShareEnd.TIME) {
                    SheetButton(stringResource(R.string.location_more_15), "location-more-15", LibraryColors.Background, LibraryColors.OnBackground, Modifier.weight(1f)) { ui.extend(15) }
                    SheetButton(stringResource(R.string.location_more_hour), "location-more-60", LibraryColors.Background, LibraryColors.OnBackground, Modifier.weight(1f)) { ui.extend(60) }
                }
                SheetButton(stringResource(R.string.location_stop), "location-sheet-stop", STOP_RED, Color.White, Modifier.weight(1f)) { ui.stop(); close() }
            }
            if (others.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (ends in others) SheetButton(stringResource(untilChoice(ends)), "location-more-" + untilTag(ends), LibraryColors.Background, LibraryColors.OnBackground, Modifier.weight(1f)) { ui.runUntil(ends) }
            }
            if (now.ends != ShareEnd.TIME) return@Column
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
