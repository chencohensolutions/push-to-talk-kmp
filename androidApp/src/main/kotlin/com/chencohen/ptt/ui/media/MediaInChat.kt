package com.chencohen.ptt.ui.media

import com.chencohen.ptt.messaging.lateAt
import com.chencohen.ptt.messaging.shownAt
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.draw.drawWithCache
import com.chencohen.ptt.ui.contacts.liveCaret
import com.chencohen.ptt.ui.contacts.LiveTime
import com.chencohen.ptt.ui.contacts.myMiddleBubble
import com.chencohen.ptt.R
import com.chencohen.ptt.media.ChatShape
import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.MediaKind
import com.chencohen.ptt.messaging.MessageStatus
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.ui.contacts.ink
import com.chencohen.ptt.ui.contacts.myHalfBubble
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import kotlinx.coroutines.Dispatchers
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInWindow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.collectAsState
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

/**
 * Out to the screen's edges through the chat's side padding ([side] each side; 2026-11-27, hen: pictures as wide as
 * the screen).
 */
internal fun Modifier.bleed(side: androidx.compose.ui.unit.Dp): Modifier = this.then(
    Modifier.layout { measurable, constraints ->
        val extra = (side * 2).roundToPx()
        val width = constraints.maxWidth + extra
        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
        layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
    },
)

/**
 * The pictures drawn lately, by "<message>/<item>", so scrolling back doesn't decode them again: an eighth of what the
 * app may hold (about 30 screen-wide previews on an S25), at least 96 MB.
 */
private val drawn = object : LruCache<String, Bitmap>(maxOf(96L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 8).toInt()) {
    override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
}

/** Where each picture of the chat lies on screen now, by "<message>/<item>" (the viewer's transition). */
internal val pictureBounds = java.util.concurrent.ConcurrentHashMap<String, PictureBounds>()

/**
 * A picture's place in the window: [whole] is all of it, even the part scrolled out of the chat, and [visible] only the
 * part showing (2026-12-03, hen: a picture partly scrolled out opened from its visible part only, squashed).
 */
internal class PictureBounds(val whole: androidx.compose.ui.geometry.Rect, val visible: androidx.compose.ui.geometry.Rect)

/**
 * Which drawing of a picture the viewer grows out of and shrinks back into, by "message/item": the one last tapped (the
 * message's own picture, or its thread's part showing it, 2026-11-29, hen: "when opening an image in thread segment it
 * should transition exactly as original image is opened"). Only it writes [pictureBounds] while it is claimed.
 */
internal val pictureOwner = java.util.concurrent.ConcurrentHashMap<String, Any>()

/** This phone's switch, Settings › Talk › Pictures and videos as squares (ChatShape), for the pictures of a chat: only what draws one reads it. */
internal val LocalSquares = androidx.compose.runtime.compositionLocalOf { true }

/** The switch [LocalSquares] carries, as it is now, for a chat in any window. */
@Composable
internal fun rememberSquares(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val flow = remember(context) { com.chencohen.ptt.messagingState(context) }
    val on by remember(flow) { flow.map { it.talkSettings.squares }.distinctUntilChanged() }.collectAsState(remember(flow) { flow.value.talkSettings.squares })
    return on
}

/** Where all of [item] lies in a frame of [width] by [height] it fills, cut around its point of interest. */
private fun coverOf(item: AttachmentContent, width: Int, height: Int): com.chencohen.ptt.media.PictureGroups.Cover {
    val shape = if (item.width > 0 && item.height > 0) item.shownWidth.toFloat() / item.shownHeight else 1f
    val focus = item.crop?.focusInCrop ?: (0.5f to 0.5f)
    return com.chencohen.ptt.media.PictureGroups.cover(width.toFloat(), height.toFloat(), shape, focus.first, focus.second)
}

/**
 * Fills its box with [item]'s own shape, cut to the box as its picture is: a video's view stretches what it plays to
 * itself, so in the chat's square an upright one has to be as tall as it is.
 */
private fun Modifier.cutAs(item: AttachmentContent): Modifier = this.fillMaxSize().clipToBounds().layout { measurable, constraints ->
    val whole = coverOf(item, constraints.maxWidth, constraints.maxHeight)
    val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(whole.width.roundToInt().coerceAtLeast(1), whole.height.roundToInt().coerceAtLeast(1)))
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(whole.left.roundToInt(), whole.top.roundToInt()) }
}

/** Where [item] drawn in [coords] lies: all of it, also what its frame there cuts off, so the viewer grows out of it unsquashed. */
private fun cutBoundsOf(coords: androidx.compose.ui.layout.LayoutCoordinates, item: AttachmentContent): PictureBounds {
    val whole = coverOf(item, coords.size.width, coords.size.height)
    val at = coords.positionInWindow()
    return PictureBounds(
        androidx.compose.ui.geometry.Rect(androidx.compose.ui.geometry.Offset(at.x + whole.left, at.y + whole.top), androidx.compose.ui.geometry.Size(whole.width, whole.height)),
        coords.boundsInWindow(),
    )
}

/** Keeps [pictureBounds] of [key] while this drawing is the one claimed (or none is); [claim] makes it the one. */
private class PictureSpot(private val key: String) {
    private var bounds: PictureBounds? = null
    fun placed(at: PictureBounds) {
        bounds = at
        val owner = pictureOwner[key]
        if (owner == null || owner === this) pictureBounds[key] = at
    }
    fun claim() {
        pictureOwner[key] = this
        bounds?.let { pictureBounds[key] = it }
    }
}

/** The pictures loaded here that have HDR, by [drawnKey]. */
private val glowing = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()

/**
 * The chat's window shows HDR while a picture with HDR is on the screen (hen, 2026-12-28: "when scrolling on an hdr image the view should
 * change to hdr"). By what [list] has in view: its rows are made a screen ahead and kept a while after.
 */
@Composable
internal fun HdrInView(list: androidx.compose.foundation.lazy.LazyListState, rows: com.chencohen.ptt.messaging.ChatRows) {
    val latest = androidx.compose.runtime.rememberUpdatedState(rows)
    val on by remember(list) {
        androidx.compose.runtime.derivedStateOf {
            glowing.isNotEmpty() && list.layoutInfo.visibleItemsInfo.any { info ->
                val row = latest.value.index[info.key]?.let { latest.value.rows.getOrNull(it) }?.let(::picturesOf)
                row?.full?.firstOrNull()?.let { drawnKey(row.message.id, it) in glowing } == true
            }
        }
    }
    HdrWindow(on)
}

/** The picture drawn in the chat, if it is kept (the viewer shows it at once). */
internal fun drawnPicture(messageId: String, item: AttachmentContent): Bitmap? = drawn.get(drawnKey(messageId, item))

/**
 * The picture of [item] in [messageId] for the floating chat (its centre and its bubble, FloatingPictures): decoded once,
 * kept with the chat's, so the chat and the drawer draw the same bitmap.
 */
internal suspend fun floatingPicture(messageId: String, item: AttachmentContent, preview: suspend (String, String) -> ByteArray?): Bitmap? =
    loadPicture(messageId, item, preview)

/** A drawn picture's key: its message, item and preview (a new composition makes new previews, 2026-11-28). */
private fun drawnKey(messageId: String, item: AttachmentContent) = "$messageId/${item.id}/${item.previews.firstOrNull()?.blob.orEmpty()}"

/**
 * Pictures are read, decoded and handed to the GPU here, two at a time, never on the main thread (2026-11-28, hen:
 * "the scroll is jaggy, load images just before the scroll reveals them, on a background thread").
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private val decoding = Dispatchers.Default.limitedParallelism(2)
private val loadScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + decoding)
private val loading = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<Bitmap?>>()

/**
 * The picture of [itemId] in [messageId], decoded once however many ask (the picture on screen and the prefetcher). A
 * hardware bitmap is made from it on this background thread, so its upload to the GPU doesn't stall a frame the first
 * time it is drawn.
 */
private suspend fun loadPicture(messageId: String, item: AttachmentContent, preview: suspend (String, String) -> ByteArray?): Bitmap? {
    val itemId = item.id
    val key = drawnKey(messageId, item)
    drawn.get(key)?.let { return it }
    // Started only once it is in the map, so its own removal can't run before it is put there.
    val job = loading.computeIfAbsent(key) {
        loadScope.async(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                val bytes = preview(messageId, itemId) ?: return@async null
                val decoded = com.chencohen.ptt.media.PreviewPicture.decode(bytes, hardware = true) ?: return@async null
                val ready = if (decoded.config == Bitmap.Config.HARDWARE) decoded else decoded.copy(Bitmap.Config.HARDWARE, false)?.also { decoded.recycle() } ?: decoded.also { it.prepareToDraw() }
                drawn.put(key, ready)
                if (ready.hasGainmap()) glowing[key] = true
                ready
            } finally {
                loading.remove(key)
            }
        }
    }
    job.start()
    return job.await()
}

/** How many rows ahead in the scroll's direction, and behind it, have their pictures loaded before they show. */
private const val AHEAD = 8
private const val BEHIND = 3

/**
 * A row of the chat as the prefetcher sees it: which pictures of [message] it shows at the screen's width ([full]; the
 * one on the screen first, then those a swipe turns to) or as the tiny one in a thread part's corner ([thumb]).
 */
private class PictureRow(val message: TextMessage, val full: List<AttachmentContent>, val thumb: AttachmentContent?)

