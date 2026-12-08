package com.chencohen.ptt.face

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign

/** A point in the picture's pixels. */
data class Pt(val x: Float, val y: Float)

/**
 * The parts of a drawn face, in its picture's pixels (ML Kit's outlines, taken through the same frame as the picture):
 * the lips' outer and inner edges, each eye's outline, each brow's top, the nose and the face's outline. [smiling]: how
 * likely the photo already smiles (0–1).
 */
data class FaceParts(
    val upperLip: List<Pt>,
    val lowerLip: List<Pt>,
    val upperInner: List<Pt>,
    val lowerInner: List<Pt>,
    val leftEye: List<Pt>,
    val rightEye: List<Pt>,
    val leftBrow: List<Pt>,
    val rightBrow: List<Pt>,
    val nose: List<Pt> = emptyList(),
    val outline: List<Pt> = emptyList(),
    val smiling: Float = 0f,
)

/**
 * A face's expressions (2026-12-07, hen: "make the expression of the face more realistic … not just tone it, use better
 * approach … all expressions is poorly"). Each expression moves every point of the lips, lids, brows and cheeks the way
 * the face's muscles move them (FACS action units: the lip corner puller and cheek raiser for a smile, the inner brow
 * raiser and lip corner depressor for sad, and so on), measured in the face's own sizes (the mouth's width, each eye's
 * height, each brow's width), while the nose, the face's outline and the picture's edges stay where they are. A thin-plate
 * spline through all of those points then carries the whole picture along smoothly, as a face's skin moves, instead of
 * a few separate pushes.
 */
object FaceMotion {
    /**
     * How much more than a real face each expression moves (2026-12-07, hen: "it should be exaggerated in a cartoon
     * way"): clear at 26 dp, and the drawing (made after the move) keeps it natural.
     */
    const val CARTOON = 1.6f

    /** The slider's ends for [CARTOON] (2026-12-07, hen: "let me pick the motion in a slider"): about real to very cartoon. */
    const val LEAST = 0.6f
    const val MOST = 2.6f

    /** Each point of [parts] that moves for [e], with where it goes, and the points that stay ([Move.from] == [Move.to]). */
    data class Move(val from: Pt, val to: Pt)

