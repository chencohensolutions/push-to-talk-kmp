package com.chencohen.ptt.face

import kotlin.math.exp

/**
 * The portrait cut out of its background and framed (2026-12-14, hen: "the background should be transparent, it should
 * be zoomed a little, more face, less shoulders, don't crop the face or the top of the hair"; "it looks that its not
 * blending good enough"): MODNet's alpha, held to the selfie segmenter's person and to its biggest piece, the plain
 * background un-mixed from the edge's colours, then placed so the face is [FACE] of the square, centred on the face,
 * the top of the hair [TOP] down. tools/face/sd/litert_pipeline.py's post() (scipy there), here in plain loops.
 */
object PortraitMatte {
    /** The face's height in the square. */
    const val FACE = 0.52f
    /** Where the top of the hair is, from the square's top. */
    const val TOP = 0.05f

    /** The cut-out: [pixels] ARGB (side × side), and where the square goes: out = in × [scale] + ([dx], [dy]). */
    class Cut(val pixels: IntArray, val scale: Float, val dx: Float, val dy: Float)

    /**
     * [rgb] the generated portrait (0xRRGGBB, [side]²), [alpha] MODNet's (0..1), [person] the selfie segmenter's
     * (0..1), [faceTop]..[faceBottom] and [faceLeft]..[faceRight] the face found in the portrait (its landmarks' box).
     */
    fun cut(
        rgb: IntArray, alpha: FloatArray, person: FloatArray, side: Int,
        faceLeft: Float, faceTop: Float, faceRight: Float, faceBottom: Float,
    ): Cut {
        val n = side * side
        // Faint alpha goes; only near the person (dilated 6 px, softened).
        val near = BooleanArray(n) { person[it] > 0.5f }
        val gate = gaussian(dilate(near, side, 6).let { m -> FloatArray(n) { if (m[it]) 1f else 0f } }, side, 2f)
        val al = FloatArray(n) { ((alpha[it] - 0.06f) / 0.9f).coerceIn(0f, 1f) * gate[it] }
        // Only the biggest piece (and 3 px around it): a stray strand or blob beside the head goes.
        val (labels, sizes) = pieces(BooleanArray(n) { al[it] > 0.5f }, side)
        if (sizes.size > 1) {
            val biggest = sizes.indices.maxBy { sizes[it] } + 1
            val keep = dilate(BooleanArray(n) { labels[it] == biggest }, side, 3)
            for (i in 0 until n) if (!keep[i]) al[i] = 0f
        }
        // The background, a smooth fit to the top and the upper sides, taken out of the half-see-through edge.
        val bg = background(rgb, side)
        val out = IntArray(n)
        for (i in 0 until n) {
            val a = al[i]
            val p = rgb[i]
            var r = (p ushr 16) and 0xff
            var g = (p ushr 8) and 0xff
            var b = p and 0xff
            if (a < 0.999f) {
                val k = a.coerceIn(0.15f, 1f)
                fun unmix(v: Int, c: Int) = ((v - (1 - k) * bg[3 * i + c]) / k).coerceIn(0f, 255f).toInt()
                r = unmix(r, 0); g = unmix(g, 1); b = unmix(b, 2)
            }
            out[i] = ((a * 255f).toInt().coerceIn(0, 255) shl 24) or (r shl 16) or (g shl 8) or b
        }
        // Framing: the face [FACE] of the square, centred on it; the hair's top [TOP] down.
        val scale = FACE * side / (faceBottom - faceTop)
        var top = 0
        search@ for (y in 0 until side) for (x in 0 until side) if (al[y * side + x] * 255f > 25f) { top = y; break@search }
        val dx = side / 2f - (faceLeft + faceRight) / 2f * scale
        val dy = TOP * side - top * scale
        return Cut(out, scale, dx, dy)
    }

    /** [mask] grown by [times] steps to the 4 neighbours (scipy's binary_dilation with its default cross). */
    internal fun dilate(mask: BooleanArray, side: Int, times: Int): BooleanArray {
        var a = mask
        repeat(times) {
            val b = a.copyOf()
            for (y in 0 until side) for (x in 0 until side) {
                val i = y * side + x
                if (a[i]) continue
                if ((x > 0 && a[i - 1]) || (x < side - 1 && a[i + 1]) || (y > 0 && a[i - side]) || (y < side - 1 && a[i + side])) b[i] = true
            }
            a = b
        }
        return a
    }

