package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.live.RoomRole.LISTENING
import com.chencohen.ptt.talk.live.RoomRole.MAIN
import com.chencohen.ptt.talk.live.RoomRole.NONE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RoomPlanTest {
    private val android = RoomCapabilities(4)
    private val ios = RoomCapabilities(1)

    private fun inputs(
        call: String? = null,
        mine: String? = null,
        paused: List<String> = emptyList(),
        onScreen: String? = null,
        warm: String? = null,
        live: List<String> = emptyList(),
        room: String? = null,
        roomLingers: Boolean = false,
        muted: Set<String> = emptySet(),
        hungUp: Set<String> = emptySet(),
        phoneCall: Boolean = false,
        forOthers: Boolean = true,
        pushShown: String? = null,
    ) = RoomInputs(call, mine, paused, onScreen, warm, live, room, roomLingers, muted, hungUp, phoneCall, forOthers, pushShown)

    private fun Map<String, RoomRole>.of(chat: String) = this[chat] ?: NONE

    private fun main(plan: Map<String, RoomRole>) = plan.filterValues { it == MAIN }.keys.singleOrNull()

    @Test
    fun withoutRightsNoRoomIsJoinedForOthersButMyPushStillHasOne() {
        // Off screen, Talk may not sound (2026-11-30): no warm-up, no room for their push, no linger.
        val plan = RoomPlan.of(inputs(warm = "dana", live = listOf("sharon"), room = "dana", roomLingers = true, forOthers = false), android)
        assertEquals(null, main(plan))
        assertTrue(plan.values.all { it == NONE })
        // My own push from outside the app keeps its room.
        assertEquals(MAIN, RoomPlan.of(inputs(mine = "dana", warm = "sharon", forOthers = false), android).of("dana"))
    }

    @Test
    fun theFloatingBarsPushHoldsItsChatsRoomAsAChatOnScreenDoes() {
        // 2026-11-30, hen's S25: the app in the back, nobody talking, no linger left; the bar still shows Push for testbot.
        assertEquals(NONE, RoomPlan.of(inputs(room = "testbot"), android).of("testbot"), "nothing holds it: left")
        assertEquals(MAIN, RoomPlan.of(inputs(room = "testbot", pushShown = "testbot"), android).of("testbot"))
        // Not in it yet (the bar came back with the screen): joined for its Push.
        assertEquals(MAIN, RoomPlan.of(inputs(pushShown = "testbot"), android).of("testbot"))
        assertEquals(MAIN, RoomPlan.of(inputs(pushShown = "testbot"), ios).of("testbot"))
        // Someone else's push is only listened in beside it; a warm chat too.
        val beside = RoomPlan.of(inputs(pushShown = "testbot", live = listOf("dana"), warm = "sharon", room = "testbot"), android)
        assertEquals(MAIN, beside.of("testbot"))
        assertEquals(LISTENING, beside.of("dana"))
        assertEquals(LISTENING, beside.of("sharon"))
        // My push elsewhere, or a chat on screen, comes first: the bar's chat is listened in beside it.
        val elsewhere = RoomPlan.of(inputs(mine = "dana", pushShown = "testbot", room = "testbot"), android)
        assertEquals(MAIN, elsewhere.of("dana"))
        assertEquals(LISTENING, elsewhere.of("testbot"))
        assertEquals(MAIN, RoomPlan.of(inputs(onScreen = "dana", pushShown = "testbot"), android).of("dana"))
        // Never a muted chat's (the server keeps its pushes), a hung-up one's, without the right to sound, or under a call.
        assertEquals(NONE, RoomPlan.of(inputs(pushShown = "testbot", room = "testbot", muted = setOf("testbot")), android).of("testbot"))
        assertEquals(NONE, RoomPlan.of(inputs(pushShown = "testbot", room = "testbot", hungUp = setOf("testbot")), android).of("testbot"))
        assertEquals(NONE, RoomPlan.of(inputs(pushShown = "testbot", room = "testbot", forOthers = false), android).of("testbot"))
        assertEquals(NONE, RoomPlan.of(inputs(pushShown = "testbot", phoneCall = true), android).of("testbot"))
    }

    @Test
    fun theChatOnScreenIsMainAndAnotherTalkerIsOnlyListenedIn() {
        val plan = RoomPlan.of(inputs(onScreen = "sharon", live = listOf("dana"), room = "sharon"), android)
        assertEquals(MAIN, plan.of("sharon"))
        assertEquals(LISTENING, plan.of("dana"))
    }

    @Test
    fun myPushMovingMainFromAToBKeepsAListening() {
        // The S25, 2026-11-30: testbot2 hands-free to me (A), I push in testbot's chat (B).
        val before = RoomPlan.of(inputs(live = listOf("testbot2")), android)
        assertEquals(MAIN, before.of("testbot2"))
        val after = RoomPlan.of(inputs(mine = "testbot", live = listOf("testbot2"), room = "testbot2", roomLingers = true), android)
        assertEquals(MAIN, after.of("testbot"))
        assertEquals(LISTENING, after.of("testbot2"))
    }

    @Test
    fun aPausedRunsChatIsListeningAndMainAgainOnResume() {
        val paused = RoomPlan.of(inputs(mine = "dana", paused = listOf("#bots"), room = "#bots"), android)
        assertEquals(MAIN, paused.of("dana"))
        assertEquals(LISTENING, paused.of("#bots"))
        // Chains: hands-free in B paused too for a push in C; both heard.
        val chain = RoomPlan.of(inputs(mine = "c", paused = listOf("#bots", "dana"), room = "dana"), android)
        assertEquals(MAIN, chain.of("c"))
        assertEquals(LISTENING, chain.of("#bots"))
        assertEquals(LISTENING, chain.of("dana"))
        // Resume: A is Main again, B (nothing live, nothing of mine) is None.
        val resumed = RoomPlan.of(inputs(mine = "#bots", room = "dana", roomLingers = true), android)
        assertEquals(MAIN, resumed.of("#bots"))
        assertEquals(NONE, resumed.of("dana"))
    }

    @Test
    fun aMutedChatIsNoneUnlessOnScreenOrITalkInIt() {
        val muted = setOf("sharon")
        val plan = RoomPlan.of(inputs(live = listOf("sharon"), warm = "sharon", room = "sharon", roomLingers = true, muted = muted), android)
        assertEquals(NONE, plan.of("sharon"))
        assertEquals(null, main(plan))
        // The floating window's Push showing doesn't count: only the chat itself on screen, or my press there.
        assertEquals(MAIN, RoomPlan.of(inputs(onScreen = "sharon", muted = muted), android).of("sharon"))
        assertEquals(MAIN, RoomPlan.of(inputs(mine = "sharon", muted = muted), android).of("sharon"))
        // Beside another chat: never listened in for her pushes.
        assertEquals(NONE, RoomPlan.of(inputs(onScreen = "dana", live = listOf("sharon"), muted = muted), android).of("sharon"))
    }

    @Test
    fun aHungUpChatIsNoneThoughOnScreenUntilAPressOfMine() {
        val hungUp = setOf("sharon")
        assertEquals(NONE, RoomPlan.of(inputs(onScreen = "sharon", live = listOf("sharon"), warm = "sharon", room = "sharon", roomLingers = true, hungUp = hungUp), android).of("sharon"))
        assertEquals(MAIN, RoomPlan.of(inputs(mine = "sharon", hungUp = hungUp), android).of("sharon"))
    }

    @Test
    fun aChatOpenedTakesMainFromALingeringRoomAndAWarmOne() {
        val plan = RoomPlan.of(inputs(onScreen = "b", warm = "c", room = "a", roomLingers = true), android)
        assertEquals(MAIN, plan.of("b"))
        // The warm-up still taken beside it; the lingering room, with nothing live in it, goes.
        assertEquals(LISTENING, plan.of("c"))
        assertEquals(NONE, plan.of("a"))
        // With my push elsewhere, the chat opened is only listened in (the mineIn rule).
        val mine = RoomPlan.of(inputs(mine = "#bots", onScreen = "dana", room = "#bots"), android)
        assertEquals(MAIN, mine.of("#bots"))
        assertEquals(LISTENING, mine.of("dana"))
    }

    @Test
    fun theTargetSwitchingKeepsTheLingeringRoomMainWithTwoRoomsAndMovesItWithOne() {
        // Two chats talking to me: with two rooms, the one this phone is in stays and the other is listened in.
        val two = RoomPlan.of(inputs(live = listOf("a", "b"), room = "a", roomLingers = true), android)
        assertEquals(MAIN, two.of("a"))
        assertEquals(LISTENING, two.of("b"))
        // With one room (iOS) the newest talker takes it; the other goes by its clips.
        val one = RoomPlan.of(inputs(live = listOf("a", "b"), room = "a", roomLingers = true), ios)
        assertEquals(MAIN, one.of("b"))
        assertEquals(NONE, one.of("a"))
        // Its linger over and nothing live: None.
        assertEquals(null, main(RoomPlan.of(inputs(room = "a", roomLingers = false), android)))
    }

    @Test
    fun withOneRoomOnlyMainIsJoined() {
        val plan = RoomPlan.of(inputs(mine = "dana", paused = listOf("#bots"), onScreen = "x", warm = "y", live = listOf("z")), ios)
        assertEquals(mapOf("dana" to MAIN), plan.filterValues { it != NONE })
    }

    @Test
    fun aCallsRoomIsMainAndNeverListening() {
        // A call in a's room: my push, a chat opened, a mute, a hang-up, nothing moves it.
        val plan = RoomPlan.of(inputs(call = "a", mine = "b", onScreen = "c", live = listOf("a", "d"), room = "a", muted = setOf("a"), hungUp = setOf("a")), android)
        assertEquals(MAIN, plan.of("a"))
        assertTrue(plan.filterValues { it == MAIN }.size == 1)
        assertEquals(LISTENING, plan.of("d"))
    }

    @Test
    fun atMostTheRoomsThePlatformHoldsAndAPausedRunFirst() {
        val plan = RoomPlan.of(inputs(mine = "m", paused = listOf("p"), live = listOf("a", "b", "c")), RoomCapabilities(3))
        assertEquals(MAIN, plan.of("m"))
        assertEquals(2, plan.count { it.value == LISTENING })
        assertEquals(LISTENING, plan.of("p"))
        assertEquals(LISTENING, plan.of("c"), "the newest talker next")
    }

    @Test
    fun aCallLeavesEveryTalkRoomAndJoinsNone() {
        // Refactor step 6, P9: a call of Calls' has the audio; nothing asks a room back meanwhile.
        val plan = RoomPlan.of(inputs(mine = "dana", paused = listOf("#bots"), onScreen = "sharon", warm = "testbot", live = listOf("testbot2"), room = "sharon", roomLingers = true, phoneCall = true), android)
        assertTrue(plan.values.all { it == NONE }, plan.toString())
        assertTrue(RoomPlan.of(inputs(onScreen = "sharon", phoneCall = true), ios).values.all { it == NONE })
        // A talk room's own call is not one of those: its room stays Main.
        assertEquals(MAIN, RoomPlan.of(inputs(call = "sharon", room = "sharon", phoneCall = false), android).of("sharon"))
    }
}
