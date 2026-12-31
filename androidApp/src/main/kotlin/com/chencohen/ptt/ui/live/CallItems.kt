package com.chencohen.ptt.ui.live

// The call's items, drawn the same in the app (CallTop) and the UI lab (UiLabCall), each at the frame CallMotion gives
// it now (2026-12-09, hen: "the animations in UI lab seem good, use the same"): one drawing code, fed by real or
// pretend state.
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chencohen.ptt.R
import com.chencohen.ptt.talk.live.CallCard
import com.chencohen.ptt.talk.live.CallEnded
import com.chencohen.ptt.talk.live.CallHold
import com.chencohen.ptt.talk.live.CallOfLive
import com.chencohen.ptt.talk.live.ChatLive
import com.chencohen.ptt.talk.live.FullScreen
import com.chencohen.ptt.talk.live.LiveRect
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.contacts.HangUpDisc
import com.chencohen.ptt.ui.contacts.bubbleRings
import com.chencohen.ptt.ui.contacts.pillGrey
import com.chencohen.ptt.ui.contacts.voiceLevel
import com.chencohen.ptt.ui.contacts.youLabel
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType

/**
 * One layer for an item of the call: its fade, its shadow ([elevation] dp) in its own [shape] and its clip, together,
 * so the shadow follows the shape as it moves and is never cut by a fading layer around it.
 */
internal fun Modifier.callLayer(alpha: Float, elevation: Float, shape: androidx.compose.ui.graphics.Shape, clip: Boolean = false, scale: Float = 1f): Modifier =
    graphicsLayer {
        this.alpha = alpha
        scaleX = scale
        scaleY = scale
        shadowElevation = elevation.coerceAtLeast(0f) * density
        this.shape = shape
        this.clip = clip
    }

/** The call laid out in a surface's own row (the floating chat's drawer): no shadow of its own over that surface. */
internal val LocalCallFlat = androidx.compose.runtime.staticCompositionLocalOf { false }

/** The call screen's own ground: the card's grey deepening into it. */
internal val FullGround = Color(0xFF0E1312)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CallShell(look: CallLook, fullT: Float, call: Boolean, onTap: () -> Unit, onLongPress: (() -> Unit)? = null, tag: String = "call-top") {
    val shape = RoundedCornerShape(look.corner.dp)
    val grey = pillGrey()
    val lift = if (LocalCallFlat.current) 0f else 6f
    Box(
        // Its shadow is the same layer's, in its own rounded shape at every frame: a shadow of a layer under a fading
        // layer was cut to that layer's rectangle while it faded (2026-12-09, hen: "the shadow seems rectangle").
        Modifier.at(look).callLayer(look.alpha, lift * (1f - look.mark), shape, clip = true)
            .background(lerp(grey, FullGround, look.mark))
            .testTag(tag)
            .combinedClickable(remember { MutableInteractionSource() }, indication = null, enabled = call || fullT > 0.5f || onLongPress != null, onLongClick = onLongPress, onClick = onTap),
    ) {
        if (fullT > 0f) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = fullT }.background(Brush.radialGradient(listOf(Color(0xFF1D2B29), FullGround))))
        }
    }
}

/**
 * One person in the call: their face in its ring (glowing with the voice), on a tile's ground in the card, their
 * [video] over it while their camera is on (as far as [CallLook.video]), their name on a tile; a push-only pill: the
 * pill's grey round the face, its ring in their colour. [dashed] (mine while I'm not heard, ChatLive.myRingDashed): the
 * ring is still grey dashes, which grow until they meet in its colour in one 300 ms move; [unheard]: a crossed bell at
 * the face's bottom right, someone can't hear me.
 */
