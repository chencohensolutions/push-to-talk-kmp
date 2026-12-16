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
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import kotlinx.coroutines.launch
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
    /** The chats in the archive, the latest first (ChatArchive; 2026-12-16, hen): off the list, behind its pill. */
    archived: List<String> = emptyList(),
    /** A face's long press: Move to archive (with Undo), or back to the list. */
    archive: (String, Boolean) -> Unit = { _, _ -> },
    /** The "Archive · n" pill: the archive's page. */
    openArchive: () -> Unit = {},
    /** A face's long press: its page (a contact's, a group's). */
    openPage: (String) -> Unit = {},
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
    val list = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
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
    val archivedSet = archived.toSet()
    // Someone talking to me from the archive brings the chat back to the list (the archive never silences).
    val archiveNow = androidx.compose.runtime.rememberUpdatedState(archive)
    LaunchedEffect(talkingTo, archivedSet) { talkingTo.filter { it in archivedSet }.forEach { archiveNow.value(it, false) } }
    // The chat on the stage moved to the archive (from its page): the stage takes the latest left.
    var archivedBefore by remember { mutableStateOf(archivedSet) }
    LaunchedEffect(archivedSet) {
        if (asked != null && asked in archivedSet && asked !in archivedBefore) asked = null
        archivedBefore = archivedSet
    }
    val chosen = com.chencohen.ptt.talk.live.TalkTabChoice.chosen(items.map { it.chat }, busy, started, asked, archivedSet) ?: return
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
    val rows = com.chencohen.ptt.talk.TalkList.rows(items.map { it.chat }, chosen, if (searching) query else "", archivedSet) { c -> byChat[c]?.name.orEmpty() }
    // What the stage and the list show, read where they are drawn: they are drawn inside the chat's screen, which may
    // hold on to an older copy of the lambda that draws them.
    val ui = androidx.compose.runtime.rememberUpdatedState(
        RowsUi(
            byChat, rows, chosen, busy, talk, view, items.associate { it.chat to ringOf(it.chat) }, searching && query.isNotBlank(),
            if (searching && query.isNotBlank()) emptyList() else archived.filter { it != chosen },
        ),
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
    val openPageNow = androidx.compose.runtime.rememberUpdatedState(openPage)
    val openArchiveNow = androidx.compose.runtime.rememberUpdatedState(openArchive)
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
                menu = CellMenu(
                    archive = { c, on -> archiveNow.value(c, on) },
                    openPage = { c -> openPageNow.value(c) },
                    openArchive = { openArchiveNow.value() },
                ),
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
    /** The chats behind the "Archive · n" pill at the list's end, the latest first (none while searching). */
    val archived: List<String>,
)

/** What a face's long press offers, and the archive's pill. */
internal class CellMenu(
    val archive: (chat: String, on: Boolean) -> Unit,
    val openPage: (String) -> Unit,
    val openArchive: () -> Unit,
)

