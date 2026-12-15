package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WroteFromTest {
    private val min = 60_000L
    private val day = 24 * 60 * min
    private val words = object : ChatWords {
        override fun dayOf(at: Long): Long = at - at % day
        override fun dayLabel(day: Long): String = "day " + day / this@WroteFromTest.day
        override fun time(at: Long): String = "t$at"
    }
    private val family = Group.chatOf("family")

    private fun by(who: String, id: String, at: Long, seen: Seen? = null) =
        TextMessage(id, family, outgoing = who == "me", body = id, at = at, author = if (who == "me") "hen" else who, seen = seen)

    private fun rows(messages: List<TextMessage>, unread: Set<String> = emptySet()) = ChatRows.build(
        ChatRowsInput(
            messages = messages, window = 200, members = listOf("dana", "sharon", "avi"), endReaders = emptySet(), predicted = emptyMap(),
            keepVoice = false, keepVideo = false, ownClip = null, ownStartedAt = null, talkerClip = null, playingClip = null, playingLive = false,
            liveElsewhere = false, drafts = emptyList(), liveEdits = emptyMap(), suggestCall = false, now = 1_000_000, unread = unread,
        ),
        words, null,
    )

    private fun ChatRows.keys() = rows.map { it.key }

    @Test
    fun theNewestOtherMessageIsWhatThePhoneHad() {
        val chat = listOf(by("dana", "d", 1), by("me", "x", 2), by("sharon", "s", 3))
        assertEquals(Seen("s", 3), WroteFrom.seenIn(chat, "new"))
        assertEquals(Seen("x", 2), WroteFrom.seenIn(chat, "s"))
        assertNull(WroteFrom.seenIn(emptyList(), "new"))
    }

    @Test
    fun aMessageWrittenOfflineGetsTheLineOverWhatItsWriterMissed() {
        // Avi was offline 10:00–10:40: he wrote at 10:06 having Dana's 09:58 only; his message came at 10:40.
        val dana = by("dana", "d", 58 * min)
        val chat = listOf(dana, by("sharon", "s", 63 * min), by("me", "h", 70 * min, Seen("s", 63 * min)), by("avi", "a", 100 * min, Seen("d", 58 * min)))
        assertEquals(listOf("s", "h"), WroteFrom.missed(chat, 3).map { it.id })
        assertTrue(WroteFrom.missed(chat, 2).isEmpty())
        val rows = rows(chat)
        assertEquals(listOf("a", "h", "s", "wrote@s", "d", "day@0"), rows.keys())
        assertEquals(ChatRow.WroteFrom("s", listOf("avi")), rows.row("wrote@s"))
        rows.rows.forEachIndexed { i, row -> assertEquals(i, rows.index[row.key]) }
    }

    @Test
    fun writingAtTheSameMomentIsNoLine() {
        // Sharon's came 20 seconds before mine, which I wrote without it: an ordinary crossing.
        val chat = listOf(by("dana", "d", 0), by("sharon", "s", 10 * min), by("me", "h", 10 * min + 20_000, Seen("d", 0)))
        assertTrue(WroteFrom.missed(chat, 2).isEmpty())
        assertTrue(rows(chat).rows.none { it is ChatRow.WroteFrom })
    }

    @Test
    fun theWritersOwnMessagesAreNotMissed() {
        // Avi wrote twice offline; his second had his first, so only his first gets a place, and his own aren't counted.
        val chat = listOf(
            by("dana", "d", 0), by("sharon", "s", 3 * min),
            by("avi", "a1", 40 * min, Seen("d", 0)), by("avi", "a2", 41 * min, Seen("a1", 40 * min)),
        )
        assertEquals(listOf("s"), WroteFrom.missed(chat, 2).map { it.id })
        assertTrue(WroteFrom.missed(chat, 3).isEmpty())
        assertEquals(listOf("a2", "a1", "s", "wrote@s", "d", "day@0"), rows(chat).keys())
    }

    @Test
    fun writersFromOnePlaceShareALine() {
        // The server was down: Avi and I both wrote having Dana's only; both came after Sharon's.
        val chat = listOf(
            by("dana", "d", 0), by("sharon", "s", 3 * min),
            by("avi", "a", 40 * min, Seen("d", 0)), by("me", "h", 40 * min + 1_000, Seen("d", 0)),
        )
        // Mine missed Avi's too (a second older: not enough alone), and Sharon's.
        assertEquals(listOf("s", "a"), WroteFrom.missed(chat, 3).map { it.id })
        val line = rows(chat).rows.filterIsInstance<ChatRow.WroteFrom>().single()
        assertEquals(ChatRow.WroteFrom("s", listOf("avi", "")), line)
    }

    @Test
    fun underAnUnreadLineRightOverItsMessage() {
        val chat = listOf(by("dana", "d", 0), by("sharon", "s", 3 * min), by("avi", "a", 40 * min, Seen("d", 0)))
        assertEquals(listOf("a", "s", "wrote@s", "unread@s", "d", "day@0"), rows(chat, unread = setOf("s", "a")).keys())
    }

    @Test
    fun whatTheyHadSortingAfterTheMessageIsNoLine() {
        // Avi's phone had Sharon's, but its clock is behind: his message sorts above hers. Nothing missed, no crash.
        val chat = listOf(by("dana", "d", 0), by("avi", "a", 5 * min, Seen("s", 10 * min)), by("sharon", "s", 10 * min))
        assertTrue(WroteFrom.missed(chat, 1).isEmpty())
        // Right under it too (from + 1 > at by one, as on Sharon's phone).
        val next = listOf(by("dana", "d", 0), by("avi", "a", 5 * min, Seen("s", 11 * min)), by("me", "h", 9 * min), by("sharon", "s", 11 * min))
        assertTrue(WroteFrom.missed(next, 1).isEmpty())
        assertTrue(rows(next).rows.none { it is ChatRow.WroteFrom })
    }

    @Test
    fun aMessageItsWriterHadNoneOfFallsBackToTime() {
        // The message they had isn't on this phone (its history isn't here): what is newer than its time.
        val chat = listOf(by("sharon", "s", 3 * min), by("avi", "a", 40 * min, Seen("gone", 1 * min)))
        assertEquals(listOf("s"), WroteFrom.missed(chat, 1).map { it.id })
        // Older apps say nothing: no line.
        assertTrue(WroteFrom.missed(listOf(by("sharon", "s", 3 * min), by("avi", "a", 40 * min)), 1).isEmpty())
    }

    @Test
    fun theSeenFieldTravels() {
        val content = Content(text = TextContent("hi", 5, "id", seen = SeenContent("d", 4)))
        assertEquals(Seen("d", 4), ContentCodec.decode(ContentCodec.encode(content))?.text?.seen?.toSeen())
        assertNull(SeenContent().toSeen())
    }
}
