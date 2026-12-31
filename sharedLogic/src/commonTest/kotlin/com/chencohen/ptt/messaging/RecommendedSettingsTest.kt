package com.chencohen.ptt.messaging

import com.chencohen.ptt.settings.KeyValueStore
import com.chencohen.ptt.settings.PttSettings
import com.chencohen.ptt.talk.CatchUpMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The settings reorganization (2026-12-06, hen): Show I've read in new chats, and Use recommended settings. */
class RecommendedSettingsTest {
    @Test
    fun showReadFollowsTheChatThenTheDefault() {
        val s = TalkSettings()
        assertTrue(s.showsReadTo("dana"))
        // The default off: chats there were then (readKnown) go on showing, a new one doesn't.
        val off = s.copy(showReadNew = false, readKnown = setOf("dana"))
        assertTrue(off.showsReadTo("dana"))
        assertFalse(off.showsReadTo("omer"))
        // A chat's own switch wins either way.
        assertTrue(ChatSwitches.withShowRead(off, "omer", true).showsReadTo("omer"))
        assertFalse(ChatSwitches.withShowRead(off, "dana", false).showsReadTo("dana"))
        assertFalse(ChatSwitches.withShowRead(s, "dana", false).showsReadTo("dana"))
        // The options card reads the same.
        assertFalse(ChatOptions.view(off, "omer", 0, 0).showRead)
        assertTrue(ChatOptions.view(ChatOptions.set(off, "omer", ChatOption.SHOW_READ, true, 0), "omer", 0, 0).showRead)
    }

    @Test
    fun recommendedPutsSettingsBackButKeepsEachChatsOwn() {
        val changed = TalkSettings(
            catchUp = CatchUpMode.OFF,
            keepMicReady = true,
            replyBubble = false,
            liveTyping = false,
            showReadNew = false,
            enterSends = false,
            squares = false,
            tellMuted = false,
            videoStats = true,
            defaultChat = "dana",
            homeWifi = "home",
            hideRead = setOf("dana"),
            notifyOnly = setOf("omer"),
            liveTypingFor = mapOf("dana" to false),
        )
        assertFalse(RecommendedSettings.isRecommended(changed))
        val r = RecommendedSettings.of(changed)
        assertTrue(RecommendedSettings.isRecommended(r))
        assertEquals(CatchUpMode.SHORTEN_PAUSES, r.catchUp)
        assertFalse(r.keepMicReady)
        assertTrue(r.replyBubble)
        assertTrue(r.liveTyping)
        assertTrue(r.showReadNew)
        assertTrue(r.enterSends)
        assertTrue(r.squares)
        assertTrue(r.tellMuted)
        assertFalse(r.videoStats)
        assertEquals("dana", r.defaultChat)
        assertEquals("home", r.homeWifi)
        assertEquals(setOf("dana"), r.hideRead)
        assertEquals(setOf("omer"), r.notifyOnly)
        assertEquals(mapOf("dana" to false), r.liveTypingFor)
    }

    @Test
    fun followDefaultsForgetsTheSettingsKeptOnlyOnceChosen() {
        val store = Memory()
        val settings = PttSettings(store)
        settings.catchUp = CatchUpMode.SHORTEN_PAUSES.name
        settings.keepMicReady = false
        settings.replyBubble = true
        settings.followDefaults()
        assertNull(settings.catchUp)
        assertNull(store.getString("keep_mic_ready_v2"))
        assertNull(store.getString("talk_reply_bubble"))
        assertTrue(settings.showReadNew)
        settings.showReadNew = false
        settings.readKnown = setOf("dana")
        assertFalse(settings.showReadNew)
        assertTrue(settings.enterSends)
        settings.enterSends = false
        assertFalse(settings.enterSends)
        assertTrue(settings.squares)
        settings.squares = false
        assertFalse(settings.squares)
        assertEquals(setOf("dana"), settings.readKnown)
    }

    private class Memory : KeyValueStore {
        private val values = mutableMapOf<String, String>()
        override fun getString(key: String) = values[key]
        override fun putString(key: String, value: String?) {
            if (value == null) values.remove(key) else values[key] = value
        }
    }
}
