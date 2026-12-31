package com.chencohen.ptt.location

import com.chencohen.ptt.settings.PttSettings
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MapLookTest {
    @Test
    fun aTapFollowsAndTheSameTapGoesBackToEveryone() {
        assertEquals("dana", MapFollow.tapped(null, "dana"))
        assertEquals("", MapFollow.tapped("dana", ""), "me, instead")
        assertNull(MapFollow.tapped("", ""))
        assertNull(MapFollow.tapped("dana", "dana"))
        assertFalse(MapFollow.letsGo(20f, 24f), "a finger lifted after a pinch")
        assertTrue(MapFollow.letsGo(25f, 24f))
    }

    @Test
    fun whoIsFollowedStaysInTheMiddleAtTheSameZoom() {
        val map = PlacesMap(listOf(spot(0.0), spot(500.0)), 400f, 800f, 20f, top = 100f, bottom = 300f, least = 100.0)
        for (metres in listOf(0.0, 500.0, 5_000.0)) {
            val sight = map.centring(spot(metres))
            assertEquals(map.sight.world, sight.world)
            val at = map.looking(sight).at(spot(metres))
            assertTrue(abs(at.x - 200f) < 0.5f && abs(at.y - 300f) < 0.5f, "in the middle of what the card and the title leave: $at")
        }
        // Zoomed by hand meanwhile: that zoom.
        val near = map.looking(map.held(200f, 300f, 0f, 0f, 4f))
        assertEquals(near.sight.world, near.centring(spot(500.0)).world)
        // Nothing beyond the earth's top, for the streets' sake.
        val north = near.centring(Place(85.05, 0.0))
        assertTrue(near.looking(north).view.y - 400 / north.world >= -1e-9)
    }

    @Test
    fun pathsAreOnUntilTurnedOffForOneOrForAll() {
        val all = MapPaths()
        assertTrue(all.shows("dana") && all.shows(""))
        val some = all.toggled("dana")
        assertTrue(!some.shows("dana") && some.shows("noa"))
        assertEquals(all, some.toggled("dana"))
        // The button: some off, so all on; then all off, whoever comes later too; and one on again alone.
        assertEquals(MapPaths(), some.all(listOf("dana", "noa")))
        val none = MapPaths().all(listOf("dana", "noa"))
        assertFalse(none.shows("dana") || none.shows("tal"))
        assertTrue(none.toggled("").let { it.shows("") && !it.shows("dana") })
        assertEquals(MapPaths(on = false), some.all(listOf("noa")), "only who is on the map counts")
    }

    @Test
    fun pathsAreRememberedOnThisPhone() {
        val prefs = PlacePrefs()
        assertEquals(MapPaths(), PttSettings(prefs).locationPaths)
        PttSettings(prefs).locationPaths = MapPaths().toggled("")
        assertEquals(setOf(""), PttSettings(prefs).locationPaths.except)
        prefs.values["location_paths"] = "?"
        assertEquals(MapPaths(), PttSettings(prefs).locationPaths)
    }
}
