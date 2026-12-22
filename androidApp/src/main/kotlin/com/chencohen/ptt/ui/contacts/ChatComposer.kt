package com.chencohen.ptt.ui.contacts

import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import com.chencohen.ptt.messaging.shownAt
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.layout.layout
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import com.chencohen.ptt.talk.live.PushRing
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryShapes
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.talk.clipLength
import com.chencohen.ptt.ui.talk.pushGesture
import com.chencohen.ptt.ui.talk.holdToTalk
import com.chencohen.ptt.ui.talk.rememberMicrophone
import com.chencohen.ptt.ui.talk.rememberVoiceLevel
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/*
 * Writing inside the chat (2026-11-23, hen, from the approved mockup "chat-typing-in-chat"): no line at the bottom; the
 * last thing in the chat is an empty dashed bubble on this phone's side, "Write a message…". A tap makes it the draft:
 * an outlined bubble (coral outline, faint fill, "Writing…") edited in place, with a round Send inside it. Send fills
 * it in place into the sent message, and a new empty bubble comes under it, the keyboard staying up. Under the chat a
 * row of round buttons, icons only: Video call, Push-to-talk (big, hold to talk), Voice call, Voice message; with the
 * keyboard up, one compact row of small ones above it.
 */

/** The empty bubble, or the draft being written, at the end of the chat. */
@Composable
internal fun ComposeBubble(
    text: String,
    editing: Boolean,
    focus: FocusRequester,
    startEditing: () -> Unit,
    change: (String) -> Unit,
    send: () -> Unit,
    modifier: Modifier = Modifier,
    /** On the bubble being written (its place on the screen, for Send's flight). */
    bubbleModifier: Modifier = Modifier,
    /** Its field took the focus. */
    focused: () -> Unit = {},
    /** The text and where the caret is in it, at every change, the caret moving too (live typing shows it). */
    caret: (String, androidx.compose.ui.text.TextRange) -> Unit = { _, _ -> },
    /** Its resting words, in place of "Write a message…". */
    hint: String? = null,
    /** A tap opens the chat (the Talk tab): the field takes no focus here. */
    opens: Boolean = false,
    /** How much of its shadow it has, 0 to 1: none inside a thread (2026-12-02, hen: "when textbox inside thread remove the shadow"). */
    lift: Float = 1f,
    /** How far it is the bubble being written in, 0 (resting) to 1, given from outside: the travelling box's, by its move's progress. Null: its own 250 ms turn. */
    openBy: Float? = null,
    /** Drawn right beside the bubble on its start side (+, the chat's writing line), moving with it as it grows. */
    beside: (@Composable () -> Unit)? = null,
    /**
     * My push's words while I hold Push (2026-12-10, hen picked B, "just like typing"): shown in the box in place of
     * what I typed, with the teal mic where the caret is, as the other side sees them; null: not pushing with words.
     */
    said: String? = null,
    /**
     * Up in the chat as my draft's bubble (MyDraft, 2026-12-21, hen: "the textbox should be placed in chat only when
     * typing a message"): this box keeps its field, its focus and the keyboard, unseen and its resting size, so nothing
     * beside it moves; the bubble in the chat shows what it holds and where its caret is.
     */
    lifted: Boolean = false,
    /** A caret place asked for (a tap on the bubble in the chat), and that it was taken. */
    caretAsk: Int? = null,
    caretDone: () -> Unit = {},
    /** Its field took or lost the focus. */
    focusChanged: (Boolean) -> Unit = {},
    /**
     * Going up or coming back at once, not in its 150 ms fade: its drawing travels instead (the draft's travel between
     * the row and the chat, 2026-12-21, hen: "it should transition from the textbox to the live typing bubble"); the fade
     * is for coming back after a Send.
     */
    snapAway: Boolean = false,
    /**
     * How much its frame is the pill (2026-12-21, hen: "i want to redesign the textbox and plus and menu buttons"): 1,
     * rounded ends; 0, the box's 16 dp corners, as in a thread and in the floating chat. Between them while the box
     * travels into a thread and back. Only its shape: its colours are the box's in both (hen the same day, after a solid
     * pill with no outline: "i want the textbox to look like a bubble as before", "the colors").
     */
    pill: Float = 0f,
    /** Room kept before its words, where the wide pill has its + (the travelling box, which has none). */
    lead: Dp = 0.dp,
    /** The wide pill, the chat's whole writing line: [plus] inside it at its start, the [camera] at its end until there are words to send. */
    plus: (@Composable () -> Unit)? = null,
    camera: (() -> Unit)? = null,
    /** How far the words just sent have left the wide pill (MessageBar.flown): while it is empty under them, its caret and its hint wait. */
    flown: () -> Float = { 1f },
    /** Given its line break at the caret, for a new-line button elsewhere (beside my draft's bubble in the chat). */
    lineBreaker: ((() -> Unit) -> Unit)? = null,
) {
    // The field's own value, composition included, kept as the keyboard gives it (2026-11-24, hen: suggestions and
    // autocorrect didn't take when it was rebuilt from the text each time): set from outside only when the text
    // itself changed there (emptied after Send).
    var field by remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(text, androidx.compose.ui.text.TextRange(text.length))) }
    if (field.text != text) field = androidx.compose.ui.text.input.TextFieldValue(text, androidx.compose.ui.text.TextRange(text.length))
    LaunchedEffect(caretAsk) {
        val at = caretAsk ?: return@LaunchedEffect
        field = field.copy(selection = androidx.compose.ui.text.TextRange(at.coerceIn(0, field.text.length)))
        caret(field.text, field.selection)
        caretDone()
    }
    // A line break at the caret, over what is selected (MessageBar.newLine), the focus and the keyboard kept: the new-line
    // button and a hardware Shift+Enter. None in a blank box, nor past the most a message holds.
    val breakLine: () -> Unit = {
        val next = com.chencohen.ptt.messaging.MessageBar.newLine(field.text, field.selection.start, field.selection.end)
        if (field.text.isNotBlank() && next.text.length <= 4_000) {
            field = androidx.compose.ui.text.input.TextFieldValue(next.text, androidx.compose.ui.text.TextRange(next.caret))
            change(next.text)
            caret(next.text, field.selection)
            runCatching { focus.requestFocus() }
        }
    }
    lineBreaker?.let { told -> androidx.compose.runtime.SideEffect { told(breakLine) } }
    // Lifted into the chat, it fades out of the row (and back as it is emptied: Sent, or deleted to nothing), 150 ms.
    val away by androidx.compose.animation.core.animateFloatAsState(if (lifted) 1f else 0f, if (snapAway) androidx.compose.animation.core.snap() else tween(150), label = "lifted")
    var restHeight by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // Coral, or the chat's own colour for my messages (ChatColors).
    val coral = LibraryColors.Writing
    // One element, resting ("Write a message…", dashed) or writing (coral outline), morphing both ways in 250 ms on the
    // keyboard's easing (2026-11-24, hen); with text in it, it stays writing. Same size in both (no jump), anchored on
    // my side, no label.
    val openOwn by androidx.compose.animation.core.animateFloatAsState(
        if (editing || text.isNotEmpty() || said != null) 1f else 0f,
        tween(250, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "writing",
    )
    val open = openBy ?: openOwn
    val style = LibraryType.Message.copy(color = LibraryColors.OnBackground)
    val label = stringResource(R.string.chat_send)
    @Suppress("NAME_SHADOWING") val hint = hint ?: stringResource(R.string.chat_write_hint)
    // From 38.2% of the row (1 − 0.618, the golden ratio) growing with the text, at once, up to 85%, then wrapping;
    // past 6 lines it scrolls inside with the caret in view.
    // Never narrower than its resting words (2026-11-24: "Write a message…" was cut to "Write a" in English).
    val width = maxOf(draftWidth(if (lifted) "" else said ?: text, style, chrome = 14.dp + 8.dp + 8.dp + 36.dp), draftWidth(hint, style, chrome = 14.dp + 8.dp + 8.dp + 36.dp))
    // Resting, a muted dashed outline; with a chat colour for my messages, dashed in that colour (2026-11-27, hen).
    val dash = LocalDraftBorder.current?.copy(alpha = 0.6f) ?: if (coral == com.chencohen.ptt.ui.style.Pink) LibraryColors.Muted.copy(alpha = 0.6f) else coral.copy(alpha = 0.85f)
    val line = LocalDraftBorder.current ?: coral
    // The floating chat's: faint and dashed always, writing or not (2026-11-29, hen: "the text border should be more
    // faint and dashed").
    val dashedOnly = LocalDraftBorder.current != null
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val wide = plus != null
    val tall = remember { intArrayOf(0) }
    val corner = androidx.compose.ui.unit.lerp(16.dp, WRITE_PILL_CORNER, pill)
    val frame = if (pill > 0f) androidx.compose.foundation.shape.RoundedCornerShape(corner) else LibraryShapes.Card
    // The wide pill's end: the camera, turning into the new-line button with words (MessageBar).
    val end = com.chencohen.ptt.messaging.MessageBar.end(text, camera != null, saying = said != null)
    val lineTurn by androidx.compose.animation.core.animateFloatAsState(if (end == com.chencohen.ptt.messaging.MessageBar.End.NEW_LINE) 1f else 0f, tween(180), label = "camera to new line")
    Box(modifier.fillMaxWidth(), contentAlignment = MySide) {
        Row(verticalAlignment = Alignment.CenterVertically) {
        beside?.invoke()
        Row(
            bubbleModifier.then(if (wide || LocalDraftFills.current) Modifier.fillMaxWidth() else Modifier.width(width))
                .then(
                    if (lifted && restHeight > 0) Modifier.height(with(androidx.compose.ui.platform.LocalDensity.current) { restHeight.toDp() })
                    else Modifier.layoutSize { if (!lifted) restHeight = it },
                )
                // Emptied by Send, the wide pill is as tall as its words left it and comes down to one line as they leave
                // (it came down at once, the words hanging out over its top).
                .then(
                    if (wide) Modifier.layout { measurable, constraints ->
                        val held = if (text.isEmpty()) androidx.compose.ui.util.lerp(tall[0], 0, flown()) else 0
                        val placeable = measurable.measure(constraints.copy(minHeight = maxOf(constraints.minHeight, minOf(held, constraints.maxHeight))))
                        if (text.isNotEmpty()) tall[0] = placeable.height
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    } else Modifier,
                )
                .graphicsLayer { alpha = 1f - away }
                .testTag(if (lifted) "chat-box-lifted" else "chat-box")
                .shadow((6.dp + 2.dp * open) * lift, frame)
                // Solid (2026-11-26, hen): a message passing behind it doesn't show through.
                .background(LibraryColors.Background, frame)
                .drawBehind {
                    if (open < 1f || dashedOnly) {
                        drawRoundRect(
                            dash.copy(alpha = if (dashedOnly) 0.35f else dash.alpha * (1f - open)),
                            cornerRadius = CornerRadius(corner.toPx()),
                            style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
                        )
                    }
                }
                .border(1.5.dp, line.copy(alpha = if (dashedOnly) 0f else open), frame)
                .background(line.copy(alpha = 0.08f * open), frame)
                // Resting, a tap anywhere on it starts writing, not only on its words (2026-11-24, hen).
                .then(
                    if (!editing || opens) Modifier.clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null, role = Role.Button, onClickLabel = hint,
                    ) { startEditing() } else Modifier,
                )
                .then(if (wide) Modifier else Modifier.padding(start = 14.dp + lead, end = 8.dp, top = 8.dp, bottom = 8.dp)),
            // As the wide pill grows upward by lines, its + and new line stay at its bottom.
            verticalAlignment = if (wide) Alignment.Bottom else Alignment.CenterVertically,
        ) {
            plus?.invoke()
            // The wide pill's words: 48 dp with one line, centred between its icons.
            val words = if (wide) Modifier.weight(1f).align(Alignment.CenterVertically).padding(vertical = 10.dp) else Modifier.weight(1f)
            if (said != null) {
                // What I say, read only, the mic breathing at its end; what I typed comes back on release.
                var saidLayout by remember { androidx.compose.runtime.mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
                Text(
                    said, style = style, maxLines = 6, onTextLayout = { saidLayout = it },
                    modifier = words.testTag("chat-input-said").voiceCaret(saidLayout, said.length),
                )
            } else BasicTextField(
                value = field,
                onValueChange = { v ->
                    val before = field
                    val next = if (v.text.length > 4_000) v.copy(text = v.text.take(4_000)) else v
                    field = next
                    if (next.text != before.text) change(next.text)
                    if (next.text != before.text || next.selection != before.selection) caret(next.text, next.selection)
                },
                textStyle = style,
                // The caret fades in with the morph.
                cursorBrush = SolidColor(coral.copy(alpha = open)),
                maxLines = 6,
                enabled = !opens,
                // Enter sends: in the floating chat (2026-12-20, hen: "i want on floating chat, that enter on the keyboard
                // will send the message") and in the app's own chat (2026-12-22, hen: "i want that the keyboard enter key
                // will send the message"): the keyboard's Send key, and a hardware Enter; a blank box sends nothing.
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { if (text.isNotBlank()) send() }),
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        // The resting words fade and slide a little as the caret comes.
                        if (text.isEmpty() && open < 1f) {
                            Text(
                                hint, color = LibraryColors.Muted, style = LibraryType.Body, maxLines = 1,
                                // One line, cut with "…" where the row leaves it little room (the floating chat's half).
                                softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                modifier = Modifier.graphicsLayer {
                                    alpha = 1f - open
                                    translationX = 12.dp.toPx() * open * (if (rtl) -1f else 1f)
                                },
                            )
                        }
                        field()
                    }
                },
                modifier = words.then(if (wide) Modifier.graphicsLayer { alpha = if (text.isEmpty()) flown() else 1f } else Modifier).focusRequester(focus)
                    .onPreviewKeyEvent { e ->
                        val enter = e.key == androidx.compose.ui.input.key.Key.Enter || e.key == androidx.compose.ui.input.key.Key.NumPadEnter
                        if (enter && e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) {
                            // Shift+Enter breaks the line.
                            if (e.isShiftPressed) breakLine() else if (text.isNotBlank()) send()
                        }
                        enter
                    }
                    .testTag("chat-input")
                    .semantics { contentDescription = hint }
                    .onFocusChanged {
                        focusChanged(it.isFocused)
                        if (it.isFocused) {
                            focused()
                            if (!editing) startEditing()
                        }
                    },
            )
            Spacer(Modifier.width(if (wide) 4.dp else 8.dp))
            // Quiet or urgent (2026-12-01, hen): a teal outline and a crossed bell; red with a white bell. Whisper is the
            // voice's only (2026-12-16, hen): Send stays as at Normal.
            val tone = com.chencohen.ptt.messaging.ChatTones.forText(LocalChatOptions.current?.view?.tone ?: com.chencohen.ptt.messaging.Tone.NORMAL)
            val urgentSend = tone == com.chencohen.ptt.messaging.Tone.URGENT
            Box(if (wide) Modifier.size(48.dp) else Modifier, contentAlignment = Alignment.Center) {
            if (wide && camera != null && end != com.chencohen.ptt.messaging.MessageBar.End.NEW_LINE) {
                val cameraLabel = stringResource(R.string.chat_attach_camera)
                Box(
                    Modifier.size(48.dp).graphicsLayer { alpha = if (end == com.chencohen.ptt.messaging.MessageBar.End.CAMERA) 1f - lineTurn else 0f }
                        .clip(CircleShape)
                        .testTag("chat-camera")
                        .clickable(enabled = end == com.chencohen.ptt.messaging.MessageBar.End.CAMERA, role = Role.Button, onClickLabel = cameraLabel, onClick = camera),
                    contentAlignment = Alignment.Center,
                ) { Icon(LibraryIcons.Camera, cameraLabel, tint = LibraryColors.OnBackground, modifier = Modifier.size(22.dp)) }
            }
            if (dashedOnly) Box(
                Modifier.size(36.dp).graphicsLayer {
                    alpha = open
                    scaleX = 0.7f + 0.3f * open
                    scaleY = 0.7f + 0.3f * open
                }
                    .background(if (urgentSend) LibraryColors.Error.copy(alpha = if (text.isNotBlank()) 1f else 0.4f) else if (text.isNotBlank()) coral else coral.copy(alpha = 0.3f), CircleShape)
                    .then(if (tone == com.chencohen.ptt.messaging.Tone.QUIET) Modifier.border(2.dp, LibraryColors.Accent, CircleShape) else Modifier)
                    .testTag("chat-send")
                    .semantics { if (tone != com.chencohen.ptt.messaging.Tone.NORMAL) stateDescription = if (urgentSend) "urgent" else "quiet" }
                    .clickable(enabled = text.isNotBlank() && open > 0.5f, role = Role.Button, onClickLabel = label, onClick = send),
                contentAlignment = Alignment.Center,
            ) {
                Icon(LibraryIcons.ArrowUp, label, tint = Color.White, modifier = Modifier.size(18.dp))
                ToneBadge(tone, Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp), size = 16.dp)
            }
            // Where Send was, a new line (2026-12-22, hen: "the keyboard enter key will send the message and to replace the
            // send button with break line button"). The wide pill's comes with words, in the camera's place; its tone shows
            // on the options button beside it. The other boxes (a reply's, which has no options button by it) keep the
            // tone's badge on this button's corner.
            else if (!wide || lineTurn > 0f) {
                val shown = if (wide) lineTurn else open
                NewLineButton(
                    if (wide) 48.dp else 36.dp, 22.dp, tone = if (wide) com.chencohen.ptt.messaging.Tone.NORMAL else tone,
                    enabled = text.isNotBlank() && shown > 0.5f,
                    modifier = Modifier.graphicsLayer { alpha = shown * (if (wide || text.isNotBlank()) 1f else 0.4f) }.testTag("chat-newline"),
                    onClick = breakLine,
                )
            }
            }
        }
        }
    }
}

