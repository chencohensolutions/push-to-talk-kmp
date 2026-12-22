package com.chencohen.ptt.film

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * What a photo says about itself (EXIF), for the HEIC files Talk makes: the camera only writes it into its own JPEGs.
 * [taken] is "2026:12:22 02:40:00", [offset] "+02:00", [shutter] nanoseconds, [aperture] the f-number, [focal]
 * millimetres. The place is left out when it isn't known. [turn]: how many degrees clockwise it is turned to be upright; HEIC says it
 * in a field of its own too, but Android's gallery goes by this one (hen, 2026-12-22: "the image rotation is wrong").
 */
class PhotoExif(
    val make: String, val model: String, val taken: String, val offset: String,
    val iso: Int, val shutter: Long, val aperture: Float?, val focal: Float?,
    val latitude: Double?, val longitude: Double?, val turn: Int = 0,
) {
    private class Entry(val tag: Int, val type: Int, val count: Int, val data: ByteArray)

    /** "Exif", two zeros, and a big-endian TIFF block, as HEIC and JPEG both carry it. */
    fun bytes(): ByteArray {
        val shot = listOfNotNull(
            rational(0x829A, listOf(shutter / 1000 to 1_000_000L)),
            aperture?.let { rational(0x829D, listOf((it * 100).roundToLong() to 100L)) },
            short(0x8827, iso.coerceIn(0, 65_535)),
            Entry(0x9000, UNDEFINED, 4, "0232".encodeToByteArray()),
            ascii(0x9003, taken), ascii(0x9004, taken), ascii(0x9010, offset), ascii(0x9011, offset),
            focal?.let { rational(0x920A, listOf((it * 100).roundToLong() to 100L)) },
        )
        val place = if (latitude == null || longitude == null) null else listOf(
            Entry(0, BYTE, 4, byteArrayOf(2, 3, 0, 0)),
            ascii(1, if (latitude < 0) "S" else "N"), rational(2, degrees(latitude)),
            ascii(3, if (longitude < 0) "W" else "E"), rational(4, degrees(longitude)),
        )
        val fixed = listOf(ascii(0x010F, make), ascii(0x0110, model), short(0x0112, when (turn) { 90 -> 6; 180 -> 3; 270 -> 8; else -> 1 }), ascii(0x0132, taken))
        val firstSize = size(fixed) + 12 * (if (place == null) 1 else 2)
        val shotAt = 8 + firstSize
        val placeAt = shotAt + size(shot)
        val first = fixed + listOfNotNull(long(0x8769, shotAt), place?.let { long(0x8825, placeAt) })
        val tiff = "MM".encodeToByteArray() + two(42) + four(8) + table(first, 8) + table(shot, shotAt) + (place?.let { table(it, placeAt) } ?: ByteArray(0))
        return "Exif".encodeToByteArray() + byteArrayOf(0, 0) + tiff
    }

    /** A table of entries at [at]: what doesn't fit in an entry's four bytes follows the table. */
    private fun table(entries: List<Entry>, at: Int): ByteArray {
        var rest = ByteArray(0)
        var rows = two(entries.size)
        val after = at + 2 + 12 * entries.size + 4
        for (e in entries) {
            rows += two(e.tag) + two(e.type) + four(e.count)
            if (e.data.size <= 4) {
                rows += e.data.copyOf(4)
            } else {
                rows += four(after + rest.size)
                rest += even(e.data)
            }
        }
        return rows + four(0) + rest
    }

    private fun size(entries: List<Entry>) = 2 + 12 * entries.size + 4 + entries.sumOf { if (it.data.size <= 4) 0 else even(it.data).size }

    private fun even(data: ByteArray) = if (data.size % 2 == 0) data else data + 0

    private fun ascii(tag: Int, words: String) = (words.encodeToByteArray() + 0).let { Entry(tag, ASCII, it.size, it) }
    private fun short(tag: Int, value: Int) = Entry(tag, SHORT, 1, two(value))
    private fun long(tag: Int, value: Int) = Entry(tag, LONG, 1, four(value))
    private fun rational(tag: Int, parts: List<Pair<Long, Long>>) =
        Entry(tag, RATIONAL, parts.size, parts.fold(ByteArray(0)) { all, (a, b) -> all + four(a.toInt()) + four(b.toInt()) })

    private fun degrees(value: Double): List<Pair<Long, Long>> {
        val parts = (abs(value) * 3600 * 10_000).roundToLong()
        val minute = 60 * 10_000L
        return listOf(parts / (60 * minute) to 1L, parts / minute % 60 to 1L, parts % minute to 10_000L)
    }

    private fun two(value: Int) = byteArrayOf((value shr 8).toByte(), value.toByte())
    private fun four(value: Int) = two(value ushr 16) + two(value)

    private companion object {
        const val BYTE = 1
        const val ASCII = 2
        const val SHORT = 3
        const val LONG = 4
        const val RATIONAL = 5
        const val UNDEFINED = 7
    }
}
