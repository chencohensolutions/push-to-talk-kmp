package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The one in-place writing box: its phases, and what each part of the screen does at one progress. */
class ReplyBoxTest {
    private val chat = ReplyBox.Place.Chat
    private val page = ReplyBox.Place.Page

    @Test
    fun opensArrivesAndGoesBack() {
        var box = ReplyBox()
        assertNull(box.key)
        box = box.ask("m", "b", chat)
        assertEquals(ReplyBox.Phase.Opening, box.phase)
        assertEquals(ReplyRef("m", "b"), box.target)
        assertTrue(box.isIn(chat))
        assertFalse(box.isIn(page))
        box = box.arrived()
        assertEquals(ReplyBox.Phase.Open, box.phase)
        box = box.cancel()
        assertEquals(ReplyBox.Phase.Cancelling, box.phase)
        // Still the same box (its slot stays while it goes back).
        assertEquals(ReplyRef("m", "b"), box.target)
        box = box.settled()
        assertEquals(ReplyBox.Phase.Closed, box.phase)
        assertNull(box.target)
        assertNull(box.key)
    }

    @Test
    fun askingWhereItIsOpenOnlyFocusesItAgain() {
        var box = ReplyBox().ask("m", "", chat).arrived()
        val key = box.key
        val asks = box.asks
        box = box.ask("m", "", chat)
        assertEquals(ReplyBox.Phase.Open, box.phase)
        assertEquals(key, box.key)
        assertEquals(asks + 1, box.asks)
        // While it is still on its way in, too.
        var coming = ReplyBox().ask("m", "", chat)
        coming = coming.ask("m", "", chat)
        assertEquals(ReplyBox.Phase.Opening, coming.phase)
    }

    @Test
    fun everyOpeningHasItsOwnKeyAndTheSentWordsKeepIt() {
        var box = ReplyBox().ask("m", "b", chat)
        val first = assertNotNull(box.key)
        box = box.cancel().settled().ask("m", "b", chat)
        val second = assertNotNull(box.key)
        assertNotEquals(first, second)
        // The words kept for the thread are under one key however often it opens.
        assertEquals(ReplyBox.wordsKey(first), ReplyBox.wordsKey(second))
        box = box.arrived().send("see you", 500)
        assertEquals(ReplyBox.Phase.Sending, box.phase)
        assertEquals(SentBox(second, "m", "b", "see you", 500), box.sent)
        // Turned into its reply in one move: the box is gone (no key, not in the chat any more).
        box = box.settled()
        assertEquals(ReplyBox.Phase.Closed, box.phase)
        assertNull(box.key)
        assertFalse(box.isIn(chat))
    }

    @Test
    fun onlyAnOpenBoxWithWordsSends() {
        val coming = ReplyBox().ask("m", "", chat)
        assertEquals(coming, coming.send("early", 1))
        val open = coming.arrived()
        assertEquals(open, open.send("   ", 1))
        assertEquals(ReplyBox(), ReplyBox().send("nothing open", 1))
    }

    @Test
    fun oneBoxAtATime() {
        // Another thread asked for while one is open: that one goes back first, then the new one opens.
        var box = ReplyBox().ask("m", "a", chat).arrived()
        box = box.ask("n", "", chat)
        assertEquals(ReplyBox.Phase.Cancelling, box.phase)
        assertEquals(ReplyRef("m", "a"), box.target)
        box = box.settled()
        assertEquals(ReplyBox.Phase.Opening, box.phase)
        assertEquals(ReplyRef("n", ""), box.target)
        // Asked for while a Send is turning into its reply: opened once that is over, never a second box.
        box = box.arrived().send("hi", 1).ask("m", "a", page)
        assertEquals(ReplyBox.Phase.Sending, box.phase)
        box = box.settled()
        assertEquals(ReplyBox.Phase.Opening, box.phase)
        assertEquals(page, box.place)
        assertEquals(ReplyRef("m", "a"), box.target)
    }

