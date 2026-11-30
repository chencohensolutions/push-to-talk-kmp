package com.chencohen.ptt.talk

/**
 * Whether Talk may make a sound now (2026-11-30, measured on Android 17: a push heard through a room joined in the
 * background without the right to play was muted by Android for its whole length, while its talker was told it was
 * heard). The platform's one answer (Android: `AndroidSoundRights`); iOS has none: always may.
 */
interface SoundRights {
    /** Talk may play from the background now: Talk is ready or Stay connected runs with while-in-use rights. */
    fun granted(): Boolean

    /** Android muted one of this app's players that is playing now; false when it can't tell. */
    fun mutedNow(): Boolean
}

/** How a push's sound reaches the ear here: through the talk room, or its clip through TalkPlayer. */
enum class SoundPath { ROOM, CLIP }

/** What becomes of a push off screen while Talk has no rights to play ([HeardRules.withoutRights]). */
enum class NoRights {
    /** Talk opens full screen, as an incoming call does: that gives it the rights, and the push plays. */
    OPEN_SCREEN,

    /** The loud "X pushed to you · tap to play" notice; nothing plays until it is tapped. */
    NOTICE,
}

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

    /** Off screen without rights: the screen off opens Talk full screen ([canOpen]: nothing stops it); else the notice. */
    fun withoutRights(screenOn: Boolean, canOpen: Boolean): NoRights =
        if (!screenOn && canOpen) NoRights.OPEN_SCREEN else NoRights.NOTICE
}
