package com.chencohen.ptt.ui.media

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.spring
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import com.chencohen.ptt.util.Elapsed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import com.chencohen.ptt.R
import com.chencohen.ptt.media.PictureGroups
import com.chencohen.ptt.media.PictureReel
import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.ChatRow
import com.chencohen.ptt.messaging.MediaKind
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.ui.contacts.replyThumb
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.PrimaryButton
import com.chencohen.ptt.ui.style.LibraryType
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

// Pictures of a message taken close together, one place in the chat (2026-12-31, hen: "group images in a message so i could
// swipe left or right between images"; mock picture-groups/, C2 "the strip inside the bubble"): the big one, turned by a
// swipe, and a strip of small ones in the message's bubble under it. Which are together, and which is the main one, are
// sharedLogic's PictureGroups; here they are drawn and turned.

/**
 * Which picture of each group is the big one now, by the group's row ([ChatRow.MediaItem]'s key); none said: its main one.
 * The chat's own, forgotten as it is left. The viewer over the chat turns it too, so closing it goes back into the picture it left.
 */
internal object TurnedPictures {
    private val big = mutableStateMapOf<String, String>()

    operator fun get(group: String): String? = big[group]
    fun turn(group: String, picture: String) { if (big[group] != picture) big[group] = picture }
    fun forget() = big.clear()
}

/** The picture of this row that is the big one now (a row of one item: that one). */
internal fun ChatRow.MediaItem.bigNow(): AttachmentContent {
    val together = pictures ?: return item
    val all = items
    return TurnedPictures[key]?.let { id -> all.firstOrNull { it.id == id } } ?: all[together.main - together.first]
}

/** What the chat gives a group's row: [row], and what holding a small picture offers ([reply] to it, [showFirst], [split] before it; null: not here). */
internal class Together(
    val row: ChatRow.MediaItem,
    val reply: ((itemId: String) -> Unit)?,
    val showFirst: ((itemId: String) -> Unit)?,
    val split: ((itemId: String) -> Unit)?,
    /** Where the strip lies: a swipe on it is its own, and answers nothing. */
    val strip: (LayoutCoordinates) -> Unit,
)

/** A group being turned: its [pager], and whether a finger turned it last ([byHand]) or a tap, the viewer or a jump did. */
internal class Turning(val pager: PagerState) {
    var byHand by mutableStateOf(false)

    /** Where the strip's reel is. */
    val reel = ReelPlace(pager)

    /** The place whose small picture is lit: under the finger, the one it would stop at; the reel's while that is moved; else [big]. */
    fun lit(big: Int): Int = if (reel.byHand) pager.currentPage else if (!byHand) big else if (pager.isScrollInProgress) pager.targetPage else pager.currentPage
}

/** The turning of the group [key] of [ids], whose big picture is at [big]. */
@Composable
internal fun rememberTurning(key: String, ids: List<String>, big: Int): Turning {
    val idsNow = rememberUpdatedState(ids)
    val turning = remember(key) { Turning(PagerState(currentPage = big) { idsNow.value.size }) }
    LaunchedEffect(turning) {
        turning.pager.interactionSource.interactions.collect {
            if (it is DragInteraction.Start) {
                turning.byHand = true
                launch(start = CoroutineStart.UNDISPATCHED) { turning.reel.letGo() }
            }
        }
    }
    // Come to rest after a finger: that one is the big one.
    LaunchedEffect(turning) {
        snapshotFlow { turning.pager.isScrollInProgress }.collect { moving ->
            if (!moving && turning.byHand) idsNow.value.getOrNull(turning.pager.currentPage)?.let { TurnedPictures.turn(key, it) }
        }
    }
    // The reel came to rest: the one under the ring is the big one. Those that passed weren't, so only their pictures showed.
    LaunchedEffect(turning) {
        snapshotFlow { turning.reel.rests }.drop(1).collect { idsNow.value.getOrNull(turning.pager.currentPage)?.let { TurnedPictures.turn(key, it) } }
    }
    val scope = rememberCoroutineScope()
    // Turned from elsewhere (a small one tapped, the viewer, a jump): it goes there. A finger on it wins.
    LaunchedEffect(turning, big) {
        val pager = turning.pager
        if (turning.byHand && pager.isScrollInProgress || pager.currentPage == big && !pager.isScrollInProgress) return@LaunchedEffect
        turning.byHand = false
        // At once: it leaves from where it is before the big one moves.
        scope.launch(start = CoroutineStart.UNDISPATCHED) { turning.reel.goTo(big) }
        pager.animateScrollToPage(big)
    }
    return turning
}

