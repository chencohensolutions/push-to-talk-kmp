package com.chencohen.ptt.messaging

/**
 * The faces rows under messages (who read up to there, whose phone has it) without empty holes and with as little
 * sliding as can be (2026-12-21, hen: "i want less movements between editing and sending", "i still want faces in
 * their row because of a group chat to show exactly which member read what", and on the S25 the empty room above and
 * under my draft).
 *
 * A row has room only while a face or the "Tell me" chip is in it ([reserved]): none under my newest message before
 * anything arrives, none under my draft, so Send opens nothing. A face hopping from one row to another closes the one
 * it leaves on the same frames as it opens the other (the UI's one move), so only what is between them shifts; a
 * first face where there was no row opens it when it arrives, not when I send.
 */
object FaceRows {
    /** Whether the row under a message has room: [faces] in it, or the "Tell me" chip ([chip]). */
    fun reserved(faces: Int, chip: Boolean): Boolean = faces > 0 || chip
}
