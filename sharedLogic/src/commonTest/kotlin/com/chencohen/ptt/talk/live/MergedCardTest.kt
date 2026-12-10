package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.live.SideState.HANDS_FREE
import com.chencohen.ptt.talk.live.SideState.HOLD
import com.chencohen.ptt.talk.live.SideState.QUIET
import com.chencohen.ptt.talk.live.SideState.VIDEO
import com.chencohen.ptt.util.Elapsed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The merged floating bar's layout (hen 2026-12-02/03): one case per state, against the mock's numbers. */
class MergedCardTest {
    private val screenW = 384f
    private val screenH = 800f

    private fun lay(her: SideState, me: SideState, chatOpen: Boolean = false, want: Float = 0f) =
        MergedCard.layout(MergedInput(her, me, chatOpen, want, screenW, screenH))

    /** The three row heights and what goes with each: quiet, under the voice timer's line, under videos. */
    private class Case(
        val her: SideState,
        val me: SideState,
        val kind: MergedTimer,
        val rowY: Float,
        val cardW: Float = 160f,
        val videoHersX: Float? = null,
        val videoMineX: Float? = null,
    )

    private fun check(c: Case) {
        val l = lay(c.her, c.me)
        val name = "${c.her}/${c.me}"
        val held = c.me == HOLD
        val height = c.rowY + 24 + 4 + (if (held) 40 else 0) + 8
        assertEquals(c.rowY, l.rowY, name)
        assertEquals(MRect(-c.cardW / 2, 0f, c.cardW, height, 1f, if (height <= 70) height / 2 else 26f), l.card, name)
        assertEquals(MRect.circle(0f, c.rowY, if (held) 54f else 48f), l.face, name)
        assertEquals(MRect.circle(-50f, c.rowY, 40f), l.silence, name)
        val herHf = c.her == HANDS_FREE || c.her == VIDEO
        assertEquals(MRect.circle(50f, c.rowY, 40f, if (herHf) 1f else 0.22f), l.hang, name)
        assertEquals(c.kind, l.timerKind, name)
        val video = c.videoHersX != null || c.videoMineX != null
        val timerAlpha = if (c.kind == MergedTimer.NONE) 0f else 1f
        assertEquals(MRect(-32f, if (video) 164f else 7f, 64f, 22f, timerAlpha, 11f), l.timer, name)
        val noVideo = MRect.circle(0f, c.rowY, 48f, 0f)
        assertEquals(c.videoHersX?.let { MRect(it, 8f, 138f, 184f, 1f, 16f) } ?: noVideo, l.videoHers, name)
        assertEquals(c.videoMineX?.let { MRect(it, 8f, 138f, 184f, 1f, 16f) } ?: noVideo, l.videoMine, name)
        if (held) {
            assertEquals(MRect.circle(0f, c.rowY + 52, 34f), l.lock, name)
            assertEquals(l.silence, l.sideTarget, name)
        } else {
            assertEquals(MRect.circle(0f, c.rowY + 24, 0f, 0f), l.lock, name)
            assertEquals(MRect.circle(-50f, c.rowY, 0f, 0f), l.sideTarget, name)
        }
        assertEquals(MRect(-14f, height - 7, 28f, 3f, 0.5f, 2f), l.handle, name)
        assertEquals(MRect(-184f, height, 368f, 0f, 0f), l.chat, name)
    }

    @Test
    fun quiet() {
        check(Case(QUIET, QUIET, MergedTimer.NONE, 28f))
        val l = lay(QUIET, QUIET)
        assertEquals(MRect(-80f, 0f, 160f, 64f, 1f, 32f), l.card)
        assertEquals(0f, l.face.centreX)
        assertEquals(28f, l.face.centreY)
        assertEquals(48f, l.face.w)
    }

    @Test
    fun sheHolds() = check(Case(HOLD, QUIET, MergedTimer.NONE, 28f))

