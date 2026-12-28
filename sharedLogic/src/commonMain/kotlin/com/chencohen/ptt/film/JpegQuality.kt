package com.chencohen.ptt.film

import kotlin.math.roundToInt

/**
 * The quality a JPEG was really compressed at, read from the file: a camera may use its own whatever it is asked (the
 * S25's Ultra HDR photos are all about 96; 2026-12-28).
 */
object JpegQuality {
    /** The 64 numbers of the JPEG standard's brightness table (Annex K), which is quality 50, added up. */
    private const val STANDARD_SUM = 3688

    /** By [file]'s first (brightness) table against the standard's own, 1 to 100; null: it can't be told. */
    fun of(file: ByteArray): Int? {
        fun at(i: Int) = file[i].toInt() and 0xff
        if (file.size < 4 || at(0) != 0xff || at(1) != 0xd8) return null
        var i = 2
        while (i + 4 < file.size && at(i) == 0xff) {
            // The picture itself begins: no table came before it.
            if (at(i + 1) == 0xda) return null
            if (at(i + 1) == 0xdb) {
                val wide = at(i + 4) shr 4 != 0
                val from = i + 5
                if (from + (if (wide) 128 else 64) > file.size) return null
                val sum = (0 until 64).sumOf { if (wide) at(from + it * 2) * 256 + at(from + it * 2 + 1) else at(from + it) }
                if (sum <= 64) return 100
                val scale = sum * 100.0 / STANDARD_SUM
                return (if (scale <= 100) (200 - scale) / 2 else 5_000 / scale).roundToInt()
            }
            i += 2 + at(i + 2) * 256 + at(i + 3)
        }
        return null
    }
}
