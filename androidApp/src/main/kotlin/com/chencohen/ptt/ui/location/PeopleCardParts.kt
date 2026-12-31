package com.chencohen.ptt.ui.location

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.genderedString
import com.chencohen.ptt.location.CardAction
import com.chencohen.ptt.location.CardFace
import com.chencohen.ptt.location.ChosenPerson
import com.chencohen.ptt.location.ChosenWords
import com.chencohen.ptt.location.Closing
import com.chencohen.ptt.location.FaceLabel
import com.chencohen.ptt.location.PeopleCard
import com.chencohen.ptt.location.PersonLine
import com.chencohen.ptt.location.Place
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryShapes
import com.chencohen.ptt.ui.style.LibraryType
import kotlin.math.PI

/*
 * The full map's card (2026-12-31, hen chose "A. Faces in a row"; docs/screens/location.md, "The card"): everyone's face in a
 * row, a line for the one chosen, round buttons. What it says is the shared logic's (location/PeopleCard.kt).
 */

private val FACE = 38.dp

/** The ring round it, with a little air between them, and the halo of the one chosen round that. */
private val RING = 2.5.dp
private val RINGED = FACE + (RING + 2.dp) * 2
private val HALO = RINGED + 8.dp

/** Everyone in the chat; a tap chooses, a hold turns their path off and on. It goes to [scrollTo], who was chosen by hand, when their face isn't seen. */
@Composable
internal fun FacesRow(faces: List<CardFace>, colors: Map<String, Color>, scrollTo: String?, tap: (user: String) -> Unit, path: (user: String) -> Unit) {
    val row = rememberLazyListState()
    val facesNow = rememberUpdatedState(faces)
    LaunchedEffect(scrollTo) {
        val at = facesNow.value.indexOfFirst { it.user == scrollTo }
        val shown = row.layoutInfo
        val seen = shown.visibleItemsInfo.any { it.index == at && it.offset >= shown.viewportStartOffset && it.offset + it.size <= shown.viewportEndOffset }
        if (scrollTo != null && at >= 0 && !seen) row.animateScrollToItem(at)
    }
    LazyRow(Modifier.fillMaxWidth().testTag("location-card-faces"), state = row, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        items(faces, key = { it.user }) { face -> Face(face, colors[face.user] ?: LocationTeal, Modifier.animateItem(), { tap(face.user) }, { path(face.user) }) }
    }
}

@Composable
private fun Face(face: CardFace, color: Color, modifier: Modifier, tap: () -> Unit, path: () -> Unit) {
    val name = if (face.user.isEmpty()) stringResource(R.string.location_me) else placeName(face.user)
    val id = face.user.ifEmpty { "me" }
    val drawn = face.path
    val toggle = stringResource(R.string.location_path_toggle, name)
    val shown = if (drawn == null) null else stringResource(if (drawn) R.string.location_path_shown else R.string.location_path_hidden)
    Column(
        modifier.widthIn(min = HALO + 8.dp).clip(LibraryShapes.Tile)
            .combinedClickable(role = Role.Button, onLongClickLabel = if (drawn == null) null else toggle, onLongClick = if (drawn == null) null else path, onClick = tap)
            .semantics { selected = face.chosen }.testTag("location-card-face-$id"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(HALO).then(if (face.chosen) Modifier.background(color.copy(alpha = 0.25f), CircleShape) else Modifier)
                // The path's own node: its state is read here, and a hold on it turns the path as anywhere on the face.
                .then(if (shown == null) Modifier else Modifier.testTag("location-path-toggle-$id").semantics { stateDescription = shown }),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(RINGED).background(LibraryColors.Raised, CircleShape))
            Canvas(Modifier.size(RINGED)) {
                val wide = RING.toPx()
                val radius = (size.minDimension - wide) / 2
                // Their path is off: as many whole dashes as go round.
                val dash = (2 * PI * radius / 24).toFloat()
                drawCircle(color, radius, style = Stroke(wide, pathEffect = if (drawn == false) PathEffect.dashPathEffect(floatArrayOf(dash, dash)) else null))
            }
            Avatar(face.user, FACE, name)
        }
        Text(
            when (val label = face.label) {
                FaceLabel.Me -> stringResource(R.string.location_me)
                is FaceLabel.Away -> distanceWords(label.away)
                FaceLabel.Name -> name
                FaceLabel.NotSharing -> genderedString(R.string.location_not_sharing, face.user)
            },
            color = if (face.chosen) LibraryColors.OnBackground else LibraryColors.Muted,
            style = if (face.chosen) LibraryType.Small.copy(fontWeight = FontWeight.Bold) else LibraryType.Small,
            // Clear of the tile's round corners, which cut the ends of "not sharing".
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 96.dp).padding(horizontal = 8.dp),
        )
    }
}

