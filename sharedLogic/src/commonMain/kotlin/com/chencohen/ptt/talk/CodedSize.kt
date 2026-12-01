package com.chencohen.ptt.talk

/**
 * The size a key frame was encoded at, read from its own bytes: VP8's frame header and H.265's SPS. It says whether a
 * picture is already upright (portrait) or is a camera's frame on its side, which its rotation then turns.
 */
object CodedSize {
    /** Width and height of [frame]; null when it isn't a VP8 or H.265 key frame that says them. */
    fun of(frame: TalkVideo.Frame): Pair<Int, Int>? = when (frame.codec) {
        TalkVideo.VP8 -> vp8(frame.data)
        TalkVideo.H265 -> hevc(frame.data)
        else -> null
    }

    /** VP8 key frame size (its start code 9d 01 2a, then 14-bit width and height); null when it isn't one. */
    fun vp8(frame: ByteArray): Pair<Int, Int>? {
        if (frame.size < 10 || (frame[0].toInt() and 1) != 0) return null
        if ((frame[3].toInt() and 0xff) != 0x9d || (frame[4].toInt() and 0xff) != 0x01 || (frame[5].toInt() and 0xff) != 0x2a) return null
        val w = ((frame[7].toInt() and 0xff) shl 8 or (frame[6].toInt() and 0xff)) and 0x3fff
        val h = ((frame[9].toInt() and 0xff) shl 8 or (frame[8].toInt() and 0xff)) and 0x3fff
        return w to h
    }

    /** The picture size in an H.265 key frame's SPS (pic_width/height_in_luma_samples); null without one. */
    fun hevc(frame: ByteArray): Pair<Int, Int>? = runCatching {
        val sps = hevcSps(frame) ?: return null
        val r = Bits(sps)
        r.bits(4)
        val maxSubLayersMinus1 = r.bits(3)
        r.bits(1)
        r.skip(96) // general profile, tier, flags and level
        val profilePresent = BooleanArray(maxSubLayersMinus1)
        val levelPresent = BooleanArray(maxSubLayersMinus1)
        for (i in 0 until maxSubLayersMinus1) {
            profilePresent[i] = r.bits(1) == 1
            levelPresent[i] = r.bits(1) == 1
        }
        if (maxSubLayersMinus1 > 0) for (i in maxSubLayersMinus1 until 8) r.skip(2)
        for (i in 0 until maxSubLayersMinus1) {
            if (profilePresent[i]) r.skip(88)
            if (levelPresent[i]) r.skip(8)
        }
        r.ue() // sps_seq_parameter_set_id
        if (r.ue() == 3) r.bits(1) // chroma_format_idc, separate_colour_plane_flag
        r.ue() to r.ue()
    }.getOrNull()

    /** The SPS (NAL type 33) of an Annex B access unit, after its 2-byte header, emulation prevention removed. */
    private fun hevcSps(data: ByteArray): ByteArray? {
        fun startsAt(i: Int) = i + 3 <= data.size && data[i].toInt() == 0 && data[i + 1].toInt() == 0 && data[i + 2].toInt() == 1
        var i = 0
        while (i + 3 <= data.size) {
            if (!startsAt(i)) {
                i++
                continue
            }
            val from = i + 3
            var end = from
            while (end < data.size && !startsAt(end)) end++
            if (end - from > 2 && (data[from].toInt() and 0x7E) shr 1 == 33) {
                val out = ByteArray(end - from - 2)
                var n = 0
                var zeros = 0
                for (at in from + 2 until end) {
                    val b = data[at]
                    if (zeros >= 2 && b.toInt() == 3) {
                        zeros = 0
                        continue
                    }
                    zeros = if (b.toInt() == 0) zeros + 1 else 0
                    out[n++] = b
                }
                return out.copyOf(n)
            }
            i = end
        }
        return null
    }

    /** Bits of an RBSP, most significant first. */
    private class Bits(val data: ByteArray) {
        var at = 0
        fun bits(n: Int): Int {
            var v = 0
            repeat(n) {
                val byte = data[at ushr 3].toInt()
                v = (v shl 1) or ((byte ushr (7 - (at and 7))) and 1)
                at++
            }
            return v
        }
        fun skip(n: Int) {
            at += n
        }
        fun ue(): Int {
            var zeros = 0
            while (bits(1) == 0) zeros++
            return (1 shl zeros) - 1 + bits(zeros)
        }
    }
}
