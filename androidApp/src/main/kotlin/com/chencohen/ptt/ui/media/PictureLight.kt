package com.chencohen.ptt.ui.media

import android.graphics.Bitmap
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.exp
import kotlin.math.roundToInt

/*
 * The light behind the chat's pictures in the dark theme (2026-12-22, hen: "some effect that the image will look
 * backlitted like neon behind the image"; "it should feel back litted, not exactly glowing"): as from lamps behind the
 * picture onto the wall, each picture's own colours along its lower and its upper edge, soft and even, with no bright
 * line where they meet it. PictureLift.kt draws it where the light theme has the shadow.
 * It is worked out once, as the picture is decoded, into two small bitmaps drawn stretched, so a frame of the scroll
 * only draws a bitmap.
 */

/** What falls [under] a picture and [over] it: the row at the picture is each bitmap's first one. */
internal class PictureLight(val under: ImageBitmap, val over: ImageBitmap)

private const val COLUMNS = 32
private const val ROWS = 24

/** How far a picture is read down for its light, in cells each way. */
private const val READ = 64

/** Each picture's light by its drawn picture's key, null until it was decoded; about 6 KB each. */
private val lights = ConcurrentHashMap<String, MutableState<PictureLight?>>()

internal fun lightAt(key: String): MutableState<PictureLight?> = lights.computeIfAbsent(key) { mutableStateOf(null) }

/** The light of [picture], still in memory the processor reads. Off the main thread. */
internal fun lightOf(picture: Bitmap): PictureLight? = runCatching {
    // Halved step by step: one jump to 64 would read only some of its pixels.
    var small = picture
    while (small.width > READ * 2 || small.height > READ * 2) {
        val next = Bitmap.createScaledBitmap(small, (small.width / 2).coerceAtLeast(1), (small.height / 2).coerceAtLeast(1), true)
        if (small !== picture) small.recycle()
        small = next
    }
    val square = Bitmap.createScaledBitmap(small, READ, READ, true)
    val pixels = IntArray(READ * READ)
    square.getPixels(pixels, 0, READ, 0, 0, READ, READ)
    if (small !== picture && small !== square) small.recycle()
    if (square !== picture) square.recycle()
    val whole = vivid(pixels, 0, READ, 0, READ)
    PictureLight(under = spread(pixels, whole, bottom = true), over = spread(pixels, whole, bottom = false))
}.getOrNull()

/** The colour (0 to 1 each) of a part of [pixels], its vivid and bright ones counting the most; and how bright it is. */
private fun vivid(pixels: IntArray, x0: Int, x1: Int, y0: Int, y1: Int): FloatArray {
    var r = 0f; var g = 0f; var b = 0f; var sum = 0f; var bright = 0f
    for (y in y0 until y1) for (x in x0 until x1) {
        val p = pixels[y * READ + x]
        val pr = (p shr 16 and 255) / 255f; val pg = (p shr 8 and 255) / 255f; val pb = (p and 255) / 255f
        val most = maxOf(pr, pg, pb)
        val w = 0.03f + (most - minOf(pr, pg, pb)) + 0.15f * most
        r += pr * w; g += pg * w; b += pb * w; sum += w; bright += most
    }
    return floatArrayOf(r / sum, g / sum, b / sum, bright / ((x1 - x0) * (y1 - y0)))
}

/** [c] as a lamp's colour: stronger, and as bright whatever the picture's light was; a grey stays a soft white. */
private fun lamp(c: FloatArray): FloatArray {
    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV((c[0] * 255).toInt(), (c[1] * 255).toInt(), (c[2] * 255).toInt(), hsv)
    hsv[1] = (hsv[1] * 1.35f).coerceAtMost(0.95f)
    hsv[2] = 0.5f + 0.45f * hsv[1]
    val out = android.graphics.Color.HSVToColor(hsv)
    return floatArrayOf((out shr 16 and 255) / 255f, (out shr 8 and 255) / 255f, (out and 255) / 255f)
}

/** One side's light: a quarter of the picture at that edge, column by column, mixing sideways the further it spreads. */
private fun spread(pixels: IntArray, whole: FloatArray, bottom: Boolean): ImageBitmap {
    val band = READ / 4
    val y0 = if (bottom) READ - band else 0
    val cell = READ / COLUMNS
    val line = Array(COLUMNS) { x ->
        val c = vivid(pixels, x * cell, (x + 1) * cell, y0, y0 + band)
        // A dark edge has hardly a colour of its own: the whole picture's there.
        val own = (c[3] / 0.35f).coerceAtMost(1f)
        lamp(FloatArray(3) { whole[it] + (c[it] - whole[it]) * own })
    }
    val out = IntArray(COLUMNS * ROWS)
    for (y in 0 until ROWS) {
        val t = y / (ROWS - 1f)
        val blur = 3f + 5f * t
        // Even for a while, then falling softly to nothing; a little dimmer right at the picture, which stands before it.
        val alpha = exp(-3.3f * t * t) * (1 - t * t * t) * (if (y == 0) 0.72f else 1f)
        for (x in 0 until COLUMNS) {
            var r = 0f; var g = 0f; var b = 0f; var sum = 0f
            for (i in 0 until COLUMNS) {
                val d = (i - x) / blur
                val w = exp(-d * d / 2)
                r += line[i][0] * w; g += line[i][1] * w; b += line[i][2] * w; sum += w
            }
            fun part(v: Float) = (v / sum * 255).roundToInt().coerceIn(0, 255)
            out[y * COLUMNS + x] = ((alpha * 255).roundToInt() shl 24) or (part(r) shl 16) or (part(g) shl 8) or part(b)
        }
    }
    return Bitmap.createBitmap(out, COLUMNS, ROWS, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** [light] from [edge] on ([down] or up) over [length], as wide as the picture ([left], [width]), [strength] of it. */
internal fun DrawScope.shine(light: ImageBitmap, edge: Float, length: Float, down: Boolean, left: Float, width: Float, strength: Float, blend: BlendMode = BlendMode.SrcOver) {
    if (strength <= 0f || length < 1f || width < 1f) return
    val draw: DrawScope.() -> Unit = {
        drawImage(
            light, dstOffset = IntOffset(left.roundToInt(), edge.roundToInt()), dstSize = IntSize(width.roundToInt(), length.roundToInt()),
            alpha = strength, blendMode = blend, filterQuality = FilterQuality.Low,
        )
    }
    if (down) draw() else scale(1f, -1f, androidx.compose.ui.geometry.Offset(0f, edge.roundToInt().toFloat()), draw)
}
