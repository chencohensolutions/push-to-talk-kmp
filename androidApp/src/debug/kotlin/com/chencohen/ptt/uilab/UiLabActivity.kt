package com.chencohen.ptt.uilab

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.talk.live.CallCard
import com.chencohen.ptt.talk.live.CallCard.Way
import com.chencohen.ptt.talk.live.CallEnded
import com.chencohen.ptt.ui.contacts.HangUpDisc
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryShapes
import com.chencohen.ptt.ui.style.LibraryTheme
import com.chencohen.ptt.ui.style.LibraryType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The UI lab (debug builds only; docs/screens/ui-lab.md): a pretend phone with the hands-free call's pill and card
 * (CallCard) over a pretend chat, a second chat and the Talk home list, and a panel of buttons to make the pretend
 * people talk, so the design's moves can be felt before it is wired into the app. No server, microphone or camera.
 */
class UiLabActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val state = LabState()
        setContent {
            LibraryTheme {
                @OptIn(ExperimentalComposeUiApi::class)
                Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }.background(LibraryColors.Background)) { UiLab(state) }
            }
        }
        grabFrames(intent)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        grabFrames(intent)
    }

    /** Every frame shown for `--el frames <ms>` (DebugFrames). */
    private fun grabFrames(intent: android.content.Intent?) {
        com.chencohen.ptt.DebugFrames.grab(this, intent?.getLongExtra("frames", 0L) ?: 0L)
        // `--ez trace true`: the lab's moves in the log, as the app's (DebugFrames.trace).
        if (intent?.hasExtra("trace") == true) com.chencohen.ptt.DebugFrames.trace(intent.getBooleanExtra("trace", true))
    }
}

private const val HEADER = 56f

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun UiLab(state: LabState) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val writing = remember { FocusRequester() }
    val ime = WindowInsets.isImeVisible
    // Full screen is the whole of the phone, immersive (no system bars); the lab's panel steps aside.
    val activity = androidx.activity.compose.LocalActivity.current!!
    LaunchedEffect(state.full) {
        val bars = androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (state.full) {
            bars.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        } else {
            bars.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            state.fullSheet = false
        }
    }
    val phone: @Composable (Modifier) -> Unit = { modifier ->
        BoxWithConstraints(modifier.clip(RoundedCornerShape(0.dp))) {
            val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding().value
            // Outside the app there is no header: the floating window's call sits just under the status bar
            // (the pill 4 dp under it, the card hanging from it the same).
            val line = when {
                state.screen != LabScreen.OUTSIDE -> top + HEADER
                else -> top - CallCard.HANG + 4f
            }
            val bottom = if (state.full) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().value else 0f
            val screen = CallCard.Screen(maxWidth.value, maxHeight.value, top, line, bottom = bottom)
            PretendPhone(state, screen, writing)
        }
    }
    val panel: @Composable (Boolean) -> Unit = { side ->
        LaunchedEffect(ime) { if (!ime) state.panelOverKeyboard = false }
        LabPanel(state, open = if (ime) state.panelOverKeyboard else state.panelOpen, ime = ime, side = side, keyboard = {
            if (ime) { focus.clearFocus(); keyboard?.hide() } else { writing.requestFocus(); keyboard?.show() }
        })
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        when {
            state.full -> phone(Modifier.fillMaxSize())
            landscape -> Row(Modifier.fillMaxSize().imePadding()) {
                phone(Modifier.weight(1f).fillMaxHeight())
                panel(true)
            }
            else -> Column(Modifier.fillMaxSize().imePadding()) {
                phone(Modifier.weight(1f).fillMaxWidth())
                panel(false)
            }
        }
    }
}

