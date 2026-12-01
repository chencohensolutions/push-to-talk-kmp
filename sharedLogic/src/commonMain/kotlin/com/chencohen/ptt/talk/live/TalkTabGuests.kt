package com.chencohen.ptt.talk.live

/**
 * The Talk tab's guest rows (2026-12-01, hen: "when someone push to me and i am in talk screen and his not on the list,
 * there is no indication who it is or how to dismiss"): a chat that isn't one of the tab's gets a row of its own while
 * it is live to me (the Hang ups' list, [HangUps], so a hands-free renewal's gap doesn't take the row away) or my push
 * runs there. The one chosen stays after its push ended, for a reply, or while I silence it, until another row is
 * chosen. I hang up on it, or silence one that isn't chosen: it goes. In the order they came. One per tab, on one thread.
 */
class TalkTabGuests {
    private val live = HangUps()
    private val shown = LinkedHashSet<String>()

    /** When a guest held over a gap goes with nothing else changing ([update] again then); null: none is held. */
    val until: Long? get() = live.until

    /** The guests for [view] at [now], beside the tab's own [tab], [chosen] the row chosen now. */
    fun update(view: LiveView, tab: List<String>, chosen: String?, now: Long): List<String> {
        val here = LinkedHashSet<String>()
        here += live.update(view, now).map { it.chat }
        here += view.chats.values.filter { it.mine != null || it.paused }.map { it.chat }.sorted()
        shown.retainAll { chat ->
            val c = view.chat(chat)
            // Silenced, the chosen one stays too: its Silence is where it is turned off.
            chat in here || chat == chosen && !c.hungUpHere
        }
        shown += here
        shown.removeAll(tab.toSet())
        return shown.toList()
    }
}
