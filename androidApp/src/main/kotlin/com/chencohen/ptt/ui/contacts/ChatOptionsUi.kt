package com.chencohen.ptt.ui.contacts

import androidx.compose.ui.semantics.heading

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.ChatOption
import com.chencohen.ptt.messaging.ChatOptionsView
import com.chencohen.ptt.messaging.ChatSilences
import com.chencohen.ptt.messaging.ChatTones
import com.chencohen.ptt.messaging.OptionChip
import com.chencohen.ptt.messaging.OptionChipKind
import com.chencohen.ptt.messaging.SilenceLength
import com.chencohen.ptt.messaging.TellKind
import com.chencohen.ptt.messaging.PrivateMessages
import com.chencohen.ptt.messaging.Tone
import com.chencohen.ptt.messaging.ToneLength
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType

/**
 * This chat's options (2026-12-01, hen: "a smart options button"; 2026-12-02, Fable's menu, docs/screens/conversation.md):
 * what its button and drawer show and do. Provided by the chat's route; null where there is no such button (the
 * floating chat, the Talk tab).
 */
internal class ChatOptionsUi(
    val view: ChatOptionsView,
    /** The contact's or group's name, as the drawer says it ("When I send to Dana"). */
    val name: String,
    /** The contact's user (their form of the Hebrew words); null for a group. */
    val user: String?,
    /** Their face, at a size (the letter circle, or the group's). */
    val face: @Composable (Dp) -> Unit,
    val set: (ChatOption, Boolean) -> Unit,
    val setLength: (Int) -> Unit,
    /** The silence of their voice and messages, for a length (SilenceLength): Messaging.setSilence. */
    val setSilence: (voice: Boolean, messages: Boolean, length: Int) -> Unit,
    /** "More about <name>": the contact's or group's page, with mute, colour, direction and search. */
    val more: () -> Unit,
    /** Who's with me? (Together.kt, 2026-12-10, hen): who is next to me among this chat's people, and the sheet. */
    val together: List<String> = emptyList(),
    val openTogether: (() -> Unit)? = null,
    /** Their Talk volume as the header shows it (PeerVolume, while fresh), percent; null: not known, or a group. */
    val theirVolume: Int? = null,
    /** Whisper's level for this chat (10, 20 or 30; Messaging.setWhisperLevel). */
    val setWhisperLevel: (Int) -> Unit = {},
    /** "Sound for the next message" on or off (Messaging.setSoundNext; ChatBeeps). */
    val setSoundNext: (Boolean) -> Unit = {},
    /** How long Private stays on (Messaging.setPrivateLength; PrivateMessages, 2026-12-22, hen). */
    val setPrivateLength: (Int) -> Unit = {},
    /** "Tell me when": a one-time ask on or off (Messaging.setTell; TellWhen, 2026-12-17, hen). */
    val setTell: (TellKind, Boolean) -> Unit = { _, _ -> },
)

internal val LocalChatOptions = androidx.compose.runtime.staticCompositionLocalOf<ChatOptionsUi?> { null }

/**
 * The options button: round with the sliders at Normal, never a dot; while something is on it shows what is on by its
 * icon only (2026-12-02, hen: "remove the time from the menu button, only icon"; the drawer says until when): the
 * moon (teal) for Quiet, the bell (red) for Urgent, the crossed speaker (amber) for their silence. A second one rides
 * beside it as a small icon. While the chat is busy and what I send arrives without sound (2026-12-16, hen chose C in
 * project files silent-repeat/; ChatBeeps), a small crossed bell sits on its corner (a bell while Sound for the next
 * message is on). A "Tell me when" ask (2026-12-17, hen) shows as the teal bell with "when it arrives" or "when read"
 * when nothing else is on, else as a small second icon (the bell, or the eye for reading). While Private is on
 * (2026-12-22, hen) a crossed eye sits on its other corner, whatever else shows. While my location goes out live here
 * (2026-12-31, hen) a teal pin sits at its bottom start, under the eye, so all of them can show together.
 */
