package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.Hear
import com.chencohen.ptt.talk.TalkUiState
import com.chencohen.ptt.talk.Talker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A Talk tab row's live side (2026-11-30, hen's "row-pill" mock: options A and C), from the chat's live view. */
class TalkRowLiveTest {
    private val me = LiveMe("hen", 1)
    private val group = "group:bots"

    private fun row(talk: TalkUiState, chat: String = "testbot", hear: Hear = Hear.OK, now: Long = 10_000L): TalkRowLive {
        val people = if (chat == group) mapOf("testbot" to hear, "testbot2" to Hear.OK) else mapOf(chat to hear)
        return TalkRowLive.of(ChatLive.of(chat, talk, LiveInputs(me, now, hears = { people })), group = chat == group)
    }

    private fun theirs(since: Long, handsFree: Boolean, user: String = "testbot") =
        Talker(user, 1, "b$since", since, handsFree = handsFree, handsFreeSince = if (handsFree) since else 0L)

    private fun mine(chat: String, mode: PushMode, since: Long, state: PushState = PushState.LIVE, video: Boolean = false) =
        MyRun(chat, state, mode, false, since, if (mode == PushMode.HELD) 0L else since, video)

    @Test
    fun theyTalkAndIDontIsTheRowAsBefore() {
        val r = row(TalkUiState(talking = mapOf("testbot" to listOf(theirs(1_000, handsFree = true)))))
        assertEquals(RowLive.NONE, r.layout)
        assertTrue(r.theirTalking, "their ring glows")
        assertEquals("testbot", r.them)
        assertEquals(0L, r.clockSince)
    }

    @Test
    fun onlyMeHandsFreeOrABriefHeldPushIsOptionA() {
        val handsFree = row(
            TalkUiState(runs = mapOf("testbot" to mine("testbot", PushMode.HANDS_FREE_VOICE, 2_000)), myHandsFreeSince = mapOf("testbot" to 2_000L)),
        )
        assertEquals(RowLive.MINE_AT_END, handsFree.layout)
        assertTrue(handsFree.meFilled, "filled while hands-free")
        assertFalse(handsFree.theirTalking)
        assertEquals(0L, handsFree.clockSince, "no timer")
        val held = row(TalkUiState(runs = mapOf("testbot" to mine("testbot", PushMode.HELD, 2_000))))
        assertEquals(RowLive.MINE_AT_END, held.layout)
        assertFalse(held.meFilled)
        // She talks held while I'm hands-free: still A, her ring glowing.
        val both = row(
            TalkUiState(
                talking = mapOf("testbot" to listOf(theirs(3_000, handsFree = false))),
                runs = mapOf("testbot" to mine("testbot", PushMode.HANDS_FREE_VOICE, 2_000)),
                myHandsFreeSince = mapOf("testbot" to 2_000L),
            ),
        )
        assertEquals(RowLive.MINE_AT_END, both.layout)
        assertTrue(both.theirTalking)
        // Still connecting: my face in its grey dashes, not filled yet.
        val connecting = row(TalkUiState(runs = mapOf("testbot" to mine("testbot", PushMode.HELD, 2_000, PushState.CONNECTING))))
        assertEquals(RowLive.MINE_AT_END, connecting.layout)
        assertTrue(connecting.myConnecting)
    }

    @Test
    fun bothHandsFreeIsOptionCWithTheCallClock() {
        val talk = TalkUiState(
            talking = mapOf("testbot" to listOf(theirs(1_000, handsFree = true))),
            runs = mapOf("testbot" to mine("testbot", PushMode.HANDS_FREE_VOICE, 2_000)),
            myHandsFreeSince = mapOf("testbot" to 2_000L),
        )
        val joined = row(talk)
        assertEquals(RowLive.JOINED, joined.layout)
        assertTrue(joined.meFilled)
        assertEquals(2_000L, joined.clockSince, "from the later of the two hands-free starts")
        // The chat's call time doesn't move it (2026-11-29, hen: from the second of them going hands-free).
        assertEquals(2_000L, row(talk.copy(callSince = mapOf("testbot" to 500L))).clockSince)
        // My push turned video: its box is at the row's end, no face of mine and no joined pill.
        val video = talk.copy(runs = mapOf("testbot" to mine("testbot", PushMode.HANDS_FREE_VIDEO, 2_000, video = true)))
        assertEquals(RowLive.NONE, row(video).layout)
    }

    @Test
    fun theirFaceKeepsItsOneRingDashedGreyWhileTheyCantHearMe() {
        val talk = TalkUiState(
            talking = mapOf("testbot" to listOf(theirs(1_000, handsFree = true))),
            runs = mapOf("testbot" to mine("testbot", PushMode.HANDS_FREE_VOICE, 2_000)),
            myHandsFreeSince = mapOf("testbot" to 2_000L),
        )
        assertEquals(FaceRing.OWN_COLOUR, row(talk).theirRing)
        assertEquals(FaceRing.CANT_HEAR, row(talk, hear = Hear.DND).theirRing)
        assertEquals(FaceRing.CANT_HEAR, row(TalkUiState(runs = mapOf("testbot" to mine("testbot", PushMode.HELD, 2_000))), hear = Hear.IN_CALL).theirRing)
    }

    @Test
    fun aGroupsRowKeepsItsPictureAndNeverJoins() {
        val talk = TalkUiState(
            talking = mapOf(group to listOf(theirs(1_000, handsFree = true))),
            runs = mapOf(group to mine(group, PushMode.HANDS_FREE_VOICE, 2_000)),
            myHandsFreeSince = mapOf(group to 2_000L),
        )
        val r = row(talk, chat = group)
        assertEquals(RowLive.MINE_AT_END, r.layout, "a group's picture isn't a person's face to join")
        assertEquals(null, r.them)
        assertEquals(FaceRing.OWN_COLOUR, r.theirRing)
    }
}
