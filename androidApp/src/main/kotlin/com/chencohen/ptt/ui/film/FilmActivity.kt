package com.chencohen.ptt.ui.film

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import com.chencohen.ptt.FloatingWindows
import com.chencohen.ptt.TalkApp
import com.chencohen.ptt.filmPhoto
import com.chencohen.ptt.filmSaved
import com.chencohen.ptt.liveFilms
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Film live (docs/screens/film.md): Talk's camera, opened from a chat's + for that chat. What is filmed is seen there while it
 * is filmed, and the original stays in this phone's gallery. Photos taken meanwhile join the film's message.
 */
class FilmActivity : ChatCameraActivity() {
    override fun camera(): Filmer {
        val app = applicationContext
        val chat = chat
        return Filmer(app, FilmFor(liveFilms(app), chat, name, { film, original -> filmSaved(app, film, original.toString()) }) { photo, film ->
            // Nothing is streamed: it is in the gallery, like the film.
            if (film != null) filmPhoto(app, chat, film.messageId, photo.toString())
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // What was in the chat's box goes on here, as the message that goes with the film.
        filmer.caption((savedInstanceState ?: intent.extras)?.getString(CAPTION).orEmpty())
        // Who pushes in this chat and what is written on the film are on the camera's screen: nowhere else meanwhile.
        lifecycleScope.launch {
            filmer.state.map { if (it.filming) it.film else "" }.distinctUntilChanged().collect { film ->
                if (film.isEmpty()) OnFilm.over() else OnFilm.shows(chat, film)
                (application as? TalkApp)?.let(FloatingWindows::refloat)
            }
        }
    }

    override fun onDestroy() {
        OnFilm.over()
        giveBack()
        super.onDestroy()
    }

    // Before the chat is seen again.
    override fun onPause() {
        super.onPause()
        giveBack()
    }

    /** Left for good: words that no film took go back into the chat's box. */
    private fun giveBack() {
        if (!isFinishing) return
        OnFilm.leave(chat, filmer.state.value.caption)
        filmer.caption("")
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(CAPTION, filmer.state.value.caption)
    }

    companion object {
        /** [name]: [chat]'s, as its screen shows it. [words]: what was in its box, which the camera has from now on. */
        fun open(context: Context, chat: String, name: String, words: String) =
            context.startActivity(Intent(context, FilmActivity::class.java).putExtra(CHAT, chat).putExtra(NAME, name).putExtra(CAPTION, words))
    }
}
