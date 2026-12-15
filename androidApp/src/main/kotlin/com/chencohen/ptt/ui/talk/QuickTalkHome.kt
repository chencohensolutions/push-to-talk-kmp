package com.chencohen.ptt.ui.talk

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
import com.chencohen.ptt.ui.contacts.rowLineText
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

/** One chat on the Talk screen: a contact's or a group's. */
internal data class TalkListItem(
    val chat: String,
    val name: String,
    val group: Boolean,
    val groupPicture: String? = null,
    val last: TextMessage? = null,
    val unread: Int = 0,
    /** A group's other members (who can't hear my push). */
    val members: List<String> = emptyList(),
    /** Its row in the shared chat list, for what its line says (blocked, not confirmed, the last message). */
    val row: com.chencohen.ptt.messaging.ChatListRow? = null,
)

/**
 * The Talk screen, home, with every contact and group on it (2026-12-02, hen: "remove call screen and chat screen. every
 * contact will be in talk screen"). The chosen chat is on the stage, a raised card at the top: its face, name and line,
 * its live voice and video. Under it the list: everyone else, the latest first (shared TalkList; the pinned chats went
 * with the "Show on the Talk screen" switch, 2026-12-04, hen). Three rules, as before: touch a row to open its chat (the chat you open from here is on the stage when you come back), hold Push to talk to it, touch the
 * writing bubble to write to it; touching the stage opens its chat. Whoever starts talking is put on the stage, never
 * while my push runs. Scrolling the list shrinks the stage to a slim card, never away. The cards (an update, a pair
 * request, register again) are at the top of the list; "+" opens New chat; the magnifier searches by name.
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
    /** "+": New chat (add a contact, a new group, invite a friend). */
    add: () -> Unit,
    /** The contacts and groups have come (no "empty" before they have). */
    loaded: Boolean,
    modifier: Modifier = Modifier,
    /** What needs doing (Home's cards), at the top of the list. */
    cards: @Composable () -> Unit = {},
    warmMicrophone: (Boolean) -> Unit = {},
    setHere: (String?) -> Unit = {},
    viewing: (String) -> Boolean = { false },
    chat: @Composable (chat: String, header: @Composable () -> Unit, stage: @Composable (live: Boolean, overlay: @Composable () -> Unit) -> Unit) -> Unit = { _, _, _ -> },
) {
    var asked by rememberSaveable { mutableStateOf(startChat) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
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
    val list = rememberLazyListState()
    if (items.isEmpty()) {
        if (loaded) Empty(modifier, cards, add) else Box(modifier.fillMaxSize())
        return
    }
    WarmMicrophone(warmMicrophone)
    // Which chat is on the stage is shared (TalkTabChoice): who just started talking to me, unless my push runs; else
    // the one asked for; else the first (the latest).
    val busy = com.chencohen.ptt.talk.live.TalkTabChoice.busy(view)
    val talkingTo = com.chencohen.ptt.talk.live.TalkTabChoice.talkingTo(view, me)
    var heardTalkers by remember { mutableStateOf(talkingTo) }
    var started by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(talkingTo) {
        started = com.chencohen.ptt.talk.live.TalkTabChoice.started(talkingTo, heardTalkers)
        heardTalkers = talkingTo
    }
    val chosen = com.chencohen.ptt.talk.live.TalkTabChoice.chosen(items.map { it.chat }, busy, started, asked) ?: return
    LaunchedEffect(chosen) {
        asked = chosen
        started = null
        pageShown(chosen)
    }
    Here(chosen, setHere)
    val live by remember { com.chencohen.ptt.liveState(context) }.collectAsState()
    fun ringOf(c: String): Int =
        com.chencohen.ptt.talk.live.TalkTabChoice.ring(c, items.firstOrNull { it.chat == c }?.group == true, viewing(c), live.room, live.present)
    val byChat = items.associateBy { it.chat }
    val rows = com.chencohen.ptt.talk.TalkList.rows(items.map { it.chat }, chosen, if (searching) query else "") { c -> byChat[c]?.name.orEmpty() }
    // What the stage and the list show, read where they are drawn: they are drawn inside the chat's screen, which may
    // hold on to an older copy of the lambda that draws them.
    val ui = androidx.compose.runtime.rememberUpdatedState(
        RowsUi(byChat, rows, chosen, busy, talk, view, items.associate { it.chat to ringOf(it.chat) }, searching && query.isNotBlank()),
    )
    // The stage and the list are one piece moved from chat to chat as the chosen one changes (the chat's screen under
    // them is made again for the new chat), so the stage's card and the list's rows glide to their new places in one
    // move, the list keeps its scroll, and nothing is built again.
    // Made once: what it calls is read through these, as it is now.
    val meNow = androidx.compose.runtime.rememberUpdatedState(me)
    val nameOfNow = androidx.compose.runtime.rememberUpdatedState(nameOf)
    val writeNow = androidx.compose.runtime.rememberUpdatedState(write)
    val pageShownNow = androidx.compose.runtime.rememberUpdatedState(pageShown)
    val cardsNow = androidx.compose.runtime.rememberUpdatedState(cards)
    val stageAndList = remember {
        androidx.compose.runtime.movableContentOf { overlay: @Composable () -> Unit ->
            StageAndList(
                ui, list, meNow.value, { u -> nameOfNow.value(u) },
                choose = { c -> com.chencohen.ptt.talk.live.TalkTabChoice.tap(c, ui.value.busy)?.let { pageShownNow.value(it) } },
                open = { c ->
                    com.chencohen.ptt.ui.contacts.TalkTabMove.go(c)
                    writeNow.value(c)
                },
                cards = { cardsNow.value() }, overlay = overlay,
            )
        }
    }
    Box(modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalLiveInRows provides true) {
            key(chosen) {
                chat(
                    chosen,
                    {
                        Header(
                            searching, query, { query = it },
                            search = { searching = true },
                            closeSearch = { searching = false; query = "" },
                            add = add,
                        )
                    },
                    { _, overlay -> stageAndList(overlay) },
                )
            }
        }
    }
}

