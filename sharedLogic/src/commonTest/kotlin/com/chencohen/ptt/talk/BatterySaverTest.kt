package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.Contact
import com.chencohen.ptt.messaging.MessageNotifier
import com.chencohen.ptt.messaging.SaverRules
import com.chencohen.ptt.messaging.TellKind
import com.chencohen.ptt.messaging.TellNotice
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.relay.PushKind
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// A phone saves its own battery (2026-12-22, hen: "each user handles their own battery saving strategy, not me"): at 15%
// it isn't brought into talk rooms and pushes wait for it, unless someone connects it anyway.
class BatterySaverTest {
    private suspend fun TestScope.push(hen: TalkPhone, urgent: Boolean = false): String {
        hen.work.launch { hen.talk.press("testbot", urgent = urgent) }
        advanceTimeBy(500)
        val id = hen.state.talk.own!!.clip
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(5_000)
        return id
    }

    /** Both phones with a talk room, as the app has; testbot at [percent], and hen's chat with it open. */
    private suspend fun TestScope.phones(percent: Int = 12): Triple<com.chencohen.ptt.messaging.FakeServer, TalkPhone, TalkPhone> {
        val (server, hen, bot) = pairedPhones("testbot")
        started += listOf(hen, bot)
        server.liveTalk = true
        hen.messaging.live.transport = FakeRoom()
        bot.messaging.live.transport = FakeRoom()
        bot.messaging.setBattery(percent, false)
        advanceTimeBy(1_000)
        return Triple(server, hen, bot)
    }

    private fun TestScope.open(phone: TalkPhone, chat: String?) {
        phone.messaging.openChat = chat
        advanceTimeBy(1_000)
    }

    private val started = mutableListOf<TalkPhone>()

    /** Stops the phones however [body] ends: an open chat tells the other phone again and again, so nothing gets idle. */
    private fun phonesTest(body: suspend TestScope.() -> Unit) = runTest {
        try {
            body()
        } finally {
            started.forEach { it.stop() }
        }
    }

    @Test
    fun savingBeginsAt15AndEndsOnAChargerAbove15() {
        fun saves(was: Boolean, percent: Int, charging: Boolean = false, on: Boolean = true, skipped: Boolean = false) =
            SaverRules.saves(was, percent, charging, on, skipped)
        assertFalse(saves(false, 16))
        assertTrue(saves(false, 15))
        assertTrue(saves(true, 19), "goes on until 20%")
        assertFalse(saves(true, 20))
        assertTrue(saves(true, 15, charging = true), "on the charger it goes on until above 15%")
        assertFalse(saves(true, 16, charging = true))
        assertFalse(saves(false, 5, charging = true), "nor does it begin there")
        assertFalse(saves(false, 5, on = false))
        assertFalse(saves(false, 5, skipped = true))
        assertFalse(saves(true, -1), "never told: iOS")
    }

    @Test
    fun aLowPhoneSaysSoAndIsntBroughtIntoTheRoomNorPlaysAPush() = phonesTest {
        val (server, hen, bot) = phones()
        assertEquals(mapOf("testbot" to true), server.saving.toMap())
        assertTrue(bot.state.saver.own)
        assertTrue(hen.messaging.savesBattery("testbot"))

        val warmed = server.pushKinds.count { it == PushKind.WARM }
        open(hen, "testbot")
        assertEquals(warmed, server.pushKinds.count { it == PushKind.WARM }, "hen's open chat doesn't warm it")
        assertFalse(bot.messaging.live.inRoom("hen"))

        val saved = push(hen)
        assertFalse(bot.messaging.live.inRoom("hen"))
        assertTrue(bot.speaker.played.isEmpty(), "not out loud")
        assertEquals(listOf(HeardStatus.SAVED_LOW_BATTERY), bot.host.notifiedWhy)
        assertEquals(HeardStatus.SAVED_LOW_BATTERY, hen.state.talk.heard[saved]?.get("testbot"))
    }

    @Test
    fun theBarsPushDoesntJoinTheRoomForASavedPushAndAnUrgentOneDoes() = phonesTest {
        val (_, hen, bot) = phones()
        hen.work.launch { hen.talk.press("testbot") }
        advanceTimeBy(3_000)
        assertTrue(bot.talk.savingFrom("hen"))
        bot.messaging.live.pushShowing("hen")
        advanceTimeBy(3_000)
        assertFalse(bot.messaging.live.inRoom("hen"), "the bar's Push doesn't join for it")
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(3_000)
        assertFalse(bot.talk.savingFrom("hen"))
        assertFalse(bot.messaging.live.inRoom("hen"), "over, with Push still showing to answer: not joined for that")
        bot.messaging.live.pushShowing(null)
        advanceTimeBy(120_000)

        val before = bot.host.notifiedWhy.size
        hen.work.launch { hen.talk.press("testbot", urgent = true) }
        advanceTimeBy(3_000)
        assertTrue(bot.messaging.live.inRoom("hen"))
        assertEquals(before, bot.host.notifiedWhy.size)
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(3_000)
    }

