package com.chencohen.ptt.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.ui.style.InfoRow
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SectionTitle
import com.chencohen.ptt.ui.style.SettingsCard
import com.chencohen.ptt.ui.style.SettingsScaffold
import com.chencohen.ptt.ui.talk.SwitchRow

/**
 * Settings › Privacy (its own page since 2026-12-06, hen: the settings reorganization). What contacts see: when I'm
 * online, when I can't hear, live typing and Show I've read in new chats (each chat can choose its own), Tell people
 * when I mute them (from Settings › Talk), Status. On this phone: Street maps, Roads for meeting, Show in Android Contacts.
 */
@Composable
internal fun PrivacySettingsScreen(
    settings: TalkSettings,
    change: (TalkSettings) -> Unit,
    back: () -> Unit,
    /** Show when I'm online: on, off, or null while it is being changed. */
    presenceVisible: Boolean?,
    setPresenceVisible: (Boolean) -> Unit,
    /** Show when I can't hear (2026-11-25, hen; on by default): on, off, or null while it is being changed. */
    hearVisible: Boolean?,
    setHearVisible: (Boolean) -> Unit,
    openStatus: () -> Unit,
    /** Talk's contacts in Android Contacts, with Message and calls (off by default). */
    contacts: List<com.chencohen.ptt.messaging.Contact>,
    /** The roads for the ways to a meeting point, on this phone (docs/screens/location.md, "Roads"). */
    roads: com.chencohen.ptt.location.meet.RoadsState,
    refreshRoads: () -> Unit,
    getRoads: () -> Unit,
    deleteRoads: () -> Unit,
) {
    SettingsScaffold(stringResource(R.string.settings_privacy_title), back) {
        SectionTitle(stringResource(R.string.privacy_contacts_see))
        SettingsCard {
            // A switch, as the rows under it (2026-12-05, hen); while the server answers it holds and says so.
            Box(Modifier.testTag("settings-presence")) {
                SwitchRow(
                    stringResource(R.string.settings_presence_title),
                    stringResource(
                        when (presenceVisible) {
                            true -> R.string.settings_presence_on
                            false -> R.string.settings_presence_off
                            null -> R.string.library_loading
                        },
                    ),
                    presenceVisible ?: false,
                ) { on -> if (presenceVisible != null) setPresenceVisible(on) }
            }
            RowDivider()
            // Who can hear you (2026-11-25, hen): contacts see a badge when this phone is on Do Not Disturb, silent or in a call.
            SwitchRow(
                stringResource(R.string.settings_hear_title),
                stringResource(if (hearVisible == false) R.string.settings_hear_off else R.string.settings_hear_on),
                hearVisible != false,
            ) { on -> if (hearVisible != null) setHearVisible(on) }
            RowDivider()
            // Live typing (2026-11-23, hen): the contact sees every letter, even what is deleted.
            SwitchRow(
                stringResource(R.string.settings_live_typing_default),
                stringResource(R.string.settings_live_typing_body) + "\n" + stringResource(R.string.settings_live_typing_per_contact),
                settings.liveTyping,
            ) { on -> change(settings.copy(liveTyping = on)) }
            RowDivider()
            // Show I've read in new chats (2026-12-06, hen): the default for a chat without its own choice.
            Box(Modifier.testTag("settings-read-new")) {
                SwitchRow(stringResource(R.string.privacy_read_new), stringResource(R.string.privacy_read_new_body), settings.showReadNew) { on ->
                    change(settings.copy(showReadNew = on))
                }
            }
            RowDivider()
            // Tell people when I mute them (2026-11-29, hen: "the user should know he is being mute", on by default):
            // off, Mute, Hang up and Dismiss silence them here and tell them nothing. A chat's page can choose its own.
            SwitchRow(stringResource(R.string.talk_tell_muted), stringResource(R.string.talk_tell_muted_body), settings.tellMuted) {
                change(settings.copy(tellMuted = it))
            }
            RowDivider()
            // Home and driving (2026-12-05, hen): the home Wi-Fi and who sees it.
            InfoRow(stringResource(R.string.status_settings_title), stringResource(R.string.status_settings_body), onClick = openStatus)
        }
        // Show in Android Contacts (2026-11-22, hen): asks for Contacts first.
        val context = LocalContext.current
        var inContacts by remember { mutableStateOf(com.chencohen.ptt.AndroidContacts.enabled(context) && com.chencohen.ptt.AndroidContacts.allowed(context)) }
        val askContacts = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            if (granted.values.all { it }) {
                com.chencohen.ptt.AndroidContacts.set(context, true, contacts)
                inContacts = true
            }
        }
        SectionTitle(stringResource(R.string.privacy_this_phone))
        SettingsCard {
            // The streets under a location's map (2026-12-31, hen): whose servers they come from, and what those learn.
            Box(Modifier.testTag("privacy-street-maps")) {
                SwitchRow(stringResource(R.string.privacy_street_maps), stringResource(R.string.privacy_street_maps_body), settings.streetMaps) { on ->
                    change(settings.copy(streetMaps = on))
                }
            }
            RowDivider()
            if (roads.able) {
                com.chencohen.ptt.ui.location.RoadsRow(roads, refreshRoads, getRoads, deleteRoads)
                RowDivider()
            }
            SwitchRow(stringResource(R.string.settings_android_contacts), stringResource(R.string.settings_android_contacts_body), inContacts) { on ->
                if (!on) {
                    com.chencohen.ptt.AndroidContacts.set(context, false, contacts)
                    inContacts = false
                } else if (com.chencohen.ptt.AndroidContacts.allowed(context)) {
                    com.chencohen.ptt.AndroidContacts.set(context, true, contacts)
                    inContacts = true
                } else {
                    askContacts.launch(arrayOf(android.Manifest.permission.READ_CONTACTS, android.Manifest.permission.WRITE_CONTACTS))
                }
            }
        }
    }
}
