package com.chencohen.ptt.ui.contacts

import com.chencohen.ptt.ui.style.LibraryIcons
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.talk.HandsFreeClock
import com.chencohen.ptt.talk.live.EndedVideo
import com.chencohen.ptt.talk.live.Joined
import com.chencohen.ptt.talk.live.LiveGroupLayout
import com.chencohen.ptt.talk.live.VideoPill
import com.chencohen.ptt.talk.live.LiveItem
import com.chencohen.ptt.talk.live.LiveLayout
import com.chencohen.ptt.talk.live.LiveSlot
import com.chencohen.ptt.talk.live.LiveMotion
import com.chencohen.ptt.talk.live.LiveRect
import androidx.compose.ui.layout.onGloballyPositioned
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.talk.clipLength
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Push-to-video out of the chat's flow (2026-11-24, hen): theirs drops down under the header, mine rises above the
// buttons; the chat stays between them, still usable. docs/screens/conversation.md, "Live panels".


/** A red dot and words over the video, on a dark pill. */
@Composable
private fun LiveTag(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(8.dp).background(LibraryColors.Error, CircleShape))
        Text(text, color = Color.White, style = LibraryType.Small.copy(textDirection = layoutTextDirection()), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** The live videos' height: this share of the screen's (2026-11-24, hen: the same size as the floating window). */
internal const val LIVE_VIDEO_SHARE = 0.236f

/**
 * Boxes of the given shapes (width for 1 high), [LIVE_VIDEO_SHARE] of the screen high, side by side and centred, 6 dp
 * apart; all shrunk together only if they'd be wider than the space. [content] gets each box's index.
 */
@Composable
internal fun LiveBoxes(
    shapes: List<Float>,
    modifier: Modifier = Modifier,
    /** Beside the boxes, top-aligned (a voice pill beside a video; 2026-11-24, hen): before them and after. */
    before: @Composable () -> Unit = {},
    after: @Composable () -> Unit = {},
    content: @Composable (Int, Modifier) -> Unit,
) {
    val screen = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        val gap = 6.dp
        var h = screen * LIVE_VIDEO_SHARE
        val wide = h * shapes.sum() + gap * (shapes.size - 1).coerceAtLeast(0)
        if (wide > maxWidth) h *= (maxWidth - gap * (shapes.size - 1).coerceAtLeast(0)) / (h * shapes.sum())
        Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.Top) {
            before()
            shapes.forEachIndexed { i, shape ->
                val box = RoundedCornerShape(18.dp)
                content(i, Modifier.size(h * shape, h).shadow(6.dp, box).clip(box).background(Color.Black))
            }
            after()
        }
    }
}

/** A side of a chat that is live now, for a live row drawn outside the chat (ChatLive.liveRow). */
enum class LiveKind { None, Voice, Video }

/**
 * What is live in a chat now, for a live row drawn outside it (the floating chat: TalkBubble's row at the top of the
 * screen): each side's kind and since when, whose face and name theirs is, and whether both are live.
 */
data class LiveNow(
    val theirs: LiveKind = LiveKind.None,
    val mine: LiveKind = LiveKind.None,
    val theirUser: String = "",
    val theirName: String = "",
    val theirSince: Long = 0L,
    val mySince: Long = 0L,
    val bothLive: Boolean = false,
    /** My push is urgent (the red bell; 2026-11-25, hen): "You · Urgent" in red. */
    val myUrgent: Boolean = false,
    /** Their push, mine, goes on hands-free (2026-11-29, hen): the ring filled; both on voice, the pills join. */
    val theirHandsFree: Boolean = false,
    val myHandsFree: Boolean = false,
    /** Since when each went hands-free (0 unknown): the joined pill's clock counts from the later. */
    val theirHandsFreeSince: Long = 0L,
    val myHandsFreeSince: Long = 0L,
)

/** Test builds only (TestBubble): the other side shown live in the open chat without a real push. */
internal object LivePretend {
    /** Whose shape LiveTalkVideo.shapes holds for the pretended video. */
    const val IDENTITY = "pretend.0"
    val theirs = kotlinx.coroutines.flow.MutableStateFlow(LiveKind.None)

    /** A group member pretended live: [user] (their "user.device" is "[user].1"), on video or voice, since when. */
    data class Member(val user: String, val video: Boolean, val since: Long)

    /** Group members pretended live at once, in the open group chat and the floating window's row (several talkers). */
    val members = kotlinx.coroutines.flow.MutableStateFlow<List<Member>>(emptyList())

    /** My own side pretended live in the open group chat (no camera, no sound, nothing sent). */
    val mine = kotlinx.coroutines.flow.MutableStateFlow(LiveKind.None)
}

/** Someone live in a group's overlay: [key] their "user.device" (or LiveLayout.MINE), on [video] or voice, [since]. */
internal data class GroupTalker(
    val key: String, val user: String, val name: String, val video: Boolean, val since: Long, val mine: Boolean = false, val handsFree: Boolean = false,
    /** When they went hands-free (Talker.handsFreeSince; 0 unknown): the joined pill's clock. */
    val handsFreeSince: Long = 0L,
    /** My call-ended pill (CallEnded). */
    val ended: EndedLook? = null,
)

/** The log tag of the chat's live row. */
private const val LIVE_ROW = "LiveRow"

/**
 * One side of the live row: [key] whose it is (LiveLayout.THEIRS, MINE), a video box [shape] wide for 1 high or a voice
 * pill; [mark]: a pill whose face's ring is filled hands-free.
 */
internal data class LiveSide(
    val key: String, val video: Boolean, val shape: Float, val mark: Boolean = false,
    /** Hands-free (a video pill joins another hands-free one); [clock] its own pill's timer (the call's time first). */
    val handsFree: Boolean = false,
    /** A held voice pill beside a standing video pill: it comes and goes without moving the video (LiveItem.guest). */
    val guest: Boolean = false,
    val clock: Long = 0L,
    /** The name under its picture in a two-video join. */
    val name: String = "",
    /** My call-ended pill ([EndedLook.at]; 0: not that): it takes the joined pill over, and leaves off the screen. */
    val ended: Long = 0L,
)

/** A video side's hands-free, for the chat's panel: whether, and its pill's clock start (the call's time first). */
internal data class FreeSide(val on: Boolean = false, val since: Long = 0L)

/**
 * Each face's one ring in this chat's live row, as the shared model says (ChatLive.ringOf; 2026-11-30, hen): their
 * colour, or dashed grey while they can't hear me. Given by the chat around its live row; their colour elsewhere.
 */
internal val LocalFaceRings = androidx.compose.runtime.compositionLocalOf<(String) -> com.chencohen.ptt.talk.live.FaceRing> { { com.chencohen.ptt.talk.live.FaceRing.OWN_COLOUR } }

/**
 * How far a face's ring is its own colour, 0 to 1: 1 their colour (glowing with their voice), 0 still grey dashes with
 * no glow (mine while my push connects; theirs while they can't hear me). One move between, 300 ms.
 */
@Composable
private fun ringJoined(mine: Boolean, cantHear: Boolean): Float =
    if (mine) myFaceJoined()
    else androidx.compose.animation.core.animateFloatAsState(if (cantHear) 0f else 1f, tween(300), label = "can't hear ring").value

/** The Talk tab's stage (2026-11-26, hen): a video box as tall as the stage gives, in place of a share of the screen. */
internal val LocalLiveBoxHeight = androidx.compose.runtime.compositionLocalOf<androidx.compose.ui.unit.Dp?> { null }

/**
 * Live in the chat, floating over it just below the header (2026-11-24, hen: "the video and pills should be floating,
 * not inside black box"; 2026-11-25: "just below the header"): for each side, theirs at the language's start side and
 * mine at the other, a voice pill or a video box 23.6% of the screen high in the picture's own shape (no crop, no
 * bars), with only their own rounded shape and a soft shadow: nothing behind them, the chat scrolls on beneath.
 * Where each rests and how they move is LiveLayout and LiveMotion's (one move for everything; docs/screens/style.md,
 * "Motion"): a side comes down from under the header's edge and goes back up under it, the other glides aside or
 * back to the centre meanwhile, and "the pill becomes the video" as one frame growing about its centre.
 */