    @Test
    fun connectAnywayBringsItInUntilTheChatIsLeft() = phonesTest {
        val (server, hen, bot) = phones()
        open(hen, "testbot")
        hen.messaging.connectAnyway("testbot")
        advanceTimeBy(2_000)
        assertTrue(bot.messaging.live.inRoom("hen"))
        assertTrue(server.wokeSaving, "wakes a sleeping phone")
        assertEquals("hen", bot.state.saver.connectedBy["hen"])
        assertFalse(hen.messaging.savesBattery("testbot"))
        push(hen)
        assertTrue(bot.host.notifiedWhy.isEmpty(), "heard live")

        open(hen, null)
        assertTrue(bot.state.saver.connectedBy.isEmpty())
        assertTrue(hen.state.saver.connected.isEmpty())
        bot.clock += 120_000
        advanceTimeBy(120_000)
        assertFalse(bot.messaging.live.inRoom("hen"))
    }

    @Test
    fun theLowPhoneMayDisconnectAndStaysOutUntilItsSavingEnds() = phonesTest {
        val (_, hen, bot) = phones()
        open(hen, "testbot")
        hen.messaging.connectAnyway("testbot")
        advanceTimeBy(2_000)
        bot.messaging.disconnectSaving("hen")
        advanceTimeBy(2_000)
        assertFalse(bot.messaging.live.inRoom("hen"))
        val shown = hen.state.saver.of("testbot", listOf("testbot"))
        assertEquals(listOf("testbot"), shown.stayed)
        assertFalse(shown.canConnect)
        assertTrue(hen.messaging.savesBattery("testbot"))
        hen.messaging.connectAnyway("testbot")
        advanceTimeBy(2_000)
        assertFalse(bot.messaging.live.inRoom("hen"), "not let in again")

        // Charged above 15%: everything as usual, and warmed at once as the chat is open.
        bot.messaging.setBattery(16, true)
        advanceTimeBy(2_000)
        assertFalse(bot.state.saver.own)
        assertTrue(hen.state.saver.savers.isEmpty() && hen.state.saver.stayed.isEmpty())
        assertTrue(bot.messaging.live.inRoom("hen"))
    }

    @Test
    fun itsUsersSettingsDecide() = phonesTest {
        val (server, hen, bot) = phones()
        bot.messaging.setTalkSettings(bot.messaging.talkSettings().copy(connectAnyway = false))
        advanceTimeBy(1_000)
        assertEquals(mapOf("testbot" to false), server.saving.toMap())
        assertFalse(hen.state.saver.of("testbot", listOf("testbot")).canConnect)
        open(hen, "testbot")
        hen.messaging.connectAnyway("testbot")
        advanceTimeBy(2_000)
        assertFalse(bot.messaging.live.inRoom("hen"), "its own phone holds to it")

        bot.messaging.skipSaving()
        advanceTimeBy(1_000)
        assertFalse(bot.state.saver.own)
        assertTrue(server.saving.isEmpty())
        bot.messaging.setBattery(9, false)
        advanceTimeBy(1_000)
        assertFalse(bot.state.saver.own, "not this time")
        bot.messaging.setBattery(30, true)
        bot.messaging.setBattery(14, false)
        advanceTimeBy(1_000)
        assertTrue(bot.state.saver.own, "charged since: saves again")

        bot.messaging.setTalkSettings(bot.messaging.talkSettings().copy(saveOwnBattery = false))
        advanceTimeBy(1_000)
        assertFalse(bot.state.saver.own)
        assertTrue(server.saving.isEmpty())
    }

    @Test
    fun savingInTheRoomOfSomeonesOpenChatLeavesIt() = phonesTest {
        val (_, hen, bot) = phones(percent = 40)
        open(hen, "testbot")
        assertTrue(bot.messaging.live.inRoom("hen"))
        bot.messaging.setBattery(15, false)
        advanceTimeBy(1_000)
        bot.clock += 120_000
        advanceTimeBy(120_000)
        assertFalse(bot.messaging.live.inRoom("hen"))
        // Its own chat opened: joined as usual.
        open(bot, "hen")
        bot.messaging.live.show("hen")
        advanceTimeBy(2_000)
        assertTrue(bot.messaging.live.inRoom("hen"))
    }

    @Test
    fun homeDoesntJoinTheRoomOfWhomItShowsWhileThePhoneSaves() = phonesTest {
        val (_, hen, bot) = phones(percent = 40)
        bot.messaging.setHere("hen")
        advanceTimeBy(1_000)
        assertTrue(bot.messaging.live.inRoom("hen"), "home's chosen chat is joined as always")
        bot.messaging.setBattery(15, false)
        advanceTimeBy(1_000)
        bot.clock += 120_000
        advanceTimeBy(120_000)
        assertFalse(bot.messaging.live.inRoom("hen"))
        push(hen)
        assertFalse(bot.messaging.live.inRoom("hen"))
        assertEquals(listOf(HeardStatus.SAVED_LOW_BATTERY), bot.host.notifiedWhy)
        bot.messaging.setHere(null)
        bot.messaging.setHere("hen")
        bot.messaging.start()
        advanceTimeBy(1_000)
        assertFalse(bot.messaging.live.inRoom("hen"), "nor on opening the app")
        bot.messaging.setBattery(16, true)
        advanceTimeBy(1_000)
        assertTrue(bot.messaging.live.inRoom("hen"))
        bot.messaging.setHere(null)
    }

