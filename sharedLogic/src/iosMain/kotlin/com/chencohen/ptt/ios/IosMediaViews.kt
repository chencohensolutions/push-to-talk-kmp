package com.chencohen.ptt.ios

import com.chencohen.ptt.connection.ObservationHandle
import com.chencohen.ptt.media.OriginalState
import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.MessagingController
import com.chencohen.ptt.messaging.TextMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import platform.Foundation.NSData
import okio.Path.Companion.toPath

/**
 * One picture, video or file of a shared message, flat, for the SwiftUI chat (docs/ios.md, "Media"): Swift gets a plain
 * list of these, never the message's nested content or its keys.
 */
class IosMediaItem(
    val messageId: String,
    val id: String,
    /** [com.chencohen.ptt.messaging.MediaKind]: 1 picture, 2 video, 3 file. */
    val kind: Int,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    /** Words written above this item. */
    val text: String,
    val name: String,
    val size: Long,
    val mime: String,
    /** A ThumbHash, about 25 bytes (empty: none), drawn while the preview comes. */
    val thumb: NSData,
    val takenAt: Long,
    val takenOffsetMin: Int,
    val hasPlace: Boolean,
    val latE7: Int,
    val lonE7: Int,
    /** A video has a clip (its 1080p HEVC preview) to play in the chat. */
    val hasClip: Boolean,
    /** The shape the preview is drawn at: width over height, kept between 0.4 and 3. */
    val aspect: Double,
    /** The part of the picture its previews keep (0 to 1 each side; the whole picture when [hasCrop] is false). */
    val hasCrop: Boolean,
    val cropX: Double,
    val cropY: Double,
    val cropW: Double,
    val cropH: Double,
)

/** How far something media is, by its id: [kind] is "up" (a message's previews going up), "down" or "encode" (a clip being made). */
class IosMediaProgress(val kind: String, val id: String, val fraction: Double)

/** Where an original of one item stands (the viewer's pill): see [IosMediaViews.originalPhase]. */
class IosOriginalPhase(val messageId: String, val itemId: String, val phase: String, val done: Long, val total: Long, val path: String)

/** Reads for the media in a chat: the item list of a message, its previews, how far uploads and downloads are. */
object IosMediaViews {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Whether [message] shares pictures, videos or files. */
    fun isMedia(message: TextMessage): Boolean = message.media != null

    /** The items of [message], in order; empty for a text. */
    fun items(message: TextMessage): List<IosMediaItem> =
        message.media?.items.orEmpty().map { item(message.id, it) }

    /** The words under the items (the caption), empty for none. */
    fun caption(message: TextMessage): String = message.media?.caption.orEmpty()

    private fun item(message: String, a: AttachmentContent): IosMediaItem {
        val crop = a.crop
        // The crop's keys are the 0..1 box the preview shows (CropContent); read through toFraction to stay in step with Android.
        val box = IosCrop.box(crop)
        val w = if (a.width > 0) a.width else 1
        val h = if (a.height > 0) a.height else 1
        val shownW = if (box != null) w * box.w else w.toDouble()
        val shownH = if (box != null) h * box.h else h.toDouble()
        val aspect = (shownW / shownH).coerceIn(0.4, 3.0)
        return IosMediaItem(
            messageId = message, id = a.id, kind = a.kind, width = a.width, height = a.height, durationMs = a.durationMs,
            text = a.text, name = a.name, size = a.size, mime = a.mime, thumb = a.thumb.toNSData(),
            takenAt = a.takenAt, takenOffsetMin = a.takenOffsetMin, hasPlace = a.hasPlace, latE7 = a.latE7, lonE7 = a.lonE7,
            hasClip = a.clip != null, aspect = aspect, hasCrop = box != null,
            cropX = box?.x ?: 0.0, cropY = box?.y ?: 0.0, cropW = box?.w ?: 1.0, cropH = box?.h ?: 1.0,
        )
    }

    /** The preview (JPEG XL) of an item, opened; [done] gets it on the main thread, null when it can't be had now. */
    fun preview(controller: MessagingController, messageId: String, itemId: String, done: (NSData?) -> Unit) {
        scope.launch { done(controller.mediaPreview(messageId, itemId)?.toNSData()) }
    }

    /** The clip (an MP4) of a video, opened; [done] gets it on the main thread. */
    fun clip(controller: MessagingController, messageId: String, itemId: String, done: (NSData?) -> Unit) {
        scope.launch { done(controller.mediaClip(messageId, itemId)?.toNSData()) }
    }

