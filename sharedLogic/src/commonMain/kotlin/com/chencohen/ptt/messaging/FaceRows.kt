package com.chencohen.ptt.messaging

/**
 * The faces rows under messages (who read up to there, whose phone got it) without making the chat slide
 * (2026-12-21, hen: "i want less movements between editing and sending", and "i still want faces in their row because
 * of a group chat to show exactly which member read what").
 *
 * A row holds its room while it has a face in it, and the one under my newest message always does, empty or not, so a
 * face arriving there pushes nothing ([reserved]). A row a face has just left (or the one under the message that was
 * my newest before a send) doesn't close at once: it waits for a pause of [QUIET_MS] in my typing and sending, then
 * closes in [CLOSE_MS]; one out of view closes at once ([mayClose]). So while I write, the chat above moves only by
 * the message I send.
 */
object FaceRows {
    /** The pause in typing and sending an emptied row waits for before it closes. */
    const val QUIET_MS = 3_000L

    /** How long an emptied row takes to close. */
    const val CLOSE_MS = 300

    /** Whether the row under a message holds its room: [faces] in it, or under my newest message ([mineNewest]). */
    fun reserved(faces: Int, mineNewest: Boolean): Boolean = faces > 0 || mineNewest

    /** When a row emptied at [emptiedAt] may close, I last having typed or sent at [activeAt]. */
    fun closesAt(emptiedAt: Long, activeAt: Long): Long = maxOf(emptiedAt, activeAt) + QUIET_MS

    /** Whether a row emptied at [emptiedAt] closes [now]: out of view at once, else after the pause ([closesAt]). */
    fun mayClose(now: Long, emptiedAt: Long, activeAt: Long, inView: Boolean = true): Boolean = !inView || now >= closesAt(emptiedAt, activeAt)
}
