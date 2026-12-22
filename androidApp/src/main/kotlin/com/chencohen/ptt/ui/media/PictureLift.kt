package com.chencohen.ptt.ui.media

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.ui.style.LibraryColors

/*
 * The shadow of the chat's pictures (2026-12-22, hen: "add shadow behind the image in chat screen so it will feel
 * lifted above the chat"): deep under a picture, a thin one over it, as with the light from above. A picture reaches
 * both edges of the screen, so only those two show. In the chat a message's parts are rows of the list, each drawn in
 * its own place and some over others (the read faces' rows), so the shadow isn't the picture's to draw there: the part
 * over it and the part under it draw what falls on them ([pictureShade]). Where the parts are one column the picture
 * casts it itself ([castShade]). On the dark page it is a dark gray (2026-12-22, hen: "make the shadow dark gray in dark
 * mode"), a little lighter than the page: a black one hardly showed there, and hen didn't like a white one.
 */

private val UNDER = 16.dp
private val OVER = 8.dp

/** The shadow's [color], and how strong it is where it meets the picture. */
private class ShadeDepth(val color: Color, val under: Float, val over: Float)

private val DARK_GRAY = Color(0xFF3C403F)

@Composable
private fun shadeDepth() = if (LibraryColors.Background.luminance() < 0.5f) ShadeDepth(DARK_GRAY, under = 0.85f, over = 0.5f) else ShadeDepth(Color.Black, under = 0.32f, over = 0.18f)

/** [color] at [depth] at [edge], easing to nothing [length] further ([down] or up), from [left] over [width]. */
private fun DrawScope.shade(color: Color, edge: Float, length: Float, down: Boolean, depth: Float, left: Float, width: Float) {
    if (depth <= 0f || length <= 0f) return
    val far = if (down) edge + length else edge - length
    val brush = Brush.verticalGradient(
        0f to color.copy(alpha = depth),
        0.25f to color.copy(alpha = depth * 0.56f),
        0.5f to color.copy(alpha = depth * 0.25f),
        0.75f to color.copy(alpha = depth * 0.06f),
        1f to color.copy(alpha = 0f),
        startY = edge, endY = far,
    )
    drawRect(brush, Offset(left, minOf(edge, far)), Size(width, length))
}

/**
 * On a part of a picture message's bubble, after its fill: the shadow of the picture right above it ([under]) and of
 * the one right below it ([over]), across the screen (the page beside the bubble too), behind its words. [onTop]: over
 * what is in it, for a part whose content covers its fill (the replies' tray). It eases in and out as the picture
 * beside it opens and folds.
 */
@Composable
internal fun Modifier.pictureShade(under: Boolean = false, over: Boolean = false, onTop: Boolean = false): Modifier {
    val depth = shadeDepth()
    val below by animateFloatAsState(if (under) depth.under else 0f, tween(300, easing = FastOutSlowInEasing), label = "under")
    val above by animateFloatAsState(if (over) depth.over else 0f, tween(300, easing = FastOutSlowInEasing), label = "over")
    val draw: DrawScope.() -> Unit = {
        // The bubble is narrower than the screen and at one side of it: a screen's width to both sides reaches the edges.
        val left = -size.width
        val width = size.width * 3
        shade(depth.color, 0f, minOf(UNDER.toPx(), size.height), down = true, below, left, width)
        shade(depth.color, size.height, minOf(OVER.toPx(), size.height), down = false, above, left, width)
    }
    return if (onTop) drawWithContent { drawContent(); draw() } else drawBehind(draw)
}

/** A picture's own shadow, on what is drawn before it in its column (or card), [shown] of it (0 to 1). */
@Composable
internal fun Modifier.castShade(over: Dp = OVER, shown: () -> Float = { 1f }): Modifier {
    val depth = shadeDepth()
    return drawBehind {
        val s = shown()
        shade(depth.color, size.height, UNDER.toPx(), down = true, depth.under * s, 0f, size.width)
        shade(depth.color, 0f, over.toPx(), down = false, depth.over * s, 0f, size.width)
    }
}
