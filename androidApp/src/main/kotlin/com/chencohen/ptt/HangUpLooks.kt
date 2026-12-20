package com.chencohen.ptt

import android.content.Context
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.MessagingState
import com.chencohen.ptt.talk.live.HangUp
import com.chencohen.ptt.talk.live.HangUps
import com.chencohen.ptt.ui.live.PillRings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Test builds only (DebugTriggers, "hang_fake"): chats the Hang up shows as if they were live, so it can be looked at
 * with any number of them. Hanging up one of these only takes it off this list: nothing is sent. Empty in release.
 */
internal val pretendHangUps = kotlinx.coroutines.flow.MutableStateFlow<List<HangUp>>(emptyList())

/** True when [chat] was only pretended: it is taken off, and no call is to be ended. */
internal fun endPretended(chat: String): Boolean {
    if (pretendHangUps.value.none { it.chat == chat }) return false
    pretendHangUps.value = pretendHangUps.value.filter { it.chat != chat }
    return true
}

/** [list] with the pretended ones after it. */
internal fun withPretended(list: List<HangUp>): List<HangUp> {
    val more = pretendHangUps.value
    return if (more.isEmpty()) list else list.filter { h -> more.none { it.chat == h.chat } } + more
}

/** A [HangUp] as it is drawn: [chat]'s [name] and its bubble colour as ARGB ([ring]). */
data class HangUpLook(val chat: String, val name: String, val ring: Int)

/** [list] as every surface draws it: each chat's name, and the bubble colour of whoever is on it there. */
internal fun hangUpLooks(context: Context, state: MessagingState, list: List<HangUp>, light: Boolean): List<HangUpLook> {
    val me = myUser(context)
    return list.map { h ->
        val id = Group.idOf(h.chat)
        val group = id?.let { g -> state.groups.firstOrNull { it.id == g } }
        val name = if (id != null) group?.name?.ifBlank { null } ?: context.getString(R.string.group_unnamed)
        else state.contacts.firstOrNull { it.user == h.chat }?.name ?: h.chat
        HangUpLook(h.chat, name, PillRings.ringOf(state.talkSettings, h.chat, false, h.with, PillRings.membersOf(state, h.chat), me, light))
    }
}

/** The chats on the Hang up beside Push on a chat's screen, as they change ([HangUps.watch]: also when a renewal's gap runs out). */
internal fun hangUpLookFlow(context: Context, drawer: String? = null): Flow<List<HangUpLook>> {
    val app = context.applicationContext
    val states = messagingState(app)
    val list = HangUps.watch(states.map { liveView(app, it) }) { System.currentTimeMillis() }
    return combine(list, states, pretendHangUps) { hangUps, state, _ ->
        // The floating chat's drawer: my hands-free alone there has its Hang up too (HangUps.inDrawer).
        val shown = if (drawer == null) hangUps else HangUps.inDrawer(hangUps, liveView(app, state).chat(drawer))
        hangUpLooks(app, state, withPretended(shown), com.chencohen.ptt.FloatingLook.lightPage(context))
    }
        .distinctUntilChanged()
}