    @Test
    fun iHold() {
        check(Case(QUIET, HOLD, MergedTimer.NONE, 28f))
        val l = lay(QUIET, HOLD)
        assertEquals(54f, l.face.w)
        assertEquals(0f, l.lock.centreX)
        assertEquals(80f, l.lock.centreY)
        assertEquals(104f, l.card.h)
    }

    @Test
    fun sheIsHandsFree() = check(Case(HANDS_FREE, QUIET, MergedTimer.HERS, 54f))

    @Test
    fun iAmHandsFree() = check(Case(QUIET, HANDS_FREE, MergedTimer.MINE, 54f))

    @Test
    fun sheIsOnVideo() = check(Case(VIDEO, QUIET, MergedTimer.HERS, 222f, videoHersX = -69f))

    @Test
    fun iAmOnVideo() = check(Case(QUIET, VIDEO, MergedTimer.MINE, 222f, videoMineX = -69f))

    @Test
    fun bothHold() = check(Case(HOLD, HOLD, MergedTimer.NONE, 28f))

    @Test
    fun bothHandsFree() = check(Case(HANDS_FREE, HANDS_FREE, MergedTimer.JOINT, 54f))

    @Test
    fun bothOnVideo() {
        check(Case(VIDEO, VIDEO, MergedTimer.JOINT, 222f, cardW = 300f, videoHersX = -142f, videoMineX = 4f))
        val l = lay(VIDEO, VIDEO)
        assertEquals(300f, l.card.w)
        assertEquals(-142f, l.videoHers.x)
        assertEquals(4f, l.videoMine.x)
        assertEquals(164f, l.timer.y)
        assertEquals(222f, l.rowY)
    }

    @Test
    fun sheHoldsWhileIAmHandsFree() = check(Case(HOLD, HANDS_FREE, MergedTimer.MINE, 54f))

    @Test
    fun iHoldWhileSheIsHandsFree() = check(Case(HANDS_FREE, HOLD, MergedTimer.HERS, 54f))

    @Test
    fun sheHoldsWhileIAmOnVideo() = check(Case(HOLD, VIDEO, MergedTimer.MINE, 222f, videoMineX = -69f))

    @Test
    fun iHoldWhileSheIsOnVideo() = check(Case(VIDEO, HOLD, MergedTimer.HERS, 222f, videoHersX = -69f))

    @Test
    fun sheOnVoiceIOnVideo() = check(Case(HANDS_FREE, VIDEO, MergedTimer.JOINT, 222f, videoMineX = -69f))

    @Test
    fun iOnVoiceSheOnVideo() = check(Case(VIDEO, HANDS_FREE, MergedTimer.JOINT, 222f, videoHersX = -69f))

    @Test
    fun theChatOpenWhileQuiet() {
        val l = lay(QUIET, QUIET, chatOpen = true, want = 200f)
        assertEquals(MRect(-184f, 0f, 368f, 318f, 1f, 26f), l.card)
        assertEquals(MRect(-184f, 56f, 368f, 262f), l.chat)
        assertEquals(0f, l.handle.alpha)
        assertEquals(28f, l.face.centreY)
        // More wanted than the screen's share: it stops there.
        assertEquals(800f * 0.55f - 56 + 62, lay(QUIET, QUIET, chatOpen = true, want = 2_000f).chat.h, 0.001f)
    }

    @Test
    fun theChatOpenInACall() {
        val l = lay(HANDS_FREE, HANDS_FREE, chatOpen = true, want = 100f)
        assertEquals(MRect(-184f, 82f, 368f, 162f), l.chat)
        assertEquals(244f, l.card.h)
        assertEquals(54f, l.rowY)
        assertEquals(1f, l.timer.alpha)
    }

