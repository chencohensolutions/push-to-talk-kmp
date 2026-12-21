package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReadMarksTest {
    private fun mine(id: String, at: Long, status: MessageStatus) = TextMessage(id, "sharon", outgoing = true, body = id, at = at, status = status)
    private fun theirs(id: String, at: Long) = TextMessage(id, "sharon", outgoing = false, body = id, at = at)

    @Test
    fun anOnlineReaderWhoReadAllOfMineSitsAtTheChatsEnd() {
        // 2026-12-05 (hen): they read all of mine, answered, and are online: their face is under their last message.
        val chat = listOf(mine("a", 1, MessageStatus.READ), mine("b", 2, MessageStatus.READ), theirs("c", 3), theirs("d", 4))
        // 2026-12-06 (hen): writing after reading mine counts as reading up to it, online or not.
        val places = ReadMarks.places(chat)
        assertEquals(setOf("d"), places.map { it.host }.toSet())
        assertTrue(ReadMarks.gaps(places).getValue("d").any { it.read })
        assertEquals(places, ReadMarks.toEnd(places, "b", chat.last(), setOf("sharon")))
        assertEquals(places, ReadMarks.toEnd(places, "b", chat.last(), emptySet()))
        // My last one not read yet: it stays where it is.
        val unread = listOf(mine("a", 1, MessageStatus.READ), mine("b", 2, MessageStatus.DELIVERED), theirs("c", 3))
        val stays = ReadMarks.places(unread)
        assertEquals(stays, ReadMarks.toEnd(stays, "b", unread.last(), setOf("sharon")))
        // My message last: nothing to move.
        val mineLast = listOf(theirs("a", 1), mine("b", 2, MessageStatus.READ))
        val own = ReadMarks.places(mineLast)
        assertEquals(own, ReadMarks.toEnd(own, "b", mineLast.last(), setOf("sharon")))
    }

    @Test
    fun allReadShowsNoMarksAndTheCircleAtTheEnd() {
        val chat = listOf(theirs("a", 1), mine("b", 2, MessageStatus.READ), mine("c", 3, MessageStatus.READ))
        assertEquals("c", ReadMarks.lastRead(chat)?.id)
        assertTrue(ReadMarks.atEnd(chat))
        chat.forEach { assertEquals(ReadMarks.Tick.NONE, ReadMarks.tick(chat, it)) }
    }

    @Test
    fun partlyReadMarksOnlyWhatCameAfter() {
        val chat = listOf(mine("b", 2, MessageStatus.DELIVERED), mine("c", 3, MessageStatus.READ), mine("d", 4, MessageStatus.DELIVERED), mine("e", 5, MessageStatus.SENT), mine("f", 6, MessageStatus.PENDING))
        assertEquals("c", ReadMarks.lastRead(chat)?.id)
        assertFalse(ReadMarks.atEnd(chat))
        assertEquals(ReadMarks.Tick.NONE, ReadMarks.tick(chat, chat[0]), "before what they read counts as read")
        assertEquals(ReadMarks.Tick.DELIVERED, ReadMarks.tick(chat, chat[2]))
        assertEquals(ReadMarks.Tick.SENT, ReadMarks.tick(chat, chat[3]))
        assertEquals(ReadMarks.Tick.SENDING, ReadMarks.tick(chat, chat[4]))
    }

    @Test
    fun theirLaterMessageMovesTheCircleOffTheEnd() {
        val chat = listOf(mine("b", 2, MessageStatus.READ), theirs("c", 3))
        assertFalse(ReadMarks.atEnd(chat))
        assertNull(ReadMarks.lastRead(listOf(theirs("x", 1))))
    }

    @Test
    fun groupCirclesSitAtEachMembersLastRead() {
        val g = "group:x"
        val a = TextMessage("a", g, outgoing = true, body = "a", at = 1, readBy = mapOf("dana" to 10L, "noa" to 11L))
        val b = TextMessage("b", g, outgoing = true, body = "b", at = 2, readBy = mapOf("dana" to 12L))
        val c = TextMessage("c", g, outgoing = true, body = "c", at = 3, status = MessageStatus.DELIVERED)
        val readers = ReadMarks.groupReaders(listOf(a, b, c))
        assertEquals(listOf("noa" to 11L), readers["a"])
        assertEquals(listOf("dana" to 12L), readers["b"])
        assertNull(readers["c"])
        assertEquals(ReadMarks.Tick.NONE, ReadMarks.groupTick(listOf(a, b, c), b))
        assertEquals(ReadMarks.Tick.DELIVERED, ReadMarks.groupTick(listOf(a, b, c), c))
        assertNull(ReadMarks.groupReaders(listOf(a, b, c), hidden = setOf("noa"))["a"], "a hidden member shows no circle")
    }

    @Test
    fun whatTheyPassedOverInTheFloatingChatKeepsTheirDashedCircle() {
        // 2026-12-10 (hen): the floating chat read only the last two it revealed; the two above it stay unread there.
        fun read(id: String, at: Long, readAt: Long) = mine(id, at, MessageStatus.READ).copy(readAt = readAt)
        val chat = listOf(
            read("a", 1, 100), mine("b", 2, MessageStatus.DELIVERED), mine("c", 3, MessageStatus.DELIVERED),
            read("d", 4, 200), read("e", 5, 200),
        )
        val places = ReadMarks.places(chat)
        assertEquals(setOf(ReadMarks.Place("sharon", read = true, at = 200, host = "e"), ReadMarks.Place("sharon", read = false, at = null, host = "c")), places.toSet())
        // One reading named everything: no dashed circle up the chat.
        val whole = listOf(read("a", 1, 100), read("b", 2, 200), read("c", 3, 200))
        assertTrue(ReadMarks.places(whole).none { !it.read && it.host != "c" })
        // An old one never told read (before their reading before last) isn't taken for skipped.
        val old = listOf(mine("x", 0, MessageStatus.DELIVERED), read("a", 1, 100), read("b", 2, 200))
        assertTrue(ReadMarks.places(old).none { !it.read && it.host == "x" })
        // Pushes of mine they heard live (only ever delivered), then a text they read: no dashed circle on the pushes.
        fun push(id: String, at: Long, heard: Int) = mine(id, at, MessageStatus.DELIVERED).copy(clip = Clip(id, "", ClipKind.BURST, 1_000, heardBy = mapOf("sharon" to heard)))
        val pushes = listOf(read("a", 1, 100), push("p", 2, com.chencohen.ptt.talk.HeardStatus.HEARING), push("q", 3, com.chencohen.ptt.talk.HeardStatus.HEARING), read("hi", 4, 200))
        assertEquals(setOf(ReadMarks.Place("sharon", read = true, at = 200, host = "hi")), ReadMarks.places(pushes).toSet())
        // One saved, not heard: it is still one they passed over.
        val saved = listOf(read("a", 1, 100), push("p", 2, com.chencohen.ptt.talk.HeardStatus.SAVED_DND), read("hi", 4, 200))
        assertTrue(ReadMarks.Place("sharon", read = false, at = null, host = "p") in ReadMarks.places(saved))
        // A group the same, each member by their own receipts.
        val g = "group:x"
        fun msg(id: String, at: Long, readBy: Map<String, Long>) = TextMessage(id, g, outgoing = true, body = id, at = at, readBy = readBy, status = MessageStatus.DELIVERED)
        val group = listOf(msg("a", 1, mapOf("dana" to 100L)), msg("b", 2, emptyMap()), msg("c", 3, mapOf("dana" to 200L)))
        val marks = ReadMarks.places(group, members = listOf("dana"))
        assertTrue(ReadMarks.Place("dana", read = false, at = null, host = "b") in marks)
        assertTrue(marks.any { it.read && it.host == "c" })
    }

    @Test
    fun overlappingVideosPairUpSideBySide() {
        fun video(id: String, out: Boolean, at: Long, ms: Long) = TextMessage(id, "sharon", outgoing = out, body = "", at = at, clip = Clip(id, "", ClipKind.BURST, ms, video = true))
        val a = video("a", false, 1_000, 5_000)
        val b = video("b", true, 3_000, 4_000)
        val c = video("c", true, 20_000, 2_000)
        assertEquals(mapOf("b" to "a"), ReadMarks.overlappingVideos(listOf(a, b, c), now = 30_000))
        // Still going: it overlaps what started after it.
        val live = video("d", false, 40_000, 0)
        val e = video("e", true, 41_000, 1_000)
        assertEquals("d", ReadMarks.overlappingVideos(listOf(live, e), now = 42_000)["e"])
        assertTrue(ReadMarks.overlappingVideos(listOf(c, video("f", true, 20_500, 1_000)), 30_000).isEmpty(), "same side: one under the other")
    }

    // --- The bubble's outline and fill, and the faces in the gaps (2026-11-26, hen) ----------------------------------

    @Test
    fun oneToOneABubbleIsDashedThenSolidThenFilled() {
        val chat = listOf(
            mine("a", 1, MessageStatus.READ), mine("b", 2, MessageStatus.DELIVERED), mine("c", 3, MessageStatus.SENT),
            mine("d", 4, MessageStatus.PENDING), mine("e", 5, MessageStatus.FAILED), theirs("f", 6),
        )
        val reach = ReadMarks.reaches(chat)
        assertEquals(ReadMarks.Reach.RECEIVED, reach["a"], "read is received")
        assertEquals(ReadMarks.Reach.RECEIVED, reach["b"])
        assertEquals(ReadMarks.Reach.ON_SERVER, reach["c"])
        assertEquals(ReadMarks.Reach.SENDING, reach["d"])
        assertEquals(ReadMarks.Reach.FAILED, reach["e"])
        assertNull(reach["f"], "theirs has none")
    }

    @Test
    fun whoeverHasALaterMessageHasTheOnesBefore() {
        // An older one whose receipt never came, and one that waits or failed: these two stay as they are.
        val chat = listOf(mine("a", 1, MessageStatus.SENT), mine("b", 2, MessageStatus.PENDING), mine("c", 3, MessageStatus.FAILED), mine("d", 4, MessageStatus.DELIVERED))
        val reach = ReadMarks.reaches(chat)
        assertEquals(ReadMarks.Reach.RECEIVED, reach["a"])
        assertEquals(ReadMarks.Reach.SENDING, reach["b"])
        assertEquals(ReadMarks.Reach.FAILED, reach["c"])
    }

    private fun inGroup(id: String, at: Long, status: MessageStatus = MessageStatus.SENT, got: List<String> = emptyList(), read: List<String> = emptyList()) =
        TextMessage(id, "group:x", outgoing = true, body = id, at = at, status = status, deliveredTo = got.associateWith { at + 100 }, readBy = read.associateWith { at + 200 })

    private fun othersInGroup(id: String, at: Long, author: String, read: List<String> = emptyList(), got: List<String> = emptyList()) =
        TextMessage(id, "group:x", outgoing = false, body = id, at = at, author = author, deliveredTo = got.associateWith { at + 100 }, readBy = read.associateWith { at + 200 })

    @Test
    fun inAGroupADashedCircleSitsUnderTheLastMessageTheirPhoneHasWhoeverWroteIt() {
        // 2026-12-05 (hen's mock): Noa's phone has mine and Dana's first, not Dana's second nor Tal's; she read only mine.
        val members = listOf("dana", "noa", "tal")
        val chat = listOf(
            inGroup("a", 1, got = members, read = listOf("noa", "dana", "tal")),
            othersInGroup("b", 2, "dana", got = listOf("noa", "tal"), read = listOf("tal")),
            othersInGroup("c", 3, "dana", got = listOf("tal"), read = listOf("tal")),
            othersInGroup("d", 4, "tal", got = listOf("dana"), read = listOf("dana")),
        )
        val places = ReadMarks.places(chat, members)
        assertEquals("a", places.single { it.who == "noa" && it.read }.host)
        assertEquals("b", places.single { it.who == "noa" && !it.read }.host, "the last message her phone has")
        // Tal wrote d: writing it, she had read everything before it (2026-12-06, hen).
        assertEquals("d", places.single { it.who == "tal" && it.read }.host)
        assertEquals("d", places.single { it.who == "dana" && it.read }.host)
        // My bubble still fills: every member's phone has it.
        assertEquals(ReadMarks.Reach.RECEIVED, ReadMarks.reaches(chat, members)["a"])
    }

    @Test
    fun inAGroupAFaceSitsAfterTheLastMessageTheyReadWhoeverWroteIt() {
        // 2026-12-05 (hen): Dana read Noa's message after mine; her face is under Noa's, not mine. Tal read only mine.
        val members = listOf("dana", "noa", "tal")
        val chat = listOf(
            inGroup("a", 1, got = members, read = listOf("dana", "tal")),
            othersInGroup("b", 2, "noa", read = listOf("dana")),
            othersInGroup("c", 3, "noa"),
        )
        val places = ReadMarks.places(chat, members).filter { it.read }.associate { it.who to it.host }
        assertEquals("b", places["dana"])
        assertEquals("a", places["tal"])
        // Noa wrote b and c without having read mine (2026-12-06, hen), so writing them doesn't count as reading it;
        // her phone had mine, so her dashed circle goes down to her last (2026-12-07, hen).
        assertEquals("c", ReadMarks.places(chat, members).single { it.who == "noa" && !it.read }.host)
        assertTrue(ReadMarks.places(chat, members).none { it.who == "noa" && it.read })
        // Dana read past mine: no dashed circle of hers left up there.
        assertTrue(ReadMarks.places(chat, members).none { it.who == "dana" && !it.read && it.host != "b" })
        // Mine still count as read by Dana and Tal only.
        assertEquals(setOf("dana", "tal"), chat.first().readBy.keys)
    }

    @Test
    fun inAGroupWritingAMessageCountsAsReadingUpToIt() {
        // 2026-12-06 (hen's screenshot): testbot2's ring stayed on hen's message above its own "Hi from testbot2".
        val members = listOf("testbot", "testbot2")
        val chat = listOf(
            inGroup("a", 1, got = members, read = members),
            othersInGroup("b", 2, "testbot2", got = listOf("testbot"), read = listOf("testbot")),
        )
        val places = ReadMarks.places(chat, members)
        val own = places.single { it.who == "testbot2" && it.read }
        assertEquals("b", own.host)
        assertEquals(2L, own.at, "the time they wrote it")
        assertTrue(places.none { it.who == "testbot2" && !it.read && it.host != "b" })
        assertEquals("b", places.single { it.who == "testbot" && it.read }.host)
    }

    @Test
    fun inAGroupABurstTheChatDoesntShowDoesntStopWritingCountingAsReading() {
        // 2026-12-06 (hen's S25, Bed and breakfast): Sharon read my text, a push of mine went by that the chat doesn't
        // keep (her phone only said it has it), then she wrote: her ring stayed up on my text.
        val members = listOf("sharon", "hadar")
        val burst = TextMessage("p", "group:x", outgoing = true, body = "", at = 2, clip = Clip("p", "", ClipKind.BURST, 3_000), deliveredTo = mapOf("sharon" to 2L))
        val chat = listOf(
            inGroup("a", 1, got = members, read = members),
            burst,
            othersInGroup("b", 3, "sharon"),
        )
        val shown = { m: TextMessage -> m.clip == null }
        val places = ReadMarks.places(chat, members, anchor = shown)
        assertEquals("b", places.single { it.who == "sharon" && it.read }.host)
        assertTrue(places.none { it.who == "sharon" && !it.read && it.host != "b" })
        // Kept (shown as a bubble), it is one she must have read first.
        assertEquals("a", ReadMarks.places(chat, members).single { it.who == "sharon" && it.read }.host)
    }

    @Test
    fun inAGroupWritingAfterGettingTheLastMessageMovesTheDashedCircleDown() {
        // 2026-12-07 (hen's S25, Bed and breakfast): Yakov's phone had my picture (no read receipt), then he wrote
        // "ok": his dashed circle stayed on the picture. It belongs under his "ok", the chat's last line.
        val members = listOf("yakov", "sharon")
        val chat = listOf(
            inGroup("photo", 1, got = members, read = listOf("sharon")),
            othersInGroup("ok", 2, "yakov", got = listOf("sharon"), read = listOf("sharon")),
        )
        val places = ReadMarks.places(chat, members)
        assertEquals("ok", places.single { it.who == "yakov" && !it.read }.host)
        assertTrue(places.none { it.who == "yakov" && it.read })
        assertEquals(2L, places.single { it.who == "yakov" }.at, "the time he wrote it")
    }

    @Test
    fun inAGroupWritingBeforeTheLastMessageCameMovesNothing() {
        // 2026-12-06 (hen): "it is possible to send a message without receiving someone else's message yet": testbot2
        // wrote b before mine reached it; its faces stay where its receipts put them.
        val members = listOf("testbot", "testbot2")
        val chat = listOf(
            inGroup("a", 1, got = listOf("testbot"), read = listOf("testbot")),
            othersInGroup("b", 2, "testbot2", got = listOf("testbot"), read = listOf("testbot")),
        )
        val places = ReadMarks.places(chat, members)
        assertTrue(places.none { it.who == "testbot2" })
        // Once it reads mine, it has read up to its own message too.
        val later = listOf(inGroup("a", 1, got = members, read = members), chat[1])
        assertEquals("b", ReadMarks.places(later, members).single { it.who == "testbot2" && it.read }.host)
    }

    @Test
    fun inAGroupABubbleFillsOnlyWhenEveryMemberHasIt() {
        val members = listOf("dana", "noa", "tal")
        val chat = listOf(
            inGroup("a", 1, got = listOf("dana", "noa", "tal")),
            inGroup("b", 2, got = listOf("dana", "noa")),
            inGroup("c", 3, got = listOf("dana"), read = listOf("noa")),
            inGroup("d", 4, status = MessageStatus.PENDING),
            inGroup("e", 5, status = MessageStatus.FAILED),
        )
        val reach = ReadMarks.reaches(chat, members)
        assertEquals(ReadMarks.Reach.RECEIVED, reach["a"])
        assertEquals(ReadMarks.Reach.ON_SERVER, reach["b"], "tal's phone doesn't have it")
        assertEquals(ReadMarks.Reach.ON_SERVER, reach["c"])
        assertEquals(ReadMarks.Reach.SENDING, reach["d"])
        assertEquals(ReadMarks.Reach.FAILED, reach["e"])
        // Tal's phone gets the last one: all before it fill too; reading counts as having it.
        val later = chat + inGroup("f", 6, got = listOf("tal"), read = listOf("dana"))
        val after = ReadMarks.reaches(later, members)
        assertEquals(ReadMarks.Reach.RECEIVED, after["b"])
        assertEquals(ReadMarks.Reach.RECEIVED, after["c"])
        assertEquals(ReadMarks.Reach.ON_SERVER, after["f"], "noa's phone doesn't have the last one")
        // Someone who left the group, or isn't in it, is not waited for; alone in a group there is no one to wait for.
        assertEquals(ReadMarks.Reach.RECEIVED, ReadMarks.reaches(chat, listOf("dana", "noa"))["b"])
        assertEquals(ReadMarks.Reach.RECEIVED, ReadMarks.reaches(listOf(inGroup("a", 1)), emptyList())["a"])
        assertEquals(ReadMarks.Reach.ON_SERVER, ReadMarks.reaches(listOf(inGroup("a", 1)), members)["a"])
    }

    @Test
    fun oneToOneTheirFacesSitWhereTheyReadAndWhereTheirPhoneGot() {
        val a = mine("a", 1, MessageStatus.READ).copy(readAt = 50, deliveredAt = 40)
        val b = mine("b", 2, MessageStatus.DELIVERED).copy(deliveredAt = 60)
        val c = mine("c", 3, MessageStatus.SENT)
        val marks = ReadMarks.marks(listOf(a, theirs("t", 2), b, c))
        // They read a and then wrote t: their face sits under t.
        assertNull(marks["a"])
        assertEquals(listOf(ReadMarks.Mark("sharon", read = true, at = 2)), marks["t"])
        // t came before they read a: their face stays at a.
        val early = ReadMarks.marks(listOf(a.copy(status = MessageStatus.DELIVERED, readAt = null), theirs("t", 2), b, c))
        assertNull(early["t"])
        assertEquals(listOf(ReadMarks.Mark("sharon", read = false, at = 60)), marks["b"])
        assertNull(marks["c"])
        // They read on: one gap for both, the dashed circle under the ringed face.
        val read = ReadMarks.marks(listOf(a, b.copy(status = MessageStatus.READ, readAt = 70), c))
        assertNull(read["a"])
        assertEquals(listOf(ReadMarks.Mark("sharon", read = true, at = 70), ReadMarks.Mark("sharon", read = false, at = 60, under = true)), read["b"])
        // Their presence is hidden: no ringed face, the dashed circle where their phone got to.
        val hidden = ReadMarks.marks(listOf(a, b, c), hiddenReaders = setOf("sharon"))
        assertNull(hidden["a"])
        assertEquals(listOf(ReadMarks.Mark("sharon", read = false, at = 60)), hidden["b"])
        assertTrue(ReadMarks.marks(listOf(c, theirs("t", 4))).isEmpty(), "nothing got anywhere: no faces")
    }

    @Test
    fun inAGroupEachMembersFacesAndAGapOnlyUnderWhatShows() {
        val members = listOf("dana", "noa", "tal")
        val a = inGroup("a", 1, got = listOf("dana", "noa", "tal"), read = listOf("dana", "noa"))
        val b = inGroup("b", 2, got = listOf("noa", "tal"), read = listOf("noa"))
        val c = inGroup("c", 3, got = listOf("tal"))
        val marks = ReadMarks.marks(listOf(a, b, c), members)
        assertEquals(listOf(ReadMarks.Mark("dana", true, 201), ReadMarks.Mark("dana", false, 101, under = true)), marks["a"])
        assertEquals(listOf(ReadMarks.Mark("noa", true, 202), ReadMarks.Mark("noa", false, 102, under = true)), marks["b"])
        assertEquals(listOf(ReadMarks.Mark("tal", false, 103)), marks["c"])
        // A message with no gap of its own on screen: its faces sit under the one before it that has one.
        val moved = ReadMarks.marks(listOf(a, b, c), members) { it.id != "c" }
        assertEquals(listOf("noa", "noa", "tal"), moved["b"]!!.map { it.who })
        assertNull(moved["c"])
        // Someone who isn't a member any more shows no face.
        assertNull(ReadMarks.marks(listOf(a, b, c), listOf("dana", "noa"))["c"])
    }

    @Test
    fun facesStandSideBySideAndTheRestAsOneCount() {
        val ring = { who: String -> ReadMarks.Mark(who, true, 1) }
        val dashed = { who: String, under: Boolean -> ReadMarks.Mark(who, false, 1, under) }
        val gap = listOf(ring("a"), ring("b"), dashed("a", true), dashed("c", false))
        val slots = ReadMarks.slots(gap, most = 5)
        assertEquals(listOf(0, 1, 0, 2), gap.map { slots[it] }, "a dashed circle under its ringed face shares its place")
        assertEquals(0, ReadMarks.more(gap, 5))
        // No room for all: the first ones, and the rest together in the last place.
        val many = listOf(ring("a"), ring("b"), ring("c"), dashed("d", false), dashed("e", false), dashed("b", true))
        val tight = ReadMarks.slots(many, most = 3)
        assertEquals(listOf(0, 1, 2, 2, 2, 1), many.map { tight[it] })
        assertEquals(3, ReadMarks.more(many, 3))
        assertEquals(0, ReadMarks.more(many, 5))
    }
}
