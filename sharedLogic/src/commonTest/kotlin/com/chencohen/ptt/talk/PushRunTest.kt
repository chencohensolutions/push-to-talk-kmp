package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.ClipKind
import com.chencohen.ptt.messaging.FakeServer
import com.chencohen.ptt.talk.live.ChatLive
import com.chencohen.ptt.talk.live.LiveInputs
import com.chencohen.ptt.talk.live.LiveMe
import com.chencohen.ptt.talk.live.LockKind
import com.chencohen.ptt.talk.live.MyPush
import com.chencohen.ptt.talk.live.PushEvent
import com.chencohen.ptt.talk.live.PushMode
import com.chencohen.ptt.talk.live.PushRuns
import com.chencohen.ptt.talk.live.PushState
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * My push's run in shared code (refactor step 2, PushRuns), on virtual time with the talk tests' phones: the tap rule,
 * held and hands-free, the 55 s renewals, Stop, two surfaces of one chat, the pause/resume stack, and a call left alone.
 */
class PushRunTest {
    private fun TalkPhone.send(event: PushEvent) {
        work.launch { talk.send(event) }
    }

    private fun TalkPhone.live(chat: String): ChatLive = ChatLive.of(chat, state.talk, LiveInputs(LiveMe(user, 1), clock))
    private fun TalkPhone.mine(chat: String): MyPush? = live(chat).mine

    /** [phone]'s push is heard as someone talking on [other]'s phone (its floor started there, not ended). */
    private fun TalkPhone.hears(phone: TalkPhone): Boolean = state.talk.talking[phone.user].orEmpty().any { it.user == phone.user }

    private fun TalkPhone.bursts(chat: String) = chat(chat).filter { it.outgoing && it.clip?.kind == ClipKind.BURST }

    /**
     * [block] with hen and each of [others] (one: the talk tests' pairedPhones), every phone stopped after it whatever
     * happens: a failed check never leaves a hands-free run renewing for ever under runTest.
     */
    private fun withPhones(vararg others: String, block: suspend TestScope.(List<TalkPhone>) -> Unit) = runTest {
        val all = if (others.size == 1) pairedPhones(others[0]).let { (_, hen, other) -> listOf(hen, other) } else phones(*others)
        try {
            block(all)
        } finally {
            all.forEach { it.stop() }
        }
    }

    /** hen and each of [others], paired one to one through one fake server. */
    private suspend fun TestScope.phones(vararg others: String): List<TalkPhone> {
        val server = FakeServer()
        val hen = TalkPhone(server, "hen", this, 1)
        val rest = others.mapIndexed { i, u -> TalkPhone(server, u, this, i + 2) }
        (listOf(hen) + rest).forEach { it.controller.start() }
        advanceUntilIdle()
        for (other in rest) {
            val (code, _) = hen.messaging.newPairCode()
            other.messaging.pairWith(code, verified = true)
            advanceUntilIdle()
            assertTrue(hen.messaging.accept(other.user))
            advanceUntilIdle()
        }
        return listOf(hen) + rest
    }

    @Test
    fun aTapSendsNothingAndAHoldIsLiveUntilItsRelease() = withPhones("testbot") { (hen, bot) ->
        val server = hen.server
        // A tap: the floor opened at the finger going down, and the tap cancels it (decision 3a).
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(100)
        val tapped = hen.state.talk.own?.clip
        hen.mic.say(0, 3)
        hen.send(PushEvent.PushUp(true))
        advanceUntilIdle()
        assertNull(hen.state.talk.own)
        assertTrue(hen.state.talk.runs.isEmpty())
        assertTrue(hen.bursts("testbot").isEmpty(), "a tap keeps nothing")
        assertFalse(tapped != null && tapped in server.completeClips)
        assertFalse(bot.hears(hen), "nothing live on their phone")

        // A hold: live from the floor to the release, then sent.
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(PushRuns.TAP_MS + 200)
        val held = hen.mine("testbot")
        assertNotNull(held)
        assertEquals(PushState.LIVE, held.state)
        assertEquals(PushMode.HELD, held.mode)
        assertTrue(bot.hears(hen), "live on their phone")
        hen.mic.say(0, 20)
        advanceTimeBy(5_000)
        assertEquals(PushState.LIVE, hen.mine("testbot")?.state, "held: live until let go")
        hen.send(PushEvent.PushUp(true))
        advanceUntilIdle()
        assertNull(hen.mine("testbot"))
        assertTrue(hen.state.talk.runs.isEmpty())
        assertEquals(1, hen.bursts("testbot").size, "sent")
        assertFalse(bot.hears(hen))
    }