/** The big picture of a group in a frame of the main one's shape ([ratio]); a swipe turns to the one beside it (mirrored in Hebrew). */
@Composable
internal fun TurnedPicture(turning: Turning, ids: List<String>, ratio: Float, turns: Boolean, picture: @Composable (place: Int) -> Unit) {
    HorizontalPager(
        turning.pager, Modifier.fillMaxWidth().aspectRatio(ratio).testTag("group-picture"),
        key = { ids.getOrNull(it) ?: it }, userScrollEnabled = turns,
    ) { picture(it) }
}

/**
 * A small picture's height; its width is its own shape's (2026-12-31, hen: "fixed height with variable width to respect the
 * image aspect ratio"; then "the thumbnail should be a little bigger": it was 45).
 */
private val SMALL = 52.dp

/**
 * How a strip looks: its pictures [thick] across it, each as long as its own shape ([shapeOf]); [along], the room at each end of
 * one, and [across], over and under it; its [corner]; the ring's [line], its outer edge [out] of the picture. [vertical]: a column.
 */
private class StripLook(
    val thick: Dp, val along: Dp, val across: Dp, val corner: Dp, val line: Dp, val out: Dp, val vertical: Boolean = false,
    val shapeOf: (AttachmentContent) -> Float,
) {
    val high: Dp get() = thick + across * 2
    fun long(item: AttachmentContent): Dp = if (vertical) thick / shapeOf(item) else thick * shapeOf(item)
    fun wide(item: AttachmentContent): Dp = if (vertical) thick else long(item)
}

/** The chat's: a ring of 1.5 dp, 2 dp off its picture (2026-12-31, hen chose "a thin ring"). */
private val CHAT_LOOK = StripLook(SMALL, along = 3.5.dp, across = 3.5.dp, corner = 9.dp, line = 1.5.dp, out = 3.5.dp, shapeOf = PictureGroups::smallShape)

/**
 * The viewer's, Journal's reel (its SetReel; 2026-12-31, hen: "in image view show the thumbnails bigger. get the ui from journal"):
 * 76 dp high, 3 dp apart, 4 dp corners, an outline of 2 dp on the picture's edge; lying on its side a column, 88 dp wide in 100.
 */
private val VIEWER_LOOK = StripLook(76.dp, along = 1.5.dp, across = 4.dp, corner = 4.dp, line = 2.dp, out = 0.dp, shapeOf = PictureGroups::reelShape)
private val SIDE_LOOK = StripLook(88.dp, along = 1.5.dp, across = 6.dp, corner = 4.dp, line = 2.dp, out = 0.dp, vertical = true, shapeOf = PictureGroups::reelShape)

/** The viewer's reel's height, and its width when it is a column. */
internal val REEL_HIGH = VIEWER_LOOK.high
internal val REEL_SIDE = SIDE_LOOK.high

/**
 * Where a strip's reel is under its ring ([PictureReel]): with the big one as a finger turns it ([pager], whose page [without]
 * isn't in the strip; under 0: none); under a finger of its own ([drag], [settle]); or gliding to one the big one is sent to from
 * elsewhere ([goTo]), as the pager jumps over what is between. While a finger has it, and until it rests after ([byHand]), the big
 * one is turned to whatever is under the ring ([turnTo]). Read as the strip is placed and drawn, so nothing is composed again.
 */
