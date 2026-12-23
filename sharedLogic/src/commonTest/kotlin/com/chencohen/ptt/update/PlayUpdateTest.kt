package com.chencohen.ptt.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayUpdateTest {
    private fun release(version: String) = AppRelease(version, "https://github.com/x/talk.apk", 1, "a".repeat(64), "")

    @Test
    fun anAskedUpdateDownloadsInstallsOrOpensTheStorePage() {
        assertEquals(PlayStep.PLAY_SCREEN, PlayUpdate.asked(PlayAnswer.AVAILABLE))
        assertEquals(PlayStep.NOTHING, PlayUpdate.asked(PlayAnswer.DOWNLOADING), "already downloading")
        assertEquals(PlayStep.INSTALL, PlayUpdate.asked(PlayAnswer.DOWNLOADED), "Restart")
        assertEquals(PlayStep.STORE_PAGE, PlayUpdate.asked(PlayAnswer.NONE), "Play's cache is behind the release")
        assertEquals(PlayStep.STORE_PAGE, PlayUpdate.asked(PlayAnswer.FAILED))
    }

    @Test
    fun openingOffersANewBuildOncePerVersionWhenQuiet() {
        assertEquals(PlayStep.PLAY_SCREEN, PlayUpdate.opened(PlayAnswer.AVAILABLE, 1004056, 1004055, quiet = true))
        assertEquals(PlayStep.NOTHING, PlayUpdate.opened(PlayAnswer.AVAILABLE, 1004056, 1004056, quiet = true), "offered before")
        assertEquals(PlayStep.NOTHING, PlayUpdate.opened(PlayAnswer.AVAILABLE, 1004056, 0, quiet = false), "a call or talk")
        assertEquals(PlayStep.SHOW_READY, PlayUpdate.opened(PlayAnswer.DOWNLOADED, 1004056, 1004056, quiet = false))
        assertEquals(PlayStep.NOTHING, PlayUpdate.opened(PlayAnswer.DOWNLOADING, 1004056, 1004056, quiet = true))
        assertEquals(PlayStep.NOTHING, PlayUpdate.opened(PlayAnswer.NONE, 0, 0, quiet = true))
        assertEquals(PlayStep.NOTHING, PlayUpdate.opened(PlayAnswer.FAILED, 0, 0, quiet = true))
    }

    @Test
    fun aFinishedDownloadInstallsByItselfUnlessItCutsSomethingOff() {
        assertEquals(PlayStep.INSTALL, PlayUpdate.downloaded(onScreen = false, atRest = false, quiet = true))
        assertEquals(PlayStep.INSTALL, PlayUpdate.downloaded(onScreen = true, atRest = true, quiet = true), "on home: no second tap")
        assertEquals(PlayStep.SHOW_READY, PlayUpdate.downloaded(onScreen = true, atRest = false, quiet = true), "in a chat or filming")
        assertEquals(PlayStep.SHOW_READY, PlayUpdate.downloaded(onScreen = false, atRest = false, quiet = false), "a call or talk")
        assertEquals(PlayStep.SHOW_READY, PlayUpdate.downloaded(onScreen = true, atRest = true, quiet = false), "a call or talk, on home")
    }

    @Test
    fun theServersReleaseShowsOnlyWhenNewer() {
        assertEquals("1.4.56", PlayUpdate.newer(release("1.4.56"), "1.4.55")?.version)
        assertNull(PlayUpdate.newer(release("1.4.55"), "1.4.55"))
        assertNull(PlayUpdate.newer(release("1.4.54"), "1.4.55"))
        assertNull(PlayUpdate.newer(null, "1.4.55"))
    }

    @Test
    fun progressShowsWhenThereIsSomething() {
        assertFalse(PlayProgress.NONE.showing)
        assertTrue(PlayProgress(release("1.4.56"), null, false).showing)
        assertTrue(PlayProgress(null, 40, false).showing)
        assertTrue(PlayProgress(null, null, true).showing)
    }
}
