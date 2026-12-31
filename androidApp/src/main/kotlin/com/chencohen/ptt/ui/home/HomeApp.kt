package com.chencohen.ptt.ui.home

import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import kotlinx.coroutines.launch
import com.chencohen.ptt.talk.live.hearOf
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.core.content.edit
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chencohen.ptt.R
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import com.chencohen.ptt.messaging.Contact
import com.chencohen.ptt.messaging.ContactResult
import com.chencohen.ptt.messaging.KeysState
import com.chencohen.ptt.messaging.MessagingController
import com.chencohen.ptt.messaging.MessagingState
import com.chencohen.ptt.messaging.PairRequest
import com.chencohen.ptt.messaging.PairingController
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.ui.groups.AddMembersScreen
import com.chencohen.ptt.ui.groups.GroupActions
import com.chencohen.ptt.ui.groups.GroupRow
import com.chencohen.ptt.ui.groups.GroupScreen
import com.chencohen.ptt.ui.groups.NewGroupScreen
import com.chencohen.ptt.ui.groups.groupName
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import com.chencohen.ptt.ui.contacts.InviteActions
import com.chencohen.ptt.ui.contacts.InviteScreen
import com.chencohen.ptt.ui.settings.DevicesScreen
import com.chencohen.ptt.ui.settings.DevicesView
import com.chencohen.ptt.ui.settings.LinkPhoneScreen
import com.chencohen.ptt.ui.settings.LinkPhoneView
import com.chencohen.ptt.ui.contacts.AddContactActions
import com.chencohen.ptt.ui.contacts.AddContactScreen
import com.chencohen.ptt.ui.contacts.ContactActions
import com.chencohen.ptt.ui.contacts.ContactRow
import com.chencohen.ptt.ui.contacts.ContactScreen
import com.chencohen.ptt.ui.contacts.NewChatScreen
import com.chencohen.ptt.ui.contacts.SafetyNumberActions
import com.chencohen.ptt.ui.contacts.SafetyNumberLoad
import com.chencohen.ptt.ui.contacts.SafetyNumberScreen
import com.chencohen.ptt.ui.scanQrCode
import com.chencohen.ptt.ui.style.PageNote
import com.chencohen.ptt.connection.ConnectionController
import com.chencohen.ptt.connection.ServerHealth
import com.chencohen.ptt.settings.SettingsController
import com.chencohen.ptt.ui.TalkTheme
import com.chencohen.ptt.ui.settings.SettingsScreen
import com.chencohen.ptt.ui.style.EmptyState
import com.chencohen.ptt.ui.style.HomeCard
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.LocalMessages
import com.chencohen.ptt.ui.style.MessageHost
import com.chencohen.ptt.ui.style.Messages
import com.chencohen.ptt.ui.style.OfflinePill
import com.chencohen.ptt.ui.style.barsRoom
import com.chencohen.ptt.ui.style.navigationBarRoom
import com.chencohen.ptt.ui.style.statusBarRoom

/** What the home screens render: the server's health, who this is (the profile circle's letter), and messaging's. */
data class HomeState(
    val health: ServerHealth,
    val user: String?,
    val messaging: MessagingState = MessagingState(),
    /** A newer release of the app to update to, for the home card. */
    val update: com.chencohen.ptt.update.AppRelease? = null,
    /** The Play build's update: the server's newer release, Play's download, a downloaded build to restart into. */
    val playUpdate: com.chencohen.ptt.update.PlayProgress = com.chencohen.ptt.update.PlayProgress.NONE,
)

class HomeActions(
    val openSettings: () -> Unit = {},
    /** Invite family (2026-12-06, hen): their name and email, then the share sheet. */
    val inviteFamily: () -> Unit = {},
    val registerAgain: () -> Unit = {},
    val newChat: () -> Unit = {},
    val reviewRequest: (String) -> Unit = {},
    val openContact: (String) -> Unit = {},
    /** A Chats row's shield (not verified): their safety number. */
    val openSafety: (String) -> Unit = {},
    /** A group invitation's card: the group's page, to accept or decline. */
    val openGroup: (String) -> Unit = {},
    val replaceIdentityKey: () -> Unit = {},
    /** Scan the other phone's Link a phone code (KeysState.OtherIdentity). */
    val linkHere: () -> Unit = {},
    /** The Calls tab: call [chat] again (phase 6). */
    val call: (chat: String, video: Boolean) -> Unit = { _, _ -> },
    /** A chat's name: a contact's, or a group's. */
    val chatName: (String) -> String = { it },
    /** Share a saved call's file. */
    val shareCall: (String) -> Unit = {},
    /** A call the server kept: play it. */
    val playKept: (com.chencohen.ptt.messaging.TextMessage) -> Unit = {},
    /** Push-to-video switched on a Talk screen; the camera warm for a chat (null: none). */
    val setPushVideo: (chat: String, video: Boolean) -> Unit = { _, _ -> },
    /** How the app refers to this user (the card on Chats). */
    val setMyGender: (Int) -> Unit = {},
    val warmCamera: (String?) -> Unit = {},
    /** A Talk page open ("here" to its user). */
    val setHere: (String?) -> Unit = {},
    /** A call the server kept: save it as one file in Downloads. */
    val saveKept: (com.chencohen.ptt.messaging.TextMessage) -> Unit = {},
    /** The Talk tab: hold to talk in a Quick talk chat, and let go. */
    val pressTalk: (String) -> Unit = {},
    val releaseTalk: () -> Unit = {},
    /** The Talk tab's page now on screen, remembered for next time. */
    val quickTalkShown: (String) -> Unit = {},
    /** The Talk tab's picked chat: the chat's own screen, with the faces row as its header and the stage for messages. */
    val talkChat: @Composable (chat: String, header: @Composable () -> Unit, stage: @Composable (live: Boolean, overlay: @Composable () -> Unit) -> Unit) -> Unit = { _, _, _ -> },
    val playClip: (String) -> Unit = {},
    val stopClip: () -> Unit = {},
    /** A text from the Talk tab's open row (it reads the chat too, as answering does). */
    val sendText: (chat: String, body: String) -> Unit = { _, _ -> },
    val micDenied: () -> Unit = {},
    /** The home card's Update (docs/design.md, "App updates"). */
    val update: (com.chencohen.ptt.update.AppRelease) -> Unit = {},
    /** The Play build's card: Update (Play's dialog or the Store page) or Restart (installs the downloaded build). */
    val playUpdate: () -> Unit = {},
    /** A chat to the Talk screen's archive (with Undo) or back to the list (2026-12-16, hen; ChatArchive). */
    val archive: (chat: String, on: Boolean) -> Unit = { _, _ -> },
    /** The "Archive · n" pill: the archive's page. */
    val openArchive: () -> Unit = {},
    /** A chat's page: a contact's, or a group's. */
    val openPage: (String) -> Unit = {},
)

/**
 * Where home is: the pages over it, last on top. Kept as one string ("settings", "new", "add", "review/<user>",
 * "contact/<user>", "safety/<user>", one per line) so it survives a rotation; user names have no line breaks.
 */
private fun pages(saved: String): List<String> = saved.split('\n').filter { it.isNotEmpty() }

