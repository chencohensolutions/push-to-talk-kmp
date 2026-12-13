package com.chencohen.ptt.face

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceContour


/** Where the face's parts are (in the crop's pixels): the mouth's outline, each eye's and each brow's. */
class Landmarks internal constructor(
    internal val upperLip: List<Pair<Float, Float>>,
    internal val lowerLip: List<Pair<Float, Float>>,
    /** The lips' inner edges: where the mouth opens. */
    internal val upperInner: List<Pair<Float, Float>>,
    internal val lowerInner: List<Pair<Float, Float>>,
    internal val leftEye: List<Pair<Float, Float>>,
    internal val rightEye: List<Pair<Float, Float>>,
    internal val leftBrow: List<Pair<Float, Float>>,
    internal val rightBrow: List<Pair<Float, Float>>,
    /** The nose's bridge and bottom, and the face's outline: they stay as the expressions move the rest. */
    internal val nose: List<Pair<Float, Float>> = emptyList(),
    internal val outline: List<Pair<Float, Float>> = emptyList(),
    /** How likely the face already smiles in the photo (ML Kit, 0–1; 0 when it can't tell). */
    internal val smiling: Float = 0f,
) {
    internal fun map(f: (Pair<Float, Float>) -> Pair<Float, Float>) =
        Landmarks(upperLip.map(f), lowerLip.map(f), upperInner.map(f), lowerInner.map(f), leftEye.map(f), rightEye.map(f), leftBrow.map(f), rightBrow.map(f), nose.map(f), outline.map(f), smiling)

    /** The same, for the shared code's FaceMotion. */
    internal fun parts(): FaceParts {
        fun l(v: List<Pair<Float, Float>>) = v.map { Pt(it.first, it.second) }
        return FaceParts(l(upperLip), l(lowerLip), l(upperInner), l(lowerInner), l(leftEye), l(rightEye), l(leftBrow), l(rightBrow), l(nose), l(outline), smiling)
    }

    companion object {
        /** From the shared code's parts (3DDFA_V2's 68 points, HeadShape.partsOf). */
        internal fun of(p: FaceParts): Landmarks {
            fun l(v: List<Pt>) = v.map { it.x to it.y }
            return Landmarks(l(p.upperLip), l(p.lowerLip), l(p.upperInner), l(p.lowerInner), l(p.leftEye), l(p.rightEye), l(p.leftBrow), l(p.rightBrow), l(p.nose), l(p.outline), p.smiling)
        }

        internal fun of(face: Face): Landmarks? {
            fun c(type: Int) = face.getContour(type)?.points?.map { it.x to it.y }.orEmpty()
            val marks = Landmarks(
                c(FaceContour.UPPER_LIP_TOP), c(FaceContour.LOWER_LIP_BOTTOM),
                c(FaceContour.UPPER_LIP_BOTTOM), c(FaceContour.LOWER_LIP_TOP),
                c(FaceContour.LEFT_EYE), c(FaceContour.RIGHT_EYE),
                c(FaceContour.LEFT_EYEBROW_TOP), c(FaceContour.RIGHT_EYEBROW_TOP),
                c(FaceContour.NOSE_BRIDGE) + c(FaceContour.NOSE_BOTTOM), c(FaceContour.FACE),
                face.smilingProbability ?: 0f,
            )
            val ok = marks.upperLip.size >= 5 && marks.lowerLip.size >= 5 && marks.upperInner.size >= 3 && marks.lowerInner.size >= 3 && marks.leftEye.size >= 8 && marks.rightEye.size >= 8 &&
                marks.leftBrow.size >= 3 && marks.rightBrow.size >= 3
            return marks.takeIf { ok }
        }
    }
}