internal class ReelPlace(private val pager: PagerState, private val without: () -> Int = { -1 }) {
    /** The strip's pictures, as they are laid out. */
    var reel by mutableStateOf(PictureReel(emptyList()))

    private var own by mutableFloatStateOf(0f)
    // Which drag or glide has the reel; 0: none, it is with the pager, but for what is left ([lag]) of where it was let go.
    private var led by mutableIntStateOf(0)
    private var lag by mutableFloatStateOf(0f)
    private var last = 0
    private var heading = -1
    private var held = false

    /** From a drag of the reel until it rests after it: the reel picks the big one, which is only passing (Journal's). */
    var byHand by mutableStateOf(false)
        private set

    /** How many times it came to rest so, or was let go by a finger on the big one: the one shown then is chosen. */
    var rests by mutableIntStateOf(0)
        private set

    private val paged: Float get() = PictureReel.skipping(pager.currentPage + pager.currentPageOffsetFraction, without())

    val offset: Float get() = if (led != 0) own else reel.offset(paged) + lag
    val place: Float get() = reel.place(offset)

    private fun take(): Int {
        own = offset
        lag = 0f
        led = ++last
        return led
    }

    /** A finger on the reel moved [by] to the right. Answers whether it just began. */
    fun drag(by: Float, mirrored: Boolean): Boolean {
        val begins = !held
        if (begins) {
            held = true
            byHand = true
            heading = -1
            take()
        }
        own = reel.dragged(own, by, mirrored)
        return begins
    }

    /** The finger let go of the reel, going [velocity] of its own offset a second: picture [to] comes to the middle, those on the way passing. */
    suspend fun settle(to: Int, velocity: Float) {
        held = false
        glide(to, turns = true) { from, end, at -> animate(from, end, velocity, spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.5f)) { v, _ -> at(v) } }
    }

    /** Picture [to] comes to the middle; call it before the pager is sent there, in a scope of its own. */
    suspend fun goTo(to: Int) {
        if (led != 0 && heading == to) return
        held = false
        byHand = false
        glide(to, turns = false) { from, end, at -> animate(from, end, animationSpec = tween(200, easing = FastOutSlowInEasing)) { v, _ -> at(v) } }
    }

    private suspend fun glide(to: Int, turns: Boolean, move: suspend (from: Float, end: Float, at: (Float) -> Unit) -> Unit) {
        if (reel.isEmpty) return
        heading = to
        val mine = take()
        try {
            move(own, reel.offset(to.toFloat())) { if (led == mine) own = it }
            if (turns && led == mine) turnTo(to)
            // The big one may still be on its way, or not have left yet.
            withTimeoutOrNull(1_000) { snapshotFlow { led != mine || abs(paged - to) < 0.02f }.first { it } }
        } finally {
            if (led == mine) letGo()
        }
    }

    /** The big one becomes picture [at], at once; answers whether it was another. */
    suspend fun turnTo(at: Int): Boolean {
        val page = PictureReel.page(at, without())
        if (pager.currentPage == page && abs(pager.currentPageOffsetFraction) < 0.001f) return false
        try {
            pager.scrollToPage(page)
        } catch (stopped: CancellationException) {
            // A finger on the big one stopped it: not the end of who asked.
            if (!currentCoroutineContext().isActive) throw stopped
            return false
        }
        return true
    }

    private fun rest() {
        if (!byHand) return
        byHand = false
        rests++
    }

    /** It came to rest, or a finger is on the big one: the reel is with that again, catching up if it was elsewhere. */
    suspend fun letGo() {
        rest()
        if (led == 0) return
        val behind = offset - reel.offset(paged)
        led = 0
        heading = -1
        held = false
        val mine = ++last
        lag = behind
        try {
            if (abs(behind) >= 1f) animate(behind, 0f, animationSpec = tween(120)) { v, _ -> if (last == mine) lag = v }
        } finally {
            if (last == mine) lag = 0f
        }
    }

    /** The strip went, or can't be moved any more, perhaps under a finger: the reel is with the big one at once. */
    fun leave() {
        rest()
        last++
        led = 0
        lag = 0f
        heading = -1
        held = false
    }
}

