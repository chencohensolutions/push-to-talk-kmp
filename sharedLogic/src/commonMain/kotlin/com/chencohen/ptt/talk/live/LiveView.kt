package com.chencohen.ptt.talk.live

import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.talk.CanHearRules
import com.chencohen.ptt.talk.HeardStatus
import com.chencohen.ptt.talk.Hear
import com.chencohen.ptt.talk.HungUp
import com.chencohen.ptt.talk.NowPlaying
import com.chencohen.ptt.talk.TalkPhase
import com.chencohen.ptt.talk.TalkUiState
import com.chencohen.ptt.talk.Talker

// The live view (2026-11-30, refactor step 1, hen: "clever layers sound good"): what every screen shows as live, worked
// out once from Talk's state and read by the notification, the widget, the floating window, the chat, the Talk tab
// and iOS. Read-only for now: a pure function of what it is given (LiveView.of), nothing in it sends or waits. Later
// steps move my push, the front and the rooms in (docs/design.md, "The live talk code's refactor").

/** This phone: its user and device number (a talker that is both is this phone's own push, never someone talking). */
data class LiveMe(val user: String, val device: Int)

/**
 * What the view is worked out from beside Talk's state: who this phone is and the clock ([me], [now]); whose pictures
 * are arriving through the room now ([arriving], "user.device": LiveTalkVideo on Android); whether a push's message
 * says video ([clipIsVideo], by chat and clip); whether this chat's push goes on video ([pushVideo], the chat's Voice
 * | Video); and whether each of a chat's people can hear a push now, as shown ([hears], by chat: user to Hear, this
 * user left out).
 */
class LiveInputs(
    val me: LiveMe,
    val now: Long,
    val arriving: Set<String> = emptySet(),
    val clipIsVideo: (chat: String, clip: String) -> Boolean = { _, _ -> false },
    val pushVideo: (chat: String) -> Boolean = { false },
    val hears: (chat: String) -> Map<String, Hear> = { emptyMap() },
    /**
     * The chat whose talk room this phone is in now, joined, with my microphone ready in it: a press goes live at once
     * (LiveState.pushReadyIn, the one answer); null: none. Push's ring reads it.
     */
    val room: String? = null,
    /** The users in the room named by [room] now (LiveState.present): who is there with me. Nothing outside it. */
    val present: Set<String> = emptySet(),
    /**
     * My microphone is live in the room named by [room] and its audio is going out (LiveState.sending). My face stays
     * grey dashes until then. Not asked outside that room (a push by its clip has no such moment).
     */
    val sending: Boolean = true,
    /**
     * "Keep the microphone ready" is on (TalkSettings.keepMicReady; 2026-12-01, hen: "remove the grey circle when mic
     * is ready, it is pointless"): the microphone is there from the press, so my face doesn't wait for [sending].
     */
    val micReady: Boolean = false,
) {
    /**
     * [t]'s push in [chat] is video: its pictures are arriving in the room, or its message says so (2026-11-25, hen: a
     * voice push turned video by the slide up, heard through the room, kept a voice pill until the pictures counted).
     * The one place for it (refactor step 1, D4: it was written out in six).
     */
    fun video(chat: String, t: Talker): Boolean =
        t.videoCarried || "${t.user}.${t.device}" in arriving || clipIsVideo(chat, t.clip)
}

/** Someone talking to me in a chat now: [identity] "user.device", their push's start and hands-free, on [video]. */
data class LiveTalker(
    val user: String,
    val device: Int,
    val clip: String,
    val since: Long,
    val handsFree: Boolean,
    /** When they went hands-free (this phone's clock; 0 while not), kept across their renewals (Talker.handsFreeSince). */
    val handsFreeSince: Long,
    val urgent: Boolean,
    val video: Boolean,
    /** Their push is a whisper (2026-12-16, hen; its clip start's level, 0 not): their pill says "Hen · whisper". */
    val whisper: Int = 0,
) {
    val identity: String get() = "$user.$device"

    /** Their push as it plays from the room, for what shows a NowPlaying (the notification, the floating window). */
    fun heard(chat: String): NowPlaying = NowPlaying(chat, clip, user, live = true, video = video)
}

