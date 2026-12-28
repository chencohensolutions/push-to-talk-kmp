package com.chencohen.ptt.film

import kotlin.math.abs

/**
 * A film of the sensor's whole 4:3, as the photos beside it are (hen, 2026-12-28: "when streaming video, is it possible to take the
 * video 4/3?"; docs/screens/series.md). Film live's films stay 16:9.
 */
object WholeFilm {
    /**
     * The sizes to ask the camera for, the best first, out of what it [offers] (width to height, as the sensor lies): the largest one about as wide as
     * a 4K film, then the smallest that is still about as tall, which is easier for the camera. [easy]: only that one. One with less than that would
     * be less sharp than a 16:9 film in 4K, which is filmed instead.
     */
    fun sizes(offers: List<Pair<Int, Int>>, easy: Boolean): List<Pair<Int, Int>> {
        val whole = offers.filter { (w, h) -> w in 2_880..4_096 && isWhole(w, h) }.sortedByDescending { (w, _) -> w }
        return listOfNotNull(whole.firstOrNull().takeIf { !easy }, whole.lastOrNull()).distinct()
    }

    fun isWhole(width: Int, height: Int) = abs(width * 3 - height * 4) <= 48

    /** How much of a picture a film shows, along its longer and its shorter side, 1 being all: the most of it, from its middle, in the film's own shape. */
    fun part(pictureWidth: Int, pictureHeight: Int, filmWidth: Int, filmHeight: Int): Pair<Float, Float> {
        fun ratio(a: Int, b: Int) = maxOf(a, b).toFloat() / minOf(a, b)
        val by = ratio(pictureWidth, pictureHeight) / ratio(filmWidth, filmHeight)
        return if (abs(by - 1) < 0.01f) 1f to 1f else if (by < 1) 1f to by else 1 / by to 1f
    }

    /** [bitrate], meant for a film of 1080p, for one of this size: as many bits to each of its pixels. */
    fun bitrate(bitrate: Int, width: Int, height: Int): Int = (bitrate.toLong() * width * height / (1_920 * 1_080)).toInt()
}
