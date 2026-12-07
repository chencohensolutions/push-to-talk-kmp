package com.chencohen.ptt.messaging

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * The server's clock, as this phone knows it (2026-12-07, hen: "the time for all phones is relative to server time so
 * it will feel consistent to everyone"). Each accepted Send says the server's time it got (SendResult.serverTimestamp);
 * against this phone's clock around the Send, that gives how far this phone's clock is off. It is kept, so a message
 * written offline still gets the server's time of its writing: when it was sent, the same on every phone, whatever the
 * writer's clock says. A Send whose answer took long says too little to go by.
 */
internal class ServerClock(private val store: MessagingStore, private val now: () -> Long) {
    private var offset: Long? = null

    /** The server's clock minus this phone's (0 until a Send was accepted). */
    fun offset(): Long = offset ?: store.meta.serverOffset.also { offset = it }

    /** Now on the server's clock. */
    fun serverNow(): Long = now() + offset()

    /** A Send asked at [askedAt] and answered at [answeredAt] (this phone's clock) was given [serverTime]. */
    fun heard(serverTime: Long, askedAt: Long, answeredAt: Long) {
        if (serverTime <= 0 || answeredAt < askedAt || answeredAt - askedAt > MAX_ROUND_TRIP_MS) return
        val heard = serverTime - (askedAt + answeredAt) / 2
        offset = heard
        val kept = store.meta
        if (kotlin.math.abs(kept.serverOffset - heard) > KEEP_STEP_MS) store.meta = kept.copy(serverOffset = heard)
    }

    companion object {
        const val MAX_ROUND_TRIP_MS = 3_000L
        /** The kept offset is written again only when it moved more than this. */
        const val KEEP_STEP_MS = 500L
    }
}

/**
 * Put in a coroutine's context around one message's sending: the server's time its Send got, once accepted, so the
 * message is filed where every other phone files it ([SendResult.serverTimestamp]); 0 until then.
 */
internal class AcceptedAt : AbstractCoroutineContextElement(Key) {
    var at: Long = 0

    companion object Key : CoroutineContext.Key<AcceptedAt>
}
