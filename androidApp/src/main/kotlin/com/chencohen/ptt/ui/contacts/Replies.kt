package com.chencohen.ptt.ui.contacts

import com.chencohen.ptt.messaging.shownAt
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.MediaKind
import com.chencohen.ptt.messaging.ReadMarks
import com.chencohen.ptt.messaging.ReplyRef
import com.chencohen.ptt.messaging.Replies
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Replies as sub-threads (2026-11-28, hen: "reply on a message or a specific image ... see the comment as sub thread
// below the message"; option B of mockups/replies/reply-options.png, and "collapse the replies"). The logic is
// sharedLogic's Replies; here are the swipe, the bar over the writing bubble and the sub-thread under a message.

/** How far a swipe must go before letting go replies (with a tick), and how far it can go. */
private val SWIPE_TRIGGER = 52.dp
private val SWIPE_MAX = 76.dp

/**
 * How far a swipe to reply has pulled what it moves, and whether it would reply if let go now. One for a message whose
 * parts are rows of their own (a picture message), so all its rows move as one (2026-11-29, hen: "when swiping only
 * half of bubble moves"); [from] is the row the finger is on, which alone shows the Reply arrow. It springs back in
 * [scope], the chat's own, so a row that leaves the screen meanwhile doesn't leave the others pulled.
 */
internal class SwipeShare(val scope: kotlinx.coroutines.CoroutineScope?) {
    val offset = Animatable(0f)
    var armed by mutableStateOf(false)
    var from by mutableStateOf<String?>(null)
}

/** The chat's shared swipes, by message. */
internal class MessageSwipes(private val scope: kotlinx.coroutines.CoroutineScope) {
    private val all = HashMap<String, SwipeShare>()
    fun of(message: String): SwipeShare = all.getOrPut(message) { SwipeShare(scope) }
}

/**
 * A message or one picture that a swipe toward the end (right; left in Hebrew) answers, as in Signal: it follows the
 * finger, the Reply arrow fades in behind it, a tick once it would reply, and it springs back as it is let go.
 */
@Composable
internal fun SwipeToReply(
    enabled: Boolean, onReply: () -> Unit, modifier: Modifier = Modifier,
    /** Instead of [onReply]: given where the swipe started, so one swipe over a whole message can answer the picture under the finger. */
    onReplyAt: ((androidx.compose.ui.geometry.Offset) -> Unit)? = null,
    /** Whether a swipe starting here is this one's; one that isn't is left to what is inside (a picture of its own). */
    startsAt: ((androidx.compose.ui.geometry.Offset) -> Boolean)? = null,
    /** The pull it shares with the other rows of its message ([part]: which of them this is); null: its own. */
    shared: SwipeShare? = null,
    part: String? = null,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        // Another row of its message may be pulled: it moves with it.
        if (shared == null) Box(modifier) { content() }
        else {
            val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
            // (Placed aside, not a layer of its own: it is drawn as part of the list, as a row that no swipe moves is.)
            Box(modifier) { Box(Modifier.absoluteOffset { androidx.compose.ui.unit.IntOffset((if (mirrored) -shared.offset.value else shared.offset.value).toInt(), 0) }) { content() } }
        }
        return
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val own = rememberCoroutineScope()
    val state = shared ?: remember { SwipeShare(null) }
    val scope = state.scope ?: own
    val offset = state.offset
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val trigger = with(density) { SWIPE_TRIGGER.toPx() }
    val max = with(density) { SWIPE_MAX.toPx() }
    var start by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    // The gesture outlives recompositions: it calls what is given now.
    val replyNow by androidx.compose.runtime.rememberUpdatedState(onReply)
    val replyAtNow by androidx.compose.runtime.rememberUpdatedState(onReplyAt)
    val startsAtNow by androidx.compose.runtime.rememberUpdatedState(startsAt)
    Box(
        // Watched before what is inside it (the Initial pass): a playing video inside (an AndroidView) took the drag
        // first, so a swipe on a video never replied (2026-11-29). A drag that goes up or down first is left to the
        // list; one toward the end is the swipe's, and from then on what is inside doesn't get it.
        modifier.pointerInput(rtl) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                if (startsAtNow?.invoke(down.position) == false) return@awaitEachGesture
                start = down.position
                val slop = viewConfiguration.touchSlop
                var dx = 0f
                var dy = 0f
                var dragging = false
                var ended = false
                while (true) {
                    val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) { ended = dragging; break }
                    val delta = change.position - change.previousPosition
                    if (!dragging) {
                        dx += delta.x
                        dy += delta.y
                        val toward = if (rtl) -dx else dx
                        if (kotlin.math.abs(dy) > slop && kotlin.math.abs(dy) > kotlin.math.abs(dx)) break
                        if (kotlin.math.abs(dx) > slop) {
                            if (toward <= 0f) break
                            dragging = true
                            state.from = part
                        } else continue
                    }
                    change.consume()
                    val step = if (rtl) -delta.x else delta.x
                    // Heavier the further it goes, so it never runs off.
                    val next = (offset.value + step * (1f - offset.value / max * 0.6f)).coerceIn(0f, max)
                    scope.launch { offset.snapTo(next) }
                    val now = next >= trigger
                    if (now && !state.armed) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    state.armed = now
                }
                if (dragging) {
                    if (ended && state.armed) replyAtNow?.invoke(start) ?: replyNow()
                    state.armed = false
                    scope.launch { offset.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 500f)) }
                }
            }
        },
    ) {
        // The arrow is drawn over the row's own height (never taller than a thin half bubble, 2026-11-28, hen: no gap).
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterStart) {
        Box(
            Modifier.padding(start = 10.dp).requiredSize(30.dp)
                .graphicsLayer {
                    // Only in the row the finger is on, where the pull is a whole message's.
                    val shown = if (shared != null && state.from != part) 0f else (offset.value / trigger).coerceIn(0f, 1f)
                    alpha = shown
                    scaleX = 0.6f + 0.4f * shown
                    scaleY = scaleX
                }
                .background(LibraryColors.Raised, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(LibraryIcons.Reply, null, tint = if (state.armed) LibraryColors.Accent else LibraryColors.OnBackground, modifier = Modifier.size(18.dp)) }
        }
        Box(Modifier.graphicsLayer { translationX = if (rtl) -offset.value else offset.value }) { content() }
    }
}

/** Who wrote [message], for "Reply to …": "your message" for mine, the author in a group, else the contact. */
@Composable
internal fun replyName(message: TextMessage, contactName: String): String = when {
    message.outgoing -> stringResource(R.string.chat_reply_you)
    else -> message.author?.let { memberName(it) } ?: contactName
}

/** A few words of what [message] (its item [item], or the whole) says, for the reply bar. */
@Composable
internal fun replySnippet(message: TextMessage, item: String): String {
    val media = message.media
    val one = media?.items?.firstOrNull { it.id == item }
    return when {
        one != null -> one.text.ifBlank { null } ?: kindWord(one.kind)
        media != null -> media.caption.ifBlank { null } ?: kindWord(media.items.firstOrNull()?.kind ?: MediaKind.IMAGE)
        message.clip != null -> stringResource(R.string.chat_reply_video).takeIf { message.clip!!.video } ?: "🎙"
        else -> message.body
    }
}

@Composable
private fun kindWord(kind: Int): String = stringResource(
    when (kind) {
        MediaKind.VIDEO -> R.string.chat_reply_video
        MediaKind.FILE -> R.string.chat_reply_file
        else -> R.string.chat_reply_picture
    },
)

/** A small preview of one picture or video of a message (the first one, for the whole), or null while it can't be had. */
@Composable
internal fun replyThumb(message: TextMessage, item: String, preview: suspend (String, String) -> ByteArray?, side: Int = THUMB_SIDE): ImageBitmap? {
    val media = message.media ?: return null
    val one = media.items.firstOrNull { it.id == item } ?: media.items.firstOrNull { it.kind != MediaKind.FILE } ?: return null
    if (one.kind == MediaKind.FILE) return null
    val key = thumbKey(message, one, side)
    var bitmap by remember(key) { mutableStateOf(thumbs.get(key)) }
    LaunchedEffect(key) {
        if (bitmap != null) return@LaunchedEffect
        bitmap = loadReplyThumb(message, one, preview, side)
    }
    return bitmap
}

private fun thumbKey(message: TextMessage, one: com.chencohen.ptt.messaging.AttachmentContent, side: Int) = message.id + "/" + one.id + "@" + side

