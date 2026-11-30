package com.chencohen.ptt.messaging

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
class RowLine(val kind: RowLineKind, val last: TextMessage?, val count: Int, val group: Boolean) {
    /** Said in the warning colour (a changed safety number). */
    val warning: Boolean get() = kind == RowLineKind.KEY_CHANGED

    /** For LAST: written by me ("You: …"). */
    val mine: Boolean get() = last?.outgoing == true
}

object ChatList {
    /** Chats as the list shows them: the latest text first, then the newest contacts and groups; invitations aren't rows. */
    fun rows(state: MessagingState, me: String): List<ChatListRow> {
        val contacts = state.contacts.map { ChatListRow(it.user, it, null, state.lastMessages[it.user], state.unread[it.user] ?: 0, state.presence[it.user]?.online == true) to it.addedAt }
        val groups = state.groups.filter { !it.isInvitation(me) }.map { ChatListRow(it.chat, null, it, state.lastMessages[it.chat], state.unread[it.chat] ?: 0, false) to it.createdAt }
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
        contact.blocked -> RowLine(RowLineKind.BLOCKED, null, 0, false)
        contact.changedKey != null -> RowLine(RowLineKind.KEY_CHANGED, null, 0, false)
        !contact.paired -> RowLine(RowLineKind.WAITING, null, 0, false)
        last != null -> RowLine(RowLineKind.LAST, last, 0, false)
        else -> RowLine(RowLineKind.PAIRED, null, 0, false)
    }

    /** What a group's row says under its name: gone, else the last message with who wrote it, else how many read it. */
    fun line(group: Group, last: TextMessage?): RowLine = when {
        group.gone -> RowLine(RowLineKind.GONE, null, 0, true)
        last != null -> RowLine(RowLineKind.LAST, last, 0, true)
        else -> RowLine(RowLineKind.MEMBERS, null, group.readers.size, true)
    }

    /** [row]'s line: its group's or its contact's (null: neither, a row being made). */
    fun lineOf(row: ChatListRow): RowLine? = row.group?.let { line(it, row.last) } ?: row.contact?.let { line(it, row.last) }
}

/** What kind of thing a message is, said in one line ([MessagePreview]). */
enum class PreviewKind { TEXT, DELETED, CALL, BURST, VOICE, CAPTION, PICTURE, VIDEO, FILE }

/**
 * A message in one line (a chat row's, a notification's): its [kind], the clip's [lengthMs] for BURST and VOICE (0: not
 * known yet), and [text] for TEXT (the body) and CAPTION (the media's caption).
 */
class MessagePreview(val kind: PreviewKind, val lengthMs: Long, val text: String) {
    companion object {
        /** Deleted first, then a call, a clip, shared media without words (its caption, else its first item's kind), else the text. */
        fun of(message: TextMessage): MessagePreview {
            if (message.deleted) return MessagePreview(PreviewKind.DELETED, 0, "")
            if (message.call != null) return MessagePreview(PreviewKind.CALL, 0, "")
            message.clip?.let { clip ->
                val length = clip.durationMs.coerceAtLeast(0)
                return MessagePreview(if (clip.kind == ClipKind.BURST) PreviewKind.BURST else PreviewKind.VOICE, length, "")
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

        /**
         * A chat row's and the Talk tab's preview, both apps (refactor step 8, second sweep: Android's way): a call, a
         * burst or a voice message by its kind; anything else, a deleted message and media too, as its body (iOS named
         * deleted messages and media before).
         */
        fun row(message: TextMessage): MessagePreview {
            val preview = of(message)
            return when (preview.kind) {
                PreviewKind.CALL, PreviewKind.BURST, PreviewKind.VOICE -> preview
                else -> MessagePreview(PreviewKind.TEXT, 0, message.body)
            }
        }
    }
}
