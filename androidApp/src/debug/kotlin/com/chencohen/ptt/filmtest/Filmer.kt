package com.chencohen.ptt.filmtest

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.net.Uri
import android.os.BatteryManager
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.util.Range
import android.view.Surface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * What can be set by hand, also while filming. [focus]: 0 far to 1 near; [light]: -1 to 1 over the brightness the phone
 * allows; [warmth]: -1 cool to 1 warm. Null focus and 0 for the others are the camera's own.
 */
data class FilmHand(val focus: Float? = null, val light: Float = 0f, val warmth: Float = 0f)

/** What to film with: [hdr], [liveHdr], [fps] and [originalBitrate] are what is asked; [FilmState.camera] says what the phone gave. */
data class FilmChoice(val hdr: Boolean = true, val liveHdr: Boolean = true, val fps: Int = 30, val zoom: Float = 1f, val liveBitrate: Int = 5_000_000, val originalBitrate: Int = 50_000_000, val colourLock: Boolean = false, val hand: FilmHand = FilmHand(), val steady: Boolean = true)

data class FilmState(
    val choice: FilmChoice = FilmChoice(),
    val ready: Boolean = false,
    val filming: Boolean = false,
    /** The files are being ended. */
    val ending: Boolean = false,
    /** What the camera agreed to, in words. */
    val camera: String = "",
    val zooms: List<Float> = listOf(1f),
    val seconds: Int = 0,
    val numbers: String = "",
    /** A picture can be taken while filming, and how many were saved in this film. */
    val takesPictures: Boolean = false,
    /** The camera has a stabilizer here, so it can be turned on and off, also while filming. */
    val steadies: Boolean = false,
    val pictures: Int = 0,
    /** The last thing to say: where the films are, or what went wrong. */
    val message: String = "",
)

/**
 * The camera test (debug builds only; docs/screens/film-test.md): one camera, one microphone, two H.265 films at the
 * same time, 4K and 1080p as the live preview would be, both in HDR when the phone can. Everything about the camera happens
 * on [handler]'s thread.
 */
