package com.chencohen.ptt.ui.film

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.ImageDecoder
import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.media.MediaCodecList
import android.media.MediaFormat
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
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
import android.util.Size
import android.view.Surface
import androidx.compose.ui.graphics.asImageBitmap
import com.chencohen.ptt.R
import com.chencohen.ptt.film.FilmHeat
import com.chencohen.ptt.film.FilmPath
import com.chencohen.ptt.film.FilmPlace
import com.chencohen.ptt.film.FilmRoom
import com.chencohen.ptt.film.FilmSpot
import com.chencohen.ptt.film.FilmSteady
import com.chencohen.ptt.film.FilmTurn
import com.chencohen.ptt.film.JpegQuality
import com.chencohen.ptt.film.LookAway
import com.chencohen.ptt.film.PhotoExif
import com.chencohen.ptt.film.SeriesPlaces
import com.chencohen.ptt.film.WholeFilm
import com.chencohen.ptt.media.live.LiveFilm
import com.chencohen.ptt.media.live.LiveFilms
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update

/**
 * Whom a live film goes to: [chat], by its [name]. [saved]: the original of a film is whole, in the gallery. [photo]: a photo is,
 * taken while the film (null: none, or not live) was streamed.
 */
class FilmFor(val films: LiveFilms, val chat: String, val name: String, val saved: (LiveFilm, Uri) -> Unit, val photo: (Uri, LiveFilm?) -> Unit)

/**
 * Talk's camera (docs/screens/film.md): one camera, one microphone, two H.265 films at the same time, the original in
 * 4K and the live one in 1080p, both in HDR when the phone can. The live one is sent to [to] while it is filmed; in the
 * camera test (debug builds; docs/screens/film-test.md) [to] is null, and it goes to the gallery too. Everything about the
 * camera happens on [handler]'s thread. [series]: the photo series' camera (docs/screens/series.md): photos are taken without a
 * film too, its picture is the photo's whole 4:3, and its films join the series' message.
 */
