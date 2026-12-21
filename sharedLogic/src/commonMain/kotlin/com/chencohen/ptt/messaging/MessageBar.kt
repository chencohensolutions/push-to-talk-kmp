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
    fun end(text: String, camera: Boolean, saying: Boolean = false): End = when {
        text.isNotBlank() -> End.SEND
        camera && !saying -> End.CAMERA
        else -> End.NOTHING
    }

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
