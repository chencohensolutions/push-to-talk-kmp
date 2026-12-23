package com.chencohen.ptt.update

/** Where an app update stands (Settings › App updates, and the home card). */
sealed interface UpdateState {
    /** Not looked yet, or looked and this is the latest; [checkedAt] 0 before the first look. */
    data class Latest(val checkedAt: Long) : UpdateState
    data object Checking : UpdateState
    data class Available(val release: AppRelease) : UpdateState
    data class Downloading(val release: AppRelease, val percent: Int) : UpdateState
    data class Installing(val release: AppRelease) : UpdateState
    /** Install unknown apps is off for Talk: Android's settings page opens, then Update again. */
    data class NeedsPermission(val release: AppRelease) : UpdateState
    data class Failed(val message: String, val release: AppRelease?) : UpdateState
    /** A debug build: it isn't signed with the release key, so releases can't install over it. */
    data object DebugBuild : UpdateState
}

/** What the installer answered for an update's session ([UpdateMachine.installed]). */
enum class InstallerStatus { NEEDS_USER, SUCCESS, ABORTED, FAILED }

/** What to do with the installer's "the user must confirm" ([UpdateMachine.installed]). */
enum class ConfirmBy {
    /** Nothing to confirm. */
    NONE,

    /** The user started it: the installer's own screen opens. */
    SCREEN,

    /** It ran with nobody looking: "Talk x is available. Tap to update." opens the installer's screen. */
    NOTIFICATION,
}

/** The background update's next step ([UpdateMachine.unattended]). */
enum class UnattendedStep {
    /** Nothing to do (automatic updates off, no offer): the work is done. */
    NOTHING,

    /**
     * Only the user can go on: Install unknown apps is off, or this is a branch's build, which waits for their tap.
     * Tell them once ([AppUpdate.notify]).
     */
    NOTIFY_ONCE,

    /** Busy (a check, a download or an install on), or the app in use: try again later. */
    LATER,

    /** Download, then look again ([UpdateMachine.mayInstall]) before installing. */
    DOWNLOAD,
}

/**
 * The app update's state machine (refactor step 8, second sweep: Android's AppUpdates held it beside the download and
 * the installer; iOS updates through the App Store, so only Android reads it now). The platform downloads, checks the
 * file and installs; this says which state comes next.
 */
object UpdateMachine {
    /** A check, a download or an install is on: Check now and Update wait. */
    fun busy(state: UpdateState): Boolean = state is UpdateState.Checking || state is UpdateState.Downloading || state is UpdateState.Installing

    /** The server answered: the [offer] (AppUpdate.offer), or the latest at [now]. */
    fun checked(offer: AppRelease?, now: Long): UpdateState = if (offer != null) UpdateState.Available(offer) else UpdateState.Latest(now)

    /** Asking the server failed: an offer shown before stays; else [message]. */
    fun checkFailed(before: UpdateState, message: String): UpdateState = before as? UpdateState.Available ?: UpdateState.Failed(message, null)

    /** The app came to the screen: the last look's time is shown while nothing else is. */
    fun cameToFront(state: UpdateState, lastCheck: Long): UpdateState = if (state is UpdateState.Latest) UpdateState.Latest(lastCheck) else state

    /** Update tapped with [canInstall] (Install unknown apps on for Talk): download, else Android's settings first. */
    fun update(release: AppRelease, canInstall: Boolean): UpdateState =
        if (canInstall) UpdateState.Downloading(release, 0) else UpdateState.NeedsPermission(release)

    /**
     * Updates with nobody's help (2026-11-22, hen): the background work's next step for [offer] with automatic updates
     * ([automatic]) on, when [canInstall], nothing [busy] and the app not [inUse] (on screen, or talk not quiet). A
     * [branch]'s build is never replaced by itself: what is being tried may not be in main yet (2026-12-23, hen).
     */
    fun unattended(branch: Boolean, automatic: Boolean, offer: AppRelease?, canInstall: Boolean, busy: Boolean, inUse: () -> Boolean): UnattendedStep = when {
        !automatic || offer == null -> UnattendedStep.NOTHING
        branch || !canInstall -> UnattendedStep.NOTIFY_ONCE
        busy -> UnattendedStep.LATER
        inUse() -> UnattendedStep.LATER
        else -> UnattendedStep.DOWNLOAD
    }

    /** An `app_update` push found [offer]: with automatic updates the background work takes it, else a notification once per version. */
    fun onPush(automatic: Boolean): UnattendedStep = if (automatic) UnattendedStep.DOWNLOAD else UnattendedStep.NOTIFY_ONCE

    /**
     * The installer's answer [status] for the session [state] is installing ([unattended]: started by the background
     * work): the next state (null: unchanged) and how a confirmation is asked. A session the user cancelled offers the
     * release again; any other failure says [message].
     */
    fun installed(state: UpdateState, status: InstallerStatus, unattended: Boolean, message: String): Pair<UpdateState?, ConfirmBy> {
        val release = (state as? UpdateState.Installing)?.release
        return when (status) {
            InstallerStatus.NEEDS_USER ->
                if (unattended && release != null) UpdateState.Available(release) to ConfirmBy.NOTIFICATION else null to ConfirmBy.SCREEN
            InstallerStatus.SUCCESS -> null to ConfirmBy.NONE
            InstallerStatus.ABORTED ->
                (if (release != null) UpdateState.Available(release) else UpdateState.Failed(message, null)) to ConfirmBy.NONE
            InstallerStatus.FAILED -> UpdateState.Failed(message, release) to ConfirmBy.NONE
        }
    }
}
