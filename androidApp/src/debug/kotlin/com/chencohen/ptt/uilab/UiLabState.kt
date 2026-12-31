package com.chencohen.ptt.uilab

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.chencohen.ptt.talk.live.CallCard
import com.chencohen.ptt.talk.live.CallCard.Way

/** A pretend person in the lab: their [hue] (ChatHuesDeep's index), and what they do now ([way], since [since]). */
data class LabPerson(val user: String, val name: String, val hue: Int, val way: Way = Way.OFF, val since: Long = 0L, val mine: Boolean = false)

/** Where the lab's floating bar rests (FloatDock's edges as the lab shows them). */
enum class LabDock { SIDE, BOTTOM, TOP }

/** The lab's pretend screens; [OUTSIDE]: the phone's own home screen with Talk's floating window over it. */
enum class LabScreen { CALL_CHAT, OTHER_CHAT, HOME, OUTSIDE }

/**
 * Everything the lab pretends (docs/screens/ui-lab.md): who does what, the chat, the screen shown, full screen, slow
 * motion. No server, microphone or camera: the call's rules are CallCard's, as the real app will use them.
 */
class LabState {
    val people = mutableStateListOf(
        LabPerson("dana", "Dana", 4),
        LabPerson("noa", "Noa", 3),
        LabPerson("avi", "Avi", 0),
        LabPerson("eli", "Eli", 2),
        LabPerson("maya", "Maya", 5),
        LabPerson(ME, "You", -1, mine = true),
    )
    var group by mutableStateOf(true)
    var more by mutableStateOf(false)
    var screen by mutableStateOf(LabScreen.CALL_CHAT)
    var full by mutableStateOf(false)
    /** Full screen's bar shown (a tap on the videos hides or shows it). */
    var fullUi by mutableStateOf(true)
    /** Full screen's sheet of lab controls (a long press on the videos). */
    var fullSheet by mutableStateOf(false)
    /** Where my small window was left in full screen (CallCard.smallFraction), null: its corner. */
    var mineAt by mutableStateOf<Pair<Float, Float>?>(null)
    /** My small window's top left while a finger drags it (dp), null when not dragged. */
    var mineDrag by mutableStateOf<Pair<Float, Float>?>(null)
    var slow by mutableStateOf(false)
    var muted by mutableStateOf(false)
    /** The ear switch at the call's end tapped (2026-12-31): kept at the ear. Only its look: nothing sounds here. */
    var earKept by mutableStateOf(false)
    var panelOpen by mutableStateOf(true)
    /** Where my held Push has slid to (dp: right, down), null while it isn't held. */
    var pushDrag by mutableStateOf<Pair<Float, Float>?>(null)
    /** Where the floating bar rests outside the app: the side edge (the default here), the bottom, or the top. */
    var barDock by mutableStateOf(LabDock.SIDE)
    /** The bar's Silence (5 minutes in the app): voices kept, not played. */
    var silenced by mutableStateOf(false)
    /**
     * Outside the app with no bar (FloatingView.BAR_SHOWN off, hen chose C of docs/screens/mocks/floating-bar-rethink):
     * their voice that ended, shrunk to its chip for FloatChip.SHOW_MS ([chip]), and the floating chat's drawer a tap on
     * the pill, the chip or the call opens ([drawer]: whose voice opened it, or the call's chat, [LabState.ME] for it).
     */
    var chip by mutableStateOf<com.chencohen.ptt.talk.live.ChipItem?>(null)
    var drawer by mutableStateOf<String?>(null)
    /** My hands-free was started from the ended pill's Push: its capsule stays. */
    var pillRun by mutableStateOf(false)
    /** Outside the app, not in full screen, with no floating bar: the pill has Silence, the chip follows a voice. */
    val noBar: Boolean get() = screen == LabScreen.OUTSIDE && !full && !com.chencohen.ptt.talk.live.FloatingView.BAR_SHOWN
    /** The bar's menu (FaceBar.Menu), and a tick that redraws when it changes or its timer runs out. */
    val faceMenu = com.chencohen.ptt.talk.live.FaceBar.Menu()
    var menuTick by mutableLongStateOf(0L)

    /** When the face (Push) last had a finger down (uptime ms): that touch isn't the bar's long press to move. */
    var faceDownAt = -1L

