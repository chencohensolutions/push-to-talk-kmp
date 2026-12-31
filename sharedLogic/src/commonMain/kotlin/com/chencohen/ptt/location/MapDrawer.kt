package com.chencohen.ptt.location

import com.chencohen.ptt.location.meet.MeetHead
import com.chencohen.ptt.location.meet.MeetView
import com.chencohen.ptt.messaging.ChatList
import com.chencohen.ptt.messaging.Contact
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.RowLine
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.talk.live.ChatLive
import kotlin.math.abs

/**
 * The chat as a drawer under its full map (2026-12-31, hen: "in full screen map i want to be able to push voice and even
 * send and read messages", and chose "B. The chat as a drawer"; docs/screens/location.md, "The chat under the map").
 * Folded it is one line and Push; pulled up it is the chat itself, with the map above it. All in dp.
 */
object MapDrawer {
    /** Folded, over the system's bar: Push's own size with its halves, and the grip above it. */
    const val FOLDED = 84f

    /** The grip's strip, at the top in both. */
    const val GRIP = 24f

    /** How much of the screen the pulled up chat has. */
    const val PART = 0.6f

    /** What of the chat stays above the keyboard: the writing box and a few messages. */
    const val OVER_KEYBOARD = 320f

    /** A pull this fast (each second) goes on by itself, wherever it was let go. */
    const val FLING = 500f

    /** The least of the map that is worth the card's line and the buttons over it. */
    const val CARD_ROOM = 110f

    /** The least of the map its faces are fitted into. */
    const val MAP_ROOM = 120f

    /** How high the pulled up drawer is on a screen [height] high, never over the map's title ([top]), with [keyboard] of it covered. */
    fun open(height: Float, top: Float, keyboard: Float): Float =
        minOf(maxOf(height * PART, keyboard + OVER_KEYBOARD), height - top).coerceAtLeast(FOLDED)

    /** How much of it shows, [shown] 0 folded to 1 pulled up. */
    fun visible(folded: Float, open: Float, shown: Float): Float = folded + (open - folded) * shown.coerceIn(0f, 1f)

    /** [shown] after the finger went [up]. */
    fun dragged(shown: Float, up: Float, folded: Float, open: Float): Float =
        if (open <= folded) shown else (shown + up / (open - folded)).coerceIn(0f, 1f)

    /** Let go at [shown], going [up] each second: whether it is pulled up now. */
    fun settles(shown: Float, up: Float): Boolean = if (abs(up) >= FLING) up > 0 else shown >= 0.5f

    /** The chat isn't seen: folded under its open map. What comes is unread until the drawer is pulled up. */
    fun covers(map: Boolean, up: Boolean): Boolean = map && !up

    /** Whether the map still has room for the card's line and the buttons, with [covered] of it under the drawer. */
    fun cardFits(height: Float, top: Float, covered: Float): Boolean = height - top - covered >= CARD_ROOM

    /** What covers the map's bottom, as its faces are fitted over it: a strip is left for them on the smallest screen. */
    fun under(height: Float, top: Float, covered: Float): Float = minOf(covered, height - top - MAP_ROOM).coerceAtLeast(0f)
}

/** The location card over the drawer: whole, or one line while the chat has the room. */
enum class MapCard {
    WHOLE, LINE;

    companion object {
        fun of(up: Boolean): MapCard = if (up) LINE else WHOLE
    }
}

/** The folded drawer: the chat list's [line] for this chat, when its message came ([at], null: it says something else), the unread [badge] (null: none), and whether [push] stands at its end. */
class MapChatLine(val line: RowLine?, val at: Long?, val badge: String?, val push: Boolean) {
    companion object {
        /**
         * [author]: who wrote [last] in a group, as this phone names them. [canPush]: a push can go out here. [showPush]: the
         * chat's Show talk button, which hides Push here too, but never while [pushing].
         */
        fun of(contact: Contact?, group: Group?, last: TextMessage?, author: String?, unread: Int, canPush: Boolean, showPush: Boolean, pushing: Boolean): MapChatLine {
            val line = group?.let { ChatList.line(it, last, author) } ?: contact?.let { ChatList.line(it, last) }
            return MapChatLine(line, line?.last?.at, if (unread > 0) ChatList.badge(unread) else null, pushing || (canPush && showPush))
        }
    }
}

/** The card in one line: "Sharon · 400 m · 38 km/h · ± 8 m"; in a meeting its big words ([meet]), until the last steps to each other. */
data class MapCardLine(
    /** Whom it is about ("" me); null: nobody, the card's big words stand. */
    val user: String?,
    val away: HowFar?,
    /** Null: they don't move, or weren't heard of for a while. */
    val kmh: Int?,
    val exact: HowExact?,
    val meet: MeetHead? = null,
) {
    companion object {
        fun of(view: LocationMapView, meet: MeetView?): MapCardLine {
            if (meet != null && meet.on && meet.nearest == null) return MapCardLine(null, null, null, null, meet.head)
            val user = when (val head = view.head) {
                is MapHead.Toward -> head.user
                is MapHead.Place -> head.user
                else -> null
            } ?: return MapCardLine(null, null, null, null)
            val row = view.people.firstOrNull { it.user == user }
            return MapCardLine(
                user, (view.head as? MapHead.Toward)?.away, (row?.line as? PersonLine.Moving)?.kmh,
                HowExact.of(row?.place ?: view.markers.firstOrNull { it.user == user }?.place),
            )
        }
    }
}

/** What a tap on a location's bubble shows. */
enum class MapOpens {
    /** The map as it is now; when it is on screen already, with that one in its middle. */
    LIVE,

    /** The whole paths of an ended live share. */
    PATHS;

    companion object {
        fun of(location: SharedLocation, now: Long): MapOpens = if (location.wasLive && !location.live(now)) PATHS else LIVE
    }
}

/** Who talks in a chat now, for their faces on its map ("" me): held or hands-free, silenced here or not. [me]: this user, on another phone of mine. */
object MapTalkers {
    fun of(live: ChatLive, me: String): Set<String> =
        live.everyone.mapTo(LinkedHashSet()) { if (it.user == me) "" else it.user }.also { if (live.mine?.live == true) it.add("") }
}
