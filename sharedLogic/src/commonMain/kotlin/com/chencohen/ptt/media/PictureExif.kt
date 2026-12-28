package com.chencohen.ptt.media

import com.chencohen.ptt.film.ByteWriter
import kotlin.math.roundToLong

/**
 * What a picture says about itself, carried by its previews (hen, 2026-12-26: "i want the preview in talk will also have
 * the location and every metadata"): the original's EXIF written again, tag by tag, as a TIFF block. Left out: how it is
 * turned (a preview is upright), the maker's own notes, the small picture inside, and serial numbers.
 */
object PictureExif {
    private class Field(val name: String, val table: Int, val tag: Int, val type: Int, val also: String? = null)

    private const val IMAGE = 0
    private const val SHOT = 1
    private const val PLACE = 2

    private const val BYTE = 1
    private const val ASCII = 2
    private const val SHORT = 3
    private const val LONG = 4
    private const val RATIONAL = 5
    private const val SIGNED = 10

    private const val SHOT_AT = 0x8769
    private const val PLACE_AT = 0x8825

    /** The longest text kept of one tag. */
    private const val MAX_TEXT = 1000

    private val FIELDS = listOf(
        Field("ImageDescription", IMAGE, 0x010E, ASCII), Field("Make", IMAGE, 0x010F, ASCII), Field("Model", IMAGE, 0x0110, ASCII),
        Field("Software", IMAGE, 0x0131, ASCII), Field("DateTime", IMAGE, 0x0132, ASCII), Field("Artist", IMAGE, 0x013B, ASCII),
        Field("Copyright", IMAGE, 0x8298, ASCII),
        Field("ExposureTime", SHOT, 0x829A, RATIONAL), Field("FNumber", SHOT, 0x829D, RATIONAL), Field("ExposureProgram", SHOT, 0x8822, SHORT),
        Field("PhotographicSensitivity", SHOT, 0x8827, SHORT, also = "ISOSpeedRatings"),
        Field("DateTimeOriginal", SHOT, 0x9003, ASCII), Field("DateTimeDigitized", SHOT, 0x9004, ASCII),
        Field("OffsetTime", SHOT, 0x9010, ASCII), Field("OffsetTimeOriginal", SHOT, 0x9011, ASCII), Field("OffsetTimeDigitized", SHOT, 0x9012, ASCII),
        Field("ShutterSpeedValue", SHOT, 0x9201, SIGNED), Field("ApertureValue", SHOT, 0x9202, RATIONAL), Field("BrightnessValue", SHOT, 0x9203, SIGNED),
        Field("ExposureBiasValue", SHOT, 0x9204, SIGNED), Field("MaxApertureValue", SHOT, 0x9205, RATIONAL), Field("SubjectDistance", SHOT, 0x9206, RATIONAL),
        Field("MeteringMode", SHOT, 0x9207, SHORT), Field("LightSource", SHOT, 0x9208, SHORT), Field("Flash", SHOT, 0x9209, SHORT),
        Field("FocalLength", SHOT, 0x920A, RATIONAL),
        Field("SubSecTime", SHOT, 0x9290, ASCII), Field("SubSecTimeOriginal", SHOT, 0x9291, ASCII), Field("SubSecTimeDigitized", SHOT, 0x9292, ASCII),
        Field("ExposureMode", SHOT, 0xA402, SHORT), Field("WhiteBalance", SHOT, 0xA403, SHORT), Field("DigitalZoomRatio", SHOT, 0xA404, RATIONAL),
        Field("FocalLengthIn35mmFilm", SHOT, 0xA405, SHORT), Field("SceneCaptureType", SHOT, 0xA406, SHORT), Field("ImageUniqueID", SHOT, 0xA420, ASCII),
        Field("LensSpecification", SHOT, 0xA432, RATIONAL), Field("LensMake", SHOT, 0xA433, ASCII), Field("LensModel", SHOT, 0xA434, ASCII),
        Field("GPSLatitudeRef", PLACE, 1, ASCII), Field("GPSLatitude", PLACE, 2, RATIONAL),
        Field("GPSLongitudeRef", PLACE, 3, ASCII), Field("GPSLongitude", PLACE, 4, RATIONAL),
        Field("GPSAltitudeRef", PLACE, 5, BYTE), Field("GPSAltitude", PLACE, 6, RATIONAL), Field("GPSTimeStamp", PLACE, 7, RATIONAL),
        Field("GPSSpeedRef", PLACE, 12, ASCII), Field("GPSSpeed", PLACE, 13, RATIONAL),
        Field("GPSImgDirectionRef", PLACE, 16, ASCII), Field("GPSImgDirection", PLACE, 17, RATIONAL),
        Field("GPSMapDatum", PLACE, 18, ASCII), Field("GPSDateStamp", PLACE, 29, ASCII), Field("GPSHPositioningError", PLACE, 31, RATIONAL),
    )

