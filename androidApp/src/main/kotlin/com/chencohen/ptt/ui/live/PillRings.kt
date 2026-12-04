package com.chencohen.ptt.ui.live

import androidx.compose.ui.graphics.toArgb
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.MessagingState
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.ui.style.ChatShade
import com.chencohen.ptt.ui.style.chatHue

/**
 * A voice pill's ring in its person's chat bubble colour (2026-11-29, hen: "the circle around the avatar in the pill
 * should be the same colour as in chat", "only the circle color"), for the floating window, which draws outside
 * Compose: the same colours the chat's bubbles take (TalkSettings.colorsOf, memberHues; chatHue in the theme's shade),
 * as ARGB. The chat's own pills read them from its palette (LivePanels' bubbleRings), to the same result.
 */
object PillRings {
    /** My bubbles' fill by default (LibraryPalette.Mine), in both themes. */
    const val MINE_DEFAULT = 0xFF23774A.toInt()

    /**
     * Their bubbles by default are the page's raised colour, which wouldn't show on the pill: their outline's teal
     * then (LibraryPalette.TheirLine, the palette's Accent), in both themes.
     */
    const val THEIRS_DEFAULT = 0xFF1F5F5B.toInt()

    /**
     * The chat hue (a ChatSwatches index, -1 the default) whose bubbles are [member]'s in [chat]: mine ([mine]) my
     * bubbles' there; theirs the chat's; in a group, the member's own among [members] (everyone in the group,
     * [membersOf]; [me] is this phone's user), the same as on every member's phone.
     */
    fun hueOf(settings: TalkSettings, chat: String, mine: Boolean, member: String?, members: List<String>, me: String): Int {
        val colors = settings.colorsOf(chat)
        if (mine) return colors.first
        if (Group.idOf(chat) != null && member != null) {
            settings.memberHues(chat, members + member, me)[member]?.let { return it }
        }
        return colors.second
    }

    /** Everyone in group [chat] ([Group.readers]), whose order deals out the members' colours; empty for a contact. */
    fun membersOf(state: MessagingState, chat: String): List<String> =
        Group.idOf(chat)?.let { id -> state.groups.firstOrNull { it.id == id }?.readers?.map { it.user } }.orEmpty()

    /** Hue [hue] as a ring in this theme ([light]: the light page) with [chat]'s brightness, as ARGB. */
    fun argb(settings: TalkSettings, chat: String, hue: Int, mine: Boolean, light: Boolean): Int {
        // Every chat's brightness, as the app's screens took it.
        ChatShade.take(settings.colorsFor[ChatShade.KEY])
        return chatHue(hue, light, settings.brightOf(chat))?.toArgb() ?: if (mine) MINE_DEFAULT else THEIRS_DEFAULT
    }

    /** [member]'s ring ([mine]: mine) in [chat] ([members] and [me] as [hueOf] has them), as ARGB. */
    fun ringOf(settings: TalkSettings, chat: String, mine: Boolean, member: String?, members: List<String>, me: String, light: Boolean): Int =
        argb(settings, chat, hueOf(settings, chat, mine, member, members, me), mine, light)
}
