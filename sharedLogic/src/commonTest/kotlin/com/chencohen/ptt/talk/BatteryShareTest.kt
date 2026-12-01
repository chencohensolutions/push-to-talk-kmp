package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.BatteryRules
import com.chencohen.ptt.relay.PushKind
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Sharing the battery (2026-11-30, hen): "show the other peer what are my battery status", set per chat; at 10% or
// less the chat shows it, "stop inviting her to room to save her battery", and "both stop livetype".
class BatteryShareTest {
    /** hen pushes to testbot, ten packets, and lets go. */
    private suspend fun TestScope.push(hen: TalkPhone): String {
        hen.work.launch { hen.talk.press("testbot") }
        advanceUntilIdle()
        val id = hen.state.talk.own!!.clip
        hen.mic.say(0, 10)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        return id
    }

    private fun TalkPhone.share(with: String, on: Boolean) {
        val talk = messaging.talkSettings()
        messaging.setTalkSettings(talk.copy(batteryShare = if (on) talk.batteryShare + with else talk.batteryShare - with))
    }

    @Test
    fun stepsAreTensThenTenFiveAndEachBelow() {
        assertEquals("60", BatteryRules.step(55, false))
        assertEquals("60", BatteryRules.step(51, false))
        assertEquals("50", BatteryRules.step(50, false))
        assertEquals("20", BatteryRules.step(11, false))
        assertEquals("10", BatteryRules.step(10, false))
        assertEquals("10", BatteryRules.step(6, false))
        assertEquals("5", BatteryRules.step(5, false))
        assertEquals("3", BatteryRules.step(3, false))
        assertEquals("c10", BatteryRules.step(9, true))
        assertTrue(BatteryRules.ownLow(10, false))
        assertFalse(BatteryRules.ownLow(10, true))
        assertFalse(BatteryRules.ownLow(11, false))
    }

    @Test
    fun theHeaderShowsTheirBatteryOnlyWhileLowUnlessItsSwitchIsOnAndTheSwitchIsKept() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        bot.share("hen", true)
        bot.messaging.setBattery(55, false)
        advanceUntilIdle()
        fun header() = hen.messaging.talkSettings().headerBattery("testbot", hen.state.battery["testbot"], hen.clock)?.percent
        assertTrue("testbot" !in hen.messaging.talkSettings().batteryHeader, "off by default")
        assertNull(header(), "above 10% it isn't in the header")

        hen.messaging.setTalkSettings(hen.messaging.talkSettings().let { it.copy(batteryHeader = it.batteryHeader + "testbot") })
        // Read back from what is stored.
        assertEquals(setOf("testbot"), hen.messaging.talkSettings().batteryHeader)
        assertEquals(55, header(), "always with the switch on")
        assertNull(hen.messaging.talkSettings().headerBattery("testbot", null, hen.clock), "nothing shared: nothing shown")