/**
 * A reel of small pictures ([picture], by its place), all in their full colours, under a ring that stays in the middle (2026-12-31,
 * hen: "makes the selected image at the middle of the screen and swiping will move the reel below the rectangle"): [place] says
 * where it is. The ring is as long as what is under it: white, but on a light bubble, where that wouldn't be seen, in its words'
 * colour ([ink]). A finger moves the reel ([drags]; [held]: it began), and the big one changes with it, to the one under the ring,
 * with a tick (2026-12-31, hen: "the images should change while swiping the reel"; as Journal's); let go, the nearest one comes to the middle.
 */
@Composable
private fun Strip(
    pictures: List<AttachmentContent>, place: ReelPlace, look: StripLook, ink: Color, modifier: Modifier, drags: Boolean,
    held: () -> Unit = {}, picture: @Composable (at: Int) -> Unit,
) {
    val density = LocalDensity.current
    val down = look.vertical
    val mirrored = !down && LocalLayoutDirection.current == LayoutDirection.Rtl
    val haptic = LocalHapticFeedback.current
    val widths = remember(pictures, look, density) { with(density) { pictures.map { look.long(it).roundToPx() + look.along.roundToPx() * 2 } } }
    val reel = remember(place, widths) { PictureReel(widths).also { place.reel = it } }
    val scope = rememberCoroutineScope()
    val decay = rememberSplineBasedDecay<Float>()
    val heldNow by rememberUpdatedState(held)
    DisposableEffect(place, drags) { onDispose { place.leave() } }
    LaunchedEffect(place, reel) {
        snapshotFlow { if (place.byHand) reel.stop(place.offset) else -1 }.collect { at ->
            if (at >= 0 && place.turnTo(at)) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    val colour = if (ink.luminance() > 0.5f) Color.White else ink
    BoxWithConstraints(
        modifier.then(if (down) Modifier.fillMaxHeight().width(look.high) else Modifier.fillMaxWidth().height(look.high)).clipToBounds()
            .draggable(
                rememberDraggableState { by -> if (place.drag(by, mirrored)) heldNow() }, if (down) Orientation.Vertical else Orientation.Horizontal, enabled = drags,
                onDragStopped = { right ->
                    val velocity = if (mirrored) right else -right
                    val to = reel.stop(decay.calculateTargetValue(place.offset, velocity))
                    scope.launch(start = CoroutineStart.UNDISPATCHED) { place.settle(to, velocity) }
                },
            )
            .drawWithContent {
                drawContent()
                val line = look.line.toPx()
                // The middle of its line, round the picture under it.
                val out = look.out.toPx() - line / 2
                val long = reel.ring(place.place) - look.along.toPx() * 2 + out * 2
                val thick = look.thick.toPx() + out * 2
                val ring = if (down) Size(thick, long) else Size(long, thick)
                drawRoundRect(
                    colour, Offset((size.width - ring.width) / 2, (size.height - ring.height) / 2), ring,
                    CornerRadius((look.corner.toPx() + out).coerceAtLeast(0f)), Stroke(line),
                )
            },
    ) {
        val room = if (down) constraints.maxHeight else constraints.maxWidth
        // Those out of sight aren't made; half a strip more at each end, for a quick one.
        val seen by remember(place, reel, room) { derivedStateOf { reel.seen(place.offset, room, spare = room / 2) } }
        val shown = seen
        Layout({ for (at in shown) key(pictures[at].id) { Box { picture(at) } } }, Modifier.fillMaxSize()) { all, space ->
            val placed = all.mapIndexed { i, one -> widths[shown.first + i].let { long -> one.measure(if (down) Constraints.fixed(space.maxWidth, long) else Constraints.fixed(long, space.maxHeight)) } }
            layout(space.maxWidth, space.maxHeight) {
                // Mirrored in Hebrew.
                placed.forEachIndexed { i, one ->
                    val begins = reel.begins(shown.first + i, place.offset, room).roundToInt()
                    if (down) one.place(0, begins) else one.placeRelative(begins, 0)
                }
            }
        }
    }
}

/** The viewer's strip: every picture and video of [message] in [pictures], the [lit] one on the screen, its reel at [place]; a tap goes to one ([show]). [side]: a column. */
@Composable
internal fun ViewerStrip(message: TextMessage, pictures: List<AttachmentContent>, lit: Int, place: ReelPlace, preview: suspend (messageId: String, itemId: String) -> ByteArray?, modifier: Modifier = Modifier, side: Boolean = false, show: (at: Int) -> Unit) {
    val look = if (side) SIDE_LOOK else VIEWER_LOOK
    Strip(pictures, place, look, Color.White, modifier.testTag("viewer-strip"), drags = true) { at ->
        SmallPicture(message, pictures[at], look, at, pictures.size, lit = at == lit, main = false, replied = false, preview = preview, show = { show(at) }, tag = "viewer-small")
    }
}

/** The small pictures of a group and its line ([line]), in the message's bubble under the big one. */
@Composable
internal fun SmallPictures(
    message: TextMessage,
    together: Together,
    turning: Turning,
    big: Int,
    line: String,
    ink: Color,
    preview: suspend (messageId: String, itemId: String) -> ByteArray?,
    /** Messages are being selected: a tap or a hold is that. */
    select: (() -> Unit)?,
    selecting: Boolean,
) {
    val row = together.row
    val pictures = row.items
    val main = row.pictures?.let { it.main - it.first } ?: 0
    val lit = turning.lit(big).coerceIn(0, pictures.lastIndex)
    val scope = rememberCoroutineScope()
    val turn = { at: Int ->
        // One tapped while the reel still goes: both leave from where they are now.
        if (turning.reel.byHand) {
            scope.launch(start = CoroutineStart.UNDISPATCHED) { turning.reel.goTo(at) }
            scope.launch { turning.pager.animateScrollToPage(at) }
        }
        turning.byHand = false
        TurnedPictures.turn(row.key, pictures[at].id)
    }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp)) {
        Strip(
            pictures, turning.reel, CHAT_LOOK, ink, Modifier.testTag("group-strip").onGloballyPositioned { together.strip(it) },
            // While messages are being selected the big one doesn't turn either.
            drags = !selecting, held = { turning.byHand = false },
        ) { at ->
            val item = pictures[at]
            SmallPicture(
                message, item, CHAT_LOOK, at, pictures.size, lit = at == lit, main = at == main, replied = item.id in row.replied, preview = preview,
                show = { if (selecting && select != null) select() else turn(at) },
                select = select?.takeIf { selecting || together.reply == null && together.showFirst == null && together.split == null },
                reply = together.reply?.let { r -> { r(item.id) } },
                showFirst = together.showFirst?.takeIf { at != main }?.let { f -> { f(item.id) } },
                split = together.split?.takeIf { at > 0 }?.let { f -> { f(item.id) } },
            )
        }
        Text(line, color = ink.copy(alpha = 0.7f), style = LibraryType.Tiny, maxLines = 1, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 5.dp))
    }
}

