package com.chencohen.ptt.face

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import com.google.android.gms.tflite.java.TfLite
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.tensorflow.lite.InterpreterApi
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The style the face is drawn in: one small LiteRT model, downloaded the first time it is needed (docs/design.md,
 * "Pictures"). DCT-Net (menyifang/DCT-Net, Apache-2.0), Soft (3d); BGR 0–255 in, BGR 0–255 out, made by
 * tools/face/convert.py from the authors' frozen graphs. Only this one since 2026-12-06 (hen: "use only the first
 * style, remove the other styles"); Painted, Hand-drawn and Ink are gone, and their downloaded models are deleted.
 */
enum class FaceStyle(val file: String, val bytes: Long, val sha256: String) {
    SOFT("face_soft.tflite", 3_250_464, "79c982b8c256d5232b74da2e7271b1226e729a62fca4b1bcbff96da790442576"),
}

/** Where a style's model is: [done] of [total] bytes here, ready, or failed (no network: try again). */
data class ModelProgress(val done: Long = 0, val total: Long = 0, val ready: Boolean = false, val failed: Boolean = false)

/**
 * Makes a person's picture on the phone only (2026-11-24, hen): their face found in a photo (ML Kit), head cut out on a clear background (MediaPipe selfie segmenter, Apache-2.0, bundled), drawn in a [FaceStyle],
 * kept at the size drawn (512 px portrait) as lossless WebP, with a 256 px small copy for older apps. The photo is never kept or sent.
 */
object FaceMaker {
    /** The styles' models are published here (a release of the app's repository). */
    const val MODELS_URL = "https://github.com/chencohensolutions/push-to-talk-kmp/releases/download/face-models-1/"
    private const val SEGMENTER = "selfie_segmenter.tflite"
    private const val SIZE = 384
    private const val OUT = 256

    private val progress = FaceStyle.entries.associateWith { MutableStateFlow(ModelProgress()) }
    private val downloads = Mutex()
    private val interpreters = HashMap<String, InterpreterApi>()
    @Volatile private var ready = false

    fun progressOf(style: FaceStyle): StateFlow<ModelProgress> = progress.getValue(style)

    private fun dir(context: Context) = File(context.filesDir, "face-models").apply { mkdirs() }

    /** Marks the models already here (or in this build's assets) as ready. */
    fun refresh(context: Context) {
        // The models of the styles taken out (2026-12-06) go: up to 15 MB nobody uses any more.
        val kept = FaceStyle.entries.map { it.file }.toSet() + TURNER.map { it.file }
        dir(context).listFiles()?.filter { f -> f.name.removeSuffix(".part") !in kept }?.forEach { it.delete() }
        for (style in FaceStyle.entries) {
            if (File(dir(context), style.file).length() == style.bytes || inAssets(context, style.file)) {
                progress.getValue(style).value = ModelProgress(style.bytes, style.bytes, ready = true)
            }
        }
    }

    private fun inAssets(context: Context, file: String) = runCatching { context.assets.open("face-models/$file").close(); true }.getOrDefault(false)

