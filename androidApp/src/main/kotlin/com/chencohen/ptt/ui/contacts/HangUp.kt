package com.chencohen.ptt.ui.contacts

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.chencohen.ptt.HangUpLook
import com.chencohen.ptt.R
import com.chencohen.ptt.talk.live.HangUpButton
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType

// The one Hang up beside Push (2026-12-01, hen: mockups/hang-up-redesign, look B and menu E; the shared HangUpButton):
// the grey disc as Silence's with the flat handset in a soft red, a number on it with two or more chats, and its menu.
// The chat, the floating chat and the Talk tab's guest rows draw it here; the floating bar draws the button in its own
// views and shows this menu in a window of its own (FloatingHangMenu).

/** The soft red of the handset, the number and "Hang up all". */
internal val HangUpRed = Color(0xFFE2686A)

/** The menu's width, a row's height, "Hang up all"'s with its line, and the card's room above and below them. */
internal val HANG_MENU_WIDTH = 232.dp
private val HANG_ROW = 52.dp
private val HANG_ALL = 53.dp
private val HANG_PAD = 6.dp
/** Rows shown at once; more scroll. */
private const val HANG_ROWS_MOST = 6

/** The menu card's height with [rows] rows. */
internal fun hangMenuHeight(rows: Int): Dp = HANG_ROW * rows.coerceIn(1, HANG_ROWS_MOST) + HANG_ALL + HANG_PAD * 2

private const val HANG_MS = 300

/**
 * The Hang up's disc, [size] across: [badge] on its corner (null: none; it fades in and out, nothing else changes). Its
 * corner is the right one on the screen in either language.
 */