class Filmer(private val context: Context, private val to: FilmFor?, private val series: Boolean = false) : FilmActions {
    private val thread = HandlerThread("film-camera").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }
    private val site = FilmSite(context, executor, ::moved)
    private val manager = context.getSystemService(CameraManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val battery = context.getSystemService(BatteryManager::class.java)
    private var warmAt = 0L

    /** One of the phone's two cameras. */
    private inner class Eye(val id: String, val front: Boolean) {
        val traits: CameraCharacteristics = manager.getCameraCharacteristics(id)
        val sensor = traits.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90

        /** This camera, or a lens of it, can move to steady the picture. */
        val lensMoves by lazy { moves(traits) || traits.physicalCameraIds.any { one -> runCatching { moves(manager.getCameraCharacteristics(one)) }.getOrDefault(false) } }

        /** How far its picture is turned to be upright, as the screen is now. */
        fun turn() = FilmTurn.film(sensor, picture.rotation * 90, front)
    }

    private fun eye(facing: Int) = manager.cameraIdList.firstOrNull { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == facing }
        ?.let { Eye(it, facing == CameraMetadata.LENS_FACING_FRONT) }

    private val back = checkNotNull(eye(CameraMetadata.LENS_FACING_BACK)) { "no camera" }
    private val front by lazy { eye(CameraMetadata.LENS_FACING_FRONT) }

    /** The camera that films now. */
    @Volatile private var eye = back
    private val id get() = eye.id
    private val traits get() = eye.traits
    private val lensMoves get() = eye.lensMoves

    /** Turning to another camera: the one left, to go back to when the other can't; and what to do once it has closed. */
    private var leaving: Eye? = null
    private var onClosed: (() -> Unit)? = null

    val picture = LivePicture()

    init {
        SoundProbe.remember(context)
    }

    private val kept = FilmKept(context)
    private val folder = if (to == null) "Talk camera test" else "Talk"
    private val _state = MutableStateFlow(FilmState(choice = kept.choice().let { if (series) it.copy(fps = 30, live = true, whole = true) else it }, test = to == null, to = to?.name.orEmpty(), chat = to?.chat.orEmpty()))
    val state: StateFlow<FilmState> = _state.asStateFlow()

    private var open = false

    /** The screen is there: the camera is closed only a moment after it went, with a photo on its way. */
    private var wanted = false
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var asked = 0
    private var original: PictureEncoder? = null
    @Volatile private var film: Film? = null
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
    @Volatile override var focusNow = 0f
        private set

    @Volatile override var exposureNow = FilmExposure(100, 10_000_000)
        private set

    // The lens's, for a photo's own words about itself.
    @Volatile private var aperture: Float? = null
    @Volatile private var focal: Float? = null

    /** The lens the camera uses now, one of several behind one zoom. */
    private var lens: String? = null

    // Focus and light are held where they are (a long press on the picture), until a tap frees them.
    private var locked = false

    /** Listens to the phone's turn while a tap decides focus and light: pointed elsewhere, the tap is over. */
    private val looking = object : SensorEventListener {
        private val sensors = context.getSystemService(SensorManager::class.java)
        private var look: LookAway? = null

        fun from(zoom: Float) {
            stop()
            val turn = sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: return
            look = LookAway(zoom)
            sensors.registerListener(this, turn, LOOK_US, handler)
        }

        fun stop() {
            if (look != null) sensors.unregisterListener(this)
            look = null
        }

        override fun onSensorChanged(event: SensorEvent) {
            val at = look ?: return
            if (!at.turned(event.values[0], event.values[1], event.values[2], event.timestamp / 1_000_000)) return
            stop()
            val choice = _state.value.choice
            if (choice.spot == null || choice.held) return
            Log.i(TAG, "pointed elsewhere: focus and light by the whole picture again")
            set(choice.copy(spot = null))
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
    }

    /**
     * Pictures taken while filming: a third output, used only by the one request that takes one. One reader for each kind
     * asked, kept until the end, so a picture still on its way isn't lost when the camera is set up again.
     */
    private val stills = HashMap<Still, ImageReader>()

    /** How the camera hands a photo over: before any compression, for [HeicPhoto] to make the file, or as a finished JPEG. Never one made of the other. */
    private data class Still(val size: Size, val kind: Kind) {
        enum class Kind(val format: Int, val words: String) {
            HEIC(ImageFormat.YUV_420_888, "HEIC"), JPEG(ImageFormat.JPEG, "JPEG"),

            /** A JPEG with what makes it glow on an HDR screen, asked of the camera as an ordinary output, or as an HLG one. */
            ULTRA_HDR(ImageFormat.JPEG_R, "Ultra HDR"), ULTRA_HDR_HLG(ImageFormat.JPEG_R, "Ultra HDR (HLG)"),
        }

        val heic get() = kind == Kind.HEIC
        val ultra get() = kind.format == ImageFormat.JPEG_R
    }

    // A HEIC photo failed: JPEG from the next setting up on.
    @Volatile private var noHeic = false
    private val photos = Executors.newSingleThreadExecutor()

    /** How the phone is held, in degrees clockwise from upright: the film keeps the turn it began with, a photo has its own. */
    @Volatile var held = 0

    private fun photoTurn() = FilmTurn.photo(eye.sensor, held, eye.front)

    /** The turn of each photo on its way, as it was when it was taken, by the picture's own time. */
    private val turns = HashMap<Long, Int>()

    /** Photos asked for and not taken yet, and those the camera works on. */
    private var owed = 0
    private var working = 0
    private var lastShot = 0L

    /**
     * In the photo series the camera is set up for photos until a film is asked for: this one is, and begins once it is set up for films
     * ([Way.photos]). [letGo]: its button was already let go.
     */
    private var starting = false
        set(on) {
            field = on
            if (!on) letGo = false
            _state.update { it.copy(starting = on) }
        }
    private var letGo = false

    /** The film streamed last, and when it ended. */
    private var over: Pair<Film.Live, Long>? = null

    private fun reader(still: Still) = stills.getOrPut(still) {
        ImageReader.newInstance(still.size.width, still.size.height, still.kind.format, PHOTOS_AT_ONCE).apply {
            setOnImageAvailableListener({ r -> post { r.acquireNextImage()?.use { savePicture(it) }; shotDone() } }, handler)
        }
    }

    /** One filming: both files, the live encoder and the sound. */
    private class Film(
        val originalUri: Uri, val originalFd: ParcelFileDescriptor, val originalFile: FilmFile,
        /** Null when only the original is filmed. */
        val live: Live?, val sound: FilmSound,
        val startedAt: Long, val batteryAtStart: Int,
        /** How far the original's pictures are turned to be upright, as its file says. */
        val turn: Int,
        /** What the original's encoder was made for, for another that goes on where it ends. */
        val fps: Int, val bitrate: Int, val hdr: Boolean,
        /** The original's size, as the sensor lies. */
        val size: Size,
    ) {
        /** Of the sensor's whole 4:3. */
        val whole = WholeFilm.isWhole(size.width, size.height)

        /** [saved]: its own file, in the test. [chat]: where it is sent. */
        class Live(val saved: Pair<Uri, ParcelFileDescriptor>?, val chat: LiveToChat?, val file: FilmFile, val encoder: PictureEncoder, val width: Int, val height: Int)

        val files = listOfNotNull(originalFile, live?.file)
        val path = FilmPath()

        /** A moment just marked, in ms of the film, while it can still be undone. */
        var marked: Long? = null
        var lastAt = startedAt
        var lastOriginal = 0L

        /** The original's pictures at the last look, and for how many looks they stood still. */
        var lastPictures = 0
        var still = 0
        var lastLive = 0L
        var lastNoted = 0
        var hottest = 0

        /** What the live encoder was last asked for. */
        var liveBitrate = 0
    }

    fun start() = post {
        wanted = true
        if (_state.value.choice.placed) site.follow(film != null)
        tellPlace()
        if (open) return@post
        open = true
        val sounds = sounds()
        _state.update { it.copy(sounds = sounds, choice = it.choice.copy(soundBitrate = minOf(it.choice.soundBitrate, sounds.last()))) }
        tellCamera()
        openCamera()
        if (_state.value.choice.natural) listen()
    }

    /** What the camera that films now can do. */
    private fun tellCamera() {
        val range = traits.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        val manual = traits.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) == true
        val isos = traits.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)?.takeIf { manual }?.let { it.lower..it.upper }
        val shutters = traits.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.takeIf { manual }?.let { it.lower..it.upper }
        _state.update { s ->
            s.copy(
                front = eye.front, focuses = traits.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) != 0f, lensSteadies = lensMoves,
                zooms = listOf(0.6f, 1f, 2f, 3f).filter { range == null && it == 1f || range?.contains(it) == true },
                least = range?.lower ?: 1f, most = (range?.upper ?: 1f).coerceAtMost(10f), free = free(),
                isos = isos.takeIf { shutters != null }, shutters = shutters,
            )
        }
    }

    /** Whether the other camera can take over now: an HDR original beside an ordinary live film can't be drawn for one that lies otherwise. */
    private fun flips(): Boolean {
        val other = (if (eye === back) front else back) ?: return false
        val f = film ?: return true
        return other.turn() == f.turn || way?.let { !it.hdr || it.deep } == true
    }

    /**
     * To the other camera (hen, 2026-12-22: "is it possible to switch front and back camera while recording?"). One closes
     * before the other opens, so the pictures stop for a moment; the sound and the files go on.
     */
    override fun flip() = post {
        val other = (if (eye === back) front else back) ?: return@post
        val camera = device ?: return@post
        if (leaving != null || !flips()) return@post
        leaving = eye
        if (film != null) watchGap("the ${if (other.front) "front" else "back"} camera")
        swap(camera, other)
    }

    private fun swap(camera: CameraDevice, to: Eye) {
        asked++
        Log.i(TAG, "to camera ${to.id}")
        _state.update {
            it.copy(ready = false, takesPictures = false, choice = it.choice.copy(zoom = 1f, hand = FilmHand(), colourLock = false, spot = null, held = false))
        }
        val done = {
            if (open && leaving != null) {
                eye = to
                locked = false
                gains = null
                colours = null
                lens = null
                picture.front = to.front
                tellCamera()
                openCamera()
                // While it opens: it takes a moment too.
                film?.let { f -> encoderFor(f, eye.turn() != f.turn) }
            }
        }
        onClosed = done
        // Closed is said a moment after; should it never be, the other is tried all the same.
        handler.postDelayed({ if (onClosed === done) post { onClosed = null; done() } }, CLOSING_MS)
        runCatching { session?.stopRepeating() }
        session?.runCatching { close() }
        session = null
        picture.setOriginal(null)
        device = null
        camera.close()
    }

    /**
     * The encoder that goes on in [f]'s original with pictures of this kind ([PictureEncoder.drawn]): the one there is, or a new one
     * after it, in the same file.
     */
    private fun encoderFor(f: Film, drawn: Boolean): PictureEncoder {
        original?.let { was ->
            if (was.drawn == drawn) return was
            original = null
            was.finish()
        }
        // Until it says so itself: a surface named HLG is taken as full range.
        if (drawn) picture.squeezed = f.hdr
        return PictureEncoder("film-original", f.size.width, f.size.height, f.fps, f.bitrate, f.hdr, drawn = drawn, range = if (drawn) { full -> picture.squeezed = full } else null).also {
            it.into(f.originalFile)
            original = it
        }
    }

    /** The camera turned to can't film: back to the one before, once; without that one either, the film ends. */
    private fun cantFlip(camera: CameraDevice, why: String) {
        val before = leaving ?: return
        Log.w(TAG, "camera $id can't take over: $why")
        if (before === eye) {
            leaving = null
            if (film != null) endFilm(why) else say(why)
            if (device !== camera) camera.close()
            return
        }
        say(context.getString(R.string.film_cant_flip))
        swap(camera, before)
    }

    /** The screen went: what is being filmed is ended and kept, and the camera let go. */
    fun stop() = post {
        starting = false
        endFilm(context.getString(R.string.film_left_screen))
        wanted = false
        close()
    }

    /** Once every photo pressed for is taken: Done right after the shutter must not lose one. */
    private fun close() {
        if (wanted || !open) return
        if (owed + working > 0) {
            handler.postDelayed({ post(::close) }, 100)
            return
        }
        open = false
        looking.stop()
        site.leave()
        closeCamera()
    }

    fun release() {
        stop()
        post(::letGo)
    }

    private fun letGo() {
        if (open) {
            handler.postDelayed({ post(::letGo) }, 100)
            return
        }
        // After the photos still being written, and their being told.
        photos.execute {
            handler.post {
                picture.release()
                stills.values.forEach { it.close() }
                photos.shutdown()
                thread.quitSafely()
            }
        }
    }

    override fun choose(choice: FilmChoice) {
        val was = _state.value.choice
        // A finger on a slider, up to 120 times a second: the screen follows at once, the camera a little later with the last.
        if (choice.copy(hand = was.hand, zoom = was.zoom) == was) {
            _state.update { it.copy(choice = it.choice.copy(hand = choice.hand, zoom = choice.zoom)) }
            if (!moving.getAndSet(true)) {
                handler.postDelayed({
                    moving.set(false)
                    post(::repeat)
                }, MOVING_MS)
            }
        } else {
            post { set(choice) }
        }
    }

    private val moving = AtomicBoolean()

    /** Natural unasked for is taken back on a phone where it gives one sound on both sides. */
    private fun listen() = SoundProbe.once(context) { stereo ->
        post { if (!stereo && film == null && !kept.naturalChosen) _state.update { it.copy(choice = it.choice.copy(natural = false)) } }
    }

    /** What steadies now: what is chosen, where the camera has it. */
    private fun steady(way: Way?) = _state.value.choice.steady.within(FilmSteady.of(lensMoves, way != null && way.steady != CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF))

    private fun set(choice: FilmChoice) {
        val was = _state.value.choice
        val filming = film != null
        if (choice == was) return
        val again = choice.hdr != was.hdr || choice.liveHdr != was.liveHdr || choice.fps != was.fps || choice.originalBitrate != was.originalBitrate
        // The sound's quality is for the whole film too, but the camera needn't be set up again for it.
        if (filming && (choice.soundBitrate != was.soundBitrate || choice.live != was.live)) return
        val turned = choice.steady != was.steady
        if (filming && again) return
        _state.update { it.copy(choice = choice) }
        if (series) kept.keepPhotos(choice) else kept.keep(choice)
        if (choice.spot == null && was.spot != null) {
            looking.stop()
            free(device, session)
        }
        if (choice.liveBitrate != was.liveBitrate) {
            film?.live?.let { live ->
                // One that is sent goes by how the connection does too, at the next tick.
                val sent = live.chat?.film
                if (sent != null) sent.most(choice.liveBitrate) else live.encoder.bitrate(choice.liveBitrate)
            }
            if (filming) Log.i(TAG, "live bitrate asked: ${choice.liveBitrate}")
        }
        film?.sound?.natural = choice.natural
        if (choice.placed != was.placed) placing(choice.placed)
        if (choice.natural && !filming) listen()
        if (filming && turned) watchGap("stabilizer ${choice.steady}")
        // Before filming the camera is set up again for the digital one, as a film that starts so would be; the lens needs only be asked.
        val digital = turned && (!lensMoves || FilmSteady.DIGITAL in listOf(choice.steady, was.steady))
        if (again || digital && !filming) configure() else if (turned || choice.zoom != was.zoom || choice.colourLock != was.colourLock || choice.hand != was.hand || choice.spot != was.spot) repeat()
    }

    /** Focus and light for [spot] of the picture, by the camera still; [hold]: once found, both stay as they are. */
    override fun touch(spot: FilmSpot, hold: Boolean) = post {
        if (locked) free(device, session)
        _state.update { it.copy(choice = it.choice.copy(spot = spot, held = hold, hand = it.choice.hand.copy(focus = null))) }
        repeat()
        if (hold) looking.stop() else looking.from(_state.value.choice.zoom)
        // Held at once, focus would stay wherever the lens was.
        if (hold) handler.postDelayed({ if (_state.value.choice.let { it.held && it.spot === spot }) post(::lock) }, SETTLE_MS)
    }

    private fun lock() {
        val camera = device ?: return
        val s = session ?: return
        val w = way ?: return
        locked = true
        repeat()
        s.capture(request(camera, w, both = film != null).apply { set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START) }.build(), null, handler)
    }

    private fun free(camera: CameraDevice?, s: CameraCaptureSession?) {
        val was = locked
        locked = false
        val w = way
        if (!was || camera == null || s == null || w == null) return
        s.capture(request(camera, w, both = film != null).apply { set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL) }.build(), null, handler)
    }

    /** The place goes into the films and photos, or no longer does; a film's own starting place, once written, stays. */
    private fun placing(on: Boolean) {
        Log.i(TAG, "the place is ${if (on) "kept" else "left out"}")
        if (on) site.follow(film != null) else site.leave()
        if (!on) film?.let { f -> f.files.forEach { it.place(null, System.nanoTime() / 1000) } }
        tellPlace()
    }

    /** The phone's place, each time it is known anew; on [handler]'s thread. */
    private fun moved(place: FilmPlace) {
        tellPlace()
        val f = film ?: return
        if (f.path.keeps(place, SystemClock.elapsedRealtime() - f.startedAt)) f.files.forEach { it.place(place, System.nanoTime() / 1000) }
    }

    private fun tellPlace() {
        val within = site.now?.takeIf { it.hasAccuracy() }?.accuracy?.roundToInt()
        _state.update { it.copy(placeAllowed = FilmSite.allowed(context), placeWithin = within) }
    }

    /** Set by the screen, which can ask. */
    var onAskPlace: () -> Unit = {}

    override fun askPlace() = onAskPlace()

    /** The live film stops getting pictures and sound, or gets them again; the original goes on whole. */
    override fun pause(on: Boolean) = post {
        val f = film ?: return@post
        if (on == _state.value.paused) return@post
        val live = f.live ?: return@post
        live.file.hushed = on
        picture.hushed = on
        if (on) live.chat?.film?.paused(live.file.nowMs)
        if (!on) live.encoder.keyPicture()
        Log.i(TAG, if (on) "the live film is paused" else "the live film goes on")
        _state.update { it.copy(paused = on) }
    }

    /** Remembers this moment of the film, for viewers to jump to. */
    override fun mark() = post {
        val f = film ?: return@post
        tellMark(f)
        val at = f.originalFile.nowMs
        f.marked = at
        _state.update { it.copy(marks = it.marks + (at / 1000).toInt()) }
        handler.postDelayed({ if (f.marked == at) tellMark(f) }, UNDO_MS)
    }

    /** The viewers get a mark once it can no longer be undone. */
    private fun tellMark(f: Film) {
        f.marked?.let { f.live?.chat?.film?.mark(it) }
        f.marked = null
    }

    override fun unmark() = post {
        film?.marked = null
        _state.update { it.copy(marks = it.marks.dropLast(1)) }
    }

    /** How loud it is right now; asked many times a second by the screen. */
    override fun level(): List<FilmLevel>? = film?.sound?.level()

    /**
     * Takes a full picture, all the sensor gives, into the gallery; the film goes on. Pressed faster than the camera takes them, each
     * press still gets its photo.
     */
    override fun takePicture() = post {
        if (film == null && !series) return@post
        // A camera set up without photos, as some phones are while filming.
        if (session != null && way != null && way?.stills == null) return@post
        owed++
        tellComing()
        shoot()
    }

    private fun tellComing() = _state.update { it.copy(coming = owed + working) }

    /** The next photo owed, once the camera is ready for it. */
    private fun shoot() {
        if (owed == 0 || working >= PHOTOS_AT_ONCE - 1) return
        val camera = device ?: return
        val s = session ?: return
        val w = way ?: return
        val still = w.stills ?: return
        // Two right after each other come out lit differently (2026-12-28, the S25).
        val wait = lastShot + SHOTS_APART_MS - SystemClock.elapsedRealtime()
        if (wait > 0) {
            handler.postDelayed({ post(::shoot) }, wait)
            return
        }
        owed--
        working++
        lastShot = SystemClock.elapsedRealtime()
        // One the camera never says a word of must not hold up the rest.
        handler.postDelayed({
            if (working > 0 && SystemClock.elapsedRealtime() - lastShot >= SHOT_GONE_MS) post {
                Log.w(TAG, "$working photos never came")
                working = 1
                photoLost()
            }
        }, SHOT_GONE_MS)
        try {
            capture(camera, s, w, still)
        } catch (e: Exception) {
            working--
            tellComing()
            throw e
        }
    }

    /** A photo came, or won't. */
    private fun shotDone() {
        working = (working - 1).coerceAtLeast(0)
        shoot()
        tellComing()
    }

    private fun capture(camera: CameraDevice, s: CameraCaptureSession, w: Way, still: Still) {
        val before = dropped
        val turn = photoTurn()
        val choice = _state.value.choice
        val scene = hdrScene(still)
        s.capture(
            // Asked for as a film's, a photo is a single picture on the S25, its bright parts lost; as a photo it joins it with a darker one
            // (2026-12-29, hen: "the images i take with series look blown out").
            request(camera, w, both = film != null, if (w.photos) CameraDevice.TEMPLATE_STILL_CAPTURE else CameraDevice.TEMPLATE_VIDEO_SNAPSHOT).apply {
                addTarget(reader(still).surface)
                set(CaptureRequest.JPEG_ORIENTATION, turn)
                set(CaptureRequest.JPEG_QUALITY, 100.toByte())
                if (scene) askScene()
                // From the pictures the camera already has, where it does that.
                if (w.photos && scene) set(CaptureRequest.CONTROL_ENABLE_ZSL, true)
                site.now?.let { set(CaptureRequest.JPEG_GPS_LOCATION, it) }
                // The camera's slow, best cleaning, or none; never sharpened (hen, 2026-12-28: "i want to clean noise without sharpening").
                best(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES, CaptureRequest.NOISE_REDUCTION_MODE, if (choice.clean) CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY else CameraMetadata.NOISE_REDUCTION_MODE_OFF)
                best(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES, CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_OFF)
                best(CameraCharacteristics.HOT_PIXEL_AVAILABLE_HOT_PIXEL_MODES, CaptureRequest.HOT_PIXEL_MODE, CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY)
            }.build(),
            object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureStarted(session: CameraCaptureSession, request: CaptureRequest, timestamp: Long, frameNumber: Long) {
                    if (still.heic) turns[timestamp] = turn
                }

                override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                    Log.i(
                        TAG,
                        "picture taken${if (w.photos) " as a photo" else " as a film's"}${if (scene) ", HDR scene" else ""}, ${dropped - before} of the film's lost with it; ISO ${result.get(CaptureResult.SENSOR_SENSITIVITY)}, " +
                            "${(result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0) / 1_000_000} ms, noise reduction ${result.get(CaptureResult.NOISE_REDUCTION_MODE)}, edges ${result.get(CaptureResult.EDGE_MODE)}",
                    )
                }

                override fun onCaptureFailed(session: CameraCaptureSession, request: CaptureRequest, failure: CaptureFailure) {
                    Log.w(TAG, "the picture failed (${failure.reason})")
                    if (still.heic) noHeic = true
                    post(::photoLost)
                }

                override fun onCaptureBufferLost(session: CameraCaptureSession, request: CaptureRequest, target: Surface, frameNumber: Long) {
                    if (target != reader(still).surface) {
                        dropped++
                        return
                    }
                    Log.w(TAG, "the picture was lost")
                    if (still.heic) noHeic = true
                    post(::photoLost)
                }
            },
            handler,
        )
    }

    /** Whether a photo is asked for with the camera's HDR scene: it lights and colours the picture by itself, so not over what was set by hand. */
    private fun hdrScene(still: Still?): Boolean {
        val choice = _state.value.choice
        return still?.ultra == true && choice.hand.exposure == null && choice.hand.warmth == 0f && !choice.colourLock &&
            traits.get(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES)?.contains(CameraMetadata.CONTROL_SCENE_MODE_HDR) == true
    }

    private fun CaptureRequest.Builder.askScene() {
        set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_USE_SCENE_MODE)
        set(CaptureRequest.CONTROL_SCENE_MODE, CameraMetadata.CONTROL_SCENE_MODE_HDR)
    }

    private fun photoLost() {
        say(context.getString(R.string.film_photo_lost))
        shotDone()
    }

    private fun CaptureRequest.Builder.best(offered: CameraCharacteristics.Key<IntArray>, key: CaptureRequest.Key<Int>, mode: Int) {
        if (traits.get(offered)?.contains(mode) == true) set(key, mode)
    }

    private fun savePicture(image: Image) {
        val words = "${image.width}x${image.height}"
        if (image.format == ImageFormat.JPEG || image.format == ImageFormat.JPEG_R) {
            val bytes = image.planes[0].buffer.let { b -> ByteArray(b.remaining()).also { b.get(it) } }
            val kind = if (image.format == ImageFormat.JPEG) "JPEG" else "Ultra HDR"
            photos.execute { keepPicture(kind, "$words at quality ${JpegQuality.of(bytes)}") { FileOutputStream(it).write(bytes) } }
            return
        }
        // Copied out at once, so the camera has its room back; compressed aside, so it never waits for it.
        val photo = HeicPhoto(image)
        val turn = turns.remove(image.timestamp) ?: photoTurn()
        val place = site.now
        val now = ZonedDateTime.now()
        val light = exposureNow
        val exif = PhotoExif(
            Build.MANUFACTURER, Build.MODEL, now.format(DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.US)), now.format(DateTimeFormatter.ofPattern("xxx", Locale.US)),
            light.iso, light.shutter, aperture, focal, place?.latitude, place?.longitude, turn,
        ).bytes()
        photos.execute { keepPicture("HEIC", words) { photo.write(it, turn, exif) } }
    }

    /** Into the gallery's Pictures/[folder], hidden until [write] is done; on [photos]' thread. */
    private fun keepPicture(kind: String, words: String, write: (FileDescriptor) -> Unit) {
        val r = context.contentResolver
        var uri: Uri? = null
        val began = SystemClock.elapsedRealtime()
        try {
            uri = checkNotNull(r.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "Talk " + SimpleDateFormat("yyyy-MM-dd HH.mm.ss.SSS", Locale.US).format(Date()) + (if (to == null) " $kind" else "") + if (kind == "HEIC") ".heic" else ".jpg")
                put(MediaStore.MediaColumns.MIME_TYPE, if (kind == "HEIC") "image/heic" else "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + folder)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            })) { "no place in the gallery" }
            val size = checkNotNull(r.openFileDescriptor(uri, "rw")) { "the picture's file can't be opened" }.use { write(it.fileDescriptor); it.statSize }
            r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            Log.i(TAG, "picture saved: $kind $words, ${size / 1000} KB, in ${SystemClock.elapsedRealtime() - began} ms, $dropped of the film's lost so far")
        } catch (e: Exception) {
            Log.w(TAG, "a $kind picture", e)
            if (kind == "HEIC") noHeic = true
            uri?.let { r.delete(it, null, null) }
            say(context.getString(R.string.film_photo_failed, e.message ?: e.javaClass.simpleName))
            return
        }
        val small = runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(r, uri)) { decoder, _, _ ->
                decoder.setTargetSampleSize(16)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }.asImageBitmap()
        }.getOrNull()
        _state.update { it.copy(pictures = it.pictures + 1, picture = small, shots = if (series) it.shots + (uri.toString() to small) else emptyMap()) }
        handler.post {
            // Pressed for just before the film ended, it is that one's.
            val live = film?.live?.takeIf { !_state.value.paused } ?: over?.takeIf { (_, at) -> film == null && SystemClock.elapsedRealtime() - at < SHOT_GONE_MS }?.first
            tellPhoto(uri, live, 0)
        }
    }

    /** The photo at [uri] goes to where [live] is streamed; of a film that has just begun, its message comes in a moment. */
    private fun tellPhoto(uri: Uri, live: Film.Live?, tries: Int) {
        val sent = live?.chat?.film
        if (sent == null && live?.chat != null && tries < 20) handler.postDelayed({ tellPhoto(uri, live, tries + 1) }, 200)
        else to?.photo?.invoke(uri, sent)
    }

    override fun caption(words: String) = _state.update { it.copy(caption = words) }

    /** The message for the film that begins now: it goes with this one only. */
    private fun takeCaption(): String = _state.getAndUpdate { it.copy(caption = "") }.caption

    override fun film() = post {
        if (film != null || starting || !_state.value.ready) return@post
        if (way?.photos != true) return@post begin()
        starting = true
        configure()
    }

    override fun end() = post { endFilm(null) }

    /** The button of a held film was let go: it ends, once there is enough of it to be a film. */
    fun letGoFilm() = post {
        if (starting) letGo = true
        endShort()
    }

    private fun endShort() {
        val f = film ?: return
        val wait = f.startedAt + SeriesPlaces.SHORTEST_MS - SystemClock.elapsedRealtime()
        if (wait > 0) handler.postDelayed({ post { if (film === f) endFilm(null) } }, wait) else endFilm(null)
    }

    private fun post(work: () -> Unit) {
        handler.post {
            try {
                work()
            } catch (e: Exception) {
                Log.w(TAG, "the camera", e)
                say(context.getString(R.string.film_went_wrong, e.message ?: e.javaClass.simpleName))
            }
        }
    }

    private fun say(message: String) = _state.update { it.copy(message = message) }

    @SuppressLint("MissingPermission") // The screen asks before it starts this.
    private fun openCamera() {
        manager.openCamera(id, executor, object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                if (!open || device != null || camera.id != id) {
                    camera.close()
                    return
                }
                device = camera
                post { configure() }
            }

            override fun onClosed(camera: CameraDevice) {
                val next = onClosed ?: return
                onClosed = null
                post(next)
            }

            override fun onDisconnected(camera: CameraDevice) = lost(camera, context.getString(R.string.film_taken))

            override fun onError(camera: CameraDevice, error: Int) = lost(camera, context.getString(R.string.film_camera_failed, error))
        })
    }

    private fun lost(camera: CameraDevice, why: String) {
        if (device == null && leaving != null && camera.id == id) {
            cantFlip(camera, why)
            return
        }
        if (device === camera) {
            leaving = null
            endFilm(why)
        }
        camera.close()
        if (device === camera) {
            device = null
            session = null
            _state.update { it.copy(ready = false, message = why) }
        }
    }

    private fun closeCamera() {
        asked++
        leaving = null
        onClosed = null
        session?.runCatching { close() }
        session = null
        device?.close()
        device = null
        starting = false
        original?.release()
        original = null
        _state.update { it.copy(ready = false) }
    }

    /**
     * One way of asking the camera. [photos]: as for photos, with no film; the camera then joins several pictures into one, which it doesn't
     * for a photo beside a film. Otherwise for films: whether each output is HDR, whether the live film stays so ([deep]), and which steadying. */
    private data class Way(val hdr: Boolean, val liveHdr: Boolean, val deep: Boolean, val fps: Int, val steady: Int, val stills: Still?, val tall: Size? = null, val whole: Size? = null, val photos: Boolean = false) {
        /** The original's size: 4K, or ([whole]) all of the sensor; the live film has the same shape. */
        val size get() = whole ?: Size(WIDTH, HEIGHT)

        /** The original's [bitrate], chosen for 4K: more for a larger film, so it is as sharp. */
        fun bits(bitrate: Int) = if (whole == null) bitrate else WholeFilm.bitrate(bitrate / 4, whole.width, whole.height)

        val words: String
            get() = if (photos) "photos only" + (stills?.let { " · ${it.kind.words} ${it.size.width}x${it.size.height}" } ?: "") + (tall?.let { " · seen whole, ${it.width}x${it.height}" } ?: "") else (whole?.let { "4:3 ${it.width}x${it.height}" } ?: "4K") + (if (hdr) " HDR" else ", no HDR") + " · $fps a second · " + when {
                deep -> "live 1080p HDR"
                !hdr -> "live 1080p"
                liveHdr -> "live 1080p, made ordinary by Talk"
                else -> "live 1080p, ordinary from the camera"
            } + (if (steady == CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF) " · no digital stabilizer" else if (steady == CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION) " · stabilizer for every picture" else " · stabilizer") + (if (stills != null) " · ${stills.kind.words} photos ${(stills.size.width * stills.size.height + 500_000) / 1_000_000} MP" else " · no photos while filming") + if (tall != null) " · seen whole, ${tall.width}x${tall.height}" else ""
    }

    /** What the choice asks for, then each less of it, so it always films something and says what. */
    private fun ways(choice: FilmChoice): List<Way> {
        val profiles = traits.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)
        val tenBit = traits.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            ?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT) == true
        val steadies = traits.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)?.toList().orEmpty()
        // The one for every picture first: the other is sure to steady only the original, not the live film and the screen.
        val steady = listOf(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)
            .filter { it in steadies }
        val ranges = traits.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty()
        val rates = listOf(choice.fps, 30).distinct().filter { it == 30 || Range(it, it) in ranges }
        val map = traits.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        // A photo as the phone's camera takes it: the largest the sensor gives, not the film's 16:9 of it.
        fun most(format: Int) = map?.getOutputSizes(format)?.maxByOrNull { it.width.toLong() * it.height }
        val raw = most(ImageFormat.YUV_420_888).takeIf { !noHeic }
        val glowing = most(ImageFormat.JPEG_R)
        val sizes = listOfNotNull(
            glowing?.let { Still(it, Still.Kind.ULTRA_HDR) }, glowing?.let { Still(it, Still.Kind.ULTRA_HDR_HLG) },
            raw?.let { Still(it, Still.Kind.HEIC) }, most(ImageFormat.JPEG)?.let { Still(it, Still.Kind.JPEG) }, Still(Size(WIDTH, HEIGHT), Still.Kind.JPEG),
        ).distinct() + null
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
        val all = rates.flatMap { fps -> lights.flatMap { (hdr, liveHdr, deep) -> sizes.flatMap { still -> steady.map { it to still } }.plus(sizes.map { CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF to it }).map { (s, still) -> Way(hdr, liveHdr, deep, fps, s, still) } } }
        if (!series) return all
        // The photo's whole picture on the screen where the camera gives it: the larger one from the back camera only, as the front one
        // stalled with less.
        val given = map?.getOutputSizes(android.graphics.SurfaceTexture::class.java).orEmpty().toSet()
        val talls = listOf(Size(1920, 1440), Size(1440, 1080)).filter { it in given && (it.width == 1440 || !eye.front) }
        val glows = all.filter { it.stills?.ultra == true }
        // Films of all of the sensor too (hen, 2026-12-28), where the camera has them at the film's rate. Each way that is refused takes time, so
        // only the best ones are asked for.
        fun wholes(fps: Int) = WholeFilm.sizes(map?.getOutputSizes(android.media.MediaCodec::class.java).orEmpty()
            .filter { map!!.getOutputMinFrameDuration(android.media.MediaCodec::class.java, it) <= 1_010_000_000L / fps }
            .map { it.width to it.height }, easy = eye.front).map { (w, h) -> Size(w, h) }
        val whole = talls.flatMap { t -> rates.flatMap { fps -> wholes(fps).flatMap { size -> glows.filter { it.fps == fps }.take(2).map { it.copy(tall = t, whole = size) } } } }
        Log.i(TAG, "camera $id: 4:3 films ${whole.map { it.whole }.distinct()}")
        val films = whole + talls.flatMap { t -> glows.map { it.copy(tall = t) } } + all
        if (film != null || starting) return films
        // Until a film is asked for, only photos, for which the screen's picture needs no HDR.
        val photos = sizes.filterNotNull().distinct().flatMap { still ->
            talls.ifEmpty { listOf(null) }.take(1).map { Way(false, false, false, 30, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF, still, tall = it, photos = true) }
        }
        return photos + films
    }

    private fun configure() {
        if (device == null) return
        val f = film
        val w = way
        if (f != null) {
            // The same film goes on: only what its files were begun with, and the photos as they can be.
            if (leaving == null || w == null) return
            val drawn = eye.turn() != f.turn
            attempt(ways(_state.value.choice).filter { it.hdr == w.hdr && it.liveHdr == w.liveHdr && it.deep == w.deep && (if (drawn) f.whole || it.whole == null else it.size == f.size) }, 0, ++asked)
            return
        }
        locked = false
        // A film that begins from the photos keeps the place that was tapped.
        _state.update { it.copy(ready = false, camera = "", free = free(), choice = it.choice.copy(spot = it.choice.spot.takeIf { starting }, held = false)) }
        attempt(ways(_state.value.choice), 0, ++asked)
    }

    private fun attempt(ways: List<Way>, at: Int, turn: Int) {
        val camera = device ?: return
        if (turn != asked) return
        val way = ways.getOrNull(at)
        if (way == null) {
            if (leaving != null) {
                cantFlip(camera, context.getString(R.string.film_cant))
                return
            }
            say(context.getString(R.string.film_cant))
            if (starting) {
                starting = false
                configure()
            }
            return
        }
        fun next(why: String) {
            Log.w(TAG, "not possible: ${way.words}: $why")
            post { attempt(ways, at + 1, turn) }
        }
        session?.runCatching { close() }
        session = null
        val f = film
        if (f == null) {
            original?.release()
            original = null
        }
        // A camera that lies otherwise than the one the film began with: its pictures are drawn into the original.
        val drawn = f != null && eye.turn() != f.turn
        val encoder = try {
            if (way.photos) null
            else if (f != null) encoderFor(f, drawn)
            else PictureEncoder("film-original", way.size.width, way.size.height, way.fps, way.bits(_state.value.choice.originalBitrate), way.hdr, drawn = false)
        } catch (e: Exception) {
            next("the encoder: ${e.message}")
            return
        }
        original = encoder
        // Drawn into the original, the pictures come as large as it is.
        val seen = if (drawn) way.size else way.tall ?: Size(LivePicture.WIDTH, LivePicture.HEIGHT)
        try {
            picture.light(way.liveHdr, way.deep)
            picture.size(seen.width, seen.height)
            if (drawn && f != null && encoder != null) picture.setOriginal(encoder.surface, f.turn, f.size.width, f.size.height) else picture.setOriginal(null)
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
        val outputs = listOfNotNull(if (drawn || encoder == null) null else output(encoder.surface, way.hdr), output(picture.input, way.liveHdr)) +
            way.stills?.let {
                listOf(OutputConfiguration(reader(it).surface).apply { if (it.kind == Still.Kind.ULTRA_HDR_HLG) dynamicRangeProfile = DynamicRangeProfiles.HLG10 })
            }.orEmpty()
        val wanted = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, executor, object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(s: CameraCaptureSession) {
                if (turn != asked || device !== camera) {
                    s.close()
                    return
                }
                session = s
                this@Filmer.way = way
                this@Filmer.drawn = drawn
                try {
                    repeat()
                } catch (e: Exception) {
                    next("the pictures: ${e.message}")
                    return
                }
                leaving = null
                Log.i(TAG, "camera $id: ${way.words}${if (drawn) ", the original drawn" else ""}")
                _state.update { it.copy(ready = true, tall = WholeFilm.isWhole(seen.width, seen.height), whole = f?.whole ?: (way.whole != null), flips = flips(), camera = way.words, takesPictures = way.stills != null, steadies = FilmSteady.of(lensMoves, way.steady != CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)) }
                // Photos pressed for while it was being set up.
                post(::shoot)
                if (starting) post(::beginAsked)
            }

            override fun onConfigureFailed(s: CameraCaptureSession) = next("the camera refused")
        })
        try {
            if (!way.photos) wanted.sessionParameters = request(camera, way, both = !drawn).build()
            camera.createCaptureSession(wanted)
        } catch (e: Exception) {
            next(e.message ?: e.javaClass.simpleName)
        }
    }

    private var way: Way? = null

    /** The original gets its pictures from [picture], not from the camera. */
    private var drawn = false

    private fun request(camera: CameraDevice, way: Way, both: Boolean, kind: Int = if (way.photos) CameraDevice.TEMPLATE_PREVIEW else CameraDevice.TEMPLATE_RECORD) = camera.createCaptureRequest(kind).apply {
        addTarget(picture.input)
        if (both && !drawn) original?.let { addTarget(it.surface) }
        // For photos the camera's own, longer in the dark; and its HDR scene all the time, so the light is right when a photo is taken.
        if (!way.photos) set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, if (film == null && series) slower(way.fps) else Range(way.fps, way.fps))
        if (way.photos && hdrScene(way.stills)) askScene()
        val steady = steady(way)
        set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, if (steady == FilmSteady.DIGITAL) way.steady else CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
        // With the digital one the lens is the camera's to move or hold still (the S25 moves it). The S25 lists this only for each lens, not for
        // the camera that joins them, so whether it listens is read from what it answers ([steadied]).
        if (steady != FilmSteady.DIGITAL && lensMoves) {
            set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, if (steady == FilmSteady.OPTICAL) CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON else CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF)
        }
        set(CaptureRequest.CONTROL_AF_MODE, if (film == null && series) CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE else CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        // The colours as they are now, whatever the stage's lights do.
        set(CaptureRequest.CONTROL_AWB_LOCK, _state.value.choice.colourLock)
        _state.value.choice.spot?.let { spot ->
            if ((traits.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0) > 0) set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(area(spot, LookAway.FOCUS_SHARE)))
            if ((traits.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0) > 0) set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(area(spot, LookAway.LIGHT_SHARE)))
        }
        set(CaptureRequest.CONTROL_AE_LOCK, locked)
        val hand = _state.value.choice.hand
        hand.focus?.let { near ->
            set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            set(CaptureRequest.LENS_FOCUS_DISTANCE, near * (traits.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f))
        }
        traits.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)?.let { range ->
            set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, (hand.light * if (hand.light < 0) -range.lower else range.upper).roundToInt())
        }
        val light = hand.exposure
        val isos = traits.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val times = traits.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        if (light != null && isos != null && times != null) {
            val picture = 1_000_000_000L / way.fps
            set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            set(CaptureRequest.CONTROL_AE_LOCK, false)
            set(CaptureRequest.SENSOR_SENSITIVITY, isos.clamp(light.iso))
            // Never longer than a picture's time, or the film would have fewer pictures.
            set(CaptureRequest.SENSOR_EXPOSURE_TIME, minOf(times.clamp(light.shutter), picture))
            set(CaptureRequest.SENSOR_FRAME_DURATION, picture)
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

    /**
     * With no film the camera may light each picture longer in the dark, for photos with less grain; unless it would have to be set up
     * anew for the film's own rate, as a film has to start at once.
     */
    private fun slower(fps: Int): Range<Int> {
        val same = Range(fps, fps)
        if (CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE in traits.availableSessionKeys.orEmpty()) return same
        return traits.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty().filter { it.upper == fps && it.lower >= 10 }.minByOrNull { it.lower } ?: same
    }

    /** [spot]'s surroundings, [share] of the picture's width, on the sensor, whose 16:9 middle, or 4:3 whole, is the picture (zoomed, it still counts as the whole). */
    private fun area(spot: FilmSpot, share: Float): MeteringRectangle {
        val all = traits.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: Rect(0, 0, WIDTH, HEIGHT)
        // The front camera is seen as in a mirror.
        val at = (if (eye.front) FilmSpot(1 - spot.x, spot.y) else spot).onSensor(eye.turn())
        val high = minOf(all.height(), if (_state.value.tall) all.width() * 3 / 4 else all.width() * HEIGHT / WIDTH)
        val side = (all.width() * share).roundToInt()
        val x = (at.x * all.width()).roundToInt() - side / 2
        val y = (all.height() - high) / 2 + (at.y * high).roundToInt() - side / 2
        return MeteringRectangle(x.coerceIn(0, all.width() - side), y.coerceIn(0, all.height() - side), side, side, MeteringRectangle.METERING_WEIGHT_MAX)
    }

    /** The film's sound is always inside the film, so only what this phone's encoder makes is offered. */
    private fun sounds(): List<Int> {
        val most = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { it.isEncoder && MediaFormat.MIMETYPE_AUDIO_AAC in it.supportedTypes }
            .maxOfOrNull { it.getCapabilitiesForType(MediaFormat.MIMETYPE_AUDIO_AAC).audioCapabilities?.bitrateRange?.upper ?: 0 } ?: 0
        Log.i(TAG, "the sound's encoder gives up to $most")
        return FilmChoice.sounds(most)
    }

    private fun free() = StatFs(Environment.getExternalStorageDirectory().path).availableBytes

    /** The camera's pictures: to the screen, and to the original too while filming. */
    private fun repeat() {
        val camera = device ?: return
        val s = session ?: return
        val w = way ?: return
        s.setRepeatingRequest(request(camera, w, both = film != null).build(), object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                steadied(result)
                result.get(CaptureResult.SENSOR_TIMESTAMP)?.let { gap(it, result.get(CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE)) }
                val nearest = traits.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
                result.get(CaptureResult.LENS_FOCUS_DISTANCE)?.let { if (nearest > 0f) focusNow = (it / nearest).coerceIn(0f, 1f) }
                val iso = result.get(CaptureResult.SENSOR_SENSITIVITY)
                val time = result.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                if (iso != null && time != null) exposureNow = FilmExposure(iso, time)
                aperture = result.get(CaptureResult.LENS_APERTURE)
                focal = result.get(CaptureResult.LENS_FOCAL_LENGTH)
                result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID)?.let(::through)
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

    /** Another lens took over with the zoom: the widest often can't focus. */
    private fun through(physical: String) {
        if (physical == lens) return
        lens = physical
        val its = runCatching { manager.getCameraCharacteristics(physical) }.getOrNull()
        val nearest = its?.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)
        val moves = its == null || moves(its)
        Log.i(TAG, "lens $physical, focuses from $nearest, ${if (moves) "moves" else "doesn't move"} to steady")
        _state.update { it.copy(focuses = nearest != 0f, lensSteadies = moves) }
    }

    private fun moves(its: CameraCharacteristics) =
        its.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)?.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON) == true

    /** What the camera says it steadies with, in words, each time it changes. */
    private var steadyWords = ""

    private fun steadied(result: TotalCaptureResult) {
        val lenses = result.physicalCameraTotalResults.map { (one, its) -> "lens $one ${its.get(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE)}" }
        val words = "digital ${result.get(CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE)}, optical ${result.get(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE)}" + lenses.joinToString("") { ", $it" }
        if (words == steadyWords) return
        steadyWords = words
        Log.i(TAG, "stabilizer asked ${steady(way)}, the camera says: $words")
    }

    private var switchedTo = ""

    private fun watchGap(to: String) {
        switchedTo = to
        switchedAt = SystemClock.elapsedRealtime()
        droppedAtSwitch = dropped
        longestGap = 0
    }

    /** After the stabilizer or the camera was turned while filming: how long the pictures stopped for, once three seconds have passed. */
    private fun gap(at: Long, mode: Int?) {
        if (switchedAt != 0L) {
            longestGap = maxOf(longestGap, at - lastPicture)
            if (SystemClock.elapsedRealtime() - switchedAt > 3_000) {
                switchedAt = 0
                switchWords = "To $switchedTo: longest gap ${longestGap / 1_000_000} ms, lost ${dropped - droppedAtSwitch}"
                Log.i(TAG, "$switchWords, the camera says mode $mode")
            }
        }
        lastPicture = at
    }

    /** The film that was asked for while the camera was set up for photos. */
    private fun beginAsked() {
        if (!starting) return
        val short = letGo
        starting = false
        try {
            begin()
        } catch (e: Exception) {
            configure()
            throw e
        }
        if (short) endShort()
    }

    private fun begin() {
        val encoder = original ?: return
        val choice = _state.value.choice
        val shown = picture.rotation * 90
        val upright = shown % 180 == 0
        val name = "Talk " + SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(Date())
        val opened = ArrayList<Pair<Uri, ParcelFileDescriptor>>()
        var chat: LiveToChat? = null
        var live: PictureEncoder? = null
        try {
            opened += newFilm("$name original ${if (way?.whole != null) "4x3" else "4K"}${if (way?.hdr == true) " HDR" else ""}.mp4")
            if (choice.live && to == null) opened += newFilm("$name live 1080p${if (way?.deep == true) " HDR" else ""}.mp4")
            // The live picture is drawn upright by LivePicture; the original as the sensor lies, its turn said in the file.
            val size = way?.takeIf { it.whole != null }?.tall ?: Size(LivePicture.WIDTH, LivePicture.HEIGHT)
            val w = if (upright) size.height else size.width
            val h = if (upright) size.width else size.height
            if (choice.live) live = PictureEncoder("film-live", w, h, 30, WholeFilm.bitrate(choice.liveBitrate, w, h), way?.deep == true, even = true)
            // Both films say where they were filmed (hen, 2026-12-22).
            val place = site.now
            Log.i(TAG, if (place == null) "no place for this film" else "the place is in ${if (choice.live) "both films" else "the film"}, to within ${place.accuracy.toInt()} m")
            val here = place?.let(FilmSite::place)
            // The track is there whenever a place may still come, or be asked for, while filming.
            val placed = FilmSite.allowed(context)
            val originalFile = OriginalFile(opened[0].second.fileDescriptor, eye.turn(), here, placed)
            val deep = way?.deep == true
            if (choice.live && to != null) {
                chat = LiveToChat(to.films, to.chat, choice.liveBitrate, joins = series) { started ->
                    LiveFilms.Look(w, h, deep, started, TimeZone.getDefault().getOffset(started) / 60_000, here, takeCaption())
                }
            }
            val liveFile = (chat ?: opened.getOrNull(1)?.let { LiveToFile(it.second.fileDescriptor) })?.let { LiveFile(it, w, h, deep, choice.liveSound, here, placed) }
            listOfNotNull(originalFile, liveFile).forEach { it.place(here, 0) }
            if (choice.placed) site.follow(filming = true)
            encoder.into(originalFile)
            if (liveFile != null) live?.into(liveFile)
            dropped = 0
            switchedAt = 0
            switchWords = ""
            val now = SystemClock.elapsedRealtime()
            film = Film(
                opened[0].first, opened[0].second, originalFile,
                if (live != null && liveFile != null) Film.Live(opened.getOrNull(1), chat, liveFile, live, w, h) else null,
                FilmSound(context, listOfNotNull(FilmSound.Track(originalFile, choice.soundBitrate), liveFile?.let { FilmSound.Track(it, choice.liveSound) }), choice.natural), now, battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY), eye.turn(),
                way?.fps ?: 30, way?.bits(choice.originalBitrate) ?: choice.originalBitrate, way?.hdr == true, way?.size ?: Size(WIDTH, HEIGHT),
            )
            picture.hushed = false
            picture.setEncoder(live?.surface, w, h)
            repeat()
        } catch (e: Exception) {
            if (film == null) {
                live?.release()
                opened.forEach { (uri, fd) -> fd.close(); context.contentResolver.delete(uri, null, null) }
                throw e
            }
            endFilm(context.getString(R.string.film_cant_start, e.message ?: e.javaClass.simpleName))
            return
        }
        turns.clear()
        _state.update { it.copy(filming = true, flips = flips(), seconds = 0, pictures = 0, picture = null, marks = emptyList(), paused = false, numbers = "", message = "", sending = null, viewers = emptyList()) }
        handler.postDelayed(::tick, 1_000)
    }

    /** A new entry in the gallery's Movies/[folder], hidden until it is whole. */
    private fun newFilm(name: String): Pair<Uri, ParcelFileDescriptor> {
        val r = context.contentResolver
        val uri = checkNotNull(r.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + folder)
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
        val warm = warmth(now, heat)
        val charge = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val free = free()
        // How long the free space lasts at the chosen bitrates (the sound's 256 kbit/s is in both files).
        val choice = _state.value.choice
        val left = FilmRoom.seconds(free, choice.written)
        // And the battery, once this film has used enough of it to tell.
        val used = f.batteryAtStart - charge
        val batteryLeft = if (used >= 2) ", battery for ${FilmRoom.words(seconds.toLong() * charge / used)}" else ""
        val numbers = "Room for ${FilmRoom.words(left)}$batteryLeft\n" +
            "Sound left / right ${f.sound.peak()} at its loudest, distorted ${f.sound.distorted} times, ${f.sound.mic}\n" +
            "Original ${rate(f.originalFile.videoBytes - f.lastOriginal)} Mbit/s · ${f.originalFile.pictures} pictures\n" +
            (f.live?.file?.let { "Live ${rate(it.videoBytes - f.lastLive)} Mbit/s · ${it.pictures} pictures\n" } ?: "") +
            "Lost $dropped · heat ${HEAT.getOrElse(heat) { "?" }}, ${warm.limit ?: "?"}% of the limit, battery ${warm.battery ?: "?"} C · battery $charge% (was ${f.batteryAtStart}%) · ${free / 1_000_000_000} GB free" +
            if (switchWords.isEmpty()) "" else "\n$switchWords"
        // A loss that nothing else says: the encoder may drop every picture and call it no error.
        val pictures = f.originalFile.pictures
        f.still = if (pictures == f.lastPictures && _state.value.ready) f.still + 1 else 0
        f.lastPictures = pictures
        if (f.still == 3) {
            Log.w(TAG, "the original gets no pictures")
            say(context.getString(R.string.film_original_stuck))
        }
        f.lastAt = now
        f.lastOriginal = f.originalFile.videoBytes
        f.lastLive = f.live?.file?.videoBytes ?: 0
        if (seconds - f.lastNoted >= 10) {
            f.lastNoted = seconds
            Log.i(TAG, "$seconds s: " + numbers.replace('\n', ' '))
            Log.i(TAG, "light: " + lightWords())
            f.live?.chat?.film?.watching()?.takeIf { it.isNotEmpty() }?.let { all -> Log.i(TAG, "${all.size} watching, behind " + all.joinToString { v -> (if (v.paused) "paused" else "${v.behindMs} ms") + (v.missing?.let { ", ${it / 1000} kB not downloaded" } ?: "") }) }
        }
        val going = f.live?.chat?.film?.state?.value
        if (going != null && going.bitrate != f.liveBitrate) {
            Log.i(TAG, "live bitrate ${going.bitrate}: ${going.behindMs} ms behind")
            f.live.encoder.bitrate(WholeFilm.bitrate(going.bitrate, f.live.width, f.live.height))
            f.liveBitrate = going.bitrate
        }
        _state.update { it.copy(seconds = seconds, numbers = numbers, free = free, heat = warm, sending = going, viewers = f.live?.chat?.film?.watching().orEmpty(),
            film = f.live?.chat?.film?.messageId.orEmpty(), filmItem = f.live?.chat?.film?.itemId.orEmpty()) }
        val why = (f.sound.failed ?: f.files.firstNotNullOfOrNull { it.failed } ?: original?.failed ?: f.live?.encoder?.failed)
            ?.let { context.getString(R.string.film_stopped, it) }
            ?: if (free < FilmRoom.KEPT) context.getString(R.string.film_phone_full) else null
        if (why != null) endFilm(why) else handler.postDelayed(::tick, 1_000)
    }

    /** How warm the phone is, read every ten seconds: it changes slowly, and Android answers no more often. [level]: its own word for it, always the newest. */
    private fun warmth(now: Long, level: Int): FilmHeat {
        val last = _state.value.heat
        if (last != null && now - warmAt < WARM_MS) return last.copy(level = level)
        warmAt = now
        val tenths = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val headroom = runCatching { power.getThermalHeadroom(0) }.getOrDefault(Float.NaN)
        return FilmHeat.of(tenths, headroom, level)
    }

    /** What the light went by: for a film that came out too bright or too dim. */
    private fun lightWords() = _state.value.choice.let { c ->
        "ISO ${exposureNow.iso}, 1/${1_000_000_000L / exposureNow.shutter.coerceAtLeast(1)} s, slider ${c.hand.light}, " +
            (if (c.hand.exposure != null) "by hand" else if (c.held) "locked" else if (c.spot != null) "by a tap" else "the whole picture")
    }

    private fun endFilm(why: String?) {
        val f = film ?: return
        val asked = SystemClock.elapsedRealtime()
        film = null
        over = f.live?.takeIf { !_state.value.paused }?.let { it to asked }
        _state.update { it.copy(filming = false, ending = true, ready = false) }
        // The camera first stops feeding the original, then each encoder gives what is still inside.
        runCatching { session?.stopRepeating() }
        runCatching { picture.setEncoder(null, 0, 0) }
        runCatching { picture.setOriginal(null) }
        f.live?.encoder?.finish()
        original?.finish()
        original = null
        f.sound.finish()
        if (_state.value.choice.placed) site.follow()
        tellMark(f)
        // The live one first: whoever watches learns that it ended while the original, which may be long, is closed.
        val liveGood = f.live?.file?.close() ?: true
        val sent = f.live?.chat?.film
        // Also when nothing came after its beginning.
        sent?.end()
        val whole = keep(f.originalFile.close(), f.originalFd, f.originalUri)
        val good = whole and (f.live?.saved?.let { (uri, fd) -> keep(liveGood, fd, uri) } ?: true)
        if (whole && sent != null) to?.saved?.invoke(sent, f.originalUri)
        val seconds = ((SystemClock.elapsedRealtime() - f.startedAt) / 1000).toInt()
        val summary = "$seconds s, original ${f.originalFile.videoBytes / 1_000_000} MB with ${f.originalFile.pictures} pictures, " +
            (f.live?.file?.let { "live ${it.videoBytes / 1_000_000} MB with ${it.pictures}" } ?: "no live") + ", lost $dropped, places ${f.files.joinToString(" and ") { "${it.places}" }}, " +
            "sound distorted ${f.sound.distorted} times, hottest ${HEAT.getOrElse(f.hottest) { "?" }}, battery ${f.batteryAtStart}% to ${battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}%" +
            _state.value.marks.let { if (it.isEmpty()) "" else ", marked at " + it.joinToString { at -> FilmRoom.clock(at) } }
        _state.value.choice.hand.exposure?.let { Log.i(TAG, "light by hand at the end: asked ISO ${it.iso}, ${it.shutter / 1000} us; the camera used ISO ${exposureNow.iso}, ${exposureNow.shutter / 1000} us") }
        Log.i(TAG, "saving took ${SystemClock.elapsedRealtime() - asked} ms")
        Log.i(TAG, "filmed: ${way?.words}, stabilizer ${steady(way)} ($steadyWords) at the end: $summary")
        _state.update {
            it.copy(
                ending = false, paused = false, sending = null, viewers = emptyList(), film = "", filmItem = "",
                // Every film starts with everything the camera's own; in the photo series the photos go on as they were.
                choice = if (series) it.choice else it.choice.copy(hand = FilmHand(), colourLock = false),
                message = listOfNotNull(
                    why, if (!good) context.getString(R.string.film_not_saved) else if (to == null) "Saved in the gallery, in $folder." else if (series) null else context.getString(R.string.film_was_saved),
                    summary.takeIf { to == null },
                ).joinToString("\n"),
            )
        }
        configure()
    }

    private fun keep(good: Boolean, fd: ParcelFileDescriptor, uri: Uri): Boolean {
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
        const val SETTLE_MS = 900L

        /** Photos the camera may hold for Talk at a time, one of them being copied out; the least time between two; and when one won't come. */
        const val PHOTOS_AT_ONCE = 3
        const val SHOTS_APART_MS = 400L
        const val SHOT_GONE_MS = 8_000L
        const val CLOSING_MS = 1_500L

        /** Undo beside a mark is there for three seconds. */
        const val UNDO_MS = 3_500L

        /** The phone's turn, five times a second. */
        private const val LOOK_US = 200_000

        /** The camera is asked anew at most once a picture. */
        const val MOVING_MS = 33L
        const val WARM_MS = 10_000L
        val HEAT = listOf("none", "light", "moderate", "severe", "critical", "emergency", "shutdown")
    }
}
