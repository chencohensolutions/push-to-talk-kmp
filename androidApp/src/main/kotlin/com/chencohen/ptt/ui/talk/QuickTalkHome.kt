package com.chencohen.ptt.ui.talk

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.talk.TalkUiState
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.contacts.morphRing
import com.chencohen.ptt.ui.contacts.previewOf
import com.chencohen.ptt.ui.groups.GroupAvatar
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import kotlinx.coroutines.delay

/**
 * The chat's video boxes are drawn in the Talk tab's rows (the talker's row, my end of the chosen row), not floating
 * over them (2026-11-26, hen: "the video and voice do not integrate nicely"), and so is my voice push's pill (2026-11-30,
 * hen's "row-pill" mock: TalkRowLive); the chat's own live row isn't drawn here.
 */
internal val LocalLiveInRows = compositionLocalOf { false }

/** One Quick talk chat on the Talk tab. */
internal data class TalkListItem(
    val chat: String,
    val name: String,
    val group: Boolean,
    val groupPicture: String? = null,
    val last: TextMessage? = null,
    val unread: Int = 0,
    /** A group's other members (who can't hear my push). */
    val members: List<String> = emptyList(),
    /** Not one of the tab's: here while it is live to me (TalkTabGuests), with its Mute and Hang up. */
    val guest: Boolean = false,
)

/** A chat for the "+" list: on the Talk tab or not. */
internal data class TalkChoice(val chat: String, val name: String, val group: Boolean, val groupPicture: String?, val on: Boolean)

/**
 * The Talk tab, made simple (docs/screens/quick-talk.md; 2026-11-26, hen: "its too complicated", "only chats marked as
 * quick chat should appear there", "the chat ux and animation should resemble the chat screen"; option A of
 * docs/screens/mocks/talk-live-list-review.png). Three rules: touch a name to choose it, hold Push to talk, touch the
 * writing bubble to write. Only the Quick talk chats, as big rows in the order they were marked (never re-sorted); the
 * chosen one raised. Under them the chosen chat's own bottom (its screen is under the tab): the writing bubble
 * ("Message to testbot", a tap opens the chat to write) and its strip. Live voice and video are in the talker's row,
 * and my video at the end of the chosen row (my voice pill only in the live row at the bottom). Whoever starts talking is chosen, never while my push runs.
 */