/** The tiny picture's size in a thread's later part (the prefetcher loads it at this size, as the part asks for it). */
internal const val PIECE_THUMB_SIDE = 240

/**
 * The small preview of [one] in [message], decoded off the main thread and kept; at once when it is kept already. The
 * chat's prefetcher asks for it too, rows ahead of a thread's part (2026-11-29, hen: "it's happening when revealing
 * threads"), so the part finds it there when its row is made.
 */
internal suspend fun loadReplyThumb(message: TextMessage, one: com.chencohen.ptt.messaging.AttachmentContent, preview: suspend (String, String) -> ByteArray?, side: Int): ImageBitmap? {
    val key = thumbKey(message, one, side)
    thumbs.get(key)?.let { return it }
    return withContext(Dispatchers.IO) {
        runCatching {
            val bytes = preview(message.id, one.id) ?: return@runCatching null
            val full = if (com.awxkee.jxlcoder.JxlCoder.isJXL(bytes)) com.awxkee.jxlcoder.JxlCoder.decode(bytes)
            else android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 })
                ?: return@runCatching null
            // Kept small, so scrolling back to it finds it at once instead of decoding the preview again.
            val scale = side.toFloat() / minOf(full.width, full.height)
            val small = if (scale < 1f) android.graphics.Bitmap.createScaledBitmap(full, (full.width * scale).toInt().coerceAtLeast(1), (full.height * scale).toInt().coerceAtLeast(1), true) else full
            // Handed to the GPU here too, as the chat's own pictures are (2026-11-29, hen: "the scroll is janky"): a
            // plain bitmap is uploaded in the first frame that draws it, and a part's wide picture stalled that frame.
            val ready = small.copy(android.graphics.Bitmap.Config.HARDWARE, false)?.also { if (it !== small) small.recycle() } ?: small.also { it.prepareToDraw() }
            // Two that asked at once (the part and the prefetcher) keep one.
            thumbs.get(key) ?: ready.asImageBitmap().also { thumbs.put(key, it) }
        }.getOrNull()
    }
}

/** Decoded reply pictures by message, item and size, scaled down to what they show at; at most 48 MB of them. */
private val thumbs = object : android.util.LruCache<String, ImageBitmap>(48 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
}
private const val THUMB_SIDE = PIECE_THUMB_SIDE

/** A picture thread's picture, as wide as the chat: its short side at about this many pixels. */

/**
 * Over the writing bubble while a reply is being written: the picture (when one) and who and what it answers, ✕ to
 * write a plain message again. A coral line on its start edge, as the writing bubble's outline.
 */
