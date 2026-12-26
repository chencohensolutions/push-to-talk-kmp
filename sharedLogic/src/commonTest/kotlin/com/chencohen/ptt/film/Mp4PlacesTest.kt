package com.chencohen.ptt.film

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Mp4PlacesTest {
    private class InMemory(val bytes: ByteArray) : FileBytes {
        override val size get() = bytes.size.toLong()
        override fun read(at: Long, n: Int) = bytes.copyOfRange(at.toInt(), minOf(at.toInt() + n, bytes.size))
    }

    private val picture = byteArrayOf(9, 8, 7, 6, 5)

    // A clip of one picture, its table before it ([first]) or after it, as Media3 may write either.
    private fun clip(first: Boolean): ByteArray {
        fun moov(at: Int) = ByteWriter().apply {
            box("moov") {
                full("mvhd") {
                    zeros(8)
                    u32(1000)
                    u32(5000)
                    zeros(76)
                    u32(2)
                }
                box("trak") {
                    box("mdia") {
                        box("minf") {
                            box("stbl") {
                                full("stsd") {
                                    u32(1)
                                    box("hvc1") { zeros(8) }
                                }
                                full("stco") {
                                    u32(1)
                                    u32(at)
                                }
                            }
                        }
                    }
                }
            }
        }.bytes()
        val head = ByteWriter().apply { box("ftyp") { name("isom") } }.bytes()
        val data = ByteWriter().apply { box("mdat") { put(picture) } }.bytes()
        return if (first) head + moov(head.size + moov(0).size + 8) + data else head + data + moov(head.size + 8)
    }

    private fun ByteArray.with(a: Mp4Places.Added) = copyOfRange(0, a.moovAt.toInt()) + a.moov + copyOfRange(a.moovEnd.toInt(), size) + a.places

    private fun ByteArray.int(at: Int) = (0 until 4).fold(0) { v, i -> (v shl 8) or (this[at + i].toInt() and 0xff) }

    private fun ByteArray.find(name: String): Int = (0..size - 4).first { i -> name.indices.all { this[i + it] == name[it].code.toByte() } }

    // Made-up places: round the Eiffel Tower.
    private val start = FilmPlace(48.8584, 2.2945)
    private val way = listOf(1000L to start, 2000L to FilmPlace(48.8590, 2.2950), 4000L to FilmPlace(48.8600, 2.2960))
        .map { (at, p) -> Mp4Places.Point(at, FilmPlaceTrack.sample(p)) }

    @Test
    fun theWayIsAddedAndReadAgain() {
        for (first in listOf(true, false)) {
            val clip = clip(first)
            val made = clip.with(assertNotNull(Mp4Places.add(InMemory(clip), way, start)))
            val read = Mp4Places.read(InMemory(made))
            assertEquals(listOf(0L, 1000L, 2000L, 4000L), read.map { it.atMs }, "a track begins with its film")
            assertNull(FilmPlaceTrack.read(read[0].sample))
            assertContentEquals(way[2].sample, read[3].sample)
            val at = made.int(made.find("stco") + 12)
            assertContentEquals(picture, made.copyOfRange(at, at + picture.size), "the picture is found where it moved to")
            assertTrue(made.decodeToString().contains(start.words()))
            assertNull(Mp4Places.add(InMemory(made), way, start), "it has both")
        }
    }

    @Test
    fun thePlaceAlone() {
        val clip = clip(first = true)
        val added = assertNotNull(Mp4Places.add(InMemory(clip), emptyList(), start))
        assertEquals(0, added.places.size)
        assertTrue(Mp4Places.read(InMemory(clip.with(added))).isEmpty())
        assertNotNull(Mp4Places.add(InMemory(clip.with(added)), way, start), "the way can still come")
    }

    @Test
    fun theWayIsTakenOut() {
        val clip = clip(first = true)
        val made = clip.with(assertNotNull(Mp4Places.add(InMemory(clip), way, start)))
        val hidden = made.copyOf()
        Mp4Places.hide(InMemory(made)).forEach { it.bytes.copyInto(hidden, it.at.toInt()) }
        assertEquals(made.size, hidden.size)
        val read = Mp4Places.read(InMemory(hidden))
        assertEquals(4, read.size)
        assertTrue(read.all { FilmPlaceTrack.read(it.sample) == null })
        assertTrue(hidden.none { it == 0xA9.toByte() }, "no box for a place, not even one at 0, 0")
        assertTrue(Mp4Places.hide(InMemory(clip)).isEmpty())
    }

    @Test
    fun whatItCantReadStaysAsItIs() {
        assertNull(Mp4Places.add(InMemory(clip(true)), emptyList(), null))
        assertNull(Mp4Places.add(InMemory(clip(true)), listOf(Mp4Places.Point(0, FilmPlaceTrack.sample(null))), null), "no place was ever known")
        assertNull(Mp4Places.add(InMemory(byteArrayOf(1, 2, 3)), way, start))
        assertNull(Mp4Places.add(InMemory(ByteArray(64) { 0xFF.toByte() }), way, start))
        assertTrue(Mp4Places.read(InMemory(clip(true).copyOf(70))).isEmpty())
    }
}
