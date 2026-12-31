package com.chencohen.ptt.messaging

/**
 * The writing pill's parts (2026-12-21, hen: "i want to redesign the textbox and plus and menu buttons", picked "A. One
 * pill, menu stays put"): what stands at its end, and what +'s tray over it holds.
 */
object MessageBar {
    /** What the pill's end shows. */
    enum class End { CAMERA, NEW_LINE, SEND, NOTHING }

    /**
     * [text], what is written: with words, the new-line button (2026-12-22, hen: "the keyboard enter key will send the
     * message and to replace the send button with break line button"; it was Send); without, the camera, where there is one ([camera]). [saying]: my push's
     * words stand in the pill while I hold Push, so it isn't empty though nothing is typed, and no camera comes.
     * [enterSends] ([TalkSettings.enterSends]): off, the keyboard's Enter begins a new line and this button is Send.
     */
    fun end(text: String, camera: Boolean, saying: Boolean, enterSends: Boolean): End = when {
        text.isNotBlank() -> if (enterSends) End.NEW_LINE else End.SEND
        camera && !saying -> End.CAMERA
        else -> End.NOTHING
    }

    /** What is written, and where the caret is in it. */
    data class Written(val text: String, val caret: Int)

    /**
     * [text] with a line break where the caret is, in place of what is selected ([start] to [end], either way round), and
     * the caret after it.
     */
    fun newLine(text: String, start: Int, end: Int): Written {
        val from = minOf(start, end).coerceIn(0, text.length)
        val to = maxOf(start, end).coerceIn(0, text.length)
        return Written(text.substring(0, from) + "\n" + text.substring(to), from + 1)
    }

    /**
     * Whether [text], given by the keyboard [sinceMs] after Send, is only the words that were [sent]: a keyboard takes the
     * space at their end away as its Send key is tapped, and says so after they went, which wrote them into the box again
     * (2026-12-22, hen: "when i send a text with space at the end ... the textbox keep the text, it shouldn't").
     */
    fun sentAgain(text: String, sent: String, sinceMs: Long): Boolean = sinceMs < 500 && text.isNotBlank() && text.trim() == sent.trim()

    /**
     * How much of itself the sent words' copy shows as it leaves the pill, which stays under it: at [progress] 0 only its
     * words are drawn, over the pill as it stands; its page and its outline are whole a quarter of the way out.
     */
    fun flown(progress: Float): Float = (progress / 0.25f).coerceIn(0f, 1f)

    /** An entry of +'s tray. */
    enum class Entry { GALLERY, CAMERA, SERIES, FILM, FILE, LOCATION, FACE }

    /**
     * +'s tray, in its order: [attach], files can be sent here (none of it without); [camera], the phone's camera can be
     * opened; [film], Talk's own can (Film live, and the photo series, 2026-12-28); [location], where I am can be sent
     * (2026-12-31); [faces], I have faces to send.
     */
    fun tray(attach: Boolean, camera: Boolean, film: Boolean, location: Boolean, faces: Boolean): List<Entry> =
        if (!attach) emptyList()
        else Entry.entries.filter {
            when (it) {
                Entry.GALLERY, Entry.FILE -> true
                Entry.CAMERA -> camera
                Entry.SERIES, Entry.FILM -> film
                Entry.LOCATION -> location
                Entry.FACE -> faces
            }
        }
}
