package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.TalkUiState
import com.chencohen.ptt.talk.Talker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
    fun theCallShownIsMineElseTheEarliestElseOneAlone() {
        val onlyPush = TalkUiState(talking = mapOf("avi" to listOf(Talker("avi", 1, "a", 1_000))))
        assertNull(CallOfLive.shown(LiveView.of(onlyPush, LiveInputs(me, 2_000))))
        val alone = TalkUiState(talking = mapOf("dana" to listOf(free("dana", 1_000))))
        assertEquals(CallCard.Kind.SOLO, CallOfLive.plan(LiveView.of(alone, LiveInputs(me, 2_000)).chat("dana")).kind)
        assertEquals("dana", CallOfLive.shown(LiveView.of(alone, LiveInputs(me, 2_000))))
        val mine = alone.copy(
            runs = mapOf("noa" to run("noa", PushMode.HANDS_FREE_VOICE, 1_500)),
            myHandsFreeSince = mapOf("noa" to 1_500L),
        )
        assertEquals("noa", CallOfLive.shown(LiveView.of(mine, LiveInputs(me, 2_000))))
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
        assertEquals(emptyList(), hold.people(emptyList(), 14_500).map { it.user })
        hold.people(listOf(p("noa", CallCard.Way.VIDEO)), 20_000)
        // Noa hung up: out at once.
        assertEquals(emptyList(), hold.people(emptyList(), 20_500) { u -> if (u == "noa") 20_400L else null }.map { it.user })
    }
}
