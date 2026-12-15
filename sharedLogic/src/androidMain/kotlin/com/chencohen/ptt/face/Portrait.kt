package com.chencohen.ptt.face

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.tensorflow.lite.InterpreterApi
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/** One of the portrait's models, loaded: float arrays in and out, in [Portrait.Model]'s order. */
interface PortraitGraph : AutoCloseable {
    fun run(inputs: List<FloatArray>): List<FloatArray>
}

/** Where the portrait is: getting its models ([done] of [total] bytes), or drawing ([step] of [steps]). */
data class PortraitProgress(
    val stage: Stage = Stage.IDLE,
    val done: Long = 0,
    val total: Long = 0,
    val step: Int = 0,
    val steps: Int = 0,
) {
    enum class Stage { IDLE, DOWNLOADING, READING, DRAWING, CUTTING, FAILED }
}

/**
 * The passport portrait (2026-12-14, hen: "it should look like a passport photo, but inside a circle"; "the background
 * should be transparent"): Stable Diffusion 1.5 on the phone, the person's face kept by an IP-Adapter, then MODNet's
 * cut-out, framed by PortraitMatte. The models (1.7 GB) come from Hugging Face the first time a face is generated, and
 * only the set this phone runs (hen: "download first only when trying to generate face"): the S25's NPU (QAIRT context
 * binaries, run by androidApp's QnnPortrait through [npu]) or LiteRT on the CPU elsewhere. PortraitSteps is the
 * arithmetic between them; tools/face/sd builds them and litert_pipeline.py is the reference this follows.
 */
object Portrait {
    /** A model's tensors: the names its QNN graph and the manifest give, in the order LiteRT numbers them. */
    enum class Model(val litert: String, val qnn: String, val inputs: List<String>, val outputs: List<Pair<String, Int>>) {
        IMAGE_ENCODER("image_encoder_dyn_int8.tflite", "image_encoder.bin", listOf("pixel_values"), listOf("ip_tokens" to PortraitSteps.IP)),
        VAE_ENCODER("vae_encoder.tflite", "vae_encoder.bin", listOf("image"), listOf("mean" to PortraitSteps.LATENT, "std" to PortraitSteps.LATENT)),
        UNET("unet_dyn_int8.tflite", "unet.bin", listOf("sample", "timestep", "text_embeds", "ip_tokens"), listOf("noise_pred" to PortraitSteps.LATENT)),
        VAE_DECODER("vae_decoder.tflite", "vae_decoder.bin", listOf("latents"), listOf("image" to 3 * PortraitSteps.SIDE * PortraitSteps.SIDE)),
        MODNET("modnet.tflite", "modnet.bin", listOf("input"), listOf("output" to PortraitSteps.SIDE * PortraitSteps.SIDE)),
        /** CLIP's text encoder, from the tokens' embeddings (looked up in token_embeds.f16) to the prompt's. */
        TEXT_ENCODER("text_encoder_int8.tflite", "text_encoder.bin", listOf("tokens"), listOf("last_hidden_state" to PortraitSteps.TEXT)),
    }

    /** A file of the set: [path] under the set's URL, or at [url] when it comes from elsewhere. */
    private class Remote(val path: String, val bytes: Long, val sha256: String, val url: String? = null)

    /** The NPU's set: hencohen83/talk-face-sd15-qnn-sm8750, QAIRT 2.40 for the Snapdragon 8 Elite (SM8750). */
    private const val NPU_URL = "https://huggingface.co/hencohen83/talk-face-sd15-qnn-sm8750/resolve/80b2fe5798a4c4b461aaa8a14f996bcb6435ebdc"
    private val NPU_FILES = listOf(
        Remote("image_encoder.bin", 624_979_968, "ba4e5ca639c33809f8c279abd3f7a6258303fabcebe5889864502a31acf70025"),
        Remote("vae_encoder.bin", 76_136_448, "c4131441fe1ab075362e5830709649471269b8e08d76da09aa8be6d7549ce7a5"),
        Remote("unet.bin", 895_025_152, "7a488b844f552493f5a6b751c981d44ca43e12f46d8a7809bdd2e17b0e067b03"),
        Remote("vae_decoder.bin", 111_288_320, "63505de7c684c5943f4518d47297d416c542dd447de390278e0884764eaad47e"),
        Remote("modnet.bin", 15_765_504, "7eb89e590a1125d74bc63007ac0821a4d2a63144197898b6d810c0134325679b"),
    )

