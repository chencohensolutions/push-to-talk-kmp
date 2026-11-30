package com.chencohen.ptt.talk

/**
 * One mute with a duration (refactor step 7, D10; hen's decision 4: merge). Every way to mute a chat here is
 * [Talk.dismiss] for one of these lengths, kept in [TalkUiState.dismissed] (until when) and read as
 * [com.chencohen.ptt.talk.live.ChatLive.mutedUntil]: the floating bar's Mute toggle, the countdown notification with
 * Undo, the talker's "Dismissed you · 4:12", the room left (`LiveTalk.held`) and urgent pushes still coming through are
 * the same for each. Before, the notification's Mute 1 h was an Android preference of its own the shared code didn't
 * know (no bar toggle, no Undo, the talker not told, its pushes not saved).
 */
enum class MuteLength(val ms: Long) {
    /** Dismiss · 5 min on the playing notification, a volume key while a push plays, the floating bar's Mute. */
    SHORT(CanHearRules.DISMISS_MS),

    /** The playing notification's Mute <name> 1 h. */
    HOUR(60 * 60_000L),
    ;

    companion object {
        /** The longest mute a talker takes from someone's word (TalkDismissContent's seconds): an hour. */
        const val LONGEST_MS = 60 * 60_000L

        /** A talker's word of [seconds] (TalkDismissContent), kept to what any mute here can last. */
        fun heard(seconds: Int): Int = seconds.coerceIn(0, (LONGEST_MS / 1000).toInt())
    }
}
