package com.chencohen.ptt.talk

import kotlin.random.Random

/**
 * "Still pushing" (2026-11-25, hen: "the receiver must show live for exactly as long as the sender transmits audio or
 * video"): while this phone transmits a burst (held, hands-free video, the floating window), about once a second a
 * tiny beat with the burst's id goes over the talk room's data channel, sealed with this device's own room key like
 * its audio. A listener shows the talker live while beats come and ends it at once on any end signal, or [LOST_MS]
 * after the last beat (or the last sign of the burst at all). Silence while held stays live: the beat isn't audio.
 */
object TalkBeat {
    private const val AAD = "talk beat v1"

    /**
     * The same beat, saying the talker is hands-free (2026-11-29, hen: "show some indication that the other peer uses
     * hands free"; both hands-free, their pills join into one). Sent beside the plain beat, never in its place, so an
     * older app, which opens only the plain one, still sees the talker alive.
     */
    private const val HANDS_FREE_AAD = "talk beat v1 hands-free"

    /**
     * The hands-free beat with how long ago the sender's run went hands-free (2026-11-30, refactor step 3, hen: "the
     * call time counts from the first hands-free start and is the same in the chat, the floating window and full
     * screen"): "burst|age in ms", an age and not a time, so the two phones' clocks needn't agree. A run paused for a
     * push in another chat and resumed keeps its start on the other phones (they used to start a new one after their
     * gap). Sent beside the other two, never in their place: an older app opens only those and goes on as before.
     */
    private const val SINCE_AAD = "talk beat v1 hands-free since"

    /**
     * "I stopped" (2026-12-01, hen: "i want the real stop will be seen instantly"): sent once when my push really ends,
     * never when it is renewed, so a listener ends my live state at once and holds it only for a floor that ends without
     * it (a renewal, or an older app). An older app opens none of it and goes on as before.
     */
    private const val STOPPED_AAD = "talk beat v1 stopped"

    /** The data channel's topic for beats. */
    const val TOPIC = "beat"

    /** How often the sender beats. */
    const val EVERY_MS = 1_000L

    /**
     * What a sender's beat says of its run: hands-free or held, voice or video. A change of it is beaten at once, not
     * at the next [EVERY_MS] (2026-12-09: a lock to hands-free reached the other phone with the next beat only, and
     * the call pill came late for it).
     */
    data class Says(val handsFree: Boolean, val video: Boolean)

    /** The sender's next beat is due: none said yet, what it says changed ([now] said), or [EVERY_MS] passed. */
    fun due(said: Says?, saidAt: Long, now: Says, at: Long): Boolean = said == null || said != now || at - saidAt >= EVERY_MS

    /** No sign of a talker this long (and it had shown signs): their live state ends. */
    const val LOST_MS = 3_000L

    fun seal(key: ByteArray, burstId: String, random: Random = Random.Default, handsFree: Boolean = false): ByteArray {
        val nonce = random.nextBytes(12)
        return nonce + Aes256Gcm.seal(key, nonce, (if (handsFree) HANDS_FREE_AAD else AAD).encodeToByteArray(), burstId.encodeToByteArray())
    }

    /** The beat saying [burstId]'s run went hands-free [ageMs] ago on the sender's clock ([SINCE_AAD]). */
    fun sealSince(key: ByteArray, burstId: String, ageMs: Long, random: Random = Random.Default): ByteArray {
        val nonce = random.nextBytes(12)
        return nonce + Aes256Gcm.seal(key, nonce, SINCE_AAD.encodeToByteArray(), "$burstId|${ageMs.coerceAtLeast(0L)}".encodeToByteArray())
    }

    /** The message saying [burstId] really stopped ([STOPPED_AAD]). */
    fun sealStopped(key: ByteArray, burstId: String, random: Random = Random.Default): ByteArray {
        val nonce = random.nextBytes(12)
        return nonce + Aes256Gcm.seal(key, nonce, STOPPED_AAD.encodeToByteArray(), burstId.encodeToByteArray())
    }

    /**
     * What a beat says: its burst, whether hands-free, (the newer kind) how long ago its run went hands-free, and
     * whether the push really stopped.
     */
    data class Beat(val burstId: String, val handsFree: Boolean, val handsFreeAgeMs: Long? = null, val stopped: Boolean = false)

    /** Any kind of beat in [bytes], or null when it doesn't open with [key]. */
    fun read(key: ByteArray, bytes: ByteArray): Beat? {
        openAny(key, bytes)?.let { (burst, handsFree) -> return Beat(burst, handsFree) }
        opened(key, bytes, STOPPED_AAD)?.let { return Beat(it, false, stopped = true) }
        val plain = opened(key, bytes, SINCE_AAD, 96) ?: return null
        val burst = plain.substringBefore('|').takeIf { it.isNotEmpty() && it.length <= 64 } ?: return null
        val age = plain.substringAfter('|', "").toLongOrNull()?.takeIf { it >= 0 } ?: return null
        return Beat(burst, true, age)
    }

    /** The burst id in [bytes] (a plain beat), or null when it doesn't open with [key]. */
    fun open(key: ByteArray, bytes: ByteArray): String? = opened(key, bytes, AAD)

    /** The burst id in [bytes] and whether it is a hands-free beat, or null when it doesn't open with [key]. */
    fun openAny(key: ByteArray, bytes: ByteArray): Pair<String, Boolean>? =
        opened(key, bytes, AAD)?.let { it to false } ?: opened(key, bytes, HANDS_FREE_AAD)?.let { it to true }

    private fun opened(key: ByteArray, bytes: ByteArray, aad: String, longest: Int = 64): String? {
        if (bytes.size < 12 + 16) return null
        val plain = Aes256Gcm.open(key, bytes.copyOfRange(0, 12), aad.encodeToByteArray(), bytes.copyOfRange(12, bytes.size)) ?: return null
        return plain.decodeToString().takeIf { it.isNotEmpty() && it.length <= longest }
    }
}

/**
 * Each talker's last sign of life on this phone (a beat, a live segment, its floor's start), and the watchdog's rule
 * (2026-11-25, hen: the receiver kept showing the sender live after they let go). A burst is watched only once it has
 * shown a sign after its start (an older app that sends no beats, heard only through the room, keeps the old way: its
 * floor's end, or the server's limit).
 */
internal class LiveSigns(private val now: () -> Long) {
    private class Sign(var at: Long, var armed: Boolean)

    private val signs = mutableMapOf<String, Sign>()

    /** [burstId]'s floor started: its time starts, not yet watched. */
    fun started(burstId: String) {
        signs.getOrPut(burstId) { Sign(now(), false) }.at = now()
    }

    /** A beat of [burstId] (or a segment of one taken off): it is alive now, and watched from here. */
    fun alive(burstId: String) {
        val s = signs.getOrPut(burstId) { Sign(now(), true) }
        s.at = now()
        s.armed = true
    }

    /** It ended: no longer watched. */
    fun forget(burstId: String) {
        signs.remove(burstId)
    }

    /** The watched bursts with no sign for [TalkBeat.LOST_MS]. */
    fun lost(): List<String> {
        val t = now()
        return signs.filter { (_, s) -> s.armed && t - s.at >= TalkBeat.LOST_MS }.keys.toList()
    }

    fun watching(): Boolean = signs.values.any { it.armed }

    /** The bursts with a sign of life within [ms]. */
    fun freshWithin(ms: Long): Set<String> {
        val t = now()
        return signs.filter { (_, s) -> s.armed && t - s.at < ms }.keys
    }
}
