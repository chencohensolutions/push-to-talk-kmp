package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.Hear
import com.chencohen.ptt.talk.HeardStatus
import com.chencohen.ptt.talk.HungUp
import com.chencohen.ptt.talk.NowPlaying
import com.chencohen.ptt.talk.OwnTalk
import com.chencohen.ptt.talk.TalkPhase
import com.chencohen.ptt.talk.TalkUiState
import com.chencohen.ptt.talk.Talker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The live view (refactor step 1): given Talk's state, what every screen shows as live. Each of the bugs that came
 * from a screen's own copy of a rule is a case here.
 */
class LiveViewTest {
    private val me = LiveMe("hen", 1)
    private fun inputs(now: Long, arriving: Set<String> = emptySet(), video: Set<String> = emptySet(), hears: Map<String, Hear> = emptyMap()) =
        LiveInputs(me, now, arriving, clipIsVideo = { _, clip -> clip in video }, hears = { hears })
    private fun view(talk: TalkUiState, now: Long = 0L, arriving: Set<String> = emptySet(), video: Set<String> = emptySet()) =
        LiveView.of(talk, inputs(now, arriving, video))

    private fun bot(clip: String, since: Long, handsFree: Boolean = false, urgent: Boolean = false) =
        Talker("testbot", 1, clip, since, handsFree = handsFree, handsFreeSince = if (handsFree) since else 0L, urgent = urgent)

    @Test
    fun bothHandsFreeWithMyRenewalNewest() {
        // 2026-11-29, hen: "when both are hands-free in the chat and I exit the app to the home screen, I see only me in
        // the floating pill": my renewal was the chat's newest talker, and theirs went unseen.
        val theirs = bot("b1", 1_000, handsFree = true)
        val mine = Talker("hen", 1, "m2", 56_000, handsFree = true, handsFreeSince = 2_000)
        val talk = TalkUiState(
            talking = mapOf("testbot" to listOf(theirs, mine)),
            own = OwnTalk("testbot", "m2", TalkPhase.TALKING, 56_000),
            myHandsFreeSince = mapOf("testbot" to 2_000L),
            callSince = mapOf("testbot" to 1_000L),
        )
        val v = view(talk, now = 56_500)
        val chat = v.chat("testbot")
        assertEquals(listOf("b1"), chat.talkers.map { it.clip }, "theirs, never mine")
        assertEquals("testbot", chat.them?.user)
        assertEquals(56_000L, chat.mine?.startedAt)
        assertTrue(chat.meHandsFree)
        assertEquals(1_000L, chat.callSince)
        assertEquals(BarButtons.Shown(BarButtons.Main.STOP_MINE, BarButtons.Silence.OFF), chat.bar)
        assertEquals(NowPlaying("testbot", "b1", "testbot", live = true), v.heard, "the notification and the floating window follow theirs")
        assertEquals(mapOf("testbot" to 1_000L), v.live)
        // Stopped mine; she is still on the call: Push again, and End call with it.
        val stopped = talk.copy(own = null, myHandsFreeSince = emptyMap(), talking = mapOf("testbot" to listOf(theirs)))
        assertEquals(BarButtons.Shown(BarButtons.Main.PUSH, BarButtons.Silence.OFF), view(stopped, now = 57_000).chat("testbot").bar)
    }

    @Test
    fun unmuteDuringTheirPush() {
        // 2026-11-29, hen: after Hang up then Unmute, testbot's push stayed marked dismissed, so leaving the app showed
        // no pill for him.
        val theirs = bot("b1", 1_000, handsFree = true)
        val muted = TalkUiState(talking = mapOf("testbot" to listOf(theirs)), dismissed = mapOf("testbot" to 300_000L), dismissedClips = setOf("b1"))
        val during = view(muted, now = 2_000).chat("testbot")
        assertTrue(during.muted)
        assertTrue(during.talkers.isEmpty(), "muted: nobody talking to me")
        assertEquals("b1", during.onScreen?.clip, "the open chat still shows them, silent")
        assertEquals(BarButtons.Silence.ON, during.bar.silence)
        assertNull(view(muted, now = 2_000).heard)
        // Unmuted (Talk.undismiss clears both): theirs shows at once, and the bar offers End call.
        val unmuted = muted.copy(dismissed = emptyMap(), dismissedClips = emptySet())
        val after = view(unmuted, now = 3_000).chat("testbot")
        assertFalse(after.muted)
        assertEquals(listOf("b1"), after.talkers.map { it.clip })
        assertEquals(BarButtons.Shown(BarButtons.Main.PUSH, BarButtons.Silence.OFF), after.bar)
        // Its clip left behind as dismissed (the old bug) would still hide it: the rule reads both.
        assertTrue(view(muted.copy(dismissed = emptyMap()), now = 3_000).chat("testbot").talkers.isEmpty())
        // The mute's five minutes end by themselves.
        assertFalse(view(muted.copy(dismissedClips = emptySet()), now = 300_001).chat("testbot").muted)
    }