@Composable
internal fun ReplyBar(target: TextMessage, ref: ReplyRef, contactName: String, preview: suspend (String, String) -> ByteArray?, close: () -> Unit) {
    val items = target.media?.items.orEmpty()
    val index = items.indexOfFirst { it.id == ref.item }
    val who = replyName(target, contactName)
    val title = if (index >= 0 && items.size > 1) stringResource(R.string.chat_reply_to_picture, who, index + 1, items.size) else stringResource(R.string.chat_reply_to, who)
    val coral = LibraryColors.Writing
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(LibraryColors.Raised)
            .drawBehind { drawRect(coral, size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height)) }
            .padding(start = 11.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val thumb = replyThumb(target, ref.item, preview)
        if (thumb != null) {
            Image(thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.padding(end = 9.dp).size(36.dp).clip(RoundedCornerShape(6.dp)))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = coral, style = LibraryType.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(replySnippet(target, ref.item), color = LibraryColors.OnBackground, style = LibraryType.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val label = stringResource(R.string.chat_reply_cancel)
        Box(Modifier.size(40.dp).clickable(role = Role.Button, onClickLabel = label, onClick = close), contentAlignment = Alignment.Center) {
            Icon(LibraryIcons.Close, label, tint = LibraryColors.Muted, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * Over the chat's bottom while replies came since the chat opened to messages out of view (Fable's spec): "↑ Dana
 * replied", or "↑ 3 new replies"; a tap glides to the oldest and opens its thread.
 */
@Composable
internal fun NewReplyPill(who: String, count: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.clip(CircleShape).background(LibraryColors.Raised).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(LibraryIcons.ArrowUp, null, tint = LibraryColors.Accent, modifier = Modifier.padding(end = 6.dp).size(14.dp))
        Text(
            if (count > 1) pluralStringResource(R.plurals.chat_replies_new_count, count, count) else stringResource(R.string.chat_replies_new, who),
            color = LibraryColors.Accent, style = LibraryType.Small,
        )
    }
}

/**
 * A message's replies in the chat (2026-11-29, hen picked "chip tray" A, mockups/replies/v3/chip-lines.png): every reply
 * as its own small bubble on its own line, its words and its time side by side, mine on the left and theirs on the
 * right (2026-11-28, hen), in a tray of the chat's background framed by the message's colour, so the replies read
 * apart from the message. Under a picture ([onPicture]) the tray sits in the message's middle strip (MediaMessage draws
 * it); under a text message, in its bubble's foot. A tap opens the thread's page.
 */
@Composable
internal fun ReplyCard(replies: List<TextMessage>, rootMine: Boolean, onPicture: Boolean, ink: androidx.compose.ui.graphics.Color, colour: androidx.compose.ui.graphics.Color, open: () -> Unit, modifier: Modifier = Modifier,
    /** A double tap on the tray: its thread's writing box, in place (2026-12-02, hen). */
    replyHere: (() -> Unit)? = null,
    /** Under each reply: the faces that sit there (ReadMarks.inThreads), as the chat's [MarkGap]. */
    faces: @Composable (TextMessage) -> Unit = {},
    /** Over its first reply: the faces of who stopped at the message itself, before its replies (ReadMarks.threadTop). */
    top: (@Composable () -> Unit)? = null,
    /** Right under a piece's head, with no strip of the bubble's colour between (hen: "only red border below the image, no padding"). */
    flush: Boolean = false,
    /** Under a picture, the bubble's end (a thread piece's, or no part with words follows it): only then its bottom is closed, round the bubble's own corners. */
    end: Boolean = false,
    /** Its first row, over its first reply: the link up to the thread's earlier replies ([ThreadLink]). */
    header: (@Composable () -> Unit)? = null,
    /** Its last row, under its last reply: the link down to the thread's later replies ([ThreadLink]). */
    footer: (@Composable () -> Unit)? = null,
    /** How lit it is just after a jump to it, 0 to 1 (read while drawing): its background tinted with the bubble's colour. */
    glow: () -> Float = { 0f },
    /** Rows over replies, by the reply they go over: each run that came later, after other messages, starts with one. */
    dividers: Map<String, @Composable () -> Unit> = emptyMap(),
    /** Each reply's own time; off in a message's own tray, where the dividers carry it (2026-11-29, hen: "show time only on deviders, non on messages in the main thread"). */
    times: Boolean = true,
    /**
     * A long tray is several rows of the chat's list, [replies] the ones of this row: whether it is the tray's first
     * ([opens]) and its last ([closes]), so the rows read as one tray, the room between two replies between two rows
     * too.
     */
    opens: Boolean = true,
    closes: Boolean = true,
    /** The room at the replies' sides, inside the tray. */
    side: androidx.compose.ui.unit.Dp = 8.dp,
    /** Their live drafts written in this thread, at its end (2026-11-30, hen): a tray of only them before its first reply. */
    live: List<com.chencohen.ptt.messaging.ChatRow.LiveDraft> = emptyList(),
    /** Each reply's chip's key (ChatRows.chipKey): a reply that was a draft here keeps the draft's, so its chip becomes it. */
    chipKey: (String) -> String = { it },
    /** Whether a reply's chip is bold, unread (ChatRows.looksUnread: not one that was their draft here). */
    looksUnread: (TextMessage) -> Boolean = { !it.outgoing && !it.read },
    /** How far a reply of mine got, by its id (ChatRows.reaches; null: taken as received): its chip is drawn as my bubbles are. */
    reach: (String) -> ReadMarks.Reach? = { null },
) {
    if (replies.isEmpty() && live.isEmpty()) return
    // A tray of only the writing box (no thread yet): the tray itself grows from nothing with the box, and shrinks with it.
    val boxUi = LocalReplyBox.current
    val onlyBox = if (boxUi != null && !LocalBoxHeld.current && replies.isEmpty() && header == null && footer == null && live.size == 1 && live[0].box) live[0].key else null
    val label = pluralStringResource(R.plurals.chat_replies, replies.size, replies.size)
    // The tray is the bubble's own lower part, outlined like my bubble before it's received (2026-11-29, hen: "the
    // border width ... should be even, just like a real bubble that hasn't received yet"): one 1.5 dp line in the
    // message's colour, on the bubble's very edge (its sides; in a foot, round its bottom too, at its 16 dp corners);
    // inside it the chat's background. Under a picture it is a closed box between the picture and what follows (2026-11-29,
    // hen: open sides there looked "teared").
    val footBottom = LocalFootBottom.current
    val background = LibraryColors.Background
    // Under a picture as wide as the screen it is a window in the bubble's strip instead: the strip's colour round its
    // sides and bottom only as wide as a bubble's outline, none against the picture (2026-11-29, hen: "Still teard, also
    // remove the border below the image when image is edge to edge", "border width should be as bubble border width"),
    // so the strip runs on into the bubble's bottom half.
    // Where a part of the bubble with words follows it (a message's bottom half) it has no corners and no bottom line of
    // its own: a plain rectangle between the strip's two side lines, which run straight on into the part that closes it
    // (2026-11-29, hen: "it is still torn. also, don't show border radius in the white board"). Only as the bubble's
    // end, nothing of it under it, is its bottom closed, round the bubble's corners less the line.
    val window = onPicture
    val tray = when {
        !window -> RoundedCornerShape(bottomStart = BUBBLE_RADIUS, bottomEnd = BUBBLE_RADIUS)
        end -> RoundedCornerShape(bottomStart = WINDOW_RADIUS, bottomEnd = WINDOW_RADIUS)
        else -> androidx.compose.ui.graphics.RectangleShape
    }
    // The tray of only the box grows inside its bleed, so its clip has the tray's whole width (a clip on the outer box cut the bleed off: the tray stood inset in the bubble, the box cut at its start; hen 2026-12-03).
    val grow = if (boxUi != null && onlyBox != null) Modifier.boxGrow(boxUi, onlyBox) else Modifier
    Box(modifier) {
        Column(
            (if (window) Modifier.fillMaxWidth().padding(start = TRAY_FRAME, end = TRAY_FRAME, bottom = if (end) TRAY_FRAME else 0.dp).then(grow) else Modifier.bleed(FOOT_SIDE, footBottom).then(grow).padding(top = if (flush) 0.dp else 6.dp))
                // A square tray isn't cut at all: nothing in it reaches past its own box (2026-11-29, hen: "the scroll
                // is still janky").
                .then(if (tray === androidx.compose.ui.graphics.RectangleShape) Modifier else Modifier.clip(tray))
                .drawBehind {
                    drawRect(background)
                    val g = glow()
                    if (g > 0f) drawRect(if (colour.luminance() > 0.8f) ink.copy(alpha = 0.12f * g) else colour.copy(alpha = 0.3f * g))
                }
                // Its line down the sides and round the bottom is a whole rounded box's outline whose top is above the
                // tray, where the tray's own cut takes it off: the same line, drawn as the bubbles' outlines are and
                // not as a path of its own (2026-11-29, hen: "the scroll is still janky", "it's happening when
                // revealing threads"; a path is built when the row comes and drawn by a slower way every frame).
                .then(if (window) Modifier else Modifier.drawWithContent {
                    drawContent()
                    val w = TRAY_FRAME.toPx()
                    val r = BUBBLE_RADIUS.toPx()
                    val rr = (r - w / 2f).coerceAtLeast(0f)
                    val over = r + w
                    drawRoundRect(
                        colour, topLeft = androidx.compose.ui.geometry.Offset(w / 2f, -over),
                        size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w / 2f + over),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(rr), style = androidx.compose.ui.graphics.drawscope.Stroke(width = w),
                    )
                })
                .combinedClickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = label, onClick = open, onDoubleClick = replyHere)
                .padding(start = side, end = side, top = if (header != null) 0.dp else if (opens) 8.dp else 5.dp, bottom = if (footer != null || !closes) 0.dp else 8.dp),
        ) {
            // The room between what is in the tray is each chip's own, over it (ChipGap), so the writing box's comes and
            // goes with its seat: as the tray's spacing it was there whole the moment the box's row was, a 14 px step up
            // before the opening and down after going back (hen's recording of 19:05).
            header?.invoke()
            top?.invoke()
            // The replies and then their drafts, each under its chip's key and drawn by the one chip, so a draft that
            // becomes its reply is the same chip, in place (2026-11-30, hen): its caret goes and its fill turns solid.
            val chips = replies.map { ChipEntry(chipKey(it.id), it, null) } + live.map { ChipEntry(it.key, null, it) }
            BoxHeld(onlyBox != null || LocalBoxHeld.current) {
            chips.forEachIndexed { i, e ->
                androidx.compose.runtime.key(e.key) {
                    Column {
                        if (i > 0 || header != null) ChipGap(e.key)
                        // Over a run of replies, the line with when it came; one that comes with the reply grows in
                        // with its chip's turn, not as a jump.
                        DividerSlot(e.message?.let { dividers[it.id] })
                        ThreadChip(e, times, e.message?.let(looksUnread) == true, reach)
                        e.message?.let { faces(it) }
                    }
                }
            }
            }
            if (footer != null) { ChipGap(null); footer() }
        }
    }
}

/** The room over a chip in a tray (5 dp); the writing box's ([key] its chip's) grows and shrinks with its seat ([ReplyBoxUi.growOf]) unless what holds it does. */
@Composable
private fun ChipGap(key: String?) {
    val ui = LocalReplyBox.current
    val held = LocalBoxHeld.current
    Box(Modifier.layout { measurable, constraints ->
        measurable.measure(constraints)
        val full = 5.dp.roundToPx()
        layout(0, if (ui == null || key == null || held) full else kotlin.math.round(full * ui.growOf(key)).toInt())
        { }
    })
}

/** A replies window's bottom corners where it ends the bubble: the bubble's, less its outline. */
private val WINDOW_RADIUS = 14.5.dp
/** The frame of a replies tray: a bubble's outline. */
private val TRAY_FRAME = 1.5.dp
/** A bubble's corners (and a picture's half bubbles'). */
private val BUBBLE_RADIUS = 16.dp
/** The padding of a bubble (and a picture's bottom half) at the sides of its foot. */
private val FOOT_SIDE = 14.dp
/** The padding under a bubble's foot, which the tray reaches over to the bubble's edge: 8 dp in a text bubble, 7 in a picture's bottom half. */
internal val LocalFootBottom = androidx.compose.runtime.staticCompositionLocalOf { 8.dp }

/** Spreads this over [side] on each side and [bottom] under it, past the parent's padding, without moving what's around it. */
private fun Modifier.bleed(side: androidx.compose.ui.unit.Dp, bottom: androidx.compose.ui.unit.Dp): Modifier = this.then(
    Modifier.layout { measurable, constraints ->
        val s = side.roundToPx()
        val b = bottom.roundToPx()
        val w = constraints.maxWidth + 2 * s
        val placeable = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
        layout(constraints.maxWidth, (placeable.height - b).coerceAtLeast(0)) { placeable.place(-s, 0) }
    },
)

/** At most [share] of the width it is given (as widthIn(max = ...) of that width would keep it). */
private fun Modifier.widthUpTo(share: Float): Modifier = this.then(
    Modifier.layout { measurable, constraints ->
        val placeable = if (!constraints.hasBoundedWidth) measurable.measure(constraints) else {
            val most = kotlin.math.round(constraints.maxWidth * share).toInt()
            measurable.measure(constraints.copy(minWidth = minOf(constraints.minWidth, most), maxWidth = most))
        }
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    },
)

/** One chip of [ReplyCard]: a reply ([message]) or their draft of one ([draft]), under [key]. */
private class ChipEntry(val key: String, val message: TextMessage?, val draft: com.chencohen.ptt.messaging.ChatRow.LiveDraft?)

/** Room for a line over a reply, which grows in (and fades in) over the chip's turn when it comes with it. */
@Composable
private fun DividerSlot(divider: (@Composable () -> Unit)?) {
    val shown = remember { Animatable(if (divider != null) 1f else 0f) }
    LaunchedEffect(divider != null) { shown.animateTo(if (divider != null) 1f else 0f, tween(MORPH_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    if (divider == null) return
    Box(
        Modifier.clipToBounds().graphicsLayer { alpha = shown.value }.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val h = (placeable.height * shown.value).toInt()
            layout(placeable.width, h) { placeable.place(0, h - placeable.height) }
        },
    ) {
        Column(Modifier.padding(bottom = 5.dp)) { divider() }
    }
}

/**
 * One chip in [ReplyCard] (2026-11-29, hen picked "chip tray" A): a small bubble in its writer's colour, its words (three
 * lines at most) and, with [showTime], its time on one line. Their draft of a reply (2026-11-30, hen: "if someone
 * live-types inside a thread, I want to see it live in the thread") is the same chip as it will be, on their side,
 * outlined in their colour with a faint fill, their caret in the words and the clock's time now; when it becomes the
 * reply the caret goes and the fill turns solid in one move ([MORPH_MS]), the words and the time where they were.
 */
@Composable
private fun ThreadChip(e: ChipEntry, showTime: Boolean, unread: Boolean, reach: (String) -> ReadMarks.Reach?, home: Boolean = false) {
    val m = e.message
    val d = e.draft
    // The writing box, the words it sent and the reply they become are one chip under one key, in one seat ([BoxSeat]): it grows
    // as the box comes, and on Send goes from the box's height to the chip's while the box turns into the chip (2026-12-02, hen).
    val handed = d?.mine == true || (m != null && m.outgoing && e.key != m.id)
    if (!handed) { ThreadChipBody(e, showTime, unread, reach); return }
    BoxSeat(e.key, isBox = d?.box == true, home = home) { ThreadChipBody(e, showTime, unread, reach) }
}

@Composable
private fun ThreadChipBody(e: ChipEntry, showTime: Boolean, unread: Boolean, reach: (String) -> ReadMarks.Reach?) {
    val boxUi = LocalReplyBox.current
    val boxHome = LocalBoxHome.current
    val m = e.message
    val d = e.draft
    // The writing box, in the tray where its reply will land: the chat draws it (the same chip key goes on to its sent words and its reply).
    if (d?.box == true) {
        Box(Modifier.fillMaxWidth().padding(top = 6.dp)) { boxUi?.content?.invoke(d.key) }
        return
    }
    val outgoing = m?.outgoing == true || d?.mine == true
    val settled = remember { Animatable(if (d != null) 0f else 1f) }
    LaunchedEffect(d != null) { settled.animateTo(if (d != null) 0f else 1f, tween(MORPH_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    val s = settled.value
    // A reply of mine is drawn as my bubbles are (2026-12-03, hen: "i should see the messages in thread as color border
    // as if it hasn't arrived to everyone"): an outline until every participant's phone has it, then filled. Its reach
    // is read through a derived state, so a receipt redraws only the chip it is for.
    val mineId = m?.takeIf { it.outgoing }?.id
    val shownReach by remember(mineId, reach) { androidx.compose.runtime.derivedStateOf { mineId?.let { reach(it) ?: ReadMarks.Reach.RECEIVED } } }
    val look = shownReach?.let { rememberBubbleLook(it) }
    // Its time is worked out only where it shows (in a message's own tray the dividers carry it): a formatter made for
    // every chip of every tray was part of what a thread's row cost as it came on screen (2026-11-29, hen: "it's
    // happening when revealing threads").
    val at = m?.at
    val formatted = remember(at, showTime) { if (showTime && at != null) java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(at)) else null }
    val time = if (!showTime) null else d?.time ?: formatted
    // The box turning into this chip leaves room for its time from the start (ReplyBoxFlight).
    if (boxUi != null && boxHome && boxUi.key == e.key) androidx.compose.runtime.SideEffect { boxUi.chipTime = time; boxUi.chipLook = { settled.value }; boxUi.chipFill = { look?.fill?.value ?: 1f } }
    val style = if (unread) LibraryType.Message.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) else LibraryType.Message
    // Mine on the left edge, theirs on the right edge, as the chat's own bubbles (2026-11-29, hen: "the chips should
    // align to left and right as if it a chat screen"); absolute, so Hebrew and English alike.
    // Its width is kept to four fifths of the tray's as it is measured, not by a BoxWithConstraints (2026-11-29, hen:
    // "the scroll is janky"): that one composed every chip in a composition of its own while its row was measured,
    // an eighth of the main thread's work in a scroll.
    Box(Modifier.fillMaxWidth()) {
        MemberHue(if (outgoing) null else m?.author ?: d?.who) {
            val shape = RoundedCornerShape(17.dp)
            val fill = if (outgoing) LibraryColors.Mine else LibraryColors.Theirs
            val words = if (outgoing) LibraryColors.OnMine else LibraryColors.OnTheirs
            // My reply's words: the page's on an outline, the bubble's on the fill (BubbleLook.ink); a draft's as before.
            val wordsNow = if (look == null) (if (s < 1f) words.copy(alpha = 0.75f + 0.25f * s) else words)
                else androidx.compose.ui.graphics.lerp(words.copy(alpha = 0.75f), look.ink(), s)
            val lineColour = LibraryColors.MineLine
            val theirLine = LibraryColors.TheirLine
            Row(
                Modifier.align(if (outgoing) androidx.compose.ui.AbsoluteAlignment.CenterLeft else androidx.compose.ui.AbsoluteAlignment.CenterRight)
                    .widthUpTo(0.8f)
                    // A Send's box is turning into this chip: it is hidden and measured meanwhile (the box's look is eased into it over the chat).
                    .then(if (boxUi != null && boxUi.key == e.key) Modifier.graphicsLayer { alpha = if (boxUi.hides(e.key)) 0f else 1f }.onPlaced { if (boxHome) boxUi.chip = it } else Modifier)
                    // Its fill drawn in its shape, not a box cut to it (2026-11-29, hen: "the scroll is still janky"):
                    // nothing in a chip reaches its corners, and the cut was a layer and a clip of its own per chip,
                    // made as its row came on screen and drawn apart from its neighbours every frame.
                    .then(when {
                        // Landed: my bubble's own outline and fill (ChatMarks.myBubble), at the chip's corners.
                        look != null && s >= 1f -> Modifier.myBubble(look, 17.dp)
                        // My words on their way turning into my reply: the faint fill goes to the reply's (none on an
                        // outline), the thin line to its outline, in the one move.
                        look != null -> Modifier.drawBehind {
                            val f = look.fill.value
                            val r = 17.dp.toPx()
                            val w = 1.5.dp.toPx()
                            drawRoundRect(fill.copy(alpha = fill.alpha * (0.5f * (1f - s) + s * f)), cornerRadius = androidx.compose.ui.geometry.CornerRadius(r))
                            drawRoundRect(theirLine.copy(alpha = 0.5f * (1f - s)), cornerRadius = androidx.compose.ui.geometry.CornerRadius(r), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                            if (f < 1f) drawRoundRect(
                                lineColour.copy(alpha = lineColour.alpha * s * (1f - f)), topLeft = androidx.compose.ui.geometry.Offset(w / 2f, w / 2f),
                                size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(r - w / 2f), style = androidx.compose.ui.graphics.drawscope.Stroke(w),
                            )
                        }
                        else -> (if (s < 1f) Modifier.border(1.dp, theirLine.copy(alpha = 0.5f * (1f - s)), shape) else Modifier)
                            .background(if (s < 1f) fill.copy(alpha = fill.alpha * (0.5f + 0.5f * s)) else fill, shape)
                    })
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Their caret where it is, or at the end when not said; only while it is a draft.
                val caret = d?.takeIf { !it.mine }?.let { it.caret?.takeIf { c -> c.second >= 0 } ?: (it.text.length to it.text.length) }
                var layout by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
                Text(
                    m?.let { replySnippet(it, "") } ?: d?.text.orEmpty(), maxLines = 3, overflow = TextOverflow.Ellipsis, style = style,
                    color = wordsNow,
                    onTextLayout = { layout = it; if (boxUi != null && boxHome && boxUi.key == e.key) boxUi.chipWordsWidth = it.size.width },
                    modifier = Modifier.weight(1f, fill = false)
                        .then(if (caret != null) Modifier.liveCaret(layout, caret.first, caret.second, LibraryColors.TheirLine.copy(alpha = 0.7f)) else Modifier),
                )
                if (time != null) Text(time, style = LibraryType.Tiny, color = (if (look != null) wordsNow else words).copy(alpha = 0.7f), modifier = Modifier.padding(bottom = 2.dp))
            }
        }
    }
}

/**
 * Over the chat's bottom while someone writes in a thread whose place is out of view (2026-11-30, hen): their face and
 * ↑; a tap glides to it.
 */
@Composable
internal fun ThreadDraftHint(user: String, name: String, onClick: () -> Unit) {
    val label = com.chencohen.ptt.genderedString(R.string.chat_writing_in_thread, user, name)
    Row(
        Modifier.clip(CircleShape).background(LibraryColors.Raised).clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label }
            .padding(start = 6.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Avatar(user, 24.dp, name)
        Icon(LibraryIcons.ArrowUp, null, tint = LibraryColors.Accent, modifier = Modifier.size(14.dp))
    }
}

/**
 * A thread's page (2026-11-29, hen: "the sheet need to be the whole screen with the relevant image or bubble at the
 * top", picked "B · Picture scrolls away", then "on top only if there is space, otherwise it should scroll up", mockups/replies/thread-page.png): over the whole chat, under its header (which
 * is the thread's while it is up: its back closes it, "Replies" under the name) and above the writing bubble, which
 * answers this thread while it is up (the Push too). What it answers ([top]: the picture at the screen's width, or the message's bubble),
 * fixed (hen: "like in fixed to top layout but hybrid"), and under it the replies as the chat shows them, from the
 * bottom, the newest over the writing bubble, a new one fading in as the others glide. Back closes it.
 */
@Composable
internal fun ThreadPage(
    root: TextMessage,
    item: String,
    replies: List<TextMessage>,
    contactName: String,
    preview: suspend (String, String) -> ByteArray?,
    close: () -> Unit,
    modifier: Modifier = Modifier,
    /** Room under its last reply for the writing bubble and the buttons floating over the page's bottom. */
    bottomRoom: androidx.compose.ui.unit.Dp = 0.dp,
    top: @Composable () -> Unit,
    /**
     * Their live drafts written in this thread, after its replies, and the replies that were drafts here (their key,
     * ChatRows.chipKey, is the draft's): each drawn by [liveRow] as their draft or the reply it became ([LiveLine]), so
     * the one turns into the other in place.
     */
    live: List<com.chencohen.ptt.messaging.ChatRow.LiveDraft> = emptyList(),
    chipKey: (String) -> String = { it },
    liveRow: @Composable (LiveLine, Modifier) -> Unit = { _, _ -> },
    /** One reply as the chat shows it, given the list's item modifier (its fade and glide, as the chat's). */
    reply: @Composable (TextMessage, Modifier) -> Unit,
) {
    SafeBackHandler(true, close)
    // What it answers at the top and the replies at the bottom while they fit; once they don't, one page that scrolls,
    // what it answers going up and away with the oldest replies (2026-11-29, hen: "it suppose to be on top only if
    // there is space, otherwise it should scroll up"). It opens at its end, the newest over the writing bubble, and
    // stays there as replies come.
    val scroll = androidx.compose.foundation.rememberScrollState()
    LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; scroll.scrollTo(scroll.maxValue) }
    LaunchedEffect(replies.size, live.size) {
        val atEnd = scroll.maxValue - scroll.value < 200
        androidx.compose.runtime.withFrameNanos { }
        if (atEnd) scroll.animateScrollTo(scroll.maxValue, tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().background(LibraryColors.Background).clickable(interactionSource = null, indication = null) {}) {
        val page = maxHeight
        Column(
            Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = page).padding(bottom = 7.dp + bottomRoom),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(Modifier.fillMaxWidth().padding(bottom = 6.dp), contentAlignment = Alignment.TopCenter) { top() }
            // A reply that comes grows in as the others glide up, the chat's 200 ms ease. animateContentSize clips to
            // its size, and the read face under the last reply reaches a little past its gap (5 + 22 dp and the ring in
            // 26 dp): room for it inside the clip, taken off the page's bottom padding (2026-11-29, hen: "the avatar
            // circle seems clipped").
            Column(
                Modifier.fillMaxWidth().animateContentSize(tween(200, easing = androidx.compose.animation.core.FastOutSlowInEasing)).padding(bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val entries = replies.map { ChipEntry(chipKey(it.id), it, null) } + live.map { ChipEntry(it.key, null, it) }
                entries.forEach { e ->
                    androidx.compose.runtime.key(e.key) {
                        val m = e.message
                        val d = e.draft
                        // A draft, or the reply a draft became: the same item, drawn the one way.
                        val line = when {
                            d != null -> LiveLine.Draft(d.who, d.text, d.caret, d.time)
                            m != null && e.key != m.id -> LiveLine.Message(m, m.author, m.body, remember(m.shownAt) { java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(m.shownAt)) })
                            else -> null
                        }
                        if (line != null) liveRow(line, Modifier.padding(horizontal = 12.dp)) else reply(m!!, Modifier.padding(horizontal = 12.dp))
                    }
                }
            }
        }
    }
}

/**
 * Replies that came after other messages, where they came (2026-11-29, hen picked Fable's C,
 * mockups/replies/v3/fable-order.png): a bubble of what they answer's colour on its side, its head a slim line (its
 * picture's thumbnail or first words, and when it was sent, "↑"; a tap goes up to it), and under it the replies' tray.
 * A tap on the tray opens the thread's page.
 */
@Composable
internal fun ThreadPiece(root: TextMessage, item: String, replies: List<TextMessage>, latest: Boolean, before: Int, after: Int, nextAt: Long, preview: suspend (String, String) -> ByteArray?, up: () -> Unit, earlier: () -> Unit, later: () -> Unit, open: () -> Unit, replyHere: (() -> Unit)?, look: (itemId: String) -> Unit, glow: () -> Float,
    /** A long part: these are its first replies, and the rest follow in rows of their own ([ThreadPieceMore]), which end it. */
    more: Boolean = false,
    /** A part that shows its whole thread: where each run starts, for its time divider. */
    dividers: List<com.chencohen.ptt.messaging.ChatRow.Part> = emptyList(),
    /** Their live drafts in the thread, at this part's end (the latest part's). */
    live: List<com.chencohen.ptt.messaging.ChatRow.LiveDraft> = emptyList(),
    chipKey: (String) -> String = { it },
    looksUnread: (TextMessage) -> Boolean = { !it.outgoing && !it.read },
    reach: (String) -> ReadMarks.Reach? = { null },
    /** Its message is folded above to a compact line (ReplyFold, a text message): the head has its words whole, wrapped, not cut short. */
    fullText: Boolean = false,
    /** It shows its picture across the screen (ChatRow.Piece.wide: a latest part, and the newest of those showing that picture). */
    big: Boolean = false,
    /** Under each reply: the faces that sit there (ReadMarks.inThreads). */
    faces: @Composable (TextMessage) -> Unit = {},
) {
    val mine = root.outgoing
    val dividerMap = rememberDividers(dividers)
    val colour = if (mine) LibraryColors.Mine else LibraryColors.Theirs
    val ink = if (mine) LibraryColors.OnMine else LibraryColors.OnTheirs
    val time = remember(root.at) { java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(root.at)) }
    val sent = stringResource(R.string.chat_piece_sent, dayLabel(dayOf(root.at)), time)
    // The picture this thread answers, not the message's first (2026-11-29, hen: "when i reply on an image i see
    // different image"); a whole message's thread hints at its first picture.
    val picture = root.media?.items?.let { items -> items.firstOrNull { it.id == item } ?: items.firstOrNull { it.kind != MediaKind.FILE } }
        ?.takeIf { it.kind != MediaKind.FILE }
    // Only a picture thread's latest part shows the picture, as the message shows it; its earlier parts and a whole
    // message's thread are one slim line with a tiny picture as a hint (2026-11-29, hen picked C of
    // mockups/replies/v4/picture-wide.png, "the היי and original time above the image", "show the image only on the last
    // sub thread, previous thread pieces should only show the text with an hint"; mockups/replies/v4/picture-last.png).
    // A reply to the whole of a message of one picture too (ChatRows.widePicture); a picture shows big once, in the newest
    // such part, when its own thread and its whole message's both go on below (2026-12-07, hen).
    val wide = picture != null && latest && big
    val thumb = if (picture == null || wide) null else replyThumb(root, picture.id, preview, THUMB_SIDE)
    val focus = picture?.crop?.focusInCrop
    val align = if (focus == null) Alignment.Center else androidx.compose.ui.BiasAbsoluteAlignment(focus.first * 2 - 1, focus.second * 2 - 1)
    // Its words at message size with the time beside them, one slim line, a pill's height (hen: "time and text as one
    // line", "slimmer, just like a pill"). A tap goes up to the message.
    val head: @Composable (Modifier) -> Unit = { modifier ->
        val hinted = picture != null && !wide
        Row(
            modifier.fillMaxWidth().clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = sent, onClick = up)
                .padding(start = if (hinted) 0.dp else FOOT_SIDE, end = FOOT_SIDE, top = if (hinted) 0.dp else 4.dp, bottom = if (hinted) 0.dp else 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (hinted) 10.dp else 8.dp),
        ) {
            if (hinted) {
                // Flush in the bubble's corner, inside its frame, with the frame's line under it too, between it and the
                // replies (2026-11-29, hen: "a tiny picture, but wrapped with the bubble border, also from the bottom of
                // the tiny image there should be border"). Its place kept from the start (hen: "scrolling is janky").
                Box(Modifier.size(HINT_SIDE).background(ink.copy(alpha = 0.08f))) {
                    if (thumb != null) Image(thumb, null, contentScale = ContentScale.Crop, alignment = align, modifier = Modifier.matchParentSize())
                    Box(Modifier.matchParentSize().border(TRAY_FRAME, colour))
                }
            }
            // A picture's thread names only that picture's own words, never the message's (2026-11-29, hen: "if the thread
            // is on an image, not the whole message, don't show the message text"); with none, only the time.
            Text(
                if (item.isNotEmpty()) picture?.text.orEmpty().trim() else if (fullText) root.body.trim() else replySnippet(root, ""), style = LibraryType.Message, color = ink,
                maxLines = if (fullText) Int.MAX_VALUE else 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Text(sent, maxLines = 1, style = LibraryType.Tiny, color = ink.copy(alpha = 0.7f))
        }
    }
    // The links to the rest of the thread are its first and last rows (2026-11-29, hen: "show previous thread link before
    // the first message, less margin at the top and after the last message show link for the next thread segment, with
    // total message counts", "remove the link below the thread"; Fable's A, mockups/replies/v5/segment-links.png).
    val header: (@Composable () -> Unit)? = if (before > 0) ({ ThreadLink(earlierLabel(before), earlier, top = true) }) else null
    val footer: (@Composable () -> Unit)? = if (after > 0 && !more) ({ ThreadLink(laterLabel(after, nextAt), later) }) else null
    val tray: @Composable () -> Unit = {
        if (wide) ReplyCard(replies, mine, onPicture = true, ink = ink, colour = colour, open = open, replyHere = replyHere, dividers = dividerMap, times = dividers.isEmpty(), end = !more, header = header, footer = footer, glow = glow, closes = !more, live = live, chipKey = chipKey, looksUnread = looksUnread, reach = reach, faces = faces)
        // Its rest follows in rows of its own: a window in the bubble's colour here and there, its sides the bubble's
        // line and its replies where a whole part's are, open at the bottom.
        else if (more) ReplyCard(replies, mine, onPicture = true, ink = ink, colour = colour, open = open, replyHere = replyHere, dividers = dividerMap, times = dividers.isEmpty(), end = false, header = header, glow = glow, closes = false, side = PIECE_SIDE, chipKey = chipKey, looksUnread = looksUnread, reach = reach, faces = faces)
        else Box(Modifier.padding(start = FOOT_SIDE, end = FOOT_SIDE, bottom = 8.dp)) {
            ReplyCard(replies, mine, onPicture = false, ink = ink, colour = colour, open = open, replyHere = replyHere, dividers = dividerMap, times = dividers.isEmpty(), flush = true, header = header, footer = footer, glow = glow, live = live, chipKey = chipKey, looksUnread = looksUnread, reach = reach, faces = faces)
        }
    }
    // Placed as the chat's own bubbles are, as wide as the widest (hen: "placed as a bubble, there is too spacing on the
    // left"; 2026-11-29, "the bubble width should be as max width of a message bubble"). Just after a jump to it, a ring
    // round it, 3 dp out, in its colour at half (Fable's jump-highlight.png).
    val ring = Modifier.pieceRing(colour, ink, first = true, last = !more, glow)
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        if (wide) {
            // As the message itself: its strips as wide as the widest bubble on its side, the picture across the whole
            // screen between them.
            val side = if (mine) Alignment.End else Alignment.Start
            Column(Modifier.fillMaxWidth().then(ring), horizontalAlignment = side) {
                head(Modifier.width(bubbleMaxWidth()).clip(RoundedCornerShape(topStart = BUBBLE_RADIUS, topEnd = BUBBLE_RADIUS)).background(colour).padding(top = 2.dp))
                // The picture as the message shows it: its kept part, its shape, cut around its point of interest, the
                // same drawn picture the chat keeps (2026-11-29, hen: "the image aspect ratio and cropped should be
                // respected as the original image in the message"). A tap opens the viewer.
                com.chencohen.ptt.ui.media.ThreadPicture(root, picture!!.id, preview, open = { look(picture.id) }, modifier = Modifier.bleed(LIST_SIDE, 0.dp))
                // Filled in its shape, not cut to it (2026-11-29, hen: "the scroll is still janky"): the window in it is
                // cut to its own corners, inside this one's.
                Box(Modifier.width(bubbleMaxWidth()).background(colour, if (more) androidx.compose.ui.graphics.RectangleShape else RoundedCornerShape(bottomStart = BUBBLE_RADIUS, bottomEnd = BUBBLE_RADIUS))) { tray() }
            }
            return@Box
        }
        if (picture != null && !more) {
            // An earlier part of a picture's thread (or a whole message's, its picture as the hint): the picture at 72 dp
            // beside what it answers, the link up and the replies, inside the bubble's one even line on the chat's own
            // background, a small copy of the latest part's big picture below (2026-12-07, hen: "i want a better way to
            // show part of threads with small image", picked Fable's E, project files thread-parts/fable-options.png).
            // A tap on the picture opens the viewer, on the words goes up to the message, on the replies opens the page.
            val shape = RoundedCornerShape(BUBBLE_RADIUS)
            val words = (if (item.isNotEmpty()) picture.text.orEmpty().trim() else replySnippet(root, "").trim())
                .ifEmpty { stringResource(if (mine) R.string.fold_single_mine else R.string.fold_single_theirs) }
            Row(
                Modifier.width(bubbleMaxWidth()).then(ring).clip(shape).background(LibraryColors.Background)
                    .border(TRAY_FRAME, colour, shape).padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Row(
                        Modifier.fillMaxWidth().clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = sent, onClick = up).padding(start = 4.dp, top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(words, style = LibraryType.Message, color = LibraryColors.OnBackground, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Text(sent, maxLines = 1, style = LibraryType.Tiny, color = LibraryColors.Muted)
                    }
                    ReplyCard(replies, mine, onPicture = true, ink = ink, colour = colour, open = open, replyHere = replyHere, dividers = dividerMap, times = dividers.isEmpty(), end = false, header = header, footer = footer, glow = glow, side = 0.dp, live = live, chipKey = chipKey, looksUnread = looksUnread, reach = reach, faces = faces)
                }
                // Its place kept from the start, so nothing grows while scrolling (hen: "scrolling is janky").
                Box(
                    Modifier.padding(bottom = 6.dp).size(PART_PICTURE).clip(RoundedCornerShape(10.dp)).background(LibraryColors.OnBackground.copy(alpha = 0.08f))
                        .clickable(role = Role.Image, onClick = { look(picture.id) }).testTag("part-picture-${root.id}-$item"),
                ) {
                    if (thumb != null) Image(thumb, null, contentScale = ContentScale.Crop, alignment = align, modifier = Modifier.matchParentSize())
                }
            }
            return@Box
        }
        if (more) {
            // Its top only: the bubble's corners and its line round them (over the tiny picture in its corner too), as
            // a whole part's, its sides running on into the rows under it.
            val top = RoundedCornerShape(topStart = BUBBLE_RADIUS, topEnd = BUBBLE_RADIUS)
            Column(
                Modifier.width(bubbleMaxWidth()).then(ring).clip(top).background(colour)
                    .drawWithContent {
                        drawContent()
                        val w = TRAY_FRAME.toPx()
                        val r = BUBBLE_RADIUS.toPx()
                        drawRoundRect(
                            colour, topLeft = androidx.compose.ui.geometry.Offset(w / 2f, w / 2f),
                            size = androidx.compose.ui.geometry.Size(size.width - w, size.height + 2 * r),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius((r - w / 2f).coerceAtLeast(0f)), style = androidx.compose.ui.graphics.drawscope.Stroke(width = w),
                        )
                    },
            ) {
                head(Modifier)
                tray()
            }
            return@Box
        }
        // One even line in the bubble's colour all round (hen: "show the border around the image too").
        Column(
            Modifier.width(bubbleMaxWidth()).then(ring)
                .clip(RoundedCornerShape(BUBBLE_RADIUS)).background(colour)
                .border(TRAY_FRAME, colour, RoundedCornerShape(BUBBLE_RADIUS)),
        ) {
            head(Modifier)
            tray()
        }
    }
}

/**
 * More of a long part's replies (2026-11-29, hen: "I think it's architecture"; a part with many replies was one tall
 * row): a row of the list under [ThreadPiece]'s, going on from it with no room between, the same bubble's colour at its
 * sides. [closes]: the part's last row, which ends its bubble and has the link to the thread's later replies.
 */
@Composable
internal fun ThreadPieceMore(root: TextMessage, wide: Boolean, replies: List<TextMessage>, closes: Boolean, after: Int, nextAt: Long, later: () -> Unit, open: () -> Unit, replyHere: (() -> Unit)?, glow: () -> Float,
    /** Their live drafts in the thread, at its end (the latest part's last row). */
    live: List<com.chencohen.ptt.messaging.ChatRow.LiveDraft> = emptyList(),
    chipKey: (String) -> String = { it },
    looksUnread: (TextMessage) -> Boolean = { !it.outgoing && !it.read },
    dividers: List<com.chencohen.ptt.messaging.ChatRow.Part> = emptyList(),
    reach: (String) -> ReadMarks.Reach? = { null },
    faces: @Composable (TextMessage) -> Unit = {},
) {
    val mine = root.outgoing
    val dividerMap = rememberDividers(dividers)
    val colour = if (mine) LibraryColors.Mine else LibraryColors.Theirs
    val ink = if (mine) LibraryColors.OnMine else LibraryColors.OnTheirs
    val footer: (@Composable () -> Unit)? = if (after > 0 && closes) ({ ThreadLink(laterLabel(after, nextAt), later) }) else null
    val shape = if (closes) RoundedCornerShape(bottomStart = BUBBLE_RADIUS, bottomEnd = BUBBLE_RADIUS) else androidx.compose.ui.graphics.RectangleShape
    val ring = Modifier.pieceRing(colour, ink, first = false, last = closes, glow)
    Box(Modifier.fillMaxWidth().then(if (wide) ring else Modifier), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Box(Modifier.width(bubbleMaxWidth()).then(if (wide) Modifier else ring).background(colour, shape)) {
            ReplyCard(
                replies, mine, onPicture = true, ink = ink, colour = colour, open = open, replyHere = replyHere, dividers = dividerMap, times = dividers.isEmpty(), end = closes, footer = footer, glow = glow,
                opens = false, closes = closes, side = if (wide) 8.dp else PIECE_SIDE, live = live, chipKey = chipKey, looksUnread = looksUnread, reach = reach, faces = faces,
            )
        }
    }
}

/**
 * A part's ring just after a jump to it, 3 dp out, in its colour at half (Fable's jump-highlight.png), round all the
 * rows of the part: its [first] row has the ring's top, its [last] the bottom, and each its own stretch of the sides.
 */
private fun Modifier.pieceRing(colour: androidx.compose.ui.graphics.Color, ink: androidx.compose.ui.graphics.Color, first: Boolean, last: Boolean, glow: () -> Float): Modifier = drawBehind {
    val g = glow()
    if (g > 0f) {
        val o = 3.dp.toPx()
        val r = BUBBLE_RADIUS.toPx() + o
        // A light bubble (theirs, white on the light page) glows in its ink: white on white didn't show.
        val ringColour = if (colour.luminance() > 0.8f) ink.copy(alpha = 0.35f * g) else colour.copy(alpha = 0.5f * g)
        // The whole ring's shape, running past this row where the part goes on, and cut to this row's own stretch.
        val top = if (first) -o else -2 * r
        val bottom = if (last) size.height + o else size.height + 2 * r
        clipRect(left = -o, top = if (first) -o else 0f, right = size.width + o, bottom = if (last) size.height + o else size.height) {
            drawRoundRect(
                ringColour, topLeft = androidx.compose.ui.geometry.Offset(-o, top),
                size = androidx.compose.ui.geometry.Size(size.width + 2 * o, bottom - top),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(r),
            )
        }
    }
}

/** The room at the replies' sides in a long part's rows: a whole part's 8 dp from the bubble's edge, less its line. */
private val PIECE_SIDE = 6.5.dp

/** The tiny picture in a long earlier part's corner, as high as its slim line. */
private val HINT_SIDE = 32.dp

/** The picture beside an earlier part's replies (Fable's E, 2026-12-07). */
private val PART_PICTURE = 72.dp

/** The chat list's side margin, which a picture thread's picture runs past to the screen's edges. */
private val LIST_SIDE = 12.dp

/**
 * Under a message whose thread goes on further down (Fable's C): "↓ 2 more replies · today 09:12", on its side; a tap
 * goes down to the last piece.
 */
@Composable
internal fun MoreReplies(message: TextMessage, count: Int, lastAt: Long, go: () -> Unit) {
    val time = remember(lastAt) { java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(lastAt)) }
    val label = stringResource(R.string.chat_more_replies, pluralStringResource(R.plurals.chat_replies_more, count, count), dayLabel(dayOf(lastAt)), time)
    Box(Modifier.fillMaxWidth(), contentAlignment = if (message.outgoing) Alignment.CenterEnd else Alignment.CenterStart) {
        Text(
            label, style = LibraryType.Tiny, color = LibraryColors.Muted,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = go).padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}


/**
 * A link to the rest of a thread, the first or last row of a tray: the whole row is the target, 30 dp high, its words
 * small, muted and centred (Fable's A, mockups/replies/v5/segment-links.png).
 */
@Composable
internal fun ThreadLink(label: String, go: () -> Unit, top: Boolean = false) {
    // The top row sits close under what is above it, the head or the picture (2026-11-29, hen: "too much spacing between
    // the link and the image, make it a bit closer"): 4 dp over its words, 6 under.
    Box(
        Modifier.fillMaxWidth().clickable(interactionSource = null, indication = null, role = Role.Button, onClick = go).then(if (top) Modifier.padding(top = 4.dp, bottom = 6.dp) else Modifier.height(30.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = LibraryType.Tiny, color = LibraryColors.Muted, maxLines = 1)
    }
}

/**
 * In a message's own tray, over each run of its replies, a thin line each side of when the run came, grouping it; the
 * replies under it show no time of their own (2026-11-29, hen: "isn't it supposed to group messages in a row?", then
 * "show time only on deviders, non on messages in the main thread"). Over a run that came later, after other messages,
 * it starts with "↓" and a tap goes to where that run shows in the chat ([go]); over the first run, which came with the
 * message, it is only the time.
 */
@Composable
internal fun LaterDivider(at: Long, go: (() -> Unit)?) {
    val time = remember(at) { java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(at)) }
    val day = dayLabel(dayOf(at))
    val said = if (go != null) stringResource(R.string.chat_part_at, day, time) else "$day $time"
    Row(
        Modifier.fillMaxWidth().then(if (go != null) Modifier.clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = said, onClick = go) else Modifier).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.weight(1f).height(1.dp).background(LibraryColors.Muted.copy(alpha = 0.35f)))
        Text(said, style = LibraryType.Tiny, color = LibraryColors.Muted, maxLines = 1)
        Box(Modifier.weight(1f).height(1.dp).background(LibraryColors.Muted.copy(alpha = 0.35f)))
    }
}