    @Test
    fun anOlderServerIsToldNothing() = phonesTest {
        val (server, hen, bot) = pairedPhones("testbot")
        started += listOf(hen, bot)
        server.batterySaver = false
        // Both connect again to it.
        bot.messaging.socket.stop()
        bot.messaging.socket.start()
        advanceTimeBy(2_000)
        bot.messaging.setBattery(10, false)
        advanceTimeBy(2_000)
        assertTrue(server.saving.isEmpty())
        assertTrue(bot.state.saver.own, "and it still saves its own")
    }

    @Test
    fun liveTypingStopsBothWaysWhileItSaves() = phonesTest {
        val (_, hen, bot) = phones(percent = 7)
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().let { it.copy(liveTypingFor = it.liveTypingFor + ("testbot" to true)) })
        bot.messaging.setTalkSettings(bot.messaging.talkSettings().let { it.copy(liveTypingFor = it.liveTypingFor + ("hen" to true)) })
        hen.messaging.draft("testbot", "Hello")
        advanceTimeBy(500)
        assertNull(bot.state.drafts["hen"], "hen's live typing stops to a phone that saves")
        bot.messaging.draft("hen", "Hi")
        advanceTimeBy(500)
        assertNull(hen.state.drafts["testbot"], "and testbot's own")

        bot.messaging.setBattery(16, true)
        advanceTimeBy(1_000)
        hen.messaging.draft("testbot", "Hello")
        advanceTimeBy(500)
        assertEquals("Hello", bot.state.drafts["hen"]?.text)
        hen.messaging.draftDone("testbot")
    }

    /** "Tell me when" (2026-12-22, hen: "should still work even when low battery"): asked by [asker], who saves or not. */
    private suspend fun TestScope.tellWhen(server: com.chencohen.ptt.messaging.FakeServer, asker: TalkPhone, asked: TalkPhone) {
        val told = mutableListOf<TellNotice>()
        asker.messaging.notifier = object : MessageNotifier {
            override fun incoming(contact: Contact, unread: List<TextMessage>) = Unit
            override fun read(user: String) = Unit
            override fun told(notice: TellNotice) {
                told += notice
            }
        }
        asked.controller.stop()
        advanceTimeBy(1_000)
        asker.messaging.sendText(asked.user, "Are you near a charger?")
        asker.messaging.setTell(asked.user, TellKind.ARRIVES, true)
        asker.messaging.setTell(asked.user, TellKind.READS, true)
        advanceTimeBy(1_000)
        assertTrue(told.isEmpty())
        asked.controller.start()
        advanceTimeBy(3_000)
        assertEquals(listOf(TellKind.ARRIVES), told.map { it.kind })
        val from = server.pushKinds.size
        asked.messaging.markRead(asker.user)
        advanceTimeBy(3_000)
        assertEquals(listOf(TellKind.ARRIVES, TellKind.READS), told.map { it.kind })
        val wake = (from until server.pushKinds.size).filter { server.pushUsers[it] == asker.user }
        assertEquals(listOf(PushKind.MESSAGE), wake.map { server.pushKinds[it] }, "a push that wakes a phone that saves too")
    }

    @Test
    fun theAppStartedAgainStillSavesAndChargedMeanwhileSaysSo() = phonesTest {
        val server = com.chencohen.ptt.messaging.FakeServer()
        val prefs = TalkPrefsStore()
        com.chencohen.ptt.settings.PttSettings(prefs).savingBattery = true
        val bot = TalkPhone(server, "testbot", this, 3, prefs)
        started += bot
        assertTrue(bot.state.saver.own)
        bot.messaging.setBattery(12, false)
        advanceTimeBy(100)
        assertTrue(bot.state.saver.own)
        assertEquals(12, bot.state.saver.percent)
        bot.messaging.setBattery(40, true)
        advanceTimeBy(100)
        assertFalse(bot.state.saver.own)
    }

    @Test
    fun tellMeWhenIsAnsweredByAPhoneThatSaves() = phonesTest {
        val (server, hen, bot) = phones(percent = 5)
        tellWhen(server, asker = hen, asked = bot)
        assertTrue(bot.state.saver.own)
    }

    @Test
    fun tellMeWhenTellsAPhoneThatSaves() = phonesTest {
        val (server, hen, bot) = phones(percent = 5)
        tellWhen(server, asker = bot, asked = hen)
        assertTrue(bot.state.saver.own)
    }
}
