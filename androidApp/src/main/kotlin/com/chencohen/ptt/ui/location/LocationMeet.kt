package com.chencohen.ptt.ui.location

import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.genderedString
import com.chencohen.ptt.location.MeetLine
import com.chencohen.ptt.location.PathPart
import com.chencohen.ptt.location.meet.MeetHead
import com.chencohen.ptt.location.meet.MeetPerson
import com.chencohen.ptt.location.meet.MeetView
import com.chencohen.ptt.location.meet.MoveBy
import com.chencohen.ptt.location.meet.RoadsCard
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryShapes
import com.chencohen.ptt.ui.style.LibraryType

/*
 * Meeting each other on the chat's map (2026-12-31, hen; docs/screens/location.md, "Meeting"): the flag where everyone
 * meets, the ways there and the card. What they say is the shared logic's (location/meet/MeetView.kt).
 */

/** The flag's own red, the same in both themes: its white flag reads on it. */
internal val FLAG_RED = Color(0xFFE8504F)

/** The flag's height for its width: a circle and its point, as the faces' pins. */
internal const val FLAG_SHAPE = 1.24f

/** Room for "Meet here" in any language; the button stands in the middle of it. */
internal val MEET_HERE_WIDTH = 200.dp

/** A meeting's point: a red pin with a white flag, its tip on the place. */
@Composable
internal fun MeetFlag(size: Dp, modifier: Modifier = Modifier) {
    val words = stringResource(R.string.location_meet_point)
    Canvas(modifier.semantics { contentDescription = words }) {
        val r = this.size.width / 2
        val tip = Path().apply {
            moveTo(r * 0.6f, r * 1.85f)
            lineTo(r * 1.4f, r * 1.85f)
            lineTo(r, this@Canvas.size.height)
            close()
        }
        drawPath(tip, Color.White)
        drawCircle(Color.White, r, Offset(r, r))
        drawCircle(FLAG_RED, r * 0.9f, Offset(r, r))
        flag(Offset(r, r), size.toPx() * 0.5f, Color.White)
    }
}

/** A flag on its pole, [high] tall, about [middle]. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.flag(middle: Offset, high: Float, color: Color) {
    val left = middle.x - high * 0.32f
    val top = middle.y - high / 2
    drawLine(color, Offset(left, top), Offset(left, top + high), high * 0.12f, StrokeCap.Round)
    drawPath(
        Path().apply {
            moveTo(left, top)
            lineTo(left + high * 0.78f, top)
            lineTo(left + high * 0.6f, top + high * 0.28f)
            lineTo(left + high * 0.78f, top + high * 0.56f)
            lineTo(left, top + high * 0.56f)
            close()
        },
        color,
    )
}

/** Over a spot of the map that was held: the point goes there, for everyone. */
@Composable
internal fun MeetHereButton(modifier: Modifier, meet: () -> Unit) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier.testTag("location-meet-here").shadow(4.dp, LibraryShapes.Pill).clip(LibraryShapes.Pill).background(FLAG_RED).clickable(role = Role.Button, onClick = meet)
                .heightIn(min = 44.dp).padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) { Text(stringResource(R.string.location_meet_here), color = Color.White, style = LibraryType.Body.copy(fontWeight = FontWeight.SemiBold), maxLines = 1) }
    }
}

/** The ways as the map draws them: mine thicker and over the others'; with no roads known dashed. */
internal fun MeetView.drawn(colors: Map<String, Color>): List<DrawnPath> = lines.map {
    DrawnPath(listOf(PathPart(it.points, gap = !it.roads)), colors[it.user] ?: Color.Gray, if (it.user.isEmpty()) 6.dp else 4.dp, ends = false)
}

