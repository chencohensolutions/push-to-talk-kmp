package com.chencohen.ptt.ui.film

import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import com.chencohen.ptt.filmCamera
import com.chencohen.ptt.filmEarphones
import com.chencohen.ptt.filming
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Talk's camera opened from a chat, for that chat: Film live ([FilmActivity]) and the photo series ([SeriesActivity]). */
abstract class ChatCameraActivity : FilmCameraActivity() {
    protected val chat: String get() = intent.getStringExtra(CHAT).orEmpty()

    /** The chat's, as its screen shows it. */
    protected val name: String get() = intent.getStringExtra(NAME).orEmpty()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (chat.isEmpty()) finish()
        // Pushes are seen while a film is made, and silent unless earphones are on (FilmHush).
        getSystemService(AudioManager::class.java).registerAudioDeviceCallback(sounds, null)
        lifecycleScope.launch { filmer.state.map { it.filming }.distinctUntilChanged().collect { filming(applicationContext, it) } }
    }

    override fun onDestroy() {
        getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(sounds)
        filming(applicationContext, false)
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

    companion object {
        const val CHAT = "chat"
        const val NAME = "name"

        /** What was in the chat's box, which the camera has from now on. */
        const val CAPTION = "caption"

        private val EARPHONES = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID,
        )
    }
}
