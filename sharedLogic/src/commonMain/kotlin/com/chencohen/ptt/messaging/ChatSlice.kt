package com.chencohen.ptt.messaging

import com.chencohen.ptt.calls.CallUi
import com.chencohen.ptt.talk.Hear
import com.chencohen.ptt.talk.live.hearOf
import com.chencohen.ptt.talk.NowPlaying
import com.chencohen.ptt.talk.TalkUiState

/**
 * What one chat's screen reads of [MessagingState], and nothing else (2026-11-29, hen: "I think it's architecture"):
 * the chat's own messages (the very list the state holds), its contact or group, who is typing, writing live, viewing
 * and waiting in it, its people's presence, the talk that concerns it, and its own settings. The screen was given the
 * whole state, so anything anywhere (another contact's presence, another chat's message, each step of a clip playing)
 * built the open chat again. Two slices of states that differ only outside the chat are equal.
 */
data class ChatSlice(
    val chat: String,
    val contact: Contact?,
    val group: Group?,
    /** The chat's messages, oldest first: the state's own list, not a copy. */
    val messages: List<TextMessage>,
    /** [MessagingState.typing]'s entries of this chat, by its keys there (the chat, or "chat/who" in a group). */
    val typing: Map<String, Long>,
    /** [MessagingState.drafts]' entries of this chat, by the same keys. */
    val drafts: Map<String, Draft>,
    /** The contact's presence (one to one). */
    val presence: UserPresence?,
    /** A group's readers' presence, by user (one to one: none, [presence] says it). */
    val presences: Map<String, UserPresence>,
    /** Whether each of the chat's people can hear a push now, as shown (hearShown, else their presence). */
    val hears: Map<String, Hear>,
    /** The live edits of this chat's messages, by message id. */
    val liveEdits: Map<String, LiveEdit>,
    /** [MessagingState.viewing]'s and [MessagingState.liveWaiting]'s entries of this chat, by their keys there. */
    val viewing: Map<String, Long>,
    val liveWaiting: Map<String, Long>,
    /** A call in this chat's talk room with this phone's camera on. */
    val roomCallCamera: Boolean,
    /** The call on this phone when it is this chat's; null otherwise. */
    val call: CallUi?,
    /** A call of Calls' is going on, ringing too (any chat): it has the camera (CallStage.going). */
    val anyCall: Boolean,
    /** What the writing bubble answers here now. */
    val replying: ReplyRef?,
    /**
     * The talk state as this chat needs it: the whole [TalkUiState], with what is by chat cut to this chat (its talkers,
     * hands-free, call time, hang-up, mute), what plays (which clip, never how far: [NowPlaying.playedMs] and behindMs
     * are 0 here; a row that shows them reads the state's own), no queue, a call suggested here, and what the listeners
     * said of this phone's push here. Anything else comes through whole.
     */
    val talk: TalkUiState,
    /** The names of the users [talk] names (who talks here, who this phone's push is busy with), where a contact has one. */
    val talkNames: Map<String, String>,
    /** The chat's colours as shown (TalkSettings.colorsOf) and its own brightness (brightOf). */
    val colors: Pair<Int, Int>,
    val bright: List<Int>?,
    /** A group's other members' colours (TalkSettings.memberHues). */
    val memberHues: Map<String, Int>,
    /**
     * In a group, how this phone names the people in it (their contacts' [Contact.name]: the name this user gave them,
     * else their own; by user), for the name over their messages (2026-12-04, hen: "in group chat, i need to see the
     * names that i set for each contact"). Someone who isn't a contact here, or is named by their user name, isn't in
     * it: the screens show the user name.
     */
    val memberNames: Map<String, String>,
    val pushVideo: Boolean,
    val direction: Int,
    /** Push-to-talk kept here as messages: voice bursts, video bursts. */
    val keepVoice: Boolean,
    val keepVideo: Boolean,
    /** Both live becomes a call by itself here. */
    val autoCall: Boolean,
    /** Who here saves battery, and who connected whom all the same ([BatterySaver]). */
    val saving: ChatSaving = ChatSaving.NONE,
    /** My message here that a photo series can still add to; null: none. */
    val growing: String? = null,
    /** My messages here with a photo that joined them and hasn't gone yet: dashed, as one on its way. */
    val joining: Set<String> = emptySet(),
    /** Their messages here that more photos are being taken for now. */
    val photosComing: Set<String> = emptySet(),
) {
    val isGroup: Boolean get() = Group.idOf(chat) != null

    /**
     * Whether my pictures [id], sent before their caption, still wait for it here: false once it was sent, or they went
     * alone (the app went to the back with the box empty, Messaging.stop), so the caption box goes.
     */
    fun captionWaits(id: String): Boolean = messages.lastOrNull { it.id == id }?.let { it.outgoing && it.media?.quiet == true } == true

    /** Whether [clip]'s burst stays here as a message (TalkSettings.keeps). */
    fun keeps(clip: Clip): Boolean = clip.kind == ClipKind.VOICE || clip.keptBlobs.isNotEmpty() || clip.text != null || (if (clip.video) keepVideo else keepVoice)
}

/**
 * Cuts [chat]'s [ChatSlice] out of each state, for this phone's user [me]. While nothing of the chat changed it hands
 * back the same slice (the very instance), so whoever watches it has nothing to do; what comes only from the settings
 * is worked out again only when the settings (or the group's members) changed. One per open chat; not shared between
 * threads.
 */
class ChatSlicer(private val chat: String, private val me: String) {
    private val groupId = Group.idOf(chat)
    private val prefix = "$chat/"
    private var last: ChatSlice? = null
    private var lookOf: TalkSettings? = null
    private var lookMembers: List<String> = emptyList()
    private var look: Look? = null

