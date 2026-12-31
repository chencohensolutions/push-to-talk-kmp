package com.chencohen.ptt.talk

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log

/**
 * The speakerphone's microphone tuning while a talk button is held (2026-11-22, hen: talk should hear a voice at arm's
 * length, as a speaker call does, not only close to the mouth). The voice-call microphone in the normal audio mode
 * gets the handset's close-talk tuning on Samsung phones; in communication mode with the built-in speaker as the
 * communication device it gets the speakerphone's (more gain, the far-field noise suppressor). With a wired or
 * Bluetooth headset nothing changes: its own microphone is used. A phone call (any mode but normal at the press) is
 * left alone.
 *
 * Communication mode is also what makes incoming talk sound like a phone call (2026-11-27, hen: "sometimes i hear it
 * as low as a phone call"; TalkSound), so it is only for a press during which nothing is heard:
 * - not begun while someone is live in the room or a clip plays, and dropped at once when one starts ([yieldToTalk]);
 * - [end] always takes this app's mode request back. It used to do so only while the phone's mode still read
 *   "communication", but Android reads "normal" as soon as the app's microphone stops, with the request still on its
 *   list; the request then put the phone back into communication mode at every later press, with no speaker chosen,
 *   and the room played on the earpiece (the S25's audio log, 2026-11-27 03:09);
 * - [settle] takes it back whenever no press is on (the room joined or left), in case an end was missed;
 * - taking it back leaves the speaker chosen while talk on the call volume holds it (CallSpeaker), else clears it.
 *
 * [ear] is the other way here (2026-12-31, hen): a hands-free call listened to at the ear, in communication mode with the
 * earpiece, as a phone call is; no press's tuning begins meanwhile.
 *
 * One state for the whole app: the room's microphone and the clip recorder each hold one of these.
 */
class SpeakerphoneMic(context: Context) {
    private val audio = context.applicationContext.getSystemService(AudioManager::class.java)

