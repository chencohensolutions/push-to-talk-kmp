package com.chencohen.ptt.filmtest

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.film.FilmBox
import com.chencohen.ptt.film.HandScale
import com.chencohen.ptt.film.ZoomDial
import kotlin.math.abs

/** A line on a ruler: where, how much it stands out (0 to 2), and its number. */
internal class Tick(val at: Float, val size: Int, val words: String? = null)

/** What a ruler shows and does; the touch rules are [HandScale]'s and [ZoomDial]'s. */
internal class RulerLook(
    val name: String, val icon: ImageVector, val value: String, val tag: String,
    val ticks: List<Tick>, val ends: Pair<String, String>? = null,
    /** Where the knob is, 0 to 1, and whether the camera is the one moving it. */
    val at: Float, val auto: Boolean = false, val locked: Boolean = false,
    /** A line from the middle to the knob. */
    val fromMiddle: Boolean = false,
    /** The line is cool to warm. */
    val colours: Boolean = false,
    val tapped: (Float) -> Unit, val dragBegan: () -> Unit, val dragged: (Float) -> Unit,
)

/** The band with one ruler on it: its name and value, its buttons ([chips]), and the scale. */
@Composable
internal fun FilmRuler(look: RulerLook, modifier: Modifier = Modifier, chips: @Composable () -> Unit) = Column(
    modifier.clip(BandShape).background(FilmColors.Panel).border(1.dp, FilmColors.Hairline, BandShape),
) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp).height(36.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilmIcon(look.icon, 20.dp)
        Words(look.name, FilmType.Body, color = FilmColors.Second)
        Words(look.value, FilmType.Title, Modifier.weight(1f))
        chips()
    }
    val measurer = rememberTextMeasurer()
    val now by rememberUpdatedState(look)
    Canvas(
        Modifier.fillMaxSize().testTag(look.tag)
            .pointerInput(Unit) {
                // Android's own drag begins only after some 18 dp, which felt stuck: here after 2, from where it is then.
                awaitEachGesture {
                    val wide = size.width - 2 * EDGE.toPx()
                    val down = awaitFirstDown()
                    var from: Float? = null
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        val moved = change.position.x - down.position.x
                        if (!change.pressed) {
                            // A quick touch is a tap although the finger rolled a little.
                            if (abs(moved) < 8.dp.toPx() && (from == null || change.uptimeMillis - down.uptimeMillis < 150)) now.tapped((down.position.x - EDGE.toPx()) / wide)
                            break
                        }
                        if (from == null && abs(moved) > 2.dp.toPx()) {
                            from = change.position.x
                            now.dragBegan()
                        }
                        from?.let {
                            change.consume()
                            now.dragged((change.position.x - it) / wide)
                        }
                    }
                }
            },
    ) {
        val edge = EDGE.toPx()
        val wide = size.width - 2 * edge
        val line = 21.dp.toPx()
        fun x(at: Float) = edge + wide * at
        if (look.colours) {
            drawRoundRect(
                Brush.horizontalGradient(listOf(FilmColors.Cooler, FilmColors.Middle, FilmColors.Warmer), edge, edge + wide),
                Offset(edge, line - 2.5.dp.toPx()), Size(wide, 5.dp.toPx()), CornerRadius(3.dp.toPx()),
            )
        }
        look.ticks.forEach { t ->
            val tall = listOf(12, 18, 28)[t.size].dp.toPx()
            drawLine(Color.White.copy(alpha = listOf(0.5f, 0.85f, 1f)[t.size]), Offset(x(t.at), line - tall / 2), Offset(x(t.at), line + tall / 2), (if (t.size == 2) 2.6.dp else 1.5.dp).toPx())
            t.words?.let { label(measurer, it, x(t.at), 0.5f) }
        }
        look.ends?.let { (left, right) ->
            label(measurer, left, edge - 4.dp.toPx(), 0f)
            label(measurer, right, edge + wide + 4.dp.toPx(), 1f)
        }
        val knob = Offset(x(look.at), line)
        if (look.fromMiddle && !look.auto) drawLine(Color.White, Offset(x(0.5f), line), knob, 4.dp.toPx(), StrokeCap.Round)
        if (look.auto) {
            drawCircle(FilmColors.Ink, 11.dp.toPx(), knob)
            drawCircle(Color.White, 10.dp.toPx(), knob, style = Stroke(2.dp.toPx()))
        } else {
            drawCircle(Color(0x73000000), 13.5.dp.toPx(), knob)
            drawCircle(Color.White, 12.dp.toPx(), knob)
        }
        if (look.locked) {
            // A small padlock on the knob.
            val w = 9.dp.toPx()
            drawRoundRect(FilmColors.Ink, Offset(knob.x - w / 2, knob.y - 1.dp.toPx()), Size(w, 6.dp.toPx()), CornerRadius(1.5.dp.toPx()))
            drawArc(FilmColors.Ink, 180f, 180f, false, Offset(knob.x - w * 0.32f, knob.y - 5.5.dp.toPx()), Size(w * 0.64f, 9.dp.toPx()), style = Stroke(1.5.dp.toPx()))
        }
    }
}