/**
 * My push in a chat now, held or hands-free (refactor step 2: its run, PushRuns, with what Talk says of its burst):
 * [state] (connecting, live, or between two bursts of the run: still live), [mode], [urgent], [since] (the run's start:
 * kept through its renewals and the switch to video), [handsFreeSince] (0 while held), [video]. [clip], [phase] and
 * [startedAt] are its burst's now ("", null and the run's start between two).
 */
data class MyPush(
    val clip: String,
    val phase: TalkPhase?,
    val startedAt: Long,
    val urgent: Boolean,
    val state: PushState,
    val mode: PushMode,
    val since: Long,
    val handsFreeSince: Long,
    /** It goes on video (the press's own, or the slide up's hands-free video). */
    val video: Boolean,
) {
    /** Pressed before the chat's room could take it: shown connecting, without words; never live. */
    val connecting: Boolean get() = state == PushState.CONNECTING

    /** Its voice is going out (or about to, the floor asked, or between two bursts of the run): shown live. */
    val live: Boolean get() = !connecting

    val handsFree: Boolean get() = mode != PushMode.HELD

    /**
     * My VOICE pill shows hands-free, with its call clock: not for a push locked on video, whose pill waits for the
     * camera's first picture. Its clock comes only with the video, in the one move that opens it (2026-12-01, hen: "the
     * timer is added to the pill first and only then the video enters"; both at once).
     */
    val clockOnVoicePill: Boolean get() = handsFree && !connecting && mode != PushMode.HANDS_FREE_VIDEO

    companion object {
        /** [run] (PushRuns) with Talk's own push in its chat ([own], pressed and not let go), else [own] alone. */
        fun of(run: MyRun?, own: com.chencohen.ptt.talk.OwnTalk?, videoSetting: Boolean): MyPush? {
            if (run != null && (run.state == PushState.PAUSED || run.state == PushState.REFUSED)) return null
            if (run == null && own == null) return null
            // As the run says (PushRuns follows its bursts on every change of Talk's state); a press of Talk's own with
            // no run (a test pressing Talk directly) as its burst says.
            val state = when {
                run != null -> run.state
                own!!.connecting -> PushState.CONNECTING
                else -> PushState.LIVE
            }
            val since = run?.since?.takeIf { it > 0 } ?: own?.takeIf { !it.connecting }?.startedAt ?: own?.startedAt ?: 0L
            return MyPush(
                clip = own?.clip.orEmpty(),
                phase = own?.phase,
                startedAt = own?.startedAt ?: since,
                urgent = run?.urgent == true || own?.urgent == true,
                state = state,
                mode = run?.mode ?: PushMode.HELD,
                since = since,
                handsFreeSince = run?.handsFreeSince ?: 0L,
                video = when {
                    run?.mode == PushMode.HANDS_FREE_VIDEO -> own == null || own.connecting || own.video
                    own != null && !own.connecting -> own.video || (run == null && videoSetting)
                    else -> run?.video ?: videoSetting
                },
            )
        }
    }
}

/**
 * One chat's live side now. [talkers]: everyone else talking to me here, in the order they started (the newest last),
 * never this phone's own push (my other phone's is someone talking to me: 2026-11-29, hen), and only those that show
 * ([TalkUiState.showsTalking]: none of a muted chat's but an urgent one, never a push saved for a mute); the rest of
 * those talking here are [silenced]. [mine]: my push here. [callSince]: the chat's call time (TalkUiState.callSince).
 */
