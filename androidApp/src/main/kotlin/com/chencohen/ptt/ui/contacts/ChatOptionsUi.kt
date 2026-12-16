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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
)

internal val LocalChatOptions = androidx.compose.runtime.staticCompositionLocalOf<ChatOptionsUi?> { null }

/**
 * The options button: round with the sliders at Normal, never a dot; while something is on it shows what is on by its
 * icon only (2026-12-02, hen: "remove the time from the menu button, only icon"; the drawer says until when): the
 * moon (teal) for Quiet, the bell (red) for Urgent, the crossed speaker (amber) for their silence. A second one rides
 * beside it as a small icon. While the chat is busy and what I send arrives without sound (2026-12-16, hen chose C in
 * project files silent-repeat/; ChatBeeps), a small crossed bell sits on its corner (a bell while Sound for the next
 * message is on).
 */
@Composable
internal fun OptionsButton(size: Dp, ui: ChatOptionsUi, reading: LayoutDirection) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.chat_options)
    val chips = ui.view.chips
    val first = chips.firstOrNull()
    val busy = ui.view.quietUntil != null
    val busyLine = if (!busy) null else if (ui.view.soundNext) stringResource(R.string.chat_busy_badge_sound) else stringResource(R.string.chat_busy_badge)
    val state = (chips.map { chipLine(it, ui.name) } + listOfNotNull(busyLine)).joinToString(", ")
    Box {
        val fill = when (first?.kind) {
            OptionChipKind.URGENT -> LibraryColors.Error
            // Solid, not see-through (2026-12-02, hen: "the shadow behind the transparent button is weird"): a see-through fill
            // shows the button's own shadow inside it, so the tint is laid over the raised colour. Whisper as Quiet (the mock).
            OptionChipKind.QUIET, OptionChipKind.WHISPER -> LibraryColors.Accent.copy(alpha = 0.16f).compositeOver(LibraryColors.Raised)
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
                        OptionChipKind.QUIET, OptionChipKind.WHISPER -> Modifier.border(1.5.dp, LibraryColors.Accent, shape)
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
                    // Round like the sliders button with one icon; a pill only as wide as two icons when a second is on.
                    Row(
                        Modifier.heightIn(min = size).widthIn(min = size).padding(horizontal = if (second != null) 10.dp else 0.dp).testTag("chat-options-pill"),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    ) {
                        Icon(chipIcon(first.kind), null, tint = chipInk(first.kind, filled = true), modifier = Modifier.size(size * 0.45f))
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
}

@Composable
private fun chipInk(kind: OptionChipKind, filled: Boolean): Color = when (kind) {
    OptionChipKind.QUIET, OptionChipKind.WHISPER -> LibraryColors.Accent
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
 * content scrolls when tall, above the navigation bar. Two halves named by who sends, then the switches.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun OptionsDrawer(ui: ChatOptionsUi, reading: LayoutDirection, close: () -> Unit) {
    val view = ui.view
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
                ui.openTogether?.let { open ->
                    TogetherRow(ui.together, open = { close(); open() })
                    Divider()
                }
                MyHalf(ui)
                Divider()
                TheirHalf(ui)
                Divider()
                // The switches under two headings (2026-12-06, hen: the settings reorganization), named as the
                // contact's page names its first two groups, so a switch is found in the same place in both.
                Heading(stringResource(R.string.chat_page_they_see, ui.name))
                OptionRow(stringResource(R.string.chat_option_live_typing), view.liveTyping, "chat-options-live-typing") { ui.set(ChatOption.LIVE_TYPING, it) }
                OptionRow(stringResource(R.string.chat_option_show_read), view.showRead, "chat-options-show-read") { ui.set(ChatOption.SHOW_READ, it) }
                // My pushes as text (2026-12-10, hen: on the sender, on by default), as the chat's page has it.
                OptionRow(stringResource(R.string.contact_push_words_title), view.pushWords, "chat-options-push-words") { ui.set(ChatOption.PUSH_WORDS, it) }
                // Share my status with them (2026-12-05, hen: "it could be disabled from quick menu in chat"): the same
                // two switches as their page. One-to-one chats only.
                if (ui.user != null) {
                    StatusOptionRow(LibraryIcons.Home, stringResource(R.string.chat_option_home), view.shareHome, "chat-options-share-home") { ui.set(ChatOption.SHARE_HOME, it) }
                    StatusOptionRow(LibraryIcons.Car, stringResource(R.string.chat_option_driving), view.shareDriving, "chat-options-share-driving") { ui.set(ChatOption.SHARE_DRIVING, it) }
                }
                Heading(stringResource(R.string.chat_page_this_phone))
                // Off: no Push under this chat (2026-12-04, hen), on by default.
                OptionRow(stringResource(R.string.chat_option_show_push), view.showPush, "chat-options-show-push") { ui.set(ChatOption.SHOW_PUSH, it) }
                FloatingChatRow(view) { ui.set(ChatOption.FLOATING_OWN, it) }
                Divider()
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

/** A heading over a group of the switches, small and muted, as a settings page's section label. */
@Composable
private fun Heading(text: String) {
    Text(
        text.uppercase(),
        color = LibraryColors.Muted,
        style = LibraryType.Caption,
        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 2.dp).semantics { heading() },
    )
}

@Composable
private fun Divider() = androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 8.dp), color = LibraryColors.Muted.copy(alpha = 0.25f))

/** A half's caption: a mark before it (the "Me" chip, or their face) and the words. */
@Composable
private fun Caption(text: String, mark: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        mark()
        Text(text, color = LibraryColors.Muted, style = LibraryType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * "When I send to <name>": Normal / Whisper (the speaker with one wave) / Quiet (the moon) and, apart, Urgent (red
 * outline, the bell): one choice; the chosen one's durations under it and what it means, all in one move. Whisper
 * (2026-12-16, hen; mock send-volume/, "A") first shows how loud on their phone: 10, 20 or 30%, and what they will hear.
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
    }
    Column(Modifier.fillMaxWidth().animateContentSize(tween(220))) {
        if (!view.urgentAllowed && !view.urgent) {
            Line(com.chencohen.ptt.genderedString(R.string.chat_urgent_not_allowed, ui.user, ui.name), LibraryColors.Muted)
        }
        if (view.whisper) WhisperLevels(ui)
        if (view.tone == Tone.QUIET || view.tone == Tone.URGENT || view.whisper) {
            Lengths {
                for (length in ChatTones.lengths(view.tone)) {
                    val (title, tag) = when (length) {
                        ToneLength.NEXT -> R.string.chat_tone_next to "chat-options-len-next"
                        ToneLength.HOUR -> R.string.chat_tone_hour to "chat-options-len-hour"
                        ToneLength.EIGHT_HOURS -> R.string.chat_length_8h to "chat-options-len-8h"
                        ToneLength.UNTIL_SEVEN -> R.string.chat_tone_until_seven to "chat-options-len-7"
                        else -> R.string.chat_tone_until_off to "chat-options-len-off"
                    }
                    Pill(stringResource(title), length == view.length, if (view.urgent) LibraryColors.Error else LibraryColors.Accent, tag) { ui.setLength(length) }
                }
            }
            if (view.urgent) {
                // Until when, here rather than on the button (2026-12-02, hen).
                if (view.length != ToneLength.NEXT && view.endsAt != null) Line(stringResource(R.string.chat_urgent_until, clock(view.endsAt)), LibraryColors.Error)
                Line(stringResource(R.string.chat_urgent_rings, ui.name), LibraryColors.Error)
            } else if (view.whisper) {
                // "Whisper until 7:00. Texts ring as usual; only your voice is softer." (the mock).
                Line(whisperLine(view.length, view.endsAt) + ". " + stringResource(R.string.chat_whisper_voice_only), LibraryColors.Muted)
            } else {
                val line = when (view.length) {
                    ToneLength.NEXT -> stringResource(R.string.chat_quiet_next)
                    ToneLength.UNTIL_OFF -> stringResource(R.string.chat_quiet_on)
                    else -> stringResource(R.string.chat_quiet_until, clock(view.endsAt))
                }
                Line(line, LibraryColors.Accent)
            }
        }
        if (view.quietUntil != null) BusyNote(ui)
    }
}

/**
 * At Normal, while the chat is busy (2026-12-16, hen chose C in project files silent-repeat/; ChatBeeps): until when
 * what I send arrives without sound on their phones, and "Sound for the next message", which makes the next one beep.
 */
@Composable
private fun BusyNote(ui: ChatOptionsUi) {
    val view = ui.view
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)
            .background(LibraryColors.Background, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("chat-options-busy-note"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(LibraryIcons.BellOff, null, tint = LibraryColors.Muted, modifier = Modifier.size(16.dp))
            Text(
                if (view.soundNext) stringResource(R.string.chat_busy_sound_next) else stringResource(R.string.chat_busy_until, clock(view.quietUntil)),
                color = LibraryColors.Muted, style = LibraryType.Caption,
            )
        }
        Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
            val title = stringResource(R.string.chat_busy_sound_pill)
            Row(
                Modifier.background(if (view.soundNext) LibraryColors.Accent else LibraryColors.Raised, RoundedCornerShape(50))
                    .border(1.dp, if (view.soundNext) LibraryColors.Accent else LibraryColors.Muted.copy(alpha = 0.4f), RoundedCornerShape(50))
                    .clip(RoundedCornerShape(50))
                    .testTag("chat-options-sound-next")
                    .clickable(role = Role.Switch) { ui.setSoundNext(!view.soundNext) }
                    .semantics { contentDescription = title; selected = view.soundNext }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(LibraryIcons.Bell, null, tint = if (view.soundNext) Color.White else LibraryColors.OnBackground, modifier = Modifier.size(14.dp))
                Text(title, color = if (view.soundNext) Color.White else LibraryColors.OnBackground, style = LibraryType.Caption, maxLines = 1)
            }
        }
    }
}

