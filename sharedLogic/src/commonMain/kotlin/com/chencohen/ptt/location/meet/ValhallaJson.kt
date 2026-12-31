package com.chencohen.ptt.location.meet

import com.chencohen.ptt.location.TrailPoint
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToLong

/**
 * What the Valhalla route planner is asked and answers, in its JSON: the same whether it runs on the phone or on a
 * server. Nothing here asks it (2026-12-31: where it will run is hen's to choose).
 */
object ValhallaJson {
    /** For its `route`. */
    fun route(from: TrailPoint, to: TrailPoint, by: MoveBy): String = buildJsonObject {
        put("locations", places(listOf(from, to)))
        put("costing", costing(by))
        put("units", "kilometers")
        // The line and the time; no words for the turns.
        put("directions_type", "none")
    }.toString()

    /** For its `sources_to_targets`. */
    fun times(from: List<TrailPoint>, to: List<TrailPoint>, by: MoveBy): String = buildJsonObject {
        put("sources", places(from))
        put("targets", places(to))
        put("costing", costing(by))
        put("units", "kilometers")
    }.toString()

    private fun costing(by: MoveBy) = when (by) {
        MoveBy.WALK -> "pedestrian"
        MoveBy.DRIVE -> "auto"
    }

    private fun places(points: List<TrailPoint>) = buildJsonArray {
        for (p in points) add(buildJsonObject {
            put("lat", p.latitude)
            put("lon", p.longitude)
        })
    }

    /** The answer of `route`; null: it is an error, or none. */
    fun route(answer: String): Route? {
        val trip = read(answer)?.get("trip") as? JsonObject ?: return null
        if ((trip["status"].number() ?: 0.0) != 0.0) return null
        val summary = trip["summary"] as? JsonObject ?: return null
        val seconds = summary["time"].number() ?: return null
        val length = summary["length"].number() ?: return null
        val line = ArrayList<TrailPoint>()
        for (leg in trip["legs"] as? JsonArray ?: return null) {
            val shape = ((leg as? JsonObject)?.get("shape") as? JsonPrimitive)?.contentOrNull ?: return null
            val points = Polyline6.decode(shape) ?: return null
            // A leg begins where the one before ended.
            line += if (line.isNotEmpty() && line.last() == points.firstOrNull()) points.drop(1) else points
        }
        if (line.isEmpty() || seconds < 0 || length < 0) return null
        val miles = (trip["units"] as? JsonPrimitive)?.contentOrNull == "miles"
        return Route(line, length * if (miles) 1609.344 else 1000.0, seconds, roads = true)
    }

    /** The answer of `sources_to_targets`: the seconds, a row for each source, null where there is no way; null: an error. */
    fun times(answer: String): List<List<Double?>>? = when (val table = read(answer)?.get("sources_to_targets")) {
        // Each cell by itself, or (asked for it short) the times alone.
        is JsonArray -> table.map { row -> (row as? JsonArray ?: return null).map { ((it as? JsonObject) ?: return null)["time"].number() } }
        is JsonObject -> (table["durations"] as? JsonArray)?.map { row -> (row as? JsonArray ?: return null).map { it.number() } }
        else -> null
    }

    private fun read(answer: String): JsonObject? = runCatching { Json.parseToJsonElement(answer) as? JsonObject }.getOrNull()

    private fun JsonElement?.number(): Double? = (this as? JsonPrimitive)?.takeIf { it != JsonNull }?.doubleOrNull
}

/** A line as short text: each point as the step from the one before, to a millionth of a degree (Valhalla's `shape`). */
object Polyline6 {
    fun encode(line: List<TrailPoint>): String = buildString {
        var latitude = 0L
        var longitude = 0L
        for (p in line) {
            val la = (p.latitude * 1e6).roundToLong()
            val lo = (p.longitude * 1e6).roundToLong()
            step(la - latitude)
            step(lo - longitude)
            latitude = la
            longitude = lo
        }
    }

    private fun StringBuilder.step(value: Long) {
        var rest = if (value < 0) (value shl 1).inv() else value shl 1
        while (rest >= 0x20) {
            append((((rest and 0x1f) or 0x20) + 63).toInt().toChar())
            rest = rest shr 5
        }
        append((rest + 63).toInt().toChar())
    }

    /** Null: it is no such line, or leaves the earth. */
    fun decode(text: String): List<TrailPoint>? {
        val out = ArrayList<TrailPoint>()
        var i = 0
        var latitude = 0L
        var longitude = 0L
        fun step(): Long? {
            var value = 0L
            var shift = 0
            while (i < text.length && shift <= 30) {
                val part = text[i++].code - 63
                if (part !in 0..63) return null
                value = value or ((part and 0x1f).toLong() shl shift)
                if (part < 0x20) return if (value and 1L == 1L) (value shr 1).inv() else value shr 1
                shift += 5
            }
            return null
        }
        while (i < text.length) {
            latitude += step() ?: return null
            longitude += step() ?: return null
            if (latitude !in -90_000_000..90_000_000 || longitude !in -180_000_000..180_000_000) return null
            out += TrailPoint(latitude / 1e6, longitude / 1e6)
        }
        return out
    }
}
