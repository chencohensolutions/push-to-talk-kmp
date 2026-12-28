package com.chencohen.ptt.ui.film

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import com.chencohen.ptt.film.EncoderHeads
import com.chencohen.ptt.film.FilmPlace
import com.chencohen.ptt.film.FilmPlaceTrack
import com.chencohen.ptt.film.LiveMp4
import com.chencohen.ptt.media.live.LiveFilm
import com.chencohen.ptt.media.live.LiveFilms
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt

/**
 * One MP4 being written: a picture and a sound track, both starting at the first picture, and beside them where it was
 * filmed as that changes ([place]). How it is written is [OriginalFile]'s or [LiveFile]'s.
 */
abstract class FilmFile {
    protected enum class Kind { PICTURE, SOUND, PLACE }

    private var video: MediaFormat? = null
    private var audio: MediaFormat? = null
    private var started = false
    private var closed = false
    private var baseUs = -1L
    private val lastUs = LongArray(Kind.entries.size) { -1L }

    // Known before the first picture: it is the film's first place.
    private var firstPlace: FilmPlace? = null
    private var lastPlace: FilmPlace? = null

    private class Sample(val video: Boolean, val data: ByteBuffer, val info: MediaCodec.BufferInfo) {
        val starts get() = video && info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
    }

    /** When its first picture was filmed, on the phone's clock: how far behind who watches is counts from it. */
    protected var startedMs = 0L
        private set

    // What comes before both tracks are known, and the first picture.
    private val waiting = ArrayList<Sample>()

    /** Bytes and pictures written, for the numbers on the screen. */
    @Volatile var videoBytes = 0L
        private set
    @Volatile var pictures = 0
        private set
    @Volatile var places = 0
        private set
    @Volatile var failed: String? = null
        private set

    /** What comes is left out while this is on: the live film is paused. */
    @Volatile var hushed = false

    protected abstract fun start(video: MediaFormat, audio: MediaFormat)

    /** One sample, timed from the film's start. */
    protected abstract fun add(kind: Kind, data: ByteBuffer, info: MediaCodec.BufferInfo)

    /** The film is at [place] from [atMs] on; it is in the file's track already. */
    protected open fun placed(place: FilmPlace, atMs: Long) {}

    /** The end of a file with something in it. */
    protected abstract fun finish()

    protected open fun release() {}

    /** What the encoder that writes now says at its beginning, before each of its key pictures; null: as the file says already. */
    private var heads: ByteArray? = null

    /**
     * Also when another encoder goes on in the same file (after a change of camera): the file has the first one's heads only.
     * [squeezed]: this one says full range, but its pictures are drawn in the limited one ([LivePicture.squeezed]), so the first
     * one's heads are the true ones for them too.
     */
    @Synchronized
    fun videoFormat(format: MediaFormat, squeezed: Boolean = false) {
        val first = video
        if (first == null) {
            video = format
        } else {
            val said = heads(first)
            val now = heads(format)?.let { if (squeezed && said != null && EncoderHeads.oneBitApart(said, it)) said else it }
            val same = now == null || heads != null && now.contentEquals(heads) || heads == null && now.contentEquals(said)
            // Once one differed, each says its own from then on.
            if (!same) {
                heads = now
                Log.i("FilmTest", "the encoder's heads changed: said again with each key picture")
            }
            Log.i("FilmTest", "heads ${said.contentHashCode()}, now ${heads(format).contentHashCode()}, squeezed $squeezed: ${if (same) "the same film" else "told"}")
        }
        begin()
    }

    private fun heads(format: MediaFormat) = format.getByteBuffer("csd-0")?.duplicate()?.let { b -> ByteArray(b.remaining()).also { b.get(it) } }

    @Synchronized
    fun audioFormat(format: MediaFormat) {
        if (audio == null) audio = format
        begin()
    }

    private fun begin() {
        if (started || closed) return
        val video = video ?: return
        val audio = audio ?: return
        // Not before its first picture: the film's start is when that was filmed.
        val first = waiting.firstOrNull { it.starts } ?: return
        startedMs = System.currentTimeMillis() - (System.nanoTime() / 1000 - first.info.presentationTimeUs) / 1000
        start(video, audio)
        started = true
        waiting.forEach { put(it.video, it.data, it.info) }
        waiting.clear()
    }