    /** Gets [style]'s model if it isn't here yet (one download at a time, in the order asked); true when ready. */
    suspend fun download(context: Context, style: FaceStyle): Boolean = withContext(Dispatchers.IO) {
        refresh(context)
        val state = progress.getValue(style)
        if (state.value.ready) return@withContext true
        downloads.withLock {
            if (state.value.ready) return@withLock true
            val target = File(dir(context), style.file)
            val part = File(dir(context), style.file + ".part")
            try {
                state.value = ModelProgress(0, style.bytes)
                val connection = URL(MODELS_URL + style.file).openConnection() as HttpURLConnection
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                connection.instanceFollowRedirects = true
                connection.inputStream.use { input ->
                    part.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            done += n
                            state.value = ModelProgress(done, style.bytes)
                        }
                    }
                }
                if (part.length() != style.bytes) error("got ${part.length()} bytes of ${style.bytes}")
                // The model is only used when it is exactly the one this app was built with.
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                part.inputStream().use { input -> val buffer = ByteArray(64 * 1024); while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) } }
                val sum = digest.digest().joinToString("") { "%02x".format(it) }
                if (sum != style.sha256) error("${style.file}: SHA-256 $sum, expected ${style.sha256}")
                part.renameTo(target)
                state.value = ModelProgress(style.bytes, style.bytes, ready = true)
                true
            } catch (e: Exception) {
                Log.w("FaceMaker", "${style.file} didn't download", e)
                part.delete()
                state.value = ModelProgress(failed = true)
                false
            }
        }
    }

    /** One file of the face-turning model (FaceTurn), from the release face-models-2. */
    private class TurnerFile(val file: String, val bytes: Long, val sha256: String)

    private const val TURNER_URL = "https://github.com/chencohensolutions/push-to-talk-kmp/releases/download/face-models-2/"
    private const val TURNER_MODEL = "tddfa_mb1_fp16.tflite"
    private val TURNER = listOf(
        TurnerFile(TURNER_MODEL, 6_587_808, "37244f9e355d74063e6b4c5aed04d25bdf8c0bbdfe82fddbefce06cc92855579"),
        TurnerFile("tddfa_param_mean.bin", 248, "a72b5d7a120070c2cc1e56bf56909f8f91280e084891f5fdba247bed52218f2f"),
        TurnerFile("tddfa_param_std.bin", 248, "08820bf29aa7c0c52b3e3ab15d7f89e89b1e09ba2fa5057373f36e7c3618870c"),
        TurnerFile("tddfa_u_base.bin", 816, "080208f4817be778b7192c45f5db35adac29ab7b48df491f77ada42dc9735f95"),
        TurnerFile("tddfa_w_exp_base.bin", 8_160, "ac002869a276763b1ae295395a55a7f72c3bf77a0622bb9eee2f0dc54e9ce875"),
        TurnerFile("tddfa_w_shp_base.bin", 32_640, "985d8bef50c501926c4ab49b67ec18161c02d2c76238673cb77ab825cd1b8a4c"),
    )
    @Volatile private var turnerBases: FaceTurn.Bases? = null

    /**
     * Gets the face-turning model if it isn't here yet (2026-12-08, hen: "both models should be downloaded on first
     * use"), quietly: without it a face is drawn as the photo has it. True when ready.
     */
    suspend fun downloadTurner(context: Context): Boolean = withContext(Dispatchers.IO) {
        downloads.withLock {
            TURNER.all { f ->
                val target = File(dir(context), f.file)
                if (target.length() == f.bytes || inAssets(context, f.file)) return@all true
                val part = File(dir(context), f.file + ".part")
                try {
                    val connection = URL(TURNER_URL + f.file).openConnection() as HttpURLConnection
                    connection.connectTimeout = 15_000
                    connection.readTimeout = 30_000
                    connection.instanceFollowRedirects = true
                    connection.inputStream.use { input -> part.outputStream().use { input.copyTo(it, 64 * 1024) } }
                    if (part.length() != f.bytes) error("got ${part.length()} bytes of ${f.bytes}")
                    val sum = java.security.MessageDigest.getInstance("SHA-256").digest(part.readBytes()).joinToString("") { "%02x".format(it) }
                    if (sum != f.sha256) error("${f.file}: SHA-256 $sum, expected ${f.sha256}")
                    part.renameTo(target)
                } catch (e: Exception) {
                    Log.w("FaceMaker", "${f.file} didn't download", e)
                    part.delete()
                    false
                }
            }
        }
    }

    private fun turnerFile(context: Context, file: String): ByteArray =
        if (inAssets(context, file)) context.assets.open("face-models/$file").use { it.readBytes() } else File(dir(context), file).readBytes()

    private fun floats(bytes: ByteArray): FloatArray =
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().let { b -> FloatArray(b.remaining()).also { b.get(it) } }

    /**
     * [crop]'s face (its box [roi] in the crop) read by 3DDFA_V2: where it is and where it would be looking straight.
     * Null when the model isn't here or can't run.
     */
    private suspend fun turnOf(context: Context, crop: Bitmap, roi: FloatArray): FaceTurn.Pose? = withContext(Dispatchers.Default) {
        if (!downloadTurner(context)) return@withContext null
        runCatching {
            val bases = turnerBases ?: FaceTurn.Bases(
                floats(turnerFile(context, "tddfa_param_mean.bin")), floats(turnerFile(context, "tddfa_param_std.bin")),
                floats(turnerFile(context, "tddfa_u_base.bin")), floats(turnerFile(context, "tddfa_w_shp_base.bin")),
                floats(turnerFile(context, "tddfa_w_exp_base.bin")),
            ).also { turnerBases = it }
            val interpreter = synchronized(interpreters) {
                interpreters.getOrPut(TURNER_MODEL) {
                    val bytes = turnerFile(context, TURNER_MODEL)
                    val model = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes).also { it.rewind() }
                    // The model card: its fp16 weights don't run on XNNPACK; the plain CPU kernels take them.
                    val options = InterpreterApi.Options().setRuntime(InterpreterApi.Options.TfLiteRuntime.FROM_SYSTEM_ONLY)
                        .setNumThreads(4).setUseXNNPACK(false)
                    InterpreterApi.create(model, options)
                }
            }
            // The square, 120 px, BGR, channels first, (x − 127.5) / 128.
            val n = FaceTurn.INPUT
            val square = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
            Canvas(square).apply {
                drawColor(Color.BLACK)
                val scale = n / (roi[2] - roi[0])
                drawBitmap(crop, Matrix().apply { postTranslate(-roi[0], -roi[1]); postScale(scale, scale) }, Paint(Paint.FILTER_BITMAP_FLAG))
            }
            val px = IntArray(n * n).also { square.getPixels(it, 0, n, 0, 0, n, n) }
            square.recycle()
            val input = ByteBuffer.allocateDirect(3 * n * n * 4).order(ByteOrder.nativeOrder())
            for (shift in intArrayOf(0, 8, 16)) for (p in px) input.putFloat((((p ushr shift) and 0xff) - 127.5f) / 128f)
            input.rewind()
            val output = ByteBuffer.allocateDirect(62 * 4).order(ByteOrder.nativeOrder())
            synchronized(interpreter) { interpreter.run(input, output) }
            output.rewind()
            val out = FloatArray(62) { output.float }
            FaceTurn.pose(out, bases, roi)
        }.onFailure { Log.w("FaceMaker", "couldn't read the face's turn", it) }.getOrNull()
    }

    private suspend fun initialize(context: Context) {
        if (ready) return
        suspendCancellableCoroutine { c ->
            TfLite.initialize(context.applicationContext).addOnCompleteListener { c.resume(Unit) }
        }
        ready = true
    }

    private fun interpreter(context: Context, file: String, bundled: Boolean): InterpreterApi = synchronized(interpreters) {
        interpreters.getOrPut(file) {
            val bytes = when {
                bundled -> context.assets.open(file).use { it.readBytes() }
                inAssets(context, file) -> context.assets.open("face-models/$file").use { it.readBytes() }
                else -> File(dir(context), file).readBytes()
            }
            val model = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes).also { it.rewind() }
            val options = InterpreterApi.Options().setRuntime(InterpreterApi.Options.TfLiteRuntime.FROM_SYSTEM_ONLY).setNumThreads(4)
            InterpreterApi.create(model, options)
        }
    }

    /** A photo made ready: the head, square, [SIZE] px, and the person's outline (0–1 each pixel). */
    class Prepared internal constructor(
        val crop: Bitmap,
        internal val mask: FloatArray,
        internal val landmarks: Landmarks?,
        /** The head is turned too far to look straight well (FaceTurn.MOST_YAW): the screen asks for another photo. */
        val tooTurned: Boolean = false,
        /** The face was turned to look at the camera (FaceTurn): the screen offers to keep it as the photo has it. */
        val turned: Boolean = false,
    ) {
        /** The passport portrait drawn from it ([PortraitDrawn]), once; [portraitTried] when it couldn't be. */
        @Volatile internal var portrait: PortraitDrawn? = null
        @Volatile internal var portraitTried = false
        /** Every portrait drawn for it, oldest first, at most [PAST] (2026-12-15, hen: "be able to choose between previous results"). */
        internal val past = java.util.Collections.synchronizedList(mutableListOf<PortraitDrawn>())
        /** The portrait's crop ([WIDE] px, more room around the head) and its head's outline; null: the portrait isn't drawn. */
        internal var wide: Bitmap? = null
        internal var wideMask: FloatArray? = null
        /** The portrait's prompt and things to avoid, as the person wrote them (null: PortraitPrompt.firstFor this user's gender). */
        @Volatile var prompt: String? = null
            internal set
        @Volatile var negative: String = PortraitPrompt.NEGATIVE
            internal set
        /** How far the words pull against the photo, 0..1 (the dial). */
        @Volatile var dial: Float = PortraitSteps.FIRST_DIAL
            internal set
        /** Which noise the next portrait starts from: a new one each Draw again, so the same words give another face. */
        @Volatile var seed: Int = 0
            internal set
    }

    /**
     * [prepared]'s portrait drawn again with [words] (2026-12-14, hen: "yes, add the prompt box"): the next draw, drawSet
     * or drawOne draws it anew.
     */
    suspend fun reword(prepared: Prepared, prompt: String, negative: String, dial: Float = prepared.dial) = portraits.withLock {
        prepared.prompt = PortraitPrompt.tidy(prompt)
        prepared.negative = PortraitPrompt.tidy(negative)
        prepared.dial = dial
        prepared.seed++
        prepared.portrait = null
        prepared.portraitTried = false
    }

    /** The portrait, [PortraitSteps.SIDE]² with its alpha, framed, and its face's points for the expressions. */
    internal class PortraitDrawn(val pixels: IntArray, val landmarks: Landmarks?)

    /**
     * Finds the face in [photo] (upright) and cuts out the head only (2026-11-24, hen: "the face illustration should be
     * only face"): face and hair, centred, nothing below the jaw line; null when there's no face.
     */
    /** This user's own gender (Settings › Profile, Gender), as the app keeps it. */
    fun myGender(context: Context): Int =
        context.getSharedPreferences("ptt_prefs", Context.MODE_PRIVATE).getString("my_gender", null)?.toIntOrNull() ?: 0

    suspend fun prepare(context: Context, photo: Bitmap, face: FoundFace? = null, turn: Boolean = false): Prepared? = withContext(Dispatchers.Default) {
        initialize(context)
        val found = (face ?: findFaces(photo).maxByOrNull { it.box.width() * it.box.height() })?.let { closer(photo, it) } ?: return@withContext null
        val box = found.box
        // The eyes level, at the same place and the same distance apart in every picture (2026-12-07, hen; FaceFrame);
        // the old crop around the face's box when its eyes weren't found.
        val frame = found.eyes?.let { (a, b) -> FaceFrame.fromEyes(a.x, a.y, b.x, b.y, SIZE) }
            ?: FaceFrame.fromBox(box.left.toFloat(), box.top.toFloat(), box.width().toFloat(), box.height().toFloat(), SIZE)
        val crop = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        Canvas(crop).apply {
            drawColor(Color.WHITE)
            val m = Matrix().apply {
                postTranslate(-frame.fromX, -frame.fromY)
                postRotate(frame.turn)
                postScale(frame.scale, frame.scale)
                postTranslate(frame.toX, frame.toY)
            }
            drawBitmap(photo, m, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        // Looking straight (2026-12-07, hen: "use 3ddfa_v2"): the face read in 3D, then the crop warped so it looks at
        // the camera, its eyes where FaceFrame puts them; the face's other points follow the same warp.
        val corners = listOf(box.left to box.top, box.right to box.top, box.left to box.bottom, box.right to box.bottom)
            .map { (x, y) -> frame.map(x.toFloat(), y.toFloat()) }
        // [turn] off (2026-12-08, hen: "add the face turns to front logic togglable"): the face as the photo has it.
        // ML Kit outlines only the most prominent face (2026-12-13: a selfie with people behind had none, so the jaw was
        // a V and every expression the same face): then 3DDFA_V2's 68 points stand in for them, even with turning off.
        val outlined = found.landmarks != null && found.jaw.size >= 5
        val wantTurn = turn
        val pose = if (!wantTurn && outlined) null else turnOf(context, crop, FaceTurn.roi(corners.minOf { it.first }, corners.minOf { it.second }, corners.maxOf { it.first }, corners.maxOf { it.second }))
        val turn = if (!wantTurn) emptyList() else pose?.let { FaceTurn.moves(it, SIZE) }.orEmpty()
        val forward = if (turn.isEmpty()) null else runCatching {
            val px = IntArray(SIZE * SIZE).also { crop.getPixels(it, 0, SIZE, 0, 0, SIZE, SIZE) }
            val warped = FaceMotion.warp(px, SIZE, turn)
            // Outside the photo the warp brings in clear pixels: white, as the crop's own edges.
            for (i in warped.indices) if ((warped[i] ushr 24) < 255) warped[i] = Color.WHITE
            crop.setPixels(warped, 0, SIZE, 0, 0, SIZE, SIZE)
            Tps(turn.map { it.from }, turn.map { it.to })
        }.onFailure { Log.w("FaceMaker", "couldn't turn the face", it) }.getOrNull()
        fun at(x: Float, y: Float): Pair<Float, Float> {
            val (cx, cy) = frame.map(x, y)
            return forward?.map(cx, cy)?.let { it.x to it.y } ?: (cx to cy)
        }
        // The 68 points are the crop's already: only the turn's warp moves them.
        fun inCrop(p: Pt): Pt = forward?.map(p.x, p.y) ?: p
        val points = if (outlined) null else pose?.posed?.map(::inCrop)
        // The jaw line in the crop: below it (the neck, the shoulders) goes.
        val jaw = (points?.let { HeadShape.jawOf(it).map { p -> android.graphics.PointF(p.x, p.y) } } ?: (found.jaw.takeIf { it.size >= 5 } ?: listOf(
            android.graphics.PointF(box.left.toFloat(), box.centerY().toFloat()),
            android.graphics.PointF(box.centerX().toFloat(), box.bottom.toFloat()),
            android.graphics.PointF(box.right.toFloat(), box.centerY().toFloat()),
        )).map { at(it.x, it.y).let { (x, y) -> android.graphics.PointF(x, y) } }).sortedBy { it.x }
        val landmarks = found.landmarks?.map { p: Pair<Float, Float> -> at(p.first, p.second) } ?: points?.let { Landmarks.of(HeadShape.partsOf(it)) }
        // The portrait's own crop: the same face smaller and lower in a bigger square, so tall or curly hair isn't cut at
        // the top (2026-12-14, hen's first portrait on the S25 came out with short flat hair: the 384 px crop ends a
        // little above the eyes' 1.8 eye distances).
        val wide = runCatching { wideCrop(context, photo, frame, turn, jaw) }.onFailure { Log.w("FaceMaker", "no portrait crop", it) }.getOrNull()
        Prepared(crop, headOnly(segment(context, crop), jaw), landmarks, pose?.tooTurned == true, turned = forward != null).also {
            it.wide = wide?.first
            it.wideMask = wide?.second
        }
    }

    /** The portrait's crop: [WIDE] px, the face [WIDE_ZOOM] times the picture's size, the eyes [WIDE_EYE] down. */
    private const val WIDE = 512
    private const val WIDE_ZOOM = 0.62f
    private const val WIDE_EYE = 0.5f

    /**
     * [photo] framed as [frame] does, then made smaller around the eyes into a [WIDE] square, turned by the same [turn],
     * and its head's outline: the segmenter's person cut under the [jaw] (in the small crop's pixels), the piece joined to
     * the head only. Not held to HeadShape's egg, which cut wide hair; a crowd's neighbours go as pieces not joined.
     */
    /** The face's crop to the wide one: x * [WIDE_A] + [WIDE_BX], y * [WIDE_A] + [WIDE_BY]. */
    private const val WIDE_A = WIDE_ZOOM * WIDE / SIZE
    private const val WIDE_BX = WIDE / 2f - SIZE / 2f * WIDE_A
    private val WIDE_BY = WIDE_EYE * WIDE - FaceFrame.EYE_Y * SIZE * WIDE_A

    private fun wideCrop(context: Context, photo: Bitmap, frame: FaceFrame, turn: List<FaceMotion.Move>, jaw: List<android.graphics.PointF>): Pair<Bitmap, FloatArray> {
        val a = WIDE_A
        val bx = WIDE_BX
        val by = WIDE_BY
        fun w(p: Pt) = Pt(p.x * a + bx, p.y * a + by)
        val wide = Bitmap.createBitmap(WIDE, WIDE, Bitmap.Config.ARGB_8888)
        Canvas(wide).apply {
            drawColor(Color.WHITE)
            val m = Matrix().apply {
                postTranslate(-frame.fromX, -frame.fromY)
                postRotate(frame.turn)
                postScale(frame.scale, frame.scale)
                postTranslate(frame.toX, frame.toY)
                postScale(a, a)
                postTranslate(bx, by)
            }
            drawBitmap(photo, m, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        if (turn.isNotEmpty()) {
            val px = IntArray(WIDE * WIDE).also { wide.getPixels(it, 0, WIDE, 0, 0, WIDE, WIDE) }
            val warped = FaceMotion.warp(px, WIDE, turn.map { FaceMotion.Move(w(it.from), w(it.to)) })
            for (i in warped.indices) if ((warped[i] ushr 24) < 255) warped[i] = Color.WHITE
            wide.setPixels(warped, 0, WIDE, 0, 0, WIDE, WIDE)
        }
        val jawWide = jaw.map { android.graphics.PointF(it.x * a + bx, it.y * a + by) }
        return wide to headOnly(segment(context, wide, WIDE, fadeSides = false), jawWide, WIDE, room = false)
    }

    /** Whether [photo]'s face shows [expression], as far as the detector tells (smiling, eyes open); true when it can't tell. */
    suspend fun looks(photo: Bitmap, expression: Expression): Boolean {
        val detector = FaceDetection.getClient(
            FaceDetectorOptions.Builder().setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL).build(),
        )
        return try {
            suspendCancellableCoroutine { c ->
                detector.process(InputImage.fromBitmap(photo, 0))
                    .addOnSuccessListener { faces ->
                        val f = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                        val smile = f?.smilingProbability
                        val left = f?.leftEyeOpenProbability
                        val right = f?.rightEyeOpenProbability
                        c.resume(
                            when {
                                f == null -> true
                                expression == Expression.SMILE || expression == Expression.LAUGH -> smile == null || smile > 0.5f
                                expression == Expression.WINK -> left == null || right == null || minOf(left, right) < 0.4f
                                expression == Expression.SAD || expression == Expression.ANGRY -> smile == null || smile < 0.5f
                                else -> true
                            },
                        )
                    }
                    .addOnFailureListener { c.resume(true) }
            }
        } finally {
            detector.close()
        }
    }

    /**
     * A face found in a photo: [box] in the photo's pixels, [small] when it is too small to draw well (FaceFrame.MIN_FACE);
     * its jaw, eyes and landmarks for [prepare].
     */
    class FoundFace internal constructor(
        val box: Rect,
        internal val jaw: List<android.graphics.PointF>,
        internal val landmarks: Landmarks?,
        internal val eyes: Pair<android.graphics.PointF, android.graphics.PointF>?,
    ) {
        val small: Boolean get() = box.width() < FaceFrame.MIN_FACE
    }

    /**
     * Every face in [photo] (upright), biggest first (2026-12-07, hen: "let me pick a face from a photo if there is many
     * faces").
     */
    suspend fun findFaces(photo: Bitmap): List<FoundFace> {
        val detector = FaceDetection.getClient(
            FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                // Whether the face smiles already: the made smile is smaller then.
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                // Small faces too: a family photo's faces are far smaller than a selfie's.
                .setMinFaceSize(0.05f).build(),
        )
        return try {
            suspendCancellableCoroutine { c ->
                detector.process(InputImage.fromBitmap(photo, 0))
                    .addOnSuccessListener { faces ->
                        c.resume(faces.sortedByDescending { it.boundingBox.width() * it.boundingBox.height() }.map { face ->
                            // The face's outline, its lower half: the jaw from ear to ear.
                            val outline = face.getContour(com.google.mlkit.vision.face.FaceContour.FACE)?.points.orEmpty()
                            val middle = face.boundingBox.centerY().toFloat()
                            FoundFace(face.boundingBox, outline.filter { p -> p.y >= middle }.sortedBy { p -> p.x }, Landmarks.of(face), eyesOf(face))
                        })
                    }
                    .addOnFailureListener { c.resume(emptyList()) }
            }
        } finally {
            detector.close()
        }
    }

    /**
     * [face] found again in the photo's part around it, where it is the biggest: ML Kit draws the outlines (the jaw, the
     * eyes and lips the expressions are bent by) for the most prominent face only. As it was when that fails.
     */
    private suspend fun closer(photo: Bitmap, face: FoundFace): FoundFace {
        if (face.landmarks != null && face.jaw.size >= 5) return face
        val b = face.box
        // Close around the face, so the people beside it are cut off or small, and on a grey border, so a face cut by
        // the photo's edge (a selfie's forehead) isn't at the picture's edge too (2026-12-13).
        val side = max(b.width(), b.height())
        val pad = (side * 0.5f).toInt()
        val margin = (side * 0.3f).toInt()
        val l = (b.left - pad).coerceAtLeast(0)
        val t = (b.top - pad).coerceAtLeast(0)
        val r = (b.right + pad).coerceAtMost(photo.width)
        val bottom = (b.bottom + pad).coerceAtMost(photo.height)
        if (r - l < 8 || bottom - t < 8) return face
        val part = Bitmap.createBitmap(r - l + 2 * margin, bottom - t + 2 * margin, Bitmap.Config.ARGB_8888)
        Canvas(part).apply {
            drawColor(Color.rgb(128, 128, 128))
            drawBitmap(photo, Rect(l, t, r, bottom), Rect(margin, margin, margin + r - l, margin + bottom - t), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val inner = try { findFaces(part).firstOrNull() } finally { part.recycle() }
        if (inner == null || inner.landmarks == null) return face
        val dx = (l - margin).toFloat()
        val dy = (t - margin).toFloat()
        fun moved(p: android.graphics.PointF) = android.graphics.PointF(p.x + dx, p.y + dy)
        return FoundFace(
            Rect(inner.box).apply { offset(l - margin, t - margin) },
            inner.jaw.map(::moved),
            inner.landmarks.map { (x, y) -> x + dx to y + dy },
            inner.eyes?.let { (a, c) -> moved(a) to moved(c) },
        )
    }

    /** The middle of each eye: its outline's middle (ML Kit gives outlines of the biggest faces), else its landmark. */
    private fun eyesOf(face: com.google.mlkit.vision.face.Face): Pair<android.graphics.PointF, android.graphics.PointF>? {
        fun middle(contour: Int, landmark: Int): android.graphics.PointF? {
            val points = face.getContour(contour)?.points.orEmpty()
            if (points.size >= 4) return android.graphics.PointF(points.map { it.x }.average().toFloat(), points.map { it.y }.average().toFloat())
            return face.getLandmark(landmark)?.position
        }
        val left = middle(com.google.mlkit.vision.face.FaceContour.LEFT_EYE, com.google.mlkit.vision.face.FaceLandmark.LEFT_EYE) ?: return null
        val right = middle(com.google.mlkit.vision.face.FaceContour.RIGHT_EYE, com.google.mlkit.vision.face.FaceLandmark.RIGHT_EYE) ?: return null
        return left to right
    }

    /**
     * [mask] kept only above the jaw: under the jaw line (between its ends) it fades out over a few pixels, so the chin
     * stays and the neck goes; beside the face the hair is kept down to the chin's height.
     */
    private fun headOnly(mask: FloatArray, jaw: List<android.graphics.PointF>, side: Int = SIZE, room: Boolean = true): FloatArray {
        val chin = jaw.maxOf { it.y }
        val fade = side * 0.025f
        for (x in 0 until side) {
            // Beside the jaw the line goes down to the chin's height over a little way, not in one step (a step left
            // a notch of whatever was beside the cheek).
            val ramp = side * 0.08f
            val line = when {
                x <= jaw.first().x -> jaw.first().y + (chin - jaw.first().y) * ((jaw.first().x - x) / ramp).coerceIn(0f, 1f)
                x >= jaw.last().x -> jaw.last().y + (chin - jaw.last().y) * ((x - jaw.last().x) / ramp).coerceIn(0f, 1f)
                else -> {
                    val i = jaw.indexOfFirst { it.x >= x }.coerceAtLeast(1)
                    val a = jaw[i - 1]; val b = jaw[i]
                    val t = if (b.x == a.x) 0f else (x - a.x) / (b.x - a.x)
                    a.y + (b.y - a.y) * t
                }
            }
            for (y in 0 until side) {
                val keep = ((line + fade - y) / fade).coerceIn(0f, 1f)
                mask[y * side + x] *= keep
            }
        }
        // Only the chosen head's room (HeadShape): the segmenter marks everyone, and in a crowd the whole picture.
        if (room) {
            val shape = HeadShape.mask(jaw.map { Pt(it.x, it.y) }, side)
            for (i in mask.indices) mask[i] *= shape[i]
        }
        // Only what joins the head: pieces left beside it (a collar, a hand, someone behind) go.
        val start = (jaw.sumOf { it.x.toDouble() } / jaw.size).toInt().coerceIn(0, side - 1) +
            ((chin - side * 0.15f).toInt().coerceIn(0, side - 1)) * side
        val joined = BooleanArray(side * side)
        val stack = IntArray(side * side)
        var top = 0
        if (mask[start] > 0.3f) { joined[start] = true; stack[top++] = start }
        while (top > 0) {
            val i = stack[--top]
            val x = i % side; val y = i / side
            for ((dx, dy) in NEIGHBOURS) {
                val nx = x + dx; val ny = y + dy
                if (nx !in 0 until side || ny !in 0 until side) continue
                val n = ny * side + nx
                if (!joined[n] && mask[n] > 0.3f) { joined[n] = true; stack[top++] = n }
            }
        }
        if (top == 0 && joined.any { it }) {
            // Keep the soft edge: what is next to the head stays as it was.
            for (i in mask.indices) if (!joined[i] && !nearJoined(joined, i, side)) mask[i] = 0f
        }
        return mask
    }

    private val NEIGHBOURS = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)

    private fun nearJoined(joined: BooleanArray, i: Int, side: Int): Boolean {
        val x = i % side; val y = i / side
        for (dy in -3..3) for (dx in -3..3) {
            val nx = x + dx; val ny = y + dy
            if (nx in 0 until side && ny in 0 until side && joined[ny * side + nx]) return true
        }
        return false
    }

    /** The person's outline in [crop]: 0 background, 1 person, for each of its [side]² pixels, the edge a little soft. */
    private fun segment(context: Context, crop: Bitmap, side: Int = SIZE, fadeSides: Boolean = true): FloatArray {
        val n = 256
        val small = Bitmap.createScaledBitmap(crop, n, n, true)
        val pixels = IntArray(n * n).also { small.getPixels(it, 0, n, 0, 0, n, n) }
        val input = ByteBuffer.allocateDirect(n * n * 3 * 4).order(ByteOrder.nativeOrder())
        for (p in pixels) {
            input.putFloat(Color.red(p) / 255f); input.putFloat(Color.green(p) / 255f); input.putFloat(Color.blue(p) / 255f)
        }
        input.rewind()
        val output = ByteBuffer.allocateDirect(n * n * 4).order(ByteOrder.nativeOrder())
        interpreter(context, SEGMENTER, bundled = true).run(input, output)
        output.rewind()
        val raw = FloatArray(n * n) { output.float }
        // Up to side, firmed up in the middle, then softened a little at the edge.
        val mask = FloatArray(side * side)
        for (y in 0 until side) for (x in 0 until side) {
            val v = bilinear(raw, n, x * (n - 1f) / (side - 1), y * (n - 1f) / (side - 1))
            mask[y * side + x] = ((v - 0.35f) / 0.3f).coerceIn(0f, 1f)
        }
        val soft = blur(mask, side, 2)
        // The sides fade out a little, in case long hair reaches the square's edge (not the portrait's shoulders).
        if (fadeSides) for (y in 0 until side) for (x in 0 until side) {
            soft[y * side + x] *= (minOf(x, side - 1 - x) / (side * 0.04f)).coerceIn(0f, 1f)
        }
        return soft
    }

    /**
     * [prepared] drawn in [style], at the size it is drawn at (alpha outside the person): 512 px for the portrait,
     * 384 for the older styles (2026-12-15, hen: "save the original resolution"). [encode] makes the small copy.
     */
    suspend fun draw(context: Context, prepared: Prepared, style: FaceStyle): Bitmap? =
        portraitOf(context, prepared)?.let { portraitBitmap(it.pixels) } ?: drawFull(context, prepared, style)

    /**
     * [prepared] drawn in [style] with each [Expression] (2026-11-24, hen: the faces as emoticons): the style once, then
     * the face bent into each expression on the phone (Expressions); at the size drawn, alpha outside the head.
     */
    suspend fun drawSet(context: Context, prepared: Prepared, style: FaceStyle, strength: Float = FaceMotion.CARTOON): Map<Expression, Bitmap>? = withContext(Dispatchers.Default) {
        portraitOf(context, prepared)?.let { p -> return@withContext Expression.entries.associateWith { e -> portraitOne(p, e, strength) } }
        val full = drawFull(context, prepared, style) ?: return@withContext null
        Expression.entries.associateWith { e -> drawOne(context, prepared, style, e, strength, full) }
    }

    /**
     * One expression of [prepared] in [style], moved [strength] times a real face's (2026-12-08, hen: "while picking the
     * generated face i want to adjust the level of expression"): each face has its own level, and only it is drawn
     * again. Made on the photo's face, then drawn (Expressions.onPhoto): the photo with the person's outline in its
     * alpha, so the outline moves with the face. Null: the style couldn't draw.
     */
    suspend fun drawOne(context: Context, prepared: Prepared, style: FaceStyle, e: Expression, strength: Float): Bitmap? = withContext(Dispatchers.Default) {
        portraitOf(context, prepared)?.let { p -> return@withContext portraitOne(p, e, strength) }
        val full = drawFull(context, prepared, style) ?: return@withContext null
        drawOne(context, prepared, style, e, strength, full)
    }

    private val portraits = Mutex()

    /**
     * [prepared]'s passport portrait (2026-12-14, hen: "it should look like a passport photo, but inside a circle";
     * Portrait), drawn the first time it is asked for, the models downloaded then; null when it can't be (no network, a
     * face ML Kit doesn't outline, too little memory): the face is drawn by DCT-Net as before.
     */
    private suspend fun portraitOf(context: Context, prepared: Prepared): PortraitDrawn? = portraits.withLock {
        prepared.portrait?.let { return@withLock it }
        if (prepared.portraitTried) return@withLock null
        prepared.portraitTried = true
        runCatching { drawPortrait(context, prepared) }.onFailure { Log.w("FaceMaker", "no portrait", it) }.getOrNull()
            ?.also {
                prepared.portrait = it
                prepared.past.add(it)
                while (prepared.past.size > PAST) prepared.past.removeAt(0)
            }
    }

    /** How many portraits are kept to choose from. */
    private const val PAST = 12

    /** How many portraits were drawn for [prepared] (kept to choose from), and which is shown (-1: none). */
    fun pastCount(prepared: Prepared): Int = prepared.past.size
    fun pastShown(prepared: Prepared): Int = prepared.past.indexOf(prepared.portrait)

    /** Portrait [i] of [prepared]'s past ones, as [draw] gives it. */
    fun pastPicture(prepared: Prepared, i: Int): Bitmap? = prepared.past.getOrNull(i)?.let { portraitBitmap(it.pixels) }

    /** Portrait [i] shown again: the next draw, drawSet or drawOne give it and its expressions. */
    suspend fun choosePast(prepared: Prepared, i: Int) = portraits.withLock {
        prepared.past.getOrNull(i)?.let {
            prepared.portrait = it
            prepared.portraitTried = true
        }
    }

    private suspend fun drawPortrait(context: Context, prepared: Prepared): PortraitDrawn? {
        initialize(context)
        val side = PortraitSteps.SIDE
        val crop = prepared.wide ?: return null.also { Log.w("FaceMaker", "portrait: no wide crop") }
        val cropMask = prepared.wideMask ?: return null
        val debug = PortraitDebug(context)
        // The head cut out (its outline in the alpha), and where its face is: ML Kit's outlines of the face and the eyes.
        // ML Kit outlines only the face it finds most prominent, and in the wider crop sometimes none (2026-12-14, hen:
        // replacing Sharon's face drew it the old way): then the outlines found in the face's own crop, moved to this one.
        val face = biggestFace(crop)
        fun c(type: Int) = face?.getContour(type)?.points.orEmpty()
        var outline = c(com.google.mlkit.vision.face.FaceContour.FACE)
        var points = PortraitCanvas.Points.of(
            outline, c(com.google.mlkit.vision.face.FaceContour.LEFT_EYE), c(com.google.mlkit.vision.face.FaceContour.RIGHT_EYE),
        )
        if (points == null) {
            val marks = prepared.landmarks
            fun w(v: List<Pair<Float, Float>>) = v.map { (x, y) -> android.graphics.PointF(x * WIDE_A + WIDE_BX, y * WIDE_A + WIDE_BY) }
            if (marks != null) {
                outline = w(marks.outline)
                points = PortraitCanvas.Points.of(outline, w(marks.leftEye), w(marks.rightEye))
            }
            Log.w("FaceMaker", "portrait: ML Kit outlined ${if (face == null) "no face" else "the face only partly"} in the wide crop; ${if (points != null) "the face crop's outline is used" else "drawn the old way"}")
        }
        if (points == null) return null
        var t = System.nanoTime()
        fun took(what: String) { val now = System.nanoTime(); Log.i("FaceMaker", "portrait $what: ${(now - t) / 1_000_000} ms"); t = now }
        // The models first (the first face downloads them): the head's cut-out is one of them.
        if (!Portrait.fetch(context)) return null.also { Log.w("FaceMaker", "portrait: the models aren't here") }
        took("models here")
        var px = IntArray(WIDE * WIDE).also { crop.getPixels(it, 0, WIDE, 0, 0, WIDE, WIDE) }
        val ours = PortraitLight.inside(FloatArray(outline.size) { outline[it].x }, FloatArray(outline.size) { outline[it].y }, WIDE)
        // Only this person's hair and face (PortraitHead); the selfie segmenter's person when the segmenter can't run.
        val mask = Portrait.head(context, px, WIDE, ours) ?: cropMask
        took("head cut out")
        for (i in px.indices) px[i] = withAlpha(px[i], mask[i])
        // Even light (2026-12-14, hen: "can you make the lightning even on all images?").
        px = PortraitLight.even(px, WIDE, ours)
        took("light evened")
        val head = Bitmap.createBitmap(px, WIDE, WIDE, Bitmap.Config.ARGB_8888)
        debug.save("1-head", px, WIDE)
        try {
            val canvas = PortraitCanvas.canvas(head, points)
            val reference = PortraitCanvas.reference(head, points)
            debug.save("2-canvas", canvas, side)
            debug.save("3-reference", reference, side)
            val ref = Bitmap.createBitmap(reference, side, side, Bitmap.Config.ARGB_8888)
            val clip = Bitmap.createScaledBitmap(ref, PortraitSteps.CLIP, PortraitSteps.CLIP, true)
            ref.recycle()
            val identity = IntArray(PortraitSteps.CLIP * PortraitSteps.CLIP).also { clip.getPixels(it, 0, PortraitSteps.CLIP, 0, 0, PortraitSteps.CLIP, PortraitSteps.CLIP) }
            clip.recycle()
            took("canvas and reference")
            // The person's own prompt and things to avoid (2026-12-15, hen: "i want to be able to edit the whole prompt";
            // "cartoon" and nothing to avoid at first): their Hebrew pieces in English, cut to 77 tokens. Without the text
            // encoder (not downloaded), the stored prompt's embeddings (PortraitPrompt.STORED_PROMPT).
            val tokens = if (Portrait.fetchWords(context)) Portrait.tokens(context) else null
            suspend fun mine(text: String) = tokens?.let { PortraitPrompt.fit(PortraitWords.englishPieces(text), it::count) }
            val prompt = mine(prepared.prompt ?: PortraitPrompt.firstFor(myGender(context)))
            val negative = mine(prepared.negative)
            Log.i("Portrait", "prompt: ${prompt ?: "(stored)"} | avoid: ${negative ?: "(stored)"}")
            took("words")
            val rgb = Portrait.draw(context, canvas, identity, prompt, negative, prepared.dial, prepared.seed) ?: return null.also { Log.w("FaceMaker", "portrait: not drawn") }
            took("drawn")
            debug.save("4-drawn", rgb, side)
            val alpha = Portrait.alpha(context, rgb) ?: return null
            debug.save("5-alpha", IntArray(alpha.size) { (alpha[it] * 255).toInt().coerceIn(0, 255) * 0x010101 }, side)
            // The person (the selfie segmenter) holds MODNet's alpha; the face's box frames it.
            val drawn = Bitmap.createBitmap(IntArray(rgb.size) { rgb[it] or 0xff000000.toInt() }, side, side, Bitmap.Config.ARGB_8888)
            val person = segment(context, drawn, side, fadeSides = false)
            val found = biggestFace(drawn)
            drawn.recycle()
            val outline = found?.getContour(com.google.mlkit.vision.face.FaceContour.FACE)?.points.orEmpty()
            val box = if (outline.size >= 10) android.graphics.RectF(outline.minOf { it.x }, outline.minOf { it.y }, outline.maxOf { it.x }, outline.maxOf { it.y })
            else found?.boundingBox?.let { android.graphics.RectF(it) } ?: PortraitCanvas.placed(points)
            val cut = PortraitMatte.cut(rgb, alpha, person, side, box.left, box.top, box.right, box.bottom)
            val framed = Portrait.framed(cut, side)
            val out = IntArray(side * side).also { framed.getPixels(it, 0, side, 0, 0, side, side) }
            took("cut out and framed")
            debug.save("6-portrait", out, side, alpha = true)
            // The framed face's points, for the expressions: found on grey, as the transparent edge would confuse it.
            val onGrey = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            Canvas(onGrey).apply { drawColor(Color.rgb(200, 200, 200)); drawBitmap(framed, 0f, 0f, null) }
            framed.recycle()
            val marks = biggestFace(onGrey)?.let { Landmarks.of(it) }
            onGrey.recycle()
            return PortraitDrawn(out, marks)
        } finally {
            head.recycle()
        }
    }

    /** One expression of the portrait: the drawing itself moved (Expressions.onPhoto), its alpha moving with it. */
    private fun portraitOne(p: PortraitDrawn, e: Expression, strength: Float): Bitmap {
        val side = PortraitSteps.SIDE
        val moved = if (e == Expression.NEUTRAL || p.landmarks == null) null else runCatching {
            Expressions.onPhoto(p.pixels.copyOf(), side, p.landmarks, e, strength)
        }.onFailure { Log.w("FaceMaker", "couldn't make $e", it) }.getOrNull()
        return portraitBitmap(moved ?: p.pixels)
    }

    private fun portraitBitmap(pixels: IntArray): Bitmap {
        val side = PortraitSteps.SIDE
        return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
    }

    /** The biggest face ML Kit finds in [picture], with its outlines; null when none. */
    private suspend fun biggestFace(picture: Bitmap): com.google.mlkit.vision.face.Face? {
        val detector = FaceDetection.getClient(
            FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL).setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL).build(),
        )
        return try {
            suspendCancellableCoroutine { c ->
                detector.process(InputImage.fromBitmap(picture, 0))
                    .addOnSuccessListener { faces -> c.resume(faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }) }
                    .addOnFailureListener { c.resume(null) }
            }
        } finally {
            detector.close()
        }
    }

    private suspend fun drawOne(context: Context, prepared: Prepared, style: FaceStyle, e: Expression, strength: Float, full: Bitmap): Bitmap {
        val marks = prepared.landmarks
        val moved = if (e == Expression.NEUTRAL || marks == null) null else runCatching {
            val photo = IntArray(SIZE * SIZE).also { prepared.crop.getPixels(it, 0, SIZE, 0, 0, SIZE, SIZE) }
            for (i in photo.indices) photo[i] = withAlpha(photo[i], prepared.mask[i])
            Expressions.onPhoto(photo, SIZE, marks, e, strength)
        }.onFailure { Log.w("FaceMaker", "couldn't make $e", it) }.getOrNull()
        val drawn = moved?.let { px ->
            val crop = Bitmap.createBitmap(IntArray(px.size) { px[it] or 0xff000000.toInt() }, SIZE, SIZE, Bitmap.Config.ARGB_8888)
            val mask = FloatArray(px.size) { ((px[it] ushr 24) and 0xff) / 255f }
            drawFull(context, Prepared(crop, mask, marks), style)
        } ?: full
        return drawn
    }

    /**
     * How big the face is where the style model sees it, against the picture's frame (FaceFrame). DCT-Net draws a small
     * face as a 3D cartoon (big eyes, smooth skin) and a big one nearly as the photo (2026-12-11, hen: "it suppose to
     * look like 3d animation cartoon"); the same frame for every face (2026-12-07) made the face fill more of the model's
     * input, so the cartoon faded. The crop is drawn this much smaller around the eyes, on white, and the drawing is
     * scaled back, so the face keeps its frame and the model sees it as small as it draws best.
     */
    private const val MODEL_FACE = 0.7f

    private suspend fun drawFull(context: Context, prepared: Prepared, style: FaceStyle): Bitmap? = withContext(Dispatchers.Default) {
        if (!download(context, style)) return@withContext null
        initialize(context)
        // The eyes' point (FaceFrame) stays where it is; the rest comes closer to it.
        val px = SIZE / 2f
        val py = FaceFrame.EYE_Y * SIZE
        val small = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        Canvas(small).apply {
            drawColor(Color.WHITE)
            drawBitmap(prepared.crop, Matrix().apply { postScale(MODEL_FACE, MODEL_FACE, px, py) }, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val pixels = IntArray(SIZE * SIZE).also { small.getPixels(it, 0, SIZE, 0, 0, SIZE, SIZE) }
        val interpreter = interpreter(context, style.file, bundled = false)
        val input = ByteBuffer.allocateDirect(SIZE * SIZE * 3 * 4).order(ByteOrder.nativeOrder())
        for (p in pixels) { input.putFloat(Color.blue(p).toFloat()); input.putFloat(Color.green(p).toFloat()); input.putFloat(Color.red(p).toFloat()) }
        input.rewind()
        val output = ByteBuffer.allocateDirect(SIZE * SIZE * 3).order(ByteOrder.nativeOrder())
        synchronized(interpreter) { interpreter.run(input, output) }
        output.rewind()
        for (i in pixels.indices) {
            val b = output.get().toInt() and 0xff
            val g = output.get().toInt() and 0xff
            val r = output.get().toInt() and 0xff
            pixels[i] = Color.rgb(r, g, b)
        }
        small.setPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        // The drawing back in the picture's frame, then cut out by the person's outline.
        val drawn = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        Canvas(drawn).drawBitmap(small, Matrix().apply { postScale(1 / MODEL_FACE, 1 / MODEL_FACE, px, py) }, Paint(Paint.FILTER_BITMAP_FLAG))
        small.recycle()
        val out = IntArray(SIZE * SIZE).also { drawn.getPixels(it, 0, SIZE, 0, 0, SIZE, SIZE) }
        drawn.recycle()
        for (i in out.indices) out[i] = withAlpha(out[i], prepared.mask[i])
        Bitmap.createBitmap(out, SIZE, SIZE, Bitmap.Config.ARGB_8888)
    }

    /**
     * The small copy, as phones with older apps take it inline (ProfileContent, FaceGiftContent): 256 px WebP with
     * alpha, about 12 KB.
     */
    fun encode(picture: Bitmap): ByteArray {
        val small = if (picture.width > OUT) Bitmap.createScaledBitmap(picture, OUT, OUT, true) else picture
        return ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.WEBP_LOSSY, 80, it) }.toByteArray()
            .also { if (small !== picture) small.recycle() }
    }

    /**
     * The full-size copy, lossless WebP with alpha (2026-12-15, hen: "save the original resolution", lossless WebP
     * picked over PNG, ~40% smaller): 70 to 140 KB, so each goes in its own message (FullFaceContent).
     */
    fun encodeFull(picture: Bitmap): ByteArray = ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, it) }.toByteArray()

    private fun withAlpha(color: Int, a: Float): Int = (color and 0x00ffffff) or ((a * 255).roundToInt().coerceIn(0, 255) shl 24)

    private fun bilinear(v: FloatArray, n: Int, x: Float, y: Float): Float {
        val x0 = x.toInt().coerceIn(0, n - 1); val y0 = y.toInt().coerceIn(0, n - 1)
        val x1 = (x0 + 1).coerceAtMost(n - 1); val y1 = (y0 + 1).coerceAtMost(n - 1)
        val fx = x - x0; val fy = y - y0
        val top = v[y0 * n + x0] * (1 - fx) + v[y0 * n + x1] * fx
        val bottom = v[y1 * n + x0] * (1 - fx) + v[y1 * n + x1] * fx
        return top * (1 - fy) + bottom * fy
    }

    /** A small box blur, twice (close to a gaussian of about [r] px). */
    private fun blur(src: FloatArray, n: Int, r: Int): FloatArray {
        var a = src
        repeat(2) {
            val h = FloatArray(n * n)
            for (y in 0 until n) for (x in 0 until n) {
                var s = 0f; var c = 0
                for (k in -r..r) { val xx = x + k; if (xx in 0 until n) { s += a[y * n + xx]; c++ } }
                h[y * n + x] = s / c
            }
            val v = FloatArray(n * n)
            for (y in 0 until n) for (x in 0 until n) {
                var s = 0f; var c = 0
                for (k in -r..r) { val yy = y + k; if (yy in 0 until n) { s += h[yy * n + x]; c++ } }
                v[y * n + x] = s / c
            }
            a = v
        }
        return a
    }
}