data class ChatLive(
    val chat: String,
    val talkers: List<LiveTalker>,
    val silenced: List<LiveTalker>,
    /** A clip of this chat playing now (Talk's playing, or one playing beside it), anyone's. */
    val playing: NowPlaying?,
    val mine: MyPush?,
    /** My hands-free run here waits while my push in another chat has the microphone (PushRuns): not live here. */
    val paused: Boolean,
    /** Since when my push here goes on hands-free (TalkUiState.myHandsFreeSince), kept through its renewals; null: not. */
    val myHandsFreeSince: Long?,
    val callSince: Long?,
    /** I muted this chat (Talk.dismiss): until when; null when not, or no more. */
    val mutedUntil: Long?,
    /** Who muted my pushes here: user to until when, only those still on. */
    val mutedBy: Map<String, Long>,
    /** Who can't hear my push here now ([CanHearRules.cantHear]): Push's side target is then the Urgent bell. */
    val cantHear: List<String>,
    /** The last call end here (2026-11-30, End call): who hung up ("" this user) and when. */
    val hungUp: HungUp?,
    /** Who here said they really stopped their push, and when (TalkUiState.stoppedAt). */
    val stoppedAt: Map<String, Long> = emptyMap(),
    /** The floating bar's buttons for this chat ([BarButtons]). */
    val bar: BarButtons.Shown,
    /**
     * This chat's talk room turned into a call (both live became one), or null (refactor step 6: TalkUiState.roomCall,
     * Messaging's own before). Its screen is the call screen (RoomCallScreen); a room call is "on" (CallStage.ON).
     */
    val call: RoomCall?,
    private val myUser: String,
    /**
     * What each listener's phone told of my push here now ("user" to HeardStatus; empty with no push of mine): the
     * per-burst "their phone confirms playing" (2026-11-30, hen; HEARING is sent only when it really sounds).
     */
    val told: Map<String, Int> = emptyMap(),
    /**
     * Push before it is pressed (2026-11-30, hen; [PushRing]): both of us in this chat's room (a group: me and someone
     * else) or not, or someone can't hear.
     */
    val pushRing: PushRing = PushRing.OUT_OF_ROOM,
    /**
     * While I hold Push here (not hands-free), my own face's ring in my pill ([HeardFace]): WAITING (grey dashes) until
     * every one here who can hear has their phone playing it, then PLAYING. Null with no held push of mine.
     */
    val heardMe: HeardFace? = null,
    /**
     * My held push here once the other end plays it ([heardMe] PLAYING; one short buzz under the finger, once per
     * burst: a screen buzzes when this turns to a new burst); null before, and with no held push.
     */
    val heardBuzz: String? = null,
    /**
     * While I hold Push here: who can't hear it and it shows (2026-12-01, hen: "i want to be able to know if she is not
     * hearing me"): they who can't hear and are in the room with me (I'd otherwise take it that they hear), or told
     * me their phone saved the push (HeardStatus, through the room or by chat message). Empty otherwise; a screen
     * draws a small crossed speaker on my face.
     */
    val unheardBy: Set<String> = emptySet(),
    /**
     * While I push here, held or hands-free: everyone who can't hear it, in the room or not, and why
     * ([CanHearRules.why]; 2026-12-28, hen chose "B: No text, your face shows it"). Empty otherwise. In a one-to-one
     * chat my face in the call at the top wears a crossed bell; in a group each of them is a small face under it.
     */
    val unheard: Map<String, Hear> = emptyMap(),
    /**
     * My face's ring in the call at the top is grey dashes: my held push isn't heard yet ([heardMe] WAITING), or in a
     * one-to-one chat they can't hear me, hands-free too ([unheard]).
     */
    val myRingDashed: Boolean = false,
    /** My held push's clip once [unheard] has someone: one short rejecting buzz under the finger, once per burst. */
    val cantHearBuzz: String? = null,
    /** Her face's one circle in the merged floating bar, where her face is Push ([FaceCircle]). */
    val faceCircle: FaceCircle = FaceCircle.DASHES,
    /**
     * My push here is live (not connecting) and its audio really goes out: the merged card's rim lights in my colour
     * (hen 2026-12-02/03: that I send shows outside her face).
     */
    val sendingShown: Boolean = false,
) {

    val muted: Boolean get() = mutedUntil != null
    val meHandsFree: Boolean get() = myHandsFreeSince != null

    /** The newest of [talkers]. */
    val newest: LiveTalker? get() = talkers.lastOrNull()

    /**
     * Who the chat shows as "theirs": the newest talking here who isn't this user, else the newest (my other phone,
     * when only it talks). Before, the newest of all, so my other phone pushing after them took their place (P10).
     */
    val them: LiveTalker? get() = them(talkers)

    /**
     * The same for the chat on screen, with [silenced] ones too: a muted chat that is open shows its talker there,
     * silent, as it did (the report's question 5, dimmed or hidden, is open).
     */
    val onScreen: LiveTalker? get() = if (silenced.isEmpty()) them else them((talkers + silenced).sortedBy { it.since })

    /** Everyone talking here, [silenced] too, in the order they started. */
    val everyone: List<LiveTalker> get() = if (silenced.isEmpty()) talkers else (talkers + silenced).sortedBy { it.since }

    /**
     * I hung up here and nothing of theirs started since (Talk.endCall): what is still listed as talking is on its way
     * out, until their side hears of it.
     */
    val hungUpHere: Boolean get() = hungUp?.let { h -> h.by.isEmpty() && talkers.all { it.since <= h.at } } == true

    /** Someone else is live to me here: talking, or their clip playing live. */
    val othersLive: Boolean get() = talkers.isNotEmpty() || playing?.let { it.live && it.from != myUser } == true

    val othersHandsFree: Boolean get() = talkers.any { it.handsFree }

    /** Nothing live, muted or remembered here: the view leaves it out. */
    val quiet: Boolean
        get() = talkers.isEmpty() && silenced.isEmpty() && playing == null && mine == null && !paused && myHandsFreeSince == null &&
            callSince == null && mutedUntil == null && mutedBy.isEmpty() && call == null

    private fun them(list: List<LiveTalker>): LiveTalker? = list.lastOrNull { it.user != myUser } ?: list.lastOrNull()

    /** [user]'s face's one ring in this chat's pills ([FaceRing]): "" (mine) is always their own colour. */
    fun ringOf(user: String): FaceRing = FaceRing.of(user in cantHear)

    companion object {
        /** [chat]'s live side in [talk], as [inputs] see it. */
        fun of(chat: String, talk: TalkUiState, inputs: LiveInputs): ChatLive {
            val me = inputs.me
            val now = inputs.now
            val own = talk.own
            val all = talk.talking[chat].orEmpty()
                .filter { it.clip != own?.clip && !(it.user == me.user && it.device == me.device) }
                .sortedBy { it.since }
            val (shown, held) = all.partition { talk.showsTalking(chat, it, now) }
            fun live(t: Talker) = LiveTalker(t.user, t.device, t.clip, t.since, t.handsFree, t.handsFreeSince, t.urgent, inputs.video(chat, t), t.whisper)
            val talkers = shown.map(::live)
            val run = talk.runs[chat]
            val pressed = own?.takeIf { it.chat == chat && (it.phase == TalkPhase.TALKING || it.phase == TalkPhase.REQUESTING) }
            val mine = MyPush.of(run, pressed, inputs.pushVideo(chat))
            val myHandsFree = talk.myHandsFreeSince[chat]
            val mutedUntil = talk.dismissed[chat]?.takeIf { it > now }
            val mutedBy = talk.dismissedBy[chat].orEmpty().filterValues { it > now }
            val callSince = talk.callSince[chat]
            // Who can't hear my push (refactor step 1, D12: the floating bar, the chat's chips and side target, and the
            // slice each had their own): what they told of my push here, else what their phone says; a mute of theirs
            // counts as Hear.DISMISSED.
            val told = mine?.let { talk.heard[it.clip] }.orEmpty()
            val cantHear = inputs.hears(chat).mapNotNull { (u, hear) ->
                u.takeIf { CanHearRules.cantHear(if (u in mutedBy) Hear.DISMISSED else hear, told[u] ?: 0) }
            }
            val playing = talk.playing?.takeIf { it.chat == chat } ?: talk.alsoPlaying.firstOrNull { it.chat == chat }
            // My push held here (not hands-free), going out: my face's ring, heard by the other end or not, and the buzz.
            // While it still connects (REQUESTING) the clip id may be empty: the ring is already waiting, grey dashes.
            val heldPush = mine?.takeIf { myHandsFree == null && !it.handsFree }
            val heldClip = heldPush?.clip?.takeIf { it.isNotEmpty() }
            val present = if (inputs.room == chat) inputs.present else emptySet()
            val listeners = inputs.hears(chat).keys.filter { it != me.user && it !in cantHear }
            // In the room, grey dashes until my microphone is live there and sending (LiveState.sending).
            val sending = inputs.sending || inputs.micReady || inputs.room != chat
            val heardMe = heldPush?.let { if (sending) HeardFace.of(listeners, told, present) else HeardFace.WAITING }
            val unheardBy = if (heldPush == null) emptySet() else cantHear.filter { it in present || (told[it] ?: 0) in CanHearRules.SAVED }.toSet()
            val unheard = if (mine == null) emptyMap() else inputs.hears(chat).filterKeys { it in cantHear }
                .mapValues { (u, hear) -> CanHearRules.why(if (u in mutedBy) Hear.DISMISSED else hear, told[u] ?: 0) }
            val theirHandsFree = talkers.any { it.handsFree }
            // Her face's circle follows who the chat shows as theirs ([ChatLive.them]).
            val them = talkers.lastOrNull { it.user != me.user } ?: talkers.lastOrNull()
            val faceCircle = FaceCircle.of(
                cantHear = cantHear,
                them = them,
                bothInRoom = inputs.room == chat && present.any { it != me.user },
                connecting = mine?.connecting == true,
            )
            return ChatLive(
                chat = chat,
                talkers = talkers,
                silenced = held.map(::live),
                playing = playing,
                mine = mine,
                paused = run?.state == PushState.PAUSED,
                myHandsFreeSince = myHandsFree,
                callSince = callSince,
                mutedUntil = mutedUntil,
                mutedBy = mutedBy,
                cantHear = cantHear,
                hungUp = talk.hungUp[chat],
                stoppedAt = talk.stoppedAt[chat].orEmpty(),
                bar = BarButtons.decide(myHandsFree != null, mutedUntil != null),
                call = talk.roomCall?.takeIf { it.chat == chat },
                myUser = me.user,
                told = told,
                // In the room means both of us (2026-12-08, hen: "the push button should be without dashed grey circle
                // if both of us in the room"): I'm in this chat's room and someone else is there with me; in a group,
                // anyone else (a press then goes live to someone at once).
                pushRing = PushRing.of(inputs.room == chat && present.any { it != me.user }, cantHear.isNotEmpty()),
                heardMe = heardMe,
                // Solid by presence alone is no news: the buzz is for a phone that said it plays.
                heardBuzz = heldClip?.takeIf { HeardFace.buzz(it, heardMe.takeIf { listeners.all { u -> HeardStatus.heard(told[u] ?: 0) } }, buzzedFor = null) },
                unheardBy = unheardBy,
                unheard = unheard,
                myRingDashed = heardMe == HeardFace.WAITING || (unheard.isNotEmpty() && Group.idOf(chat) == null),
                cantHearBuzz = heldClip?.takeIf { unheard.isNotEmpty() },
                faceCircle = faceCircle,
                sendingShown = mine?.live == true && sending,
            )
        }
    }
}

