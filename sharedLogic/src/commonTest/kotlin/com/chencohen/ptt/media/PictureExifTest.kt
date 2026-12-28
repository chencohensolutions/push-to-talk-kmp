package com.chencohen.ptt.media

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PictureExifTest {
    // As Android's ExifInterface answers them. A made-up place: the Eiffel Tower.
    private val said = mapOf(
        "Make" to "samsung", "Model" to "Galaxy S25", "DateTimeOriginal" to "2026:12:22 02:40:00", "ExposureTime" to "0.016666",
        "FNumber" to "1.8", "ISOSpeedRatings" to "800", "ExposureBiasValue" to "-1/3", "Orientation" to "6", "FocalLength" to "54/10",
        "GPSLatitudeRef" to "N", "GPSLatitude" to "48/1,51/1,3024/100", "GPSLongitudeRef" to "E", "GPSLongitude" to "2/1,17/1,4020/100",
        "GPSAltitude" to "35/1", "GPSAltitudeRef" to "0", "GPSTimeStamp" to "00:40:00", "MakerNote" to "secret", "BodySerialNumber" to "R5CX",
    )

    private fun ByteArray.two(i: Int) = (this[i].toInt() and 255 shl 8) or (this[i + 1].toInt() and 255)
    private fun ByteArray.four(i: Int) = (two(i) shl 16) or two(i + 2)

    /** Where the entry of [tag] is in [table], or null. */
    private fun ByteArray.row(tag: Int, table: Int): Int? = (0 until two(table)).map { table + 2 + 12 * it }.firstOrNull { two(it) == tag }

    private fun ByteArray.ratios(row: Int) = (0 until four(row + 4)).map { four(four(row + 8) + 8 * it) to four(four(row + 8) + 8 * it + 4) }

    @Test
    fun whatTheOriginalSaysIsWrittenAgain() {
        val t = assertNotNull(PictureExif.of(place = true) { said[it] })
        assertEquals("MM", t.decodeToString(0, 2))
        val make = assertNotNull(t.row(0x010F, 8))
        assertEquals("samsung\u0000", t.decodeToString(t.four(make + 8), t.four(make + 8) + t.four(make + 4)))
        val shot = t.four(t.row(0x8769, 8)!! + 8)
        assertEquals(800, t.two(t.row(0x8827, shot)!! + 8))
        assertEquals(listOf(16_666 to 1_000_000), t.ratios(t.row(0x829A, shot)!!))
        assertEquals(listOf(-1 to 3), t.ratios(t.row(0x9204, shot)!!))
        val place = t.four(t.row(0x8825, 8)!! + 8)
        assertEquals(listOf(48 to 1, 51 to 1, 3024 to 100), t.ratios(t.row(2, place)!!))
        assertEquals(3, t.four(t.row(7, place)!! + 4), "a time is hours, minutes and seconds")
        assertNull(t.row(0x0112, 8), "a preview is upright")
        assertNull(t.row(0x927C, shot))
        assertNull(t.row(0xA431, shot))
        for (table in listOf(8, shot, place)) {
            val tags = (0 until t.two(table)).map { t.two(table + 2 + 12 * it) }
            assertEquals(tags.sorted(), tags)
        }
    }

    @Test
    fun withoutAPlaceNoneIsSaid() {
        assertNull(assertNotNull(PictureExif.of(place = false) { said[it] }).row(0x8825, 8))
        assertNull(PictureExif.of(place = true) { null })
        assertNull(PictureExif.of(place = true) { if (it == "FNumber") "nonsense" else null })
    }

    @Test
    fun aJpegXlCarriesIt() {
        val tiff = PictureExif.of(place = true) { said[it] }!!
        val bare = byteArrayOf(0xFF.toByte(), 0x0A, 1, 2, 3)
        val with = JxlBoxes.withExif(bare, tiff)
        assertContentEquals(tiff, JxlBoxes.exif(with))
        assertContentEquals(bare, with.copyOfRange(with.size - bare.size, with.size))
        assertSame(with, JxlBoxes.withExif(with, tiff), "it has one")

        val boxed = with.copyOfRange(0, 32) + with.copyOfRange(with.size - bare.size - 8, with.size)
        assertNull(JxlBoxes.exif(boxed))
        assertContentEquals(with, JxlBoxes.withExif(boxed, tiff))

        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
        assertSame(jpeg, JxlBoxes.withExif(jpeg, tiff))
        assertNull(JxlBoxes.exif(jpeg))
        assertEquals(tiff.size + 12, JxlBoxes.jpegHead(tiff)!!.size)
        assertNull(JxlBoxes.jpegHead(ByteArray(70_000)))
    }

    @Test
    fun aPackedJpegIsKnownFromAnOrdinaryJpegXl() {
        val tiff = PictureExif.of(place = true) { said[it] }!!
        val ordinary = JxlBoxes.withExif(byteArrayOf(0xFF.toByte(), 0x0A, 1, 2, 3), tiff)
        assertFalse(JxlBoxes.fromJpeg(ordinary))
        val packed = ordinary.copyOfRange(0, 32) + byteArrayOf(0, 0, 0, 9, 'j'.code.toByte(), 'b'.code.toByte(), 'r'.code.toByte(), 'd'.code.toByte(), 1) + ordinary.copyOfRange(32, ordinary.size)
        assertTrue(JxlBoxes.fromJpeg(packed))
        assertFalse(JxlBoxes.fromJpeg(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())))
    }
}
