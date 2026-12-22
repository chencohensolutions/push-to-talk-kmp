package com.chencohen.ptt.ui.media

import android.content.Context
import android.util.Log
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.text.SubtitleParser
import com.chencohen.ptt.media.live.LiveFilmWatch
import com.chencohen.ptt.media.live.LiveTimeline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * A film of Film live as it plays, while it is filmed or after (hen, 2026-12-21): from the live moment, or from anywhere
 * since its start. One at a time in the app ([FilmPlays]), so the chat's bubble and the full screen show the same one, and
 * nothing is downloaded but what plays.
 */
@OptIn(UnstableApi::class)
internal class FilmPlay(context: Context, val key: String, private val watch: LiveFilmWatch, start: Start) {
    /** Where to begin: at [ms]; null: live, or a film that is over from its start. [playing]: at once. */
    class Start(val ms: Long? = null, val playing: Boolean = true)

    var timeline by mutableStateOf(watch.timeline.value)
        private set
    var position by mutableLongStateOf(start.ms ?: 0L)
        private set
    var playing by mutableStateOf(start.playing)
        private set

    /** It plays what is live, a few seconds behind the stage. */
    var live by mutableStateOf(false)
        private set

    /** Nothing more arrived: the picture holds. */
    var waiting by mutableStateOf(false)
        private set
    var ended by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    /** Its first picture is drawn. */
    var shown by mutableStateOf(false)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Who watches wants to be live; not once they went back or paused.
    private var wantsLive = false
    private var waitingSince = 0L

    private val player: ExoPlayer = ExoPlayer.Builder(context).setLoadControl(viewerLoadControl()).build().apply {
        // The film gives way to a talk that comes in, and goes on after it.
        setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        playWhenReady = start.playing
        addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() { shown = true }
            override fun onPlaybackStateChanged(state: Int) { ended = state == Player.STATE_ENDED }
            override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) { playing = on }
            override fun onPlayerError(error: PlaybackException) {
                // A film cut off by a lost phone may stop in the middle of a second.
                val over = watch.timeline.value.let { it.over && currentPosition >= it.lengthMs - 3_000 }
                Log.w("TalkFilm", "playing the film (over: $over)", error)
                if (over) ended = true else failed = true
            }
        })
    }

    init {
        scope.launch { watch.timeline.collect { timeline = it } }
        scope.launch {
            try {
                watch.follow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("TalkFilm", "the film's index", e)
                if (watch.timeline.value.lengthMs == 0L) failed = true
            }
        }
        scope.launch {
            val known = watch.timeline.first { it.lengthMs > 0 }
            wantsLive = start.ms == null && !known.over
            val from = start.ms?.coerceIn(0, known.lengthMs) ?: if (known.over) 0L else known.liveStart()
            val source = ProgressiveMediaSource.Factory(
                StreamDataSource.Factory({ watch.timeline.value.cutAt }) { at -> watch.open(at) },
                ExtractorsFactory { arrayOf(FilmExtractor { watch.timeline.value }) },
            ).createMediaSource(MediaItem.fromUri("talk://film/$key"))
            player.setMediaSource(source, from)
            player.prepare()
            while (true) {
                tick()
                delay(TICK_MS)
            }
        }
    }

    private fun tick() {
        position = player.currentPosition
        val behind = timeline.lengthMs - position
        live = !ended && playing && timeline.live(position)
        val holds = player.playbackState == Player.STATE_BUFFERING && playing
        if (!holds) waitingSince = 0 else if (waitingSince == 0L) waitingSince = System.currentTimeMillis()
        waiting = holds && System.currentTimeMillis() - waitingSince > WAITING_MS && behind < LiveTimeline.LIVE_WITHIN_MS
        // Each wait leaves a live viewer further behind: a little faster, which isn't heard, until they are close again.
        val hurry = wantsLive && playing && !timeline.over && behind > FAR_MS && player.totalBufferedDuration > ROOM_MS
        // Before its first picture it shows nothing yet.
        if (shown) watch.shows(position, moving = playing && !ended && player.playbackState == Player.STATE_READY, paused = !playing || ended)
        val easy = !wantsLive || timeline.over || behind < NEAR_MS || player.totalBufferedDuration < ROOM_MS / 2
        if (hurry) player.setPlaybackSpeed(HURRY) else if (easy && player.playbackParameters.speed != 1f) player.setPlaybackSpeed(1f)
    }

    fun toggle() {
        if (playing && !ended) {
            wantsLive = false
            player.pause()
            return
        }
        if (ended) seek(0)
        player.play()
    }

    fun pause() = player.pause()

    /** To [ms] of the film; beside a marked moment, to it. */
    fun seek(ms: Long) {
        val near = timeline.marks.minByOrNull { kotlin.math.abs(it - ms) }?.takeIf { kotlin.math.abs(it - ms) < timeline.lengthMs / 50 }
        go((near ?: ms).coerceIn(0, maxOf(0, timeline.lengthMs - 1)), toLive = false)
    }

    /** To exactly [ms], playing or not. */
    fun on(ms: Long, playing: Boolean) {
        go(ms.coerceIn(0, maxOf(0, timeline.lengthMs - 1)), toLive = false)
        if (playing) player.play() else player.pause()
    }

    /** Where it is now; its start once it ended. */
    fun place(): Long = if (ended) 0 else player.currentPosition

    fun toLive() {
        go(timeline.liveStart(), toLive = !timeline.over)
        player.play()
    }

    private fun go(ms: Long, toLive: Boolean) {
        wantsLive = toLive
        ended = false
        player.setPlaybackSpeed(1f)
        player.seekTo(ms)
        position = ms
    }

    /** Soft while I push over it: they'd hear the film again through my microphone. */
    fun soft(on: Boolean) { player.volume = if (on) 0.15f else 1f }

    fun draw(view: TextureView) = player.setVideoTextureView(view)

    fun release() {
        position = player.currentPosition
        watch.left()
        scope.cancel()
        player.release()
    }

    private companion object {
        const val TICK_MS = 250L
        const val WAITING_MS = 1_500L
        const val FAR_MS = 5_000L
        const val NEAR_MS = 3_500L
        const val ROOM_MS = 2_500L
        const val HURRY = 1.05f
    }
}