    @Synchronized
    fun write(isVideo: Boolean, data: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (closed || hushed || info.size <= 0 || info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) return
        if (started) {
            put(isVideo, data, info)
            return
        }
        val copy = ByteBuffer.allocate(info.size)
        copy.put(data.duplicate().apply { position(info.offset); limit(info.offset + info.size) })
        copy.flip()
        waiting += Sample(isVideo, copy, MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) })
        if (isVideo) begin()
    }

    /** How far into the film it is now; 0 before its first picture. */
    @get:Synchronized
    val nowMs: Long get() = if (baseUs < 0) 0 else (System.nanoTime() / 1000 - baseUs) / 1000

    /** From [atUs] (the pictures' clock) on the film is at [place]; null: not known, or not to be told. */
    @Synchronized
    fun place(place: FilmPlace?, atUs: Long) {
        if (closed || hushed) return
        if (baseUs < 0) firstPlace = place else addPlace(place, atUs - baseUs)
    }

    private fun addPlace(place: FilmPlace?, atUs: Long) {
        val bytes = FilmPlaceTrack.sample(place)
        lastPlace = place
        if (to(Kind.PLACE, ByteBuffer.wrap(bytes), MediaCodec.BufferInfo().apply { set(0, bytes.size, atUs, MediaCodec.BUFFER_FLAG_KEY_FRAME) }) && place != null) {
            places++
            placed(place, atUs / 1000)
        }
    }

    /**
     * The last place twice more, just before the end. Android's writer lets a track's last sample last as long as the one
     * before it did, so ten seconds between two places made the gallery show the film ten seconds longer (2026-12-22).
     */
    protected fun endPlaces() {
        if (lastUs[Kind.PLACE.ordinal] < 0) return
        val bytes = FilmPlaceTrack.sample(lastPlace)
        val end = maxOf(lastUs[Kind.PICTURE.ordinal], lastUs[Kind.SOUND.ordinal])
        for (before in listOf(20_000L, 10_000L)) {
            val at = maxOf(end - before, lastUs[Kind.PLACE.ordinal] + 1_000)
            to(Kind.PLACE, ByteBuffer.wrap(bytes), MediaCodec.BufferInfo().apply { set(0, bytes.size, at, MediaCodec.BUFFER_FLAG_KEY_FRAME) })
        }
    }

    private fun put(isVideo: Boolean, data: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (baseUs < 0) {
            // The sound from before the first picture is left out.
            if (!isVideo || info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME == 0) return
            baseUs = info.presentationTimeUs
            addPlace(firstPlace, 0)
        }
        val timed = MediaCodec.BufferInfo().apply { set(info.offset, info.size, info.presentationTimeUs - baseUs, info.flags) }
        val before = heads?.takeIf { isVideo && info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0 }
        val whole = if (before == null) data else {
            timed.set(0, before.size + info.size, timed.presentationTimeUs, info.flags)
            ByteBuffer.allocateDirect(before.size + info.size).apply {
                put(before)
                put(data.duplicate().apply { position(info.offset); limit(info.offset + info.size) })
                flip()
            }
        }
        if (to(if (isVideo) Kind.PICTURE else Kind.SOUND, whole, timed) && isVideo) {
            videoBytes += info.size
            pictures++
        }
    }

    private fun to(kind: Kind, data: ByteBuffer, info: MediaCodec.BufferInfo): Boolean {
        val at = info.presentationTimeUs
        if (at < 0 || at <= lastUs[kind.ordinal]) return false
        try {
            add(kind, data, info)
        } catch (e: Exception) {
            if (failed == null) Log.w("FilmTest", "the file can't be written", e)
            failed = e.message ?: e.javaClass.simpleName
            return false
        }
        lastUs[kind.ordinal] = at
        return true
    }

    /** Ends the file; false when nothing playable is in it. */
    @Synchronized
    fun close(): Boolean {
        if (closed) return false
        closed = true
        val good = started && pictures > 0 && runCatching { finish() }.onFailure { Log.w("FilmTest", "ending the file", it) }.isSuccess
        runCatching { release() }
        return good
    }
}

/**
 * The original, by Android's own MP4 writer. [site]: where filming started, which the gallery shows. [placed]: with the
 * track of places.
 */
