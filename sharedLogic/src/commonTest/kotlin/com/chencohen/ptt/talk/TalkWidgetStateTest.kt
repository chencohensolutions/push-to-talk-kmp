package com.chencohen.ptt.talk

import kotlin.test.Test
import kotlin.test.assertEquals

class TalkWidgetStateTest {
    private val empty = TalkUiState()

    @Test
    fun idleUntilSomethingHappensInItsChat() {
        assertEquals(TalkWidgetView.Idle, TalkWidgetView.of("dana", empty, "hen", 0))
        val elsewhere = empty.copy(own = OwnTalk("avi", "c1", TalkPhase.TALKING, 0))
        assertEquals(TalkWidgetView.Idle, TalkWidgetView.of("dana", elsewhere, "hen", 5_000))
    }

    @Test
    fun talkingCountsSecondsAndBusyNamesTheTalker() {
        val talking = empty.copy(own = OwnTalk("dana", "c1", TalkPhase.TALKING, 1_000))
        assertEquals(TalkWidgetView.Talking(3), TalkWidgetView.of("dana", talking, "hen", 4_200))
        val asking = empty.copy(own = OwnTalk("dana", "c1", TalkPhase.REQUESTING, 1_000))
        assertEquals(TalkWidgetView.Talking(0), TalkWidgetView.of("dana", asking, "hen", 1_100))
        val busy = empty.copy(own = OwnTalk("dana", "c1", TalkPhase.BUSY, 0, busyWith = "dana"))
        assertEquals(TalkWidgetView.Busy("dana"), TalkWidgetView.of("dana", busy, "hen", 0))
    }

    @Test
    fun incomingFromTheFloorOrWhatPlays() {
        val floor = empty.copy(talking = mapOf("g:family" to listOf(Talker("avi", 1, "c1", 0))))
        assertEquals(TalkWidgetView.Incoming("avi"), TalkWidgetView.of("g:family", floor, "hen", 0))
        val mine = empty.copy(talking = mapOf("dana" to listOf(Talker("hen", 2, "c1", 0))))
        assertEquals(TalkWidgetView.Idle, TalkWidgetView.of("dana", mine, "hen", 0))
        val playing = empty.copy(playing = NowPlaying("dana", "c1", "dana", live = true))
        assertEquals(TalkWidgetView.Incoming("dana"), TalkWidgetView.of("dana", playing, "hen", 0))
        // A muted chat's plain push isn't incoming, as nowhere else (refactor step 1); an urgent one is.
        val muted = floor.copy(dismissed = mapOf("g:family" to 10_000L))
        assertEquals(TalkWidgetView.Idle, TalkWidgetView.of("g:family", muted, "hen", 0))
        val urgent = muted.copy(talking = mapOf("g:family" to listOf(Talker("avi", 1, "c1", 0, urgent = true))))
        assertEquals(TalkWidgetView.Incoming("avi"), TalkWidgetView.of("g:family", urgent, "hen", 0))
    }

    @Test
    fun quickTalkChatsFirst() {
        val all = listOf("dana" to "Dana", "g:f" to "Family", "avi" to "Avi", "noa" to "Noa")
        assertEquals(
            listOf("g:f" to "Family", "dana" to "Dana", "avi" to "Avi", "noa" to "Noa"),
            TalkWidgetChoices.order(all, listOf("g:f", "dana", "gone")),
        )
    }

    @Test
    fun theCarsClockCountsFromMyPushsStartInTheStore() {
        val talking = empty.copy(own = OwnTalk("dana", "c1", TalkPhase.TALKING, 1_000))
        assertEquals(1_000L, CarTalkClock.since("dana", talking, "hen", 4_200))
        // A hands-free run's renewal keeps the run's first start.
        val renewed = talking.copy(
            own = OwnTalk("dana", "c2", TalkPhase.TALKING, 60_000),
            runs = mapOf("dana" to com.chencohen.ptt.talk.live.MyRun("dana", com.chencohen.ptt.talk.live.PushState.LIVE, com.chencohen.ptt.talk.live.PushMode.HANDS_FREE_VOICE, false, 1_000, 1_000, false)),
        )
        assertEquals(1_000L, CarTalkClock.since("dana", renewed, "hen", 61_000))
        // Connecting, or nothing of mine in that chat: no start yet (the car shows 0:00).
        assertEquals(null, CarTalkClock.since("dana", empty.copy(own = OwnTalk("dana", "", TalkPhase.REQUESTING, 1_000)), "hen", 1_500))
        assertEquals(null, CarTalkClock.since("avi", talking, "hen", 4_200))
    }
}
