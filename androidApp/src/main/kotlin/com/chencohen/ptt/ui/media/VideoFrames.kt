package com.chencohen.ptt.ui.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.chencohen.ptt.media.OriginalStream
import com.chencohen.ptt.media.SeekPicture
import com.chencohen.ptt.media.live.LiveFilmWatch
import com.chencohen.ptt.talk.TalkVideo
import com.chencohen.ptt.ui.talk.ClipThumbs
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Small pictures of a video's moments, for the finger on its bar ([SeekPicture]; hen, 2026-12-22). Read as they are asked
 * for, one at a time and off the main thread; the last ones are kept. A moment's picture is the nearest one that stands by
 * itself in the video, so nothing before it is decoded.
 */
internal abstract class VideoFrames {
    private val one = Dispatchers.IO.limitedParallelism(1)
    private val kept = LruCache<Long, Bitmap>(KEPT)
    private var failures = 0

    @Volatile protected var closed = false
        private set

    /** The picture at [ms]; null: none can be had. */
    suspend fun at(ms: Long): Bitmap? = kept.get(ms) ?: withContext(one) {
        if (closed || failures >= TRIES) return@withContext null
        try {
            read(ms)?.also { kept.put(ms, it); failures = 0 } ?: null.also { failures++ }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failures++
            if (!closed) Log.w("TalkMedia", "no picture for the bar", e)
            null
        }
    }

    protected abstract suspend fun read(ms: Long): Bitmap?

    protected open fun release() {}

    /** Nothing more is read; what is being read stops. */
    open fun close() {
        closed = true
        CoroutineScope(one).launch { runCatching { release() } }
    }

    private companion object {
        const val KEPT = 48
        const val TRIES = 4
    }
}

@Composable
internal fun rememberFrames(key: Any?, make: () -> VideoFrames?): VideoFrames? {
    val frames = remember(key) { make() }
    DisposableEffect(frames) { onDispose { frames?.close() } }
    return frames
}

/** The largest side pictures are read at, for a dense screen. */
private fun box(context: Context): Pair<Int, Int> = context.resources.displayMetrics.density.let { (SeekPicture.WIDE * it).roundToInt() to (SeekPicture.TALL * it).roundToInt() }

private fun MediaMetadataRetriever.small(ms: Long, box: Pair<Int, Int>): Bitmap? =
    getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, box.first, box.second)

private fun retriever(from: (MediaMetadataRetriever) -> Unit): MediaMetadataRetriever {
    val made = MediaMetadataRetriever()
    try {
        from(made)
    } catch (e: Exception) {
        made.release()
        throw e
    }
    return made
}

/** A video on this phone. */
internal class FileFrames(private val context: Context, private val uri: Uri) : VideoFrames() {
    private var opened: MediaMetadataRetriever? = null

    override suspend fun read(ms: Long): Bitmap? =
        (opened ?: retriever { it.setDataSource(context, uri) }.also { opened = it }).small(ms, box(context))

    override fun release() { opened?.release() }
}

/** A video read from the server through [source] as it plays: only the bytes its pictures need, which the player then has too. */
@OptIn(UnstableApi::class)
internal class SourceFrames(private val context: Context, private val source: DataSource.Factory, private val spec: DataSpec) : VideoFrames() {
    private var opened: MediaMetadataRetriever? = null
    private var bytes: SourceBytes? = null

    override suspend fun read(ms: Long): Bitmap? =
        (opened ?: retriever { it.setDataSource(bytes ?: SourceBytes(source, spec).also { b -> bytes = b }) }.also { opened = it }).small(ms, box(context))

    override fun close() {
        bytes?.stop()
        super.close()
    }

    override fun release() {
        opened?.release()
        bytes?.close()
    }
}

/** [factory]'s bytes from anywhere, in blocks: the reader of a video asks for a few bytes at a time, here and there. */
@OptIn(UnstableApi::class)
private class SourceBytes(private val factory: DataSource.Factory, private val spec: DataSpec) : MediaDataSource() {
    private val blocks = LruCache<Long, ByteArray>(BLOCKS)
    private var source: DataSource? = null
    private var at = 0L
    private var size = -1L