    @Test
    fun aMutedChatsNewPush() {
        // 2026-11-29, hen: "I've silenced Sharon": each new push of hers showed as playing for a moment.
        val talk = TalkUiState(talking = mapOf("testbot" to listOf(bot("b2", 10_000))), dismissed = mapOf("testbot" to 300_000L))
        val v = view(talk, now = 10_000)
        assertTrue(v.chat("testbot").talkers.isEmpty())
        assertTrue(v.live.isEmpty() && v.order.isEmpty())
        assertNull(v.heard)
        assertEquals(BarButtons.Shown(BarButtons.Main.PUSH, BarButtons.Silence.ON), v.chat("testbot").bar)
        // An urgent one comes through.
        val urgent = talk.copy(talking = mapOf("testbot" to listOf(bot("b3", 11_000, urgent = true))))
        assertEquals("b3", view(urgent, now = 11_000).heard?.clip)
    }

    @Test
    fun twoChatsAndARenewal() {
        // 2026-11-29, S25 log: "Push talks to testbot2", then "testbot", then "testbot2" every 1 to 4 s: each hands-free
        // renewal counted as a new start.
        val target = TalkTarget()
        fun at(now: Long, vararg pushes: Pair<String, Long>): LiveView {
            val talk = TalkUiState(talking = pushes.associate { (chat, since) -> chat to listOf(Talker(chat, 1, "$chat@$since", since, handsFree = true, handsFreeSince = since)) })
            val base = view(talk, now)
            return base.with(target.runs(base.live, null, 0L, now))
        }
        val both = at(3_000, "testbot" to 0L, "testbot2" to 3_000L)
        assertEquals(listOf("testbot", "testbot2"), both.order)
        assertEquals("testbot2", both.target, "the latest to start")
        // Both go on (asked every moment); testbot renews: a moment's gap, then a new push at 55 200. Nothing moves.
        assertEquals("testbot2", at(54_800, "testbot" to 0L, "testbot2" to 3_000L).target)
        assertEquals("testbot2", at(55_000, "testbot2" to 3_000L).target)
        val renewed = at(55_200, "testbot" to 55_200L, "testbot2" to 3_000L)
        assertEquals(listOf("testbot", "testbot2"), renewed.order)
        assertEquals("testbot2", renewed.target)
        // Without the bar's memory the renewal would look like a new start.
        assertEquals("testbot", view(TalkUiState(talking = mapOf("testbot" to listOf(bot("x", 55_200)), "testbot2" to listOf(Talker("testbot2", 1, "y", 3_000))))).target)
        // A tap sticks while both are live; the chat I talk to in the bar wins.
        target.tap("testbot")
        assertEquals("testbot", at(56_000, "testbot" to 55_200L, "testbot2" to 3_000L).target)
        val base = view(TalkUiState(talking = mapOf("testbot2" to listOf(Talker("testbot2", 1, "y", 3_000)))), now = 57_000)
        val pinned = base.with(target.runs(base.liveWith("dana", 56_900), "dana", 56_900, 57_000))
        assertEquals("dana", pinned.target)
        assertEquals(listOf("testbot2", "dana"), pinned.order)
    }

    @Test
    fun myOtherPhoneTalkingInTheChat() {
        // P10: one to one, the chat's row read the newest talker, so my other phone pushing after them took their place.
        val theirs = bot("b1", 100)
        val otherPhone = Talker("hen", 2, "o1", 200)
        val thisPhone = Talker("hen", 1, "m1", 300)
        val talk = TalkUiState(talking = mapOf("testbot" to listOf(theirs, otherPhone, thisPhone)))
        val chat = view(talk, now = 400).chat("testbot")
        assertEquals(listOf("b1", "o1"), chat.talkers.map { it.clip }, "my other phone is someone too; this phone never")
        assertEquals("o1", chat.newest?.clip)
        assertEquals("testbot", chat.them?.user, "the chat shows them")
        assertEquals("testbot", chat.onScreen?.user)
        // Only my other phone: it is who the chat shows.
        val alone = view(TalkUiState(talking = mapOf("testbot" to listOf(otherPhone))), now = 400).chat("testbot")
        assertEquals("hen" to 2, alone.them?.let { it.user to it.device })
    }

    @Test
    fun hungUp() {
        // 2026-11-30, End call: she hung up; my hands-free here ended (Talk.takeHungUp); the call time waits out its grace.
        val talk = TalkUiState(hungUp = mapOf("testbot" to HungUp("testbot", 10_000)), callSince = mapOf("testbot" to 1_000L))
        val chat = view(talk, now = 10_500).chat("testbot")
        assertEquals(HungUp("testbot", 10_000), chat.hungUp)
        assertFalse(chat.meHandsFree)
        assertTrue(chat.talkers.isEmpty())
        assertEquals(BarButtons.NONE, chat.bar, "nobody live: Push")
        // A plain hold of hers within the grace still counts as the call (the chat's one call time).
        val holds = talk.copy(talking = mapOf("testbot" to listOf(bot("b9", 10_600))))
        assertTrue(HangUps.liveToMe(view(holds, now = 10_700).chat("testbot")), "a plain hold after the call: a Hang up")
        // Push and the Mute toggle.
        val later = holds.copy(callSince = emptyMap())
        assertEquals(BarButtons.Shown(BarButtons.Main.PUSH, BarButtons.Silence.OFF), view(later, now = 20_000).chat("testbot").bar)
        // Remembered, but nothing live: not among the view's chats.
        assertFalse("testbot" in view(talk.copy(callSince = emptyMap()), now = 20_000).chats)
    }

