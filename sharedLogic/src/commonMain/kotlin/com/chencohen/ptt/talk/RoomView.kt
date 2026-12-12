package com.chencohen.ptt.talk

import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * What a viewer shows of a talker's video, straight through the talk room (2026-12-12, hen: "i want to see on my video
 * the line that represents the crop, so i understand exactly what the others see"). A phone showing [talker]'s video
 * tells them the part it shows: a rectangle as shares of the upright picture as it arrives (not mirrored), and the
 * picture's shape as it arrives ([Seen.aspect], width for 1 high), so the talker can draw it on their own picture held
 * by a finger. Said when it changes and every [EVERY_MS] while shown; a talker forgets one not heard again within
 * [STALE_MS]. As [RoomHeard], sealed with the talker's room key and the sender's "user.device" in the aad. Plaintext
 * "left|top|right|bottom|aspect" in thousandths.
 */
object RoomView {
    private const val AAD = "talk view v1|"

    /** The data channel's topic for it. */
    const val TOPIC = "view"

    /** While shown, said again this often (a talker who joined later, a lost one). */
    const val EVERY_MS = 2_000L

    /** A talker forgets a viewer's part not heard again this long. */
    const val STALE_MS = 6_000L

    /** The part shown, shares of the upright picture (left < right, top < bottom), and the picture's shape. */
    data class Seen(val left: Float, val top: Float, val right: Float, val bottom: Float, val aspect: Float) {
        /** The whole picture is shown (Fit, or near enough). */
        val whole: Boolean get() = left <= 0.005f && top <= 0.005f && right >= 0.995f && bottom >= 0.995f

        /** Different enough from [other] to say again at once (half a percent of the picture). */
        fun differs(other: Seen?): Boolean = other == null ||
            listOf(left - other.left, top - other.top, right - other.right, bottom - other.bottom, (aspect - other.aspect) / 10f).any { kotlin.math.abs(it) > 0.005f }
    }

    /** [seen] sealed with [key] (the talker's), sent as [from] ("user.device"). */
    fun seal(key: ByteArray, from: String, seen: Seen, random: Random = Random.Default): ByteArray {
        val nonce = random.nextBytes(12)
        fun t(v: Float) = (v.coerceIn(0f, 1f) * 1000).roundToInt()
        val plain = "${t(seen.left)}|${t(seen.top)}|${t(seen.right)}|${t(seen.bottom)}|${(seen.aspect.coerceIn(0.1f, 10f) * 1000).roundToInt()}"
        return nonce + Aes256Gcm.seal(key, nonce, (AAD + from).encodeToByteArray(), plain.encodeToByteArray())
    }

    /** What [bytes] say, sent by [from] and sealed with [key]; null when they don't open or don't read as a part. */
    fun open(key: ByteArray, from: String, bytes: ByteArray): Seen? {
        if (bytes.size < 12 + 16) return null
        val plain = Aes256Gcm.open(key, bytes.copyOfRange(0, 12), (AAD + from).encodeToByteArray(), bytes.copyOfRange(12, bytes.size))
            ?.decodeToString()?.takeIf { it.length <= 40 } ?: return null
        val n = plain.split('|').map { it.toIntOrNull() ?: return null }
        if (n.size != 5) return null
        val (l, t, r, b) = n.take(4).map { it / 1000f }
        if (listOf(l, t, r, b).any { it < 0f || it > 1f } || l >= r || t >= b) return null
        val aspect = n[4] / 1000f
        if (aspect !in 0.1f..10f) return null
        return Seen(l, t, r, b, aspect)
    }
}