@Composable
private fun PretendPhone(state: LabState, screen: CallCard.Screen, writing: FocusRequester) {
    val ms = if (state.slow) 1200 else 300
    val plan = state.plan()
    val placed = CallCard.place(plan, screen, state.full && plan.call, state.fullUi, state.mineAt, ear = plan.call && state.person(LabState.ME).way.let { it == CallCard.Way.VOICE || it == CallCard.Way.VIDEO })
    if (!plan.call && state.full) state.full = false
    LaunchedEffect(state.full) { if (state.full) state.fullUi = true }
    val shown = if (state.endingAway) state.ending?.away() else state.ending
    // No bar outside the app: their push gets Silence at its end, a tap opens the drawer, and when it ends it is the chip
    // for 10 s with its Push to answer (FloatChip.SHOW_MS), as FloatingCall draws it over other apps.
    val theirPush = state.chatPeople.filter { !it.mine && it.way == CallCard.Way.PUSH }.map { it.user }
    val lastPush = remember { arrayOfNulls<String>(1) }
    LaunchedEffect(theirPush, state.noBar) {
        if (theirPush.isNotEmpty()) { lastPush[0] = theirPush.last(); state.chip = null; return@LaunchedEffect }
        val user = lastPush[0]
        lastPush[0] = null
        if (!state.noBar) { state.chip = null; return@LaunchedEffect }
        if (user == null || state.drawer != null || state.chatPeople.any { it.way != CallCard.Way.OFF }) return@LaunchedEffect
        state.chip = com.chencohen.ptt.talk.live.ChipItem("lab", user, System.currentTimeMillis())
    }
    // Its time over: not while its Push is held; a fresh 10 s after.
    LaunchedEffect(state.chip) {
        val c = state.chip?.takeIf { !it.holding } ?: return@LaunchedEffect
        delay((c.until - System.currentTimeMillis()).coerceAtLeast(0L))
        state.chip = null
    }
    val myWay = state.person(LabState.ME).way
    val floating = if (!state.noBar) null else com.chencohen.ptt.ui.live.FloatingPush(
        state.chip, state.silenced, unread = 2,
        onPill = { state.drawer = state.chip?.user ?: theirPush.lastOrNull(); state.chip = null },
        onSilence = { _, on -> state.silenced = on },
        onAway = { _, _ -> state.chip = null },
        onHold = { _, on, send ->
            val at = System.currentTimeMillis()
            state.chip = state.chip?.copy(holding = on, since = at, repliedAt = if (!on && send) at else 0L)
        },
        cantHear = false,
        run = state.pillRun && myWay != CallCard.Way.OFF,
        mute = when (myWay) {
            CallCard.Way.VOICE -> com.chencohen.ptt.talk.live.MuteGesture.Target.CAMERA_ON
            CallCard.Way.VIDEO -> com.chencohen.ptt.talk.live.MuteGesture.Target.CAMERA_OFF
            else -> null
        },
        onLock = { _, kind ->
            state.chip = null
            state.pillRun = true
            state.set(LabState.ME, if (kind == com.chencohen.ptt.talk.live.LockKind.VIDEO) CallCard.Way.VIDEO else CallCard.Way.VOICE)
        },
        onCamera = { _, on -> state.set(LabState.ME, if (on) CallCard.Way.VIDEO else CallCard.Way.VOICE) },
        onStop = { _ -> state.pillRun = false; state.set(LabState.ME, CallCard.Way.OFF) },
        onWarm = { _, _ -> },
        onAskCamera = { _ -> },
    )
    val target = com.chencohen.ptt.ui.live.FloatingPush.targets(labTargets(placed, shown, screen.width), plan, floating, floating?.run == true, state.chip?.user, state.chip?.holding == true, screen)
    val motion = remember { LabMotion("lab") }
    LaunchedEffect(target, ms) { motion.go(target, ms) }
    // My small window under a finger: it is where the finger puts it, at once (no glide behind it).
    state.mineDrag?.let { (x, y) -> motion.pin(ME_KEY, Look(x, y, CallCard.SMALL_W, CallCard.SMALL_H, CallCard.TILE_CORNER, 1f, 1f, 1f)) }
    val fullT by animateFloatAsState(if (placed.full) 1f else 0f, tween(ms, easing = FastOutSlowInEasing), label = "full")
    val voices = rememberVoices(state)
    // The call's time: from the first hands-free, joined by the others (CallCard.started).
    val started = remember { arrayOfNulls<Long>(1) }
    started[0] = CallCard.started(started[0], state.chatPeople.map { CallCard.Person(it.user, it.way, it.since, it.mine) })
    val callSince = started[0] ?: System.currentTimeMillis()
    // "+N": the last count, kept while it fades.
    val moreCount = remember { intArrayOf(0) }
    if (placed.moreCount > 0) moreCount[0] = placed.moreCount
    // The ended pill: 2 s (x4 slow) then up and away.
    LaunchedEffect(state.ending, state.endingAway) {
        if (state.ending == null) return@LaunchedEffect
        if (!state.endingAway) { delay(CallEnded.SHOW_MS * (if (state.slow) 4 else 1)); state.endingAway = true }
        else { delay(ms.toLong() + 50); state.cancelEnding() }
    }
    if (state.ending == null) { state.lastPlaced = placed; state.lastScreen = screen }
    val scope = rememberCoroutineScope()
    val hangUp: () -> Unit = { state.hangUp() }
    BackHandler(state.full || state.screen != LabScreen.HOME) {
        state.full = if (state.full) false else { state.screen = if (state.screen == LabScreen.OUTSIDE) LabScreen.CALL_CHAT else LabScreen.HOME; false }
    }
    // Messages start under the card, so the card hides none at the chat's top.
    val cardRoom by animateFloatAsState(
        if (placed.shell != null && !placed.full && state.screen != LabScreen.OUTSIDE) placed.shell!!.bottom - screen.headerBottom + 8f else 0f,
        tween(ms, easing = FastOutSlowInEasing), label = "card room",
    )
    androidx.compose.runtime.CompositionLocalProvider(LocalLabVoice provides (if (state.muted) 0f else voices[LabState.ME] ?: 0f)) {
    Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            state.screen,
            transitionSpec = {
                val forward = targetState.ordinal < initialState.ordinal || initialState == LabScreen.HOME
                // Leaving the app and coming back: the app shrinks away and grows back, as Android's own.
                if (targetState == LabScreen.OUTSIDE || initialState == LabScreen.OUTSIDE) {
                    val leaving = targetState == LabScreen.OUTSIDE
                    (fadeIn(tween(ms)) + androidx.compose.animation.scaleIn(tween(ms, easing = FastOutSlowInEasing), if (leaving) 1.08f else 0.85f)) togetherWith
                        (fadeOut(tween(ms)) + androidx.compose.animation.scaleOut(tween(ms, easing = FastOutSlowInEasing), if (leaving) 0.85f else 1.08f))
                } else {
                    (slideInHorizontally(tween(ms)) { if (forward) it else -it / 3 } + fadeIn(tween(ms))) togetherWith
                        (slideOutHorizontally(tween(ms)) { if (forward) -it / 3 else it } + fadeOut(tween(ms)))
                }
            },
            label = "screen",
        ) { s ->
            when (s) {
                LabScreen.CALL_CHAT -> PretendChat(
                    state, state.callChatName, callSubtitle(state, plan), group = state.group, cardRoom, writing,
                    hangUp = if (plan.tiles.any { it.mine } && plan.call) hangUp else null,
                )
                LabScreen.OTHER_CHAT -> PretendChat(state, "Noa", "online", group = false, cardRoom, writing, hangUp = if (plan.tiles.any { it.mine } && plan.call) hangUp else null, other = true)
                LabScreen.HOME -> PretendHome(state, plan, cardRoom)
                LabScreen.OUTSIDE -> PretendOutside(state, plan, hangUp = if (plan.tiles.any { it.mine } && plan.call) hangUp else null)
            }
        }
        CallLayer(
            state, motion, plan, voices, callSince, moreCount[0], fullT, screen, placed, floating,
            onOpen = { state.full = true }, onClose = { state.full = false }, onHangUp = hangUp,
            onToggleUi = { state.fullUi = !state.fullUi }, onSheet = { state.fullSheet = true },
            onEndedTap = { scope.launch { state.endingAway = true } },
        )
    }
    }
}