@Composable
internal fun HangUpDisc(size: Dp, tag: String, label: String, badge: Int?, fill: Color? = null, onClick: () -> Unit) {
    val shown by animateFloatAsState(if (badge != null) 1f else 0f, tween(HANG_MS), label = "hang up count")
    // The last number, while it fades.
    val last = remember { intArrayOf(badge ?: 2) }
    if (badge != null) last[0] = badge
    Box(Modifier.size(size)) {
        Box(
            Modifier.size(size).then(if (fill == null) Modifier.shadow(6.dp, CircleShape) else Modifier).background(fill ?: LibraryColors.Raised, CircleShape)
                .testTag(tag)
                .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
                .semantics {
                    contentDescription = label
                    if (badge != null) stateDescription = badge.toString()
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(painterResource(R.drawable.ic_call_end), null, Modifier.size(size * 0.56f))
        }
        if (shown > 0f) {
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp).size(18.dp)
                    .graphicsLayer { alpha = shown }
                    .background(HangUpRed, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                val sp = with(LocalDensity.current) { 11.dp.toSp() }
                Text(last[0].toString(), color = Color.White, fontSize = sp, lineHeight = sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** What the button says to TalkBack: whom it hangs up with, or that there are several. */
@Composable
internal fun hangUpLabel(list: List<HangUpLook>): String =
    if (list.size > 1) stringResource(R.string.talk_hang_up_menu, list.size)
    else stringResource(R.string.talk_hang_up_with, android.text.BidiFormatter.getInstance().unicodeWrap(list.firstOrNull()?.name.orEmpty()))

/**
 * The Hang up beside Push in a chat's row ([list]: HangUps'), with its menu above it. [ownTouch]: a finger came down on
 * the menu (the floating chat, which a touch outside it sends away, knows this one was its own).
 */
@Composable
internal fun ChatHangUp(list: List<HangUpLook>, size: Dp, reading: LayoutDirection, hangUp: (String) -> Unit, ownTouch: () -> Unit, fill: Color? = null) {
    var menu by remember { mutableStateOf(false) }
    if (menu && !HangUpButton.menuStays(menu, list.size)) menu = false
    // The tap that closes the menu from outside reaches the button too: it doesn't open it again.
    val closedAt = remember { longArrayOf(0L) }
    // The button on its way out keeps what it last had.
    val last = remember { arrayOf(list) }
    if (list.isNotEmpty()) last[0] = list
    val shown = last[0]
    Box {
        // [fill]: its disc on the chat's dock (a neutral grey, flat on it).
        HangUpDisc(size, "chat-hang-up", hangUpLabel(shown), HangUpButton.badge(shown.size), fill) {
            if (android.os.SystemClock.uptimeMillis() - closedAt[0] < MENU_AGAIN_MS) return@HangUpDisc
            when (val tap = HangUpButton.tap(list.map { it.chat }, menu)) {
                is HangUpButton.Tap.End -> hangUp(tap.chat)
                is HangUpButton.Tap.Menu -> menu = tap.open
                HangUpButton.Tap.Nothing -> Unit
            }
        }
        // The most rows it has had since it opened: its window keeps that size while rows leave.
        val most = remember { intArrayOf(0) }
        if (!menu) most[0] = 0 else most[0] = maxOf(most[0], list.size)
        if (menu) {
            val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
            Popup(
                popupPositionProvider = remember(gap) { Above(gap) },
                onDismissRequest = {
                    closedAt[0] = android.os.SystemClock.uptimeMillis()
                    menu = false
                },
                properties = PopupProperties(focusable = false, dismissOnClickOutside = true, clippingEnabled = false),
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    com.chencohen.ptt.ui.TalkTheme {
                        HangUpMenu(
                            list, most[0], reading, Alignment.BottomCenter, ownTouch,
                            close = { menu = false },
                            end = hangUp,
                            endAll = { chats ->
                                menu = false
                                chats.forEach(hangUp)
                            },
                        )
                    }
                }
            }
        }
    }
}

private const val MENU_AGAIN_MS = 300L

/** Above the button, centred on it and kept in the window's width. */
private class Above(private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (anchorBounds.left + anchorBounds.width / 2 - popupContentSize.width / 2)
            .coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        return IntOffset(x, anchorBounds.top - gap - popupContentSize.height)
    }
}

/**
 * The menu in a frame that keeps one size ([most] rows' height) while rows leave, the card resting at [at] in it (its
 * edge nearest the button), so only the card shrinks and no window is resized on each frame. A tap on the frame's empty
 * part closes it.
 */
@Composable
internal fun HangUpMenu(
    list: List<HangUpLook>,
    most: Int,
    reading: LayoutDirection,
    at: Alignment,
    ownTouch: () -> Unit,
    close: () -> Unit,
    end: (String) -> Unit,
    endAll: (List<String>) -> Unit,
) {
    Box(
        Modifier.width(HANG_MENU_WIDTH + HANG_SHADOW * 2).height(hangMenuHeight(most) + HANG_SHADOW * 2)
            .pointerDown(ownTouch)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = close)
            .padding(HANG_SHADOW),
        contentAlignment = at,
    ) {
        HangUpCard(list, reading, end, endAll)
    }
}

/** Room round the card for its shadow. */
internal val HANG_SHADOW = 10.dp

/** [down] as a finger comes down anywhere in it; the touch itself goes on to what it is on. */
private fun Modifier.pointerDown(down: () -> Unit): Modifier = this.then(
    Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Press) down()
            }
        }
    },
)

/**
 * The card: a row per chat (its face, or its letter, on a circle in its bubble colour, and its name; a tap ends that call
 * and the row leaves) and "Hang up all" under them. Names read in [reading]; rows only fold up and down.
 */
