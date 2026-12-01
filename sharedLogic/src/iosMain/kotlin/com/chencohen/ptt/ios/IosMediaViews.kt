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
