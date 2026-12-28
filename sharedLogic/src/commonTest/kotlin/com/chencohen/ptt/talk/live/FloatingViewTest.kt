package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.HungUp
import com.chencohen.ptt.talk.NowPlaying
import com.chencohen.ptt.talk.TalkUiState
import com.chencohen.ptt.talk.Talker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The floating window's content (refactor step 3): given the live view and what is on screen, what the floating
 * window shows. Each of the hand-made calls it replaced (leftApp, leftChat, chatOpened, cameToFront, windowClosed,
 * backFromFull, takeOver, handBack) is a case here.
 */
class FloatingViewTest {
    private val me = LiveMe("hen", 1)
    private fun view(talk: TalkUiState, now: Long) = LiveView.of(talk, LiveInputs(me, now))

    private fun bot(clip: String, since: Long, user: String = "testbot", handsFree: Boolean = false) =
        Talker(user, 1, clip, since, handsFree = handsFree, handsFreeSince = if (handsFree) since else 0L)

    private val group = "group:bots"
    private val theyTalk = TalkUiState(talking = mapOf("testbot" to listOf(bot("b1", 1_000))))
    private val inApp = Front(appOn = true)
    private fun open(chat: String) = Front(appOn = true, shown = mapOf(Surface.CHAT to chat))

    @Test
    fun leavingTheAppWhileTheyTalkShowsThemInTheSameStep() {
        // 2026-11-29, hen: "when testbot transmitting and I opened the chat and exit, I suppose to see that he is still
        // transmitting": the chat still counted as in front a moment after the app left.
        val store = FloatingStore(barShown = true)
        assertFalse(store.update(view(theyTalk, 2_000), open("testbot"), 2_000).showing, "their chat is open: nothing floats")
        val left = store.update(view(theyTalk, 2_100), open("testbot").with(FrontEvent.AppFront(false)), 2_100)
        assertEquals(listOf("testbot|testbot.1"), left.row.map { it.key })
        assertEquals("testbot", left.bar?.chat)
        assertEquals("testbot", left.bar?.theirs?.user)
        assertFalse(left.barStays)
    }

    @Test
    fun whatStillPlaysAfterTheyStoppedFloatsToo() {
        // 2026-12-01, hen: "when leaving app, i don't see the floating layout, i still hear him": their push played from
        // behind after they stopped talking, so no one was "talking" and nothing floated.
        val behind = TalkUiState(playing = NowPlaying("testbot", "b1", "testbot", live = true))
        val store = FloatingStore(barShown = true)
        val left = store.update(view(behind, 2_000), Front(), 2_000)
        assertEquals("testbot", left.bar?.chat)
        assertEquals(listOf("testbot" to false), left.row.map { it.chat to it.mine })
        assertFalse(left.barStays)
        // Beside another chat's playing too.
        val beside = TalkUiState(talking = theyTalk.talking, alsoPlaying = listOf(NowPlaying("testbot2", "c1", "testbot2", live = true)))
        assertEquals(setOf("testbot", "testbot2"), FloatingStore(barShown = true).update(view(beside, 2_000), Front(), 2_000).row.map { it.chat }.toSet())
        // A saved clip played again is not someone live.
        assertFalse(FloatingStore(barShown = true).update(view(TalkUiState(playing = NowPlaying("testbot", "b1", "testbot", live = false)), 2_000), Front(), 2_000).showing)
    }

    @Test
    fun silencedTheBarStaysToTurnItOff() {
        // Their push playing out from behind (the bar not "live" by a talker), then I silence them from the bar.
        val behind = TalkUiState(playing = NowPlaying("testbot", "b1", "testbot", live = true))
        val store = FloatingStore(barShown = true)
        assertEquals("testbot", store.update(view(behind, 2_000), Front(), 2_000).bar?.chat)
        // What is left of it still playing doesn't count once silenced: no Hang up, no pill; the bar stays.
        val muted = behind.copy(dismissed = mapOf("testbot" to 300_000L))
        assertFalse(HangUps.liveToMe(view(muted, 2_100).chat("testbot")))
        val still = store.update(view(muted, 2_100), Front(), 2_100)
        assertEquals("testbot", still.bar?.chat)
        assertTrue(still.barStays && still.row.isEmpty())
        val later = store.update(view(TalkUiState(dismissed = muted.dismissed), 9_000), Front(), 9_000)
        assertEquals("testbot", later.bar?.chat)
        assertTrue(later.bar!!.buttons.pushSilenced)
    }

