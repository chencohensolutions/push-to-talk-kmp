package com.chencohen.ptt.media

import com.chencohen.ptt.film.FileBytes

/** An open file, read here and there. */
class ChannelBytes(private val channel: java.nio.channels.FileChannel) : FileBytes {
    override val size: Long = channel.size()
    override fun read(at: Long, n: Int): ByteArray {
        val into = java.nio.ByteBuffer.allocate(n)
        while (into.hasRemaining() && channel.read(into, at + into.position()) >= 0) Unit
        return into.array().copyOf(into.position())
    }
}
