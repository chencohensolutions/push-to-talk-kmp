package com.chencohen.ptt.film

/**
 * A film as an MP4 that can be watched while it is still being filmed (a fragmented one): a [header], then a [Fragment]
 * about each fifth of a second, so what is filmed is sent at once (hen, 2026-12-24: a whole second in each was a second of
 * delay). A picture a viewer can start from comes each second and always begins a fragment ([Fragment.starts]). A usual MP4
 * says where everything is only once it ends; here each fragment says it for itself, so whoever has the header can join at
 * any that starts.
 *
 * In a fragment the sound comes before the pictures: what is still on its way is then the last pictures only.
 */
class LiveMp4(private val picture: Picture, private val sound: Sound, private val places: Boolean, private val place: FilmPlace? = null, private val startedMs: Long = 0) {
    /** The upright pictures' size, the encoder's first bytes ([said]), and whether they are HDR (HLG). */
    class Picture(val width: Int, val height: Int, val said: ByteArray, val hdr: Boolean)

    /** AAC: the encoder's two first bytes ([said]). */
    class Sound(val rate: Int, val sides: Int, val bitrate: Int, val said: ByteArray)

    /** What to add to the file: from [atMs] of the film, for [lastsMs]. [starts]: a viewer can begin at it; else it only goes on from the one before. */
    class Fragment(val number: Int, val atMs: Long, val lastsMs: Long, val bytes: ByteArray, val starts: Boolean = true)

    private class Sample(val atUs: Long, val data: ByteArray, val key: Boolean = false)

    private val pictures = ArrayList<Sample>()
    private val sounds = ArrayList<Sample>()
    private val points = ArrayList<Sample>()
    private var number = 0

    /** When the last fragment a viewer can begin at began. */
    private var startUs = 0L

    /** Hands in a picture as the encoder gave it; answers the fragment it ended, once there is one. */
    fun picture(annexB: ByteArray, atUs: Long, key: Boolean): Fragment? {
        if (pictures.isEmpty() && !key) return null
        val ends = pictures.isNotEmpty() && (atUs - pictures[0].atUs >= PIECE_US || key && atUs - startUs >= SHORTEST_US)
        val done = if (ends) fragment(atUs) else null
        if (pictures.isEmpty() && key) startUs = atUs
        pictures += Sample(atUs, HevcParts.picture(annexB), key)
        return done
    }

    fun sound(data: ByteArray, atUs: Long) {
        sounds += Sample(atUs, data)
    }

    /** A sample of [FilmPlaceTrack]. */
    fun place(sample: ByteArray, atUs: Long) {
        if (places) points += Sample(atUs, sample)
    }

    /** What is left when the film ends, or pauses; null when nothing is. The next picture must be one to start from. */
    fun end(): Fragment? = pictures.lastOrNull()?.let { fragment(it.atUs + PICTURE_US, all = true) }

    /** Everything a player needs before the fragments. [lastsMs]: the whole film's length, once it is known. */
    fun header(lastsMs: Long = 0): ByteArray = ByteWriter().apply {
        box("ftyp") {
            name("iso6")
            u32(0)
            listOf("iso6", "iso5", "mp42", "hvc1").forEach(::name)
        }
        box("moov") {
            val made = startedMs / 1000 + SINCE_1904
            full("mvhd", 1) {
                u64(made)
                u64(made)
                u32(1000)
                u64(lastsMs)
                u32(0x10000)
                u16(0x100)
                zeros(10)
                matrix()
                zeros(24)
                u32(PLACES + 1)
            }
            track(PICTURES, "vide", PICTURE_SCALE, made, { full("vmhd", 0, 1) { zeros(8) } }) { pictureEntry() }
            track(SOUNDS, "soun", sound.rate, made, { full("smhd") { zeros(4) } }) { soundEntry() }
            if (places) track(PLACES, "camm", PLACE_SCALE, made, { full("nmhd") {} }) {
                box("camm") {
                    zeros(6)
                    u16(1)
                }
            }
            box("mvex") {
                full("mehd", 1) { u64(lastsMs) }
                listOfNotNull(PICTURES, SOUNDS, PLACES.takeIf { places }).forEach {
                    full("trex") {
                        u32(it)
                        u32(1)
                        zeros(8)
                        u32(if (it == PICTURES) 0x1010000 else 0x2000000)
                    }
                }
            }
            place?.let {
                box("udta") {
                    box("\u00A9xyz") {
                        val words = it.words()
                        u16(words.length)
                        u16(0x15C7)
                        name(words)
                    }
                }
            }
        }
    }.bytes()

    private fun ByteWriter.matrix() = listOf(0x10000, 0, 0, 0, 0x10000, 0, 0, 0, 0x40000000).forEach { u32(it) }

