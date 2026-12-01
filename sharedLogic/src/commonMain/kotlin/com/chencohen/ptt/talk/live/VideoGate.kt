package com.chencohen.ptt.talk.live

// When the camera's track may exist in the talk room (2026-12-01, hen: "the camera was on while I wasn't live"): only
// from the start of the slide up ([sliding], PushGesture's Warm) or while my video is live; a plain push, an idle chat
// and a Stop publish nothing and read nothing. The Android transport asks this at every step it takes.

/** What the room may do with the camera now: publish its track, read the camera into it, and send its pictures. */
data class VideoGate(val publish: Boolean, val capture: Boolean, val unmute: Boolean) {
    companion object {
        /** [sliding]: the finger slid up toward the video target; [live]: my video burst is on (or about to be). */
        fun of(sliding: Boolean, live: Boolean) = VideoGate(publish = sliding || live, capture = sliding || live, unmute = live)

        /** Nothing of the camera in the room. */
        val CLOSED = of(sliding = false, live = false)
    }
}

/** The watchdog's rule: the room's outgoing video grew while nothing has wanted it for a while. */
object VideoLeak {
    /** How long after the last moment the video was wanted it may still send (the tail of a stop). */
    const val GRACE_MS = 2_500L

    /** [grew]: the outbound picture counters grew since the last look; [lastWantedAt]: when [VideoGate] last allowed it. */
    fun leaked(grew: Boolean, now: Long, lastWantedAt: Long, wantedNow: Boolean): Boolean =
        grew && !wantedNow && now - lastWantedAt > GRACE_MS
}
