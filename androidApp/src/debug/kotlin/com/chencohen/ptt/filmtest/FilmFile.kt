package com.chencohen.ptt.filmtest

import android.annotation.SuppressLint
import android.media.AudioFormat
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
import android.util.Log
import android.view.Surface
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt

/** One MP4 being written: a picture and a sound track, both starting at the first picture. */
class FilmFile(fd: FileDescriptor, turnDegrees: Int) {
    private val muxer = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply { setOrientationHint(turnDegrees) }
    private var video = -1
    private var audio = -1
    private var started = false
    private var closed = false
    private var baseUs = -1L
    private var lastVideoUs = -1L
    private var lastAudioUs = -1L

    private class Sample(val video: Boolean, val data: ByteBuffer, val info: MediaCodec.BufferInfo)

    // What comes before both tracks are known.
    private val waiting = ArrayList<Sample>()

    /** Bytes and pictures written, for the numbers on the screen. */
    @Volatile var videoBytes = 0L
        private set
    @Volatile var pictures = 0
        private set
    @Volatile var failed: String? = null
        private set

    @Synchronized
    fun videoFormat(format: MediaFormat) {
        if (video < 0 && !closed) video = muxer.addTrack(format)
        begin()
    }

    @Synchronized
    fun audioFormat(format: MediaFormat) {
        if (audio < 0 && !closed) audio = muxer.addTrack(format)
        begin()
    }

    private fun begin() {
        if (started || closed || video < 0 || audio < 0) return
        muxer.start()
        started = true
        waiting.forEach { put(it.video, it.data, it.info) }
        waiting.clear()
    }

    @Synchronized
    fun write(isVideo: Boolean, data: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (closed || info.size <= 0 || info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) return
        if (started) {
            put(isVideo, data, info)
            return
        }
        val copy = ByteBuffer.allocate(info.size)
        copy.put(data.duplicate().apply { position(info.offset); limit(info.offset + info.size) })
        copy.flip()
        waiting += Sample(isVideo, copy, MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) })
    }

    private fun put(isVideo: Boolean, data: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (baseUs < 0) {
            // The sound from before the first picture is left out.
            if (!isVideo || info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME == 0) return
            baseUs = info.presentationTimeUs
        }
        val at = info.presentationTimeUs - baseUs
        if (at < 0 || at <= (if (isVideo) lastVideoUs else lastAudioUs)) return
        val timed = MediaCodec.BufferInfo().apply { set(info.offset, info.size, at, info.flags) }
        try {
            muxer.writeSampleData(if (isVideo) video else audio, data, timed)
        } catch (e: Exception) {
            if (failed == null) Log.w("FilmTest", "the file can't be written", e)
            failed = e.message ?: e.javaClass.simpleName
            return
        }
        if (isVideo) {
            lastVideoUs = at
            videoBytes += info.size
            pictures++
        } else {
            lastAudioUs = at
        }
    }

    /** Ends the file; false when nothing playable is in it. */
    @Synchronized
    fun close(): Boolean {
        if (closed) return false
        closed = true
        val good = started && pictures > 0 && runCatching { muxer.stop() }.onFailure { Log.w("FilmTest", "ending the file", it) }.isSuccess
        runCatching { muxer.release() }
        return good
    }
}

/**
 * A hardware H.265 encoder drawing from a [surface] into whichever [file] is set. [even]: keeps to its bitrate at every
 * moment, as a live film's connection needs; otherwise it may spend more where the picture is hard.
 */
class PictureEncoder(name: String, width: Int, height: Int, fps: Int, bitrate: Int, hdr: Boolean, even: Boolean = false) {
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
                    file?.videoFormat(format)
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
            format?.let { file.videoFormat(it) }
        }
    }

    /** From now on [bitsPerSecond], in the same file, with no break. */
    fun bitrate(bitsPerSecond: Int) {
        runCatching { codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bitsPerSecond) }) }
            .onFailure { Log.w("FilmTest", "bitrate", it) }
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

/** The microphone once, encoded once (AAC, stereo, no noise suppression: music), into every one of [files]. */
class FilmSound(private val files: List<FilmFile>) {
    @Volatile private var on = true
    @Volatile var failed: String? = null
        private set

    // The loudest sample since the last look (0 to 32768), and how many pieces hit the top.
    private val loudest = AtomicInteger()
    private val clipped = AtomicInteger()

    /** The loudest since the last call, in decibels under full (0: distorting, null: nothing came). */
    fun peak(): Int? = loudest.getAndSet(0).takeIf { it > 0 }?.let { (20 * log10(it / 32768.0)).roundToInt() }

    /** Pieces of sound so far (21 ms each) that hit full level: what a loud concert distorts. */
    val distorted: Int get() = clipped.get()

    private val worker = thread(name = "film-sound") { runCatching { run() }.onFailure { Log.w("FilmTest", "sound", it); failed = it.message ?: "no sound" } }

    fun finish() {
        on = false
        worker.join(3_000)
    }

    @SuppressLint("MissingPermission") // The screen asks before filming.
    private fun run() {
        val room = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val mic = AudioRecord(MediaRecorder.AudioSource.CAMCORDER, RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT, maxOf(room * 4, RATE))
        check(mic.state == AudioRecord.STATE_INITIALIZED) { mic.release(); "the microphone can't be used" }
        val aac = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            aac.configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 256_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, PIECE)
            }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            aac.start()
            mic.startRecording()
            val info = MediaCodec.BufferInfo()
            val stamp = AudioTimestamp()
            val pcm = ByteArray(PIECE)
            var frames = 0L
            var last = false
            while (true) {
                if (!last) {
                    last = !on
                    val got = mic.read(pcm, 0, pcm.size)
                    check(got >= 0) { "the microphone stopped ($got)" }
                    val count = got / FRAME
                    // When this piece's first sample was heard, on the clock the camera's pictures are timed by.
                    val at = if (mic.getTimestamp(stamp, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
                        stamp.nanoTime + (frames - stamp.framePosition) * 1_000_000_000L / RATE
                    } else {
                        System.nanoTime() - count * 1_000_000_000L / RATE
                    }
                    frames += count
                    hear(pcm, got)
                    val index = aac.dequeueInputBuffer(500_000)
                    if (index >= 0) {
                        aac.getInputBuffer(index)!!.apply { clear(); put(pcm, 0, got) }
                        aac.queueInputBuffer(index, 0, got, at / 1000, if (last) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    } else {
                        check(!last) { "the sound's encoder is stuck" }
                    }
                }
                while (true) {
                    val index = aac.dequeueOutputBuffer(info, if (last) 100_000 else 0)
                    if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        files.forEach { it.audioFormat(aac.outputFormat) }
                        continue
                    }
                    if (index < 0) {
                        if (last) return
                        break
                    }
                    aac.getOutputBuffer(index)?.let { b -> files.forEach { it.write(false, b, info) } }
                    aac.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        } finally {
            runCatching { mic.stop() }
            mic.release()
            runCatching { aac.stop() }
            aac.release()
        }
    }

    private fun hear(pcm: ByteArray, size: Int) {
        var most = 0
        for (i in 0 until size - 1 step 2) most = maxOf(most, abs((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xff)))
        loudest.accumulateAndGet(most, ::maxOf)
        if (most >= FULL) clipped.incrementAndGet()
    }

    private companion object {
        const val FULL = 32_700
        const val RATE = 48_000
        const val FRAME = 4
        const val PIECE = 1024 * FRAME
    }
}