private fun callSubtitle(state: LabState, plan: CallCard.Plan): String = when {
    !plan.call -> if (state.group) "Dana, Noa, Avi and you" else "online"
    plan.tiles.size > 3 -> "${plan.tiles.size} in a call"
    else -> plan.tiles.joinToString(", ") { if (it.mine) "you" else state.person(it.user).name }.replace(Regex(", ([^,]*)$"), " and $1") + " in a call"
}

/** A chat's header as the real one: back, the letter circle, the name and a line, the menu; its hairline under it. */
@Composable
private fun Header(title: String, subtitle: String, hue: Color, back: (() -> Unit)?) {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Column(Modifier.fillMaxWidth().background(LibraryColors.Background).padding(top = top)) {
        Row(Modifier.fillMaxWidth().height(HEADER.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (back != null) {
                Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = back).testTag("lab-header-back"), contentAlignment = Alignment.Center) {
                    Icon(LibraryIcons.Back, "Back", tint = LibraryColors.OnBackground)
                }
                Letter(title, hue, 34)
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(title, style = LibraryType.RowTitle, color = LibraryColors.OnBackground, maxLines = 1)
                    Text(subtitle, style = LibraryType.Small, color = LibraryColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(LibraryIcons.More, null, tint = LibraryColors.OnBackground, modifier = Modifier.padding(end = 10.dp))
            } else {
                Text(title, style = LibraryType.ScreenTitle, color = LibraryColors.OnBackground, modifier = Modifier.padding(start = 14.dp).weight(1f))
            }
        }
        HorizontalDivider(thickness = 1.dp, color = LibraryColors.Muted.copy(alpha = 0.25f))
    }
}

