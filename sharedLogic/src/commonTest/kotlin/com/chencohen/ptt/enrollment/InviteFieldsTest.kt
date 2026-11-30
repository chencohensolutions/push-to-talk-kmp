package com.chencohen.ptt.enrollment

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Refactor step 8: the invite screen's field for an error, and the short server id, once for Android and iOS. */
class InviteFieldsTest {
    @Test
    fun anErrorIsSaidUnderItsField() {
        assertNull(InviteFields.of(null))
        assertEquals(InviteField.EMAIL, InviteFields.of(EnrollmentError.Invite(InviteProblem.EMAIL_TAKEN)))
        assertEquals(InviteField.EMAIL, InviteFields.of(EnrollmentError.Invite(InviteProblem.INVALID_EMAIL)))
        assertEquals(InviteField.DISPLAY_NAME, InviteFields.of(EnrollmentError.Invite(InviteProblem.MISSING_NAME)))
        assertEquals(InviteField.CODE, InviteFields.of(EnrollmentError.Invite(InviteProblem.WRONG_PASSCODE)))
        assertEquals(InviteField.CODE, InviteFields.of(EnrollmentError.RateLimited), "not the invite's: under the code")
    }

    @Test
    fun shortServerIdIsItsFirstTwoGroups() {
        assertEquals("T6DNBAM-IJR6WLU-…", InviteFields.shortServerId("T6DNBAM-IJR6WLU-ABCDEFG-HIJKLMN"))
    }
}
