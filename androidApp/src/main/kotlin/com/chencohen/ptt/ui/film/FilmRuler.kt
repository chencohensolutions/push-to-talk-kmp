package com.chencohen.ptt.ui.film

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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import com.chencohen.ptt.R
import com.chencohen.ptt.film.FilmBox
import com.chencohen.ptt.film.FilmPlaces
import com.chencohen.ptt.film.HandSlide
import kotlin.math.abs

/** A line on a ruler: where, how much it stands out (0 to 2), and its number. */
internal class Tick(val at: Float, val size: Int, val words: String? = null)

/** What a ruler shows and does. Places on its scale are 0 to 1, right or up is more. */
internal class RulerLook(
    /** [icon] null: the name says it all. [now]: the value there is, short for its button, the camera's own too. */
    val name: String, val icon: ImageVector?, val value: String, val tag: String,
    val ticks: List<Tick>, val ends: Pair<String, String>? = null,
    /** Where the knob is; [own]: the camera is the one moving it; [locked]: it is held as the camera had it. */
    val at: Float, val own: Boolean = false, val locked: Boolean = false,
    val now: String = value,
    /** A line from the middle to the knob. */
    val fromMiddle: Boolean = false,
    /** The line is cool to warm. */
    val colours: Boolean = false,
    val set: (Float) -> Unit,
    /** Gives it back to the camera, and holds it as it is; null: it can't be. */
    val free: (() -> Unit)? = null, val lock: (() -> Unit)? = null,
) {
    val pulls = listOfNotNull(HandSlide.Pull.Auto.takeIf { free != null }, HandSlide.Pull.Lock.takeIf { lock != null })
}

private const val LINE = 21
private const val WIDE_LINE = 66
private const val WIDE_LEAST = 232
private const val WIDE_MOST = 72