/** The writing box's corners: the writing bubble's own, as before (2026-12-21, hen: "the colors and shape of the current textbox should look like a bubble"); it was 26 dp, rounded ends, for a few hours. */
internal val WRITE_PILL_CORNER = 16.dp

/**
 * ↵, a line break at the caret, where Send was (2026-12-22, hen: Enter sends): a plain icon as the camera's, no filled
 * circle, since it isn't the main action. [size] is its room in the layout (the touch area is never under 48 dp, Compose's
 * own reach round a smaller one); [tone], a badge on its corner where nothing else shows the chat's tone.
 */
@Composable
internal fun NewLineButton(size: Dp, icon: Dp, modifier: Modifier = Modifier, tone: Int = com.chencohen.ptt.messaging.Tone.NORMAL, enabled: Boolean = true, onClick: () -> Unit) {
    val label = stringResource(R.string.chat_new_line)
    Box(
        modifier.size(size)
            .semantics { if (tone != com.chencohen.ptt.messaging.Tone.NORMAL) stateDescription = if (tone == com.chencohen.ptt.messaging.Tone.URGENT) "urgent" else "quiet" }
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(LibraryIcons.NewLine, label, tint = LibraryColors.OnBackground, modifier = Modifier.size(icon))
        // Inside its corner (the round clip would cut one hanging out of it).
        ToneBadge(tone, Modifier.align(Alignment.TopEnd), size = 14.dp)
    }
}

/** How much further in the wide pill's words start than the outlined box's (its + is 48 dp, the box's side 14 dp). */
internal val WRITE_PILL_LEAD = 34.dp

/** Told its height as laid out. */
private fun Modifier.layoutSize(height: (Int) -> Unit): Modifier = this.onSizeChanged { height(it.height) }

/** The writing bubble's outline instead of the chat's colour for mine (the floating chat's grey, 2026-11-29, hen). */
internal val LocalDraftBorder = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.ui.graphics.Color?> { null }

/** The writing bubble fills its row (the floating chat's one line, beside Push), not 38.2% to 85% of it. */
internal val LocalDraftFills = androidx.compose.runtime.staticCompositionLocalOf { false }

/** The writing bubble's least and most width, of the row (2026-11-24, hen). */
internal const val DRAFT_MIN = 0.382f
internal const val DRAFT_MAX = 0.85f

/** The row the chat's bubbles sit in: the screen less its 12 dp sides. */
@Composable
internal fun chatRowWidth(): Dp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp - 24.dp

/** A writing box's width for [text]: its longest line and [chrome], from 38.2% to 85% of the row. */
@Composable
internal fun draftWidth(text: String, style: androidx.compose.ui.text.TextStyle, chrome: Dp): Dp {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val row = chatRowWidth()
    val textWidth = remember(text, style) { with(density) { measurer.measure(text.ifEmpty { " " }, style).size.width.toDp() } }
    return (textWidth + chrome + 4.dp).coerceIn(row * DRAFT_MIN, row * DRAFT_MAX)
}