class Filmer(private val context: Context) {
    private val thread = HandlerThread("film-camera").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }
    private val manager = context.getSystemService(CameraManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val battery = context.getSystemService(BatteryManager::class.java)
    private val id = manager.cameraIdList.first { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraMetadata.LENS_FACING_BACK }
    private val traits = manager.getCameraCharacteristics(id)
    private val sensor = traits.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90

    val picture = LivePicture()

    private val _state = MutableStateFlow(FilmState())
    val state: StateFlow<FilmState> = _state.asStateFlow()

    private var open = false
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var asked = 0
    private var original: PictureEncoder? = null
    private var film: Film? = null
    private var dropped = 0

    // What a turn of the stabilizer while filming does to the pictures: the longest gap between two in the seconds after it.
    private var switchedAt = 0L
    private var droppedAtSwitch = 0
    private var lastPicture = 0L
    private var longestGap = 0L
    private var switchWords = ""

    // The colours the camera last chose by itself: where the colour slider starts from.
    private var gains: RggbChannelVector? = null
    private var colours: ColorSpaceTransform? = null

    /** Where the lens is now, 0 far to 1 near: a drag on the focus slider while on Auto starts from there. */
    @Volatile var focusNow = 0f
        private set

    /** Pictures taken while filming: a third output, used only by the one request that takes one. */
    private val stills = ImageReader.newInstance(WIDTH, HEIGHT, ImageFormat.JPEG, 2).apply {
        setOnImageAvailableListener({ r -> post { r.acquireNextImage()?.use { savePicture(it) } } }, handler)
    }

    /** One filming: both files, the live encoder and the sound. */
    private class Film(
        val originalUri: Uri, val liveUri: Uri,
        val originalFd: ParcelFileDescriptor, val liveFd: ParcelFileDescriptor,
        val originalFile: FilmFile, val liveFile: FilmFile,
        val live: PictureEncoder, val sound: FilmSound,
        val startedAt: Long, val batteryAtStart: Int,
    ) {
        var lastAt = startedAt
        var lastOriginal = 0L
        var lastLive = 0L
        var lastNoted = 0
        var hottest = 0
    }

    fun start() = post {
        if (open) return@post
        open = true
        val range = traits.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        _state.update { s -> s.copy(zooms = listOf(0.6f, 1f, 2f, 3f).filter { range == null && it == 1f || range?.contains(it) == true }) }
        openCamera()
    }

    /** The screen went: what is being filmed is ended and kept, and the camera let go. */
    fun stop() = post {
        endFilm("Stopped, because the test left the screen.")
        open = false
        closeCamera()
    }

    fun release() {
        stop()
        post {
            picture.release()
            stills.close()
            thread.quitSafely()
        }
    }

    fun choose(choice: FilmChoice) = post {
        val was = _state.value.choice
        val filming = film != null
        val again = choice.hdr != was.hdr || choice.liveHdr != was.liveHdr || choice.fps != was.fps || choice.originalBitrate != was.originalBitrate
        val turned = choice.steady != was.steady
        if (filming && again) return@post
        _state.update { it.copy(choice = choice) }
        if (choice.liveBitrate != was.liveBitrate) {
            film?.live?.bitrate(choice.liveBitrate)
            if (filming) Log.i(TAG, "live bitrate asked: ${choice.liveBitrate}")
        }
        if (filming && turned) {
            switchedAt = SystemClock.elapsedRealtime()
            droppedAtSwitch = dropped
            longestGap = 0
        }
        // Before filming the camera is set up again with it, as a film that starts so would be.
        if (again || turned && !filming) configure() else if (turned || choice.zoom != was.zoom || choice.colourLock != was.colourLock || choice.hand != was.hand) repeat()
    }

    /** Takes a 4K picture into the gallery; the film goes on. */
    fun takePicture() = post {
        val camera = device ?: return@post
        val s = session ?: return@post
        val w = way ?: return@post
        if (film == null || !w.stills) return@post
        val before = dropped
        s.capture(
            request(camera, w, both = true, CameraDevice.TEMPLATE_VIDEO_SNAPSHOT).apply {
                addTarget(stills.surface)
                set(CaptureRequest.JPEG_ORIENTATION, (sensor - picture.rotation * 90 + 360) % 360)
                set(CaptureRequest.JPEG_QUALITY, 95.toByte())
                // The camera's slow, best cleaning: a film's picture is lit for one film picture's time only, so it is grainy.
                best(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES, CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY)
                best(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES, CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_HIGH_QUALITY)
                best(CameraCharacteristics.HOT_PIXEL_AVAILABLE_HOT_PIXEL_MODES, CaptureRequest.HOT_PIXEL_MODE, CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY)
            }.build(),
            object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                    Log.i(
                        TAG,
                        "picture taken, ${dropped - before} of the film's lost with it; ISO ${result.get(CaptureResult.SENSOR_SENSITIVITY)}, " +
                            "${(result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0) / 1_000_000} ms, noise reduction ${result.get(CaptureResult.NOISE_REDUCTION_MODE)}, edges ${result.get(CaptureResult.EDGE_MODE)}",
                    )
                }

                override fun onCaptureFailed(session: CameraCaptureSession, request: CaptureRequest, failure: CaptureFailure) {
                    Log.w(TAG, "the picture failed (${failure.reason})")
                }
            },
            handler,
        )
    }

    private fun CaptureRequest.Builder.best(offered: CameraCharacteristics.Key<IntArray>, key: CaptureRequest.Key<Int>, mode: Int) {
        if (traits.get(offered)?.contains(mode) == true) set(key, mode)
    }

    private fun savePicture(image: Image) {
        val bytes = image.planes[0].buffer.let { b -> ByteArray(b.remaining()).also { b.get(it) } }
        val r = context.contentResolver
        val name = "Talk " + SimpleDateFormat("yyyy-MM-dd HH.mm.ss.SSS", Locale.US).format(Date()) + ".jpg"
        val uri = checkNotNull(r.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Talk camera test")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        })) { "no place in the gallery" }
        try {
            checkNotNull(r.openOutputStream(uri)) { "the picture's file can't be opened" }.use { it.write(bytes) }
            r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            r.delete(uri, null, null)
            throw e
        }
        Log.i(TAG, "picture saved: ${image.width}x${image.height}, ${bytes.size / 1000} KB")
        _state.update { it.copy(pictures = it.pictures + 1) }
    }

    fun film() = post { if (film == null && _state.value.ready) begin() }

    fun end() = post { endFilm(null) }

    private fun post(work: () -> Unit) {
        handler.post {
            try {
                work()
            } catch (e: Exception) {
                Log.w(TAG, "the camera test", e)
                say("Something went wrong: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun say(message: String) = _state.update { it.copy(message = message) }

    @SuppressLint("MissingPermission") // The screen asks before it starts this.
    private fun openCamera() {
        manager.openCamera(id, executor, object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                if (!open) {
                    camera.close()
                    return
                }
                device = camera
                post { configure() }
            }

            override fun onDisconnected(camera: CameraDevice) = lost(camera, "Another app took the camera.")

            override fun onError(camera: CameraDevice, error: Int) = lost(camera, "The camera failed ($error).")
        })
    }

    private fun lost(camera: CameraDevice, why: String) {
        if (device === camera) endFilm(why)
        camera.close()
        if (device === camera) {
            device = null
            session = null
            _state.update { it.copy(ready = false, message = why) }
        }
    }

    private fun closeCamera() {
        asked++
        session?.runCatching { close() }
        session = null
        device?.close()
        device = null
        original?.release()
        original = null
        _state.update { it.copy(ready = false) }
    }

    /** One way of asking the camera: whether each output is HDR, whether the live film stays so ([deep]), and which steadying. */
    private data class Way(val hdr: Boolean, val liveHdr: Boolean, val deep: Boolean, val fps: Int, val steady: Int, val stills: Boolean) {
        val words: String
            get() = (if (hdr) "4K HDR" else "4K, no HDR") + " · $fps a second · " + when {
                deep -> "live 1080p HDR"
                !hdr -> "live 1080p"
                liveHdr -> "live 1080p, made ordinary by Talk"
                else -> "live 1080p, ordinary from the camera"
            } + (if (steady == CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF) " · no stabilizer" else " · stabilizer") + if (stills) "" else " · no pictures while filming"
    }

    /** What the choice asks for, then each less of it, so the test always films something and says what. */
    private fun ways(choice: FilmChoice): List<Way> {
        val profiles = traits.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)
        val tenBit = traits.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            ?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT) == true
        val steadies = traits.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)?.toList().orEmpty()
        val steady = listOf(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
            .filter { it in steadies || it == CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF }
        val ranges = traits.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty()
        val rates = listOf(choice.fps, 30).distinct().filter { it == 30 || Range(it, it) in ranges }
        val lights = buildList {
            if (choice.hdr && tenBit && profiles != null && DynamicRangeProfiles.HLG10 in profiles.supportedProfiles) {
                if (choice.liveHdr) add(Triple(true, true, true))
                val together = profiles.getProfileCaptureRequestConstraints(DynamicRangeProfiles.HLG10)
                if (together.isEmpty() || DynamicRangeProfiles.STANDARD in together) add(Triple(true, false, false))
                add(Triple(true, true, false))
            }
            add(Triple(false, false, false))
        }
        Log.i(TAG, "camera $id: ten bit $tenBit, profiles ${profiles?.supportedProfiles}, steadying $steadies, rates ${ranges.toList()}")
        return rates.flatMap { fps -> lights.flatMap { (hdr, liveHdr, deep) -> steady.flatMap { s -> listOf(true, false).map { Way(hdr, liveHdr, deep, fps, s, it) } } } }
    }

    private fun configure() {
        if (device == null || film != null) return
        _state.update { it.copy(ready = false, camera = "") }
        attempt(ways(_state.value.choice), 0, ++asked)
    }

    private fun attempt(ways: List<Way>, at: Int, turn: Int) {
        val camera = device ?: return
        if (turn != asked) return
        val way = ways.getOrNull(at)
        if (way == null) {
            say("The camera can't film both at once on this phone.")
            return
        }
        fun next(why: String) {
            Log.w(TAG, "not possible: ${way.words}: $why")
            post { attempt(ways, at + 1, turn) }
        }
        session?.runCatching { close() }
        session = null
        original?.release()
        original = null
        val encoder = try {
            PictureEncoder("film-original", WIDTH, HEIGHT, way.fps, _state.value.choice.originalBitrate, way.hdr)
        } catch (e: Exception) {
            next("the encoder: ${e.message}")
            return
        }
        original = encoder
        try {
            picture.light(way.liveHdr, way.deep)
        } catch (e: Exception) {
            next("the live picture: ${e.message}")
            return
        }
        fun output(surface: Surface, hdr: Boolean) = OutputConfiguration(surface).apply {
            dynamicRangeProfile = if (hdr) DynamicRangeProfiles.HLG10 else DynamicRangeProfiles.STANDARD
            // Both films and the sound on one clock.
            timestampBase = OutputConfiguration.TIMESTAMP_BASE_MONOTONIC
            mirrorMode = OutputConfiguration.MIRROR_MODE_NONE
        }
        val outputs = listOf(output(encoder.surface, way.hdr), output(picture.input, way.liveHdr)) +
            if (way.stills) listOf(OutputConfiguration(stills.surface)) else emptyList()
        val wanted = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, executor, object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(s: CameraCaptureSession) {
                if (turn != asked || device !== camera) {
                    s.close()
                    return
                }
                session = s
                this@Filmer.way = way
                try {
                    repeat()
                } catch (e: Exception) {
                    next("the pictures: ${e.message}")
                    return
                }
                Log.i(TAG, "camera: ${way.words}")
                _state.update { it.copy(ready = true, camera = way.words, takesPictures = way.stills, steadies = way.steady != CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF) }
            }

            override fun onConfigureFailed(s: CameraCaptureSession) = next("the camera refused")
        })
        try {
            wanted.sessionParameters = request(camera, way, both = true).build()
            camera.createCaptureSession(wanted)
        } catch (e: Exception) {
            next(e.message ?: e.javaClass.simpleName)
        }
    }

    private var way: Way? = null

    private fun request(camera: CameraDevice, way: Way, both: Boolean, kind: Int = CameraDevice.TEMPLATE_RECORD) = camera.createCaptureRequest(kind).apply {
        addTarget(picture.input)
        if (both) original?.let { addTarget(it.surface) }
        set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(way.fps, way.fps))
        set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, if (_state.value.choice.steady) way.steady else CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
        set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        // The colours as they are now, whatever the stage's lights do.
        set(CaptureRequest.CONTROL_AWB_LOCK, _state.value.choice.colourLock)
        val hand = _state.value.choice.hand
        hand.focus?.let { near ->
            set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            set(CaptureRequest.LENS_FOCUS_DISTANCE, near * (traits.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f))
        }
        traits.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)?.let { range ->
            set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, (hand.light * if (hand.light < 0) -range.lower else range.upper).roundToInt())
        }
        val g = gains
        val c = colours
        if (hand.warmth != 0f && g != null && c != null) {
            // Red up and blue down is warmer. The gains stay at 1 or more: under it, white parts would turn coloured.
            val turn = 2f.pow(hand.warmth * 0.6f)
            val red = g.red * turn
            val blue = g.blue / turn
            val up = 1f / minOf(red, blue, g.greenEven, g.greenOdd, 1f)
            set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
            set(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            set(CaptureRequest.COLOR_CORRECTION_GAINS, RggbChannelVector(red * up, g.greenEven * up, g.greenOdd * up, blue * up))
            set(CaptureRequest.COLOR_CORRECTION_TRANSFORM, c)
        }
        set(CaptureRequest.CONTROL_ZOOM_RATIO, _state.value.choice.zoom)
    }

    /** The camera's pictures: to the screen, and to the original too while filming. */
    private fun repeat() {
        val camera = device ?: return
        val s = session ?: return
        val w = way ?: return
        s.setRepeatingRequest(request(camera, w, both = film != null).build(), object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                result.get(CaptureResult.SENSOR_TIMESTAMP)?.let { gap(it, result.get(CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE)) }
                val nearest = traits.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
                result.get(CaptureResult.LENS_FOCUS_DISTANCE)?.let { if (nearest > 0f) focusNow = (it / nearest).coerceIn(0f, 1f) }
                if (request.get(CaptureRequest.CONTROL_AWB_MODE) == CameraMetadata.CONTROL_AWB_MODE_OFF) return
                gains = result.get(CaptureResult.COLOR_CORRECTION_GAINS) ?: gains
                colours = result.get(CaptureResult.COLOR_CORRECTION_TRANSFORM) ?: colours
            }

            override fun onCaptureFailed(session: CameraCaptureSession, request: CaptureRequest, failure: CaptureFailure) {
                dropped++
            }

            override fun onCaptureBufferLost(session: CameraCaptureSession, request: CaptureRequest, target: Surface, frameNumber: Long) {
                dropped++
            }
        }, handler)
    }

    /** After the stabilizer was turned while filming: how long the pictures stopped for, once two seconds have passed. */
    private fun gap(at: Long, mode: Int?) {
        if (switchedAt != 0L) {
            longestGap = maxOf(longestGap, at - lastPicture)
            if (SystemClock.elapsedRealtime() - switchedAt > 2_000) {
                switchedAt = 0
                switchWords = "Stabilizer turned ${if (_state.value.choice.steady) "on" else "off"}: longest gap ${longestGap / 1_000_000} ms, lost ${dropped - droppedAtSwitch}"
                Log.i(TAG, "$switchWords, the camera says mode $mode")
            }
        }
        lastPicture = at
    }

    private fun begin() {
        val encoder = original ?: return
        val choice = _state.value.choice
        val shown = picture.rotation * 90
        val upright = shown % 180 == 0
        val name = "Talk " + SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(Date())
        val opened = ArrayList<Pair<Uri, ParcelFileDescriptor>>()
        var live: PictureEncoder? = null
        try {
            opened += newFilm("$name original 4K${if (way?.hdr == true) " HDR" else ""}.mp4")
            opened += newFilm("$name live 1080p${if (way?.deep == true) " HDR" else ""}.mp4")
            // The live picture is drawn upright by LivePicture; the original as the sensor lies, its turn said in the file.
            val w = if (upright) LivePicture.HEIGHT else LivePicture.WIDTH
            val h = if (upright) LivePicture.WIDTH else LivePicture.HEIGHT
            live = PictureEncoder("film-live", w, h, 30, choice.liveBitrate, way?.deep == true, even = true)
            val originalFile = FilmFile(opened[0].second.fileDescriptor, (sensor - shown + 360) % 360)
            val liveFile = FilmFile(opened[1].second.fileDescriptor, 0)
            encoder.into(originalFile)
            live.into(liveFile)
            dropped = 0
            switchedAt = 0
            switchWords = ""
            val now = SystemClock.elapsedRealtime()
            film = Film(
                opened[0].first, opened[1].first, opened[0].second, opened[1].second, originalFile, liveFile, live,
                FilmSound(listOf(originalFile, liveFile)), now, battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
            )
            picture.setEncoder(live.surface, w, h)
            repeat()
        } catch (e: Exception) {
            if (film == null) {
                live?.release()
                opened.forEach { (uri, fd) -> fd.close(); context.contentResolver.delete(uri, null, null) }
                throw e
            }
            endFilm("Filming couldn't start: ${e.message}")
            return
        }
        _state.update { it.copy(filming = true, seconds = 0, pictures = 0, numbers = "", message = "") }
        handler.postDelayed(::tick, 1_000)
    }

    /** A new entry in the gallery's Movies/Talk camera test, hidden until it is whole. */
    private fun newFilm(name: String): Pair<Uri, ParcelFileDescriptor> {
        val r = context.contentResolver
        val uri = checkNotNull(r.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Talk camera test")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        })) { "no place in the gallery" }
        return uri to checkNotNull(r.openFileDescriptor(uri, "rw")) { "the film's file can't be opened" }
    }

    /** Once a second while filming: the numbers, and the reasons to stop by itself. */
    private fun tick() {
        val f = film ?: return
        val now = SystemClock.elapsedRealtime()
        val seconds = ((now - f.startedAt) / 1000).toInt()
        val passed = (now - f.lastAt).coerceAtLeast(1)
        fun rate(bytes: Long) = "%.1f".format(Locale.US, bytes * 8.0 / passed / 1000)
        val heat = power.currentThermalStatus
        f.hottest = maxOf(f.hottest, heat)
        val charge = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val free = StatFs(Environment.getExternalStorageDirectory().path).availableBytes
        // How long the free space lasts at the chosen bitrates (the sound's 256 kbit/s is in both files).
        val choice = _state.value.choice
        val left = (free - MIN_FREE).coerceAtLeast(0) * 8 / (choice.originalBitrate + choice.liveBitrate + 512_000L)
        // And the battery, once this film has used enough of it to tell.
        val used = f.batteryAtStart - charge
        val batteryLeft = if (used >= 2) ", battery for ${words(seconds.toLong() * charge / used)}" else ""
        val numbers = "Room for ${words(left)}$batteryLeft\n" +
            "Sound ${f.sound.peak()?.let { "$it dB" } ?: "none"} at its loudest, distorted ${f.sound.distorted} times\n" +
            "Original ${rate(f.originalFile.videoBytes - f.lastOriginal)} Mbit/s · ${f.originalFile.pictures} pictures\n" +
            "Live ${rate(f.liveFile.videoBytes - f.lastLive)} Mbit/s · ${f.liveFile.pictures} pictures\n" +
            "Lost $dropped · heat ${HEAT.getOrElse(heat) { "?" }} · battery $charge% (was ${f.batteryAtStart}%) · ${free / 1_000_000_000} GB free" +
            if (switchWords.isEmpty()) "" else "\n$switchWords"
        f.lastAt = now
        f.lastOriginal = f.originalFile.videoBytes
        f.lastLive = f.liveFile.videoBytes
        if (seconds - f.lastNoted >= 10) {
            f.lastNoted = seconds
            Log.i(TAG, "$seconds s: " + numbers.replace('\n', ' '))
        }
        _state.update { it.copy(seconds = seconds, numbers = numbers) }
        val why = f.sound.failed?.let { "Stopped: the sound failed ($it)." }
            ?: (f.originalFile.failed ?: f.liveFile.failed)?.let { "Stopped: a file can't be written ($it)." }
            ?: (original?.failed ?: f.live.failed)?.let { "Stopped: an encoder failed ($it)." }
            ?: if (free < MIN_FREE) "Stopped: the phone is almost full." else null
        if (why != null) endFilm(why) else handler.postDelayed(::tick, 1_000)
    }

    private fun words(seconds: Long) = if (seconds >= 3600) "${seconds / 3600} h ${seconds % 3600 / 60} min" else "${seconds / 60} min"

    private fun endFilm(why: String?) {
        val f = film ?: return
        film = null
        _state.update { it.copy(filming = false, ending = true, ready = false) }
        // The camera first stops feeding the original, then each encoder gives what is still inside.
        runCatching { session?.stopRepeating() }
        runCatching { picture.setEncoder(null, 0, 0) }
        f.live.finish()
        original?.finish()
        original = null
        f.sound.finish()
        val good = keep(f.originalFile, f.originalFd, f.originalUri) and keep(f.liveFile, f.liveFd, f.liveUri)
        val seconds = ((SystemClock.elapsedRealtime() - f.startedAt) / 1000).toInt()
        val summary = "$seconds s, original ${f.originalFile.videoBytes / 1_000_000} MB with ${f.originalFile.pictures} pictures, " +
            "live ${f.liveFile.videoBytes / 1_000_000} MB with ${f.liveFile.pictures}, lost $dropped, " +
            "sound distorted ${f.sound.distorted} times, hottest ${HEAT.getOrElse(f.hottest) { "?" }}, battery ${f.batteryAtStart}% to ${battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}%"
        Log.i(TAG, "filmed: ${way?.words}, ${if (_state.value.choice.steady) "on" else "off"} at the end: $summary")
        _state.update {
            it.copy(
                ending = false,
                message = listOfNotNull(why, if (good) "Saved in the gallery, in Talk camera test." else "A film couldn't be saved.", summary).joinToString("\n"),
            )
        }
        configure()
    }

    private fun keep(file: FilmFile, fd: ParcelFileDescriptor, uri: Uri): Boolean {
        val good = file.close()
        runCatching { fd.close() }
        val r = context.contentResolver
        return runCatching {
            if (good) r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) else r.delete(uri, null, null)
        }.isSuccess && good
    }

    private companion object {
        const val TAG = "FilmTest"
        const val WIDTH = 3840
        const val HEIGHT = 2160
        const val MIN_FREE = 3_000_000_000L
        val HEAT = listOf("none", "light", "moderate", "severe", "critical", "emergency", "shutdown")
    }
}
