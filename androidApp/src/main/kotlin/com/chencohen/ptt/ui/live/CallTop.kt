package com.chencohen.ptt.ui.live

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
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
import com.chencohen.ptt.talk.live.PillPush
import com.chencohen.ptt.talk.live.VideoView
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
 * Where the hands-free call sits on the screen showing now, and the room it takes there (2026-12-09, hen: the lab's
 * call in the app; docs/screens/calls.md, "The call at the top"). Each screen with a header tells its header's bottom
 * ([chatLine] the open chat's, [homeLine] the Talk home screen's: dp from the window's top); the call says how far it
 * hangs under it ([room]), and the screen's list starts that much lower.
 */
internal object CallTopRoom {
    var chatLine by mutableStateOf<Float?>(null)
    var homeLine by mutableStateOf<Float?>(null)

    /** The chat whose call (or held push) the call at the top draws now: its chat's own live row draws nothing. */
    var chat by mutableStateOf<String?>(null)

    /** How far the call hangs under the header now (dp, 0 when none), for the screen's content to start under it. */
    var room by mutableStateOf(0f)

    /** Where my small window was left in full screen (CallCard.smallFraction), kept while the app runs. */
    var mineAt by mutableStateOf<Pair<Float, Float>?>(null)
}

/**
 * The hands-free call at the top of every screen of the app, and the full call screen it grows into (2026-12-09, hen:
 * "build this up for the real app"): [live]'s people placed by CallCard (CallOfLive), each a face, a video tile or a
 * push-only pill, moved in one 300 ms move (CallMotion), under the header at [line] (dp). A tap on the pill or card
 * opens full screen ([onOpen]), if it is a call. [full]: grown to the whole screen, one solid bar (the chevron
 * [onClose], the name and time, Mute and Camera ([setOpen]), Hang up [onHangUp]), a tap on the videos hiding or showing
 * the bar, my video the small window dragged anywhere.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CallTop(
    chat: String,
    live: ChatLive,
    title: String,
    nameOf: (String) -> String,
    line: Float,
    full: Boolean,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    onHangUp: () -> Unit,
    setOpen: (microphone: Boolean, camera: Boolean) -> Unit,
    /**
     * Drawn in the floating window over other apps (FloatingCall), not in the app: no room is made under it, the
     * system bars stay as they are, and where it rests now and goes next is said ([inWindow], dp on the screen), for
     * the window to take only that much of the screen.
     */
    inWindow: ((left: Float, top: Float, right: Float, bottom: Float) -> Unit)? = null,
    /** Over other apps without the floating bar ([FloatingPush]); null: in the app, or with the bar. */
    floating: FloatingPush? = null,
    // One person alone hands-free (my run too) opens full screen as a call does: the floating chat's drawer, where a
    // tap on the call there is the way to full screen (2026-12-20, FloatingView.callTap).
    opensAlone: Boolean = false,
    // The room it takes under [line] (dp, moving with it), for a layout that keeps a row for it (the floating chat's
    // drawer, 2026-12-20, hen: "the pill should feel embedded in the ui").
    onRoom: ((Float) -> Unit)? = null,
    // In the floating chat's header pill (2026-12-20, hen chose C, then A of docs/screens/mocks/floating-header-call):
    // the time and the ringed faces at the line's far end, the contact's ring on their face at its start, the videos
    // under the line (CallCard.placeInHeader); [onPill] gets the width the far end keeps (dp, moving with it; 0: none)
    // and whether the contact's face at the start is drawn here, ringed; [onRoom] how far the pill grows for videos.
    header: CallCard.HeaderLine? = null,
    onPill: ((Float, Boolean) -> Unit)? = null,
    // The pill <-> drawer move (DrawerMorph, 2026-12-20): [startFrom] the items' first looks (the window over other
    // apps, back from the drawer: from where the drawer left them); [morph] the pill's looks and the move's eased t,
    // the items between the two on the drawer's own clock (mixLooks); [onLooks] each frame's looks (the window over
    // other apps tells the drawer where its pill rests).
    startFrom: Map<String, CallLook>? = null,
    morph: Pair<Map<String, CallLook>, Float>? = null,
    onLooks: ((Map<String, CallLook>) -> Unit)? = null,
    tag: String = "call",
) {
    // Their renewals' gaps held (CallHold), so the call doesn't shrink and grow back between two bursts.
    val hold = remember(chat) { CallHold() }
    var holdTick by remember(chat) { androidx.compose.runtime.mutableIntStateOf(0) }
    // Without the bar, their push in a chat I silenced keeps its pill (Silence lit on it: RowItem.silenced), and their
    // voice that ended is the chip in its place (FloatChip).
    val shownLive = if (floating != null && live.muted && live.silenced.isNotEmpty()) live.copy(talkers = live.everyone) else live
    // Its Push is held by a finger here (FloatingPush.onHold): the pill and its Push stay under it whatever else changes.
    var holding by remember(chat) { mutableStateOf(false) }
    val chipKept = remember(chat) { arrayOfNulls<com.chencohen.ptt.talk.live.ChipItem>(1) }
    val chipNow = floating?.chip?.takeIf { it.chat == chat }?.also { chipKept[0] = it }
        ?: chipKept[0]?.takeIf { floating != null && holding }?.copy(holding = true)
    val livePeople = CallOfLive.people(shownLive)
    if (!holding && livePeople.any { !it.mine }) chipKept[0] = null
    // My held answer is said on its Push (its glow and time), not by a pill of mine beside theirs.
    val answering = chipNow != null && livePeople.none { it.handsFree }
    val chip = chipNow?.takeIf { answering && livePeople.none { !it.mine } }
    val people = if (chip != null) listOf(CallCard.Person(chip.user, CallCard.Way.PUSH, chip.since))
        else if (answering && holding) livePeople.filter { !it.mine } else livePeople
    @Suppress("UNUSED_EXPRESSION") holdTick
    // Not someone who hung up (by them, or by me: "" is mine) or said they stopped: as in the UI lab, they leave at once.
    val held = hold.people(people, System.currentTimeMillis()) { u -> com.chencohen.ptt.talk.live.CallChatKeep.leftAt(live, u) }
    // Its time over, swiped up, or my hands-free started from it: it leaves as it was, grey with its ■, not as if they
    // talked again.
    val chipDrawn = chip ?: chipKept[0]?.takeIf { floating != null && livePeople.all { it.mine } }
    // My hands-free from their pill was stopped: what still leaves of it stays where it stood, its capsule with it
    // (its tile hopped up to the call's usual place as it faded).
    val runWas = remember(chat) { booleanArrayOf(false) }
    if (floating?.run == true) runWas[0] = true else if (held.isEmpty() || held.any { !it.mine }) runWas[0] = false
    val runGoing = floating != null && !floating.run && runWas[0]
    val plan = CallCard.plan(held)
    // Looked at again once what is held would be let go.
    LaunchedEffect(held.size != people.size, holdTick) { if (held.size != people.size) { kotlinx.coroutines.delay(CallHold.HOLD_MS + 100); holdTick++ } }
    // The call's time; kept once its end clears it (no 0:00 flash before the call-ended pill, or as the pill
    // leaves).
    val sinceKept = remember(chat) { longArrayOf(0L) }
    val since = CallOfLive.since(live)?.also { sinceKept[0] = it } ?: sinceKept[0].takeIf { it > 0L } ?: System.currentTimeMillis()
    // They ended the call I was in (CallEnded; 2026-12-09, hen: the call-ended pill on the new pill, every screen): the
    // call narrows to my face with a crossed microphone where the time was, the others leaving sideways, then it leaves
    // up past the top after CallEnded.SHOW_MS or at a tap.
    val end = CallEnded.drawn(live, System.currentTimeMillis())
    // Its time counts from when it is first drawn here (CallEnded.LATE_MS: the end can reach the screen late).
    val endSeen = remember(chat, end?.at) { System.currentTimeMillis() }
    var endTapped by remember(chat, end?.at) { androidx.compose.runtime.mutableLongStateOf(0L) }
    val awayAt = end?.let { e -> endTapped.takeIf { it > 0L } ?: minOf(endSeen + CallEnded.SHOW_MS, e.at + CallEnded.SHOW_MS + CallEnded.LATE_MS) }
    var endTick by remember(chat) { androidx.compose.runtime.mutableIntStateOf(0) }
    @Suppress("UNUSED_EXPRESSION") endTick
    LaunchedEffect(awayAt) {
        val at = awayAt ?: return@LaunchedEffect
        kotlinx.coroutines.delay((at - System.currentTimeMillis()).coerceAtLeast(0L))
        endTick++
        kotlinx.coroutines.delay(CallEnded.LEAVE_MS + 50)
        endTick++
    }
    val endNow = System.currentTimeMillis()
    val endAway = awayAt != null && endNow >= awayAt
    // Left up: nothing of it any more.
    val endGone = awayAt != null && endNow >= awayAt + CallEnded.LEAVE_MS
    // Where the call last was with me in it: where its ended pill starts.
    val lastWithMe = remember(chat) { arrayOfNulls<CallCard.Placement>(1) }
    var ui by remember(chat) { mutableStateOf(true) }
    LaunchedEffect(full) { if (full) ui = true }
    val lastMine = remember(chat) { arrayOfNulls<ChatLive>(1) }
    var dragAt by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    val motion = remember { CallMotion(if (inWindow == null) "app" else "window") }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding().value
        val bottom = if (full) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().value else 0f
        val screen = CallCard.Screen(maxWidth.value, maxHeight.value, top, line, rtl, bottom)
        // The ear switch (2026-12-31, hen; EarWatch), only on the call it is for.
        val earSwitch by com.chencohen.ptt.EarWatch.switch.collectAsStateWithLifecycle()
        val ear = earSwitch?.takeIf { it.chat == chat && plan.call }
        // As last shown while it leaves.
        val earLast = remember(chat) { booleanArrayOf(false) }
        if (ear != null) earLast[0] = ear.kept
        val placed = if (header != null && !full) CallCard.placeInHeader(plan, screen, header, ear = ear != null)
            else CallCard.place(plan, screen, full, ui, CallTopRoom.mineAt, allowAlone = true, ear = ear != null)
        if (end == null && CallOfLive.ME in placed.tiles) lastWithMe[0] = placed
        val ending = end?.takeIf { !endGone }?.let { lastWithMe[0] }?.let { CallCard.ended(it, CallOfLive.ME, screen) }?.let { if (endAway) it.away() else it }
        val target = FloatingPush.targets(CallMotion.targets(placed, ending, CallOfLive.ME), plan, floating, floating?.run == true || runGoing, chip?.user, holding, screen)
        if (startFrom != null && motion.from.isEmpty() && motion.to.isEmpty()) {
            motion.from = startFrom
            motion.to = startFrom
        }
        val morphing = morph != null
        LaunchedEffect(target, morphing) {
            // During the drawer's move the items are on its clock; its own moves resume from their places after.
            if (morphing) { motion.from = target; motion.to = target } else motion.go(target, com.chencohen.ptt.talk.live.DrawerMorph.MS)
        }
        // Who can't hear my push (ChatLive.unheard; 2026-12-28, hen's B): as last said while my pill leaves, so its ring
        // doesn't turn solid on the way out. In a group a row of small faces under mine; where it has no place (full
        // screen, the floating chat's header, my run from their pill) the crossed bell on my face, as in a one-to-one chat.
        if (live.mine != null) lastMine[0] = live
        val told = lastMine[0]?.takeIf { it.chat == chat }
        val meAt = placed.pushers[CallOfLive.ME] ?: placed.tiles[CallOfLive.ME]
        val rowFits = com.chencohen.ptt.messaging.Group.idOf(chat) != null && !placed.full && header == null && floating?.run != true && !runGoing
        val unheardAt = if (rowFits && ending == null && live.unheard.isNotEmpty() && meAt != null) CallCard.unheardRow(placed, meAt, live.unheard.size, screen) else null
        dragAt?.let { (x, y) -> motion.pin(CallMotion.person(CallOfLive.ME), CallLook(x, y, CallCard.SMALL_W, CallCard.SMALL_H, CallCard.TILE_CORNER, 1f, 1f, 1f)) }
        val fullT by animateFloatAsState(if (placed.full) 1f else 0f, tween(300, easing = FastOutSlowInEasing), label = "full")
        // The room the call takes under the header, for the screen under it (none in full screen).
        val room = if (ending != null) (if (endAway) 0f else ending.shell.bottom - line + 8f)
            else if (placed.full) 0f else listOfNotNull(placed.shell, placed.ear, unheardAt, *placed.pushers.values.toTypedArray()).maxOfOrNull { it.bottom }?.let { it - line + 8f } ?: 0f
        val headerRoom = if (header == null) room else if (ending != null) 0f else CallCard.headerRow(placed)
        val roomNow by animateFloatAsState(headerRoom.coerceAtLeast(0f), tween(300, easing = FastOutSlowInEasing), label = "room")
        if (onRoom != null) SideEffect { onRoom(roomNow) }
        if (header != null && onPill != null) {
            val endW = if (ending != null) 0f else CallCard.headerEnd(placed, header)
            val pillNow by animateFloatAsState(endW, tween(300, easing = FastOutSlowInEasing), label = "pill")
            // Their face at the start is ringed (drawn here) only on voice: on camera they are a tile (mark 1) under the line.
            val ringed = ending == null && header.contact?.let { placed.tiles[it]?.mark == 0f } == true
            SideEffect { onPill(pillNow, ringed) }
        }
        if (inWindow == null) {
            SideEffect { CallTopRoom.room = roomNow }
            DisposableEffect(Unit) { onDispose { CallTopRoom.room = 0f } }
            FullWindow(full)
        } else {
            // What the window must hold: the call where it rests now and where it goes, a margin for the shadow.
            val all = if (ending != null) listOf(ending.shell, ending.copy().away().shell)
                // My hands-free started from their pill: the call stands around the capsule (PillPush.shift).
                else if (floating?.run == true || runGoing) target.values.map { it.rect().let { r -> r.copy(h = r.h + 6f) } }
                else listOfNotNull(placed.shell, placed.more, placed.ear, unheardAt, *placed.pushers.values.toTypedArray(), target[FloatingPush.SILENCE]?.rect(),
                    // Push's glow and my time under it: the window keeps their room, so it never changes under the finger.
                    target[FloatingPush.PUSH]?.rect()?.let { it.copy(x = it.x - 6f, y = it.y - 6f, w = it.w + 12f, h = it.h + 12f + FloatingPush.TIME_DP) })
            if (all.isNotEmpty()) SideEffect {
                // In Hebrew the frames are drawn mirrored (Modifier.at): the window's sides are the screen's own.
                val from = all.minOf { it.x } - 12f
                val to = all.maxOf { it.x + it.w } + 12f
                inWindow(if (rtl) screen.width - to else from, all.minOf { it.y } - 12f, if (rtl) screen.width - from else to, all.maxOf { it.bottom } + 12f)
            }
        }

        val looks = morph?.let { (pill, t) -> mixLooks(pill, target, t) } ?: motion.now()
        if (onLooks != null) SideEffect { onLooks(looks) }
        // Each one's ring in their bubbles' colour in this chat, on every screen and over other apps alike (2026-12-10,
        // hen: "my ring color should be my bubble color in chat, also for all other members"): PillRings, the chat's
        // own colours and the group's member hues, not the screen's palette (only the chat itself provides those).
        val rings = callRings(chat)
        val arriving by com.chencohen.ptt.talk.LiveTalkVideo.arriving.collectAsStateWithLifecycle()
        val local by com.chencohen.ptt.talk.LiveTalkVideo.local.collectAsStateWithLifecycle()
        val mic by voiceLevel(true)
        val heard by voiceLevel(false)
        val me = youLabel(live.mine?.urgent == true)
        val microphone = FullScreen.microphone(live)
        val camera = FullScreen.camera(live)
        // How each one's video shows in full screen (VideoView: Face, Fill, Fit), kept per person; and the last of
        // Face or Fill, for a double tap back from Fit.
        val context = LocalContext.current
        val prefs = remember { context.getSharedPreferences("call_view", android.content.Context.MODE_PRIVATE) }
        val modes = remember { androidx.compose.runtime.mutableStateMapOf<String, VideoView.Mode>() }
        fun modeOf(user: String): VideoView.Mode = modes[user]
            ?: prefs.getString("hf_view_$user", null)?.let { n -> VideoView.Mode.entries.firstOrNull { it.name == n } } ?: VideoView.FIRST
        fun setMode(user: String, mode: VideoView.Mode) {
            val was = modeOf(user)
            if (was != VideoView.Mode.FIT) prefs.edit().putString("hf_fill_$user", was.name).apply()
            modes[user] = mode
            prefs.edit().putString("hf_view_$user", mode.name).apply()
        }
        fun lastFill(user: String): VideoView.Mode =
            prefs.getString("hf_fill_$user", null)?.let { n -> VideoView.Mode.entries.firstOrNull { it.name == n } } ?: VideoView.FIRST
        // The chips come and go with the bar (2026-12-12, hen: "when toggling ux the chips also hiding").
        val chipsShown by animateFloatAsState(if (placed.full && ui) 1f else 0f, tween(200), label = "chips")
        // What the others show of my video (RoomView): one line on my window, each one's when it is tapped.
        val ofMe by com.chencohen.ptt.talk.RoomViews.ofMe.collectAsStateWithLifecycle()
        var seenTick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
        LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1_000); seenTick++ } }
        @Suppress("UNUSED_EXPRESSION") seenTick
        val toldOfMe = com.chencohen.ptt.talk.RoomViews.inChat(chat, System.currentTimeMillis(), ofMe)
        var grown by remember(chat) { mutableStateOf(false) }
        LaunchedEffect(grown) { if (grown) { kotlinx.coroutines.delay(6_000); grown = false } }
        LaunchedEffect(placed.full) { if (!placed.full) grown = false }
        // Over other apps without the bar, my hands-free alone opens too (FloatingView.callTap: the floating chat's drawer,
        // whose Push and Hang up stop it, now that the bar's Stop is gone; 2026-12-19, "C, no bar").
        val opens = plan.call || ((floating != null || opensAlone) && plan.kind != CallCard.Kind.NONE)
        val shellTap: () -> Unit = {
            when {
                ending != null -> if (endTapped == 0L) endTapped = System.currentTimeMillis()
                full -> ui = !ui
                opens -> onOpen()
            }
        }
        UnheardFaces(unheardAt, live.unheard, "$tag-unheard")
        CallItems(
            looks, fullT, since, plan.call, placed.moreCount, shellEnabled = opens || ending != null, screen = screen,
            onShellTap = shellTap, tag = tag, earKept = earLast[0], onEar = { com.chencohen.ptt.EarWatch.tap(chat) },
            bar = { look ->
                CallBar(
                    look, fullT, screen.landscape, title, microphone, camera, onClose, onHangUp,
                    onMicrophone = { com.chencohen.ptt.calls.MicCamera.microphone(!microphone, camera).let { setOpen(it.mic, it.camera) } },
                    onCamera = { com.chencohen.ptt.calls.MicCamera.camera(!camera).let { setOpen(it.mic, it.camera) } },
                    ear = ear?.kept, onEar = { com.chencohen.ptt.EarWatch.tap(chat) },
                )
            },
        ) { user, look ->
                    val mine = user == CallOfLive.ME
                    val identity = live.talkers.lastOrNull { it.user == user }?.identity
                    val theirs = identity?.let { arriving[it] }
                    CallPerson(
                        user = user, mine = mine, name = if (mine) me else nameOf(user), look = look,
                        // They stopped: grey and still, with ChipBadge's ■ over it.
                        ring = if (user == chipDrawn?.user) chipTrack() else rings(mine, user.takeIf { !mine }),
                        level = if (mine) mic else if (user == chipDrawn?.user) 0f else if (look.ring > 0.5f || live.talkers.size <= 1) heard else heard * 0.6f,
                        dragged = mine && dragAt != null,
                        dashed = mine && told?.myRingDashed == true,
                        unheard = mine && !rowFits && told?.unheard?.isNotEmpty() == true,
                    ) { box ->
                        if (mine) {
                            val track = local
                            if (track != null) com.chencohen.ptt.ui.talk.LocalRoomVideo(track, box)
                            else com.chencohen.ptt.ui.talk.PushVideoPreview(box, cover = true)
                        } else if (theirs != null && identity != null) {
                            FramedVideo(chat, identity, theirs, if (placed.full) modeOf(user) else VideoView.Mode.FILL, box)
                        }
                    }
                    if (fullT > 0.01f && placed.names && (user in placed.strip || look.ring > 0.5f)) BandName(if (mine) me else nameOf(user), look, fullT * if (look.ring > 0.5f) 0.6f else 1f)
                    // A tap on a video is a tap on the call, as on the ground around it: the video is a view of its own
                    // that takes the touch, so the shell under it never saw it (2026-12-12, hen: "taping on video does
                    // not toggle the ui"; "tapping on floating chat pill will open the full screen, not only the
                    // timer"). Full screen: shows or hides the bar; the pill or card: opens full screen. My small
                    // window in full screen has its own touch (SmallWindowTouch).
                    // In full screen a double tap switches between Fit and Face or Fill, and the chip cycles them
                    // (VideoView; 2026-12-12, hen chose Fable's A).
                    if (look.video > 0.01f && !(mine && placed.full)) {
                        Box(
                            Modifier.at(look).testTag("call-video-tap-${user.ifEmpty { "me" }}").combinedClickable(
                                remember { MutableInteractionSource() }, null, enabled = opens || placed.full || ending != null,
                                onDoubleClick = if (placed.full && !mine) ({ setMode(user, VideoView.doubleTap(modeOf(user), lastFill(user))) }) else null,
                            ) { shellTap() },
                        ) {
                            if (!mine && placed.full && chipsShown > 0.01f && look.w > 60f) {
                                ViewChip(
                                    modeOf(user), words = look.w >= 200f, onTap = { if (ui) setMode(user, VideoView.next(modeOf(user))) },
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).graphicsLayer { alpha = chipsShown },
                                    tag = "call-view-${user}",
                                )
                            }
                        }
                    }
                    if (mine && placed.full && look.video > 0.5f) {
                        // One white line: what everybody sees of me (the rest dimmed).
                        SeenLines(toldOfMe, CallCard.SMALL_W / CallCard.SMALL_H, everyone = false, nameOf = { nameOf(com.chencohen.ptt.messaging.Identity.user(it)) },
                            colourOf = { rings(false, com.chencohen.ptt.messaging.Identity.user(it)) }, modifier = Modifier.at(look).clip(RoundedCornerShape(look.corner.dp)))
                    }
                    // Without the bar: a tap on a push pill (or the chip) opens the floating chat's drawer, a swipe up puts it away.
                    if (floating != null && look.ring > 0.5f && look.video < 0.01f) {
                        if (chipDrawn != null && user == chipDrawn.user) ChipBadge(chipDrawn, look)
                        Box(
                            Modifier.at(look).testTag(if (user == chip?.user) "call-chip" else "call-pill-tap-${user.ifEmpty { "me" }}")
                                .pointerInput(chat) { detectTapGestures { floating.onPill(chat) } }
                                .pointerInput(chat) {
                                    var dy = 0f
                                    detectVerticalDragGestures(
                                        onDragStart = { dy = 0f },
                                        onDragEnd = { if (dy < -24.dp.toPx()) floating.onAway(chat, user == chip?.user) },
                                    ) { _, d: Float -> dy += d }
                                },
                        )
                        if (user == chip?.user && floating.unread > 0) {
                            Text(
                                if (floating.unread > 99) "99+" else floating.unread.toString(), color = Color.White, fontSize = androidx.compose.ui.unit.TextUnit(10f, androidx.compose.ui.unit.TextUnitType.Sp),
                                fontWeight = FontWeight.Bold, maxLines = 1,
                                modifier = Modifier.offset((look.x + look.w - 12f).dp, (look.y - 4f).dp).graphicsLayer { alpha = look.alpha }
                                    .background(Color(0xFFE9504F), RoundedCornerShape(8.dp)).padding(horizontal = 4.dp).testTag("call-chip-unread"),
                            )
                        }
                    }
                    if (mine && placed.full && look.video > 0.5f && placed.area != null) {
                        SmallWindowTouch(look, placed.area!!, onTap = { grown = !grown }, drag = { dragAt = it }, left = { x, y ->
                            CallTopRoom.mineAt = CallCard.smallFraction(placed.area!!, x, y)
                            dragAt = null
                        })
                    }
        }
        // Without the bar: Silence at the end of their push pill, moving with it (FloatingPush.targets).
        if (floating != null) looks[FloatingPush.SILENCE]?.takeIf { it.alpha > 0.001f }?.let { l ->
            Box(Modifier.at(l).graphicsLayer { alpha = l.alpha }, contentAlignment = Alignment.Center) {
                com.chencohen.ptt.ui.contacts.SilenceButton(l.w.dp, floating.silenced, "call-pill-silence") { floating.onSilence(chat, !floating.silenced) }
            }
        }
        // They stopped: the app's Push with its halves in Silence's place (2026-12-22, hen; docs/screens/mocks/pill-push, B).
        if (floating != null) looks[FloatingPush.PUSH]?.takeIf { it.alpha > 0.001f }?.let { l ->
            ChipPush(chat, l, floating, runGoing || FloatingPush.PUSH !in target, holding, live.mine?.takeIf { it.live && !it.handsFree }?.since, mic) { holding = it }
        }
        // My window tapped: grown in place, each one's line in their colour with their name, who sees it all said under.
        // A tap, or 6 s, puts it back.
        val mineLook = looks[CallMotion.person(CallOfLive.ME)]
        val area = placed.area
        val track = local
        if (grown && placed.full && mineLook != null && area != null && track != null && dragAt == null) {
            val gw = minOf(area.w * 0.62f, 280f)
            val gh = gw * CallCard.SMALL_H / CallCard.SMALL_W
            // Grown from the window's corner nearest the area's edge, kept inside the area.
            val right = mineLook.x + mineLook.w / 2 > area.x + area.w / 2
            val bottom = mineLook.y + mineLook.h / 2 > area.y + area.h / 2
            val gx = (if (right) mineLook.x + mineLook.w - gw else mineLook.x).coerceIn(area.x + CallCard.SMALL_INSET, area.x + area.w - CallCard.SMALL_INSET - gw)
            val gy = (if (bottom) mineLook.y + mineLook.h - gh else mineLook.y).coerceIn(area.y + CallCard.SMALL_INSET, area.y + area.h - CallCard.SMALL_INSET - gh)
            val g = CallLook(gx, gy, gw, gh, CallCard.TILE_CORNER, 1f, 1f, 1f)
            Box(
                Modifier.at(g).shadow(16.dp, RoundedCornerShape(g.corner.dp)).clip(RoundedCornerShape(g.corner.dp)).background(FullGround)
                    .testTag("call-full-mine-grown").clickable(remember { MutableInteractionSource() }, null) { grown = false },
            ) {
                com.chencohen.ptt.ui.talk.LocalRoomVideo(track, Modifier.fillMaxSize())
                SeenLines(toldOfMe, gw / gh, everyone = true, nameOf = { nameOf(com.chencohen.ptt.messaging.Identity.user(it)) },
                    colourOf = { rings(false, com.chencohen.ptt.messaging.Identity.user(it)) }, modifier = Modifier.fillMaxSize())
            }
        }
        // Nobody to show in full screen (my run alone, muted): the chat's face in the middle, as the call screen did.
        if (placed.full && placed.tiles.isEmpty()) {
            val area = placed.area
            if (area != null) {
                Box(Modifier.at(CallLook.of(area, 0f)), contentAlignment = Alignment.Center) { Avatar(chat, 120.dp, title) }
            }
        }
    }
}

