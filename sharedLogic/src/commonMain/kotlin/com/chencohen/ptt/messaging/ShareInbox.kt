package com.chencohen.ptt.messaging

/** One file the share extension left for the app ([path] on this phone, [addedAt] ms since 1970). */
class InboxItem(val path: String, val name: String, val size: Long, val addedAt: Long)

/** Where the share extension leaves what it was given (iOS: a folder of the app group); the platform lists and deletes. */
interface InboxFiles {
    fun list(): List<InboxItem>
    fun delete(path: String)
}

/**
 * What was shared to Talk from another app and waits for a chat (docs/screens/share.md, "On iOS"). The extension can only
 * copy files into the app group and can't reach the server or the keys, so the app reads them when it is next open: it
 * lists what is waiting, the user picks a chat, and the files are shared there ([MessagingController.shareMedia], as copies
 * that go up at once and are deleted after). What nobody picked within [MAX_AGE_MS] is dropped, so the folder can't fill up.
 */
class ShareInbox(private val files: InboxFiles, private val now: () -> Long) {
    /** The files waiting, oldest first; empty ones and those left too long are deleted here. */
    fun pending(): List<InboxItem> {
        val all = files.list()
        val (keep, drop) = all.partition { it.size > 0 && now() - it.addedAt <= MAX_AGE_MS }
        drop.forEach { files.delete(it.path) }
        return keep.sortedWith(compareBy({ it.addedAt }, { it.name })).take(MAX_ITEMS * 4)
    }

    /** Paths to share for one go: at most [MAX_ITEMS] of what waits (the rest stay for the next pick). */
    fun batch(): List<InboxItem> = pending().take(MAX_ITEMS)

    /** The user left what waits: all of it is deleted. */
    fun discard() = files.list().forEach { files.delete(it.path) }

    /** Shared to a chat: these are done with. */
    fun done(paths: List<String>) = paths.forEach(files::delete)

    companion object {
        /** Left in the inbox a day at most. */
        const val MAX_AGE_MS = 24L * 60 * 60 * 1000
        const val MAX_ITEMS = 20
    }
}

/** A chat a share can go to. */
class ShareTarget(val chat: String, val name: String, val isGroup: Boolean, val lastAt: Long)

object ShareTargets {
    /** Paired contacts (not blocked) and groups [me] reads, the one written in last first. */
    fun of(state: MessagingState, me: String): List<ShareTarget> {
        val people = ChatPicks.contacts(state.contacts).map { ShareTarget(it.user, it.name, false, state.conversations[it.user]?.lastOrNull()?.at ?: 0L) }
        val teams = state.groups.filter { ChatPicks.canPick(it, me) }.map { ShareTarget(it.chat, it.name, true, state.conversations[it.chat]?.lastOrNull()?.at ?: 0L) }
        return (people + teams).sortedByDescending { it.lastAt }
    }
}
