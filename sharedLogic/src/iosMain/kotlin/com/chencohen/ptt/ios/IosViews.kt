package com.chencohen.ptt.ios

import com.chencohen.ptt.talk.TalkList
import com.chencohen.ptt.talk.TalkPhase
import com.chencohen.ptt.talk.live.ChatLive
import com.chencohen.ptt.talk.live.LiveInputs
import com.chencohen.ptt.talk.live.LiveMe
import com.chencohen.ptt.talk.live.hearOf
import com.chencohen.ptt.talk.live.peopleOf
import com.chencohen.ptt.messaging.ByChat
import com.chencohen.ptt.messaging.ChatList
import com.chencohen.ptt.messaging.ChatNames
import com.chencohen.ptt.messaging.ChatListRow
import com.chencohen.ptt.messaging.Contact
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.MessagingState
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.messaging.UserPresence

/**
 * What the SwiftUI screens read out of [MessagingState]. The state's maps hold every chat and every message; read
 * from Swift they would each be copied into a Swift dictionary on every change, so the screens ask here for the one
 * piece they draw, and the choosing and ordering stay in Kotlin (commonMain's ChatList, ChatNames, ByChat: Android's too).
 */
object IosViews {
    /** Chats as the list shows them: the latest text first, then the newest contacts and groups. */
    fun chatRows(state: MessagingState, me: String): List<ChatListRow> = ChatList.rows(state, me)

    /** The groups this user is invited to and hasn't joined: a card each on Chats. */
    fun groupInvitations(state: MessagingState, me: String): List<Group> = ChatList.invitations(state, me)

    /**
     * A chat's last [limit] messages, oldest first. The conversation screen draws these and asks for more when it is
     * scrolled to their top, so a long chat opens as fast as a short one.
     */
    fun messages(state: MessagingState, chat: String, limit: Int): List<TextMessage> = state.conversations[chat].orEmpty().takeLast(limit)

    /** How many messages [chat] has in all. */
    fun messageCount(state: MessagingState, chat: String): Int = state.conversations[chat]?.size ?: 0

    fun contact(state: MessagingState, user: String): Contact? = state.contacts.firstOrNull { it.user == user }

    /** The group of a chat key ("#id") or of an id. */
    fun group(state: MessagingState, chat: String): Group? {
        val id = Group.idOf(chat) ?: chat
        return state.groups.firstOrNull { it.id == id }
    }

    fun isGroup(chat: String): Boolean = Group.idOf(chat) != null

    fun presence(state: MessagingState, user: String): UserPresence? = state.presence[user]

    /** Who is typing in [chat] now: the contact, or a group's members. */
    fun typing(state: MessagingState, chat: String, now: Long): List<String> = ByChat.typing(state.typing, chat, now, isGroup(chat))

    /** Whether [user] has a picture, and its id (it changes when the picture does). */
    fun pictureId(state: MessagingState, user: String): String? = state.pictures[user]

    /** Unread texts in all chats: the app icon's badge. */
    fun unreadTotal(state: MessagingState): Int = state.unread.values.sum()

    /** A name for [user] in a group: the contact's name when they are one, else the user name. */
    fun nameOf(state: MessagingState, user: String): String = ChatNames.user(state, user)

    /**
     * This phone's own push in [chat], for its pill and the Push button: [PUSH_IDLE]; [PUSH_CONNECTING] (pressed, the
     * room not ready: shown without words, never as live); [PUSH_LIVE] (the voice is going out now); [PUSH_REFUSED]
     * (the microphone is someone else's, or the room couldn't be reached). Live only when it really is (2026-11-25,
     * hen: transmit only while the UI shows live, and whenever it shows live really be sending).
     */
    fun push(state: MessagingState, chat: String): Int {
        // Pressed and not let go: the live view's (my push's run, refactor step 2), connecting until the floor is mine,
        // live between two bursts of a run.
        live(state, chat, "").mine?.let { return if (it.phase == TalkPhase.TALKING || (it.phase == null && it.live)) PUSH_LIVE else PUSH_CONNECTING }
        val own = state.talk.own?.takeIf { it.chat == chat } ?: return PUSH_IDLE
        return if (own.phase == TalkPhase.REFUSED) PUSH_REFUSED else PUSH_IDLE
    }

    /**
     * Since when this phone's push in [chat] went live (my push's run, kept through its renewals), or null while it
     * isn't live: the own pill's time counts from there, as Android's (refactor step 7; Swift kept its own `liveSince`
     * from when it first saw the pill live).
     */
    fun pushSince(state: MessagingState, chat: String): Long? =
        live(state, chat, "").mine?.takeIf { it.live && it.since > 0 }?.since

