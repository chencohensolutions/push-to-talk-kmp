package com.chencohen.ptt.film

/** A piece of the camera's screen, in dp from the screen's top left. */
data class FilmBox(val x: Float, val y: Float, val width: Float, val height: Float) {
    val right get() = x + width
    val bottom get() = y + height
    val centreX get() = x + width / 2
    val centreY get() = y + height / 2
    fun holds(px: Float, py: Float) = px in x..right && py in y..bottom

    companion object {
        fun around(cx: Float, cy: Float, width: Float, height: Float = width) = FilmBox(cx - width / 2, cy - height / 2, width, height)
    }
}

/**
 * Where the message that goes with a film is before filming: its resting [box]; once [written], its bubble with the ✕ beside it;
 * and the line that tells it goes with the film, where there is room for one.
 */
class FilmMessagePlaces(val box: FilmBox, val written: FilmBox, val told: FilmBox?)

/**
 * Where everything on the camera's screen is (hen chose Fable's design A, 2026-12-22; its numbers are for 360 by 780 dp
 * with 32 above and 24 below). Held to the safe edges: [left], [top], [right], [bottom] are what the phone keeps for its
 * cutout and bars. Upright, everything a thumb does is at the bottom; sideways ([wide]) it is one column at the right.
 * [zooms] is how many zoom buttons there are. [message]: a message can go with the film ([FilmMessagePlaces]); upright the
 * thumb's rows stand 20 dp higher for its box, also while filming, so nothing moves as the film starts. [lift]: how much
 * higher still those rows stand upright, for the photo series' strip under them ([SeriesPlaces]).
 */
class FilmPlaces(val width: Float, val height: Float, left: Float, top: Float, right: Float, bottom: Float, val zooms: Int, val message: Boolean = false, lift: Float = 0f) {
    val wide = width > height
    private val start = left + if (wide) 16 else 12
    private val end = width - right
    private val low = height - bottom
    private val up = if (wide) 0f else lift + if (message) 20 else 0

    /**
     * Where the film's 16:9 picture lies: all of it, or ([whole] false) enlarged until it fills the screen, which cuts its
     * sides, or sideways its top and bottom. The film has all of it either way.
     */
    fun picture(whole: Boolean): FilmBox {
        val across = width / if (wide) 16 else 9
        val down = height / if (wide) 9 else 16
        val scale = if (whole) minOf(across, down) else maxOf(across, down)
        return FilmBox.around(width / 2, height / 2, scale * if (wide) 16 else 9, scale * if (wide) 9 else 16)
    }

    /** Filling the screen cuts enough of the picture to choose. */
    val cuts = picture(false).let { it.width - width > 4 || it.height - height > 4 }

    // Sideways the column needs 320 dp; it stands in the middle of the height there is.
    private val column = if (wide) (top + low) / 2 - 178 else 0f

    private val round: List<FilmBox> = List(6) {
        if (wide) FilmBox(end - 204, column + 279 - 50 * it, 48f, 48f)
        else FilmBox.around((start + end - 12) / 2 + (it - 2.5f) * 50, low - 184 - up, 48f)
    }

    /** Focus, Light, Colour, ISO and Shutter, by their place in that order; sideways from the bottom up. Close together (hen, 2026-12-22). */
    val hands = round.take(5)

    /** The stabilizer, after them (hen, 2026-12-22: "i like that the stabilizer button is down to the thumb"). */
    val steady = round.last()

    /** The zoom buttons, the widest view first. */
    val zoom: List<FilmBox> = List(zooms) {
        if (wide) FilmBox(end - 146, column + 222 - 44 * it, 44f, 44f)
        else FilmBox((start + end - 12) / 2 - (zooms * 48 - 4) / 2f + it * 48, low - 152 - up, 44f, 44f)
    }

    /** The front camera or the back one: at the zoom row's end, over Photo; sideways under the zoom's column. */
    val flip = if (wide) FilmBox(end - 146, column + 272, 44f, 44f) else FilmBox(end - 56, low - 152 - up, 44f, 44f)

    // Upright Mark and Photo stand in the middles of the outer thirds.
    private val third = (end - start - 36) / 3