    /**
     * The TIFF block of what [read] answers for each tag's name, in the words Android's ExifInterface has for it; null when
     * it has nothing. [place]: whether where it was taken is known, else none of that is written (a file whose place Android
     * took out still has the tags, empty).
     */
    fun of(place: Boolean, read: (name: String) -> String?): ByteArray? {
        val tables = List(3) { ArrayList<Entry>() }
        for (f in FIELDS) {
            if (f.table == PLACE && !place) continue
            val words = (read(f.name) ?: f.also?.let(read))?.trim { it <= ' ' }?.takeIf { it.isNotEmpty() } ?: continue
            entry(f, words)?.let { tables[f.table] += it }
        }
        if (tables.all { it.isEmpty() }) return null
        val (image, shot, where) = tables
        // Each table is as long whatever its pointers say, so where the next begins is known before it is written.
        if (shot.isNotEmpty()) image += Entry(SHOT_AT, LONG, 1, ByteArray(4))
        if (where.isNotEmpty()) image += Entry(PLACE_AT, LONG, 1, ByteArray(4))
        val shotAt = HEAD + length(image)
        val placeAt = shotAt + if (shot.isEmpty()) 0 else length(shot)
        val pointed = image.map {
            when (it.tag) {
                SHOT_AT -> Entry(SHOT_AT, LONG, 1, bytes { u32(shotAt) })
                PLACE_AT -> Entry(PLACE_AT, LONG, 1, bytes { u32(placeAt) })
                else -> it
            }
        }
        return bytes {
            name("MM")
            u16(42)
            u32(HEAD)
            table(pointed)
            if (shot.isNotEmpty()) table(shot)
            if (where.isNotEmpty()) table(where)
        }
    }

    private const val HEAD = 8

    private class Entry(val tag: Int, val type: Int, val count: Int, val data: ByteArray)

    private fun length(table: List<Entry>) = 2 + 12 * table.size + 4 + table.sumOf { if (it.data.size <= 4) 0 else it.data.size + it.data.size % 2 }

    /** A table of entries, in the order of their tags; what doesn't fit in an entry's four bytes follows it. */
    private fun ByteWriter.table(entries: List<Entry>) {
        val from = size
        val sorted = entries.sortedBy { it.tag }
        var rest = from + 2 + 12 * sorted.size + 4
        u16(sorted.size)
        for (e in sorted) {
            u16(e.tag)
            u16(e.type)
            u32(e.count)
            if (e.data.size <= 4) put(e.data.copyOf(4)) else {
                u32(rest)
                rest += e.data.size + e.data.size % 2
            }
        }
        u32(0)
        for (e in sorted) if (e.data.size > 4) {
            put(e.data)
            zeros(e.data.size % 2)
        }
    }

    private fun entry(f: Field, words: String): Entry? {
        if (f.type == ASCII) {
            val text = words.substringBefore('\u0000').take(MAX_TEXT).encodeToByteArray() + 0
            return Entry(f.tag, ASCII, text.size, text)
        }
        // "32/1,5/1,7/1", "02:40:00" (a time by GPS), "0.0166" (what Android works out of some), "100".
        val parts = words.split(',', ':').map { it.trim() }
        val data = bytes {
            for (p in parts) when (f.type) {
                BYTE -> u8(p.toIntOrNull()?.takeIf { it in 0..255 } ?: return null)
                SHORT -> u16(p.toIntOrNull()?.takeIf { it in 0..65_535 } ?: return null)
                else -> {
                    val (n, d) = ratio(p, signed = f.type == SIGNED) ?: return null
                    u32(n)
                    u32(d)
                }
            }
        }
        return Entry(f.tag, f.type, parts.size, data)
    }

