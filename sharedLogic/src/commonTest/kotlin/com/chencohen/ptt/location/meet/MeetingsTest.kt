package com.chencohen.ptt.location.meet

import com.chencohen.ptt.location.BEGAN
import com.chencohen.ptt.location.LocationNote
import com.chencohen.ptt.location.LocationRules
import com.chencohen.ptt.location.MeetLine
import com.chencohen.ptt.location.PlacePhone
import com.chencohen.ptt.location.StopWhy
import com.chencohen.ptt.location.TrailPoint
import com.chencohen.ptt.location.spot
import com.chencohen.ptt.messaging.FakeServer
import com.chencohen.ptt.messaging.Group
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Whole meetings between phones (location/meet/Meetings). */
class MeetingsTest {
    private fun near(metres: Double, a: TrailPoint, b: TrailPoint?) = assertTrue(Lines.metres(a, assertNotNull(b)) <= metres, "$b is ${Lines.metres(a, b)} m from $a")

    private suspend fun TestScope.pair(a: PlacePhone, b: PlacePhone) {
        val (code, _) = a.messaging.newPairCode()
        b.messaging.pairWith(code, verified = true)
        advanceTimeBy(5_000)
        assertTrue(a.messaging.accept(b.user))
        advanceTimeBy(5_000)
    }

    private fun two(planner: () -> RoutePlanner = { StraightPlanner }, body: suspend TestScope.(FakeServer, PlacePhone, PlacePhone) -> Unit) = runTest {
        val server = FakeServer().also { it.clock = { BEGAN + testScheduler.currentTime } }
        val hen = PlacePhone(server, "hen", this, 1, planner = planner())
        val dana = PlacePhone(server, "dana", this, 2, planner = planner())
        hen.controller.start()
        dana.controller.start()
        advanceTimeBy(5_000)
        pair(hen, dana)
        hen.at(spot(0.0))
        dana.at(spot(2_000.0))
        body(server, hen, dana)
        hen.stop()
        dana.stop()
    }

    /** Both share live, and stand where they are for [seconds]. */
    private fun TestScope.stand(seconds: Int, vararg at: Pair<PlacePhone, Double>) = repeat(seconds) {
        at.forEach { (phone, north) -> phone.at(spot(north)) }
        advanceTimeBy(1_000)
    }

    private fun PlacePhone.meeting(chat: String) = location.meets[chat]
    private fun PlacePhone.view(chat: String) = MeetView.of(chat, location, now())
    private fun PlacePhone.lines(chat: String) = chat(chat).flatMap(LocationNote::of).mapNotNull { it.meet?.kind }

    @Test
    fun onePointForBothAndEachOnesWay() = two { server, hen, dana ->
        hen.controller.meet("dana")
        advanceTimeBy(1_000)
        assertNull(hen.meeting("dana"), "neither shares")
        hen.send("dana", 60)
        advanceTimeBy(1_000)
        hen.controller.meet("dana")
        advanceTimeBy(1_000)
        assertNull(hen.meeting("dana"), "only I do")
        dana.send("hen", 60)
        advanceTimeBy(2_000)
        val pushes = server.pushKinds.size
        hen.controller.meet("dana")
        stand(5, hen to 0.0, dana to 2_000.0)
        val mine = assertNotNull(hen.meeting("dana"))
        val hers = assertNotNull(dana.meeting("hen"))
        assertTrue(mine.leading && !hers.leading)
        assertEquals("hen", hers.planner)
        near(5.0, p(1_000.0), mine.point?.at)
        near(0.1, mine.point!!.at, hers.point?.at)
        // Each phone draws both ways, planned by their own.
        for (view in listOf(hen.view("dana")!!, dana.view("hen")!!)) {
            assertEquals(2, view.lines.size)
            assertEquals(MeetHead.In(com.chencohen.ptt.location.TimeLeft(0, 13)), view.head)
            assertTrue(view.noRoads)
        }
        assertEquals(listOf(MeetLine.Kind.STARTED), hen.lines("dana"))
        assertEquals(listOf(MeetLine.Kind.STARTED), dana.lines("hen"))
        assertTrue(server.pushKinds.drop(pushes).all { it == com.chencohen.ptt.relay.PushKind.NONE }, "nobody's phone rings")
        // She drives: it is told, and the point goes to where I arrive as she does.
        dana.controller.meetBy("hen", MoveBy.DRIVE)
        stand(5, hen to 0.0, dana to 2_000.0)
        assertEquals(MoveBy.DRIVE, hen.view("dana")!!.people.single { it.user == "dana" }.by)
        near(10.0, p(2_000.0 / 9), hen.meeting("dana")!!.point?.at)
        assertNotNull(dana.view("hen")!!.waze)
        assertNull(hen.view("dana")!!.waze)
        // As I go what is left goes down, with nothing planned.
        val line = hen.meeting("dana")!!.ways.getValue("").lineAt
        stand(1, hen to 100.0)
        assertEquals(line, hen.meeting("dana")!!.ways.getValue("").lineAt)
        assertEquals(122.0, hen.meeting("dana")!!.ways.getValue("").metres, 5.0)
        // I share no more: she goes on alone, so it is over, on both.
        dana.controller.stopMeeting("hen")
        advanceTimeBy(1_000)
        assertTrue(dana.meeting("hen")!!.on, "Stop is the planner's alone")
        hen.controller.stopLocation("dana")
        stand(4, dana to 2_000.0)
        assertFalse(dana.meeting("hen")!!.on)
        assertEquals(MeetHead.Over(false), hen.view("dana")!!.head)
        assertEquals(listOf(MeetLine.Kind.STARTED, MeetLine.Kind.ENDED), hen.lines("dana"))
        stand(65, dana to 2_000.0)
        assertTrue(hen.location.meets.isEmpty() && dana.location.meets.isEmpty())
        // The point stays with both paths, on both phones.
        for (phone in listOf(hen, dana)) for (message in phone.chat(if (phone === hen) "dana" else "hen")) {
            val kept = phone.store.paths.meets(message.id).single()
            assertEquals(2, kept.points.size)
            assertTrue(kept.routes.isNotEmpty())
        }
    }

