package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Refactor step 8, second sweep: what the quick reply window and a woken push hold back from the shade. */
class QuickReplyHoldTest {
    @Test
    fun heldWhileWokenInTheWindowOrTheShade() {
        val hold = QuickReplyHold<String>()
        var asked = 0
        assertEquals(MessagePlace.HELD_WHILE_WOKEN, hold.arrive("dana", "d1", woken = true) { asked++; QuickReply.Step.Show("dana") })
        assertEquals(0, asked, "the window isn't asked while a woken push plays")
        assertEquals(MessagePlace.WINDOW_OPENED, hold.arrive("eli", "e1", woken = false) { QuickReply.Step.Show("eli") })
        assertEquals(MessagePlace.WINDOW_HAS_IT, hold.arrive("eli", "e2", woken = false) { QuickReply.Step.Update })
        assertEquals(MessagePlace.WINDOW_HAS_IT, hold.arrive("gil", "g1", woken = false) { QuickReply.Step.Wait })
        assertEquals(MessagePlace.SHADE, hold.arrive("hila", "h1", woken = false) { QuickReply.Step.None })
        assertEquals("e2", hold.unanswered("eli"), "the newest notice")
        assertNull(hold.unanswered("eli"))
        hold.answered("gil")
        assertNull(hold.unanswered("gil"))
        assertNull(hold.unanswered("hila"))
        assertEquals(mapOf("dana" to "d1"), hold.wokenOver())
        assertEquals(emptyMap(), hold.wokenOver())
    }

    @Test
    fun aChatLeftUnansweredIsNotifiedOnce() {
        val answer = QuickReplyAnswer()
        assertNull(answer.switching(null, "dana"))
        assertEquals("dana", answer.switching("dana", "eli"), "left unanswered")
        answer.answer()
        assertNull(answer.switching("eli", "gil"), "answered: nothing to post")
        assertNull(answer.switching("gil", "gil"), "the same chat")
        answer.answer()
        answer.more()
        assertEquals("gil", answer.closing("gil"), "more came after the answer")
        answer.answer()
        assertNull(answer.closing("gil"))
        answer.gone()
        assertEquals("gil", answer.closing("gil"))
        assertNull(answer.closing(null))
    }
}