private class RowsUi(
    val byChat: Map<String, TalkListItem>,
    /** The list under the stage, the latest first. */
    val rows: List<String>,
    val chosen: String,
    val busy: Boolean,
    val talk: TalkUiState,
    val view: com.chencohen.ptt.talk.live.LiveView,
    val rings: Map<String, Int>,
    /** A search with words in it: "No one by that name" when nothing is found. */
    val searched: Boolean,
)

/** The stage (the chosen chat, raised), then the list: the cards, everyone else. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun StageAndList(
    ui: androidx.compose.runtime.State<RowsUi>,
    list: androidx.compose.foundation.lazy.LazyListState,
    me: String,
    nameOf: (String) -> String,
    choose: (String) -> Unit,
    open: (String) -> Unit,
    cards: @Composable () -> Unit,
    overlay: @Composable () -> Unit,
) {
    val u = ui.value
    // The list scrolled: the stage shrinks to a slim card (its face smaller, no line), never away.
    val scrolled by remember { androidx.compose.runtime.derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 24 } }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // The call at the top of the app hangs under the header (CallTop). The stage, which doesn't scroll, starts
            // under it; with no stage the list scrolls under it, its room only the list's top padding (2026-12-09, hen:
            // no band behind the pill).
            val stage = u.byChat[u.chosen]
            val callRoom = com.chencohen.ptt.ui.live.CallTopRoom.room
            if (stage != null) Spacer(Modifier.height(callRoom.dp))
            if (stage != null) {
                androidx.compose.animation.AnimatedContent(
                    stage,
                    transitionSpec = {
                        (fadeIn(tween(300)) + scaleIn(tween(300), initialScale = 0.96f)) togetherWith fadeOut(tween(200)) using
                            androidx.compose.animation.SizeTransform(clip = false)
                    },
                    contentKey = { it.chat },
                    label = "stage",
                ) { item ->
                    val v = ui.value
                    TalkRow(
                        item, chosen = true, busy = v.busy, talk = v.talk, live = v.view.chat(item.chat), me = me, nameOf = nameOf,
                        ring = v.rings[item.chat] ?: 0, face = if (scrolled) STAGE_FACE_SLIM else STAGE_FACE, line = !scrolled, testTag = "talk-stage",
                        choose = {}, open = { open(item.chat) },
                    )
                }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(top = 4.dp + (if (stage == null) callRoom else 0f).dp, bottom = 12.dp)) {
                item(key = "cards") { cards() }
                val rows = ui.value.rows
                items(rows, key = { it }) { c -> ListRow(ui, c, ROW_FACE, me, nameOf, choose, open, Modifier.animateItem()) }
                if (rows.isEmpty() && ui.value.searched) {
                    item(key = "none") {
                        Text(
                            stringResource(R.string.talk_search_none), color = LibraryColors.Muted, style = LibraryType.Body,
                            modifier = Modifier.fillMaxWidth().padding(24.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            }
        }
        // What's left of the chat's live row here: who can't hear me, "Make it a call".
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) { overlay() }
    }
}

@Composable
private fun ListRow(
    ui: androidx.compose.runtime.State<RowsUi>,
    chat: String,
    face: Dp,
    me: String,
    nameOf: (String) -> String,
    choose: (String) -> Unit,
    open: (String) -> Unit,
    modifier: Modifier,
) {
    val u = ui.value
    val item = u.byChat[chat] ?: return
    Box(modifier) {
        TalkRow(
            item, chosen = false, busy = u.busy, talk = u.talk, live = u.view.chat(chat), me = me, nameOf = nameOf, ring = u.rings[chat] ?: 0,
            face = face, line = true, testTag = "talk-row-$chat", choose = { choose(chat) }, open = { open(chat) },
        )
    }
}

/**
 * "דיבור" next to my profile circle (home's own, in the corner), then the magnifier and "+" at the other end. While
 * searching: the words to look for in place of the title, and a cross that ends the search.
 */
