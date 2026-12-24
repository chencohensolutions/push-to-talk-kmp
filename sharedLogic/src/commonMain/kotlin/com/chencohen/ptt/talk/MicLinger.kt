package com.chencohen.ptt.talk

/**
 * The microphone stays open, muted, [LINGER_MS] after a push of mine, so the next one of a quick back and forth goes live
 * at once (2026-12-24, hen: "keep the microphone warm but muted for 10 seconds after push"). With Keep the microphone
 * ready on it stays open for as long as Push shows anyway. Times are of one clock that only goes forward, in milliseconds.
 */
class MicLinger {
    private var until = Long.MIN_VALUE

    /** A push of mine ended at [now]: the time starts over. */
    fun pushed(now: Long) {
        until = now + LINGER_MS
    }

    /** Over at once: the chat left, the app left, the setting turned off. */
    fun drop() {
        until = Long.MIN_VALUE
    }

    /**
     * Whether the microphone is held open at [now] with no push on: [keepReady], the setting; [allowed], whether it may
     * linger here (the app on screen, the phone not saving its battery).
     */
    fun holds(now: Long, keepReady: Boolean, allowed: Boolean): Boolean = keepReady || allowed && now < until

    companion object {
        const val LINGER_MS = 10_000L
    }
}