    /** Stop, where the slide ends. */
    val stop = if (wide) FilmBox.around(end - 56, column + 172, 72f) else FilmBox.around((start + end - 12) / 2, low - 58, 72f)
    val photo = if (wide) FilmBox.around(end - 56, column + 62, 52f) else FilmBox.around(end - 12 - third / 2, low - 58, 52f)
    val mark = if (wide) FilmBox.around(end - 56, column + 274, 52f) else FilmBox.around(start + third / 2, low - 58, 52f)

    /** The slide that starts the film: along the bottom, or standing in Stop's column. */
    val slide = if (wide) FilmBox(end - 84, column + 48, 56f, 264f) else FilmBox((start + end - 12) / 2 - 132, low - 78, 264f, 56f)

    /** The ruler's band, the zoom dial's too: above the buttons, or standing beside them. */
    val ruler = if (wide) FilmBox(end - 312, column + 14, 96f, 328f) else FilmBox(start - 4, low - 320 - up, end - start - 4, 104f)

    /** The two strips' lower edge, and where the photo's ends (sideways it starts after the mark's). */
    val stripsBottom = if (wide) low - 16 else low - 216 - up

    /** The top rows: their ends, and their middles. */
    val rowStart = start
    val rowEnd = if (wide) end - 324 else end - 12
    val row1 = top + if (wide) 32 else 26
    val row2 = top + if (wide) 74 else 68
    val row3 = top + if (wide) 114 else 108

    /** What is said for a moment, under them. */
    val notices = row3 + 20

    /** The line that says how to start and that the original stays; over the message's box sideways, and upright the box has its place. */
    val hint = if (!wide) low - 101 else if (message) low - 106 else low - 44

    /** The message that goes with the film: at the lower left, where the comments' buttons are once it is live, or just over the slide and as wide. */
    val messages: FilmMessagePlaces = if (wide) {
        val across = minOf(300f, rowEnd - start - 44)
        FilmMessagePlaces(FilmBox(start, low - 60, across, 44f), FilmBox(start, low - 80, across + 44, 44f), FilmBox(start, low - 34, across + 44, 18f))
    } else {
        FilmBox(slide.x, low - 126, slide.width, 44f).let { FilmMessagePlaces(it, it, null) }
    }

    /** The panel of what is set before filming, and the live card: where each starts, and the lowest it may reach. */
    val panel = if (wide) FilmBox(rowEnd - 336, top + 56, 336f, low - 12 - top - 56) else FilmBox(start, top + 52, rowEnd - start, low - top - 64)
    val card = FilmBox(start, top + if (wide) 54 else 48, minOf(312f, rowEnd - start), low - 12 - top - if (wide) 54 else 48)

    /**
     * While the film is live: the comments, their two buttons and who pushes (hen, 2026-12-24), at the left where no thumb
     * films from. Upright three comments fit, sideways four.
     */
    val talk: FilmTalkPlaces = run {
        val hide = FilmBox(start, if (wide) low - 64 else low - 272 - up, 48f, 48f)
        val list = if (wide) FilmBox(start + 132, low - 172, minOf(276f, end - 324 - start - 132), 164f) else FilmBox(start, low - 408 - up, 276f, 132f)
        val push = if (wide) FilmBox(start, low - 168, 72f, 96f) else FilmBox(end - 84, row3 + 26, 72f, 96f)
        val small = List(2) { FilmBox(if (wide) push.right + 4 else push.x - 48, push.y + 48 * it, 48f, 48f) }
        FilmTalkPlaces(list, hide, hide.copy(x = hide.x + 56), push, small, if (wide) FilmBox(small[1].right - 22, small[1].bottom - 18, 26f, 18f) else FilmBox(small[0].x, push.bottom, 48f, 18f))
    }

    /** Whether a finger at [along] the slide's way (from the left, or from the top) is at the screen's edge: 1 where more is, -1 where less is. */
    fun atEdge(along: Float): Int {
        val far = if (wide) height else width
        val low = along < HandSlide.EDGE
        val high = along > far - HandSlide.EDGE
        return if (wide) (if (low) 1 else if (high) -1 else 0) else if (high) 1 else if (low) -1 else 0
    }

    companion object {
        /** The grid's lines, as shares of the film's picture: the golden ratio (hen, 2026-12-22), a little nearer the middle than thirds. */
        val GOLDEN = listOf(0.381966f, 0.618034f)
    }
}
