package com.chencohen.ptt.face

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The portrait's two inputs, made from the head cut out of the photo (FaceMaker.prepare): the passport canvas (the head
 * on plain grey with a simple neck and t-shirt, where img2img starts) and the identity reference (the head alone, for
 * the IP-Adapter). tools/face/sd/canvas.py, which the tested portraits came from, line by line.
 */
internal object PortraitCanvas {
    private const val S = PortraitSteps.SIDE
    private val BG = Color.rgb(222, 223, 226)
    private val REF_BG = Color.rgb(215, 215, 218)
    private val SHIRT = Color.rgb(88, 100, 118)
    /** The canvas: the face's box this tall, its centre this far down (and in the middle across). */
    private const val F = 190f
    private const val CY = 250f
    /** The head's longer side before it is placed. */
    private const val HEAD_MAX = 330f

    /**
     * Where the face is in the cut-out: its outline's points ([outline], ML Kit's FACE contour, forehead to chin as Face
     * Mesh's oval is), the eyes' outer corners, the chin, and the jaw's corners.
     */
    class Points(val outline: List<PointF>, val eyeLeft: PointF, val eyeRight: PointF, val chin: PointF, val jawLeft: PointF, val jawRight: PointF) {
        fun map(k: Float, tx: Float, ty: Float): Points {
            fun m(p: PointF) = PointF(p.x * k + tx, p.y * k + ty)
            return Points(outline.map(::m), m(eyeLeft), m(eyeRight), m(chin), m(jawLeft), m(jawRight))
        }

        val box: RectF get() = RectF(outline.minOf { it.x }, outline.minOf { it.y }, outline.maxOf { it.x }, outline.maxOf { it.y })

        companion object {
            /** From ML Kit's outlines of the face and the eyes; null without them. */
            fun of(face: List<PointF>, leftEye: List<PointF>, rightEye: List<PointF>): Points? {
                if (face.size < 10 || leftEye.size < 4 || rightEye.size < 4) return null
                val eyes = leftEye + rightEye
                val eyeLeft = eyes.minBy { it.x }
                val eyeRight = eyes.maxBy { it.x }
                val chin = face.maxBy { it.y }
                // The jaw's corners: the outline's points at three quarters of the way from the eyes to the chin.
                val y = (eyeLeft.y + eyeRight.y) / 2 + 0.75f * (chin.y - (eyeLeft.y + eyeRight.y) / 2)
                val left = face.filter { it.x < chin.x }.minByOrNull { kotlin.math.abs(it.y - y) } ?: return null
                val right = face.filter { it.x > chin.x }.minByOrNull { kotlin.math.abs(it.y - y) } ?: return null
                return Points(face, eyeLeft, eyeRight, chin, left, right)
            }
        }
    }

    /** Where [points]' face is put on the canvas (the drawing keeps it there): F tall, its middle at (S / 2, CY). */
    fun placed(points: Points): RectF {
        val b = points.box
        val w = b.width() * F / b.height()
        return RectF(S / 2f - w / 2, CY - F / 2, S / 2f + w / 2, CY + F / 2)
    }