    @Test
    fun aLockRenewsAt55sKeepingTheRunsStartAndItsHandsFreeStart() = withPhones("testbot") { (hen, bot) ->
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(500)
        hen.clock += 500
        hen.send(PushEvent.Lock(LockKind.VOICE))
        runCurrent()
        val first = hen.mine("testbot")!!
        assertEquals(PushMode.HANDS_FREE_VOICE, first.mode)
        assertEquals(hen.clock, first.handsFreeSince)
        assertEquals(first.handsFreeSince, hen.state.talk.myHandsFreeSince["testbot"])
        // The finger lifting after the lock changes nothing.
        hen.send(PushEvent.PushUp(true))
        runCurrent()
        assertEquals(PushState.LIVE, hen.mine("testbot")?.state)
        // At 55 s: let go and taken again, a moment between (still shown live, the same run).
        advanceTimeBy(PushRuns.RENEW_AT_MS - 400)
        val gap = hen.mine("testbot")
        assertNotNull(gap, "shown through the renewal")
        assertEquals(PushState.RENEWING, gap.state)
        assertTrue(gap.live)
        advanceTimeBy(3_000)
        val renewed = hen.mine("testbot")!!
        assertEquals(PushState.LIVE, renewed.state)
        assertNotEquals(first.clip, renewed.clip, "a new burst")
        assertEquals(first.since, renewed.since, "one run, one start")
        assertEquals(first.handsFreeSince, renewed.handsFreeSince)
        assertEquals(first.handsFreeSince, hen.state.talk.myHandsFreeSince["testbot"])
        assertEquals(2, hen.bursts("testbot").size)
        // And again 55 s later.
        advanceTimeBy(PushRuns.RENEW_AT_MS)
        assertEquals(3, hen.bursts("testbot").size)
        assertEquals(first.since, hen.mine("testbot")?.since)
        hen.send(PushEvent.Stop("testbot"))
        advanceUntilIdle()
    }

    @Test
    fun stopIsFinalEvenInARenewalsGap() = withPhones("testbot") { (hen, bot) ->
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(500)
        hen.clock += 500
        hen.send(PushEvent.Lock(LockKind.URGENT))
        runCurrent()
        assertTrue(hen.mine("testbot")!!.urgent)
        // Stop in the moment between two bursts: nothing starts after it.
        advanceTimeBy(PushRuns.RENEW_AT_MS - 400)
        assertEquals(PushState.RENEWING, hen.mine("testbot")?.state)
        hen.send(PushEvent.Stop("testbot"))
        advanceUntilIdle()
        assertNull(hen.mine("testbot"))
        assertNull(hen.state.talk.own)
        assertTrue(hen.state.talk.runs.isEmpty())
        assertTrue(hen.state.talk.myHandsFreeSince.isEmpty())
        assertEquals(1, hen.bursts("testbot").size, "no renewal after Stop")
        assertFalse(bot.hears(hen))
        // The background microphone kept at the lock goes with it.
        assertEquals(true to false, hen.host.micKept.first())
        assertEquals(false to false, hen.host.micKept.last())
    }

    @Test
    fun stopRightAfterAVideoLocksFirstRenewalLeavesNothingOfMine() = withPhones("testbot") { (hen, bot) ->
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(500)
        hen.clock += 500
        hen.send(PushEvent.Lock(LockKind.VIDEO))
        runCurrent()
        // The renewal (the voice into video) goes at the lock; Stop comes while the next burst waits to be pressed.
        advanceTimeBy(1_000)
        hen.send(PushEvent.Stop("testbot"))
        advanceUntilIdle()
        assertNull(hen.mine("testbot"), "no run of mine after Stop")
        assertNull(hen.state.talk.own, "no push of mine after Stop")
        assertTrue(hen.state.talk.runs.isEmpty())
        assertFalse(bot.hears(hen))
        assertEquals(false to false, hen.host.micKept.last())
    }

