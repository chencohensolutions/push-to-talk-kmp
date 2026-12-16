package com.chencohen.ptt.messaging

import com.chencohen.ptt.talk.TalkList
import com.chencohen.ptt.talk.live.TalkTabChoice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChatArchiveTest {
    private fun msg(id: String, at: Long) = TextMessage(id = id, user = "dana", outgoing = false, body = "hi", at = at)

    @Test
    fun archivedUntilSomethingNewerHappens() {
        assertFalse(ChatArchive.isArchived(null, 5))
        assertTrue(ChatArchive.isArchived(10, 5))
        assertTrue(ChatArchive.isArchived(10, null), "a chat with no message yet")
        assertTrue(ChatArchive.isArchived(10, 10))
        assertFalse(ChatArchive.isArchived(10, 11), "a newer message brings it back")
    }

    @Test
    fun archivingKeepsOnlyWhatIsStillInTheArchive() {
        val last = mapOf("dana" to 100L, "avi" to 300L, "ron" to 50L)
        // Avi was archived at 200 and wrote at 300: back on the list, dropped as Ron is archived.
        val now = ChatArchive.with(mapOf("dana" to 150L, "avi" to 200L), "ron", true, 400) { last[it] }
        assertEquals(mapOf("dana" to 150L, "ron" to 400L), now)
        assertEquals(mapOf("ron" to 400L), ChatArchive.with(now, "dana", false, 500) { last[it] })
        // A message stamped after this phone's now (their clock ahead) doesn't bring it straight back.
        assertEquals(mapOf("avi" to 300L), ChatArchive.with(emptyMap(), "avi", true, 250) { last[it] })
        assertEquals(listOf("ron", "dana"), ChatArchive.archived(now, listOf("avi", "ron", "dana")) { last[it] })
    }

    @Test
    fun aNewLastMessageBringsItBackWhateverItsClock() {
        assertTrue(ChatArchive.cameBack(msg("a", 100), msg("b", 50)), "their clock behind still counts")
        assertTrue(ChatArchive.cameBack(null, msg("b", 50)), "the first message")
        assertFalse(ChatArchive.cameBack(msg("a", 100), msg("a", 100).copy(read = true)), "only read")
        assertFalse(ChatArchive.cameBack(msg("a", 100), null))
    }

    @Test
    fun theListLeavesTheArchiveOutButSearchFindsIt() {
        val latest = listOf("ron", "noa", "dana", "avi")
        val names = mapOf("ron" to "Ron", "noa" to "Noa", "dana" to "Dana", "avi" to "Avi")
        assertEquals(listOf("ron", "avi"), TalkList.rows(latest, "dana", "", setOf("noa")) { names.getValue(it) })
        assertEquals(listOf("noa"), TalkList.rows(latest, "dana", "no", setOf("noa")) { names.getValue(it) })
        assertEquals(listOf(listOf("ron", "noa"), listOf("avi")), TalkList.pairs(listOf("ron", "noa", "avi")))
        assertEquals(listOf(listOf("dana", "noa"), listOf("ron", "avi")), ChatArchive.pillFaces(listOf("dana", "noa", "ron", "avi"), 2).let { listOf(it, listOf("ron", "avi")) })
    }

    @Test
    fun theStageFallsBackToTheLatestOutsideTheArchive() {
        val chats = listOf("ron", "noa", "dana")
        assertEquals("noa", TalkTabChoice.chosen(chats, false, null, null, setOf("ron")))
        assertEquals("ron", TalkTabChoice.chosen(chats, false, "ron", "noa", setOf("ron")), "talking to me from the archive")
        assertEquals("ron", TalkTabChoice.chosen(chats, false, null, "ron", setOf("ron")), "opened from the archive's page")
        assertEquals("ron", TalkTabChoice.chosen(chats, false, null, null, setOf("ron", "noa", "dana")))
    }
}