/** A message just sent from the draft bubble: it fills in place, outline to this phone's bubble colour (250 ms). */
@Composable
internal fun SentMorphBubble(message: TextMessage) {
    val settled = remember(message.id) { Animatable(0f) }
    LaunchedEffect(message.id) { settled.animateTo(1f, tween(MORPH_MS)) }
    val s = settled.value
    val coral = LibraryColors.Writing
    val fill = androidx.compose.ui.graphics.lerp(coral.copy(alpha = 0.08f), LibraryColors.Mine, s)
    val ink = androidx.compose.ui.graphics.lerp(LibraryColors.OnBackground, LibraryColors.OnMine, s)
    Box(Modifier.fillMaxWidth(), contentAlignment = MySide) {
        Column(
            Modifier.widthIn(max = bubbleMaxWidth())
                .animateContentSize(tween(MORPH_MS))
                .border(1.5.dp, coral.copy(alpha = 1f - s), LibraryShapes.Card)
                .background(fill, LibraryShapes.Card)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            if (s < 1f) Text(stringResource(R.string.chat_my_draft), color = coral.copy(alpha = 1f - s), style = LibraryType.Small, modifier = Modifier.padding(bottom = 2.dp))
            Text(message.body, color = ink, style = LibraryType.Message)
            Text(
                DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(message.shownAt)),
                color = LibraryColors.OnMineMuted.copy(alpha = 0.6f * s), style = LibraryType.Tiny,
                modifier = Modifier.align(Alignment.End).padding(top = 2.dp),
            )
        }
    }
}

/** A voice message being recorded: red dot, time, the voice's level, and ✕ to throw it away. */
@Composable
internal fun RecordingStrip(discard: () -> Unit) {
    // A running clock (the one clock, Elapsed.since): it was a length, rounded, in a loop of its own.
    val since = remember { System.currentTimeMillis() }
    val level by rememberVoiceLevel(true)
    val bars = remember { FloatArray(24) }
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            System.arraycopy(bars, 1, bars, 0, bars.size - 1)
            bars[bars.size - 1] = level
            tick++
            delay(80)
        }
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Row(
            Modifier.background(LibraryColors.Raised, LibraryShapes.Card).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.size(10.dp).background(LibraryColors.Error, CircleShape))
            Text(com.chencohen.ptt.ui.talk.ticking(since), color = LibraryColors.OnBackground, style = LibraryType.Caption)
            Row(Modifier.height(28.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                @Suppress("UNUSED_EXPRESSION") tick
                bars.forEach { b -> Box(Modifier.width(3.dp).height((4 + 24 * b.coerceIn(0f, 1f)).dp).background(com.chencohen.ptt.ui.style.Pink, CircleShape)) }
            }
            val label = stringResource(R.string.voice_discard)
            Box(
                Modifier.size(36.dp).clickable(role = Role.Button, onClickLabel = label, onClick = discard),
                contentAlignment = Alignment.Center,
            ) { Icon(LibraryIcons.Close, label, tint = LibraryColors.Muted) }
        }
    }
}

/** How a push goes on after the finger lifts on the side target: not at all, hands-free voice, or hands-free urgent voice. */
internal enum class PushLock { NONE, VOICE, URGENT }

/**
 * The buttons under the chat, icons only (hen: "no text labels"): Voice message (a tap starts recording; while it
 * records it is Send) and Push-to-talk (hold). No call buttons here (2026-11-25, hen: "in chat screen, remove the
 * video and voice call buttons"). [compact] with the keyboard up: small, in one row.
 */
