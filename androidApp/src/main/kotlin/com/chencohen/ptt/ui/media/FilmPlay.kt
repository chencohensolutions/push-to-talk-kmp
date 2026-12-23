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
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.text.SubtitleParser
import com.chencohen.ptt.media.SeekPicture
import com.chencohen.ptt.media.live.LiveFilmWatch
import com.chencohen.ptt.media.live.LivePace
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
 * nothing is downloaded but what plays. [given]: the player of the film's original, from the full screen: it plays on here.
 */
@OptIn(UnstableApi::class)
internal class FilmPlay(context: Context, val key: String, private val watch: LiveFilmWatch, start: Start, private val given: ExoPlayer? = null) {
    /** Where to begin: at [ms]; null: live, or a film that is over from its start. [playing]: at once. */
    class Start(val ms: Long? = null, val playing: Boolean = true)

    var timeline by mutableStateOf(watch.timeline.value)
        private set
    var position by mutableLongStateOf(start.ms ?: 0L)
        private set
    var playing by mutableStateOf(start.playing)
        private set

    /** It plays what is live, a second or two behind the stage. */
    var live by mutableStateOf(false)
        private set

    /** Nothing more arrived: the picture holds. */
    var waiting by mutableStateOf(false)
        private set
    var ended by mutableStateOf(given?.playbackState == Player.STATE_ENDED)
        private set
    var failed by mutableStateOf(false)
        private set

    /** It waits for what it plays. */
    var loading by mutableStateOf(false)
        private set

    /** How far it is read ahead. */
    var loaded by mutableLongStateOf(0L)
        private set

    /** Its first picture is drawn. */
    var shown by mutableStateOf(given != null)
        private set

    /** Who draws it now. */
    private var view: TextureView? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Who watches wants to be live; not once they went back or paused.
    private var wantsLive = false
    private var waitingSince = 0L
    private val pace = LivePace()

    // It plays, and didn't jump since: when it holds now, more came too late.
    private var flowing = false
    private var focus = true

    private val player: ExoPlayer = (given ?: ExoPlayer.Builder(context).setLoadControl(filmLoadControl()).build()).apply {
        // The film gives way to a talk that comes in, and goes on after it. A given one keeps its own kind of sound, or it would break off.
        // In silence it leaves alone what else plays on the phone.
        focus = given != null || !FilmPlays.off
        setAudioAttributes(given?.audioAttributes ?: AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), focus)
        if (given == null) playWhenReady = start.playing
        if (given == null && FilmPlays.off) volume = 0f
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
        if (given != null) scope.launch {
            while (true) {
                position = player.currentPosition
                loaded = player.bufferedPosition
                loading = playing && player.playbackState == Player.STATE_BUFFERING
                delay(TICK_MS)
            }
        } else scope.launch {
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
        loaded = player.bufferedPosition
        loading = holds
        waiting = holds && System.currentTimeMillis() - waitingSince > WAITING_MS && behind < LiveTimeline.LIVE_WITHIN_MS
        val follows = wantsLive && playing && !timeline.over
        val now = System.currentTimeMillis()
        if (holds && flowing && follows && timeline.pausedAt == null) pace.waited(now)
        flowing = playing && !ended && player.playbackState == Player.STATE_READY
        // The start and each wait leave a live viewer further behind: a little faster, which isn't heard, until they are close again.
        val speed = if (follows) pace.speed(now, behind, player.totalBufferedDuration, timeline.small) else 1f
        if (player.playbackParameters.speed != speed) player.setPlaybackSpeed(speed)
        // Before its first picture it shows nothing yet.
        if (shown) watch.shows(position, moving = playing && !ended && player.playbackState == Player.STATE_READY, paused = !playing || ended)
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
        val near = timeline.marks.minByOrNull { kotlin.math.abs(it - ms) }?.takeIf { kotlin.math.abs(it - ms) < length() / 50 }
        go((near ?: ms).coerceIn(0, maxOf(0, length() - 1)), toLive = false)
    }

    /** [by] back or on, from where it is; on past what there is yet: live. */
    fun skip(by: Long) {
        val to = SeekPicture.skip(place(), by, length(), going = given == null && !timeline.over) ?: return toLive()
        go(to, toLive = false)
    }

    private fun length() = if (given != null) player.duration.coerceAtLeast(0) else timeline.lengthMs

