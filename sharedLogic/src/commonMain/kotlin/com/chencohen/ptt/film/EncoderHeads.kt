package com.chencohen.ptt.film

/** What two H.265 encoders say at their beginning (VPS, SPS and PPS), when one goes on where the other ended in a film. */
object EncoderHeads {
    /**
     * The two differ in one bit. Two encoders set up alike, of which one says its colours use the full range and the other
     * the limited one, differ in just that.
     */
    fun oneBitApart(a: ByteArray, b: ByteArray): Boolean =
        a.size == b.size && a.indices.sumOf { ((a[it].toInt() xor b[it].toInt()) and 0xFF).countOneBits() } == 1
}
