package com.chencohen.ptt.film

/**
 * What an MP4 says of an H.265 track, out of the encoder's own first bytes ([annexB]: its VPS, SPS and PPS, each after a
 * start code), and the encoder's pictures as an MP4 keeps them (each part after its length).
 */
internal class HevcParts(annexB: ByteArray) {
    private val sets = units(annexB).map { annexB.copyOfRange(it.first, it.last + 1) }.filter { kind(it, 0) in SETS }

    init {
        require(SETS.all { kind -> sets.any { kind(it, 0) == kind } }) { "the encoder didn't say what its pictures are" }
    }

    /** The `hvcC` box's inside. */
    fun record(): ByteArray {
        val sps = plain(sets.first { kind(it, 0) == SPS })
        val layers = (sps[2].toInt() shr 1) and 7
        val nested = sps[2].toInt() and 1
        val bits = Bits(sps, 15)
        // What each lower layer says of itself is passed over.
        if (layers > 0) {
            val said = List(layers) { bits.take(1) to bits.take(1) }
            bits.skip(2 * (8 - layers))
            said.forEach { (profile, level) -> bits.skip(88 * profile + 8 * level) }
        }
        bits.golomb()
        val chroma = bits.golomb()
        if (chroma == 3) bits.skip(1)
        bits.golomb()
        bits.golomb()
        if (bits.take(1) == 1) repeat(4) { bits.golomb() }
        val luma = bits.golomb()
        val colour = bits.golomb()
        return ByteWriter().apply {
            u8(1)
            put(sps, 3, 15) // Its profile, what it is compatible with, its limits and its level.
            u16(0xF000)
            u8(0xFC)
            u8(0xFC or chroma)
            u8(0xF8 or luma)
            u8(0xF8 or colour)
            u16(0)
            u8(((layers + 1) shl 3) or (nested shl 2) or 3) // Lengths of four bytes.
            u8(SETS.size)
            SETS.forEach { kind ->
                val these = sets.filter { kind(it, 0) == kind }
                u8(0x80 or kind)
                u16(these.size)
                these.forEach {
                    u16(it.size)
                    put(it)
                }
            }
        }.bytes()
    }

    companion object {
        private const val SPS = 33
        private val SETS = listOf(32, SPS, 34)

        private fun kind(bytes: ByteArray, at: Int) = (bytes[at].toInt() shr 1) and 0x3F

        /** One picture as an MP4 keeps it: the parameter sets, which are in the header, left out. */
        fun picture(annexB: ByteArray): ByteArray {
            val out = ByteWriter(annexB.size + 16)
            for (unit in units(annexB)) {
                if (kind(annexB, unit.first) in SETS) continue
                out.u32(unit.last - unit.first + 1)
                out.put(annexB, unit.first, unit.last + 1)
            }
            return out.bytes()
        }

        /** Where each part lies between the start codes (00 00 01, or with one more 00 before it). */
        private fun units(b: ByteArray): List<IntRange> {
            val out = ArrayList<IntRange>()
            var start = -1
            var i = 0
            fun close(end: Int) {
                if (start < 0) return
                var last = end - 1
                while (last >= start && b[last] == 0.toByte()) last--
                if (last > start) out += start..last
            }
            while (i + 2 < b.size) {
                if (b[i + 2] > 1 || b[i + 2] < 0) {
                    i += 3
                } else if (b[i] == 0.toByte() && b[i + 1] == 0.toByte() && b[i + 2] == 1.toByte()) {
                    close(i)
                    start = i + 3
                    i += 3
                } else {
                    i++
                }
            }
            close(b.size)
            return out
        }

        /** Without the 03 put after two zeros so nothing inside looks like a start code. */
        private fun plain(unit: ByteArray): ByteArray {
            val out = ByteWriter(unit.size)
            var zeros = 0
            for (v in unit) {
                if (zeros >= 2 && v == 3.toByte()) {
                    zeros = 0
                    continue
                }
                zeros = if (v == 0.toByte()) zeros + 1 else 0
                out.u8(v.toInt())
            }
            return out.bytes()
        }
    }

    private class Bits(private val bytes: ByteArray, from: Int) {
        private var at = from * 8

        fun take(n: Int): Int {
            var v = 0
            repeat(n) {
                v = (v shl 1) or ((bytes[at / 8].toInt() shr (7 - at % 8)) and 1)
                at++
            }
            return v
        }

        fun skip(n: Int) {
            at += n
        }

        fun golomb(): Int {
            var zeros = 0
            while (take(1) == 0) zeros++
            return (1 shl zeros) - 1 + take(zeros)
        }
    }
}