/** A face's expressions, made on the phone with nothing learned (the motion itself is the shared FaceMotion). */
internal object Expressions {
    /**
     * The photo's head ([crop], with the person's outline in its alpha) with the face moved into [e] (FaceMotion,
     * 2026-12-07, hen: "use better approach"; as cartoon-avatar work does, the expression is made on the real face and
     * the drawing comes after, so the style redraws the new mouth, cheeks and eyes): an open mouth's inside and the top
     * teeth, and a shut eye's lid, are painted on the photo too. Null: nothing moves.
     */
    fun onPhoto(crop: IntArray, size: Int, m: Landmarks, e: Expression, strength: Float = FaceMotion.CARTOON): IntArray? {
        val moves = FaceMotion.moves(m.parts(), e, size, strength)
        if (moves.isEmpty()) return null
        val warped = FaceMotion.warp(crop, size, moves)
        val bitmap = Bitmap.createBitmap(warped, size, size, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(bitmap)
        val parts = m.parts()
        val all = parts.upperLip + parts.lowerLip
        val mw = (all.maxOf { it.x } - all.minOf { it.x }).coerceAtLeast(4f)
        fun moved(p: Pt) = FaceMotion.moved(moves, p)
        val top = parts.upperInner.sortedBy { it.x }.map(::moved)
        val bottom = parts.lowerInner.sortedBy { it.x }.map(::moved)
        val gap = if (top.isNotEmpty() && bottom.isNotEmpty()) bottom.map { it.y }.average() - top.map { it.y }.average() else 0.0
        if ((e == Expression.LAUGH || e == Expression.SURPRISED) && gap > 0.06 * mw) {
            // The mouth's inside, between the lips where they are now (keeping the photo's alpha: inside the person).
            val path = Path().apply {
                moveTo(top.first().x, top.first().y)
                top.drop(1).forEach { lineTo(it.x, it.y) }
                bottom.reversed().forEach { lineTo(it.x, it.y) }
                close()
            }
            val inside = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(70, 22, 26) }
            canvas.drawPath(path, inside)
            if (e == Expression.LAUGH) {
                // The top teeth, under the upper lip.
                canvas.save()
                canvas.clipPath(path)
                val teeth = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(246, 244, 238) }
                canvas.drawRect(top.first().x, top.minOf { it.y } - 2f, top.last().x, top.maxOf { it.y } + 0.1f * mw, teeth)
                // A soft tongue at the bottom.
                val tongue = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(196, 84, 92) }
                val by = bottom.maxOf { it.y }
                canvas.drawOval(RectF(bottom.first().x + 0.2f * mw, by - 0.12f * mw, bottom.last().x - 0.2f * mw, by + 0.08f * mw), tongue)
                canvas.restore()
            }
        }
        if (e == Expression.WINK) {
            // The shut eye: the skin under it over the eye, softly, and the lid's line.
            val eye = listOf(parts.leftEye, parts.rightEye).maxBy { v -> v.sumOf { it.x.toDouble() } }.map(::moved)
            val cx = eye.map { it.x }.average().toFloat()
            val cy = eye.map { it.y }.average().toFloat()
            val w = eye.maxOf { it.x } - eye.minOf { it.x }
            val h = (eye.maxOf { it.y } - eye.minOf { it.y }).coerceAtLeast(2f)
            val skin = average(bitmap, cx, eye.maxOf { it.y } + h * 1.6f, w * 0.2f)
            val cover = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = skin
                maskFilter = android.graphics.BlurMaskFilter(w * 0.06f, android.graphics.BlurMaskFilter.Blur.NORMAL)
            }
            canvas.drawOval(RectF(cx - w * 0.6f, cy - h * 1.1f, cx + w * 0.6f, cy + h * 0.9f), cover)
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(40, 28, 26)
                style = Paint.Style.STROKE; strokeWidth = (w * 0.09f).coerceAtLeast(2f); strokeCap = Paint.Cap.ROUND
            }
            canvas.drawPath(Path().apply { moveTo(cx - w * 0.55f, cy); quadTo(cx, cy + w * 0.3f, cx + w * 0.55f, cy) }, line)
        }
        val out = IntArray(size * size)
        bitmap.getPixels(out, 0, size, 0, 0, size, size)
        // The painting kept inside the person: the warped outline's alpha.
        for (i in out.indices) out[i] = (out[i] and 0x00ffffff) or (warped[i] and 0xff000000.toInt())
        bitmap.recycle()
        return out
    }

    /** The average colour around ([cx], [cy]) within [r]: the skin under an eye. */
    private fun average(b: Bitmap, cx: Float, cy: Float, r: Float): Int {
        var red = 0L; var green = 0L; var blue = 0L; var n = 0
        val ri = r.toInt().coerceAtLeast(1)
        for (dy in -ri..ri) for (dx in -ri..ri) {
            val x = (cx + dx).toInt(); val y = (cy + dy).toInt()
            if (x !in 0 until b.width || y !in 0 until b.height) continue
            val c = b.getPixel(x, y)
            if (Color.alpha(c) < 230) continue
            red += Color.red(c); green += Color.green(c); blue += Color.blue(c); n++
        }
        return if (n == 0) Color.rgb(230, 190, 170) else Color.rgb((red / n).toInt(), (green / n).toInt(), (blue / n).toInt())
    }

}