/** One small picture, as wide as its own shape, a play mark on a video: a tap makes it the big one, holding it offers Reply and, on my own message, Show first and Split here. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SmallPicture(
    message: TextMessage,
    item: AttachmentContent,
    look: StripLook,
    at: Int,
    of: Int,
    lit: Boolean,
    main: Boolean,
    replied: Boolean,
    preview: suspend (messageId: String, itemId: String) -> ByteArray?,
    show: () -> Unit,
    /** Instead of the menu. */
    select: (() -> Unit)? = null,
    reply: (() -> Unit)? = null,
    showFirst: (() -> Unit)? = null,
    split: (() -> Unit)? = null,
    tag: String = "group-small",
) {
    var menu by remember(item.id) { mutableStateOf(false) }
    val thumb = replyThumb(message, item.id, preview)
    val focus = item.crop?.focusInCrop
    val align = if (focus == null) Alignment.Center else BiasAbsoluteAlignment(focus.first * 2 - 1, focus.second * 2 - 1)
    val label = stringResource(if (item.kind == MediaKind.VIDEO) R.string.media_video_n else R.string.group_photo_n, at + 1, of)
    val first = stringResource(R.string.media_shows_first)
    Box(
        (if (look.vertical) Modifier.padding(horizontal = look.across, vertical = look.along) else Modifier.padding(horizontal = look.along, vertical = look.across)).fillMaxSize().clip(RoundedCornerShape(look.corner)).testTag("$tag-${item.id}")
            .combinedClickable(onLongClick = { if (select != null) select() else if (reply != null || showFirst != null || split != null) menu = true }, onClick = show)
            .semantics {
                contentDescription = label
                selected = lit
                if (main) stateDescription = first
            },
    ) {
        Box(Modifier.matchParentSize().background(Color(0x33000000))) {
            if (thumb != null) Image(thumb, null, Modifier.matchParentSize(), alignment = align, contentScale = ContentScale.Crop)
        }
        if (item.kind == MediaKind.VIDEO) VideoMark(item.durationMs, look.wide(item), Modifier.align(Alignment.BottomStart))
        // The main one, and those with replies (seen under the big picture once turned to).
        if (main) Mark(Modifier.align(Alignment.TopStart).testTag("group-main")) { Icon(LibraryIcons.StarFilled, null, tint = Color.White, modifier = Modifier.size(11.dp)) }
        if (replied) Mark(Modifier.align(Alignment.BottomEnd).testTag("group-replied-${item.id}")) { Icon(LibraryIcons.Reply, null, tint = Color.White, modifier = Modifier.size(11.dp)) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (reply != null) DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_reply)) }, leadingIcon = { Icon(LibraryIcons.Reply, null) },
                modifier = Modifier.testTag("group-reply"), onClick = { menu = false; reply() },
            )
            if (showFirst != null) DropdownMenuItem(
                text = { Text(stringResource(R.string.media_show_first)) }, leadingIcon = { Icon(LibraryIcons.Star, null) },
                modifier = Modifier.testTag("group-show-first"), onClick = { menu = false; showFirst() },
            )
            if (split != null) DropdownMenuItem(
                text = { Text(stringResource(R.string.media_split_here)) }, leadingIcon = { Icon(LibraryIcons.LinkBroken, null) },
                modifier = Modifier.testTag("group-split"), onClick = { menu = false; split() },
            )
        }
    }
}

