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
}