@Composable
internal fun OptionsButton(size: Dp, ui: ChatOptionsUi, reading: LayoutDirection) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.chat_options)
    val chips = ui.view.chips
    val first = chips.firstOrNull()
    val busy = ui.view.quietUntil != null
    val busyLine = if (!busy) null else if (ui.view.soundNext) stringResource(R.string.chat_busy_badge_sound) else stringResource(R.string.chat_busy_badge)
    val privateSaid = if (ui.view.privateOn) privateLine(ui.view.privateLength, ui.view.privateEndsAt) else null
    val sharing = com.chencohen.ptt.ui.location.sharingHere()
    val sharingLine = if (sharing) stringResource(R.string.location_mine_live) else null
    val state = (chips.map { chipLine(it, ui.name) } + listOfNotNull(sharingLine, privateSaid, busyLine)).joinToString(", ")
    Box {
        val fill = when (first?.kind) {
            OptionChipKind.URGENT -> LibraryColors.Error
            // Solid, not see-through (2026-12-02, hen: "the shadow behind the transparent button is weird"): a see-through fill
            // shows the button's own shadow inside it, so the tint is laid over the raised colour. Whisper as Quiet (the mock).
            OptionChipKind.QUIET, OptionChipKind.WHISPER, OptionChipKind.TELL_ARRIVES, OptionChipKind.TELL_READS -> LibraryColors.Accent.copy(alpha = 0.16f).compositeOver(LibraryColors.Raised)
            OptionChipKind.SILENCE -> LibraryColors.Warning.copy(alpha = 0.18f).compositeOver(LibraryColors.Raised)
            null -> LibraryColors.Raised
        }
        val shape = RoundedCornerShape(50)
        Box(
            Modifier.heightIn(min = size)
                // The shadow outside the size animation (2026-12-02, hen: "shadow cropping in menu button"): animateContentSize
                // clips what is inside it, so a shadow drawn there was cut to the button's box.
                .shadow(6.dp, shape)
                // One smooth move sideways as it opens into a pill or folds back to the round button.
                .animateContentSize(tween(220))
                .background(fill, shape)
                .then(
                    when (first?.kind) {
                        OptionChipKind.QUIET, OptionChipKind.WHISPER, OptionChipKind.TELL_ARRIVES, OptionChipKind.TELL_READS -> Modifier.border(1.5.dp, LibraryColors.Accent, shape)
                        OptionChipKind.SILENCE -> Modifier.border(1.5.dp, LibraryColors.Warning, shape)
                        else -> Modifier
                    },
                )
                .clip(shape)
                .testTag("chat-options")
                .clickable(role = Role.Button, onClickLabel = label) { open = true }
                .semantics {
                    contentDescription = label
                    if (state.isNotEmpty()) stateDescription = state
                },
            contentAlignment = Alignment.Center,
        ) {
            if (first == null) {
                Box(Modifier.size(size), contentAlignment = Alignment.Center) {
                    Icon(LibraryIcons.Settings, null, tint = LibraryColors.OnBackground, modifier = Modifier.size(size * 0.45f))
                }
            } else {
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides reading) {
                    val second = chips.getOrNull(1)
                    // "Tell me when" alone (2026-12-17, hen; mock notify-read/): the bell with "when it arrives" or "when
                    // read"; beside anything else it is only an icon, so the pill never grows long.
                    val words = when (first.kind) {
                        OptionChipKind.TELL_ARRIVES -> stringResource(R.string.chat_tell_pill_arrives)
                        OptionChipKind.TELL_READS -> stringResource(R.string.chat_tell_pill_reads)
                        else -> null
                    }
                    // Round like the sliders button with one icon; a pill only as wide as two icons when a second is on.
                    Row(
                        Modifier.heightIn(min = size).widthIn(min = size).padding(horizontal = if (second != null || words != null) 10.dp else 0.dp).testTag("chat-options-pill"),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    ) {
                        Icon(if (words != null) LibraryIcons.Bell else chipIcon(first.kind), null, tint = chipInk(first.kind, filled = true), modifier = Modifier.size(if (words != null) size * 0.38f else size * 0.45f))
                        if (words != null) Text(words, color = LibraryColors.Accent, style = LibraryType.Caption, maxLines = 1, modifier = Modifier.testTag("chat-options-pill-tell"))
                        if (second != null) {
                            Box(
                                Modifier.size(22.dp).background(if (second.kind == OptionChipKind.URGENT) LibraryColors.Error else LibraryColors.Raised, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(chipIcon(second.kind), null, tint = chipInk(second.kind, filled = true), modifier = Modifier.size(13.dp))
                            }
                        }
                    }
                }
            }
        }
        if (ui.view.privateOn) {
            Box(
                Modifier.align(Alignment.TopStart).offset(x = (-4).dp, y = (-4).dp).size(18.dp)
                    .background(LibraryColors.OnBackground, CircleShape)
                    .testTag("chat-options-private-on"),
                contentAlignment = Alignment.Center,
            ) { Icon(LibraryIcons.EyeOff, null, tint = LibraryColors.Background, modifier = Modifier.size(12.dp)) }
        }
        com.chencohen.ptt.ui.location.LocationPin(sharing, 18.dp, "chat-options-location", Modifier.align(Alignment.BottomStart).offset(x = (-4).dp, y = 4.dp))
        if (busy) {
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp).size(18.dp)
                    .background(if (ui.view.soundNext) LibraryColors.Accent else LibraryColors.Raised, CircleShape)
                    .border(1.dp, LibraryColors.Muted.copy(alpha = 0.5f), CircleShape)
                    .testTag(if (ui.view.soundNext) "chat-options-busy-sound" else "chat-options-busy"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (ui.view.soundNext) LibraryIcons.Bell else LibraryIcons.BellOff, null, tint = if (ui.view.soundNext) Color.White else LibraryColors.Muted, modifier = Modifier.size(12.dp))
            }
        }
    }
    if (open) OptionsDrawer(ui, reading) { open = false }
}

@Composable
private fun chipIcon(kind: OptionChipKind): ImageVector = when (kind) {
    OptionChipKind.QUIET -> LibraryIcons.Moon
    OptionChipKind.URGENT -> LibraryIcons.Bell
    OptionChipKind.SILENCE -> LibraryIcons.SpeakerOff
    OptionChipKind.WHISPER -> LibraryIcons.SpeakerLow
    OptionChipKind.TELL_ARRIVES -> LibraryIcons.Bell
    OptionChipKind.TELL_READS -> LibraryIcons.Eye
}

@Composable
private fun chipInk(kind: OptionChipKind, filled: Boolean): Color = when (kind) {
    OptionChipKind.QUIET, OptionChipKind.WHISPER, OptionChipKind.TELL_ARRIVES, OptionChipKind.TELL_READS -> LibraryColors.Accent
    OptionChipKind.URGENT -> if (filled) Color.White else LibraryColors.Error
    OptionChipKind.SILENCE -> LibraryColors.Warning
}

private fun clock(at: Long?): String = at?.let { java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(it)) }.orEmpty()


/** [chip] said in words, for TalkBack ("Quiet until 00:47", "Silenced until 00:52"). */
@Composable
private fun chipLine(chip: OptionChip, name: String): String = when (chip.kind) {
    OptionChipKind.QUIET -> when (chip.length) {
        ToneLength.NEXT -> stringResource(R.string.chat_quiet_next)
        ToneLength.UNTIL_OFF -> stringResource(R.string.chat_quiet_on)
        else -> stringResource(R.string.chat_quiet_until, clock(chip.endsAt))
    }
    OptionChipKind.URGENT -> if (chip.length == ToneLength.NEXT) stringResource(R.string.chat_urgent_next) else stringResource(R.string.chat_urgent_until, clock(chip.endsAt))
    OptionChipKind.SILENCE -> chip.endsAt?.let { stringResource(R.string.chat_silenced_until, clock(it)) } ?: stringResource(R.string.chat_silenced_on)
    OptionChipKind.WHISPER -> whisperLine(chip.length, chip.endsAt)
    OptionChipKind.TELL_ARRIVES -> stringResource(R.string.chat_tell_on_arrives)
    OptionChipKind.TELL_READS -> stringResource(R.string.chat_tell_on_reads)
}

