package com.chencohen.ptt.media

import com.chencohen.ptt.film.FileBytes

/** [bytes] to write over what a file has [at]: its length and everything else stay. */
class Patch(val at: Long, val bytes: ByteArray)

/**
 * Takes the place out of a file's words (2026-12-26, hen: a switch that turns sending places off): "+32.0853+034.7818",
 * as a video and the short film inside a motion photo say it (ISO 6709), and XMP's exif:GPS… values. Their digits become
 * zeros. What a picture's EXIF has is Android's to find (`ExifInterface.getAttributeRange`), a film's path `Mp4Places.hide`'s.
 */
object PlaceEraser {
    private const val PIECE = 1 shl 20

    /** The longest thing looked for, so none is missed where two pieces meet. */
    private const val OVERLAP = 256
    private val XMP = "exif:GPS".encodeToByteArray()

    fun words(file: FileBytes, from: Long = 0, until: Long = file.size): List<Patch> {
        val out = ArrayList<Patch>()
        var at = from
        while (at < until) {
            val piece = file.read(at, minOf((PIECE + OVERLAP).toLong(), until - at).toInt())
            if (piece.isEmpty()) break
            var i = 0
            while (i < minOf(piece.size, PIECE)) {
                val end = when (piece[i]) {
                    '+'.code.toByte(), '-'.code.toByte() -> point(piece, i)
                    'e'.code.toByte() -> xmp(piece, i)
                    else -> i
                }
                if (end > i) {
                    out += Patch(at + i, ByteArray(end - i) { n -> piece[i + n].let { if (digit(it)) '0'.code.toByte() else it } })
                    i = end
                } else i++
            }
            at += PIECE
        }
        return out
    }

    private fun digit(b: Byte) = b in '0'.code.toByte()..'9'.code.toByte()

    /** Where the point beginning at [at] ends; [at] when it isn't one. Two digits of latitude, three of longitude, each with a fraction. */
    private fun point(b: ByteArray, at: Int): Int {
        fun part(from: Int, whole: Int): Int {
            var i = from
            if (i >= b.size || b[i] != '+'.code.toByte() && b[i] != '-'.code.toByte()) return -1
            i++
            repeat(whole) { if (i >= b.size || !digit(b[i++])) return -1 }
            if (i >= b.size || b[i++] != '.'.code.toByte()) return -1
            val fraction = i
            while (i < b.size && i < fraction + 12 && digit(b[i])) i++
            return if (i - fraction >= 2) i else -1
        }
        val latitude = part(at, 2)
        val longitude = if (latitude < 0) -1 else part(latitude, 3)
        return if (longitude < 0) at else longitude
    }

    /** Where the value of the exif:GPS… at [at] ends, an attribute's or an element's. */
    private fun xmp(b: ByteArray, at: Int): Int {
        if (at + XMP.size > b.size || XMP.indices.any { b[at + it] != XMP[it] }) return at
        val until = minOf(b.size, at + OVERLAP)
        var i = at + XMP.size
        while (i < until && b[i] != '"'.code.toByte() && b[i] != '\''.code.toByte() && b[i] != '>'.code.toByte()) i++
        if (i >= until) return at
        val close = if (b[i] == '>'.code.toByte()) '<'.code.toByte() else b[i]
        i++
        while (i < until && b[i] != close) i++
        return i
    }
}
