package com.chencohen.ptt.talk.live

/**
 * The one Hang up beside Push, right of it, on every surface (2026-12-01, hen: one neutral button in place of a button
 * per chat in its bubble colour): what it shows and what a tap does for the chats on it, [HangUps]' list. There while the
 * list has anyone. With one, a tap ends that call at once. With several (several chats streaming to me at once) it
 * carries their number, and a tap opens a menu: a row per chat, ending that call alone, and "Hang up all". The menu
 * stays while any row is left, even one.
 */
object HangUpButton {
    /** What a tap on the button does. */
    sealed interface Tap {
        /** The button is on its way out: nothing. */
        data object Nothing : Tap

        /** [chat]'s call ends at once. */
        data class End(val chat: String) : Tap

        /** The menu opens, or closes when it is [menuOpen]. */
        data class Menu(val open: Boolean) : Tap
    }

    fun tap(chats: List<String>, menuOpen: Boolean): Tap = when {
        chats.isEmpty() -> Tap.Nothing
        menuOpen -> Tap.Menu(false)
        chats.size == 1 -> Tap.End(chats[0])
        else -> Tap.Menu(true)
    }

    /** The number on the button: with two or more only. */
    fun badge(count: Int): Int? = count.takeIf { it >= 2 }

    /** Whether the menu, [open] now, is still there with [count] chats on the button: until none is left. */
    fun menuStays(open: Boolean, count: Int): Boolean = open && count > 0
}
