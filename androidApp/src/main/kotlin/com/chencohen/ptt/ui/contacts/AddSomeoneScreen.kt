package com.chencohen.ptt.ui.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.AddLookup
import com.chencohen.ptt.messaging.AddSuggestion
import com.chencohen.ptt.messaging.PairingState
import com.chencohen.ptt.ui.TalkTheme
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.PageNote
import com.chencohen.ptt.ui.style.SectionTitle
import com.chencohen.ptt.ui.style.SettingsCard
import com.chencohen.ptt.ui.style.SettingsScaffold
import com.chencohen.ptt.ui.style.TextAction
import kotlinx.coroutines.delay

class AddSomeoneActions(
    val back: () -> Unit = {},
    /** Looks up the typed email (after a short pause in typing, or Done). */
    val lookUp: (String) -> Unit = {},
    val clear: () -> Unit = {},
    /** Asks a user to pair: their phone shows "<me> wants to add you" with Add. */
    val ask: (user: String, displayName: String?) -> Unit = { _, _ -> },
    /** Nobody has this email: Invite family, with it filled in. */
    val invite: (email: String) -> Unit = {},
    /** Their chat (one who is a contact already). */
    val open: (String) -> Unit = {},
    /** The in-person QR code page (show yours or scan theirs). */
    val inPerson: () -> Unit = {},
)

/**
 * Add someone (docs/screens/add-contact.md; 2026-12-06, hen: one door to add someone): their email; on Talk it asks
 * them (their phone shows Add), not on Talk it offers the invite. Before anything is typed, the people in this user's
 * groups who aren't contacts, each with Add. Under it, the in-person QR code, the one way to be verified at once.
 */
@Composable
internal fun AddSomeoneScreen(state: PairingState, actions: AddSomeoneActions) {
    SettingsScaffold(title = stringResource(R.string.someone_title), back = actions.back, imePadding = true) {
        var email by rememberSaveable { mutableStateOf("") }
        // Looked up once typing pauses on something that looks like an address.
        LaunchedEffect(email) {
            if (!email.contains('@') || !email.substringAfter('@').contains('.')) {
                actions.clear()
                return@LaunchedEffect
            }
            delay(600)
            actions.lookUp(email)
        }
        OutlinedTextField(
            value = email,
            onValueChange = { email = it.trim().take(254) },
            label = { Text(stringResource(R.string.someone_field)) },
            supportingText = { Text(stringResource(R.string.someone_help)) },
            singleLine = true,
            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { actions.lookUp(email) }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("someone_email"),
        )
        Lookup(state.lookup, actions)
        if (state.suggestions.isNotEmpty()) {
            SectionTitle(stringResource(R.string.someone_from_groups))
            state.suggestions.forEach { s -> SuggestionRow(s, state.lookup, actions) }
        }
        SectionTitle(stringResource(R.string.someone_in_person))
        SettingsCard {
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = actions.inPerson).padding(horizontal = 16.dp, vertical = 14.dp).testTag("someone_qr"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(LibraryIcons.Scan, null, tint = LibraryColors.OnBackground, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(stringResource(R.string.someone_qr), color = LibraryColors.OnBackground, style = LibraryType.RowTitle)
                    Text(stringResource(R.string.someone_qr_body), color = LibraryColors.Muted, style = LibraryType.Caption)
                }
            }
        }
    }
}

/** What the typed email found: someone on Talk (Add), a contact (Message), nobody (Invite), or the request sent. */
@Composable
private fun Lookup(lookup: AddLookup, actions: AddSomeoneActions) {
    when (lookup) {
        AddLookup.Idle -> Unit
        is AddLookup.Looking -> PageNote(stringResource(R.string.someone_looking), Modifier.padding(horizontal = 16.dp), top = 4)
        is AddLookup.Found -> PersonRow(
            user = lookup.user,
            title = lookup.displayName?.let { "$it · ${lookup.user}" } ?: lookup.user,
            line = if (lookup.paired) stringResource(R.string.someone_already) else lookup.email,
            action = if (lookup.paired) stringResource(R.string.someone_message) else stringResource(R.string.someone_add),
            onAction = { if (lookup.paired) actions.open(lookup.user) else actions.ask(lookup.user, lookup.displayName) },
        )
        is AddLookup.NotOnTalk -> Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).background(LibraryColors.Raised, CircleShape), contentAlignment = Alignment.Center) {
                Icon(LibraryIcons.Share, null, tint = LibraryColors.OnBackground, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(stringResource(R.string.someone_not_on_talk, lookup.email), color = LibraryColors.OnBackground, style = LibraryType.RowTitle)
                Text(stringResource(R.string.someone_not_on_talk_body), color = LibraryColors.Muted, style = LibraryType.Caption)
            }
            TextAction(stringResource(R.string.someone_invite), { actions.invite(lookup.email) }, Modifier.testTag("someone_invite"))
        }
        is AddLookup.Asking -> PageNote(stringResource(R.string.someone_looking), Modifier.padding(horizontal = 16.dp), top = 4)
        is AddLookup.Asked -> Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                if (lookup.paired) stringResource(R.string.someone_paired, lookup.user) else stringResource(R.string.someone_asked_title, lookup.user),
                color = LibraryColors.OnBackground,
                style = LibraryType.RowTitle,
            )
            if (!lookup.paired) Text(stringResource(R.string.someone_asked_body), color = LibraryColors.Muted, style = LibraryType.Body)
        }
        is AddLookup.Failed -> PageNote(stringResource(R.string.someone_failed, pairingErrorText(lookup.error)), Modifier.padding(horizontal = 16.dp), top = 4)
    }
}

@Composable
private fun SuggestionRow(s: AddSuggestion, lookup: AddLookup, actions: AddSomeoneActions) {
    val asked = (lookup as? AddLookup.Asked)?.user == s.user
    PersonRow(
        user = s.user,
        title = s.name,
        line = if (asked) stringResource(R.string.someone_asked_title, s.user) else stringResource(R.string.someone_in_group, s.group),
        action = if (asked) null else stringResource(R.string.someone_add),
        onAction = { actions.ask(s.user, null) },
    )
}

@Composable
private fun PersonRow(user: String, title: String, line: String, action: String?, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(user, 40.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, color = LibraryColors.OnBackground, style = LibraryType.RowTitle)
            Text(line, color = LibraryColors.Muted, style = LibraryType.Caption)
        }
        if (action != null) TextAction(action, onAction, Modifier.testTag("someone_add_$user"))
    }
}

@Preview
@Composable
private fun AddSomeonePreview() {
    TalkTheme {
        AddSomeoneScreen(
            PairingState(
                lookup = AddLookup.Found("dana@example.com", "dana", "Dana Cohen", false),
                suggestions = listOf(AddSuggestion("noa", "noa", "Family")),
            ),
            AddSomeoneActions(),
        )
    }
}
