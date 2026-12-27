package com.chencohen.ptt.film

/** The message written before a film, which goes with it as its own words (docs/screens/film.md, "A message with the film"). */
object FilmMessage {
    /** The most it can be, as a message's or a caption's. */
    const val MOST = 4_000

    /** What goes with the film; "" with none. */
    fun sent(words: String): String = words.trim().take(MOST)

    /** The box takes [next] over [now]: up to [MOST], and always less than there is. */
    fun takes(now: String, next: String): Boolean = next.length <= maxOf(MOST, now.length)

    /** The chat's box, with [there] in it, once [back] comes back from the camera or a film: nothing written is lost. */
    fun box(there: String, back: String): String = when {
        back.isBlank() -> there
        there.isBlank() -> back
        else -> there + "\n" + back
    }
}
