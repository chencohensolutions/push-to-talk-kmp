package com.chencohen.ptt.talk

/**
 * How talk is heard right now (docs/design.md, "Woken by talk"; the rule is TalkSound). Normally as media (USAGE_MEDIA: the loudspeaker,
 * media volume). While a woken burst plays in a Telecom talk session ([inCallSession]), as that call's voice
 * (USAGE_VOICE_COMMUNICATION): Android 17 lets an app play from the background only inside such a session, and mutes
 * media tracks while a call is on; the session itself is moved to the loudspeaker.
 */
object TalkAudio {
    @Volatile
    var inCallSession: Boolean = false

    /**
     * Who may set the audio mode now (Messaging.audioOwner, refactor step 6, P9). While a call has it ([callHasAudio])
     * talk sets neither the mode nor the communication device (SpeakerphoneMic, the room's call speaker) and starts no
     * Telecom talk session.
     */
    @Volatile
    var owner: com.chencohen.ptt.calls.AudioOwner = com.chencohen.ptt.calls.AudioOwner.NONE
        private set

    val callHasAudio: Boolean get() = owner == com.chencohen.ptt.calls.AudioOwner.CALL

    /** [owner] changed (Messaging.onAudioOwner): a call taking the audio first takes talk's own requests back. */
    fun follow(owner: com.chencohen.ptt.calls.AudioOwner) {
        val was = this.owner
        this.owner = owner
        if (owner == com.chencohen.ptt.calls.AudioOwner.CALL && was != owner) appContext?.let { SpeakerphoneMic.yieldToCall(it) }
    }

    /**
     * The room's audio must play as call audio (2026-11-25, hen: "i don't hear some times"): the app isn't on screen and
     * Talk is ready has no right to play from the background (started by a push after a restart or an install), so
     * Android mutes media ("AudioHardening background playback muted") and a Telecom talk session plays it instead,
     * which mutes media too. Set by the app.
     */
    @Volatile
    var playAsCall: () -> Boolean = { false }

    /** Clips playing now (AndroidTalkPlayer): a press doesn't switch to communication mode meanwhile (SpeakerphoneMic). */
    val clipsPlaying = java.util.concurrent.atomic.AtomicInteger()

    /** Someone else is live in the room now (LiveKitTalkTransport): no communication mode for a press meanwhile. */
    @Volatile
    var roomHearing: () -> Boolean = { false }

    /** The Main room plays as call audio (LiveKitTalkTransport; between two joins: it will), the only audio that can go to the earpiece. */
    @Volatile
    var roomAsCall: () -> Boolean = { false }

    /** Told when talk goes to the ear or back (CallSpeaker.atEar): each joined room sets its gains again. */
    val onEar = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()

    fun earChanged() = onEar.forEach { runCatching { it() } }

    /** Settings › Talk › Keep the microphone ready while Push shows (off by default). Set by the app. */
    @Volatile
    var keepMicReady: () -> Boolean = { false }

    /** The microphone may stay open a while after a push ([MicLinger]): the app on screen, the phone not saving its battery. Set by the app. */
    @Volatile
    var lingerMic: () -> Boolean = { false }

    /** The keep-ready switch changed (LiveKitTalkTransport.keepReadyChanged for the Main room). Set by [com.chencohen.ptt.AndroidPtt]. */
    @Volatile
    var keepReadyChanged: () -> Unit = {}

    /**
     * Settings › Talk › Play voice on (2026-12-08, hen; TalkOutput): the call volume on the speaker by default; the assistant's volume (USAGE_ASSISTANT,
     * heard where media is: the loudspeaker, Bluetooth, the car, on the mixer's own "Digital assistant" volume, so
     * music's volume is never the one turned up), media's, or the call volume on the speaker. Set by the app.
     */
    @Volatile
    var output: () -> TalkOutput = { TalkOutput.CALL }

    /** Talk plays on the call volume by choice (TalkOutput.CALL), not only inside a Telecom talk session. */
    val chosenCall: Boolean get() = output() == TalkOutput.CALL && !filmCamera

    /** Film live's camera is open: talk plays as media, so the phone's sound isn't turned to a call's under the film's microphone. */
    @Volatile
    var filmCamera: Boolean = false

    /** Talk volume sets the media volume, which talk follows only with TalkOutput.MEDIA. */
    val onMediaVolume: Boolean get() = output() == TalkOutput.MEDIA

    /** The usage talk plays with when not as call audio: the assistant's, or media's with TalkOutput.MEDIA. */
    fun outsideCallUsage(): Int =
        if (output() == TalkOutput.ASSISTANT) android.media.AudioAttributes.USAGE_ASSISTANT else android.media.AudioAttributes.USAGE_MEDIA

    /** Settings › Talk › Boost voice (VoiceBoost): incoming talk's own gain. Set by the app. */
    @Volatile
    var boost: () -> Boolean = { false }

    /** The voice playing now and the microphone's, 0 to 1 (VoiceLevel.fromRms), for the talk button; 0 when quiet. */
    @Volatile
    var playLevel: Float = 0f

    @Volatile
    var micLevel: Float = 0f

    /** For the player's diagnostics (debug test of background playback). */
    @Volatile
    var appContext: android.content.Context? = null
}
