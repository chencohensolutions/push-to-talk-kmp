package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.BatteryContent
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

    /** [asker] opens the chat with [with] once: asked, answered, and the chat left again. */
    private fun TestScope.askOnce(asker: TalkPhone, with: String) {
        asker.messaging.openChat = with
        advanceTimeBy(1_000)
        asker.messaging.openChat = null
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
        askOnce(hen, "testbot")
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
        hen.clock += BatteryRules.ASK_EVERY_MS
        bot.clock += BatteryRules.ASK_EVERY_MS
        askOnce(hen, "testbot")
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
        assertEquals(55, hen.state.battery["testbot"]?.percent, "told once, when sharing starts")
        // Moves within the step: nothing is told by itself.
        bot.messaging.setBattery(52, false)
        advanceUntilIdle()
        assertEquals(55, hen.state.battery["testbot"]?.percent, "nothing more is told by itself")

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

    /**
     * With their battery in the header, opening the chat sends one ask that waits for their phone to wake: queued, with
     * the quiet sync push, at most every 15 minutes; its answer is queued too, with no push (2026-12-05, hen).
     */
    @Test
    fun aChatWithTheBatteryInItsHeaderAsksOnceInFifteenMinutesWithAQuietPush() = runTest {
        val (server, hen, bot) = pairedPhones("testbot")
        bot.share("hen", true)
        bot.messaging.setBattery(55, false)
        advanceUntilIdle()
        fun sends() = server.pushKinds.zip(server.ephemeral)

        // The header switch off: live asks only, as before.
        hen.clock += BatteryRules.ASK_EVERY_MS
        bot.clock += BatteryRules.ASK_EVERY_MS
        var before = sends().size
        askOnce(hen, "testbot")
        assertTrue(sends().drop(before).none { it.first == PushKind.SYNC }, "no wake ask without the header switch")

        hen.messaging.setTalkSettings(hen.messaging.talkSettings().let { it.copy(batteryHeader = it.batteryHeader + "testbot") })
        bot.messaging.setBattery(48, false)
        hen.clock += BatteryRules.ASK_EVERY_MS
        bot.clock += BatteryRules.ASK_EVERY_MS
        before = sends().size
        askOnce(hen, "testbot")
        val opened = sends().drop(before)
        assertEquals(1, opened.count { it == (PushKind.SYNC to false) }, "one queued ask with the sync push: $opened")
        assertTrue((PushKind.NONE to false) in opened, "answered queued, with no push: $opened")
        assertEquals(48, hen.state.battery["testbot"]?.percent)

        // Opened again within 15 minutes: no second wake ask.
        hen.clock += BatteryRules.ASK_EVERY_MS
        bot.clock += BatteryRules.ASK_EVERY_MS
        before = sends().size
        askOnce(hen, "testbot")
        assertTrue(sends().drop(before).none { it.first == PushKind.SYNC }, "not twice in 15 minutes")

        // 15 minutes on: again.
        hen.clock += BatteryRules.WAKE_ASK_EVERY_MS
        bot.clock += BatteryRules.WAKE_ASK_EVERY_MS
        before = sends().size
        askOnce(hen, "testbot")
        assertEquals(1, sends().drop(before).count { it.first == PushKind.SYNC })
        hen.stop()
        bot.stop()
    }

    @Test
    fun onlyAContactWhoSharesIsAskedAndAnswersAreLimited() = runTest(timeout = kotlin.time.Duration.parse("60s")) {
        val (server, hen, bot) = pairedPhones("testbot")
        fun live() = server.ephemeral.count { it }
        // Nothing else live from hen while the chat is open (its "I'm here" is off), so each live send is an ask.
        hen.settings.presenceVisible = false
        bot.messaging.setBattery(55, false)
        advanceUntilIdle()
        val before = live()
        hen.messaging.openChat = "testbot"
        advanceTimeBy(1_000)
        repeat(3) { minute(hen, bot) }
        assertNull(hen.state.battery["testbot"])
        assertEquals(before, live(), "not shared with me: never asked (2026-12-03, hen)")

        // Shared now, with the chat open: told at once (a queued message, not a live one), then asked each minute.
        bot.share("hen", true)
        advanceTimeBy(1_000)
        assertEquals(55, hen.state.battery["testbot"]?.percent)
        assertEquals(before, live(), "the reading just came: no ask at once")
        bot.messaging.setBattery(53, false)
        minute(hen, bot)
        assertEquals(53, hen.state.battery["testbot"]?.percent, "asked a minute on")
        assertEquals(before + 2, live(), "one ask, one answer")

        // Opened again within 20 s: asked, but not answered twice.
        bot.messaging.setBattery(51, false)
        hen.messaging.openChat = null
        hen.messaging.openChat = "testbot"
        advanceTimeBy(1_000)
        assertEquals(53, hen.state.battery["testbot"]?.percent, "answers are limited")
        minute(hen, bot)
        assertEquals(51, hen.state.battery["testbot"]?.percent)

        // Turned off: their reading goes, and the asks stop.
        bot.share("hen", false)
        advanceTimeBy(1_000)
        assertNull(hen.state.battery["testbot"])
        val off = live()
        repeat(3) { minute(hen, bot) }
        assertEquals(off, live(), "not asked once they stopped sharing")
        hen.messaging.openChat = null
        hen.stop()
        bot.stop()
    }

    @Test
    fun aSharerTellsOnceItsBatteryIsKnown() = runTest {
        // Shared before this phone said its battery (as one turned on before asks went only to sharers): told as soon
        // as its battery is known.
        val (_, hen, bot) = pairedPhones("testbot")
        bot.share("hen", true)
        advanceUntilIdle()
        assertNull(hen.state.battery["testbot"], "nothing to tell yet")
        bot.messaging.setBattery(40, true)
        advanceUntilIdle()
        assertEquals(40, hen.state.battery["testbot"]?.percent)
        hen.stop()
        bot.stop()
    }

    @Test
    fun theBatteryGoesOnlyToAChatItIsSharedWithAndOnlyInAnswerToAnAsk() = runTest {
        val (server, hen, bot) = pairedPhones("testbot")
        bot.messaging.setBattery(55, false)
        advanceUntilIdle()
        askOnce(hen, "testbot")
        assertNull(hen.state.battery["testbot"], "off by default")

        val sent = server.pushKinds.size
        bot.share("hen", true)
        advanceUntilIdle()
        assertEquals(55, hen.state.battery["testbot"]?.percent, "turning it on tells the reading once")
        assertTrue(server.pushKinds.drop(sent).all { it == PushKind.NONE }, "never a wake-up")

        // A step change, even to low, sends nothing.
        bot.messaging.setBattery(52, false)
        bot.messaging.setBattery(9, false)
        advanceUntilIdle()
        assertEquals(55, hen.state.battery["testbot"]?.percent)

        // Asked again: now low.
        hen.clock += BatteryRules.ASK_EVERY_MS
        bot.clock += BatteryRules.ASK_EVERY_MS
        askOnce(hen, "testbot")
        assertEquals(9, hen.state.battery["testbot"]?.percent)
        assertTrue(hen.state.battery.getValue("testbot").low(hen.clock))
        assertTrue(hen.messaging.savesBattery("testbot"))

        // Plugged in: told by itself, not low any more.
        bot.messaging.setBattery(9, true)
        advanceUntilIdle()
        assertTrue(hen.state.battery.getValue("testbot").charging)
        assertFalse(hen.state.battery.getValue("testbot").low(hen.clock))
        assertEquals(PushKind.NONE, server.pushKinds.last(), "never a wake-up push")

        // Charging changes only: a level step while plugged in sends nothing.
        bot.messaging.setBattery(30, true)
        advanceUntilIdle()
        assertEquals(9, hen.state.battery["testbot"]?.percent, "a level step sends nothing")

        // Unplugged: told.
        bot.messaging.setBattery(30, false)
        advanceUntilIdle()
        assertEquals(30, hen.state.battery["testbot"]?.percent)
        assertFalse(hen.state.battery.getValue("testbot").charging)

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
        askOnce(hen, "testbot")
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
        // Their reading is put in as an answer would (asking means opening the chat, which joins the room).
        hen.messaging.takeBattery("testbot", BatteryContent(8, false))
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
        askOnce(hen, "testbot")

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