    /** To exactly [ms], standing still. */
    fun standAt(ms: Long) {
        go(ms.coerceIn(0, maxOf(0, length() - 1)), toLive = false)
        player.pause()
    }

    /** Small pictures of its moments, for a finger on the bar. */
    fun frames(context: Context): VideoFrames = FilmFrames(context, watch)

    /** The picture it shows now, as large as it is shown. */
    fun still(): android.graphics.Bitmap? = view?.takeIf { it.isAvailable }?.bitmap

    /** How bright the picture is in a part of the window (pixels). */
    fun glance(x: Float, y: Float, width: Float, height: Float): Float? = view?.brightness(x, y, width, height)

    /** Moves to another view by [move]; back once its picture is seen there. */
    suspend fun moves(move: () -> Unit) = VideoHandOver.seen(player, move)

    /** Where it is now; its start once it ended. */
    fun place(): Long = if (ended) 0 else player.currentPosition

    fun toLive() {
        go(timeline.liveStart(), toLive = !timeline.over)
        player.play()
    }

    private fun go(ms: Long, toLive: Boolean) {
        wantsLive = toLive
        ended = false
        flowing = false
        pace.jumped()
        player.setPlaybackSpeed(1f)
        player.seekTo(ms)
        position = ms
    }

    /** Soft while I push over it: they'd hear the film again through my microphone. */
    fun loud(soft: Boolean, muted: Boolean) {
        player.volume = if (muted) 0f else if (soft) 0.15f else 1f
        if (given == null && focus == muted) {
            focus = !muted
            player.setAudioAttributes(player.audioAttributes, focus)
        }
    }

    fun draw(view: TextureView) {
        this.view = view
        player.setVideoTextureView(view)
    }

    fun release() {
        position = player.currentPosition
        watch.left()
        scope.cancel()
        player.release()
    }

    private companion object {
        const val TICK_MS = 250L
        const val WAITING_MS = 1_500L
    }
}

/**
 * The viewer's read-ahead ([viewerLoadControl]), but it begins with less in hand: a live film has only about a second to have, and
 * waiting for all of it would be that much more delay.
 */
@OptIn(UnstableApi::class)
private fun filmLoadControl(): LoadControl = DefaultLoadControl.Builder()
    .setBufferDurationsMs(5_000, 15_000, 300, 700)
    .setTargetBufferBytes(VIEWER_BUFFER_BYTES)
    .setPrioritizeTimeOverSizeThresholds(false)
    .build()

/**
 * The film that plays now, if any. It stops when nothing shows it any more and when the app is left, and where it was is
 * remembered until the app closes.
 */
internal object FilmPlays {
    var current by mutableStateOf<FilmPlay?>(null)
        private set
    /** What is over the chat and shows its films, the last on top: a message's page, the full screen. */
    private val tops = androidx.compose.runtime.mutableStateListOf<Any>()

    /** Who has the picture now; null: the chat's bubble. */
    val top: Any? get() = tops.lastOrNull()

    /** I push over the film: what plays is soft. */
    var soft = false
        set(value) {
            field = value
            current?.loud(under, off)
        }

    private val under get() = soft || talked

    /** Someone is heard pushing over the film: it is soft for them too (FilmWatch). */
    var talked = false
        set(value) {
            if (field == value) return
            field = value
            current?.loud(under, off)
        }

    /** The films' sound is off, until it is turned on or the app closes. */
    var muted by mutableStateOf(false)
        private set

    /** What plays began by itself, in silence ([byItself]), and nobody asked for its sound yet. */
    var quiet by mutableStateOf(false)
        private set
    val off: Boolean get() = muted || quiet

    fun mute(on: Boolean) {
        muted = on
        quiet = false
        current?.loud(under, on)
    }

    /** It is watched now, by hand: with its sound, unless the films' is off. */
    fun asked() {
        if (!quiet) return
        quiet = false
        current?.loud(under, muted)
    }

    /** Film [key] plays as its turn in the chat comes, in silence. */
    fun byItself(context: Context, key: String, watch: () -> LiveFilmWatch?) {
        val was = of(key)
        if (was?.failed == true) return
        quiet = true
        if (was == null) {
            play(context, key, watch())
            return
        }
        was.loud(under, true)
        if (!was.playing || was.ended) was.toggle()
    }

    /** Scrolled away while it played by itself: nothing more is downloaded, and it goes on from here the next time. */
    fun rest(key: String) { if (quiet && top == null && of(key) != null) stop() }

