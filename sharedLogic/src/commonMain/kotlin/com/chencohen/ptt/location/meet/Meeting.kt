@file:OptIn(ExperimentalSerializationApi::class)

package com.chencohen.ptt.location.meet

import com.chencohen.ptt.location.Place
import com.chencohen.ptt.location.TrailPoint
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.math.roundToInt

/** Why a meeting ended. */
@Serializable
enum class MeetWhy(val code: Int) {
    /** Fewer than two share any more. */
    FEW(0),

    /** Everyone is in one place. */
    TOGETHER(1),

    /** The planner tapped Stop meeting. */
    STOPPED(2);

    companion object {
        fun of(code: Int): MeetWhy = entries.firstOrNull { it.code == code } ?: FEW
    }
}

/**
 * Where a meeting is, from [at] on. Chosen by hand it has [by] ("" me), and the planner leaves it; null: the planner's.
 * [turn] goes up with each choice by hand and each Best point again, so a point the planner worked out meanwhile doesn't undo it.
 */
data class MeetPoint(val at: TrailPoint, val since: Long, val turn: Int, val by: String?, val roads: Boolean) {
    /** Whether it takes [other]'s place, on every phone alike whatever comes first. */
    fun over(other: MeetPoint?, real: (String) -> String): Boolean = other == null || compareValuesBy(this, other, { it.turn }, { it.since }, { it.by?.let(real) ?: "" }) > 0
}

/** Someone's way to the point, as their own phone planned it. */
data class MeetWay(
    val by: MoveBy,
    /** Empty: not come yet. */
    val line: List<TrailPoint>,
    /** Which line it is: when it was planned. */
    val lineAt: Long,
    val roads: Boolean,
    /** What is left of it. */
    val metres: Double,
    val seconds: Double,
    /** When this phone heard so. */
    val heardAt: Long,
) {
    /**
     * What is left of it at [now], between two words of theirs (one each 10 s): less by how far along the line their live [place] is
     * since. Never more than they said; and as they said it when they are off the line, or so far on it that it can't be.
     */
    fun at(place: Place, now: Long): MeetWay {
        if (line.size < 2 || metres <= 0) return this
        val beside = Lines.beside(line, place)?.takeIf { it.off <= OffRoute.FAR_M } ?: return this
        val gone = metres - beside.left
        val most = (now - heardAt + LATE_MS).coerceAtLeast(0) / 1000.0 * (if (by == MoveBy.WALK) FASTEST_WALK else FASTEST_DRIVE)
        return if (gone <= 0 || gone > most) this else copy(metres = beside.left, seconds = seconds * beside.left / metres)
    }

    private companion object {
        // Metres a second.
        const val FASTEST_WALK = 6.0
        const val FASTEST_DRIVE = 60.0

        /** Their word was a little old as it came. */
        const val LATE_MS = 3_000L
    }
}

