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

    /** [sharer]'s reading reaches [with] again as it is now: sharing turned off and on (no asks any more). */
    private fun TestScope.retell(sharer: TalkPhone, with: String) {
        sharer.share(with, false)
        advanceTimeBy(1_000)
        sharer.share(with, true)
        advanceTimeBy(1_000)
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
    }

    @Test
    fun theHeaderShowsTheirBatteryOnlyWhileLowUnlessItsSwitchIsOnAndTheSwitchIsKept() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        bot.share("hen", true)
        bot.messaging.setBattery(55, false)
        advanceUntilIdle()
        retell(bot, "hen")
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
        hen.clock += 60_000L
        bot.clock += 60_000L
        retell(bot, "hen")
        assertEquals(9, header(), "off: still shown at 10% or less")
        hen.stop()
        bot.stop()
    }

    @Test
    fun aGroupsHeaderFacesShowWhatMembersShareUnlessItsSwitchIsOff() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        val group = "#family"
        assertTrue(hen.messaging.talkSettings().groupFaces(group), "on by default")
        assertFalse(hen.messaging.talkSettings().groupFaces("testbot"), "a group's only")

        hen.messaging.setTalkSettings(hen.messaging.talkSettings().let { it.copy(groupFacesOff = it.groupFacesOff + group) })
        // Read back from what is stored.
        assertEquals(setOf(group), hen.messaging.talkSettings().groupFacesOff)
        assertFalse(hen.messaging.talkSettings().groupFaces(group))

        hen.messaging.setTalkSettings(hen.messaging.talkSettings().let { it.copy(groupFacesOff = it.groupFacesOff - group) })
        assertTrue(hen.messaging.talkSettings().groupFaces(group))

        // What the faces show: always, or only at 15% or less (not charging, told in the last 2 hours).
        val now = hen.clock
        val mid = com.chencohen.ptt.messaging.PeerBattery(40, false, now)
        val low = com.chencohen.ptt.messaging.PeerBattery(15, false, now)
        assertEquals(40, hen.messaging.talkSettings().faceBattery(group, mid, now)?.percent, "always by default")
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().let { it.copy(groupFacesLow = it.groupFacesLow + group) })
        assertEquals(setOf(group), hen.messaging.talkSettings().groupFacesLow)
        assertNull(hen.messaging.talkSettings().faceBattery(group, mid, now), "above 15%: hidden")
        assertEquals(15, hen.messaging.talkSettings().faceBattery(group, low, now)?.percent)
        assertNull(hen.messaging.talkSettings().faceBattery(group, low.copy(charging = true), now), "charging: hidden")
        assertNull(hen.messaging.talkSettings().faceBattery(group, low, now + com.chencohen.ptt.messaging.BatteryRules.FRESH_MS), "too old")
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().let { it.copy(groupFacesOff = it.groupFacesOff + group) })
        assertNull(hen.messaging.talkSettings().faceBattery(group, low, now), "off")
        hen.stop()
        bot.stop()
    }

    /**
     * Both phones in the one-to-one chat's room (as when one opens the chat and the other is warmed into it): their
     * rooms see each other, and each holds the other's room key.
     */
    private fun TestScope.bothInTheRoom(server: com.chencohen.ptt.messaging.FakeServer, hen: TalkPhone, bot: TalkPhone): Pair<FakeRoom, FakeRoom> {
        server.liveTalk = true
        val henRoom = FakeRoom().also { hen.messaging.live.transport = it }
        val botRoom = FakeRoom().also { bot.messaging.live.transport = it }
        hen.messaging.live.warm("testbot")
        bot.messaging.live.warm("hen")
        advanceTimeBy(100)
        botRoom.listener!!.joined("hen.1")
        advanceTimeBy(500)
        henRoom.listener!!.joined("testbot.1")
        advanceTimeBy(500)
        return henRoom to botRoom
    }

    /**
     * With her battery in my chat header and shared with me, her phone sends it through the room while we're both in it,
     * once in 5 minutes; no asks, no push (2026-12-05, hen).
     */
    @Test
    fun theBatteryGoesThroughTheRoomToWhoShowsItInTheHeader() = runTest {
        val (server, hen, bot) = pairedPhones("testbot")
        bot.share("hen", true)
        bot.messaging.setBattery(55, false)
        advanceUntilIdle()
        assertEquals(55, hen.state.battery["testbot"]?.percent, "told once, when sharing starts")
        val sends = server.pushKinds.size

        // hen shows it in the header: testbot's phone learns it (queued, no push).
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().let { it.copy(batteryHeader = it.batteryHeader + "testbot") })
        advanceTimeBy(1_000)
        assertEquals(setOf("hen"), bot.settings.batteryWantedBy)
        assertTrue(server.pushKinds.drop(sends).all { it == PushKind.NONE }, "never a push")
        assertTrue(server.ephemeral.none { it }, "no live asks")

        bot.messaging.setBattery(48, true)
        advanceTimeBy(1_000)
        val (henRoom, botRoom) = bothInTheRoom(server, hen, bot)
        val sent = botRoom.batterySent.toList()
        assertEquals(1, sent.size, "told through the room as hen came in")
        sent.forEach { henRoom.listener!!.battery("testbot.1", it) }
        advanceTimeBy(100)
        assertEquals(48, hen.state.battery["testbot"]?.percent)
        assertTrue(hen.state.battery.getValue("testbot").charging)
        assertTrue(server.pushKinds.drop(sends).all { it == PushKind.NONE }, "never a push")

        // In again within 5 minutes: nothing more.
        botRoom.listener!!.joined("hen.1")
        advanceTimeBy(1_000)
        assertEquals(1, botRoom.batterySent.size, "not twice in 5 minutes")

        // Sealed for hen's key: another device's claim of it doesn't open.
        henRoom.listener!!.battery("testbot2.1", sent.single())
        advanceTimeBy(100)
        assertNull(hen.state.battery["testbot2"])
        hen.stop()
        bot.stop()
    }

    /** hen opens testbot's chat, whose phone may not join the room (nothing may sound): it answers with its battery. */
    @Test
    fun openingTheChatBringsTheirBatteryEvenIfTheirPhoneDoesntJoinTheRoom() = runTest {
        val (server, hen, bot) = pairedPhones("testbot")
        try {
            server.liveTalk = true
            hen.messaging.live.transport = FakeRoom()
            val botRoom = FakeRoom().also { bot.messaging.live.transport = it }
            bot.messaging.live.forOthers = { false }
            bot.share("hen", true)
            bot.messaging.setBattery(55, false)
            advanceTimeBy(1_000)
            bot.messaging.setBattery(48, false)
            advanceTimeBy(1_000)
            assertEquals(55, hen.state.battery["testbot"]?.percent)

            // Not in hen's header: not told.
            hen.messaging.openChat = "testbot"
            advanceTimeBy(2_000)
            assertEquals(55, hen.state.battery["testbot"]?.percent, "only to who shows it in the header")
            hen.messaging.openChat = null
            hen.messaging.setTalkSettings(hen.messaging.talkSettings().let { it.copy(batteryHeader = it.batteryHeader + "testbot") })
            advanceTimeBy(1_000)

            hen.clock += 40 * 60_000L
            hen.messaging.openChat = "testbot"
            advanceTimeBy(2_000)
            assertEquals(48, hen.state.battery["testbot"]?.percent)
            assertEquals(hen.clock, hen.state.battery["testbot"]?.at, "told just now")
            assertTrue(botRoom.batterySent.isEmpty(), "not through the room")
            val answer = server.accepted.last { it.ephemeral && it.envelopes.all { e -> e.recipientUser == "hen" } }
            assertEquals(PushKind.NONE, answer.pushKind, "never a push")

            // Not shared any more: opening the chat again brings nothing.
            bot.share("hen", false)
            hen.messaging.openChat = null
            advanceTimeBy(1_000)
            hen.messaging.openChat = "testbot"
            advanceTimeBy(2_000)
            assertNull(hen.state.battery["testbot"])
        } finally {
            hen.stop()
            bot.stop()
        }
    }

    /**
     * A header switch turned on before this version (or a reinstall on their side): their phone learns it once this
     * phone connects (2026-12-05, Sharon on 1.4.59: hen's phone had never been told).
     */
    @Test
    fun aHeaderSwitchAlreadyOnIsToldOnConnecting() = runTest {
        val prefs = TalkPrefsStore()
        com.chencohen.ptt.settings.PttSettings(prefs).batteryHeaderChats = setOf("testbot")
        val (_, hen, bot) = pairedPhones("testbot", prefs)
        hen.messaging.stop()
        advanceTimeBy(1_000)
        hen.work.launch { hen.messaging.start() }
        advanceTimeBy(5_000)
        assertEquals(setOf("hen"), bot.settings.batteryWantedBy)
        hen.stop()
        bot.stop()
    }

    @Test
    fun noBatteryThroughTheRoomWithoutTheHeaderSwitchOrSharing() = runTest {
        val (server, hen, bot) = pairedPhones("testbot")
        bot.messaging.setBattery(55, false)
        advanceUntilIdle()
        // Shown in the header, not shared with hen.
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().let { it.copy(batteryHeader = it.batteryHeader + "testbot") })
        advanceTimeBy(1_000)
        val (_, botRoom) = bothInTheRoom(server, hen, bot)
        assertTrue(botRoom.batterySent.isEmpty(), "not shared")

        // Shared now, while in the room: told through it (and once by message, as sharing starts).
        bot.share("hen", true)
        advanceTimeBy(1_000)
        assertEquals(1, botRoom.batterySent.size)

        // hen takes it out of the header: testbot's phone stops.
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().let { it.copy(batteryHeader = it.batteryHeader - "testbot") })
        advanceTimeBy(1_000)
        assertTrue(bot.settings.batteryWantedBy.isEmpty())
        bot.clock += BatteryRules.ROOM_EVERY_MS
        botRoom.listener!!.joined("hen.1")
        advanceTimeBy(1_000)
        assertEquals(1, botRoom.batterySent.size, "not wanted any more")
        assertTrue(server.ephemeral.none { it }, "no live asks")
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
    fun theBatteryGoesOnlyToAChatItIsSharedWith() = runTest {
        val (server, hen, bot) = pairedPhones("testbot")
        bot.messaging.setBattery(55, false)
        advanceUntilIdle()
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

        // Told again: now low.
        hen.clock += 60_000L
        bot.clock += 60_000L
        retell(bot, "hen")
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
}