class OriginalFile(fd: FileDescriptor, turnDegrees: Int, site: FilmPlace?, private val placed: Boolean) : FilmFile() {
    private val muxer = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply {
        setOrientationHint(turnDegrees)
        site?.let { setLocation(it.latitude.toFloat(), it.longitude.toFloat()) }
    }
    private val tracks = IntArray(Kind.entries.size) { -1 }

    override fun start(video: MediaFormat, audio: MediaFormat) {
        tracks[Kind.PICTURE.ordinal] = muxer.addTrack(video)
        tracks[Kind.SOUND.ordinal] = muxer.addTrack(audio)
        if (placed) {
            runCatching { muxer.addTrack(MediaFormat().apply { setString(MediaFormat.KEY_MIME, FilmPlaceTrack.MIME) }) }
                .onSuccess { tracks[Kind.PLACE.ordinal] = it }.onFailure { Log.w("FilmTest", "no track of places in the original", it) }
        }
        muxer.start()
    }

    override fun add(kind: Kind, data: ByteBuffer, info: MediaCodec.BufferInfo) {
        val track = tracks[kind.ordinal]
        if (track >= 0) muxer.writeSampleData(track, data, info)
    }

    override fun finish() {
        endPlaces()
        muxer.stop()
    }

    override fun release() = muxer.release()
}

/**
 * The live film, by Talk's own writer ([LiveMp4]): the very bytes that are sent, a few fragments a second. Where they
 * go is [to]'s: up, or in the camera test to a file.
 */
class LiveFile(private val to: LiveTo, private val width: Int, private val height: Int, private val hdr: Boolean, private val soundBitrate: Int, private val site: FilmPlace?, private val placed: Boolean) : FilmFile() {
    private var film: LiveMp4? = null
    private var endMs = 0L

    override fun start(video: MediaFormat, audio: MediaFormat) {
        val said = LiveMp4.Sound(audio.getInteger(MediaFormat.KEY_SAMPLE_RATE), audio.getInteger(MediaFormat.KEY_CHANNEL_COUNT), soundBitrate, bytes(audio, "csd-0"))
        film = LiveMp4(LiveMp4.Picture(width, height, bytes(video, "csd-0"), hdr), said, placed, site, startedMs).also { to.begin(it.header(), startedMs) }
    }

    override fun add(kind: Kind, data: ByteBuffer, info: MediaCodec.BufferInfo) {
        val film = film ?: return
        val bytes = ByteArray(info.size).also { data.duplicate().apply { position(info.offset) }.get(it) }
        when (kind) {
            Kind.PICTURE -> keep(film.picture(bytes, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0))
            Kind.SOUND -> film.sound(bytes, info.presentationTimeUs)
            Kind.PLACE -> film.place(bytes, info.presentationTimeUs)
        }
    }

    override fun placed(place: FilmPlace, atMs: Long) = to.place(place, atMs)

    private fun keep(part: LiveMp4.Fragment?) {
        if (part == null) return
        to.part(part)
        endMs = part.atMs + part.lastsMs
    }

    override fun finish() {
        val film = film ?: return
        keep(film.end())
        to.end(film.header(endMs))
    }

    private fun bytes(format: MediaFormat, key: String) = checkNotNull(format.getByteBuffer(key)) { "the encoder didn't say what it makes" }.duplicate().let { b -> ByteArray(b.remaining()).also { b.get(it) } }
}

/** Where a live film goes as it is made. Called from the encoders' threads, one call at a time. */
interface LiveTo {
    fun begin(header: ByteArray, startedMs: Long)
    fun part(part: LiveMp4.Fragment)
    fun place(place: FilmPlace, atMs: Long) {}

    /** Nothing more comes. [header]: the beginning again, now with the film's length in it, as long as it was. */
    fun end(header: ByteArray)
}

/** The camera test's: into a file, whose length is written into its beginning at the end. */
class LiveToFile(fd: FileDescriptor) : LiveTo {
    private val out = FileOutputStream(fd)

    override fun begin(header: ByteArray, startedMs: Long) = out.write(header)
    override fun part(part: LiveMp4.Fragment) = out.write(part.bytes)
    override fun end(header: ByteArray) {
        out.channel.position(0)
        out.write(header)
    }
}

