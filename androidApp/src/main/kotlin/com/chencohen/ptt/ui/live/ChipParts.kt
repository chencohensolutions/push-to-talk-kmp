package com.chencohen.ptt.ui.live

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.talk.live.ChipItem
import com.chencohen.ptt.talk.live.PushGesture
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.talk.pushGesture

// Their pill for the 10 s after their voice ended, over other apps (2026-12-22, hen:
// docs/screens/mocks/pill-reply, A; the shared FloatChip).

private val light: Boolean @Composable get() = LibraryColors.Background.luminance() > 0.5f

/** The ended pill's ring where its time is already gone: a grey that is nobody's bubble colour, and never teal. */
@Composable
internal fun chipTrack(): Color = if (light) Color(0xFFC4C8C6) else Color(0xFF4A5250)

/**
 * Over their face once they stopped: what is left of the pill's time as an arc that empties clockwise, and the badge at
 * the face's lower right: ■ (they stopped), or a moment ✓ (my answer went).
 */
@Composable
internal fun ChipRing(chip: ChipItem, look: CallLook) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(chip) {
        now = System.currentTimeMillis()
        while (!chip.holding && now < chip.until) withFrameMillis { now = System.currentTimeMillis() }
    }
    val arc = if (light) Color(0xFF59615F) else Color(0xFFE6EBE9)
    val sent = chip.sentShown(now)
    Box(Modifier.at(look).graphicsLayer { alpha = look.alpha }.testTag(if (sent) "call-chip-sent" else "call-chip-stopped")) {
        Box(
            Modifier.fillMaxSize().drawBehind {
                val w = 3.dp.toPx()
                val inset = 2.dp.toPx()
                val left = chip.left(now)
                drawArc(
                    // Emptying clockwise from the top, the same in Hebrew.
                    arc, startAngle = -90f + 360f * (1f - left), sweepAngle = 360f * left, useCenter = false,
                    topLeft = Offset(inset, inset), size = Size(size.width - 2 * inset, size.height - 2 * inset),
                    style = Stroke(w, cap = StrokeCap.Round),
                )
            },
        )
        Box(
            Modifier.align(AbsoluteAlignment.BottomRight).absoluteOffset(4.dp, 4.dp).size(18.dp)
                .background(if (light) Color.White else Color(0xFF14181A), CircleShape).padding(1.5.dp)
                .background(if (sent) LibraryColors.Inverse else Color(0xFF5B6361), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (sent) Icon(LibraryIcons.Check, null, tint = Color.White, modifier = Modifier.size(11.dp))
            else Box(Modifier.size(6.dp).background(Color.White, RoundedCornerShape(1.dp)))
        }
    }
}

/**
 * Push beside their pill once they stopped: held it talks to them, let go it sends; a tap sends nothing (PushGesture.TAP_MS).
 * [since]: since when my answer goes out (null: not yet), its time under Push; [voice] my voice's level, its glow.
 * [onHold]: the finger went down (true), or lifted (false; its `send` false: a tap).
 */
@Composable
internal fun ChipPush(look: CallLook, holding: Boolean, since: Long?, voice: Float, onHold: (on: Boolean, send: Boolean) -> Unit) {
    val hold by rememberUpdatedState(onHold)
    val downAt = remember { longArrayOf(0L) }
    val glow by animateFloatAsState(if (holding) 0.35f + 0.65f * voice.coerceIn(0f, 1f) else 0f, tween(120), label = "answer glow")
    val label = stringResource(R.string.talk_button)
    Box(
        Modifier.at(look).graphicsLayer { alpha = look.alpha }.drawBehind {
            if (glow > 0f) drawCircle(CORAL.copy(alpha = 0.4f), radius = size.minDimension / 2 + 6.dp.toPx() * glow)
        }.shadow(6.dp, CircleShape).background(CORAL, CircleShape).testTag("call-chip-push")
            .semantics { contentDescription = label; role = Role.Button }
            .pushGesture(
                onDown = { at -> downAt[0] = at; hold(true, false) },
                onMove = { _, _, _ -> },
                onUp = { at -> hold(false, at - downAt[0] >= PushGesture.TAP_MS) },
                onCancel = { at -> hold(false, at - downAt[0] >= PushGesture.TAP_MS) },
            ),
        contentAlignment = Alignment.Center,
    ) { Icon(LibraryIcons.Mic, null, tint = Color.White, modifier = Modifier.size(look.w.dp * 0.42f)) }
    if (holding && since != null && since > 0L) {
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(since) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(250) } }
        Box(
            Modifier.offset((look.x - 10f).dp, (look.y + look.h + 5f).dp).size((look.w + 20f).dp, 20.dp)
                .wrapContentSize(Alignment.Center, unbounded = true),
        ) {
            Text(
                com.chencohen.ptt.util.Elapsed.clock(((now - since) / 1000).coerceAtLeast(0L)), color = Color.White, style = LibraryType.Small,
                fontWeight = FontWeight.SemiBold, maxLines = 1,
                modifier = Modifier.background(CORAL, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 1.dp).testTag("call-chip-time"),
            )
        }
    }
}

private val CORAL = Color(0xFFE9504F)