@Composable
internal fun QuickTalkHome(
    items: List<TalkListItem>,
    startChat: String?,
    me: String,
    talk: TalkUiState,
    nameOf: (String) -> String,
    /** The chat to write in: the app's chat opens, writing. */
    write: (String) -> Unit,
    pageShown: (String) -> Unit,
    /** Everyone who may be on the tab ("+"), and turning one on or off. */
    choices: List<TalkChoice>,
    setOn: (chat: String, on: Boolean) -> Unit,
    /** The contacts and groups have come (no "empty" before they have). */
    loaded: Boolean,
    modifier: Modifier = Modifier,
    warmMicrophone: (Boolean) -> Unit = {},
    setHere: (String?) -> Unit = {},
    viewing: (String) -> Boolean = { false },
    chat: @Composable (chat: String, header: @Composable () -> Unit, stage: @Composable (live: Boolean, overlay: @Composable () -> Unit) -> Unit) -> Unit = { _, _, _ -> },
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    if (adding) AddSheet(choices, setOn) { adding = false }
    var asked by rememberSaveable { mutableStateOf(startChat) }
    // My push runs (held, asking, waiting, or between hands-free renewals): the chosen row stays.
    // Who talks to me in each chat, and my push (the live view: refactor step 1).
    val context = LocalContext.current
    val arriving by com.chencohen.ptt.talk.LiveTalkVideo.arriving.collectAsState()
    // Each chat's people's "can hear" in that chat (home's, the shared rule), for their faces' one ring (ChatLive.ringOf).
    val hearIn = LocalHearIn.current
    val view = remember(talk, arriving.keys, me, items, hearIn) {
        val people = items.associate { it.chat to if (it.group) it.members else listOf(it.chat) }
        com.chencohen.ptt.talk.live.LiveView.of(
            talk,
            com.chencohen.ptt.talk.live.LiveInputs(
                com.chencohen.ptt.talk.live.LiveMe(me, com.chencohen.ptt.myDevice(context)), System.currentTimeMillis(), arriving.keys,
                hears = { c -> people[c].orEmpty().associateWith { u -> hearIn(c, u) } },
            ),
        )
    }
    // A chat that isn't on the tab, live to me: a guest row of its own (2026-12-01, hen; shared TalkTabGuests).
    val guestList = remember { com.chencohen.ptt.talk.live.TalkTabGuests() }
    var guestTick by remember { mutableStateOf(0) }
    val guests = remember(view, asked, guestTick) { guestList.update(view, items.map { it.chat }, asked, System.currentTimeMillis()) }
    // One held over a renewal's gap goes when the gap is over, though nothing else changed.
    LaunchedEffect(guests, guestTick, view) {
        guestList.until?.let { delay((it - System.currentTimeMillis()).coerceAtLeast(0L)); guestTick++ }
    }
    val rows = items + guests.map { c ->
        val choice = choices.firstOrNull { it.chat == c }
        TalkListItem(c, choice?.name ?: nameOf(c), choice?.group ?: (com.chencohen.ptt.messaging.Group.idOf(c) != null), choice?.groupPicture, guest = true)
    }
    if (rows.isEmpty()) {
        if (loaded) Empty(modifier) { adding = true } else Box(modifier.fillMaxSize())
        return
    }
    WarmMicrophone(warmMicrophone)
    // Which row is chosen is shared (TalkTabChoice): who just started talking to me, unless my push runs; else the
    // one asked for; else the first.
    val busy = com.chencohen.ptt.talk.live.TalkTabChoice.busy(view)
    val talkingTo = com.chencohen.ptt.talk.live.TalkTabChoice.talkingTo(view, me)
    var heardTalkers by remember { mutableStateOf(talkingTo) }
    var started by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(talkingTo) {
        started = com.chencohen.ptt.talk.live.TalkTabChoice.started(talkingTo, heardTalkers)
        heardTalkers = talkingTo
    }
    val chosen = com.chencohen.ptt.talk.live.TalkTabChoice.chosen(rows.map { it.chat }, busy, started, asked) ?: return
    LaunchedEffect(chosen) {
        asked = chosen
        started = null
        // A guest isn't kept as the tab's chat for next time.
        if (chosen !in guests) pageShown(chosen)
    }
    Here(chosen, setHere)
    val live by remember { com.chencohen.ptt.liveState(context) }.collectAsState()
    fun ringOf(c: String): Int =
        com.chencohen.ptt.talk.live.TalkTabChoice.ring(c, items.firstOrNull { it.chat == c }?.group == true, viewing(c), live.room, live.present)
    val list = rememberLazyListState()
    // A guest is added at the end: brought into view, so who it is can be seen.
    LaunchedEffect(guests.lastOrNull()) { if (guests.isNotEmpty()) list.animateScrollToItem(rows.lastIndex) }
    // What the rows show, read where they are drawn: they are drawn inside the chat's screen, which may hold on to an
    // older copy of the lambda that draws them.
    val ui = androidx.compose.runtime.rememberUpdatedState(
        RowsUi(rows, chosen, busy, talk, view, rows.associate { it.chat to ringOf(it.chat) }),
    )
    Box(modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalLiveInRows provides true) {
            key(chosen) {
                chat(
                    chosen,
                    { Header { adding = true } },
                    { _, overlay ->
                        Box(Modifier.fillMaxSize()) {
                            val u = ui.value
                            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp)) {
                                items(u.items, key = { it.chat }) { item ->
                                    TalkRow(
                                        item, item.chat == u.chosen, u.busy, u.talk, u.view.chat(item.chat), me, nameOf, u.rings[item.chat] ?: 0,
                                        choose = { com.chencohen.ptt.talk.live.TalkTabChoice.tap(item.chat, ui.value.busy)?.let { asked = it } },
                                        open = {
                                            com.chencohen.ptt.ui.contacts.TalkTabMove.go(item.chat)
                                            write(item.chat)
                                        },
                                    )
                                }
                            }
                            // What's left of the chat's live row here: who can't hear me, "Make it a call".
                            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) { overlay() }
                        }
                    },
                )
            }
        }
    }
}

private class RowsUi(
    val items: List<TalkListItem>,
    val chosen: String,
    val busy: Boolean,
    val talk: TalkUiState,
    val view: com.chencohen.ptt.talk.live.LiveView,
    val rings: Map<String, Int>,
)