/** The pictures [row] shows: a message's picture, or the one a thread's later part shows (its message's); null: none. */
private fun picturesOf(row: com.chencohen.ptt.messaging.ChatRow): PictureRow? = when (row) {
    // (A picture message is a row for each picture.)
    is com.chencohen.ptt.messaging.ChatRow.MediaItem -> if (row.pictures != null) {
        val all = row.items
        val at = all.indexOf(row.bigNow())
        PictureRow(row.bubble.message, listOfNotNull(all.getOrNull(at), all.getOrNull(at + 1), all.getOrNull(at - 1)), null)
    } else row.item.takeIf { it.kind == MediaKind.IMAGE || it.kind == MediaKind.VIDEO }?.let { PictureRow(row.bubble.message, listOf(it), null) }
    is com.chencohen.ptt.messaging.ChatRow.Piece -> {
        val picture = row.root.media?.items?.let { items -> items.firstOrNull { it.id == row.item } ?: items.firstOrNull { it.kind != MediaKind.FILE } }
            ?.takeIf { it.kind != MediaKind.FILE }
        val wide = picture != null && row.item.isNotEmpty() && row.latest
        if (picture == null) null else PictureRow(row.root, if (wide) listOf(picture) else emptyList(), if (wide) null else picture)
    }
    else -> null
}

/**
 * Loads the pictures of the rows about to scroll into view, in the direction the chat is scrolling, so each has its
 * bitmap before its row comes on screen. [list] is the chat's (upside down: item 0 is the newest) and [rows] its rows
 * as it draws them: messages, and the later parts of threads, whose picture is their message's (2026-11-29, hen: "it's
 * happening when revealing threads"); [thumb] loads a part's tiny picture.
 */
@Composable
internal fun PrefetchPictures(list: androidx.compose.foundation.lazy.LazyListState, rows: com.chencohen.ptt.messaging.ChatRows, preview: suspend (String, String) -> ByteArray?, thumb: suspend (TextMessage, AttachmentContent) -> Unit) {
    val latest = androidx.compose.runtime.rememberUpdatedState(rows)
    androidx.compose.runtime.LaunchedEffect(list) {
        var lastFirst = -1
        var older = true
        androidx.compose.runtime.snapshotFlow {
            val visible = list.layoutInfo.visibleItemsInfo
            Triple(list.firstVisibleItemIndex, visible.map { it.key }, latest.value)
        }.collectLatest { (first, keys, all) ->
            if (lastFirst >= 0 && first != lastFirst) older = first > lastFirst
            lastFirst = first
            val goingOlder = older
            // Which pictures, worked out off the main thread too (2026-11-28, hen: "move all logic to the background").
            withContext(decoding) {
                // The newest and the oldest row on screen (the rows are newest first: older is further on).
                val places = keys.mapNotNull { all.index[it] }
                val newest = places.minOrNull() ?: 0
                val oldest = places.maxOrNull() ?: newest
                val last = all.rows.lastIndex
                val to = (oldest + if (goingOlder) AHEAD else BEHIND).coerceAtMost(last)
                val from = (newest - if (goingOlder) BEHIND else AHEAD).coerceAtLeast(0)
                if (from > to) return@withContext
                // Nearest first, in the scroll's direction.
                val order = if (goingOlder) (oldest..to) + (newest downTo from) else (newest downTo from) + (oldest..to)
                for (i in order) {
                    val row = picturesOf(all.rows.getOrNull(i) ?: continue) ?: continue
                    row.full.forEach { item -> loadPicture(row.message.id, item, preview) }
                    row.thumb?.let { thumb(row.message, it) }
                }
            }
        }
    }
}

/**
 * Shared pictures, videos and files in the chat (2026-11-28, hen; docs/screens/conversation.md, "Shared pictures"):
 * each picture or video as wide as the screen, in its shape there (ChatShape), between two half bubbles on the sender's side, in their
 * bubble's colour. The top one says who sent them in a group (theirs), else when they were taken; the bottom one holds
 * the caption and the time, and on mine moves as my text bubbles do (dashed while it goes, the dashes growing as its
 * previews upload, whole on the server, filled once every phone has it). A file is a row in the same frame. The preview comes from what the phone
 * keeps, or quietly from the server. In the chat each part is a row of the list ([MediaTopPart], [MediaItemPart],
 * [MediaTrayPart], [MediaBottomPart]); this is the message whole, of the same parts.
 */
