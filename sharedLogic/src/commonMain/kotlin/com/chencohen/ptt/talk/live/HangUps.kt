package com.chencohen.ptt.talk.live

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest

/** A chat on the Hang up beside Push: [chat], live to me; [with]: whose bubble colour its row in the menu takes. */
data class HangUp(val chat: String, val with: String)

/**
 * The chats on the Hang up beside every Push, the chat's and the floating bar's (2026-12-01, hen): one per chat live to
 * me (someone else there in a hands-free call or holding Push), whatever chat is on screen. There is one button for them
 * all, with a menu of them when there are several ([HangUpButton]). Ending one is a call with that chat only
 * (Talk.endCall: its room left, my hands-free there stopped, they see I hung up, nothing muted). Not a room that is a
 * call now (the call screen has its own), nor a chat I just hung up on.
 *
 * In the order they came, so a menu's row never jumps. A chat last seen hands-free stays through a renewal's gap
 * ([LiveRun.GAP_MS]); a push they only held goes as soon as they let go. One per surface, on one thread.
 */
class HangUps {
    private class Entry(var with: String, var handsFree: Boolean, var lastLive: Long)

    private val shown = LinkedHashMap<String, Entry>()

    /** When a chat held over a gap goes with nothing else changing ([update] again then); null: none is held. */
    var until: Long? = null
        private set

    /** The chats on Hang up for [view] at [now]. */
    fun update(view: LiveView, now: Long): List<HangUp> {
        until = null
        val gone = ArrayList<String>()
        for ((chat, entry) in shown) {
            val c = view.chat(chat)
            if (liveToMe(c)) continue
            val ends = entry.lastLive + LiveRun.GAP_MS
            if (c.call != null || c.hungUpHere || c.muted || !entry.handsFree || now >= ends) gone += chat
            else until = minOf(until ?: ends, ends)
        }
        gone.forEach(shown::remove)
        val live = view.chats.values.filter(::liveToMe).associateBy { it.chat }
        val keys = view.order.filter { it in live } + live.keys.filter { it !in view.order }.sorted()
        for (chat in keys) {
            val c = live.getValue(chat)
            val with = c.them?.user ?: c.playing?.from ?: chat
            val entry = shown[chat]
            if (entry == null) shown[chat] = Entry(with, c.othersHandsFree, now)
            else {
                entry.with = with
                entry.handsFree = c.othersHandsFree
                entry.lastLive = now
            }
        }
        return shown.map { (chat, entry) -> HangUp(chat, entry.with) }
    }

    companion object {
        /**
         * Someone else is live to me in [c] now, and a Hang up can end it. Silenced, only who is still heard counts (an
         * urgent push: [ChatLive.talkers]), not what is left of a push still playing out.
         */
        fun liveToMe(c: ChatLive): Boolean = c.othersLive && c.call == null && !c.hungUpHere && (!c.muted || c.talkers.isNotEmpty())

        /**
         * My own hands-free run in [c] with nobody else live to me there: on the floating chat's drawer it has a Hang up
         * too, which stops it (2026-12-20, hen: "there should be a way to end the call"; Talk.endCall). The chat's own
         * screen keeps [liveToMe] alone: its Push is the Stop beside it, and the drawer is the one place over other apps.
         */
        fun mineAlone(c: ChatLive): Boolean {
            val since = c.myHandsFreeSince ?: c.mine?.takeIf { it.live && it.handsFree }?.let { it.handsFreeSince.takeIf { s -> s > 0 } ?: it.since } ?: return false
            // A hang up before this run started is an old one: this run is new (2026-12-20, emulators).
            val hungUpOnIt = c.hungUpHere && (c.hungUp?.at ?: 0L) >= since
            return c.call == null && !hungUpOnIt && !liveToMe(c)
        }

        /** [list] as the floating chat's drawer for [c] shows it: with [c] when only my hands-free is live there. */
        fun inDrawer(list: List<HangUp>, c: ChatLive): List<HangUp> =
            if (mineAlone(c) && list.none { it.chat == c.chat }) list + HangUp(c.chat, c.chat) else list

        /**
         * The chats on Hang up as [views] change, for a screen with no clock of its own: a chat held over a gap goes when its
         * gap is over, though nothing else changed.
         */
        @OptIn(ExperimentalCoroutinesApi::class)
        fun watch(views: Flow<LiveView>, now: () -> Long): Flow<List<HangUp>> {
            val list = HangUps()
            return views.transformLatest { view ->
                while (true) {
                    val at = now()
                    emit(list.update(view, at))
                    delay((list.until ?: break) - at)
                }
            }.distinctUntilChanged()
        }
    }
}