/** Home and the pages over it: Settings, New chat, Add contact, a contact and their safety number. */
@Composable
fun HomeApp(
    connection: ConnectionController,
    settings: SettingsController,
    messaging: MessagingController,
    pairing: PairingController,
    onRegisterAgain: () -> Unit,
    /** An invite link or an Add contact code opened on this enrolled phone (MainActivity), until Add contact took it. */
    openedPairLink: String? = null,
    onPairLinkTaken: () -> Unit = {},
    /** The Journal app's link (MainActivity), until Settings › Backup took it. */
    openedJournalLink: com.chencohen.ptt.backup.JournalLink? = null,
    onJournalLinkTaken: () -> Unit = {},
    /** A conversation a notification opened (MainActivity), until home showed it. */
    openedChat: String? = null,
    /** With [openedChat]: a live film's notification opened it ("message/item"): on the whole screen, over the chat. */
    openedFilm: String? = null,
    /** Back from this chat goes back to the floating chat it was opened from (MainActivity); false: Back as always. */
    leaveToWindow: (String) -> Boolean = { false },
    onChatTaken: () -> Unit = {},
    /** A call asked from Android Contacts (the user, video). */
    openedCall: Pair<String, Boolean>? = null,
    onCallTaken: () -> Unit = {},
    /** The activity is the small floating call window (picture-in-picture): the call screen shows its videos only. */
    inPip: Boolean = false,
    /** Opened over the lock screen for a burst: a video burst fills the Talk screen. */
    wokeForTalk: Boolean = false,
    /** Settings › Talk changed: kept, and Stay connected's service started or stopped (MainActivity). */
    onTalkSettings: (com.chencohen.ptt.messaging.TalkSettings) -> Unit = { messaging.setTalkSettings(it) },
    /** A talk notification's Play: the clip to play once home shows its chat. */
    openedClip: String? = null,
    /** Pictures, videos or files shared to Talk from another app (MainActivity), until Send to took them. */
    openedShare: List<String>? = null,
    onShareTaken: () -> Unit = {},
) {
    val state by connection.state.collectAsStateWithLifecycle()
    val messagingState by messaging.state.collectAsStateWithLifecycle()
    val updates by com.chencohen.ptt.AppUpdates.state.collectAsStateWithLifecycle()
    val automaticUpdates by com.chencohen.ptt.AppUpdates.automatic.collectAsStateWithLifecycle()
    // The Play build's update: the server's newer release, installed through Play (PlayUpdates).
    val playUpdate by com.chencohen.ptt.PlayUpdates.state.collectAsStateWithLifecycle()
    val activityContext = LocalContext.current
    val app = activityContext.applicationContext as com.chencohen.ptt.TalkApp
    fun updateTo(release: com.chencohen.ptt.update.AppRelease) {
        if (com.chencohen.ptt.PlayUpdates.applies(app)) com.chencohen.ptt.PlayUpdates.update(activityContext) else com.chencohen.ptt.AppUpdates.update(app, release)
    }
    var saved by rememberSaveable { mutableStateOf("") }
    val stack = pages(saved)
    fun push(page: String) {
        saved = (stack + page).joinToString("\n")
    }
    fun pop() {
        // Back from a chat opened from the floating chat over another app: the floating chat again, there.
        val only = stack.singleOrNull()
        if (only != null && only.startsWith("chat/") && leaveToWindow(only.removePrefix("chat/"))) return
        saved = stack.dropLast(1).joinToString("\n")
    }
    // Opening and leaving a chat is one move over the page under it (2026-11-29, hen: "the transition exit and enter
    // the chat should feel seamless"): the clock both layers are drawn by (ChatMove), and Back from a chat, which
    // runs it down first and only then takes the chat off the stack.
    val chatMove = remember { com.chencohen.ptt.ui.contacts.ChatMove() }
    fun leaveChat() {
        val last = stack.lastOrNull()
        if (last == null || !last.startsWith("chat/") || chatMove.closing) return pop()
        // Back to the floating chat it was opened from: the window takes over, nothing moves here.
        if (stack.size == 1 && leaveToWindow(last.removePrefix("chat/"))) return
        chatMove.closing = true
    }
    fun home() {
        saved = ""
    }
    // A kept call being played (its page is "kept/<call>").
    val keptCalls = remember { mutableMapOf<String, com.chencohen.ptt.messaging.TextMessage>() }
    val keptSaveAsked = remember { mutableSetOf<String>() }
    fun playKept(message: com.chencohen.ptt.messaging.TextMessage) {
        keptCalls[message.id] = message
        push("kept/${message.id}")
    }
    fun saveKept(message: com.chencohen.ptt.messaging.TextMessage) {
        keptSaveAsked += message.id
        playKept(message)
    }
    val messages = remember { Messages() }
    val context = LocalContext.current
    val resources = LocalResources.current
    // The call in full screen takes Back first (its own handler minimizes it): opened from the floating window the chat
    // opens under it, and Back closed that hidden chat first (2026-12-20, emulator: three Backs to get out).
    BackHandler(enabled = stack.isNotEmpty() && messagingState.fullScreen == null) { pop() }
    // A notification tapped: its conversation, over home.
    LaunchedEffect(openedChat) {
        if (openedChat != null) {
            // From outside the app (a notification, the floating chat growing into it): the chat is there at once.
            chatMove.snapNext = true
            saved = "chat/$openedChat" + (openedFilm?.let { "\nview/$it" } ?: "")
            onChatTaken()
        }
    }
    // Open Talk when someone talks to me, with the app in front: someone's burst switches to that Talk screen.
    val incoming = messagingState.talk.playing?.takeIf { it.live && it.from != state.device?.user }
    LaunchedEffect(incoming?.clip) {
        val chat = incoming?.chat ?: return@LaunchedEffect
        if (messagingState.talkSettings.openOnTalk && stack.lastOrNull() != "chat/$chat") saved = "chat/$chat"
    }
    // Over the lock screen a press asks to unlock first (then hold again to talk).
    fun pressOrUnlock(chat: String) {
        val activity = context as? android.app.Activity
        val keyguard = context.getSystemService(android.app.KeyguardManager::class.java)
        // The chat's push is voice (video only by the slide up's lock): the press's own, not the chat's setting (D13).
        if (activity != null && keyguard.isKeyguardLocked) keyguard.requestDismissKeyguard(activity, null) else messaging.pressTalkWith(chat, false)
    }
    // Shared to Talk from another app's Share menu (2026-11-28, hen): Send to picks the chat.
    var sharing by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(openedShare) {
        val shared = openedShare ?: return@LaunchedEffect
        onShareTaken()
        if (shared.isEmpty()) return@LaunchedEffect
        sharing = shared
        saved = "share"
    }
    // Pictures picked for a chat, not sent yet: in its writing bubble, the caption written under them (2026-11-28, hen).
    val mediaDrafts = remember { androidx.compose.runtime.mutableStateMapOf<String, List<com.chencohen.ptt.messaging.TextMessage>>() }
    // Crop and focus open (2026-11-28, hen), over everything: the pictures, the first shown, and what Done does.
    var cropping by remember { mutableStateOf<CropSession?>(null) }
    // The Play build's downloaded update may restart Talk here: home or App updates in front, no pictures left unsent in
    // a chat (PlayUpdates.installWhenFree).
    val restPage = (stack.isEmpty() || stack.last() == "appupdates") && cropping == null && mediaDrafts.values.all { it.isEmpty() }
    androidx.compose.runtime.SideEffect { com.chencohen.ptt.PlayUpdates.restPage = restPage }
    // Bumped when a sent picture's composition changed, so an open viewer reads its message again.
    var recropped by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    fun cropDraft(chat: String, messageId: String, itemId: String) {
        val drafts = mediaDrafts[chat].orEmpty()
        val targets = drafts.flatMap { m -> m.media?.items.orEmpty().filter { it.kind == com.chencohen.ptt.messaging.MediaKind.IMAGE }.map { com.chencohen.ptt.ui.media.CropTarget(m.id, it, messaging.mediaSource(m.id, it.id)) } }
        cropping = CropSession(targets, targets.indexOfFirst { it.messageId == messageId && it.item.id == itemId }.coerceAtLeast(0)) { crops ->
            messaging.recrop(crops) { now ->
                // The draft as it is now: each changed picture with its new previews.
                mediaDrafts[chat]?.let { list ->
                    mediaDrafts[chat] = list.map { m ->
                        val mine = now.filter { it.first == m.id }.associate { it.second.id to it.second }
                        if (mine.isEmpty()) m else m.copy(media = m.media?.copy(items = m.media!!.items.map { mine[it.id] ?: it }))
                    }
                }
            }
        }
    }
    fun cropSent(message: com.chencohen.ptt.messaging.TextMessage, itemId: String) {
        // Anyone's picture in the chat (2026-11-29, hen): the editor works on the whole picture, the original shared
        // from this phone or fetched to it, or a preview that shows all of it; a picture with neither waits for its
        // original (the viewer is already fetching it).
        val originals = messaging.originals.value
        val targets = message.media?.items.orEmpty().filter { it.kind == com.chencohen.ptt.messaging.MediaKind.IMAGE }.mapNotNull { item ->
            val source = messaging.mediaSource(message.id, item.id) ?: (originals["${message.id}/${item.id}"] as? com.chencohen.ptt.media.OriginalState.Ready)?.path
            if (source == null && item.drawnCrop != null) null else com.chencohen.ptt.ui.media.CropTarget(message.id, item, source)
        }
        if (targets.none { it.item.id == itemId }) {
            messaging.openOriginal(message.id, itemId)
            messages.post(resources.getString(R.string.crop_wait_original))
            return
        }
        cropping = CropSession(targets, targets.indexOfFirst { it.item.id == itemId }.coerceAtLeast(0)) { crops ->
            messaging.recrop(crops) { now ->
                recropped++
                if (now.size < crops.size) messages.post(resources.getString(R.string.crop_failed))
            }
        }
    }
    // Pictures sent before their caption, by chat: the message whose caption is being written.
    val mediaCaptions = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    // Shared to a chat and being got ready (2026-12-11, hen: many pictures took long to show "without any indication").
    val mediaPreparing = remember { androidx.compose.runtime.mutableStateMapOf<String, com.chencohen.ptt.ui.media.MediaPreparing>() }
    fun sendShared(chat: String, uris: List<String>) {
        messaging.draftMedia(chat, uris, { i -> mediaPreparing[chat]?.let { mediaPreparing[chat] = it.copy(ready = it.ready + i) } }) { drafts ->
            mediaPreparing.remove(chat)
            if (drafts.isEmpty()) messages.post(resources.getString(R.string.share_failed))
            else mediaDrafts[chat] = mediaDrafts[chat].orEmpty() + drafts
        }
    }
    // Held, not read here: each progress step rebuilt the whole app (2026-11-28); the pictures read them as they draw.
    val uploads = messaging.uploads.collectAsStateWithLifecycle()
    val transfers = messaging.transfers.collectAsStateWithLifecycle()
    val encoding = messaging.encoding.collectAsStateWithLifecycle()
    // Shared in from another app or a gallery: what Talk can't read again later is copied into its own storage until
    // its original is on the server (2026-11-30, hen: no full photo access; SharedSources, MediaSharing.uploadAhead).
    val shareScope = androidx.compose.runtime.rememberCoroutineScope()
    fun shareIn(chat: String, uris: List<String>) {
        // Shown at once: copying and making the previews of many can take a while.
        if (uris.isNotEmpty()) mediaPreparing[chat] = com.chencohen.ptt.ui.media.MediaPreparing(uris)
        shareScope.launch {
            val sources = try {
                com.chencohen.ptt.ui.media.SharedSources.withCopies(context, uris, places = messagingState.talkSettings.sendPlaces)
            } catch (e: kotlinx.coroutines.CancellationException) {
                mediaPreparing.remove(chat)
                throw e
            }
            sendShared(chat, sources)
        }
    }
    // A talk notification's Play: the burst plays from the chat's history.
    LaunchedEffect(openedClip) { if (openedClip != null) messaging.playClip(openedClip) }
    // Your picture, once after enrolling (or after the update that brought pictures; 2026-11-24, hen), unless an
    // invite or a chat is being opened.
    LaunchedEffect(Unit) {
        if (!com.chencohen.ptt.ui.face.PictureAsked.asked(context) && !com.chencohen.ptt.ui.onboarding.GetReady.pending(context) && openedPairLink == null && openedChat == null && openedCall == null && stack.isEmpty()) push("welcomepicture")
    }
    // An invite link or a contact code: Add contact asks "Pair with them?" (or says what's wrong with it).
    LaunchedEffect(openedPairLink) {
        if (openedPairLink != null && stack.lastOrNull() != "join") push("join")
    }
    // The Journal app let Talk in: Settings › Backup asks, then connects.
    LaunchedEffect(openedJournalLink) {
        if (openedJournalLink != null && stack.lastOrNull() != "backup") push("backup")
    }
    // A contact's name as the user sees it: the name they gave, or their user name.
    fun setNotifyOnly(chat: String, on: Boolean) {
        val talk = messagingState.talkSettings
        messaging.setTalkSettings(com.chencohen.ptt.messaging.ChatSwitches.with(talk, com.chencohen.ptt.messaging.ChatSwitch.NOTIFY_ONLY, chat, on))
    }
    fun setLiveTyping(chat: String, on: Boolean) {
        val talk = messagingState.talkSettings
        messaging.setTalkSettings(com.chencohen.ptt.messaging.ChatSwitches.withLiveTyping(talk, chat, on))
    }
    val nameOf: (String) -> String = { u -> com.chencohen.ptt.messaging.ChatNames.user(messagingState, u) }
    val unnamedGroup = stringResource(R.string.group_unnamed)
    val chatName: (String) -> String = { chat -> com.chencohen.ptt.messaging.ChatNames.chat(messagingState, chat, unnamedGroup) }
    // A chat to the Talk screen's archive, with Undo in the message bar, or back to the list (2026-12-16, hen).
    fun archive(chat: String, on: Boolean) {
        messaging.setArchived(chat, on)
        if (on) messages.post(resources.getString(R.string.talk_archived, chatName(chat)), resources.getString(R.string.talk_archive_undo)) {
            messaging.setArchived(chat, false)
        }
    }
    fun openPage(chat: String) {
        Group.idOf(chat)?.let { push("group/$it") } ?: push("contact/$chat")
    }
    // Calls (phase 6): the microphone, and the camera for video, are asked for first.
    val callPermissions = com.chencohen.ptt.ui.calls.rememberCallPermissions { messages.post(resources.getString(R.string.call_mic_denied)) }
    fun call(chat: String, video: Boolean) = callPermissions(video) { v -> messaging.startCall(chat, v) }
    LaunchedEffect(openedCall) {
        val (user, video) = openedCall ?: return@LaunchedEffect
        onCallTaken()
        call(user, video)
    }
    // Who can hear now (2026-11-25, hen): each contact's Do Not Disturb, silent or call, from their presence.
    // As shown: a change only once it held 2 s (hearShown), so a phone reconnecting doesn't flash the badges; a mute
    // of theirs on my pushes in a chat is Dismissed there (the shared MessagingState.hearOf, as the chat's slice).
    val presence = messagingState.presence
    val hearShown = messagingState.hearShown
    val dismissedBy = messagingState.talk.dismissedBy
    val phones = messagingState.phones
    val hearIn = remember(presence, hearShown, dismissedBy, phones) {
        val s = messagingState
        { chat: String, u: String -> s.hearOf(chat, u) }
    }
    // Outside a chat (a Chats row, a one-to-one face on the Talk tab): the person in their own chat with me.
    val hearOf = remember(hearIn) { { u: String -> hearIn(u, u) } }
    // A chat's own screen: the chat page, and the Talk tab's stage (2026-11-26, hen) with its faces row as [header].
    // Home as the chat holds it (ChatHost): made once, so the chat isn't built again because home was (2026-11-29, hen:
    // "I think it's architecture"); what it asks for reaches home as it is then.
    val chatCalls = androidx.compose.runtime.rememberUpdatedState(
        ChatHostCalls(
            push = ::push,
            leaveChat = ::leaveChat,
            shareIn = ::shareIn,
            sendShared = ::sendShared,
            cropDraft = ::cropDraft,
            call = ::call,
            callPermissions = callPermissions,
            playKept = ::playKept,
            onTalkSettings = onTalkSettings,
            pressOrUnlock = ::pressOrUnlock,
        ),
    )
    val chatHost = remember { ChatHost(chatCalls, messages, mediaDrafts, mediaCaptions, mediaPreparing, uploads, transfers, encoding) }
    @Composable
    fun ChatScreenFor(user: String, header: (@Composable () -> Unit)? = null, stage: (@Composable (live: Boolean, overlay: @Composable () -> Unit) -> Unit)? = null, pushTo: String? = null, writeHint: String? = null, writeOpens: (() -> Unit)? = null) {
        ChatRoute(user, state.device?.user.orEmpty(), messaging, chatHost, header = header, stage = stage, pushTo = pushTo, writeHint = writeHint, writeOpens = writeOpens)
    }
    // The bubbles' strength in each theme (Settings › chat colours).
    androidx.compose.runtime.SideEffect { com.chencohen.ptt.ui.style.ChatShade.take(messagingState.talkSettings.colorsFor[com.chencohen.ptt.ui.style.ChatShade.KEY]) }
    com.chencohen.ptt.ui.contacts.NoCaptures(messagingState.privateOpen.isNotEmpty())
    CompositionLocalProvider(LocalMessages provides messages, com.chencohen.ptt.ui.talk.LocalHear provides hearOf, com.chencohen.ptt.ui.talk.LocalHearIn provides hearIn) {
        Box(Modifier.fillMaxSize()) {
            @Composable
            fun Viewer(name: String) {
                    val viewerClips = remember(messaging) { com.chencohen.ptt.ui.media.ClipAccess(film = messaging::watchFilm, name = { com.chencohen.ptt.messaging.ChatNames.user(messaging.currentState, it) }) }
                    val (id, item) = name.removePrefix("view/").split('/').let { it[0] to it.getOrElse(1) { "" } }
                    // A film of Film live changes while it is watched: it ends, and then its original can be asked for.
                    var filmed by remember(id) { mutableStateOf(0) }
                    // A private one closes when its chat is covered again; looking at it keeps the chat open.
                    val message = remember(id, recropped, filmed, messagingState.privateOpen) { messaging.mediaMessage(id) }
                    if (message?.secret == true) LaunchedEffect(id) { while (true) { messaging.touchPrivate(message.user); kotlinx.coroutines.delay(20_000) } }
                    val growing = message?.media?.items?.any { it.live != null && it.sha256.isEmpty() } == true
                    LaunchedEffect(id, growing) { while (growing) { kotlinx.coroutines.delay(2_000); filmed++ } }
                    val originals by messaging.originals.collectAsStateWithLifecycle()
                    if (message == null) {
                        LaunchedEffect(Unit) { pop() }
                    } else {
                        androidx.compose.runtime.CompositionLocalProvider(com.chencohen.ptt.ui.media.LocalNames provides { u -> if (u == state.device?.user) resources.getString(R.string.group_you) else nameOf(u) }, com.chencohen.ptt.ui.media.LocalClips provides viewerClips, com.chencohen.ptt.ui.media.LocalSquares provides messagingState.talkSettings.squares) {
                        com.chencohen.ptt.ui.media.MediaViewer(
                            message = message,
                            startItem = item,
                            sender = if (message.outgoing) resources.getString(R.string.group_you) else nameOf(message.author ?: message.user),
                            originals = originals,
                            preview = { m, i -> messaging.mediaPreview(m, i) },
                            open = messaging::openOriginal,
                            cancel = messaging::cancelOriginal,
                            stream = messaging::streamOriginal,
                            fetchClip = { m, i -> messaging.fetchClip(m, i) },
                            streamClip = messaging::streamClip,
                            videosAtOnce = messagingState.talkSettings.originalVideosIn(message.user),
                            onServer = messaging::originalOnServer,
                            keeping = { m, i -> messaging.askHoldings(m, i); messaging.mediaKeeping(m, i) },
                            serverParts = { m, i -> messaging.serverParts(m, i) },
                            back = ::pop,
                            crop = if (!message.deleted) { i -> cropSent(message, i) } else null,
                            showFirst = if (message.outgoing && !message.deleted) { i ->
                                messaging.showFirst(message.id, i) { done ->
                                    recropped++
                                    messages.post(resources.getString(if (done) R.string.media_first_done else R.string.media_first_failed))
                                }
                            } else null,
                            setSquare = if (message.outgoing && !message.deleted) { i, square ->
                                messaging.setSquare(message.id, i, square) { done ->
                                    recropped++
                                    messages.post(resources.getString(if (!done) R.string.media_shape_failed else if (square) R.string.media_square_done else R.string.media_whole_done))
                                }
                            } else null,
                            comments = stack.getOrNull(stack.size - 2) == "chat/${message.user}",
                            // Only over the chat it is in, which keeps my push's run and the camera under it.
                            push = if (stack.getOrNull(stack.size - 2) != "chat/${message.user}") null else { shown ->
                                com.chencohen.ptt.ui.contacts.FilmPush(
                                    message.user, messaging, shown, press = { pressOrUnlock(message.user) },
                                    micDenied = { messages.post(resources.getString(R.string.talk_mic_denied)) },
                                )
                            },
                        )
                        }
                    }
                }
            val top = stack.lastOrNull()
            // A picture opened from a chat is drawn over it (the chat stays under), so it grows out of its place in
            // the chat and shrinks back into it (2026-11-28, hen: "seamless transition between chat and the image").
            val viewing = top?.takeIf { it.startsWith("view/") && stack.size >= 2 && stack[stack.size - 2].startsWith("chat/") }
            val page = if (viewing != null) stack[stack.size - 2] else top
            // A chat on top is a layer of its own over the page under it (home, mostly), so the two can be on screen
            // together while it comes and goes (2026-11-29, hen: "the transition exit and enter the chat should feel
            // seamless"; it was a swap of one page for the other in one frame, with the chat's header and messages
            // then moving by themselves over an empty page).
            val chatPage = page?.takeIf { it.startsWith("chat/") && it.length > 5 }
            val underPage = if (chatPage != null) stack.getOrNull(stack.size - (if (viewing != null) 3 else 2)) else page
            // Worked out here, in the frame the chat first shows, so that frame is already the move's first: a chat
            // put on top of the page that was showing comes in; anything else (the app opening on a chat, another
            // chat in its place) is there at once.
            if (chatMove.first || chatMove.chat != chatPage) {
                val comes = chatPage != null && !chatMove.first && !chatMove.snapNext && chatMove.page == underPage
                chatMove.fromRow = comes && com.chencohen.ptt.ui.contacts.TalkTabMove.waits(chatPage.removePrefix("chat/"))
                chatMove.shown = if (comes) 0f else 1f
                chatMove.moving = comes
                chatMove.closing = false
                chatMove.dragging = false
                chatMove.chat = chatPage
                chatMove.snapNext = false
            }
            chatMove.first = false
            chatMove.page = page
            LaunchedEffect(chatPage, chatMove.closing, chatMove.dragging) {
                if (chatPage == null || chatMove.dragging) return@LaunchedEffect
                val to = if (chatMove.closing) 0f else 1f
                if (chatMove.shown != to) {
                    // What joins the screen for the move (the chat coming, or the page under one leaving) is built
                    // and drawn first, unseen, and only then the clock starts: the frame that builds a whole page is
                    // a long one, and a clock already running jumped over it (the move began part of the way in).
                    chatMove.moving = true
                    repeat(2) { androidx.compose.runtime.withFrameNanos { } }
                    androidx.compose.animation.core.animate(
                        chatMove.shown, to,
                        animationSpec = androidx.compose.animation.core.tween(com.chencohen.ptt.ui.contacts.ChatMove.MS, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                    ) { v, _ -> chatMove.shown = v }
                }
                // Gone from view: now off the stack. The page under it is already drawn, so nothing changes then.
                if (chatMove.closing) saved = pages(saved).dropLast(1).joinToString("\n") else chatMove.moving = false
            }
            // The page under a chat is built only while the chat moves (or Back is being swiped), and the move's steps
            // only redraw the two layers: nothing is built again as it goes.
            val underShown = chatMove.moving
            @Composable
            fun Page(page: String?) {
            val name = page.orEmpty()
            val pageUser = page?.substringAfter('/', "")?.takeIf { it.isNotEmpty() }
            when {
                page == null -> HomeScreen(
                    state = HomeState(state.health, state.device?.user, messagingState, (updates as? com.chencohen.ptt.update.UpdateState.Available)?.release, playUpdate),
                    actions = HomeActions(
                        openSettings = { push("settings") },
                        registerAgain = onRegisterAgain,
                        newChat = { push("new") },
                        reviewRequest = { push("review/$it") },
                        inviteFamily = { push("invite") },
                        openContact = { push("chat/$it") },
                        openSafety = { push("safety/$it") },
                        openGroup = { push("group/$it") },
                        replaceIdentityKey = {
                            messaging.replaceIdentityKey { result ->
                                if (result is ContactResult.Failed) messages.post(resources.getString(R.string.contact_failed, result.message))
                            }
                        },
                        linkHere = {
                            scanQrCode(context, { text ->
                                messaging.linkWithScanned(text) { ok -> if (!ok) messages.post(resources.getString(R.string.chats_link_wrong_code)) }
                            }) { messages.post(resources.getString(R.string.add_scan_failed)) }
                        },
                        call = ::call,
                        chatName = chatName,
                        shareCall = { file -> com.chencohen.ptt.ui.calls.shareCall(context, file) },
                        playKept = ::playKept,
                        saveKept = ::saveKept,
                        setPushVideo = { chat, on -> onTalkSettings(messagingState.talkSettings.withVideoFor(chat, on)) },
                        setMyGender = { g -> messaging.setMyGender(g) },
                        warmCamera = messaging::warmCamera,
                        setHere = messaging::setHere,
                        pressTalk = { chat -> pressOrUnlock(chat) },
                        releaseTalk = { messaging.releaseTalk(true) },
                        quickTalkShown = { chat ->
                            val talk = messaging.state.value.talkSettings
                            if (talk.quickTalkPage != chat) messaging.setTalkSettings(talk.copy(quickTalkPage = chat))
                        },
                        micDenied = { messages.post(resources.getString(R.string.talk_mic_denied)) },
                        talkChat = { c, h, s ->
                            // The Talk tab: the chat's own bottom, its writing bubble naming the chat and opening it to write.
                            ChatScreenFor(c, h, s, writeHint = resources.getString(R.string.talk_reply_to, chatName(c))) {
                                com.chencohen.ptt.ui.contacts.ChatHandover.landing.value = com.chencohen.ptt.ui.contacts.ChatHandover.Landing(c, "", System.currentTimeMillis(), write = true)
                                com.chencohen.ptt.ui.contacts.TalkTabMove.go(c)
                                push("chat/$c")
                            }
                        },
                        playClip = messaging::playClip,
                        stopClip = messaging::stopPlaying,
                        sendText = { chat, body ->
                            messaging.sendText(chat, body) { result ->
                                if (result is ContactResult.Failed) messages.post(resources.getString(R.string.contact_failed, result.message))
                            }
                            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch { runCatching { com.chencohen.ptt.markReadFromNotification(context, chat) } }
                        },
                        update = ::updateTo,
                        playUpdate = { com.chencohen.ptt.PlayUpdates.update(activityContext) },
                        archive = ::archive,
                        openArchive = { push("archive") },
                        openPage = ::openPage,
                    ),
                )
                name == "archive" -> com.chencohen.ptt.ui.contacts.Isolated {
                    val me = state.device?.user.orEmpty()
                    com.chencohen.ptt.ui.talk.ArchivePage(
                        items = talkItems(messagingState, me, stringResource(R.string.group_unnamed)).let { all ->
                            val archived = archivedChats(messagingState, all.map { it.chat }).toSet()
                            all.filter { it.chat in archived }
                        },
                        back = ::pop,
                        open = { c -> push("chat/$c") },
                        unarchive = { c -> archive(c, false) },
                        openPage = ::openPage,
                    )
                }
                name == "settings" -> com.chencohen.ptt.ui.contacts.Isolated {
                    val settingsState by settings.state.collectAsStateWithLifecycle()
                    SettingsScreen(
                        state = settingsState,
                        back = ::pop,
                        refresh = settings::refresh,
                        registerAgain = onRegisterAgain,
                        linkPhone = { push("devices") },
                        openProfile = { push("profile") },
                        openPrivacy = { push("privacysettings") },
                        openNotifications = { push("notificationsettings") },
                        openTalk = { push("talksettings") },
                        openCalls = { push("callsettings") },
                        openChatColors = { push("chatcolors") },
                        openStorage = { push("storagesettings") },
                        openBackup = { push("backup") },
                        backup = messaging.backup.collectAsStateWithLifecycle().value,
                        openUpdates = { push("appupdates") },
                        openServer = { push("serverinfo") },
                        openAdvanced = { push("advancedsettings") },
                        updates = updates,
                        playUpdate = playUpdate,
                        myEmail = messaging.myEmail,
                    )
                }
                name == "profile" -> com.chencohen.ptt.ui.contacts.Isolated {
                    val settingsState by settings.state.collectAsStateWithLifecycle()
                    com.chencohen.ptt.ui.settings.ProfileScreen(
                        user = settingsState.device?.user,
                        back = ::pop,
                        openPicture = { push("picture") },
                        myEmail = messaging.myEmail,
                        setMyEmail = { email -> messaging.setMyEmail(email) },
                        myGender = messaging.myGender,
                        setMyGender = { g ->
                            messaging.setMyGender(g)
                            com.chencohen.ptt.ui.settings.GenderAsked.mark(context)
                            com.chencohen.ptt.Gendered.applyMine(context, g)
                        },
                    )
                }
                name == "privacysettings" -> com.chencohen.ptt.ui.contacts.Isolated {
                    var presenceVisible by remember { mutableStateOf<Boolean?>(messaging.presenceVisible) }
                    var hearVisible by remember { mutableStateOf<Boolean?>(messaging.hearVisible) }
                    com.chencohen.ptt.ui.settings.PrivacySettingsScreen(
                        settings = messagingState.talkSettings,
                        change = { new -> onTalkSettings(new) },
                        back = ::pop,
                        presenceVisible = presenceVisible,
                        setPresenceVisible = { visible ->
                            presenceVisible = null
                            messaging.setPresenceVisible(visible) { shown ->
                                presenceVisible = shown ?: messaging.presenceVisible
                                if (shown == null) messages.post(resources.getString(R.string.settings_presence_failed))
                            }
                        },
                        hearVisible = hearVisible,
                        setHearVisible = { visible ->
                            hearVisible = null
                            messaging.setHearVisible(visible) { shown ->
                                hearVisible = shown ?: messaging.hearVisible
                                if (shown == null) messages.post(resources.getString(R.string.settings_hear_failed))
                            }
                        },
                        openStatus = { push("statussettings") },
                        contacts = messagingState.contacts,
                        roads = messaging.roads.collectAsStateWithLifecycle().value,
                        refreshRoads = messaging::refreshRoads, getRoads = messaging::fetchRoads, deleteRoads = messaging::deleteRoads,
                    )
                }
                name == "notificationsettings" -> com.chencohen.ptt.ui.settings.NotificationSettingsScreen(
                    settings = messagingState.talkSettings,
                    back = ::pop,
                    change = { new -> onTalkSettings(new) },
                )
                name == "chatcolors" || name.startsWith("chatcolors/") -> {
                    // Every chat's (Settings) or one chat's (its page): the same card.
                    val chat = if (name == "chatcolors") com.chencohen.ptt.messaging.GLOBAL_COLORS else name.removePrefix("chatcolors/")
                    com.chencohen.ptt.ui.style.SettingsScaffold(
                        if (name == "chatcolors") stringResource(R.string.chat_colors) else chatName(chat),
                        ::pop,
                    ) {
                        com.chencohen.ptt.ui.talk.ChatColorsCard(chat, messagingState.talkSettings, onTalkSettings)
                    }
                }
                name == "appupdates" -> com.chencohen.ptt.ui.settings.AppUpdatesScreen(
                    back = ::pop,
                    updates = updates,
                    checkUpdates = { com.chencohen.ptt.AppUpdates.check(app) },
                    update = ::updateTo,
                    automaticUpdates = automaticUpdates,
                    setAutomaticUpdates = { on -> com.chencohen.ptt.AppUpdates.setAutomatic(app, on) },
                    playUpdate = playUpdate,
                    checkPlayUpdate = { com.chencohen.ptt.PlayUpdates.refresh(app) },
                    playUpdateAction = { com.chencohen.ptt.PlayUpdates.update(activityContext) },
                )
                name == "serverinfo" -> com.chencohen.ptt.ui.contacts.Isolated {
                    val settingsState by settings.state.collectAsStateWithLifecycle()
                    com.chencohen.ptt.ui.settings.ServerScreen(settingsState, ::pop, settings::refresh)
                }
                name == "advancedsettings" -> com.chencohen.ptt.ui.settings.AdvancedSettingsScreen(
                    settings = messagingState.talkSettings,
                    back = ::pop,
                    change = { new -> onTalkSettings(new) },
                    useRecommended = {
                        messaging.useRecommendedSettings()
                        messages.post(resources.getString(R.string.advanced_recommended_done))
                    },
                )
                name == "talksettings" -> com.chencohen.ptt.ui.contacts.Isolated {
                    val chats = com.chencohen.ptt.messaging.ChatPicks.contacts(messagingState.contacts).map { it.user to nameOf(it.user) } +
                        messagingState.groups.filter { com.chencohen.ptt.messaging.ChatPicks.canPick(it, state.device?.user.orEmpty()) }.map { it.chat to groupName(it) }
                    com.chencohen.ptt.ui.settings.TalkSettingsScreen(
                        settings = messagingState.talkSettings,
                        chats = chats,
                        back = ::pop,
                        change = { new -> onTalkSettings(new) },
                    )
                }
                name == "callsettings" -> com.chencohen.ptt.ui.settings.CallSettingsScreen(
                    settings = messagingState.talkSettings,
                    back = ::pop,
                    change = { new -> onTalkSettings(new) },
                    openSaving = { push("savingcalls") },
                    openLayout = { push("videolayout") },
                )
                name == "statussettings" -> com.chencohen.ptt.ui.settings.StatusSettingsScreen(
                    settings = messagingState.talkSettings,
                    own = messagingState.ownStatus,
                    nameOf = nameOf,
                    back = ::pop,
                    change = { new -> onTalkSettings(new) },
                )
                name == "videolayout" -> com.chencohen.ptt.ui.settings.VideoLayoutScreen(back = ::pop)
                name == "storagesettings" -> com.chencohen.ptt.ui.settings.StorageSettingsScreen(
                    settings = messagingState.talkSettings,
                    used = messaging::cacheBytes,
                    back = ::pop,
                    openServer = { push("serverfiles") },
                    change = { new -> onTalkSettings(new) },
                    waiting = messaging::waitingUploads,
                    openWaiting = { push("waitinguploads") },
                )
                name == "backup" -> com.chencohen.ptt.ui.settings.BackupScreen(
                    state = messaging.backup.collectAsStateWithLifecycle().value,
                    link = openedJournalLink,
                    linkTaken = onJournalLinkTaken,
                    back = ::pop,
                    refresh = messaging::refreshBackup,
                    glance = messaging::glanceBackup,
                    connect = messaging::connectJournal,
                    disconnect = messaging::disconnectJournal,
                    pause = messaging::pauseBackup,
                    clearError = messaging::clearBackupError,
                )
                name == "waitinguploads" -> com.chencohen.ptt.ui.settings.WaitingUploadsScreen(
                    load = messaging::waitingUploads,
                    done = messaging.uploadDone,
                    uploadNow = messaging::uploadNow,
                    chatName = chatName,
                    back = ::pop,
                )
                name == "serverfiles" -> com.chencohen.ptt.ui.settings.ServerFilesScreen(
                    load = messaging::serverFiles,
                    delete = { item -> messaging.deleteFromServer(item) },
                    chatName = chatName,
                    back = ::pop,
                )
                name == "savingcalls" -> com.chencohen.ptt.ui.settings.SavingCallsScreen(
                    settings = messagingState.talkSettings,
                    back = ::pop,
                    change = { new -> onTalkSettings(new) },
                )
                name == "devices" -> com.chencohen.ptt.ui.contacts.Isolated {
                    // Read each time the page opens; a removed phone leaves the list once the server says so.
                    var view by remember { mutableStateOf<DevicesView>(DevicesView.Loading) }
                    fun load() {
                        messaging.loadDevices { devices, error ->
                            view = devices?.let { DevicesView.Showing(it) } ?: DevicesView.Failed(error.orEmpty())
                        }
                    }
                    LaunchedEffect(Unit) { load() }
                    DevicesScreen(
                        view = view,
                        now = System.currentTimeMillis(),
                        back = ::pop,
                        again = {
                            view = DevicesView.Loading
                            load()
                        },
                        revoke = { device ->
                            (view as? DevicesView.Showing)?.let { view = it.copy(revoking = device.deviceNumber) }
                            messaging.revokeDevice(device.deviceNumber) { error ->
                                messages.post(
                                    if (error == null) resources.getString(R.string.devices_removed, device.name)
                                    else resources.getString(R.string.devices_remove_failed, error),
                                )
                                load()
                            }
                        },
                        linkPhone = { push("link") },
                    )
                }
                name == "link" -> com.chencohen.ptt.ui.contacts.Isolated {
                    // A new code each time the page opens; the phone linked with it shows once its answer went out.
                    var view by remember { mutableStateOf<LinkPhoneView>(LinkPhoneView.Loading) }
                    val linkedBefore = remember { messagingState.linkedDevice }
                    fun make() {
                        view = LinkPhoneView.Loading
                        messaging.makeLinkCode { code, error ->
                            view = code?.let { LinkPhoneView.Showing(it) } ?: LinkPhoneView.Failed(error.orEmpty())
                        }
                    }
                    LaunchedEffect(Unit) { make() }
                    LaunchedEffect(messagingState.linkedDevice) {
                        val device = messagingState.linkedDevice
                        if (device != null && device != linkedBefore) view = LinkPhoneView.Linked(device)
                    }
                    LinkPhoneScreen(view, back = ::pop, again = ::make)
                }
                name.startsWith("view/") -> Viewer(name)
                name == "share" -> com.chencohen.ptt.ui.media.ShareToScreen(
                    count = sharing.size,
                    contacts = messagingState.contacts,
                    groups = messagingState.groups,
                    me = state.device?.user.orEmpty(),
                    conversations = messagingState.conversations,
                    back = {
                        sharing = emptyList()
                        pop()
                    },
                    pick = { chat ->
                        shareIn(chat, sharing)
                        sharing = emptyList()
                        saved = "chat/$chat"
                    },
                )
                name == "new" -> NewChatScreen(
                    contacts = messagingState.contacts,
                    back = ::pop,
                    addContact = { push("someone") },
                    openContact = { push("chat/$it") },
                    newGroup = { push("newgroup") },
                )
                name == "someone" -> com.chencohen.ptt.ui.contacts.Isolated {
                    val pairingState by pairing.state.collectAsStateWithLifecycle()
                    DisposableEffect(page) { onDispose { pairing.clearLookup() } }
                    com.chencohen.ptt.ui.contacts.AddSomeoneScreen(
                        state = pairingState,
                        actions = com.chencohen.ptt.ui.contacts.AddSomeoneActions(
                            back = ::pop,
                            lookUp = pairing::lookUp,
                            clear = pairing::clearLookup,
                            ask = pairing::ask,
                            invite = { email -> push("invite/$email") },
                            open = { push("chat/$it") },
                            inPerson = { push("add") },
                        ),
                    )
                }
                name == "newgroup" -> com.chencohen.ptt.ui.contacts.Isolated {
                    var busy by remember { mutableStateOf(false) }
                    val pairingState by pairing.state.collectAsStateWithLifecycle()
                    DisposableEffect(page) { onDispose { pairing.clearLookup() } }
                    NewGroupScreen(
                        people = com.chencohen.ptt.ui.groups.GroupPeople(messagingState.contacts, pairingState.suggestions, pairingState.lookup, pairing::lookUp, pairing::clearLookup),
                        back = ::pop,
                        busy = busy,
                        create = { groupName, picture, members, inviteEmail ->
                            busy = true
                            messaging.createGroup(groupName, picture, members) { chat, error ->
                                busy = false
                                val id = chat?.let { Group.idOf(it) }
                                when {
                                    chat == null -> messages.post(resources.getString(R.string.contact_failed, error.orEmpty()))
                                    // Someone not on Talk: the invite to Talk and this group, over the new chat.
                                    inviteEmail != null && id != null -> saved = "chat/$chat\ngroupinvite/$id/$inviteEmail"
                                    else -> saved = "chat/$chat"
                                }
                            }
                        },
                    )
                }
                name == "picture" -> com.chencohen.ptt.ui.face.FacePickerScreen(onboarding = false, done = ::pop)
                name == "welcomepicture" -> com.chencohen.ptt.ui.face.FacePickerScreen(onboarding = true, done = ::pop)
                // A face for a contact who has none (2026-12-07, hen; FaceGift).
                name.startsWith("facefor/") && pageUser != null -> com.chencohen.ptt.ui.face.FacePickerScreen(
                    onboarding = false, done = ::pop, forUser = pageUser,
                    forName = messagingState.contacts.firstOrNull { it.user == pageUser }?.name ?: pageUser,
                )
                name.startsWith("groupadd/") && pageUser != null -> com.chencohen.ptt.ui.contacts.Isolated {
                    val group = messagingState.groups.firstOrNull { it.id == pageUser }
                    var busy by remember { mutableStateOf(false) }
                    val pairingState by pairing.state.collectAsStateWithLifecycle()
                    DisposableEffect(page) { onDispose { pairing.clearLookup() } }
                    AddMembersScreen(
                        people = com.chencohen.ptt.ui.groups.GroupPeople(messagingState.contacts, pairingState.suggestions, pairingState.lookup, pairing::lookUp, pairing::clearLookup),
                        inGroup = group?.let { g -> (g.members + g.invited).map { it.user }.toSet() }.orEmpty(),
                        back = ::pop,
                        invite = { email -> push("groupinvite/$pageUser/$email") },
                        busy = busy,
                        add = { users ->
                            busy = true
                            messaging.inviteToGroup(pageUser, users) { result ->
                                busy = false
                                when (result) {
                                    ContactResult.Done -> pop()
                                    is ContactResult.Failed -> messages.post(resources.getString(R.string.contact_failed, result.message))
                                }
                            }
                        },
                    )
                }
                name.startsWith("group/") && pageUser != null -> com.chencohen.ptt.ui.contacts.Isolated {
                    val id = pageUser
                    val group = messagingState.groups.firstOrNull { it.id == id }
                    LaunchedEffect(id) { messaging.refreshGroups() }
                    fun report(result: ContactResult, then: () -> Unit = {}) {
                        when (result) {
                            ContactResult.Done -> then()
                            is ContactResult.Failed -> messages.post(resources.getString(R.string.contact_failed, result.message))
                        }
                    }
                    GroupScreen(
                        me = state.device?.user.orEmpty(),
                        group = group,
                        contacts = messagingState.contacts,
                        actions = GroupActions(
                            back = ::pop,
                            accept = { messaging.acceptGroup(id) { report(it) { saved = "chat/${Group.chatOf(id)}" } } },
                            decline = { messaging.leaveGroup(id) { report(it, ::home) } },
                            rename = { newName, picture -> messaging.renameGroup(id, newName, picture) { report(it) } },
                            addMembers = { push("groupadd/$id") },
                            remove = { user ->
                                messages.post(resources.getString(R.string.group_remove_confirm, user), resources.getString(R.string.group_remove)) {
                                    messaging.removeFromGroup(id, user) { report(it) }
                                }
                            },
                            openMember = { user ->
                                if (messagingState.contacts.any { it.user == user }) push("contact/$user") else push("someone")
                            },
                            // One who isn't a contact: asked at once (2026-12-06, hen: no QR code needed).
                            askMember = { user ->
                                pairing.ask(user, null)
                                messages.post(resources.getString(R.string.group_member_asked, user))
                            },
                            leave = {
                                messages.post(resources.getString(R.string.group_leave_confirm), resources.getString(R.string.group_leave)) {
                                    messaging.leaveGroup(id) { report(it) }
                                }
                            },
                            delete = {
                                messages.post(resources.getString(R.string.group_delete_confirm), resources.getString(R.string.group_delete)) {
                                    messaging.deleteGroup(id) { report(it, ::home) }
                                }
                            },
                            setNotifyOnly = { on -> setNotifyOnly(Group.chatOf(id), on) },
                            setLiveTyping = { on -> setLiveTyping(Group.chatOf(id), on) },
                            setDirection = { d -> onTalkSettings(messagingState.talkSettings.withDirection(Group.chatOf(id), d)) },
                        ),
                        talk = messagingState.talkSettings,
                        setTalk = onTalkSettings,
                        openColors = { push("chatcolors/${Group.chatOf(id)}") },
                        storage = {
                            com.chencohen.ptt.ui.media.ChatStorageCard(Group.chatOf(id), messaging::chatStorage, messaging::clearChatStorage, messaging::originalRequests, nameOf)
                        },
                    )
                }
                name == "invite" || name.startsWith("invite/") || name.startsWith("groupinvite/") -> com.chencohen.ptt.ui.contacts.Isolated {
                    val pairingState by pairing.state.collectAsStateWithLifecycle()
                    DisposableEffect(page) { onDispose { pairing.clearInvite() } }
                    LaunchedEffect(page) { pairing.refreshWaiting() }
                    // invite/<email> (Add someone, nobody has it), groupinvite/<group>/<email> (a group by email).
                    val inviteGroup = if (name.startsWith("groupinvite/")) name.removePrefix("groupinvite/").substringBefore('/') else null
                    val inviteEmail = when {
                        inviteGroup != null -> name.removePrefix("groupinvite/").substringAfter('/')
                        name.startsWith("invite/") -> name.removePrefix("invite/")
                        else -> ""
                    }
                    InviteScreen(
                        state = pairingState,
                        initialEmail = inviteEmail,
                        actions = InviteActions(
                            back = ::pop,
                            make = { who, email -> if (inviteGroup != null) pairing.makeGroupInvite(who, email, inviteGroup) else pairing.makeFamilyInvite(who, email) },
                            // The invite's message: a family invite's short line with its link (the passcode is in
                            // it), else sharedLogic's InviteMessage. This phone sends it; the server sends no mail.
                            share = { invite ->
                                val (subject, body) = inviteText(context, invite)
                                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(Intent.EXTRA_SUBJECT, subject)
                                    .putExtra(Intent.EXTRA_TEXT, body)
                                context.startActivity(Intent.createChooser(send, resources.getString(R.string.invite_share)))
                            },
                            email = { invite ->
                                val to = invite.email.orEmpty()
                                val message = invite.message(inviteDate(invite.expiresAt))
                                // ACTION_SENDTO with mailto: only mail apps answer it, and the user's own app sends it
                                // from their address. The URI carries To, subject and body; the extras too, for apps
                                // that read only those.
                                val mail = Intent(Intent.ACTION_SENDTO, android.net.Uri.parse(message.mailto(to)))
                                    .putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
                                    .putExtra(Intent.EXTRA_SUBJECT, message.subject)
                                    .putExtra(Intent.EXTRA_TEXT, message.body)
                                try {
                                    context.startActivity(mail)
                                } catch (_: android.content.ActivityNotFoundException) {
                                    messages.post(resources.getString(R.string.invite_no_mail_app))
                                }
                            },
                            copy = { invite ->
                                val (subject, body) = inviteText(context, invite)
                                val clipboard = context.getSystemService(ClipboardManager::class.java)
                                clipboard?.setPrimaryClip(ClipData.newPlainText(subject, body))
                                messages.post(resources.getString(R.string.invite_copied))
                            },
                            cancel = { id -> pairing.cancelInvite(id) },
                            another = pairing::clearInvite,
                        ),
                    )
                }
                name == "add" || name == "join" || name.startsWith("review/") -> com.chencohen.ptt.ui.contacts.Isolated {
                    val pairingState by pairing.state.collectAsStateWithLifecycle()
                    DisposableEffect(page) {
                        pairing.open()
                        if (pageUser != null) pairing.review(pageUser)
                        if (name == "join") {
                            openedPairLink?.let(pairing::scanned)
                            onPairLinkTaken()
                        }
                        onDispose { pairing.leave() }
                    }
                    AddContactScreen(
                        state = pairingState,
                        user = state.device?.user,
                        actions = AddContactActions(
                            back = ::pop,
                            retryCode = pairing::open,
                            scan = { scanQrCode(context, pairing::scanned) { messages.post(resources.getString(R.string.add_scan_failed)) } },
                            invite = { push("invite") },
                            pair = pairing::pair,
                            accept = pairing::accept,
                            decline = {
                                pairing.decline()
                                pop()
                            },
                            backToCode = pairing::back,
                            done = ::home,
                            message = { user -> saved = "chat/$user" },
                            undo = pairing::undo,
                        ),
                    )
                }
                name.startsWith("chat/") && pageUser != null -> com.chencohen.ptt.ui.contacts.Isolated {
                    val user = pageUser
                    // On screen: what comes in is read at once; gone, notifications again.
                    // On screen by the user's doing (opened, or the app brought back on it): the floating chat, if it was
                    // dismissed for this conversation, may come again.
                    androidx.lifecycle.compose.LifecycleResumeEffect(user) {
                        com.chencohen.ptt.QuickReplyWindow.chatOpened(user)
                        onPauseOrDispose { }
                    }
                    DisposableEffect(user) {
                        // Showing(CHAT): its own buttons are here, so the floating window shows nothing over it; leaving
                        // it while someone is live in it, the floating window shows them (2026-11-27, hen), in the same
                        // step (FloatingStore; refactor step 3: nothing told by hand, nothing waits).
                        messaging.openChat(user)
                        messaging.refreshPresence()
                        onDispose { messaging.openChat(null) }
                    }
                    LaunchedEffect(messagingState.unread[user]) { if ((messagingState.unread[user] ?: 0) > 0) messaging.openChat(user) }
                    ChatScreenFor(user)
                }
                name.startsWith("contact/") && pageUser != null -> com.chencohen.ptt.ui.contacts.Isolated {
                    val user = pageUser
                    // Send enrollment link shows only for the server's admins (me.admin).
                    var admin by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) { messaging.isAdmin { admin = it } }
                    val shareContext = androidx.compose.ui.platform.LocalContext.current
                    ContactScreen(
                        user = user,
                        contact = messagingState.contacts.firstOrNull { it.user == user },
                        actions = ContactActions(
                            back = ::pop,
                            rename = { name -> messaging.renameContact(user, name) },
                            setEmail = { email -> messaging.setContactEmail(user, email) },
                            acceptKeyChange = { messaging.acceptKeyChange(user) },
                            openSafetyNumber = { push("safety/$user") },
                            setBlocked = { blocked ->
                                messaging.setBlocked(user, blocked) { result ->
                                    messages.post(
                                        when (result) {
                                            ContactResult.Done -> resources.getString(if (blocked) R.string.contact_done_blocked else R.string.contact_done_unblocked, user)
                                            is ContactResult.Failed -> resources.getString(R.string.contact_failed, result.message)
                                        },
                                    )
                                }
                            },
                            // Removing is asked for in the message bar, Journal's way instead of a dialog.
                            unpair = {
                                messages.post(resources.getString(R.string.contact_unpair_confirm, user), resources.getString(R.string.contact_unpair_action)) {
                                    messaging.unpair(user) { result ->
                                        when (result) {
                                            ContactResult.Done -> {
                                                messages.post(resources.getString(R.string.contact_done_unpaired, user))
                                                home()
                                            }
                                            is ContactResult.Failed -> messages.post(resources.getString(R.string.contact_failed, result.message))
                                        }
                                    }
                                }
                            },
                            setNotifyOnly = { on -> setNotifyOnly(user, on) },
                            setUrgentThroughDnd = { on ->
                                val talk = messagingState.talkSettings
                                messaging.setTalkSettings(com.chencohen.ptt.messaging.ChatSwitches.with(talk, com.chencohen.ptt.messaging.ChatSwitch.URGENT_THROUGH_DND, user, on))
                            },
                            setUrgentLoud = { on ->
                                val talk = messagingState.talkSettings
                                messaging.setTalkSettings(com.chencohen.ptt.messaging.ChatSwitches.with(talk, com.chencohen.ptt.messaging.ChatSwitch.URGENT_LOUD, user, on))
                            },
                            setUrgentLoudLevel = { level -> messaging.setTalkSettings(messagingState.talkSettings.copy(urgentLoudLevel = com.chencohen.ptt.messaging.UrgentRing.level(level))) },
                            setLiveTyping = { on -> setLiveTyping(user, on) },
                            setDirection = { d -> onTalkSettings(messagingState.talkSettings.withDirection(user, d)) },
                            openStatusSettings = { push("statussettings") },
                            openColors = { push("chatcolors/$user") },
                            makeFace = { push("facefor/$user") },
                            sendEnrollmentLink = {
                                messaging.makeEnrollmentLink(user) { link, error ->
                                    if (link == null) {
                                        messages.post(resources.getString(R.string.contact_enroll_link_failed, error.orEmpty()))
                                    } else {
                                        val name = messagingState.contacts.firstOrNull { it.user == user }?.name ?: user
                                        val until = android.text.format.DateFormat.getTimeFormat(shareContext).format(java.util.Date(link.expiresAt))
                                        val text = resources.getString(R.string.contact_enroll_link_message, name, link.code, until)
                                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                                            .putExtra(android.content.Intent.EXTRA_TEXT, text)
                                        shareContext.startActivity(android.content.Intent.createChooser(send, resources.getString(R.string.contact_enroll_link)))
                                    }
                                }
                            },
                        ),
                        admin = admin,
                        faceOffer = messagingState.contacts.firstOrNull { it.user == user }?.let {
                            com.chencohen.ptt.messaging.FaceGift.offer(it, com.chencohen.ptt.myUser(shareContext), messagingState.pictures.containsKey(user))
                        } ?: com.chencohen.ptt.messaging.FaceGift.Offer.NONE,
                        talk = messagingState.talkSettings,
                        setTalk = onTalkSettings,
                        storage = {
                            com.chencohen.ptt.ui.media.ChatStorageCard(user, messaging::chatStorage, messaging::clearChatStorage, messaging::originalRequests, nameOf)
                        },
                        versions = messagingState.versions[user].orEmpty(),
                        battery = messagingState.battery[user],
                        status = com.chencohen.ptt.messaging.StatusRules.shown(messagingState.status[user], System.currentTimeMillis()),
                    )
                }
                name.startsWith("kept/") && pageUser != null && keptCalls[pageUser] != null -> com.chencohen.ptt.ui.contacts.Isolated {
                    val message = keptCalls.getValue(pageUser)
                    var progress by remember(pageUser) { mutableStateOf(0f) }
                    var load by remember(pageUser) { mutableStateOf<com.chencohen.ptt.ui.calls.KeptLoad?>(null) }
                    var saving by remember(pageUser) { mutableStateOf(false) }
                    val keptScope = androidx.compose.runtime.rememberCoroutineScope()
                    LaunchedEffect(pageUser) {
                        load = com.chencohen.ptt.ui.calls.loadKeptCall(context, message, messaging::keptCall, messaging::readBlob, nameOf) { progress = it }
                    }
                    suspend fun saveNow(ready: com.chencohen.ptt.ui.calls.KeptLoad.Ready) {
                        saving = true
                        val result = com.chencohen.ptt.ui.calls.saveKeptCall(context, ready.file, chatName(message.user), message.at)
                        saving = false
                        when (result) {
                            is com.chencohen.ptt.ui.calls.KeptSave.Saved -> {
                                messaging.markCallDownloaded(message.id)
                                messages.post(resources.getString(R.string.kept_saved, result.where), resources.getString(R.string.call_share)) {
                                    com.chencohen.ptt.ui.calls.shareKeptCall(context, result.uri)
                                }
                            }
                            is com.chencohen.ptt.ui.calls.KeptSave.FolderGone -> messages.post(resources.getString(R.string.kept_folder_gone, result.folder), resources.getString(R.string.calls_folder_pick)) {
                                push("callsettings")
                            }
                            com.chencohen.ptt.ui.calls.KeptSave.Failed -> messages.post(resources.getString(R.string.kept_save_failed))
                        }
                    }
                    com.chencohen.ptt.ui.calls.KeptCallScreen(
                        title = chatName(message.user),
                        load = load ?: com.chencohen.ptt.ui.calls.KeptLoad.Getting(progress),
                        back = ::pop,
                        save = {
                            val ready = load as? com.chencohen.ptt.ui.calls.KeptLoad.Ready
                            if (ready != null && !saving) keptScope.launch { saveNow(ready) }
                        },
                        saving = saving,
                        downloaded = message.id in messagingState.talkSettings.downloadedCalls,
                    )
                    // From the call log's Save: once it's ready, save it.
                    LaunchedEffect(load) {
                        val ready = load as? com.chencohen.ptt.ui.calls.KeptLoad.Ready
                        if (ready != null && keptSaveAsked.remove(pageUser)) saveNow(ready)
                    }
                }
                name.startsWith("safety/") && pageUser != null -> com.chencohen.ptt.ui.contacts.Isolated {
                    val user = pageUser
                    val contact = messagingState.contacts.firstOrNull { it.user == user }
                    var load by remember(user) { mutableStateOf<SafetyNumberLoad>(SafetyNumberLoad.Loading) }
                    LaunchedEffect(user, contact?.identityKey) {
                        messaging.safetyNumber(user) { number -> load = number?.let { SafetyNumberLoad.Shown(it) } ?: SafetyNumberLoad.Missing }
                    }
                    SafetyNumberScreen(
                        user = user,
                        load = load,
                        verified = contact?.verified == true,
                        actions = SafetyNumberActions(
                            back = ::pop,
                            scan = {
                                scanQrCode(
                                    context,
                                    { text ->
                                        messaging.verifyScanned(user, text) { same ->
                                            messages.post(resources.getString(if (same) R.string.safety_match else R.string.safety_mismatch, user))
                                        }
                                    },
                                    { messages.post(resources.getString(R.string.add_scan_failed)) },
                                )
                            },
                            setVerified = { messaging.setVerified(user, it) },
                        ),
                    )
                }
                else -> LaunchedEffect(page) { home() }
            }
            }
            // Under: the page itself, or the one a chat is moving over, which draws back a little as the chat comes
            // (not under a chat that rises out of its Talk row: there the chat's own parts start from the tab's).
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    if (chatPage != null && !chatMove.fromRow) {
                        val s = 1f - com.chencohen.ptt.ui.contacts.ChatMove.RECEDE * chatMove.shown
                        scaleX = s
                        scaleY = s
                    }
                },
            ) {
                if (chatPage == null || underShown) Page(underPage)
            }
            // Over it: the whole chat (header, messages, bottom) as one layer, fading in while it comes up a little;
            // up and down only, so Hebrew doesn't mirror it.
            if (chatPage != null) {
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        // Whole a little before the move's end (and until a little after a leave's start), so the two
                        // pages are seen through each other only briefly.
                        alpha = (chatMove.shown / com.chencohen.ptt.ui.contacts.ChatMove.WHOLE).coerceAtMost(1f)
                        if (!chatMove.fromRow) translationY = com.chencohen.ptt.ui.contacts.ChatMove.RISE.toPx() * (1f - chatMove.shown)
                    },
                ) {
                    // Back, the button or the swipe: the swipe draws the move back part of the way as the finger goes;
                    // let go, it runs to its end, and taken back, the chat comes back up. Before the chat's own Back
                    // handlers (a selection, a sheet, the keyboard), which come first.
                    androidx.activity.compose.PredictiveBackHandler(enabled = viewing == null && !chatMove.closing && messagingState.fullScreen == null) { progress ->
                        try {
                            progress.collect { e ->
                                chatMove.dragging = true
                                chatMove.moving = true
                                chatMove.shown = 1f - com.chencohen.ptt.ui.contacts.ChatMove.SWIPE * e.progress
                            }
                            leaveChat()
                            chatMove.dragging = false
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            chatMove.dragging = false
                            throw e
                        }
                    }
                    CompositionLocalProvider(com.chencohen.ptt.ui.contacts.LocalChatMove provides chatMove) { Page(chatPage) }
                }
            }
            if (viewing != null) Viewer(viewing)
            cropping?.let { session ->
                com.chencohen.ptt.ui.media.CropEditor(
                    session.targets, session.start,
                    preview = { m, i -> messaging.mediaPreview(m, i) },
                    done = { crops ->
                        cropping = null
                        if (crops.isNotEmpty()) session.apply(crops)
                    },
                    close = { cropping = null },
                )
            }
            MessageHost(messages, Modifier.align(Alignment.BottomCenter).navigationBarRoom().imePadding().padding(bottom = if (page == null) 88.dp else 16.dp))
            // The floating window is on by default (2026-11-22, hen) but needs "Display over other apps": asked once.
            // Dialogs are windows of their own: none over the lock view.
            if (!wokeForTalk) {
                OverlayAskOnce(messagingState.talkSettings.replyBubble)
                FullScreenAskOnce(messagingState.talkSettings.openOnTalk)
            }
            // A call, over everything (phase 6).
            val callHere = messagingState.call
            LaunchedEffect(callHere?.id, callHere?.phase) {
                val c = callHere ?: return@LaunchedEffect
                if (com.chencohen.ptt.talk.live.BothLive.takesAtOnce(c, com.chencohen.ptt.liveView(context, messagingState))) {
                    // Taken at once, on the call screen (2026-11-26, hen: a push turned into a call opens the call screen).
                    callPermissions(true) { messaging.acceptCall() }
                }
            }
            // The hands-free call at the top of every screen, and the full screen it grows into (2026-12-09, hen: the
            // UI lab's call in the app; docs/screens/calls.md, "The call at the top"): the chat open if someone is
            // hands-free there, else the call the app shows (CallOfLive.shown); full screen is the store's
            // (MessagingState.fullScreen, FullScreen): what it opens on and what its buttons do are decided there.
            val liveNow = com.chencohen.ptt.liveView(context, messagingState)
            val callKeep = remember { com.chencohen.ptt.talk.live.CallChatKeep() }
            var callTick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
            val openChat = chatPage?.removePrefix("chat/")
            // The open chat's push still playing after they stopped keeps its pill until its sound ends, as over other
            // apps (CallOfLive.withPlaying): it left, and the chat's own row drew it again (2026-12-28).
            fun heard(c: String) = liveNow.chat(c).let { if (c == openChat) com.chencohen.ptt.talk.live.CallOfLive.withPlaying(it) else it }
            val found = messagingState.fullScreen?.chat
                ?: openChat?.takeIf { com.chencohen.ptt.talk.live.CallOfLive.onTop(heard(it)) }
                // A push alone too, as in the UI lab, unless the floating bar draws it over this screen.
                ?: com.chencohen.ptt.talk.live.CallOfLive.shown(liveNow, pushes = com.chencohen.ptt.FloatingWindows.floating.bar == null)
            // A call gone for their renewal's gap stays a moment (CallChatKeep); never after a hang-up or my own Stop alone.
            val callNow = System.currentTimeMillis()
            val callChat = callKeep.at(
                found, callNow,
                theirs = { com.chencohen.ptt.talk.live.CallChatKeep.theirs(liveNow.chat(it)) },
                keepable = { !com.chencohen.ptt.talk.live.CallChatKeep.over(liveNow.chat(it), callNow) },
                over = { com.chencohen.ptt.talk.live.CallChatKeep.ended(heard(it), callNow) },
            )
            LaunchedEffect(callKeep.holding, callTick) {
                if (callKeep.holding) { kotlinx.coroutines.delay(callKeep.nextLook(System.currentTimeMillis())); callTick++ }
            }
            // Its call-ended pill drawn (CallEnded.drawn): looked at again once it has left.
            val endedAt = callChat?.let { com.chencohen.ptt.talk.live.CallEnded.drawn(liveNow.chat(it), callNow)?.at }
            LaunchedEffect(endedAt) {
                if (endedAt != null) {
                    kotlinx.coroutines.delay((endedAt + com.chencohen.ptt.talk.live.CallEnded.SHOW_MS + com.chencohen.ptt.talk.live.CallEnded.LATE_MS + com.chencohen.ptt.talk.live.CallEnded.LEAVE_MS + 50 - System.currentTimeMillis()).coerceAtLeast(0L))
                    callTick++
                }
            }
            // The call ending under full screen closes it for good (2026-12-12, hen: "when other end ending the call
            // while i am full screen it closes as expected but opens again"): the open full screen was left set, so
            // the chat's next call drawing (my own run still on, a renewal's gap) grew straight back into it.
            val callWas = remember { arrayOfNulls<String>(1) }
            LaunchedEffect(callChat, endedAt) {
                val was = callWas[0]
                callWas[0] = callChat
                val open = messaging.currentState.fullScreen ?: return@LaunchedEffect
                val gone = was == open.chat && callChat != open.chat
                val ended = endedAt != null && callChat == open.chat && endedAt >= open.openedAt
                if (gone || ended) messaging.closeFullScreen(keepRun = true)
            }
            @Suppress("UNUSED_EXPRESSION") callTick
            val callDrawn = callChat?.takeIf { messagingState.call == null && messagingState.talk.roomCall == null && !inPip }
            // The chat it is drawn for: its own live row draws nothing then, whatever its own state says a moment later.
            androidx.compose.runtime.SideEffect { com.chencohen.ptt.ui.live.CallTopRoom.chat = callDrawn }
            // Over a live film watched on the whole screen its own people show instead (FilmWatch), unless the call is full screen.
            val overFilm = callChat != null && callChat == com.chencohen.ptt.ui.film.OnFilm.watched && messagingState.fullScreen?.chat != callChat
            if (callChat != null && !overFilm && messagingState.call == null && messagingState.talk.roomCall == null && !inPip) {
                val open = messagingState.fullScreen?.takeIf { it.chat == callChat }
                fun floatingAllowed(): Boolean = com.chencohen.ptt.TalkBubble.allowed(context)
                // Shrinking keeps the call (2026-12-09, hen: the chevron goes back to the pill); from the floating
                // window, back to it (the app to the back), the run as it is.
                val minimize = {
                    messaging.closeFullScreen(keepRun = true)
                    if (open?.fromFloating == true && floatingAllowed()) (context as? android.app.Activity)?.moveTaskToBack(true)
                }
                if (open != null) {
                    BackHandler { minimize() }
                    // Home (the app to the back) while full screen shows: the floating window draws the run.
                    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                        if ((context as? android.app.Activity)?.isChangingConfigurations == true) return@LifecycleEventEffect
                        if (messaging.currentState.fullScreen?.chat != callChat) return@LifecycleEventEffect
                        if (floatingAllowed()) messaging.closeFullScreen(keepRun = true)
                    }
                }
                val line = when {
                    chatPage != null -> com.chencohen.ptt.ui.live.CallTopRoom.chatLine
                    page == null -> com.chencohen.ptt.ui.live.CallTopRoom.homeLine
                    else -> null
                } ?: (androidx.compose.foundation.layout.WindowInsets.statusBars.asPaddingValues().calculateTopPadding().value + 64f)
                com.chencohen.ptt.ui.live.CallTop(
                    chat = callChat,
                    live = heard(callChat),
                    title = chatName(callChat),
                    nameOf = nameOf,
                    line = line,
                    full = open != null,
                    onOpen = { messaging.openFullScreen(callChat, fromFloating = false) },
                    onClose = minimize,
                    // Hang up is the floating bar's End call (D16; 2026-11-30, hen: "end call, no mute"): mine ends,
                    // the room is left, they are told; nobody is muted. Then back to where it came from.
                    onHangUp = {
                        if (open != null) {
                            val after = com.chencohen.ptt.talk.live.FullScreen.afterHangUp(open, floatingAllowed())
                            messaging.hangUpFullScreen()
                            if (after == com.chencohen.ptt.talk.live.FullScreen.After.TO_BACK) (context as? android.app.Activity)?.moveTaskToBack(true)
                        } else messaging.endCall(callChat)
                    },
                    // Microphone on: hands-free there (or the camera switched on or off: the same run); off: my
                    // sending stops (FullScreen.media). The camera is asked for first.
                    setOpen = { mic, cam ->
                        if (mic) callPermissions(cam) { allowed -> messaging.fullScreenMedia(true, cam && allowed) }
                        else messaging.fullScreenMedia(false, false)
                    },
                )
            }
            // A push turned into a call (the talk room's own, ChatLive.call), over everything like any call.
            messagingState.talk.roomCall?.let { rc ->
                BackHandler { }
                com.chencohen.ptt.ui.calls.RoomCallScreen(
                    rc, chatName(rc.chat), state.device?.user.orEmpty(),
                    end = { messaging.endRoomCall() },
                    media = { mic, cam -> messaging.setRoomCallMedia(mic, cam) },
                )
            }
            messagingState.call?.let { current ->
                // During a call Back does nothing (the call goes on); once it has ended, Back closes "Call ended".
                BackHandler { if (current.phase == com.chencohen.ptt.calls.CallPhase.ENDED) messaging.dismissEndedCall() }
                // Opening the app on an ended call: it goes at once.
                LaunchedEffect(Unit) { if (current.phase == com.chencohen.ptt.calls.CallPhase.ENDED) messaging.dismissEndedCall() }
                com.chencohen.ptt.ui.calls.CallScreen(
                    call = current,
                    title = chatName(current.chat),
                    nameOf = nameOf,
                    transport = remember { runCatching { com.chencohen.ptt.callTransport(context) }.getOrNull() },
                    actions = com.chencohen.ptt.ui.calls.CallActions(
                        accept = {
                            callPermissions(current.video) { video ->
                                if (current.video && !video) messaging.setCallCamera(false)
                                messaging.acceptCall()
                            }
                        },
                        decline = messaging::declineCall,
                        hangUp = messaging::hangUp,
                        setMicrophone = messaging::setCallMicrophone,
                        setCamera = { on -> if (on) callPermissions(true) { if (it) messaging.setCallCamera(true) } else messaging.setCallCamera(false) },
                        switchCamera = messaging::switchCallCamera,
                        setSaving = messaging::setCallSaving,
                        dismissAsk = messaging::dismissSaveAsk,
                        setView = messaging::setCallView,
                    ),
                    compact = inPip,
                    canSave = current.serverKeeps || messagingState.talkSettings.saveCalls != com.chencohen.ptt.calls.SaveCalls.OFF,
                    statsAllowed = messagingState.talkSettings.videoStats,
                )
            }
        }
    }
}

