package com.chencohen.ptt.media

/**
 * Which video in a chat plays by itself, in silence (2026-12-23, hen: "videos will auto play with silent when scrolling in
 * to and stop when scrolling out of the video"): one at a time, of those with most of themselves on the screen, whatever
 * kind they are. It keeps its turn while it is there; played to its end, the next one there has it. One that is played
 * with its sound silences the turns until it is over, and one paused by hand keeps them all still while it is looked at.
 * Off the screen all that is forgotten: back on it, a video plays again.
 */
class VideoTurns {
    enum class Is {
        /** Nothing was asked of it. */
        FREE,

        /** Someone plays it with its sound. */
        ASKED,

        /** Paused by hand. */
        HELD,

        /** Played to its end. */
        DONE,
    }

    private class Seat(var share: Float = 0f, var top: Float = 0f, var now: Is = Is.FREE)

    private val seats = LinkedHashMap<Any, Seat>()

    /** The one whose turn it is; null: none plays by itself. */
    var current: Any? = null
        private set

    /** The chat is what is looked at: not something over it, nor another app. */
    var active = true
        set(value) {
            field = value
            choose()
        }

    /** [share] (0 to 1) of [seat]'s video is on the screen, its top at [top]. */
    fun seen(seat: Any, share: Float, top: Float) {
        val s = seats.getOrPut(seat) { Seat() }
        s.share = share
        s.top = top
        if (share < GONE && (s.now == Is.HELD || s.now == Is.DONE)) s.now = Is.FREE
        choose()
    }

    /** What became of [seat]'s video. */
    fun says(seat: Any, now: Is) {
        val s = seats.getOrPut(seat) { Seat() }
        val was = s.now
        if (was == now) return
        s.now = now
        // Its sound turned off while it plays: it goes on, in silence.
        if (was == Is.ASKED && now == Is.FREE && s.share >= SEEN) current = seat
        choose()
    }

    fun gone(seat: Any) {
        seats.remove(seat)
        choose()
    }

    private fun choose() {
        current = when {
            !active || seats.values.any { it.now == Is.ASKED || it.now == Is.HELD && it.share >= SEEN } -> null
            else -> current?.takeIf { seats[it]?.let(::may) == true }
                // The most of it seen; of those all seen, the upper one.
                ?: seats.entries.filter { may(it.value) }.minWithOrNull(compareBy({ -(it.value.share * 10).toInt() }, { it.value.top }))?.key
        }
    }

    private fun may(seat: Seat) = seat.now == Is.FREE && seat.share >= SEEN

    companion object {
        /** This much of a video on the screen, and it plays. */
        const val SEEN = 0.6f

        /** Less than this, and it was scrolled away. */
        const val GONE = 0.2f

        /** How much of a video from [top] to [bottom] is seen between [from] and [to]; one taller than that counts by what fits. */
        fun share(top: Float, bottom: Float, from: Float, to: Float): Float {
            val most = minOf(bottom - top, to - from)
            return if (most <= 0f) 0f else ((minOf(bottom, to) - maxOf(top, from)) / most).coerceIn(0f, 1f)
        }
    }
}
