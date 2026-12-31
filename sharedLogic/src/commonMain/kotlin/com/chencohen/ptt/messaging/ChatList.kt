package com.chencohen.ptt.messaging

import com.chencohen.ptt.location.ShareEnd

// The Chats and Calls tabs' lists, and what each row says (refactor step 8: Android's home screen and iOS's each worked
// these out on their own).

/** One row of the Chats list: a contact's chat or a group's, with what the row shows. */
class ChatListRow(
    /** The chat's key: the contact's user, or a group's "#id". */
    val chat: String,
    val contact: Contact?,
    val group: Group?,
    val last: TextMessage?,
    val unread: Int,
    val online: Boolean,
    /** In a group, who wrote [last] as this phone names them (ChatNames.user: their contact's name, else the user name). */
    val lastAuthor: String?,
)

/** What a chat row says under its name ([RowLine]). */
enum class RowLineKind {
    /** I blocked them. */
    BLOCKED,

    /** Their safety number changed and isn't accepted yet: said as a warning. */
    KEY_CHANGED,

    /** The pair isn't confirmed yet. */
    WAITING,

    /** The last message ([RowLine.last]): "You: …" when mine, a group's "author: …". */
    LAST,

    /** Paired, nothing written yet. */
    PAIRED,

    /** A group that is deleted, or that I left or was taken out of. */
    GONE,

    /** A group with nothing written yet: its [RowLine.count] members. */
    MEMBERS,
}

/**
 * A chat row's line: its [kind], the [last] message for LAST, the members' [count] for MEMBERS; [group]: a group's row
 * (its LAST says who wrote it).
 */
class RowLine(val kind: RowLineKind, val last: TextMessage?, val count: Int, val group: Boolean, val author: String?) {
    /** Said in the warning colour (a changed safety number). */
    val warning: Boolean get() = kind == RowLineKind.KEY_CHANGED

    /** For LAST: written by me ("You: …"). */
    val mine: Boolean get() = last?.outgoing == true
}

object ChatList {
    /** Chats as the list shows them: the latest text first, then the newest contacts and groups; invitations aren't rows. */
    fun rows(state: MessagingState, me: String): List<ChatListRow> {
        val contacts = state.contacts.map { ChatListRow(it.user, it, null, state.lastMessages[it.user], state.unread[it.user] ?: 0, state.presence[it.user]?.online == true, null) to it.addedAt }
        val groups = state.groups.filter { !it.isInvitation(me) }.map {
            val last = state.lastMessages[it.chat]
            ChatListRow(it.chat, null, it, last, state.unread[it.chat] ?: 0, false, last?.author?.let { a -> ChatNames.user(state, a) }) to it.createdAt
        }
        return (contacts + groups)
            .sortedWith(compareByDescending<Pair<ChatListRow, Long>> { it.first.last?.at ?: 0L }.thenByDescending { it.second })
            .map { it.first }
    }

    /** The groups [me] is invited to and hasn't joined: a card each on Chats. */
    fun invitations(state: MessagingState, me: String): List<Group> = state.groups.filter { it.isInvitation(me) }

    /** The Calls tab: every call entry in every chat, the newest first. */
    fun calls(state: MessagingState): List<TextMessage> =
        state.conversations.values.flatten().filter { it.call != null }.sortedByDescending { it.at }

    /** An unread count as its badge says it: at most "99+". */
    fun badge(unread: Int): String = if (unread > 99) "99+" else unread.toString()

    /** What a contact's row says under the name: what is wrong first (blocked, a changed key, not confirmed), else the last message, else Paired. */
    fun line(contact: Contact, last: TextMessage?): RowLine = when {
        contact.blocked -> RowLine(RowLineKind.BLOCKED, null, 0, false, null)
        contact.changedKey != null -> RowLine(RowLineKind.KEY_CHANGED, null, 0, false, null)
        !contact.paired -> RowLine(RowLineKind.WAITING, null, 0, false, null)
        last != null -> RowLine(RowLineKind.LAST, last, 0, false, null)
        else -> RowLine(RowLineKind.PAIRED, null, 0, false, null)
    }

    /**
     * What a group's row says under its name: gone, else the last message with who wrote it ([author], as this phone
     * names them; null: the message's user name), else how many read it.
     */
    fun line(group: Group, last: TextMessage?, author: String?): RowLine = when {
        group.gone -> RowLine(RowLineKind.GONE, null, 0, true, null)
        last != null -> RowLine(RowLineKind.LAST, last, 0, true, author ?: last.author)
        else -> RowLine(RowLineKind.MEMBERS, null, group.readers.size, true, null)
    }

    /** [row]'s line: its group's or its contact's (null: neither, a row being made). */
    fun lineOf(row: ChatListRow): RowLine? = row.group?.let { line(it, row.last, row.lastAuthor) } ?: row.contact?.let { line(it, row.last) }
}

/** What kind of thing a message is, said in one line ([MessagePreview]). */
enum class PreviewKind { TEXT, DELETED, CALL, BURST, VOICE, CAPTION, PICTURE, VIDEO, FILE, PRIVATE, LOCATION }

/**
 * A message in one line (a chat row's, a notification's): its [kind], the clip's [lengthMs] for BURST and VOICE (0: not
 * known yet), LOCATION's how long it goes on live (0: not live, or until what [ends] says), and [text] for TEXT (the body) and CAPTION (the media's caption).
 */
class MessagePreview(val kind: PreviewKind, val lengthMs: Long, val text: String, val ends: ShareEnd = ShareEnd.TIME) {
    companion object {
        /**
         * Deleted first, then a call, a clip, shared media without words (its caption, else its first item's kind), else
         * the text. A chat row's and the Talk tab's preview too, both apps (2026-11-30, hen: a deleted message and a
         * picture without words say so, "Message deleted", "Picture", as iOS did; the second sweep's body-only rule left
         * them blank).
         */
        fun of(message: TextMessage): MessagePreview {
            if (message.deleted) return MessagePreview(PreviewKind.DELETED, 0, "")
            // Covered (PrivateMessages): only that it is one.
            if (message.covered) return MessagePreview(PreviewKind.PRIVATE, 0, "")
            if (message.call != null) return MessagePreview(PreviewKind.CALL, 0, "")
            message.clip?.let { clip ->
                val length = clip.durationMs.coerceAtLeast(0)
                return MessagePreview(if (clip.kind == ClipKind.BURST) PreviewKind.BURST else PreviewKind.VOICE, length, "")
            }
            // Live: its [lengthMs] is how long it was to go on.
            message.location?.let {
                val live = it.wasLive && it.endedAt == 0L
                return MessagePreview(PreviewKind.LOCATION, if (live && it.ends == ShareEnd.TIME) it.until - it.since else 0, "", if (live) it.ends else ShareEnd.TIME)
            }
            val media = message.media
            if (media != null && message.body.isEmpty()) {
                if (media.caption.isNotEmpty()) return MessagePreview(PreviewKind.CAPTION, 0, media.caption)
                return when (media.items.firstOrNull()?.kind ?: MediaKind.IMAGE) {
                    MediaKind.IMAGE -> MessagePreview(PreviewKind.PICTURE, 0, "")
                    MediaKind.VIDEO -> MessagePreview(PreviewKind.VIDEO, 0, "")
                    else -> MessagePreview(PreviewKind.FILE, 0, "")
                }
            }
            return MessagePreview(PreviewKind.TEXT, 0, message.body)
        }
    }
}
