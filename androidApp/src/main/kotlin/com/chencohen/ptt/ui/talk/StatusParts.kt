package com.chencohen.ptt.ui.talk

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.PeerStatus
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.ui.style.InfoRow
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SectionTitle
import com.chencohen.ptt.ui.style.SettingsCard

// A contact's home or driving status (2026-12-05, hen; docs/screens/contacts.md, "Home and driving"): only the word and
// since when, never where. Teal, as "live": the chat header's line, under their name on their page, a small badge on
// their face on home; and on their page my two switches, Share when I'm home and Share when I'm driving.

/** Each contact's status as the chat shows it now (StatusRules.shown); null: nothing to show. */
internal val LocalPeerStatus = compositionLocalOf<(String) -> PeerStatus?> { { null } }

/** "Driving · since 18:40" or "Home · since 17:10" (a day or more ago: its date). */
@Composable
internal fun statusText(status: PeerStatus): String {
    val context = LocalContext.current
    val now = System.currentTimeMillis()
    val since = android.text.format.DateUtils.formatSameDayTime(status.since, now, java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).toString()
    return context.getString(if (status.driving) R.string.status_driving_since else R.string.status_home_since, since)
}

@Composable
private fun statusIcon(status: PeerStatus) = if (status.driving) LibraryIcons.Car else LibraryIcons.Home

/** The chat header's line: the teal car or house and its words. */
@Composable
internal fun StatusLine(status: PeerStatus, modifier: Modifier = Modifier) {
    Row(modifier.testTag("chat-status"), verticalAlignment = Alignment.CenterVertically) {
        Icon(statusIcon(status), null, tint = LibraryColors.Accent, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(statusText(status), color = LibraryColors.Accent, style = LibraryType.Caption, maxLines = 1)
    }
}

/** Under their name on their page, centred as the lines above it. */
@Composable
internal fun StatusUnderName(status: PeerStatus) {
    Row(Modifier.padding(top = 8.dp).testTag("contact-status"), verticalAlignment = Alignment.CenterVertically) {
        Icon(statusIcon(status), null, tint = LibraryColors.Accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(statusText(status), color = LibraryColors.Accent, style = LibraryType.Body)
    }
}

/** The small badge on their face on home: a teal circle with the car or house, ringed in the page's colour. */
@Composable
internal fun StatusBadge(status: PeerStatus, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).border(2.dp, LibraryColors.Background, CircleShape).padding(2.dp).background(LibraryColors.Accent, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(statusIcon(status), null, tint = Color.White, modifier = Modifier.size(size * 0.55f))
    }
}

/**
 * A contact's page (2026-12-05, hen): My status, Share when I'm home and Share when I'm driving, both off by default,
 * the same switches as the chat's options drawer. Home needs the home Wi-Fi set: a row to Settings › Status says so.
 */
@Composable
internal fun StatusCard(user: String, name: String, talk: TalkSettings, set: (TalkSettings) -> Unit, openSettings: () -> Unit) {
    SectionTitle(stringResource(R.string.status_title))
    SettingsCard {
        SwitchRow(stringResource(R.string.status_share_home), stringResource(R.string.status_share_home_body, name), user in talk.homeShare) { on ->
            set(talk.copy(homeShare = if (on) talk.homeShare + user else talk.homeShare - user))
        }
        if (user in talk.homeShare && talk.homeWifi.isEmpty()) {
            RowDivider()
            InfoRow(stringResource(R.string.status_no_home_wifi), null, onClick = openSettings)
        }
        RowDivider()
        SwitchRow(stringResource(R.string.status_share_driving), stringResource(R.string.status_share_driving_body, name), user in talk.drivingShare) { on ->
            set(talk.copy(drivingShare = if (on) talk.drivingShare + user else talk.drivingShare - user))
        }
    }
}