/** "Whisper until 7:00" / "Whisper · next message" / "Whisper · until you turn it off", as Quiet's line. */
@Composable
private fun whisperLine(length: Int, endsAt: Long?): String = when (length) {
    ToneLength.NEXT -> stringResource(R.string.chat_whisper_next)
    ToneLength.UNTIL_OFF -> stringResource(R.string.chat_whisper_on)
    else -> stringResource(R.string.chat_whisper_until, clock(endsAt))
}

/**
 * The drawer from the bottom (2026-12-02, hen): full width, a handle, closed by a swipe down or a tap outside; its
 * content scrolls when tall, above the navigation bar. Two halves named by who sends, then the switches. Compact since
 * 2026-12-17 (hen: "we need to rethink about the menu and make some of the features more compact", chose "A" in project
 * files quick-menu-compact/): nothing removed or moved, a length is one pill that opens in place, sentences are a few
 * words, and the switches are one line of small buttons each, so it normally fits without scrolling.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun OptionsDrawer(ui: ChatOptionsUi, reading: LayoutDirection, close: () -> Unit) {
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = close,
        // Open in full, no half step: hidden or expanded only.
        sheetState = androidx.compose.material3.rememberBottomSheetState(
            androidx.compose.material3.SheetValue.Hidden,
            setOf(androidx.compose.material3.SheetValue.Hidden, androidx.compose.material3.SheetValue.Expanded),
        ),
        containerColor = LibraryColors.Raised,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides reading) {
            Column(
                Modifier.fillMaxWidth().semantics { testTagsAsResourceId = true }.testTag("chat-options-card")
                    .verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
            ) {
                // My location goes out live here (2026-12-31, hen: "move the banner to the menu"; docs/screens/location.md).
                com.chencohen.ptt.ui.location.LocationShareRow(close)
                ui.openTogether?.let { open ->
                    TogetherRow(ui.together, open = { close(); open() })
                    Divider()
                }
                MyHalf(ui)
                Divider()
                TheirHalf(ui)
                Divider()
                // The switches (2026-12-06, hen: named as the contact's page names its first two groups), each group one
                // line of small buttons since 2026-12-17.
                SeesRow(ui)
                ThisPhoneRow(ui)
                val more = stringResource(R.string.chat_option_more_about, ui.name)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("chat-options-more")
                        .clickable(role = Role.Button) { close(); ui.more() }
                        .semantics { contentDescription = more }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(more, color = LibraryColors.OnBackground, style = LibraryType.RowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Icon(LibraryIcons.ChevronRight, null, tint = LibraryColors.Muted, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** Who's with me?: the rings, who is next to me now, and the sheet on a tap. */
@Composable
private fun TogetherRow(names: List<String>, open: () -> Unit) {
    val title = stringResource(R.string.together_title)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("chat-options-together")
            .clickable(role = Role.Button, onClick = open)
            .semantics { contentDescription = title }
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp).background(LibraryColors.Inverse, CircleShape), contentAlignment = Alignment.Center) {
            com.chencohen.ptt.ui.talk.TogetherRings(24.dp, LibraryColors.OnInverse)
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, color = LibraryColors.OnBackground, style = LibraryType.RowTitle)
            Text(
                if (names.isEmpty()) stringResource(R.string.together_nobody) else stringResource(R.string.together_with, names.joinToString(", ")),
                color = LibraryColors.Muted, style = LibraryType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(LibraryIcons.ChevronRight, null, tint = LibraryColors.Muted, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun Divider() = androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 4.dp), color = LibraryColors.Muted.copy(alpha = 0.25f))