    /**
     * The moves for [e] on a [size] px picture: the face's points (moved or kept) and the picture's edges (kept).
     * [strength] is how many times a real face's motion (the slider, [LEAST] to [MOST]; [CARTOON] by default).
     */
    fun moves(parts: FaceParts, e: Expression, size: Int, strength: Float): List<Move> {
        val out = ArrayList<Move>()
        val all = parts.upperLip + parts.lowerLip
        if (all.isEmpty() || parts.leftEye.isEmpty() || parts.rightEye.isEmpty()) return emptyList()
        val cornerL = all.minBy { it.x }
        val cornerR = all.maxBy { it.x }
        val mw = max(cornerR.x - cornerL.x, 4f)
        val mcx = (cornerL.x + cornerR.x) / 2
        val mcy = (all.minOf { it.y } + all.maxOf { it.y }) / 2
        val eyes = listOf(parts.leftEye, parts.rightEye).sortedBy { it.avg().x }
        val brows = listOf(parts.leftBrow, parts.rightBrow).filter { it.isNotEmpty() }.sortedBy { it.avg().x }
        val faceMid = (eyes[0].avg().x + eyes[1].avg().x) / 2
        val eyeDist = max(eyes[1].avg().x - eyes[0].avg().x, 4f)
        // Less smile where the photo smiles already: what is made is added to what is there.
        val x = strength.coerceIn(LEAST, MOST)
        val more = (1f - 0.6f * parts.smiling.coerceIn(0f, 1f)) * x

        // --- The mouth: each lip point by how far toward a corner it is (t: 0 in the middle, 1 at a corner). ---------
        class Mouth(
            /** The corners up (mouth widths). */
            val lift: Float = 0f,
            /** The corners out (mouth widths; less than 0: pursed in). */
            val widen: Float = 0f,
            /** The lower lip (and the chin under it) down: the mouth opening (mouth widths). */
            val open: Float = 0f,
            /** The upper lip's middle up (mouth widths): the top teeth show. */
            val raise: Float = 0f,
            /** The lower lip's middle up, pressed or pouting (mouth widths). */
            val press: Float = 0f,
        )
        fun mouth(m: Mouth, p: Pt, lower: Boolean): Pt {
            val u = ((p.x - mcx) / (mw / 2)).coerceIn(-1f, 1f)
            val t = abs(u)
            // The corners lead and the middle follows a little: a curve, not a V.
            val dy = -m.lift * mw * t.pow(1.6f) + if (lower) (m.open * mw * (1 - 0.65f * t * t) - m.press * mw * (1 - t * t)) else -m.raise * mw * (1 - t * t)
            val dx = sign(u) * m.widen * mw * t.pow(1.3f)
            return Pt(p.x + dx, p.y + dy)
        }
        // --- The eyes: the upper lid and the lower lid, each by the eye's height. -----------------------------------
        fun lids(eye: List<Pt>, upper: Float, lower: Float, moves: MutableList<Move>) {
            val c = eye.avg()
            val h = max(eye.maxOf { it.y } - eye.minOf { it.y }, 2f)
            val w = max(eye.maxOf { it.x } - eye.minOf { it.x }, 2f)
            for (p in eye) {
                // The lid's middle moves the most, its ends (the eye's corners) not at all.
                val along = 1f - (abs(p.x - c.x) / (w / 2)).coerceIn(0f, 1f).pow(2)
                val dy = if (p.y < c.y) upper * h * along else lower * h * along
                moves += Move(p, Pt(p.x, p.y + dy))
            }
        }
        // --- The brows: [raise] up (brow widths), [inner] the inner end's extra rise (less than 0: drawn down), [knit]
        // the inner end toward the nose. ---------------------------------------------------------------------------
        fun browMove(brow: List<Pt>, raise: Float, inner: Float, knit: Float, moves: MutableList<Move>) {
            val w = max(brow.maxOf { it.x } - brow.minOf { it.x }, 2f)
            val innerX = brow.minBy { abs(it.x - faceMid) }.x
            val outerX = brow.maxBy { abs(it.x - faceMid) }.x
            for (p in brow) {
                val k = 1f - ((p.x - innerX) / (outerX - innerX).let { if (abs(it) < 1f) 1f else it }).coerceIn(0f, 1f)
                val toward = sign(faceMid - p.x)
                moves += Move(p, Pt(p.x + toward * knit * w * k, p.y - raise * w - inner * w * k))
            }
        }
        // --- The cheeks: a point under each eye lifted (eye distances), the cheek raiser of a real smile. ----------
        fun cheeks(up: Float, moves: MutableList<Move>) {
            for (eye in eyes) {
                val c = eye.avg()
                val outward = sign(c.x - faceMid)
                val p = Pt(c.x + outward * 0.12f * eyeDist, c.y + 0.55f * eyeDist)
                moves += Move(p, Pt(p.x + outward * 0.01f * eyeDist, p.y - up * eyeDist))
            }
        }

        val m: Mouth
        var upper = 0f
        var lower = 0f
        var browRaise = 0f
        var browInner = 0f
        var knit = 0f
        var cheek = 0f
        var winkUpper = 0f
        var winkLower = 0f
        when (e) {
            Expression.NEUTRAL -> return emptyList()
            // AU6 + AU12: the corners up and back, the cheeks up, the lower lids up with them.
            Expression.SMILE -> { m = Mouth(lift = 0.11f * more, widen = 0.07f * more, raise = 0.01f); cheek = 0.05f * more; lower = -0.22f * more; upper = 0.04f * more }
            // AU6 + AU12 + AU25/26: as a smile, more, the jaw down and the top teeth showing.
            Expression.LAUGH -> { m = Mouth(lift = 0.13f * more, widen = 0.09f * x, open = 0.2f * x, raise = 0.04f * x); cheek = 0.07f * x; lower = -0.3f * x; upper = 0.12f * x }
            // AU1 + AU4 + AU15: the inner brows up and together, the corners down, the lower lip's middle up a little.
            Expression.SAD -> { m = Mouth(lift = -0.07f * x, widen = -0.02f * x, press = 0.03f * x); browInner = 0.22f * x; knit = 0.05f * x; upper = 0.12f * x }
            // AU1 + AU2 + AU5 + AU26: the brows up, the eyes wide, the jaw dropped, the mouth narrower.
            Expression.SURPRISED -> { m = Mouth(widen = -0.12f * x, open = 0.26f * x); browRaise = 0.2f * x; upper = -0.28f * x; lower = 0.1f * x }
            // A small smile and one eye shut (the shut lid is drawn over it).
            Expression.WINK -> { m = Mouth(lift = 0.07f * more, widen = 0.05f * more); cheek = 0.03f * x; winkUpper = 0.45f; winkLower = -0.3f }
            // AU4 + AU7 + AU23/24: the brows down and together, the lids tightened, the lips pressed.
            Expression.ANGRY -> { m = Mouth(lift = -0.04f * x, widen = -0.04f * x, press = 0.04f * x); browInner = -0.2f * x; knit = 0.1f * x; upper = 0.22f * x; lower = -0.12f * x }
        }
        for (p in parts.upperLip) out += Move(p, mouth(m, p, lower = false))
        for (p in parts.upperInner) out += Move(p, mouth(m, p, lower = false))
        for (p in parts.lowerInner) out += Move(p, mouth(m, p, lower = true))
        for (p in parts.lowerLip) out += Move(p, mouth(m, p, lower = true))
        // The chin follows an open jaw; the rest of the face's outline stays.
        val chinY = parts.outline.maxOfOrNull { it.y } ?: (mcy + mw)
        for (p in parts.outline) {
            val below = ((p.y - mcy) / max(chinY - mcy, 1f)).coerceIn(0f, 1f)
            val near = 1f - (abs(p.x - mcx) / mw).coerceIn(0f, 1f)
            out += Move(p, Pt(p.x, p.y + m.open * 0.8f * mw * below * near))
        }
        if (e == Expression.WINK) {
            lids(eyes[0], 0f, 0f, out)
            lids(eyes[1], winkUpper, winkLower, out)
        } else {
            for (eye in eyes) lids(eye, upper, lower, out)
        }
        for (b in brows) browMove(b, browRaise, browInner, knit, out)
        if (cheek != 0f) cheeks(cheek, out)
        for (p in parts.nose) out += Move(p, p)
        // The picture's edges stay, and the hair with them.
        val n = 6
        for (i in 0..n) {
            val a = size * i / n.toFloat()
            for (p in listOf(Pt(a, 0f), Pt(a, size - 1f), Pt(0f, a), Pt(size - 1f, a))) out += Move(p, p)
        }
        // Points closer than a pixel are one point (a spline through two places at once has no answer).
        return out.distinctBy { (it.from.x.roundToInt() shl 16) + it.from.y.roundToInt() }
    }