@Composable
internal fun CallPerson(
    user: String, mine: Boolean, name: String, look: CallLook, ring: Color, level: Float, dragged: Boolean,
    muted: Boolean = false,
    dashed: Boolean = false,
    unheard: Boolean = false,
    tag: String = "call-person-${user.ifEmpty { "me" }}",
    /** Their face, [it] dp across (the app's: their avatar). */
    face: @Composable (Float) -> Unit = { Avatar(user, it.coerceAtLeast(1f).dp, name) },
    video: @Composable (Modifier) -> Unit,
) {
    val lift by animateFloatAsState(if (dragged) 1f else 0f, tween(150), label = "lift")
    val loud by animateFloatAsState(level.coerceIn(0f, 1f), tween(if (level > 0f) 90 else 220), label = "voice")
    val joined by animateFloatAsState(if (dashed) 0f else 1f, tween(300), label = "ring joins")
    // Not heard: no glow with my voice.
    val voice = loud * joined
    val drawn = lerp(LibraryColors.Muted, ring, joined)
    val shape = RoundedCornerShape(look.corner.dp)
    val tileGround = if (LibraryColors.Background.luminance() > 0.5f) Color(0xFFDCDAE0) else Color(0xFF30353A)
    val face = CallCard.faceSize(look.rect())
    val flat = LocalCallFlat.current
    Box(
        // Its shadow is the same layer's, in its own rounded shape at every frame: a shadow of a layer under a fading
        // layer was cut to that layer's rectangle while it faded (2026-12-09, hen: "the shadow seems rectangle").
        // My small window in full screen floats over the others' video.
        Modifier.at(look).callLayer(
            look.alpha, if (mine && look.video > 0.5f && look.corner > 1f && look.mark > 0.5f && look.w < 200f) 6f + 10f * lift else if (flat) 0f else 6f * look.ring,
            shape, scale = 1f + 0.04f * lift,
        )
            .testTag(tag)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        if (look.ring > 0f) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = look.ring }.clip(shape).background(pillGrey()).drawBehind {
                val r = size.minDimension / 2 - 2.dp.toPx()
                drawCircle(drawn, radius = r, style = joiningStroke(2.5.dp.toPx(), r, joined))
            })
        }
        if (look.mark > 0f) Box(Modifier.fillMaxSize().clip(shape).graphicsLayer { alpha = look.mark }.background(tileGround))
        val faceDp = (face - 10f * look.ring).coerceAtLeast(0f)
        Box(
            Modifier.size(faceDp.dp).drawBehind {
                val r = size.minDimension / 2
                val glow = 7.dp.toPx() * voice
                var g = glow
                while (g > 0.5.dp.toPx()) {
                    drawCircle(ring.copy(alpha = 0.35f * voice * (1 - g / (glow + 0.01f))), radius = r + g, style = Stroke(2.dp.toPx()))
                    g -= 1.5.dp.toPx()
                }
                // On a push pill the dashes are the outer ring's alone.
                val inner = (0.55f + 0.45f * maxOf(voice, 1f - joined)) * (1f - look.ring * (1f - joined))
                drawCircle(drawn.copy(alpha = inner), radius = r - 1.dp.toPx(), style = joiningStroke((1.5f + 2f * voice).dp.toPx(), r - 1.dp.toPx(), joined))
            }.padding(3.dp),
            contentAlignment = Alignment.Center,
        ) { face(faceDp - 6f) }
        Box(Modifier.size((faceDp + 10f * look.ring).dp).graphicsLayer { alpha = 1f - look.video }) {
            com.chencohen.ptt.ui.talk.HearBadge(
                if (unheard) com.chencohen.ptt.talk.Hear.SILENT else com.chencohen.ptt.talk.Hear.OK, (14f + 3f * look.ring).dp,
                Modifier.align(androidx.compose.ui.AbsoluteAlignment.BottomRight).testTag("call-unheard"),
            )
        }
        if (look.video > 0.01f) Box(Modifier.fillMaxSize().clip(shape).graphicsLayer { alpha = look.video }) { video(Modifier.fillMaxSize()) }
        if (look.mark > 0.05f && look.h > 60f) {
            Text(
                name, color = Color.White, style = LibraryType.Tiny, maxLines = 1,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = 5.dp).graphicsLayer { alpha = look.mark }
                    .background(Color(0x66000000), RoundedCornerShape(6.dp)).padding(horizontal = 4.dp),
            )
        }
        if (muted && look.mark > 0.05f) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(5.dp).size(18.dp).background(Color(0x99000000), CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(LibraryIcons.MicOff, null, tint = Color.White, modifier = Modifier.size(12.dp)) }
        }
    }
}

/** A ring of radius [r] as 12 dashes that lengthen until they meet: [joined] 0 dashes, 1 one solid ring. */
private fun joiningStroke(width: Float, r: Float, joined: Float): Stroke {
    if (joined >= 1f || r <= 0f) return Stroke(width)
    val period = (2 * Math.PI * r / 12).toFloat()
    val on = period * (0.6f + 0.4f * joined)
    return Stroke(width, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(on, period - on)))
}

