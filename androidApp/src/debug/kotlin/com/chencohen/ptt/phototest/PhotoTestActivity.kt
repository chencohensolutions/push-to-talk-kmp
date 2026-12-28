package com.chencohen.ptt.phototest

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraExtensionCharacteristics
import android.hardware.camera2.CameraExtensionSession
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.ExtensionSessionConfiguration
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import android.view.Gravity
import android.view.OrientationEventListener
import android.view.Surface
import android.view.TextureView
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.chencohen.ptt.film.FilmTurn
import com.chencohen.ptt.film.PhotoExif
import com.chencohen.ptt.ui.film.HeicPhoto
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * "Talk photo test" (debug builds only; docs/screens/photo-test.md; 2026-12-28, hen: "i want to be able to take instant hdr
 * images as galaxy camera does"): takes the same scene in every way the back camera gives an app a photo, times each, and
 * puts them in the gallery to compare with the phone's own camera. Nothing is sent.
 */
class PhotoTestActivity : Activity() {
    /** One way to take a photo. [quality]: how little a JPEG is compressed, to 100. [extension]: the maker's own processing (Android's camera extensions), null: the camera itself. */
    private class Way(val name: String, val format: Int, val size: Size, val extension: Int? = null, val sceneHdr: Boolean = false, val quality: Int = 95)

    /** A photo asked for and not here yet. [began]: when its light was taken, on the clock of [pressed]. */
    private class Shot(val way: Way, val pressed: Long, val turn: Int, var began: Long = 0, var iso: Int = 0, var light: Long = 0)

    private val thread = HandlerThread("photo test").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }
    private val files = Executors.newSingleThreadExecutor()

    private lateinit var picture: TextureView
    private lateinit var told: TextView
    private lateinit var wayButtons: LinearLayout
    private lateinit var turning: OrientationEventListener
    @Volatile private var held = 0

    // All of these belong to the camera's thread.
    private var ways = emptyList<Way>()
    private var id = ""
    private var traits: CameraCharacteristics? = null
    private var extensions: CameraExtensionCharacteristics? = null
    private var device: CameraDevice? = null
    private var plain: CameraCaptureSession? = null
    private var extended: CameraExtensionSession? = null
    private var reader: ImageReader? = null
    private var preview: Surface? = null
    private var way: Way? = null
    private var ready = false
    private var setup = 0
    private val shots = ArrayDeque<Shot>()

    /** The ways still to take, in "Every way". */
    private var rest = emptyList<Way>()
    private var running = false

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val gap = (8 * resources.displayMetrics.density).toInt()
        picture = TextureView(this)
        told = TextView(this).apply { setTextColor(Color.WHITE); textSize = 13f; setPadding(gap, gap, gap, gap); setTextIsSelectable(true) }
        wayButtons = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val frame = object : FrameLayout(this) {
            // The sensor's own 4:3, upright.
            override fun onMeasure(w: Int, h: Int) {
                val wide = MeasureSpec.getSize(w) * 3 / 4
                super.onMeasure(MeasureSpec.makeMeasureSpec(wide, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(wide * 4 / 3, MeasureSpec.EXACTLY))
            }
        }.apply { addView(picture) }
        val shutter = LinearLayout(this).apply {
            addView(button("Take a photo") { handler.post { take() } }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(button("Every way") { handler.post { every() } }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val below = ScrollView(this).apply {
            addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; addView(wayButtons); addView(told) })
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            addView(frame, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
            addView(shutter)
            addView(below, LinearLayout.LayoutParams(-1, 0, 1f))
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        })
        turning = object : OrientationEventListener(this) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees != ORIENTATION_UNKNOWN) held = (degrees + 45) / 90 * 90 % 360
            }
        }
        picture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, w: Int, h: Int) = begin()
            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, w: Int, h: Int) = Unit
            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture) = true
            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
    }

    private fun button(words: String, press: () -> Unit) = Button(this).apply { text = words; isAllCaps = false; setOnClickListener { press() } }

    override fun onResume() {
        super.onResume()
        turning.enable()
        begin()
    }

    override fun onPause() {
        turning.disable()
        handler.post(::end)
        super.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        files.shutdown()
        thread.quitSafely()
    }

    private fun say(words: String) {
        Log.i(TAG, words)
        runOnUiThread { told.text = "$words\n${told.text}" }
    }

    /** Opens the camera, once Talk may use it and there is a place for its picture. */
    @SuppressLint("MissingPermission")
    private fun begin() {
        if (!picture.isAvailable || checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        handler.post {
            if (device != null || isFinishing) return@post
            try {
                val cameras = getSystemService(CameraManager::class.java)
                if (ways.isEmpty()) learn(cameras)
                cameras.openCamera(id, executor, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        device = camera
                        (way ?: ways.firstOrNull())?.let(::use)
                    }

                    override fun onDisconnected(camera: CameraDevice) = end(camera)

                    override fun onError(camera: CameraDevice, error: Int) {
                        say("The camera stopped (error $error)")
                        end(camera)
                    }
                })
            } catch (e: Exception) {
                say("The camera can't be opened: $e")
            }
        }
    }

    private fun end() = end(device)

    private fun end(camera: CameraDevice?) {
        setup++
        ready = false
        running = false
        rest = emptyList()
        shots.clear()
        runCatching { extended?.close() }
        extended = null
        plain = null
        runCatching { camera?.close() }
        if (camera === device) device = null
        reader?.close()
        reader = null
        preview?.release()
        preview = null
    }

    /** What the back camera gives an app, said on the screen and in the log, and the ways made of it. */
    private fun learn(cameras: CameraManager) {
        id = cameras.cameraIdList.first { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraMetadata.LENS_FACING_BACK }
        val t = cameras.getCameraCharacteristics(id)
        traits = t
        val e = cameras.getCameraExtensionCharacteristics(id)
        extensions = e
        val map = checkNotNull(t.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP))
        fun largest(sizes: Array<Size>?) = sizes?.filter { abs(it.width * 3 - it.height * 4) <= 16 }?.maxByOrNull { it.width * it.height }
        val found = mutableListOf<Way>()
        largest(map.getOutputSizes(ImageFormat.JPEG_R))?.let {
            found += Way("Ultra HDR", ImageFormat.JPEG_R, it)
            found += Way("Ultra HDR, quality 100", ImageFormat.JPEG_R, it, quality = 100)
            if (t.get(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES)?.contains(CameraMetadata.CONTROL_SCENE_MODE_HDR) == true) {
                found += Way("Ultra HDR, HDR scene", ImageFormat.JPEG_R, it, sceneHdr = true)
                found += Way("Ultra HDR, HDR scene, quality 100", ImageFormat.JPEG_R, it, sceneHdr = true, quality = 100)
            }
        }
        val names = mapOf(
            CameraExtensionCharacteristics.EXTENSION_HDR to "Samsung HDR", CameraExtensionCharacteristics.EXTENSION_AUTOMATIC to "Samsung Auto",
            CameraExtensionCharacteristics.EXTENSION_NIGHT to "Samsung Night",
        )
        val offered = e.supportedExtensions
        say("Extensions: " + if (offered.isEmpty()) "none" else offered.joinToString { names[it] ?: "number $it" })
        for ((extension, name) in names) if (extension in offered) {
            // Ultra HDR where the extension makes it, else an ordinary JPEG.
            for (format in listOf(ImageFormat.JPEG_R, ImageFormat.JPEG)) {
                val sizes = runCatching { e.getExtensionSupportedSizes(extension, format) }.getOrDefault(emptyList())
                val size = largest(sizes.toTypedArray()) ?: continue
                val wait = runCatching { e.getEstimatedCaptureLatencyRangeMillis(extension, size, format) }.getOrNull()
                say("$name: ${size.width}x${size.height} ${if (format == ImageFormat.JPEG_R) "Ultra HDR" else "JPEG"}, says it takes ${wait ?: "(nothing)"} ms")
                found += Way(name, format, size, extension)
                break
            }
        }
        largest(map.getOutputSizes(ImageFormat.YUV_420_888))?.let { found += Way("HEIC as Film live", ImageFormat.YUV_420_888, it) }
        ways = found
        runOnUiThread {
            wayButtons.removeAllViews()
            for (one in found) wayButtons.addView(button(one.name) { handler.post { if (!running) use(one) } })
        }
    }

    /** Sets the camera up for [next]; the old session is closed first, since an extension's can't take over from another. */
    private fun use(next: Way) {
        val camera = device ?: return
        val mine = ++setup
        ready = false
        shots.clear()
        way = next
        val old = extended
        extended = null
        runCatching { plain?.close() }
        plain = null
        runCatching { old?.close() }
        // Android has no word for a plain session's end that always comes, so both are given the same moment.
        handler.postDelayed({
            if (mine == setup && device === camera) {
                try {
                    configure(camera, next, mine)
                } catch (e: Exception) {
                    failed(next, mine, e.toString())
                }
            }
        }, CLOSING_MS)
    }

    private fun failed(next: Way, mine: Int, why: String) {
        if (mine != setup) return
        say("${next.name}: can't be set up ($why)")
        following()
    }

    private fun configure(camera: CameraDevice, next: Way, mine: Int) {
        reader?.close()
        preview?.release()
        val t = checkNotNull(traits)
        val offered = if (next.extension != null) {
            checkNotNull(extensions).getExtensionSupportedSizes(next.extension, SurfaceTexture::class.java)
        } else {
            checkNotNull(t.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)).getOutputSizes(SurfaceTexture::class.java).toList()
        }
        val square = offered.filter { it.width <= 1920 && it.height <= 1440 }.ifEmpty { offered }
        val size = square.minWith(compareBy({ abs(it.width * 3 - it.height * 4) > 16 }, { -it.width * it.height }))
        val texture = checkNotNull(picture.surfaceTexture)
        texture.setDefaultBufferSize(size.width, size.height)
        val shown = Surface(texture).also { preview = it }
        val taken = ImageReader.newInstance(next.size.width, next.size.height, next.format, 3).also { reader = it }
        taken.setOnImageAvailableListener({ r -> r.acquireNextImage()?.use(::arrived) }, handler)

        fun settle() {
            // The light and the focus get the same time to settle in every way.
            handler.postDelayed({
                if (mine == setup) {
                    ready = true
                    say("${next.name}: ready")
                    if (running) take()
                }
            }, SETTLING_MS)
        }

        if (next.extension != null) {
            camera.createExtensionSession(ExtensionSessionConfiguration(next.extension, listOf(OutputConfiguration(shown), OutputConfiguration(taken.surface)), executor, object : CameraExtensionSession.StateCallback() {
                override fun onConfigured(session: CameraExtensionSession) {
                    if (mine != setup) return session.close()
                    extended = session
                    try {
                        session.setRepeatingRequest(request(camera, next, shown, CameraDevice.TEMPLATE_PREVIEW).build(), executor, object : CameraExtensionSession.ExtensionCaptureCallback() {})
                        settle()
                    } catch (e: Exception) {
                        failed(next, mine, e.toString())
                    }
                }

                override fun onConfigureFailed(session: CameraExtensionSession) = failed(next, mine, "refused")
            }))
            return
        }
        // Whether a photo with a gain map is asked for as an ordinary or an HLG output differs between cameras.
        val profiles = if (next.format == ImageFormat.JPEG_R) listOf(DynamicRangeProfiles.STANDARD, DynamicRangeProfiles.HLG10) else listOf(DynamicRangeProfiles.STANDARD)

        fun attempt(n: Int) {
            val still = OutputConfiguration(taken.surface).apply { dynamicRangeProfile = profiles[n] }
            fun refused(why: String) = if (n + 1 < profiles.size) attempt(n + 1) else failed(next, mine, why)
            try {
                camera.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(shown), still), executor, object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (mine != setup) return session.close()
                        plain = session
                        try {
                            session.setRepeatingRequest(request(camera, next, shown, CameraDevice.TEMPLATE_PREVIEW).build(), null, handler)
                            settle()
                        } catch (e: Exception) {
                            failed(next, mine, e.toString())
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        if (mine == setup) refused("refused")
                    }
                }))
            } catch (e: Exception) {
                refused(e.toString())
            }
        }
        attempt(0)
    }

    private fun request(camera: CameraDevice, way: Way, to: Surface, template: Int) = camera.createCaptureRequest(template).apply {
        addTarget(to)
        set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        if (way.sceneHdr) {
            set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_USE_SCENE_MODE)
            set(CaptureRequest.CONTROL_SCENE_MODE, CameraMetadata.CONTROL_SCENE_MODE_HDR)
        }
    }

    /** Takes one in the way that is set up; pressed again before the last is here, they queue in the camera, as a series would. */
    private fun take() {
        val camera = device ?: return
        val now = way ?: return
        val to = reader?.surface ?: return
        if (!ready) return say("Not ready yet")
        if (shots.size >= 3) return say("Still busy with the last three")
        val shot = Shot(now, SystemClock.elapsedRealtimeNanos(), FilmTurn.photo(traits?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90, held, false))
        val asked = request(camera, now, to, CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
            set(CaptureRequest.JPEG_ORIENTATION, shot.turn)
            set(CaptureRequest.JPEG_QUALITY, now.quality.toByte())
            // From the pictures the camera already has, where it does that.
            if (now.extension == null) set(CaptureRequest.CONTROL_ENABLE_ZSL, true)
        }.build()
        shots += shot
        val mine = setup
        handler.postDelayed({ if (mine == setup && shots.remove(shot)) lost(shot, "nothing came in ${LONGEST_MS / 1000} seconds") }, LONGEST_MS)
        try {
            extended?.capture(asked, executor, object : CameraExtensionSession.ExtensionCaptureCallback() {
                override fun onCaptureStarted(session: CameraExtensionSession, request: CaptureRequest, timestamp: Long) {
                    shot.began = timestamp
                }

                override fun onCaptureFailed(session: CameraExtensionSession, request: CaptureRequest) {
                    if (shots.remove(shot)) lost(shot, "the camera failed")
                }
            }) ?: plain?.capture(asked, object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureStarted(session: CameraCaptureSession, request: CaptureRequest, timestamp: Long, frame: Long) {
                    shot.began = timestamp
                }

                override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                    shot.iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: 0
                    shot.light = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0
                }

                override fun onCaptureFailed(session: CameraCaptureSession, request: CaptureRequest, failure: CaptureFailure) {
                    if (shots.remove(shot)) lost(shot, "the camera failed (${failure.reason})")
                }
            }, handler)
        } catch (e: Exception) {
            if (shots.remove(shot)) lost(shot, e.toString())
        }
    }

    private fun lost(shot: Shot, why: String) {
        say("${shot.way.name}: no photo, $why")
        following()
    }

    private fun arrived(image: Image) {
        val shot = shots.removeFirstOrNull() ?: return
        val here = SystemClock.elapsedRealtimeNanos()
        // Copied out at once, so the camera has its room back.
        val heic = if (image.format == ImageFormat.YUV_420_888) HeicPhoto(image) else null
        val bytes = if (heic == null) image.planes[0].buffer.let { b -> ByteArray(b.remaining()).also(b::get) } else null
        files.execute {
            save(shot, here, heic, bytes)
            handler.post(::following)
        }
    }

    private fun save(shot: Shot, here: Long, heic: HeicPhoto?, bytes: ByteArray?) {
        val r = contentResolver
        val now = ZonedDateTime.now()
        val uri = r.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, SimpleDateFormat("HH.mm.ss.SSS", Locale.US).format(Date()) + " ${shot.way.name}" + if (heic != null) ".heic" else ".jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, if (heic != null) "image/heic" else "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Talk photo test")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        })
        try {
            checkNotNull(uri) { "no place in the gallery" }
            val size = checkNotNull(r.openFileDescriptor(uri, "rw")) { "the file can't be opened" }.use {
                if (bytes != null) FileOutputStream(it.fileDescriptor).write(bytes) else heic?.write(it.fileDescriptor, shot.turn, exif(shot, now))
                it.statSize
            }
            val saved = SystemClock.elapsedRealtimeNanos()
            r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            // Whether it really is an HDR photo: only one with a gain map glows on the screen.
            var wide = 0
            val glows = ImageDecoder.decodeBitmap(ImageDecoder.createSource(r, uri)) { decoder, info, _ -> wide = info.size.width; decoder.setTargetSampleSize(8) }.hasGainmap()
            val same = traits?.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE) == CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME
            say(
                "${shot.way.name}: ${if (glows) "HDR" else "not HDR"}, $wide wide, ${size / 1000} KB" + (bytes?.let(::jpegQuality)?.let { ", compressed at quality $it" } ?: "") + ". " +
                    (if (same && shot.began > 0) "Light taken ${(shot.began - shot.pressed) / 1_000_000} ms after the press, photo" else "Photo") +
                    " here after ${(here - shot.pressed) / 1_000_000} ms, saved after ${(saved - shot.pressed) / 1_000_000} ms" +
                    if (shot.iso > 0) ". ISO ${shot.iso}, ${shot.light / 1000} µs" else "",
            )
        } catch (e: Exception) {
            uri?.let { r.delete(it, null, null) }
            say("${shot.way.name}: not saved, $e")
        }
    }

    /**
     * The quality a JPEG was really compressed at, by its first (brightness) table against the standard's own; null: can't
     * be told. The S25's Ultra HDR photos came as large at 95 as at 100, as if the asked quality were ignored.
     */
    private fun jpegQuality(file: ByteArray): Int? {
        fun at(i: Int) = file[i].toInt() and 0xff
        var i = 2
        while (i + 4 < file.size && at(i) == 0xff) {
            val length = at(i + 2) * 256 + at(i + 3)
            if (at(i + 1) == 0xda) return null
            if (at(i + 1) == 0xdb) {
                val wide = at(i + 4) shr 4 != 0
                val from = i + 5
                if (from + (if (wide) 128 else 64) > file.size) return null
                val sum = (0 until 64).sumOf { if (wide) at(from + it * 2) * 256 + at(from + it * 2 + 1) else at(from + it) }
                if (sum <= 64) return 100
                val scale = sum * 100.0 / STANDARD_SUM
                return (if (scale <= 100) (200 - scale) / 2 else 5_000 / scale).roundToInt()
            }
            i += 2 + length
        }
        return null
    }

    private fun exif(shot: Shot, now: ZonedDateTime) = PhotoExif(
        Build.MANUFACTURER, Build.MODEL, now.format(DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.US)), now.format(DateTimeFormatter.ofPattern("xxx", Locale.US)),
        shot.iso, shot.light, null, null, null, null, shot.turn,
    ).bytes()

    /** Takes one photo in each way, one after the other. */
    private fun every() {
        if (running || device == null || ways.isEmpty()) return
        running = true
        rest = ways
        say("Hold still: ${ways.size} photos")
        following()
    }

    private fun following() {
        if (!running) return
        val next = rest.firstOrNull()
        if (next == null) {
            running = false
            say("Done. They are in the gallery, Talk photo test")
            return
        }
        rest = rest.drop(1)
        use(next)
    }

    private companion object {
        const val TAG = "PhotoTest"
        const val CLOSING_MS = 400L
        const val SETTLING_MS = 1_500L
        const val LONGEST_MS = 12_000L

        /** The 64 numbers of the JPEG standard's brightness table (Annex K), which is quality 50, added up. */
        const val STANDARD_SUM = 3688
    }
}