@Composable
internal fun ChatButtons(
    compact: Boolean,
    talking: Boolean,
    recording: Boolean,
    actions: ConversationActions,
    /** This chat's push is video (the camera goes too). */
    video: Boolean = false,
    /**
     * Locked hands-free (2026-11-24, hen): the button is Stop sending, grey with a crossed microphone (2026-11-30, hen:
     * "the mute icon should be in the chat screen also, not a stop button"; the shared BarButtons rule).
     */
    handsFree: Boolean = false,
    /** Slid up to the lock while held: hands-free video (2026-11-24, hen). */
    lock: () -> Unit = {},
    /** The finger started sliding up (the camera warms) or came back down / let go. */
    sliding: (Boolean) -> Unit = {},
    /** The finger went down on Push ([true]) or lifted. */
    pressed: (Boolean) -> Unit = {},
    stopLive: () -> Unit = {},
    /**
     * What a slide on Mute (Stop sending, in Push's place) does now (the shared MuteGesture.offerFor; 2026-12-01,
     * hen): the camera on (voice) or off (video); null: only the tap. [switchCamera] takes it; [sliding] warms the
     * camera on the way to it.
     */
    muteTarget: com.chencohen.ptt.talk.live.MuteGesture.Target? = null,
    switchCamera: (on: Boolean) -> Unit = {},
    /** Pressed and let go (on the side target: the push goes on hands-free, see [PushLock]), in place of starting and ending a burst directly. */
    press: (() -> Unit)? = null,
    release: ((lock: PushLock) -> Unit)? = null,
    /** My camera, small, on the button's corner. */
    thumb: Boolean = true,
    /** Who Push goes to, said beside it while nothing is waiting (the Talk tab's list). */
    pushTo: String? = null,
    /** My push now is urgent (the red bell; 2026-11-25, hen): the button red with a bell. */
    urgent: Boolean = false,
    /**
     * Someone in the chat can't hear a push now (their presence, or what they told of this one): the side target is
     * then the red Urgent bell instead of the hands-free microphone (2026-11-26, hen: "the urgent indicator should be
     * only if the user didn't hear").
     */
    cantHear: Boolean = false,
    /**
     * The floating chat (2026-11-29, hen: "the textbox should be floating from the bottom with dismiss button"): ×
     * at the right end of the row, sending it away; a space as wide at the left end keeps Push in the middle.
     */
    close: (() -> Unit)? = null,
    /**
     * Beside the writing bubble, on its line (the floating chat, 2026-11-29, hen: "it all need be in one line"): only
     * Push and ×, as narrow as they are; the side target still comes out left of Push, over the bubble, while held.
     */
    oneLine: Boolean = false,
    /**
     * The chats live to me (HangUps): the one Hang up right of Push while there is any, with their number and a menu
     * when there are several (2026-12-01, hen).
     */
    hangUps: List<com.chencohen.ptt.HangUpLook> = emptyList(),
    hangUp: (chat: String) -> Unit = {},
    /** This chat is silenced: Push is grey with a crossed microphone, and a tap on it only turns the silence off. */
    silenced: Boolean = false,
    /** Silence left of Push, always there (2026-12-01, hen); on or off. Null: none. */
    silence: ((on: Boolean) -> Unit)? = null,
    /** A finger came down on the Hang up's menu, which is a window of its own over this row's. */
    ownTouch: () -> Unit = {},
    /**
     * Push before it is pressed (the shared PushRing; 2026-11-30, hen): a grey dashed ring until I'm in this chat's room,
     * the red growing over it once I am; grey with a bell while someone can't hear.
     */
    ring: com.chencohen.ptt.talk.live.PushRing = com.chencohen.ptt.talk.live.PushRing.IN_ROOM,
    /**
     * Push with two halves (the shared PushHalves; 2026-12-21, hen): the camera (hands-free video) left of Push and the
     * lock (hands-free voice) right of it, in the chat's screen and the floating chat. No targets above Push then.
     */
    half: Boolean = false,
    /**
     * One bar (2026-12-21, hen: "make all controls at the same bar, preferably the push button is centered"): the row
     * is the whole width, Push in its very middle, the side of my bubbles left empty for the writing pill (laid over it
     * by the writing line, DraftLine), Silence and the Hang up on the other side beside Push. Without [oneLine] it sits
     * over the navigation bar as the Push row does.
     */
    bar: Boolean = false,
    /** Push's place (its capsule with the halves), for the writing line to centre the pill on it. */
    pushAt: ((androidx.compose.ui.layout.LayoutCoordinates) -> Unit)? = null,
    /** The chat's Show talk button is off: Push's place is kept, empty, so nothing else moves. */
    pushHidden: Boolean = false,
) {
    val microphone = rememberMicrophone(actions.micDenied)
    // Push's one size everywhere (PushRing.SIZE_DP, 60 dp: the Mute button's, which stands in its place while I send
    // hands-free; 2026-11-30, hen on the S25: "the push button should be the size as the mute button, across all
    // app"). The buttons beside it (+, End call) are 48 dp.
    val small by animateDpAsState(if (compact) 40.dp else 48.dp, label = "small buttons")
    // A scale for a screen that wants Push smaller (LocalPushScale); the floating chat had 0.8 until 2026-12-19 ("C, no bar").
    val pushScale = LocalPushScale.current
    val big = PushRing.SIZE_DP.dp * pushScale
    // The language's own direction, for words in the row (the row itself is laid out left to right).
    val reading = androidx.compose.ui.platform.LocalLayoutDirection.current
    // Laid out on the screen itself, the same in Hebrew and English: the big button in the middle of the screen and
    // voice message just left of it (2026-11-25, hen: "make the push button in center and the voice message button on
    // its left").
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        Row(
            // Right above the navigation bar or Android's bottom gesture area, whichever is taller (2026-11-30, hen:
            // "make sure the button is above the system navigation", then "make the button right above the gesture
            // area, i think its too far"; on the S25 the gesture area is 90 px, its navigation bar 42 px, and a touch
            // on Push's lower part went to the home swipe). The floating bar's rule: FloatDock.bottomInset, and
            // BOTTOM_GAP_DP above it, nothing else under Push.
            (if (bar) Modifier.fillMaxWidth().padding(start = BAR_EDGE, end = BAR_EDGE, top = BAR_PAD, bottom = if (oneLine) BAR_PAD else com.chencohen.ptt.talk.live.FloatDock.BOTTOM_GAP_DP.dp)
            else if (oneLine) Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 4.dp) else Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = com.chencohen.ptt.talk.live.FloatDock.BOTTOM_GAP_DP.dp))
                // Not on one line (the floating chat): its window reaches the screen's bottom (QuickReplyWindow's drawer
                // is drawn its own height at its top), so the navigation bar's inset came under the buttons and the
                // writing box beside them sat that half lower (2026-12-21, hen: "the bottom row is not aligned, the
                // textbox is lower").
                .then(if (oneLine) Modifier else Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.mandatorySystemGestures.only(WindowInsetsSides.Bottom)))),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Held: -1 not held, else how far up the finger is.
            var lifting by remember { androidx.compose.runtime.mutableFloatStateOf(-1f) }
            // The Mute slide's target under the finger (below, [followMute]).
            var muteHeld by remember { androidx.compose.runtime.mutableStateOf<com.chencohen.ptt.talk.live.MuteGesture.Target?>(null) }
            // While Push is held, the side target stands where Voice message is (left of Push): Voice message steps
            // aside for it, and comes back when the finger lifts.
            // Hands-free (voice or video, until Stop; 2026-11-26, hen): Voice message is hidden the same way, and comes
            // back when the push stops.
            val aside by androidx.compose.animation.core.animateFloatAsState(if (lifting >= 0f || handsFree) 1f else 0f, tween(180), label = "voice message aside")
            // Silence, right beside Push on its left. It steps aside only while a target takes its place under the
            // finger: Push's side target while it is held, Mute's camera off.
            val silenceAside by androidx.compose.animation.core.animateFloatAsState(
                if (!half && ((lifting >= 0f && !handsFree) || muteHeld == com.chencohen.ptt.talk.live.MuteGesture.Target.CAMERA_OFF)) 1f else 0f,
                tween(180), label = "silence aside",
            )
            val silenceSlot: @Composable () -> Unit = {
                if (silence != null) Box(Modifier.graphicsLayer { alpha = 1f - silenceAside; scaleX = 1f - 0.2f * silenceAside; scaleY = scaleX }) {
                    SilenceButton(small, silenced, "chat-silence") { if (silenceAside < 0.5f) silence(!silenced) }
                }
            }
            // The row's two halves either side of Push are as wide as each other, so Push is in the middle of the screen.
            val leftSide: @Composable () -> Unit = {
            if (close != null && !oneLine) Spacer(Modifier.size(small))
            // The chat's options button is not here: it is in the writing line, at its start, in every chat (2026-12-04,
            // hen: "the menu should be always on the same row"; PinnedDraft), so it stays put when Push is hidden.
            if (!oneLine) Row(Modifier.fillMaxWidth().padding(end = if (silence != null) BESIDE_PUSH else 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                val sideLine = pushTo?.takeIf { !handsFree && lifting < 0f }?.let { stringResource(R.string.talk_push_to, android.text.BidiFormatter.getInstance().unicodeWrap(it)) }
                if (sideLine != null) {
                    Text(
                        // The line in the language's direction, the name wrapped: a Latin name doesn't turn a Hebrew line around.
                        sideLine, color = LibraryColors.Muted,
                        style = LibraryType.Caption.copy(textDirection = if (reading == androidx.compose.ui.unit.LayoutDirection.Rtl) androidx.compose.ui.text.style.TextDirection.Rtl else androidx.compose.ui.text.style.TextDirection.Ltr),
                        // Beside the buttons, which are at the right whatever the language.
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Right,
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                    )
                }
                if (recording) {
                    Box(Modifier.graphicsLayer { alpha = 1f - aside; scaleX = 1f - 0.2f * aside; scaleY = 1f - 0.2f * aside }) {
                        RoundButton(LibraryIcons.ArrowUp, stringResource(R.string.voice_send), small, filled = true) { actions.finishVoice(true) }
                    }
                } else if (silence != null) {
                    // Beside the side line (whom a push goes to), which keeps a step from it.
                    silenceSlot()
                } else {
                    // No Voice message button (2026-11-27, hen: "remove the microphone button, keep only the push
                    // to transmit button"): its place is kept for the side target while Push is held, so nothing
                    // moves.
                    Spacer(Modifier.size(small))
                }
            }
            }
            // One bar: Silence and the Hang up on the side that isn't my bubbles' (the left in English, the right in
            // Hebrew), beside Push; the Hang up comes in on the outside of Silence, so nothing beside Push moves.
            val otherLeft = reading == androidx.compose.ui.unit.LayoutDirection.Ltr
            val barHang: @Composable (left: Boolean) -> Unit = { left ->
                androidx.compose.animation.AnimatedVisibility(
                    hangUps.isNotEmpty(),
                    enter = androidx.compose.animation.fadeIn(tween(HANG_UP_MS)) + androidx.compose.animation.scaleIn(tween(HANG_UP_MS), initialScale = 0.6f) +
                        androidx.compose.animation.expandHorizontally(tween(HANG_UP_MS), expandFrom = if (left) Alignment.End else Alignment.Start, clip = false),
                    exit = androidx.compose.animation.fadeOut(tween(HANG_UP_MS)) + androidx.compose.animation.scaleOut(tween(HANG_UP_MS), targetScale = 0.6f) +
                        androidx.compose.animation.shrinkHorizontally(tween(HANG_UP_MS), shrinkTowards = if (left) Alignment.End else Alignment.Start, clip = false),
                ) {
                    Box(Modifier.padding(start = if (left) 0.dp else BESIDE_PUSH, end = if (left) BESIDE_PUSH else 0.dp)) { ChatHangUp(hangUps, small, reading, hangUp, ownTouch) }
                }
            }
            if (bar) {
                if (otherLeft) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    barHang(true)
                    silenceSlot()
                    Spacer(Modifier.width(BESIDE_PUSH))
                } else Spacer(Modifier.weight(1f))
            } else if (oneLine) {
                leftSide()
                silenceSlot()
                if (silence != null) Spacer(Modifier.width(BESIDE_PUSH))
            } else Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { leftSide() }
            val talkLabel = stringResource(R.string.talk_button)
            // The gesture itself is the shared one (PushGesture, the floating bar's and iOS's too; docs/design.md, "One
            // Push gesture"): the thresholds, the side target (hands-free voice, or the urgent bell while someone
            // can't hear), the slide up to the lock (hands-free video; the camera warms as it starts) and the tap
            // rule are decided there; this draws what it says and turns its steps into the chat's events.
            val gesture = remember(half) { com.chencohen.ptt.talk.live.PushGesture(if (half) com.chencohen.ptt.talk.live.PushHalves.PUSH else com.chencohen.ptt.talk.live.PushOffer.CHAT) }
            // What the gesture says, for drawing: how near each target the finger is, on the target, urgent now.
            var toSide by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
            var toLock by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
            // pressed(true) was told: pressed(false) follows once the press is over.
            val told = remember { booleanArrayOf(false) }
            var onTarget by remember { androidx.compose.runtime.mutableStateOf(false) }
            var onLockNow by remember { androidx.compose.runtime.mutableStateOf(false) }
            // The finger's way along the row (dp) while Push or the microphone is held, for Push's circle to travel
            // with it (PushHalves.travel); 0 once it lifts, and the circle springs back.
            var slideDx by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
            var travelPx by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
            var urgentNow by remember { androidx.compose.runtime.mutableStateOf(false) }
            val cantHearNow by androidx.compose.runtime.rememberUpdatedState(cantHear)
            val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
            val context = androidx.compose.ui.platform.LocalContext.current
            val canAsk = androidx.activity.compose.LocalActivityResultRegistryOwner.current != null
            val askCamera = if (canAsk) androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {} else null
            fun cameraAllowed() = context.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED
            val onLock by androidx.compose.runtime.rememberUpdatedState(lock)
            val onSliding by androidx.compose.runtime.rememberUpdatedState(sliding)
            val onPressed by androidx.compose.runtime.rememberUpdatedState(pressed)
            val onRelease by androidx.compose.runtime.rememberUpdatedState(release)
            val onPress by androidx.compose.runtime.rememberUpdatedState(press ?: actions.startVoice)
            // Held (not hands-free) and the screen turns off or locks: let go at once (2026-11-27: a press left open
            // stayed live until the server's 60 s limit). Hands-free goes on, as it does over the lock screen.
            var heldNow by remember { androidx.compose.runtime.mutableStateOf(false) }
            fun follow(steps: List<com.chencohen.ptt.talk.live.PushGesture.Step>) {
                for (step in steps) when (step) {
                    com.chencohen.ptt.talk.live.PushGesture.Step.Down -> {
                        heldNow = true
                        told[0] = true
                        onPressed(true)
                        microphone(onPress)
                    }
                    com.chencohen.ptt.talk.live.PushGesture.Step.Target -> haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    com.chencohen.ptt.talk.live.PushGesture.Step.LockTarget -> haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    // Sliding off a target: it is drawn from the gesture's state; nothing was taken.
                    com.chencohen.ptt.talk.live.PushGesture.Step.Leave -> if (half) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                    is com.chencohen.ptt.talk.live.PushGesture.Step.Warm -> onSliding(step.on)
                    com.chencohen.ptt.talk.live.PushGesture.Step.AskCamera -> askCamera?.launch(android.Manifest.permission.CAMERA) ?: actions.micDenied()
                    is com.chencohen.ptt.talk.live.PushGesture.Step.Lock -> {
                        if (step.kind == com.chencohen.ptt.talk.live.LockKind.VIDEO) {
                            // Let go on the lock: hands-free video (2026-12-01, hen: only on release).
                            heldNow = false
                            onLock()
                        } else {
                            // Let go on the side target: the push goes on hands-free until Stop (2026-11-26, hen):
                            // voice on the microphone, urgent voice on the bell.
                            heldNow = false
                            val r = onRelease
                            if (r != null) r(if (step.kind == com.chencohen.ptt.talk.live.LockKind.URGENT) PushLock.URGENT else PushLock.VOICE)
                        }
                    }
                    is com.chencohen.ptt.talk.live.PushGesture.Step.Up -> {
                        heldNow = false
                        val r = onRelease
                        if (r != null) r(PushLock.NONE) else actions.finishVoice(true)
                    }
                    // No edge in the chat.
                    is com.chencohen.ptt.talk.live.PushGesture.Step.Swipe, is com.chencohen.ptt.talk.live.PushGesture.Step.SwipeEnd -> Unit
                }
                if (gesture.phase == com.chencohen.ptt.talk.live.PushGesture.Phase.IDLE && told[0]) {
                    told[0] = false
                    onPressed(false)
                }
                lifting = if (gesture.phase != com.chencohen.ptt.talk.live.PushGesture.Phase.IDLE) gesture.lift else -1f
                toSide = gesture.toSide
                toLock = gesture.toLock
                onTarget = gesture.onTarget
                onLockNow = gesture.onLock
                urgentNow = gesture.urgent
                if (gesture.phase == com.chencohen.ptt.talk.live.PushGesture.Phase.IDLE) slideDx = 0f
            }
            // Someone stops hearing while it is held: the target turns into the bell, and with the thumb on it, urgent.
            LaunchedEffect(cantHear) { follow(gesture.hearing(cantHear)) }
            if (heldNow && !handsFree) androidx.compose.runtime.DisposableEffect(Unit) {
                val receiver = object : android.content.BroadcastReceiver() {
                    override fun onReceive(c: android.content.Context, i: android.content.Intent) {
                        if (heldNow) follow(gesture.lost())
                    }
                }
                context.registerReceiver(receiver, android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF))
                onDispose { runCatching { context.unregisterReceiver(receiver) } }
            }
            // Mute's slide (the shared MuteGesture): the camera on or off while I send hands-free.
            val mute = remember(half) { if (half) com.chencohen.ptt.talk.live.PushHalves.mute() else com.chencohen.ptt.talk.live.MuteGesture(com.chencohen.ptt.talk.live.PushAxes.SCREEN) }
            var muteNear by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
            val muteTargetNow by androidx.compose.runtime.rememberUpdatedState(muteTarget)
            val switchNow by androidx.compose.runtime.rememberUpdatedState(switchCamera)
            val warmNow by androidx.compose.runtime.rememberUpdatedState(sliding)
            val stopNow by androidx.compose.runtime.rememberUpdatedState(stopLive)
            fun followMute(steps: List<com.chencohen.ptt.talk.live.MuteGesture.Step>) {
                for (step in steps) when (step) {
                    com.chencohen.ptt.talk.live.MuteGesture.Step.Stop -> stopNow()
                    com.chencohen.ptt.talk.live.MuteGesture.Step.Light -> haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    com.chencohen.ptt.talk.live.MuteGesture.Step.Leave -> if (half) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                    is com.chencohen.ptt.talk.live.MuteGesture.Step.Camera -> switchNow(step.on)
                    is com.chencohen.ptt.talk.live.MuteGesture.Step.Warm -> warmNow(step.on)
                    com.chencohen.ptt.talk.live.MuteGesture.Step.AskCamera -> {
                        mute.reset()
                        warmNow(false)
                        askCamera?.launch(android.Manifest.permission.CAMERA) ?: actions.micDenied()
                    }
                }
                muteHeld = mute.target.takeIf { mute.held }
                muteNear = mute.toTarget
                if (!mute.held) slideDx = 0f
            }
            // My run changed under the finger (it ended, paused, the camera switched elsewhere): the slide is over.
            LaunchedEffect(muteTarget) { followMute(mute.offers(muteTarget)) }
            // Mute left the screen under the finger, or the screen went off: nothing is taken, the camera cools.
            if (muteHeld != null) androidx.compose.runtime.DisposableEffect(Unit) {
                val receiver = object : android.content.BroadcastReceiver() {
                    override fun onReceive(c: android.content.Context, i: android.content.Intent) = followMute(mute.lost())
                }
                context.registerReceiver(receiver, android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF))
                onDispose { runCatching { context.unregisterReceiver(receiver) } }
            }
            // The ring around Push: the red grows outward over the grey dashes as I come into the room, one continuous
            // move (300 ms), and shrinks back as I leave it (PushRing.cover).
            val cover by androidx.compose.animation.core.animateFloatAsState(ring.cover, tween(300), label = "push ring")
            val cantHearLook = ring == com.chencohen.ptt.talk.live.PushRing.CANT_HEAR && !talking && !urgent && !urgentNow
            val grey by androidx.compose.animation.core.animateFloatAsState(if (cantHearLook) 1f else 0f, tween(250), label = "push grey")
            val dashInk = LibraryColors.Muted
            // The dashed ring is Push's whole size and the red sits inside it out of the room; in the room the red is
            // the whole of it, the Mute button's size (PushRing.red, the bar's rule), never bigger.
            val red = PushRing.red(cover).dp * pushScale
            // Not under a finger that holds Push: a mute that comes then (a volume key) shows once it lifts.
            val pushSilenced = silenced && silence != null && !handsFree && !talking && lifting < 0f
            // The finger is read on Push's own place, which never moves; only what is drawn travels with the thumb
            // ([travelPx], PushHalves). Read on the moving circle, each move took back part of the last and the circle
            // shook under the thumb (2026-12-21, hen on the S25: "it flicker when dragging").
            val moving = Modifier.graphicsLayer { translationX = travelPx }
            val touch = when {
                handsFree -> Modifier.pushGesture(
                    onDown = { _ -> followMute(mute.down(muteTargetNow, cameraAllowed())) },
                    onMove = { dx, dy, _ ->
                        mute.camera(cameraAllowed())
                        slideDx = dx
                        followMute(mute.move(dx, dy))
                    },
                    onUp = { _ -> followMute(mute.up()) },
                    onCancel = { _ -> followMute(mute.cancel()) },
                )
                pushSilenced -> Modifier
                else -> Modifier
                    .testTag("chat-push")
                    .semantics { contentDescription = talkLabel }
                    .pushGesture(
                        onDown = { at -> follow(gesture.down(at, cantHearNow, cameraAllowed())) },
                        onMove = { dx, dy, at ->
                            gesture.camera(cameraAllowed())
                            slideDx = dx
                            follow(gesture.move(dx, dy, at))
                        },
                        onUp = { at -> follow(gesture.up(at)) },
                        onCancel = { at -> follow(gesture.cancel(at)) },
                    )
            }
            // Keyed by which touch it is: pushGesture's pointerInput keeps its first block for as long as its node
            // lives, so Push's own press would have stayed on the teal microphone (a tap there pushed, not stopped).
            val pushBox: @Composable () -> Unit = { androidx.compose.runtime.key(handsFree, pushSilenced) { Box(Modifier.size(big).then(touch).drawBehind {
                if (handsFree || pushSilenced || cover >= 1f) return@drawBehind
                val stroke = PushRing.RING_DP.dp.toPx()
                val r = size.minDimension / 2 - stroke / 2
                val period = (2 * Math.PI * r / PUSH_RING_DASHES).toFloat()
                drawCircle(dashInk, radius = r, center = center.copy(x = center.x + travelPx), style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(period * 0.55f, period * 0.45f))))
            }) {
                if (handsFree) {
                    // A tap stops; a slide to the lit target switches the camera, sending on (MuteGesture). The touch
                    // is the still box around it.
                    StopSending(big, stopLive, moving)
                } else if (pushSilenced) {
                    SilencedPush(big) { silence?.invoke(false) }
                } else Box(
                    Modifier.fillMaxSize().then(moving),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(red)
                            .shadow(10.dp, CircleShape)
                            .background(
                                androidx.compose.ui.graphics.lerp(
                                    if (urgent || urgentNow) LibraryColors.Error else if (talking) com.chencohen.ptt.ui.style.Pink else com.chencohen.ptt.ui.style.Pink.copy(alpha = 0.9f),
                                    dashInk, grey,
                                ),
                                CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        com.chencohen.ptt.ui.style.IconsOnAccent { Icon(if (urgent || urgentNow || cantHearLook) LibraryIcons.Bell else LibraryIcons.Mic, null, tint = Color.White, modifier = Modifier.size(big * 0.42f)) }
                    }
                }
                // Sending quietly or urgent (2026-12-01, hen): the same badge as Send's, on Push's corner; a whisper's
                // speaker with one wave (2026-12-16, hen) on Push only.
                if (!handsFree && !pushSilenced) LocalChatOptions.current?.view?.tone?.let { ToneBadge(it, Modifier.align(Alignment.TopEnd).then(moving).offset(x = (-2).dp, y = 2.dp), size = 20.dp) }
                // The side target, left of Push while it is held: it fills as the thumb nears it. The microphone
                // turns into the bell (and back) in one move when someone stops hearing while it is held.
                if (!half && lifting >= 0f && !handsFree) {
                    val near = toSide
                    val bell by androidx.compose.animation.core.animateFloatAsState(if (cantHear || urgentNow) 1f else 0f, tween(250), label = "side target")
                    val targetLabel = stringResource(if (cantHear || urgentNow) R.string.talk_urgent else R.string.talk_hands_free)
                    val full = androidx.compose.ui.graphics.lerp(com.chencohen.ptt.ui.style.Pink, LibraryColors.Error, bell)
                    val ink = if (near > 0.5f) Color.White else androidx.compose.ui.graphics.lerp(LibraryColors.OnBackground, LibraryColors.Error, bell)
                    Box(
                        Modifier.align(Alignment.CenterStart).offset(x = -(80.dp + 12.dp * near)).size(72.dp, 44.dp)
                            .shadow(4.dp, androidx.compose.foundation.shape.RoundedCornerShape(22.dp))
                            .background(androidx.compose.ui.graphics.lerp(LibraryColors.Background, full, near), androidx.compose.foundation.shape.RoundedCornerShape(22.dp))
                            .semantics { contentDescription = targetLabel },
                        contentAlignment = Alignment.Center,
                    ) {
                        // Both laid out in the same place: one shrinks away as the other grows in.
                        androidx.compose.foundation.layout.Column(Modifier.graphicsLayer { alpha = 1f - bell; scaleX = 1f - 0.4f * bell; scaleY = 1f - 0.4f * bell }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(LibraryIcons.Mic, null, tint = ink, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.talk_hands_free), color = ink, style = LibraryType.Tiny, maxLines = 1, softWrap = false)
                        }
                        androidx.compose.foundation.layout.Column(Modifier.graphicsLayer { alpha = bell; scaleX = 0.6f + 0.4f * bell; scaleY = 0.6f + 0.4f * bell }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(LibraryIcons.Bell, null, tint = ink, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.talk_urgent), color = ink, style = LibraryType.Tiny, maxLines = 1, softWrap = false)
                        }
                    }
                }
                // Mute's targets, while it is held: the camera on over it (voice), or the camera off on its left
                // (video), as far as the thumb nears it, full while on it.
                if (!half && handsFree && muteHeld == com.chencohen.ptt.talk.live.MuteGesture.Target.CAMERA_ON) {
                    val near = muteNear
                    val ink = if (near >= 1f) Color.White else LibraryColors.OnBackground
                    val label = stringResource(R.string.call_camera_on)
                    Box(
                        Modifier.align(Alignment.TopCenter).offset(y = -(72.dp + 16.dp * near)).size(44.dp, 72.dp)
                            .shadow(4.dp, androidx.compose.foundation.shape.RoundedCornerShape(22.dp))
                            .background(muteFill(near), androidx.compose.foundation.shape.RoundedCornerShape(22.dp))
                            .testTag("chat-mute-camera-on")
                            .semantics { contentDescription = label },
                        contentAlignment = Alignment.Center,
                    ) { Icon(LibraryIcons.Video, null, tint = ink, modifier = Modifier.size(22.dp)) }
                }
                if (!half && handsFree && muteHeld == com.chencohen.ptt.talk.live.MuteGesture.Target.CAMERA_OFF) {
                    val near = muteNear
                    val ink = if (near >= 1f) Color.White else LibraryColors.OnBackground
                    val label = stringResource(R.string.call_camera_off)
                    Box(
                        Modifier.align(Alignment.CenterStart).offset(x = -(80.dp + 12.dp * near)).size(72.dp, 44.dp)
                            .shadow(4.dp, androidx.compose.foundation.shape.RoundedCornerShape(22.dp))
                            .background(muteFill(near), androidx.compose.foundation.shape.RoundedCornerShape(22.dp))
                            .testTag("chat-mute-camera-off")
                            .semantics { contentDescription = label },
                        contentAlignment = Alignment.Center,
                    ) { Icon(LibraryIcons.VideoOff, null, tint = ink, modifier = Modifier.size(22.dp)) }
                }
                // The target, over the button while it is held: a camera over a lock; it fills as the thumb nears it.
                if (!half && lifting >= 0f && !handsFree) {
                    val near = toLock
                    androidx.compose.foundation.layout.Column(
                        Modifier.align(Alignment.TopCenter).offset(y = -(72.dp + 16.dp * near)).size(44.dp, 72.dp)
                            .shadow(4.dp, androidx.compose.foundation.shape.RoundedCornerShape(22.dp))
                            .background(androidx.compose.ui.graphics.lerp(LibraryColors.Background, com.chencohen.ptt.ui.style.Pink, near), androidx.compose.foundation.shape.RoundedCornerShape(22.dp)),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        val ink = if (near > 0.5f) Color.White else LibraryColors.OnBackground
                        Icon(LibraryIcons.Video, null, tint = ink, modifier = Modifier.size(20.dp))
                        Icon(LibraryIcons.Lock, stringResource(R.string.talk_lock_hint), tint = ink, modifier = Modifier.padding(top = 6.dp).size(18.dp))
                    }
                }
            } } }
            Box(
                Modifier.onGloballyPositioned { pushAt?.invoke(it) }
                    // Hidden (Show talk button off): its place kept, nothing drawn, no touch.
                    .then(if (pushHidden) Modifier.graphicsLayer { alpha = 0f }.pointerInput(Unit) {
                        awaitPointerEventScope { while (true) awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.forEach { it.consume() } }
                    } else Modifier),
                contentAlignment = Alignment.Center,
            ) {
            if (half) {
                val look = com.chencohen.ptt.talk.live.PushHalves.of(handsFree, muteTarget, silenced && silence != null && !handsFree, cantHear || urgentNow)
                val held = lifting >= 0f && !handsFree
                val muting = handsFree && muteHeld != null
                // How near each half the finger is (0 to 1, 1 on it), and whether it is on it.
                val leftOn = (held && onLockNow) || (muting && muteNear >= 1f)
                val rightOn = held && onTarget
                val leftNear = when {
                    held -> com.chencohen.ptt.talk.live.PushHalves.near(gesture.lift, onLockNow)
                    muting -> com.chencohen.ptt.talk.live.PushHalves.near(-slideDx, muteNear >= 1f)
                    else -> 0f
                }
                val rightNear = if (held) com.chencohen.ptt.talk.live.PushHalves.near(gesture.side, onTarget) else 0f
                val toLeft = (held && look.left == com.chencohen.ptt.talk.live.PushHalves.Left.CAMERA) || (muting && look.left != com.chencohen.ptt.talk.live.PushHalves.Left.DIM)
                val toRight = held && (look.right == com.chencohen.ptt.talk.live.PushHalves.Right.LOCK || look.right == com.chencohen.ptt.talk.live.PushHalves.Right.BELL)
                val travel = if (held || muting) com.chencohen.ptt.talk.live.PushHalves.travel(slideDx, com.chencohen.ptt.talk.live.PushHalves.centre(big.value), toLeft, toRight, leftOn || rightOn) else 0f
                TwoHalves(
                    big, look, leftNear, rightNear, leftOn, rightOn, travel, held || muting,
                    moved = { travelPx = it },
                    push = pushBox,
                    camera = { on ->
                        if (on && !cameraAllowed()) askCamera?.launch(android.Manifest.permission.CAMERA) ?: actions.micDenied()
                        else switchNow(on)
                    },
                )
            } else pushBox()
            }
            // The Hang up right of Push, there while any chat is live to me. In the right half, so Push stays in the
            // middle of the screen (2026-11-28, hen: "make the push to talk centered when possible"); on one line the
            // line grows for it.
            val hang: @Composable () -> Unit = {
                // It comes and goes in one 300 ms move, laid out left to right like the row (the same in Hebrew).
                androidx.compose.animation.AnimatedVisibility(
                    hangUps.isNotEmpty(),
                    enter = androidx.compose.animation.fadeIn(tween(HANG_UP_MS)) + androidx.compose.animation.scaleIn(tween(HANG_UP_MS), initialScale = 0.6f) +
                        androidx.compose.animation.expandHorizontally(tween(HANG_UP_MS), expandFrom = Alignment.Start, clip = false),
                    exit = androidx.compose.animation.fadeOut(tween(HANG_UP_MS)) + androidx.compose.animation.scaleOut(tween(HANG_UP_MS), targetScale = 0.6f) +
                        androidx.compose.animation.shrinkHorizontally(tween(HANG_UP_MS), shrinkTowards = Alignment.Start, clip = false),
                ) {
                    Box(Modifier.padding(start = BESIDE_PUSH)) { ChatHangUp(hangUps, small, reading, hangUp, ownTouch) }
                }
            }
            if (bar) {
                if (!otherLeft) Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(BESIDE_PUSH))
                    silenceSlot()
                    barHang(false)
                } else Spacer(Modifier.weight(1f))
            } else if (oneLine) {
                hang()
            } else Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                hang()
                Spacer(Modifier.weight(1f))
                if (close != null) {
                    // Out of the way while Push is held or hands-free, as + is.
                    Box(Modifier.graphicsLayer { alpha = 1f - aside }) {
                        if (aside < 0.99f) RoundButton(LibraryIcons.Close, stringResource(R.string.quick_reply_close), small) { close() }
                        else Spacer(Modifier.size(small))
                    }
                }
            }
        }
    }
}

