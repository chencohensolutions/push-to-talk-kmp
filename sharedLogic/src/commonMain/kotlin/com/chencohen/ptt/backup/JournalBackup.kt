package com.chencohen.ptt.backup

import com.chencohen.ptt.messaging.ApiException
import com.chencohen.ptt.messaging.MessagingApi
import com.chencohen.ptt.messaging.MessagingStore
import com.chencohen.ptt.messaging.TextMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/**
 * This phone's part of keeping the account in the user's Journal (docs/design.md, "Backup into Journal"; 2026-12-25,
 * hen: "keep everything forever and avoid saving an encryption key"). While a Journal is connected, the server is given
 * the key of each picture, video and voice message of this phone's chats, one file at a time, and hands the file over,
 * opened. Nothing is uploaded again. **Without a Journal connected no key leaves the phone.**
 *
 * What was asked for is kept in the store ([BackupMark]) until Journal has it, and after; every other file is asked for
 * at the next look: once connected to the server, a few seconds after a new message, and a few times while files wait.
 */
internal class JournalBackup(
    private val scope: CoroutineScope,
    private val store: MessagingStore,
    private val api: MessagingApi,
    private val files: BackupFiles,
    private val now: () -> Long,
) {
    private val _state = MutableStateFlow(BackupState())
    val state: StateFlow<BackupState> = _state.asStateFlow()

    private val turn = Mutex()
    private var marks: MutableMap<String, BackupMark>? = null
    private var lookedAt = Long.MIN_VALUE / 2

    /** The chats' lists as last looked through: the same object has nothing new. */
    private val seen = mutableMapOf<String, List<TextMessage>>()
    private var soon: Job? = null
    private var again: Job? = null

    /** Connected to the server: a whole look, at most every [LOOK_EVERY]. */
    fun connected() {
        if (now() - lookedAt >= LOOK_EVERY) scope.launch { refresh() }
    }

    /** The chats may have new messages: what they brought goes a few seconds later, together. */
    fun changed(conversations: Map<String, List<TextMessage>>) {
        if (!_state.value.connected || soon?.isActive == true) return
        if (conversations.all { (chat, list) -> seen[chat] === list }) return
        soon = scope.launch {
            delay(SOON)
            tried { turn.withLock { ask(conversations = store.conversations()) } }
            follow()
        }
    }

    /** Asks the server how the backup is, and for all it wasn't asked for yet. */
    suspend fun refresh() {
        tried {
            turn.withLock {
                val status = api.backup()
                lookedAt = now()
                take(status)
                if (status.journal != null) {
                    settle()
                    seen.clear()
                    ask(store.conversations())
                }
            }
        }
        follow()
    }

    /** Only the server's numbers, for the open page as they move. */
    suspend fun glance() = tried { turn.withLock { take(api.backup()) } }

    suspend fun connect(link: JournalLink) {
        act { take(api.connectJournal(link.link)) }
        if (_state.value.error == null) refresh()
    }

    suspend fun disconnect() = act { take(api.disconnectJournal()) }

    suspend fun pause(paused: Boolean) = act { take(api.pauseBackup(paused)) }

    fun clearError() = _state.update { it.copy(error = null) }

    /** Something the user did on the page: its error is shown there. */
    private suspend fun act(block: suspend () -> Unit) {
        _state.update { it.copy(busy = true, error = null) }
        try {
            turn.withLock { block() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("TalkBackup: ${(e as? ApiException)?.code ?: e::class.simpleName}")
            _state.update { it.copy(error = errorOf(e)) }
        } finally {
            _state.update { it.copy(busy = false) }
        }
        follow()
    }

    private suspend fun tried(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            // A server from before backups doesn't know the field; one that lost the Journal says so at the next look.
            when (e.code) {
                UNKNOWN_FIELD -> {
                    lookedAt = now()
                    _state.update { it.copy(unsupported = true) }
                }
                NO_JOURNAL -> _state.update { it.copy(status = it.status?.copy(journal = null), toAsk = 0) }
                else -> println("TalkBackup: ${e.code}")
            }
        } catch (e: Exception) {
            println("TalkBackup: not now (${e::class.simpleName})")
        }
    }

    /** Takes in the server's answer. Connected anew (or to another Journal), every file is asked for again. */
    private fun take(status: BackupStatus) {
        val journal = status.journal
        if (journal != null) {
            val name = "${journal.serverId}/${journal.owner}/${journal.connectedAt}"
            if (store.backupJournal != name) {
                store.clearBackupMarks()
                marks = null
                store.backupJournal = name
            }
        }
        _state.update { it.copy(status = status, unsupported = false, toAsk = if (journal == null) 0 else it.toAsk) }
    }

    private fun marks(): MutableMap<String, BackupMark> = marks ?: store.backupMarks().toMutableMap().also { marks = it }

    private fun mark(id: String, state: BackupFileState) {
        val before = marks()[id]
        val mark = BackupMark(state, (before?.tries ?: 0) + 1, now())
        marks()[id] = mark
        store.putBackupMark(id, mark)
    }

    /** What the server had waiting: saved by now, or no longer known there (then it is asked for again). */
    private suspend fun settle() {
        val waiting = marks().filterValues { it.state == BackupFileState.WAITING }.keys.toList()
        for (ids in waiting.chunked(AT_ONCE)) {
            val states = api.backupStates(ids)
            for (id in ids) {
                val state = states[id]
                if (state == null) {
                    marks().remove(id)
                    store.removeBackupMark(id)
                } else if (state != BackupFileState.WAITING) mark(id, state)
            }
        }
    }

    /** Asks for the files of [conversations] that weren't asked for, the oldest first. */
    private suspend fun ask(conversations: Map<String, List<TextMessage>>) {
        if (_state.value.status?.journal == null) return
        val looked = conversations.filter { (chat, list) -> seen[chat] !== list }
        val left = looked.values.flatten().sortedBy { it.at }.flatMap { files.of(it) }.filter { due(marks()[it.id]) }.distinctBy { it.id }
        var asked = 0
        fun count() = _state.update { it.copy(toAsk = left.size - asked) }
        count()
        for (some in left.chunked(AT_ONCE)) {
            try {
                send(some)
            } catch (e: ApiException) {
                // The server holds as many as it may for one user: the rest go when some of them are in Journal.
                if (e.code != FULL) throw e
                return take(api.backup())
            }
            asked += some.size
            count()
        }
        // Only now: a look that was cut short goes over them again.
        seen.putAll(looked)
        if (left.isNotEmpty()) take(api.backup())
    }

    /** One file the server won't have doesn't keep the others back: they are asked for in halves. */
    private suspend fun send(some: List<BackupFile>) {
        try {
            api.backUpFiles(some).forEach { (id, state) -> mark(id, state) }
        } catch (e: ApiException) {
            if (e.code != INVALID_FILE) throw e
            if (some.size == 1) {
                println("TalkBackup: the server won't take ${some[0].id}")
                return mark(some[0].id, BackupFileState.FAILED)
            }
            send(some.subList(0, some.size / 2))
            send(some.subList(some.size / 2, some.size))
        }
    }

    private fun due(mark: BackupMark?): Boolean = when (mark?.state) {
        null -> true
        BackupFileState.WAITING, BackupFileState.SAVED -> false
        // Gone may be not there yet: a file still on its way up from its sender.
        BackupFileState.GONE, BackupFileState.FAILED -> mark.tries <= RETRIES.size && now() - mark.at >= RETRIES[mark.tries - 1]
    }

    /** While files wait, a few more looks, further and further apart; after that the next connection looks. */
    private fun follow() {
        again?.cancel()
        if (!_state.value.connected || _state.value.waiting == 0) return
        again = scope.launch {
            for (wait in FOLLOW) {
                delay(wait)
                tried {
                    turn.withLock {
                        take(api.backup())
                        if (_state.value.connected) {
                            settle()
                            ask(store.conversations())
                        }
                    }
                }
                if (!_state.value.connected || _state.value.waiting == 0) return@launch
            }
        }
    }

    private fun errorOf(e: Exception): BackupError = when ((e as? ApiException)?.code) {
        null -> if (e is ApiException) BackupError.SERVER else BackupError.OFFLINE
        "INVALID_LINK" -> BackupError.NOT_A_LINK
        "INVALID_CODE" -> BackupError.OLD_LINK
        "RATE_LIMITED" -> BackupError.TOO_MANY
        "JOURNAL_UNREACHABLE" -> BackupError.JOURNAL_UNREACHABLE
        else -> BackupError.SERVER
    }

    companion object {
        /** Files in one call, the server's limit. */
        const val AT_ONCE = 100
        const val LOOK_EVERY = 10L * 60 * 1000
        const val SOON = 5_000L
        private const val MINUTE = 60_000L
        private val FOLLOW = listOf(MINUTE, 2 * MINUTE, 5 * MINUTE, 15 * MINUTE, 30 * MINUTE)

        /** When a file that was gone or failed is asked for again; after these it is left. */
        private val RETRIES = listOf(10 * MINUTE, 60 * MINUTE, 24 * 60 * MINUTE)
        const val UNKNOWN_FIELD = "GRAPHQL_VALIDATION_FAILED"
        const val NO_JOURNAL = "NO_JOURNAL"
        const val INVALID_FILE = "INVALID_FILE"
        const val FULL = "BACKUP_FULL"
    }
}