@Composable
internal fun LivePanel(
    theirs: Boolean, who: String?, theirSince: Long,
    mine: Boolean, mySince: Long, @Suppress("UNUSED_PARAMETER") handsFree: Boolean,
    /** Their video and mine hands-free, with the starts of their clocks (the video pill's timer; joined, the later own start). */
    theirFree: FreeSide = FreeSide(),
    myFree: FreeSide = FreeSide(),
    /** The talker's "user.device": their video through the talk room, when it comes (LiveTalkVideo). */
    theirIdentity: String? = null,
    /** How far behind the clip path's picture plays (the test builds' readout). */
    behindMs: Long? = null,
    /** Voice (a side not on video): its pill, in that side's place. */
    voices: List<VoiceSide> = emptyList(),
    /** The other side, for its face while its box waits for a first picture. */
    theirUser: String = "",
    theirName: String = "",
    /** My push now is urgent (the red bell; 2026-11-25, hen): "You · Urgent", in red. */
    myUrgent: Boolean = false,
) {
    val arriving by com.chencohen.ptt.talk.LiveTalkVideo.arriving.collectAsState()
    // Through the room while its frames come; else the clips' pictures (never both).
    val room = theirIdentity?.let { arriving[it] }
    val shown by com.chencohen.ptt.talk.AndroidTalkVideoOut.shown.collectAsState()
    var lastShown by remember { androidx.compose.runtime.mutableStateOf(shown) }
    if (shown != null) lastShown = shown
    val s = shown ?: lastShown
    val shapes by com.chencohen.ptt.talk.LiveTalkVideo.shapes.collectAsState()
    // Their camera's shape as they said it with their key (2026-11-25): known before the first picture.
    val said = theirIdentity?.let { shapes[it] }?.let { it / 1000f }
    val theirShape = if (room != null) room.aspect else if (said != null) said else if (s != null && s.width > 0 && s.height > 0) {
        val a = s.width.toFloat() / s.height
        if (s.rotation % 180 != 0) 1f / a else a
    } else 3f / 4f
    val myShape = com.chencohen.ptt.talk.AndroidTalkVideoCapture.HEIGHT.toFloat() / com.chencohen.ptt.talk.AndroidTalkVideoCapture.WIDTH
    val theirVoice = voices.firstOrNull { !it.mine }
    val myVoice = voices.firstOrNull { it.mine }
    val me = youLabel(myUrgent)
    // Each ring in its person's bubble colour (2026-11-29, hen); mine red while urgent.
    val rings = bubbleRings()
    val myRing = if (myUrgent) LibraryColors.Error else rings(true, null)
    // Each side's face and words as they last were, kept while it goes up, so it doesn't empty first.
    val last = remember { arrayOfNulls<VoiceSide>(2) }
    // The call ended under me: the pill starts from what showed just before (the joined pill's other face, its clock).
    val ending = myVoice?.ended
    val endedFrom = remember { arrayOfNulls<EndedFrom>(1) }
    val wasJoined = remember { booleanArrayOf(false) }
    if (ending != null && endedFrom[0]?.at != ending.at) {
        val him = last[0].takeIf { wasJoined[0] }
        val my = last[1]
        val clock = when {
            him != null && my != null -> joinedSince(listOf(him, my))
            my?.handsFree == true -> HandsFreeClock.single(my.handsFreeSince, my.since)
            else -> 0L
        }
        endedFrom[0] = EndedFrom(ending.at, listOfNotNull(him), clock)
    }
    if (theirs || theirVoice != null) last[0] = theirVoice ?: VoiceSide(theirUser, who ?: theirName, false, theirSince)
    if (mine || myVoice != null) last[1] = myVoice ?: VoiceSide("", me, true, mySince)
    // The pill grows once its first picture has come (2026-11-25, hen: it never grows to a guessed size). Not on their camera's said shape (2026-12-01, hen: "the animation should start only when video is ready"): that
    // is known before any picture, and the box grew over the face with nothing to show. It grows once their first
    // frame has come (through the room, or the clip path's).
    val ready = room != null || s != null
    val local by com.chencohen.ptt.talk.LiveTalkVideo.local.collectAsState()
    // A side that goes keeps its last picture while it slides up (2026-11-25, hen: "the camera turns black and then
    // slides up"): its track, gone by then, stays in its box until the box is out, and so does whether it had a picture.
    val heldRoom = remember { arrayOfNulls<com.chencohen.ptt.talk.LiveTalkVideo.Live>(1) }
    if (room != null) heldRoom[0] = room else if (theirs) heldRoom[0] = null
    val showRoom = room ?: heldRoom[0]
    val heldLocal = remember { arrayOfNulls<io.livekit.android.room.track.VideoTrack>(1) }
    if (local != null) heldLocal[0] = local else if (mine) heldLocal[0] = null
    val showLocal = local ?: heldLocal[0]
    // A box shows its picture only once pictures really come (theirs: through the room or the clip; mine: the room's
    // track carries my camera's frames, LiveTalkVideo.localPicture), the face until then: never a black box
    // (2026-11-25: black while waiting for the floor, and once for theirs before its first picture).
    val localPicture by com.chencohen.ptt.talk.LiveTalkVideo.localPicture.collectAsState()
    // Their video stops: their picture fades to black while the box goes up, in the same move (2026-11-25, hen).
    val theirFade by androidx.compose.animation.core.animateFloatAsState(if (theirs || ending != null) 0f else 1f, tween(300), label = "theirFade")
    val pictured = remember { booleanArrayOf(false, false) }
    if (theirs) pictured[0] = showRoom != null || shown != null
    // Without the room's track, my box opens on the camera's own first picture (the chat waits for it), so its picture
    // is there from the start of the move, with the clock (2026-12-01, hen; it had waited 0.7 s more).
    if (mine) pictured[1] = local == null || localPicture
    // The handset: on a voice pill while its push goes on hands-free (mine not while it still connects).
    val connecting = LocalMyPushConnecting.current
    val theirVideoShown = theirs && ready
    val theirSide = Joined.Side(theirVideoShown || (!theirs && theirVoice != null), theirVideoShown, if (theirVideoShown) theirFree.on else theirVoice?.handsFree == true)
    val mySide = Joined.Side(mine || myVoice != null, mine, if (mine) myFree.on else myVoice?.handsFree == true)
    // What joins (2026-12-01, hen): both hands-free in one pill, two voices, a video and a voice, or two videos; a push
    // still held beside a standing video is its own pill (a guest: it comes and goes without moving the video).
    val joinKind = Joined.kind(theirSide, mySide)
    fun guest(self: Joined.Side, other: Joined.Side) = !self.video && !self.handsFree && other.video && other.handsFree
    val sides = buildList {
        if (theirs || theirVoice != null) add(
            LiveSide(
                LiveLayout.THEIRS, theirVideoShown, theirShape, mark = !theirs && theirVoice?.handsFree == true,
                handsFree = theirSide.handsFree, guest = guest(theirSide, mySide),
                clock = HandsFreeClock.single(if (theirVideoShown) theirFree.since else theirVoice?.handsFreeSince ?: 0L, if (theirVideoShown) theirSince else theirVoice?.since ?: theirSince),
                name = who ?: theirName,
            ),
        )
        if (mine || myVoice != null) add(
            LiveSide(
                LiveLayout.MINE, mine, myShape, mark = !mine && myVoice?.handsFree == true && !connecting,
                handsFree = mySide.handsFree, guest = guest(mySide, theirSide),
                clock = HandsFreeClock.single(if (mine) myFree.since else myVoice?.handsFreeSince ?: 0L, if (mine) mySince else myVoice?.since ?: mySince),
                name = me,
                ended = ending?.at ?: 0L,
            ),
        )
    }
    val screen = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
    val theirRing = rings(false, last[0]?.user?.takeIf { it.isNotEmpty() } ?: theirUser)
    // Both of us hands-free on voice (2026-11-29, hen): one pill, both faces, one clock (Joined, the floating window's
    // rule too), from the sides as shown here (each held a moment over a renewal's gap).
    val voiceJoin = joinKind == Joined.Kind.VOICES
    if (ending == null) wasJoined[0] = voiceJoin
    LiveStage(
        sides,
        boxHeight = LocalLiveBoxHeight.current ?: (screen * LIVE_VIDEO_SHARE),
        ring = { if (it.key == LiveLayout.MINE) myRing else theirRing },
        handoff = true,
        joined = if (voiceJoin) listOf(LiveLayout.THEIRS, LiveLayout.MINE) else emptyList(),
        joinKind = joinKind,
        joinedPill = { JoinedPillRow(listOfNotNull(last[0], last[1])) { if (it.mine) myRing else theirRing } },
        face = { side, fill -> last[if (side.key == LiveLayout.MINE) 1 else 0]?.let { TalkingFace(it, if (it.mine) myRing else theirRing, fill) } },
        pill = { side, mark ->
            val voice = last[if (side.key == LiveLayout.MINE) 1 else 0]
            // A pill's own clock is its own hands-free time; beside a video, the video pill has the timer, not the voice.
            if (voice?.ended != null) EndedPillRow(voice, endedFrom[0]) { if (it.mine) myRing else theirRing }
            else if (voice != null) VoicePillRow(voice, if (voice.mine) myRing else theirRing, mark)
        },
    ) { side, w, h, p ->
        val isMine = side.key == LiveLayout.MINE
        val voice = last[if (isMine) 1 else 0] ?: return@LiveStage
        val tag = when {
            // Who only, no time, at the box's top centre (2026-11-25, hen).
            !isMine -> who ?: voice.name
            else -> me
        }
        // My box shrinking into the call-ended pill, and their tile sliding out of it, keep their pictures.
        LiveBoxInside(voice, tag, w, h, p, pictured = (side.video || ending != null) && pictured[if (isMine) 1 else 0], tagged = false, lateFace = true) { box ->
            if (isMine) {
                // The room's track while it reads the camera (and after, while the box goes), else the camera's own preview.
                if (showLocal != null) com.chencohen.ptt.ui.talk.LocalRoomVideo(showLocal, box)
                else com.chencohen.ptt.ui.talk.PushVideoPreview(box, cover = true)
            } else {
                Box(box) {
                    if (showRoom != null) com.chencohen.ptt.ui.talk.RoomVideoView(showRoom, Modifier.fillMaxSize())
                    else com.chencohen.ptt.ui.talk.TalkVideoView(Modifier.fillMaxSize(), cover = true, inset = false)
                    if (theirFade > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = theirFade)))
                    com.chencohen.ptt.ui.talk.DelayReadout(room, theirSince, behindMs, Modifier.align(Alignment.BottomCenter).padding(6.dp))
                }
            }
        }
    }
}

/**
 * A group's live overlay (2026-11-25, hen: several people talking at once in a group): everyone live in it, mine one of
 * them, at most four in view (LiveCast: the ones who spoke last; a fifth pushes out the one quiet longest), the videos
 * in one row of equal boxes cropped to fill, the voices as pills under them, and "+N talking · Name" for the rest: a
 * tap brings that one into view in the quietest one's place. Each box shows its picture through the room, else the
 * face (the clip path's one decoder can't show several). All of it moves as one (LiveStage, LiveMotion).
 */
@Composable
internal fun GroupLivePanel(talkers: List<GroupTalker>, myUrgent: Boolean = false) {
    val arriving by com.chencohen.ptt.talk.LiveTalkVideo.arriving.collectAsState()
    val local by com.chencohen.ptt.talk.LiveTalkVideo.local.collectAsState()
    val localPicture by com.chencohen.ptt.talk.LiveTalkVideo.localPicture.collectAsState()
    val me = youLabel(myUrgent)
    // Each ring in its member's own bubble colour (2026-11-29, hen); mine red while urgent.
    val rings = bubbleRings()
    val myRing = if (myUrgent) LibraryColors.Error else rings(true, null)
    // Each one as they last were, kept while they go up, so a box doesn't empty first.
    val last = remember { HashMap<String, GroupTalker>() }
    // The call ended under me: the pill starts from what showed just before (the joined pill's other faces, its clock).
    val ending = talkers.firstOrNull { it.mine }?.ended
    val endedFrom = remember { arrayOfNulls<EndedFrom>(1) }
    val wasJoined = remember { arrayOf<List<GroupTalker>>(emptyList()) }
    if (ending != null && endedFrom[0]?.at != ending.at) {
        val faces = wasJoined[0].filter { !it.mine }.map { VoiceSide(it.user, it.name, false, it.since, it.handsFree, it.handsFreeSince) }
        val my = last[LiveLayout.MINE]
        val clock = when {
            wasJoined[0].isNotEmpty() -> HandsFreeClock.joined(wasJoined[0].map { it.handsFreeSince to it.since })
            my?.handsFree == true -> HandsFreeClock.single(my.handsFreeSince, my.since)
            else -> 0L
        }
        endedFrom[0] = EndedFrom(ending.at, faces, clock)
    }
    talkers.forEach { last[it.key] = it }
    val cast = remember { com.chencohen.ptt.talk.live.LiveCast() }
    var chosen by remember { mutableLongStateOf(0L) }
    val people = talkers.map { com.chencohen.ptt.talk.live.LivePerson(it.key, it.since) }
    val inView = remember(people, chosen) { cast.update(people); cast.shown }
    val hidden = cast.hidden
    val byKey = talkers.associateBy { it.key }
    val connecting = LocalMyPushConnecting.current
    val sides = inView.mapNotNull { k -> byKey[k]?.let { LiveSide(k, it.video, 3f / 4f, mark = !it.video && it.handsFree && !(it.mine && connecting), ended = it.ended?.at ?: 0L) } }
    val screen = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
    val myShape = com.chencohen.ptt.talk.AndroidTalkVideoCapture.HEIGHT.toFloat() / com.chencohen.ptt.talk.AndroidTalkVideoCapture.WIDTH
    val newest = hidden.firstOrNull()?.let { byKey[it.key] }
    fun ringOf(key: String): Color = if (key == LiveLayout.MINE) myRing else rings(false, last[key]?.user)
    // Two or more hands-free on voice in view (2026-11-29, hen): one pill, their faces side by side, one clock.
    val joinKeys = inView.filter { k -> byKey[k]?.let { !it.video && it.handsFree } == true }.takeIf { it.size >= 2 }.orEmpty()
    if (ending == null) wasJoined[0] = joinKeys.mapNotNull { byKey[it] }
    val voiceOf: (GroupTalker) -> VoiceSide = { t -> VoiceSide(if (t.mine) "" else t.user, if (t.mine) me else t.name, t.mine, t.since, t.handsFree, t.handsFreeSince, t.ended) }
    LiveStage(
        sides,
        boxHeight = LocalLiveBoxHeight.current ?: (screen * LIVE_VIDEO_SHARE),
        ring = { ringOf(it.key) },
        handoff = true,
        group = true,
        groupShape = myShape,
        chip = newest?.let { n ->
            {
                MoreTalking(hidden.size, if (n.mine) me else n.name) {
                    cast.choose(n.key, System.currentTimeMillis())
                    chosen = System.currentTimeMillis()
                }
            }
        },
        joined = joinKeys,
        joinedPill = { JoinedPillRow(joinKeys.mapNotNull { last[it] }.map(voiceOf)) { if (it.mine) myRing else rings(false, it.user) } },
        pill = { side, mark ->
            val t = last[side.key]
            if (t?.ended != null) EndedPillRow(voiceOf(t), endedFrom[0]) { if (it.mine) myRing else rings(false, it.user) }
            else if (t != null) VoicePillRow(voiceOf(t), ringOf(side.key), mark)
        },
    ) { side, w, h, p ->
        val t = last[side.key] ?: return@LiveStage
        val voice = VoiceSide(if (t.mine) "" else t.user, if (t.mine) me else t.name, t.mine, t.since)
        val tag = when {
            !t.mine -> t.name
            else -> me
        }
        val room = if (t.mine) null else arriving[t.key]
        val pictured = side.video && if (t.mine) local == null || localPicture else room != null
        LiveBoxInside(voice, tag, w, h, p, pictured = pictured, tagged = true) { box ->
            if (t.mine) {
                if (local != null) com.chencohen.ptt.ui.talk.LocalRoomVideo(local!!, box)
                else com.chencohen.ptt.ui.talk.PushVideoPreview(box, cover = true)
            } else if (room != null) {
                com.chencohen.ptt.ui.talk.RoomVideoView(room, box)
            }
        }
    }
}

