package com.chencohen.ptt.calls

import com.chencohen.ptt.talk.Aes256Gcm
import com.chencohen.ptt.util.SyncLock
import com.chencohen.ptt.util.locked
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.random.Random

/**
 * Where the sender's face is in the picture it sends (2026-11-23, hen: "the sender sends the face position"): the
 * centre ([x], [y]) and height [h] as shares of the upright picture as sent (after Frame my face's crop when that is
 * on), and [t], the sender's clock in milliseconds when the frame was taken. Sent about four times a second over the
 * call's data channel, sealed with the call's key; receivers frame it for their own layout (Follow face) instead of
 * looking for it themselves.
 */
@Serializable
data class FaceHint(val x: Float, val y: Float, val h: Float, val t: Long) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private const val AAD = "talk face hint v1"

        /** The data channel's topic for hints. */
        const val TOPIC = "face"

        fun seal(callKey: ByteArray, hint: FaceHint, random: Random = Random.Default): ByteArray {
            val nonce = random.nextBytes(12)
            return nonce + Aes256Gcm.seal(callKey, nonce, AAD.encodeToByteArray(), json.encodeToString(serializer(), hint).encodeToByteArray())
        }

        fun open(callKey: ByteArray, bytes: ByteArray): FaceHint? {
            if (bytes.size < 12 + 16) return null
            val plain = Aes256Gcm.open(callKey, bytes.copyOfRange(0, 12), AAD.encodeToByteArray(), bytes.copyOfRange(12, bytes.size)) ?: return null
            return runCatching { json.decodeFromString(serializer(), plain.decodeToString()) }.getOrNull()
        }
    }
}

/**
 * The hints received in a call, per sender. A hint stands for [EXPIRES_MS] after it arrived; [at] gives the one that
 * arrived nearest a moment (a frame's), among those still standing, so a picture is framed by its own moment's hint.
 */
class FaceHints(private val keep: Int = 8) {
    private class Got(val hint: FaceHint, val arrivedAt: Long)

    private val bySender = HashMap<String, ArrayDeque<Got>>()
    private val lock = SyncLock()

    fun put(sender: String, hint: FaceHint, now: Long) {
        lock.locked {
            val list = bySender.getOrPut(sender) { ArrayDeque() }
            // A hint older than the newest from the same sender came out of order: dropped.
            if (list.lastOrNull()?.let { it.hint.t > hint.t } == true) return
            list.addLast(Got(hint, now))
            while (list.size > keep) list.removeFirst()
        }
    }

    /** The newest hint from [sender] still standing at [now]; null when there is none. */
    fun latest(sender: String, now: Long): FaceHint? = at(sender, now, now)

    /** The standing hint from [sender] that arrived nearest [moment]. */
    fun at(sender: String, moment: Long, now: Long): FaceHint? = lock.locked {
        bySender[sender]?.filter { now - it.arrivedAt <= EXPIRES_MS && it.arrivedAt <= now }
            ?.minByOrNull { kotlin.math.abs(it.arrivedAt - moment) }?.hint
    }

    fun forget(sender: String) {
        lock.locked { bySender.remove(sender) }
    }

    fun clear() {
        lock.locked { bySender.clear() }
    }

    companion object {
        const val EXPIRES_MS = 1_500L

        /** Following a face sent with the picture eases this fast (ms); one looked for here, slower. */
        const val EASE_SENT_MS = 80f
        const val EASE_FOUND_MS = 250f

        /** Whether a face last seen at [seenAt] is lost at [now]: back to the plain picture (refactor step 8, second sweep: 1500 written in the screens). */
        fun lost(seenAt: Long, now: Long): Boolean = now - seenAt > EXPIRES_MS

        /** How far a following frame moves towards its target in [dt] ms (exponential, [sent]: the sender's hints). */
        fun ease(dt: Float, sent: Boolean): Float = if (dt <= 0f) 1f else 1f - kotlin.math.exp(-dt / (if (sent) EASE_SENT_MS else EASE_FOUND_MS))

        /**
         * Whether a call tile's framing moved enough to go to [to] from [from] (zoom, x, y): over 0.08 in zoom or 5% of
         * the box ([boxWidth]×[boxHeight]) either way, so a face's small jitter doesn't move the picture.
         */
        fun moved(from: CallGrid.Placement, to: CallGrid.Placement, boxWidth: Float, boxHeight: Float): Boolean =
            kotlin.math.abs(to.scale - from.scale) > 0.08f || kotlin.math.abs(to.x - from.x) > boxWidth * 0.05f ||
                kotlin.math.abs(to.y - from.y) > boxHeight * 0.05f
    }
}
