package com.chencohen.ptt.media.live

/**
 * Which quality a live film is sent in: as good as the connection takes (hen, 2026-12-22: 5, 3 or 1.5 Mbit/s, by itself). It goes
 * down as soon as the server falls behind, and up again only after the connection had room for more for a while, so
 * the picture doesn't go back and forth.
 */
internal class LiveSpeed(most: Int = LEVELS.first()) {
    /** The best it may be: what who films chose. */
    var most = most
        set(value) {
            field = value
            // Down at once; up only as the connection allows.
            if (bitrate > value) bitrate = value
            roomSince = -1
        }
    var bitrate = most
        private set
    private var changedAt = 0L
    private var roomSince = -1L
    private var lastBehind = 0L

    /** Asked about once a second. [behindMs]: how far the server is behind; [line]: what the connection took lately, in bits a second. */
    fun next(nowMs: Long, behindMs: Long, line: Long): Int {
        val growing = behindMs > lastBehind
        lastBehind = behindMs
        val at = LEVELS.indexOf(bitrate)
        val better = LEVELS.getOrNull(at - 1)?.takeIf { it <= most }
        val room = better != null && behindMs < FINE_MS && line > better * SPARE
        roomSince = if (!room) -1 else if (roomSince < 0) nowMs else roomSince
        when {
            behindMs > LATE_MS && growing && nowMs - changedAt >= DOWN_EVERY_MS && at < LEVELS.lastIndex -> change(LEVELS[at + 1], nowMs)
            better != null && roomSince >= 0 && nowMs - roomSince >= UP_AFTER_MS -> change(better, nowMs)
        }
        return bitrate
    }

    private fun change(to: Int, nowMs: Long) {
        bitrate = to
        changedAt = nowMs
        roomSince = -1
    }

    companion object {
        val LEVELS = listOf(5_000_000, 3_000_000, 1_500_000)

        /** Behind by this much and growing: a level down. Half a second is usual, and who watches has about a second in hand. */
        const val LATE_MS = 3_000L
        const val FINE_MS = 2_000L
        const val DOWN_EVERY_MS = 4_000L
        const val UP_AFTER_MS = 20_000L

        /** The sound and the connection's own swings need room over the picture. */
        const val SPARE = 1.5
    }
}
