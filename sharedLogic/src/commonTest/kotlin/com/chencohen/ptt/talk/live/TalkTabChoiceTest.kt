package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.OwnTalk
import com.chencohen.ptt.talk.TalkPhase
import com.chencohen.ptt.talk.TalkUiState
import com.chencohen.ptt.talk.Talker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Refactor step 8, second sweep: the Talk tab's chosen row, as Android's QuickTalkHome chose it. */
class TalkTabChoiceTest {
    private val chats = listOf("dana", "testbot", "g:team")

    @Test
    fun whoJustStartedThenAskedThenFirst() {
        assertEquals("testbot", TalkTabChoice.chosen(chats, busy = false, started = "testbot", asked = "dana"))
        assertEquals("dana", TalkTabChoice.chosen(chats, busy = true, started = "testbot", asked = "dana"), "my push runs: the row stays")
        assertEquals("dana", TalkTabChoice.chosen(chats, busy = false, started = "gone", asked = "dana"), "not on the tab")
        assertEquals("dana", TalkTabChoice.chosen(chats, busy = false, started = null, asked = "nobody"))
        assertNull(TalkTabChoice.chosen(emptyList(), busy = false, started = null, asked = null))
        assertEquals("g:team", TalkTabChoice.started(setOf("dana", "g:team"), before = setOf("dana")))
        assertNull(TalkTabChoice.started(setOf("dana"), before = setOf("dana", "g:team")))
        assertNull(TalkTabChoice.tap("dana", busy = true))
        assertEquals("dana", TalkTabChoice.tap("dana", busy = false))
    }

    @Test
    fun busyAndTalkingToComeFromTheLiveView() {
        val talk = TalkUiState(
            talking = mapOf("testbot" to listOf(Talker("testbot", 1, "c1", 1_000))),
        )
        val view = LiveView.of(talk, LiveInputs(LiveMe("hen", 1), 2_000))
        assertFalse(TalkTabChoice.busy(view))
        assertEquals(setOf("testbot"), TalkTabChoice.talkingTo(view, "hen"))
        val mine = LiveView.of(talk.copy(own = OwnTalk("dana", "m1", TalkPhase.TALKING, 1_500)), LiveInputs(LiveMe("hen", 1), 2_000))
        assertTrue(TalkTabChoice.busy(mine))
    }

    @Test
    fun theRing() {
        assertEquals(2, TalkTabChoice.ring("dana", group = false, viewing = true, room = null, present = emptySet()))
        assertEquals(1, TalkTabChoice.ring("dana", group = false, viewing = false, room = "dana", present = setOf("dana")))
        assertEquals(0, TalkTabChoice.ring("dana", group = false, viewing = false, room = "dana", present = setOf("eli")))
        assertEquals(1, TalkTabChoice.ring("g:team", group = true, viewing = false, room = "g:team", present = setOf("eli")))
        assertEquals(0, TalkTabChoice.ring("g:team", group = true, viewing = false, room = "dana", present = setOf("eli")))
    }
}
