package com.chencohen.ptt.talk

import com.chencohen.ptt.settings.KeyValueStore
import com.chencohen.ptt.settings.PttSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The Talk screen's chat on the stage last time (the Quick talk marks are gone, 2026-12-04). */
class QuickTalkTest {
    @Test
    fun theChatOnTheStageIsKeptOnThePhone() {
        val store = Store()
        val settings = PttSettings(store)
        assertNull(settings.quickTalkPage)
        settings.quickTalkPage = "g:family"
        assertEquals("g:family", PttSettings(store).quickTalkPage)
    }

    private class Store : KeyValueStore {
        val values = mutableMapOf<String, String>()
        override fun getString(key: String): String? = values[key]
        override fun putString(key: String, value: String?) {
            if (value == null) values.remove(key) else values[key] = value
        }
    }
}
