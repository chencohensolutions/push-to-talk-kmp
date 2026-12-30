package com.chencohen.ptt.talk

/**
 * Whether Talk may make a sound now (2026-11-30, measured on Android 17: a push heard through a room joined in the
 * background without the right to play was muted by Android for its whole length, while its talker was told it was
 * heard). The platform's one answer (Android: Talk is ready or Stay connected with while-in-use rights, and Android's
 * mute reports); iOS has no such mute and gives none: always may. Read by the shared rules below (HEARING, the room
 * plan); what Android does without rights (Talk opened full screen, or the notice) is Android's own (AndroidTalkHost).
 */
interface SoundRights {
    /** Talk may play from the background now: Talk is ready or Stay connected runs with while-in-use rights. */
    fun granted(): Boolean

    /** Android muted one of this app's players that is playing now; false when it can't tell. */
    fun mutedNow(): Boolean

    /**
     * A push in [chat] couldn't sound at once with the app in the back: no rights, and Talk can't open by itself for them.
     * It plays late in a call session, or waits for a tap. Told to a contact who opens the chat (PhoneContent).
     */
    fun playsLate(chat: String): Boolean = false
}

/** How a push's sound reaches the ear here: through the talk room, or its clip through TalkPlayer. */
enum class SoundPath { ROOM, CLIP }

/** The rules that follow from [SoundRights] (2026-11-30, hen: heard honestly). */
object HeardRules {
    /**
     * Rooms joined for others' sake (the warm-up, their push, a linger): only on screen or with rights. Without, the
     * server keeps the push for this phone, to play by its clip.
     */
    fun roomsForOthers(onScreen: Boolean, rights: Boolean): Boolean = onScreen || rights

    /**
     * The sound really plays, so HEARING may go to the talker: Android hasn't muted it, and through the room only on
     * screen or with rights (a room joined without them plays as call audio, which Android mutes).
     */
    fun audible(path: SoundPath, onScreen: Boolean, rights: Boolean, muted: Boolean): Boolean = when {
        muted -> false
        path == SoundPath.ROOM -> onScreen || rights
        else -> true
    }
}
