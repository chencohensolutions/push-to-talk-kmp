package com.chencohen.ptt.update

/**
 * A release of the app, as the server read it from GitHub (`appRelease`): its version, the APK's download address,
 * size and SHA-256.
 */
data class AppRelease(
    val version: String,
    val apkUrl: String,
    val size: Long,
    val sha256: String,
    val notes: String,
) {
    /** The name the download is kept under: talk-<version>.apk ("1.4.84 build 5123": talk-1.4.84-build-5123.apk). */
    val apkName: String get() = "talk-${version.replace(' ', '-')}.apk"
}

/**
 * App updates (docs/design.md, "App updates"): the server watches the GitHub releases and pushes `app_update` when a
 * new one is out; the phone reads `appRelease` and compares it with itself. The download and the install are the
 * platform's.
 */
object AppUpdate {
    /** Whether [candidate] ("1.2.0") is a later version than [current] ("1.1.0", or "1.1.0-debug"). */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = parts(candidate) ?: return false
        val b = parts(current) ?: return true
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /**
     * What the server answered, if it is a release to offer: a version, an https APK address and a 64-hex SHA-256
     * (lowercase), newer than [current]. Anything else is ignored.
     */
    fun offer(release: AppRelease?, current: String): AppRelease? {
        release ?: return null
        val sha = release.sha256.lowercase()
        if (sha.length != 64 || !sha.all { it.isDigit() || it in 'a'..'f' }) return null
        if (!release.apkUrl.startsWith("https://")) return null
        if (!isNewer(release.version, current)) return null
        return release.copy(sha256 = sha)
    }

    /** Whether an `app_update` push shows a notification: an offer not notified before ([notified], its version). */
    fun notify(offer: AppRelease?, notified: String?): Boolean = offer != null && offer.version != notified

    /**
     * Whether an update may install now without cutting anything off: no call, nothing played or queued, no burst of
     * this phone's or anyone's, no live room. Installing restarts the app.
     */
    fun quiet(state: com.chencohen.ptt.messaging.MessagingState): Boolean =
        state.call == null && state.talk.own == null && state.talk.playing == null && state.talk.queued.isEmpty() &&
            state.talk.talking.isEmpty() && state.live.room == null && !state.live.joining

    /**
     * Test builds (2026-12-12, hen: "i want the test release to auto update also"). A debug build updates itself from
     * CI's rolling `debug-latest` prerelease, the newest build of main, signed with the same debug key. Every debug
     * build's version code is [TEST_BUILD_BASE] plus ten for each of main's commits it is built on, and up to nine for a
     * branch's own (androidApp/build.gradle.kts), so a build on a branch is higher than the main it started from, and
     * main's next build is higher than both. The release's notes carry its code on a line "Version code: N" (build.yml).
     */
    const val TEST_BUILD_BASE = 1_000_000_000L

    /**
     * Whether a test build with this version [code] was built on a branch, with commits main doesn't have: main's own
     * builds end in 0. It waits for a tap on Update (2026-12-23, hen: a build being tried isn't replaced by itself).
     */
    fun branchBuild(code: Long): Boolean = code > TEST_BUILD_BASE && (code - TEST_BUILD_BASE) % 10 != 0L

    /** The "Version code: N" line of debug-latest's notes; null without one. */
    fun testBuildCode(notes: String): Long? =
        Regex("""(?m)^\s*Version code:\s*(\d+)\s*$""").find(notes)?.groupValues?.get(1)?.toLongOrNull()

    /**
     * debug-latest, if it is a build to offer this test build ([currentCode], its own version code): its APK [apkUrl]
     * (https), its [digest] as GitHub gives it ("sha256:<64 hex>"), a test build's code ([code]) above [currentCode].
     * The version shown is "<versionName> build <code above the base>".
     */
    fun testBuildOffer(versionName: String, code: Long?, apkUrl: String, size: Long, digest: String?, notes: String, currentCode: Long): AppRelease? {
        code ?: return null
        if (code <= TEST_BUILD_BASE || code <= currentCode) return null
        val sha = digest?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:") ?: return null
        val name = versionName.ifBlank { "test" }
        // offer's checks (https, the SHA-256's form); the code above already said newer.
        return offer(AppRelease("1", apkUrl, size, sha, notes), "0")?.copy(version = "$name build ${code - TEST_BUILD_BASE}")
    }

    private fun parts(version: String): List<Int>? {
        val core = version.substringBefore('-').substringBefore('+')
        val numbers = core.split('.').map { it.toIntOrNull() ?: return null }
        return numbers.takeIf { it.isNotEmpty() }
    }
}
