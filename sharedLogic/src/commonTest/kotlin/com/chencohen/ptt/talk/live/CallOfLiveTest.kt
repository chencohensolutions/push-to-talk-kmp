package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.HungUp
import com.chencohen.ptt.talk.TalkUiState
import com.chencohen.ptt.talk.Talker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The hands-free call at the top of every screen from the live view (CallOfLive; 2026-12-09, hen). */
class CallOfLiveTest {
    private val me = LiveMe("hen", 1)
    private fun free(user: String, since: Long) = Talker(user, 1, "$user@$since", since, handsFree = true, handsFreeSince = since)
    private fun run(chat: String, mode: PushMode, since: Long) =
        MyRun(chat, PushState.LIVE, mode, urgent = false, since = since, handsFreeSince = if (mode == PushMode.HELD) 0 else since, video = mode == PushMode.HANDS_FREE_VIDEO)

    @Test
    fun theirHandsFreeAndMineAreTheCallTheirPushOnlyBeside() {
        val talk = TalkUiState(
            talking = mapOf("family" to listOf(free("dana", 1_000), Talker("avi", 1, "a", 3_000), free("noa", 2_000))),
            runs = mapOf("family" to run("family", PushMode.HANDS_FREE_VIDEO, 4_000)),
            myHandsFreeSince = mapOf("family" to 4_000L),
            callSince = mapOf("family" to 1_000L),
        )
        val live = ChatLive.of("family", talk, LiveInputs(me, 5_000))
        val plan = CallOfLive.plan(live)
        assertEquals(CallCard.Kind.CARD, plan.kind)
        assertEquals(listOf("dana", "noa", CallOfLive.ME), plan.tiles.map { it.user })
        assertEquals(listOf(false, false, true), plan.tiles.map { it.video })
        assertEquals(listOf("avi"), plan.pushers)
        assertEquals(1_000L, CallOfLive.since(live))
        assertEquals("family", CallOfLive.shown(LiveView.of(talk, LiveInputs(me, 5_000))))
    }

    @Test
    fun aPushStillPlayingAfterTheyStoppedIsAPillToo() {
        fun live(talk: TalkUiState) = CallOfLive.withPlaying(ChatLive.of("avi", talk, LiveInputs(me, 5_000)))
        val late = TalkUiState(playing = com.chencohen.ptt.talk.NowPlaying("avi", "a", "avi", live = true))
        assertEquals(listOf("avi"), CallOfLive.plan(live(late)).pushers)
        assertEquals(true, CallOfLive.onTop(live(late)))
        // Not a saved clip played again, nor what is left of one I silenced; someone talking is as they are.
        assertEquals(false, CallOfLive.onTop(live(TalkUiState(playing = late.playing!!.copy(live = false)))))
        assertEquals(false, CallOfLive.onTop(live(late.copy(dismissed = mapOf("avi" to 300_000L)))))
        val both = late.copy(talking = mapOf("avi" to listOf(Talker("avi", 1, "b", 4_000))))
        assertEquals(listOf("b"), live(both).talkers.map { it.clip })
    }

    @Test
    fun theCallShownIsMineElseTheEarliestElseOneAlone() {
        val onlyPush = TalkUiState(talking = mapOf("avi" to listOf(Talker("avi", 1, "a", 1_000))))
        // A push alone is the call's round pill on every screen, as in the UI lab (2026-12-09, hen).
        assertEquals("avi", CallOfLive.shown(LiveView.of(onlyPush, LiveInputs(me, 2_000))))
        // Not a push with its camera on: that is the chat's video box.
        val videoPush = TalkUiState(talking = mapOf("avi" to listOf(Talker("avi", 1, "a", 1_000))))
        assertNull(CallOfLive.shown(LiveView.of(videoPush, LiveInputs(me, 2_000, arriving = setOf("avi.1")))))
        val alone = TalkUiState(talking = mapOf("dana" to listOf(free("dana", 1_000))))
        assertEquals(CallCard.Kind.SOLO, CallOfLive.plan(LiveView.of(alone, LiveInputs(me, 2_000)).chat("dana")).kind)
        assertEquals("dana", CallOfLive.shown(LiveView.of(alone, LiveInputs(me, 2_000))))
        val mine = alone.copy(
            runs = mapOf("noa" to run("noa", PushMode.HANDS_FREE_VOICE, 1_500)),
            myHandsFreeSince = mapOf("noa" to 1_500L),
        )
        assertEquals("noa", CallOfLive.shown(LiveView.of(mine, LiveInputs(me, 2_000))))
    }

