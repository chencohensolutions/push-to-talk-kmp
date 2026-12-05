@file:OptIn(ExperimentalSerializationApi::class)

package com.chencohen.ptt.messaging

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

// Sharing the battery with a contact (2026-11-30, hen: "show the other peer what are my battery status"). Each chat's
// own switch, off by default (its settings page, "Share my battery"). The level goes end to end, so the server never
// sees it: through the talk room every 5 minutes while both phones are in a one-to-one chat's room, to a contact who
// shows it in their chat header (BatteryWantContent, RoomBattery; 2026-12-05, hen: "move the battery status updates
// to room"), plus a message when charging starts or stops ("keep the plug and unplug"), one when sharing is turned
// on, and -1 when sharing is turned off. No asks are sent any more (from 2026-12-01 to 12-05 the open chat asked every
// minute; older phones still do, and are answered).

/** The sender's battery: [percent] 0..100, or -1 when they stopped sharing it; [charging]. */
@Serializable
internal data class BatteryContent(
    @ProtoNumber(1) val percent: Int = -1,
    @ProtoNumber(2) val charging: Boolean = false,
)

/** Asks for the receiver's battery now (Content.batteryAsk). Sent only by older phones (until 2026-12-05). */
@Serializable
internal data class BatteryAskContent(@ProtoNumber(1) val now: Boolean = true)

/**
 * The sender shows the receiver's battery in their chat's header ([on]), or no longer (2026-12-05, hen): the receiver,
 * where it shares its battery with them, then sends its level through the talk room every 5 minutes while both are in
 * it (RoomBattery). Queued, never a push.
 */
@Serializable
internal data class BatteryWantContent(@ProtoNumber(1) val on: Boolean = false)

/** A contact's battery as they last shared it, and when it came (ms). */
data class PeerBattery(val percent: Int, val charging: Boolean, val at: Long) {
    /** Low enough to show in the chat and to save it (BatteryRules.LOW): 10% or less, not charging. */
    fun low(now: Long): Boolean = percent in 0..BatteryRules.LOW && !charging && now - at < BatteryRules.FRESH_MS
}

object BatteryRules {
    /** "When 10 percent or less" (2026-11-30, hen): the chat shows it, and the phone saves it. */
    const val LOW = 10

    /** A low level older than this isn't trusted any more (it was never told again: the phone went quiet). */
    const val FRESH_MS = 2 * 60 * 60_000L

    /** In a room with someone who wants it, this phone's battery goes through the room this often (RoomBattery). */
    const val ROOM_EVERY_MS = 5 * 60_000L

    /** [BatteryWantContent] goes again with a reading that came by message no more often than this. */
    const val WANT_AGAIN_MS = 60 * 60_000L

    /** One contact's asks (from older phones) are answered no more often than this. */
    const val ANSWER_EVERY_MS = 20_000L

    /**
     * The step [percent] is in, kept with what was told (only charging is compared): tens above [LOW] (the contact page's number stays
     * close), then 10, 5 and each one below 5. Charging is a step of its own.
     */
    fun step(percent: Int, charging: Boolean): String {
        val p = percent.coerceIn(0, 100)
        val bucket = when {
            p > LOW -> (p + 9) / 10 * 10
            p > 5 -> LOW
            p > 0 -> if (p == 5) 5 else p
            else -> 0
        }
        return if (charging) "c$bucket" else "$bucket"
    }

    /** This phone's own battery is low ([LOW] or less, not charging). */
    fun ownLow(percent: Int, charging: Boolean): Boolean = percent in 0..LOW && !charging
}
