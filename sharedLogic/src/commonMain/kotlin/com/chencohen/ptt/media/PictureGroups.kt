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
 * What the sender chose for one picture or video: its seam with the one before it ([AttachmentContent.together], when), that it
 * shows first ([AttachmentContent.mainAt]), and a square or whole ([AttachmentContent.shape], when; [ChatShape]). A draft keeps these beside its pictures until it is sent.
 */
data class PictureChoice(val together: Int = AttachmentContent.BY_TIME, val togetherAt: Long = 0, val mainAt: Long = 0, val shape: Int = AttachmentContent.BY_PHONE, val shapeAt: Long = 0)

/**
 * Which pictures of a message are groups. Between every two next to each other is a seam: joined, or apart. It starts as
 * their times say, joined when the later one was taken within [NEAR_MS] of the one before it (a chain, so a group may
 * span longer; never by when they were sent), and the sender may turn it either way (2026-12-31, hen: "manually grouping
 * more images in that massage or split group"). The order never changes, and nothing groups over two messages. What has no
 * time of its own stays alone until it is joined. Files and videos always do: a video plays where it stands, with its
 * controls under it.
 */
object PictureGroups {
    /** Two minutes (hen). */
    const val NEAR_MS = 120_000L

    /** The groups of [items], two pictures or more each, in their order. */
    fun of(items: List<AttachmentContent>): List<PictureGroup> {
        val out = ArrayList<PictureGroup>()
        var first = 0
        for (i in 1..items.size) {
            if (i < items.size && joined(items, i)) continue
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

    /** Whether the item at [place] of [items] has a seam with the one before it that can be turned: both are pictures. */
    fun hasSeam(items: List<AttachmentContent>, place: Int): Boolean =
        place in 1..items.lastIndex && items[place - 1].kind == MediaKind.IMAGE && items[place].kind == MediaKind.IMAGE

    /** Whether the item at [place] of [items] is together with the one before it. */
    fun joined(items: List<AttachmentContent>, place: Int): Boolean = hasSeam(items, place) && when (items[place].together) {
        AttachmentContent.JOINED -> true
        AttachmentContent.APART -> false
        else -> near(items[place - 1], items[place])
    }

    private fun near(before: AttachmentContent, item: AttachmentContent): Boolean =
        before.takenAt > 0 && item.takenAt > 0 && abs(item.takenAt - before.takenAt) <= NEAR_MS

    /**
     * [items] with the seams before [wanted]'s pictures (by item id) joined (true) or apart, chosen at [at]. One that is so
     * already isn't touched, and one turned back to what the times say is by time again.
     */
    fun join(items: List<AttachmentContent>, wanted: Map<String, Boolean>, at: Long): List<AttachmentContent> = items.mapIndexed { i, item ->
        val want = wanted[item.id]
        if (want == null || !hasSeam(items, i) || joined(items, i) == want) item
        else item.copy(
            together = if (near(items[i - 1], item) == want) AttachmentContent.BY_TIME else if (want) AttachmentContent.JOINED else AttachmentContent.APART,
            // After the choice before it, whatever the clock says.
            togetherAt = maxOf(at, item.togetherAt + 1),
        )
    }

    /** [items] with the seam before picture [itemId] turned: joined becomes apart, apart joined. */
    fun flip(items: List<AttachmentContent>, itemId: String, at: Long): List<AttachmentContent> =
        join(items, mapOf(itemId to !joined(items, items.indexOfFirst { it.id == itemId })), at)

    /** [items] with picture [itemId] the main one of its group, chosen at [at]; as they were when it is, or is in none. */
    fun first(items: List<AttachmentContent>, itemId: String, at: Long): List<AttachmentContent> {
        val group = with(items, itemId) ?: return items
        val main = items[group.main]
        if (main.id == itemId) return items
        // After the one chosen before it, whatever the clock says.
        return items.map { if (it.id == itemId) it.copy(mainAt = maxOf(at, main.mainAt + 1)) else it }
    }

    /**
     * [items] less [itemId]. The ones around it meet: when its sender had a say in either of its seams, they are together
     * only if both were joined; else their times say. Every phone works out the same.
     */
    fun without(items: List<AttachmentContent>, itemId: String): List<AttachmentContent> {
        val at = items.indexOfFirst { it.id == itemId }
        if (at < 0) return items
        val rest = items.filterIndexed { i, _ -> i != at }
        if (!hasSeam(items, at) || !hasSeam(items, at + 1)) return rest
        val gone = items[at]
        val next = items[at + 1]
        if (gone.together == AttachmentContent.BY_TIME && next.together == AttachmentContent.BY_TIME) return rest
        val both = joined(items, at) && joined(items, at + 1)
        val now = next.copy(together = if (both) AttachmentContent.JOINED else AttachmentContent.APART, togetherAt = maxOf(gone.togetherAt, next.togetherAt))
        return rest.map { if (it.id == next.id) now else it }
    }

    /** What was chosen for each of [items], by item id. */
    fun choices(items: List<AttachmentContent>): Map<String, PictureChoice> = items.associate { it.id to PictureChoice(it.together, it.togetherAt, it.mainAt, it.shape, it.shapeAt) }

    /** [items] with what was chosen for them. */
    fun chosen(items: List<AttachmentContent>, choices: Map<String, PictureChoice>): List<AttachmentContent> = items.map { item ->
        choices[item.id]?.let { item.copy(together = it.together, togetherAt = it.togetherAt, mainAt = it.mainAt, shape = it.shape, shapeAt = it.shapeAt) } ?: item
    }

    /** A small picture's width over its height: its own shape (not the chat's square, ChatShape), so far as a row of them bears it. */
    fun smallShape(item: AttachmentContent): Float =
        if (item.width > 0 && item.height > 0) (item.shownWidth.toFloat() / item.shownHeight).coerceIn(SMALL_NARROWEST, SMALL_WIDEST) else 1f

    /** The same in the viewer's reel, which is higher and bears more (Journal's reel). */
    fun reelShape(item: AttachmentContent): Float =
        if (item.width > 0 && item.height > 0) (item.shownWidth.toFloat() / item.shownHeight).coerceIn(REEL_NARROWEST, REEL_WIDEST) else 1f

    private const val REEL_NARROWEST = 0.4f
    private const val REEL_WIDEST = 2.5f
    private const val SMALL_NARROWEST = 0.5f
    private const val SMALL_WIDEST = 2.2f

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