/** Every chat as the Talk screen shows it, the latest first (ChatList, shared). */
internal fun talkItems(chats: com.chencohen.ptt.messaging.MessagingState, me: String, unnamed: String): List<com.chencohen.ptt.ui.talk.TalkListItem> =
    com.chencohen.ptt.messaging.ChatList.rows(chats, me).map { row ->
        val chat = row.chat
        val g = row.group
        com.chencohen.ptt.ui.talk.TalkListItem(
            chat = chat,
            name = g?.let { com.chencohen.ptt.messaging.ChatNames.group(it) ?: unnamed } ?: row.contact?.name ?: chat,
            group = g != null,
            groupPicture = g?.picture,
            last = row.last,
            unread = row.unread,
            members = g?.readers?.map { it.user }?.filter { it != me }.orEmpty(),
            row = row,
        )
    }

/** The chats of [latestFirst] in the Talk screen's archive, in that order (ChatArchive, 2026-12-16, hen). */
internal fun archivedChats(chats: com.chencohen.ptt.messaging.MessagingState, latestFirst: List<String>): List<String> =
    com.chencohen.ptt.messaging.ChatArchive.archived(chats.talkSettings.archived, latestFirst) { chats.lastMessages[it]?.at }

/**
 * Home: the Talk screen with every contact and group (docs/screens/quick-talk.md; 2026-12-02, hen: "remove call screen
 * and chat screen. every contact will be in talk screen"), my profile circle in its corner (it opens Settings), Offline
 * while the server can't be reached, and the cards (an update, register again, a pair request, linking) at the top of
 * its list. No tabs: the Chats and Calls tabs are gone (a call's entry stays in its chat; a missed one is the red line
 * of its row).
 */
