package com.chencohen.ptt.film

/**
 * Where everything on the photo series' camera is (hen chose Fable's design A, 2026-12-28; docs/screens/series.md). What sets the
 * camera is [base]'s, Film live's own places, standing higher upright; under it the strip of photos, and the thumb's row: the
 * message, the shutter in the middle, the button that streams while it is held, and Done. Sideways that row is the column at
 * the right, and the strip lies along the bottom.
 */
class SeriesPlaces(val width: Float, val height: Float, left: Float, top: Float, right: Float, bottom: Float, zooms: Int) {
    val base = FilmPlaces(width, height, left, top, right, bottom, zooms, lift = LIFT)
    val wide = base.wide
    private val low = height - bottom
    private val top = top
    private val left = left
    private val end = width - right

    // Upright the middle of the row, sideways of the column.
    private val across = if (wide) end - 56 else (base.rowStart + base.rowEnd) / 2
    private val along = if (wide) (top + low) / 2 else low - 78

    /** [by]: towards Done, from the shutter. */
    private fun thumb(by: Float, size: Float) = if (wide) FilmBox.around(across, along - by, size) else FilmBox.around(across + by, along, size)

    val shutter = thumb(0f, 72f)

    /** Held, it streams a film (hen, 2026-12-28: "while holding it will stream a film until i releases"). */
    val hold = thumb(80f, 58f)
    val done = thumb(140f, 48f)
    val message = thumb(-80f, 48f)

    /** The photos, the newest at the end. */
    val strip = if (wide) FilmBox(base.rowStart, low - 64, end - 220 - base.rowStart, 52f) else FilmBox(base.rowStart, low - 181, base.rowEnd - base.rowStart, 52f)

    /** The line over them: how many went, and how many there are. */
    val counts = FilmBox(strip.x, strip.y - 20, strip.width, 18f)

    /** How many photos the strip shows; one place less when it has to say how many more there are. */
    fun fits(photos: Int): Int {
        val room = ((strip.width + GAP) / (THUMB + GAP)).toInt()
        return if (photos <= room) photos else room - 1
    }

    /**
     * The camera's picture, all of it: [tall], the sensor's whole 4:3 as a photo keeps it, else the film's 16:9. Upright it lies under
     * the top row where the strip leaves it room.
     */
    fun picture(tall: Boolean): FilmBox {
        val ratio = if (tall) 4f / 3 else 16f / 9
        if (wide) {
            val room = end - 212 - left
            val high = minOf(height, room / ratio)
            return FilmBox.around(left + room / 2, height / 2, high * ratio, high)
        }
        val high = minOf(width * ratio, height)
        val y = if (top + 44 + high <= low - 200) top + 44 else (height - high) / 2
        return FilmBox((width - high / ratio) / 2, y, high / ratio, high)
    }

    /** What of the [tall] picture isn't in a film: a piece at each side of it, or above and under it sideways. */
    fun outside(tall: Boolean): List<FilmBox> {
        if (!tall) return emptyList()
        val p = picture(true)
        return if (wide) (p.height / 8).let { listOf(p.copy(height = it), p.copy(y = p.bottom - it, height = it)) } else (p.width / 8).let { listOf(p.copy(width = it), p.copy(x = p.right - it, width = it)) }
    }

    /**
     * While a film streams: its comments, the button that hides them and who pushes, where Film live has them; sideways higher,
     * over the strip, and upright the comments begin under who pushes, as all stands higher here. Nothing is written here, as a
     * finger holds the film's button.
     */
    val talk: FilmTalkPlaces = base.talk.let { t ->
        if (!wide) {
            val y = maxOf(t.list.y, t.push.bottom + 4)
            return@let FilmTalkPlaces(t.list.copy(y = y, height = t.list.bottom - y), t.hide, t.write, t.push, t.small, t.more)
        }
        val y = counts.y - 4 - t.push.height
        val push = t.push.copy(y = y)
        val small = List(2) { FilmBox(push.right + 4, y + 48 * it, 48f, 48f) }
        FilmTalkPlaces(t.list.copy(y = counts.y - 4 - 132, height = 132f), t.hide.copy(y = y - 52), t.write.copy(y = y - 52), push, small, FilmBox(small[1].right - 22, small[1].bottom - 18, 26f, 18f))
    }

    companion object {
        const val THUMB = 52f
        const val GAP = 6f
        private const val LIFT = 110f

        /** How long the film's button is held before it streams, so a tap doesn't; and the shortest film it makes. */
        const val HOLD_MS = 200L
        const val SHORTEST_MS = 1_000L
    }
}