/** The one chosen: an arrow to them from the way the phone points (else north up), their name and how far, how they move, and the buttons. */
@Composable
internal fun ChosenLine(card: PeopleCard, here: Place?, /** What is up on the map while it turns with the phone. */ turn: State<Float>?, act: (CardAction) -> Unit) {
    val one = card.chosen
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("location-card-chosen"), verticalAlignment = Alignment.CenterVertically) {
        val bearing = one.bearing
        if (bearing != null) WayArrow(wayOnScreen(bearing, here, turn), liveInk, 24.dp, Modifier.padding(start = 2.dp))
        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            val style = LibraryType.Body.copy(fontWeight = FontWeight.SemiBold)
            Row(Modifier.testTag("location-map-title")) {
                // A long name is cut, never how far.
                Text(if (one.user.isEmpty()) stringResource(R.string.location_me) else placeName(one.user), color = LibraryColors.OnBackground, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                one.away?.let { Text(" · " + distanceWords(it), color = LibraryColors.OnBackground, style = style, maxLines = 1, softWrap = false) }
            }
            ChosenHow(one)
        }
        card.buttons.forEach { action -> RoundAction(action) { act(action) } }
    }
}

/** "38 km/h west · ± 8 m · getting closer · about 4 min", as much of it as fits. */
@Composable
private fun ChosenHow(one: ChosenPerson) {
    val moving = one.line as? PersonLine.Moving
    val short = when (val line = one.line) {
        is PersonLine.Moving -> stringResource(R.string.location_moving, line.kmh)
        PersonLine.Still -> stringResource(R.string.location_still)
        is PersonLine.Updated -> stringResource(R.string.location_updated_minutes, line.minutes)
        PersonLine.NotSharing -> genderedString(R.string.location_not_sharing, one.user)
        PersonLine.Close -> stringResource(R.string.location_close_line)
    }
    val long = moving?.heading?.let { stringResource(R.string.location_moving_way, moving.kmh, stringResource(it.word)) } ?: short
    val exact = one.exact?.let { stringResource(R.string.location_row_exact, it.metres) }
    val closing = when (one.closing.kind) {
        Closing.Kind.CLOSER -> stringResource(R.string.location_closer)
        Closing.Kind.APART -> stringResource(R.string.location_apart)
        Closing.Kind.NEITHER -> null
    }
    val minutes = one.closing.minutes?.let { stringResource(R.string.location_about, it) }
    val warning = if (one.exact?.vague == true) LibraryColors.Warning else Color.Unspecified
    fun words(fit: ChosenWords) = buildAnnotatedString {
        append(if (fit.heading) long else short)
        if (exact != null) {
            append(" · ")
            withStyle(SpanStyle(color = warning)) { append(exact) }
        }
        if (fit.closing && closing != null) append(" · $closing")
        if (fit.minutes && minutes != null) append(" · $minutes")
    }
    val measurer = rememberTextMeasurer()
    val style = LibraryType.Caption
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val fit = ChosenWords.of(constraints.maxWidth.toFloat()) { measurer.measure(words(it), style, maxLines = 1, softWrap = false).size.width.toFloat() }
        Text(words(fit), color = LibraryColors.Muted, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("location-map-line"))
    }
}

/** One of the card's round buttons; the touch is larger than the circle. */
@Composable
internal fun RoundAction(action: CardAction, onClick: () -> Unit) {
    val words = stringResource(
        when (action) {
            CardAction.NAVIGATE -> R.string.location_navigate
            CardAction.MEET -> R.string.location_meet
            CardAction.STOP -> R.string.location_banner_stop
            CardAction.START, CardAction.STARTING -> R.string.location_banner_start
        },
    )
    val tag = when (action) {
        CardAction.NAVIGATE -> "location-navigate"
        CardAction.MEET -> "location-meet"
        CardAction.STOP -> "location-map-stop"
        CardAction.START, CardAction.STARTING -> "location-map-start"
    }
    val on = action != CardAction.STARTING
    Box(
        Modifier.testTag(tag).size(48.dp).clip(CircleShape).clickable(enabled = on, role = Role.Button, onClick = onClick).semantics { contentDescription = words }.alpha(if (on) 1f else 0.5f),
        contentAlignment = Alignment.Center,
    ) {
        val back = when (action) {
            CardAction.STOP -> STOP_RED
            CardAction.START, CardAction.STARTING -> LocationTeal
            else -> LibraryColors.Muted.copy(alpha = 0.14f)
        }
        val ink = LibraryColors.OnBackground
        Box(Modifier.size(38.dp).background(back, CircleShape), contentAlignment = Alignment.Center) {
            when (action) {
                CardAction.NAVIGATE -> WayArrow(0f, ink, 18.dp)
                CardAction.MEET -> Canvas(Modifier.size(18.dp)) { flag(Offset(size.width / 2, size.height / 2), size.height, ink) }
                CardAction.STOP -> Box(Modifier.size(13.dp).background(Color.White, RoundedCornerShape(3.dp)))
                CardAction.START, CardAction.STARTING -> Icon(LibraryIcons.Pin, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
}