/** "+2 talking · Dana" under the group's live overlay: those live but not in view; a tap brings Dana into view. */
@Composable
private fun MoreTalking(count: Int, name: String, choose: () -> Unit) {
    Text(
        stringResource(R.string.talk_more_talking, count, android.text.BidiFormatter.getInstance().unicodeWrap(name)),
        color = LibraryColors.OnInverse, style = LibraryType.Small.copy(textDirection = layoutTextDirection()), maxLines = 1,
        modifier = Modifier.padding(4.dp).shadow(6.dp, CircleShape).background(LibraryColors.Inverse, CircleShape)
            .clickable(role = Role.Button, onClick = choose).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/**
 * The other chats I'm still hearing, as small pills in this chat's own live row (2026-11-30, hen, "C as drawn"; the
 * model is shared: OtherChatPills.inChat): [pills], each chat's name ([names]) and what a tap does ([open]: that chat
 * opens). Given by the app's chat page (ChatRoute); not drawn on the Talk tab (its rows show the live chats).
 */
@androidx.compose.runtime.Immutable
internal class OtherChats(
    val pills: List<com.chencohen.ptt.talk.live.OtherChatPill>,
    val names: Map<String, String>,
    val open: (String) -> Unit,
) {
    companion object {
        val NONE = OtherChats(emptyList(), emptyMap()) {}
    }
}

internal val LocalOtherChats = androidx.compose.runtime.compositionLocalOf { OtherChats.NONE }

/** An other chat's pill's key in the stage. */
private const val OTHER_CHAT = "other:"

/**
 * Another chat's small pill (2026-11-30, hen: smaller than this chat's, not faded): its picture (a contact's face, a
 * group's letter), the faces of who's live there each in their bubble colour's ring, glowing as they are live, and that
 * chat's call time. A tap opens that chat.
 */
@Composable
private fun OtherChatPillView(pill: com.chencohen.ptt.talk.live.OtherChatPill, name: String, open: () -> Unit) {
    val shape = RoundedCornerShape(OTHER_PILL_CORNER)
    val rings = bubbleRings()
    // Left to right whatever the language, as the row's own pills (2026-11-30: no RTL flip; in Hebrew it read time,
    // faces, picture).
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
    Row(
        Modifier.shadow(6.dp, shape).clip(shape).background(pillGrey())
            .clickable(role = Role.Button, onClickLabel = name, onClick = open)
            .testTag("live-pill-other")
            .semantics { contentDescription = name }
            .padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val picture = if (com.chencohen.ptt.messaging.Group.idOf(pill.chat) == null) com.chencohen.ptt.ui.face.faceOf(pill.chat) else null
        Box(Modifier.size(OTHER_PICTURE).clip(CircleShape).background(LibraryColors.Mine), contentAlignment = Alignment.Center) {
            if (picture != null) androidx.compose.foundation.Image(picture, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.size(OTHER_PICTURE))
            else Text(com.chencohen.ptt.messaging.FaceLetter.of(name).orEmpty(), color = LibraryColors.OnMine, style = LibraryType.Small)
        }
        pill.faces.forEachIndexed { i, user ->
            val cant = pill.rings.getOrNull(i) == com.chencohen.ptt.talk.live.FaceRing.CANT_HEAR
            OtherFace(user, rings(user.isEmpty(), user.takeIf { it.isNotEmpty() }), cant)
        }
        Text(com.chencohen.ptt.ui.talk.ticking(pill.since), color = LibraryColors.OnBackground, maxLines = 1, style = PILL_TIMER)
    }
    }
}

/**
 * A face in another chat's pill: small, in its ring, glowing (they are live there); dashed grey with no glow while they
 * can't hear me ([cantHear]; the same morph as the row's own faces).
 */
@Composable
private fun OtherFace(user: String, ring: Color, cantHear: Boolean) {
    val face = com.chencohen.ptt.ui.face.faceOf(user)
    val joined = ringJoined(mine = false, cantHear = cantHear)
    val dashInk = LibraryColors.Muted
    Box(
        Modifier.size(OTHER_FACE + 6.dp).drawBehind {
            val r = (OTHER_FACE / 2).toPx()
            drawCircle(ring.copy(alpha = 0.35f * joined), radius = r + 3.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
            val period = (2 * Math.PI * r / 12).toFloat()
            val on = period * (0.53f + 0.47f * joined)
            drawCircle(
                androidx.compose.ui.graphics.lerp(dashInk, ring, joined), radius = r,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 2.dp.toPx(),
                    pathEffect = if (joined < 1f) androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(on, period - on)) else null,
                ),
            )
        },
        contentAlignment = Alignment.Center,
    ) {
        if (face != null) {
            androidx.compose.foundation.Image(face, null, contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.size(OTHER_FACE - 2.dp))
        } else {
            Box(Modifier.size(OTHER_FACE - 2.dp).background(LibraryColors.Mine, CircleShape), contentAlignment = Alignment.Center) {
                Text(com.chencohen.ptt.messaging.FaceLetter.of(user) ?: "·", color = LibraryColors.OnMine, style = LibraryType.Small)
            }
        }
    }
}

private val OTHER_PILL_CORNER = 22.dp
private val OTHER_PICTURE = 28.dp
private val OTHER_FACE = 22.dp

/**
 * The live row's stage: [sides] in reading order (theirs first), each ONE frame that is a voice pill ([pill], at its
 * own size) or a video box ([box], [boxHeight] high unless they must all shrink to fit) and grows from one to the
 * other. Every frame is placed by LiveLayout and moved by LiveMotion, in pixels from the left edge whatever the
 * language (2026-11-25, hen: in Hebrew items came in at the wrong side and moved in steps): no Row, no arrangement,
 * nothing mirrored. A side comes in from above the stage's top edge (cut there: the chat's header is above it) and
 * leaves the same way.
 */
