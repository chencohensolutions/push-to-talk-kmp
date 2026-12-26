package com.chencohen.ptt.media

import com.chencohen.ptt.film.FileBytes
import kotlin.test.Test
import kotlin.test.assertEquals

class PlaceEraserTest {
    private fun erased(b: ByteArray): ByteArray {
        val out = b.copyOf()
        PlaceEraser.words(object : FileBytes {
            override val size = b.size.toLong()
            override fun read(at: Long, n: Int) = b.copyOfRange(at.toInt(), minOf(b.size, at.toInt() + n))
        }).forEach { it.bytes.copyInto(out, it.at.toInt()) }
        return out
    }

    private fun erased(s: String) = erased(s.encodeToByteArray()).decodeToString()

    // Made-up places: the Eiffel Tower.
    @Test
    fun thePlaceBecomesZeros() {
        assertEquals("xyz+00.0000+000.0000/ 2026", erased("xyz+48.8584+002.2945/ 2026"))
        assertEquals("-00.0000-000.000000+012.000/", erased("-48.8584-002.294500+012.000/"))
        assertEquals("exif:GPSLatitude=\"00,00.000N\" tiff:Make=\"S25\"", erased("exif:GPSLatitude=\"48,51.504N\" tiff:Make=\"S25\""))
        assertEquals("<exif:GPSLatitude>00,00.000N</exif:GPSLatitude><a>1</a>", erased("<exif:GPSLatitude>48,51.504N</exif:GPSLatitude><a>1</a>"))
    }

    @Test
    fun otherNumbersStay() {
        for (s in listOf("+02:00", "+1.5+2.5", "exif:FNumber=\"18/10\"", "+48.8584", "a+b", "+48.8+002.2")) assertEquals(s, erased(s))
    }

    @Test
    fun oneWhereTwoPiecesMeetIsFound() {
        val b = ByteArray((1 shl 20) + 100)
        "+48.8584+002.2945/".encodeToByteArray().copyInto(b, (1 shl 20) - 7)
        assertEquals("+00.0000+000.0000/", erased(b).decodeToString((1 shl 20) - 7, (1 shl 20) + 11))
    }
}
