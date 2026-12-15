package com.chencohen.ptt.face

import kotlin.math.sqrt

/**
 * The passport portrait's arithmetic (2026-12-14, hen: "it should look like a passport photo, but inside a circle"),
 * everything between the models: Stable Diffusion 1.5 img2img from the grey passport canvas at strength 0.9, six LCM
 * steps with classifier-free guidance 1.5, the IP-Adapter's face tokens keeping the person's likeness. The models are
 * hencohen83/talk-face-sd15-litert (CPU) and -qnn-sm8750 (the S25's NPU), built by tools/face/sd; this follows its
 * litert_pipeline.py line by line (scheduler.json's numbers). All tensors are float NCHW, batch 1.
 */
object PortraitSteps {
    /** The latent: 4 × 64 × 64. */
    const val LATENT = 4 * 64 * 64
    /** The VAE's and MODNet's picture side. */
    const val SIDE = 512
    /** The image encoder's picture side (CLIP ViT-H/14). */
    const val CLIP = 224
    /** One prompt's embedding: 77 tokens × 768. */
    const val TEXT = 77 * 768
    /** The IP-Adapter's face tokens: 257 × 768. */
    const val IP = 257 * 768

    const val GUIDANCE = 1.5f
    const val VAE_SCALE = 0.18215f
    /** The noise the canvas's latent gets: alpha_cumprod at timestep 859 (strength 0.9). */
    const val LATENT_ALPHA = 0.021362485364079475f

    /** One LCM step: its timestep, alpha_cumprod there and at the next step, its c_skip and c_out, its noise's name. */
    class Step(val timestep: Int, val alpha: Float, val alphaPrev: Float?, val cSkip: Float, val cOut: Float, val noise: String?)

    val STEPS = listOf(
        Step(859, 0.021362485364079475f, 0.0715966746211052f, 3.388080180313356e-09f, 0.9999999983059599f, "step_noise_1"),
        Step(719, 0.0715966746211052f, 0.18195202946662903f, 4.835954719814673e-09f, 0.9999999975820226f, "step_noise_2"),
        Step(579, 0.18195202946662903f, 0.36357131600379944f, 7.45732169202662e-09f, 0.9999999962713391f, "step_noise_3"),
        Step(439, 0.36357131600379944f, 0.5921828150749207f, 1.297212015073448e-08f, 0.9999999935139399f, "step_noise_4"),
        Step(299, 0.5921828150749207f, 0.8149898052215576f, 2.7963892239351566e-08f, 0.9999999860180537f, "step_noise_5"),
        Step(159, 0.8149898052215576f, null, 9.88884835559824e-08f, 0.999999950555757f, null),
    )

    /** How many LCM steps the portrait takes (2026-12-15, hen: "replace 6 step with 20-25 steps"). */
    const val COUNT = 20

    /**
     * [n] LCM steps from timestep 859 (strength 0.9), as diffusers' LCMScheduler spaces them: the 50 original steps'
     * grid (19, 39 … 999), from 859 down, every (43 / n)th; [STEPS] is [schedule] (6). SD 1.5's scaled-linear
     * alpha_cumprod, LCM's boundary condition (σ_data 0.5, timestep scaling 10). A step's noise: [stepNoise].
     */
    fun schedule(n: Int): List<Step> {
        val grid = (859 downTo 19 step 20).toList()
        val skip = (grid.size / n).coerceAtLeast(1)
        val ts = grid.indices.step(skip).map { grid[it] }.take(n)
        return ts.mapIndexed { i, t ->
            val scaled = t * 10.0
            val cSkip = 0.25 / (scaled * scaled + 0.25)
            val cOut = scaled / sqrt(scaled * scaled + 0.25)
            val prev = ts.getOrNull(i + 1)
            Step(t, ALPHAS[t].toFloat(), prev?.let { ALPHAS[it].toFloat() }, cSkip.toFloat(), cOut.toFloat(), prev?.let { "step_$i" })
        }
    }