/** Film live's: up to the server while it is filmed, as a message in [chat], or ([joins]) in the photo series' one there. [look]: what it is, given when it began. */
class LiveToChat(private val films: LiveFilms, private val chat: String, private val most: Int, private val joins: Boolean, private val look: (startedMs: Long) -> LiveFilms.Look) : LiveTo {
    /** Null until the encoders said what they make. */
    @Volatile var film: LiveFilm? = null
        private set

    override fun begin(header: ByteArray, startedMs: Long) {
        film = films.begin(chat, look(startedMs), header, most, joins)
    }

    override fun part(part: LiveMp4.Fragment) = film?.add(part) ?: Unit
    override fun place(place: FilmPlace, atMs: Long) = film?.place(place, atMs) ?: Unit

    // What is sent can't be written again; the message says how long it is.
    override fun end(header: ByteArray) = film?.end() ?: Unit
}

/**
 * A hardware H.265 encoder drawing from a [surface] into whichever [file] is set. [even]: keeps to its bitrate at every
 * moment, as a live film's connection needs; otherwise it may spend more where the picture is hard.
 * [drawn]: its pictures are drawn by the GPU, not the camera's own. An encoder takes only one kind for its whole life: the S25's
 * dropped every picture of the other, and said nothing but in the system's log (2026-12-22). [range]: told whether it takes what is
 * drawn as full range, as it does whatever it was asked when the surface says so; what is drawn is then made limited.
 */
class PictureEncoder(name: String, width: Int, height: Int, fps: Int, bitrate: Int, hdr: Boolean, even: Boolean = false, val drawn: Boolean = true, private val range: ((full: Boolean) -> Unit)? = null) {
    private val thread = HandlerThread(name).apply { start() }
    private val ended = CountDownLatch(1)
    private var format: MediaFormat? = null
    @Volatile private var file: FilmFile? = null
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_HEVC)
    val surface: Surface
    @Volatile var failed: String? = null
        private set

    init {
        val f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_HEVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            val constant = codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC).encoderCapabilities
                ?.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR) == true
            setInteger(
                MediaFormat.KEY_BITRATE_MODE,
                if (even && constant) MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR else MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR,
            )
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            // A key picture each second: where a viewer can jump to, and join.
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            if (hdr) {
                setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10)
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT2020)
                setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_HLG)
            } else {
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }
        }
        try {
            codec.setCallback(object : MediaCodec.Callback() {
                override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {}
                override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
                    Log.i("FilmTest", "$name: $format")
                    this@PictureEncoder.format = format
                    range?.invoke(full(format))
                    file?.videoFormat(format, squeezed(format))
                }

                override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                    runCatching {
                        codec.getOutputBuffer(index)?.let { file?.write(true, it, info) }
                        codec.releaseOutputBuffer(index, false)
                    }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) ended.countDown()
                }

                override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
                    Log.w("FilmTest", name, e)
                    failed = e.diagnosticInfo
                    ended.countDown()
                }
            }, Handler(thread.looper))
            codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            surface = codec.createInputSurface()
            codec.start()
        } catch (e: Exception) {
            codec.release()
            thread.quitSafely()
            throw e
        }
    }

    fun into(file: FilmFile) {
        Handler(thread.looper).post {
            this.file = file
            format?.let { file.videoFormat(it, squeezed(it)) }
        }
    }

    private fun full(format: MediaFormat) = format.getInteger(MediaFormat.KEY_COLOR_RANGE, 0) == MediaFormat.COLOR_RANGE_FULL
    private fun squeezed(format: MediaFormat) = range != null && full(format)

    /** From now on [bitsPerSecond], in the same file, with no break. */
    fun bitrate(bitsPerSecond: Int) {
        runCatching { codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bitsPerSecond) }) }
            .onFailure { Log.w("FilmTest", "bitrate", it) }
    }

    /** The next picture is one a viewer can start from. */
    fun keyPicture() {
        runCatching { codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }) }
    }

    /** Writes what is still inside, then goes. */
    fun finish() {
        if (runCatching { codec.signalEndOfInputStream() }.isSuccess && !ended.await(3, TimeUnit.SECONDS)) Log.w("FilmTest", "the encoder didn't end")
        release()
    }

    fun release() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
        surface.release()
        thread.quitSafely()
    }
}

/**
 * The microphone once, stereo at 48 kHz, encoded for each film at its own bitrate. A microphone plugged into the phone is
 * used before the phone's own. [natural]: the sound with as little of the phone's own work on it as it offers, also turned
 * while filming: the other microphone source is opened first and takes over where this one ends, and any gap is silence, so
 * the sound stays in step with the pictures.
 */
