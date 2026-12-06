package com.chencohen.ptt.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * "Setting up Talk…" (2026-12-06, hen: "a nice vector animation based on the app icon, the house and two chat bubbles"):
 * the launcher icon's own shapes (docs/screens/mocks/app-icon-one-roof.html, a 108-unit square) drawn and moved in
 * code, not a video, so it stays sharp and light. One loop is [LOOP] ms: the roof draws itself, the chimney rises, the
 * white bubble pops in and talks (its voice bars bounce), the mint one pops in and answers with typing dots, the roof
 * settles, and it starts again. docs/screens/mocks/setting-up-animation.html is the same timeline.
 */
@Composable
fun SettingUpAnimation(modifier: Modifier = Modifier, label: String = "") {
    val transition = rememberInfiniteTransition(label = "settingUp")
    val time by transition.animateFloat(
        initialValue = 0f,
        targetValue = LOOP,
        animationSpec = infiniteRepeatable(tween(LOOP.toInt(), easing = LinearEasing), RepeatMode.Restart),
        label = "time",
    )
    val roof = remember {
        Path().apply {
            moveTo(23f, 52.3f)
            lineTo(54f, 27.5f)
            lineTo(85f, 52.3f)
        }
    }
    val measure = remember { PathMeasure().apply { setPath(roof, false) } }
    Canvas(modifier.semantics { contentDescription = label }) { drawIcon(time, roof, measure) }
}

private const val LOOP = 5200f

private val Coral = Brush.linearGradient(listOf(Color(0xFFF26A5F), Color(0xFFE9504F), Color(0xFFD63F41)))
private val Teal = Color(0xFF1F5F5B)
private val TealDark = Color(0xFF113836)
private val Mint = Color(0xFFB3DED7)
private val White = Color(0xFFFFFBFA)
private val Chimney = Color(0xFFF6E2DE)
private val ChimneySide = Color(0xFFE6C4BF)
private val Shadow = Color(0x2E7A1A20)

/** 0 before [from], 1 after [to], linear between. */
private fun progress(t: Float, from: Float, to: Float): Float = ((t - from) / (to - from)).coerceIn(0f, 1f)

private fun easeOut(x: Float): Float = 1f - (1f - x) * (1f - x) * (1f - x)

/** A pop: 0 until [start], up to 1.12 in 280 ms, back to 1 by 450 ms. */
private fun pop(t: Float, start: Float): Float = when {
    t < start -> 0f
    t < start + 280f -> 1.12f * easeOut(progress(t, start, start + 280f))
    t < start + 450f -> 1.12f - 0.12f * progress(t, start + 280f, start + 450f)
    else -> 1f
}

private fun DrawScope.drawIcon(t: Float, roof: Path, measure: PathMeasure) {
    val unit = size.minDimension / 108f
    // The tile fades in, and out at the loop's end.
    val tileAlpha = minOf(progress(t, 0f, 250f), 1f - progress(t, 5050f, LOOP))
    val corner = CornerRadius(26f * unit)
    val tile = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, 108f * unit, 108f * unit, corner)) }
    clipPath(tile) {
        scale(unit, unit, pivot = Offset.Zero) {
            drawRect(Coral, size = Size(108f, 108f), alpha = tileAlpha)
            // The chimney rises from the roof.
            val chimney = pop(t, 650f).coerceAtMost(1.06f)
            if (chimney > 0f) {
                scale(1f, chimney, pivot = Offset(72f, 45.5f)) {
                    drawRect(Chimney, Offset(68f, 29.5f), Size(9f, 16f), alpha = tileAlpha)
                    drawRect(ChimneySide, Offset(74.2f, 29.5f), Size(2.8f, 16f), alpha = tileAlpha)
                    drawRoundRect(Teal, Offset(66.7f, 27f), Size(11.6f, 3.7f), CornerRadius(1.4f), alpha = tileAlpha)
                }
            }
            // The mint bubble (the one who answers), with its typing dots.
            val mint = pop(t, 1250f)
            if (mint > 0f) {
                scale(mint, mint, pivot = Offset(62f, 82f)) {
                    bubble(68.5f, 64.5f, 13.5f, floatArrayOf(74f, 72f, 84.5f, 85f, 63f, 76.5f), Mint, tileAlpha)
                    for (i in 0 until 3) {
                        val start = 3700f + i * 120f
                        val on = t in start..4700f
                        if (!on) continue
                        val wave = 0.5f + 0.5f * sin(((t - start) / 420f) * 2f * PI.toFloat())
                        val fade = 1f - progress(t, 4500f, 4700f)
                        drawCircle(Teal, 2f, Offset(62.5f + i * 6f, 64.5f - 1.5f * wave), alpha = (0.5f + 0.5f * wave) * fade * tileAlpha)
                    }
                }
            }
            // The white bubble (the one who talks), with its voice bars.
            val white = pop(t, 900f)
            if (white > 0f) {
                scale(white, white, pivot = Offset(30f, 86f)) {
                    bubble(43.5f, 61f, 17.5f, floatArrayOf(33f, 71f, 26.5f, 87f, 48f, 77f), White, tileAlpha)
                    val xs = floatArrayOf(31.35f, 38.05f, 44.75f, 51.45f)
                    val hs = floatArrayOf(8f, 17f, 12f, 7f)
                    for (i in 0 until 4) {
                        val talking = progress(t, 1500f, 1700f) * (1f - progress(t, 3700f, 3900f))
                        val wave = abs(sin(((t - 1700f - i * 90f) / 720f) * 2f * PI.toFloat()))
                        val rest = if (t < 1500f) 0.3f + 0.7f * progress(t, 1150f, 1500f) else 1f
                        val k = rest * (1f - talking) + talking * (0.55f + 0.7f * wave)
                        val h = hs[i] * k
                        drawRoundRect(Teal, Offset(xs[i], 61.5f - h / 2f), Size(4.3f, h), CornerRadius(2.15f), alpha = tileAlpha)
                    }
                }
            }
            // The roof draws itself from the left, comes down a little, and settles once near the loop's end.
            val drawn = easeOut(progress(t, 100f, 800f))
            if (drawn > 0f) {
                val settle = when {
                    t < 800f -> -6f * (1f - drawn)
                    t in 4400f..4550f -> 1f - 3f * progress(t, 4400f, 4550f)
                    t in 4550f..4750f -> -2f + 2f * progress(t, 4550f, 4750f)
                    else -> 0f
                }
                val part = Path()
                measure.getSegment(0f, measure.length * drawn, part, true)
                translate(0f, settle) {
                    translate(0f, 1.5f) { drawPath(part, TealDark, alpha = tileAlpha, style = Stroke(8f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
                    drawPath(part, Teal, alpha = tileAlpha, style = Stroke(8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
}

/** A speech bubble: a circle at [cx], [cy] with a tail (three points), and a soft shadow under it. */
private fun DrawScope.bubble(cx: Float, cy: Float, r: Float, tail: FloatArray, color: Color, alpha: Float) {
    val shape = Path().apply {
        moveTo(tail[0], tail[1])
        lineTo(tail[2], tail[3])
        lineTo(tail[4], tail[5])
        close()
    }
    translate(0.6f, 2.2f) {
        drawCircle(Shadow, r, Offset(cx, cy), alpha = alpha)
        drawPath(shape, Shadow, alpha = alpha)
    }
    drawCircle(color, r, Offset(cx, cy), alpha = alpha)
    drawPath(shape, color, alpha = alpha, style = Stroke(2f, join = StrokeJoin.Round))
    drawPath(shape, color, alpha = alpha)
}