    @Volatile private var stopped = false

    fun stop() { stopped = true }

    @Synchronized
    override fun getSize(): Long {
        if (size < 0) block(0)
        return size
    }

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size == 0) return 0
        val block = block(position / BLOCK) ?: return -1
        val from = (position % BLOCK).toInt()
        if (from >= block.size) return -1
        val n = minOf(size, block.size - from)
        System.arraycopy(block, from, buffer, offset, n)
        return n
    }

    private fun block(number: Long): ByteArray? {
        blocks.get(number)?.let { return it }
        val start = number * BLOCK
        if (size in 0..start) return null
        if (source == null || at != start) {
            shut()
            val fresh = factory.createDataSource()
            val left = fresh.open(spec.buildUpon().setPosition(start).build())
            source = fresh
            at = start
            if (size < 0 && left != C.LENGTH_UNSET.toLong()) size = start + left
        }
        val out = ByteArray(BLOCK)
        var filled = 0
        while (filled < BLOCK) {
            if (stopped) throw IOException("Closed")
            val n = source!!.read(out, filled, BLOCK - filled)
            if (n == C.RESULT_END_OF_INPUT) break
            filled += n
        }
        at += filled
        if (filled == 0) return null
        return (if (filled == BLOCK) out else out.copyOf(filled)).also { blocks.put(number, it) }
    }

    private fun shut() {
        runCatching { source?.close() }
        source = null
    }

    @Synchronized
    override fun close() = shut()

    private companion object {
        const val BLOCK = 64 shl 10
        const val BLOCKS = 64
    }
}

/**
 * A film of Film live, also while it is filmed: its file has no index inside, so the second that shows a moment is read by
 * [watch]'s, and made a video of its own with the file's beginning.
 */
internal class FilmFrames(private val context: Context, private val watch: LiveFilmWatch) : VideoFrames() {
    private var head: ByteArray? = null

    override suspend fun read(ms: Long): Bitmap? {
        val timeline = watch.timeline.value
        val first = timeline.part(0) ?: return null
        // The last second there is ends where the next will begin, which isn't known yet: the one before it.
        val last = timeline.part(timeline.lengthMs) ?: return null
        val part = timeline.part(ms)?.let { if (it.offset < last.offset) it else timeline.part(it.atMs - 1) } ?: return null
        val next = timeline.part(part.atMs + part.lastsMs + 1)?.takeIf { it.offset > part.offset } ?: return null
        val begin = head ?: bytes(0, first.offset.toInt()).also { head = it }
        val video = begin + bytes(part.offset, (next.offset - part.offset).toInt())
        val retriever = retriever { it.setDataSource(Whole(video)) }
        return try {
            retriever.small(part.atMs, box(context))
        } finally {
            retriever.release()
        }
    }

    private suspend fun bytes(from: Long, count: Int): ByteArray {
        require(count in 1..MOST) { "A second of $count bytes" }
        val out = ByteArray(count)
        var filled = 0
        val stream: OriginalStream = watch.open(from)
        try {
            while (filled < count) {
                if (closed) throw IOException("Closed")
                val piece = stream.read() ?: throw IOException("The film ended early")
                val n = minOf(piece.size, count - filled)
                piece.copyInto(out, filled, 0, n)
                filled += n
            }
        } finally {
            stream.close()
        }
        return out
    }

    private class Whole(private val bytes: ByteArray) : MediaDataSource() {
        override fun getSize() = bytes.size.toLong()
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= bytes.size) return -1
            val n = minOf(size, bytes.size - position.toInt())
            System.arraycopy(bytes, position.toInt(), buffer, offset, n)
            return n
        }
        override fun close() {}
    }

    private companion object {
        const val MOST = 16 shl 20
    }
}

/** A push's video, whose [frames] are in memory already. */
internal class PushFrames(frames: List<TalkVideo.Frame>) : VideoFrames() {
    private val keys = frames.filter { it.key }

    override suspend fun read(ms: Long): Bitmap? = (keys.lastOrNull { it.ptsMs <= ms } ?: keys.firstOrNull())?.let { ClipThumbs.decode(it) }
}