class FilmSound(context: Context, private val films: List<Track>, @Volatile var natural: Boolean) {
    class Track(val file: FilmFile, val bitrate: Int)

    private val manager = context.getSystemService(AudioManager::class.java)
    @Volatile private var on = true
    @Volatile var failed: String? = null
        private set

    /** Which microphone it is, in words. */
    @Volatile var mic = ""
        private set

    /** One side: its loudest sample since the last look (0 to 32768), and when it last hit the top. */
    private class Side {
        val loudest = AtomicInteger()
        val lately = AtomicInteger()
        @Volatile var clippedAt = 0L

        fun peak() = loudest.getAndSet(0).takeIf { it > 0 }?.let { "${(20 * log10(it / 32768.0)).roundToInt()}" } ?: "none"

        fun level(): FilmLevel {
            val most = lately.getAndSet(0)
            val share = if (most == 0) 0f else ((20 * log10(most / 32768f) + 48) / 48).coerceIn(0f, 1f)
            return FilmLevel(share, clippedAt != 0L && SystemClock.elapsedRealtime() - clippedAt < 2_000)
        }
    }

    private val sides = listOf(Side(), Side())
    private val clipped = AtomicInteger()

    /** The loudest since the last call, left and right, in decibels under full (0: distorting). */
    fun peak(): String = sides.joinToString(" / ") { it.peak() } + " dB"

    /** Pieces of sound so far (21 ms each) that hit full level: what a loud concert distorts. */
    val distorted: Int get() = clipped.get()

    /** The loudest since the last call, left and right, and whether it distorted in the last two seconds. */
    fun level(): List<FilmLevel> = sides.map { it.level() }

    private val worker = thread(name = "film-sound") { runCatching { run() }.onFailure { Log.w("FilmTest", "sound", it); failed = it.message ?: "no sound" } }

    fun finish() {
        on = false
        worker.join(3_000)
    }

