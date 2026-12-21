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
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chencohen.ptt.talk.live.CallCard
import com.chencohen.ptt.talk.live.FaceBar
import com.chencohen.ptt.ui.live.FaceBarCapsule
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
        // The bar is not shown (FloatingView.BAR_SHOWN, 2026-12-19): its code stays until it is deleted.
        if (com.chencohen.ptt.talk.live.FloatingView.BAR_SHOWN) FloatingBar(state, plan, hangUp, maxWidth.value, maxHeight.value, top.value)
        else {
            // The drawer grows out of the pill at the top and shrinks back into it, solid from its first frame, in one
            // DrawerMorph.MS move (DrawerMorph, 2026-12-20, hen: "the entrance of the floating chat window is with
            // transparent to indicate clicking below, it shouldn't, also i want transition between the pill and the
            // floating chat window"): the surface from the pill's frame to its own, its contents over the second half.
            var shown by remember { mutableStateOf<String?>(null) }
            state.drawer?.let { shown = it }
            val t = remember { androidx.compose.animation.core.Animatable(0f) }
            LaunchedEffect(state.drawer) {
                t.animateTo(if (state.drawer != null) 1f else 0f, androidx.compose.animation.core.tween((com.chencohen.ptt.talk.live.DrawerMorph.MS * kotlin.math.abs((if (state.drawer != null) 1f else 0f) - t.value)).toInt(), easing = androidx.compose.animation.core.LinearEasing))
                if (state.drawer == null) shown = null
            }
            shown?.let { user ->
                // A touch outside the drawer closes it and goes no further (QuickReply.outsideEats, 2026-12-20, hen:
                // "tapping outside the chat will hide the chat without passing the tap").
                if (state.drawer != null && com.chencohen.ptt.messaging.QuickReply.outsideEats("", talking = false)) Box(
                    Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { state.drawer = null } }.testTag("lab-drawer-outside"),
                )
                // The pill's resting frame: the call's at the top, centred under the status bar.
                val pill = com.chencohen.ptt.talk.live.LiveRect(maxWidth.value / 2 - 55f, top.value + 8f, 110f, 44f, 0f)
                val m = com.chencohen.ptt.talk.live.DrawerMorph.ease(t.value)
                var frame by remember { mutableStateOf<com.chencohen.ptt.talk.live.LiveRect?>(null) }
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        val f = frame ?: return@graphicsLayer
                        val r = com.chencohen.ptt.talk.live.DrawerMorph.surface(m, pill, f)
                        val c = com.chencohen.ptt.talk.live.DrawerMorph.corner(m, pill.h / 2)
                        clip = true
                        shape = androidx.compose.foundation.shape.GenericShape { _, _ ->
                            addRoundRect(androidx.compose.ui.geometry.RoundRect(r.x * density, r.y * density, (r.x + r.w) * density, (r.y + r.h) * density, androidx.compose.ui.geometry.CornerRadius(c * density)))
                        }
                    }.testTag("lab-drawer-morph"),
                ) {
                    Box(Modifier.fillMaxSize()) {
                        PretendDrawer(state, user, content = com.chencohen.ptt.talk.live.DrawerMorph.content(m)) { r -> frame = r }
                    }
                }
            }
        }
    }
}

/**
 * The floating chat's drawer as a tap on the pill or the chip opens it (QuickReplyWindow): the chat's last words, its
 * text box, and the bottom row Silence, Push (its full 60 dp), Hang up. Pretend: Push and Hang up just close it.
 */