/**
 * Whisper's levels (2026-12-16, hen; mock send-volume/, "A"): "How loud on <name>'s phone", three chips (10, 20 and
 * 30%, remembered per chat), and in teal what they will hear: with their volume known, "<name>'s phone is at 40% now.
 * She will hear you at 20%." (the lower of the two, Whisper.heardAt), else "<name> will hear you at up to 20%".
 */
@Composable
private fun WhisperLevels(ui: ChatOptionsUi) {
    val level = ui.view.whisperLevel
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)
            .background(LibraryColors.Background, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(stringResource(R.string.chat_whisper_how_loud, ui.name), color = LibraryColors.Muted, style = LibraryType.Caption)
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (l in com.chencohen.ptt.messaging.Whisper.LEVELS) {
                LevelChip(l, l == level, stringResource(R.string.chat_whisper_level_description, l, ui.name), "chat-options-whisper-$l") { ui.setWhisperLevel(l) }
            }
        }
        val theirs = ui.theirVolume
        val heard = com.chencohen.ptt.messaging.Whisper.heardAt(level, theirs)
        val line = when {
            ui.user == null -> stringResource(R.string.chat_whisper_up_to_group, level)
            com.chencohen.ptt.messaging.Whisper.line(theirs) == com.chencohen.ptt.messaging.Whisper.Line.KNOWN ->
                com.chencohen.ptt.genderedString(R.string.chat_whisper_known, ui.user, ui.name, theirs ?: 0, heard)
            else -> com.chencohen.ptt.genderedString(R.string.chat_whisper_up_to, ui.user, ui.name, level)
        }
        Text(line, color = LibraryColors.Accent, style = LibraryType.Caption, modifier = Modifier.padding(top = 6.dp).testTag("chat-options-whisper-line"))
    }
}

