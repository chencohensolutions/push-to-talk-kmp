package com.chencohen.ptt.media

import com.chencohen.ptt.messaging.MessageStatus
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

/** How far a photo of a series got: being read, on its way (or waiting for a connection), with the others, or stopped for good. */
enum class PhotoStep { READING, GOING, SENT, FAILED }

/** One photo of a series, by [source], its address in this phone's gallery; or a [film] streamed from its camera, by its item's id. [message] and [item]: where it is, "" until it was read. */
data class SeriesPhoto(val source: String, val message: String = "", val item: String = "", val step: PhotoStep = PhotoStep.READING, val film: Boolean = false)

/**
 * A chat's photo series as its camera shows it. [photos]: what was taken since the camera was opened for a new one, oldest
 * first. [message]: the one that the next photo joins, "" when it starts one. [words]: what goes with the photos.
 */
data class SeriesView(val photos: List<SeriesPhoto> = emptyList(), val message: String = "", val words: String = "", val open: Boolean = false) {
    /** How many photos are in the message the next one joins. */
    val inMessage: Int get() = photos.count { it.message == message && message.isNotEmpty() }
    val sent: Int get() = photos.count { it.step == PhotoStep.SENT }
    val going: Int get() = photos.count { it.step == PhotoStep.READING || it.step == PhotoStep.GOING }
}

/**
 * Photo series (hen, 2026-12-28: "take series of images and each image to upload instantly to the same message"): the first
 * photo sends a message, and each one after joins it. The message takes more while its camera is open, and
 * [OPEN_MS] after that, unless something else was sent to the chat since. A message that is full ([MediaSharing.MAX_ITEMS])
 * is followed by another. All of it on [scope]'s one thread.
 */
