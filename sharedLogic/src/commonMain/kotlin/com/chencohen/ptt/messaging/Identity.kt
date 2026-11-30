package com.chencohen.ptt.messaging

/**
 * A device's identity, "user.device" (a LiveKit participant's, a group's device keys, a talker's), read in one place
 * (refactor step 8, second sweep: `substringBeforeLast('.')` written nine times in the call screens alone). A user
 * name may hold dots; the device is after the last one.
 */
object Identity {
    /** "dana.2" → "dana"; an identity without a device is the user itself. */
    fun user(identity: String): String = identity.substringBeforeLast('.')

    /** "dana.2" → 2; null without a device number. */
    fun device(identity: String): Int? = identity.substringAfterLast('.', "").toIntOrNull()

    /** "dana", 2 → "dana.2". */
    fun of(user: String, device: Int): String = "$user.$device"
}