    @Test
    fun aChatOpenedTakesItsItemsOutOfTheRow() {
        val store = FloatingStore(barShown = true)
        assertEquals("testbot", store.update(view(theyTalk, 2_000), Front(), 2_000).bar?.chat)
        val opened = store.update(view(theyTalk, 2_100), open("testbot"), 2_100)
        assertNull(opened.bar)
        assertTrue(opened.row.isEmpty())
        // Back out of it (in the app, the chat list) while they still talk: they float again.
        val back = store.update(view(theyTalk, 2_200), inApp, 2_200)
        assertEquals(listOf("testbot|testbot.1"), back.row.map { it.key })
    }

    @Test
    fun anotherChatsRunDoesNotFloatOverAnOpenChat() {
        // 2026-11-30, hen: hands-free in a group, another chat open: the floating bar sat over its Talk button and took
        // its touches. The open chat's row shows the group's small pill instead.
        val talk = TalkUiState(
            runs = mapOf(group to MyRun(group, PushState.LIVE, PushMode.HANDS_FREE_VOICE, false, 1_000, 1_000, false)),
            myHandsFreeSince = mapOf(group to 1_000L),
        )
        val store = FloatingStore(barShown = true)
        // On the chat list my hands-free run is the call at the top of the app's screens (2026-12-09): nothing floats.
        assertFalse(store.update(view(talk, 2_000), inApp, 2_000).showing, "on the chat list: the call at the top draws it")
        val inB = store.update(view(talk, 2_100), open("testbot"), 2_100)
        assertFalse(inB.showing, "nothing over the open chat")
        assertEquals(listOf(group), OtherChatPills.inChat(view(talk, 2_100), "testbot").map { it.chat })
        // Home: the run floats, mine in the row.
        val home = store.update(view(talk, 2_200), open("testbot").with(FrontEvent.AppFront(false)), 2_200)
        assertEquals(group, home.bar?.chat)
        assertEquals(listOf("$group|"), home.row.map { it.key })
        assertTrue(home.bar!!.mine!!.handsFree)
    }

    @Test
    fun theBarStaysAfterAHandsFreeCallUntilSwipedOrItsChatOpens() {
        val call = TalkUiState(talking = mapOf("testbot" to listOf(bot("b1", 1_000, handsFree = true))), callSince = mapOf("testbot" to 1_000L))
        val store = FloatingStore(barShown = true)
        assertTrue(store.update(view(call, 2_000), Front(), 2_000).bar!!.live)
        val over = store.update(view(TalkUiState(), 9_000), Front(), 9_000)
        assertEquals("testbot", over.bar?.chat, "the bar stays for a reply")
        assertTrue(over.barStays)
        assertTrue(over.row.isEmpty())
        // It stays as things change elsewhere.
        assertTrue(store.update(view(TalkUiState(), 10_000), Front(), 10_000).barStays)
        // Swiped away: gone.
        store.swipedAway()
        assertNull(store.update(view(TalkUiState(), 11_000), Front(), 11_000).bar)
        // Again, and this time its chat opens: gone too.
        val again = FloatingStore(barShown = true)
        again.update(view(call, 2_000), Front(), 2_000)
        again.update(view(TalkUiState(), 9_000), Front(), 9_000)
        assertNull(again.update(view(TalkUiState(), 9_500), open("testbot"), 9_500).bar)
        assertNull(again.update(view(TalkUiState(), 9_600), inApp, 9_600).bar, "and doesn't come back after")
    }

