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
    androidx.activity.compose.BackHandler(onBack = { if (boxItem != null) closeBox() else close() })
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
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            page.entries.forEachIndexed { i, e ->
                val inTarget = e.item == target && (target.isNotEmpty() || e is MessagePage.Caption || e is MessagePage.Run)
                Box(
                    Modifier.fillMaxWidth().onGloballyPositioned { offsets[i] = it.positionInParent().y.toInt() }
                        .then(if (inTarget) Modifier.drawBehind { drawRect(tint.copy(alpha = 0.18f * glow.value)) } else lit),
                ) { entry(e) }
                if (boxItem != null && boxAt == i + 1) box(boxItem)
            }
            if (boxItem != null && boxAt >= page.entries.size) box(boxItem)
        }
    }
}

/**
 * The writing box of a reply to one thread of the message page, at the end of that thread's replies on my side,
 * focused with the keyboard up. Send hands the words over ([send]); an empty box goes with Back or a tap outside, words
 * left stay as the draft ([text] is the page's, kept by thread).
 */
@Composable
internal fun PageReplyBox(item: String, text: String, change: (String) -> Unit, send: (String) -> Unit, modifier: Modifier = Modifier, sending: String? = null, scope: String = "page") {
    val focus = remember { FocusRequester() }
    LaunchedEffect(item) { focus.requestFocus() }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp).clickable(interactionSource = null, indication = null) {},
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.Bottom,
    ) {
        Row(
            Modifier.background(LibraryColors.Mine, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 8.dp)
                .then(if (sending != null) Modifier.border(1.5.dp, LibraryColors.OnMine.copy(alpha = 0.5f), RoundedCornerShape(16.dp)) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Sent: the box itself is the reply, dashed while it goes, in the same place and shape (no clearing flash).
            if (sending != null) Text(sending, style = LibraryType.Message, color = LibraryColors.OnMine, modifier = Modifier.testTag("$scope-box-sending-$item")) else BasicTextField(
                text, change, Modifier.focusRequester(focus).testTag("$scope-box-$item").heightIn(min = 22.dp).weight(1f, fill = false),
                textStyle = LibraryType.Message.copy(color = LibraryColors.OnMine),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(LibraryColors.OnMine),
                decorationBox = { inner ->
                    Box {
                        if (text.isEmpty()) Text(stringResource(R.string.page_reply_here), style = LibraryType.Message, color = LibraryColors.OnMine.copy(alpha = 0.6f))
                        inner()
                    }
                },
            )
            if (sending == null && text.isNotBlank()) Text(
                "↑", color = LibraryColors.OnMine, style = LibraryType.Message,
                modifier = Modifier.testTag("$scope-box-send-$item").clickable { send(text.trim()) }.padding(horizontal = 6.dp),
            )
        }
    }
}