@Composable
internal fun HomeScreen(state: HomeState, actions: HomeActions) {
    val insets = barsRoom()
    val chats = state.messaging
    Box(Modifier.fillMaxSize().background(LibraryColors.Background)) {
        val me = state.user.orEmpty()
        val unnamed = stringResource(R.string.group_unnamed)
        // Every chat, the latest first (ChatList, shared; no pinned chats any more, 2026-12-04, hen).
        val items = talkItems(chats, me, unnamed)
        val contactNames = chats.contacts.associate { c -> c.user to c.name }
        // The chats in the archive (ChatArchive): off the list, behind its "Archive · n" pill.
        val archived = archivedChats(chats, items.map { it.chat })
        // "Empty" only once the chats have had time to come (it flashed at start).
        var waited by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(2_000)
            waited = true
        }
        // The call at the top of the app hangs under the profile's row here (CallTop), and the chats start under it.
        // (The Talk screen's header: 56 dp, QuickTalkHome's Header; the stage and list make the room.)
        androidx.compose.runtime.SideEffect { com.chencohen.ptt.ui.live.CallTopRoom.homeLine = insets.calculateTopPadding().value + 8f + 56f }
        Column(Modifier.fillMaxSize().padding(top = insets.calculateTopPadding() + 8.dp, bottom = insets.calculateBottomPadding())) {
            val nowMs = System.currentTimeMillis()
            com.chencohen.ptt.ui.talk.QuickTalkHome(
                items = items,
                startChat = chats.talkSettings.quickTalkPage,
                me = me,
                talk = chats.talk,
                nameOf = { u -> contactNames[u] ?: u },
                write = { c -> actions.openContact(c) },
                pageShown = actions.quickTalkShown,
                add = actions.newChat,
                loaded = waited || chats.contacts.isNotEmpty() || chats.groups.isNotEmpty(),
                // The chat's own insets are the screen's here (it already keeps clear of the bars).
                modifier = Modifier.weight(1f).consumeWindowInsets(androidx.compose.foundation.layout.WindowInsets.Companion.systemBars),
                cards = { HomeCards(state, actions) },
                setHere = actions.setHere,
                viewing = { c -> viewingIn(chats.viewing, c, nowMs, Group.idOf(c) != null).isNotEmpty() },
                chat = actions.talkChat,
                archived = archived,
                archive = actions.archive,
                openArchive = actions.openArchive,
                openPage = actions.openPage,
            )
        }
        Row(Modifier.align(Alignment.TopStart).statusBarRoom().padding(start = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            ProfileCircle(state.user, actions.openSettings)
            if (state.health == ServerHealth.OFFLINE) {
                Spacer(Modifier.width(8.dp))
                OfflinePill()
            }
        }
    }
}

