@file:OptIn(ExperimentalSerializationApi::class)

package com.chencohen.ptt.messaging

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

// Home and driving (2026-12-05, hen: "i want to be able to see if the other recipient is at home or driving", and "i
// don't want to be able to know his location, just his status"). The phone knows it by itself: Driving while Android
// Auto is connected (only that: "for driving use only when android auto is connected or disconnected"), Home while it
// is on the Wi-Fi this user marked as home (Settings › Status). Only the word and since when go to a contact, end to
// end, inside a message (queued, never a push): no location and no Wi-Fi name ever leave the phone. Each contact has
// two switches of their own, Share when I'm home and Share when I'm driving, off by default, on their page and in the
// chat's options drawer.

/** What a contact is now, as they share it. */
enum class StatusKind(val code: Int) {
    NONE(0), HOME(1), DRIVING(2);

    companion object {
        fun of(code: Int): StatusKind = entries.firstOrNull { it.code == code } ?: NONE
    }
}

/** The sender's status to this chat now: [kind] ([StatusKind.code]; 0: nothing to show, or they stopped sharing), since [since] (ms, their clock). */
@Serializable
internal data class StatusContent(
    @ProtoNumber(1) val kind: Int = 0,
    @ProtoNumber(2) val since: Long = 0,
)

/** A contact's status as they last shared it: [kind] since [since] (their clock), told at [at] (this phone's clock). */
data class PeerStatus(val kind: StatusKind, val since: Long, val at: Long) {
    val driving: Boolean get() = kind == StatusKind.DRIVING
    val home: Boolean get() = kind == StatusKind.HOME
}

/** This phone's own status, as Settings › Status shows it. */
data class OwnStatus(
    /** The Wi-Fi this phone is on now, by name; null: none, or Android hides its name (no location permission). */
    val wifiNow: String?,
    /** Whether this phone is on a Wi-Fi now whose name is hidden (Settings › Status asks for the permission then). */
    val wifiHidden: Boolean,
    /** Since when it is home (ms); 0: not home. */
    val homeSince: Long,
    /** Since when Android Auto is connected (ms); 0: not driving. */
    val drivingSince: Long,
)

object StatusRules {
    /**
     * A Driving told this long ago without a word since isn't shown (the phone died or was closed in the car, so the
     * end never came). Home has no such end: a phone left at home overnight is still home.
     */
    const val DRIVING_STALE_MS = 6 * 60 * 60_000L

    /** The mark kept for a chat told that nothing is to be shown. */
    const val NOTHING = "0"

    /**
     * What [chat] is to be told now: Driving where driving is shared with them (Driving wins: you drove off), else
     * Home where home is shared with them, else nothing. [homeSince] and [drivingSince] are 0 when not.
     */
    internal fun toldTo(chat: String, homeShare: Set<String>, drivingShare: Set<String>, homeSince: Long, drivingSince: Long): StatusContent = when {
        drivingSince > 0 && chat in drivingShare -> StatusContent(StatusKind.DRIVING.code, drivingSince)
        homeSince > 0 && chat in homeShare -> StatusContent(StatusKind.HOME.code, homeSince)
        else -> StatusContent()
    }

    /** The mark kept for what a chat was told ([PttSettings.statusTold]), to tell it again only when it changes. */
    internal fun mark(content: StatusContent): String =
        if (content.kind == 0) NOTHING else "${content.kind}:${content.since}"

    /** [status] as the chat shows it at [now]; null: nothing to show. */
    fun shown(status: PeerStatus?, now: Long): PeerStatus? = status?.takeIf {
        it.kind != StatusKind.NONE && !(it.driving && now - it.at >= DRIVING_STALE_MS)
    }

    /** Whether [ssid] is the home Wi-Fi [home] (Android's names come in quotes; letters' case kept, as Wi-Fi does). */
    fun isHome(ssid: String?, home: String): Boolean {
        val name = ssid?.let { clean(it) } ?: return false
        return home.isNotEmpty() && name == home
    }

    /** A Wi-Fi's name as Android gives it, without its quotes; null for Android's hidden name. */
    fun clean(ssid: String): String? {
        val s = ssid.removeSurrounding("\"")
        return s.takeIf { it.isNotEmpty() && s != HIDDEN_SSID }
    }

    /** Android's name for a Wi-Fi whose name it hides from an app without location permission. */
    const val HIDDEN_SSID = "<unknown ssid>"
}
