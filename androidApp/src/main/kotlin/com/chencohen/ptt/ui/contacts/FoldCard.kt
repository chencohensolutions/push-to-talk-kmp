package com.chencohen.ptt.ui.contacts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.ui.media.castShade
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType
import kotlin.math.roundToInt

/**
 * A folded original (ReplyFold; 2026-12-07, hen picked G, project files thread-parts/original-options.png): the
 * message's picture (or, for a text message, its words) where its thread goes on below, as a card on the chat's own
 * background inside the bubble's 1.5 dp line. Folded: the picture at 72 dp beside what it is and its time, under them
 * the thread's first part ([first]), and a foot with "↓ N more replies · time" ([more], which goes down to the next
 * part) and the pill "All ⌄". Opened in place: the picture grows to the message's own picture, as wide as the screen
 * at its kept shape and square (hen 21:00: "when expanded the image is full width as the original thread"), its
 * words under it, then the WHOLE thread ([first], then [rest] with its dividers), and "Collapse ⌃" in the foot.
 *
 * One move, one clock (hen 19:56: "every object should move from collapse to expand in straight line with ease"): a
 * tap starts one 300 ms tween ([FastOutSlowInEasing]) and every part follows that one progress, closing being the same
 * move backwards from wherever it is. Both looks are laid out together and each part is placed at the straight line
 * between its folded box and its opened one: the picture (its corner radius with it, cut around its focus at every
 * size), the words and the time, the first replies (the same chips, sliding), the later replies (from the link's place,
 * fading in over the last 60 % as the link fades out over the first 40 %), the pill on the card's bottom edge (its
 * chevron turning, its word changing at the middle) and the card itself, whose fill and line are drawn at its size of
 * the moment, so the line never tears. The row above stays put (`toggleFold`'s hold), the rows below move with the
 * card's height in the same frame.
 */
