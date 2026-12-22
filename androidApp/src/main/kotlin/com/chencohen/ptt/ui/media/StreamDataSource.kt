package com.chencohen.ptt.ui.media

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.chencohen.ptt.media.OriginalStream
import kotlinx.coroutines.runBlocking
import java.io.IOException

/**
 * The player's door to an original video streamed from the server (OriginalState.Streaming, 2026-11-28, hen): each
 * open (the start, or a seek) reads it from that byte on, opened piece by piece in memory, nothing written to the phone.
 * ExoPlayer calls it on its loading thread, so waiting for a piece there is fine.
 */
@OptIn(UnstableApi::class)
internal class StreamDataSource(
    /** Where to stop reading; null: at the end. Asked at each piece, as a film being filmed may turn out to be cut off. */
    private val until: () -> Long?,
    private val open: (position: Long) -> OriginalStream?,
) : BaseDataSource(true) {
    private var stream: OriginalStream? = null
    private var piece = ByteArray(0)
    private var at = 0
    private var left = 0L
    private var from = 0L
    private var uri: Uri? = null

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val opened = open(dataSpec.position) ?: throw IOException("The original can't be streamed")
        stream = opened
        uri = dataSpec.uri
        piece = ByteArray(0)
        at = 0
        from = dataSpec.position
        val asked = dataSpec.length != C.LENGTH_UNSET.toLong()
        // A film that is still filmed has no length yet.
        val known = opened.length >= 0
        left = if (known) if (asked) minOf(dataSpec.length, opened.length) else opened.length else if (asked) dataSpec.length else Long.MAX_VALUE
        transferStarted(dataSpec)
        return if (known || asked) left else C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (left <= 0) return C.RESULT_END_OF_INPUT
        val room = until()?.let { it - from } ?: Long.MAX_VALUE
        if (room <= 0) return C.RESULT_END_OF_INPUT
        if (at >= piece.size) {
            val next = try {
                runBlocking { stream?.read() }
            } catch (e: Exception) {
                throw IOException(e)
            } ?: return C.RESULT_END_OF_INPUT
            piece = next
            at = 0
        }
        val n = minOf(length.toLong(), (piece.size - at).toLong(), left, room).toInt()
        System.arraycopy(piece, at, buffer, offset, n)
        at += n
        left -= n
        from += n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        stream?.close()
        stream = null
        if (uri != null) {
            uri = null
            transferEnded()
        }
    }

    class Factory(private val until: () -> Long? = { null }, private val open: (position: Long) -> OriginalStream?) : DataSource.Factory {
        override fun createDataSource(): DataSource = StreamDataSource(until, open)
    }
}