    @Test
    fun aCameraThatNeverPublishesNeitherEndsNorSticksTheVoice() = withPhones("testbot") { (hen, bot) ->
        // 2026-12-01, hen's S25: the room's camera publish never returned, inside the lock every push's microphone
        // goes through. First the microphone stayed live after Stop (20 s, until the app left the room); from then on
        // no push unmuted it, and each switch to video ended as refused half a second in.
        hen.server.liveTalk = true
        val room = FakeRoom().also { hen.messaging.live.transport = it }
        room.cameraStuck = true
        repeat(2) { round ->
            hen.send(PushEvent.PushDown("testbot", false))
            advanceTimeBy(1_000)
            hen.send(PushEvent.Lock(LockKind.VIDEO))
            advanceTimeBy(PushRuns.RENEW_PAUSE_MS + 500)
            // The clip camera's first picture makes a segment, which looks whether the voice goes out.
            // (Voice turned video inside the live burst starts no clip camera, so there may be none.)
            hen.camera.onFrame?.invoke(TalkVideo.Frame(ptsMs = 0, key = true, rotation = 0, data = ByteArray(20_000)))
            advanceTimeBy(1_000)
            assertEquals(PushState.LIVE, hen.mine("testbot")?.state, "the voice goes on, round $round")
            assertTrue(room.live, "my microphone in the room, round $round")
            assertTrue(bot.hears(hen), "the floor was asked for, round $round")
            hen.send(PushEvent.Stop("testbot"))
            advanceTimeBy(2_000)
            assertFalse(room.live, "Stop mutes the microphone, round $round")
            assertFalse(bot.hears(hen))
        }
    }

    /** hen slides a voice push up to video; [before] sets the room and server, [atLock] is when the slide comes. */
    private fun voiceSlidUpToVideo(atLock: Long = 1_000, before: (FakeServer, FakeRoom) -> Unit = { _, _ -> }, afterLock: suspend TestScope.(FakeServer) -> Unit = {}) =
        withPhones("testbot") { (hen, bot) ->
            hen.server.liveTalk = true
            val room = FakeRoom().also { hen.messaging.live.transport = it }
            before(hen.server, room)
            hen.send(PushEvent.PushDown("testbot", false))
            advanceTimeBy(atLock)
            hen.clock += atLock
            if (room.mic.onPacket != null) room.mic.say(0, 10)
            hen.send(PushEvent.Lock(LockKind.VIDEO))
            hen.send(PushEvent.PushUp(true))
            advanceTimeBy(200)
            afterLock(hen.server)
            advanceTimeBy(6_000)
            val mine = hen.mine("testbot")
            val log = hen.host.logged.joinToString("\n")
            assertEquals(PushState.LIVE, mine?.state, log)
            assertEquals(true, mine?.video, log)
            assertEquals(true, hen.state.talk.own?.video, log)
            val burst = hen.state.talk.own!!.clip
            assertEquals(burst, hen.server.talkStarts.last(), "the video's floor was asked for\n$log")
            assertTrue(hen.server.floors.values.any { it.id == burst }, "and given\n$log")
            assertTrue(room.live, "my microphone in the room")
            assertTrue(room.video, "my camera in the room")
            assertTrue(bot.hears(hen))
            assertEquals(true, bot.chat("hen").lastOrNull { it.clip != null }?.clip?.video, "the other phone has the video's burst")
            hen.send(PushEvent.Stop("testbot"))
            advanceTimeBy(2_000)
            assertFalse(room.live)
            assertFalse(room.video)
        }

    @Test
    fun aVoicePushSlidUpToVideoAsksForTheVideosFloorAndSendsIt() = voiceSlidUpToVideo()

    @Test
    fun aSlideUpBeforeTheVoiceWentLiveStillSendsTheVideo() =
        voiceSlidUpToVideo(atLock = 300, before = { _, room -> room.joinTakes = 1_000 })

    @Test
    fun aSlideUpWhileTheUnmuteIsSlowStillSendsTheVideo() =
        voiceSlidUpToVideo(atLock = 300, before = { _, room -> room.unmuteTakes = 900 })

    @Test
    fun aSlideUpWhileTheVoicesFloorIsNotAnsweredStillSendsTheVideo() =
        voiceSlidUpToVideo(before = { server, _ -> server.holdStarts = true }, afterLock = { server ->
            advanceTimeBy(1_500)
            server.answerHeldStarts()
        })

