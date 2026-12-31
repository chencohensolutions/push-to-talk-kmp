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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.Contact
import com.chencohen.ptt.messaging.PairingError
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType

// The pieces the contact screens share (docs/screens/contacts.md): the letter circle and a contact's row.

/**
 * [user]'s face: their picture when they have one (2026-11-24, hen: an illustrated face on a clear background; cut by a
 * circle since 2026-12-15, Faces.circled), else [name]'s first letter in a Raised circle.
 */
@Composable
internal fun Avatar(user: String, size: Dp = 48.dp, name: String = user) {
    val face = com.chencohen.ptt.ui.face.faceOf(user)
    if (face != null) {
        androidx.compose.foundation.Image(face, name, contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.size(size))
        return
    }
    // Their colour in a chat with one chosen (2026-11-27, hen: "respect colors also in the avatar in the header"); the
    // raised page colour otherwise.
    Box(Modifier.size(size).clip(CircleShape).background(LibraryColors.Theirs), contentAlignment = Alignment.Center) {
        val letter = com.chencohen.ptt.messaging.FaceLetter.of(name)
        if (letter != null) {
            Text(letter.toString(), color = LibraryColors.OnTheirs, fontSize = (size.value * 0.4f).sp, fontWeight = FontWeight.Bold)
        } else {
            Icon(LibraryIcons.Person, null, tint = LibraryColors.Muted, modifier = Modifier.size(size / 2))
        }
    }
}

/**
 * A contact in Chats or New chat: the letter, the name, and one line under it: what is wrong first (blocked, a
 * changed safety number in orange, not confirmed yet), else the last test message, else "Paired".
 */
@Composable
internal fun ContactRow(contact: Contact, last: TextMessage?, unread: Int = 0, openSafety: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        com.chencohen.ptt.ui.talk.HearFace(contact.user, 48.dp) { Avatar(contact.user) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            // The name they gave, with the user name the server knows them by: two people may both be "Dana".
            Text(com.chencohen.ptt.messaging.ChatNames.title(contact), color = LibraryColors.OnBackground, style = LibraryType.RowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val line = com.chencohen.ptt.messaging.ChatList.line(contact, last)
            Text(
                rowLineText(line),
                color = if (line.warning) LibraryColors.Warning else LibraryColors.Muted,
                style = LibraryType.Caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (unread > 0) {
            // Unread texts: Ink's count, Signal's dot.
            Box(Modifier.padding(end = 8.dp).background(LibraryColors.Inverse, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp)) {
                Text(com.chencohen.ptt.messaging.ChatList.badge(unread), color = LibraryColors.OnInverse, style = LibraryType.Small)
            }
        }
        // A shield only when their safety number isn't verified (2026-11-26, hen: "show only when not verified"); a
        // tap opens it. A changed one says so in the line above already.
        if (contact.paired && !contact.blocked && !contact.verified && contact.changedKey == null) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).then(if (openSafety != null) Modifier.clickable(role = Role.Button, onClick = openSafety) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Icon(LibraryIcons.Shield, stringResource(R.string.contact_safety_unverified), tint = LibraryColors.Warning, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** What a pairing error says, in the screens' words. */
@Composable
internal fun pairingErrorText(error: PairingError): String = stringResource(
    when (error) {
        PairingError.NOT_A_CODE -> R.string.pair_error_not_a_code
        PairingError.NEWER_VERSION -> R.string.pair_error_newer_version
        PairingError.OWN_CODE -> R.string.pair_error_own_code
        PairingError.OTHER_SERVER -> R.string.pair_error_other_server
        PairingError.EXPIRED -> R.string.pair_error_expired
        PairingError.KEYS_DIFFER -> R.string.pair_error_keys_differ
        PairingError.NO_DEVICES -> R.string.pair_error_no_devices
        PairingError.BLOCKED -> R.string.pair_error_blocked
        PairingError.NOT_FOUND -> R.string.pair_error_not_found
        PairingError.RATE_LIMITED -> R.string.pair_error_rate_limited
        PairingError.NOT_READY -> R.string.pair_error_not_ready
        PairingError.UNREACHABLE -> R.string.pair_error_unreachable
        PairingError.INVITE_FOR_SOMEONE_ELSE -> R.string.pair_error_invite_someone_else
        PairingError.INVALID_EMAIL -> R.string.pair_error_invalid_email
        PairingError.INVITES_OFF -> R.string.pair_error_invites_off
    },
)

/**
 * The preview line of a message in Chats and the Talk tab (MessagePreview.of, shared, both apps): a call's line, what
 * kind of clip it is, "Message deleted", media without words by its caption or its kind, else its body.
 */
@Composable
internal fun previewOf(message: com.chencohen.ptt.messaging.TextMessage): String {
    val preview = com.chencohen.ptt.messaging.MessagePreview.of(message)
    val length = preview.lengthMs.takeIf { it > 0 }?.let { com.chencohen.ptt.ui.talk.clipLength(it) }
    return when (preview.kind) {
        com.chencohen.ptt.messaging.PreviewKind.CALL -> com.chencohen.ptt.ui.calls.callLine(message)
        com.chencohen.ptt.messaging.PreviewKind.BURST -> if (length != null) stringResource(R.string.chats_burst_length, length) else stringResource(R.string.chats_burst)
        com.chencohen.ptt.messaging.PreviewKind.VOICE -> if (length != null) stringResource(R.string.chats_voice_length, length) else stringResource(R.string.chats_voice)
        com.chencohen.ptt.messaging.PreviewKind.DELETED -> stringResource(R.string.chat_deleted)
        com.chencohen.ptt.messaging.PreviewKind.PRIVATE -> stringResource(R.string.chat_private_message)
        com.chencohen.ptt.messaging.PreviewKind.PICTURE -> stringResource(R.string.media_picture)
        com.chencohen.ptt.messaging.PreviewKind.VIDEO -> stringResource(R.string.media_video)
        com.chencohen.ptt.messaging.PreviewKind.FILE -> stringResource(R.string.media_file)
        com.chencohen.ptt.messaging.PreviewKind.LOCATION -> com.chencohen.ptt.ui.location.locationPreview(androidx.compose.ui.platform.LocalResources.current, preview.lengthMs, preview.ends)
        com.chencohen.ptt.messaging.PreviewKind.TEXT, com.chencohen.ptt.messaging.PreviewKind.CAPTION -> preview.text
    }
}

/** A chat row's line (ChatList.line) in words: "You: …", a group's "author: …", or what is wrong first. */
@Composable
internal fun rowLineText(line: com.chencohen.ptt.messaging.RowLine): String = when (line.kind) {
    com.chencohen.ptt.messaging.RowLineKind.BLOCKED -> stringResource(R.string.chats_blocked)
    com.chencohen.ptt.messaging.RowLineKind.KEY_CHANGED -> stringResource(R.string.chats_key_changed)
    com.chencohen.ptt.messaging.RowLineKind.WAITING -> stringResource(R.string.chats_waiting)
    com.chencohen.ptt.messaging.RowLineKind.PAIRED -> stringResource(R.string.chats_paired)
    com.chencohen.ptt.messaging.RowLineKind.GONE -> stringResource(R.string.group_gone_short)
    com.chencohen.ptt.messaging.RowLineKind.MEMBERS -> stringResource(R.string.group_members_count, line.count)
    com.chencohen.ptt.messaging.RowLineKind.LAST -> {
        val last = line.last!!
        val preview = previewOf(last)
        when {
            line.mine -> stringResource(R.string.chats_you, preview)
            line.group -> "${line.author.orEmpty()}: $preview"
            else -> preview
        }
    }
}
