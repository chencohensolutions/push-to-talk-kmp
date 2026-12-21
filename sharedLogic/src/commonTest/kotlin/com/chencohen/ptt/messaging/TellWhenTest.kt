package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TellWhenTest {
    private fun mine(id: String, at: Long, status: MessageStatus) = TextMessage(id, "dana", outgoing = true, body = id, at = at, status = status)
    private fun theirs(id: String, at: Long) = TextMessage(id, "dana", outgoing = false, body = id, at = at)

    @Test
    fun itArrivesCoversWhatWaitsAndTellsOnceTheLastArrived() {
        // 2026-12-17 (hen): Dana's phone is off, two of mine wait on the server.
        val chat = listOf(theirs("a", 1), mine("b", 2, MessageStatus.DELIVERED), mine("c", 3, MessageStatus.SENT), mine("d", 4, MessageStatus.SENT))
        val ask = TellWhen.ask(TellKind.ARRIVES, chat, null)
        assertEquals(TellAsk("b", 2), ask)
        assertNull(TellWhen.due("dana", TellKind.ARRIVES, ask, chat, null))
        // Only the first arrived: not yet.
        val one = chat.map { if (it.id == "c") it.copy(status = MessageStatus.DELIVERED) else it }
        assertNull(TellWhen.due("dana", TellKind.ARRIVES, ask, one, null))
        // Her phone is back: both arrived, one notice for the two.
        val back = one.map { if (it.id == "d") it.copy(status = MessageStatus.DELIVERED) else it }
        val notice = TellWhen.due("dana", TellKind.ARRIVES, ask, back, null)!!
        assertEquals(2, notice.count)
        assertEquals("d", notice.last.id)
        assertNull(notice.reader)
    }

    @Test
    fun nothingWaitingCoversTheNextMessage() {
        val chat = listOf(mine("a", 1, MessageStatus.DELIVERED), theirs("b", 2))
        val ask = TellWhen.ask(TellKind.ARRIVES, chat, null)
        assertEquals(TellAsk("a", 1), ask)
        assertNull(TellWhen.due("dana", TellKind.ARRIVES, ask, chat, null), "nothing to tell yet")
        val next = chat + mine("c", 3, MessageStatus.SENT)
        assertNull(TellWhen.due("dana", TellKind.ARRIVES, ask, next, null))
        assertEquals(1, TellWhen.due("dana", TellKind.ARRIVES, ask, next.map { if (it.id == "c") it.copy(status = MessageStatus.DELIVERED) else it }, null)?.count)
    }

    @Test
    fun failedCallsAndDeletedDontCount() {
        val call = mine("x", 3, MessageStatus.SENT).copy(call = CallEntry(video = false, outcome = CallOutcome.ANSWERED))
        val chat = listOf(mine("a", 1, MessageStatus.DELIVERED), mine("f", 2, MessageStatus.FAILED), call)
        val ask = TellWhen.ask(TellKind.ARRIVES, chat, null)
        assertEquals(emptyList(), TellWhen.covered(ask, chat))
    }

    @Test
    fun readsFiresOnTheReceiptForMyLatestAndAReplyClosesWhatCameBefore() {
        val chat = listOf(mine("a", 1, MessageStatus.DELIVERED), theirs("b", 2), mine("c", 3, MessageStatus.DELIVERED), mine("d", 4, MessageStatus.DELIVERED))
        // Their reply after "a": only c and d wait to be read.
        val ask = TellWhen.ask(TellKind.READS, chat, null)
        assertEquals(TellAsk("b", 2), ask)
        assertNull(TellWhen.due("dana", TellKind.READS, ask, chat, null))
        assertNull(TellWhen.due("dana", TellKind.READS, ask, chat.map { if (it.id == "c") it.copy(status = MessageStatus.READ) else it }, null), "not my latest")
        val read = chat.map { if (it.id >= "c") it.copy(status = MessageStatus.READ) else it }
        val notice = TellWhen.due("dana", TellKind.READS, ask, read, null)!!
        assertEquals(2, notice.count)
        assertEquals("d", notice.last.id)
    }

    @Test
    fun inAGroupItArrivesAtEveryoneAndTheFirstReaderIsNamed() {
        val members = listOf("dana", "sharon")
        fun g(id: String, at: Long, delivered: Map<String, Long> = emptyMap(), read: Map<String, Long> = emptyMap()) =
            TextMessage(id, "group:g1", outgoing = true, body = id, at = at, status = MessageStatus.SENT, deliveredTo = delivered, readBy = read)
        val chat = listOf(g("a", 1, delivered = mapOf("dana" to 5)))
        val arrives = TellWhen.ask(TellKind.ARRIVES, chat, members)
        assertNull(arrives.after, "not at everyone yet")
        assertNull(TellWhen.due("group:g1", TellKind.ARRIVES, arrives, chat, members))
        val everyone = listOf(g("a", 1, delivered = mapOf("dana" to 5, "sharon" to 6)))
        assertEquals(1, TellWhen.due("group:g1", TellKind.ARRIVES, arrives, everyone, members)?.count)

        val reads = TellWhen.ask(TellKind.READS, everyone, members)
        val readBoth = listOf(g("a", 1, delivered = mapOf("dana" to 5, "sharon" to 6), read = mapOf("sharon" to 7, "dana" to 9)))
        assertEquals("sharon", TellWhen.due("group:g1", TellKind.READS, reads, readBoth, members)?.reader)
    }

    @Test
    fun bothAtOnceTellOnlyTheReading() {
        val chat = listOf(mine("a", 1, MessageStatus.SENT))
        val arrives = mapOf("dana" to TellWhen.ask(TellKind.ARRIVES, chat, null))
        val reads = mapOf("dana" to TellWhen.ask(TellKind.READS, chat, null))
        val fired = TellWhen.dueAll(arrives, reads, mapOf("dana" to listOf(mine("a", 1, MessageStatus.READ))) ) { null }
        assertEquals(listOf(TellKind.ARRIVES, TellKind.READS), fired.map { it.kind }, "both turn off")
        assertEquals(listOf(TellKind.READS), TellWhen.toTell(fired).map { it.kind })
    }

    @Test
    fun theChipOffersTellMeAfterAMinuteOnTheWay() {
        val sent = mine("a", 1_000, MessageStatus.SENT)
        assertEquals(TellChip.NONE, TellWhen.chip(sent, ReadMarks.Reach.ON_SERVER, false, 1_000 + 59_999))
        assertEquals(1_000 + TellWhen.CHIP_AFTER_MS, TellWhen.chipChangesAt(sent, ReadMarks.Reach.ON_SERVER, false, 1_000 + 59_999))
        assertEquals(TellChip.OFFER, TellWhen.chip(sent, ReadMarks.Reach.ON_SERVER, false, 1_000 + 60_000))
        assertNull(TellWhen.chipChangesAt(sent, ReadMarks.Reach.ON_SERVER, false, 1_000 + 60_000))
        assertEquals(TellChip.OFFER, TellWhen.chip(sent, ReadMarks.Reach.SENDING, false, 1_000 + 60_000), "still on this phone")
        // Tapped: teal until it arrives; then nothing.
        assertEquals(TellChip.ON, TellWhen.chip(sent, ReadMarks.Reach.ON_SERVER, true, 1_000))
        assertEquals(TellChip.NONE, TellWhen.chip(sent, ReadMarks.Reach.RECEIVED, true, 1_000 + 60_000))
        assertEquals(TellChip.NONE, TellWhen.chip(sent, ReadMarks.Reach.FAILED, false, 1_000 + 60_000))
        assertEquals(TellChip.NONE, TellWhen.chip(theirs("b", 1), null, false, 100_000))
    }

    @Test
    fun theButtonShowsTheAsksAfterEverythingElse() {
        val talk = TalkSettings(tellArrives = mapOf("dana" to TellAsk()), tellReads = mapOf("dana" to TellAsk()))
        val view = ChatOptions.view(talk, "dana", 1_000L, 0)
        assertEquals(listOf(OptionChipKind.TELL_ARRIVES, OptionChipKind.TELL_READS), view.chips.map { it.kind })
        val quiet = talk.copy(tones = ChatTones.set(emptyMap(), "dana", Tone.QUIET, 1_000L))
        assertEquals(OptionChipKind.QUIET, ChatOptions.view(quiet, "dana", 1_000L, 0).chips.first().kind)
        assertEquals(emptyList(), ChatOptions.view(TalkSettings(), "dana", 1_000L, 0).chips)
    }

    @Test
    fun aNewMessageLeavesTheChipUnderTheOneBeforeUntilItsMinuteIsUp() {
        val a = mine("a", 1_000, MessageStatus.SENT)
        val b = mine("b", 100_000, MessageStatus.SENT)
        val onWay = { _: String -> ReadMarks.Reach.ON_SERVER }
        // Sent a moment ago: the chip stays under a (also with It arrives on).
        assertEquals("a", TellWhen.chipOn(listOf(a, b), onWay, false, 100_500)?.id)
        assertEquals("a", TellWhen.chipOn(listOf(a, b), onWay, true, 100_500)?.id)
        assertEquals(100_000 + TellWhen.CHIP_AFTER_MS, TellWhen.chipOnChangesAt(listOf(a, b), onWay, 100_500))
        // Its minute up: the chip moves to b.
        assertEquals("b", TellWhen.chipOn(listOf(a, b), onWay, false, 160_000)?.id)
        // A first message: no chip until its minute, also asked.
        assertNull(TellWhen.chipOn(listOf(b), onWay, true, 100_500))
        // The one before arrived: nothing to keep.
        val got = { id: String -> if (id == "a") ReadMarks.Reach.RECEIVED else ReadMarks.Reach.ON_SERVER }
        assertNull(TellWhen.chipOn(listOf(a, b), got, false, 100_500))
    }
}