        hen.messaging.setTalkSettings(hen.messaging.talkSettings().let { it.copy(batteryHeader = it.batteryHeader - "testbot") })
        assertTrue(hen.messaging.talkSettings().batteryHeader.isEmpty())
        bot.messaging.setBattery(9, false)
        advanceUntilIdle()
        assertEquals(9, header(), "off: still shown at 10% or less")
        hen.stop()
        bot.stop()
    }

    /** One minute on, both phones' clocks with it. */
    private fun TestScope.minute(vararg phones: TalkPhone) {
        phones.forEach { it.clock += BatteryRules.ASK_EVERY_MS }
        advanceTimeBy(BatteryRules.ASK_EVERY_MS)
        runCurrent()
    }

    @Test
    fun enteringTheChatAsksAndItIsAnsweredEachMinuteOnlyWhileItIsOpenAndInFront() = runTest {
        val (server, hen, bot) = pairedPhones("testbot")
        bot.share("hen", true)
        bot.messaging.setBattery(55, false)
        advanceUntilIdle()
        // Moves within the step: nothing is told by itself.
        bot.messaging.setBattery(52, false)
        advanceUntilIdle()
        assertEquals(55, hen.state.battery["testbot"]?.percent)

        hen.clock += BatteryRules.ASK_EVERY_MS
        bot.clock += BatteryRules.ASK_EVERY_MS
        val before = server.pushKinds.size
        hen.messaging.openChat = "testbot"
        advanceTimeBy(1_000)
        assertEquals(52, hen.state.battery["testbot"]?.percent, "asked on entering the chat")
        assertTrue(server.pushKinds.drop(before).all { it == PushKind.NONE }, "never a wake-up")
        val enteredAt = hen.state.battery.getValue("testbot").at

        bot.messaging.setBattery(51, false)
        minute(hen, bot)
        assertEquals(51, hen.state.battery["testbot"]?.percent, "and again a minute on")
        assertTrue(hen.state.battery.getValue("testbot").at > enteredAt)

        // The app goes to the back: no more asks.
        hen.messaging.stop()
        bot.messaging.setBattery(53, false)
        minute(hen, bot)
        minute(hen, bot)
        assertEquals(51, hen.state.battery["testbot"]?.percent)

        // Back in front on the chat: asked at once; then the chat is left.
        hen.work.launch { hen.messaging.start() }
        advanceTimeBy(5_000)
        assertEquals(53, hen.state.battery["testbot"]?.percent)
        hen.messaging.openChat = null
        bot.messaging.setBattery(54, false)
        minute(hen, bot)
        minute(hen, bot)
        assertEquals(53, hen.state.battery["testbot"]?.percent, "left: not asked")
        hen.stop()
        bot.stop()
    }

    @Test
    fun anAskIsAnsweredOnlyWhereSharedAndOneWhoNeverToldIsAskedThreeTimes() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        bot.messaging.setBattery(55, false)
        advanceUntilIdle()
        hen.messaging.openChat = "testbot"
        advanceTimeBy(1_000)
        assertNull(hen.state.battery["testbot"], "not shared: nothing goes back")
        repeat(3) { minute(hen, bot) }
        // Shared now (told by itself), a move within the step not: after three unanswered asks no more are made.
        bot.share("hen", true)
        advanceTimeBy(1_000)
        assertEquals(55, hen.state.battery["testbot"]?.percent)
        bot.messaging.setBattery(52, false)
        repeat(3) { minute(hen, bot) }
        assertEquals(55, hen.state.battery["testbot"]?.percent, "stopped asking")

        // The chat opened again: asked again.
        hen.messaging.openChat = null
        hen.messaging.openChat = "testbot"
        advanceTimeBy(1_000)
        assertEquals(52, hen.state.battery["testbot"]?.percent)

        // Opened again within 20 s: not answered twice.
        bot.messaging.setBattery(53, false)
        hen.messaging.openChat = null
        hen.messaging.openChat = "testbot"
        advanceTimeBy(1_000)
        assertEquals(52, hen.state.battery["testbot"]?.percent, "answers are limited")
        minute(hen, bot)
        assertEquals(53, hen.state.battery["testbot"]?.percent)
        hen.messaging.openChat = null
        hen.stop()
        bot.stop()
    }

    @Test
    fun theBatteryGoesOnlyToAChatItIsSharedWithAndOnlyWhenItsStepChanges() = runTest {
        val (server, hen, bot) = pairedPhones("testbot")
        bot.messaging.setBattery(55, false)
        advanceUntilIdle()
        assertNull(hen.state.battery["testbot"], "off by default")

        bot.share("hen", true)
        advanceUntilIdle()
        assertEquals(55, hen.state.battery["testbot"]?.percent, "told when turned on")
        assertEquals(PushKind.NONE, server.pushKinds.last(), "never a wake-up")
        val sent = server.pushKinds.size
        bot.messaging.setBattery(52, false)
        advanceUntilIdle()
        assertEquals(sent, server.pushKinds.size, "the same step: nothing sent")
        bot.messaging.setBattery(9, false)
        advanceUntilIdle()
        assertEquals(9, hen.state.battery["testbot"]?.percent)
        assertTrue(hen.state.battery.getValue("testbot").low(hen.clock))
        assertTrue(hen.messaging.savesBattery("testbot"))

        // Charging: not low any more.
        bot.messaging.setBattery(9, true)
        advanceUntilIdle()
        assertFalse(hen.state.battery.getValue("testbot").low(hen.clock))

        // Turned off: gone from hen's phone.
        bot.share("hen", false)
        advanceUntilIdle()
        assertNull(hen.state.battery["testbot"])
        hen.stop()
        bot.stop()
    }

    @Test
    fun aPushToALowBatteryIsSavedForItsListenerUnlessTheSwitchIsOff() = runTest {
        val (server, hen, bot) = pairedPhones("testbot")
        bot.share("hen", true)
        bot.messaging.setBattery(8, false)
        advanceUntilIdle()
        assertTrue(hen.messaging.savesBattery("testbot"), "on by default")

        // Not brought into the room: a message, not a talk wake-up, and kept on testbot's phone.
        val saved = push(hen)
        assertTrue(PushKind.TALK !in server.pushKinds.takeLast(3), "no talk wake-up")
        assertTrue(bot.speaker.played.isEmpty(), "not out loud")
        assertEquals(listOf(HeardStatus.SAVED_LOW_BATTERY), bot.host.notifiedWhy)
        assertEquals(HeardStatus.SAVED_LOW_BATTERY, hen.state.talk.heard[saved]?.get("testbot"))

        // hen turns Save her battery off: pushes are heard as always.
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().let { it.copy(saveBatteryOff = it.saveBatteryOff + "testbot") })
        assertFalse(hen.messaging.savesBattery("testbot"))
        push(hen)
        assertEquals(1, bot.speaker.played.size)
        hen.stop()
        bot.stop()
    }

    /** Both phones with a talk room, as the app has (the push goes into the room only); testbot low and sharing. */
    private suspend fun TestScope.lowInRoomMode(): Triple<TalkPhone, TalkPhone, FakeRoom> {
        val (server, hen, bot) = pairedPhones("testbot")
        server.liveTalk = true
        hen.messaging.live.transport = FakeRoom()
        val room = FakeRoom().also { bot.messaging.live.transport = it }
        bot.share("hen", true)
        bot.messaging.setBattery(8, false)
        advanceUntilIdle()
        return Triple(hen, bot, room)
    }

    @Test
    fun inRoomModeASavedPushDoesntBringTheLowPhoneIntoTheRoomEvenWithTheBarShowing() = runTest {
        val (hen, bot, _) = lowInRoomMode()
        hen.work.launch { hen.talk.press("testbot") }
        advanceTimeBy(3_000)
        assertEquals(TalkPhase.TALKING, hen.state.talk.own?.phase)
        assertEquals(listOf(HeardStatus.SAVED_LOW_BATTERY), bot.host.notifiedWhy)
        assertFalse(bot.messaging.live.inRoom("hen"), "not joined for their push")
        // The floating bar shows its talker and says so: still not joined while the push goes on.
        assertTrue(bot.talk.savingFrom("hen"))
        bot.messaging.live.pushShowing("hen")
        advanceTimeBy(3_000)
        assertFalse(bot.messaging.live.inRoom("hen"), "the bar's Push doesn't join for it")
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(3_000)
        assertFalse(bot.talk.savingFrom("hen"), "over: the bar may hold its room again")
        hen.stop()
        bot.stop()
    }

    @Test
    fun inRoomModeAnUrgentPushStillBringsTheLowPhoneIn() = runTest {
        val (hen, bot, _) = lowInRoomMode()
        hen.work.launch { hen.talk.press("testbot", urgent = true) }
        advanceTimeBy(3_000)
        assertTrue(bot.messaging.live.inRoom("hen"))
        assertTrue(HeardStatus.SAVED_LOW_BATTERY !in bot.host.notifiedWhy)
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(3_000)
        hen.stop()
        bot.stop()
    }

    @Test
    fun liveTypingStopsBothWaysWhileTheSharedBatteryIsLow() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().let { it.copy(liveTypingFor = it.liveTypingFor + ("testbot" to true)) })
        bot.messaging.setTalkSettings(bot.messaging.talkSettings().let { it.copy(liveTypingFor = it.liveTypingFor + ("hen" to true)) })
        bot.share("hen", true)
        bot.messaging.setBattery(7, false)
        advanceTimeBy(1_000)

        hen.messaging.draft("testbot", "Hello")
        advanceTimeBy(500)
        assertFalse("hen" in bot.state.drafts, "hen's live typing stops to a low battery")
        bot.messaging.draft("hen", "Hi")
        advanceTimeBy(500)
        assertFalse("testbot" in hen.state.drafts, "and testbot's own stops while it is low")

        // Charging: back.
        bot.messaging.setBattery(7, true)
        advanceTimeBy(1_000)
        hen.messaging.draft("testbot", "Hello")
        advanceTimeBy(500)
        assertEquals("Hello", bot.state.drafts["hen"]?.text)
        hen.messaging.draftDone("testbot")
        hen.stop()
        bot.stop()
    }
}