    /** Its sound off in the chat: it goes on as one that plays by itself. */
    fun hush() {
        quiet = true
        current?.loud(under, true)
    }

    /** What this is composed in is over the chat, and has the picture of the films in it; what is returned is its [top]. */
    @Composable
    fun over(): Any {
        val me = androidx.compose.runtime.remember { Any() }
        DisposableEffect(me) {
            tops += me
            onDispose { tops -= me }
        }
        return me
    }

    // The places in the chat, or in the page over it, that show the film that plays (FilmSeats): which is over the chat, and how much of each is seen.
    private class Seat(val top: Any?, var seen: Float = 0f)
    private val seats = LinkedHashMap<Any, Seat>()

    /** Which of them has the picture, in the chat (null) and in each page over it. */
    private val holders = androidx.compose.runtime.mutableStateMapOf<Any?, Any>()
    private var tapped: Any? = null

    /** Whether [place] has the film's picture. */
    fun has(place: Any, on: Any?): Boolean = top === on && holders[on] === place

    /** The film was played or moved by the controls of [place]: its picture goes there. */
    fun claim(place: Any) {
        tapped = place
        seats[place]?.let { holders[it.top] = place }
    }

    /** [seen] of [place] is on the screen. */
    fun seen(place: Any, seen: Float) {
        val seat = seats[place] ?: return
        if (seat.seen == seen) return
        seat.seen = seen
        choose(seat.top)
    }

    private fun choose(on: Any?) {
        val there = seats.filterValues { it.top === on }.mapValues { it.value.seen }
        val now = com.chencohen.ptt.media.live.FilmSeats.pick(there, holders[on] ?: tapped?.takeIf { it in there })
        if (now == null) holders.remove(on) else if (holders[on] !== now) holders[on] = now
    }

    /** [place], in what is [on] top (null: the chat), shows the film that plays while this is composed. */
    @Composable
    fun Seated(place: Any, on: Any?) = DisposableEffect(place, on) {
        seats[place] = Seat(on)
        choose(on)
        onDispose {
            seats.remove(place)
            choose(on)
        }
    }

    private val left = HashMap<String, Long>()
    private var shows = 0

    fun of(key: String): FilmPlay? = current?.takeIf { it.key == key }

    fun play(context: Context, key: String, watch: LiveFilmWatch?, start: FilmPlay.Start = FilmPlay.Start(left[key])): FilmPlay? {
        of(key)?.let { return it }
        watch ?: return null
        stop()
        return FilmPlay(context.applicationContext, key, watch, start).also { current = it; it.loud(under, off) }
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
     * this one stands still. What is returned stands this one where the original was, unless the original's player came here ([goOn]).
     */
    fun takeOver(key: String, at: PlayAt): () -> Unit {
        val was = of(key)
        if (was != null) {
            at.position = was.place()
            at.playing = was.playing || was.ended
            at.still = was.still()
            was.pause()
        } else {
            left[key]?.let { at.position = it }
        }
        return {
            if (!at.given) {
                val ms = if (at.ended) 0L else at.position
                if (ms > 0) left[key] = ms else left.remove(key)
                of(key)?.standAt(ms)
            }
        }
    }

    /** The full screen closes over the bubble: the film's original goes on there by the same [player], if the bubble is shown. */
    suspend fun goOn(context: Context, key: String, watch: LiveFilmWatch?, player: ExoPlayer) {
        if (shows == 0 || watch == null) return
        VideoHandOver.give(player) {
            stop()
            muted = player.volume == 0f
            quiet = false
            current = FilmPlay(context.applicationContext, key, watch, FilmPlay.Start(player.currentPosition, player.playWhenReady), given = player)
        }
    }

    /** The full screen closes over the bubble, which gets the picture of the player they share; the full screen's last one stays until then. */
    suspend fun toBubble(key: String) {
        val play = of(key) ?: return
        if (shows > 1) play.moves { tops.removeLastOrNull() }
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
    // A view of its own each time the picture comes to it: the old one's last picture would flash.
    androidx.compose.runtime.key(play, onTop) {
        AndroidView(
            factory = { TextureView(it).also { view -> if (onTop) play.draw(view) } },
            modifier = modifier,
            update = { view -> view.keepScreenOn = play.playing && !play.ended },
        )
    }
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