    @Test
    fun theChatOpenInAVideoCall() {
        val l = lay(VIDEO, VIDEO, chatOpen = true, want = 2_000f)
        // The messages get what is left of the screen's share under the videos.
        val messages = 800f * 0.55f - 250f
        assertEquals(250f, l.chat.y)
        assertEquals(messages + 62, l.chat.h, 0.001f)
        assertEquals(258f + messages + 54, l.card.h, 0.001f)
        assertEquals(-184f, l.card.x)
        assertEquals(-142f, l.videoHers.x, "the videos stay where they were")
        // No room left at all: no messages, never less than none.
        val short = MergedCard.layout(MergedInput(VIDEO, VIDEO, true, 100f, 384f, 300f))
        assertEquals(62f, short.chat.h)
    }

    @Test
    fun theRowNeverMovesSideways() {
        val states = SideState.entries.flatMap { her -> SideState.entries.map { me -> lay(her, me) } }
        for (a in states) {
            for (b in states) {
                for (l in listOf(a, b)) {
                    assertEquals(-50f, l.silence.centreX)
                    assertEquals(0f, l.face.centreX)
                    assertEquals(50f, l.hang.centreX)
                }
                // The row only moves down or up by the timer's line, the videos, or the one less the other.
                for (move in listOf(
                    b.silence.centreY - a.silence.centreY,
                    b.face.centreY - a.face.centreY,
                    b.hang.centreY - a.hang.centreY,
                )) {
                    assertTrue(kotlin.math.abs(move) in listOf(0f, 26f, 168f, 194f), "moved $move")
                }
            }
        }
    }

    @Test
    fun aMoveTakesEveryPartInAStraightLine() {
        val a = lay(QUIET, QUIET)
        val b = lay(HANDS_FREE, QUIET)
        assertEquals(a, MergedLayout.between(a, b, 0f).copy(timerKind = a.timerKind))
        assertEquals(b, MergedLayout.between(a, b, 1f))
        val half = MergedLayout.between(a, b, 0.5f)
        assertEquals(41f, half.rowY)
        assertEquals(41f, half.face.centreY)
        assertEquals(0f, half.face.centreX)
        assertEquals(0.5f, half.timer.alpha)
        assertEquals(77f, half.card.h)
    }

    @Test
    fun theTimersClockPastAnHour() {
        assertEquals("0:04", Elapsed.long(4))
        assertEquals("59:59", Elapsed.long(3_599))
        assertEquals("1:00:00", Elapsed.long(3_600))
        assertEquals("2:05:09", Elapsed.long(7_509))
    }

    @Test
    fun hersOnTheLeftMineOnTheRight() {
        val l = lay(VIDEO, VIDEO)
        assertTrue(l.videoHers.right < 0f && l.videoMine.x > 0f)
        assertEquals(8f, l.videoMine.x - l.videoHers.right)
    }
    // ---- The face bar at the top (2026-12-10): one capsule with the call, hugging what it holds ----------------------

    private fun face(her: SideState, me: SideState, menu: Boolean, chatOpen: Boolean = false, faces: Int = 0, clock: Boolean = true) =
        MergedCard.layout(MergedInput(her, me, chatOpen, 0f, screenW, screenH, faceMenu = menu, callFaces = faces, clock = clock))

    @Test
    fun foldedItHugsHerFaceAndTheStandingMore() {
        val l = face(QUIET, QUIET, menu = false)
        assertEquals(MRect.circle(0f, 28f, 48f), l.face)
        // The half moon's square round the far end's centre, 18 dp from her face's (FaceBar.Moon).
        assertEquals(MRect(-10f, 0f, 56f, 56f, 1f, 28f), l.more)
        // 4 dp round her face: she sits in one round end, the moon in the other; no handle.
        assertEquals(MRect(-28f, 0f, 74f, 56f, 1f, 28f), l.card)
        assertEquals(l.face.centreX + FaceBar.Moon.D_DP, l.more.centreX)
        assertEquals(0f, l.handle.alpha)
        assertEquals(0f, l.menu)
    }

