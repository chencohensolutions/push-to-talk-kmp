package com.chencohen.ptt.ui.contacts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.Contact
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.ui.TalkTheme
import com.chencohen.ptt.ui.style.EmptyState
import com.chencohen.ptt.ui.style.HomeCard
import com.chencohen.ptt.ui.style.InfoRow
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.PageNote
import com.chencohen.ptt.ui.style.PrimaryButton
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SectionTitle
import com.chencohen.ptt.ui.style.SettingsCard
import com.chencohen.ptt.ui.style.SettingsScaffold

class ContactActions(
    val back: () -> Unit = {},
    /** Live typing to this contact (its own switch). */
    val setLiveTyping: (Boolean) -> Unit = {},
    /** This chat's direction (ChatDirection). */
    val setDirection: (Int) -> Unit = {},
    val acceptKeyChange: () -> Unit = {},
    val openSafetyNumber: () -> Unit = {},
    val setBlocked: (Boolean) -> Unit = {},
    /** Asks first (a message with Remove), then unpairs. */
    val unpair: () -> Unit = {},
    /** When I'm away: Notify only (true) or Play aloud. */
    val setNotifyOnly: (Boolean) -> Unit = {},
    /** Rename: this user's own name for them (blank: back to theirs). */
    val rename: (String) -> Unit = {},
    /** Their email as this user knows it (blank: none), for Android Contacts to join cards by. */
    val setEmail: (String) -> Unit = {},
    /** Let their urgent pushes through Do Not Disturb (2026-11-25, hen; off by default). */
    val setUrgentThroughDnd: (Boolean) -> Unit = {},
    /** Ring loudly for their urgent messages (2026-12-05, hen; off by default), and how loud. */
    val setUrgentLoud: (Boolean) -> Unit = {},
    val setUrgentLoudLevel: (Double) -> Unit = {},
    /** Settings › Status, for a home share without a home Wi-Fi. */
    val openStatusSettings: () -> Unit = {},
    /** This chat's colours, on their own page. */
    val openColors: () -> Unit = {},
    /** Send enrollment link (the server's admins only): a one-time link that enrolls a phone as them, to share. */
    val sendEnrollmentLink: () -> Unit = {},
    /** A face for them, drawn from a photo (FaceGift; 2026-12-07, hen): A face for Dana. */
    val makeFace: () -> Unit = {},
)

/**
 * A contact's page (docs/screens/contacts.md), Signal's conversation settings: who they are and how paired, a changed
 * safety number to accept, the safety number, block and remove. The conversation itself is ConversationScreen.
 */
