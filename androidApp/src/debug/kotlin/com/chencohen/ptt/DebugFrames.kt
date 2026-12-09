package com.chencohen.ptt

import android.app.Activity

/**
 * Every frame a window really shows, for [ms] from now: a PixelCopy of its top third each frame into
 * files/frames/NNNN.png, to check a move frame by frame (the emulator's screen recorders skip most frames). The UI lab
 * (`--el frames 8000`) and the app (`am broadcast … -a frames --el ms 8000`, DebugTriggers) both use it, so a move can be
 * compared between them. Debug builds only.
 */
object DebugFrames {
    fun grab(activity: Activity, ms: Long) {
        if (ms <= 0L) return
        val dir = java.io.File(activity.getExternalFilesDir(null), "frames").apply { deleteRecursively(); mkdirs() }
        val until = android.os.SystemClock.uptimeMillis() + ms
        val worker = android.os.HandlerThread("frames").apply { start() }
        val handler = android.os.Handler(worker.looper)
        var n = 0
        val main = android.view.Choreographer.getInstance()
        val each = object : android.view.Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (android.os.SystemClock.uptimeMillis() > until || activity.isDestroyed) { worker.quitSafely(); return }
                val v = activity.window.decorView
                val bmp = android.graphics.Bitmap.createBitmap(v.width, v.height / 3, android.graphics.Bitmap.Config.ARGB_8888)
                val at = n++
                android.view.PixelCopy.request(activity.window, android.graphics.Rect(0, 0, v.width, v.height / 3), bmp, { r ->
                    if (r == android.view.PixelCopy.SUCCESS) {
                        java.io.File(dir, "%04d.png".format(at)).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                    }
                    bmp.recycle()
                }, handler)
                main.postFrameCallback(this)
            }
        }
        main.postFrameCallback(each)
    }

    /**
     * Every move the call's motion is asked for, in the log (CallTrace; [on] false: off): "<whose> key=x,y,wxh…" with
     * a fading item's alpha and a push pill's ring, to compare the app's sequence with the UI lab's (which runs in its
     * own process: `--ez trace true` on its activity).
     */
    fun trace(on: Boolean) {
        com.chencohen.ptt.ui.live.CallMotion.trace = if (!on) null else { name, target ->
            fun Float.r() = kotlin.math.round(this).toInt()
            android.util.Log.i("CallTrace", "$name " + target.entries.joinToString(" ") { (k, l) ->
                "$k=${l.x.r()},${l.y.r()},${l.w.r()}x${l.h.r()}" + (if (l.alpha < 1f) ",a${"%.1f".format(l.alpha)}" else "") + (if (l.ring > 0f) ",ring" else "")
            })
        }
    }

    /** The activity in front now (debug only: read from the app's ActivityThread), or null. */
    @Suppress("PrivateApi", "DiscouragedPrivateApi")
    fun front(): Activity? = runCatching {
        val at = Class.forName("android.app.ActivityThread")
        val thread = at.getMethod("currentActivityThread").invoke(null)
        val records = at.getDeclaredField("mActivities").apply { isAccessible = true }.get(thread) as Map<*, *>
        records.values.firstNotNullOfOrNull { r ->
            val c = r!!.javaClass
            val paused = c.getDeclaredField("paused").apply { isAccessible = true }.getBoolean(r)
            if (paused) null else c.getDeclaredField("activity").apply { isAccessible = true }.get(r) as Activity
        }
    }.getOrNull()
}
