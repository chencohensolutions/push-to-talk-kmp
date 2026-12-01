package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.OwnTalk
import com.chencohen.ptt.talk.TalkPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// My push's run in shared code (2026-11-30, refactor step 2, hen: "clever layers sound good"; docs/design.md, "The
// live talk code's refactor"). Every screen and service sends a PushEvent and reads the run back from the state
// (TalkUiState.runs, ChatLive.mine): held, hands-free (voice, urgent or video), the 55 s renewals, the tap rule and
// video per press are decided here once, on Messaging's thread, with this store's own timers. Before, the chat, the
// floating bar and full screen each held a hands-free flag and a renewal loop of their own (D3, D5, D6, D11, D13, P4).

/** What my push in a chat is doing now, as every screen shows it. */
enum class PushState {
    /** Pressed, its room or floor not ready yet: shown connecting, without words; never live. */
    CONNECTING,

    /** My voice (and camera) goes out now. */
    LIVE,

    /** Between two pushes of the same run (a hands-free renewal, the switch to video at the lock, a resume): still live. */
    RENEWING,

    /** The room or the floor refused it: the run is over (Talk's own says why). */
    REFUSED,

    /** Hands-free here, held back while my push in another chat has the microphone; it comes back when that one ends. */
    PAUSED,
}

/** How my push goes on: held under the finger, or hands-free until Stop, on voice or video. */
enum class PushMode { HELD, HANDS_FREE_VOICE, HANDS_FREE_VIDEO }

/** What a press became hands-free by: the side microphone, the side bell (urgent voice), the slide up (video). */
enum class LockKind { VOICE, URGENT, VIDEO }

/**
 * My run in [chat]: its [state] and [mode], [urgent] (renewals too), [since] (when it first went live, kept through
 * renewals, the switch to video and a pause; 0 until then), [handsFreeSince] (when it went hands-free, 0 while held),
 * and whether it goes on [video].
 */
data class MyRun(
    val chat: String,
    val state: PushState,
    val mode: PushMode,
    val urgent: Boolean,
    val since: Long,
    val handsFreeSince: Long,
    val video: Boolean,
) {
    val handsFree: Boolean get() = mode != PushMode.HELD
}

/** What the screens and services say about my push (and nothing else: no screen keeps a flag or a timer of its own). */
sealed interface PushEvent {
    /** The finger went down on Push in [chat]; [video]: this press's own (null: the chat's Voice | Video). */
    data class PushDown(val chat: String, val video: Boolean?) : PushEvent

    /** The finger came up ([send] false: cancelled outright). A quick tap sends nothing; hands-free ignores it. */
    data class PushUp(val send: Boolean) : PushEvent

    /** The press went hands-free (or, hands-free already, switches between voice and video: full screen's camera). */
    data class Lock(val kind: LockKind) : PushEvent

    /** The press became urgent (slid onto the red bell). */
    data object MarkUrgent : PushEvent

    /** Stop sending in [chat]: final, nothing of the run starts after it. */
    data class Stop(val chat: String) : PushEvent

    /** End call in [chat] (Talk.endCall does the rest: theirs stopped, the room left, they told). */
    data class EndCall(val chat: String) : PushEvent
}

/** The one run-stitching gap: a talker quiet for longer than this has ended their run; within it, a renewal. */
object LiveRun {
    const val GAP_MS: Long = 5_000L
}

/** What the store asks of Talk (the press itself, its floor and clips stay Talk's). */
internal interface PushEngine {
    val own: OwnTalk?

    /** A press is going on, or still letting go of its floor: a new one would be ignored. */
    val pressing: Boolean

    fun press(chat: String, video: Boolean?, urgent: Boolean)
    /** [renewing]: this burst's next follows at once (nobody is told I stopped). */
    fun release(send: Boolean, renewing: Boolean = false)

    /** The run ends or pauses while [clip], let go for a renewal, still waits for its next: the others are told. */
    fun stoppedRenewing(chat: String, clip: String) {}
    fun markUrgent()

    /** The live voice burst turns video in place (no new burst); false: it can't, renew instead. */
    fun upgradeVideo(): Boolean = false

    fun endCall(chat: String)

    /** [chat]'s press can't begin, the last one still not over: that one is dropped, and the new one shown failed. */
    fun cantBegin(chat: String)

