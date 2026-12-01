package com.chencohen.ptt.ui.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.ChatOption
import com.chencohen.ptt.messaging.ChatOptionsView
import com.chencohen.ptt.messaging.ChatTones
import com.chencohen.ptt.messaging.Tone
import com.chencohen.ptt.messaging.ToneLength
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryShapes
import com.chencohen.ptt.ui.style.LibraryType

/**
 * This chat's options (2026-12-01, hen: "a smart options button", docs/screens/conversation.md): what its button and
 * card show and do. Provided by the chat's route; null where there is no such button (the floating chat, the Talk tab).
 */
internal class ChatOptionsUi(
    val view: ChatOptionsView,
    val set: (ChatOption, Boolean) -> Unit,
    val setLength: (Int) -> Unit,
    /** The "More…" row: the contact's or group's page, with mute, colour, direction and search. */
    val more: () -> Unit,
)

internal val LocalChatOptions = androidx.compose.runtime.staticCompositionLocalOf<ChatOptionsUi?> { null }

/** The options button: ⚙ at rest, ⚙ with a dot when another switch differs, the crossed bell while quiet, the red bell while urgent. */
@Composable
internal fun OptionsButton(size: Dp, ui: ChatOptionsUi, reading: LayoutDirection) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.chat_options)
    val look = ui.view.look
    val urgent = look == ChatTones.Look.BELL
    val quiet = look == ChatTones.Look.QUIET
    Box {
        Box(
            Modifier.size(size)
                .shadow(6.dp, CircleShape)
                .background(if (urgent) LibraryColors.Error else if (quiet) LibraryColors.Accent.copy(alpha = 0.16f) else LibraryColors.Raised, CircleShape)
                .then(if (quiet) Modifier.border(1.5.dp, LibraryColors.Accent, CircleShape) else Modifier)
                .testTag("chat-options")
                .clickable(role = Role.Button, onClickLabel = label) { open = true }
                .semantics {
                    contentDescription = label
                    stateDescription = look.name.lowercase()
                },
            contentAlignment = Alignment.Center,
        ) {
            val icon = when {
                urgent -> LibraryIcons.Bell
                quiet -> LibraryIcons.BellOff
                else -> LibraryIcons.Settings
            }
            Icon(icon, null, tint = if (urgent) Color.White else if (quiet) LibraryColors.Accent else LibraryColors.OnBackground, modifier = Modifier.size(size * 0.45f))
            // A small dot: a switch here isn't what a new chat has, or quiet is on.
            if (look == ChatTones.Look.DOT || quiet) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = (-size * 0.12f), y = size * 0.12f).size(10.dp)
                        .background(LibraryColors.Accent, CircleShape).border(1.5.dp, LibraryColors.Raised, CircleShape),
                )
            }
        }
        if (open) OptionsCard(ui, reading) { open = false }
    }
}

/** The card, above the button: tapping outside closes it. */
@Composable
private fun OptionsCard(ui: ChatOptionsUi, reading: LayoutDirection, close: () -> Unit) {
    val view = ui.view
    val above = remember {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset =
                IntOffset(
                    x = anchorBounds.left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
                    y = (anchorBounds.top - popupContentSize.height - 8).coerceAtLeast(0),
                )
        }
    }
    Popup(popupPositionProvider = above, onDismissRequest = close, properties = PopupProperties(focusable = true)) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides reading) {
            Column(
                Modifier.width(300.dp).shadow(12.dp, LibraryShapes.Card).background(LibraryColors.Raised, LibraryShapes.Card)
                    .testTag("chat-options-card").padding(vertical = 8.dp),
            ) {
                // Design A (2026-12-01, hen picked it from the mocks): one three-way choice on top, how my messages arrive.
                Text(stringResource(R.string.chat_options_how), color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                ToneChoice(view.tone) { tone ->
                    when (tone) {
                        Tone.QUIET -> ui.set(ChatOption.QUIET, true)
                        Tone.URGENT -> ui.set(ChatOption.URGENT, true)
                        else -> ui.set(ChatOption.QUIET, false)
                    }
                }
                // The duration pills sit right under it, only for Quiet or Urgent; opening and closing are one move.
                androidx.compose.animation.AnimatedVisibility(view.tone != Tone.NORMAL) { Lengths(view.length, ui.setLength) }
                androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp), color = LibraryColors.Muted.copy(alpha = 0.25f))
                OptionRow(R.string.chat_option_live_typing, view.liveTyping, "chat-options-live-typing") { ui.set(ChatOption.LIVE_TYPING, it) }
                OptionRow(R.string.chat_option_show_read, view.showRead, "chat-options-show-read") { ui.set(ChatOption.SHOW_READ, it) }
                Row(
                    Modifier.fillMaxWidth().testTag("chat-options-more").clickable(role = Role.Button) { close(); ui.more() }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.chat_option_more), color = LibraryColors.OnBackground, style = LibraryType.RowTitle, modifier = Modifier.weight(1f))
                    Icon(LibraryIcons.ChevronRight, null, tint = LibraryColors.Muted, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** The duration pills of Send quietly or Send urgent. */
@Composable
private fun Lengths(current: Int, pick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Length(R.string.chat_tone_next, ToneLength.NEXT, current, "chat-options-len-next", pick)
        Length(R.string.chat_tone_hour, ToneLength.HOUR, current, "chat-options-len-hour", pick)
        Length(R.string.chat_tone_until_off, ToneLength.UNTIL_OFF, current, "chat-options-len-off", pick)
    }
}