@Composable
internal fun MediaMessage(
    message: TextMessage,
    preview: suspend (messageId: String, itemId: String) -> ByteArray?,
    open: (messageId: String, itemId: String) -> Unit,
    retry: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** Mine: how far it got (the half bubbles' line and fill). */
    reach: com.chencohen.ptt.messaging.ReadMarks.Reach? = null,
    /** Mine, uploading its previews: how far (0 to 1). */
    progress: Float? = null,
    /** Theirs in a group: the sender's name, on the top half bubble. */
    author: String? = null,
    /** Theirs, sent before its caption: the caption as they write it (Live typing), with their caret. */
    liveEdit: com.chencohen.ptt.messaging.LiveEdit? = null,
) {
    val media = message.media ?: return
    val look = mediaLook(message, reach, progress)
    // Whole, where it isn't rows of a list (a thread's page shows what it answers): the same parts the chat's rows are.
    Column(modifier.fillMaxWidth(), horizontalAlignment = look.side) {
        val items = media.items
        MediaTopPart(message, look, author, over = items.firstOrNull()?.let { it.kind != MediaKind.FILE && it.text.isBlank() } == true)
        media.items.indices.forEach { index ->
            MediaItemPart(message, index, look, preview, open, retry, select = null, selecting = false, texting = false, setText = { _, _ -> }, removeItem = {}, trayBefore = false, under = items.getOrNull(index - 1)?.kind == MediaKind.IMAGE, closes = message.outgoing && media.quiet && index == items.lastIndex)
        }
        MediaBottomPart(message, look, retry, under = items.lastOrNull()?.kind == MediaKind.IMAGE, select = null, selecting = false, liveEdit = liveEdit, caption = null, startEdit = null, edit = null, editChange = {}, editDone = {}, editGone = {}, foot = null)
    }
}

/**
 * The photo series (hen, 2026-12-28; docs/screens/series.md) in the chat: [mine], my message that can still grow; [coming], theirs
 * that more photos are being taken for now, with their writers' [names]; [joining], mine with a photo that hasn't gone yet; [open], the series' camera ([adds]: for more photos in [mine]).
 */
internal data class Growth(
    val mine: String? = null,
    val coming: Set<String> = emptySet(),
    val open: ((words: String, adds: Boolean) -> Unit)? = null,
    val names: Map<String, String> = emptyMap(),
    val joining: Set<String> = emptySet(),
)

internal val LocalGrowth = androidx.compose.runtime.compositionLocalOf { Growth() }

/** "3 photos · 1 video", for a message with more than one of them; "" else. */
@Composable
private fun howMany(items: List<AttachmentContent>): String {
    val photos = items.count { it.kind == MediaKind.IMAGE }
    val videos = items.count { it.kind == MediaKind.VIDEO }
    if (photos + videos < 2) return ""
    return listOfNotNull(
        photos.takeIf { it > 0 }?.let { androidx.compose.ui.res.pluralStringResource(R.plurals.chat_photos, it, it) },
        videos.takeIf { it > 0 }?.let { androidx.compose.ui.res.pluralStringResource(R.plurals.chat_videos, it, it) },
    ).joinToString(" · ")
}

/**
 * How a picture message's parts are drawn, the same for each of its rows: whose it is, how far mine got ([look]: the
 * half bubbles' line and fill; [progress]: its previews going up), and its ink.
 */
internal class MediaLook(
    val mine: Boolean,
    val failed: Boolean,
    val quiet: Boolean,
    val look: com.chencohen.ptt.ui.contacts.BubbleLook?,
    val progress: Float?,
    val ink: Color,
    val side: Alignment.Horizontal,
) {
    val muted: Color get() = ink.copy(alpha = 0.7f)
}

@Composable
internal fun mediaLook(message: TextMessage, reach: com.chencohen.ptt.messaging.ReadMarks.Reach?, progress: Float?): MediaLook {
    val mine = message.outgoing
    val growth = LocalGrowth.current
    // Dashed only while something of it hasn't gone, a photo that joined it too; that more can join is said in words (hen, 2026-12-28).
    val going = mine && message.id in growth.joining && message.status != MessageStatus.FAILED
    val look = if (mine) com.chencohen.ptt.ui.contacts.rememberBubbleLook(if (going) com.chencohen.ptt.messaging.ReadMarks.Reach.SENDING else reach ?: com.chencohen.ptt.messaging.ReadMarks.Reach.RECEIVED) else null
    return MediaLook(
        mine = mine, failed = mine && message.status == MessageStatus.FAILED, quiet = message.media?.quiet == true || !mine && message.id in growth.coming, look = look, progress = progress,
        ink = look?.ink() ?: LibraryColors.OnTheirs, side = if (mine) Alignment.End else Alignment.Start,
    )
}

/**
 * Theirs sent before the caption (2026-11-30, hen: "exactly the same as live-typing a message"): 0 while it is written,
 * in their live bubble's look (their colour's outline, the fill half there), easing to 1 as it came (or closed by
 * itself), solid in place in one move as their live bubble turns into its message.
 */
@Composable
private fun settledOf(quiet: Boolean): Float {
    val settled = remember { androidx.compose.animation.core.Animatable(if (quiet) 0f else 1f) }
    androidx.compose.runtime.LaunchedEffect(quiet) {
        settled.animateTo(if (quiet) 0f else 1f, androidx.compose.animation.core.tween(com.chencohen.ptt.ui.contacts.MORPH_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    return settled.value
}

@Composable
private fun Modifier.half(l: MediaLook, top: Boolean): Modifier {
    if (l.look != null) return this.myHalfBubble(l.look, top, l.progress)
    // Their outline is their live bubble's: their colour (the chat's, or the member's in a group: MemberHue), never grey.
    val s = settledOf(l.quiet)
    return this.then(if (s < 1f) Modifier.border(1.dp, LibraryColors.TheirLine.copy(alpha = 0.5f * (1f - s)), halfShape(top)) else Modifier)
        .background(LibraryColors.Theirs.copy(alpha = 0.5f + 0.5f * s), halfShape(top))
}

@Composable
private fun Modifier.middle(l: MediaLook): Modifier {
    if (l.look != null) return this.then(Modifier.myMiddleBubble(l.look, l.progress))
    val s = settledOf(l.quiet)
    val c = LibraryColors.TheirLine.copy(alpha = 0.5f * (1f - s))
    return this.then(if (s < 1f) Modifier.drawBehind {
        val w = 1.dp.toPx()
        drawLine(c, androidx.compose.ui.geometry.Offset(w / 2, 0f), androidx.compose.ui.geometry.Offset(w / 2, size.height), w)
        drawLine(c, androidx.compose.ui.geometry.Offset(size.width - w / 2, 0f), androidx.compose.ui.geometry.Offset(size.width - w / 2, size.height), w)
    } else Modifier).background(LibraryColors.Theirs.copy(alpha = 0.5f + 0.5f * s))
}

/** A picture message's top half bubble: who, in a group ([author]); else when its pictures were taken. [over]: a picture is right below it, whose shadow falls on it. */
@Composable
internal fun androidx.compose.foundation.layout.ColumnScope.MediaTopPart(message: TextMessage, l: MediaLook, author: String?, over: Boolean) {
    val media = message.media ?: return
    val taken = takenAndWhere(media.items) { wasLive(message, it) }
    // A first film that says it was live has that strip between: the picture's shadow falls on the strip, not here
    // (2026-12-31, hen: "the shadow is not when supposed to be").
    val noted = media.items.isNotEmpty() && changeAt(media.items, 0) { wasLive(message, it) } != null
    Box(Modifier.align(l.side)) {
        Column(Modifier.padding(horizontal = 12.dp).width(com.chencohen.ptt.ui.contacts.bubbleMaxWidth()).half(l, top = true).pictureShade(over = over && !noted).padding(horizontal = 14.dp, vertical = if (author != null || taken != null) 6.dp else 5.dp)) {
            if (author != null) Text(author, color = if (com.chencohen.ptt.ui.contacts.LocalMemberHues.current.isEmpty()) LibraryColors.Accent else LibraryColors.OnTheirs, style = LibraryType.Small)
            if (taken != null) Text(taken, color = l.muted, style = LibraryType.Tiny, maxLines = takenLines(media.items), overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

/**
 * Item [index] of a picture message: the strips of the bubble over it (its words, where and when it was taken where
 * that changed) and the picture, video or file itself. [trayBefore]: the replies under the item before it reach this
 * one, so the 2 dp between two pictures aren't left (2026-11-29, hen: "there is thin white space between the border
 * and the image, it should be connected"). [frame] goes round the picture alone (the chat: its own swipe, and where it
 * lies).
 */
@Composable
internal fun androidx.compose.foundation.layout.ColumnScope.MediaItemPart(
    message: TextMessage,
    index: Int,
    l: MediaLook,
    preview: suspend (messageId: String, itemId: String) -> ByteArray?,
    open: (messageId: String, itemId: String) -> Unit,
    retry: (String) -> Unit,
    select: (() -> Unit)?,
    selecting: Boolean,
    texting: Boolean,
    setText: (itemId: String, text: String) -> Unit,
    removeItem: (itemId: String) -> Unit,
    trayBefore: Boolean,
    /** A picture is right above it: its shadow falls on the strips here. */
    under: Boolean,
    /** Another picture is right below its video's controls: its shadow falls on them. */
    over: Boolean = false,
    /** Its place shows this instead (ReplyFold: the picture is shown once, in its thread's latest part). */
    fold: (@Composable () -> Unit)? = null,
    /** The fold is opened in place: [fold]'s line stays on top and the picture shows under it. */
    foldOpen: Boolean = false,
    /** [fold] is the picture's card (G), with its words in it: none above it here. */
    card: Boolean = false,
    /** Nothing of the bubble follows this item: a video's controls, or the strip of [together], are its end. */
    closes: Boolean = false,
    /** Pictures taken close together: [index] is the big one of them, the others are in the strip under it. */
    together: Together? = null,
    frame: @Composable (picture: @Composable () -> Unit) -> Unit = { it() },
) {
    val media = message.media ?: return
    val item = media.items.getOrNull(index) ?: return
    val ink = l.ink
    // Where this row starts in the message: a group's first picture.
    val first = together?.row?.at ?: index
    // Its words above it being written now (after Aa).
    var writing by remember(message.id, item.id) { mutableStateOf(false) }
    // Said once on top for them all; above a picture only where its place or time changed from the one before,
    // in a strip of the bubble (2026-11-28, hen: "show less redundancy about time and location"; "no chip, make
    // the details above the image").
    // (When a group was taken is under its strip.)
    val change = if (together == null) changeAt(media.items, index) { wasLive(message, it) } else if (first > 0) placeOf(media.items[first])?.takeIf { it != placeOf(media.items[first - 1]) } else null
    // The picture's own shadow falls on the strip right over it (its fold's line or card is there instead when it has one).
    val lifted = item.kind != MediaKind.FILE && fold == null
    // Words written above this picture, in a strip of the bubble (2026-11-28, hen: "add text above any image").
    if (card) {
        // Its words are the card's title.
    } else if (writing) {
        Box(Modifier.align(l.side).padding(horizontal = 12.dp).width(com.chencohen.ptt.ui.contacts.bubbleMaxWidth()).middle(l).pictureShade(under = under, over = lifted && change == null)) {
            TextAbove(item.text, ink) { save, text ->
                writing = false
                if (save) setText(item.id, text)
            }
        }
    } else if (item.text.isNotBlank()) {
        Box(Modifier.align(l.side).padding(horizontal = 12.dp).width(com.chencohen.ptt.ui.contacts.bubbleMaxWidth()).middle(l).pictureShade(under = under, over = lifted && change == null)) {
            // Close to its picture (2026-11-28, hen: "the text should be closer to the related image ... above the
            // time without spacing"): room above it, none under it when the time follows.
            Text(item.text, color = ink, style = LibraryType.Message, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = if (first == 0) 0.dp else 10.dp, bottom = if (change != null) 0.dp else 4.dp))
        }
    }
    // Its own place and time, right above it, under the words above it (2026-11-28, hen: "the date belongs to
    // the lower image, it should be below the text").
    if (change != null) Box(Modifier.align(l.side).padding(horizontal = 12.dp).width(com.chencohen.ptt.ui.contacts.bubbleMaxWidth()).middle(l).pictureShade(under = under && (card || item.text.isBlank() && !writing), over = lifted)) {
        PictureNote(change, color = l.muted, top = if (item.text.isNotBlank() && !writing) 0.dp else 6.dp)
    } else if (first > 0 && !writing && item.text.isBlank() && !card && !trayBefore && media.items[first - 1].kind != MediaKind.VIDEO) Spacer(Modifier.height(2.dp))
    if (fold != null) { fold(); if (!foldOpen) return }
    val clip = remember(message.id, item.id) { ClipPlay() }
    val tapped = {
        when {
            selecting && select != null -> select()
            l.failed -> retry(message.id)
            else -> open(message.id, item.id)
        }
    }
    if (together != null) {
        val pictures = together.row.items
        val ids = pictures.map { it.id }
        val big = ids.indexOf(item.id).coerceAtLeast(0)
        val turning = rememberTurning(together.row.key, ids, big)
        val main = media.items[together.row.pictures?.main ?: first]
        frame {
            TurnedPicture(turning, ids, pictureRatio(message, main.id), turns = !selecting) { place ->
                val one = pictures.getOrNull(place) ?: return@TurnedPicture
                Picture(
                    message, one, preview, select = select, cut = true,
                    words = if (texting && l.mine && !media.quiet && one.id == item.id) ({ writing = true; select?.invoke(); Unit }) else null,
                    remove = if (texting && l.mine && !media.quiet && one.id == item.id) ({ removeItem(one.id); select?.invoke(); Unit }) else null,
                    onClick = { if (one.id == item.id || selecting || l.failed) tapped() else open(message.id, one.id) },
                )
            }
        }
        // The strip, in the bubble: with the bottom half or the replies right under it, one with them.
        Box(
            Modifier.align(l.side).padding(horizontal = 12.dp).width(com.chencohen.ptt.ui.contacts.bubbleMaxWidth())
                .then(if (closes) Modifier.half(l, top = false) else Modifier.middle(l)).pictureShade(under = true, over = over),
        ) {
            SmallPictures(message, together, turning, big, takenTogether(pictures), ink, preview, select = select, selecting = selecting)
        }
        return
    }
    frame {
        when (item.kind) {
            MediaKind.IMAGE, MediaKind.VIDEO -> Picture(
                    message, item, preview, select = select, clip = clip,
                    // Aa writes above it; the selection ends so the keyboard and taps belong to the words.
                    words = if (texting && l.mine && !media.quiet) ({ writing = true; select?.invoke(); Unit }) else null,
                    remove = if (texting && l.mine && !media.quiet && media.items.size > 1) ({ removeItem(item.id); select?.invoke(); Unit }) else null,
                    onClick = tapped,
                )
            else -> FileRow(item) { if (!selecting) open(message.id, item.id) }
        }
    }
    // A video's controls, in the bubble under its picture, whose shadow falls on them (hen, 2026-12-22: "one row one
    // deck but keep the video width full screen width with the shadow").
    if (item.kind == MediaKind.VIDEO) Box(
        Modifier.align(l.side).padding(horizontal = 12.dp).width(com.chencohen.ptt.ui.contacts.bubbleMaxWidth())
            .then(if (closes) Modifier.half(l, top = false) else Modifier.middle(l)).pictureShade(under = true, over = over).padding(horizontal = 6.dp),
    ) { VideoStrip(message, item, clip, ink, open = tapped) }
}

/**
 * Replies to one picture, fused under it edge to edge (2026-11-29, hen: "see the comments in feed"; Fable's "Under"),
 * so the next picture starts where they end: drawn as the message's own middle strip, the same width and look as its
 * halves, so it doesn't tear from them (hen: "the bubble get tares"). Square where a part of the bubble follows it,
 * its side lines running straight on into that part; where none does ([end]: my caption still being written under the
 * chat) it is the bubble's end there, rounded as a bubble's bottom is (hen: "it is still torn. also, don't show border
 * radius in the white board"). Before the message's next picture it stays open too, so the two pictures' threads read
 * as one message (hen: "there should be connected this two images"). [under]: the picture is right above it, and its
 * shadow falls on it; [over]: the message's next picture is right below it, and so does its.
 */
@Composable
internal fun androidx.compose.foundation.layout.ColumnScope.MediaTrayPart(l: MediaLook, end: Boolean, under: Boolean, over: Boolean = false, tray: @Composable () -> Unit) {
    Box(Modifier.align(l.side).padding(horizontal = 12.dp).width(com.chencohen.ptt.ui.contacts.bubbleMaxWidth()).then(if (end) Modifier.half(l, top = false) else Modifier.middle(l)).pictureShade(under = under, over = over, onTop = true)) { tray() }
}

/** The photo series under its message: mine takes more photos (Add photos), or theirs says more are on their way. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.SeriesPart(message: TextMessage, ink: Color, selecting: Boolean) {
    val growth = LocalGrowth.current
    val open = growth.open
    if (message.outgoing) {
        if (growth.mine != message.id || message.status == MessageStatus.FAILED || open == null || selecting) return
        Row(
            Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp, bottom = 2.dp).clip(CircleShape).border(1.2.dp, ink.copy(alpha = 0.6f), CircleShape)
                .testTag("series-add").clickable { open("", true) }.heightIn(min = 44.dp).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(LibraryIcons.Series, null, tint = ink, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.series_add), color = ink, style = LibraryType.Small)
        }
    } else if (message.id in growth.coming) {
        Row(Modifier.padding(top = 2.dp).testTag("series-coming"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(7.dp).background(LibraryColors.Accent, CircleShape))
            Text(stringResource(R.string.series_coming, (message.author ?: message.user).let { growth.names[it] ?: it }), color = ink, style = LibraryType.Tiny)
        }
    }
}

/** A picture message's bottom half bubble: the caption and the time, and the whole message's replies as its [foot]. */
@Composable
internal fun androidx.compose.foundation.layout.ColumnScope.MediaBottomPart(
    message: TextMessage,
    l: MediaLook,
    retry: (String) -> Unit,
    /** A picture is right above it: its shadow falls on it. */
    under: Boolean,
    select: (() -> Unit)?,
    selecting: Boolean,
    liveEdit: com.chencohen.ptt.messaging.LiveEdit?,
    /** Theirs sent first, its caption still being written (ChatRow.MediaBottom.caption): drawn as their live bubble is. */
    caption: com.chencohen.ptt.messaging.ChatRow.LiveDraft?,
    startEdit: ((caret: Int) -> Unit)?,
    edit: com.chencohen.ptt.ui.contacts.Editing?,
    editChange: (androidx.compose.ui.text.input.TextFieldValue) -> Unit,
    editDone: (save: Boolean) -> Unit,
    editGone: () -> Unit,
    foot: (@Composable (androidx.compose.ui.graphics.Color) -> Unit)?,
) {
    val media = message.media ?: return
    val mine = l.mine
    val failed = l.failed
    val ink = l.ink
    val muted = l.muted
    // Mine sent before the caption: the caption box under the chat is its bottom half while I write it.
    if (mine && media.quiet) return
    if (edit != null) {
        CaptionEdit(edit, under, editChange, editDone, editGone)
        return
    }
    val late = message.lateAt
    val arrived = late?.let { stringResource(R.string.chat_arrived_at, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it))) }
    val time = remember(message.shownAt, arrived) { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(message.shownAt)) + (arrived?.let { " · $it" } ?: "") }
    // The bottom half bubble: the caption and the time.
    var layout by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    val captionPlace = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(2) }
    Box(Modifier.align(l.side)) {
    Column(
        Modifier.padding(horizontal = 12.dp).width(com.chencohen.ptt.ui.contacts.bubbleMaxWidth()).half(l, top = false).pictureShade(under = under)
            .then(if (failed) Modifier.clickable { retry(message.id) } else Modifier)
            .onGloballyPositioned { captionPlace[0] = it }
            .then(
                // A double tap anywhere on the bottom half (as on a text bubble, 2026-11-24): on the caption the
                // caret at that character, elsewhere at its end.
                if (startEdit != null && !selecting) Modifier.pointerInput(message.id) {
                    detectTapGestures(
                        onLongPress = select?.let { s -> { _: androidx.compose.ui.geometry.Offset -> s() } },
                        onDoubleTap = { at ->
                            val half = captionPlace[0]
                            val text = captionPlace[1]
                            val lines = layout
                            val caret = if (half != null && text != null && lines != null && half.isAttached && text.isAttached) {
                                val p = text.localPositionOf(half, at)
                                if (p.x >= 0f && p.y >= 0f && p.x <= text.size.width && p.y <= text.size.height) lines.getOffsetForPosition(p) else media.caption.length
                            } else media.caption.length
                            startEdit(caret)
                        },
                    )
                } else Modifier,
            )
            .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 7.dp),
    ) {
        // Their caption being written: their words with their caret and the clock's time, as their live bubble.
        if (caption != null) {
            com.chencohen.ptt.ui.contacts.LiveWords(caption.text, caption.caret, 0f)
            LiveTime(caption.time, caption.who != null)
            foot?.let { f -> androidx.compose.runtime.CompositionLocalProvider(com.chencohen.ptt.ui.contacts.LocalFootBottom provides 7.dp) { f(ink) } }
            return@Column
        }
        val live = liveEdit?.text
        if (live != null || media.caption.isNotBlank()) Text(
            live ?: media.caption, color = ink, style = LibraryType.Message, onTextLayout = { layout = it },
            modifier = Modifier.onGloballyPositioned { captionPlace[1] = it }
                .then(if (live != null && liveEdit.selEnd >= 0) Modifier.liveCaret(layout, liveEdit.selStart, liveEdit.selEnd) else Modifier),
        )
        if (liveEdit != null && !media.quiet) Text(stringResource(R.string.chat_editing), color = muted, style = LibraryType.Tiny, modifier = Modifier.align(Alignment.End))
        else Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            // A private message's pictures, open now.
            if (message.secret) com.chencohen.ptt.ui.contacts.PrivateMark(muted, Modifier.padding(end = 4.dp))
            val growth = LocalGrowth.current
            val more = mine && growth.mine == message.id && !failed && growth.open != null
            Text(
                listOfNotNull(
                    howMany(media.items).ifEmpty { null }, if (failed) stringResource(R.string.chat_status_failed) else null, time,
                    if (more) stringResource(R.string.series_can_grow) else null,
                ).joinToString(" · "),
                color = if (failed) LibraryColors.Warning else muted, style = LibraryType.Tiny,
            )
        }
        SeriesPart(message, ink, selecting)
        foot?.let { f -> androidx.compose.runtime.CompositionLocalProvider(com.chencohen.ptt.ui.contacts.LocalFootBottom provides 7.dp) { f(ink) } }
    }
    }
}

/**
 * My sent caption, edited in place (2026-11-28, hen: "double tap on message text to edit"): the bottom half turns to
 * the writing look (coral outline, open towards the pictures), the caption a field with the caret where it was tapped,
 * ✓ where the time was. ✓ saves (an empty caption takes it off); Back or a tap outside end it unchanged.
 */
@Composable
private fun CaptionEdit(edit: com.chencohen.ptt.ui.contacts.Editing, under: Boolean, change: (androidx.compose.ui.text.input.TextFieldValue) -> Unit, done: (save: Boolean) -> Unit, gone: () -> Unit) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    var saving by remember(edit.id) { mutableStateOf<Boolean?>(null) }
    androidx.compose.runtime.LaunchedEffect(edit.id) {
        // They see it is being edited from the first moment.
        change(edit.value)
        runCatching { focus.requestFocus() }
    }
    androidx.compose.runtime.LaunchedEffect(edit.leaving) { if (edit.leaving && saving == null) saving = false }
    androidx.compose.runtime.LaunchedEffect(saving) {
        val save = saving ?: return@LaunchedEffect
        done(save)
        gone()
    }
    val coral = LibraryColors.Writing
    Column(
        Modifier.padding(horizontal = 12.dp).width(com.chencohen.ptt.ui.contacts.bubbleMaxWidth())
            .background(coral.copy(alpha = 0.08f), halfShape(false))
            .writingHalf(coral, top = false)
            .pictureShade(under = under)
            .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 7.dp),
    ) {
        androidx.compose.foundation.text.BasicTextField(
            value = edit.value,
            onValueChange = { v ->
                if (v.text != edit.value.text) edit.changed = true
                change(v.copy(text = v.text.take(4_000)))
            },
            textStyle = LibraryType.Message.copy(color = LibraryColors.OnBackground),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(coral),
            maxLines = 6,
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
        val save = stringResource(R.string.chat_edit_save)
        Box(
            Modifier.align(Alignment.End).padding(top = 6.dp).size(18.dp).clip(CircleShape).background(coral, CircleShape)
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = save) { if (saving == null) saving = true },
            contentAlignment = Alignment.Center,
        ) { Icon(LibraryIcons.Check, save, tint = Color.White, modifier = Modifier.size(12.dp)) }
    }
}