/**
 * Push with two halves (the chat's screen and the floating chat; the shared PushHalves; 2026-12-21, hen): a compact
 * capsule on both sides of [push], a little lower than it, the camera in its left half and the lock in its right
 * ([look]). [leftNear], [rightNear]: how near each half the finger is (0 to 1); [leftOn], [rightOn]: on it now.
 * [travelDp]: where Push's circle goes with the thumb ([sliding]: a finger is on it; else it springs back to the
 * middle), told back through [moved] (px) so the finger's way is read from the screen. A tap on a half: a hint and a
 * nudge at rest, the camera switched through [camera] while I send hands-free.
 */
@Composable
internal fun TwoHalves(
    big: Dp,
    look: com.chencohen.ptt.talk.live.PushHalves.Look,
    leftNear: Float,
    rightNear: Float,
    leftOn: Boolean,
    rightOn: Boolean,
    travelDp: Float,
    sliding: Boolean,
    moved: (px: Float) -> Unit,
    push: @Composable () -> Unit,
    camera: (on: Boolean) -> Unit,
    /** The hint shows under the capsule at this end of it, not over it (their pill at the screen's top). */
    hintUnder: Alignment? = null,
) {
    val H = com.chencohen.ptt.talk.live.PushHalves
    val half = H.HALF_DP.dp
    val capsuleH = big - (H.INSET_DP * 2).dp
    val tapH = maxOf(capsuleH, H.TAP_MIN_DP.dp)
    val context = androidx.compose.ui.platform.LocalContext.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    // The system's "remove animations": no travel, only the colours change.
    val still = remember {
        android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val teal by androidx.compose.animation.core.animateFloatAsState(if (look.teal) 1f else 0f, tween(HANG_UP_MS), label = "halves teal")
    val leftDim = look.left == com.chencohen.ptt.talk.live.PushHalves.Left.DIM
    val rightDim = look.right == com.chencohen.ptt.talk.live.PushHalves.Right.DIM
    val dim by androidx.compose.animation.core.animateFloatAsState(if (leftDim && rightDim) 0.4f else 1f, tween(HANG_UP_MS), label = "halves dim")
    val capsule = androidx.compose.ui.graphics.lerp(LibraryColors.Raised, LibraryColors.Accent, teal)
    // Push's circle: with the finger while it slides, a spring back to the middle when it lifts.
    val x = remember { androidx.compose.animation.core.Animatable(0f) }
    val target = if (still) 0f else travelDp
    // Under the thumb while it slides (a snap onto the half's middle on reaching it); a spring back once it lifts.
    LaunchedEffect(target, sliding) {
        if (sliding) x.snapTo(target)
        else x.animateTo(target, androidx.compose.animation.core.spring(dampingRatio = 0.6f, stiffness = 500f))
    }
    // Told as it is drawn (a snapshot read, no recomposition): Push draws itself there.
    // Its ring is drawn from the same telling ([drawnX]): read from [x] itself it ran a frame ahead of Push.
    var drawnX by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { x.value }.collect {
            drawnX = it * density.density
            moved(drawnX)
        }
    }
    var hint by remember { androidx.compose.runtime.mutableStateOf<Boolean?>(null) }
    LaunchedEffect(hint) {
        if (hint != null) {
            kotlinx.coroutines.delay(H.HINT_MS)
            hint = null
        }
    }
    val nudge = remember { androidx.compose.animation.core.Animatable(0f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun tapped(tap: com.chencohen.ptt.talk.live.PushHalves.Tap, left: Boolean) {
        when (tap) {
            com.chencohen.ptt.talk.live.PushHalves.Tap.HINT -> {
                hint = left
                scope.launch {
                    val way = if (left) -1f else 1f
                    nudge.animateTo(6f * way, tween(90))
                    nudge.animateTo(-3f * way, tween(90))
                    nudge.animateTo(0f, tween(90))
                }
            }
            com.chencohen.ptt.talk.live.PushHalves.Tap.CAMERA_ON -> camera(true)
            com.chencohen.ptt.talk.live.PushHalves.Tap.CAMERA_OFF -> camera(false)
            com.chencohen.ptt.talk.live.PushHalves.Tap.NOTHING -> Unit
        }
    }
    val hintText = stringResource(R.string.talk_half_hint)
    Box(Modifier.width(big + half * 2).height(maxOf(big, tapH)), contentAlignment = Alignment.Center) {
        // The capsule, behind Push, lower than it.
        Box(
            Modifier.fillMaxWidth().height(capsuleH).graphicsLayer { alpha = dim }
                .shadow(6.dp, CircleShape)
                .background(capsule, CircleShape),
        )
        @Composable
        fun Half(left: Boolean) {
            val near = if (left) leftNear else rightNear
            val on = if (left) leftOn else rightOn
            val other = if (left) rightNear else leftNear
            val off = if (left) leftDim else rightDim
            val bell = !left && look.right == com.chencohen.ptt.talk.live.PushHalves.Right.BELL
            // Lit: teal for the camera and the lock, red for the bell; the lock is lit while I'm hands-free.
            val litColor = if (bell) LibraryColors.Error else LibraryColors.Accent
            val standing = !left && look.right == com.chencohen.ptt.talk.live.PushHalves.Right.ON
            val lit by androidx.compose.animation.core.animateFloatAsState(if (on || standing) 1f else 0f, tween(if (on) 60 else 160), label = "half lit")
            val sweep = near.coerceIn(0f, 1f)
            val ink = androidx.compose.ui.graphics.lerp(if (bell) LibraryColors.Error else LibraryColors.Muted, Color.White, maxOf(sweep, lit, teal))
            val label = when {
                left && look.left == com.chencohen.ptt.talk.live.PushHalves.Left.CAMERA_OFF -> stringResource(R.string.talk_turn_camera_off)
                left && look.handsFree -> stringResource(R.string.talk_turn_camera_on)
                left -> stringResource(R.string.talk_hands_free_video)
                bell -> stringResource(R.string.talk_urgent)
                else -> stringResource(R.string.talk_hands_free)
            }
            val state = if (left) when (look.left) {
                com.chencohen.ptt.talk.live.PushHalves.Left.CAMERA -> "camera"
                com.chencohen.ptt.talk.live.PushHalves.Left.CAMERA_OFF -> "camera-off"
                com.chencohen.ptt.talk.live.PushHalves.Left.DIM -> "dim"
            } else when (look.right) {
                com.chencohen.ptt.talk.live.PushHalves.Right.LOCK -> "lock"
                com.chencohen.ptt.talk.live.PushHalves.Right.BELL -> "bell"
                com.chencohen.ptt.talk.live.PushHalves.Right.ON -> "on"
                com.chencohen.ptt.talk.live.PushHalves.Right.DIM -> "dim"
            }
            val side = if (left) "left" else "right"
            Box(
                Modifier.width(half).height(tapH)
                    .graphicsLayer {
                        translationX = nudge.value * density.density * (if ((hint == true) == left && hint != null) 1f else 0f)
                        alpha = (if (off) 0.4f else 1f) * H.otherAlpha(other)
                        // Faded without an offscreen layer: that clipped the fill (which reaches under Push) to the
                        // half's own edge, a straight cut showing as Push left it.
                        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                    }
                    .testTag("chat-half-$side")
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null, role = Role.Button, onClickLabel = label, enabled = !off,
                    ) { tapped(if (left) H.tapLeft(look) else H.tapRight(look), left) }
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                // The fill, sweeping in from under Push as the finger nears; whole and solid once on it. It starts at
                // Push's middle, so its rounded start is always under Push's circle and its end is the capsule's.
                val pushR = with(density) { (big / 2).toPx() }
                Box(
                    Modifier.fillMaxWidth().height(capsuleH).drawBehind {
                        val reach = maxOf(sweep, lit)
                        if (reach <= 0f) return@drawBehind
                        val w = pushR + size.width * reach
                        val from = if (left) size.width + pushR - w else -pushR
                        drawRoundRect(
                            litColor.copy(alpha = 0.3f + 0.7f * lit), topLeft = androidx.compose.ui.geometry.Offset(from, 0f),
                            size = androidx.compose.ui.geometry.Size(w, size.height),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2),
                        )
                    },
                )
                Icon(
                    when {
                        left && look.left == com.chencohen.ptt.talk.live.PushHalves.Left.CAMERA_OFF -> LibraryIcons.VideoOff
                        left -> LibraryIcons.Video
                        bell -> LibraryIcons.Bell
                        else -> LibraryIcons.Lock
                    },
                    null, tint = ink,
                    // The glyph grows as the finger nears (the fill stays inside the capsule).
                    modifier = Modifier.size(H.GLYPH_DP.dp).graphicsLayer { val k = H.scale(near); scaleX = k; scaleY = k }.testTag("chat-half-$side-$state"),
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Half(left = true)
            Half(left = false)
        }
        // Push on top, a thin ring of the background's colour around it, travelling with the thumb; docked on a half,
        // the ring takes that half's lit colour (teal, or red on the bell), as the half under it is hidden.
        val docked by androidx.compose.animation.core.animateFloatAsState(if (leftOn || rightOn) 1f else 0f, tween(80), label = "push docked")
        val dockColor = if (rightOn && look.right == com.chencohen.ptt.talk.live.PushHalves.Right.BELL) LibraryColors.Error else LibraryColors.Accent
        val ringColor = androidx.compose.ui.graphics.lerp(LibraryColors.Background, dockColor, docked)
        // Push itself stays put to take the finger; it draws itself moved ([moved]), the ring under it the same.
        Box(
            Modifier.size(big)
                .drawBehind { drawCircle(ringColor, radius = size.minDimension / 2 + (H.RING_DP + 2f * docked).dp.toPx(), center = center.copy(x = center.x + drawnX)) },
        ) { push() }
        hint?.let { left ->
            androidx.compose.ui.window.Popup(
                alignment = hintUnder ?: if (left) Alignment.TopStart else Alignment.TopEnd,
                offset = androidx.compose.ui.unit.IntOffset(0, with(density) { (if (hintUnder != null) 40.dp else -(40.dp)).roundToPx() }),
                properties = androidx.compose.ui.window.PopupProperties(focusable = false),
            ) {
                Text(
                    hintText, color = LibraryColors.Background, style = LibraryType.Caption,
                    maxLines = 1,
                    modifier = Modifier.shadow(4.dp, androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .background(LibraryColors.OnBackground, androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp).testTag("chat-half-hint"),
                )
            }
        }
    }
}

/**
 * Silence (2026-12-01, hen, the approved mock): a bell crossed out, grey; lit teal while the chat is silenced. One size,
 * one place: only its colours change, in one short fade.
 */
@Composable
internal fun SilenceButton(size: Dp, on: Boolean, tag: String, toggle: () -> Unit) {
    val lit by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, tween(200), label = "silence")
    val label = stringResource(if (on) R.string.talk_unsilence else R.string.talk_silence)
    Box(
        Modifier.size(size)
            .shadow(6.dp, CircleShape)
            .background(androidx.compose.ui.graphics.lerp(LibraryColors.Raised, LibraryColors.Accent, lit), CircleShape)
            .testTag(tag)
            .clickable(role = Role.Button, onClickLabel = label, onClick = toggle)
            .semantics {
                contentDescription = label
                selected = on
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            LibraryIcons.BellOff, null,
            tint = androidx.compose.ui.graphics.lerp(LibraryColors.Muted, LibraryColors.Background, lit), modifier = Modifier.size(size * 0.46f),
        )
    }
}

/** Push while its chat is silenced: grey with a crossed microphone. A tap turns the silence off and sends nothing. */
@Composable
private fun SilencedPush(size: Dp, unsilence: () -> Unit) {
    val label = stringResource(R.string.talk_unsilence)
    Box(
        Modifier.size(size).shadow(10.dp, CircleShape)
            .background(Color(com.chencohen.ptt.talk.live.BarButtons.STOP_GREY), CircleShape)
            .testTag("chat-push")
            .clickable(role = Role.Button, onClickLabel = label, onClick = unsilence)
            .semantics {
                contentDescription = label
                stateDescription = "silenced"
            },
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ic_bubble_mic_off), null, Modifier.size(size * 0.42f).graphicsLayer { alpha = 0.75f })
    }
}

