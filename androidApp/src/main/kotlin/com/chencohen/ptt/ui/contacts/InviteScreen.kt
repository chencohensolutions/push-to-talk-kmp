package com.chencohen.ptt.ui.contacts

import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.clickable
import androidx.compose.material3.Icon
import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.InviteMessage
import com.chencohen.ptt.messaging.MadeInvite
import com.chencohen.ptt.messaging.PairingState
import com.chencohen.ptt.ui.QrImage
import com.chencohen.ptt.ui.TalkTheme
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.LoadingState
import com.chencohen.ptt.ui.style.PageNote
import com.chencohen.ptt.ui.style.PrimaryButton
import com.chencohen.ptt.ui.style.SecondaryButton
import com.chencohen.ptt.ui.style.SettingsScaffold
import java.text.DateFormat
import java.util.Date

class InviteActions(
    val back: () -> Unit = {},
    /** Makes the invite for this name and email (both needed). */
    val make: (name: String, email: String) -> Unit = { _, _ -> },
    val share: (MadeInvite) -> Unit = {},
    val email: (MadeInvite) -> Unit = {},
    val copy: (MadeInvite) -> Unit = {},
    val another: () -> Unit = {},
    /** A waiting invite canceled (it stops working; 2026-11-24, hen). */
    val cancel: (String) -> Unit = {},
)

/**
 * Invite family (docs/screens/invite.md; 2026-12-06, hen): who you're inviting, their name and email (both needed),
 * then the share sheet opens at once with one friendly line and the link, which carries its passcode. The link works
 * once, for 24 hours; when they join, this phone says so, with Remove. After sending: the link as a QR code for someone
 * in the room, Share again, Copy and Make another. This phone sends the invite: the server sends no mail.
 */
@Composable
internal fun InviteScreen(state: PairingState, actions: InviteActions, initialEmail: String = "") {
    SettingsScaffold(title = stringResource(R.string.home_invite_title), back = actions.back) {
        val invite = state.invite
        if (invite == null) {
            var name by rememberSaveable { mutableStateOf("") }
            var email by rememberSaveable { mutableStateOf(initialEmail) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.family_title), color = LibraryColors.OnBackground, style = LibraryType.PageTitle, modifier = Modifier.padding(top = 4.dp))
                Text(stringResource(R.string.family_body), color = LibraryColors.Muted, style = LibraryType.Body)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(64) },
                    label = { Text(stringResource(R.string.family_name)) },
                    singleLine = true,
                    enabled = !state.inviteLoading,
                    keyboardOptions = KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("invite_name"),
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it.trim().take(254) },
                    label = { Text(stringResource(R.string.family_email)) },
                    supportingText = {
                        Text(state.inviteError?.let { pairingErrorText(it) } ?: stringResource(R.string.family_email_help))
                    },
                    isError = state.inviteError != null,
                    singleLine = true,
                    enabled = !state.inviteLoading,
                    textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth().testTag("invite_email"),
                )
                Text(stringResource(R.string.family_note), color = LibraryColors.Muted, style = LibraryType.Caption)
                PrimaryButton(
                    stringResource(R.string.family_send),
                    { actions.make(name.trim(), email) },
                    Modifier.fillMaxWidth().padding(top = 8.dp).testTag("invite_send"),
                    enabled = !state.inviteLoading && name.isNotBlank() && email.contains('@'),
                    busy = state.inviteLoading,
                    icon = LibraryIcons.Share,
                )
            }
        } else {
            // Made: the share sheet opens once by itself, so sending is one tap from the form.
            androidx.compose.runtime.LaunchedEffect(invite.link) { if (invite.name != null) actions.share(invite) }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val who = invite.name ?: invite.email ?: ""
                Text(stringResource(R.string.family_ready, who), color = LibraryColors.OnBackground, style = LibraryType.PageTitle, textAlign = TextAlign.Center)
                // The email has an account (2026-12-06, hen): the same link signs them back in on a new phone.
                if (invite.onTalk) {
                    androidx.compose.material3.Surface(
                        color = androidx.compose.material3.MaterialTheme.colorScheme.secondaryContainer,
                        shape = com.chencohen.ptt.ui.style.LibraryShapes.Card,
                        modifier = Modifier.fillMaxWidth().testTag("invite_on_talk"),
                    ) {
                        Text(
                            stringResource(R.string.invite_on_talk, who),
                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSecondaryContainer,
                            style = LibraryType.Body,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        )
                    }
                }
                val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(invite.expiresAt))
                Text(stringResource(R.string.family_works_until, date), color = LibraryColors.Muted, style = LibraryType.Body, textAlign = TextAlign.Center)
                PrimaryButton(stringResource(R.string.family_share_again), { actions.share(invite) }, Modifier.fillMaxWidth().padding(top = 8.dp), icon = LibraryIcons.Share)
                SecondaryButton(stringResource(R.string.invite_copy), { actions.copy(invite) }, Modifier.fillMaxWidth(), icon = LibraryIcons.Copy)
                // Someone in the room scans it: the link with its passcode, in its web form, so any camera opens it.
                QrImage(com.chencohen.ptt.AppLinks.web(invite.faceToFace), stringResource(R.string.invite_code_label), Modifier.padding(top = 12.dp))
                Text(stringResource(R.string.family_qr_note, who), color = LibraryColors.Muted, style = LibraryType.Caption, textAlign = TextAlign.Center)
                SecondaryButton(stringResource(R.string.invite_another), actions.another, Modifier.fillMaxWidth())
            }
        }
        WaitingInvites(state.waiting, actions.cancel)
    }
}

