package com.chencohen.ptt.filmtest

import com.chencohen.ptt.ui.film.FilmCameraActivity
import com.chencohen.ptt.ui.film.Filmer

/**
 * "Talk camera test" (debug builds only; docs/screens/film-test.md): Talk's camera with nothing sent. Both films go to the
 * gallery, and it can show its numbers. Its photos are Ultra HDR where the camera gives them beside the films.
 */
class FilmTestActivity : FilmCameraActivity() {
    override fun camera() = Filmer(applicationContext, to = null, hdrPhotos = true)
}