/** A half's caption: a mark before it (the "Me" chip) and the words. */
@Composable
private fun Caption(text: String, mark: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        mark()
        Text(text, color = LibraryColors.Muted, style = LibraryType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "Private until 10:40" / "Private · next message" / "Private · until you turn it off", as Quiet's line. */
@Composable
private fun privateLine(length: Int, endsAt: Long?): String = when (length) {
    ToneLength.NEXT -> stringResource(R.string.chat_private_next)
    ToneLength.UNTIL_OFF -> stringResource(R.string.chat_private_on)
    else -> stringResource(R.string.chat_private_until, clock(endsAt))
}

/** Which of my half's folded pills is open in place of its line (a length or Whisper's level). */
private enum class Unfold { LENGTH, LEVEL }

/**
 * "When I send to <name>": Normal / Whisper (the speaker with one wave) / Quiet (the moon) and, apart, Urgent (red
 * outline, the bell): one choice. The chosen one adds one line: its length as one pill with ▾ (Whisper: its level
 * first, and what they hear), which opens the lengths in place of that line; choosing one folds it again (2026-12-17,
 * hen chose "A" in quick-menu-compact/). Private (2026-12-22, hen: "in menu, like silent and urgent") is a switch of
 * its own at the row's end: any of them can be private too. Then the busy note and "Tell me when".
 */
@Composable
private fun MyHalf(ui: ChatOptionsUi) {
    val view = ui.view
    Caption(stringResource(R.string.chat_options_to, ui.name)) {
        Text(
            stringResource(R.string.chat_options_me), color = LibraryColors.Accent, style = LibraryType.Caption,
            modifier = Modifier.background(LibraryColors.Accent.copy(alpha = 0.16f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.weight(1f).background(LibraryColors.Background, RoundedCornerShape(50)).padding(3.dp)) {
            Segment(stringResource(R.string.chat_tone_normal), null, view.tone == Tone.NORMAL, LibraryColors.Muted.copy(alpha = 0.3f), LibraryColors.OnBackground, "chat-options-tone-normal", Modifier.weight(1f)) {
                ui.set(ChatOption.QUIET, false)
            }
            Segment(stringResource(R.string.chat_tone_whisper), LibraryIcons.SpeakerLow, view.whisper, LibraryColors.Accent, Color.White, "chat-options-tone-whisper", Modifier.weight(1f)) {
                // The chosen one tapped again: back to Normal.
                ui.set(ChatOption.WHISPER, !view.whisper)
            }
            Segment(stringResource(R.string.chat_tone_quiet), LibraryIcons.Moon, view.quiet, LibraryColors.Accent, Color.White, "chat-options-tone-quiet", Modifier.weight(1f)) {
                // The chosen one tapped again: back to Normal.
                ui.set(ChatOption.QUIET, !view.quiet)
            }
        }
        UrgentButton(view.urgent, view.urgentAllowed || view.urgent) { ui.set(ChatOption.URGENT, !view.urgent) }
        PrivateButton(view.privateOn) { ui.set(ChatOption.PRIVATE, !view.privateOn) }
    }
    Column(Modifier.fillMaxWidth().animateContentSize(tween(220))) {
        if (!view.urgentAllowed && !view.urgent) {
            Line(com.chencohen.ptt.genderedString(R.string.chat_urgent_not_allowed, ui.user, ui.name), LibraryColors.Muted)
        }
        if (view.tone != Tone.NORMAL) {
            var unfolded by remember(view.tone) { mutableStateOf<Unfold?>(null) }
            val color = if (view.urgent) LibraryColors.Error else LibraryColors.Accent
            when (unfolded) {
                Unfold.LENGTH -> Lengths {
                    for (length in ChatTones.lengths(view.tone)) {
                        val (title, tag) = when (length) {
                            ToneLength.NEXT -> R.string.chat_tone_next to "chat-options-len-next"
                            ToneLength.HOUR -> R.string.chat_tone_hour to "chat-options-len-hour"
                            ToneLength.EIGHT_HOURS -> R.string.chat_length_8h to "chat-options-len-8h"
                            ToneLength.UNTIL_SEVEN -> R.string.chat_tone_until_seven to "chat-options-len-7"
                            else -> R.string.chat_tone_until_off to "chat-options-len-off"
                        }
                        Pill(stringResource(title), length == view.length, color, tag) {
                            ui.setLength(length)
                            unfolded = null
                        }
                    }
                }
                Unfold.LEVEL -> Lengths {
                    for (l in com.chencohen.ptt.messaging.Whisper.LEVELS) {
                        LevelChip(l, l == view.whisperLevel, stringResource(R.string.chat_whisper_level_description, l, ui.name), "chat-options-whisper-$l") {
                            ui.setWhisperLevel(l)
                            unfolded = null
                        }
                    }
                }
                null -> Lengths {
                    if (view.whisper) {
                        val level = stringResource(R.string.battery_percent, view.whisperLevel)
                        FoldedPill(level, LibraryIcons.SpeakerLow, color, "chat-options-whisper-level", stringResource(R.string.chat_whisper_level_change, view.whisperLevel)) { unfolded = Unfold.LEVEL }
                    }
                    val length = toneLengthText(view.length, view.endsAt)
                    val icon = when {
                        view.quiet -> LibraryIcons.Moon
                        view.urgent -> LibraryIcons.Bell
                        else -> null
                    }
                    // The pill's words are the old "Quiet until 00:47" line's; TalkBack says the whole line.
                    val said = when {
                        view.urgent -> if (view.length != ToneLength.NEXT && view.endsAt != null) stringResource(R.string.chat_urgent_until, clock(view.endsAt)) else stringResource(R.string.chat_urgent_next)
                        view.whisper -> whisperLine(view.length, view.endsAt)
                        else -> when (view.length) {
                            ToneLength.NEXT -> stringResource(R.string.chat_quiet_next)
                            ToneLength.UNTIL_OFF -> stringResource(R.string.chat_quiet_on)
                            else -> stringResource(R.string.chat_quiet_until, clock(view.endsAt))
                        }
                    }
                    FoldedPill(length, icon, color, "chat-options-len", stringResource(R.string.chat_length_change, said)) { unfolded = Unfold.LENGTH }
                    if (view.whisper) WhisperHears(ui)
                }
            }
            // Urgent keeps its one line (2026-12-17, hen: the mock's "Urgent's warning").
            if (view.urgent) Line(stringResource(R.string.chat_urgent_rings, ui.name), LibraryColors.Error)
        }
        if (view.privateOn) PrivateLine(ui)
        if (view.quietUntil != null) BusyNote(ui)
        TellRow(ui)
    }
}

/** Private's line while it is on: how long, as one pill that opens in place, and what it covers. */
@Composable
private fun PrivateLine(ui: ChatOptionsUi) {
    val view = ui.view
    var unfolded by remember { mutableStateOf(false) }
    Lengths {
        if (unfolded) {
            for (length in PrivateMessages.lengths) {
                val (title, tag) = when (length) {
                    ToneLength.NEXT -> R.string.chat_tone_next to "chat-options-private-next"
                    ToneLength.HOUR -> R.string.chat_tone_hour to "chat-options-private-hour"
                    else -> R.string.chat_tone_until_off to "chat-options-private-off"
                }
                Pill(stringResource(title), length == view.privateLength, LibraryColors.OnBackground, tag, ink = LibraryColors.Background) {
                    ui.setPrivateLength(length)
                    unfolded = false
                }
            }
        } else {
            FoldedPill(
                toneLengthText(view.privateLength, view.privateEndsAt), LibraryIcons.EyeOff, LibraryColors.Muted, "chat-options-private-len",
                stringResource(R.string.chat_length_change, privateLine(view.privateLength, view.privateEndsAt)),
            ) { unfolded = true }
        }
    }
    Line(stringResource(R.string.chat_private_hint), LibraryColors.Muted)
}

/** A tone's length as its folded pill says it: Next message, Until I turn it off, or until when ("Until 7:00"). */
@Composable
private fun toneLengthText(length: Int, endsAt: Long?): String = when {
    length == ToneLength.NEXT -> stringResource(R.string.chat_tone_next)
    length == ToneLength.UNTIL_OFF -> stringResource(R.string.chat_tone_until_off)
    endsAt != null -> stringResource(R.string.chat_until_time, clock(endsAt))
    length == ToneLength.UNTIL_SEVEN -> stringResource(R.string.chat_tone_until_seven)
    length == ToneLength.EIGHT_HOURS -> stringResource(R.string.chat_length_8h)
    else -> stringResource(R.string.chat_tone_hour)
}

/**
 * Whisper's short line beside its pills (2026-12-17, the compact drawer): "Dana hears you at 20%" (the lower of their
 * volume and my level, Whisper.heardAt, when their volume is known), else "Dana hears you at up to 20%"; a group:
 * "Everyone hears you at up to 20%". TalkBack adds that texts ring as usual.
 */
@Composable
private fun WhisperHears(ui: ChatOptionsUi) {
    val level = ui.view.whisperLevel
    val theirs = ui.theirVolume
    val line = when {
        ui.user == null -> stringResource(R.string.chat_whisper_hears_group, level)
        com.chencohen.ptt.messaging.Whisper.line(theirs) == com.chencohen.ptt.messaging.Whisper.Line.KNOWN ->
            com.chencohen.ptt.genderedString(R.string.chat_whisper_hears, ui.user, ui.name, com.chencohen.ptt.messaging.Whisper.heardAt(level, theirs))
        else -> com.chencohen.ptt.genderedString(R.string.chat_whisper_hears_up_to, ui.user, ui.name, level)
    }
    val voiceOnly = stringResource(R.string.chat_whisper_voice_only)
    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
        Text(
            line, color = LibraryColors.Accent, style = LibraryType.Caption,
            modifier = Modifier.testTag("chat-options-whisper-line").semantics { contentDescription = "$line. $voiceOnly" },
        )
    }
}

/**
 * At Normal, while the chat is busy (2026-12-16, hen chose C in project files silent-repeat/; ChatBeeps): until when
 * what I send arrives without sound on their phones, and "Sound next", which makes the next one beep; one line since
 * 2026-12-17 ("No sound until 14:36"; TalkBack says the whole sentence).
 */
@Composable
private fun BusyNote(ui: ChatOptionsUi) {
    val view = ui.view
    val short = if (view.soundNext) stringResource(R.string.chat_busy_badge_sound) else stringResource(R.string.chat_busy_short, clock(view.quietUntil))
    val whole = if (view.soundNext) stringResource(R.string.chat_busy_sound_next) else stringResource(R.string.chat_busy_until, clock(view.quietUntil))
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).heightIn(min = 48.dp).testTag("chat-options-busy-note"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(LibraryIcons.BellOff, null, tint = LibraryColors.Muted, modifier = Modifier.size(16.dp))
        Text(
            short, color = LibraryColors.Muted, style = LibraryType.Caption, maxLines = 2,
            modifier = Modifier.weight(1f, fill = false).semantics { contentDescription = whole },
        )
        ChipButton(
            stringResource(R.string.chat_busy_sound_short), LibraryIcons.Bell, view.soundNext, LibraryColors.Accent, "chat-options-sound-next",
            description = stringResource(R.string.chat_busy_sound_pill),
        ) { ui.setSoundNext(!view.soundNext) }
    }
}

/**
 * "Tell me when" (2026-12-17, hen: "maybe add the features in the quick menu"; mock notify-read/, "A"): It arrives and
 * Dana reads, each a one-time ask kept on this phone (TellWhen); teal while on, a tap on a lit one cancels it.
 */
@Composable
private fun TellRow(ui: ChatOptionsUi) {
    val view = ui.view
    Lengths {
        RowLabel(stringResource(R.string.chat_tell_label))
        ChipButton(stringResource(R.string.chat_tell_arrives), LibraryIcons.Download, view.tellArrives, LibraryColors.Accent, "chat-options-tell-arrives") {
            ui.setTell(TellKind.ARRIVES, !view.tellArrives)
        }
        val reads = if (ui.user == null) stringResource(R.string.chat_tell_reads_group) else com.chencohen.ptt.genderedString(R.string.chat_tell_reads, ui.user, ui.name)
        ChipButton(reads, LibraryIcons.Eye, view.tellReads, LibraryColors.Accent, "chat-options-tell-reads") {
            ui.setTell(TellKind.READS, !view.tellReads)
        }
    }
}

/** One of Whisper's levels: "20%", filled teal when chosen; TalkBack says "20% of Sharon's phone". */
@Composable
private fun LevelChip(level: Int, on: Boolean, description: String, tag: String, pick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        Text(
            stringResource(R.string.battery_percent, level),
            color = if (on) Color.White else LibraryColors.OnBackground, style = LibraryType.Caption, maxLines = 1,
            modifier = Modifier.background(if (on) LibraryColors.Accent else LibraryColors.Background, RoundedCornerShape(50))
                .clip(RoundedCornerShape(50))
                .testTag(tag)
                .clickable(role = Role.RadioButton, onClick = pick)
                .semantics {
                    contentDescription = description
                    selected = on
                }
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

/**
 * "When <name> sends to me", one line since 2026-12-17: "Silence" with their face, and Voice and Messages as two
 * amber-when-on pills (the rules are ChatSilences'). While either is on, one more line: the length as one folded pill
 * and "Dana sees it" (the chat's Tell them when I mute them), then that urgent from them is still heard.
 */
@Composable
private fun TheirHalf(ui: ChatOptionsUi) {
    val view = ui.view
    val from = com.chencohen.ptt.genderedString(R.string.chat_options_from, ui.user, ui.name)
    Lengths {
        Box(Modifier.heightIn(min = 48.dp).semantics(mergeDescendants = true) { heading(); contentDescription = from }, contentAlignment = Alignment.CenterStart) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ui.face(20.dp)
                Text(stringResource(R.string.chat_silence_label), color = LibraryColors.Muted, style = LibraryType.Caption, maxLines = 1)
            }
        }
        val voice = stringResource(R.string.chat_silence_voice)
        val messages = stringResource(R.string.chat_silence_messages)
        ChipButton(
            voice, LibraryIcons.SpeakerOff, view.voiceSilenced, LibraryColors.Warning, "chat-options-silence-voice", solid = false,
            description = "$voice, ${stringResource(R.string.chat_silence_voice_hint)}",
        ) { ui.setSilence(!view.voiceSilenced, view.messagesSilenced, view.silenceLength) }
        ChipButton(
            messages, LibraryIcons.Chat, view.messagesSilenced, LibraryColors.Warning, "chat-options-silence-messages", solid = false,
            description = "$messages, ${stringResource(R.string.chat_silence_messages_hint)}",
        ) { ui.setSilence(view.voiceSilenced, !view.messagesSilenced, view.silenceLength) }
    }
    Column(Modifier.fillMaxWidth().animateContentSize(tween(220))) {
        if (view.voiceSilenced || view.messagesSilenced) {
            var unfolded by remember { mutableStateOf(false) }
            if (unfolded) {
                Lengths {
                    for (length in ChatSilences.lengths) {
                        val (title, tag) = when (length) {
                            SilenceLength.FIVE_MIN -> R.string.chat_silence_5min to "chat-options-silence-len-5min"
                            SilenceLength.HOUR -> R.string.chat_silence_hour to "chat-options-silence-len-hour"
                            SilenceLength.EIGHT_HOURS -> R.string.chat_length_8h to "chat-options-silence-len-8h"
                            else -> R.string.chat_tone_until_off to "chat-options-silence-len-off"
                        }
                        Pill(stringResource(title), length == view.silenceLength, LibraryColors.Warning, tag) {
                            ui.setSilence(view.voiceSilenced, view.messagesSilenced, length)
                            unfolded = false
                        }
                    }
                }
            } else {
                Lengths {
                    // Until when, on the pill itself (2026-12-17; "Silenced until 00:52" for TalkBack).
                    val ends = view.chips.firstOrNull { it.kind == OptionChipKind.SILENCE }?.endsAt
                    val title = if (ends != null) stringResource(R.string.chat_until_time, clock(ends)) else stringResource(R.string.chat_tone_until_off)
                    val said = if (ends != null) stringResource(R.string.chat_silenced_until, clock(ends)) else stringResource(R.string.chat_silenced_on)
                    FoldedPill(title, null, LibraryColors.Warning, "chat-options-silence-len", stringResource(R.string.chat_length_change, said)) { unfolded = true }
                    // The old "Dana will see I silenced" switch, as a pill (the same option).
                    ChipButton(
                        stringResource(R.string.chat_silence_sees, ui.name), LibraryIcons.Eye, view.tellMuted, LibraryColors.Accent, "chat-options-tell",
                        description = stringResource(R.string.chat_silence_tell, ui.name),
                    ) { ui.set(ChatOption.TELL_MUTED, !view.tellMuted) }
                }
            }
            Line(stringResource(R.string.chat_silence_urgent_heard, ui.name), LibraryColors.Muted)
        }
    }
}

/**
 * "Dana sees" (2026-12-17, the compact drawer): one line of small icon buttons, filled teal when on: the pencil for
 * Live typing, the eye for That I've read, the bubble for My pushes as text, and in one-to-one chats the house for When
 * I'm home and the car for When I'm driving. Each says its full name to TalkBack, and on a tap the line under them says
 * it and whether it is on now for a few seconds, so a wordless icon is never a mystery.
 */
@Composable
private fun SeesRow(ui: ChatOptionsUi) {
    val view = ui.view
    // The switch last tapped and whether it is on now, said under the row for a few seconds.
    var said by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    LaunchedEffect(said) {
        if (said != null) {
            kotlinx.coroutines.delay(2_500)
            said = null
        }
    }
    fun tell(name: String, now: Boolean) {
        said = name to now
    }
    Column(Modifier.fillMaxWidth().animateContentSize(tween(220))) {
        Lengths {
            RowLabel(stringResource(R.string.chat_sees_label, ui.name))
            val typing = stringResource(R.string.chat_option_live_typing)
            IconToggle(LibraryIcons.Edit, typing, view.liveTyping, "chat-options-live-typing") {
                ui.set(ChatOption.LIVE_TYPING, !view.liveTyping)
                tell(typing, !view.liveTyping)
            }
            val read = stringResource(R.string.chat_option_show_read)
            IconToggle(LibraryIcons.Eye, read, view.showRead, "chat-options-show-read") {
                ui.set(ChatOption.SHOW_READ, !view.showRead)
                tell(read, !view.showRead)
            }
            // My pushes as text (2026-12-10, hen: on the sender, on by default), as the chat's page has it.
            val words = stringResource(R.string.contact_push_words_title)
            IconToggle(LibraryIcons.Chat, words, view.pushWords, "chat-options-push-words") {
                ui.set(ChatOption.PUSH_WORDS, !view.pushWords)
                tell(words, !view.pushWords)
            }
            // Share my status with them (2026-12-05, hen): the same two switches as their page. One-to-one chats only.
            if (ui.user != null) {
                val home = stringResource(R.string.chat_option_home)
                IconToggle(LibraryIcons.Home, home, view.shareHome, "chat-options-share-home") {
                    ui.set(ChatOption.SHARE_HOME, !view.shareHome)
                    tell(home, !view.shareHome)
                }
                val driving = stringResource(R.string.chat_option_driving)
                IconToggle(LibraryIcons.Car, driving, view.shareDriving, "chat-options-share-driving") {
                    ui.set(ChatOption.SHARE_DRIVING, !view.shareDriving)
                    tell(driving, !view.shareDriving)
                }
            }
        }
        said?.let { (name, now) ->
            Text(
                stringResource(if (now) R.string.chat_switch_on else R.string.chat_switch_off, name), color = LibraryColors.Muted, style = LibraryType.Caption,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 4.dp).testTag("chat-options-sees-said"),
            )
        }
    }
}

/**
 * "This phone" (2026-12-17, the compact drawer): Talk button (Show talk button) and Floating (Floating chat), each one
 * pill, filled while on here. Floating's pill shows what this chat does now; a tap sets the chat's own choice so that
 * it becomes the opposite (the same as Settings again: the chat's own choice goes, ChatOption.FLOATING_OWN).
 */
@Composable
private fun ThisPhoneRow(ui: ChatOptionsUi) {
    val view = ui.view
    Lengths {
        RowLabel(stringResource(R.string.chat_this_phone_label))
        ChipButton(
            stringResource(R.string.chat_option_talk_button), LibraryIcons.Talk, view.showPush, LibraryColors.Accent, "chat-options-show-push",
            description = stringResource(R.string.chat_option_show_push),
        ) { ui.set(ChatOption.SHOW_PUSH, !view.showPush) }
        val choice = when {
            !view.floatingOwn -> stringResource(if (view.floatingInSettings) R.string.chat_option_floating_settings_on else R.string.chat_option_floating_settings_off)
            else -> stringResource(if (view.floatingInSettings) R.string.chat_option_floating_off_here else R.string.chat_option_floating_on_here)
        }
        val hint = stringResource(if (view.floatingChat) R.string.chat_option_floating_on_hint else R.string.chat_option_floating_off_hint)
        ChipButton(
            stringResource(R.string.chat_option_floating_short), LibraryIcons.Stack, view.floatingChat, LibraryColors.Accent, "chat-options-floating",
            description = stringResource(R.string.chat_option_floating), state = "$choice. $hint",
        ) { ui.set(ChatOption.FLOATING_OWN, !view.floatingChat != view.floatingInSettings) }
    }
}

/** A line's label at its start ("Tell me when", "Dana sees", "This phone"), muted, as tall as the buttons beside it. */
@Composable
private fun RowLabel(text: String) {
    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
        Text(text, color = LibraryColors.Muted, style = LibraryType.Caption, maxLines = 1, modifier = Modifier.padding(end = 2.dp))
    }
}

