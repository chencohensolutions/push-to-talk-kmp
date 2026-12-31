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
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class PlacePrefs : KeyValueStore {
    val values = mutableMapOf<String, String>()
    override fun getString(key: String) = values[key]
    override fun putString(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}

internal class Quiet : MessageNotifier {
    var wentLive = 0
    override fun incoming(contact: Contact, unread: List<TextMessage>) {}
    override fun read(user: String) {}
    override fun photosJoined(contact: Contact?, group: Group?, unread: List<TextMessage>) {
        wentLive++
    }
}

internal const val BEGAN = 1_000_000L

/** One phone against [server], its clock the test's. */
internal class PlacePhone(val server: FakeServer, val user: String, val scope: TestScope, seed: Int, number: Int = 1, val store: MessagingStore = MessagingStore(MemoryStore()), engine: FakeCryptoEngine? = null, planner: com.chencohen.ptt.location.meet.RoutePlanner = com.chencohen.ptt.location.meet.StraightPlanner) {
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
    val messaging = Messaging(settings, this.engine, store, server.api(address), server.connector(address), CoroutineScope(scope.coroutineContext + job), now = ::now, random = Random(seed), routePlanner = planner).also { it.notifier = notes }
    private val dispatcher = StandardTestDispatcher(scope.testScheduler)
    val controller = MessagingController(messaging, dispatcher, main = dispatcher, compute = dispatcher)
    val location get() = controller.currentLocation
    var sent: LocationSend? = null

    fun chat(name: String) = messaging.state.value.conversations[name].orEmpty()
    fun at(place: Place) = controller.placeHere(place, 0)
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
        assertTrue(server.ephemeral.last(), "only to a phone connected now")
        // A minute later it stays as it is, and this phone's place isn't read any more.
        advanceTimeBy(56_000)
        assertEquals(1_000L, hen.location.need.everyMs)
        assertTrue(hen.location.reads)
        advanceTimeBy(3_000)
        assertFalse(server.ephemeral.last(), "a phone that is off gets the last one later")
        val told = server.accepted.size
        hen.at(spot(3.0, accuracy = 2f))
        advanceTimeBy(5_000)
        assertEquals(6f, dana.chat("hen").single().location?.place?.accuracy)
        assertEquals(PlaceNeed(), hen.location.need)
        assertEquals(told, server.accepted.size)
        assertFalse(hen.location.reads)
        assertEquals(emptyList(), hen.store.paths.path(mine.id), "no path is kept")
        assertTrue(hen.location.shares.isEmpty() && dana.location.shares.isEmpty(), "and it is nowhere live")
        // Its words can't be edited.
        assertFalse(hen.messaging.editText(mine.id, "elsewhere"))
    }

    /** The places of [id] that went after it, with whether only to the phones connected. */
    private fun FakeServer.placesFrom(at: Int) = accepted.drop(at).mapIndexedNotNull { i, sent -> contentOf(sent)?.place?.let { it to ephemeral[at + i] } }

    @Test
    fun aLocationGetsBetterAtMostEveryThreeSecondsAndAPhoneThatIsOffGetsTheLast() = two { server, hen, dana ->
        hen.at(spot(0.0, accuracy = 60f))
        hen.send("dana")
        advanceTimeBy(1_500)
        dana.controller.stop()
        runCurrent()
        val before = server.accepted.size
        // One better each second, then walking on.
        for (i in 1..6) {
            hen.at(spot(0.0, accuracy = 60f - i * 9))
            advanceTimeBy(1_000)
        }
        val quick = server.placesFrom(before).size
        assertTrue(quick in 2..3, "$quick")
        for (i in 1..20) {
            hen.at(spot(i * 4.0, accuracy = 6f))
            advanceTimeBy(1_000)
        }
        near(16.0, spot(80.0), hen.chat("dana").single().location?.place)
        // The app leaves the screen: it goes on.
        hen.controller.stop()
        hen.at(spot(200.0, accuracy = 8f))
        advanceTimeBy(4_000)
        near(1.0, spot(200.0), hen.chat("dana").single().location?.place)
        assertTrue(hen.location.reads)
        advanceTimeBy(35_000)
        assertFalse(hen.location.reads)
        val sent = server.placesFrom(before)
        assertEquals(1, sent.count { !it.second }, "one waits for a phone that is off")
        assertFalse(sent.last().second)
        dana.controller.start()
        advanceTimeBy(3_000)
        near(1.0, spot(200.0), dana.chat("hen").single().location?.place)
    }

    @Test
    fun aLocationStopsGettingBetterOnceItIsGoodOrLiveOrDeleted() = two { server, hen, dana ->
        fun stand(seconds: Int, accuracy: Float) = repeat(seconds) {
            hen.at(spot(0.0, accuracy = accuracy))
            advanceTimeBy(1_000)
        }
        // Good from the start: ten seconds more, and nothing goes after it.
        stand(1, 4f)
        hen.send("dana")
        runCurrent()
        val before = server.accepted.size
        stand(9, 4f)
        assertTrue(hen.location.reads)
        stand(3, 4f)
        assertFalse(hen.location.reads)
        assertEquals(emptyList(), server.placesFrom(before))
        // A good place that isn't read again isn't trusted: it is looked for the whole minute.
        hen.send("dana")
        advanceTimeBy(20_000)
        assertTrue(hen.location.reads)
        // Live in that minute: it goes on from there, with the live share's rules.
        val id = hen.chat("dana").last().id
        hen.controller.keepLocation(id, 15)
        advanceTimeBy(2_000)
        assertEquals(emptySet(), hen.location.sharpening)
        assertTrue(hen.location.reads)
        hen.controller.stopLocation("dana")
        advanceTimeBy(1_000)
        assertFalse(hen.location.reads)
        // Deleted: it stops, and nothing more is said of it.
        hen.at(spot(0.0, accuracy = 50f))
        hen.send("dana")
        advanceTimeBy(1_000)
        hen.messaging.deleteMessage(hen.chat("dana").last().id)
        advanceTimeBy(2_000)
        assertFalse(hen.location.reads)
        val after = server.accepted.size
        hen.at(spot(0.0, accuracy = 5f))
        advanceTimeBy(5_000)
        assertEquals(after, server.accepted.size)
    }

    @Test
    fun aPlainLocationOnScreenReadsMyPlaceOnce() = two { _, hen, dana ->
        hen.at(spot(0.0))
        hen.send("dana")
        advanceTimeBy(15_000)
        val id = dana.chat("hen").single().id
        fun line() = LocationBubble.of(dana.chat("hen").single(), dana.location, dana.now())!!.line
        assertEquals(PlaceNeed(), dana.location.need, "nothing is read for one that isn't on screen")
        dana.controller.looksAtLocation(id, true)
        runCurrent()
        assertEquals(1_000L, dana.location.need.everyMs)
        // An old place the phone had says nothing: it goes on.
        dana.controller.placeHere(spot(500.0), 10 * 60_000)
        advanceTimeBy(1_000)
        assertEquals(1_000L, dana.location.need.everyMs)
        assertIs<BubbleLine.Exact>(line())
        dana.at(spot(1_200.0))
        advanceTimeBy(500)
        assertEquals(PlaceNeed(), dana.location.need, "once")
        assertEquals(HowFar("1.2", true), assertIs<BubbleLine.From>(line()).away)
        // Still on screen when that place has grown old: read again, the distance staying meanwhile.
        advanceTimeBy(LocationRules.KNOWN_FRESH_MS)
        assertEquals(1_000L, dana.location.need.everyMs)
        assertIs<BubbleLine.From>(line())
        // Location isn't allowed, or nothing is found: it stops, and is not tried again at once.
        advanceTimeBy(LocationRules.FIND_MS + 500)
        assertEquals(PlaceNeed(), dana.location.need)
        advanceTimeBy(60_000)
        assertEquals(PlaceNeed(), dana.location.need)
        assertIs<BubbleLine.Exact>(line())
        // Off the screen and on again: asked at once; in the back not at all, and again in the front.
        dana.controller.looksAtLocation(id, false)
        dana.controller.looksAtLocation(id, true)
        runCurrent()
        assertEquals(1_000L, dana.location.need.everyMs)
        dana.controller.stop()
        runCurrent()
        assertEquals(PlaceNeed(), dana.location.need)
        dana.controller.start()
        runCurrent()
        assertEquals(1_000L, dana.location.need.everyMs)
        dana.controller.looksAtLocation(id, false)
        runCurrent()
        assertEquals(PlaceNeed(), dana.location.need)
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
        assertEquals(1_000L, hen.location.need.everyMs, "read each second, whoever looks")
        val theirs = dana.chat("hen").single()
        assertEquals(id, theirs.id)
        assertTrue(assertNotNull(theirs.location).live(dana.now()))
        assertEquals(1, dana.notes.wentLive, "their notification says so, quietly")
        assertEquals("hen", dana.location.others("hen", dana.now()).single().user)

        // Moving with no speed said, so nobody can guess where: a place each three seconds, live only, never a push.
        val before = server.accepted.size
        for (i in 1..20) {
            hen.at(spot(i * 10.0))
            advanceTimeBy(1_000)
        }
        val sent = server.accepted.drop(before).mapNotNull { server.contentOf(it)?.place }
        assertTrue(sent.size in 5..7, "${sent.size}")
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
        // Their phone went without a word: 15 seconds.
        dana.controller.locationMap("hen")
        places(3)
        dana.stop()
        places(17)
        assertTrue(places(20) <= 1)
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
        assertTrue(dana.messaging.talkSettings().streetMaps, "on until it is turned off")
        assertFalse(dana.messaging.talkSettings().locationTurns, "north up until it is turned on")
        dana.messaging.setTalkSettings(dana.messaging.talkSettings().copy(locationPaths = MapPaths(on = false), streetMaps = false, locationTurns = true))
        assertTrue(dana.settings.locationTurns && dana.messaging.talkSettings().locationTurns, "kept on this phone")
        assertFalse(dana.settings.streetMaps)
        assertFalse(dana.settings.locationPaths.on || dana.messaging.talkSettings().locationPaths.on, "the paths stay off, on this phone")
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

    /** hen's location sent and kept until [ends], a moment later. */
    private fun TestScope.keepUntil(hen: PlacePhone, chat: String, ends: ShareEnd): String {
        hen.send(chat)
        advanceTimeBy(2_000)
        val id = hen.chat(chat).last { it.outgoing }.id
        hen.controller.keepLocationUntil(id, ends)
        advanceTimeBy(2_000)
        return id
    }

    /** Both phones read their places each second, [metres] apart. */
    private fun TestScope.stand(hen: PlacePhone, dana: PlacePhone, seconds: Int, metres: Double) = repeat(seconds) {
        hen.at(spot(0.0))
        dana.at(spot(metres))
        advanceTimeBy(1_000)
    }

    @Test
    fun untilImHomeEndsThereWithTheSwitchOffAndNothingElseEndsIt() = two { _, hen, dana ->
        // Both switches off: what was chosen for this share holds all the same.
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(homeWifi = "Nest", locationStopsHome = false, locationStopsMet = false))
        advanceTimeBy(1_000)
        hen.at(spot(0.0))
        keepUntil(hen, "dana", ShareEnd.HOME)
        assertEquals(ShareEnd.HOME, hen.location.mine.getValue("dana").ends)
        val theirs = assertNotNull(dana.chat("hen").single().location)
        assertEquals(ShareEnd.HOME, theirs.ends, "their bubble says it too")
        assertEquals(LocationRules.LONGEST_MS, theirs.until - theirs.since, "what an older app goes by")
        // More time means nothing to it.
        hen.controller.extendLocation("dana", 60)
        // Beside dana for long, who shares too, with the switch on: it is not home.
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(locationStopsMet = true))
        dana.messaging.setTalkSettings(dana.messaging.talkSettings().copy(locationStopsMet = false))
        dana.at(spot(10.0))
        dana.send("hen", 60)
        stand(hen, dana, 150, 10.0)
        assertEquals(theirs.until, hen.location.mine.getValue("dana").until)
        assertEquals(0L, hen.location.mine.getValue("dana").sameSince)
        // Another Wi-Fi, then home.
        hen.messaging.setWifi("Cafe")
        advanceTimeBy(3_000)
        assertEquals(1, hen.location.mine.size)
        hen.messaging.setWifi("Nest")
        advanceTimeBy(3_000)
        assertTrue(hen.location.mine.isEmpty())
        val over = LocationBubble.of(dana.chat("hen").first(), dana.location, dana.now())!!.head
        assertEquals(StopWhy.HOME, assertIs<BubbleHead.Ended>(over).why)
    }

    @Test
    fun untilImHomeIsUntilImBackAtHomeAndNothingWithNoHomeKnown() = two { _, hen, dana ->
        fun offered() = LocationRules.ends(hen.messaging.state.value, "dana")
        assertEquals(listOf(ShareEnd.TOGETHER), offered())
        hen.at(spot(0.0))
        val id = keepUntil(hen, "dana", ShareEnd.HOME)
        assertTrue(hen.location.mine.isEmpty())
        assertEquals(id, LocationRules.offer(hen.chat("dana"), hen.now())?.id, "it is as it was")
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(homeWifi = "Nest"))
        advanceTimeBy(1_000)
        assertEquals(listOf(ShareEnd.HOME, ShareEnd.TOGETHER), offered())
        hen.messaging.setWifi("Nest")
        advanceTimeBy(1_000)
        assertEquals(listOf(ShareEnd.BACK_HOME, ShareEnd.TOGETHER), offered())
        // Home by the time it was tapped.
        hen.controller.keepLocationUntil(id, ShareEnd.HOME)
        advanceTimeBy(1_000)
        assertTrue(hen.location.mine.isEmpty())
        assertEquals(listOf(ShareEnd.BACK_HOME), LocationRules.ends(hen.messaging.state.value, "noa"), "nobody there to be together with")
        assertFalse(assertNotNull(dana.chat("hen").single().location).wasLive)
    }

    @Test
    fun untilImBackHomeCountsOnceILeftAndNotForABlinkOfTheWifi() = two { server, hen, dana ->
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(homeWifi = "Nest", locationStopsHome = false))
        hen.messaging.setWifi("Nest")
        advanceTimeBy(1_000)
        hen.at(spot(0.0))
        val id = keepUntil(hen, "dana", ShareEnd.BACK_HOME)
        val theirs = assertNotNull(dana.chat("hen").single().location)
        assertEquals(ShareEnd.BACK_HOME to LocationRules.LONGEST_MS, theirs.ends to theirs.until - theirs.since, "live at once, and theirs says it")
        advanceTimeBy(10 * 60_000L)
        assertEquals(1, hen.location.mine.size, "at home it only waits")
        // The Wi-Fi goes for a moment, twice: neither was going out, nor are they added up.
        repeat(2) {
            hen.messaging.setWifi(null)
            advanceTimeBy(90_000)
            hen.messaging.setWifi("Nest")
            advanceTimeBy(5_000)
        }
        assertEquals(1, hen.location.mine.size)
        assertFalse(assertNotNull(hen.chat("dana").single().location).left)
        hen.messaging.setWifi(null)
        advanceTimeBy(LocationRules.LEFT_MS + 3_000)
        assertTrue(assertNotNull(hen.chat("dana").single().location).left)
        // Android ends the app while I am out: kept with the share, coming home still ends it.
        hen.stop()
        advanceTimeBy(20 * 60_000L)
        val again = PlacePhone(server, "hen", this, 9, store = hen.store, engine = hen.engine)
        again.controller.start()
        again.messaging.setTalkSettings(again.messaging.talkSettings().copy(homeWifi = "Nest", locationStopsHome = false))
        advanceTimeBy(3_000)
        assertEquals(ShareEnd.BACK_HOME, again.location.mine.getValue("dana").ends)
        again.messaging.setWifi("Nest")
        advanceTimeBy(5_000)
        assertTrue(again.location.mine.isEmpty())
        assertEquals(StopWhy.HOME, assertNotNull(dana.chat("hen").single { it.id == id }.location).why)
        again.stop()
    }

    @Test
    fun untilImBackHomeTappedOnTheWayOutIsUntilImHome() = two { _, hen, dana ->
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(homeWifi = "Nest"))
        advanceTimeBy(1_000)
        hen.at(spot(0.0))
        keepUntil(hen, "dana", ShareEnd.BACK_HOME)
        assertEquals(ShareEnd.HOME, hen.location.mine.getValue("dana").ends)
        // Until together instead, and at home until back there: that one begins anew.
        hen.controller.runLocationUntil("dana", ShareEnd.TOGETHER)
        advanceTimeBy(1_000)
        hen.messaging.setWifi("Nest")
        advanceTimeBy(2_000)
        hen.controller.runLocationUntil("dana", ShareEnd.BACK_HOME)
        advanceTimeBy(5_000)
        assertEquals(ShareEnd.BACK_HOME, hen.location.mine.getValue("dana").ends)
        assertEquals(ShareEnd.BACK_HOME, dana.chat("hen").single().location?.ends)
    }

    @Test
    fun untilTogetherGoesByWhoSharesAndHomeDoesNotEndIt() = two { _, hen, dana ->
        for (phone in listOf(hen, dana)) phone.messaging.setTalkSettings(phone.messaging.talkSettings().copy(locationStopsMet = false))
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(homeWifi = "Nest"))
        advanceTimeBy(1_000)
        hen.at(spot(0.0))
        dana.at(spot(900.0))
        keepUntil(hen, "dana", ShareEnd.TOGETHER)
        // Nobody near: it goes on. Home doesn't end it.
        stand(hen, dana, 150, 900.0)
        hen.messaging.setWifi("Nest")
        stand(hen, dana, 5, 900.0)
        assertEquals(1, hen.location.mine.size)
        // She shares too, for an hour, elsewhere, and comes.
        dana.send("hen", 60)
        stand(hen, dana, 20, 400.0)
        assertEquals(0L, hen.location.mine.getValue("dana").sameSince)
        stand(hen, dana, 60, 20.0)
        assertTrue(hen.location.mine.getValue("dana").stopsAt > 0, "counting down, its switch off")
        stand(hen, dana, 65, 20.0)
        assertTrue(hen.location.mine.isEmpty())
        assertEquals(StopWhy.MET, dana.chat("hen").single { !it.outgoing }.location?.why)
        assertEquals(1, dana.location.mine.size, "hers goes by its time and her switch")
    }

    @Test
    fun untilTogetherEndsByTheWordOfAPhoneThatDoesNotShare() = two { _, hen, dana ->
        for (phone in listOf(hen, dana)) phone.messaging.setTalkSettings(phone.messaging.talkSettings().copy(locationStopsMet = false))
        hen.at(spot(0.0))
        dana.at(spot(900.0))
        keepUntil(hen, "dana", ShareEnd.TOGETHER)
        fun mine() = hen.location.mine.getValue("dana")
        stand(hen, dana, 5, 900.0)
        assertTrue(mine().near.isEmpty())
        // Close isn't together.
        stand(hen, dana, 150, 70.0)
        assertEquals(0L, mine().sameSince)
        stand(hen, dana, 100, 10.0)
        assertTrue(mine().stopsAt > 0)
        // A little further: from the start again.
        stand(hen, dana, 3, 70.0)
        assertEquals(0L, mine().sameSince)
        // Her word is said again while it holds, so it stays fresh all through the two minutes.
        repeat(110) {
            stand(hen, dana, 1, 10.0)
            assertTrue(hen.messaging.location.state.value.let { it.clock - mine().near.getValue("dana").at } <= LocationRules.NEAR_EVERY_MS + 2_000)
        }
        assertEquals(1, hen.location.mine.size)
        stand(hen, dana, 15, 10.0)
        assertTrue(hen.location.mine.isEmpty())
        assertEquals(StopWhy.MET, dana.chat("hen").single().location?.why)
        assertTrue(dana.location.mine.isEmpty())
    }

    @Test
    fun inTheBackFarAwayMyPlaceIsReadCoarsely() = two { _, hen, dana ->
        val fine = PlaceNeed(LocationRules.NEAR_EVERY_MS, back = true)
        val coarse = PlaceNeed(LocationRules.FAR_EVERY_MS, back = true, coarse = true)
        dana.messaging.keepConnected(true)
        hen.at(spot(5_000.0))
        hen.send("dana", 60)
        advanceTimeBy(3_000)
        assertEquals(PlaceNeed(LocationRules.MOVING_MS), dana.location.need, "on screen")
        dana.controller.stop()
        suspend fun henAt(metres: Double, seconds: Int = 5) = repeat(seconds) {
            hen.at(spot(metres))
            advanceTimeBy(1_000)
        }
        fun said() = hen.location.mine.getValue("dana").near["dana"]?.near
        henAt(4_900.0)
        assertEquals(fine, dana.location.need, "where she is isn't known")
        dana.at(spot(0.0))
        advanceTimeBy(100)
        assertEquals(coarse, dana.location.need)
        // Hen comes nearer: their place alone switches it, though hers is a minute old.
        henAt(1_100.0, 50)
        assertEquals(coarse, dana.location.need)
        henAt(900.0)
        assertEquals(fine, dana.location.need)
        henAt(1_100.0)
        assertEquals(fine, dana.location.need, "back over the line by a little")
        henAt(1_500.0)
        assertEquals(coarse, dana.location.need)
        // A coarse place that can be near: a fine one is read, and nothing is said meanwhile.
        dana.at(spot(200.0, accuracy = 500f))
        advanceTimeBy(100)
        assertEquals(fine, dana.location.need)
        assertNull(said())
        dana.at(spot(1_430.0))
        henAt(1_500.0)
        assertEquals(Near.CLOSE, said())
        // Close was said: vague places from far off say nothing and stay fine; a good one says they left, and then it is coarse.
        dana.at(spot(5_000.0, accuracy = 300f))
        henAt(1_500.0)
        assertEquals(fine to Near.CLOSE, dana.location.need to said())
        dana.at(spot(5_000.0))
        henAt(1_510.0)
        henAt(1_530.0)
        assertEquals(coarse to Near.FAR, dana.location.need to said())
        // Her place gets old: not gone by.
        henAt(1_540.0, 125)
        assertEquals(fine, dana.location.need)
        dana.controller.start()
        advanceTimeBy(1_000)
        henAt(1_560.0)
        assertEquals(PlaceNeed(LocationRules.MOVING_MS), dana.location.need)
        dana.messaging.keepConnected(false)
    }

    @Test
    fun untilTogetherAReportThatGoesStaleCountsForNothing() = two { _, hen, dana ->
        hen.at(spot(0.0))
        dana.at(spot(10.0))
        keepUntil(hen, "dana", ShareEnd.TOGETHER)
        stand(hen, dana, 5, 10.0)
        assertTrue(hen.location.mine.getValue("dana").stopsAt > 0)
        // Her phone is off: its last word holds for less than the two minutes.
        dana.stop()
        repeat(300) {
            hen.at(spot(0.0))
            advanceTimeBy(1_000)
        }
        assertEquals(0L, hen.location.mine.getValue("dana").sameSince)
    }

    @Test
    fun keepGoingHoldsUntilTheirPhoneSaysTheyLeft() = two { _, hen, dana ->
        hen.at(spot(0.0))
        dana.at(spot(10.0))
        keepUntil(hen, "dana", ShareEnd.TOGETHER)
        stand(hen, dana, 60, 10.0)
        hen.controller.keepLocationGoing("dana")
        stand(hen, dana, 180, 10.0)
        stand(hen, dana, 40, 70.0)
        stand(hen, dana, 5, 10.0)
        assertTrue(hen.location.mine.getValue("dana").keepGoing, "still close")
        stand(hen, dana, 5, 300.0)
        assertFalse(hen.location.mine.getValue("dana").keepGoing)
        stand(hen, dana, 130, 10.0)
        assertTrue(hen.location.mine.isEmpty())
    }

    @Test
    fun keepGoingUntilTogetherCountsAgainOnceWeParted() = two { _, hen, dana ->
        hen.at(spot(0.0))
        dana.at(spot(10.0))
        dana.messaging.setTalkSettings(dana.messaging.talkSettings().copy(locationStopsMet = false))
        dana.send("hen", 60)
        keepUntil(hen, "dana", ShareEnd.TOGETHER)
        stand(hen, dana, 60, 10.0)
        hen.controller.keepLocationGoing("dana")
        stand(hen, dana, 180, 10.0)
        assertTrue(hen.location.mine.getValue("dana").keepGoing)
        // A little apart isn't away.
        stand(hen, dana, 5, 70.0)
        stand(hen, dana, 5, 10.0)
        assertTrue(hen.location.mine.getValue("dana").keepGoing)
        stand(hen, dana, 10, 300.0)
        assertFalse(hen.location.mine.getValue("dana").keepGoing)
        stand(hen, dana, 130, 10.0)
        assertTrue(hen.location.mine.isEmpty())
    }

    @Test
    fun aRunningShareGoesOnUntilWeAreTogetherInsteadAndLivesThroughARestart() = two { server, hen, dana ->
        hen.at(spot(0.0))
        hen.send("dana", 15)
        advanceTimeBy(3_000)
        hen.controller.runLocationUntil("dana", ShareEnd.HOME)
        advanceTimeBy(1_000)
        assertEquals(ShareEnd.TIME, hen.location.mine.getValue("dana").ends, "no home is known")
        hen.controller.runLocationUntil("dana", ShareEnd.TOGETHER)
        advanceTimeBy(2_000)
        assertEquals(ShareEnd.TOGETHER, dana.chat("hen").single().location?.ends)
        hen.stop()
        advanceTimeBy(20 * 60_000L)
        val again = PlacePhone(server, "hen", this, 9, store = hen.store, engine = hen.engine)
        again.controller.start()
        advanceTimeBy(3_000)
        assertEquals(ShareEnd.TOGETHER, again.location.mine.getValue("dana").ends)
        again.stop()
        // A day later it is over by itself, on her phone too, with hen's off.
        advanceTimeBy(LocationRules.LONGEST_MS)
        val over = assertNotNull(dana.chat("hen").single().location)
        assertTrue(dana.location.shares.isEmpty())
        assertEquals(StopWhy.NONE to over.until, over.why to over.endedAt)
    }

    @Test
    fun inAGroupUntilTogetherIsEveryoneWhoShares() = runTest {
        val server = FakeServer().also { it.clock = { BEGAN + testScheduler.currentTime } }
        val hen = PlacePhone(server, "hen", this, 1)
        val dana = PlacePhone(server, "dana", this, 2)
        val noa = PlacePhone(server, "noa", this, 3)
        val all = listOf(hen, dana, noa)
        all.forEach { it.controller.start() }
        advanceTimeBy(5_000)
        pair(hen, dana)
        pair(hen, noa)
        val id = hen.messaging.groups.create("Trip", null).id
        val chat = Group.chatOf(id)
        advanceTimeBy(1_000)
        assertEquals(emptyList(), LocationRules.ends(hen.messaging.state.value, chat), "a group of only me")
        hen.messaging.groups.invite(id, listOf("dana", "noa"))
        advanceTimeBy(5_000)
        assertEquals(listOf(ShareEnd.TOGETHER), LocationRules.ends(hen.messaging.state.value, chat))
        fun stand(seconds: Int, danaAt: Double, noaAt: Double) = repeat(seconds) {
            hen.at(spot(0.0))
            dana.at(spot(danaAt))
            noa.at(spot(noaAt))
            advanceTimeBy(1_000)
        }
        stand(1, 20.0, 900.0)
        keepUntil(hen, chat, ShareEnd.TOGETHER)
        keepUntil(dana, chat, ShareEnd.TOGETHER)
        noa.send(chat, 60)
        stand(150, 20.0, 900.0)
        assertEquals(listOf(1, 1, 1), all.map { it.location.mine.size }, "Noa shares and isn't here yet")
        stand(130, 20.0, 30.0)
        assertEquals(listOf(0, 0, 0), all.map { it.location.mine.size })
        // Only hen shares: whose phone says nothing (Noa, far) doesn't hold it up; one that says "close" does.
        stand(1, 20.0, 900.0)
        keepUntil(hen, chat, ShareEnd.TOGETHER)
        stand(60, 20.0, 900.0)
        assertTrue(hen.location.mine.getValue(chat).stopsAt > 0, "Dana's word is enough")
        stand(150, 20.0, 70.0)
        assertEquals(0L, hen.location.mine.getValue(chat).sameSince, "Noa is only close")
        stand(130, 20.0, 30.0)
        assertTrue(hen.location.mine.isEmpty())
        // Dana shares, Noa's phone reports and goes quiet: from the start again, and then without her.
        stand(1, 20.0, 30.0)
        dana.messaging.setTalkSettings(dana.messaging.talkSettings().copy(locationStopsMet = false))
        dana.send(chat, 60)
        keepUntil(hen, chat, ShareEnd.TOGETHER)
        // Hen's Keep going holds the count off until Noa was away and back.
        stand(5, 20.0, 30.0)
        hen.controller.keepLocationGoing(chat)
        stand(5, 20.0, 300.0)
        stand(5, 20.0, 30.0)
        val since = hen.location.mine.getValue(chat).sameSince
        assertTrue(since > 0)
        noa.stop()
        stand(108, 20.0, 30.0)
        val again = hen.location.mine.getValue(chat).sameSince
        assertTrue(again > since + 60_000, "Noa went quiet")
        stand(100, 20.0, 30.0)
        assertEquals(again, hen.location.mine.getValue(chat).sameSince)
        stand(25, 20.0, 30.0)
        assertTrue(hen.location.mine.isEmpty())
        all.forEach { it.stop() }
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

    @Test
    fun everyFixIsKeptAndTheirPhoneGetsWhatItLacks() = two { server, hen, dana ->
        val full = spot(0.0).copy(altitude = 35.5f, altitudeAccuracy = 3f, speed = 1.5f, speedAccuracy = 0.5f, heading = 90f, headingAccuracy = 10f)
        hen.at(full)
        hen.send("dana", 60)
        advanceTimeBy(2_000)
        val id = hen.chat("dana").single().id
        // Standing: hardly any of these is worth sending live, and all are kept.
        repeat(50) {
            hen.at(spot(1.0 + it % 2))
            advanceTimeBy(1_000)
        }
        assertEquals(51, hen.store.paths.path(id).size)
        assertTrue(dana.store.paths.path(id).size < 10)
        assertEquals(35.5f, hen.store.paths.path(id).first().altitude)
        // Hen goes on for 200 m; her phone loses what came of it, as one that was never sent it whole.
        repeat(20) {
            hen.at(spot(10.0 * it))
            advanceTimeBy(5_000)
        }
        hen.controller.stopLocation("dana")
        advanceTimeBy(30_000)
        dana.store.paths.remove(id)
        dana.stop()
        val again = PlacePhone(server, "dana", this, 7, store = dana.store, engine = dana.engine)
        again.controller.start()
        advanceTimeBy(3_000)
        assertTrue(assertNotNull(again.chat("hen").single().location).endedAt > 0)
        val asked = { server.accepted.mapNotNull { server.contentOf(it) }.count { it.pathAsk != null } }
        assertEquals(0, asked(), "asked for only when it is looked at")
        again.controller.showLocationPaths(setOf(id))
        advanceTimeBy(2_000)
        val whole = hen.store.paths.path(id)
        assertEquals(71, whole.size)
        assertEquals(whole.map { it.at }, again.location.paths.getValue(id).map { it.at })
        val first = again.location.paths.getValue(id).first()
        assertEquals(listOf(35.5f, 3f, 1.5f, 0.5f, 90f, 10f), listOf(first.altitude, first.altitudeAccuracy, first.speed, first.speedAccuracy, first.heading, first.headingAccuracy))
        assertTrue(server.accepted.none { server.contentOf(it)?.path != null && it.pushKind != PushKind.NONE })
        // Whole: not asked for again.
        again.controller.showLocationPaths(emptySet())
        advanceTimeBy(60_000)
        again.controller.showLocationPaths(setOf(id))
        advanceTimeBy(2_000)
        assertEquals(1, asked())
        assertEquals(71, again.location.paths.getValue(id).size)
        again.stop()
    }

    @Test
    fun aLongPathComesInPiecesAlsoFromAPhoneThatWasOff() = two { server, hen, dana ->
        hen.at(spot(0.0))
        hen.send("dana", 60)
        advanceTimeBy(2_000)
        val id = hen.chat("dana").single().id
        hen.store.paths.merge(id, (1..2_500).map { spot(it.toDouble()).copy(at = hen.now() + it * 1_000L) })
        dana.controller.showLocationPaths(setOf(id))
        hen.controller.stopLocation("dana")
        hen.stop()
        advanceTimeBy(5_000)
        assertTrue(dana.store.paths.path(id).size < 5)
        val again = PlacePhone(server, "hen", this, 8, store = hen.store, engine = hen.engine)
        again.controller.start()
        advanceTimeBy(5_000)
        assertEquals(3, server.accepted.mapNotNull { server.contentOf(it) }.count { it.path != null })
        assertEquals(again.store.paths.path(id).map { it.at }, dana.location.paths.getValue(id).map { it.at })
        again.stop()
    }

    @Test
    fun aPathGoesWithItsMessageAndComesBackWithUndo() = two { _, hen, dana ->
        hen.at(spot(0.0))
        hen.send("dana", 60)
        advanceTimeBy(2_000)
        val id = hen.chat("dana").single().id
        repeat(10) {
            hen.at(spot(20.0 * it))
            advanceTimeBy(1_000)
        }
        hen.controller.stopLocation("dana")
        advanceTimeBy(1_000)
        val size = hen.store.paths.path(id).size
        hen.messaging.deleteMessage(id)
        advanceTimeBy(1_000)
        assertTrue(dana.store.paths.path(id).isEmpty(), "gone on theirs at once")
        assertEquals(size, hen.store.paths.path(id).size, "Undo may still come")
        hen.messaging.undoDelete(listOf(id))
        advanceTimeBy(1_000)
        // (Just over, it is waited for a little before it is asked for.)
        dana.controller.showLocationPaths(setOf(id))
        advanceTimeBy(25_000)
        assertEquals(size, dana.location.paths.getValue(id).size)
        // For me only: mine goes, hers stays.
        hen.messaging.deleteForMe(listOf(id))
        advanceTimeBy(10_000)
        assertTrue(hen.store.paths.ids().isEmpty())
        assertEquals(size, dana.store.paths.path(id).size)
    }

    @Test
    fun anEndedBubbleIsDrawnAnewWhenTheWholePathComesUnasked() = two { server, hen, dana ->
        hen.at(spot(0.0))
        hen.send("dana", 60)
        advanceTimeBy(2_000)
        val id = hen.chat("dana").single().id
        // A place each second, and only one in five goes out as it is read.
        repeat(100) {
            hen.at(spot(2.0 * it))
            advanceTimeBy(1_000)
        }
        assertTrue(dana.store.paths.path(id).size < 30)
        dana.stop()
        hen.controller.stopLocation("dana")
        advanceTimeBy(5_000)
        val again = PlacePhone(server, "dana", this, 7, store = dana.store, engine = dana.engine)
        val message = dana.store.message(id)!!.let { it.copy(location = it.location!!.copy(endedAt = hen.now())) }
        val span = assertNotNull(PathSpan.of(listOf(message), message, hen.now()))
        fun ask() = BubbleAsk(span, "hen", message.location!!.place, BubbleBox(900f, 480f, 40f, 78f, 120f, 12f, 120.0), again.location.pathsCame[id] ?: 0)
        val made = ArrayList<BubblePaths>()
        val first = ask()
        again.controller.makeBubblePaths(first) { made += it }
        advanceTimeBy(100)
        assertEquals(listOf("hen"), made.single().paths.map { it.user })
        assertEquals(made.single(), again.controller.keptBubblePaths(first))
        // Its phone was off as the share ended: the path waited for it at the server.
        again.controller.start()
        advanceTimeBy(1_000)
        again.controller.lookAtLocationPaths(span.ids)
        advanceTimeBy(60_000)
        assertEquals(hen.store.paths.path(id).map { it.at }, again.store.paths.path(id).map { it.at })
        assertEquals(1, again.location.pathsCame[id])
        assertNull(again.controller.keptBubblePaths(ask()), "it is made again")
        assertTrue(again.location.paths.isEmpty(), "a bubble leaves the paths' map alone")
        assertEquals(0, server.count { it.pathAsk != null })
        assertTrue(server.accepted.none { server.contentOf(it)?.path != null && it.pushKind != PushKind.NONE })
        again.stop()
    }

    private fun FakeServer.count(of: (com.chencohen.ptt.messaging.Content) -> Boolean) = accepted.mapNotNull(::contentOf).count(of)

    private suspend fun TestScope.walk(phone: PlacePhone, seconds: Int, from: Double = 0.0, step: Double = 2.0) = repeat(seconds) {
        phone.at(spot(from + step * it))
        advanceTimeBy(1_000)
    }

    @Test
    fun openingTheMapBringsEverySecondSoFarAndOpeningItAgainOnlyWhatIsNew() = two { server, hen, dana ->
        hen.at(spot(0.0))
        hen.send("dana", 60)
        advanceTimeBy(2_000)
        val id = hen.chat("dana").single().id
        val before = server.count { it.place != null }
        walk(hen, 300)
        assertEquals(301, hen.store.paths.path(id).size, "each second, with nobody looking")
        assertTrue(server.count { it.place != null } - before in 45..62, "and sent as before: ${server.count { it.place != null } - before}")
        assertEquals(0, server.count { it.path != null })
        dana.controller.locationMap("hen")
        walk(hen, 10, 600.0)
        assertEquals(hen.store.paths.path(id).map { it.at }.dropLast(2), dana.store.paths.path(id).map { it.at }.filter { it <= hen.store.paths.path(id).dropLast(2).last().at })
        val contents = server.accepted.mapNotNull(server::contentOf)
        val opened = contents.indexOfFirst { it.mapOpen != null }
        assertTrue(contents.drop(opened).indexOfFirst { it.place != null } < contents.drop(opened).indexOfFirst { it.path != null }, "where he is comes first")
        // The way on her map is the whole one, 10 m apart.
        val way = dana.location.ways.getValue(id).points
        assertTrue(way.size in 50..62, "${way.size}")
        assertEquals(way, LocationMapView.of("hen", listOf("hen"), null, null, dana.location, dana.now(), Closing()).markers.single { it.user == "hen" }.trail)
        assertEquals(1, server.count { it.pathAsk != null }, "once while it is open")
        dana.controller.locationMap(null)
        advanceTimeBy(100)
        assertTrue(dana.location.ways.isEmpty())
        walk(hen, 5, 620.0)
        // Opened again at once: asked as soon as it may be, for what is new alone.
        dana.controller.locationMap("hen")
        walk(hen, 40, 630.0)
        assertEquals(2, server.count { it.pathAsk != null })
        val second = server.accepted.mapNotNull(server::contentOf).mapNotNull { it.path }.last()
        assertTrue(second.places.at.size < 60, "${second.places.at.size}")
        val whole = hen.store.paths.path(id).map { it.at }
        assertTrue(dana.store.paths.path(id).map { it.at }.containsAll(whole.take(320)))
        // The end brings only what she wasn't sent.
        dana.controller.locationMap(null)
        walk(hen, 30, 700.0)
        hen.controller.stopLocation("dana")
        advanceTimeBy(3_000)
        val last = server.accepted.mapNotNull(server::contentOf).mapNotNull { it.path }.last()
        assertEquals(second.upTo, last.after)
        assertEquals(hen.store.paths.path(id).map { it.at }, dana.store.paths.path(id).map { it.at })
    }

    @Test
    fun aFaceGlidesOnBetweenPlacesAndTheNumbersStayReal() = two { server, hen, dana ->
        dana.at(spot(-100.0))
        hen.at(spot(0.0, speed = 2f, heading = 0f))
        hen.send("dana", 60)
        repeat(2) {
            advanceTimeBy(1_000)
            hen.at(spot((it + 1) * 2.0, speed = 2f, heading = 0f))
        }
        val before = server.count { it.place != null }
        repeat(5) {
            advanceTimeBy(1_000)
            hen.at(spot((it + 3) * 2.0, speed = 2f, heading = 0f))
        }
        runCurrent()
        assertEquals(before, server.count { it.place != null }, "nothing to tell: she sees it already")
        val share = dana.location.others("hen", dana.now()).single()
        val seen = Glide.of(share, dana.now())
        assertTrue(Geo.metres(hen.location.here!!, seen) < 3.0, "${Geo.metres(hen.location.here!!, seen)}")
        val map = LocationMapView.of("hen", listOf("hen"), null, null, dana.location, dana.now(), Closing())
        assertEquals(seen, map.markers.single { it.user == "hen" }.place)
        assertEquals(share.place, map.target)
        assertEquals(HowFar.of(Geo.metres(dana.location.here!!, share.place)), map.people.first { it.user == "hen" }.away)
        assertEquals(share.place, map.people.first { it.user == "hen" }.place)
        val banner = LocationBanner.of("hen", dana.location, dana.now(), canWrite = true)!!
        assertEquals(HowFar.of(Geo.metres(dana.location.here!!, share.place)), banner.nearest?.away)
        val bubble = LocationBubble.of(dana.chat("hen").single(), dana.location, dana.now())!!
        assertEquals(seen, bubble.place)
        assertEquals(HowFar.of(Geo.metres(dana.location.here!!, share.place)), assertIs<BubbleLine.Away>(bubble.line).away)
        // He stops: she is told at once, and his face stands.
        hen.at(spot(14.0, speed = 0f))
        advanceTimeBy(1_100)
        assertEquals(before + 1, server.count { it.place != null })
        val stood = dana.location.others("hen", dana.now()).single()
        near(0.5, spot(14.0), Glide.of(stood, dana.now() + 5_000))
        hen.controller.stopLocation("dana")
        advanceTimeBy(1_000)
        near(0.5, spot(14.0), LocationBubble.of(dana.chat("hen").single(), dana.location, dana.now())!!.place)
    }

    @Test
    fun theNewestPieceOfALongPathComesFirst() = two { server, hen, dana ->
        hen.at(spot(0.0))
        hen.send("dana", 60)
        advanceTimeBy(2_000)
        val id = hen.chat("dana").single().id
        hen.store.paths.merge(id, (1..2_500).map { spot(it * 2.0).copy(at = hen.now() - 760_000L + it * 300L) })
        dana.controller.locationMap("hen")
        advanceTimeBy(5_000)
        val pieces = server.accepted.mapNotNull(server::contentOf).mapNotNull { it.path }
        assertEquals(3, pieces.size)
        assertTrue(pieces.zipWithNext().all { (a, b) -> a.after == b.upTo && a.places.toPlaces().first().at > b.places.toPlaces().last().at })
        assertEquals(0L, pieces.last().after)
        assertEquals(hen.store.paths.path(id).map { it.at }, dana.store.paths.path(id).map { it.at })
        assertEquals(pieces.first().upTo, dana.store.paths.wholeTo(id))
        assertEquals(pieces.first().upTo, hen.store.paths.givenTo(id), "one to one, the whole chat has it")
    }

    /** Hen shares live and stands: how his phone's place is needed after [seconds] of a place each second. */
    private suspend fun TestScope.stand(hen: PlacePhone, seconds: Int, metres: Double = 0.0) = repeat(seconds) {
        hen.at(spot(metres, accuracy = 5f, speed = 0f))
        advanceTimeBy(1_000)
    }

    @Test
    fun standingStillMyPlaceIsReadAndSavedOnceAMinuteUntilIMove() = two { server, hen, dana ->
        val rest = PlaceNeed(60_000, rest = true)
        hen.at(spot(0.0, accuracy = 5f, speed = 0f))
        hen.send("dana", 60)
        advanceTimeBy(1_000)
        val id = hen.chat("dana").single().id
        stand(hen, 40)
        assertEquals(PlaceNeed(1_000), hen.location.need, "a phone that couldn't tell when it moves never rests")
        hen.messaging.location.wakes(true)
        assertEquals(rest, hen.location.need)
        // Five minutes: a vague place each, and one that another app read between.
        val saved = hen.store.paths.path(id).size
        val told = server.count { it.place != null }
        repeat(5) {
            advanceTimeBy(20_000)
            hen.at(spot(15.0, accuracy = 40f))
            advanceTimeBy(40_000)
            hen.at(spot(20.0, accuracy = 40f))
        }
        advanceTimeBy(100)
        assertEquals(rest, hen.location.need)
        assertEquals(5, hen.store.paths.path(id).size - saved)
        near(0.1, spot(0.0), hen.location.here)
        assertEquals(5f, hen.location.here?.accuracy, "the one I came to rest with")
        assertTrue(server.count { it.place != null } - told in 4..6, "a sign of life each minute")
        assertTrue(dana.now() - dana.location.shares.getValue(id).heardAt < LocationRules.FRESH_MS)
        // She opens the map: each second again, also standing; closed, he rests again after half a minute of it.
        dana.controller.locationMap("hen")
        advanceTimeBy(500)
        assertEquals(PlaceNeed(1_000), hen.location.need)
        stand(hen, 10)
        dana.controller.locationMap(null)
        stand(hen, 25)
        assertEquals(rest, hen.location.need)
        // The sensor says he moves: at once each second, and until then he stood there.
        advanceTimeBy(50_000)
        hen.messaging.location.moves()
        assertEquals(PlaceNeed(1_000), hen.location.need)
        val moved = hen.now()
        assertEquals(moved, hen.store.paths.path(id).last().at)
        advanceTimeBy(8_000)
        repeat(20) {
            hen.at(spot(10.0 + it * 1.4, speed = 1.4f, heading = 0f))
            advanceTimeBy(1_000)
        }
        assertEquals(PlaceNeed(1_000), hen.location.need)
        assertTrue(SharePath("", hen.store.paths.path(id)).parts.none { it.gap }, "he was there all along")
        // At rest again, and a place elsewhere wakes it with no word of the sensor.
        stand(hen, 32, 40.0)
        assertEquals(rest, hen.location.need)
        advanceTimeBy(30_000)
        hen.at(spot(140.0, accuracy = 20f))
        runCurrent()
        assertEquals(PlaceNeed(1_000), hen.location.need)
        stand(hen, 32, 140.0)
        assertEquals(rest, hen.location.need)
        advanceTimeBy(30_000)
        hen.controller.stopLocation("dana")
        runCurrent()
        assertEquals(PlaceNeed(), hen.location.need)
        assertEquals(hen.now(), hen.store.paths.path(id).last().at, "until its end")
    }

    @Test
    fun noRestWhileAShareCountsDownInTheSamePlace() = two { _, hen, dana ->
        hen.messaging.location.wakes(true)
        hen.at(spot(0.0, speed = 0f))
        dana.at(spot(10.0, speed = 0f))
        hen.send("dana", 60)
        dana.send("hen", 60)
        repeat(60) {
            hen.at(spot(0.0, speed = 0f))
            dana.at(spot(10.0, speed = 0f))
            advanceTimeBy(1_000)
        }
        assertEquals(PlaceNeed(1_000), hen.location.need)
        hen.controller.keepLocationGoing("dana")
        runCurrent()
        assertTrue(hen.location.need.rest)
    }

    @Test
    fun aPathOwedGoesOnceThereIsAConnectionAlsoAfterARestart() = two { server, hen, dana ->
        hen.at(spot(0.0))
        hen.send("dana", 15)
        advanceTimeBy(2_000)
        val id = hen.chat("dana").single().id
        walk(hen, 62)
        // The app is killed, and opened after the time is up: at most the last five seconds are lost.
        hen.stop()
        val store = MessagingStore(hen.store.let { it.store })
        advanceTimeBy(16 * 60_000L)
        assertTrue(dana.store.paths.path(id).size < 20)
        val again = PlacePhone(server, "hen", this, 9, store = store, engine = hen.engine)
        assertTrue(again.store.paths.path(id).size in 58..63, "${again.store.paths.path(id).size}")
        again.controller.start()
        advanceTimeBy(5_000)
        assertTrue(assertNotNull(again.chat("dana").single().location).endedAt > 0)
        assertEquals(again.store.paths.path(id).map { it.at }.toSet() - dana.store.paths.path(id).map { it.at }.toSet(), emptySet())
        assertEquals(emptySet(), again.store.paths.owed())
        assertEquals(0, server.count { it.pathAsk != null })
        val sent = server.count { it.path != null }
        // Told once: another start sends nothing.
        again.controller.stop()
        advanceTimeBy(1_000)
        again.controller.start()
        advanceTimeBy(5_000)
        assertEquals(sent, server.count { it.path != null })
        again.stop()
    }

    @Test
    fun aPathNobodySendsIsAskedForAfterAWhile() = two { server, hen, dana ->
        hen.at(spot(0.0))
        hen.send("dana", 15)
        advanceTimeBy(2_000)
        val id = hen.chat("dana").single().id
        walk(hen, 20)
        hen.stop()
        advanceTimeBy(15 * 60_000L - 21_000)
        assertTrue(assertNotNull(dana.chat("hen").single().location).endedAt > 0)
        dana.controller.lookAtLocationPaths(setOf(id))
        advanceTimeBy(10_000)
        assertEquals(0, server.count { it.pathAsk != null })
        advanceTimeBy(15_000)
        assertEquals(1, server.count { it.pathAsk != null })
    }

    @Test
    fun deletedForMeWhileLiveTheOthersStillGetItsPath() = two { _, hen, dana ->
        hen.at(spot(0.0))
        hen.send("dana", 60)
        advanceTimeBy(2_000)
        val id = hen.chat("dana").single().id
        walk(hen, 30)
        hen.messaging.deleteForMe(listOf(id))
        advanceTimeBy(20_000)
        assertTrue(hen.store.paths.ids().isEmpty())
        assertEquals(31, dana.store.paths.path(id).size)
    }

    @Test
    fun aGroupsPathsAreEveryonesAndOnlyMembersGetThem() = runTest {
        val server = FakeServer().also { it.clock = { BEGAN + testScheduler.currentTime } }
        val hen = PlacePhone(server, "hen", this, 1)
        val dana = PlacePhone(server, "dana", this, 2)
        val noa = PlacePhone(server, "noa", this, 3)
        val gal = PlacePhone(server, "gal", this, 4)
        val all = listOf(hen, dana, noa, gal)
        all.forEach { it.controller.start() }
        advanceTimeBy(5_000)
        pair(hen, dana)
        pair(hen, noa)
        pair(dana, gal)
        val group = hen.messaging.groups.create("Trip", null).id
        hen.messaging.groups.invite(group, listOf("dana", "noa"))
        advanceTimeBy(5_000)
        val chat = Group.chatOf(group)
        // Dana goes live with Keep sharing, noa with Share too; both walk, each phone hears of both.
        dana.at(spot(0.0))
        dana.send(chat)
        advanceTimeBy(1_000)
        dana.controller.keepLocation(dana.chat(chat).single().id, 15)
        noa.at(spot(2_000.0))
        noa.send(chat, 60)
        advanceTimeBy(2_000)
        repeat(30) {
            dana.at(spot(10.0 * it))
            noa.at(spot(2_000.0 - 10.0 * it))
            advanceTimeBy(5_000)
        }
        val state = hen.location
        assertEquals(setOf("dana", "noa"), LocationBanner.of(chat, state, hen.now(), true)!!.sharers.toSet())
        val map = LocationMapView.of(chat, listOf("dana", "noa"), null, "noa", state, hen.now(), Closing())
        assertEquals(setOf("dana", "noa"), map.markers.map { it.user }.toSet())
        assertEquals("noa", map.chosen)
        near(15.0, spot(290.0), map.markers.single { it.user == "dana" }.place)
        // Noa's map open: both go each second, noa isn't a contact of dana's.
        noa.controller.locationMap(chat)
        advanceTimeBy(1_000)
        assertEquals(1_000L, dana.location.need.everyMs)
        noa.controller.locationMap(null)
        dana.controller.stopLocation(chat)
        advanceTimeBy(2_000)
        assertEquals(listOf("noa"), LocationBanner.of(chat, hen.location, hen.now(), true)!!.sharers)
        noa.controller.stopLocation(chat)
        advanceTimeBy(2_000)
        assertNull(LocationBanner.of(chat, hen.location, hen.now(), true))

        // Dana's ended share on hen's phone (a contact of both) and on noa's (none of dana's): both paths, whole.
        for (phone in listOf(hen, noa)) {
            val messages = phone.chat(chat)
            val danas = messages.first { (it.author ?: "") == "dana" }
            val span = assertNotNull(PathSpan.of(messages, danas, phone.now()))
            assertEquals(if (phone === noa) listOf("dana", "") else listOf("dana", "noa"), span.shares.map { it.user })
            // Nobody asked but noa's open map: it came as each share ended, also to noa, whom dana can write to only in the group.
            assertEquals(1, server.count { it.pathAsk != null })
            phone.controller.showLocationPaths(span.ids)
            advanceTimeBy(3_000)
            assertEquals(dana.store.paths.path(danas.id).map { it.at }, phone.location.paths.getValue(danas.id).map { it.at })
            val paths = SharePath.of(span, phone.location.paths)
            assertEquals(2, paths.size)
            assertTrue(paths.first().metres in 270.0..300.0, "${paths.first().metres}")
        }
        // Dana doesn't tell her contact gal, who isn't in the group, whatever gal asks.
        val id = dana.chat(chat).first { it.outgoing }.id
        val before = server.accepted.count { server.contentOf(it)?.path != null }
        dana.messaging.location.takePathAsk("gal", mine = false, PathAskContent(id))
        advanceTimeBy(2_000)
        assertEquals(before, server.accepted.count { server.contentOf(it)?.path != null })
        // Nor does anyone add to a path that isn't theirs.
        val kept = hen.store.paths.path(id).size
        hen.messaging.location.takePath("noa", mine = false, PathContent(id, places = PlacesContent.of(listOf(spot(9.0).copy(at = 5)))))
        assertEquals(kept, hen.store.paths.path(id).size)
        all.forEach { it.stop() }
    }
}
