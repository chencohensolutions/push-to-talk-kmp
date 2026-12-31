package com.chencohen.ptt.location

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * The streets under every map (2026-12-31, hen: "there is no map, integrate open street map"; docs/screens/location.md,
 * "Streets"). The one place that says where they come from: the plan is a map file on our own server instead.
 */
object MapStyle {
    /** OpenStreetMap's standard tiles, as their tile policy writes the address. */
    const val TILES = "https://tile.openstreetmap.org/{z}/{x}/{y}.png"

    /** Said on every map with streets, as their licence asks; and where it leads. */
    const val CREDIT = "© OpenStreetMap"
    const val CREDIT_URL = "https://www.openstreetmap.org/copyright"

    /** The host of [tiles]: the only one a map asks anything of. */
    fun host(tiles: String = TILES): String = tiles.substringAfter("://").substringBefore('/')

    /** How the app names itself to that host, the same for every phone with this version. */
    fun userAgent(version: String): String = "Talk/${version.filter { it in ' '..'~' }} (Android; com.chencohen.ptt)"

    /**
     * MapLibre's style: these pictures and nothing else, with nothing behind them, so Talk's own grid shows wherever one
     * hasn't come. [dark]: the same pictures turned dark: light for dark (the brightness runs backwards), the hues turned
     * back to what they were (water stays blue), a little paler, so land is as dark as the chat's page and names read on it.
     */
    fun json(tiles: String, dark: Boolean): String {
        val paint = if (dark) """"raster-brightness-min":0.95,"raster-brightness-max":0.08,"raster-hue-rotate":180,"raster-saturation":-0.3,"raster-contrast":0,""" else ""
        return """{"version":8,"sources":{"streets":{"type":"raster","tiles":["$tiles"],"tileSize":256,"minzoom":0,"maxzoom":19,"attribution":"$CREDIT"}},""" +
            """"layers":[{"id":"streets","type":"raster","source":"streets","paint":{$paint"raster-fade-duration":200}}]}"""
    }
}

/** When streets are asked for, and when a bubble's picture of them is made anew. Sizes in dp. */
object Streets {
    /** A picture is this much bigger than its bubble on each side: the map can move a little over it. */
    const val SPARE = 16

    /** A bubble's picture is made anew at most this often. */
    const val EVERY_MS = 5_000L

    /** After one that failed (no network). */
    const val RETRY_MS = 30_000L

    private const val MOVED = 8f
    private const val ZOOMED = 0.1

    /** What the streets' map shows under [map]; null: none is asked for ([on] is Settings › Privacy › Street maps). */
    fun camera(on: Boolean, map: PlacesMap, density: Float): MapCamera? = if (on) map.camera(density) else null

    /** Whether [now] is too far from what was [drawn] to be drawn over that picture; null: there is none. */
    fun stale(drawn: MapSight?, now: MapSight, density: Float): Boolean =
        drawn == null || hypot((now.x - drawn.x) * now.world, (now.y - drawn.y) * now.world) > MOVED * density || abs(log2(now.world / drawn.world)) > ZOOMED

    /** How long to wait before the next picture, the last asked for [passedMs] ago; null: none was. */
    fun wait(passedMs: Long?): Long = if (passedMs == null) 0 else (EVERY_MS - passedMs).coerceAtLeast(0)

    /** Pictures with one key are close enough to be the same: half of [MOVED], half of [ZOOMED]. */
    fun key(camera: MapCamera, width: Int, height: Int, dark: Boolean): String {
        val zoom = (camera.zoom / (ZOOMED / 2)).roundToLong()
        val part = PlacesMap.TILE_DP * 2.0.pow(zoom * ZOOMED / 2) / (MOVED / 2)
        return "${(Mercator.x(camera.longitude) * part).roundToLong()},${(Mercator.y(camera.latitude) * part).roundToLong()},$zoom,$width,$height,$dark"
    }
}
