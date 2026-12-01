package com.chencohen.ptt.talk

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Refactor step 8: the notifications' and alerts' rules, once. */
class NoticeRulesTest {
    @Test
    fun aChatsIdIsEvenAndTheSameEachTime() {
        for (chat in listOf("dana", "#g1", "", "a very long user name indeed")) {
            val id = NoticeRules.chatId(chat)
            assertEquals(0, id % 2)
            assertTrue(id >= 0)
            assertEquals(id, NoticeRules.chatId(chat))
        }
    }

    @Test
    fun aMissedPushIsUrgentVideoOrVoice() {
        assertEquals(MissedKind.URGENT, NoticeRules.missed(HeardStatus.SAVED_URGENT_NOT_ALLOWED, video = true))
        assertEquals(MissedKind.VIDEO, NoticeRules.missed(0, video = true))
        assertEquals(MissedKind.VOICE, NoticeRules.missed(0, video = false))
        assertFalse(NoticeRules.missedQuietly(0))
        assertTrue(NoticeRules.missedQuietly(HeardStatus.SAVED_URGENT_NOT_ALLOWED))
    }

    @Test
    fun alertIsNothingInDndOrSilentVibrationInVibrateElseSound() {
        assertEquals(AlertMode.NONE, NoticeRules.alert(dnd = true, silent = false, vibrate = true))
        assertEquals(AlertMode.NONE, NoticeRules.alert(dnd = false, silent = true, vibrate = false))
        assertEquals(AlertMode.VIBRATE, NoticeRules.alert(dnd = false, silent = false, vibrate = true))
        assertEquals(AlertMode.SOUND, NoticeRules.alert(dnd = false, silent = false, vibrate = false))
    }

    @Test
    fun doNotDisturbIsAnyFilterButAllOrUnknown() {
        // Android's INTERRUPTION_FILTER_UNKNOWN 0, ALL 1, PRIORITY 2, NONE 3, ALARMS 4.
        assertFalse(NoticeRules.doNotDisturb(0))
        assertFalse(NoticeRules.doNotDisturb(1))
        assertTrue(NoticeRules.doNotDisturb(2))
        assertTrue(NoticeRules.doNotDisturb(3))
        assertTrue(NoticeRules.doNotDisturb(4))
    }

    @Test
    fun theWokenScreenStaysWhileAnythingOfTalkGoesOn() {
        val idle = TalkUiState()
        assertFalse(NoticeRules.wokenScreenStays(idle))
        val playing = NowPlaying("dana", "c1", "dana", live = true)
        assertTrue(NoticeRules.wokenScreenStays(idle.copy(playing = playing)))
        // What the woken screen used to leave out: a push from another chat beside it, my run, my press connecting.
        assertTrue(NoticeRules.wokenScreenStays(idle.copy(alsoPlaying = listOf(playing))))
        assertTrue(NoticeRules.wokenScreenStays(idle.copy(runs = mapOf("dana" to com.chencohen.ptt.talk.live.MyRun("dana", com.chencohen.ptt.talk.live.PushState.LIVE, com.chencohen.ptt.talk.live.PushMode.HANDS_FREE_VOICE, false, 1_000, 1_000, false)))))
        assertTrue(NoticeRules.wokenScreenStays(idle.copy(own = OwnTalk("dana", "m1", TalkPhase.REQUESTING, 1_000))))
        assertTrue(NoticeRules.wokenScreenStays(idle.copy(queued = listOf("c2"))))
        assertTrue(NoticeRules.wokenScreenStays(idle.copy(talking = mapOf("dana" to listOf(Talker("dana", 1, "c1", 1_000))))))
        // A press that ended (refused, busy) keeps nothing up.
        assertFalse(NoticeRules.wokenScreenStays(idle.copy(own = OwnTalk("dana", "m1", TalkPhase.REFUSED, 1_000))))
    }
}
