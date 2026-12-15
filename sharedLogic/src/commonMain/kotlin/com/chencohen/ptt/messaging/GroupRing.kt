package com.chencohen.ptt.messaging

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A group's picture made of its members' faces when the owner picked no photo (2026-12-15, hen: "image for group chat
 * that includes all faces surrounding the circle while their top of the face is in direction to the center of the
 * circle"; then "don't add shoulder, use only the faces the app uses" and "b overlap"; mocks in the project's
 * group-ring-faces/). Each member's whole face picture (the square, clear round the person) lies with its bottom edge
 * just past the group's circle and turned so the top of the head points at the centre: the owner at the bottom,
 * upright, the others clockwise. Only the big circle cuts, so it takes whatever neck or shoulders a picture has; the
 * pictures overlap where they meet, the owner drawn last, in front. Every phone draws it from the faces it holds;
 * nothing is sent.
 */
object GroupRing {
    /** At or above this size (dp) the ring has 8 places and "+N"; under it 6 places and no number. */
    const val BIG_DP = 64

    /** Where the bottom edge of a picture lies, as a fraction of the circle's radius from the centre. */
    const val EDGE = 1.02f

    /** One member's place. Lengths are fractions of the circle's radius, from its centre; y grows downwards. */
    data class Place(
        val user: String,
        /** The picture square's centre. */
        val x: Float,
        val y: Float,
        /** The square's side. */
        val side: Float,
        /** Degrees clockwise the upright picture is turned (0 for the owner at the bottom). */
        val rotation: Float,
    )

    data class Layout(
        /** In drawing order: the member opposite the owner first, the owner last. */
        val places: List<Place>,
        /** Members left out; shown as "+N" in the centre only at [BIG_DP] and above. */
        val more: Int,
        val showMore: Boolean,
    )

    /** The members in ring order: the owner first, then the others as the group lists them, me included. */
    fun people(group: Group): List<String> {
        val readers = group.readers.map { it.user }
        return if (group.owner in readers) listOf(group.owner) + readers.filter { it != group.owner } else readers
    }

    fun places(sizeDp: Float): Int = if (sizeDp >= BIG_DP) 8 else 6

    /** The square's side for [n] places: as big as fits beside its neighbours with only a little overlap. */
    fun side(n: Int): Float = when {
        n <= 4 -> 0.99f
        n <= 6 -> 0.88f
        else -> 0.78f
    }

    fun layout(people: List<String>, sizeDp: Float): Layout {
        val n = minOf(people.size, places(sizeDp))
        val shown = people.take(n)
        val side = side(n)
        val reach = EDGE - side / 2
        val places = shown.mapIndexed { i, user ->
            val turn = i * 360f / n
            val angle = (90f + turn) * PI.toFloat() / 180f
            Place(user, reach * cos(angle), reach * sin(angle), side, turn)
        }
        // Furthest from the owner first, so the nearer ones lie over them and the owner over both neighbours.
        val ordered = places.withIndex().sortedByDescending { (i, _) -> minOf(i, n - i) }.map { it.value }
        val more = people.size - n
        return Layout(ordered, more, more > 0 && sizeDp >= BIG_DP)
    }
}