/** A small dark round mark in a corner of a small picture. */
@Composable
private fun Mark(modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.padding(3.dp).size(17.dp).background(Color(0xB3000000), CircleShape), contentAlignment = Alignment.Center) { content() }
}

/** On a small video [wide] wide (Journal's reel's): ▶ and its length ("0:12"), when that is known and there is room for it. */
@Composable
private fun VideoMark(lengthMs: Long, wide: Dp, modifier: Modifier) {
    Row(
        modifier.padding(2.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(3.dp)).padding(horizontal = 3.dp, vertical = 1.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(LibraryIcons.Play, null, tint = Color.White, modifier = Modifier.size(10.dp))
        if (lengthMs > 0 && wide >= 48.dp) Text(Elapsed.long(lengthMs / 1000), color = Color.White, style = LibraryType.Tiny, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** The round link's size on a seam. */
internal val SEAM = 36.dp

/**
 * The link on the seam before a picture (2026-12-31, hen: "manually grouping more images in that massage or split group"):
 * teal with a chain's link while it is [joined] with the one before it, an outline with a broken one while they are apart;
 * a tap turns it. In the draft and in Group pictures.
 */
@Composable
internal fun SeamButton(itemId: String, joined: Boolean, modifier: Modifier = Modifier, turn: () -> Unit) {
    val label = stringResource(R.string.media_with_before)
    Box(
        modifier.size(SEAM).clip(CircleShape)
            .background(if (joined) LibraryColors.Accent else LibraryColors.Background)
            .then(if (joined) Modifier else Modifier.border(1.5.dp, LibraryColors.Muted, CircleShape))
            .toggleable(joined, role = Role.Switch) { turn() }
            .semantics { contentDescription = label }.testTag("group-seam-$itemId"),
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (joined) LibraryIcons.Link else LibraryIcons.LinkBroken, null, tint = if (joined) Color.White else LibraryColors.OnBackground, modifier = Modifier.size(20.dp))
    }
}

/**
 * Group pictures, in the chat's sheet: my sent [message]'s pictures in their order, small, a link on each seam. Done tells
 * the chat what changed ([done]: whether each such picture is with the one before it now); closed otherwise, nothing does.
 */
@Composable
internal fun GroupPictures(message: TextMessage, preview: suspend (messageId: String, itemId: String) -> ByteArray?, done: (Map<String, Boolean>) -> Unit) {
    val all = message.media?.items.orEmpty()
    // Only the seams turned here; the rest are as the message has them.
    var turned by remember(message.id) { mutableStateOf(emptyMap<String, Boolean>()) }
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).testTag("group-pictures")) {
        Text(stringResource(R.string.media_group_pictures), color = LibraryColors.OnBackground, style = LibraryType.RowTitle, modifier = Modifier.padding(horizontal = 20.dp))
        Text(stringResource(R.string.media_group_note), color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 14.dp))
        LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            items(all.size, key = { all[it].id }) { at ->
                val item = all[at]
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (PictureGroups.hasSeam(all, at)) {
                        val joined = turned[item.id] ?: PictureGroups.joined(all, at)
                        SeamButton(item.id, joined, Modifier.padding(horizontal = 6.dp)) { turned = turned + (item.id to !joined) }
                    } else if (at > 0) Box(Modifier.width(12.dp))
                    val label = if (item.kind == MediaKind.FILE) item.name else stringResource(R.string.group_photo_n, at + 1, all.size)
                    Box(
                        Modifier.height(72.dp).width(72.dp * PictureGroups.smallShape(item)).clip(shape).background(LibraryColors.Background).semantics { contentDescription = label },
                        contentAlignment = Alignment.Center,
                    ) {
                        val thumb = replyThumb(message, item.id, preview)
                        val focus = item.crop?.focusInCrop
                        if (thumb != null) Image(thumb, null, Modifier.matchParentSize(), alignment = if (focus == null) Alignment.Center else BiasAbsoluteAlignment(focus.first * 2 - 1, focus.second * 2 - 1), contentScale = ContentScale.Crop)
                        if (item.kind == MediaKind.VIDEO) VideoMark(item.durationMs, 72.dp * PictureGroups.smallShape(item), Modifier.align(Alignment.BottomStart))
                        if (item.kind == MediaKind.FILE) Text(item.name, color = LibraryColors.Muted, style = LibraryType.Tiny, maxLines = 3, modifier = Modifier.padding(6.dp))
                    }
                }
            }
        }
        PrimaryButton(
            stringResource(R.string.together_done),
            onClick = { done(turned.filter { (id, joined) -> all.indexOfFirst { it.id == id }.let { PictureGroups.hasSeam(all, it) && PictureGroups.joined(all, it) != joined } }) },
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp).testTag("group-pictures-done"),
        )
    }
}
