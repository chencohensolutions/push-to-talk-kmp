package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.TalkUiState
import com.chencohen.ptt.talk.Talker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Listening at the ear in a hands-free call (EarListen; 2026-12-31, hen). */
class EarListenTest {
    private val ear = EarListen()
    private var at = 100_000L
    private var now = EarListen.Now(call = "dana", earpiece = true, headset = false, near = false, lit = true, camera = false)

    /** [change]d [after] ms later. */
    private fun next(after: Long = 100, change: EarListen.Now.() -> EarListen.Now = { this }): EarListen.Out {
        at += after
        now = now.change()
        return ear.next(now, at)
    }

    @Test
    fun raisedItIsAtTheEarWithTheScreenOffAndLoweredItIsLoudAgain() {
        assertEquals(EarListen.Out(switchIn = "dana"), next())
        // Long after the last word of the sensor: it was open all the while.
        assertEquals(EarListen.Out(atEar = true, screenOff = true, switchIn = "dana"), next(60_000) { copy(near = true) })
        assertTrue(next(300_000).atEar, "for as long as it is held there")
        assertEquals(EarListen.Out(switchIn = "dana"), next { copy(near = false) })
        assertTrue(next(50) { copy(near = true) }.atEar, "and right back")
    }

    @Test
    fun aPushAloneIsLoudWhateverCoversThePhone() {
        now = now.copy(call = null)
        next()
        assertEquals(EarListen.Out(), next { copy(near = true) })
        // The call begins with the phone covered already: not raised.
        assertFalse(next { copy(call = "dana") }.atEar)
    }

    @Test
    fun aPocketStaysOnTheSpeaker() {
        // Dark and covered before the call was.
        now = now.copy(near = null, lit = false)
        next()
        assertFalse(next { copy(near = true) }.atEar)
        assertFalse(next(5_000) { copy(lit = true) }.atEar, "lit in the pocket: still covered")
        // Dark on the table, then put away.
        next { copy(near = false, lit = false) }
        assertFalse(next(EarListen.MOMENT_MS + 5_000) { copy(near = true) }.atEar)
        // Out, lit, and raised.
        next { copy(near = false, lit = true) }
        assertTrue(next(2_000) { copy(near = true) }.atEar)
    }

    @Test
    fun theScreenGoingDarkAMomentBeforeIsStillARaise() {
        next()
        next(1_000) { copy(lit = false) }
        assertTrue(next(EarListen.MOMENT_MS) { copy(near = true) }.atEar)
        next { copy(near = false, lit = true) }
        next { copy(lit = false) }
        assertFalse(next(EarListen.MOMENT_MS + 1) { copy(near = true) }.atEar)
    }

    @Test
    fun aTapKeepsItAfterLoweringUntilTheNextTap() {
        next()
        ear.tap("dana")
        assertEquals(EarListen.Out(atEar = true, screenOff = false, switchIn = "dana", kept = true), next(), "the screen on in the hand")
        assertTrue(next { copy(near = true) }.screenOff, "off against the cheek")
        assertEquals(EarListen.Out(atEar = true, switchIn = "dana", kept = true), next { copy(near = false) })
        ear.tap("dana")
        assertEquals(EarListen.Out(switchIn = "dana"), next())
    }

    @Test
    fun whatIsKeptNeverOutlivesTheCall() {
        next()
        ear.tap("dana")
        assertTrue(next().kept)
        assertEquals(EarListen.Out(), next { copy(call = null) })
        assertEquals(EarListen.Out(switchIn = "dana"), next { copy(call = "dana") })
        ear.tap("dana")
        next()
        assertEquals(EarListen.Out(switchIn = "family"), next { copy(call = "family") }, "nor goes into another")
        ear.tap("dana")
        assertFalse(next().kept, "a late tap on the call before does nothing")
    }

    @Test
    fun withHeadphonesThereIsNoSwitchAndRaisingDoesNothing() {
        now = now.copy(headset = true)
        next()
        assertEquals(EarListen.Out(), next { copy(near = true) })
        next { copy(near = false, headset = false) }
        ear.tap("dana")
        assertTrue(next().atEar)
        // Put on over it, and pulled out: still kept, never loud by itself.
        assertEquals(EarListen.Out(), next { copy(headset = true) })
        assertEquals(EarListen.Out(atEar = true, switchIn = "dana", kept = true), next { copy(headset = false) })
    }

