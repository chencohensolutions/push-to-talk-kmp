package com.chencohen.ptt.ui.talk

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.ChatNames
import com.chencohen.ptt.messaging.MessagingController
import com.chencohen.ptt.talk.live.LockWake
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.contacts.voiceLevel
import com.chencohen.ptt.ui.live.callRings

/**
 * The lock view (docs/screens/talk.md, "Woken by a push"): black over the whole app on the lock screen, with who talks
 * to me big in the middle as a call screen shows it (2026-12-21, hen chose Fable's B of lock-screen-call: their face
 * in its voice ring, their name, Hands-free and the time, one line on who hears whom), or their video filling it with
 * a small card of the same at the top. The floating window's own bar is a window above it (FloatingWindows.enterLock),
 * with words under its buttons there. It takes every touch, so nothing of the app under it is reached.
 */
@Composable
internal fun LockPushScreen(messaging: MessagingController, me: String?, onBack: () -> Unit) {
    val context = LocalContext.current
    val messagingState by messaging.state.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)
    val woken = messagingState.talk.playing?.takeIf { it.video }
    // A burst heard through the talk room never "plays" (2026-11-25, hen: "my screen is off and testbot pushes video,
    // I see a blank screen"): its pictures come through the room, so the room's picture shows, else the clip's.
    val arriving by com.chencohen.ptt.talk.LiveTalkVideo.arriving.collectAsStateWithLifecycle()
    // Whoever talks to me now, by the live view (refactor step 1).
    val live = com.chencohen.ptt.liveView(context, messagingState)
    val talkingToMe = live.chats.values.flatMap { it.talkers }.filter { it.user != me }
    val roomPicture = talkingToMe.firstNotNullOfOrNull { t -> arriving[t.identity] }
        ?: arriving.values.firstOrNull { me == null || !it.identity.startsWith("$me.") }
    // Kept while their burst goes on: a moment without pictures (the room moving to a sharper layer) takes their
    // picture out of "arriving", and the screen went black for a second (2026-11-25, hen: "the screen blinks"); the
    // same view stays and the pictures go on in it.
    val heldPicture = remember { arrayOfNulls<com.chencohen.ptt.talk.LiveTalkVideo.Live>(1) }
    if (roomPicture != null) heldPicture[0] = roomPicture
    else if (talkingToMe.isEmpty()) heldPicture[0] = null
    val shownPicture = roomPicture?.let { r -> heldPicture[0]?.takeIf { it.track === r.track } ?: r } ?: heldPicture[0]
    // Who talks to me, and in which chat: the chat someone talks to me in (the newest to start), else my own
    // hands-free run's. Kept through the moment after it ends (the view lingers for a voice turning into video, and
    // stays once touched), so the middle doesn't empty while the view is still up.
    val chatNow = live.chats.values.filter { c -> c.everyone.any { it.user != me } }.maxByOrNull { c -> c.everyone.maxOf { it.since } }
        ?: live.chats.values.firstOrNull { it.meHandsFree }
    val centreNow = chatNow?.let { c -> LockWake.centre(c.everyone, c.myHandsFreeSince, c.callSince, me.orEmpty())?.let { c.chat to it } }
    val heldCentre = remember { arrayOfNulls<Pair<String, LockWake.Centre>>(1) }
    if (centreNow != null) heldCentre[0] = centreNow
    val shown = centreNow ?: heldCentre[0]
    Box(
        Modifier.fillMaxSize().background(Color.Black).testTag("lock-push").pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
        },
    ) {
        val video = shownPicture != null || woken != null
        when {
            shownPicture != null -> RoomVideoView(shownPicture, Modifier.fillMaxSize().testTag("lock-push-video"))
            woken != null -> TalkVideoView(Modifier.fillMaxSize().testTag("lock-push-video"), cover = true)
        }
        if (shown != null) {
            val (chat, centre) = shown
            val words = lockWords(messagingState, chat, centre)
            // The call's ear switch (2026-12-31, hen; EarWatch): this view has no pill, so it follows the state's time.
            val earSwitch by com.chencohen.ptt.EarWatch.switch.collectAsStateWithLifecycle()
            val ear = earSwitch?.takeIf { it.chat == chat && centre.state == LockWake.State.CALL }?.kept
            // The middle fades out as their picture fills the screen, the card at the top in.
            val pictureShare by animateFloatAsState(if (video) 1f else 0f, tween(250), label = "lock-picture")
            if (pictureShare < 1f) {
                LockMiddle(chat, centre, words, me, ear, Modifier.fillMaxSize().graphicsLayer { alpha = 1f - pictureShare })
            }
            if (pictureShare > 0f) {
                LockTopCard(chat, centre, words, ear, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 12.dp).graphicsLayer { alpha = pictureShare })
            }
        }
        // Until answered, the slide to answer over the bar, whose Quiet 5 min and Hang up work from the start; Push comes
        // on the bar once answered (FloatingWindows.lockAnswered).
        if (!com.chencohen.ptt.FloatingWindows.lockAnswered) {
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = ANSWER_ABOVE_BAR)) {
                SlideToAnswer { com.chencohen.ptt.FloatingWindows.answerLock() }
            }
        }
    }
}

