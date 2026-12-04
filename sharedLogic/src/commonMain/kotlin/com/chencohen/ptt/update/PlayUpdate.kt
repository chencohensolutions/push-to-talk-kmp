package com.chencohen.ptt.update

/** What Play's in-app updates answered for this phone (`AppUpdateInfo`), reduced to what the app acts on. */
enum class PlayAnswer {
    /** Play has a newer build and lets it install at once (immediate). */
    AVAILABLE,

    /** An update the app started earlier is still going on: it is resumed. */
    IN_PROGRESS,

    /** Play has nothing newer for this phone (yet: its cache can lag behind a new release for hours). */
    NONE,

    /** Play couldn't be asked (no Play Store, not installed from Play, offline). */
    FAILED,
}

/** What the Play build does next. */
enum class PlayStep {
    NOTHING,

    /** Play's own update screen (immediate): one tap, Play downloads, installs and restarts Talk. */
    PLAY_SCREEN,

    /**
     * Talk's page in the Play Store: opening it makes Play read the new build, and its Update is the one tap. For when
     * the server has a newer release that Play's in-app updates don't show yet.
     */
    STORE_PAGE,
}

/**
 * Updates of the Play build (docs/design.md, "App updates", "The Play build"). Play installs them; the server's
 * `app_update` push and its `appRelease` say a new version is out, usually before Play's cache on the phone knows it.
 */
object PlayUpdate {
    /**
     * The user asked to update (the notification's tap, the home card's Update, Settings): Play's screen when Play has
     * the build, else the Store page, where the build shows once Play looks again.
     */
    fun asked(answer: PlayAnswer): PlayStep = when (answer) {
        PlayAnswer.AVAILABLE, PlayAnswer.IN_PROGRESS -> PlayStep.PLAY_SCREEN
        PlayAnswer.NONE, PlayAnswer.FAILED -> PlayStep.STORE_PAGE
    }

    /**
     * Talk came to the screen by itself: an update going on is resumed; a new build Play has is offered once per
     * version ([offeredCode], the version code offered before) and only when nothing is going on ([quiet]).
     */
    fun opened(answer: PlayAnswer, availableCode: Int, offeredCode: Int, quiet: Boolean): PlayStep = when {
        answer == PlayAnswer.IN_PROGRESS -> PlayStep.PLAY_SCREEN
        answer == PlayAnswer.AVAILABLE && availableCode != offeredCode && quiet -> PlayStep.PLAY_SCREEN
        else -> PlayStep.NOTHING
    }

    /**
     * The server's release, if it is newer than this build: the home card, Settings and the `app_update` notification
     * show it, whatever Play answers (the tap goes to Play's screen or the Store page, [asked]).
     */
    fun newer(release: AppRelease?, current: String): AppRelease? =
        release?.takeIf { AppUpdate.isNewer(it.version, current) }
}