private fun halfShape(top: Boolean) = if (top) RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp) else RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)

/**
 * The top half bubble's line (2026-11-28, hen: "make the first row with time span and locations of all included
 * images"): one picture's place and when it was taken ("Tel Aviv · Yesterday 18:40"); several pictures' places, each
 * once in the order taken (three, then "+2"), and the span from the first taken to the last ("Yesterday 18:40 – 21:05",
 * the day again when it changed). Places are named on this phone, in its own language, by Android's Geocoder from the
 * items' coordinates (they came end to end). Films that were live ([wasLive]) say so at its end ("Tel Aviv · Yesterday
 * 18:40 · Streamed live"; 2026-12-26, hen: "i want to see "streamed live" in the header, near the location and time
 * instead of a pill on the video"); among other pictures each film says it right above itself ([changeAt]).
 */
@Composable
internal fun takenAndWhere(items: List<AttachmentContent>, wasLive: (AttachmentContent) -> Boolean = ::filmOver): String? {
    val first = items.firstOrNull() ?: return null
    val live = if (items.all(wasLive)) stringResource(R.string.live_was) else null
    if (items.size == 1) return listOfNotNull(takenLine(first), live).joinToString(" · ").ifEmpty { null }
    val places = items.map { placeOf(it) }.filterNotNull().distinct()
    val where = when {
        places.isEmpty() -> null
        places.size <= 3 -> places.joinToString(", ")
        else -> places.take(3).joinToString(", ") + " +" + (places.size - 3)
    }
    val timed = items.filter { it.takenAt > 0 }
    val earliest = timed.minByOrNull { it.takenAt }
    val latest = timed.maxByOrNull { it.takenAt }
    val span = when {
        earliest == null || latest == null -> null
        latest.takenAt - earliest.takenAt < CHANGE_MS -> dayAndClock(earliest)
        localDay(earliest) == localDay(latest) -> dayAndClock(earliest) + " – " + clockOf(latest)
        else -> dayAndClock(earliest) + " – " + dayAndClock(latest)
    }
    return listOfNotNull(where, span, live).joinToString(" · ").ifEmpty { null }
}

