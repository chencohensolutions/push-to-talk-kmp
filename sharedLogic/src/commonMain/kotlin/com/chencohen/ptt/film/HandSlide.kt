package com.chencohen.ptt.film

import kotlin.math.abs

/**
 * Pressing one of the camera's buttons and sliding on with the same finger (2026-12-22, hen: "it is difficult to tap a
 * button and then go with the finger to the slider"). [at] is where on its scale the value is, 0 to 1, beginning where
 * it was. All lengths are in dp: along the slide, right or up is more; across it, toward the slider is more.
 * [pulls]: what pulling the finger toward the slider can do, in the order it comes.
 */
class HandSlide(at: Float, private val pulls: List<Pull> = emptyList()) {
    /** Lifting there gives the value back to the camera, or locks it as it is. */
    enum class Pull { Auto, Lock }

    var at = at.coerceIn(0f, 1f)
        private set

    /** It is a slide, not a tap any more. */
    var sliding = false
        private set
    var pull: Pull? = null
        private set
    private var last = 0f

    /** The finger is [along] and [across] from where it went down. */
    fun moved(along: Float, across: Float) {
        if (!sliding) {
            val far = abs(along) >= START
            if (!far && (pulls.isEmpty() || across < PULL)) return
            sliding = true
            // Counted from here, so the value doesn't jump.
            last = along
        }
        // Letting go of a pull takes a little more than starting it, so the finger doesn't flicker between two.
        val pulled = pulls.indices.lastOrNull { across >= PULL + it * NEXT - if (it <= pulls.indexOf(pull)) SLACK else 0f }
        pull = pulled?.let(pulls::get)
        if (pull == null) at = (at + (along - last) / LENGTH).coerceIn(0f, 1f)
        last = along
    }

    /** The finger rests at the screen's edge, where it can't go on: the value does. [way]: 1 for more, -1 for less. */
    fun rested(way: Int, seconds: Float) {
        if (sliding && pull == null) at = (at + way * seconds * EDGE_SPEED).coerceIn(0f, 1f)
    }

    companion object {
        /** So much of the finger's way is the whole scale. */
        const val LENGTH = 160f
        /** Less than this is a tap, however long. */
        const val START = 8f
        /** The slider shows after this long a press, before the finger moves. */
        const val SHOW_MS = 120L
        const val PULL = 56f
        const val NEXT = 48f
        const val SLACK = 16f
        /** The slider stays this long after the finger lifts. */
        const val LINGER_MS = 300L
        /** This near the screen's edge counts as at it; there the value goes this much of its scale a second. */
        const val EDGE = 16f
        const val EDGE_SPEED = 0.25f
    }
}
