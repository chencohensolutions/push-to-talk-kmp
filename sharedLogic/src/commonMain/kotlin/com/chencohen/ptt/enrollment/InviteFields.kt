package com.chencohen.ptt.enrollment

/** Which field of the invite screen an enrollment error is said under ([InviteFields.of]). */
enum class InviteField {
    CODE,
    EMAIL,
    DISPLAY_NAME,
}

/** The invite screen's rules (refactor step 8: Android's and iOS's wizards each had them). */
object InviteFields {
    /**
     * Where [error] is said; null: no error. An error that isn't the invite's (unreachable, a key store failure...) is
     * said under the code (both apps since the second sweep; iOS said it below the fields).
     */
    fun of(error: EnrollmentError?): InviteField? {
        if (error == null) return null
        val invite = error as? EnrollmentError.Invite ?: return InviteField.CODE
        return when (invite.problem) {
            InviteProblem.INVALID_EMAIL, InviteProblem.EMAIL_MISMATCH, InviteProblem.EMAIL_TAKEN -> InviteField.EMAIL
            InviteProblem.MISSING_NAME -> InviteField.DISPLAY_NAME
            else -> InviteField.CODE
        }
    }

    /** The first two groups of a server id, "T6DNBAM-IJR6WLU-…": enough to recognize it. */
    fun shortServerId(id: String): String = id.split("-").take(2).joinToString("-") + "-…"
}
