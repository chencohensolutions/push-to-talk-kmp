package com.chencohen.ptt.ui.film

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import com.chencohen.ptt.FloatingWindows
import com.chencohen.ptt.TalkApp
import com.chencohen.ptt.filmCamera
import com.chencohen.ptt.filmEarphones
import com.chencohen.ptt.filmSaved
import com.chencohen.ptt.filming
import com.chencohen.ptt.liveFilms
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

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
        // What was in the chat's box goes on here, as the message that goes with the film.
        filmer.caption((savedInstanceState ?: intent.extras)?.getString(CAPTION).orEmpty())
        // Pushes are seen while a film is made, and silent unless earphones are on (FilmHush).
        getSystemService(AudioManager::class.java).registerAudioDeviceCallback(sounds, null)
        lifecycleScope.launch { filmer.state.map { it.filming }.distinctUntilChanged().collect { filming(applicationContext, it) } }
        // Who pushes in this chat and what is written on the film are on the camera's screen: nowhere else meanwhile.
        lifecycleScope.launch {
            filmer.state.map { if (it.filming) it.film else "" }.distinctUntilChanged().collect { film ->
                if (film.isEmpty()) OnFilm.over() else OnFilm.shows(intent.getStringExtra(CHAT).orEmpty(), film)
                (application as? TalkApp)?.let(FloatingWindows::refloat)
            }
        }
    }

    override fun onDestroy() {
        getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(sounds)
        filming(applicationContext, false)
        OnFilm.over()
        giveBack()
        super.onDestroy()
    }

    private val sounds = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = look()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = look()
        private fun look() = filmEarphones(applicationContext, getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in EARPHONES })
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

    // Before the chat is seen again.
    override fun onPause() {
        super.onPause()
        giveBack()
    }

    /** Left for good: words that no film took go back into the chat's box. */
    private fun giveBack() {
        if (!isFinishing) return
        OnFilm.leave(intent.getStringExtra(CHAT).orEmpty(), filmer.state.value.caption)
        filmer.caption("")
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(CAPTION, filmer.state.value.caption)
    }

    companion object {
        private const val CHAT = "chat"
        private const val NAME = "name"
        private const val CAPTION = "caption"

        private val EARPHONES = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID,
        )

        /** [name]: [chat]'s, as its screen shows it. [words]: what was in its box, which the camera has from now on. */
        fun open(context: Context, chat: String, name: String, words: String) =
            context.startActivity(Intent(context, FilmActivity::class.java).putExtra(CHAT, chat).putExtra(NAME, name).putExtra(CAPTION, words))
    }
}
