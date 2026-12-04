package com.chencohen.ptt.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayUpdateTest {
    private fun release(version: String) = AppRelease(version, "https://github.com/x/talk.apk", 1, "a".repeat(64), "")

    @Test
    fun anAskedUpdateIsPlaysScreenWhenPlayHasItElseTheStorePage() {
        assertEquals(PlayStep.PLAY_SCREEN, PlayUpdate.asked(PlayAnswer.AVAILABLE))
        assertEquals(PlayStep.PLAY_SCREEN, PlayUpdate.asked(PlayAnswer.IN_PROGRESS))
        assertEquals(PlayStep.STORE_PAGE, PlayUpdate.asked(PlayAnswer.NONE), "Play's cache is behind the release")
        assertEquals(PlayStep.STORE_PAGE, PlayUpdate.asked(PlayAnswer.FAILED))
    }

    @Test
    fun openingOffersANewBuildOncePerVersionWhenQuiet() {
        assertEquals(PlayStep.PLAY_SCREEN, PlayUpdate.opened(PlayAnswer.AVAILABLE, 1004056, 1004055, quiet = true))
        assertEquals(PlayStep.NOTHING, PlayUpdate.opened(PlayAnswer.AVAILABLE, 1004056, 1004056, quiet = true), "offered before")
        assertEquals(PlayStep.NOTHING, PlayUpdate.opened(PlayAnswer.AVAILABLE, 1004056, 0, quiet = false), "a call or talk")
        assertEquals(PlayStep.PLAY_SCREEN, PlayUpdate.opened(PlayAnswer.IN_PROGRESS, 1004056, 1004056, quiet = false), "resumed")
        assertEquals(PlayStep.NOTHING, PlayUpdate.opened(PlayAnswer.NONE, 0, 0, quiet = true))
        assertEquals(PlayStep.NOTHING, PlayUpdate.opened(PlayAnswer.FAILED, 0, 0, quiet = true))
    }

    @Test
    fun theServersReleaseShowsOnlyWhenNewer() {
        assertEquals("1.4.56", PlayUpdate.newer(release("1.4.56"), "1.4.55")?.version)
        assertNull(PlayUpdate.newer(release("1.4.55"), "1.4.55"))
        assertNull(PlayUpdate.newer(release("1.4.54"), "1.4.55"))
        assertNull(PlayUpdate.newer(null, "1.4.55"))
    }
}