    /** A call carries the media now (a call, or the talk room turned into one): no push touches it. */
    fun inCall(): Boolean

    /** The app isn't on screen (the floating bar, a widget, a button): the microphone needs the background rights. */
    fun inBackground(): Boolean

    /** The microphone (and [camera]) kept for my push while the app isn't on screen (TalkHost.keepMic). */
    fun keepMic(on: Boolean, camera: Boolean)

    /** A line for the log: what the runs did and why. */
    fun log(line: String) {}

    /** The runs now (by chat) and my hands-free starts (by chat) into the state. */
    fun publish(runs: Map<String, MyRun>, handsFree: Map<String, Long>)
}

/**
 * My push's runs (the store). One run has the microphone at a time ([active]); hands-free runs it took it from wait on
 * a stack ([pausedChats], 2026-11-30, hen: hands-free in chat A, then a push in chat B: A pauses, B gets my mic, A
 * resumes when B's run ends; the newest wins, and it chains A → B → C). A's members see me leave (my burst there
 * ends) and come back (a new one), with no server change; A's call time goes on while anyone there stays hands-free.
 *
 * Its own clock: [TAP_MS] after PushDown a press counts as held (a PushUp sooner is a tap: nothing sent), and a
 * hands-free burst is let go and taken again [RENEW_AT_MS] after it started (the server ends a floor at 60 s). Timers
 * run only while a run is live, so nothing loops once all is quiet.
 */