@Composable
private fun Line(text: String, color: Color) =
    Text(text, color = color, style = LibraryType.Caption, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp))

/** One side of Normal / Quiet: the chosen one fills ([fill], [ink] on it). */
@Composable
private fun Segment(title: String, icon: ImageVector?, on: Boolean, fill: Color, ink: Color, tag: String, modifier: Modifier, pick: () -> Unit) {
    val color = if (on) ink else LibraryColors.OnBackground
    Row(
        modifier.heightIn(min = 44.dp)
            .background(if (on) fill else Color.Transparent, RoundedCornerShape(50))
            .clip(RoundedCornerShape(50))
            .testTag(tag)
            .clickable(role = Role.RadioButton, onClick = pick)
            .semantics {
                contentDescription = title
                selected = on
            },
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = color, modifier = Modifier.size(15.dp))
        Text(title, color = color, style = LibraryType.Caption, maxLines = 1, modifier = Modifier.padding(start = if (icon != null) 4.dp else 12.dp, end = if (icon != null) 0.dp else 12.dp))
    }
}

/**
 * Urgent, apart from Normal / Quiet: outlined red, filled red while on; greyed and inert where not allowed. Its bell only
 * since Private is beside it (2026-12-22, the mock): the row holds no more words.
 */
@Composable
private fun UrgentButton(on: Boolean, enabled: Boolean, toggle: () -> Unit) {
    val title = stringResource(R.string.chat_tone_urgent)
    val red = if (enabled) LibraryColors.Error else LibraryColors.Muted.copy(alpha = 0.5f)
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.heightIn(min = 50.dp)
            .background(if (on) LibraryColors.Error else Color.Transparent, shape)
            .border(1.5.dp, red, shape)
            .clip(shape)
            .testTag("chat-options-tone-urgent")
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = toggle)
            .semantics {
                contentDescription = title
                selected = on
            }
            .widthIn(min = 50.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(LibraryIcons.Bell, null, tint = if (on) Color.White else red, modifier = Modifier.size(18.dp))
    }
}

