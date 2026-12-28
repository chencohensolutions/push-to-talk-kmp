package com.chencohen.ptt.media.live

import com.chencohen.ptt.film.FilmMessage
import com.chencohen.ptt.film.FilmPlace
import com.chencohen.ptt.film.LiveMp4
import com.chencohen.ptt.media.MediaCrypto
import com.chencohen.ptt.media.MediaFiles
import com.chencohen.ptt.media.MediaSharing
import com.chencohen.ptt.media.OriginalStream
import com.chencohen.ptt.media.PhotoSeries
import com.chencohen.ptt.media.PreviewSpec
import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.Content
import com.chencohen.ptt.messaging.EditContent
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.LiveContent
import com.chencohen.ptt.messaging.MediaContent
import com.chencohen.ptt.messaging.MediaHdr
import com.chencohen.ptt.messaging.MediaKind
import com.chencohen.ptt.messaging.MessageStatus
import com.chencohen.ptt.messaging.MessagingStore
import com.chencohen.ptt.messaging.PartContent
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.messaging.WatchingContent
import com.chencohen.ptt.talk.BlobApi
import com.chencohen.ptt.talk.BlobException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The live films of this phone's chats: those it films ([begin]) and those it watches ([watch]). A film is a message with a
 * video whose clip grows. The message goes once the server has the film's first part, so whoever gets it can play it; when
 * filming ends an edit of its item says how long it is, and later that the original can be asked for. All of it on
 * [scope]'s one thread.
 */
