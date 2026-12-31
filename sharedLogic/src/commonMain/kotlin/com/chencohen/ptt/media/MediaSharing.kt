package com.chencohen.ptt.media

import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.MediaContent
import com.chencohen.ptt.messaging.MediaKind
import com.chencohen.ptt.messaging.MessageStatus
import com.chencohen.ptt.messaging.MessagingStore
import com.chencohen.ptt.messaging.PartContent
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.messaging.Tone
import com.chencohen.ptt.talk.BlobApi
import com.chencohen.ptt.talk.BlobException
import com.chencohen.ptt.messaging.Content
import com.chencohen.ptt.messaging.CropAskContent
import com.chencohen.ptt.messaging.CropContent
import com.chencohen.ptt.messaging.EditContent
import com.chencohen.ptt.messaging.RestoreContent
import com.chencohen.ptt.messaging.MediaPart
import com.chencohen.ptt.messaging.MediaReplyContent
import com.chencohen.ptt.messaging.MediaReplyStatus
import com.chencohen.ptt.messaging.MediaRequestContent
import com.chencohen.ptt.messaging.HeldOriginal
import com.chencohen.ptt.messaging.HoldingContent
import com.chencohen.ptt.messaging.HoldingsContent
import com.chencohen.ptt.messaging.PhotosContent
import com.chencohen.ptt.messaging.SeamContent
import com.chencohen.ptt.relay.PushKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/** One picture, video or file read on this phone, ready to share (the platform makes it: [MediaPreparer]). */
class PreparedItem(
    val kind: Int,
    val mime: String,
    val name: String,
    val size: Long,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0,
    val takenAt: Long = 0,
    val takenOffsetMin: Int = 0,
    val latE7: Int = 0,
    val lonE7: Int = 0,
    val hasPlace: Boolean = false,
    val sha256: ByteArray = ByteArray(0),
    val thumb: ByteArray = ByteArray(0),
    /** A picture's previews, one per width asked for (JPEG XL). */
    val previews: List<PreparedPreview> = emptyList(),
    /** Where it is on this phone (a content URI), to read the original when someone asks for it. */
    val source: String = "",
)

class PreparedPreview(val width: Int, val height: Int, val bytes: ByteArray, val mime: String = "image/jxl")

/**
 * A video's clip as made (2026-12-11, hen: "5mb per second, unlimited length"): a file of [size] bytes the preparer
 * keeps until [dispose], read in pieces through [open] as it is sealed and kept, so no clip is ever whole in memory.
 */
class PreparedClip(
    val width: Int,
    val height: Int,
    val size: Long,
    val mime: String,
    val open: suspend () -> OriginalReader?,
    val dispose: () -> Unit = {},
)

/** A picture's previews made again for a new [CropContent], and its ThumbHash of that part. */
class PreparedCrop(val previews: List<PreparedPreview>, val thumb: ByteArray = ByteArray(0))

/** Reads what the user shares (Android: MediaStore, EXIF, the JPEG XL encoder). */
interface MediaPreparer {
    /** [source] read and its previews made, one per width [widths] gives for its own width; null when it can't be read. */
    suspend fun prepare(source: String, widths: (originalWidth: Int) -> List<Int>): PreparedItem?

    /** The first picture of [film] (the beginning of an MP4), one per width [widths] gives; none when it can't be read. */
    suspend fun still(film: ByteArray, widths: (originalWidth: Int) -> List<Int>): List<PreparedPreview> = emptyList()

    /** The file at [source] opened again, to send its untouched original; null when it is gone or can't be read. */
    suspend fun open(source: String): OriginalReader? = null

    /** [jpeg] packed into a JPEG XL that [unpack] turns back into the same bytes ([PackedOriginal]); null: this phone can't. */
    suspend fun pack(jpeg: ByteArray): ByteArray? = null

    suspend fun unpack(packed: ByteArray): ByteArray? = null

    /** The size of the file at [source] without reading it (-1: not known). */
    suspend fun sizeOf(source: String): Long = -1

    /**
     * New previews of the picture at [source], made from the original's part [crop] keeps (its whole width), one per
     * width [widths] gives for that part's width; null when it can't be read.
     */
    suspend fun crop(source: String, crop: CropContent, widths: (croppedWidth: Int) -> List<Int>): PreparedCrop? = null

    /**
     * The clip of the video at [source] ([width] x [height] upright, [durationMs] long): the whole video in 1080p HEVC,
     * an MP4 of any length, telling [progress] (0 to 1) as it is made; null when it can't be made.
     */
    suspend fun clip(source: String, width: Int, height: Int, durationMs: Long, progress: (Float) -> Unit): PreparedClip? = null

    /** When and where the picture or video at [source] was taken, read again without making anything; null: unknown. */
    suspend fun takenWhere(source: String): TakenWhere? = null

    /**
     * Whether [source] is a copy the phone made only because it couldn't read the shared file again later (2026-11-30,
     * hen): its original goes up when any other would (2026-12-11), and the copy is deleted once the server has it.
     */
    fun temporaryCopy(source: String): Boolean = false

    /** Deletes the copy at [source] (its original is on the server). */
    fun dropCopy(source: String) {}
}

/** When and where a picture or video was taken, as [AttachmentContent] carries it. */
class TakenWhere(val takenAt: Long = 0, val takenOffsetMin: Int = 0, val latE7: Int = 0, val lonE7: Int = 0, val hasPlace: Boolean = false)

/** A shared file read again from where it is on this phone, with its SHA-256 worked out as it is read. */
interface OriginalReader {
    /** Its size now (-1: not known). */
    val size: Long

    /** Up to [max] next bytes; null at its end. */
    suspend fun read(max: Int): ByteArray?

    /** The SHA-256 of what was read, once it has all been read. */
    fun sha256(): ByteArray

    fun close()
}

/** Where opening an original stands, for the viewer (2026-11-28, hen: a small progress pill and Cancel). */
sealed interface OriginalState {
    /** Asked for or coming: not here yet, and not given up. */
    val busy: Boolean get() = this is Asking || this is Coming

    /** Asked the phone that shared it; waiting for its answer. */
    data object Asking : OriginalState

    /** Coming: [done] of [total] bytes here. */
    data class Coming(val done: Long, val total: Long) : OriginalState

    /** Here: [path] is a file on this phone, or (on the phone that shared it) where it is ([local], a content URI). */
    data class Ready(val path: String, val local: Boolean = false) : OriginalState

    /**
     * A video played from the server as it is read, never kept here ([MediaSharing.streamOriginal]): Stream original
     * videos is on, or it is bigger than the cache (2026-11-28, hen).
     */
    data class Streaming(val messageId: String, val itemId: String, val size: Long) : OriginalState

    /** The phone that shared it no longer has it. */
    data object Gone : OriginalState

    /** The file there was changed since it was shared. */
    data object Changed : OriginalState

    /**
     * Mine, and this phone can no longer read where it was shared from (2026-11-28: the gallery's pass to a picked
     * picture ends when the app restarts, unless the app may read all photos).
     */
    data object Unreadable : OriginalState

    /** It didn't come (no answer, or the network): Try again asks again. */
    data object Failed : OriginalState

    /**
     * Asked for: the sharer's phone sends it later ([waitFor], [WaitFor] bits: Wi-Fi, a charger, its user's yes;
     * 2026-12-06, hen). It keeps listening for it; Cancel stops asking.
     */
    data class Waiting(val waitFor: Int) : OriginalState

    /** The sharer chose not to send it. */
    data object Declined : OriginalState
}

/**
 * An original of mine that isn't on the server yet (Settings › Storage › Waiting to upload, 2026-12-06, hen): item
 * [itemId] of [messageId] in [chat], [bytes] big ([sealedBytes] sealed), of which the server has [done]; [waitFor]
 * ([WaitFor] bits, 0: it can go now); [askers], who asked for it ("user:device"), none when it goes up by itself;
 * [uploading], going up now.
 */
data class WaitingUpload(
    val messageId: String,
    val itemId: String,
    val chat: String,
    val kind: Int,
    val bytes: Long,
    val sealedBytes: Long,
    val done: Long,
    val waitFor: Int,
    val askers: List<String>,
    val uploading: Boolean,
    val at: Long,
)

/**
 * Sharing pictures, videos and files in a chat (2026-11-28, hen; docs/design.md, "Sharing media"). A shared message is
 * a text whose [TextMessage.media] lists its items, each with its own key (MediaCrypto). The sender's phone uploads a
 * preview per receiving screen width, sealed, and keeps no copy of the original: it reads it again from where it is
 * ([MessagingStore.mediaSource]) when someone opens it. Each phone keeps the sealed previews it sent or got
 * ([MediaFiles]); one that is gone (a cleared cache) is fetched again from the server, quietly.
 */
/**
 * Where an item of a shared message is kept, for the viewer's Info (2026-11-28, hen: "what other cached my device saved
 * about that image and which peer holds what quality of the image").
 */
data class MediaKeeping(
    /** Each preview (and a video's poster) made for it, and whether this phone keeps it; [KeptPart.shown]: the one drawn here. */
    val parts: List<KeptPart>,
    /** The original's file on this phone: where the user shared it from (mine), or the copy fetched; null: not here. */
    val originalPath: String?,
    /** Mine: the shared file itself (this phone reads it again when someone asks). */
    val originalIsSource: Boolean,
    /** The original's size, its picture's size and type, as shared. */
    val originalBytes: Long,
    val originalWidth: Int,
    val originalHeight: Int,
    val originalMime: String,
    /** When the original went up to the server for someone who asked (it stays there about a month); 0: never. */
    val originalUploadedAt: Long,
    /** Who else holds what, as this phone knows it. */
    val peers: List<PeerHolds>,
    /** This phone's copy of the original is the only one known, so it is kept out of the cache (Clear leaves it). */
    val onlyCopy: Boolean = false,
    /**
     * Until when the server keeps the uploaded original ([MediaSharing.onServerUntil], from the message's keepDays):
     * 0 not uploaded, [Long.MAX_VALUE] kept for good.
     */
    val originalOnServerUntil: Long = 0,
    /** The original is known to be somewhere other than a copy on this phone (the sharer's file, a copy, a Journal). */
    val originalElsewhere: Boolean = false,
    /** Mine, and the file it was shared from can't be read here now (deleted, changed, or no access to it). */
    val sourceUnreadable: Boolean = false,
    /** Mine: every request for its original this phone got, oldest first. */
    val requests: List<OriginalRequest> = emptyList(),
)

/**
 * A request for an original this phone got (2026-11-28, hen: logged, refused ones too): when, in which [chat], from
 * [user]'s phone [device], for item [itemId] of message [messageId], and what came of it ([result], one of
 * [RequestResult]).
 */
data class OriginalRequest(val at: Long, val chat: String, val user: String, val device: Int, val messageId: String, val itemId: String, val result: Int)

/** `OriginalRequest.result`. */
object RequestResult {
    /** Uploaded for them. */
    const val SENT = 1
    /** Already on the server (sent before, within media_days): told where. */
    const val ON_SERVER = 2
    /** The file is gone from where it was shared, or can't be read here. */
    const val GONE = 3
    /** The file changed since it was shared. */
    const val CHANGED = 4
    /** The upload broke. */
    const val FAILED = 5
    /** Refused: no such message here (never, or deleted). */
    const val UNKNOWN = 6
    /** Refused: the message is in another chat. */
    const val OTHER_CHAT = 7
    /** Refused: the message isn't this phone's user's. */
    const val NOT_MINE = 8
    /** Refused: they aren't in the group any more. */
    const val NOT_MEMBER = 9
    /** Waiting: it goes up later, on Wi-Fi while charging or once I say yes (2026-12-06, hen). */
    const val WAITING = 10
    /** I chose not to send it (Don't send). */
    const val DECLINED = 11

    fun refused(result: Int) = result in UNKNOWN..NOT_MEMBER
}

/**
 * What this phone keeps of a chat's shared media (bytes and how many): the previews it sent ([sent]) and got
 * ([got]; [gotLasting] of those are no longer on the server, so a clear keeps them), copies of originals ([copies])
 * and those kept as the only copy known ([only]); [shared] of its own items are read from where they were shared, and
 * [lost] items' originals are known to be nowhere.
 */
/** What the server keeps of mine (Settings › Storage › On the server): in all, and by chat, the biggest first. */
data class ServerFiles(val bytes: Long, val chats: List<ServerChat>)

/** One chat's part of [ServerFiles] ([chat]: a user, "#group", or "" when not known), its items the biggest first. */
data class ServerChat(val chat: String, val bytes: Long, val items: List<ServerItem>)

/**
 * One shared item on the server (its previews and original), or one file no message on this phone names. [only]: the
 * server has the only copy of its original.
 */
data class ServerItem(
    val key: String,
    val blobs: List<String>,
    val bytes: Long,
    val createdAt: String,
    val chat: String,
    val messageId: String?,
    val itemId: String?,
    /** [PICTURE], [VIDEO], [FILE] or [OTHER]. */
    val kind: Int,
    val name: String,
    val only: Boolean,
) {
    companion object {
        const val PICTURE = 1
        const val VIDEO = 2
        const val FILE = 3
        const val OTHER = 4
    }
}

data class ChatStorage(
    val sent: Long, val sentCount: Int,
    val got: Long, val gotCount: Int,
    val copies: Long, val copiesCount: Int,
    val only: Long, val onlyCount: Int,
    val gotLasting: Long,
    val shared: Int,
    val lost: Int,
)

data class KeptPart(val poster: Boolean, val width: Int, val height: Int, val bytes: Long, val mime: String, val here: Boolean, val shown: Boolean,
    /** The video's 1080p clip (not a preview, not the poster). */
    val clip: Boolean = false,
)

/**
 * [user]'s phones: [original] the one who shared it (the file is on their phone); else the preview made for their
 * screen ([previewWidth]), and [has] whether it reached them (true, false, or null: not known here).
 */
data class PeerHolds(
    val user: String,
    val original: Boolean,
    val previewWidth: Int,
    val has: Boolean?,
    /** What [user]'s phone [device] itself said it holds, at [toldAt]: [held] one of HeldOriginal (-1: it hasn't said). */
    val device: Int = 0,
    val held: Int = -1,
    val keptWidth: Int = 0,
    val journal: Boolean = false,
    val toldAt: Long = 0,
    /** Every preview width that phone keeps, widest first; the clip: null when its app didn't say. */
    val keptWidths: List<Int> = emptyList(),
    val keptClip: Boolean? = null,
)

/**
 * One file of an item the server holds or held (the viewer's Info, "On the server"): [kind] one of [ServerPart]'s
 * constants, its size in pixels, [bytes] (the server's when [there], else the part's own), and [there]: true the server
 * has it, false it answered that it has none, null it couldn't be asked.
 */
data class ServerPart(val kind: Int, val width: Int, val height: Int, val bytes: Long, val there: Boolean?) {
    companion object {
        const val ORIGINAL = 1
        const val CLIP = 2
        const val PREVIEW = 3
    }
}

