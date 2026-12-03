package com.chencohen.ptt.util

/**
 * The one clock helper (refactor step 7, D14): every "m:ss" the app shows, worked out here so the chat, the Talk tab,
 * the floating bar and row, the notifications, the widget, the car, the call screens and iOS read the same second.
 * Before, each had its own: the chat's and the Talk tab's rounded to the nearest second, the bar's and iOS's cut it,
 * so the same push could read 0:04 in the chat and 0:03 on the bar.
 *
 * - A clock that runs ([since]: a push, a hands-free run, a call): whole seconds gone, cut, as a stopwatch.
 * - A countdown ([left]: a mute, a dismissal): whole seconds left, rounded up, so it reads 0:00 only at its end.
 * - A length ([length]: a clip, a call that ended): to the nearest second.
 *
 * Minutes go on past an hour ("75:03"), as before.
 */
object Elapsed {
    /** Whole seconds from [since] to [now] (none before it). */
    fun seconds(since: Long, now: Long): Long = ((now - since) / 1000).coerceAtLeast(0)

    /** "0:04" since [since] at [now]. */
    fun since(since: Long, now: Long): String = clock(seconds(since, now))

    /** "4:59" left until [until] at [now]: rounded up, "0:00" once it is over. */
    fun left(until: Long, now: Long): String = clock(((until - now).coerceAtLeast(0) + 999) / 1000)

    /** "1:05" for a length of [ms], to the nearest second. */
    fun length(ms: Long): String = clock((ms.coerceAtLeast(0) + 500) / 1000)

    /** "m:ss" for [seconds]. */
    fun clock(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        val rest = s % 60
        return "${s / 60}:${if (rest < 10) "0" else ""}$rest"
    }

    /** "m:ss" for [seconds], "h:mm:ss" from an hour: the merged floating bar's one timer. */
    fun long(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        if (s < 3600) return clock(s)
        val minutes = s % 3600 / 60
        val rest = s % 60
        return "${s / 3600}:${if (minutes < 10) "0" else ""}$minutes:${if (rest < 10) "0" else ""}$rest"
    }

    /**
     * How long a clock ticking from [since] waits at [now] before its seconds change: to the next whole second of it,
     * so every screen turns at the same moment (a tick a fixed second apart read a second late now and then).
     */
    fun nextTick(since: Long, now: Long): Long {
        if (now < since) return since - now
        return 1000 - (now - since) % 1000
    }

    /** The same for a countdown to [until]: to the moment its rounded-up seconds change. */
    fun nextTickLeft(until: Long, now: Long): Long {
        if (now >= until) return 1000
        val r = (until - now) % 1000
        return if (r == 0L) 1000 else r
    }
}