    @Test
    fun comingToTheFrontPutsAwayWhatOnlyStayed() {
        val store = FloatingStore(barShown = true)
        store.update(view(theyTalk, 2_000), Front(), 2_000)
        assertTrue(store.update(view(TalkUiState(), 3_000), Front(), 3_000).barStays)
        assertNull(store.update(view(TalkUiState(), 3_100), inApp, 3_100).bar, "the app came on screen")
        // Unless someone is live elsewhere: then the bar shows them, over the chat list.
        val other = FloatingStore(barShown = true)
        other.update(view(theyTalk, 2_000), Front(), 2_000)
        assertEquals("testbot", other.update(view(theyTalk, 2_100), inApp, 2_100).bar?.chat)
    }

    @Test
    fun aHungUpCallKeepsTheBarForAReply() {
        val call = TalkUiState(talking = mapOf("testbot" to listOf(bot("b1", 1_000, handsFree = true))), callSince = mapOf("testbot" to 1_000L))
        val store = FloatingStore(barShown = true)
        store.update(view(call, 2_000), Front(), 2_000)
        val ended = TalkUiState(hungUp = mapOf("testbot" to HungUp("testbot", 8_000)))
        assertNotNull(store.update(view(ended, 8_100), Front(), 8_100).bar)
        assertTrue(store.view.barStays)
        assertNull(store.view.ended, "I only listened: no call-ended pill (CallEndedTest)")
    }

    @Test
    fun twoChatsLiveShowFacesInTheOrderTheyStartedAndATapChooses() {
        val two = TalkUiState(talking = mapOf("testbot" to listOf(bot("b1", 1_000)), group to listOf(bot("g1", 2_000, user = "testbot2"))))
        val store = FloatingStore(barShown = true)
        val v = store.update(view(two, 3_000), Front(), 3_000)
        assertEquals(listOf("testbot", group), v.bar!!.faces)
        assertEquals(group, v.bar!!.chat, "the latest to start")
        assertEquals(listOf("testbot|testbot.1", "$group|testbot2.1"), v.row.map { it.key })
        store.tap("testbot")
        assertEquals("testbot", store.update(view(two, 3_100), Front(), 3_100).bar!!.chat)
        // A renewal in the group (a new push, a moment later) moves nothing.
        val renewed = TalkUiState(talking = mapOf("testbot" to listOf(bot("b1", 1_000)), group to listOf(bot("g2", 3_200, user = "testbot2"))))
        assertEquals(listOf("testbot", group), store.update(view(renewed, 3_300), Front(), 3_300).bar!!.faces)
    }

    @Test
    fun theFloatingChatsChatShowsInTheRowWithoutABar() {
        val store = FloatingStore(barShown = true)
        val v = store.update(view(theyTalk, 2_000), Front(shown = mapOf(Surface.FLOATING_CHAT to "testbot")), 2_000)
        assertNull(v.bar, "the floating chat has its own buttons")
        assertEquals("testbot", v.rowChat)
        assertEquals(listOf("testbot|testbot.1"), v.row.map { it.key })
        // It closes while they still talk: the bar for them from here on.
        assertEquals("testbot", store.update(view(theyTalk, 2_100), Front(), 2_100).bar?.chat)
    }

    @Test
    fun fullScreenLeftWithNothingLiveBringsTheBarBack() {
        val store = FloatingStore(barShown = true)
        val full = Front(appOn = true, shown = mapOf(Surface.FULL_SCREEN to "testbot"))
        assertFalse(store.update(view(TalkUiState(), 1_000), full, 1_000).showing)
        val home = store.update(view(TalkUiState(), 1_100), Front(), 1_100)
        assertEquals("testbot", home.bar?.chat)
        assertTrue(home.barStays)
    }

    @Test
    fun aSwipedAwayChatComesBackWithItsNextPush() {
        val store = FloatingStore(barShown = true)
        store.update(view(theyTalk, 2_000), Front(), 2_000)
        store.swipedAway()
        assertFalse(store.update(view(theyTalk, 2_100), Front(), 2_100).showing, "away while that push goes on")
        assertFalse(store.update(view(TalkUiState(), 3_000), Front(), 3_000).showing)
        val next = TalkUiState(talking = mapOf("testbot" to listOf(bot("b2", 4_000))))
        assertEquals("testbot", store.update(view(next, 4_100), Front(), 4_100).bar?.chat)
    }

