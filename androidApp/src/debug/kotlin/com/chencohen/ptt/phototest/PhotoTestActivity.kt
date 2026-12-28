package com.chencohen.ptt.phototest

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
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
import android.net.Uri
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
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.chencohen.ptt.film.FilmTurn
import com.chencohen.ptt.film.JpegQuality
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

/**
 * "Talk photo test" (debug builds only; docs/screens/photo-test.md; 2026-12-28, hen: "i want to be able to take instant hdr
 * images as galaxy camera does"): takes the same scene in every way the back camera gives an app a photo, times each, and
 * puts them in the gallery to compare with the phone's own camera. Nothing is sent.
 */
class PhotoTestActivity : Activity() {
    /**
     * One way to take a photo. [cleaning] and [edges]: the noise cleaning and sharpening asked for, null: as the camera
     * likes. [extension]: the maker's own processing (Android's camera extensions), null: the camera itself.
     */
    private class Way(val name: String, val format: Int, val size: Size, val extension: Int? = null, val sceneHdr: Boolean = false, val cleaning: Int? = null, val edges: Int? = null)

    /** A photo asked for and not here yet. [began]: when its light was taken, on the clock of [pressed]. */
    private class Shot(val way: Way, val pressed: Long, val turn: Int, var began: Long = 0, var iso: Int = 0, var light: Long = 0, var done: String = "")