    /** A gaussian blur of [sigma] px (to 4 sigma, mirrored at the edges as scipy's "reflect"). */
    internal fun gaussian(v: FloatArray, side: Int, sigma: Float): FloatArray {
        val r = (4 * sigma + 0.5f).toInt()
        val k = FloatArray(2 * r + 1) { exp(-((it - r) * (it - r)) / (2 * sigma * sigma)) }
        val sum = k.sum()
        for (i in k.indices) k[i] /= sum
        fun at(i: Int): Int {
            var j = i
            while (j < 0 || j >= side) j = if (j < 0) -j - 1 else 2 * side - j - 1
            return j
        }
        val h = FloatArray(v.size)
        for (y in 0 until side) for (x in 0 until side) {
            var s = 0f
            for (t in -r..r) s += k[t + r] * v[y * side + at(x + t)]
            h[y * side + x] = s
        }
        val out = FloatArray(v.size)
        for (y in 0 until side) for (x in 0 until side) {
            var s = 0f
            for (t in -r..r) s += k[t + r] * h[at(y + t) * side + x]
            out[y * side + x] = s
        }
        return out
    }

    /** The pieces of [mask] joined by their 4 neighbours: each pixel's piece (1…, 0 outside) and each piece's size. */
    internal fun pieces(mask: BooleanArray, side: Int): Pair<IntArray, List<Int>> {
        val labels = IntArray(mask.size)
        val sizes = ArrayList<Int>()
        val stack = IntArray(mask.size)
        for (start in mask.indices) {
            if (!mask[start] || labels[start] != 0) continue
            val label = sizes.size + 1
            var top = 0
            var count = 0
            stack[top++] = start
            labels[start] = label
            while (top > 0) {
                val i = stack[--top]
                count++
                val x = i % side
                val y = i / side
                for (j in intArrayOf(if (x > 0) i - 1 else -1, if (x < side - 1) i + 1 else -1, if (y > 0) i - side else -1, if (y < side - 1) i + side else -1)) {
                    if (j >= 0 && mask[j] && labels[j] == 0) { labels[j] = label; stack[top++] = j }
                }
            }
            sizes.add(count)
        }
        return labels to sizes
    }

    /**
     * The background behind the person, each pixel's r, g, b: a quadratic in x and y (1, x, y, x², y², xy) fitted to the
     * top 8 rows and the 8 columns at each side down to 55% of the height, where there is only background.
     */
    internal fun background(rgb: IntArray, side: Int): FloatArray {
        val rows = (side * 0.55f).toInt()
        fun terms(x: Int, y: Int): DoubleArray {
            val u = x.toDouble() / side
            val v = y.toDouble() / side
            return doubleArrayOf(1.0, u, v, u * u, v * v, u * v)
        }
        val ata = Array(6) { DoubleArray(6) }
        val atb = Array(3) { DoubleArray(6) }
        for (y in 0 until side) for (x in 0 until side) {
            val border = y < 8 || (y < rows && (x < 8 || x >= side - 8))
            if (!border) continue
            val t = terms(x, y)
            val p = rgb[y * side + x]
            val c = doubleArrayOf(((p ushr 16) and 0xff).toDouble(), ((p ushr 8) and 0xff).toDouble(), (p and 0xff).toDouble())
            for (a in 0 until 6) {
                for (b in 0 until 6) ata[a][b] += t[a] * t[b]
                for (ch in 0 until 3) atb[ch][a] += t[a] * c[ch]
            }
        }
        val coef = Array(3) { solve(ata, atb[it]) }
        val out = FloatArray(3 * side * side)
        for (y in 0 until side) for (x in 0 until side) {
            val t = terms(x, y)
            for (ch in 0 until 3) {
                var s = 0.0
                for (a in 0 until 6) s += coef[ch][a] * t[a]
                out[3 * (y * side + x) + ch] = s.toFloat()
            }
        }
        return out
    }

    /** [a] x = [b] by Gaussian elimination with partial pivoting (a 6 × 6 here). */
    internal fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray {
        val n = b.size
        val m = Array(n) { r -> DoubleArray(n + 1) { c -> if (c < n) a[r][c] else b[r] } }
        for (col in 0 until n) {
            val pivot = (col until n).maxBy { kotlin.math.abs(m[it][col]) }
            val t = m[col]; m[col] = m[pivot]; m[pivot] = t
            val d = m[col][col]
            if (d == 0.0) continue
            for (r in 0 until n) {
                if (r == col) continue
                val f = m[r][col] / d
                if (f != 0.0) for (c in col..n) m[r][c] -= f * m[col][c]
            }
        }
        return DoubleArray(n) { r -> if (m[r][r] == 0.0) 0.0 else m[r][n] / m[r][r] }
    }
}