    @Test
    fun theFrontsChatInFrontIsTheChatElseTheTalkTabsWhileTheAppIsInFront() {
        val f = Front().with(FrontEvent.Showing(Surface.TALK_TAB, "a")).with(FrontEvent.AppFront(true))
        assertEquals("a", f.chatInFront)
        assertEquals("a", f.chatScreen, "the Talk tab has its chat's live row and buttons too")
        val chat = f.with(FrontEvent.Showing(Surface.CHAT, "b"))
        assertEquals("b", chat.chatInFront)
        assertEquals("b", chat.chatScreen)
        assertTrue(chat.onScreen("b") && !chat.onScreen("a"))
        assertNull(chat.with(FrontEvent.AppFront(false)).chatInFront)
        assertEquals("a", chat.with(FrontEvent.Showing(Surface.CHAT, null)).chatScreen, "back on the Talk tab")
        assertNull(f.with(FrontEvent.Showing(Surface.TALK_TAB, null)).chatScreen, "another tab")
    }

    @Test
    fun nothingFloatsOverTheTalkTabForAnyChatAndLeavingItBringsTheBarBack() {
        // 2026-11-30, hen picked "A": the Talk tab draws its chosen chat's live row at its bottom, the other chats as
        // small pills in it (OtherChatPills.inChat), so the floating bar shows over it for no chat.
        val talk = TalkUiState(
            talking = mapOf("testbot" to listOf(bot("b1", 1_000)), group to listOf(bot("g1", 1_500, user = "testbot2"))),
        )
        val tab = Front(appOn = true, shown = mapOf(Surface.TALK_TAB to "testbot"))
        val store = FloatingStore(barShown = true)
        assertEquals(setOf("testbot", group), store.update(view(talk, 2_000), inApp, 2_000).row.map { it.chat }.toSet(), "on the chat list both float")
        val onTab = store.update(view(talk, 2_100), tab, 2_100)
        assertFalse(onTab.showing, "nothing over the Talk tab: not its chat, not the group")
        assertEquals(listOf(group), OtherChatPills.inChat(view(talk, 2_100), "testbot").map { it.chat }, "the group is a small pill in its row")
        // Its chosen chat changes: still nothing.
        assertFalse(store.update(view(talk, 2_200), Front(appOn = true, shown = mapOf(Surface.TALK_TAB to group)), 2_200).showing)
        // Another tab (the Talk tab says it shows nothing): the bar comes back for whoever is live.
        val chats = store.update(view(talk, 2_300), tab.with(FrontEvent.Showing(Surface.TALK_TAB, null)), 2_300)
        assertNotNull(chats.bar)
        assertEquals(setOf("testbot", group), chats.row.map { it.chat }.toSet())
        // Home with the Talk tab still the app's last screen: they float too.
        store.update(view(talk, 2_400), tab, 2_400)
        val home = store.update(view(talk, 2_500), tab.with(FrontEvent.AppFront(false)), 2_500)
        assertEquals(setOf("testbot", group), home.row.map { it.chat }.toSet())
        // Back to the Talk tab while they are still live (Talk, Chats, Talk; 2026-11-30, the coordinator's testbot run):
        // nothing floats again, not even for a moment.
        val talkAgain = FloatingStore(barShown = true)
        assertFalse(talkAgain.update(view(talk, 3_000), tab, 3_000).showing)
        val onChats = talkAgain.update(view(talk, 3_100), tab.with(FrontEvent.Showing(Surface.TALK_TAB, null)), 3_100)
        assertNotNull(onChats.bar, "on Chats the bar is back")
        val backOnTab = talkAgain.update(view(talk, 3_200), tab, 3_200)
        assertFalse(backOnTab.showing, "back on the Talk tab: no bar, no row")
        assertFalse(backOnTab.barStays)
        // Still live a moment later, and its chosen chat changing straight to another (no "nothing" between): nothing.
        assertFalse(talkAgain.update(view(talk, 4_000), tab, 4_000).showing)
        assertFalse(talkAgain.update(view(talk, 4_100), tab.with(FrontEvent.Showing(Surface.TALK_TAB, group)), 4_100).showing)
        // Nothing live when the tab is left: nothing comes back.
        val quiet = FloatingStore(barShown = true)
        quiet.update(view(talk, 2_000), tab, 2_000)
        assertFalse(quiet.update(view(TalkUiState(), 9_000), tab.with(FrontEvent.Showing(Surface.TALK_TAB, null)), 9_000).showing)
    }