    /** The CPU's set: hencohen83/talk-face-sd15-litert. */
    private const val CPU_URL = "https://huggingface.co/hencohen83/talk-face-sd15-litert/resolve/604769962cc61ffd1dd03918f9afddb2a436724f"
    private val CPU_FILES = listOf(
        Remote("models/image_encoder_dyn_int8.tflite", 620_945_072, "618da92837ea2a9621fc0f0d8517a49ae594d6222e0137d6a95922a149bb9da5"),
        Remote("models/vae_encoder.tflite", 68_596_448, "ab96423fea7a1b8fbe31a5d25851d98919f412c985bdcaf581dbc8d3bc85a96f"),
        Remote("models/unet_dyn_int8.tflite", 885_940_304, "e76734b0572899c5268c6a67f5c7a879dc219883ec388147ac0641e64b1308b4"),
        Remote("models/vae_decoder.tflite", 99_339_456, "a84fd01182967ca0a5c5136807e8bc2554cec404f45706fcbb2b6adc69b366a5"),
        Remote("models/modnet.tflite", 26_019_240, "b1ed66b6fdf8a8725c2ddefd23d1bf32f760ef5f3e29a4f95583edee16d1b9d9"),
    )

    /** What both sets carry: the stored prompt ("a person"), the no-face tokens, the seed's noise. */
    private val ASSETS = listOf(
        Remote("assets/ip_uncond.f16", 394_752, "bacf2b70b331701148e7cead999bb36ca82e1368dd2be70d29ee299a502064f0"),
        Remote("assets/prompts/person_cond.f16", 118_272, "65445fb574fb9caa7619ccfc9fbf1899bf8017f7c840fd7df3241bf72941dd97"),
        Remote("assets/prompts/person_uncond.f16", 118_272, "cf34d789c2094234f41f385dca0ad0429444fe590b1e68ed8b9a3af145548794"),
        Remote("assets/noise/vae_eps.f16", 32_768, "d5cbc5c75acc005298edb5ff9c1aba574415d120bee9517e5e3feab727130829"),
        Remote("assets/noise/init_noise.f16", 32_768, "06bcd7e6acd2711abaa381d527bd0413e2ebcc00c68275e684784983e36e2bbc"),
        Remote("assets/noise/step_noise_1.f16", 32_768, "e243a3af3fbf1cf280b3227b29a4b4ef25bcf0981d652a7a9541c1b4cde4f741"),
        Remote("assets/noise/step_noise_2.f16", 32_768, "987382eac092f8ece855125263d02f9a3393a34b2f72e88986cb300aab2c5995"),
        Remote("assets/noise/step_noise_3.f16", 32_768, "2b32b7451d376a79f9a7081fcfc5a088d9b9a60083dbb0e755608f69364823cb"),
        Remote("assets/noise/step_noise_4.f16", 32_768, "c1c6b5d8b38d332c90805015ef46945d74ac4b93729a65f1a3bf5ddda4ac4d6a"),
        Remote("assets/noise/step_noise_5.f16", 32_768, "c2183d9f37d82c91d7fa264e91bace84349c173acdfcb7a8cb4939c76ea75c43"),
        // The head's cut-out (PortraitHead): MediaPipe's multiclass selfie segmenter (Apache-2.0), version 1, on the CPU.
        Remote(
            SEGMENTER, 16_371_837, "c6748b1253a99067ef71f7e26ca71096cd449baefa8f101900ea23016507e0e0",
            "https://storage.googleapis.com/mediapipe-models/image_segmenter/selfie_multiclass_256x256/float32/1/$SEGMENTER",
        ),
    )

    private const val SEGMENTER = "selfie_multiclass_256x256.tflite"