/** The band with one ruler on it, lying or standing ([wide]): its name and value, Auto and Lock, and the scale. [pull]: what a finger sliding from the button is pulling at. */
@Composable
internal fun FilmRuler(look: RulerLook, wide: Boolean, pull: HandSlide.Pull?, modifier: Modifier = Modifier) = Box(
    modifier.clip(BandShape).background(FilmColors.Panel).border(1.dp, FilmColors.Hairline, BandShape),
) {
    val value = when (pull) { HandSlide.Pull.Auto -> stringResource(R.string.film_auto); HandSlide.Pull.Lock -> stringResource(R.string.film_locked); null -> look.value }
    if (wide) {
        Scale(look, true, pull, Modifier.fillMaxSize())
        Column(Modifier.padding(start = 8.dp, top = 8.dp, end = 4.dp)) {
            Row(Modifier.height(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                look.icon?.let { FilmIcon(it, 18.dp) }
                Words(look.name, FilmType.Caption, color = FilmColors.Second)
            }
            Box(Modifier.height(26.dp), Alignment.CenterStart) { Words(value, if (value.length < 7) FilmType.Value else FilmType.Row) }
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)) {
            Chips(look, pull, Modifier.width(80.dp))
        }
    } else {
        Column {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp).height(36.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                look.icon?.let { FilmIcon(it, 20.dp) }
                Words(look.name, FilmType.Body, color = FilmColors.Second)
                Words(value, FilmType.Title)
                if (look.own && look.now != "0") Words(look.now, FilmType.Body, color = FilmColors.Second)
                Spacer(Modifier.weight(1f))
                Chips(look, pull, Modifier)
            }
            Scale(look, false, pull, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun Chips(look: RulerLook, pull: HandSlide.Pull?, modifier: Modifier) {
    look.lock?.let { RulerChip(stringResource(R.string.film_lock), "${look.tag}-lock", if (pull == null) look.locked else pull == HandSlide.Pull.Lock, modifier, FilmIcons.Lock, if (look.locked) look.free ?: it else it) }
    look.free?.let { RulerChip(stringResource(R.string.film_auto), "${look.tag}-auto", if (pull == null) look.own else pull == HandSlide.Pull.Auto, modifier, press = it) }
}

@Composable
private fun Scale(look: RulerLook, wide: Boolean, pull: HandSlide.Pull?, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val now by rememberUpdatedState(look)
    Canvas(
        modifier.testTag("${look.tag}-scale").pointerInput(wide) {
            val least = if (wide) WIDE_LEAST.dp.toPx() else EDGE.toPx()
            val most = if (wide) WIDE_MOST.dp.toPx() else size.width - EDGE.toPx()
            fun place(p: Offset) = ((if (wide) p.y else p.x) - least) / (most - least)
            // Android's own drag begins only after some 18 dp, which felt stuck: here after 2, from where it is then.
            awaitEachGesture {
                val down = awaitFirstDown()
                var from: Float? = null
                var began = 0f
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    val moved = if (wide) change.position.y - down.position.y else change.position.x - down.position.x
                    if (!change.pressed) {
                        // A quick touch is a tap although the finger rolled a little.
                        if (abs(moved) < 8.dp.toPx() && (from == null || change.uptimeMillis - down.uptimeMillis < 150)) now.set(place(down.position))
                        break
                    }
                    if (from == null && abs(moved) > 2.dp.toPx()) {
                        from = place(change.position)
                        began = now.at
                    }
                    from?.let {
                        change.consume()
                        now.set(began + place(change.position) - it)
                    }
                }
            }
        },
    ) {
        val least = if (wide) WIDE_LEAST.dp.toPx() else EDGE.toPx()
        val most = if (wide) WIDE_MOST.dp.toPx() else size.width - EDGE.toPx()
        val line = (if (wide) WIDE_LINE else LINE).dp.toPx()
        // [aside]: off the line, down or to the right.
        fun spot(at: Float, aside: Float = 0f): Offset {
            val along = least + (most - least) * at
            return if (wide) Offset(line + aside, along) else Offset(along, line + aside)
        }
        if (look.colours) drawLine(Brush.linearGradient(listOf(FilmColors.Cooler, FilmColors.Middle, FilmColors.Warmer), spot(0f), spot(1f)), spot(0f), spot(1f), 5.dp.toPx(), StrokeCap.Round)
        look.ticks.forEach { t ->
            val tall = listOf(12, 18, 28)[t.size].dp.toPx()
            drawLine(Color.White.copy(alpha = listOf(0.5f, 0.85f, 1f)[t.size]), spot(t.at, -tall / 2), spot(t.at, tall / 2), (if (t.size == 2) 2.6.dp else 1.5.dp).toPx())
            t.words?.let { label(measurer, it, spot(t.at), wide, 0.5f) }
        }
        look.ends?.let { (less, more) ->
            // Standing, the colours say it by themselves.
            if (!wide || !look.colours) {
                label(measurer, less, if (wide) spot(0f) else Offset(least - 4.dp.toPx(), 0f), wide, 0f)
                label(measurer, more, if (wide) spot(1f) else Offset(most + 4.dp.toPx(), 0f), wide, 1f)
            }
        }
        val knob = spot(look.at)
        val hollow = if (pull == null) look.own else pull == HandSlide.Pull.Auto
        if (look.fromMiddle && !hollow) drawLine(Color.White, spot(0.5f), knob, 4.dp.toPx(), StrokeCap.Round)
        if (hollow) {
            drawCircle(FilmColors.Ink, 11.dp.toPx(), knob)
            drawCircle(Color.White, 10.dp.toPx(), knob, style = Stroke(2.dp.toPx()))
        } else {
            drawCircle(Color(0x73000000), 13.5.dp.toPx(), knob)
            drawCircle(Color.White, 12.dp.toPx(), knob)
        }
        if (if (pull == null) look.locked else pull == HandSlide.Pull.Lock) {
            // A small padlock on the knob.
            val w = 9.dp.toPx()
            drawRoundRect(FilmColors.Ink, Offset(knob.x - w / 2, knob.y - 1.dp.toPx()), Size(w, 6.dp.toPx()), CornerRadius(1.5.dp.toPx()))
            drawArc(FilmColors.Ink, 180f, 180f, false, Offset(knob.x - w * 0.32f, knob.y - 5.5.dp.toPx()), Size(w * 0.64f, 9.dp.toPx()), style = Stroke(1.5.dp.toPx()))
        }
    }
}

private val EDGE = 28.dp

/** Under a lying scale, [share] of the words left of their place; left of a standing one. */
private fun DrawScope.label(measurer: TextMeasurer, words: String, at: Offset, wide: Boolean, share: Float) {
    val text = measurer.measure(words, FilmType.SmallStrong.copy(color = FilmColors.Second))
    drawText(text, topLeft = if (wide) Offset(44.dp.toPx() - text.size.width, at.y - text.size.height / 2f) else Offset(at.x - text.size.width * share, 54.dp.toPx() - text.firstBaseline))
}

/** Auto, Lock: a ruler's own buttons, filled while they are what is on. */
@Composable
private fun RulerChip(words: String, tag: String, on: Boolean, modifier: Modifier, icon: ImageVector? = null, press: () -> Unit) = Box(modifier.testTag(tag).height(36.dp).press(press = press), Alignment.Center) {
    val ink = if (on) FilmColors.Ink else FilmColors.Text
    Row(
        modifier.height(32.dp).then(if (on) Modifier.background(FilmColors.Hand, CircleShape) else Modifier.border(1.3.dp, Color(0xBFFFFFFF), CircleShape)).padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            FilmIcon(icon, 15.dp, ink)
            Spacer(Modifier.width(5.dp))
        }
        Words(words, FilmType.CaptionStrong, color = ink)
    }
}

/**
 * One of the round buttons: its icon over the value there is now, the camera's own too (hen, 2026-12-22); white once it
 * is set by hand or locked. [off]: it can't do anything now. [faint] is for its look, [touch] for the button itself.
 */
@Composable
internal fun HandButton(look: RulerLook, box: FilmBox, open: Boolean, off: Boolean, faint: Modifier, touch: Modifier) = Box(
    Modifier.at(box).then(faint).alpha(if (off) 0.4f else 1f).then(touch).testTag(look.tag).semantics { contentDescription = "${look.name}, ${look.value}, ${look.now}" },
    Alignment.Center,
) {
    Canvas(Modifier.fillMaxSize()) {
        // Open, a ring stands a little off the disc.
        val disc = (if (open) 20 else 22).dp.toPx()
        drawCircle(if (look.own) FilmColors.Deep else FilmColors.Hand, disc)
        if (open) {
            drawCircle(Color(0x73000000), 21.dp.toPx(), style = Stroke(2.dp.toPx()))
            drawCircle(Color.White, 22.8.dp.toPx(), style = Stroke(2.4.dp.toPx()))
        } else if (look.own) {
            drawCircle(FilmColors.Outline, disc - 0.6.dp.toPx(), style = Stroke(1.2.dp.toPx()))
        }
    }
    val ink = if (look.own) Color(0xFFE3E8E6) else FilmColors.Ink
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        val icon = if (look.locked) FilmIcons.Lock else look.icon
        Box(Modifier.height(17.dp), Alignment.Center) { if (icon != null) FilmIcon(icon, 16.dp, ink) else Words(look.name, FilmType.Side, color = ink) }
        Words(look.now, FilmType.Tiny.copy(lineHeight = 13.sp), color = ink)
    }
    if (off) Canvas(Modifier.fillMaxSize()) {
        val a = 15.dp.toPx()
        drawLine(Color.White, center - Offset(a, a), center + Offset(a, a), 2.dp.toPx(), StrokeCap.Round)
    }
}

