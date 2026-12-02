package com.chencohen.ptt.messaging

import com.chencohen.ptt.connection.ObservationHandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext

/**
 * The open chat's rows, kept worked out as the chat changes (2026-11-29, hen: "I think it's architecture"): one per open
 * chat. It is told what the chat is now ([show]: the chat's slice of the state, with what only its screen knows) and
 * how much of its history is wanted ([showOlder]), works the rows out away from the main thread ([work]: the
 * background's), only the latest when several changes came meanwhile, and hands them out whole in [state]. The screen
 * only draws them. Rows only join: older ones above as they are asked for, new ones at the end; the ones there were
 * keep their keys and their order, so the list, which holds its place by the key of the first row in view, never moves
 * what is on screen. The first rows are worked out at once, where it is made, so a chat never opens empty.
 */
class ChatRowsController(
    private val words: ChatWords,
    first: ChatRowsInput,
    private val scope: CoroutineScope,
    work: CoroutineContext,
    /** The clock now (ms since 1970): a live draft's time moves on by it as the minute turns. */
    private val clock: () -> Long,
) {
    private val input = MutableStateFlow(first)
    private val window = MutableStateFlow(WINDOW)
    /** The clock as the minute last turned while a draft showed (0: not yet). */
    private val minute = MutableStateFlow(0L)
    private val _state = MutableStateFlow(ChatRows.build(first.showing(WINDOW), words, null))
    private var built = first
    private var builtMinute = 0L

    /** The chat's rows as last worked out. */
    val state: StateFlow<ChatRows> = _state.asStateFlow()
    val currentState: ChatRows get() = _state.value

    private val job: Job = scope.launch(work) {
        combine(input, window, minute) { now, shown, turned -> Triple(now, shown, turned) }.conflate().collect { (now, shown, turned) ->
            val was = _state.value
            if (now === built && shown == was.window && turned == builtMinute) return@collect
            // New messages came: the oldest one shown stays shown, so no row leaves at the far end as the chat grows.
            val came = if (was.more) (now.messages.size - built.messages.size).coerceAtLeast(0) else 0
            built = now
            builtMinute = turned
            _state.value = ChatRows.build(now.showing(shown + came).at(maxOf(now.now, turned)), words, was)
            if (came > 0) window.value = shown + came
        }
    }

    // While a live draft shows, its time moves on as the clock's minute turns (2026-11-30, hen's option A: the draft
    // shows the time now, where its message's will be), with no change of the chat itself. A caption box still open
    // (theirs, pictures sent first) is such a draft too, and the rows are worked out again as it closes by itself.
    private val ticking: Job = scope.launch(work) {
        _state.map { (it.drafts.isNotEmpty() || it.threadDrafts.isNotEmpty() || it.captionClosesAt != null) to it.captionClosesAt }.distinctUntilChanged().collectLatest { (showing, closes) ->
            while (showing) {
                val at = clock()
                val next = minOf(ChatRows.nextMinute(at), closes?.coerceAtLeast(at + 1) ?: Long.MAX_VALUE)
                delay(next - at)
                minute.value = clock()
            }
        }
    }

    /** The chat as it is now ([ChatRowsInput.window] isn't read: [showOlder] says how much is shown). */
    fun show(now: ChatRowsInput) {
        input.value = now
    }

    /**
     * Older messages join the rows, [STEP] more: asked as the scroll comes near the oldest shown, well before it gets
     * there. Asked again before those are in, it changes nothing; with no older ones, nothing.
     */
    fun showOlder() {
        val shown = _state.value
        if (!shown.more) return
        window.value = shown.window + STEP
    }

    /**
     * The history back to the row with [key] joins the rows, with [STEP] more above it, so a jump can land there (a part's
     * head going up to a message older than the ones shown). Whether it is, or will be, among the rows: false when no
     * message of the chat has it.
     */
    fun showThrough(key: String): Boolean {
        val shown = _state.value
        if (key in shown.index) return true
        val needed = shown.windowFor(key) ?: return false
        if (needed > window.value) window.value = needed + STEP
        return true
    }

    /** Callback-style observation for Swift; Android collects [state] directly. */
    fun observe(onChange: (ChatRows) -> Unit): ObservationHandle {
        val watching = scope.launch { state.collect(onChange) }
        return ObservationHandle { watching.cancel() }
    }

    /** The chat closed: nothing is worked out any more. */
    fun close() {
        job.cancel()
        ticking.cancel()
    }

    companion object {
        /** How many of the newest messages a chat opens with, and how many more each [showOlder] adds. */
        const val WINDOW = 200
        const val STEP = 200

        /** How many rows before the oldest shown the screen asks for older ones. */
        const val AHEAD = 80
    }
}