    @Test
    fun aHeldPushIsOneRoundPillAtTheTopNeverTheRowsToo() {
        // 2026-12-09, hen: "there is still the legacy chat pill sometimes": my held push drew the row's pill under the
        // call's own. Which one draws, state by state: the call at the top (onTop), else the chat's row.
        fun live(talk: TalkUiState, chat: String) = ChatLive.of(chat, talk, LiveInputs(me, 5_000))
        val nobody = TalkUiState()
        assertFalse(CallOfLive.onTop(live(nobody, "dana")), "nothing live: nothing")
        // Mine held, nobody hands-free: one round pill at the top, no clock (no tile, no call).
        val myHold = TalkUiState(runs = mapOf("dana" to run("dana", PushMode.HELD, 4_000)))
        assertTrue(CallOfLive.onTop(live(myHold, "dana")))
        assertEquals(CallCard.Kind.NONE, CallOfLive.plan(live(myHold, "dana")).kind)
        assertEquals(listOf(CallOfLive.ME), CallOfLive.plan(live(myHold, "dana")).pushers)
        // Theirs held: the same.
        val theirHold = TalkUiState(talking = mapOf("dana" to listOf(Talker("dana", 1, "d", 4_000))))
        assertTrue(CallOfLive.onTop(live(theirHold, "dana")))
        assertEquals(listOf("dana"), CallOfLive.plan(live(theirHold, "dana")).pushers)
        // Locked: the same person (the same key) is the hands-free pill with the clock now.
        val locked = TalkUiState(runs = mapOf("dana" to run("dana", PushMode.HANDS_FREE_VOICE, 4_000)), myHandsFreeSince = mapOf("dana" to 4_000L))
        assertEquals(CallCard.Kind.SOLO, CallOfLive.plan(live(locked, "dana")).kind)
        assertEquals(listOf(CallOfLive.ME), CallOfLive.plan(live(locked, "dana")).tiles.map { it.user })
        // Mine held while they are hands-free: the small pill beside their pill.
        val beside = TalkUiState(talking = mapOf("dana" to listOf(free("dana", 1_000))), runs = mapOf("dana" to run("dana", PushMode.HELD, 4_000)))
        assertTrue(CallOfLive.onTop(live(beside, "dana")))
        assertEquals(listOf("dana"), CallOfLive.plan(live(beside, "dana")).tiles.map { it.user })
        assertEquals(listOf(CallOfLive.ME), CallOfLive.plan(live(beside, "dana")).pushers)
        // A held push with its camera on (push-to-video) stays the row's video box.
        val myVideo = TalkUiState(runs = mapOf("dana" to MyRun("dana", PushState.LIVE, PushMode.HELD, urgent = false, since = 4_000, handsFreeSince = 0, video = true)))
        assertFalse(CallOfLive.onTop(live(myVideo, "dana")))
    }
}

class CallHoldTest {
    private fun p(user: String, way: CallCard.Way, mine: Boolean = false) = CallCard.Person(user, way, 1_000, mine)

    @Test
    fun theirRenewalsGapIsHeldMineAndHangUpsAreNot() {
        val hold = CallHold()
        hold.people(listOf(p("dana", CallCard.Way.VOICE), p("", CallCard.Way.VOICE, mine = true), p("avi", CallCard.Way.PUSH)), 10_000)
        // Between two of Dana's bursts: still in; my Stop and Avi's let go are at once.
        assertEquals(listOf("dana"), hold.people(emptyList(), 12_000).map { it.user })
        // Gone longer: out.
        assertEquals(emptyList(), hold.people(emptyList(), 18_500).map { it.user })
        hold.people(listOf(p("noa", CallCard.Way.VIDEO)), 30_000)
        // Noa hung up: out at once.
        assertEquals(emptyList(), hold.people(emptyList(), 30_500) { u -> if (u == "noa") 30_400L else null }.map { it.user })
    }
}

/** One rule for keeping the chat a call is drawn for through a renewal's gap (HomeApp and FloatingCall). */
class CallChatKeepTest {
    @Test
    fun aCallGoneForAGapStaysItsHoldUnlessItCantBeKept() {
        val keep = CallChatKeep()
        assertNull(keep.at(null, 0))
        assertEquals("dana", keep.at("dana", 1_000))
        assertFalse(keep.holding)
        // Gone a moment (a renewal's gap): still drawn, for the hold.
        assertEquals("dana", keep.at(null, 2_000))
        assertTrue(keep.holding)
        assertEquals("dana", keep.at(null, 2_000 + CallHold.HOLD_MS - 1))
        // Back before the hold ends: drawn again, the hold starting over next time.
        assertEquals("dana", keep.at("dana", 9_000))
        assertEquals("dana", keep.at(null, 10_000))
        assertEquals("dana", keep.at(null, 10_000 + CallHold.HOLD_MS - 1))
        // The hold over: gone, and stays gone.
        assertNull(keep.at(null, 10_000 + CallHold.HOLD_MS))
        assertNull(keep.at(null, 30_000))
        // Hung up (or no longer shown there): gone at once.
        keep.at("noa", 40_000)
        assertNull(keep.at(null, 40_500, keepable = { false }))
        // Another chat found: that one.
        keep.at("noa", 50_000)
        assertEquals("avi", keep.at("avi", 50_100))
    }

