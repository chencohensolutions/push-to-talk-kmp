package com.chencohen.ptt.ui.film

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.chencohen.ptt.film.FilmMessage
import com.chencohen.ptt.messaging.TextMessage

/**
 * What the camera's own screen shows while it films live (hen, 2026-12-24: "i want to view it on the screen, not as a
 * notification"): who pushes in [chat], and the comments on the film with message [film]. The floating window and the
 * notifications leave those to it; everything else of the chat, and every other chat, comes as always.
 */
internal object OnFilm {
    @Volatile var chat: String? = null
        private set

    @Volatile private var film = ""

    fun shows(chat: String, film: String) {
        this.film = film
        this.chat = chat.takeIf { film.isNotEmpty() }
    }

    fun over() {
        chat = null
        film = ""
    }

    /** [message] of [chat] is a comment the camera shows. */
    fun shows(chat: String, message: TextMessage): Boolean = chat == this.chat && message.replyTo?.id == film

    /** The chat whose live film is watched on the whole screen: who pushes there is drawn over the film, and not at the top of the app too. */
    var watched by mutableStateOf<String?>(null)

    /**
     * What was being written over a film as it ended or was left, and the camera's message that no film took, by chat: the chat's own
     * box goes on with it.
     */
    val left = mutableStateMapOf<String, String>()

    fun leave(chat: String, words: String) {
        if (words.isNotBlank()) left[chat] = FilmMessage.box(left[chat].orEmpty(), words)
    }
}
