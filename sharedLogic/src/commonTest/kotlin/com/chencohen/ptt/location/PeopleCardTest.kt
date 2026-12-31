package com.chencohen.ptt.location

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PeopleCardTest {
    private val now = 6_000_000L
    private val everyone = listOf("dana", "noa", "tal", "omer")
    private fun share(user: String, place: Place, chat: String = "#g", since: Long = 1) = LiveShare("s$user", chat, user, place, now + 60_000, since, emptyList(), now)
    private val here = spot(0.0, at = now)

    /** Noa began before Dana, and is further away. */
    private val noa = share("noa", spot(1_200.0))
    private val dana = share("dana", spot(400.0, accuracy = 8f, speed = 38 / 3.6f, heading = 270f), since = 2)
    private fun state(vararg shares: LiveShare, here: Place? = this.here, mine: MyShare? = null) = LocationState(shares.associateBy { it.id }, listOfNotNull(mine).associateBy { it.chat }, here)
    private fun card(state: LocationState, wanted: String? = null, chat: String = "#g", others: List<String> = everyone, paths: MapPaths = MapPaths(), canMeet: Boolean = false, share: ShareButton = ShareButton.START) =
        PeopleCard.of(LocationMapView.of(chat, others, null, wanted, state, now, Closing(), paths), wanted, canMeet, share)

    @Test
    fun theRowHasEveryoneTheNearestFirstAndMeLast() {
        val card = card(state(noa, dana))
        assertEquals(listOf("dana", "noa", "tal", "omer", ""), card.faces.map { it.user })
        assertEquals(listOf(FaceLabel.Away(HowFar("400", false)), FaceLabel.Away(HowFar("1.2", true)), FaceLabel.NotSharing, FaceLabel.NotSharing, FaceLabel.Me), card.faces.map { it.label })
        assertEquals(listOf(true, true, null, null, null), card.faces.map { it.path }, "who doesn't share has no path")
        assertEquals(listOf(false, true), card(state(noa, dana), paths = MapPaths().toggled("dana")).faces.take(2).map { it.path })
        // My place isn't known: who shares keeps the order they began in, by name.
        val lost = card(state(noa, dana, here = null))
        assertEquals(listOf("noa", "dana"), lost.faces.take(2).map { it.user })
        assertEquals(FaceLabel.Name, lost.faces.first().label)
    }

    @Test
    fun theOneChosen() {
        assertEquals(listOf("dana"), card(state(noa, dana)).faces.filter { it.chosen }.map { it.user }, "the nearest, by itself")
        assertEquals("noa", card(state(noa, dana), "noa").chosen.user)
        assertEquals("", card(state(noa, dana), "").chosen.user)
        assertEquals("tal", card(state(noa, dana), "tal").chosen.user, "also who doesn't share")
        assertEquals("dana", card(state(noa, dana), "gone").chosen.user, "gone from the group")
        val alone = card(state(share("", here), mine = MyShare("s", "#g", now, now + 60_000)))
        assertEquals("", alone.chosen.user, "nobody else shares")
        assertEquals(listOf(""), alone.faces.filter { it.chosen }.map { it.user })
    }

    @Test
    fun whatItsLineSays() {
        val near = card(state(noa, dana)).chosen
        assertEquals(HowFar("400", false), near.away)
        assertEquals(PersonLine.Moving(38, Way.WEST), near.line)
        assertEquals(HowExact(8, false), near.exact)
        assertEquals(Way.NORTH, Way.of(near.bearing!!.toDouble()))
        val silent = card(state(noa, dana), "tal").chosen
        assertEquals(ChosenPerson("tal", null, null, PersonLine.NotSharing, null, Closing.Now(Closing.Kind.NEITHER, null)), silent)
        val me = card(state(noa, dana), "").chosen
        assertNull(me.away)
        assertNull(me.bearing, "no arrow to myself")
        assertEquals(PersonLine.NotSharing, me.line)
    }

    @Test
    fun itsButtons() {
        val both = state(noa, dana)
        assertEquals(listOf(CardAction.NAVIGATE, CardAction.MEET, CardAction.STOP), card(both, canMeet = true, share = ShareButton.STOP).buttons)
        assertEquals(listOf(CardAction.NAVIGATE, CardAction.STARTING), card(both, share = ShareButton.STARTING).buttons)
        assertEquals(listOf(CardAction.NAVIGATE), card(both, share = ShareButton.NONE).buttons)
        assertEquals(listOf(CardAction.START), card(both, "tal").buttons, "nowhere to go to")
        assertEquals(listOf(CardAction.START), card(both, "").buttons)
        // An old place of mine: back to it.
        val old = com.chencohen.ptt.messaging.TextMessage("l", "dana", outgoing = true, body = "", at = 1, location = SharedLocation(spot(300.0)))
        assertEquals(listOf(CardAction.NAVIGATE, CardAction.START), PeopleCard.of(LocationMapView.of("dana", listOf("dana"), old, null, state(), now, Closing()), null, false, ShareButton.START).buttons)
    }

    @Test
    fun oneToOneItIsTheTwoOfUs() {
        val card = card(state(share("dana", spot(400.0), "dana")), chat = "dana", others = listOf("dana"))
        assertEquals(listOf("dana", ""), card.faces.map { it.user })
        assertEquals("dana", card.chosen.user)
    }

    @Test
    fun whatFitsOfTheSecondLine() {
        val wide = mapOf(ChosenWords.ALL to 200f, ChosenWords.NO_MINUTES to 150f, ChosenWords.NO_CLOSING to 100f, ChosenWords.LEAST to 60f)
        fun at(width: Float) = ChosenWords.of(width) { wide.getValue(it) }
        assertEquals(listOf(ChosenWords.ALL, ChosenWords.NO_MINUTES, ChosenWords.NO_CLOSING, ChosenWords.LEAST, ChosenWords.LEAST), listOf(200f, 199f, 120f, 60f, 20f).map(::at))
    }
}
