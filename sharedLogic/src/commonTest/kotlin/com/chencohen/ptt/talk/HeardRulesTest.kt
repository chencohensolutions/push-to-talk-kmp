package com.chencohen.ptt.talk

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HeardRulesTest {
    @Test
    fun roomsForOthersOnlyOnScreenOrWithRights() {
        assertTrue(HeardRules.roomsForOthers(onScreen = true, rights = false))
        assertTrue(HeardRules.roomsForOthers(onScreen = false, rights = true))
        assertFalse(HeardRules.roomsForOthers(onScreen = false, rights = false))
    }

    @Test
    fun heardOnlyWhileItReallySounds() {
        // Muted by Android: never.
        assertFalse(HeardRules.audible(SoundPath.CLIP, onScreen = true, rights = true, muted = true))
        assertFalse(HeardRules.audible(SoundPath.ROOM, onScreen = true, rights = true, muted = true))
        // The room off screen without rights plays as call audio, which Android mutes.
        assertFalse(HeardRules.audible(SoundPath.ROOM, onScreen = false, rights = false, muted = false))
        assertTrue(HeardRules.audible(SoundPath.ROOM, onScreen = false, rights = true, muted = false))
        assertTrue(HeardRules.audible(SoundPath.ROOM, onScreen = true, rights = false, muted = false))
        // A clip plays through what readied it (the talk session may sound without rights).
        assertTrue(HeardRules.audible(SoundPath.CLIP, onScreen = false, rights = false, muted = false))
    }

    @Test
    fun withoutRightsTheScreenOffOpensTalkElseTheNotice() {
        assertEquals(NoRights.OPEN_SCREEN, HeardRules.withoutRights(screenOn = false, canOpen = true))
        assertEquals(NoRights.NOTICE, HeardRules.withoutRights(screenOn = false, canOpen = false))
        assertEquals(NoRights.NOTICE, HeardRules.withoutRights(screenOn = true, canOpen = true))
    }

    @Test
    fun aPushThatCouldntSoundIsNoticedLoudlyAndItsTapPlaysIt() {
        assertEquals(MissedKind.PUSHED, NoticeRules.missed(HeardStatus.SAVED_ASLEEP, video = false))
        assertFalse(NoticeRules.missedQuietly(HeardStatus.SAVED_ASLEEP))
        assertTrue(NoticeRules.missedTapPlays(HeardStatus.SAVED_ASLEEP))
        // Do Not Disturb's saved push stays quiet and opens the chat.
        assertTrue(NoticeRules.missedQuietly(HeardStatus.SAVED_DND))
        assertFalse(NoticeRules.missedTapPlays(HeardStatus.SAVED_DND))
        assertTrue(HeardStatus.SAVED_ASLEEP in CanHearRules.SAVED)
        assertFalse(HeardStatus.heard(HeardStatus.SAVED_ASLEEP))
    }
}
