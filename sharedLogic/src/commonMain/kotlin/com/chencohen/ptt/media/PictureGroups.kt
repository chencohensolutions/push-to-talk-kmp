package com.chencohen.ptt.media

import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.MediaKind
import kotlin.math.abs

/**
 * Pictures of one message taken close together, shown as one with a strip of small ones under it (2026-12-31, hen: "i want
 * to be able to group images in a message so i could swipe left or right between images"; "the group is if the images is
 * taken 2 minutes apart"): the items from [first] to [last] of the message, in its order, and the one that shows first
 * ([main]). All three are places among the message's items.
 */
data class PictureGroup(val first: Int, val last: Int, val main: Int) {
    val size: Int get() = last - first + 1
    val places: IntRange get() = first..last
}

/**
 * Which pictures of a message are groups. Items next to each other are, each taken within [NEAR_MS] of the one before it (a
 * chain, so a group may span longer). By when they were taken, never by when they were sent, and never over two messages. What has no
 * time of its own stays alone, and so do files, and videos: those play where they stand, with their controls under them.
 */
object PictureGroups {
    /** Two minutes (hen). */
    const val NEAR_MS = 120_000L

    /** The groups of [items], two pictures or more each, in their order. */
    fun of(items: List<AttachmentContent>): List<PictureGroup> {
        val out = ArrayList<PictureGroup>()
        var first = 0
        for (i in 1..items.size) {
            if (i < items.size && near(items[i - 1], items[i])) continue
            if (i - first > 1) out += PictureGroup(first, i - 1, mainOf(items, first, i - 1))
            first = i
        }
        return out
    }

    /** The group that item [itemId] of [items] is in; null: it stands alone (or isn't there). */
    fun with(items: List<AttachmentContent>, itemId: String): PictureGroup? {
        val at = items.indexOfFirst { it.id == itemId }
        return if (at < 0) null else of(items).firstOrNull { at in it.places }
    }

    private fun near(before: AttachmentContent, item: AttachmentContent): Boolean =
        timed(before) && timed(item) && abs(item.takenAt - before.takenAt) <= NEAR_MS

    private fun timed(item: AttachmentContent): Boolean = item.kind == MediaKind.IMAGE && item.takenAt > 0

    /** The one its writer chose last ([AttachmentContent.mainAt]), else the first. */
    private fun mainOf(items: List<AttachmentContent>, first: Int, last: Int): Int {
        var main = first
        for (i in first + 1..last) if (items[i].mainAt > items[main].mainAt) main = i
        return main
    }

    /**
     * Where the whole of a picture lies that fills a frame of [width] by [height] and is cut to it: left, top, width and
     * height, from the frame's own corner. [shape]: its width over its height; [focusX], [focusY]: its point of interest,
     * 0 to 1, which is kept in the frame as far as it goes.
     */
    fun cover(width: Float, height: Float, shape: Float, focusX: Float, focusY: Float): Cover {
        if (width <= 0f || height <= 0f || shape <= 0f) return Cover(0f, 0f, width, height)
        val wide = shape > width / height
        val w = if (wide) height * shape else width
        val h = if (wide) height else width / shape
        return Cover((width - w) * focusX, (height - h) * focusY, w, h)
    }

    data class Cover(val left: Float, val top: Float, val width: Float, val height: Float)
}