    @Test
    fun theirVideoIsThePicturesArrivingOrTheMessage() {
        // D4: "pictures arriving in the room, or the push's message says video", once.
        val talk = TalkUiState(talking = mapOf("testbot" to listOf(bot("b1", 0))))
        assertFalse(view(talk).chat("testbot").newest!!.video)
        assertTrue(view(talk, arriving = setOf("testbot.1")).chat("testbot").newest!!.video)
        assertTrue(view(talk, video = setOf("b1")).chat("testbot").newest!!.video)
        assertTrue(view(talk, arriving = setOf("testbot.1")).heard!!.video)
    }

    @Test
    fun whoCantHearMe() {
        // D12: what they told of my push, else what their phone says; a mute of theirs counts.
        val own = OwnTalk("g", "m1", TalkPhase.TALKING, 0)
        val talk = TalkUiState(
            own = own,
            heard = mapOf("m1" to mapOf("dana" to HeardStatus.SAVED_DND, "noa" to HeardStatus.HEARD_URGENT_DND)),
            dismissedBy = mapOf("g" to mapOf("avi" to 60_000L)),
        )
        val hears = mapOf("dana" to Hear.OK, "noa" to Hear.DND, "avi" to Hear.OK, "eli" to Hear.SILENT, "gil" to Hear.OFFLINE)
        val chat = ChatLive.of("g", talk, inputs(1_000, hears = hears))
        assertEquals(setOf("dana", "avi", "eli"), chat.cantHear.toSet(), "noa told she heard it; offline gets it later")
        assertEquals(mapOf("avi" to 60_000L), chat.mutedBy)
        // Avi's mute over: he can again.
        assertEquals(setOf("dana", "eli"), ChatLive.of("g", talk, inputs(60_001, hears = hears)).cantHear.toSet())
    }

    @Test
    fun stopSendingInPushsPlaceAndSilenceAlwaysBeside() {
        // 2026-12-01, hen: "add silent button near the record button so i can silent even when he didn't send audio".
        val idle = BarButtons.decide(meHandsFree = false, muted = false)
        assertEquals(BarButtons.NONE, idle)
        assertEquals(BarButtons.Silence.OFF, idle.silence, "there with nobody live")
        assertEquals(BarButtons.Press.SEND, idle.press)
        val silenced = BarButtons.decide(meHandsFree = false, muted = true)
        assertTrue(silenced.pushSilenced)
        assertEquals(BarButtons.Press.UNSILENCE, silenced.press, "the grey Push only turns it off")
        val sending = BarButtons.decide(meHandsFree = true, muted = true)
        assertEquals(BarButtons.Shown(BarButtons.Main.STOP_MINE, BarButtons.Silence.ON), sending)
        assertFalse(sending.pushSilenced)
        assertEquals(BarButtons.Press.SEND, sending.press)
        // A chat with nothing live at all: Silence as its mute says.
        val muted = view(TalkUiState(dismissed = mapOf("dana" to 300_000L)), now = 1_000).chat("dana")
        assertTrue(muted.bar.pushSilenced)
        assertEquals(BarButtons.NONE, view(TalkUiState(dismissed = mapOf("dana" to 300_000L)), now = 300_001).chat("dana").bar, "over after its time")
    }

    private fun held(user: String, clip: String, since: Long) = Talker(user, 1, clip, since)
    private fun free(user: String, clip: String, since: Long) = Talker(user, 1, clip, since, handsFree = true, handsFreeSince = since)

    @Test
    fun aHangUpForEveryChatLiveToMeInTheOrderTheyCame() {
        val list = HangUps()
        val one = TalkUiState(talking = mapOf("testbot2" to listOf(held("testbot2", "a", 1_000))))
        assertEquals(listOf(HangUp("testbot2", "testbot2")), list.update(view(one, now = 1_000), 1_000), "a held push counts")
        val two = TalkUiState(talking = one.talking + ("group:bots" to listOf(free("testbot", "b", 2_000))))
        assertEquals(listOf(HangUp("testbot2", "testbot2"), HangUp("group:bots", "testbot")), list.update(view(two, now = 2_000), 2_000))
        // The first lets go: gone at once (it was only held), the other stays.
        val after = TalkUiState(talking = mapOf("group:bots" to two.talking.getValue("group:bots")))
        assertEquals(listOf(HangUp("group:bots", "testbot")), list.update(view(after, now = 2_500), 2_500))
        assertNull(list.until)
    }

    @Test
    fun aHandsFreeHangUpStaysThroughARenewalsGap() {
        val list = HangUps()
        val on = TalkUiState(talking = mapOf("testbot" to listOf(free("testbot", "a", 1_000))))
        list.update(view(on, now = 1_000), 1_000)
        assertEquals(listOf(HangUp("testbot", "testbot")), list.update(view(TalkUiState(), now = 3_000), 3_000))
        assertEquals(1_000 + LiveRun.GAP_MS, list.until)
        assertEquals(emptyList(), list.update(view(TalkUiState(), now = 6_000), 6_000))
        assertNull(list.until)
    }

