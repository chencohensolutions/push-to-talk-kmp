package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.ClipContent
import com.chencohen.ptt.relay.TalkEvent
import com.chencohen.ptt.relay.TalkState
import com.chencohen.ptt.relay.TalkStateFrame
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Pushes while I film (2026-12-22, hen: "Silent, tap to hear"): seen, silent, heard after a tap or with earphones.
class FilmHushTest {
    @Test
    fun silentOnlyWhileFilmingWithoutEarphonesAndATapHoldsThroughARenewal() {
        val h = FilmHush()
        assertFalse(h.silent("a"))
        h.film(true)
        assertTrue(h.silent("a"))
        h.earphones = true
        assertFalse(h.silent("a"))
        h.earphones = false
        h.hear("a", true)
        assertFalse(h.silent("a"))
        assertTrue(h.silent("b"), "only the one I tapped")
        h.ends("a", 1_000)
        h.begins("a", 3_000)
        assertFalse(h.silent("a"), "they went on")
        h.ends("a", 5_000)
        h.begins("a", 5_000 + FilmHush.KEEP_MS + 1)
        assertTrue(h.silent("a"), "a new push is silent again")
        h.hear("a", true)
        h.film(false)
        h.film(true)
        assertTrue(h.silent("a"), "a new film")
    }

    // hen, 2026-12-28: "all the users should hear it on speakers, also the streamer".
    @Test
    fun theChatItGoesToLiveIsHeardAndTheOthersAreNot() {
        val h = FilmHush()
        h.aloud = "a"
        h.film(true)
        assertFalse(h.silent("a"))
        assertTrue(h.silent("b"))
        assertEquals(setOf("a"), h.chats)
        h.ends("a", 1_000)
        h.begins("a", 60_000)
        assertFalse(h.silent("a"), "not only the first one")
        h.aloud = null
        assertTrue(h.silent("a"))
    }

    @Test
    fun aPushToALiveFilmIsHeardByWhoFilms() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        bot.talk.filmAloud("hen")
        bot.talk.filming(true)
        val id = push(hen)
        assertTrue(bot.chat("hen").single { it.id == id }.clip!!.heard)
        assertTrue(bot.host.notified.isEmpty())
        hen.stop()
        bot.stop()
    }

    private fun TestScope.push(hen: TalkPhone): String {
        hen.work.launch { hen.talk.press("testbot") }
        advanceUntilIdle()
        val id = hen.state.talk.own!!.clip
        hen.mic.say(0, 10)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        return id
    }

    @Test
    fun aPushByItsClipIsSilentAndStaysUnheardWithANotice() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        bot.talk.filming(true)
        // A player turned down to nothing reads as muted by Android: it goes on, for its pictures.
        bot.rights.muted = true
        val id = push(hen)
        assertEquals(10, bot.speaker.played.single().size, "it goes on, silent")
        assertEquals(0.0, bot.speaker.gains.last())
        val theirs = bot.chat("hen").single { it.id == id }
        assertFalse(theirs.read)
        assertFalse(theirs.clip!!.heard)
        assertEquals(listOf(HeardStatus.SAVED_SILENT), bot.host.notifiedWhy)
        assertEquals(HeardStatus.SAVED_SILENT, hen.chat("testbot").single { it.id == id }.clip!!.heardBy["testbot"])
        // The film is over: the next one plays as always.
        bot.rights.muted = false
        bot.talk.filming(false)
        val next = push(hen)
        assertTrue(bot.chat("hen").single { it.id == next }.clip!!.heard)
        assertEquals(1, bot.host.notified.size)
        hen.stop()
        bot.stop()
    }

    @Test
    fun aTapTurnsItsSoundOnAndItCountsAsHeard() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        bot.talk.filming(true)
        bot.speaker.holds = true
        val id = push(hen)
        assertTrue(bot.state.talk.filmQuiet)
        bot.talk.hearWhileFilming("hen", true)
        advanceUntilIdle()
        assertEquals(null, bot.speaker.gains.last())
        assertEquals(setOf("hen"), bot.state.talk.filmHeard)
        assertEquals(HeardStatus.HEARING, hen.chat("testbot").single { it.id == id }.clip!!.heardBy["testbot"])
        bot.talk.hearWhileFilming("hen", false)
        assertEquals(0.0, bot.speaker.gains.last(), "off again")
        assertTrue(bot.host.notified.isEmpty())
        hen.stop()
        bot.stop()
    }

    @Test
    fun withEarphonesItPlaysAsAlways() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        bot.talk.earphones(true)
        bot.talk.filming(true)
        assertFalse(bot.state.talk.filmQuiet)
        val id = push(hen)
        assertTrue(bot.speaker.gains.isEmpty())
        assertTrue(bot.chat("hen").single { it.id == id }.clip!!.heard)
        hen.stop()
        bot.stop()
    }

    private val burst = "ab".repeat(16)

    /** hen's push into the room bot is in, 30 packets of it said. */
    private suspend fun TestScope.inRoom(bot: TalkPhone, room: FakeRoom) {
        bot.messaging.live.warm("hen")
        advanceTimeBy(100)
        room.listener!!.joined("hen.1")
        bot.talk.receiveClip("hen", "hen", ClipContent(burst, ByteArray(32) { 3 }, ClipContent.BURST, sentAt = bot.clock), bot.clock, outgoingCopy = false)
        bot.talk.onFrame(TalkStateFrame(TalkState(TalkEvent.STARTED, burst, "hen", 1, peer = "hen", startedAt = bot.clock)))
        room.heard += "hen.1"
        advanceTimeBy(200)
        room.says("hen.1", List(30) { byteArrayOf(7, it.toByte(), 0) })
    }

    private suspend fun ends(bot: TalkPhone) = bot.talk.onFrame(TalkStateFrame(TalkState(TalkEvent.ENDED, burst, "hen", 1, peer = "hen")))

    @Test
    fun throughTheRoomItsVoiceIsSilentAndKeptWholeToPlayLater() = runTest {
        val (server, hen, bot) = pairedPhones("testbot")
        server.liveTalk = true
        val room = FakeRoom().also { bot.messaging.live.transport = it }
        bot.talk.filming(true)
        inRoom(bot, room)
        assertTrue(room.hushed, "from its first word")
        ends(bot)
        advanceTimeBy(500)
        val m = bot.chat("hen").single { it.id == burst }
        assertFalse(m.read)
        assertFalse(m.clip!!.heard)
        assertTrue(m.clip!!.kept)
        assertEquals(30L * TalkAudioFormat.FRAME_MS, m.clip!!.durationMs)
        assertEquals(listOf(HeardStatus.SAVED_SILENT), bot.host.notifiedWhy)
        hen.stop()
        bot.stop()
    }

    @Test
    fun throughTheRoomATapIsHeardFromThere() = runTest {
        val (server, hen, bot) = pairedPhones("testbot")
        server.liveTalk = true
        val room = FakeRoom().also { bot.messaging.live.transport = it }
        bot.talk.filming(true)
        inRoom(bot, room)
        bot.talk.hearWhileFilming("hen", true)
        runCurrent()
        assertFalse(room.hushed)
        ends(bot)
        advanceTimeBy(500)
        val m = bot.chat("hen").single { it.id == burst }
        assertTrue(m.read)
        assertTrue(m.clip!!.heard)
        assertTrue(bot.host.notified.isEmpty())
        hen.stop()
        bot.stop()
    }
}