    /**
     * [pixels] ([size] square, ARGB) moved by [moves]: a thin-plate spline from where each point goes back to where it
     * was, so each pixel of the result is read from its place in the face as it was (with its alpha).
     */
    fun warp(pixels: IntArray, size: Int, moves: List<Move>): IntArray {
        if (moves.isEmpty()) return pixels.copyOf()
        val back = Tps(moves.map { it.to }, moves.map { it.from })
        val out = IntArray(size * size)
        // Worked out on a grid every few pixels and filled in between: the spline is smooth, so nothing shows.
        val step = 4
        val cells = size / step + 2
        val gx = FloatArray(cells * cells)
        val gy = FloatArray(cells * cells)
        for (j in 0 until cells) for (i in 0 until cells) {
            // Past the edge too (the spline goes on smoothly), so the last cells are spaced like the rest.
            val p = back.map((i * step).toFloat(), (j * step).toFloat())
            gx[j * cells + i] = p.x
            gy[j * cells + i] = p.y
        }
        for (y in 0 until size) {
            val j = y / step
            val fy = (y - j * step) / step.toFloat()
            for (x in 0 until size) {
                val i = x / step
                val fx = (x - i * step) / step.toFloat()
                val a = j * cells + i
                val b = a + 1
                val c = a + cells
                val d = c + 1
                val sx = (gx[a] * (1 - fx) + gx[b] * fx) * (1 - fy) + (gx[c] * (1 - fx) + gx[d] * fx) * fy
                val sy = (gy[a] * (1 - fx) + gy[b] * fx) * (1 - fy) + (gy[c] * (1 - fx) + gy[d] * fx) * fy
                out[y * size + x] = sample(pixels, size, sx, sy)
            }
        }
        return out
    }

    /** Where [p] went, as [moves] say for that point; [p] itself when it isn't one of them. */
    fun moved(moves: List<Move>, p: Pt): Pt = moves.firstOrNull { abs(it.from.x - p.x) < 0.5f && abs(it.from.y - p.y) < 0.5f }?.to ?: p