/**
 * A face's one ring in a live pill (the chat's row, the Talk tab's, the floating window's; 2026-11-30, hen): normally
 * the person's own colour ([OWN_COLOUR], glowing while they talk, as the screen draws their voice); while they can't
 * hear me ([CANT_HEAR]: Do Not Disturb, silent, in a call, or they muted this chat; [ChatLive.cantHear]) that same ring
 * is dashed grey. The face isn't faded and there is no second ring; a screen morphs one into the other in place.
 */
enum class FaceRing {
    OWN_COLOUR,
    CANT_HEAR;

    companion object {
        fun of(cantHear: Boolean): FaceRing = if (cantHear) CANT_HEAR else OWN_COLOUR
    }
}

/**
 * Her face's one circle in the merged floating bar, where her face is Push (hen 2026-12-02/03; never two circles):
 * grey dashes while we aren't both in the room, none while we are and she is quiet, her colour while she talks (held:
 * glowing with her voice; hands-free: steady), and the can't-hear circle ([FaceRing.CANT_HEAR]) before all of those.
 */
enum class FaceCircle {
    DASHES,
    NONE,
    TALKING_HELD,
    TALKING_HANDS_FREE,
    CANT_HEAR;

    companion object {
        /**
         * [them]: who the chat shows as talking (null: nobody), asked about in [cantHear] (with nobody talking, anyone
         * there counts). [bothInRoom]: this chat's room is the one I'm in and someone else is there. [connecting]: my
         * push isn't live yet, so the room isn't either.
         */
        fun of(cantHear: List<String>, them: LiveTalker?, bothInRoom: Boolean, connecting: Boolean): FaceCircle = when {
            them?.let { it.user in cantHear } ?: cantHear.isNotEmpty() -> CANT_HEAR
            them?.handsFree == true -> TALKING_HANDS_FREE
            them != null -> TALKING_HELD
            bothInRoom && !connecting -> NONE
            else -> DASHES
        }
    }
}

