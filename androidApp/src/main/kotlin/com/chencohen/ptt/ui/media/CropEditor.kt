package com.chencohen.ptt.ui.media

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.awxkee.jxlcoder.JxlCoder
import com.chencohen.ptt.R
import com.chencohen.ptt.media.CropSquare
import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.CropContent
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/** A picture the crop editor works on (anyone's in the chat): [item] of message [messageId], its original at [source]. */
class CropTarget(val messageId: String, val item: AttachmentContent, val source: String?)

/**
 * Crop and focus (2026-11-28, hen: "pick the point of interest of every image i send ... when composing an image, by
 * default its the full width of the image and the top and bottom border can be trimmed"; "interact with no text, only
 * icons"; mocks: the Picture crop and focus design). The picture with a frame across it, the part outside dimmed: drag the
 * frame's top or bottom line (from anywhere near it) to trim, pinch to zoom in so the sides are trimmed too, drag with
 * one finger to move the picture under the frame, tap to set the point of interest (2026-11-28, hen: "i want to be
 * able to move the lines"; "zoom the image so also part of the sides will get cropped"). Narrower than 1080 pixels of
 * the original, the frame turns red and says how many are left (hen: "i want to know when i zooming pass of 1080p").
 * 1:1 makes the frame the largest square in the picture's middle and keeps it a square while its lines are dragged, until it is
 * tapped again (2026-12-31, hen: "add 1:1 ratio square assistant to crop into square"; CropSquare).
 * The reset icon brings the whole picture back ("remove the ratio buttons, add reset button"). With several pictures, a filmstrip picks one (a dot on those set), and the copy icon gives them all this one's
 * crop. The check gives [done] each changed picture's crop (null: the whole picture).
 */
@Composable
internal fun CropEditor(
    targets: List<CropTarget>,
    start: Int,
    preview: suspend (String, String) -> ByteArray?,
    done: (Map<Pair<String, String>, CropContent?>) -> Unit,
    close: () -> Unit,
) {
    if (targets.isEmpty()) return close()
    val crops = remember(targets) { mutableStateListOf<CropContent>().apply { targets.forEach { add(it.item.crop ?: CropContent()) } } }
    // Which are held square (1:1).
    val squares = remember(targets) { mutableStateListOf<Boolean>().apply { targets.forEach { add(it.item.crop?.let { c -> CropSquare.isOne(c, it.item.width, it.item.height) } == true) } } }
    var index by remember(targets) { mutableIntStateOf(start.coerceIn(0, targets.lastIndex)) }
    BackHandler(onBack = close)
    val target = targets[index]
    val crop = crops[index]
    fun set(c: CropContent) {
        crops[index] = c
    }
    Column(Modifier.fillMaxSize().background(Color(0xFF111111)).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconCircle(LibraryIcons.Close, stringResource(R.string.crop_close), onClick = close)
            Spacer(Modifier.weight(1f))
            if (targets.size > 1) Text("${index + 1} / ${targets.size}", color = Color(0xFFB9B4AE), style = LibraryType.Caption)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.size(48.dp))
        }
        // A reset, or 1:1, brings the frame to where all of what is kept shows.
        var resets by remember(targets) { mutableIntStateOf(0) }
        // The picture is laid out as it is, left to right, also in Hebrew (2026-11-28, hen: "the center point in the
        // composition is mirrored due to right to left issues").
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
            CropArea(target, crop, squares[index], resets, preview, Modifier.weight(1f).fillMaxWidth(), ::set)
        }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)) {
            val item = target.item
            if (item.width > 0 && item.height > 0) SquareButton(squares[index]) { on ->
                squares[index] = on
                // Freed, the frame stays where it is.
                if (on) {
                    set(CropSquare.largest(crop, item.width, item.height))
                    resets++
                }
            }
            IconCircle(LibraryIcons.Expand, stringResource(R.string.crop_whole), outlined = true, onClick = {
                set(CropContent())
                squares[index] = false
                resets++
            })
        }
        Spacer(Modifier.height(12.dp))
        if (targets.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            targets.forEachIndexed { i, t ->
                Thumb(t, preview, selected = i == index, set = crops[i].clean() != null, label = stringResource(R.string.crop_picture, i + 1)) { index = i }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (targets.size > 1) IconCircle(LibraryIcons.Copy, stringResource(R.string.crop_same_for_all), outlined = true, onClick = {
                // The same trim, as parts of each picture's height, and the same point; a square is one in each.
                val square = squares[index]
                for (i in crops.indices) if (i != index) {
                    val to = targets[i].item
                    crops[i] = if (square && to.width > 0 && to.height > 0) CropSquare.sameIn(crop, target.item.width, target.item.height, to.width, to.height) else crop
                    squares[i] = square && to.width > 0 && to.height > 0
                }
            })
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(56.dp).clip(CircleShape).background(LibraryColors.Writing).clickable {
                    val changed = targets.indices.mapNotNull { i ->
                        val now = crops[i].clean()
                        if (now == targets[i].item.crop) null else (targets[i].messageId to targets[i].item.id) to now
                    }.toMap()
                    done(changed)
                },
                contentAlignment = Alignment.Center,
            ) { Icon(LibraryIcons.Check, stringResource(R.string.crop_done), tint = Color.White, modifier = Modifier.size(24.dp)) }
        }
    }
}