@Composable
internal fun LiveStage(
    sides: List<LiveSide>,
    boxHeight: Dp,
    modifier: Modifier = Modifier,
    ring: (LiveSide) -> Color,
    /**
     * A pill's inside, with how far its hands-free disc is filled by now, 0 to 1 (LiveRect.mark; 2026-11-29, hen: the
     * ring fills as hands-free begins, carried by the row's own clock, in the same move as anything else changing).
     */
    pill: @Composable (LiveSide, mark: Float) -> Unit,
    /**
     * A group (2026-11-25, hen: several people talking at once): the boxes in one row, equal widths, each [groupShape]
     * wide for 1 high at most and cropped to fill; the pills under them, face only when the names don't fit; [chip]
     * (the ones live but not in view) centred under all. Else (one to one) the row as it always was.
     */
    group: Boolean = false,
    groupShape: Float = 3f / 4f,
    chip: (@Composable () -> Unit)? = null,
    /**
     * The chat's own row: where its items are on the screen is kept for the floating window that takes them over as
     * the chat goes, and items the floating window hands back come from where they were there ([LiveHandoff]).
     */
    handoff: Boolean = false,
    /**
     * Voice sides that join into one pill (2026-11-29, hen: both hands-free, "one pill with both avatars", "with nice
     * animation that joins the pills"), in reading order, with [joinedPill] its inside. The first one's frame becomes
     * the joined pill; the others glide into it and fade, in the same move: one frame where there were several.
     */
    joined: List<String> = emptyList(),
    joinedPill: (@Composable () -> Unit)? = null,
    /**
     * What is joined in one pill (2026-12-01, hen): for a video it is one grey pill round both, the voice only a face (its
     * circle filled, [face]) in a slot as high as the picture, one clock centred under all and, between two videos, a
     * name under each ([VideoPill]); the frames glide together in the row's move as the shell fades in.
     */
    joinKind: Joined.Kind = Joined.Kind.NONE,
    face: (@Composable (LiveSide, fill: Float) -> Unit)? = null,
    /** A box's inside, drawn in the frame: its picture's full size [w] × [h], and how far it is a box by now, 0 to 1. */
    box: @Composable androidx.compose.foundation.layout.BoxScope.(side: LiveSide, w: Dp, h: Dp, p: Float) -> Unit,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val motion = remember { LiveMotion() }
    // The other chats' small pills, in the chat's own row only (OtherChats): after this chat's items, centred with
    // them, left to right whatever the language; each one moves with the row's one move.
    val others = if (handoff) LocalOtherChats.current else OtherChats.NONE
    val otherKeys = others.pills.map { OTHER_CHAT + it.chat }
    val lastOthers = remember { HashMap<String, Pair<com.chencohen.ptt.talk.live.OtherChatPill, String>>() }
    others.pills.forEach { lastOthers[OTHER_CHAT + it.chat] = it to (others.names[it.chat] ?: it.chat) }
    // No grey dashes on my pill's outline, even while my push connects (2026-12-08, hen: "the chat pill shouldn't be
    // with the bigger grey circle, only the smaller circle if the other side doesn't hear me"): only my face's ring
    // tells it (myFaceJoined).
    val myJoined = 1f
    val dashInk = LibraryColors.Muted
    // Each pill's own size, measured; each side as it last was (kept while it goes); each box's size.
    val pills = remember { androidx.compose.runtime.mutableStateMapOf<String, androidx.compose.ui.unit.IntSize>() }
    val known = remember { HashMap<String, LiveSide>() }
    // Where each pill's middle was while it was a pill: its face stays there as the frame grows into a box, fading in
    // place (2026-12-01, hen: "the avatar should fade out with fixed position"); the frame's centre can move as it
    // widens beside another item.
    val restCentre = remember { HashMap<String, Float>() }
    val boxes = remember { HashMap<String, Pair<Float, Float>>() }
    sides.forEach { known[it.key] = it }
    val lastChip = remember { arrayOfNulls<@Composable () -> Unit>(1) }
    if (chip != null) lastChip[0] = chip
    // Joined (only voices, two or more of them here): the pill's inside as it last was, kept while it comes apart.
    val byKey = sides.associateBy { it.key }
    val joining = joinedPill != null && joined.size >= 2 && joined.all { byKey[it]?.video == false }
    val lastJoined = remember { arrayOf<List<String>>(emptyList()) }
    val lastJoinedPill = remember { arrayOfNulls<@Composable () -> Unit>(1) }
    if (joining) {
        lastJoined[0] = joined
        lastJoinedPill[0] = joinedPill
    }
    // A video joined (not in a group): its two sides, in reading order, kept while the join comes apart.
    val vjoining = !group && (joinKind == Joined.Kind.VIDEO_VOICE || joinKind == Joined.Kind.VIDEOS) &&
        byKey[LiveLayout.THEIRS] != null && byKey[LiveLayout.MINE] != null
    val lastV = remember { arrayOf<List<String>>(emptyList()) }
    if (vjoining) lastV[0] = listOf(LiveLayout.THEIRS, LiveLayout.MINE)
    // One kind of join starting makes the other forgotten: merge is one float for both, so going straight from a voice
    // join to a video join (or back) never lets it reach 0, and the old keys would stay drawn. (2026-12-01, hen: from
    // both hands-free on voice, sliding up to video left an empty video tile with the old joined pill in it.)
    if (vjoining) lastJoined[0] = emptyList()
    if (joining) lastV[0] = emptyList()
    // How far they are joined, in the same 300 ms and curve as the frames' move (LiveMotion): one move.
    val merge by androidx.compose.animation.core.animateFloatAsState(
        if (joining || vjoining) 1f else 0f, tween(300, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "pills join",
    )
    // The video join's layout as last worked out (the pictures' and faces' places in their frames, kept while it parts).
    val joint = remember { arrayOfNulls<VideoPill.Joint>(1) }
    // My call-ended pill: it is the joined pill from here on (the others gone at once from the row; it draws their faces
    // leaving as it narrows, in the row's one move), and it leaves off the screen's top edge, past the chat's header.
    val endedSide = sides.firstOrNull { it.ended != 0L }
    val endedKey = remember { arrayOfNulls<String>(1) }
    val takenOver = remember { longArrayOf(0L) }
    // From a joined VIDEO pill (EndedVideo): its grey narrows round my frame while their tile slides out its side.
    val taken = remember { arrayOfNulls<TakenVideo>(1) }
    if (endedSide != null) {
        endedKey[0] = endedSide.key
        if (takenOver[0] != endedSide.ended) {
            takenOver[0] = endedSide.ended
            if (endedSide.key in lastJoined[0]) {
                (lastJoined[0] - endedSide.key).forEach { motion.drop(it) }
                lastJoined[0] = emptyList()
            } else if (endedSide.key in lastV[0] && merge > 0f) {
                val them = lastV[0].firstOrNull { it != endedSide.key }
                val from = motion.rects
                val union = VideoPill.union(from, lastV[0])
                val theirRect = them?.let { from[it] }
                val mineRect = from[endedSide.key]
                if (them != null && union != null && theirRect != null && mineRect != null) {
                    // Was mine the voice beside their video (its face half way down the picture)?
                    val faceDown = joint[0]?.pictures?.get(endedSide.key)?.takeIf { mineRect.video < 0.5f }?.let { it.y + it.h / 2 }
                    taken[0] = TakenVideo(them, theirRect, mineRect, union, from, lastV[0].mapNotNull { known[it] }, faceDown)
                    motion.place(EndedVideo.SHELL, union)
                }
                lastV[0] = emptyList()
            }
        }
    } else if (endedKey[0]?.let { it in byKey || it !in motion.rects } == true) endedKey[0] = null
    val joinedKeys = if (joining) joined else lastJoined[0].takeIf { merge > 0f }.orEmpty()
    val vKeys = if (vjoining) lastV[0] else lastV[0].takeIf { merge > 0f }.orEmpty()
    // Over once the grey is gone and their tile is out (or something is live again).
    if (taken[0] != null && (vjoining || (EndedVideo.SHELL !in motion.rects && taken[0]!!.them !in motion.rects))) {
        motion.drop(EndedVideo.SHELL)
        taken[0] = null
    }
    // Read below: the stage is laid out again on each frame of a move.
    val frame = remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val running = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    // The stage's top left on the screen.
    val origin = remember { FloatArray(2) }
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier.fillMaxWidth().then(
            if (handoff) Modifier.onGloballyPositioned { c ->
                val p = c.localToScreen(androidx.compose.ui.geometry.Offset.Zero)
                origin[0] = p.x
                origin[1] = p.y
            } else Modifier,
        ),
    ) {
        val width = constraints.maxWidth.toFloat()
        val side = with(density) { 12.dp.toPx() }
        val top = with(density) { 8.dp.toPx() }
        val gap = with(density) { 6.dp.toPx() }
        // A pill's width as it counts in the row: hands-free or not, the same (2026-11-29, hen: no handset any more).
        @Suppress("UNUSED_PARAMETER") fun wide(s: LiveSide, measured: androidx.compose.ui.unit.IntSize) = measured.width.toFloat()
        // Any change of the ended pill's size is part of its one move.
        val small = if (endedSide != null) 0f else with(density) { 16.dp.toPx() }
        // The ended pill going: up past the screen's top edge, from wherever the chat has the stage.
        val offScreen: ((LiveRect) -> LiveRect)? = when {
            endedSide == null && endedKey[0] != null -> { r -> r.copy(y = -(r.h + top + origin[1] + 4 * top)) }
            // Their tile out of the joined video, sideways.
            endedSide != null -> taken[0]?.let { t -> { r -> EndedVideo.away(r, t.mine) } }
            else -> null
        }
        frame.longValue
        // A pill (or the chip) not measured yet (it is, a frame from now): the row waits for it, so nothing moves twice.
        val chipSize = if (chip != null) pills[LiveGroupLayout.MORE] else null
        val joinedSize = if (joining) pills[JOINED] else null
        val joinReady = !joining || joinedSize != null
        // The joined ones are one item, in the first one's place; the others rest where it does (LiveMotion glides them there).
        val host = joined.firstOrNull()
        fun folded(placed: Map<String, LiveRect>): Map<String, LiveRect> =
            if (!joining || host == null) placed else placed + joined.drop(1).mapNotNull { k -> placed[host]?.let { k to it } }
        val laid = sides.filter { !joining || it.key == host || it.key !in joined }
        // The other chats' pills: measured first (a frame from now), then given their room beside the row's own.
        val othersReady = otherKeys.all { pills[it] != null }
        val othersW = if (otherKeys.isEmpty()) 0f else otherKeys.sumOf { (pills[it]?.width ?: 0).toDouble() }.toFloat() + gap * otherKeys.size
        fun withShell(placed: Map<String, LiveRect>): Map<String, LiveRect> {
            val mine = placed[LiveLayout.MINE]
            return if (taken[0] != null && endedSide != null && mine != null && EndedVideo.SHELL in motion.rects) placed + (EndedVideo.SHELL to mine) else placed
        }
        fun withOthers(placed: Map<String, LiveRect>): Map<String, LiveRect> {
            if (otherKeys.isEmpty()) return placed
            val own = placed.values
            var x = if (own.isEmpty()) (width - othersW + gap) / 2 else own.maxOf { it.x + it.w } + gap
            val out = LinkedHashMap(placed)
            for (k in otherKeys) {
                val size = pills.getValue(k)
                out[k] = LiveRect(x, 0f, size.width.toFloat(), size.height.toFloat(), 0f)
                x += size.width + gap
            }
            return out
        }
        if (group && othersReady && joinReady && sides.all { it.video || pills[it.key] != null } && (chip == null || chipSize != null)) {
            val full = with(density) { boxHeight.toPx() }
            val (bw, bh) = LiveGroupLayout.boxSize(sides.count { it.video }, full, groupShape, width - 2 * side - othersW, gap)
            val slots = laid.map { s ->
                if (s.video) LiveSlot(s.key, true).also { boxes[s.key] = bw to bh }
                else if (joining && s.key == host) joinedSize!!.let { LiveSlot(s.key, false, it.width.toFloat(), it.height.toFloat(), faceW = it.width.toFloat(), mark = s.mark) }
                else pills.getValue(s.key).let { LiveSlot(s.key, false, wide(s, it), it.height.toFloat(), mark = s.mark) }
            }
            motion.target(
                withOthers(folded(LiveGroupLayout.place(slots, width - 2 * side - othersW, gap, full, groupShape, rtl, left = side, chip = chipSize?.let { it.width.toFloat() to it.height.toFloat() }))),
                offTop = top + with(density) { 12.dp.toPx() }, small = small, away = offScreen, from = handedBack(handoff, origin, top),
            )
        } else if (!group && othersReady && joinReady && sides.all { it.video || pills[it.key] != null }) {
            // The joined pill at its own width.
            fun pillW(s: LiveSide) = if (joining && s.key == host) joinedSize!!.width.toFloat() else wide(s, pills.getValue(s.key))
            fun pillH(s: LiveSide) = (if (joining && s.key == host) joinedSize!! else pills.getValue(s.key)).height.toFloat()
            // A video is a pill round its picture (VideoPill): padding on the top and sides, the clock's row under.
            val padPx = with(density) { VideoPill.PAD.dp.toPx() }
            val clockPx = with(density) { VideoPill.CLOCK_ROW.dp.toPx() }
            val h = LiveLayout.boxHeight(
                with(density) { boxHeight.toPx() }, laid.filter { it.video }.map { it.shape },
                laid.filter { !it.video }.map { pillW(it) }, width - 2 * side, gap, padPx,
            )
            laid.filter { it.video }.forEach { boxes[it.key] = h * it.shape to h }
            if (vjoining) {
                val parts = laid.map { s -> VideoPill.Part(s.key, if (s.video) h * s.shape else pillW(s), s.video) }
                val jt = VideoPill.joined(parts, h, width - othersW, rtl, 0f, padPx, clockPx)
                joint[0] = jt
                motion.target(withOthers(jt.cells), offTop = top + with(density) { 12.dp.toPx() }, small = small, away = offScreen, from = handedBack(handoff, origin, top))
            } else {
                val items = laid.map { s ->
                    if (s.video) VideoPill.size(h * s.shape, h, padPx, clockPx).let { (w, ph) -> LiveItem(s.key, w, ph, true) }
                    else LiveItem(s.key, pillW(s), pillH(s), false, mark = s.mark, guest = s.guest)
                }
                // From above the stage's top edge, the shadow too.
                motion.target(withShell(withOthers(folded(LiveLayout.place(items, width - othersW, gap, rtl, guestMiddle = padPx + h / 2)))), offTop = top + with(density) { 12.dp.toPx() }, small = small, away = offScreen, from = handedBack(handoff, origin, top))
            }
        }
        androidx.compose.runtime.SideEffect {
            if (handoff) com.chencohen.ptt.talk.live.LiveHandoff.chatRow(origin[0], origin[1] + top, motion.goals.filterKeys { !motion.leaving(it) && it != EndedVideo.SHELL })
            if (motion.running && running[0]?.isActive != true) {
                running[0] = scope.launch {
                    // The system's animation speed (Remove animations: at once), as the app's other animations.
                    val scale = coroutineContext[androidx.compose.ui.MotionDurationScale]?.scaleFactor ?: 1f
                    while (motion.running) androidx.compose.runtime.withFrameMillis {
                        motion.frame(it, scale)
                        frame.longValue = it
                        // `adb shell setprop log.tag.LiveRow VERBOSE`: each frame of a move, to check it is one move.
                        if (android.util.Log.isLoggable(LIVE_ROW, android.util.Log.VERBOSE)) {
                            android.util.Log.v(LIVE_ROW, "frame $it: " + motion.rects.entries.joinToString { (k, r) -> "$k cx=%.1f top=%.1f w=%.1f h=%.1f".format(r.centreX, top + r.y, r.w, r.h) })
                        }
                    }
                }
            }
        }
        val rects = motion.rects
        val shown = (sides.map { it.key } + otherKeys + rects.keys).distinct().filter { it != LiveGroupLayout.MORE && it != EndedVideo.SHELL } + listOfNotNull(LiveGroupLayout.MORE.takeIf { chip != null || it in rects }) +
            listOfNotNull(JOINED.takeIf { joining })
        // A video join's shell goes under the frames, its clock and names over them.
        val unionRect = if (vKeys.isEmpty()) null else VideoPill.union(rects, vKeys)
        // The ended video's grey, under the frames, its clock and names fading out over them as their tile goes.
        val shellRect = taken[0]?.let { rects[EndedVideo.SHELL] }
        val gone = taken[0]?.let { EndedVideo.gone(it.theirs, rects[it.them]) } ?: 0f
        val withUnion = when {
            unionRect != null -> listOf(UNION) + shown + UNION_ROW
            shellRect != null -> listOf(UNION) + shown + UNION_ROW
            else -> shown
        }
        val rectOf: (String) -> LiveRect? = { k -> if (k == UNION || k == UNION_ROW) unionRect ?: shellRect else rects[k] }
        androidx.compose.ui.layout.Layout(
            content = {
                withUnion.forEach { k ->
                    if (k == UNION) {
                        // The joined video pill's own grey and shadow: the frames' fade as it comes (one pill, not two).
                        androidx.compose.runtime.key(k) {
                            val round = RoundedCornerShape(VIDEO_PILL_CORNER)
                            val whole = unionRect == null
                            Box(Modifier.testTag("live-union").graphicsLayer { alpha = if (whole) 1f else merge }.shadow(6.dp, round).clip(round).background(pillGrey()))
                        }
                        return@forEach
                    }
                    if (k == UNION_ROW) {
                        androidx.compose.runtime.key(k) {
                            val t = taken[0]
                            if (unionRect != null) VideoJoinRow(vKeys.mapNotNull { known[it] }, joint[0], rects, unionRect, merge, with(density) { VideoPill.PAD.dp.toPx() }, rtl)
                            // As it was, fading where it was: the names stay put, the clock goes with the grey's bottom.
                            else if (t != null && shellRect != null) VideoJoinRow(t.sides, joint[0], t.from, shellRect, 1f - gone, with(density) { VideoPill.PAD.dp.toPx() }, rtl, joinedAt = 1f)
                        }
                        return@forEach
                    }
                    if (k == JOINED) {
                        // The joined pill at its own size, only measured: its first one's frame shows it.
                        androidx.compose.runtime.key(k) {
                            Box(Modifier.wrapContentSize(unbounded = true).onSizeChanged { pills[k] = it }) { joinedPill?.invoke() }
                        }
                        return@forEach
                    }
                    if (k.startsWith(OTHER_CHAT)) {
                        // Another chat's pill, at its own size; as it last was while it goes up.
                        androidx.compose.runtime.key(k) {
                            val (pill, name) = lastOthers.getValue(k)
                            Box(Modifier.wrapContentSize(unbounded = true).onSizeChanged { pills[k] = it }) {
                                OtherChatPillView(pill, name) { others.open(pill.chat) }
                            }
                        }
                        return@forEach
                    }
                    if (k == LiveGroupLayout.MORE) {
                        // The chip, at its own size; as it last was while it goes up.
                        androidx.compose.runtime.key(k) {
                            Box(Modifier.wrapContentSize(unbounded = true).onSizeChanged { pills[k] = it }) { (chip ?: lastChip[0])?.invoke() }
                        }
                        return@forEach
                    }
                    val s = known.getValue(k)
                    androidx.compose.runtime.key(k) {
                        val p = rects[k]?.video ?: if (s.video) 1f else 0f
                        // A one-to-one video is a pill round its picture: corners 28 (the voice pill's 32 becoming them).
                        val pillVideo = !group && (s.video || p > 0f)
                        val shape = RoundedCornerShape(androidx.compose.ui.unit.lerp(32.dp, if (pillVideo) VIDEO_PILL_CORNER else 18.dp, p))
                        val size = boxes[k]
                        val joined = if (k == LiveLayout.MINE) myJoined else 1f
                        val line = androidx.compose.ui.graphics.lerp(dashInk, ring(s), joined).copy(alpha = 1f - (if (pillVideo) 0f else 0.6f) * p)
                        // In a joined pill: the first one's frame is the pill, its line going from each one's colour at
                        // its end (each one's bubble colour); the others fade as they glide into it.
                        val inJoin = k in joinedKeys
                        val inVideoJoin = k in vKeys
                        // Of an ended video join: their tile keeps its joined look as it goes; my frame shows only the
                        // one narrowing grey, its picture leaving its slot as it shrinks.
                        val leaver = taken[0]?.them == k
                        val shrinker = taken[0] != null && k == endedSide?.key && EndedVideo.SHELL in rects
                        val slotted = when {
                            inVideoJoin -> merge
                            leaver -> 1f
                            shrinker -> p
                            else -> 0f
                        }
                        val hostHere = inJoin && k == joinedKeys.first()
                        val fade = if (leaver) 1f - gone else if (inJoin && !hostHere) 1f - merge else 1f
                        val ends = if (hostHere) joinedKeys.mapNotNull { known[it] }.let { j -> listOf(ring(j.first()), ring(j.last())) }.let { if (rtl) it.reversed() else it } else null
                        val brush = ends?.let { (a, b) ->
                            androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(androidx.compose.ui.graphics.lerp(line, a, merge), androidx.compose.ui.graphics.lerp(line, b, merge)))
                        }
                        // The shell (shadow and grey) of a frame in a video join gives way to the one pill's.
                        val shellAlpha = if (leaver || shrinker) 0f else if (inVideoJoin) 1f - merge else 1f
                        Box(Modifier.testTag("live-$k").graphicsLayer { alpha = fade }) {
                            // A neutral grey of its own, no coloured outline (2026-11-29, hen picked "A"); only my push
                            // pill has no dashes either (2026-12-08). A video pill stays this grey (no black).
                            Box(
                                Modifier.fillMaxSize().graphicsLayer { alpha = shellAlpha }.shadow(6.dp, shape).clip(shape)
                                    .background(if (pillVideo) pillGrey() else androidx.compose.ui.graphics.lerp(pillGrey(), Color.Black, p)),
                            )
                            Box(
                                Modifier.fillMaxSize().clip(shape).then(
                                    if (joined < 1f) Modifier.joiningBorder(line, androidx.compose.ui.unit.lerp(32.dp, if (pillVideo) VIDEO_PILL_CORNER else 18.dp, p), joined)
                                    else if (PILL_OUTLINE && brush != null) Modifier.border(1.dp, brush, shape)
                                    else if (PILL_OUTLINE) Modifier.border(1.dp, line, shape)
                                    else Modifier,
                                ),
                                contentAlignment = Alignment.Center,
                            ) {
                                val rect = rects[k]
                                if ((s.video || p > 0f) && size != null) {
                                    val bw = with(density) { size.first.toDp() }
                                    val bh = with(density) { size.second.toDp() }
                                    if (!pillVideo) box(s, bw, bh, p)
                                    else {
                                        // The picture inset evenly as the frame grows, filling what the rim leaves
                                        // (VideoPill.opening: one move, the same on both sides); in a join, toward its
                                        // slot's own insets.
                                        val pad = with(density) { VideoPill.PAD.dp.toPx() }
                                        val clockRowPx = with(density) { VideoPill.CLOCK_ROW.dp.toPx() }
                                        val cell = joint[0]?.cells?.get(k)
                                        val pic = joint[0]?.pictures?.get(k)
                                        val m = if (cell != null && pic != null) slotted else 0f
                                        val lead = if (m > 0f) pad + (pic!!.x - cell!!.x - pad) * m else pad
                                        val trail = if (m > 0f) pad + (cell!!.x + cell.w - pic!!.x - pic.w - pad) * m else pad
                                        val fw = rect?.w ?: (size.first + 2 * pad)
                                        val fh = rect?.h ?: (size.second + pad + clockRowPx)
                                        val open = VideoPill.opening(fw, fh, p, lead, trail, pad, clockRowPx)
                                        val scale = VideoPill.cover(open, size.first, size.second)
                                        // Corners that run beside the frame's: its own less the pad, at rest the picture's.
                                        val corner = with(density) { (androidx.compose.ui.unit.lerp(32.dp, VIDEO_PILL_CORNER, p).toPx() - open.y).coerceAtLeast(0f).toDp() }
                                        Box(
                                            Modifier.align(androidx.compose.ui.AbsoluteAlignment.TopLeft).absoluteOffset { androidx.compose.ui.unit.IntOffset(kotlin.math.round(open.x).toInt(), kotlin.math.round(open.y).toInt()) }
                                                .requiredSize(with(density) { open.w.toDp() }, with(density) { open.h.toDp() }).clip(RoundedCornerShape(corner)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Box(Modifier.requiredSize(bw, bh).graphicsLayer { scaleX = scale; scaleY = scale }) { box(s, bw, bh, p) }
                                        }
                                        // The call time under the picture: its own clock; the joined pill's takes over.
                                        Text(
                                            com.chencohen.ptt.ui.talk.ticking(s.clock), color = LibraryColors.OnBackground, maxLines = 1, style = PILL_TIMER,
                                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = (VideoPill.CLOCK_ROW.dp - 14.dp) / 2)
                                                .graphicsLayer { alpha = if (leaver || shrinker) 0f else p * (1f - (if (inVideoJoin) merge else 0f)) },
                                        )
                                    }
                                }
                                if (!s.video || p < 1f) {
                                    // At its own size whatever the frame's, centred: the frame growing covers or uncovers it.
                                    // In a group, a frame narrower than the pill (face only: the names don't fit) keeps its face,
                                    // at the language's start side, in view: the pill slides to that edge, the frame covering
                                    // the words (less so as it grows into a box).
                                    // The hands-free disc as far as the frame's move has filled it by now.
                                    val mark = (rects[k]?.mark ?: if (s.mark) 1f else 0f).coerceIn(0f, 1f)
                                    val frameW = rects[k]?.w ?: 0f
                                    val full = pills[k]?.width?.toFloat() ?: 0f
                                    val own = full
                                    val fit = if (group && frameW in 0.5f..<own) frameW + (own - frameW) * p else own
                                    val slide = if (full > 0f) (full - fit) / 2 * (if (rtl) -1 else 1) else 0f
                                    if (rect != null && p <= 0f) restCentre[k] = rect.centreX
                                    val hold = if (rect != null && p > 0f && !inJoin && !inVideoJoin && !leaver && !shrinker) (restCentre[k] ?: rect.centreX) - rect.centreX else 0f
                                    // At the frame's top (its top edge stays put in every move): a pill growing down for its
                                    // timer, or shrinking back, keeps its face where it is.
                                    Box(
                                        Modifier.align(Alignment.TopCenter).wrapContentSize(Alignment.TopCenter, unbounded = true).onSizeChanged { pills[k] = it }
                                            .graphicsLayer {
                                                alpha = (1f - p) * (if (leaver) 0f else if (inJoin || inVideoJoin) 1f - merge else 1f)
                                                translationX = slide + hold
                                                // My voice face comes up from its slot half way down their video.
                                                val down = taken[0]?.faceDown
                                                if (shrinker && down != null) translationY = (down - 28.dp.toPx()).coerceAtLeast(0f) * (1f - gone)
                                            },
                                    ) { pill(s, mark) }
                                    // The joined pill comes in as its own pills go, in the first one's frame.
                                    if (hostHere) {
                                        Box(Modifier.align(Alignment.TopCenter).wrapContentSize(Alignment.TopCenter, unbounded = true).graphicsLayer { alpha = merge }) {
                                            (joinedPill ?: lastJoinedPill[0])?.invoke()
                                        }
                                    }
                                    // A voice beside a video in one pill: its face alone, its circle filled, in the picture's slot.
                                    if ((inVideoJoin || leaver) && !s.video && face != null) {
                                        val merge = if (leaver) 1f else merge
                                        val pic = joint[0]?.let { j -> j.pictures[k]?.let { pic -> j.cells[k]?.let { c -> pic to c } } }
                                        val faceBox = with(density) { 52.dp.toPx() }
                                        val cx = if (pic != null) (pic.first.centreX - pic.second.x) else (rect?.w ?: 0f) / 2
                                        val cy = if (pic != null) (pic.first.y + pic.first.h / 2) else with(density) { 28.dp.toPx() }
                                        val fx = (rect?.w ?: 0f) / 2 + (cx - (rect?.w ?: 0f) / 2) * merge
                                        val fy = with(density) { 28.dp.toPx() } + (cy - with(density) { 28.dp.toPx() }) * merge
                                        Box(
                                            Modifier.align(androidx.compose.ui.AbsoluteAlignment.TopLeft).absoluteOffset { androidx.compose.ui.unit.IntOffset(kotlin.math.round(fx - faceBox / 2).toInt(), kotlin.math.round(fy - faceBox / 2).toInt()) }
                                                .graphicsLayer { alpha = merge },
                                        ) { face(s, merge) }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            // Cut at the stage's top edge: a side comes out from under the header, not over it.
            modifier = Modifier.drawWithContent {
                val cut = if (endedSide == null && endedKey[0]?.let { motion.leaving(it) } == true) -(origin[1] + 4 * top) else 0f
                clipRect(left = -size.width, top = cut, right = 2 * size.width, bottom = size.height + 4 * top) { this@drawWithContent.drawContent() }
            },
        ) { measurables, constraints ->
            val placed = measurables.mapIndexed { i, m ->
                val r = rectOf(withUnion[i])
                if (r == null) {
                    // Not in the row yet: only measured (its pill's size is wanted).
                    m.measure(androidx.compose.ui.unit.Constraints.fixed(0, 0))
                    null
                } else {
                    // Both edges from the centre: growing, the frame's centre stays where it is to the pixel.
                    val left = kotlin.math.round(r.centreX - r.w / 2).toInt()
                    val right = kotlin.math.round(r.centreX + r.w / 2).toInt()
                    Triple(m.measure(androidx.compose.ui.unit.Constraints.fixed((right - left).coerceAtLeast(0), kotlin.math.round(r.h).toInt().coerceAtLeast(0))), left, kotlin.math.round(top + r.y).toInt())
                }
            }
            val bottom = rects.values.maxOfOrNull { top + it.bottom + top } ?: 0f
            layout(constraints.maxWidth, kotlin.math.ceil(bottom).toInt().coerceAtLeast(0)) {
                // Left to right always (place, never placeRelative): the language picks the order, not the geometry.
                placed.forEach { it?.let { (p, x, y) -> p.place(x, y) } }
            }
        }
    }
}

/**
 * A joined video pill as the call-ended pill took it over: [them] the other side's key, their frame ([theirs]) and
 * mine as they stood, the joined pill's [union], every frame then ([from]) with its [sides] for the names, and where my
 * face stood if I was the voice beside their video ([faceDown], px from the top).
 */
private class TakenVideo(
    val them: String, val theirs: LiveRect, val mine: LiveRect, val union: LiveRect,
    val from: Map<String, LiveRect>, val sides: List<LiveSide>, val faceDown: Float?,
)

/** The joined pill's key, for measuring it (LiveStage's [joined]). */
private const val JOINED = "joined"

/** A video join's shell (under the frames) and its clock and names (over them). */
private const val UNION = "union"
private const val UNION_ROW = "union-row"

/** The video pill's corners and its picture's (2026-12-01, hen: "make both videos with rounded corners"). */
private val VIDEO_PILL_CORNER = 28.dp
private val VIDEO_PICTURE_CORNER = 22.dp

/**
 * A joined video pill's bottom row: the one clock centred under all, and between two videos a name under each picture,
 * ellipsized short of the clock; as far as [merge] has them (2026-12-01, hen). [sides] the joined ones in reading order.
 */
@Composable
private fun VideoJoinRow(sides: List<LiveSide>, joint: VideoPill.Joint?, rects: Map<String, LiveRect>, union: LiveRect?, merge: Float, pad: Float, rtl: Boolean, joinedAt: Float = merge) {
    if (union == null || sides.isEmpty()) return
    val density = androidx.compose.ui.platform.LocalDensity.current
    // The first of their hands-free starts: the call's time.
    val since = com.chencohen.ptt.talk.HandsFreeClock.joined(sides.map { it.clock to it.clock })
    val names = sides.size == 2 && sides.all { it.video }
    val rowH = with(density) { VideoPill.CLOCK_ROW.dp.toPx() }
    val clockW = with(density) { 44.dp.toPx() }
    Box(Modifier.testTag("live-union-row").graphicsLayer { alpha = merge }) {
        Text(
            com.chencohen.ptt.ui.talk.ticking(since), color = LibraryColors.OnBackground, maxLines = 1, style = PILL_TIMER,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = (VideoPill.CLOCK_ROW.dp - 14.dp) / 2),
        )
        if (names && joint != null) sides.forEach { side ->
            val pic = joint.pictures[side.key]
            val cell = joint.cells[side.key]
            val at = rects[side.key]
            if (pic != null && cell != null && at != null) {
                // Centred under its picture where the picture is now (the slot's place in its frame, as far as it has glided).
                val x = at.x + pad + (pic.x - cell.x - pad) * joinedAt + pic.w / 2 - union.x
                val room = (kotlin.math.abs(x - union.w / 2) * 2 - clockW).coerceAtLeast(0f)
                val w = minOf(pic.w, room)
                Text(
                    side.name, color = LibraryColors.OnBackground, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center, style = LibraryType.Small.copy(textDirection = layoutTextDirection()),
                    modifier = Modifier.align(androidx.compose.ui.AbsoluteAlignment.BottomLeft)
                        .absoluteOffset { androidx.compose.ui.unit.IntOffset(kotlin.math.round(x - w / 2).toInt(), -kotlin.math.round((rowH - with(density) { 14.dp.toPx() }) / 2).toInt()) }
                        .requiredSize(with(density) { w.toDp() }, 14.dp),
                )
            }
        }
    }
}

/**
 * Where an item the floating window just handed back starts in the chat's stage (its top left on the screen [origin],
 * its items' resting top [top]): where it was in the floating window (2026-11-27, hen: back in the chat "the video
 * should move to the in-chat position").
 */
private fun handedBack(handoff: Boolean, origin: FloatArray, top: Float): ((String, LiveRect) -> LiveRect?)? {
    if (!handoff) return null
    val back = com.chencohen.ptt.talk.live.LiveHandoff.recentFloating(System.currentTimeMillis()).takeIf { it.isNotEmpty() } ?: return null
    return { key, t -> back[key]?.let { s -> LiveRect(s.left - origin[0], s.top - origin[1] - top, s.w, s.h, t.video, t.mark) } }
}

/**
 * A video box's inside (2026-11-25, hen: "the voice pill should transform to a video box"): the picture at the box's
 * full size [w] × [h], centred, so the growing frame uncovers it; it fades in once [pictured] (its first picture), the
 * face shown large until then, so the box is never black; the tag fades in at the bottom as the frame becomes a box
 * ([p], 0 to 1).
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.LiveBoxInside(side: VoiceSide, tag: String, w: Dp, h: Dp, p: Float, pictured: Boolean, tagged: Boolean, lateFace: Boolean = side.mine, picture: @Composable (Modifier) -> Unit) {
    val shown by androidx.compose.animation.core.animateFloatAsState(if (pictured) 1f else 0f, tween(250), label = "first picture")
    // Once it has shown a picture, a box going back into a pill brings no large face.
    val had = remember { booleanArrayOf(false) }
    if (pictured) had[0] = true
    Box(Modifier.requiredSize(w, h).graphicsLayer { alpha = shown }) { picture(Modifier.fillMaxSize()) }
    // Until the first picture: the face, large. Not for my own box as it opens (it opens on the camera's first frame,
    // so its picture is a moment away, and a second face beside the pill's own jumped in the move; 2026-12-01, hen's
    // recording): only if my picture still isn't there [MY_FACE_AFTER_MS] later.
    // One to one, theirs too (2026-12-01, hen): the box opens on the picture, so no large face crosses it as it grows.
    var late by remember { androidx.compose.runtime.mutableStateOf(!lateFace) }
    LaunchedEffect(lateFace) {
        if (lateFace) {
            delay(MY_FACE_AFTER_MS)
            late = true
        }
    }
    if (shown < 1f && late && !(side.mine && had[0])) {
        Box(Modifier.graphicsLayer { alpha = p * (1f - shown) }) { BigFace(side) }
    }
    // A group's boxes name who they are; the one-to-one video pill has no name, no dot (2026-12-01, hen).
    if (tagged) LiveTag(tag, Modifier.align(Alignment.TopCenter).padding(8.dp).graphicsLayer { alpha = p })
}

/** How long my own box waits for its picture before it shows my face large in its place. */
private const val MY_FACE_AFTER_MS = 700L

/** The face, large, while the box waits for its first picture. */
@Composable
private fun BigFace(side: VoiceSide) {
    val face = com.chencohen.ptt.ui.face.faceOf(if (side.mine) "" else side.user)
    if (face != null) {
        androidx.compose.foundation.Image(face, side.name, contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.size(96.dp))
    } else {
        Box(Modifier.size(72.dp).background(LibraryColors.Mine, CircleShape), contentAlignment = Alignment.Center) {
            Text(com.chencohen.ptt.messaging.FaceLetter.of(side.name).orEmpty(), color = LibraryColors.OnMine, style = LibraryType.RowTitle)
        }
    }
}

/** Someone pushing voice in the chat, for the [VoiceBar]: their face ("" is mine), name, and when they started. */
internal data class VoiceSide(
    val user: String, val name: String, val mine: Boolean, val since: Long,
    /** Their push (or mine) goes on hands-free: the ring fills into a disc; two hands-free voices join (JoinedPillRow). */
    val handsFree: Boolean = false,
    /** When it went hands-free (Talker.handsFreeSince, TalkUiState.myHandsFreeSince; 0 unknown): the joined pill's clock. */
    val handsFreeSince: Long = 0L,
    /** My call-ended pill (CallEnded): they ended the call while I was live. */
    val ended: EndedLook? = null,
)

/** The call-ended pill, of the call ended [at] (HungUp.at); [tap] sends it away at once. */
internal data class EndedLook(val at: Long, val tap: () -> Unit)

/**
 * What the call-ended pill of the end [at] starts from: the other faces of the joined pill I was in ([others], none: my
 * own pill alone) and the clock it showed (from [clock]; 0: none, a held push).
 */
internal data class EndedFrom(val at: Long, val others: List<VoiceSide>, val clock: Long)

/**
 * My own push is still connecting (2026-11-27, hen: "livekit only, show connection indication without words, only
 * visual", shown in the pill, "not spinning, something with less movement"): its chat's room isn't ready, so nothing
 * goes out yet. My face's ring then shows still grey dashes, and no time; they join into its solid ring the moment
 * the push is live. Nothing turns or runs. The pill's own outline has no dashes (2026-12-08, hen).
 */
internal val LocalMyPushConnecting = androidx.compose.runtime.compositionLocalOf { false }

/**
 * While I hold Push, whether the other end plays it yet (ChatLive.heardMe; 2026-11-30, hen: "show only my avatar with
 * grey dashed circle until the other end hear me"): WAITING keeps my face's ring in grey dashes, PLAYING joins them.
 * Null (no held push, hands-free, or a surface without it): my face's ring as always.
 */
internal val LocalMyHeard = androidx.compose.runtime.compositionLocalOf<com.chencohen.ptt.talk.live.HeardFace?> { null }

/**
 * While I hold Push, whether someone can't hear it and it shows (ChatLive.unheardBy; 2026-12-01, hen: "i want to be
 * able to know if she is not hearing me"): my face gets a small crossed speaker at its bottom right. False elsewhere.
 */
internal val LocalMyUnheard = androidx.compose.runtime.compositionLocalOf { false }

/**
 * In a group, who can't hear my push while I hold it (ChatLive.unheardBy; 2026-12-01, hen: no chip with words, each
 * member's own small face): drawn in a centred row below my face, and below the faces of a joined pill. Empty elsewhere.
 */
internal val LocalMyUnheardFaces = androidx.compose.runtime.compositionLocalOf<List<String>> { emptyList() }

/** The row of the members who can't hear me ([LocalMyUnheardFaces]): small faces, grey dashed rings, the crossed speaker at their bottom right. */
@Composable
private fun UnheardRow() {
    val users = LocalMyUnheardFaces.current
    // Kept as they go, so the row fades out rather than snapping.
    val last = remember { arrayOf(users) }
    if (users.isNotEmpty()) last[0] = users
    androidx.compose.animation.AnimatedVisibility(
        users.isNotEmpty(),
        enter = androidx.compose.animation.fadeIn(tween(220)) + androidx.compose.animation.expandVertically(tween(220)),
        exit = androidx.compose.animation.fadeOut(tween(220)) + androidx.compose.animation.shrinkVertically(tween(220)),
    ) {
        Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            last[0].take(UNHEARD_FACES).forEach { UnheardFace(it) }
            if (last[0].size > UNHEARD_FACES) Text("+${last[0].size - UNHEARD_FACES}", color = LibraryColors.Muted, style = LibraryType.Small)
        }
    }
}

private const val UNHEARD_FACES = 4

@Composable
private fun UnheardFace(user: String) {
    val face = com.chencohen.ptt.ui.face.faceOf(user)
    val dash = LibraryColors.Muted
    Box(
        Modifier.size(26.dp).drawBehind {
            val r = size.minDimension / 2 - 1.dp.toPx()
            val period = (2 * Math.PI * r / 10).toFloat()
            drawCircle(
                dash, radius = r,
                style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(period * 0.55f, period * 0.45f))),
            )
        },
        contentAlignment = Alignment.Center,
    ) {
        if (face != null) {
            androidx.compose.foundation.Image(face, user, contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.size(20.dp))
        } else {
            Box(Modifier.size(20.dp).background(LibraryColors.Mine, CircleShape), contentAlignment = Alignment.Center) {
                Text(com.chencohen.ptt.messaging.FaceLetter.of(user).orEmpty(), color = LibraryColors.OnMine, style = LibraryType.Small)
            }
        }
        Box(
            Modifier.align(Alignment.BottomEnd).size(11.dp).background(LibraryColors.Background, CircleShape).padding(1.dp).background(LibraryColors.Muted, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.material3.Icon(com.chencohen.ptt.ui.style.LibraryIcons.SpeakerOff, null, tint = Color.White, modifier = Modifier.size(7.dp))
        }
    }
}

/**
 * How far my face's ring has joined: 0 (grey dashes) while my push connects or the other end doesn't play it yet
 * (LocalMyHeard WAITING), 1 (my live colour) once it does, the dashes growing until they meet in one 300 ms move.
 */
@Composable
private fun myFaceJoined(): Float {
    val waiting = LocalMyPushConnecting.current || LocalMyHeard.current == com.chencohen.ptt.talk.live.HeardFace.WAITING
    return androidx.compose.animation.core.animateFloatAsState(if (waiting) 0f else 1f, tween(300), label = "my face joins").value
}

/**
 * A frame's 1 dp outline in [color], its corners [corner] round. [joined] below 1 draws it in dashes, 6 dp of every
 * 11 at 0, that lengthen until they meet at 1 (the same dashes as a message still being sent): a morph, not a fade.
 */
internal fun Modifier.joiningBorder(color: Color, corner: Dp, joined: Float): Modifier = drawWithContent {
    drawContent()
    val w = 1.dp.toPx()
    val period = 11.dp.toPx()
    val on = 6.dp.toPx() + (period - 6.dp.toPx()) * joined.coerceIn(0f, 1f)
    val r = (corner.toPx().coerceAtMost(size.minDimension / 2) - w / 2).coerceAtLeast(0f)
    drawRoundRect(
        color,
        topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2),
        size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(r),
        style = androidx.compose.ui.graphics.drawscope.Stroke(
            width = w,
            pathEffect = if (joined < 1f) androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(on, period - on)) else null,
        ),
    )
}

@Composable
private fun VoicePill(side: VoiceSide) {
    val ring = bubbleRings()(side.mine, side.user)
    val shape = RoundedCornerShape(PILL_CORNER)
    Box(Modifier.shadow(6.dp, shape).clip(shape).background(pillGrey())) { VoicePillRow(side, ring) }
}

/**
 * Each face's ring in its person's chat bubble colour (2026-11-29, hen: "the circle around the avatar in the pill
 * should be the same colour as in chat", "only the circle color"): mine my bubbles' colour in this chat, theirs their
 * bubbles' (a group member's own hue), in this theme's shade (ChatColors, TheirHue). Their bubbles by default are the
 * page's raised colour, which wouldn't show on the pill: their outline's teal then (TheirLine). Only the ring: the face
 * and its letter circle stay as they are. PillRings is the same for the floating window.
 */
@Composable
internal fun bubbleRings(): (mine: Boolean, user: String?) -> Color {
    val mine = LibraryColors.Mine
    val theirs = if (LibraryColors.Theirs == LibraryColors.Raised) LibraryColors.TheirLine else LibraryColors.Theirs
    val hues = LocalMemberHues.current
    val bright = com.chencohen.ptt.ui.style.LocalChatBright.current
    val light = LibraryColors.Background.luminance() > 0.5f
    return remember(mine, theirs, hues, bright, light, com.chencohen.ptt.ui.style.ChatShade.light, com.chencohen.ptt.ui.style.ChatShade.dark) {
        { m, user -> if (m) mine else user?.let { hues[it] }?.let { com.chencohen.ptt.ui.style.chatHue(it, light, bright) } ?: theirs }
    }
}

/**
 * A voice pill's inside: the face in its glowing ring; no name and no time (2026-11-29, hen: "remove the text and time
 * from pills"). The face's description says who. Hands-free, the ring fills into a disc of its colour under the face
 * (2026-11-29, hen picked "B": no handset; "the face have transparent background, it should be on top the color").
 */
@Composable
private fun VoicePillRow(
    side: VoiceSide, ring: Color,
    /**
     * In the live row (LiveStage): how far hands-free shows by now, 0 to 1 (LiveRect.mark), carried by the row's own
     * move: the timer fades in as the pill grows down for it. Null: a pill on its own, as it is.
     */
    filled: Float? = null,
) {
    val connecting = side.mine && LocalMyPushConnecting.current
    val handsFree = side.handsFree && !connecting
    val fill = filled ?: if (handsFree) 1f else 0f
    // Hands-free (2026-11-29, hen picked "A"): the face as always, thin ring and all, and its timer just below it, in
    // the pill: from that person's own hands-free start (HandsFreeClock.single). Holding Push: the face only.
    // The pill's size says only where it is going (the timer's room while hands-free); the timer itself is drawn as
    // far as the move has it (its alpha), its room left out of the size, so hands-free ending fades it out while the
    // frame shrinks over it in the same move, never an empty bottom (2026-11-29).
    val room = with(androidx.compose.ui.platform.LocalDensity.current) { (PILL_TIMER.fontSize * PILL_TIMER_LINE).toDp() }
    Column(
        Modifier.testTag(if (side.mine) "live-pill-mine" else "live-pill-theirs-${side.user}")
            .padding(start = PILL_PAD, top = PILL_PAD, end = PILL_PAD, bottom = if (handsFree && HANDS_FREE_TIMER) JOINED_CLOCK_BOTTOM else PILL_PAD),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TalkingFace(side, ring, if (HANDS_FREE_FILL) fill else 0f)
        if (HANDS_FREE_TIMER && (handsFree || fill > 0f)) {
            Text(
                com.chencohen.ptt.ui.talk.ticking(com.chencohen.ptt.talk.HandsFreeClock.single(side.handsFreeSince, side.since)),
                color = LibraryColors.OnBackground, maxLines = 1, style = PILL_TIMER,
                modifier = Modifier.notCounted().offset(y = PILL_TIMER_UP).graphicsLayer { alpha = fill },
            )
        }
        if (HANDS_FREE_TIMER && handsFree) androidx.compose.foundation.layout.Spacer(Modifier.height(room))
        if (side.mine) UnheardRow()
    }
}

/** Drawn where it is, at its own size, but counted as no height in what holds it (VoicePillRow's timer). */
private fun Modifier.notCounted(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
    layout(placeable.width, 0) { placeable.place(0, 0) }
}

/** A timer line's height for its type size (the room it takes under the face). */
private const val PILL_TIMER_LINE = 1.2f

/**
 * The pill's own grey (2026-11-29, hen picked "A": "no colour of its own", a neutral bar grey): #24272B on the dark
 * page, #ECEAEF on the light one. The floating window's are the same.
 */
@Composable
internal fun pillGrey(): Color = if (LibraryColors.Background.luminance() > 0.5f) Color(0xFFECEAEF) else Color(0xFF24272B)

/** A voice pill's coloured outline (before 2026-11-29, hen's "A": none). */
private const val PILL_OUTLINE = false

/** The hands-free timer under a face (hen's "A"), and its type: 11.5 sp, semibold, digits all one width. */
internal const val HANDS_FREE_TIMER = true
private val PILL_TIMER = androidx.compose.ui.text.TextStyle(
    fontSize = androidx.compose.ui.unit.TextUnit(11.5f, androidx.compose.ui.unit.TextUnitType.Sp),
    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontFeatureSettings = "tnum",
)

/** The timer sits just below the face's ring: up into the face box's room under the ring. */
private val PILL_TIMER_UP = (-4).dp

/** A voice pill's corners and the room around its face. */
private val PILL_CORNER = 32.dp
private val PILL_PAD = 2.dp

/**
 * Hands-free shows as the face's ring filled into a disc of its colour (2026-11-29, hen picked "B", no handset); false
 * keeps the thin ring while hands-free too.
 */
internal const val HANDS_FREE_FILL = false

/** How many faces a joined pill shows; the rest are "+N". */
private const val JOINED_FACES = 4

/**
 * Two or more people live hands-free on voice, mine among them, in one pill (2026-11-29, hen: "one pill with both
 * avatars"; "avatars must not overlap"): each face side by side in its filled disc, theirs first, and under them one
 * clock, the call's time (hen: "add timer centered below the avatars, time starting from the last hands free, this is
 * the call time"): from the moment the pill joined, the latest of their hands-free starts ([VoiceSide.handsFreeSince]).
 */
@Composable
internal fun JoinedPillRow(sides: List<VoiceSide>, ring: (VoiceSide) -> Color) {
    if (sides.isEmpty()) return
    Column(Modifier.testTag("live-pill-joined").padding(start = PILL_PAD, top = PILL_PAD, end = PILL_PAD, bottom = JOINED_CLOCK_BOTTOM), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Rings 6 dp apart: the face's box is wider than its ring, so its edge comes in.
            Row(horizontalArrangement = Arrangement.spacedBy(JOINED_FACE_GAP), verticalAlignment = Alignment.CenterVertically) {
                sides.take(JOINED_FACES).forEach { TalkingFace(it, ring(it), if (HANDS_FREE_FILL) 1f else 0f) }
            }
            if (sides.size > JOINED_FACES) {
                Text("+${sides.size - JOINED_FACES}", color = LibraryColors.Muted, style = LibraryType.Small, modifier = Modifier.padding(horizontal = 6.dp))
            }
        }
        Text(
            com.chencohen.ptt.ui.talk.ticking(joinedSince(sides)), color = LibraryColors.OnBackground, maxLines = 1, style = PILL_TIMER,
            modifier = Modifier.offset(y = PILL_TIMER_UP),
        )
        // Mine is one of its faces (mine = ""): the members who can't hear me, below all of them.
        if (sides.any { it.mine }) UnheardRow()
    }
}