/** One of Whisper's levels: "20%", filled teal when chosen; TalkBack says "20% of Sharon's phone". */
@Composable
private fun LevelChip(level: Int, on: Boolean, description: String, tag: String, pick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        Text(
            stringResource(R.string.battery_percent, level),
            color = if (on) Color.White else LibraryColors.OnBackground, style = LibraryType.Caption, maxLines = 1,
            modifier = Modifier.background(if (on) LibraryColors.Accent else LibraryColors.Raised, RoundedCornerShape(50))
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
 * "When <name> sends to me": two amber tiles, Voice and Messages, either or both, with one duration; the rules are
 * ChatSilences'. Then that urgent from them is still heard, and whether they see I silenced them.
 */
@Composable
private fun TheirHalf(ui: ChatOptionsUi) {
    val view = ui.view
    Caption(com.chencohen.ptt.genderedString(R.string.chat_options_from, ui.user, ui.name)) { ui.face(20.dp) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tile(stringResource(R.string.chat_silence_voice), stringResource(R.string.chat_silence_voice_hint), LibraryIcons.SpeakerOff, view.voiceSilenced, "chat-options-silence-voice", Modifier.weight(1f)) {
            ui.setSilence(!view.voiceSilenced, view.messagesSilenced, view.silenceLength)
        }
        Tile(stringResource(R.string.chat_silence_messages), stringResource(R.string.chat_silence_messages_hint), LibraryIcons.Chat, view.messagesSilenced, "chat-options-silence-messages", Modifier.weight(1f)) {
            ui.setSilence(view.voiceSilenced, !view.messagesSilenced, view.silenceLength)
        }
    }
    Column(Modifier.fillMaxWidth().animateContentSize(tween(220))) {
        if (view.voiceSilenced || view.messagesSilenced) {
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
                    }
                }
            }
            // Until when, here rather than on the button (2026-12-02, hen).
            val ends = view.chips.firstOrNull { it.kind == OptionChipKind.SILENCE }?.endsAt
            Line(if (ends != null) stringResource(R.string.chat_silenced_until, clock(ends)) else stringResource(R.string.chat_silenced_on), LibraryColors.Warning)
            Line(stringResource(R.string.chat_silence_urgent_heard, ui.name), LibraryColors.Muted)
            OptionRow(stringResource(R.string.chat_silence_tell, ui.name), view.tellMuted, "chat-options-tell") { ui.set(ChatOption.TELL_MUTED, it) }
        }
    }
}

@Composable
private fun Line(text: String, color: Color) =
    Text(text, color = color, style = LibraryType.Caption, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp))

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

