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
         * The place under a touch at [px], [py] on a screen of [width] by [height] that the picture ([pictureWidth] by
         * [pictureHeight], any unit) fills, its sides or its top and bottom cut; null when the sizes aren't known yet.
         */
        fun touched(px: Float, py: Float, width: Float, height: Float, pictureWidth: Float, pictureHeight: Float): FilmSpot? {
            if (width <= 0 || height <= 0 || pictureWidth <= 0 || pictureHeight <= 0) return null
            val scale = maxOf(width / pictureWidth, height / pictureHeight)
            val wide = pictureWidth * scale
            val high = pictureHeight * scale
            return FilmSpot(((px + (wide - width) / 2) / wide).coerceIn(0f, 1f), ((py + (high - height) / 2) / high).coerceIn(0f, 1f))
        }
    }
}
