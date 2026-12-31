package com.chencohen.ptt.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.ChatSlicer
import com.chencohen.ptt.messaging.ContactResult
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.MessagingController
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.talk.live.hearOf
import com.chencohen.ptt.ui.contacts.ConversationActions
import com.chencohen.ptt.ui.contacts.ConversationHeader
import com.chencohen.ptt.ui.contacts.ConversationScreen
import com.chencohen.ptt.ui.contacts.GroupChat
import com.chencohen.ptt.ui.contacts.onTouched
import com.chencohen.ptt.ui.style.Messages
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** What a chat's screen asks of home, as home is at the moment it asks ([ChatHost] hands them on). */
internal class ChatHostCalls(
    val push: (String) -> Unit,
    val leaveChat: () -> Unit,
    /** Pictures picked for a chat, and shots taken for it. */
    val shareIn: (chat: String, uris: List<String>) -> Unit,
    val sendShared: (chat: String, uris: List<String>) -> Unit,
    val cropDraft: (chat: String, messageId: String, itemId: String) -> Unit,
    val call: (chat: String, video: Boolean) -> Unit,
    val callPermissions: (video: Boolean, then: (video: Boolean) -> Unit) -> Unit,
    val playKept: (TextMessage) -> Unit,
    val onTalkSettings: (TalkSettings) -> Unit,
    val pressOrUnlock: (String) -> Unit,
)

/**
 * Home, as a chat's screen holds it (2026-11-29, hen: "I think it's architecture"): one instance for as long as home
 * lives, so a chat given it isn't built again because home was. Its calls reach home as it is when they are made.
 */
internal class ChatHost(
    private val calls: State<ChatHostCalls>,
    val messages: Messages,
    /** Pictures picked for a chat, not sent yet; and those sent before their caption (the message it is written for). */
    val mediaDrafts: SnapshotStateMap<String, List<TextMessage>>,
    val mediaCaptions: SnapshotStateMap<String, String>,
    /** Pictures and videos shared to a chat being read into its draft, shown at once (2026-12-11). */
    val mediaPreparing: SnapshotStateMap<String, com.chencohen.ptt.ui.media.MediaPreparing>,
    val uploads: State<Map<String, Float>>,
    val transfers: State<Map<String, Float>>,
    val encoding: State<Map<String, Float>>,
) {
    /** Home's calls now. Asked for when a call is made, never while a screen is built. */
    val now: ChatHostCalls get() = calls.value
}

/** [value], as the very instance given last time while it stays equal: what is handed down then doesn't count as new. */
@Composable
private fun <T> same(value: T): T {
    val held = remember { arrayOfNulls<Any?>(1) }
    if (held[0] != value) held[0] = value
    @Suppress("UNCHECKED_CAST")
    return held[0] as T
}

/**
 * A chat's own screen: the chat page, and the Talk tab's stage (2026-11-26, hen) with its faces row as [header].
 *
 * It reads its chat's slice of the messaging state and nothing else (2026-11-29, hen: "I think it's architecture";
 * the scroll was janky because home read the whole state and built the open chat again at anything anywhere: another
 * contact's presence, another chat's message, each step of a clip playing). What it hands the screen keeps its
 * instance while it stays the same (the actions and the live side are made once per chat, their calls reaching home as
 * it is then), so the screen and its rows have nothing to do unless something of theirs changed.
 */
