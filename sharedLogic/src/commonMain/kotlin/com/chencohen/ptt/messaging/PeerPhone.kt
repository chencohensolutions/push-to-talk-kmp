@file:OptIn(ExperimentalSerializationApi::class)

package com.chencohen.ptt.messaging

import com.chencohen.ptt.talk.Hear
import com.chencohen.ptt.talk.TalkRoute
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

// How a contact's phone would play my push now, told as I open our chat (2026-12-31, hen: "maybe volume or something? or
// silent mode? or everything helpful"). Their phone answers the invite that opening the chat already sends (Content.warm)
// with its battery (Battery.kt), its Talk volume (PeerVolume.kt) and this, live only and with no push of its own. Presence
// says whether a connected phone can hear; a phone that only woke for the invite is offline again seconds later, and this
// is what stays known of it.

/** What the sender's phone would do with a push from the receiver now ([Content.phone]). */
@Serializable
internal data class PhoneContent(
    /** Whether it can hear ([Hear.proto]); 0: not said (Show when I can't hear is off). */
    @ProtoNumber(1) val hear: Int = 0,
    /** Android won't let Talk sound in the background there now: a push plays late, or waits for a tap. */
    @ProtoNumber(2) val late: Boolean = false,
    /** Where it would play ([TalkRoute.code]); 0: not said (Contacts see where Talk plays is off), or not known. */
    @ProtoNumber(3) val route: Int = 0,
)

/** A contact's phone as it last told it ([PhoneContent]); forgotten after [FRESH_MS], or as they come online again. */
data class PeerPhone(val hear: Hear, val late: Boolean, val route: TalkRoute) {
    companion object {
        /** The invite, and so the answer, goes again every 5 minutes while the chat is open: a minute over that. */
        const val FRESH_MS = 6 * 60_000L
    }
}
