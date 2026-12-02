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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onGloballyPositioned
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
 * message unfolded, top to bottom as [MessagePage.entries] has it, each kind drawn by [entry]. It opens scrolled to the
 * thread of [target] ("" the whole message's), which glows for 600 ms (held 200, fading 400) as a jump does. While a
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
    bottomRoom: androidx.compose.ui.unit.Dp = 0.dp,
    entry: @Composable (MessagePage.Entry) -> Unit,
    box: @Composable (item: String) -> Unit,
) {
    SafeBackHandler(true) { if (boxItem != null) closeBox() else close() }
    val scroll = rememberScrollState()
    val offsets = remember { mutableStateMapOf<Int, Int>() }
    val glow = remember { Animatable(0f) }
    val first = page.indexOf(target).coerceAtLeast(0)
    // Opened scrolled to the tapped thread, which glows: held 200 ms, fading 400.
    LaunchedEffect(page.root.id, target, offsets[first] != null) {
        val at = offsets[first] ?: return@LaunchedEffect
        scroll.scrollTo(at)
        glow.snapTo(1f)
        kotlinx.coroutines.delay(200)
        glow.animateTo(0f, tween(400))
    }
    // The box opens: the page goes to where it sits, just above the keyboard.
    val boxAt = boxItem?.let { page.boxIndex(it) } ?: -1
    LaunchedEffect(boxItem, offsets[boxAt]) {
        if (boxItem == null) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        scroll.animateScrollTo(scroll.maxValue, tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    val lit = Modifier
    val tint = LibraryColors.Accent
    BoxWithConstraints(modifier.fillMaxWidth().background(LibraryColors.Background).clickable(interactionSource = null, indication = null) { if (boxItem != null) closeBox() }) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = maxHeight).padding(bottom = 12.dp + bottomRoom).testTag("message-page"),
        ) {
            val slots = page.slots(boxItem)
            var shown = 0
            slots.forEach { slot ->
                if (slot is MessagePage.Slot.Box) { box(slot.item); return@forEach }
                val e = (slot as MessagePage.Slot.Shown).entry
                val i = shown++
                // The words on top and the first picture are one bubble (the halves of the chat's message): no room between them.
                if (i > 0 && !(page.entries[i - 1] is MessagePage.Caption && e is MessagePage.Picture)) androidx.compose.foundation.layout.Spacer(Modifier.height(6.dp))
                val inTarget = e.item == target && (target.isNotEmpty() || e is MessagePage.Caption || e is MessagePage.Run)
                Box(
                    Modifier.fillMaxWidth().onGloballyPositioned { offsets[i] = it.positionInParent().y.toInt() }
                        .then(if (inTarget) Modifier.drawBehind { drawRect(tint.copy(alpha = 0.18f * glow.value)) } else lit),
                ) { entry(e) }
            }
        }
    }
}

/**
 * The writing box of a reply to one thread of the message page or the chat, the very box of the main writing bubble
 * ([ComposeBubble]: its dashed outline, fill, padding, placeholder and Send button), on my side, focused with the keyboard
 * up. Send hands the words over ([send]); the box goes with Back or a tap outside, words left stay as the draft ([text]
 * is the page's, kept by thread). While it is sent ([sending]) its words are the reply's chip in the tray instead.
 */
@Composable
internal fun PageReplyBox(item: String, text: String, change: (String) -> Unit, send: (String) -> Unit, modifier: Modifier = Modifier, sending: String? = null, scope: String = "page", inTray: Boolean = false, focusAgain: Int = 0, leaving: Boolean = false, onSlot: ((androidx.compose.ui.geometry.Rect) -> Unit)? = null) {
    if (sending != null) return
    val focus = remember { FocusRequester() }
    // A tap where it is open only focuses it again ([focusAgain] counts them).
    LaunchedEffect(item, focusAgain) { if (focusAgain > (focused[item] ?: -1)) { focused[item] = focusAgain; focus.requestFocus() } }
    // The box arrives unfocused, as the main box was (the overlay's look), takes the focus (move 2) through the bubble's own transition, and
    // loses it first when it goes back: the look follows the focus, never a switch.
    var editing by remember { mutableStateOf(false) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(leaving) { if (leaving) { editing = false; focusManager.clearFocus() } }
    ComposeBubble(
        text = text, editing = editing && !leaving, focus = focus, startEditing = { editing = true }, focused = { editing = true }, change = change, send = { if (text.isNotBlank()) send(text.trim()) },
        modifier = modifier.padding(horizontal = if (inTray) 0.dp else 12.dp, vertical = if (inTray) 4.dp else 6.dp)
            .testTag("$scope-box-$item"),
        bubbleModifier = Modifier.onGloballyPositioned { onSlot?.invoke(androidx.compose.ui.geometry.Rect(it.positionInWindow(), androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat()))) },
    )
}

/** The writing box of the chat, drawn by the chat's screen where a tray holds its chip ([com.chencohen.ptt.messaging.ChatRow.LiveDraft.box]); the chip's key is its argument. */
internal val LocalReplyBox = androidx.compose.runtime.compositionLocalOf<(@Composable (String) -> Unit)?> { null }

/** Which ask for each thread's box has been focused already: a box scrolled out of the list and back is not focused again by itself. */
private val focused = HashMap<String, Int>()

/**
 * [androidx.activity.compose.BackHandler] where something answers Back: a window that hosts the chat without an activity (the
 * notification's quick reply) has no back dispatcher and BackHandler throws there (the crash of 2026-12-02).
 */
@Composable
internal fun SafeBackHandler(enabled: Boolean, onBack: () -> Unit) {
    if (androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current != null) androidx.activity.compose.BackHandler(enabled, onBack)
}
