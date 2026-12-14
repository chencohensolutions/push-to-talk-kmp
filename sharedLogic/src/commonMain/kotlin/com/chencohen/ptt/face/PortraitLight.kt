package com.chencohen.ptt.face

import kotlin.math.ln
import kotlin.math.pow

/**
 * Even light on the head before the portrait is drawn (2026-12-14, hen: "it looks a bit better with light, can you
 * make the lightning even on all images?"). The drawing keeps the photo's light: a dim selfie came out dim and soft, a
 * lamp from the side left half the face dark. Three steps, measured on the face's skin (its outline, its darkest 40%
 * left out: eyes, brows, beard):
 *  - shadows: the skin's brightness, smoothed far wider than any feature, is evened out (most of the way, never more
 *    than [MOST_GAIN] brighter or darker), so a side light becomes front light and the features stay;
 *  - exposure: a gain and a gamma that bring the skin's middle brightness to [TARGET] (a very dark photo only most of
 *    the way);
 *  - colour cast: the skin's colour moved [UNCAST] of the way toward a usual skin balance, at most [MOST_CAST] a
 *    channel, and never past [WARM_G] green and [WARM_B] blue to its red, so a blue evening or a yellow lamp is partly
 *    taken out and the person's own skin tone stays.
 * Gentler since the concert selfies (2026-12-14, hen: "i think we can do better"): halving a red stage light's cast and
 * flattening it hard made the skin grey-green and blotchy, and the drawing read it as pale skin and grey hair.
 */
object PortraitLight {
    const val TARGET = 0.62f
    const val MOST_GAIN = 1.5f
    const val MOST_CAST = 0.12f
    /** How much of the shadow is evened out. */
    const val FLATTEN = 0.6f
    /** How much of a colour cast is taken out. */
    const val UNCAST = 0.35f
    /** Skin stays warm: its green at most this much of its red, its blue at most [WARM_B]. */
    const val WARM_G = 0.85f
    const val WARM_B = 0.75f
    /** A usual skin's green and blue against its red. */
    const val SKIN_G = 0.80f
    const val SKIN_B = 0.70f
    private const val GRID = 64

    /** [argb] ([side]², its alpha kept) with even light; [face] marks the face's pixels. */
    fun even(argb: IntArray, side: Int, face: BooleanArray): IntArray {
        val n = side * side
        val r = FloatArray(n); val g = FloatArray(n); val b = FloatArray(n)
        for (i in 0 until n) {
            r[i] = ((argb[i] ushr 16) and 0xff) / 255f; g[i] = ((argb[i] ushr 8) and 0xff) / 255f; b[i] = (argb[i] and 0xff) / 255f
        }
        fun luma(i: Int) = 0.299f * r[i] + 0.587f * g[i] + 0.114f * b[i]
        val skin = skin(face, n) { luma(it) } ?: return argb
        // Shadows: the skin's brightness, smooth, against its middle.
        val middle = median(skin.map { luma(it) })
        val smooth = smoothOver(side, skin) { luma(it) }
        for (i in 0 until n) {
            val gain = (middle / smooth[i].coerceAtLeast(1e-3f)).coerceIn(1 / MOST_GAIN, MOST_GAIN).pow(FLATTEN)
            r[i] *= gain; g[i] *= gain; b[i] *= gain
        }
        // Colour cast, by the skin's middle colour.
        val mr = median(skin.map { r[it] }).coerceAtLeast(1e-3f)
        val mg = median(skin.map { g[it] }).coerceAtLeast(1e-3f)
        val mb = median(skin.map { b[it] }).coerceAtLeast(1e-3f)
        val y = 0.299f * mr + 0.587f * mg + 0.114f * mb
        // The usual balance at the same brightness, then part of the way there, the skin kept warm.
        val unit = y / (0.299f + 0.587f * SKIN_G + 0.114f * SKIN_B)
        fun toward(have: Float, want: Float) = (1 + ((want / have) - 1) * UNCAST).coerceIn(1 - MOST_CAST, 1 + MOST_CAST)
        var kr = toward(mr, unit)
        var kg = toward(mg, unit * SKIN_G).coerceAtMost(WARM_G * mr * kr / mg).coerceAtLeast(1 - MOST_CAST)
        var kb = toward(mb, unit * SKIN_B).coerceAtMost(WARM_B * mr * kr / mb).coerceAtLeast(1 - MOST_CAST)
        // Exposure: the skin's middle to TARGET, by a gain (at most half again, so highlights don't burn) and a gamma.
        val cast = (0.299f * mr * kr + 0.587f * mg * kg + 0.114f * mb * kb).coerceIn(0.02f, 0.98f)
        val lift = (TARGET / cast).coerceIn(0.85f, 1.5f)
        kr *= lift; kg *= lift; kb *= lift
        val after = (cast * lift).coerceIn(0.02f, 0.98f)
        val gamma = (ln(TARGET) / ln(after)).coerceIn(0.5f, 1.6f)
        val out = IntArray(n)
        for (i in 0 until n) {
            fun c(v: Float) = (v.coerceIn(0f, 1f).pow(gamma) * 255f + 0.5f).toInt().coerceIn(0, 255)
            out[i] = (argb[i] and 0xff000000.toInt()) or (c(r[i] * kr) shl 16) or (c(g[i] * kg) shl 8) or c(b[i] * kb)
        }
        return out
    }