    @Test
    fun aPhoneCallOrNoEarpieceIsLeftAlone() {
        now = now.copy(earpiece = false)
        next()
        assertEquals(EarListen.Out(), next { copy(near = true) })
    }

    @Test
    fun raisingPausesMyCameraAndLoweringBringsItBack() {
        now = now.copy(camera = true)
        assertNull(next().camera)
        assertEquals(EarListen.Camera.PAUSE, next { copy(near = true) }.camera)
        assertNull(next { copy(camera = false) }.camera, "said once")
        assertEquals(EarListen.Camera.RESUME, next { copy(near = false) }.camera)
        assertNull(next { copy(camera = true) }.camera)
        // Lowered before the pause was done: still brought back.
        assertEquals(EarListen.Camera.PAUSE, next { copy(near = true) }.camera)
        assertEquals(EarListen.Camera.RESUME, next { copy(near = false) }.camera)
    }

    @Test
    fun aCameraThatWasOffStaysOffAndKeepingLeavesItOn() {
        next()
        assertNull(next { copy(near = true) }.camera)
        assertNull(next { copy(near = false) }.camera)
        next { copy(camera = true) }
        ear.tap("dana")
        assertNull(next().camera, "kept: my camera goes on")
        assertEquals(EarListen.Camera.PAUSE, next { copy(near = true) }.camera, "kept and raised: paused")
        assertEquals(EarListen.Out(atEar = true, camera = EarListen.Camera.RESUME, switchIn = "dana", kept = true), next { copy(near = false, camera = false) })
    }

    @Test
    fun aCameraPausedInACallThatEndedIsNotBroughtBack() {
        next { copy(camera = true) }
        assertEquals(EarListen.Camera.PAUSE, next { copy(near = true) }.camera)
        assertEquals(EarListen.Out(), next { copy(call = null, camera = false) })
        assertNull(next { copy(near = false) }.camera)
    }

    // Which call it is (EarCall).
    private val me = LiveMe("hen", 1)
    private fun free(user: String) = Talker(user, 1, user, 1_000, handsFree = true, handsFreeSince = 1_000)
    private fun run(chat: String, state: PushState = PushState.LIVE) =
        MyRun(chat, state, PushMode.HANDS_FREE_VOICE, urgent = false, since = 1_000, handsFreeSince = 1_000, video = false)
    private fun view(talk: TalkUiState, now: Long) = LiveView.of(talk, LiveInputs(me, now))

    @Test
    fun aCallNeedsMeAndSomeoneElseHandsFree() {
        val both = TalkUiState(talking = mapOf("dana" to listOf(free("dana"))), runs = mapOf("dana" to run("dana")), myHandsFreeSince = mapOf("dana" to 1_000L))
        assertEquals("dana", EarCall().at(view(both, 2_000), 2_000))
        assertNull(EarCall().at(view(both.copy(runs = emptyMap(), myHandsFreeSince = emptyMap()), 2_000), 2_000), "only listening")
        assertNull(EarCall().at(view(both.copy(talking = emptyMap()), 2_000), 2_000), "I am alone")
        val held = both.copy(talking = mapOf("dana" to listOf(Talker("dana", 1, "a", 1_000))))
        assertNull(EarCall().at(view(held, 2_000), 2_000), "they only hold Push")
    }

    @Test
    fun theirRenewalsGapDoesNotEndIt() {
        val call = EarCall()
        val both = TalkUiState(talking = mapOf("dana" to listOf(free("dana"))), runs = mapOf("dana" to run("dana")), myHandsFreeSince = mapOf("dana" to 1_000L))
        assertEquals("dana", call.at(view(both, 2_000), 2_000))
        val gap = both.copy(talking = emptyMap())
        assertEquals("dana", call.at(view(gap, 5_000), 5_000))
        assertNull(call.at(view(gap, 2_001 + CallHold.HOLD_MS), 2_001 + CallHold.HOLD_MS))
        // They said they stopped: at once.
        call.at(view(both, 20_000), 20_000)
        assertNull(call.at(view(gap.copy(stoppedAt = mapOf("dana" to mapOf("dana" to 20_500L))), 20_600), 20_600))
    }

    @Test
    fun aRunWaitingForAPushElsewhereIsStillInItsCall() {
        val both = TalkUiState(
            talking = mapOf("dana" to listOf(free("dana"))), runs = mapOf("dana" to run("dana", PushState.PAUSED)), myHandsFreeSince = mapOf("dana" to 1_000L),
        )
        assertEquals("dana", EarCall().at(view(both, 2_000), 2_000))
    }
}
