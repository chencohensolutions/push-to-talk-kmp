package com.chencohen.ptt.talk

/**
 * The one track a sink is on, moved from track to track. [add] and [remove] are WebRTC calls that wait for WebRTC's
 * own thread, which in turn waits while the audio thread is inside a sink: so they must never run under a lock the
 * sink's data callback takes (2026-12-01, hen's S25: the tap moved from one of a talker's tracks to another while
 * audio played, three threads waited on each other, the server connection's reader was one of them, and the app
 * received and sent nothing until it was force stopped). This holds its own lock only, which no data callback takes.
 */
internal class SinkSlot<T : Any>(private val add: (T) -> Unit, private val remove: (T) -> Unit) {
    private val wiring = Any()
    private var on: T? = null

    fun attach(track: T) = synchronized(wiring) {
        if (on === track) return@synchronized
        on?.let { old -> runCatching { remove(old) } }
        on = track
        runCatching { add(track) }
        Unit
    }

    /** Off the track it is on; with [only], just when it is on that one (another track's end leaves it). */
    fun detach(only: T? = null) = synchronized(wiring) {
        val track = on ?: return@synchronized
        if (only != null && only !== track) return@synchronized
        on = null
        runCatching { remove(track) }
        Unit
    }
}

/**
 * The track of a talker's audio publications to take their voice from: the one that isn't muted, else the newest
 * (a phone that published its microphone again leaves the old, silent publication beside it). [tracks] in the order
 * they were published, each with whether it is muted.
 */
internal fun <T> voiceTrack(tracks: List<Pair<T, Boolean>>): T? =
    (tracks.lastOrNull { !it.second } ?: tracks.lastOrNull())?.first