@Composable
private fun BoxScope.PretendDrawer(state: LabState, user: String, content: Float = 1f, onFrame: (com.chencohen.ptt.talk.live.LiveRect) -> Unit = {}) {
    val p = state.person(user)
    val plan = state.plan()
    val mine = state.person(LabState.ME)
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .onGloballyPositioned { c ->
                val b = c.boundsInParent()
                onFrame(com.chencohen.ptt.talk.live.LiveRect(b.left / density, b.top / density, b.width / density, b.height / density, 0f))
            }
            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(LibraryColors.Raised).padding(16.dp).graphicsLayer { alpha = content }.testTag("lab-drawer"),
    ) {
        // The header is one grey pill (2026-12-20: hen chose C, then A of docs/screens/mocks/floating-header-call): the
        // face, the name and "· online" (only with nobody hands-free, CallCard.headerStatus) at its start, the one-to-one
        // contact's face ringed while they are hands-free on voice (CallCard.headerContact); the time and the other
        // ringed faces at its far end (CallCard.headerFaces); with a camera on it grows into a card holding the tiles
        // (CallCard.headerVideos). A tap on the far end or a tile opens full screen.
        val open = { if (plan.call) { state.drawer = null; state.full = true } }
        val contact = if (state.group) null else "dana"
        val ringed = CallCard.headerContact(plan, contact) != null
        val videos = CallCard.headerVideos(plan)
        val name = if (p.mine) state.callChatName else p.name
        @Composable fun face(who: LabPerson, ring: Boolean) = Box(
            Modifier.size(if (ring) 34.dp else 24.dp).clip(CircleShape).background(hueOf(who))
                .then(if (ring) Modifier.border(2.dp, LibraryColors.Accent, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) { Text(who.name.take(1), color = Color.White, style = LibraryType.Small) }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(if (videos.isEmpty()) 22.dp else 24.dp)).background(LibraryColors.Background)
                .testTag("lab-drawer-header-pill"),
        ) {
            Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    face(if (contact != null) state.person(contact) else state.person("noa").copy(name = name), ringed)
                    Text(
                        name, color = LibraryColors.OnBackground, style = LibraryType.RowTitle,
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp).weight(1f, fill = false),
                    )
                    if (CallCard.headerStatus(plan)) Text(" · online", color = LibraryColors.Accent, style = LibraryType.Small)
                }
                if (plan.tiles.isNotEmpty()) Row(
                    Modifier.padding(start = 8.dp).clickable { open() }.testTag("lab-drawer-call"),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(if (plan.call) "☎ 0:42" else "0:07", color = LibraryColors.OnBackground, style = LibraryType.Small, modifier = Modifier.padding(horizontal = 4.dp))
                    CallCard.headerFaces(plan, contact).forEach { t -> face(state.person(t.user), true) }
                }
                // The way to full screen (2026-12-20, hen chose A of docs/screens/mocks/floating-full-screen): a round
                // expand button, the far end's last item while a call is on; only here, not on the videos.
                if (plan.tiles.isNotEmpty()) Box(
                    Modifier.padding(start = 8.dp).size(30.dp).clip(CircleShape)
                        .background(if (LibraryColors.Background.luminance() > 0.5f) Color(0xFFD2D0D6) else Color(0xFF3A3F44))
                        .clickable { open() }.testTag("lab-drawer-expand"),
                    contentAlignment = Alignment.Center,
                ) { androidx.compose.material3.Icon(com.chencohen.ptt.ui.style.LibraryIcons.Expand, null, tint = LibraryColors.OnBackground, modifier = Modifier.size(16.dp)) }
            }
            if (videos.isNotEmpty()) Row(
                Modifier.align(Alignment.CenterHorizontally).padding(bottom = 6.dp).clickable { open() }.testTag("lab-drawer-call-card"),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                videos.forEach { t ->
                    val who = state.person(t.user)
                    Box(Modifier.size(84.dp, 112.dp).clip(RoundedCornerShape(12.dp)).background(hueOf(who)), contentAlignment = Alignment.BottomCenter) {
                        Text(who.name, color = Color.White, style = LibraryType.Tiny, modifier = Modifier.padding(4.dp))
                    }
                }
            }
        }
        Text("…", color = LibraryColors.Muted, style = LibraryType.Body, modifier = Modifier.padding(vertical = 12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            com.chencohen.ptt.ui.contacts.SilenceButton(40.dp, state.silenced, "lab-drawer-silence") { state.silenced = !state.silenced }
            Box(Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(22.dp)).background(LibraryColors.Background))
            // Push with two halves (PushHalves; 2026-12-21, hen): the camera left, the lock right; while I'm hands-free a
            // tap on the camera switches my way between voice and video, and the capsule is teal while my camera is on.
            val H = com.chencohen.ptt.talk.live.PushHalves
            val look = H.of(
                handsFree = mine.way == CallCard.Way.VOICE || mine.way == CallCard.Way.VIDEO,
                mine = when (mine.way) {
                    CallCard.Way.VOICE -> com.chencohen.ptt.talk.live.MuteGesture.Target.CAMERA_ON
                    CallCard.Way.VIDEO -> com.chencohen.ptt.talk.live.MuteGesture.Target.CAMERA_OFF
                    else -> null
                },
                silenced = state.silenced,
                cantHear = false,
            )
            Box(
                Modifier.size((60 + 2 * H.HALF_DP).dp, (60 - 2 * H.INSET_DP).dp).clip(CircleShape)
                    .background(if (look.teal) LibraryColors.Accent else LibraryColors.Background)
                    .testTag("lab-drawer-halves"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (look.left == com.chencohen.ptt.talk.live.PushHalves.Left.CAMERA_OFF) "🚫" else "🎥",
                    modifier = Modifier.align(Alignment.CenterStart).then(Modifier.size(H.HALF_DP.dp, 44.dp)).clickable {
                        when (H.tapLeft(look)) {
                            com.chencohen.ptt.talk.live.PushHalves.Tap.CAMERA_ON -> state.set(LabState.ME, CallCard.Way.VIDEO)
                            com.chencohen.ptt.talk.live.PushHalves.Tap.CAMERA_OFF -> state.set(LabState.ME, CallCard.Way.VOICE)
                            else -> Unit
                        }
                    }.padding(start = 10.dp).testTag("lab-drawer-half-left-${look.left.name.lowercase()}"),
                )
                Text(
                    if (look.right == com.chencohen.ptt.talk.live.PushHalves.Right.BELL) "🔔" else "🔒",
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 10.dp).testTag("lab-drawer-half-right-${look.right.name.lowercase()}"),
                )
                Box(
                    Modifier.size(60.dp).clip(CircleShape).background(LibraryColors.Accent).clickable { if (mine.way == CallCard.Way.VOICE || mine.way == CallCard.Way.VIDEO) state.set(LabState.ME, CallCard.Way.OFF) else state.drawer = null }.testTag("lab-drawer-push"),
                    contentAlignment = Alignment.Center,
                ) { Text("Push", color = Color.White, style = LibraryType.Tiny) }
            }
            // Hang up whenever anything hands-free is live here, my run alone too (HangUps.inDrawer); else only a close.
            if (plan.kind != CallCard.Kind.NONE) Box(
                Modifier.size(44.dp).clip(CircleShape).background(Color(0xFFE9504F)).clickable { state.hangUp(); state.drawer = null }.testTag("lab-drawer-hangup"),
                contentAlignment = Alignment.Center,
            ) { Text("☎", color = Color.White) }
            else Box(
                Modifier.size(44.dp).clip(CircleShape).background(LibraryColors.Background).clickable { state.drawer = null }.testTag("lab-drawer-close"),
                contentAlignment = Alignment.Center,
            ) { Text("✕", color = LibraryColors.OnBackground) }
        }
    }
}