/** A meeting in a chat, as this phone knows it. Users are as in a share: "" is me. Everyone who shares live there is in it. */
data class Meeting(
    val id: String,
    val chat: String,
    val began: Long,
    /** Who tapped Meet, and the message of their live share: the meeting's lines in the chat are its. */
    val starter: String,
    val share: String,
    /** Whose phone works out the point, and the how manieth that is. */
    val planner: String,
    val term: Int,
    /** That is this phone. */
    val leading: Boolean,
    /** When the planner was last heard from, and whether they were seen sharing since. */
    val heardAt: Long,
    val seen: Boolean = false,
    val point: MeetPoint? = null,
    /** By user. */
    val ways: Map<String, MeetWay> = emptyMap(),
    /** How I move, and whether I said so. */
    val by: MoveBy = MoveBy.WALK,
    val said: Boolean = false,
    /** 0: it goes on. */
    val endedAt: Long = 0,
    val why: MeetWhy = MeetWhy.FEW,
) {
    val on: Boolean get() = endedAt == 0L

    /** This meeting after [from]'s phone said [word], heard at [now]; [real]: a user's id, mine too. */
    internal fun hear(word: Meeting, from: String, now: Long, real: (String) -> String): Meeting {
        if (!on) return this
        var next = this
        // One names only oneself the planner. Two at once: the smaller id, as it would have been chosen.
        if (word.planner == from && (word.term > term || (word.term == term && real(from) < real(planner)))) next = next.copy(planner = from, term = word.term, leading = false, seen = false)
        if (from == next.planner && word.term == next.term && !next.leading) next = next.copy(heardAt = now)
        if (word.point?.over(next.point, real) == true) next = next.copy(point = word.point)
        if (!word.on && from == next.planner && word.term == next.term) next = next.copy(endedAt = word.endedAt, why = word.why)
        return next
    }

    /**
     * Who becomes the planner at [now]: null while the one there is does it. [sharing]: who shares live in the chat,
     * [heard]: those of them whose phone is there. Someone who was never seen sharing may only not have come yet.
     */
    fun next(sharing: Set<String>, heard: Set<String>, now: Long, real: (String) -> String): String? {
        if (!on || leading) return null
        val gone = (seen && planner !in sharing) || now - heardAt > SILENT_MS
        // (Mine and not this phone: it was, and began anew.)
        return if (gone) heard.filter { it != planner || it.isEmpty() }.minByOrNull(real) else null
    }

    companion object {
        /** The planner says that it is there this often, and is given up when it doesn't for so long. */
        const val BEAT_MS = 20_000L
        const val SILENT_MS = 90_000L

        /** The planner looks for a better point this often. */
        const val LOOK_MS = 60_000L

        /** Everyone together this long: it was a meeting. */
        const val TOGETHER_MS = 30_000L

        /** Whether everyone at [places] is within 50 m of everyone else; null: someone's place isn't known now. */
        fun together(places: List<Place?>): Boolean = places.size > 1 && places.indices.all { i ->
            (i + 1 until places.size).all { j ->
                val a = places[i]
                val b = places[j]
                a != null && b != null && com.chencohen.ptt.location.LocationRules.near(a, b) == com.chencohen.ptt.location.Near.SAME
            }
        }

        /** Of two begun at once in one chat, whether [a] is the one that stays: the first, on every phone alike. */
        fun first(a: Meeting, b: Meeting): Boolean = compareValuesBy(a, b, { it.began }, { it.id }) <= 0
    }
}

/** A meeting's lines in the chat, kept with the message of the live share it was begun from ([com.chencohen.ptt.location.SharedLocation.meets]). This phone only. */
@Serializable
data class MeetNote(val id: String, val at: Long, val endedAt: Long = 0, val why: MeetWhy = MeetWhy.FEW)

// What travels inside the ciphertext (messaging/Content.kt).

/**
 * A meeting as its planner has it, or with the point someone chose by hand ([com.chencohen.ptt.messaging.Content.meet]):
 * all of it each time, so one that comes late or twice changes nothing.
 */
@Serializable
internal data class MeetContent(
    @ProtoNumber(1) val id: String = "",
    @ProtoNumber(2) val share: String = "",
    @ProtoNumber(3) val began: Long = 0,
    @ProtoNumber(4) val starter: String = "",
    @ProtoNumber(5) val planner: String = "",
    @ProtoNumber(6) val term: Int = 0,
    /** Degrees times 10^7, since [pointAt] (0: no point yet). */
    @ProtoNumber(7) val latE7: Int = 0,
    @ProtoNumber(8) val lonE7: Int = 0,
    @ProtoNumber(9) val pointAt: Long = 0,
    @ProtoNumber(10) val turn: Int = 0,
    /** Who chose it; empty: the planner's phone. */
    @ProtoNumber(11) val by: String = "",
    @ProtoNumber(12) val roads: Boolean = false,
    @ProtoNumber(13) val endedAt: Long = 0,
    @ProtoNumber(14) val why: Int = 0,
) {
    /** As this phone, [local]'s, keeps it; null: it is none. */
    fun toMeeting(chat: String, now: Long, local: (String) -> String): Meeting? {
        if (id.isEmpty() || id.length > 64 || planner.isEmpty() || began <= 0 || began > now + 60_000) return null
        val point = if (pointAt <= 0 || latE7 !in -900_000_000..900_000_000 || lonE7 !in -1_800_000_000..1_800_000_000) null
        else MeetPoint(TrailPoint(latE7 / 1e7, lonE7 / 1e7), pointAt, turn, by.takeIf { it.isNotEmpty() }?.let(local), roads)
        return Meeting(id, chat, began, local(starter), share, local(planner), term, leading = false, heardAt = now, point = point, endedAt = endedAt.coerceAtLeast(0), why = MeetWhy.of(why))
    }

    companion object {
        fun of(m: Meeting, real: (String) -> String) = MeetContent(
            m.id, m.share, m.began, real(m.starter), real(m.planner), m.term,
            m.point?.let { (it.at.latitude * 1e7).roundToInt() } ?: 0, m.point?.let { (it.at.longitude * 1e7).roundToInt() } ?: 0, m.point?.since ?: 0,
            m.point?.turn ?: 0, m.point?.by?.let(real).orEmpty(), m.point?.roads == true, m.endedAt, m.why.code,
        )
    }
}

