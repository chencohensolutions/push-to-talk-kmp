package com.chencohen.ptt.talk

/**
 * Whether a user can hear a push now (2026-11-25, hen: "who can hear you"; the server's docs/messaging.md, "Can
 * hear"). This phone's own, sent to the server as HearState; a contact's, from their Presence.
 */
enum class Hear {
    /** Not said (an older app, or hidden). */
    UNKNOWN,
    /** Talk plays out loud. */
    OK,
    /** The ringer is silent (vibrate still plays, 2026-12-02), or the media volume is at 0 (with Talk volume off): saved for later. */
    SILENT,
    /** Do Not Disturb is on. */
    DND,
    /** In a phone call. */
    IN_CALL,
    /** No device of theirs is connected: they get it later. */
    OFFLINE,
    /**
     * They dismissed this chat's pushes for a while (2026-11-29, hen): saved for them, unless urgent. Never sent as
     * HearState; known from their TalkDismissContent.
     */
    DISMISSED;

    /** It plays out loud there now (unknown counts: an older app plays as before). */
    val hears: Boolean get() = this == OK || this == UNKNOWN

    /**
     * They won't hear a push now: Do Not Disturb, silent, a call, or they dismissed this chat's pushes. Offline or
     * unknown doesn't count: nothing urgent would get through.
     */
    val cant: Boolean get() = this == DND || this == SILENT || this == IN_CALL || this == DISMISSED

    /** The proto's `Hear` (HEAR_UNSPECIFIED 0, OK 1, SILENT 2, DND 3, IN_CALL 4). */
    val proto: Int get() = when (this) {
        OK -> 1
        SILENT -> 2
        DND -> 3
        IN_CALL -> 4
        UNKNOWN, OFFLINE, DISMISSED -> 0
    }

    companion object {
        fun fromProto(value: Int): Hear = when (value) {
            1 -> OK
            2 -> SILENT
            3 -> DND
            4 -> IN_CALL
            else -> UNKNOWN
        }

        /** A contact as their presence shows them: offline, or what their phone said (unknown when it said nothing). */
        fun of(online: Boolean?, said: Hear?): Hear = when {
            online == false -> OFFLINE
            online == null -> UNKNOWN
            else -> said ?: UNKNOWN
        }

        /**
         * This phone's own state from what the platform sees: a call first, then Do Not Disturb, then silence.
         * [mediaMuted]: the media volume is at 0 and Talk volume won't raise it.
         */
        fun of(inCall: Boolean, dnd: Boolean, ringerSilent: Boolean, mediaMuted: Boolean): Hear = when {
            inCall -> IN_CALL
            dnd -> DND
            ringerSilent || mediaMuted -> SILENT
            else -> OK
        }
    }
}

/** What became of a push at its listener, sent back to the talker end to end (TalkHeardContent). */
object HeardStatus {
    /** It plays out loud there now. */
    const val HEARING = 1
    /** Saved: Do Not Disturb. */
    const val SAVED_DND = 2
    /** Saved: the phone is on silent. */
    const val SAVED_SILENT = 3
    /** Saved: they are in a call. */
    const val SAVED_IN_CALL = 4
    /** An urgent push, heard through Do Not Disturb. */
    const val HEARD_URGENT_DND = 5
    /** An urgent push, saved: they don't let urgent pushes from this talker through. */
    const val SAVED_URGENT_NOT_ALLOWED = 6
    /** An urgent push, heard though the phone is on silent. */
    const val HEARD_URGENT_SILENT = 7
    /** Saved: they dismissed this chat's pushes for a while (2026-11-29, hen: "dismiss the incoming voice"). */
    const val SAVED_DISMISSED = 8
    /** An urgent push, heard though they had dismissed this chat's pushes. */
    const val HEARD_URGENT_DISMISSED = 9
    /**
     * Saved: the phone couldn't play it out loud now (2026-11-30: Android muted Talk in the background, after a restart,
     * an update or the app being closed, until it is opened). A loud "pushed to you · tap to play" notice shows there.
     * Older apps skip it (they take only 1 to 9).
     */
    const val SAVED_ASLEEP = 10
    /** Saved: their battery is low, and the talker's phone saves it (2026-11-30, hen: the room isn't joined for it). */
    const val SAVED_LOW_BATTERY = 11
    /** Saved: the talker sent it quietly and the chat wasn't open (2026-12-01, hen: Send quietly). */
    const val SAVED_QUIET = 12
    /**
     * Heard in person: the talker is next to them (talk/Together.kt, 2026-12-10, hen), so their phone didn't play it
     * (no echo); kept there, written out, to play later. Counts as heard.
     */
    const val IN_PERSON = 13

    /** The highest known. */
    const val LAST = IN_PERSON

    /** It reached their ears. */
    fun heard(status: Int): Boolean =
        status == HEARING || status == HEARD_URGENT_DND || status == HEARD_URGENT_SILENT || status == HEARD_URGENT_DISMISSED || status == IN_PERSON
}

/** How a push that came in is to be heard here. */
sealed interface HearDecision {
    /** Out loud, as always. */
    data object Play : HearDecision
    /** Out loud through Do Not Disturb (an urgent push the user lets through for this talker). */
    data object ThroughDnd : HearDecision
    /** Not out loud: kept for later, a silent "Missed push" notification, and [status] back to the talker. */
    data class Save(val status: Int) : HearDecision
}

