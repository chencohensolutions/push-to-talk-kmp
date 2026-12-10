package com.chencohen.ptt.ui.talk

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.talk.Together
import com.chencohen.ptt.talk.TogetherEnd
import com.chencohen.ptt.talk.TogetherNote
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.PrimaryButton

// Together (2026-12-10, hen; sharedLogic talk/Together.kt): who is next to me, so neither phone plays the other's
// voice. Fable's mock (project files near-silence/): two linked rings on a face, the Who's with me? sheet, a note in the
// chat when it begins or ends.

/** The users this phone is together with now: their faces carry the rings. */
internal val LocalTogether = compositionLocalOf<Set<String>> { emptySet() }

/** Two linked rings, in [color]. */
@Composable
internal fun TogetherRings(size: Dp, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val r = this.size.minDimension * 0.27f
        val stroke = Stroke(width = this.size.minDimension * 0.11f)
        val cy = this.size.height / 2
        drawCircle(color, r, Offset(this.size.width / 2 - r * 0.62f, cy), style = stroke)
        drawCircle(color, r, Offset(this.size.width / 2 + r * 0.62f, cy), style = stroke)
    }
}

/** The mark on a face (top end): white rings on ink, ringed in the background so it stands off the face. */
@Composable
internal fun TogetherMark(size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).background(LibraryColors.Background, CircleShape).padding(1.5.dp).background(LibraryColors.Inverse, CircleShape).testTag("together-mark"),
        contentAlignment = Alignment.Center,
    ) {
        TogetherRings(size * 0.78f, LibraryColors.OnInverse)
    }
}

/**
 * Who's with me? (Fable's screen 2): the chat's other people as faces to tick, then how long. Their phones won't play
 * my voice and mine won't play theirs; everyone still gets the words.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun TogetherSheet(
    candidates: List<String>,
    nameOf: (String) -> String,
    face: @Composable (String, Dp) -> Unit,
    current: Map<String, Together>,
    /** Those the echo says may be near (ticked to start with, "seems near" under them). */
    near: Set<String>,
    done: (Set<String>, TogetherEnd) -> Unit,
    close: () -> Unit,
) {
    var picked by remember { mutableStateOf(current.keys.filter { it in candidates }.toSet() + near.filter { it in candidates }) }
    var end by remember { mutableStateOf(TogetherEnd.WIFI) }
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = close,
        sheetState = androidx.compose.material3.rememberBottomSheetState(
            androidx.compose.material3.SheetValue.Hidden,
            setOf(androidx.compose.material3.SheetValue.Hidden, androidx.compose.material3.SheetValue.Expanded),
        ),
        containerColor = LibraryColors.Raised,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp).testTag("together-sheet")) {
            Text(stringResource(R.string.together_title), color = LibraryColors.OnBackground, style = LibraryType.PageTitle)
            Text(stringResource(R.string.together_explain), color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                candidates.forEach { user ->
                    val on = user in picked
                    Column(
                        Modifier.width(76.dp).clickable(role = Role.Checkbox) { picked = if (on) picked - user else picked + user }
                            .semantics { selected = on; contentDescription = nameOf(user) }.testTag("together-pick-$user"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Box(Modifier.size(68.dp).then(if (on) Modifier.border(2.5.dp, LibraryColors.OnBackground, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
                                face(user, 58.dp)
                            }
                            if (on) Box(Modifier.align(Alignment.BottomEnd).size(22.dp).background(LibraryColors.Background, CircleShape).padding(2.dp).background(LibraryColors.Inverse, CircleShape), contentAlignment = Alignment.Center) {
                                Text("✓", color = LibraryColors.OnInverse, style = LibraryType.Tiny, fontWeight = FontWeight.Bold)
                            }
                        }
                        Text(nameOf(user), color = LibraryColors.OnBackground, style = LibraryType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                        if (user in near) Text(stringResource(R.string.together_seems_near), color = LibraryColors.Muted, style = LibraryType.Tiny, maxLines = 1)
                    }
                }
            }
            Text(stringResource(R.string.together_until), color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    TogetherEnd.WIFI to R.string.together_until_wifi,
                    TogetherEnd.HOURS to R.string.together_until_hours,
                    TogetherEnd.OFF to R.string.together_until_off,
                ).forEach { (choice, words) ->
                    val on = end == choice
                    Text(
                        stringResource(words),
                        color = if (on) LibraryColors.OnInverse else LibraryColors.OnBackground,
                        style = LibraryType.Caption, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.background(if (on) LibraryColors.Inverse else Color.Transparent, RoundedCornerShape(50))
                            .border(1.dp, if (on) LibraryColors.Inverse else LibraryColors.Muted.copy(alpha = 0.5f), RoundedCornerShape(50))
                            .clickable(role = Role.RadioButton) { end = choice }
                            .semantics { selected = on }
                            .testTag("together-until-${choice.name.lowercase()}")
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
            Spacer(Modifier.size(20.dp))
            PrimaryButton(stringResource(R.string.together_done), onClick = { done(picked, end); close() }, modifier = Modifier.fillMaxWidth().testTag("together-done"))
        }
    }
}

/**
 * The note at the bottom of the chat (Fable's screens 3, 4, 6): "Sharon is next to you · Not playing your voice on her
 * phone · Undo", what the other phone says, or that it ended. An echo from one of several phones asks Who's with me?.
 */
@Composable
internal fun TogetherNoteBar(note: TogetherNote, nameOf: (String) -> String, undo: () -> Unit, pick: () -> Unit, close: () -> Unit, modifier: Modifier = Modifier) {
    val name = nameOf(note.user)
    val (title, line, action) = when {
        note.user.isEmpty() -> Triple(stringResource(R.string.together_echo_title), stringResource(R.string.together_echo_line), stringResource(R.string.together_echo_pick))
        note.on && note.mine -> Triple(stringResource(R.string.together_next_to_you, name), stringResource(R.string.together_not_playing_there, name), stringResource(R.string.together_undo))
        note.on -> Triple(stringResource(R.string.together_next_to_you, name), stringResource(R.string.together_not_playing_here, name), stringResource(R.string.together_play_here))
        else -> Triple(stringResource(R.string.together_ended, name), stringResource(R.string.together_ended_line, name), null)
    }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp).heightIn(min = 52.dp)
            .background(LibraryColors.Raised, RoundedCornerShape(16.dp))
            .border(1.dp, LibraryColors.Muted.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
            .clickable(onClick = close)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("together-note"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(30.dp).background(LibraryColors.Inverse, CircleShape), contentAlignment = Alignment.Center) {
            TogetherRings(22.dp, LibraryColors.OnInverse)
        }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(title, color = LibraryColors.OnBackground, style = LibraryType.Caption, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, color = LibraryColors.Muted, style = LibraryType.Tiny, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (action != null) {
            Text(
                action,
                color = LibraryColors.OnBackground,
                style = LibraryType.Caption, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(role = Role.Button) { if (note.user.isEmpty()) pick() else undo(); close() }
                    .testTag("together-note-action").padding(8.dp),
            )
        }
    }
}
