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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.testTag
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

/**
 * The small battery on a face, in one move (scale with a fade): red in the voice pill while theirs is low; with [inked],
 * as the header's line inks it (grey, red at 10% or less, green while charging), on a group header's faces.
 */
@Composable
internal fun BatteryBadge(battery: PeerBattery?, size: Dp, modifier: Modifier = Modifier, inked: Boolean = false, saving: Boolean = false) {
    // The last one shown, kept while it goes.
    val last = androidx.compose.runtime.remember { arrayOf(battery) }
    if (battery != null) last[0] = battery
    // [saving]: its member saves battery (BatterySaver): a low one in amber, whether or not they share the percent.
    AnimatedVisibility(battery != null || saving, modifier, enter = scaleIn(tween(220)) + fadeIn(tween(220)), exit = scaleOut(tween(220)) + fadeOut(tween(220))) {
        val shown = last[0]
        val shape = RoundedCornerShape(size * 0.3f)
        val ink = if (saving) LibraryColors.Warning else if (inked && shown != null) batteryInk(shown) else Color(0xFFD93025)
        Box(Modifier.background(LibraryColors.Background, shape).padding(horizontal = 2.dp, vertical = 2.dp), contentAlignment = Alignment.Center) {
            BatteryGlyph(if (saving) com.chencohen.ptt.messaging.SaverRules.START else shown?.percent ?: 0, ink, size)
        }
    }
}

/**
 * A group header's faces (2026-12-06, hen: "in group, if the user share the state privately, show his state on avatar"):
 * each member's battery as they share it with me in our own chat, whatever its level, while the group's "Battery and
 * status on faces" is on (TalkSettings.groupFaces); null otherwise. The reading stays on this phone.
 */
internal val LocalFaceBattery = compositionLocalOf<(String) -> PeerBattery?> { { null } }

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

/** Each contact's Talk volume as their chat's header shows it (PeerVolume.kt; 2026-12-13, hen); null: not known now. */
internal val LocalHeaderVolume = compositionLocalOf<(String) -> com.chencohen.ptt.messaging.PeerVolume?> { { null } }

/** How each contact's phone would play my push now, as it told it (PeerPhone.kt; 2026-12-31, hen); null: not known now. */
internal val LocalPeerPhone = compositionLocalOf<(String) -> com.chencohen.ptt.messaging.PeerPhone?> { { null } }

/** Where my push would play there, when it isn't their phone's speaker: headphones, Bluetooth or a car; null otherwise. */
@Composable
internal fun routeIcon(route: com.chencohen.ptt.talk.TalkRoute): androidx.compose.ui.graphics.vector.ImageVector? = when (route) {
    com.chencohen.ptt.talk.TalkRoute.HEADPHONES -> com.chencohen.ptt.ui.style.LibraryIcons.Headphones
    com.chencohen.ptt.talk.TalkRoute.BLUETOOTH -> com.chencohen.ptt.ui.style.LibraryIcons.Bluetooth
    com.chencohen.ptt.talk.TalkRoute.CAR -> com.chencohen.ptt.ui.style.LibraryIcons.Car
    com.chencohen.ptt.talk.TalkRoute.EARPIECE -> com.chencohen.ptt.ui.style.LibraryIcons.Ear
    else -> null
}

/**
 * Their Talk volume in the chat's header, beside their battery (2026-12-13, hen: "i want to see the volume at sharon
 * phone on the chat, before sending"): a small speaker and the percent a push of mine plays at there now. In place of the
 * speaker, headphones, Bluetooth, a car or an ear (a call they listen to at the ear) while it would play there ([route];
 * 2026-12-31, hen); alone with [percent] 0.
 */
@Composable
internal fun VolumeLine(percent: Int, whisper: Boolean = false, route: com.chencohen.ptt.talk.TalkRoute = com.chencohen.ptt.talk.TalkRoute.UNKNOWN) {
    // While Whisper is on (2026-12-16, hen; mock send-volume/): what I will be heard at there, in teal, by the speaker
    // with one wave (Whisper.heardAt).
    val where = when (route) {
        com.chencohen.ptt.talk.TalkRoute.HEADPHONES -> stringResource(R.string.route_headphones)
        com.chencohen.ptt.talk.TalkRoute.BLUETOOTH -> stringResource(R.string.route_bluetooth)
        com.chencohen.ptt.talk.TalkRoute.CAR -> stringResource(R.string.route_car)
        com.chencohen.ptt.talk.TalkRoute.EARPIECE -> stringResource(R.string.route_earpiece)
        else -> null
    }
    val loud = if (percent > 0) stringResource(if (whisper) R.string.chat_their_volume_whisper else R.string.chat_their_volume, percent) else null
    val label = listOfNotNull(loud, where).joinToString(" · ")
    val ink = if (whisper) com.chencohen.ptt.ui.style.LibraryColors.Accent else com.chencohen.ptt.ui.style.LibraryColors.Muted
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.testTag(if (whisper) "header-volume-whisper" else "header-volume").semantics(mergeDescendants = true) { contentDescription = label },
    ) {
        androidx.compose.material3.Icon(routeIcon(route) ?: if (whisper) com.chencohen.ptt.ui.style.LibraryIcons.SpeakerLow else com.chencohen.ptt.ui.style.LibraryIcons.Speaker, null, tint = ink, modifier = Modifier.size(16.dp))
        if (percent > 0) {
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.battery_percent, percent), color = ink, style = com.chencohen.ptt.ui.style.LibraryType.Caption, maxLines = 1)
        }
    }
}
