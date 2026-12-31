package com.chencohen.ptt.location.meet

import com.chencohen.ptt.location.TrailPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Valhalla with the road data open: its questions and answers are [ValhallaJson]'s. Asked one thing at a time. */
interface RoadEngine {
    fun route(request: String): String

    /** `sources_to_targets`. */
    fun times(request: String): String
    fun close()
}

/**
 * Plans over the roads on this phone (2026-12-31, hen). While [kept] has no data it knows no roads, and the ways are
 * straight ([StraightPlanner]); a way it can't find is left to that too. [open]s the engine when it is first asked and closes it when a
 * meeting has been over for a while, or the data is another. Everything runs on [scope], one thing at a time.
 */
internal class RoadPlanner(private val kept: Roads, private val scope: CoroutineScope, private val open: (path: String) -> RoadEngine) : RoutePlanner {
    private var engine: RoadEngine? = null
    private var opened: RoadData? = null
    private var closing: Job? = null

    /** The data that couldn't be opened: it isn't tried again and again. */
    private val useless = MutableStateFlow<RoadData?>(null)

    private val data: RoadData? get() = kept.state.value.have?.takeIf { it != useless.value }

    override val roads: Boolean get() = data != null

    override fun needed() = kept.need()

    override suspend fun route(from: TrailPoint, to: TrailPoint, by: MoveBy): Route? = ask { ValhallaJson.route(it.route(ValhallaJson.route(from, to, by))) }

    override suspend fun times(from: List<TrailPoint>, to: List<TrailPoint>, by: MoveBy): List<List<Double?>>? = ask { ValhallaJson.times(it.times(ValhallaJson.times(from, to, by))) }

    /** (Asked apart from who waits: Valhalla can't be stopped in the middle, and who asked may give up on it.) */
    private suspend fun <T : Any> ask(what: (RoadEngine) -> T?): T? = scope.async {
        closing?.cancel()
        try {
            ready()?.let(what)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // No street near, or no way.
            null
        } finally {
            closing = scope.launch {
                delay(IDLE_MS)
                close()
            }
        }
    }.await()

    private fun ready(): RoadEngine? {
        val now = data
        if (opened != now) close()
        if (now == null) return null
        engine?.let { return it }
        return try {
            open(kept.path(now)).also {
                engine = it
                opened = now
            }
        } catch (_: Throwable) {
            // (An Error too: the library may be missing for this phone's processor.)
            useless.value = now
            null
        }
    }

    private fun close() {
        engine?.close()
        engine = null
        opened = null
    }

    private companion object {
        const val IDLE_MS = 5 * 60_000L
    }
}