    /** The passport canvas, [S]² pixels (0xFFRRGGBB). [head] is the cut-out with its mask in its alpha. */
    fun canvas(head: Bitmap, points: Points): IntArray {
        val (hi, ph) = headIn(head, points)
        val gm = silhouette(hi, ph)
        // The head placed: the face's box F tall, its centre at (256, CY).
        val b = ph.box
        val k = F / b.height()
        val tx = S / 2f - b.centerX() * k
        val ty = CY - b.centerY() * k
        val placed = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        Canvas(placed).apply {
            drawColor(Color.WHITE)
            drawBitmap(hi, Matrix().apply { postScale(k, k); postTranslate(tx, ty) }, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val a = pixels(placed)
        placed.recycle()
        hi.recycle()
        val maskMoved = moveMask(gm, k, tx, ty)
        val p2 = ph.map(k, tx, ty)
        val skin = skin(a, p2)
        val neck = Color.rgb((Color.red(skin) * 0.85f).toInt(), (Color.green(skin) * 0.85f).toInt(), (Color.blue(skin) * 0.85f).toInt())
        val chin = p2.chin.y
        val jw = p2.jawRight.x - p2.jawLeft.x
        val c = S / 2f
        val hw = 0.3f * jw
        val sy = chin + 0.26f * F
        val back = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        Canvas(back).apply {
            drawColor(BG)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = neck
            drawRect(c - hw, chin - 0.25f * F, c + hw, sy + 0.2f * F, paint)
            paint.color = SHIRT
            drawRoundRect(RectF(c - 1.05f * F, sy, c + 1.05f * F, S + 200f), 0.45f * F, 0.45f * F, paint)
            paint.color = neck
            drawArc(RectF(c - hw * 1.25f, sy - 0.18f * F, c + hw * 1.25f, sy + 0.22f * F), 0f, 180f, true, paint)
        }
        val g = blurRgb(pixels(back), 3f)
        back.recycle()
        // The head over it: its mask made firm, pulled in 3 px and softened.
        val firm = BooleanArray(S * S) { maskMoved[it] > 200f / 255f }
        val inner = erodeSquare(firm, 3)
        val soft = PortraitMatte.gaussian(FloatArray(S * S) { if (inner[it]) 1f else 0f }, S, 1.5f)
        return IntArray(S * S) { i -> mix(g[i], a[i], soft[i]) }
    }

    /** The identity reference, [S]² pixels: the head on light grey, square around it, a skin-coloured neck under the chin. */
    fun reference(head: Bitmap, points: Points): IntArray {
        val alpha = alphaOf(head)
        val box = boxOf(alpha, head.width, head.height)
        val cx = box.centerX()
        val cy = box.centerY()
        val half = max(box.width(), box.height()) * 1.04f / 2
        val k = S / (2 * half)
        val tx = -(cx - half) * k
        val ty = -(cy - half) * k
        val out = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            drawColor(REF_BG)
            drawBitmap(head, Matrix().apply { postScale(k, k); postTranslate(tx, ty) }, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val ra = pixels(out)
        out.recycle()
        val r = points.map(k, tx, ty)
        // Under the chin the grey (and a light rim of the cut-out) reads as a white collar: a neck goes there.
        val skin = skin(ra, r)
        val neckColor = Color.rgb((Color.red(skin) * 0.82f).toInt(), (Color.green(skin) * 0.82f).toInt(), (Color.blue(skin) * 0.82f).toInt())
        val bgLike = BooleanArray(S * S) { i ->
            val p = ra[i]
            val near = maxOf(kotlin.math.abs(Color.red(p) - 215), kotlin.math.abs(Color.green(p) - 215), kotlin.math.abs(Color.blue(p) - 218)) < 12
            near || minOf(Color.red(p), Color.green(p), Color.blue(p)) > 200
        }
        val grown = dilateSquare(bgLike, 2)
        val limit = r.chin.y - 0.03f * S
        val neck = PortraitMatte.gaussian(neckShape(r, 0.6f), S, 4f)
        return IntArray(S * S) { i ->
            val y = i / S
            val w = if (grown[i] && y > limit) neck[i] else 0f
            mix(ra[i], neckColor, w)
        }
    }

    /** The head scaled so its longer side is [HEAD_MAX], centred on white, and its points. */
    private fun headIn(head: Bitmap, points: Points): Pair<Bitmap, Points> {
        val box = boxOf(alphaOf(head), head.width, head.height)
        val sc = HEAD_MAX / max(box.width(), box.height())
        val w = (box.width() * sc).roundToInt()
        val h = (box.height() * sc).roundToInt()
        val x = (S - w) / 2f
        val y = (S - h) / 2f
        val out = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            drawColor(Color.WHITE)
            drawBitmap(head, Matrix().apply { postTranslate(-box.left, -box.top); postScale(sc, sc); postTranslate(x, y) }, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return out to points.map(sc, x - box.left * sc, y - box.top * sc)
    }

    /** The head's mask in [hi]: what isn't white, grown 7 px, nothing far below the chin, a neck stub, the biggest piece, softened. */
    private fun silhouette(hi: Bitmap, p: Points): FloatArray {
        val px = pixels(hi)
        val nonWhite = BooleanArray(S * S) { i -> val c = px[i]; minOf(Color.red(c), Color.green(c), Color.blue(c)) < 240 }
        val sil = dilateSquare(nonWhite, 7)
        val cut = p.chin.y + 0.45f * (p.jawRight.x - p.jawLeft.x)
        val stub = neckShape(p, 0.05f)
        val head = BooleanArray(S * S) { i -> (sil[i] && i / S <= cut) || stub[i] > 0.5f }
        val (labels, sizes) = PortraitMatte.pieces(head, S)
        val keep = if (sizes.size > 1) sizes.indices.maxBy { sizes[it] } + 1 else 1
        return PortraitMatte.gaussian(FloatArray(S * S) { if (labels[it] == keep) 1f else 0f }, S, 4f)
    }

    /** A neck under the chin, 0.6 of the jaw wide, [kk] of the eyes-to-chin length long, rounded at its end (0/1). */
    private fun neckShape(p: Points, kk: Float): FloatArray {
        val eyeY = (p.eyeLeft.y + p.eyeRight.y) / 2
        val ec = p.chin.y - eyeY
        val hw = 0.3f * (p.jawRight.x - p.jawLeft.x)
        val cx = p.chin.x
        val end = p.chin.y + kk * ec
        val r = min(hw, 0.6f * kk * ec)
        val y0 = min(p.jawLeft.y, p.jawRight.y)
        val bmp = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply {
            val paint = Paint().apply { color = Color.WHITE }
            drawRect(cx - hw, y0, cx + hw, end - r, paint)
            drawOval(RectF(cx - hw, end - 2 * r, cx + hw, end), paint)
        }
        val px = pixels(bmp)
        bmp.recycle()
        return FloatArray(S * S) { (px[it] ushr 24) / 255f }
    }

    /** The face's middle colour: the median of what's inside its outline and isn't near white. */
    private fun skin(a: IntArray, p: Points): Int {
        val bmp = Bitmap.createBitmap(S, S, Bitmap.Config.ALPHA_8)
        Canvas(bmp).drawPath(android.graphics.Path().apply {
            val hull = hull(p.outline)
            moveTo(hull[0].x, hull[0].y)
            for (q in hull.drop(1)) lineTo(q.x, q.y)
            close()
        }, Paint().apply { color = Color.WHITE })
        val inside = IntArray(S * S).also { bmp.getPixels(it, 0, S, 0, 0, S, S) }
        bmp.recycle()
        val r = ArrayList<Int>(); val g = ArrayList<Int>(); val b = ArrayList<Int>()
        for (i in a.indices) {
            if ((inside[i] ushr 24) == 0) continue
            val c = a[i]
            if (minOf(Color.red(c), Color.green(c), Color.blue(c)) >= 230) continue
            r.add(Color.red(c)); g.add(Color.green(c)); b.add(Color.blue(c))
        }
        if (r.isEmpty()) return Color.rgb(200, 160, 140)
        fun median(v: ArrayList<Int>) = v.sorted()[v.size / 2]
        return Color.rgb(median(r), median(g), median(b))
    }

    /** The convex hull (Andrew's monotone chain). */
    private fun hull(points: List<PointF>): List<PointF> {
        val p = points.sortedWith(compareBy({ it.x }, { it.y }))
        if (p.size < 3) return p
        fun cross(o: PointF, a: PointF, b: PointF) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
        val lower = ArrayList<PointF>()
        for (q in p) { while (lower.size >= 2 && cross(lower[lower.size - 2], lower.last(), q) <= 0) lower.removeAt(lower.size - 1); lower.add(q) }
        val upper = ArrayList<PointF>()
        for (q in p.reversed()) { while (upper.size >= 2 && cross(upper[upper.size - 2], upper.last(), q) <= 0) upper.removeAt(upper.size - 1); upper.add(q) }
        return lower.dropLast(1) + upper.dropLast(1)
    }

    private fun moveMask(m: FloatArray, k: Float, tx: Float, ty: Float): FloatArray {
        val src = Bitmap.createBitmap(IntArray(S * S) { (((m[it] * 255).roundToInt().coerceIn(0, 255)) shl 24) or 0xffffff }, S, S, Bitmap.Config.ARGB_8888)
        val out = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, Matrix().apply { postScale(k, k); postTranslate(tx, ty) }, Paint(Paint.FILTER_BITMAP_FLAG))
        src.recycle()
        val px = pixels(out)
        out.recycle()
        return FloatArray(S * S) { (px[it] ushr 24) / 255f }
    }

    private fun pixels(b: Bitmap): IntArray = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    private fun alphaOf(b: Bitmap): IntArray = pixels(b).map { it ushr 24 }.toIntArray()

    /** The box of what is more than 30/255 opaque. */
    private fun boxOf(alpha: IntArray, w: Int, h: Int): RectF {
        var x0 = w; var y0 = h; var x1 = 0; var y1 = 0
        for (y in 0 until h) for (x in 0 until w) if (alpha[y * w + x] > 30) {
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
        }
        if (x1 < x0) return RectF(0f, 0f, w.toFloat(), h.toFloat())
        return RectF(x0.toFloat(), y0.toFloat(), (x1 + 1).toFloat(), (y1 + 1).toFloat())
    }

    /** A square max filter of radius [r] (PIL's MaxFilter(2r + 1)). */
    private fun dilateSquare(m: BooleanArray, r: Int): BooleanArray {
        val h = BooleanArray(m.size)
        for (y in 0 until S) for (x in 0 until S) {
            var any = false
            for (t in max(0, x - r)..min(S - 1, x + r)) if (m[y * S + t]) { any = true; break }
            h[y * S + x] = any
        }
        val out = BooleanArray(m.size)
        for (y in 0 until S) for (x in 0 until S) {
            var any = false
            for (t in max(0, y - r)..min(S - 1, y + r)) if (h[t * S + x]) { any = true; break }
            out[y * S + x] = any
        }
        return out
    }

    /** A square min filter of radius [r]. */
    private fun erodeSquare(m: BooleanArray, r: Int): BooleanArray {
        val inv = dilateSquare(BooleanArray(m.size) { !m[it] }, r)
        return BooleanArray(m.size) { !inv[it] }
    }

    private fun blurRgb(px: IntArray, sigma: Float): IntArray {
        val ch = (0 until 3).map { c -> PortraitMatte.gaussian(FloatArray(px.size) { ((px[it] ushr (16 - 8 * c)) and 0xff).toFloat() }, S, sigma) }
        return IntArray(px.size) { i -> Color.rgb(ch[0][i].roundToInt().coerceIn(0, 255), ch[1][i].roundToInt().coerceIn(0, 255), ch[2][i].roundToInt().coerceIn(0, 255)) }
    }

    /** [under] with [over] laid on it at [w] (0..1). */
    private fun mix(under: Int, over: Int, w: Float): Int {
        if (w <= 0f) return under or (0xff shl 24)
        if (w >= 1f) return over or (0xff shl 24)
        fun c(s: Int) = (((under ushr s) and 0xff) * (1 - w) + ((over ushr s) and 0xff) * w).roundToInt().coerceIn(0, 255)
        return (0xff shl 24) or (c(16) shl 16) or (c(8) shl 8) or c(0)
    }
}