/** Private: outlined, filled in the page's own ink while on (it is neither live nor a warning: no teal, no red). */
@Composable
private fun PrivateButton(on: Boolean, toggle: () -> Unit) {
    val title = stringResource(R.string.chat_private)
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.heightIn(min = 50.dp)
            .background(if (on) LibraryColors.OnBackground else Color.Transparent, shape)
            .border(1.5.dp, if (on) LibraryColors.OnBackground else LibraryColors.Muted.copy(alpha = 0.6f), shape)
            .clip(shape)
            .testTag("chat-options-private")
            .clickable(role = Role.Switch, onClick = toggle)
            .semantics {
                contentDescription = title
                selected = on
            }
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (on) LibraryColors.Background else LibraryColors.OnBackground
        Icon(LibraryIcons.EyeOff, null, tint = ink, modifier = Modifier.size(15.dp))
        Text(title, color = ink, style = LibraryType.Caption, maxLines = 1)
    }
}

/**
 * A line of pills: they wrap onto a second line where the drawer is too narrow (Until I turn it off is long, in Hebrew
 * too) rather than being cut. Each item is at least 48 dp tall, so they line up.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Lengths(pills: @Composable () -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 0.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) { pills() }
}

/** A duration pill: [color] fills the chosen one. */
@Composable
private fun Pill(title: String, on: Boolean, color: Color, tag: String, ink: Color = Color.White, pick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        Text(
            title,
            color = if (on) ink else LibraryColors.OnBackground, style = LibraryType.Caption, maxLines = 1,
            modifier = Modifier.background(if (on) color else LibraryColors.Background, RoundedCornerShape(50))
                .clip(RoundedCornerShape(50))
                .testTag(tag)
                .clickable(role = Role.RadioButton, onClick = pick)
                .semantics {
                    contentDescription = title
                    selected = on
                }
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

/**
 * A folded choice (2026-12-17, the compact drawer): what is chosen, with ▾, outlined in its colour (teal, red for
 * Urgent, amber for the silence); a tap opens the choices in place of its line. The touch target is 48 dp tall.
 */
@Composable
private fun FoldedPill(title: String, icon: ImageVector?, color: Color, tag: String, description: String, open: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.heightIn(min = 48.dp).clip(shape).testTag(tag)
            .clickable(role = Role.Button, onClick = open)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.background(color.copy(alpha = 0.16f), shape).border(1.dp, color, shape).padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) Icon(icon, null, tint = color, modifier = Modifier.size(14.dp))
            Text(title, color = LibraryColors.OnBackground, style = LibraryType.Caption, maxLines = 1)
            Icon(LibraryIcons.ChevronDown, null, tint = color, modifier = Modifier.size(12.dp))
        }
    }
}