/**
 * Which talk buttons show for a chat, the floating bar's and the chat's (and iOS's later; the screens only draw it):
 * - while I send hands-free, only a calm grey "stop my sending" (a crossed microphone) in Push's place (2026-11-30,
 *   hen: one button in place of Stop and Hang up, "the red button is alarming"; "the mute icon should be in the chat
 *   screen also, not a stop button");
 * - else Push;
 * - beside every Push, always, Silence (2026-12-01, hen: "add silent button near the record button so i can silent even
 *   when he didn't send audio"): this chat's 5-minute mute (Talk.dismiss), off or on. While it is on, Push shows
 *   silenced (grey, a crossed microphone) and a tap on either turns it off.
 * Hang up isn't the chat's own button: there is one beside Push for every chat live to me ([HangUps]).
 */
object BarButtons {
    enum class Main { PUSH, STOP_MINE }

    /** Silence beside Push: [OFF], [ON] (this chat is muted), or not there ([HIDDEN]: the lock view, its Dismiss). */
    enum class Silence { OFF, ON, HIDDEN }

    /** What a finger going down on Push does: a push as ever, or only the silence off (nothing is sent by it). */
    enum class Press { SEND, UNSILENCE }

    /**
     * What a tap on her face does in the merged floating bar (hen 2026-12-02/03): open or close the chat, stop my
     * hands-free sending, or turn the silence off.
     */
    enum class Tap { CHAT, STOP, UNSILENCE }