internal class PushRuns(
    private val scope: CoroutineScope,
    private val engine: PushEngine,
    private val now: () -> Long,
) {
    private class Run(val chat: String, var mode: PushMode, var video: Boolean?, var urgent: Boolean) {
        var state = PushState.CONNECTING
        var since = 0L
        var handsFreeSince = 0L
        /** The finger is still down (a PushUp to come). */
        var held = true
        /** Still within [TAP_MS] of the finger going down: a PushUp now is a tap. */
        var tap = true
        var tapTimer: Job? = null
        /** The burst of this run going out now ("" none yet). */
        var clip = ""
        /** A burst of this run let go of (renewal, pause, voice into video): its leftovers are not this run's news. */
        var gone = ""
        /** Between letting a burst go and pressing the next: Talk's state is not this run's to read meanwhile. */
        var starting = false
        var renewal: Job? = null
        var renewalFor = ""

        fun view(): MyRun = MyRun(chat, state, mode, urgent, since, handsFreeSince, video == true)
    }

    private var active: Run? = null
    private val paused = ArrayList<Run>()

    /** The chats whose hands-free run waits for the microphone, oldest first. */
    val pausedChats: List<String> get() = paused.map { it.chat }

    /** The chat whose run has the microphone now, or null. */
    val activeChat: String? get() = active?.chat

    /** My run in [chat] goes on hands-free and has the microphone: its beats say hands-free (TalkBeat). */
    fun handsFreeIn(chat: String): Boolean = active?.let { it.chat == chat && it.mode != PushMode.HELD } == true

    /** When my run in [chat] went hands-free, while it has the microphone hands-free (its beats say how long ago). */
    fun handsFreeSinceIn(chat: String): Long? = active?.takeIf { it.chat == chat && it.mode != PushMode.HELD && it.handsFreeSince > 0 }?.handsFreeSince

    /** A run is going on (a woken phone stays connected for its renewals). */
    val busy: Boolean get() = active != null || paused.isNotEmpty()

    private fun say(what: String) = engine.log(what)

    private fun Run.tag(): String = "${chat.takeLast(6)} $mode $state clip ${clip.takeLast(6)}"

    fun send(event: PushEvent) {
        say("event $event (active ${active?.tag()}, paused ${paused.size})")
        when (event) {
            is PushEvent.PushDown -> down(event.chat, event.video)
            is PushEvent.PushUp -> up(event.send)
            is PushEvent.Lock -> lock(event.kind)
            PushEvent.MarkUrgent -> urgent()
            is PushEvent.Stop -> stop(event.chat)
            is PushEvent.EndCall -> {
                drop(event.chat)
                engine.endCall(event.chat)
            }
        }
        publish()
    }

    // --- The events -----------------------------------------------------------------------------------------------

    private fun down(chat: String, video: Boolean?) {
        // A call carries the media: nothing of a push may unmute or mute its room (never a call's publishing).
        if (engine.inCall()) return
        waiting?.let { cancelWaiting() }
        active?.let { a ->
            // The same chat again (another surface of it, or a second finger): nothing changes.
            if (a.chat == chat) return
            if (a.mode != PushMode.HELD) {
                // A hands-free run elsewhere waits for the newest push, but only once this press is past a tap: a tap
                // sends nothing, so it pauses nothing either (2026-11-30, hen: live on screen <=> really sending; no
                // face leaving and coming back in the other chat for a tap).
                val run = Run(chat, PushMode.HELD, video, urgent = false)
                waiting = run
                run.tapTimer = scope.launch {
                    delay(TAP_MS)
                    if (waiting !== run) return@launch
                    waiting = null
                    run.tap = false
                    val now = active?.takeIf { it.mode != PushMode.HELD && it.chat != chat }
                    if (now != null) pause(now) else active?.let { finish(it, send = true) }
                    begin(run)
                    publish()
                }
                return
            }
            finish(a, send = true)
        }
        val run = Run(chat, PushMode.HELD, video, urgent = false)
        run.tapTimer = scope.launch {
            delay(TAP_MS)
            run.tap = false
        }
        begin(run)
    }

    /** A press past a hands-free run elsewhere, not yet past a tap: nothing of it happened yet. */
    private var waiting: Run? = null

    private fun cancelWaiting() {
        waiting?.tapTimer?.cancel()
        waiting = null
    }

    /** [run] becomes the active press: its own paused run goes (the new press takes its place), and it's pressed. */
    private fun begin(run: Run) {
        paused.removeAll { it.chat == run.chat }
        val video = run.video
        active = run
        if (engine.inBackground()) engine.keepMic(true, video == true)
        if (engine.pressing) {
            run.starting = true
            pressWhenFree(run, pause = 0L)
        } else pressNow(run)
    }

    private fun up(send: Boolean) {
        // A tap past a hands-free run elsewhere: it never began, the run there goes on untouched.
        if (waiting != null) {
            say("tap past a hands-free run: nothing paused, nothing sent")
            cancelWaiting()
            return
        }
        val run = active ?: return
        // Hands-free (the finger lifting after the lock, or a second surface's): it goes on until Stop.
        if (run.mode != PushMode.HELD || !run.held) return
        run.held = false
        finish(run, send = send && !run.tap)
        resume()
        quietMic()
    }

    private fun lock(kind: LockKind) {
        // Locked before the tap's time was up: it is no tap, it begins now.
        waiting?.let { w ->
            cancelWaiting()
            w.tap = false
            active?.let { a -> if (a.mode != PushMode.HELD) pause(a) else finish(a, send = true) }
            begin(w)
        }
        val run = active ?: return
        val video = kind == LockKind.VIDEO
        val was = run.mode
        run.mode = if (video) PushMode.HANDS_FREE_VIDEO else PushMode.HANDS_FREE_VOICE
        run.held = false
        run.tap = false
        run.tapTimer?.cancel()
        if (was == PushMode.HELD) run.handsFreeSince = now()
        if (kind == LockKind.URGENT && !run.urgent) {
            run.urgent = true
            engine.markUrgent()
        }
        // At the lock while still on screen (decision 10): the microphone (and camera) kept for when the app goes.
        engine.keepMic(true, video)
        // Voice into video (the slide up), or back (full screen's camera off): the voice so far goes as it is, the
        // next burst on the other one follows at once, one run, one time.
        if ((run.video == true) != video) {
            run.video = video
            // Not pressed yet (waiting for the last press to let go): it starts on the new one by itself. Voice into
            // video inside the live burst keeps its clip and floor (2026-12-01, hen); else the next burst follows.
            if (!run.starting) {
                if (video && run.clip.isNotEmpty() && engine.upgradeVideo()) scheduleRenewal(run) else renew(run)
            }
        } else {
            run.video = video
            scheduleRenewal(run)
        }
    }

    private fun urgent() {
        val run = active ?: return
        if (run.urgent) return
        run.urgent = true
        engine.markUrgent()
    }

    private fun stop(chat: String) {
        cancelWaiting()
        val run = active?.takeIf { it.chat == chat }
        if (run != null) {
            finish(run, send = true)
            resume()
        }
        paused.removeAll { it.chat == chat }
        quietMic()
    }

    /** [chat]'s runs end because its call ended (Talk.endCall, or they hung up): Talk lets the press go itself. */
    fun endedIn(chat: String) {
        drop(chat)
        publish()
    }

    /** A call starts (Calls, or the talk room turned into one): every run ends here, nothing renews into the call. */
    fun callStarted() {
        cancelWaiting()
        active?.let { cancel(it) }
        active = null
        paused.forEach { cancel(it) }
        paused.clear()
        engine.keepMic(false, false)
        publish()
    }

    private fun drop(chat: String) {
        cancelWaiting()
        active?.takeIf { it.chat == chat }?.let {
            cancel(it)
            active = null
            resume()
        }
        paused.removeAll { it.chat == chat }
        quietMic()
    }

    // --- The run's own steps --------------------------------------------------------------------------------------

    private fun pressNow(run: Run) {
        // Talk's state changes on the way into the press (what played stopping, the room) aren't this run's news yet.
        run.starting = true
        engine.press(run.chat, run.video, run.urgent)
        run.starting = false
        // Its first answer is there already (begun, connecting, or refused at once).
        sync()
    }

    /**
     * Pressed once the last press has let go of its floor (after [pause] ms more: the camera to be free again). The
     * caller set [Run.starting] first, so what Talk says meanwhile isn't taken for this run's end.
     */
    private fun pressWhenFree(run: Run, pause: Long) {
        scope.launch {
            var waited = 0L
            while (engine.pressing && active === run && waited < FREE_WAIT_MS) {
                delay(POLL_MS)
                waited += POLL_MS
            }
            if (pause > 0) delay(pause)
            if (active !== run) return@launch
            if (engine.pressing) {
                // Pressed now it would be ignored: the run ends shown as failed, never dropped without a word.
                say("couldn't begin: the last press isn't over after ${waited + pause} ms ${run.tag()}")
                cancel(run)
                active = null
                engine.cantBegin(run.chat)
                resume()
                quietMic()
            } else {
                pressNow(run)
            }
            publish()
        }
    }

    /** Hands-free at its 55 s (or switching voice and video, or resuming): this burst goes, the next follows. */
    private fun renew(run: Run) {
        if (active !== run) return
        say("renew ${run.tag()}")
        run.renewal?.cancel()
        run.renewal = null
        run.starting = true
        run.gone = run.clip
        run.clip = ""
        if (run.since > 0) run.state = PushState.RENEWING
        engine.release(true, renewing = true)
        pressWhenFree(run, RENEW_PAUSE_MS)
    }

    private fun scheduleRenewal(run: Run) {
        if (run.mode == PushMode.HELD || run.clip.isEmpty() || run.renewalFor == run.clip) return
        val own = engine.own?.takeIf { it.clip == run.clip } ?: return
        run.renewalFor = run.clip
        run.renewal?.cancel()
        val wait = (RENEW_AT_MS - (now() - own.startedAt)).coerceIn(1_000L, RENEW_AT_MS)
        say("renewal in ${wait / 1000} s ${run.tag()}")
        run.renewal = scope.launch {
            delay(wait)
            if (active === run && run.mode != PushMode.HELD) {
                renew(run)
                publish()
            }
        }
    }

    /** [run] (the active one) waits: its burst goes, my microphone is free for the newer push. */
    private fun pause(run: Run) {
        say("pause ${run.tag()}")
        cancel(run)
        sayIfRenewing(run)
        val going = run.clip.isNotEmpty() || engine.own?.chat == run.chat
        run.gone = run.clip
        run.clip = ""
        run.state = PushState.PAUSED
        paused += run
        active = null
        if (going) engine.release(true)
        // Step 4 (RoomPlan) keeps the paused chat's room joined, listen-only, from here (decision: I keep hearing A).
        // Until then LiveTalk's main room moves to the new push's chat as before.
    }

    /** The newest paused run comes back (its call time and run start kept): the microphone is its again. */
    private fun resume() {
        if (active != null || engine.inCall()) return
        val run = paused.removeLastOrNull() ?: return
        say("resume ${run.tag()}")
        active = run
        run.starting = true
        run.state = if (run.since > 0) PushState.RENEWING else PushState.CONNECTING
        engine.keepMic(true, run.video == true)
        pressWhenFree(run, RENEW_PAUSE_MS)
    }

    /** [run] (the active one) ends: its burst let go ([send] false: unsent, nothing kept). */
    private fun finish(run: Run, send: Boolean) {
        say("finish ${run.tag()} send $send")
        val going = run.clip.isNotEmpty() || engine.own?.chat == run.chat
        cancel(run)
        sayIfRenewing(run)
        if (active === run) active = null
        if (going) engine.release(send)
    }

    private fun sayIfRenewing(run: Run) {
        if (run.state == PushState.RENEWING && run.gone.isNotEmpty()) engine.stoppedRenewing(run.chat, run.gone)
    }

    private fun cancel(run: Run) {
        run.tapTimer?.cancel()
        run.renewal?.cancel()
        run.renewal = null
        run.starting = false
    }

    /** Nothing of mine goes on any more: the background microphone goes. */
    private fun quietMic() {
        if (active == null && paused.isEmpty() && !barHolds) engine.keepMic(false, false)
    }

    /**
     * The floating bar's Push shows and the microphone is kept ready for it (Settings › Talk › Keep the microphone
     * ready): the background microphone stays after a run ends, for as long as it shows, so a press there goes live
     * at once. Off, it goes with the run (and Android's microphone service type with it).
     */
    var barHolds = false
        private set

    fun holdMic(on: Boolean) {
        barHolds = on
        if (on) {
            if (engine.inBackground() && active == null && paused.isEmpty()) engine.keepMic(true, false)
        } else quietMic()
    }

    // --- Talk's news ----------------------------------------------------------------------------------------------

    private var syncing = false
    private var again = false

    /** Talk's state changed (its own push): the active run follows it. Talk calls it on every change. */
    fun sync() {
        if (syncing) {
            again = true
            return
        }
        syncing = true
        try {
            do {
                again = false
                follow()
            } while (again)
        } finally {
            syncing = false
        }
        publish()
    }

    private fun follow() {
        val run = active ?: return
        if (run.starting) return
        val own = engine.own?.takeIf { it.chat == run.chat && (it.clip.isEmpty() || it.clip != run.gone) }
        when (own?.phase) {
            TalkPhase.TALKING, TalkPhase.REQUESTING -> {
                if (own.connecting) {
                    run.state = if (run.since > 0) PushState.RENEWING else PushState.CONNECTING
                    return
                }
                run.clip = own.clip
                run.state = PushState.LIVE
                if (run.since == 0L) run.since = own.startedAt
                if (run.video == null) run.video = own.video
                scheduleRenewal(run)
            }
            TalkPhase.BUSY, TalkPhase.REFUSED, TalkPhase.OFFLINE -> {
                // The room or the floor refused it (Talk shows why): the run is over.
                say("over (${own.phase}) ${run.tag()}")
                cancel(run)
                active = null
                resume()
                quietMic()
            }
            TalkPhase.VOICE, null -> {
                // Its burst ended under it (the server's limit, the connection, the room lost, another press let go):
                // the run is over. A run between two bursts is still going.
                if (run.clip.isEmpty() && run.state == PushState.CONNECTING && engine.pressing) return
                say("over (burst ended: ${own?.phase ?: "none"}, own ${engine.own?.let { "${it.chat.takeLast(6)} ${it.phase} ${it.clip.takeLast(6)}" }}) ${run.tag()}")
                cancel(run)
                active = null
                resume()
                quietMic()
            }
            else -> Unit
        }
    }

    private var shown: Map<String, MyRun> = emptyMap()

    private fun publish() {
        val runs = LinkedHashMap<String, MyRun>()
        paused.forEach { runs[it.chat] = it.view() }
        active?.let { runs[it.chat] = it.view() }
        if (runs == shown) return
        shown = runs
        val handsFree = runs.values.filter { it.handsFree && it.handsFreeSince > 0 }.associate { it.chat to it.handsFreeSince }
        engine.publish(runs, handsFree)
    }

    companion object {
        /** A press let go sooner than this is a tap: nothing sent (2026-11-29, hen: "tap shouldn't do anything"). */
        const val TAP_MS = 250L

        /** A hands-free burst is let go and taken again this long after it started (the server ends a floor at 60 s). */
        const val RENEW_AT_MS = 55_000L

        /** Between letting a burst go and pressing the next of the run: the camera is free again for it. */
        const val RENEW_PAUSE_MS = 800L

        /** At most this long waiting for the last press to let go of its floor. */
        const val FREE_WAIT_MS = 4_000L
        private const val POLL_MS = 50L
    }
}