/** A letter circle (ContactParts' look) in [hue]. */
@Composable
private fun Letter(name: String, hue: Color, size: Int) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(hue), contentAlignment = Alignment.Center) {
        Text(name.first().toString(), color = Color.White, fontWeight = FontWeight.Bold, style = LibraryType.Body)
    }
}

private data class Bubble(val who: String?, val text: String, val time: String)

private val familyBubbles = listOf(
    Bubble("Dana", "Who’s cooking tonight?", "23:31"),
    Bubble(null, "Me, at 8", "23:32"),
    Bubble("Noa", "I’ll bring dessert", "23:40"),
    Bubble("Avi", "I’m late, start without me", "23:42"),
    Bubble(null, "Ok", "23:43"),
    Bubble("Dana", "Calling in a sec", "23:44"),
)
private val danaBubbles = listOf(
    Bubble("Dana", "Are you home?", "23:30"),
    Bubble(null, "Yes, call me", "23:31"),
    Bubble("Dana", "Going hands-free", "23:32"),
)
private val noaBubbles = listOf(
    Bubble("Noa", "Did you see the photos?", "22:10"),
    Bubble(null, "Not yet, in a call with Dana", "23:45"),
    Bubble("Noa", "Later then", "23:46"),
)

@Composable
private fun PretendChat(
    state: LabState, title: String, subtitle: String, group: Boolean, cardRoom: Float, writing: FocusRequester,
    hangUp: (() -> Unit)?, other: Boolean = false,
) {
    val hue = if (other) hueOf(state.person("noa")) else if (group) LibraryColors.Accent else hueOf(state.person("dana"))
    val bubbles = if (other) noaBubbles else if (group) familyBubbles else danaBubbles
    Column(Modifier.fillMaxSize().background(LibraryColors.Background)) {
        Header(title, subtitle, hue) { state.screen = LabScreen.HOME }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, top = (12f + cardRoom).dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(bubbles) { b -> BubbleRow(state, b, group && !other) }
        }
        WritingRow(writing)
        PushRow(state, hangUp)
    }
}

@Composable
private fun BubbleRow(state: LabState, b: Bubble, names: Boolean) {
    val mine = b.who == null
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Column(
            Modifier.widthIn(max = 260.dp).clip(RoundedCornerShape(16.dp))
                .background(if (mine) LibraryColors.Mine else LibraryColors.Raised).padding(horizontal = 11.dp, vertical = 7.dp),
        ) {
            if (names && b.who != null) {
                val p = state.people.firstOrNull { it.name == b.who }
                Text(b.who, style = LibraryType.Small, color = p?.let { hueOf(it) } ?: LibraryColors.Accent)
            }
            Text(b.text, style = LibraryType.Body, color = if (mine) LibraryColors.OnMine else LibraryColors.OnTheirs)
            Text(b.time, style = LibraryType.Tiny, color = (if (mine) LibraryColors.OnMine else LibraryColors.OnTheirs).copy(alpha = 0.6f), modifier = Modifier.align(Alignment.End))
        }
    }
}

@Composable
private fun WritingRow(writing: FocusRequester) {
    var text by remember { mutableStateOf("") }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(LibraryColors.Raised), contentAlignment = Alignment.Center) {
            Icon(LibraryIcons.Plus, null, tint = LibraryColors.OnBackground, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(LibraryColors.Raised).padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            if (text.isEmpty()) Text("Write a message…", style = LibraryType.Body, color = LibraryColors.Muted)
            BasicTextField(
                text, { text = it }, Modifier.fillMaxWidth().focusRequester(writing).testTag("lab-writing"),
                textStyle = LibraryType.Body.copy(color = LibraryColors.OnBackground), cursorBrush = SolidColor(LibraryColors.Inverse),
            )
        }
    }
}