/**
 * Under my face in a group's call or push (2026-12-28, hen's B): who can't hear me, a small face each in grey dashes with
 * their reason's badge ([unheard], ChatLive.unheard), at most CallCard.UNHEARD_MAX and then "+N". It fades in and out,
 * and stands at [look] (CallCard.unheardRow).
 */
@Composable
internal fun UnheardFaces(look: com.chencohen.ptt.talk.live.LiveRect?, unheard: Map<String, com.chencohen.ptt.talk.Hear>, tag: String) {
    // Kept as last shown while it goes.
    val last = remember { arrayOfNulls<Pair<com.chencohen.ptt.talk.live.LiveRect, Map<String, com.chencohen.ptt.talk.Hear>>>(1) }
    if (look != null) last[0] = look to unheard
    val (at, who) = last[0] ?: return
    val x by animateFloatAsState(at.x, tween(300, easing = FastOutSlowInEasing), label = "unheard x")
    val y by animateFloatAsState(at.y, tween(300, easing = FastOutSlowInEasing), label = "unheard y")
    // From unseen, so its first showing fades in too.
    val shown = remember { androidx.compose.animation.core.MutableTransitionState(false) }
    shown.targetState = look != null
    androidx.compose.animation.AnimatedVisibility(
        shown, Modifier.offset(x.dp, y.dp),
        enter = androidx.compose.animation.fadeIn(tween(220)), exit = androidx.compose.animation.fadeOut(tween(220)),
    ) {
        Row(Modifier.testTag(tag), horizontalArrangement = Arrangement.spacedBy(CallCard.UNHEARD_GAP.dp), verticalAlignment = Alignment.CenterVertically) {
            who.entries.take(CallCard.UNHEARD_MAX).forEach { (user, why) ->
                androidx.compose.runtime.key(user) { com.chencohen.ptt.ui.contacts.UnheardFace(user, why) }
            }
            if (who.size > CallCard.UNHEARD_MAX) Text("+${who.size - CallCard.UNHEARD_MAX}", color = LibraryColors.Muted, style = LibraryType.Small, maxLines = 1)
        }
    }
}

/** The call-ended pill's crossed microphone, where the time was (CallEnded). */
@Composable
internal fun EndedMark(look: CallLook, tag: String = "call-ended") {
    Box(
        Modifier.at(look).graphicsLayer { alpha = look.alpha }.background(LibraryColors.Muted, CircleShape).testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Icon(LibraryIcons.MicOff, null, tint = Color.White, modifier = Modifier.size((look.w * 0.65f).dp)) }
}

/** A name under its face in full screen's band. */
@Composable
internal fun BandName(name: String, look: CallLook, alpha: Float) {
    Text(
        name, color = Color.White.copy(alpha = 0.85f), style = LibraryType.Tiny, maxLines = 1,
        modifier = Modifier.at(CallLook(look.x - 12f, look.y + look.h + 2f, look.w + 24f, CallCard.STRIP_NAME)).graphicsLayer { this.alpha = alpha * look.alpha },
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

@Composable
internal fun CallMore(look: CallLook, count: Int, tag: String = "call-more") {
    Box(
        Modifier.at(look).graphicsLayer { alpha = look.alpha }.clip(RoundedCornerShape(look.corner.dp))
            .background(if (LibraryColors.Background.luminance() > 0.5f) Color(0xFFDCDAE0) else Color(0xFF30353A)).testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Text("+${count.coerceAtLeast(1)}", color = LibraryColors.OnBackground, style = LibraryType.Small, fontWeight = FontWeight.Bold) }
}

/**
 * The floating chat header's way to full screen (2026-12-20, hen chose A of docs/screens/mocks/floating-full-screen): a
 * round expand button, a lighter grey than the pill, at its far end; only there, not on the videos (hen: "don't show
 * the full screen button twice"). A tap opens the call in full screen, as the far end's and a tile's tap do. Its touch
 * target is 48 dp, wider than it is drawn.
 */
@Composable
internal fun CallExpand(look: CallLook, onTap: () -> Unit, tag: String) {
    val said = androidx.compose.ui.res.stringResource(com.chencohen.ptt.R.string.call_full_screen)
    val bg = if (LibraryColors.Background.luminance() > 0.5f) Color(0xFFD2D0D6) else Color(0xFF3A3F44)
    val ink = LibraryColors.OnBackground
    val pad = ((48f - look.w) / 2f).coerceAtLeast(0f)
    Box(
        Modifier.offset((look.x - pad).dp, (look.y - pad).dp).size((look.w + 2 * pad).dp.coerceAtLeast(0.dp), (look.h + 2 * pad).dp.coerceAtLeast(0.dp))
            .graphicsLayer { alpha = look.alpha }
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = onTap)
            .semantics { contentDescription = said; this.role = androidx.compose.ui.semantics.Role.Button }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(look.w.dp, look.h.dp).clip(RoundedCornerShape(look.corner.dp)).background(bg), contentAlignment = Alignment.Center) {
            Icon(LibraryIcons.Expand, null, tint = ink, modifier = Modifier.size((look.w * 0.55f).dp))
        }
    }
}

