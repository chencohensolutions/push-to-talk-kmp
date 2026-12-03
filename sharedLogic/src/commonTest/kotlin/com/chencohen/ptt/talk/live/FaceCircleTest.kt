package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.Hear
import com.chencohen.ptt.talk.OwnTalk
import com.chencohen.ptt.talk.TalkPhase
import com.chencohen.ptt.talk.TalkUiState
import com.chencohen.ptt.talk.Talker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Her face's one circle in the merged floating bar, my rim's flag, and what a tap on her face does. */
class FaceCircleTest {
    private val me = LiveMe("hen", 1)

    private fun chat(
        talk: TalkUiState = TalkUiState(),
        present: Set<String> = setOf("hen", "testbot"),
        room: String? = "testbot",
        hear: Hear = Hear.OK,
        sending: Boolean = true,
        micReady: Boolean = false,
    ) = ChatLive.of(
        "testbot",
        talk,
        LiveInputs(me, 2_000, hears = { mapOf("testbot" to hear) }, room = room, present = present, sending = sending, micReady = micReady),
    )

    private fun theirs(handsFree: Boolean = false) = TalkUiState(
        talking = mapOf("testbot" to listOf(Talker("testbot", 1, "b1", 1_000, handsFree = handsFree, handsFreeSince = if (handsFree) 1_000 else 0))),
    )

    private val pushing = TalkUiState(own = OwnTalk("testbot", "m1", TalkPhase.TALKING, 1_500))
    private val connecting = TalkUiState(own = OwnTalk("testbot", "", TalkPhase.REQUESTING, 1_500))

    @Test
    fun theRoom() {
        assertEquals(FaceCircle.DASHES, chat(present = setOf("hen")).faceCircle, "alone in the room")
        assertEquals(FaceCircle.DASHES, chat(room = "dana").faceCircle, "another chat's room")
        assertEquals(FaceCircle.DASHES, chat(room = null).faceCircle)
        assertEquals(FaceCircle.NONE, chat().faceCircle, "both there")
        assertEquals(FaceCircle.DASHES, chat(connecting).faceCircle, "my push still connecting")
    }

    @Test
    fun sheTalksOrCantHear() {
        assertEquals(FaceCircle.TALKING_HELD, chat(theirs()).faceCircle)
        assertEquals(FaceCircle.TALKING_HANDS_FREE, chat(theirs(handsFree = true)).faceCircle)
        assertEquals(FaceCircle.CANT_HEAR, chat(hear = Hear.DND).faceCircle)
        assertEquals(FaceCircle.CANT_HEAR, chat(theirs(), hear = Hear.DND).faceCircle, "before her talking")
    }

    @Test
    fun theRimWhileMyAudioGoesOut() {
        assertFalse(chat().sendingShown, "no push")
        assertTrue(chat(pushing).sendingShown)
        assertFalse(chat(connecting).sendingShown)
        assertFalse(chat(pushing, sending = false).sendingShown, "the microphone isn't sending yet")
        assertTrue(chat(pushing, sending = false, micReady = true).sendingShown)
        assertTrue(chat(pushing, room = null, sending = false).sendingShown, "a push by its clip")
    }

    @Test
    fun aTapOnHerFace() {
        assertEquals(BarButtons.Tap.CHAT, BarButtons.decide(meHandsFree = false, muted = false).tap)
        assertEquals(BarButtons.Tap.STOP, BarButtons.decide(meHandsFree = true, muted = false).tap)
        assertEquals(BarButtons.Tap.STOP, BarButtons.decide(meHandsFree = true, muted = true).tap)
        assertEquals(BarButtons.Tap.UNSILENCE, BarButtons.decide(meHandsFree = false, muted = true).tap)
        assertTrue(BarButtons.hangLit(herHandsFree = true))
        assertFalse(BarButtons.hangLit(herHandsFree = false))
    }
}