/**
 * A joined pill's timer: from the FIRST of its faces' hands-free starts, when the call began (2026-11-29, hen's "A";
 * it was the later one), each its push's start if none is known (HandsFreeClock.joined).
 */
internal fun joinedSince(sides: List<VoiceSide>): Long = com.chencohen.ptt.talk.HandsFreeClock.joined(sides.map { it.handsFreeSince to it.since })

/** The joined pill's faces' overlap (their boxes are wider than their rings), and the room under its clock. */
private val JOINED_FACE_GAP = (-10).dp
private val JOINED_CLOCK_BOTTOM = 2.dp

/**
 * A face in a voice pill: a ring around it that glows with the voice (brightness, glow, thickness; 60 ms up, 200 down),
 * [fill] of the way filled into a disc of the ring's colour under the face (hands-free).
 */
@Composable
private fun TalkingFace(side: VoiceSide, color: Color, fill: Float = 0f, quiet: Float = 0f) {
    val face = com.chencohen.ptt.ui.face.faceOf(if (side.mine) "" else side.user)
    val voice by voiceLevel(side.mine)
    // Mine while my push connects or the other end doesn't play it yet (LocalMyHeard), theirs while they can't hear me
    // (2026-11-30, hen: the same ring, dashed grey): twelve still grey dashes and no glow; they join into the ring in its
    // colour when it is live and heard, or they hear again.
    val joined = ringJoined(side.mine, !side.mine && LocalFaceRings.current(side.user) == com.chencohen.ptt.talk.live.FaceRing.CANT_HEAR)
    val dashInk = LibraryColors.Muted
    Box(
        Modifier.size(FACE_BOX).drawBehind {
            val r = RING_RADIUS.toPx()
            // [quiet]: the call ended (the call-ended pill): no more glow, the ring dimmed.
            val level = voice * joined * (1f - quiet)
            val thick = (2f + 2.5f * level).dp.toPx()
            val glow = 7.dp.toPx() * level
            var g = glow
            while (g > 0.5.dp.toPx()) {
                drawCircle(color.copy(alpha = 0.35f * level * (1 - g / (glow + 0.01f))), radius = r + thick / 2 + g, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
                g -= 1.5.dp.toPx()
            }
            // Hands-free: the whole circle in the colour, the face drawn on it.
            if (fill > 0f) drawCircle(color.copy(alpha = fill.coerceIn(0f, 1f)), radius = r + thick / 2)
            val period = (2 * Math.PI * r / 12).toFloat()
            val on = period * (0.53f + 0.47f * joined)
            drawCircle(
                androidx.compose.ui.graphics.lerp(dashInk, color, joined).copy(alpha = (0.55f + 0.45f * level + 0.35f * (1f - joined)) * (1f - (1f - ENDED_RING) * quiet)),
                radius = r,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = thick,
                    pathEffect = if (joined < 1f) androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(on, period - on)) else null,
                ),
            )
        },
        contentAlignment = Alignment.Center,
    ) {
        if (face != null) {
            androidx.compose.foundation.Image(face, side.name, contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.size(FACE_PHOTO).graphicsLayer { faceScale(fill).let { scaleX = it; scaleY = it } })
        } else {
            Box(Modifier.size(FACE_LETTER).graphicsLayer { faceScale(fill).let { scaleX = it; scaleY = it } }.background(LibraryColors.Mine, CircleShape), contentAlignment = Alignment.Center) {
                Text(com.chencohen.ptt.messaging.FaceLetter.of(side.name).orEmpty(), color = LibraryColors.OnMine, style = LibraryType.Small)
            }
        }        // Their shared battery at 10% or less (2026-11-30, hen: "only on low battery, not faded"): a small battery at
        // the face's bottom right; the pill stays as it is.
        if (!side.mine) {
            com.chencohen.ptt.ui.talk.BatteryBadge(
                com.chencohen.ptt.ui.talk.LocalLowBattery.current(side.user), 11.dp,
                Modifier.align(androidx.compose.ui.AbsoluteAlignment.BottomRight).offset(x = (-4).dp, y = (-6).dp),
            )
        }
        // Someone can't hear my push (LocalMyUnheard): a small crossed speaker at the face's bottom right, in and out
        // with a scale and a fade (the same move as the hear badges).
        androidx.compose.animation.AnimatedVisibility(
            side.mine && LocalMyUnheard.current,
            Modifier.align(Alignment.BottomEnd).padding(end = 5.dp, bottom = 5.dp),
            enter = androidx.compose.animation.scaleIn(tween(220)) + androidx.compose.animation.fadeIn(tween(220)),
            exit = androidx.compose.animation.scaleOut(tween(220)) + androidx.compose.animation.fadeOut(tween(220)),
        ) {
            Box(Modifier.size(16.dp).background(LibraryColors.Background, CircleShape).padding(1.5.dp).background(LibraryColors.Muted, CircleShape), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(com.chencohen.ptt.ui.style.LibraryIcons.SpeakerOff, null, tint = Color.White, modifier = Modifier.size(10.dp))
            }
        }
    }
}

