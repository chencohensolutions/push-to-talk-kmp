package com.chencohen.ptt.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppUpdateTest {
    private val sha = "3F9093EF8D2E6821DA25587E2AE93C6F29DB49C2B04566602F30116C8AA01567"
    private fun release(version: String, url: String = "https://github.com/x/releases/download/v$version/talk-$version.apk", sha256: String = sha) =
        AppRelease(version, url, 65194670, sha256, "Pink.")

    @Test
    fun versionsCompareByNumber() {
        assertTrue(AppUpdate.isNewer("1.2.0", "1.1.0"))
        assertTrue(AppUpdate.isNewer("1.10.0", "1.9.3"))
        assertTrue(AppUpdate.isNewer("2.0", "1.99.99"))
        assertFalse(AppUpdate.isNewer("1.1.0", "1.1.0"))
        assertFalse(AppUpdate.isNewer("1.0.9", "1.1.0"))
        assertFalse(AppUpdate.isNewer("1.1", "1.1.0"))
        assertFalse(AppUpdate.isNewer("1.1.0", "1.1.0-debug"))
        assertTrue(AppUpdate.isNewer("1.1.1", "1.1.0-debug"))
        assertFalse(AppUpdate.isNewer("x", "1.0.0"))
    }

    @Test
    fun aNewerReleaseIsOfferedWithItsChecksumInLowercase() {
        val offer = AppUpdate.offer(release("1.3.0"), "1.2.0")!!
        assertEquals("1.3.0", offer.version)
        assertEquals(sha.lowercase(), offer.sha256)
        assertEquals("talk-1.3.0.apk", offer.apkName)
    }

    @Test
    fun nothingToOffer() {
        assertNull(AppUpdate.offer(null, "1.2.0"), "the server read no release")
        assertNull(AppUpdate.offer(release("1.2.0"), "1.2.0"), "the same version")
        assertNull(AppUpdate.offer(release("1.1.0"), "1.2.0"), "an older one")
        assertNull(AppUpdate.offer(release("1.3.0", url = "http://github.com/talk.apk"), "1.2.0"), "not https")
        assertNull(AppUpdate.offer(release("1.3.0", sha256 = "abc"), "1.2.0"), "no real checksum")
    }

    @Test
    fun aPushNotifiesOncePerVersion() {
        val offer = AppUpdate.offer(release("1.3.0"), "1.2.0")
        assertTrue(AppUpdate.notify(offer, null))
        assertTrue(AppUpdate.notify(offer, "1.2.5"))
        assertFalse(AppUpdate.notify(offer, "1.3.0"))
        assertFalse(AppUpdate.notify(null, null))
    }

    @Test
    fun installsOnlyWhenNothingIsGoingOn() {
        val quiet = com.chencohen.ptt.messaging.MessagingState()
        assertTrue(AppUpdate.quiet(quiet))
        val t = com.chencohen.ptt.talk.TalkUiState()
        assertFalse(AppUpdate.quiet(quiet.copy(talk = t.copy(own = com.chencohen.ptt.talk.OwnTalk("dana", "c1", com.chencohen.ptt.talk.TalkPhase.TALKING, 0)))))
        assertFalse(AppUpdate.quiet(quiet.copy(talk = t.copy(playing = com.chencohen.ptt.talk.NowPlaying("dana", "c1", "dana", live = true)))))
        assertFalse(AppUpdate.quiet(quiet.copy(talk = t.copy(queued = listOf("c2")))))
        assertFalse(AppUpdate.quiet(quiet.copy(talk = t.copy(talking = mapOf("dana" to listOf(com.chencohen.ptt.talk.Talker("dana", 1, "c1", 0)))))))
        assertFalse(AppUpdate.quiet(quiet.copy(live = com.chencohen.ptt.talk.LiveState(room = "dana"))))
        assertFalse(AppUpdate.quiet(quiet.copy(live = com.chencohen.ptt.talk.LiveState(joining = true))))
    }

    @Test
    fun testBuildsUpdateFromDebugLatest() {
        val notes = "Debug build of main at 383e734 (version 1.4.84), built 2026-12-12 22:00 UTC.\n\nVersion code: 1000005123\n\nA subject"
        assertEquals(1_000_005_123L, AppUpdate.testBuildCode(notes))
        assertNull(AppUpdate.testBuildCode("Debug build of main at 383e734 (version 1.4.84)"), "an older build's notes")
        val url = "https://github.com/x/releases/download/debug-latest/talk-debug.apk"
        val digest = "sha256:" + sha.lowercase()
        val offer = AppUpdate.testBuildOffer("1.4.84", 1_000_005_123L, url, 147164652, digest, notes, 1_000_005_100L)!!
        assertEquals("1.4.84 build 5123", offer.version)
        assertEquals("talk-1.4.84-build-5123.apk", offer.apkName)
        assertEquals(sha.lowercase(), offer.sha256)
        // A test build installed from a release-numbered build (before the commit count) takes it too.
        assertTrue(AppUpdate.testBuildOffer("1.4.84", 1_000_005_123L, url, 1, digest, notes, 1_004_083L) != null)
    }

    @Test
    fun mainsNextBuildPassesABranchBuild() {
        val url = "https://github.com/x/releases/download/debug-latest/talk-debug.apk"
        fun offered(main: Long, phone: Long) =
            AppUpdate.testBuildOffer("1.4.102", main, url, 1, "sha256:" + sha.lowercase(), "", phone) != null
        // Main's 1521st commit, over a branch of its 1520th with nine or more commits of its own.
        assertTrue(offered(1_000_015_210L, 1_000_015_209L))
        assertFalse(offered(1_000_015_200L, 1_000_015_201L), "the main the branch started from")
        assertTrue(offered(1_000_015_210L, 1_000_001_652L), "a build from before the ten per commit")
    }

    @Test
    fun aBranchBuildIsKnownByItsCode() {
        assertTrue(AppUpdate.branchBuild(1_000_015_213L))
        assertFalse(AppUpdate.branchBuild(1_000_015_210L), "main's own build")
        assertFalse(AppUpdate.branchBuild(1_004_083L), "a release's code")
    }

    @Test
    fun noTestBuildToOffer() {
        val url = "https://github.com/x/releases/download/debug-latest/talk-debug.apk"
        val digest = "sha256:" + sha.lowercase()
        assertNull(AppUpdate.testBuildOffer("1.4.84", 1_000_005_123L, url, 1, digest, "", 1_000_005_123L), "the same build")
        assertNull(AppUpdate.testBuildOffer("1.4.84", 1_000_005_000L, url, 1, digest, "", 1_000_005_123L), "older than a branch build")
        assertNull(AppUpdate.testBuildOffer("1.4.84", null, url, 1, digest, "", 1_004_083L), "no code in the notes")
        assertNull(AppUpdate.testBuildOffer("1.4.84", 1_004_084L, url, 1, digest, "", 1_004_083L), "a release-numbered code")
        assertNull(AppUpdate.testBuildOffer("1.4.84", 1_000_005_123L, url, 1, null, "", 1_004_083L), "no digest")
        assertNull(AppUpdate.testBuildOffer("1.4.84", 1_000_005_123L, url, 1, "md5:abc", "", 1_004_083L), "not a SHA-256")
        assertNull(AppUpdate.testBuildOffer("1.4.84", 1_000_005_123L, "http://x/talk.apk", 1, digest, "", 1_004_083L), "not https")
    }
}