/**
 * The floating bar as one round face (FaceBar, mock B3): the chat's face is Push, "···" opens Silence, Chat and Hang
 * up. On the side it rests mid-height on the end edge, at the bottom over the navigation bar, at the top in the centre;
 * there, with a call on, it is a row under the call (Push's face, Silence, Chat, Hang up), as one capsule with it.
 */
@Composable
private fun FloatingBar(state: LabState, plan: CallCard.Plan, hangUp: (() -> Unit)?, w: Float, h: Float, statusBar: Float) {
    val ms = if (state.slow) 1200 else 300
    val me = state.person(LabState.ME)
    val mineFree = me.way == Way.VOICE || me.way == Way.VIDEO
    val now = System.currentTimeMillis()
    @Suppress("UNUSED_VARIABLE") val tick = state.menuTick
    // A voice coming in: someone else in the chat holding Push (a call's voices keep it out as the call).
    val incoming = state.chatPeople.any { !it.mine && it.way == Way.PUSH }
    androidx.compose.runtime.LaunchedEffect(incoming) {
        state.faceMenu.voice(incoming, System.currentTimeMillis())
        state.menuTick++
    }
    val call = plan.call
    val menuOut = state.faceMenu.shown(now, call)
    androidx.compose.runtime.LaunchedEffect(state.menuTick, incoming, call) {
        val wait = state.faceMenu.nextLook(System.currentTimeMillis()) ?: return@LaunchedEffect
        kotlinx.coroutines.delay(wait)
        state.menuTick++
    }
    val edge = when (state.barDock) {
        LabDock.SIDE -> com.chencohen.ptt.talk.live.DockEdge.RIGHT
        LabDock.BOTTOM -> com.chencohen.ptt.talk.live.DockEdge.BOTTOM
        LabDock.TOP -> com.chencohen.ptt.talk.live.DockEdge.TOP
    }
    val faceX = when (edge) {
        com.chencohen.ptt.talk.live.DockEdge.RIGHT -> w - 6f - FaceBar.Moon.G_DP - FaceBar.FACE_DP / 2
        else -> w / 2
    }
    val faceY = when (edge) {
        com.chencohen.ptt.talk.live.DockEdge.RIGHT -> h * 0.45f
        com.chencohen.ptt.talk.live.DockEdge.BOTTOM -> h - 24f - FaceBar.Moon.D_DP - FaceBar.Moon.G_DP - FaceBar.FACE_DP / 2
        else -> statusBar + 4f + FaceBar.Moon.G_DP + FaceBar.FACE_DP / 2
    }
    val grow = FaceBar.grow(edge, faceY, h)
    val look = FaceBar.look(
        handsFree = mineFree, call = call && mineFree, cantHear = false, silenced = state.silenced,
        menu = menuOut, grow = grow, hangUp = hangUp != null,
    )
    val chatFace: @Composable () -> Unit = {
        val dana = state.person("dana")
        Box(Modifier.fillMaxSize().background(if (state.group) Color(0xFF3A6EA5) else hueOf(dana)), contentAlignment = Alignment.Center) {
            Text(if (state.group) "F" else "D", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
    }
    val faceGesture = Modifier.labPush(state)
    val more: () -> Unit = { state.faceMenu.tapMore(state.faceMenu.shown(System.currentTimeMillis(), call), System.currentTimeMillis()); state.menuTick++; Unit }
    val silence: () -> Unit = { state.silenced = !state.silenced; state.faceMenu.tapElsewhere(); state.menuTick++; Unit }
    val chat: () -> Unit = { state.faceMenu.tapElsewhere(); state.menuTick++; state.screen = LabScreen.CALL_CHAT; Unit }
    val hang: () -> Unit = { hangUp?.invoke(); state.faceMenu.tapElsewhere(); state.menuTick++; Unit }
    // A tap anywhere else folds the menu.
    if (menuOut && !call && edge != com.chencohen.ptt.talk.live.DockEdge.TOP) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { state.faceMenu.tapElsewhere(); state.menuTick++ } })
    }
    if (edge == com.chencohen.ptt.talk.live.DockEdge.TOP) {
        // At the top a call doesn't keep the menu out (the capsule holds the call): "⋮" opens it, as the app's.
        val topOut = state.faceMenu.shown(now, false)
        if (topOut) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { state.faceMenu.tapElsewhere(); state.menuTick++ } })
        val topMore: () -> Unit = { state.faceMenu.tapMore(state.faceMenu.shown(System.currentTimeMillis(), false), System.currentTimeMillis()); state.menuTick++; Unit }
        TopCapsule(state, look.copy(menu = topOut), chatFace, faceGesture, topMore, silence, chat, hang, ms, w, statusBar, topOut)
        return
    }
    val spec = tween<Float>(ms, easing = FastOutSlowInEasing)
    val open by animateFloatAsState(if (menuOut) 1f else 0f, spec, label = "menu")
    // The capsule's top left: the face fixed, the capsule growing away from it.
    val left = faceX - FaceBar.Moon.G_DP - FaceBar.FACE_DP / 2
    val topY = when (grow) {
        FaceBar.Grow.UP -> faceY - FaceBar.Moon.G_DP - FaceBar.FACE_DP / 2 - FaceBar.MENU_DP * open
        else -> faceY - FaceBar.Moon.G_DP - FaceBar.FACE_DP / 2
    }
    // At the top the folded capsule (face and "···") is centred; opened, its row grows down and to the end.
    val x = if (grow == FaceBar.Grow.ROW) (w - (FaceBar.Moon.G_DP * 2 + FaceBar.FACE_DP + FaceBar.Moon.D_DP)) / 2 else left
    val lift = state.barLift
    FaceBarCapsule(
        look, chatFace, faceGesture, more, silence, chat, hang, ms,
        Modifier.offset((x + (lift?.first ?: 0f)).dp, (topY + (lift?.second ?: 0f)).dp)
            .graphicsLayer { val k = if (lift != null) 1.06f else 1f; scaleX = k; scaleY = k }
            .labMove(state, edge) { dropY -> faceY + dropY }
            .testTag("lab-floating-bar"),
    )
}

