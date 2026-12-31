package com.chencohen.ptt.ui.live

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.talk.live.CallCard
import com.chencohen.ptt.talk.live.LiveRect

/**
 * How one thing of the hands-free call looks at one moment (CallCard; the UI lab's and the app's): its frame (dp, from
 * the screen's top left), corners, how seen it is, how much a video ([video]), a tile in a card ([mark]) and a push-only
 * pill with its ring ([ring]).
 */
data class CallLook(
    val x: Float, val y: Float, val w: Float, val h: Float,
    val corner: Float = 0f, val alpha: Float = 1f, val video: Float = 0f, val mark: Float = 0f, val ring: Float = 0f,
) {
    fun rect() = LiveRect(x, y, w, h, video, mark)

    companion object {
        fun of(r: LiveRect, corner: Float, alpha: Float = 1f, ring: Float = 0f, mark: Float = r.mark) =
            CallLook(r.x, r.y, r.w, r.h, corner, alpha, r.video, mark, ring)

        fun lerp(a: CallLook, b: CallLook, t: Float): CallLook {
            fun l(x: Float, y: Float) = x + (y - x) * t
            return CallLook(l(a.x, b.x), l(a.y, b.y), l(a.w, b.w), l(a.h, b.h), l(a.corner, b.corner), l(a.alpha, b.alpha), l(a.video, b.video), l(a.mark, b.mark), l(a.ring, b.ring))
        }
    }
}

/** Coming or going where nothing was: smaller round its centre, unseen. */
internal fun CallLook.away(): CallLook = copy(x = x + w * 0.2f, y = y + h * 0.2f, w = w * 0.6f, h = h * 0.6f, corner = corner * 0.6f, alpha = 0f)

/** Placed at [l]'s frame. */
internal fun Modifier.at(l: CallLook): Modifier = this.offset(l.x.dp, l.y.dp).size(l.w.dp.coerceAtLeast(0.dp), l.h.dp.coerceAtLeast(0.dp))

/**
 * The call's one clock (docs/screens/style.md "Placed by number, not by a row"): every item has a frame worked out by
 * CallCard and they all move to their new frames together, from wherever they are, in one move (300 ms,
 * FastOutSlowIn). An item that comes grows from its frame's centre, one that goes shrinks into it; the call's shell
 * grows out of the push pill it becomes and shrinks back into it ([becomes]).
 */
/**
 * The pill <-> drawer move (DrawerMorph): every item between its look in the pill ([pill]) and its own place
 * ([target]) at the move's eased [t], on the same clock as the drawer's surface; one only in the pill fades into it,
 * one only in the drawer grows out of its place.
 */
internal fun mixLooks(pill: Map<String, CallLook>, target: Map<String, CallLook>, t: Float): Map<String, CallLook> =
    (pill.keys + target.keys).associateWith { k ->
        // The drawer's own (its expand button): in place, with its contents over the move's second half.
        if (k !in pill && CallMotion.isExpand(k)) return@associateWith target.getValue(k).let { it.copy(alpha = it.alpha * com.chencohen.ptt.talk.live.DrawerMorph.content(t)) }
        val a = pill[k] ?: target.getValue(k).away()
        val b = target[k] ?: pill.getValue(k).away()
        CallLook.lerp(a, b, t)
    }

