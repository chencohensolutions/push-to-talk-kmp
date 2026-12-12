package com.chencohen.ptt.talk

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The parts of my video the others show now (RoomView), by their "user.device": what my picture held by a finger draws
 * as lines in full screen. Heard through the talk room; one not heard again within [RoomView.STALE_MS] doesn't count.
 */
object RoomViews {
    /** [viewer] ("user.device") shows [seen] of my video in [chat]'s room, last said at [at]. */
    data class Told(val chat: String, val viewer: String, val seen: RoomView.Seen, val at: Long)

    private val _ofMe = MutableStateFlow<Map<String, Told>>(emptyMap())
    val ofMe: StateFlow<Map<String, Told>> = _ofMe.asStateFlow()

    fun heard(chat: String, viewer: String, seen: RoomView.Seen, at: Long) {
        _ofMe.update { it + (viewer to Told(chat, viewer, seen, at)) }
    }

    /** [viewer] left the room: what they showed is gone. */
    fun forget(viewer: String) {
        if (viewer in _ofMe.value) _ofMe.update { it - viewer }
    }

    /** Who shows what of my video in [chat] at [now], the stale ones left out. */
    fun inChat(chat: String, now: Long, all: Map<String, Told> = _ofMe.value): List<Told> =
        all.values.filter { it.chat == chat && now - it.at < RoomView.STALE_MS }.sortedBy { it.viewer }
}
