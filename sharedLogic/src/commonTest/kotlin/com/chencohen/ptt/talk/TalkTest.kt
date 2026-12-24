package com.chencohen.ptt.talk

import com.chencohen.ptt.talk.live.hearOf
import com.chencohen.ptt.crypto.DeviceAddress
import com.chencohen.ptt.discovery.KeptDiscovery
import com.chencohen.ptt.messaging.ClipKind
import com.chencohen.ptt.messaging.FakeCryptoEngine
import com.chencohen.ptt.messaging.FakeServer
import com.chencohen.ptt.messaging.MessageStatus
import com.chencohen.ptt.messaging.Messaging
import com.chencohen.ptt.messaging.MessagingController
import com.chencohen.ptt.talk.live.LockKind
import com.chencohen.ptt.talk.live.PushEvent
import com.chencohen.ptt.talk.live.TalkTarget
import com.chencohen.ptt.messaging.MessagingStore
import com.chencohen.ptt.relay.TalkEvent
import com.chencohen.ptt.settings.EnrolledDevice
import com.chencohen.ptt.settings.KeyValueStore
import com.chencohen.ptt.settings.PttSettings
import com.chencohen.ptt.store.MemoryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TalkTest {
    private fun packets(from: Int, count: Int) = (from until from + count).map { byteArrayOf(7, (it and 0xff).toByte(), (it shr 8).toByte()) }

    private suspend fun TestScope.paired(other: String = "dana"): Triple<FakeServer, TalkPhone, TalkPhone> = pairedPhones(other)

    /** hen pushes to testbot ([urgent]: the red bell, from the press), ten packets, and lets go. */
    private suspend fun TestScope.push(hen: TalkPhone, urgent: Boolean = false): String {
        hen.work.launch { hen.talk.press("testbot", urgent = urgent) }
        advanceUntilIdle()
        val id = hen.state.talk.own!!.clip
        hen.mic.say(0, 10)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        return id
    }

    @Test
    fun aQuickTapOnPushIsNothingAndKeepsNothing() = runTest {
        // 2026-11-29, hen: "tap shouldn't do anything" (a tap had started a push that stayed open for seconds). The tap
        // rule itself is the push store's (PushRunTest); a press let go unsent keeps nothing, no bubble, nothing played.
        val (server, hen, bot) = paired("testbot")
        hen.work.launch { hen.talk.press("testbot") }
        advanceUntilIdle()
        val id = hen.state.talk.own!!.clip
        hen.mic.say(0, 3)
        hen.work.launch { hen.talk.release(send = false) }
        advanceUntilIdle()
        assertNull(hen.state.talk.own)
        assertTrue(hen.chat("testbot").none { it.id == id }, "no bubble")
        assertFalse(id in server.completeClips)
        hen.stop()
        bot.stop()
    }

    @Test
    fun someoneTalkingToMeIsFoundBesideMyOwnNewerPushAndMyOtherPhoneIsSomeoneToo() = runTest {
        // 2026-11-29, hen: "when both are hands-free in the chat and I exit the app to the home screen, I see only me in
        // the floating pill": the chat's newest talker was mine, and theirs went unseen.
        val (_, hen, bot) = paired("testbot")
        theyStart(hen)
        hen.talk.onBeat("testbot.1", burstX, handsFree = true)
        runCurrent()
        // My own push after theirs, hands-free too.
        hen.clock += 1_000
        hen.work.launch { hen.talk.press("testbot") }
        advanceTimeBy(200)
        val mine = hen.state.talk.own!!.clip
        val mineThere = "ef".repeat(16)
        hen.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.STARTED, mine.ifEmpty { mineThere }, "hen", 1, peer = "testbot", startedAt = hen.clock)))
        runCurrent()
        fun view() = com.chencohen.ptt.talk.live.LiveView.of(hen.state.talk, com.chencohen.ptt.talk.live.LiveInputs(com.chencohen.ptt.talk.live.LiveMe("hen", 1), hen.clock))
        val theirs = view().chat("testbot").newest
        assertEquals("testbot", theirs?.user)
        assertTrue(theirs!!.handsFree)
        assertEquals(theirs.heard("testbot"), view().heard)
        // My other phone pushing in the same chat: its own talker, not taken for this phone's push.
        val other = "cd".repeat(16)
        hen.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.STARTED, other, "hen", 2, peer = "testbot", startedAt = hen.clock + 10)))
        runCurrent()
        val newest = view().chat("testbot").newest
        assertEquals("hen" to 2, newest?.let { it.user to it.device })
        // The chat still shows them as theirs, not my other phone (P10).
        assertEquals("testbot", view().chat("testbot").them?.user)
        // This phone's own never.
        assertTrue(view().chat("testbot").talkers.none { it.user == "hen" && it.device == 1 })
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(1_000)
        hen.stop()
        bot.stop()
    }

    @Test
    fun theChosenChatIsTheLatestToStartUnlessTappedAndATapSticksWhileBothAreLive() {
        // 2026-11-29, hen (option 2): two chats talking to me at once, one face each on the floating bar.
        val t = TalkTarget()
        assertNull(t.target(emptyMap(), now = 0))
        assertEquals("dana", t.target(mapOf("dana" to 100L), now = 100))
        // Sharon starts after Dana: Sharon is chosen.
        assertEquals("sharon", t.target(mapOf("dana" to 100L, "sharon" to 200L), now = 200))
        // Tapped Dana: Dana, while both are live, even when a third starts later.
        t.tap("dana")
        assertEquals("dana", t.target(mapOf("dana" to 100L, "sharon" to 200L), now = 250))
        assertEquals("dana", t.target(mapOf("dana" to 100L, "sharon" to 200L, "bot" to 300L), now = 300))
        // Dana stops: the latest again, and the tap is over.
        assertEquals("bot", t.target(mapOf("sharon" to 200L, "bot" to 300L), now = 400))
        // Pinned (I talk to Sharon now): Sharon whatever else starts.
        assertEquals("sharon", t.target(mapOf("sharon" to 200L, "bot" to 300L), pinned = "sharon", now = 500))
        // Alone, a tap doesn't stick for later; a real new start later moves to it.
        t.tap("bot")
        assertEquals("bot", t.target(mapOf("bot" to 300L), now = 10_000))
        assertEquals("dana", t.target(mapOf("bot" to 300L, "dana" to 20_000L), now = 20_000))
    }

    @Test
    fun hisRenewalsDontMoveTheChosenChatButANewStartDoes() {
        // 2026-11-29, S25 log: "Push talks to testbot2", then "testbot", then "testbot2" every 1 to 4 s: each hands-free
        // renewal (a new burst, a new start time) counted as a new start.
        val t = TalkTarget()
        // testbot from 0, testbot2 from 3 000: testbot2 is the latest.
        assertEquals("testbot2", t.target(mapOf("testbot" to 0L, "testbot2" to 3_000L), now = 3_000))
        // Both go on (asked every moment).
        assertEquals("testbot2", t.target(mapOf("testbot" to 0L, "testbot2" to 3_000L), now = 54_800))
        // testbot renews (a new burst at 55 000, a moment's gap first): still testbot2, and the order stays.
        assertEquals("testbot2", t.target(mapOf("testbot2" to 3_000L), now = 55_000))
        assertEquals("testbot2", t.target(mapOf("testbot" to 55_200L, "testbot2" to 3_000L), now = 55_200))
        assertEquals(listOf("testbot", "testbot2"), t.order(mapOf("testbot" to 55_200L, "testbot2" to 3_000L), now = 55_300))
        // testbot2 renews too: nothing moves.
        assertEquals("testbot2", t.target(mapOf("testbot" to 55_200L, "testbot2" to 58_000L), now = 58_000))
        // testbot stops for good, and pushes again later: a real new start, chosen.
        assertEquals("testbot2", t.target(mapOf("testbot2" to 58_000L), now = 60_000))
        assertEquals("testbot2", t.target(mapOf("testbot2" to 58_000L), now = 70_000))
        assertEquals("testbot", t.target(mapOf("testbot" to 71_000L, "testbot2" to 58_000L), now = 71_000))
    }

    @Test
    fun twoChatsTalkingToMeAtOncePlayTogetherAndEachChatsNextWaitsItsTurn() = runTest {
        // 2026-11-29, hen (option 2): hear them all at the same time.
        val server = FakeServer()
        val hen = TalkPhone(server, "hen", this, 1)
        val dana = TalkPhone(server, "dana", this, 2)
        val sharon = TalkPhone(server, "sharon", this, 3)
        listOf(hen, dana, sharon).forEach { it.controller.start() }
        advanceUntilIdle()
        for (other in listOf(dana, sharon)) {
            val (code, _) = hen.messaging.newPairCode()
            other.messaging.pairWith(code, verified = true)
            advanceUntilIdle()
            assertTrue(hen.messaging.accept(other.address.user))
            advanceUntilIdle()
        }
        // Dana pushes and keeps talking; Sharon pushes meanwhile.
        dana.work.launch { dana.talk.press("hen") }
        advanceTimeBy(300)
        dana.mic.say(0, 10)
        advanceTimeBy(300)
        sharon.work.launch { sharon.talk.press("hen") }
        advanceTimeBy(300)
        sharon.mic.say(100, 10)
        advanceTimeBy(300)
        val playing = hen.state.talk.playing
        assertNotNull(playing)
        assertEquals(1, hen.state.talk.alsoPlaying.size, "both at once")
        assertEquals(setOf("dana", "sharon"), (listOf(playing) + hen.state.talk.alsoPlaying).map { it.chat }.toSet())
        assertTrue(hen.state.talk.queued.isEmpty())
        dana.work.launch { dana.talk.release() }
        sharon.work.launch { sharon.talk.release() }
        advanceTimeBy(5_000)
        assertEquals(2, hen.speaker.played.size, "two playbacks, mixed")
        listOf(hen, dana, sharon).forEach { it.stop() }
    }

    @Test
    fun aSinglePillsTimerIsItsOwnHandsFreeStartAndAJoinedOnesTheFirst() {
        // 2026-11-29, hen ("A"): the timer under the face; joined, one timer from the first hands-free start.
        assertEquals(5_000L, HandsFreeClock.single(5_000, fallback = 1_000))
        assertEquals(1_000L, HandsFreeClock.single(0, fallback = 1_000), "not known: the push's own start")
        assertEquals(3_000L, HandsFreeClock.joined(listOf(3_000L to 2_000L, 8_000L to 7_000L)))
        assertEquals(2_000L, HandsFreeClock.joined(listOf(0L to 2_000L, 8_000L to 7_000L)))
        assertEquals(0L, HandsFreeClock.joined(emptyList()))
    }

    @Test
    fun aChatsCallTimeIsItsFirstHandsFreeStartThroughRenewalsAndJoinsUntilNobodyIsHandsFree() {
        // 2026-11-30, hen: "the timer is weird. It should respect the first timer that started, that's the call time".
        val c = CallStarts()
        assertEquals(mapOf("bot" to 1_000L), c.update(mapOf("bot" to 1_000L), emptyMap(), emptyMap(), now = 1_000))
        // His renewal: a later start for the same run (or one not known, the new push's): the call time stays.
        assertEquals(mapOf("bot" to 1_000L), c.update(mapOf("bot" to 56_000L), emptyMap(), emptyMap(), now = 56_000))
        // Mine joins at 60 000: still the first.
        assertEquals(mapOf("bot" to 1_000L), c.update(mapOf("bot" to 1_000L), emptyMap(), emptyMap(), now = 60_000))
        // A renewal's moment with nobody hands-free: kept.
        assertEquals(mapOf("bot" to 1_000L), c.update(emptyMap(), emptyMap(), emptyMap(), now = 61_000))
        assertTrue(c.waiting)
        assertEquals(mapOf("bot" to 1_000L), c.update(mapOf("bot" to 61_500L), emptyMap(), emptyMap(), now = 61_500))
        // Nobody hands-free any more: ended after the grace, not before.
        assertEquals(mapOf("bot" to 1_000L), c.update(emptyMap(), emptyMap(), emptyMap(), now = 70_000))
        assertEquals(mapOf("bot" to 1_000L), c.update(emptyMap(), emptyMap(), emptyMap(), now = 70_000 + CallStarts.GRACE_MS - 1))
        assertEquals(emptyMap<String, Long>(), c.update(emptyMap(), emptyMap(), emptyMap(), now = 70_000 + CallStarts.GRACE_MS))
        // A new call later: its own start.
        assertEquals(mapOf("bot" to 90_000L), c.update(mapOf("bot" to 90_000L), emptyMap(), emptyMap(), now = 90_000))
    }

    @Test
    fun aStopOrAHangUpEndsTheCallTimeAtOnceButTheirGapKeepsIt() {
        // 2026-12-01, hen: "when ending call and exit the app, the floating window appears, it shouldn't".
        val mine = CallStarts()
        assertEquals(mapOf("bot" to 1_000L), mine.update(emptyMap(), mapOf("bot" to 1_000L), emptyMap(), now = 1_000))
        assertEquals(emptyMap<String, Long>(), mine.update(emptyMap(), emptyMap(), emptyMap(), now = 2_000), "my Stop: no grace")
        val theirs = CallStarts()
        theirs.update(mapOf("bot" to 1_000L), emptyMap(), emptyMap(), now = 1_000)
        assertEquals(mapOf("bot" to 1_000L), theirs.update(emptyMap(), emptyMap(), emptyMap(), now = 2_000), "theirs gone: the grace")
        assertEquals(mapOf("bot" to 1_000L), theirs.update(emptyMap(), emptyMap(), emptyMap(), now = 2_000 + CallStarts.GRACE_MS - 1))
        assertEquals(emptyMap<String, Long>(), theirs.update(emptyMap(), emptyMap(), emptyMap(), now = 2_000 + CallStarts.GRACE_MS))
        // Mine stops while theirs only just went quiet: a renewal's gap, kept.
        val both = CallStarts()
        both.update(mapOf("bot" to 1_000L), mapOf("bot" to 1_000L), emptyMap(), now = 1_000)
        assertEquals(mapOf("bot" to 1_000L), both.update(emptyMap(), emptyMap(), emptyMap(), now = 1_500))
        // Hang up: at once, either side; one from before the call began is history.
        val hung = CallStarts()
        hung.update(mapOf("bot" to 5_000L), emptyMap(), mapOf("bot" to HungUp("bot", 100L)), now = 5_000)
        assertEquals(mapOf("bot" to 5_000L), hung.update(emptyMap(), emptyMap(), mapOf("bot" to HungUp("bot", 100L)), now = 5_500), "an old hang-up")
        assertEquals(emptyMap<String, Long>(), hung.update(emptyMap(), emptyMap(), mapOf("bot" to HungUp("bot", 5_600L)), now = 5_600))
    }

    @Test
    fun aCallThatRestartsWithinFiveSecondsKeepsItsTime() {
        // 2026-12-01, hen: ending the call and starting again within 5 seconds resumes the timer.
        val c = CallStarts()
        c.update(emptyMap(), mapOf("bot" to 1_000L), emptyMap(), now = 1_000)
        assertEquals(emptyMap<String, Long>(), c.update(emptyMap(), emptyMap(), emptyMap(), now = 20_000), "Stop")
        assertEquals(mapOf("bot" to 1_000L), c.update(emptyMap(), mapOf("bot" to 24_000L), emptyMap(), now = 24_000))
        // Theirs: a hang-up ends it at once; the same hang-up is history once it restarts within 5 s.
        val t = CallStarts()
        val old = mapOf("bot" to HungUp("bot", 5_000L))
        t.update(mapOf("bot" to 1_000L), emptyMap(), emptyMap(), now = 1_000)
        assertEquals(emptyMap<String, Long>(), t.update(emptyMap(), emptyMap(), old, now = 5_000))
        assertEquals(mapOf("bot" to 1_000L), t.update(mapOf("bot" to 7_000L), emptyMap(), old, now = 7_000))
        assertEquals(mapOf("bot" to 1_000L), t.update(emptyMap(), emptyMap(), old, now = 7_500), "the old hang-up is history")
        assertEquals(emptyMap<String, Long>(), t.update(emptyMap(), emptyMap(), mapOf("bot" to HungUp("bot", 8_000L)), now = 8_000))
        // After more than 5 seconds it is a new call.
        val late = CallStarts()
        late.update(emptyMap(), mapOf("bot" to 1_000L), emptyMap(), now = 1_000)
        late.update(emptyMap(), emptyMap(), emptyMap(), now = 20_000)
        assertEquals(mapOf("bot" to 26_000L), late.update(emptyMap(), mapOf("bot" to 26_000L), emptyMap(), now = 26_000))
    }

    @Test
    fun theCallTimeIsOneForTheChatWhoeverWentHandsFreeFirstAndRenewalsDontMoveIt() = runTest {
        val (_, hen, bot) = paired("testbot")
        // testbot hands-free first.
        theyStart(hen)
        val first = hen.clock
        hen.talk.onBeat("testbot.1", burstX, handsFree = true)
        runCurrent()
        assertEquals(first, hen.talk.state.value.callSince["testbot"])
        // Mine joins later: the same call time.
        hen.clock += 20_000
        hen.talk.send(PushEvent.PushDown("testbot", false))
        hen.talk.send(PushEvent.Lock(LockKind.VOICE))
        runCurrent()
        assertEquals(first, hen.talk.state.value.callSince["testbot"])
        // His renewal a moment later: the same.
        hen.clock += 35_000
        theyStart(hen, "cd".repeat(16))
        runCurrent()
        assertEquals(first, hen.talk.state.value.callSince["testbot"])
        // Every timer reads it: the pill's own and the joined pill's clocks give it too.
        assertEquals(first, HandsFreeClock.single(hen.talk.state.value.callSince.getValue("testbot"), hen.clock))
        assertEquals(first, HandsFreeClock.joined(listOf(hen.talk.state.value.callSince.getValue("testbot") to 0L, hen.talk.state.value.myHandsFreeSince.getValue("testbot") to 0L)))
        hen.stop()
        bot.stop()
    }

    @Test
    fun endCallEndsTheirHandsFreeTooAndMutesNobody() = runTest {
        // 2026-11-30, hen: "first hangup just end the call with her, not mutes her for 5 minutes"; she sees I hung up.
        val (_, hen, bot) = paired("testbot")
        // testbot hands-free to hen.
        bot.work.launch { bot.talk.send(PushEvent.PushDown("hen", false)) }
        advanceTimeBy(1_000)
        bot.work.launch { bot.talk.send(PushEvent.Lock(LockKind.VOICE)) }
        bot.mic.say(0, 5)
        advanceTimeBy(1_000)
        assertNotNull(bot.state.talk.own)
        assertNotNull(bot.talk.state.value.myHandsFreeSince["hen"])
        // hen ends the call.
        hen.talk.endCall("testbot")
        advanceUntilIdle()
        assertEquals("", hen.state.talk.hungUp["testbot"]?.by)
        // Her side: her push and her hands-free end, and she sees who hung up.
        assertNull(bot.state.talk.own, "her push ended")
        assertNull(bot.talk.state.value.myHandsFreeSince["hen"], "her hands-free ended")
        assertEquals("hen", bot.state.talk.hungUp["hen"]?.by)
        assertEquals(true, bot.state.talk.hungUp["hen"]?.wasLive, "she was live: her screens show the call-ended pill")
        assertEquals(false, hen.state.talk.hungUp["testbot"]?.wasLive)
        // Nobody muted, either way.
        assertTrue(hen.state.talk.dismissed.isEmpty())
        assertTrue(bot.state.talk.dismissedBy.isEmpty())
        // Her next push plays on hen's phone as any.
        val before = hen.speaker.played.size
        bot.work.launch { bot.talk.press("hen") }
        advanceUntilIdle()
        bot.mic.say(10, 10)
        bot.work.launch { bot.talk.release() }
        advanceUntilIdle()
        assertEquals(before + 1, hen.speaker.played.size)
        hen.stop()
        bot.stop()
    }

    @Test
    fun aPushHeardOutLoudTellsTheTalkerItIsHeard() = runTest {
        val (_, hen, bot) = paired("testbot")
        val id = push(hen)
        assertEquals(10, bot.speaker.played.single().size)
        assertEquals(mapOf("testbot" to HeardStatus.HEARING), hen.state.talk.heard[id])
        assertEquals(mapOf("testbot" to HeardStatus.HEARING), hen.chat("testbot").single().clip?.heardBy)
        hen.stop()
        bot.stop()
    }

    @Test
    fun aPushTheServerKeptForSomeoneAwayIsKeptOnMyOwnMessageOfIt() = runTest {
        val (_, hen, bot) = paired("testbot")
        val id = push(hen)
        val audio = "a".repeat(32)
        val video = "b".repeat(32)
        hen.talk.onFrame(com.chencohen.ptt.relay.TalkKeptFrame(com.chencohen.ptt.relay.TalkKept(blobId = audio, burstId = id, peer = "testbot", media = "audio")))
        hen.talk.onFrame(com.chencohen.ptt.relay.TalkKeptFrame(com.chencohen.ptt.relay.TalkKept(blobId = video, burstId = id, peer = "testbot", media = "video")))
        // Told again on connecting: the same blob isn't added twice.
        hen.talk.onFrame(com.chencohen.ptt.relay.TalkKeptFrame(com.chencohen.ptt.relay.TalkKept(blobId = audio, burstId = id, peer = "testbot", media = "audio")))
        assertEquals(listOf(audio, video), hen.chat("testbot").single().clip?.keptBlobs)
        hen.stop()
        bot.stop()
    }

    @Test
    fun inDoNotDisturbAPushIsSavedSilentlyAndTheTalkerIsToldWhy() = runTest {
        val (_, hen, bot) = paired("testbot")
        bot.messaging.setHear(Hear.DND)
        advanceUntilIdle()
        val id = push(hen)
        assertTrue(bot.speaker.played.isEmpty(), "not out loud")
        assertEquals(listOf(id), bot.host.notified)
        assertEquals(listOf(HeardStatus.SAVED_DND), bot.host.notifiedWhy)
        assertEquals(ClipKind.BURST, bot.chat("hen").single().clip?.kind)
        assertEquals(false, bot.chat("hen").single().read, "kept unread: a missed push")
        assertEquals(HeardStatus.SAVED_DND, hen.state.talk.heard[id]?.get("testbot"))
        hen.stop()
        bot.stop()
    }

    @Test
    fun anUrgentPushGoesThroughDoNotDisturbOnlyWhereItIsLetThrough() = runTest {
        val (_, hen, bot) = paired("testbot")
        val gate = object : DndGate {
            var opened = 0
            var closed = 0
            override fun canOpen() = true
            override fun open(): Boolean { opened++; return true }
            override fun close() { closed++ }
        }
        bot.talk.dndGate = gate
        bot.messaging.setHear(Hear.DND)
        advanceUntilIdle()
        // Not let through for hen: saved, and hen is told so.
        val first = push(hen, urgent = true)
        assertTrue(bot.speaker.played.isEmpty())
        assertEquals(listOf(HeardStatus.SAVED_URGENT_NOT_ALLOWED), bot.host.notifiedWhy)
        assertEquals(HeardStatus.SAVED_URGENT_NOT_ALLOWED, hen.state.talk.heard[first]?.get("testbot"))
        assertEquals(true, hen.chat("testbot").first { it.id == first }.clip?.urgent)

        // Let through on hen's page: it plays, Do Not Disturb opened for it and put back after.
        bot.settings.urgentThroughDndChats = setOf("hen")
        val second = push(hen, urgent = true)
        assertEquals(10, bot.speaker.played.single().size)
        assertEquals(HeardStatus.HEARD_URGENT_DND, hen.state.talk.heard[second]?.get("testbot"))
        assertEquals(1, gate.opened)
        assertEquals(1, gate.closed)

        // A plain push in Do Not Disturb is still saved.
        push(hen)
        assertEquals(1, bot.speaker.played.size)
        hen.stop()
        bot.stop()
    }

    @Test
    fun aDismissedChatsPushesAreSavedForFiveMinutesButUrgentOnesPlay() = runTest {
        // 2026-11-29 (hen): "dismiss the incoming voice just like muting incoming phone calls ... i want to see that i
        // was dismissed ... dismissing is for 5 minutes and allow to send urgent voices".
        val (_, hen, bot) = paired("testbot")
        bot.talk.dismiss("hen")
        advanceUntilIdle()
        assertEquals(bot.clock + CanHearRules.DISMISS_MS, bot.state.talk.dismissed["hen"])
        assertEquals(bot.clock + CanHearRules.DISMISS_MS, bot.settings.talkDismissals["hen"], "kept for a phone woken from sleep")
        // hen sees it.
        assertEquals(hen.clock + CanHearRules.DISMISS_MS, hen.state.talk.dismissedBy["testbot"]?.get("testbot"))
        assertEquals(Hear.DISMISSED, com.chencohen.ptt.messaging.ChatSlicer("testbot", "hen").of(hen.state).hears["testbot"])

        // A plain push: saved, silently, and hen is told why.
        val plain = push(hen)
        assertTrue(bot.speaker.played.isEmpty(), "not out loud")
        assertEquals(listOf(HeardStatus.SAVED_DISMISSED), bot.host.notifiedWhy)
        assertEquals(HeardStatus.SAVED_DISMISSED, hen.state.talk.heard[plain]?.get("testbot"))

        // An urgent one plays through it.
        val urgent = push(hen, urgent = true)
        assertEquals(10, bot.speaker.played.single().size)
        assertEquals(HeardStatus.HEARD_URGENT_DISMISSED, hen.state.talk.heard[urgent]?.get("testbot"))

        // Five minutes on, plain pushes play again.
        bot.clock += CanHearRules.DISMISS_MS
        hen.clock += CanHearRules.DISMISS_MS
        push(hen)
        assertEquals(2, bot.speaker.played.size)
        hen.stop()
        bot.stop()
    }

    @Test
    fun mutedWithoutTellingThemTheyLearnNothingButAreStillSilencedHere() = runTest {
        // 2026-11-29, hen: "the user should know he is being mute", with a setting not to tell, on by default.
        val (_, hen, bot) = paired("testbot")
        assertTrue(bot.state.talkSettings.tellsMuted("hen"), "told by default")
        bot.messaging.setTalkSettings(bot.state.talkSettings.copy(tellMuted = false))
        assertFalse(bot.settings.tellMuted, "kept")
        bot.talk.dismiss("hen")
        advanceUntilIdle()
        // Silenced here for five minutes all the same.
        assertEquals(bot.clock + CanHearRules.DISMISS_MS, bot.state.talk.dismissed["hen"])
        // hen isn't told: no dismissal, and a plain push saved for it says nothing.
        assertTrue(hen.state.talk.dismissedBy.isEmpty())
        val plain = push(hen)
        assertTrue(bot.speaker.played.isEmpty(), "not out loud")
        assertNull(hen.state.talk.heard[plain]?.get("testbot"))
        // An urgent one still plays, heard as any.
        val urgent = push(hen, urgent = true)
        assertEquals(1, bot.speaker.played.size)
        assertEquals(HeardStatus.HEARING, hen.state.talk.heard[urgent]?.get("testbot"))
        hen.stop()
        bot.stop()
    }

    @Test
    fun aChatsOwnChoiceToTellBeatsSettings() = runTest {
        val (_, hen, bot) = paired("testbot")
        // Settings say don't tell; hen's own page says tell.
        bot.messaging.setTalkSettings(bot.state.talkSettings.copy(tellMuted = false, tellMutedFor = mapOf("hen" to true)))
        assertTrue(bot.state.talkSettings.tellsMuted("hen"))
        assertFalse(bot.state.talkSettings.tellsMuted("dana"))
        assertEquals(mapOf("hen" to true), bot.settings.tellMutedFor)
        bot.talk.dismiss("hen")
        advanceUntilIdle()
        assertEquals(hen.clock + CanHearRules.DISMISS_MS, hen.state.talk.dismissedBy["testbot"]?.get("testbot"))
        // And the other way round: Settings tell, the chat's own says not to.
        val quiet = bot.state.talkSettings.copy(tellMuted = true, tellMutedFor = mapOf("hen" to false))
        assertFalse(quiet.tellsMuted("hen"))
        assertTrue(quiet.tellsMuted("dana"))
        hen.stop()
        bot.stop()
    }

    @Test
    fun theNotificationsMuteForAnHourIsTheOneMuteForAnHour() = runTest {
        // Refactor step 7 (D10, hen's decision 4: merge): Mute 1 h was an Android preference of its own; now it is
        // Talk.dismiss for MuteLength.HOUR, so the bar's toggle, the talker's word, the saved pushes and Undo are the same.
        val (_, hen, bot) = paired("testbot")
        bot.talk.dismiss("hen", MuteLength.HOUR.ms)
        advanceUntilIdle()
        assertEquals(bot.clock + MuteLength.HOUR.ms, bot.state.talk.dismissed["hen"])
        assertEquals(bot.clock + MuteLength.HOUR.ms, bot.settings.talkDismissals["hen"], "kept for a phone woken from sleep")
        fun live(at: Long) = com.chencohen.ptt.talk.live.LiveView.of(bot.state.talk, com.chencohen.ptt.talk.live.LiveInputs(com.chencohen.ptt.talk.live.LiveMe("testbot", 1), at)).chat("hen")
        assertEquals(bot.clock + MuteLength.HOUR.ms, live(bot.clock).mutedUntil)
        assertEquals(com.chencohen.ptt.talk.live.BarButtons.Silence.ON, live(bot.clock + 59 * 60_000L).bar.silence, "the bar's toggle for the whole hour")
        assertNull(live(bot.clock + MuteLength.HOUR.ms + 1).mutedUntil)
        // hen is told the whole hour (it was cut at ten minutes there).
        assertEquals(hen.clock + MuteLength.HOUR.ms, hen.state.talk.dismissedBy["testbot"]?.get("testbot"))
        // A plain push in the hour: saved, as for the five minutes.
        val plain = push(hen)
        assertTrue(bot.speaker.played.isEmpty(), "not out loud")
        assertEquals(HeardStatus.SAVED_DISMISSED, hen.state.talk.heard[plain]?.get("testbot"))
        // Undo ends it at once, there too.
        bot.talk.undismiss("hen")
        advanceUntilIdle()
        assertFalse(bot.state.talk.muted("hen", bot.clock))
        assertTrue(hen.state.talk.dismissedBy.isEmpty())
        hen.stop()
        bot.stop()
    }

    @Test
    fun aTalkersWordOfAMuteIsKeptToAnHour() {
        assertEquals(3600, MuteLength.heard(10 * 3600))
        assertEquals(300, MuteLength.heard(300))
        assertEquals(0, MuteLength.heard(-5))
    }

    @Test
    fun aMutedChatsNewPushesNeverShowAsTalkingButUrgentOnesDoAndTheMuteEnds() = runTest {
        // 2026-11-29, hen: "I've silenced Sharon": each new push of hers showed as playing for a moment (the volume keys
        // armed again, the window shown) before it was known to be saved.
        val (_, hen, bot) = paired("testbot")
        hen.talk.dismiss("testbot")
        advanceUntilIdle()
        assertTrue(hen.talk.state.value.muted("testbot", hen.clock))
        // Her floor starts: from that first moment she isn't someone talking to me.
        hen.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.STARTED, burstX, "testbot", 1, peer = "testbot", startedAt = hen.clock)))
        val plain = hen.talk.state.value.newestIn("testbot")!!
        assertFalse(plain.urgent)
        assertFalse(hen.talk.state.value.showsTalking("testbot", plain, hen.clock))
        runCurrent()
        assertFalse(hen.talk.state.value.showsTalking("testbot", plain, hen.clock))
        // An urgent one comes through.
        val urgentId = "cd".repeat(16)
        hen.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.STARTED, urgentId, "testbot", 1, peer = "testbot", startedAt = hen.clock, urgent = true)))
        val urgent = hen.talk.state.value.newestIn("testbot")!!
        assertTrue(urgent.urgent)
        assertTrue(hen.talk.state.value.showsTalking("testbot", urgent, hen.clock))
        // Only her pushes: nothing else of the chat is held (its messages, calls) and it ends by itself at 5 minutes.
        assertFalse(hen.talk.state.value.muted("dana", hen.clock))
        assertFalse(hen.talk.state.value.muted("testbot", hen.clock + CanHearRules.DISMISS_MS + 1))
        // Five minutes on, her plain pushes show (and play) again.
        hen.clock += CanHearRules.DISMISS_MS + 1
        val after = "ef".repeat(16)
        hen.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.STARTED, after, "testbot", 1, peer = "testbot", startedAt = hen.clock)))
        assertTrue(hen.talk.state.value.showsTalking("testbot", hen.talk.state.value.newestIn("testbot")!!, hen.clock))
        hen.stop()
        bot.stop()
    }

    @Test
    fun unmutingMidPushShowsTheirPushAsTalkingAgain() = runTest {
        // 2026-11-29, hen: after Hang up then Unmute, testbot's hands-free push stayed marked dismissed, so leaving the
        // app showed no pill for him ("app left: … heard=null talkers=[testbot]").
        val (_, hen, bot) = paired("testbot")
        hen.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.STARTED, burstX, "testbot", 1, peer = "testbot", startedAt = hen.clock)))
        hen.talk.dismiss("testbot")
        runCurrent()
        val during = hen.talk.state.value.newestIn("testbot")!!
        assertFalse(hen.talk.state.value.showsTalking("testbot", during, hen.clock))
        hen.talk.undismiss("testbot")
        runCurrent()
        assertFalse(burstX in hen.talk.state.value.dismissedClips)
        assertTrue(hen.talk.state.value.showsTalking("testbot", hen.talk.state.value.newestIn("testbot")!!, hen.clock))
        hen.stop()
        bot.stop()
    }

    @Test
    fun undoEndsADismissalForBothPhones() = runTest {
        val (_, hen, bot) = paired("testbot")
        bot.talk.dismiss("hen")
        advanceUntilIdle()
        assertTrue(hen.state.talk.dismissedBy.containsKey("testbot"))
        bot.talk.undismiss("hen")
        advanceUntilIdle()
        assertTrue(bot.state.talk.dismissed.isEmpty())
        assertTrue(bot.settings.talkDismissals.isEmpty())
        assertTrue(hen.state.talk.dismissedBy.isEmpty())
        push(hen)
        assertEquals(1, bot.speaker.played.size)
        hen.stop()
        bot.stop()
    }

    @Test
    fun aPushMadeUrgentWhileHeldIsLetThroughAfterAll() = runTest {
        val (_, hen, bot) = paired("testbot")
        bot.talk.dndGate = object : DndGate {
            override fun canOpen() = true
            override fun open() = true
            override fun close() {}
        }
        bot.settings.urgentThroughDndChats = setOf("hen")
        bot.messaging.setHear(Hear.DND)
        advanceUntilIdle()
        hen.work.launch { hen.talk.press("testbot") }
        advanceUntilIdle()
        val id = hen.state.talk.own!!.clip
        hen.mic.say(0, 5)
        advanceUntilIdle()
        assertEquals(HeardStatus.SAVED_DND, hen.state.talk.heard[id]?.get("testbot"), "saved at first")
        // Slid onto the red bell.
        assertTrue(hen.talk.markUrgent())
        advanceUntilIdle()
        assertTrue(hen.state.talk.own!!.urgent)
        hen.mic.say(5, 5)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        assertEquals(HeardStatus.HEARD_URGENT_DND, hen.state.talk.heard[id]?.get("testbot"))
        assertTrue(bot.speaker.played.single().isNotEmpty(), "played after all (catch-up may shorten it)")
        hen.stop()
        bot.stop()
    }

    @Test
    fun thisPhonesHearStateGoesToTheServerAndContactsSeeIt() = runTest {
        val (server, hen, bot) = paired("testbot")
        bot.messaging.setHear(Hear.SILENT)
        advanceUntilIdle()
        hen.messaging.refreshPresence()
        advanceUntilIdle()
        assertEquals(Hear.SILENT, hen.state.presence["testbot"]?.hear)
        bot.messaging.setHearVisible(false)
        hen.messaging.refreshPresence()
        advanceUntilIdle()
        assertEquals(Hear.UNKNOWN, hen.state.presence["testbot"]?.hear)
        assertEquals(false, bot.settings.hearVisible)
        hen.stop()
        bot.stop()
    }

    @Test
    fun aCallThatEndedWhileThisPhoneWasAwayStopsShowing() = runTest {
        // 2026-12-23 (hen): Sharon's chat said "In a call" long after her call; its end was missed.
        val (server, hen, bot) = paired("testbot")
        fun shown() = hen.state.hearOf("testbot", "testbot")
        bot.messaging.setHear(Hear.IN_CALL)
        server.tellPresence(hen.address, "testbot", Hear.IN_CALL)
        advanceUntilIdle()
        assertEquals(Hear.IN_CALL, shown())
        // The call ends, and no Presence frame reaches this phone: the server's answer is all it gets.
        bot.messaging.setHear(Hear.OK)
        advanceUntilIdle()
        hen.messaging.refreshPresence()
        assertEquals(Hear.IN_CALL, shown(), "held 2 s, as any change")
        hen.clock += SteadyHear.HOLD_MS
        advanceUntilIdle()
        assertEquals(Hear.OK, shown())
        hen.stop()
        bot.stop()
    }

    @Test
    fun aPresenceAnswerOlderThanAFrameDoesntBringTheCallBack() = runTest {
        val (server, hen, bot) = paired("testbot")
        bot.messaging.setHear(Hear.IN_CALL)
        advanceUntilIdle()
        server.stallPresence = kotlinx.coroutines.CompletableDeferred()
        val asking = hen.work.launch { hen.messaging.refreshPresence() }
        advanceTimeBy(100)
        server.tellPresence(hen.address, "testbot", Hear.OK)
        advanceTimeBy(100)
        server.stallPresence!!.complete(Unit)
        asking.join()
        advanceUntilIdle()
        assertEquals(Hear.OK, hen.state.hearOf("testbot", "testbot"))
        assertEquals(Hear.OK, hen.state.presence["testbot"]?.hear)
        hen.stop()
        bot.stop()
    }

    @Test
    fun aCallThatEndsWhileItsStartIsStillGoingOutIsToldToo() = runTest {
        val (server, hen, bot) = paired("testbot")
        advanceUntilIdle()
        server.stallHears = kotlinx.coroutines.CompletableDeferred()
        bot.messaging.setHear(Hear.IN_CALL)
        advanceTimeBy(100)
        bot.messaging.setHear(Hear.OK)
        advanceTimeBy(100)
        server.stallHears!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(Hear.OK, server.hears["testbot"])
        hen.stop()
        bot.stop()
    }

    @Test
    fun aBurstPlaysLiveOnTheOtherPhoneAndStaysInBothChats() = runTest {
        val (server, hen, dana) = paired()
        hen.work.launch { hen.talk.press("dana") }
        // Not past the stale-floor limit (75 s): the floor is still held.
        advanceTimeBy(2_000)
        assertEquals(TalkPhase.TALKING, hen.state.talk.own?.phase)
        val id = hen.state.talk.own!!.clip
        assertEquals("hen", dana.state.talk.newestIn("hen")?.user, "dana sees who talks")
        hen.mic.say(0, 25)
        advanceUntilIdle()
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()

        assertNull(hen.state.talk.own)
        assertTrue(dana.state.talk.talking.isEmpty())
        assertEquals(listOf(true), dana.speaker.live)
        dana.speaker.played.single().forEachIndexed { i, p -> assertContentEquals(packets(0, 25)[i], p) }
        assertEquals(25, dana.speaker.played.single().size)
        assertTrue(dana.address to id in server.talkAcks, "dana's phone said it plays the burst")
        assertTrue(id in server.completeClips)

        val heard = dana.chat("hen").single()
        assertEquals(ClipKind.BURST, heard.clip?.kind)
        assertEquals(500L, heard.clip?.durationMs)
        assertTrue(heard.clip!!.kept && heard.clip!!.heard)
        val said = hen.chat("dana").single()
        assertTrue(said.outgoing)
        assertEquals(500L, said.clip?.durationMs)
        assertNotNull(hen.files.read(id))
        hen.stop()
        dana.stop()
    }

    @Test
    fun anIncomingBurstPlaysAtTheTalkVolumeThenTheOldOneComesBack() = runTest {
        val (_, hen, dana) = paired()
        val volume = FakeVolume()
        dana.talk.volume = volume
        hen.work.launch { hen.talk.press("dana") }
        advanceUntilIdle()
        hen.mic.say(0, 10)
        advanceUntilIdle()
        assertEquals(12, volume.now, "turned up while hen talks (on by default): ${volume.sets}")
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        assertEquals(0, volume.now, "back off once it played")

        // Turned off in Settings › Talk: left muted.
        dana.messaging.setTalkSettings(dana.state.talkSettings.copy(unmuteForTalk = false))
        hen.work.launch { hen.talk.press("dana") }
        advanceUntilIdle()
        hen.mic.say(0, 10)
        advanceUntilIdle()
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        assertEquals(listOf(12, 0), volume.sets)
        hen.stop()
        dana.stop()
    }

    @Test
    fun withVideoTheCameraGoesInTheBurstAndShowsBesideTheVoice() = runTest {
        val (server, hen, dana) = paired()
        hen.talk.sendVideo = { _ -> true }
        hen.work.launch { hen.talk.press("dana") }
        advanceUntilIdle()
        // A big key frame (more than one segment's worth) and small ones, between the voice's packets.
        hen.camera.film(0, 20_000)
        hen.mic.say(0, 10)
        for (i in 1..14) hen.camera.film(i, 1_500)
        hen.mic.say(10, 15)
        advanceUntilIdle()
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()

        assertEquals(25, dana.speaker.played.single().size, "the voice plays whole")
        dana.speaker.played.single().forEachIndexed { i, p -> assertContentEquals(packets(0, 25)[i], p) }
        assertEquals(15, dana.screen.frames.size, "every picture comes")
        assertEquals(20_000, dana.screen.frames[0].data.size)
        assertTrue(dana.screen.frames[0].key)
        assertEquals(90, dana.screen.frames[0].rotation)
        assertEquals(TalkVideo.H265, dana.screen.frames[0].codec)
        assertEquals((1..14).toList(), dana.screen.frames.drop(1).map { it.data[0].toInt() })
        val heard = dana.chat("hen").single()
        assertTrue(heard.clip!!.video)
        assertEquals(500L, heard.clip?.durationMs, "the length counts the voice only")
        assertTrue(server.segmentSizes.all { it < 64 * 1024 }, "every segment fits the server")
        hen.stop()
        dana.stop()
    }

    @Test
    fun aKeptVideoPlaysFromTheMiddleWithItsPicturesFromTheKeyFrameBefore() = runTest {
        // 2026-12-20, hen: "play and stop and seek" on a video bubble.
        val (_, hen, dana) = paired()
        hen.talk.sendVideo = { _ -> true }
        hen.work.launch { hen.talk.press("dana") }
        advanceUntilIdle()
        hen.camera.film(0, 4_000)
        hen.mic.say(0, 10)
        for (i in 1..14) hen.camera.film(i, 800)
        hen.mic.say(10, 15)
        hen.camera.film(15, 4_000)
        hen.camera.film(16, 800)
        advanceUntilIdle()
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        val id = dana.chat("hen").single().id
        val before = dana.screen.frames.size
        // 0.2 s in: the voice from its 10th packet, the pictures from the first key frame (the one before 0.2 s).
        dana.work.launch { dana.talk.play(id, 200) }
        advanceUntilIdle()
        assertEquals(15, dana.speaker.played.last().size)
        dana.speaker.played.last().forEachIndexed { i, p -> assertContentEquals(packets(10, 15)[i], p) }
        val shown = dana.screen.frames.drop(before)
        assertEquals(17, shown.size)
        assertTrue(shown.first().key)
        // Just before the second key frame (0.99 s): only it and what follows, none of the pictures before.
        dana.work.launch { dana.talk.play(id, 950) }
        advanceUntilIdle()
        val after = dana.screen.frames.drop(before + 17)
        assertEquals(listOf(15, 16), after.map { it.data[0].toInt() })
        hen.stop()
        dana.stop()
    }

    @Test
    fun aClipPlayedAgainStaysTheOneThatPlaysAndStopsWhenStopped() = runTest {
        // 2026-12-20, hen: "its playing the video twice or more and i can't stop it". The first play's end, told after
        // the second began, cleared the second's state: it played on, out of reach of Stop.
        val (_, hen, dana) = paired()
        hen.talk.sendVideo = { _ -> true }
        hen.work.launch { hen.talk.press("dana") }
        advanceUntilIdle()
        hen.camera.film(0, 4_000)
        hen.mic.say(0, 10)
        advanceUntilIdle()
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        val id = dana.chat("hen").single().id
        dana.speaker.holds = true
        dana.work.launch { dana.talk.play(id, 0) }
        advanceUntilIdle()
        dana.work.launch { dana.talk.play(id, 100) }
        advanceUntilIdle()
        assertEquals(id, dana.state.talk.playing?.clip, "the second play is what plays")
        assertEquals(100L, dana.state.talk.playing?.playedMs)
        val ends = dana.speaker.ends.size
        dana.work.launch { dana.talk.stopPlaying() }
        advanceUntilIdle()
        assertNull(dana.state.talk.playing)
        assertEquals("stop", dana.speaker.ends.drop(ends).single(), "Stop stops the one playing")
        hen.stop()
        dana.stop()
    }

    @Test
    fun severalVideoBurstsInARowEachShowTheirPictures() = runTest {
        val (_, hen, dana) = paired()
        hen.talk.sendVideo = { _ -> true }
        repeat(3) { n ->
            hen.work.launch { hen.talk.press("dana") }
            advanceUntilIdle()
            hen.camera.film(0, 4_000)
            hen.mic.say(0, 5)
            for (i in 1..4) hen.camera.film(i, 800)
            hen.mic.say(5, 5)
            advanceUntilIdle()
            hen.work.launch { hen.talk.release() }
            advanceUntilIdle()
            assertEquals(n + 1, dana.screen.begun.size, "burst ${n + 1} began its video")
            assertEquals(5 * (n + 1), dana.screen.frames.size, "burst ${n + 1} brought its 5 pictures")
            assertTrue(dana.screen.frames[5 * n].key, "burst ${n + 1} starts at a key frame")
        }
        assertEquals(3, dana.screen.begun.distinct().size)
        hen.stop()
        dana.stop()
    }

    @Test
    fun anOpenTalkScreenTellsTheOtherUserItIsHere() = runTest {
        val (_, hen, dana) = paired()
        hen.work.launch { hen.messaging.setHere("dana") }
        runCurrent()
        assertTrue("hen" in dana.state.here, "dana's phone knows hen's Talk screen for her is open")
        hen.work.launch { hen.messaging.setHere(null) }
        runCurrent()
        assertTrue("hen" !in dana.state.here, "closed: gone at once")
        hen.stop()
        dana.stop()
    }

    @Test
    fun anEmailSharedReachesTheOtherPhoneForItsContacts() = runTest {
        val (_, hen, dana) = paired()
        hen.work.launch { hen.messaging.setMyEmail(" hen@example.com ") }
        advanceUntilIdle()
        assertEquals("hen@example.com", dana.state.contacts.single { it.user == "hen" }.shownEmail)
        // Dana's own entry for him wins over what he shares.
        dana.work.launch { dana.messaging.setEmail("hen", "work@example.com") }
        advanceUntilIdle()
        assertEquals("work@example.com", dana.state.contacts.single { it.user == "hen" }.shownEmail)
        hen.stop()
        dana.stop()
    }

    @Test
    fun theWholeBurstPlaysFromTheFirstWordToTheLast() = runTest {
        val (server, hen, dana) = paired()
        // Spoken at once with the press, before the server gives the floor: kept, and sent once it does.
        hen.work.launch {
            hen.talk.press("dana")
            hen.mic.say(0, 7)
        }
        advanceUntilIdle()
        hen.mic.say(7, 18)
        advanceUntilIdle()
        // The last words, then the button comes up at once.
        hen.work.launch {
            hen.mic.say(25, 3)
            hen.talk.release()
        }
        advanceUntilIdle()
        val heard = dana.speaker.played.single()
        assertEquals(28, heard.size, "every packet from the press to the release plays")
        heard.forEachIndexed { i, p -> assertContentEquals(packets(0, 28)[i], p) }
        assertEquals(listOf("finish"), dana.speaker.ends, "the end of a burst plays out, it isn't cut")
        assertEquals(emptyList(), server.segmentRefusals, "the segments went in order")
        hen.stop()
        dana.stop()
    }

    @Test
    fun segmentsWaitingForTheFloorNeverFallBehindNewOnes() = runTest {
        // 2026-11-23 (hen: "something is blocking calling and sending"): a new segment went out while those recorded
        // before the grant were still waiting; the server refused the gap and the floor stayed held.
        val (server, hen, dana) = paired()
        hen.work.launch {
            hen.talk.press("dana")
            hen.mic.say(0, 40)
        }
        // The grant and more voice at the same moment.
        hen.work.launch { hen.mic.say(40, 30) }
        advanceUntilIdle()
        hen.work.launch {
            hen.mic.say(70, 5)
            hen.talk.release()
        }
        advanceUntilIdle()
        assertEquals(emptyList(), server.segmentRefusals, "every segment in order")
        assertEquals(75, dana.speaker.played.single().size)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aFloorWhoseEndNeverCameStopsShowingAfterTheServersLimit() = runTest {
        val (server, hen, dana) = paired()
        dana.work.launch { dana.talk.press("hen") }
        advanceTimeBy(1_000)
        assertTrue(hen.state.talk.talking.containsKey("dana"))
        // The ENDED frame is lost: hen's phone lets it go by itself.
        server.dropTalkStates = true
        advanceTimeBy(Talk.STALE_TALKER_MS + 1)
        assertFalse(hen.state.talk.talking.containsKey("dana"), "no stale floor blocks talk or calls")
        hen.stop()
        dana.stop()
    }

    @Test
    fun theirMicrophoneGoingQuietEndsTheirPushPlayingHere() = runTest {
        // 2026-11-28: testbot kept showing "hen talking" for two hours: hen's microphone went quiet in the room, the
        // end of the floor never came, and the push it was playing never ended.
        val (server, hen, dana) = paired()
        dana.work.launch { dana.talk.press("hen") }
        advanceTimeBy(500)
        dana.mic.say(0, 20)
        advanceTimeBy(500)
        runCurrent()
        assertEquals(true, hen.state.talk.playing?.live, "playing her push live")
        server.dropTalkStates = true
        server.dropForwarded = true
        hen.talk.onStopped("dana.1")
        hen.clock += 6_000
        advanceTimeBy(6_000)
        runCurrent()
        assertTrue(hen.state.talk.playing?.live != true, "no longer playing live")
        assertFalse(hen.state.talk.talking.containsKey("dana"))
        hen.stop()
        dana.stop()
    }

    @Test
    fun aPushThatStopsComingStopsPlayingLiveWithinThreeSeconds() = runTest {
        // 2026-11-27 (hen, with Sharon): her pill stayed "talking" with its time counting after she had let go. Her
        // segments stopped and the floor's end never came here: the live playback ends by itself.
        val (server, hen, dana) = paired()
        dana.work.launch { dana.talk.press("hen") }
        advanceTimeBy(500)
        dana.mic.say(0, 20)
        advanceTimeBy(500)
        runCurrent()
        assertEquals(true, hen.state.talk.playing?.live, "playing her push live")
        // From here nothing more of it comes: no segment, no beat, no end.
        server.dropTalkStates = true
        server.dropForwarded = true
        hen.clock += 1_000
        advanceTimeBy(1_000)
        assertEquals(true, hen.state.talk.playing?.live, "a second of quiet: still hers")
        hen.clock += 3_000
        advanceTimeBy(3_000)
        runCurrent()
        assertTrue(hen.state.talk.playing?.live != true, "no longer playing live")
        assertFalse(hen.state.talk.talking.containsKey("dana"), "nor shown as talking")
        hen.stop()
        dana.stop()
    }

    @Test
    fun severalMembersTalkAtOnceInAGroupAndEachIsShownUntilTheirsEnds() = runTest {
        // 2026-11-25 (hen): the server gives every talker a floor of their own, in groups too; the app shows them all.
        val server = FakeServer()
        val hen = TalkPhone(server, "hen", this, 1)
        val dana = TalkPhone(server, "dana", this, 2)
        val sharon = TalkPhone(server, "sharon", this, 3)
        val id = "g1".padEnd(32, '0')
        server.groups[id] = FakeServer.FakeGroup(id, "hen", mutableListOf("hen", "dana", "sharon"))
        listOf(hen, dana, sharon).forEach { it.controller.start() }
        advanceUntilIdle()
        val chat = "#$id"
        dana.work.launch { dana.talk.press(chat) }
        advanceTimeBy(1_000)
        sharon.work.launch { sharon.talk.press(chat) }
        advanceTimeBy(1_000)
        assertEquals(TalkPhase.TALKING, dana.state.talk.own?.phase, "dana has her own floor")
        assertEquals(TalkPhase.TALKING, sharon.state.talk.own?.phase, "and so has sharon, at the same time")
        // Hen sees both, in the order they started; the newest is the chat's talker.
        assertEquals(listOf("dana", "sharon"), hen.state.talk.talking[chat]?.map { it.user })
        assertEquals("sharon", hen.state.talk.newestIn(chat)?.user)
        // Each sees the other.
        assertEquals(listOf("sharon"), dana.state.talk.talking[chat]?.map { it.user })
        // Sharon lets go: dana alone is left, and is the chat's talker again.
        sharon.work.launch { sharon.talk.release() }
        advanceTimeBy(1_000)
        assertEquals(listOf("dana"), hen.state.talk.talking[chat]?.map { it.user })
        assertEquals("dana", hen.state.talk.newestIn(chat)?.user)
        dana.work.launch { dana.talk.release() }
        advanceTimeBy(1_000)
        assertNull(hen.state.talk.talking[chat])
        assertNull(hen.state.talk.newestIn(chat))
        listOf(hen, dana, sharon).forEach { it.stop() }
    }

    @Test
    fun aGroupTalkerWhoseEndNeverCameGoesAfterTheLimitLeavingTheOthers() = runTest {
        val server = FakeServer()
        val hen = TalkPhone(server, "hen", this, 1)
        val dana = TalkPhone(server, "dana", this, 2)
        val sharon = TalkPhone(server, "sharon", this, 3)
        val id = "g2".padEnd(32, '0')
        server.groups[id] = FakeServer.FakeGroup(id, "hen", mutableListOf("hen", "dana", "sharon"))
        listOf(hen, dana, sharon).forEach { it.controller.start() }
        advanceUntilIdle()
        val chat = "#$id"
        dana.work.launch { dana.talk.press(chat) }
        advanceTimeBy(Talk.STALE_TALKER_MS / 2)
        sharon.work.launch { sharon.talk.press(chat) }
        advanceTimeBy(1_000)
        assertEquals(2, hen.state.talk.talking[chat]?.size)
        // Their ends are lost: dana's floor goes stale first, sharon's stays shown until its own limit.
        server.dropTalkStates = true
        advanceTimeBy(Talk.STALE_TALKER_MS / 2)
        assertEquals(listOf("sharon"), hen.state.talk.talking[chat]?.map { it.user })
        assertEquals("sharon", hen.state.talk.newestIn(chat)?.user)
        advanceTimeBy(Talk.STALE_TALKER_MS)
        assertNull(hen.state.talk.talking[chat])
        listOf(hen, dana, sharon).forEach { it.stop() }
    }

    @Test
    fun aBusyFromSomeoneElseIsNotWaitedFor() = runTest {
        // 2026-11-27 (hen: "remove this logic"): no "Waiting for …" anywhere. A server that still has one floor for
        // the conversation answers Busy: the press goes as busy, nothing of it sent or kept, and nothing waits.
        val (server, hen, dana) = paired()
        server.oneFloorPerConversation = true
        dana.work.launch {
            dana.talk.press("hen")
            dana.mic.say(0, 20)
        }
        advanceTimeBy(1_000)
        hen.work.launch {
            hen.talk.press("dana")
            hen.mic.say(100, 15)
        }
        advanceTimeBy(1_000)
        assertEquals(TalkPhase.BUSY, hen.state.talk.own?.phase)
        assertEquals("dana", hen.state.talk.own?.busyWith)
        dana.work.launch { dana.talk.release() }
        advanceTimeBy(5_000)
        assertEquals(1, server.talkStates.count { it.first == hen.address && it.second.event == TalkEvent.BUSY }, "not asked again")
        assertTrue(hen.chat("dana").none { it.outgoing && it.clip != null }, "nothing kept")
        assertTrue(dana.speaker.played.none { it.size == 15 }, "dana heard nothing of it")
        hen.stop()
        dana.stop()
    }

    @Test
    fun aPhoneThatMissesTheForwardedSegmentsReadsTheClipFromTheServer() = runTest {
        val (server, hen, dana) = paired()
        server.dropForwarded = true
        hen.work.launch { hen.talk.press("dana") }
        advanceUntilIdle()
        hen.mic.say(100, 12)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        assertEquals(12, dana.speaker.played.single().size)
        assertTrue(dana.chat("hen").single().clip!!.kept)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aSleepingPhonePlaysTheBurstFromItsStartWhenWoken() = runTest {
        val (_, hen, dana) = paired()
        dana.controller.stop()
        advanceUntilIdle()
        hen.work.launch { hen.talk.press("dana") }
        advanceUntilIdle()
        hen.mic.say(0, 30)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()

        dana.work.launch { dana.messaging.wake() }
        advanceUntilIdle()
        assertEquals(1, dana.host.prepared, "a talk session was asked for")
        assertEquals(30, dana.speaker.played.single().size)
        assertTrue(dana.host.notified.isEmpty(), "heard: no missed-push notification")
        hen.stop()
        dana.stop()
    }

    @Test
    fun aSecondWakeUpLeavesTheConnectionTheFirstStillHolds() = runTest {
        val (_, hen, dana) = paired()
        dana.controller.stop()
        advanceUntilIdle()
        hen.work.launch { hen.talk.press("dana") }
        advanceUntilIdle()
        hen.mic.say(0, 30)
        // Woken for the burst while it goes on: this wake-up keeps the connection for it and for the reply after.
        dana.work.launch { dana.messaging.wake() }
        advanceTimeBy(3_000)
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(3_000)
        assertFalse(dana.talk.busy, "the burst is over: only its reply time holds the connection now")
        assertEquals(com.chencohen.ptt.relay.SocketState.Live, dana.state.socket)
        // A second push for the same burst (the server's, for a phone slow to say it plays): it has nothing to wait
        // for, and is done within seconds.
        dana.work.launch { dana.messaging.wake() }
        advanceTimeBy(5_000)
        assertEquals(com.chencohen.ptt.relay.SocketState.Live, dana.state.socket, "the first wake-up still holds the connection")
        advanceUntilIdle()
        assertEquals(com.chencohen.ptt.relay.SocketState.Stopped, dana.state.socket, "closed once, when the last wake-up is done")
        hen.stop()
        dana.stop()
    }

    @Test
    fun theFloatingBarsPushKeepsTheConnectionOpenInTheBack() = runTest {
        // The S25, 2026-11-30 22:23: the bar showed its Push after my hands-free; a wake-up that ended closed /ws under
        // it, and my next press on the bar was refused as offline.
        val (_, hen, dana) = paired()
        dana.controller.stop()
        advanceUntilIdle()
        assertEquals(com.chencohen.ptt.relay.SocketState.Stopped, dana.state.socket)
        dana.work.launch { dana.messaging.pushShowing("hen") }
        advanceUntilIdle()
        assertEquals(com.chencohen.ptt.relay.SocketState.Live, dana.state.socket, "open under the bar's Push")
        // A wake-up that is done leaves it open.
        dana.work.launch { dana.messaging.wake() }
        advanceUntilIdle()
        assertEquals(com.chencohen.ptt.relay.SocketState.Live, dana.state.socket, "a press on the bar isn't offline")
        // The bar went, or the screen turned off under it: nothing needs the connection in the back.
        dana.work.launch { dana.messaging.pushShowing(null) }
        advanceUntilIdle()
        assertEquals(com.chencohen.ptt.relay.SocketState.Stopped, dana.state.socket)
        hen.stop()
        dana.stop()
    }

    @Test
    fun keepTheMicrophoneReadyIsOffUntilTurnedOn() = runTest {
        val (_, _, dana) = paired()
        assertFalse(dana.settings.keepMicReady, "off by default (2026-12-06, hen)")
        dana.settings.keepMicReady = true
        assertTrue(dana.settings.keepMicReady)
        dana.settings.keepMicReady = false
        assertFalse(dana.settings.keepMicReady)
    }

    @Test
    fun theFloatingBarsPushKeepsTheMicrophoneServiceOnlyWhileTheSettingIsOn() = runTest {
        // Settings › Talk › Keep the microphone ready while Push shows: off, the bar's Push holds nothing of the
        // microphone service; on, it holds it from the first moment and lets go with the bar.
        val (_, hen, dana) = paired()
        dana.controller.stop()
        advanceUntilIdle()
        dana.settings.keepMicReady = false
        dana.work.launch { dana.messaging.pushShowing("hen") }
        advanceUntilIdle()
        assertTrue(dana.host.micKept.none { it.first }, "off: the recorder and the service type wait for a press")
        dana.work.launch { dana.messaging.pushShowing(null) }
        advanceUntilIdle()
        dana.host.micKept.clear()
        dana.settings.keepMicReady = true
        dana.work.launch { dana.messaging.pushShowing("hen") }
        advanceUntilIdle()
        assertEquals(listOf(true to false), dana.host.micKept, "on: kept while the bar shows")
        dana.work.launch { dana.messaging.pushShowing(null) }
        advanceUntilIdle()
        assertEquals(listOf(true to false, false to false), dana.host.micKept)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aWokenPushIsToldHeardOnlyOnceItSoundsUnmuted() = runTest {
        val (_, hen, dana) = paired()
        dana.controller.stop()
        advanceUntilIdle()
        hen.work.launch { hen.talk.press("dana") }
        advanceUntilIdle()
        val id = hen.state.talk.own!!.clip
        hen.mic.say(0, 30)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        dana.work.launch { dana.messaging.wake() }
        advanceUntilIdle()
        assertEquals(30, dana.speaker.played.single().size)
        // Played out (the fake plays at once), unmuted: heard.
        assertEquals(mapOf("dana" to HeardStatus.HEARING), hen.state.talk.heard[id])
        hen.stop()
        dana.stop()
    }

    @Test
    fun aWokenPushAndroidMutesIsSavedAndNoticedLoudly() = runTest {
        val (_, hen, dana) = paired()
        dana.controller.stop()
        advanceUntilIdle()
        hen.work.launch { hen.talk.press("dana") }
        advanceUntilIdle()
        val id = hen.state.talk.own!!.clip
        hen.mic.say(0, 30)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        dana.rights.muted = true
        dana.work.launch { dana.messaging.wake() }
        advanceUntilIdle()
        assertEquals(mapOf("dana" to HeardStatus.SAVED_ASLEEP), hen.state.talk.heard[id], "never HEARING while muted")
        assertEquals(listOf(HeardStatus.SAVED_ASLEEP), dana.host.notifiedWhy)
        assertFalse(dana.chat("hen").single().clip!!.heard, "not counted as heard")
        hen.stop()
        dana.stop()
    }

    @Test
    fun withoutRightsAPushThatCantPlayIsSavedAndNoticed() = runTest {
        val (_, hen, dana) = paired()
        dana.controller.stop()
        advanceUntilIdle()
        dana.rights.granted = false
        dana.host.allow = false
        hen.work.launch { hen.talk.press("dana") }
        advanceUntilIdle()
        val id = hen.state.talk.own!!.clip
        hen.mic.say(0, 10)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        dana.work.launch { dana.messaging.wake() }
        advanceUntilIdle()
        assertTrue(dana.speaker.played.isEmpty())
        assertEquals(listOf(HeardStatus.SAVED_ASLEEP), dana.host.notifiedWhy)
        assertEquals(mapOf("dana" to HeardStatus.SAVED_ASLEEP), hen.state.talk.heard[id])
        hen.stop()
        dana.stop()
    }

    @Test
    fun aPushThatCameTooLateToPlayIsAMissedPush() = runTest {
        val (_, hen, dana) = paired()
        dana.controller.stop()
        advanceUntilIdle()
        hen.work.launch { hen.talk.press("dana") }
        advanceUntilIdle()
        val id = hen.state.talk.own!!.clip
        hen.mic.say(0, 10)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        // The phone was away for a minute: the push is old when it gets it.
        dana.clock += 60_000
        dana.work.launch { dana.messaging.wake() }
        advanceUntilIdle()
        assertEquals(listOf(id), dana.host.notified)
        assertEquals(0, dana.host.prepared, "nothing played")
        assertTrue(dana.speaker.played.isEmpty())
        hen.stop()
        dana.stop()
    }

    @Test
    fun notifyOnlyShowsANotificationInsteadOfPlaying() = runTest {
        val (_, hen, dana) = paired()
        dana.settings.notifyOnlyChats = setOf("hen")
        dana.controller.stop()
        advanceUntilIdle()
        hen.work.launch { hen.talk.press("dana") }
        advanceUntilIdle()
        val id = hen.state.talk.own!!.clip
        hen.mic.say(0, 10)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        dana.work.launch { dana.messaging.wake() }
        advanceUntilIdle()
        assertEquals(listOf(id), dana.host.notified)
        assertTrue(dana.speaker.played.isEmpty())
        assertEquals(ClipKind.BURST, dana.chat("hen").single().clip?.kind)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aFloorGivenAfterThePressGaveUpIsLetGoOfAtOnce() = runTest {
        // 2026-12-13, hen: the server's answer came after GRANT_WAIT, when hen's phone had already shown the press as
        // failed. The floor it then gave was never let go of, so dana saw hen talking until the server's limit.
        val (server, hen, dana) = paired()
        server.holdStarts = true
        hen.work.launch { hen.talk.press("dana") }
        runCurrent()
        val id = hen.state.talk.own!!.clip
        hen.mic.say(0, 10)
        advanceTimeBy(Talk.GRANT_WAIT + 100)
        runCurrent()
        assertEquals(TalkPhase.OFFLINE, hen.state.talk.own?.phase)
        server.answerHeldStarts()
        runCurrent()
        advanceTimeBy(1_000)
        runCurrent()
        assertTrue(server.floors.values.none { it.id == id }, "the late floor was let go of")
        assertTrue(dana.state.talk.talking["hen"].orEmpty().isEmpty(), "dana doesn't see hen talking")
        hen.stop()
        dana.stop()
    }

    @Test
    fun aPushWhileOfflineIsShownOfflineAndNothingIsKeptOrSent() = runTest {
        // 2026-11-25 (hen): a push that isn't live on screen sends nothing (it used to be kept as a voice message).
        val (server, hen, dana) = paired()
        hen.controller.stop()
        advanceUntilIdle()
        hen.work.launch { hen.talk.press("dana") }
        advanceTimeBy(100)
        assertEquals(TalkPhase.OFFLINE, hen.state.talk.own?.phase)
        assertNull(hen.mic.onPacket, "the microphone let go at once")
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        assertTrue(hen.chat("dana").isEmpty())
        hen.controller.start()
        advanceUntilIdle()
        assertTrue(dana.chat("hen").isEmpty())
        assertTrue(server.files.isEmpty())
        hen.stop()
        dana.stop()
    }

    @Test
    fun aVoiceMessageFromTheComposer() = runTest {
        val (server, hen, dana) = paired()
        hen.work.launch { hen.talk.startVoice("dana") }
        advanceUntilIdle()
        assertEquals(TalkPhase.VOICE, hen.state.talk.own?.phase)
        assertTrue(server.floors.isEmpty(), "a voice message takes no floor")
        hen.mic.say(0, 50)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        assertEquals(MessageStatus.DELIVERED, hen.chat("dana").single().status)
        assertEquals(1000L, dana.chat("hen").single().clip?.durationMs)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aCancelledVoiceMessageIsNotSent() = runTest {
        val (server, hen, dana) = paired()
        hen.work.launch { hen.talk.startVoice("dana") }
        advanceUntilIdle()
        hen.mic.say(0, 50)
        hen.work.launch { hen.talk.release(send = false) }
        advanceUntilIdle()
        assertTrue(hen.chat("dana").isEmpty())
        assertTrue(server.files.isEmpty())
        hen.stop()
        dana.stop()
    }
    // --- Live for exactly as long as they transmit (2026-11-25, hen: the receiver kept showing the sender live) ------

    // --- The room and the clip (2026-11-27, hen: "sometimes the partner doesn't hear my first words") ---------------

    /** [phone] with a talk room it can join (the server has live talk). */
    private fun room(server: FakeServer, phone: TalkPhone): FakeRoom {
        server.liveTalk = true
        return FakeRoom().also { phone.messaging.live.transport = it }
    }

    @Test
    fun aPushPressedBeforeItsRoomIsJoinedShowsConnectingAndGoesLiveWhenTheRoomHasIt() = runTest {
        // It was shown live and reached nobody: into the room only, with the phone not in the room. LiveKit only
        // (2026-11-27, hen): it waits for the room, shown as connecting, and nothing is uploaded.
        val (server, hen, bot) = paired("testbot")
        val room = room(server, hen)
        room.joinTakes = 1_000
        hen.work.launch { hen.talk.press("testbot") }
        advanceTimeBy(200)
        assertEquals(TalkPhase.REQUESTING, hen.state.talk.own?.phase, "connecting, not live")
        assertFalse(room.live, "not in the room yet")
        assertTrue(server.clips.values.all { it.isEmpty() }, "nothing goes anywhere meanwhile")
        // Not until idle: the room joined for the burst is kept by the phone's clock, which stands still here.
        advanceTimeBy(1_500)
        assertTrue(room.live, "live the moment the room has it")
        assertEquals(TalkPhase.TALKING, hen.state.talk.own?.phase)
        val id = hen.state.talk.own!!.clip
        room.mic.say(0, 10)
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(5_000)
        assertNull(hen.state.talk.own)
        assertFalse(room.live)
        assertFalse(id in server.completeClips, "no clip upload: the room carried it")
        assertTrue(server.clips[id].isNullOrEmpty())
        assertNotNull(hen.files.read(id), "kept on the talker's own phone")
        hen.stop()
        bot.stop()
    }

    @Test
    fun aVoicePushTurnedVideoKeepsItsVoiceAndThePicturesFromTheSwitchOnTheTalkersPhone() = runTest {
        // 2026-12-20, hen: a hands-free voice push slid to video left a black bubble here; the copy kept on this phone
        // was the voice only, marked video, so it had no picture and its voice was read as video pieces.
        val (server, hen, bot) = paired("testbot")
        val room = room(server, hen)
        hen.work.launch { hen.talk.press("testbot") }
        advanceTimeBy(500)
        assertEquals(TalkPhase.TALKING, hen.state.talk.own?.phase)
        val id = hen.state.talk.own!!.clip
        room.mic.say(0, 12)
        advanceTimeBy(100)
        assertTrue(hen.talk.upgradeVideo())
        advanceTimeBy(100)
        hen.camera.film(0, 4_000)
        room.mic.say(12, 3)
        for (i in 1..4) hen.camera.film(i, 800)
        room.mic.say(15, 5)
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(5_000)
        val kept = hen.chat("testbot").single { it.id == id }
        assertTrue(kept.clip!!.video)
        val contents = hen.talk.clipContents(id)!!
        assertEquals(20, contents.audio.size, "the voice, before the switch too")
        contents.audio.forEachIndexed { i, p -> assertContentEquals(packets(0, 20)[i], p) }
        assertEquals(5, contents.frames.size, "the pictures from the switch")
        assertTrue(contents.frames[0].key)
        hen.stop()
        bot.stop()
    }

    @Test
    fun aVoicePushTurnedVideoWhileTheCameraStillOpensGetsItsPicturesOnceItIsReady() = runTest {
        // 2026-12-20, hen: "it's not playing the video": the camera wasn't ready at the switch, the copy had no pictures.
        val (server, hen, bot) = paired("testbot")
        val room = room(server, hen)
        hen.work.launch { hen.talk.press("testbot") }
        advanceTimeBy(500)
        val id = hen.state.talk.own!!.clip
        room.mic.say(0, 10)
        hen.camera.notReady = 2
        assertTrue(hen.talk.upgradeVideo())
        assertNull(hen.camera.onFrame, "not ready at the switch")
        advanceTimeBy(Talk.CAMERA_RETRY_MS * 3)
        hen.camera.film(0, 4_000)
        room.mic.say(10, 5)
        hen.camera.film(1, 800)
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(5_000)
        val contents = hen.talk.clipContents(id)!!
        assertEquals(15, contents.audio.size)
        assertEquals(2, contents.frames.size)
        assertTrue(contents.frames[0].key)
        hen.stop()
        bot.stop()
    }

    @Test
    fun aKeptVideoPushSendsTheTalkersWholeCopyAndTheListenerKeepsIt() = runTest {
        // 2026-12-20, hen: "is it possible to save the original video, before the streaming, is it possible that the
        // recipient will get this?", then "Yes, send my copy after".
        val (server, hen, bot) = paired("testbot")
        val room = room(server, hen)
        hen.talk.keepsVideo = { true }
        hen.work.launch { hen.talk.press("testbot", video = true) }
        advanceTimeBy(500)
        val id = hen.state.talk.own!!.clip
        hen.camera.film(0, 4_000)
        room.mic.say(0, 10)
        for (i in 1..4) hen.camera.film(i, 800)
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(5_000)
        val mine = hen.files.read(id)!!
        assertContentEquals(mine, server.files.values.single(), "my copy went up as it is, under its own id")
        assertTrue(hen.chat("testbot").single { it.id == id }.clip!!.whole)
        val theirs = bot.chat("hen").single { it.id == id }
        assertTrue(theirs.clip!!.whole)
        assertTrue(theirs.clip!!.video)
        assertContentEquals(mine, bot.files.read(id), "kept there in place of theirs")
        assertEquals(5, bot.talk.clipContents(id)!!.frames.size)
        hen.stop()
        bot.stop()
    }

    @Test
    fun aVideoPushSavedBySomeoneWhoSilencedMeComesToThemWithItsPictures() = runTest {
        // 2026-12-23, hen: "yes fix the push video issue": it was kept with its voice only, a black picture.
        val (server, hen, bot) = paired("testbot")
        val mine = room(server, hen)
        val theirs = room(server, bot)
        hen.talk.keepsVideo = { false }
        bot.messaging.live.warm("hen")
        advanceTimeBy(100)
        theirs.listener!!.joined("hen.1")
        hen.work.launch { hen.talk.press("testbot", video = true) }
        advanceTimeBy(500)
        val id = hen.state.talk.own!!.clip
        theirs.heard += "hen.1"
        advanceTimeBy(200)
        assertTrue("hen.1" in theirs.recording)
        hen.camera.film(0, 4_000)
        mine.mic.say(0, 10)
        theirs.says("hen.1", packets(0, 10))
        bot.talk.tellsMuted = { false }
        bot.talk.dismiss("hen")
        runCurrent()
        for (i in 1..4) hen.camera.film(i, 800)
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(5_000)
        val saved = bot.chat("hen").single { it.id == id }
        assertEquals(5, bot.talk.clipContents(id)!!.frames.size, "with its pictures")
        assertTrue(saved.clip!!.whole)
        assertEquals(false, saved.clip!!.heard)
        assertFalse(saved.read, "still not played")
        assertTrue(hen.chat("testbot").single { it.id == id }.clip!!.heardBy.values.none { it == HeardStatus.SAVED_DISMISSED }, "I'm not told")
        hen.stop()
        bot.stop()
    }

    @Test
    fun aVideoPushNobodyKeepsSendsNoCopy() = runTest {
        val (server, hen, bot) = paired("testbot")
        val room = room(server, hen)
        hen.work.launch { hen.talk.press("testbot", video = true) }
        advanceTimeBy(500)
        val id = hen.state.talk.own!!.clip
        hen.camera.film(0, 4_000)
        room.mic.say(0, 10)
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(5_000)
        assertTrue(server.files.isEmpty(), "nothing uploaded")
        hen.stop()
        bot.stop()
    }

    @Test
    fun aPushLetGoWhileStillConnectingSendsAndKeepsNothing() = runTest {
        val (server, hen, bot) = paired("testbot")
        val room = room(server, hen)
        room.joinTakes = 1_000
        hen.work.launch { hen.talk.press("testbot") }
        advanceTimeBy(200)
        assertEquals(TalkPhase.REQUESTING, hen.state.talk.own?.phase)
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(100)
        assertNull(hen.state.talk.own, "back to ready at once")
        advanceTimeBy(5_000)
        assertFalse(room.live, "the room joined after the release doesn't open the microphone")
        assertNull(hen.state.talk.own)
        assertTrue(hen.chat("testbot").isEmpty(), "nothing kept")
        assertTrue(server.completeClips.isEmpty())
        assertTrue(bot.speaker.played.isEmpty())
        hen.stop()
        bot.stop()
    }

    @Test
    fun aPushWhoseRoomCantBeReachedFailsWithNothingSent() = runTest {
        val (server, hen, bot) = paired("testbot")
        val room = room(server, hen)
        server.liveTalkFails = 1_000
        hen.work.launch { hen.talk.press("testbot") }
        advanceTimeBy(9_000)
        assertEquals(TalkPhase.REQUESTING, hen.state.talk.own?.phase, "still trying")
        advanceTimeBy(2_000)
        assertEquals(TalkPhase.REFUSED, hen.state.talk.own?.phase)
        assertEquals(OwnTalk.ROOM, hen.state.talk.own?.refusal)
        assertFalse(room.live)
        advanceTimeBy(3_000)
        assertNull(hen.state.talk.own, "the button is ready again")
        assertTrue(hen.chat("testbot").isEmpty())
        assertTrue(server.completeClips.isEmpty())
        hen.stop()
        bot.stop()
    }

    @Test
    fun aPushThatIsLiveInItsRoomGoesIntoTheRoomOnly() = runTest {
        val (server, hen, bot) = paired("testbot")
        val room = room(server, hen)
        hen.messaging.live.show("testbot")
        advanceTimeBy(100)
        assertEquals("testbot", hen.messaging.live.state.value.room)
        hen.work.launch { hen.talk.press("testbot") }
        advanceTimeBy(200)
        assertTrue(room.live, "the room's microphone is live")
        val id = hen.state.talk.own!!.clip
        // In the room, the room's microphone feeds the burst.
        room.mic.say(0, 10)
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(2_000)
        assertNull(hen.state.talk.own)
        assertFalse(id in server.completeClips, "no clip upload: the room carried it")
        assertTrue(server.clips[id].isNullOrEmpty())
        assertNotNull(hen.files.read(id), "kept on the talker's own phone")
        hen.stop()
        bot.stop()
    }

    @Test
    fun aPushWithTheOtherSideAwayUploadsNoClipEvenWhereTheOldClipUploadWasOn() = runTest {
        // Decision 9 (2026-11-27, hen: "push = LiveKit only, no upload fallback"): "Send through the server when
        // they're away" is gone. A phone that had it on (its old saved value still there) pushes into the room only,
        // and a chat that keeps its voice uploads no copy either: the server's buffer keeps it for whoever is away.
        val old = TalkPrefsStore().apply { putString("talk_clip_upload", "true") }
        val (server, hen, bot) = pairedPhones("testbot", henPrefs = old)
        hen.messaging.setTalkSettings(hen.state.talkSettings.copy(keepVoice = setOf("testbot")))
        advanceTimeBy(100)
        // testbot's app is stopped: not connected, not in the room.
        bot.stop()
        val room = room(server, hen)
        hen.messaging.live.show("testbot")
        advanceTimeBy(100)
        hen.work.launch { hen.talk.press("testbot") }
        advanceTimeBy(200)
        assertEquals(TalkPhase.TALKING, hen.state.talk.own?.phase)
        assertTrue(room.live, "into the room")
        val id = hen.state.talk.own!!.clip
        room.mic.say(0, 20)
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(2_000)
        assertNull(hen.state.talk.own)
        assertFalse(id in server.completeClips, "no clip upload")
        assertTrue(server.clips[id].isNullOrEmpty(), "not one segment went up")
        assertNotNull(hen.files.read(id), "kept on the talker's own phone")
        assertEquals("true", old.getString("talk_clip_upload"), "the old value is left, unread")
        hen.stop()
    }

    @Test
    fun aRoomLostDuringAPushEndsThePressWithNothingUploaded() = runTest {
        val (server, hen, bot) = paired("testbot")
        val room = room(server, hen)
        hen.messaging.live.show("testbot")
        advanceTimeBy(100)
        hen.work.launch { hen.talk.press("testbot") }
        advanceTimeBy(200)
        assertEquals(TalkPhase.TALKING, hen.state.talk.own?.phase)
        val id = hen.state.talk.own!!.clip
        room.mic.say(0, 15)
        advanceTimeBy(100)
        room.lose()
        advanceTimeBy(500)
        assertEquals(TalkPhase.REFUSED, hen.state.talk.own?.phase, "not shown live with nothing going out")
        assertEquals(OwnTalk.ROOM, hen.state.talk.own?.refusal)
        advanceTimeBy(3_000)
        assertNull(hen.state.talk.own)
        assertFalse(id in server.completeClips, "LiveKit only: what went into the room is the push")
        assertTrue(server.clips[id].isNullOrEmpty())
        assertNotNull(hen.files.read(id), "what was said until then is kept on the talker's own phone")
        hen.stop()
        bot.stop()
    }

    @Test
    fun aPushMutedPartwayThroughIsSavedWholeFromItsFirstWordAndTheRoomIsLeftAfterIt() = runTest {
        // 2026-11-29, hen: "so I could hear the start of the message".
        val (server, hen, bot) = paired("testbot")
        val room = room(server, bot)
        // Off screen, in hen's room (warmed).
        bot.messaging.live.warm("hen")
        advanceTimeBy(100)
        assertEquals("hen", bot.messaging.live.state.value.room)
        room.listener!!.joined("hen.1")
        // hen's push: its clip start (the key) and its floor; its voice is heard live.
        val key = ByteArray(32) { 3 }
        bot.talk.receiveClip("hen", "hen", com.chencohen.ptt.messaging.ClipContent(burstX, key, com.chencohen.ptt.messaging.ClipContent.BURST, sentAt = bot.clock), bot.clock, outgoingCopy = false)
        bot.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.STARTED, burstX, "hen", 1, peer = "hen", startedAt = bot.clock)))
        room.heard += "hen.1"
        advanceTimeBy(200)
        assertEquals(1, bot.messaging.live.state.value.heardCount, "heard live")
        assertTrue("hen.1" in room.recording, "kept from its start")
        room.says("hen.1", packets(0, 30))
        // Muted partway through: silenced, but the room stays for this push.
        bot.talk.dismiss("hen")
        runCurrent()
        assertTrue("hen.1" in room.silenced)
        assertEquals("hen", bot.messaging.live.state.value.room, "kept for the push going on")
        room.says("hen.1", packets(30, 20))
        // It ends: saved whole, and the room is left.
        bot.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.ENDED, burstX, "hen", 1, peer = "hen")))
        advanceTimeBy(500)
        assertNull(bot.messaging.live.state.value.room, "left once it ended")
        assertTrue(burstX in bot.state.talk.dismissedClips)
        val message = bot.chat("hen").single { it.id == burstX }
        assertEquals(true, message.clip?.kept)
        assertEquals(false, message.clip?.heard, "not heard")
        assertFalse(message.read, "unplayed")
        assertEquals(50L * TalkAudioFormat.FRAME_MS, message.clip?.durationMs)
        assertTrue(HeardStatus.SAVED_DISMISSED in bot.host.notifiedWhy, "a silent missed push")
        assertTrue(bot.speaker.played.isEmpty(), "nothing played")
        // Played later: from its first word.
        bot.talk.play(burstX)
        advanceTimeBy(2_000)
        assertEquals(50, bot.speaker.played.single().size)
        assertContentEquals(packets(0, 1).single(), bot.speaker.played.single().first())
        hen.stop()
        bot.stop()
    }

    @Test
    fun aPushHeardLiveAndNotMutedKeepsNoSecondCopy() = runTest {
        val (server, hen, bot) = paired("testbot")
        val room = room(server, bot)
        bot.messaging.live.warm("hen")
        advanceTimeBy(100)
        room.listener!!.joined("hen.1")
        bot.talk.receiveClip("hen", "hen", com.chencohen.ptt.messaging.ClipContent(burstX, ByteArray(32) { 3 }, com.chencohen.ptt.messaging.ClipContent.BURST, sentAt = bot.clock), bot.clock, outgoingCopy = false)
        bot.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.STARTED, burstX, "hen", 1, peer = "hen", startedAt = bot.clock)))
        room.heard += "hen.1"
        advanceTimeBy(200)
        room.says("hen.1", packets(0, 30))
        bot.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.ENDED, burstX, "hen", 1, peer = "hen")))
        advanceTimeBy(500)
        assertFalse("hen.1" in room.recording, "stopped at its end")
        assertNull(bot.files.read(burstX), "what was kept of it is dropped")
        assertEquals(true, bot.chat("hen").single { it.id == burstX }.clip?.heard)
        hen.stop()
        bot.stop()
    }

    @Test
    fun aTalkerWhoseVoiceComesLateInTheRoomIsHeardLiveNotSilenced() = runTest {
        // Silenced for good 400 ms after the start, with no clip to play instead (room only): not heard at all.
        val (server, hen, bot) = paired("testbot")
        val room = room(server, bot)
        bot.messaging.live.show("hen")
        advanceTimeBy(100)
        room.listener!!.joined("hen.1")
        bot.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.STARTED, burstX, "hen", 1, peer = "hen", startedAt = bot.clock)))
        advanceTimeBy(1_200)
        assertTrue(room.silenced.isEmpty(), "still waited for: nothing else has come")
        assertNull(bot.state.talk.playing)
        // Their microphone opens now (its track was only just published).
        room.heard += "hen.1"
        advanceTimeBy(100)
        assertEquals(1, bot.messaging.live.state.value.heardCount, "heard live")
        assertTrue(room.silenced.isEmpty())
        assertTrue(bot.address to burstX in server.talkAcks, "the server was told this phone has it: no FCM wake")
        hen.stop()
        bot.stop()
    }

    @Test
    fun inTheRoomAClipThatPlaysInsteadOfTheLiveVoiceStartsAtItsFirstWord() = runTest {
        // While the phone waited for the live voice, the clip's first segments were taken unplayed.
        val (server, hen, bot) = paired("testbot")
        val room = room(server, bot)
        bot.messaging.live.show("hen")
        advanceTimeBy(100)
        room.listener!!.joined("hen.1")
        // hen's push goes by its clip (hen's phone has no room here); its voice never comes through bot's room.
        hen.work.launch { hen.talk.press("testbot") }
        advanceTimeBy(100)
        hen.mic.say(0, 25)
        advanceTimeBy(1_000)
        hen.work.launch { hen.talk.release() }
        // Not until idle: a room on screen is kept, and checked once a minute for ever.
        advanceTimeBy(5_000)
        assertEquals(listOf("hen.1"), room.silenced, "its live audio, if it came late, wouldn't play over the clip")
        assertEquals(25, bot.speaker.played.single().size)
        bot.speaker.played.single().forEachIndexed { i, p -> assertContentEquals(packets(0, 25)[i], p) }
        hen.stop()
        bot.stop()
    }

    @Test
    fun aWokenPushWithNothingToPlayStopsPlaying() = runTest {
        // 2026-12-14, hen on the S25: "sharon no longer pushing, it looks she is still pushing". Her push went into the
        // room only (no clip); hen's phone, off screen, was woken for it and readied to play after its floor had ended.
        // Nothing of it ever came, and its playback waited for ever, so Hang up showed her live.
        val (server, hen, bot) = paired("testbot")
        hen.controller.stop()
        advanceUntilIdle()
        hen.work.launch { hen.messaging.wake() }
        advanceTimeBy(1_000)
        hen.host.takes = 8_000
        server.clips[burstX] = mutableListOf()
        server.completeClips += burstX
        theyStart(hen)
        theyRelease(hen)
        repeat(10) {
            hen.clock += 1_000
            advanceTimeBy(1_000)
        }
        runCurrent()
        assertEquals(1, hen.host.prepared, "woken for it")
        assertEquals(1, hen.speaker.played.size, "its playback began")
        repeat(5) {
            hen.clock += 1_000
            advanceTimeBy(1_000)
        }
        runCurrent()
        assertNull(hen.state.talk.playing, "nothing came: no longer playing")
        hen.stop()
        bot.stop()
    }

    @Test
    fun whatComesWhileAPhoneOffScreenReadiesToPlayIsPlayedFromItsFirstWord() = runTest {
        // Readying to play off screen takes seconds (a talk session); the segments that came meanwhile were skipped.
        val (_, hen, dana) = paired()
        dana.controller.stop()
        advanceUntilIdle()
        // Woken and connected, off screen (the wake keeps the connection while a burst plays).
        dana.work.launch { dana.messaging.wake() }
        advanceTimeBy(1_000)
        dana.host.takes = 2_000
        hen.work.launch { hen.talk.press("dana") }
        advanceTimeBy(100)
        hen.mic.say(0, 20)
        advanceTimeBy(500)
        hen.mic.say(20, 10)
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(10_000)
        assertEquals(1, dana.host.prepared)
        assertEquals(30, dana.speaker.played.single().size)
        assertContentEquals(packets(0, 1).single(), dana.speaker.played.single().first())
        hen.stop()
        dana.stop()
    }

    private val burstX = "ab".repeat(16)

    /** testbot's floor starts on hen's phone, as the server tells it. */
    private fun TestScope.theyStart(hen: TalkPhone, burst: String = burstX) {
        hen.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.STARTED, burst, "testbot", 1, peer = "testbot", startedAt = hen.clock)))
        runCurrent()
    }

    /** [seconds] go by on hen's phone, testbot beating once a second when [beating]. */
    private fun TestScope.seconds(hen: TalkPhone, seconds: Int, beating: Boolean, burst: String = burstX) = repeat(seconds) {
        hen.clock += 1_000
        if (beating) hen.talk.onBeat("testbot.1", burst)
        advanceTimeBy(1_000)
        runCurrent()
    }

    private fun TalkPhone.live(burst: String = burstX) = state.talk.talking["testbot"].orEmpty().any { it.clip == burst }

    /** testbot's floor ends on hen's phone as released (a renewal and a Stop look the same). */
    private fun TestScope.theyRelease(hen: TalkPhone, burst: String = burstX) {
        hen.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.ENDED, burst, "testbot", 1, peer = "testbot", endReason = com.chencohen.ptt.relay.TalkEndReason.RELEASED)))
        runCurrent()
    }

    private fun TalkPhone.theirs() = state.talk.talking["testbot"].orEmpty()

    @Test
    fun aHandsFreeRenewalKeepsThemOnTheRowAndHandsFree() = runTest {
        val (_, hen, bot) = paired("testbot")
        theyStart(hen)
        hen.talk.onBeat("testbot.1", burstX, handsFree = true)
        runCurrent()
        val since = hen.theirs().single().handsFreeSince
        // No hands-free beat for longer than the run's gap: only the held floor says they are hands-free.
        hen.clock += 6_000
        theyRelease(hen)
        assertTrue(hen.theirs().single().handsFree, "still shown right after the floor's end")
        // The room's "stopped" and a late beat of the ended burst change nothing.
        hen.talk.onStopped("testbot.1")
        hen.talk.onBeat("testbot.1", burstX, handsFree = true)
        hen.clock += 900
        advanceTimeBy(900)
        assertEquals(1, hen.theirs().size)
        val renewal = "cd".repeat(16)
        theyStart(hen, renewal)
        val after = hen.theirs().single()
        assertEquals(renewal, after.clip)
        assertTrue(after.handsFree)
        assertEquals(since, after.handsFreeSince)
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(renewal, hen.theirs().single().clip, "the old floor's hold takes nothing of the new one")
        hen.stop()
        bot.stop()
    }

    @Test
    fun theRoomSayingTheyStoppedBeforeTheFloorsEndStillHoldsThem() = runTest {
        val (_, hen, bot) = paired("testbot")
        theyStart(hen)
        hen.talk.onBeat("testbot.1", burstX, handsFree = true)
        runCurrent()
        hen.talk.onStopped("testbot.1")
        runCurrent()
        assertTrue(hen.theirs().single().handsFree, "a renewal mutes too: still shown before the floor's end")
        hen.clock += 100
        advanceTimeBy(100)
        theyRelease(hen)
        assertTrue(hen.theirs().single().handsFree)
        theyStart(hen, "cd".repeat(16))
        advanceTimeBy(3_000)
        runCurrent()
        assertEquals("cd".repeat(16), hen.theirs().single().clip)
        hen.stop()
        bot.stop()
    }

    @Test
    fun aHandsFreeMicrophoneThatStaysQuietEndsAfterTheHold() = runTest {
        val (_, hen, bot) = paired("testbot")
        theyStart(hen)
        hen.talk.onBeat("testbot.1", burstX, handsFree = true)
        runCurrent()
        hen.talk.onStopped("testbot.1")
        advanceTimeBy(Talk.RENEW_HOLD_MS + 100)
        runCurrent()
        assertFalse(hen.live())
        hen.stop()
        bot.stop()
    }

    @Test
    fun aHandsFreeStopEndsAfterTheHold() = runTest {
        val (_, hen, bot) = paired("testbot")
        theyStart(hen)
        hen.talk.onBeat("testbot.1", burstX, handsFree = true)
        runCurrent()
        theyRelease(hen)
        advanceTimeBy(Talk.RENEW_HOLD_MS - 100)
        runCurrent()
        assertTrue(hen.live())
        advanceTimeBy(200)
        runCurrent()
        assertFalse(hen.live())
        hen.stop()
        bot.stop()
    }

    private fun TestScope.theySayStopped(hen: TalkPhone, burst: String = burstX) {
        hen.talk.onBeat("testbot.1", burst, stopped = true)
        runCurrent()
    }

    @Test
    fun aStopSaidBeforeTheirFloorsNewsKeepsThemOffTheRow() = runTest {
        // 2026-12-13, hen: Sharon looked like she was pushing when she wasn't. The room's word that she stopped came
        // before the floor's news on /ws, and that floor's end never came.
        val (_, hen, bot) = paired("testbot")
        theySayStopped(hen)
        theyStart(hen)
        assertFalse(hen.live(), "they already said this push stopped")
        // Their next push shows as always.
        val next = "cd".repeat(16)
        theyStart(hen, next)
        assertTrue(hen.live(next))
        hen.stop()
        bot.stop()
    }

    @Test
    fun aSaidStopEndsAHandsFreePushAtOnce() = runTest {
        val (_, hen, bot) = paired("testbot")
        theyStart(hen)
        hen.talk.onBeat("testbot.1", burstX, handsFree = true)
        runCurrent()
        // Through the room first, then the floor's end.
        theySayStopped(hen)
        assertFalse(hen.live(), "gone before the floor's end")
        hen.talk.onBeat("testbot.1", burstX, handsFree = true)
        assertFalse(hen.live(), "a late beat doesn't bring it back")
        theyRelease(hen)
        assertFalse(hen.live(), "not held")
        hen.stop()
        bot.stop()
    }

    @Test
    fun aSaidStopAfterTheFloorsEndEndsTheHoldAtOnce() = runTest {
        val (_, hen, bot) = paired("testbot")
        theyStart(hen)
        hen.talk.onBeat("testbot.1", burstX, handsFree = true)
        runCurrent()
        theyRelease(hen)
        assertTrue(hen.live())
        theySayStopped(hen)
        assertFalse(hen.live())
        hen.stop()
        bot.stop()
    }

    @Test
    fun theStopMessageIsSealedAndReadOnlyWithTheKey() {
        val key = ByteArray(32) { 3 }
        val said = TalkBeat.read(key, TalkBeat.sealStopped(key, burstX, Random(5)))
        assertEquals(TalkBeat.Beat(burstX, handsFree = false, stopped = true), said)
        assertNull(TalkBeat.openAny(key, TalkBeat.sealStopped(key, burstX, Random(6))), "an older app opens none of it")
        assertNull(TalkBeat.read(ByteArray(32) { 9 }, TalkBeat.sealStopped(key, burstX, Random(7))))
    }

    @Test
    fun aHeldDownVoicePushEndsAtOnce() = runTest {
        val (_, hen, bot) = paired("testbot")
        theyStart(hen)
        seconds(hen, 1, beating = true)
        theyRelease(hen)
        assertFalse(hen.live())
        hen.stop()
        bot.stop()
    }

    @Test
    fun aSilentHoldStaysLiveWhileItsBeatsCome() = runTest {
        val (_, hen, bot) = paired("testbot")
        theyStart(hen)
        // Twenty seconds held without a word: beats only (no audio, no segments).
        seconds(hen, 20, beating = true)
        assertTrue(hen.live(), "still live: they are still pushing")
        hen.stop()
        bot.stop()
    }

    @Test
    fun whenTheBeatsStopLiveEndsWithinThreeSeconds() = runTest {
        val (_, hen, bot) = paired("testbot")
        theyStart(hen)
        seconds(hen, 3, beating = true)
        assertTrue(hen.live())
        seconds(hen, 2, beating = false)
        assertTrue(hen.live(), "two seconds without a beat: still live")
        seconds(hen, 2, beating = false)
        assertFalse(hen.live(), "gone by about three seconds after the last beat")
        hen.stop()
        bot.stop()
    }

    @Test
    fun aLostEndFrameIsCaughtByTheWatchdogAndAResumedTalkerComesBack() = runTest {
        val (_, hen, bot) = paired("testbot")
        theyStart(hen)
        seconds(hen, 2, beating = true)
        // They let go; the ENDED frame never arrives.
        seconds(hen, 4, beating = false)
        assertFalse(hen.live(), "cleared by the watchdog")
        assertTrue(hen.state.talk.newestIn("testbot") == null)
        // A beat of the same burst again (it was only the network): live again.
        seconds(hen, 1, beating = true)
        assertTrue(hen.live(), "back on the live row")
        // And its real end clears it at once, for good.
        hen.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.ENDED, burstX, "testbot", 1, peer = "testbot", endReason = com.chencohen.ptt.relay.TalkEndReason.RELEASED)))
        runCurrent()
        assertFalse(hen.live())
        seconds(hen, 1, beating = true)
        assertFalse(hen.live(), "a late beat after the end doesn't bring it back")
        hen.stop()
        bot.stop()
    }

    @Test
    fun theirMicrophoneGoingQuietInTheRoomEndsLiveAtOnce() = runTest {
        val (_, hen, bot) = paired("testbot")
        theyStart(hen)
        seconds(hen, 1, beating = true)
        hen.talk.onStopped("testbot.1")
        runCurrent()
        assertFalse(hen.live(), "muted, unpublished or left the room: not live")
        hen.stop()
        bot.stop()
    }

    @Test
    fun anOlderTalkerWithoutBeatsIsLeftToItsFloorsEnd() = runTest {
        val (_, hen, bot) = paired("testbot")
        theyStart(hen)
        // No beat and no segment ever: the watchdog doesn't watch it (an older app heard only in the room).
        seconds(hen, 10, beating = false)
        assertTrue(hen.live())
        hen.stop()
        bot.stop()
    }

    @Test
    fun afterAReconnectAFloorWithNoRecentSignIsDropped() = runTest {
        val (_, hen, bot) = paired("testbot")
        theyStart(hen)
        seconds(hen, 1, beating = true)
        // /ws dropped for a while (the ENDED may have gone by), then came back.
        hen.clock += 5_000
        hen.talk.reconnected()
        runCurrent()
        assertFalse(hen.live(), "not kept as live from before the drop")
        hen.stop()
        bot.stop()
    }

    @Test
    fun aLockToHandsFreeIsBeatenAtOnceNotWithTheNextBeat() {
        // 2026-12-09: the other phone saw my lock only with the next beat (and, after a start, only with the renewal):
        // a change of what the beat says goes out at once.
        val held = TalkBeat.Says(handsFree = false, video = false)
        val free = TalkBeat.Says(handsFree = true, video = false)
        val video = TalkBeat.Says(handsFree = true, video = true)
        assertTrue(TalkBeat.due(null, 0L, held, 10_000), "the first beat")
        assertFalse(TalkBeat.due(held, 10_000, held, 10_300), "the same a moment later: the next one in its second")
        assertTrue(TalkBeat.due(held, 10_000, free, 10_300), "locked: at once")
        assertTrue(TalkBeat.due(free, 10_300, video, 10_400), "the camera on: at once")
        assertTrue(TalkBeat.due(video, 10_400, video, 11_400), "a second later: the periodic one")
    }

    @Test
    fun beatsSealAndOpenOnlyWithTheTalkersKey() {
        val key = ByteArray(32) { it.toByte() }
        val sealed = TalkBeat.seal(key, burstX, Random(3))
        assertEquals(burstX, TalkBeat.open(key, sealed))
        assertNull(TalkBeat.open(ByteArray(32) { 9 }, sealed))
        sealed[sealed.size - 1] = (sealed[sealed.size - 1].toInt() xor 1).toByte()
        assertNull(TalkBeat.open(key, sealed))
    }

    @Test
    fun aHandsFreeBeatOpensOnlyAsHandsFreeSoOlderAppsIgnoreIt() {
        val key = ByteArray(32) { it.toByte() }
        val plain = TalkBeat.seal(key, burstX, Random(3))
        val handsFree = TalkBeat.seal(key, burstX, Random(4), handsFree = true)
        assertEquals(burstX to false, TalkBeat.openAny(key, plain))
        assertEquals(burstX to true, TalkBeat.openAny(key, handsFree))
        // An older app opens only the plain beat: the hands-free one, sent beside it, is nothing to it.
        assertNull(TalkBeat.open(key, handsFree))
        assertNull(TalkBeat.openAny(ByteArray(32) { 9 }, handsFree))
    }

    @Test
    fun theirHandsFreeBeatsMarkThemHandsFreeAndARenewalStartsHandsFree() = runTest {
        val (_, hen, bot) = paired("testbot")
        theyStart(hen)
        hen.talk.onBeat("testbot.1", burstX)
        runCurrent()
        assertFalse(hen.state.talk.newestIn("testbot")!!.handsFree, "holding Push: not hands-free")
        hen.talk.onBeat("testbot.1", burstX, handsFree = true)
        runCurrent()
        assertTrue(hen.state.talk.newestIn("testbot")!!.handsFree)
        assertTrue(hen.state.talk.talking["testbot"]!!.single().handsFree)
        // The renewal (a new burst a moment later) is hands-free from its start, before its own first beat.
        val renewal = "cd".repeat(16)
        hen.clock += 1_000
        theyStart(hen, renewal)
        assertTrue(hen.state.talk.newestIn("testbot")!!.let { it.clip == renewal && it.handsFree })
        hen.stop()
        bot.stop()
    }

    @Test
    fun theirHandsFreeStartIsKeptAcrossTheirRenewals() = runTest {
        // 2026-11-29, hen: the joined pill's clock is the call's time, from when the last of us went hands-free.
        val (_, hen, bot) = paired("testbot")
        theyStart(hen)
        assertEquals(0L, hen.state.talk.newestIn("testbot")!!.handsFreeSince, "holding Push: no hands-free start")
        hen.clock += 2_000
        val went = hen.clock
        hen.talk.onBeat("testbot.1", burstX, handsFree = true)
        runCurrent()
        assertEquals(went, hen.state.talk.newestIn("testbot")!!.handsFreeSince)
        // Its next beats don't move it, nor does the renewal (a new burst a moment later).
        hen.clock += 1_000
        hen.talk.onBeat("testbot.1", burstX, handsFree = true)
        val renewal = "cd".repeat(16)
        hen.clock += 1_000
        theyStart(hen, renewal)
        assertEquals(went, hen.state.talk.newestIn("testbot")!!.let { assertEquals(renewal, it.clip); it.handsFreeSince })
        hen.clock += 1_000
        hen.talk.onBeat("testbot.1", renewal, handsFree = true)
        runCurrent()
        assertEquals(went, hen.state.talk.newestIn("testbot")!!.handsFreeSince)
        // Hands-free again long after: a new start.
        val later = "ef".repeat(16)
        hen.clock += 60_000
        theyStart(hen, later)
        assertEquals(0L, hen.state.talk.newestIn("testbot")!!.handsFreeSince)
        hen.talk.onBeat("testbot.1", later, handsFree = true)
        runCurrent()
        assertEquals(hen.clock, hen.state.talk.newestIn("testbot")!!.handsFreeSince)
        hen.stop()
        bot.stop()
    }

    @Test
    fun theHandsFreeSinceBeatCarriesItsAgeAndOlderBeatsStillOpen() {
        val key = ByteArray(32) { it.toByte() }
        val since = TalkBeat.sealSince(key, burstX, 23_456L, Random(5))
        assertEquals(TalkBeat.Beat(burstX, true, 23_456L), TalkBeat.read(key, since))
        // An older app (open, openAny) sees nothing in it; the older kinds read as before, with no age.
        assertNull(TalkBeat.open(key, since))
        assertNull(TalkBeat.openAny(key, since))
        assertEquals(TalkBeat.Beat(burstX, false), TalkBeat.read(key, TalkBeat.seal(key, burstX, Random(6))))
        assertEquals(TalkBeat.Beat(burstX, true), TalkBeat.read(key, TalkBeat.seal(key, burstX, Random(7), handsFree = true)))
        assertNull(TalkBeat.read(ByteArray(32) { 9 }, since))
    }

    @Test
    fun aTalkerWhoPausesAndResumesKeepsTheirFirstHandsFreeStartAndTheCallTime() = runTest {
        // testbot hands-free in our chat, paused ~23 s for a push of theirs elsewhere, then back (2026-11-30, hen: the
        // call time counts from the first hands-free start, the same everywhere).
        val (_, hen, bot) = paired("testbot")
        theyStart(hen)
        val first = hen.clock
        hen.talk.onBeat("testbot.1", burstX, handsFree = true, handsFreeAgeMs = 0L)
        runCurrent()
        assertEquals(first, hen.state.talk.newestIn("testbot")!!.handsFreeSince)
        assertEquals(first, hen.state.talk.callSince["testbot"])
        hen.clock += 10_000
        hen.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.ENDED, burstX, "testbot", 1, peer = "testbot")))
        runCurrent()
        // Away for 23 s: longer than the run gap, so their call ends here meanwhile.
        hen.clock += 23_000
        advanceTimeBy(23_000)
        runCurrent()
        val back = "cd".repeat(16)
        theyStart(hen, back)
        // Their beats say how long ago their run went hands-free: 33 s.
        hen.talk.onBeat("testbot.1", back, handsFree = true, handsFreeAgeMs = hen.clock - first)
        hen.talk.onBeat("testbot.1", back, handsFree = true)
        runCurrent()
        assertEquals(first, hen.state.talk.newestIn("testbot")!!.handsFreeSince, "their first hands-free start, not their return")
        assertEquals(first, hen.state.talk.callSince["testbot"], "the call time from the first start")
        hen.clock += 1_000
        hen.talk.onBeat("testbot.1", back, handsFree = true, handsFreeAgeMs = hen.clock - first)
        runCurrent()
        assertEquals(first, hen.state.talk.callSince["testbot"])
        hen.stop()
        bot.stop()
    }

    @Test
    fun anOlderTalkersHandsFreeBeatsStillStartTheirOwnTimeAfterAGap() = runTest {
        // No age in their beats (an older app): as before, a return after the gap is a new start.
        val (_, hen, bot) = paired("testbot")
        theyStart(hen)
        hen.talk.onBeat("testbot.1", burstX, handsFree = true)
        runCurrent()
        hen.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.ENDED, burstX, "testbot", 1, peer = "testbot")))
        hen.clock += 23_000
        advanceTimeBy(23_000)
        runCurrent()
        val back = "cd".repeat(16)
        theyStart(hen, back)
        hen.talk.onBeat("testbot.1", back, handsFree = true)
        runCurrent()
        assertEquals(hen.clock, hen.state.talk.newestIn("testbot")!!.handsFreeSince)
        hen.stop()
        bot.stop()
    }

    @Test
    fun aBufferedPushWhoseKeyIsLateStopsBeingLiveAndBecomesAMissedPushWhenTheKeyComes() = runTest {
        val (_, hen, bot) = paired("testbot")
        val id = "cd".repeat(16)
        bot.talk.bufferReader = object : Talk.BufferReader {
            override suspend fun read(blobId: String, chat: String, talker: String, codec: String, onAudio: (ByteArray) -> Unit, onVideo: (TalkVideo.Frame) -> Unit) {
                packets(0, 25).forEach(onAudio)
            }
        }
        // hen's floor starts and ends; the server's buffered copy comes, but not the key's message.
        bot.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.STARTED, id, "hen", 1, peer = "hen", startedAt = bot.clock)))
        runCurrent()
        bot.talk.onFrame(com.chencohen.ptt.relay.BufferedTalkFrame(com.chencohen.ptt.relay.BufferedTalk(blobId = "b1", talker = "hen.1", peer = "hen", burstId = id)))
        bot.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.ENDED, id, "hen", 1, peer = "hen", endReason = com.chencohen.ptt.relay.TalkEndReason.RELEASED)))
        advanceTimeBy(10_000)
        runCurrent()
        assertNull(bot.state.talk.playing, "not shown live while its key is missing")
        assertTrue(bot.state.talk.talking.isEmpty())
        // Held in the encrypted store (not memory): an app restart doesn't lose it.
        assertNotNull(bot.messaging.store.lateKey(id))
        // The key's message comes late: a missed push, whole, to play.
        val key = ByteArray(com.chencohen.ptt.talk.ClipCrypto.KEY_BYTES) { 5 }
        bot.talk.receiveClip("hen", "hen", com.chencohen.ptt.messaging.ClipContent(id, key, com.chencohen.ptt.messaging.ClipContent.BURST, bot.clock), bot.clock, outgoingCopy = false)
        advanceUntilIdle()
        val m = bot.chat("hen").single { it.id == id }
        assertTrue(m.clip!!.kept, "kept from the held copy")
        assertEquals(500L, m.clip!!.durationMs)
        assertFalse(m.read)
        assertTrue(id in bot.host.notified, "a missed-push notification")
        assertNull(bot.messaging.store.lateKey(id), "gone from the store once it is the clip")
        hen.stop()
        bot.stop()
    }

    @Test
    fun aPushKeptOnTheServerWhileThisPhoneWasAwayBecomesAMissedPushBubble() = runTest {
        // 2026-11-30 (testbots): testbot2's app was stopped while testbot pushed; told on connecting, it read the
        // server's copy, but each frame was added on a coroutine of its own after the last segment was made, so the
        // push was kept as nothing, and an unheard push showed no row at all.
        val (_, hen, bot) = paired("testbot")
        val id = "cd".repeat(16)
        bot.talk.bufferReader = object : Talk.BufferReader {
            override suspend fun read(blobId: String, chat: String, talker: String, codec: String, onAudio: (ByteArray) -> Unit, onVideo: (TalkVideo.Frame) -> Unit) {
                packets(0, 25).forEach(onAudio)
            }
        }
        val key = ByteArray(com.chencohen.ptt.talk.ClipCrypto.KEY_BYTES) { 5 }
        val sentAt = bot.clock
        bot.talk.receiveClip("hen", "hen", com.chencohen.ptt.messaging.ClipContent(id, key, com.chencohen.ptt.messaging.ClipContent.BURST, sentAt), sentAt, outgoingCopy = false)
        bot.clock += 60_000
        advanceTimeBy(60_000)
        runCurrent()
        bot.talk.onFrame(com.chencohen.ptt.relay.BufferedTalkFrame(com.chencohen.ptt.relay.BufferedTalk(blobId = "b1", talker = "hen.1", peer = "hen", burstId = id, startedAt = sentAt)))
        advanceUntilIdle()
        val m = bot.chat("hen").single { it.id == id }
        assertTrue(m.clip!!.kept, "kept whole")
        assertEquals(500L, m.clip!!.durationMs, "all of it")
        assertTrue(m.clip!!.missed, "neither played nor heard: missed")
        assertNull(bot.state.talk.playing, "too old to play by itself")
        // Told again (the server didn't note it read yet): nothing more.
        bot.talk.onFrame(com.chencohen.ptt.relay.BufferedTalkFrame(com.chencohen.ptt.relay.BufferedTalk(blobId = "b1", talker = "hen.1", peer = "hen", burstId = id, startedAt = sentAt)))
        advanceUntilIdle()
        assertEquals(500L, bot.chat("hen").single { it.id == id }.clip!!.durationMs)
        hen.stop()
        bot.stop()
    }

    @Test
    fun anOldKeptPushToldWithoutItsBurstIdIsNotPutOnTheNewestPush() = runTest {
        // Kept before the server noted burst ids, and told on connecting: it can't be matched, so it is left alone.
        val (_, hen, bot) = paired("testbot")
        var read = false
        bot.talk.bufferReader = object : Talk.BufferReader {
            override suspend fun read(blobId: String, chat: String, talker: String, codec: String, onAudio: (ByteArray) -> Unit, onVideo: (TalkVideo.Frame) -> Unit) {
                read = true
            }
        }
        bot.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.STARTED, "cd".repeat(16), "hen", 1, peer = "hen", startedAt = bot.clock)))
        runCurrent()
        bot.talk.onFrame(com.chencohen.ptt.relay.BufferedTalkFrame(com.chencohen.ptt.relay.BufferedTalk(blobId = "old", talker = "hen.1", peer = "hen", startedAt = bot.clock - 3_600_000)))
        advanceUntilIdle()
        assertFalse(read, "not read onto the newest push")
        hen.stop()
        bot.stop()
    }
    // ---- "Playing now" through the room (RoomHeard), ahead of the chat message.

    private val roomKey = ByteArray(32) { 6 }

    @Test
    fun aRoomSignalShowsTheStateAtOnceWithoutTouchingTheStoredRecord() = runTest {
        val (server, hen, bot) = paired("testbot")
        bot.stop()
        room(server, hen)
        hen.messaging.live.show("testbot")
        advanceTimeBy(100)
        // Still holding Push: no row in the store yet, the burst is the press itself (the signal can beat the grant).
        hen.work.launch { hen.talk.press("testbot") }
        advanceTimeBy(300)
        val id = hen.state.talk.own!!.clip
        assertNull(hen.state.talk.heard[id])
        hen.talk.onRoomHeard("testbot", "testbot.1", id, HeardStatus.SAVED_ASLEEP)
        runCurrent()
        assertEquals(mapOf("testbot" to HeardStatus.SAVED_ASLEEP), hen.state.talk.heard[id])
        hen.talk.onRoomHeard("testbot", "testbot.1", id, HeardStatus.HEARING)
        runCurrent()
        assertEquals(mapOf("testbot" to HeardStatus.HEARING), hen.state.talk.heard[id], "in the order they come")
        assertTrue(hen.chat("testbot").none { it.clip?.heardBy.orEmpty().isNotEmpty() }, "the record is the chat message's")
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(2_000)
        hen.stop()
    }

    @Test
    fun aRoomSignalThenAChatMessageSavedBecomesSaved() = runTest {
        val (_, hen, bot) = paired("testbot")
        val id = push(hen)
        assertEquals(HeardStatus.HEARING, hen.state.talk.heard[id]?.get("testbot"))
        hen.talk.takeHeard("testbot", com.chencohen.ptt.messaging.TalkHeardContent(id, HeardStatus.SAVED_DISMISSED))
        runCurrent()
        assertEquals(HeardStatus.SAVED_DISMISSED, hen.state.talk.heard[id]?.get("testbot"), "the chat message always applies")
        assertEquals(mapOf("testbot" to HeardStatus.SAVED_DISMISSED), hen.chat("testbot").single { it.id == id }.clip?.heardBy)
        hen.stop()
        bot.stop()
    }

    @Test
    fun aRoomSignalForAnUnknownBurstAnotherChatOrMyOwnOtherDeviceIsDropped() = runTest {
        val (_, hen, bot) = paired("testbot")
        bot.stop()
        hen.work.launch { hen.talk.press("testbot") }
        advanceUntilIdle()
        val id = hen.state.talk.own!!.clip
        hen.talk.onRoomHeard("testbot", "testbot.1", "cd".repeat(16), HeardStatus.HEARING)
        runCurrent()
        hen.talk.onRoomHeard("dana", "testbot.1", id, HeardStatus.HEARING)
        runCurrent()
        hen.talk.onRoomHeard("testbot", "hen.2", id, HeardStatus.HEARING)
        runCurrent()
        hen.talk.onRoomHeard("testbot", "testbot.1", "not an id", HeardStatus.HEARING)
        runCurrent()
        hen.talk.onRoomHeard("testbot", "testbot.1", id, 0)
        runCurrent()
        assertTrue(hen.state.talk.heard.isEmpty())
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        hen.stop()
    }

    @Test
    fun aListenerPlayingALiveVoiceSendsNoRoomSignalTheTalkerSeesThemInTheRoom() = runTest {
        val (server, hen, bot) = paired("testbot")
        val room = room(server, bot)
        bot.messaging.live.takeKey("hen", "hen.1", com.chencohen.ptt.messaging.TalkKeyContent(roomKey, 1))
        bot.messaging.live.show("hen")
        advanceTimeBy(100)
        room.listener!!.joined("hen.1")
        bot.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.STARTED, burstX, "hen", 1, peer = "hen", startedAt = bot.clock)))
        room.heard += "hen.1"
        advanceTimeBy(200)
        assertEquals(1, bot.messaging.live.state.value.heardCount, "heard live")
        assertTrue(room.heardSent.isEmpty(), "the first HEARING is no news")
        hen.stop()
        bot.stop()
    }

    @Test
    fun aSavedPushIsToldThroughTheRoomOnce() = runTest {
        val (server, hen, bot) = paired("testbot")
        val room = room(server, bot)
        bot.messaging.live.takeKey("hen", "hen.1", com.chencohen.ptt.messaging.TalkKeyContent(roomKey, 1))
        bot.messaging.live.show("hen")
        room.listener!!.joined("hen.1")
        bot.messaging.setHear(Hear.DND)
        advanceTimeBy(500)
        bot.talk.onFrame(com.chencohen.ptt.relay.TalkStateFrame(com.chencohen.ptt.relay.TalkState(TalkEvent.STARTED, burstX, "hen", 1, peer = "hen", startedAt = bot.clock)))
        room.heard += "hen.1"
        advanceTimeBy(500)
        assertEquals(HeardStatus.SAVED_DND, bot.host.notifiedWhy.lastOrNull())
        assertEquals(RoomHeard.Heard(burstX, HeardStatus.SAVED_DND), RoomHeard.open(roomKey, "testbot.1", room.heardSent.single()))
        hen.stop()
        bot.stop()
    }

    @Test
    fun inAGroupOnlyTheMemberWhoSavesItSendsTheRoomSignal() = runTest {
        val server = FakeServer()
        val hen = TalkPhone(server, "hen", this, 1)
        val dana = TalkPhone(server, "dana", this, 2)
        val sharon = TalkPhone(server, "sharon", this, 3)
        val id = "g1".padEnd(32, '0')
        server.groups[id] = FakeServer.FakeGroup(id, "hen", mutableListOf("hen", "dana", "sharon"))
        listOf(hen, dana, sharon).forEach { it.controller.start() }
        advanceUntilIdle()
        val chat = "#$id"
        val danaRoom = room(server, dana)
        val sharonRoom = room(server, sharon)
        listOf(dana, sharon).forEach { it.messaging.live.takeKey(chat, "hen.1", com.chencohen.ptt.messaging.TalkKeyContent(roomKey, 1)) }
        sharon.messaging.setHear(Hear.DND)
        listOf(dana, sharon).forEach { it.messaging.live.show(chat) }
        advanceTimeBy(100)
        hen.work.launch { hen.talk.press(chat) }
        advanceTimeBy(3_000)
        hen.mic.say(0, 10)
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(3_000)
        assertTrue(danaRoom.heardSent.isEmpty(), "dana plays it: no news")
        assertEquals(HeardStatus.SAVED_DND, RoomHeard.open(roomKey, "sharon.1", sharonRoom.heardSent.single())?.status, "sharon is on Do Not Disturb: told")
        listOf(hen, dana, sharon).forEach { it.stop() }
    }

    @Test
    fun aSavedPushIsToldThroughTwoRoomsEndToEnd() = runTest {
        val (server, hen, bot) = paired("testbot")
        val henRoom = room(server, hen)
        val botRoom = room(server, bot)
        hen.messaging.live.show("testbot")
        bot.messaging.live.show("hen")
        advanceTimeBy(300)
        henRoom.listener!!.joined("testbot.1")
        botRoom.listener!!.joined("hen.1")
        bot.messaging.setHear(Hear.DND)
        advanceTimeBy(100)
        val said = mutableListOf<List<Any>>()
        val wired = hen.messaging.live.onHeard
        hen.messaging.live.onHeard = { c, w, b, st -> said += listOf(c, w, b, st); wired?.invoke(c, w, b, st) }
        hen.work.launch { hen.talk.press("testbot") }
        try {
            advanceTimeBy(1_000)
            val id = hen.state.talk.own!!.clip
            botRoom.heardSent.forEach { henRoom.listener!!.heard("testbot.1", it) }
            advanceTimeBy(100)
            assertEquals(listOf<List<Any>>(listOf("testbot", "testbot.1", id, HeardStatus.SAVED_DND)), said)
        } finally {
            hen.work.launch { hen.talk.release() }
            advanceTimeBy(3_000)
            hen.stop()
            bot.stop()
        }
    }
}