/**
 * The line under a group's strip: how many, and from when to when they were taken ("3 photos · taken 16:02 – 16:04"; joined
 * by hand from different days, the days too). Those that don't know when say nothing.
 */
@Composable
private fun takenTogether(items: List<AttachmentContent>): String {
    val count = androidx.compose.ui.res.pluralStringResource(R.plurals.chat_photos, items.size, items.size)
    val timed = items.filter { it.takenAt > 0 }
    val first = timed.minByOrNull { it.takenAt } ?: return count
    val last = timed.maxBy { it.takenAt }
    val oneDay = localDay(first) == localDay(last)
    val from = if (oneDay) clockOf(first) else dayAndClock(first)
    val to = if (oneDay) clockOf(last) else dayAndClock(last)
    return count + " · " + stringResource(R.string.group_taken, if (from == to) from else "$from – $to")
}

/** By its message alone. */
private fun filmOver(item: AttachmentContent) = item.live?.let { it.endedAt != 0L } == true

/** The lines [takenAndWhere] may take: a second one for a film's, so a long place name doesn't cut off "Streamed live". */
internal fun takenLines(items: List<AttachmentContent>) = if (items.any { it.live != null }) 2 else 1

/**
 * The strip right above item [index]: what changed from the picture above it ([changeFrom]), and that it was live where
 * the top line can't say it for them all. Null when there is nothing to say.
 */
@Composable
internal fun changeAt(items: List<AttachmentContent>, index: Int, wasLive: (AttachmentContent) -> Boolean = ::filmOver): String? {
    val item = items[index]
    val change = if (index > 0) changeFrom(items[index - 1], item) else null
    val live = if (wasLive(item) && !items.all(wasLive)) stringResource(R.string.live_was) else null
    return listOfNotNull(change, live).joinToString(" · ").ifEmpty { null }
}

/**
 * What changed at [item] from [before], the picture above it: its place when that is another one, its time when 5
 * minutes or more passed (with the day when that changed too); null when neither did.
 */
@Composable
private fun changeFrom(before: AttachmentContent, item: AttachmentContent): String? {
    val place = placeOf(item)?.takeIf { it != placeOf(before) }
    val time = when {
        item.takenAt <= 0 || before.takenAt <= 0 -> null
        kotlin.math.abs(item.takenAt - before.takenAt) < CHANGE_MS -> null
        localDay(item) == localDay(before) -> clockOf(item)
        else -> dayAndClock(item)
    }
    return listOfNotNull(place, time).joinToString(" · ").ifEmpty { null }
}

/** One picture's place and when it was taken ("Tel Aviv · Yesterday 18:40"). */
@Composable
internal fun takenLine(item: AttachmentContent): String? =
    listOfNotNull(placeOf(item), item.takenAt.takeIf { it > 0 }?.let { dayAndClock(item) }).joinToString(" · ").ifEmpty { null }

private const val CHANGE_MS = 5 * 60_000L

/** The place [item] was taken, named on this phone (cached); null when it has none or it can't be named now. */
@Composable
private fun placeOf(item: AttachmentContent): String? {
    if (!item.hasPlace) return null
    val context = androidx.compose.ui.platform.LocalContext.current
    val place by produceState(placeNames[placeKey(item)], item.latE7, item.lonE7) {
        if (value != null) return@produceState
        value = withContext(Dispatchers.IO) { placeName(context, item.latE7 / 1e7, item.lonE7 / 1e7) }?.also { placeNames[placeKey(item)] = it }
    }
    return place
}