/**
 * Docked at the top: one capsule with the call (FaceBarMergedTop, MergedCard's face bar mode), as the floating
 * window's merged card. Dana's face is Push; my face while I'm hands-free and each other one in the chat who is
 * hands-free or holding Push follow it, then the call's time and "⋮"; videos above. The call's own pill isn't drawn
 * here (CallLayer leaves the outside to this capsule at the top).
 */
@Composable
private fun TopCapsule(
    state: LabState, look: FaceBar.Look, chatFace: @Composable () -> Unit, faceGesture: Modifier,
    more: () -> Unit, silence: () -> Unit, chat: () -> Unit, hang: () -> Unit, ms: Int, w: Float, statusBar: Float, menuOut: Boolean,
) {
    val dana = state.person("dana")
    val me = state.person(LabState.ME)
    fun side(way: Way, mine: Boolean) = when (way) {
        Way.VIDEO -> com.chencohen.ptt.talk.live.SideState.VIDEO
        Way.VOICE -> com.chencohen.ptt.talk.live.SideState.HANDS_FREE
        Way.PUSH -> if (mine) com.chencohen.ptt.talk.live.SideState.HOLD else com.chencohen.ptt.talk.live.SideState.QUIET
        Way.OFF -> com.chencohen.ptt.talk.live.SideState.QUIET
    }
    // In a group the face is the group's: everyone else in the call is a face in the row.
    val her = if (state.group) com.chencohen.ptt.talk.live.SideState.QUIET else side(dana.way, false)
    val mine = side(me.way, true)
    val others = state.chatPeople.filter { !it.mine && (state.group || it.user != "dana") && it.way != Way.OFF && it.way != Way.VIDEO }
    val faces = listOfNotNull(me.takeIf { it.way == Way.VOICE }) + others
    val free = state.chatPeople.filter { it.way == Way.VOICE || it.way == Way.VIDEO }
    val clock = free.isNotEmpty()
    val target = com.chencohen.ptt.talk.live.MergedCard.layout(
        com.chencohen.ptt.talk.live.MergedInput(
            her, mine, false, 0f, w, 800f, faceMenu = menuOut, callFaces = faces.size, clock = clock,
        ),
    )
    // The call's time, ticking.
    var now by androidx.compose.runtime.remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.LaunchedEffect(clock) {
        while (clock) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) }
    }
    val since = free.minOfOrNull { it.since }
    val time = since?.let { val s = ((now - it) / 1000).coerceAtLeast(0); "%d:%02d".format(s / 60, s % 60) }
    val tile: @Composable (LabPerson) -> Unit = { p ->
        Box(Modifier.fillMaxSize().background(hueOf(p).copy(alpha = 0.85f)), contentAlignment = Alignment.BottomStart) {
            Text(if (p.mine) "You" else p.name, color = Color.White, style = LibraryType.Tiny, modifier = Modifier.padding(8.dp))
        }
    }
    com.chencohen.ptt.ui.live.FaceBarMergedTop(
        target, w / 2, statusBar + 8f, look, chatFace, faceGesture,
        calls = faces.map { p ->
            hueOf(p) to @Composable {
                Box(Modifier.fillMaxSize().background(hueOf(p)), contentAlignment = Alignment.Center) {
                    Text(if (p.mine) "Y" else p.name.first().toString(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        },
        time = time,
        hers = { tile(dana) }, mine = { tile(me) },
        onMore = more, onSilence = silence, onChat = chat, onHangUp = hang, ms = ms, tag = "lab-floating-bar",
        lift = state.barLift,
        cardGesture = Modifier.labMove(state, com.chencohen.ptt.talk.live.DockEdge.TOP) { dy -> statusBar + 8f + 32f + dy },
    )
}

/**
 * The lab's bar moves as the app's (BarTouch, notifications.md "Moving the bar"): a long press on anything but the
 * face lifts it (grown a little, a haptic tick), a drag moves it, let go it docks at the nearest place (the top,
 * a side, the bottom: by [faceYAfter], the face's height in dp after a drop [dy] dp down); let go unmoved, it stays.
 * A plain drag does nothing; a menu button under a long press gets no click.
 */
fun Modifier.labMove(state: LabState, edge: com.chencohen.ptt.talk.live.DockEdge, faceYAfter: (Float) -> Float): Modifier = composed {
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val h = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.toFloat()
    pointerInput(edge) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Final)
            if (state.faceDownAt == down.uptimeMillis) return@awaitEachGesture
            // A finger on the bar: a menu opened by hand waits its 5 s again.
            state.faceMenu.touched(System.currentTimeMillis())
            state.menuTick++
            val touch = com.chencohen.ptt.talk.live.BarTouch(viewConfiguration.touchSlop / density)
            touch.down(down.uptimeMillis, edge, false, com.chencohen.ptt.talk.live.BarSpot.BUTTON, canLift = true)
            var lifted = false
            fun act(steps: List<com.chencohen.ptt.talk.live.BarTouch.Step>) {
                for (step in steps) when (step) {
                    com.chencohen.ptt.talk.live.BarTouch.Step.Lift -> {
                        lifted = true
                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                        state.barLift = 0f to 0f
                    }
                    is com.chencohen.ptt.talk.live.BarTouch.Step.Move -> state.barLift = step.dx to step.dy
                    is com.chencohen.ptt.talk.live.BarTouch.Step.DropMove -> {
                        val dy = state.barLift?.second ?: 0f
                        state.barLift = null
                        if (!step.cancelled) {
                            val y = faceYAfter(dy)
                            state.barDock = when {
                                y < h * 0.22f -> LabDock.TOP
                                y > h * 0.78f -> LabDock.BOTTOM
                                else -> LabDock.SIDE
                            }
                        }
                    }
                    else -> Unit
                }
            }
            var nowMs = down.uptimeMillis
            while (true) {
                val event = if (!lifted && touch.longPressAt >= 0) {
                    withTimeoutOrNull((touch.longPressAt - nowMs).coerceAtLeast(1)) {
                        awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    }
                } else awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                if (event == null) {
                    act(touch.time(touch.longPressAt, true))
                    continue
                }
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                nowMs = change.uptimeMillis
                val dx = (change.position.x - down.position.x) / density
                val dy = (change.position.y - down.position.y) / density
                // Lifted, the bar has the touch: what is under the finger gets nothing more (no click).
                if (lifted) change.consume()
                if (!change.pressed) {
                    act(touch.up(dx, dy, false))
                    break
                }
                act(touch.move(dx, dy, true, false))
            }
            if (state.barLift != null) state.barLift = null
        }
    }
}