    @Test
    fun byHandForEveryoneAndBackAndTogether() = two { _, hen, dana ->
        hen.send("dana", 60)
        dana.send("hen", 60)
        advanceTimeBy(2_000)
        hen.controller.meet("dana")
        stand(5, hen to 0.0, dana to 2_000.0)
        dana.controller.meetHere("hen", p(1_800.0))
        stand(70, hen to 0.0, dana to 2_000.0)
        for (phone in listOf(hen to "dana", dana to "hen")) near(0.1, p(1_800.0), phone.first.meeting(phone.second)!!.point?.at)
        assertEquals("dana", hen.view("dana")!!.chosenBy)
        assertEquals("", dana.view("hen")!!.chosenBy)
        dana.controller.bestMeetingPoint("hen")
        stand(4, hen to 0.0, dana to 2_000.0)
        near(5.0, p(1_000.0), hen.meeting("dana")!!.point?.at)
        assertNull(dana.view("hen")!!.chosenBy)
        // A little on, the best point is a little elsewhere: this one stays.
        stand(70, hen to 100.0, dana to 2_000.0)
        near(5.0, p(1_000.0), hen.meeting("dana")!!.point?.at)
        // We meet: it is said, and the shares go on until their own two minutes are up.
        stand(28, hen to 1_000.0, dana to 1_010.0)
        assertTrue(hen.meeting("dana")!!.on)
        stand(5, hen to 1_000.0, dana to 1_010.0)
        assertEquals(MeetHead.Over(true), dana.view("hen")!!.head)
        assertEquals(listOf(MeetLine.Kind.STARTED, MeetLine.Kind.TOGETHER), dana.lines("hen"))
        assertTrue("dana" in hen.location.mine)
        stand(95, hen to 1_000.0, dana to 1_010.0)
        assertTrue(hen.location.mine.isEmpty())
        assertEquals(StopWhy.MET, hen.chat("dana").single { it.outgoing }.location?.why)
    }

    /** Dana drives, so the point is where hen stands; she walks after all. */
    private fun backToWalking(planner: () -> RoutePlanner) = two(planner) { _, hen, dana ->
        hen.send("dana", 60)
        dana.send("hen", 60)
        advanceTimeBy(2_000)
        stand(6, hen to 0.0, dana to 1_000.0)
        hen.controller.meet("dana")
        stand(3, hen to 0.0, dana to 1_000.0)
        dana.controller.meetBy("hen", MoveBy.DRIVE)
        stand(6, hen to 0.0, dana to 1_000.0)
        near(120.0, p(0.0), hen.meeting("dana")!!.point?.at)
        dana.controller.meetBy("hen", MoveBy.WALK)
        stand(6, hen to 0.0, dana to 1_000.0)
        near(10.0, p(500.0), hen.meeting("dana")!!.point?.at)
        near(0.1, hen.meeting("dana")!!.point!!.at, dana.meeting("hen")!!.point?.at)
    }

    @Test
    fun aPointWhereSomeoneOnlyStandsIsLeftForAMuchBetterOne() {
        backToWalking { StraightPlanner }
        backToWalking { Blocks() }
    }