    /** Where an item is kept, for the viewer's Info; [done] gets it on the main thread (null: not known). */
    fun keeping(controller: MessagingController, messageId: String, itemId: String, done: (IosKeepingInfo?) -> Unit) {
        scope.launch {
            val k = controller.mediaKeeping(messageId, itemId)
            done(k?.let {
                IosKeepingInfo(
                    parts = it.parts.map { p -> IosPartInfo(p.poster, p.width, p.height, p.bytes, p.mime, p.here, p.shown) },
                    originalPath = it.originalPath.orEmpty(), originalIsSource = it.originalIsSource, originalBytes = it.originalBytes,
                    originalWidth = it.originalWidth, originalHeight = it.originalHeight, originalMime = it.originalMime,
                    originalUploadedAt = it.originalUploadedAt, onlyCopy = it.onlyCopy, onServerUntil = it.originalOnServerUntil,
                    sourceUnreadable = it.sourceUnreadable,
                    peers = it.peers.map { p -> IosPeerInfo(p.user, p.original, p.previewWidth, when (p.has) { null -> -1; true -> 1; false -> 0 }, p.device, p.held, p.keptWidth) },
                )
            })
        }
    }

    /** Reads what was picked for [chat] into drafts (shown in the chat before they are sent); [done] gets them. */
    fun draft(controller: MessagingController, chat: String, sources: List<String>, done: (List<TextMessage>) -> Unit) {
        controller.draftMedia(chat, sources, done)
    }

    /** Sends the drafts with [caption] (nothing taken out but the [removed] items; no words above any). */
    fun sendDraft(controller: MessagingController, drafts: List<TextMessage>, caption: String, removed: List<String>, texts: Map<String, String>) {
        controller.sendDraft(drafts, caption, removed.toSet(), texts)
    }

    /** Drops drafts that won't be sent. */
    fun dropDraft(controller: MessagingController, drafts: List<TextMessage>) = controller.dropDraft(drafts)

    /** What this phone keeps of [chat]'s shared media; [done] on the main thread. */
    fun storage(controller: MessagingController, chat: String, done: (com.chencohen.ptt.media.ChatStorage) -> Unit) {
        scope.launch { done(controller.chatStorage(chat)) }
    }

    /** Clears what can come again, answers what is kept then. */
    fun clearStorage(controller: MessagingController, chat: String, done: (com.chencohen.ptt.media.ChatStorage) -> Unit) {
        scope.launch { done(controller.clearChatStorage(chat)) }
    }

    /** How many requests for my originals [chat] logged, and how many of them were refused: [done] (all, refused). */
    fun requestCounts(controller: MessagingController, chat: String, done: (Int, Int) -> Unit) {
        scope.launch {
            val all = controller.originalRequests(chat)
            done(all.size, all.count { com.chencohen.ptt.media.RequestResult.refused(it.result) })
        }
    }

    /** A size as the storage card says it ("12 KB", "3.4 MB"). */
    fun bytes(n: Long): String = com.chencohen.ptt.util.ByteSizes.short(n)

    /** Every upload, download and clip being made now, told on the main thread whenever one changes. */
    fun observeProgress(controller: MessagingController, onChange: (List<IosMediaProgress>) -> Unit): ObservationHandle {
        val job = scope.launch {
            combine(controller.uploads, controller.transfers, controller.encoding) { up, down, encode ->
                up.map { IosMediaProgress("up", it.key, it.value.toDouble()) } +
                    down.map { IosMediaProgress("down", it.key, it.value.toDouble()) } +
                    encode.map { IosMediaProgress("encode", it.key, it.value.toDouble()) }
            }.collect(onChange)
        }
        return ObservationHandle { job.cancel() }
    }

    /** Where each original asked for stands, told on the main thread whenever one changes. */
    fun observeOriginals(controller: MessagingController, onChange: (List<IosOriginalPhase>) -> Unit): ObservationHandle {
        val job = scope.launch {
            controller.originals.collect { map ->
                onChange(map.map { (key, state) -> originalPhase(key, state) })
            }
        }
        return ObservationHandle { job.cancel() }
    }