    /** "0:04" since [since] at [now] (ms): the one clock helper's (Elapsed), the same second as Android's. */
    fun clockSince(since: Long, now: Long): String = com.chencohen.ptt.util.Elapsed.since(since, now)

    /** "1:05": a length (a clip, an ended call), to the nearest second (Elapsed.length). */
    fun length(ms: Long): String = com.chencohen.ptt.util.Elapsed.length(ms)

    /** My push in [chat] goes on hands-free (until Stop): Push is Stop sending then. */
    fun handsFree(state: MessagingState, chat: String): Boolean = live(state, chat, "").mine?.handsFree == true

    /** Someone in [chat] can't hear a push now: Push's side target is the red Urgent bell (ChatLive.cantHear). */
    fun cantHear(state: MessagingState, chat: String): Boolean = live(state, chat, "").cantHear.isNotEmpty()

    /** My push in [chat] is urgent: Push red with a bell. */
    fun pushUrgent(state: MessagingState, chat: String): Boolean = live(state, chat, "").mine?.urgent == true

    const val PUSH_IDLE = 0
    const val PUSH_CONNECTING = 1
    const val PUSH_LIVE = 2
    const val PUSH_REFUSED = 3

    /**
     * Who is talking to me in [chat] now (users, in the order they started), without this phone's user [me]: the live
     * view's (refactor step 1: a muted chat's pushes don't count, but an urgent one, as on Android).
     */
    fun talking(state: MessagingState, chat: String, me: String): List<String> =
        live(state, chat, me).talkers.map { it.user }.filter { it != me }.distinct()

    /** [chat]'s live side (ChatLive), for this phone's user [me] (its device isn't needed: its own push is Talk's). */
    @OptIn(kotlin.time.ExperimentalTime::class)
    private fun live(state: MessagingState, chat: String, me: String): ChatLive = ChatLive.of(chat, state.talk, inputs(state, me))

    @OptIn(kotlin.time.ExperimentalTime::class)
    private fun inputs(state: MessagingState, me: String): LiveInputs = LiveInputs(
        LiveMe(me, -1), kotlin.time.Clock.System.now().toEpochMilliseconds(),
        hears = { c -> state.peopleOf(c, me).associateWith { state.hearOf(c, it) } },
        room = state.live.room?.takeIf { !state.live.joining }, present = state.live.present, sending = state.live.sending, micReady = state.talkSettings.keepMicReady,
    )

    /** My own face in my pill while I hold Push (ChatLive.heardMe): [HEARD_NONE], [HEARD_WAITING] (grey dashes), [HEARD_PLAYING] (the solid ring). */
    fun heardFace(state: MessagingState, chat: String, me: String): Int =
        when (live(state, chat, me).heardMe) { null -> HEARD_NONE; com.chencohen.ptt.talk.live.HeardFace.WAITING -> HEARD_WAITING; else -> HEARD_PLAYING }

    /** The burst whose first heard moment gets one short buzz (ChatLive.heardBuzz); null: none. */
    fun heardBuzz(state: MessagingState, chat: String, me: String): String? = live(state, chat, me).heardBuzz

    const val HEARD_NONE = 0
    const val HEARD_WAITING = 1
    const val HEARD_PLAYING = 2

    /** The call end [chat]'s pill shows now (CallEnded), or null; [tapped] is the [HungUp.at] of one already tapped away. */
    fun callEnded(state: MessagingState, chat: String, me: String, now: Long, tapped: Long): com.chencohen.ptt.talk.HungUp? =
        com.chencohen.ptt.talk.live.CallEnded.showing(live(state, chat, me), now, tapped)

    /** Milliseconds until [end]'s pill is over by itself. */
    fun callEndedLeft(end: com.chencohen.ptt.talk.HungUp, now: Long): Long = com.chencohen.ptt.talk.live.CallEnded.left(end, now)

    /** I muted [chat] (Silence, 5 minutes): Push is grey with a crossed microphone. */
    fun silenced(state: MessagingState, chat: String, me: String): Boolean = live(state, chat, me).muted

    private val hangUpList = com.chencohen.ptt.talk.live.HangUps()

    /** The chats on the one Hang up beside Push (HangUps), at [now]; [hangUpsUntil] says when to ask again. */
    fun hangUps(state: MessagingState, me: String, now: Long): List<com.chencohen.ptt.talk.live.HangUp> =
        hangUpList.update(com.chencohen.ptt.talk.live.LiveView.of(state.talk, inputs(state, me)), now)