    private fun ratio(words: String, signed: Boolean): Pair<Long, Long>? {
        val slash = words.indexOf('/')
        val (n, d) = if (slash >= 0) {
            (words.substring(0, slash).toLongOrNull() ?: return null) to (words.substring(slash + 1).toLongOrNull() ?: return null)
        } else {
            val v = words.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
            val scale = if (v < 1000 && v > -1000) 1_000_000L else 1000L
            (v * scale).roundToLong() to scale
        }
        val fits = if (signed) Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() else 0L..0xFFFF_FFFFL
        return (n to d).takeIf { n in fits && d in fits }
    }

    private inline fun bytes(put: ByteWriter.() -> Unit): ByteArray = ByteWriter(256).apply(put).bytes()
}

/** The boxes round a JPEG XL picture, where its EXIF goes. */
object JxlBoxes {
    private val SIGNATURE = byteArrayOf(0, 0, 0, 12, 'J'.code.toByte(), 'X'.code.toByte(), 'L'.code.toByte(), ' '.code.toByte(), 13, 10, 0x87.toByte(), 10)

    /** [jxl] with [tiff] ([PictureExif]) as its EXIF; as it was when it isn't a JPEG XL, or has one already. */
    fun withExif(jxl: ByteArray, tiff: ByteArray): ByteArray {
        val bare = jxl.size > 2 && jxl[0] == 0xFF.toByte() && jxl[1] == 0x0A.toByte()
        if (!bare && (!boxed(jxl) || exif(jxl) != null)) return jxl
        val out = ByteWriter(jxl.size + tiff.size + 64)
        fun box() = out.box("Exif") {
            u32(0)
            put(tiff)
        }
        if (bare) {
            out.put(SIGNATURE)
            out.box("ftyp") {
                name("jxl ")
                u32(0)
                name("jxl ")
            }
            box()
            out.box("jxlc") { put(jxl) }
            return out.bytes()
        }
        // After what must come first: the signature, the file's kind and its level.
        var after = SIGNATURE.size
        boxes(jxl) { name, _, _, end -> if (name == "ftyp" || name == "jxll") after = end }
        out.put(jxl, 0, after)
        box()
        out.put(jxl, after)
        return out.bytes()
    }

    /** Whether [jxl] is a JPEG packed without loss, which unpacks to the same file. */
    fun fromJpeg(jxl: ByteArray): Boolean {
        var packed = false
        if (boxed(jxl)) boxes(jxl) { name, _, _, _ -> if (name == "jbrd") packed = true }
        return packed
    }

    /** The TIFF block of [jxl]'s EXIF; null when it has none (or it isn't a JPEG XL). */
    fun exif(jxl: ByteArray): ByteArray? {
        if (!boxed(jxl)) return null
        var found: ByteArray? = null
        boxes(jxl) { name, from, _, end ->
            if (name == "Exif" && found == null && end - from > 4) {
                val skip = int(jxl, from)
                if (skip >= 0 && skip < end - from - 4) found = jxl.copyOfRange(from + 4 + skip, end)
            }
        }
        return found
    }

    /**
     * What a JPEG begins with to carry [tiff], in place of its own first two bytes; with [end], a whole JPEG of nothing
     * else, which any EXIF reader opens. Null: it is too long for one.
     */
    fun jpegHead(tiff: ByteArray, end: Boolean = false): ByteArray? {
        if (tiff.size > 0xFFFF - 8) return null
        return ByteWriter(tiff.size + 16).apply {
            u16(0xFFD8)
            u16(0xFFE1)
            u16(tiff.size + 8)
            name("Exif")
            u16(0)
            put(tiff)
            if (end) u16(0xFFD9)
        }.bytes()
    }

    private fun boxed(jxl: ByteArray) = jxl.size > SIGNATURE.size && SIGNATURE.indices.all { jxl[it] == SIGNATURE[it] }

    private fun int(b: ByteArray, at: Int) = (0 until 4).fold(0) { v, i -> (v shl 8) or (b[at + i].toInt() and 0xff) }

    /** Each box after the signature: its name, where its insides begin, its size and its end. Stops at one that makes no sense. */
    private inline fun boxes(jxl: ByteArray, each: (name: String, from: Int, size: Int, end: Int) -> Unit) {
        var at = SIGNATURE.size
        while (at + 8 <= jxl.size) {
            val size = int(jxl, at)
            val end = if (size == 0) jxl.size else at + size
            if (size != 0 && size < 8 || end > jxl.size || end <= at) return
            each((4 until 8).map { (jxl[at + it].toInt() and 0xff).toChar() }.joinToString(""), at + 8, size, end)
            at = end
        }
    }
}
