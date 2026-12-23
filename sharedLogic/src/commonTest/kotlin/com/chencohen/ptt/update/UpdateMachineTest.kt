package com.chencohen.ptt.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Refactor step 8, second sweep: the update state machine, as Android's AppUpdates had it. */
class UpdateMachineTest {
    private val release = AppRelease("1.3.0", "https://x/talk.apk", 10, "a".repeat(64), "")

    @Test
    fun checkingAndItsAnswers() {
        assertTrue(UpdateMachine.busy(UpdateState.Checking))
        assertTrue(UpdateMachine.busy(UpdateState.Downloading(release, 5)))
        assertTrue(UpdateMachine.busy(UpdateState.Installing(release)))
        assertEquals(false, UpdateMachine.busy(UpdateState.Available(release)))
        assertEquals(UpdateState.Available(release), UpdateMachine.checked(release, 7))
        assertEquals(UpdateState.Latest(7), UpdateMachine.checked(null, 7))
        assertEquals(UpdateState.Available(release), UpdateMachine.checkFailed(UpdateState.Available(release), "no"), "an offer stays")
        assertEquals(UpdateState.Failed("no", null), UpdateMachine.checkFailed(UpdateState.Latest(0), "no"))
        assertEquals(UpdateState.Latest(9), UpdateMachine.cameToFront(UpdateState.Latest(0), 9))
        assertEquals(UpdateState.Checking, UpdateMachine.cameToFront(UpdateState.Checking, 9))
        assertEquals(UpdateState.NeedsPermission(release), UpdateMachine.update(release, canInstall = false))
        assertEquals(UpdateState.Downloading(release, 0), UpdateMachine.update(release, canInstall = true))
    }

    @Test
    fun theBackgroundUpdate() {
        fun step(offer: AppRelease? = release, automatic: Boolean = true, can: Boolean = true, busy: Boolean = false, inUse: Boolean = false) =
            UpdateMachine.unattended(false, automatic, offer, can, busy) { inUse }
        assertEquals(UnattendedStep.DOWNLOAD, step())
        assertEquals(UnattendedStep.NOTHING, step(offer = null))
        assertEquals(UnattendedStep.NOTHING, step(automatic = false))
        // A branch's build is told of main's next one and waits for the tap.
        assertEquals(UnattendedStep.NOTIFY_ONCE, UpdateMachine.unattended(true, true, release, true, false) { false })
        assertEquals(UnattendedStep.NOTHING, UpdateMachine.unattended(true, true, null, true, false) { false })
        assertEquals(UnattendedStep.NOTHING, UpdateMachine.unattended(true, false, release, true, false) { false })
        assertEquals(UnattendedStep.NOTIFY_ONCE, step(can = false, busy = true))
        assertEquals(UnattendedStep.LATER, step(busy = true))
        assertEquals(UnattendedStep.LATER, step(inUse = true))
        assertEquals(UnattendedStep.DOWNLOAD, UpdateMachine.onPush(automatic = true))
        assertEquals(UnattendedStep.NOTIFY_ONCE, UpdateMachine.onPush(automatic = false))
    }

    @Test
    fun theInstallersAnswer() {
        val installing = UpdateState.Installing(release)
        assertEquals(UpdateState.Available(release) to ConfirmBy.NOTIFICATION, UpdateMachine.installed(installing, InstallerStatus.NEEDS_USER, unattended = true, message = "m"))
        assertEquals(null to ConfirmBy.SCREEN, UpdateMachine.installed(installing, InstallerStatus.NEEDS_USER, unattended = false, message = "m"))
        assertEquals(null to ConfirmBy.NONE, UpdateMachine.installed(installing, InstallerStatus.SUCCESS, unattended = false, message = "m"))
        assertEquals(UpdateState.Available(release) to ConfirmBy.NONE, UpdateMachine.installed(installing, InstallerStatus.ABORTED, unattended = false, message = "m"), "cancelled: offered again")
        assertEquals(UpdateState.Failed("m", null) to ConfirmBy.NONE, UpdateMachine.installed(UpdateState.Latest(0), InstallerStatus.ABORTED, unattended = false, message = "m"))
        assertEquals(UpdateState.Failed("m", release), UpdateMachine.installed(installing, InstallerStatus.FAILED, unattended = true, message = "m").first)
        assertNull(UpdateMachine.installed(installing, InstallerStatus.SUCCESS, unattended = true, message = "m").first)
    }
}