    @Test
    fun myOwnHangUpOrStopIsNeverHeld() {
        // 2026-12-09: full screen (and the call at the top) closes at once when I hang up; the hold only rides over
        // someone else's gap.
        val me = LiveMe("hen", 1)
        fun free(user: String) = Talker(user, 1, "$user@1", 1_000, handsFree = true, handsFreeSince = 1_000)
        val both = TalkUiState(
            talking = mapOf("dana" to listOf(free("dana"))),
            runs = mapOf("dana" to MyRun("dana", PushState.LIVE, PushMode.HANDS_FREE_VOICE, urgent = false, since = 1_000, handsFreeSince = 1_000, video = false)),
            myHandsFreeSince = mapOf("dana" to 1_000L),
        )
        val alone = TalkUiState(
            runs = mapOf("dana" to MyRun("dana", PushState.LIVE, PushMode.HANDS_FREE_VOICE, urgent = false, since = 1_000, handsFreeSince = 1_000, video = false)),
            myHandsFreeSince = mapOf("dana" to 1_000L),
        )
        fun live(t: TalkUiState) = ChatLive.of("dana", t, LiveInputs(me, 2_000))
        assertTrue(CallChatKeep.theirs(live(both)))
        assertFalse(CallChatKeep.theirs(live(alone)))
        // Alone, then my Stop or Hang up: not held; only its leaving move (2026-12-09, hen: "when stopping hands-free
        // there is no fade-out like in ui-lab"), then gone.
        val k = CallChatKeep()
        k.at("dana", 2_000, theirs = { CallChatKeep.theirs(live(alone)) })
        assertNull(k.at(null, 2_100))
        k.at("dana", 2_000, theirs = { CallChatKeep.theirs(live(alone)) })
        assertTrue(CallChatKeep.ended(live(TalkUiState()), 2_100))
        assertEquals("dana", k.at(null, 2_100, over = { true }), "leaving")
        assertEquals(CallChatKeep.LEAVE_MS + 50, k.nextLook(2_100))
        assertEquals("dana", k.at(null, 2_100 + CallChatKeep.LEAVE_MS - 1))
        assertNull(k.at(null, 2_100 + CallChatKeep.LEAVE_MS))
        // With Dana, then I hang up: the call there ended, gone at once.
        val hung = TalkUiState(hungUp = mapOf("dana" to HungUp("", 2_050)))
        assertTrue(CallChatKeep.over(live(hung), 2_100))
        k.at("dana", 2_000, theirs = { CallChatKeep.theirs(live(both)) })
        assertNull(k.at(null, 2_100, keepable = { !CallChatKeep.over(live(hung), 2_100) }))
        // With Dana, her renewal's gap: held.
        k.at("dana", 3_000, theirs = { CallChatKeep.theirs(live(both)) })
        assertEquals("dana", k.at(null, 3_100, keepable = { !CallChatKeep.over(live(TalkUiState()), 3_100) }))
    }

    @Test
    fun theirHangUpKeepsTheCallDrawnForItsEndedPillThenGoes() {
        // 2026-12-09: the call-ended pill is drawn by the call at the top: kept while it shows and leaves up.
        val me = LiveMe("hen", 1)
        val ended = TalkUiState(hungUp = mapOf("dana" to HungUp("dana", 10_000, wasLive = true)))
        fun live(now: Long) = ChatLive.of("dana", ended, LiveInputs(me, now))
        assertEquals(10_000L, CallEnded.drawn(live(10_100), 10_100)?.at)
        assertFalse(CallChatKeep.over(live(10_100), 10_100))
        assertEquals(10_000L, CallEnded.drawn(live(12_100), 12_100)?.at, "leaving up")
        assertEquals(10_000L, CallEnded.drawn(live(14_200), 14_200)?.at, "first drawn late: its whole time")
        assertNull(CallEnded.drawn(live(14_300), 14_300))
        assertTrue(CallChatKeep.over(live(14_300), 14_300))
        // Mine (my Hang up): no pill, over at once.
        val mine = TalkUiState(hungUp = mapOf("dana" to HungUp("", 10_000, wasLive = true)))
        assertTrue(CallChatKeep.over(ChatLive.of("dana", mine, LiveInputs(me, 10_100)), 10_100))
    }
}
