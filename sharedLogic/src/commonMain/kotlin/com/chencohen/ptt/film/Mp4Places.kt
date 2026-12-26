package com.chencohen.ptt.film

import com.chencohen.ptt.media.Patch
import com.chencohen.ptt.media.PlaceEraser

/** A file read here and there. */
interface FileBytes {
    val size: Long

    /** [n] bytes from [at]; fewer only at the file's end. */
    fun read(at: Long, n: Int): ByteArray
}

/**
 * The way a film was filmed along, from one MP4 into another (hen, 2026-12-26: "also the trace path location in video
 * streams"): the phone's encoder makes a video's clip of its pictures and sound alone, so the original's track of places
 * ([FilmPlaceTrack]) is read here and added to the clip, with the starting place an MP4 has one box for.
 */
object Mp4Places {
    /** A sample of [FilmPlaceTrack], [atMs] into the film. */
    class Point(val atMs: Long, val sample: ByteArray)

    /** What becomes of the clip: [moov] in place of its own, everything after that as it was, and [places] at its very end. */
    class Added(val moovAt: Long, val moovEnd: Long, val moov: ByteArray, val places: ByteArray)

    /** The places in the film [file]; none when it has no such track, or isn't an MP4 with one table of everything. */
    fun read(file: FileBytes): List<Point> = runCatching { placesOf(file) }.getOrDefault(emptyList())

    private fun placesOf(file: FileBytes): List<Point> {
        val moov = moovOf(file)?.bytes ?: return emptyList()
        val out = ArrayList<Point>()
        path(moov) { atMs, at -> out += Point(atMs, file.read(at, SAMPLE)) }
        return out
    }

    /**
     * What to write over [file] so that it says nothing of where it was filmed: neither the starting place nor the path.
     * Fails for a film in pieces with a path (a live one), whose points are not found here.
     */
    fun hide(file: FileBytes): List<Patch> {
        val found = moovOf(file) ?: return emptyList()
        val moov = found.bytes
        val out = ArrayList<Patch>()
        out += PlaceEraser.words(file, found.at, found.at + moov.data.size)
        fun boxed(of: Box) {
            for (b in moov.boxes(of.from, of.to)) when (b.name) {
                XYZ, "loci" -> out += Patch(found.at + b.at + 4, "free".encodeToByteArray() + ByteArray(b.to - b.from))
                "udta", "trak" -> boxed(b)
            }
        }
        val top = moov.boxes(0, moov.data.size).first()
        boxed(top)
        val path = path(moov) { _, at -> out += Patch(at, FilmPlaceTrack.sample(null)) }
        check(!path || moov.child(top, "mvex") == null) { "a film in pieces, with its path" }
        return out
    }

    /** Each point of the track of places: when it is, and where in the file. Whether there is such a track. */
    private fun path(moov: Boxes, each: (atMs: Long, at: Long) -> Unit): Boolean {
        for (trak in moov.all("moov", "trak")) {
            val mdia = moov.child(trak, "mdia") ?: continue
            val scale = moov.child(mdia, "mdhd")?.let { moov.u32(it.from + if (moov.u8(it.from) == 1) 20 else 12) } ?: continue
            val stbl = moov.child(mdia, "minf")?.let { moov.child(it, "stbl") } ?: continue
            if (scale <= 0 || !isPlaces(moov, moov.child(stbl, "stsd") ?: continue)) continue
            samples(moov, stbl, scale, each)
            return true
        }
        return false
    }

    /**
     * [clip] with the places [points] and the starting place [start]; null when there is nothing to add, or the clip can't
     * take it (it has them, or isn't a plain MP4).
     */
    fun add(clip: FileBytes, points: List<Point>, start: FilmPlace?): Added? = runCatching { added(clip, points, start) }.getOrNull()