    @Test
    fun aPointSomeoneStandsAtMovesWithNobodyChangingAnything() = two { _, hen, dana ->
        // Near each other, the point is a few steps from both; then she goes far off.
        dana.at(spot(100.0))
        hen.send("dana", 60)
        dana.send("hen", 60)
        advanceTimeBy(2_000)
        hen.controller.meet("dana")
        stand(5, hen to 0.0, dana to 100.0)
        near(5.0, p(50.0), hen.meeting("dana")!!.point?.at)
        stand(65, hen to 0.0, dana to 2_000.0)
        near(60.0, p(1_000.0), hen.meeting("dana")!!.point?.at)
    }

    @Test
    fun aPointSomeoneWentFarToStaysWhileTheyArrive() = two { _, hen, dana ->
        hen.send("dana", 60)
        dana.send("hen", 60)
        advanceTimeBy(2_000)
        hen.controller.meet("dana")
        stand(5, hen to 0.0, dana to 2_000.0)
        // Hen walks 900 m to it; dana went the other way, so another point would be much sooner for her.
        for (i in 1..45) stand(1, hen to i * 20.0, dana to 2_000.0)
        stand(70, hen to 900.0, dana to 5_000.0)
        near(5.0, p(1_000.0), hen.meeting("dana")!!.point?.at)
        // She drives: that is another meeting, and looked at afresh.
        dana.controller.meetBy("hen", MoveBy.DRIVE)
        stand(6, hen to 900.0, dana to 5_000.0)
        dana.controller.meetBy("hen", MoveBy.WALK)
        stand(6, hen to 900.0, dana to 5_000.0)
        near(20.0, p(2_950.0), hen.meeting("dana")!!.point?.at)
    }

    @Test
    fun twoTapMeetAtOnceAndAPhoneThatWasOffHearsOfIt() = two { _, hen, dana ->
        hen.send("dana", 60)
        dana.send("hen", 60)
        advanceTimeBy(2_000)
        hen.controller.meet("dana")
        dana.controller.meet("hen")
        stand(25, hen to 0.0, dana to 2_000.0)
        val one = assertNotNull(hen.meeting("dana"))
        assertEquals(one.id, dana.meeting("hen")!!.id, "one of them stays")
        for ((phone, chat) in listOf(hen to "dana", dana to "hen")) assertEquals(listOf(MeetLine.Kind.STARTED), phone.lines(chat))
        assertEquals(1, listOf(one.leading, dana.meeting("hen")!!.leading).count { it })
        near(0.1, one.point!!.at, dana.meeting("hen")!!.point?.at)
        val leader = if (one.leading) hen to "dana" else dana to "hen"
        leader.first.controller.stopMeeting(leader.second)
        stand(2, hen to 0.0, dana to 2_000.0)
        // Dana's app is closed as another begins and ends: its lines are there as she comes back.
        dana.controller.stop()
        advanceTimeBy(1_000)
        val lines = dana.lines("hen").size
        hen.controller.meet("dana")
        stand(5, hen to 0.0)
        hen.controller.stopMeeting("dana")
        stand(3, hen to 0.0)
        dana.controller.start()
        advanceTimeBy(5_000)
        assertEquals(lines + 2, dana.lines("hen").size)
        assertTrue(dana.meeting("hen")?.on != true)
    }

    @Test
    fun overTheRoadsAndANewWayWhenIAmOffMine() {
        val planners = ArrayList<Blocks>()
        two({ Blocks().also { planners += it } }) { _, hen, dana ->
            dana.at(spot(1_000.0, 1_000.0))
            hen.send("dana", 60)
            dana.send("hen", 60)
            advanceTimeBy(2_000)
            hen.controller.meet("dana")
            advanceTimeBy(3_000)
            val view = hen.view("dana")!!
            assertFalse(view.noRoads)
            assertEquals(2, view.lines.size)
            near(5.0, p(1_000.0), view.point)
            // Hers is planned by her phone alone, once.
            assertEquals(1, planners[1].routes)
            assertEquals(0, planners[1].tables)
            // Beside the way: ten seconds, and a new one.
            val was = hen.meeting("dana")!!.ways.getValue("").lineAt
            repeat(8) {
                hen.at(spot(200.0, -60.0))
                advanceTimeBy(1_000)
            }
            assertEquals(was, hen.meeting("dana")!!.ways.getValue("").lineAt)
            repeat(5) {
                hen.at(spot(200.0, -60.0))
                advanceTimeBy(1_000)
            }
            assertTrue(hen.meeting("dana")!!.ways.getValue("").lineAt > was)
            // The roads are gone: the point found by them stays, a new way is a straight line meanwhile.
            planners.forEach { it.down = true }
            val point = hen.meeting("dana")!!.point
            hen.controller.meetBy("dana", MoveBy.DRIVE)
            advanceTimeBy(3_000)
            assertEquals(point, hen.meeting("dana")!!.point)
            assertTrue(hen.view("dana")!!.noRoads)
            planners.forEach { it.down = false }
            stand(65, hen to 0.0)
            assertFalse(hen.meeting("dana")!!.ways.getValue("").roads.not(), "asked again")
        }
    }