/** A preview this wide is what a 1080p screen shows; kept narrower than this, the picture is enlarged there. */
private const val SHARP_WIDTH = 1080

/** Screen widths the size line names: the widest of these the kept part fills without being enlarged. */
private val SCREENS = listOf(1080, 1440, 2160, 2880, 4320)

private enum class Drag { TOP, BOTTOM, MOVE }

@Composable
private fun CropArea(target: CropTarget, crop: CropContent, square: Boolean, resets: Int, preview: suspend (String, String) -> ByteArray?, modifier: Modifier, set: (CropContent) -> Unit) {
    val context = LocalContext.current
    val side = with(LocalDensity.current) { maxOf(LocalConfiguration.current.screenWidthDp, LocalConfiguration.current.screenHeightDp).dp.roundToPx() }
    // The original as it is on this phone; until it is read (or when it can't be), the preview the chat shows.
    val bitmap by produceState<Bitmap?>(null, target.source, target.item.id) {
        value = withContext(Dispatchers.IO) {
            target.source?.let { decodeOriginal(context, it, side) } ?: preview(target.messageId, target.item.id)?.let { bytes ->
                runCatching { if (JxlCoder.isJXL(bytes)) JxlCoder.decode(bytes) else android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
            }
        }
    }
    val haptics = LocalHapticFeedback.current
    val current = androidx.compose.runtime.rememberUpdatedState(crop)
    val held = androidx.compose.runtime.rememberUpdatedState(square)
    BoxWithConstraints(modifier.clipToBounds()) {
        val item = target.item
        val ratio = if (item.width > 0 && item.height > 0) item.width.toFloat() / item.height else bitmap?.let { it.width.toFloat() / it.height } ?: 1f
        val boxW = constraints.maxWidth.toFloat()
        val boxH = constraints.maxHeight.toFloat()
        // Room for the size line under the frame (2026-11-28, hen: "show the resolution outside the box").
        val label = with(LocalDensity.current) { 36.dp.toPx() }
        val whole = CropContent.WHOLE.toFloat()
        // The frame's width: the screen's whenever the kept part's shape lets it fit in the height (2026-11-28, hen:
        // "the width of the rectangle should be full screen width if possible"). It holds still while a line is
        // dragged or the picture pinched, and glides to the new fit when the finger lets go.
        fun fittedW(c: CropContent) = minOf(boxW, (boxH - 2 * label).coerceAtLeast(boxH / 2) * ratio * c.keptWidth.coerceAtLeast(1) / c.kept.coerceAtLeast(1))
        var frameW by remember(target.item.id, resets, boxW, boxH) { androidx.compose.runtime.mutableFloatStateOf(fittedW(crop)) }
        fun frameLeft() = (boxW - frameW) / 2
        fun drawnW(c: CropContent) = frameW * whole / c.keptWidth.coerceAtLeast(1)
        fun drawnH(c: CropContent) = drawnW(c) / ratio
        fun frameH(c: CropContent) = drawnH(c) * c.kept / whole
        // Where the frame's top is on screen: in the middle (2026-11-28, hen: "show the selected rectangle in center of
        // screen"). While a line is dragged the picture stays put and the frame follows the finger; let go, frame and
        // picture glide back together so the frame is in the middle again.
        fun centred(c: CropContent) = (boxH - frameH(c)) / 2
        var frameTop by remember(target.item.id, resets, boxH) { androidx.compose.runtime.mutableFloatStateOf(centred(crop)) }
        val glide = androidx.compose.runtime.rememberCoroutineScope()
        val density = LocalDensity.current
        val grab = with(density) { 40.dp.toPx() }
        val sharpWidth = (item.width.toLong() * crop.keptWidth / CropContent.WHOLE).toInt()
        val sharpHeight = (item.height.toLong() * crop.kept / CropContent.WHOLE).toInt()
        val blurry = item.width > SHARP_WIDTH && sharpWidth < SHARP_WIDTH
        androidx.compose.runtime.LaunchedEffect(blurry) { if (blurry) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
        Box(
            Modifier.fillMaxSize()
                .pointerInput(target.item.id, boxW, boxH) {
                    detectTapGestures { at ->
                        val c = current.value
                        val dw = drawnW(c)
                        val dh = drawnH(c)
                        val left = frameLeft() - dw * c.left / whole
                        val top = frameTop - dh * c.top / whole
                        val x = ((at.x - left) / dw * whole).roundToInt().coerceIn(c.left, CropContent.WHOLE - c.right)
                        val y = ((at.y - top) / dh * whole).roundToInt().coerceIn(c.top, CropContent.WHOLE - c.bottom)
                        set(c.copy(focusX = x, focusY = y, hasFocus = true))
                    }
                }
                .pointerInput(target.item.id, boxW, boxH) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val start = current.value
                        val topY = frameTop
                        val bottomY = frameTop + frameH(start)
                        // The picture's size on the screen, which a dragged line doesn't change, and how far that one went.
                        val wideThen = drawnW(start)
                        val highThen = drawnH(start)
                        var pulled = 0f
                        var mode = when {
                            abs(down.position.y - topY) <= grab && abs(down.position.y - topY) <= abs(down.position.y - bottomY) -> Drag.TOP
                            abs(down.position.y - bottomY) <= grab -> Drag.BOTTOM
                            else -> Drag.MOVE
                        }
                        var moved = false
                        val slop = viewConfiguration.touchSlop
                        var travelled = 0f
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            val c = current.value
                            val most = (CropContent.WHOLE - CropContent.MIN_KEPT).toFloat()
                            if (pressed.size >= 2) {
                                // Pinch: the picture grows or shrinks around the fingers under a frame that keeps its size.
                                mode = Drag.MOVE
                                val zoom = event.calculateZoom()
                                val centroid = event.calculateCentroid()
                                val pan = event.calculatePan()
                                if (zoom != 1f || pan != Offset.Zero) {
                                    moved = true
                                    val dw = drawnW(c)
                                    val dh = drawnH(c)
                                    val left = frameLeft() - dw * c.left / whole
                                    val top = frameTop - dh * c.top / whole
                                    val fh = frameH(c)
                                    // The kept part, as parts of the picture: its width and height shrink as it grows.
                                    var kw = (c.keptWidth / zoom).coerceIn(CropContent.MIN_KEPT.toFloat(), whole)
                                    var kh = (c.kept * kw / c.keptWidth.coerceAtLeast(1)).coerceAtMost(whole)
                                    if (kh < CropContent.MIN_KEPT) { kh = CropContent.MIN_KEPT.toFloat(); kw = c.keptWidth * kh / c.kept.coerceAtLeast(1) }
                                    if (held.value) {
                                        val side = CropSquare.allowed(CropSquare.side(c, item.width) / zoom, item.width, item.height)
                                        kw = side / item.width * whole
                                        kh = side / item.height * whole
                                    }
                                    val dw2 = frameW * whole / kw
                                    val dh2 = dw2 / ratio
                                    val u = (centroid.x - left) / dw
                                    val v = (centroid.y - top) / dh
                                    val left2 = centroid.x + pan.x - u * dw2
                                    val top2 = centroid.y + pan.y - v * dh2
                                    val l = ((frameLeft() - left2) / dw2 * whole).coerceIn(0f, whole - kw)
                                    val t = ((frameTop - top2) / dh2 * whole).coerceIn(0f, whole - kh)
                                    // A frame taller than the picture now shows: it shrinks to it.
                                    val khShown = if (held.value) kh else minOf(kh, fh / dh2 * whole)
                                    var next = c.copy(left = l.roundToInt(), right = (whole - kw - l).roundToInt().coerceAtLeast(0), top = t.roundToInt(), bottom = (whole - khShown - t).roundToInt().coerceAtLeast(0))
                                    if (next.hasFocus) next = next.copy(focusX = next.focusX.coerceIn(next.left, CropContent.WHOLE - next.right), focusY = next.focusY.coerceIn(next.top, CropContent.WHOLE - next.bottom))
                                    set(next)
                                }
                                event.changes.forEach { it.consume() }
                                continue
                            }
                            val change = pressed.first()
                            val delta = change.position - change.previousPosition
                            travelled += delta.getDistance()
                            if (!moved && travelled < slop) continue
                            moved = true
                            change.consume()
                            val dh = drawnH(c)
                            val dw = drawnW(c)
                            val d = delta.y / dh * whole
                            if (held.value && mode != Drag.MOVE) {
                                // 1:1: the other line stays, and the sides follow so it is still a square. It may go past the
                                // screen's sides while it is dragged; let go, all of it is back on the screen.
                                pulled += delta.y
                                val was = bottomY - topY
                                val high = if (mode == Drag.TOP) minOf(was - pulled, bottomY) else minOf(was + pulled, boxH - topY)
                                val next = CropSquare.dragged(start, item.width, item.height, high / highThen * item.height, byTop = mode == Drag.TOP)
                                frameW = wideThen * next.keptWidth / whole
                                if (mode == Drag.TOP) frameTop = bottomY - highThen * next.kept / whole
                                set(next)
                                continue
                            }
                            when (mode) {
                                Drag.TOP -> {
                                    // The line follows the finger over a picture that stays put.
                                    val t = (c.top + d).coerceIn(0f, most - c.bottom).coerceAtLeast(c.top - frameTop / dh * whole)
                                    frameTop += (t - c.top) / whole * dh
                                    set(c.copy(top = t.roundToInt()).let { if (it.hasFocus) it.copy(focusY = it.focusY.coerceIn(it.top, CropContent.WHOLE - it.bottom)) else it })
                                }
                                Drag.BOTTOM -> {
                                    val room = (boxH - frameTop - frameH(c)) / dh * whole
                                    val b = (c.bottom - d).coerceIn(0f, most - c.top).coerceAtLeast(c.bottom - room)
                                    set(c.copy(bottom = b.roundToInt()).let { if (it.hasFocus) it.copy(focusY = it.focusY.coerceIn(it.top, CropContent.WHOLE - it.bottom)) else it })
                                }
                                Drag.MOVE -> {
                                    // The picture follows the finger under the frame.
                                    val dy = (-d).coerceIn(-c.top.toFloat(), c.bottom.toFloat())
                                    val dx = (-delta.x / dw * whole).coerceIn(-c.left.toFloat(), c.right.toFloat())
                                    set(c.copy(top = (c.top + dy).roundToInt(), bottom = (c.bottom - dy).roundToInt(), left = (c.left + dx).roundToInt(), right = (c.right - dx).roundToInt()))
                                }
                            }
                        }
                        if (!moved) return@awaitEachGesture
                        // Frame and picture glide together: to the width that fits, and to the middle.
                        val c = current.value
                        val fromTop = frameTop
                        val fromW = frameW
                        val toW = fittedW(c)
                        val toTop = (boxH - toW * c.kept / (c.keptWidth.coerceAtLeast(1) * ratio)) / 2
                        if (abs(toTop - fromTop) > 0.5f || abs(toW - fromW) > 0.5f) glide.launch {
                            androidx.compose.animation.core.animate(0f, 1f, animationSpec = androidx.compose.animation.core.tween(250)) { v, _ ->
                                frameW = fromW + (toW - fromW) * v
                                frameTop = fromTop + (toTop - fromTop) * v
                            }
                        }
                    }
                },
        ) {
            val dw = drawnW(crop)
            val dh = drawnH(crop)
            val imageLeft = frameLeft() - dw * crop.left / whole
            val imageTop = frameTop - dh * crop.top / whole
            val fh = frameH(crop)
            val edge = if (blurry) Color(0xFFFF5A4E) else Color.White
            bitmap?.let { b ->
                val image = remember(b) { b.asImageBitmap() }
                Box(Modifier.fillMaxSize().drawBehind {
                    drawImage(
                        image,
                        dstOffset = androidx.compose.ui.unit.IntOffset(imageLeft.roundToInt(), imageTop.roundToInt()),
                        dstSize = androidx.compose.ui.unit.IntSize(dw.roundToInt().coerceAtLeast(1), dh.roundToInt().coerceAtLeast(1)),
                    )
                })
            }
            Box(Modifier.fillMaxSize().drawBehind {
                val dim = Color(0x99000000)
                val right = frameLeft() + frameW
                val bottom = frameTop + fh
                drawRect(dim, Offset.Zero, Size(size.width, frameTop))
                drawRect(dim, Offset(0f, bottom), Size(size.width, size.height - bottom))
                drawRect(dim, Offset(0f, frameTop), Size(frameLeft().coerceAtLeast(0f), fh))
                drawRect(dim, Offset(right, frameTop), Size((size.width - right).coerceAtLeast(0f), fh))
                val line = 2.dp.toPx()
                drawRect(edge, Offset(frameLeft(), frameTop), Size(frameW, line))
                drawRect(edge, Offset(frameLeft(), bottom - line), Size(frameW, line))
                if (crop.left > 0 || crop.right > 0 || frameW < size.width) {
                    drawRect(edge, Offset(frameLeft(), frameTop), Size(line, fh))
                    drawRect(edge, Offset(right - line, frameTop), Size(line, fh))
                }
                // Thirds, as a guide to the composition.
                val faint = Color(0x59FFFFFF)
                for (i in 1..2) {
                    drawRect(faint, Offset(frameLeft() + frameW * i / 3, frameTop), Size(1f, fh))
                    drawRect(faint, Offset(frameLeft(), frameTop + fh * i / 3), Size(frameW, 1f))
                }
            })
            Handle(stringResource(R.string.crop_top), with(density) { frameTop.toDp() }, boxW, edge)
            Handle(stringResource(R.string.crop_bottom), with(density) { (frameTop + fh).toDp() }, boxW, edge)
            // The kept part's size in the original's pixels, and the widest screen it fills without being enlarged
            // (2026-11-28, hen: "see the dimensions of the cropped section and what is the maximum resolution it is
            // without scaling"); red below 1080 ("i want to know when i zooming pass of 1080p").
            // In numbers and symbols only, left to right in any language: the size, then the widest screen it fills
            // without being enlarged, or "< 1080p" in red (hen: "don't write עד, think about better solution").
            if (item.width > 0 && item.height > 0) {
                val below = frameTop + fh + 8.dp.value * density.density
                val y = if (below + label <= boxH + 4) below else (frameTop - label).coerceAtLeast(0f)
                val fills = SCREENS.lastOrNull { it <= sharpWidth }
                val ltr = LibraryType.Caption.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr)
                Row(
                    Modifier.align(Alignment.TopCenter).offset(y = with(density) { y.toDp() }),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        "$sharpWidth × $sharpHeight", color = Color.White, style = ltr,
                        modifier = Modifier.background(if (blurry) Color(0xFFFF5A4E) else Color(0xFF2A2A2A), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                    Text(
                        if (fills == null) "< ${SHARP_WIDTH}p" else "${fills}p", color = if (fills == null) Color.White else Color(0xFFB9B4AE), style = ltr,
                        modifier = Modifier.background(if (fills == null) Color(0xFFFF5A4E) else Color(0xFF2A2A2A), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                }
            }
            if (crop.hasFocus) {
                val x = with(density) { (imageLeft + dw * crop.focusX / whole).toDp() }
                val y = with(density) { (imageTop + dh * crop.focusY / whole).toDp() }
                val focusLabel = stringResource(R.string.crop_focus)
                Box(
                    Modifier.offset(x - 22.dp, y - 22.dp).size(44.dp).border(2.dp, Color.White, CircleShape).semantics { contentDescription = focusLabel },
                    contentAlignment = Alignment.Center,
                ) { Box(Modifier.size(6.dp).background(Color.White, CircleShape)) }
            }
        }
    }
}

@Composable
private fun Handle(label: String, y: Dp, width: Float, color: Color) {
    val w = with(LocalDensity.current) { width.toDp() }
    Box(Modifier.offset(w / 2 - 32.dp, y - 12.dp).size(64.dp, 24.dp).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(48.dp, 6.dp).background(color, RoundedCornerShape(3.dp)))
    }
}