    /** The prompt box's (2026-12-14, hen: "yes, add the prompt box"), downloaded only the first time words are given. */
    private val NPU_TEXT = listOf(Remote("text_encoder.bin", 171_737_088, "1c633ac9909c4c9e26e4bf09ece317a44a06f3ec4dd3963bbaa94b95520fdfbe"))
    private val CPU_TEXT = listOf(Remote("models/text_encoder_int8.tflite", 86_808_320, "28068ffbd54244550426ca97412ceb1470906feb949b353c1c2cffb187f0cc40"))
    private val TEXT_ASSETS = listOf(
        Remote("assets/text/token_embeds.f16", 75_890_688, "8b8bbbc41212ee7bd3e3da0206db5374061a39ee368caee9d0bc0ede2592dcb8"),
        Remote("assets/text/merges.txt", 524_619, "9fd691f7c8039210e0fced15865466c65820d09b63988b0174bfe25de299051a"),
    )

    private fun textFiles(npu: Boolean) = (if (npu) NPU_TEXT else CPU_TEXT) + TEXT_ASSETS

    @Volatile private var tokens: ClipTokens? = null

    /**
     * Opens one of the NPU set's context binaries, set by the app on the S25 (androidApp's QnnPortrait: the QNN bridge
     * and Qualcomm's libraries are the app's). Null: this phone draws on the CPU.
     */
    @Volatile var npu: ((Model, File) -> PortraitGraph)? = null

    private const val NPU_CHIP = "SM8750"
    private val onNpu: Boolean get() = npu != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Build.SOC_MODEL == NPU_CHIP

    private val state = MutableStateFlow(PortraitProgress())
    val progress: StateFlow<PortraitProgress> = state
    private val lock = Mutex()

    private fun dir(context: Context, npu: Boolean) = File(context.filesDir, if (npu) "face-portrait-npu" else "face-portrait-cpu").apply { mkdirs() }

    private fun files(npu: Boolean) = (if (npu) NPU_FILES else CPU_FILES) + ASSETS

    private fun local(dir: File, r: Remote) = File(dir, r.path.substringAfterLast('/'))

    /** Whether this phone's set is here already (nothing is downloaded by asking). */
    fun ready(context: Context): Boolean = files(onNpu).all { local(dir(context, onNpu), it).length() == it.bytes }