    @Test
    fun aVideoRefusedForMyOwnVoiceFloorLetsItGoAndSendsTheVideo() =
        voiceSlidUpToVideo(before = { server, _ -> server.loseTalkEnds = 1 })

    @Test
    fun aVideoPressThatCantBeginIsShownAsFailedNeverDroppedSilently() = withPhones("testbot") { (hen, bot) ->
        // The voice's start never gets out (a stalled connection), so the voice press never finishes. The video's
        // press waits for it, gives up, and says so; before, Talk ignored it and the run vanished without a word.
        hen.server.liveTalk = true
        val room = FakeRoom().also { hen.messaging.live.transport = it }
        val stall = kotlinx.coroutines.CompletableDeferred<Unit>()
        hen.server.stallStarts = stall
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(1_000)
        hen.send(PushEvent.Lock(LockKind.VIDEO))
        hen.send(PushEvent.PushUp(true))
        advanceTimeBy(PushRuns.FREE_WAIT_MS + PushRuns.RENEW_PAUSE_MS + 500)
        val log = hen.host.logged.joinToString("\n")
        assertNull(hen.mine("testbot")?.takeIf { it.live }, log)
        assertTrue(hen.state.talk.runs.isEmpty(), log)
        assertEquals(TalkPhase.REFUSED, hen.state.talk.own?.phase, log)
        assertTrue(hen.host.logged.any { "couldn't begin" in it }, log)
        assertFalse(room.live)
        assertFalse(room.video)
        stall.complete(Unit)
        advanceTimeBy(10_000)
        assertFalse(bot.hears(hen))
        // The next push goes out as usual.
        hen.send(PushEvent.PushDown("testbot", true))
        advanceTimeBy(1_000)
        assertEquals(PushState.LIVE, hen.mine("testbot")?.state)
        assertTrue(bot.hears(hen))
        hen.send(PushEvent.PushUp(true))
        advanceTimeBy(2_000)
    }

    @Test
    fun voiceTurningVideoInTheRoomKeepsTheSameBurst() = withPhones("testbot") { (hen, bot) ->
        // 2026-12-01, hen: the voice stopped for a second and the pill left and came back at the slide up (the burst
        // was renewed for it). In the room the camera joins the live burst: same clip, never renewing, still heard.
        hen.server.liveTalk = true
        val room = FakeRoom().also { hen.messaging.live.transport = it }
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(1_500)
        val clip = hen.state.talk.own?.clip
        assertTrue(!clip.isNullOrEmpty())
        hen.send(PushEvent.Lock(LockKind.VIDEO))
        repeat(10) {
            advanceTimeBy(200)
            assertEquals(PushState.LIVE, hen.mine("testbot")?.state, "never renewing, step $it")
            assertEquals(clip, hen.state.talk.own?.clip, "the same burst, step $it")
            assertTrue(room.live && bot.hears(hen), "heard throughout, step $it")
        }
        assertTrue(hen.state.talk.own?.video == true)
        hen.send(PushEvent.Stop("testbot"))
        advanceUntilIdle()
    }

    @Test
    fun soundBeforeTheUnmuteHasTakenDoesNotEndThePress() = withPhones("testbot") { (hen, bot) ->
        // 2026-12-01 12:58:05, hen's S25: right after a push, the new press's first sound (the moment before it, kept
        // by the room's microphone) came while the unmute still waited, and ended it as refused 29 ms in.
        hen.server.liveTalk = true
        val room = FakeRoom().also { hen.messaging.live.transport = it }
        room.unmuteTakes = 600
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(100)
        room.mic.say(0, 10)
        advanceTimeBy(100)
        assertEquals(PushState.LIVE, hen.mine("testbot")?.state)
        advanceTimeBy(1_000)
        assertEquals(PushState.LIVE, hen.mine("testbot")?.state)
        assertTrue(room.live)
        assertTrue(bot.hears(hen))
        hen.send(PushEvent.PushUp(true))
        advanceTimeBy(2_000)
    }

