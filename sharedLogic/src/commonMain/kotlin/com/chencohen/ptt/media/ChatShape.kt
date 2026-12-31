package com.chencohen.ptt.media

import com.chencohen.ptt.messaging.AttachmentContent

/**
 * The shape (width over height) a shared picture or video has in the chat, at the screen's width (2026-12-31, hen: "image
 * should be seen as cropped to square in the messages by default unless its wider than square or it is manually cropped";
 * "sometimes when image or video is portrait mode it is too tall to grasp in one screen"). How each phone draws it, never
 * sent, so messages from before are drawn so too.
 */
object ChatShape {
    /**
     * [item]'s shape in the chat: a square for what is taller than one, cut around its point of interest; else its own. One
     * trimmed by hand keeps the shape it was given; a point of interest alone trims nothing, and says what the square keeps.
     * A film of Film live keeps its own too.
     */
    fun of(item: AttachmentContent): Float = own(item).let { if (item.live != null || trimmed(item)) it else maxOf(it, 1f) }

    /** Its own shape, of the part its sender kept, as far as a chat bears it (the draft shows it whole); not known: a square. */
    fun own(item: AttachmentContent): Float =
        if (item.width > 0 && item.height > 0) (item.shownWidth.toFloat() / item.shownHeight).coerceIn(NARROWEST, WIDEST) else 1f

    private fun trimmed(item: AttachmentContent): Boolean = item.crop?.let { it.top > 0 || it.bottom > 0 || it.left > 0 || it.right > 0 } == true

    /**
     * A draft's picture turns from whole into its place in the chat, [high] there, as it is sent. It is [tall] and scrolled by
     * [scrolled] in a room of [room], and its point of interest is [focus] of the way down it (0 to 1). What is returned is how
     * much of what goes off that room goes at its top (0 to 1), so it ends as the chat cuts it; null: nothing has to go.
     */
    fun cutFromTop(tall: Float, high: Float, focus: Float, scrolled: Float, room: Float): Float? =
        if (room - high < 1f) null else (((tall - high) * focus - scrolled) / (room - high)).coerceIn(0f, 1f)

    private const val NARROWEST = 0.4f
    private const val WIDEST = 3f
}
