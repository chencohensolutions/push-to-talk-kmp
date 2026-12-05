package com.chencohen.ptt

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.chencohen.ptt.messaging.UrgentRing

/**
 * An urgent text that rings loudly (2026-12-05, hen; [UrgentRing], docs/screens/notifications.md): its own ring
 * (res/raw/urgent_ring.wav: two bright two-note chirps, about 15 dB louder than the soft message tone, which hen found
 * not loud enough), played once on the alarm stream (hen: "only once"), which silent and vibrate don't mute (nor, on Samsung, a worn watch, which mutes
 * notification sounds), at the loudness the user chose for that contact; their alarm volume is put back after. With Do
 * Not Disturb access, Do Not Disturb is opened while it rings (as for an urgent push, [com.chencohen.ptt.talk.AndroidDndGate])
 * so a Do Not Disturb that blocks alarms doesn't stop it either. It plays once; Stop on the notification, swiping it away
 * or reading the chat cuts it short, and [UrgentRing.RING_MS] is only a backstop.
 */
object UrgentRinger {
    private const val TAG = "UrgentRing"
    private const val STREAM = AudioManager.STREAM_ALARM

    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var chat: String? = null
    private var volumeBefore: Int? = null
    private var gate: com.chencohen.ptt.talk.AndroidDndGate? = null
    private var audio: AudioManager? = null
    private val timeUp = Runnable { stop(null) }

    /** Rings for [chat]'s urgent text at [share] of the alarm volume. */
    fun ring(context: Context, chat: String, share: Double) = main.post { start(context.applicationContext, chat, share, UrgentRing.RING_MS) }

    /** The contact page's Test: a few seconds at [share]. */
    fun test(context: Context, share: Double) = main.post { start(context.applicationContext, null, share, UrgentRing.TEST_MS) }

    /** Stops the ringing ([chat]'s only, or whatever rings when null). */
    fun stop(chat: String?) = main.post { if (chat == null || chat == this.chat) end() }

    private fun start(app: Context, chat: String?, share: Double, ms: Long) {
        end()
        val audio = app.getSystemService(AudioManager::class.java) ?: return
        this.audio = audio
        runCatching {
            val notifications = app.getSystemService(NotificationManager::class.java)
            if (notifications.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) {
                gate = com.chencohen.ptt.talk.AndroidDndGate(app).takeIf { it.open() }
            }
            if (!audio.isVolumeFixed) {
                val now = audio.getStreamVolume(STREAM)
                val to = UrgentRing.alarmIndex(share, audio.getStreamMinVolume(STREAM), audio.getStreamMaxVolume(STREAM))
                if (to != now) {
                    audio.setStreamVolume(STREAM, to, 0)
                    volumeBefore = now
                }
                Log.i(TAG, "alarm volume $now -> $to of ${audio.getStreamMaxVolume(STREAM)}")
            }
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                setDataSource(app, Uri.parse("android.resource://${app.packageName}/raw/urgent_ring"))
                // Once (2026-12-05, hen: "don't use repeating sound, only once"); the volume goes back when it ends.
                isLooping = false
                setOnCompletionListener { main.post { if (player === it) end() } }
                prepare()
                start()
            }
            this.chat = chat
            main.postDelayed(timeUp, ms)
            Log.i(TAG, if (chat == null) "test" else "ringing for $chat")
        }.onFailure {
            Log.w(TAG, "it couldn't ring", it)
            end()
        }
    }

    private fun end() {
        main.removeCallbacks(timeUp)
        val was = player ?: return restore()
        player = null
        runCatching { was.stop() }
        runCatching { was.release() }
        Log.i(TAG, "stopped${chat?.let { " for $it" }.orEmpty()}")
        chat = null
        restore()
    }

    private fun restore() {
        volumeBefore?.let { before ->
            volumeBefore = null
            runCatching { audio?.setStreamVolume(STREAM, before, 0) }
            Log.i(TAG, "alarm volume back to $before")
        }
        gate?.let { runCatching { it.close() } }
        gate = null
    }
}
