package com.chencohen.ptt.ui.film

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.chencohen.ptt.film.FilmBox
import com.chencohen.ptt.film.SeriesPlaces
import com.chencohen.ptt.filmSaved
import com.chencohen.ptt.liveFilms
import com.chencohen.ptt.media.SeriesView
import com.chencohen.ptt.messagingState
import com.chencohen.ptt.photoSeries
import com.chencohen.ptt.relay.SocketState
import com.chencohen.ptt.seriesLeave
import com.chencohen.ptt.seriesOpen
import com.chencohen.ptt.seriesPhoto
import com.chencohen.ptt.seriesTakeBack
import com.chencohen.ptt.seriesWords
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The photo series (docs/screens/series.md): Talk's camera, opened from a chat's + or from Add photos on the message. Each photo
 * goes to the chat as it is taken, all of them in one message; a film streamed from here joins them.
 */
class SeriesActivity : ChatCameraActivity() {
    /** What goes with the photos, as it was last written here. */
    private var words by mutableStateOf("")

    /** It was in front already: from now on it goes on with the same series. */
    private var opened = false
    private var turning: Job? = null

    override fun camera(): Filmer {
        val app = applicationContext
        val chat = chat
        return Filmer(app, FilmFor(liveFilms(app), chat, name, { film, original -> filmSaved(app, film, original.toString()) }) { photo, _ -> seriesPhoto(app, chat, photo.toString(), words) }, series = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        opened = savedInstanceState != null
        words = (savedInstanceState ?: intent.extras)?.getString(CAPTION).orEmpty()
    }

    override fun onStart() {
        super.onStart()
        seriesOpen(applicationContext, chat, adds = opened || intent.getBooleanExtra(ADDS, false), words)
        opened = true
    }

    override fun onStop() {
        super.onStop()
        seriesLeave(applicationContext, chat)
    }

    // Before the chat is seen again: words that no photo took go back into its box.
    override fun onPause() {
        super.onPause()
        if (!isFinishing || filmer.state.value.coming > 0) return
        if (photoSeries(applicationContext).value[chat]?.photos.isNullOrEmpty()) {
            OnFilm.leave(chat, words)
            words = ""
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(CAPTION, words)
    }

    @Composable
    override fun Screen(state: FilmState, edges: FilmEdges, light: suspend (FilmBox) -> Float?, picture: @Composable (Modifier) -> Unit) {
        val context = applicationContext
        val views = remember { photoSeries(context).map { it[chat] ?: SeriesView() }.distinctUntilChanged() }
        val view by views.collectAsStateWithLifecycle(SeriesView())
        val on = remember { messagingState(context).map { it.socket is SocketState.Live || it.socket is SocketState.Syncing }.distinctUntilChanged() }
        val online by on.collectAsStateWithLifecycle(true)
        // Add photos goes on with the words its message has.
        val written = view.words.ifEmpty { if (view.open) "" else words }
        SeriesScreen(
            state, filmer, view, online, written, edges,
            write = { words = it; seriesWords(context, chat, it) },
            takeBack = { seriesTakeBack(context, chat, it) },
            hold = ::hold, close = ::finish, light = light, picture = picture,
        )
    }

    /** The film's button is held ([on]) or let go. The screen keeps its turn until the film has ended. */
    private fun hold(on: Boolean) {
        turning?.cancel()
        if (on) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
            readTurn()
            filmer.film()
            return
        }
        filmer.letGoFilm()
        turning = lifecycleScope.launch {
            // It ends at its shortest, or never began.
            delay(SeriesPlaces.SHORTEST_MS + 300)
            while (filmer.state.value.let { it.starting || it.filming || it.ending }) delay(200)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
    }

    companion object {
        private const val ADDS = "adds"

        /** [words]: what was in [chat]'s box, which the camera has from now on. [adds]: for more photos in the message that can still grow. */
        fun open(context: Context, chat: String, name: String, words: String, adds: Boolean = false) = context.startActivity(
            Intent(context, SeriesActivity::class.java).putExtra(CHAT, chat).putExtra(NAME, name).putExtra(CAPTION, words).putExtra(ADDS, adds),
        )
    }
}
