package com.chencohen.ptt

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.chencohen.ptt.talk.MuteLength
import kotlinx.coroutines.launch

/**
 * Dismissing an incoming push (docs/screens/talk.md, "Dismiss a push"; 2026-11-29, hen: "it should be able to dismiss
 * the incoming voice just like muting incoming phone calls ... dismissing is for 5 minutes"). Off screen, while
 * someone's push plays: Dismiss · 5 min on the playing notification, or a volume key (as the volume keys silence a
 * ringing call: hen, "if volume buttons dismissing phone calls it should dismiss the incoming voices"), or Mute <name>
 * 1 h beside it (the same mute for an hour: [MuteLength]). The chat's plain pushes are then saved until it ends, its
 * talkers see it, and a quiet notification counts down with Undo.
 */
object TalkDismiss {
    private const val TAG = "TalkDismiss"
    private const val ID = 47

    private val main = Handler(Looper.getMainLooper())
    private var session: MediaSession? = null
    private var armedFor: String? = null

    /**
     * Mutes [chat]'s pushes now for [length] (one mute with a duration, refactor step 7: Dismiss · 5 min, a volume key
     * and the bar's Mute the short one, the notification's Mute 1 h the hour), and shows the countdown with Undo.
     */
    fun dismiss(app: TalkApp, chat: String, how: String, length: MuteLength = MuteLength.SHORT) {
        Log.i(TAG, "dismissed $chat ($how, ${length.ms / 60_000} min)")
        disarm()
        app.scope.launch {
            dismissTalk(app, chat, length)
            TalkPlaying.cancel(app)
            show(app, chat, length)
        }
    }

    fun undo(app: TalkApp, chat: String) {
        Log.i(TAG, "undo for $chat")
        NotificationManagerCompat.from(app).cancel(ID)
        app.scope.launch { undismissTalk(app, chat) }
    }

    private suspend fun show(app: TalkApp, chat: String, length: MuteLength) {
        if (app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val name = runCatching { chatName(app, chat) }.getOrDefault(chat)
        val until = System.currentTimeMillis() + length.ms
        val time = android.text.format.DateFormat.getTimeFormat(app).format(java.util.Date(until))
        val undo = PendingIntent.getBroadcast(
            app, ("undismiss$chat").hashCode(),
            Intent(app, TalkActionReceiver::class.java).setAction(TalkActionReceiver.ACTION_UNDISMISS).putExtra(TalkReadyService.EXTRA_CHAT, chat),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(app, TalkPlaying.RECORD_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(app.getString(if (length == MuteLength.HOUR) R.string.muted_hour_title else R.string.dismissed_title, name))
            .setContentText(app.getString(R.string.dismissed_body, time))
            .setWhen(until)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setShowWhen(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(length.ms)
            .addAction(0, app.getString(R.string.dismissed_undo), undo)
            .build()
        try {
            NotificationManagerCompat.from(app).notify(ID, n)
        } catch (_: SecurityException) {
        }
    }

    /**
     * Someone's push from [chat] plays with the app off screen: a volume key press dismisses it. A media session with
     * a volume of its own (remote playback) takes the volume keys while it is active, the screen on or off.
     */
    fun arm(app: TalkApp, chat: String) = main.post {
        if (armedFor == chat && session != null) return@post
        disarmNow()
        armedFor = chat
        session = runCatching {
            MediaSession(app, "talk-dismiss").apply {
                val provider = object : VolumeProvider(VOLUME_CONTROL_RELATIVE, 10, 5) {
                    override fun onAdjustVolume(direction: Int) {
                        val c = armedFor ?: return
                        dismiss(app, c, "volume key")
                    }
                }
                setPlaybackToRemote(provider)
                setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
                isActive = true
            }
        }.onFailure { Log.w(TAG, "no volume key session", it) }.getOrNull()
        Log.i(TAG, "volume keys dismiss $chat while it plays")
    }

    /** Nothing of theirs plays (or the app is on screen): the volume keys are the phone's again. */
    fun disarm() = main.post { disarmNow() }

    private fun disarmNow() {
        session?.let {
            it.isActive = false
            it.release()
        }
        session = null
        armedFor = null
    }
}
