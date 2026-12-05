package com.chencohen.ptt.talk

import kotlin.random.Random

/**
 * A contact's battery, straight through the talk room (2026-12-05, hen: "move the battery status updates to room",
 * "if she is in the room and all requirements applied she sent me her battery once in 5 minutes"). While both phones
 * are in a one-to-one chat's room, a phone that shares its battery with the other user, who said they show it in
 * their chat header (BatteryWantContent), sends its level this way every 5 minutes: no ask, no message, no push. As
 * [RoomHeard], it is sealed with the receiver's room key and the sender's "user.device" is in the aad. Plaintext
 * "percent|charging" (charging 1 or 0).
 */
object RoomBattery {
    private const val AAD = "talk battery v1|"

    /** The data channel's topic for it. */
    const val TOPIC = "battery"

    /** What it says. */
    data class Level(val percent: Int, val charging: Boolean)

    /** [percent] (0..100) and [charging] sealed with [key], sent as [from] ("user.device"). */
    fun seal(key: ByteArray, from: String, percent: Int, charging: Boolean, random: Random = Random.Default): ByteArray {
        val nonce = random.nextBytes(12)
        val plain = "${percent.coerceIn(0, 100)}|${if (charging) 1 else 0}"
        return nonce + Aes256Gcm.seal(key, nonce, (AAD + from).encodeToByteArray(), plain.encodeToByteArray())
    }

    /** What [bytes] say, sent by [from] and sealed with [key]; null when they don't open, or don't read as a level. */
    fun open(key: ByteArray, from: String, bytes: ByteArray): Level? {
        if (bytes.size < 12 + 16) return null
        val plain = Aes256Gcm.open(key, bytes.copyOfRange(0, 12), (AAD + from).encodeToByteArray(), bytes.copyOfRange(12, bytes.size))
            ?.decodeToString()?.takeIf { it.length <= 5 } ?: return null
        val percent = plain.substringBefore('|').toIntOrNull()?.takeIf { it in 0..100 } ?: return null
        val charging = when (plain.substringAfter('|', "")) {
            "1" -> true
            "0" -> false
            else -> return null
        }
        return Level(percent, charging)
    }
}