    @Test
    fun noHangUpAfterMineMutedOrWithoutThem() {
        val talking = mapOf("testbot" to listOf(free("testbot", "a", 1_000)))
        val list = HangUps()
        list.update(view(TalkUiState(talking = talking), now = 1_000), 1_000)
        // I hung up: gone at once, though they are still listed until their side hears of it.
        val mineEnded = TalkUiState(talking = talking, hungUp = mapOf("testbot" to HungUp("", 2_000)))
        assertEquals(emptyList(), list.update(view(mineEnded, now = 2_000), 2_000))
        // Their next push after that shows it again.
        val next = mineEnded.copy(talking = mapOf("testbot" to listOf(held("testbot", "b", 3_000))))
        assertEquals(1, list.update(view(next, now = 3_000), 3_000).size)
        // Muted: none, not held over a gap either.
        list.update(view(TalkUiState(talking = talking), now = 4_000), 4_000)
        val muted = TalkUiState(talking = talking, dismissed = mapOf("testbot" to 300_000L), dismissedClips = setOf("a"))
        assertEquals(emptyList(), list.update(view(muted, now = 4_500), 4_500))
        // My own hands-free with nobody else there: none.
        val alone = TalkUiState(own = OwnTalk("dana", "m", TalkPhase.TALKING, 1_000), myHandsFreeSince = mapOf("dana" to 1_000L), callSince = mapOf("dana" to 1_000L))
        assertEquals(emptyList(), HangUps().update(view(alone, now = 5_000), 5_000))
    }

    @Test
    fun theDrawerHasAHangUpForMyHandsFreeAlone() {
        // 2026-12-20, hen on the drawer with only their own hands-free: "there should be a way to end the call".
        val alone = TalkUiState(own = OwnTalk("dana", "m", TalkPhase.TALKING, 1_000), myHandsFreeSince = mapOf("dana" to 1_000L), callSince = mapOf("dana" to 1_000L))
        val chat = view(alone, now = 5_000).chat("dana")
        assertTrue(HangUps.mineAlone(chat))
        assertEquals(listOf(HangUp("dana", "dana")), HangUps.inDrawer(emptyList(), chat), "the drawer adds it")
        assertEquals(emptyList(), HangUps().update(view(alone, now = 5_000), 5_000), "the chat's own rule is unchanged")
        // Someone else live there: their Hang up as before, not a second one.
        val withThem = alone.copy(talking = mapOf("dana" to listOf(free("dana", "a", 2_000))))
        val them = view(withThem, now = 5_000).chat("dana")
        assertFalse(HangUps.mineAlone(them))
        val list = HangUps().update(view(withThem, now = 5_000), 5_000)
        assertEquals(list, HangUps.inDrawer(list, them))
        // Nothing of mine live, or only a held press: none added.
        assertEquals(emptyList(), HangUps.inDrawer(emptyList(), view(TalkUiState(), now = 5_000).chat("dana")))
        val held = TalkUiState(own = OwnTalk("dana", "m", TalkPhase.TALKING, 1_000))
        assertFalse(HangUps.mineAlone(view(held, now = 5_000).chat("dana")))
        // I hung up on it: gone; a new run after that hang up has it again.
        assertFalse(HangUps.mineAlone(view(alone.copy(hungUp = mapOf("dana" to HungUp("", 2_000))), now = 5_000).chat("dana")))
        val again = alone.copy(myHandsFreeSince = mapOf("dana" to 3_000L), hungUp = mapOf("dana" to HungUp("", 2_000)))
        assertTrue(HangUps.mineAlone(view(again, now = 5_000).chat("dana")))
    }

    @Test
    fun theOtherChatsPillsInAChatsRow() {
        // 2026-11-30, hen ("C as drawn"): in the chat I'm in, a smaller pill per other chat I still hear: a group where
        // my hands-free waits (paused), a chat where someone talks to me; with who's live there and its call time.
        val group = "group:bots"
        val talk = TalkUiState(
            talking = mapOf("testbot2" to listOf(Talker("testbot2", 1, "c1", 3_000)), group to listOf(Talker("testbot", 1, "g1", 1_000, handsFree = true, handsFreeSince = 1_000))),
            runs = mapOf(
                group to MyRun(group, PushState.PAUSED, PushMode.HANDS_FREE_VOICE, false, 900, 900, false),
                "testbot" to MyRun("testbot", PushState.LIVE, PushMode.HELD, false, 4_000, 0, false),
            ),
            callSince = mapOf(group to 900L),
        )
        val v = view(talk, now = 5_000)
        val inBot = OtherChatPills.inChat(v, "testbot")
        assertEquals(listOf(group, "testbot2"), inBot.map { it.chat }, "in the order they started")
        assertEquals(OtherChatPill(group, listOf("testbot"), 900L, call = true, paused = true, rings = listOf(FaceRing.OWN_COLOUR)), inBot[0])
        assertEquals(OtherChatPill("testbot2", listOf("testbot2"), 3_000L, call = false, paused = false, rings = listOf(FaceRing.OWN_COLOUR)), inBot[1])
        // From the group: my push live in testbot shows my face there; this chat's own never shows.
        val inGroup = OtherChatPills.inChat(v, group)
        assertEquals(listOf("testbot2", "testbot"), inGroup.map { it.chat })
        assertEquals(listOf(""), inGroup.single { it.chat == "testbot" }.faces)
        // Nothing live elsewhere: none.
        assertTrue(OtherChatPills.inChat(view(TalkUiState(talking = mapOf("testbot" to listOf(bot("b1", 1_000))))), "testbot").isEmpty())
    }

