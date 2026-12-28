package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.Clip
import com.chencohen.ptt.messaging.ClipContent
import com.chencohen.ptt.messaging.ClipKind
import com.chencohen.ptt.messaging.Content
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.MessageStatus
import com.chencohen.ptt.messaging.MessagingStore
import com.chencohen.ptt.messaging.TalkDismissContent
import com.chencohen.ptt.messaging.TalkHungUpContent
import com.chencohen.ptt.messaging.TalkHeardContent
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.relay.ClipSegment
import com.chencohen.ptt.relay.ClipSegmentFrame
import com.chencohen.ptt.relay.BufferedTalk
import com.chencohen.ptt.relay.BufferedTalkFrame
import com.chencohen.ptt.relay.TalkKept
import com.chencohen.ptt.relay.TalkKeptFrame
import com.chencohen.ptt.relay.FrameKind
import com.chencohen.ptt.relay.PushKind
import com.chencohen.ptt.relay.SendStatus
import com.chencohen.ptt.relay.TalkAck
import com.chencohen.ptt.relay.TalkAckFrame
import com.chencohen.ptt.relay.TalkEnd
import com.chencohen.ptt.relay.TalkEndFrame
import com.chencohen.ptt.relay.TalkEndReason
import com.chencohen.ptt.relay.TalkEvent
import com.chencohen.ptt.relay.TalkStart
import com.chencohen.ptt.relay.TalkStartFrame
import com.chencohen.ptt.relay.TalkState
import com.chencohen.ptt.relay.TalkStateFrame
import com.chencohen.ptt.settings.EnrolledDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.io.encoding.Base64
import kotlin.random.Random
import com.chencohen.ptt.talk.live.LiveRun
import com.chencohen.ptt.talk.live.micShownLive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.chencohen.ptt.talk.live.MyRun
import com.chencohen.ptt.talk.live.PushEngine
import com.chencohen.ptt.talk.live.PushEvent
import com.chencohen.ptt.talk.live.PushRuns
import com.chencohen.ptt.util.locked

/** Where this phone's own talking stands. */
enum class TalkPhase {
    /**
     * Pressed, not live yet: the chat's room is being joined, or the server is asked for the floor. Shown as
     * connecting, without words (2026-11-27, hen); what is said meanwhile isn't sent.
     */
    REQUESTING,

    /** The floor is this phone's and its voice is going out live. */
    TALKING,

    /** Someone else holds the floor ([OwnTalk.busyWith]); nothing was sent. */
    BUSY,

    /** The server refused it ([OwnTalk.refusal]), or the microphone couldn't open. */
    REFUSED,

    /** Not connected: recording, sent as a voice message once let go. */
    OFFLINE,

    /** Recording a voice message (the composer's microphone): no floor. */
    VOICE,

}

/** This phone talking, or recording a voice message, in [chat]. */
/** My push's words in [chat] between letting go of Push and their text ([TalkUiState.wordsLanding]). */
data class WordsLanding(val chat: String, val clip: String, val text: String, val landed: Boolean = false)

data class OwnTalk(
    val chat: String,
    val clip: String,
    val phase: TalkPhase,
    val startedAt: Long,
    val busyWith: String? = null,
    /** One of `SendStatus`, or [MIC] when the microphone didn't open. */
    val refusal: Int = 0,
    /** An urgent push (2026-11-25, hen: the red bell). */
    val urgent: Boolean = false,
    /** It sends my camera too (the camera opened for it). */
    val video: Boolean = false,
    /**
     * It goes out as text too (2026-12-10, hen: B, my words fill my writing box while I hold Push): what my phone heard
     * so far ("" nothing yet); null: voice only.
     */
    val words: String? = null,
) {
    /**
     * Pressed before the chat's room could take it: the room is being joined, and nothing is recorded or sent yet
     * (Talk.connect). Shown as connecting, without words; never as live.
     */
    val connecting: Boolean get() = phase == TalkPhase.REQUESTING && clip.isEmpty()

    companion object {
        const val MIC = -1

        /** The chat's room couldn't be reached for the press, or was lost under it: nothing more of it goes out. */
        const val ROOM = -2
    }
}

/** Someone holds the floor of a conversation now. */
data class Talker(
    val user: String, val device: Int, val clip: String, val since: Long,
    /** Their push goes on hands-free (their hands-free beats come; TalkBeat): their pill shows it, and joins mine. */
    val handsFree: Boolean = false,
    /**
     * When they went hands-free (this phone's clock; 0 while not), kept across their 55 s renewals: the joined pill's
     * clock counts from the later of theirs and mine (2026-11-29, hen: "this is the call time").
     */
    val handsFreeSince: Long = 0L,
    /** Their push is urgent (its floor said so): it comes through a mute (dismiss) of their chat. */
    val urgent: Boolean = false,
    /**
     * Their push before this one was video and this one carries it on (a renewal): video until its own clip says
     * otherwise, so their picture's place stays while its first frames are on the way.
     */
    val videoCarried: Boolean = false,
    /** Their push is a whisper (its clip start's level, 2026-12-16, hen; 0 not): their pill says "Hen · whisper". */
    val whisper: Int = 0,
)

/** A clip playing now. */
data class NowPlaying(
    val chat: String,
    val clip: String,
    val from: String,
    /** A burst still being said, played with catch-up. */
    val live: Boolean,
    val playedMs: Long = 0,
    /** How far behind the newest audio the playback is (the debug readout's catch-up time). */
    val behindMs: Long = 0,
    /** Push-to-video: its pictures show where the burst is shown. */
    val video: Boolean = false,
)

/** What the talk screens render. */
data class TalkUiState(
    /**
     * Everyone talking in each conversation now, by chat, in the order they started (2026-11-25, hen: the server gives
     * every talker a floor of their own, in groups too, so several members may push at once and all are shown). The
     * screens read it through the live view (talk.live.LiveView); its newest-only twin went (refactor step 1).
     */
    val talking: Map<String, List<Talker>> = emptyMap(),
    val own: OwnTalk? = null,
    /**
     * Chats where my push goes on hands-free now (paused for a push elsewhere too), by chat: since when (this phone's
     * clock), kept across its renewals and a pause (PushRuns, refactor step 2).
     */
    val myHandsFreeSince: Map<String, Long> = emptyMap(),
    /**
     * My push's runs, by chat (refactor step 2, PushRuns): the one with the microphone and the hands-free ones paused
     * for it. Every screen reads my push from here (ChatLive.mine), none keeps it.
     */
    val runs: Map<String, com.chencohen.ptt.talk.live.MyRun> = emptyMap(),
    /**
     * Each chat's call time (2026-11-30, hen: "it should respect the first timer that started, that's the call time. It
     * should be the same in the chat, on the floating window and on the call screen"): when the first hands-free in it
     * began, mine or theirs, kept through renewals, joining and splitting while anyone there stays hands-free, and gone
     * only when nobody is, after a renewal's grace, or at once on my Stop or a Hang up ([CallStarts]). Every timer reads it.
     */
    val callSince: Map<String, Long> = emptyMap(),
    /**
     * Calls ended (2026-11-30, End call): by chat, who hung up ("" this user) and when. The screens drop their hands-free
     * lock for that chat when it changes, and show who hung up.
     */
    val hungUp: Map<String, HungUp> = emptyMap(),
    /**
     * Who said they really stopped their push (TalkBeat's "I stopped", never sent for a renewal), by chat: user to when
     * (this phone's clock). The call lets them go at once, as the UI lab does, instead of holding them through what
     * could have been a renewal's gap (CallHold; 2026-12-09, hen: "not exactly animation logic as the ui-lab").
     */
    val stoppedAt: Map<String, Map<String, Long>> = emptyMap(),
    val playing: NowPlaying? = null,
    /**
     * Pushes from other chats playing at the same time as [playing], mixed (2026-11-29, hen: "two chats talking to me
     * at once", option 2: hear them all), one each: a chat's next push waits its turn ([queued]), another chat's plays
     * at once. Only [playing] shows pictures (the one decoder). Empty while one or none plays.
     */
    val alsoPlaying: List<NowPlaying> = emptyList(),
    /** Clips waiting to play after [playing], oldest first. */
    val queued: List<String> = emptyList(),
    /** Both kept pushing at once (3 times within a minute) in this chat: a video call may suit them better. */
    val suggestCall: String? = null,
    /**
     * This phone's pushes: what each listener said became of it (2026-11-25, hen: "who can hear you"), by clip, then
     * user (HeardStatus). The chips under my pill show it while I push.
     */
    val heard: Map<String, Map<String, Int>> = emptyMap(),
    /**
     * Chats whose pushes this user dismissed (2026-11-29, hen: "dismiss the incoming voice just like muting incoming
     * phone calls"), by chat: until when (this phone's clock, ms). Plain pushes from them are saved until then.
     */
    val dismissed: Map<String, Long> = emptyMap(),
    /**
     * Who dismissed this user's pushes, by chat, then user: until when (this phone's clock, ms). The talker sees it
     * ("Dismissed you · 4:12") and can still push urgent.
     */
    val dismissedBy: Map<String, Map<String, Long>> = emptyMap(),
    /** Pushes not played here because their chat was dismissed: not shown as someone talking (no notification, no window). */
    val dismissedClips: Set<String> = emptySet(),
    /** I film with the phone's own speaker: pushes are silent ([FilmHush]), but for the chats in [filmHeard]. */
    val filmQuiet: Boolean = false,
    val filmHeard: Set<String> = emptySet(),
    /**
     * Pushes whose words go as a text (mine with Send my pushes as text, or a talker's that said so, ClipContent.words),
     * by clip, not drawn in their chat while they go (2026-12-12, hen: "when pushing voice i see a bubble being visible,
     * it shouldn't"): my words fill my writing box and theirs show as their live draft, and the text lands as if just
     * sent. Back as a push when its words don't go after all (hands-free, cancelled, nothing heard, none came).
     */
    val wordsHidden: Set<String> = emptySet(),
    /**
     * My push's words after I let go of Push, while they are written out once more, whole, before they go as a text
     * ([Talk.commitWords]): still in my writing box until then; [WordsLanding.landed], the text is being sent now (the
     * box flies into it, as Send does).
     */
    val wordsLanding: WordsLanding? = null,
    /**
     * A chat's talk room turned into a call (both live became one), or null (refactor step 6: Messaging kept it beside
     * the talk state; read as ChatLive.call).
     */
    val roomCall: com.chencohen.ptt.talk.live.RoomCall? = null,
) {
    /** [chat] is muted here now ([dismissed], until its [MuteLength] is up). */
    fun muted(chat: String, now: Long): Boolean = (dismissed[chat] ?: 0L) > now

    /**
     * [talker] in [chat] shows here as someone talking to me (the notification, the floating window, the volume keys'
     * dismiss): not a push saved for a mute, and none at all of a muted chat's but an urgent one, which comes through
     * (2026-11-29, hen: "I've silenced Sharon": every new push of hers showed as playing for a moment and armed the
     * volume keys again, before it was known to be saved).
     */
    fun showsTalking(chat: String, talker: Talker, now: Long): Boolean =
        talker.clip !in dismissedClips && (!muted(chat, now) || talker.urgent)
}

/**
 * Two (or more) chats talking to me at once (2026-11-29, hen, option 2: hear them all at the same time): a push plays
 * beside what plays now when nothing of its own chat plays (each chat one at a time, its next waiting its turn).
 */
object BesidePlaying {
    fun plays(chat: String, state: TalkUiState): Boolean =
        state.playing != null && state.playing.chat != chat && state.alsoPlaying.none { it.chat == chat }
}

/**
 * The hands-free timer under a voice pill's face (2026-11-29, hen picked "A": a timer below the face while that person
 * is hands-free): a single pill counts from its own hands-free start ([Talker.handsFreeSince],
 * [TalkUiState.myHandsFreeSince]); a joined pill (both hands-free) from the FIRST of the starts, when the call began.
 * A start not known (0) is the push's own start ([fallback]).
 */
object HandsFreeClock {
    fun single(handsFreeSince: Long, fallback: Long): Long = handsFreeSince.takeIf { it > 0L } ?: fallback

    /** [starts]: each face's (hands-free start, its push's start). */
    fun joined(starts: List<Pair<Long, Long>>): Long = starts.minOfOrNull { (h, f) -> single(h, f) } ?: 0L
}

/**
 * One call time per chat (2026-11-30, hen: "the timer is weird. It should respect the first timer that started, that's
 * the call time"): the moment the first hands-free in the chat began, mine or theirs. A renewal (a new push every 55 s,
 * its own start time) or someone else going hands-free later never moves it; it ends only once nobody in the chat is
 * hands-free, [graceMs] after (a renewal's moment between two pushes isn't an end), and at once on Stop (my hands-free
 * ending with theirs not on) or Hang up (2026-12-01: the floating bar showed for 5 s after leaving).
 */
class CallStarts(private val graceMs: Long = GRACE_MS) {
    private val since = HashMap<String, Long>()
    private val quietSince = HashMap<String, Long>()

    /** A call that just ended in a chat: its start and when it ended, kept [RESUME_MS] for a restart to pick up. */
    private val ended = HashMap<String, Pair<Long, Long>>()

    /** Where a call's hang-ups count from: its start, or the moment it was picked up again (an old hang-up is history). */
    private val hungFrom = HashMap<String, Long>()

    /** The chats where my hands-free was on at the last [update]: its going off is a Stop. */
    private var mineWas = emptySet<String>()

    /** When theirs was last hands-free in each chat. */
    private val theirsAt = HashMap<String, Long>()

    /** A chat has gone quiet and waits out its grace: [update] again after it. */
    val waiting: Boolean get() = quietSince.isNotEmpty()

    /**
     * [theirs] and [mine]: each chat where they, or I, are hands-free now, with the earliest hands-free start known
     * there. [hungUp]: the calls ended (Hang up, by either side). A chat with nobody hands-free ends after its grace,
     * but at once (2026-12-01, hen: "when ending call and exit the app, the floating window appears, it shouldn't") when
     * it was hung up since its call began, or when my hands-free ended in this update (Stop) and theirs wasn't on within
     * the grace: a renewal's gap is theirs or mine between two pushes, never a Stop.
     */
    fun update(theirs: Map<String, Long>, mine: Map<String, Long>, hungUp: Map<String, HungUp>, now: Long): Map<String, Long> {
        val handsFree = HashMap<String, Long>(theirs)
        mine.forEach { (chat, start) -> handsFree[chat] = minOf(handsFree[chat] ?: start, start) }
        theirs.keys.forEach { theirsAt[it] = now }
        for ((chat, start) in handsFree) {
            quietSince.remove(chat)
            val was = since[chat]
            if (was == null) {
                // 2026-12-01, hen: "when I end the call and start again within 5 seconds the timer should resume as if the
                // call never ended". Each phone keeps its own end and picks the old start up, the two agree as the start is
                // the first hands-free (theirs is read from their beats), so no extra message is needed.
                val back = ended.remove(chat)?.takeIf { now - it.second <= RESUME_MS }
                since[chat] = if (back != null) minOf(back.first, start) else start
                hungFrom[chat] = if (back != null) now else start
            } else since[chat] = minOf(was, start)
        }
        ended.entries.removeAll { now - it.value.second > RESUME_MS }
        for (chat in since.keys.toList()) {
            if (chat in handsFree) continue
            val hung = hungUp[chat]?.let { it.at >= (hungFrom[chat] ?: since[chat] ?: 0L) } == true
            val stopped = chat in mineWas && theirsAt[chat]?.let { now - it >= graceMs } != false
            if (hung || stopped) {
                end(chat, now)
                continue
            }
            val quiet = quietSince.getOrPut(chat) { now }
            if (now - quiet >= graceMs) end(chat, quiet)
        }
        mineWas = mine.keys.toSet()
        return since.toMap()
    }

    private fun end(chat: String, at: Long) {
        since.remove(chat)?.let { ended[chat] = it to at }
        quietSince.remove(chat)
        hungFrom.remove(chat)
    }

    companion object {
        /** A call that restarts within this long of ending goes on with its old call time. */
        const val RESUME_MS = 5_000L

        /** A chat with nobody hands-free for this long has ended its call: the one run gap (a renewal's is about a second). */
        const val GRACE_MS = LiveRun.GAP_MS

        /** Who of them is hands-free in each chat now, and the earliest of their hands-free starts. */
        fun theirsIn(state: TalkUiState): Map<String, Long> {
            val out = HashMap<String, Long>()
            state.talking.forEach { (chat, list) ->
                list.filter { it.handsFree }.forEach { t ->
                    val start = t.handsFreeSince.takeIf { it > 0 } ?: t.since
                    out[chat] = minOf(out[chat] ?: start, start)
                }
            }
            return out
        }

        /** Where I am hands-free now, and since when. */
        fun mineIn(state: TalkUiState): Map<String, Long> = state.myHandsFreeSince
    }
}

/**
 * A call ended in a chat: by [by] ("" this user), [at] this phone's clock. [wasLive]: someone else ended it while my
 * push there, held or hands-free, was showing live (the call-ended pill's rule, CallEnded).
 */
data class HungUp(val by: String, val at: Long, val wasLive: Boolean = false) {
    companion object {
        /** A call end older than this when first seen is history, not news (the floating bar's first look). */
        const val STALE_MS = 5_000L

        /**
         * The floating bar follows [latest], its chat's last call end, given [seen], the last one it saw (null: none
         * yet): only a new one, and not one already over [STALE_MS] old at its first look ([now]), so a bar that comes
         * up after an old End call doesn't drop a run of mine begun since (refactor step 7: the bar's own rule before).
         */
        fun follows(seen: HungUp?, latest: HungUp?, now: Long): Boolean =
            latest != null && latest != seen && !(seen == null && now - latest.at > STALE_MS)
    }
}

/** [user] (or anyone, null) has dismissed this user's pushes in [chat] at [now]. */
fun TalkUiState.dismissedIn(chat: String, now: Long, user: String? = null): Boolean =
    dismissedBy[chat].orEmpty().any { (u, until) -> until > now && (user == null || u == user) }


/** [talker] started in [chat]: one more of its talkers (the same burst again replaces itself). */
internal fun TalkUiState.withTalker(chat: String, talker: Talker): TalkUiState {
    val all = talking[chat].orEmpty().filter { it.clip != talker.clip } + talker
    return copy(talking = talking + (chat to all))
}

/** Burst [clip]'s floor ended (or went stale): gone from its chat's talkers. */
internal fun TalkUiState.withoutTalker(clip: String): TalkUiState {
    if (talking.values.none { list -> list.any { it.clip == clip } }) return this
    return copy(talking = talking.mapValues { (_, list) -> list.filter { it.clip != clip } }.filterValues { it.isNotEmpty() })
}

/** The newest of [chat]'s talkers now: the latest to start, the later to come of two that started together. */
internal fun TalkUiState.newestIn(chat: String): Talker? = talking[chat]?.sortedBy { it.since }?.lastOrNull()

/** The platform's part in playing talk when the app isn't on screen (Android: Telecom, notifications). */
interface TalkHost {
    /**
     * A burst in [chat] from [from] should be heard while the app isn't on screen: true when the phone may play it now
     * (Stay connected, or a talk session started); false shows [talkNotify] instead.
     */
    suspend fun prepareToPlay(chat: String, from: String): Boolean

    /**
     * A push this phone didn't let the user hear (Notify only, muted, the phone couldn't play it, or it came too late to
     * play): "Missed push from <name>" ([video]: a video push), opening the chat; it goes when the chat is read. A push
     * that was heard (played, or live in the room) never comes here (2026-11-25, hen: "show notification only if i
     * missed the stream").
     */
    fun talkNotify(chat: String, from: String, clip: String, video: Boolean, status: Int)

    /** Nothing plays now; a talk session may end (20 s after, the plan says, so a reply can follow). */
    fun idle()


    /**
     * My push needs the microphone (and [camera]) while the app isn't on screen ([on]), or no more (refactor step 2,
     * decision 10): asked at the lock while still on screen, and when a press comes from outside the app (the floating
     * bar, a widget). Android: Talk is ready's foreground service types.
     */
    fun keepMic(on: Boolean, camera: Boolean) {}

    /** A line for the platform's log (Android: logcat, tag PushRuns): what my push's runs did and why. */
    fun log(line: String) {}
}

/** What Talk needs to know of the user's choices (PttSettings). */
interface TalkPrefs {
    val catchUp: CatchUpMode

    /** The user chose Notify only for [chat] in When I'm away. */
    fun notifyOnly(chat: String): Boolean

    /** Settings › Talk › Talk volume, on (TalkLoudness). */
    val unmute: Boolean get() = false

    /** Settings › Talk › Talk volume's level, a share of the most (TalkLoudness). */
    val talkVolume: Double get() = TalkLoudness.DEFAULT_SHARE

    /** The volume keys set a new Talk volume while a push was heard. */
    fun saveTalkVolume(share: Double) {}

    /**
     * Settings › Talk › Urgent pushes at full volume's level, a share of the most (on at full by default; 2026-12-13,
     * hen; TalkLoudness.urgent); null: off.
     */
    val urgentVolume: Double? get() = TalkLoudness.DEFAULT_URGENT_SHARE

    /** Settings › Talk › Lower other audio while someone talks (TalkDuck). */
    val lowerOthers: Boolean get() = true

    /** [chat]'s page › Let urgent pushes through Do Not Disturb (off by default; 2026-11-25, hen). */
    fun urgentThroughDnd(chat: String): Boolean = false

    /** The dismissals kept (chat to until, ms), so a phone woken from sleep still holds them. */
    fun dismissals(): Map<String, Long> = emptyMap()

    /** Keeps the dismissals (chat to until, ms). */
    fun saveDismissals(all: Map<String, Long>) {}
}

/**
 * Push-to-talk's clip path (docs/design.md, "Phase 5a"; the server's docs/messaging.md, "Talk" and "Blobs"). The
 * talker's phone records from the press, asks for the floor with TalkStart, and once granted sends the clip's key in an
 * encrypted "clip start" message and its 200 ms segments as ClipSegment frames (what it recorded before the grant
 * first). A listener plays segments as they come, from the server's forwarding or from GET /blob, which a woken or
 * late phone reads from the start, catching up to live. Not connected, the press records a voice message instead,
 * which waits in the outbox. Runs on Messaging's scope (one thing at a time).
 */
/** A kept burst opened (Save as file): its Opus packets in order (20 ms each), its video frames, and when it was sent. */
class ClipContents(val audio: List<ByteArray>, val frames: List<TalkVideo.Frame>, val at: Long)

