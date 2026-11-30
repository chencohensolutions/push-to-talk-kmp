package com.chencohen.ptt.talk

/**
 * When a published microphone track is made quiet. The engine starts its recorder some time after the publish (150 ms
 * to well over it, measured), and the quiet edges only stop a recorder that already runs. So the edges run on the
 * track's first audio buffer after the publish while no press is on, once per publish ([onBuffer]); the fixed timer is
 * the fallback ([timerDue]), and the watchdog stays the backstop.
 */
@OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)
class QuietOnFirstBuffer {
    /** [IDLE], [ARMED] (published, no buffer yet) or [FIRED] (this publish was made quiet by its first buffer). */
    private val state = kotlin.concurrent.atomics.AtomicInt(IDLE)

    /** A track was published: the next buffer is its recorder's first. */
    fun arm() = state.store(ARMED)

    /** The track is gone. */
    fun disarm() = state.store(IDLE)

    /** A buffer from the track's recorder arrived: true once per publish, when no press is on. */
    fun onBuffer(talking: Boolean): Boolean = !talking && state.compareAndSet(ARMED, FIRED)

    /** The fallback timer ran out: true unless the first buffer already made the track quiet. */
    fun timerDue(): Boolean = state.load() != FIRED

    private companion object {
        const val IDLE = 0
        const val ARMED = 1
        const val FIRED = 2
    }
}