/**
 * A small switch as a pill (2026-12-17, the compact drawer): its icon and words; on, filled in [color] with white
 * ([solid]), or tinted and outlined in it (the silence's amber). Its touch target is 48 dp tall; [description] is
 * what TalkBack says (the full name), [state] what it adds.
 */
@Composable
private fun ChipButton(
    title: String,
    icon: ImageVector?,
    on: Boolean,
    color: Color,
    tag: String,
    solid: Boolean = true,
    description: String = title,
    state: String? = null,
    toggle: () -> Unit,
) {
    val shape = RoundedCornerShape(50)
    val fill = when {
        !on -> LibraryColors.Background
        solid -> color
        else -> color.copy(alpha = 0.18f)
    }
    val ink = if (on && solid) Color.White else LibraryColors.OnBackground
    val iconInk = when {
        on && solid -> Color.White
        on -> color
        else -> LibraryColors.Muted
    }
    Box(
        Modifier.heightIn(min = 48.dp).clip(shape).testTag(tag)
            .clickable(role = Role.Switch, onClick = toggle)
            .semantics {
                contentDescription = description
                selected = on
                if (state != null) stateDescription = state
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.background(fill, shape).border(1.dp, if (on) color else LibraryColors.Muted.copy(alpha = 0.35f), shape)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) Icon(icon, null, tint = iconInk, modifier = Modifier.size(14.dp))
            Text(title, color = ink, style = LibraryType.Caption, maxLines = 1)
        }
    }
}