@Composable
private fun Header(searching: Boolean, query: String, setQuery: (String) -> Unit, search: () -> Unit, closeSearch: () -> Unit, add: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 64.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (searching) {
            val focus = remember { androidx.compose.ui.focus.FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            Box(
                Modifier.weight(1f).height(40.dp).background(LibraryColors.Raised, CircleShape).padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) Text(stringResource(R.string.talk_search), color = LibraryColors.Muted, style = LibraryType.Body)
                androidx.compose.foundation.text.BasicTextField(
                    query, setQuery, singleLine = true,
                    textStyle = LibraryType.Body.copy(color = LibraryColors.OnBackground),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(LibraryColors.Accent),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("talk-search-field"),
                )
            }
            HeaderButton(LibraryIcons.Close, stringResource(R.string.talk_search_close), "talk-search-close", closeSearch)
        } else {
            Text(stringResource(R.string.quick_talk_title), color = LibraryColors.OnBackground, style = LibraryType.PageTitle, modifier = Modifier.weight(1f).semantics { heading() })
            HeaderButton(LibraryIcons.Search, stringResource(R.string.talk_search), "talk-search", search)
        }
        HeaderButton(LibraryIcons.Plus, stringResource(R.string.chats_new), "talk-add", add)
    }
}

@Composable
private fun HeaderButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tag: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).testTag(tag).clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = LibraryColors.OnBackground, modifier = Modifier.size(24.dp))
    }
}

/** The faces' sizes: the stage's (and slim, once the list is scrolled), a row's. */
private val STAGE_FACE = 72.dp
private val STAGE_FACE_SLIM = 44.dp
// The faces are what the list is read by (2026-12-15, hen: "bigger faces in mind and names can be removed").
private val ROW_FACE = 80.dp

