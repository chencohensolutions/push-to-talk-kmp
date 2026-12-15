package com.chencohen.ptt.ui.groups

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.AddLookup
import com.chencohen.ptt.messaging.AddSuggestion
import com.chencohen.ptt.messaging.Contact
import com.chencohen.ptt.ui.style.EmptyState
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.PrimaryButton
import com.chencohen.ptt.ui.style.SectionTitle
import com.chencohen.ptt.ui.style.SettingsScaffold
import kotlin.io.encoding.Base64
import kotlinx.coroutines.delay

/** The paired contacts one can put in a group (not blocked), by name. */
internal fun pickable(contacts: List<Contact>, except: Set<String> = emptySet()) =
    contacts.filter { com.chencohen.ptt.messaging.ChatPicks.canPick(it) && it.user !in except }.sortedBy { it.user.lowercase() }

/** Who a group picker offers: contacts, then people from this user's other groups, then one found by email. */
internal class GroupPeople(
    val contacts: List<Contact>,
    /** People in this user's groups who aren't contacts (they can be added too, 2026-12-06). */
    val others: List<AddSuggestion> = emptyList(),
    /** The email typed in Add by email: who has it, or nobody. */
    val lookup: AddLookup = AddLookup.Idle,
    val lookUp: (String) -> Unit = {},
    val clearLookup: () -> Unit = {},
)

/**
 * The people part of New group and Add members: contacts and people from this user's groups to tick, and Add by email,
 * which ticks whoever has the address, or (nobody on Talk) offers [onNotOnTalk]'s invite.
 */
@Composable
private fun PeoplePicker(
    people: GroupPeople,
    except: Set<String>,
    picked: List<String>,
    toggle: (String) -> Unit,
    notOnTalk: String?,
    notOnTalkLine: String,
    onNotOnTalk: (String) -> Unit,
) {
    var email by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(email) {
        if (!email.contains('@') || !email.substringAfter('@').contains('.')) {
            people.clearLookup()
            return@LaunchedEffect
        }
        delay(600)
        people.lookUp(email)
    }
    // Someone found by email is ticked once.
    var found by rememberSaveable { mutableStateOf(listOf<String>()) }
    val lookup = people.lookup
    LaunchedEffect(lookup) {
        if (lookup is AddLookup.Found && lookup.user !in except && lookup.user !in found) {
            found = found + lookup.user
            if (lookup.user !in picked) toggle(lookup.user)
        }
    }
    OutlinedTextField(
        value = email,
        onValueChange = { email = it.trim().take(254) },
        label = { Text(stringResource(R.string.group_add_by_email)) },
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("group_email"),
    )
    if (lookup is AddLookup.NotOnTalk) {
        PickRow(lookup.email, lookup.email, notOnTalkLine, lookup.email == notOnTalk) { onNotOnTalk(lookup.email) }
    }
    val contacts = remember(people.contacts, except) { pickable(people.contacts, except) }
    val others = people.others.filter { it.user !in except && contacts.none { c -> c.user == it.user } }
    val extra = found.filter { u -> u !in except && contacts.none { it.user == u } && others.none { it.user == u } }
    if (contacts.isEmpty() && others.isEmpty() && extra.isEmpty()) EmptyState(stringResource(R.string.group_no_contacts))
    extra.forEach { u -> PickRow(u, u, stringResource(R.string.someone_on_talk), u in picked) { toggle(u) } }
    contacts.forEach { contact -> PickRow(contact, contact.user in picked) { toggle(contact.user) } }
    others.forEach { o -> PickRow(o.user, o.name, stringResource(R.string.someone_in_group, o.group), o.user in picked) { toggle(o.user) } }
}

/**
 * New group (docs/screens/groups.md): a picture (tap to pick one), a name, and the people to add: contacts (just in),
 * people from this user's other groups and anyone found by email (they answer an invitation), and one email nobody on
 * Talk has (an invite to Talk and the group, shared once the group is made). Create makes the group with this user as
 * its owner.
 */
@Composable
internal fun NewGroupScreen(
    people: GroupPeople,
    back: () -> Unit,
    create: (name: String, picture: ByteArray?, members: List<String>, inviteEmail: String?) -> Unit,
    busy: Boolean,
) {
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf("") }
    var picture by rememberSaveable { mutableStateOf<String?>(null) }
    var picked by rememberSaveable { mutableStateOf(listOf<String>()) }
    var inviteEmail by rememberSaveable { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) groupPicture(context, uri)?.let { picture = Base64.encode(it) }
    }
    SettingsScaffold(title = stringResource(R.string.group_new_title), back = back, imePadding = true) {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(
                Modifier.clickable(role = Role.Button) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                GroupAvatar(name, picture, 80.dp, remember(picked) { listOf(com.chencohen.ptt.myUser(context)) + picked })
                Text(stringResource(if (picture == null) R.string.group_picture_add else R.string.group_picture_change), color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.padding(top = 6.dp))
            }
        }
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(MAX_NAME) },
            label = { Text(stringResource(R.string.group_name)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        SectionTitle(stringResource(R.string.group_choose_members))
        PeoplePicker(
            people, emptySet(), picked,
            toggle = { u -> picked = if (u in picked) picked - u else picked + u },
            notOnTalk = inviteEmail,
            notOnTalkLine = stringResource(R.string.group_email_not_on_talk),
            onNotOnTalk = { e -> inviteEmail = if (inviteEmail == e) null else e },
        )
        PrimaryButton(
            stringResource(R.string.group_create),
            { create(name.trim(), picture?.let(Base64::decode), picked, inviteEmail) },
            Modifier.fillMaxWidth().padding(16.dp),
            enabled = name.isNotBlank() && !busy,
            busy = busy,
        )
    }
}

/**
 * Add members (the owner, from the group's page): contacts, people from this user's groups and anyone found by email
 * not in the group yet; an email nobody on Talk has opens the invite to Talk and this group.
 */
@Composable
internal fun AddMembersScreen(people: GroupPeople, inGroup: Set<String>, back: () -> Unit, add: (List<String>) -> Unit, invite: (String) -> Unit, busy: Boolean) {
    var picked by rememberSaveable { mutableStateOf(listOf<String>()) }
    SettingsScaffold(title = stringResource(R.string.group_add_members), back = back, imePadding = true) {
        PeoplePicker(
            people, inGroup, picked,
            toggle = { u -> picked = if (u in picked) picked - u else picked + u },
            notOnTalk = null,
            notOnTalkLine = stringResource(R.string.group_email_invite),
            onNotOnTalk = invite,
        )
        PrimaryButton(
            stringResource(R.string.group_invite),
            { add(picked) },
            Modifier.fillMaxWidth().padding(16.dp),
            enabled = picked.isNotEmpty() && !busy,
            busy = busy,
        )
    }
}

internal const val MAX_NAME = 64
