package com.chencohen.ptt.media.live

import com.chencohen.ptt.talk.live.LiveTalker

/**
 * Those who push over a live film (hen, 2026-12-24): one [large], up to two [small] beside it, and how many [more]. The large
 * one is the first with a picture and stays until they stop, so nobody's place changes because someone else began; a tap on
 * a small picture makes it the large one.
 */
class LivePushes {
    data class Cast(val large: LiveTalker?, val small: List<LiveTalker>, val more: Int)

    private var chosen: String? = null
    private var places = listOf<String>()

    fun choose(identity: String) {
        chosen = identity
    }

    fun of(talkers: List<LiveTalker>): Cast {
        val by = talkers.associateBy { it.identity }
        val was = chosen?.let { by[it] }
        // A voice keeps the large place only until someone's picture comes.
        val large = was?.takeIf { it.video } ?: talkers.firstOrNull { it.video } ?: was ?: talkers.firstOrNull()
        chosen = large?.identity
        val others = talkers.filter { it !== large }
        // Each stays in its place; one that is free goes to the next.
        val kept = places.filter { p -> others.any { it.identity == p } }
        places = kept + others.map { it.identity }.filter { it !in kept }
        return Cast(large, places.take(SMALL).mapNotNull { by[it] }, (places.size - SMALL).coerceAtLeast(0))
    }

    private companion object {
        const val SMALL = 2
    }
}
