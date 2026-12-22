package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.messaging.filmedNow

/** What a missed push's notification is titled by ([NoticeRules.missed]); a group's says the group too. */
enum class MissedKind { VOICE, VIDEO, URGENT, PUSHED, QUIET }

/** How a message or a ring makes itself known ([NoticeRules.alert]). */
enum class AlertMode { NONE, VIBRATE, SOUND }

/**
 * The rules of what the app shows and sounds outside its screens (refactor step 8: Android's notifications, talk
 * notifications, message sound and ringer each had their own; iOS's will need the same).
 */
object NoticeRules {
    /**
     * A chat's notification id: even, so its Mark as read (id + 1) never meets another's. A chat's text notification
     * and its missed push share it (under different tags), so reading the chat takes both away.
     */
    fun chatId(chat: String): Int = (chat.hashCode() and 0x3fffffff) * 2

    /**
     * A film being filmed now that just came in ([unread]'s newest): it is told by a notification of its own
     * (2026-12-22, hen: "when someone streaming live to me show me a special notification, not just a video icon").
     */
    fun liveFilm(unread: List<TextMessage>): TextMessage? = unread.lastOrNull()?.takeIf { it.filmedNow }

    /** What the chat's own notification lists: a film has its own while it is live, and is listed once it is over. */
    fun listed(unread: List<TextMessage>): List<TextMessage> = unread.filter { !it.filmedNow }

    /** A missed push saved with [status] (HeardStatus): urgent when its urgency wasn't let through, else video or voice. */
    fun missed(status: Int, video: Boolean): MissedKind = when {
        status == HeardStatus.SAVED_URGENT_NOT_ALLOWED -> MissedKind.URGENT
        // Couldn't be played out loud (HeardStatus.SAVED_ASLEEP): "testbot pushed to you · tap to play".
        status == HeardStatus.SAVED_ASLEEP -> MissedKind.PUSHED
        // Sent quietly (HeardStatus.SAVED_QUIET): kept as a voice message, "🌙 testbot sent you a voice message".
        status == HeardStatus.SAVED_QUIET -> MissedKind.QUIET
        video -> MissedKind.VIDEO
        else -> MissedKind.VOICE
    }

    /**
     * A missed push saved because this phone couldn't hear it (Do Not Disturb, silent, a call) notifies quietly. One it
     * couldn't play out loud ([HeardStatus.SAVED_ASLEEP]) is loud: the system sounds it on Talk's channel, under Do Not
     * Disturb's and the channel's own rules (2026-11-30).
     */
    fun missedQuietly(status: Int): Boolean = status != 0 && status != HeardStatus.SAVED_ASLEEP

    /** A tap on a missed push's notice plays it from its first word (one that couldn't play); else it opens the chat. */
    fun missedTapPlays(status: Int): Boolean = status == HeardStatus.SAVED_ASLEEP

    /** Nothing in Do Not Disturb or silent mode, a vibration in vibrate mode, else the sound. */
    fun alert(dnd: Boolean, silent: Boolean, vibrate: Boolean): AlertMode = when {
        dnd || silent -> AlertMode.NONE
        vibrate -> AlertMode.VIBRATE
        else -> AlertMode.SOUND
    }

    /** Android's interruption filter values (NotificationManager.INTERRUPTION_FILTER_UNKNOWN and _ALL). */
    const val FILTER_UNKNOWN = 0
    const val FILTER_ALL = 1

    /**
     * Do Not Disturb, from the phone's interruption filter: any filter but "all", and not "unknown" (the filter can't
     * be read: not taken as Do Not Disturb). The one definition for who can hear (AndroidHear), the message sound, the
     * ringer, the woken screen and Talk volume; the app's own had "anything but all".
     */
    fun doNotDisturb(filter: Int): Boolean = filter != FILTER_ALL && filter != FILTER_UNKNOWN

    /**
     * The screen a push woke (Open Talk when someone talks) stays while anything of talk goes on: a push plays (or one
     * beside it, or one waits its turn), someone talks to me, or my own push runs or connects (Talk.busy's part the
     * state shows). It closes at once when nothing does (2026-11-23, hen: "close and turn off the screen immediately").
     */
    fun wokenScreenStays(talk: TalkUiState): Boolean =
        talk.playing != null || talk.alsoPlaying.isNotEmpty() || talk.queued.isNotEmpty() || talk.talking.isNotEmpty() ||
            talk.runs.isNotEmpty() || talk.own?.phase.let { it == TalkPhase.REQUESTING || it == TalkPhase.TALKING || it == TalkPhase.VOICE }
}