    // The old bar's card of voice pills (the lock view, a ringing call, the bottom dock).
    @Test
    fun voiceOnlyIsTheCardOfPillsAndAVideoIsNoCard() {
        val voice = FloatingStore(barShown = true).update(view(theyTalk, 2_000), Front(), 2_000).card
        assertNotNull(voice)
        assertEquals(listOf("testbot|testbot.1"), voice.pills.map { it.key })
        val video = LiveView.of(theyTalk, LiveInputs(me, 2_000, setOf("testbot.1")))
        assertNull(FloatingStore(barShown = true).update(video, Front(), 2_000).card)
        // Nothing live, the bar only staying for a reply: no card.
        val store = FloatingStore(barShown = true)
        store.update(view(theyTalk, 2_000), Front(), 2_000)
        assertNull(store.update(view(TalkUiState(), 9_000), Front(), 9_000).card)
    }

    @Test
    fun leavingTheirOpenChatInARenewalsGapShowsTheBar() {
        // 2026-11-30, hen: their hands-free run was handed back to the chat as it opened ("back in the chat: the
        // floating window goes"); going home while they were still hands-free showed no bar. The app left between two
        // of their pushes: nobody live that moment, and nothing to stay for, the chat having been open.
        val call = TalkUiState(talking = mapOf("testbot" to listOf(bot("b1", 1_000, handsFree = true))), callSince = mapOf("testbot" to 1_000L))
        val store = FloatingStore(barShown = true)
        assertEquals("testbot", store.update(view(call, 2_000), Front(), 2_000).bar?.chat, "home: their bar")
        assertFalse(store.update(view(call, 3_000), open("testbot"), 3_000).showing, "back in the chat: it goes")
        // A renewal's gap: their push ended, the next not yet come; the call goes on (callSince kept for the grace).
        val gap = TalkUiState(callSince = mapOf("testbot" to 1_000L))
        assertFalse(store.update(view(gap, 4_000), open("testbot"), 4_000).showing, "still in the chat")
        val home = store.update(view(gap, 4_100), open("testbot").with(FrontEvent.AppFront(false)), 4_100)
        assertEquals("testbot", home.bar?.chat, "home in the gap: the bar for their call")
        // Their next push: live on it.
        val next = TalkUiState(talking = mapOf("testbot" to listOf(bot("b2", 4_300, handsFree = true))), callSince = mapOf("testbot" to 1_000L))
        val live = store.update(view(next, 4_400), open("testbot").with(FrontEvent.AppFront(false)), 4_400)
        assertEquals("testbot", live.bar?.theirs?.user)
        assertFalse(live.barStays)
        // Still nothing over the open chat, or over another one, in a gap.
        assertNull(FloatingStore(barShown = true).update(view(gap, 5_000), open("testbot"), 5_000).bar)
        assertNull(FloatingStore(barShown = true).update(view(gap, 5_000), open("testbot2"), 5_000).bar)
    }