    private fun added(clip: FileBytes, points: List<Point>, start: FilmPlace?): Added? {
        val found = moovOf(clip) ?: return null
        val moov = found.bytes
        val top = moov.boxes(0, moov.data.size).first()
        if (moov.child(top, "mvex") != null) return null
        val placed = moov.all("moov", "trak").any { trak ->
            moov.child(trak, "mdia")?.let { moov.child(it, "minf") }?.let { moov.child(it, "stbl") }?.let { moov.child(it, "stsd") }?.let { isPlaces(moov, it) } == true
        }
        val udta = moov.child(top, "udta")
        val says = udta != null && moov.child(udta, XYZ) != null
        val from = start.takeIf { !says }
        val way = if (placed) emptyList() else whole(points)
        if (way.isEmpty() && from == null) return null

        val mvhd = moov.child(top, "mvhd") ?: return null
        val long = moov.u8(mvhd.from) == 1
        val scale = moov.u32(mvhd.from + if (long) 20 else 12)
        val lasts = if (long) moov.u64(mvhd.from + 24) else moov.u32(mvhd.from + 16)
        val id = moov.u32(mvhd.to - 4)
        if (scale <= 0) return null

        val track = if (way.isEmpty()) ByteArray(0) else trackOf(way, id.toInt(), lasts, lasts * 1000 / scale)
        val xyz = from?.let { ByteWriter().apply { box(XYZ) { words(it) } }.bytes() } ?: ByteArray(0)
        val out = ByteWriter(moov.data.size + track.size + xyz.size + 16)
        out.box("moov") {
            for (b in moov.boxes(top.from, top.to)) {
                if (b.name == "udta" && xyz.isNotEmpty()) {
                    box("udta") {
                        // QuickTime may end it with four zeros, which must stay last.
                        val end = moov.boxes(b.from, b.to).lastOrNull()?.to ?: b.from
                        put(moov.data, b.from, end)
                        put(xyz)
                        put(moov.data, end, b.to)
                    }
                } else put(moov.data, b.at, b.to)
                // The new track after the last one.
                if (b.name == "trak" && track.isNotEmpty() && b.at == moov.boxes(top.from, top.to).last { it.name == "trak" }.at) put(track)
            }
            if (udta == null && xyz.isNotEmpty()) box("udta") { put(xyz) }
        }
        val made = Boxes(out.bytes())
        val grew = made.data.size - moov.data.size.toLong()
        val madeTop = made.boxes(0, made.data.size).first()
        if (track.isNotEmpty()) made.put32(made.child(madeTop, "mvhd")!!.to - 4, id + 1)
        // Everything after the moov moved by as much as it grew; the places lie after all of it.
        val traks = made.all("moov", "trak")
        traks.forEachIndexed { i, trak ->
            val stbl = made.child(made.child(made.child(trak, "mdia")!!, "minf")!!, "stbl")!!
            val mine = track.isNotEmpty() && i == traks.lastIndex
            made.child(stbl, "stco")?.let { b ->
                repeat(made.u32(b.from + 4).toInt()) { n ->
                    val at = b.from + 8 + 4 * n
                    val v = made.u32(at)
                    val now = if (mine) clip.size + grew + 8 else if (v >= found.at) v + grew else v
                    if (now > 0xFFFF_FFFFL) return null
                    made.put32(at, now)
                }
            }
            made.child(stbl, "co64")?.let { b ->
                repeat(made.u32(b.from + 4).toInt()) { n ->
                    val at = b.from + 8 + 8 * n
                    val v = made.u64(at)
                    if (v >= found.at) made.put64(at, v + grew)
                }
            }
        }
        val data = if (way.isEmpty()) ByteArray(0) else ByteWriter().apply { box("mdat") { way.forEach { put(it.sample) } } }.bytes()
        return Added(found.at, found.at + moov.data.size, made.data, data)
    }

    /** In order, and from the film's very start, as a track must be. */
    private fun whole(points: List<Point>): List<Point> {
        val sorted = points.filter { it.sample.size == SAMPLE && it.atMs >= 0 }.sortedBy { it.atMs }.distinctBy { it.atMs }.take(MAX_POINTS)
        if (sorted.none { FilmPlaceTrack.read(it.sample) != null }) return emptyList()
        return if (sorted.first().atMs == 0L) sorted else listOf(Point(0, FilmPlaceTrack.sample(null))) + sorted
    }

    private fun ByteWriter.words(place: FilmPlace) {
        val words = place.words()
        u16(words.length)
        u16(0x15C7)
        name(words)
    }

    /** Milliseconds, one after another in a single chunk; where that is comes later. */
    private fun trackOf(way: List<Point>, id: Int, lasts: Long, lastsMs: Long): ByteArray = ByteWriter().apply {
        val untilMs = maxOf(lastsMs, way.last().atMs + 1)
        box("trak") {
            full("tkhd", 1, 3) {
                u64(0)
                u64(0)
                u32(id)
                u32(0)
                u64(lasts)
                zeros(16)
                listOf(0x10000, 0, 0, 0, 0x10000, 0, 0, 0, 0x40000000).forEach { u32(it) }
                zeros(8)
            }
            box("mdia") {
                full("mdhd", 1) {
                    u64(0)
                    u64(0)
                    u32(1000)
                    u64(untilMs)
                    u16(0x55C4)
                    u16(0)
                }
                full("hdlr") {
                    u32(0)
                    name("camm")
                    zeros(13)
                }
                box("minf") {
                    full("nmhd") {}
                    box("dinf") {
                        full("dref") {
                            u32(1)
                            full("url ", 0, 1) {}
                        }
                    }
                    box("stbl") {
                        full("stsd") {
                            u32(1)
                            box("camm") {
                                zeros(6)
                                u16(1)
                            }
                        }
                        full("stts") {
                            u32(way.size)
                            way.forEachIndexed { i, p ->
                                u32(1)
                                u32((way.getOrNull(i + 1)?.atMs ?: untilMs) - p.atMs)
                            }
                        }
                        full("stsc") {
                            u32(1)
                            u32(1)
                            u32(way.size)
                            u32(1)
                        }
                        full("stsz") {
                            u32(SAMPLE)
                            u32(way.size)
                        }
                        full("stco") {
                            u32(1)
                            u32(0)
                        }
                    }
                }
            }
        }
    }.bytes()