/** Urgent, apart from Normal / Quiet: outlined red, filled red while on; greyed and inert where not allowed. */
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
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (on) Color.White else red
        Icon(LibraryIcons.Bell, null, tint = ink, modifier = Modifier.size(15.dp))
        Text(title, color = ink, style = LibraryType.Caption, modifier = Modifier.padding(start = 4.dp))
    }
}

/** A silence tile: amber while on; its title and what it does. */
@Composable
private fun Tile(title: String, hint: String, icon: ImageVector, on: Boolean, tag: String, modifier: Modifier, toggle: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.heightIn(min = 64.dp)
            .background(if (on) LibraryColors.Warning.copy(alpha = 0.18f) else LibraryColors.Background, shape)
            .border(1.5.dp, if (on) LibraryColors.Warning else Color.Transparent, shape)
            .clip(shape)
            .testTag(tag)
            .clickable(role = Role.Switch, onClick = toggle)
            .semantics {
                contentDescription = "$title, $hint"
                selected = on
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, null, tint = if (on) LibraryColors.Warning else LibraryColors.Muted, modifier = Modifier.size(18.dp))
            Text(title, color = LibraryColors.OnBackground, style = LibraryType.RowTitle, maxLines = 1)
        }
        Text(hint, color = LibraryColors.Muted, style = LibraryType.Caption, maxLines = 2)
    }
}

/**
 * A row of duration pills: up to four (Until I turn it off is long, in Hebrew too), so they wrap onto a second line
 * where the drawer is too narrow rather than being cut.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Lengths(pills: @Composable () -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) { pills() }
}

/** A duration pill: [color] fills the chosen one. */
@Composable
private fun Pill(title: String, on: Boolean, color: Color, tag: String, pick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        Text(
            title,
            color = if (on) Color.White else LibraryColors.OnBackground, style = LibraryType.Caption, maxLines = 1,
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

@Composable
private fun OptionRow(title: String, on: Boolean, tag: String, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Switch) { change(!on) }.padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = LibraryColors.OnBackground, style = LibraryType.RowTitle, modifier = Modifier.weight(1f))
        Switch(
            checked = on, onCheckedChange = change,
            colors = SwitchDefaults.colors(checkedTrackColor = LibraryColors.Accent),
            modifier = Modifier.testTag(tag).semantics {
                contentDescription = title
                selected = on
            },
        )
    }
}

/** A status switch: its icon (the house or the car) before its words, as the mock (2026-12-05, hen). */
@Composable
private fun StatusOptionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, on: Boolean, tag: String, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Switch) { change(!on) }.padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = LibraryColors.Muted, modifier = Modifier.padding(end = 12.dp).size(20.dp))
        Text(title, color = LibraryColors.OnBackground, style = LibraryType.RowTitle, modifier = Modifier.weight(1f))
        Switch(
            checked = on, onCheckedChange = change,
            colors = SwitchDefaults.colors(checkedTrackColor = LibraryColors.Accent),
            modifier = Modifier.testTag(tag).semantics {
                contentDescription = title
                selected = on
            },
        )
    }
}

/**
 * Floating chat (2026-12-04, hen: "the first option is the global setting, the second option is the inverse"): a plain
 * row like the switches, what it does now under its title, and two choices in one pill as Normal / Quiet: "As in
 * Settings" with what Settings says, and the opposite for this chat only. Off: messages come as notifications only.
 */
@Composable
private fun FloatingChatRow(view: ChatOptionsView, pickOwn: (Boolean) -> Unit) {
    // One line under On this phone (2026-12-06, hen: the settings reorganization's mock): the name, and the pill at the
    // end; what it does now is said to TalkBack.
    val hint = stringResource(if (view.floatingChat) R.string.chat_option_floating_on_hint else R.string.chat_option_floating_off_hint)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.chat_option_floating), color = LibraryColors.OnBackground, style = LibraryType.RowTitle,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 8.dp).semantics { stateDescription = hint },
        )
        val settings = stringResource(if (view.floatingInSettings) R.string.chat_option_floating_settings_on else R.string.chat_option_floating_settings_off)
        val own = stringResource(if (view.floatingInSettings) R.string.chat_option_floating_off_here else R.string.chat_option_floating_on_here)
        val fill = LibraryColors.Muted.copy(alpha = 0.3f)
        Row(Modifier.background(LibraryColors.Background, RoundedCornerShape(50)).padding(3.dp)) {
            Segment(settings, null, !view.floatingOwn, fill, LibraryColors.OnBackground, "chat-options-floating-settings", Modifier.padding(horizontal = 0.dp).widthIn(min = 64.dp)) { pickOwn(false) }
            Segment(own, null, view.floatingOwn, fill, LibraryColors.OnBackground, "chat-options-floating-own", Modifier.widthIn(min = 64.dp)) { pickOwn(true) }
        }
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
