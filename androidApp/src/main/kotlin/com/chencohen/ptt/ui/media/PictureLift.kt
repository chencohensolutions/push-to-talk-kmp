package com.chencohen.ptt.ui.media

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.ui.style.LibraryColors

/*
 * The shadow of the chat's pictures (2026-12-22, hen: "add shadow behind the image in chat screen so it will feel
 * lifted above the chat"): deep under a picture, a thin one over it, as with the light from above. A picture reaches
 * both edges of the screen, so only those two show. In the chat a message's parts are rows of the list, each drawn in
 * its own place and some over others (the read faces' rows), so the shadow isn't the picture's to draw there: the part
 * over it and the part under it draw what falls on them ([pictureShade]). Where the parts are one column the picture
 * casts it itself ([castShade]). That is the light theme's; on the dark page, where a shadow hardly shows, the picture's
 * own light falls there instead, as from lamps behind it (PictureLight.kt; 2026-12-22, hen).
 */

private val UNDER = 16.dp
private val OVER = 8.dp

/** How far the light spreads. */
private val SHINE_UNDER = 72.dp
private val SHINE_OVER = 50.dp

/** The light on the page, and on a bubble, less there so its words stay easy to read. */
private const val ON_PAGE = 0.6f
private const val ON_BUBBLE = 0.34f

/** How dark the shadow is where it meets the picture. */
private const val DEPTH_UNDER = 0.32f
private const val DEPTH_OVER = 0.18f

@Composable
private fun onDark() = LibraryColors.Background.luminance() < 0.5f

/** Black at [depth] at [edge], easing to nothing [length] further ([down] or up), from [left] over [width]. */
private fun DrawScope.shade(edge: Float, length: Float, down: Boolean, depth: Float, left: Float, width: Float) {
    if (depth <= 0f || length <= 0f) return
    val far = if (down) edge + length else edge - length
    val brush = Brush.verticalGradient(
        0f to Color.Black.copy(alpha = depth),
        0.25f to Color.Black.copy(alpha = depth * 0.56f),
        0.5f to Color.Black.copy(alpha = depth * 0.25f),
        0.75f to Color.Black.copy(alpha = depth * 0.06f),
        1f to Color.Transparent,
        startY = edge, endY = far,
    )
    drawRect(brush, Offset(left, minOf(edge, far)), Size(width, length))
}

/**
 * On a part of a picture message's bubble, after its fill: the shadow or the light of the picture right above it
 * ([under], [lightUnder]) and of the one right below it ([over], [lightOver]), across the screen (the page beside the
 * bubble too), behind its words. [onTop]: over what is in it, for a part whose content covers its fill (the replies'
 * tray). It eases in and out as the picture beside it opens and folds, the light also as its picture is loaded.
 */
@Composable
internal fun Modifier.pictureShade(under: Boolean = false, over: Boolean = false, onTop: Boolean = false, lightUnder: PictureLight? = null, lightOver: PictureLight? = null): Modifier {
    val dark = onDark()
    val below = animateFloatAsState(if (under && (!dark || lightUnder != null)) 1f else 0f, tween(300, easing = FastOutSlowInEasing), label = "under")
    val above = animateFloatAsState(if (over && (!dark || lightOver != null)) 1f else 0f, tween(300, easing = FastOutSlowInEasing), label = "over")
    if (!dark) {
        val draw: DrawScope.() -> Unit = {
            // The bubble is narrower than the screen and at one side of it: a screen's width to both sides reaches the edges.
            val left = -size.width
            val width = size.width * 3
            shade(0f, minOf(UNDER.toPx(), size.height), down = true, DEPTH_UNDER * below.value, left, width)
            shade(size.height, minOf(OVER.toPx(), size.height), down = false, DEPTH_OVER * above.value, left, width)
        }
        return if (onTop) drawWithContent { drawContent(); draw() } else drawBehind(draw)
    }
    // Where this part lies across its window: the light's colours stand under the picture's own.
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val draw: DrawScope.() -> Unit = draw@{
        if (below.value <= 0f && above.value <= 0f) return@draw
        val at = place[0]?.takeIf { it.isAttached }
        val left = at?.let { -it.positionInRoot().x } ?: 0f
        val width = at?.findRootCoordinates()?.size?.width?.toFloat() ?: size.width
        val lit: DrawScope.(Float, BlendMode) -> Unit = { strength, blend ->
            lightUnder?.let { shine(it.under, 0f, minOf(SHINE_UNDER.toPx(), size.height), down = true, left, width, strength * below.value, blend) }
            lightOver?.let { shine(it.over, size.height, minOf(SHINE_OVER.toPx(), size.height), down = false, left, width, strength * above.value, blend) }
        }
        clipRect(0f, 0f, size.width, size.height, ClipOp.Difference) { lit(ON_PAGE, BlendMode.SrcOver) }
        // On the bubble it only adds light: its colour isn't muddied, and words under it stay as bright as they are.
        clipRect(0f, 0f, size.width, size.height) { lit(ON_BUBBLE, BlendMode.Screen) }
    }
    return onPlaced { place[0] = it }.then(if (onTop) Modifier.drawWithContent { drawContent(); draw() } else Modifier.drawBehind(draw))
}

/** A picture's own shadow, or its [light], on what is drawn before it in its column (or card), [shown] of it (0 to 1). */
@Composable
internal fun Modifier.castShade(light: PictureLight?, up: Boolean = true, shown: () -> Float = { 1f }): Modifier {
    val dark = onDark()
    return drawBehind {
        val s = shown()
        if (dark) light?.let {
            shine(it.under, size.height, SHINE_UNDER.toPx(), down = true, 0f, size.width, ON_BUBBLE * s, BlendMode.Screen)
            if (up) shine(it.over, 0f, SHINE_OVER.toPx(), down = false, 0f, size.width, ON_BUBBLE * s, BlendMode.Screen)
        } else {
            shade(size.height, UNDER.toPx(), down = true, DEPTH_UNDER * s, 0f, size.width)
            if (up) shade(0f, OVER.toPx(), down = false, DEPTH_OVER * s, 0f, size.width)
        }
    }
}
