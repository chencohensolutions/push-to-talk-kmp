package com.chencohen.ptt.talk

/** Why a push doesn't wake the screen ([PlayingNotice.wakeSkip]); null there: it wakes. */
enum class WakeSkip { SETTING_OFF, SCREEN_ON, DO_NOT_DISTURB, MUTED, LOW_BATTERY }

/** What a push playing off screen does to the screen ([PlayingNotice.screen]). */
enum class PlayingScreen {
    /** Open the chat over the lock screen, the screen turned on (Open Talk when someone talks to me). */
    WAKE,

    /** The screen stays off: a silent record, no heads-up. */
    DARK,

    /** Nothing changes. */
    AS_IS,
}

/** The playing notification's channel: [ALERT] heads-up, or [RECORD], a quiet record in the shade. */
enum class PlayingChannel { ALERT, RECORD }

/**
 * The playing notification's rules (refactor step 8, second sweep: Android's TalkNotices decided them in place; iOS will
 * need its own notification with the same rules). Only video wakes the screen (2026-11-23, hen: "if it's only voice
 * PTT, the screen should stay off"); a voice push that turns into video wakes it then.
 */
object PlayingNotice {
    /** Under this battery level, not charging: low (Don't turn the screen on when battery is low). */
    const val LOW_BATTERY = 20

    fun lowBattery(level: Int, charging: Boolean): Boolean = level in 0 until LOW_BATTERY && !charging

    /**
     * Whether a push in a chat may wake the screen, and why not: Open Talk when someone talks to me off ([openOnTalk]),
     * the screen on ([interactive]: in use, even on the lock screen, the heads-up is enough, hen), Do Not Disturb
     * ([filter], [NoticeRules.doNotDisturb]), the chat muted, or the battery low with [lowBatteryNoWake] on.
     */
    fun wakeSkip(openOnTalk: Boolean, interactive: Boolean, filter: Int, muted: Boolean, lowBatteryNoWake: Boolean, lowBattery: Boolean): WakeSkip? = when {
        !openOnTalk -> WakeSkip.SETTING_OFF
        interactive -> WakeSkip.SCREEN_ON
        NoticeRules.doNotDisturb(filter) -> WakeSkip.DO_NOT_DISTURB
        muted -> WakeSkip.MUTED
        lowBatteryNoWake && lowBattery -> WakeSkip.LOW_BATTERY
        else -> null
    }

    /**
     * What the push [clip] does to the screen: wake it once per push ([wokeFor], the push it last woke for) when it is
     * [live] video and [wakes] (asked only then); else, with the screen off ([asleep]), it stays dark.
     */
    fun screen(live: Boolean, clip: String?, wokeFor: String?, video: Boolean, asleep: Boolean, wakes: () -> Boolean): PlayingScreen = when {
        live && clip != wokeFor && video && wakes() -> PlayingScreen.WAKE
        live && asleep && clip != wokeFor -> PlayingScreen.DARK
        else -> PlayingScreen.AS_IS
    }

    /** Woken for it ([quiet]): nothing over the video while it plays [live]. */
    fun hidden(live: Boolean, quiet: Boolean): Boolean = live && quiet

    /**
     * A quiet record after a woken push ([quiet], no longer [live]), for a push that came while the screen stayed off
     * ([dark]), or one the floating window or the open chat shows already ([shownElsewhere], 2026-11-23, hen: "when
     * video is pushed I can still see the notification"); else a heads-up.
     */
    fun channel(live: Boolean, quiet: Boolean, dark: Boolean, shownElsewhere: Boolean): PlayingChannel =
        if ((!live && quiet) || dark || shownElsewhere) PlayingChannel.RECORD else PlayingChannel.ALERT

    /**
     * A volume key mutes someone's push while it plays off screen (2026-11-29, hen): [playing] from someone but me
     * ([me]), the app not on screen, the chat not muted already (an urgent push of it coming through can't be muted
     * twice).
     */
    fun volumeKeyMutes(playing: NowPlaying?, me: String?, onScreen: Boolean, muted: Boolean): Boolean =
        playing != null && playing.from != me && !onScreen && !muted
}
