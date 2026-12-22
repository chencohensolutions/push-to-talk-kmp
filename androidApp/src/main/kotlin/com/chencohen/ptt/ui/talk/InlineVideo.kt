package com.chencohen.ptt.ui.talk

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaFormat
import android.util.Log
import android.util.LruCache
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.chencohen.ptt.talk.TalkVideo

/**
 * A video burst playing in its bubble, silent, once, [from] a point in it (2026-11-24, hen: it plays as you scroll; once
 * since 2026-12-23, as every video). Its frames come from the clip kept on the phone; one decoder on its own thread draws
 * them into a TextureView at their own times, upright. [at]: where it is, a few times a second; [done]: it ended.
 */
@Composable
internal fun InlineVideo(id: String, modifier: Modifier = Modifier, from: Long = 0, at: (Long) -> Unit = {}, done: () -> Unit = {}) {
    val context = LocalContext.current
    var frames by remember(id) { mutableStateOf(InlineVideoFrames.cached(id)) }
    val told by androidx.compose.runtime.rememberUpdatedState(at)
    val ended by androidx.compose.runtime.rememberUpdatedState(done)
    // Its frames may not be on the phone yet (the burst still coming, or its upload not done): tried again until they are,
    // and after a few seconds the next video isn't kept waiting. A push kept with its voice only has none: over at once.
    LaunchedEffect(id) {
        var tries = 0
        while (frames == null && tries++ < 60) {
            frames = InlineVideoFrames.load(context, id)
            if (frames == null) {
                if (tries == WAIT_TRIES) ended()
                kotlinx.coroutines.delay(1_500)
            }
        }
        if (frames?.isEmpty() == true) ended()
    }
    val f = frames ?: return
    if (f.isEmpty()) return
    val loop = remember(id) { arrayOfNulls<VideoLoop>(1) }
    DisposableEffect(id) { onDispose { loop[0]?.stop(); loop[0] = null } }
    LaunchedEffect(id) {
        while (true) {
            val now = loop[0]
            if (now?.over == true) {
                ended()
                return@LaunchedEffect
            }
            now?.at?.let { told(it) }
            kotlinx.coroutines.delay(100)
        }
    }
    AndroidView(
        factory = { ctx ->
            TextureView(ctx).apply {
                isOpaque = false
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                        upright(this@apply, f.first().rotation)
                        val was = loop[0]
                        was?.stop()
                        loop[0] = VideoLoop(f, Surface(st), loop[0]?.at ?: from).also { it.start() }
                    }

                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = upright(this@apply, f.first().rotation)

                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        // Kept, stopped: a new surface goes on from where it was.
                        loop[0]?.stop()
                        return true
                    }

                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
            }
        },
        modifier = modifier,
    )
}

/** Not here after this many looks: the next video has its turn. */
private const val WAIT_TRIES = 3

/** The picture turned by its rotation and filling the view (the view has the upright picture's shape). */
private fun upright(view: TextureView, rotation: Int) {
    val w = view.width.toFloat()
    val h = view.height.toFloat()
    if (w <= 0f || h <= 0f) return
    val m = Matrix()
    val r = ((rotation % 360) + 360) % 360
    if (r != 0) {
        m.postRotate(r.toFloat(), w / 2, h / 2)
        if (r == 90 || r == 270) m.postScale(w / h, h / w, w / 2, h / 2)
    }
    view.setTransform(m)
}

/** The bursts' frames, a few kept in memory. */
internal object InlineVideoFrames {
    private val cache = LruCache<String, List<TalkVideo.Frame>>(6)

    fun cached(id: String): List<TalkVideo.Frame>? = cache.get(id)

    /** Null: it isn't on the phone yet; empty: it has no pictures. */
    suspend fun load(context: Context, id: String): List<TalkVideo.Frame>? {
        cache.get(id)?.let { return it }
        val contents = runCatching { com.chencohen.ptt.clipContents(context, id) }.getOrNull() ?: return null
        // From the first key frame (a decoder starts there).
        val first = contents.frames.indexOfFirst { it.key }
        val frames = if (first < 0) emptyList() else contents.frames.drop(first)
        if (frames.isNotEmpty()) cache.put(id, frames)
        return frames
    }
}

/** Decodes [frames] into [surface] at their times, [from] a point in them to the end, unless [stop]ped. */
private class VideoLoop(all: List<TalkVideo.Frame>, private val surface: Surface, private val from: Long) {
    @Volatile private var running = true

    /** From the key frame at or before it. */
    private val frames = all.drop(all.indexOfLast { it.key && it.ptsMs <= from }.coerceAtLeast(0))

    /** Where it is. */
    @Volatile var at = from
        private set

    /** Played to its end, or it can't be played. */
    @Volatile var over = false
        private set
    private var thread: Thread? = null

    fun start() {
        thread = Thread({ run() }, "inline-video").also { it.start() }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
    }

    private fun run() {
        val first = frames.first()
        val mime = when (first.codec) {
            TalkVideo.H265 -> MediaFormat.MIMETYPE_VIDEO_HEVC
            TalkVideo.H264 -> MediaFormat.MIMETYPE_VIDEO_AVC
            else -> MediaFormat.MIMETYPE_VIDEO_VP8
        }
        val dec = try {
            MediaCodec.createDecoderByType(mime).apply {
                configure(MediaFormat.createVideoFormat(mime, com.chencohen.ptt.talk.AndroidTalkVideoCapture.WIDTH, com.chencohen.ptt.talk.AndroidTalkVideoCapture.HEIGHT), surface, null, 0)
                start()
            }
        } catch (e: Exception) {
            Log.w("InlineVideo", "no decoder", e)
            over = true
            surface.release()
            return
        }
        val info = MediaCodec.BufferInfo()
        val base = first.ptsMs
        try {
            val start = maxOf(from, base)
            val startNs = System.nanoTime() - (start - base) * 1_000_000
            var next = 0
            var ended = false
            while (running && !ended) {
                if (next < frames.size) {
                    val i = dec.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val f = frames[next++]
                        dec.getInputBuffer(i)!!.apply { clear(); put(f.data) }
                        dec.queueInputBuffer(i, 0, f.data.size, (f.ptsMs - base) * 1000, if (f.key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    }
                } else if (next == frames.size) {
                    val i = dec.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        next++
                    }
                }
                val o = dec.dequeueOutputBuffer(info, 5_000)
                if (o >= 0) {
                    // Shown at its own time.
                    val due = startNs + info.presentationTimeUs * 1000
                    val wait = (due - System.nanoTime()) / 1_000_000
                    if (wait > 0) Thread.sleep(wait.coerceAtMost(500))
                    // Those before where it begins are only decoded.
                    val ms = base + info.presentationTimeUs / 1000
                    dec.releaseOutputBuffer(o, info.size > 0 && running && ms >= start)
                    if (info.size > 0 && ms >= start) at = ms
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) ended = true
                }
            }
            if (running) over = true
        } catch (_: InterruptedException) {
        } catch (e: Exception) {
            Log.w("InlineVideo", "playing", e)
            over = true
        } finally {
            runCatching { dec.stop() }
            runCatching { dec.release() }
            runCatching { surface.release() }
        }
    }
}
