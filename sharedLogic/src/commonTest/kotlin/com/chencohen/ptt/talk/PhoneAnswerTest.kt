package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.MessagingState
import com.chencohen.ptt.messaging.PeerPhone
import com.chencohen.ptt.messaging.UserPresence
import com.chencohen.ptt.relay.PushKind
import com.chencohen.ptt.talk.live.Surface
import com.chencohen.ptt.talk.live.hearOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

// How a contact's phone would play my push, told as I open our chat (2026-12-31, hen): their phone answers the invite
// that opening it sends, even if it doesn't join the room.
class PhoneAnswerTest {
    private class Playing(var where: TalkRoute, val share: Double = 0.4) : TalkVolume by FakeVolume(5) {
        override fun expectedShare(talkVolume: Double?): Double = share
        override fun route(): TalkRoute = where
    }

    /** testbot's phone in the back with no right to sound: it isn't brought into the room, and a push there is late. */
    private class NoRights : SoundRights {
        override fun granted() = false
        override fun mutedNow() = false
        override fun playsLate(chat: String) = true
    }

    private class Both(val server: com.chencohen.ptt.messaging.FakeServer, val hen: TalkPhone, val bot: TalkPhone, val playing: Playing)

    private fun phonesTest(body: suspend TestScope.(Both) -> Unit) = runTest {
        val (server, hen, bot) = pairedPhones("testbot")
        try {
            server.liveTalk = true
            hen.messaging.live.transport = FakeRoom()
            bot.messaging.live.transport = FakeRoom()
            val playing = Playing(TalkRoute.HEADPHONES)
            bot.messaging.talk.volume = playing
            // No news of being in the chat: only the invite's answer can tell.
            hen.settings.presenceVisible = false
            advanceTimeBy(2_000)
            body(Both(server, hen, bot, playing))
        } finally {
            hen.stop()
            bot.stop()
        }
    }

    private fun TestScope.open(phone: TalkPhone, chat: String?) {
        phone.messaging.openChat = chat
        advanceTimeBy(2_000)
    }

    @Test
    fun openingTheChatBringsTheirVolumeWhetherTheyCanHearAndWhereItPlays() = phonesTest { p ->
        p.bot.messaging.setHear(Hear.DND)
        open(p.hen, "testbot")
        val phone = p.hen.state.phones["testbot"]
        assertEquals(Hear.DND, phone?.hear)
        assertEquals(TalkRoute.HEADPHONES, phone?.route)
        assertEquals(false, phone?.late, "Talk is on their screen")
        assertEquals(40, p.hen.state.volume["testbot"]?.percent)
        val answer = p.server.accepted.last { it.ephemeral && it.envelopes.all { e -> e.recipientUser == "hen" } }
        assertEquals(PushKind.NONE, answer.pushKind, "never a push")

        // Left, and nothing told again: forgotten.
        open(p.hen, null)
        advanceTimeBy(PeerPhone.FRESH_MS)
        assertNull(p.hen.state.phones["testbot"])
    }

    @Test
    fun aPhoneThatMayNotSoundInTheBackSaysAPushWouldBeLate() = phonesTest { p ->
        p.bot.messaging.soundRights = NoRights()
        p.bot.messaging.stop()
        // Woken by the invite's push.
        p.bot.work.launch { p.bot.messaging.wake() }
        open(p.hen, "testbot")
        assertEquals(true, p.hen.state.phones["testbot"]?.late)
    }

    @Test
    fun eachPartFollowsItsOwnSwitch() = phonesTest { p ->
        p.bot.messaging.setHear(Hear.SILENT)
        p.bot.settings.hearVisible = false
        p.bot.messaging.setTalkSettings(p.bot.messaging.talkSettings().copy(shareTalkVolume = false))
        open(p.hen, "testbot")
        assertEquals(PeerPhone(Hear.UNKNOWN, late = false, route = TalkRoute.HEADPHONES), p.hen.state.phones["testbot"])
        assertNull(p.hen.state.volume["testbot"])

        open(p.hen, null)
        advanceTimeBy(PeerPhone.FRESH_MS)
        p.bot.messaging.setTalkSettings(p.bot.messaging.talkSettings().copy(shareTalkOutput = false))
        assertEquals(false, p.bot.messaging.talkSettings().shareTalkOutput, "kept")
        open(p.hen, "testbot")
        assertNull(p.hen.state.phones["testbot"], "nothing they may see")
    }

    @Test
    fun headphonesTakenOffWhileIAmInTheChatAreTold() = phonesTest { p ->
        p.hen.settings.presenceVisible = true
        p.hen.messaging.showing(Surface.CHAT, "testbot")
        advanceTimeBy(3_000)
        assertEquals(TalkRoute.HEADPHONES, p.hen.state.phones["testbot"]?.route)
        p.playing.where = TalkRoute.SPEAKER
        p.bot.messaging.phoneChanged()
        advanceTimeBy(3_000)
        assertEquals(TalkRoute.SPEAKER, p.hen.state.phones["testbot"]?.route)
        p.hen.messaging.showing(Surface.CHAT, null)
        advanceTimeBy(1_000)
    }

    @Test
    fun whatAWokenPhoneToldStandsOnlyWhileItIsAway() {
        fun hear(presence: UserPresence?, told: Hear) = MessagingState(
            presence = listOfNotNull(presence).associateBy { it.user },
            phones = mapOf("dana" to PeerPhone(told, late = false, route = TalkRoute.UNKNOWN)),
        ).hearOf("dana", "dana")
        val away = UserPresence("dana", online = false, lastSeen = null)
        assertEquals(Hear.DND, hear(away, Hear.DND))
        assertEquals(Hear.DND, hear(null, Hear.DND))
        assertEquals(Hear.OFFLINE, hear(away, Hear.OK), "can hear, but away as before")
        assertEquals(Hear.OK, hear(UserPresence("dana", online = true, lastSeen = null, hear = Hear.OK), Hear.DND), "connected: their word now")
    }

    @Test
    fun aCarOnlyWithAndroidAutosWord() {
        assertEquals(TalkRoute.BLUETOOTH, TalkRoute.BLUETOOTH.inCar(false))
        assertEquals(TalkRoute.CAR, TalkRoute.BLUETOOTH.inCar(true))
        assertEquals(TalkRoute.CAR, TalkRoute.UNKNOWN.inCar(true))
        assertEquals(TalkRoute.HEADPHONES, TalkRoute.HEADPHONES.inCar(true))
        assertEquals(TalkRoute.EARPIECE, TalkRoute.EARPIECE.inCar(true))
        assertTrue(TalkRoute.entries.all { TalkRoute.of(it.code) == it })
        assertEquals(TalkRoute.UNKNOWN, TalkRoute.of(99), "a newer phone's")
    }
}