    /** Push or Stop sending in Push's place ([main]), and Silence ([silence]). */
    data class Shown(val main: Main, val silence: Silence) {
        val pushShown: Boolean get() = main == Main.PUSH
        val stopSendingShown: Boolean get() = main == Main.STOP_MINE

        /** Push as silenced: grey, a crossed microphone. */
        val pushSilenced: Boolean get() = main == Main.PUSH && silence == Silence.ON
        val press: Press get() = if (pushSilenced) Press.UNSILENCE else Press.SEND

        val tap: Tap get() = when {
            main == Main.STOP_MINE -> Tap.STOP
            silence == Silence.ON -> Tap.UNSILENCE
            else -> Tap.CHAT
        }
    }

    /** Stop sending's grey (no red), on every surface, as ARGB. */
    const val STOP_GREY: Int = 0xFF3A3940.toInt()

    /**
     * My live microphone in Push's place while I send hands-free (2026-12-09, hen chose "Teal microphone that stops"):
     * the library's teal, the colour of "live"; a tap stops my sending. It was Stop's calm grey with a crossed microphone.
     */
    const val LIVE_TEAL: Int = 0xFF1F5F5B.toInt()

    val NONE: Shown = Shown(Main.PUSH, Silence.OFF)

    /**
     * The merged floating bar's Hang up is always in its place, so nothing shifts: lit only while she is hands-free,
     * faint and deaf to touch otherwise.
     */
    fun hangLit(herHandsFree: Boolean): Boolean = herHandsFree

    fun decide(meHandsFree: Boolean, muted: Boolean): Shown =
        Shown(if (meHandsFree) Main.STOP_MINE else Main.PUSH, if (muted) Silence.ON else Silence.OFF)
}

/**
 * The other chats' pills in the floating window's row (2026-11-29, hen: the row shows every live chat): every chat
 * live to me but the row's own ([rowChat]) and the one whose pill is the row's "theirs" now or still going up
 * ([theirShown]), in a steady order (by name, not by whose push renewed last). The chosen chat never shows twice.
 *
 * Only chats the floating window shows now ([floating]: the chats of FloatingView.row), and never one the call draws
 * ([onCall]: CallOfLive.onTop). 2026-12-14, hen's S25: "why i see the old face in addition to the call pill": with
 * the app in front and no bar, the row took every chat live to me as "another chat", so the call's own chat came as
 * an old round pill at the top, over the app's call pill, and stayed over other apps after.
 */
object OtherChatPills {
    fun of(live: Collection<String>, rowChat: String?, theirShown: String?, floating: Collection<String>, onCall: (String) -> Boolean): List<String> =
        live.filter { it != rowChat && it != theirShown && it in floating && !onCall(it) }.distinct().sorted()

