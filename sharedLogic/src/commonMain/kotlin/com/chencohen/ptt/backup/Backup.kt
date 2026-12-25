package com.chencohen.ptt.backup

import kotlinx.serialization.Serializable

// The account kept in the user's own Journal (docs/design.md, "Backup into Journal"; hen, 2026-12-25): what the server
// says of it, and a file as this phone asks for it.

/** Why files wait on the server ([BackupStatus.problem]). */
enum class BackupProblem {
    /** The Journal server doesn't answer; the Talk server tries again by itself. */
    UNREACHABLE,

    /** Talk was disconnected in Journal: connect it again. */
    DISCONNECTED,

    /** The Journal server's disk is full. */
    NO_SPACE,

    /** The Journal server answers with errors; the Talk server tries again by itself. */
    JOURNAL_ERROR,
}

/** The Journal connected: its user's name there, its server's id, and since when (milliseconds since 1970). */
data class BackupJournal(val owner: String, val serverId: String, val connectedAt: Long)

/** The server's `backup`. */
data class BackupStatus(
    /** Null: no Journal is connected, and no key goes to the server. */
    val journal: BackupJournal? = null,
    val paused: Boolean = false,
    /** Files the server has the keys of and Journal doesn't have yet. */
    val waiting: Int = 0,
    val saved: Int = 0,
    /** Files that were gone from the server, and ones that couldn't be opened or that Journal won't take. */
    val gone: Int = 0,
    val failed: Int = 0,
    val lastSavedAt: Long? = null,
    val problem: BackupProblem? = null,
)

/** What went wrong with something done on the Backup page. */
enum class BackupError {
    /** Not a link the Journal app makes. */
    NOT_A_LINK,

    /** Its code was used, or is older than 10 minutes. */
    OLD_LINK,

    /** Too many links that didn't work: wait a minute. */
    TOO_MANY,

    /** The Talk server can't reach that Journal server. */
    JOURNAL_UNREACHABLE,

    /** The Talk server didn't answer. */
    OFFLINE,

    /** The Talk server answered with an error. */
    SERVER,
}

/** Settings › Backup, as its page shows it. */
data class BackupState(
    /** The server's last answer; null until it answered. */
    val status: BackupStatus? = null,
    /** The server is from before backups. */
    val unsupported: Boolean = false,
    /** Files of this phone's chats the server hasn't been asked for yet. */
    val toAsk: Int = 0,
    /** Connecting, disconnecting or pausing now. */
    val busy: Boolean = false,
    val error: BackupError? = null,
) {
    val connected: Boolean get() = status?.journal != null

    /** All that isn't in Journal yet, as far as this phone knows. */
    val waiting: Int get() = (status?.waiting ?: 0) + toAsk
}

/** How far the server is with a file. */
enum class BackupFileState { WAITING, SAVED, GONE, FAILED }

/** A file of a message to back up (the server's `BackupFileInput`), with its own key. */
internal class BackupFile(
    val messageId: String,
    /** Its place among the message's files. */
    val item: Int,
    val blob: String,
    val voice: Boolean,
    /** The key of this one file, never the message's or the chat's. */
    val key: ByteArray,
    val fileName: String,
    val mimeType: String,
    val kind: Kind,
    /** When it was taken; 0: not known. */
    val takenAt: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0,
    /** For a preview that shows the whole of its original: that original, which takes its place in Journal. */
    val previewOf: Original? = null,
    val chat: String,
    val chatName: String,
    val from: String,
    val fromName: String,
    val mine: Boolean,
    val sentAt: Long,
    val caption: String = "",
) {
    enum class Kind { PHOTO, VIDEO, AUDIO }

    class Original(val sha256: String, val size: Long, val fileName: String)

    /** Its id at the server. */
    val id: String get() = "$messageId/$blob"
}

/** What this phone keeps of a file it asked for: [state], and for one that didn't work how often and when it was asked. */
@Serializable
internal data class BackupMark(val state: BackupFileState, val tries: Int = 1, val at: Long = 0)

/** The link the Journal app makes to let Talk in: `ptt://journal?code=…&id=…&key=…&address=…&user=…`. */
data class JournalLink(
    /** The whole link, which the server is given. */
    val link: String,
    /** The user's name in that Journal, as the link says; asked about before connecting. */
    val user: String,
    /** The Journal server's id, as the link says. */
    val serverId: String,
) {
    companion object {
        private const val START = "ptt://journal?"

        fun parse(text: String): JournalLink? {
            val link = text.trim()
            if (!link.startsWith(START) || link.length > 4_000 || link.any { it.isWhitespace() }) return null
            val fields = link.substring(START.length).split('&').mapNotNull { part ->
                val eq = part.indexOf('=')
                if (eq <= 0) null else part.substring(0, eq) to com.chencohen.ptt.AppLinks.percentDecode(part.substring(eq + 1))
            }
            fun field(name: String) = fields.firstOrNull { it.first == name }?.second.orEmpty()
            if (field("code").isEmpty() || field("id").isEmpty() || field("address").isEmpty()) return null
            return JournalLink(link, field("user").filter { !it.isISOControl() }.take(80), field("id").take(80))
        }
    }
}
