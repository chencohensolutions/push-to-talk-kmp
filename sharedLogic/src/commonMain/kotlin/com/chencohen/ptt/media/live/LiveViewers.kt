package com.chencohen.ptt.media.live

import com.chencohen.ptt.messaging.WatchingContent
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Someone watching a live film now: [behindMs] behind the stage, or [paused], when that only grows. [missing]: how much of
 * the film so far their phone hasn't downloaded, in bytes (hen, 2026-12-22: "how much mb each user missed downloading"):
 * what was filmed before they came, what they jumped over, and what they are behind. Null: their app doesn't say.
 */
data class LiveViewer(val user: String, val name: String, val behindMs: Long, val paused: Boolean, val missing: Long? = null)

/**
 * Who watches a film this phone films, as their phones say ([WatchingContent]), and how far behind the stage each is (hen,
 * 2026-12-22: "i want to be able to see each user that viewing with the delay he watch"). They say where in the film
 * they are, never a time of their own clock, so two phones whose clocks differ still agree.
 */
internal class LiveViewers(private val startedAt: Long, private val now: () -> Long, private val nameOf: (user: String) -> String) {
    private class Seen(val atMs: Long, val moving: Boolean, val paused: Boolean, val heardAt: Long, val missing: Long?)

    // In the order they came: the lines don't jump.
    private val seen = MutableStateFlow<Map<String, Seen>>(emptyMap())

    /** [there]: how much of the film the server has now, in bytes; what is missing is of that moment, as both go on. */
    fun heard(user: String, told: WatchingContent, there: Long = 0) = seen.update {
        if (told.gone) it - user else it + (user to Seen(told.atMs.coerceAtLeast(0), told.moving, told.paused, now(), told.got?.let { got -> (there - got).coerceAtLeast(0) }))
    }

    fun all(): List<LiveViewer> {
        val at = now()
        return seen.value.filterValues { at - it.heardAt < GONE_MS }.map { (user, it) ->
            val place = it.atMs + if (it.moving) at - it.heardAt else 0
            LiveViewer(user, nameOf(user), (at - startedAt - place).coerceAtLeast(0), it.paused, it.missing)
        }
    }

    private companion object {
        /** Their phone says it again every [LiveReport.EVERY_MS]; silent for two of them and a little, it is gone. */
        const val GONE_MS = 25_000L
    }
}

/**
 * What a phone that watches a film says of it: at once when it starts, pauses or jumps, and now and then while it plays on,
 * as who films can work out the rest.
 */
internal class LiveReport(private val messageId: String, private val now: () -> Long, private val got: () -> Long = { 0 }, private val itemId: String = "", private val send: (WatchingContent) -> Unit) {
    private var last: WatchingContent? = null
    private var lastAt = 0L

    /** It shows [atMs] of the film now; [moving]: it plays, and isn't waiting for more. */
    fun at(atMs: Long, moving: Boolean, paused: Boolean) {
        val at = now()
        val was = last
        if (was != null) {
            val passed = at - lastAt
            if (passed < LEAST_MS) return
            val expected = was.atMs + if (was.moving) passed else 0
            if (moving == was.moving && paused == was.paused && abs(atMs - expected) < DRIFT_MS && passed < EVERY_MS) return
        }
        val told = WatchingContent(messageId, atMs, moving, paused, got = got(), item = itemId)
        last = told
        lastAt = at
        send(told)
    }

    /** It is no longer watched here. */
    fun gone() {
        if (last == null) return
        last = null
        send(WatchingContent(messageId, gone = true, item = itemId))
    }

    companion object {
        const val EVERY_MS = 10_000L
        private const val LEAST_MS = 1_000L
        private const val DRIFT_MS = 700L
    }
}