    @Test
    fun theChosenChatNeverShowsTwiceInTheRow() {
        // 2026-11-29, S25 log: "chat:testbot2 voice, chat:testbot voice, theirs voice" for two chats.
        assertEquals(listOf("testbot2"), OtherChatPills.of(listOf("testbot", "testbot2"), rowChat = "testbot", theirShown = "testbot", floating = listOf("testbot", "testbot2")) { false })
        // Mid-switch: the row is testbot2's now, testbot's pill still "theirs" going up.
        assertEquals(emptyList<String>(), OtherChatPills.of(listOf("testbot", "testbot2"), rowChat = "testbot2", theirShown = "testbot", floating = listOf("testbot", "testbot2")) { false })
        // A steady order, whoever renewed last.
        assertEquals(listOf("a", "b"), OtherChatPills.of(listOf("b", "a", "c"), rowChat = "c", theirShown = null, floating = listOf("a", "b", "c")) { false })
    }

    @Test
    fun onlyChatsTheFloatingRowHoldsAndNeverTheCallsChat() {
        // 2026-12-14, hen's S25 ("why i see the old face in addition to the call pill"): the app in front, no bar, the
        // floating row empty: the hands-free chat live to me is no "other chat" of the row.
        assertEquals(emptyList<String>(), OtherChatPills.of(listOf("sharon"), rowChat = null, theirShown = null, floating = emptyList()) { false })
        // Floating, a chat the call draws (hands-free, or a voice push: CallOfLive.onTop) has no old pill either.
        assertEquals(listOf("dana"), OtherChatPills.of(listOf("sharon", "dana"), rowChat = null, theirShown = null, floating = listOf("sharon", "dana")) { it == "sharon" })
    }

    @Test
    fun theTalkButtonsLine() {
        fun line(talk: TalkUiState) = TalkLine.of("testbot", talk, inputs(0))
        assertEquals(TalkLine.None, line(TalkUiState()))
        assertEquals(TalkLine.None, line(TalkUiState(own = OwnTalk("testbot", "", TalkPhase.REQUESTING, 0))), "connecting: no words")
        assertEquals(TalkLine.Live, line(TalkUiState(own = OwnTalk("testbot", "m", TalkPhase.TALKING, 0))))
        assertEquals(TalkLine.Busy("dana"), line(TalkUiState(own = OwnTalk("testbot", "m", TalkPhase.BUSY, 0, busyWith = "dana"))))
        assertEquals(TalkLine.NoMic, line(TalkUiState(own = OwnTalk("testbot", "m", TalkPhase.REFUSED, 0, refusal = OwnTalk.MIC))))
        val both = TalkUiState(talking = mapOf("testbot" to listOf(bot("b", 0), Talker("hen", 2, "o", 10))))
        assertEquals(TalkLine.Someone("testbot"), line(both), "them, not my other phone (P10)")
        assertEquals(TalkLine.OtherPhone, line(TalkUiState(talking = mapOf("testbot" to listOf(Talker("hen", 2, "o", 10))))))
    }

    @Test
    fun aFacesOneRingIsDashedGreyOnlyWhileTheyCantHearMe() {
        // 2026-11-30, hen: one ring per face, their colour (glowing while they talk); dashed grey while they can't hear me.
        val talk = TalkUiState(talking = mapOf("testbot" to listOf(bot("b1", 1_000, handsFree = true))))
        val hears = { h: Hear -> ChatLive.of("testbot", talk, inputs(2_000, hears = mapOf("testbot" to h))) }
        assertEquals(FaceRing.OWN_COLOUR, hears(Hear.OK).ringOf("testbot"), "talking and hearing: their colour")
        assertEquals(FaceRing.OWN_COLOUR, hears(Hear.UNKNOWN).ringOf("testbot"), "nobody says: as before")
        assertEquals(FaceRing.OWN_COLOUR, hears(Hear.OFFLINE).ringOf("testbot"), "offline gets it later, not 'can't hear'")
        for (h in listOf(Hear.DND, Hear.SILENT, Hear.IN_CALL, Hear.DISMISSED)) {
            assertEquals(FaceRing.CANT_HEAR, hears(h).ringOf("testbot"), "$h: dashed grey")
        }
        assertEquals(FaceRing.OWN_COLOUR, hears(Hear.DND).ringOf(""), "mine is always my colour")
        // A mute of theirs on my pushes here counts, whatever their phone says.
        val muted = talk.copy(dismissedBy = mapOf("testbot" to mapOf("testbot" to 99_000L)))
        assertEquals(FaceRing.CANT_HEAR, ChatLive.of("testbot", muted, inputs(2_000, hears = mapOf("testbot" to Hear.OK))).ringOf("testbot"))
        // What they told of my push now wins over their phone's state: saved there, dashed; heard, their colour.
        val pushing = talk.copy(
            own = OwnTalk("testbot", "m1", TalkPhase.TALKING, 1_500),
            heard = mapOf("m1" to mapOf("testbot" to HeardStatus.SAVED_DND)),
        )
        assertEquals(FaceRing.CANT_HEAR, ChatLive.of("testbot", pushing, inputs(2_000, hears = mapOf("testbot" to Hear.OK))).ringOf("testbot"))
        val heard = pushing.copy(heard = mapOf("m1" to mapOf("testbot" to HeardStatus.HEARING)))
        assertEquals(FaceRing.OWN_COLOUR, ChatLive.of("testbot", heard, inputs(2_000, hears = mapOf("testbot" to Hear.DND))).ringOf("testbot"))
    }

