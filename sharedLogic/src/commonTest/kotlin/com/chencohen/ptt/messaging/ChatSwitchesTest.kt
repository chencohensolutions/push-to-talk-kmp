package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Refactor step 8: a chat's own switches in TalkSettings, set in one place. */
class ChatSwitchesTest {
    @Test
    fun eachSwitchIsItsOwnSet() {
        var s = TalkSettings()
        for (switch in ChatSwitch.entries) {
            s = ChatSwitches.with(s, switch, "dana", true)
            assertTrue(ChatSwitches.isOn(s, switch, "dana"))
            assertFalse(ChatSwitches.isOn(s, switch, "omer"))
        }
        assertEquals(setOf("dana"), s.notifyOnly)
        assertEquals(setOf("dana"), s.urgentThroughDnd)
        assertEquals(setOf("dana"), s.urgentLoud)
        assertEquals(setOf("dana"), s.videosLater)
        assertEquals(setOf("dana"), s.keepVoice)
        assertEquals(setOf("dana"), s.keepVideo)
        assertEquals(setOf("dana"), s.bothLiveCall)
        s = ChatSwitches.with(s, ChatSwitch.KEEP_VIDEO, "dana", false)
        assertEquals(emptySet(), s.keepVideo)
        assertEquals(setOf("dana"), s.keepVoice)
    }

    @Test
    fun videosComeAtOnceUnlessTurnedOff() {
        // On by default (2026-12-04, hen); the switch turned off keeps the chat in videosLater.
        assertTrue(TalkSettings().videosAtOnceIn("dana"))
        val s = ChatSwitches.with(TalkSettings(), ChatSwitch.VIDEOS_LATER, "dana", true)
        assertFalse(s.videosAtOnceIn("dana"))
        assertTrue(s.videosAtOnceIn("omer"))
    }

    @Test
    fun liveTypingIsTheChatsOwnChoice() {
        val s = ChatSwitches.withLiveTyping(TalkSettings(liveTyping = true), "dana", false)
        assertFalse(s.liveTypingTo("dana"))
        assertTrue(ChatSwitches.withLiveTyping(s, "dana", true).liveTypingTo("dana"))
    }
}