/**
 * The film that plays now, if any. It stops when nothing shows it any more and when the app is left, and where it was is
 * remembered until the app closes.
 */
internal object FilmPlays {
    var current by mutableStateOf<FilmPlay?>(null)
        private set
    /** The full screen has the picture, over the chat's bubble. */
    var full by mutableStateOf(false)
        private set

    /** I push over the film: what plays is soft. */
    var soft = false
        set(value) {
            field = value
            current?.soft(value)
        }

    @Composable
    fun Full() = DisposableEffect(Unit) {
        full = true
        onDispose { full = false }
    }

    private val left = HashMap<String, Long>()
    private var shows = 0

    fun of(key: String): FilmPlay? = current?.takeIf { it.key == key }

    fun play(context: Context, key: String, watch: LiveFilmWatch?, start: FilmPlay.Start = FilmPlay.Start(left[key])): FilmPlay? {
        of(key)?.let { return it }
        watch ?: return null
        stop()
        return FilmPlay(context.applicationContext, key, watch, start).also { current = it; it.soft(soft) }
    }

    fun stop() {
        val was = current ?: return
        current = null
        was.release()
        // Live, or at its end: next time from the live moment, or the start.
        if (was.live || was.ended || was.failed) left.remove(was.key) else left[was.key] = was.position
    }

    /**
     * The film's original plays on the whole screen, by a player of its own: it goes on from where this one was ([at]), and
     * this one stands still. What is returned puts this one where the original was, once that closed.
     */
    fun takeOver(key: String, at: PlayAt): () -> Unit {
        val was = of(key)
        if (was != null) {
            at.position = was.place()
            at.playing = was.playing || was.ended
            was.pause()
        } else {
            left[key]?.let { at.position = it }
        }
        return {
            val ms = if (at.ended) 0L else at.position
            if (ms > 0) left[key] = ms else left.remove(key)
            of(key)?.on(ms, playing = at.playing && !at.ended)
        }
    }

    /** Something on screen shows film [key] while this is composed. */
    @Composable
    fun Shows(key: String) {
        DisposableEffect(key) {
            shows++
            onDispose {
                shows--
                // The bubble and the full screen hand over within a frame or two.
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (shows == 0) stop() }, 300)
            }
        }
        // hen: "when user exit the app he stopped downloading".
        LifecycleStartEffect(key) { onStopOrDispose { if (lifecycle.currentState < androidx.lifecycle.Lifecycle.State.STARTED) stop() } }
    }
}

/** [play]'s picture; the one composed last has it, and it comes back to the one under it. */
@Composable
internal fun FilmPicture(play: FilmPlay, onTop: Boolean, modifier: Modifier) {
    AndroidView(
        factory = { TextureView(it) },
        modifier = modifier,
        update = { view ->
            view.keepScreenOn = play.playing && !play.ended
            if (onTop) play.draw(view)
        },
    )
}

/**
 * Media3's reader of fragmented MP4 with the film's own index to find a moment by: the film has none inside, because it is
 * sent while it is made.
 */
@OptIn(UnstableApi::class)
private class FilmExtractor(private val timeline: () -> LiveTimeline) : Extractor {
    private val inner = FragmentedMp4Extractor(SubtitleParser.Factory.UNSUPPORTED)

    private val map = object : SeekMap {
        override fun isSeekable() = true

        // Not said: it grows, and once all was read the player knows it by itself.
        override fun getDurationUs() = C.TIME_UNSET

        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            val part = timeline().part(timeUs / 1000) ?: return SeekMap.SeekPoints(SeekPoint.START)
            return SeekMap.SeekPoints(SeekPoint(part.atMs * 1000, part.offset))
        }
    }

    override fun sniff(input: androidx.media3.extractor.ExtractorInput) = inner.sniff(input)

    override fun init(output: ExtractorOutput) = inner.init(object : ExtractorOutput by output {
        override fun seekMap(seekMap: SeekMap) = output.seekMap(map)
    })

    override fun read(input: androidx.media3.extractor.ExtractorInput, seekPosition: androidx.media3.extractor.PositionHolder) = inner.read(input, seekPosition)
    override fun seek(position: Long, timeUs: Long) = inner.seek(position, timeUs)
    override fun release() = inner.release()
}