/**
 * The ear switch at the end of the call's pill (2026-12-31, hen chose C of docs/screens/mocks/ear-listen, "Raise it, and
 * a tap keeps it", and "i think the words are redundant": only the icon). The speaker while the call plays aloud when the
 * phone is lowered; a white ear on teal once a tap keeps it at the ear. In a pill it stands on the pill's own ground, on
 * the videos' card on a grey of its own ([CallLook.mark]). Its touch target is 48 dp, wider than it is drawn.
 */
@Composable
internal fun CallEar(look: CallLook, kept: Boolean, onTap: () -> Unit, tag: String) {
    val pad = ((48f - look.w) / 2f).coerceAtLeast(0f)
    val lift = if (LocalCallFlat.current) 0f else 4f * look.mark
    Box(
        Modifier.offset((look.x - pad).dp, (look.y - pad).dp).size((look.w + 2 * pad).dp, (look.h + 2 * pad).dp)
            .graphicsLayer { alpha = look.alpha },
        contentAlignment = Alignment.Center,
    ) {
        EarDisc(look.w, kept, LibraryColors.OnBackground, pillGrey().copy(alpha = look.mark), onTap, tag, Modifier.fillMaxSize(), lift)
    }
}

/**
 * The switch itself, [size] dp across in the middle of its touch target ([touch]); the lock view's is the same. TalkBack
 * hears where the call is: on the speaker, or at the ear.
 */
@Composable
internal fun EarDisc(size: Float, kept: Boolean, ink: Color, ground: Color, onTap: () -> Unit, tag: String, touch: Modifier, lift: Float = 0f) {
    val said = stringResource(if (kept) R.string.call_at_ear else R.string.call_on_speaker)
    val on by animateFloatAsState(if (kept) 1f else 0f, tween(200), label = "ear")
    Box(
        touch.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onTap)
            .semantics { contentDescription = said; this.role = androidx.compose.ui.semantics.Role.Button }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(size.coerceAtLeast(0f).dp).callLayer(1f, lift, CircleShape, clip = true).background(ground)
                .background(Color(0xFF2A8F86).copy(alpha = on)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (kept) LibraryIcons.Ear else LibraryIcons.Speaker, null, tint = lerp(ink, Color.White, on), modifier = Modifier.size((size * 0.6f).dp))
        }
    }
}

/** The thin line between the call and its ear switch, in a pill. */
@Composable
private fun EarLine(look: CallLook) {
    Box(Modifier.at(look).graphicsLayer { alpha = look.alpha }.background(LibraryColors.OnBackground.copy(alpha = 0.2f)))
}

