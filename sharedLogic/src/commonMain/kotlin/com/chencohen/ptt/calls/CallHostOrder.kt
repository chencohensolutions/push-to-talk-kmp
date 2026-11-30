package com.chencohen.ptt.calls

/** One of [CallHost]'s callbacks, as a value: the platform takes them one at a time, in order ([CallHostOrder]). */
sealed class CallHostEvent {
    data class Ring(val call: CallUi) : CallHostEvent()
    data class Ongoing(val call: CallUi) : CallHostEvent()
    data class Ended(val call: CallUi) : CallHostEvent()
    data class Missed(val chat: String, val caller: String, val video: Boolean) : CallHostEvent()

    /** The call it is about; null for [Missed]. */
    val callId: String? get() = when (this) {
        is Ring -> call.id
        is Ongoing -> call.id
        is Ended -> call.id
        is Missed -> null
    }
}

/**
 * The host's callbacks in order (refactor step 6, P9): Calls says ring, ongoing and ended as they happen, and the
 * platform used to act on ring and ongoing later (after looking up the chat's name) but on ended at once, so a call
 * that ended quickly could ring or show as ongoing after it was over. The platform now takes the events one at a time
 * in the order they came, and this drops what comes for a call already ended: a ring or ongoing after its end, an
 * end said twice. Pure, on whichever single thread the platform takes the events on.
 */
class CallHostOrder {
    private val ended = ArrayDeque<String>()

    /** Whether [event] is to be acted on now (in the order the events came). */
    fun admit(event: CallHostEvent): Boolean {
        val id = event.callId ?: return true
        if (id in ended) return false
        if (event is CallHostEvent.Ended) {
            ended.addLast(id)
            while (ended.size > KEPT) ended.removeFirst()
        }
        return true
    }

    private companion object {
        /** Ended calls remembered: a late callback is for one of the last few. */
        const val KEPT = 16
    }
}