    @Test
    fun theRoomIsToldWhenTheScreensStoppedShowingMeLive() = withPhones("testbot") { (hen, _) ->
        // 2026-12-01, hen: transmit only while the UI shows live. The room's second watchdog (AudioLeak) asks what the
        // screens show, not the microphone's own flags: here the mute never takes, as on hen's S25.
        hen.server.liveTalk = true
        val room = FakeRoom().also { hen.messaging.live.transport = it }
        fun leaks() = com.chencohen.ptt.talk.live.AudioLeak.leaked(room.live, room.msSinceShownLive())
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(500)
        hen.clock += 500
        hen.send(PushEvent.Lock(LockKind.VOICE))
        advanceTimeBy(500)
        hen.clock += 10_000
        assertEquals(0L, room.msSinceShownLive(), "shown live, however long")
        assertFalse(leaks())
        room.muteStuck = true
        hen.send(PushEvent.Stop("testbot"))
        advanceTimeBy(500)
        assertTrue(room.live, "the transport still sends")
        hen.clock += 1_000
        assertFalse(leaks(), "a stop's tail")
        hen.clock += 2_000
        assertTrue(leaks(), "nothing shown live and the microphone still sends")
        // A new press shown live: no longer a leak.
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(500)
        assertFalse(leaks())
        hen.send(PushEvent.PushUp(true))
        advanceTimeBy(1_000)
        // The room call's microphone counts as shown, off it doesn't.
        hen.work.launch { hen.messaging.startRoomCall("testbot", video = false) }
        advanceTimeBy(1_000)
        hen.clock += 10_000
        assertEquals(0L, room.msSinceShownLive())
        hen.work.launch { hen.messaging.setRoomCallMedia(false, false) }
        advanceTimeBy(1_000)
        hen.clock += 3_000
        assertTrue(room.msSinceShownLive() > com.chencohen.ptt.talk.live.AudioLeak.GRACE_MS)
    }

    @Test
    fun aPushLetGoBeforeItsFloorWasAskedForLeavesNoOwnPush() = withPhones("testbot") { (hen, _) ->
        // The room takes a while to be ready: the press is "requesting" while it joins.
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(PushRuns.TAP_MS + 50)
        hen.send(PushEvent.Lock(LockKind.VIDEO))
        runCurrent()
        hen.send(PushEvent.Stop("testbot"))
        advanceUntilIdle()
        assertNull(hen.state.talk.own)
        assertNull(hen.mine("testbot"))
    }

    @Test
    fun theBarHoldingTheMicrophoneKeepsItAfterARunEndsUntilItLetsGo() = withPhones("testbot") { (hen, _) ->
        hen.messaging.talk.runs.holdMic(true)
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(500)
        hen.clock += 500
        hen.send(PushEvent.Lock(LockKind.VOICE))
        advanceTimeBy(1_000)
        hen.send(PushEvent.Stop("testbot"))
        advanceUntilIdle()
        assertNull(hen.mine("testbot"))
        assertTrue(hen.host.micKept.any { it.first }, "kept for the run")
        assertTrue(hen.host.micKept.none { !it.first }, "the bar's Push still shows: not let go after the run")
        hen.messaging.talk.runs.holdMic(false)
        assertEquals(false to false, hen.host.micKept.last(), "let go with the bar")
    }

    @Test
    fun twoSurfacesShowingTheSameChatChangeNothing() = withPhones("testbot") { (hen, bot) ->
        // 2026-11-29: the Talk tab composes the chat's screen again; one that wasn't hands-free cleared it.
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(500)
        hen.send(PushEvent.Lock(LockKind.VOICE))
        runCurrent()
        val before = hen.mine("testbot")!!
        // The other surface: its own press and let go of the same chat, and its lifting finger.
        hen.send(PushEvent.PushDown("testbot", false))
        hen.send(PushEvent.PushUp(true))
        hen.send(PushEvent.PushUp(false))
        advanceTimeBy(1_000)
        val after = hen.mine("testbot")!!
        assertEquals(before, after)
        assertEquals(before.handsFreeSince, hen.state.talk.myHandsFreeSince["testbot"])
        assertEquals(1, hen.bursts("testbot").size)
        assertTrue(bot.hears(hen))
        hen.send(PushEvent.Stop("testbot"))
        advanceUntilIdle()
    }