/** "↑ 2 earlier replies": every reply of the thread before a part. */
@Composable
internal fun earlierLabel(count: Int): String = pluralStringResource(R.plurals.chat_replies_earlier, count, count)

/** "↓ 3 more replies · today 13:31": every reply of the thread still to come, and when the next part starts. */
@Composable
internal fun laterLabel(count: Int, at: Long): String {
    val time = remember(at) { java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(at)) }
    return stringResource(R.string.chat_more_replies, pluralStringResource(R.plurals.chat_replies_more, count, count), dayLabel(dayOf(at)), time)
}

/**
 * Jumps to the item at [index] at once, with no scroll to watch however far it is (2026-11-29, hen: "don't show full
 * scroll animation because it can be very long if the message is years old"): one that fits is centred; a taller one
 * shows its end when going up ([down] false) and its start when going down, 72 dp from that edge. The list's start is
 * its bottom edge (newest first); [edge] is those 72 dp in pixels. It is looked up again once, as pictures near it load and change the list.
 */
internal suspend fun androidx.compose.foundation.lazy.LazyListState.goTo(down: Boolean, edge: Float, index: () -> Int?) {
    // Already wholly on screen: it stays where it is (only its glow), no flash of the list jumping away and back.
    index()?.let { target ->
        val seen = layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
        if (seen != null && seen.offset >= layoutInfo.viewportStartOffset && seen.offset + seen.size <= layoutInfo.viewportEndOffset) return
    }
    scrollToItem(index() ?: return)
    androidx.compose.runtime.withFrameNanos { }
    val i = index() ?: return
    scrollToItem(i)
    androidx.compose.runtime.withFrameNanos { }
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == i } ?: return
    val height = layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset
    // Where its bottom edge should sit, measured up from the list's bottom; it is at 0 now.
    val bottom = when {
        item.size <= height -> (height - item.size) / 2f
        down -> height - edge - item.size
        else -> edge
    }
    scrollBy(-bottom)
}