@Composable
internal fun ChatRoute(
    chat: String,
    /** This phone's user ("" before it is known). */
    me: String,
    messaging: MessagingController,
    host: ChatHost,
    header: (@Composable () -> Unit)?,
    stage: (@Composable (live: Boolean, overlay: @Composable () -> Unit) -> Unit)?,
    pushTo: String?,
    writeHint: String?,
    writeOpens: (() -> Unit)?,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val slicer = remember(messaging, chat, me) { ChatSlicer(chat, me) }
    val first = remember(slicer) { slicer.of(messaging.currentState) }
    val slice by remember(slicer) { messaging.state.map { slicer.of(it) }.distinctUntilChanged() }.collectAsStateWithLifecycle(first)
    // The slice as it is when a call is made (a setting just changed is in it).
    val sliceNow = rememberUpdatedState(slice)
    // A clip playing, with how far it got: read only where it is drawn (a clip's own row), never by the screen.
    val playing = remember(messaging) { messaging.state.map { it.talk.playing }.distinctUntilChanged() }.collectAsStateWithLifecycle(messaging.currentState.talk.playing)
    val isGroup = Group.idOf(chat) != null
    val group = slice.group
    val contact = slice.contact
    // The composer's + (2026-11-28, hen): what is picked is shared here.
    val writable = if (isGroup) group != null && !group.gone && group.isReader(me) else contact?.let { it.paired && !it.blocked && !it.awaitsApproval } == true
    val attachPicker = com.chencohen.ptt.ui.media.rememberMediaPicker(places = { messaging.currentState.talkSettings.sendPlaces }) { uris -> host.now.shareIn(chat, uris.map { it.toString() }) }
    val camera = com.chencohen.ptt.ui.media.rememberCamera { uri ->
        val shots = listOf(uri.toString())
        // Shown at once, while its previews are made.
        host.mediaPreparing[chat] = com.chencohen.ptt.ui.media.MediaPreparing(shots)
        // Mine to read again whenever; but its place is only taken out in a copy.
        if (messaging.currentState.talkSettings.sendPlaces) host.now.sendShared(chat, shots) else host.now.shareIn(chat, shots)
    }
    // "typing…" ends by itself when its time is up.
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    val typingUntil = if (isGroup) slice.typing.values.maxOrNull() else slice.typing[chat]
    LaunchedEffect(typingUntil) {
        now = System.currentTimeMillis()
        if (typingUntil != null && typingUntil > now) {
            delay(typingUntil - now)
            now = System.currentTimeMillis()
        }
    }
    // Who has the chat in view, and who waits live, is each until a time: looked at again when the nearest is up
    // (it was looked at whenever home was built again, which was all the time).
    var lookedAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(slice.viewing, slice.liveWaiting) {
        while (true) {
            lookedAt = System.currentTimeMillis()
            val next = (slice.viewing.values + slice.liveWaiting.values).filter { it > lookedAt }.minOrNull() ?: break
            delay(next - lookedAt + 1)
        }
    }
    val viewing = same(viewingIn(slice.viewing, chat, lookedAt, isGroup))
    val liveWaiting = same(viewingIn(slice.liveWaiting, chat, lookedAt, isGroup))
    val chatName = if (isGroup) group?.name?.ifBlank { null } ?: resources.getString(R.string.group_unnamed) else contact?.name ?: chat
    val chatNameNow = rememberUpdatedState(chatName)
    val keepVoice = slice.keepVoice
    val keepVideo = slice.keepVideo
    val live = remember(chat, host, keepVoice, keepVideo, liveWaiting, slice.autoCall, slice.anyCall, slice.roomCallCamera) {
        com.chencohen.ptt.ui.contacts.ChatLive(
            keepVoice = keepVoice,
            keepVideo = keepVideo,
            liveWaiting = liveWaiting,
            autoCall = slice.autoCall,
            roomCallCamera = slice.roomCallCamera,
            anyCall = slice.anyCall,
        )
    }
    val groupChat = if (!isGroup) null else {
        val typers = slice.typing.filterValues { it > now }.keys.map { it.substringAfter('/') }
        same(
            GroupChat(
                name = chatName,
                members = group?.readers?.map { it.user }?.filter { it != me }.orEmpty(),
                people = group?.let { com.chencohen.ptt.messaging.GroupRing.people(it) }.orEmpty(),
                picture = group?.picture,
                line = when {
                    typers.isNotEmpty() -> com.chencohen.ptt.Gendered.stringFor(context, R.string.group_typing, typers, typers.joinToString(", "))
                    else -> resources.getQuantityString(R.plurals.group_members, group?.readers?.size ?: 0, group?.readers?.size ?: 0)
                },
                note = when {
                    group == null -> resources.getString(R.string.group_missing)
                    group.gone -> resources.getString(R.string.group_gone)
                    group.isInvitation(me) -> resources.getString(R.string.group_invitation_note)
                    !group.isReader(me) -> resources.getString(R.string.group_waiting_owner)
                    else -> null
                },
            ),
        )
    }
    // Pictures picked here, not sent yet, and the caption being written for pictures already sent.
    val mediaDraft = host.mediaDrafts[chat]?.let { drafts ->
        remember(drafts) {
            com.chencohen.ptt.ui.media.MediaDraft(
                drafts,
                send = { caption, removed, texts, choices ->
                    host.mediaDrafts.remove(chat)
                    messaging.sendDraft(drafts, caption, removed, texts, choices)
                },
                drop = {
                    host.mediaDrafts.remove(chat)
                    messaging.dropDraft(drafts)
                },
                crop = { m, i -> host.now.cropDraft(chat, m, i) },
            )
        }
    }
    val mediaCaption = host.mediaCaptions[chat]?.takeIf { slice.captionWaits(it) }?.let { id ->
        remember(id) {
            com.chencohen.ptt.ui.media.MediaCaption(
                id,
                live = { text, s, e -> messaging.editLive(id, text, s, e) },
                commit = { caption ->
                    host.mediaCaptions.remove(chat)
                    messaging.commitCaption(id, caption)
                },
                abort = {
                    host.mediaCaptions.remove(chat)
                    messaging.deleteMessages(listOf(id), true)
                },
            )
        }
    }
    // Made once for the chat; again only when what it carries besides its calls changed (what the writing bubble
    // answers, pictures waiting in it, whether one can write here). It was made anew each time home was built, so
    // every row, given it, counted as changed.
    val mediaPreparing = host.mediaPreparing[chat]
    val actions = remember(chat, host, messaging, context, resources, slice.replying, mediaDraft, mediaCaption, mediaPreparing, writable, attachPicker, camera) {
        ConversationActions(
            back = { host.now.leaveChat() },
            keepFaceGift = { id -> com.chencohen.ptt.keepFaceGift(context, id) },
            openMyPicture = { host.now.push("picture") },
            openContact = { Group.idOf(chat)?.let { host.now.push("group/$it") } ?: host.now.push("contact/$chat") },
            openSafetyNumber = { host.now.push("safety/$chat") },
            acceptKeyChange = { messaging.acceptKeyChange(chat) },
            shareApproveLink = {
                messaging.approveLink { link ->
                    if (link == null) return@approveLink
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(android.content.Intent.EXTRA_TEXT, resources.getString(com.chencohen.ptt.R.string.approve_message, link))
                    context.startActivity(android.content.Intent.createChooser(send, resources.getString(com.chencohen.ptt.R.string.chat_approval_action)))
                }
            },
            sendFace = { code, fallback -> com.chencohen.ptt.sendFace(context, chat, code, fallback) },
            react = { id, code -> com.chencohen.ptt.react(context, id, code) },
            replyTo = { id, item -> com.chencohen.ptt.replyTo(context, chat, id, item) },
            replying = slice.replying,
            foldReplies = { id, item, folded -> com.chencohen.ptt.foldReplies(context, id, item, folded) },
            send = { body ->
                messaging.sendText(chat, body) { result ->
                    if (result is ContactResult.Failed) host.messages.post(resources.getString(R.string.contact_failed, result.message))
                }
            },
            sendReply = { body, id, item ->
                messaging.sendReply(chat, body, id, item) { result ->
                    if (result is ContactResult.Failed) host.messages.post(resources.getString(R.string.contact_failed, result.message))
                }
            },
            retry = messaging::retry,
            typing = { messaging.typing(chat, it) },
            openPrivate = {
                com.chencohen.ptt.ui.contacts.askToOpenPrivate(
                    context, opened = { messaging.openPrivate(chat) },
                    noLock = { host.messages.post(resources.getString(R.string.chat_private_no_lock)) },
                )
            },
            coverPrivate = { messaging.coverPrivate(chat) },
            draft = { text, s, e -> 
                if (text.isEmpty()) messaging.draftDone(chat) else {
                    messaging.touchPrivate(chat)
                    messaging.draft(chat, text, s, e)
                }
            },
            playClip = messaging::playClip,
            playClipFrom = messaging::playClipFrom,
            saveClip = { id -> saveBurst(context, id, sliceNow.value.contact?.name ?: chat, host.messages) },
            stopClip = messaging::stopPlaying,
            // The chat's microphone is push-to-talk (2026-11-22, hen), not a voice message.
            // My push (refactor step 2): events to the shared store; the chat's push is voice, video only by the lock.
            startVoice = { host.now.pressOrUnlock(chat) },
            startVoiceMessage = { messaging.startVoice(chat) },
            markUrgent = { messaging.markUrgent() },
            finishVoice = { messaging.releaseTalk(it) },
            lockPush = { kind -> messaging.lockTalk(kind) },
            stopPush = { messaging.stopTalk(chat) },
            micDenied = { host.messages.post(resources.getString(R.string.talk_mic_denied)) },
            call = { video -> host.now.call(chat, video) },
            sendLiveWaiting = { waiting -> messaging.sendLiveWaiting(chat, waiting) },
            hangUps = com.chencohen.ptt.hangUpLookFlow(context),
            hangUp = { if (!com.chencohen.ptt.endPretended(it)) messaging.endCall(it) },
            silence = { on -> com.chencohen.ptt.silence(context, chat, on) },
            floatingAllowed = { com.chencohen.ptt.TalkBubble.allowed(context) },
            callInChat = {
                // In the talk room already: it becomes the call at once. Without a room to turn, a
                // short word, never a ringing call (2026-11-25, hen: "it's calling the recipient
                // instead of opening the call seamlessly").
                messaging.startRoomCall(chat, video = messaging.currentState.talk.runs[chat]?.video == true) {
                    host.messages.post(resources.getString(R.string.talk_call_no_room))
                }
            },
            shareCall = { file -> com.chencohen.ptt.ui.calls.shareCall(context, file) },
            playKept = { host.now.playKept(it) },
            edit = { id, body -> messaging.editText(id, body) },
            editLive = { id, text, s, e -> messaging.editLive(id, text, s, e) },
            delete = { ids, everyone -> messaging.deleteMessages(ids, everyone) },
            undoDelete = { ids, item -> messaging.undoDelete(ids, item) },
            deleteNow = { ids, item -> messaging.deleteNow(ids, item) },
            mediaPreview = { id, item -> messaging.mediaPreview(id, item) },
            mediaClip = com.chencohen.ptt.ui.media.ClipAccess(fetch = { id, item -> messaging.fetchClip(id, item) }, stream = messaging::streamClip, film = messaging::watchFilm, name = { com.chencohen.ptt.messaging.ChatNames.user(messaging.currentState, it) }),
            mediaText = { id, item, text -> messaging.setMediaText(id, item, text) },
            mediaRemove = { id, item -> messaging.removeMediaItem(id, item) },
            mediaFirst = { id, item ->
                messaging.showFirst(id, item) { done -> host.messages.post(resources.getString(if (done) R.string.media_first_done else R.string.media_first_failed)) }
            },
            mediaGroups = { id, wanted ->
                messaging.groupPictures(id, wanted) { done -> host.messages.post(resources.getString(if (done) R.string.media_groups_done else R.string.media_groups_failed)) }
            },
            openMedia = { id, item -> host.now.push("view/$id/$item") },
            mediaDraft = mediaDraft,
            mediaCaption = mediaCaption,
            mediaPreparing = mediaPreparing,
            uploads = host.uploads,
            transfers = host.transfers,
            encoding = host.encoding,
            attach = if (writable) attachPicker else null,
            camera = if (writable) camera else null,
            film = if (!writable) null else ({ words ->
                val now = messaging.currentState
                com.chencohen.ptt.ui.film.FilmActivity.open(context, chat, Group.idOf(chat)?.let { id -> now.groups.firstOrNull { it.id == id }?.name } ?: com.chencohen.ptt.messaging.ChatNames.user(now, chat), words)
            }),
            series = if (!writable) null else ({ words, adds ->
                val now = messaging.currentState
                com.chencohen.ptt.ui.film.SeriesActivity.open(context, chat, Group.idOf(chat)?.let { id -> now.groups.firstOrNull { it.id == id }?.name } ?: com.chencohen.ptt.messaging.ChatNames.user(now, chat), words, adds)
            }),
        )
    }
    // Who can hear in this chat, from its own people (the slice: the shared MessagingState.hearOf, a mute of theirs on
    // my pushes here as Dismissed); anyone else by the same rule. On the Talk tab, its faces row shows other chats'
    // people, so for them home's answer stays.
    val hears = same(slice.hears)
    val hearOf = remember(hears, messaging, chat) {
        { u: String -> hears[u] ?: messaging.currentState.hearOf(chat, u) }
    }
    val homeHear = com.chencohen.ptt.ui.talk.LocalHear.current
    val tabHear = remember(hears, homeHear) { { u: String -> hears[u] ?: homeHear(u) } }
    // The Talk tab's own parts and what its writing bubble opens, as they are now, behind ones that stay.
    val headerNow = rememberUpdatedState(header)
    val stageNow = rememberUpdatedState(stage)
    val writeOpensNow = rememberUpdatedState(writeOpens)
    val steadyHeader: (@Composable () -> Unit)? = if (header == null) null else remember { { headerNow.value?.invoke() } }
    val steadyStage: (@Composable (Boolean, @Composable () -> Unit) -> Unit)? = if (stage == null) null else remember { { live, overlay -> stageNow.value?.invoke(live, overlay) } }
    val steadyWriteOpens: (() -> Unit)? = if (writeOpens == null) null else remember { { writeOpensNow.value?.invoke(); Unit } }
    val talkNames = slice.talkNames
    val warmCamera = remember(messaging) { { chat: String? -> messaging.warmCamera(chat) } }
    val hear = if (header == null) hearOf else tabHear
    // Who dismissed my pushes here, until when (2026-11-29, hen): the header and the chip count it down.
    val dismissedBy = same(slice.talk.dismissedBy[chat].orEmpty())
    val dismissedUntil = remember(dismissedBy) { { u: String -> dismissedBy[u] } }
    // The other chats I still hear, as small pills in this chat's live row (2026-11-30, hen, "C as drawn"; shared:
    // OtherChatPills.inChat): only a change of them builds anything again.
    val otherPills by remember(messaging, chat) {
        messaging.state.map { com.chencohen.ptt.talk.live.OtherChatPills.inChat(com.chencohen.ptt.liveView(context, it), chat) }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(emptyList())
    val unnamed = resources.getString(R.string.group_unnamed)
    val others = remember(otherPills) {
        val state = messaging.currentState
        com.chencohen.ptt.ui.contacts.OtherChats(
            otherPills,
            otherPills.associate { p ->
                p.chat to (Group.idOf(p.chat)?.let { id -> state.groups.firstOrNull { it.id == id }?.name?.ifBlank { null } ?: unnamed }
                    ?: state.contacts.firstOrNull { it.user == p.chat }?.name ?: p.chat)
            },
        ) { other -> host.now.push("chat/$other") }
    }
    // Their shared battery when it is low (2026-11-30, hen): the header's line and the pill's badge. Looked at again
    // each minute, so a low that grew old goes.
    val batteries by remember(messaging) { messaging.state.map { it.battery }.distinctUntilChanged() }.collectAsStateWithLifecycle(emptyMap())
    val batterySettings by remember(messaging) { messaging.state.map { it.talkSettings }.distinctUntilChanged() }.collectAsStateWithLifecycle(remember(messaging) { messaging.state.value.talkSettings })
    var minute by remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000)
            minute = System.currentTimeMillis()
        }
    }
    val lowBattery = remember(batteries, minute) { { u: String -> batteries[u]?.takeIf { it.low(System.currentTimeMillis()) } } }
    // Their Talk volume, told as I entered their chat (PeerVolume.kt; 2026-12-13, hen), while fresh.
    val volumes by remember(messaging) { messaging.state.map { it.volume }.distinctUntilChanged() }.collectAsStateWithLifecycle(emptyMap())
    val headerVolume = remember(volumes, minute) { { u: String -> volumes[u]?.takeIf { it.fresh(System.currentTimeMillis()) } } }
    // How their phone would play my push, told as I opened their chat (PeerPhone.kt; 2026-12-31, hen).
    val phones by remember(messaging) { messaging.state.map { it.phones }.distinctUntilChanged() }.collectAsStateWithLifecycle(emptyMap())
    val peerPhone = remember(phones) { { u: String -> phones[u] } }
    val headerBattery = remember(batteries, batterySettings, minute) { { u: String -> batterySettings.headerBattery(u, batteries[u], System.currentTimeMillis()) } }
    // Home or driving as they share it (2026-12-05, hen), looked at again each minute so a Driving that never ended fades.
    val statuses by remember(messaging) { messaging.state.map { it.status }.distinctUntilChanged() }.collectAsStateWithLifecycle(emptyMap())
    val peerStatus = remember(statuses, minute) { { u: String -> com.chencohen.ptt.messaging.StatusRules.shown(statuses[u], System.currentTimeMillis()) } }
    // A group's header faces (2026-12-06, hen): what each member shares with me in our own chat, unless the group's
    // "Battery and status on faces" is off.
    val groupFaces = batterySettings.groupFaces(chat)
    val faceBattery = remember(batteries, batterySettings, minute) { { u: String -> batterySettings.faceBattery(chat, batteries[u], System.currentTimeMillis()) } }
    val faceStatus = remember(peerStatus, groupFaces) { { u: String -> if (groupFaces) peerStatus(u) else null } }
    // The chat's options drawer and button (2026-12-01, hen; 2026-12-02, Fable's menu), on the Talk screen too
    // (2026-12-23, hen: "make the bottom like the chat screen"); not in the floating chat. What is on ends by itself (Quiet's hour, the silence): looked at again the moment it does.
    var toneNow by remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    val voiceUntil = slice.talk.dismissed[chat] ?: 0L
    // Until when what I send arrives without sound (2026-12-16, hen chose C; ChatBeeps.quietUntil), and Sound for the next message.
    val busyUntil = remember(slice.messages, toneNow) { com.chencohen.ptt.messaging.ChatBeeps.quietUntil(slice.messages, toneNow) }
    val soundNext by remember(messaging, chat) { messaging.state.map { chat in it.soundNext }.distinctUntilChanged() }.collectAsStateWithLifecycle(false)
    val nextEnd = listOfNotNull(
        busyUntil,
        com.chencohen.ptt.messaging.ChatTones.endsAt(batterySettings.tones, chat, toneNow),
        com.chencohen.ptt.messaging.PrivateMessages.active(batterySettings.privates, chat, toneNow)?.until?.takeIf { it > 0 },
        voiceUntil.takeIf { it > toneNow },
        batterySettings.silencedMessages[chat]?.takeIf { it > toneNow },
    ).minOrNull()
    LaunchedEffect(nextEnd) {
        if (nextEnd != null) {
            kotlinx.coroutines.delay((nextEnd - System.currentTimeMillis()).coerceAtLeast(0) + 200)
            toneNow = System.currentTimeMillis()
        }
    }
    // Its private messages, opened by the phone's unlock (2026-12-22, hen): covered again as the chat is left, and a minute
    // after the last touch (writing counts). The app going to the back covers them too (Messaging.stop).
    val privateOpen by remember(messaging, chat) { messaging.state.map { chat in it.privateOpen }.distinctUntilChanged() }.collectAsStateWithLifecycle(false)
    androidx.compose.runtime.DisposableEffect(messaging, chat) { onDispose { messaging.coverPrivate(chat) } }
    val optionsName = groupChat?.name ?: contact?.name ?: chat
    // Who's with me? (Together.kt, 2026-12-10, hen): this chat's people I may be next to, those I am, and the note.
    // Only in a group: a one-to-one chat plays as always, so it has no row and no note (2026-12-12, hen).
    val togetherAll by remember(messaging) { messaging.state.map { it.together }.distinctUntilChanged() }.collectAsStateWithLifecycle(emptyMap())
    val togetherNote by remember(messaging) { messaging.state.map { it.togetherNote }.distinctUntilChanged() }.collectAsStateWithLifecycle(null)
    val candidates = same(if (isGroup) com.chencohen.ptt.talk.TogetherRules.candidates(groupChat?.members.orEmpty(), me) else emptyList())
    val nameOfPerson = { u: String -> slice.memberNames[u] ?: if (u == chat) contact?.name ?: u else u }
    var togetherOpen by remember(chat) { mutableStateOf(false) }
    var togetherNear by remember(chat) { mutableStateOf(emptySet<String>()) }
    val togetherHere = same(candidates.filter { it in togetherAll }.map(nameOfPerson))
    val chatOptions = remember(batterySettings, toneNow, voiceUntil, busyUntil, soundNext, chat, optionsName, messaging, host, togetherHere, candidates, headerVolume) {
        com.chencohen.ptt.ui.contacts.ChatOptionsUi(
            view = com.chencohen.ptt.messaging.ChatOptions.view(batterySettings, chat, toneNow, voiceUntil, busyUntil, soundNext),
            name = optionsName,
            user = chat.takeIf { !isGroup },
            face = { size ->
                if (groupChat != null) com.chencohen.ptt.ui.groups.GroupAvatar(groupChat.name, groupChat.picture, size, groupChat.people)
                else com.chencohen.ptt.ui.contacts.Avatar(chat, size, optionsName)
            },
            set = { option, on -> messaging.setChatOption(chat, option, on) },
            setLength = { length -> messaging.setToneLength(chat, length) },
            setSoundNext = { on -> messaging.setSoundNext(chat, on) },
            setPrivateLength = { length -> messaging.setPrivateLength(chat, length) },
            setTell = { kind, on -> messaging.setTell(chat, kind, on) },
            setSilence = { voice, messages, length -> messaging.setSilence(chat, voice, messages, length) },
            more = { Group.idOf(chat)?.let { host.now.push("group/$it") } ?: host.now.push("contact/$chat") },
            together = togetherHere,
            openTogether = if (candidates.isEmpty()) null else ({ togetherNear = emptySet(); togetherOpen = true }),
            // Whisper (2026-12-16, hen): what they will hear needs their volume, as the header shows it.
            theirVolume = if (isGroup) null else headerVolume(chat)?.percent,
            setWhisperLevel = { level -> messaging.setWhisperLevel(chat, level) },
        )
    }
    // Who here saves battery (2026-12-22, hen; BatterySaver): the header's line and the note over the writing box.
    val chatSaving = remember(slice.saving, slice.memberNames, contact?.name, messaging, chat) {
        com.chencohen.ptt.ui.talk.ChatSavingUi(slice.saving, isGroup, nameOfPerson) { messaging.connectAnyway(chat) }
    }
    val nameNow = rememberUpdatedState(nameOfPerson)
    val places = rememberChatLocations(chat, { nameNow.value(it) }, { sliceNow.value.messages }, writable, messaging, host)
    CompositionLocalProvider(
        com.chencohen.ptt.ui.location.LocalLocation provides places.ui,
        com.chencohen.ptt.ui.contacts.LocalChatOptions provides chatOptions,
        com.chencohen.ptt.ui.talk.LocalChatSaving provides chatSaving,
        com.chencohen.ptt.ui.talk.LocalLowBattery provides lowBattery,
        com.chencohen.ptt.ui.talk.LocalHeaderBattery provides headerBattery,
        com.chencohen.ptt.ui.talk.LocalHeaderVolume provides headerVolume,
        com.chencohen.ptt.ui.talk.LocalPeerPhone provides peerPhone,
        com.chencohen.ptt.ui.talk.LocalPeerStatus provides peerStatus,
        com.chencohen.ptt.ui.talk.LocalFaceBattery provides faceBattery,
        com.chencohen.ptt.ui.talk.LocalFaceStatus provides faceStatus,
        com.chencohen.ptt.ui.talk.LocalHear provides hear,
        com.chencohen.ptt.ui.media.LocalSquares provides com.chencohen.ptt.ui.media.rememberSquares(),
        com.chencohen.ptt.ui.talk.LocalDismissedUntil provides dismissedUntil,
        com.chencohen.ptt.ui.contacts.LocalOtherChats provides others,
        com.chencohen.ptt.ui.talk.LocalTogether provides togetherAll.keys,
        com.chencohen.ptt.ui.media.LocalGrowth provides same(
            com.chencohen.ptt.ui.media.Growth(slice.growing, slice.photosComing, actions.series, if (isGroup) slice.memberNames else mapOf(chat to (contact?.name ?: chat)), slice.joining),
        ),
    ) {
      androidx.compose.foundation.layout.Box(if (privateOpen) Modifier.onTouched(chat) { messaging.touchPrivate(chat) } else Modifier) {
        // With its full map open, the chat is the drawer under it (docs/screens/location.md, "The chat under the map").
        val mapOpen = places.map != null
        val drawer = places.drawer
        val covered = com.chencohen.ptt.location.MapDrawer.covers(mapOpen, drawer.up)
        // Not taken back as this goes: a screen made anew (the phone turned) is still folded, and nothing of it was seen.
        LaunchedEffect(messaging, chat, covered) { messaging.coverChat(chat, covered) }
        val focus = androidx.compose.ui.platform.LocalFocusManager.current
        LaunchedEffect(covered) { if (covered) focus.clearFocus() }
        com.chencohen.ptt.ui.location.ChatUnderMap(
            map = mapOpen, drawer = drawer,
            colors = { com.chencohen.ptt.ui.style.ChatColors(slice.colors.first, slice.colors.second, slice.bright, content = it) },
            line = {
                val here by com.chencohen.ptt.ui.contacts.rememberChatLive(chat, messaging)
                val last by remember(messaging, chat) { messaging.state.map { it.lastMessages[chat] }.distinctUntilChanged() }.collectAsStateWithLifecycle(messaging.currentState.lastMessages[chat])
                val unread by remember(messaging, chat) { messaging.state.map { it.unread[chat] ?: 0 }.distinctUntilChanged() }.collectAsStateWithLifecycle(messaging.currentState.unread[chat] ?: 0)
                com.chencohen.ptt.ui.location.FoldedChat(
                    drawer,
                    com.chencohen.ptt.location.MapChatLine.of(
                        contact, group, last, last?.author?.let(nameOfPerson), unread,
                        canPush = writable && contact?.changedKey == null, showPush = chatOptions.view.showPush, pushing = here.mine != null,
                    ),
                ) {
                    com.chencohen.ptt.ui.contacts.PushAlone(
                        chat, here, messaging, press = { host.now.pressOrUnlock(chat) },
                        micDenied = { host.messages.post(resources.getString(R.string.talk_mic_denied)) },
                    )
                }
            },
        ) { androidx.compose.runtime.CompositionLocalProvider(com.chencohen.ptt.ui.contacts.LocalChatUnseen provides covered) { ConversationScreen(
            underMap = mapOpen,
            user = chat,
            embeddedHeader = steadyHeader,
            stage = steadyStage,
            pushTo = pushTo,
            writeHint = writeHint,
            writeOpens = steadyWriteOpens,
            colors = slice.colors,
            bright = same(slice.bright),
            // In a group, each member's own colour (2026-11-27, hen: "in group chat there should be color for every contact").
            memberHues = same(slice.memberHues),
            memberNames = same(slice.memberNames),
            contact = contact,
            messages = slice.messages,
            header = same(ConversationHeader(typing = (typingUntil ?: 0) > now, presence = slice.presence)),
            drafts = same(liveDrafts(slice.drafts, chat, now, isGroup)),
            draftCarets = same(liveCarets(slice.drafts, chat, isGroup)),
            draftVoices = same(com.chencohen.ptt.messaging.ByChat.voices(slice.drafts, chat, isGroup)),
            draftReplies = same(liveReplies(slice.drafts, chat, isGroup)),
            // The app's chat pushes voice; video comes from the slide up's lock, the run's own (PushRuns), never by
            // writing the chat's Voice | Video and back (D13). The floating chat keeps its Video choice.
            pushVideo = false,
            presences = same(slice.presences),
            liveEdits = same(slice.liveEdits),
            viewing = viewing,
            direction = slice.direction,
            live = live,
            warmCamera = warmCamera,
            group = groupChat,
            actions = actions,
            talk = slice.talk,
            playing = playing,
            talkLine = com.chencohen.ptt.ui.talk.talkLine(chat, slice.talk, { u -> talkNames[u] ?: u }, me),
        ) } }
        // The note that together began or ended (the echo caught, the other phone set it), for someone in this chat;
        // over the writing row, a few seconds.
        val note = togetherNote?.takeIf { n -> if (n.user.isEmpty()) n.chat == chat else n.user in candidates }
        androidx.compose.animation.AnimatedVisibility(
            note != null,
            modifier = androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(bottom = 96.dp),
            enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { it / 2 },
            exit = androidx.compose.animation.fadeOut(),
        ) {
            val shown = remember { arrayOfNulls<com.chencohen.ptt.talk.TogetherNote>(1) }
            if (note != null) shown[0] = note
            shown[0]?.let { n ->
                com.chencohen.ptt.ui.talk.TogetherNoteBar(
                    n, nameOfPerson,
                    undo = { messaging.endTogether(n.user) },
                    pick = { togetherNear = emptySet(); togetherOpen = true },
                    close = { messaging.dismissTogetherNote() },
                )
            }
        }
        // The chat's map lies over the chat, which stays as it was (docs/screens/location.md).
        val map = places.map
        val talking = if (map == null) emptySet() else com.chencohen.ptt.ui.contacts.rememberChatLive(chat, messaging).value.let { live -> remember(live, me) { com.chencohen.ptt.location.MapTalkers.of(live, me) } }
        // Its message deleted, or a private one covered again: nothing of it stays on screen.
        val pathOf = if (places.fromMap) null else slice.messages.firstOrNull { it.id == map && it.location != null }
        if (map != null && places.paths && !places.fromMap && pathOf == null) LaunchedEffect(map) { places.closeMap() }
        else if (map != null && places.paths) com.chencohen.ptt.ui.style.ChatColors(slice.colors.first, slice.colors.second, slice.bright, page = false) {
            com.chencohen.ptt.ui.location.LocationPathScreen(
                ui = places.ui, name = optionsName,
                messages = slice.messages,
                // From the live map: of everyone who shares now.
                message = pathOf,
                hues = slice.memberHues,
                show = { messaging.showLocationPaths(it) },
                open = { messaging.locationMap(it) },
                noMaps = { host.messages.post(resources.getString(R.string.location_no_maps)) },
                drawer = drawer, talking = talking,
                close = places.closeMap,
            )
        } else if (map != null) com.chencohen.ptt.ui.style.ChatColors(slice.colors.first, slice.colors.second, slice.bright, page = false) { com.chencohen.ptt.ui.location.LocationMapScreen(
            ui = places.ui, name = optionsName,
            others = if (isGroup) groupChat?.members.orEmpty() else listOf(chat),
            message = slice.messages.firstOrNull { it.id == map },
            open = { messaging.locationMap(it) },
            noMaps = { host.messages.post(resources.getString(R.string.location_no_maps)) },
            openPaths = places.openPaths,
            hues = slice.memberHues,
            drawer = drawer, talking = talking, centre = places.centre, centred = places.centred,
            close = places.closeMap,
        ) }
      }
    }
    if (places.sheet) com.chencohen.ptt.ui.location.LocationSheet(places.ui, optionsName, batterySettings, { host.now.onTalkSettings(it) }, places.closeSheet)
    if (togetherOpen) {
        com.chencohen.ptt.ui.talk.TogetherSheet(
            candidates = candidates,
            nameOf = nameOfPerson,
            face = { u, size -> com.chencohen.ptt.ui.contacts.Avatar(u, size, nameOfPerson(u)) },
            current = togetherAll,
            near = togetherNear,
            // Only this chat's people change: who I'm next to elsewhere stays.
            done = { users, end -> messaging.setTogether(togetherAll.keys.filter { it !in candidates }.toSet() + users, end) },
            close = { togetherOpen = false },
        )
    }
}