    @Test
    fun aCancelledBoxOpensAgain() {
        var box = ReplyBox().ask("m", "b", chat).arrived().cancel().settled()
        val asks = box.asks
        box = box.ask("m", "b", chat)
        assertEquals(ReplyBox.Phase.Opening, box.phase)
        assertTrue(box.asks > asks)
        // Cancelled on its way in: it turns back from where it is.
        assertEquals(ReplyBox.Phase.Cancelling, box.cancel().phase)
    }

    @Test
    fun openingIsOneMove() {
        val composer = BoxRect(100f, 900f, 300f, 40f)
        val slot = BoxRect(20f, 500f, 280f, 44f)
        val opening = ReplyBox.Phase.Opening
        val chat = ReplyBox.Place.Chat
        val page = ReplyBox.Place.Page
        // At the start nothing has moved: the box is the composer's, its slot has no height. The chat keeps its start laid
        // out through the move (the composer's room, no keyboard room, the + beside the box) and its rows are drawn going
        // up to where the end will have them: the keyboard's room less what the bottom gives up under them.
        assertEquals(composer, ReplyBoxMotion.frame(opening, 0f, composer, slot, null))
        assertEquals(0f, ReplyBoxMotion.slot(opening, 0f))
        assertTrue(ReplyBoxMotion.opensHeld(chat))
        assertEquals(1f, ReplyBoxMotion.composerRoom(opening, chat))
        assertEquals(0, ReplyBoxMotion.keyboardRoom(opening, chat, 819, 0, 400))
        assertEquals(1f, ReplyBoxMotion.composerSide(opening, 0f, chat))
        // (hen's S25, 19:05: a keyboard 777 px over the navigation bar, the main box's seat 181, the buttons 245: 351 up.)
        val rise = ReplyBoxMotion.openRise(keyboardFrom = 0, keyboardTo = 777, composer = 181, buttons = 245)
        assertEquals(351f, rise)
        assertEquals(0f, ReplyBoxMotion.openShift(0f, rise) + 0f)
        assertEquals(-175.5f, ReplyBoxMotion.openShift(0.5f, rise))
        assertEquals(-351f, ReplyBoxMotion.openShift(1f, rise))
        // Never back down on the way: each step is further up.
        var last = 0f
        for (i in 1..20) { val y = ReplyBoxMotion.openShift(i / 20f, rise); assertTrue(y < last); last = y }
        // With no keyboard to come (another window's), only the main box's room goes.
        assertEquals(-181f, ReplyBoxMotion.openRise(keyboardFrom = 0, keyboardTo = 0, composer = 181, buttons = 245))
        // A keyboard up already (the main box was written in): its room stays laid out, the button row is folded already,
        // and only the main box's room goes.
        assertEquals(819, ReplyBoxMotion.keyboardRoom(opening, chat, 819, 819, 819))
        assertEquals(-181f, ReplyBoxMotion.openRise(keyboardFrom = 777, keyboardTo = 777, composer = 181, buttons = 0))
        // The progress is the keyboard's own way, its last pixels counting as come.
        assertEquals(0f, ReplyBoxMotion.openProgress(now = 0, from = 0, full = 800))
        assertEquals(0.5f, ReplyBoxMotion.openProgress(now = 392, from = 0, full = 800))
        assertEquals(1f, ReplyBoxMotion.openProgress(now = 790, from = 0, full = 800))
        assertEquals(1f, ReplyBoxMotion.openProgress(now = 800, from = 800, full = 800))
        // The + fades as the box leaves and is gone while it is open.
        assertEquals(0.75f, ReplyBoxMotion.composerSide(opening, 0.25f, chat))
        assertEquals(0f, ReplyBoxMotion.composerSide(ReplyBox.Phase.Open, 1f, chat))
        // Arrived: the end's layout, in one frame (the keyboard's whole room, no composer room).
        assertEquals(0f, ReplyBoxMotion.composerRoom(ReplyBox.Phase.Open, chat))
        assertEquals(819, ReplyBoxMotion.keyboardRoom(ReplyBox.Phase.Open, chat, 819, 0, 810))
        // (A keyboard that comes after the box has opened is followed as it comes.)
        assertEquals(null, ReplyBoxMotion.keyboardRoom(ReplyBox.Phase.Open, chat, 819, 0, 300))
        assertEquals(null, ReplyBoxMotion.keyboardRoom(ReplyBox.Phase.Open, chat, 0, 0, 0))
        assertEquals(null, ReplyBoxMotion.keyboardRoom(ReplyBox.Phase.Closed, chat, 819, 0, 819))
        // The message page's opening lays out its end at once, as before, its content drawn from where it was.
        assertFalse(ReplyBoxMotion.opensHeld(page))
        assertEquals(0f, ReplyBoxMotion.composerRoom(opening, page))
        assertEquals(819, ReplyBoxMotion.keyboardRoom(opening, page, 819, 0, 0))
        assertEquals(-300f, ReplyBoxMotion.listShift(opening, 0f, from = 1000f, now = 1300f))
        // Halfway everything is halfway, together.
        assertEquals(BoxRect(60f, 700f, 290f, 42f), ReplyBoxMotion.frame(opening, 0.5f, composer, slot, null))
        assertEquals(0.5f, ReplyBoxMotion.slot(opening, 0.5f))
        assertEquals(-150f, ReplyBoxMotion.listShift(opening, 0.5f, from = 1000f, now = 1300f))
        assertEquals(22, ReplyBoxMotion.seatHeight(opening, 0.5f, isBox = true, held = false, boxHeight = 44, full = 44))
        // At the end the box is in its slot, which is whole, and the composer has given up its room.
        assertEquals(slot, ReplyBoxMotion.frame(opening, 1f, composer, slot, null))
        assertEquals(1f, ReplyBoxMotion.slot(opening, 1f))
        assertFalse(ReplyBoxMotion.composerShown(opening))
        // Cancelling is the same path, read backwards.
        assertEquals(ReplyBoxMotion.frame(opening, 0.3f, composer, slot, null), ReplyBoxMotion.frame(ReplyBox.Phase.Cancelling, 0.3f, composer, slot, null))
        assertEquals(ReplyBoxMotion.slot(opening, 0.3f), ReplyBoxMotion.slot(ReplyBox.Phase.Cancelling, 0.3f))
        // Going back lays out its end at once too (the composer's room whole), the list drawn from where it was: at its
        // start (progress 1) all the way, at its end (0) not at all.
        assertEquals(1f, ReplyBoxMotion.composerRoom(ReplyBox.Phase.Cancelling, chat))
        assertEquals(0, ReplyBoxMotion.keyboardRoom(ReplyBox.Phase.Cancelling, chat, 0, 0, 500))
        // The + comes back as the box comes home (going back reads its progress from 1 to 0).
        assertEquals(0f, ReplyBoxMotion.composerSide(ReplyBox.Phase.Cancelling, 1f, chat))
        assertEquals(1f, ReplyBoxMotion.composerSide(ReplyBox.Phase.Cancelling, 0f, chat))
        assertEquals(-200f, ReplyBoxMotion.listShift(ReplyBox.Phase.Cancelling, 1f, from = 1000f, now = 1200f))
        assertEquals(0f, ReplyBoxMotion.listShift(ReplyBox.Phase.Cancelling, 0f, from = 1000f, now = 1200f) + 0f)
    }

