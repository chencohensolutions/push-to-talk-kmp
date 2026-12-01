package com.chencohen.ptt.talk.live

/**
 * Where the floating bar stands along its edge (2026-12-01, hen: Silence left of Push, Hang up right of it, Push in the
 * middle): Push keeps one place on the screen and the bar grows around it, so Hang up coming or going never moves Push.
 * Pixels along the edge: left to right, or top to bottom on a side edge.
 */
object BarAnchor {
    /**
     * The bar's start with Push at [anchor] on the screen: [pushAt] is Push's centre from the bar's start and [length]
     * the bar's. Kept between [from] and [to] (Push gives way only then); a bar longer than that is centred.
     */
    fun start(anchor: Float, pushAt: Float, length: Float, from: Float, to: Float): Float =
        if (length >= to - from) (from + to - length) / 2 else (anchor - pushAt).coerceIn(from, to - length)
}