/**
 * One chat: its face ([face]) with its ring and can't-hear badge, its name, one line (unless not [line]), its unread
 * count; the chosen one (the stage) raised. Someone talking there: the ring glows with it and the line says so, in teal; their video grows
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
    face: Dp,
    line: Boolean,
    testTag: String,
    choose: () -> Unit,
    open: () -> Unit,
) {
    // The face's box (the face in its ring) and how much wider the joined pill is (C): my face beside theirs; animated, so
    // the stage's face shrinks and grows with the list's scroll.
    val faceSize by androidx.compose.animation.core.animateDpAsState(face, tween(250), label = "row face")
    val ROW_FACE_BOX = faceSize + 8.dp
    val JOIN_EXTRA = faceSize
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
    val bg = if (chosen) 1f else 0f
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
            .fillMaxWidth().padding(horizontal = 12.dp, vertical = if (chosen) 6.dp else 1.dp)
            .shadow((3 * bg).dp, RoundedCornerShape(20.dp))
            .background(LibraryColors.Raised.copy(alpha = bg), RoundedCornerShape(20.dp))
            .semantics { selected = chosen }
            .testTag(testTag)
            .clickable(role = Role.Button) { if (!chosen) choose(); open() }
            .padding(horizontal = 10.dp, vertical = if (chosen) 8.dp else 4.dp),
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
                ) {
                    RowFace(item, faceSize)
                    // A list row's unread count on its face's corner, toward the bubble.
                    if (!chosen && item.unread > 0) Text(
                        com.chencohen.ptt.messaging.ChatList.badge(item.unread), color = Color.White, style = LibraryType.Tiny,
                        modifier = Modifier.align(Alignment.TopEnd).testTag("talk-unread-${item.chat}")
                            .background(LibraryColors.Background, CircleShape).padding(2.dp)
                            .background(com.chencohen.ptt.ui.style.Pink, CircleShape).padding(horizontal = 7.dp, vertical = 1.dp),
                    )
                    // Home or driving, as they share it (2026-12-05, hen): a small teal badge on the face's corner.
                    if (!item.group) {
                        val statusContext = androidx.compose.ui.platform.LocalContext.current
                        val statuses by remember { com.chencohen.ptt.messagingState(statusContext).map { it.status }.distinctUntilChanged() }.collectAsState(emptyMap())
                        com.chencohen.ptt.messaging.StatusRules.shown(statuses[item.chat], System.currentTimeMillis())?.let {
                            StatusBadge(it, 18.dp, Modifier.align(Alignment.BottomEnd).testTag("row-status-${item.chat}"))
                        }
                    }
                }
            }
            // A list row (2026-12-15, hen picked "B with bigger faces"): no name, its line as a bubble out of the face.
            if (!chosen) RowBubble(
                item, talker != null, if (talker != null) talkLine(item.chat, talk, nameOf, me) else null,
                if (layout == com.chencohen.ptt.talk.live.RowLive.JOINED) ticking(shownLive.clockSince.takeIf { it > 0 } ?: System.currentTimeMillis()) else null,
                Modifier.weight(1f).padding(start = 10.dp),
            ) else Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(item.name, color = if (talker != null) LibraryColors.Accent else LibraryColors.OnBackground, style = LibraryType.RowTitle.copy(fontSize = if (chosen && line) 17.sp else 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                // What is wrong first (blocked, a changed safety number, not confirmed), else the last message (the
                // chats list's line, shared); a call of theirs I didn't answer in red, now that there is no Calls tab.
                val rowLine = item.row?.let { com.chencohen.ptt.messaging.ChatList.lineOf(it) }
                val missed = com.chencohen.ptt.talk.TalkList.missedCall(item.last)
                val text = when {
                    !line && talker == null -> ""
                    talker != null -> talkLine(item.chat, talk, nameOf, me)
                    rowLine != null -> rowLineText(rowLine)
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
                    } else if (text.isNotEmpty()) {
                        Text(
                            text,
                            color = when {
                                talker != null -> LibraryColors.Accent
                                missed -> LibraryColors.Error
                                rowLine?.warning == true -> LibraryColors.Warning
                                item.unread > 0 -> LibraryColors.OnBackground
                                else -> LibraryColors.Muted
                            },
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
            // A list row's time at its end, while nothing live takes its place.
            if (!chosen && talker == null && !live.muted && layout == com.chencohen.ptt.talk.live.RowLive.NONE) item.last?.let {
                Text(rowStamp(it.at), color = LibraryColors.Muted, style = LibraryType.Tiny, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
            }
            when {
                chosen && item.unread > 0 -> Text(
                    item.unread.toString(), color = Color.White, style = LibraryType.Tiny,
                    modifier = Modifier.background(com.chencohen.ptt.ui.style.Pink, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            // Someone live to me in a chat that isn't on the stage (my push runs elsewhere), or one I silenced: its
            // Silence and Hang up on its row (as the guest rows had, 2026-12-01).
            if (!chosen && (talker != null || live.muted)) GuestButtons(item.chat, live.muted)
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
            ) { MyRowFace(me, faceSize) }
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
 * A guest row's Silence, as beside every Push, and its Hang up while it is live to me (HangUps' list), the same grey
 * button, ending the call with that chat alone.
 */
