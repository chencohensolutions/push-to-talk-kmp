package com.chencohen.ptt.talk

import com.chencohen.ptt.talk.live.Surface
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Seeing a contact's Talk volume in their chat before pushing (2026-12-13, hen: "i want to see the volume at sharon
// phone on the chat, before sending", "only when i enter the chat", "i don't want her to send me the volume when both
// of us in background").
class VolumeShareTest {
    /** A phone whose pushes would play at [share] of the most. */
    private class Expected(var share: Double) : TalkVolume by FakeVolume(5) {
        var asked = 0
        override fun expectedShare(talkVolume: Double?): Double {
            asked++
            return share
        }
    }

    @Test
    fun theirVolumeComesWhenIEnterTheirChatAndAsItChangesWhileIAmThere() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        val volume = Expected(0.4)
        bot.messaging.talk.volume = volume
        bot.messaging.volumeChanged()
        advanceTimeBy(5_000)
        assertNull(hen.state.volume["testbot"], "nothing while I'm not in their chat")
        assertEquals(0, volume.asked)

        hen.messaging.showing(Surface.CHAT, "testbot")
        advanceTimeBy(3_000)
        assertEquals(40, hen.state.volume["testbot"]?.percent, "told as I entered")
        assertTrue(hen.state.volume.getValue("testbot").fresh(hen.clock))

        volume.share = 0.6
        bot.messaging.volumeChanged()
        advanceTimeBy(3_000)
        assertEquals(60, hen.state.volume["testbot"]?.percent, "a change while I'm there")

        hen.messaging.showing(Surface.CHAT, null)
        advanceTimeBy(3_000)
        volume.share = 0.9
        bot.messaging.volumeChanged()
        advanceTimeBy(40_000)
        assertEquals(60, hen.state.volume["testbot"]?.percent, "not after I left")

        hen.messaging.showing(Surface.CHAT, "testbot")
        advanceTimeBy(3_000)
        assertEquals(90, hen.state.volume["testbot"]?.percent, "again as I come back")
        // The "I'm here" news repeats while the chat is open: leave it, so the test can end.
        hen.messaging.showing(Surface.CHAT, null)
        hen.stop()
        bot.stop()
    }

    @Test
    fun nothingGoesWithTheSwitchOff() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        bot.messaging.talk.volume = Expected(0.4)
        bot.messaging.setTalkSettings(bot.messaging.talkSettings().copy(shareTalkVolume = false))
        hen.messaging.showing(Surface.CHAT, "testbot")
        advanceTimeBy(5_000)
        assertNull(hen.state.volume["testbot"])
        hen.messaging.showing(Surface.CHAT, null)
        hen.stop()
        bot.stop()
    }
}
