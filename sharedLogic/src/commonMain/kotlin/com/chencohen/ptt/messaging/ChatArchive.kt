package com.chencohen.ptt.messaging

/**
 * Archived chats on the Talk screen (2026-12-16, hen: "i want to be able to archive users in talk list"; option A of
 * project files chat-list-archive/). A long press on a face, or the chat's page, moves it to the archive: off the list,
 * behind the "Archive · n" pill at its end, on its own page. The archive hides and never silences: a message, a push
 * or a call in the chat, theirs or mine, brings it back to the list by itself, so a push always reaches me. This phone
 * only ([TalkSettings.archived]: the chat and when it was archived).
 */
object ChatArchive {
    /**
     * [chat] is in the archive: archived at [archivedAt] (null: never), and nothing newer happened in it since
     * ([lastAt]: its latest message's time, a push's or a call's record included; null: none).
     */
    fun isArchived(archivedAt: Long?, lastAt: Long?): Boolean = archivedAt != null && (lastAt == null || lastAt <= archivedAt)

    /** The chats of [latestFirst] in the archive, in the same order ([lastAt]: each one's latest message's time). */
    fun archived(archived: Map<String, Long>, latestFirst: List<String>, lastAt: (String) -> Long?): List<String> =
        latestFirst.filter { isArchived(archived[it], lastAt(it)) }

    /**
     * [chat] moved to the archive at [now] ([on]), or back to the list. Entries a newer message has already brought back
     * are dropped on the way ([lastAt]), so the map keeps only what is in the archive.
     */
    fun with(archived: Map<String, Long>, chat: String, on: Boolean, now: Long, lastAt: (String) -> Long?): Map<String, Long> {
        val kept = archived.filter { (c, at) -> c != chat && isArchived(at, lastAt(c)) }
        // A message from the same millisecond as now would bring it straight back: it is archived as of its latest one.
        return if (on) kept + (chat to maxOf(now, lastAt(chat) ?: 0L)) else kept
    }

    /**
     * An archived chat whose last message went from [before] to [now] comes back to the list: a new message, push or
     * call, theirs or mine, whatever its clock says (one from a phone whose clock is behind still counts). Not when it
     * only changed (read, edited, a reaction: the same id).
     */
    fun cameBack(before: TextMessage?, now: TextMessage?): Boolean = now != null && now.id != before?.id

    /** The pill at the list's end: shown only while the archive holds a chat; up to [faces] of them on it, the latest first. */
    fun pillFaces(archivedLatestFirst: List<String>, faces: Int): List<String> = archivedLatestFirst.take(faces)
}
