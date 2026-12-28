package com.chencohen.ptt.ui.film

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chencohen.ptt.film.FilmBox

/** The camera screen's colours: always dark, over the picture (Fable's design A, camera-final's spec). */
internal object FilmColors {
    val Scrim = Color(0x80000000)
    val Deep = Color(0x8C000000)
    val Panel = Color(0xCC080C0C)
    val Card = Color(0xFA0F1413)
    val Solid = Color(0xFF0F1413)
    val Hairline = Color(0x24FFFFFF)
    val Outline = Color(0x66FFFFFF)
    val Hand = Color(0xF0FFFFFF)
    val Ink = Color(0xFF111111)
    val Text = Color.White
    val Second = Color(0xFFD5DBD9)
    val Muted = Color(0xFFA9B4B1)
    val Live = Color(0xFF1F5F5B)
    val LiveDot = Color(0xFF8FE3D8)
    val Warning = Color(0xFFF2B84B)
    val Stop = Color(0xFFE5484D)
    val Go = Color(0xFFE9504F)
    val Cooler = Color(0xFF5E9BF0)
    val Middle = Color(0xFFC9CED0)
    val Warmer = Color(0xFFF0A23A)
}

/** The app's text sizes (LibraryType), over a picture: numbers that change keep their width. */
internal object FilmType {
    private fun of(size: Int, weight: FontWeight) = TextStyle(fontSize = size.sp, fontWeight = weight, color = FilmColors.Text, fontFeatureSettings = "tnum")
    val Side = of(10, FontWeight.Bold).copy(lineHeight = 12.sp)
    val Tiny = of(11, FontWeight.SemiBold)
    val Small = of(12, FontWeight.Normal)
    val SmallStrong = of(12, FontWeight.SemiBold)
    val Caption = of(13, FontWeight.SemiBold)
    val CaptionStrong = of(13, FontWeight.Bold)
    val Body = of(14, FontWeight.SemiBold)
    val BodyStrong = of(14, FontWeight.Bold)
    val Row = of(16, FontWeight.SemiBold)
    val Value = of(20, FontWeight.Bold)
    val Title = of(22, FontWeight.Bold)

    /** Straight on the picture. */
    val Shade = Shadow(Color.Black, Offset(0f, 2f), 6f)
}

/** The camera screen's icons: thin lines, as the app's own. */
internal object FilmIcons {
    val Close = icon("M6 6l12 12M18 6L6 18")
    val Down = icon("M6 9l6 6 6-6")
    val Chevron = icon("M9 6l6 6-6 6")
    val Up = icon("M6 15l6-6 6 6")
    val Light = icon(circle(12f, 12f, 3.8f) + "M12 2.5v2.5M12 19v2.5M2.5 12H5M19 12h2.5M5.3 5.3L7 7M17 17l1.7 1.7M18.7 5.3L17 7M7 17l-1.7 1.7")
    val Focus = icon("M4 9V6.5A2.5 2.5 0 0 1 6.5 4H9M15 4h2.5A2.5 2.5 0 0 1 20 6.5V9M20 15v2.5a2.5 2.5 0 0 1-2.5 2.5H15M9 20H6.5A2.5 2.5 0 0 1 4 17.5V15" + circle(12f, 12f, 2.6f))
    val Shutter = icon(circle(12f, 12f, 8.8f) + "M12 3.2l4.4 7.6M19.6 7.6h-8.8M19.6 16.4l-4.4-7.6M12 20.8l-4.4-7.6M4.4 16.4h8.8M4.4 7.6l4.4 7.6")
    val Lock = icon("M7.2 11h9.6a2.2 2.2 0 0 1 2.2 2.2v5.1a2.2 2.2 0 0 1-2.2 2.2H7.2A2.2 2.2 0 0 1 5 18.3v-5.1A2.2 2.2 0 0 1 7.2 11zM8 11V8a4 4 0 0 1 8 0v3")
    val Colour = icon("M12 3.2c3.4 4 5.8 7 5.8 10.2a5.8 5.8 0 0 1-11.6 0C6.2 10.2 8.6 7.2 12 3.2zM9.2 13.6a2.9 2.9 0 0 0 2.3 2.7")
    val Flag = icon("M6 21V4M6 5h11l-2.5 4 2.5 4H6")
    val Mic = icon("M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3zM5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v3")
    val Pause = icon("M8 5v14M16 5v14")
    val Heat = icon("M14.5 14.2V5.5a2.5 2.5 0 0 0-5 0v8.7a4.3 4.3 0 1 0 5 0zM12 9v7.6")
    val Clock = icon(circle(12f, 12f, 8.5f) + "M12 7.5V12l3 2")
    val Place = icon("M12 21c4.2-4.4 6.4-7.9 6.4-11a6.4 6.4 0 0 0-12.8 0c0 3.1 2.2 6.6 6.4 11z" + circle(12f, 10f, 2.3f))
    val Steady = icon("M9.5 5h5A1.5 1.5 0 0 1 16 6.5v11a1.5 1.5 0 0 1-1.5 1.5h-5A1.5 1.5 0 0 1 8 17.5v-11A1.5 1.5 0 0 1 9.5 5zM5 8.5v7M19 8.5v7M2.2 10.5v3M21.8 10.5v3")
    val NoSteady = icon("M9.5 5h5A1.5 1.5 0 0 1 16 6.5v11a1.5 1.5 0 0 1-1.5 1.5h-5A1.5 1.5 0 0 1 8 17.5v-11A1.5 1.5 0 0 1 9.5 5zM5 8.5v7M19 8.5v7M3.5 3.5l17 17")

