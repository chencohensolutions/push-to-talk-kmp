package com.chencohen.ptt.media.live

/**
 * How close behind the live moment who watches stays (hen, 2026-12-24: "it is 4 second delay minimum"): a little more than a
 * second, further on a connection that makes the picture wait, and closer again once it hasn't for a while. A film from an older app
 * ([small] false) comes a second at a time, and keeps the distance that needs.
 */
class LivePace {
    /** How far behind it aims to be. */
    var backMs = BACK_MS
        private set
    private var calmSince = 0L
    private var hurrying = false

    /** The picture had to wait for more. */
    fun waited(nowMs: Long) {
        backMs = minOf(backMs + STEP_MS, MOST_MS)
        calmSince = nowMs
    }

    /**
     * How fast to play, [behindMs] the live moment with [aheadMs] of it here already: 5% faster isn't heard, and catches up
     * what a wait or the start lost.
     */
    fun speed(nowMs: Long, behindMs: Long, aheadMs: Long, small: Boolean): Float {
        if (calmSince == 0L) calmSince = nowMs
        if (backMs > BACK_MS && nowMs - calmSince >= CALM_MS) {
            backMs = maxOf(backMs - STEP_MS / 2, BACK_MS)
            calmSince = nowMs
        }
        val near = if (small) backMs else OLD_NEAR_MS
        val far = if (small) backMs + SLACK_MS else OLD_FAR_MS
        val room = if (small) ROOM_MS else OLD_ROOM_MS
        hurrying = if (hurrying) behindMs > near && aheadMs > room / 2 else behindMs > far && aheadMs > room
        return if (hurrying) HURRY else 1f
    }

    /** It plays from elsewhere now. */
    fun jumped() { hurrying = false }

    companion object {
        const val BACK_MS = 1_200L
        const val HURRY = 1.05f
        private const val STEP_MS = 600L
        private const val MOST_MS = 4_200L
        private const val CALM_MS = 30_000L
        private const val SLACK_MS = 300L
        private const val ROOM_MS = 700L
        private const val OLD_FAR_MS = 5_000L
        private const val OLD_NEAR_MS = 3_500L
        private const val OLD_ROOM_MS = 2_500L
    }
}
