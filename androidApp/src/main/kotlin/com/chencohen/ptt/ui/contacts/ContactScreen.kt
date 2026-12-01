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
    /** Quick talk on or off: a page of the Talk tab (docs/screens/quick-talk.md). */
    val setQuickTalk: (Boolean) -> Unit = {},
    /** Rename: this user's own name for them (blank: back to theirs). */
    val rename: (String) -> Unit = {},
    /** Their email as this user knows it (blank: none), for Android Contacts to join cards by. */
    val setEmail: (String) -> Unit = {},
    /** Let their urgent pushes through Do Not Disturb (2026-11-25, hen; off by default). */
    val setUrgentThroughDnd: (Boolean) -> Unit = {},
    /**
     * Voice call ([video] false) or Video call (2026-12-01, hen): the chat opens and my push there goes hands-free,
     * video in Full screen (ContactTalk). Nothing rings.
     */
    val talk: (video: Boolean) -> Unit = {},
)

/**
 * A contact's page (docs/screens/contacts.md), Signal's conversation settings: who they are and how paired, a changed
 * safety number to accept, the safety number, block and remove. The conversation itself is ConversationScreen.
 */
@Composable
internal fun ContactScreen(user: String, contact: Contact?, actions: ContactActions, notifyOnly: Boolean = false, quickTalk: Boolean = false, liveTyping: Boolean = false, direction: Int = 0, urgentThroughDnd: Boolean = false, inChat: @Composable () -> Unit = {}, versions: Map<Int, com.chencohen.ptt.messaging.DeviceVersion> = emptyMap(), battery: com.chencohen.ptt.messaging.PeerBattery? = null) {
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
            if (battery != null) com.chencohen.ptt.ui.talk.BatteryUnderName(battery)
        }
        // Voice call and Video call (2026-12-01, hen): hands-free in the chat, video in Full screen; nothing rings.
        if (contact.paired && !contact.blocked) {
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                com.chencohen.ptt.ui.style.SecondaryButton(
                    stringResource(R.string.call_voice), { actions.talk(false) },
                    Modifier.weight(1f).testTag("contact-voice-call"), icon = com.chencohen.ptt.ui.style.LibraryIcons.Call,
                )
                com.chencohen.ptt.ui.style.SecondaryButton(
                    stringResource(R.string.call_video), { actions.talk(true) },
                    Modifier.weight(1f).testTag("contact-video-call"), icon = com.chencohen.ptt.ui.style.LibraryIcons.Video,
                )
            }
        }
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
        // Their app's version on each of their phones, as they told it (2026-11-27, hen).
        if (contact.paired) {
            SectionTitle(stringResource(R.string.contact_version))
            SettingsCard {
                if (versions.isEmpty()) {
                    InfoRow(stringResource(R.string.contact_version_unknown), stringResource(R.string.contact_version_unknown_body), onClick = null)
                } else {
                    versions.entries.sortedBy { it.key }.forEachIndexed { i, (device, v) ->
                        if (i > 0) RowDivider()
                        val seen = if (v.at > 0) android.text.format.DateUtils.getRelativeTimeSpanString(v.at, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString() else ""
                        InfoRow(
                            stringResource(R.string.contact_version_line, v.version),
                            listOfNotNull(stringResource(R.string.contact_version_phone, device).takeIf { versions.size > 1 }, seen.ifEmpty { null }).joinToString(" · ").ifEmpty { null },
                            onClick = null,
                        )
                    }
                }
            }
        }
        SectionTitle(stringResource(R.string.contact_safety))
        SettingsCard {
            InfoRow(
                stringResource(R.string.contact_safety),
                stringResource(if (contact.verified) R.string.contact_safety_verified else R.string.contact_safety_unverified),
                onClick = actions.openSafetyNumber,
            )
        }
        if (contact.paired && !contact.blocked) {
            com.chencohen.ptt.ui.talk.QuickTalkCard(quickTalk, actions.setQuickTalk)
            com.chencohen.ptt.ui.talk.WhenAwayCard(notifyOnly, actions.setNotifyOnly)
            com.chencohen.ptt.ui.talk.UrgentThroughDndCard(urgentThroughDnd, actions.setUrgentThroughDnd)
            com.chencohen.ptt.ui.talk.LiveTypingCard(liveTyping, actions.setLiveTyping)
        }
        if (contact.paired) inChat()
        if (contact.paired) com.chencohen.ptt.ui.talk.ChatDirectionCard(direction, actions.setDirection)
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

@Preview
@Composable
private fun ContactPreview() {
    TalkTheme {
        ContactScreen("dana", Contact("dana", "", paired = true, devices = 2), ContactActions())
    }
}

@Preview
@Composable
private fun ContactKeyChangedPreview() {
    TalkTheme { ContactScreen("dana", Contact("dana", "", paired = true, changedKey = "x", devices = 1), ContactActions()) }
}