/** The call-ended pill's ring: this much of an idle ring's strength. */
internal const val ENDED_RING = 0.55f

/** The crossed microphone's filled circle in the call-ended pill, and the microphone in it, dp. */
internal const val ENDED_BADGE_DP = 16
internal const val ENDED_MIC_DP = 11

/**
 * The call-ended pill's inside (2026-12-01, hen, "B": no words; CallEnded): they ended the call while I was live. My
 * face stays, its ring dimmed, and where the clock was below it a crossed-out microphone in a filled circle of my
 * bubble colour. From the joined pill ([from]) the other faces slide out their side and fade while mine glides to the
 * middle, in the 300 ms and curve of the row narrowing round it: one move. A tap sends it away at once. Offsets are
 * absolute, counted from the language's order, so nothing is mirrored twice. The floating window's EndedPill is this.
 */
@Composable
private fun EndedPillRow(side: VoiceSide, from: EndedFrom?, ring: (VoiceSide) -> Color) {
    val end = side.ended ?: return
    val t = remember(end.at) { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(end.at) { t.animateTo(1f, rowMove()) }
    val started = from?.takeIf { it.at == end.at }
    val others = started?.others.orEmpty().take(JOINED_FACES - 1)
    // Where each face was in the joined pill, from its middle: theirs from the language's start side, mine last.
    val toEnd = if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) -1f else 1f
    fun was(i: Int): Dp = (FACE_BOX + JOINED_FACE_GAP) * ((i - others.size / 2f) * toEnd)
    val room = with(androidx.compose.ui.platform.LocalDensity.current) { (PILL_TIMER.fontSize * PILL_TIMER_LINE).toDp() }
    val mine = ring(side)
    Column(
        Modifier.testTag("live-pill-call-ended")
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = end.tap)
            .padding(start = PILL_PAD, top = PILL_PAD, end = PILL_PAD, bottom = JOINED_CLOCK_BOTTOM),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center) {
            others.forEachIndexed { i, him ->
                // Out the side it was on, as far again, fading.
                Box(Modifier.absoluteOffset(x = was(i) * (1f + t.value)).graphicsLayer { alpha = 1f - t.value }) { TalkingFace(him, ring(him)) }
            }
            Box(Modifier.absoluteOffset(x = was(others.size) * (1f - t.value))) { TalkingFace(side, mine, quiet = t.value) }
        }
        // The clock's slot: the clock fades out as the crossed microphone fades in.
        Box(Modifier.notCounted().offset(y = PILL_TIMER_UP), contentAlignment = Alignment.TopCenter) {
            val clock = started?.clock ?: 0L
            if (clock > 0L && t.value < 1f) {
                Text(com.chencohen.ptt.ui.talk.ticking(clock), color = LibraryColors.OnBackground, maxLines = 1, style = PILL_TIMER, modifier = Modifier.graphicsLayer { alpha = 1f - t.value })
            }
            Box(Modifier.graphicsLayer { alpha = t.value }.size(ENDED_BADGE_DP.dp).background(mine, CircleShape), contentAlignment = Alignment.Center) {
                androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ic_bubble_mic_off), null, Modifier.size(ENDED_MIC_DP.dp))
            }
        }
        androidx.compose.foundation.layout.Spacer(Modifier.height(room))
    }
}