/** A round button that is on or off, and has no ruler; off it is grey, on a thinner ground, as [TurnPill] is. */
@Composable
internal fun TurnButton(on: Boolean, icon: ImageVector, now: String, name: String, modifier: Modifier) = Box(
    modifier.semantics { contentDescription = name; stateDescription = now; toggleableState = ToggleableState(on) }, Alignment.Center,
) {
    Canvas(Modifier.fillMaxSize()) {
        drawCircle(if (on) FilmColors.Deep else Color(0x47000000), 22.dp.toPx())
        drawCircle(FilmColors.Outline, 21.4.dp.toPx(), style = Stroke(1.2.dp.toPx()))
    }
    val ink = if (on) Color(0xFFE3E8E6) else FilmColors.Muted
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.height(17.dp), Alignment.Center) { FilmIcon(icon, 16.dp, ink) }
        // Smaller than the others' values: "Optical" has to fit the disc.
        Words(now, FilmType.Side.copy(lineHeight = 13.sp), color = ink)
    }
}

/** What a finger on a button does. */
internal interface SlideTold {
    /** The ruler the slide moves, or null when there is nothing to move now ([refused] says why). */
    fun look(): RulerLook?
    fun refused()
    /** The slider shows: the finger has rested a moment, or slides. */
    fun shown(finger: PointerId)
    fun pulled(pull: HandSlide.Pull?)
    /** The finger left after a slide. */
    fun lifted()
    /** The finger left without a slide, after [ms]. */
    fun tapped(ms: Long)
}