/**
 * What needs doing, at the top of the Talk screen's list (they were on Chats): register again, an update, how the app
 * should refer to me, linking, another phone holding the keys, keys that couldn't be uploaded, group invitations, pair
 * requests.
 */
@Composable
private fun HomeCards(state: HomeState, actions: HomeActions) {
    val chats = state.messaging
    Column(Modifier.fillMaxWidth()) {
        if (state.health == ServerHealth.REJECTED) {
            HomeCard(
                title = stringResource(R.string.home_rejected_title),
                body = stringResource(R.string.home_rejected_body),
                action = stringResource(R.string.home_rejected_action),
                onAction = actions.registerAgain,
                warning = true,
            )
        }
        state.update?.let { release -> UpdateCard(release, actions.update) }
        // This phone saves its battery (2026-12-22, hen; BatterySaver).
        val saverContext = androidx.compose.ui.platform.LocalContext.current
        com.chencohen.ptt.ui.talk.OwnSaverCard(chats.saver) { com.chencohen.ptt.skipSaving(saverContext) }
        PlayUpdateCard(state.playUpdate, actions.playUpdate)
        // Once, for those who never said how the app should refer to them (2026-11-23, hen; docs/screens/settings.md).
        val homeContext = androidx.compose.ui.platform.LocalContext.current
        var genderAsked by remember { mutableStateOf(com.chencohen.ptt.ui.settings.GenderAsked.asked(homeContext)) }
        if (!genderAsked) {
            com.chencohen.ptt.ui.settings.GenderCard(
                choose = { g ->
                    actions.setMyGender(g)
                    com.chencohen.ptt.ui.settings.GenderAsked.mark(homeContext)
                    com.chencohen.ptt.Gendered.applyMine(homeContext, g)
                    genderAsked = true
                },
                dismiss = {
                    com.chencohen.ptt.ui.settings.GenderAsked.mark(homeContext)
                    genderAsked = true
                },
            )
        }
        if (chats.keys is KeysState.Linking) {
            HomeCard(
                title = stringResource(R.string.chats_linking_title),
                body = stringResource(R.string.chats_linking_body),
                action = "",
                onAction = {},
            )
        }
        if (chats.keys is KeysState.OtherIdentity) {
            HomeCard(
                title = stringResource(R.string.chats_link_here_title),
                body = stringResource(R.string.chats_link_here_body),
                action = stringResource(R.string.chats_link_here_action),
                onAction = actions.linkHere,
            )
            HomeCard(
                title = stringResource(R.string.chats_other_identity_title),
                body = stringResource(R.string.chats_other_identity_body),
                action = stringResource(R.string.chats_other_identity_action),
                onAction = actions.replaceIdentityKey,
                warning = true,
            )
        }
        (chats.keys as? KeysState.Failed)?.let { PageNote(stringResource(R.string.chats_keys_failed, it.message), top = 4, bottom = 4) }
        // Invite family (2026-12-06, hen): from home while there's nobody to talk to; after that from + › Add contact.
        if (chats.contacts.isEmpty() && chats.keys !is KeysState.Linking && chats.keys !is KeysState.OtherIdentity) {
            HomeCard(
                title = stringResource(R.string.home_invite_title),
                body = stringResource(R.string.home_invite_body),
                action = stringResource(R.string.home_invite_action),
                onAction = actions.inviteFamily,
            )
        }
        com.chencohen.ptt.messaging.ChatList.invitations(chats, state.user.orEmpty()).forEach { group ->
            HomeCard(
                title = stringResource(R.string.chats_group_invite_title, group.owner, groupName(group)),
                body = stringResource(R.string.chats_group_invite_body),
                action = stringResource(R.string.chats_group_invite_action),
                onAction = { actions.openGroup(group.id) },
            )
        }
        chats.requests.forEach { request ->
            HomeCard(
                title = stringResource(if (request.asked) R.string.asked_title else R.string.chats_request_title, request.user),
                body = stringResource(if (request.asked) R.string.chats_asked_body else R.string.chats_request_body),
                action = stringResource(R.string.chats_request_action),
                onAction = { actions.reviewRequest(request.user) },
            )
        }
    }
}

