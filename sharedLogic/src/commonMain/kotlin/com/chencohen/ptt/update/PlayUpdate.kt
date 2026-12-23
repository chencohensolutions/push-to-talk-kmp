package com.chencohen.ptt.update

/** What Play's in-app updates answered for this phone (`AppUpdateInfo`), reduced to what the app acts on. */
enum class PlayAnswer {
    /** Play has a newer build and lets it download in the background (flexible). */
    AVAILABLE,

    /** Play is downloading the build the user accepted. */
    DOWNLOADING,

    /** The build is downloaded: installing it restarts Talk. */
    DOWNLOADED,

    /** Play has nothing newer for this phone (yet: its cache can lag behind a new release for hours). */
    NONE,

    /** Play couldn't be asked (no Play Store, not installed from Play, offline). */
    FAILED,
}

/** What the Play build does next. */
enum class PlayStep {
    NOTHING,

    /** Play's own "Update?" dialog (flexible): one tap, and Play downloads in the background while Talk goes on. */
    PLAY_SCREEN,

    /**
     * Talk's page in the Play Store: opening it makes Play read the new build, and its Update is the one tap. For when
     * the server has a newer release that Play's in-app updates don't show yet.
     */
    STORE_PAGE,

    /** Install the downloaded build (`completeUpdate`): Talk restarts on its new version. */
    INSTALL,

    /** The build is downloaded and waits for a moment to install; Restart (the card, Settings) installs it now. */
    SHOW_READY,
}

/**
 * Where the Play build's update stands, for the home card and Settings: the server's newer release ([release], null
 * when there is none or it is unknown), Play's download ([percent] while it runs) and whether it is [downloaded].
 */
data class PlayProgress(val release: AppRelease?, val percent: Int?, val downloaded: Boolean) {
    /** Whether there is anything to show: a newer release, a download or a downloaded build. */
    val showing: Boolean get() = release != null || percent != null || downloaded

    companion object {
        val NONE = PlayProgress(null, null, false)
    }
}

/**
 * Updates of the Play build (docs/design.md, "App updates", "The Play build"). Play installs them; the server's
 * `app_update` push and its `appRelease` say a new version is out, usually before Play's cache on the phone knows it.
 * Play's flexible flow (2026-12-04, hen: "download in background"): one tap on Play's dialog downloads while Talk goes
 * on, then it installs by itself (2026-12-23, hen: one tap, not a second one to install).
 */
object PlayUpdate {
    /**
     * The user asked to update (the notification's tap, the home card, Settings): Restart once downloaded, Play's
     * dialog when Play has the build, nothing while it downloads, else the Store page, where the build shows once Play
     * looks again.
     */
    fun asked(answer: PlayAnswer): PlayStep = when (answer) {
        PlayAnswer.DOWNLOADED -> PlayStep.INSTALL
        PlayAnswer.AVAILABLE -> PlayStep.PLAY_SCREEN
        PlayAnswer.DOWNLOADING -> PlayStep.NOTHING
        PlayAnswer.NONE, PlayAnswer.FAILED -> PlayStep.STORE_PAGE
    }

    /**
     * Talk came to the screen by itself: a downloaded build is shown with Restart, and installs once Talk is left; a new build Play has is offered once
     * per version ([offeredCode], the version code offered before) and only when nothing is going on ([quiet]).
     */
    fun opened(answer: PlayAnswer, availableCode: Int, offeredCode: Int, quiet: Boolean): PlayStep = when {
        answer == PlayAnswer.DOWNLOADED -> PlayStep.SHOW_READY
        answer == PlayAnswer.AVAILABLE && availableCode != offeredCode && quiet -> PlayStep.PLAY_SCREEN
        else -> PlayStep.NOTHING
    }

    /**
     * The build is downloaded: whether it installs now. The user said yes in Play's dialog, so it never asks again; it
     * only waits while installing, which restarts Talk, would cut something off: a call or talk (not [quiet]), or on
     * screen a page being used. [atRest]: the page in front is home or App updates, where nothing is lost. Off screen
     * Play installs with nothing to see. Asked again until it installs.
     */
    fun downloaded(onScreen: Boolean, atRest: Boolean, quiet: Boolean): PlayStep =
        if (quiet && (!onScreen || atRest)) PlayStep.INSTALL else PlayStep.SHOW_READY

    /**
     * The server's release, if it is newer than this build: the home card, Settings and the `app_update` notification
     * show it, whatever Play answers (the tap goes to Play's dialog or the Store page, [asked]).
     */
    fun newer(release: AppRelease?, current: String): AppRelease? =
        release?.takeIf { AppUpdate.isNewer(it.version, current) }
}