/** Press and slide on with the same finger ([HandSlide]); [box] is where this piece is on the screen. */
internal fun Modifier.slides(places: FilmPlaces, box: FilmBox, told: () -> SlideTold): Modifier = pointerInput(places, box) {
    awaitEachGesture {
        val down = awaitFirstDown()
        down.consume()
        val to = told()
        val look = to.look()
        if (look == null) {
            to.refused()
            return@awaitEachGesture
        }
        val slide = HandSlide(look.at, look.pulls)
        var shown = false
        var set = slide.at
        var at = down.position
        var time = down.uptimeMillis
        var pull: HandSlide.Pull? = null
        while (true) {
            val along = if (places.wide) (box.y + at.y / density) else (box.x + at.x / density)
            val edge = if (slide.sliding) places.atEdge(along) else 0
            val wait = if (!shown) (HandSlide.SHOW_MS - (time - down.uptimeMillis)).coerceAtLeast(1) else if (edge != 0) 16L else Long.MAX_VALUE
            val event = withTimeoutOrNull(wait) { awaitPointerEvent() }
            if (event == null) {
                if (!shown) {
                    shown = true
                    to.shown(down.id)
                    continue
                }
                slide.rested(edge, wait / 1000f)
            } else {
                val change = event.changes.firstOrNull { it.id == down.id }
                if (change == null || !change.pressed) {
                    change?.consume()
                    if (!slide.sliding) {
                        to.tapped((change?.uptimeMillis ?: time) - down.uptimeMillis)
                    } else {
                        when (pull.takeIf { change != null }) {
                            HandSlide.Pull.Auto -> look.free?.invoke()
                            HandSlide.Pull.Lock -> look.lock?.invoke()
                            null -> {}
                        }
                        to.lifted()
                    }
                    break
                }
                change.consume()
                at = change.position
                time = change.uptimeMillis
                val x = (at.x - down.position.x) / density
                val y = (at.y - down.position.y) / density
                if (places.wide) slide.moved(-y, -x) else slide.moved(x, -y)
            }
            if (!slide.sliding) continue
            if (!shown) {
                shown = true
                to.shown(down.id)
            }
            if (slide.pull != pull) {
                pull = slide.pull
                to.pulled(pull)
            }
            if (pull == null && slide.at != set) {
                set = slide.at
                // The look as it is now: its other values may have changed meanwhile.
                to.look()?.set?.invoke(set)
            }
        }
    }
}