/** How far from the screen's edge a part taller than the screen lands after a jump. */
internal val JUMP_EDGE = 72.dp

/**
 * A picture (or a whole message's pictures) shown once on its screen (2026-12-02, hen approved, mock `collapse-picture.png`):
 * where its latest later part lands close below, its place in the message is this slim line in the bubble's colour, as an
 * earlier part's head is: a 32 dp rounded thumbnail (small ones for a whole message), what it is ("Your picture · today
 * 12:21", "Picture 2", "our trip · 3 pictures") and ⌄ at the end, which opens the picture in place. Its tray, with the
 * replies before the latest part, stays under it.
 */
@Composable
internal fun CollapsedPicture(
    fold: com.chencohen.ptt.messaging.ReplyFold.Fold,
    root: TextMessage,
    preview: suspend (String, String) -> ByteArray?,
    toggle: () -> Unit,
    modifier: Modifier = Modifier,
    /** This line is the one the reader just tapped: its chevron turns. */
    animate: Boolean = false,
    /** Opened in place: the picture shows under this same line, which stays where it is, ⌃ for ⌄ (2026-12-02, hen). */
    open: Boolean = false,
) {
    val colour = if (root.outgoing) LibraryColors.Mine else LibraryColors.Theirs
    val ink = if (root.outgoing) LibraryColors.OnMine else LibraryColors.OnTheirs
    val dayWord = dayLabel(dayOf(root.at))
    val sent = remember(root.at, dayWord) { dayWord + " " + java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(root.at)) }
    val title = when {
        fold.whole -> pluralStringResource(R.plurals.fold_whole, fold.pictures, fold.caption.ifEmpty { stringResource(R.string.chat_reply_picture) }, fold.pictures)
        fold.single -> stringResource(if (root.outgoing) R.string.fold_single_mine else R.string.fold_single_theirs)
        else -> stringResource(R.string.fold_picture_n, fold.number)
    }
    val said = stringResource(if (open) R.string.fold_close else R.string.fold_open)
    val thumbs = if (fold.whole) fold.items.take(3) else listOf(fold.item)
    val side = if (fold.whole) 24.dp else 32.dp
    Row(
        modifier.fillMaxWidth().background(colour).testTag("fold-${fold.root}-${fold.item}")
            .semantics { contentDescription = said }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = said, onClick = toggle)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            thumbs.forEach { id ->
                val thumb = replyThumb(root, id, preview, THUMB_SIDE)
                Box(Modifier.size(side).clip(RoundedCornerShape(6.dp)).background(ink.copy(alpha = 0.10f))) {
                    if (thumb != null) Image(thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                }
            }
        }
        Text(title, style = LibraryType.Message, color = ink, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        // The time and the chevron together at the line's end (the left in Hebrew), so the chevron never moves as it opens
        // (2026-12-02, hen: "the chevron should be to the left with the time so it wouldn't move when open").
        Text(sent, style = LibraryType.Tiny, color = ink.copy(alpha = 0.7f), maxLines = 1)
        FoldChevron(open = open, tint = ink, fill = ink.copy(alpha = 0.12f), animate = animate)
    }
}