    /** The floating bar lifted by a long press and dragged this far (dp), or null. */
    var barLift by mutableStateOf<Pair<Float, Float>?>(null)
    /** The panel opened over the keyboard (it folds by itself as the keyboard comes up). */
    var panelOverKeyboard by mutableStateOf(false)
    /** My call's end on show (Hang up): the ended pill, then its leaving up ([endingAway]). */
    var ending by mutableStateOf<CallCard.Ended?>(null)
    var endingAway by mutableStateOf(false)
    var endedAt by mutableLongStateOf(0L)
    /** The last start given: starts are times (ms), one apart at least so a preset keeps its order. */
    private var lastSince = 0L
    /** The call as last placed (not while it ends), and on which screen: where Hang up's ended pill starts. */
    var lastPlaced: CallCard.Placement? = null
    var lastScreen: CallCard.Screen? = null

    /** Hang up: the call ends (in the lab for everyone in it; push-only people go on) with the call-ended pill. */
    fun hangUp() {
        val placed = lastPlaced ?: return
        val screen = lastScreen ?: return
        val ended = CallCard.ended(placed, ME, screen)
        full = false
        chatPeople.filter { it.way == Way.VOICE || it.way == Way.VIDEO }.forEach { set(it.user, Way.OFF) }
        ending = ended
        endingAway = false
    }

    /** Who is in the chat the call is in: Dana and me one to one; the group adds Noa and Avi, and Eli and Maya. */
    fun inChat(p: LabPerson): Boolean = p.mine || p.user == "dana" || group && (p.user == "noa" || p.user == "avi" || more && (p.user == "eli" || p.user == "maya"))

    val chatPeople: List<LabPerson> get() = people.filter { inChat(it) }

    val callChatName: String get() = if (group) "Family" else "Dana"

    fun person(user: String): LabPerson = people.first { it.user == user }

    fun plan(): CallCard.Plan {
        val now = chatPeople.map { CallCard.Person(it.user, it.way, it.since, it.mine) }
        // The chip stands in as their push pill, shrunk (FloatingPush.targets), while nobody else is on.
        val c = chip?.takeIf { noBar && now.none { p -> p.way != Way.OFF } } ?: return CallCard.plan(now)
        return CallCard.plan(now.filter { it.user != c.user } + CallCard.Person(c.user, Way.PUSH, c.since))
    }

    /** [user] now does [way]; going hands-free (or pressing) counts as a new start, for the order of the tiles. */
    fun set(user: String, way: Way) {
        val i = people.indexOfFirst { it.user == user }
        val old = people[i]
        if (old.way == way) return
        val handsFree = { w: Way -> w == Way.VOICE || w == Way.VIDEO }
        val since = if (handsFree(old.way) != handsFree(way) || way == Way.PUSH) maxOf(System.currentTimeMillis(), lastSince + 1).also { lastSince = it } else old.since
        people[i] = old.copy(way = way, since = since)
        if (old.mine && handsFree(way)) cancelEnding()
    }

    fun cancelEnding() { ending = null; endingAway = false }

    fun chatKind(group: Boolean) {
        this.group = group
        if (!group) more = false
        people.filterNot { inChat(it) }.forEach { set(it.user, Way.OFF) }
    }

    fun moreKind(more: Boolean) {
        this.more = more && group
        people.filterNot { inChat(it) }.forEach { set(it.user, Way.OFF) }
    }

    /** A preset: [ways] by user (the rest off), in this order of joining. */
    fun preset(group: Boolean, more: Boolean, vararg ways: Pair<String, Way>) {
        cancelEnding()
        full = false
        chatKind(group)
        moreKind(more)
        people.forEach { if (ways.none { w -> w.first == it.user }) set(it.user, Way.OFF) }
        ways.forEach { (u, w) -> set(u, w) }
    }

    companion object {
        const val ME = "me"

        /** The presets' chips: their names and what each sets. */
        val presets: List<Pair<String, (LabState) -> Unit>> = listOf(
            "1:1 voice call" to { s -> s.preset(false, false, "dana" to Way.VOICE, ME to Way.VOICE) },
            "1:1 both video" to { s -> s.preset(false, false, "dana" to Way.VIDEO, ME to Way.VIDEO) },
            "Mix: 2 video + 1 voice + 1 push" to { s ->
                s.preset(true, false, "dana" to Way.VIDEO, "noa" to Way.VOICE, ME to Way.VIDEO, "avi" to Way.PUSH)
            },
            "4 videos" to { s -> s.preset(true, false, "dana" to Way.VIDEO, "noa" to Way.VIDEO, "avi" to Way.VIDEO, ME to Way.VIDEO) },
            "6 people" to { s ->
                s.preset(
                    true, true, "dana" to Way.VIDEO, "noa" to Way.VIDEO, "avi" to Way.VOICE, "eli" to Way.VIDEO,
                    "maya" to Way.VOICE, ME to Way.VIDEO,
                )
            },
        )
    }
}