/** A chat's locations: what its parts act with ([ui]), its map and its sheet ([map]: the message it was opened from, "" the banner under the header, null closed). */
private class ChatLocations(
    val ui: com.chencohen.ptt.ui.location.LocationUi,
    val map: String?,
    val sheet: Boolean,
    /** The map shows whole paths with their time bar: of an ended share, or ([fromMap]) opened from the live map, which Back returns to. */
    val paths: Boolean,
    val fromMap: Boolean,
    val openPaths: () -> Unit,
    /** The chat under the map. */
    val drawer: com.chencohen.ptt.ui.location.MapDrawerState,
    /** Whose bubble was tapped in it ("" mine), to be put into the map's middle; [centred]: they were. */
    val centre: String?,
    val centred: () -> Unit,
    val closeMap: () -> Unit,
    val closeSheet: () -> Unit,
)

/**
 * Sending my location, and what follows it (2026-12-31, hen; docs/screens/location.md). The first time Android asks to
 * allow location while the app is in use, and what was tapped goes on by itself once it is allowed; refused, it says so
 * and nothing is sent.
 */
@Composable
private fun rememberChatLocations(chat: String, nameOf: (String) -> String, messages: () -> List<TextMessage>, writable: Boolean, messaging: MessagingController, host: ChatHost): ChatLocations {
    val context = LocalContext.current
    val resources = LocalResources.current
    val state = messaging.location.collectAsStateWithLifecycle()
    val clock = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    // Each second while on screen; what reads it is drawn again only when its own words change.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                clock.longValue = System.currentTimeMillis()
                delay(1_000)
            }
        }
    }
    val map = androidx.compose.runtime.saveable.rememberSaveable(chat) { mutableStateOf<String?>(null) }
    // 0: the live map, 1: paths, 2: paths opened from the live map.
    val paths = androidx.compose.runtime.saveable.rememberSaveable(chat) { mutableStateOf(0) }
    // The live map that an ended share's paths were opened over, from the chat under it: back shows it again.
    val under = androidx.compose.runtime.saveable.rememberSaveable(chat) { mutableStateOf<String?>(null) }
    val centre = remember(chat) { mutableStateOf<String?>(null) }
    val drawer = com.chencohen.ptt.ui.location.rememberMapDrawer(chat)
    val sheet = remember(chat) { mutableStateOf(false) }
    // The minutes asked for while Android asks (0: this one place).
    val asked = androidx.compose.runtime.saveable.rememberSaveable(chat) { mutableStateOf(0) }
    val canWrite = rememberUpdatedState(writable)
    val send: (Int) -> Unit = remember(chat, messaging, host, resources) {
        { minutes ->
            if (canWrite.value) messaging.sendLocation(chat, minutes) { result ->
                when (result) {
                    com.chencohen.ptt.location.LocationSend.SENT -> Unit
                    com.chencohen.ptt.location.LocationSend.LIVE_ALREADY -> sheet.value = true
                    com.chencohen.ptt.location.LocationSend.NOT_FOUND -> host.messages.post(resources.getString(R.string.location_not_found))
                    com.chencohen.ptt.location.LocationSend.NOT_SENT -> host.messages.post(resources.getString(R.string.location_not_sent))
                }
            }
        }
    }
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) {
        if (com.chencohen.ptt.LocationReader.allowed(context)) {
            com.chencohen.ptt.LocationReader.again()
            send(asked.value)
        } else host.messages.post(resources.getString(R.string.location_denied))
    }
    val start: (Int) -> Unit = remember(send, permission, context) {
        { minutes ->
            if (com.chencohen.ptt.LocationReader.allowed(context)) send(minutes)
            else {
                asked.value = minutes
                permission.launch(com.chencohen.ptt.LocationReader.PERMISSIONS)
            }
        }
    }
    val messagesNow = rememberUpdatedState(messages)
    val shares = remember(chat) { androidx.compose.runtime.derivedStateOf { messagesNow.value().filter { it.location?.wasLive == true } } }
    // Whose paths the live map draws: one choice for every chat.
    val drawn = remember(messaging) { messaging.state.map { it.talkSettings.locationPaths }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(remember(messaging) { messaging.state.value.talkSettings.locationPaths })
    val turns = remember(messaging) { messaging.state.map { it.talkSettings.locationTurns }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(remember(messaging) { messaging.state.value.talkSettings.locationTurns })
    val roads = messaging.roads.collectAsStateWithLifecycle()
    val ends = remember(chat, messaging) { messaging.state.map { com.chencohen.ptt.location.LocationRules.ends(it, chat) }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(remember(chat, messaging) { com.chencohen.ptt.location.LocationRules.ends(messaging.state.value, chat) })
    val ui = remember(chat, messaging, host, start, state, map, paths, under, centre, sheet, drawn, turns, roads, ends) {
        com.chencohen.ptt.ui.location.LocationUi(
            chat = chat, state = state, clock = clock, nameOf = nameOf,
            send = { start(0) },
            keep = { id, minutes -> messaging.keepLocation(id, minutes) },
            offered = { id, open -> com.chencohen.ptt.location.LocationRules.offer(messagesNow.value(), clock.longValue + state.value.clock, open)?.id == id },
            ends = ends,
            keepUntil = { id, until -> messaging.keepLocationUntil(id, until) },
            runUntil = { until -> messaging.runLocationUntil(chat, until) },
            extend = { minutes -> messaging.extendLocation(chat, minutes) },
            stop = { messaging.stopLocation(chat) },
            keepGoing = { messaging.keepLocationGoing(chat) },
            openMap = { id ->
                // An ended share opens on its paths; chosen as it is opened, so a map being looked at stays as it is when a share ends.
                val message = id?.let { wanted -> messages().firstOrNull { it.id == wanted } }
                val location = message?.location
                val now = System.currentTimeMillis() + state.value.clock
                val opens = location?.let { com.chencohen.ptt.location.MapOpens.of(it, now) } ?: com.chencohen.ptt.location.MapOpens.LIVE
                val open = map.value
                if (opens == com.chencohen.ptt.location.MapOpens.PATHS) {
                    if (open != null && paths.value != 1) under.value = open
                    paths.value = 1
                    map.value = id
                } else {
                    // From the chat under the map: the same map, with them in its middle.
                    if (open != null && location != null) centre.value = if (message.outgoing) "" else message.author ?: message.user
                    paths.value = 0
                    under.value = null
                    map.value = if (open != null && location?.live(now) == true) "" else id.orEmpty()
                }
            },
            openSheet = { sheet.value = true },
            looksAt = { id, on -> messaging.looksAtLocation(id, on) },
            shares = shares,
            keptPaths = messaging::keptBubblePaths, makePaths = messaging::makeBubblePaths, looksAtPaths = messaging::lookAtLocationPaths,
            writable = canWrite,
            paths = drawn,
            setPaths = { host.now.onTalkSettings(messaging.state.value.talkSettings.copy(locationPaths = it)) },
            turns = turns,
            setTurns = { host.now.onTalkSettings(messaging.state.value.talkSettings.copy(locationTurns = it)) },
            meet = { messaging.meet(chat) },
            meetHere = { messaging.meetHere(chat, it) },
            meetBest = { messaging.bestMeetingPoint(chat) },
            meetBy = { messaging.meetBy(chat, it) },
            meetStop = { messaging.stopMeeting(chat) },
            join = { start(com.chencohen.ptt.location.LocationRules.SHARE_TOO_MINUTES) },
            roads = roads, roadsGet = messaging::fetchRoads, roadsStop = messaging::deleteRoads,
        )
    }
    val closeMap: () -> Unit = remember(map, paths, under, centre, drawer) {
        {
            val live = under.value
            when {
                paths.value == 2 -> paths.value = 0
                live != null -> {
                    under.value = null
                    paths.value = 0
                    map.value = live
                }
                else -> {
                    map.value = null
                    centre.value = null
                    drawer.reset()
                }
            }
        }
    }
    val centred: () -> Unit = remember(centre) { { centre.value = null } }
    val openPaths: () -> Unit = remember(paths) { { paths.value = 2 } }
    val closeSheet: () -> Unit = remember(sheet) { { sheet.value = false } }
    return ChatLocations(ui, map.value, sheet.value, paths.value > 0, paths.value == 2, openPaths, drawer, centre.value, centred, closeMap, closeSheet)
}
