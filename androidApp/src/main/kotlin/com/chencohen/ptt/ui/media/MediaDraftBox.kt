package com.chencohen.ptt.ui.media

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.draw.drawBehind
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.draw.drawWithContent
import com.chencohen.ptt.ui.contacts.bubbleMaxWidth
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.graphics.asImageBitmap
import com.chencohen.ptt.R
import com.chencohen.ptt.media.ChatShape
import com.chencohen.ptt.media.PictureChoice
import com.chencohen.ptt.media.PictureGroups
import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.MediaKind
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType

/** Pictures picked for a chat, not sent yet: shown in the writing bubble, the caption written under them. */
class MediaDraft(
    val messages: List<TextMessage>,
    /** Sends them with [caption], less the items taken out ([removed], by item id), with words above pictures ([texts]) and what was chosen of their groups and shapes ([choices]), by item id. */
    val send: (caption: String, removed: Set<String>, texts: Map<String, String>, choices: Map<String, PictureChoice>) -> Unit,
    /** Drops them all. */
    val drop: () -> Unit,
    /** Opens crop and focus on picture [itemId] of [messageId] (2026-11-28, hen); null: not offered. */
    val crop: ((messageId: String, itemId: String) -> Unit)? = null,
)

/**
 * The one picture of a draft in the box's drawing, from [top] to [bottom] of it in pixels: whole there and mostly a square in
 * the chat (ChatShape). On its way it is cut, not squashed: a tall one loses its top and bottom, [fromTop] of it at the top; a
 * wide one grows and loses its sides, [fromLeft] of it at the left.
 */
internal class DraftCut(val top: Int, val bottom: Int, val fromTop: Float, val fromLeft: Float)

/**
 * The writing bubble with pictures in it (2026-11-28, hen: "the image should be 100% width and the textbox should be
 * its max width of a bubble"): the pictures edge to edge across the screen, each in its own shape with ✕ to take it
 * out, between two half bubbles outlined in the writing colour on my side, a bubble's widest. The bottom one is the
 * text box: the caption, Send, and the trash that drops them all. So the draft already looks like the message it
 * becomes (MediaMessage), and Send moves nothing sideways. The pictures take the whole height when they need it, the
 * caption box staying in view under them, and scroll when they need more (2026-11-28, hen: "make it full height if
 * needed so i could view all images before i send"). Each picture's ✕, crop and Aa sit together in its top corner and
 * stay in view while it scrolls ("keep the x and crop and text button in view, at the same top corner").
 * ✕ on the last one drops the draft. The pictures stay whole here; the link on the seam between two says whether they
 * will be one group, the pill whether each is a square in the chat or whole (ChatShape), and the star which of a group shows first (2026-12-31, hen: "i want to be able to set it also before
 * sending the message"; PictureGroups).
 */