    @Test
    fun pushsRingAndMyFacesHeardRingFollowTheRoomAndWhatTheirPhonesTold() {
        // 2026-11-30, hen: before pressing, a grey dashed ring until I'm in the room; the grey bell when someone can't hear.
        fun live(talk: TalkUiState, hear: Hear = Hear.OK, room: String? = null, present: Set<String> = setOf("testbot")) =
            ChatLive.of("testbot", talk, LiveInputs(LiveMe("hen", 1), 2_000, hears = { mapOf("testbot" to hear) }, room = room, present = present))
        assertEquals(PushRing.OUT_OF_ROOM, live(TalkUiState()).pushRing)
        assertEquals(PushRing.OUT_OF_ROOM, live(TalkUiState(), room = "dana").pushRing, "another chat's room")
        assertEquals(PushRing.IN_ROOM, live(TalkUiState(), room = "testbot").pushRing)
        assertEquals(PushRing.CANT_HEAR, live(TalkUiState(), Hear.DND, room = "testbot").pushRing)
        // 2026-12-08, hen: no dashes only when both of us are in the room; I alone there (or with only my other phone)
        // keeps the dashes.
        assertEquals(PushRing.OUT_OF_ROOM, live(TalkUiState(), room = "testbot", present = emptySet()).pushRing, "the other isn't there")
        assertEquals(PushRing.OUT_OF_ROOM, live(TalkUiState(), room = "testbot", present = setOf("hen")).pushRing, "only my other phone")
        assertEquals(1f, PushRing.IN_ROOM.cover)
        assertEquals(0f, PushRing.OUT_OF_ROOM.cover)
        // Push's one size, the Mute button's (Stop sending, in its place), on every surface: 60 dp (2026-11-30, hen
        // on the S25: "the push button should be the size as the mute button, across all app"). The red is the whole
        // of it in the room, inside the ring (2 dp) and its gap (3 dp) out of it, and never bigger.
        assertEquals(60, PushRing.SIZE_DP)
        assertEquals(60f, PushRing.red(PushRing.IN_ROOM.cover))
        assertEquals(50f, PushRing.red(PushRing.OUT_OF_ROOM.cover))
        assertEquals(55f, PushRing.red(0.5f))
        assertEquals(60f, PushRing.red(2f), "never past Mute's size")
        assertEquals(1f, PushRing.redShare(PushRing.IN_ROOM.cover))
        assertEquals(50f / 60f, PushRing.redShare(PushRing.OUT_OF_ROOM.cover))
        // While I hold Push: my face waits (grey dashes) until their phone says it plays my voice; then the buzz, once.
        val pushing = TalkUiState(own = OwnTalk("testbot", "m1", TalkPhase.TALKING, 1_500))
        assertEquals(HeardFace.WAITING, live(pushing).heardMe)
        assertNull(live(pushing).heardBuzz)
        val playing = live(pushing.copy(heard = mapOf("m1" to mapOf("testbot" to HeardStatus.HEARING))))
        assertEquals(HeardFace.PLAYING, playing.heardMe)
        assertEquals("m1", playing.heardBuzz)
        val saved = live(pushing.copy(heard = mapOf("m1" to mapOf("testbot" to HeardStatus.SAVED_ASLEEP))))
        assertEquals(HeardFace.WAITING, saved.heardMe, "saved is never playing")
        assertNull(saved.heardBuzz)
        // Still connecting (REQUESTING, no clip id yet): already waiting, grey dashes, and no buzz.
        val requesting = live(TalkUiState(own = OwnTalk("testbot", "", TalkPhase.REQUESTING, 1_500)))
        assertEquals(HeardFace.WAITING, requesting.heardMe)
        assertNull(requesting.heardBuzz)
        // Nothing of it with no push of mine.
        assertNull(live(TalkUiState()).heardMe)
        assertFalse(HeardFace.buzz("m1", playing.heardMe, buzzedFor = "m1"))
    }