    /** Google's own name for the track, or Android's: any metadata, whose kind is said in words. */
    private fun isPlaces(moov: Boxes, stsd: Box): Boolean {
        val entry = moov.boxes(stsd.from + 8, stsd.to).firstOrNull() ?: return false
        if (entry.name == "camm") return true
        return entry.name == "mett" && moov.text(entry.from + 8, entry.to).contains(FilmPlaceTrack.MIME)
    }

    private fun samples(moov: Boxes, stbl: Box, scale: Long, each: (atMs: Long, at: Long) -> Unit) {
        val stts = moov.child(stbl, "stts") ?: return
        val stsc = moov.child(stbl, "stsc") ?: return
        val stsz = moov.child(stbl, "stsz") ?: return
        val stco = moov.child(stbl, "stco")
        val co64 = moov.child(stbl, "co64")
        val chunks = (stco ?: co64 ?: return).let { moov.u32(it.from + 4).toInt() }
        fun chunkAt(n: Int) = if (stco != null) moov.u32(stco.from + 8 + 4 * n) else moov.u64(co64!!.from + 8 + 8 * n)
        val same = moov.u32(stsz.from + 4).toInt()
        val count = moov.u32(stsz.from + 8).toInt().coerceAtMost(MAX_POINTS)
        fun sizeOf(n: Int) = if (same != 0) same else moov.u32(stsz.from + 12 + 4 * n).toInt()

        val times = LongArray(count)
        var t = 0L
        var n = 0
        for (i in 0 until moov.u32(stts.from + 4).toInt()) {
            val lasts = moov.u32(stts.from + 12 + 8 * i)
            var left = moov.u32(stts.from + 8 + 8 * i)
            while (left-- > 0 && n < count) {
                times[n++] = t
                t += lasts
            }
        }
        val runs = moov.u32(stsc.from + 4).toInt()
        var run = 0
        n = 0
        for (chunk in 0 until chunks) {
            while (run + 1 < runs && moov.u32(stsc.from + 8 + 12 * (run + 1)) <= chunk + 1) run++
            var at = chunkAt(chunk)
            for (k in 0 until moov.u32(stsc.from + 12 + 12 * run)) {
                if (n >= count) return
                val size = sizeOf(n)
                if (size == SAMPLE) each(times[n] * 1000 / scale, at)
                at += size
                n++
            }
        }
    }

    private class Moov(val at: Long, val bytes: Boxes)

    private fun moovOf(file: FileBytes): Moov? {
        var at = 0L
        while (at + 8 <= file.size) {
            val head = Boxes(file.read(at, 16))
            val short = head.u32(0)
            val size = if (short == 1L) head.u64(8) else if (short == 0L) file.size - at else short
            if (size < 8 || at + size > file.size) return null
            if (head.text(4, 8) == "moov") {
                if (short == 1L || size > MAX_MOOV) return null
                val bytes = file.read(at, size.toInt())
                return if (bytes.size == size.toInt()) Moov(at, Boxes(bytes)) else null
            }
            at += size
        }
        return null
    }

    /** From [at] with its head, its insides from [from], until [to]. */
    private class Box(val name: String, val at: Int, val from: Int, val to: Int)

    private class Boxes(val data: ByteArray) {
        fun u8(at: Int) = data[at].toInt() and 0xff
        fun u32(at: Int): Long = (0 until 4).fold(0L) { v, i -> (v shl 8) or u8(at + i).toLong() }
        fun u64(at: Int): Long = (u32(at) shl 32) or u32(at + 4)
        fun put32(at: Int, v: Long) = repeat(4) { data[at + it] = (v ushr (24 - 8 * it)).toByte() }
        fun put64(at: Int, v: Long) {
            put32(at, v ushr 32)
            put32(at + 4, v and 0xFFFF_FFFFL)
        }

        fun text(from: Int, to: Int): String = (from until to).map { u8(it).toChar() }.joinToString("")

        fun boxes(from: Int, to: Int): List<Box> {
            val out = ArrayList<Box>()
            var at = from
            while (at + 8 <= to) {
                val size = u32(at)
                if (size < 8 || at + size > to) break
                out += Box(text(at + 4, at + 8), at, at + 8, at + size.toInt())
                at += size.toInt()
            }
            return out
        }

        fun child(of: Box, name: String): Box? = boxes(of.from, of.to).firstOrNull { it.name == name }
        fun all(top: String, name: String): List<Box> = boxes(0, data.size).filter { it.name == top }.flatMap { boxes(it.from, it.to) }.filter { it.name == name }
    }

    private const val XYZ = "\u00A9xyz"
    private const val SAMPLE = 60
    private const val MAX_POINTS = 200_000
    private const val MAX_MOOV = 64L shl 20
}