    @Test
    fun theFaceStaysPutWhateverJoinsTheCapsule() {
        val folded = face(QUIET, QUIET, menu = false)
        val states = listOf(
            face(QUIET, QUIET, menu = true),
            face(HANDS_FREE, QUIET, menu = false),
            face(HANDS_FREE, HANDS_FREE, menu = false, faces = 1),
            face(HANDS_FREE, HANDS_FREE, menu = true, faces = 2),
            face(QUIET, HOLD, menu = false),
        )
        for (l in states) {
            assertEquals(folded.face.centreX, l.face.centreX)
            assertEquals(folded.face.centreY, l.face.centreY)
        }
    }

    @Test
    fun theCallsFacesAndTimeFollowHerFaceInTheRow() {
        val l = face(HANDS_FREE, HANDS_FREE, menu = false, faces = 1)
        assertEquals(listOf(MRect.circle(47f, 28f, 34f)), l.callFaces)
        assertEquals(MRect(70f, 17f, MergedCard.TIMER_W, MergedCard.TIMER_H, 1f, 11f), l.timer)
        // The moon is last, at the capsule's far end.
        assertEquals(70f + MergedCard.TIMER_W + FaceBar.Moon.D_DP - 24f - 28f, l.more.x)
        assertEquals(l.more.right, l.card.right)
        // One capsule: as tall as the quiet one.
        assertEquals(56f, l.card.h)
    }

    @Test
    fun manyCallFacesOverlapAndStayOnTheScreen() {
        val wide = MergedCard.layout(MergedInput(HANDS_FREE, HANDS_FREE, false, 0f, 600f, screenH, faceMenu = false, callFaces = 3))
        assertEquals(3, wide.callFaces.size)
        assertEquals(40f, wide.callFaces[1].x - wide.callFaces[0].x)
        val narrow = MergedCard.layout(MergedInput(HANDS_FREE, HANDS_FREE, false, 0f, 400f, screenH, faceMenu = false, callFaces = 3))
        assertEquals(2, narrow.callFaces.size)
        assert(narrow.callFaces[1].x - narrow.callFaces[0].x < 40f)
        assert(narrow.card.right <= 400f / 2 - MergedCard.SIDE_MARGIN + 0.01f)
        assertEquals(0f, narrow.face.centreX)
    }

    @Test
    fun withoutTheClockTheTimeTakesNoRoom() {
        val l = face(HANDS_FREE, QUIET, menu = false, clock = false)
        assertEquals(0f, l.timer.alpha)
        assertEquals(-10f, l.more.x)
    }

    @Test
    fun theMenuIsARowUnderHerFaceAndTheCardGrowsDownAndOut() {
        val shut = face(QUIET, QUIET, menu = false)
        val out = face(QUIET, QUIET, menu = true)
        assertEquals(1f, out.menu)
        // "⋮" goes while the menu is out (hen: "remove the menu button when expanded"); its room stays, so nothing moves.
        assertEquals(0f, out.more.alpha)
        assertEquals(shut.more.x, out.more.x)
        val y = 28f + 24f + 8f + 20f
        assertEquals(MRect.circle(-50f, y, 40f), out.silence)
        assertEquals(MRect.circle(0f, y, 40f), out.chatButton)
        assertEquals(MRect.circle(50f, y, 40f, MergedCard.HANG_FAINT), out.hang)
        assertEquals(0f, out.card.y)
        assertEquals(shut.card.h + 48f, out.card.h)
        assertEquals(-74f, out.card.x)
        assertEquals(74f, out.card.right)
    }

    @Test
    fun heldTheMenuIsAwayAndTheHandsFreeTargetIsWhereSilenceWas() {
        val l = face(QUIET, HOLD, menu = true)
        assertEquals(0f, l.menu)
        assertEquals(0f, l.more.alpha)
        assertEquals(MRect.circle(-50f, l.rowY, 40f), l.sideTarget)
    }

    @Test
    fun withTheChatOpenTheMenuIsAway() {
        assertEquals(0f, face(QUIET, QUIET, menu = true, chatOpen = true).menu)
    }
}