/** An icon-only switch ("Dana sees"): filled teal with a white icon while on; [name] is its words for TalkBack. */
@Composable
private fun IconToggle(icon: ImageVector, name: String, on: Boolean, tag: String, toggle: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.size(width = 48.dp, height = 48.dp).clip(shape).testTag(tag)
            .clickable(role = Role.Switch, onClick = toggle)
            .semantics {
                contentDescription = name
                selected = on
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(width = 42.dp, height = 30.dp)
                .background(if (on) LibraryColors.Accent else LibraryColors.Background, shape)
                .border(1.dp, if (on) LibraryColors.Accent else LibraryColors.Muted.copy(alpha = 0.35f), shape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = if (on) Color.White else LibraryColors.Muted, modifier = Modifier.size(16.dp))
        }
    }
}

/**
 * "Tell me" under my last message (2026-12-17, hen chose mock notify-read/'s "A" with only B's chip): while it hasn't
 * reached their phone a minute after I sent it, a small chip offers to tell me when it does; a tap turns on It arrives
 * for the chat and the chip turns teal, "I'll tell you when it arrives", until it arrives; a tap again cancels. When it
 * shows is TellWhen.chip; the minute is looked at again by the clock.
 */
@Composable
internal fun TellMeChip(last: com.chencohen.ptt.messaging.TextMessage, reach: com.chencohen.ptt.messaging.ReadMarks.Reach?, ui: ChatOptionsUi) {
    var now by remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    val asked = ui.view.tellArrives
    val changes = com.chencohen.ptt.messaging.TellWhen.chipChangesAt(last, reach, asked, now)
    LaunchedEffect(changes) {
        if (changes != null) {
            kotlinx.coroutines.delay((changes - System.currentTimeMillis()).coerceAtLeast(0) + 200)
            now = System.currentTimeMillis()
        }
    }
    val chip = com.chencohen.ptt.messaging.TellWhen.chip(last, reach, asked, now)
    if (chip == com.chencohen.ptt.messaging.TellChip.NONE) return
    val on = chip == com.chencohen.ptt.messaging.TellChip.ON
    val title = stringResource(if (on) R.string.chat_tell_on_arrives else R.string.chat_tell_me)
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.heightIn(min = 26.dp)
            .background(if (on) LibraryColors.Accent.copy(alpha = 0.16f) else LibraryColors.Raised, shape)
            .border(1.dp, if (on) LibraryColors.Accent else LibraryColors.Muted.copy(alpha = 0.45f), shape)
            .clip(shape)
            .testTag(if (on) "chat-tell-me-on" else "chat-tell-me")
            .clickable(role = Role.Switch) { ui.setTell(TellKind.ARRIVES, !on) }
            .semantics {
                contentDescription = title
                selected = on
            }
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(LibraryIcons.Bell, null, tint = if (on) LibraryColors.Accent else LibraryColors.Muted, modifier = Modifier.size(12.dp))
        Text(title, color = if (on) LibraryColors.Accent else LibraryColors.Muted, style = LibraryType.Tiny, maxLines = 1)
    }
}

/**
 * The small badge on Send's arrow and on Push: the moon on teal while quiet, the bell (red on white) while urgent, the
 * speaker with one wave on teal while whispering (Push only: texts go out as Normal, ChatTones.forText).
 */
@Composable
internal fun ToneBadge(tone: Int, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    if (tone == Tone.NORMAL) return
    val urgent = tone == Tone.URGENT
    val whisper = tone == Tone.WHISPER
    val description = if (whisper) stringResource(R.string.chat_badge_whisper) else ""
    Box(
        modifier.size(size).background(if (urgent) Color.White else LibraryColors.Accent, CircleShape)
            .then(if (urgent) Modifier.border(1.dp, LibraryColors.Error, CircleShape) else Modifier)
            .testTag(if (urgent) "chat-badge-urgent" else if (whisper) "chat-badge-whisper" else "chat-badge-quiet")
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (urgent) LibraryIcons.Bell else if (whisper) LibraryIcons.SpeakerLow else LibraryIcons.Moon, null, tint = if (urgent) LibraryColors.Error else Color.White, modifier = Modifier.size(size * 0.65f))
    }
}
