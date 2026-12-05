@file:OptIn(ExperimentalSerializationApi::class)

package com.chencohen.ptt.messaging

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

// Sharing the battery with a contact (2026-11-30, hen: "show the other peer what are my battery status"). Each chat's
// own switch, off by default (its settings page, "Share my battery"). The level goes end to end, inside a message, so
// the server never sees it. The level goes only in answer to an ask (BatteryAskContent: when a contact opens the chat,
// then every minute while it is open; 2026-12-02, hen: "send my battery state only when user requests"), plus a
// message when charging starts or stops ("keep the plug and unplug"), one when sharing is turned on (so the contact's
// phone knows it may ask: only sharers are asked, 2026-12-03), and -1 when sharing is turned off.

/** The sender's battery: [percent] 0..100, or -1 when they stopped sharing it; [charging]. */
@Serializable
internal data class BatteryContent(
    @ProtoNumber(1) val percent: Int = -1,
    @ProtoNumber(2) val charging: Boolean = false,
)

/**
 * Asks for the receiver's battery now (Content.batteryAsk). [queued]: the ask that waits for a phone that is asleep
 * (queued, with a quiet `sync` push), so its answer is queued too and waits for an asker who left meanwhile.
 */
@Serializable
internal data class BatteryAskContent(@ProtoNumber(1) val now: Boolean = true, @ProtoNumber(2) val queued: Boolean = false)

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

    /** While a chat is open and the app in front, its contact's battery is asked for this often (2026-12-01, hen). */
    const val ASK_EVERY_MS = 60_000L

    /**
     * Opening a chat whose header shows their battery sends one ask that waits for their phone to wake (2026-12-05,
     * hen: "i don't want to wake her phone for this but i want her phone to update me the next time her phone wakes",
     * "not more than once in 15 minutes"): no more often than this for each contact.
     */
    const val WAKE_ASK_EVERY_MS = 15 * 60_000L

    /** One contact's asks are answered no more often than this. */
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