/** The Hang up's come and go; the room between Push and the button on either side of it. */
private const val HANG_UP_MS = 300
private val BESIDE_PUSH = 12.dp

/** One bar's sizes (ChatButtons' [bar]; 2026-12-21, hen): its edges' room, and above and under Push (60 dp), so the row is 76 dp. */
internal val BAR_EDGE = 12.dp
internal val BAR_PAD = 8.dp

/** A Mute target's fill: faint as the thumb nears it, the full colour only while on it ([near] 1). */
@Composable
private fun muteFill(near: Float): Color =
    if (near >= 1f) com.chencohen.ptt.ui.style.Pink else androidx.compose.ui.graphics.lerp(LibraryColors.Background, com.chencohen.ptt.ui.style.Pink, near * 0.35f)

/**
 * Push's size here, as a share of PushRing.SIZE_DP (Mute in its place the same): 1 everywhere but the floating chat's
 * compact drawer (0.8, 48 dp; 2026-12-12, hen picked Fable's B of project files floating-chat-compact/).
 */
internal val LocalPushScale = androidx.compose.runtime.staticCompositionLocalOf { 1f }

/** The ring around Push before it is pressed: Push's own size, in 16 dashes (PushRing.red). */
private const val PUSH_RING_DASHES = 16

@Composable
private fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, size: Dp, filled: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(size)
            .shadow(6.dp, CircleShape)
            .background(if (filled) com.chencohen.ptt.ui.style.Pink else LibraryColors.Raised, CircleShape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = if (filled) Color.White else LibraryColors.OnBackground, modifier = Modifier.size(size * 0.45f)) }
}