class LiveFilms internal constructor(
    private val store: MessagingStore,
    private val media: MediaSharing,
    private val files: MediaFiles,
    private val blobs: BlobApi,
    private val random: Random,
    private val now: () -> Long,
    private val newId: () -> String,
    private val scope: CoroutineScope,
    private val screens: (chat: String) -> List<Int>,
    private val publish: () -> Unit,
    /** Sends a kept message, as any. */
    private val deliver: suspend (TextMessage) -> Unit,
    private val send: suspend (chat: String, content: Content) -> Unit,
    /** Filming ended and the rest of the film still goes up, or no longer. */
    private val onLeft: (messageId: String, left: Boolean) -> Unit = { _, _ -> },
    /** Tells the chat of a film watched here where in it this phone is. */
    private val tellWatching: suspend (chat: String, watching: WatchingContent) -> Unit = { _, _ -> },
    private val nameOf: (user: String) -> String = { it },
) {
    /** The films being sent, by their item's id: while filming, and after it until the server has all. */
    private val going = HashMap<String, LiveFilm>()

    private val _filming = MutableStateFlow<Map<String, LiveFilm>>(emptyMap())

    /** The films this phone sends now, by their item's id. */
    val filming: StateFlow<Map<String, LiveFilm>> = _filming.asStateFlow()

    /** The photo series, whose message a film can join; set once both are made. */
    internal var series: PhotoSeries? = null

    init {
        media.notYet = { itemId -> waitsItem(itemId) }
        media.onRemoved = ::droppedItem
    }

    /** What a film is, as its camera begins it. [width] and [height]: of the live picture, upright. [words]: the message that goes with it, "" with none. */
    class Look(val width: Int, val height: Int, val hdr: Boolean, val startedAt: Long, val offsetMin: Int, val place: FilmPlace?, val words: String = "")

    /**
     * Begins a film in [chat]: [header] is the beginning of its file. [most]: the best quality to send it in, in bits a second.
     * [joins]: filmed from the photo series' camera: it joins the series' message, or starts it (hen, 2026-12-28).
     */
    fun begin(chat: String, look: Look, header: ByteArray, most: Int = LiveSpeed.LEVELS.first(), joins: Boolean = false): LiveFilm {
        val id = newId()
        val itemId = newId()
        val key = random.nextBytes(MediaCrypto.KEY_BYTES)
        val film = media.blobId().let { LiveSend.Blob(it, MediaCrypto.partKey(key, it, MediaCrypto.Part.CLIP)) }
        val index = media.blobId().let { LiveSend.Blob(it, MediaCrypto.partKey(key, it, MediaCrypto.Part.LIVE_INDEX)) }
        val group = Group.idOf(chat)
        val live = LiveFilm(id, itemId, chat, LiveViewers(look.startedAt, now, nameOf)) { scope.launch { going[itemId]?.let { onLeft(it.messageId, true) } } }
        live.sending = LiveSend(film, index, blobs, files, chat.takeIf { group == null }, group, now, scope) { size, lastsMs -> ended(live, size, lastsMs, cut = false) }
        // At once: the parts may come before this phone gets to the rest.
        live.sending.begin(header, look.startedAt)
        live.sending.most(most)
        scope.launch {
            val item = AttachmentContent(
                id = itemId, kind = MediaKind.VIDEO, key = key, mime = "video/mp4", width = look.width, height = look.height,
                takenAt = look.startedAt, takenOffsetMin = look.offsetMin, hasPlace = look.place != null,
                latE7 = look.place?.let { (it.latitude * 1e7).roundToInt() } ?: 0, lonE7 = look.place?.let { (it.longitude * 1e7).roundToInt() } ?: 0,
                clip = PartContent(film.id, width = look.width, height = look.height, mime = "video/mp4", hdr = if (look.hdr) MediaHdr.HLG else 0, growing = true),
                live = LiveContent(PartContent(index.id), look.startedAt),
            )
            // Known before the message holds it: it waits until there is something to play.
            going[itemId] = live
            _filming.update { it + (itemId to live) }
            fun put(into: String?, words: String): String {
                val there = into?.let { store.message(it) }
                if (there != null) {
                    live.messageId = there.id
                    media.addJoined(there, item)
                } else {
                    val at = now()
                    val shared = MediaContent(id, at, FilmMessage.sent(words), listOf(item), keepDays = MediaContent.FOREVER)
                    store.putMessage(TextMessage(id, chat, outgoing = true, body = MediaSharing.fallback(shared), at = at, status = MessageStatus.PENDING, media = shared, secret = media.takePrivate(chat)))
                }
                store.putMediaSource(live.messageId, itemId + STATE, GOING)
                return live.messageId
            }
            val sharing = series?.takeIf { joins }
            if (sharing != null) sharing.film(chat, itemId, ::put) else put(null, look.words)
            publish()
            launch { watchRefusal(live) }
            // Its first picture, to stand for it, then the message as soon as there is something to play.
            val first = live.first.await()
            val stills = runCatching { media.preparer?.still(header + first) { PreviewSpec.widths(screens(chat), it) } }.getOrNull().orEmpty()
            change(live.messageId, itemId) { it.copy(previews = stills.map { p -> media.sealPreview(key, p) }) }
            publish()
            val state = live.state.first { it.playable || it.done || it.refused != null }
            val good = state.playable || state.done
            val message = store.message(live.messageId) ?: return@launch
            if (!good && message.media!!.items.size > 1) {
                // Nothing of it ever went: the photos beside it go without it.
                media.dropJoined(message, itemId)
                store.removeMediaSource(message.id, itemId + STATE)
                gone(itemId)
            } else if (!good) return@launch fail(message)
            // The message it joined goes by itself, and what joined it follows ([MediaSharing.went]).
            if (message.id == id) store.message(id)?.let { deliver(it) } else media.tellJoined(message.id)
        }
        return live
    }

    private fun fail(message: TextMessage) {
        store.putMessage(message.copy(status = MessageStatus.FAILED))
        publish()
    }

    /** A film [messageId] began with can't be played yet by whoever the message would reach: [begin] sends it once it can. */
    internal fun waits(messageId: String): Boolean = store.message(messageId)?.media?.items?.firstOrNull()?.let { waitsItem(it.id) } == true

    private fun waitsItem(itemId: String): Boolean = going[itemId]?.state?.value?.let { !it.playable && !it.done } == true

    private suspend fun watchRefusal(live: LiveFilm) {
        val state = live.state.first { it.refused != null || it.done }
        if (state.refused != null) ended(live, 0, live.filmedMs, cut = true)
    }

    /** Everything is on the server, or ([cut]) it takes no more: the film is an ordinary video now. */
    private suspend fun ended(live: LiveFilm, size: Long, lastsMs: Long, cut: Boolean) {
        change(live.messageId, live.itemId) { it.over(now(), lastsMs, size, cut) }
        store.putMediaSource(live.messageId, live.itemId + STATE, TO_TELL)
        gone(live.itemId)
        publish()
        tell(live.messageId)
    }

    private fun AttachmentContent.over(at: Long, lastsMs: Long, size: Long, cut: Boolean): AttachmentContent {
        val live = live ?: return this
        if (live.endedAt != 0L) return this
        return copy(
            durationMs = lastsMs, live = live.copy(endedAt = maxOf(at, 1), cut = cut),
            clip = if (cut) clip else clip?.copy(size = size, growing = false),
        )
    }

    /** The original of film [live] is whole, at [source] on this phone: whoever saw the film can ask for it, as of any video. */
    suspend fun original(live: LiveFilm, source: String) {
        val read = media.preparer?.prepare(source) { emptyList() } ?: return
        store.putMediaSource(live.messageId, live.itemId, source)
        val told = change(live.messageId, live.itemId) {
            it.copy(sha256 = read.sha256, size = read.size, mime = read.mime, name = read.name.take(MediaSharing.MAX_NAME), width = read.width, height = read.height)
        } ?: return
        publish()
        // While the rest of the film still goes up, its end tells this too.
        if (going[live.itemId] != null) return
        store.putMediaSource(live.messageId, live.itemId + STATE, TO_TELL)
        tell(told.id)
    }

    private fun change(messageId: String, itemId: String, to: (AttachmentContent) -> AttachmentContent): TextMessage? {
        val message = store.message(messageId) ?: return null
        val shared = message.media ?: return null
        return message.copy(media = shared.copy(items = shared.items.map { if (it.id == itemId) to(it) else it })).also { store.putMessage(it) }
    }

    /** Tells the chat what became of film [messageId], once its message went; kept to be told until it did. */
    internal suspend fun tell(messageId: String) {
        for (item in store.message(messageId)?.media?.items.orEmpty()) if (item.live != null) tellOf(messageId, item.id)
    }

    private suspend fun tellOf(messageId: String, itemId: String) {
        if (store.mediaSource(messageId, itemId + STATE) != TO_TELL) return
        // It joined a message, and the chat doesn't know of it yet.
        if (media.joins(messageId, itemId)) media.tellJoined(messageId)
        if (media.joins(messageId, itemId)) return
        val message = store.message(messageId) ?: return
        val item = message.media?.items?.firstOrNull { it.id == itemId } ?: return
        if (message.status == MessageStatus.PENDING || message.status == MessageStatus.FAILED) return
        try {
            send(message.user, Content(edit = EditContent(messageId, editedAt = now(), item = item)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("TalkFilm: the end of $messageId not told yet: $e")
            return
        }
        if (store.message(messageId)?.media?.items?.firstOrNull { it.id == item.id } == item) store.removeMediaSource(messageId, item.id + STATE)
    }

    /**
     * Once connected: what wasn't told yet, and the films the app went away in the middle of. Such a one ends where the server
     * has it: this phone no longer knows where the rest of it goes.
     */
    internal suspend fun finishLeft() {
        for (message in store.messages()) {
            if (!message.outgoing || message.deleted) continue
            for (item in message.media?.items.orEmpty()) {
                if (item.live == null || item.id in going) continue
                when (store.mediaSource(message.id, item.id + STATE)) {
                    TO_TELL -> tellOf(message.id, item.id)
                    GOING -> cutOff(message, item)
                }
            }
        }
    }

    private suspend fun cutOff(message: TextMessage, item: AttachmentContent) {
        val group = Group.idOf(message.user)
        val clip = item.clip ?: return
        val index = item.live?.index ?: return
        var there = false
        for (blob in listOf(clip.blob, index.blob)) {
            try {
                val state = blobs.state(blob) ?: return
                if (!state.complete) blobs.putLive(blob, message.user.takeIf { group == null }, group, state.size, ByteArray(0), last = true)
                there = there || state.size > 0
            } catch (e: CancellationException) {
                throw e
            } catch (e: BlobException) {
                if (e.status !in listOf(403, 404, 413, 507)) return
            } catch (_: Exception) {
                return // Tried again on the next connection.
            }
        }
        files.dropGrowing(clip.blob)
        change(message.id, item.id) { it.over(now(), 0, 0, cut = true) }
        store.putMediaSource(message.id, item.id + STATE, TO_TELL)
        val kept = store.message(message.id)
        if (!there && kept != null && kept.media!!.items.size > 1 && (kept.status == MessageStatus.PENDING || media.joins(message.id, item.id))) {
            // Nothing of it ever went, and what is beside it goes without it.
            media.dropJoined(kept, item.id)
            store.removeMediaSource(message.id, item.id + STATE)
            publish()
            return
        }
        // Nothing of it ever went: there is no message to send.
        if (!there && kept != null && kept.status == MessageStatus.PENDING) fail(kept) else publish()
        tell(message.id)
    }

    /** Message [messageId] was deleted. */
    internal fun dropped(messageId: String) {
        for (live in going.values.filter { it.messageId == messageId }) gone(live.itemId)?.sending?.cancel()
    }

    /** Film [itemId] was taken out of its message. */
    internal fun droppedItem(itemId: String) {
        gone(itemId)?.sending?.cancel()
    }

    private fun gone(itemId: String): LiveFilm? {
        _filming.update { it - itemId }
        val live = going.remove(itemId) ?: return null
        onLeft(live.messageId, false)
        return live
    }

    /** The rest of the films whose filming ended isn't sent (the sending notification's Stop): they end where the server has them. */
    internal suspend fun stopLeft() {
        for (live in going.values.filter { it.over }) {
            droppedItem(live.itemId)
            val message = store.message(live.messageId) ?: continue
            cutOff(message, message.media?.items?.firstOrNull { it.id == live.itemId } ?: continue)
        }
    }

    /** [user]'s phone says where in a film of [chat]'s it is. */
    internal fun heard(chat: String, user: String, watching: WatchingContent) {
        (if (watching.item.isEmpty()) going.values.lastOrNull { it.messageId == watching.id } else going[watching.item])?.takeIf { it.chat == chat && it.messageId == watching.id }?.let { it.viewers.heard(user, watching, it.sending.there) }
    }

    /** What of each film watched here was downloaded, by its file, for as long as the app runs. */
    private val downloaded = HashMap<String, LiveGot>()

    /** Film [itemId] of [messageId] to be watched; null: it isn't one, or not known here. */
    fun watch(messageId: String, itemId: String): LiveFilmWatch? {
        val message = store.message(messageId) ?: return null
        val item = message.media?.items?.firstOrNull { it.id == itemId } ?: return null
        val clip = item.clip?.takeIf { MediaSharing.validBlob(it.blob) } ?: return null
        val live = item.live?.takeIf { MediaSharing.validBlob(it.index.blob) } ?: return null
        val got = downloaded.getOrPut(clip.blob) { LiveGot() }
        return LiveFilmWatch(
            LiveWatch(
                LiveSend.Blob(clip.blob, media.keyOf(item, clip, MediaCrypto.Part.CLIP)),
                LiveSend.Blob(live.index.blob, media.keyOf(item, live.index, MediaCrypto.Part.LIVE_INDEX)), blobs, scope,
                // This phone filmed it: no need to ask the server.
                kept = files.read(live.index.blob), cut = live.cut, got = got,
            ),
            // Who films it hears of it; nobody hears of my own, or of one that is over.
            if (message.outgoing || live.endedAt != 0L) null else LiveReport(messageId, now, { got.bytes }, itemId) { told -> scope.launch { tellWatching(message.user, told) } },
        ) { at -> media.streamClip(messageId, itemId, at) }
    }

    private companion object {
        /** Beside the item's source in the store: how far a film this phone sent got. */
        const val STATE = "#film"
        const val GOING = "going"
        const val TO_TELL = "tell"
    }
}

/** A film this phone sends while it films it. Called from any thread. */
class LiveFilm internal constructor(messageId: String, val itemId: String, val chat: String, internal val viewers: LiveViewers, private val onEnd: () -> Unit) {
    internal lateinit var sending: LiveSend

    /** The message it is in: its own, or from its first moment on the photo series' it joined. */
    @kotlin.concurrent.Volatile
    var messageId: String = messageId
        internal set

    val state: StateFlow<LiveSending> get() = sending.state

    /** Who watches it now. */
    fun watching(): List<LiveViewer> = viewers.all()

    /** The first part, for the picture that stands for the film. */
    internal val first = CompletableDeferred<ByteArray>()
    internal var over = false
        private set
    internal var filmedMs = 0L
        private set

    fun add(part: LiveMp4.Fragment) {
        first.complete(part.bytes)
        filmedMs = part.atMs + part.lastsMs
        sending.add(part)
    }

    /** Remembers the moment [atMs] of the film, for viewers to jump to. */
    fun mark(atMs: Long) = sending.mark(atMs)

    fun paused(atMs: Long) = sending.paused(atMs)

    fun place(place: FilmPlace, atMs: Long) = sending.place(place, atMs)

    /** The best quality to send the rest in, in bits a second. */
    fun most(bitrate: Int) = sending.most(bitrate)

    /** Filming ended: what the server doesn't have yet still goes up. */
    fun end() {
        over = true
        sending.end()
        onEnd()
    }
}

/** A live film being watched: from now, or from anywhere before. */
class LiveFilmWatch internal constructor(private val live: LiveWatch, private val report: LiveReport?, private val kept: (position: Long) -> OriginalStream?) {
    val timeline: StateFlow<LiveTimeline> get() = live.timeline

    /** Keeps [timeline] up to date while its caller runs; returns when the film is over. Throws when the server has none. */
    suspend fun follow() = live.follow()

    /** The player shows [atMs] now ([moving]: it plays, and has what to play), for who films to see. Called often, from one thread. */
    fun shows(atMs: Long, moving: Boolean, paused: Boolean) = if (timeline.value.over) left() else report?.at(atMs, moving, paused) ?: Unit

    /** It is no longer watched here. */
    fun left() = report?.gone() ?: Unit

    /** The film's file from byte [position] on, as it grows. */
    fun open(position: Long): OriginalStream = kept(position) ?: live.open(position)
}