    /** The face's pixels without its darkest 40%; null when there are too few. */
    internal fun skin(face: BooleanArray, n: Int, luma: (Int) -> Float): List<Int>? {
        val inFace = (0 until n).filter { face[it] }
        if (inFace.size < 100) return null
        val cut = inFace.map(luma).sorted()[(inFace.size * 0.4f).toInt()]
        return inFace.filter { luma(it) >= cut }
    }

    internal fun median(v: List<Float>): Float = v.sorted()[v.size / 2]

    /**
     * [value] over [where], averaged in a [GRID]² grid, spread by a wide blur (normalised, so places outside take the
     * nearest skin's value) and read back at every pixel.
     */
    internal fun smoothOver(side: Int, where: List<Int>, value: (Int) -> Float): FloatArray {
        val sum = FloatArray(GRID * GRID); val weight = FloatArray(GRID * GRID)
        for (i in where) {
            val gx = (i % side) * GRID / side; val gy = (i / side) * GRID / side
            sum[gy * GRID + gx] += value(i); weight[gy * GRID + gx] += 1f
        }
        // The face is about a third of the crop: a blur of a sixth of the face keeps its features out of the light.
        val sigma = GRID / 14f
        val s = PortraitMatte.gaussian(sum, GRID, sigma)
        val w = PortraitMatte.gaussian(weight, GRID, sigma)
        // Far from the face the weights vanish: a much wider blur fills there.
        val s2 = PortraitMatte.gaussian(sum, GRID, sigma * 4); val w2 = PortraitMatte.gaussian(weight, GRID, sigma * 4)
        val grid = FloatArray(GRID * GRID) { k ->
            val near = (w[k] * 50f).coerceIn(0f, 1f)
            val a = if (w[k] > 1e-6f) s[k] / w[k] else 0f
            val bb = if (w2[k] > 1e-9f) s2[k] / w2[k] else 0f
            a * near + bb * (1 - near)
        }
        val out = FloatArray(side * side)
        for (y in 0 until side) for (x in 0 until side) {
            val fx = ((x + 0.5f) * GRID / side - 0.5f).coerceIn(0f, GRID - 1f)
            val fy = ((y + 0.5f) * GRID / side - 0.5f).coerceIn(0f, GRID - 1f)
            val x0 = fx.toInt(); val y0 = fy.toInt()
            val x1 = (x0 + 1).coerceAtMost(GRID - 1); val y1 = (y0 + 1).coerceAtMost(GRID - 1)
            val tx = fx - x0; val ty = fy - y0
            out[y * side + x] = (grid[y0 * GRID + x0] * (1 - tx) + grid[y0 * GRID + x1] * tx) * (1 - ty) +
                (grid[y1 * GRID + x0] * (1 - tx) + grid[y1 * GRID + x1] * tx) * ty
        }
        return out
    }

    /** The pixels inside [xs], [ys] (a closed outline, in order), in a [side]² square. */
    fun inside(xs: FloatArray, ys: FloatArray, side: Int): BooleanArray {
        val out = BooleanArray(side * side)
        val m = xs.size
        for (y in 0 until side) {
            val py = y + 0.5f
            val cross = ArrayList<Float>()
            for (i in 0 until m) {
                val j = (i + 1) % m
                if ((ys[i] <= py) != (ys[j] <= py)) cross += xs[i] + (py - ys[i]) / (ys[j] - ys[i]) * (xs[j] - xs[i])
            }
            cross.sort()
            var k = 0
            while (k + 1 < cross.size) {
                val from = (cross[k] - 0.5f).toInt().coerceAtLeast(0); val to = (cross[k + 1] - 0.5f).toInt().coerceAtMost(side - 1)
                for (x in from..to) out[y * side + x] = true
                k += 2
            }
        }
        return out
    }
}
