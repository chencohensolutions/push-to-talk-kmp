package com.chencohen.ptt.ui.contacts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.MediaKind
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
 * A message or one picture that a swipe toward the end (right; left in Hebrew) answers, as in Signal: it follows the
 * finger, the Reply arrow fades in behind it, a tick once it would reply, and it springs back as it is let go.
 */
@Composable
internal fun SwipeToReply(
    enabled: Boolean, onReply: () -> Unit, modifier: Modifier = Modifier,
    /** Instead of [onReply]: given where the swipe started, so one swipe over a whole message can answer the picture under the finger. */
    onReplyAt: ((androidx.compose.ui.geometry.Offset) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        Box(modifier) { content() }
        return
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val trigger = with(density) { SWIPE_TRIGGER.toPx() }
    val max = with(density) { SWIPE_MAX.toPx() }
    var armed by remember { mutableStateOf(false) }
    var start by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    Box(
        modifier.pointerInput(rtl) {
            detectHorizontalDragGestures(
                onDragStart = { start = it },
                onDragEnd = {
                    if (armed) onReplyAt?.invoke(start) ?: onReply()
                    armed = false
                    scope.launch { offset.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 500f)) }
                },
                onDragCancel = {
                    armed = false
                    scope.launch { offset.animateTo(0f, tween(150)) }
                },
            ) { change, dx ->
                val toward = if (rtl) -dx else dx
                // Heavier the further it goes, so it never runs off.
                val next = (offset.value + toward * (1f - offset.value / max * 0.6f)).coerceIn(0f, max)
                if (next > 0f) change.consume()
                scope.launch { offset.snapTo(next) }
                val now = next >= trigger
                if (now && !armed) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                armed = now
            }
        },
    ) {
        // The arrow is drawn over the row's own height (never taller than a thin half bubble, 2026-11-28, hen: no gap).
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterStart) {
        Box(
            Modifier.padding(start = 10.dp).requiredSize(30.dp)
                .graphicsLayer {
                    val shown = (offset.value / trigger).coerceIn(0f, 1f)
                    alpha = shown
                    scaleX = 0.6f + 0.4f * shown
                    scaleY = scaleX
                }
                .background(LibraryColors.Raised, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(LibraryIcons.Reply, null, tint = if (armed) LibraryColors.Accent else LibraryColors.OnBackground, modifier = Modifier.size(18.dp)) }
        }
        Box(Modifier.graphicsLayer { translationX = if (rtl) -offset.value else offset.value }) { content() }
    }
}

/** Who wrote [message], for "Reply to …": "your message" for mine, the author in a group, else the contact. */
@Composable
internal fun replyName(message: TextMessage, contactName: String): String = when {
    message.outgoing -> stringResource(R.string.chat_reply_you)
    else -> message.author ?: contactName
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
private fun replyThumb(message: TextMessage, item: String, preview: suspend (String, String) -> ByteArray?): ImageBitmap? {
    val media = message.media ?: return null
    val one = media.items.firstOrNull { it.id == item } ?: media.items.firstOrNull { it.kind != MediaKind.FILE } ?: return null
    if (one.kind == MediaKind.FILE) return null
    var bitmap by remember(message.id, one.id) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(message.id, one.id) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = preview(message.id, one.id) ?: return@runCatching null
                val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
            }.getOrNull()
        }
    }
    return bitmap
}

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

/** One clock for a sub-thread's folding and opening: height, fades and faces together (2026-11-25 rule: one move). */
private const val FOLD_MS = 300

/**
 * The replies' chip (2026-11-29, hen picked "B · Count chip on the bubble", mockups/replies/reply-layouts-v2.png): on
 * the bubble's bottom edge, or a picture's corner, like a reaction: a dot while some are unread, the repliers' faces (up
 * to three, overlapped), how many, and a chevron; a tap opens the replies under it or folds them (kept on this phone).
 */
@Composable
internal fun RepliesChip(replies: List<TextMessage>, folded: Boolean, toggle: () -> Unit, modifier: Modifier = Modifier) {
    if (replies.isEmpty()) return
    val unread = replies.any { !it.outgoing && !it.read }
    val who = replies.map { if (it.outgoing) "" else it.author ?: it.user }.distinct().takeLast(3)
    val turn by androidx.compose.animation.core.animateFloatAsState(if (folded) 0f else 180f, tween(FOLD_MS), label = "chevron")
    val label = pluralStringResource(R.plurals.chat_replies, replies.size, replies.size)
    Row(
        modifier.height(28.dp).clip(CircleShape).background(LibraryColors.Background).padding(2.dp)
            .clip(CircleShape).background(LibraryColors.Raised)
            .clickable(role = Role.Button, onClickLabel = label, onClick = toggle)
            .padding(start = 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (unread) Box(Modifier.padding(start = 2.dp, end = 4.dp).size(6.dp).background(LibraryColors.Accent, CircleShape))
        Box(Modifier.padding(end = 5.dp)) {
            who.forEachIndexed { i, user ->
                Box(Modifier.padding(start = (i * 11).dp)) { Avatar(user, size = 18.dp, name = user.ifEmpty { "•" }) }
            }
        }
        Text(replies.size.toString(), color = LibraryColors.Accent, style = LibraryType.Small)
        Icon(LibraryIcons.ChevronDown, null, tint = LibraryColors.Muted, modifier = Modifier.padding(start = 3.dp).size(12.dp).graphicsLayer { rotationZ = turn })
    }
}

/** Overlaps what is above by [by]: drawn that much higher, and takes that much less room (a chip on a bubble's edge). */
internal fun Modifier.overlapUp(by: androidx.compose.ui.unit.Dp): Modifier = this.then(
    Modifier.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val up = by.roundToPx().coerceAtMost(placeable.height)
        layout(placeable.width, placeable.height - up) { placeable.place(0, -up) }
    },
)

