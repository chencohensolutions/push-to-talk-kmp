package com.chencohen.ptt.film

/** A place touched on the camera's picture as it is seen, upright: [x] and [y] from 0 to 1 from its top left. */
data class FilmSpot(val x: Float, val y: Float) {
    /**
     * The same place on the camera's sensor, which lies as it was built in: [turn] is how far, clockwise, its picture is
     * turned to be seen upright (0, 90, 180, 270).
     */
    fun onSensor(turn: Int): FilmSpot = when (((turn % 360) + 360) % 360) {
        90 -> FilmSpot(y, 1 - x)
        180 -> FilmSpot(1 - x, 1 - y)
        270 -> FilmSpot(1 - y, x)
        else -> this
    }

    companion object {
        /**
         * The place under a touch at [px], [py] on a screen that shows the picture in [picture] (the same unit), which may
         * be larger than the screen; null beside the picture, and when the sizes aren't known yet.
         */
        fun touched(px: Float, py: Float, picture: FilmBox): FilmSpot? =
            if (picture.width <= 0 || picture.height <= 0 || !picture.holds(px, py)) null else FilmSpot((px - picture.x) / picture.width, (py - picture.y) / picture.height)
    }
}