/** Push (held: my push, voice only) and Hang up beside it while I'm in the call; the real chat's bottom strip. */
@Composable
private fun PushRow(state: LabState, hangUp: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(thickness = 1.dp, color = LibraryColors.Muted.copy(alpha = 0.25f))
        Box(Modifier.fillMaxWidth().height(92.dp), contentAlignment = Alignment.Center) {
            LabPushButton(state, 62.dp, "lab-push")
            val shown by animateFloatAsState(if (hangUp != null) 1f else 0f, tween(300), label = "hang up")
            if (shown > 0.01f) {
                Box(Modifier.align(Alignment.Center).padding(start = 140.dp).graphicsLayer { alpha = shown; scaleX = 0.8f + 0.2f * shown; scaleY = scaleX }) {
                    HangUpDisc(48.dp, "lab-hangup-chat", "Hang up", null) { hangUp?.invoke() }
                }
            }
        }
    }
}


@Composable
private fun PretendHome(state: LabState, plan: CallCard.Plan, cardRoom: Float) {
    Column(Modifier.fillMaxSize().background(LibraryColors.Background)) {
        Header("Talk", "", LibraryColors.Accent, back = null)
        val rows = listOf(
            Triple("Family", if (plan.call && state.group) "In a call" else "Avi: I’m late, start without me", LabScreen.CALL_CHAT.takeIf { state.group }),
            Triple("Dana", if (plan.call && !state.group) "In a call" else "Going hands-free", LabScreen.CALL_CHAT.takeIf { !state.group }),
            Triple("Noa", "Later then", LabScreen.OTHER_CHAT),
            Triple("Avi", "See you", null),
        )
        // The list scrolls under the call; its room is only the list's top padding (2026-12-09, hen: no band).
        androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = (12f + cardRoom).dp)) {
        items(rows) { (name, line, go) ->
            val p = state.people.firstOrNull { it.name == name }
            Row(
                Modifier.fillMaxWidth().clickable { go?.let { state.screen = it } }.padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag("lab-home-$name"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Letter(name, p?.let { hueOf(it) } ?: LibraryColors.Accent, 48)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(name, style = LibraryType.RowTitle, color = LibraryColors.OnBackground)
                    Text(line, style = LibraryType.Caption, color = if (line == "In a call") LibraryColors.Accent else LibraryColors.Muted, maxLines = 1)
                }
            }
        }
        }
    }
}

// The control panel: under the pretend phone, never over its top.

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun LabPanel(state: LabState, open: Boolean, ime: Boolean, side: Boolean, keyboard: () -> Unit) {
    val nav = WindowInsets.navigationBars.asPaddingValues()
    // Under the phone in portrait; beside it on the right in landscape.
    Column(
        (if (side) Modifier.width(if (open) 340.dp else 200.dp).fillMaxHeight().background(LibraryColors.Raised)
            .padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(), end = nav.calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr))
        else Modifier.fillMaxWidth().shadow(12.dp, LibraryShapes.Sheet).clip(LibraryShapes.Sheet).background(LibraryColors.Raised)
            .padding(bottom = if (ime) 0.dp else nav.calculateBottomPadding())),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable { if (ime) state.panelOverKeyboard = !state.panelOverKeyboard else state.panelOpen = !state.panelOpen }.testTag("lab-panel-handle").padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(36.dp, 4.dp).clip(CircleShape).background(LibraryColors.Muted))
            Text(
                if (open) "UI lab · tap to fold" else "UI lab · tap for controls", style = LibraryType.Small, color = LibraryColors.Muted,
                modifier = Modifier.padding(start = 10.dp).weight(1f),
            )
            SmallButton(if (ime) "Keyboard ↓" else "Keyboard ↑", "lab-keyboard", false, keyboard)
        }
        if (!open) return@Column
        Column(
            (if (side) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth().height(if (ime) 200.dp else 330.dp)).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LabControls(state)
            Spacer(Modifier.height(4.dp))
        }
    }
}

