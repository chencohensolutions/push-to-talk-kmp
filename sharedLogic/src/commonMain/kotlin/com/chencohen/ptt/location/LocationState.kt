package com.chencohen.ptt.location

/** One share that is live now, anyone's: the last place of it, which moves each second while watched. */
data class LiveShare(
    /** Its message. */
    val id: String,
    val chat: String,
    /** Whose ("" mine, from this phone or another of mine). */
    val user: String,
    val place: Place,
    val until: Long,
    val since: Long,
    val trail: List<TrailPoint>,
    /** When this phone got [place]. */
    val heardAt: Long,
) {
    val mine: Boolean get() = user.isEmpty()
}

/** What someone's phone said of how close they are ([Near]), and when. */
data class NearSaid(val near: Near, val at: Long)

/** My live share in a chat, from this phone. */
data class MyShare(
    val id: String,
    val chat: String,
    val since: Long,
    val until: Long,
    /** Since when we have been in the same place; 0: we aren't, or its switch is off. */
    val sameSince: Long = 0,
    /** Keep going was tapped: being in the same place doesn't stop this share any more; one until we are together, not till we parted. */
    val keepGoing: Boolean = false,
    /** Who doesn't share here but whose phone says how close they are. */
    val near: Map<String, NearSaid> = emptyMap(),
    /** What ends it; [until] is only the ceiling unless that is its time. */
    val ends: ShareEnd = ShareEnd.TIME,
) {
    /** When it stops by itself for being in the same place; 0: it won't now. */
    val stopsAt: Long get() = if (sameSince > 0 && !keepGoing) sameSince + LocationRules.MET_MS else 0L

    /** Whose phone says at [now] how close they are; one not heard for [LocationRules.FRESH_MS] says nothing any more. */
    fun reports(now: Long): Map<String, Near> = near.filterValues { now - it.at <= LocationRules.FRESH_MS }.mapValues { it.value.near }
}

/**
 * How often this phone's place is needed now ([everyMs]; 0: not at all); [back]: with nothing of Talk's on screen and no share of mine, which only "all the time" allows;
 * [rest]: I share and stand still, so at low power, with the phone's motion sensor telling [LocationSharing.moves];
 * [coarse]: in the back, far from everyone who shares, so at low power too, but with no motion sensor: they may come to me.
 */
data class PlaceNeed(val everyMs: Long = 0, val back: Boolean = false, val rest: Boolean = false, val coarse: Boolean = false)

/** A live share's way on the open map; [anchor]: the point in it that stays when more comes before it, the place of time [from]. */
data class DrawnWay(val points: List<TrailPoint>, val anchor: Int, val from: Long)

/** Everything about locations that changes by the second, beside the messages that keep them. Times are the server's clock's. */
data class LocationState(
    /** The live shares, by their message. */
    val shares: Map<String, LiveShare> = emptyMap(),
    /** Mine from this phone, by chat. */
    val mine: Map<String, MyShare> = emptyMap(),
    /** Where this phone is, when it may know. */
    val here: Place? = null,
    /** The chats a location is being found and sent in. */
    val finding: Set<String> = emptySet(),
    /** My locations just sent, which a better place still replaces ([LocationRules.SHARPEN_MS]), by message. */
    val sharpening: Set<String> = emptySet(),
    /** The chat whose map is open here. */
    val map: String? = null,
    /** The ways of the live shares on the map open here, out of their whole paths; without one, or with it turned off ([MapPaths]), [LiveShare.trail] is drawn. */
    val ways: Map<String, DrawnWay> = emptyMap(),
    /** The whole paths of the shares a map shows here, by message ([LocationSharing.showPaths]). */
    val paths: Map<String, List<Place>> = emptyMap(),
    /** How many times more of a share's path came from the phone that made it, by message: an ended bubble is drawn anew then. */
    val pathsCame: Map<String, Int> = emptyMap(),
    /** What is kept of meetings with each of [paths]. */
    val pathMeets: Map<String, List<com.chencohen.ptt.location.meet.KeptMeet>> = emptyMap(),
    /** The chats' meetings, by chat; one that is over stays a minute (location/meet). */
    val meets: Map<String, com.chencohen.ptt.location.meet.Meeting> = emptyMap(),
    val need: PlaceNeed = PlaceNeed(),
    /** The server's clock less this phone's: what "now" is here. */
    val clock: Long = 0,
) {
    /** Where I am, unless it is too old to go by at [now]. */
    fun hereNow(now: Long): Place? = here?.takeIf { now - it.at < LocationRules.KNOWN_FRESH_MS }

    /** Where I am, to say how far a location that isn't live is ([LocationRules.BESIDE_MS]). */
    fun hereBeside(now: Long): Place? = here?.takeIf { now - it.at < LocationRules.BESIDE_MS }

    /** This phone's place is read for something of mine, which goes on with the app off the screen too: Android asks for a notification then. */
    val reads: Boolean get() = mine.isNotEmpty() || finding.isNotEmpty() || sharpening.isNotEmpty()

    /** The others who share live in [chat], the first to begin first. */
    fun others(chat: String, now: Long): List<LiveShare> = shares.values.filter { it.chat == chat && !it.mine && it.until > now }.sortedWith(compareBy({ it.since }, { it.id }))
}

/** What became of a tap on Location. */
enum class LocationSend {
    SENT,

    /** I share live there already: its sheet opens instead. */
    LIVE_ALREADY,

    /** No place was found in time. */
    NOT_FOUND,

    /** Nobody to send to there, or one is on its way. */
    NOT_SENT,
}