    fun begin(): Unit = synchronized(lock) {
        // A call has the audio (TalkAudio.owner, P9): its mode is its own.
        if (this in holders || Build.VERSION.SDK_INT < 31 || TalkAudio.callHasAudio) return
        if (set) {
            holders += this
            return
        }
        val allowed = TalkSound.micTuning(
            modeNormal = audio.mode == AudioManager.MODE_NORMAL,
            headset = headset(),
            hearing = TalkAudio.clipsPlaying.get() > 0 || runCatching { TalkAudio.roomHearing() }.getOrDefault(false),
            talkSession = TalkAudio.inCallSession,
            atEar = CallSpeaker.atEar,
        )
        if (!allowed) return
        val speaker = audio.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER } ?: return
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        val ok = runCatching { audio.setCommunicationDevice(speaker) }.getOrDefault(false)
        if (!ok) {
            normal(audio)
            Log.w(TAG, "the speaker isn't a communication device here")
            return
        }
        set = true
        holders += this
        Log.i(TAG, "talk microphone: speakerphone tuning")
    }

    fun end(): Unit = synchronized(lock) {
        if (!holders.remove(this) || holders.isNotEmpty() || !set) return
        set = false
        // Taken back already when the call took the audio (yieldToCall); never under a call.
        if (TalkAudio.callHasAudio) return
        normal(audio)
        Log.i(TAG, "talk microphone: back to normal")
    }

    private fun headset(): Boolean = audio.getDevices(AudioManager.GET_DEVICES_INPUTS).any {
        it.type in setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
        )
    }

    companion object {
        private const val TAG = "TalkMic"
        private val lock = Any()
        private var set = false
        private val holders = mutableSetOf<SpeakerphoneMic>()

        /** Whether a press holds the tuning (communication mode) now. */
        val on: Boolean get() = synchronized(lock) { set }

        /** [run], told whether a press holds the tuning, with none beginning or ending meanwhile. */
        fun locked(run: (Boolean) -> Unit): Unit = synchronized(lock) { run(set) }

        /**
         * Incoming talk starts being heard (someone went live in the room, a clip starts): the tuning goes for the rest
         * of this press, so what is heard plays as media on the loudspeaker. Off the caller's thread: Android can take
         * most of a second over the route.
         */
        fun yieldToTalk(context: Context) {
            if (!on) return
            val audio = context.applicationContext.getSystemService(AudioManager::class.java) ?: return
            Thread({
                synchronized(lock) {
                    if (!set) return@synchronized
                    set = false
                    holders.clear()
                    normal(audio)
                    Log.i(TAG, "talk microphone: back to normal (incoming talk is heard)")
                }
            }, "talk-mic-yield").start()
        }

        /**
         * A call takes the audio (TalkAudio.follow, P9): a press's tuning goes now, before the call's own audio handling
         * sets its mode, and nothing of talk's sets it again until the call is over.
         */
        fun yieldToCall(context: Context) {
            val audio = context.applicationContext.getSystemService(AudioManager::class.java) ?: return
            Thread({
                synchronized(lock) {
                    if (CallSpeaker.atEar) {
                        lower(context, audio)
                        Log.i(TAG, "talk back from the ear (a call takes the audio)")
                    }
                    if (!set) return@synchronized
                    set = false
                    holders.clear()
                    normal(audio)
                    Log.i(TAG, "talk microphone: back to normal (a call takes the audio)")
                }
            }, "talk-mic-call").start()
        }

        /** No press is on: any mode request of this app's left behind is taken back (never under a call's, P9). */
        fun settle(context: Context) {
            val audio = context.applicationContext.getSystemService(AudioManager::class.java) ?: return
            synchronized(lock) {
                if (set || TalkAudio.callHasAudio || CallSpeaker.atEar) return
                runCatching { audio.mode = AudioManager.MODE_NORMAL }
            }
        }

        /**
         * The hands-free call to the ear ([on]) or back on the loudspeaker (talk/live/EarListen; 2026-12-31, hen: "talk
         * without speaker while listening closely like a phone call"): communication mode with the earpiece, which gives
         * the microphone the handset's tuning too, or both taken back to what they would be without it. Says whether it
         * is so now. Never while a phone call, a Telecom session or another app has the mode. Not on the main thread:
         * Android can take most of a second over the route.
         */
        fun ear(context: Context, on: Boolean): Boolean {
            val audio = context.applicationContext.getSystemService(AudioManager::class.java) ?: return !on
            synchronized(lock) {
                if (on == CallSpeaker.atEar) return true
                if (!on) {
                    lower(context, audio)
                    Log.i(TAG, "talk back on the speaker")
                    return true
                }
                if (!earpiece(audio)) return false
                // A press's tuning is the speakerphone's: it goes, and its end finds nothing to take back.
                set = false
                holders.clear()
                audio.mode = AudioManager.MODE_IN_COMMUNICATION
                if (!CallSpeaker.toEar(audio)) {
                    normal(audio)
                    Log.w(TAG, "the earpiece couldn't be chosen")
                    return false
                }
                Log.i(TAG, "talk at the ear: the earpiece, the handset's microphone")
                return true
            }
        }

        /** The live room can be put in the earpiece now: it plays as call audio, there is one, and the mode is ours to set. */
        fun earpiece(context: Context): Boolean {
            val audio = context.applicationContext.getSystemService(AudioManager::class.java) ?: return false
            return synchronized(lock) { earpiece(audio) }
        }

        private fun earpiece(audio: AudioManager): Boolean {
            if (TalkAudio.callHasAudio || TalkAudio.inCallSession || !TalkAudio.roomAsCall()) return false
            val ours = set || CallSpeaker.atEar
            val mode = audio.mode
            if (mode != AudioManager.MODE_NORMAL && !(ours && mode == AudioManager.MODE_IN_COMMUNICATION)) return false
            return CallSpeaker.earpiece(audio) != null
        }

        /** From the ear, the device first: in the normal mode with the earpiece still chosen the music would go there too. */
        private fun lower(context: Context, audio: AudioManager) {
            CallSpeaker.fromEar(context, audio)
            runCatching { audio.mode = AudioManager.MODE_NORMAL }
        }

        /**
         * This app's communication device and mode request both go. The mode is set to normal whatever it reads now:
         * that only removes this app's own request (a phone call's, Telecom's, stays). The speaker stays chosen while talk
         * on the call volume holds it (CallSpeaker): cleared, its voice went to the earpiece from the next push on
         * (2026-12-11, hen: Sharon heard hen loud, then very low after a couple of pushes back and forth), and cleared
         * even for a moment, call audio can take other apps' music there with it (2026-12-24).
         */
        private fun normal(audio: AudioManager) {
            if (!CallSpeaker.keeps(audio)) runCatching { audio.clearCommunicationDevice() }
            runCatching { audio.mode = AudioManager.MODE_NORMAL }
        }
    }
}
