package com.chencohen.ptt.film

/** Where the comments, their two buttons and those who push are on a live film's screen (hen, 2026-12-24; Fable's numbers). */
class FilmTalkPlaces(
    val list: FilmBox, val hide: FilmBox, val write: FilmBox, val push: FilmBox, val small: List<FilmBox>, val more: FilmBox,
    /** The chat's Push at the row's end; null: it stands by itself. */
    val row: Boolean = false,
)

/** While something is written over a live film: the whole film small, the comments beside it or under it, and the box above the keyboard. */
class FilmWritePlaces(val film: FilmBox, val list: FilmBox, val box: FilmBox, val push: FilmBox, val small: List<FilmBox>) {
    companion object {
        /** [keyboard]: how much of the bottom it takes. [left], [top], [right]: what the phone keeps for its cutout and bar. */
        fun of(width: Float, height: Float, left: Float, top: Float, right: Float, keyboard: Float): FilmWritePlaces {
            val room = (height - keyboard).coerceAtLeast(MIN)
            return if (width > height) {
                val high = (room - 16).coerceIn(80f, 160f)
                val film = FilmBox(left + 12, 8f, high * 16 / 9, high)
                val x = film.right + 16
                val box = FilmBox(x, room - 50, width - right - 12 - x, 44f)
                val push = FilmBox(width - right - 66, 8f, 54f, 72f)
                FilmWritePlaces(film, FilmBox(x, 2f, push.x - 56 - x, box.y - 2), box, push, List(2) { FilmBox(push.x - 52, 48f * it, 48f, 48f) })
            } else {
                val high = (room - top - 202).coerceIn(120f, 296f)
                val film = FilmBox(12f, top + 8, high * 9 / 16, high)
                val box = FilmBox(12f, room - 50, width - 24, 44f)
                val push = FilmBox(width - 84, film.y, 72f, 96f)
                FilmWritePlaces(film, FilmBox(12f, film.bottom + 4, width - 24, box.y - 4 - film.bottom - 4), box, push, List(2) { FilmBox(push.x - 60, push.y + 48 * it, 48f, 48f) })
            }
        }

        private const val MIN = 140f
    }
}

/**
 * The same for who watches. [film]: where its picture lies. [bar]: how much of the bottom the controls take now, 0 while they
 * are hidden. Upright with black over and under the film, nothing covers it: the comments over it, the box and Push
 * under it. Else the comments are at the film's lower left and their buttons in the black beside it.
 */
fun watchPlaces(width: Float, height: Float, top: Float, bottom: Float, film: FilmBox, bar: Float): FilmTalkPlaces {
    val wide = width > height
    val clear = !wide && film.y - top >= 170 && height - bottom - film.bottom >= 220
    val beside = width - film.right
    val pushAt = when {
        wide && beside >= 64 -> FilmBox(film.right + (beside - 60) / 2, 10f, 60f, 80f)
        wide -> FilmBox(width - 84, top + 10, 72f, 96f)
        else -> FilmBox(width - 108, if (clear) maxOf(top + 54, film.y - 203) else top + 86, 96f, 128f)
    }
    val small = List(2) { if (wide) FilmBox(pushAt.centreX - 24, pushAt.bottom + 4 + 48 * it, 48f, 48f) else FilmBox(pushAt.x + 48 * it, pushAt.bottom + 4, 48f, 48f) }
    val more = if (wide) FilmBox(small[1].x, small[1].bottom, 48f, 18f) else FilmBox(pushAt.x, small[1].bottom, 96f, 18f)
    if (clear) {
        val low = film.y - 5
        val high = maxOf(top + 52, low - 164)
        val row = film.bottom + 50
        return FilmTalkPlaces(FilmBox(12f, high, width - 128, low - high), FilmBox(8f, row - 24, 48f, 48f), FilmBox(60f, row - 22, width - 60 - WATCH_PUSH, 44f), pushAt, small, more, row = true)
    }
    val x = if (wide && film.x >= 60) (film.x - 48) / 2 else 12f
    val lowest = minOf(height - maxOf(bottom, 16f), height - bar - 4)
    val hide = FilmBox(x, lowest - 48, 48f, 48f)
    val from = if (wide) maxOf(film.x + 12, x + 56) else 68f
    val high = maxOf(top + if (bar > 0) 64 else 8, lowest - 160)
    return FilmTalkPlaces(FilmBox(from, high, minOf(264f, width - 12 - from), (lowest - high).coerceAtLeast(40f)), hide, hide.copy(y = hide.y - 56), pushAt, small, more)
}

/** Push with its two halves, at the end of the row under the film. */
private const val WATCH_PUSH = 156f