/** A voice pill's face: its box, the ring's radius, the photo and the letter circle (the floating window's are the same). */
private val FACE_BOX = 52.dp
private val RING_RADIUS = 18.dp
/**
 * The face as large as its circle lets it (2026-11-29, hen: "the face should be bigger"): held, the inside of the thin
 * ring (its 18 dp radius less half its 2 dp line: 34 dp); hands-free, the filled disc (19 dp) less 1 dp: 36 dp, the
 * colour showing only through the picture's clear parts. Drawn at [FACE_PHOTO] and scaled with the fill ([faceScale]),
 * in the same move. It was 32 dp (the letter circle 30). The floating window's are the same (FACE_PHOTO_DP).
 */
private val FACE_PHOTO = 36.dp
private val FACE_LETTER = 36.dp

/** The face's scale for a disc [fill] of the way filled: 34 dp held, 36 dp hands-free. */
internal fun faceScale(fill: Float): Float = (FACE_HELD_DP + (FACE_FILLED_DP - FACE_HELD_DP) * fill.coerceIn(0f, 1f)) / FACE_FILLED_DP
internal const val FACE_HELD_DP = 34f
internal const val FACE_FILLED_DP = 36f

/** Theirs as it plays, or mine from the microphone, smoothed as on the Talk button. */
@Composable
internal fun voiceLevel(mine: Boolean): androidx.compose.runtime.State<Float> {
    val level = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    LaunchedEffect(mine) {
        var last = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { now ->
                val dt = if (last == 0L) 16f else (now - last) / 1_000_000f
                last = now
                val target = if (mine) com.chencohen.ptt.talk.TalkAudio.micLevel else com.chencohen.ptt.talk.TalkAudio.playLevel
                level.floatValue = com.chencohen.ptt.talk.VoiceLevel.smooth(level.floatValue, target, dt)
            }
        }
    }
    return level
}