/**
 * The Play build's card (docs/design.md, "The Play build"): "Talk 1.5.0 is available", Update; nothing while Play
 * downloads it in the background (Settings shows how far); then it installs by itself, or while something is going on
 * "Talk 1.5.0 is ready to install", Restart.
 */
@Composable
private fun PlayUpdateCard(update: com.chencohen.ptt.update.PlayProgress, onAction: () -> Unit) {
    val version = update.release?.version
    when {
        update.downloaded -> HomeCard(
            title = if (version != null) stringResource(R.string.update_play_ready, version) else stringResource(R.string.update_play_ready_any),
            body = stringResource(R.string.update_play_ready_body),
            action = stringResource(R.string.update_play_restart),
            onAction = onAction,
        )
        update.percent == null && version != null -> HomeCard(
            title = stringResource(R.string.update_available, version),
            body = stringResource(R.string.update_play_card_body),
            action = stringResource(R.string.update_action),
            onAction = onAction,
        )
    }
}

/** "Talk 1.2.0 is available", with Update (docs/design.md, "App updates"). */
@Composable
private fun UpdateCard(release: com.chencohen.ptt.update.AppRelease, update: (com.chencohen.ptt.update.AppRelease) -> Unit) {
    HomeCard(
        title = stringResource(R.string.update_available, release.version),
        body = stringResource(R.string.update_card_body),
        action = stringResource(R.string.update_action),
        onAction = { update(release) },
    )
}