/**
 * What a video bubble's player row plays with (2026-12-20, hen's B, mocks in project files video-bubble-controls/):
 * what plays now, playing a clip from a point in it, stopping, and full screen for the one playing.
 */
internal class VideoPlayer(
    val playing: com.chencohen.ptt.talk.NowPlaying?,
    val playFrom: (String, Long) -> Unit,
    val stop: () -> Unit,
    val showFull: (String) -> Unit,
)

/**
 * A video burst in the chat (2026-11-23, hen: "every video a person sends will be in the chat"): its first picture,
 * its length, and a play mark; a tap plays it full screen, a long press saves it as a file. Live: a "live" mark until
 * it is whole. With a [player] (a chat's bubble; 2026-12-20, hen: "i want to see controls, like play and stop and
 * seek", direction B), a row under the picture as the voice bubble has: Play or Pause, a seek bar, and the length or
 * where it is. Play plays it here with sound (from where it was paused), Pause stops it there, the bar seeks; a tap on
 * the picture opens it full screen, going on from where it is.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun VideoClipContent(
    message: TextMessage,
    live: Boolean,
    onInverse: Boolean,
    play: (String) -> Unit,
    save: ((String) -> Unit)?,
    compact: Boolean = false,
    /** Plays it in its bubble with sound, from the start (a tap, or the speaker). */
    playHere: ((String) -> Unit)? = null,
    player: VideoPlayer? = null,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val clip = message.clip ?: return
    // Its talker's whole copy (Clip.whole) is another clip: its own picture.
    val thumbKey = if (clip.whole) message.id + "#whole" else message.id
    var thumb by remember(thumbKey) { androidx.compose.runtime.mutableStateOf(com.chencohen.ptt.ui.talk.ClipThumbs.cached(thumbKey) ?: com.chencohen.ptt.ui.talk.ClipThumbs.cached(message.id)) }
    // Its first picture; the clip may not be here yet (still coming, or not uploaded yet): tried again until it is
    // (2026-11-24, hen: "when sending video the recipient see blank").
    LaunchedEffect(thumbKey, clip.kept, live) {
        var tries = 0
        var got = com.chencohen.ptt.ui.talk.ClipThumbs.cached(thumbKey)
        while (got == null && !live && tries++ < 60) {
            got = com.chencohen.ptt.ui.talk.ClipThumbs.load(context, message.id, thumbKey)
            if (got != null) thumb = got else kotlinx.coroutines.delay(1_500)
        }
    }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    val label = stringResource(R.string.clip_play)
    val ratio = thumb?.let { it.width.toFloat() / it.height } ?: 0.75f
    // Playing here with sound (the row's Play), and where it was paused (kept while the chat shows it).
    val withSound = player != null && !live && player.playing?.clip == message.id && player.playing.video
    var pausedAt by remember(message.id) { androidx.compose.runtime.mutableStateOf<Long?>(null) }
    // The most visible video in the chat plays here, muted and looping, while the app is in front (2026-11-24, hen);
    // not while it plays with sound or stands paused, and never with the player row (2026-12-20, hen: "its playing the
    // video twice or more and i can't stop it": the muted loop went on after it played, with no way to stop it).
    val autoplay = LocalVideoAutoplay.current
    val resumed = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateAsState().value
        .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    val playingMuted = autoplay != null && player == null && !live && resumed && autoplay.current == message.id
    if (autoplay != null) androidx.compose.runtime.DisposableEffect(message.id) { onDispose { autoplay.gone(message.id) } }
    val width = if (compact) 132.dp else if (ratio < 1f) 168.dp else 240.dp
    val picture = @Composable {
        Box(
            Modifier.width(width).aspectRatio(ratio)
                .background(Color.Black, shape)
                .clip(shape)
                .then(if (autoplay != null) Modifier.onGloballyPositioned { c -> autoplay.seen(message.id, c.boundsInWindow()) } else Modifier)
                // With the row: a tap on the picture is full screen (from where it plays, or from the start), a long
                // press selects. Without a chat around it (playHere null), a tap plays it full screen as before.
                .then(
                    when {
                        player != null -> Modifier.clickable(role = Role.Button, onClickLabel = label) {
                            if (withSound) player.showFull(message.id) else {
                                pausedAt = null
                                play(message.id)
                            }
                        }
                        playHere == null -> Modifier.combinedClickable(role = Role.Button, onClickLabel = label, onLongClick = save?.let { s -> { s(message.id) } }) { play(message.id) }
                        else -> Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.animation.AnimatedVisibility(thumb != null, enter = androidx.compose.animation.fadeIn(tween(200)), modifier = Modifier.fillMaxSize()) {
                thumb?.let { androidx.compose.foundation.Image(it.asImageBitmap(), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            // Over its first picture, so it starts with no flash.
            if (withSound) com.chencohen.ptt.ui.talk.TalkVideoView(Modifier.fillMaxSize(), cover = true)
            else if (playingMuted) com.chencohen.ptt.ui.talk.InlineVideo(message.id, Modifier.fillMaxSize())
            if (playingMuted && playHere != null) {
                val unmute = stringResource(R.string.clip_unmute)
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(30.dp)
                        .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                        .clickable(role = Role.Button, onClickLabel = unmute) { player?.playFrom?.invoke(message.id, 0) ?: playHere(message.id) },
                    contentAlignment = Alignment.Center,
                ) { Icon(LibraryIcons.SpeakerOff, unmute, tint = Color.White, modifier = Modifier.size(16.dp)) }
            }
            val length = if (live) stringResource(R.string.clip_live) else clip.durationMs.takeIf { it > 0 }?.let { clipLength(it) }
            if (length != null && (player == null || live)) {
                Text(
                    length, color = Color.White, style = LibraryType.Tiny,
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
    if (player == null || live) {
        picture()
        return
    }
    Column(Modifier.width(width)) {
        picture()
        VideoPlayerRow(message.id, clip.durationMs, onInverse, withSound, player, pausedAt) { pausedAt = it }
    }
}

/**
 * A video bubble's row (hen's B): Play or Pause in the voice bubble's circle, the seek bar in the bubble's ink, and the
 * length, or where it is while it plays, stands paused or is dragged. [pausedAt] is kept by the bubble ([pause]).
 */
@Composable
private fun VideoPlayerRow(id: String, totalMs: Long, onInverse: Boolean, withSound: Boolean, player: VideoPlayer, pausedAt: Long?, pause: (Long?) -> Unit) {
    val ink = if (onInverse) LibraryColors.OnMine else LibraryColors.OnTheirs
    val muted = if (onInverse) LibraryColors.OnMineMuted else LibraryColors.OnTheirsMuted
    val white = onInverse && ink.luminance() > 0.5f
    val total = totalMs.takeIf { it > 0 }
    var dragging by remember(id) { androidx.compose.runtime.mutableStateOf<Float?>(null) }
    val at = when {
        withSound -> player.playing?.playedMs ?: 0L
        else -> pausedAt ?: 0L
    }
    // Played to its end: back at the start, as before it played.
    androidx.compose.runtime.LaunchedEffect(withSound) { if (!withSound && pausedAt == null) dragging = null }
    val fraction = dragging ?: if (total != null && (withSound || pausedAt != null)) (at.toFloat() / total).coerceIn(0f, 1f) else 0f
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        val playLabel = stringResource(if (withSound) R.string.clip_stop else R.string.clip_play)
        Box(
            Modifier.size(32.dp).clip(CircleShape)
                .background(if (white) Color.Black.copy(alpha = 0.25f) else ink.copy(alpha = 0.15f), CircleShape)
                .testTag("video-play-$id")
                .clickable(role = Role.Button, onClickLabel = playLabel) {
                    if (withSound) {
                        pause(player.playing?.playedMs ?: 0L)
                        player.stop()
                    } else {
                        val from = pausedAt?.takeIf { total == null || it < total - 300 } ?: 0L
                        pause(null)
                        player.playFrom(id, from)
                    }
                },
            contentAlignment = Alignment.Center,
        ) { Icon(if (withSound) LibraryIcons.Pause else LibraryIcons.Play, playLabel, tint = if (white) Color.White else ink, modifier = Modifier.size(16.dp)) }
        com.chencohen.ptt.ui.media.SlimSeekBar(
            fraction,
            onDrag = { if (total != null) dragging = it },
            onDone = {
                val f = dragging
                dragging = null
                if (f != null && total != null) {
                    val ms = (f * total).toLong()
                    if (withSound) player.playFrom(id, ms) else pause(ms)
                }
            },
            modifier = Modifier.weight(1f).height(28.dp).padding(horizontal = 8.dp),
            color = ink,
            tag = "video-seek-$id",
        )
        val shown = when {
            dragging != null && total != null -> clipLength((dragging!! * total).toLong())
            withSound || pausedAt != null -> clipLength(at)
            total != null -> clipLength(total)
            else -> null
        }
        if (shown != null) Text(shown, color = muted, style = LibraryType.Tiny)
    }
}

/**
 * Which video bubble plays muted (2026-11-24, hen): the one most on screen, at least 60% of it, of those the chat
 * shows; [viewport] is the chat's list on the screen.
 */
internal class VideoAutoplay {
    var viewport by androidx.compose.runtime.mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    private val shares = androidx.compose.runtime.mutableStateMapOf<String, Float>()
    val current: String? by androidx.compose.runtime.derivedStateOf { shares.filterValues { it >= 0.6f }.maxByOrNull { it.value }?.key }

    fun seen(id: String, bounds: androidx.compose.ui.geometry.Rect) {
        val view = viewport ?: return
        val h = bounds.height
        val share = if (h <= 0f) 0f else ((minOf(bounds.bottom, view.bottom) - maxOf(bounds.top, view.top)).coerceAtLeast(0f) / h)
        val was = shares[id]
        if (was == null || kotlin.math.abs(was - share) > 0.04f || (share >= 0.6f) != (was >= 0.6f)) shares[id] = share
    }

    fun gone(id: String) {
        shares.remove(id)
    }
}

internal val LocalVideoAutoplay = androidx.compose.runtime.staticCompositionLocalOf<VideoAutoplay?> { null }

/**
 * A push-to-video burst live in the chat (2026-11-23, hen): mine, the camera as it sends, at the end of the chat in an
 * outlined bubble like the draft (with [framed]), a red dot and the time; theirs, their video as it plays. When it
 * ends the bubble stays and becomes the video (first picture, length).
 */
@Composable
internal fun LiveVideoBubble(mine: Boolean, startedAt: Long, framed: Boolean = true) {
    // A running clock from the push's start (the one clock, Elapsed.since; it was a length, rounded, in its own loop).
    val elapsed = com.chencohen.ptt.ui.talk.ticking(startedAt)
    val coral = com.chencohen.ptt.ui.style.Pink
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    val video = @Composable {
        Box(Modifier.width(168.dp).aspectRatio(3f / 4f).background(Color.Black, shape).clip(shape), contentAlignment = Alignment.Center) {
            if (mine) com.chencohen.ptt.ui.talk.PushVideoPreview(Modifier.fillMaxSize()) else com.chencohen.ptt.ui.talk.TalkVideoView(Modifier.fillMaxSize(), cover = true)
            Row(
                Modifier.align(Alignment.BottomStart).padding(8.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(7.dp).background(LibraryColors.Error, CircleShape))
                Text(elapsed, color = Color.White, style = LibraryType.Tiny, modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
    if (!framed) {
        video()
        return
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Box(Modifier.border(1.5.dp, coral, LibraryShapes.Card).background(coral.copy(alpha = 0.08f), LibraryShapes.Card).padding(6.dp)) { video() }
    }
}

/**
 * Two video bursts at the same time, one each side (2026-11-23, hen): side by side in one row, theirs on their side and
 * mine on mine, the one that started later lower by how much later it started (up to 120 dp); both a little smaller.
 */
@Composable
internal fun VideoPair(earlier: TextMessage, later: TextMessage, bubble: @Composable (TextMessage) -> Unit) {
    val length = earlier.clip?.durationMs?.takeIf { it > 0 } ?: 5_000L
    val drop = (120f * ((later.at - earlier.at).toFloat() / length).coerceIn(0f, 1f)).dp
    val theirs = if (earlier.outgoing) later else earlier
    val mine = if (earlier.outgoing) earlier else later
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f).padding(top = if (theirs === later) drop else 0.dp), contentAlignment = Alignment.TopStart) { bubble(theirs) }
        Box(Modifier.weight(1f).padding(top = if (mine === later) drop else 0.dp), contentAlignment = Alignment.TopEnd) { bubble(mine) }
    }
}


/**
 * [user]'s face (or letter) at the end of what they read (2026-11-24, hen, "B"): while they have this chat open
 * ([here]), full size and bright with a slow teal ring breathing around it; after, smaller and grey.
 */
@Composable
internal fun HereFace(user: String, here: Boolean, modifier: Modifier) {
    val face = com.chencohen.ptt.ui.face.faceOf(user)
    val grow by androidx.compose.animation.core.animateFloatAsState(if (here) 1f else 0f, tween(400), label = "here")
    val breath by androidx.compose.animation.core.rememberInfiniteTransition(label = "breath").animateFloat(
        0.35f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(1400, easing = androidx.compose.animation.core.FastOutSlowInEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "ring",
    )
    val size = (20f + 8f * grow).dp
    val teal = LibraryColors.Accent
    val grey = androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(0.25f + 0.75f * grow) }
    Box(
        modifier.size(size + 8.dp).drawBehind {
            if (grow > 0f) drawCircle(teal.copy(alpha = breath * grow), radius = this.size.minDimension / 2f - 1.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5.dp.toPx()))
        },
        contentAlignment = Alignment.Center,
    ) {
        if (face != null) {
            androidx.compose.foundation.Image(
                face, null, contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(grey),
                modifier = Modifier.size(size).graphicsLayer { alpha = 0.6f + 0.4f * grow },
            )
        } else {
            Box(
                Modifier.size(size - 4.dp).background(if (here) LibraryColors.Mine else LibraryColors.Raised, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text(com.chencohen.ptt.messaging.FaceLetter.of(user).orEmpty(), color = if (here) LibraryColors.OnMine else LibraryColors.Muted, style = LibraryType.Tiny) }
        }
    }
}