class PhotoSeries internal constructor(
    private val store: MessagingStore,
    private val media: MediaSharing,
    private val now: () -> Long,
    private val scope: CoroutineScope,
    private val deliver: suspend (TextMessage) -> Unit,
    /** Deletes my message for everyone. */
    private val delete: suspend (messageId: String) -> Unit,
    /** Gives my message other words. */
    private val write: suspend (messageId: String, words: String) -> Unit,
    /** Tells the chat, live, that more photos are being taken for the message, or no longer. */
    private val tellTaking: suspend (chat: String, messageId: String, taking: Boolean) -> Unit,
    /** The messages that can still grow changed: by chat. */
    private val onGrowing: (Map<String, String>) -> Unit,
) {
    private inner class Series(val chat: String) {
        var message = ""

        /** The last messages I sent to the chat before [message]. */
        var before = emptySet<String>()
        var words = ""
        var open = false
        var photos = emptyList<SeriesPhoto>()

        /** One photo is read at a time, so they join in the order they were taken. */
        val turn = Mutex()
        var saying: Job? = null
        var closing: Job? = null
    }

    private val all = HashMap<String, Series>()
    private val _views = MutableStateFlow<Map<String, SeriesView>>(emptyMap())

    /** Each chat's series: while its message can grow, or its camera is open. */
    val views: StateFlow<Map<String, SeriesView>> = _views.asStateFlow()

    /** The camera opens in [chat]: for a new message, or ([adds]) for more photos in the one that can still grow. [words]: what was in the chat's box. */
    fun open(chat: String, adds: Boolean, words: String) {
        val was = all[chat]?.takeIf { adds }
        if (was == null) all[chat]?.let(::end)
        val series = was ?: Series(chat).also {
            it.words = words
            all[chat] = it
        }
        series.closing?.cancel()
        series.open = true
        look()
        say(series)
    }

    /** The camera closed. */
    fun leave(chat: String) {
        val series = all[chat]?.takeIf { it.open } ?: return
        series.open = false
        series.saying?.cancel()
        series.saying = null
        val message = series.message
        if (message.isNotEmpty()) scope.launch { tellTaking(chat, message, false) }
        series.closing = scope.launch {
            delay(OPEN_MS)
            // What was taken is read first.
            series.turn.withLock { if (all[chat] === series && !series.open) { end(series); look() } }
        }
        look()
    }

    private fun end(series: Series) {
        series.saying?.cancel()
        series.closing?.cancel()
        if (all[series.chat] === series) {
            all.remove(series.chat)
            println("TalkPhotos: a series of ${series.photos.size} ended")
        }
    }

    /**
     * A photo was taken: it is sent, as a message or into the one there is. One that the camera still had when it was left
     * may be the first: it goes with [words], what had been written for it.
     */
    suspend fun take(chat: String, source: String, words: String) {
        val series = all[chat] ?: Series(chat).also {
            it.words = words
            it.open = true
            all[chat] = it
            it.photos += SeriesPhoto(source)
            leave(chat)
            it.photos = emptyList()
        }
        series.photos += SeriesPhoto(source)
        look()
        series.turn.withLock {
            // Taken back before its turn.
            if (series.photos.none { it.source == source }) return
            val joined = series.message.takeIf { it.isNotEmpty() && grows(chat, it) }?.let { id -> media.join(id, source)?.let { id to it.id } }
            // The words go with one message: another one after it has its own.
            if (joined == null && series.photos.any { it.item.isNotEmpty() }) series.words = ""
            val before = lately(chat)
            val at = joined ?: media.prepare(chat, listOf(source), series.words).singleOrNull()?.let { message ->
                series.message = message.id
                series.before = before
                scope.launch { deliver(message) }
                message.id to message.media!!.items.single().id
            }
            series.photos = series.photos.map { p -> if (p.source != source) p else if (at == null) p.copy(step = PhotoStep.FAILED) else p.copy(message = at.first, item = at.second, step = PhotoStep.GOING) }
            look()
            if (joined != null) scope.launch { media.tellJoined(joined.first) } else if (at != null) say(series)
        }
    }

    /**
     * Film [itemId] begins: [put] gives it to the series' message, or (null) to a new one with these words, and says which
     * it is in. It stands with the photos, by its item's id.
     */
    internal suspend fun film(chat: String, itemId: String, put: (into: String?, words: String) -> String) {
        val series = all[chat] ?: run {
            put(null, "")
            return
        }
        series.turn.withLock {
            val into = series.message.takeIf { it.isNotEmpty() && grows(chat, it) && store.message(it)!!.media!!.items.size < MediaSharing.MAX_ITEMS }
            if (into == null) {
                if (series.photos.any { it.item.isNotEmpty() }) series.words = ""
                series.before = lately(chat)
            }
            series.message = put(into, series.words)
            series.photos += SeriesPhoto(itemId, series.message, itemId, PhotoStep.GOING, film = true)
            look()
            if (into == null) say(series)
        }
    }

    private fun lately(chat: String) = store.conversations()[chat].orEmpty().filter { it.outgoing }.takeLast(BEFORE).mapTo(HashSet()) { it.id }

    /** Photo [source] is taken back, for everyone if it went; the last one of its message takes the message with it. */
    suspend fun takeBack(chat: String, source: String) {
        val series = all[chat] ?: return
        val was = series.photos.firstOrNull { it.source == source } ?: return
        series.photos -= was
        look()
        if (was.item.isEmpty()) {
            // Not read yet: it never joins. Being read just now, it leaves as soon as it did.
            series.turn.withLock {}
            val late = store.conversations()[chat].orEmpty().lastOrNull { m -> m.outgoing && m.media?.items.orEmpty().any { media.sourceOf(m.id, it.id) == source } } ?: return
            remove(late.id, late.media!!.items.first { media.sourceOf(late.id, it.id) == source }.id)
        } else remove(was.message, was.item)
        look()
    }

    private suspend fun remove(messageId: String, itemId: String) {
        val items = store.message(messageId)?.media?.items ?: return
        if (items.none { it.id == itemId }) return
        if (items.size > 1) media.removeItem(messageId, itemId) else delete(messageId)
    }

    /** What goes with the photos: with the first one, or put on the message that went. */
    suspend fun write(chat: String, words: String) {
        val series = all[chat] ?: return
        if (series.words == words) return
        series.words = words
        look()
        val message = series.message
        if (message.isNotEmpty()) write.invoke(message, words)
    }

    /** Whether I sent nothing to [chat] since my message [id]. */
    private fun grows(chat: String, id: String): Boolean {
        val message = store.message(id)?.takeIf { !it.deleted && it.status != MessageStatus.FAILED } ?: return false
        // Not by time alone: a message that waits has this phone's time and one that went the server's.
        val before = all[chat]?.before.orEmpty()
        return store.conversations()[chat].orEmpty().none { it.outgoing && it.id != id && it.at >= message.at && it.id !in before }
    }

    /** Something changed in the store: what the cameras and the chats show follows. */
    internal fun look() {
        if (all.isEmpty() && _views.value.isEmpty()) return
        for (series in all.values.toList()) {
            if (series.message.isNotEmpty() && !grows(series.chat, series.message)) {
                series.message = ""
                series.saying?.cancel()
                series.saying = null
            }
            series.photos = series.photos.mapNotNull { p ->
                if (p.item.isEmpty()) return@mapNotNull p
                val message = store.message(p.message)?.takeIf { m -> !m.deleted && m.media?.items.orEmpty().any { it.id == p.item } } ?: return@mapNotNull null
                p.copy(step = step(message, p.item))
            }
            // Its camera is closed and its message can't grow any more.
            if (!series.open && series.message.isEmpty() && series.photos.none { it.item.isEmpty() && it.step == PhotoStep.READING }) end(series)
        }
        val views = all.mapValues { (_, s) -> SeriesView(s.photos, s.message, s.words, s.open) }
        if (views == _views.value) return
        _views.update { views }
        onGrowing(all.filterValues { it.message.isNotEmpty() }.mapValues { it.value.message })
    }

    private fun step(message: TextMessage, item: String): PhotoStep = when {
        message.status == MessageStatus.FAILED || media.refused(message.id, item) -> PhotoStep.FAILED
        message.status == MessageStatus.PENDING || media.joins(message.id, item) -> PhotoStep.GOING
        else -> PhotoStep.SENT
    }

    private fun say(series: Series) {
        if (series.message.isEmpty()) return
        series.saying?.cancel()
        series.saying = scope.launch {
            while (series.open && series.message.isNotEmpty()) {
                tellTaking(series.chat, series.message, true)
                delay(SAY_MS)
            }
        }
    }

    companion object {
        /** The photos and films one message holds; the next one starts a new message. */
        const val MOST = MediaSharing.MAX_ITEMS

        /** How long after its camera closed a series still takes photos ("Add photos" on its message). */
        const val OPEN_MS = 2 * 60_000L

        /** How often the chat is told that more photos are being taken, and how long that holds. */
        const val SAY_MS = 20_000L
        const val SAID_MS = 45_000L

        /** How many of my messages before a series' are remembered: enough for a phone whose clock is minutes behind the server's. */
        private const val BEFORE = 50
    }
}