@Composable
internal fun FoldCard(
    /** The fold's key (ReplyFold.Fold.key): its move and its tags. */
    foldKey: String,
    tag: String,
    open: Boolean,
    /** Opens ([Boolean] true) or folds it, in the rows. */
    toggle: (Boolean) -> Unit,
    mine: Boolean,
    /** The picture filling the box it is given, and whether it is opened and stands still; null: a text message's card, its words in the picture's place. */
    picture: (@Composable (Modifier, settled: Boolean) -> Unit)?,
    title: String,
    time: String,
    /** The thread's first part, folded and opened alike. */
    first: (@Composable () -> Unit)?,
    /** The later replies, only opened (composed only while it is or is moving). */
    rest: (@Composable () -> Unit)?,
    /** The link down to the next part ("↓ N more replies · time"), only folded. */
    more: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
    /** Between a picture message's half bubbles (its strip's sides are the line); else a card of its own, rounded. */
    window: Boolean = true,
    /**
     * Opened, the picture is the message's own: as wide as the screen at its kept shape ([ratio], width over height),
     * square, from the card's top (2026-12-07, hen: "when expanded the image is full width as the original thread").
     * False: the picture only hints at the message's pictures shown above it (a whole message's card), going small
     * and away as it opens.
     */
    full: Boolean = true,
    ratio: Float = 1f,
    /** A card or a tray right above it in the message: one 1.5 dp line between them, the bubble's colour. */
    topLine: Boolean = false,
    /** The bubble's end (a whole message's card in its bottom half's place): its line under it too. */
    bottomLine: Boolean = false,
    /** A video's one row of controls, in the bubble's colour under the opened picture (hen, 2026-12-22: "i want the controls to be also when it as comment"). */
    controls: (@Composable () -> Unit)? = null,
    /** A long press on it (selects the message). */
    longPress: (() -> Unit)? = null,
) {
    val colour = if (mine) LibraryColors.Mine else LibraryColors.Theirs
    // Where the reader wants it now: set at the tap, so the move starts in that frame; the rows follow (open) a moment later.
    var target by remember(foldKey) { mutableStateOf(open) }
    LaunchedEffect(open) { target = open }
    val progress = remember(foldKey) { Animatable(if (open) 1f else 0f) }
    LaunchedEffect(target) { progress.animateTo(if (target) 1f else 0f, tween(FOLD_MS, easing = FastOutSlowInEasing)) }
    // The later replies exist only while it is opened or moving: a folded card at rest composes none of them.
    val showRest by remember(foldKey) { derivedStateOf { target || progress.value > 0f } }
    val settled by remember(foldKey) { derivedStateOf { target && progress.value >= 1f } }
    val tap: () -> Unit = { target = !target; toggle(target) }
    val said = stringResource(if (target) R.string.fold_close else R.string.fold_open)
    val p = { progress.value }
    val frame = if (window) Modifier.padding(start = FRAME, end = FRAME, top = if (topLine) FRAME else 0.dp, bottom = if (bottomLine) FRAME else 0.dp)
        .then(if (bottomLine) Modifier.clip(RoundedCornerShape(bottomStart = CARD_RADIUS - FRAME, bottomEnd = CARD_RADIUS - FRAME)) else Modifier)
        .background(LibraryColors.Background)
    else Modifier.clip(RoundedCornerShape(CARD_RADIUS)).background(LibraryColors.Background).border(FRAME, colour, RoundedCornerShape(CARD_RADIUS))
    // The screen's width: the opened picture's, from edge to edge as the message's pictures are.
    val screen = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp
    Layout(
        contents = listOf(
            // 0: the picture, its corners squaring from 10 dp with the move (a whole message's hint keeps them).
            {
                // Opened, it is lifted as the message's own is; what is over the card has the shadow over it (pictureShade).
                if (picture != null) Box(
                    Modifier.castShade(over = 0.dp) { if (full) p() else 0f }.graphicsLayer {
                        shape = RoundedCornerShape(if (full) PICTURE_RADIUS.toPx() * (1f - p()) else PICTURE_RADIUS.toPx())
                        clip = true
                        if (!full) alpha = (1f - p() / 0.6f).coerceIn(0f, 1f)
                    }.background(LibraryColors.OnBackground.copy(alpha = 0.08f)).testTag("$tag-picture"),
                ) { picture(Modifier.fillMaxSize(), settled) }
            },
            // 1, 2: its words, clamped to two lines and whole (the lines past two fade in over the move's second half).
            { Text(title, style = LibraryType.Message, color = LibraryColors.OnBackground, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            { Text(title, style = LibraryType.Message, color = LibraryColors.OnBackground) },
            // 3: its time.
            { Text(time, style = LibraryType.Tiny, color = LibraryColors.Muted, maxLines = 1) },
            // 4: the first part.
            { first?.invoke() },
            // 5: the later replies.
            { if (showRest) rest?.invoke() },
            // 6: the link down.
            { more?.invoke() },
            // 7: the pill.
            { FoldPill(p, tap, Modifier.testTag("$tag-pill").semantics { contentDescription = said }) },
            // 8: a video's controls, across the card.
            { if (showRest && full && controls != null) Box(Modifier.background(colour).padding(horizontal = 6.dp)) { controls() } },
        ),
        modifier = modifier.then(frame)
            .testTag(tag)
            .then(if (longPress != null) Modifier.pointerInput(foldKey) { detectTapGestures(onLongPress = { longPress() }) } else Modifier),
    ) { slots, constraints ->
        val t = p()
        fun lerp(a: Int, b: Int): Int = (a + (b - a) * t).roundToInt()
        fun lerpF(a: Float, b: Float): Float = a + (b - a) * t
        val width = constraints.maxWidth
        val side = SIDE.roundToPx()
        val inner = width - 2 * side
        val top = TOP.roundToPx()
        val bottom = BOTTOM.roundToPx()
        val hasPicture = slots[0].isNotEmpty()
        val small = SMALL.roundToPx()
        val gap = GAP.roundToPx()
        // The opened picture's box, in the card's own place: out to both screen edges (the card lies [s0] from the
        // row's start: 12 dp in from theirs, against the other side for mine) and up over the line on its top.
        val framePx = FRAME.roundToPx()
        val screenPx = screen.roundToPx()
        val s0 = if (mine) screenPx - width - framePx - EDGE.roundToPx() else EDGE.roundToPx() + framePx
        val lineTop = if (topLine) framePx else 0
        val openX = if (full) -s0 else inner - small / 2 + side
        val openY = if (full) -lineTop else top + small / 2
        val openW = if (full) screenPx else 0
        val openH = if (full) (screenPx / ratio.coerceIn(0.4f, 3f)).roundToInt() else 0
        val loose = Constraints(maxWidth = inner)

        // The time, at the words' line end; the words in what is left beside it (the same width either way: no reflow).
        val timeP = slots[3].firstOrNull()?.measure(loose)
        val tw = timeP?.width ?: 0
        val th = timeP?.height ?: 0
        val textWidth = if (hasPicture) inner - small - gap else inner
        val titleWidth = (textWidth - tw - TIME_GAP.roundToPx()).coerceAtLeast(0)
        val clamped = slots[1].firstOrNull()?.measure(Constraints(maxWidth = titleWidth))
        val whole = slots[2].firstOrNull()?.measure(Constraints(maxWidth = titleWidth))
        val ch = clamped?.height ?: 0
        val wh = whole?.height ?: 0
        val titleTopC = if (hasPicture) TITLE_TOP.roundToPx() else 0
        // Under the opened picture (or at the top, where the hint went away).
        val controlsP = slots[8].firstOrNull()?.measure(Constraints.fixedWidth(width))
        val titleTopE = if (hasPicture && full) openY + openH + (controlsP?.height ?: 0) + gap - top else 0
        val topC = maxOf(if (hasPicture) small else 0, titleTopC + maxOf(ch, th))
        val topE = titleTopE + maxOf(wh, th)

        val firstP = slots[4].firstOrNull()?.measure(loose)
        val restP = slots[5].firstOrNull()?.measure(loose)
        val pillP = slots[7].first().measure(loose)
        val moreP = slots[6].firstOrNull()?.measure(Constraints(maxWidth = (inner - pillP.width - gap).coerceAtLeast(0)))
        val fh = firstP?.height ?: 0
        val rh = restP?.height ?: 0
        val footH = maxOf(pillP.height, moreP?.height ?: 0)

        val firstYC = topC + FIRST_GAP.roundToPx()
        val firstYE = topE + FIRST_GAP.roundToPx()
        val restYC = firstYC + fh
        val restYE = firstYE + fh
        val footYC = restYC + FOOT_GAP.roundToPx()
        val footYE = restYE + rh + FOOT_GAP.roundToPx()
        val footY = lerp(footYC, footYE)
        val height = top + footY + footH + bottom

        layout(width, height) {
            val titleY = top + lerp(titleTopC, titleTopE)
            // Only the lines past two change: the clamped words give way to the whole ones in the move's second half.
            val q = ((t - 0.5f) / 0.5f).coerceIn(0f, 1f)
            val clampedOnly = wh <= ch
            clamped?.placeRelativeWithLayer(side, titleY) { alpha = if (clampedOnly) 1f else 1f - q }
            whole?.placeRelativeWithLayer(side, titleY) { alpha = if (clampedOnly) 0f else q }
            // Right after the words, as an earlier part's head has it: it moves only down with them.
            timeP?.placeRelative(side + (clamped?.width ?: 0) + TIME_GAP.roundToPx(), titleY + ((LINE.roundToPx() - th) / 2).coerceAtLeast(0))
            firstP?.placeRelative(side, top + lerp(firstYC, firstYE))
            // The later replies leave from the link's place, fading in over the last 60 %.
            // Cut at the foot, so they come out from under it as the card opens and never run under the pill.
            val restY = lerp(restYC, restYE)
            val shown = (footY - restY).coerceAtLeast(0).toFloat()
            restP?.placeRelativeWithLayer(side, top + restY) {
                alpha = ((t - 0.4f) / 0.6f).coerceIn(0f, 1f)
                clip = true
                shape = androidx.compose.foundation.shape.GenericShape { size, _ -> addRect(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, minOf(shown, size.height))) }
            }
            // The link fades out over the first 40 %, riding the foot.
            moreP?.placeRelativeWithLayer(side, top + footY + (footH - moreP.height) / 2) { alpha = (1f - t / 0.4f).coerceIn(0f, 1f) }
            // The pill on the card's bottom edge, at its end.
            pillP.placeRelative(side + inner - pillP.width, top + footY + (footH - pillP.height) / 2)
            if (hasPicture) {
                // From the 72 dp square at the words' end to the message's own picture: each edge on a straight line.
                // Drawn last: the words sliding down under it come out from under its bottom edge, never written over it.
                val x = lerp(side + inner - small, openX)
                val y = lerp(top, openY)
                val w = lerp(small, openW)
                val h = lerp(small, openH)
                // Right under it, coming in as it gets there.
                controlsP?.placeRelativeWithLayer(0, y + h) { alpha = ((t - 0.6f) / 0.4f).coerceIn(0f, 1f) }
                slots[0].first().measure(Constraints.fixed(w.coerceAtLeast(0), h.coerceAtLeast(0))).placeRelative(x, y)
            }
        }
    }
}

/** The foot's one pill: "All ⌄" folded, "Collapse ⌃" opened; its chevron turns with the move and its word changes at the middle. */
@Composable
private fun FoldPill(p: () -> Float, tap: () -> Unit, modifier: Modifier = Modifier) {
    val ink = LibraryColors.OnBackground
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).background(ink.copy(alpha = 0.10f))
            .clickable(role = Role.Button, onClick = tap)
            .padding(start = 12.dp, end = 6.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.CenterEnd) {
            // Both words laid out, so the pill keeps one width through the move.
            Text(stringResource(R.string.fold_all), style = LibraryType.Small, color = ink, maxLines = 1,
                modifier = Modifier.graphicsLayer { alpha = (1f - (p() - 0.4f) / 0.2f).coerceIn(0f, 1f) })
            Text(stringResource(R.string.fold_collapse), style = LibraryType.Small, color = ink, maxLines = 1,
                modifier = Modifier.graphicsLayer { alpha = ((p() - 0.4f) / 0.2f).coerceIn(0f, 1f) })
        }
        androidx.compose.foundation.Canvas(Modifier.padding(start = 2.dp).size(20.dp).graphicsLayer { rotationZ = 180f * p() }) {
            val w = size.width
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(w * 0.28f, w * 0.40f)
                lineTo(w * 0.5f, w * 0.62f)
                lineTo(w * 0.72f, w * 0.40f)
            }
            drawPath(
                path, ink,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round,
                ),
            )
        }
    }
}

/** "↓ 3 more replies · today 13:31" in a folded card's foot: small, muted, at its start; a tap goes down to the next part. */
@Composable
internal fun FoldMore(label: String, go: () -> Unit, tag: String) {
    Text(
        label, style = LibraryType.Tiny, color = LibraryColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = go).testTag(tag).padding(horizontal = 4.dp, vertical = 8.dp),
    )
}

/** The fold's one move. */
internal const val FOLD_MS = 300

private val FRAME = 1.5.dp
private val CARD_RADIUS = 16.dp
private val SIDE = 8.dp
private val TOP = 8.dp
private val BOTTOM = 6.dp
private val SMALL = 72.dp
/** A picture message's parts lie this far in from the row's edge (MediaTrayPart). */
private val EDGE = 12.dp
private val GAP = 10.dp
private val TIME_GAP = 8.dp
private val TITLE_TOP = 2.dp
private val FIRST_GAP = 2.dp
private val FOOT_GAP = 2.dp
private val LINE = 22.dp
private val PICTURE_RADIUS = 10.dp