internal class Talk(
    private val scope: CoroutineScope,
    private val store: MessagingStore,
    private val clips: ClipFiles,
    private val blobs: BlobApi,
    private val sendFrame: suspend (FrameKind) -> Boolean,
    private val connected: () -> Boolean,
    /** Sends [Content] to a conversation: pairwise to a user, or to a group by its chat. */
    private val sendContent: suspend (chat: String, content: Content, pushKind: Int) -> Unit,
    private val me: () -> EnrolledDevice?,
    private val now: () -> Long,
    private val random: Random,
    private val prefs: TalkPrefs,
    /** Now on the server's clock (ServerClock): when a voice message was sent, as every phone shows it. */
    private val serverNow: () -> Long = now,
    private val publish: () -> Unit,
    /** The app is on screen (or Stay connected keeps it running): bursts play without asking the host. */
    private val awake: () -> Boolean,
) {
    var capture: TalkCapture? = null

    /** A capture for the next bursts instead of the phone's (Android Auto's car microphone); null: the usual. */
    var captureOverride: TalkCapture? = null

    /** The microphone is someone else's now (a phone call, another app recording): a press is refused, not taken. */
    var micBusy: () -> Boolean = { false }

    /**
     * [chat]'s Send quietly or Send urgent now (Tone; 2026-12-01, hen: the options button): an urgent one makes every push
     * there urgent, a quiet one marks it [ClipContent.quiet]. [toneUsed] after a push went with it ("just the next one").
     */
    var pushTone: (chat: String) -> Int = { 0 }
    var toneUsed: (chat: String) -> Unit = {}

    /**
     * [chat]'s Whisper level now (2026-12-16, hen; Whisper.levelNow): 0 unless Whisper is on there. My pushes and voice
     * messages there carry it ([ClipContent.whisper]); it is used up as the tone is ("next message").
     */
    var whisperLevel: (chat: String) -> Int = { 0 }

    /**
     * This phone turns a whisper down (its player and its room's transport do Playback.soften and TalkTransport.soften;
     * Android). Not (the iPhone until its Swift side does): a whisper plays and is told as an ordinary push, as an older
     * app's, so the talker is never told "as a whisper" where it wasn't.
     */
    var playsWhispers: Boolean = false

    /**
     * [user] is next to this phone now (Together.kt, 2026-12-10, hen: "when i near Sharon and i push voice there is echo
     * from her phone"): their pushes in [chat] aren't played here, live or as a clip; kept, written out, to play later.
     * Only in a group: a one-to-one chat plays as always (TogetherRules.appliesIn, 2026-12-12).
     */
    var togetherWith: (chat: String, user: String) -> Boolean = { _, _ -> false }

    /** My push's echo came back from a phone next to me (EchoCatch): [users], the listeners who could have played it. */
    var onEcho: (chat: String, users: List<String>) -> Unit = { _, _ -> }

    /** The echo catch of the push going on now, if any. */
    private var echo: EchoCatch? = null

    /** The last push's echo catch, its chat and when it ended: short pushes in a row add up to one catch. */
    private var lastEcho: Triple<String, EchoCatch, Long>? = null

    /** Listens for my push's echo while it goes on (not a voice message: nobody plays that live). */
    private fun startEchoCatch(out: Outgoing) {
        // Together only holds in a group: a one-to-one push isn't listened to for its echo (2026-12-12, hen).
        if (!TogetherRules.appliesIn(out.chat)) return
        val kept = lastEcho?.takeIf { (chat, c, at) -> chat == out.chat && !c.caught && now() - at < ECHO_KEEP_MS }?.second
        val catch = kept ?: EchoCatch()
        echo = catch
        MicTap.sink = { pcm, count ->
            catch.frame(pcm, count)?.let { lag -> scope.launch { echoHeard(out, lag) } }
        }
    }

    private fun stopEchoCatch() {
        val catch = echo ?: return
        echo = null
        MicTap.sink = null
        lastEcho = outgoing?.chat?.let { Triple(it, catch, now()) }
        why("my push: ${catch.summary()}")
    }

    /** My push [out]'s echo came back [lagMs] after it: who could it be (playing it live now, not together already). */
    private fun echoHeard(out: Outgoing, lagMs: Int) {
        val self = me()?.user ?: return
        val hearing = _state.value.heard[out.id].orEmpty().filterValues { it == HeardStatus.HEARING }.keys
        val present = live?.state?.value?.takeIf { it.room == out.chat }?.present.orEmpty()
        val users = (hearing + present).filter { it != self && !togetherWith(out.chat, it) }.distinct()
        why("my push ${out.id.takeLast(6)}: echo ${lagMs} ms after it, could be $users")
        if (users.isNotEmpty()) onEcho(out.chat, users)
    }

    /** [chat] is open here, in front (or answered in its window): a quiet push still plays live in it. */
    var chatOnScreen: (chat: String) -> Boolean = { false }

    /** Whether my held pushes in [chat] go out as text too (TalkSettings.pushWordsTo; 2026-12-10, hen). */
    var pushWords: (chat: String) -> Boolean = { false }

    /** Sends my push's words so far to [chat] as a live draft marked as voice (Messaging.sendVoiceDraft). */
    var sendVoiceDraft: suspend (chat: String, text: String, voiceMs: Long) -> Unit = { _, _, _ -> }

    /** Sends my push [clip]'s words to [chat] as a text with its voice (Messaging.sendVoiceText). */
    var sendVoiceText: suspend (chat: String, words: String, clip: String, durationMs: Long) -> Unit = { _, _, _, _ -> }

    /**
     * This phone saves its battery, and nobody connected it in [chat] all the same (Messaging.savesOwn; 2026-12-22, hen):
     * a push there doesn't bring it into the room; it is kept as a saved push, unless urgent or the chat is open here.
     */
    var savesOwn: (chat: String) -> Boolean = { false }
    /** A push from [chat] going on now is saved for this phone's battery, or its clip start isn't here yet to say. */
    fun savingFrom(chat: String): Boolean = bursts.values.any {
        it.chat == chat && !it.ended && now() - it.createdAt < STALE_TALKER_MS &&
            (savesFor(it) || it.told == HeardStatus.SAVED_LOW_BATTERY || it.told == HeardStatus.SAVED_QUIET)
    }

    var player: TalkPlayer? = null
    var host: TalkHost? = null

    /** Whether Talk may sound from the background, and whether Android muted it (Messaging's; null: always may). */
    var soundRights: SoundRights? = null

    /** [path]'s sound plays now and Android hasn't muted it (HeardRules.audible). */
    private fun audible(path: SoundPath): Boolean =
        // While I film the app is on screen, and a player turned down to nothing ([hush]) reads as muted: not asked then.
        hush.filming || HeardRules.audible(path, awake(), soundRights?.granted() ?: true, soundRights?.mutedNow() == true)

    /** My pushes written out and sent as text; theirs kept to show on the pushes I missed (2026-11-30, hen). */
    internal val texts = PushTexts(scope, store, { id -> clipContents(id)?.audio }, publish)

    /** The media volume, for the Talk volume (TalkLoudness); null: left alone. */
    var volume: TalkVolume? = null
    private val loudness = TalkLoudness({ volume }, { prefs.unmute }, { prefs.talkVolume }, { prefs.saveTalkVolume(it) }, { prefs.urgentVolume }, { onlyWhispersHeard() })

    /** Everything heard now (played, or live in the room) is a whisper: the Talk volume raises nothing for it (Whisper). */
    private fun onlyWhispersHeard(): Boolean {
        val heard = bursts.values.filter { it.playing || (it.heardLive && !it.ended) }
        return heard.isNotEmpty() && heard.all { it.whisper > 0 }
    }

    /**
     * [burst]'s whisper (2026-12-16, hen; Whisper), as its clip start says, applied here: its playback and its talker's
     * live voice in the room turned down to its level of this phone's full loudness, or back to as before (0). A Talk
     * volume raised for it before the clip start came is put back first, so the gain reads the volume as it was. The
     * room's turn-down stays on the talker until a clip start of theirs says otherwise, so their next whisper isn't
     * loud for its first moments.
     */
    private fun applyWhisper(burst: Incoming) {
        if (burst.whisper > 0 && onlyWhispersHeard()) loudness.soften()
        val gain = if (burst.whisper > 0) com.chencohen.ptt.messaging.Whisper.gain(burst.whisper, runCatching { volume?.playingShare() }.getOrNull()) else null
        burst.playback?.soften(if (burst.hushed) 0.0 else gain)
        if (burst.device != 0 && live?.inRoom(burst.chat) == true) live?.soften(burst.chat, "${burst.from}.${burst.device}", gain)
    }


    private val hush = FilmHush()

    /** I film now ([on]), or stopped: what comes meanwhile is silent, unless I tap it or wear earphones ([FilmHush]). */
    fun filming(on: Boolean) {
        if (on == hush.filming) return
        hush.film(on)
        followHush()
    }

    /** The sound goes to earphones now, or to the phone's own speaker again. */
    fun earphones(on: Boolean) {
        if (on == hush.earphones) return
        hush.earphones = on
        followHush()
    }

    /** I film live for [chat], and its pushes play on this phone's speaker too; null: none do ([FilmHush.aloud]). */
    fun filmAloud(chat: String?) {
        if (chat == hush.aloud) return
        hush.aloud = chat
        followHush()
    }

    /** [chat]'s pushes sound while I film ([on]), or are silent again: a tap on them. */
    fun hearWhileFilming(chat: String, on: Boolean) {
        hush.hear(chat, on)
        followHush()
    }

    private fun showHush() {
        val chats = hush.chats
        live?.hush(hush.on, chats)
        _state.update { it.copy(filmQuiet = hush.on, filmHeard = chats) }
    }

    /** What plays now sounds, or goes silent, as [hush] says. */
    private fun followHush() {
        showHush()
        for (burst in bursts.values.filter { it.playing || (it.heardLive && !it.ended) }) {
            val silent = hush.silent(burst.chat)
            if (silent == burst.hushed) continue
            val unheard = burst.unseenSound
            burst.hushed = silent
            host?.log("${burst.id}: ${if (silent) "silent, a film is being made" else "heard"}")
            applyWhisper(burst)
            val dim = if (burst.playing) "play:${burst.id}" else "live:${burst.id}"
            if (silent) {
                dimmer.quiet(dim)
                continue
            }
            // Heard from here on: no longer one to keep for later.
            if (unheard) burst.keepWhole = false
            burst.aloud = true
            dimmer.heard(dim)
            loudIfUrgent(burst)
            tell(burst, heardStatus(burst))
        }
    }

    /** [burst] is about to be heard here: silent while I film, or aloud. True when silent. */
    private fun beginHush(burst: Incoming): Boolean {
        hush.begins(burst.chat, now())
        showHush()
        burst.hushed = hush.silent(burst.chat)
        if (!burst.hushed) burst.aloud = true
        return burst.hushed
    }

    /** [burst] ended and its sound was never on: kept to play later, with a silent notice. */
    private fun missedSound(burst: Incoming) {
        if (burst.unseenSound) host?.talkNotify(burst.chat, burst.from, burst.id, burst.video, HeardStatus.SAVED_SILENT)
    }

    /** [burst] is heard here now: an urgent one raises the volume talk plays on (TalkLoudness.urgent). */
    private fun loudIfUrgent(burst: Incoming) {
        if (burst.urgent && (burst.playing || burst.heardLive)) loudness.urgent()
    }

    /** Whether this phone can hear talk now (2026-11-25, hen): pushes that come while it can't are saved. */
    var hearNow: () -> Hear = { Hear.OK }

    /** Do Not Disturb, opened for an urgent push the user lets through; null: it can't be. */
    var dndGate: DndGate? = null

    /** Other apps' sound, dimmed while someone is heard (TalkDuck); null: left alone. */
    var duck: AudioDuck? = null
    private val dimmer = TalkDuck(scope, { duck?.takeIf { prefs.lowerOthers } }, { loudness.begin() }, {
        loudness.end()
        // Do Not Disturb opened for an urgent push comes back as it was.
        if (dndOpened) {
            dndOpened = false
            runCatching { dndGate?.close() }
        }
    })
    private var dndOpened = false

    /** Other apps are dimmed for a push heard live now (TalkDuck). */
    val ducking: Boolean get() = dimmer.holding

    /** The live path (phase 5b); null without it. */
    var live: LiveTalk? = null

    /** Push-to-video: the camera, whether a press sends it (the Talk screen's Video), and where bursts' video shows. */
    var videoCapture: TalkVideoCapture? = null
    var sendVideo: (chat: String) -> Boolean = { false }

    /** Whether [chat] keeps its video pushes as messages here (Keep videos in chat). */
    var keepsVideo: (chat: String) -> Boolean = { false }

    /** The chat whose Talk screen keeps the camera warm (push-to-video); null: none. */
    var videoChat: String? = null
    var videoOut: TalkVideoOut? = null

    private val _state = MutableStateFlow(TalkUiState())

    /** Each chat's call time, kept up as the state changes ([TalkUiState.callSince]). */
    private val callStarts = CallStarts()
    private var callGrace: Job? = null
    private var callGraceAt = Long.MIN_VALUE

    private fun recomputeCalls() {
        val s = _state.value
        val at = now()
        val calls = callStarts.update(CallStarts.theirsIn(s), CallStarts.mineIn(s), s.hungUp, at)
        if (calls != s.callSince) {
            while (true) {
                val prev = _state.value
                if (_state.compareAndSet(prev, prev.copy(callSince = calls))) break
            }
        }
        // One gone quiet: looked at again once its grace is over (once for each moment of the clock: a clock standing
        // still never loops).
        if (callStarts.waiting && callGrace?.isActive != true && at > callGraceAt) {
            callGraceAt = at
            callGrace = scope.launch {
                delay(CallStarts.GRACE_MS + 100)
                recomputeCalls()
            }
        }
    }

    /**
     * Every change of the talk state ([_state]) keeps the call times up ([recomputeCalls]): this class's own `update`,
     * found before kotlinx's, so no change is missed and nothing has to watch the state for ever.
     */
    private inline fun MutableStateFlow<TalkUiState>.update(function: (TalkUiState) -> TalkUiState) {
        while (true) {
            val prev = value
            if (compareAndSet(prev, function(prev))) break
        }
        recomputeCalls()
        // My push's run follows what became of its press (PushRuns).
        runs.sync()
    }
    val state: StateFlow<TalkUiState> = _state.asStateFlow()

    /** When the screens last stopped showing my voice going out (the app's start: never shown yet). */
    @kotlin.concurrent.Volatile private var micShownUntil = now()

    init {
        scope.launch {
            _state.map { it.micShownLive }.distinctUntilChanged().collect { if (!it) micShownUntil = now() }
        }
    }

    /** 0 while the screens show my voice going out ([micShownLive]), else how long ago they last did (AudioLeak). */
    fun msSinceMicShownLive(): Long = if (_state.value.micShownLive) 0L else now() - micShownUntil

    /** A call carries the media now (a call, or the talk room turned into one): no push may touch it. */
    var inCall: () -> Boolean = { false }

    /** The app is on screen (Messaging.foreground). */
    var foreground: () -> Boolean = { true }

    /**
     * My push's runs (refactor step 2): every screen and service sends a PushEvent here; held, hands-free, renewals,
     * the tap and video per press are decided there, on this thread.
     */
    val runs: PushRuns = PushRuns(scope, object : PushEngine {
        override val own: OwnTalk? get() = _state.value.own
        override val pressing: Boolean get() = outgoing != null || connecting != null
        override fun press(chat: String, video: Boolean?, urgent: Boolean) = this@Talk.press(chat, video, urgent)
        override fun release(send: Boolean, renewing: Boolean) = this@Talk.release(send, renewing)
        override fun stoppedRenewing(chat: String, clip: String) {
            scope.launch { live?.stopped(chat, clip) }
        }
        override fun markUrgent() {
            this@Talk.markUrgent()
        }
        override fun upgradeVideo(): Boolean = this@Talk.upgradeVideo()
        override fun endCall(chat: String) = this@Talk.endCall(chat)
        override fun cantBegin(chat: String) = this@Talk.cantBegin(chat)
        override fun inCall(): Boolean = this@Talk.inCall()
        override fun inBackground(): Boolean = !foreground()
        override fun keepMic(on: Boolean, camera: Boolean) {
            runCatching { host?.keepMic(on, camera) }
        }
        override fun log(line: String) {
            runCatching { host?.log(line) }
        }
        override fun publish(runs: Map<String, MyRun>, handsFree: Map<String, Long>) {
            _state.update { if (it.runs == runs && it.myHandsFreeSince == handsFree) it else it.copy(runs = runs, myHandsFreeSince = handsFree) }
            outgoing?.let { o -> if (runs[o.chat]?.handsFree == true) markHandsFree(o) }
            // My push moved, paused or resumed: the rooms follow (RoomPlan: my push's chat Main, a paused one Listening).
            live?.replan()
        }
    }, now)

    /** A push event from a screen or a service (PushRuns). */
    fun send(event: PushEvent) = runs.send(event)

    /** The Talk button came up (PushUp), or, with no push of mine going on, the composer's voice message ended. */
    fun letGo(send: Boolean) {
        if (runs.activeChat != null) runs.send(PushEvent.PushUp(send)) else release(send)
    }

    /** The talk room's call ([call]: on, its media changed, or null: over), on Messaging's thread (Messaging.startRoomCall). */
    internal fun setRoomCall(call: com.chencohen.ptt.talk.live.RoomCall?) {
        _state.update { if (it.roomCall == call) it else it.copy(roomCall = call) }
    }

    /** A call starts (Calls, or the talk room turned into one): my push and its runs end, nothing renews into it. */
    fun callStarted() {
        runs.callStarted()
        release(send = true)
    }

    // --- Talking --------------------------------------------------------------------------------------------------

    private sealed interface Captured {
        class Packet(val bytes: ByteArray, val audio: Boolean = true) : Captured
        /** A voice push turned video ([upgradeVideo]): from here every packet is tagged, and what came before is too. */
        data object VideoOn : Captured
        data object End : Captured
    }

    /**
     * A press waiting for its chat's room (LiveKit only; 2026-11-27, hen: "livekit only, show connection indication"):
     * nothing is recorded or sent until the room has its microphone, and the press begins there if still held.
     */
    private class Connecting(val chat: String, val video: Boolean?, var urgent: Boolean)

    private var connecting: Connecting? = null

    private inner class Outgoing(val chat: String, val voiceOnly: Boolean, val roomMode: Boolean) {
        val id = newClipId()
        val key = random.nextBytes(ClipCrypto.KEY_BYTES)
        var startedAt = now()
        val packets = Channel<Captured>(Channel.UNLIMITED)
        var phase = if (voiceOnly) TalkPhase.VOICE else TalkPhase.REQUESTING
        var granted = false
        var decided = voiceOnly
        val unsent = ArrayDeque<ClipSegment>()
        /** Times the start was asked again after a Busy with my own floor. */
        var ownRetries = 0
        /** One sender at a time: the segments go out in order (2026-11-23: a race sent one ahead of those waiting). */
        val sending = kotlinx.coroutines.sync.Mutex()
        val records = mutableListOf<ByteArray>()
        var pending = mutableListOf<ByteArray>()
        var index = 0
        var frames = 0
        var finished = false
        var cancelled = false
        /** The button came up (or Stop): nothing of it may go live in the room after this. */
        var released = false
        /** Its start was sent to the server (the floor asked for): its answer is waited for even after a release. */
        var asked = false
        /**
         * [roomMode]: whether this press went live in the chat's room (LiveTalk.talking's answer). The floor is asked
         * for only once it did; one that didn't ends there, with nothing sent or kept (2026-11-27, hen: LiveKit only).
         */
        val room = kotlinx.coroutines.CompletableDeferred<Boolean>()
        /** Still this phone's live press: the room's microphone may come on for it. */
        fun liveNow() = outgoing === this && !released
        var consumer: Job? = null
        var mic: TalkCapture? = null
        /** The camera goes too (push-to-video): every packet is tagged (TalkVideo). */
        var video = false
        /** The clip's audio packets are tagged ([TalkVideo.audio]); [consume]'s own, so it changes in order with them. */
        var tagged = false
        var videoNumber = 0
        /** The video's bytes so far: past [VIDEO_BUDGET] the burst goes on with the voice only. */
        var videoBytes = 0L
        var pendingBytes = 0
        var pendingAudio = 0
        /** A quiet push (Send quietly): its listeners keep it unless the chat is open there. */
        var quiet = false
        /** The chat's Tone when it began, for a voice message (never Whisper: that is [whisper]). */
        var tone = 0
        /** Sent as a whisper (2026-12-16, hen): the level, percent of their full loudness; 0 not. Never with [urgent]. */
        var whisper = 0
        /** An urgent push (the red bell). */
        var urgent = false
        /** Hands-free at some point (locked, or a hands-free run's renewal): not written out ([PushTexts]). */
        var handsFree = false
        /**
         * Its words go out as I say them and land as a text on release (2026-12-10, hen: "when I push voice i will send
         * the text"; Send my pushes as text): a voice push, held, with a speech model here.
         */
        var words = false
        /** Its voice so far, the Opus packets, for its words ([words] only). */
        val said = ArrayList<ByteArray>()
        val saidLock = com.chencohen.ptt.util.SyncLock()
        /** What my phone heard so far ([words] only). */
        var heard: Spoken? = null
        var wordsJob: Job? = null
        /** How much of its voice ([said], ms) was last written out; what was last sent as its draft. */
        var heardMs = 0L
        var draftSent = ""
    }

    private var outgoing: Outgoing? = null

    /**
     * [out] went hands-free (locked): it isn't written out here, and once its floor is given its listeners are told
     * with its clip start again ([ClipContent.handsFree]), so they don't write it out either.
     */
    private fun markHandsFree(out: Outgoing) {
        if (out.handsFree) return
        out.handsFree = true
        // Hands-free stays voice only (nobody holds Push or watches the box): its words so far go.
        if (out.words) stopWords(out)
        if (!out.granted || out.voiceOnly) return
        scope.launch {
            runCatching {
                sendContent(out.chat, Content(clip = ClipContent(out.id, out.key, ClipContent.BURST, out.startedAt, video = out.video, urgent = out.urgent, quiet = out.quiet && !out.urgent, handsFree = true, words = false, whisper = out.whisper)), PushKind.NONE)
            }
        }
    }

    /** The Talk button went down in [chat] (a user, or a group's chat). */
    /** [video]: this press's own choice (the floating window's slide up), over the chat's setting. */
    fun press(chat: String, video: Boolean? = null, urgent: Boolean = false) = begin(chat, voiceOnly = false, video = video, urgent = urgent)

    /**
     * The press became urgent while held (2026-11-25, hen: released on the red bell, or kept there): the floor and
     * the clip say so from here. True when a press is going on.
     */
    fun markUrgent(): Boolean {
        connecting?.let { c ->
            c.urgent = true
            _state.update { s -> s.copy(own = s.own?.takeIf { it.chat == c.chat && it.clip.isEmpty() }?.copy(urgent = true) ?: s.own) }
            return true
        }
        val out = outgoing?.takeIf { !it.voiceOnly } ?: return false
        if (out.urgent) return true
        out.urgent = true
        // Urgent and Whisper never together: urgent wins, and its clip start again says no whisper.
        out.whisper = 0
        _state.update { s -> s.copy(own = s.own?.takeIf { it.clip == out.id }?.copy(urgent = true) ?: s.own) }
        store.message(out.id)?.let { m -> m.clip?.let { c -> store.putMessage(m.copy(clip = c.copy(urgent = true, whisper = 0))) } }
        // The listeners decided at its start: its clip start again, urgent, lets a saved one through after all.
        if (out.granted) scope.launch {
            runCatching { sendContent(out.chat, Content(clip = ClipContent(out.id, out.key, ClipContent.BURST, out.startedAt, video = out.video, urgent = true, handsFree = out.handsFree)), PushKind.NONE) }
        }
        return true
    }

    /**
     * My live voice push turns video inside the same burst (2026-12-01, hen: "smooth transition from chat voice pill
     * into chat video pill", the voice stopped for a second and the pill left and came back when the push was renewed
     * for it): the room's camera goes on beside the microphone, the burst keeps its clip and floor, and its listeners
     * are told again with the clip's start. False when it can't (no live room burst, already video, no camera): the
     * caller renews as before.
     */
    fun upgradeVideo(): Boolean {
        val out = outgoing?.takeIf { !it.voiceOnly && it.roomMode && !it.released && it.granted && !it.video } ?: return false
        if (live == null) return false
        // My own copy of the push gets the camera's pictures from here (2026-12-20, hen: the bubble of a hands-free
        // voice push turned video was black, its copy here only the voice, though marked video).
        out.packets.trySend(Captured.VideoOn)
        videoCapture?.let { camera ->
            val on = cameraInto(out, camera, out.frames.toLong() * TalkAudioFormat.FRAME_MS)
            runCatching { host?.log("push ${out.id.takeLast(6)} turned video: my copy's camera ${if (on) "on" else "not ready yet"}") }
            // The camera not ready yet (it opens for the room at this moment): tried again while the push lasts, so my
            // copy still gets its pictures (2026-12-20, hen: "it's not playing the video", a copy with no pictures).
            if (!on) scope.launch {
                repeat(CAMERA_RETRIES) { n ->
                    delay(CAMERA_RETRY_MS)
                    if (outgoing !== out || out.released) return@launch
                    if (cameraInto(out, camera, out.frames.toLong() * TalkAudioFormat.FRAME_MS)) {
                        runCatching { host?.log("push ${out.id.takeLast(6)}: my copy's camera on after ${n + 1} tries") }
                        return@launch
                    }
                }
                runCatching { host?.log("push ${out.id.takeLast(6)}: my copy's camera never came; its copy is voice only") }
            }
        }
        out.video = true
        _state.update { s -> s.copy(own = s.own?.takeIf { it.clip == out.id }?.copy(video = true) ?: s.own) }
        store.message(out.id)?.let { m -> m.clip?.let { c -> store.putMessage(m.copy(clip = c.copy(video = true))) } }
        scope.launch {
            live?.talking(out.chat, true, true) { out.liveNow() }
            runCatching { sendContent(out.chat, Content(clip = ClipContent(out.id, out.key, ClipContent.BURST, out.startedAt, video = true, urgent = out.urgent, quiet = out.quiet && !out.urgent, handsFree = out.handsFree, whisper = out.whisper)), PushKind.NONE) }
        }
        return true
    }

    /**
     * [camera]'s pictures go into [out]'s clip, with where the face is; false when the camera can't be had. [offsetMs]:
     * how far into the voice the camera starts, added to each picture's time so it keeps with the voice when played.
     */
    private fun cameraInto(out: Outgoing, camera: TalkVideoCapture, offsetMs: Long = 0): Boolean {
        val on = camera.start { taken ->
            val frame = if (offsetMs == 0L) taken else TalkVideo.Frame(taken.ptsMs + offsetMs, taken.key, taken.rotation, taken.data, taken.codec)
            out.videoBytes += frame.data.size
            if (out.videoBytes > VIDEO_BUDGET) {
                camera.stop()
                return@start
            }
            TalkVideo.pieces(out.videoNumber++ and 0xffff, frame).forEach { out.packets.trySend(Captured.Packet(it, audio = false)) }
        }
        // Where the face is, with the pictures (Follow face on the other phones; 2026-11-23, hen).
        if (on) camera.faces { face -> out.packets.trySend(Captured.Packet(TalkVideo.face(face), audio = false)) }
        return on
    }

    /**
     * [out] turned video after it began: its voice so far, kept here untagged, is tagged now (the records sealed so far
     * opened and sealed again; in the room only, so none of them went anywhere), and so is all that follows.
     */
    private fun tagFromStart(out: Outgoing) {
        if (out.tagged) return
        out.tagged = true
        out.pendingBytes += out.pending.size
        out.pending = out.pending.mapTo(mutableListOf()) { TalkVideo.audio(it) }
        val sealed = out.records.flatMap { ClipRecords.parse(it) }
        out.records.clear()
        for (segment in sealed) {
            val packets = ClipCrypto.open(out.key, out.id, segment.index, segment.last, segment.ciphertext) ?: continue
            out.records += ClipRecords.record(segment.index, segment.last, ClipCrypto.seal(out.key, out.id, segment.index, segment.last, packets.map { TalkVideo.audio(it) }))
        }
    }

    /** The composer's microphone went down: a voice message, without the floor. */
    fun startVoice(chat: String) = begin(chat, voiceOnly = true)

    private fun begin(chat: String, voiceOnly: Boolean, video: Boolean? = null, urgent: Boolean = false, waited: Boolean = false) {
        if (outgoing != null || connecting != null) {
            why("press in ${chat.takeLast(6)} ignored: ${outgoing?.let { "push ${it.id.takeLast(6)} isn't over (released ${it.released}, floor asked ${it.asked}, answered ${it.decided})" } ?: "a press is still connecting"}")
            return
        }
        // Never taken from a call or another app (2026-11-25, hen: "don't hijack it"): refused, so nothing looks live.
        if (micBusy()) return refuse(chat, OwnTalk.MIC)
        // In the conversation's room with its microphone track there (published, muted): this press can go live in
        // the room at once, by an unmute.
        val roomReady = !voiceOnly && live?.captureFor(chat) != null
        // Into the room only (2026-11-27, hen: "livekit only"; the clip upload beside it removed, decision 9): the
        // server's recorder keeps it for whoever is away, and nothing is uploaded. A press before the room is ready
        // waits for it, shown as connecting ([connect]). Only a server without live talk takes a push by its clip.
        val roomMode = !voiceOnly && live?.takesVoice == true
        if (roomMode && !roomReady) return if (waited) refuse(chat, OwnTalk.ROOM) else connect(chat, video, urgent)
        // In the conversation's room, the room's microphone feeds the clip too.
        val mic = captureOverride ?: (if (voiceOnly) null else live?.captureFor(chat)) ?: capture ?: return refuse(chat, OwnTalk.MIC)
        val out = Outgoing(chat, voiceOnly, roomMode)
        out.handsFree = runs.handsFreeIn(chat)
        val tone = pushTone(chat)
        out.urgent = (urgent || tone == com.chencohen.ptt.messaging.Tone.URGENT) && !voiceOnly
        out.quiet = tone == com.chencohen.ptt.messaging.Tone.QUIET && !out.urgent && !voiceOnly
        // Whisper (2026-12-16, hen): my voice softly on their phone, a push or a voice message; never urgent.
        out.whisper = if (tone == com.chencohen.ptt.messaging.Tone.WHISPER && !out.urgent) com.chencohen.ptt.messaging.Whisper.known(whisperLevel(chat)) else 0
        // A voice message carries it too (kept on the message, sent in its clip); Whisper is the clip's own, not a tone.
        out.tone = if (tone == com.chencohen.ptt.messaging.Tone.WHISPER) 0 else tone
        out.mic = mic
        // One to one, both talk at once: what they say now goes on playing while I talk (2026-11-25, hen). Anything
        // else playing (an older clip, a group's burst) stops.
        if (Group.idOf(chat) != null || _state.value.playing?.live != true) stopPlaying()
        // The camera first, so the voice's packets are tagged from the first one.
        val camera = videoCapture?.takeIf { !voiceOnly && (video ?: sendVideo(chat)) }
        if (camera != null) out.video = cameraInto(out, camera)
        out.tagged = out.video
        if (!mic.start { out.packets.trySend(Captured.Packet(it)) }) {
            if (out.video) camera?.stop()
            return refuse(chat, OwnTalk.MIC)
        }
        outgoing = out
        out.words = !voiceOnly && !out.video && !out.handsFree && pushWords(chat) && texts.speech != null
        if (out.words) hideWords(out.id, true)
        if (!voiceOnly) {
            startEchoCatch(out)
            live?.burst(chat, null)
            // The live path doesn't wait for the grant; a Busy stops it again.
            scope.launch {
                if (out.roomMode) {
                    // The unmute, at once; the floor is asked for when it took (below).
                    val inRoom = try {
                        live?.talking(chat, true, out.video) { out.liveNow() } == true
                    } catch (e: CancellationException) {
                        out.room.complete(false)
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                    out.room.complete(inRoom)
                }
            }
        }
        // My last burst may still be letting go of its floor (its last segments going up, its end not sent yet): a
        // hands-free renewal, or the floating window taking over from the chat. Each talker has one floor per chat, so
        // a start sent before that end came back Busy with my own floor and showed "Waiting for testbot…"
        // (2026-11-27, hen). The start waits for it (frames on /ws are taken in order), a few seconds at most.
        val before = lastConsumer
        if (!voiceOnly) {
            recentBursts.addLast(out.id)
            while (recentBursts.size > 8) recentBursts.removeFirst()
        }
        out.consumer = scope.launch { consume(out) }
        lastConsumer = out.consumer
        if (!voiceOnly) {
            if (connected()) {
                scope.launch {
                    if (before != null) withTimeoutOrNull(PREVIOUS_END_WAIT) { before.join() }
                    // Into the room only: the floor is asked for once the voice is live there, so the others are
                    // never told of a push that reaches nobody.
                    val inRoom = !out.roomMode || out.room.await()
                    if (outgoing !== out || out.released) {
                        // Let go before it was even asked for: nothing went out, nothing is kept.
                        out.decided = true
                        finish(out)
                        return@launch
                    }
                    if (!inRoom) {
                        // The room didn't take it (lost just now, its microphone couldn't be had): the press ends,
                        // shown as failed, with nothing sent or kept.
                        why("push ${out.id.takeLast(6)}: the room didn't take it (${live?.sendingState(chat)})")
                        lost(out, TalkPhase.REFUSED, refusal = OwnTalk.ROOM)
                        return@launch
                    }
                    out.asked = true
                    if (!sendFrame(TalkStartFrame(talkStart(chat, out.id, out.urgent)))) {
                        toVoice(out)
                        return@launch
                    }
                    // No answer in a few seconds: the connection is gone in all but name.
                    delay(GRANT_WAIT)
                    if (!out.decided) toVoice(out)
                }
            } else {
                toVoice(out)
            }
        }
        showOwn(out)
    }

    /** My press is sending video now (not yet let go). */
    val sendingVideo: Boolean get() = outgoing?.let { it.video && !it.released } == true

    /** My last few bursts' ids: let go of again when the server says my own floor is still held. */
    private val recentBursts = ArrayDeque<String>()

    /** The last burst's consumer: done once its floor is let go of (its last segment or its end sent). */
    private var lastConsumer: Job? = null

    /** A burst or voice message deleted: its file goes too. */
    fun forgetClip(id: String) = runCatching { clips.delete(id) }

    /** The video call suggestion was answered or dismissed. */
    fun dismissCallSuggestion() = _state.update { it.copy(suggestCall = null) }

    private fun refuse(chat: String, refusal: Int) {
        _state.update { it.copy(own = OwnTalk(chat, "", TalkPhase.REFUSED, now(), refusal = refusal)) }
        clearOwnLater()
    }

    /**
     * A new press in [chat] waited for the last one and it still isn't over (PushRuns): let go, its floor never answered
     * (its start stuck on its way). It goes, with its floor let go of behind the start, so it holds back nothing more;
     * the new press is shown as failed.
     */
    private fun cantBegin(chat: String) {
        outgoing?.takeIf { it.released && !it.decided }?.let { stuck ->
            lost(stuck, TalkPhase.OFFLINE)
            if (stuck.asked) scope.launch { endFloor(stuck.id) }
        }
        refuse(chat, OwnTalk.ROOM)
    }

    /**
     * A press before its chat's room is ready (into the room only): shown as connecting while the room is joined and
     * its microphone's track published, then begun like any press if the button is still held. Nothing is recorded
     * meanwhile: what is said before it goes live isn't sent (2026-11-27, hen: no upload beside the room).
     */
    private fun connect(chat: String, video: Boolean?, urgent: Boolean) {
        if (!connected()) {
            _state.update { it.copy(own = OwnTalk(chat, "", TalkPhase.OFFLINE, now())) }
            return clearOwnLater()
        }
        val waiting = Connecting(chat, video, urgent)
        connecting = waiting
        _state.update { it.copy(own = OwnTalk(chat, "", TalkPhase.REQUESTING, now(), urgent = urgent)) }
        scope.launch {
            val ready = try {
                live?.readyForPress(chat) { connecting === waiting } == true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            // Let go meanwhile (release): nothing was begun.
            if (connecting !== waiting) return@launch
            connecting = null
            // Ready, or the server turned out to have no live talk (the first ask of this run): begun, by the room or
            // by the old clip path. Else the room couldn't be reached: shown as failed, nothing sent.
            if (ready || live?.takesVoice != true) begin(chat, voiceOnly = false, video = waiting.video, urgent = waiting.urgent, waited = true)
            else refuse(chat, OwnTalk.ROOM)
        }
    }

    /** A press is waiting for its room in [chat] (shown as connecting). */
    val connectingIn: String? get() = connecting?.chat

    /** The button came up: the clip ends (and a voice message is sent, unless [send] is false: cancelled). */
    fun release(send: Boolean = true, renewing: Boolean = false) {
        connecting?.let { c ->
            // Let go while still connecting: nothing was recorded or sent.
            connecting = null
            _state.update { s -> if (s.own?.let { it.chat == c.chat && it.clip.isEmpty() && it.phase == TalkPhase.REQUESTING } == true) s.copy(own = null) else s }
            return
        }
        val out = outgoing ?: return
        out.released = true
        // Let go before its floor was asked for (the room still readying its tracks): nothing will answer, so it ends
        // here and its own push goes from the state at once. Before, it stayed "requesting" until the room's
        // microphone and camera were ready, and a stopped hands-free run showed live (2026-12-01, hen: the camera was
        // on while I wasn't live).
        if (!out.asked && !out.decided) out.decided = true
        if (!send) out.cancelled = true
        if (out.video) {
            videoCapture?.faces(null)
            videoCapture?.stop()
        }
        // A real stop is said through the room, ahead of the floor's end, so the others see it at once (TalkBeat).
        // Asked for is enough: the others may be told of the floor before this phone is.
        if (!renewing && !out.voiceOnly && out.asked) scope.launch { live?.stopped(out.chat, out.id) }
        out.mic?.stop()
        stopEchoCatch()
        out.packets.trySend(Captured.End)
        if (!out.voiceOnly) scope.launch { live?.talking(out.chat, false) }
    }

    private suspend fun consume(out: Outgoing) {
        for (item in out.packets) {
            when (item) {
                Captured.VideoOn -> tagFromStart(out)
                is Captured.Packet -> {
                    val bytes = if (item.audio && out.tagged) TalkVideo.audio(item.bytes) else item.bytes
                    out.pending += bytes
                    out.pendingBytes += bytes.size
                    if (item.audio) {
                        if (out.words) {
                            out.saidLock.locked { out.said += item.bytes }
                            hearMore(out)
                        }
                        out.frames++
                        out.pendingAudio++
                    }
                    // 200 ms of voice, or less when the camera's pieces fill it (under the server's 16 KB); the first
                    // after 60 ms, so the listener starts sooner (2026-11-23, hen: "the delay is big").
                    val due = if (out.index == 0) FIRST_SEGMENT_FRAMES else TalkAudioFormat.FRAMES_PER_SEGMENT
                    if (out.pendingAudio >= due || out.pendingBytes > SEGMENT_BYTES) segment(out, last = false)
                }
                Captured.End -> {
                    segment(out, last = true)
                    out.finished = true
                    finish(out)
                    return
                }
            }
        }
    }

    private suspend fun segment(out: Outgoing, last: Boolean) {
        val ciphertext = ClipCrypto.seal(out.key, out.id, out.index, last, out.pending)
        out.records += ClipRecords.record(out.index, last, ciphertext)
        val segment = ClipSegment(out.id, out.index, last, ciphertext)
        out.index++
        out.pending = mutableListOf()
        out.pendingBytes = 0
        out.pendingAudio = 0
        if (out.voiceOnly || out.phase == TalkPhase.OFFLINE || out.cancelled) return
        if (out.roomMode) {
            // Into the room only: no segment goes up. The room stopped taking it (lost, left): the press ends here;
            // what went into the room is the push. Only once the room has taken it: sound can come before the unmute
            // has (the room's microphone keeps the moment before a press), and whether the room takes it at all is
            // that answer's to say (2026-12-01, hen: a press ended as refused 29 ms in).
            @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
            val taken = out.room.isCompleted && out.room.getCompleted()
            if (!out.released && taken && live?.sendingLive(out.chat) != true) {
                why("push ${out.id.takeLast(6)}: segment ${segment.index} with nothing live (${live?.sendingState(out.chat)})")
                roomLost(out)
            }
            return
        }
        // A server without live talk: the clip goes up as it is said.
        out.unsent += segment
        if (out.granted) drain(out)
    }

    /**
     * The segments waiting, in order, while the floor is this phone's: always through [Outgoing.unsent] and one sender
     * at a time, so a new segment never goes ahead of earlier ones still waiting (the server refuses a gap, and the
     * burst was then stuck holding the floor; 2026-11-23, hen: "something is blocking calling and sending").
     */
    private suspend fun drain(out: Outgoing) {
        out.sending.withLock {
            while (out.granted && out.unsent.isNotEmpty()) {
                if (!sendFrame(ClipSegmentFrame(out.unsent.removeFirst()))) {
                    toVoice(out)
                    return
                }
            }
        }
    }

    /**
     * Not connected, or no answer to the floor: the press goes nothing further and nothing of it is kept (2026-11-25,
     * hen: "only when the UI says it's transmitting, then transmit": a push that never went live was kept as a voice
     * message). What already went out with the floor stays as it is.
     */
    private fun toVoice(out: Outgoing) {
        if (out.phase == TalkPhase.BUSY || out.phase == TalkPhase.REFUSED) return
        if (out.granted) {
            // Live until now: what went out is the clip.
            if (outgoing === out) release()
            return
        }
        lost(out, TalkPhase.OFFLINE)
    }

    /**
     * [chat]'s room was lost under this phone (LiveTalk.onLost). A press going into it ends there, shown as failed
     * (the button falls back, without words), so the screen never shows live with nothing going out; what went into
     * the room until then is the push. A press still connecting goes on waiting: the room is asked for again.
     */
    fun onRoomLost(chat: String) {
        val out = outgoing?.takeIf { it.chat == chat && it.roomMode } ?: return
        why("push ${out.id.takeLast(6)}: the room was lost")
        scope.launch { roomLost(out) }
    }

    private fun roomLost(out: Outgoing) {
        if (outgoing !== out || out.released) return
        release()
        _state.update { it.copy(own = OwnTalk(out.chat, "", TalkPhase.REFUSED, now(), refusal = OwnTalk.ROOM, urgent = out.urgent)) }
        clearOwnLater()
    }

    /** Words heard again, and sent as a live draft, this often while I hold Push ([Outgoing.words]). */
    private val wordsEvery = 1_200L

    /**
     * Writes out [out] again once [wordsEvery] more of it was said and the last writing out is done, and sends what
     * changed as my live draft marked as voice. Driven by its voice coming, so nothing runs once it stops.
     */
    private fun hearMore(out: Outgoing) {
        if (!out.words || out.released || out.cancelled || out.wordsJob?.isActive == true) return
        val voice = out.saidLock.locked { out.said.toList() }
        val ms = voice.size.toLong() * TalkAudioFormat.FRAME_MS
        if (ms < 500 || ms - out.heardMs < wordsEvery) return
        out.heardMs = ms
        out.wordsJob = scope.launch {
            val heard = try {
                texts.hear(voice, out.chat)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return@launch
            if (!out.words || out.released || out.cancelled) return@launch
            out.heard = heard
            if (_state.value.own?.clip == out.id) showOwn(out)
            if (heard.text != out.draftSent && out.granted) {
                out.draftSent = heard.text
                runCatching { sendVoiceDraft(out.chat, heard.text, ms) }
            }
        }
    }

    /** [out]'s words don't go after all (hands-free, cancelled, too short): their live draft goes, here and over there. */
    private fun stopWords(out: Outgoing) {
        if (!out.words) return
        out.words = false
        out.wordsJob?.cancel()
        val shown = out.draftSent.isNotEmpty()
        out.heard = null
        hideWords(out.id, false)
        if (_state.value.own?.clip == out.id) showOwn(out)
        if (shown) scope.launch { runCatching { sendVoiceDraft(out.chat, "", 0) } }
    }

    /**
     * [out] went out held and ended (2026-12-10, hen: "when i release the push button the message will commit"): its
     * words, written out whole, go as a text of mine with its voice ([sendVoiceText]); its clip keeps them too. Nothing
     * heard: its live draft goes, and it stays a push.
     */
    private suspend fun commitWords(out: Outgoing, durationMs: Long) {
        out.wordsJob?.cancel()
        out.words = false
        val voice = out.saidLock.locked { out.said.toList() }
        val heard = try {
            texts.hear(voice, out.chat)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: out.heard
        if (heard == null || heard.text.isBlank()) {
            landWords(out, null)
            if (out.heard != null) runCatching { sendVoiceDraft(out.chat, "", 0) }
            return
        }
        store.message(out.id)?.let { m -> m.clip?.let { c -> store.putMessage(m.copy(clip = c.copy(text = heard.text, textStarts = heard.starts))) } }
        publish()
        // The box flies into the text now (its message comes next), as Send's does.
        _state.update { s -> s.copy(wordsLanding = WordsLanding(out.chat, out.id, heard.text, landed = true)) }
        try {
            sendVoiceText(out.chat, heard.text, out.id, durationMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("PushWords: push ${out.id.takeLast(6)}'s words not sent: $e")
        } finally {
            landWords(out, null)
        }
    }

    /**
     * [out]'s words in my writing box after Push is let go ([TalkUiState.wordsLanding]): [text] until they go, or null:
     * gone (sent, or nothing to send, when its push shows again unless its text replaced it).
     */
    private fun landWords(out: Outgoing, text: String?) {
        _state.update { s ->
            val kept = s.wordsLanding?.takeIf { it.clip != out.id }
            s.copy(wordsLanding = if (text != null) WordsLanding(out.chat, out.id, text) else kept)
        }
        if (text == null) hideWords(out.id, false)
    }

    /** Push [clip] isn't drawn in its chat while its words go as a text ([TalkUiState.wordsHidden]), or is again. */
    private fun hideWords(clip: String, hidden: Boolean) {
        if (clip.isEmpty()) return
        _state.update { s ->
            if ((clip in s.wordsHidden) == hidden) s else s.copy(wordsHidden = if (hidden) s.wordsHidden + clip else s.wordsHidden - clip)
        }
    }

    private suspend fun finish(out: Outgoing) {
        if (!out.finished) return
        // Still waiting for the server's answer: finished once it comes (or GRANT_WAIT passes).
        if (!out.decided) return
        if (outgoing === out) outgoing = null
        val duration = out.frames.toLong() * TalkAudioFormat.FRAME_MS
        // Words go only for a push that went out held: anything else takes back its live words.
        if (out.words && (!out.granted || out.cancelled || out.handsFree || duration < PushTexts.MIN_MS || out.phase == TalkPhase.BUSY || out.phase == TalkPhase.REFUSED)) stopWords(out)
        when {
            out.phase == TalkPhase.BUSY || out.phase == TalkPhase.REFUSED -> Unit
            out.cancelled || duration < MIN_CLIP_MS && !out.granted || !out.granted && !out.voiceOnly -> {
                if (out.granted) endFloor(out.id)
                // Cancelled (a tap, or let go unsent): its bubble, made at the grant, goes too.
                if (out.cancelled) store.message(out.id)?.let {
                    store.removeMessage(it)
                    publish()
                }
            }
            out.granted -> {
                // Into the room only: no clip went up; the floor ends here instead of at its last segment.
                if (out.roomMode) endFloor(out.id)
                runCatching { host?.log("push ${out.id.takeLast(6)} ended: " + (if (out.roomMode) "into the room only, no clip uploaded" else "clip uploaded (${out.index} segments)") + (if (out.video) "; my copy has ${out.frames} voice frames, ${out.videoNumber} pictures (${out.videoBytes} bytes)" else "")) }
                clips.write(out.id, concat(out.records))
                val kept = store.message(out.id)
                if (kept != null) store.putMessage(kept.copy(clip = kept.clip?.copy(durationMs = duration, kept = true)))
                publish()
                // The server said it kept this push before it ended (onKept): a bubble of mine, written out now that
                // its voice is here whole. A voice push held, never hands-free, is written out too (2026-12-08, hen:
                // "every voice that pushes without handsfree will also be get as voice to text"), and so shows as its
                // words whatever the chat's Keep voice says.
                if (runs.handsFreeIn(out.chat)) {
                    out.handsFree = true
                    stopWords(out)
                }
                // Its words go as a text (Send my pushes as text): written out once more, whole, and sent; its live
                // draft lands in it over there.
                if (out.words) {
                    // My words stay in my writing box until their text goes (no empty frame as Push's state clears).
                    landWords(out, out.heard?.text.orEmpty())
                    scope.launch { commitWords(out, duration) }
                }
                else if (!kept?.clip?.keptBlobs.isNullOrEmpty() || !out.handsFree && !out.video) texts.bubble(out.id, out.chat, me()?.user.orEmpty(), duration)
                // A video push kept as a message: my own copy goes to them too.
                if (out.roomMode && out.video) sendWhole(out.id)
            }
            else -> {
                // A voice message (recorded so, or a burst that couldn't go live): kept, then sent from the outbox.
                clips.write(out.id, concat(out.records))
                store.putMessage(
                    TextMessage(
                        out.id, out.chat, outgoing = true, body = "", at = out.startedAt, status = MessageStatus.PENDING,
                        author = if (Group.idOf(out.chat) != null) me()?.user else null,
                        clip = Clip(out.id, Base64.encode(out.key), ClipKind.VOICE, duration, kept = true, video = out.video, whisper = out.whisper),
                        tone = out.tone,
                        // What this phone had of the chat as it was recorded (WroteFrom), and when, on the server's clock.
                        seen = com.chencohen.ptt.messaging.WroteFrom.seenIn(store.messagesWith(out.chat), out.id),
                        sentAt = out.startedAt + (serverNow() - now()),
                    )
                )
                if (out.tone != 0 || out.whisper > 0) toneUsed(out.chat)
                publish()
                scope.launch { deliverVoice(out.id) }
                texts.bubble(out.id, out.chat, me()?.user.orEmpty(), duration)
            }
        }
        if (_state.value.own?.clip == out.id && out.phase != TalkPhase.BUSY && out.phase != TalkPhase.REFUSED) {
            _state.update { it.copy(own = null) }
        }
    }

    /**
     * Sends a kept voice message: uploads its file (PUT /blob), then its key in an encrypted message. Answers its new
     * status: PENDING when not connected (the outbox tries again), FAILED when the server refused it.
     */
    suspend fun deliverVoice(id: String): MessageStatus {
        val message = store.message(id) ?: return MessageStatus.FAILED
        val clip = message.clip ?: return MessageStatus.FAILED
        if (message.status != MessageStatus.PENDING) return message.status
        if (!connected()) return MessageStatus.PENDING
        val accepted = com.chencohen.ptt.messaging.AcceptedAt()
        val status = try {
            if (!clip.uploaded) {
                val bytes = clips.read(id) ?: throw BlobException(0, "The recording is gone")
                val group = Group.idOf(message.user)
                blobs.put(id, if (group == null) message.user else null, group, bytes)
                store.putMessage(message.copy(clip = clip.copy(uploaded = true)))
            }
            val key = Base64.decode(clip.key)
            kotlinx.coroutines.withContext(accepted) { sendContent(message.user, Content(clip = ClipContent(id, key, ClipContent.VOICE, message.sentAt ?: message.at, clip.durationMs, video = clip.video, urgent = message.tone == com.chencohen.ptt.messaging.Tone.URGENT, quiet = message.tone == com.chencohen.ptt.messaging.Tone.QUIET, seen = message.seen?.let { com.chencohen.ptt.messaging.SeenContent(it.id, it.at) }, whisper = clip.whisper)), PushKind.MESSAGE) }
            MessageStatus.SENT
        } catch (e: CancellationException) {
            throw e
        } catch (e: BlobException) {
            if (e.status == 403 || e.status == 0 || e.status == 413) MessageStatus.FAILED else MessageStatus.PENDING
        } catch (e: com.chencohen.ptt.relay.SocketUnavailableException) {
            MessageStatus.PENDING
        } catch (e: com.chencohen.ptt.messaging.SendRefusedException) {
            MessageStatus.FAILED
        } catch (_: Exception) {
            MessageStatus.PENDING
        }
        val now = store.message(id) ?: return status
        // Filed where every phone files it: when the server got it (2026-12-07, hen).
        val updated = now.copy(status = if (now.status.ordinal > status.ordinal && status != MessageStatus.FAILED) now.status else status, at = accepted.at.takeIf { it > 0 } ?: now.at)
        store.putMessage(updated)
        publish()
        return updated.status
    }

    private fun granted(out: Outgoing) {
        if (out.decided) {
            // Given up on before this came (no answer in GRANT_WAIT): the floor the server just gave goes at once.
            if (!out.granted) lateGrant(out.chat, out.id)
            return
        }
        out.decided = true
        out.granted = true
        out.phase = TalkPhase.TALKING
        if (outgoing === out) showOwn(out)
        beatWhileTransmitting(out)
        // The chat's history: the burst, kept as this phone records it.
        store.putMessage(
            TextMessage(
                out.id, out.chat, outgoing = true, body = "", at = out.startedAt, status = MessageStatus.SENT,
                author = if (Group.idOf(out.chat) != null) me()?.user else null,
                clip = Clip(out.id, Base64.encode(out.key), ClipKind.BURST, video = out.video, urgent = out.urgent, keptBlobs = keptPending.remove(out.id).orEmpty(), whisper = out.whisper),
            )
        )
        publish()
        // Into the room only (the server buffer keeps it for whoever is away): its voice is live there already, and
        // no clip goes up. A server without live talk: what was recorded before the grant, then the rest as it comes
        // (in order: drain).
        scope.launch {
            if (!out.roomMode) drain(out)
            if (out.finished) finish(out)
        }
        scope.launch {
            try {
                val quiet = out.quiet && !out.urgent
                if (out.urgent || quiet || out.whisper > 0) toneUsed(out.chat)
                sendContent(
                    out.chat,
                    Content(clip = ClipContent(out.id, out.key, ClipContent.BURST, out.startedAt, video = out.video, urgent = out.urgent, quiet = quiet, handsFree = out.handsFree, words = out.words, whisper = out.whisper)),
                    if (quiet) PushKind.MESSAGE else PushKind.TALK,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The listeners can't open it without the key: it goes again as a voice message.
            }
        }
    }

    /**
     * The server gave me the floor of [burstId] after this phone gave up on it (its answer came later than GRANT_WAIT,
     * the press already shown as failed and its microphone closed). Nothing goes out under that floor, yet the others
     * were told it started: it is let go of now, and said stopped through the room, so they don't see me talking until
     * the server's 60 s limit (2026-12-13, hen: "it seems that she push voice but its false").
     */
    private fun lateGrant(chat: String, burstId: String) {
        if (burstId !in recentBursts) return
        why("push ${burstId.takeLast(6)}: the floor came after it was given up on; let go of it")
        scope.launch {
            runCatching { live?.stopped(chat, burstId) }
            endFloor(burstId)
        }
    }

    private fun why(line: String) {
        runCatching { host?.log(line) }
    }

    private fun lost(out: Outgoing, phase: TalkPhase, busyWith: String? = null, refusal: Int = 0) {
        out.decided = true
        out.phase = phase
        out.unsent.clear()
        if (outgoing === out) {
            outgoing = null
            if (out.video) {
            videoCapture?.faces(null)
            videoCapture?.stop()
        }
            out.mic?.stop()
            stopEchoCatch()
            out.packets.close()
            scope.launch { live?.talking(out.chat, false) }
        }
        _state.update { it.copy(own = OwnTalk(out.chat, out.id, phase, out.startedAt, busyWith, refusal, urgent = out.urgent, video = out.video)) }
        clearOwnLater()
    }

    private fun showOwn(out: Outgoing) {
        _state.update { it.copy(own = OwnTalk(out.chat, out.id, out.phase, out.startedAt, urgent = out.urgent, video = out.video, words = out.heard?.text ?: "".takeIf { out.words })) }
    }

    private fun clearOwnLater() {
        val shown = _state.value.own
        scope.launch {
            delay(SHOW_REFUSAL)
            _state.update { if (it.own == shown) it.copy(own = null) else it }
        }
    }

    // --- The floor's news -----------------------------------------------------------------------------------------

    /**
     * A burst of someone else's ended here ([chat], [burstId]): their floor's end, or the watchdog's (no sign of it for
     * TalkBeat.LOST_MS, their microphone gone quiet in the room): gone from the live row at once, others' audio
     * undimmed, its message's length and heard set, and the server's copy fetched for what didn't come.
     */
    private fun endTheirs(chat: String, burstId: String, keepOnRow: Boolean = false) {
        val talker = _state.value.talking[chat]?.firstOrNull { it.clip == burstId }
        if (!keepOnRow) leaveRow(burstId)
        // Heard live (LiveKit): heard, and, with no clip stream counted, as long as the floor was held.
        if (talker != null) {
            store.message(burstId)?.let { m ->
                val c = m.clip
                val heardLive = bursts[burstId]?.let { it.heardLive && !it.unseenSound } == true
                if (c != null && (c.durationMs <= 0 || heardLive && !c.heard)) {
                    val length = c.durationMs.takeIf { it > 0 } ?: (now() - talker.since).coerceAtLeast(TalkAudioFormat.FRAME_MS.toLong())
                    store.putMessage(m.copy(read = m.read || heardLive, readUntold = m.readUntold || (!m.read && heardLive), clip = c.copy(durationMs = length, heard = c.heard || heardLive)))
                    publish()
                }
            }
        }
        if (!keepOnRow) listenedOut(chat, burstId)
        bursts[burstId]?.let { burst ->
            if (talker?.handsFree == true || talker == null) burst.handsFree = true
            hush.ends(chat, now())
            // By the room its sound is over now; by its clip once that has played ([done]).
            if (burst.heardLive && !burst.ended) missedSound(burst)
            finishRecording(burst)
            burst.ended = true
            if (burst.words) wordsCome(burst)
            // A saved one over: the bar's Push may hold its room again (savingFrom).
            if (burst.told == HeardStatus.SAVED_LOW_BATTERY || burst.told == HeardStatus.SAVED_QUIET) live?.replan()
            // Ended without its last segment here: the server's copy has the rest.
            // Heard live through the room: there may be no clip at all (the sender uploads it only when
            // someone can't hear it live), and nothing is missing.
            if (burst.lastIndex == null && !burst.heardLive) scope.launch { delay(END_GRACE); if (burst.lastIndex == null) follow(burst) }
            // Still playing once its floor ended with nothing more coming (its key never came, or no segment for
            // END_STUCK_MS, the server's copy not there either): its playback ends here, so it doesn't stay "live" on
            // screen for ever (2026-11-26: testbot showed "hen talking" for 6 minutes after a 2 s video push).
            val at = burst.next
            scope.launch {
                delay(END_STUCK_MS)
                if (!burst.playing || burst.next != at || burst.kept || !burst.ended) return@launch
                burst.fetch?.cancel()
                if (burst.lastIndex == null) burst.lastIndex = burst.next - 1
                if (burst.key == null) burst.playback?.finish() else drain(burst)
            }
        }
    }

    /** [burstId] off the live row, others' audio no longer dimmed for it. */
    private fun leaveRow(burstId: String) {
        _state.update { state -> state.withoutTalker(burstId) }
        dimmer.quiet("live:$burstId")
    }

    /** A room only listened in for this chat goes a while after its last push (LiveTalk.stopListening). */
    private fun listenedOut(chat: String, burstId: String) {
        if (_state.value.talking[chat].orEmpty().none { it.clip != burstId }) live?.stopListening(chat)
    }

    // --- Through a renewal ------------------------------------------------------------------------------------------

    /** A talker whose floor ended a moment ago, still on the live row in case their next one is on its way. */
    private class Held(val chat: String, val identity: String, val talker: Talker)

    /** By burst id, until its next burst takes its place or [RENEW_HOLD_MS] pass. */
    private val held = mutableMapOf<String, Held>()

    /** Pushes their talker said they really stopped (TalkBeat), by burst: the identity that said it. */
    private val saidStopped = LinkedHashMap<String, String>()

    /** [identity] says [burstId] really stopped: off the live row now, held or not, and its floor's end holds nothing. */
    private fun theyStopped(identity: String, burstId: String) {
        saidStopped[burstId] = identity
        // Told to the screens, by chat: the call lets them go at once (TalkUiState.stoppedAt).
        val stoppedIn = held[burstId]?.chat ?: cleared[burstId]?.first
            ?: _state.value.talking.entries.firstOrNull { (_, list) -> list.any { it.clip == burstId } }?.key
        stoppedIn?.let { c ->
            val user = identity.substringBefore('.')
            val at = now()
            // Only the last minute's are any use (the hold is seconds).
            _state.update { s ->
                val kept = s.stoppedAt.mapValues { (_, m) -> m.filterValues { at - it < 60_000 } }.filterValues { it.isNotEmpty() }
                s.copy(stoppedAt = kept + (c to ((kept[c] ?: emptyMap()) + (user to at))))
            }
        }
        stopsDue.remove(burstId)?.cancel()
        if (saidStopped.size > 50) saidStopped.remove(saidStopped.keys.first())
        held[burstId]?.let { h ->
            if (h.identity != identity) return
            held.remove(burstId)
            leaveRow(burstId)
            listenedOut(h.chat, burstId)
            return
        }
        if (cleared[burstId]?.second?.let { "${it.user}.${it.device}" == identity } == true) {
            cleared.remove(burstId)
            return
        }
        val chat = _state.value.talking.entries.firstOrNull { (_, list) ->
            list.any { it.clip == burstId && "${it.user}.${it.device}" == identity }
        }?.key ?: return
        signs.forget(burstId)
        endTheirs(chat, burstId)
        // Playing here live: what came still plays, then it stops.
        bursts[burstId]?.takeIf { it.playing }?.let { watchPlayback(it) }
    }

    /** Hands-free and video talkers the room said stopped ([onStopped]), by burst: waiting to see if that was all. */
    private val stopsDue = mutableMapOf<String, Job>()

    private fun videoOf(chat: String, t: Talker): Boolean =
        t.videoCarried || bursts[t.clip]?.video == true || store.message(t.clip)?.clip?.video == true

    /**
     * [talker]'s floor was let go of ([burstId]) with no word that they stopped ([theyStopped]). A hands-free or video
     * push is renewed by a new floor under a second later, and the floor's end says the same for a renewal as for a
     * Stop (an older app says nothing more), so they stay on the live row for [RENEW_HOLD_MS]
     * (2026-12-01, hen: "sometimes her pill goes away and returns as not handsfree and the video return without she
     * done anything"). All else that ends with a floor ends at once.
     */
    private fun holdTheirs(chat: String, talker: Talker, video: Boolean) {
        val burstId = talker.clip
        endTheirs(chat, burstId, keepOnRow = true)
        val kept = talker.copy(videoCarried = video)
        held[burstId] = Held(chat, "${talker.user}.${talker.device}", kept)
        _state.update { it.withTalker(chat, kept) }
        scope.launch {
            delay(RENEW_HOLD_MS)
            // Also after their next burst took its place: that one has begun to dim others' audio by now.
            held.remove(burstId)
            leaveRow(burstId)
            listenedOut(chat, burstId)
        }
    }

    // --- Live for exactly as long as they transmit (2026-11-25, hen) --------------------------------------------------

    /** Each talker's last sign of life (TalkBeat): beats, live segments, its floor's start. */
    private val signs = LiveSigns { now() }

    /** Talkers the watchdog took off the live row, by burst, kept so a sign coming again puts them back. */
    private val cleared = mutableMapOf<String, Pair<String, Talker>>()
    private var watchdog: Job? = null

    /**
     * [identity]'s beat for [burstId] came through the room; [handsFree]: its hands-free beat (TalkBeat); [handsFreeAgeMs]:
     * the newer one saying how long ago their run went hands-free on their phone, which is then their hands-free start
     * here (2026-11-30, refactor step 3: a run paused for a push in another chat keeps its start, and with it the call
     * time; before, a gap longer than LiveRun.GAP_MS started a new one).
     */
    fun onBeat(identity: String, burstId: String, handsFree: Boolean = false, handsFreeAgeMs: Long? = null, stopped: Boolean = false) {
        if (!validId(burstId)) return
        if (stopped) return theyStopped(identity, burstId)
        // A beat of a floor that has ended, still shown for its renewal, or of a push they said they stopped.
        if (burstId in held || saidStopped[burstId] == identity) return
        // A beat again: their microphone going quiet wasn't a stop.
        stopsDue.remove(burstId)?.cancel()
        val known = _state.value.talking.values.any { list -> list.any { it.clip == burstId && "${it.user}.${it.device}" == identity } } ||
            cleared[burstId]?.second?.let { "${it.user}.${it.device}" == identity } == true
        if (!known) return
        alive(burstId)
        if (handsFree) {
            bursts[burstId]?.handsFree = true
            val at = now()
            // A new run of hands-free unless their last hands-free beat was a moment ago (a renewal).
            val last = handsFreeSeen[identity]
            if (handsFreeAgeMs != null) handsFreeFrom[identity] = at - handsFreeAgeMs
            else if (last == null || at - last >= LiveRun.GAP_MS || identity !in handsFreeFrom) handsFreeFrom[identity] = at
            handsFreeSeen[identity] = at
            val since = handsFreeFrom.getValue(identity)
            _state.update { st ->
                val hit = st.talking.entries.firstOrNull { (_, list) -> list.any { it.clip == burstId && (!it.handsFree || it.handsFreeSince != since) } } ?: return@update st
                val t = hit.value.first { it.clip == burstId }
                if (!t.handsFree) runCatching { host?.log("theirs ${burstId.takeLast(6)} $identity: hands-free now (their beat)") }
                st.withTalker(hit.key, t.copy(handsFree = true, handsFreeSince = since))
            }
        }
    }

    /**
     * When each talker ("user.device") last said they were hands-free: a new burst of theirs soon after (a hands-free
     * renewal) starts hands-free, so their pill doesn't come apart for the second until its first beat.
     */
    private val handsFreeSeen = mutableMapOf<String, Long>()

    /** When each talker's run of hands-free began ([Talker.handsFreeSince]), kept across their renewals. */
    private val handsFreeFrom = mutableMapOf<String, Long>()

    /** [identity] stopped transmitting in the room (microphone muted or unpublished, or gone): their live ends now. */
    fun onStopped(identity: String) {
        _state.value.talking.forEach { (chat, list) ->
            list.filter { "${it.user}.${it.device}" == identity && it.clip !in held }.forEach { t ->
                if (!t.handsFree && !videoOf(chat, t)) return@forEach loseTheirs(chat, t)
                // A renewal mutes their microphone too, and its floor's end may be on a slower way here: a real stop
                // says so itself ([theyStopped]), so this one waits as the floor's end does.
                if (t.clip !in stopsDue) stopsDue[t.clip] = scope.launch {
                    delay(RENEW_HOLD_MS)
                    stopsDue.remove(t.clip)
                    _state.value.talking[chat]?.firstOrNull { it.clip == t.clip }?.let {
                        loseTheirs(chat, it)
                        bursts[t.clip]?.takeIf { b -> b.playing }?.let { b -> watchPlayback(b) }
                    }
                }
            }
        }
        // Their push playing here live ends too: what came still plays, then it stops (its end, as if it had come).
        _state.value.playing?.takeIf { it.live }?.let { p ->
            bursts[p.clip]?.takeIf { b -> !b.ended && b.id !in stopsDue && "${b.from}.${b.device}" == identity }?.let { b ->
                endTheirs(b.chat, b.id)
                watchPlayback(b)
            }
        }
    }

    /** A sign of life of [burstId]: watched from now; back on the live row if the watchdog had taken it off. */
    private fun alive(burstId: String) {
        signs.alive(burstId)
        cleared.remove(burstId)?.let { (chat, talker) ->
            bursts[burstId]?.ended = false
            _state.update { it.withTalker(chat, talker) }
        }
        if (watchdog?.isActive != true) watchdog = scope.launch {
            while (signs.watching()) {
                delay(WATCH_EVERY)
                for (id in signs.lost()) {
                    val chat = _state.value.talking.entries.firstOrNull { (_, list) -> list.any { it.clip == id } }?.key
                    val talker = chat?.let { c -> _state.value.talking[c]?.firstOrNull { it.clip == id } }
                    signs.forget(id)
                    if (chat != null && talker != null) loseTheirs(chat, talker)
                    // Off the live row already (its floor went stale): its playback still mustn't stay live.
                    else bursts[id]?.takeIf { !it.ended }?.let { endTheirs(it.chat, id) }
                }
            }
        }
    }

    /** Their live state ends without the floor's end (the watchdog, or the room said they stopped): kept to come back. */
    private fun loseTheirs(chat: String, talker: Talker) {
        signs.forget(talker.clip)
        cleared[talker.clip] = chat to talker
        endTheirs(chat, talker.clip)
    }

    /**
     * /ws is live again after a drop: floors whose end may have been missed meanwhile go now unless a sign of them came
     * in the last TalkBeat.LOST_MS (they come back with the next one), and an end of mine that didn't go out goes now.
     */
    fun reconnected() {
        val fresh = signs.freshWithin(TalkBeat.LOST_MS)
        _state.value.talking.forEach { (chat, list) ->
            list.filter { it.clip !in fresh && it.clip !in held }.forEach { t -> loseTheirs(chat, t) }
        }
        val ends = unsentEnds.toList()
        unsentEnds.clear()
        scope.launch { ends.forEach { endFloor(it) } }
    }

    /** Ends of mine that couldn't be sent (no connection): sent when it comes back, so their floor doesn't hang there. */
    private val unsentEnds = mutableSetOf<String>()

    /** Lets go of my floor for [burstId]; kept for [reconnected] when it can't go now. */
    private suspend fun endFloor(burstId: String) {
        if (!sendFrame(TalkEndFrame(TalkEnd(burstId)))) unsentEnds += burstId
    }

    /** "Still pushing" while [out] transmits (held, hands-free video, the floating window): once a second, until it stops. */
    private fun beatWhileTransmitting(out: Outgoing) {
        scope.launch {
            // Only through the room: off it, the clip's own segments (every 200 ms, silence too) are the sign. Not in the
            // room yet (the push started before the join, as from the Talk tab), it keeps trying: stopping at the first
            // miss left a whole push without beats, so its hands-free never reached the other side until the next
            // renewal (2026-11-29: testbot hands-free, hen saw "theirs voice" without hands-free for 52 s).
            // A change of what it says (the lock to hands-free, voice to video and back) is beaten at once, not with the
            // next beat (2026-12-09: the other phone saw the lock only then, its call pill late).
            fun says(st: TalkUiState) = TalkBeat.Says(runs.handsFreeIn(out.chat), st.runs[out.chat]?.mode == com.chencohen.ptt.talk.live.PushMode.HANDS_FREE_VIDEO)
            var said: TalkBeat.Says? = null
            var saidAt = 0L
            var waited = 0
            while (outgoing === out && out.granted && !out.released && !out.finished) {
                // The burst's own hands-free word to the chat, once (main's: markHandsFree), whatever the room does.
                if (runs.handsFreeIn(out.chat)) markHandsFree(out)
                // No room path yet (no transport, or the server's live talk not known yet, as just after the app
                // started): it waits for one. Before, it gave up for the whole push, so its hands-free reached the other
                // side only with the renewal (2026-12-09: 25 s after the lock on the emulators).
                if (live?.takesVoice != true) {
                    // No room path at all (no live talk, or the server's is off), or none for half a minute: nothing to
                    // keep trying for.
                    if (live?.mayTakeVoice != true || ++waited > ROOM_WAIT_TRIES) break
                    delay(TalkBeat.EVERY_MS)
                    continue
                }
                val saying = says(_state.value)
                if (TalkBeat.due(said, saidAt, saying, now())) {
                    val sent = runCatching { live?.beat(out.chat, out.id, handsFree = saying.handsFree, handsFreeAgeMs = runs.handsFreeSinceIn(out.chat)?.let { now() - it }) }.getOrNull() == true
                    // Not in the room yet: tried again next time round, what it says not yet said.
                    if (sent && said != null && said != saying) runCatching { host?.log("push ${out.id.takeLast(6)}: beat says $saying at once") }
                    if (sent) { said = saying; saidAt = now() } else { said = null }
                }
                kotlinx.coroutines.withTimeoutOrNull(TalkBeat.EVERY_MS) { _state.first { says(it) != saying } }
            }
        }
    }

    /** A TalkState or ClipSegment frame from /ws. */
    fun onFrame(kind: FrameKind) {
        when (kind) {
            is TalkStateFrame -> onState(kind.talkState)
            is ClipSegmentFrame -> onSegment(kind.clipSegment, live = true)
            is BufferedTalkFrame -> onBuffered(kind.bufferedTalk)
            is TalkKeptFrame -> onKept(kind.talkKept)
            else -> Unit
        }
    }

    /** Server buffers of my pushes told before the push's own message exists here (burst id to blobs). */
    private val keptPending = HashMap<String, MutableList<String>>()

    /**
     * The server kept a push of mine for someone away (2026-12-01, hen: "i want to see it in chat also, not just him,
     * and i want to be able to delete it"): its blob goes on my own message of it ([Clip.keptBlobs]), which then shows
     * as a bubble and is taken back with its delete. Told before the message exists here: held until it does ([granted]).
     */
    private fun onKept(k: TalkKept) {
        if (k.blobId.isEmpty() || !validId(k.blobId)) return
        // Without its burst id (a push kept before the server noted it) it can't be matched to a message: left alone,
        // never guessed (a frame told again on connecting could land on the wrong push).
        val id = k.burstId
        if (!validId(id)) return
        val message = store.message(id)
        if (message?.clip == null || !message.outgoing) {
            if (keptPending.size > 50) keptPending.clear()
            val held = keptPending.getOrPut(id) { mutableListOf() }
            if (k.blobId !in held) held += k.blobId
            return
        }
        addKept(message, listOf(k.blobId))
    }

    private fun addKept(message: TextMessage, blobs: List<String>) {
        val clip = message.clip ?: return
        val all = (clip.keptBlobs + blobs).distinct()
        if (all == clip.keptBlobs) return
        store.putMessage(message.copy(clip = clip.copy(keptBlobs = all)))
        publish()
        // My live push now shows as a bubble: written out, once (more blobs add nothing). One still going waits for its
        // end (finish); a voice message was written out when it was made.
        if (clip.keptBlobs.isEmpty() && clip.kept && clip.kind == ClipKind.BURST) {
            texts.bubble(message.id, message.user, me()?.user.orEmpty(), clip.durationMs)
        }
        // Kept for someone away after it ended: my own copy of a video goes to them too.
        if (clip.kept && clip.video) sendWhole(message.id)
    }

    private fun onState(s: TalkState) {
        val chat = if (s.group.isNotEmpty()) Group.chatOf(s.group) else s.peer
        val out = outgoing?.takeIf { it.id == s.burstId }
        when (s.event) {
            TalkEvent.GRANTED -> if (out != null) granted(out) else lateGrant(chat, s.burstId)
            TalkEvent.BUSY -> out?.let { o ->
                // Busy with my own floor (this phone's last burst, its end not yet taken or lost on the way): there is
                // nobody to wait for, as anyone may talk any time (2026-11-27, hen: "what is the waiting for?", the
                // chat said "Waiting for Sharon…"). My recent bursts are let go of and the start asked again, unseen.
                val self = me()
                if (!o.voiceOnly && self != null && s.talkerUser == self.user && s.talkerDevice == self.deviceNumber && o.ownRetries < OWN_FLOOR_RETRIES) {
                    o.ownRetries++
                    val stale = recentBursts.filter { it != o.id }
                    scope.launch {
                        stale.forEach { endFloor(it) }
                        delay(OWN_FLOOR_RETRY_MS * o.ownRetries)
                        if (outgoing === o && !o.released && !o.decided) sendFrame(TalkStartFrame(talkStart(o.chat, o.id, o.urgent)))
                    }
                    return@let
                }
                // Someone else's floor (my other phone's: anyone else has a floor of their own): not waited for
                // (2026-11-27, hen: "remove this logic"), the press goes as busy, nothing sent or kept.
                lost(o, TalkPhase.BUSY, busyWith = s.talkerUser)
            }
            TalkEvent.REFUSED -> out?.let {
                why("push ${it.id.takeLast(6)}: the server refused it (${s.refusal} ${s.detail})")
                // Refused after the floor was given (a segment the server couldn't take): let go of it at once.
                if (it.granted) scope.launch { endFloor(it.id) }
                it.granted = false
                lost(it, TalkPhase.REFUSED, refusal = s.refusal)
            }
            TalkEvent.STARTED -> {
                val identity = "${s.talkerUser}.${s.talkerDevice}"
                // Their last floor, ended a moment ago and still shown: this one carries it on.
                val before = held.values.firstOrNull { it.chat == chat && it.identity == identity }?.talker
                val seen = handsFreeSeen[identity]
                val recently = seen != null && now() - seen < LiveRun.GAP_MS
                val carried = before?.handsFree == true || recently
                val talker = Talker(
                    s.talkerUser, s.talkerDevice, s.burstId, s.startedAt.takeIf { t -> t > 0 } ?: now(),
                    handsFree = carried,
                    handsFreeSince = when {
                        before?.handsFree == true -> before.handsFreeSince
                        carried -> handsFreeFrom[identity] ?: now()
                        else -> 0L
                    },
                    urgent = s.urgent,
                    // Not when its own clip, come first, already says voice.
                    videoCarried = before?.videoCarried == true && store.message(s.burstId)?.clip?.video != false,
                    // Its clip start came first and said whisper.
                    whisper = bursts[s.burstId]?.whisper ?: 0,
                )
                why(
                    "theirs ${s.burstId.takeLast(6)} $identity: hands-free ${talker.handsFree}, video carried ${talker.videoCarried}, " +
                        "hands-free beat ${seen?.let { "${now() - it} ms ago" } ?: "none"}, " +
                        (before?.let { "after ${it.clip.takeLast(6)} (hands-free ${it.handsFree}, video ${it.videoCarried})" } ?: "nothing held")
                )
                // Their phone already said this push stopped (through the room, which can be quicker than the floor's
                // news on /ws): it isn't shown as talking. Its floor's end may never come (a floor their phone gave
                // up on), and the row showed them talking for a minute (2026-12-13, hen: "it seems that she push voice
                // but its false").
                val stoppedAlready = saidStopped[s.burstId] == identity
                if (stoppedAlready) why("theirs ${s.burstId.takeLast(6)} $identity: already said stopped, not shown")
                // One step: the row is never without them.
                if (before != null) held.remove(before.clip)
                _state.update { st -> (before?.let { st.withoutTalker(it.clip) } ?: st).let { if (stoppedAlready) it else it.withTalker(chat, talker) } }
                signs.started(s.burstId)
                // A floor never longer than the server's limit: if its end never came (a dropped frame), it goes anyway.
                scope.launch {
                    delay(STALE_TALKER_MS)
                    // Still playing then: watched again, so a playback that never finishes is stopped too.
                    bursts[s.burstId]?.takeIf { it.playing }?.let { watchPlayback(it) }
                    _state.update { st -> st.withoutTalker(s.burstId) }
                    dimmer.quiet("live:${s.burstId}")
                }
                val self = me() ?: return
                // Another phone of this user talking: shown, not played.
                if (s.talkerUser == self.user) return
                val burst = incoming(s.burstId, chat, s.talkerUser)
                // A phone saving its battery doesn't join the room for it (in it already, it hears as always).
                if (s.urgent || !savesFor(burst)) live?.burst(chat, s.talkerUser)
                burst.announced = true
                burst.device = s.talkerDevice
                // Its clip start came first and said whisper: its live voice in the room is turned down from its first word.
                if (burst.whisper > 0) applyWhisper(burst)
                // Next to me (Together.kt): their voice in the room is silenced from its first word, before anything
                // else is decided (the room's audio plays by itself as it comes).
                if (togetherWith(chat, s.talkerUser) && live?.inRoom(chat) == true) live?.silence(chat, "${s.talkerUser}.${s.talkerDevice}")
                // In its room already: its voice is kept from its first word (a mute partway through saves it whole).
                if (live?.inRoom(chat) == true) startRecording(burst)
                if (s.urgent && !burst.urgent) {
                    burst.urgent = true
                    loudIfUrgent(burst)
                }
                scope.launch { consider(burst) }
            }
            TalkEvent.ENDED -> {
                signs.forget(s.burstId)
                stopsDue.remove(s.burstId)?.cancel()
                cleared.remove(s.burstId)
                val talker = _state.value.talking[chat]?.firstOrNull { it.clip == s.burstId }
                val video = talker != null && videoOf(chat, talker)
                val said = saidStopped[s.burstId] == "${s.talkerUser}.${s.talkerDevice}"
                if (!said && s.endReason == TalkEndReason.RELEASED && talker != null && talker.user != me()?.user && (talker.handsFree || video)) {
                    holdTheirs(chat, talker, video)
                } else {
                    endTheirs(chat, s.burstId)
                }
                if (out != null && s.endReason != TalkEndReason.RELEASED) {
                    // The server ended it (60 s, or the connection dropped): what is recorded until now is the clip.
                    if (s.endReason == TalkEndReason.DROPPED) toVoice(out) else release()
                }
            }
        }
    }

    // --- Listening ------------------------------------------------------------------------------------------------

    private inner class Incoming(val id: String, var chat: String, var from: String) {
        var key: ByteArray? = null
        val segments = mutableMapOf<Int, ClipSegment>()
        var next = 0
        var lastIndex: Int? = null
        var announced = false
        var ended = false
        var playing = false
        /** Plays beside another chat's push ([TalkUiState.alsoPlaying]): its sound only, no pictures. */
        var beside = false
        var play = false
        var decidedPlay = false
        /**
         * Waiting to know how it is heard here, live in the room or by its clip ([consider]): its segments wait
         * unplayed until then. They used to be taken, unplayed, while it waited, and a clip that then played began
         * after them: its first words were missing (2026-11-27).
         */
        var deciding = false
        /** This phone told the server it has the burst (TalkAck). */
        var acked = false
        var playback: Playback? = null
        var fetch: Job? = null
        var sentAt = 0L
        var frames = 0
        var kept = false
        var device = 0
        /** Heard live through the room: the clip is only kept. */
        var heardLive = false
        /** Its voice is being kept as it comes through the room (LiveTalk.recordVoice), from its start. */
        var recording = false
        /** Its talker went hands-free during it (a hands-free beat, or it showed so): not written out ([PushTexts]). */
        var handsFree = false
        /** Its talker's phone sends its words as a text ([ClipContent.words]): kept for that text's Play, not written out here. */
        var words = false
        /** Its words' text didn't come in time after it ended ([wordsCome]): it shows as a push. */
        var wordsGiveUp = false
        /**
         * Muted partway through while heard in the room (2026-11-29, hen: "so I could hear the start of the message"):
         * the room is kept, silent, for it until it ends, and what was kept of its voice becomes its saved push, whole.
         */
        var keepWhole = false
        /** Push-to-video: its packets are tagged, the pictures go to videoOut. */
        var video = false
        /** An urgent push (STARTED, or its clip start). */
        var urgent = false
        /** Its talker sent it quietly ([ClipContent.quiet]): kept for later unless its chat is open here. */
        var sentQuietly = false
        /** Its talker sent it as a whisper ([ClipContent.whisper], 2026-12-16, hen): the level; 0 not. */
        var whisper = 0
        /** What this phone last told its talker of the whisper with [told] (TalkHeardContent.whisper). */
        var toldWhisper = false
        /** Played through Do Not Disturb or silence (an urgent push let through): its HeardStatus; 0 not. */
        var throughDnd = 0
        /** What this phone told the talker became of it (HeardStatus; 0 nothing yet). */
        var told = 0
        /** Its clip plays off screen: HEARING waits until some of it played and Android didn't mute it ([progress]). */
        var checkAudible = false
        /** Couldn't be played out loud ([cantPlay]): its playback's end doesn't count it heard. */
        var unheard = false
        /** Silent now, I film ([FilmHush]); and whether any of it was heard aloud. */
        var hushed = false
        var aloud = false
        /** Only its pictures were seen: its sound still waits to be heard. */
        val unseenSound: Boolean get() = hushed && !aloud
        val splitter = TalkVideo.Splitter()
        val createdAt = now()
        /** When its last segment came here (live or fetched); 0 before any. Beats count through [signs]. */
        var lastSign = 0L
            set(value) {
                field = value
                if (playing) watchPlayback(this)
            }
        /** The check that ends its live playback when nothing more of it comes ([watchPlayback]). */
        var quiet: Job? = null
    }

    private val bursts = mutableMapOf<String, Incoming>()

    /**
     * Reads a push the server kept for this phone (the server's docs/messaging.md, "Talk buffer"): the Android side
     * follows /blob/<id> as it grows and decrypts each frame with the talker's room key; [onFrame] gets an Opus
     * packet (audio) or a picture.
     */
    interface BufferReader {
        suspend fun read(blobId: String, chat: String, talker: String, codec: String, onAudio: (ByteArray) -> Unit, onVideo: (TalkVideo.Frame) -> Unit)
    }

    var bufferReader: BufferReader? = null

    /** A buffered push turned back into its burst's clip segments (sealed with the burst's own key), per burst. */
    private inner class Rebuild(val burst: Incoming) {
        val lock = kotlinx.coroutines.sync.Mutex()
        var pending = mutableListOf<ByteArray>()
        var audio = 0
        var index = 0
        var readers = 0
        var pictures = 0
    }

    private val rebuilds = mutableMapOf<String, Rebuild>()

    /** [burst]'s voice is kept from now as it comes through the room (and the moment before: its first word). */
    private fun startRecording(burst: Incoming) {
        if (burst.recording || burst.ended) return
        burst.recording = true
        live?.recordVoice(burst.chat, "${burst.from}.${burst.device}")
    }

    /**
     * [burst] ended: what was kept of its voice is its saved push when it was muted partway through ([keepWhole]),
     * else dropped (a push heard live is kept, when the chat keeps pushes, as it always was). Then a mute waiting on it
     * leaves the room.
     */
    private fun finishRecording(burst: Incoming) {
        if (!burst.recording) return
        burst.recording = false
        val packets = live?.takeVoice("${burst.from}.${burst.device}").orEmpty()
        // Silent while I filmed, and its own clip comes too: that one is kept, its pictures with it.
        if (burst.unseenSound && burst.keepWhole && burst.segments.isNotEmpty()) {
            burst.keepWhole = false
            if (!burst.kept) follow(burst)
            return
        }
        if (!burst.keepWhole) return keepHeard(burst, packets)
        burst.keepWhole = false
        saveRecorded(burst, packets)
        holdOffWhenKept(burst.chat)
    }

    /**
     * A voice push heard live through the room, kept here from what came through the room ([packets], sealed with its
     * clip's key as its own segments would be): when its talker sends its words ([Incoming.words]), for their text's Play;
     * else, held all along, written out here as a fallback when Write out voice bubbles is on (2026-12-10, hen: "the local
     * transcribing of incoming voice is as fallback and could be disabled"). Not a video push, nor one whose key isn't here.
     */
    private fun keepHeard(burst: Incoming, packets: List<ByteArray>) {
        if (!burst.heardLive || burst.video || packets.isEmpty()) return
        val duration = packets.size.toLong() * TalkAudioFormat.FRAME_MS
        val fallback = !burst.words && !burst.handsFree && texts.wants(duration)
        if (!burst.words && !fallback) return
        val key = burst.key ?: return
        val message = store.message(burst.id) ?: return
        val clip = message.clip ?: return
        if (clip.video) return
        if (!clip.kept) {
            val records = packets.chunked(TalkAudioFormat.FRAMES_PER_SEGMENT).let { chunks ->
                chunks.mapIndexed { i, chunk ->
                    val last = i == chunks.lastIndex
                    ClipRecords.record(i, last, ClipCrypto.seal(key, burst.id, i, last, chunk))
                }
            }
            clips.write(burst.id, concat(records))
            store.putMessage(message.copy(clip = clip.copy(kept = true, durationMs = clip.durationMs.takeIf { it > 0 } ?: duration)))
            publish()
        }
        if (fallback) texts.bubble(burst.id, burst.chat, burst.from, duration)
    }

    /** [chat] is muted: its room is left, once no push being kept whole for the mute is still going in it. */
    private fun holdOffWhenKept(chat: String) {
        if (bursts.values.any { it.chat == chat && it.keepWhole && !it.ended }) return
        if (dismissedNow(chat)) live?.holdOff(chat)
    }

    /**
     * A push muted partway through, kept from its start ([packets], its voice as it came through the room): its clip,
     * whole, as its saved push in the chat, unplayed, a silent missed push ("Saved: dismissed"). Its key not here
     * yet: held as a late key's is, and it becomes the clip when the key comes.
     */
    private fun saveRecorded(burst: Incoming, packets: List<ByteArray>) {
        if (packets.isEmpty()) return
        val voice = packets.map { if (burst.video) TalkVideo.audio(it) else it }
        // Its pictures aren't in what the room left here: they come with its talker's own copy.
        if (burst.video) askWhole(burst)
        val key = burst.key ?: run {
            store.putLateKey(burst.id, com.chencohen.ptt.messaging.LateHeld(burst.chat, burst.from, burst.video, now(), voice.map { Base64.encode(it) }, voice.map { true }))
            return
        }
        burst.play = false
        burst.heardLive = false
        burst.decidedPlay = true
        burst.deciding = false
        burst.fetch?.cancel()
        burst.segments.clear()
        burst.next = 0
        burst.lastIndex = null
        burst.frames = 0
        burst.kept = false
        // As its own clip's segments would have come (not as live: nothing of it is on the row again).
        var index = 0
        var pending = mutableListOf<ByteArray>()
        fun flush(last: Boolean) {
            onSegment(ClipSegment(burst.id, index, last, ClipCrypto.seal(key, burst.id, index, last, pending)), live = false)
            index++
            pending = mutableListOf()
        }
        voice.forEach { p ->
            pending += p
            if (pending.size >= TalkAudioFormat.FRAMES_PER_SEGMENT || pending.sumOf { it.size } > SEGMENT_BYTES) flush(last = false)
        }
        flush(last = true)
        // Heard in person (Together.kt): nothing missed, no notice.
        if (burst.told == HeardStatus.IN_PERSON) return
        // Silent while I filmed: told as it ended ([missedSound]).
        if (burst.unseenSound) return
        host?.talkNotify(burst.chat, burst.from, burst.id, burst.video, if (burst.told == HeardStatus.SAVED_QUIET) HeardStatus.SAVED_QUIET else HeardStatus.SAVED_DISMISSED)
    }

    /** [burst]'s key just came: a buffered push held for it (the store) becomes its clip now, a missed push to play. */
    /**
     * [burst] ended and its talker sends its words as a text: it stays out of its chat while they are written out
     * there and sent ([TalkUiState.wordsHidden]; once the text is here it shows instead, Play on its chip), and shows
     * as a push if none came in [WORDS_WAIT_MS] (nothing heard there, or the talker's phone went away).
     */
    private fun wordsCome(burst: Incoming) {
        scope.launch {
            delay(WORDS_WAIT_MS)
            burst.wordsGiveUp = true
            hideWords(burst.id, false)
        }
    }

    private fun keyCame(burst: Incoming) {
        // Those held past LATE_KEY_MS go.
        store.lateKeys().forEach { id -> store.lateKey(id)?.let { if (now() - it.at > LATE_KEY_MS) store.removeLateKey(id) } }
        val late = store.lateKey(burst.id) ?: return
        store.removeLateKey(burst.id)
        val key = burst.key ?: return
        if (burst.chat.isEmpty()) burst.chat = late.chat
        if (burst.from.isEmpty()) burst.from = late.from
        val packets = late.packets.mapIndexed { i, b -> Base64.decode(b) to (late.audio.getOrNull(i) ?: true) }
        val rebuild = Rebuild(burst)
        burst.play = false
        burst.ended = true
        // Whatever was given up on meanwhile (no key: taken as ending with nothing) starts again from the held copy.
        burst.fetch?.cancel()
        burst.segments.clear()
        burst.next = 0
        burst.lastIndex = null
        burst.frames = 0
        burst.kept = false
        scope.launch {
            rebuild.lock.withLock { rebuild.index = 0; rebuild.pending = mutableListOf(); rebuild.audio = 0 }
            packets.forEach { (packet, audio) -> rebuild.add(key, packet, audio) }
            rebuild.lock.withLock { rebuild.flush(key, last = true) }
            host?.talkNotify(burst.chat, burst.from, burst.id, burst.video, 0)
        }
    }

    /**
     * A push this phone's user wasn't in the room for (2026-11-25, hen: the server buffer): it plays as its burst,
     * from its first word, through the usual path (catch-up, pictures, the chat's keeping). Heard live already: nothing.
     */
    private fun onBuffered(b: BufferedTalk) {
        val reader = bufferReader ?: return
        val chat = if (b.group.isNotEmpty()) Group.chatOf(b.group) else b.peer
        val talker = com.chencohen.ptt.messaging.Identity.user(b.talker)
        // Without its burst id, only a push going on now can be matched (the chat's newest); an older one told on
        // connecting (kept before the server kept burst ids) can't be, and would land on the wrong push.
        if (b.burstId.isEmpty() && now() - b.startedAt > UNNAMED_BUFFER_MS) return
        val id = b.burstId.ifEmpty { _state.value.newestIn(chat)?.clip.orEmpty() }
        if (!validId(id)) return
        // Kept here whole already (told again on connecting, before the server noted it read): nothing to do.
        if (store.message(id)?.clip?.kept == true) return
        val burst = incoming(id, chat, talker)
        if (burst.heardLive) return
        val rebuild = rebuilds.getOrPut(id) { Rebuild(burst) }
        rebuild.readers++
        scope.launch {
            // The burst's key comes in its "clip start" message, end to end.
            var waited = 0
            while (burst.key == null && waited < BUFFER_KEY_WAIT) {
                delay(100)
                waited += 100
            }
            // And the talker's room key, which opens the server's copy (2026-11-30: a phone told on connecting read the
            // buffer before the queued talkKey message came, found no key, and kept the push as nothing).
            var roomWaited = 0
            while (live != null && live?.keyOf(chat, b.talker) == null && roomWaited < BUFFER_KEY_WAIT) {
                delay(100)
                roomWaited += 100
            }
            val key = burst.key ?: run {
                // Its key is late (2026-11-26: testbot, just restarted, showed hen "talking" for minutes waiting on it):
                // not live any more, at once; what the server kept is read now (the room key opens it) and held, and
                // when the key comes it becomes a missed push to play. Held up to LATE_KEY_MS.
                if (burst.playing) burst.playback?.stop()
                burst.play = false
                val held = mutableListOf<Pair<ByteArray, Boolean>>()
                var pictures = 0
                try {
                    reader.read(b.blobId, chat, b.talker, b.codec, onAudio = { opus ->
                        held += (if (burst.video) TalkVideo.audio(opus) else opus) to true
                    }, onVideo = { frame ->
                        TalkVideo.pieces(pictures++ and 0xffff, frame).forEach { held += it to false }
                    })
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                rebuild.lock.withLock {
                    rebuild.readers--
                    if (rebuild.readers == 0) rebuilds.remove(id)
                }
                if (held.isNotEmpty()) {
                    // Kept in the encrypted store: an app restart before the key comes doesn't lose it.
                    store.putLateKey(id, com.chencohen.ptt.messaging.LateHeld(burst.chat, burst.from, burst.video, now(), held.map { Base64.encode(it.first) }, held.map { it.second }))
                }
                return@launch
            }
            // In order, and all of it before the last segment is made (2026-11-30: each frame was added on a coroutine
            // of its own, so the last, empty segment was made before them and the push kept as nothing, never shown).
            val frames = Channel<Pair<ByteArray, Boolean>>(Channel.UNLIMITED)
            val adding = scope.launch { for ((packet, audio) in frames) rebuild.add(key, packet, audio) }
            try {
                reader.read(b.blobId, chat, b.talker, b.codec, onAudio = { opus ->
                    frames.trySend((if (burst.video) TalkVideo.audio(opus) else opus) to true)
                }, onVideo = { frame ->
                    TalkVideo.pieces(rebuild.pictures++ and 0xffff, frame).forEach { frames.trySend(it to false) }
                })
            } catch (e: CancellationException) {
                frames.close()
                throw e
            } catch (_: Exception) {
            }
            frames.close()
            adding.join()
            rebuild.lock.withLock {
                rebuild.readers--
                if (rebuild.readers == 0) {
                    rebuild.flush(key, last = true)
                    rebuilds.remove(id)
                }
            }
        }
    }

    private suspend fun Rebuild.add(key: ByteArray, packet: ByteArray, audio: Boolean) = lock.withLock {
        pending += packet
        if (audio) this.audio++
        if (this.audio >= TalkAudioFormat.FRAMES_PER_SEGMENT || pending.sumOf { it.size } > SEGMENT_BYTES) flush(key, last = false)
    }

    private fun Rebuild.flush(key: ByteArray, last: Boolean) {
        if (pending.isEmpty() && !last) return
        val ciphertext = ClipCrypto.seal(key, burst.id, index, last, pending)
        val segment = ClipSegment(burst.id, index, last, ciphertext)
        index++
        pending = mutableListOf()
        audio = 0
        onSegment(segment, live = true)
    }

    private fun incoming(id: String, chat: String, from: String): Incoming {
        dropOld()
        return bursts.getOrPut(id) { Incoming(id, chat, from) }.also {
            if (chat.isNotEmpty()) it.chat = chat
            if (from.isNotEmpty()) it.from = from
        }
    }

    private fun dropOld() {
        val cutoff = now() - KEEP_BURST
        bursts.entries.removeAll { (_, b) -> b.createdAt < cutoff && !b.playing }
    }

    private fun onSegment(segment: ClipSegment, live: Boolean) {
        // A live segment puts a talker the watchdog took off back on the row (it is plainly still going). It doesn't
        // start the watch: off the room the server's own end comes within 3 s of the talker's connection closing.
        if (live && segment.burstId in cleared) alive(segment.burstId)
        val burst = bursts[segment.burstId] ?: if (live) incoming(segment.burstId, "", "") else return
        burst.lastSign = now()
        if (segment.index < burst.next || burst.segments.containsKey(segment.index)) return
        if (burst.lastIndex != null && segment.index > burst.lastIndex!!) return
        if (burst.segments.size > MAX_BUFFERED) return
        burst.segments[segment.index] = segment
        if (segment.last) burst.lastIndex = segment.index
        // A gap in what the server forwarded (a slow phone misses some): the server's copy fills it.
        if (live && segment.index > burst.next + GAP && burst.fetch == null && burst.key != null) follow(burst)
        drain(burst)
    }

    /** The whisper level [clip] carries, as a known one: none with urgent or quiet (Whisper.known). */
    private fun whisperOf(clip: ClipContent): Int = if (clip.urgent || clip.quiet) 0 else com.chencohen.ptt.messaging.Whisper.known(clip.whisper)

    /**
     * The "clip start" message of a burst, or a voice message, from [from] in [chat] ([outgoingCopy]: a copy of what
     * another phone of this user sent). Kept in the chat; a recent burst plays.
     */
    fun receiveClip(chat: String, from: String, clip: ClipContent, serverTimestamp: Long, outgoingCopy: Boolean) {
        if (clip.key.size != ClipCrypto.KEY_BYTES || !validId(clip.id)) return
        val kind = if (clip.kind == ClipContent.VOICE) ClipKind.VOICE else ClipKind.BURST
        if (store.message(clip.id) == null) {
            store.putMessage(
                TextMessage(
                    clip.id, chat, outgoing = outgoingCopy, body = "",
                    // Filed where every phone files it, when the server got it; shown when it was sent (2026-12-07, hen).
                    at = if (outgoingCopy && clip.kind != ClipContent.VOICE) clip.sentAt else serverTimestamp,
                    sentAt = clip.sentAt.takeIf { it > 0 && clip.kind == ClipContent.VOICE },
                    arrivedAt = if (outgoingCopy) null else serverNow(),
                    status = MessageStatus.SENT, read = outgoingCopy,
                    author = if (Group.idOf(chat) != null) from else null,
                    clip = Clip(clip.id, Base64.encode(clip.key), kind, clip.durationMs, video = clip.video, urgent = clip.urgent, whisper = whisperOf(clip)),
                    // A voice message sent quietly or urgent (2026-12-01, hen), shown and notified as a text is.
                    tone = if (kind != ClipKind.VOICE) 0 else if (clip.quiet) com.chencohen.ptt.messaging.Tone.QUIET else if (clip.urgent) com.chencohen.ptt.messaging.Tone.URGENT else 0,
                    seen = clip.seen?.toSeen(),
                )
            )
        } else {
            // The same burst said again (2026-12-01: my voice turned video inside it, or went urgent): the saved clip
            // follows, or it stays a voice clip here.
            store.message(clip.id)?.let { m ->
                m.clip?.takeIf { (clip.video && !it.video) || (clip.urgent && !it.urgent) || whisperOf(clip) != it.whisper }?.let { c ->
                    store.putMessage(m.copy(clip = c.copy(video = c.video || clip.video, urgent = c.urgent || clip.urgent, whisper = whisperOf(clip))))
                }
            }
        }
        // Its talker's own copy is up: fetched, and kept in place of what came through the room. Nothing else of a
        // burst starts for it.
        if (clip.wholeBlob.isNotEmpty() && kind == ClipKind.BURST) {
            fetchWhole(clip.id, clip.wholeBlob)
            return
        }
        if (outgoingCopy) return
        if (kind == ClipKind.VOICE) {
            texts.bubble(clip.id, chat, from, clip.durationMs)
            return
        }
        val burst = incoming(clip.id, chat, from)
        burst.key = clip.key
        burst.sentAt = clip.sentAt
        burst.video = clip.video
        // What this burst's own clip says replaces what was carried into it (a renewal that turned to voice).
        if (!clip.video) _state.update { st ->
            val t = st.talking[chat]?.firstOrNull { it.clip == clip.id && it.videoCarried } ?: return@update st
            st.withTalker(chat, t.copy(videoCarried = false))
        }
        burst.sentQuietly = clip.quiet && !clip.urgent
        // Sent as a whisper (2026-12-16, hen): softer here from now, live in the room and as its clip; each clip start
        // says it again (a press turned urgent says none), so their next push isn't kept soft by this one.
        val whisper = if (playsWhispers) whisperOf(clip) else 0
        val whisperChanged = whisper != burst.whisper
        burst.whisper = whisper
        if (whisperChanged) _state.update { st ->
            val t = st.talking[chat]?.firstOrNull { it.clip == clip.id } ?: return@update st
            st.withTalker(chat, t.copy(whisper = whisper))
        }
        applyWhisper(burst)
        // Heard already (its voice in the room came first): told again, now as a whisper and at the volume after it.
        if (whisperChanged && HeardStatus.heard(burst.told) && burst.told != HeardStatus.IN_PERSON) tell(burst, burst.told)
        if (clip.handsFree) burst.handsFree = true
        burst.words = clip.words
        // Its words come as their live draft, then as a text: no bubble of the push meanwhile (2026-12-12, hen: "also
        // on the other end, it should feel as live typing and sending").
        hideWords(clip.id, burst.words && !burst.handsFree && !burst.wordsGiveUp)
        // Its clip start came after its end: the wait for its text starts now.
        if (burst.words && burst.ended && !burst.wordsGiveUp) wordsCome(burst)
        // A buffered push read before this key came: its clip now.
        keyCame(burst)
        if (clip.urgent && !burst.urgent) {
            // Urgent after all: a phone saving its battery joins its room now.
            if (savesFor(burst) && !burst.ended) live?.burst(chat, from)
            burst.urgent = true
            // Heard already (it turned urgent while held): its volume goes up now.
            loudIfUrgent(burst)
            // Marked urgent after it was saved here: let through after all, if this user allows it.
            if (burst.decidedPlay && !burst.play && !burst.heardLive && burst.told != 0 && !HeardStatus.heard(burst.told)) scope.launch { reconsiderUrgent(burst) }
        }
        // Already playing (the floor's news came first, and it started then): its pictures begin now, before any
        // packet (none opens without this key). 2026-11-22: later bursts showed no video.
        // Heard live through the room (sound only there): its pictures still come from its segments (2026-11-24: the
        // top panel stayed empty while testbot sent video hands-free).
        if (clip.video && burst.heardLive && !burst.playing) videoOut?.begin(burst.id)
        if (clip.video && burst.playing) {
            videoOut?.begin(burst.id)
            _state.update { s -> if (s.playing?.clip == burst.id) s.copy(playing = s.playing.copy(video = true)) else s }
        }
        scope.launch { consider(burst) }
        drain(burst)
    }

    /** [burst] is kept for later because this phone saves its battery ([savesOwn]). */
    private fun savesFor(burst: Incoming): Boolean =
        !burst.urgent && savesOwn(burst.chat) && live?.inRoom(burst.chat) != true && !chatOnScreen(burst.chat)

    /**
     * [burst] came while this phone can't hear (Do Not Disturb, silent, a call): saved, with a silent "Missed push"
     * and its talker told why; true then. An urgent one the user lets through opens Do Not Disturb and plays.
     */
    private fun saveIfCantHear(burst: Incoming): Boolean {
        val allowed = prefs.urgentThroughDnd(burst.from)
        val dismissed = dismissedNow(burst.chat)
        // This phone saves its battery (2026-12-22, hen): kept for later, unless urgent or its chat is open here or its
        // room joined already ("if she opens the chat herself, she joins as usual").
        val lowBattery = savesFor(burst)
        val heard = CanHearRules.decide(hearNow(), burst.urgent, allowed, dndGate?.canOpen() == true, dismissed)
        // Muted, Do Not Disturb or a call keep their own reason; low battery only saves what would have played.
        // A quiet push (2026-12-01, hen: Send quietly) is never played out loud, not even with its chat on screen
        // (2026-12-08, hen: "it will be streamed but not playing at the other end, the other end will transcribe it
        // and be able to play it later"; before, it played live where the chat was open): saved, written out, Play.
        val quiet = burst.sentQuietly && !burst.urgent
        val decision = when {
            // Next to me in a group (Together.kt, 2026-12-10, hen): heard in person, so not played here, urgent or not;
            // kept, written out, with Play, and no notice (nothing was missed).
            togetherWith(burst.chat, burst.from) -> HearDecision.Save(HeardStatus.IN_PERSON)
            quiet && heard == HearDecision.Play -> HearDecision.Save(HeardStatus.SAVED_QUIET)
            lowBattery && heard == HearDecision.Play -> HearDecision.Save(HeardStatus.SAVED_LOW_BATTERY)
            else -> heard
        }
        when (val d = decision) {
            HearDecision.Play -> {
                if (dismissed) burst.throughDnd = HeardStatus.HEARD_URGENT_DISMISSED
                return false
            }
            HearDecision.ThroughDnd -> {
                if (hearNow() == Hear.DND && !dndOpened && runCatching { dndGate?.open() }.getOrNull() == true) dndOpened = true
                burst.throughDnd = if (hearNow() == Hear.DND) HeardStatus.HEARD_URGENT_DND else HeardStatus.HEARD_URGENT_SILENT
                return false
            }
            is HearDecision.Save -> {
                if (d.status == HeardStatus.SAVED_DISMISSED) _state.update { it.copy(dismissedClips = it.dismissedClips + burst.id) }
                if (burst.announced && live?.inRoom(burst.chat) == true) live?.silence(burst.chat, "${burst.from}.${burst.device}")
                // Muted while this phone is still in the room (kept for a push muted partway through): the server
                // keeps nothing for one who is there, so this one is kept whole here too.
                // A quiet one too: the room still carries it to this phone (silenced), so the server keeps none for it.
                if ((d.status == HeardStatus.SAVED_DISMISSED || d.status == HeardStatus.SAVED_QUIET || d.status == HeardStatus.IN_PERSON) && burst.recording && !burst.ended) burst.keepWhole = true
                if (d.status != HeardStatus.IN_PERSON) host?.talkNotify(burst.chat, burst.from, burst.id, burst.video, d.status)
                tell(burst, d.status)
                drain(burst)
                return true
            }
        }
    }

    /** A saved [burst] its talker then marked urgent: played from its start when this user lets urgent ones through. */
    private suspend fun reconsiderUrgent(burst: Incoming) {
        if (saveIfCantHear(burst)) return
        if (!awake() && host?.prepareToPlay(burst.chat, burst.from) != true) return
        burst.play = true
        follow(burst)
        enqueue(burst)
    }

    /**
     * [burst] reached this phone but Android won't let it sound (muted in the background, 2026-11-30): its playback
     * stops, what the room brings of it is kept whole (the server keeps nothing for one in the room), the loud "pushed
     * to you · tap to play" notice shows (Do Not Disturb, Notify only and NoticeRules as for any missed push), and its
     * talker is told it was saved ([HeardStatus.SAVED_ASLEEP]), never HEARING.
     */
    private fun cantPlay(burst: Incoming) {
        burst.unheard = true
        burst.checkAudible = false
        burst.playback?.stop()
        if (burst.recording && !burst.ended) burst.keepWhole = true
        if (burst.heardLive && live?.inRoom(burst.chat) == true) live?.silence(burst.chat, "${burst.from}.${burst.device}")
        host?.log("${burst.id}: can't sound here (no rights, or Android muted it): saved, the loud notice")
        host?.talkNotify(burst.chat, burst.from, burst.id, burst.video, HeardStatus.SAVED_ASLEEP)
        tell(burst, HeardStatus.SAVED_ASLEEP)
    }

    /** What to tell [burst]'s talker once it is heard here. */
    private fun heardStatus(burst: Incoming): Int = burst.throughDnd.takeIf { it != 0 } ?: HeardStatus.HEARING

    /** Tells [burst]'s talker what became of it here (HeardStatus), once each. */
    private fun tell(burst: Incoming, status: Int) {
        // Muted without telling them: a push saved for it says nothing, and an urgent one heard through it only that
        // it was heard.
        val said = if (tellsMuted(burst.chat)) status else when (status) {
            HeardStatus.SAVED_DISMISSED -> return
            HeardStatus.HEARD_URGENT_DISMISSED -> HeardStatus.HEARING
            else -> status
        }
        // A whisper (2026-12-16, hen): told as one, with the volume it plays at after its gain.
        val whisper = burst.whisper > 0 && HeardStatus.heard(said) && said != HeardStatus.IN_PERSON
        if (burst.told == said && burst.toldWhisper == whisper) return
        val before = burst.told
        burst.told = said
        burst.toldWhisper = whisper
        // Through the room too, at once (RoomHeard), only the news: a push saved here, and a played one after a saved
        // one (the first HEARING is no news, the talker sees me in the room). The chat message below stays as the
        // record and the fallback.
        if (said in CanHearRules.SAVED || said == HeardStatus.IN_PERSON || (HeardStatus.heard(said) && before in CanHearRules.SAVED)) {
            scope.launch { runCatching { live?.tellHeard(burst.chat, "${burst.from}.${burst.device}", burst.id, said) } }
        }
        // The volume it plays at here, once heard (2026-12-13, hen: "know which volume will i be played").
        val share = runCatching { volume?.playingShare() }.getOrNull()
        val at = when {
            whisper -> com.chencohen.ptt.messaging.Whisper.heardPercent(burst.whisper, share)
            HeardStatus.heard(said) && said != HeardStatus.IN_PERSON -> TalkHeardContent.percent(share)
            else -> 0
        }
        scope.launch {
            try {
                sendContent(burst.chat, Content(talkHeard = TalkHeardContent(burst.id, said, at, whisper)), PushKind.NONE)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    /** Until when [chat]'s pushes are dismissed here (0: not now). */
    internal fun dismissedUntil(chat: String): Long = dismissals()[chat]?.takeIf { it > now() } ?: 0L

    /** [chat]'s pushes are dismissed here now (its 5 minutes not over). */
    internal fun isDismissed(chat: String): Boolean = dismissedNow(chat)

    private fun dismissedNow(chat: String): Boolean = dismissals()[chat]?.let { it > now() } == true

    /**
     * Push [id] was heard on this phone, or is being heard (live through the room, or playing, or waiting its turn to
     * play): its talker's words, coming as a text, are read at once then (2026-12-12, hen: "shouldn't count when sharon
     * uses her phone while i push voices because she hears it"). Not when it was silenced here (Silence, Dismiss, the
     * chat's voice muted), muted by Android, sent quietly or missed: then the text waits unread ("if she silenced me
     * then it should count as unread"). Heard in person (Together.kt) counts as heard.
     */
    internal fun heardHere(id: String): Boolean {
        if (id in _state.value.dismissedClips) return false
        bursts[id]?.let { b ->
            if (b.unheard || b.unseenSound) return false
            if (b.heardLive || b.playing || b.play) return true
        }
        val m = store.message(id) ?: return false
        return m.read && m.clip?.missed != true
    }

    /** The dismissals still running, read from [prefs] the first time (a phone woken from sleep keeps them). */
    private fun dismissals(): Map<String, Long> {
        val s = _state.value
        if (!dismissalsRead) {
            dismissalsRead = true
            val kept = runCatching { prefs.dismissals() }.getOrDefault(emptyMap()).filterValues { it > now() }
            if (kept.isNotEmpty()) _state.update { it.copy(dismissed = kept + it.dismissed) }
            return _state.value.dismissed
        }
        return s.dismissed
    }

    private var dismissalsRead = false

    /**
     * The user dismissed [chat]'s pushes (2026-11-29, hen: "it should be able to dismiss the incoming voice just like
     * muting incoming phone calls"; from the notification, a volume key while one plays, or the chat): what of it plays
     * now stops, plain pushes from it are saved for [forMs] (5 minutes; the notification's Mute 1 h an hour: one mute
     * with a duration, [MuteLength], refactor step 7), and its members are told so their phones show it. Urgent pushes
     * still play.
     */
    fun dismiss(chat: String, forMs: Long = CanHearRules.DISMISS_MS) {
        val until = now() + forMs
        val all = dismissals().filterValues { it > now() } + (chat to until)
        _state.update { it.copy(dismissed = all) }
        runCatching { prefs.saveDismissals(all) }
        endLater(until) { s ->
            val left = s.dismissed.filterValues { it > now() }
            s.copy(dismissed = left, dismissedClips = if (left.isEmpty()) emptySet() else s.dismissedClips)
        }
        // What plays or waits to play from it stops, and its talkers learn it was saved.
        for (burst in bursts.values.filter { it.chat == chat && !it.kept }) {
            // Only what plays from this chat stops (another chat's push playing beside it goes on).
            if (burst.playing) stopOne(burst.id)
            _state.update { it.copy(queued = it.queued - burst.id) }
            burst.play = false
            _state.update { it.copy(dismissedClips = it.dismissedClips + burst.id) }
            if (burst.heardLive || burst.announced) live?.silence(chat, "${burst.from}.${burst.device}")
            if (!burst.ended || burst.heardLive) tell(burst, HeardStatus.SAVED_DISMISSED)
            // Heard in the room and still going: kept whole from its start, the room kept silent for it until it ends.
            if (burst.recording && !burst.ended) {
                burst.keepWhole = true
                burst.heardLive = false
            }
            dimmer.quiet("live:${burst.id}")
            dimmer.quiet("play:${burst.id}")
        }
        holdOffWhenKept(chat)
        // Told, unless I chose not to tell them (2026-11-29, hen: "the user should know he is being mute"; Settings ›
        // Talk, or the chat's own page: tellsMuted).
        if (tellsMuted(chat)) announceDismissal(chat, (forMs / 1000).toInt())
        publish()
    }

    /**
     * Whether [chat]'s talkers are told when I mute them (dismiss: talkDismissed, and the dismissed heard statuses):
     * TalkSettings.tellsMuted, on unless turned off.
     */
    var tellsMuted: (chat: String) -> Boolean = { true }

    /**
     * End call in [chat] (2026-11-30, hen: "first hangup just end the call with her, not mutes her for 5 minutes"): my
     * push there ends (my hands-free with it), what of theirs plays here stops, the chat's room is left, and they are
     * told (Content.talkHungUp), so their hands-free there ends too. Nothing is muted: their next push comes as any.
     */
    fun endCall(chat: String) {
        endMine(chat)
        // What of theirs plays here stops; their live voice is silenced until their next push (then heard again).
        listOfNotNull(_state.value.playing).plus(_state.value.alsoPlaying).filter { it.chat == chat }.forEach { stopOne(it.clip) }
        _state.value.talking[chat].orEmpty().forEach { t -> live?.silence(chat, "${t.user}.${t.device}") }
        live?.hangUp(chat)
        _state.update { it.copy(hungUp = it.hungUp + (chat to HungUp("", now()))) }
        scope.launch {
            try {
                sendContent(chat, Content(talkHungUp = TalkHungUpContent()), PushKind.NONE)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    /** [from] ended the call in [chat]: my push there ends, my hands-free with it; the screens show who hung up. */
    internal fun takeHungUp(chat: String, from: String) {
        if (from == me()?.user) return
        val s = _state.value
        val pressed = s.own?.takeIf { it.chat == chat && (it.phase == TalkPhase.TALKING || it.phase == TalkPhase.REQUESTING) }
        val wasLive = com.chencohen.ptt.talk.live.MyPush.of(s.runs[chat], pressed, false)?.live == true
        // Said before my push ends, so no screen sees my pill gone and the call not yet ended (the call-ended pill).
        _state.update { it.copy(hungUp = it.hungUp + (chat to HungUp(from, now(), wasLive))) }
        endMine(chat)
    }

    /** My push in [chat] ends (sent), and its run with it (hands-free there ends: PushRuns). */
    private fun endMine(chat: String) {
        runs.endedIn(chat)
        if (connecting?.chat == chat || outgoing?.chat == chat) release()
    }

    /** Ends [chat]'s dismissal early (Undo): its pushes play again, and its members are told. */
    fun undismiss(chat: String) {
        if (chat !in _state.value.dismissed) return
        // A push being kept whole for the mute is heard again for the rest of it.
        bursts.values.filter { it.chat == chat && it.keepWhole && !it.ended }.forEach { b ->
            b.keepWhole = false
            b.heardLive = true
            live?.unsilence(chat, "${b.from}.${b.device}")
        }
        val all = dismissals().filterValues { it > now() } - chat
        // Its pushes marked dismissed count as heard again: the one still going on (a hands-free run's push) shows and
        // plays at once (2026-11-29, hen: "when I left the chat screen while he transmitted, I didn't see the pill":
        // after Hang up then Unmute, testbot's push stayed in dismissedClips, so nothing counted it as talking).
        val ofChat = bursts.values.filter { it.chat == chat }.map { it.id }.toSet() +
            listOfNotNull(_state.value.newestIn(chat)?.clip)
        _state.update { it.copy(dismissed = all, dismissedClips = if (all.isEmpty()) emptySet() else it.dismissedClips - ofChat) }
        runCatching { prefs.saveDismissals(all) }
        if (tellsMuted(chat)) announceDismissal(chat, 0)
        publish()
    }

    private fun announceDismissal(chat: String, seconds: Int) {
        scope.launch {
            try {
                sendContent(chat, Content(talkDismissed = TalkDismissContent(seconds)), PushKind.NONE)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    /** [from] dismissed this user's pushes in [chat] for [dismiss]'s seconds, or ended that (0). */
    internal fun takeDismissed(chat: String, from: String, dismiss: TalkDismissContent) {
        if (from == me()?.user) return
        val seconds = MuteLength.heard(dismiss.seconds)
        _state.update { s ->
            val mine = s.dismissedBy[chat].orEmpty().filterValues { it > now() }
            val next = if (seconds == 0) mine - from else mine + (from to now() + seconds * 1000L)
            s.copy(dismissedBy = if (next.isEmpty()) s.dismissedBy - chat else s.dismissedBy + (chat to next))
        }
        if (seconds > 0) endLater(now() + seconds * 1000L) { s -> s.copy(dismissedBy = s.dismissedBy.mapValues { (_, m) -> m.filterValues { it > now() } }.filterValues { it.isNotEmpty() }) }
        publish()
    }

    /** At [at], [prune] what has run out from the state, so the screens show it over without a clock of their own. */
    private fun endLater(at: Long, prune: (TalkUiState) -> TalkUiState) {
        scope.launch {
            delay((at - now()).coerceAtLeast(0) + 50)
            _state.update(prune)
            if (_state.value.dismissed.isEmpty()) runCatching { prefs.saveDismissals(emptyMap()) }
            publish()
        }
    }

    /**
     * [from] told what became of this phone's push [heard] at their end (TalkHeardContent): kept on its message
     * (the bubble's "Saved: Do Not Disturb") and in [TalkUiState.heard] (the chips while pushing).
     */
    internal fun takeHeard(from: String, heard: TalkHeardContent) {
        if (heard.wantsWhole) return wholeWanted(heard.burstId)
        if (!validId(heard.burstId) || heard.status !in HeardStatus.HEARING..HeardStatus.LAST) return
        val message = store.message(heard.burstId)?.takeIf { it.outgoing } ?: return
        val clip = message.clip ?: return
        val at = heard.volume.takeIf { it in 1..100 && HeardStatus.heard(heard.status) }
        store.putMessage(
            message.copy(
                clip = clip.copy(
                    heardBy = clip.heardBy + (from to heard.status),
                    heardAt = if (at != null) clip.heardAt + (from to at) else clip.heardAt - from,
                    // Played as a whisper there (2026-12-16, hen): "✓ Heard as a whisper at 20%".
                    heardWhisper = if (heard.whisper && HeardStatus.heard(heard.status)) clip.heardWhisper + from else clip.heardWhisper - from,
                ),
            ),
        )
        _state.update { s -> s.copy(heard = s.heard + (heard.burstId to (s.heard[heard.burstId].orEmpty() + (from to heard.status)))) }
        publish()
    }

    /**
     * [identity] ("user.device") said through the room what became of this phone's push [burstId] in [chat] (RoomHeard;
     * a push saved there, or played after being saved): their face shows it now, ahead of the chat message (takeHeard),
     * which always applies after and is the record. Applied in the order they come, in memory only (never the stored
     * heardBy).
     */
    fun onRoomHeard(chat: String, identity: String, burstId: String, status: Int) {
        if (!validId(burstId) || status !in HeardStatus.HEARING..HeardStatus.LAST) return
        val user = com.chencohen.ptt.messaging.Identity.user(identity)
        if (user.isEmpty() || user == me()?.user) return
        val sending = outgoing?.takeIf { it.id == burstId }
        val stored = store.message(burstId)?.takeIf { it.outgoing }
        if ((sending?.chat ?: stored?.user) != chat) return
        _state.update { s -> s.copy(heard = s.heard + (burstId to (s.heard[burstId].orEmpty() + (user to status)))) }
        publish()
    }

    /** Whether to play [burst] now, asked once its conversation is known. */
    private suspend fun consider(burst: Incoming) {
        if (burst.decidedPlay || burst.chat.isEmpty()) return
        // Not out loud before its clip start says whether it was sent quietly (2026-12-01, hen: Send quietly): a push by
        // clip waits a moment for it (it comes right after the floor's news), never for long, with its chat on screen too
        // since 2026-12-08 (a quiet push never plays there either); one heard live in a room isn't held back: if its clip
        // start then says quiet, it is silenced and saved (saveIfCantHear).
        if (burst.key == null && !burst.urgent && burst.announced && live?.takesVoice != true) {
            var waited = 0L
            while (burst.key == null && waited < CLIP_WAIT_MS) {
                delay(50)
                waited += 50
            }
            if (burst.decidedPlay) return
        }
        burst.decidedPlay = true
        val age = now() - (burst.sentAt.takeIf { it > 0 } ?: burst.createdAt)
        val fresh = burst.announced || age < PLAY_IF_NEWER
        // Do Not Disturb, silent, a call (2026-11-25, hen): not out loud, saved, unless it is urgent and let through.
        if (fresh && saveIfCantHear(burst)) return
        // Readied to play off screen (the talk session or Talk ready) for the room's audio, if it was.
        var prepared: Boolean? = null
        // In the conversation's room the talker may be heard live already (their phone doesn't wait for the grant).
        // A second chat's room, being joined only to listen: a moment for it, so this push is heard live there.
        if (fresh && burst.announced) live?.awaitListening(burst.chat)
        if (fresh && burst.announced && live?.audio == true && live?.inRoom(burst.chat) == true) {
            val identity = "${burst.from}.${burst.device}"
            // Their last burst may have been silenced (its clip played instead): this one is heard again.
            live?.unsilence(burst.chat, identity)
            // Off screen, the talk session or Talk ready comes first, before any of it plays (2026-11-27: Android mutes
            // an app's sound in the background without one, "AudioHardening background playback muted"; it was asked
            // only once the room's audio was already playing).
            burst.deciding = true
            prepared = if (!awake()) runCatching { host?.prepareToPlay(burst.chat, burst.from) }.getOrNull() else null
            var waited = 0L
            // Their phone is in the room: their voice is on its way, or their clip is (a press the room didn't take).
            // LIVE_WAIT for the voice; past it, whichever comes first, as long as nothing has. The voice used to be
            // silenced for good at LIVE_WAIT, with nothing to play instead when the push went into the room only: a
            // talker whose microphone opened a little late wasn't heard at all (2026-11-27).
            // Not in the room: nothing to wait for, their clip plays.
            if (live?.inRoomWith(burst.chat, burst.from) == true) {
                while (live?.hearsLive(burst.chat, identity) != true && !burst.ended && (waited < LIVE_WAIT || burst.segments.isEmpty() && waited < LIVE_OR_CLIP_WAIT)) {
                    delay(50)
                    waited += 50
                    // Here and waiting for it: said by LIVE_WAIT, so the server doesn't wake this phone by FCM.
                    if (waited >= LIVE_WAIT && !burst.acked) ack(burst)
                }
            }
            burst.deciding = false
            if (live?.hearsLive(burst.chat, identity) == true) {
                burst.heardLive = true
                // Kept as it comes, from its start, in case it is muted partway through (dropped at its end if not).
                startRecording(burst)
                live?.heard(waited)
                // Heard through the room, the app off screen: the same as a burst that plays (the talk session or
                // Talk ready for its sound, the floating window) (2026-11-25, hen: "i didn't see the testbot push").
                if (!awake() && prepared == null) runCatching { host?.prepareToPlay(burst.chat, burst.from) }
                // HEARING only while it really sounds (2026-11-30: a room joined without the right to play was muted by
                // Android for the whole push, its talker told it was heard). Android's mute report comes a moment
                // after the sound starts.
                if (!awake()) delay(MUTE_SETTLE)
                if (!audible(SoundPath.ROOM)) {
                    ack(burst)
                    cantPlay(burst)
                    return drain(burst)
                }
                if (beginHush(burst)) {
                    // I film: their pictures only, the voice kept whole to play later unless I turn it on.
                    burst.keepWhole = true
                    tell(burst, HeardStatus.SAVED_SILENT)
                    if (burst.video) videoOut?.begin(burst.id)
                    ack(burst)
                    return drain(burst)
                }
                // Others' music dims while it's heard (2026-11-25, hen); before telling, so the volume told is the
                // one it plays at (TalkHeardContent.volume).
                dimmer.heard("live:${burst.id}")
                loudIfUrgent(burst)
                // A whisper (2026-12-16, hen): turned down here, before telling the volume it plays at.
                if (burst.whisper > 0) applyWhisper(burst)
                tell(burst, heardStatus(burst))
                if (burst.video) videoOut?.begin(burst.id)
                ack(burst)
                return drain(burst)
            }
            // Its clip plays instead; nothing came at all (it ended first): nothing is silenced.
            if (burst.segments.isNotEmpty() || live?.inRoomWith(burst.chat, burst.from) != true) live?.silence(burst.chat, identity)
        }
        when {
            !fresh -> {
                // Too late to play as it happens, nobody looking: missed.
                if (!awake()) host?.talkNotify(burst.chat, burst.from, burst.id, burst.video, 0)
                return drain(burst)
            }
            awake() -> burst.play = true
            prefs.notifyOnly(burst.chat) -> host?.talkNotify(burst.chat, burst.from, burst.id, burst.video, 0)
            // Already readied above, for the room's audio: not asked twice (a second talk session).
            prepared == true -> burst.play = true
            else -> {
                // Readying to play off screen takes a while (a talk session: seconds): what comes meanwhile waits.
                burst.deciding = true
                val ready = try {
                    host?.prepareToPlay(burst.chat, burst.from) == true
                } finally {
                    burst.deciding = false
                }
                when {
                    ready -> burst.play = true
                    // Nothing may sound (no rights, and the loud notice was the choice): saved, told so, and noticed.
                    soundRights?.granted() == false -> {
                        host?.talkNotify(burst.chat, burst.from, burst.id, burst.video, HeardStatus.SAVED_ASLEEP)
                        tell(burst, HeardStatus.SAVED_ASLEEP)
                    }
                    else -> host?.talkNotify(burst.chat, burst.from, burst.id, burst.video, 0)
                }
            }
        }
        if (!burst.play) return drain(burst)
        if (burst.announced) ack(burst)
        // Woken, or late: nothing forwarded comes, so read the server's copy from its start.
        if (!burst.announced || burst.ended) follow(burst)
        enqueue(burst)
    }

    /** Tells the server this phone has [burst] (it plays or hears it): no FCM wake for it. Once. */
    private suspend fun ack(burst: Incoming) {
        if (burst.acked) return
        burst.acked = true
        sendFrame(TalkAckFrame(TalkAck(burst.id)))
    }

    private fun follow(burst: Incoming) {
        if (burst.fetch?.isActive == true) return
        burst.fetch = scope.launch {
            try {
                val reader = ClipRecords.Reader()
                blobs.read(burst.id) { bytes ->
                    reader.feed(bytes).forEach { onSegment(it.copy(burstId = burst.id), live = false) }
                }
                // The server's copy read to its end is all of it (it is followed while it grows), even with no last
                // segment: a push that went into the room only leaves an empty one. What came is played, then it ends.
                if (burst.lastIndex == null && burst.ended) {
                    burst.lastIndex = maxOf(burst.next - 1, burst.segments.keys.maxOrNull() ?: -1)
                    if (burst.key == null) burst.playback?.finish() else drain(burst)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The server has no copy (gone, or not allowed): what came live is all there is.
                if (burst.lastIndex == null) burst.lastIndex = burst.next - 1
                drain(burst)
            }
        }
    }

    private fun enqueue(burst: Incoming) {
        val now = _state.value
        when {
            now.playing == null -> start(burst)
            now.playing.clip == burst.id || now.alsoPlaying.any { it.clip == burst.id } || burst.id in now.queued -> Unit
            // Another chat's push plays now: this one plays beside it, mixed (each its own playback). The same chat's
            // waits its turn.
            BesidePlaying.plays(burst.chat, now) -> start(burst, beside = true)
            else -> _state.update { it.copy(queued = it.queued + burst.id) }
        }
    }

    private fun start(burst: Incoming, beside: Boolean = false) {
        val player = player ?: return
        // Heard while it plays (a played burst's end is its playback's, not its floor's). Playing first, so a whisper
        // raises no Talk volume (onlyWhispersHeard).
        burst.playing = true
        val silent = beginHush(burst)
        if (!silent) {
            dimmer.heard("play:${burst.id}")
            loudIfUrgent(burst)
        }
        // On screen it sounds; off screen HEARING waits for the first of it played, unmuted ([progress]; 2026-11-30).
        if (silent) tell(burst, HeardStatus.SAVED_SILENT) else if (awake()) tell(burst, heardStatus(burst)) else burst.checkAudible = true
        burst.beside = beside
        val now = NowPlaying(burst.chat, burst.id, burst.from, live = true, video = burst.video)
        _state.update { if (beside) it.copy(alsoPlaying = it.alsoPlaying + now, queued = it.queued - burst.id) else it.copy(playing = now, queued = it.queued - burst.id) }
        if (burst.video && !beside) videoOut?.begin(burst.id)
        burst.playback = player.open(
            // With video, at its own pace: catching up would leave the pictures behind.
            live = true, catchUp = if (burst.video) CatchUpMode.OFF else prefs.catchUp,
            onProgress = { played, behind -> scope.launch { progress(burst.id, played, behind) } },
            onDone = { scope.launch { done(burst.id) } },
        )
        // A whisper plays at its level of this phone's full loudness (Whisper.gain).
        if (burst.whisper > 0 || silent) applyWhisper(burst)
        drain(burst)
        watchPlayback(burst)
        // Begun after its floor ended, or woken for it with no floor seen here, with nothing of it here yet: only the
        // server's copy can bring it. Nothing in END_STUCK_MS and it is over. A push that went into the room only has
        // no clip, and its playback, woken off screen, waited for ever with Hang up showing (2026-12-14, hen on the
        // S25: "sharon no longer pushing, it looks she is still pushing"); endTheirs' own check had passed before it
        // began.
        if ((burst.ended || !burst.announced) && burst.lastSign == 0L) {
            val at = burst.next
            scope.launch {
                delay(END_STUCK_MS)
                if (!burst.playing || burst.next != at || burst.kept || burst.lastSign != 0L) return@launch
                burst.fetch?.cancel()
                if (burst.lastIndex == null) burst.lastIndex = burst.next - 1
                if (burst.key == null) burst.playback?.finish() else drain(burst)
            }
        }
    }

    /**
     * Someone's push playing live here ends when nothing of it comes for TalkBeat.LOST_MS (2026-11-27, hen: Sharon's
     * pill stayed "talking" and its time kept counting after she let go): no segment, no beat, and its floor not listed
     * any more (or never said to have ended). What was buffered still plays; then it stops, as if its end had come.
     */
    private fun watchPlayback(burst: Incoming) {
        // One check, TalkBeat.LOST_MS after its last sign; each new sign starts it again (no loop left running).
        burst.quiet?.cancel()
        burst.quiet = scope.launch {
            delay(TalkBeat.LOST_MS + WATCH_EVERY)
            val s = _state.value
            if (!burst.playing || (s.playing?.let { it.clip == burst.id && it.live } != true && s.alsoPlaying.none { it.clip == burst.id && it.live })) return@launch
            if (burst.kept) return@launch
            if (burst.lastIndex != null) {
                // Its end is known, so its playback should finish by itself once what came has played. One that never
                // says it is done (2026-11-28: testbot showed "hen talking" for two hours after a 1 s push) is stopped
                // once all of it had time to play, and some.
                val since = if (burst.lastSign > 0) burst.lastSign else burst.createdAt
                if (now() - since > burst.frames.toLong() * TalkAudioFormat.FRAME_MS + PLAYBACK_GRACE_MS) {
                    burst.playback?.stop()
                    done(burst.id)
                } else {
                    watchPlayback(burst)
                }
                return@launch
            }
            // Only a push that was coming here (a talker heard only in the room has no sign: left to its floor's end).
            if (burst.lastSign == 0L || now() - burst.lastSign < TalkBeat.LOST_MS) return@launch
            // Still listed with a fresh beat (a silent hold in the room): not over.
            val listed = _state.value.talking.values.any { list -> list.any { it.clip == burst.id } } &&
                signs.freshWithin(TalkBeat.LOST_MS).contains(burst.id)
            if (listed) {
                watchPlayback(burst)
                return@launch
            }
            if (!burst.ended) endTheirs(burst.chat, burst.id)
            burst.fetch?.cancel()
            burst.lastIndex = maxOf(burst.next - 1, burst.segments.keys.maxOrNull() ?: -1)
            if (burst.key == null) burst.playback?.finish() else drain(burst)
        }
    }

    /** Plays what can be played of [burst], in order; keeps the clip once it is whole. */
    private fun drain(burst: Incoming) {
        val key = burst.key ?: return
        // Waiting its turn to play (or for the decision): its segments wait too.
        if ((burst.play || !burst.decidedPlay || burst.deciding) && !burst.playing) return
        while (true) {
            val segment = burst.segments[burst.next] ?: break
            val packets = ClipCrypto.open(key, burst.id, segment.index, segment.last, segment.ciphertext)
            if (packets == null) {
                // Not this clip's (a forged or moved segment): skipped.
                burst.segments.remove(burst.next)
                if (segment.last) burst.lastIndex = null
                break
            }
            val audio = if (burst.video) {
                val pictures = (burst.playing && !burst.beside) || burst.heardLive
                burst.splitter.split(packets, { frame -> if (pictures) videoOut?.frame(burst.id, frame) }) { face -> if (pictures) videoOut?.face(burst.id, face) }
            } else {
                packets
            }
            burst.frames += audio.size
            if (burst.playing) burst.playback?.write(audio)
            burst.next++
            if (segment.last) break
        }
        val last = burst.lastIndex ?: return
        if (burst.next <= last) return
        if (burst.playing) burst.playback?.finish()
        if (burst.heardLive && burst.video && !burst.playing) videoOut?.end(burst.id)
        if (burst.heardLive) dimmer.quiet("live:${burst.id}")
        keep(burst)
    }

    private fun keep(burst: Incoming) {
        if (burst.kept) return
        val last = burst.lastIndex ?: return
        val segments = (0..last).map { burst.segments[it] ?: return }
        burst.kept = true
        burst.fetch?.cancel()
        // Its talker's whole copy came first: kept, not this one.
        if (store.message(burst.id)?.clip?.whole != true) clips.write(burst.id, concat(segments.map { ClipRecords.record(it.index, it.last, it.ciphertext) }))
        store.message(burst.id)?.let { m ->
            // Neither played nor heard live here: a missed push, shown in the chat as its bubble (docs/design.md, "Fresh
            // pushes only play by themselves").
            val silent = burst.unseenSound
            val missed = silent || !burst.play && !burst.heardLive && !burst.playing
            val duration = burst.frames.toLong() * TalkAudioFormat.FRAME_MS
            // Heard in person (Together.kt): kept to play later, but read: nothing waits here unheard.
            val inPerson = burst.told == HeardStatus.IN_PERSON
            val heardNow = !silent && (burst.play || burst.heardLive) || inPerson
            store.putMessage(m.copy(clip = m.clip?.let { c -> c.copy(durationMs = duration, kept = true, heard = c.heard || burst.heardLive && !silent, missed = c.missed || missed) }, read = m.read || heardNow, readUntold = m.readUntold || (!m.read && heardNow)))
            // Its talker's words come as a text: not written out here. Else a missed one, and, as a fallback (2026-12-10,
            // hen: "the local transcribing of incoming voice is as fallback and could be disabled"), one played here
            // that its talker held all along.
            if (!burst.words && (missed || !burst.handsFree && !burst.video)) texts.bubble(burst.id, burst.chat, burst.from, duration)
        }
        publish()
    }

    // --- Playing from the history ---------------------------------------------------------------------------------

    private var historyPlayback: Playback? = null

    /** Plays a clip of the chat (a burst or a voice message), from this phone's copy or the server's. */
    fun play(id: String) = play(id, 0)

    /**
     * Plays [id] from [fromMs] into it (a video bubble's seek bar, or Play after Pause; 2026-12-20, hen: "play and
     * stop and seek"): the voice from there, and the pictures from the key frame at or before it, so the picture is
     * whole at once. [NowPlaying.playedMs] counts from the clip's start.
     */
    fun play(id: String, fromMs: Long) {
        val message = store.message(id) ?: return
        val clip = message.clip ?: return
        stopPlaying()
        val player = player ?: return
        val from = if (message.outgoing) me()?.user.orEmpty() else message.author ?: message.user
        val start = fromMs.coerceAtLeast(0)
        _state.update { it.copy(playing = NowPlaying(message.user, id, from, live = false, playedMs = start, video = clip.video)) }
        if (clip.video) {
            videoOut?.begin(id)
            // The pictures' clock starts where the voice does.
            if (start > 0) videoOut?.position(id, start)
        }
        val splitter = TalkVideo.Splitter()
        // Only the playback still current speaks for [id] (2026-12-20, hen: "its playing the video twice or more and i
        // can't stop it"): a play stopped for a new play of the same clip told its end after the new one began, and that
        // end cleared the new one's state and let go of it, so it played on with nothing left to stop it.
        val self = arrayOfNulls<Playback>(1)
        val playback = player.open(
            live = false, catchUp = CatchUpMode.OFF,
            onProgress = { played, behind -> scope.launch { if (historyPlayback === self[0]) progress(id, start + played, behind) } },
            onDone = { scope.launch { if (historyPlayback === self[0]) done(id) } },
        )
        self[0] = playback
        historyPlayback = playback
        // Theirs sent as a whisper (2026-12-16, hen): softly here too, at its level of this phone's full loudness.
        if (playsWhispers && !message.outgoing && clip.whisper > 0) playback.soften(com.chencohen.ptt.messaging.Whisper.gain(clip.whisper, runCatching { volume?.playingShare() }.getOrNull()))
        val key = Base64.decode(clip.key)
        scope.launch {
            val bytes = clips.read(id) ?: try {
                val buffer = mutableListOf<ByteArray>()
                blobs.read(id) { buffer += it }
                concat(buffer).also { whole -> if (runCatching { ClipRecords.parse(whole) }.getOrNull()?.any { it.last } == true) clips.write(id, whole) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val segments = bytes?.let { runCatching { ClipRecords.parse(it) }.getOrNull() }.orEmpty()
            var frames = 0
            // From the middle: the voice's packets before [start] are skipped, and the pictures before the key frame
            // nearest under it (each frame's time is from the clip's start, as the voice's).
            var skip = (start / TalkAudioFormat.FRAME_MS).toInt()
            val held = ArrayList<TalkVideo.Frame>()
            var showing = start == 0L
            for (segment in segments.sortedBy { it.index }) {
                val packets = ClipCrypto.open(key, id, segment.index, segment.last, segment.ciphertext) ?: break
                val audio = if (clip.video) {
                    splitter.split(packets, { frame ->
                        when {
                            showing -> videoOut?.frame(id, frame)
                            frame.ptsMs >= start && frame.key -> {
                                showing = true
                                videoOut?.frame(id, frame)
                            }
                            frame.ptsMs >= start -> {
                                showing = true
                                held.forEach { videoOut?.frame(id, it) }
                                held.clear()
                                videoOut?.frame(id, frame)
                            }
                            frame.key -> {
                                held.clear()
                                held += frame
                            }
                            held.isNotEmpty() -> held += frame
                        }
                    }) { face -> videoOut?.face(id, face) }
                } else {
                    packets
                }
                frames += audio.size
                if (skip >= audio.size) {
                    skip -= audio.size
                    continue
                }
                playback.write(if (skip > 0) audio.drop(skip) else audio)
                skip = 0
            }
            if (!showing) held.forEach { videoOut?.frame(id, it) }
            playback.finish()
            store.message(id)?.let { m ->
                val c = m.clip ?: return@let
                store.putMessage(m.copy(read = true, readUntold = m.readUntold || !m.read, clip = c.copy(heard = true, kept = bytes != null, durationMs = c.durationMs.takeIf { it > 0 } ?: frames.toLong() * TalkAudioFormat.FRAME_MS)))
                publish()
            }
        }
    }

    /** Video pushes of mine whose whole copy is going up now. */
    private val wholeGoing = HashSet<String>()

    /** Video pushes of mine a listener kept without their pictures and asked my copy of ([TalkHeardContent.wantsWhole]). */
    private val wholeAsked = HashSet<String>()

    /**
     * [burst], a video push, is kept here with its voice only (silenced while in its room, so the server kept none for
     * this phone): its talker's phone is asked for its whole copy, quietly. The talker isn't told it was saved by this,
     * so "Mute without telling them" stays so.
     */
    private fun askWhole(burst: Incoming) {
        scope.launch {
            try {
                sendContent(burst.chat, Content(talkHeard = TalkHeardContent(burst.id, wantsWhole = true)), PushKind.NONE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                runCatching { host?.log("push ${burst.id.takeLast(6)}: its whole copy not asked for: ${e.message}") }
            }
        }
    }

    /** A listener asked for my push [id]'s whole copy: sent now, or as the push ends. Nothing here shows it. */
    private fun wholeWanted(id: String) {
        if (!validId(id) || store.message(id)?.outgoing != true) return
        if (wholeAsked.size > 50) wholeAsked.clear()
        wholeAsked += id
        sendWhole(id)
    }

    /**
     * My video push [id], kept as a message (in a chat that keeps videos, or kept by the server for someone away, or by
     * a listener who asked for it, [wholeWanted]):
     * this phone's own copy, recorded from the camera before the room, goes up to a blob of its own for the chat (the
     * push's id is the server's clip of it, which takes no upload), and its listeners are told ([ClipContent.wholeBlob])
     * to take it in place of theirs (2026-12-20, hen picked "Yes, send my
     * copy after"). Once; in the background, never holding anything up. Not connected or refused: left, as a push.
     */
    private fun sendWhole(id: String) {
        val message = store.message(id) ?: return
        val clip = message.clip ?: return
        if (!message.outgoing || clip.kind != ClipKind.BURST || !clip.video || !clip.kept || clip.whole) return
        if (clip.keptBlobs.isEmpty() && id !in wholeAsked && !keepsVideo(message.user)) return
        if (!wholeGoing.add(id)) return
        scope.launch {
            try {
                val bytes = clips.read(id) ?: return@launch
                val group = Group.idOf(message.user)
                val blob = newClipId()
                blobs.put(blob, if (group == null) message.user else null, group, bytes)
                val now = store.message(id) ?: return@launch
                val c = now.clip ?: return@launch
                sendContent(now.user, Content(clip = ClipContent(id, Base64.decode(c.key), ClipContent.BURST, now.at, c.durationMs, video = true, handsFree = true, whisper = c.whisper, wholeBlob = blob)), PushKind.NONE)
                store.putMessage(now.copy(clip = c.copy(whole = true)))
                publish()
                runCatching { host?.log("push ${id.takeLast(6)}: my whole copy sent (${bytes.size} bytes)") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                runCatching { host?.log("push ${id.takeLast(6)}: my whole copy not sent: ${e.message}") }
            } finally {
                wholeGoing.remove(id)
            }
        }
    }

    /** [id]'s talker sent their whole copy: fetched and kept here in place of this phone's ([sendWhole]). */
    private fun fetchWhole(id: String, blob: String) {
        if (!wholeGoing.add(id)) return
        scope.launch {
            try {
                val buffer = mutableListOf<ByteArray>()
                blobs.read(blob) { buffer += it }
                val whole = concat(buffer)
                if (runCatching { ClipRecords.parse(whole) }.getOrNull()?.any { it.last } != true) return@launch
                clips.write(id, whole)
                val frames = clipContents(id)?.audio?.size ?: 0
                val message = store.message(id) ?: return@launch
                val clip = message.clip ?: return@launch
                store.putMessage(message.copy(clip = clip.copy(whole = true, kept = true, video = true, durationMs = if (frames > 0) frames.toLong() * TalkAudioFormat.FRAME_MS else clip.durationMs)))
                publish()
                runCatching { host?.log("push ${id.takeLast(6)}: the talker's whole copy kept (${whole.size} bytes)") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                runCatching { host?.log("push ${id.takeLast(6)}: the talker's whole copy didn't come: ${e.message}") }
            } finally {
                wholeGoing.remove(id)
            }
        }
    }

    /** [id]'s burst or voice message, from this phone's copy or the server's, opened (Save as file; 2026-11-23, hen). */
    suspend fun clipContents(id: String): ClipContents? {
        val message = store.message(id) ?: return null
        val clip = message.clip ?: return null
        val key = Base64.decode(clip.key)
        val bytes = clips.read(id) ?: try {
            val buffer = mutableListOf<ByteArray>()
            blobs.read(id) { buffer += it }
            // Kept only when whole (its last segment there): a part of one isn't kept for good.
            concat(buffer).also { whole -> if (runCatching { ClipRecords.parse(whole) }.getOrNull()?.any { it.last } == true) clips.write(id, whole) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        val segments = runCatching { ClipRecords.parse(bytes) }.getOrNull() ?: return null
        val splitter = TalkVideo.Splitter()
        val audio = ArrayList<ByteArray>()
        val frames = ArrayList<TalkVideo.Frame>()
        for (segment in segments.sortedBy { it.index }) {
            val packets = ClipCrypto.open(key, id, segment.index, segment.last, segment.ciphertext) ?: break
            audio += if (clip.video) splitter.split(packets, { frames += it }) else packets
        }
        return ClipContents(audio, frames, message.at)
    }

    /** Stops what is playing (and what waits to play), every chat's. */
    fun stopPlaying() {
        _state.value.playing?.takeIf { it.video }?.let { videoOut?.end(it.clip) }
        historyPlayback?.stop()
        historyPlayback = null
        val stopped = listOfNotNull(_state.value.playing?.clip) + _state.value.alsoPlaying.map { it.clip }
        stopped.forEach { id -> bursts[id]?.let { it.playback?.stop(); it.playing = false; it.beside = false } }
        _state.update { it.copy(playing = null, alsoPlaying = emptyList(), queued = emptyList()) }
        stopped.forEach { dimmer.quiet("play:$it") }
    }

    /** Stops [id] only (a chat muted while another's push plays beside it), as if it had played to its end. */
    private fun stopOne(id: String) {
        val s = _state.value
        if (s.playing?.clip != id && s.alsoPlaying.none { it.clip == id }) return
        bursts[id]?.playback?.stop()
        if (s.playing?.clip == id && s.playing.video) videoOut?.end(id)
        bursts[id]?.let {
            it.playing = false
            it.playback = null
            it.beside = false
        }
        dimmer.quiet("play:$id")
        _state.update { st ->
            if (st.playing?.clip == id) st.copy(playing = st.alsoPlaying.firstOrNull(), alsoPlaying = st.alsoPlaying.drop(1))
            else st.copy(alsoPlaying = st.alsoPlaying.filter { it.clip != id })
        }
    }

    private fun progress(id: String, played: Long, behind: Long) {
        bursts[id]?.takeIf { it.checkAudible && played >= MUTE_SETTLE }?.let { burst ->
            burst.checkAudible = false
            if (audible(SoundPath.CLIP)) tell(burst, heardStatus(burst)) else cantPlay(burst)
        }
        if (_state.value.playing?.let { it.clip == id && it.video } == true) videoOut?.position(id, played)
        _state.update { s ->
            when {
                s.playing?.clip == id -> s.copy(playing = s.playing.copy(playedMs = played, behindMs = behind))
                s.alsoPlaying.any { it.clip == id } -> s.copy(alsoPlaying = s.alsoPlaying.map { if (it.clip == id) it.copy(playedMs = played, behindMs = behind) else it })
                else -> s
            }
        }
    }

    private fun done(id: String) {
        dimmer.quiet("play:$id")
        if (_state.value.playing?.let { it.clip == id && it.video } == true) videoOut?.end(id)
        bursts[id]?.let {
            it.playing = false
            it.playback = null
            it.beside = false
            // Over before its check (a short one): told now, as it sounded.
            if (it.checkAudible) {
                it.checkAudible = false
                if (audible(SoundPath.CLIP)) tell(it, heardStatus(it)) else cantPlay(it)
            }
            missedSound(it)
            if (!it.unheard && !it.unseenSound) store.message(id)?.let { m -> m.clip?.let { c -> store.putMessage(m.copy(read = true, readUntold = m.readUntold || !m.read, clip = c.copy(heard = true, missed = false))) } }
            publish()
        }
        if (_state.value.playing?.clip == id) {
            if (historyPlayback != null) historyPlayback = null
            // One playing beside it takes its place (its pictures don't start half way: sound only, as it was).
            _state.update { it.copy(playing = it.alsoPlaying.firstOrNull(), alsoPlaying = it.alsoPlaying.drop(1)) }
        } else if (_state.value.alsoPlaying.any { it.clip == id }) {
            _state.update { s -> s.copy(alsoPlaying = s.alsoPlaying.filter { it.clip != id }) }
        }
        // What waits: each chat's next, as soon as nothing of that chat plays.
        val waiting = _state.value.queued.mapNotNull { bursts[it] }
        val next = waiting.firstOrNull { b -> _state.value.playing == null || BesidePlaying.plays(b.chat, _state.value) }
        if (next != null) {
            enqueueNext(next)
        } else if (_state.value.playing == null) {
            host?.idle()
        }
    }

    private fun enqueueNext(burst: Incoming) {
        _state.update { it.copy(queued = it.queued - burst.id) }
        if (_state.value.playing == null) start(burst) else start(burst, beside = true)
    }

    /** Something plays, is being recorded, or is about to: a woken phone stays connected for it. */
    val busy: Boolean
        get() {
            val s = _state.value
            return s.playing != null || s.alsoPlaying.isNotEmpty() || s.queued.isNotEmpty() || outgoing != null || connecting != null || s.talking.isNotEmpty() || runs.busy ||
                bursts.values.any { (it.play || it.deciding) && !it.kept && now() - it.createdAt < KEEP_BURST }
        }

    private fun talkStart(chat: String, id: String, urgent: Boolean): TalkStart {
        val group = Group.idOf(chat)
        return if (group != null) TalkStart(id, group = group, urgent = urgent) else TalkStart(id, peer = chat, urgent = urgent)
    }

    private fun newClipId(): String = random.nextBytes(16).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    companion object {
        /**
         * A segment's packets are cut before this many bytes when the camera's pieces fill it (the server takes 64 KiB
         * since bf1b11e; a key frame can be 20 to 40 KB).
         */
        const val SEGMENT_BYTES = 48_000

        /** A camera not ready as a push turns video is tried again this often, this many times ([upgradeVideo]). */
        const val CAMERA_RETRY_MS = 400L
        const val CAMERA_RETRIES = 12

        /** The first segment goes after this many 20 ms frames (60 ms), the rest after a full 200 ms. */
        const val FIRST_SEGMENT_FRAMES = 3

        /** Someone's floor shown at most this long (the server's 60 s limit, and some): a lost end can't block it. */
        /** How long a hands-free or video talker stays on the live row after their floor, for its renewal. */
        const val RENEW_HOLD_MS = 1_500L

        /** How many seconds my push's beats wait for the room to come (just after the app started) before giving up. */
        const val ROOM_WAIT_TRIES = 30
        /** How long an off-screen push waits for its clip start, which says whether it is quiet (Send quietly). */
        const val CLIP_WAIT_MS = 600L
        const val STALE_TALKER_MS = 75_000L

        /** How long past its length a live playback whose end is known may go on before it is stopped. */
        const val PLAYBACK_GRACE_MS = 10_000L

        /** A burst whose floor ended and that got nothing more for this long stops playing (it isn't live any more). */
        const val END_STUCK_MS = 6_000L

        /** A buffered push whose key is late is held this long for it. */
        const val LATE_KEY_MS = 24 * 3_600_000L

        /** How often the watchdog looks for talkers gone quiet (TalkBeat.LOST_MS). */
        const val WATCH_EVERY = 500L

        /**
         * Push-to-video's video in one burst, at most: the server keeps a clip up to 8 MiB, and the voice and the
         * records' framing need some of it. At 30 fps and 700 kbit/s that is about 85 seconds. Past it the burst goes on with the voice only.
         */
        const val VIDEO_BUDGET = 7_400_000L

        /** How long a press waits for the floor before it records a voice message instead. */
        const val GRANT_WAIT = 3_000L
        /** A Busy with my own floor: the start asked again this many times, [OWN_FLOOR_RETRY_MS] apart (growing). */
        const val OWN_FLOOR_RETRIES = 3
        const val OWN_FLOOR_RETRY_MS = 150L

        /** How long a new press's start waits for my last burst's floor to end. */
        const val PREVIOUS_END_WAIT = 3_000L
        /** How long a buffered push waits for its burst's key (its "clip start" message). */
        const val BUFFER_KEY_WAIT = 5_000
        /** A kept push told without its burst id is matched to the chat's newest only while it is this recent. */
        const val UNNAMED_BUFFER_MS = 10_000L

        /** A clip shorter than this that never went live isn't sent (a tap, not a message). */
        const val MIN_CLIP_MS = 400L

        /** How long Busy or a refusal shows on the button. */
        const val SHOW_REFUSAL = 2_500L
        /** How long a push whose words go as a text stays out of its chat after it ended, waiting for that text (Talk.wordsCome). */
        const val WORDS_WAIT_MS = 15_000L

        /** A burst whose start this phone didn't see plays by itself only when newer than this (the plan's 30 s). */
        const val PLAY_IF_NEWER = 30_000L

        /** How long a burst is remembered for its segments and key to meet. */
        const val KEEP_BURST = 120_000L

        /** How long after ENDED the last segment may still come forwarded, before the server's copy is read. */
        const val END_GRACE = 1_500L

        /** How long a phone in the room waits at a STARTED for the talker's live audio before it plays the clip. */
        const val LIVE_WAIT = 400L

        /** Pushes in one chat this close together share one echo catch (short pushes add up). */
        const val ECHO_KEEP_MS = 2 * 60_000L

        /** Android's mute report on a player comes a moment after its sound starts: HEARING waits this long (ms). */
        const val MUTE_SETTLE = 300L

        /**
         * How long a burst whose talker is in the room, with neither their voice nor a clip segment here yet, is waited
         * for before it is given up on: the longest a floor lasts.
         */
        const val LIVE_OR_CLIP_WAIT = 60_000L

        /** How many segments past the next one to play mean some were missed. */
        const val GAP = 2

        /** At most this many segments wait for a key (a minute and a half of audio). */
        const val MAX_BUFFERED = 450

        fun validId(id: String): Boolean = id.length == 32 && id.all { it in '0'..'9' || it in 'a'..'f' }

        @Suppress("unused")
        private val refusals = listOf(SendStatus.NOT_PAIRED, SendStatus.BLOCKED, SendStatus.NOT_MEMBER, SendStatus.UNKNOWN_USER, SendStatus.INVALID)
    }
}

internal fun concat(parts: List<ByteArray>): ByteArray {
    val out = ByteArray(parts.sumOf { it.size })
    var at = 0
    for (p in parts) {
        p.copyInto(out, at)
        at += p.size
    }
    return out
}