    /** One microphone source, recording. */
    @SuppressLint("MissingPermission") // The screen asks before filming.
    private inner class Mic(val natural: Boolean) {
        private val raw = manager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true" ||
            // Not listened yet (Natural first turned on while filming): the better guess, as the S25 has it.
            SoundProbe.rawIsStereo != false
        private val source = when {
            !natural -> MediaRecorder.AudioSource.CAMCORDER
            raw -> MediaRecorder.AudioSource.UNPROCESSED
            // Android's advice where there is no unprocessed sound: this one has no automatic level.
            else -> MediaRecorder.AudioSource.VOICE_RECOGNITION
        }
        private val record = AudioRecord(
            source, RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT,
            maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT) * 4, RATE),
        )
        private val stamp = AudioTimestamp()
        private var frames = 0L
        private var told = false

        init {
            try {
                check(record.state == AudioRecord.STATE_INITIALIZED) { "the microphone can't be used" }
                manager.getDevices(AudioManager.GET_DEVICES_INPUTS)
                    .firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET }
                    ?.let { record.preferredDevice = it }
                record.startRecording()
                check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "the microphone didn't start" }
            } catch (e: Exception) {
                record.release()
                throw e
            }
        }

        /** Fills [pcm]; when its first sample was heard, in nanoseconds on the clock the camera's pictures are timed by, and how many bytes. */
        fun read(pcm: ByteArray): Pair<Long, Int> {
            val got = record.read(pcm, 0, pcm.size)
            check(got >= 0) { "the microphone stopped ($got)" }
            val count = got / FRAME
            val at = if (record.getTimestamp(stamp, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
                stamp.nanoTime + (frames - stamp.framePosition) * 1_000_000_000L / RATE
            } else {
                System.nanoTime() - count * 1_000_000_000L / RATE
            }
            frames += count
            if (!told) {
                told = true
                val device = record.routedDevice
                val usb = device?.type == AudioDeviceInfo.TYPE_USB_DEVICE || device?.type == AudioDeviceInfo.TYPE_USB_HEADSET
                mic = (if (usb) "${device?.productName}" else "the phone's microphone") + if (natural) ", natural" else ""
                Log.i("FilmTest", "sound from $mic (source $source, unprocessed offered $raw)")
            }
            return at to got
        }

        fun close() {
            runCatching { record.stop() }
            record.release()
        }
    }

    /** One film's AAC encoder. */
    private class Voice(val track: Track) {
        val codec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val info = MediaCodec.BufferInfo()
        var ended = false

        fun begin() {
            codec.configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, track.bitrate)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, PIECE)
            }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
        }

        fun put(pcm: ByteArray, size: Int, atUs: Long, last: Boolean) {
            val index = codec.dequeueInputBuffer(500_000)
            if (index >= 0) {
                codec.getInputBuffer(index)!!.apply { clear(); put(pcm, 0, size) }
                codec.queueInputBuffer(index, 0, size, atUs, if (last) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
            } else {
                check(!last) { "the sound's encoder is stuck" }
            }
        }

        /** Writes what is ready; at the end ([last]) all of it. */
        fun drain(last: Boolean) {
            while (!ended) {
                val index = codec.dequeueOutputBuffer(info, if (last) 100_000 else 0)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track.file.audioFormat(codec.outputFormat)
                    continue
                }
                if (index < 0) return
                codec.getOutputBuffer(index)?.let { track.file.write(false, it, info) }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) ended = true
            }
        }

        fun release() {
            runCatching { codec.stop() }
            codec.release()
        }
    }

    private fun run() {
        val voices = ArrayList<Voice>()
        var mic: Mic? = null
        try {
            films.forEach { voices += Voice(it).also { v -> v.begin() } }
            mic = Mic(natural)
            val pcm = ByteArray(PIECE)
            val silence = ByteArray(PIECE)
            // Where the sound given so far ends; the next piece should start there.
            var end = 0L
            var switched = false
            while (true) {
                val last = !on
                if (natural != mic!!.natural && !last) {
                    mic = other(mic)
                    switched = true
                }
                var (at, got) = mic!!.read(pcm)
                var from = 0
                if (switched && got > 0) {
                    val early = ((end - at) * RATE / 1_000_000_000L).coerceAtLeast(0)
                    if (early > 0) {
                        // Heard twice, by both sources: the new one's is left out.
                        from = (early * FRAME).coerceAtMost(got.toLong()).toInt()
                        at += from / FRAME * 1_000_000_000L / RATE
                    }
                    if (from < got) {
                        switched = false
                        var missing = (at - end) * RATE / 1_000_000_000L
                        Log.i("FilmTest", "the microphone was changed with ${missing * 1000 / RATE} ms of silence")
                        while (missing > 0) {
                            val size = minOf(missing, (PIECE / FRAME).toLong()).toInt() * FRAME
                            voices.forEach { it.put(silence, size, end / 1000, false); it.drain(false) }
                            end += size / FRAME * 1_000_000_000L / RATE
                            missing -= size / FRAME
                        }
                    }
                }
                val piece = if (from == 0) pcm else pcm.copyOfRange(from, got)
                val size = got - from
                hear(piece, size)
                if (size > 0 || last) voices.forEach { it.put(piece, size, at / 1000, last) }
                end = maxOf(end, at + size / FRAME * 1_000_000_000L / RATE)
                voices.forEach { it.drain(last) }
                if (last) return
            }
        } finally {
            mic?.close()
            voices.forEach { it.release() }
        }
    }

    /** The other source in [old]'s place; where the phone gives only one at a time, after letting [old] go. */
    private fun other(old: Mic): Mic {
        val next = runCatching { Mic(!old.natural) }.onFailure { Log.w("FilmTest", "both sources at once", it) }.getOrNull()
        old.close()
        return next ?: Mic(!old.natural)
    }

    private fun hear(pcm: ByteArray, size: Int) {
        var hit = false
        sides.forEachIndexed { n, side ->
            // Left and right take turns, two bytes each.
            var most = 0
            for (i in 2 * n until size - 1 step FRAME) most = maxOf(most, abs((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xff)))
            side.loudest.accumulateAndGet(most, ::maxOf)
            side.lately.accumulateAndGet(most, ::maxOf)
            if (most >= FULL) {
                hit = true
                side.clippedAt = SystemClock.elapsedRealtime()
            }
        }
        if (hit) clipped.incrementAndGet()
    }

    private companion object {
        const val FULL = 32_700
        const val RATE = 48_000
        const val FRAME = 4
        const val PIECE = 1024 * FRAME
    }
}