    private fun sample(p: IntArray, size: Int, x: Float, y: Float): Int {
        if (x < -1f || y < -1f || x > size || y > size) return 0
        val x0 = x.toInt().coerceIn(0, size - 1)
        val y0 = y.toInt().coerceIn(0, size - 1)
        val x1 = (x0 + 1).coerceAtMost(size - 1)
        val y1 = (y0 + 1).coerceAtMost(size - 1)
        val fx = (x - x0).coerceIn(0f, 1f)
        val fy = (y - y0).coerceIn(0f, 1f)
        var r = 0
        for (s in intArrayOf(24, 16, 8, 0)) {
            fun ch(c: Int) = (c ushr s) and 0xff
            val v = ch(p[y0 * size + x0]) * (1 - fx) * (1 - fy) + ch(p[y0 * size + x1]) * fx * (1 - fy) +
                ch(p[y1 * size + x0]) * (1 - fx) * fy + ch(p[y1 * size + x1]) * fx * fy
            r = r or (v.roundToInt().coerceIn(0, 255) shl s)
        }
        return r
    }

    private fun List<Pt>.avg() = Pt(sumOf { it.x.toDouble() }.toFloat() / size, sumOf { it.y.toDouble() }.toFloat() / size)
}

/** A thin-plate spline taking each of [from] to the [to] at the same place, smooth in between. */
class Tps(private val from: List<Pt>, to: List<Pt>) {
    private val n = from.size
    private val wx: DoubleArray
    private val wy: DoubleArray

    init {
        require(n == to.size && n >= 3)
        // [K P; Pᵀ 0] [w; a] = [v; 0], K the spline's kernel between the points (with a touch on the diagonal, so it
        // stays solvable), P each point's 1, x, y.
        val size = n + 3
        val a = Array(size) { DoubleArray(size) }
        for (i in 0 until n) {
            for (j in 0 until n) a[i][j] = kernel(hypot((from[i].x - from[j].x).toDouble(), (from[i].y - from[j].y).toDouble()))
            a[i][i] += 1e-3
            a[i][n] = 1.0; a[i][n + 1] = from[i].x.toDouble(); a[i][n + 2] = from[i].y.toDouble()
            a[n][i] = 1.0; a[n + 1][i] = from[i].x.toDouble(); a[n + 2][i] = from[i].y.toDouble()
        }
        wx = solve(a, DoubleArray(size) { if (it < n) to[it].x.toDouble() else 0.0 })
        wy = solve(a, DoubleArray(size) { if (it < n) to[it].y.toDouble() else 0.0 })
    }

    fun map(x: Float, y: Float): Pt {
        var sx = wx[n] + wx[n + 1] * x + wx[n + 2] * y
        var sy = wy[n] + wy[n + 1] * x + wy[n + 2] * y
        for (i in 0 until n) {
            val k = kernel(hypot((x - from[i].x).toDouble(), (y - from[i].y).toDouble()))
            sx += wx[i] * k
            sy += wy[i] * k
        }
        return Pt(sx.toFloat(), sy.toFloat())
    }

    private fun kernel(r: Double): Double = if (r < 1e-9) 0.0 else r * r * ln(r)

    private companion object {
        /** [a] x = [b] by Gaussian elimination with partial pivoting (a copy: [a] is kept). */
        fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray {
            val m = a.map { it.copyOf() }.toTypedArray()
            val v = b.copyOf()
            val size = v.size
            for (c in 0 until size) {
                var pivot = c
                for (r in c + 1 until size) if (abs(m[r][c]) > abs(m[pivot][c])) pivot = r
                if (abs(m[pivot][c]) < 1e-12) continue
                if (pivot != c) { val t = m[c]; m[c] = m[pivot]; m[pivot] = t; val tv = v[c]; v[c] = v[pivot]; v[pivot] = tv }
                for (r in c + 1 until size) {
                    val f = m[r][c] / m[c][c]
                    if (f == 0.0) continue
                    for (k in c until size) m[r][k] -= f * m[c][k]
                    v[r] -= f * v[c]
                }
            }
            val x = DoubleArray(size)
            for (r in size - 1 downTo 0) {
                var s = v[r]
                for (k in r + 1 until size) s -= m[r][k] * x[k]
                x[r] = if (abs(m[r][r]) < 1e-12) 0.0 else s / m[r][r]
            }
            return x
        }
    }
}
