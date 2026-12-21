package com.chencohen.ptt.messaging

/**
 * The writing pill's parts (2026-12-21, hen: "i want to redesign the textbox and plus and menu buttons", picked "A. One
 * pill, menu stays put"): what stands at its end, and what +'s tray over it holds.
 */
object MessageBar {
    /** What the pill's end shows. */
    enum class End { CAMERA, SEND, NOTHING }

    /**
     * [text], what is written: with words, Send; without, the camera, where there is one ([camera]). [saying]: my push's
     * words stand in the pill while I hold Push, so it isn't empty though nothing is typed, and no camera comes.
     */
    fun end(text: String, camera: Boolean, saying: Boolean): End = when {
        text.isNotBlank() -> End.SEND
        camera && !saying -> End.CAMERA
        else -> End.NOTHING
    }

    /**
     * How much of itself the sent words' copy shows as it leaves the pill, which stays under it: at [progress] 0 only its
     * words are drawn, over the pill as it stands; its page and its outline are whole a quarter of the way out.
     */
    fun flown(progress: Float): Float = (progress / 0.25f).coerceIn(0f, 1f)

    /** An entry of +'s tray. */
    enum class Entry { GALLERY, CAMERA, FILE, FACE }

    /**
     * +'s tray, in its order: [attach], files can be sent here (none of it without); [camera], the phone's camera can be
     * opened; [faces], I have faces to send.
     */
    fun tray(attach: Boolean, camera: Boolean, faces: Boolean): List<Entry> =
        if (!attach) emptyList()
        else Entry.entries.filter {
            when (it) {
                Entry.GALLERY, Entry.FILE -> true
                Entry.CAMERA -> camera
                Entry.FACE -> faces
            }
        }
}
