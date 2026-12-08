package com.chencohen.ptt.talk

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.util.Log

/**
 * The media stream, the one talk plays on when not on the assistant volume (AndroidTalkPlayer, USAGE_MEDIA), for the
 * Talk volume (TalkLoudness). Not changeable under Do Not Disturb (any filter but "all"), on a fixed-volume device,
 * during a call, when talk plays on the call stream instead, or while talk plays on another volume (TalkAudio.output,
 * the assistant's or the call's): the media volume isn't talk's then, and raising it would only make music loud. The
 * ringer is never touched.
 */
class AndroidTalkVolume(context: Context) : TalkVolume {
    private val audio = context.applicationContext.getSystemService(AudioManager::class.java)
    private val notifications = context.applicationContext.getSystemService(NotificationManager::class.java)

    override fun level(): Int = audio.getStreamVolume(AudioManager.STREAM_MUSIC)

    override fun max(): Int = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)

    override fun set(level: Int) {
        Log.i(TAG, "media volume ${level()} -> $level")
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, AudioManager.FLAG_SHOW_UI)
    }

    /**
     * Another app's playback on the media stream now. Talk's own players say they are speech (AndroidTalkPlayer, the
     * room's [roomAudio]), so media that isn't speech is someone else's: music, a video, a game. An app that plays as
     * speech (an audiobook) isn't told apart, and is raised as before.
     */
    override fun othersPlaying(): Boolean = runCatching {
        audio.activePlaybackConfigurations.any { c ->
            val a = c.audioAttributes
            a.volumeControlStream == AudioManager.STREAM_MUSIC && a.contentType != AudioAttributes.CONTENT_TYPE_SPEECH
        }
    }.getOrDefault(false)

    override fun changeable(): Boolean =
        TalkAudio.onMediaVolume && !audio.isVolumeFixed && !TalkAudio.inCallSession && audio.mode != AudioManager.MODE_IN_CALL &&
            !NoticeRules.doNotDisturb(notifications.currentInterruptionFilter)

    companion object {
        private const val TAG = "TalkVolume"

        /**
         * How the live room plays outside a call: as the assistant or as media (TalkAudio.outsideCallUsage), said to
         * be speech so [othersPlaying] skips it. Read when the room is made, so a change shows at its next join.
         */
        fun roomAudio(): AudioAttributes = AudioAttributes.Builder()
            .setUsage(TalkAudio.outsideCallUsage())
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }
}
