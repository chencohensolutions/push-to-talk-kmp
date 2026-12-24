package com.chencohen.ptt.film

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveMp4Test {
    // An H.265 Main 10 encoder's first bytes (x265, 320 x 568).
    private val said = hex(
        "0000000140010c01ffff02200000030090000003000003003f928090" + "00000001" + "42010102200000030090000003000003003fa00a08023936592a4932bc05a848904820000003002000000303c1" +
            "00000001" + "4401c172b46240",
    )

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

    private fun film(place: FilmPlace? = null) =
        LiveMp4(LiveMp4.Picture(320, 568, said, hdr = true), LiveMp4.Sound(48_000, 2, 256_000, byteArrayOf(0x11, 0x90.toByte())), places = true, place = place)

    // One slice of a picture: a key picture's (kind 19) or another's (1).
    private fun picture(key: Boolean, vararg inside: Int) = byteArrayOf(0, 0, 0, 1, (if (key) 38 else 2).toByte(), 1) + inside.map { it.toByte() }

    private fun long(b: ByteArray, at: Int) = (0 until 4).fold(0) { v, i -> (v shl 8) or (b[at + i].toInt() and 0xff) }

    /** The boxes from [at] on: their names, and where each one's inside begins and ends. */
    private fun boxes(b: ByteArray, at: Int = 0, end: Int = b.size): List<Triple<String, Int, Int>> {
        val out = ArrayList<Triple<String, Int, Int>>()
        var i = at
        while (i < end) {
            val size = long(b, i)
            out += Triple((4 until 8).map { (b[i + it].toInt() and 0xff).toChar() }.joinToString(""), i + 8, i + size)
            i += size
        }
        assertEquals(end, i, "the boxes fill their box")
        return out
    }

    @Test
    fun theHeaderSaysWhatTheEncoderMakes() {
        // As ffmpeg writes it for the same stream.
        assertContentEquals(hex("0102200000009000000000003ff000fcfdfafa00000f03"), HevcParts(said).record().copyOf(23))
        val header = film(FilmPlace(-32.08531, 34.78179)).header()
        val all = boxes(header)
        assertEquals(listOf("ftyp", "moov"), all.map { it.first })
        assertEquals(listOf("mvhd", "trak", "trak", "trak", "mvex", "udta"), boxes(header, all[1].second, all[1].third).map { it.first })
        assertTrue("-32.0853+034.7818/" in header.map { (it.toInt() and 0xff).toChar() }.joinToString(""))
        assertEquals(header.size, film(FilmPlace(-32.08531, 34.78179)).header(3_600_000).size, "the length can be filled in later")
    }

    @Test
    fun aPictureLosesItsStartCodesAndWhatTheHeaderHas() {
        assertContentEquals(byteArrayOf(0, 0, 0, 4, 38, 1, 5, 6, 0, 0, 0, 3, 38, 1, 7), HevcParts.picture(said + picture(true, 5, 6) + byteArrayOf(0, 0, 1, 38, 1, 7)))
    }

    @Test
    fun eachFragmentStartsWithAKeyPictureAndSaysWhereItsPartsLie() {
        val film = film()
        assertNull(film.picture(picture(false, 1), 0, false), "nothing before a key picture")
        assertNull(film.end())
        film.place(FilmPlaceTrack.sample(null), 0)
        film.sound(byteArrayOf(50, 51), 0)
        assertNull(film.picture(picture(true, 1), 0, true))
        film.sound(byteArrayOf(52), 21_333)
        assertNull(film.picture(picture(false, 2), 33_333, false))
        assertNull(film.picture(picture(true, 3), 66_667, true), "too soon for a fragment of its own")
        film.sound(byteArrayOf(53), 1_010_000)
        val first = assertNotNull(film.picture(picture(true, 4), 1_000_000, true))
        assertEquals(listOf(0L, 1000L, 0L), listOf(first.atMs, first.lastsMs, first.number.toLong()))

        val b = first.bytes
        val (moof, mdat) = boxes(b).also { all -> assertEquals(listOf("moof", "mdat"), all.map { it.first }) }
        val trafs = boxes(b, moof.second, moof.third).drop(1).map { boxes(b, it.second, it.third).associateBy { box -> box.first } }
        assertEquals(listOf(2, 3, 1), trafs.map { long(b, it.getValue("tfhd").second + 4) }, "sound, places, pictures")
        val runs = trafs.map { it.getValue("trun").second }
        assertEquals(listOf(2, 1, 3), runs.map { long(b, it + 4) })
        val at = runs.map { long(b, it + 8) }
        assertEquals(mdat.second, at[0])
        assertEquals(50, b[at[0]])
        assertEquals(at[0] + 3 + 60, at[2])
        assertContentEquals(byteArrayOf(0, 0, 0, 3, 38, 1, 1), b.copyOfRange(at[2], at[2] + 7))
        // 0.933 s for the last picture, which stays until the next fragment's first.
        assertEquals(84_000, long(b, runs[2] + 12 + 2 * 12))

        val rest = assertNotNull(film.end())
        assertEquals(1000L, rest.atMs)
        // The sound that ran ahead is in the fragment of its own time.
        assertEquals(53, rest.bytes[boxes(rest.bytes)[1].second])
        assertNull(film.end())
    }

    @Test
    fun aFifthOfASecondGoesAtOnceAndAKeyPictureAlwaysBeginsOne() {
        val film = film()
        // 30 pictures a second, a key picture each second.
        val parts = (0..70).mapNotNull { film.picture(picture(it % 30 == 0, it), it * 33_333L, it % 30 == 0) }
        assertEquals(listOf(true, false, false, false, false), parts.take(5).map { it.starts })
        assertEquals(listOf(0L, 999L, 1999L), parts.filter { it.starts }.map { it.atMs })
        assertTrue(parts.all { it.lastsMs <= 200 }, "${parts.map { it.lastsMs }}")
        parts.zipWithNext { a, b -> assertTrue(b.atMs - a.atMs - a.lastsMs in 0..1, "no gap") }
        // After a pause it begins only with a key picture again.
        assertNotNull(film.end())
        assertNull(film.picture(picture(false, 1), 3_000_000, false))
        assertNull(film.end())
    }

    @Test
    fun aPlaceComesBackAsItWas() {
        val place = FilmPlace(32.0853, 34.7818, 1_766_364_000_123, 21.5, 2.5f, 270f, 4f)
        val back = assertNotNull(FilmPlaceTrack.read(FilmPlaceTrack.sample(place)))
        assertEquals(place.latitude, back.latitude)
        assertEquals(place.longitude, back.longitude)
        assertEquals(place.atMs, back.atMs)
        assertEquals(21.5, back.altitude)
        assertEquals(2.5f, back.speed!!, 0.001f)
        assertEquals(270f, back.bearing!!, 0.01f)
        assertNull(FilmPlaceTrack.read(FilmPlaceTrack.sample(null)))
    }

    @Test
    fun aPlaceIsKeptEachSecondMovingAndEachTenStill() {
        val path = FilmPath()
        val still = FilmPlace(32.0, 34.0, speed = 0f, accuracy = 8f)
        assertEquals(listOf(0, 10, 20), (0..25).filter { path.keeps(still, it * 1000L) })
        // GPS wandering 5 m, to within 8.
        assertFalse(path.keeps(still.copy(latitude = 32.000045), 26_000))
        assertTrue(path.keeps(still.copy(latitude = 32.0001), 27_000))
        val walk = FilmPath()
        assertEquals(5, (0 until 5).count { walk.keeps(still.copy(latitude = 32 + it * 0.00001, speed = 1.2f), it * 1000L) })
    }
}