internal class MediaSharing(
    private val store: MessagingStore,
    private val files: MediaFiles,
    private val blobs: BlobApi,
    private val random: Random,
    private val now: () -> Long,
    /** The screen widths of the phones that will see a message in [chat] (this phone's too). */
    private val screens: (chat: String) -> List<Int>,
    /** This phone's screen width (the short side, physical pixels); 0: not known. */
    private val myScreen: () -> Int,
    private val publish: () -> Unit,
    private val newId: () -> String,
    private val scope: CoroutineScope? = null,
    /** Sends [content] in [chat]; [pushUser]: only that user's phones are woken ([pushKind]). */
    private val send: suspend (chat: String, content: Content, pushKind: Int, pushUser: String) -> Unit = { _, _, _, _ -> },
    /** Settings › Storage › Cache limit, in bytes (2026-11-28, hen: 10 GB by default, 1 GB at least). */
    private val cacheLimit: () -> Long = { DEFAULT_CACHE },
    /** Settings › Storage › Clear the cache when the phone has less than 2 GB free. */
    private val clearWhenLow: () -> Boolean = { true },
    /** Settings › Storage › Stream original videos: none is kept (one bigger than the cache limit never is). */
    private val streamVideos: () -> Boolean = { false },
    /** Whether the phone is on Wi-Fi (or another network that isn't metered). */
    private val unmetered: () -> Boolean = { true },
    /** Whether the phone is charging. */
    private val charging: () -> Boolean = { true },
    /** Whether the phone says it is on a charger (false where it doesn't tell its battery). */
    private val pluggedIn: () -> Boolean = charging,
    /** Whether this phone saves its battery now ([com.chencohen.ptt.messaging.BatterySaver]). */
    private val saving: () -> Boolean = { false },
    /** Settings › Storage › My originals: when they go up (2026-12-06, hen; [OriginalUploads]). */
    private val uploadPolicy: () -> UploadPolicy = { UploadPolicy(requests = RequestedOriginals.AT_ONCE) },
    /** The server's myFiles: what of mine it keeps (Settings › Storage › On the server). */
    private val myFiles: suspend () -> List<com.chencohen.ptt.messaging.StoredFile> = { emptyList() },
    /** Whether every app that reads [chat] unpacks a [PackedOriginal]. */
    private val unpacks: (chat: String) -> Boolean = { false },
) {
    var preparer: MediaPreparer? = null

    /** A chat's Send quietly or urgent now ([Tone]; the options card), and a send that used it ("just the next one"). */
    var toneOf: (chat: String) -> Int = { Tone.NORMAL }
    var toneUsed: (chat: String) -> Unit = {}
    /** Whether this send goes with sound in a busy chat ("Sound for the next message", ChatBeeps), and used. */
    var takeSound: (chat: String) -> Boolean = { false }
    /** Whether this send is private ([com.chencohen.ptt.messaging.PrivateMessages]), and used. */
    var takePrivate: (chat: String) -> Boolean = { false }

    private val _originals = MutableStateFlow<Map<String, OriginalState>>(emptyMap())

    /** The originals asked for on this phone, by "message/item". */
    val originals: StateFlow<Map<String, OriginalState>> = _originals.asStateFlow()

    /** An original is being asked for or is coming: the connection stays for it in the back (2026-12-01). */
    val gettingOriginals: Boolean get() = _originals.value.values.any { it.busy }

    private val opening = mutableMapOf<String, Job>()
    private val answers = mutableMapOf<String, CompletableDeferred<MediaReplyContent>>()

    /** The originals this phone is uploading now, by "message/item" (a wake-up keeps the connection for them). */
    private val uploading = mutableMapOf<String, Job>()

    /** Whether this phone is sending an original someone asked for. */
    val sending: Boolean get() = uploading.values.any { it.isActive }

    /** How much of each original going up the server has (sealed bytes), by "message/item"; for Waiting to upload. */
    private val _uploadDone = MutableStateFlow<Map<String, Long>>(emptyMap())
    val uploadDone: StateFlow<Map<String, Long>> = _uploadDone.asStateFlow()

    /** Someone asked for originals of mine in [chat], or what was asked there went or was answered (its notification). */
    var onAsks: (chat: String) -> Unit = {}

    /** Originals wait for Wi-Fi or a charger: the platform runs [uploadPending] when they come, even with the app closed. */
    var onWaitingForConditions: (either: Boolean) -> Unit = {}

    private val fetching = Mutex()
    private val inFlight = mutableMapOf<String, CompletableDeferred<ByteArray?>>()

    /** Previews the server answered 404 for (removed to make room, or never there), and when each was last asked for again. */
    private val gone = mutableSetOf<String>()
    private val askedAgain = mutableMapOf<String, Long>()

    /**
     * Reads [sources] and keeps them as messages to [chat] (pending; [deliver] uploads and sends them), at most
     * [MAX_ITEMS] items each, [caption] on the first. Answers the messages; empty when nothing could be read.
     */
    suspend fun prepare(chat: String, sources: List<String>, caption: String, keep: Boolean = true, ready: (index: Int) -> Unit = {}): List<TextMessage> {
        val preparer = preparer ?: return emptyList()
        val widths = screens(chat)
        val mine = sharedHere()
        // One at a time, in their order (2026-12-11, hen: many pictures shared from the gallery took long to show, with
        // nothing saying why); [ready] is told each one's place in [sources] once it is ready (or found unreadable),
        // for the chat's draft that shows them all at once and each one's progress.
        val gate = Semaphore(PREPARE_AT_ONCE)
        val count = Mutex()
        val items: List<Any> = kotlinx.coroutines.coroutineScope {
            sources.mapIndexed { index, source ->
                async {
                    val item = gate.withPermit {
                        try {
                            // Shared before (in this chat or another): sent again as the same item, nothing made or uploaded again
                            // (2026-11-28, hen: "share images between groups without doubling the storage").
                            earlier(source, mine)?.let { (m, item) -> Again(m, withTakenWhere(item, source), source) } ?: preparer.prepare(source) { PreviewSpec.widths(widths, it) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }
                    count.withLock { ready(index) }
                    item
                }
            }.awaitAll().filterNotNull()
        }
        val out = mutableListOf<TextMessage>()
        // Sent quietly or urgent, as texts are (2026-12-01, hen): every message of this send carries the chat's tone.
        val tone = toneOf(chat)
        val sound = takeSound(chat)
        // A draft's is taken as it is sent ([keep]).
        val secret = keep && takePrivate(chat)
        items.chunked(MAX_ITEMS).forEachIndexed { i, chunk ->
            val id = newId()
            val at = now()
            val text = if (i == 0) caption.trim().take(MAX_CAPTION) else ""
            val attachments = chunk.map { item -> if (item is Again) again(id, item) else seal(id, item as PreparedItem) }
            val media = MediaContent(id, at, text, attachments, keepDays = MediaContent.FOREVER)
            val message = TextMessage(id, chat, outgoing = true, body = fallback(media), at = at, status = MessageStatus.PENDING, media = media, tone = tone, sound = sound, secret = secret)
            if (keep) store.putMessage(message) else drafts[id] = message
            out += message
        }
        if (tone != Tone.NORMAL) toneUsed(chat)
        // A draft's previews go up while the caption is written (2026-11-28, hen: "start sending the images to server
        // before writing"); the message that names them goes only on Send, and a dropped draft's are deleted.
        // Videos' clips are made meanwhile too (2026-11-28, hen: "the encoding should happen while writing a message with
        // progress indication"): the draft shows at once, and Send (or the outbox) waits for them.
        scope?.let { scope ->
            for (m in out) draftUploads[m.id] = scope.launch {
                if (keep) return@launch makeClips(m.id)
                val previews = launch { runCatching { putPreviews(m) } }
                makeClips(m.id)
                previews.join()
                (drafts[m.id] ?: store.message(m.id))?.let { runCatching { putPreviews(it) } }
            }
        }
        if (keep) publish()
        return out
    }

    /**
     * Messages [prepare]d without keeping them (a draft the user writes a caption on first, 2026-11-28, hen), now kept
     * to be sent: [caption] on the first, their time now, with the words above ([texts]) and the [choices] of their groups, by item id.
     */
    fun keep(drafts: List<TextMessage>, caption: String, removed: Set<String> = emptySet(), quiet: Boolean = false, texts: Map<String, String> = emptyMap(), choices: Map<String, PictureChoice> = emptyMap()): List<TextMessage> {
        val at = now()
        val secret = drafts.firstOrNull()?.let { takePrivate(it.user) } == true
        // Only what was taken out is dropped: the upload of the rest goes on, and Send waits for it.
        // As this phone holds them now (a picture's composition changed while the caption was written).
        val drafts = drafts.map { this.drafts[it.id] ?: it }
        for (m in drafts) {
            val gone = m.media?.items.orEmpty().filter { it.id in removed }
            for (item in gone) for (p in item.uploaded) forget(p.blob, m)
        }
        val out = drafts.mapNotNull { m ->
            this.drafts.remove(m.id)
            for (item in m.media?.items.orEmpty()) for (p in item.uploaded) store.removeDraftUpload(p.blob)
            // Words above a picture go with it (2026-11-28, hen).
            // So does what was chosen of its groups (2026-12-31, hen; [choices] are of the pictures left).
            val left = PictureGroups.chosen(m.media!!.items.filter { it.id !in removed }, choices)
            val items = left.map { item -> texts[item.id]?.trim()?.take(MAX_CAPTION)?.let { item.copy(text = it) } ?: item }
            if (items.isEmpty()) null else m to items
        }.mapIndexed { i, (m, items) ->
            val media = m.media!!.copy(sentAt = at, caption = if (i == 0) caption.trim().take(MAX_CAPTION) else "", items = items, quiet = quiet && i == 0)
            m.copy(at = at, media = media, body = fallback(media), captionHere = media.quiet, secret = secret).also { store.putMessage(it) }
        }
        publish()
        return out
    }

    /** A draft dropped: its previews are deleted. */
    fun drop(drafts: List<TextMessage>) {
        for (d in drafts) {
            val m = this.drafts[d.id] ?: d
            this.drafts.remove(m.id)
            val job = draftUploads.remove(m.id)
            val parts = m.media?.items.orEmpty().flatMap { it.uploaded }.map { it.blob }
            job?.cancel()
            // A preview another message names too stays (the same picture in another chat).
            for (blob in parts) if (!named(blob, m.id)) files.delete(blob)
            // What already went up is deleted from the server, once the upload has stopped.
            scope?.launch {
                job?.join()
                val (peer, group) = conversationOf(m.user)
                for (blob in parts) {
                    if (uploaded.remove("$blob@${m.user}")) runCatching { blobs.unshare(blob, peer, group) }
                    store.removeDraftUpload(blob)
                }
            }
        }
    }

    /**
     * [message] (this phone's) deleted for everyone (2026-11-28, hen: "if i delete image i sent from chat, the peer no
     * longer have access to that image"): its previews, poster and uploaded original go from the server and this
     * phone, and a later request for the original is refused (the message is gone).
     */
    fun revoke(message: TextMessage) {
        onRevoked(message.id)
        drop(listOf(message))
        val items = message.media?.items.orEmpty()
        val blobsGone = items.flatMap { item -> item.parts.map { it.blob } + listOfNotNull(store.mediaSource(message.id, "${item.id}$ORIGINAL_BLOB")) }
        for (item in items) {
            uploading.remove("${message.id}/${item.id}")?.cancel()
            store.mediaSource(message.id, "${item.id}$ORIGINAL_BLOB")?.let { files.deleteOriginal(it) }
            // A temporary copy not uploaded yet goes too, unless another message shares the same file.
            store.mediaSource(message.id, item.id)?.takeIf { preparer?.temporaryCopy(it) == true }?.let { source ->
                if (!sharedElsewhere(source, message.id)) preparer?.dropCopy(source)
            }
        }
        for (blob in blobsGone) if (!named(blob, message.id)) files.delete(blob)
        // Out of this chat only: the server keeps it while another chat it was shared to has it.
        val (peer, group) = conversationOf(message.user)
        scope?.launch { for (blob in blobsGone) runCatching { blobs.unshare(blob, peer, group) } }
        _originals.update { all -> all.filterKeys { !it.startsWith("${message.id}/") } }
    }

    /** [message] (someone else's) deleted for everyone by its sender: what this phone kept of it goes, the only copies too. */
    fun forgetTaken(message: TextMessage) {
        for (item in message.media?.items.orEmpty()) {
            opening.remove("${message.id}/${item.id}")?.cancel()
            for (part in item.parts) if (!named(part.blob, message.id)) files.delete(part.blob)
            store.mediaSource(message.id, "${item.id}$ORIGINAL_BLOB")?.let { files.deleteOriginal(it) }
        }
        _originals.update { all -> all.filterKeys { !it.startsWith("${message.id}/") } }
    }

    /** A preview taken out of draft [message]: gone from this phone (unless another names it), and from the chat on the server. */
    private fun forget(blob: String, message: TextMessage) {
        if (!named(blob, message.id)) files.delete(blob)
        val (peer, group) = conversationOf(message.user)
        scope?.launch {
            for (job in draftUploads.values.toList()) job.join()
            if (uploaded.remove("$blob@${message.user}")) runCatching { blobs.unshare(blob, peer, group) }
        }
    }

    /** The drafts' preview uploads, started on [prepare], by message id. */
    private val draftUploads = mutableMapOf<String, Job>()

    /** The previews this phone has put on the server, as "blob@chat" (an upload after a draft's skips them). */
    private val uploaded = mutableSetOf<String>()

    private fun conversationOf(chat: String): Pair<String?, String?> = Group.idOf(chat).let { group -> (if (group == null) chat else null) to group }

    /** Whether a message other than [except] names [blob] (a picture shared to several chats: one sealed file). */
    private fun named(blob: String, except: String): Boolean =
        (mediaMessages() + drafts.values).any { m -> m.id != except && m.media?.items.orEmpty().any { item -> item.parts.any { it.blob == blob } } }

    /** Drafts not sent yet, by message id (their previews show while the caption is written). */
    private val drafts = mutableMapOf<String, TextMessage>()

    private val _uploads = MutableStateFlow<Map<String, Float>>(emptyMap())

    /** How far each message of this phone's being sent got uploading its previews (0 to 1), by message id. */
    val uploads: StateFlow<Map<String, Float>> = _uploads.asStateFlow()

    private val _transfers = MutableStateFlow<Map<String, Float>>(emptyMap())

    /**
     * Each item's preview going up (mine) or coming down (theirs) from the server now, 0 to 1, by item id (2026-11-28,
     * hen: "i want to see upload progress and download progress from server"). Gone once done.
     */
    val transfers: StateFlow<Map<String, Float>> = _transfers.asStateFlow()

    private fun transfer(item: String, done: Long, total: Long) {
        _transfers.update { it + (item to (done.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f)) }
    }

    /** An item this phone shared before ([message]'s [item]), from [source], shared again. */
    private class Again(val message: TextMessage, val item: AttachmentContent, val source: String)

    /** The items this phone shared and still has: their file readable when last checked, their previews kept. */
    private fun sharedHere(): List<Pair<TextMessage, AttachmentContent>> =
        mediaMessages().filter { it.outgoing }.flatMap { m -> m.media?.items.orEmpty().map { m to it } }.filter { (m, item) ->
            store.mediaSource(m.id, item.id) != null && store.mediaSource(m.id, "${item.id}$SOURCE_GONE") == null &&
                item.previews.isNotEmpty() && item.parts.all { files.has(it.blob) }
        }

    /** The item this phone shared before that is the file at [source]: the same source, else the same size and SHA-256. */
    private suspend fun earlier(source: String, mine: List<Pair<TextMessage, AttachmentContent>>): Pair<TextMessage, AttachmentContent>? {
        // A live film whose end never went up isn't one to send again: the original is.
        val mine = mine.filter { it.second.clip?.growing != true }
        if (mine.isEmpty()) return null
        mine.lastOrNull { (m, item) -> store.mediaSource(m.id, item.id) == source }?.let { return it }
        val preparer = preparer ?: return null
        val size = preparer.sizeOf(source)
        val same = mine.filter { it.second.size == size && size > 0 }
        if (same.isEmpty()) return null
        val reader = preparer.open(source) ?: return null
        val sha = try {
            while (reader.read(MediaCrypto.CHUNK) != null) Unit
            reader.sha256()
        } finally {
            reader.close()
        }
        return same.lastOrNull { it.second.sha256.contentEquals(sha) }
    }

    /** Where item [itemId] of my message [messageId] was shared from (a content URI); null: not mine, or not known. */
    fun sourceOf(messageId: String, itemId: String): String? = store.mediaSource(messageId, itemId)

    /** Message [id], a draft's as this phone holds it now. */
    fun draftOrMessage(id: String): TextMessage? = drafts[id] ?: store.message(id)

    /**
     * Picture [itemId] of message [messageId] (a draft, or sent) given the composition [crop] (null: the whole picture),
     * 2026-11-28, hen. Shared from this phone: its previews made again from the original, sealed with new keys of their
     * own; a draft's go up with the rest, a sent one's go up now, then the chat is told with a quiet edit and the old
     * previews go. Anyone else's (2026-11-29, hen: "every user in the chat can edit the crop image of a message"): see
     * [askCrop]. Answers the item as it is now; null when it couldn't be done (the original can't be read, no network).
     */
    suspend fun recrop(messageId: String, itemId: String, crop: CropContent?): AttachmentContent? {
        val draft = drafts[messageId]
        if (draft == null && !redraws(messageId, itemId)) return askCrop(messageId, itemId, crop)
        val at = now()
        return redraw(messageId, itemId, crop, at)?.also { if (draft == null) store.putMediaSource(messageId, "$itemId$CROP_AT", at.toString()) }
    }

    /** Whether this phone shared item [itemId] of [messageId] and can still read it, so it makes its previews. */
    private fun redraws(messageId: String, itemId: String): Boolean =
        store.message(messageId)?.outgoing == true && store.mediaSource(messageId, itemId) != null &&
            store.mediaSource(messageId, "$itemId$SOURCE_GONE") == null

    /**
     * Someone else's picture, or mine shared from another phone (2026-11-29, hen: "every user in the chat can edit the
     * crop image of a message"): the chat is told the new composition (numbers only, a quiet edit), and this phone shows
     * it at once cut from the previews it has, until the phone that shared it sends the new previews.
     */
    private suspend fun askCrop(messageId: String, itemId: String, crop: CropContent?): AttachmentContent? {
        val message = store.message(messageId)?.takeIf { !it.deleted } ?: return null
        val item = message.media?.items?.firstOrNull { it.id == itemId && it.kind == com.chencohen.ptt.messaging.MediaKind.IMAGE } ?: return null
        val wanted = crop?.clean()
        if (wanted == item.crop) return item
        val ask = CropAskContent(itemId, wanted, now())
        try {
            send(message.user, Content(edit = EditContent(messageId, editedAt = ask.at, cropAsk = ask)), PushKind.SYNC, "")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("TalkMedia: crop of $messageId/$itemId not asked: $e")
            return null
        }
        return showAsked(message, ask)
    }

    /**
     * A composition [ask]ed by someone in [chat] for a picture of [message] (one of its pictures, whoever sent it). The
     * phone that shared it makes the previews and tells the chat; any other shows it cut from what it has. An ask
     * older than the last one taken for that picture is ignored (the latest wins).
     */
    internal fun takeCropAsk(chat: String, message: TextMessage, ask: CropAskContent) {
        if (message.user != chat || message.deleted) return
        val item = message.media?.items?.firstOrNull { it.id == ask.item && it.kind == com.chencohen.ptt.messaging.MediaKind.IMAGE } ?: return
        val last = store.mediaSource(message.id, "${item.id}$CROP_AT")?.toLongOrNull() ?: 0L
        if (ask.at <= last) return
        val wanted = ask.crop?.clean()
        if (redraws(message.id, item.id)) {
            store.putMediaSource(message.id, "${item.id}$CROP_AT", ask.at.toString())
            val scope = scope ?: return
            scope.launch {
                val made = runCatching { redraw(message.id, item.id, wanted, maxOf(now(), ask.at)) }.getOrNull()
                if (made == null) store.message(message.id)?.let { showAsked(it, ask) }
            }
            return
        }
        showAsked(message, ask)
    }

    /** [ask] shown on this phone: the item's [AttachmentContent.crop] set, its previews still the ones it has. */
    private fun showAsked(message: TextMessage, ask: CropAskContent): AttachmentContent? {
        val media = message.media ?: return null
        val item = media.items.firstOrNull { it.id == ask.item } ?: return null
        store.putMediaSource(message.id, "${item.id}$CROP_AT", ask.at.toString())
        val wanted = ask.crop?.clean()
        val drawn = item.drawnCrop
        val now = item.copy(crop = wanted, previewCrop = if (wanted == drawn) null else drawn ?: CropContent())
        if (now == item) return item
        val updated = message.copy(media = media.copy(items = media.items.map { if (it.id == item.id) now else it }))
        store.putMessage(updated)
        publish()
        return now
    }

    /**
     * Picture [itemId] of my message [messageId] (a draft, or sent from this phone) drawn again for [crop]; a sent one's
     * edit carries [at] (a redraw asked by someone: no earlier than their ask, so the chat knows it answers it).
     */
    private suspend fun redraw(messageId: String, itemId: String, crop: CropContent?, at: Long): AttachmentContent? {
        val preparer = preparer ?: return null
        val draft = drafts[messageId]
        val message = draft ?: store.message(messageId)?.takeIf { it.outgoing } ?: return null
        val media = message.media ?: return null
        val item = media.items.firstOrNull { it.id == itemId && it.kind == com.chencohen.ptt.messaging.MediaKind.IMAGE } ?: return null
        val wanted = crop?.clean()
        if (wanted == item.crop && item.previewCrop == null) return item
        val source = store.mediaSource(messageId, itemId) ?: return null
        val widths = screens(message.user)
        val made = try {
            preparer.crop(source, wanted ?: CropContent()) { PreviewSpec.widths(widths, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return null
        if (made.previews.isEmpty()) return null
        // Each new preview with its own key, told only to this chat (2026-11-28, hen: a key per file).
        val previews = made.previews.map { sealPreview(null, it) }
        val now = item.copy(previews = previews, thumb = made.thumb.takeIf { it.isNotEmpty() } ?: item.thumb, crop = wanted, previewCrop = null)
        val updated = message.copy(media = media.copy(items = media.items.map { if (it.id == itemId) now else it }))
        val old = item.previews.map { it.blob }
        if (draft != null) {
            // A draft: the new previews go up with the rest, the old ones are deleted here and on the server.
            drafts[messageId] = updated
            // A clip still being made goes on (it is put on the draft as it is then); the upload starts again after it.
            val before = draftUploads.remove(messageId)
            for (blob in old) forget(blob, updated)
            scope?.let { scope -> draftUploads[messageId] = scope.launch { before?.join(); (drafts[messageId] ?: store.message(messageId))?.let { runCatching { putPreviews(it) } } } }
            return now
        }
        try {
            putPreviews(updated)
            send(message.user, Content(edit = EditContent(messageId, editedAt = at, item = now)), PushKind.SYNC, "")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("TalkMedia: new crop of $messageId/$itemId not sent: $e")
            for (p in previews) if (!named(p.blob, messageId)) files.delete(p.blob)
            return null
        }
        store.putMessage(updated)
        publish()
        dropOld(updated, old)
        changed(updated, itemId)
        return now
    }

    /**
     * Picture [edit] of [message] (someone's, or mine from another phone) given a new composition by its sender: the
     * same item (its id, kind and key) with new previews; the old previews go. Answers whether it was taken.
     */
    internal fun takeRecrop(message: TextMessage, edit: AttachmentContent, editedAt: Long = 0): Boolean {
        val media = message.media ?: return false
        val item = media.items.firstOrNull { it.id == edit.id } ?: return false
        // Only the message's own author edits it (takeEdit checks); the item's key stays the one it was sent with.
        if (edit.kind != item.kind) return false
        if (item.live != null && edit.live != null) return takeFilm(message, item, edit)
        // Only its words above it (2026-11-28, hen: "add text to each image" after sending), a video's too.
        if (edit.previews.map { it.blob } == item.previews.map { it.blob }) {
            val words = edit.text.take(MAX_CAPTION)
            // Or that it shows first now ([showFirst]), its seam ([group]) or its shape ([setSquare]); an edit from an app that doesn't know of it takes nothing back.
            val now = item.copy(text = words).choicesOf(edit)
            if (now == item) return false
            store.putMessage(message.copy(media = media.copy(items = media.items.map { if (it.id == item.id) now else it })))
            publish()
            return true
        }
        if (item.kind != com.chencohen.ptt.messaging.MediaKind.IMAGE) return false
        val checked = accept(MediaContent(items = listOf(edit.copy(key = item.key))), item.originDevice)?.items?.singleOrNull() ?: return false
        if (checked.previews.isEmpty()) return false
        // Only its look changes: what it is (the original's size, hash, place, words) stays as it was sent.
        val drawn = checked.crop?.clean()
        // Someone asked for another composition after the one these previews answer: it stays shown, cut from them.
        val asked = (store.mediaSource(message.id, "${item.id}$CROP_AT")?.toLongOrNull() ?: 0L) > editedAt && item.crop != drawn
        if (!asked && editedAt > 0) store.putMediaSource(message.id, "${item.id}$CROP_AT", editedAt.toString())
        val now = item.copy(
            previews = checked.previews, thumb = checked.thumb.takeIf { it.isNotEmpty() } ?: item.thumb,
            crop = if (asked) item.crop else drawn, previewCrop = if (asked) drawn ?: CropContent() else null,
        ).choicesOf(edit)
        val updated = message.copy(media = media.copy(items = media.items.map { if (it.id == item.id) now else it }))
        store.putMessage(updated)
        val old = item.previews.map { it.blob }.filter { blob -> now.previews.none { it.blob == blob } }
        for (blob in old) if (!named(blob, message.id)) files.delete(blob)
        publish()
        return true
    }

    /** This item with the later of its own and [edit]'s main picture, seam and shape: an app that knows of none takes nothing back. */
    private fun AttachmentContent.choicesOf(edit: AttachmentContent): AttachmentContent = copy(
        mainAt = maxOf(mainAt, edit.mainAt),
        together = if (edit.togetherAt > togetherAt) edit.together else together, togetherAt = maxOf(togetherAt, edit.togetherAt),
        shape = if (edit.shapeAt > shapeAt) edit.shape else shape, shapeAt = maxOf(shapeAt, edit.shapeAt),
    )

    /** Pictures of [message] joined or set apart by its sender ([Messaging] checks that it is). */
    internal fun takeSeams(message: TextMessage, seams: List<SeamContent>): Boolean {
        val media = message.media ?: return false
        val by = seams.associateBy { it.item }
        val items = media.items.map { item -> by[item.id]?.let { item.choicesOf(AttachmentContent(together = it.together, togetherAt = it.togetherAt)) } ?: item }
        if (items == media.items) return false
        store.putMessage(message.copy(media = media.copy(items = items)))
        publish()
        return true
    }

    /** Live film [item] of [message] ended, its original is ready on the phone that filmed it, or it has new words above it. */
    private fun takeFilm(message: TextMessage, item: AttachmentContent, edit: AttachmentContent): Boolean {
        val now = filmed(item, edit).copy(text = edit.text.take(MAX_CAPTION))
        if (now == item) return false
        store.putMessage(message.copy(media = message.media!!.copy(items = message.media.items.map { if (it.id == item.id) now else it })))
        publish()
        return true
    }

    /** [item] with what [edit] says of its film: only the same film's, and each thing once. */
    private fun filmed(item: AttachmentContent, edit: AttachmentContent): AttachmentContent {
        val clip = item.clip ?: return item
        val live = item.live ?: return item
        if (edit.clip?.blob != clip.blob || edit.live?.index?.blob != live.index.blob) return item
        var now = item
        if (live.endedAt == 0L && edit.live.endedAt > 0) {
            now = now.copy(
                live = live.copy(endedAt = edit.live.endedAt, cut = edit.live.cut), durationMs = edit.durationMs.coerceAtLeast(0),
                clip = if (edit.live.cut || edit.clip.size <= 0) clip else clip.copy(size = edit.clip.size, growing = false),
            )
        }
        if (item.sha256.isEmpty() && edit.sha256.isNotEmpty()) {
            now = now.copy(sha256 = edit.sha256, size = edit.size.coerceAtLeast(0), mime = edit.mime, name = edit.name.take(MAX_NAME), width = edit.width, height = edit.height)
        }
        return now
    }

    /** My message [messageId] deleted: a film of it being sent stops (LiveFilms). */
    var onRevoked: (messageId: String) -> Unit = {}

    /** An item was taken out of my message, to be told to whoever still sends it. */
    internal var onRemoved: (itemId: String) -> Unit = {}

    /**
     * Sets the words above item [itemId] of my message [messageId] (2026-11-28, hen: a long press shows Aa on each of a
     * message's pictures and videos, "so i can add text to each image"): kept here and, once sent, told to the chat as
     * a quiet edit (no notification). Empty takes them off. False: not mine, or gone.
     */
    suspend fun setText(messageId: String, itemId: String, text: String): Boolean {
        val message = store.message(messageId)?.takeIf { it.outgoing && !it.deleted } ?: return false
        val media = message.media ?: return false
        val item = media.items.firstOrNull { it.id == itemId } ?: return false
        val now = item.copy(text = text.trim().take(MAX_CAPTION))
        if (now.text == item.text) return true
        store.putMessage(message.copy(media = media.copy(items = media.items.map { if (it.id == itemId) now else it })))
        publish()
        // Not sent yet: the message goes with them.
        if (message.status == MessageStatus.PENDING) return true
        send(message.user, Content(edit = EditContent(messageId, editedAt = now(), item = now)), PushKind.SYNC, "")
        return true
    }

    /**
     * Picture [itemId] of my message [messageId] shows first among those taken close to it (2026-12-31, hen: "choose the
     * main image that will be shown"; [PictureGroups]), for everyone: a quiet edit, as the words above it are. The order
     * stays. False: not mine, gone, not in a group, or the chat couldn't be told (it is then as it was here too).
     */
    suspend fun showFirst(messageId: String, itemId: String): Boolean {
        val message = store.message(messageId)?.takeIf { it.outgoing && !it.deleted } ?: return false
        val media = message.media ?: return false
        if (PictureGroups.with(media.items, itemId) == null) return false
        val chosen = PictureGroups.first(media.items, itemId, now()).first { it.id == itemId }
        if (chosen == media.items.first { it.id == itemId }) return true
        // Not sent yet: the message goes with it.
        if (message.status != MessageStatus.PENDING && message.status != MessageStatus.FAILED) {
            try {
                send(message.user, Content(edit = EditContent(messageId, editedAt = now(), item = chosen)), PushKind.SYNC, "")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("TalkMedia: showing $messageId/$itemId first not sent: $e")
                return false
            }
        }
        // As it is by now.
        val latest = store.message(messageId)?.takeIf { !it.deleted } ?: return false
        val items = latest.media?.items ?: return false
        store.putMessage(latest.copy(media = latest.media.copy(items = items.map { if (it.id == itemId) it.copy(mainAt = chosen.mainAt) else it })))
        publish()
        return true
    }

    /**
     * Picture or video [itemId] of my message [messageId] shown as a [square] or whole in the chat, for everyone (2026-12-31,
     * hen: "make the auto crop to square in the center of the image optional"; [ChatShape]): a quiet edit, as [showFirst] is.
     * False: not mine, gone, not one to choose for, or the chat couldn't be told (it is then as it was here too).
     */
    suspend fun setSquare(messageId: String, itemId: String, square: Boolean): Boolean {
        val message = store.message(messageId)?.takeIf { it.outgoing && !it.deleted } ?: return false
        val before = message.media?.items?.firstOrNull { it.id == itemId } ?: return false
        if (!ChatShape.canChoose(before)) return false
        val chosen = ChatShape.choose(listOf(before), itemId, square, now()).single()
        if (chosen == before) return true
        // Not sent yet: the message goes with it.
        if (message.status != MessageStatus.PENDING && message.status != MessageStatus.FAILED) {
            try {
                send(message.user, Content(edit = EditContent(messageId, editedAt = now(), item = chosen)), PushKind.SYNC, "")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("TalkMedia: the shape of $messageId/$itemId not sent: $e")
                return false
            }
        }
        // As it is by now.
        val latest = store.message(messageId)?.takeIf { !it.deleted } ?: return false
        val items = latest.media?.items ?: return false
        store.putMessage(latest.copy(media = latest.media.copy(items = items.map { if (it.id == itemId) it.copy(shape = chosen.shape, shapeAt = chosen.shapeAt) else it })))
        publish()
        return true
    }

    /**
     * Pictures of my message [messageId] joined with the one before them, or set apart from it (2026-12-31, hen: "manually
     * grouping more images in that massage or split group"; [wanted], by item id; [PictureGroups]), for everyone: one quiet
     * edit with those that changed, none when nothing did. False: not mine, gone, or the chat couldn't be told (then as it was here too).
     */
    suspend fun group(messageId: String, wanted: Map<String, Boolean>): Boolean = telling.withLock {
        val message = store.message(messageId)?.takeIf { it.outgoing && !it.deleted } ?: return false
        val before = message.media?.items ?: return false
        val changed = PictureGroups.join(before, wanted, now()).filterIndexed { i, item -> item != before[i] }
        if (changed.isEmpty()) return true
        val seams = changed.map { SeamContent(it.id, it.together, it.togetherAt) }
        // Not sent yet: the message goes with them.
        if (message.status != MessageStatus.PENDING && message.status != MessageStatus.FAILED) {
            try {
                send(message.user, Content(edit = EditContent(messageId, editedAt = now(), item = changed.first(), seams = seams)), PushKind.SYNC, "")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("TalkMedia: groups of $messageId not sent: $e")
                return false
            }
        }
        // As it is by now.
        store.message(messageId)?.takeIf { !it.deleted }?.let { takeSeams(it, seams) }
        true
    }

    /**
     * Takes item [itemId] out of my message [messageId] for everyone (2026-11-28, hen: "i want to be able to delete image
     * from message"; asked whether the peer can download it again with the key it has: no, the server no longer gives it). The chat is
     * told with a quiet edit; its previews, clip and uploaded original leave this chat on the server (gone from it when
     * no other chat has them) and this phone, and a later request for its original is refused (the item is gone).
     * False: not mine, gone, or the message's only item (that is deleting the message).
     */
    suspend fun removeItem(messageId: String, itemId: String): Boolean {
        val message = store.message(messageId)?.takeIf { it.outgoing && !it.deleted } ?: return false
        val media = message.media ?: return false
        val item = media.items.firstOrNull { it.id == itemId } ?: return false
        if (media.items.size < 2) return false
        val rest = media.copy(items = PictureGroups.without(media.items, itemId))
        val updated = message.copy(media = rest, body = fallback(rest))
        store.putMessage(updated)
        onRemoved(itemId)
        publish()
        // Gone for the others at once (2026-11-28, hen: "delete them from other peer instantly"); this phone's files and
        // the server's copy wait [UNDO_MS] for [undoRemoval], which puts the item back for everyone.
        val key = "$messageId/$itemId"
        removing.remove(key)?.second?.cancel()
        val cleanup: suspend () -> Unit = {
            removing.remove(key)
            cleanups.remove(key)
            store.removeMediaSource(messageId, "$itemId$JOINS")
            uploading.remove(key)?.cancel()
            val original = store.mediaSource(messageId, "$itemId$ORIGINAL_BLOB")
            original?.let { files.deleteOriginal(it) }
            val blobs = item.parts.map { it.blob } + listOfNotNull(original)
            for (blob in blobs) if (!named(blob, "")) files.delete(blob)
            _originals.update { all -> all - key }
            val (peer, group) = conversationOf(message.user)
            for (blob in blobs) {
                uploaded.remove("$blob@${message.user}")
                runCatching { this@MediaSharing.blobs.unshare(blob, peer, group) }
            }
        }
        val later = scope?.launch { delay(com.chencohen.ptt.messaging.UNDO_MS); cleanup() }
        if (later == null) cleanup() else {
            removing[key] = message to later
            cleanups[key] = cleanup
        }
        // Behind its joining, when that is on its way: the other way round it would stay on their phones.
        if (message.status != MessageStatus.PENDING) telling.withLock { if (!joins(messageId, itemId)) tellRemoved(message.user, messageId, itemId) }
        return true
    }

    private suspend fun tellRemoved(chat: String, messageId: String, itemId: String) =
        send(chat, Content(edit = EditContent(messageId, editedAt = now(), removedItem = itemId)), PushKind.SYNC, "")

    // ---- photos that join a message (hen, 2026-12-28) ----

    /** Held while the chat is told that an item joined a message or left it, so the two keep their order. */
    private val telling = Mutex()

    /** The messages whose joined items go up now, and the items the server refused in this run of the app. */
    private val joining = HashMap<String, Mutex>()
    private val refused = mutableSetOf<String>()

    /** Items of a message of mine that joined it still go up ([joined]), or no longer. */
    var onJoining: (messageId: String, going: Boolean) -> Unit = { _, _ -> }

    /** Item [itemId] is in my message [messageId] here, and the chat doesn't know of it yet. */
    fun joins(messageId: String, itemId: String): Boolean = store.mediaSource(messageId, "$itemId$JOINS") != null

    /** Messages an item joined, some of them told since: [unsent] keeps those with one still to tell. From before the app was closed too. */
    private var joined: Set<String>? = null

    /** My messages with an item that joined and hasn't gone yet: they look unsent until it has. */
    internal fun unsent(): Set<String> {
        val some = joined ?: store.mediaSourcesEnding(JOINS)
        val left = if (some.isEmpty()) some else some.filterTo(HashSet()) { id -> store.message(id)?.takeIf { !it.deleted }?.media?.items.orEmpty().any { joins(id, it.id) } }
        joined = left
        return left
    }

    /** The server won't take it: it stays on this phone. */
    fun refused(messageId: String, itemId: String): Boolean = "$messageId/$itemId" in refused

    /**
     * [source] read and put at the end of my message [messageId], whether that went already or not; [tellJoined] sends it.
     * Null: it can't be read, the message is gone, or it is full ([MAX_ITEMS]).
     */
    suspend fun join(messageId: String, source: String): AttachmentContent? {
        fun open() = store.message(messageId)?.takeIf { it.outgoing && !it.deleted && (it.media?.items?.size ?: MAX_ITEMS) < MAX_ITEMS }
        val chat = open()?.user ?: return null
        val widths = screens(chat)
        val read = try {
            preparer?.prepare(source) { PreviewSpec.widths(widths, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return null
        // As it is by now.
        val message = open() ?: return null
        val item = seal(messageId, read)
        addJoined(message, item)
        publish()
        return item
    }

    /** Whether an item, a live film, has nothing to play yet: the chat isn't told of it until it does ([com.chencohen.ptt.media.live.LiveFilms]). */
    internal var notYet: (itemId: String) -> Boolean = { false }

    /** [item] stands at the end of my [message] here from now on. */
    internal fun addJoined(message: TextMessage, item: AttachmentContent) {
        store.putMediaSource(message.id, "${item.id}$JOINS", "1")
        joined = joined?.plus(message.id)
        val media = message.media!!.let { it.copy(items = it.items + item) }
        store.putMessage(message.copy(media = media, body = fallback(media)))
    }

    /** Item [itemId] of my [message], of which nobody was told, isn't there after all. */
    internal fun dropJoined(message: TextMessage, itemId: String) {
        store.removeMediaSource(message.id, "$itemId$JOINS")
        val media = message.media!!.let { m -> m.copy(items = PictureGroups.without(m.items, itemId)) }
        store.putMessage(message.copy(media = media, body = fallback(media)))
    }

    /** What of [message] goes with it now: all but what joined it while it went up, whose own previews aren't there yet. */
    internal fun ready(message: TextMessage): MediaContent? {
        val media = message.media ?: return null
        val there = media.items.filter { item -> !joins(message.id, item.id) || !notYet(item.id) && item.uploaded.all { "${it.blob}@${message.user}" in uploaded } }
        return if (there.isEmpty() || there.size == media.items.size) media else media.copy(items = there)
    }

    /** [message] went with [sent]: what was in it is told, what was taken out while it went is told too, and the rest follows. */
    internal suspend fun went(message: TextMessage, sent: MediaContent) {
        val now = store.message(message.id)?.media?.items.orEmpty().map { it.id }
        for (item in sent.items) {
            store.removeMediaSource(message.id, "${item.id}$JOINS")
            if (item.id !in now && store.message(message.id) != null) telling.withLock { tellRemoved(message.user, message.id, item.id) }
        }
        scope?.launch { tellJoined(message.id) }
    }

    /**
     * Uploads the items that joined my message [messageId], one after another in their order, and tells the chat of each, with
     * no notification. What a broken connection stops is tried again a few times, and once connected ([tellAllJoined]).
     */
    suspend fun tellJoined(messageId: String) {
        val lock = joining.getOrPut(messageId) { Mutex() }
        // Whoever has it takes the new one too.
        if (!lock.tryLock()) return
        var tries = 0
        try {
            while (true) {
                val message = store.message(messageId)?.takeIf { it.outgoing && !it.deleted && it.status != MessageStatus.PENDING && it.status != MessageStatus.FAILED } ?: return
                val item = message.media?.items?.firstOrNull { joins(messageId, it.id) && !refused(messageId, it.id) && !notYet(it.id) } ?: return
                onJoining(messageId, true)
                try {
                    putPreviews(message.copy(media = message.media.copy(items = listOf(item))))
                    telling.withLock {
                        // Taken back while it went up.
                        val now = store.message(messageId)?.takeIf { !it.deleted }?.media?.items?.firstOrNull { it.id == item.id } ?: return@withLock
                        send(message.user, Content(photos = PhotosContent(messageId, now)), PushKind.SYNC, "")
                        store.removeMediaSource(messageId, "${item.id}$JOINS")
                        println("TalkPhotos: ${item.id} joined $messageId, ${store.message(messageId)?.media?.items?.size} in it")
                    }
                    tries = 0
                    publish()
                    changed(message, item.id)
                    uploadAhead(messageId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    println("TalkPhotos: ${item.id} of $messageId not told: $e")
                    val never = e is MissingPreviewException || e is BlobException && e.status in 400..499 && e.status !in listOf(408, 409, 429)
                    if (never) {
                        refused += "$messageId/${item.id}"
                        publish()
                    } else {
                        if (e is com.chencohen.ptt.relay.SocketUnavailableException || ++tries >= JOIN_TRIES) return
                        delay(JOIN_AGAIN_MS * tries)
                    }
                }
            }
        } finally {
            lock.unlock()
            onJoining(messageId, false)
        }
    }

    /** Once connected: the items that joined a message and weren't told, from before the app was closed too. */
    internal suspend fun tellAllJoined() {
        for (message in mediaMessages()) if (message.outgoing && message.media!!.items.any { joins(message.id, it.id) }) tellJoined(message.id)
    }

    /** [item] joins [message] (someone's, or mine from another phone), by its sender ([Messaging] checks): at its end, silently. */
    internal fun takeJoined(message: TextMessage, item: AttachmentContent): Boolean {
        val media = message.media ?: return false
        if (media.items.size >= MAX_ITEMS || media.items.any { it.id == item.id }) return false
        val checked = accept(MediaContent(items = listOf(item)), media.items.firstOrNull()?.originDevice ?: 0)?.items?.singleOrNull() ?: return false
        val now = media.copy(items = media.items + checked)
        store.putMessage(message.copy(media = now, body = fallback(now)))
        publish()
        return true
    }

    /** Items taken out of my messages moments ago, by "message/item": the message as it was, and the cleanup that waits. */
    private val removing = HashMap<String, Pair<TextMessage, Job>>()
    private val cleanups = HashMap<String, suspend () -> Unit>()

    /** Ends the Undo of item [itemId] of [messageId] now (2026-11-28, hen: "add button delete now"): its files go at once. */
    suspend fun removeNow(messageId: String, itemId: String) {
        val key = "$messageId/$itemId"
        val (_, job) = removing[key] ?: return
        job.cancel()
        cleanups.remove(key)?.invoke()
    }

    /**
     * Puts item [itemId] back into my message [messageId] within [UNDO_MS] of [removeItem] (2026-11-28, hen: "allow to
     * undo deleted image"): here, at its place, and on the others' phones (RestoreContent with all its items).
     */
    suspend fun undoRemoval(messageId: String, itemId: String): Boolean {
        val (before, job) = removing.remove("$messageId/$itemId") ?: return false
        cleanups.remove("$messageId/$itemId")
        job.cancel()
        val item = before.media?.items?.firstOrNull { it.id == itemId } ?: return false
        val now = store.message(messageId)?.takeIf { !it.deleted } ?: return false
        val media = now.media ?: return false
        if (media.items.any { it.id == itemId }) return false
        // At its old place among the items there now.
        val order = before.media.items.map { it.id }
        // The one after it met the one before it as it went ([PictureGroups.without]): its seam is as it was, unless turned since.
        val met = PictureGroups.choices(PictureGroups.without(before.media.items, itemId))
        val was = PictureGroups.choices(before.media.items)
        val there = media.items.map { i ->
            val old = was[i.id]
            if (old != null && met[i.id]?.let { it.together == i.together && it.togetherAt == i.togetherAt } == true) i.copy(together = old.together, togetherAt = old.togetherAt) else i
        }
        val items = (there + item).sortedBy { i -> order.indexOf(i.id).let { if (it < 0) Int.MAX_VALUE else it } }
        val back = media.copy(items = items)
        val updated = now.copy(media = back, body = fallback(back))
        store.putMessage(updated)
        publish()
        // Taken out before the chat knew of it: it joins as it would have.
        if (joins(messageId, itemId)) scope?.launch { tellJoined(messageId) }
        else if (updated.status != MessageStatus.PENDING) send(
            updated.user,
            Content(restore = RestoreContent(updated.id, updated.body, updated.at, updated.editedAt ?: 0L, ready(updated), updated.face)),
            PushKind.SYNC, "",
        )
        return true
    }

    /** Item [itemId] of [message] (someone's, or mine from another phone) taken out by its sender: gone from here too. */
    internal fun takeRemoval(message: TextMessage, itemId: String): Boolean {
        val media = message.media ?: return false
        val item = media.items.firstOrNull { it.id == itemId } ?: return false
        if (media.items.size < 2) return false
        val rest = media.copy(items = PictureGroups.without(media.items, itemId))
        store.putMessage(message.copy(media = rest, body = fallback(rest)))
        opening.remove("${message.id}/$itemId")?.cancel()
        for (part in item.parts) if (!named(part.blob, "")) files.delete(part.blob)
        store.mediaSource(message.id, "$itemId$ORIGINAL_BLOB")?.let { files.deleteOriginal(it) }
        _originals.update { all -> all - "${message.id}/$itemId" }
        publish()
        return true
    }

    /** The previews [blobs] my sent [message] no longer names: gone from this phone and from its chat on the server. */
    private fun dropOld(message: TextMessage, blobs: List<String>) {
        for (blob in blobs) if (!named(blob, message.id)) files.delete(blob)
        val (peer, group) = conversationOf(message.user)
        scope?.launch {
            for (blob in blobs) {
                uploaded.remove("$blob@${message.user}")
                runCatching { this@MediaSharing.blobs.unshare(blob, peer, group) }
            }
        }
    }

    /**
     * [preview] sealed under a new blob id, and kept: with a key derived from item key [key], or (null) a random key of
     * its own, carried in the part.
     */
    internal fun sealPreview(key: ByteArray?, p: PreparedPreview, kind: MediaCrypto.Part = MediaCrypto.Part.PREVIEW): PartContent {
        val blob = blobId()
        val own = if (key == null) random.nextBytes(MediaCrypto.KEY_BYTES) else null
        val sealed = MediaCrypto.sealAll(own ?: MediaCrypto.partKey(key!!, blob, kind), blob, p.bytes)
        files.write(blob, sealed, sent = true)
        return PartContent(blob = blob, size = p.bytes.size.toLong(), width = p.width, height = p.height, mime = p.mime, key = own ?: ByteArray(0))
    }

    /**
     * [clip] sealed chunk by chunk under a new blob id, with a key derived from item key [key], and kept as it is sealed
     * (2026-12-11, hen: clips of any length): never whole in memory. Null when it couldn't be read whole.
     */
    private suspend fun sealClip(key: ByteArray, clip: PreparedClip): PartContent? {
        val blob = blobId()
        val partKey = MediaCrypto.partKey(key, blob, MediaCrypto.Part.CLIP)
        val reader = clip.open() ?: return null
        try {
            val chunks = MediaCrypto.chunkCount(clip.size)
            val buffer = ByteArray(MediaCrypto.CHUNK)
            for (index in 0 until chunks) {
                val last = index == chunks - 1
                val want = if (last) (clip.size - index * MediaCrypto.CHUNK).toInt() else MediaCrypto.CHUNK
                var filled = 0
                while (filled < want) {
                    val got = reader.read(want - filled) ?: break
                    got.copyInto(buffer, filled)
                    filled += got.size
                }
                if (filled != want) return null.also { files.dropGrowing(blob) }
                files.appendGrowing(blob, MediaCrypto.sealChunk(partKey, blob, index, last, buffer.copyOf(want)))
            }
            if (reader.read(1) != null) return null.also { files.dropGrowing(blob) }
            files.finishGrowing(blob, sent = true)
        } catch (e: Exception) {
            files.dropGrowing(blob)
            throw e
        } finally {
            reader.close()
        }
        return PartContent(blob = blob, size = clip.size, width = clip.width, height = clip.height, mime = clip.mime, key = ByteArray(0))
    }

    /**
     * [again]'s item in message [message]: the same previews and poster (the same blobs), its own id, and not the
     * item's key (2026-11-28, Fable's review: chat A's key mustn't open what is made later for chat B): each part
     * carries its own key, so this chat gets the keys of exactly those files. Its original gets its own key too.
     */
    private fun again(message: String, again: Again): AttachmentContent {
        val itemId = newId()
        store.putMediaSource(message, itemId, again.source)
        store.putMediaSource(message, "$itemId$FROM", "${again.message.id}/${again.item.id}")
        val item = again.item
        fun keyed(part: PartContent, kind: MediaCrypto.Part) = part.copy(key = keyOf(item, part, kind), growing = false)
        return item.copy(
            id = itemId, text = "", originDevice = 0, key = ByteArray(0), mainAt = 0, together = AttachmentContent.BY_TIME, togetherAt = 0,
            shape = AttachmentContent.BY_PHONE, shapeAt = 0,
            previews = item.previews.map { keyed(it, MediaCrypto.Part.PREVIEW) },
            poster = item.poster?.let { keyed(it, MediaCrypto.Part.POSTER) },
            clip = item.clip?.let { keyed(it, MediaCrypto.Part.CLIP) },
            live = item.live?.let { it.copy(index = keyed(it.index, MediaCrypto.Part.LIVE_INDEX)) },
        )
    }

    /**
     * [item], shared before, with when and where it was taken read again from its file where it has neither (2026-11-28,
     * hen: "why no time above image?": a picture first shared before they were read right came again without them).
     */
    private suspend fun withTakenWhere(item: AttachmentContent, source: String): AttachmentContent {
        if (item.takenAt > 0 && item.hasPlace) return item
        val read = preparer?.takenWhere(source) ?: return item
        val time = item.takenAt <= 0 && read.takenAt > 0
        val place = !item.hasPlace && read.hasPlace
        return item.copy(
            takenAt = if (time) read.takenAt else item.takenAt, takenOffsetMin = if (time) read.takenOffsetMin else item.takenOffsetMin,
            latE7 = if (place) read.latE7 else item.latE7, lonE7 = if (place) read.lonE7 else item.lonE7, hasPlace = item.hasPlace || place,
        )
    }

    /** The key of [part] of [item]: its own, else derived from the item's. */
    internal fun keyOf(item: AttachmentContent, part: PartContent, kind: MediaCrypto.Part): ByteArray =
        part.key.takeIf { it.size == MediaCrypto.KEY_BYTES } ?: MediaCrypto.partKey(item.key, part.blob, kind)

    /**
     * The key of the original [blob] of [itemId] in [messageId]: its own (a re-shared item's, kept when it went up or
     * came in its reply), else derived from the item's key. Null: neither is known.
     */
    private fun originalKey(messageId: String, item: AttachmentContent, blob: String): ByteArray? {
        store.mediaSource(messageId, "${item.id}$ORIGINAL_KEY")?.split(':')?.takeIf { it.size == 2 && it[0] == blob }?.let { (_, hex) ->
            return hexBytes(hex)?.takeIf { it.size == MediaCrypto.KEY_BYTES }
        }
        return item.key.takeIf { it.size == MediaCrypto.KEY_BYTES }?.let { MediaCrypto.partKey(it, blob, MediaCrypto.Part.ORIGINAL) }
    }

    /** The original of [item] in [messageId] as this phone knows it on the server: its blob and that file's own key (JournalBackup). */
    internal fun originalOnServer(messageId: String, item: AttachmentContent): OriginalOnServer? {
        val blob = store.mediaSource(messageId, "${item.id}$ORIGINAL_BLOB")?.takeIf { validBlob(it) } ?: return null
        return originalKey(messageId, item, blob)?.let { OriginalOnServer(blob, it, packingOf(messageId, item.id, blob)) }
    }

    /** How the original [blob] of item [itemId] is packed on the server; null: it is the file as it is. */
    private fun packingOf(messageId: String, itemId: String, blob: String): Packing? = Packing.of(store.mediaSource(messageId, "$itemId$PACKED"), blob)

    private fun keepPacking(messageId: String, itemId: String, packing: Packing?) {
        if (packing != null) store.putMediaSource(messageId, "$itemId$PACKED", packing.toString()) else store.removeMediaSource(messageId, "$itemId$PACKED")
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    /** One original is packed at a time: each is held whole in memory. */
    private val onePacked = kotlinx.coroutines.sync.Mutex()

    /** [item]'s original packed for [chat]'s phones; null: it goes as it is, as does one that began to go up so. */
    private suspend fun packed(messageId: String, chat: String, item: AttachmentContent, source: String): PackedOriginal? {
        val preparer = preparer ?: return null
        if (!unpacks(chat) || !PackedOriginal.fits(item)) return null
        val began = store.mediaSource(messageId, "${item.id}$PART")
        if (began != null && packingOf(messageId, item.id, began) == null && (store.mediaSource(messageId, "${item.id}$PART_DONE")?.toLongOrNull() ?: 0) > 0) return null
        return onePacked.withLock { PackedOriginal.of(preparer, source, item) }
    }

    private fun keepOriginalKey(messageId: String, itemId: String, blob: String, key: ByteArray) {
        store.putMediaSource(messageId, "$itemId$ORIGINAL_KEY", "$blob:" + key.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') })
    }

    private fun hexBytes(hex: String): ByteArray? =
        if (hex.length % 2 != 0) null else runCatching { ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() } }.getOrNull()

    /** [item] with its own key; its previews sealed and kept (this phone shows them, and uploads them). */
    private fun seal(message: String, item: PreparedItem): AttachmentContent {
        val key = random.nextBytes(MediaCrypto.KEY_BYTES)
        val itemId = newId()
        val previews = item.previews.map { sealPreview(key, it) }
        if (item.source.isNotEmpty()) store.putMediaSource(message, itemId, item.source)
        return AttachmentContent(
            id = itemId, kind = item.kind, key = key, sha256 = item.sha256, size = item.size, mime = item.mime,
            name = item.name.take(MAX_NAME), width = item.width, height = item.height, durationMs = item.durationMs,
            takenAt = item.takenAt, takenOffsetMin = item.takenOffsetMin, latE7 = item.latE7, lonE7 = item.lonE7,
            hasPlace = item.hasPlace, previews = previews, thumb = item.thumb,
        )
    }

    private val _encoding = MutableStateFlow<Map<String, Float>>(emptyMap())

    /** Each video of mine whose clip is being made now, 0 to 1, by item id; gone once done. */
    val encoding: StateFlow<Map<String, Float>> = _encoding.asStateFlow()

    /**
     * Makes the clips of message [messageId]'s videos (a draft's, or one kept to send) that have none, one at a time, and
     * puts each on its item (2026-11-28, hen). A video taken out meanwhile, or a message gone already, drops its clip.
     */
    private suspend fun makeClips(messageId: String) {
        val preparer = preparer ?: return
        val message = drafts[messageId] ?: store.message(messageId) ?: return
        // Tried once already (too long for a clip, or the encoder refused it): not made again on each retry.
        val waiting = message.media?.items.orEmpty().filter { item ->
            item.kind == MediaKind.VIDEO && item.clip == null && item.key.size == MediaCrypto.KEY_BYTES && item.id !in clipsTried &&
                store.mediaSource(messageId, item.id) != null
        }
        // Each shows at 0 while it waits its turn in the queue.
        _encoding.update { it + waiting.filter { item -> item.id !in it }.associate { item -> item.id to 0f } }
        try {
            for (item in waiting) makeClip(messageId, item, preparer)
        } finally {
            _encoding.update { it - waiting.map { item -> item.id }.toSet() }
        }
    }

    private suspend fun makeClip(messageId: String, item: AttachmentContent, preparer: MediaPreparer) {
        val source = store.mediaSource(messageId, item.id) ?: return
        val made = try {
            // One video is made at a time, in the order they were sent or picked; the others wait at 0.
            encoder.withLock {
                preparer.clip(source, item.width, item.height, item.durationMs) { f -> _encoding.update { it + (item.id to f.coerceIn(0f, 1f)) } }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            _encoding.update { it - item.id }
        }
        // Ended, with a clip or without one; a Stop (cancelled above) leaves it to be made on Retry.
        clipsTried += item.id
        made?.let { clip ->
            try {
                sealClip(item.key, clip)?.let { putClip(messageId, item.id, it) }
            } finally {
                clip.dispose()
            }
        }
    }

    /** The queue of clips being made (one at a time) and of previews and clips going up (one file at a time); both fair, first come first served. */
    private val encoder = Mutex()
    private val uploader = Mutex()

    /** The videos whose clip was made or given up on in this run of the app (a stopped one isn't among them). */
    private val clipsTried = mutableSetOf<String>()

    /**
     * Stops making and uploading what my message [messageId] waits for (2026-12-06, hen: the sending notification's
     * Stop): its clips being made and its draft's uploads. What went up stays; Retry goes on from there.
     */
    fun stopSending(messageId: String) {
        draftUploads.remove(messageId)?.cancel()
    }

    private fun putClip(messageId: String, itemId: String, clip: PartContent) {
        fun with(m: TextMessage) = m.copy(media = m.media?.copy(items = m.media.items.map { if (it.id == itemId) it.copy(clip = clip) else it }))
        drafts[messageId]?.let { draft ->
            if (draft.media?.items?.any { it.id == itemId } == true) drafts[messageId] = with(draft) else files.delete(clip.blob)
            return
        }
        val kept = store.message(messageId)?.takeIf { m -> m.status == MessageStatus.PENDING && m.media?.items?.any { it.id == itemId } == true }
            ?: return files.delete(clip.blob)
        store.putMessage(with(kept))
        publish()
    }

    /**
     * Uploads the previews of [message] (this phone's, not sent yet) to the server, for its chat; again after a broken
     * upload, from where it left off. Throws [BlobException] when the server refuses one (403: no longer allowed),
     * [MissingPreviewException] when a preview to upload is gone from this phone.
     */
    suspend fun upload(sending: TextMessage) {
        // Left in the map while it is waited for, so a Stop ([stopSending]) can stop it.
        draftUploads[sending.id]?.join()
        draftUploads.remove(sending.id)
        // A clip that wasn't made (Send came before a Stop, or the app was closed while it was made) is made now.
        makeClips(sending.id)
        // As kept now: a video's clip may have been put on it meanwhile.
        val message = store.message(sending.id) ?: sending
        putPreviews(message)
        message.media?.items?.forEach { changed(message, it.id) }
        uploadAhead(message.id)
    }

    /**
     * Uploads the originals of what this phone shared in [messageId] that may go now ([waitsOf]: by default on Wi-Fi
     * while charging; 2026-12-06, hen), so they open for anyone, even with this phone off or the file gone from it, for
     * as long as the server keeps them. The chat is told as when someone asks (a READY reply). What waits goes later
     * ([uploadPending], [conditionsChanged]).
     */
    fun uploadAhead(messageId: String) {
        val message = store.message(messageId)?.takeIf { it.outgoing && !it.deleted } ?: return
        for (item in message.media?.items.orEmpty()) {
            val source = pendingSource(message, item) ?: continue
            if (waitsOf(message, item, source) == 0) startUpload(message, item, source)
        }
    }

    /**
     * Deletes from the server the previews of drafts the app was closed with (never sent: [MessagingStore.draftUploads]),
     * once connected on the next start. One a message or an open draft names stays.
     */
    suspend fun dropLeftDrafts() {
        val open = drafts.values.flatMap { m -> m.media?.items.orEmpty().flatMap { it.uploaded } }.map { it.blob }.toSet()
        for ((blob, chat) in store.draftUploads()) {
            if (blob in open) continue
            val sent = mediaMessages().any { m -> m.media?.items.orEmpty().any { item -> item.parts.any { it.blob == blob } } }
            if (!sent) {
                val (peer, group) = conversationOf(chat)
                try {
                    blobs.unshare(blob, peer, group)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    continue // Tried again on the next start.
                }
                files.delete(blob)
            }
            store.removeDraftUpload(blob)
        }
    }

    /**
     * What this phone shared and hasn't uploaded the originals of yet goes up now where it may (at start, on Wi-Fi or a
     * charger, from the platform's background run); what still waits for Wi-Fi or a charger is handed to the platform.
     */
    fun uploadPending() {
        for (message in mediaMessages().filter { it.outgoing && it.status != MessageStatus.PENDING && refetchable(it) }) uploadAhead(message.id)
        waiting().filter { !it.uploading && WaitFor.conditions(it.waitFor) }
            .map { WaitFor.has(it.waitFor, WaitFor.EITHER) }.distinct().forEach { onWaitingForConditions(it) }
    }

    /**
     * Wi-Fi, the charger or Settings › Storage changed: an upload that may no longer go pauses (what the server has
     * stays, and it goes on from there), and what may go now starts.
     */
    fun conditionsChanged() {
        for ((key, job) in uploading.toMap()) {
            if (!job.isActive || key.contains(PREVIEW_ANSWER)) continue
            val (messageId, itemId) = key.split('/').takeIf { it.size == 2 } ?: continue
            val message = store.message(messageId) ?: continue
            val item = message.media?.items?.firstOrNull { it.id == itemId } ?: continue
            val source = store.mediaSource(messageId, itemId) ?: continue
            if (waitsOf(message, item, source) != 0) job.cancel()
        }
        uploadPending()
    }

    /**
     * The original of [item] of my [message] still to go up: its source, when it is readable as far as known, not on
     * the server (nor shared from an earlier message's), and the message still kept there.
     */
    private fun pendingSource(message: TextMessage, item: AttachmentContent): String? {
        if (!message.outgoing || message.deleted || !refetchable(message)) return null
        val source = store.mediaSource(message.id, item.id) ?: return null
        if (store.mediaSource(message.id, "${item.id}$SOURCE_GONE") != null) return null
        if (uploadedRecently(message.id, item.id)) return null
        // Shared again from an earlier message: its original is already there (shared to this chat on request).
        if (store.mediaSource(message.id, "${item.id}$FROM") != null) return null
        return source
    }

    /** What [item]'s original waits for before it goes up ([WaitFor] bits; 0: now), by Settings › Storage and who asked. */
    private fun waitsOf(message: TextMessage, item: AttachmentContent, source: String): Int {
        val policy = uploadPolicy()
        val wifi = unmetered()
        val plugged = charging()
        val ahead = OriginalUploads.ahead(policy, item.kind == com.chencohen.ptt.messaging.MediaKind.IMAGE, wifi, plugged)
        if (ahead == 0) return 0
        val asked = askedOf(message.id, item.id) ?: return ahead
        val waits = OriginalUploads.requested(policy, wifi, plugged, answered = asked.mode == ASKED_WAIT, now = asked.mode == ASKED_NOW, plugged = pluggedIn())
        // Saving battery (2026-12-22, hen): what would go at once for them waits for the charger, unless I said now.
        if (waits != 0 || asked.mode == ASKED_NOW || !saving()) return waits
        return if (policy.requests == RequestedOriginals.WIFI_OR_CHARGING) WaitFor.CHARGING or WaitFor.EITHER else WaitFor.CHARGING
    }

    /** Who asked for an item's original and what I said ([ASKED_WAIT], [ASKED_NOW]; [ASKED_OPEN] not yet). */
    private class Asked(val mode: String, val askers: List<String>)

    private fun askedOf(messageId: String, itemId: String): Asked? =
        store.mediaSource(messageId, "$itemId$ASKED")?.split('|', limit = 2)?.let { f ->
            Asked(f[0], f.getOrNull(1)?.split(',')?.filter { it.isNotEmpty() }.orEmpty())
        }

    private fun putAsked(messageId: String, itemId: String, asked: Asked?) {
        if (asked == null) store.removeMediaSource(messageId, "$itemId$ASKED")
        else store.putMediaSource(messageId, "$itemId$ASKED", asked.mode + "|" + asked.askers.joinToString(","))
    }

    /**
     * Puts [item]'s original up now as one resumable blob (its id kept until it is complete, so a broken or paused
     * upload goes on from what the server has), telling whoever asked once its first piece is there, and the chat once
     * it is all there when nobody asked.
     */
    private fun startUpload(message: TextMessage, item: AttachmentContent, source: String) {
        val scope = scope ?: return
        val key = "${message.id}/${item.id}"
        if (uploading[key]?.isActive == true) return
        val chat = message.user
        val copy = preparer?.temporaryCopy(source) == true
        uploading[key] = scope.launch {
            val packed = try {
                packed(message.id, chat, item, source)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            // It goes on as it began only with the very same bytes: a blob's id never seals two files (MediaCrypto.partKey).
            val began = store.mediaSource(message.id, "${item.id}$PART")?.takeIf { validBlob(it) }
            val goesOn = began?.takeIf { packingOf(message.id, item.id, it)?.sha256 == packed?.let { p -> hex(p.sha256) } }
            val id = goesOn ?: blobId().also { new ->
                if (began != null) runCatching { blobs.delete(began) }
                store.removeMediaSource(message.id, "${item.id}$PART_DONE")
                keepPacking(message.id, item.id, packed?.let { Packing(new, it.bytes.size.toLong(), hex(it.sha256)) })
                store.putMediaSource(message.id, "${item.id}$PART", new)
            }
            var toldGrowing = false
            val reply = { status: Int, part: PartContent? -> MediaReplyContent(message.id, item.id, MediaPart.ORIGINAL, status, part) }
            val result = try {
                uploadOriginal(chat, message, item, source, id, packed, progress = { done ->
                    store.putMediaSource(message.id, "${item.id}$PART_DONE", done.toString())
                    _uploadDone.update { it + (key to done) }
                }) {
                    // Someone waits for it: they fetch it as it grows.
                    if (askedOf(message.id, item.id)?.askers?.isNotEmpty() == true) {
                        toldGrowing = true
                        send(chat, Content(mediaReply = reply(MediaReplyStatus.READY, part(message.id, id, item, growing = true))), PushKind.NONE, "")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null // Broken off (the network, the server): what the server has stays, and the next run goes on from it.
            } finally {
                _uploadDone.update { it - key }
            }
            val askers = askedOf(message.id, item.id)?.askers.orEmpty()
            fun logAll(result: Int) = askers.forEach { who ->
                val (user, device) = who.split(':').let { it[0] to (it.getOrNull(1)?.toIntOrNull() ?: 0) }
                logRequest(OriginalRequest(now(), chat, user, device, message.id, item.id, result))
            }
            when (result) {
                MediaReplyStatus.READY -> {
                    store.removeMediaSource(message.id, "${item.id}$PART")
                    store.removeMediaSource(message.id, "${item.id}$PART_DONE")
                    store.putMediaSource(message.id, "${item.id}$ORIGINAL_BLOB", id)
                    store.putMediaSource(message.id, "${item.id}$ORIGINAL_UPLOADED", now().toString())
                    logAll(RequestResult.SENT)
                    putAsked(message.id, item.id, null)
                    // The original is on the server, which keeps it: a temporary copy goes, and the server's is the one
                    // read from now on (asked for, opened here).
                    if (copy) {
                        store.removeMediaSource(message.id, item.id)
                        if (!sharedElsewhere(source, message.id)) preparer?.dropCopy(source)
                    }
                    if (askers.isNotEmpty()) onAsks(chat)
                    if (!toldGrowing) {
                        // Told once the message itself is on the server (the reply names it).
                        val waited = withTimeoutOrNull(AHEAD_WAIT) {
                            while (store.message(message.id)?.status == MessageStatus.PENDING) delay(RETRY_WAIT)
                        }
                        if (waited != null) runCatching { send(chat, Content(mediaReply = reply(MediaReplyStatus.READY, part(message.id, id, item, growing = false))), PushKind.NONE, "") }
                    }
                }
                MediaReplyStatus.GONE, MediaReplyStatus.CHANGED -> {
                    runCatching { blobs.delete(id) }
                    store.removeMediaSource(message.id, "${item.id}$PART")
                    store.removeMediaSource(message.id, "${item.id}$PART_DONE")
                    logAll(if (result == MediaReplyStatus.GONE) RequestResult.GONE else RequestResult.CHANGED)
                    putAsked(message.id, item.id, null)
                    sourceGone(message, item.id)
                    if (askers.isNotEmpty()) {
                        onAsks(chat)
                        runCatching { send(chat, Content(mediaReply = reply(result, null)), PushKind.NONE, "") }
                    }
                }
                else -> Unit
            }
        }
    }

    /**
     * My answer to the requests for originals waiting in [chat] (the notification's buttons, 2026-12-06, hen): [atOnce],
     * they go at once on any network; else on Wi-Fi while charging ([decline] false) or not at all.
     */
    fun answerRequests(chat: String, atOnce: Boolean, decline: Boolean) {
        val scope = scope
        for (w in waiting().filter { it.chat == chat && it.askers.isNotEmpty() }) {
            val asked = askedOf(w.messageId, w.itemId) ?: continue
            if (decline) {
                asked.askers.forEach { who ->
                    val (user, device) = who.split(':').let { it[0] to (it.getOrNull(1)?.toIntOrNull() ?: 0) }
                    logRequest(OriginalRequest(now(), chat, user, device, w.messageId, w.itemId, RequestResult.DECLINED))
                }
                putAsked(w.messageId, w.itemId, null)
                val reply = MediaReplyContent(w.messageId, w.itemId, MediaPart.ORIGINAL, MediaReplyStatus.DECLINED, null)
                scope?.launch { runCatching { send(chat, Content(mediaReply = reply), PushKind.NONE, "") } }
            } else {
                putAsked(w.messageId, w.itemId, Asked(if (atOnce) ASKED_NOW else ASKED_WAIT, asked.askers))
                if (atOnce) uploadNow(w.messageId, w.itemId)
            }
        }
        if (!atOnce || decline) uploadPending()
        onAsks(chat)
    }

    /** Waiting to upload › Upload now: [itemId] of my [messageId] goes at once, on any network. */
    fun uploadNow(messageId: String, itemId: String) {
        val message = store.message(messageId) ?: return
        val item = message.media?.items?.firstOrNull { it.id == itemId } ?: return
        val source = pendingSource(message, item) ?: return
        putAsked(messageId, itemId, Asked(ASKED_NOW, askedOf(messageId, itemId)?.askers.orEmpty()))
        startUpload(message, item, source)
    }

    /**
     * My originals that aren't on the server yet and will go (by themselves, or because someone asked), newest first:
     * Settings › Storage › Waiting to upload, and the requests' notification.
     */
    fun waiting(): List<WaitingUpload> =
        mediaMessages().filter { it.outgoing && it.status != MessageStatus.PENDING }.sortedByDescending { it.at }.flatMap { message ->
            message.media?.items.orEmpty().mapNotNull { item ->
                val source = pendingSource(message, item) ?: return@mapNotNull null
                val asked = askedOf(message.id, item.id)
                val waits = waitsOf(message, item, source)
                if (WaitFor.has(waits, WaitFor.NEVER) && asked == null) return@mapNotNull null
                val key = "${message.id}/${item.id}"
                val going = uploading[key]?.isActive == true
                WaitingUpload(
                    message.id, item.id, message.user, item.kind, item.size, MediaCrypto.sealedSize(item.size),
                    done = _uploadDone.value[key] ?: store.mediaSource(message.id, "${item.id}$PART_DONE")?.toLongOrNull() ?: 0,
                    waitFor = if (going) 0 else waits, askers = asked?.askers.orEmpty(), uploading = going, at = message.at,
                )
            }
        }

    /**
     * Whether a background run has more to do: something is left that can go now (broken off), or that waits for
     * Wi-Fi or a charger, [either] of them or both.
     */
    fun leftFor(either: Boolean): Boolean = waiting().any {
        it.waitFor == 0 || (WaitFor.conditions(it.waitFor) && WaitFor.has(it.waitFor, WaitFor.EITHER) == either)
    }

    /** Whether item [itemId] of [messageId]'s original is on the server, as this phone knows (the viewer's button). */
    fun onServer(messageId: String, itemId: String): Boolean =
        store.mediaSource(messageId, "$itemId$ORIGINAL_BLOB") != null && uploadedRecently(messageId, itemId)

    private suspend fun putPreviews(message: TextMessage) {
        val media = message.media ?: return
        val group = Group.idOf(message.user)
        val total = media.items.sumOf { item -> item.uploaded.sumOf { MediaCrypto.sealedSize(it.size) } }.coerceAtLeast(1)
        var done = 0L
        _uploads.update { it + (message.id to 0f) }
        try {
            for (item in media.items) {
                val itemTotal = item.uploaded.sumOf { MediaCrypto.sealedSize(it.size) }
                var itemDone = 0L
                val reused = store.mediaSource(message.id, "${item.id}$FROM") != null
                for (part in item.uploaded) {
                    val mark = "${part.blob}@${message.user}"
                    // Shared before: made readable in this chat too, nothing uploaded (gone from the server: uploaded).
                    if (reused && mark !in uploaded && blobs.share(part.blob, if (group == null) message.user else null, group)) uploaded += mark
                    if (mark !in uploaded) transfer(item.id, itemDone, itemTotal)
                    if (mark in uploaded) {
                        itemDone += MediaCrypto.sealedSize(part.size)
                        done += MediaCrypto.sealedSize(part.size)
                        _uploads.update { it + (message.id to (done.toFloat() / total).coerceAtMost(1f)) }
                        continue
                    }
                    val sealedSize = files.sizeOf(part.blob).takeIf { it > 0 } ?: throw MissingPreviewException()
                    val peer = if (group == null) message.user else null
                    // A draft's is noted first, so one the app is closed with is deleted on the next start.
                    if (message.id in drafts) store.putDraftUpload(part.blob, message.user)
                    // One file goes up at a time, across every message and draft, in turn (2026-12-06, hen: "a smart
                    // queue"): each finishes sooner than all of them sharing the line would.
                    uploader.withLock {
                        putKept(part.blob, peer, group, media.keepDays) { offset ->
                            transfer(item.id, itemDone + offset, itemTotal)
                            _uploads.update { it + (message.id to ((done + offset).toFloat() / total).coerceAtMost(1f)) }
                        }
                    }
                    uploaded += mark
                    // Sent meanwhile: no longer a draft's.
                    if (message.id !in drafts) store.removeDraftUpload(part.blob)
                    itemDone += sealedSize
                    transfer(item.id, itemDone, itemTotal)
                    done += sealedSize
                    _uploads.update { it + (message.id to (done.toFloat() / total).coerceAtMost(1f)) }
                }
            }
        } finally {
            _uploads.update { it - message.id }
            _transfers.update { it - media.items.map { item -> item.id }.toSet() }
        }
    }

    /** What came in a message, checked: at most [MAX_ITEMS] items, each with a key and good blob ids; null: none. */
    fun accept(media: MediaContent?, originDevice: Int): MediaContent? {
        media ?: return null
        val items = media.items.take(MAX_ITEMS).filter { item ->
            val parts = item.parts
            // A key for the item, or one of its own for every part (shared again from another chat).
            (item.key.size == MediaCrypto.KEY_BYTES || parts.all { it.key.size == MediaCrypto.KEY_BYTES }) &&
                item.id.isNotEmpty() && item.previews.size <= PreviewSpec.MAX_PREVIEWS + 1 &&
                parts.all { validBlob(it.blob) && it.size >= 0 && (it.key.isEmpty() || it.key.size == MediaCrypto.KEY_BYTES) }
        }.map { it.copy(name = it.name.take(MAX_NAME), text = it.text.take(MAX_CAPTION), originDevice = if (it.originDevice == 0) originDevice else it.originDevice, previewCrop = null) }
        if (items.isEmpty()) return null
        return media.copy(caption = media.caption.take(MAX_CAPTION), items = items)
    }

    /**
     * The preview of item [itemId] of message [messageId] that fits this phone's screen, opened; from what this phone
     * keeps, else fetched from the server and kept. Null when it can't be had now (no network, gone from the server,
     * changed bytes).
     */
    suspend fun preview(messageId: String, itemId: String): ByteArray? {
        val message = store.message(messageId) ?: drafts[messageId] ?: return null
        val item = message.media?.items?.firstOrNull { it.id == itemId } ?: return null
        val part = PreviewSpec.pick(item.previews, myScreen().takeIf { it > 0 } ?: PreviewSpec.DEFAULT_WIDTH) ?: return null
        // Only a preview that just came changes what this phone holds: one read from here as the chat scrolls tells nobody.
        val kept = files.has(part.blob)
        val got = part(item, part, MediaCrypto.Part.PREVIEW, sent = message.outgoing)
            ?: if (part.blob in gone && !message.outgoing && message.id !in drafts && askAgain(message, item, part, MediaPart.PREVIEW)) {
                part(item, part, MediaCrypto.Part.PREVIEW, sent = false)
            } else null
        return got.also {
            if (it != null && !kept) {
                checkAll(messageId)
                if (message.id !in drafts) changed(message, item.id)
            }
        }
    }

    /**
     * Keeps the clip of video [itemId] of message [messageId] (its 1080p HEVC preview, an MP4) on this phone: fetched from
     * the server chunk by chunk into its file (2026-12-11, hen: clips of any length, never whole in memory), asked of the
     * sharer again when the server let it go. True once it is kept here; [streamClip] plays it.
     */
    suspend fun fetchClip(messageId: String, itemId: String): Boolean {
        val message = store.message(messageId) ?: drafts[messageId] ?: return false
        val item = message.media?.items?.firstOrNull { it.id == itemId } ?: return false
        val part = item.clip?.takeIf { validBlob(it.blob) && !it.growing } ?: return false
        if (files.has(part.blob)) return true
        if (keepClip(item, part, sent = message.outgoing)) return true
        return part.blob in gone && !message.outgoing && message.id !in drafts && askAgain(message, item, part, MediaPart.CLIP) &&
            keepClip(item, part, sent = false)
    }

    private val clipFetches = mutableMapOf<String, CompletableDeferred<Boolean>>()

    /** Clip [part] of [item] read from the server into its file, each chunk checked to open as it comes. */
    private suspend fun keepClip(item: AttachmentContent, part: PartContent, sent: Boolean): Boolean {
        val (waiter, fetch) = fetching.withLock {
            clipFetches[part.blob]?.let { it to false } ?: (CompletableDeferred<Boolean>().also { clipFetches[part.blob] = it } to true)
        }
        if (!fetch) return waiter.await()
        val key = keyOf(item, part, MediaCrypto.Part.CLIP)
        val chunks = MediaCrypto.chunkCount(part.size)
        val total = MediaCrypto.sealedSize(part.size)
        val lastSize = (total - (chunks - 1) * MediaCrypto.SEALED).toInt()
        val kept = try {
            files.dropGrowing(part.blob)
            var done = 0L
            var bytes = 0L
            var filled = 0
            val pending = ByteArray(MediaCrypto.SEALED)
            transfer(item.id, 0, total)
            blobs.readFrom(part.blob, 0, follow = false) { got ->
                var at = 0
                while (at < got.size) {
                    if (done >= chunks) throw BlobException(0, "More than the clip's size")
                    val last = done == chunks - 1
                    val need = if (last) lastSize else MediaCrypto.SEALED
                    val n = minOf(need - filled, got.size - at)
                    got.copyInto(pending, filled, at, at + n)
                    filled += n
                    at += n
                    if (filled == need) {
                        val sealed = pending.copyOf(need)
                        MediaCrypto.openChunk(key, part.blob, done, last, sealed) ?: throw BlobException(0, "A piece of the clip didn't open")
                        files.appendGrowing(part.blob, sealed)
                        done++
                        filled = 0
                        bytes += need
                        transfer(item.id, bytes, total)
                    }
                }
            }
            if (done == chunks) {
                gone -= part.blob
                files.finishGrowing(part.blob, sent)
                if (!sent) trimSoon()
                true
            } else {
                files.dropGrowing(part.blob)
                false
            }
        } catch (e: CancellationException) {
            files.dropGrowing(part.blob)
            waiter.complete(false)
            fetching.withLock { clipFetches.remove(part.blob) }
            _transfers.update { it - item.id }
            throw e
        } catch (e: BlobException) {
            files.dropGrowing(part.blob)
            if (e.status == 404) gone += part.blob
            false
        } catch (_: Exception) {
            files.dropGrowing(part.blob)
            false
        }
        _transfers.update { it - item.id }
        waiter.complete(kept)
        fetching.withLock { clipFetches.remove(part.blob) }
        return kept
    }

    /** Whether video [itemId]'s clip is kept here (it plays at once). */
    fun hasClip(messageId: String, itemId: String): Boolean {
        val item = store.message(messageId)?.media?.items?.firstOrNull { it.id == itemId } ?: return false
        return item.clip?.let { files.has(it.blob) } == true
    }

    /** Fetches message [messageId]'s pictures' previews now (its videos' too, and their clips, when [videos]); those that fail come later. */
    suspend fun fetchPreviews(messageId: String, videos: Boolean) {
        val items = store.message(messageId)?.media?.items.orEmpty()
        for (item in items) {
            if (item.kind == com.chencohen.ptt.messaging.MediaKind.VIDEO && !videos) continue
            if (item.previews.isNotEmpty()) preview(messageId, item.id)
            // A film that was live may be hours long: it comes as it is watched.
            if (item.clip != null && item.live == null) fetchClip(messageId, item.id)
        }
        checkAll(messageId)
    }

    private val waitingAll = mutableMapOf<String, CompletableDeferred<Unit>>()

    /** Returns once every item of message [messageId] that has a preview has it on this phone (the receipt waits for it). */
    suspend fun allPreviews(messageId: String) {
        val wait = fetching.withLock { waitingAll.getOrPut(messageId) { CompletableDeferred() } }
        checkAll(messageId)
        wait.await()
    }

    private suspend fun checkAll(messageId: String) {
        val items = store.message(messageId)?.media?.items ?: return
        if (!items.all { it.previews.isEmpty() || hasPreview(messageId, it.id) }) return
        fetching.withLock { waitingAll.remove(messageId) }?.complete(Unit)
    }

    /** Whether the preview this phone would show of [itemId] is kept here (drawn at once, no spinner). */
    fun hasPreview(messageId: String, itemId: String): Boolean {
        val item = store.message(messageId)?.media?.items?.firstOrNull { it.id == itemId } ?: return false
        val part = PreviewSpec.pick(item.previews, myScreen().takeIf { it > 0 } ?: PreviewSpec.DEFAULT_WIDTH) ?: return false
        return files.read(part.blob) != null
    }

    private suspend fun part(item: AttachmentContent, part: PartContent, kind: MediaCrypto.Part, sent: Boolean): ByteArray? {
        val key = keyOf(item, part, kind)
        files.read(part.blob)?.let { sealed ->
            MediaCrypto.openAll(key, part.blob, sealed)?.let { return it }
            files.delete(part.blob) // Changed on this phone's storage: fetched again.
        }
        val (waiter, fetch) = fetching.withLock {
            inFlight[part.blob]?.let { it to false } ?: (CompletableDeferred<ByteArray?>().also { inFlight[part.blob] = it } to true)
        }
        if (!fetch) return waiter.await()
        val plain = try {
            val sealed = download(part.blob, MediaCrypto.sealedSize(part.size)) { done, total -> transfer(item.id, done, total) }
            sealed?.let { MediaCrypto.openAll(key, part.blob, it) }?.also {
                files.write(part.blob, sealed, sent)
                if (!sent) trimSoon()
            }
        } catch (e: CancellationException) {
            waiter.complete(null)
            throw e
        } catch (e: BlobException) {
            if (e.status == 404) gone += part.blob
            null
        } catch (_: Exception) {
            null
        } finally {
            _transfers.update { it - item.id }
        }
        waiter.complete(plain)
        fetching.withLock { inFlight.remove(part.blob) }
        return plain
    }

    /**
     * Asks the phone that shared [item] to put [part] on the server again (the server removed it to make room, oldest
     * fetched first, or lost it), and waits for its answer: true once it is there. At most once an hour for a part.
     */
    private suspend fun askAgain(message: TextMessage, item: AttachmentContent, part: PartContent, which: Int): Boolean {
        val at = now()
        val asked = fetching.withLock {
            val last = askedAgain[part.blob]
            (last == null || at - last >= ASK_AGAIN_EVERY).also { if (it) askedAgain[part.blob] = at }
        }
        if (!asked) return false
        val key = "${message.id}/${item.id}$PREVIEW_ANSWER$which"
        val answer = CompletableDeferred<MediaReplyContent>()
        answers[key] = answer
        val owner = message.author ?: message.user
        runCatching {
            send(message.user, Content(mediaRequest = MediaRequestContent(message.id, item.id, which, width = part.width)), PushKind.MEDIA, owner)
        }.onFailure { answers.remove(key); return false }
        val reply = withTimeoutOrNull(ANSWER_WAIT) { answer.await() }
        answers.remove(key)
        return reply?.status == MediaReplyStatus.READY && reply.upload?.blob == part.blob
    }

    /**
     * Uploads blob [blob] as this phone keeps it, sealed: in pieces read from its file one at a time (2026-12-11: a clip
     * of any length is never whole in memory), so the progress moves smoothly; whole when the server can't take pieces.
     */
    private suspend fun putKept(blob: String, peer: String?, group: String?, keepDays: Int, progress: (Long) -> Unit = {}) {
        val size = files.sizeOf(blob).takeIf { it > 0 } ?: throw MissingPreviewException()
        // Bigger pieces for a big file (a long clip), so it isn't thousands of requests.
        val pieceSize = if (size > PIECE * 8L) PIECE.toLong() else PREVIEW_PIECE
        var offset = 0L
        var stuck = 0
        try {
            while (offset < size) {
                val n = minOf(size - offset, pieceSize).toInt()
                val piece = files.readPart(blob, offset, n)?.takeIf { it.size == n } ?: throw MissingPreviewException()
                val got = blobs.putMediaPiece(blob, peer, group, keepDays, false, size, offset, piece)
                stuck = if (got <= offset) stuck + 1 else 0
                if (stuck > 2) throw BlobException(409, "The server keeps another part")
                offset = got
                progress(offset)
            }
        } catch (e: BlobException) {
            if (e.status != 0) throw e
            blobs.put(blob, peer, group, files.read(blob) ?: throw MissingPreviewException())
        }
    }

    /** Blob [id] read whole; null when it isn't [expected] bytes (cut short, or not this part). */
    private suspend fun download(id: String, expected: Long, progress: (done: Long, total: Long) -> Unit = { _, _ -> }): ByteArray? {
        if (expected > MAX_PREVIEW_BYTES) return null
        // Read into one array of the expected size as it comes (2026-12-11, hen: the app ran out of memory playing a
        // video): no list of pieces beside it, which held a 45 MB clip twice.
        val out = ByteArray(expected.toInt())
        var size = 0L
        progress(0, expected)
        blobs.read(id) { bytes ->
            if (size + bytes.size > expected) throw BlobException(0, "More than the preview's size")
            bytes.copyInto(out, size.toInt())
            size += bytes.size
            progress(size, expected)
        }
        if (size != expected) return null
        gone -= id
        return out
    }

    // Originals (2026-11-28, hen): opening one quietly fetches the untouched file from the phone that shared it.

    /**
     * Opens the original of item [itemId] of message [messageId]: at once on the phone that shared it (where it is) or
     * when it is here already, else asked of the phone that shared it and fetched as it uploads ([originals] says how
     * it goes). A broken fetch goes on from where it stopped.
     */
    fun openOriginal(messageId: String, itemId: String) {
        val scope = scope ?: return
        val key = "$messageId/$itemId"
        if (opening[key]?.isActive == true) return
        val message = store.message(messageId) ?: return
        val item = message.media?.items?.firstOrNull { it.id == itemId } ?: return
        store.mediaSource(messageId, itemId)?.let { source ->
            // Read where it was shared from only once it is known to be readable (a lost pass fails quietly otherwise).
            opening[key] = scope.launch {
                if (readable(source)) {
                    sourceBack(message, itemId)
                    setOriginal(key, OriginalState.Ready(source, local = true))
                } else {
                    sourceGone(message, itemId)
                    setOriginal(key, OriginalState.Unreadable)
                }
            }
            return
        }
        store.mediaSource(messageId, "$itemId$ORIGINAL_BLOB")?.let { blob ->
            files.originalPath(blob)?.let {
                files.touchOriginal(blob)
                return setOriginal(key, OriginalState.Ready(it))
            }
        }
        opening[key] = scope.launch {
            try {
                fetchOriginal(message, item, key)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                setOriginal(key, OriginalState.Failed)
            }
        }
    }

    /** What this phone keeps of item [itemId] of message [messageId] (its previews, its original); [MediaKeeping.peers] empty. */
    fun keeping(messageId: String, itemId: String): MediaKeeping? {
        val message = store.message(messageId) ?: return null
        val item = message.media?.items?.firstOrNull { it.id == itemId } ?: return null
        val shown = PreviewSpec.pick(item.previews, myScreen().takeIf { it > 0 } ?: PreviewSpec.DEFAULT_WIDTH)
        val parts = item.previews.map { KeptPart(false, it.width, it.height, it.size, it.mime, files.read(it.blob) != null, it == shown) } +
            listOfNotNull(item.poster).map { KeptPart(true, it.width, it.height, it.size, it.mime, files.read(it.blob) != null, false) }
        val shared = store.mediaSource(messageId, itemId)
        val unreadable = shared != null && store.mediaSource(messageId, "$itemId$SOURCE_GONE") != null
        val source = shared?.takeIf { !unreadable }
        val fetched = store.mediaSource(messageId, "$itemId$ORIGINAL_BLOB")?.let { files.originalPath(it) }
        // The server keeps the uploaded original too, so "nowhere" would be wrong while it does (the cache keeping is unchanged).
        val onServer = onServerUntil(store.mediaSource(messageId, "$itemId$ORIGINAL_UPLOADED")?.toLongOrNull() ?: 0, message.media?.keepDays ?: 0)
        val allParts = parts + listOfNotNull(item.clip).map { KeptPart(false, it.width, it.height, it.size, it.mime, files.has(it.blob), false, clip = true) }
        return MediaKeeping(
            parts = allParts, originalPath = source ?: fetched, originalIsSource = source != null,
            originalBytes = item.size, originalWidth = item.width, originalHeight = item.height, originalMime = item.mime,
            originalUploadedAt = store.mediaSource(messageId, "$itemId$ORIGINAL_UPLOADED")?.toLongOrNull()?.takeIf { it > 0 } ?: 0,
            peers = emptyList(),
            originalOnServerUntil = onServer,
            onlyCopy = fetched != null && store.mediaSource(messageId, "$itemId$ORIGINAL_BLOB")?.let { files.keptOriginal(it) } == true,
            originalElsewhere = originalElsewhere(message, item) || onServer > now(),
            sourceUnreadable = unreadable,
            requests = if (message.outgoing) originalRequests(message.user).filter { it.messageId == messageId && it.itemId == itemId } else emptyList(),
        )
    }

    /**
     * What the server has of item [itemId] of message [messageId] (the viewer's Info, "On the server"): each preview, the
     * video's clip and the original when it was uploaded from here or a copy of it is known here (never the poster: it is
     * never sent), asked at most [SERVER_ASKS] at a time. A blob that can't be asked has [ServerPart.there] null.
     */
    suspend fun serverParts(messageId: String, itemId: String): List<ServerPart> {
        val message = store.message(messageId) ?: return emptyList()
        val item = message.media?.items?.firstOrNull { it.id == itemId } ?: return emptyList()
        val original = store.mediaSource(messageId, "$itemId$ORIGINAL_BLOB")
        val asked = listOfNotNull(original?.let { ServerPart(ServerPart.ORIGINAL, item.width, item.height, item.size, null) to it }) +
            listOfNotNull(item.clip?.let { ServerPart(ServerPart.CLIP, it.width, it.height, it.size, null) to it.blob }) +
            item.previews.map { ServerPart(ServerPart.PREVIEW, it.width, it.height, it.size, null) to it.blob }
        val gate = kotlinx.coroutines.sync.Semaphore(SERVER_ASKS)
        return kotlinx.coroutines.coroutineScope {
            asked.map { (part, blob) ->
                async {
                    val size = gate.withPermit { runCatching { blobs.size(blob) }.getOrNull() }
                    when {
                        size == null -> part
                        size < 0 -> part.copy(there = false)
                        else -> part.copy(there = true, bytes = size)
                    }
                }
            }.awaitAll()
        }
    }

    /** Message [id] as kept (the viewer's). */
    fun message(id: String): TextMessage? = store.message(id)

    /** Stops fetching an original (Cancel); what came is kept, and opening it again goes on from there. */
    fun cancelOriginal(messageId: String, itemId: String) {
        val key = "$messageId/$itemId"
        val was = _originals.value[key]
        opening.remove(key)?.cancel()
        answers.remove(key)
        _originals.update { it - key }
        // It waited on their phone: they are told to send nothing for this phone (2026-12-06).
        val message = store.message(messageId)
        if (was is OriginalState.Waiting && message != null) {
            val cancel = MediaRequestContent(messageId, itemId, MediaPart.ORIGINAL, cancel = true)
            scope?.launch { runCatching { send(message.user, Content(mediaRequest = cancel), PushKind.NONE, "") } }
        }
    }

    private suspend fun fetchOriginal(message: TextMessage, item: AttachmentContent, key: String, again: Boolean = true) {
        var blob = store.mediaSource(message.id, "${item.id}$ORIGINAL_BLOB")
        if (blob == null || !uploadedRecently(message.id, item.id)) {
            setOriginal(key, OriginalState.Asking)
            val answer = CompletableDeferred<MediaReplyContent>()
            answers[key] = answer
            val owner = if (message.outgoing) "" else message.author ?: message.user
            send(message.user, Content(mediaRequest = MediaRequestContent(message.id, item.id, MediaPart.ORIGINAL)), PushKind.MEDIA, owner)
            var reply = withTimeoutOrNull(ANSWER_WAIT) { answer.await() }
            // The sharer's phone sends it later (2026-12-06, hen: on Wi-Fi while charging, or once they say yes): this
            // phone keeps listening until it starts, they say no, or Cancel stops asking.
            while (reply?.status == MediaReplyStatus.WAITING) {
                setOriginal(key, OriginalState.Waiting(reply.waitFor))
                val next = CompletableDeferred<MediaReplyContent>()
                answers[key] = next
                reply = next.await()
                if (reply.status != MediaReplyStatus.WAITING) setOriginal(key, OriginalState.Asking)
            }
            answers.remove(key)
            when (reply?.status) {
                MediaReplyStatus.READY -> blob = reply.upload?.blob
                MediaReplyStatus.GONE -> return setOriginal(key, OriginalState.Gone)
                MediaReplyStatus.CHANGED -> return setOriginal(key, OriginalState.Changed)
                MediaReplyStatus.DECLINED -> return setOriginal(key, OriginalState.Declined)
                else -> return setOriginal(key, OriginalState.Failed)
            }
        }
        val id = blob?.takeIf { validBlob(it) } ?: return setOriginal(key, OriginalState.Failed)
        if (streams(item)) {
            store.putMediaSource(message.id, "${item.id}$ORIGINAL_BLOB", id)
            files.deleteOriginal(id)
            return setOriginal(key, OriginalState.Streaming(message.id, item.id, item.size))
        }
        // Not on the server (deleted from it, or made room for): the one who shared it is asked once, at once.
        if (download(id, item, key, askingAgain = again) && again) fetchOriginal(message, item, key, again = false)
    }

    /** Whether [item]'s original is played from the server instead of fetched here. */
    private fun streams(item: AttachmentContent): Boolean =
        item.kind == MediaKind.VIDEO && (streamVideos() || item.size > cacheLimit())

    /**
     * The original of [itemId] of [messageId] read from the server from byte [position], opened chunk by chunk as it
     * comes and never written here (the player's; a seek opens it again where it goes). A file still being uploaded
     * by the phone that shared it is read as it grows. Null: not known here.
     */
    fun streamOriginal(messageId: String, itemId: String, position: Long): OriginalStream? {
        val item = store.message(messageId)?.media?.items?.firstOrNull { it.id == itemId } ?: return null
        val blob = store.mediaSource(messageId, "$itemId$ORIGINAL_BLOB")?.takeIf { validBlob(it) } ?: return null
        val partKey = originalKey(messageId, item, blob) ?: return null
        return streamBlob(blob, partKey, item.size, position, follow = true)
    }

    /**
     * The preview clip of video [itemId] of [messageId] from byte [position], opened chunk by chunk as it is read
     * (2026-12-11, hen: "play the video the same way journal app is playing"; reading the whole clip into memory first
     * ran the app out of it): from the sealed copy kept here when there is one, else from the server with a Range, so
     * it starts at once and a seek reads from where it goes. The viewer keeps what was read in its video cache.
     * Null: no clip, or not known here.
     */
    fun streamClip(messageId: String, itemId: String, position: Long): OriginalStream? {
        val message = store.message(messageId) ?: drafts[messageId] ?: return null
        val item = message.media?.items?.firstOrNull { it.id == itemId } ?: return null
        val part = item.clip?.takeIf { validBlob(it.blob) && !it.growing } ?: return null
        val key = keyOf(item, part, MediaCrypto.Part.CLIP)
        val kept = files.sizeOf(part.blob) == MediaCrypto.sealedSize(part.size)
        return streamBlob(part.blob, key, part.size, position, follow = false, kept = kept)
    }

    /**
     * Blob [blob] ([size] plain bytes, sealed with [partKey]) read from byte [position] and opened chunk by chunk: from
     * its file here, a chunk at a time, when [kept], else from the server, [follow]ing a file still being uploaded.
     */
    private fun streamBlob(blob: String, partKey: ByteArray, size: Long, position: Long, follow: Boolean, kept: Boolean = false): OriginalStream? {
        val scope = scope ?: return null
        if (position < 0 || position > size) return null
        val chunks = MediaCrypto.chunkCount(size)
        val lastSize = (MediaCrypto.sealedSize(size) - (chunks - 1) * MediaCrypto.SEALED).toInt()
        val first = minOf(position / MediaCrypto.CHUNK, chunks - 1)
        val pieces = Channel<ByteArray>(STREAM_AHEAD)
        val job = scope.launch {
            var done = first
            var skip = (position - first * MediaCrypto.CHUNK).toInt()
            // Opens chunk [done] from [sealed] and hands it on, the part before [position] cut off.
            suspend fun open(sealed: ByteArray, from: Int, need: Int) {
                val plain = MediaCrypto.openChunk(partKey, blob, done, done == chunks - 1, sealed.copyOfRange(from, from + need))
                    ?: throw BlobException(0, "A piece of the video didn't open")
                done++
                val out = if (skip > 0) plain.copyOfRange(minOf(skip, plain.size), plain.size) else plain
                skip = 0
                if (out.isNotEmpty()) pieces.send(out)
            }
            try {
                if (kept) {
                    while (done < chunks) {
                        val need = if (done == chunks - 1) lastSize else MediaCrypto.SEALED
                        val sealed = files.readPart(blob, done * MediaCrypto.SEALED, need)?.takeIf { it.size == need }
                            ?: throw BlobException(0, "The kept video is cut short")
                        open(sealed, 0, need)
                    }
                    pieces.close()
                    return@launch
                }
                var idle = 0
                // What came of the chunk being read: one buffer of a chunk's size, filled as the bytes come.
                val pending = ByteArray(MediaCrypto.SEALED)
                while (done < chunks) {
                    val before = done
                    var filled = 0
                    try {
                        blobs.readFrom(blob, done * MediaCrypto.SEALED, follow = follow) { bytes ->
                            var at = 0
                            while (at < bytes.size && done < chunks) {
                                val need = if (done == chunks - 1) lastSize else MediaCrypto.SEALED
                                val n = minOf(need - filled, bytes.size - at)
                                bytes.copyInto(pending, filled, at, at + n)
                                filled += n
                                at += n
                                if (filled == need) {
                                    open(pending, 0, need)
                                    filled = 0
                                }
                            }
                        }
                    } catch (e: BlobException) {
                        if (e.status == 404 || e.status == 0) throw e
                    }
                    idle = if (done == before) idle + 1 else 0
                    if (done < chunks) {
                        if (idle >= FETCH_TRIES) throw BlobException(0, "The video stopped coming")
                        delay(RETRY_WAIT * idle)
                    }
                }
                pieces.close()
            } catch (e: CancellationException) {
                pieces.close()
                throw e
            } catch (e: Exception) {
                pieces.close(e)
            }
        }
        return OriginalStream(size - position, pieces, job)
    }

    /**
     * The original [blob] of [item] fetched as it grows, opened chunk by chunk into this phone's cache. Answers true
     * when the server doesn't have it (404), so it can be asked for again.
     */
    private suspend fun download(blob: String, item: AttachmentContent, key: String, askingAgain: Boolean): Boolean {
        val partKey = originalKey(key.substringBefore('/'), item, blob) ?: return false.also { setOriginal(key, OriginalState.Failed) }
        val packing = packingOf(key.substringBefore('/'), item.id, blob)
        val size = packing?.size ?: item.size
        val chunks = MediaCrypto.chunkCount(size)
        val lastSize = (MediaCrypto.sealedSize(size) - (chunks - 1) * MediaCrypto.SEALED).toInt()
        // A broken fetch goes on from its last whole chunk.
        var done = files.partialOriginal(blob) / MediaCrypto.CHUNK
        if (files.partialOriginal(blob) != done * MediaCrypto.CHUNK || done >= chunks) {
            files.deleteOriginal(blob)
            done = 0
        }
        setOriginal(key, OriginalState.Coming(done * MediaCrypto.CHUNK, size))
        var idle = 0
        while (done < chunks) {
            val before = done
            var pending = ByteArray(0)
            try {
                blobs.readFrom(blob, done * MediaCrypto.SEALED, follow = true) { bytes ->
                    pending += bytes
                    while (done < chunks) {
                        val last = done == chunks - 1
                        val need = if (last) lastSize else MediaCrypto.SEALED
                        if (pending.size < need) break
                        val plain = MediaCrypto.openChunk(partKey, blob, done, last, pending.copyOfRange(0, need))
                            ?: throw BlobException(0, "A piece of the original didn't open")
                        files.appendOriginal(blob, plain)
                        pending = pending.copyOfRange(need, pending.size)
                        done++
                        setOriginal(key, OriginalState.Coming(minOf(size, done * MediaCrypto.CHUNK), size))
                    }
                }
            } catch (e: BlobException) {
                if (e.status == 404) {
                    files.deleteOriginal(blob)
                    store.putMediaSource(key.substringBefore('/'), "${item.id}$ORIGINAL_UPLOADED", "0")
                    // Asked again at once: not "didn't come" in between (the notification would say so).
                    if (!askingAgain) setOriginal(key, OriginalState.Failed)
                    return true
                }
                if (e.status == 0) {
                    files.deleteOriginal(blob)
                    setOriginal(key, OriginalState.Failed)
                    return false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The network: again below.
            }
            // The upload paused (the server follows a minute of quiet) or the network broke: again, a few times.
            idle = if (done == before) idle + 1 else 0
            if (done < chunks) {
                if (idle >= FETCH_TRIES) return false.also { setOriginal(key, OriginalState.Failed) }
                delay(RETRY_WAIT * idle)
            }
        }
        if (packing != null) {
            // Back into the JPEG it was; one this phone can't unpack isn't kept.
            val jpeg = files.readPartialOriginal(blob)?.let { all -> onePacked.withLock { runCatching { preparer?.unpack(all) }.getOrNull() } }
            files.deleteOriginal(blob)
            if (jpeg == null) return false.also { setOriginal(key, OriginalState.Failed) }
            files.appendOriginal(blob, jpeg)
        }
        files.finishOriginal(blob)
        // The untouched original the sharer's message named, or nothing (each chunk is authenticated, but anyone in the
        // chat holds the item's key; 2026-11-28, Fable's review).
        if (item.sha256.isNotEmpty() && files.originalSha256(blob)?.contentEquals(item.sha256) == false) {
            files.deleteOriginal(blob)
            setOriginal(key, OriginalState.Changed)
            return false
        }
        trimSoon()
        val path = files.originalPath(blob) ?: return false.also { setOriginal(key, OriginalState.Failed) }
        reconsider(store.message(key.substringBefore('/')) ?: return false.also { setOriginal(key, OriginalState.Ready(path)) }, item)
        setOriginal(key, OriginalState.Ready(files.originalPath(blob) ?: path))
        return false
    }

    private fun setOriginal(key: String, state: OriginalState) {
        _originals.update { it + (key to state) }
    }

    /** Whether the original was uploaded for this item within the server's media_days (so it is still there). */
    private fun uploadedRecently(message: String, item: String): Boolean {
        val at = store.mediaSource(message, "$item$ORIGINAL_UPLOADED")?.toLongOrNull() ?: return false
        return at > 0 && now() - at < keptFor(store.message(message))
    }

    /**
     * A message about a shared original in [chat], from [author]'s device [device]: a request this phone answers when it
     * shared the item (it keeps where the file is), or an answer to this phone's request.
     */
    fun took(chat: String, author: String, device: Int, content: Content) {
        content.mediaReply?.let { reply ->
            val message = store.message(reply.messageId)?.takeIf { it.user == chat } ?: return@let
            val item = message.media?.items?.firstOrNull { it.id == reply.attachmentId } ?: return@let
            val owner = if (message.outgoing) null else message.author ?: message.user
            if (owner != null && (owner != author || (item.originDevice != 0 && item.originDevice != device))) return@let
            if (reply.part == MediaPart.PREVIEW || reply.part == MediaPart.POSTER || reply.part == MediaPart.CLIP) {
                answers["${message.id}/${item.id}$PREVIEW_ANSWER${reply.part}"]?.complete(reply)
                return@let
            }
            if (reply.status == MediaReplyStatus.READY) {
                val blob = reply.upload?.blob?.takeIf { validBlob(it) } ?: return@let
                // The original's own key (an item shared again from another chat has no item key here).
                reply.upload.key.takeIf { it.size == MediaCrypto.KEY_BYTES }?.let { keepOriginalKey(message.id, item.id, blob, it) }
                store.putMediaSource(message.id, "${item.id}$ORIGINAL_BLOB", blob)
                store.putMediaSource(message.id, "${item.id}$ORIGINAL_UPLOADED", now().toString())
                keepPacking(message.id, item.id, reply.upload.takeIf { it.packed.size == 32 && PackedOriginal.fits(item) }?.let { Packing(blob, it.size, hex(it.packed)) })
            }
            // The sharer's answer says whether its file is there (older apps send no holdings).
            if (reply.part == MediaPart.ORIGINAL && reply.status in listOf(MediaReplyStatus.READY, MediaReplyStatus.GONE, MediaReplyStatus.CHANGED)) {
                val had = holdersOf(message.id, item.id).firstOrNull { it.user == author && it.device == device }
                val original = if (reply.status == MediaReplyStatus.READY) HeldOriginal.SOURCE else HeldOriginal.NONE
                putHolder(message.id, item.id, Holder(author, device, original, had?.previewWidth ?: 0, had?.journal ?: false, now()))
                reconsider(message, item)
            }
            answers["${message.id}/${item.id}"]?.complete(reply)
        }
        content.mediaRequest?.let { request -> answer(chat, author, device, request) }
        content.holdings?.let { holdings -> tookHoldings(chat, author, device, holdings) }
    }

    /**
     * Answers a request from [author]'s phone [device] for an original this phone shared: uploads it (once in
     * media_days), or says why it can't. Only an item of a message this phone sent in the very chat the request came
     * from, not deleted, to someone still in it; the file is the one kept when it was shared (nothing in a request names
     * a file). Every request is logged ([originalRequests]), refused ones too (2026-11-28, hen: "every original image
     * that requested will log somewhere; how can we be sure there isn't a way to download all my images").
     */
    private fun answer(chat: String, author: String, device: Int, request: MediaRequestContent) {
        val scope = scope ?: return
        if (request.part == MediaPart.PREVIEW || request.part == MediaPart.POSTER || request.part == MediaPart.CLIP) return answerPreview(chat, author, request)
        if (request.part != MediaPart.ORIGINAL) return
        fun log(result: Int) = logRequest(OriginalRequest(now(), chat, author, device, request.messageId.take(64), request.attachmentId.take(64), result))
        val message = store.message(request.messageId) ?: return log(RequestResult.UNKNOWN)
        if (message.user != chat) return log(RequestResult.OTHER_CHAT)
        if (!message.outgoing) return log(RequestResult.NOT_MINE)
        if (message.deleted) return log(RequestResult.UNKNOWN)
        val group = Group.idOf(chat)
        if (group != null && store.group(group)?.isReader(author) != true) return log(RequestResult.NOT_MEMBER)
        val item = message.media?.items?.firstOrNull { it.id == request.attachmentId } ?: return log(RequestResult.UNKNOWN)
        // They stopped asking: nothing is sent for them (it may still go up by itself).
        if (request.cancel) {
            val asked = askedOf(message.id, item.id) ?: return
            val left = asked.askers - "$author:$device"
            putAsked(message.id, item.id, if (left.isEmpty() && asked.mode != ASKED_NOW) null else Asked(asked.mode, left))
            // Nobody waits for it now: an upload that goes only because they asked pauses (and goes on if asked again).
            val shared = store.mediaSource(message.id, item.id)
            if (left.isEmpty() && shared != null && waitsOf(message, item, shared) != 0) uploading["${message.id}/${item.id}"]?.cancel()
            onAsks(chat)
            return
        }
        // No source: a temporary copy whose original is on the server (or a file gone); answered from the server below.
        val source = store.mediaSource(message.id, item.id)
        val key = "${message.id}/${item.id}"
        // One that is there packed is no use to a phone that doesn't unpack it: it goes up again as it is, from its file.
        val packedForThem = { of: String, from: Pair<String, String> -> packingOf(from.first, from.second, of) == null || unpacks(chat) }
        val blob = store.mediaSource(message.id, "${item.id}$ORIGINAL_BLOB")?.takeIf {
            (source == null || packedForThem(it, message.id to item.id)).also { fits -> if (!fits) store.removeMediaSource(message.id, "${item.id}$ORIGINAL_BLOB") }
        }
        val reply = { status: Int, part: PartContent? -> MediaReplyContent(message.id, item.id, MediaPart.ORIGINAL, status, part) }
        // Shared again: the original already on the server for the first sharing is made readable here too.
        val first = store.mediaSource(message.id, "${item.id}$FROM")?.split('/')
        if ((blob == null || !uploadedRecently(message.id, item.id)) && first?.size == 2 && uploadedRecently(first[0], first[1])) {
            val theirs = store.mediaSource(first[0], "${first[1]}$ORIGINAL_BLOB")
            if (theirs != null && packedForThem(theirs, first[0] to first[1]) && uploading["${first[0]}/${first[1]}"]?.isActive != true) {
                scope.launch {
                    val (peer, grp) = conversationOf(chat)
                    val firstItem = store.message(first[0])?.media?.items?.firstOrNull { it.id == first[1] }
                    val theirKey = firstItem?.let { originalKey(first[0], it, theirs) }
                    if (theirKey != null && blobs.share(theirs, peer, grp)) {
                        // This chat gets the key of that one file, not the first chat's item key.
                        keepOriginalKey(message.id, item.id, theirs, theirKey)
                        keepPacking(message.id, item.id, packingOf(first[0], first[1], theirs))
                        store.putMediaSource(message.id, "${item.id}$ORIGINAL_BLOB", theirs)
                        store.putMediaSource(message.id, "${item.id}$ORIGINAL_UPLOADED", now().toString())
                        log(RequestResult.ON_SERVER)
                        runCatching { send(chat, Content(mediaReply = reply(MediaReplyStatus.READY, part(message.id, theirs, item, growing = false))), PushKind.NONE, "") }
                    } else {
                        store.removeMediaSource(message.id, "${item.id}$FROM")
                        answer(chat, author, device, request)
                    }
                }
                return
            }
        }
        if (blob != null && (uploading[key]?.isActive == true || uploadedRecently(message.id, item.id))) {
            log(RequestResult.ON_SERVER)
            scope.launch { runCatching { send(chat, Content(mediaReply = reply(MediaReplyStatus.READY, part(message.id, blob, item, growing = uploading[key]?.isActive == true))), PushKind.NONE, "") } }
            return
        }
        // No source and not on the server (an only copy deleted from it, or a file gone): the asker is told at once.
        if (source == null) {
            log(RequestResult.GONE)
            scope.launch { runCatching { send(chat, Content(mediaReply = reply(MediaReplyStatus.GONE, null)), PushKind.NONE, "") } }
            return
        }
        // Kept as asked, so it goes for them when it may (hen: by default on Wi-Fi or while charging, without
        // asking me; or at once; or once I say so), and they hear when it starts, or why it waits.
        val asked = askedOf(message.id, item.id)
        val mode = asked?.mode ?: if (uploadPolicy().requests == RequestedOriginals.ASK) ASKED_OPEN else ASKED_WAIT
        putAsked(message.id, item.id, Asked(mode, (asked?.askers.orEmpty() + "$author:$device").distinct()))
        if (uploading[key]?.isActive == true) {
            // Going up already: they follow it as it grows (or hear once its first piece is there).
            store.mediaSource(message.id, "${item.id}$PART")?.takeIf { (_uploadDone.value[key] ?: 0) > 0 }?.let { id ->
                scope.launch { runCatching { send(chat, Content(mediaReply = reply(MediaReplyStatus.READY, part(message.id, id, item, growing = true))), PushKind.NONE, "") } }
            }
            return
        }
        val waits = waitsOf(message, item, source)
        if (waits == 0) return startUpload(message, item, source)
        log(RequestResult.WAITING)
        scope.launch {
            runCatching { send(chat, Content(mediaReply = reply(MediaReplyStatus.WAITING, null).copy(waitFor = waits)), PushKind.NONE, "") }
        }
        onAsks(chat)
        if (WaitFor.conditions(waits)) onWaitingForConditions(WaitFor.has(waits, WaitFor.EITHER))
    }

    /**
     * Puts a preview (or poster) of an item this phone shared in [chat] on the server again, for [author] whose fetch
     * found it gone: the same sealed blob this phone keeps, so the key in the message still opens it. Only for a message
     * this phone sent in that very chat, not deleted, to someone still in it (as for originals; previews aren't logged).
     */
    private fun answerPreview(chat: String, author: String, request: MediaRequestContent) {
        val scope = scope ?: return
        val message = store.message(request.messageId)?.takeIf { it.user == chat && it.outgoing && !it.deleted } ?: return
        val group = Group.idOf(chat)
        if (group != null && store.group(group)?.isReader(author) != true) return
        val item = message.media?.items?.firstOrNull { it.id == request.attachmentId } ?: return
        val part = (if (request.part == MediaPart.POSTER) item.poster else if (request.part == MediaPart.CLIP) item.clip else item.previews.firstOrNull { it.width == request.width }
            ?: PreviewSpec.pick(item.previews, request.width.takeIf { it > 0 } ?: PreviewSpec.DEFAULT_WIDTH)) ?: return
        val reply = { status: Int, upload: PartContent? -> MediaReplyContent(message.id, item.id, request.part, status, upload) }
        if (uploading["${part.blob}$PREVIEW_ANSWER"]?.isActive == true) return
        uploading["${part.blob}$PREVIEW_ANSWER"] = scope.launch {
            val (peer, grp) = conversationOf(chat)
            val status = try {
                when {
                    !files.has(part.blob) -> MediaReplyStatus.GONE
                    blobs.share(part.blob, peer, grp) -> MediaReplyStatus.READY // Still there for another chat.
                    else -> MediaReplyStatus.READY.also { putKept(part.blob, peer, grp, message.media?.keepDays ?: 0) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch // Not now (offline, server full): the asker times out and asks again later.
            }
            runCatching { send(chat, Content(mediaReply = reply(status, part.takeIf { status == MediaReplyStatus.READY })), PushKind.NONE, "") }
        }
    }

    private fun logRequest(entry: OriginalRequest) {
        val list = (originalRequests() + entry).takeLast(MAX_REQUESTS)
        store.putMediaSource(REQUESTS, "", list.joinToString("\n") { r ->
            listOf(r.at, r.chat, r.user, r.device, r.messageId, r.itemId, r.result).joinToString("|") { it.toString().replace("|", "").replace("\n", "") }
        })
    }

    /** Every request for an original this phone got, oldest first ([chat]'s, or all), at most [MAX_REQUESTS]. */
    fun originalRequests(chat: String? = null): List<OriginalRequest> =
        store.mediaSource(REQUESTS, "")?.lineSequence()?.mapNotNull { line ->
            val f = line.split('|')
            if (f.size != 7) return@mapNotNull null
            OriginalRequest(f[0].toLongOrNull() ?: 0, f[1], f[2], f[3].toIntOrNull() ?: 0, f[4], f[5], f[6].toIntOrNull() ?: 0)
        }?.filter { chat == null || it.chat == chat }?.toList().orEmpty()

    /** The original [blob] of [item] in [messageId], as a reply names it: with its own key when the item has none here. */
    private fun part(messageId: String, blob: String, item: AttachmentContent, growing: Boolean): PartContent {
        val packing = packingOf(messageId, item.id, blob)
        return PartContent(
            blob = blob, size = packing?.size ?: item.size, width = item.width, height = item.height,
            mime = if (packing != null) PackedOriginal.MIME else item.mime, growing = growing,
            packed = packing?.let { hexBytes(it.sha256) } ?: ByteArray(0),
            key = if (item.key.isEmpty()) originalKey(messageId, item, blob) ?: ByteArray(0) else ByteArray(0),
        )
    }

    /**
     * Reads the file at [source] again and uploads it sealed as blob [id], telling the chat ([started]) once its first
     * piece is on the server, so the asker fetches it as it grows. Its last chunk goes only once the whole file is
     * checked against the SHA-256 that was shared: a file changed since is deleted from the server. What the server has
     * of [id] already (a broken or paused upload, 2026-12-06) isn't sent again: the file is still read whole, for its
     * SHA-256, and the sealing is the same. With [packed], that file goes in its place. [progress]: the sealed bytes the server has. Answers a [MediaReplyStatus].
     */
    private suspend fun uploadOriginal(
        chat: String,
        message: TextMessage,
        item: AttachmentContent,
        source: String,
        id: String,
        packed: PackedOriginal? = null,
        progress: (Long) -> Unit = {},
        started: suspend () -> Unit,
    ): Int {
        val reader = packed?.reader() ?: preparer?.open(source) ?: return MediaReplyStatus.GONE
        val size = packed?.bytes?.size?.toLong() ?: item.size
        val sha256 = packed?.sha256 ?: item.sha256
        try {
            if (reader.size >= 0 && reader.size != size) return MediaReplyStatus.CHANGED
            // A re-shared item has no item key in this chat: its original gets a key of its own, kept and told.
            // (The same one again when the upload goes on from what the server has.)
            val partKey = if (item.key.size == MediaCrypto.KEY_BYTES) MediaCrypto.partKey(item.key, id, MediaCrypto.Part.ORIGINAL)
            else originalKey(message.id, item, id) ?: random.nextBytes(MediaCrypto.KEY_BYTES).also { keepOriginalKey(message.id, item.id, id, it) }
            val group = Group.idOf(chat)
            val peer = if (group == null) chat else null
            val total = MediaCrypto.sealedSize(size)
            // A temporary copy is deleted once it is up: the server's is then the only one, and it keeps it.
            val only = preparer?.temporaryCopy(source) == true
            val chunks = MediaCrypto.chunkCount(size)
            // What the server has of it from before; a part it doesn't know (gone, or never) starts from nothing.
            val had = (blobs.uploaded(id) ?: 0L).coerceIn(0L, total)
            var offset = 0L
            var told = false
            if (had > 0) {
                told = true
                progress(had)
                started()
            }
            var index = 0L
            var piece = ByteArray(0)
            var plain = ByteArray(0)
            suspend fun flush() {
                if (piece.isEmpty()) return
                var at = 0
                var tries = 0
                while (at < piece.size) {
                    val bytes = piece.copyOfRange(at, piece.size)
                    val server = try {
                        blobs.putMediaPiece(id, peer, group, message.media?.keepDays ?: 0, only, total = total, offset = offset + at, bytes = bytes)
                    } catch (e: BlobException) {
                        if (e.status in 400..499 && e.status != 408 && e.status != 429 || ++tries >= FETCH_TRIES) throw e
                        delay(RETRY_WAIT * tries)
                        continue
                    }
                    at = (server - offset).toInt().coerceIn(0, piece.size)
                }
                offset += piece.size
                piece = ByteArray(0)
                progress(offset)
                if (!told) {
                    told = true
                    started()
                }
            }
            while (true) {
                // A full last chunk is held until the file ends: one more byte means it grew.
                val bytes = reader.read(if (plain.size == MediaCrypto.CHUNK) 1 else MediaCrypto.CHUNK - plain.size) ?: break
                plain += bytes
                if (plain.size == MediaCrypto.CHUNK && index < chunks - 1) {
                    // A chunk the server has whole is only read (for the SHA-256): the upload goes on after it.
                    if (piece.isEmpty() && offset + MediaCrypto.SEALED <= had) {
                        offset += MediaCrypto.SEALED
                        index++
                    } else {
                        piece += MediaCrypto.sealChunk(partKey, id, index++, false, plain)
                    }
                    plain = ByteArray(0)
                    if (piece.size >= PIECE) flush()
                }
                if (index * MediaCrypto.CHUNK + plain.size > size) return MediaReplyStatus.CHANGED
            }
            if (index != chunks - 1 || !reader.sha256().contentEquals(sha256)) {
                blobs.delete(id)
                return MediaReplyStatus.CHANGED
            }
            piece += MediaCrypto.sealChunk(partKey, id, index, true, plain)
            flush()
            return MediaReplyStatus.READY
        } finally {
            reader.close()
        }
    }

    internal fun blobId(): String = random.nextBytes(16).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    /** The bytes this phone keeps of media it sent ([sent]) or got. */
    fun kept(sent: Boolean): Long = files.size(sent)

    /** Clears what this phone keeps of media it sent ([sent]: Settings › Storage) or got; what's still wanted comes again. */
    fun clear(sent: Boolean) {
        val before = mediaMessages().flatMap { m -> m.media?.items.orEmpty().map { m to it } }.filter { (m, i) -> held(m, i).let { it.original != HeldOriginal.NONE || it.previewWidth > 0 } }
        files.clear(sent)
        // What this phone no longer holds goes to the chats (originals kept as the only copy stay).
        for ((m, i) in before) changed(m, i.id)
    }

    // Who holds what (2026-11-28, hen: "monitor who have what in a smart way, so the app could clear its cache but make
    // sure all the original images exist somewhere; if my image is in the journal server it counts as existed"). Each
    // phone tells the chat what it holds of each item when that changes (HoldingsContent, no push), and keeps what the
    // others told it. A copy of an original fetched here that is the only one known (the sharer's file is gone and no
    // one else has it, nor a Journal server) is moved out of the cache, so neither the system nor Clear deletes it; once
    // another holder is known it goes back to the cache.

    /** What [user]'s phone [device] said it holds of an item ([original] one of [HeldOriginal]), at [at]. */
    data class Holder(
        val user: String, val device: Int, val original: Int, val previewWidth: Int, val journal: Boolean, val at: Long,
        /** Every preview width that phone keeps, widest first; empty: not told or none. */
        val widths: List<Int> = emptyList(),
        /** The video's clip is kept there; null: that phone's app didn't say. */
        val clip: Boolean? = null,
    )

    fun holdersOf(messageId: String, itemId: String): List<Holder> =
        store.mediaSource(messageId, "$itemId$HOLDERS")?.lineSequence()?.mapNotNull { line ->
            val f = line.split('|')
            // Six fields (kept by an older app), or eight: the widths comma-joined, then the clip as 1, 0 or - (not told).
            if (f.size != 6 && f.size != 8) return@mapNotNull null
            Holder(
                f[0], f[1].toIntOrNull() ?: return@mapNotNull null, f[2].toIntOrNull() ?: 0, f[3].toIntOrNull() ?: 0, f[4] == "1", f[5].toLongOrNull() ?: 0,
                widths = if (f.size == 8) f[6].split(',').mapNotNull { it.toIntOrNull() } else emptyList(),
                clip = if (f.size == 8) when (f[7]) { "1" -> true; "0" -> false; else -> null } else null,
            )
        }?.toList().orEmpty()

    private fun putHolder(messageId: String, itemId: String, holder: Holder) {
        if ('|' in holder.user || '\n' in holder.user || holder.user.isEmpty()) return
        val list = holdersOf(messageId, itemId).filterNot { it.user == holder.user && it.device == holder.device } + holder
        store.putMediaSource(messageId, "$itemId$HOLDERS", list.takeLast(MAX_HOLDERS).joinToString("\n") {
            "${it.user}|${it.device}|${it.original}|${it.previewWidth}|${if (it.journal) 1 else 0}|${it.at}|${it.widths.joinToString(",")}|${when (it.clip) { true -> "1"; false -> "0"; null -> "-" }}"
        })
    }

    /** What this phone holds of [item] of [message] now. */
    internal fun held(message: TextMessage, item: AttachmentContent): HoldingContent {
        val source = store.mediaSource(message.id, item.id)
        val gone = store.mediaSource(message.id, "${item.id}$SOURCE_GONE") != null
        val blob = store.mediaSource(message.id, "${item.id}$ORIGINAL_BLOB")
        val original = when {
            source != null && !gone -> HeldOriginal.SOURCE
            blob != null && files.keptOriginal(blob) -> HeldOriginal.KEPT
            blob != null && files.originalPath(blob) != null -> HeldOriginal.COPY
            else -> HeldOriginal.NONE
        }
        val widths = item.previews.filter { files.has(it.blob) }.map { it.width }.distinct().sortedDescending()
        return HoldingContent(
            message.id, item.id, original, widths.firstOrNull() ?: 0,
            previewWidths = widths, clip = item.clip?.let { files.has(it.blob) } == true, parts = true,
        )
    }

    /** Whether the original of [item] is somewhere other than a copy on this phone, as far as this phone knows. */
    fun originalElsewhere(message: TextMessage, item: AttachmentContent): Boolean {
        val source = store.mediaSource(message.id, item.id)
        if (source != null && store.mediaSource(message.id, "${item.id}$SOURCE_GONE") == null) return true
        return holdersOf(message.id, item.id).any { it.original != HeldOriginal.NONE || it.journal }
    }

    /** Keeps this phone's copy of [item]'s original out of the cache while it is the only one known; else lets it go back. */
    private fun reconsider(message: TextMessage, item: AttachmentContent) {
        val blob = store.mediaSource(message.id, "${item.id}$ORIGINAL_BLOB") ?: return
        if (files.originalPath(blob) == null) return
        val keep = !originalElsewhere(message, item)
        if (files.keptOriginal(blob) != keep) {
            files.keepOriginal(blob, keep)
            changed(message, item.id)
        } else if (!files.keptOriginal(blob)) changed(message, item.id)
    }

    private suspend fun readable(source: String): Boolean {
        val reader = runCatching { preparer?.open(source) }.getOrNull() ?: return false
        runCatching { reader.close() }
        return true
    }

    /** The file [itemId] of [message] was shared from can be read again (access to all photos given): told. */
    private fun sourceBack(message: TextMessage, itemId: String) {
        if (store.mediaSource(message.id, "$itemId$SOURCE_GONE") == null) return
        store.removeMediaSource(message.id, "$itemId$SOURCE_GONE")
        changed(message, itemId)
    }

    /** The file [itemId] of [message] was shared from is gone (deleted, changed since, or no longer readable here). */
    private fun sourceGone(message: TextMessage, itemId: String) {
        if (store.mediaSource(message.id, itemId) == null || store.mediaSource(message.id, "$itemId$SOURCE_GONE") != null) return
        store.putMediaSource(message.id, "$itemId$SOURCE_GONE", now().toString())
        changed(message, itemId)
    }

    private val reporting = Mutex()
    private val pendingReports = mutableMapOf<String, MutableSet<Pair<String, String>>>()
    private var reportWaiting = false
    private val lastReported = mutableMapOf<Pair<String, String>, HoldingContent>()

    /** What this phone holds of [itemId] of [message] may have changed: told to the chat a moment later, with the rest. */
    private fun changed(message: TextMessage, itemId: String) {
        val scope = scope ?: return
        scope.launch {
            val start = reporting.withLock {
                pendingReports.getOrPut(message.user) { mutableSetOf() } += message.id to itemId
                (!reportWaiting).also { reportWaiting = true }
            }
            if (!start) return@launch
            delay(REPORT_WAIT)
            val batch = reporting.withLock {
                reportWaiting = false
                pendingReports.toMap().also { pendingReports.clear() }
            }
            for ((chat, items) in batch) tell(chat, items, ask = false, force = false)
        }
    }

    /** Tells [chat] what this phone holds of [items] (only what changed since it last said, unless [force]); [ask]: and asks the others. */
    private suspend fun tell(chat: String, items: Collection<Pair<String, String>>, ask: Boolean, force: Boolean) {
        val now = items.mapNotNull { (m, i) ->
            val message = store.message(m)?.takeIf { it.user == chat } ?: return@mapNotNull null
            val item = message.media?.items?.firstOrNull { it.id == i } ?: return@mapNotNull null
            held(message, item)
        }.filter { h -> force || reporting.withLock { lastReported[h.messageId to h.attachmentId] != h } }
        if (now.isEmpty() && !ask) return
        for (part in now.chunked(HOLDINGS_PART).ifEmpty { listOf(emptyList()) }) {
            runCatching { send(chat, Content(holdings = HoldingsContent(part, ask)), PushKind.NONE, "") }.onSuccess {
                reporting.withLock { part.forEach { lastReported[it.messageId to it.attachmentId] = it } }
            }
        }
    }

    /** Asks [chat]'s phones what they hold of [itemId] of [messageId] (the viewer's Info), telling them this phone's. */
    fun askHoldings(messageId: String, itemId: String) {
        val scope = scope ?: return
        val message = store.message(messageId) ?: return
        scope.launch { tell(message.user, listOf(messageId to itemId), ask = true, force = true) }
    }

    private fun tookHoldings(chat: String, author: String, device: Int, holdings: HoldingsContent) {
        for (h in holdings.items.take(HOLDINGS_PART)) {
            val message = store.message(h.messageId)?.takeIf { it.user == chat } ?: continue
            val item = message.media?.items?.firstOrNull { it.id == h.attachmentId } ?: continue
            val original = h.original.takeIf { it in HeldOriginal.NONE..HeldOriginal.KEPT } ?: HeldOriginal.NONE
            // An older app leaves parts false: only its widest preview is known, and not whether it keeps the clip.
            val widths = if (h.parts) h.previewWidths.take(MAX_WIDTHS).map { it.coerceIn(0, 100_000) }.filter { it > 0 } else emptyList()
            putHolder(message.id, item.id, Holder(author, device, original, h.previewWidth.coerceIn(0, 100_000), h.journal, now(), widths, if (h.parts) h.clip else null))
            reconsider(message, item)
        }
        if (!holdings.ask) return
        val scope = scope ?: return
        val asked = holdings.items.map { it.messageId to it.attachmentId }.ifEmpty {
            store.messagesWith(chat).flatMap { m -> m.media?.items.orEmpty().map { m.id to it.id } }
        }
        scope.launch { tell(chat, asked, ask = false, force = true) }
    }

    /**
     * Checks that the files this phone shared are still where they were shared from (at start, and daily): one deleted
     * or changed is told to the chat, so a copy elsewhere is kept as the only one.
     */
    suspend fun checkSources() {
        val preparer = preparer ?: return
        for (message in mediaMessages().filter { it.outgoing }) {
            for (item in message.media?.items.orEmpty()) {
                val source = store.mediaSource(message.id, item.id) ?: continue
                val reader = runCatching { preparer.open(source) }.getOrNull()
                val there = reader != null && (reader.size < 0 || reader.size == item.size)
                runCatching { reader?.close() }
                if (there) sourceBack(message, item.id) else sourceGone(message, item.id)
            }
        }
    }

    /** What this phone keeps of [chat]'s shared media (its settings' Storage). */
    fun chatStorage(chat: String): ChatStorage {
        var mine = 0L; var mineCount = 0
        var theirs = 0L; var theirsCount = 0
        var copies = 0L; var copiesCount = 0
        var only = 0L; var onlyCount = 0
        var lasting = 0L
        var shared = 0; var lost = 0
        for (message in store.messagesWith(chat).filter { it.media != null && !it.deleted }) {
            for (item in message.media?.items.orEmpty()) {
                for (part in item.parts) {
                    val size = files.sizeOf(part.blob).takeIf { it > 0 } ?: continue
                    if (message.outgoing) { mine += size; mineCount++ } else {
                        theirs += size; theirsCount++
                        if (!refetchable(message)) lasting += size
                    }
                }
                if (store.mediaSource(message.id, item.id) != null && store.mediaSource(message.id, "${item.id}$SOURCE_GONE") == null) shared++
                val blob = store.mediaSource(message.id, "${item.id}$ORIGINAL_BLOB")
                val size = blob?.let { files.originalSize(it) } ?: 0
                if (size > 0 && files.keptOriginal(blob!!)) { only += size; onlyCount++ } else if (size > 0) { copies += size; copiesCount++ }
                if (size == 0L && !originalElsewhere(message, item)) lost++
            }
        }
        return ChatStorage(mine, mineCount, theirs, theirsCount, copies, copiesCount, only, onlyCount, lasting, shared, lost)
    }

    /** A received message's previews are still on the server (fetched again after a clear). */
    private fun refetchable(message: TextMessage): Boolean = now() - message.at < keptFor(message)

    /** How long the server keeps what [message] shared ([keptFor] its keepDays). */
    private fun keptFor(message: TextMessage?): Long = keptFor(message?.media?.keepDays ?: 0)

    /**
     * Clears what this phone keeps of [chat]'s shared media that can come again: the previews it got that are still on
     * the server, and its copies of originals that are somewhere else too. What it shared stays (the others may ask for
     * it), and so do the only copies and the previews that are no longer on the server.
     */
    fun clearChat(chat: String): ChatStorage {
        for (message in store.messagesWith(chat).filter { it.media != null && !it.deleted }) {
            var touched = false
            for (item in message.media?.items.orEmpty()) {
                if (!message.outgoing && refetchable(message)) for (part in item.parts) {
                    if (files.has(part.blob)) { files.delete(part.blob); touched = true }
                }
                val blob = store.mediaSource(message.id, "${item.id}$ORIGINAL_BLOB")
                if (blob != null && files.originalPath(blob) != null && !files.keptOriginal(blob) && originalElsewhere(message, item)) {
                    files.deleteOriginal(blob)
                    _originals.update { it - "${message.id}/${item.id}" }
                    touched = true
                }
                if (touched) changed(message, item.id)
            }
        }
        return chatStorage(chat)
    }

    /** Whether another message of this phone's still reads its original from [source]. */
    private fun sharedElsewhere(source: String, messageId: String): Boolean =
        mediaMessages().any { m -> m.id != messageId && m.outgoing && m.media?.items.orEmpty().any { store.mediaSource(m.id, it.id) == source } }

    private fun mediaMessages(): List<TextMessage> = store.conversations().values.flatten().filter { it.media != null && !it.deleted }

    /** What the cache takes now. */
    fun cacheBytes(): Long = files.cached().sumOf { it.bytes }

    /**
     * Settings › Storage › On the server (2026-11-30, hen: "media uploaded to the server encrypted forever, with ability
     * to manage it from client"): what the server keeps of mine, by chat, the biggest first. Each shared item is one
     * row (its previews and original together, named from this phone's messages); a file no message here names (a
     * voice message, or one from before a reinstall) is a row of its own.
     */
    suspend fun serverFiles(): ServerFiles {
        val stored = myFiles()
        // Which message and item names each blob, from this phone's own messages.
        val named = mutableMapOf<String, Pair<TextMessage, AttachmentContent>>()
        for (message in mediaMessages().filter { it.outgoing }) {
            for (item in message.media?.items.orEmpty()) {
                for (part in item.parts) named[part.blob] = message to item
                store.mediaSource(message.id, "${item.id}$ORIGINAL_BLOB")?.let { named[it] = message to item }
            }
        }
        val rows = mutableMapOf<String, ServerItem>()
        for (file in stored) {
            val (message, item) = named[file.id] ?: (null to null)
            val chat = message?.user ?: file.groups.firstOrNull()?.let { Group.chatOf(it) } ?: file.peers.firstOrNull() ?: ""
            val key = if (message != null && item != null) "${message.id}/${item.id}" else file.id
            val kind = when (item?.kind) {
                MediaKind.IMAGE -> ServerItem.PICTURE
                MediaKind.VIDEO -> ServerItem.VIDEO
                MediaKind.FILE -> ServerItem.FILE
                else -> if (file.media) ServerItem.FILE else ServerItem.OTHER
            }
            val was = rows[key]
            rows[key] = ServerItem(
                key = key,
                blobs = (was?.blobs ?: emptyList()) + file.id,
                bytes = (was?.bytes ?: 0) + file.size,
                createdAt = minOf(was?.createdAt ?: file.createdAt, file.createdAt),
                chat = chat,
                messageId = message?.id,
                itemId = item?.id,
                kind = kind,
                name = item?.name.orEmpty(),
                only = (was?.only ?: false) || file.only,
            )
        }
        val chats = rows.values.groupBy { it.chat }
            .map { (chat, items) -> ServerChat(chat, items.sumOf { it.bytes }, items.sortedByDescending { it.bytes }) }
            .sortedByDescending { it.bytes }
        return ServerFiles(chats.sumOf { it.bytes }, chats)
    }

    /**
     * Deletes [item] from the server (Settings › Storage › On the server). Its message stays: the previews this phone
     * and others already have still show. An original this phone can still read goes up again when someone asks; the
     * only copy is gone for good, and asking for it says so.
     */
    suspend fun deleteFromServer(item: ServerItem) {
        for (blob in item.blobs) blobs.delete(blob)
        val messageId = item.messageId ?: return
        val itemId = item.itemId ?: return
        store.removeMediaSource(messageId, "$itemId$ORIGINAL_BLOB")
        store.removeMediaSource(messageId, "$itemId$ORIGINAL_UPLOADED")
    }

    private var trimming: Job? = null

    /** The cache grew: kept within its limit a moment later (once for many parts that come together). */
    private fun trimSoon() {
        val scope = scope ?: return
        if (trimming?.isActive == true) return
        trimming = scope.launch {
            delay(TRIM_WAIT)
            runCatching { trimCache() }
        }
    }

    /**
     * Keeps the cache within Settings › Storage's limit (2026-11-28, hen): what was read longest ago goes first. With
     * Clear when storage is low on and the phone under [LOW_FREE] free, all of it that can go goes. Only what can come
     * again goes (the previews a received message still has on the server, copies of originals that are elsewhere too,
     * parts no message names); nothing read in the last [IN_USE] (what is on screen or playing). Answers the bytes
     * removed.
     */
    fun trimCache(): Long {
        val parts = files.cached()
        var total = parts.sumOf { it.bytes }
        val free = files.freeBytes()
        val low = clearWhenLow() && free in 0 until LOW_FREE
        val limit = cacheLimit().coerceAtLeast(MIN_CACHE)
        if (!low && total <= limit) return 0
        val owners = mutableMapOf<String, Pair<TextMessage, String>>()
        val lasting = mutableSetOf<String>()
        for (message in mediaMessages()) for (item in message.media?.items.orEmpty()) {
            for (part in item.parts) {
                owners[part.blob] = message to item.id
                if (message.outgoing || !refetchable(message)) lasting += part.blob
            }
            store.mediaSource(message.id, "${item.id}$ORIGINAL_BLOB")?.let { owners["#$it"] = message to item.id }
        }
        val at = now()
        var removed = 0L
        for (part in parts.sortedBy { it.lastRead }) {
            if (!low && total <= limit) break
            if (at - part.lastRead < IN_USE) continue
            val owner = owners[if (part.original) "#${part.name}" else part.name]
            if (part.original) {
                files.deleteOriginal(part.name)
                owner?.let { (m, i) -> _originals.update { it - "${m.id}/$i" } }
            } else {
                if (part.name in lasting) continue
                files.delete(part.name)
            }
            total -= part.bytes
            removed += part.bytes
            owner?.let { (m, i) -> changed(m, i) }
        }
        return removed
    }

    companion object {
        const val MAX_ITEMS = 30

        /** Beside an item's source in the store: it joined its message after that was made, and the chat isn't told yet. */
        private const val JOINS = "#joins"

        /** How often a photo that can't go up is tried again before it waits for the next connection, and after how long. */
        private const val JOIN_TRIES = 6
        private const val JOIN_AGAIN_MS = 5_000L

        /**
         * Pictures and videos read and made into previews at once when a draft is made: one, as hen asked of every
         * encoding (2026-12-06, "encode only one file at a time"); the draft shows each one's progress meanwhile.
         */
        const val PREPARE_AT_ONCE = 1
        const val MAX_CAPTION = 4000

        /**
         * Pictures sent first (MediaContent.quiet): their caption box counts as closed this long after the last sign of
         * it (2026-11-30, hen's S25: Sharon's phone never ended it, and her pictures said "writing…" for hours). The
         * sender's own box sends them alone after as long without a letter.
         */
        const val CAPTION_IDLE_MS = 120_000L

        /**
         * When [message]'s caption box closes by itself: [CAPTION_IDLE_MS] after the latest of its time, the last word
         * of it kept here (TextMessage.captionAt) and [signal] (its live edit now); null when it isn't open (not sent
         * first, its caption came) or this phone's own box holds it (TextMessage.captionHere: that box ends it).
         * Worked out from times only, so a restart changes nothing.
         */
        fun captionClosesAt(message: TextMessage, signal: Long?): Long? {
            if (message.media?.quiet != true || message.captionHere || message.deleted) return null
            return maxOf(message.at, message.captionAt ?: 0L, signal ?: 0L) + CAPTION_IDLE_MS
        }

        /**
         * [message] as the chat shows it at [now]: pictures sent first whose caption box closed by itself are a message
         * like any other, with the words that came (else none), and no longer quiet.
         */
        fun shownAt(message: TextMessage, signal: Long?, now: Long): TextMessage {
            val closes = captionClosesAt(message, signal) ?: return message
            if (now < closes) return message
            val media = message.media!!.copy(quiet = false)
            return message.copy(media = media, body = fallback(media))
        }

        /** A preview goes up in pieces this big (its progress shown as it goes). */
        const val PREVIEW_PIECE = 64L * 1024
        const val MAX_NAME = 200

        /** How long a request for an original waits for the sharing phone's answer (it may be asleep: a push wakes it). */
        const val ANSWER_WAIT = 90_000L
        const val ASK_AGAIN_EVERY = 60 * 60_000L
        const val PREVIEW_ANSWER = "#preview"

        /** Tries in a row with nothing new before a fetch or an upload gives up; the wait grows with each. */
        const val FETCH_TRIES = 4
        const val RETRY_WAIT = 2_000L

        /** An original is uploaded in pieces about this big (each one PUT). */
        const val PIECE = 1 shl 20

        /** The server keeps an original 30 days (media_days); asked again a day before that. */
        const val ORIGINAL_KEPT = 29L * 24 * 60 * 60 * 1000
        const val DAY = 24L * 60 * 60 * 1000

        /**
         * How long the server keeps what a message shared with [keepDays] (MediaContent.keepDays): forever
         * ([MediaContent.FOREVER], from 2026-11-28: [Long.MAX_VALUE]); its days, a day less to be safe; 0 (older apps)
         * the server's 30 days, a day less ([ORIGINAL_KEPT]).
         */
        fun keptFor(keepDays: Int): Long = when {
            keepDays == 0 -> ORIGINAL_KEPT
            keepDays < 0 -> Long.MAX_VALUE
            else -> (keepDays - 1L).coerceAtLeast(1) * DAY
        }

        /**
         * Until when the server keeps an original uploaded at [uploadedAt] for a message with [keepDays] (the viewer's
         * Info, "The server keeps the original until …"): 0 when it never went up, [Long.MAX_VALUE] when kept for good.
         */
        fun onServerUntil(uploadedAt: Long, keepDays: Int): Long {
            if (uploadedAt <= 0) return 0
            val kept = keptFor(keepDays)
            return if (kept == Long.MAX_VALUE) Long.MAX_VALUE else uploadedAt + kept
        }

        /** How long an original uploaded at once waits for its message to be on the server before telling the chat. */
        const val AHEAD_WAIT = 10L * 60 * 1000

        /** Where an item's original blob id and its upload time are kept beside its source (MessagingStore.mediaSource). */
        private const val ORIGINAL_BLOB = "#original"
        private const val ORIGINAL_UPLOADED = "#uploaded"

        /** An original's own key, "blob:hex" (a re-shared item's: its item key isn't in that chat). */
        private const val ORIGINAL_KEY = "#okey"

        /** An original going up: its blob id until it is all there (so it goes on from what the server has), and how much is. */
        private const val PART = "#part"
        private const val PART_DONE = "#partdone"

        /** How the original on the server is packed ([Packing]), when it is. */
        private const val PACKED = "#packed"

        /** Who asked for an item's original that waits, and what I said: "mode|user:device,..." (2026-12-06). */
        private const val ASKED = "#asked"
        private const val ASKED_OPEN = "open"
        private const val ASKED_WAIT = "wait"
        private const val ASKED_NOW = "now"

        /** An item shared again: the "message/item" it was first shared as (its original can be shared from there). */
        private const val FROM = "#from"

        /** Where the log of requests for originals is kept (beside the sources, under a key no message has). */
        private const val REQUESTS = "#requests"
        const val MAX_REQUESTS = 2000

        /** Who told this phone what they hold of an item, and since when this phone's own shared file is gone. */
        private const val HOLDERS = "#holders"
        private const val SOURCE_GONE = "#gone"

        /** When the composition of an item last changed (the asker's or sender's clock): an older ask is ignored. */
        private const val CROP_AT = "#cropat"

        /** At most this many holders kept per item (a group's phones). */
        private const val MAX_HOLDERS = 64
        private const val MAX_WIDTHS = 16
        /** How many blob questions a "what the server has" check asks at once. */
        private const val SERVER_ASKS = 6

        /** Holdings that change together go in one message this long after the first change. */
        const val REPORT_WAIT = 3_000L

        /** Items per holdings message (well inside an envelope). */
        const val HOLDINGS_PART = 200

        /** A preview is fetched whole into memory; one this big isn't a preview. */
        const val MAX_PREVIEW_BYTES = 64L shl 20

        /** Settings › Storage › Cache limit: 10 GB unless changed, 1 GB at least (2026-11-28, hen). */
        const val GB = 1L shl 30
        const val DEFAULT_CACHE = 10 * GB
        const val MIN_CACHE = GB

        /** Under this much free on the phone, Clear when storage is low clears the cache. */
        const val LOW_FREE = 2 * GB

        /** A part read this recently is in use (on screen or playing): the cache limit leaves it. */
        const val IN_USE = 10L * 60 * 1000

        /** The cache is trimmed this long after it grew. */
        const val TRIM_WAIT = 5_000L

        /** Pieces of a streamed original read ahead of the player. */
        const val STREAM_AHEAD = 32

        fun validBlob(id: String): Boolean = id.length == 32 && id.all { it in '0'..'9' || it in 'a'..'f' }

        /** The text older apps (and notifications) show for [media]: its caption, or what it is. */
        fun fallback(media: MediaContent): String {
            media.caption.takeIf { it.isNotBlank() }?.let { return it }
            val kinds = media.items.map { it.kind }.distinct()
            val sign = when (kinds.singleOrNull()) {
                MediaKind.IMAGE -> "📷"
                MediaKind.VIDEO -> "🎬"
                else -> "📎"
            }
            return if (media.items.size > 1) "$sign ×${media.items.size}" else sign
        }
    }
}

/** A preview this phone made to send is gone from its storage before it was uploaded. */
class MissingPreviewException : Exception("The preview to upload is gone from this phone")