/** The call time: a handset and m:ss beside the faces, a chip on the card's edge ([CallLook.mark]), white in full screen. */
@Composable
internal fun CallClock(look: CallLook, since: Long, fullT: Float, call: Boolean, tag: String = "call-time") {
    val time = com.chencohen.ptt.ui.talk.ticking(since)
    val chip = look.mark
    val ink = lerp(lerp(LibraryColors.OnBackground, LibraryColors.OnLiveChip, chip), Color.White, fullT)
    Box(
        Modifier.at(look).graphicsLayer { alpha = look.alpha }.testTag(tag)
            .background(LibraryColors.LiveChip.copy(alpha = chip), RoundedCornerShape(look.corner.dp)),
        // In full screen it starts where the chat's name above it starts.
        contentAlignment = androidx.compose.ui.BiasAlignment(-fullT, 0f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            val joined by animateFloatAsState(if (call) 1f else 0f, tween(300), label = "handset")
            val solo = CallCard.PILL_CLOCK_W - CallCard.HANDSET_W - 4f
            val handset = if (chip > 0.5f || fullT > 0.5f) joined else ((look.w - solo) / CallCard.HANDSET_W).coerceIn(0f, 1f)
            if (handset > 0.01f) {
                Icon(
                    LibraryIcons.Call, null, tint = lerp(LibraryColors.Accent, LibraryColors.OnLiveChip, chip),
                    modifier = Modifier.size((12f * handset).dp).graphicsLayer { alpha = handset },
                )
            }
            Text(time, color = ink, maxLines = 1, style = LibraryType.Tiny.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"))
        }
    }
}

/**
 * Full screen's one solid bar (2026-12-08, hen: "the ui is a bar, not floating"): along the bottom in portrait, upright
 * on the right in landscape; the chevron, the chat's name (portrait), the ear switch ([ear]: kept at the ear, null with no
 * switch), Mute, Camera and Hang up (red, the only red). The
 * time is its own item placed in it (CallClock). It slides out past its edge when the bar is hidden.
 */
@Composable
internal fun CallBar(
    look: CallLook, t: Float, landscape: Boolean, title: String, microphone: Boolean, camera: Boolean,
    onClose: () -> Unit, onHangUp: () -> Unit, onMicrophone: () -> Unit, onCamera: () -> Unit, tag: String = "call-full",
    ear: Boolean? = null, onEar: () -> Unit = {},
) {
    val buttons: @Composable () -> Unit = {
        if (ear != null) EarDisc(48f, ear, Color.White, Color(0x1FFFFFFF), onEar, "$tag-ear", Modifier.size(48.dp))
        BarButton(
            if (microphone) LibraryIcons.Mic else LibraryIcons.MicOff,
            stringResource(if (microphone) R.string.call_mute else R.string.call_unmute), "$tag-mute", !microphone, onMicrophone,
        )
        BarButton(
            if (camera) LibraryIcons.Video else LibraryIcons.VideoOff,
            stringResource(if (camera) R.string.call_camera_off else R.string.call_camera_on), "$tag-camera", !camera, onCamera,
        )
        HangUpDisc(48.dp, "$tag-hangup", stringResource(R.string.call_hang_up), null, onHangUp)
    }
    val chevron: @Composable () -> Unit = {
        val words = stringResource(R.string.talk_minimize)
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(Color(0x1FFFFFFF)).testTag("$tag-close").clickable(onClick = onClose)
                .semantics { contentDescription = words },
            contentAlignment = Alignment.Center,
        ) { Icon(LibraryIcons.ChevronDown, null, tint = Color.White) }
    }
    Box(
        Modifier.at(look).graphicsLayer { alpha = t * look.alpha }.background(Color(0xFF151A19)).testTag("$tag-bar")
            .drawBehind {
                val edge = Color.White.copy(alpha = 0.08f)
                if (landscape) drawLine(edge, Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx())
                else drawLine(edge, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
            }
            .clickable(remember { MutableInteractionSource() }, null) {},
    ) {
        if (landscape) {
            Column(
                Modifier.fillMaxSize().padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                chevron()
                Spacer(Modifier.weight(1f))
                buttons()
            }
        } else {
            Row(
                Modifier.fillMaxWidth().height(CallCard.BAR.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                chevron()
                // The name over the time (the time is the clock item, placed under it).
                Box(Modifier.weight(1f).height(CallCard.BAR.dp)) {
                    Text(title, color = Color.White, style = LibraryType.RowTitle, maxLines = 1, modifier = Modifier.padding(top = 12.dp, start = 2.dp))
                }
                buttons()
            }
        }
    }
}

@Composable
internal fun BarButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tag: String, off: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(if (off) Color.White else Color(0x1FFFFFFF)).testTag(tag).clickable(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (off) Color(0xFF151A19) else Color.White) }
}

/** Drags my small window: it follows the finger, and is left where it is let go (kept inside [area]). */
@Composable
internal fun SmallWindowTouch(
    look: CallLook, area: LiveRect, onTap: () -> Unit, drag: (Pair<Float, Float>?) -> Unit, left: (Float, Float) -> Unit,
    onLongPress: (() -> Unit)? = null, tag: String = "call-full-mine",
) {
    val latest = rememberUpdatedState(look)
    val areaNow = rememberUpdatedState(area)
    val at = remember { floatArrayOf(0f, 0f) }
    Box(
        Modifier.at(look).testTag(tag)
            .pointerInput(Unit) { detectTapGestures(onTap = { onTap() }, onLongPress = onLongPress?.let { l -> { _ -> l() } }) }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { at[0] = latest.value.x; at[1] = latest.value.y; drag(at[0] to at[1]) },
                    onDragEnd = { left(at[0], at[1]) },
                    onDragCancel = { left(at[0], at[1]) },
                ) { change, d ->
                    change.consume()
                    val a = areaNow.value
                    at[0] = (at[0] + d.x / density).coerceIn(a.x + CallCard.SMALL_INSET, a.x + a.w - CallCard.SMALL_INSET - CallCard.SMALL_W)
                    at[1] = (at[1] + d.y / density).coerceIn(a.y + CallCard.SMALL_INSET, a.y + a.h - CallCard.SMALL_INSET - CallCard.SMALL_H)
                    drag(at[0] to at[1])
                }
            },
    )
}