@Composable
private fun GuestButtons(chat: String, silenced: Boolean) {
    val context = LocalContext.current
    val looks by remember { com.chencohen.ptt.hangUpLookFlow(context) }.collectAsState(emptyList())
    val look = looks.firstOrNull { it.chat == chat }
    // Kept while it goes.
    val last = remember { arrayOf(look) }
    if (look != null) last[0] = look
    Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        com.chencohen.ptt.ui.contacts.SilenceButton(44.dp, silenced, "talk-guest-mute-$chat") { com.chencohen.ptt.silence(context, chat, !silenced) }
        AnimatedVisibility(look != null, enter = fadeIn(tween(300)), exit = fadeOut(tween(200))) {
            val shown = last[0] ?: return@AnimatedVisibility
            Box(Modifier.padding(start = 8.dp)) {
                com.chencohen.ptt.ui.contacts.HangUpDisc(44.dp, "talk-guest-hang-up-$chat", com.chencohen.ptt.ui.contacts.hangUpLabel(listOf(shown)), null) { if (!com.chencohen.ptt.endPretended(chat)) com.chencohen.ptt.endCall(context, chat) }
            }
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
private fun MyRowFace(me: String, size: Dp) {
    val face = com.chencohen.ptt.ui.face.faceOf("")
    val you = stringResource(R.string.talk_you)
    if (face != null) {
        androidx.compose.foundation.Image(
            face, you, contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            modifier = Modifier.size(size).clip(CircleShape),
        )
    } else Avatar(me, size)
}

@Composable
private fun RowFace(item: TalkListItem, size: Dp) {
    if (item.group) GroupAvatar(item.name, item.groupPicture, size, item.row?.group?.let(com.chencohen.ptt.messaging.GroupRing::people).orEmpty())
    else HearFace(item.chat, size) { Avatar(item.chat, size) }
}

/**
 * No contact or group yet: the cards (a pair request may be waiting), one line, and New chat (add a contact, a group,
 * invite a friend). No Push, no writing bubble.
 */
@Composable
private fun Empty(modifier: Modifier, cards: @Composable () -> Unit, add: () -> Unit) {
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 64.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.quick_talk_title), color = LibraryColors.OnBackground, style = LibraryType.PageTitle, modifier = Modifier.weight(1f).semantics { heading() })
            HeaderButton(LibraryIcons.Plus, stringResource(R.string.chats_new), "talk-add", add)
        }
        cards()
        Column(Modifier.fillMaxWidth().weight(1f).padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.chats_empty), color = LibraryColors.Muted, style = LibraryType.Body, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text(
                stringResource(R.string.chats_new),
                color = LibraryColors.OnBackground, style = LibraryType.RowTitle,
                modifier = Modifier.padding(top = 20.dp)
                    .background(LibraryColors.Raised, CircleShape)
                    .clickable(role = Role.Button, onClick = add)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            )
        }
    }
}

