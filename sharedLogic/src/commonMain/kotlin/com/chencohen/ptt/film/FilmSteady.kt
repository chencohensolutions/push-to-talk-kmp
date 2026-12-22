package com.chencohen.ptt.film

/**
 * What cancels the hand's shaking while filming (hen, 2026-12-22: "i want optical stabilizer also. add toggle button").
 * [OPTICAL]: the lens moves, and the picture isn't cropped. [DIGITAL]: the phone crops the picture and moves the crop,
 * in every picture the camera gives where it can: the original, the live film and the screen.
 */
enum class FilmSteady {
    OFF, OPTICAL, DIGITAL;

    /** What a tap on the button takes, of what this camera has ([all]); one it doesn't have counts as off. */
    fun next(all: List<FilmSteady>): FilmSteady = if (all.isEmpty()) OFF else all[(all.indexOf(within(all)) + 1) % all.size]

    /** This one where the camera has it, else off. */
    fun within(all: List<FilmSteady>): FilmSteady = if (this in all) this else OFF

    companion object {
        /** The camera's own: [optical], a lens of it moves; [digital], it crops. */
        fun of(optical: Boolean, digital: Boolean): List<FilmSteady> = entries.filter { it == OFF || it == OPTICAL && optical || it == DIGITAL && digital }
    }
}