    private fun ByteWriter.track(id: Int, kind: String, scale: Int, made: Long, about: ByteWriter.() -> Unit, entry: ByteWriter.() -> Unit) = box("trak") {
        val seen = id == PICTURES
        full("tkhd", 1, 3) {
            u64(made)
            u64(made)
            u32(id)
            u32(0)
            u64(0)
            zeros(12)
            u16(if (id == SOUNDS) 0x100 else 0)
            u16(0)
            matrix()
            u32(if (seen) picture.width shl 16 else 0)
            u32(if (seen) picture.height shl 16 else 0)
        }
        box("mdia") {
            full("mdhd", 1) {
                u64(made)
                u64(made)
                u32(scale)
                u64(0)
                u16(0x55C4)
                u16(0)
            }
            full("hdlr") {
                u32(0)
                name(kind)
                zeros(12)
                u8(0)
            }
            box("minf") {
                about()
                box("dinf") {
                    full("dref") {
                        u32(1)
                        full("url ", 0, 1) {}
                    }
                }
                box("stbl") {
                    full("stsd") {
                        u32(1)
                        entry()
                    }
                    listOf("stts", "stsc", "stco").forEach { full(it) { u32(0) } }
                    full("stsz") { zeros(8) }
                }
            }
        }
    }

    private fun ByteWriter.pictureEntry() = box("hvc1") {
        zeros(6)
        u16(1)
        zeros(16)
        u16(picture.width)
        u16(picture.height)
        u32(0x480000)
        u32(0x480000)
        u32(0)
        u16(1)
        zeros(32)
        u16(0x18)
        u16(0xFFFF)
        box("hvcC") { put(HevcParts(picture.said).record()) }
        box("colr") {
            name("nclx")
            // BT.2020 with HLG, or BT.709.
            u16(if (picture.hdr) 9 else 1)
            u16(if (picture.hdr) 18 else 1)
            u16(if (picture.hdr) 9 else 1)
            u8(0)
        }
    }

    private fun ByteWriter.soundEntry() = box("mp4a") {
        zeros(6)
        u16(1)
        zeros(8)
        u16(sound.sides)
        u16(16)
        u32(0)
        u32(sound.rate shl 16)
        full("esds") {
            fun part(tag: Int, size: Int) {
                u8(tag)
                u8(size)
            }
            part(3, 23 + sound.said.size)
            u16(0)
            u8(0)
            part(4, 15 + sound.said.size)
            u8(0x40)
            u8(0x15)
            u8(0)
            u16(0)
            u32(sound.bitrate)
            u32(sound.bitrate)
            part(5, sound.said.size)
            put(sound.said)
            part(6, 1)
            u8(2)
        }
    }

    private fun fragment(untilUs: Long, all: Boolean = false): Fragment {
        val from = pictures[0].atUs
        val starts = pictures[0].key
        val heard = takeFrom(sounds, untilUs, all)
        val stood = takeFrom(points, untilUs, all)
        val out = ByteWriter(pictures.sumOf { it.data.size } + heard.sumOf { it.data.size } + 4096)
        val dataAt = ArrayList<Int>()
        out.box("moof") {
            full("mfhd") { u32(number + 1) }
            if (heard.isNotEmpty()) dataAt += run(SOUNDS, heard, sound.rate, heard.last().atUs + 1_024_000_000L / sound.rate)
            if (stood.isNotEmpty()) dataAt += run(PLACES, stood, PLACE_SCALE, maxOf(untilUs, stood.last().atUs + 1000))
            dataAt += run(PICTURES, pictures, PICTURE_SCALE, untilUs)
        }
        // Where each track's part lies, counted from the fragment's start.
        val parts = listOf(heard, stood, pictures).filter { it.isNotEmpty() }
        var at = out.size + 8
        parts.forEachIndexed { i, part ->
            out.patch(dataAt[i], at)
            at += part.sumOf { it.data.size }
        }
        out.box("mdat") { parts.forEach { part -> part.forEach { put(it.data) } } }
        pictures.clear()
        return Fragment(number++, from / 1000, (untilUs - from) / 1000, out.bytes(), starts)
    }

    private fun takeFrom(list: ArrayList<Sample>, untilUs: Long, all: Boolean): List<Sample> {
        val ready = if (all) list.toList() else list.takeWhile { it.atUs < untilUs }
        repeat(ready.size) { list.removeAt(0) }
        return ready
    }

    /** One track's samples; answers where to say how far their bytes are. */
    private fun ByteWriter.run(id: Int, samples: List<Sample>, scale: Int, untilUs: Long): Int {
        var at = 0
        fun units(us: Long) = (us * scale + 500_000) / 1_000_000
        box("traf") {
            full("tfhd", 0, 0x20000) { u32(id) }
            full("tfdt", 1) { u64(units(samples[0].atUs)) }
            val seen = id == PICTURES
            full("trun", 0, if (seen) 0x701 else 0x301) {
                u32(samples.size)
                at = size
                u32(0)
                samples.forEachIndexed { i, s ->
                    u32(units(samples.getOrNull(i + 1)?.atUs ?: untilUs) - units(s.atUs))
                    u32(s.data.size)
                    if (seen) u32(if (s.key) 0x2000000 else 0x1010000)
                }
            }
        }
        return at
    }

    private companion object {
        const val PICTURES = 1
        const val SOUNDS = 2
        const val PLACES = 3
        const val PICTURE_SCALE = 90_000
        const val PLACE_SCALE = 1_000
        const val PICTURE_US = 33_333L

        /** How much a fragment holds: what is filmed waits this long at most before it is sent. A hair under 0.2 s, as pictures don't come on the dot. */
        const val PIECE_US = 190_000L

        /** Two pictures to start from can come close together (one was asked for): not a fragment each. */
        const val SHORTEST_US = 500_000L
        const val SINCE_1904 = 2_082_844_800L
    }
}
