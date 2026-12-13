@file:OptIn(ExperimentalSerializationApi::class)

package com.chencohen.ptt.messaging

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

// Seeing a contact's Talk volume in their chat before pushing (2026-12-13, hen: "i want to see the volume at sharon
// phone on the chat, before sending", "only when i enter the chat"). The phone whose chat is entered learns it from
// the ViewingContent that entering already sends, and answers with the volume a push would play at there now
// (TalkVolume.expectedShare: Settings › Talk › Play voice on's volume, or the Talk volume over media), then again
// while the chat stays open if it changes. Only to one-to-one contacts, and only while Settings › Talk › Contacts see
// my Talk volume is on (on by default). The level goes end to end; the server never sees it.

/** The volume a push from the receiver plays at on the sender's phone now, 1 to 100 (TalkHeardContent.percent). */
@Serializable
internal data class VolumeContent(@ProtoNumber(1) val percent: Int = 0)

/** A contact's Talk volume as they last told it ([percent], 1 to 100), and when it came (ms). */
data class PeerVolume(val percent: Int, val at: Long) {
    /** Told recently enough to show in the chat's header. */
    fun fresh(now: Long): Boolean = now - at < VolumeRules.FRESH_MS
}

object VolumeRules {
    /** A level older than this isn't shown: their chat wasn't entered since, or their phone went quiet. */
    const val FRESH_MS = 30 * 60_000L

    /** A volume key held moves the level in steps: told once it rests this long. */
    const val SETTLE_MS = 800L
}