/** Its time at the place it was taken ("18:40"). */
private fun clockOf(item: AttachmentContent): String =
    DateFormat.getTimeInstance(DateFormat.SHORT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(Date(item.takenAt + item.takenOffsetMin * 60_000L))

private fun localDay(item: AttachmentContent): Long = (item.takenAt + item.takenOffsetMin * 60_000L) / 86_400_000L

/** "Yesterday 18:40", "Today 09:12", or the date and time further back. */
private fun dayAndClock(item: AttachmentContent): String {
    val local = item.takenAt + item.takenOffsetMin * 60_000L
    val day = android.text.format.DateUtils.getRelativeTimeSpanString(
        local - java.util.TimeZone.getDefault().getOffset(local), System.currentTimeMillis(), android.text.format.DateUtils.DAY_IN_MILLIS,
    ).toString()
    return "$day ${clockOf(item)}"
}

private fun placeKey(item: AttachmentContent) = "${item.latE7 / 1000},${item.lonE7 / 1000}"

/** Place names looked up lately, by coordinates rounded to about 100 m. */
private val placeNames = java.util.concurrent.ConcurrentHashMap<String, String>()

/** [placeName], kept as the pictures' are. */
internal suspend fun placeNamed(context: android.content.Context, lat: Double, lon: Double): String? {
    val key = "${(lat * 1e7).toInt() / 1000},${(lon * 1e7).toInt() / 1000}"
    return placeNames[key] ?: withContext(Dispatchers.IO) { placeName(context, lat, lon) }?.also { placeNames[key] = it }
}

/** The town (or the nearest named area) at [lat], [lon]; null without a network or a geocoder. */
private suspend fun placeName(context: android.content.Context, lat: Double, lon: Double): String? {
    if (!android.location.Geocoder.isPresent()) return null
    val geocoder = android.location.Geocoder(context, java.util.Locale.getDefault())
    val address = kotlinx.coroutines.withTimeoutOrNull(8_000) {
        kotlinx.coroutines.suspendCancellableCoroutine<android.location.Address?> { done ->
            geocoder.getFromLocation(lat, lon, 1, object : android.location.Geocoder.GeocodeListener {
                override fun onGeocode(addresses: MutableList<android.location.Address>) { if (done.isActive) done.resumeWith(Result.success(addresses.firstOrNull())) }
                override fun onError(errorMessage: String?) { if (done.isActive) done.resumeWith(Result.success(null)) }
            })
        }
    } ?: return null
    return address.locality ?: address.subLocality ?: address.subAdminArea ?: address.adminArea ?: address.countryName
}

/**
 * What shows where a picture will be until it is drawn. Once it is, and it has no see-through parts, nothing is filled
 * under it (2026-11-29, hen: "the scroll is still janky"): the picture fills its whole box (cut to it), so the fill
 * under it was the screen's width painted twice in every frame.
 */
@Composable
private fun Modifier.underPicture(bitmap: Bitmap?): Modifier = if (bitmap != null && !bitmap.hasAlpha()) this else background(LibraryColors.Raised)

/**
 * Where [item]'s asked [AttachmentContent.crop] lies in a preview [width] x [height] made for its
 * [AttachmentContent.previewCrop] (the part of both, in the preview's pixels); null when the preview is the crop's own.
 */
internal fun askedPart(item: AttachmentContent, width: Int, height: Int): Pair<androidx.compose.ui.unit.IntOffset, androidx.compose.ui.unit.IntSize>? {
    val made = item.previewCrop ?: return null
    val whole = com.chencohen.ptt.messaging.CropContent.WHOLE.toFloat()
    val from = made.clean() ?: com.chencohen.ptt.messaging.CropContent()
    val to = item.crop ?: com.chencohen.ptt.messaging.CropContent()
    val left = maxOf(to.left, from.left).toFloat()
    val top = maxOf(to.top, from.top).toFloat()
    val right = minOf(whole - to.right, whole - from.right)
    val bottom = minOf(whole - to.bottom, whole - from.bottom)
    if (right <= left || bottom <= top) return null
    val x = ((left - from.left) / from.keptWidth.coerceAtLeast(1) * width).toInt().coerceIn(0, width - 1)
    val y = ((top - from.top) / from.kept.coerceAtLeast(1) * height).toInt().coerceIn(0, height - 1)
    val w = ((right - left) / from.keptWidth.coerceAtLeast(1) * width).toInt().coerceIn(1, width - x)
    val h = ((bottom - top) / from.kept.coerceAtLeast(1) * height).toInt().coerceIn(1, height - y)
    return androidx.compose.ui.unit.IntOffset(x, y) to androidx.compose.ui.unit.IntSize(w, h)
}

/** [cut]: it fills the box it is given, of another shape, cut around its point of interest (one of a group in the main one's frame). [whole]: its own shape, however tall (the draft). */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun Picture(message: TextMessage, item: AttachmentContent, preview: suspend (String, String) -> ByteArray?, select: (() -> Unit)?, words: (() -> Unit)? = null, remove: (() -> Unit)? = null, clip: ClipPlay? = null, cut: Boolean = false, whole: Boolean = false, onClick: () -> Unit) {
    val key = "${message.id}/${item.id}"
    val spot = remember(key) { PictureSpot(key) }
    val drawnAs = drawnKey(message.id, item)
    // A new key (a new composition's preview) keeps the state, not its first value: the old picture shows until the
    // new one is decoded, then is replaced (2026-11-28, hen: "the cropped image in chat is not as the original crop").
    val bitmap by produceState(drawn.get(drawnAs), drawnAs) {
        drawn.get(drawnAs)?.let { value = it; return@produceState }
        loadPicture(message.id, item, preview)?.let { value = it }
    }
    // Its composition (2026-11-28, hen): the part of the original the sender kept, cut around their point of interest
    // where this box is another shape: a square, mostly (ChatShape).
    val ratio = if (whole) ChatShape.own(item) else ChatShape.of(item, LocalSquares.current)
    val focus = item.crop?.focusInCrop
    val align = if (focus == null) Alignment.Center else androidx.compose.ui.BiasAbsoluteAlignment(focus.first * 2 - 1, focus.second * 2 - 1)
    val label = stringResource(if (item.kind == MediaKind.VIDEO) R.string.media_video else R.string.media_picture)
    Box(
        (if (cut) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(ratio)).underPicture(bitmap)
            // Where it lies on screen: the viewer grows out of here and shrinks back into it.
            .onGloballyPositioned { if (it.isAttached) spot.placed(cutBoundsOf(it, item)) }.combinedClickable(onLongClick = select, onClick = { spot.claim(); onClick() }).semantics { contentDescription = label },
    ) {
        bitmap?.let { b ->
            // A crop someone asked for that the sender's phone hasn't drawn yet (2026-11-29, hen: anyone in the chat
            // edits a picture's crop): its part cut from the preview this phone has.
            val part = remember(b, item.previewCrop, item.crop) { askedPart(item, b.width, b.height) }
            if (part == null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), alignment = align, contentScale = ContentScale.Crop)
            else {
                val painter = remember(b, part) { androidx.compose.ui.graphics.painter.BitmapPainter(b.asImageBitmap(), part.first, part.second) }
                Image(painter, null, Modifier.fillMaxSize(), alignment = align, contentScale = ContentScale.Crop)
            }
        }
        // A video with its clip plays in place, muted, once (2026-11-28, hen: autoplay muted on screen, no loop, an
        // unmute button); its first frame shows until the clip's does, and again once it ended. With [clip] its controls
        // are in the row under it ([ClipRow]), and nothing is over the picture.
        val own = remember(key) { ClipPlay() }
        val play = clip ?: own
        if (item.live != null) FilmOverPicture(message, item, play) else if (item.kind == MediaKind.VIDEO && item.clip != null) ClipInChat(message.id, item, play)
        // While its clip is made here (mine, in a draft or waiting to go) its progress is in the end corner, beside the
        // upload's cloud (2026-12-06, hen: "the encoding progress should be where the cloud progress is"), so ▶ stays plain.
        val encodings = LocalEncoding.current
        val making by androidx.compose.runtime.remember(encodings, item.id) { androidx.compose.runtime.derivedStateOf { encodings.value[item.id] } }
        if (item.kind == MediaKind.VIDEO && item.live == null && clip == null && play.on?.moving != true) {
            Box(Modifier.align(Alignment.Center).size(56.dp).background(Color(0x99000000), CircleShape), contentAlignment = Alignment.Center) {
                Icon(LibraryIcons.Play, null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
        }
        // Going up to the server (mine) or coming down from it (theirs): a small cloud (the server) in the end corner
        // with an arrow up or down, filling with colour from the bottom as it goes (2026-11-28, hen: "some icon";
        // mock transfer-icon.png, B).
        val transfers = LocalTransfers.current
        val transfer by androidx.compose.runtime.remember(transfers, item.id) { androidx.compose.runtime.derivedStateOf { transfers.value[item.id] } }
        if (making != null || transfer != null) androidx.compose.foundation.layout.Row(
            Modifier.align(Alignment.BottomEnd).padding(10.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
        making?.let { EncodeBadge(it) }
        transfer?.let { done ->
            val shown by androidx.compose.animation.core.animateFloatAsState(done, label = "transfer")
            val tint = if (message.outgoing) LibraryColors.Writing else LibraryColors.Accent
            Box(
                Modifier.size(width = 44.dp, height = 34.dp).drawWithCache {
                    // The cloud in a 44 x 34 box, scaled to the drawn size.
                    val sx = size.width / 44f
                    val sy = size.height / 34f
                    val cloud = androidx.compose.ui.graphics.Path().apply {
                        moveTo(12f * sx, 30f * sy)
                        lineTo(34f * sx, 30f * sy)
                        cubicTo(39f * sx, 30f * sy, 42f * sx, 26f * sy, 42f * sx, 22f * sy)
                        cubicTo(42f * sx, 17.5f * sy, 38.5f * sx, 14f * sy, 34f * sx, 14f * sy)
                        cubicTo(32.5f * sx, 8f * sy, 27.5f * sx, 4f * sy, 22f * sx, 4f * sy)
                        cubicTo(17.5f * sx, 4f * sy, 14f * sx, 7f * sy, 13f * sx, 12f * sy)
                        cubicTo(7.5f * sx, 12.5f * sy, 3f * sx, 16f * sy, 3f * sx, 21f * sy)
                        cubicTo(3f * sx, 26f * sy, 7f * sx, 30f * sy, 12f * sx, 30f * sy)
                        close()
                    }
                    val line = 1.6.dp.toPx()
                    val arrow = 2.dp.toPx()
                    onDrawBehind {
                        drawPath(cloud, Color(0x8C000000))
                        val top = 30f * sy - (26f * sy) * shown
                        clipPath(cloud) { drawRect(tint.copy(alpha = 0.85f), androidx.compose.ui.geometry.Offset(0f, top), androidx.compose.ui.geometry.Size(size.width, size.height - top)) }
                        drawPath(cloud, Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(line))
                        val x = 22f * sx
                        val up = message.outgoing
                        val tip = if (up) 14f * sy else 26f * sy
                        val tail = if (up) 26f * sy else 14f * sy
                        val head = if (up) 4f * sy else -4f * sy
                        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(arrow, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
                        drawLine(Color.White, androidx.compose.ui.geometry.Offset(x, tail), androidx.compose.ui.geometry.Offset(x, tip), arrow, androidx.compose.ui.graphics.StrokeCap.Round)
                        drawPath(androidx.compose.ui.graphics.Path().apply {
                            moveTo(x - 4f * sx, tip + head)
                            lineTo(x, tip)
                            lineTo(x + 4f * sx, tip + head)
                        }, Color.White, style = stroke)
                    }
                },
            )
        }
        }
        // Aa: write the words above it (my message, selected).
        words?.let { write ->
            val label = stringResource(R.string.media_text_above)
            Box(
                Modifier.align(Alignment.TopStart).padding(8.dp).size(36.dp).clip(CircleShape).background(Color(0x99000000))
                    .clickable(onClickLabel = label, onClick = write).semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) { Text("Aa", color = Color.White, style = LibraryType.Tiny) }
        }
        // Take it out of the message, for everyone (my message of several, selected; 2026-11-28, hen).
        remove?.let { out ->
            val label = stringResource(R.string.media_remove_item)
            Box(
                Modifier.align(Alignment.TopEnd).padding(8.dp).size(36.dp).clip(CircleShape).background(Color(0x99000000))
                    .clickable(onClickLabel = label, onClick = out).semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) { Icon(LibraryIcons.Trash, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
        }
        // A video's length (when it was taken is on the top half bubble, the time it was sent on the bottom one).
        // In the chat it is in the row under it.
        item.durationMs.takeIf { it > 0 && item.live == null && clip == null }?.let { Box(Modifier.align(Alignment.BottomStart).padding(8.dp)) { Chip(com.chencohen.ptt.ui.talk.clipLength(it)) } }
    }
}

/**
 * A video of mine being made into its clip: a film frame the size of the upload's cloud beside it, filling with colour
 * from the bottom as it goes, with how far in numbers (2026-12-06, hen: "now its unclear the progress"). Empty at 0
 * while it waits its turn (one video is made at a time).
 */
@Composable
private fun EncodeBadge(done: Float) {
    val shown by androidx.compose.animation.core.animateFloatAsState(done, label = "clip")
    val tint = LibraryColors.Writing
    Box(
        Modifier.size(width = 44.dp, height = 34.dp).drawWithCache {
            val line = 1.6.dp.toPx()
            val inset = line / 2
            val frame = androidx.compose.ui.geometry.RoundRect(
                inset, 4.dp.toPx(), size.width - inset, size.height - inset,
                androidx.compose.ui.geometry.CornerRadius(5.dp.toPx()),
            )
            val path = androidx.compose.ui.graphics.Path().apply { addRoundRect(frame) }
            val hole = 2.6.dp.toPx()
            val holes = (0 until 5).map { i -> frame.left + (i + 0.5f) * (frame.width / 5) - hole / 2 }
            onDrawBehind {
                drawPath(path, Color(0x8C000000))
                val top = frame.bottom - frame.height * shown
                clipPath(path) { drawRect(tint.copy(alpha = 0.85f), androidx.compose.ui.geometry.Offset(0f, top), androidx.compose.ui.geometry.Size(size.width, size.height - top)) }
                drawPath(path, Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(line))
                // The film's holes along its top edge.
                for (x in holes) drawRect(Color.White, androidx.compose.ui.geometry.Offset(x, frame.top + 2.5f * line), androidx.compose.ui.geometry.Size(hole, hole))
            }
        }.padding(top = 9.dp),
        contentAlignment = Alignment.Center,
    ) { Text("${(shown * 100).toInt()}%", color = Color.White, style = LibraryType.Tiny) }
}

/** Each video of mine whose clip is being made now (0 to 1), by item id: MediaSharing.encoding. */
internal val LocalEncoding = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.State<Map<String, Float>>> { com.chencohen.ptt.ui.contacts.NoProgress }

/**
 * A video's clip (2026-12-11, hen: clips of any length): [fetch] keeps it on this phone (MediaSharing.fetchClip, false:
 * none, or can't be had now), [stream] reads it from a byte on, a chunk at a time, as it plays.
 */
class ClipAccess(
    val fetch: suspend (messageId: String, itemId: String) -> Boolean = { _, _ -> false },
    val stream: (messageId: String, itemId: String, position: Long) -> com.chencohen.ptt.media.OriginalStream? = { _, _, _ -> null },
    /** A film of Film live, to be watched; null: it isn't one. */
    val film: (messageId: String, itemId: String) -> com.chencohen.ptt.media.live.LiveFilmWatch? = { _, _ -> null },
    /** A person's name, for what a film says about who films it. */
    val name: (user: String) -> String = { it },
)

internal val LocalClips = androidx.compose.runtime.staticCompositionLocalOf { ClipAccess() }

/** A clip in the chat, between its picture ([ClipInChat]) and the controls under it ([ClipRow]). [auto]: it plays by itself, muted. */
internal class ClipPlay(val auto: Boolean = true) {
    /** What plays, or did; null: nothing yet. */
    var on by mutableStateOf<On?>(null)

    /** Play was tapped before it could: it does as soon as it can. */
    var wanted by mutableStateOf(false)

    /** From where, then. */
    var from = 0L

    /** It can't be had now. */
    var missing by mutableStateOf(false)

    /** It has its sound: Play was tapped, or the speaker. By itself it plays in silence. */
    var sound by mutableStateOf(false)

    fun turnSound() { sound = !sound }

    class On(val player: androidx.media3.exoplayer.ExoPlayer, given: Boolean) {
        /** Its first picture is drawn. */
        var shown by mutableStateOf(given)
        var ended by mutableStateOf(player.playbackState == androidx.media3.common.Player.STATE_ENDED)

        /** Paused, here or on the full screen. */
        var stands by mutableStateOf(!player.playWhenReady)

        /** It stands because it was scrolled away, not by anyone's hand. */
        var resting by mutableStateOf(false)

        /** After its end its view was taken away. */
        var away = false
        val moving: Boolean get() = shown && !ended && !stands

        /** Shows the video again after it ended. */
        fun again() {
            if (away) shown = false
            away = false
            ended = false
        }
    }
}

/** The one row of controls under video [item] in its bubble, whichever kind it is; [open]: the full screen. */
@Composable
internal fun VideoStrip(message: TextMessage, item: AttachmentContent, clip: ClipPlay, ink: Color, open: () -> Unit) =
    if (item.live != null) FilmRow(message, item, clip, ink) else ClipRow(item, clip, ink, open)

/** The controls under a video in the chat. What isn't here to be played opens the full screen ([open]). */
@Composable
private fun ClipRow(item: AttachmentContent, clip: ClipPlay, ink: Color, open: () -> Unit) {
    val on = clip.on
    val seeking = rememberSeeking(on)
    // Played to its end it is back at its start, as the picture is.
    val now = when {
        on == null || on.ended -> VideoNow(on = clip.wanted, at = 0, length = item.durationMs, loading = clip.wanted, begun = false)
        else -> videoNow(on.player).let { VideoNow(it.on, it.at, it.length.takeIf { ms -> ms > 0 } ?: item.durationMs, it.loading, loaded = it.loaded) }
    }
    fun want(from: Long, on: Boolean = true) {
        clip.wanted = on
        clip.from = from
        clip.sound = on
    }
    fun play(from: Long?) {
        if (on == null) return
        // Asked for by hand, it has its sound; the others with sound make room.
        clip.sound = true
        on.player.volume = 1f
        on.resting = false
        if (from != null) {
            on.again()
            on.player.seekTo(from)
        }
        ChatClips.alone(on.player)
        on.player.play()
    }
    VideoRow(
        now, seeking, ink,
        toggle = {
            when {
                on == null && (item.clip == null || clip.missing) -> open()
                on == null -> want(0, !clip.wanted)
                on.ended -> play(from = 0)
                on.stands -> play(from = null)
                else -> on.player.pause()
            }
        },
        seek = { to ->
            val ms = (to * now.length).toLong()
            when {
                on == null && (item.clip == null || clip.missing) -> open()
                on == null -> want(ms)
                on.ended -> play(from = ms)
                else -> on.player.seekTo(ms)
            }
        },
        sound = if (on != null && !on.ended) clip.sound else null, turnSound = clip::turnSound,
        playTag = "video-play-${item.id}", seekTag = "video-seek-${item.id}",
    )
}

/** The clips that play in the chat now, so the full screen can go on from where one is (hen, 2026-12-22). */
internal object ChatClips {
    private class Playing(val clip: String, val player: androidx.media3.common.Player, val view: android.view.TextureView, val stand: () -> Unit) {
        /** The full screen has the video: that this one stands is nobody's pause. */
        var under = false
    }

    private val playing = mutableListOf<Playing>()
    private fun of(clip: String) = playing.lastOrNull { it.clip == clip }

    /** [player] draws on [view]; [stand]: it stands still for good now. */
    fun plays(clip: String, player: androidx.media3.common.Player, view: android.view.TextureView, stand: () -> Unit) { playing += Playing(clip, player, view, stand) }

    fun under(clip: String): Boolean = of(clip)?.under == true

    /** [player] plays with its sound: the others that have theirs stand still. */
    fun alone(player: androidx.media3.common.Player) {
        if (player.volume > 0f) playing.forEach { if (it.player !== player && it.player.volume > 0f) it.player.pause() }
    }

    fun over(clip: String, player: androidx.media3.common.Player) { playing.removeAll { it.clip == clip && it.player === player } }

    /** The full screen plays [clip] from where the chat has it ([at]); what is returned stands the chat's where that one was, unless the chat got its player. */
    fun takeOver(clip: String, at: PlayAt): () -> Unit {
        val here = of(clip) ?: return {}
        at.position = if (here.player.playbackState == androidx.media3.common.Player.STATE_ENDED) 0 else here.player.currentPosition
        at.still = here.view.takeIf { it.isAvailable }?.bitmap
        here.under = true
        here.player.pause()
        return {
            // Released with its row meanwhile: nothing to move.
            if (!at.given && here in playing) {
                here.under = false
                here.player.seekTo(at.position)
                here.stand()
            }
        }
    }
}

/**
 * [item]'s clip playing in place: by itself in silence as its turn comes ([VideoAutoplay]), from its first frame to its
 * end, once, and standing while it is scrolled away; with its sound once Play or the speaker was tapped. Over the
 * picture only once its first frame is drawn. Closing the full screen gives it that
 * one's player, which plays on here with the sound it had. [play]: what the row under it shows and does.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun androidx.compose.foundation.layout.BoxScope.ClipInChat(messageId: String, item: AttachmentContent, play: ClipPlay) {
    val clips = LocalClips.current
    val context = androidx.compose.ui.platform.LocalContext.current
    // Kept here first, then read a chunk at a time as it plays (2026-12-11: never the whole clip in memory).
    val kept by produceState(false, messageId, item.id) { value = clips.fetch(messageId, item.id); play.missing = !value }
    val clip = "$messageId/${item.id}"
    var given by remember(clip) { mutableStateOf<androidx.media3.exoplayer.ExoPlayer?>(null) }
    // The last picture of one that ended on the full screen.
    var lastPicture by remember(clip) { mutableStateOf<Bitmap?>(null) }
    androidx.compose.runtime.DisposableEffect(clip) {
        val take = { player: androidx.media3.exoplayer.ExoPlayer, last: Bitmap? ->
            lastPicture = last
            play.sound = player.volume > 0f
            given = player
        }
        VideoHandOver.bubble(clip, take)
        onDispose { VideoHandOver.gone(clip, take) }
    }
    // Without turns (a draft) it plays as it is shown.
    val turns = LocalVideoAutoplay.current.takeIf { play.auto }
    // One that isn't here yet keeps no other waiting.
    if (turns != null && (kept || given != null)) Watch(turns, play)
    val turn = play.auto && (turns == null || turns.current === play)
    if (given == null && (!kept || !turn && !play.wanted && play.on == null)) return
    val player = remember(clip, given) {
        given ?: androidx.media3.exoplayer.ExoPlayer.Builder(context).setLoadControl(viewerLoadControl()).build().apply {
            val source = androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(StreamDataSource.Factory { position -> clips.stream(messageId, item.id, position) })
                .createMediaSource(androidx.media3.common.MediaItem.fromUri("talk://clip/$clip"))
            setMediaSource(source)
            repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF
            volume = if (play.sound) 1f else 0f
            if (play.wanted && play.from > 0) seekTo(play.from)
            prepare()
            playWhenReady = true
        }
    }
    // A view of its own for each player: the last one's old picture would flash.
    val view = remember(player) { android.view.TextureView(context).also { player.setVideoTextureView(it) } }
    val on = remember(player) { ClipPlay.On(player, given = given != null) }
    // Left with the app: a given one has sound, which must not go on alone.
    androidx.lifecycle.compose.LifecycleStartEffect(player) { onStopOrDispose { if (given != null && lifecycle.currentState < androidx.lifecycle.Lifecycle.State.STARTED) player.pause() } }
    androidx.compose.runtime.DisposableEffect(player) {
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onRenderedFirstFrame() { on.shown = true }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { on.stands = !playWhenReady && !ChatClips.under(clip) }
            override fun onPlaybackStateChanged(state: Int) {
                if (state != androidx.media3.common.Player.STATE_ENDED) return
                on.ended = true
                ChatClips.over(clip, player)
            }
        }
        player.addListener(listener)
        play.on = on
        if (play.wanted) ChatClips.alone(player)
        play.wanted = false
        play.missing = false
        onDispose {
            if (play.on === on) play.on = null
            ChatClips.over(clip, player)
            player.removeListener(listener)
            player.release()
        }
    }
    // Ended, the full screen starts it from its beginning; played again, it goes on from here once more.
    androidx.compose.runtime.LaunchedEffect(player, on.ended) { if (!on.ended) ChatClips.plays(clip, player, view) { on.resting = false; on.stands = true } }
    val sound = play.sound
    androidx.compose.runtime.LaunchedEffect(player, sound) { player.volume = if (sound) 1f else 0f }
    if (turns != null) {
        val now = when {
            on.ended -> com.chencohen.ptt.media.VideoTurns.Is.DONE
            on.stands -> if (on.resting) com.chencohen.ptt.media.VideoTurns.Is.FREE else com.chencohen.ptt.media.VideoTurns.Is.HELD
            sound -> com.chencohen.ptt.media.VideoTurns.Is.ASKED
            else -> com.chencohen.ptt.media.VideoTurns.Is.FREE
        }
        androidx.compose.runtime.LaunchedEffect(turns, now) { turns.says(play, now) }
        androidx.compose.runtime.LaunchedEffect(player, turn) {
            when {
                turn && (on.ended || !player.playWhenReady) -> {
                    play.sound = false
                    player.volume = 0f
                    on.resting = false
                    if (on.ended) { on.again(); player.seekTo(0) }
                    player.play()
                }
                !turn && !play.sound && player.playWhenReady && !on.ended -> {
                    on.resting = true
                    player.pause()
                }
            }
        }
    }
    // Its last picture fades into the first one, which waits under it; one that ended on the full screen, once that is gone.
    val last = remember(player) { androidx.compose.animation.core.Animatable(1f) }
    androidx.compose.runtime.LaunchedEffect(player, on.ended) {
        if (!on.ended) {
            lastPicture = null
            last.snapTo(1f)
            return@LaunchedEffect
        }
        if (lastPicture != null) kotlinx.coroutines.delay(150)
        last.animateTo(0f, androidx.compose.animation.core.tween(250))
    }
    if (on.ended && (last.value == 0f || lastPicture != null)) androidx.compose.runtime.SideEffect { on.away = true }
    if (on.ended && last.value == 0f) return
    lastPicture?.takeIf { on.ended }?.let {
        Image(remember(it) { it.asImageBitmap() }, null, Modifier.cutAs(item).alpha(last.value), contentScale = ContentScale.FillBounds)
        return
    }
    androidx.compose.runtime.key(player) {
        androidx.compose.ui.viewinterop.AndroidView(
            // Taken away at its end, it is put in again.
            factory = { (view.parent as? android.view.ViewGroup)?.removeView(view); view },
            modifier = Modifier.cutAs(item).alpha(if (on.shown) last.value else 0f),
        )
    }
}

/**
 * The words above a picture or video of my sent message, written in place (2026-11-28, hen): the field with the caret
 * at their end, ✓ saves (empty takes them off), ✕ leaves them as they were.
 */
@Composable
private fun TextAbove(was: String, ink: Color, done: (save: Boolean, text: String) -> Unit) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    var value by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(was, androidx.compose.ui.text.TextRange(was.length))) }
    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            if (value.text.isEmpty()) Text(stringResource(R.string.media_text_above_hint), color = ink.copy(alpha = 0.6f), style = LibraryType.Message)
            androidx.compose.foundation.text.BasicTextField(
                value = value, onValueChange = { value = it.copy(text = it.text.take(2_000)) },
                textStyle = LibraryType.Message.copy(color = ink), cursorBrush = androidx.compose.ui.graphics.SolidColor(ink), maxLines = 6,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        val cancel = stringResource(R.string.media_draft_remove)
        Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClickLabel = cancel) { done(false, was) }, contentAlignment = Alignment.Center) {
            Icon(LibraryIcons.Close, cancel, tint = ink, modifier = Modifier.size(16.dp))
        }
        val save = stringResource(R.string.chat_edit_save)
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(LibraryColors.Writing, CircleShape).clickable(onClickLabel = save) { done(true, value.text) },
            contentAlignment = Alignment.Center,
        ) { Icon(LibraryIcons.Check, save, tint = Color.White, modifier = Modifier.size(14.dp)) }
    }
}

