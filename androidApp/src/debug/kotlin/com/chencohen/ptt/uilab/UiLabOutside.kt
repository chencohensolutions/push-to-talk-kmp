package com.chencohen.ptt.uilab

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chencohen.ptt.talk.live.CallCard
import com.chencohen.ptt.talk.live.CallCard.Way
import com.chencohen.ptt.ui.contacts.HangUpDisc
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType

/**
 * Outside the app (2026-12-08, hen: "show also how floating window outside the app"): a pretend phone home screen, and
 * over it Talk's floating window as the real one places it: the same call at the top centre just under the status bar
 * (CallLayer, with its screen's line there), and the floating bar (talk.md "The floating bar": solid #191D1C, Chat at
 * its start, Push at its end; Hang up beside while I'm in the call) on its dock, the bottom edge by default
 * (FloatDock's DEFAULT) or upright on the side.
 */
@Composable
fun PretendOutside(state: LabState, plan: CallCard.Plan, hangUp: (() -> Unit)?) {
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF2B4C7E), Color(0xFF6A3E7C), Color(0xFFC2795B)))),
    ) {
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        // The launcher: a clock, a grid of apps, a dock.
        Column(Modifier.fillMaxSize().padding(top = top + 96.dp, start = 24.dp, end = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("23:45", color = Color.White, fontSize = 56.sp, fontWeight = FontWeight.Light)
            Text("Tuesday, 8 December", color = Color.White.copy(alpha = 0.85f), style = LibraryType.Body)
            Spacer(Modifier.height(40.dp))
            val apps = listOf("Maps" to 0xFF3B8E5A, "Photos" to 0xFFD9534F, "Mail" to 0xFF2F6FD6, "Music" to 0xFFE08A1E,
                "Notes" to 0xFFE9C46A, "Clock" to 0xFF444A55, "Files" to 0xFF5B7BD5, "Camera" to 0xFF6D6D6D)
            apps.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    row.forEach { (name, c) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(Color(c)), contentAlignment = Alignment.Center) {
                                Text(name.first().toString(), color = Color.White, style = LibraryType.PageTitle)
                            }
                            Text(name, color = Color.White, style = LibraryType.Tiny, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        }
        FloatingBar(state, plan, hangUp, maxWidth.value, maxHeight.value)
    }
}

/** The bar's own surface and size (talk.md). */
private val BarInk = Color(0xFF191D1C)
private const val BAR_H = 76f

@Composable
private fun FloatingBar(state: LabState, plan: CallCard.Plan, hangUp: (() -> Unit)?, w: Float, h: Float) {
    val ms = if (state.slow) 1200 else 300
    val me = state.person(LabState.ME)
    val mineFree = me.way == Way.VOICE || me.way == Way.VIDEO
    val buttons = if (hangUp != null) 3 else 2
    val long = 12f + 48f + 12f + 60f + 12f + if (hangUp != null) 52f + 12f else 0f
    // Docked at the bottom (centred, 4 dp over the navigation bar's room) or upright at the end edge, mid-height.
    val side = state.barAtSide
    val bw = if (side) BAR_H else long
    val bh = if (side) long else BAR_H
    val x = if (side) w - bw - 6f else (w - bw) / 2
    val y = if (side) h * 0.5f - bh / 2 else h - bh - 24f
    val spec = tween<Float>(ms, easing = FastOutSlowInEasing)
    val ax by animateFloatAsState(x, spec, label = "bar x")
    val ay by animateFloatAsState(y, spec, label = "bar y")
    val aw by animateFloatAsState(bw, spec, label = "bar w")
    val ah by animateFloatAsState(bh, spec, label = "bar h")
    val shape = RoundedCornerShape(38.dp)
    Box(
        Modifier.offset(ax.dp, ay.dp).size(aw.dp, ah.dp).shadow(16.dp, shape).clip(shape).background(BarInk)
            .border(1.dp, Color.White.copy(alpha = 0.12f), shape).testTag("lab-floating-bar"),
    ) {
        val content: @Composable () -> Unit = {
            // Chat: the call's chat, back into the app.
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF2A302F)).clickable { state.screen = LabScreen.CALL_CHAT }.testTag("lab-floating-chat"),
                contentAlignment = Alignment.Center,
            ) { Icon(LibraryIcons.Chat, "Chat", tint = Color.White) }
            // Push, or the calm grey crossed microphone (stop my sending) while I'm hands-free: the same gesture as the chat's.
            LabPushButton(state, 60.dp, "lab-floating-push")
            if (hangUp != null) HangUpDisc(52.dp, "lab-floating-hangup", "Hang up", null, hangUp)
        }
        if (side) {
            Column(Modifier.fillMaxSize().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) { content() }
        } else {
            Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) { content() }
        }
    }
}