    @Test
    fun theTravellingBoxGoesOnAStraightLine() {
        // The box in its seat is itself on its way while the box travels to it: the rows are drawn going up 351 px, its
        // seat grows 150 px under the tray's last reply, the 73 px line of faces under the tray folds away. Where it will
        // be at the end is the same from every frame, so the box's line to it is straight.
        val composer = BoxRect(35f, 1890f, 420f, 144f)
        val rise = 351f
        fun seatedTop(p: Float) = 1700f + ReplyBoxMotion.openShift(p, rise) - 150f * p - 73f * (1f - p)
        val end = seatedTop(1f)
        val steps = (0..10).map { it / 10f }
        val tops = steps.map { p ->
            val ahead = ReplyBoxMotion.ahead(ReplyBoxMotion.openShift(p, rise), ReplyBoxMotion.openShift(1f, rise), growLeft = (150f * (1f - p)).toInt(), facesNow = (73f * (1f - p)).toInt(), facesEnd = 0, glideLeft = 0f)
            val to = BoxRect(60f, seatedTop(p) + ahead, 400f, 144f)
            assertEquals(end, to.top, 1.5f)
            ReplyBoxMotion.straight(p, composer, to)!!
        }
        // Equal steps of the progress are equal steps on the screen, in x and in y, always the same way.
        val dy = tops.zipWithNext { a, b -> b.top - a.top }
        val dx = tops.zipWithNext { a, b -> b.left - a.left }
        dy.forEach { assertEquals(dy[0], it, 2f); assertTrue(it < 0f) }
        dx.forEach { assertEquals(2.5f, it, 0.01f) }
        assertEquals(composer, tops.first())
        assertEquals(end, tops.last().top, 0.01f)
        // Going back is the same line, read from 1 to 0.
        val open = BoxRect(60f, 1306f, 400f, 144f)
        assertEquals(open, ReplyBoxMotion.straight(1f, composer, open))
        assertEquals(composer, ReplyBoxMotion.straight(0f, composer, open))
        assertEquals(1598f, ReplyBoxMotion.straight(0.5f, composer, open)!!.top)
    }

