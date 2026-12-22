package com.chencohen.ptt.media.live

/**
 * Which of the places that show one film has its moving picture. A film can stand twice in a chat, in its own bubble and
 * over the latest part of its thread, and there is one player: the picture went to whichever was drawn last, often one off
 * the screen, and the one looked at stood still with the sound going on (2026-12-22, hen: "the video freezes i can hear
 * audio").
 */
object FilmSeats {
    /**
     * The place that has it, among [seen] (how much of each is on the screen): the one that [has] it, or was tapped, keeps
     * it until another shows over twice as much, so it doesn't go back and forth in a scroll. None on the screen: no change.
     */
    fun <T : Any> pick(seen: Map<T, Float>, has: T?): T? {
        val best = seen.maxByOrNull { it.value } ?: return null
        val now = has?.let { seen[it] } ?: return best.key.takeIf { best.value > 0f }
        return if (best.value > now * 2) best.key else has
    }
}