/** Normal / 🔕 Quiet / 🔔 Urgent: the chosen one fills (neutral, teal, red). */
@Composable
private fun ToneChoice(tone: Int, pick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ToneSegment(R.string.chat_tone_normal, Tone.NORMAL, tone, "chat-options-tone-normal", null, Modifier.weight(1f), pick)
        ToneSegment(R.string.chat_tone_quiet, Tone.QUIET, tone, "chat-options-tone-quiet", LibraryIcons.BellOff, Modifier.weight(1f), pick)
        ToneSegment(R.string.chat_tone_urgent, Tone.URGENT, tone, "chat-options-tone-urgent", LibraryIcons.Bell, Modifier.weight(1f), pick)
    }
}

@Composable
private fun ToneSegment(title: Int, value: Int, current: Int, tag: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, modifier: Modifier, pick: (Int) -> Unit) {
    val on = value == current
    val fill = if (!on) LibraryColors.Background else when (value) {
        Tone.QUIET -> LibraryColors.Accent
        Tone.URGENT -> LibraryColors.Error
        else -> LibraryColors.Muted.copy(alpha = 0.3f)
    }
    val ink = if (on && value != Tone.NORMAL) Color.White else LibraryColors.OnBackground
    Row(
        modifier.testTag(tag)
            .background(fill, RoundedCornerShape(50))
            .clickable(role = Role.RadioButton) { pick(value) }
            .semantics { selected = on }
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = ink, modifier = Modifier.size(14.dp).padding(end = 0.dp))
        Text(stringResource(title), color = ink, style = LibraryType.Caption, modifier = Modifier.padding(start = if (icon != null) 4.dp else 0.dp))
    }
}

@Composable
private fun OptionRow(title: Int, on: Boolean, tag: String, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Switch) { change(!on) }.padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(title), color = LibraryColors.OnBackground, style = LibraryType.RowTitle, modifier = Modifier.weight(1f))
        Switch(
            checked = on, onCheckedChange = change,
            colors = SwitchDefaults.colors(checkedTrackColor = LibraryColors.Accent),
            modifier = Modifier.testTag(tag).semantics { selected = on },
        )
    }
}

@Composable
private fun Length(title: Int, length: Int, now: Int, tag: String, pick: (Int) -> Unit) {
    val on = length == now
    Text(
        stringResource(title),
        color = if (on) Color.White else LibraryColors.OnBackground, style = LibraryType.Caption,
        modifier = Modifier.testTag(tag)
            .background(if (on) LibraryColors.Accent else LibraryColors.Background, RoundedCornerShape(50))
            .clickable(role = Role.RadioButton) { pick(length) }
            .semantics { selected = on }
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

/** The small badge on Send's arrow and on Push: a crossed bell on teal while quiet, a white bell on red while urgent. */
@Composable
internal fun ToneBadge(tone: Int, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    if (tone == Tone.NORMAL) return
    val urgent = tone == Tone.URGENT
    Box(
        modifier.size(size).background(if (urgent) Color.White else LibraryColors.Accent, CircleShape)
            .then(if (urgent) Modifier.border(1.dp, LibraryColors.Error, CircleShape) else Modifier)
            .testTag(if (urgent) "chat-badge-urgent" else "chat-badge-quiet")
            .semantics { contentDescription = "" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (urgent) LibraryIcons.Bell else LibraryIcons.BellOff, null, tint = if (urgent) LibraryColors.Error else Color.White, modifier = Modifier.size(size * 0.65f))
    }
}