/** A strip's line above a picture saying where or when it was taken, when that changed from the picture before. */
@Composable
internal fun PictureNote(text: String, color: Color = LibraryColors.Muted, top: androidx.compose.ui.unit.Dp = 6.dp) {
    Text(
        text, color = color, style = LibraryType.Tiny, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = top, bottom = 4.dp),
    )
}

/** Each item's preview going up or coming down now (0 to 1), by item id: MediaSharing.transfers. */
internal val LocalTransfers = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.State<Map<String, Float>>> { com.chencohen.ptt.ui.contacts.NoProgress }

@Composable
private fun Chip(text: String, warn: Boolean = false) {
    Text(
        text, color = if (warn) LibraryColors.Warning else Color.White, style = LibraryType.Tiny,
        modifier = Modifier.background(Color(0x80000000), RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun FileRow(item: AttachmentContent, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(LibraryColors.Raised).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(LibraryIcons.Paste, null, tint = LibraryColors.OnBackground, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(item.name.ifBlank { stringResource(R.string.media_file) }, color = LibraryColors.OnBackground, style = LibraryType.Message, maxLines = 2)
            Text(android.text.format.Formatter.formatShortFileSize(androidx.compose.ui.platform.LocalContext.current, item.size), color = LibraryColors.Muted, style = LibraryType.Tiny)
        }
    }
}

/** Picture [itemId]'s shape in the chat (width over height), as [Picture] draws it at the screen's width. */
@Composable
internal fun pictureRatio(message: com.chencohen.ptt.messaging.TextMessage, itemId: String): Float {
    val item = message.media?.items?.firstOrNull { it.id == itemId } ?: return 1f
    return ChatShape.of(item, LocalSquares.current)
}

/**
 * A folded original's picture (G, 2026-12-07): the chat's own drawing of it, filling whatever box its card gives it at
 * each frame of the move, from the 72 dp square to the strip and back, cut around its point of interest; one image all
 * the way, never swapped. A tap opens the viewer, which grows out of it. A video plays in it, by [clip], while [playing]:
 * its card is opened and stands still.
 */
@Composable
internal fun FoldPicture(message: com.chencohen.ptt.messaging.TextMessage, itemId: String, preview: suspend (String, String) -> ByteArray?, open: () -> Unit, modifier: Modifier = Modifier, clip: ClipPlay? = null, playing: Boolean = false) {
    val item = message.media?.items?.firstOrNull { it.id == itemId } ?: return
    val key = drawnKey(message.id, item)
    val bitmap by produceState(drawn.get(key), key) {
        drawn.get(key)?.let { value = it; return@produceState }
        loadPicture(message.id, item, preview)?.let { value = it }
    }
    val image = remember(bitmap) { bitmap?.asImageBitmap() }
    val focus = item.crop?.focusInCrop
    val align = if (focus == null) Alignment.Center else androidx.compose.ui.BiasAbsoluteAlignment(focus.first * 2 - 1, focus.second * 2 - 1)
    val spot = remember(message.id, item.id) { PictureSpot("${message.id}/${item.id}") }
    Box(
        modifier.underPicture(bitmap)
            .onGloballyPositioned { if (it.isAttached) spot.placed(cutBoundsOf(it, item)) }
            .clickable(role = androidx.compose.ui.semantics.Role.Image) { spot.claim(); open() },
    ) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), alignment = align, contentScale = ContentScale.Crop) }
        if (playing && clip != null && item.live != null) FilmOverPicture(message, item, clip)
        else if (playing && clip != null && item.clip != null) ClipInChat(message.id, item, clip)
        if (item.kind == MediaKind.VIDEO && !playing) Box(Modifier.align(Alignment.Center).size(32.dp).background(Color(0x99000000), CircleShape), contentAlignment = Alignment.Center) {
            Icon(LibraryIcons.Play, null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * One picture or video of [message] at the screen's width, as the chat shows it (its kept part, its shape), for the top
 * of its thread's page (2026-11-29, hen: "the sheet need to be the whole screen with the relevant image or bubble at the
 * top"). A tap opens it in the viewer. A video plays in it by [clip], whose controls are under it ([VideoStrip]); [top]: a
 * page of its own over the chat ([FilmPlays.top]).
 */
@Composable
internal fun ThreadPicture(message: com.chencohen.ptt.messaging.TextMessage, itemId: String, preview: suspend (String, String) -> ByteArray?, open: () -> Unit, modifier: Modifier = Modifier, clip: ClipPlay? = null, top: Any? = null) {
    val item = message.media?.items?.firstOrNull { it.id == itemId } ?: return
    val key = drawnKey(message.id, item)
    val bitmap by produceState(drawn.get(key), key) {
        drawn.get(key)?.let { value = it; return@produceState }
        loadPicture(message.id, item, preview)?.let { value = it }
    }
    val ratio = ChatShape.of(item, LocalSquares.current)
    val focus = item.crop?.focusInCrop
    val align = if (focus == null) Alignment.Center else androidx.compose.ui.BiasAbsoluteAlignment(focus.first * 2 - 1, focus.second * 2 - 1)
    // The viewer grows out of this drawing when it is the one tapped, as out of the message's own (hen: "it should
    // transition exactly as original image is opened").
    val spot = remember(message.id, item.id) { PictureSpot("${message.id}/${item.id}") }
    Box(
        modifier.fillMaxWidth().aspectRatio(ratio).underPicture(bitmap)
            .onGloballyPositioned { if (it.isAttached) spot.placed(cutBoundsOf(it, item)) }
            .clickable { spot.claim(); open() },
    ) {
        HdrWindow(bitmap?.hasGainmap() == true)
        bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), alignment = align, contentScale = ContentScale.Crop) }
        if (clip != null && item.live != null) FilmOverPicture(message, item, clip, top)
        else if (clip != null && item.clip != null) ClipInChat(message.id, item, clip)
        if (item.kind == MediaKind.VIDEO && clip == null) Box(Modifier.align(Alignment.Center).size(56.dp).background(Color(0x99000000), CircleShape), contentAlignment = Alignment.Center) {
            Icon(LibraryIcons.Play, null, tint = Color.White, modifier = Modifier.size(28.dp))
        }
    }
}