/** The sender's way to the point of meeting [id] ([com.chencohen.ptt.messaging.Content.meetWay]). Live only. */
@Serializable
internal data class MeetWayContent(
    @ProtoNumber(1) val id: String = "",
    @ProtoNumber(2) val by: Int = 0,
    /** [Polyline6]; empty: the one told before, planned at [lineAt]. */
    @ProtoNumber(3) val line: String = "",
    @ProtoNumber(4) val lineAt: Long = 0,
    @ProtoNumber(5) val roads: Boolean = false,
    /** Left of it. */
    @ProtoNumber(6) val metres: Int = 0,
    @ProtoNumber(7) val seconds: Int = 0,
) {
    /** After [had], heard at [now]; null: it says nothing that can be. */
    fun toWay(had: MeetWay?, now: Long): MeetWay? {
        if (metres < 0 || seconds < 0 || line.length > LONGEST) return null
        val points = if (line.isEmpty()) null else Polyline6.decode(line) ?: return null
        // Another line that hasn't come: the old one would be wrong.
        val same = had?.takeIf { it.lineAt == lineAt }
        return MeetWay(MoveBy.of(by), points ?: same?.line.orEmpty(), lineAt, roads, metres.toDouble(), seconds.toDouble(), now)
    }

    companion object {
        /** Points of a line that goes: about 5 KB. */
        const val POINTS = 800
        private const val LONGEST = 40_000
    }
}

/** What is kept of meetings with the path of a live share that was in them (PathBook): where the point was and when, and that person's routes. */
@Serializable
data class KeptMeet(@ProtoNumber(1) val id: String = "", @ProtoNumber(2) val points: List<KeptPoint> = emptyList(), @ProtoNumber(3) val routes: List<KeptRoute> = emptyList()) {
    /** With what another phone has of the same. */
    fun with(other: KeptMeet) = KeptMeet(id, (points + other.points).distinctBy { it.since }.sortedBy { it.since }.takeLast(MOST), (routes + other.routes).distinctBy { it.since }.sortedBy { it.since }.takeLast(MOST))

    companion object {
        private const val MOST = 60

        fun merge(a: List<KeptMeet>, b: List<KeptMeet>): List<KeptMeet> = (a + b).filter { it.id.isNotEmpty() }.groupBy { it.id }.map { (_, same) -> same.reduce(KeptMeet::with) }

        /**
         * The flag of the meetings [kept] with a share at [moment]: the last place the point was put by then. Null: there was
         * none. [until]: what was after the share is not its.
         */
        fun flag(kept: List<KeptMeet>, moment: Long, until: Long = Long.MAX_VALUE): TrailPoint? =
            kept.flatMap { it.points }.filter { it.since <= minOf(moment, until) && it.latE7 in -900_000_000..900_000_000 && it.lonE7 in -1_800_000_000..1_800_000_000 }.maxByOrNull { it.since }?.let { TrailPoint(it.latE7 / 1e7, it.lonE7 / 1e7) }
    }
}

@Serializable
data class KeptPoint(@ProtoNumber(1) val latE7: Int = 0, @ProtoNumber(2) val lonE7: Int = 0, @ProtoNumber(3) val since: Long = 0, /** By hand. */ @ProtoNumber(4) val chosen: Boolean = false) {
    companion object {
        fun of(p: MeetPoint) = KeptPoint((p.at.latitude * 1e7).roundToInt(), (p.at.longitude * 1e7).roundToInt(), p.since, p.by != null)
    }
}

/** A route planned at [since]: its line ([Polyline6]) and [MoveBy.code]. */
@Serializable
data class KeptRoute(@ProtoNumber(1) val line: String = "", @ProtoNumber(2) val since: Long = 0, @ProtoNumber(3) val by: Int = 0, @ProtoNumber(4) val roads: Boolean = false)

@Serializable
internal data class KeptMeets(@ProtoNumber(1) val meets: List<KeptMeet> = emptyList())
