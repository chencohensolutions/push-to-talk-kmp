package com.chencohen.ptt.talk.live

/**
 * What a chat's screen does with my hands-free run as it goes off the screen (2026-11-27, hen: leaving a live chat keeps
 * hands-free sending, drawn in the floating window; docs/screens/conversation.md, "Leaving the chat"). The run is my
 * push's shared store's (PushRuns): a screen only decides whether leaving it ends the run.
 */
enum class HandsFreeLeave {
    /**
     * It goes on, drawn by the floating window (FloatingStore), or inside the app by the call at the top of every
     * screen (CallOfLive; 2026-12-09, hen: the call stays on over other chats and the Talk home screen).
     */
    GOES_ON,
    /** It goes on, still this screen's to hand on later (the app went to the back but the window can't show). */
    STAYS_HERE,
    /** Leaving ends it (no case left since 2026-12-09: the app's own screens draw it; kept for the screens' log). */
    ENDS;

    companion object {
        /**
         * [heldHere]: this screen holds the run (locked it, or showed it when it came on screen). [floatingChat]: the
         * screen is the floating chat over other apps; it is itself part of the floating window, so leaving it (closed,
         * or opened into the app's own chat) never ends the run (2026-11-30: opening the full chat from the floating chat
         * stopped hands-free). [floatingMayShow]: the setting, the permission, the screen on and unlocked. [appLeft]:
         * the app went to the back with the chat still open (else the chat itself closed, inside the app: the call at the
         * top of the next screen draws the run, so it goes on). Null: nothing to decide.
         */
        fun of(handsFree: Boolean, heldHere: Boolean, floatingChat: Boolean, floatingMayShow: Boolean, appLeft: Boolean): HandsFreeLeave? = when {
            !handsFree || !heldHere -> null
            floatingChat || floatingMayShow -> GOES_ON
            appLeft -> STAYS_HERE
            else -> GOES_ON
        }
    }
}
