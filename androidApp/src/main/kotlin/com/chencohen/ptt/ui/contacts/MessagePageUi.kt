package com.chencohen.ptt.ui.contacts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.MessagePage
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType

/**
 * The message page (2026-12-02, hen approved; what a tap on a thread opens, over the chat under its header): the whole
 * message unfolded, top to bottom as [MessagePage.entries] has it, each kind drawn by [entry]. It opens at its end, the
 * newest replies at the bottom over the writing box (2026-12-02, hen; [target] is the thread that was tapped). While a
 * thread's writing [box] is open ([boxItem]) it stands at the end of that thread's replies and the page scrolls so it
 * sits just above the keyboard. Back closes the empty box first, then the page.
 */
@Composable
internal fun MessagePageView(
    page: MessagePage,
    target: String,
    boxItem: String?,
    closeBox: () -> Unit,
    close: () -> Unit,
    modifier: Modifier = Modifier,
    /** The floating bottom's height in pixels, read as the page is laid out. */
    bottomRoom: () -> Int = { 0 },
    entry: @Composable (MessagePage.Entry) -> Unit,
    box: @Composable (item: String) -> Unit,
) {
    SafeBackHandler(true) { if (boxItem != null) closeBox() else close() }
    val boxUi = LocalReplyBox.current
    val scroll = rememberScrollState()
    val offsets = remember { mutableStateMapOf<Int, Int>() }
    // It opens at its end, the newest replies at the bottom over the writing box (2026-12-02, hen), whichever thread was
    // tapped; nothing glows. (The end is known once the page is laid out: a frame or two, pictures keep their place.)
    LaunchedEffect(page.root.id) {
        repeat(3) {
            androidx.compose.runtime.withFrameNanos { }
            scroll.scrollTo(scroll.maxValue)
        }
    }
    // The box opens: the page goes to where it sits, just above the keyboard.
    val boxAt = boxItem?.let { page.boxIndex(it) } ?: -1
    LaunchedEffect(boxItem, offsets[boxAt]) {
        if (boxItem == null) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        scroll.animateScrollTo(scroll.maxValue, tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    BoxWithConstraints(modifier.fillMaxWidth().background(LibraryColors.Background).clickable(interactionSource = null, indication = null) { if (boxItem != null) closeBox() }) {
        Column(
            // Send's one move (ReplyBoxUi.listShift): laid out where it ends, drawn from where it was.
            // Its content stands at the top of the page less how far it is scrolled (as just measured).
            Modifier.fillMaxWidth()
                .clipToBounds()
                .then(if (boxUi != null) Modifier.boxShift(boxUi, com.chencohen.ptt.messaging.ReplyBox.Place.Page) { top, _ -> top - scroll.value } else Modifier)
                .verticalScroll(scroll)
                .heightIn(min = maxHeight).roomBelow(bottomRoom).padding(bottom = 7.dp).testTag("message-page"),
        ) {
            val slots = page.slots(boxItem)
            var shown = 0
            slots.forEach { slot ->
                // The box keeps its place in the composition (its field, its focus, its seat) as entries come above it.
                if (slot is MessagePage.Slot.Box) { androidx.compose.runtime.key("box") { box(slot.item) }; return@forEach }
                val e = (slot as MessagePage.Slot.Shown).entry
                val i = shown++
                androidx.compose.runtime.key(i) {
                // The words on top and the first picture are one bubble (the halves of the chat's message): no room between them.
                if (i > 0 && !(page.entries[i - 1] is MessagePage.Caption && e is MessagePage.Picture)) androidx.compose.foundation.layout.Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.fillMaxWidth().onGloballyPositioned { offsets[i] = it.positionInParent().y.toInt() },
                ) { entry(e) }
                }
            }
        }
    }
}

/**
 * The writing box of a reply to one thread of the message page or the chat, the very box of the main writing bubble
 * ([ComposeBubble]: its dashed outline, fill, padding, placeholder and new-line button; Enter sends), on my side. It is the main box
 * arrived in the thread ([ReplyBoxUi]): unseen until it has landed ([seated]), then it takes the focus and the keyboard
 * rises ([focusAgain] counts the asks; a tap where it is open only focuses it again); going back ([leaving]) it loses
 * the focus first, its look following through the bubble's own transition. Send hands the words over ([send]); words
 * left stay as the thread's draft ([text]).
 */
@Composable
internal fun PageReplyBox(item: String, text: String, change: (String) -> Unit, send: (String) -> Unit, modifier: Modifier = Modifier, scope: String = "page", inTray: Boolean = false, focusAgain: Int = 0, leaving: Boolean = false, seated: () -> Boolean = { true }, onBubble: ((androidx.compose.ui.layout.LayoutCoordinates) -> Unit)? = null) {
    val focus = remember { FocusRequester() }
    val boxUi = LocalReplyBox.current
    LaunchedEffect(item, focusAgain) { if (focusAgain > (boxUi?.focusedAsk ?: -1)) { boxUi?.focusedAsk = focusAgain; focus.requestFocus() } }
    var editing by remember { mutableStateOf(false) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(leaving) { if (leaving) { editing = false; focusManager.clearFocus() } }
    ComposeBubble(
        text = text, editing = editing && !leaving, focus = focus, startEditing = { editing = true }, focused = { editing = true }, hasFocus = { boxUi?.hasFocus = it }, change = change, send = { if (text.isNotBlank()) send(text.trim()) },
        modifier = modifier.graphicsLayer { alpha = if (seated()) 1f else 0f }.padding(horizontal = if (inTray) 0.dp else 12.dp, vertical = if (inTray) 4.dp else 6.dp)
            .testTag("$scope-box-$item"),
        bubbleModifier = Modifier.onPlaced { onBubble?.invoke(it) },
        // In a thread it lies flat: no shadow.
        lift = 0f,
    )
}

/**
 * [androidx.activity.compose.BackHandler] where something answers Back: a window that hosts the chat without an activity (the
 * notification's quick reply) has no back dispatcher and BackHandler throws there (the crash of 2026-12-02). It is there only
 * while [enabled]: whatever opened last answers first, also +'s tray over a full map that came after the tray's own place in the
 * chat (2026-12-31). Not under a map with the chat folded ([LocalChatUnseen]).
 */
@Composable
internal fun SafeBackHandler(enabled: Boolean, onBack: () -> Unit) {
    if (enabled && !LocalChatUnseen.current && androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current != null) androidx.activity.compose.BackHandler(true, onBack)
}

/** The chat isn't on screen though it is there: folded under its full map. Back isn't for anything in it. */
internal val LocalChatUnseen = androidx.compose.runtime.compositionLocalOf { false }