    /** When a chat held over a renewal's gap leaves the Hang up with nothing else changing; null: none. */
    fun hangUpsUntil(): Long? = hangUpList.until

    /** A tap on the Hang up with [chats]: [HANG_UP_NONE], [HANG_UP_END] (end the first chat) or [HANG_UP_MENU] toggled. */
    fun hangUpTap(chats: List<String>, menuOpen: Boolean): Int = when (val t = com.chencohen.ptt.talk.live.HangUpButton.tap(chats, menuOpen)) {
        is com.chencohen.ptt.talk.live.HangUpButton.Tap.End -> HANG_UP_END
        is com.chencohen.ptt.talk.live.HangUpButton.Tap.Menu -> if (t.open) HANG_UP_MENU else HANG_UP_CLOSE
        else -> HANG_UP_NONE
    }

    const val HANG_UP_NONE = 0
    const val HANG_UP_END = 1
    const val HANG_UP_MENU = 2
    const val HANG_UP_CLOSE = 3

    /** The number on the Hang up with [count] chats (two or more), else 0. */
    fun hangUpBadge(count: Int): Int = com.chencohen.ptt.talk.live.HangUpButton.badge(count) ?: 0

    /** [chat]'s options card (ChatOptions): the switches, the duration, how the button looks. */
    fun chatOptions(state: MessagingState, chat: String, now: Long): com.chencohen.ptt.messaging.ChatOptionsView =
        com.chencohen.ptt.messaging.ChatOptions.view(state.talkSettings, chat, now)

    /** [user]'s shared battery, as their page shows it; null: none. */
    fun battery(state: MessagingState, user: String): com.chencohen.ptt.messaging.PeerBattery? = state.battery[user]

    /** [chat]'s battery as the header shows it (always with its switch on, else while low); null: none. */
    fun headerBattery(state: MessagingState, chat: String, now: Long): com.chencohen.ptt.messaging.PeerBattery? =
        state.talkSettings.headerBattery(chat, state.battery[chat], now)

    /** Their battery while low (the badge on their face in the pill); null: not low or not shared. */
    fun lowBattery(state: MessagingState, user: String, now: Long): com.chencohen.ptt.messaging.PeerBattery? =
        state.battery[user]?.takeIf { it.low(now) }

    /** [settings] with battery switch [which] (0 share, 1 header, 2 save) of [user] on or off. */
    fun withBatterySwitch(settings: TalkSettings, user: String, which: Int, on: Boolean): TalkSettings = when (which) {
        0 -> settings.copy(batteryShare = if (on) settings.batteryShare + user else settings.batteryShare - user)
        1 -> settings.copy(batteryHeader = if (on) settings.batteryHeader + user else settings.batteryHeader - user)
        else -> settings.copy(saveBatteryOff = if (on) settings.saveBatteryOff - user else settings.saveBatteryOff + user)
    }

    /**
     * Push before it is pressed in [chat] (ChatLive.pushRing, 2026-11-30, hen): grey dashes out of the room, the red
     * grown over them in it, grey with a bell while someone can't hear.
     */
    fun pushRing(state: MessagingState, chat: String): com.chencohen.ptt.talk.live.PushRing = live(state, chat, "").pushRing

    /** This phone is in [chat]'s live room (the header's ring), or joining it. */
    fun inRoom(state: MessagingState, chat: String): Boolean = state.live.room == chat && !state.live.joining

    /** [settings] with Live typing [on] (Swift has no copy with one changed field). */
    fun withLiveTyping(settings: TalkSettings, on: Boolean): TalkSettings = settings.copy(liveTyping = on)

    /**
     * Home's list as the Talk screen orders it (TalkList): every chat, the latest first, whose name has [query] in it
     * ([nameOf]: the row's name, as Swift writes it). No chats are pinned any more (2026-12-04, hen).
     */
    fun talkRows(state: MessagingState, me: String, query: String, nameOf: (ChatListRow) -> String): List<ChatListRow> {
        val rows = ChatList.rows(state, me)
        val byChat = rows.associateBy { it.chat }
        return TalkList.rows(rows.map { it.chat }, null, query) { c -> byChat[c]?.let(nameOf).orEmpty() }.mapNotNull { byChat[it] }
    }

    /** A missed call of theirs is the row's last message: its line in red. */
    fun missedCall(row: ChatListRow): Boolean = TalkList.missedCall(row.last)
}
