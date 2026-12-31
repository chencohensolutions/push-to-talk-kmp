package com.chencohen.ptt.location

import com.chencohen.ptt.messaging.MessagePreview
import com.chencohen.ptt.messaging.TextMessage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocationViewTest {
    private val min = 60_000L
    private val now = 100 * min
    private fun message(outgoing: Boolean, location: SharedLocation, at: Long = now) = TextMessage("l", "dana", outgoing = outgoing, body = "", at = at, location = location)
    private fun share(user: String, place: Place, id: String = "s$user", chat: String = "dana", since: Long = 1) = LiveShare(id, chat, user, place, now + 58 * min, since, emptyList(), now)
    private fun state(vararg shares: LiveShare, here: Place? = null, mine: MyShare? = null) =
        LocationState(shares.associateBy { it.id }, listOfNotNull(mine).associateBy { it.chat }, here)

    @Test
    fun aPlaceSentOnce() {
        val shared = SharedLocation(spot(0.0, accuracy = 11.4f))
        val mine = LocationBubble.of(message(true, shared), LocationState(), now)!!
        assertEquals(BubbleTitle.IM_HERE, mine.title)
        assertEquals(BubbleLine.Exact(12), mine.line)
        val improving = LocationState(sharpening = setOf("l"))
        assertEquals(BubbleLine.Exact(12, improving = true), LocationBubble.of(message(true, shared), improving, now)!!.line)
        assertTrue(improving.reads && !LocationState(here = spot(0.0)).reads)
        assertEquals(BubbleHead.None, mine.head)
        val theirs = message(false, shared, at = now - 5 * min)
        assertEquals(BubbleLine.Exact(12), LocationBubble.of(theirs, LocationState(), now)!!.line, "my own place isn't known, and isn't asked for")
        val near = LocationBubble.of(theirs, state(here = spot(1_200.0, at = now)), now)!!
        assertEquals(BubbleLine.From(HowFar("1.2", true), 12), near.line, "how far, how exact, and nothing of an update")
        assertTrue(near.asksMine && !mine.asksMine)
        // Its distance stays while this phone's place is read again, not for longer.
        assertEquals(near.line, LocationBubble.of(theirs, state(here = spot(1_200.0, at = now)), now + LocationRules.KNOWN_FRESH_MS + LocationRules.FIND_MS)!!.line)
        assertEquals(BubbleLine.Exact(12), LocationBubble.of(theirs, state(here = spot(1_200.0, at = now)), now + 3 * min)!!.line)
        assertEquals(BubbleLine.From(HowFar("1.2", true), 0), LocationBubble.of(message(false, SharedLocation(spot(0.0, accuracy = 0f))), state(here = spot(1_200.0, at = now)), now)!!.line)
        assertNull(LocationBubble.of(TextMessage("t", "dana", outgoing = true, body = "hi", at = 1), LocationState(), now))
    }

    @Test
    fun aLiveBubbleAndAnEndedOne() {
        val shared = SharedLocation(spot(0.0), until = now + 58 * min, since = now - 2 * min)
        val mine = LocationBubble.of(message(true, shared), LocationState(), now)!!
        assertEquals(BubbleTitle.MINE, mine.title, "the head says it is live")
        assertEquals(BubbleHead.Live(TimeLeft(0, 58)), mine.head)
        assertEquals(BubbleLine.StopsAt(shared.until), mine.line)
        // Theirs shows the share's own last place, not the message's.
        val theirs = LocationBubble.of(message(false, shared), state(share("dana", spot(500.0), "l"), here = spot(0.0, at = now)), now)!!
        assertEquals(BubbleLine.Away(HowFar("500", false), 0), theirs.line)
        assertFalse(theirs.asksMine, "a live one has this phone's place read already")
        assertFalse(LocationBubble.of(message(false, shared.copy(endedAt = now)), LocationState(), now)!!.asksMine)
        val ended = LocationBubble.of(message(true, shared.copy(endedAt = now, why = StopWhy.MET)), LocationState(), now)!!
        assertEquals(BubbleHead.Ended(now, StopWhy.MET), ended.head, "and why, when by itself")
        assertEquals(BubbleLine.Over(TimeLeft(0, 2), null), ended.line, "how long, while its path is being read")
        val paths = BubblePaths(emptyList(), emptyList(), emptyList(), HowFar("1.2", true))
        assertEquals(BubbleLine.Over(TimeLeft(0, 2), HowFar("1.2", true)), ended.with(paths).line)
        assertEquals(mine, mine.with(paths), "only an ended one says how far")
        assertTrue(ended.ended && !ended.live)
        assertEquals(StopWhy.NONE, assertIs<BubbleHead.Ended>(LocationBubble.of(message(true, shared.copy(endedAt = now)), LocationState(), now)!!.head).why)
        // Its time ran out, an hour and 20 minutes after it began: from then, not from when it is looked at.
        val ranOut = LocationBubble.of(message(false, SharedLocation(spot(0.0), until = now - 5 * min, since = now - 85 * min)), LocationState(), now)!!
        assertEquals(BubbleHead.Ended(now - 5 * min), ranOut.head)
        assertEquals(BubbleLine.Over(TimeLeft(1, 20), null), ranOut.line)
        assertEquals(TimeLeft(0, 1), TimeLeft.lasted(3_000))
    }

    @Test
    fun aShareWithNoTimeSaysWhatEndsIt() {
        val home = SharedLocation(spot(0.0), until = now + 24 * 60 * min, since = now, ends = ShareEnd.HOME)
        val together = home.copy(ends = ShareEnd.TOGETHER)
        fun bubble(outgoing: Boolean, location: SharedLocation, state: LocationState = LocationState()) = LocationBubble.of(message(outgoing, location), state, now)!!
        assertEquals(ShareEnd.HOME, assertIs<BubbleHead.Live>(bubble(true, home).head).ends)
        assertEquals(ShareEnd.HOME, assertIs<BubbleHead.Live>(bubble(false, home).head).ends, "theirs too")
        assertEquals(BubbleLine.StopsWhen(ShareEnd.HOME, alone = true), bubble(true, home).line)
        assertIs<BubbleLine.Away>(bubble(false, home).line)
        val back = home.copy(ends = ShareEnd.BACK_HOME)
        assertEquals(ShareEnd.BACK_HOME, assertIs<BubbleHead.Live>(bubble(true, back).head).ends)
        assertEquals(BubbleLine.StopsWhen(ShareEnd.BACK_HOME, alone = true), bubble(true, back).line, "not out yet")
        assertEquals(BubbleLine.StopsWhen(ShareEnd.HOME, alone = true), bubble(true, back.copy(left = true)).line)
        assertEquals(ShareEnd.BACK_HOME to 0L, MessagePreview.of(message(false, back)).let { it.ends to it.lengthMs })
        assertEquals(BubbleLine.StopsWhen(ShareEnd.TOGETHER, alone = true), bubble(true, together, state(share("", spot(0.0), "l"))).line, "nobody else shares yet")
        assertEquals(BubbleLine.StopsWhen(ShareEnd.TOGETHER, alone = false), bubble(true, together, state(share("dana", spot(0.0)))).line)
        fun reported(near: Near, ago: Long) = bubble(true, together, state(mine = MyShare("l", "dana", 1, now + min, near = mapOf("dana" to NearSaid(near, now - ago)), ends = ShareEnd.TOGETHER))).line
        assertEquals(BubbleLine.StopsWhen(ShareEnd.TOGETHER, alone = false), reported(Near.CLOSE, 30_000), "her phone says so")
        assertEquals(BubbleLine.StopsWhen(ShareEnd.TOGETHER, alone = true), reported(Near.SAME, LocationRules.FRESH_MS + 1), "long ago")
        assertEquals(BubbleLine.StopsWhen(ShareEnd.TOGETHER, alone = true), reported(Near.FAR, 0))
        assertEquals(BubbleHead.Ended(now, StopWhy.HOME), bubble(false, home.copy(endedAt = now, why = StopWhy.HOME)).head)
        // The chat list and a notification: no "24 hours".
        val live = MessagePreview.of(message(false, together))
        assertEquals(ShareEnd.TOGETHER to 0L, live.ends to live.lengthMs)
        val over = MessagePreview.of(message(false, together.copy(endedAt = now)))
        assertEquals(ShareEnd.TIME to 0L, over.ends to over.lengthMs)
        assertEquals(60 * min, MessagePreview.of(message(false, home.copy(until = now + 60 * min, ends = ShareEnd.TIME))).lengthMs)
        // The options row, and the notification: the one that goes on the longest.
        val mine = MyShare("l", "dana", now, now + 24 * 60 * min, ends = ShareEnd.HOME)
        assertEquals(ShareEnd.HOME, LocationStrip.of(mine, now)?.ends)
        val short = MyShare("n", "noa", now, now + 15 * min)
        assertEquals(ShareEnd.HOME, ShareNotice.of(LocationState(mine = mapOf("noa" to short, "dana" to mine)), now)?.ends)
        assertEquals(ShareEnd.TIME, ShareNotice.of(LocationState(mine = mapOf("noa" to short)), now)?.ends)
    }

    @Test
    fun theBannerIsEveryoneWhoShares() {
        fun banner(chat: String, state: LocationState, at: Long = now, canWrite: Boolean = true) = LocationBanner.of(chat, state, at, canWrite)
        assertNull(banner("dana", LocationState()))
        assertNull(banner("dana", state(share("noa", spot(0.0), chat = "noa"), here = spot(0.0, at = now))), "another chat's")
        // One to one, my place not known: their face, and no distance.
        val dana = banner("dana", state(share("dana", spot(0.0))))!!
        assertEquals(LocationBanner(listOf("dana"), null, ShareButton.START), dana)
        val beside = banner("dana", state(share("dana", spot(0.0, 1_200.0)), here = spot(0.0, at = now)))!!
        assertEquals(LocationBanner.Near("dana", HowFar("1.2", true)), beside.nearest)
        assertEquals(listOf("dana"), beside.sharers, "I don't share")
        // Only I share.
        val mine = MyShare("s", "dana", now, now + 58 * min)
        val only = state(share("", spot(0.0)), here = spot(5.0, at = now), mine = mine)
        assertEquals(LocationBanner(listOf(""), null, ShareButton.STOP), banner("dana", only))
        assertNull(banner("dana", only, at = now + 58 * min), "its time is up")
        // A group: whoever began first is first, I am last; the nearest is another; two phones of one are one face.
        val group = state(
            share("", spot(0.0), chat = "#g", since = 1), share("dana", spot(900.0), chat = "#g", since = 3), share("noa", spot(400.0), chat = "#g", since = 2),
            share("noa", spot(9_000.0), id = "old", chat = "#g", since = 2).copy(heardAt = now - 5_000), here = spot(0.0, at = now),
        )
        val all = banner("#g", group)!!
        assertEquals(listOf("noa", "dana", ""), all.sharers)
        assertEquals(LocationBanner.Near("noa", HowFar("400", false)), all.nearest)
        // Too many for the width: the first ones, and still me.
        assertEquals(listOf("noa", ""), all.faces(2))
        assertEquals(listOf("noa"), all.faces(1))
        assertEquals(all.sharers, all.faces(9))
        assertEquals(listOf("a", "b"), all.copy(sharers = listOf("a", "b", "c")).faces(2))
    }

    @Test
    fun theBannersButtonStopsOrStartsWhatThisPhoneCan() {
        fun button(state: LocationState, canWrite: Boolean = true) = LocationBanner.of("dana", state, now, canWrite)!!.button
        val theirs = state(share("dana", spot(0.0)))
        assertEquals(ShareButton.START, button(theirs))
        assertEquals(ShareButton.STARTING, button(theirs.copy(finding = setOf("dana"))))
        assertEquals(ShareButton.START, button(theirs.copy(finding = setOf("noa"))))
        assertEquals(ShareButton.NONE, button(theirs, canWrite = false))
        assertEquals(ShareButton.NONE, button(state(share("", spot(0.0)))), "from another phone of mine")
        val mine = state(share("", spot(0.0)), share("dana", spot(0.0)), mine = MyShare("s", "dana", now, now + min))
        assertEquals(ShareButton.STOP, button(mine))
        assertEquals(ShareButton.STOP, button(mine, canWrite = false), "stopping needs no writing")
        // The map's is the same rule, also where nobody shares: no banner there.
        assertEquals(ShareButton.START, ShareButton.of("dana", LocationState(), now, canWrite = true))
    }

    @Test
    fun theBannerDropsItsLineThenFacesThenOpenMapsWordsAndNeverAButton() {
        fun fit(width: Float, count: Int) = BannerFit.of(width, count, face = 30f, step = 20f, plus = 24f, line = 90f, open = 90f, icon = 48f, action = 110f)
        assertEquals(BannerFit(1, 0, words = true, line = true), fit(320f, 1))
        assertEquals(BannerFit(1, 0, words = true, line = false), fit(319f, 1))
        assertEquals(BannerFit(3, 0, words = true, line = false), fit(336f, 3))
        assertEquals(BannerFit(6, 0, words = true, line = false), fit(336f, 6), "136 left: all six, just")
        assertEquals(BannerFit(5, 2, words = true, line = false), fit(336f, 7), "or five and +2")
        assertEquals(BannerFit(1, 6, words = true, line = false), fit(254f, 7))
        assertEquals(BannerFit(3, 4, words = false, line = false), fit(253f, 7), "Open map's words would leave no face")
        assertEquals(BannerFit(1, 6, words = false, line = false), fit(100f, 7), "one face is always there")
        assertTrue(!BannerFit.of(1_000f, 1, 30f, 20f, 24f, line = 0f, open = 90f, icon = 48f, action = 0f).line, "no line to say")
    }

    @Test
    fun howExactEachPlaceIs() {
        assertEquals(HowExact(8, false), HowExact.of(spot(0.0, accuracy = 7.2f)))
        assertEquals(HowExact(100, false), HowExact.of(spot(0.0, accuracy = 100f)))
        assertEquals(HowExact(101, true), HowExact.of(spot(0.0, accuracy = 100.4f)))
        assertNull(HowExact.of(spot(0.0, accuracy = 0f)))
        assertNull(HowExact.of(null))
        val map = LocationMapView.of("dana", listOf("dana"), null, null, state(share("dana", spot(0.0, accuracy = 130f)), here = spot(50.0, accuracy = 5f, at = now)), now, Closing())
        assertEquals(listOf("dana" to HowExact(130, true), "" to HowExact(5, false)), map.people.map { it.user to it.exact }, "mine too, also while I don't share")
    }

    @Test
    fun thePinIsOnWhoeverSharesLiveInThisChat() {
        assertEquals(emptySet(), LocationPins.of("dana", LocationState(), now))
        assertEquals(setOf("dana"), LocationPins.of("dana", state(share("dana", spot(0.0)), share("noa", spot(0.0), chat = "noa")), now), "another chat's isn't this one's")
        val group = state(share("dana", spot(0.0), chat = "#g"), share("noa", spot(0.0), chat = "#g"), share("", spot(0.0), chat = "#g"), share("tal", spot(0.0), chat = "tal"))
        assertEquals(setOf("dana", "noa", ""), LocationPins.of("#g", group, now), "I too")
        assertEquals(emptySet(), LocationPins.of("#g", group, now + 58 * min), "their time is up")
    }

    @Test
    fun theNotificationCountsDownTheOneThatStopsFirst() {
        fun mine(chat: String, left: Long, since: Long = 0) = MyShare("s$chat", chat, now, now + left * min, sameSince = since)
        fun notice(vararg shares: MyShare) = ShareNotice.of(LocationState(mine = shares.associateBy { it.chat }), now)
        assertNull(notice())
        assertNull(notice(mine("dana", 0)))
        assertEquals(ShareNotice(listOf("dana", "noa"), TimeLeft(1, 0), now + 60 * min, null, 0), notice(mine("dana", 15), mine("noa", 60)))
        val both = notice(mine("dana", 15, since = now - 20_000), mine("noa", 60, since = now - 50_000))!!
        assertEquals("noa" to 70, both.stopping to both.stopsIn)
        assertNull(notice(mine("dana", 15, since = now - 20_000).copy(keepGoing = true))!!.stopping, "Keep going was tapped")
    }

    @Test
    fun theStripCountsDownInTheSamePlace() {
        val mine = MyShare("l", "dana", now, now + 58 * min)
        assertNull(LocationStrip.of(null, now))
        assertNull(LocationStrip.of(mine.copy(until = now), now))
        assertEquals(LocationStrip(TimeLeft(0, 58), mine.until, null), LocationStrip.of(mine, now))
        assertEquals(100, LocationStrip.of(mine.copy(sameSince = now - 20_000), now)?.stopsIn)
        assertNull(LocationStrip.of(mine.copy(sameSince = now - 20_000, keepGoing = true), now)?.stopsIn)
    }

    @Test
    fun theMapsCard() {
        val closing = Closing()
        val theirs = share("dana", spot(0.0, -1_200.0, speed = 42 / 3.6f, heading = 90f))
        val mine = MyShare("s", "dana", now, now + 58 * min)
        val both = LocationMapView.of("dana", listOf("dana"), null, null, state(theirs, share("", spot(0.0), "s"), here = spot(0.0, at = now), mine = mine), now, closing)
        assertEquals("dana" to Way.WEST, both.toward!!.let { it.user to Way.of(it.bearing.toDouble()) })
        assertEquals(listOf(MapPerson("dana", theirs.place, HowFar("1.2", true), PersonLine.Moving(42, Way.EAST), path = true), MapPerson("", spot(0.0, at = now), null, PersonLine.Still, path = true)), both.people)
        assertEquals(theirs.place, both.target)

        // They share, I don't. Without my place: only theirs.
        val oneSided = LocationMapView.of("dana", listOf("dana"), null, null, state(theirs), now, closing)
        assertNull(oneSided.toward)
        assertNull(oneSided.people.first().away)
        assertEquals(theirs.place, oneSided.target)
        assertEquals(MapPerson("", null, null, PersonLine.NotSharing), oneSided.people.last())

        // Only I share: they see me; then their phone says they are close.
        val alone = state(share("", spot(0.0), "s"), here = spot(0.0, at = now), mine = mine)
        val onlyMe = LocationMapView.of("dana", listOf("dana"), null, null, alone, now, closing)
        assertEquals(MapPerson("dana", null, null, PersonLine.NotSharing), onlyMe.people.first())
        assertNull(onlyMe.target)
        val close = alone.copy(mine = mapOf("dana" to mine.copy(near = mapOf("dana" to NearSaid(Near.CLOSE, now - 10_000)))))
        assertEquals(PersonLine.Close, LocationMapView.of("dana", listOf("dana"), null, null, close, now, closing).people.first().line)
        assertEquals(PersonLine.NotSharing, LocationMapView.of("dana", listOf("dana"), null, null, close, now + 5 * min, closing).people.first().line, "said too long ago")

        // One not heard of for three minutes.
        assertEquals(PersonLine.Updated(3), LocationMapView.of("dana", listOf("dana"), null, null, state(theirs.copy(heardAt = now - 3 * min)), now, closing).people.first().line)
    }

    @Test
    fun aGroupsMapIsForWhoeverIsTapped() {
        val shares = state(share("dana", spot(100.0), chat = "#g"), share("noa", spot(900.0), chat = "#g", since = 2), here = spot(0.0, at = now))
        val view = LocationMapView.of("#g", listOf("dana", "noa", "tal"), null, null, shares, now, Closing())
        assertEquals("dana", view.chosen)
        assertEquals(listOf("dana", "noa", "tal", ""), view.people.map { it.user })
        val noa = LocationMapView.of("#g", listOf("dana", "noa", "tal"), null, "noa", shares, now, Closing())
        assertEquals("noa", noa.toward?.user)
        assertEquals(HowFar("900", false), noa.people[1].away)
    }

    @Test
    fun theMapOfOneOldPlace() {
        val theirs = message(false, SharedLocation(spot(300.0)))
        val view = LocationMapView.of("dana", listOf("dana"), theirs, null, state(here = spot(0.0, at = now)), now, Closing())
        assertEquals("dana", view.toward?.user)
        assertEquals(MapPerson("dana", spot(300.0), HowFar("300", false), PersonLine.NotSharing), view.people.first())
        assertEquals(false, view.anyLive)
        // Mine, from before: Navigate goes back to it.
        val mine = LocationMapView.of("dana", listOf("dana"), message(true, SharedLocation(spot(300.0))), null, state(here = spot(0.0, at = now)), now, Closing())
        assertEquals(spot(300.0), mine.target)
        assertEquals(1, mine.markers.size)
    }

    @Test
    fun wholePathsShowUntilTurnedOffAndThenTheShortTrail() {
        val trail = listOf(TrailPoint(1.0, 1.0))
        val way = listOf(TrailPoint(0.0, 0.0), TrailPoint(0.5, 0.5), TrailPoint(1.0, 1.0))
        val shares = state(
            share("dana", spot(100.0), chat = "#g").copy(trail = trail), share("noa", spot(900.0), chat = "#g", since = 2).copy(trail = trail),
            here = spot(0.0, at = now),
        ).copy(ways = mapOf("sdana" to DrawnWay(way, 2, 0)))
        fun view(paths: MapPaths, state: LocationState = shares) = LocationMapView.of("#g", listOf("dana", "noa"), null, null, state, now, Closing(), paths)
        fun LocationMapView.of(user: String) = markers.single { it.user == user }.let { it.trail to it.whole }
        val all = view(MapPaths())
        assertEquals(way to true, all.of("dana"))
        assertEquals(trail to true, all.of("noa"), "nothing more of it came yet")
        assertEquals(listOf("dana" to true, "noa" to true, "" to null), all.people.map { it.user to it.path }, "I don't share: nothing to turn off")
        assertEquals(listOf("dana", "noa") to true, all.sharers to all.anyPath)
        val one = view(MapPaths().toggled("dana"))
        assertEquals(trail to false, one.of("dana"))
        assertEquals(0, one.markers.single { it.user == "dana" }.anchor)
        assertTrue(one.of("noa").second && one.anyPath)
        assertFalse(view(MapPaths(on = false)).anyPath)
        val mine = view(MapPaths(), shares.copy(shares = shares.shares + ("s" to share("", spot(0.0), "s", chat = "#g")), mine = mapOf("#g" to MyShare("s", "#g", now, now + min))))
        assertEquals(true, mine.people.last().path)
    }

    @Test
    fun stoppedOnTheMapIAmADotAndTheOthersStay() {
        val here = spot(0.0, at = now)
        val dana = share("dana", spot(500.0))
        fun view(state: LocationState, message: TextMessage? = null) = LocationMapView.of("dana", listOf("dana"), message, null, state, now, Closing())
        val sharing = view(state(dana, share("", here, "s"), here = here, mine = MyShare("s", "dana", now, now + min)))
        assertEquals(listOf("dana" to false, "" to false), sharing.markers.map { it.user to it.dot })
        val stopped = view(state(dana, here = here))
        assertEquals(listOf("dana" to false, "" to true), stopped.markers.map { it.user to it.dot })
        assertEquals(PersonLine.NotSharing, stopped.people.last().line)
        assertEquals("dana", stopped.toward?.user)
        // The place I sent once keeps my face.
        assertFalse(view(state(here = here), message(true, SharedLocation(spot(300.0)))).markers.single().dot)
    }
}
