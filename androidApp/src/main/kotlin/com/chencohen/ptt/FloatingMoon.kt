package com.chencohen.ptt

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import com.chencohen.ptt.talk.live.FaceBar

/**
 * The face bar's menu button as a half moon in the capsule's far end (FaceBar.Moon; 2026-12-10, hen: "make the menu
 * button a bit slimmer with rounded edges"). The view is the far end's square: its centre is the far end's, the face's
 * centre is [FaceBar.Moon.D_DP] back along the axis ([horizontal]: toward the left, else up). The moon's outer edge is
 * a circle of the far end's radius less the gap, its inner edge the face's circle plus the gap; its tips are rounded.
 * A touch inside the face's circle is not its own: it goes on to Push under it.
 */
@SuppressLint("ViewConstructor")
internal class FloatingMoon(context: Context) : View(context) {
    var horizontal = false
        set(v) {
            if (field != v) {
                field = v
                invalidate()
            }
        }

    private val density = context.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2A3432.toInt()
        style = Paint.Style.FILL_AND_STROKE
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 2 * FaceBar.Moon.TIP_DP * density
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFDFE6E4.toInt() }
    private val path = Path()
    private val inner = Path()

    /** The far end's radius less the gap: the face's outer radius (px). */
    private fun radius(): Float = minOf(width, height) / 2f - FaceBar.Moon.G_DP * density

    /** The face's centre in this view (px). */
    private fun face(): Pair<Float, Float> {
        val back = FaceBar.Moon.D_DP * density
        return if (horizontal) (width / 2f - back) to height / 2f else width / 2f to (height / 2f - back)
    }

    override fun onDraw(canvas: Canvas) {
        val r = radius()
        if (r <= 0f) return
        val g = FaceBar.Moon.G_DP * density
        val tip = FaceBar.Moon.TIP_DP * density
        val (fx, fy) = face()
        // Drawn smaller by the tip's radius and stroked round by it: the same outline, its two tips rounded.
        path.reset()
        path.addCircle(width / 2f, height / 2f, r - tip, Path.Direction.CW)
        inner.reset()
        inner.addCircle(fx, fy, r + g + tip, Path.Direction.CW)
        path.op(inner, Path.Op.DIFFERENCE)
        canvas.drawPath(path, fill)
        val along = FaceBar.Moon.dotsFromFace(r / density) * density
        val d = FaceBar.Moon.DOT_DP * density / 2
        for (k in -1..1) {
            val a = Math.toRadians((k * FaceBar.Moon.DOT_DEG).toDouble())
            val (dx, dy) = if (horizontal) Math.cos(a) to Math.sin(a) else -Math.sin(a) to Math.cos(a)
            canvas.drawCircle(fx + (along * dx).toFloat(), fy + (along * dy).toFloat(), d, dot)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            val (fx, fy) = face()
            val reach = radius() + FaceBar.Moon.G_DP * density
            val dx = event.x - fx
            val dy = event.y - fy
            // Inside the face's circle: Push's, not mine.
            if (dx * dx + dy * dy < reach * reach) return false
        }
        return super.dispatchTouchEvent(event)
    }
}