@Composable
private fun HangUpCard(list: List<HangUpLook>, reading: LayoutDirection, end: (String) -> Unit, endAll: (List<String>) -> Unit) {
    // Those shown, the ones on their way out too, in the order they came.
    val kept = remember { mutableStateListOf<HangRow>() }
    val byChat = list.associateBy { it.chat }
    remember(list) {
        androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
            kept.forEach { k ->
                byChat[k.chat]?.let { k.look = it }
                if (k.chat !in byChat) k.visible.targetState = false
                // Back again after it went: it comes in again.
                else if (!k.tapped) k.visible.targetState = true
            }
            // There from the first frame as the menu opens; one that comes later folds in.
            val first = kept.isEmpty()
            list.filter { look -> kept.none { it.chat == look.chat } }.forEach { look ->
                kept.add(HangRow(look.chat, look, first).also { it.visible.targetState = true })
            }
        }
        list
    }
    Column(
        Modifier.width(HANG_MENU_WIDTH).shadow(8.dp, RoundedCornerShape(20.dp))
            .clip(RoundedCornerShape(20.dp)).background(LibraryColors.Raised)
            .testTag("chat-hang-up-menu")
            .padding(vertical = HANG_PAD),
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides reading) {
            Column(Modifier.heightIn(max = HANG_ROW * HANG_ROWS_MOST).verticalScroll(rememberScrollState())) {
                kept.forEach { row ->
                    androidx.compose.runtime.key(row.chat) {
                        AnimatedVisibility(
                            row.visible,
                            enter = androidx.compose.animation.fadeIn(tween(HANG_MS)) + androidx.compose.animation.expandVertically(tween(HANG_MS)),
                            exit = fadeOut(tween(HANG_MS)) + shrinkVertically(tween(HANG_MS)),
                        ) {
                            HangMenuRow(row.look) {
                                if (!row.visible.targetState) return@HangMenuRow
                                // It leaves as it is tapped, not once the call has ended.
                                row.tapped = true
                                row.visible.targetState = false
                                end(row.chat)
                            }
                        }
                        if (row.visible.isIdle && !row.visible.currentState && !row.visible.targetState && row.chat !in byChat) {
                            LaunchedEffect(Unit) { kept.remove(row) }
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(LibraryColors.Muted.copy(alpha = 0.25f)))
            val all = stringResource(R.string.talk_hang_up_all)
            Row(
                Modifier.fillMaxWidth().height(HANG_ALL - 1.dp).testTag("chat-hang-up-all")
                    .clickable(role = Role.Button, onClickLabel = all) { endAll(list.map { it.chat }) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Image(painterResource(R.drawable.ic_call_end), null, Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(all, color = HangUpRed, style = LibraryType.RowTitle, maxLines = 1)
            }
        }
    }
}

@Composable
private fun HangMenuRow(look: HangUpLook, tap: () -> Unit) {
    val label = stringResource(R.string.talk_hang_up_with, android.text.BidiFormatter.getInstance().unicodeWrap(look.name))
    Row(
        Modifier.fillMaxWidth().height(HANG_ROW).testTag("chat-hang-up-row-${look.chat}")
            .clickable(role = Role.Button, onClickLabel = label, onClick = tap)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HangFace(look)
        Spacer(Modifier.width(12.dp))
        Text(
            look.name, color = LibraryColors.OnBackground,
            style = LibraryType.RowTitle.copy(textDirection = TextDirection.Content),
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Image(painterResource(R.drawable.ic_call_end), null, Modifier.size(20.dp))
    }
}

/** The chat's circle in its bubble colour, their face on it when they have one, else the name's first letter. */
@Composable
private fun HangFace(look: HangUpLook) {
    val ring = Color(look.ring)
    val face = if (com.chencohen.ptt.messaging.Group.idOf(look.chat) == null) com.chencohen.ptt.ui.face.faceOf(look.chat) else null
    Box(Modifier.size(36.dp).clip(CircleShape).background(ring), contentAlignment = Alignment.Center) {
        if (face != null) {
            Image(face, null, Modifier.size(34.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
        } else {
            Text(
                com.chencohen.ptt.messaging.FaceLetter.of(look.name)?.toString() ?: "?",
                color = if (ring.luminance() > 0.6f) Color.Black else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** A row of the menu: its chat's look now (the last one, on its way out) and whether it is there. */
private class HangRow(val chat: String, look: HangUpLook, there: Boolean) {
    var look by mutableStateOf(look)
    var tapped = false
    val visible = MutableTransitionState(there)
}