    private val thread = HandlerThread("photo test").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }
    private val files = Executors.newSingleThreadExecutor()

    private lateinit var picture: TextureView
    private lateinit var told: TextView
    private lateinit var screen: FrameLayout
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

    /** The ways Compare takes, from the strongest cleaning to none; whether it waits for the camera to be ready; its photos, as they come. */
    private var cleanings = emptyList<Way>()
    private var pairWaits = false
    private var comparing = false
    private val compared = mutableListOf<Uri>()

    /** What Compare takes this time: [cleanings], or the first twice, to see how alike two photos of one kind are. */
    private var asking = emptyList<Way>()

    /** The photos last compared, to look at again; the screen's thread. */
    private var last = emptyList<Pair<String, Uri>>()
    private var looking: View? = null
    private val back = OnBackInvokedCallback { close() }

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
            addView(button("Compare") { handler.post { compare() } }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val below = ScrollView(this).apply {
            addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; addView(button("Compare: strong cleaning twice") { handler.post { compare(twice = true) } }); addView(button("Look at the last ones again") { look() }); addView(wayButtons); addView(told) })
        }
        screen = FrameLayout(this)
        setContentView(screen)
        screen.addView(LinearLayout(this).apply {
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
        pairWaits = false
        comparing = false
        compared.clear()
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
            if (t.get(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES)?.contains(CameraMetadata.CONTROL_SCENE_MODE_HDR) == true) {
                found += Way("Ultra HDR, HDR scene", ImageFormat.JPEG_R, it, sceneHdr = true)
                val cleaners = t.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)?.toList().orEmpty()
                val sharpenings = t.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)?.toList().orEmpty()
                for ((name, cleaning, edges) in listOf(
                    Triple("strong cleaning, not sharpened", CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY, CameraMetadata.EDGE_MODE_OFF),
                    Triple("strong cleaning, sharpened", CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY, CameraMetadata.EDGE_MODE_HIGH_QUALITY),
                    Triple("fast cleaning, not sharpened", CameraMetadata.NOISE_REDUCTION_MODE_FAST, CameraMetadata.EDGE_MODE_OFF),
                    Triple("light cleaning, not sharpened", CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL, CameraMetadata.EDGE_MODE_OFF),
                    Triple("no cleaning, not sharpened", CameraMetadata.NOISE_REDUCTION_MODE_OFF, CameraMetadata.EDGE_MODE_OFF),
                )) if (cleaning in cleaners && edges in sharpenings) found += Way("HDR scene, $name", ImageFormat.JPEG_R, it, sceneHdr = true, cleaning = cleaning, edges = edges)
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
        cleanings = found.filter { it.cleaning != null && it.edges == CameraMetadata.EDGE_MODE_OFF }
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
        pairWaits = false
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
                    if (running) take() else if (pairWaits) shootPair()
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
    private fun take(now: Way? = way) {
        val camera = device ?: return
        now ?: return
        val to = reader?.surface ?: return
        if (!ready) return say("Not ready yet")
        if (shots.size >= 3) return say("Still busy with the last three")
        val shot = Shot(now, SystemClock.elapsedRealtimeNanos(), FilmTurn.photo(traits?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90, held, false))
        val asked = request(camera, now, to, CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
            set(CaptureRequest.JPEG_ORIENTATION, shot.turn)
            set(CaptureRequest.JPEG_QUALITY, 100.toByte())
            now.cleaning?.let { set(CaptureRequest.NOISE_REDUCTION_MODE, it) }
            now.edges?.let { set(CaptureRequest.EDGE_MODE, it) }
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
                    shot.done = "cleaning ${result.get(CaptureResult.NOISE_REDUCTION_MODE)}, edges ${result.get(CaptureResult.EDGE_MODE)}"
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
        comparing = false
        following()
    }

    private fun arrived(image: Image) {
        val shot = shots.removeFirstOrNull() ?: return
        val here = SystemClock.elapsedRealtimeNanos()
        // Copied out at once, so the camera has its room back.
        val heic = if (image.format == ImageFormat.YUV_420_888) HeicPhoto(image) else null
        val bytes = if (heic == null) image.planes[0].buffer.let { b -> ByteArray(b.remaining()).also(b::get) } else null
        files.execute {
            val uri = save(shot, here, heic, bytes)
            handler.post {
                if (uri != null) came(uri) else comparing = false
                following()
            }
        }
    }

    private fun save(shot: Shot, here: Long, heic: HeicPhoto?, bytes: ByteArray?): Uri? {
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
            val small = ImageDecoder.decodeBitmap(ImageDecoder.createSource(r, uri)) { decoder, info, _ ->
                wide = info.size.width
                decoder.setTargetSampleSize(8)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            val glows = small.hasGainmap()
            val same = traits?.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE) == CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME
            say(
                "${shot.way.name}: ${if (glows) "HDR" else "not HDR"}, $wide wide, ${size / 1000} KB" + (bytes?.let(JpegQuality::of)?.let { ", compressed at quality $it" } ?: "") + ". " +
                    (if (same && shot.began > 0) "Light taken ${(shot.began - shot.pressed) / 1_000_000} ms after the press, photo" else "Photo") +
                    " here after ${(here - shot.pressed) / 1_000_000} ms, saved after ${(saved - shot.pressed) / 1_000_000} ms" +
                    (if (shot.iso > 0) ". ISO ${shot.iso}, ${shot.light / 1000} µs, ${shot.done}" else "") + ". " + runCatching { brightness(small) }.getOrElse { "Brightness unknown: $it" },
            )
            return uri
        } catch (e: Exception) {
            uri?.let { r.delete(it, null, null) }
            say("${shot.way.name}: not saved, $e")
            return null
        }
    }

    /** How bright a photo is in numbers, to see whether two were made alike: as a plain JPEG, and what its gain map adds on an HDR screen. */
    private fun brightness(photo: Bitmap): String {
        fun pixels(of: Bitmap) = of.copy(Bitmap.Config.ARGB_8888, false).let { b -> IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) } }
        val all = pixels(photo)
        val light = all.sumOf { (Color.red(it) * 0.2126 + Color.green(it) * 0.7152 + Color.blue(it) * 0.0722) } / all.size / 255
        val blown = all.count { minOf(Color.red(it), Color.green(it), Color.blue(it)) >= 250 } * 100.0 / all.size
        val map = photo.gainmap ?: return "Light %.0f%%, blown %.1f%%, no gain map".format(Locale.US, light * 100, blown)
        // Some gain maps keep their numbers in the alpha channel alone.
        val gains = map.gainmapContents.let { if (it.config == Bitmap.Config.ALPHA_8) pixels(it).map(Color::alpha) else pixels(it).map(Color::green) }
        return "Light %.0f%%, blown %.1f%%, glows up to %.1f times, its map %.0f%% on average, whole from %.1f".format(
            Locale.US, light * 100, blown, map.ratioMax.max(), gains.average() / 255 * 100, map.displayRatioForFullHdr,
        )
    }

    private fun exif(shot: Shot, now: ZonedDateTime) = PhotoExif(
        Build.MANUFACTURER, Build.MODEL, now.format(DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.US)), now.format(DateTimeFormatter.ofPattern("xxx", Locale.US)),
        shot.iso, shot.light, null, null, null, null, shot.turn,
    ).bytes()

    /**
     * Takes each of [cleanings] in one press, or the first [twice], the camera set up once; then shows them in one place.
     * Each waits until the one before is saved and [BETWEEN_MS] more: two taken at once, one of them often came out too bright on
     * the S25 (2026-12-28), as if its HDR were left out.
     */
    private fun compare(twice: Boolean = false) {
        if (running || pairWaits || comparing || shots.isNotEmpty() || device == null) return
        if (cleanings.size < 2) return say("This camera can't be asked for them")
        asking = if (twice) listOf(cleanings[0], cleanings[0]) else cleanings
        say("Hold still: ${asking.size} photos")
        if (way in cleanings && ready) return shootPair()
        pairWaits = true
        use(cleanings[0])
    }

    private fun shootPair() {
        pairWaits = false
        compared.clear()
        comparing = true
        take(asking[0])
    }

    private fun came(uri: Uri) {
        if (!comparing) return
        compared += uri
        if (compared.size < asking.size) {
            val mine = setup
            handler.postDelayed({ if (mine == setup && comparing) take(asking[compared.size]) }, BETWEEN_MS)
            return
        }
        comparing = false
        val two = asking.mapIndexed { n, one -> one.name.substringAfter(", ") to compared[n] }
        runOnUiThread {
            last = two
            look()
        }
    }

    /** The photos last compared, over everything: pinch, move, tap to switch. */
    private fun look() {
        val two = last
        if (two.isEmpty()) return say("Press Compare first")
        close()
        files.execute {
            // Whole, each pixel of it: what is compared is the finest detail.
            val photos = try {
                two.map { (_, uri) -> ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) }
            } catch (e: Exception) {
                say("They can't be opened: $e")
                return@execute
            }
            runOnUiThread { if (!isFinishing && !isDestroyed) show(two.map { it.first }, photos) }
        }
    }

    private fun show(names: List<String>, photos: List<Bitmap>) {
        close()
        val gap = (12 * resources.displayMetrics.density).toInt()
        val name = TextView(this).apply { setTextColor(Color.WHITE); textSize = 16f; gravity = Gravity.CENTER; setPadding(gap, gap, gap, gap) }
        val view = CompareView(this, photos) { shown, percent -> name.text = "${shown + 1} of ${photos.size}: ${names[shown]} · $percent%" }
        val over = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            isClickable = true
            addView(name, LinearLayout.LayoutParams(-1, -2))
            addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(LinearLayout(context).apply {
                addView(button("Switch") { view.performClick() }, LinearLayout.LayoutParams(0, -2, 2f))
                // Without the glow both are plain JPEGs: what is left of a difference is in the picture itself.
                addView(button("HDR on/off") {
                    window.colorMode = if (window.colorMode == ActivityInfo.COLOR_MODE_HDR) ActivityInfo.COLOR_MODE_DEFAULT else ActivityInfo.COLOR_MODE_HDR
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(button("Close") { close() }, LinearLayout.LayoutParams(0, -2, 1f))
            })
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        looking = over
        screen.addView(over, FrameLayout.LayoutParams(-1, -1))
        over.requestApplyInsets()
        // As the gallery shows them: both glow alike.
        window.colorMode = ActivityInfo.COLOR_MODE_HDR
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back)
    }

    private fun close() {
        val over = looking ?: return
        looking = null
        screen.removeView(over)
        window.colorMode = ActivityInfo.COLOR_MODE_DEFAULT
        onBackInvokedDispatcher.unregisterOnBackInvokedCallback(back)
    }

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
        const val BETWEEN_MS = 1_500L
    }
}