    @Test
    fun leavingAfterMyHandsFreeStoppedShowsNoBar() {
        // 2026-12-01, hen: "when ending call and exit the app, the floating window appears, it shouldn't": the call time
        // ended at my Stop (CallStarts), so leaving two seconds later has nothing to stay for.
        val calls = com.chencohen.ptt.talk.CallStarts()
        val running = calls.update(emptyMap(), mapOf("testbot" to 1_000L), emptyMap(), now = 1_000)
        assertEquals(mapOf("testbot" to 1_000L), running)
        val stopped = calls.update(emptyMap(), emptyMap(), emptyMap(), now = 3_000)
        val store = FloatingStore(barShown = true)
        assertNull(store.update(view(TalkUiState(callSince = stopped), 4_000), open("testbot").with(FrontEvent.AppFront(false)), 4_000).bar)
    }

    @Test
    fun aCallSwipedAwayStaysAwayThroughItsRenewalsGaps() {
        val call = TalkUiState(talking = mapOf("testbot" to listOf(bot("b1", 1_000, handsFree = true))), callSince = mapOf("testbot" to 1_000L))
        val store = FloatingStore(barShown = true)
        store.update(view(call, 2_000), Front(), 2_000)
        store.swipedAway()
        assertNull(store.update(view(call, 2_100), Front(), 2_100).bar)
        val gap = TalkUiState(callSince = mapOf("testbot" to 1_000L))
        assertNull(store.update(view(gap, 3_000), Front(), 3_000).bar, "a gap isn't the end of its run")
        val next = TalkUiState(talking = mapOf("testbot" to listOf(bot("b2", 3_200, handsFree = true))), callSince = mapOf("testbot" to 1_000L))
        assertNull(store.update(view(next, 3_300), Front(), 3_300).bar, "its renewal isn't a new push")
        // The call over, their next push brings it back.
        assertNull(store.update(view(TalkUiState(), 20_000), Front(), 20_000).bar)
        assertEquals("testbot", store.update(view(theyTalk.copy(talking = mapOf("testbot" to listOf(bot("b3", 21_000)))), 21_100), Front(), 21_100).bar?.chat)
    }

    @Test
    fun aChatSwipedAwayFloatsAgainAfterItWasOpenedAndIGoHandsFreeThere() {
        // 2026-11-30, hen's phone: hands-free, left, Stop on the bar, swiped it away, back in the chat within the call's
        // 5 s grace, hands-free again, left: no bar, as the chat never left "away". Opening it ends being away.
        fun mine(since: Long) = TalkUiState(
            runs = mapOf("testbot" to MyRun("testbot", PushState.LIVE, PushMode.HANDS_FREE_VOICE, false, since, since, false)),
            myHandsFreeSince = mapOf("testbot" to since),
            callSince = mapOf("testbot" to 1_000L),
        )
        val store = FloatingStore(barShown = true)
        assertEquals("testbot", store.update(view(mine(1_000), 2_000), Front(), 2_000).bar?.chat)
        val grace = TalkUiState(callSince = mapOf("testbot" to 1_000L))
        assertTrue(store.update(view(grace, 3_000), Front(), 3_000).barStays)
        store.swipedAway()
        assertNull(store.update(view(grace, 3_100), Front(), 3_100).bar)
        assertFalse(store.update(view(mine(4_000), 4_500), open("testbot"), 4_500).showing)
        val home = store.update(view(mine(4_000), 5_000), open("testbot").with(FrontEvent.AppFront(false)), 5_000)
        assertEquals("testbot", home.bar?.chat)
        assertTrue(home.bar!!.mine!!.handsFree)
    }

    @Test
    fun theAppInFrontWithAHandsFreeCallFloatsNothing() {
        // 2026-12-09: the call at the top of the app's screens draws it; the floating bar stayed over the Talk screen.
        val call = TalkUiState(talking = mapOf("testbot" to listOf(bot("b1", 1_000, handsFree = true))))
        val store = FloatingStore(barShown = true)
        assertFalse(store.update(view(call, 2_000), inApp, 2_000).showing)
        // A push only, off screen, still floats over the app's other pages.
        assertTrue(FloatingStore(barShown = true).update(view(theyTalk, 2_000), inApp, 2_000).showing)
        assertTrue(store.update(view(call, 2_100), Front(), 2_100).showing, "the app left: it floats")
    }