class ClipCryptoTest {
    private val key = ByteArray(32) { it.toByte() }
    private val clip = "0123456789abcdef0123456789abcdef"

    @Test
    fun aSegmentOpensOnlyAsItself() {
        val packets = listOf(byteArrayOf(1, 2, 3), ByteArray(0), ByteArray(70) { 9 })
        val sealed = ClipCrypto.seal(key, clip, 4, last = false, packets)
        val opened = assertNotNull(ClipCrypto.open(key, clip, 4, false, sealed))
        assertEquals(3, opened.size)
        opened.zip(packets).forEach { (a, b) -> assertContentEquals(b, a) }
        assertNull(ClipCrypto.open(key, clip, 5, false, sealed), "moved to another index")
        assertNull(ClipCrypto.open(key, clip, 4, true, sealed), "marked last")
        assertNull(ClipCrypto.open(key, "f" + clip.drop(1), 4, false, sealed), "moved to another clip")
        assertNull(ClipCrypto.open(ByteArray(32), clip, 4, false, sealed), "another key")
        sealed[0] = (sealed[0].toInt() xor 1).toByte()
        assertNull(ClipCrypto.open(key, clip, 4, false, sealed), "changed")
    }

    @Test
    fun recordsAreReadAcrossSplitReads() {
        val records = (0..3).map { ClipRecords.record(it, it == 3, ByteArray(20 + it) { b -> b.toByte() }) }
        val all = concat(records)
        val reader = ClipRecords.Reader()
        val got = (0 until all.size step 7).flatMap { reader.feed(all.copyOfRange(it, minOf(all.size, it + 7))) }
        assertEquals(listOf(0, 1, 2, 3), got.map { it.index })
        assertTrue(got.last().last)
        assertEquals(23, got.last().ciphertext.size)
    }
}

