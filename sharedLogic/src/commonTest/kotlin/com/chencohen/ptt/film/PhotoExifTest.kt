package com.chencohen.ptt.film

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PhotoExifTest {
    // A made-up place: the Eiffel Tower, and one south and west of zero.
    private fun exif(latitude: Double?, longitude: Double?, turn: Int = 0) =
        PhotoExif("samsung", "SM-S931B", "2026:12:22 02:40:00", "+02:00", 800, 16_666_667, 1.8f, 5.4f, latitude, longitude, turn).bytes()

    private fun ByteArray.at(tag: Int, table: Int): Int {
        val t = 6
        fun two(i: Int) = (this[t + i].toInt() and 255 shl 8) or (this[t + i + 1].toInt() and 255)
        fun four(i: Int) = (two(i) shl 16) or two(i + 2)
        repeat(two(table)) { n ->
            val row = table + 2 + 12 * n
            if (two(row) == tag) return if (two(row + 2) == 3) two(row + 8) else four(row + 8)
        }
        return -1
    }

    @Test
    fun itIsATiffBlockWithItsTables() {
        val e = exif(48.8584, 2.2945)
        assertEquals("Exif", e.decodeToString(0, 4))
        assertEquals("MM", e.decodeToString(6, 8))
        assertEquals(800, e.at(0x8827, e.at(0x8769, 8)))
        val place = e.at(0x8825, 8)
        val latitude = e.at(2, place)
        // 48 degrees, 51 minutes, 30.24 seconds.
        assertEquals(listOf(48, 51), listOf(0, 8).map { e[6 + latitude + it + 3].toInt() })
        assertTrue(e.at(2, place) + 24 <= e.size - 6)
    }

    @Test
    fun itSaysWhichWayIsUp() {
        assertEquals(listOf(1, 6, 3, 8), listOf(0, 90, 180, 270).map { exif(null, null, it).at(0x0112, 8) })
    }

    @Test
    fun withoutAPlaceThereIsNoPlace() {
        assertEquals(-1, exif(null, 2.0).at(0x8825, 8))
    }
}