/** Full screen is the whole phone: the system bars hidden (a swipe shows them a moment) and any rotation. */
@Composable
private fun FullWindow(full: Boolean) {
    val activity = androidx.activity.compose.LocalActivity.current ?: return
    DisposableEffect(full) {
        val bars = androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (full) {
            bars.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
        onDispose {
            if (full) {
                bars.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
}


/**
 * The call in the floating chat over other apps (2026-12-09, hen: every screen on the new call pill): its drawer draws
 * [chat]'s call itself, the same pill or card as at the top of
 * the app, centred under their own header at [line] (dp from the top of this box), floating over the messages (no
 * room made, no band). Sized by CallCard for this box's width; kept through a renewal's gap and for its call-ended
 * pill as the app keeps it (CallChatKeep). A tap opens full screen in the app ([onOpen]).
 */
@Composable
internal fun CallInChat(
    chat: String, live: ChatLive, title: String, nameOf: (String) -> String, line: Float, onOpen: () -> Unit, onRoom: (Float) -> Unit = {},
    header: CallCard.HeaderLine? = null, onPill: (Float, Boolean) -> Unit = { _, _ -> },
    morph: Pair<Map<String, CallLook>, Float>? = null, onDrawn: (Boolean) -> Unit = {},
) {
    val keep = remember(chat) { com.chencohen.ptt.talk.live.CallChatKeep() }
    var tick by remember(chat) { androidx.compose.runtime.mutableIntStateOf(0) }
    @Suppress("UNUSED_EXPRESSION") tick
    val now = System.currentTimeMillis()
    val drawn = keep.at(
        chat.takeIf { CallOfLive.onTop(live) }, now,
        theirs = { com.chencohen.ptt.talk.live.CallChatKeep.theirs(live) },
        keepable = { !com.chencohen.ptt.talk.live.CallChatKeep.over(live, now) },
        over = { com.chencohen.ptt.talk.live.CallChatKeep.ended(live, now) },
    )
    // Looked at again once its leaving move, a gap's hold, or the call-ended pill would be over.
    val end = CallEnded.drawn(live, now)
    LaunchedEffect(keep.holding, end?.at, tick) {
        val wait = end?.let { it.at + CallEnded.SHOW_MS + CallEnded.LATE_MS + CallEnded.LEAVE_MS + 50 - System.currentTimeMillis() }
            ?: if (keep.holding) keep.nextLook(System.currentTimeMillis()) else return@LaunchedEffect
        kotlinx.coroutines.delay(wait.coerceAtLeast(0L))
        tick++
    }
    if (drawn == null) { SideEffect { onRoom(0f); onPill(0f, false); onDrawn(false) }; return }
    SideEffect { onDrawn(true) }
    // Placed as on a phone-tall screen of the chat's width: the floating chat is short, and CallCard would read it as
    // a landscape screen. The window shows what falls in it.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tall = maxOf(maxHeight.value, androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.toFloat())
        Box(
            Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).requiredSize(maxWidth, tall.dp),
        ) {
            // Laid out in the drawer's own row, on its surface: no shadow of its own (2026-12-20).
            androidx.compose.runtime.CompositionLocalProvider(LocalCallFlat provides true) {
                CallTop(
                    chat = chat, live = live, title = title, nameOf = nameOf, line = line, full = false,
                    onOpen = onOpen, onClose = {}, onHangUp = {}, setOpen = { _, _ -> }, opensAlone = true, onRoom = onRoom,
                    header = header, onPill = onPill, tag = if (header != null) "quick-header" else "call",
                    morph = morph,
                    // The system bars left as they are; the drawer keeps the room it takes (onRoom).
                    inWindow = { _, _, _, _ -> },
                )
            }
        }
    }
}

/** [chat]'s bubble colours as the call's rings ([PillRings]): mine my bubbles', each other one's theirs in the chat. */
@Composable
internal fun callRings(chat: String): (mine: Boolean, user: String?) -> androidx.compose.ui.graphics.Color {
    val context = LocalContext.current
    val flow = remember(context) { com.chencohen.ptt.messagingState(context.applicationContext) }
    val state by flow.collectAsStateWithLifecycle()
    val light = com.chencohen.ptt.ui.style.LibraryColors.Background.luminance() > 0.5f
    val me = remember(context) { com.chencohen.ptt.myUser(context.applicationContext) }
    val members = remember(state.groups, chat) { PillRings.membersOf(state, chat) }
    val settings = state.talkSettings
    return remember(settings, members, light, chat, me) {
        { mine, user -> androidx.compose.ui.graphics.Color(PillRings.ringOf(settings, chat, mine, user, members, me, light)) }
    }
}


/**
 * The call's pill over other apps without the floating bar (2026-12-19, hen chose "C, no bar" of
 * docs/screens/mocks/floating-bar-rethink; FloatingCall): their push alone gets Silence at its end ([SILENCE]) ([silenced]: lit,
 * the chat's 5-minute mute, BarButtons.Silence), a tap on a push pill opens the floating chat's drawer ([onPill]), a
 * swipe up puts it away ([onAway]). Their voice that ended is the [chip]: the same pill in the same place for 10 s, its
 * ring grey, a ■ on it and the chat's [unread] count on its corner, with the app's Push and its halves ([PUSH], PillPush)
 * in Silence's place: [onHold] as a finger goes down on it and lifts (send false: a tap, nothing is sent), [onLock] let go
 * on a half (hands-free voice, urgent while someone can't hear, or video), [onWarm] the camera as the finger nears it. A
 * chat I silenced keeps its lit Silence there instead, so it can be undone. [run]: my hands-free started there goes on, so
 * the capsule stays with its teal microphone: [onStop], and [onCamera] for what [mute] offers.
 */
internal class FloatingPush(
    val chip: com.chencohen.ptt.talk.live.ChipItem?,
    val silenced: Boolean,
    val unread: Int,
    val onPill: (chat: String) -> Unit,
    val onSilence: (chat: String, on: Boolean) -> Unit,
    val onAway: (chat: String, chip: Boolean) -> Unit,
    val onHold: (chat: String, on: Boolean, send: Boolean) -> Unit,
    val cantHear: Boolean,
    val run: Boolean,
    val mute: com.chencohen.ptt.talk.live.MuteGesture.Target?,
    val onLock: (chat: String, kind: com.chencohen.ptt.talk.live.LockKind) -> Unit,
    val onCamera: (chat: String, on: Boolean) -> Unit,
    val onStop: (chat: String) -> Unit,
    val onWarm: (chat: String, on: Boolean) -> Unit,
    val onAskCamera: (chat: String) -> Unit,
) {
    companion object {
        /** Silence's key among the call's items: it moves with them. */
        const val SILENCE = "silence"
        /** Silence's size beside the 44 dp push pill, and its gap. */
        const val SILENCE_DP = 40f
        const val GAP_DP = 10f
        /** The key of Push with its halves (PillPush). */
        const val PUSH = "answer"
        /** The room my time takes under Push while I hold it. */
        const val TIME_DP = 26f

        /**
         * [target] with Silence, or once they stopped Push, just after their one push pill while nobody is hands-free (a
         * call has its own buttons, but for my hands-free started from that Push: the capsule stays where it was and the
         * call stands clear of it). The frames are drawn mirrored in Hebrew, so "after" is the left there. No change in
         * the app ([floating] null).
         */
        fun targets(target: Map<String, CallLook>, plan: CallCard.Plan, floating: FloatingPush?, run: Boolean, chipUser: String?, holding: Boolean, screen: CallCard.Screen): Map<String, CallLook> {
            if (floating == null || CallMotion.ENDED in target) return target
            fun capsule(r: com.chencohen.ptt.talk.live.LiveRect) = CallLook(r.x, r.y, r.w, r.h, r.h / 2)
            val out = LinkedHashMap(target)
            val theirs = plan.pushers.lastOrNull { it != CallOfLive.ME }
            if (plan.kind == CallCard.Kind.NONE && theirs != null) {
                val end = plan.pushers.mapNotNull { out[CallMotion.person(it)] }.maxByOrNull { it.x + it.w } ?: return out
                if (holding || run || (chipUser != null && !floating.silenced)) out[PUSH] = capsule(PillPush.beside(end.rect()))
                else out[SILENCE] = CallLook(end.x + end.w + GAP_DP, end.y + (end.h - SILENCE_DP) / 2, SILENCE_DP, SILENCE_DP, SILENCE_DP / 2)
            } else if (run) {
                val at = PillPush.standing(screen)
                val (dx, dy) = PillPush.shift(target[CallMotion.SHELL]?.rect(), plan.pushers.isNotEmpty(), at)
                for ((k, l) in target) out[k] = l.copy(x = l.x + dx, y = l.y + dy)
                out[PUSH] = capsule(at)
            }
            return out
        }
    }
}
