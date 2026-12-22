package com.chencohen.ptt.film

/**
 * How far, clockwise, a camera's picture is turned to be seen upright (0, 90, 180, 270). [sensor] is how the camera lies in
 * the phone. The front camera looks the other way, so the phone's own turn counts for it the other way round.
 */
object FilmTurn {
    /** [screen]: how the screen is turned from the phone's upright (Android's display rotation, in degrees). */
    fun film(sensor: Int, screen: Int, front: Boolean): Int = whole(if (front) sensor + screen else sensor - screen)

    /** [held]: how the phone is held, in degrees clockwise from upright. */
    fun photo(sensor: Int, held: Int, front: Boolean): Int = whole(if (front) sensor - held else sensor + held)

    private fun whole(turn: Int) = (turn % 360 + 360) % 360
}
