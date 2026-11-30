package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.ApiException
import com.chencohen.ptt.messaging.Content
import com.chencohen.ptt.messaging.LiveToken
import com.chencohen.ptt.messaging.TalkKeyContent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LiveTalkTest {
    private class FakeTransport : TalkTransport {
        val joins = mutableListOf<Pair<String, Int>>()
        val keys = mutableMapOf<String, Pair<ByteArray, Int>>()
        var leaves = 0
        var talking = false
        val heard = mutableSetOf<String>()
        val silenced = mutableListOf<String>()
        var joinWorks = true
        var stale = false
        override fun stale() = stale
        override var listener: TalkTransportListener? = null
        override val capture: TalkCapture = object : TalkCapture {
            override fun start(onPacket: (ByteArray) -> Unit) = true
            override fun stop() {}
        }

        override suspend fun join(url: String, token: String, identity: String, ownKey: ByteArray, ownIndex: Int): Boolean {
            joins += url to ownIndex
            return joinWorks
        }

        override fun leave() { leaves++ }
        override fun setKey(identity: String, key: ByteArray, index: Int) { keys[identity] = key to index }
        override suspend fun setTalking(on: Boolean) {
            if (on && onlyListening) publishedListening = true
            talking = on && micThere && !onlyListening
        }
        /** Demoted to a room only listened in (LiveTalk's reconciler), and whether anything was published there then. */
        var onlyListening = false
        var publishedListening = false
        override suspend fun listenOnly(on: Boolean) {
            onlyListening = on
            if (on) talking = false
        }
        /** The room has this phone's microphone track (published, muted until a press). */
        var micThere = true
        override val micReady get() = micThere
        override val talkingLive get() = talking
        override fun hears(identity: String) = identity in heard
        override fun silence(identity: String) { silenced += identity }
        val unsilenced = mutableListOf<String>()
        override fun unsilence(identity: String) { unsilenced += identity }
    }

    private class Setup(val scope: TestScope, liveOn: Boolean = true) {
        val transport = FakeTransport()
        /** The next asks whether the server has live talk fail (offline). */
        var availableFails = 0
        val sent = mutableListOf<Pair<String, Content>>()
        val tokenAsks = mutableListOf<Pair<String?, String?>>()
        val live = LiveTalk(
            scope = scope.backgroundScope,
            tokens = { peer, group ->
                tokenAsks += peer to group
                if (!liveOn) throw ApiException("LIVE_OFF", "no")
                LiveToken("t", "u-x", "hen.1", "/rtc", "")
            },
            available = {
                if (availableFails > 0) {
                    availableFails--
                    throw ApiException("NETWORK", "unreachable")
                }
                liveOn
            },
            serverUrl = { "https://192.168.50.2:56400/query" },
            sendContent = { chat, content, _ -> sent += chat to content },
            now = { scope.testScheduler.currentTime },
            random = Random(1),
        ).also { it.transport = transport }
    }

    @Test
    fun noTalkRoomIsJoinedDuringACall() = runTest {
        // Refactor step 6, P9: show, warm and a push of theirs had no call check, so the talk room was joined again
        // under a call. While a call of Calls' carries the media, the plan joins nothing; when it ends, as before.
        val s = Setup(this)
        var call = true
        s.live.phoneCall = { call }
        s.live.show("testbot")
        s.live.warm("sharon")
        runCurrent()
        assertTrue(s.transport.joins.isEmpty(), "nothing joined under the call")
        assertNull(s.live.state.value.room)
        call = false
        s.live.replan()
        runCurrent()
        assertEquals("testbot", s.live.state.value.room, "the chat on screen's room once the call is over")
    }

    @Test
    fun aRoomJoinedAsCallAudioInTheBackgroundIsJoinedAgainWhenItsChatComesOnScreen() = runTest {
        val s = Setup(this)
        s.live.warm("testbot")
        runCurrent()
        assertEquals(1, s.transport.joins.size)
        // The app opened: media may play now, the room's call audio is stale.
        s.transport.stale = true
        s.live.show("testbot")
        runCurrent()
        assertEquals(2, s.transport.joins.size, "joined again, as media")
        assertEquals(1, s.transport.leaves)
        assertEquals("testbot", s.live.state.value.room)
        // Not stale: showing it again keeps the room.
        s.transport.stale = false
        s.live.show(null)
        s.live.show("testbot")
        runCurrent()
        assertEquals(2, s.transport.joins.size)
    }

    @Test
    fun aMutedChatsRoomIsLeftEvenWithTheFloatingPushShowingAndNotJoinedAgainForThem() = runTest {
        // 2026-11-29, hen muted Sharon from the floating bar: the room stayed (its Push showed there) and was joined again
        // for her pushes, so none of them was kept.
        val s = Setup(this)
        var muted = false
        s.live.held = { muted }
        s.live.warm("sharon")
        s.live.pushShowing("sharon")
        runCurrent()
        assertEquals("sharon", s.live.state.value.room)
        muted = true
        s.live.holdOff("sharon")
        runCurrent()
        assertNull(s.live.state.value.room)
        assertEquals(1, s.transport.leaves)
        // Her pushes, a warm-up, nothing joins it again while she is muted.
        s.live.burst("sharon", "sharon")
        s.live.warm("sharon")
        runCurrent()
        assertEquals(1, s.transport.joins.size)
        assertNull(s.live.state.value.room)
        // A press of mine does (it goes out to her as any push).
        s.live.burst("sharon", null)
        runCurrent()
        assertEquals(2, s.transport.joins.size)
        assertEquals("sharon", s.live.state.value.room)
        // The mute over, her pushes join it again.
        s.live.hangUp("sharon")
        runCurrent()
        muted = false
        s.live.burst("sharon", "sharon")
        runCurrent()
        assertEquals(3, s.transport.joins.size)
    }

    @Test
    fun hangUpLeavesTheRoomThoughItsPushShows() = runTest {
        val s = Setup(this)
        s.live.warm("sharon")
        s.live.pushShowing("sharon")
        runCurrent()
        s.live.hangUp("sharon")
        runCurrent()
        assertNull(s.live.state.value.room)
        assertEquals(1, s.transport.leaves)
    }

    @Test
    fun anotherChatTalkingWhileInARoomIsHeardThroughItsOwnRoomOnlyListeningAndLeftAfter() = runTest {
        // 2026-11-29, hen: two chats talking to me at once, the second "isn't seconds late".
        val s = Setup(this)
        val second = mutableListOf<FakeTransport>()
        s.live.listenTransport = { FakeTransport().also { second += it } }
        s.live.show("sharon")
        runCurrent()
        assertEquals("sharon", s.live.state.value.room)
        // Dana talks meanwhile: her room is joined beside Sharon's, Sharon's kept.
        s.live.burst("dana", "dana")
        runCurrent()
        assertEquals("sharon", s.live.state.value.room, "the room this phone is in stays")
        assertEquals(setOf("dana"), s.live.listeningIn)
        assertEquals(1, second.single().joins.size)
        assertTrue(s.live.inRoom("dana"))
        assertEquals(0, s.transport.leaves)
        // Only listening: no key of mine sent there (the first room's key went to Sharon only).
        assertTrue(s.sent.all { it.first == "sharon" })
        // Her voice is heard and silenced there, not in Sharon's room.
        second.single().heard += "dana.1"
        assertTrue(s.live.hearsLive("dana", "dana.1"))
        s.live.silence("dana", "dana.1")
        assertEquals(listOf("dana.1"), second.single().silenced)
        assertTrue(s.transport.silenced.isEmpty())
        // Her push ends: the room goes a while later, unless she talks again.
        s.live.stopListening("dana")
        advanceTimeBy(LiveTalk.LISTEN_LINGER / 2)
        s.live.burst("dana", "dana")
        advanceTimeBy(LiveTalk.LISTEN_LINGER)
        assertEquals(setOf("dana"), s.live.listeningIn, "kept: she talked again")
        s.live.stopListening("dana")
        advanceTimeBy(LiveTalk.LISTEN_LINGER + 100)
        assertTrue(s.live.listeningIn.isEmpty())
        assertEquals(1, second.single().leaves)
        assertEquals("sharon", s.live.state.value.room)
    }

    @Test
    fun anotherChatOnScreenWhileMyPushIsLiveElsewhereIsOnlyListenedInAndTheRoomStays() = runTest {
        // 2026-11-30: hands-free in a group, another chat opened: the group's room was left and the run ended there.
        val s = Setup(this)
        val second = mutableListOf<FakeTransport>()
        s.live.listenTransport = { FakeTransport().also { second += it } }
        var mine: String? = null
        s.live.mineIn = { mine }
        s.live.show("#bots")
        runCurrent()
        mine = "#bots"
        s.live.show("dana")
        runCurrent()
        assertEquals("#bots", s.live.state.value.room, "the room my push is live in stays")
        assertEquals(0, s.transport.leaves)
        assertEquals(setOf("dana"), s.live.listeningIn)
        // A press of mine there moves the room (my run is in dana now): dana's room, only listened in, becomes Main
        // without a new join, and #bots (nothing live there, nothing of mine paused) is left.
        mine = "dana"
        s.live.burst("dana", null)
        runCurrent()
        assertEquals("dana", s.live.state.value.room)
        assertTrue(s.live.listeningIn.isEmpty())
        assertEquals(1, second.single().joins.size, "promoted, not joined again")
        assertEquals(1, s.transport.leaves)
    }

    @Test
    fun theMainRoomMovingToMyPushKeepsTheOtherTalkersRoomJoinedAndHeard() = runTest {
        // 2026-11-30, hen's S25: testbot2 hands-free to me, then I pushed in testbot's chat. The main room moved and
        // testbot2's was left; nothing of testbot2 was heard until their next renewal, ~20 s later (P7).
        val s = Setup(this)
        val second = mutableListOf<FakeTransport>()
        s.live.listenTransport = { FakeTransport().also { second += it } }
        var mine: String? = null
        s.live.mineIn = { mine }
        s.live.burst("testbot2", "testbot2")
        runCurrent()
        assertEquals("testbot2", s.live.state.value.room)
        s.transport.heard += "testbot2.1"
        // My push in testbot's chat.
        mine = "testbot"
        s.live.burst("testbot", null)
        runCurrent()
        assertEquals("testbot", s.live.state.value.room)
        assertEquals(setOf("testbot2"), s.live.listeningIn)
        assertEquals(0, s.transport.leaves, "testbot2's room is never left")
        assertEquals(1, s.transport.joins.size, "nor joined again")
        assertTrue(s.transport.onlyListening)
        assertTrue(s.live.hearsLive("testbot2", "testbot2.1"), "still heard")
        // My voice goes to testbot's room only; nothing is published where I only listen.
        assertTrue(s.live.talking("testbot", true))
        assertTrue(second.single().talking)
        assertFalse(s.live.talking("testbot2", true))
        assertFalse(s.transport.talking)
        assertFalse(s.transport.publishedListening)
        s.live.talking("testbot", false)
        // testbot2's push ends: its room goes after the linger, as any room only listened in.
        s.live.stopListening("testbot2")
        advanceTimeBy(LiveTalk.LISTEN_LINGER + 100)
        assertTrue(s.live.listeningIn.isEmpty())
        assertEquals(1, s.transport.leaves)
        assertEquals("testbot", s.live.state.value.room)
    }

    @Test
    fun aPausedRunsRoomStaysListeningAndIsMainAgainWithoutAJoinWhenItResumes() = runTest {
        // hen, 2026-11-30: hands-free in A, a push in B pauses A; A's room stays joined listen-only, then A resumes.
        val s = Setup(this)
        val second = mutableListOf<FakeTransport>()
        s.live.listenTransport = { FakeTransport().also { second += it } }
        var mine: String? = "#bots"
        var paused = emptyList<String>()
        s.live.mineIn = { mine }
        s.live.pausedIn = { paused }
        s.live.burst("#bots", null)
        runCurrent()
        assertEquals("#bots", s.live.state.value.room)
        val keysSent = s.sent.count { it.first == "#bots" }
        // The push in dana's chat: #bots paused.
        paused = listOf("#bots")
        mine = "dana"
        s.live.replan()
        runCurrent()
        assertEquals("dana", s.live.state.value.room)
        assertEquals(setOf("#bots"), s.live.listeningIn)
        assertEquals(0, s.transport.leaves)
        assertTrue(s.transport.onlyListening)
        // Long after any linger: kept while paused.
        advanceTimeBy(LiveTalk.STAY_AFTER_BURST * 3)
        assertEquals(setOf("#bots"), s.live.listeningIn)
        // dana's push ends, #bots resumes: its room is Main again, the same transport, no join; dana's is left.
        paused = emptyList()
        mine = "#bots"
        s.live.replan()
        runCurrent()
        assertEquals("#bots", s.live.state.value.room)
        assertEquals(1, s.transport.joins.size, "no join again")
        assertEquals(0, s.transport.leaves)
        assertFalse(s.transport.onlyListening)
        assertEquals(1, second.single().leaves)
        assertTrue(s.live.listeningIn.isEmpty())
        assertTrue(s.live.captureFor("#bots") != null, "a press goes live there by an unmute")
        assertTrue(s.live.talking("#bots", true))
        assertEquals(keysSent + 1, s.sent.count { it.first == "#bots" }, "its key told again")
    }

    @Test
    fun withOneRoomThePausedChatIsLeftAndJoinedAgainOnResume() = runTest {
        // iOS: one room; the second chat goes by its clips, as before.
        val s = Setup(this)
        var mine: String? = "a"
        var paused = emptyList<String>()
        s.live.mineIn = { mine }
        s.live.pausedIn = { paused }
        s.live.burst("a", null)
        runCurrent()
        paused = listOf("a")
        mine = "b"
        s.live.replan()
        runCurrent()
        assertEquals("b", s.live.state.value.room)
        assertTrue(s.live.listeningIn.isEmpty())
        assertEquals(1, s.transport.leaves)
        paused = emptyList()
        mine = "a"
        s.live.replan()
        runCurrent()
        assertEquals("a", s.live.state.value.room)
        assertEquals(3, s.transport.joins.size)
    }

    @Test
    fun aCallsRoomIsNeverDemotedOrLeftByThePlan() = runTest {
        val s = Setup(this)
        s.live.listenTransport = { FakeTransport() }
        var mine: String? = null
        s.live.mineIn = { mine }
        s.live.show("a")
        runCurrent()
        assertTrue(s.live.call("a", true, false))
        s.live.show("b")
        s.live.burst("c", "c")
        mine = "b"
        s.live.replan()
        s.live.hangUp("a")
        s.live.background()
        advanceTimeBy(LiveTalk.STAY_AFTER_BURST * 2)
        assertEquals("a", s.live.state.value.room)
        assertEquals(0, s.transport.leaves)
        assertFalse(s.transport.onlyListening)
    }

    @Test
    fun aMutedChatIsNeverListenedInAndAMuteLeavesItsListeningRoomAtOnce() = runTest {
        val s = Setup(this)
        val second = mutableListOf<FakeTransport>()
        s.live.listenTransport = { FakeTransport().also { second += it } }
        var muted = setOf<String>()
        s.live.held = { it in muted }
        s.live.show("sharon")
        runCurrent()
        s.live.burst("dana", "dana")
        runCurrent()
        assertEquals(setOf("dana"), s.live.listeningIn)
        muted = setOf("dana")
        s.live.holdOff("dana")
        runCurrent()
        assertTrue(s.live.listeningIn.isEmpty())
        assertEquals(1, second.single().leaves)
        s.live.burst("dana", "dana")
        runCurrent()
        assertEquals(1, second.size, "not joined again while muted")
        assertEquals("sharon", s.live.state.value.room)
    }

    @Test
    fun theChatOnScreenJoinsItsRoomAndSendsTheKey() = runTest {
        val s = Setup(this)
        s.live.show("sharon")
        runCurrent()
        assertEquals(listOf("wss://192.168.50.2:56400" to 1), s.transport.joins)
        assertEquals(listOf<Pair<String?, String?>>("sharon" to null), s.tokenAsks)
        assertEquals("sharon", s.live.state.value.room)
        val key = s.sent.single().second.talkKey!!
        assertEquals(LiveTalk.KEY_BYTES, key.key.size)
        assertEquals(1, key.index)
        // Someone joins later: they get the key too.
        s.transport.listener!!.joined("sharon.1")
        runCurrent()
        assertEquals(2, s.sent.size)
    }

    @Test
    fun aGroupAsksForItsGroupRoom() = runTest {
        val s = Setup(this)
        s.live.show("#abc")
        runCurrent()
        assertEquals(listOf<Pair<String?, String?>>(null to "abc"), s.tokenAsks)
    }

    @Test
    fun othersKeysAreSetAndKeptForTheNextRoom() = runTest {
        val s = Setup(this)
        s.live.takeKey("sharon.1", TalkKeyContent(ByteArray(32) { 7 }, 3))
        s.live.takeKey("bad.1", TalkKeyContent(ByteArray(5), 1))
        s.live.takeKey("bad.2", TalkKeyContent(ByteArray(32), LiveTalk.KEY_RING))
        assertEquals(setOf("sharon.1"), s.transport.keys.keys)
        s.transport.keys.clear()
        s.live.show("sharon")
        runCurrent()
        assertEquals(3, s.transport.keys["sharon.1"]!!.second)
    }

    @Test
    fun theRoomIsLeftAMinuteAfterTheLastBurstOnceOffScreen() = runTest {
        val s = Setup(this)
        s.live.show("sharon")
        runCurrent()
        s.live.show(null)
        s.live.burst("sharon", "sharon")
        advanceTimeBy(LiveTalk.STAY_AFTER_BURST - 1_000)
        runCurrent()
        assertEquals("sharon", s.live.state.value.room)
        advanceTimeBy(2_000)
        runCurrent()
        assertNull(s.live.state.value.room)
        assertEquals(1, s.transport.leaves)
    }

    @Test
    fun theKeyIndexGoesRoundInTheKeyRing() = runTest {
        val s = Setup(this)
        repeat(LiveTalk.KEY_RING + 1) { i ->
            s.live.show(if (i % 2 == 0) "a" else "b")
            runCurrent()
        }
        assertTrue(s.transport.joins.all { it.second in 0 until LiveTalk.KEY_RING })
        assertEquals(1, s.transport.joins.last().second)
    }

    @Test
    fun withoutLiveKitNothingIsJoined() = runTest {
        val s = Setup(this, liveOn = false)
        s.live.show("sharon")
        runCurrent()
        assertTrue(s.transport.joins.isEmpty())
        assertNull(s.live.captureFor("sharon"))
    }

    @Test
    fun hearingLiveAndTheMicrophoneOnlyInTheRoom() = runTest {
        val s = Setup(this)
        s.live.show("sharon")
        runCurrent()
        s.transport.heard += "sharon.1"
        assertTrue(s.live.hearsLive("sharon", "sharon.1"))
        assertFalse(s.live.hearsLive("other", "sharon.1"))
        s.live.talking("sharon", true)
        assertTrue(s.transport.talking)
        s.live.talking("other", false)
        assertTrue(s.transport.talking)
        s.live.silence("sharon", "sharon.1")
        assertEquals(listOf("sharon.1"), s.transport.silenced)
        assertTrue(s.live.captureFor("sharon") != null)
        assertNull(s.live.captureFor("other"))
    }

    @Test
    fun talkingAnswersWhetherTheVoiceReallyWentIntoTheRoom() = runTest {
        // 2026-11-27: a press shown live that went nowhere. Talk sends a press into the room only when this says yes.
        val s = Setup(this)
        assertFalse(s.live.talking("sharon", true), "not in the room: the press isn't live there")
        s.live.show("sharon")
        runCurrent()
        assertTrue(s.live.talking("sharon", true))
        assertTrue(s.live.sendingLive("sharon"))
        assertFalse(s.live.sendingLive("other"))
        assertFalse(s.live.talking("sharon", false), "off: not live")
        assertFalse(s.live.sendingLive("sharon"))
        // The room has no microphone track of this phone's (it couldn't be opened): not live either.
        s.transport.micThere = false
        assertFalse(s.live.talking("sharon", true))
        // Let go before the microphone was ready: it doesn't come on after the release.
        s.transport.micThere = true
        assertFalse(s.live.talking("sharon", true) { false })
        assertFalse(s.transport.talking)
    }

    @Test
    fun aFailedAskWhetherTheServerHasLiveTalkIsAskedAgain() = runTest {
        // Opening a chat while offline used to switch live talk off for the rest of the app's run.
        val s = Setup(this)
        s.availableFails = 1
        s.live.show("sharon")
        runCurrent()
        assertTrue(s.transport.joins.isEmpty())
        s.live.show(null)
        s.live.show("sharon")
        runCurrent()
        assertEquals(1, s.transport.joins.size, "asked again, and joined")
    }

    @Test
    fun aLostRoomIsToldSoAPressIntoItCanEnd() = runTest {
        val s = Setup(this)
        val lost = mutableListOf<String>()
        s.live.onLost = { lost += it }
        s.live.show("sharon")
        runCurrent()
        s.transport.listener!!.left()
        runCurrent()
        assertNull(s.live.state.value.room)
        assertEquals(listOf("sharon"), lost)
    }

    @Test
    fun aSilencedTalkerIsHeardAgainAtTheirNextBurst() = runTest {
        // 2026-11-27, hen: "audio not always working": silenced once (its clip played), every later push from them in
        // the room stayed silent.
        val s = Setup(this)
        s.live.show("testbot")
        runCurrent()
        s.live.silence("testbot", "testbot.1")
        assertEquals(listOf("testbot.1"), s.transport.silenced)
        s.live.unsilence("testbot", "testbot.1")
        assertEquals(listOf("testbot.1"), s.transport.unsilenced)
        // Not for another room's talker.
        s.live.unsilence("other", "testbot.1")
        assertEquals(1, s.transport.unsilenced.size)
    }

    @Test
    fun theLatencyIsFromTheBurstToItsLiveAudio() = runTest {
        val s = Setup(this)
        s.live.show("sharon")
        runCurrent()
        s.live.burst("sharon", "sharon")
        advanceTimeBy(240)
        s.transport.listener!!.liveAudio("sharon.1")
        runCurrent()
        assertEquals(240L, s.live.state.value.lastLatencyMs)
    }
}