    /** The whole film between the screen's edges, and a picture that goes past them. */
    val Whole = icon("M4 4h16M4 20h16M7.5 8h9v8h-9z")
    val Filled = icon("M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5")
    val NoPlace = icon("M12 21c4.2-4.4 6.4-7.9 6.4-11a6.4 6.4 0 0 0-12.8 0c0 3.1 2.2 6.6 6.4 11zM4 4l16 16")
    val Check = icon("M5 12.5l4.5 4.5L19 7.5")
    val Eye = icon("M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12z" + circle(12f, 12f, 2.8f))
    val Flip = icon("M4.5 9.5A8 8 0 0 1 19 8M19.5 4v4.5H15M19.5 14.5A8 8 0 0 1 5 16M4.5 20v-4.5H9")
    val Zoom = icon(circle(10.5f, 10.5f, 6.5f) + "M15.5 15.5L21 21")

    val Comments = icon("M5.5 5h13A2.5 2.5 0 0 1 21 7.5v7a2.5 2.5 0 0 1-2.5 2.5H11l-4.5 3.5V17h-1A2.5 2.5 0 0 1 3 14.5v-7A2.5 2.5 0 0 1 5.5 5zM7.5 9.5h9M7.5 12.8h6")
    val NoComments = icon("M5.5 5h13A2.5 2.5 0 0 1 21 7.5v7a2.5 2.5 0 0 1-2.5 2.5H11l-4.5 3.5V17h-1A2.5 2.5 0 0 1 3 14.5v-7A2.5 2.5 0 0 1 5.5 5zM3.5 2.5l17 19")
    val Pen = icon("M4 20l1-4.5L16.5 4a2.1 2.1 0 0 1 3.5 3.5L8.5 19 4 20zM14.5 6l3.5 3.5")
    val Answer = icon("M10 6L4.5 11.5 10 17M4.5 11.5H14a5.5 5.5 0 0 1 5.5 5.5v1")
    val NewLine = icon("M19.5 6v5a3 3 0 0 1-3 3H5M9 10l-4 4 4 4")
    /** A photo's grain cleaned out, and left in it. */
    val Clean = icon("M11 4l1.9 5.1L18 11l-5.1 1.9L11 18l-1.9-5.1L4 11l5.1-1.9zM18.5 15.5v5M16 18h5")
    val NoClean = icon("M11 4l1.9 5.1L18 11l-5.1 1.9L11 18l-1.9-5.1L4 11l5.1-1.9zM4 4l16.5 16.5")
    val Send = icon("M12 19V5M6 11l6-6 6 6")
    val Silent = icon("M4 9.5v5h3.5L12 18.5v-13L7.5 9.5H4zM16 9.5l5 5M21 9.5l-5 5")
    val Speaker = icon("M4 9.5v5h3.5L12 18.5v-13L7.5 9.5H4zM15.5 9a4.2 4.2 0 0 1 0 6M18.2 6.5a7.8 7.8 0 0 1 0 11")
    val Grow = icon("M14 4h6v6M20 4l-6.5 6.5M10 20H4v-6M4 20l6.5-6.5")

    private fun circle(x: Float, y: Float, r: Float) = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"

