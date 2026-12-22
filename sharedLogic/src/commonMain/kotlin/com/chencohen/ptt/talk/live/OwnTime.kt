package com.chencohen.ptt.talk.live

/**
 * When the windows over other apps draw their next frame (2026-12-22, hen: "when sharon pushed audio and the app was in
 * background i didn't see her floating pill, i did heared her"). Samsung's phones stop an app's display frames about 4 s
 * after its last screen is left ("stop animation in background states" in the S25's log), whatever it still shows over
 * other apps: the pill's window opened, drew the first frame of its entrance, and stood still, unseen, until Talk was
 * opened again.
 *
 * So whoever waits for a frame ([post]) gets the display's while they come ([system]), and one of our own ([own]) when
 * none came for [LATE_MS]; from then on ours every [period], until the display's come again. The display's frame stays
 * asked for meanwhile, and is asked for again now and then in case it was dropped. Nobody waiting: nothing runs.
 * One per app, on one thread; the phone's side is Android's OverlayTime.
 */
class OwnTime(
    /** Ask the display for its next frame, taking back an earlier ask ([system] answers). */
    private val askSystem: () -> Unit,
    /** Ask for [own] in so many ms. */
    private val askOwn: (Long) -> Unit,
    /** Our own frame isn't needed any more. */
    private val dropOwn: () -> Unit,
    /** The time between two frames of the display, in ms. */
    private val period: () -> Long,
) {
    private var waiting = ArrayList<(nanos: Long, own: Boolean) -> Unit>()
    private var systemAsked = false
    private var ownAsked = false
    private var ownInARow = 0
    private var last = 0L

    /** The display's frames don't come: ours are used. */
    var stopped = false
        private set

    /** [frame] is called once, at the next frame: its time, and whether it is our [own] (not the display's). */
    fun post(frame: (nanos: Long, own: Boolean) -> Unit) {
        waiting += frame
        if (!systemAsked) {
            systemAsked = true
            askSystem()
        }
        if (!ownAsked) {
            ownAsked = true
            askOwn(if (stopped) period() else LATE_MS)
        }
    }

    /** The display's frame came. */
    fun system(nanos: Long) {
        systemAsked = false
        stopped = false
        ownInARow = 0
        if (ownAsked) {
            ownAsked = false
            dropOwn()
        }
        run(nanos, own = false)
    }

    /** Our own time is up. */
    fun own(nanos: Long) {
        ownAsked = false
        if (waiting.isEmpty()) return
        stopped = true
        if (++ownInARow % ASK_AGAIN == 0) askSystem()
        run(nanos, own = true)
    }

    private fun run(nanos: Long, own: Boolean) {
        // The two clocks are one, but a display's frame carries the time it began: never back.
        last = maxOf(nanos, last + 1)
        val now = waiting
        waiting = ArrayList()
        for (f in now) f(last, own)
    }

    companion object {
        /** No display frame for this long: it isn't only a late one. */
        const val LATE_MS = 40L

        /** The display is asked again after so many frames of our own. */
        const val ASK_AGAIN = 60
    }
}