    // ---- Without the bar (2026-12-19, hen chose "C, no bar" of docs/screens/mocks/floating-bar-rethink) ----

    @Test
    fun aTapOnTheCallOverOtherAppsOpensTheDrawerWithNoBar() {
        assertEquals(CallTap.DRAWER, FloatingView.callTap(barShown = false, lockView = false))
        assertEquals(CallTap.FULL_SCREEN, FloatingView.callTap(barShown = true, lockView = false))
        assertEquals(CallTap.TOUCH, FloatingView.callTap(barShown = false, lockView = true))
        assertEquals(CallTap.TOUCH, FloatingView.callTap(barShown = true, lockView = true))
        // As shipped: no bar, so the drawer.
        assertEquals(CallTap.DRAWER, FloatingView.callTap(lockView = false))
    }

    @Test
    fun theBarIsOffOverOtherAppsAndTheRowDrawsTheirPill() {
        assertFalse(FloatingView.BAR_SHOWN, "hen chose C: no bar")
        val store = FloatingStore()
        val left = store.update(view(theyTalk, 2_000), Front(), 2_000)
        assertNull(left.bar)
        assertNull(left.merged)
        assertNull(left.card)
        assertFalse(left.barStays)
        assertEquals(listOf("testbot|testbot.1"), left.row.map { it.key })
        assertEquals("testbot", left.rowChat, "the row's own chat: the newest to start")
        // The lock view keeps its bar (Dismiss, Push, Hang up).
        assertEquals("testbot", FloatingStore().update(view(theyTalk, 2_000), Front(lockView = true), 2_000).bar?.chat)
    }

    @Test
    fun afterTheirVoiceAChipForTenSecondsThenNothing() {
        val store = FloatingStore()
        store.update(view(theyTalk, 2_000), Front(), 2_000)
        val after = store.update(view(TalkUiState(), 4_000), Front(), 4_000)
        assertNull(after.bar)
        assertTrue(after.row.isEmpty())
        assertEquals(ChipItem("testbot", "testbot", 4_000), after.chip)
        assertEquals("testbot", after.rowChat, "the chip's chat")
        assertTrue(after.showing)
        assertNotNull(store.update(view(TalkUiState(), 13_999), Front(), 13_999).chip)
        val gone = store.update(view(TalkUiState(), 14_000), Front(), 14_000)
        assertNull(gone.chip)
        assertFalse(gone.showing)
    }

    @Test
    fun theChipGoesWithASwipeTheDrawerOrTheChatOpened() {
        fun chipped(): FloatingStore = FloatingStore().also {
            it.update(view(theyTalk, 2_000), Front(), 2_000)
            assertNotNull(it.update(view(TalkUiState(), 3_000), Front(), 3_000).chip)
        }
        val swiped = chipped()
        swiped.chipAway()
        assertNull(swiped.update(view(TalkUiState(), 3_100), Front(), 3_100).chip)
        val drawer = chipped()
        assertNull(drawer.update(view(TalkUiState(), 3_100), Front(shown = mapOf(Surface.FLOATING_CHAT to "testbot")), 3_100).chip)
        val opened = chipped()
        assertNull(opened.update(view(TalkUiState(), 3_100), open("testbot"), 3_100).chip)
        // Their row swiped up while they talk: no chip after their voice either.
        val away = FloatingStore()
        away.update(view(theyTalk, 2_000), Front(), 2_000)
        away.swipedAway()
        assertNull(away.update(view(TalkUiState(), 3_000), Front(), 3_000).chip)
    }

    @Test
    fun silencedTheirPillStaysWithSilenceLit() {
        val muted = theyTalk.copy(dismissed = mapOf("testbot" to 300_000L))
        val store = FloatingStore()
        store.update(view(theyTalk, 2_000), Front(), 2_000)
        val still = store.update(view(muted, 2_100), Front(), 2_100)
        assertEquals(listOf("testbot|testbot.1"), still.row.map { it.key }, "the pill stays")
        assertTrue(still.row.single().silenced)
        assertNull(still.chip)
        // With the bar, a silenced talker is not in the row (the bar stayed for it instead).
        assertTrue(FloatingStore(barShown = true).update(view(muted, 2_100), Front(), 2_100).row.isEmpty())
    }