    private fun originalPhase(key: String, state: OriginalState): IosOriginalPhase {
        val message = key.substringBefore('/')
        val item = key.substringAfter('/', "")
        return when (state) {
            is OriginalState.Asking -> IosOriginalPhase(message, item, "asking", 0, 0, "")
            is OriginalState.Coming -> IosOriginalPhase(message, item, "coming", state.done, state.total, "")
            is OriginalState.Ready -> IosOriginalPhase(message, item, "ready", 0, 0, state.path)
            is OriginalState.Streaming -> IosOriginalPhase(message, item, "streaming", 0, state.size, "")
            OriginalState.Gone -> IosOriginalPhase(message, item, "gone", 0, 0, "")
            OriginalState.Changed -> IosOriginalPhase(message, item, "changed", 0, 0, "")
            OriginalState.Unreadable -> IosOriginalPhase(message, item, "unreadable", 0, 0, "")
            OriginalState.Failed -> IosOriginalPhase(message, item, "failed", 0, 0, "")
        }
    }
}

/** One preview (or poster) made for an item, for the viewer's Info. */
class IosPartInfo(val poster: Boolean, val width: Int, val height: Int, val bytes: Long, val mime: String, val here: Boolean, val shown: Boolean)

/** One phone's holdings as this phone knows them: [held] is one of HeldOriginal (-1: it hasn't said). */
class IosPeerInfo(val user: String, val original: Boolean, val previewWidth: Int, val has: Int, val device: Int, val held: Int, val keptWidth: Int)

/** Where an item is kept, flat (MediaKeeping), for the viewer's Info. [has]: -1 not known, 0 no, 1 yes. */
class IosKeepingInfo(
    val parts: List<IosPartInfo>,
    val originalPath: String,
    val originalIsSource: Boolean,
    val originalBytes: Long,
    val originalWidth: Int,
    val originalHeight: Int,
    val originalMime: String,
    val originalUploadedAt: Long,
    val onlyCopy: Boolean,
    val onServerUntil: Long,
    val sourceUnreadable: Boolean,
    val peers: List<IosPeerInfo>,
)

/** A picture's composition as fractions of the whole original (CropContent counts in 1/WHOLE). */
internal object IosCrop {
    class Box(val x: Double, val y: Double, val w: Double, val h: Double)

    fun box(crop: com.chencohen.ptt.messaging.CropContent?): Box? {
        crop ?: return null
        val whole = com.chencohen.ptt.messaging.CropContent.WHOLE.toDouble()
        val box = Box(crop.left / whole, crop.top / whole, crop.keptWidth / whole, crop.kept / whole)
        return if (box.w >= 1.0 && box.h >= 1.0) null else box
    }
}

/**
 * What the share extension left in the app group's folder [directory], for the app (docs/screens/share.md, "On iOS"):
 * the shared [com.chencohen.ptt.messaging.ShareInbox] over files listed with okio, and the chats to pick from.
 */
class IosShareInbox(directory: String) {
    private val fs = okio.FileSystem.SYSTEM
    private val dir = directory.toPath()
    private val inbox = com.chencohen.ptt.messaging.ShareInbox(object : com.chencohen.ptt.messaging.InboxFiles {
        override fun list(): List<com.chencohen.ptt.messaging.InboxItem> = runCatching {
            fs.list(dir).mapNotNull { path ->
                val meta = fs.metadataOrNull(path) ?: return@mapNotNull null
                if (!meta.isRegularFile) return@mapNotNull null
                com.chencohen.ptt.messaging.InboxItem(path.toString(), path.name, meta.size ?: 0L, meta.lastModifiedAtMillis ?: 0L)
            }
        }.getOrDefault(emptyList())

        override fun delete(path: String) {
            runCatching { fs.delete(path.toPath()) }
        }
    }) { IosFolders.nowMillis() }

    /** What waits (at most one go's worth), oldest first. */
    fun waiting(): List<com.chencohen.ptt.messaging.InboxItem> = inbox.batch()

    /** Left without picking a chat: everything is deleted. */
    fun discard() = inbox.discard()

    /** The chats a share can go to. */
    fun targets(state: com.chencohen.ptt.messaging.MessagingState, me: String): List<com.chencohen.ptt.messaging.ShareTarget> =
        com.chencohen.ptt.messaging.ShareTargets.of(state, me)

    /** Shares what waits to [chat] (the files are copies: they go up at once and are deleted once the server has them). */
    fun send(controller: MessagingController, chat: String, done: (Int) -> Unit) {
        val items = waiting()
        controller.shareMedia(chat, items.map { it.path }, "") { sent ->
            // What was read is no longer needed here: the preparer keeps the source until the original is up, then drops it.
            done(sent)
        }
    }
}
