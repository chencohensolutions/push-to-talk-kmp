package com.chencohen.ptt.film

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EncoderHeadsTest {
    @Test
    fun onlyTheRangeDiffers() {
        val limited = byteArrayOf(0, 0, 0, 1, 0x42, 0x01, 0x12, 0x28)
        fun with(at: Int, bits: Int) = limited.copyOf().also { it[at] = (it[at].toInt() xor bits).toByte() }
        assertTrue(EncoderHeads.oneBitApart(limited, with(6, 0x10)))
        assertTrue(EncoderHeads.oneBitApart(limited, with(7, 0x80)))
        assertFalse(EncoderHeads.oneBitApart(limited, limited))
        assertFalse(EncoderHeads.oneBitApart(limited, with(6, 0x30)))
        assertFalse(EncoderHeads.oneBitApart(limited, with(6, 1).also { it[7] = 0 }))
        assertFalse(EncoderHeads.oneBitApart(limited, limited + 1))
    }
}
