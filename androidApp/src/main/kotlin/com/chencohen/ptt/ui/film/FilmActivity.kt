package com.chencohen.ptt.ui.film

import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.chencohen.ptt.filmCamera
import com.chencohen.ptt.filmSaved
import com.chencohen.ptt.liveFilms

/**
 * Film live (docs/screens/film.md): Talk's camera, opened from a chat's + for that chat. What is filmed is seen there while it
 * is filmed, and the original stays in this phone's gallery.
 */
class FilmActivity : FilmCameraActivity() {
    override fun camera(): Filmer {
        val app = applicationContext
        val chat = intent.getStringExtra(CHAT).orEmpty()
        return Filmer(app, FilmFor(liveFilms(app), chat, intent.getStringExtra(NAME).orEmpty()) { film, original -> filmSaved(app, film, original.toString()) })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getStringExtra(CHAT).isNullOrEmpty()) finish()
    }

    // The app's own screen is in the back meanwhile, and the messages have to go.
    override fun onStart() {
        super.onStart()
        filmCamera(applicationContext, true)
    }

    override fun onStop() {
        super.onStop()
        filmCamera(applicationContext, false)
    }

    companion object {
        private const val CHAT = "chat"
        private const val NAME = "name"

        /** [name]: [chat]'s, as its screen shows it. */
        fun open(context: Context, chat: String, name: String) =
            context.startActivity(Intent(context, FilmActivity::class.java).putExtra(CHAT, chat).putExtra(NAME, name))
    }
}