    @Test
    fun aGroupsPlannerIsFollowedByTheNextAndSomeoneJoins() = runTest {
        val server = FakeServer().also { it.clock = { BEGAN + testScheduler.currentTime } }
        val hen = PlacePhone(server, "hen", this, 1)
        val dana = PlacePhone(server, "dana", this, 2)
        val noa = PlacePhone(server, "noa", this, 3)
        val all = listOf(hen, dana, noa)
        all.forEach { it.controller.start() }
        advanceTimeBy(5_000)
        pair(hen, dana)
        pair(hen, noa)
        val group = hen.messaging.groups.create("Trip", null).id
        hen.messaging.groups.invite(group, listOf("dana", "noa"))
        advanceTimeBy(5_000)
        val chat = Group.chatOf(group)
        val stand = arrayOf(hen to 0.0, dana to 2_000.0, noa to 6_000.0)
        stand(1, *stand)
        noa.send(chat, 60)
        dana.send(chat, 60)
        advanceTimeBy(2_000)
        noa.controller.meet(chat)
        stand(5, *stand)
        near(10.0, p(4_000.0), hen.meeting(chat)?.point?.at)
        // I don't share: I see it, with Join on its line, and once I do I am in it.
        assertTrue(MeetView.canJoin(chat, hen.meeting(chat)!!.id, hen.location))
        hen.controller.meetHere(chat, p(0.0))
        stand(2, *stand)
        near(10.0, p(4_000.0), noa.meeting(chat)?.point?.at)
        hen.send(chat, LocationRules.SHARE_TOO_MINUTES)
        stand(8, *stand)
        assertFalse(MeetView.canJoin(chat, null, hen.location))
        near(10.0, p(3_000.0), dana.meeting(chat)?.point?.at)
        assertEquals(3, dana.view(chat)!!.lines.size)
        // Noa's phone is gone without a word: after 90 s dana's works it out, the smaller id of the two.
        noa.stop()
        stand(80, hen to 0.0, dana to 2_000.0)
        assertEquals("noa", hen.meeting(chat)!!.planner)
        stand(35, hen to 0.0, dana to 2_000.0)
        assertTrue(dana.meeting(chat)!!.leading)
        assertEquals("dana", hen.meeting(chat)!!.planner)
        // Dana stops sharing: mine sees that at once. (Noa's share still runs, by its time.)
        dana.controller.stopLocation(chat)
        stand(4, hen to 0.0, dana to 2_000.0)
        assertTrue(hen.meeting(chat)!!.leading)
        hen.controller.stopMeeting(chat)
        stand(3, hen to 0.0)
        assertFalse(dana.meeting(chat)!!.on)
        listOf(hen, dana).forEach { it.stop() }
    }

    /** Knows the roads only once they are here. */
    private class Later(var here: Boolean = false, val by: Blocks = Blocks()) : RoutePlanner {
        var needed = 0
        override val roads get() = here
        override fun needed() { needed++ }
        override suspend fun route(from: TrailPoint, to: TrailPoint, by: MoveBy) = this.by.route(from, to, by)
        override suspend fun times(from: List<TrailPoint>, to: List<TrailPoint>, by: MoveBy) = this.by.times(from, to, by)
    }

    @Test
    fun roadsThatComeInTheMiddleAreUsedAtOnce() {
        val planner = Later()
        two({ planner }) { _, hen, dana ->
            hen.send("dana", 60)
            dana.send("hen", 60)
            advanceTimeBy(2_000)
            assertEquals(0, planner.needed, "no meeting yet")
            hen.controller.meet("dana")
            stand(5, hen to 0.0, dana to 2_000.0)
            assertTrue(planner.needed > 0)
            assertTrue(hen.view("dana")!!.noRoads)
            planner.here = true
            stand(5, hen to 0.0, dana to 2_000.0)
            assertTrue(hen.meeting("dana")!!.point!!.roads)
            assertFalse(hen.view("dana")!!.noRoads)
            assertFalse(dana.view("hen")!!.noRoads)
        }
    }
}