/**
 * A list row's middle (2026-12-15, hen picked option B of project files chat-list-faces/, "b with bigger faces"): no
 * name, the face says who it is (a group or a contact without a face keeps a small one, TalkList.nameShown); the line
 * is a bubble out of the face, as in the chat: theirs plain beside the face, mine tinted at the far side; someone
 * talking in teal; a missed call in red, a changed safety number in orange, unread in bold.
 */
@Composable
private fun RowBubble(item: TalkListItem, talking: Boolean, talkText: String?, clock: String?, modifier: Modifier) {
    val hasFace = item.group || com.chencohen.ptt.ui.face.faceOf(item.chat) != null
    val rowLine = item.row?.let { com.chencohen.ptt.messaging.ChatList.lineOf(it) }
    val missed = com.chencohen.ptt.talk.TalkList.missedCall(item.last)
    val mine = rowLine != null && rowLine.kind == com.chencohen.ptt.messaging.RowLineKind.LAST && rowLine.mine && !talking && clock == null
    val text = when {
        clock != null -> clock
        talkText != null -> talkText
        rowLine == null -> item.last?.let { previewOf(it) }.orEmpty()
        // Mine is said by where the bubble is, not "You: ".
        mine -> previewOf(rowLine.last!!)
        else -> rowLineText(rowLine)
    }
    Column(modifier, horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        if (com.chencohen.ptt.talk.TalkList.nameShown(item.group, hasFace)) Text(
            item.name, color = if (talking) LibraryColors.Accent else LibraryColors.Muted,
            style = LibraryType.Small.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
        if (text.isNotEmpty()) {
            val shape = if (mine) RoundedCornerShape(18.dp, 4.dp, 18.dp, 18.dp) else RoundedCornerShape(4.dp, 18.dp, 18.dp, 18.dp)
            Text(
                text,
                color = when {
                    talking -> LibraryColors.Accent
                    missed -> LibraryColors.Error
                    rowLine?.warning == true -> LibraryColors.Warning
                    item.unread > 0 || mine -> LibraryColors.OnBackground
                    else -> LibraryColors.OnBackground.copy(alpha = 0.8f)
                },
                style = LibraryType.Small.copy(fontSize = 14.sp, fontWeight = if (item.unread > 0 || talking) FontWeight.SemiBold else FontWeight.Normal),
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("talk-bubble-${item.chat}")
                    .background(
                        when {
                            talking || mine -> LibraryColors.Accent.copy(alpha = 0.14f)
                            else -> LibraryColors.Raised
                        },
                        shape,
                    )
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            )
        }
    }
}

/** A list row's time: the clock today, the weekday this week, else the date (TalkList.stamp). */
@Composable
private fun rowStamp(at: Long): String {
    val context = LocalContext.current
    val midnight = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
    val flags = when (com.chencohen.ptt.talk.TalkList.stamp(at, midnight)) {
        com.chencohen.ptt.talk.RowStamp.CLOCK -> android.text.format.DateUtils.FORMAT_SHOW_TIME
        com.chencohen.ptt.talk.RowStamp.WEEKDAY -> android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY or android.text.format.DateUtils.FORMAT_ABBREV_WEEKDAY
        com.chencohen.ptt.talk.RowStamp.DATE -> android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_NO_YEAR or android.text.format.DateUtils.FORMAT_ABBREV_MONTH
    }
    return android.text.format.DateUtils.formatDateTime(context, at, flags)
}