/**
 * The call's items at the looks [looks] gives them now, in their one drawing order: the shell, the people biggest first
 * (a whole-area video never hides the band's faces or the small window), the push-only pills, then "+n", the bar, the
 * time and the call-ended mark. [person] draws one person (their face, video and touches: the app's or the lab's);
 * [bar] full screen's bar.
 */
/**
 * The time's frame as drawn in full screen's bar. CallCard mirrors every frame in Hebrew and [at]'s offset mirrors it
 * back, so the call's items land where they do in English; the bar's own row (chevron, name, buttons) is laid out by
 * Compose and does flip. The time, which belongs under the name, would land on the camera button there (2026-12-12,
 * hen: "show the timer in both cases and not on the video button"; white on the white camera-off button, it vanished).
 * So in full screen it is turned back to the side the name is on, gradually as the screen grows.
 */
internal fun barClock(look: CallLook, screen: CallCard.Screen, fullT: Float): CallLook {
    if (!screen.rtl || fullT <= 0f || screen.landscape) return look
    val flipped = screen.width - look.x - look.w
    return look.copy(x = look.x + (flipped - look.x) * fullT)
}

@Composable
internal fun CallItems(
    looks: Map<String, CallLook>, fullT: Float, since: Long, call: Boolean, moreCount: Int, shellEnabled: Boolean,
    screen: CallCard.Screen,
    onShellTap: () -> Unit, onShellLongPress: (() -> Unit)? = null, tag: String = "call",
    earKept: Boolean = false, onEar: () -> Unit = {},
    bar: @Composable (CallLook) -> Unit,
    person: @Composable (user: String, look: CallLook) -> Unit,
) {
    val order = listOf(CallMotion.SHELL, CallMotion.CARD) +
        looks.keys.filter { it.startsWith("p:") && looks.getValue(it).ring < 0.5f }.sortedByDescending { looks.getValue(it).let { l -> l.w * l.h } } +
        looks.keys.filter { it.startsWith("p:") && looks.getValue(it).ring >= 0.5f } + listOf(CallMotion.MORE, CallMotion.BAR, CallMotion.CLOCK, CallMotion.ENDED) +
        listOf(CallMotion.EXPAND, CallMotion.EAR_LINE, CallMotion.EAR)
    for (key in order.distinct()) {
        val look = looks[key] ?: continue
        if (look.alpha <= 0.001f) continue
        // Each item keeps its own place in the composition whatever the order (a push pill becoming a tile moves in
        // the order): drawn by position, an item took another's layer and state for a frame.
        androidx.compose.runtime.key(key) { when {
            key == CallMotion.SHELL -> CallShell(look, fullT, shellEnabled, onShellTap, onShellLongPress, if (tag == "call") "call-top" else "$tag-call-shell")
            key == CallMotion.CARD -> CallShell(look, 0f, shellEnabled, onShellTap, onShellLongPress, if (tag == "call") "call-card" else "$tag-call-card")
            key == CallMotion.ENDED -> EndedMark(look, "$tag-ended")
            key == CallMotion.MORE -> CallMore(look, moreCount, "$tag-more")
            key == CallMotion.BAR -> bar(look)
            key == CallMotion.CLOCK -> CallClock(barClock(look, screen, fullT), since, fullT, call, if (tag == "call") "call-time" else "$tag-clock")
            key.startsWith("p:") -> person(key.removePrefix("p:"), look)
            key == CallMotion.EXPAND -> CallExpand(look, onShellTap, "$tag-expand")
            key == CallMotion.EAR_LINE -> EarLine(look)
            key == CallMotion.EAR -> CallEar(look, earKept, onEar, "$tag-ear")
        } }
    }
}