@Composable
private fun IconCircle(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, outlined: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(if (outlined) 52.dp else 48.dp).clip(CircleShape)
            .then(if (outlined) Modifier.border(1.dp, Color(0xFF555555), CircleShape) else Modifier).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = Color(0xFFF2F0ED), modifier = Modifier.size(22.dp)) }
}

/** 1:1: teal while the frame is held square ([on]), as crop is once set; a tap frees it. */
@Composable
private fun SquareButton(on: Boolean, turn: (Boolean) -> Unit) {
    val label = stringResource(R.string.crop_square)
    Box(
        Modifier.size(52.dp).clip(CircleShape).background(if (on) LibraryColors.Accent else Color.Transparent)
            .then(if (on) Modifier else Modifier.border(1.dp, Color(0xFF555555), CircleShape))
            .toggleable(on, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = turn)
            .semantics { contentDescription = label }.testTag("crop-square"),
        contentAlignment = Alignment.Center,
    ) { Text("1:1", color = Color(0xFFF2F0ED), style = LibraryType.Caption) }
}

@Composable
private fun Thumb(target: CropTarget, preview: suspend (String, String) -> ByteArray?, selected: Boolean, set: Boolean, label: String, onClick: () -> Unit) {
    val bitmap by produceState(drawnPicture(target.messageId, target.item), target.messageId, target.item.id) {
        if (value != null) return@produceState
        val bytes = preview(target.messageId, target.item.id) ?: return@produceState
        value = withContext(Dispatchers.Default) {
            runCatching { if (JxlCoder.isJXL(bytes)) JxlCoder.decode(bytes) else android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
    }
    Box(
        Modifier.size(52.dp).then(if (selected) Modifier.border(2.dp, Color.White, RoundedCornerShape(10.dp)).padding(4.dp) else Modifier)
            .clip(RoundedCornerShape(8.dp)).background(Color(0xFF2A2A2A)).clickable(onClick = onClick).semantics { contentDescription = label },
    ) {
        bitmap?.let { Image(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (set) Box(Modifier.align(Alignment.TopEnd).padding(3.dp).size(8.dp).background(LibraryColors.Accent, CircleShape))
    }
}