    /** SD 1.5's alpha_cumprod for each of the 1000 timesteps (scaled-linear betas 0.00085 to 0.012). */
    private val ALPHAS: DoubleArray by lazy {
        val a = sqrt(0.00085)
        val b = sqrt(0.012)
        var cum = 1.0
        DoubleArray(1000) { t -> val beta = (a + (b - a) * t / 999.0).let { it * it }; cum *= 1 - beta; cum }
    }

    /** Step [i]'s noise: Gaussian, the same for the same step and [seed] every time, so a face draws the same again. */
    fun stepNoise(i: Int, seed: Int = 0): FloatArray = gaussian(3_000 + i + 100_000 * seed)

    /** The noise img2img adds to the canvas for a [seed] other than 0 (0: the stored init_noise). */
    fun initNoise(seed: Int): FloatArray = gaussian(7_000 + 100_000 * seed)

    private fun gaussian(key: Int): FloatArray {
        val r = kotlin.random.Random(key)
        val out = FloatArray(LATENT)
        var k = 0
        while (k < LATENT) {
            val u1 = r.nextDouble().coerceAtLeast(1e-12)
            val u2 = r.nextDouble()
            val m = sqrt(-2.0 * kotlin.math.ln(u1))
            out[k++] = (m * kotlin.math.cos(2 * kotlin.math.PI * u2)).toFloat()
            if (k < LATENT) out[k++] = (m * kotlin.math.sin(2 * kotlin.math.PI * u2)).toFloat()
        }
        return out
    }

    /** The stored noise (seed 3), as tools/face/sd's assets/noise names them. */
    val NOISES = listOf("vae_eps", "init_noise") + (1..5).map { "step_noise_$it" }

    private val CLIP_MEAN = floatArrayOf(0.48145466f, 0.4578275f, 0.40821073f)
    private val CLIP_STD = floatArrayOf(0.26862954f, 0.26130258f, 0.27577711f)

    /** [rgb] (0xRRGGBB per pixel, [CLIP]² of them, already resized and centre-cut) as the image encoder takes it. */
    fun clipPixels(rgb: IntArray): FloatArray {
        val n = CLIP * CLIP
        require(rgb.size == n) { "${rgb.size} pixels, not $n" }
        val out = FloatArray(3 * n)
        for (i in 0 until n) {
            val p = rgb[i]
            for (c in 0 until 3) {
                val v = ((p ushr (16 - 8 * c)) and 0xff) / 255f
                out[c * n + i] = (v - CLIP_MEAN[c]) / CLIP_STD[c]
            }
        }
        return out
    }

    /** [rgb] ([SIDE]² pixels) as the VAE encoder and MODNet take it: −1..1, channels first. */
    fun vaePixels(rgb: IntArray): FloatArray {
        val n = SIDE * SIDE
        require(rgb.size == n) { "${rgb.size} pixels, not $n" }
        val out = FloatArray(3 * n)
        for (i in 0 until n) {
            val p = rgb[i]
            for (c in 0 until 3) out[c * n + i] = ((p ushr (16 - 8 * c)) and 0xff) / 127.5f - 1f
        }
        return out
    }

    /** The VAE decoder's picture (3 × [SIDE]², 0..1) as 0xFFRRGGBB pixels. */
    fun pixelsOf(image: FloatArray): IntArray {
        val n = SIDE * SIDE
        require(image.size == 3 * n) { "${image.size} values, not ${3 * n}" }
        return IntArray(n) { i ->
            fun ch(c: Int) = (image[c * n + i] * 255f + 0.5f).toInt().coerceIn(0, 255)
            (0xff shl 24) or (ch(0) shl 16) or (ch(1) shl 8) or ch(2)
        }
    }