/**
 * A text message folded to one compact line (2026-12-02, hen: "when replying on a message, can you make the original
 * message compact and the last segment thread of that message with the full message and not ellipsis?"), by the
 * pictures' rule: where its latest later part lands close below (and shows the words whole), its bubble here is its first
 * words on one line, their time and ⌄, which opens it in place; its tray of earlier replies stays under it.
 */
@Composable
internal fun CollapsedText(fold: com.chencohen.ptt.messaging.ReplyFold.Fold, root: TextMessage, toggle: () -> Unit, animate: Boolean = false, open: Boolean = false,
    /** Which way its chevron points: as [open], but already ⌄ while the opened bubble shrinks back to its line. */
    turned: Boolean = open) {
    val ink = if (root.outgoing) LibraryColors.OnMine else LibraryColors.OnTheirs
    val time = remember(root.at) { java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(root.at)) }
    val said = stringResource(if (open) R.string.fold_close else R.string.fold_open)
    // One line folded; opened, the same line's words go on below it, wrapped, while the time and the chevron stay at its
    // top end (the left in Hebrew), where they were (2026-12-02, hen: "the chevron should be to the left with the time so
    // it wouldn't move when open"). Always a ⌄: folded, the tray under it has only the thread's first part.
    Row(
        Modifier.testTag("fold-${fold.root}-").semantics { contentDescription = said }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = said, onClick = toggle),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            if (open) root.body.trim() else root.body.replace('\n', ' ').trim(), style = LibraryType.Message, color = ink,
            maxLines = if (open) Int.MAX_VALUE else 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false).padding(top = 2.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(time, style = LibraryType.Tiny, color = ink.copy(alpha = 0.7f), maxLines = 1)
            FoldChevron(open = turned, tint = ink, fill = ink.copy(alpha = 0.12f), animate = animate)
        }
    }
}