/** The presets, the chat's kind, slow motion and each person's way: the panel's and full screen's sheet's. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun LabControls(state: LabState, compact: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LabState.presets.forEachIndexed { i, (name, apply) -> SmallButton(name, "lab-preset-$i", false) { apply(state) } }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallButton("1:1", "lab-chat-one", !state.group) { state.chatKind(false) }
                SmallButton("Group", "lab-chat-group", state.group) { state.chatKind(true) }
                SmallButton("+2 more", "lab-more", state.more) { state.moreKind(!state.more) }
                Spacer(Modifier.weight(1f))
                Text("Slow ×¼", style = LibraryType.Small, color = LibraryColors.OnBackground)
                Switch(state.slow, { state.slow = it }, Modifier.testTag("lab-slow").padding(start = 4.dp))
            }
            state.people.filter { state.inChat(it) }.forEach { p -> PersonControls(state, p) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallButton("Call chat", "lab-go-call", state.screen == LabScreen.CALL_CHAT) { state.screen = LabScreen.CALL_CHAT }
                SmallButton("Other chat", "lab-go-other", state.screen == LabScreen.OTHER_CHAT) { state.screen = LabScreen.OTHER_CHAT }
                SmallButton("Talk home", "lab-go-home", state.screen == LabScreen.HOME) { state.screen = LabScreen.HOME }
                SmallButton("Outside the app", "lab-go-outside", state.screen == LabScreen.OUTSIDE) { state.full = false; state.screen = LabScreen.OUTSIDE }
                SmallButton("Back", "lab-back", false) {
                    if (state.full) state.full = false
                    else if (state.screen == LabScreen.OUTSIDE) state.screen = LabScreen.CALL_CHAT
                    else if (state.screen != LabScreen.HOME) state.screen = LabScreen.HOME
                }
                // The bar isn't shown (FloatingView.BAR_SHOWN), so it has no dock to pick.
                if (com.chencohen.ptt.talk.live.FloatingView.BAR_SHOWN) SmallButton("Bar: " + state.barDock.name.lowercase(), "lab-bar-dock", state.barDock != LabDock.SIDE) { state.barDock = LabDock.entries[(state.barDock.ordinal + 1) % LabDock.entries.size] }
                SmallButton(if (state.silenced) "Silenced" else "Silence", "lab-bar-silence", state.silenced) { state.silenced = !state.silenced }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallButton("Full screen", "lab-full", state.full) { if (state.plan().call) state.full = !state.full }
                SmallButton("Hang up", "lab-hangup", false) {
                    // The same as the chat's Hang up: only while I'm in the call.
                    if (state.plan().let { it.call && it.tiles.any { t -> t.mine } }) state.hangUp()
                }
                SmallButton(if (state.muted) "Unmute" else "Mute", "lab-mute", state.muted) { state.muted = !state.muted }
            }
    }
}

@Composable
private fun PersonControls(state: LabState, p: LabPerson) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Letter(p.name, hueOf(p), 26)
        Text(p.name, style = LibraryType.Small, color = LibraryColors.OnBackground, modifier = Modifier.width(48.dp).padding(start = 6.dp), maxLines = 1)
        Row(Modifier.weight(1f).clip(LibraryShapes.Pill).background(LibraryColors.Background), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf(Way.OFF to "Off", Way.PUSH to "Push", Way.VOICE to "HF voice", Way.VIDEO to "HF video").forEach { (way, label) ->
                val on = p.way == way
                Box(
                    Modifier.weight(1f).clip(LibraryShapes.Pill).background(if (on) LibraryColors.Inverse else Color.Transparent)
                        .clickable { state.set(p.user, way) }.testTag("lab-${p.user}-${way.name.lowercase()}").padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = LibraryType.Tiny, color = if (on) LibraryColors.OnInverse else LibraryColors.OnBackground, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun SmallButton(text: String, tag: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(LibraryShapes.Pill).background(if (on) LibraryColors.Inverse else LibraryColors.Background)
            .clickable(onClick = onClick).testTag(tag).padding(horizontal = 12.dp, vertical = 7.dp),
    ) { Text(text, style = LibraryType.Small, color = if (on) LibraryColors.OnInverse else LibraryColors.OnBackground, maxLines = 1) }
}
