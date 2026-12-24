package com.chencohen.ptt.talk

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log

/**
 * The built-in speaker as the communication device while talk plays as call audio outside a Telecom talk session: the
 * live room joined as call audio (LiveKitTalkTransport) and clips played on the call volume (AndroidTalkPlayer,
 * Settings › Talk › Play voice on, "Call volume"). A voice-call track in the normal mode goes to the earpiece, hardly
 * heard (2026-11-27, hen: "sometimes sound very low"; 2026-12-08, hen: "use call volume as speaker when push voice
 * enters"). With a wired or Bluetooth headset on, nothing is chosen: the voice stays there. Held by name, so the room
 * and the clips don't take it from each other; the last one to let go clears it. A call's own device is never touched.
 *
 * Taken before any call audio starts, and let go only once it stopped: started with no speaker chosen, call audio opens
 * the earpiece, and a Samsung S25 then moved the music of other apps there with it for about 2 s, each time a chat was
 * opened (2026-12-24, hen: "why music stop for a second when opening chat?").
 */
object CallSpeaker {
    private const val TAG = "CallSpeaker"
    private val holders = mutableSetOf<String>()
    private var set = false

    @Synchronized
    fun take(context: Context, holder: String) {
        holders += holder
        if (!set) set = route(context.applicationContext.getSystemService(AudioManager::class.java) ?: return)
    }

    @Synchronized
    fun release(context: Context, holder: String) {
        if (!holders.remove(holder) || holders.isNotEmpty() || !set) return
        set = false
        if (Build.VERSION.SDK_INT < 31 || TalkAudio.callHasAudio) return
        runCatching { context.applicationContext.getSystemService(AudioManager::class.java)?.clearCommunicationDevice() }
        Log.i(TAG, "call audio back to its own route")
    }

    /**
     * A press's tuning is being taken back (SpeakerphoneMic: the press ended, or talk is heard), which chose the same
     * speaker: true when it stays chosen, for who holds it here, so it isn't cleared in between.
     */
    @Synchronized
    fun keeps(audio: AudioManager): Boolean {
        if (holders.isEmpty()) return false
        set = route(audio)
        return set
    }

    private fun route(audio: AudioManager): Boolean {
        if (Build.VERSION.SDK_INT < 31 || TalkAudio.callHasAudio) return false
        return runCatching {
            val headset = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
                it.type in setOf(
                    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET,
                )
            }
            if (headset) return@runCatching false
            val speaker = audio.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                ?: return@runCatching false
            audio.setCommunicationDevice(speaker).also { if (it) Log.i(TAG, "call audio to the speaker") }
        }.getOrDefault(false)
    }
}
