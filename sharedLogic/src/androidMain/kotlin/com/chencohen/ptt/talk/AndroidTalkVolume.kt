package com.chencohen.ptt.talk

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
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

    /**
     * The stream talk plays on now: the call's inside a Telecom talk session or with Play voice on › Call volume (the
     * default), media's with Media volume, the assistant's (read only: [ASSISTANT]) with Assistant volume.
     */
    private fun playingStream(): Int = when {
        TalkAudio.inCallSession -> AudioManager.STREAM_VOICE_CALL
        else -> when (TalkAudio.output()) {
            TalkOutput.CALL -> AudioManager.STREAM_VOICE_CALL
            TalkOutput.MEDIA -> AudioManager.STREAM_MUSIC
            TalkOutput.ASSISTANT -> ASSISTANT
        }
    }

    override fun playingShare(): Double? = runCatching {
        val stream = playingStream()
        val max = audio.getStreamMaxVolume(stream)
        if (max <= 0) null else audio.getStreamVolume(stream).toDouble() / max
    }.getOrNull()

    override fun expectedShare(talkVolume: Double?): Double? = runCatching {
        val output = TalkAudio.output()
        if (output == TalkOutput.MEDIA && talkVolume != null && changeable() && !othersPlaying()) return talkVolume.coerceIn(0.0, 1.0)
        val stream = when (output) {
            TalkOutput.CALL -> AudioManager.STREAM_VOICE_CALL
            TalkOutput.MEDIA -> AudioManager.STREAM_MUSIC
            TalkOutput.ASSISTANT -> ASSISTANT
        }
        val max = audio.getStreamMaxVolume(stream)
        if (max <= 0) null else audio.getStreamVolume(stream).toDouble() / max
    }.getOrNull()

    /**
     * Android's own answer for the sound talk plays as (Play voice on). The earpiece counts as the loudspeaker: talk on
     * the call volume is put there (CallSpeaker), unless a hands-free call is listened to at the ear. Bluetooth media
     * (A2DP) may be headphones, a speaker or a car.
     */
    override fun route(): TalkRoute = if (CallSpeaker.atEar) TalkRoute.EARPIECE else runCatching {
        val usage = when (TalkAudio.output()) {
            TalkOutput.CALL -> AudioAttributes.USAGE_VOICE_COMMUNICATION
            TalkOutput.MEDIA -> AudioAttributes.USAGE_MEDIA
            TalkOutput.ASSISTANT -> AudioAttributes.USAGE_ASSISTANT
        }
        val attributes = AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        when (audio.getAudioDevicesForAttributes(attributes).firstOrNull()?.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> TalkRoute.SPEAKER
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID -> TalkRoute.HEADPHONES
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_SPEAKER -> TalkRoute.BLUETOOTH
            else -> TalkRoute.UNKNOWN
        }
    }.getOrDefault(TalkRoute.UNKNOWN)

    /**
     * For an urgent push (TalkLoudness.urgent): the stream talk plays on, unless it is the assistant's (Android lets no
     * app set it), the volume is fixed, or a phone call is on. Under Do Not Disturb an urgent push plays only once the
     * user let it through and Do Not Disturb was opened for it, so it is set then too. Not at the ear: the call volume is
     * the earpiece's then, against the cheek.
     */
    override fun urgentStream(): TalkStream? {
        if (CallSpeaker.atEar) return null
        val stream = playingStream()
        if (stream == ASSISTANT || audio.isVolumeFixed || audio.mode == AudioManager.MODE_IN_CALL) return null
        return object : TalkStream {
            override fun level(): Int = audio.getStreamVolume(stream)
            override fun max(): Int = audio.getStreamMaxVolume(stream)
            override fun set(level: Int) {
                // The call stream never takes 0 (Android refuses it).
                val to = if (stream == AudioManager.STREAM_VOICE_CALL) maxOf(level, audio.getStreamMinVolume(stream), 1) else level
                Log.i(TAG, "urgent: stream $stream ${level()} -> $to of ${max()}")
                audio.setStreamVolume(stream, to, AudioManager.FLAG_SHOW_UI)
                if (level() != to) Log.w(TAG, "urgent: Android left stream $stream at ${level()} (asked $to)")
            }
        }
    }

    companion object {
        private const val TAG = "TalkVolume"

        /** Android's assistant stream (AudioSystem.STREAM_ASSISTANT, hidden): readable, not settable by an app. */
        private const val ASSISTANT = 11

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
