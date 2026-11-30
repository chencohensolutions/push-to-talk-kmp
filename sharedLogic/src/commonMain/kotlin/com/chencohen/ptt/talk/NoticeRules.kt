package com.chencohen.ptt.talk

/** What a missed push's notification is titled by ([NoticeRules.missed]); a group's says the group too. */
enum class MissedKind { VOICE, VIDEO, URGENT }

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

    /** A missed push saved with [status] (HeardStatus): urgent when its urgency wasn't let through, else video or voice. */
    fun missed(status: Int, video: Boolean): MissedKind = when {
        status == HeardStatus.SAVED_URGENT_NOT_ALLOWED -> MissedKind.URGENT
        video -> MissedKind.VIDEO
        else -> MissedKind.VOICE
    }

    /** A missed push saved because this phone couldn't hear it (Do Not Disturb, silent, a call) notifies quietly. */
    fun missedQuietly(status: Int): Boolean = status != 0

    /** Nothing in Do Not Disturb or silent mode, a vibration in vibrate mode, else the sound. */
    fun alert(dnd: Boolean, silent: Boolean, vibrate: Boolean): AlertMode = when {
        dnd || silent -> AlertMode.NONE
        vibrate -> AlertMode.VIBRATE
        else -> AlertMode.SOUND
    }
}