    private class Look(
        val colors: Pair<Int, Int>, val bright: List<Int>?, val memberHues: Map<String, Int>, val pushVideo: Boolean, val direction: Int,
        val keepVoice: Boolean, val keepVideo: Boolean, val autoCall: Boolean,
    )

    private fun <V> mine(all: Map<String, V>): Map<String, V> = when {
        all.isEmpty() -> emptyMap()
        groupId != null -> all.filterKeys { it.startsWith(prefix) }
        else -> all[chat]?.let { mapOf(chat to it) } ?: emptyMap()
    }

    /** [all]'s entry for this chat itself (talk's maps are by chat, a group's too). */
    private fun <V> only(all: Map<String, V>): Map<String, V> = all[chat]?.let { mapOf(chat to it) } ?: emptyMap()

    /** Which clip plays, never how far ([ChatSlice.talk]). */
    private fun stillPlaying(p: NowPlaying): NowPlaying = if (p.playedMs == 0L && p.behindMs == 0L) p else p.copy(playedMs = 0, behindMs = 0)

    fun of(state: MessagingState): ChatSlice {
        val group = groupId?.let { id -> state.groups.firstOrNull { it.id == id } }
        val contact = if (groupId == null) state.contacts.firstOrNull { it.user == chat } else null
        val messages = state.conversations[chat].orEmpty()
        val readers = group?.readers?.map { it.user }.orEmpty()
        val others = readers.filter { it != me }
        val settings = state.talkSettings
        val look = look?.takeIf { lookOf === settings && lookMembers == others } ?: Look(
            colors = settings.colorsOf(chat),
            bright = settings.brightOf(chat),
            memberHues = if (group != null) settings.memberHues(chat, readers, me) - me else emptyMap(),
            pushVideo = settings.pushVideoFor(chat),
            direction = settings.directionOf(chat),
            keepVoice = chat in settings.keepVoice,
            keepVideo = chat in settings.keepVideo,
            autoCall = chat in settings.bothLiveCall,
        ).also {
            this.look = it
            lookOf = settings
            lookMembers = others
        }
        val people = if (groupId != null) readers else listOf(chat)
        val talk = state.talk
        val own = talk.own
        val named = talk.talking[chat].orEmpty().map { it.user } + listOfNotNull(own?.takeIf { it.chat == chat }?.busyWith)
        val liveEdits = if (state.liveEdits.isEmpty()) emptyMap() else {
            val ids = messages.mapTo(HashSet()) { it.id }
            state.liveEdits.filterKeys { it in ids }
        }
        val next = ChatSlice(
            chat = chat,
            contact = contact,
            group = group,
            messages = messages,
            typing = mine(state.typing),
            drafts = mine(state.drafts),
            presence = if (groupId == null) state.presence[chat] else null,
            presences = if (groupId == null) emptyMap() else state.presence.filterKeys { it in readers },
            // Dismissed my pushes here (2026-11-29, hen): shown as not hearing, whatever their phone says.
            hears = people.associateWith { u -> state.hearOf(chat, u) },
            liveEdits = liveEdits,
            viewing = mine(state.viewing),
            liveWaiting = mine(state.liveWaiting),
            roomCallCamera = state.talk.roomCall?.takeIf { it.chat == chat }?.camera == true,
            call = state.call?.takeIf { it.chat == chat },
            // Calls' call only: a call in a talk room keeps the talk camera (roomCallCamera).
            anyCall = com.chencohen.ptt.calls.CallStage.of(state.call, null).going,
            replying = state.replying[chat],
            // The whole talk state, narrowed only where it is by chat or changes on its own (2026-11-30, refactor step 0):
            // a field added to TalkUiState comes through as it is, so the chat can't be handed a copy without it again.
            talk = talk.copy(
                talking = only(talk.talking),
                myHandsFreeSince = only(talk.myHandsFreeSince),
                runs = only(talk.runs),
                callSince = only(talk.callSince),
                roomCall = talk.roomCall?.takeIf { it.chat == chat },
                hungUp = only(talk.hungUp),
                stoppedAt = only(talk.stoppedAt),
                playing = talk.playing?.let(::stillPlaying),
                alsoPlaying = talk.alsoPlaying.map(::stillPlaying),
                queued = emptyList(),
                suggestCall = talk.suggestCall?.takeIf { it == chat },
                heard = own?.takeIf { it.chat == chat }?.let { o -> talk.heard[o.clip]?.let { mapOf(o.clip to it) } } ?: emptyMap(),
                dismissed = only(talk.dismissed),
                dismissedBy = only(talk.dismissedBy),
            ),
            talkNames = if (named.isEmpty()) emptyMap() else named.mapNotNull { u -> state.contacts.firstOrNull { it.user == u }?.let { u to it.name } }.toMap(),
            colors = look.colors,
            bright = look.bright,
            memberHues = look.memberHues,
            memberNames = if (groupId == null) emptyMap() else state.contacts.mapNotNull { c -> c.name.takeIf { it.isNotBlank() && it != c.user }?.let { c.user to it } }.toMap(),
            pushVideo = look.pushVideo,
            direction = look.direction,
            keepVoice = look.keepVoice,
            keepVideo = look.keepVideo,
            autoCall = look.autoCall,
            saving = state.saver.of(chat, if (groupId == null) people else others),
            growing = state.growing[chat],
            joining = if (state.joining.isEmpty()) emptySet() else messages.mapNotNullTo(HashSet()) { m -> m.id.takeIf { it in state.joining } },
            photosComing = if (state.photosComing.isEmpty()) emptySet() else messages.mapNotNullTo(HashSet()) { m -> m.id.takeIf { it in state.photosComing } },
        )
        val was = last
        if (was != null && was == next) return was
        last = next
        return next
    }
}