object CanHearRules {
    /**
     * A push arriving while this phone is [hear] (2026-11-25, hen): out loud only when it can hear; an [urgent] push
     * goes through Do Not Disturb or silence when the user let urgent pushes from its talker through ([allowed]) and
     * the app may open Do Not Disturb ([canOpenDnd]); otherwise it is saved.
     */
    fun decide(hear: Hear, urgent: Boolean, allowed: Boolean, canOpenDnd: Boolean): HearDecision =
        decide(hear, urgent, allowed, canOpenDnd, dismissed = false)

    /**
     * The same, while the user has [dismissed] the push's chat (2026-11-29, hen: "dismissing is for 5 minutes and allow
     * to send urgent voices"): a plain push is saved; an urgent one goes on as any urgent push (Do Not Disturb still
     * needs the talker let through).
     */
    fun decide(hear: Hear, urgent: Boolean, allowed: Boolean, canOpenDnd: Boolean, dismissed: Boolean): HearDecision = when {
        dismissed && !urgent -> HearDecision.Save(HeardStatus.SAVED_DISMISSED)
        else -> decideHear(hear, urgent, allowed, canOpenDnd)
    }

    private fun decideHear(hear: Hear, urgent: Boolean, allowed: Boolean, canOpenDnd: Boolean): HearDecision = when (hear) {
        Hear.OK, Hear.UNKNOWN, Hear.OFFLINE -> HearDecision.Play
        Hear.IN_CALL -> HearDecision.Save(HeardStatus.SAVED_IN_CALL)
        Hear.DISMISSED -> if (urgent) HearDecision.Play else HearDecision.Save(HeardStatus.SAVED_DISMISSED)
        Hear.DND, Hear.SILENT -> when {
            urgent && allowed && (hear == Hear.SILENT || canOpenDnd) -> HearDecision.ThroughDnd
            urgent -> HearDecision.Save(HeardStatus.SAVED_URGENT_NOT_ALLOWED)
            hear == Hear.DND -> HearDecision.Save(HeardStatus.SAVED_DND)
            else -> HearDecision.Save(HeardStatus.SAVED_SILENT)
        }
    }

    /** What a listener told of a push that was saved for later, not heard ([HeardStatus]). */
    val SAVED = setOf(
        HeardStatus.SAVED_DND, HeardStatus.SAVED_SILENT, HeardStatus.SAVED_IN_CALL, HeardStatus.SAVED_URGENT_NOT_ALLOWED,
        HeardStatus.SAVED_DISMISSED, HeardStatus.SAVED_ASLEEP,
        HeardStatus.SAVED_LOW_BATTERY, HeardStatus.SAVED_QUIET,
    )

    /**
     * A listener can't hear my push now: they told it was saved ([status], HeardStatus; 0 nothing told), or, told
     * nothing, their phone says they can't ([hear], [Hear.cant]). Push's side target is then the Urgent bell, and a grey
     * chip under my pill says so (2026-11-26, hen).
     */
    fun cantHear(hear: Hear, status: Int): Boolean = status in SAVED || (status == 0 && hear.cant)

    /**
     * Why they can't hear it, for a badge on a face: what they told of this push ([status]) before what their phone
     * says ([hear]); saved for another reason (asleep, low battery, quiet) is a crossed bell too.
     */
    fun why(hear: Hear, status: Int): Hear = when (status) {
        HeardStatus.SAVED_DND -> Hear.DND
        HeardStatus.SAVED_IN_CALL -> Hear.IN_CALL
        HeardStatus.SAVED_DISMISSED -> Hear.DISMISSED
        in SAVED -> Hear.SILENT
        else -> hear
    }

    /** How long one dismissal lasts (2026-11-29, hen: "dismissing is for 5 minutes"): [MuteLength.SHORT]. */
    const val DISMISS_MS = 5 * 60_000L

    /** A group's "2 of 4 can hear now": how many of [members] (not this user) can hear, and how many there are. */
    fun canHearCount(members: List<Hear>): Pair<Int, Int> = members.count { it.hears } to members.size
}

/**
 * Do Not Disturb, opened for an urgent push the user lets through (Android: with Do Not Disturb access, the
 * interruption filter set to all while it plays, then put back).
 */
interface DndGate {
    /** The app may open it (Android: Do Not Disturb access granted). */
    fun canOpen(): Boolean

    /** Opens it; false when it couldn't. */
    fun open(): Boolean

    /** Puts it back as it was. */
    fun close()
}

/**
 * Each contact's "can hear" as shown (2026-11-27, hen: Sharon's Do Not Disturb badge flickered on and off while her
 * phone kept reconnecting): a contact's first state shows at once; a change shows only once it has held for [holdMs],
 * so a moment offline, or connected before their phone said its state again, doesn't flash the badge.
 */
class SteadyHear(private val holdMs: Long = HOLD_MS) {
    private class Seen(var shown: Hear, var next: Hear?, var since: Long)

    private val seen = mutableMapOf<String, Seen>()

    /** [user]'s state is [hear] now ([now], ms): what shows, and whether a change waits to be [settle]d. */
    fun offer(user: String, hear: Hear, now: Long): Pair<Hear, Boolean> {
        val s = seen[user] ?: return Seen(hear, null, now).also { seen[user] = it }.shown to false
        if (hear == s.shown) {
            s.next = null
        } else if (hear != s.next) {
            s.next = hear
            s.since = now
        }
        return s.shown to (s.next != null)
    }

    /** At [now]: [user]'s waiting change shows if it has held long enough. Their state as shown. */
    fun settle(user: String, now: Long): Hear? {
        val s = seen[user] ?: return null
        val next = s.next
        if (next != null && now - s.since >= holdMs) {
            s.shown = next
            s.next = null
        }
        return s.shown
    }

    fun shown(user: String): Hear? = seen[user]?.shown

    companion object {
        const val HOLD_MS = 2_000L
    }
}