    @Test
    fun inAGroupMyFaceIsHeardOnceEveryoneWhoCanHearPlaysIt() {
        val hears = mapOf("dana" to Hear.OK, "avi" to Hear.OK, "noa" to Hear.DND, "hen" to Hear.OK)
        fun live(told: Map<String, Int>) = ChatLive.of(
            "group:g", TalkUiState(own = OwnTalk("group:g", "m1", TalkPhase.TALKING, 1_500), heard = mapOf("m1" to told)),
            LiveInputs(LiveMe("hen", 1), 2_000, hears = { hears }),
        )
        assertEquals(HeardFace.WAITING, live(emptyMap()).heardMe)
        val one = live(mapOf("dana" to HeardStatus.HEARING))
        assertEquals(HeardFace.WAITING, one.heardMe, "one of the two who can hear")
        assertNull(one.heardBuzz)
        // Noa can't hear (Do Not Disturb): not waited for.
        val both = live(mapOf("dana" to HeardStatus.HEARING, "avi" to HeardStatus.HEARING))
        assertEquals(HeardFace.PLAYING, both.heardMe)
        assertEquals("m1", both.heardBuzz)
    }

    @Test
    fun aListenerInTheRoomHearsMeUntilTheirPhoneSaysItSavedMyPush() {
        // 2026-12-01, hen: "if i see her in room, she can hear me"; the room carries the exception.
        val pushing = TalkUiState(own = OwnTalk("testbot", "m1", TalkPhase.TALKING, 1_500))
        fun live(talk: TalkUiState, present: Set<String>, room: String? = "testbot") =
            ChatLive.of("testbot", talk, LiveInputs(LiveMe("hen", 1), 2_000, hears = { mapOf("testbot" to Hear.OK) }, room = room, present = present))
        val there = live(pushing, setOf("testbot"))
        assertEquals(HeardFace.PLAYING, there.heardMe, "solid by presence")
        assertNull(there.heardBuzz, "no buzz on every press in the room")
        assertTrue(there.unheardBy.isEmpty())
        assertEquals(HeardFace.WAITING, live(pushing, emptySet()).heardMe, "not in the room: as before")
        assertEquals(HeardFace.WAITING, live(pushing, setOf("testbot"), room = "dana").heardMe, "another chat's room")
        val told = live(pushing.copy(heard = mapOf("m1" to mapOf("testbot" to HeardStatus.HEARING))), emptySet())
        assertEquals(HeardFace.PLAYING, told.heardMe)
        assertEquals("m1", told.heardBuzz, "a told status buzzes")
        val saved = live(pushing.copy(heard = mapOf("m1" to mapOf("testbot" to HeardStatus.SAVED_ASLEEP))), setOf("testbot"))
        assertEquals(HeardFace.WAITING, saved.heardMe)
        assertEquals(setOf("testbot"), saved.unheardBy)
        assertEquals("m1", saved.cantHearBuzz)
        assertNull(saved.heardBuzz)
        assertTrue(live(TalkUiState(), setOf("testbot")).unheardBy.isEmpty(), "nothing while I don't hold Push")
    }

    @Test
    fun myFaceSaysTheyCantHearMeInTheRoomOrNotHeldOrHandsFree() {
        // 2026-12-28, hen: "why is there text behind the pill", then "B: No text, your face shows it".
        fun live(talk: TalkUiState, hear: Hear, chat: String = "testbot", more: Map<String, Hear> = emptyMap()) =
            ChatLive.of(chat, talk, LiveInputs(LiveMe("hen", 1), 2_000, hears = { mapOf("testbot" to hear) + more }))
        val held = TalkUiState(own = OwnTalk("testbot", "m1", TalkPhase.TALKING, 1_500))
        val silent = live(held, Hear.SILENT)
        assertTrue(silent.unheardBy.isEmpty(), "not in the room")
        assertEquals(mapOf("testbot" to Hear.SILENT), silent.unheard)
        assertTrue(silent.myRingDashed)
        assertEquals("m1", silent.cantHearBuzz)
        val free = held.copy(myHandsFreeSince = mapOf("testbot" to 1_500L))
        assertTrue(live(free, Hear.SILENT).myRingDashed, "hands-free too")
        assertNull(live(free, Hear.SILENT).cantHearBuzz, "no finger to buzz")
        assertTrue(!live(free, Hear.OK).myRingDashed)
        assertTrue(live(TalkUiState(), Hear.SILENT).unheard.isEmpty(), "nothing while I don't push")
        // What they told of this push comes before their phone's state.
        val told = held.copy(heard = mapOf("m1" to mapOf("testbot" to HeardStatus.SAVED_IN_CALL)))
        assertEquals(mapOf("testbot" to Hear.IN_CALL), live(told, Hear.OK).unheard)
        val asleep = held.copy(heard = mapOf("m1" to mapOf("testbot" to HeardStatus.SAVED_ASLEEP)))
        assertEquals(mapOf("testbot" to Hear.SILENT), live(asleep, Hear.OK).unheard)
        // A group: they are named, my ring is my own once those who can hear do.
        val group = TalkUiState(
            own = OwnTalk("#g", "m2", TalkPhase.TALKING, 1_500),
            heard = mapOf("m2" to mapOf("dana" to HeardStatus.HEARING)),
        )
        val some = live(group, Hear.DND, "#g", mapOf("dana" to Hear.OK))
        assertEquals(mapOf("testbot" to Hear.DND), some.unheard)
        assertTrue(!some.myRingDashed)
    }