/** The slide to answer's room under it: the bar with its words (FloatingLook.BAR_DP, LOCK_WORDS_DP) and a gap. */
private val ANSWER_ABOVE_BAR = 132.dp

/**
 * The lock view's slide to answer (2026-12-21, hen: "maybe swipe to answer first?"): a handle at the track's start, slid
 * to its end ([LockWake.ANSWER_AT]) and let go it answers ([onAnswer]); short of that it goes back. Left to right in
 * either language, as a phone's own call answer. TalkBack: one action, Answer.
 */
@Composable
private fun SlideToAnswer(onAnswer: () -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val track = 300.dp
    val handle = 64.dp
    val pad = 4.dp
    val travel = with(density) { (track - handle - pad * 2).toPx() }
    var dragged by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var held by remember { androidx.compose.runtime.mutableStateOf(false) }
    val shown by animateFloatAsState(dragged, if (held) androidx.compose.animation.core.snap() else tween(200), label = "lock-slide")
    val answer = stringResource(R.string.lock_answer)
    // A hint of the move while it waits: the arrows breathe.
    val breathe = androidx.compose.animation.core.rememberInfiniteTransition(label = "lock-breathe")
    val glow by breathe.animateFloat(
        0.35f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(900), androidx.compose.animation.core.RepeatMode.Reverse), label = "lock-arrows",
    )
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        Box(
            Modifier.width(track).height(handle + pad * 2).background(Color(0xFF1C2120), RoundedCornerShape(50))
                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(50))
                .semantics(mergeDescendants = true) {
                    contentDescription = answer
                    role = androidx.compose.ui.semantics.Role.Button
                    onClick(answer) { onAnswer(); true }
                }
                .testTag("lock-answer"),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                "$answer  ›››", color = Color.White.copy(alpha = glow * (1f - (shown / travel).coerceIn(0f, 1f))), fontSize = 16.sp,
                fontWeight = FontWeight.Medium, modifier = Modifier.align(Alignment.Center).padding(start = handle),
            )
            Box(
                Modifier.padding(pad).offset { androidx.compose.ui.unit.IntOffset(shown.toInt(), 0) }.size(handle)
                    .background(Color(0xFF2EA88F), CircleShape)
                    .pointerInput(travel) {
                        detectHorizontalDragGestures(
                            onDragStart = { held = true },
                            onDragEnd = {
                                held = false
                                if (LockWake.answers(dragged / travel)) {
                                    dragged = travel
                                    onAnswer()
                                } else dragged = 0f
                            },
                            onDragCancel = { held = false; dragged = 0f },
                        ) { change, amount ->
                            change.consume()
                            dragged = (dragged + amount).coerceIn(0f, travel)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.material3.Icon(com.chencohen.ptt.ui.style.LibraryIcons.Mic, null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
        }
    }
}

/** What the lock view's middle says: the [title], the [state] beside the time, and the one [line] under them. */
private class LockWords(val title: String, val state: String, val line: String)

@Composable
private fun lockWords(state: com.chencohen.ptt.messaging.MessagingState, chat: String, centre: LockWake.Centre): LockWords {
    val them = when {
        centre.people.isEmpty() -> ChatNames.chat(state, chat, chat)
        centre.people.size == 1 -> ChatNames.user(state, centre.people[0])
        // Several in a group: the group's name.
        else -> ChatNames.chat(state, chat, centre.people.joinToString(", ") { ChatNames.user(state, it) })
    }
    val title = if (centre.meIn && centre.people.isNotEmpty()) stringResource(R.string.lock_them_and_you, them) else them
    val words = when (centre.state) {
        LockWake.State.TALKING -> stringResource(R.string.lock_talking) to stringResource(R.string.lock_line_talking)
        LockWake.State.HANDS_FREE -> stringResource(R.string.talk_hands_free) to stringResource(R.string.lock_line_hands_free)
        LockWake.State.CALL -> stringResource(R.string.lock_call) to stringResource(R.string.lock_line_call)
        LockWake.State.MINE -> stringResource(R.string.lock_mine) to stringResource(R.string.lock_line_mine)
    }
    return LockWords(title, words.first, words.second)
}

/** The call screen's middle: their faces big in their voice rings (mine beside once I joined), the name, state and time. */
@Composable
private fun LockMiddle(chat: String, centre: LockWake.Centre, words: LockWords, me: String?, ear: Boolean?, modifier: Modifier) {
    val rings = callRings(chat)
    val theirLevel by voiceLevel(false)
    val myLevel by voiceLevel(true)
    Column(
        // Above the middle: the bar and its words take the bottom of the screen.
        modifier.padding(horizontal = 24.dp).padding(bottom = if (com.chencohen.ptt.FloatingWindows.lockAnswered) 160.dp else 240.dp).testTag("lock-middle"),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val faces = centre.people.take(LockWake.MAX_FACES)
        val count = faces.size + (if (centre.meIn && me != null) 1 else 0)
        val size = when {
            count <= 1 -> 168.dp
            count == 2 -> 124.dp
            else -> 92.dp
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            faces.forEach { user -> RingedFace(user, size, rings(false, user), theirLevel, "lock-face-$user") }
            if (centre.people.size > faces.size) {
                Text("+${centre.people.size - faces.size}", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            if (centre.meIn && me != null) RingedFace(me, size, rings(true, me), myLevel, "lock-face-me")
        }
        Spacer(Modifier.height(28.dp))
        Text(
            words.title, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 2,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.testTag("lock-name"),
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StateLine(words.state, centre.since, big = true)
            LockEar(chat, ear)
        }
        Spacer(Modifier.height(14.dp))
        Text(words.line, color = Color(0xB3FFFFFF), fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.width(280.dp))
    }
}

/** Over their video: a small card at the top with their face, name, state and time. */
@Composable
private fun LockTopCard(chat: String, centre: LockWake.Centre, words: LockWords, ear: Boolean?, modifier: Modifier) {
    val rings = callRings(chat)
    Row(
        modifier.background(Color(0xCC111515), RoundedCornerShape(24.dp)).padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)
            .testTag("lock-top-card"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        centre.people.firstOrNull()?.let { RingedFace(it, 36.dp, rings(false, it), 0f, "lock-top-face") }
        Spacer(Modifier.width(8.dp))
        Text(words.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(8.dp))
        StateLine(words.state, centre.since, big = false)
        LockEar(chat, ear)
    }
}

/** A thin line and the call's ear switch, as at the end of its pill ([ear]: kept at the ear; null: no switch). */
@Composable
private fun LockEar(chat: String, ear: Boolean?) {
    if (ear == null) return
    Spacer(Modifier.width(8.dp))
    Box(Modifier.size(1.dp, 20.dp).background(Color(0x40FFFFFF)))
    com.chencohen.ptt.ui.live.EarDisc(34f, ear, Color.White, Color.Transparent, { com.chencohen.ptt.EarWatch.tap(chat) }, "lock-ear", Modifier.size(48.dp))
}

/** A face in its ring in the person's chat colour, glowing with their voice ([level], 0 to 1). */
@Composable
private fun RingedFace(user: String, size: Dp, ring: Color, level: Float, tag: String) {
    val voice by animateFloatAsState(level.coerceIn(0f, 1f), tween(if (level > 0f) 90 else 220), label = "lock-voice")
    Box(
        Modifier.size(size).testTag(tag).drawBehind {
            val r = this.size.minDimension / 2
            // The glow grows outward with the voice, as the call's faces' (CallPerson).
            val glow = 14.dp.toPx() * voice
            var g = glow
            while (g > 0.5.dp.toPx()) {
                drawCircle(ring.copy(alpha = 0.35f * voice * (1 - g / (glow + 0.01f))), radius = r + g, style = Stroke(2.5.dp.toPx()))
                g -= 2.dp.toPx()
            }
            drawCircle(ring.copy(alpha = 0.6f + 0.4f * voice), radius = r - 1.5.dp.toPx(), style = Stroke((3f + 3f * voice).dp.toPx()))
        }.padding(size * 0.06f),
        contentAlignment = Alignment.Center,
    ) { Avatar(user, size * 0.88f) }
}

/** A teal dot, the state's word and the time since [since] (none when unknown) in the call's dark teal chip. */
@Composable
private fun StateLine(state: String, since: Long, big: Boolean) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(since) {
        while (true) {
            now = System.currentTimeMillis()
            kotlinx.coroutines.delay(1000L - now % 1000L)
        }
    }
    val text = if (big) 16.sp else 13.sp
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("lock-state")) {
        Box(Modifier.size(if (big) 8.dp else 6.dp).background(Color(0xFF3CC9AE), CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(state, color = Color.White, fontSize = text)
        if (since > 0L) {
            Spacer(Modifier.width(8.dp))
            Text(
                com.chencohen.ptt.util.Elapsed.long(((now - since).coerceAtLeast(0L)) / 1000),
                color = Color.White, fontSize = text, fontWeight = FontWeight.Medium,
                modifier = Modifier.background(Color(com.chencohen.ptt.talk.live.BarButtons.LIVE_TEAL), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp)
                    .clearAndSetSemantics {}.testTag("lock-time"),
            )
        }
    }
}