    @Test
    fun aHandsFreeRunPausesForAPushElsewhereAndResumesAfterIt() = withPhones("testbot", "testbot2") { (hen, a, b) ->
        // 2026-11-30, hen: hands-free in chat A, a push in chat B: my mic only to B, A sees me leave, then come back.
        // testbot hands-free to me in A, then me too: A's call time is testbot's start.
        a.send(PushEvent.PushDown("hen", false))
        advanceTimeBy(500)
        a.send(PushEvent.Lock(LockKind.VOICE))
        runCurrent()
        hen.clock += 2_000
        a.clock += 2_000
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(500)
        hen.send(PushEvent.Lock(LockKind.VOICE))
        runCurrent()
        val inA = hen.mine("testbot")!!
        assertTrue(a.hears(hen))
        val callHere = hen.state.talk.callSince.getValue("testbot")
        val callThere = a.state.talk.callSince.getValue("hen")

        // A push held in B: A pauses (not live, no burst), B has my microphone.
        hen.clock += 10_000
        a.clock += 10_000
        hen.send(PushEvent.PushDown("testbot2", false))
        advanceTimeBy(1_000)
        assertEquals(PushState.PAUSED, hen.state.talk.runs["testbot"]?.state)
        assertNull(hen.mine("testbot"), "my face not live in A")
        assertTrue(hen.live("testbot").paused)
        assertNotNull(hen.state.talk.myHandsFreeSince["testbot"], "still hands-free there: Stop shows")
        assertEquals(PushState.LIVE, hen.mine("testbot2")?.state)
        assertEquals("testbot2", hen.state.talk.own?.chat)
        assertFalse(a.hears(hen), "A's members see me leave")
        assertTrue(b.hears(hen))
        // A's call time goes on, both sides (testbot is still hands-free there).
        assertEquals(callHere, hen.state.talk.callSince["testbot"])
        assertEquals(callThere, a.state.talk.callSince["hen"])

        // Let go in B: A comes back by itself, the same run.
        hen.send(PushEvent.PushUp(true))
        advanceTimeBy(3_000)
        val back = hen.mine("testbot")!!
        assertEquals(PushState.LIVE, back.state)
        assertEquals(inA.since, back.since)
        assertEquals(inA.handsFreeSince, back.handsFreeSince)
        assertTrue(a.hears(hen), "they see me return")
        assertFalse(b.hears(hen))
        assertEquals(callHere, hen.state.talk.callSince["testbot"])
        assertEquals(callThere, a.state.talk.callSince["hen"])
        listOf(hen, a).forEach { it.send(PushEvent.Stop(if (it === hen) "testbot" else "hen")) }
        advanceUntilIdle()
    }

    @Test
    fun aTapElsewherePausesNothing() = withPhones("testbot", "testbot2") { (hen, a, b) ->
        // 2026-11-30, hen: a tap sends nothing, so it pauses nothing: A never sees me leave and come back.
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(500)
        hen.send(PushEvent.Lock(LockKind.VOICE))
        runCurrent()
        advanceTimeBy(1_000)
        val before = hen.mine("testbot")!!
        assertTrue(a.hears(hen))
        hen.send(PushEvent.PushDown("testbot2", false))
        advanceTimeBy(PushRuns.TAP_MS / 2)
        assertEquals(PushState.LIVE, hen.mine("testbot")?.state, "a press still within a tap pauses nothing yet")
        hen.send(PushEvent.PushUp(true))
        advanceTimeBy(2_000)
        assertEquals(PushState.LIVE, hen.mine("testbot")?.state)
        assertEquals(before.since, hen.mine("testbot")?.since)
        assertTrue(hen.state.talk.runs["testbot2"] == null)
        assertTrue(hen.talk.runs.pausedChats.isEmpty())
        assertTrue(a.hears(hen), "A never saw me leave")
        assertFalse(b.hears(hen), "nothing went to B")
        assertTrue(hen.bursts("testbot2").isEmpty(), "nothing kept in B")
        // Held past the tap: now A pauses.
        hen.send(PushEvent.PushDown("testbot2", false))
        advanceTimeBy(PushRuns.TAP_MS + 1_000)
        assertEquals(PushState.PAUSED, hen.state.talk.runs["testbot"]?.state)
        hen.send(PushEvent.PushUp(true))
        advanceTimeBy(3_000)
        assertEquals(PushState.LIVE, hen.mine("testbot")?.state)
        hen.send(PushEvent.Stop("testbot"))
        advanceUntilIdle()
    }

