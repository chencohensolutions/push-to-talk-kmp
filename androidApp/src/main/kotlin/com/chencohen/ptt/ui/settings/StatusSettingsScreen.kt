package com.chencohen.ptt.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.OwnStatus
import com.chencohen.ptt.messaging.PeerStatus
import com.chencohen.ptt.messaging.StatusKind
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.ui.style.InfoRow
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.PageNote
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SecondaryButton
import com.chencohen.ptt.ui.style.SectionTitle
import com.chencohen.ptt.ui.style.SettingsCard
import com.chencohen.ptt.ui.style.SettingsScaffold
import com.chencohen.ptt.ui.style.TextAction

/**
 * Settings › Status (2026-12-05, hen: "use the home status if its connected to home wifi"; docs/screens/settings.md):
 * the home Wi-Fi, picked from the one the phone is on; the location permission Android wants before it names a Wi-Fi
 * (while using the app, then all the time so Home shows with Talk closed); what this phone is now; and who it is shared
 * with (each contact's own page and the chat's options drawer turn it on).
 */
@Composable
internal fun StatusSettingsScreen(settings: TalkSettings, own: OwnStatus, nameOf: (String) -> String, back: () -> Unit, change: (TalkSettings) -> Unit) {
    val context = LocalContext.current
    fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    // Read again after each answer.
    var asked by remember { mutableIntStateOf(0) }
    val fine = remember(asked) { granted(Manifest.permission.ACCESS_FINE_LOCATION) }
    val always = remember(asked) { granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }
    val askFine = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        asked++
        com.chencohen.ptt.rereadWifi(context)
    }
    val askAlways = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        asked++
        com.chencohen.ptt.rereadWifi(context)
    }
    SettingsScaffold(stringResource(R.string.status_settings_title), back) {
        SectionTitle(stringResource(R.string.status_home_wifi))
        SettingsCard {
            InfoRow(
                settings.homeWifi.ifEmpty { stringResource(R.string.status_home_wifi_none) },
                stringResource(R.string.status_home_wifi_body),
            )
            if (settings.homeWifi.isNotEmpty()) {
                RowDivider()
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    TextAction(stringResource(R.string.status_home_wifi_remove), onClick = { change(settings.copy(homeWifi = "")) }, destructive = true)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            val now = own.wifiNow
            when {
                now != null && now != settings.homeWifi -> SecondaryButton(
                    stringResource(R.string.status_use_wifi, now), onClick = { change(settings.copy(homeWifi = now)) },
                    modifier = Modifier.testTag("status-use-wifi"),
                )
                now == null && !own.wifiHidden -> Text(stringResource(R.string.status_not_on_wifi), color = LibraryColors.Muted, style = LibraryType.Caption)
            }
            if (!fine) {
                SecondaryButton(
                    stringResource(R.string.status_allow_location),
                    onClick = { askFine.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) },
                    modifier = Modifier.padding(top = 8.dp).testTag("status-allow-location"),
                )
            }
        }
        PageNote(stringResource(R.string.status_location_note))
        if (fine && settings.homeWifi.isNotEmpty()) {
            SettingsCard {
                InfoRow(
                    stringResource(if (always) R.string.status_always_on else R.string.status_always),
                    stringResource(R.string.status_always_body),
                    onClick = if (always) null else ({ askAlways.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }),
                )
            }
        }
        SectionTitle(stringResource(R.string.status_now))
        SettingsCard {
            val shown = when {
                own.drivingSince > 0 -> PeerStatus(StatusKind.DRIVING, own.drivingSince, own.drivingSince)
                own.homeSince > 0 -> PeerStatus(StatusKind.HOME, own.homeSince, own.homeSince)
                else -> null
            }
            InfoRow(
                if (shown != null) com.chencohen.ptt.ui.talk.statusText(shown) else stringResource(R.string.status_now_none),
                stringResource(R.string.status_now_body),
            )
        }
        SectionTitle(stringResource(R.string.status_shared_with))
        SettingsCard {
            fun names(users: Set<String>) = users.map(nameOf).sorted().joinToString(", ")
            InfoRow(stringResource(R.string.status_share_home_short), names(settings.homeShare).ifEmpty { stringResource(R.string.status_shared_none) })
            RowDivider()
            InfoRow(stringResource(R.string.status_share_driving_short), names(settings.drivingShare).ifEmpty { stringResource(R.string.status_shared_none) })
        }
        PageNote(stringResource(R.string.status_shared_note))
    }
}
