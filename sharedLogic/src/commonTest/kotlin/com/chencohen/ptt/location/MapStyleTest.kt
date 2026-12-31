package com.chencohen.ptt.location

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.floor
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MapStyleTest {
    @Test
    fun theEarthIsLaidFlatAsTheTilesAre() {
        assertEquals(0.0, Mercator.y(Mercator.MOST), 1e-12)
        assertEquals(0.5, Mercator.y(0.0), 1e-12)
        assertEquals(1.0, Mercator.y(-90.0), 1e-9)
        // The edges of zoom 2's and zoom 3's tiles.
        assertEquals(0.25, Mercator.y(66.51326044311186), 1e-12)
        assertEquals(0.375, Mercator.y(40.97989806962013), 1e-12)
        assertEquals(40.97989806962013, Mercator.latitude(0.375), 1e-9)
        // OpenStreetMap's wiki, "Slippy map tilenames": this place is on tile 18/232798/103246.
        val tiles = 2.0.pow(18)
        assertEquals(232798, floor(Mercator.x(139.7006793) * tiles).toInt())
        assertEquals(103246, floor(Mercator.y(35.6590699) * tiles).toInt())
        assertEquals(139.7006793, Mercator.longitude(Mercator.x(139.7006793)), 1e-9)
    }

    @Test
    fun theStreetsShowWhatTheMapShows() {
        for (density in listOf(1f, 2.625f, 3f)) for (north in listOf(0.0, 32.0, 65.0, -45.0)) {
            val places = listOf(Place(north, 34.0), Place(north + 0.02, 34.03))
            val map = PlacesMap(places, 1_000f, 2_000f, margin = 100f, top = 200f, bottom = 600f, least = 100.0)
            val camera = assertNotNull(map.camera(density))
            // As MapLibre draws it: the camera's place in the middle of the view, the earth 512 dp times 2^zoom wide.
            val world = 512.0 * 2.0.pow(camera.zoom) * density
            for (p in places) {
                val at = map.at(p)
                assertEquals(500 + (Mercator.x(p.longitude) - Mercator.x(camera.longitude)) * world, at.x.toDouble(), 0.05)
                assertEquals(1_000 + (Mercator.y(p.latitude) - Mercator.y(camera.latitude)) * world, at.y.toDouble(), 0.05)
            }
            // A metre there is a metre here.
            assertEquals(Geo.metres(places[0], places[0].copy(longitude = 34.01)), 0.01 / 360 * map.sight.world / map.length(1.0), 5.0)
        }
        // Moved by hand, the same.
        val map = PlacesMap(listOf(Place(32.0, 34.0)), 1_000f, 2_000f, margin = 100f, top = 200f, bottom = 600f, least = 100.0)
        val held = map.looking(map.held(300f, 400f, 50f, -80f, 0.25f))
        assertEquals(map.camera(3f)!!.zoom - 2, held.camera(3f)!!.zoom, 1e-9)
    }

    @Test
    fun noStreetsWhereTheyWouldShowSomethingElse() {
        val all = PlacesMap(listOf(Place(70.0, -170.0), Place(-60.0, 170.0)), 1_000f, 2_000f, margin = 100f, top = 200f, bottom = 600f, least = 100.0)
        assertNull(all.camera(3f), "more than the whole earth from top to bottom")
        val map = PlacesMap(listOf(Place(32.0, 34.0)), 1_000f, 2_000f, margin = 100f, top = 200f, bottom = 600f, least = 100.0)
        assertNotNull(Streets.camera(true, map, 3f))
        assertNull(Streets.camera(false, map, 3f), "Street maps is off")
        // A hand can't take it there.
        assertNotNull(map.looking(map.held(500f, 800f, 0f, 1e6f, 1e-6f)).camera(1f))
    }

    @Test
    fun theStyleIsOpenStreetMapsTilesAlone() {
        for (dark in listOf(false, true)) {
            val style = Json.parseToJsonElement(MapStyle.json(MapStyle.TILES, dark)).jsonObject
            val source = style["sources"]!!.jsonObject.values.single().jsonObject
            assertEquals("https://tile.openstreetmap.org/{z}/{x}/{y}.png", source["tiles"]!!.jsonArray.single().jsonPrimitive.content)
            assertEquals("256", source["tileSize"]!!.jsonPrimitive.content)
            assertEquals("19", source["maxzoom"]!!.jsonPrimitive.content)
            val layer = style["layers"]!!.jsonArray.single().jsonObject
            assertEquals("raster", layer["type"]!!.jsonPrimitive.content)
            assertEquals(dark, "raster-hue-rotate" in layer["paint"]!!.jsonObject)
            assertFalse("glyphs" in style || "sprite" in style, "nothing else is asked for")
        }
        assertEquals("tile.openstreetmap.org", MapStyle.host())
        assertEquals("Talk/1.5.4 (Android; com.chencohen.ptt)", MapStyle.userAgent("1.5.4"))
    }

    @Test
    fun aBubblesPictureIsMadeAnewWhenItMoved() {
        val world = 512.0 * 2.0.pow(15) * 3
        val drawn = MapSight(0.6, 0.4, world)
        assertTrue(Streets.stale(null, drawn, 3f))
        assertFalse(Streets.stale(drawn, drawn.copy(x = 0.6 + 20 / world), 3f), "a few points: drawn over the same picture")
        assertTrue(Streets.stale(drawn, drawn.copy(x = 0.6 + 30 / world), 3f))
        assertTrue(Streets.stale(drawn, drawn.copy(world = world * 1.1), 3f))
        assertEquals(0L, Streets.wait(null))
        assertEquals(4_000L, Streets.wait(1_000))
        assertEquals(0L, Streets.wait(9_000))
        // Two that share a key are never too far apart to share the picture.
        val key = { s: MapSight -> Streets.key(MapCamera(s.latitude, s.longitude, kotlin.math.log2(s.world / 1536)), 300, 180, false) }
        for (i in 0..60) for (j in 0..6) {
            val other = drawn.copy(x = 0.6 + i / world, world = world * (1 + j / 100.0))
            if (key(other) == key(drawn)) assertFalse(Streets.stale(drawn, other, 3f), "$i $j")
        }
        assertEquals(key(drawn), key(drawn.copy()))
        assertNotEquals(key(drawn), key(drawn.copy(x = 0.61)))
    }
}