    /** Gets this phone's set, only it, file by file with its SHA-256 checked; true when all of it is here. */
    private suspend fun download(context: Context, npu: Boolean, all: List<Remote> = files(npu)): Boolean = withContext(Dispatchers.IO) {
        val dir = dir(context, npu)
        val total = all.sumOf { it.bytes }
        var done = all.filter { local(dir, it).length() == it.bytes }.sumOf { it.bytes }
        if (done == total) return@withContext true
        state.value = PortraitProgress(PortraitProgress.Stage.DOWNLOADING, done, total)
        val base = if (npu) NPU_URL else CPU_URL
        for (r in all) {
            val target = local(dir, r)
            if (target.length() == r.bytes) continue
            val part = File(dir, target.name + ".part")
            try {
                val connection = URL(r.url ?: "$base/${r.path}").openConnection() as HttpURLConnection
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                connection.instanceFollowRedirects = true
                // Picks up where a broken download stopped.
                val have = part.length()
                if (have in 1 until r.bytes) connection.setRequestProperty("Range", "bytes=$have-")
                val resumed = connection.responseCode == 206
                if (!resumed) part.delete()
                var got = if (resumed) have else 0L
                connection.inputStream.use { input ->
                    java.io.FileOutputStream(part, resumed).use { out ->
                        val buffer = ByteArray(256 * 1024)
                        var shown = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            got += n
                            if (got - shown > (4 shl 20)) {
                                shown = got
                                state.value = PortraitProgress(PortraitProgress.Stage.DOWNLOADING, done + got, total)
                            }
                        }
                    }
                }
                if (part.length() != r.bytes) error("${r.path}: ${part.length()} bytes of ${r.bytes}")
                val digest = MessageDigest.getInstance("SHA-256")
                part.inputStream().use { input -> val b = ByteArray(1 shl 20); while (true) { val n = input.read(b); if (n < 0) break; digest.update(b, 0, n) } }
                val sum = digest.digest().joinToString("") { "%02x".format(it) }
                if (sum != r.sha256) { part.delete(); error("${r.path}: SHA-256 $sum, expected ${r.sha256}") }
                part.renameTo(target)
                done += r.bytes
                state.value = PortraitProgress(PortraitProgress.Stage.DOWNLOADING, done, total)
            } catch (e: Exception) {
                Log.w(TAG, "${r.path} didn't download", e)
                state.value = PortraitProgress(PortraitProgress.Stage.FAILED)
                return@withContext false
            }
        }
        true
    }

    private fun open(context: Context, model: Model, npu: Boolean): PortraitGraph {
        val dir = dir(context, npu)
        return if (npu) this.npu!!.invoke(model, File(dir, model.qnn)) else LiteRtGraph(File(dir, model.litert), model)
    }

    private fun asset(context: Context, npu: Boolean, name: String): FloatArray =
        PortraitSteps.halfs(File(dir(context, npu), name).readBytes())

    /** Gets the prompt box's files if they aren't here yet (the first words); true when they are. */
    suspend fun fetchWords(context: Context): Boolean = lock.withLock { download(context, onNpu, textFiles(onNpu)) }

    /** Gets this phone's set if it isn't here yet (the first face); true when it is all here. */
    suspend fun fetch(context: Context): Boolean = lock.withLock { download(context, onNpu) }

    /**
     * The head in [rgb] ([side]² pixels 0xRRGGBB, the portrait's crop of the photo) whose face fills [ours], 0..1
     * (PortraitHead); null when the segmenter isn't here or can't run.
     */
    suspend fun head(context: Context, rgb: IntArray, side: Int, ours: BooleanArray): FloatArray? = withContext(Dispatchers.Default) {
        runCatching {
            val file = File(dir(context, onNpu), SEGMENTER)
            val n = 256
            val small = Bitmap.createScaledBitmap(Bitmap.createBitmap(IntArray(rgb.size) { rgb[it] or 0xff000000.toInt() }, side, side, Bitmap.Config.ARGB_8888), n, n, true)
            val px = IntArray(n * n).also { small.getPixels(it, 0, n, 0, 0, n, n) }
            small.recycle()
            val input = ByteBuffer.allocateDirect(n * n * 3 * 4).order(ByteOrder.nativeOrder())
            for (p in px) for (shift in intArrayOf(16, 8, 0)) input.putFloat(((p ushr shift) and 0xff) / 127.5f - 1f)
            input.rewind()
            val output = ByteBuffer.allocateDirect(n * n * CLASSES * 4).order(ByteOrder.nativeOrder())
            InterpreterApi.create(file, InterpreterApi.Options().setRuntime(InterpreterApi.Options.TfLiteRuntime.FROM_SYSTEM_ONLY).setNumThreads(4)).use {
                it.run(input, output)
            }
            output.rewind()
            val logits = FloatArray(n * n * CLASSES).also { output.asFloatBuffer().get(it) }
            // Each pixel's chances (a softmax over its classes), for hair, face skin and accessories, up to [side].
            fun chance(c: Int): FloatArray {
                val low = FloatArray(n * n) { i ->
                    val o = i * CLASSES
                    var top = logits[o]; for (k in 1 until CLASSES) top = maxOf(top, logits[o + k])
                    var sum = 0f; for (k in 0 until CLASSES) sum += kotlin.math.exp(logits[o + k] - top)
                    kotlin.math.exp(logits[o + c] - top) / sum
                }
                return FloatArray(side * side) { i ->
                    val fx = ((i % side + 0.5f) * n / side - 0.5f).coerceIn(0f, n - 1f)
                    val fy = ((i / side + 0.5f) * n / side - 0.5f).coerceIn(0f, n - 1f)
                    val x0 = fx.toInt(); val y0 = fy.toInt(); val x1 = minOf(x0 + 1, n - 1); val y1 = minOf(y0 + 1, n - 1)
                    val tx = fx - x0; val ty = fy - y0
                    (low[y0 * n + x0] * (1 - tx) + low[y0 * n + x1] * tx) * (1 - ty) + (low[y1 * n + x0] * (1 - tx) + low[y1 * n + x1] * tx) * ty
                }
            }
            PortraitHead.mask(chance(HAIR), chance(FACE_SKIN), chance(ACCESSORIES), ours, side)
        }.onFailure { Log.w(TAG, "no head cut-out", it) }.getOrNull()
    }

    /** The multiclass segmenter's classes: background, hair, body skin, face skin, clothes, accessories. */
    private const val CLASSES = 6
    private const val HAIR = 1
    private const val FACE_SKIN = 3
    private const val ACCESSORIES = 5

    /**
     * Draws the portrait from [canvas] (the passport canvas, [PortraitSteps.SIDE]² pixels 0xRRGGBB) and [identity] (the
     * face's tight crop, [PortraitSteps.CLIP]², the same), getting the models first if they aren't here. Null when they
     * can't be had or can't run (no network, too little memory): the caller draws the old way.
     */
    suspend fun draw(context: Context, canvas: IntArray, identity: IntArray, prompt: String? = null, dial: Float = 0.5f): IntArray? = lock.withLock {
        withContext(Dispatchers.Default) {
            val npu = onNpu
            try {
                if (!download(context, npu)) return@withContext null
                val words = prompt?.takeIf { textFiles(npu).all { r -> local(dir(context, npu), r).length() == r.bytes } }
                state.value = PortraitProgress(PortraitProgress.Stage.READING)
                var t = System.nanoTime()
                fun took(what: String) { val now = System.nanoTime(); Log.i(TAG, "$what: ${(now - t) / 1_000_000} ms (${if (npu) "NPU" else "CPU"})"); t = now }
                val ip = use(context, Model.IMAGE_ENCODER, npu) { it.run(listOf(PortraitSteps.clipPixels(identity)))[0] }
                took("image encoder")
                val (mean, std) = use(context, Model.VAE_ENCODER, npu) { it.run(listOf(PortraitSteps.vaePixels(canvas))) }
                took("VAE encoder")
                var x = PortraitSteps.startLatent(mean, std, asset(context, npu, "vae_eps.f16"), asset(context, npu, "init_noise.f16"))
                val cond = words?.let { encode(context, npu, it).also { took("text encoder") } } ?: asset(context, npu, "person_cond.f16")
                // With words, the negative without "younger" and "wrinkles", which held every face young.
                val uncond = if (words != null) encode(context, npu, WORDS_NEGATIVE) else asset(context, npu, "person_uncond.f16")
                val ipUncond = asset(context, npu, "ip_uncond.f16")
                val steps = PortraitSteps.STEPS
                state.value = PortraitProgress(PortraitProgress.Stage.DRAWING, step = 0, steps = steps.size)
                x = use(context, Model.UNET, npu) { unet ->
                    var latent = x
                    for ((i, s) in steps.withIndex()) {
                        val t = floatArrayOf(s.timestep.toFloat())
                        val eU = unet.run(listOf(latent, t, uncond, ipUncond))[0]
                        val eC = unet.run(listOf(latent, t, cond, ip))[0]
                        val noise = s.noise?.let { asset(context, npu, "$it.f16") }
                        latent = if (words == null) PortraitSteps.step(latent, s, eU, eC, noise) else {
                            // The words and the face guided apart, by the dial: one more pass, the words without the face.
                            val eW = unet.run(listOf(latent, t, cond, ipUncond))[0]
                            PortraitSteps.stepApart(latent, s, eU, eW, eC, PortraitSteps.wordsGuidance(dial), PortraitSteps.faceGuidance(dial), noise)
                        }
                        state.value = PortraitProgress(PortraitProgress.Stage.DRAWING, step = i + 1, steps = steps.size)
                    }
                    latent
                }
                took("UNet, ${steps.size} steps")
                val image = use(context, Model.VAE_DECODER, npu) { it.run(listOf(x))[0] }
                took("VAE decoder")
                PortraitSteps.pixelsOf(image)
            } catch (e: Throwable) {
                Log.w(TAG, "the portrait wasn't drawn", e)
                state.value = PortraitProgress(PortraitProgress.Stage.FAILED)
                null
            }
        }
    }

    /** The stored negative prompt without the words that keep a face young. */
    private const val WORDS_NEGATIVE = "room, interior, furniture, objects, window, plants, hand, fingers, collar flap, shirt collar, scarf, " +
        "long neck, turned head, side view, looking away, tilted head, cropped head, dark background, shadow on background, " +
        "smooth plastic skin, moustache, beard, mole, text, extra people, blurry, deformed"

    /** The CLIP tokenizer, from the downloaded merges. */
    fun tokens(context: Context): ClipTokens? = tokens ?: File(dir(context, onNpu), "merges.txt").takeIf { it.isFile }
        ?.let { ClipTokens(it.readText().trim().split("\n")) }?.also { tokens = it }

    /** [prompt]'s embedding ([PortraitSteps.TEXT] floats): its tokens looked up in the table, then the encoder. */
    private fun encode(context: Context, npu: Boolean, prompt: String): FloatArray {
        val dir = dir(context, npu)
        val ids = (tokens(context) ?: error("no merges")).ids(prompt)
        val w = PortraitSteps.TEXT / ClipTokens.LENGTH
        val embeds = FloatArray(ids.size * w)
        java.io.RandomAccessFile(File(dir, "token_embeds.f16"), "r").use { table ->
            val row = ByteArray(2 * w)
            for ((t, id) in ids.withIndex()) {
                table.seek(id.toLong() * row.size)
                table.readFully(row)
                PortraitSteps.halfs(row).copyInto(embeds, t * w)
            }
        }
        return use(context, Model.TEXT_ENCODER, npu) { it.run(listOf(embeds))[0] }
    }

    /** MODNet's alpha for [rgb] ([PortraitSteps.SIDE]²), 0..1; null when it can't run. */
    suspend fun alpha(context: Context, rgb: IntArray): FloatArray? = withContext(Dispatchers.Default) {
        state.value = PortraitProgress(PortraitProgress.Stage.CUTTING)
        val t = System.nanoTime()
        runCatching { use(context, Model.MODNET, onNpu) { it.run(listOf(PortraitSteps.vaePixels(rgb)))[0] } }
            .onSuccess { Log.i(TAG, "MODNet: ${(System.nanoTime() - t) / 1_000_000} ms") }
            .onFailure { Log.w(TAG, "no matting", it) }.getOrNull()
            .also { state.value = PortraitProgress(PortraitProgress.Stage.IDLE) }
    }

    /** [cut] placed in a [side]² square: scaled and moved as PortraitMatte framed it. */
    fun framed(cut: PortraitMatte.Cut, side: Int): Bitmap {
        val raw = Bitmap.createBitmap(cut.pixels, side, side, Bitmap.Config.ARGB_8888)
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(raw, Matrix().apply { postScale(cut.scale, cut.scale); postTranslate(cut.dx, cut.dy) }, Paint(Paint.FILTER_BITMAP_FLAG))
        raw.recycle()
        return out
    }

    /** One model loaded for [block], then let go: the UNet and the image encoder together are 1.5 GB. */
    private inline fun <T> use(context: Context, model: Model, npu: Boolean, block: (PortraitGraph) -> T): T =
        open(context, model, npu).use(block)

    private const val TAG = "Portrait"

    /** A model on LiteRT from Play services (the CPU, XNNPACK): its signature's args_N in, output_N out. */
    private class LiteRtGraph(file: File, private val model: Model) : PortraitGraph {
        private val api = InterpreterApi.create(
            file, InterpreterApi.Options().setRuntime(InterpreterApi.Options.TfLiteRuntime.FROM_SYSTEM_ONLY).setNumThreads(4),
        )

        override fun run(inputs: List<FloatArray>): List<FloatArray> {
            val ins = inputs.withIndex().associate { (i, v) -> "args_$i" to buffer(v.size).apply { asFloatBuffer().put(v) } as Any }
            val outs = model.outputs.withIndex().associate { (i, o) -> "output_$i" to buffer(o.second) }
            api.runSignature(ins, outs, "serving_default")
            return model.outputs.indices.map { i ->
                val b = outs.getValue("output_$i").also { it.rewind() }.asFloatBuffer()
                FloatArray(b.remaining()).also { b.get(it) }
            }
        }

        override fun close() = api.close()

        private fun buffer(floats: Int): ByteBuffer = ByteBuffer.allocateDirect(floats * 4).order(ByteOrder.nativeOrder())
    }
}