class CallMotion(
    /** Whose motion it is, in the trace ([trace]): the app's call ("app"), the floating window's, the lab's. */
    val name: String = "",
) {
    var from by mutableStateOf<Map<String, CallLook>>(emptyMap())
    var to by mutableStateOf<Map<String, CallLook>>(emptyMap())
    val t = Animatable(1f)

    fun now(): Map<String, CallLook> {
        val p = t.value
        return (from.keys + to.keys).associateWith { k ->
            val a = from[k]
            val b = to[k]
            when {
                a != null && b != null -> CallLook.lerp(a, b, p)
                else -> (a ?: b)!!
            }
        }
    }

    /** [key] held at [look] (a finger drags it): no move, whatever the clock. */
    fun pin(key: String, look: CallLook) {
        if (from[key] == look && to[key] == look) return
        from = from + (key to look)
        to = to + (key to look)
    }

    suspend fun go(target: Map<String, CallLook>, ms: Int) {
        trace?.invoke(name, target)
        val current = now()
        val keys = current.keys + target.keys
        from = keys.associateWith { current[it] ?: becomes(it, current, target) ?: target.getValue(it).away() }
        to = keys.associateWith { target[it] ?: becomes(it, target, current) ?: current.getValue(it).let { c -> if (c.alpha == 0f) c else c.away() } }
        t.snapTo(0f)
        t.animateTo(1f, tween(ms, easing = FastOutSlowInEasing))
        from = target
        to = target
    }

    companion object {
        /**
         * Each move's target as it is asked for (debug builds turn it on: DebugTriggers `-a call_trace`), to compare
         * the app's sequence of moves with the UI lab's step by step. Null: off.
         */
        var trace: ((name: String, target: Map<String, CallLook>) -> Unit)? = null

        /**
         * The pill a push-only pill becomes, or comes back to (2026-12-09, hen: "going from push to hands-free voice the
         * animation seems to flicker"): the call's shell that comes as someone's push pill turns hands-free grows out of
         * that very pill (its frame, round, seen), and one that goes shrinks back into it, so the pill only reshapes:
         * nothing grows from a point over it or fades in under it. [a]: where the shell is missing, [b]: where it is.
         */
        internal fun becomes(key: String, a: Map<String, CallLook>, b: Map<String, CallLook>): CallLook? {
            if (key != SHELL) return null
            val pill = a.entries.firstOrNull { (k, l) -> k.startsWith("p:") && l.ring > 0.5f && (b[k]?.ring ?: 1f) < 0.5f }?.value ?: return null
            return pill.copy(ring = 0f, video = 0f, mark = 0f)
        }

        const val SHELL = "shell"
        /** In a header (CallCard.placeInHeader): the videos' own grey card under it, the shell being the pill. */
        const val CARD = "card"
        const val BAR = "bar"
        const val CLOCK = "clock"
        const val MORE = "more"
        const val ENDED = "ended"
        /** In a header: the round expand button at the far end. */
        const val EXPAND = "expand"
        /** The ear switch (EarWatch), and the thin line before it in a pill. */
        const val EAR = "ear"
        const val EAR_LINE = "ear-line"
        fun isExpand(key: String) = key == EXPAND

        /** A person's item key. */
        fun person(user: String) = "p:$user"

        /**
         * The frames CallCard gives (or the call-ended pill's), as the items' looks. [me]: my own user's key, whose
         * video in full screen is the small rounded window (the others' edge to edge).
         */
        fun targets(placed: CallCard.Placement, ending: CallCard.Ended?, me: String): Map<String, CallLook> {
            val out = LinkedHashMap<String, CallLook>()
            if (ending != null) {
                out[SHELL] = CallLook.of(ending.shell, ending.shell.h / 2)
                out[person(me)] = CallLook.of(ending.face, ending.face.w / 2)
                ending.gone.forEach { (u, r) -> out[person(u)] = CallLook.of(r, if (r.mark == 0f) r.w / 2 else CallCard.TILE_CORNER, alpha = 0f) }
                out[CLOCK] = CallLook.of(ending.mark, 0f, alpha = 0f)
                out[ENDED] = CallLook.of(ending.mark, ending.mark.w / 2)
            } else {
                placed.shell?.let { out[SHELL] = CallLook.of(it, placed.corner, mark = if (placed.full) 1f else 0f) }
                placed.card?.let { out[CARD] = CallLook.of(it, CallCard.CARD_CORNER) }
                placed.bar?.let { out[BAR] = CallLook.of(it, 0f) }
                placed.tiles.forEach { (u, r) ->
                    val corner = when {
                        r.mark == 0f -> r.w / 2
                        // Full screen: videos edge to edge, square; my small window round.
                        placed.full && u != me -> 0f
                        else -> CallCard.TILE_CORNER
                    }
                    out[person(u)] = CallLook.of(r, corner)
                }
                placed.more?.let { out[MORE] = CallLook.of(it, if (it.mark == 0f) it.w / 2 else CallCard.TILE_CORNER) }
                placed.clock?.let { out[CLOCK] = CallLook.of(it, it.h / 2, mark = if (placed.clockAt == CallCard.Clock.CARD) 1f else 0f) }
                placed.expand?.let { out[EXPAND] = CallLook.of(it, it.w / 2) }
                placed.ear?.let { out[EAR] = CallLook.of(it, it.w / 2) }
                placed.earLine?.let { out[EAR_LINE] = CallLook.of(it, 0f) }
            }
            placed.pushers.forEach { (u, r) -> out[person(u)] = CallLook.of(r, r.w / 2, ring = 1f) }
            return out
        }
    }
}
