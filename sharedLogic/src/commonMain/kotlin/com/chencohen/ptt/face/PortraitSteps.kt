package com.chencohen.ptt.face

import kotlin.math.sqrt

/**
 * The passport portrait's arithmetic (2026-12-14, hen: "it should look like a passport photo, but inside a circle"),
 * everything between the models: Stable Diffusion 1.5 img2img from the grey passport canvas at strength 0.9, 25 DPM++ 2M
 * Karras steps with classifier-free guidance 7, the IP-Adapter's face tokens keeping the person's likeness. The models are
 * hencohen83/talk-face-sd15-litert (CPU) and -qnn-sm8750 (the S25's NPU), built by tools/face/sd; this follows its
 * litert_pipeline.py (the steps: diffusers' DPMSolverMultistepScheduler). All tensors are float NCHW, batch 1.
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

    const val VAE_SCALE = 0.18215f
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

    /** Where the dial starts (2026-12-15, hen: "make the strength 100% to words by default"). */
    const val FIRST_DIAL = 1f

    /**
     * The normal model's steps (2026-12-15, hen: "test the normal model without the shortcut", then "continue"): the
     * same UNet without LCM-LoRA, DPM++ 2M Karras as diffusers' DPMSolverMultistepScheduler(use_karras_sigmas,
     * dpmsolver++) sets 28 steps for SD 1.5; img2img at strength 0.9 takes the last 25 ([NORMAL_START] on). Classifier-
     * free guidance [CFG]; the IP-Adapter's scale is the graph's input, by the dial ([faceScale]).
     */
    val NORMAL_TIMESTEPS = intArrayOf(999, 973, 946, 916, 885, 851, 815, 776, 733, 687, 637, 582, 523, 460, 394, 327, 261, 200, 146, 101, 66, 41, 24, 13, 7, 3, 1, 0)
    val NORMAL_SIGMAS = floatArrayOf(
        14.614646911621094f, 12.525238990783691f, 10.697286605834961f, 9.102936744689941f, 7.716763496398926f,
        6.515603065490723f, 5.478401184082031f, 4.5860676765441895f, 3.82133150100708f, 3.1686110496520996f,
        2.6138854026794434f, 2.144573926925659f, 1.7494231462478638f, 1.4183982610702515f, 1.142581582069397f,
        0.9140765070915222f, 0.7259169220924377f, 0.5719829201698303f, 0.44692090153694153f, 0.3460693061351776f,
        0.26538920402526855f, 0.20139986276626587f, 0.15111851692199707f, 0.11200513690710068f, 0.08191104978322983f,
        0.05903192237019539f, 0.041864555329084396f, 0.029167532920837402f, 0.0f,
    )
    const val NORMAL_START = 3
    const val CFG = 7f

    /** The IP-Adapter's scale for the dial: at Like the photo 1.0, at Like the words 0.5 (tried on the Mac). */
    fun faceScale(dial: Float) = 1f - 0.5f * dial.coerceIn(0f, 1f)

    /** How many UNet steps the normal model takes. */
    val NORMAL_STEPS: Int get() = NORMAL_TIMESTEPS.size - NORMAL_START

    private fun alphaOf(sigma: Float) = 1f / sqrt(sigma * sigma + 1f)

    /** The canvas's latent noised to the first step: VAE_SCALE·(mean + std·vaeEps), then α·x + σ·noise at its sigma. */
    fun normalStart(mean: FloatArray, std: FloatArray, vaeEps: FloatArray, noise: FloatArray): FloatArray {
        val sigma = NORMAL_SIGMAS[NORMAL_START]
        val a = alphaOf(sigma)
        val s = sigma * a
        return FloatArray(LATENT) { i -> a * (VAE_SCALE * (mean[i] + std[i] * vaeEps[i])) + s * noise[i] }
    }

    /**
     * DPM++ 2M, one step: [k] counts from 0 at [NORMAL_START]; [eps] the guided noise; [prevX0] the clean latent the step
     * before pointed to (null at the first, which is first order); the last step (sigma 0) gives the clean latent.
     * Returns the next latent and this step's clean latent.
     */
    fun dpmStep(x: FloatArray, k: Int, eps: FloatArray, prevX0: FloatArray?): Pair<FloatArray, FloatArray> {
        val i = NORMAL_START + k
        val sc = NORMAL_SIGMAS[i]
        val sn = NORMAL_SIGMAS[i + 1]
        val ac = alphaOf(sc).toDouble()
        val scc = sc * ac
        val x0 = FloatArray(LATENT) { j -> ((x[j] - scc * eps[j]) / ac).toFloat() }
        if (sn == 0f) return x0 to x0
        val an = alphaOf(sn).toDouble()
        val snn = sn * an
        val lt = kotlin.math.ln(an) - kotlin.math.ln(snn)
        val ls = kotlin.math.ln(ac) - kotlin.math.ln(scc)
        val h = lt - ls
        val e = kotlin.math.exp(-h) - 1
        val ratio = snn / scc
        val next = if (prevX0 == null || k == 0) FloatArray(LATENT) { j -> (ratio * x[j] - an * e * x0[j]).toFloat() } else {
            val sp = NORMAL_SIGMAS[i - 1]
            val ap = alphaOf(sp).toDouble()
            val l1 = kotlin.math.ln(ap) - kotlin.math.ln(sp * ap)
            val r0 = (ls - l1) / h
            FloatArray(LATENT) { j ->
                val d1 = (x0[j] - prevX0[j]) / r0
                (ratio * x[j] - an * e * x0[j] - 0.5 * an * e * d1).toFloat()
            }
        }
        return next to x0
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