    @Test
    fun theNewestPushWinsAndThePausedRunsChain() = withPhones("testbot", "testbot2", "testbot3") { (hen, a, b, c) ->
        fun handsFree(chat: String) {
            hen.send(PushEvent.PushDown(chat, false))
            hen.send(PushEvent.Lock(LockKind.VOICE))
        }
        handsFree("testbot")
        advanceTimeBy(1_000)
        handsFree("testbot2")
        advanceTimeBy(2_000)
        assertEquals(listOf("testbot"), hen.talk.runs.pausedChats)
        // C held: B pauses too, A still waits.
        hen.send(PushEvent.PushDown("testbot3", false))
        advanceTimeBy(2_000)
        assertEquals(listOf("testbot", "testbot2"), hen.talk.runs.pausedChats)
        assertTrue(c.hears(hen))
        assertFalse(a.hears(hen))
        assertFalse(b.hears(hen))
        // C ends: B comes back, A still waits.
        hen.send(PushEvent.PushUp(true))
        advanceTimeBy(3_000)
        assertEquals(listOf("testbot"), hen.talk.runs.pausedChats)
        assertEquals("testbot2", hen.talk.runs.activeChat)
        assertTrue(b.hears(hen))
        assertFalse(a.hears(hen))
        assertFalse(c.hears(hen))
        // B stops: A comes back.
        hen.send(PushEvent.Stop("testbot2"))
        advanceTimeBy(3_000)
        assertEquals("testbot", hen.talk.runs.activeChat)
        assertTrue(hen.talk.runs.pausedChats.isEmpty())
        assertTrue(a.hears(hen))
        assertFalse(b.hears(hen))
        // A stopped while paused never comes back.
        handsFree("testbot2")
        advanceTimeBy(2_000)
        hen.send(PushEvent.Stop("testbot"))
        hen.send(PushEvent.Stop("testbot2"))
        advanceUntilIdle()
        assertTrue(hen.state.talk.runs.isEmpty())
        assertNull(hen.state.talk.own)
        assertFalse(a.hears(hen))
    }

    @Test
    fun aPausedRunsRoomStaysJoinedListeningAndIsTheMainRoomAgainOnResume() = withPhones("testbot", "testbot2") { (hen, _, b) ->
        // Step 4 (hen, 2026-11-30): while my push in B has the mic, A's room stays joined listen-only (I keep hearing
        // A); when A resumes, that same room takes my voice again, with no new join.
        hen.server.liveTalk = true
        val rooms = mutableListOf<FakeRoom>()
        val first = FakeRoom().also { hen.messaging.live.transport = it }
        hen.messaging.live.listenTransport = { FakeRoom().also { rooms += it } }
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(500)
        hen.send(PushEvent.Lock(LockKind.VOICE))
        advanceTimeBy(1_000)
        assertEquals("testbot", hen.state.live.room)
        assertTrue(first.live)
        // A push held in B.
        hen.send(PushEvent.PushDown("testbot2", false))
        advanceTimeBy(2_000)
        assertEquals(PushState.PAUSED, hen.state.talk.runs["testbot"]?.state)
        assertEquals("testbot2", hen.state.live.room)
        assertEquals(setOf("testbot"), hen.messaging.live.listeningIn)
        assertEquals(0, first.leaves, "A's room never left")
        assertTrue(first.onlyListening)
        assertFalse(first.live, "nothing of mine goes to A while paused")
        assertTrue(rooms.single().live, "my voice in B's room")
        assertTrue(b.hears(hen))
        // Let go in B: A resumes in the same room.
        hen.send(PushEvent.PushUp(true))
        advanceTimeBy(3_000)
        assertEquals(PushState.LIVE, hen.mine("testbot")?.state)
        assertEquals("testbot", hen.state.live.room)
        assertEquals(1, first.joins, "no new join")
        assertFalse(first.onlyListening)
        assertTrue(first.live)
        assertFalse(rooms.single().joined, "B's room left (nothing live there)")
        hen.send(PushEvent.Stop("testbot"))
        advanceUntilIdle()
    }