    @Test
    fun theDrawersChatIsTheRowsOwnAndACallIsKeptThroughItsGaps() {
        val drawer = Front(shown = mapOf(Surface.FLOATING_CHAT to "testbot"))
        val inDrawer = FloatingStore().update(view(theyTalk, 2_000), drawer, 2_000)
        assertEquals("testbot", inDrawer.rowChat)
        assertEquals(listOf("testbot|testbot.1"), inDrawer.row.map { it.key })
        val call = TalkUiState(talking = mapOf("testbot" to listOf(bot("b1", 1_000, handsFree = true))), callSince = mapOf("testbot" to 1_000L))
        val store = FloatingStore()
        assertEquals(listOf("testbot"), store.update(view(call, 2_000), Front(), 2_000).calls)
        val gap = store.update(view(TalkUiState(callSince = mapOf("testbot" to 1_000L)), 3_000), Front(), 3_000)
        assertEquals(listOf("testbot"), gap.calls, "the call's pill keeps it through a renewal's gap")
        assertNull(gap.chip, "a call is the call's pill, no chip")
        assertTrue(store.update(view(call, 3_500), open("testbot"), 3_500).calls.isEmpty(), "its chat on screen draws it")
    }

    @Test
    fun theirHandsFreeEndedLeavesTheChipOnceTheCallIsOver() {
        val since = mapOf("testbot" to 1_000L)
        val store = FloatingStore()
        store.update(view(TalkUiState(talking = mapOf("testbot" to listOf(bot("b1", 1_000, handsFree = true))), callSince = since), 2_000), Front(), 2_000)
        assertNull(store.update(view(TalkUiState(callSince = since), 3_000), Front(), 3_000).chip, "maybe only a renewal's gap")
        val over = store.update(view(TalkUiState(), 9_000), Front(), 9_000).chip
        assertEquals(9_000L, over?.since, "its ten seconds start once the call is over")
    }

    @Test
    fun theirHandsFreeStoppedIsTheChipAtOnce() {
        // The emulator check of 2026-12-22: the pill went for the call's 5 s of grace, then came back as the chip.
        val since = mapOf("testbot" to 1_000L)
        val store = FloatingStore()
        store.update(view(TalkUiState(talking = mapOf("testbot" to listOf(bot("b1", 1_000, handsFree = true))), callSince = since), 2_000), Front(), 2_000)
        val said = TalkUiState(callSince = since, stoppedAt = mapOf("testbot" to mapOf("testbot" to 3_000L)))
        assertEquals(3_000L, store.update(view(said, 3_000), Front(), 3_000).chip?.since)
        assertEquals(3_000L, store.update(view(TalkUiState(), 8_000), Front(), 8_000).chip?.since, "the call's end after it starts nothing anew")
    }

    @Test
    fun lookedAtTwiceForOneEndTheChipIsTheSame() {
        // The call's pill looks as the talk state changes, the window's own step a moment later (2026-12-28).
        val store = FloatingStore()
        store.update(view(theyTalk, 2_000), Front(), 2_000)
        assertEquals(3_000L, store.update(view(TalkUiState(), 3_000), Front(), 3_000).chip?.since)
        assertEquals(3_000L, store.update(view(TalkUiState(), 3_040), Front(), 3_040).chip?.since)
        assertNull(store.update(view(TalkUiState(), 13_000), Front(), 13_000).chip)
    }

    @Test
    fun noChipAfterAHangUp() {
        val store = FloatingStore()
        store.update(view(theyTalk, 2_000), Front(), 2_000)
        val hung = TalkUiState(hungUp = mapOf("testbot" to HungUp("", 3_000, wasLive = true)))
        assertNull(store.update(view(hung, 3_000), Front(), 3_000).chip)
    }
}