    @Test
    fun myFaceStaysGreyDashesInTheRoomUntilMyMicrophoneIsSending() {
        // 2026-12-01, hen: "grey dashes circle until the microphone is on and livekit sending audio", prewarm on or off.
        val pushing = TalkUiState(own = OwnTalk("testbot", "m1", TalkPhase.TALKING, 1_500))
        fun live(sending: Boolean, told: Map<String, Int> = emptyMap(), room: String? = "testbot", micReady: Boolean = false) = ChatLive.of(
            "testbot", pushing.copy(heard = if (told.isEmpty()) emptyMap() else mapOf("m1" to told)),
            LiveInputs(LiveMe("hen", 1), 2_000, hears = { mapOf("testbot" to Hear.OK) }, room = room, present = setOf("testbot"), sending = sending, micReady = micReady),
        )
        val notYet = live(sending = false)
        assertEquals(HeardFace.WAITING, notYet.heardMe, "present, but not sending yet")
        assertNull(notYet.heardBuzz)
        assertEquals(HeardFace.WAITING, live(sending = false, told = mapOf("testbot" to HeardStatus.HEARING)).heardMe, "a told status waits too")
        assertNull(live(sending = false, told = mapOf("testbot" to HeardStatus.HEARING)).heardBuzz, "no buzz before sending")
        assertEquals(HeardFace.PLAYING, live(sending = true).heardMe, "sending and present")
        // Keep the microphone ready on: no waiting for the microphone, solid at once when they are in the room.
        assertEquals(HeardFace.PLAYING, live(sending = false, micReady = true).heardMe, "the microphone is ready from the press")
        assertEquals(HeardFace.WAITING, ChatLive.of(
            "testbot", pushing, LiveInputs(LiveMe("hen", 1), 2_000, hears = { mapOf("testbot" to Hear.OK) }, room = "testbot", present = emptySet(), sending = false, micReady = true),
        ).heardMe, "ready, but not in the room")
        assertEquals(HeardFace.PLAYING, live(sending = false, told = mapOf("testbot" to HeardStatus.HEARING), room = null).heardMe, "a push by its clip: no such moment")
    }

    @Test
    fun inAGroupMyFaceWaitsForAnAbsentMemberAndNamesWhoCantHear() {
        val hears = mapOf("dana" to Hear.OK, "avi" to Hear.OK, "noa" to Hear.DND, "hen" to Hear.OK)
        fun live(present: Set<String>) = ChatLive.of(
            "group:g", TalkUiState(own = OwnTalk("group:g", "m1", TalkPhase.TALKING, 1_500)),
            LiveInputs(LiveMe("hen", 1), 2_000, hears = { hears }, room = "group:g", present = present),
        )
        val oneAbsent = live(setOf("dana"))
        assertEquals(HeardFace.WAITING, oneAbsent.heardMe)
        assertTrue(oneAbsent.unheardBy.isEmpty(), "noa isn't in the room")
        val all = live(setOf("dana", "avi", "noa"))
        assertEquals(HeardFace.PLAYING, all.heardMe, "everyone who can hear is there")
        assertEquals(setOf("noa"), all.unheardBy, "noa is there but can't hear")
        assertEquals("m1", all.cantHearBuzz)
    }

    @Test
    fun anotherChatsPillCarriesEachFacesRing() {
        val talk = TalkUiState(
            talking = mapOf(
                "testbot" to listOf(bot("b1", 1_000)),
                "group:bots" to listOf(
                    Talker("testbot2", 1, "g1", 1_200, handsFree = true, handsFreeSince = 1_200),
                    Talker("testbot3", 1, "g2", 1_300),
                ),
            ),
        )
        val hears = { chat: String -> if (chat == "group:bots") mapOf("testbot2" to Hear.DND, "testbot3" to Hear.OK) else mapOf("testbot" to Hear.OK) }
        val v = LiveView.of(talk, LiveInputs(me, 2_000, hears = hears))
        val pill = OtherChatPills.inChat(v, "testbot").single()
        assertEquals(listOf("testbot2", "testbot3"), pill.faces)
        assertEquals(listOf(FaceRing.CANT_HEAR, FaceRing.OWN_COLOUR), pill.rings)
    }

    @Test
    fun aRoomCallIsItsChatsCall() {
        // Refactor step 6: the talk room's call is in Talk's state and read as ChatLive.call, never quiet.
        val call = RoomCall("testbot", since = 4_000, video = true, microphone = true, camera = false)
        val v = view(TalkUiState(roomCall = call), now = 10_000)
        assertEquals(call, v.chat("testbot").call)
        assertEquals("testbot", v.call?.chat)
        assertTrue("testbot" in v.chats, "a call alone keeps its chat in the view")
        assertNull(v.chat("dana").call)
        assertNull(view(TalkUiState(), now = 10_000).call)
    }
}