    private fun icon(path: String): ImageVector = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(addPathNodes(path), stroke = SolidColor(Color.White), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        .build()
}

/**
 * Puts a piece where [FilmPlaces][com.chencohen.ptt.film.FilmPlaces] has it, whatever the screen's direction. The camera's
 * picture is larger than the screen, which an offset and a size would put in the middle once more.
 */
internal fun Modifier.at(box: FilmBox) = layout { piece, room ->
    val placed = piece.measure(Constraints.fixed(box.width.dp.roundToPx(), box.height.dp.roundToPx()))
    layout(room.constrainWidth(placed.width), room.constrainHeight(placed.height)) { placed.place(box.x.dp.roundToPx(), box.y.dp.roundToPx()) }
}

@Composable
internal fun FilmIcon(icon: ImageVector, size: Dp, tint: Color = FilmColors.Text, modifier: Modifier = Modifier) =
    Image(icon, null, modifier.size(size), colorFilter = ColorFilter.tint(tint))

@Composable
internal fun Words(words: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = style.color, lines: Int = 1) =
    Text(words, modifier, color = color, style = style, maxLines = lines, overflow = TextOverflow.Ellipsis)

/** Pressed with no ripple: on the picture a ripple reads as a flash. */
@Composable
internal fun Modifier.press(enabled: Boolean = true, press: () -> Unit): Modifier =
    clickable(remember { MutableInteractionSource() }, indication = null, enabled = enabled, onClick = press)

/** The same, and held for more. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.press(hold: () -> Unit, press: () -> Unit): Modifier =
    combinedClickable(remember { MutableInteractionSource() }, indication = null, onLongClick = hold, onClick = press)

/**
 * A pill over the picture: always a button, and its edge says so (hen, 2026-12-22: "its misleading that the time and chat
 * name is not clickable, it looks like other clickable pills"). What only tells is [Told].
 */
@Composable
internal fun TopPill(modifier: Modifier = Modifier, ground: Color = FilmColors.Scrim, edge: Color = FilmColors.Outline, height: Dp = 28.dp, content: @Composable RowScope.() -> Unit) = Row(
    modifier.height(height).clip(CircleShape).background(ground).border(if (edge == FilmColors.Warning) 1.5.dp else 1.2.dp, edge, CircleShape).padding(horizontal = 10.dp),
    verticalAlignment = Alignment.CenterVertically, content = content,
)

/** A pill that is on or off: off it is grey, on a thinner ground. */
@Composable
internal fun TurnPill(on: Boolean, icon: ImageVector, words: String, modifier: Modifier = Modifier) = TopPill(modifier, if (on) FilmColors.Scrim else Color(0x47000000)) {
    val ink = if (on) FilmColors.Text else FilmColors.Muted
    FilmIcon(icon, 15.dp, ink)
    Spacer(Modifier.width(5.dp))
    Words(words, FilmType.SmallStrong, color = ink)
}

/** Only tells something: words straight on the picture, nothing round them. */
@Composable
internal fun Told(words: String, modifier: Modifier = Modifier, icon: ImageVector? = null, ink: Color = FilmColors.Second, lines: Int = 1) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    if (icon != null) {
        FilmIcon(icon, 14.dp, ink)
        Spacer(Modifier.width(5.dp))
    }
    Words(words, FilmType.SmallStrong.copy(shadow = FilmType.Shade), color = ink, lines = lines)
}

/** A round button over the picture, its target larger than what is drawn. */
@Composable
internal fun RoundButton(icon: ImageVector, modifier: Modifier = Modifier, press: () -> Unit) = Box(modifier.size(44.dp).press(press = press), Alignment.Center) {
    Box(Modifier.size(36.dp).background(FilmColors.Scrim, CircleShape).border(1.2.dp, FilmColors.Outline, CircleShape), Alignment.Center) { FilmIcon(icon, 20.dp) }
}

/** On or off; its row takes the tap. */
@Composable
internal fun FilmSwitch(on: Boolean) = Box(Modifier.size(46.dp, 44.dp), Alignment.Center) {
    Box(Modifier.size(46.dp, 28.dp).background(if (on) Color.White else Color(0x38FFFFFF), CircleShape).padding(4.dp), if (on) Alignment.CenterEnd else Alignment.CenterStart) {
        Box(Modifier.size(20.dp).background(if (on) FilmColors.Ink else Color.White, CircleShape))
    }
}

/** One of a few: the chosen part white. */
@Composable
internal fun <T> FilmChoiceRow(all: List<Pair<T, String>>, chosen: T, tag: (T) -> Modifier, wide: Dp = 46.dp, choose: (T) -> Unit) = Row(
    Modifier.background(Color(0x1AFFFFFF), CircleShape).padding(3.dp),
) {
    all.forEach { (value, words) ->
        Box(tag(value).size(wide, 30.dp).background(if (value == chosen) FilmColors.Hand else Color.Transparent, CircleShape).press { choose(value) }, Alignment.Center) {
            Words(words, FilmType.CaptionStrong, color = if (value == chosen) FilmColors.Ink else FilmColors.Text)
        }
    }
}

internal val BandShape = RoundedCornerShape(18.dp)
internal val CardShape = RoundedCornerShape(16.dp)

/** How bright a small picture is, 0 to 1, as the eye weighs the colours. */
internal fun android.graphics.Bitmap.brightness(): Float {
    val all = IntArray(width * height)
    getPixels(all, 0, width, 0, 0, width, height)
    return all.sumOf { 0.299 * (it shr 16 and 255) + 0.587 * (it shr 8 and 255) + 0.114 * (it and 255) }.toFloat() / 255f / all.size
}
