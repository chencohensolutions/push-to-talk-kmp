package com.chencohen.ptt.talk

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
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
 * opened (2026-12-24, hen: "why music stop for a second when opening chat?"). It stays chosen [CLEAR_AFTER_MS] after the
 * last one let go: the phone's call output closes about 2 s after its sound stops, and cleared before that (a chat left
 * a second after it was opened) the earpiece opened all the same.
 *
 * The one time the earpiece is chosen on purpose is [atEar] (2026-12-31, hen: "talk without speaker while listening
 * closely like a phone call"; talk/live/EarListen, SpeakerphoneMic.ear): who holds the speaker meanwhile keeps holding
 * it, without the device being touched, and gets it back when the phone is lowered.
 */
object CallSpeaker {
    private const val TAG = "CallSpeaker"
    private val holders = mutableSetOf<String>()
    private var set = false
    private val later = Handler(Looper.getMainLooper())
    private val clear = Runnable { Thread({ SpeakerphoneMic.locked { pressing -> clearIfFree(pressing) } }, "call-speaker-clear").start() }
    private var app: Context? = null

    /** The hands-free call sounds in the earpiece now (SpeakerphoneMic.ear sets it, in communication mode). */
    @Volatile
    var atEar: Boolean = false
        private set

    /**
     * The earpiece instead of the speaker, under SpeakerphoneMic's lock and off the main thread. The call's gain goes
     * down before the sound moves ([TalkAudio.earChanged]), so nothing boosted reaches the ear. False: it couldn't, and
     * nothing changed.
     */
    @Synchronized
    fun toEar(audio: AudioManager): Boolean {
        if (atEar) return true
        val earpiece = earpiece(audio) ?: return false
        atEar = true
        TalkAudio.earChanged()
        val ok = runCatching { audio.setCommunicationDevice(earpiece) }.getOrDefault(false)
        if (!ok) {
            atEar = false
            TalkAudio.earChanged()
        }
        return ok
    }

    /** Back from the earpiece to what would be chosen without it: the speaker for who holds it, else nothing. */
    @Synchronized
    fun fromEar(context: Context, audio: AudioManager) {
        if (!atEar) return
        atEar = false
        val freeing = holders.isEmpty() && set
        set = (holders.isNotEmpty() || set) && route(audio)
        if (!set) {
            runCatching { audio.clearCommunicationDevice() }
        } else if (freeing) {
            // Let go while at the ear: cleared after the usual wait, counted from now.
            app = context.applicationContext
            later.removeCallbacks(clear)
            later.postDelayed(clear, CLEAR_AFTER_MS)
        }
        TalkAudio.earChanged()
    }

    /**
     * The headphones went during a call: the speaker is chosen for who holds it, if it isn't (with them on nothing was,
     * and call audio with nothing chosen goes to the earpiece). Under SpeakerphoneMic's lock.
     */
    @Synchronized
    fun again(audio: AudioManager) {
        if (holders.isNotEmpty() && !set) set = route(audio)
    }

    /** The phone's own earpiece, where call audio can be put there; a tablet has none. */
    fun earpiece(audio: AudioManager): AudioDeviceInfo? =
        runCatching { audio.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE } }.getOrNull()

    /** Headphones, a headset or Bluetooth (a car's too) is connected: the voice is there. */
    fun headset(audio: AudioManager): Boolean = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
        it.type in setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET,
        )
    }

    /** [headset], or hearing aids, a Bluetooth LE speaker or a car's own sound: nothing to listen to at the earpiece. */
    fun elsewhere(audio: AudioManager): Boolean = headset(audio) || audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
        it.type in setOf(AudioDeviceInfo.TYPE_HEARING_AID, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BUS)
    }

    @Synchronized
    fun take(context: Context, holder: String) {
        holders += holder
        later.removeCallbacks(clear)
        if (!set) set = route(context.applicationContext.getSystemService(AudioManager::class.java) ?: return)
    }

    @Synchronized
    fun release(context: Context, holder: String) {
        if (!holders.remove(holder) || holders.isNotEmpty() || !set) return
        app = context.applicationContext
        later.removeCallbacks(clear)
        later.postDelayed(clear, CLEAR_AFTER_MS)
    }

    /** Off the main thread: Android can take a while over the route. Under SpeakerphoneMic's lock, taken before this one as everywhere. */
    @Synchronized
    private fun clearIfFree(pressing: Boolean) {
        // Held again meanwhile, or already taken back.
        if (holders.isNotEmpty() || !set) return
        set = false
        // At the ear nothing is taken back: fromEar clears it.
        if (atEar) return
        // A press's tuning has the same speaker now: it clears it as it ends.
        if (Build.VERSION.SDK_INT < 31 || TalkAudio.callHasAudio || pressing) return
        runCatching { app?.getSystemService(AudioManager::class.java)?.clearCommunicationDevice() }
        Log.i(TAG, "call audio back to its own route")
    }

    /**
     * A press's tuning is being taken back (SpeakerphoneMic: the press ended, or talk is heard), which chose the same
     * speaker: true when it stays chosen, for who holds it here (or let go just now), so it isn't cleared in between.
     */
    @Synchronized
    fun keeps(audio: AudioManager): Boolean {
        if (atEar) return true
        if (holders.isEmpty() && !set) return false
        set = route(audio)
        return set
    }

    /** Longer than the phone keeps its call output open after the last sound (about 2 s on the S25). */
    private const val CLEAR_AFTER_MS = 3_000L

    private fun route(audio: AudioManager): Boolean {
        if (Build.VERSION.SDK_INT < 31 || TalkAudio.callHasAudio) return false
        // The call is at the ear: held, and chosen when it is lowered (fromEar).
        if (atEar) return true
        return runCatching {
            if (headset(audio)) return@runCatching false
            val speaker = audio.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                ?: return@runCatching false
            audio.setCommunicationDevice(speaker).also { if (it) Log.i(TAG, "call audio to the speaker") }
        }.getOrDefault(false)
    }
}