    /** The canvas's latent, noised to the first step: sample the VAE's distribution, then img2img's noise. */
    fun startLatent(mean: FloatArray, std: FloatArray, vaeEps: FloatArray, initNoise: FloatArray): FloatArray {
        val a = sqrt(LATENT_ALPHA)
        val b = sqrt(1f - LATENT_ALPHA)
        return FloatArray(LATENT) { i -> a * (VAE_SCALE * (mean[i] + std[i] * vaeEps[i])) + b * initNoise[i] }
    }

    /**
     * One LCM step from [x]: the two noise guesses (without and with the prompt and face) mixed by the guidance, the
     * clean latent they point to, and, but for the last step, that latent noised again to the next step with [noise].
     */
    fun step(x: FloatArray, step: Step, uncond: FloatArray, cond: FloatArray, noise: FloatArray?): FloatArray {
        val sa = sqrt(step.alpha)
        val sb = sqrt(1f - step.alpha)
        val prev = step.alphaPrev
        return FloatArray(LATENT) { i ->
            val eps = uncond[i] + GUIDANCE * (cond[i] - uncond[i])
            val x0 = (x[i] - sb * eps) / sa
            val d = step.cOut * x0 + step.cSkip * x[i]
            if (prev == null || noise == null) d else sqrt(prev) * d + sqrt(1f - prev) * noise[i]
        }
    }

    /**
     * How far the words pull against the photo (2026-12-15, hen: "yes, add the dial"): at 0 the words' guidance and the
     * face's are both [GUIDANCE] (as without words); at 1 the words [MOST_WORDS], the face [LEAST_FACE], where "girl" or
     * "boy" turns the drawing but the likeness mostly goes (tried on the Mac).
     */
    /** Where the dial starts (2026-12-15, hen: "make the strength 100% to words by default"). */
    const val FIRST_DIAL = 1f
    const val MOST_WORDS = 3f
    const val LEAST_FACE = 1f

    fun wordsGuidance(dial: Float) = GUIDANCE + (MOST_WORDS - GUIDANCE) * dial.coerceIn(0f, 1f)
    fun faceGuidance(dial: Float) = GUIDANCE + (LEAST_FACE - GUIDANCE) * dial.coerceIn(0f, 1f)

    /**
     * One LCM step with the words and the face guided apart: [uncond] without either, [words] with the words only, [both]
     * with the words and the face; eps = uncond + w·(words − uncond) + f·(both − words).
     */
    fun stepApart(x: FloatArray, step: Step, uncond: FloatArray, words: FloatArray, both: FloatArray, w: Float, f: Float, noise: FloatArray?): FloatArray {
        val mixed = FloatArray(LATENT) { i -> uncond[i] + w * (words[i] - uncond[i]) + f * (both[i] - words[i]) }
        val sa = sqrt(step.alpha)
        val sb = sqrt(1f - step.alpha)
        val prev = step.alphaPrev
        return FloatArray(LATENT) { i ->
            val x0 = (x[i] - sb * mixed[i]) / sa
            val d = step.cOut * x0 + step.cSkip * x[i]
            if (prev == null || noise == null) d else sqrt(prev) * d + sqrt(1f - prev) * noise[i]
        }
    }

    /** A little-endian float16 file's values. */
    fun halfs(bytes: ByteArray): FloatArray = FloatArray(bytes.size / 2) { i ->
        half(((bytes[2 * i + 1].toInt() and 0xff) shl 8) or (bytes[2 * i].toInt() and 0xff))
    }

    private fun half(h: Int): Float {
        val sign = if (h and 0x8000 != 0) -1f else 1f
        val exp = (h ushr 10) and 0x1f
        val mant = h and 0x3ff
        return when (exp) {
            0 -> sign * mant * 5.9604645e-8f // 2^-24
            31 -> if (mant == 0) sign * Float.POSITIVE_INFINITY else Float.NaN
            else -> sign * Float.fromBits(((exp - 15 + 127) shl 23) or (mant shl 13))
        }
    }
}