private val EDGE = 28.dp

private fun androidx.compose.ui.graphics.drawscope.DrawScope.label(measurer: TextMeasurer, words: String, x: Float, share: Float) {
    val text = measurer.measure(words, FilmType.SmallStrong.copy(color = FilmColors.Second))
    drawText(text, topLeft = Offset(x - text.size.width * share, 54.dp.toPx() - text.firstBaseline))
}

/** Auto, Lock: a ruler's own buttons, filled while they are what is on. */
@Composable
internal fun RulerChip(words: String, tag: String, on: Boolean, icon: ImageVector? = null, press: () -> Unit) = Box(Modifier.testTag(tag).height(36.dp).press(press = press), Alignment.Center) {
    val ink = if (on) FilmColors.Ink else FilmColors.Text
    Row(
        Modifier.height(32.dp).then(if (on) Modifier.background(FilmColors.Hand, CircleShape) else Modifier.border(1.3.dp, Color(0xBFFFFFFF), CircleShape)).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            FilmIcon(icon, 15.dp, ink)
            Spacer(Modifier.width(5.dp))
        }
        Words(words, FilmType.CaptionStrong, color = ink)
    }
}

/** Focus, Light or Colour, above the zoom: its name over its value, white once it isn't the camera's own. */
@Composable
internal fun HandPill(
    name: String, icon: ImageVector, tag: String, box: FilmBox, value: String, auto: Boolean, locked: Boolean, open: Boolean, dim: Modifier,
    /** By hand with no number: a small scale instead, the dot at this place. */
    scale: Float?, colours: Boolean = false, press: () -> Unit,
) {
    val ink = if (auto) Color(0xFFE3E8E6) else FilmColors.Ink
    Row(
        Modifier.at(box).then(if (auto && !open) dim else Modifier)
            .then(if (open) Modifier.border(2.5.dp, Color.White, CircleShape).padding(2.5.dp).border(2.5.dp, Color(0x73000000), CircleShape) else Modifier)
            .background(if (auto) FilmColors.Deep else FilmColors.Hand, CircleShape)
            .then(if (auto && !open) Modifier.border(1.2.dp, FilmColors.Outline, CircleShape) else Modifier)
            .testTag(tag).press(press = press),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        FilmIcon(if (locked) FilmIcons.Lock else icon, 19.dp, ink)
        Spacer(Modifier.width(7.dp))
        Column {
            Words(name, FilmType.Tiny, color = ink.copy(alpha = 0.78f))
            if (scale == null || auto || locked) {
                Words(value, FilmType.CaptionStrong, color = ink)
            } else {
                Canvas(Modifier.padding(vertical = 3.dp).width(38.dp).height(11.dp)) {
                    val bar = Size(size.width, 5.dp.toPx())
                    val from = Offset(0f, (size.height - bar.height) / 2)
                    val round = CornerRadius(3.dp.toPx())
                    if (colours) drawRoundRect(Brush.horizontalGradient(listOf(FilmColors.Cooler, FilmColors.Middle, FilmColors.Warmer)), from, bar, round) else drawRoundRect(Color(0x38000000), from, bar, round)
                    val r = size.height / 2
                    val dot = Offset(r + (size.width - 2 * r) * scale, r)
                    drawCircle(Color.White, r + 1.dp.toPx(), dot)
                    drawCircle(FilmColors.Ink, r - 0.5.dp.toPx(), dot)
                }
            }
        }
    }
}

/** Sets a value with a buzz where the scale has a notch. */
@Composable
internal fun buzzing(): (Boolean) -> Unit {
    val touch = LocalHapticFeedback.current
    return { notch -> if (notch) touch.performHapticFeedback(HapticFeedbackType.LongPress) }
}