@Composable
internal fun MediaDraftBox(
    draft: MediaDraft,
    preview: suspend (messageId: String, itemId: String) -> ByteArray?,
    modifier: Modifier = Modifier,
    /**
     * What was written in the chat's box before the pictures came: it is their caption now (2026-12-22, hen: "the image
     * added to empty message, it should be added to the text"). [wordsTaken] lets go of it there; [wordsBack] gets the
     * caption back when the pictures are dropped.
     */
    words: String = "",
    wordsTaken: () -> Unit = {},
    wordsBack: (String) -> Unit = {},
    /** Send: a picture of the box as drawn, where it is, and its picture the chat will cut, so it flies into the chat as its message (2026-11-28, hen). */
    fly: (androidx.compose.ui.graphics.ImageBitmap, androidx.compose.ui.geometry.Rect, DraftCut?) -> Unit = { _, _, _ -> },
) {
    val layer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    var bounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Send sends them whole, caption or none, and the whole box flies into the chat (2026-12-03, hen: Send with the box
    // empty used to send the pictures first and leave the caption box open, "i need to tap send again ... this is a bug").
    fun sendNow(flies: Boolean, cut: DraftCut?, action: () -> Unit) {
        val at = bounds
        if (!flies || at == null) return action()
        scope.launch {
            runCatching { layer.toImageBitmap() }.getOrNull()?.let { fly(it, at, cut) }
            action()
        }
    }
    var caption by rememberSaveable(draft.messages.firstOrNull()?.id, stateSaver = androidx.compose.ui.text.input.TextFieldValue.Saver) {
        mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(words, androidx.compose.ui.text.TextRange(words.length)))
    }
    LaunchedEffect(draft.messages.firstOrNull()?.id) { if (words.isNotEmpty()) wordsTaken() }
    fun drop() {
        if (caption.text.isNotBlank()) wordsBack(caption.text)
        draft.drop()
    }
    var removed by remember(draft.messages.firstOrNull()?.id) { mutableStateOf(emptySet<String>()) }
    // Words above a picture (2026-11-28, hen: "add text above any image"), by item id, and the one being written.
    var texts by remember(draft.messages.firstOrNull()?.id) { mutableStateOf(emptyMap<String, String>()) }
    var writingAbove by remember(draft.messages.firstOrNull()?.id) { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(draft.messages.firstOrNull()?.id) { runCatching { focus.requestFocus() } }
    val coral = LibraryColors.Writing
    // Which are joined or set apart, which shows first, and which are a square or whole, by item id.
    var choices by remember(draft.messages.firstOrNull()?.id) { mutableStateOf(emptyMap<String, PictureChoice>()) }
    // What is left of [m], with that.
    fun left(m: TextMessage): List<AttachmentContent> = PictureGroups.chosen(m.media?.items.orEmpty().filter { it.id !in removed }, choices)
    fun choose(m: TextMessage, to: (List<AttachmentContent>) -> List<AttachmentContent>) { choices = choices + PictureGroups.choices(to(left(m))) }
    val items = draft.messages.flatMap { m -> left(m).map { m to it } }
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { drop() }
        return
    }
    // The pictures take all the height they need, up to the whole screen less the header and the caption box (and the
    // keyboard when it is up), so the caption box under them always stays in view (2026-11-28, hen: "i cant see the
    // text bubble when many images included"; "make it full height if needed so i could view all images").
    val screen = LocalConfiguration.current.screenHeightDp
    val keyboard = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current).let { px -> px / androidx.compose.ui.platform.LocalDensity.current.density }
    val guess = (screen - keyboard - ROOM_AROUND).coerceAtLeast(MIN_PICTURES)
    // The screen's guess (used until the box is measured) misses the bars, the reply quote and whatever sits under the box, so many pictures still pushed
    // the box past the chat's header (2026-12-06, hen: "the textbox is clipped when too many photos in message"). The
    // box rests on the chat's bottom, so the pictures are held to what is left between its top and the header's bottom
    // ([LocalDraftCeiling]): they shrink by as much as the box reaches over it, and grow back by the room left.
    val ceiling = LocalDraftCeiling.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    var picturesPx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var fits by remember { mutableStateOf<Float?>(null) }
    val maxPictures = (fits ?: guess).coerceAtLeast(MIN_PICTURES).dp
    val scroll = rememberScrollState()
    var picturesTop by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val squares = LocalSquares.current
    // One picture alone, whole here and a square in the chat: what it loses on its way there.
    fun cut(): DraftCut? {
        val item = items.singleOrNull()?.second?.takeIf { it.kind != MediaKind.FILE && it.id != writingAbove && texts[it.id].isNullOrEmpty() } ?: return null
        val at = bounds ?: return null
        if (!ChatShape.isSquare(item, squares)) return null
        val (focusX, focusY) = item.crop?.focusInCrop ?: (0.5f to 0.5f)
        val fromTop = ChatShape.cutFromTop(at.width / ChatShape.own(item), at.width, focusY, scroll.value.toFloat(), picturesPx.toFloat()) ?: 0f
        val top = (picturesTop - at.top).toInt()
        return if (top < 0) null else DraftCut(top, top + picturesPx, fromTop, focusX)
    }
    val width = bubbleMaxWidth()
    // Edge to edge: out through the side margins the writing area keeps (as the pictures in the chat).
    // On the chat's own colour, so the messages it rises over don't show through it (2026-12-11, hen: "the message
    // bubble is transparent, it shouldn't").
    Column(
        modifier.fillMaxWidth().bleed(12.dp).background(LibraryColors.Background)
            .onGloballyPositioned {
                val at = it.boundsInWindow()
                bounds = at
                if (ceiling > 0f && picturesPx > 0) {
                    val room = (picturesPx + at.top - ceiling) / density.density - GAP_UNDER_HEADER
                    if (fits == null || kotlin.math.abs(room - fits!!) >= 1f) fits = room
                }
            }
            .drawWithContent {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.End,
    ) {
        // The top half: where and when they were taken, as on the message it becomes.
        val taken = takenAndWhere(items.map { it.second })
        Box(Modifier.padding(horizontal = 12.dp).width(width).heightIn(min = 10.dp).writingHalf(coral, top = true).padding(horizontal = 14.dp, vertical = if (taken != null) 6.dp else 0.dp)) {
            if (taken != null) Text(taken, color = LibraryColors.Muted, style = LibraryType.Tiny, maxLines = takenLines(items.map { it.second }), overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        Column(
            Modifier.fillMaxWidth().heightIn(max = maxPictures).onSizeChanged { picturesPx = it.height }.onGloballyPositioned { picturesTop = it.positionInWindow().y }.verticalScroll(scroll),
        ) {
            items.forEachIndexed { index, (message, item) ->
                // As on the message it becomes: what changed from the picture above, in a strip above it.
                val change = changeAt(items.map { it.second }, index)
                // Words above this picture: a field in a strip of the writing outline, as on the message it becomes.
                val above = texts[item.id].orEmpty()
                if (writingAbove == item.id || above.isNotEmpty()) {
                    val aboveFocus = remember(item.id) { FocusRequester() }
                    LaunchedEffect(writingAbove == item.id) { if (writingAbove == item.id) runCatching { aboveFocus.requestFocus() } }
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        Box(Modifier.padding(horizontal = 12.dp).width(width).writingSides(coral).padding(start = 14.dp, end = 14.dp, top = if (index == 0) 0.dp else 10.dp, bottom = if (change != null) 0.dp else 4.dp)) {
                            if (above.isEmpty()) Text(stringResource(R.string.media_text_above_hint), color = LibraryColors.Muted, style = LibraryType.Message)
                            BasicTextField(
                                above, { v -> texts = texts + (item.id to v) }, Modifier.fillMaxWidth().focusRequester(aboveFocus),
                                textStyle = LibraryType.Message.copy(color = LibraryColors.OnBackground),
                                cursorBrush = SolidColor(LibraryColors.OnBackground),
                                maxLines = 6,
                            )
                        }
                    }
                }
                // Its own place and time right above it, under the words above it (hen: "it should be below the text").
                if (change != null) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    Box(Modifier.padding(horizontal = 12.dp).width(width).writingSides(coral)) { PictureNote(change, top = if (above.isNotEmpty() || writingAbove == item.id) 0.dp else 6.dp) }
                } else if (index > 0 && writingAbove != item.id && above.isEmpty()) androidx.compose.foundation.layout.Spacer(Modifier.height(2.dp))
                val own = left(message)
                val place = own.indexOfFirst { it.id == item.id }
                val together = PictureGroups.with(own, item.id)
                // Where this picture lies in the scrolled column, so its buttons can stay in view.
                var top by remember(item.id) { androidx.compose.runtime.mutableFloatStateOf(0f) }
                var tall by remember(item.id) { androidx.compose.runtime.mutableFloatStateOf(0f) }
                Box(Modifier.onPlaced { top = it.positionInParent().y; tall = it.size.height.toFloat() }) {
                    when (item.kind) {
                        MediaKind.IMAGE, MediaKind.VIDEO -> Picture(message, item, preview, select = null, whole = true) {}
                        else -> Text(item.name, color = LibraryColors.OnBackground, style = LibraryType.Message, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
                    }
                    // What of it the chat will show, when that is a square; the pill turns it.
                    val choice = ChatShape.canChoose(item)
                    val square = choice && ChatShape.isSquare(item, squares)
                    val squared by androidx.compose.animation.core.animateFloatAsState(if (square) 1f else 0f, androidx.compose.animation.core.tween(180), label = "draft square")
                    if (choice) androidx.compose.foundation.layout.Spacer(Modifier.matchParentSize().squareOver(item) { squared })
                    // Aa, crop and ✕ together in its top corner, held at the top of what shows of it while it scrolls
                    // (and at its bottom once only that much is left).
                    Row(
                        Modifier.align(Alignment.TopEnd)
                            .offset {
                                // In a tall one's square, which is what stays of it; a wide one's is too narrow for them.
                                val room = ChatShape.squareIn(item, bounds?.width ?: 0f, tall)
                                val from = room.top.coerceAtLeast(0f) * squared
                                val end = tall + (minOf(tall, room.top + room.side) - tall) * squared
                                val most = (end - BUTTONS_HIGH.dp.toPx()).coerceAtLeast(from)
                                androidx.compose.ui.unit.IntOffset(0, (scroll.value - top).coerceIn(from, most).toInt())
                            }
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // The one its group shows first (2026-12-31, hen: "choose the main image that will be shown").
                        if (together != null) {
                            val main = own[together.main].id == item.id
                            Box(
                                Modifier.size(BUTTON.dp).clip(CircleShape).background(Color(0x99000000)).testTag("draft-first-${item.id}")
                                    .clickable(enabled = !main, onClickLabel = stringResource(R.string.media_show_first)) { choose(message) { PictureGroups.first(it, item.id, System.currentTimeMillis()) } },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(if (main) LibraryIcons.StarFilled else LibraryIcons.Star, stringResource(if (main) R.string.media_shows_first else R.string.media_show_first), tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                        // Write above this picture.
                        if (above.isEmpty() && writingAbove != item.id) Box(
                            Modifier.size(BUTTON.dp).clip(CircleShape).background(Color(0x99000000))
                                .clickable(onClickLabel = stringResource(R.string.media_text_above)) { writingAbove = item.id },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Aa", color = Color.White, style = LibraryType.Small)
                        }
                        // Crop and focus (2026-11-28, hen): teal once this picture has a composition of its own.
                        val crop = draft.crop
                        if (crop != null && item.kind == MediaKind.IMAGE) Box(
                            Modifier.size(BUTTON.dp).clip(CircleShape)
                                .background(if (item.crop != null) LibraryColors.Accent else Color(0x99000000))
                                .clickable(onClickLabel = stringResource(R.string.media_crop)) { crop(message.id, item.id) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(LibraryIcons.Crop, stringResource(R.string.media_crop), tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        // A square in the chat, or whole (2026-12-31, hen: "make the auto crop to square ... optional"); a
                        // crop by hand has its own shape, and no button.
                        if (choice) ShapePill(
                            item, square, words = true,
                            Modifier.height(BUTTON.dp).clip(CircleShape).testTag("draft-square-${item.id}")
                                .clickable { choose(message) { ChatShape.choose(it, item.id, !square, System.currentTimeMillis()) } },
                        )
                        Box(
                            Modifier.size(BUTTON.dp).clip(CircleShape).background(Color(0x99000000))
                                .clickable {
                                    // Those around it meet as their seams were.
                                    choose(message) { PictureGroups.without(it, item.id) }
                                    removed = removed + item.id
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(LibraryIcons.Close, stringResource(R.string.media_draft_remove), tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                    // On the seam with the picture above; with a strip of words between them, beside it at the start.
                    if (PictureGroups.hasSeam(own, place)) {
                        val strip = change != null || writingAbove == item.id || above.isNotEmpty()
                        SeamButton(
                            item.id, PictureGroups.joined(own, place),
                            Modifier.align(if (strip) Alignment.TopStart else Alignment.TopCenter).offset(x = if (strip) 16.dp else 0.dp, y = -SEAM / 2 - 1.dp),
                        ) { choose(message) { PictureGroups.flip(it, item.id, System.currentTimeMillis()) } }
                    }
                }
            }
        }
        Row(
            Modifier.padding(horizontal = 12.dp).width(width).writingHalf(coral, top = false).padding(start = 4.dp, end = 6.dp, top = 4.dp, bottom = 6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = { drop() }), contentAlignment = Alignment.Center) {
                Icon(LibraryIcons.Trash, stringResource(R.string.media_draft_drop), tint = LibraryColors.Muted, modifier = Modifier.size(20.dp))
            }
            Box(Modifier.weight(1f).padding(vertical = 10.dp)) {
                if (caption.text.isEmpty()) Text(stringResource(R.string.media_caption_hint), color = LibraryColors.Muted, style = LibraryType.Message)
                BasicTextField(
                    caption, { caption = it }, Modifier.fillMaxWidth().focusRequester(focus),
                    textStyle = LibraryType.Message.copy(color = LibraryColors.OnBackground),
                    cursorBrush = SolidColor(LibraryColors.OnBackground),
                    maxLines = 6,
                )
            }
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(coral).clickable { sendNow(true, cut()) { draft.send(caption.text, removed, texts, choices) } },
                contentAlignment = Alignment.Center,
            ) {
                Icon(LibraryIcons.ArrowUp, stringResource(R.string.media_draft_send), tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/**
 * Whether [item] is a [square] in the chat or whole: white with a small square, or dark with a small outline of its own way up
 * (2026-12-31, hen; mock picture-groups/square-optional.png). [words]: it says so too; else only to TalkBack.
 */
@Composable
internal fun ShapePill(item: AttachmentContent, square: Boolean, words: Boolean, modifier: Modifier = Modifier) {
    val name = stringResource(if (square) R.string.crop_square else R.string.media_whole)
    val ink = if (square) Color(0xFF111111) else Color.White
    val wide = when {
        square -> 13.dp
        ChatShape.own(item) > 1f -> 16.dp
        else -> 9.dp
    }
    val high = when {
        square -> 13.dp
        ChatShape.own(item) > 1f -> 9.dp
        else -> 16.dp
    }
    val shape = if (words) CircleShape else androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
    Row(
        modifier.background(if (square) Color.White else Color(0x99000000), shape)
            .then(if (square) Modifier else Modifier.border(1.dp, Color(0x66FFFFFF), shape))
            .then(if (words) Modifier.padding(horizontal = 12.dp) else Modifier.size(30.dp).semantics { contentDescription = name }),
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(wide, high).border(1.5.dp, ink, androidx.compose.foundation.shape.RoundedCornerShape(2.5.dp)))
        if (words) Text(name, color = ink, style = LibraryType.Small, maxLines = 1)
    }
}

/** Over [item] drawn whole: what falls outside the square the chat will show is dimmed, and the square outlined in dashes, as far as [shown] (0 to 1). */
private fun Modifier.squareOver(item: AttachmentContent, shown: () -> Float): Modifier = drawBehind {
    val on = shown()
    if (on <= 0f) return@drawBehind
    val square = ChatShape.squareIn(item, size.width, size.height)
    val dim = Color.Black.copy(alpha = 0.55f * on)
    fun shade(left: Float, top: Float, right: Float, bottom: Float) {
        if (right > left && bottom > top) drawRect(dim, androidx.compose.ui.geometry.Offset(left, top), androidx.compose.ui.geometry.Size(right - left, bottom - top))
    }
    shade(0f, 0f, size.width, square.top)
    shade(0f, square.top + square.side, size.width, size.height)
    shade(0f, square.top, square.left, square.top + square.side)
    shade(square.left + square.side, square.top, size.width, square.top + square.side)
    val line = 1.dp.toPx()
    drawRect(
        Color.White.copy(alpha = 0.9f * on),
        androidx.compose.ui.geometry.Offset(square.left + line / 2, square.top + line / 2), androidx.compose.ui.geometry.Size(square.side - line, square.side - line),
        style = Stroke(line, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
    )
}

/** Pictures sent before their caption (2026-11-28, hen: "first send the pictures, then write the text", one button). */
class MediaCaption(
    val messageId: String,
    /** The caption as it stands (Live typing shows it under the pictures on their phones). */
    val live: (text: String, selStart: Int, selEnd: Int) -> Unit,
    /** Sends the caption (empty: none); this is what notifies them. */
    val commit: (caption: String) -> Unit,
    /** Takes the pictures back: deleted for everyone, from the server too, and no notification. */
    val abort: () -> Unit,
)

/**
 * The caption box after the pictures went (one Send, hen 2026-11-28): the bottom half bubble of my pictures, outlined in
 * the writing colour, a bubble wide on my side, right under them at the end of the chat. Send sends the caption and
 * notifies them; empty, it notifies them of the pictures alone. Left empty (the chat closed, or [IDLE_NOTIFY] without a
 * letter), they are notified of the pictures then.
 */
@Composable
internal fun MediaCaptionBox(caption: MediaCaption, modifier: Modifier = Modifier) {
    var text by rememberSaveable(caption.messageId, stateSaver = androidx.compose.ui.text.input.TextFieldValue.Saver) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) }
    var done by remember(caption.messageId) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val coral = LibraryColors.Writing
    fun commit(value: String) {
        if (done) return
        done = true
        caption.commit(value)
    }
    LaunchedEffect(caption.messageId) { runCatching { focus.requestFocus() } }
    LaunchedEffect(caption.messageId, text.text.isEmpty()) {
        if (text.text.isEmpty()) {
            kotlinx.coroutines.delay(IDLE_NOTIFY)
            commit("")
        }
    }
    androidx.compose.runtime.DisposableEffect(caption.messageId) { onDispose { commit("") } }
    Column(modifier.fillMaxWidth().bleed(12.dp).background(LibraryColors.Background).padding(bottom = 6.dp), horizontalAlignment = Alignment.End) {
        Row(
            Modifier.padding(horizontal = 12.dp).width(bubbleMaxWidth()).writingHalf(coral, top = false).padding(start = 4.dp, end = 6.dp, top = 2.dp, bottom = 6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable {
                    done = true
                    caption.abort()
                },
                contentAlignment = Alignment.Center,
            ) {
                Icon(LibraryIcons.Trash, stringResource(R.string.media_draft_drop), tint = LibraryColors.Muted, modifier = Modifier.size(20.dp))
            }
            Box(Modifier.weight(1f).padding(vertical = 10.dp)) {
                if (text.text.isEmpty()) Text(stringResource(R.string.media_caption_hint), color = LibraryColors.Muted, style = LibraryType.Message)
                BasicTextField(
                    text,
                    { value ->
                        text = value
                        caption.live(value.text, value.selection.start, value.selection.end)
                    },
                    Modifier.fillMaxWidth().focusRequester(focus),
                    textStyle = LibraryType.Message.copy(color = LibraryColors.OnBackground),
                    cursorBrush = SolidColor(LibraryColors.OnBackground),
                    maxLines = 6,
                )
            }
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(coral).clickable { commit(text.text) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(LibraryIcons.ArrowUp, stringResource(R.string.media_draft_send), tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/**
 * The highest the draft may reach, in window pixels: the chat header's bottom edge (0: not known, the screen's guess
 * alone holds the pictures).
 */
internal val LocalDraftCeiling = androidx.compose.runtime.compositionLocalOf { 0f }

/** The pictures' least height, and the room kept between the box and the header (dp). */
private const val MIN_PICTURES = 120f
private const val GAP_UNDER_HEADER = 8f

/** The draft's height besides its pictures: the header, the top half and the caption box under them (dp). */
private const val ROOM_AROUND = 190f

/** A picture's buttons (dp), and their row with its padding. */
private const val BUTTON = 36
private const val BUTTONS_HIGH = BUTTON + 16

/** How long an empty caption box waits before telling them of the pictures alone. */
private const val IDLE_NOTIFY = 120_000L

/** The writing outline's two sides only: a strip of the draft's bubble between two pictures. */
private fun Modifier.writingSides(color: Color): Modifier = drawBehind {
    val w = 1.5.dp.toPx()
    drawLine(color, androidx.compose.ui.geometry.Offset(w / 2, 0f), androidx.compose.ui.geometry.Offset(w / 2, size.height), w)
    drawLine(color, androidx.compose.ui.geometry.Offset(size.width - w / 2, 0f), androidx.compose.ui.geometry.Offset(size.width - w / 2, size.height), w)
}

/** A half bubble's outline in [color], open on the side the pictures touch (the writing look of myHalfBubble). */
internal fun Modifier.writingHalf(color: Color, top: Boolean, radius: Dp = 16.dp): Modifier = drawWithCache {
    val w = 1.5.dp.toPx()
    val r = radius.toPx()
    val h = size.height
    val x0 = w / 2f
    val x1 = size.width - w / 2f
    val y = if (top) w / 2f else h - w / 2f
    val corner = if (top) r else h - r
    val line = Path().apply {
        moveTo(x0, if (top) h else 0f)
        lineTo(x0, corner)
        quadraticBezierTo(x0, y, r, y)
        lineTo(x1 - r, y)
        quadraticBezierTo(x1, y, x1, corner)
        lineTo(x1, if (top) h else 0f)
    }
    onDrawBehind { drawPath(line, color, style = Stroke(w)) }
}

/** Pictures and videos shared to a chat, being got ready for their draft: what was shared, and which are ready. */
data class MediaPreparing(val sources: List<String>, val ready: Set<Int> = emptySet())

/**
 * The draft as soon as something is shared here, before its previews are made (2026-12-11, hen: "it need to be seen
 * immediately and the encoding process of images will be shown"): the writing bubble with each picture or video in it
 * at once (the phone's own thumbnail of it), each dimmed under a turning ring until it is ready, and "Getting them
 * ready · 7 of 20" where the caption goes. Once all are ready the real draft ([MediaDraftBox]) takes its place.
 */
@Composable
internal fun MediaPreparingBox(preparing: MediaPreparing, modifier: Modifier = Modifier) {
    val coral = LibraryColors.Writing
    val width = bubbleMaxWidth()
    val screen = LocalConfiguration.current.screenHeightDp
    Column(
        modifier.fillMaxWidth().bleed(12.dp).background(LibraryColors.Background).padding(vertical = 6.dp).testTag("media-preparing"),
        horizontalAlignment = Alignment.End,
    ) {
        Box(Modifier.padding(horizontal = 12.dp).width(width).height(10.dp).writingHalf(coral, top = true))
        Column(Modifier.fillMaxWidth().heightIn(max = (screen - ROOM_AROUND).coerceAtLeast(MIN_PICTURES).dp).verticalScroll(rememberScrollState())) {
            preparing.sources.forEachIndexed { index, source ->
                if (index > 0) androidx.compose.foundation.layout.Spacer(Modifier.height(2.dp))
                PreparingTile(source, ready = index in preparing.ready)
            }
        }
        Row(
            Modifier.padding(horizontal = 12.dp).width(width).writingHalf(coral, top = false).padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.CircularProgressIndicator(
                { preparing.ready.size.toFloat() / preparing.sources.size.coerceAtLeast(1) },
                Modifier.size(18.dp), color = coral, strokeWidth = 2.dp, trackColor = LibraryColors.Muted.copy(alpha = 0.25f),
            )
            androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.media_preparing, preparing.ready.size, preparing.sources.size), color = LibraryColors.Muted, style = LibraryType.Message)
        }
    }
}

/** One shared item while it is got ready: the phone's thumbnail of it, dimmed under a ring until [ready]. */
@Composable
private fun PreparingTile(source: String, ready: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val thumb by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, source) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                context.contentResolver.loadThumbnail(android.net.Uri.parse(source), android.util.Size(1080, 1080), null).asImageBitmap()
            }.getOrNull()
        }
    }
    val ratio = thumb?.let { it.width.toFloat() / it.height.coerceAtLeast(1) }?.coerceIn(0.5f, 2.5f) ?: (4f / 3f)
    Box(Modifier.fillMaxWidth().aspectRatio(ratio).background(LibraryColors.Muted.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
        thumb?.let {
            androidx.compose.foundation.Image(it, null, Modifier.matchParentSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        }
        if (!ready) {
            Box(Modifier.matchParentSize().background(Color(0x66000000)))
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(32.dp), color = Color.White, strokeWidth = 3.dp)
        }
    }
}