    @Test
    fun aSlotHeldByWhatGrowsAroundItIsWhole() {
        // A tray of only the box, or a later part the box starts, grows as one: the seat inside doesn't grow a second time.
        assertEquals(44, ReplyBoxMotion.seatHeight(ReplyBox.Phase.Opening, 0.2f, isBox = true, held = true, boxHeight = 44, full = 44))
    }

    @Test
    fun sendTurnsTheBoxIntoItsChipThenTheMainBoxComesUp() {
        val slot = BoxRect(20f, 500f, 280f, 44f)
        val chip = BoxRect(20f, 496f, 90f, 30f)
        val sending = ReplyBox.Phase.Sending
        assertEquals(slot, ReplyBoxMotion.frame(sending, 0f, null, slot, chip))
        assertEquals(chip, ReplyBoxMotion.frame(sending, 1f, null, slot, chip))
        // Until the chip is laid out the box waits where it is.
        assertEquals(slot, ReplyBoxMotion.frame(sending, 0.7f, null, slot, null))
        assertEquals(0f, ReplyBoxMotion.morph(sending, 0f))
        assertEquals(1f, ReplyBoxMotion.morph(sending, 1f))
        assertEquals(0f, ReplyBoxMotion.morph(ReplyBox.Phase.Opening, 0.6f))
        // The seat goes from the box's height to the chip's; a seat that never held the box grows from nothing, and a
        // box that stays beside its chip closes by as much.
        assertEquals(44, ReplyBoxMotion.seatHeight(sending, 0f, isBox = false, held = false, boxHeight = 44, full = 30))
        assertEquals(37, ReplyBoxMotion.seatHeight(sending, 0.5f, isBox = false, held = false, boxHeight = 44, full = 30))
        assertEquals(30, ReplyBoxMotion.seatHeight(sending, 1f, isBox = false, held = false, boxHeight = 44, full = 30))
        assertEquals(15, ReplyBoxMotion.seatHeight(sending, 0.5f, isBox = false, held = false, boxHeight = -1, full = 30))
        assertEquals(22, ReplyBoxMotion.seatHeight(sending, 0.5f, isBox = true, held = false, boxHeight = 44, full = 44))
        // Send is one move to the end as it is laid out: the main box is at its place, whole, from the start (the keyboard
        // uncovers it), and the list is drawn from where it was to where it ends by the same progress.
        assertTrue(ReplyBoxMotion.composerShown(sending))
        assertEquals(1f, ReplyBoxMotion.composerRoom(sending, ReplyBox.Place.Chat))
        assertEquals(0, ReplyBoxMotion.keyboardRoom(sending, ReplyBox.Place.Chat, 0, 0, 500))
        assertEquals(1f, ReplyBoxMotion.composerSide(sending, 0.3f, ReplyBox.Place.Chat))
        assertEquals(-600f, ReplyBoxMotion.listShift(sending, 0f, from = 1000f, now = 1600f))
        assertEquals(-150f, ReplyBoxMotion.listShift(sending, 0.75f, from = 1000f, now = 1600f))
        assertEquals(0f, ReplyBoxMotion.listShift(sending, 1f, from = 1000f, now = 1600f) + 0f)
        assertEquals(0f, ReplyBoxMotion.listShift(ReplyBox.Phase.Open, 0f, from = 1000f, now = 1600f))
        // The box rides with the list: with no turn of its own (the chip where the box was, as the list has it) it moves
        // exactly as the list does, frame by frame.
        val sentAt = BoxRect(20f, 1000f, 300f, 50f)
        for (q in listOf(0f, 0.3f, 0.7f, 1f)) {
            val shift = ReplyBoxMotion.listShift(sending, q, from = 1000f, now = 1600f)
            val chipNow = BoxRect(20f, 1600f + shift, 300f, 50f)
            assertEquals(chipNow, ReplyBoxMotion.sendFrame(q, sentAt, chipNow, from = 1000f, now = 1600f))
        }
        // The line of faces under my last message folds away while a reply is written, and comes back in the move that ends it.
        assertEquals(1f, ReplyBoxMotion.facesShown(ReplyBox.Phase.Closed, 0f))
        assertEquals(0.75f, ReplyBoxMotion.facesShown(ReplyBox.Phase.Opening, 0.25f))
        assertEquals(0f, ReplyBoxMotion.facesShown(ReplyBox.Phase.Open, 1f))
        assertEquals(0.75f, ReplyBoxMotion.facesShown(ReplyBox.Phase.Cancelling, 0.25f))
        assertEquals(0.4f, ReplyBoxMotion.facesShown(sending, 0.4f))
        // Its progress never runs ahead of the keyboard (the list would go under it), nor faster than its own ease.
        assertEquals(0.255f, ReplyBoxMotion.sendProgress(0.9f, imeNow = 600, imeFrom = 800), 0.001f)
        // Its last pixels count as landed: exactly 1 there, never a few hundredths short.
        assertEquals(1f, ReplyBoxMotion.sendProgress(1f, imeNow = 15, imeFrom = 800))
        assertEquals(0.4f, ReplyBoxMotion.sendProgress(0.4f, imeNow = 0, imeFrom = 800))
        assertEquals(0.4f, ReplyBoxMotion.sendProgress(0.4f, imeNow = 0, imeFrom = 0))
    }

    @Test
    fun aPlaceNotKnownIsLeftOut() {
        val slot = BoxRect(20f, 500f, 280f, 44f)
        // The composer in another window (the floating chat): the box is simply at its slot.
        assertEquals(slot, ReplyBoxMotion.frame(ReplyBox.Phase.Opening, 0.4f, null, slot, null))
        assertNull(ReplyBoxMotion.frame(ReplyBox.Phase.Open, 1f, slot, slot, null))
        assertNull(ReplyBoxMotion.frame(ReplyBox.Phase.Closed, 0f, slot, slot, null))
    }

    @Test
    fun rectsAreNeverMirrored() {
        val a = BoxRect(10f, 20f, 100f, 40f)
        assertEquals(BoxRect(15f, 17f, 100f, 40f), a.moved(5f, -3f))
        assertEquals(a, BoxRect.lerp(a, BoxRect(0f, 0f, 0f, 0f), 0f))
    }
}
