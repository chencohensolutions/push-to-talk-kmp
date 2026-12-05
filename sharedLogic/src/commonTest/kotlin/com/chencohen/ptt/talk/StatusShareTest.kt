package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.ChatOption
import com.chencohen.ptt.messaging.ChatOptions
import com.chencohen.ptt.messaging.PeerStatus
import com.chencohen.ptt.messaging.StatusKind
import com.chencohen.ptt.messaging.StatusRules
import com.chencohen.ptt.relay.PushKind
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Home and driving (2026-12-05, hen): "i want to be able to see if the other recipient is at home or driving", "just
// his status" (never where), driving "only when android auto is connected or disconnected", home on the home Wi-Fi, a
// switch for each, per contact, also in the chat's options drawer.
class StatusShareTest {
    private fun TalkPhone.shareHome(with: String, on: Boolean) {
        val talk = messaging.talkSettings()
        messaging.setTalkSettings(talk.copy(homeShare = if (on) talk.homeShare + with else talk.homeShare - with))
    }

    private fun TalkPhone.shareDriving(with: String, on: Boolean) {
        val talk = messaging.talkSettings()
        messaging.setTalkSettings(talk.copy(drivingShare = if (on) talk.drivingShare + with else talk.drivingShare - with))
    }

    @Test
    fun drivingGoesOnlyToWhoItIsSharedWithAndEndsWithAndroidAuto() = runTest {
        val (server, hen, bot) = pairedPhones("testbot")
        val sends = server.pushKinds.size
        bot.messaging.setDriving(true)
        advanceUntilIdle()
        assertTrue(bot.messaging.talkSettings().drivingShare.isEmpty(), "off by default")
        assertNull(hen.state.status["testbot"], "not shared: nothing told")
        assertTrue(bot.state.ownStatus.drivingSince > 0)

        bot.shareDriving("hen", true)
        advanceUntilIdle()
        val status = hen.state.status["testbot"]
        assertEquals(StatusKind.DRIVING, status?.kind, "turned on while driving: told now")
        assertEquals(bot.state.ownStatus.drivingSince, status?.since)

        bot.messaging.setDriving(false)
        advanceUntilIdle()
        assertNull(hen.state.status["testbot"], "Android Auto disconnected: nothing to show")
        assertTrue(server.pushKinds.drop(sends).all { it == PushKind.NONE }, "never a push")
        hen.stop()
        bot.stop()
    }

    @Test
    fun homeIsTheHomeWifiAndDrivingWinsWhereBothAreShared() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        bot.messaging.setTalkSettings(bot.messaging.talkSettings().copy(homeWifi = "HomeNet"))
        bot.shareHome("hen", true)
        bot.messaging.setWifi("\"Cafe\"")
        advanceUntilIdle()
        assertNull(hen.state.status["testbot"], "another Wi-Fi isn't home")

        bot.messaging.setWifi("\"HomeNet\"")
        advanceUntilIdle()
        assertEquals(StatusKind.HOME, hen.state.status["testbot"]?.kind)
        assertEquals("HomeNet", bot.state.ownStatus.wifiNow)

        // Android hides the name (no location permission now): home stays as it was.
        bot.messaging.setWifi(StatusRules.HIDDEN_SSID)
        advanceUntilIdle()
        assertEquals(StatusKind.HOME, hen.state.status["testbot"]?.kind)
        assertTrue(bot.state.ownStatus.wifiHidden)

        bot.messaging.setDriving(true)
        advanceUntilIdle()
        assertEquals(StatusKind.HOME, hen.state.status["testbot"]?.kind, "driving isn't shared with hen: still home")
        bot.shareDriving("hen", true)
        advanceUntilIdle()
        assertEquals(StatusKind.DRIVING, hen.state.status["testbot"]?.kind, "driving wins")

        bot.messaging.setDriving(false)
        bot.messaging.setWifi(null)
        advanceUntilIdle()
        assertNull(hen.state.status["testbot"], "off the Wi-Fi and out of the car")

        bot.messaging.setWifi("\"HomeNet\"")
        advanceUntilIdle()
        assertEquals(StatusKind.HOME, hen.state.status["testbot"]?.kind)
        bot.shareHome("hen", false)
        advanceUntilIdle()
        assertNull(hen.state.status["testbot"], "turned off: cleared on their phone at once")
        hen.stop()
        bot.stop()
    }

    @Test
    fun theOptionsDrawerHasTheSameSwitches() {
        val talk = com.chencohen.ptt.messaging.TalkSettings()
        val on = ChatOptions.set(talk, "dana", ChatOption.SHARE_DRIVING, true, 0)
        assertEquals(setOf("dana"), on.drivingShare)
        assertTrue(ChatOptions.view(on, "dana", 0, 0).shareDriving)
        assertFalse(ChatOptions.view(on, "dana", 0, 0).shareHome)
        val home = ChatOptions.set(on, "dana", ChatOption.SHARE_HOME, true, 0)
        assertEquals(setOf("dana"), home.homeShare)
        assertEquals(emptySet(), ChatOptions.set(home, "dana", ChatOption.SHARE_HOME, false, 0).homeShare)
    }

    @Test
    fun aDrivingThatNeverEndedFadesHomeDoesNot() {
        val driving = PeerStatus(StatusKind.DRIVING, 0, 1_000)
        assertEquals(driving, StatusRules.shown(driving, 1_000 + StatusRules.DRIVING_STALE_MS - 1))
        assertNull(StatusRules.shown(driving, 1_000 + StatusRules.DRIVING_STALE_MS))
        val home = PeerStatus(StatusKind.HOME, 0, 1_000)
        assertEquals(home, StatusRules.shown(home, 1_000 + 48 * 60 * 60_000L))
        assertTrue(StatusRules.isHome("\"HomeNet\"", "HomeNet"))
        assertFalse(StatusRules.isHome("\"homenet\"", "HomeNet"))
        assertFalse(StatusRules.isHome(StatusRules.HIDDEN_SSID, StatusRules.HIDDEN_SSID.removeSurrounding("\"")))
        assertFalse(StatusRules.isHome("\"HomeNet\"", ""))
    }
}
