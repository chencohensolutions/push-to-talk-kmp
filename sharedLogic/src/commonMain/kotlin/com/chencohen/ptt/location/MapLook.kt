package com.chencohen.ptt.location

import kotlinx.serialization.Serializable

// What a hand chose to see on the live map: whom it keeps in its middle, and whose whole path is drawn.

/** Whom the map keeps in its middle ("" me; null: nobody, it shows everyone or stays where a hand left it). */
object MapFollow {
    /** [user]'s face or row was tapped with [following] in the middle: them now, and everyone again when it was them already. */
    fun tapped(following: String?, user: String): String? = if (user == following) null else user

    /**
     * A finger went [dragged] since the map began to follow or was last pinched: whether that lets go of whom it follows. A
     * pinch only zooms round them, and its last finger slips a little as it is lifted.
     */
    fun letsGo(dragged: Float, slop: Float): Boolean = dragged > slop
}

/**
 * Whose whole path of their live share the map draws (2026-12-31, hen: "i want to see the path on screen without taping on
 * the clock", "toggle user paths"): everyone's ([on]) or nobody's, but for [except] ("" me), who are the other way. One
 * choice for this phone, for every chat.
 */
@Serializable
data class MapPaths(val on: Boolean = true, val except: Set<String> = emptySet()) {
    fun shows(user: String): Boolean = on != (user in except)

    /** [user]'s path the other way. */
    fun toggled(user: String): MapPaths = copy(except = if (user in except) except - user else except + user)

    /** The one button for all of [users], who are on the map: off when every one of them shows, else all on; also for whoever shares later. */
    fun all(users: Collection<String>): MapPaths = MapPaths(on = !users.all(::shows))
}