@Composable
internal fun ContactScreen(user: String, contact: Contact?, actions: ContactActions, talk: com.chencohen.ptt.messaging.TalkSettings = com.chencohen.ptt.messaging.TalkSettings(), setTalk: (com.chencohen.ptt.messaging.TalkSettings) -> Unit = {}, storage: @Composable () -> Unit = {}, versions: Map<Int, com.chencohen.ptt.messaging.DeviceVersion> = emptyMap(), battery: com.chencohen.ptt.messaging.PeerBattery? = null, admin: Boolean = false, status: com.chencohen.ptt.messaging.PeerStatus? = null, faceOffer: com.chencohen.ptt.messaging.FaceGift.Offer = com.chencohen.ptt.messaging.FaceGift.Offer.NONE) {
    SettingsScaffold(title = user, back = actions.back, imePadding = true) {
        if (contact == null) {
            EmptyState(stringResource(R.string.contact_gone))
            return@SettingsScaffold
        }
        Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(contact.user, 80.dp)
            Text(contact.name, color = LibraryColors.OnBackground, style = LibraryType.PageTitle, modifier = Modifier.padding(top = 12.dp))
            if (contact.name != contact.user) Text(contact.user, color = LibraryColors.Muted, style = LibraryType.Body)
            Text(
                when {
                    contact.blocked -> stringResource(R.string.contact_blocked, contact.user)
                    !contact.paired -> stringResource(R.string.contact_waiting)
                    else -> pluralStringResource(R.plurals.contact_paired_devices, contact.devices, contact.devices)
                },
                color = LibraryColors.Muted,
                style = LibraryType.Caption,
                textAlign = TextAlign.Center,
            )
            // Home or driving as they share it (2026-12-05, hen), then their battery.
            if (status != null) com.chencohen.ptt.ui.talk.StatusUnderName(status)
            if (battery != null) com.chencohen.ptt.ui.talk.BatteryUnderName(battery)
        }
        // A face for someone who hasn't made one (2026-12-07, hen; FaceGift): only while they have none, or the one made here.
        FaceOfferCard(faceOffer, contact.name, actions.makeFace)
        if (contact.changedKey != null) {
            HomeCard(
                title = stringResource(R.string.contact_key_changed_title, contact.user),
                body = stringResource(R.string.contact_key_changed_body),
                action = stringResource(R.string.contact_key_changed_action),
                onAction = actions.acceptKeyChange,
                warning = true,
            )
        }
        // Rename (2026-11-22, hen): this user's own name for them, on all of this user's phones.
        var renaming by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        var emailing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        SettingsCard {
            InfoRow(stringResource(R.string.contact_rename), contact.nickname ?: stringResource(R.string.contact_rename_none), onClick = { renaming = true })
            RowDivider()
            // Their email (2026-11-22, hen): Android Contacts joins the Talk card with the phone's card by it.
            InfoRow(
                stringResource(R.string.contact_email),
                contact.shownEmail ?: stringResource(R.string.contact_email_none),
                onClick = { emailing = true },
            )
        }
        if (emailing) {
            var text by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(contact.shownEmail.orEmpty()) }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { emailing = false },
                title = { Text(stringResource(R.string.contact_email)) },
                text = {
                    androidx.compose.material3.OutlinedTextField(
                        value = text, onValueChange = { text = it.take(254) }, singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Email),
                    )
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = { actions.setEmail(text); emailing = false }) { Text(stringResource(R.string.contact_rename_save)) }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { emailing = false }) { Text(stringResource(R.string.contact_rename_cancel)) }
                },
            )
        }
        if (renaming) {
            var text by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(contact.nickname ?: contact.displayName ?: "") }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { renaming = false },
                title = { Text(stringResource(R.string.contact_rename)) },
                text = {
                    androidx.compose.material3.OutlinedTextField(
                        value = text, onValueChange = { text = it.take(60) }, singleLine = true,
                        placeholder = { Text(contact.user) },
                    )
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = { actions.rename(text); renaming = false }) { Text(stringResource(R.string.contact_rename_save)) }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { renaming = false }) { Text(stringResource(R.string.contact_rename_cancel)) }
                },
            )
        }
        // The chat's own choices (2026-12-06, hen: the settings reorganization): the same groups as a group's page.
        if (contact.paired) {
            ChatPageGroups(
                chat = user,
                user = user,
                name = contact.name,
                talk = talk,
                set = setTalk,
                openStatusSettings = actions.openStatusSettings,
                openColors = actions.openColors,
                urgent = {
                    if (!contact.blocked) {
                        com.chencohen.ptt.ui.talk.UrgentRows(
                            user in talk.urgentThroughDnd, actions.setUrgentThroughDnd,
                            user in talk.urgentLoud, actions.setUrgentLoud,
                            talk.urgentLoudLevel, actions.setUrgentLoudLevel,
                        )
                    }
                },
                storage = storage,
            )
        }
        // About them: the safety number, and their app's version on each of their phones (2026-11-27, hen).
        SectionTitle(stringResource(R.string.chat_page_about, contact.name))
        SettingsCard {
            InfoRow(
                stringResource(R.string.contact_safety),
                stringResource(if (contact.verified) R.string.contact_safety_verified else R.string.contact_safety_unverified),
                onClick = actions.openSafetyNumber,
            )
            if (contact.paired) {
                RowDivider()
                if (versions.isEmpty()) {
                    InfoRow(stringResource(R.string.contact_version), stringResource(R.string.contact_version_unknown), onClick = null)
                } else {
                    versions.entries.sortedBy { it.key }.forEachIndexed { i, (device, v) ->
                        if (i > 0) RowDivider()
                        val seen = if (v.at > 0) android.text.format.DateUtils.getRelativeTimeSpanString(v.at, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString() else ""
                        InfoRow(
                            stringResource(R.string.contact_version),
                            listOfNotNull(
                                stringResource(R.string.contact_version_line, v.version),
                                stringResource(R.string.contact_version_phone, device).takeIf { versions.size > 1 },
                                seen.ifEmpty { null },
                            ).joinToString(" · "),
                            onClick = null,
                        )
                    }
                }
            }
        }
        // Send enrollment link (2026-12-04, hen): for the server's admins, to set up a reset or reinstalled phone of theirs.
        if (admin) {
            Spacer(Modifier.height(20.dp))
            androidx.compose.foundation.layout.Box(Modifier.testTag("contact-enroll-link")) {
                SettingsCard {
                    InfoRow(
                        stringResource(R.string.contact_enroll_link),
                        stringResource(R.string.contact_enroll_link_body, contact.name),
                        onClick = actions.sendEnrollmentLink,
                    )
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        SettingsCard {
            if (contact.blocked) {
                InfoRow(stringResource(R.string.contact_unblock, contact.user), null, onClick = { actions.setBlocked(false) })
            } else {
                InfoRow(stringResource(R.string.contact_block, contact.user), stringResource(R.string.contact_block_body), onClick = { actions.setBlocked(true) }, destructive = true)
            }
            RowDivider()
            InfoRow(stringResource(R.string.contact_unpair, contact.user), stringResource(R.string.contact_unpair_body), onClick = actions.unpair, destructive = true)
        }
    }
}

/** What a contact's page says of their face ([offer]), with A face for [name] where it may be made. */
@Composable
private fun FaceOfferCard(offer: com.chencohen.ptt.messaging.FaceGift.Offer, name: String, make: () -> Unit) {
    val (title, body, action) = when (offer) {
        com.chencohen.ptt.messaging.FaceGift.Offer.NONE -> return
        com.chencohen.ptt.messaging.FaceGift.Offer.MAKE -> Triple(stringResource(R.string.face_offer_make_title, name), stringResource(R.string.face_offer_make_body), stringResource(R.string.face_offer_make, name))
        com.chencohen.ptt.messaging.FaceGift.Offer.WAITING -> Triple(stringResource(R.string.face_offer_waiting_title, name), null, stringResource(R.string.face_offer_another))
        com.chencohen.ptt.messaging.FaceGift.Offer.MADE -> Triple(stringResource(R.string.face_offer_made_title, name), stringResource(R.string.face_offer_made_body), stringResource(R.string.face_offer_another))
        com.chencohen.ptt.messaging.FaceGift.Offer.REMOVED -> Triple(stringResource(R.string.face_offer_removed_title, name), stringResource(R.string.face_offer_removed_body), stringResource(R.string.face_offer_another_face))
        com.chencohen.ptt.messaging.FaceGift.Offer.OFF -> Triple(stringResource(R.string.face_offer_off_title, name), null, "")
    }
    androidx.compose.foundation.layout.Box(Modifier.testTag("contact-face-offer")) { HomeCard(title = title, body = body, action = action, onAction = make) }
}

@Preview
@Composable
private fun ContactPreview() {
    TalkTheme {
        ContactScreen("dana", Contact("dana", "", paired = true, devices = 2), ContactActions(), admin = true)
    }
}

@Preview
@Composable
private fun ContactKeyChangedPreview() {
    TalkTheme { ContactScreen("dana", Contact("dana", "", paired = true, changedKey = "x", devices = 1), ContactActions()) }
}