/** The user's own face (2026-11-24, hen), else their first letter in an ink circle; opens Settings. */
@Composable
private fun ProfileCircle(user: String?, onClick: () -> Unit) {
    val label = stringResource(R.string.chats_profile)
    val face = com.chencohen.ptt.ui.face.faceOf("")
    if (face != null) {
        androidx.compose.foundation.Image(
            face, label, contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            modifier = Modifier.size(44.dp).clickable(role = Role.Button, onClick = onClick),
        )
        return
    }
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(LibraryColors.Inverse)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        val letter = user?.let { com.chencohen.ptt.messaging.FaceLetter.of(it) }
        if (letter != null) {
            Text(letter.toString(), color = LibraryColors.OnInverse, style = LibraryType.RowTitle, fontWeight = FontWeight.Bold)
        } else {
            Icon(LibraryIcons.Person, null, tint = LibraryColors.OnInverse, modifier = Modifier.size(22.dp))
        }
    }
}

@Preview
@Composable
private fun ChatsEmptyPreview() {
    TalkTheme { HomeScreen(HomeState(ServerHealth.OK, "hen"), HomeActions()) }
}

@Preview
@Composable
private fun ChatsOfflinePreview() {
    TalkTheme { HomeScreen(HomeState(ServerHealth.OFFLINE, "hen"), HomeActions()) }
}

