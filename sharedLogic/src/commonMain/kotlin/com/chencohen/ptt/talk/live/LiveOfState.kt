package com.chencohen.ptt.talk.live

import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.MessagingState
import com.chencohen.ptt.talk.Hear

/**
 * [user]'s "can hear" as the screens show it: as shown (MessagingState.hearShown, held steady), else their presence,
 * else unknown; a mute of theirs on my pushes in [chat] is Hear.DISMISSED, whatever their phone says (2026-11-29, hen).
 * Offline or not said: why they can't hear, if their phone told it as my opening the chat woke it (PeerPhone; 2026-12-31).
 */
fun MessagingState.hearOf(chat: String, user: String): Hear =
    if (talk.dismissedBy[chat]?.containsKey(user) == true) Hear.DISMISSED
    else (hearShown[user] ?: presence[user]?.let { Hear.of(it.online, it.hear) } ?: Hear.UNKNOWN).let { shown ->
        if (shown != Hear.OFFLINE && shown != Hear.UNKNOWN) shown else phones[user]?.hear?.takeIf { it.cant } ?: shown
    }

/** [chat]'s people but this phone's user [me]: the contact, or a group's readers. */
fun MessagingState.peopleOf(chat: String, me: String): List<String> =
    Group.idOf(chat)?.let { id -> groups.firstOrNull { it.id == id }?.readers?.map { it.user }?.filter { it != me } } ?: listOf(chat)

/**
 * The live view's inputs from the whole state (refactor step 1): this phone [me] at [now], the pictures arriving
 * through the room ([arriving]), each push's message (a video one says so), each chat's Voice | Video, and its
 * people's "can hear".
 */
fun MessagingState.liveInputs(me: LiveMe, now: Long, arriving: Set<String>): LiveInputs = LiveInputs(
    me = me,
    now = now,
    arriving = arriving,
    clipIsVideo = { chat, clip -> conversations[chat]?.lastOrNull { it.id == clip }?.clip?.video == true },
    pushVideo = { chat -> talkSettings.pushVideoFor(chat) },
    hears = { chat -> peopleOf(chat, me.user).associateWith { hearOf(chat, it) } },
    room = live.pushReadyIn,
    present = if (live.room != null && live.room == live.pushReadyIn) live.present else emptySet(),
    sending = live.sending,
    micReady = talkSettings.keepMicReady,
)

/** The live view of the whole state ([liveInputs]). */
fun MessagingState.liveView(me: LiveMe, now: Long, arriving: Set<String>): LiveView = LiveView.of(talk, liveInputs(me, now, arriving))