/**
 * The invites still waiting to be used (2026-11-24, hen): who each is for, when it was made and when it ends, and a red
 * Cancel (asked once more in the row: Cancel invite / Keep); a canceled one folds away. Only when there are some.
 */
@Composable
private fun WaitingInvites(waiting: List<com.chencohen.ptt.messaging.WaitingInvite>, cancel: (String) -> Unit) {
    androidx.compose.animation.AnimatedVisibility(waiting.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().padding(top = 24.dp)) {
            com.chencohen.ptt.ui.style.SectionTitle(stringResource(R.string.invite_waiting))
            com.chencohen.ptt.ui.style.SettingsCard {
                waiting.forEach { invite ->
                    androidx.compose.runtime.key(invite.id) {
                        var asking by remember { mutableStateOf(false) }
                        Row(
                            Modifier.fillMaxWidth().animateContentSize().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(invite.email ?: stringResource(R.string.invite_waiting_anyone), color = LibraryColors.OnBackground, style = LibraryType.RowTitle)
                                val made = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(invite.createdAt))
                                Text(stringResource(R.string.invite_waiting_line, made, DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(invite.expiresAt))), color = LibraryColors.Muted, style = LibraryType.Caption)
                            }
                            if (asking) {
                                Text(
                                    stringResource(R.string.invite_waiting_cancel), color = LibraryColors.Warning, style = LibraryType.RowTitle,
                                    modifier = Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) { cancel(invite.id) }.padding(8.dp),
                                )
                                Icon(LibraryIcons.Close, stringResource(R.string.library_back), tint = LibraryColors.Muted, modifier = Modifier.clickable { asking = false }.padding(8.dp))
                            } else {
                                Text(
                                    stringResource(R.string.invite_waiting_cancel), color = LibraryColors.Warning, style = LibraryType.Small,
                                    modifier = Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) { asking = true }.padding(8.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Preview
@Composable
private fun InviteFormPreview() {
    TalkTheme { InviteScreen(PairingState(), InviteActions()) }
}

@Preview
@Composable
private fun InviteMadePreview() {
    TalkTheme {
        InviteScreen(PairingState(invite = MadeInvite("ptt://invite?v=1&code=x&p=123456", "dana@example.com", 1_800_000_000_000, "hen", "123456", "ptt://invite?v=1&code=x&p=123456", "", "Dana")), InviteActions())
    }
}
