package com.chencohen.ptt.film

/** Bytes put together in an MP4's own order (big-endian), growing as they come. */
internal class ByteWriter(room: Int = 1024) {
    private var bytes = ByteArray(room)
    var size = 0
        private set

    private fun more(n: Int) {
        if (size + n > bytes.size) bytes = bytes.copyOf(maxOf(bytes.size * 2, size + n))
    }

    fun u8(v: Int) {
        more(1)
        bytes[size++] = v.toByte()
    }

    fun u16(v: Int) {
        u8(v ushr 8)
        u8(v)
    }

    fun u32(v: Long) {
        u16((v ushr 16).toInt())
        u16(v.toInt())
    }

    fun u32(v: Int) = u32(v.toLong())

    fun u64(v: Long) {
        u32(v ushr 32)
        u32(v)
    }

    fun put(v: ByteArray, from: Int = 0, until: Int = v.size) {
        more(until - from)
        v.copyInto(bytes, size, from, until)
        size += until - from
    }

    fun zeros(n: Int) = repeat(n) { u8(0) }

    /** Four letters, one byte each (an MP4's "©" is one byte too). */
    fun name(four: String) = four.forEach { u8(it.code) }

    /** A box [four] of what [inside] puts. */
    fun box(four: String, inside: ByteWriter.() -> Unit) {
        val at = size
        u32(0)
        name(four)
        inside()
        patch(at, size - at)
    }

    /** A box that begins with its version and flags. */
    fun full(four: String, version: Int = 0, flags: Int = 0, inside: ByteWriter.() -> Unit) = box(four) {
        u8(version)
        u8(flags ushr 16)
        u16(flags)
        inside()
    }

    fun patch(at: Int, v: Int) {
        for (i in 0 until 4) bytes[at + i] = (v ushr (24 - 8 * i)).toByte()
    }

    fun bytes(): ByteArray = bytes.copyOf(size)
}
