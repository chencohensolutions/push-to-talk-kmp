package com.chencohen.ptt.phototest

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.roundToInt

/**
 * Photos of one scene in the same place (2026-12-28, hen: "i want to toggle between images while zooming on specific
 * region"): two fingers zoom, one moves, a tap shows the next, and the zoom and place stay. [told] hears which is shown, and how
 * large its pixels are in percent.
 */
@SuppressLint("ViewConstructor")
class CompareView(context: Context, private val photos: List<Bitmap>, private val told: (shown: Int, percent: Int) -> Unit) : View(context) {
    private var shown = 0

    /** Screen pixels for a photo's pixel, and where the photo's corner is. */
    private var scale = 0f
    private var left = 0f
    private var top = 0f
    private val paint = Paint()
    private val matrix = Matrix()

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val next = (scale * detector.scaleFactor).coerceIn(whole(), LARGEST)
            // What is under the fingers stays under them.
            left = detector.focusX - (detector.focusX - left) * next / scale
            top = detector.focusY - (detector.focusY - top) * next / scale
            scale = next
            settle()
            return true
        }
    }).apply { isQuickScaleEnabled = false }

    private val touch = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onScroll(from: MotionEvent?, to: MotionEvent, dx: Float, dy: Float): Boolean {
            left -= dx
            top -= dy
            settle()
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            performClick()
            return true
        }
    }).apply { setIsLongpressEnabled(false) }

    private fun whole() = minOf(width / photos[0].width.toFloat(), height / photos[0].height.toFloat())

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        scale = whole()
        settle()
    }

    /** Keeps the photo on the screen: in the middle where it is smaller, else with no gap at its edges. */
    private fun settle() {
        fun held(at: Float, room: Int, size: Float) = if (size <= room) (room - size) / 2 else at.coerceIn(room - size, 0f)
        left = held(left, width, photos[0].width * scale)
        top = held(top, height, photos[0].height * scale)
        told(shown, (scale * 100).roundToInt())
        invalidate()
    }

    override fun performClick(): Boolean {
        super.performClick()
        shown = (shown + 1) % photos.size
        settle()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        pinch.onTouchEvent(event)
        touch.onTouchEvent(event)
        return true
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.BLACK)
        val photo = photos[shown]
        // All fill the same place, should their sizes ever differ.
        matrix.setScale(scale * photos[0].width / photo.width, scale * photos[0].height / photo.height)
        matrix.postTranslate(left, top)
        // Very near, the photo's own pixels, not smoothed: that is where grain is judged.
        paint.isFilterBitmap = scale < 2f
        canvas.drawBitmap(photo, matrix, paint)
    }

    private companion object {
        const val LARGEST = 8f
    }
}