/**
 * The live row's own length and curve (LiveMotion: 300 ms, slow at both ends), for what comes and goes with a move of
 * the row: the chips under it came in 200 ms and went in 150 beside the row's 300 (2026-11-29, hen: "fix animations";
 * what moves together is one move, one length, one curve).
 */
private fun <T> rowMove() = tween<T>(300, easing = androidx.compose.animation.core.FastOutSlowInEasing)

/**
 * A push-to-talk burst the chat doesn't keep (2026-11-24, hen: its "Keep voice / videos in chat" off): one muted,
 * centred line once it ends, "Sharon sent live video · 0:07"; nothing to play. A run of them is a [TalkSession].
 */
@Composable
internal fun TalkTrace(message: TextMessage, author: String, at: String? = null) {
    val clip = message.clip ?: return
    val length = clip.durationMs.takeIf { it > 0 }?.let { clipLength(it) }
    val words = when {
        message.outgoing && clip.video -> stringResource(R.string.talk_trace_my_video)
        message.outgoing -> stringResource(R.string.talk_trace_my_voice)
        clip.video -> com.chencohen.ptt.genderedString(R.string.talk_trace_video, author, author)
        else -> com.chencohen.ptt.genderedString(R.string.talk_trace_voice, author, author)
    }
    // One column: the line, and for mine what became of it at each listener (2026-11-25, hen), centred under it.
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            listOfNotNull(words, length, at).joinToString(" · "),
            color = LibraryColors.Muted, style = LibraryType.Tiny, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        if (message.outgoing && clip.heardBy.isNotEmpty()) {
            com.chencohen.ptt.ui.talk.HeardLabels(clip, com.chencohen.ptt.messaging.Group.idOf(message.user) != null, { it }, onInverse = false)
        }
    }
}

/**
 * Push-to-talk back and forth with nothing else between (2026-11-24, hen): one quiet line, "Push-to-talk · Sharon ×5,
 * you ×4 · 21:40–21:45"; a tap lists each one under it, a tap again folds them.
 */
@Composable
internal fun TalkSession(run: List<TextMessage>, nameOf: (TextMessage) -> String, open: Boolean, toggle: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val time = remember { android.text.format.DateFormat.getTimeFormat(context) }
    val me = stringResource(R.string.talk_panel_you)
    // Each side by count, in the order they first spoke.
    val sides = LinkedHashMap<String, Int>()
    run.forEach { m -> val who = if (m.outgoing) me else nameOf(m); sides[who] = (sides[who] ?: 0) + 1 }
    val from = time.format(java.util.Date(run.first().at))
    val to = time.format(java.util.Date(run.last().at))
    val words = talkSessionLine(stringResource(R.string.talk_session), sides.entries.map { it.key to it.value }, from, to)
    Column(Modifier.fillMaxWidth()) {
        Text(
            words, color = LibraryColors.Muted, style = LibraryType.Tiny, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = toggle).padding(vertical = 6.dp),
        )
        AnimatedVisibility(open, enter = fadeIn(tween(200)) + expandVertically(tween(200)), exit = fadeOut(tween(150)) + shrinkVertically(tween(150))) {
            Column { run.forEach { m -> TalkTrace(m, nameOf(m), at = time.format(java.util.Date(m.at))) } }
        }
    }
}

/**
 * A run of pushes' one line: "[label] · Sharon ×5, you ×4 · 21:40–21:45". Each name and count, and the time range,
 * keep their own direction inside a Hebrew line (2026-11-30, hen: "אתה ×54 · 22:12–21:49" read backwards; a range
 * is always start–end, left to right): the range in a left-to-right isolate (U+2066 … U+2069), each side in a
 * first-strong isolate (U+2068 … U+2069).
 */
internal fun talkSessionLine(label: String, sides: List<Pair<String, Int>>, from: String, to: String): String {
    val who = sides.joinToString(", ") { (name, n) -> FSI + (if (n > 1) "$name ×$n" else name) + PDI }
    val range = LRI + (if (from == to) from else "$from–$to") + PDI
    return listOf(label, who, range).joinToString(" · ")
}

private const val FSI = "\u2068"
private const val LRI = "\u2066"
private const val PDI = "\u2069"

/**
 * Locked, hands-free: Push's place shows my live microphone (2026-12-09, hen chose "Teal microphone that stops": "the
 * stop red button, it is alarming with no reason"): calm teal (Accent, the colour of "live") with a white microphone, a
 * soft ring breathing with my voice. A tap stops my sending (I leave the call, it goes on without me); Mute's slides
 * for the camera are [touch]'s as before. Only Hang up is red.
 */
@Composable
internal fun StopSending(size: Dp, stop: () -> Unit, touch: Modifier) {
    val label = stringResource(R.string.talk_stop_sending)
    val voice by voiceLevel(true)
    val breath by androidx.compose.animation.core.animateFloatAsState(voice.coerceIn(0f, 1f), tween(180), label = "my voice")
    Box(contentAlignment = Alignment.Center) {
        // The soft ring that breathes with my voice.
        Box(
            Modifier.size(size).graphicsLayer { val k = 1.06f + 0.18f * breath; scaleX = k; scaleY = k; alpha = 0.25f + 0.35f * breath }
                .background(LibraryColors.Accent, CircleShape),
        )
        Box(
            Modifier.size(size).shadow(10.dp, CircleShape).background(LibraryColors.Accent, CircleShape)
                .testTag("chat-stop-sending")
                .then(touch)
                // The finger's tap and slides are [touch]'s (the shared MuteGesture); this is TalkBack's click.
                .semantics {
                    contentDescription = label
                    role = Role.Button
                    onClick(label) { stop(); true }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(LibraryIcons.Mic, null, tint = Color.White, modifier = Modifier.size(size * 0.42f))
        }
    }
}

/** Text in the layout's own direction (not its first letter's): Hebrew lines stay right to left with a Latin name. */
@Composable
private fun layoutTextDirection(): androidx.compose.ui.text.style.TextDirection =
    if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) androidx.compose.ui.text.style.TextDirection.Rtl
    else androidx.compose.ui.text.style.TextDirection.Ltr


/** "You", or "You · Urgent" while my push is urgent (2026-11-25, hen). */
@Composable
internal fun youLabel(urgent: Boolean): String =
    if (urgent) stringResource(R.string.talk_panel_you) + " · " + stringResource(R.string.talk_urgent) else stringResource(R.string.talk_panel_you)
