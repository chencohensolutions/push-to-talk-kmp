package com.chencohen.ptt.talk

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Refactor step 8, second sweep: the playing notification's rules, as Android's TalkNotices had them. */
class PlayingNoticeTest {
    private fun skip(open: Boolean = true, on: Boolean = false, filter: Int = NoticeRules.FILTER_ALL, muted: Boolean = false, saver: Boolean = true, low: Boolean = false) =
        PlayingNotice.wakeSkip(open, on, filter, muted, saver, low)

    @Test
    fun whyAPushDoesntWakeTheScreenInOrder() {
        assertNull(skip())
        assertEquals(WakeSkip.SETTING_OFF, skip(open = false, on = true))
        assertEquals(WakeSkip.SCREEN_ON, skip(on = true, muted = true))
        assertEquals(WakeSkip.DO_NOT_DISTURB, skip(filter = 2))
        assertNull(skip(filter = NoticeRules.FILTER_UNKNOWN), "an unknown filter isn't Do Not Disturb")
        assertEquals(WakeSkip.MUTED, skip(muted = true, low = true))
        assertEquals(WakeSkip.LOW_BATTERY, skip(low = true))
        assertNull(skip(saver = false, low = true))
        assertTrue(PlayingNotice.lowBattery(19, charging = false))
        assertFalse(PlayingNotice.lowBattery(19, charging = true))
        assertFalse(PlayingNotice.lowBattery(20, charging = false))
        assertFalse(PlayingNotice.lowBattery(-1, charging = false), "unknown")
    }

    @Test
    fun onlyVideoWakesOncePerPush() {
        var asked = 0
        val yes = { asked++; true }
        assertEquals(PlayingScreen.WAKE, PlayingNotice.screen(live = true, clip = "c1", wokeFor = null, video = true, asleep = true, wakes = yes))
        assertEquals(PlayingScreen.AS_IS, PlayingNotice.screen(live = true, clip = "c1", wokeFor = "c1", video = true, asleep = false, wakes = yes), "once")
        assertEquals(PlayingScreen.DARK, PlayingNotice.screen(live = true, clip = "c2", wokeFor = "c1", video = false, asleep = true, wakes = yes), "voice: dark")
        assertEquals(1, asked, "asked only for a live video push not woken for yet")
        assertEquals(PlayingScreen.DARK, PlayingNotice.screen(live = true, clip = "c3", wokeFor = null, video = true, asleep = true) { false })
        assertEquals(PlayingScreen.AS_IS, PlayingNotice.screen(live = false, clip = "c3", wokeFor = null, video = true, asleep = true, wakes = yes))
    }

    @Test
    fun aQuietRecordOrAHeadsUp() {
        assertTrue(PlayingNotice.hidden(live = true, quiet = true))
        assertEquals(PlayingChannel.RECORD, PlayingNotice.channel(live = false, quiet = true, dark = false, shownElsewhere = false))
        assertEquals(PlayingChannel.ALERT, PlayingNotice.channel(live = true, quiet = true, dark = false, shownElsewhere = false))
        assertEquals(PlayingChannel.RECORD, PlayingNotice.channel(live = true, quiet = false, dark = true, shownElsewhere = false))
        assertEquals(PlayingChannel.RECORD, PlayingNotice.channel(live = true, quiet = false, dark = false, shownElsewhere = true))
        assertEquals(PlayingChannel.ALERT, PlayingNotice.channel(live = true, quiet = false, dark = false, shownElsewhere = false))
    }

    @Test
    fun aVolumeKeyMutesSomeoneElsesPushOffScreen() {
        val dana = NowPlaying("dana", "c1", "dana", live = true)
        assertTrue(PlayingNotice.volumeKeyMutes(dana, "hen", onScreen = false, muted = false))
        assertFalse(PlayingNotice.volumeKeyMutes(dana, "dana", onScreen = false, muted = false))
        assertFalse(PlayingNotice.volumeKeyMutes(dana, "hen", onScreen = true, muted = false))
        assertFalse(PlayingNotice.volumeKeyMutes(dana, "hen", onScreen = false, muted = true))
        assertFalse(PlayingNotice.volumeKeyMutes(null, "hen", onScreen = false, muted = false))
    }
}