class CatchUpTest {
    @Test
    fun shortensPausesThenSpeedsUpUntilBackAtTheTarget() {
        val c = CatchUp(CatchUpMode.SHORTEN_PAUSES_AND_SPEED_UP)
        assertEquals(CatchUpStep.Play(1f), c.next(300, silent = false), "within the slack")
        assertEquals(CatchUpStep.Play(1.1f), c.next(900, silent = false))
        repeat(5) { assertEquals(CatchUpStep.Play(1.1f), c.next(880, silent = true), "a pause keeps its start") }
        assertEquals(CatchUpStep.Drop, c.next(860, silent = true))
        assertEquals(CatchUpStep.Play(1.25f), c.next(3_000, silent = false), "far behind")
        assertEquals(CatchUpStep.Play(1f), c.next(240, silent = false), "back at the target")
        assertEquals(CatchUpStep.Play(1f), c.next(320, silent = false), "not again until past the slack")
    }

    @Test
    fun theOtherModes() {
        val pauses = CatchUp(CatchUpMode.SHORTEN_PAUSES)
        assertEquals(CatchUpStep.Play(1f), pauses.next(900, silent = false))
        repeat(5) { pauses.next(900, silent = true) }
        assertEquals(CatchUpStep.Drop, pauses.next(900, silent = true))
        val off = CatchUp(CatchUpMode.OFF)
        repeat(10) { assertEquals(CatchUpStep.Play(1f), off.next(5_000, silent = true)) }
    }

    @Test
    fun silence() {
        assertTrue(Silence.isSilent(ShortArray(960)))
        assertTrue(!Silence.isSilent(ShortArray(960) { if (it % 2 == 0) 3000 else -3000 }))
    }


}