    /**
     * The other chats' small pills in [chat]'s own live row (2026-11-30, hen, "C as drawn"): one per other chat I'm
     * still hearing (someone live to me there, or my push live or paused there), beside this chat's pill and centred
     * with it, or alone at the top centre when this chat has nothing live. Each: the chat (its picture), the faces
     * of who's live there ([OtherChatPill.faces]: theirs by start, "" mine last while my push there is live) and that
     * chat's call time ([OtherChatPill.since]). A tap opens that chat. In the order they started ([LiveView.order]),
     * then the others by name, so a pill never jumps.
     */
    fun inChat(view: LiveView, chat: String): List<OtherChatPill> {
        val heard = view.chats.values.filter { c ->
            c.chat != chat && (c.talkers.isNotEmpty() || c.mine?.live == true || c.paused)
        }.associateBy { it.chat }
        val keys = view.order.filter { it in heard } + heard.keys.filter { it !in view.order }.sorted()
        return keys.map { k ->
            val c = heard.getValue(k)
            val faces = c.talkers.map { it.user }.distinct() + listOfNotNull("".takeIf { c.mine?.live == true })
            val since = c.callSince ?: c.talkers.minOfOrNull { it.since } ?: c.mine?.since?.takeIf { it > 0 } ?: 0L
            OtherChatPill(k, faces, since, call = c.callSince != null, paused = c.paused, rings = faces.map { c.ringOf(it) })
        }
    }
}

/**
 * Another chat's small pill in a chat's live row ([OtherChatPills.inChat]): [chat], whose [faces] are live there ("" is
 * mine), the time shown from [since] (its call time when [call]), and whether my hands-free there waits ([paused]).
 */
data class OtherChatPill(
    val chat: String,
    val faces: List<String>,
    val since: Long,
    val call: Boolean,
    val paused: Boolean,
    /** Each of [faces]' ring, in the same order ([ChatLive.ringOf]). */
    val rings: List<FaceRing>,
)

/**
 * What the floating bar remembers of the live chats beside the state (TalkTarget, kept by the floating window's store,
 * FloatingStore, since refactor step 3): each live chat's run start as first seen ([starts], kept through renewals), the face tapped ([tapped]), and
 * the chat I talk to there ([pinned], since [pinnedSince]: live there too, though Talk may not know it yet).
 */
data class LiveRuns(val starts: Map<String, Long>, val tapped: String?, val pinned: String?, val pinnedSince: Long) {
    companion object {
        val NONE = LiveRuns(emptyMap(), null, null, 0L)
    }
}

/**
 * Every chat's live side now ([chats]: those with anything live, muted or remembered; [chat] gives any), the chats
 * live to me with their newest push's start ([live], in Talk's order), those in the order they started ([order]: a run
 * of renewals is one start) and the one Push talks to away from a chat's own screen ([target]: the one I talk to,
 * else the face tapped while two or more are live, else the latest to start).
 */
