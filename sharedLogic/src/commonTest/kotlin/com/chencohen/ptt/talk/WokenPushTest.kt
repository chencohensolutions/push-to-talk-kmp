package com.chencohen.ptt.talk

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WokenPushTest {
    private fun source(awake: Boolean = false, inRoom: Boolean = false, liveServer: Boolean = true, asCall: Boolean = false) =
        WokenPush.source(awake, inRoom, liveServer, asCall)

    @Test
    fun aPhoneOffScreenThatWasntInTheRoomPlaysTheServersCopy() {
        assertEquals(WokenPush.Source.SERVER_COPY, source())
        assertEquals(WokenPush.Source.SERVER_COPY, source(asCall = true))
    }

    @Test
    fun aPhoneOffScreenInARoomJoinedAsCallAudioPlaysTheRoomsOwnVoice() {
        assertEquals(WokenPush.Source.ROOM_VOICE, source(inRoom = true, asCall = true))
    }

    @Test
    fun onScreenOrWithMediaRightsOrWithoutLiveTalkNothingChanges() {
        assertEquals(WokenPush.Source.AS_ALWAYS, source(awake = true), "on screen")
        assertEquals(WokenPush.Source.AS_ALWAYS, source(awake = true, inRoom = true, asCall = true), "on screen in a call-audio room")
        assertEquals(WokenPush.Source.AS_ALWAYS, source(inRoom = true), "in a room that plays as media")
        assertEquals(WokenPush.Source.AS_ALWAYS, source(liveServer = false), "a server taking uploaded clips")
    }

    @Test
    fun bothPlayAtNormalSpeedWhateverTheSetting() {
        for (setting in CatchUpMode.entries) {
            assertEquals(CatchUpMode.OFF, WokenPush.catchUp(behind = true, video = false, setting = setting))
        }
        assertEquals(CatchUpMode.SHORTEN_PAUSES_AND_SPEED_UP, WokenPush.catchUp(false, false, CatchUpMode.SHORTEN_PAUSES_AND_SPEED_UP))
        assertEquals(CatchUpMode.OFF, WokenPush.catchUp(false, video = true, setting = CatchUpMode.SHORTEN_PAUSES_AND_SPEED_UP))
    }

    @Test
    fun withoutWordOfTheCopyItIsReadTheOldWayAfterTheWait() {
        assertFalse(WokenPush.giveUpOnBuffer(buffered = false, waitedMs = WokenPush.BUFFER_WAIT_MS - 100))
        assertTrue(WokenPush.giveUpOnBuffer(buffered = false, waitedMs = WokenPush.BUFFER_WAIT_MS))
        assertFalse(WokenPush.giveUpOnBuffer(buffered = true, waitedMs = 60_000))
    }
}
