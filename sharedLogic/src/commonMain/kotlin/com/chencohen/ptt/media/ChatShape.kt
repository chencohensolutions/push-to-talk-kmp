package com.chencohen.ptt.media

import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.MediaKind
import kotlin.math.abs

/**
 * The shape (width over height) a shared picture or video has in the chat, at the screen's width (2026-12-31, hen: "image
 * should be seen as cropped to square in the messages by default"; "everything should fallback to square by default",
 * "unless manualy setted full image or different crop"). The strongest first:
 *
 * 1. Trimmed by hand in crop and focus: the shape it was given.
 * 2. Its sender's choice, [AttachmentContent.shape]: a square, or whole.
 * 3. This phone's switch ([com.chencohen.ptt.messaging.TalkSettings.squares], on by default): the largest square in it, tall or wide; off: whole.
 *
 * Whole is its own shape, as far as a chat bears it. A film of Film live is always whole.
 */
object ChatShape {
    /** [item]'s shape in the chat; [squares]: this phone's switch. */
    fun of(item: AttachmentContent, squares: Boolean): Float = if (isSquare(item, squares)) 1f else own(item)

    /** Its own shape, of the part its sender kept, as far as a chat bears it (the draft shows it so); not known: a square. */
    fun own(item: AttachmentContent): Float =
        if (item.width > 0 && item.height > 0) (item.shownWidth.toFloat() / item.shownHeight).coerceIn(NARROWEST, WIDEST) else 1f

    /** Whether the chat cuts [item] to a square; a point of interest alone trims nothing, and says what the square keeps. */
    fun isSquare(item: AttachmentContent, squares: Boolean): Boolean = when {
        item.live != null || trimmed(item) -> false
        item.shape == AttachmentContent.SQUARE -> true
        item.shape == AttachmentContent.WHOLE -> false
        else -> squares
    }

    /** Whether its sender can choose between a square and whole: not where a crop by hand or a live film decides, nor when it is a square anyway. */
    fun canChoose(item: AttachmentContent): Boolean =
        (item.kind == MediaKind.IMAGE || item.kind == MediaKind.VIDEO) && item.live == null && !trimmed(item) && abs(own(item) - 1f) > ALMOST

    /** [items] with [itemId] chosen at [at] to be a [square] or whole for everyone; as they were when it was chosen so already, or can't be. */
    fun choose(items: List<AttachmentContent>, itemId: String, square: Boolean, at: Long): List<AttachmentContent> {
        val shape = if (square) AttachmentContent.SQUARE else AttachmentContent.WHOLE
        // After the choice before it, whatever the clock says.
        return items.map { if (it.id == itemId && canChoose(it) && it.shape != shape) it.copy(shape = shape, shapeAt = maxOf(at, it.shapeAt + 1)) else it }
    }

    /** The square the chat keeps of [item] drawn in its [own] shape, [width] by [height]: around its point of interest, else its middle. */
    fun squareIn(item: AttachmentContent, width: Float, height: Float): Square {
        val side = minOf(width, height)
        val (x, y) = item.crop?.focusInCrop ?: (0.5f to 0.5f)
        return Square((width - side) * x, (height - side) * y, side)
    }

    /** A square's place in a picture, in its pixels. */
    data class Square(val left: Float, val top: Float, val side: Float)

    private fun trimmed(item: AttachmentContent): Boolean = item.crop?.let { it.top > 0 || it.bottom > 0 || it.left > 0 || it.right > 0 } == true

    /**
     * A draft's picture turns from whole into its place in the chat, [high] there, as it is sent. It is [tall] and scrolled by
     * [scrolled] in a room of [room], and its point of interest is [focus] of the way down it (0 to 1). What is returned is how
     * much of what goes off that room goes at its top (0 to 1), so it ends as the chat cuts it; null: nothing has to go.
     */
    fun cutFromTop(tall: Float, high: Float, focus: Float, scrolled: Float, room: Float): Float? =
        if (room - high < 1f) null else (((tall - high) * focus - scrolled) / (room - high)).coerceIn(0f, 1f)

    /**
     * How much of a sent picture's width still shows (0 to 1) when it is [high] on its way to the chat, from a room of [room] at
     * the same width: one that grows (a wide one to its square) grows whole, its sides going, never stretched.
     */
    fun acrossAt(high: Float, room: Float): Float = if (high <= room || high <= 0f) 1f else room / high

    private const val NARROWEST = 0.4f
    private const val WIDEST = 3f

    /** So near a square that cutting it to one isn't seen. */
    private const val ALMOST = 0.01f
}
