package com.chencohen.ptt.location

import com.chencohen.ptt.location.meet.MeetHead
import com.chencohen.ptt.location.meet.MeetView
import com.chencohen.ptt.messaging.Contact
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.RowLineKind
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.talk.TalkUiState
import com.chencohen.ptt.talk.Talker
import com.chencohen.ptt.talk.live.ChatLive
import com.chencohen.ptt.talk.live.LiveInputs
import com.chencohen.ptt.talk.live.LiveMe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MapDrawerTest {
    private val now = 6_000_000L

    @Test
    fun itsHeights() {
        assertEquals(510f, MapDrawer.open(850f, 94f, 0f), 0.01f, "0.6 of the screen")
        assertEquals(620f, MapDrawer.open(850f, 94f, 300f), "the writing box and some messages stay over the keyboard")
        assertEquals(272f, MapDrawer.open(360f, 88f, 200f), "never over the map's title")
        assertEquals(100f, MapDrawer.visible(100f, 500f, 0f))
        assertEquals(300f, MapDrawer.visible(100f, 500f, 0.5f))
        assertEquals(500f, MapDrawer.visible(100f, 500f, 1.4f))
    }

    @Test
    fun aPull() {
        assertEquals(0.25f, MapDrawer.dragged(0f, 100f, 100f, 500f))
        assertEquals(0f, MapDrawer.dragged(0.1f, -100f, 100f, 500f))
        assertEquals(0.3f, MapDrawer.dragged(0.3f, 50f, 100f, 100f), "not laid out yet")
        assertTrue(MapDrawer.settles(0.5f, 0f))
        assertFalse(MapDrawer.settles(0.49f, 100f))
        assertTrue(MapDrawer.settles(0.1f, 600f), "a fling up from near the bottom")
        assertFalse(MapDrawer.settles(0.9f, -600f))
    }

    @Test
    fun whatIsReadAndWhichCardShows() {
        assertTrue(MapDrawer.covers(map = true, up = false))
        assertFalse(MapDrawer.covers(map = true, up = true))
        assertFalse(MapDrawer.covers(map = false, up = false))
        assertEquals(MapCard.WHOLE, MapCard.of(up = false))
        assertEquals(MapCard.LINE, MapCard.of(up = true))
        assertTrue(MapDrawer.cardFits(850f, 94f, 510f))
        assertFalse(MapDrawer.cardFits(850f, 94f, 700f), "the keyboard is up")
        assertEquals(300f, MapDrawer.under(850f, 160f, 300f))
        assertEquals(570f, MapDrawer.under(850f, 160f, 700f), "the faces keep a strip, so the map doesn't zoom out to the earth")
        assertEquals(0f, MapDrawer.under(200f, 160f, 100f))
    }

    @Test
    fun theFoldedLine() {
        val dana = Contact("dana", "k", paired = true)
        val text = TextMessage("m", "dana", outgoing = false, body = "at the gate", at = 7)
        fun of(contact: Contact? = dana, group: Group? = null, last: TextMessage? = text, unread: Int = 0, canPush: Boolean = true, showPush: Boolean = true, pushing: Boolean = false) =
            MapChatLine.of(contact, group, last, "Dana", unread, canPush, showPush, pushing)
        assertEquals(RowLineKind.LAST, of().line!!.kind)
        assertEquals(7, of().at)
        assertNull(of().badge)
        assertEquals("2", of(unread = 2).badge)
        assertEquals("99+", of(unread = 120).badge)
        assertNull(of(last = null).at)
        val changed = of(dana.copy(changedKey = "new"), canPush = false)
        assertTrue(changed.line!!.warning)
        assertNull(changed.at, "the line isn't the message")
        assertFalse(changed.push)
        val inGroup = of(null, Group("g", owner = "dana"))
        assertEquals("Dana", inGroup.line!!.author)
        assertTrue(inGroup.line!!.group)
        assertFalse(of(showPush = false).push, "Show talk button is off here")
        assertTrue(of(showPush = false, pushing = true).push, "what goes out can be stopped")
    }

    @Test
    fun theCardsLine() {
        val there = spot(400.0, at = now, accuracy = 8f, speed = 38 / 3.6f, heading = 90f)
        val share = LiveShare("s", "dana", "dana", there, now + 60_000, 1, emptyList(), now)
        val state = LocationState(mapOf("s" to share), emptyMap(), spot(0.0, at = now))
        fun line(state: LocationState, meet: MeetView? = null, wanted: String? = null) =
            MapCardLine.of(PeopleCard.of(LocationMapView.of("dana", listOf("dana"), null, wanted, state, now, Closing()), wanted, canMeet = false, share = ShareButton.START), meet)
        assertEquals(MapCardLine("dana", HowFar("400", false), 38, HowExact(8, false), silent = false), line(state))
        // Without my place there is no distance; nobody shares: me; and whoever was chosen.
        assertNull(line(state.copy(here = null)).away)
        assertEquals(MapCardLine("", null, null, null, silent = true), line(LocationState()))
        assertEquals("" to 10, line(state, wanted = "").let { it.user to it.exact?.metres })
        assertEquals("dana" to true, line(LocationState(), wanted = "dana").let { it.user to it.silent })
        val meet = MeetView(null, null, MeetHead.Looking, emptyList(), emptyList(), emptyList(), null, false, null, true, true, null)
        assertEquals(MeetHead.Looking, line(state, meet).meet)
        assertNull(line(state, meet.copy(nearest = "dana")).meet, "the last steps are to each other")
        assertNull(line(state, meet.copy(head = MeetHead.Over(true))).meet)
    }

    @Test
    fun whatABubbleOpens() {
        val once = SharedLocation(spot(0.0))
        val live = SharedLocation(spot(0.0), until = now + 60_000, since = now - 60_000)
        assertEquals(MapOpens.LIVE, MapOpens.of(once, now))
        assertEquals(MapOpens.LIVE, MapOpens.of(live, now))
        assertEquals(MapOpens.PATHS, MapOpens.of(live.copy(endedAt = now - 1), now))
        assertEquals(MapOpens.PATHS, MapOpens.of(live, now + 60_001))
    }

    @Test
    fun whoTalksOnTheMap() {
        fun of(vararg talkers: Talker) = MapTalkers.of(ChatLive.of("#g", TalkUiState(talking = mapOf("#g" to talkers.toList())), LiveInputs(LiveMe("hen", 1), now)), "hen")
        assertEquals(emptySet(), of())
        assertEquals(setOf("dana", ""), of(Talker("dana", 1, "a", now), Talker("hen", 2, "b", now)), "my other phone is me")
    }
}