/**
 * The replies under a message (or a picture of it), open while not [folded] (its chip folds them): hung from a thin
 * elbow line on the side of the message they answer ([rootMine]: the end, else the start), in that bubble's colour
 * ([line]); the chat's own bubbles, indented, each on its own side; the last [Replies.SHOWN] with "3 earlier replies"
 * over them. Folding and opening are one 300 ms move; nothing slides sideways, so nothing flips in Hebrew.
 */
@Composable
internal fun SubThread(
    replies: List<TextMessage>,
    folded: Boolean,
    rootMine: Boolean,
    line: androidx.compose.ui.graphics.Color,
    /** "3 earlier replies" opened, kept while the chat is open. */
    open: Boolean,
    setOpen: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    reply: @Composable (TextMessage) -> Unit,
) {
    if (replies.isEmpty()) return
    val accent = LibraryColors.Accent
    val lineColor = line.copy(alpha = 0.7f)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val lineAtEnd = rootMine
    val spec = tween<androidx.compose.ui.unit.IntSize>(FOLD_MS)
    val fade = tween<Float>(FOLD_MS)
    androidx.compose.animation.AnimatedVisibility(
        !folded,
        modifier = modifier.fillMaxWidth(),
        enter = androidx.compose.animation.expandVertically(spec, expandFrom = Alignment.Top) + androidx.compose.animation.fadeIn(fade),
        exit = androidx.compose.animation.shrinkVertically(spec, shrinkTowards = Alignment.Top) + androidx.compose.animation.fadeOut(fade),
    ) {
        Column(
            Modifier.fillMaxWidth()
                .padding(top = 2.dp, bottom = 2.dp)
                .drawBehind {
                    // The elbow: down from under the bubble, then a small curve in toward the replies.
                    val w = 2.dp.toPx()
                    val inset = 22.dp.toPx()
                    val r = 8.dp.toPx()
                    val right = (lineAtEnd && !rtl) || (!lineAtEnd && rtl)
                    val x = if (right) size.width - inset else inset
                    val bottom = size.height - 14.dp.toPx()
                    val toward = if (right) -1f else 1f
                    val path = androidx.compose.ui.graphics.Path().apply {
                        moveTo(x, 0f)
                        lineTo(x, bottom - r)
                        quadraticTo(x, bottom, x + toward * r, bottom)
                    }
                    drawPath(path, lineColor, style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
                .then(if (lineAtEnd) Modifier.padding(end = 30.dp, start = 8.dp) else Modifier.padding(start = 30.dp, end = 8.dp)),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val hidden = replies.size - Replies.SHOWN
            if (hidden > 0) {
                androidx.compose.animation.AnimatedVisibility(
                    !open,
                    enter = androidx.compose.animation.expandVertically(spec) + androidx.compose.animation.fadeIn(fade),
                    exit = androidx.compose.animation.shrinkVertically(spec) + androidx.compose.animation.fadeOut(fade),
                    modifier = Modifier.align(if (lineAtEnd) Alignment.End else Alignment.Start),
                ) {
                    Row(
                        Modifier.height(36.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { setOpen(true) }.padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (replies.dropLast(Replies.SHOWN).any { !it.outgoing && !it.read }) Box(Modifier.padding(end = 6.dp).size(6.dp).background(accent, CircleShape))
                        Text(pluralStringResource(R.plurals.chat_replies_earlier, hidden, hidden), color = accent, style = LibraryType.Tiny)
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    open,
                    enter = androidx.compose.animation.expandVertically(spec, expandFrom = Alignment.Bottom) + androidx.compose.animation.fadeIn(fade),
                    exit = androidx.compose.animation.shrinkVertically(spec, shrinkTowards = Alignment.Bottom) + androidx.compose.animation.fadeOut(fade),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        replies.dropLast(Replies.SHOWN).forEach { m -> androidx.compose.runtime.key(m.id) { reply(m) } }
                    }
                }
            }
            replies.takeLast(Replies.SHOWN).forEach { m -> androidx.compose.runtime.key(m.id) { reply(m) } }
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
