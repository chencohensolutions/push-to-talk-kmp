package com.chencohen.ptt.talk.live

import com.chencohen.ptt.messaging.MessagingState
import com.chencohen.ptt.messaging.UserPresence
import com.chencohen.ptt.talk.Hear
import com.chencohen.ptt.talk.TalkUiState
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A person's "can hear" as every screen shows it (MessagingState.hearOf): home's Talk tab and Chats rows read this one
 * rule too (they had their own, without the per-chat Dismissed).
 */
class HearOfTest {
    private val state = MessagingState(
        presence = mapOf(
            "dana" to UserPresence("dana", online = true, lastSeen = null, hear = Hear.OK),
            "omer" to UserPresence("omer", online = false, lastSeen = 1_000L),
        ),
        hearShown = mapOf("avi" to Hear.DND),
        talk = TalkUiState(dismissedBy = mapOf("g:family" to mapOf("dana" to 99_000L))),
    )

    @Test
    fun aMuteOfMyPushesInAChatIsDismissedThereOnly() {
        assertEquals(Hear.DISMISSED, state.hearOf("g:family", "dana"))
        assertEquals(Hear.OK, state.hearOf("dana", "dana"))
    }

    @Test
    fun elseAsShownThenPresenceThenUnknown() {
        assertEquals(Hear.DND, state.hearOf("avi", "avi"))
        assertEquals(Hear.OFFLINE, state.hearOf("omer", "omer"))
        assertEquals(Hear.UNKNOWN, state.hearOf("nobody", "nobody"))
    }
}
