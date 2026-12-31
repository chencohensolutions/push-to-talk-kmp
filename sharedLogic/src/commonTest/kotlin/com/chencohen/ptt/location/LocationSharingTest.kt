package com.chencohen.ptt.location

import com.chencohen.ptt.crypto.DeviceAddress
import com.chencohen.ptt.discovery.KeptDiscovery
import com.chencohen.ptt.messaging.ChatOption
import com.chencohen.ptt.messaging.Contact
import com.chencohen.ptt.messaging.FakeCryptoEngine
import com.chencohen.ptt.messaging.FakeServer
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.MessageNotifier
import com.chencohen.ptt.messaging.Messaging
import com.chencohen.ptt.messaging.MessagingController
import com.chencohen.ptt.messaging.MessagingStore
import com.chencohen.ptt.messaging.PreviewKind
import com.chencohen.ptt.messaging.MessagePreview
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.relay.PushKind
import com.chencohen.ptt.settings.EnrolledDevice
import com.chencohen.ptt.settings.KeyValueStore
import com.chencohen.ptt.settings.PttSettings
import com.chencohen.ptt.store.MemoryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class PlacePrefs : KeyValueStore {
    val values = mutableMapOf<String, String>()
    override fun getString(key: String) = values[key]
    override fun putString(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}

private class Quiet : MessageNotifier {
    var wentLive = 0
    override fun incoming(contact: Contact, unread: List<TextMessage>) {}
    override fun read(user: String) {}
    override fun photosJoined(contact: Contact?, group: Group?, unread: List<TextMessage>) {
        wentLive++
    }
}

private const val BEGAN = 1_000_000L

/** One phone against [server], its clock the test's. */
private class PlacePhone(val server: FakeServer, val user: String, val scope: TestScope, seed: Int, number: Int = 1, val store: MessagingStore = MessagingStore(MemoryStore()), engine: FakeCryptoEngine? = null) {
    val settings = PttSettings(PlacePrefs()).apply {
        serverUrl = "https://203.0.113.7:56400/query"
        identityAlias = "ptt-device-$user-$number"
        serverDiscovery = KeptDiscovery(fingerprint = "ab".repeat(32), id = "ID")
        device = EnrolledDevice(user, number, "Pixel")
        liveTyping = false
    }
    val engine = engine ?: FakeCryptoEngine(Random(seed))
    private val address = DeviceAddress(user, number)
    private val job = SupervisorJob()
    val notes = Quiet()
    fun now() = BEGAN + scope.testScheduler.currentTime
    val messaging = Messaging(settings, this.engine, store, server.api(address), server.connector(address), CoroutineScope(scope.coroutineContext + job), now = ::now, random = Random(seed)).also { it.notifier = notes }
    private val dispatcher = StandardTestDispatcher(scope.testScheduler)
    val controller = MessagingController(messaging, dispatcher, main = dispatcher)
    val location get() = controller.currentLocation
    var sent: LocationSend? = null

    fun chat(name: String) = messaging.state.value.conversations[name].orEmpty()
    fun at(place: Place) = controller.placeHere(place.latitude, place.longitude, place.accuracy, place.speed ?: -1f, place.heading ?: -1f, 0)
    fun send(chat: String, minutes: Int = 0) = controller.sendLocation(chat, minutes) { sent = it }

    fun stop() {
        controller.close()
        job.cancel()
    }
}

class LocationSharingTest {
    private suspend fun TestScope.pair(a: PlacePhone, b: PlacePhone) {
        val (code, _) = a.messaging.newPairCode()
        b.messaging.pairWith(code, verified = true)
        advanceTimeBy(5_000)
        assertTrue(a.messaging.accept(b.user))
        advanceTimeBy(5_000)
    }

    /** hen and dana, paired and connected. Nothing here waits for idle: a live share never is. */
    private fun two(body: suspend TestScope.(FakeServer, PlacePhone, PlacePhone) -> Unit) = runTest {
        val server = FakeServer().also { it.clock = { BEGAN + testScheduler.currentTime } }
        val hen = PlacePhone(server, "hen", this, 1)
        val dana = PlacePhone(server, "dana", this, 2)
        hen.controller.start()
        dana.controller.start()
        advanceTimeBy(5_000)
        pair(hen, dana)
        body(server, hen, dana)
        hen.stop()
        dana.stop()
    }

    private fun near(metres: Double, a: Place, b: Place?) = assertTrue(Geo.metres(a, assertNotNull(b)) <= metres, "$b is not at $a")

    @Test
    fun aKnownPlaceGoesAtOnceAndASharperOneTakesItsPlace() = two { server, hen, dana ->
        hen.at(spot(0.0, accuracy = 80f))
        runCurrent()
        val before = server.accepted.size
        hen.send("dana")
        runCurrent()
        advanceTimeBy(500)
        assertEquals(LocationSend.SENT, hen.sent)
        val mine = hen.chat("dana").single()
        assertEquals("📍 32.08530, 34.78180", mine.body, "what an older app shows")
        val theirs = dana.chat("hen").single()
        near(1.0, spot(0.0), theirs.location?.place)
        assertEquals(80f, theirs.location?.place?.accuracy)
        assertFalse(assertNotNull(theirs.location).here)
        assertEquals(PushKind.MESSAGE, server.accepted[before].pushKind, "it notifies as a message")
        assertEquals(PreviewKind.LOCATION, MessagePreview.of(theirs)?.kind)

        hen.at(spot(3.0, accuracy = 6f))
        advanceTimeBy(2_000)
        assertEquals(6f, dana.chat("hen").single().location?.place?.accuracy)
        assertEquals(6f, hen.chat("dana").single().location?.place?.accuracy)
        assertEquals(PushKind.NONE, server.pushKinds.last(), "and that never does")
        assertFalse(server.ephemeral.last(), "a phone that is off gets it later")
        // Ten seconds later it stays as it is, and this phone's place isn't read any more.
        advanceTimeBy(10_000)
        hen.at(spot(3.0, accuracy = 2f))
        advanceTimeBy(5_000)
        assertEquals(6f, dana.chat("hen").single().location?.place?.accuracy)
        assertEquals(PlaceNeed(), hen.location.need)
        // Its words can't be edited.
        assertFalse(hen.messaging.editText(mine.id, "elsewhere"))
    }

    @Test
    fun withNoPlaceInTenSecondsNothingIsSent() = two { _, hen, dana ->
        hen.send("dana")
        advanceTimeBy(1_000)
        assertEquals(setOf("dana"), hen.location.finding)
        assertEquals(1_000L, hen.location.need.everyMs)
        advanceTimeBy(9_500)
        assertEquals(LocationSend.NOT_FOUND, hen.sent)
        assertEquals(emptyList(), hen.chat("dana"))
        assertEquals(emptyList(), dana.chat("hen"))
        assertEquals(LocationState(clock = hen.location.clock), hen.location)
        // One that comes in time goes.
        hen.sent = null
        hen.send("dana")
        advanceTimeBy(4_000)
        hen.at(spot(0.0))
        advanceTimeBy(1_000)
        assertEquals(LocationSend.SENT, hen.sent)
    }

    @Test
    fun keepSharingMakesTheSameMessageLiveUntilStop() = two { server, hen, dana ->
        dana.controller.stop()
        hen.at(spot(0.0))
        hen.send("dana")
        advanceTimeBy(2_000)
        dana.controller.start()
        advanceTimeBy(1_000)
        val id = hen.chat("dana").single().id
        assertEquals(id, LocationRules.offer(hen.chat("dana"), hen.now())?.id)
        hen.controller.keepLocation(id, 60)
        advanceTimeBy(2_000)
        assertNull(LocationRules.offer(hen.chat("dana"), hen.now()))
        assertEquals(1, hen.location.mine.size)
        assertEquals(LocationRules.MOVING_MS, hen.location.need.everyMs)
        val theirs = dana.chat("hen").single()
        assertEquals(id, theirs.id)
        assertTrue(assertNotNull(theirs.location).live(dana.now()))
        assertEquals(1, dana.notes.wentLive, "their notification says so, quietly")
        assertEquals("hen", dana.location.others("hen", dana.now()).single().user)

        // Moving: a place each five seconds, live only, never a push.
        val before = server.accepted.size
        for (i in 1..20) {
            hen.at(spot(i * 10.0))
            advanceTimeBy(1_000)
        }
        val sent = server.accepted.drop(before).mapNotNull { server.contentOf(it)?.place }
        assertTrue(sent.size in 3..5, "${sent.size}")
        assertTrue(server.ephemeral.drop(before).all { it })
        near(60.0, spot(200.0), dana.location.shares.getValue(id).place)
        assertTrue(dana.location.shares.getValue(id).trail.size > 2)
        // Standing: only the heartbeat.
        advanceTimeBy(6_000)
        val still = server.accepted.size
        for (i in 1..120) {
            hen.at(spot(200.0))
            advanceTimeBy(1_000)
        }
        assertTrue(server.accepted.size - still in 1..3, "${server.accepted.size - still}")

        hen.controller.extendLocation("dana", 15)
        advanceTimeBy(1_000)
        assertEquals(hen.location.mine.getValue("dana").until, dana.chat("hen").single().location?.until)
        // A second tap while live opens the sheet.
        hen.send("dana")
        advanceTimeBy(1_000)
        assertEquals(LocationSend.LIVE_ALREADY, hen.sent)

        hen.controller.stopLocation("dana")
        advanceTimeBy(1_000)
        assertTrue(hen.location.mine.isEmpty() && dana.location.shares.isEmpty())
        val ended = assertNotNull(dana.chat("hen").single().location)
        assertTrue(ended.endedAt > 0)
        assertEquals(StopWhy.NONE, ended.why)
        near(1.0, spot(200.0), ended.place)
        assertEquals(ended.place.latitude, hen.chat("dana").single().location!!.place.latitude, 1e-6)
        assertEquals(PlaceNeed(), hen.location.need)
    }

    @Test
    fun aPhoneThatWasOffHearsThatItEnded() = two { _, hen, dana ->
        hen.at(spot(0.0))
        hen.send("dana", 60)
        advanceTimeBy(2_000)
        assertEquals(LocationSend.SENT, hen.sent)
        assertEquals(1, dana.location.shares.size)
        dana.controller.stop()
        advanceTimeBy(1_000)
        hen.controller.stopLocation("dana")
        advanceTimeBy(5_000)
        dana.controller.start()
        advanceTimeBy(5_000)
        assertTrue(assertNotNull(dana.chat("hen").single().location).endedAt > 0)
        assertTrue(dana.location.shares.isEmpty())
    }

    @Test
    fun itEndsAtItsTimeOnBothPhonesEvenIfMineIsOff() = two { _, hen, dana ->
        hen.at(spot(0.0))
        hen.send("dana", 15)
        advanceTimeBy(2_000)
        hen.stop()
        advanceTimeBy(16 * 60_000L)
        val ended = assertNotNull(dana.chat("hen").single().location)
        assertEquals(ended.until, ended.endedAt)
        assertTrue(dana.location.shares.isEmpty())
    }

    @Test
    fun everySecondWhileTheirMapIsOpen() = two { server, hen, dana ->
        hen.at(spot(0.0))
        hen.send("dana", 60)
        advanceTimeBy(6_000)
        fun places(seconds: Int): Int {
            val before = server.accepted.size
            repeat(seconds) {
                hen.at(spot(0.0))
                testScheduler.advanceTimeBy(1_000)
                testScheduler.runCurrent()
            }
            return server.accepted.drop(before).count { server.contentOf(it)?.place != null }
        }
        assertTrue(places(10) <= 1)
        dana.controller.locationMap("hen")
        assertTrue(places(20) in 17..21)
        assertEquals(1_000L, hen.location.need.everyMs)
        // Closed: at once back to every five.
        dana.controller.locationMap(null)
        assertTrue(places(10) <= 2)
        assertEquals(LocationRules.MOVING_MS, hen.location.need.everyMs)
        // Their phone went without a word: 15 seconds.
        dana.controller.locationMap("hen")
        places(3)
        dana.stop()
        places(17)
        assertEquals(LocationRules.MOVING_MS, hen.location.need.everyMs)
    }

    @Test
    fun inTheSamePlaceForTwoMinutesBothSharesStop() = two { _, hen, dana ->
        hen.at(spot(0.0))
        dana.at(spot(500.0))
        hen.send("dana", 60)
        dana.send("hen", 60)
        advanceTimeBy(3_000)
        assertEquals(2, hen.location.shares.size)
        suspend fun stand(seconds: Int, metres: Double) = repeat(seconds) {
            hen.at(spot(0.0))
            dana.at(spot(metres))
            advanceTimeBy(1_000)
        }
        stand(20, 500.0)
        assertEquals(0L, hen.location.mine.getValue("dana").sameSince)
        stand(60, 20.0)
        assertTrue(hen.location.mine.getValue("dana").sameSince > 0)
        // Apart again: counted from the start.
        stand(10, 300.0)
        assertEquals(0L, hen.location.mine.getValue("dana").sameSince)
        stand(135, 20.0)
        assertTrue(hen.location.mine.isEmpty() && dana.location.mine.isEmpty())
        for (m in hen.chat("dana") + dana.chat("hen")) assertEquals(StopWhy.MET, m.location?.why)
    }

    @Test
    fun keepGoingAndTheSwitchLeaveItOn() = two { _, hen, dana ->
        hen.at(spot(0.0))
        dana.at(spot(10.0))
        dana.messaging.setTalkSettings(dana.messaging.talkSettings().copy(locationStopsMet = false))
        assertFalse(dana.settings.locationStopsMet)
        hen.send("dana", 60)
        dana.send("hen", 60)
        repeat(60) {
            hen.at(spot(0.0))
            dana.at(spot(10.0))
            advanceTimeBy(1_000)
        }
        hen.controller.keepLocationGoing("dana")
        repeat(180) {
            hen.at(spot(0.0))
            dana.at(spot(10.0))
            advanceTimeBy(1_000)
        }
        assertEquals(1, hen.location.mine.size)
        assertEquals(1, dana.location.mine.size)
    }

    @Test
    fun whenOnlyIShareTheirPhoneSaysTheyAreCloseAndNotWhere() = two { server, hen, dana ->
        hen.at(spot(0.0))
        dana.at(spot(900.0))
        hen.send("dana", 60)
        advanceTimeBy(5_000)
        assertTrue(hen.location.mine.getValue("dana").near.isEmpty(), "far says nothing")
        val before = server.accepted.size
        dana.at(spot(80.0))
        advanceTimeBy(1_000)
        assertEquals(Near.CLOSE, hen.location.mine.getValue("dana").near["dana"]?.near)
        val said = server.accepted.drop(before).mapNotNull { server.contentOf(it) }.single { it.near != null }
        assertNull(said.place)
        assertNull(said.location)
        assertEquals(setOf("dana"), hen.chat("dana").single().location?.close?.keys)
        val first = hen.chat("dana").single().location?.close
        // Once a share, however often she comes and goes.
        dana.at(spot(300.0))
        advanceTimeBy(2_000)
        assertEquals(Near.FAR, hen.location.mine.getValue("dana").near["dana"]?.near)
        dana.at(spot(30.0))
        advanceTimeBy(2_000)
        assertEquals(first, hen.chat("dana").single().location?.close)
        // In the same place: it stops here too, by her word alone.
        repeat(125) {
            hen.at(spot(0.0))
            dana.at(spot(30.0))
            advanceTimeBy(1_000)
        }
        assertTrue(hen.location.mine.isEmpty())
        assertEquals(StopWhy.MET, dana.chat("hen").single().location?.why)
    }

    @Test
    fun comingHomeStopsItButNotStartingThere() = two { _, hen, dana ->
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(homeWifi = "Nest"))
        hen.messaging.setWifi("Nest")
        advanceTimeBy(1_000)
        hen.at(spot(0.0))
        hen.send("dana", 60)
        advanceTimeBy(30_000)
        assertEquals(1, hen.location.mine.size, "it began at home")
        hen.messaging.setWifi(null)
        advanceTimeBy(5_000)
        hen.messaging.setWifi("Nest")
        advanceTimeBy(3_000)
        assertTrue(hen.location.mine.isEmpty())
        assertEquals(StopWhy.HOME, dana.chat("hen").single().location?.why)
    }

    @Test
    fun deletedItIsGoneAndUndoneItComesBackOver() = two { _, hen, dana ->
        hen.at(spot(0.0))
        hen.send("dana", 60)
        advanceTimeBy(2_000)
        val id = hen.chat("dana").single().id
        hen.messaging.deleteMessage(id)
        advanceTimeBy(1_000)
        assertTrue(hen.location.mine.isEmpty() && dana.location.shares.isEmpty())
        assertNull(dana.chat("hen").single().location)
        hen.messaging.undoDelete(listOf(id))
        advanceTimeBy(1_000)
        assertTrue(assertNotNull(hen.chat("dana").single().location).endedAt > 0)
        assertTrue(assertNotNull(dana.chat("hen").single().location).endedAt > 0)
        // Deleted for me only: the others hear that it ended.
        hen.send("dana", 60)
        advanceTimeBy(2_000)
        val second = hen.chat("dana").last().id
        hen.messaging.deleteForMe(listOf(second))
        advanceTimeBy(1_000)
        assertTrue(assertNotNull(dana.chat("hen").single { it.id == second }.location).endedAt > 0)
    }

    @Test
    fun aShareLivesThroughARestart() = two { server, hen, dana ->
        hen.at(spot(0.0))
        hen.send("dana", 60)
        advanceTimeBy(2_000)
        hen.stop()
        advanceTimeBy(10_000)
        val again = PlacePhone(server, "hen", this, 9, store = hen.store, engine = hen.engine)
        again.controller.start()
        advanceTimeBy(3_000)
        assertEquals(1, again.location.mine.size)
        again.at(spot(700.0))
        advanceTimeBy(6_000)
        near(1.0, spot(700.0), dana.location.others("hen", dana.now()).single().place)
        again.stop()
        // Closed past its time: over as it opens.
        advanceTimeBy(61 * 60_000L)
        val late = PlacePhone(server, "hen", this, 10, store = hen.store, engine = hen.engine)
        late.controller.start()
        advanceTimeBy(3_000)
        assertTrue(late.location.mine.isEmpty())
        assertTrue(assertNotNull(late.chat("dana").single().location).endedAt > 0)
        late.stop()
    }

    @Test
    fun aPrivateLocationSaysNothingToOlderAppsAndIsCovered() = two { server, hen, dana ->
        hen.messaging.setChatOption("dana", ChatOption.PRIVATE, true)
        hen.at(spot(0.0))
        val before = server.accepted.size
        hen.send("dana")
        advanceTimeBy(2_000)
        val content = server.accepted.drop(before).mapNotNull { server.contentOf(it) }.first { it.text != null }
        assertTrue(hen.store.message(hen.chat("dana").single().id)!!.secret)
        assertNotNull(content.location, "opened by the codec")
        val covered = dana.chat("hen").single()
        assertTrue(covered.covered)
        assertNull(covered.location)
        assertNotNull(dana.store.message(covered.id)?.location)
    }

    @Test
    fun aGroupsShareGoesToEveryoneAndOneSaysTheyAreClose() = runTest {
        val server = FakeServer().also { it.clock = { BEGAN + testScheduler.currentTime } }
        val hen = PlacePhone(server, "hen", this, 1)
        val dana = PlacePhone(server, "dana", this, 2)
        val noa = PlacePhone(server, "noa", this, 3)
        listOf(hen, dana, noa).forEach { it.controller.start() }
        advanceTimeBy(5_000)
        pair(hen, dana)
        pair(hen, noa)
        val id = hen.messaging.groups.create("Trip", null).id
        hen.messaging.groups.invite(id, listOf("dana", "noa"))
        advanceTimeBy(5_000)
        val chat = Group.chatOf(id)
        dana.at(spot(0.0))
        noa.at(spot(60.0))
        hen.at(spot(5_000.0))
        advanceTimeBy(100)
        dana.send(chat, 60)
        advanceTimeBy(3_000)
        assertEquals("dana", hen.location.others(chat, hen.now()).single().user)
        // Noa isn't a contact of Dana's: said through the group.
        assertEquals(mapOf("noa" to Near.CLOSE), dana.location.mine.getValue(chat).near.mapValues { it.value.near })
        // Hen can't end or move Dana's share.
        hen.messaging.sendText(chat, "hi")
        hen.controller.stopLocation(chat)
        advanceTimeBy(1_000)
        assertEquals(1, noa.location.shares.size)
        dana.controller.stopLocation(chat)
        advanceTimeBy(1_000)
        assertTrue(noa.location.shares.isEmpty() && hen.location.shares.isEmpty())
        listOf(hen, dana, noa).forEach { it.stop() }
    }
}