/** "דיבור" next to my profile circle (home's own, in the corner), and "+" at the other end. */
@Composable
private fun Header(add: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 64.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.quick_talk_title), color = LibraryColors.OnBackground, style = LibraryType.PageTitle, modifier = Modifier.weight(1f).semantics { heading() })
        val label = stringResource(R.string.quick_talk_add)
        Box(Modifier.size(48.dp).clickable(role = Role.Button, onClickLabel = label, onClick = add), contentAlignment = Alignment.Center) {
            Icon(LibraryIcons.Plus, label, tint = LibraryColors.OnBackground, modifier = Modifier.size(24.dp))
        }
    }
}

/**
 * One Quick talk chat: its face (56 dp) with its ring and can't-hear badge, its name, one line, its unread count; the
 * chosen one raised. Someone talking there: the ring glows with it and the line says so, in teal; their video grows
 * out of their face inside the row (one move, 300 ms). Mine, in the chosen row: my camera's box at its end while I send
 * video, and who can't hear me under the name; my voice pill is in the live row at the bottom only (2026-11-30, hen).
 */
@Composable
private fun TalkRow(
    item: TalkListItem,
    chosen: Boolean,
    busy: Boolean,
    talk: TalkUiState,
    live: com.chencohen.ptt.talk.live.ChatLive,
    me: String,
    nameOf: (String) -> String,
    ring: Int,
    choose: () -> Unit,
    open: () -> Unit,
) {
    val talker = live.talkers.lastOrNull { it.user != me }
    val own = live.mine
    // Their video: through the talk room while its pictures come, or the clip playing here.
    val arriving by com.chencohen.ptt.talk.LiveTalkVideo.arriving.collectAsState()
    val roomVideo = talker?.let { arriving[it.identity] }
    val clipVideo = talk.playing?.takeIf { it.chat == item.chat && it.video && it.from != me } != null
    val theirVideoNow = roomVideo != null || clipVideo
    // Mine on video: my run's (PushRuns), kept through a hands-free renewal's gap, so the box doesn't leave and come
    // back. Not while my push still connects (then it is my pill, in its dashes, in the live row at the bottom).
    val myVideoShown = own != null && own.video && !own.connecting
    // One time for the whole run, its renewals included.
    val mySince = own?.since ?: 0L
    val bg by animateFloatAsState(if (chosen) 1f else 0f, tween(200), label = "chosen")
    // A row grown with video is scrolled whole into view once it has grown.
    val inView = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    LaunchedEffect(theirVideoNow || myVideoShown) {
        if (theirVideoNow || myVideoShown) {
            delay(320)
            inView.bringIntoView()
        }
    }
    Column(
        Modifier.bringIntoViewRequester(inView)
            .onGloballyPositioned { com.chencohen.ptt.ui.contacts.TalkTabMove.rowTops[item.chat] = it.positionInWindow().y }
            .fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp)
            .shadow((3 * bg).dp, RoundedCornerShape(20.dp))
            .background(LibraryColors.Raised.copy(alpha = bg), RoundedCornerShape(20.dp))
            .semantics { selected = chosen }
            .clickable(enabled = !busy || chosen, role = Role.Button) { if (chosen) open() else choose() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        // The pill inside the row (2026-11-30, hen's "row-pill" mock; the shared TalkRowLive decides): option A, my face at
        // the row's other end; option C, my face joined to theirs where the row's face is, one pill, the call clock under
        // the name. Between them one move: my face glides, the pill grows, the line crossfades (300 ms).
        val rowLive = remember(live, item.group) { com.chencohen.ptt.talk.live.TalkRowLive.of(live, item.group) }
        val layout = rowLive.layout
        val move = tween<Float>(300, easing = androidx.compose.animation.core.FastOutSlowInEasing)
        val joinedP by animateFloatAsState(if (layout == com.chencohen.ptt.talk.live.RowLive.JOINED) 1f else 0f, move, label = "row joined")
        val endP by animateFloatAsState(if (layout == com.chencohen.ptt.talk.live.RowLive.MINE_AT_END) 1f else 0f, move, label = "row mine at end")
        val mineP by animateFloatAsState(if (layout != com.chencohen.ptt.talk.live.RowLive.NONE) 1f else 0f, move, label = "row mine")
        // Their face's one ring while I push here (A or C); as before otherwise (presence, the talking glow in teal).
        val oneRing = layout != com.chencohen.ptt.talk.live.RowLive.NONE && rowLive.them != null
        val rings = com.chencohen.ptt.ui.contacts.bubbleRings()
        val theirColour = rings(false, rowLive.them)
        val myColour = if (own?.urgent == true) LibraryColors.Error else rings(true, null)
        // Kept while it goes, so my face leaves as it was.
        val lastLive = remember { arrayOf(rowLive) }
        if (layout != com.chencohen.ptt.talk.live.RowLive.NONE) lastLive[0] = rowLive
        val shownLive = lastLive[0]
        val glow = rememberInfiniteTransition(label = "talking")
        val pulse by glow.animateFloat(0.35f, 0.9f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "talking pulse")
        var rowWidth by remember { mutableStateOf(0) }
        val density = androidx.compose.ui.platform.LocalDensity.current
        Box(Modifier.fillMaxWidth().onSizeChanged { rowWidth = it.width }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(ROW_FACE_BOX + JOIN_EXTRA * joinedP).height(ROW_FACE_BOX)) {
                // The joined pill behind both faces (C).
                if (joinedP > 0f) Box(
                    Modifier.matchParentSize().graphicsLayer { alpha = joinedP }
                        .background(com.chencohen.ptt.ui.contacts.pillGrey(), RoundedCornerShape(ROW_FACE_BOX / 2)),
                )
                Box(
                    Modifier.size(ROW_FACE_BOX)
                        .then(
                            if (oneRing) Modifier.oneRing(theirColour, rowLive.theirRing == com.chencohen.ptt.talk.live.FaceRing.CANT_HEAR, rowLive.theirTalking, joinedP, pulse)
                            else Modifier
                                .then(if (talker != null) Modifier.background(LibraryColors.Accent.copy(alpha = 0.18f * pulse), CircleShape) else Modifier)
                                .morphRing(if (talker != null) 2 else ring, LibraryColors.Accent, width = if (talker != null) 3.dp else 2.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) { RowFace(item, 56.dp) }
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(item.name, color = if (talker != null) LibraryColors.Accent else LibraryColors.OnBackground, style = LibraryType.RowTitle.copy(fontSize = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                val line = when {
                    talker != null -> talkLine(item.chat, talk, nameOf, me)
                    else -> item.last?.let { previewOf(it) }.orEmpty()
                }
                // The call clock in place of the line while we are both hands-free (C), crossfading.
                androidx.compose.animation.Crossfade(layout == com.chencohen.ptt.talk.live.RowLive.JOINED, animationSpec = tween(300), label = "line or clock") { joined ->
                    if (joined) {
                        Text(
                            ticking(shownLive.clockSince.takeIf { it > 0 } ?: System.currentTimeMillis()),
                            color = LibraryColors.OnBackground, maxLines = 1,
                            style = LibraryType.Small.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                        )
                    } else if (line.isNotEmpty()) {
                        Text(
                            line,
                            color = if (talker != null) LibraryColors.Accent else if (item.unread > 0) LibraryColors.OnBackground else LibraryColors.Muted,
                            style = LibraryType.Small.copy(fontSize = 13.sp, fontWeight = if (item.unread > 0) FontWeight.SemiBold else FontWeight.Normal),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // Who can't hear my push now, under the name (the chat's own chip).
                if (chosen && own != null) {
                    val hearIn = LocalHearIn.current
                    val told = talk.heard[own.clip].orEmpty()
                    val listeners = (if (item.group) item.members else listOf(item.chat)).map { u -> PushListener(u, nameOf(u), hearIn(item.chat, u), told[u] ?: 0) }
                    PushHearChip(own.clip, listeners, item.group)
                }
            }
            when {
                item.unread > 0 && !item.guest -> Text(
                    item.unread.toString(), color = Color.White, style = LibraryType.Tiny,
                    modifier = Modifier.background(com.chencohen.ptt.ui.style.Pink, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            if (item.guest) GuestButtons(item.chat)
            // My face's room at the row's end (A).
            Spacer(Modifier.width(ROW_FACE_BOX * endP))
        }
        // My face: at the row's end (A), or beside theirs in the joined pill (C), gliding between; no timer.
        if (mineP > 0f && rowWidth > 0) {
            val endX = with(density) { rowWidth.toDp() } - ROW_FACE_BOX
            val x = endX + (JOIN_EXTRA - endX) * joinedP
            Box(
                Modifier.align(Alignment.CenterStart).offset(x = x).size(ROW_FACE_BOX).graphicsLayer { alpha = mineP }
                    .oneRing(myColour, shownLive.myConnecting, talking = false, fill = if (shownLive.meFilled) 1f else 0f, pulse = 0f),
                contentAlignment = Alignment.Center,
            ) { MyRowFace(me) }
        }
        }
        // Video in the row: theirs at the start side, grown out of their face; mine at the end.
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        AnimatedVisibility(
            theirVideoNow || myVideoShown,
            enter = fadeIn(tween(300)) + expandVertically(tween(300), expandFrom = Alignment.Top),
            exit = fadeOut(tween(250)) + shrinkVertically(tween(300), shrinkTowards = Alignment.Top),
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AnimatedVisibility(
                    theirVideoNow,
                    enter = scaleIn(tween(300), initialScale = 0.3f, transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 0f)) + fadeIn(tween(300)),
                    exit = scaleOut(tween(300), targetScale = 0.3f, transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 0f)) + fadeOut(tween(250)),
                ) {
                    VideoTile(nameOf(talker?.user ?: item.chat), talker?.since ?: System.currentTimeMillis(), mine = false) {
                        if (roomVideo != null) RoomVideoView(roomVideo, Modifier.fillMaxSize()) else TalkVideoView(Modifier.fillMaxSize(), cover = true)
                    }
                }
                Spacer(Modifier.weight(1f))
                AnimatedVisibility(
                    myVideoShown,
                    enter = scaleIn(tween(300), initialScale = 0.3f, transformOrigin = TransformOrigin(if (rtl) 0f else 1f, 0f)) + fadeIn(tween(300)),
                    exit = scaleOut(tween(300), targetScale = 0.3f, transformOrigin = TransformOrigin(if (rtl) 0f else 1f, 0f)) + fadeOut(tween(250)),
                ) {
                    VideoTile(stringResource(R.string.talk_you), mySince.takeIf { it > 0 } ?: System.currentTimeMillis(), mine = true) {
                        PushVideoPreview(Modifier.fillMaxSize(), cover = true)
                    }
                }
            }
        }
    }
}

/**
 * A guest row's Mute and Hang up, while it is live to me (the Hang ups' list): Mute is the 5-minute dismiss (its
 * notification has Undo), Hang up ends the call with that chat alone, in its bubble colour.
 */
@Composable
private fun GuestButtons(chat: String) {
    val context = LocalContext.current
    val looks by remember { com.chencohen.ptt.hangUpLookFlow(context) }.collectAsState(emptyList())
    val look = looks.firstOrNull { it.chat == chat }
    // Kept while they go.
    val last = remember { arrayOf(look) }
    if (look != null) last[0] = look
    AnimatedVisibility(look != null, enter = fadeIn(tween(300)), exit = fadeOut(tween(200))) {
        val shown = last[0] ?: return@AnimatedVisibility
        Row(Modifier.padding(start = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val mute = stringResource(R.string.talk_mute)
            Box(
                Modifier.size(44.dp).background(LibraryColors.Background, CircleShape)
                    .testTag("talk-guest-mute-$chat")
                    .clickable(role = Role.Button, onClickLabel = mute) {
                        (context.applicationContext as? com.chencohen.ptt.TalkApp)?.let { com.chencohen.ptt.TalkDismiss.dismiss(it, chat, "talk tab") }
                    }
                    .semantics { contentDescription = mute },
                contentAlignment = Alignment.Center,
            ) {
                Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_bubble_speaker), null, tint = LibraryColors.OnBackground, modifier = Modifier.size(22.dp))
            }
            com.chencohen.ptt.ui.contacts.EndCallButton(44.dp, Color(shown.ring), chat, shown.name, "talk-guest-hang-up-$chat") { com.chencohen.ptt.endCall(context, chat) }
        }
    }
}

/** The chat's video box look (hen likes it): a rounded portrait tile, a soft shadow, a small pill on top. */
@Composable
private fun VideoTile(who: String, since: Long, mine: Boolean, content: @Composable () -> Unit) {
    Box(
        Modifier.height(176.dp).aspectRatio(3f / 4f)
            .shadow(8.dp, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF1B2120)),
    ) {
        content()
        Row(
            Modifier.align(Alignment.TopCenter).padding(top = 8.dp)
                .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                .padding(horizontal = 10.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(who, color = Color.White, style = LibraryType.Tiny, maxLines = 1)
            Box(Modifier.padding(horizontal = 5.dp).size(6.dp).background(if (mine) com.chencohen.ptt.ui.style.Pink else LibraryColors.Accent, CircleShape))
            Text(ticking(since), color = Color.White, style = LibraryType.Tiny)
        }
    }
}


/** A row's face box (the face 56 dp in its ring), and how much wider the joined pill is (C): my face beside theirs. */
private val ROW_FACE_BOX = 64.dp
private val JOIN_EXTRA = 56.dp

/**
 * A face's one ring in the Talk tab's row (2026-11-30, hen; the chat's pills' rule): [color], glowing while [talking];
 * [cantHear] (or my push still connecting) the same ring in still grey dashes, no glow, morphing in place (300 ms);
 * [fill] of the way filled with its colour (hands-free, in the joined pill).
 */
@Composable
private fun Modifier.oneRing(color: Color, cantHear: Boolean, talking: Boolean, fill: Float, pulse: Float): Modifier {
    val joined by animateFloatAsState(if (cantHear) 0f else 1f, tween(300), label = "one ring")
    val grey = LibraryColors.Muted
    return drawBehind {
        val w = (if (talking) 3 else 2).dp.toPx()
        val r = size.minDimension / 2f - w / 2f
        if (talking && joined > 0f) drawCircle(color.copy(alpha = 0.18f * pulse * joined))
        if (fill > 0f) drawCircle(color.copy(alpha = fill.coerceIn(0f, 1f)), radius = r)
        val period = (2 * Math.PI * r / 14).toFloat()
        val on = period * (0.53f + 0.47f * joined)
        drawCircle(
            androidx.compose.ui.graphics.lerp(grey, color, joined), radius = r,
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = w,
                pathEffect = if (joined < 1f) androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(on, period - on)) else null,
            ),
        )
    }
}

/**
 * My face in the row: my own face picture, the one the chat's pills show for me (faceOf("")), as large as the row's
 * faces; my letter circle only while I have none (2026-11-30, testbot: it showed the letter of "You").
 */
@Composable
private fun MyRowFace(me: String) {
    val face = com.chencohen.ptt.ui.face.faceOf("")
    val you = stringResource(R.string.talk_you)
    if (face != null) {
        androidx.compose.foundation.Image(
            face, you, contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            modifier = Modifier.size(56.dp).clip(CircleShape),
        )
    } else Avatar(me, 56.dp)
}

@Composable
private fun RowFace(item: TalkListItem, size: Dp) {
    if (item.group) GroupAvatar(item.name, item.groupPicture, size)
    else HearFace(item.chat, size) { Avatar(item.chat, size) }
}

/** No Quick talk chat yet: one line, and Add (the same list as "+"). No Push, no writing bubble. */
@Composable
private fun Empty(modifier: Modifier, add: () -> Unit) {
    Column(modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.quick_talk_empty_simple), color = LibraryColors.Muted, style = LibraryType.Body, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(
            stringResource(R.string.quick_talk_add),
            color = LibraryColors.OnBackground, style = LibraryType.RowTitle,
            modifier = Modifier.padding(top = 20.dp)
                .background(LibraryColors.Raised, CircleShape)
                .clickable(role = Role.Button, onClick = add)
                .padding(horizontal = 24.dp, vertical = 12.dp),
        )
    }
}

/** "+": every contact and group with a switch: on, it's a row on the Talk tab. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun AddSheet(choices: List<TalkChoice>, setOn: (String, Boolean) -> Unit, close: () -> Unit) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = close, containerColor = LibraryColors.Background) {
        Text(
            stringResource(R.string.quick_talk_add_title), color = LibraryColors.OnBackground, style = LibraryType.PageTitle,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(choices, key = { it.chat }) { c ->
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Switch) { setOn(c.chat, !c.on) }.padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (c.group) GroupAvatar(c.name, c.groupPicture, 40.dp) else Avatar(c.chat, 40.dp)
                    Text(c.name, color = LibraryColors.OnBackground, style = LibraryType.RowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
                    Switch(c.on, { on -> setOn(c.chat, on) })
                }
            }
        }
    }
}
