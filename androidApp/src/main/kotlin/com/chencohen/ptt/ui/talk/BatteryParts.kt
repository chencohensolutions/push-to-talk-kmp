package com.chencohen.ptt.ui.talk

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.PeerBattery
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SectionTitle
import com.chencohen.ptt.ui.style.SettingsCard

// A contact's shared battery (2026-11-30, hen; docs/screens/contacts.md, "Battery"): its card on their page, their
// line in the chat's header (red at 10% or less; always, if its switch is on), and the small badge on their face in the voice pill then. Not on the
// header's face (hen: "without the small icon on the avatar in the header").

/** Each contact's shared battery when it is low now (PeerBattery.low); null when it isn't, or isn't shared. */
internal val LocalLowBattery = compositionLocalOf<(String) -> PeerBattery?> { { null } }

/** Red at 10% or less (the chat's line), the page's ink above it; green while charging. */
@Composable
private fun batteryInk(battery: PeerBattery): Color = when {
    battery.charging -> Color(0xFF2E9E5B)
    battery.percent <= com.chencohen.ptt.messaging.BatteryRules.LOW -> Color(0xFFD93025)
    else -> LibraryColors.Muted
}

/** Each contact's battery as the chat's header shows it (TalkSettings.headerBattery: always, or only while low). */
internal val LocalHeaderBattery = compositionLocalOf<(String) -> PeerBattery?> { { null } }

/**
 * A battery drawn as the system draws one: an outline, its level filled from the left, and the cap on the right; the
 * same in Hebrew (a battery doesn't turn with the writing).
 */
@Composable
internal fun BatteryGlyph(percent: Int, color: Color, width: Dp = 18.dp, modifier: Modifier = Modifier) {
    val height = width * 0.5f
    Canvas(modifier.size(width + width * 0.12f, height)) {
        val w = width.toPx()
        val h = size.height
        val line = (w / 12f).coerceAtLeast(1.dp.toPx())
        drawRoundRect(color, Offset(line / 2, line / 2), Size(w - line, h - line), CornerRadius(h * 0.22f), style = Stroke(line))
        val gap = line * 1.2f
        val inner = (w - 2 * line - 2 * gap).coerceAtLeast(0f)
        val fill = inner * (percent.coerceIn(0, 100) / 100f).coerceAtLeast(0.06f)
        drawRoundRect(color, Offset(line + gap, line + gap), Size(fill, h - 2 * (line + gap)), CornerRadius(h * 0.1f))
        drawRoundRect(color, Offset(w + line * 0.3f, h * 0.3f), Size(size.width - w - line * 0.3f, h * 0.4f), CornerRadius(line))
    }
}

/** The chat header's battery and percent: red at 10% or less, green while charging, else grey. */
@Composable
internal fun BatteryLine(battery: PeerBattery) {
    val ink = batteryInk(battery)
    Row(verticalAlignment = Alignment.CenterVertically) {
        BatteryGlyph(battery.percent, ink, 16.dp)
        Spacer(Modifier.width(5.dp))
        Text(stringResource(R.string.battery_percent, battery.percent), color = ink, style = LibraryType.Caption, maxLines = 1)
    }
}

/** The small battery on a face in the voice pill while theirs is low, in one move (scale with a fade). */
@Composable
internal fun BatteryBadge(battery: PeerBattery?, size: Dp, modifier: Modifier = Modifier) {
    AnimatedVisibility(battery != null, modifier, enter = scaleIn(tween(220)) + fadeIn(tween(220)), exit = scaleOut(tween(220)) + fadeOut(tween(220))) {
        val shape = RoundedCornerShape(size * 0.3f)
        Box(Modifier.background(LibraryColors.Background, shape).padding(horizontal = 2.dp, vertical = 2.dp), contentAlignment = Alignment.Center) {
            BatteryGlyph(battery?.percent ?: 0, Color(0xFFD93025), size)
        }
    }
}

/**
 * Their battery under their name on their page (2026-12-01, hen: "the his battery below his name, on the same chat
 * settings screen"): the drawn battery and its level, and how long ago it was told and whether it charges. Centred as
 * the lines above it; red at 10% or less, green while charging.
 */
@Composable
internal fun BatteryUnderName(battery: PeerBattery) {
    val ink = batteryInk(battery)
    val ago = android.text.format.DateUtils.getRelativeTimeSpanString(battery.at, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString()
    val state = stringResource(if (battery.charging) R.string.battery_charging else R.string.battery_not_charging)
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        BatteryGlyph(battery.percent, ink, 20.dp)
        Spacer(Modifier.width(7.dp))
        Text(stringResource(R.string.battery_level, battery.percent), color = ink, style = LibraryType.Body)
    }
    Text("$ago · $state", color = LibraryColors.Muted, style = LibraryType.Caption, textAlign = TextAlign.Center)
}

/**
 * A contact's page (2026-11-30, hen): Share my battery (off by default: only this chat gets it); Show their battery in
 * the chat header (off by default); Save their battery when it's low (on by default). Their own level is under their name ([BatteryUnderName]).
 */
@Composable
internal fun BatteryCard(user: String, talk: TalkSettings, set: (TalkSettings) -> Unit) {
    SectionTitle(stringResource(R.string.battery_title))
    SettingsCard {
        SwitchRow(stringResource(R.string.battery_share), com.chencohen.ptt.genderedString(R.string.battery_share_body, user), user in talk.batteryShare) { on ->
            set(talk.copy(batteryShare = if (on) talk.batteryShare + user else talk.batteryShare - user))
        }
        RowDivider()
        SwitchRow(com.chencohen.ptt.genderedString(R.string.battery_header, user), stringResource(R.string.battery_header_body), user in talk.batteryHeader) { on ->
            set(talk.copy(batteryHeader = if (on) talk.batteryHeader + user else talk.batteryHeader - user))
        }
        RowDivider()
        SwitchRow(com.chencohen.ptt.genderedString(R.string.battery_save, user), stringResource(R.string.battery_save_body), talk.savesBatteryOf(user)) { on ->
            set(talk.copy(saveBatteryOff = if (on) talk.saveBatteryOff - user else talk.saveBatteryOff + user))
        }
    }
}
