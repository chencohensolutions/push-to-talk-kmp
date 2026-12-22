package com.chencohen.ptt.film

/**
 * What cancels the hand's shaking while filming (hen, 2026-12-22: "i want optical stabilizer also. add toggle button").
 * [OPTICAL]: the lens moves, and the picture isn't cropped. [DIGITAL]: the phone crops the picture and moves the crop,
 * in every picture the camera gives where it can: the original, the live film and the screen.
 */
enum class FilmSteady {
    OFF, OPTICAL, DIGITAL;

    /**
     * What a tap on the button takes, of what this camera has ([all]): off, or the kind that was on last ([kind]). Never
     * from one kind to the other: the digital one stops the film for a moment (hen, 2026-12-22: "toggle between optical
     * stabilizer and off").
     */
    fun turned(kind: FilmSteady, all: List<FilmSteady>): FilmSteady = if (within(all) != OFF) OFF else kind.within(all)

    /** This one where the camera has it, else the other kind, so a film isn't left unsteadied by the camera's lack of one. */
    fun within(all: List<FilmSteady>): FilmSteady = when {
        this in all -> this
        this == OPTICAL && DIGITAL in all -> DIGITAL
        this == DIGITAL && OPTICAL in all -> OPTICAL
        else -> OFF
    }

    companion object {
        /** The camera's own: [optical], a lens of it moves; [digital], it crops. */
        fun of(optical: Boolean, digital: Boolean): List<FilmSteady> = entries.filter { it == OFF || it == OPTICAL && optical || it == DIGITAL && digital }
    }
}
