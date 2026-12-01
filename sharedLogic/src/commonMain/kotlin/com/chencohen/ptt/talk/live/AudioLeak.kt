package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.TalkPhase
import com.chencohen.ptt.talk.TalkUiState

// The second check on "transmit only while the UI shows live" (2026-12-01, hen). The talk room's first watchdog trusts
// the transport's own "my microphone is live" flags; when a hung camera held the mute back, they stayed set, and the
// microphone sent for minutes with nothing live on the screen. This one asks only what the screens draw.

/** My voice is shown going out somewhere now: a push of mine the screens draw as live, or the room call's microphone. */
val TalkUiState.micShownLive: Boolean
    get() {
        if (roomCall?.microphone == true) return true
        val pressed = own?.takeIf { it.phase == TalkPhase.TALKING || it.phase == TalkPhase.REQUESTING }
        return (runs.keys + listOfNotNull(pressed?.chat)).any { chat ->
            MyPush.of(runs[chat], pressed?.takeIf { it.chat == chat }, false)?.live == true
        }
    }

/** The watchdog's rule: the room's outgoing audio grew while the screens have shown nothing live for a while. */
object AudioLeak {
    /** How long after the screens last showed me live it may still send (a stop's tail, and the look's own spacing). */
    const val GRACE_MS = 2_500L

    /** [sent]: audio left since the last look; [msSinceShownLive]: 0 while shown live now. */
    fun leaked(sent: Boolean, msSinceShownLive: Long): Boolean = sent && msSinceShownLive > GRACE_MS
}