/**
 * The one chevron of a picture's collapse and expand (2026-12-02, hen: "the chevron is ugly"): drawn in the icons' own weight (a 2 dp
 * stroke, round caps and joins), 20 dp in a 28 dp circle with a faint fill. Down (⌄) on the slim line, up (⌃) on the opened picture; the one
 * that comes up after a tap ([animate]) starts as the other turned and rotates 180° in the move, so the two read as one icon.
 */
@Composable
internal fun FoldChevron(open: Boolean, tint: androidx.compose.ui.graphics.Color, fill: androidx.compose.ui.graphics.Color, animate: Boolean, modifier: Modifier = Modifier) {
    val target = if (open) 180f else 0f
    val turn = remember { Animatable(if (animate) 180f - target else target) }
    LaunchedEffect(target) { if (turn.value != target) turn.animateTo(target, tween(300, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    Box(modifier.size(28.dp).background(fill, CircleShape), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.size(20.dp).graphicsLayer { rotationZ = turn.value }) {
            val w = size.width
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(w * 0.25f, w * 0.38f)
                lineTo(w * 0.5f, w * 0.63f)
                lineTo(w * 0.75f, w * 0.38f)
            }
            drawPath(
                path, tint,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round,
                ),
            )
        }
    }
}

/** The ⤢ on a picture of the message page that has replies (a 26 dp circle in its top end corner): opens that picture's thread page. */
@Composable
internal fun ExpandThreadButton(item: String, open: () -> Unit, modifier: Modifier = Modifier) {
    val said = stringResource(R.string.page_open_thread)
    Box(
        modifier.size(26.dp).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f), CircleShape)
            .testTag("page-expand-$item")
            .semantics { contentDescription = said }
            .clickable(role = Role.Button, onClick = open),
        contentAlignment = Alignment.Center,
    ) {
        Icon(LibraryIcons.Expand, said, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(16.dp))
    }
}

/** A reply's chip, or my words just sent from a writing box ([text], then [message] null), in the tray's own chip: the box's and its reply's share [key], so one turns into the other in place. */
@Composable
internal fun PageChip(key: String, message: TextMessage?, text: String?, reach: (String) -> ReadMarks.Reach? = { null }) {
    val d = text?.let { com.chencohen.ptt.messaging.ChatRow.LiveDraft(key, null, it, null, "", mine = true) }
    ThreadChip(ChipEntry(key, message, d), showTime = false, unread = false, reach = reach, home = true)
}

@Composable
private fun rememberDividers(dividers: List<com.chencohen.ptt.messaging.ChatRow.Part>): Map<String, @Composable () -> Unit> =
    remember(dividers) { buildMap<String, @Composable () -> Unit> { dividers.forEach { d -> put(d.first) { LaterDivider(d.at, null) } } } }