/** The meeting's card: when everyone is there, a row for each, how I move, and what can be done about the point. */
@Composable
internal fun MeetCard(ui: LocationUi, view: MeetView, colors: Map<String, Color>, noMaps: () -> Unit, tap: (user: String) -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    Column(Modifier.testTag("location-meet-card")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.padding(end = 12.dp).size(44.dp).background(FLAG_RED.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(22.dp)) { flag(Offset(size.width / 2, size.height / 2), size.height, FLAG_RED) }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    when (val head = view.head) {
                        MeetHead.Looking -> stringResource(R.string.location_meet_looking)
                        is MeetHead.In -> stringResource(R.string.location_meet_in, timeLeft(resources, head.left))
                        MeetHead.There -> stringResource(R.string.location_meet_all_there)
                        is MeetHead.Over -> stringResource(if (head.together) R.string.location_meet_together else R.string.location_meet_ended)
                    },
                    color = LibraryColors.OnBackground, style = LibraryType.RowTitle, modifier = Modifier.testTag("location-meet-title"),
                )
                val chosen = view.chosenBy?.let { if (it.isEmpty()) stringResource(R.string.location_meet_chosen_me) else stringResource(R.string.location_meet_chosen, placeName(it)) }
                val second = listOfNotNull(
                    chosen,
                    if (view.noRoads) stringResource(R.string.location_meet_no_roads) else null,
                    if (chosen == null && view.canMove && view.point != null) stringResource(R.string.location_meet_hold) else null,
                )
                if (second.isNotEmpty()) Text(second.joinToString(" · "), color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.testTag("location-meet-line"))
            }
        }
        // My way needs the roads here, unless I am not in it.
        val roads by remember(ui) { derivedStateOf { RoadsCard.of(ui.roads.value) } }
        if (view.by != null) roads?.let { RoadsLine(it, ui.roadsGet, ui.roadsStop) }
        Column(Modifier.padding(top = 8.dp).heightIn(max = 190.dp).verticalScroll(rememberScrollState())) {
            view.people.forEach { MeetRow(it, colors[it.user] ?: Color.Gray) { tap(it.user) } }
        }
        val by = view.by
        if (by != null) Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.testTag("location-meet-mode").clip(LibraryShapes.Pill).background(LibraryColors.Background)) {
                MoveBy.entries.forEach { one ->
                    val on = one == by
                    Box(
                        Modifier.testTag(if (one == MoveBy.WALK) "location-meet-walk" else "location-meet-drive").clip(LibraryShapes.Pill)
                            .background(if (on) LocationTeal else Color.Transparent).clickable(role = Role.RadioButton) { ui.meetBy(one) }
                            .semantics { selected = on }.heightIn(min = 44.dp).padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(stringResource(if (one == MoveBy.WALK) R.string.location_meet_walk else R.string.location_meet_drive), color = if (on) Color.White else LibraryColors.OnBackground, style = LibraryType.Caption.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
                    }
                }
            }
            Box(Modifier.weight(1f))
            // Gone once the point was handed over, until it is somewhere else.
            var handed by rememberSaveable(ui.chat) { mutableStateOf<String?>(null) }
            val waze = view.waze
            if (waze != null && waze != handed) MeetButton(stringResource(R.string.location_meet_waze), "location-meet-waze") {
                if (openLink(context, waze)) handed = waze else noMaps()
            }
        }
        val again = view.canMove && view.chosenBy != null
        if (again || view.canStop) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            if (again) MeetButton(stringResource(R.string.location_meet_auto), "location-meet-auto", Modifier.weight(1f, fill = false), onClick = ui.meetBest)
            if (view.canStop) MeetButton(stringResource(R.string.location_meet_stop), "location-meet-stop", Modifier.weight(1f, fill = false), LibraryColors.Error, ui.meetStop)
        }
    }
}

/** Someone's row: their line's colour, how they move and how far, and in how long they are there. */
@Composable
private fun MeetRow(person: MeetPerson, color: Color, tap: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(LibraryShapes.Tile).clickable(role = Role.Button, onClick = tap).padding(vertical = 5.dp).testTag("location-meet-person-${person.user.ifEmpty { "me" }}"), verticalAlignment = Alignment.CenterVertically) {
        val name = if (person.user.isEmpty()) stringResource(R.string.location_me) else placeName(person.user)
        Box(Modifier.width(4.dp).height(34.dp).background(color, CircleShape))
        Box(Modifier.padding(start = 8.dp)) { Avatar(person.user, 34.dp, name) }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(name, color = LibraryColors.OnBackground, style = LibraryType.Body.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val by = person.by?.let { stringResource(if (it == MoveBy.WALK) R.string.location_meet_walk else R.string.location_meet_drive) }
            val away = person.away?.let { distanceWords(it) }
            val quiet = if (person.quiet > 0) stringResource(R.string.location_updated_minutes, person.quiet) else null
            Text(listOfNotNull(by, away, quiet).joinToString(" · "), color = LibraryColors.Muted, style = LibraryType.Caption)
        }
        val left = person.left
        if (person.there) Text(stringResource(R.string.location_meet_there), color = liveInk, style = LibraryType.Body.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
        else if (left != null) Text(timeLeft(LocalResources.current, left), color = LibraryColors.OnBackground, style = LibraryType.Body.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
}

@Composable
internal fun MeetButton(text: String, tag: String, modifier: Modifier = Modifier, ink: Color = LibraryColors.OnBackground, onClick: () -> Unit) {
    Box(
        modifier.testTag(tag).clip(LibraryShapes.Pill).border(1.dp, LibraryColors.Muted.copy(alpha = 0.5f), LibraryShapes.Pill).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 44.dp).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = ink, style = LibraryType.Caption.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** What a line in the chat says of a meeting; while it is on and I don't share there, Join beside it. */
@Composable
internal fun MeetLineRow(line: MeetLine, outgoing: Boolean, author: String?, modifier: Modifier) {
    val ui = LocalLocation.current
    val join by remember(ui, line) { derivedStateOf { ui != null && line.kind == MeetLine.Kind.STARTED && MeetView.canJoin(ui.chat, line.id, ui.state.value) } }
    val starter = author ?: ui?.chat
    Row(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Text(
            when (line.kind) {
                MeetLine.Kind.STARTED -> if (outgoing || starter == null) stringResource(R.string.location_meet_started_me) else genderedString(R.string.location_meet_started, starter, placeName(starter))
                MeetLine.Kind.TOGETHER -> stringResource(R.string.location_meet_together)
                MeetLine.Kind.ENDED -> stringResource(R.string.location_meet_ended)
            },
            color = LibraryColors.Muted, style = LibraryType.Tiny, modifier = Modifier.weight(1f, fill = false).testTag("location-meet-chat-line"),
        )
        if (join && ui != null) Box(
            Modifier.padding(start = 8.dp).testTag("location-meet-join").clip(LibraryShapes.Pill).background(LocationTeal).clickable(role = Role.Button, onClick = ui.join)
                .heightIn(min = 44.dp).padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) { Text(stringResource(R.string.location_meet_join), color = Color.White, style = LibraryType.Caption.copy(fontWeight = FontWeight.SemiBold), maxLines = 1) }
    }
}

/** False: nothing took it. */
private fun openLink(context: Context, link: String): Boolean = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }.isSuccess