    @Test
    fun fullScreenIsAViewOfMyHandsFreeRun() = withPhones("testbot") { (hen, bot) ->
        // Refactor step 6: full screen opened over a held press keeps it, hands-free; its microphone button stops and
        // starts my run; its Hang up is the bar's End call; nothing of it is the screen's own.
        hen.server.liveTalk = true
        FakeRoom().also { hen.messaging.live.transport = it }
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(1_000)
        hen.work.launch { hen.messaging.openFullScreen("testbot", fromFloating = true) }
        advanceTimeBy(500)
        assertEquals("testbot", hen.state.fullScreen?.chat)
        assertEquals("testbot", hen.state.front.shown[com.chencohen.ptt.talk.live.Surface.FULL_SCREEN])
        assertEquals(PushMode.HANDS_FREE_VOICE, hen.state.talk.runs["testbot"]?.mode, "the held press goes on hands-free")
        assertTrue(com.chencohen.ptt.talk.live.FullScreen.microphone(hen.live("testbot")))
        // Microphone off there: my sending stops; on again: a new hands-free run.
        hen.work.launch { hen.messaging.fullScreenMedia(false, false) }
        advanceTimeBy(500)
        assertNull(hen.state.talk.runs["testbot"])
        hen.work.launch { hen.messaging.fullScreenMedia(true, false) }
        advanceTimeBy(1_000)
        assertEquals(PushMode.HANDS_FREE_VOICE, hen.state.talk.runs["testbot"]?.mode)
        // Hang up: End call (mine ends, hung up by me, nobody muted) and full screen closes.
        hen.work.launch { hen.messaging.hangUpFullScreen() }
        advanceTimeBy(500)
        assertNull(hen.state.fullScreen)
        assertNull(hen.state.front.shown[com.chencohen.ptt.talk.live.Surface.FULL_SCREEN])
        assertNull(hen.state.talk.runs["testbot"])
        assertEquals("", hen.state.talk.hungUp["testbot"]?.by)
        assertTrue(hen.state.talk.dismissed.isEmpty(), "nobody muted")
    }

    @Test
    fun leavingFullScreenKeepsTheRunOnlyForTheFloatingWindow() = withPhones("testbot") { (hen, bot) ->
        hen.server.liveTalk = true
        FakeRoom().also { hen.messaging.live.transport = it }
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(1_000)
        hen.send(PushEvent.Lock(LockKind.VOICE))
        advanceTimeBy(500)
        hen.work.launch { hen.messaging.openFullScreen("testbot", fromFloating = true) }
        advanceTimeBy(500)
        hen.work.launch { hen.messaging.closeFullScreen(keepRun = true) }
        advanceTimeBy(500)
        assertNull(hen.state.fullScreen)
        assertTrue(hen.state.talk.runs["testbot"]?.handsFree == true, "back to the floating window, still on")
        hen.work.launch { hen.messaging.openFullScreen("testbot", fromFloating = false) }
        advanceTimeBy(500)
        hen.work.launch { hen.messaging.closeFullScreen(keepRun = false) }
        advanceTimeBy(500)
        assertNull(hen.state.talk.runs["testbot"], "back to the chat: my sending there ended")
    }

    @Test
    fun aCallsRoomIsNeverTouched() = withPhones("testbot") { (hen, bot) ->
        // Steps 2-4 (refactor-decisions): pause/resume never makes a call's room listen-only or stops its publishing.
        val server = hen.server
        server.liveTalk = true
        val room = FakeRoom().also { hen.messaging.live.transport = it }
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(2_000)
        hen.send(PushEvent.Lock(LockKind.VOICE))
        runCurrent()
        assertTrue(room.live)
        // The talk room becomes the call: my run ends there, nothing renews into it.
        hen.work.launch { hen.messaging.startRoomCall("testbot", video = false) }
        advanceTimeBy(1_000)
        assertNotNull(hen.state.talk.roomCall)
        assertTrue(hen.state.talk.runs.isEmpty())
        assertTrue(room.live, "the call's microphone")
        // A press now (here or in another chat) does nothing to it, and no renewal comes.
        hen.send(PushEvent.PushDown("testbot", false))
        advanceTimeBy(500)
        hen.send(PushEvent.PushUp(true))
        hen.send(PushEvent.Stop("testbot"))
        advanceTimeBy(PushRuns.RENEW_AT_MS + 5_000)
        assertTrue(room.live, "still publishing")
        assertNotNull(hen.state.talk.roomCall)
        assertTrue(hen.state.talk.runs.isEmpty())
        assertNull(hen.state.talk.own)
        hen.work.launch { hen.messaging.endRoomCall() }
        advanceTimeBy(1_000)
        assertNull(hen.state.talk.roomCall, "the store's room call ends with it (ChatLive.call)")
    }
}
