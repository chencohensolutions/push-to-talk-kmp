package com.chencohen.ptt.location

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Where someone who shares live is between two places of theirs (2026-12-31, hen: "i want to feel that its live"): on along the
 * last heading at the last speed. The phone that shares knows this rule too, and sends a new place when it leads away
 * from where it really is ([differs]), so both change together.
 */
object Glide {
    /** From here on (m/s) they are going somewhere; slower is a fix that wanders. */
    const val GOING = 0.5f

    /**
     * Not followed for longer than this after a place: the phone that shares may be gone, which nothing says in time. While it is
     * there and I go on, the next place comes a little before that ([AGAIN_MS]), so the face never waits.
     */
    const val MOST_MS = 20_000L
    const val AGAIN_MS = 17_000L

    /** This far from where they are thought to be, a new place goes; further when mine isn't that exact. */
    const val OFF_M = 10.0

    // Beginning to go and stopping are told at once. Apart, so that one who is just at [GOING] doesn't tell each time.
    private const val STARTS = 0.8f
    private const val STOPS = 0.3f

    /** A turn this sharp is told before it leads [OFF_M] away. */
    private const val TURN = 45.0

    private const val DEGREE_M = 111_195.0

    /** Whether [place] says which way they go on. */
    fun goes(place: Place): Boolean = (place.speed ?: 0f) >= GOING && place.heading != null && place.accuracy <= LocationRules.VAGUE_M

    /** Where who was at [place] is thought to be at [now]: never further than their speed takes them in [MOST_MS]. */
    fun at(place: Place, now: Long): Place {
        val ms = (now - place.at).coerceIn(0, MOST_MS)
        if (ms == 0L || !goes(place)) return place
        val metres = place.speed!! * ms / 1000.0
        val way = place.heading!! * PI / 180
        val narrow = cos(place.latitude * PI / 180).coerceAtLeast(0.01)
        return place.copy(latitude = place.latitude + metres * cos(way) / DEGREE_M, longitude = place.longitude + metres * sin(way) / (DEGREE_M * narrow))
    }

    /** Someone else's live [share] as it is drawn at [now]. What the screens say in numbers stays with its real place. */
    fun of(share: LiveShare, now: Long): Place = if (share.mine || share.until <= now) share.place else at(share.place, now)

    /** Whether I, at [here], am not where who has [told] of me thinks: I began to go, stopped, turned, am elsewhere, or their guess is about to run out. */
    fun differs(told: Place, here: Place): Boolean {
        val going = goes(told)
        val speed = here.speed
        if (going && speed != null && speed < STOPS) return true
        if (going && here.at - told.at >= AGAIN_MS) return true
        if (goes(here) && speed!! >= STARTS) {
            if (!going) return true
            val turn = abs(Geo.turn((here.heading!! - told.heading!!).toDouble()))
            if (minOf(turn, 360 - turn) >= TURN) return true
        }
        return Geo.metres(at(told, here.at), here) > maxOf(OFF_M, here.accuracy.toDouble())
    }
}

/**
 * Whether this phone stands still, from the places it reads: 30 s within how exact they are, and none that says it goes.
 * Then its place is read once a minute ([LocationSharing]), until the phone's motion sensor or a place says otherwise.
 */
internal class Stillness {
    private var from: Place? = null
    private var last = 0L

    var still = false
        private set

    /** Another [place]; [slow]: they come once a minute now, and at low power. */
    fun take(place: Place, slow: Boolean) {
        val a = from
        val apart = place.at - last
        last = place.at
        if (a == null || (!slow && apart > LOST_MS) || moved(a, place, slow)) {
            from = place
            still = false
        } else if (place.at - a.at >= STILL_MS) still = true
    }

    /** The phone moves: looked at from the start. */
    fun moves() {
        from = null
        still = false
    }

    private fun moved(from: Place, to: Place, slow: Boolean): Boolean {
        if ((to.speed ?: 0f) >= maxOf(Glide.GOING, to.speedAccuracy ?: 0f)) return true
        val exact = maxOf(from.accuracy, to.accuracy).toDouble().coerceIn(LEAST_M, MOST_M)
        // One read at low power is often vague: it says I moved only when it can't be the same place.
        return Geo.metres(from, to) > if (slow) maxOf(exact, to.accuracy.toDouble()) else exact
    }

    companion object {
        const val STILL_MS = 30_000L

        /** With no place for this long there is no telling. */
        private const val LOST_MS = 10_000L
        private const val LEAST_M = 10.0

        /** However vague the places are, one who went this far isn't still. */
        private const val MOST_M = 30.0
    }
}
