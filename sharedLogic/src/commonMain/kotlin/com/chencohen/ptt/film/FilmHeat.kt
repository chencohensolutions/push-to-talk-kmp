package com.chencohen.ptt.film

import kotlin.math.roundToInt

/**
 * How warm the phone is while it films (hen, 2026-12-22: "while recording live stream i want to see the temperature
 * values"). [battery]: its temperature in degrees Celsius, the one an app may read. [limit]: how near the whole phone is
 * to the heat where Android slows it down hard, in percent of it. Null: this phone doesn't say. [level]: Android's own
 * word for it, 0 none, 1 light, 2 moderate, 3 severe and on.
 */
data class FilmHeat(val battery: Float?, val limit: Int?, val level: Int = 0) {
    /** Worth a warning: the phone may soon film or send worse, or stop. */
    val hot: Boolean get() = level >= 2 || (limit ?: 0) >= 90

    companion object {
        /** From Android's tenths of a degree (0 or less: not known) and its headroom (1 is the limit, NaN not known). */
        fun of(tenths: Int, headroom: Float, level: Int): FilmHeat = FilmHeat(
            battery = tenths.takeIf { it > 0 }?.let { it / 10f },
            limit = headroom.takeIf { it.isFinite() && it >= 0f }?.let { (it * 100).roundToInt() },
            level = level,
        )
    }
}
