@file:OptIn(ExperimentalSerializationApi::class)

package com.chencohen.ptt.talk

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

// Together (2026-12-10, hen: "when i near Sharon and i push voice there is echo from her phone. suggest smart way to
// prevent my voice on her phone in a group when we near each other"; chose "Echo catch + quick picker" from Fable's
// mocks, project files near-silence/). Two people next to each other are "together": neither phone plays the other's
// voice, live or as a clip, since each hears the other in person; the push is still kept and written out there, to
// play later. One state for the pair, both ways, in every group the two share; never in their own one-to-one chat
// (2026-12-12, hen: "when i set that sharon is near me in a group i should be able to send her push in the private one
// on one chat": a push there is meant for her, played as always). It is set by hand (Who's with me?) or
// by the echo catch ([EchoCatch]: the talker's own microphone hears its voice come back from a phone nearby), and
// ends when either phone leaves the Wi-Fi it was on when it began, after the time picked, or by hand. Nothing about
// where anyone is leaves a phone: only "together" between the two, end to end.

/** How long "together" lasts, as picked in Who's with me? */
enum class TogetherEnd(val code: Int) {
    /** Until either phone leaves the Wi-Fi it was on (no Wi-Fi, or its name hidden: [TogetherRules.FALLBACK_MS]). */
    WIFI(0),

    /** Two hours. */
    HOURS(1),

    /** Until turned off. */
    OFF(2);

    companion object {
        fun of(code: Int): TogetherEnd = entries.firstOrNull { it.code == code } ?: WIFI
    }
}

/**
 * "Together" told to the other phone: [on] or ended; [minutes] it lasts at most from when it came (0: no time of its
 * own, until a Wi-Fi is left or it is turned off); [wifi]: it ends when a phone leaves its Wi-Fi; [echo]: the talker's
 * phone caught its echo (the other phone says so). [users]: sent through a group (no one-to-one chat between the two),
 * the members it is for; the rest of the group ignore it.
 */
@Serializable
internal data class TogetherContent(
    @ProtoNumber(1) val on: Boolean = false,
    @ProtoNumber(2) val minutes: Int = 0,
    @ProtoNumber(3) val wifi: Boolean = false,
    @ProtoNumber(4) val echo: Boolean = false,
    @ProtoNumber(5) val users: List<String> = emptyList(),
)

/**
 * This phone is together with [user] since [since], until [until] (this phone's clock; 0: no time), while it stays on
 * [wifi] (the Wi-Fi it was on when it began; null: not watched). [echo]: it began by the echo catch.
 */
@Serializable
data class Together(
    val user: String,
    val since: Long,
    val until: Long = 0,
    val wifi: String? = null,
    val echo: Boolean = false,
)

/**
 * A short note in the chat that "together" began or ended for [user] (the echo caught, the other phone set it, a Wi-Fi
 * left). [user] empty: an echo came from one of several phones in [chat], which can't be told apart: the note asks
 * Who's with me? instead.
 */
data class TogetherNote(val user: String, val on: Boolean, val echo: Boolean, val mine: Boolean, val at: Long, val chat: String = "")

object TogetherRules {
    /** Two hours, Who's with me?'s second choice. */
    const val HOURS_MS = 2 * 60 * 60_000L

    /** "We leave this Wi-Fi" on a phone that is on none (outdoors, the car) or can't read its name: two hours then. */
    const val FALLBACK_MS = HOURS_MS

    /** How long the note shows in the chat. */
    const val NOTE_MS = 6_000L

    /** The longest anyone may ask for: a day (a wrong or old app's minutes are kept to it). */
    const val LONGEST_MS = 24 * 60 * 60_000L

    /**
     * The entry for [user] beginning at [now] for [end], on [wifi] (this phone's Wi-Fi now; null: none or hidden):
     * Wi-Fi watched when there is one, else two hours.
     */
    fun begin(user: String, end: TogetherEnd, now: Long, wifi: String?, echo: Boolean = false): Together = when (end) {
        TogetherEnd.WIFI -> if (wifi != null) Together(user, now, 0, wifi, echo) else Together(user, now, now + FALLBACK_MS, null, echo)
        TogetherEnd.HOURS -> Together(user, now, now + HOURS_MS, null, echo)
        TogetherEnd.OFF -> Together(user, now, 0, null, echo)
    }

    /** The same, as the other phone asked for it ([content]), on this phone's own Wi-Fi [wifi]. */
    internal fun taken(user: String, content: TogetherContent, now: Long, wifi: String?): Together {
        val ms = (content.minutes.toLong() * 60_000L).coerceIn(0, LONGEST_MS)
        val byWifi = content.wifi && wifi != null
        // Watching a Wi-Fi this phone isn't on can't end it: the time then, as on the phone that asked.
        val until = if (ms > 0) now + ms else if (content.wifi && wifi == null) now + FALLBACK_MS else 0
        return Together(user, now, until, if (byWifi) wifi else null, content.echo)
    }

    /** What to tell the other phone of [t]: its minutes left from [now], whether a Wi-Fi ends it. */
    internal fun told(t: Together, now: Long): TogetherContent = TogetherContent(
        on = true,
        minutes = if (t.until > 0) ((t.until - now + 59_999) / 60_000).toInt().coerceAtLeast(1) else 0,
        wifi = t.wifi != null,
        echo = t.echo,
    )

    /** Whether [t] still holds at [now] with this phone on [wifiNow] ([wifiHidden]: on a Wi-Fi whose name Android hides). */
    fun holds(t: Together, now: Long, wifiNow: String?, wifiHidden: Boolean): Boolean = when {
        t.until in 1..now -> false
        // Its name hidden now: can't tell, so it holds (its time, if any, still ends it).
        t.wifi != null && wifiHidden -> true
        t.wifi != null -> wifiNow == t.wifi
        else -> true
    }

    /**
     * Whether "together" keeps a voice from playing in [chat]: only in a group (2026-12-12, hen); a one-to-one push is
     * played as always, and its echo isn't listened for.
     */
    fun appliesIn(chat: String): Boolean = com.chencohen.ptt.messaging.Group.idOf(chat) != null

    /** The members of a chat this phone can pick in Who's with me?: [members] without [me]. */
    fun candidates(members: List<String>, me: String): List<String> = members.filter { it != me }.distinct()
}