@Preview
@Composable
private fun ChatsRejectedPreview() {
    TalkTheme { HomeScreen(HomeState(ServerHealth.REJECTED, null), HomeActions()) }
}

@Preview
@Composable
private fun ChatsListPreview() {
    TalkTheme {
        HomeScreen(
            HomeState(
                ServerHealth.OK,
                "hen",
                MessagingState(
                    contacts = listOf(Contact("dana", "", paired = true, addedAt = 2), Contact("avi", "", paired = false, addedAt = 1)),
                    requests = listOf(PairRequest("noa", "", 0)),
                    lastMessages = mapOf("dana" to TextMessage("1", "dana", outgoing = true, body = "Testing the way there", at = 5)),
                ),
            ),
            HomeActions(),
        )
    }
}

/**
 * What an invite goes out as: its subject and text. A family invite (it has the friend's name) is one friendly line and
 * the link, which carries its passcode (2026-12-06, hen); an older kind is InviteMessage's steps, link and code.
 */
internal fun inviteText(context: android.content.Context, invite: com.chencohen.ptt.messaging.MadeInvite): Pair<String, String> {
    val name = invite.name
    if (name == null) {
        val message = invite.message(inviteDate(invite.expiresAt))
        return message.subject to message.body
    }
    val link = com.chencohen.ptt.AppLinks.web(invite.link)
    return context.getString(R.string.family_invite_subject, invite.inviter) to context.getString(R.string.family_invite_message, name, link)
}

/** An invite's last day, as the phone writes a date ("Nov 29, 2026"). */
private fun inviteDate(millis: Long): String =
    java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(millis))

/** Asks once, with a word on why, for "Display over other apps" while the floating window is on without it. */
@Composable
private fun OverlayAskOnce(on: Boolean) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("asked", android.content.Context.MODE_PRIVATE) }
    var asking by remember { mutableStateOf(on && !android.provider.Settings.canDrawOverlays(context) && !prefs.getBoolean("overlay", false)) }
    if (!asking) return
    fun done() {
        prefs.edit().putBoolean("overlay", true).apply()
        asking = false
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = ::done,
        title = { androidx.compose.material3.Text(stringResource(R.string.overlay_ask_title)) },
        text = { androidx.compose.material3.Text(stringResource(R.string.overlay_ask_body)) },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                done()
                runCatching {
                    context.startActivity(
                        android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${context.packageName}")),
                    )
                }
            }) { androidx.compose.material3.Text(stringResource(R.string.overlay_ask_allow)) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = ::done) { androidx.compose.material3.Text(stringResource(R.string.overlay_ask_later)) } },
    )
}

/**
 * Asks once for full-screen notifications while Open Talk when someone talks to me is on without them: on Android 14+
 * they are what surely turns the screen on over the lock screen for a burst (2026-11-23, hen).
 */
@Composable
private fun FullScreenAskOnce(on: Boolean) {
    if (android.os.Build.VERSION.SDK_INT < 34) return
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("asked", android.content.Context.MODE_PRIVATE) }
    val allowed = remember { context.getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent() }
    var asking by remember { mutableStateOf(on && !allowed && !prefs.getBoolean("full_screen", false)) }
    if (!asking) return
    fun done() {
        prefs.edit().putBoolean("full_screen", true).apply()
        asking = false
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = ::done,
        title = { androidx.compose.material3.Text(stringResource(R.string.full_screen_ask_title)) },
        text = { androidx.compose.material3.Text(stringResource(R.string.full_screen_ask_body)) },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                done()
                runCatching {
                    context.startActivity(
                        android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, android.net.Uri.parse("package:${context.packageName}")),
                    )
                }
            }) { androidx.compose.material3.Text(stringResource(R.string.overlay_ask_allow)) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = ::done) { androidx.compose.material3.Text(stringResource(R.string.overlay_ask_later)) } },
    )
}

/** Save as file (2026-11-23, hen): the burst opened on the phone, written as .mkv where saved calls go, with Share. */
internal fun saveBurst(context: android.content.Context, id: String, title: String, messages: com.chencohen.ptt.ui.style.Messages) {
    val app = context.applicationContext
    messages.post(app.getString(R.string.burst_saving))
    (app as com.chencohen.ptt.TalkApp).scope.launch {
        val contents = com.chencohen.ptt.clipContents(app, id)
        if (contents == null || contents.audio.isEmpty()) {
            messages.post(app.getString(R.string.burst_save_failed))
            return@launch
        }
        val made = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val scratch = java.io.File(app.cacheDir, "burst-$id.body")
            val file = java.io.File(app.cacheDir, "burst-$id.mkv")
            runCatching {
                file.outputStream().use { out -> com.chencohen.ptt.talk.BurstFile.make(contents, scratch, out) }
                file
            }.also { scratch.delete() }.getOrNull()
        }
        if (made == null) {
            messages.post(app.getString(R.string.burst_save_failed))
            return@launch
        }
        when (val saved = com.chencohen.ptt.ui.calls.saveKeptCall(app, made, title, contents.at)) {
            is com.chencohen.ptt.ui.calls.KeptSave.Saved -> messages.post(
                app.getString(R.string.burst_saved, saved.where), app.getString(R.string.burst_share),
            ) { com.chencohen.ptt.ui.calls.shareKeptCall(context, saved.uri) }
            else -> messages.post(app.getString(R.string.burst_save_failed))
        }
        made.delete()
    }
}

// One chat's part of the "chat" / "chat/user" maps: shared (ByChat, refactor step 8); these names stay for ChatRoute.
internal fun viewingIn(viewing: Map<String, Long>, chat: String, now: Long, group: Boolean): Set<String> =
    com.chencohen.ptt.messaging.ByChat.viewing(viewing, chat, now, group)

internal fun liveCarets(drafts: Map<String, com.chencohen.ptt.messaging.Draft>, chat: String, group: Boolean): Map<String, Pair<Int, Int>> =
    com.chencohen.ptt.messaging.ByChat.carets(drafts, chat, group)

internal fun liveReplies(drafts: Map<String, com.chencohen.ptt.messaging.Draft>, chat: String, group: Boolean): Map<String, com.chencohen.ptt.messaging.ReplyRef> =
    com.chencohen.ptt.messaging.ByChat.replies(drafts, chat, group)

internal fun liveDrafts(drafts: Map<String, com.chencohen.ptt.messaging.Draft>, chat: String, now: Long, group: Boolean): List<Pair<String?, String>> =
    com.chencohen.ptt.messaging.ByChat.drafts(drafts, chat, now, group)

/** Crop and focus, open: [targets], the one shown first, and what Done does with the crops that changed. */
private class CropSession(
    val targets: List<com.chencohen.ptt.ui.media.CropTarget>,
    val start: Int,
    val apply: (Map<Pair<String, String>, com.chencohen.ptt.messaging.CropContent?>) -> Unit,
)

/** The call the app last drew at the top, and when it stopped being one (0: it is one), kept through a renewal's gap. */