class LiveView private constructor(
    private val talk: TalkUiState,
    private val inputs: LiveInputs,
    val chats: Map<String, ChatLive>,
    val live: Map<String, Long>,
    val order: List<String>,
    val target: String?,
) {
    /** The calls ended, by chat (TalkUiState.hungUp): a chat with nothing else live isn't among [chats]. */
    val hungUps: Map<String, HungUp> get() = talk.hungUp

    /** [chat]'s live side, quiet or not. */
    fun chat(chat: String): ChatLive = chats[chat] ?: ChatLive.of(chat, talk, inputs)

    /** The chat whose talk room is a call now ([ChatLive.call]), or null: at most one. */
    val call: ChatLive? get() = chats.values.firstOrNull { it.call != null }

    /**
     * Someone talking to me through the room now, as what plays (2026-11-25, hen: a push heard in the room never
     * "plays"): the first chat live to me, its newest talker. What the notification and the floating window follow.
     */
    val heard: NowPlaying? get() = live.keys.firstOrNull()?.let { c -> chats[c]?.newest?.heard(c) }

    /** The same view with what the floating bar remembers ([runs]): [order] and [target] by it. */
    fun with(runs: LiveRuns): LiveView {
        val (order, target) = pick(liveWith(runs.pinned, runs.pinnedSince), runs)
        return LiveView(talk, inputs, chats, live, order, target)
    }

    /** The chats live to me with the one I talk to in the floating bar ([pinned], since [pinnedSince]). */
    fun liveWith(pinned: String?, pinnedSince: Long): Map<String, Long> =
        pinned?.takeIf { it !in live }?.let { live + (it to pinnedSince) } ?: live

    companion object {
        /** The live view of [talk], as [inputs] see it, nothing remembered. */
        fun of(talk: TalkUiState, inputs: LiveInputs): LiveView {
            val keys = LinkedHashSet<String>()
            keys += talk.talking.keys
            talk.own?.chat?.let { keys += it }
            keys += talk.runs.keys
            keys += talk.myHandsFreeSince.keys
            keys += talk.callSince.keys
            keys += talk.dismissed.keys
            keys += talk.dismissedBy.keys
            talk.playing?.chat?.let { keys += it }
            talk.alsoPlaying.forEach { keys += it.chat }
            talk.roomCall?.chat?.let { keys += it }
            val chats = LinkedHashMap<String, ChatLive>()
            for (c in keys) ChatLive.of(c, talk, inputs).takeIf { !it.quiet }?.let { chats[c] = it }
            val live = LinkedHashMap<String, Long>()
            for (c in talk.talking.keys) chats[c]?.newest?.let { live[c] = it.since }
            return LiveView(talk, inputs, chats, live, emptyList(), null).with(LiveRuns.NONE)
        }

        /**
         * [live]'s chats in the order they started, and the one Push talks to: the pinned one, else the tapped one
         * while two or more are live, else the latest to start; each start as [runs] remembers it, else its push's.
         */
        internal fun pick(live: Map<String, Long>, runs: LiveRuns): Pair<List<String>, String?> {
            fun start(c: String) = runs.starts[c] ?: live.getValue(c)
            val target = when {
                live.isEmpty() -> null
                runs.pinned != null && runs.pinned in live -> runs.pinned
                runs.tapped != null && runs.tapped in live && live.size >= 2 -> runs.tapped
                else -> live.keys.maxByOrNull(::start)
            }
            return live.keys.sortedBy(::start) to target
        }
    }
}

/**
 * The floating bar's memory of the live chats (2026-11-29, hen, option 2: a face for each, the chosen one in a light
 * capsule): when each started talking, as first seen, kept through its renewals (2026-11-29, S25 log: the chosen chat
 * flapped every 1 to 4 s, each hands-free renewal counted as a new start), when it was last live (a renewal's gap of a
 * moment isn't its end), and the face tapped. [runs] hands it to the view ([LiveView.with]), which decides.
 */
class TalkTarget {
    private var tapped: String? = null
    private val started = HashMap<String, Long>()
    private val lastLive = HashMap<String, Long>()

    /** I tapped [chat]'s face: it is the chosen one while it is live with another. */
    fun tap(chat: String) {
        tapped = chat
    }

    /** What is remembered at [now] with [live] the chats live now (chat to when its current push started). */
    fun runs(live: Map<String, Long>, pinned: String?, pinnedSince: Long, now: Long): LiveRuns {
        // Gone for more than a renewal's gap: its run is over, a push after it is a new start.
        started.keys.filter { it !in live && now - (lastLive[it] ?: 0L) > LiveRun.GAP_MS }.forEach {
            started.remove(it)
            lastLive.remove(it)
        }
        for ((chat, since) in live) {
            if (chat !in started) started[chat] = since
            lastLive[chat] = now
        }
        // A tap sticks only while two or more are live, and only while its chat is.
        if (tapped != null && (tapped !in live || live.size < 2)) tapped = null
        return LiveRuns(started.toMap(), tapped, pinned, pinnedSince)
    }

    /** The live chats in the order they started (each one's start as first seen, kept through renewals). */
    fun order(live: Map<String, Long>, now: Long): List<String> = LiveView.pick(live, runs(live, null, 0L, now)).first

    /** The chosen chat among [live], [pinned] the chat I talk to now: as [LiveView.target]. */
    fun target(live: Map<String, Long>, pinned: String? = null, now: Long = 0L): String? =
        LiveView.pick(live, runs(live, pinned, 0L, now)).second

}
