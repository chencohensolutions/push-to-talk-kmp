package com.chencohen.ptt.talk

import kotlin.random.Random

/**
 * "Not hearing you", straight through the room (2026-12-01, hen: "i want to be able to know if she is not hearing me,
 * and make this through the room if she is in the room. but i can assume that if i see her in room, she can hear me"):
 * seeing someone in the room already says they hear me, so the talker's pill goes solid by presence alone. What the
 * room carries is the exception. When a listener's phone saves my push instead of playing it (a [HeardStatus] such as
 * Do Not Disturb, silent, in a call, dismissed, asleep), or plays it after saving the one before (an urgent one let
 * through), it sends the talker this tiny data message through the talk room, sealed with the TALKER's room key (the
 * key the voice was encrypted with, which the listener holds). The chat message (TalkHeardContent) stays as the record
 * and as the fallback, and always applies. Plaintext "burst|status"; the sender's "user.device" is in the sealed
 * data's aad, so a copy can't be passed off as another device's.
 */
object RoomHeard {
    private const val AAD = "talk heard v1|"

    /** The data channel's topic for it. */
    const val TOPIC = "heard"

    /** What it says. */
    data class Heard(val burstId: String, val status: Int)

    /** [burstId]'s [status] ([HeardStatus]) sealed with [key], sent as [from] ("user.device"). */
    fun seal(key: ByteArray, from: String, burstId: String, status: Int, random: Random = Random.Default): ByteArray {
        val nonce = random.nextBytes(12)
        return nonce + Aes256Gcm.seal(key, nonce, (AAD + from).encodeToByteArray(), "$burstId|$status".encodeToByteArray())
    }

    /** What [bytes] say, sent by [from] and sealed with [key]; null when they don't open, or aren't a HeardStatus. */
    fun open(key: ByteArray, from: String, bytes: ByteArray): Heard? {
        if (bytes.size < 12 + 16) return null
        val plain = Aes256Gcm.open(key, bytes.copyOfRange(0, 12), (AAD + from).encodeToByteArray(), bytes.copyOfRange(12, bytes.size))
            ?.decodeToString()?.takeIf { it.length <= 64 + 1 + 3 } ?: return null
        val burst = plain.substringBefore('|').takeIf { it.isNotEmpty() } ?: return null
        val status = plain.substringAfter('|', "").toIntOrNull()?.takeIf { it in HeardStatus.HEARING..HeardStatus.LAST } ?: return null
        return Heard(burst, status)
    }
}