/**
 * The stage (the chosen chat, raised), then the list: the cards, everyone else two across (2026-12-16, hen picked
 * option A of project files chat-list-archive/, "A but the main face should be bigger than the others"), then the
 * archive's pill.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun StageAndList(
    ui: androidx.compose.runtime.State<RowsUi>,
    list: androidx.compose.foundation.lazy.grid.LazyGridState,
    me: String,
    nameOf: (String) -> String,
    choose: (String) -> Unit,
    open: (String) -> Unit,
    cards: @Composable () -> Unit,
    overlay: @Composable () -> Unit,
    menu: CellMenu,
) {
    val u = ui.value
    // Scrolling down shrinks the stage to a slim card (its face small and beside its name, no line), never away
    // (2026-12-16, hen: "when scrolling down the stage should become more compact"), as a collapsing bar does: the
    // finger's move goes to the stage first, then to the list; back down, to the list until its top, then to the stage.
    // Driven by the finger, not by where the list is, so the list's own size changing as the stage shrinks can't push
    // it back (the first build did: hen, "i can't scroll down").
    val density = androidx.compose.ui.platform.LocalDensity.current
    val range = with(density) { STAGE_COLLAPSE.toPx() }
    val collapse = remember { androidx.compose.animation.core.Animatable(0f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val connection = remember(range) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (available.y >= 0f) return androidx.compose.ui.geometry.Offset.Zero
                val taken = minOf(range - collapse.value, -available.y)
                if (taken <= 0f) return androidx.compose.ui.geometry.Offset.Zero
                scope.launch { collapse.snapTo(collapse.value + taken) }
                return androidx.compose.ui.geometry.Offset(0f, -taken)
            }

            override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (available.y <= 0f) return androidx.compose.ui.geometry.Offset.Zero
                val taken = minOf(collapse.value, available.y)
                if (taken <= 0f) return androidx.compose.ui.geometry.Offset.Zero
                scope.launch { collapse.snapTo(collapse.value - taken) }
                return androidx.compose.ui.geometry.Offset(0f, taken)
            }

            override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                // Never left half way: to whichever end is nearer.
                val v = collapse.value
                if (v > 0f && v < range) collapse.animateTo(if (v > range / 2) range else 0f, tween(200))
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }
    }
    val centred = if (range > 0f) 1f - (collapse.value / range).coerceIn(0f, 1f) else 1f
    Box(Modifier.fillMaxSize().nestedScroll(connection)) {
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
                        item, busy = v.busy, talk = v.talk, live = v.view.chat(item.chat), me = me, nameOf = nameOf,
                        ring = v.rings[item.chat] ?: 0, centred = centred, testTag = "talk-stage",
                        open = { open(item.chat) },
                    )
                }
            }
            val full = androidx.compose.foundation.lazy.grid.GridItemSpan(2)
            androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                androidx.compose.foundation.lazy.grid.GridCells.Fixed(2),
                Modifier.weight(1f).fillMaxWidth(), state = list,
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp + (if (stage == null) callRoom else 0f).dp, bottom = 12.dp),
            ) {
                item(key = "cards", span = { full }) { cards() }
                val rows = ui.value.rows
                items(rows.size, key = { rows[it] }) { i -> TalkCell(ui, rows[i], me, nameOf, choose, open, menu, Modifier.animateItem()) }
                if (rows.isEmpty() && ui.value.searched) {
                    item(key = "none", span = { full }) {
                        Text(
                            stringResource(R.string.talk_search_none), color = LibraryColors.Muted, style = LibraryType.Body,
                            modifier = Modifier.fillMaxWidth().padding(24.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
                val archived = ui.value.archived
                if (archived.isNotEmpty()) item(key = "archive", span = { full }) {
                    ArchivePill(archived, ui.value.byChat, menu.openArchive, Modifier.animateItem())
                }
            }
        }
        // What's left of the chat's live row here: who can't hear me, "Make it a call".
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) { overlay() }
    }
}

/** The archive's pill at the list's end: "Archive · 3" and the small faces of who is in it (the latest first). */
@Composable
private fun ArchivePill(archived: List<String>, byChat: Map<String, TalkListItem>, open: () -> Unit, modifier: Modifier) {
    val label = stringResource(R.string.talk_archive_pill, archived.size)
    Box(modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
        Row(
            Modifier.clip(CircleShape).background(LibraryColors.Raised, CircleShape)
                .testTag("talk-archive")
                .clickable(role = Role.Button, onClick = open)
                .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(LibraryIcons.Stack, null, tint = LibraryColors.Muted, modifier = Modifier.size(18.dp))
            Text(label, color = LibraryColors.OnBackground, style = LibraryType.Body, modifier = Modifier.padding(horizontal = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
                com.chencohen.ptt.messaging.ChatArchive.pillFaces(archived, 3).forEach { c ->
                    byChat[c]?.let { item ->
                        Box(Modifier.size(28.dp).background(LibraryColors.Raised, CircleShape).padding(2.dp)) { RowFace(item, 24.dp) }
                    }
                }
            }
        }
    }
}

/**
 * One chat in the list, half the width (2026-12-16, hen, option A): its face (112 dp) with its ring and badges in the
 * middle, its last message as a bubble under it (theirs plain, mine teal-tinted, in the same place: nothing flips
 * sides), and a small line with the time (a group's or a face-less contact's name before it). One touch opens the chat;
 * a long press offers Move to archive and its page. Someone talking: the cell turns teal, the face glows, and Silence
 * and Hang up sit on the face's lower corners; their video grows under the bubble.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TalkCell(
    ui: androidx.compose.runtime.State<RowsUi>,
    chat: String,
    me: String,
    nameOf: (String) -> String,
    choose: (String) -> Unit,
    open: (String) -> Unit,
    menu: CellMenu,
    modifier: Modifier,
) {
    val u = ui.value
    val item = u.byChat[chat] ?: return
    val live = u.view.chat(chat)
    val talk = u.talk
    val talker = live.talkers.lastOrNull { it.user != me }
    val arriving by com.chencohen.ptt.talk.LiveTalkVideo.arriving.collectAsState()
    val roomVideo = talker?.let { arriving[it.identity] }
    val clipVideo = talk.playing?.takeIf { it.chat == chat && it.video && it.from != me } != null
    val theirVideoNow = roomVideo != null || clipVideo
    val glow = rememberInfiniteTransition(label = "talking")
    val pulse by glow.animateFloat(0.35f, 0.9f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "talking pulse")
    val lit by animateFloatAsState(if (talker != null) 1f else 0f, tween(300), label = "cell lit")
    var menuShown by remember { mutableStateOf(false) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val inView = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    LaunchedEffect(theirVideoNow) {
        if (theirVideoNow) {
            delay(320)
            inView.bringIntoView()
        }
    }
    Box(modifier.padding(4.dp)) {
        Column(
            Modifier.bringIntoViewRequester(inView)
                .onGloballyPositioned { com.chencohen.ptt.ui.contacts.TalkTabMove.rowTops[chat] = it.positionInWindow().y }
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(LibraryColors.Accent.copy(alpha = 0.12f * lit), RoundedCornerShape(24.dp))
                .testTag("talk-row-$chat")
                .combinedClickable(
                    role = Role.Button,
                    onLongClickLabel = stringResource(R.string.talk_archive_move),
                    onLongClick = {
                        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                        menuShown = true
                    },
                ) { choose(chat); open(chat) }
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(CELL_FACE + 8.dp)) {
                Box(
                    Modifier.matchParentSize()
                        .then(if (talker != null) Modifier.background(LibraryColors.Accent.copy(alpha = 0.18f * pulse), CircleShape) else Modifier)
                        .morphRing(if (talker != null) 2 else (u.rings[chat] ?: 0), LibraryColors.Accent, width = if (talker != null) 3.dp else 2.dp),
                    contentAlignment = Alignment.Center,
                ) { RowFace(item, CELL_FACE) }
                if (item.unread > 0) Text(
                    com.chencohen.ptt.messaging.ChatList.badge(item.unread), color = Color.White, style = LibraryType.Tiny,
                    modifier = Modifier.align(Alignment.TopEnd).testTag("talk-unread-$chat")
                        .background(LibraryColors.Background, CircleShape).padding(2.dp)
                        .background(com.chencohen.ptt.ui.style.Pink, CircleShape).padding(horizontal = 7.dp, vertical = 1.dp),
                )
                if (talker != null || live.muted) {
                    CellLiveButtons(chat, live.muted, Modifier.align(Alignment.BottomCenter))
                } else if (!item.group) {
                    // Home or driving, as they share it (2026-12-05, hen): a small teal badge on the face's corner.
                    val statusContext = LocalContext.current
                    val statuses by remember { com.chencohen.ptt.messagingState(statusContext).map { it.status }.distinctUntilChanged() }.collectAsState(emptyMap())
                    com.chencohen.ptt.messaging.StatusRules.shown(statuses[chat], System.currentTimeMillis())?.let {
                        StatusBadge(it, 22.dp, Modifier.align(Alignment.BottomEnd).testTag("row-status-$chat"))
                    }
                }
            }
            RowBubble(
                item, talker != null, if (talker != null) talkLine(chat, talk, nameOf, me) else null, null,
                Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            // The small line under it: a group's or a face-less contact's name, then the time.
            val hasFace = item.group || com.chencohen.ptt.ui.face.faceOf(chat) != null
            val nameShown = com.chencohen.ptt.talk.TalkList.nameShown(item.group, hasFace)
            val stamp = if (talker == null) item.last?.let { rowStamp(it.at) } else null
            val caption = listOfNotNull(item.name.takeIf { nameShown }, stamp).joinToString(" · ")
            if (caption.isNotEmpty()) Text(
                caption, color = if (talker != null) LibraryColors.Accent else LibraryColors.Muted, style = LibraryType.Tiny,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp),
            )
            AnimatedVisibility(
                theirVideoNow,
                enter = fadeIn(tween(300)) + expandVertically(tween(300), expandFrom = Alignment.Top),
                exit = fadeOut(tween(250)) + shrinkVertically(tween(300), shrinkTowards = Alignment.Top),
            ) {
                Box(Modifier.padding(top = 8.dp)) {
                    VideoTile(nameOf(talker?.user ?: chat), talker?.since ?: System.currentTimeMillis(), mine = false) {
                        if (roomVideo != null) RoomVideoView(roomVideo, Modifier.fillMaxSize()) else TalkVideoView(Modifier.fillMaxSize(), cover = true)
                    }
                }
            }
        }
        CellMenuPopup(menuShown, { menuShown = false }, item.name, archived = false, archive = { menu.archive(chat, true) }, openPage = { menu.openPage(chat) })
    }
}

/** A face's long press: Move to archive (or Back to the list, on the archive's page), and its page. */
@Composable
internal fun CellMenuPopup(shown: Boolean, dismiss: () -> Unit, name: String, archived: Boolean, archive: () -> Unit, openPage: () -> Unit) {
    androidx.compose.material3.DropdownMenu(expanded = shown, onDismissRequest = dismiss) {
        androidx.compose.material3.DropdownMenuItem(
            text = { Text(stringResource(if (archived) R.string.talk_archive_back else R.string.talk_archive_move)) },
            leadingIcon = { Icon(LibraryIcons.Stack, null) },
            modifier = Modifier.testTag(if (archived) "talk-unarchive" else "talk-archive-move"),
            onClick = { dismiss(); archive() },
        )
        androidx.compose.material3.DropdownMenuItem(
            text = { Text(stringResource(R.string.talk_archive_page, name)) },
            leadingIcon = { Icon(LibraryIcons.Person, null) },
            onClick = { dismiss(); openPage() },
        )
    }
}

/**
 * A cell's Silence and Hang up while someone is live to me there (or I silenced them), on the face's lower corners: the
 * same buttons as beside every Push, smaller.
 */
@Composable
private fun CellLiveButtons(chat: String, silenced: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val looks by remember { com.chencohen.ptt.hangUpLookFlow(context) }.collectAsState(emptyList())
    val look = looks.firstOrNull { it.chat == chat }
    val last = remember { arrayOf(look) }
    if (look != null) last[0] = look
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        com.chencohen.ptt.ui.contacts.SilenceButton(38.dp, silenced, "talk-guest-mute-$chat") { com.chencohen.ptt.silence(context, chat, !silenced) }
        Spacer(Modifier.weight(1f))
        AnimatedVisibility(look != null, enter = fadeIn(tween(300)), exit = fadeOut(tween(200))) {
            val shown = last[0] ?: return@AnimatedVisibility
            com.chencohen.ptt.ui.contacts.HangUpDisc(38.dp, "talk-guest-hang-up-$chat", com.chencohen.ptt.ui.contacts.hangUpLabel(listOf(shown)), null) { if (!com.chencohen.ptt.endPretended(chat)) com.chencohen.ptt.endCall(context, chat) }
        }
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

/**
 * The faces' sizes (2026-12-16, hen: "A but the main face should be bigger than the others"): the stage's, bigger than
 * the list's, and slim once the list is scrolled; a cell's in the list, two across.
 */
private val STAGE_FACE = 140.dp
private val STAGE_FACE_SLIM = 44.dp
/** How far the finger moves to shrink the stage from big to slim (about the difference in its height). */
private val STAGE_COLLAPSE = 170.dp
private val CELL_FACE = 112.dp

/**
 * The stage: the chosen chat, raised (2026-12-16, hen, option A): its face (140 dp) in the middle with its ring, its name
 * and its line under it, centred. Scrolling the list makes it [compact]: the face small at the start with its name
 * beside it, no line, one move (250 ms). Someone talking there: the ring glows with it and the line says so, in teal;
 * their video grows under it (300 ms). Mine: my face beside theirs (in one joined pill while we are both hands-free,
 * the call clock in place of the line), my camera's box at the end while I send video, and who can't hear me under
 * the name; my voice pill is in the live row at the bottom only (2026-11-30, hen).
 */
@Composable
private fun TalkRow(
    item: TalkListItem,
    busy: Boolean,
    talk: TalkUiState,
    live: com.chencohen.ptt.talk.live.ChatLive,
    me: String,
    nameOf: (String) -> String,
    ring: Int,
    /** How centred it is: 1 the big stage, 0 the slim card (StageAndList, with the finger); the face's size and every place follow it. */
    centred: Float,
    testTag: String,
    open: () -> Unit,
) {
    val compact = centred < 0.5f
    val faceSize = STAGE_FACE_SLIM + (STAGE_FACE - STAGE_FACE_SLIM) * centred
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
    // A stage grown with video is scrolled whole into view once it has grown.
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
            .fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .shadow(3.dp, RoundedCornerShape(24.dp))
            .background(LibraryColors.Raised, RoundedCornerShape(24.dp))
            .semantics { selected = true }
            .testTag(testTag)
            .clickable(role = Role.Button) { open() }
            .padding(horizontal = 12.dp, vertical = 8.dp + 6.dp * centred),
    ) {
        // The pill (2026-11-30, hen's "row-pill" mock; the shared TalkRowLive decides): option A, my face beside theirs;
        // option C, my face joined to theirs, one pill, the call clock in place of the line. Between them one move: my
        // face glides, the pill grows, the line crossfades (300 ms).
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
        val gap = 12.dp
        StageLayout(centred, gap) {
            // The faces: theirs, and mine beside it (A) or joined to it in one pill (C).
            Box(Modifier.width(ROW_FACE_BOX + JOIN_EXTRA * joinedP + (ROW_FACE_BOX + gap) * endP).height(ROW_FACE_BOX)) {
                if (joinedP > 0f) Box(
                    Modifier.width(ROW_FACE_BOX + JOIN_EXTRA * joinedP).height(ROW_FACE_BOX).graphicsLayer { alpha = joinedP }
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
                    // Home or driving, as they share it (2026-12-05, hen): a small teal badge on the face's corner.
                    if (!item.group) {
                        val statusContext = androidx.compose.ui.platform.LocalContext.current
                        val statuses by remember { com.chencohen.ptt.messagingState(statusContext).map { it.status }.distinctUntilChanged() }.collectAsState(emptyMap())
                        com.chencohen.ptt.messaging.StatusRules.shown(statuses[item.chat], System.currentTimeMillis())?.let {
                            StatusBadge(it, 18.dp + 6.dp * centred, Modifier.align(Alignment.BottomEnd).testTag("row-status-${item.chat}"))
                        }
                    }
                }
                if (mineP > 0f) Box(
                    Modifier.align(Alignment.CenterStart).offset(x = JOIN_EXTRA * joinedP + (ROW_FACE_BOX + gap) * endP).size(ROW_FACE_BOX)
                        .graphicsLayer { alpha = mineP }
                        .oneRing(myColour, shownLive.myConnecting, talking = false, fill = if (shownLive.meFilled) 1f else 0f, pulse = 0f),
                    contentAlignment = Alignment.Center,
                ) { MyRowFace(me, faceSize) }
            }
            // Its name, its line (or the call clock), who can't hear me: centred under the face, or beside it.
            Column(horizontalAlignment = if (centred > 0.5f) Alignment.CenterHorizontally else Alignment.Start) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.name, color = if (talker != null) LibraryColors.Accent else LibraryColors.OnBackground,
                        style = LibraryType.RowTitle.copy(fontSize = (16 + 3 * centred).sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (item.unread > 0) Text(
                        item.unread.toString(), color = Color.White, style = LibraryType.Tiny,
                        modifier = Modifier.padding(start = 8.dp).background(com.chencohen.ptt.ui.style.Pink, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                // What is wrong first (blocked, a changed safety number, not confirmed), else the last message (the
                // chats list's line, shared); a call of theirs I didn't answer in red, now that there is no Calls tab.
                val rowLine = item.row?.let { com.chencohen.ptt.messaging.ChatList.lineOf(it) }
                val missed = com.chencohen.ptt.talk.TalkList.missedCall(item.last)
                val text = when {
                    compact && talker == null -> ""
                    talker != null -> talkLine(item.chat, talk, nameOf, me)
                    rowLine != null -> rowLineText(rowLine)
                    else -> item.last?.let { previewOf(it) }.orEmpty()
                }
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
                if (own != null) {
                    val hearIn = LocalHearIn.current
                    val told = talk.heard[own.clip].orEmpty()
                    val listeners = (if (item.group) item.members else listOf(item.chat)).map { u -> PushListener(u, nameOf(u), hearIn(item.chat, u), told[u] ?: 0) }
                    PushHearChip(own.clip, listeners, item.group)
                }
            }
        }
        // Video on the stage: theirs at the start side, grown out of their face; mine at the end.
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
 * The stage's two parts, the faces and the words, between two places as [centred] goes from 0 to 1: beside each other
 * at the start (the slim card), or the faces centred with the words centred under them. One layout, so the face
 * glides from one place to the other rather than jumping (both directions mirror in right-to-left).
 */
@Composable
private fun StageLayout(centred: Float, gap: Dp, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content, Modifier.fillMaxWidth()) { measurables, constraints ->
        val width = constraints.maxWidth
        val faces = measurables[0].measure(androidx.compose.ui.unit.Constraints(maxWidth = width))
        val gapPx = gap.roundToPx()
        // Beside the faces the words have what is left; under them, the whole width.
        val besideMax = (width - faces.width - gapPx).coerceAtLeast(0)
        val wordsMax = (besideMax + (width - besideMax) * centred).toInt()
        val words = measurables[1].measure(androidx.compose.ui.unit.Constraints(maxWidth = wordsMax))
        val rowHeight = maxOf(faces.height, words.height)
        val columnHeight = faces.height + gapPx / 2 + words.height
        val height = (rowHeight + (columnHeight - rowHeight) * centred).toInt()
        fun lerp(a: Int, b: Int) = (a + (b - a) * centred).toInt()
        layout(width, height) {
            faces.placeRelative(lerp(0, (width - faces.width) / 2), lerp((rowHeight - faces.height) / 2, 0))
            words.placeRelative(
                lerp(faces.width + gapPx, (width - words.width) / 2),
                lerp((rowHeight - words.height) / 2, faces.height + gapPx / 2),
            )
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
 * A cell's bubble under its face (2026-12-16, hen picked option A of project files chat-list-archive/; the bubble came
 * with 2026-12-15's "b with bigger faces"): the face says who it is; the line is a bubble, centred, as in the chat:
 * theirs plain, mine teal-tinted with its ticks' place the same (nothing flips sides); someone talking in teal; a missed
 * call in red, a changed safety number in orange, unread in bold. A group's or a face-less contact's name is on the
 * small line under it (TalkCell).
 */
@Composable
private fun RowBubble(item: TalkListItem, talking: Boolean, talkText: String?, clock: String?, modifier: Modifier) {
    val rowLine = item.row?.let { com.chencohen.ptt.messaging.ChatList.lineOf(it) }
    val missed = com.chencohen.ptt.talk.TalkList.missedCall(item.last)
    val mine = rowLine != null && rowLine.kind == com.chencohen.ptt.messaging.RowLineKind.LAST && rowLine.mine && !talking && clock == null
    val text = when {
        clock != null -> clock
        talkText != null -> talkText
        rowLine == null -> item.last?.let { previewOf(it) }.orEmpty()
        // Mine is said by its tint, not "You: ".
        mine -> previewOf(rowLine.last!!)
        else -> rowLineText(rowLine)
    }
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        if (text.isNotEmpty()) {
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
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.testTag("talk-bubble-${item.chat}")
                    .background(
                        when {
                            talking || mine -> LibraryColors.Accent.copy(alpha = 0.14f)
                            else -> LibraryColors.Raised
                        },
                        RoundedCornerShape(18.dp),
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

/**
 * The archive's page (2026-12-16, hen; option A of project files chat-list-archive/), over home from the list's
 * "Archive · n" pill: the archived chats in the list's cells, two across, the latest first, with no stage and no Push
 * (it is for looking; home is for talking). A line at the top says the rule once: a message or a push brings a chat
 * back by itself. A touch opens the chat; a long press offers Back to the list and its page.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ArchivePage(items: List<TalkListItem>, back: () -> Unit, open: (String) -> Unit, unarchive: (String) -> Unit, openPage: (String) -> Unit) {
    // Emptied (the last one back on the list): back to home.
    LaunchedEffect(items.isEmpty()) { if (items.isEmpty()) back() }
    com.chencohen.ptt.ui.style.SettingsScaffold(stringResource(R.string.talk_archive_title), back) {
        com.chencohen.ptt.ui.style.PageNote(stringResource(R.string.talk_archive_note), top = 4, bottom = 8)
        items.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                pair.forEach { item ->
                    var menuShown by remember { mutableStateOf(false) }
                    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
                    Box(Modifier.weight(1f).padding(4.dp)) {
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                                .testTag("archive-row-${item.chat}")
                                .combinedClickable(
                                    role = Role.Button,
                                    onLongClickLabel = stringResource(R.string.talk_archive_back),
                                    onLongClick = {
                                        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                        menuShown = true
                                    },
                                ) { open(item.chat) }
                                .padding(horizontal = 6.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(Modifier.size(CELL_FACE + 8.dp), contentAlignment = Alignment.Center) { RowFace(item, CELL_FACE) }
                            RowBubble(item, false, null, null, Modifier.fillMaxWidth().padding(top = 8.dp))
                            val hasFace = item.group || com.chencohen.ptt.ui.face.faceOf(item.chat) != null
                            val caption = listOfNotNull(
                                item.name.takeIf { com.chencohen.ptt.talk.TalkList.nameShown(item.group, hasFace) },
                                item.last?.let { rowStamp(it.at) },
                            ).joinToString(" · ")
                            if (caption.isNotEmpty()) Text(
                                caption, color = LibraryColors.Muted, style = LibraryType.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp),
                            )
                        }
                        CellMenuPopup(menuShown, { menuShown = false }, item.name, archived = true, archive = { unarchive(item.chat) }, openPage = { openPage(item.chat) })
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
