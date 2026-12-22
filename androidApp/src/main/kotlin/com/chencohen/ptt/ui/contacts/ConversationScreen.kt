package com.chencohen.ptt.ui.contacts

import com.chencohen.ptt.messaging.lateAt
import com.chencohen.ptt.messaging.shownAt
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chencohen.ptt.ui.media.bleed
import com.chencohen.ptt.ui.media.MediaBottomPart
import com.chencohen.ptt.ui.media.MediaTrayPart
import com.chencohen.ptt.ui.media.MediaItemPart
import com.chencohen.ptt.ui.media.MediaTopPart
import androidx.compose.foundation.background
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.animation.core.VectorConverter
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.Color
import com.chencohen.ptt.messaging.ReadMarks
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.imeAnimationSource
import com.chencohen.ptt.talk.TalkPhase
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.zIndex
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.ChatRow
import com.chencohen.ptt.messaging.ChatRows
import com.chencohen.ptt.messaging.ChatRowsController
import com.chencohen.ptt.messaging.Contact
import com.chencohen.ptt.messaging.MessageStatus
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.messaging.UserPresence
import com.chencohen.ptt.talk.NowPlaying
import com.chencohen.ptt.talk.TalkUiState
import com.chencohen.ptt.ui.TalkTheme
import com.chencohen.ptt.ui.talk.ClipContent
import com.chencohen.ptt.ui.talk.VoiceButton
import com.chencohen.ptt.ui.style.HomeCard
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryShapes
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.PrimaryButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.text.DateFormat
import java.util.Date

class ConversationActions(
    val back: () -> Unit = {},
    /** Keep it, on the card of a face a contact made for this user (FaceGift; 2026-12-07, hen), by its message id. */
    val keepFaceGift: (String) -> Unit = {},
    /** Change or remove, there: Your picture. */
    val openMyPicture: () -> Unit = {},
    /** The header: the contact's page (safety number, block, remove). */
    val openContact: () -> Unit = {},
    /** The header's shield (not verified): their safety number. */
    val openSafetyNumber: () -> Unit = {},
    /** Their safety number changed: accepted here, in the chat (2026-12-04, hen). */
    val acceptKeyChange: () -> Unit = {},
    /** Shares this phone's approval link with them through another app (ApproveLink). */
    val shareApproveLink: () -> Unit = {},
    val send: (String) -> Unit = {},
    /** Sends the words as a reply to a message (its id, its item or "" the whole): a thread's writing box, which says what it answers itself. Null: [replyTo] then [send]. */
    val sendReply: ((String, String, String) -> Unit)? = null,
    val retry: (String) -> Unit = {},
    /** Typing started (true) or stopped; already throttled here. */
    val typing: (Boolean) -> Unit = {},
    /** Live typing (the setting): the line now, as written ("" when sent or emptied). */
    val draft: (text: String, selStart: Int, selEnd: Int) -> Unit = { _, _, _ -> },
    /** The Talk button in the header: Talk mode. */
    val openTalk: () -> Unit = {},
    val playClip: (String) -> Unit = {},
    /** Plays a clip from a point in it (a video bubble's seek bar, or Play after Pause). */
    val playClipFrom: (String, Long) -> Unit = { id, _ -> playClip(id) },
    /** Save as file (a long press on a burst or voice message). */
    val saveClip: ((String) -> Unit)? = null,
    val stopClip: () -> Unit = {},
    /** The composer's microphone went down (a voice message) or up ([send] false: cancelled). */
    val startVoice: () -> Unit = {},
    /** The Voice message button: a voice message starts recording (no floor); [finishVoice] sends or drops it. */
    val startVoiceMessage: () -> Unit = {},
    /** The press slid onto the red bell: an urgent push (2026-11-25, hen). */
    val markUrgent: () -> Unit = {},
    val finishVoice: (send: Boolean) -> Unit = {},
    /** The press went hands-free (the side microphone, the bell, the slide up): my push's store renews it (PushRuns). */
    val lockPush: (com.chencohen.ptt.talk.live.LockKind) -> Unit = {},
    /** Stop sending here: final. */
    val stopPush: () -> Unit = {},
    /** The microphone wasn't allowed. */
    val micDenied: () -> Unit = {},
    /** The call buttons in the header, and a call's entry in the chat (phase 6). */
    val call: (video: Boolean) -> Unit = {},
    /** Share a saved call (Save calls). */
    val shareCall: (String) -> Unit = {},
    /** A call the server kept: play it. */
    val playKept: (com.chencohen.ptt.messaging.TextMessage) -> Unit = {},
    /** My sent text [id] edited to the new text (2026-11-24, hen). */
    val edit: (id: String, body: String) -> Unit = { _, _ -> },
    /** Messages deleted, for everyone (mine only) or for me; the others are told at once. */
    val delete: (ids: List<String>, forEveryone: Boolean) -> Unit = { _, _ -> },
    /** Undo, within UNDO_MS: messages [ids] deleted, or ([item]) that item taken out of ids[0], put back for everyone. */
    val undoDelete: (ids: List<String>, item: String?) -> Unit = { _, _ -> },
    /** Ends that Undo now: the delete is done at once (2026-11-28, hen: "add button delete now"). */
    val deleteNow: (ids: List<String>, item: String?) -> Unit = { _, _ -> },
    /** Editing [id] live: the text as it stands (null: cancelled). */
    val editLive: (id: String, text: String?, selStart: Int, selEnd: Int) -> Unit = { _, _, _, _ -> },
    /** Writing started (the draft opened): what they wrote counts as read (the quick-reply window). */
    val answering: () -> Unit = {},
    /** Sends one of this user's faces ([code]: Expression code; [fallback]: the emoji older apps show); null: no faces here. */
    val sendFace: ((code: Int, fallback: String) -> Unit)? = null,
    /** Reacts to a message with one of this user's faces; null code takes it back. */
    val react: ((id: String, code: Int?) -> Unit)? = null,
    /** This user is live hands-free and waiting for the floor (both live), or not any more. */
    val sendLiveWaiting: ((Boolean) -> Unit)? = null,
    /** Both live: the talk room becomes the call (the call screen); null: no calls here. */
    val callInChat: (() -> Unit)? = null,
    /** The chats on the Hang up beside Push (HangUps: those live to me), as they change; null: none here. */
    val hangUps: kotlinx.coroutines.flow.Flow<List<com.chencohen.ptt.HangUpLook>>? = null,
    /** Silence beside Push: this chat's 5-minute mute on ([on]) or off (TalkDismiss); null: no Silence here. */
    val silence: ((on: Boolean) -> Unit)? = null,
    /** End the call with one of them (Talk.endCall: that chat only, nobody muted). */
    val hangUp: ((chat: String) -> Unit)? = null,
    /** A finger came down on a window of this screen's own, over its window (the Hang up's menu). */
    val ownTouch: () -> Unit = {},
    /**
     * The floating window may show now (the setting, the permission, the screen on and unlocked): my hands-free run then
     * goes on there as the chat goes off the screen (FloatingStore draws it; refactor step 3, nothing is handed over).
     * False: leaving the chat ends it. Null: not here.
     */
    val floatingAllowed: (() -> Boolean)? = null,
    /**
     * This is the floating chat over other apps (QuickReplyWindow): part of the floating window itself, so leaving it
     * (closed, or opened into the app's chat) never ends my hands-free run (HandsFreeLeave).
     */
    val floatingChat: Boolean = false,
    /** Shared media's preview for this screen (2026-11-28, hen): opened, or null when it can't be had now. */
    val mediaPreview: suspend (messageId: String, itemId: String) -> ByteArray? = { _, _ -> null },
    /** Sets the words above item itemId of my message (after sending: a quiet edit). */
    val mediaText: (messageId: String, itemId: String, text: String) -> Unit = { _, _, _ -> },
    /** Takes one item out of my message for everyone. */
    val mediaRemove: (messageId: String, itemId: String) -> Unit = { _, _ -> },
    /** A video's clip (its 1080p HEVC preview, an MP4): kept here, then read in pieces as it plays. */
    val mediaClip: com.chencohen.ptt.ui.media.ClipAccess = com.chencohen.ptt.ui.media.ClipAccess(),
    /** A shared picture or video tapped: the viewer (its original comes with it). */
    val openMedia: (messageId: String, itemId: String) -> Unit = { _, _ -> },
    /** The composer's +: pick pictures and videos ([gallery]) or files to share here; null: not here. */
    val attach: ((gallery: Boolean) -> Unit)? = null,
    /** The composer's + › Camera: the phone's own camera, its shots into a draft here (2026-11-28, hen); null: not here. */
    val camera: (() -> Unit)? = null,
    /** + › Film live: Talk's own camera, its film seen here while it is filmed; null: not here. */
    val film: (() -> Unit)? = null,
    /** Pictures picked here, not sent yet: in the writing bubble, the caption written under them. */
    val mediaDraft: com.chencohen.ptt.ui.media.MediaDraft? = null,
    /** Pictures sent before their caption: the caption box under them, until it is sent. */
    val mediaCaption: com.chencohen.ptt.ui.media.MediaCaption? = null,
    /** Pictures and videos shared here being got ready for their draft, shown at once; null: none. */
    val mediaPreparing: com.chencohen.ptt.ui.media.MediaPreparing? = null,
    /** How far each of my media messages being sent got uploading, by message id (0 to 1). */
    val uploads: androidx.compose.runtime.State<Map<String, Float>> = NoProgress,
    /** Each shared item's preview going up or coming down now, by item id (0 to 1). */
    val transfers: androidx.compose.runtime.State<Map<String, Float>> = NoProgress,
    /** Each video of mine whose clip is being made now (0 to 1), by item id. */
    val encoding: androidx.compose.runtime.State<Map<String, Float>> = NoProgress,
    /** A swipe or Reply: the writing bubble answers message id (its item, "" the whole), or nothing (null); null: not here. */
    val replyTo: ((id: String?, item: String) -> Unit)? = null,
    /** What the writing bubble answers now (MessagingState.replying). */
    val replying: com.chencohen.ptt.messaging.ReplyRef? = null,
    /** Folds the sub-thread under message id (its item, "" the whole) to one line, or opens it. */
    val foldReplies: (id: String, item: String, folded: Boolean) -> Unit = { _, _, _ -> },
)

/** What the header says under the name: typing, online, last seen, or nothing known. */
data class ConversationHeader(val typing: Boolean, val presence: UserPresence?)

/**
 * A group's chat instead of a contact's: its [name] and [picture] in the header, [line] under it (who is typing, or
 * how many members), and [note] in place of the line to write in when this user can't write (an invitation, gone).
 */
data class GroupChat(val name: String, val picture: String?, val line: String, val note: String?, val members: List<String> = emptyList(), val people: List<String> = emptyList())

/**
 * A conversation (docs/screens/conversation.md), Signal's: the contact in the header (a tap opens their page), the
 * texts in bubbles with when and how far each of ours got, a changed safety number on top, and the line to write in.
 */
/**
 * The chat in its own direction (2026-11-24, hen: a contact's Chat direction; follow the phone by default): which side
 * the bubbles, the writing bubble and the animations take. Each message's text keeps its own direction.
 */
@Composable
internal fun ConversationScreen(
    user: String,
    contact: Contact?,
    messages: List<TextMessage>,
    header: ConversationHeader,
    actions: ConversationActions,
    group: GroupChat? = null,
    talk: TalkUiState = TalkUiState(),
    talkLine: String? = null,
    drafts: List<Pair<String?, String>> = emptyList(),
    pushVideo: Boolean = false,
    warmCamera: (String?) -> Unit = {},
    presences: Map<String, UserPresence> = emptyMap(),
    embeddedHeader: (@Composable () -> Unit)? = null,
    seeThrough: Float = 1f,
    draftCarets: Map<String, Pair<Int, Int>> = emptyMap(),
    /** Each live writer's draft that is a push's words (who, "" one-to-one): how long the push is so far (ByChat.voices). */
    draftVoices: Map<String, Long> = emptyMap(),
    /** What each live writer's draft answers (who, "" one-to-one): it shows in that thread. */
    draftReplies: Map<String, com.chencohen.ptt.messaging.ReplyRef> = emptyMap(),
    liveEdits: Map<String, com.chencohen.ptt.messaging.LiveEdit> = emptyMap(),
    viewing: Set<String> = emptySet(),
    /** This chat's direction (ChatDirection). */
    direction: Int = com.chencohen.ptt.messaging.ChatDirection.FOLLOW,
    live: ChatLive = ChatLive(),
    embeddedFull: Boolean = false,
    embeddedCalm: Boolean = false,
    /**
     * The Talk tab's stage (2026-11-26, hen: the Talk tab "in resemblance of the chat app"): drawn where the messages
     * are, with [embeddedHeader] (its row of faces) in place of the header, and no writing bubble. The bottom strip,
     * the live pills and video and the who-can't-hear chips are the chat's own.
     */
    stage: (@Composable (live: Boolean, overlay: @Composable () -> Unit) -> Unit)? = null,
    /** Who Push goes to, said beside it (the Talk tab's list: "To testbot"). */
    pushTo: String? = null,
    /** The Talk tab (2026-11-26): the writing bubble says "Message to testbot" and a tap on it opens the chat. */
    writeHint: String? = null,
    writeOpens: (() -> Unit)? = null,
    /** This chat's colours (TalkSettings.colorsOf): mine and theirs, ChatSwatches indexes, -1 the default. */
    colors: Pair<Int, Int> = -1 to -1,
    /** This chat's own bubble brightness (TalkSettings.brightOf), or null: every chat's. */
    bright: List<Int>? = null,
    /** A group's members' colours (TalkSettings.memberHues): their bubbles, faces, names and live drafts. */
    memberHues: Map<String, Int> = emptyMap(),
    /** A group's members as this phone names them (ChatSlice.memberNames): the name over their messages. */
    memberNames: Map<String, String> = emptyMap(),
    /**
     * What plays now, with how far it got, held and not read here: a clip's own row reads it as it draws, so each step
     * of a clip playing builds that row and nothing else (2026-11-29, hen: "I think it's architecture"). Null: [talk]'s.
     */
    playing: androidx.compose.runtime.State<NowPlaying?>? = null,
    /** The floating chat in two windows (2026-11-29, hen): this one the card of messages, [SplitBottom]'s the rest. */
    split: SplitBottom? = null,
) {
    val phone = androidx.compose.ui.platform.LocalLayoutDirection.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalLayoutDirection provides com.chencohen.ptt.ui.talk.chatLayout(direction, phone),
    ) {
        com.chencohen.ptt.ui.style.ChatColors(colors.first, colors.second, bright, page = stage == null) {
          androidx.compose.runtime.CompositionLocalProvider(LocalMemberHues provides memberHues, LocalMemberNames provides memberNames) {
            ConversationScreenIn(user, contact, messages, header, actions, group, talk, talkLine, drafts, pushVideo, warmCamera, presences, embeddedHeader, seeThrough, draftCarets, draftVoices, draftReplies, viewing, liveEdits, live, embeddedFull, embeddedCalm, stage, pushTo, writeHint, writeOpens, playing, split)
          }
        }
    }
}

@Composable
private fun ConversationScreenIn(
    user: String,
    contact: Contact?,
    messages: List<TextMessage>,
    header: ConversationHeader,
    actions: ConversationActions,
    group: GroupChat? = null,
    talk: TalkUiState = TalkUiState(),
    /** What the Talk button's line says ("Dana is talking"); null hides it. */
    talkLine: String? = null,
    /** Others writing live (their Live typing): who (null in a one-to-one chat) and what, as it is written. */
    drafts: List<Pair<String?, String>> = emptyList(),
    /** This chat's Voice | Video is Video: a press sends the camera too, so it is kept open here. */
    pushVideo: Boolean = false,
    warmCamera: (String?) -> Unit = {},
    /** Everyone's presence: a member who hides theirs shows no read circle. */
    presences: Map<String, UserPresence> = emptyMap(),
    /**
     * The quick-reply window (2026-11-24, hen: the same chat there): its own header in place of this one, and no
     * system bar or keyboard room (the window keeps clear of them itself).
     */
    embeddedHeader: (@Composable () -> Unit)? = null,
    /** The window's arrival (OverlayArrival): how solid all but a playing video is (0.5, then 1). */
    seeThrough: Float = 1f,
    /** Where each live writer's caret is (who, "" in a one-to-one chat; start to end). */
    draftCarets: Map<String, Pair<Int, Int>> = emptyMap(),
    /** Each live writer's draft that is a push's words (who, "" one-to-one): how long the push is so far (ByChat.voices). */
    draftVoices: Map<String, Long> = emptyMap(),
    /** What each live writer's draft answers (who, "" in a one-to-one chat): it shows in that thread. */
    draftReplies: Map<String, com.chencohen.ptt.messaging.ReplyRef> = emptyMap(),
    /** Who has this chat in view now (MessagingState.viewing): the contact, or a group's members. */
    viewing: Set<String> = emptySet(),
    /** Their texts being edited live (MessagingState.liveEdits). */
    liveEdits: Map<String, com.chencohen.ptt.messaging.LiveEdit> = emptyMap(),
    chatLive: ChatLive = ChatLive(),
    /**
     * The floating chat grown over the whole screen (2026-11-26, hen: "an expanding transformation"): this screen as
     * the app shows it, its own header under the status bar, though [embeddedHeader] is given.
     */
    embeddedFull: Boolean = false,
    /** The floating chat is growing or shrinking: the keyboard goes and the draft rests, as the app's chat will show it. */
    embeddedCalm: Boolean = false,
    stage: (@Composable (live: Boolean, overlay: @Composable () -> Unit) -> Unit)? = null,
    /** Who Push goes to, said beside it (the Talk tab's list: "To testbot"). */
    pushTo: String? = null,
    /** The Talk tab (2026-11-26): the writing bubble says "Message to testbot" and a tap on it opens the chat. */
    writeHint: String? = null,
    writeOpens: (() -> Unit)? = null,
    /** What plays now, as it goes (ConversationScreen's [playing]); null: [talk]'s. */
    playing: androidx.compose.runtime.State<NowPlaying?>? = null,
    split: SplitBottom? = null,
) {
    // In the floating window, as it floats: its header, no status bar room.
    val embedded = embeddedHeader != null && !embeddedFull
    // A video burst tapped in the chat plays full screen over it (2026-11-23, hen); Back or a tap closes it.
    var fullVideo by remember(user) { mutableStateOf<String?>(null) }
    // A picture taken out of a sent message waits for its Undo too (set below, where the Undo is).
    val removeItemSoon = remember(user) { arrayOf<(String, String) -> Unit>({ _, _ -> }) }
    // What a bubble does that is this screen's own, made once for the chat (2026-11-29, hen: "I think it's
    // architecture"; the chat's actions were wrapped in a copy for these, a new one whenever they changed): a video
    // bubble's tap plays it full screen, a picture taken out waits for its Undo, and a clip reads what plays.
    val latestActions = androidx.compose.runtime.rememberUpdatedState(actions)
    val talkPlaying = androidx.compose.runtime.rememberUpdatedState(talk.playing)
    val bubbleCalls = remember(user, playing) {
        BubbleCalls(
            playVideo = { id ->
                fullVideo = id
                latestActions.value.playClip(id)
            },
            removeItem = { id, item -> removeItemSoon[0](id, item) },
            playing = { (playing ?: talkPlaying).value },
            showFull = { id -> fullVideo = id },
        )
    }
    // A push sent as words (2026-12-10, hen's B): its voice chip plays the push it came from, in a bubble or a live one.
    val voicePlay = remember(bubbleCalls) { VoicePlay(bubbleCalls.playing, { latestActions.value.playClip(it) }, { latestActions.value.stopClip() }) }
    // Send (2026-11-24, hen): the pinned draft flies into its place at the end of the chat.
    val flight = remember(user) { SendFlight() }
    // Editing one of my sent texts (2026-11-24, hen): a double tap on it.
    val edits = remember(user) { EditSession() }
    val editing = edits.editing
    // Selected messages (2026-11-24, hen, Signal's way: a long press): the header turns into their actions.
    val selected = remember(user) { androidx.compose.runtime.mutableStateListOf<String>() }
    var sheet by remember(user) { mutableStateOf<ChatSheet?>(null) }
    // Deleted (2026-11-24, hen), a whole message or one picture taken out of one: gone at once, for the others too
    // (2026-11-28, hen: "delete them from other peer instantly, don't wait 5 seconds"), with an Undo for 5 s that puts
    // it back for everyone ("allow to undo deleted image or message in 5 seconds grace"); Delete now ends the Undo at
    // once and puts the pill away ("add button delete now instead waiting 5 seconds").
    var pendingDelete by remember(user) { mutableStateOf<PendingDelete?>(null) }
    LaunchedEffect(pendingDelete) {
        if (pendingDelete == null) return@LaunchedEffect
        delay(com.chencohen.ptt.messaging.UNDO_MS)
        pendingDelete = null
    }
    fun deleteSoon(ids: List<String>, forEveryone: Boolean, item: String? = null) {
        if (item != null) actions.mediaRemove(ids.first(), item) else actions.delete(ids, forEveryone)
        pendingDelete = PendingDelete(ids, forEveryone, item)
        selected.clear()
        sheet = null
    }
    removeItemSoon[0] = { id, item -> deleteSoon(listOf(id), true, item) }
    // Opened from the Talk tab's row (TalkTabMove): the row rises into the header, the messages come in, the bottom
    // stays. By the page's own move (ChatMove; 2026-11-29, hen: "the transition exit and enter the chat should feel
    // seamless"), not a clock of its own: the tab stays drawn under the chat and fades with it, and Back (HomeApp)
    // runs the same move down, whichever way Back was asked.
    val pageMove = LocalChatMove.current
    val talkMove = remember(user) { if (embeddedHeader == null && pageMove != null) TalkTabMove.take(user) else null }
    var headerTop by remember(user) { androidx.compose.runtime.mutableFloatStateOf(0f) }
    // The header's bottom edge in the window: a draft with many pictures stops under it (MediaDraftBox).
    var headerBottom by remember(user) { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var bottomEdge by remember(user) { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val allMessages = messages
    // This chat's live side (refactor step 1: ChatLive, worked out once in shared code from the talk state given here):
    // who talks to me here and on what, my push, hands-free, the call time, mute, who can't hear me.
    val liveContext = androidx.compose.ui.platform.LocalContext.current
    val arriving by remember { com.chencohen.ptt.talk.LiveTalkVideo.arriving.map { it.keys }.distinctUntilChanged() }.collectAsState(emptySet())
    val hearHere = com.chencohen.ptt.ui.talk.LocalHear.current
    // The room this phone is in (Push's ring reads it through the live view).
    val roomHere by remember { com.chencohen.ptt.liveState(liveContext) }.collectAsState()
    val roomNow = roomHere.room?.takeIf { !roomHere.joining }
    val keepMic by remember { com.chencohen.ptt.messagingState(liveContext).map { it.talkSettings.keepMicReady }.distinctUntilChanged() }.collectAsState(true)
    val here = remember(user, talk, arriving, allMessages, pushVideo, hearHere, group?.members, roomNow, roomHere.present, roomHere.sending, keepMic) {
        val people = group?.members ?: listOf(user)
        com.chencohen.ptt.talk.live.ChatLive.of(
            user, talk,
            com.chencohen.ptt.talk.live.LiveInputs(
                com.chencohen.ptt.talk.live.LiveMe(com.chencohen.ptt.myUser(liveContext), com.chencohen.ptt.myDevice(liveContext)), System.currentTimeMillis(), arriving,
                clipIsVideo = { _, clip -> allMessages.lastOrNull { it.id == clip }?.clip?.video == true },
                pushVideo = { pushVideo },
                hears = { people.associateWith(hearHere) },
                room = roomNow,
                present = if (roomNow == user) roomHere.present else emptySet(),
                sending = roomHere.sending,
                micReady = keepMic,
            ),
        )
    }
    // The thread open in its sheet over the chat (2026-11-29, hen: "3 · Sheet"), while the chat is open.
    var threadSheet by remember(user) { mutableStateOf<com.chencohen.ptt.messaging.ReplyRef?>(null) }
    // The message page (2026-12-02, hen): what a tap on a thread opens; its item is the thread it opens scrolled to. [pageBox]:
    // the thread whose writing box is open on it; [pageText]: what was written there, by thread (kept as the draft).
    var pageSheet by remember(user) { mutableStateOf<com.chencohen.ptt.messaging.ReplyRef?>(null) }
    val pageText = remember(user) { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    // The writing box in the chat's own list, where a reply written now will land (ChatRows.boxPlace); [sendingBox]: a reply
    // just sent from a box (its key, words, and how many replies the thread had), which stays as it until the reply lands.
    // The picture of a message that the long press selected (message id, item id), for "Open thread".
    var pressedItem by remember(user) { mutableStateOf<Pair<String, String>?>(null) }
    // Folds the reader opened in place, kept per phone (ReplyFold.Fold.key).
    val foldPrefs = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("reply_folds", android.content.Context.MODE_PRIVATE)
    var openedFolds by remember { mutableStateOf<Set<String>>(foldPrefs.getStringSet("opened", emptySet()).orEmpty().toSet()) }
    // The fold just toggled: its row keeps the tapped control where it is on screen through the move (the list is scrolled by the
    // height it gains or loses every frame), and its chevron turns in.
    var foldAnchor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(foldAnchor) { if (foldAnchor != null) { delay(450); foldAnchor = null } }
    val setFold: (com.chencohen.ptt.messaging.ReplyFold.Fold, Boolean) -> Unit = { f, open ->
        val key = com.chencohen.ptt.messaging.ReplyFold.Fold.key(f.root, f.item)
        foldAnchor = key
        openedFolds = if (open) openedFolds + key else openedFolds - key
        foldPrefs.edit().putStringSet("opened", openedFolds).apply()
    }
    var sheetQuiet by remember(user) { mutableStateOf(false) }
    // The one in-place writing box (2026-12-02, hen): the main writing box itself, travelling into a thread and back, or turning
    // into its reply. Its phases are sharedLogic's (ReplyBox: closed, opening, open, cancelling, sending); one progress drives its
    // slot's height, its travel, its turn into the chip and the composer's room together (ReplyBoxMotion). Here it is only drawn.
    val boxUi = remember(user) { ReplyBoxUi() }
    val chatBox = boxUi.box.target?.takeIf { boxUi.box.isIn(com.chencohen.ptt.messaging.ReplyBox.Place.Chat) }
    // The box on the message page (a tap on a thread's tray there): the thread's item.
    val pageBox = boxUi.box.target?.item?.takeIf { boxUi.box.isIn(com.chencohen.ptt.messaging.ReplyBox.Place.Page) }
    // The chat was at its end as the box opened: going back returns it there (hen, 18:33).
    var boxAtEnd by remember(user) { mutableStateOf(false) }
    // A tap on a thread (its tray, a part, a reply): its message page; where its writing box is open it only focuses the box again.
    val openThread: (String, String) -> Unit = { id, item ->
        if (boxUi.box.answers(id, item, com.chencohen.ptt.messaging.ReplyBox.Place.Chat)) boxUi.ask(id, item, com.chencohen.ptt.messaging.ReplyBox.Place.Chat)
        else { sheetQuiet = true; pageSheet = com.chencohen.ptt.messaging.ReplyRef(id, item) }
    }
    // The box asked for (a double tap, a swipe): opened, or focused again where it is open; on a message page, its box there.
    val openReplyBox: (String, String) -> Unit = { id, item ->
        sheetQuiet = true
        if (pageSheet != null) {
            pageSheet = com.chencohen.ptt.messaging.ReplyRef(id, item)
            boxUi.ask(id, item, com.chencohen.ptt.messaging.ReplyBox.Place.Page)
        } else boxUi.ask(id, item, com.chencohen.ptt.messaging.ReplyBox.Place.Chat)
    }
    var sentUi by remember(user) { mutableStateOf<List<SentUi>>(emptyList()) }
    var sendSeq by remember(user) { androidx.compose.runtime.mutableIntStateOf(0) }
    // Opened by a tap on its line (not a swipe): the keyboard waits for a tap on the writing bubble.
    Box(
        Modifier.fillMaxSize().onGloballyPositioned { flight.origin = it.positionInWindow() }.pointerInput(Unit) {
            // Every touch counts (the camera's idle time).
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    if (e.changes.any { it.pressed && !it.previousPressed }) flight.touches++
                }
            }
        },
    ) {
    // The keyboard's room: frame by frame with the keyboard, but in a writing box's moves the chat follows it through an
    // eased move of its own, a little slower (2026-12-02, hen; KeyboardRoom).
    val keyboardRoom = rememberKeyboardRoom(
        gentleNow = { boxUi.box.phase != com.chencohen.ptt.messaging.ReplyBox.Phase.Closed },
        // Each move of the box is laid out once (2026-12-02, hen 15:44 "one move", 18:33 "minimum movement, no slide down
        // slide up"): Send and going back at their end (no keyboard room), the chat's opening at its start until the box has
        // arrived (no keyboard room either), then the keyboard's whole height (ReplyBoxMotion.keyboardRoom).
        pinNow = { room -> if (split != null) null else com.chencohen.ptt.messaging.ReplyBoxMotion.keyboardRoom(boxUi.box.phase, boxUi.box.place, room.target(), boxUi.keyboardFrom, room.raw()) },
    )
    boxUi.keyboardNow = { if (split != null) 0 else keyboardRoom.raw() }
    val navBars = androidx.compose.foundation.layout.WindowInsets.navigationBars
    val navDensity = androidx.compose.ui.platform.LocalDensity.current
    Column(
        Modifier.fillMaxSize().background(LibraryColors.Background.copy(alpha = seeThrough))
            // The keyboard's room follows its animation frame by frame (2026-11-24, hen); the window grows with it.
            .then(
                when {
                    // The card at the top of the screen: the keyboard and the system's bars are the bottom window's.
                    split != null -> if (embeddedFull) Modifier.statusBarsPadding() else Modifier
                    embedded -> Modifier.navigationBarsPadding().imePadding()
                    else -> Modifier.statusBarsPadding().navigationBarsPadding().keyboardRoom(keyboardRoom, navBars)
                },
            ),
    ) {
        val canTalk = if (group != null) group.note == null else contact?.paired == true && !contact.blocked && !contact.awaitsApproval
        androidx.compose.animation.AnimatedContent(
            selected.isNotEmpty(),
            transitionSpec = {
                (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)) + androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(200)) { -it / 4 })
                    .togetherWith(androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150)))
                    .using(androidx.compose.animation.SizeTransform(clip = false))
            },
            label = "header or selection",
            modifier = Modifier.onGloballyPositioned {
                headerTop = it.positionInWindow().y; headerBottom = headerTop + it.size.height
                // The call at the top of the app hangs under this header (CallTop), the app's own chat only.
                if (split == null && stage == null && !embedded) com.chencohen.ptt.ui.live.CallTopRoom.chatLine = headerBottom / navDensity.density
            }
                .graphicsLayer { if (talkMove != null && pageMove != null) translationY = ((if (pageMove.closing) TalkTabMove.rowTops[user] ?: talkMove else talkMove) - headerTop) * (1f - pageMove.shown) },
        ) { selecting ->
            if (selecting) {
                val chosen = selected.mapNotNull { id -> allMessages.firstOrNull { it.id == id } }
                val one = chosen.singleOrNull()
                androidx.compose.foundation.layout.Column {
                SelectionBar(
                    count = selected.size,
                    close = { selected.clear() },
                    edit = one?.takeIf { it.outgoing && it.face == 0 && it.media?.quiet != true && it.clip == null && it.call == null && !it.deleted && canWriteHere(group, contact) }?.let { m ->
                        // Split (the floating chat): its card takes no keyboard, so the edit is in the chat itself.
                        if (split != null) { { selected.clear(); actions.openContact() } }
                        else { { selected.clear(); val text = m.media?.caption ?: m.body; edits.start(Editing(m.id, text, text.length, 0)) } }
                    },
                    info = one?.let { m -> { sheet = ChatSheet.Info(m.id) } },
                    // A message with replies: Open its message page; a picture with replies: Open its thread (2026-12-02, hen).
                    open = one?.takeIf { !it.deleted && com.chencohen.ptt.messaging.Replies(allMessages).count(it.id) > 0 }?.let { m -> { selected.clear(); sheetQuiet = true; pageSheet = com.chencohen.ptt.messaging.ReplyRef(m.id, "") } },
                    openThread = one?.takeIf { !it.deleted }?.let { m ->
                        val pictures = m.media?.items?.filter { it.kind != com.chencohen.ptt.messaging.MediaKind.FILE }.orEmpty()
                        val only = (pictures.singleOrNull() ?: pictures.firstOrNull { p -> pressedItem == (m.id to p.id) })?.takeIf { com.chencohen.ptt.messaging.Replies(allMessages).of(m.id, it.id).isNotEmpty() }
                        only?.let { p -> { selected.clear(); sheetQuiet = true; threadSheet = com.chencohen.ptt.messaging.ReplyRef(m.id, p.id) } }
                    },
                    // A burst or voice message: Save as file (it was the long press; now that selects).
                    save = one?.takeIf { it.clip != null && !it.deleted }?.let { m -> actions.saveClip?.let { s -> { selected.clear(); s(m.id) } } },
                    delete = { sheet = ChatSheet.Delete(chosen.map { it.id }, chosen.all { it.outgoing && !it.deleted }) },
                    // Reply (2026-11-28, hen): the long press's way to what a swipe does, for the whole message.
                    reply = one?.takeIf { !it.deleted && it.call == null && it.media?.quiet != true && canWriteHere(group, contact) }?.let { m ->
                        actions.replyTo?.let { r -> { selected.clear(); r(m.id, "") } }
                    },
                )
                // React with one of my faces (2026-11-24, hen): under the bar, for one message.
                val react = actions.react
                if (one != null && !one.deleted && react != null && com.chencohen.ptt.ui.face.faceOf("") != null) {
                    com.chencohen.ptt.ui.face.FaceTray(current = one.reactions[""]?.minus(1)) { code ->
                        react(one.id, code.takeIf { it != one.reactions[""]?.minus(1) })
                        selected.clear()
                    }
                }
                }
            } else {
                // While a thread's page is open, the chat's header is its header (2026-11-29, hen: one header, one back): its back
                // closes the thread first, and "Replies" is under the name.
                val threadBack: (() -> Unit)? = when {
                    threadSheet != null -> ({ threadSheet = null; sheetQuiet = false; if (actions.replying != null && pageSheet == null) actions.replyTo?.invoke(null, "") })
                    pageSheet != null -> ({ pageSheet = null; if (boxUi.box.isIn(com.chencohen.ptt.messaging.ReplyBox.Place.Page)) boxUi.drop(); sheetQuiet = false; if (actions.replying != null) actions.replyTo?.invoke(null, "") })
                    else -> null
                }
                val pageSubtitle = pageSheet?.takeIf { threadSheet == null }?.let { ref ->
                    com.chencohen.ptt.messaging.MessagePage.of(allMessages, com.chencohen.ptt.messaging.Replies(allMessages), ref.id)?.header?.let { h ->
                        listOfNotNull(
                            h.title.takeIf { it.isNotEmpty() },
                            h.pictures.takeIf { it > 0 }?.let { androidx.compose.ui.res.pluralStringResource(R.plurals.page_pictures, it, it) },
                            androidx.compose.ui.res.pluralStringResource(R.plurals.page_replies, h.replies, h.replies),
                        ).joinToString(" · ")
                    }
                }
                when {
                    embedded && embeddedHeader != null -> Box(Modifier.seeThrough(seeThrough)) { embeddedHeader() }
                    group != null -> GroupHeader(group, actions, canTalk, chat = user, here = viewing, thread = threadBack, threadSubtitle = pageSubtitle)
                    else -> Header(user, contact, header, actions, canTalk, here = viewing.isNotEmpty(), thread = threadBack, threadSubtitle = pageSubtitle)
                }
            }
        }
        // From here on, in parts of their own (Isolated): the screen in one method was too big for Android to compile
        // (ART's limit is 10,000 instructions; it was 21,584), so it always ran interpreted.
        Isolated {
        val videoPanel = (talk.playing?.let { it.chat == user && it.video && it.live } == true) ||
            (here.onScreen?.video == true) ||
            (pushVideo && talk.own?.chat == user && talk.own?.phase != TalkPhase.VOICE)
        // Talking itself shows in the live panel or the voice bar (2026-11-24, hen); the line is left for the rest
        // (busy, refused, offline, a voice message, my other phone).
        val talkingShown = here.mine != null || (talk.own?.chat != user && here.onScreen != null)
        if (!talkLine.isNullOrEmpty() && !videoPanel && !talkingShown && (here.onScreen != null || talk.own?.chat == user)) {
            Text(
                talkLine,
                color = LibraryColors.Accent,
                style = LibraryType.Caption,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            )
        }
        // Live in the chat (2026-11-24, hen): what this phone sends with its camera, and hands-free (below).
        // Not while it still connects (its room isn't ready): then it is my pill, in its dashes (myVoice below).
        val sendingVideo = here.mine?.takeIf { it.video && it.live }
        // Hands-free (paused for a push elsewhere too): my push's run, the shared store's (PushRuns, refactor step 2).
        val handsFree = here.meHandsFree
        var sliding by remember(user) { mutableStateOf(false) }
        // The camera opens only as the finger starts sliding up toward the video target (`sliding`, the shared
        // PushGesture's Warm); a plain push never opens it (2026-12-01, hen).
        // Both live, and the call it can become: worked out further down, shown here under the panel.
        var bothLiveNow by remember(user) { mutableStateOf(false) }
        // Slid up to the lock: the voice burst ends and the video one follows, and the pill is already the box (2026-11-25,
        // hen: "the voice pill should transition to video, not leave the screen and enter again"): the run is video
        // from the lock (MyPush.video), through the moment between the two. Nothing waits for anyone's floor.
        // The box grows open only once the camera's first picture is there (2026-12-01, hen: "start the expanding
        // animation only when camera is ready"): until then my pill stays; a camera that fails never grows it.
        val cameraFrame by (com.chencohen.ptt.talkVideoCapture?.firstFrame ?: kotlinx.coroutines.flow.MutableStateFlow(false)).collectAsState()
        // And only once that picture is what the box will show as it grows (myVideoReady), so the video comes in with
        // the clock, in one move (2026-12-01, hen). Open, it stays open.
        val roomPicture by com.chencohen.ptt.talk.LiveTalkVideo.localPicture.collectAsState()
        val wasOpen = remember(user) { booleanArrayOf(false) }
        val myPanel = sendingVideo != null &&
            (wasOpen[0] || com.chencohen.ptt.myVideoReady(com.chencohen.ptt.talk.LiveTalkVideo.room != null, roomPicture, cameraFrame))
        // The moment the box starts to open, for measuring it against the camera's first frame in the room.
        LaunchedEffect(myPanel) { if (myPanel) android.util.Log.i("ChatTalk", "my video box opens (room picture $roomPicture, room ${com.chencohen.ptt.talk.LiveTalkVideo.room != null})") }
        androidx.compose.runtime.SideEffect { wasOpen[0] = myPanel }
        /**
         * Something live shows at the top of the chat now (a pill or a box): the floating day chip hides, and shows over
         * the pill only while the chat is scrolled (DayPill; 2026-11-30, hen).
         */
        val liveOnTop = remember(user) { androidx.compose.runtime.mutableStateOf(false) }
        // The room the day chip makes above the live pills while the chat scrolls (DayRoom; 2026-11-30, hen).
        val dayRoom = remember(user) { DayRoom() }
        // One run of mine (voice, then video after the slide up, and its hands-free renewals): one time that keeps
        // counting, from when it went live (MyPush.since).
        val runSince = here.mine?.since ?: 0L
        // The panel under the header (2026-11-24, hen: "when two sides push to video show videos at top side by side;
        // when I push show the video on the top, never on bottom").
        // Floating over the chat (2026-11-24, hen: "not inside black box"): drawn over the list below, nothing behind it.
        val liveOverlay: @Composable () -> Unit = {
            // Playing here, or heard live through the room (sound there, pictures from its segments): their floor, with
            // video.
            val talker = here.onScreen?.takeIf { it.video }
            val theirs = talk.playing?.takeIf { it.chat == user && it.video && it.live && fullVideo == null }
            val theirClip = theirs?.clip ?: talker?.clip
            // Their run: voice, then the video right after a slide up, is one item with one time that keeps counting
            // (2026-11-25, hen: the timer went back to 0:00 at the slide up). A burst within LiveRun.GAP_MS of their last
            // keeps its start.
            val theirRun = remember(user) { longArrayOf(0L, 0L) }
            here.onScreen.let { t ->
                if (t != null) {
                    if (theirRun[0] == 0L || (theirRun[1] > 0L && t.since - theirRun[1] > com.chencohen.ptt.talk.live.LiveRun.GAP_MS)) theirRun[0] = t.since
                    theirRun[1] = 0L
                } else if (theirRun[0] != 0L && theirRun[1] == 0L) theirRun[1] = System.currentTimeMillis()
            }
            var theirSince by remember(user) { androidx.compose.runtime.mutableLongStateOf(0L) }
            LaunchedEffect(theirClip) { if (theirClip != null) theirSince = theirRun[0].takeIf { it > 0 } ?: here.onScreen?.since ?: System.currentTimeMillis() }
            // Voice push-to-talk (2026-11-24, hen, mock A): a slim live bar, under the video panel when the other
            // side is on video.
            val playingHere = talk.playing?.takeIf { it.chat == user && it.live }
            val theirTalker = here.onScreen
            // Their push sent as a whisper (2026-12-16, hen): "Hen · whisper" on their pill.
            val theirWhisper = (theirTalker?.whisper ?: 0) > 0
            val theirVoice = when {
                playingHere != null && !playingHere.video -> VoiceSide(playingHere.from, if (group != null) playingHere.from else contact?.name ?: user, false, theirTalker?.since ?: theirSince.takeIf { it > 0 } ?: System.currentTimeMillis(), whisper = theirWhisper)
                playingHere == null && theirTalker != null && !theirTalker.video ->
                    VoiceSide(theirTalker.user, if (group != null) theirTalker.user else contact?.name ?: user, false, theirRun[0].takeIf { it > 0 } ?: theirTalker.since, whisper = theirWhisper)
                else -> null
            }
            val myVoice = here.mine?.takeIf { !it.video || it.connecting || !myPanel }
                ?.let { VoiceSide("", youLabel(it.urgent), true, runSince.takeIf { r -> r > 0 } ?: it.startedAt) }
            // My push still connects (its room isn't ready; 2026-11-27, hen): my pill in still dashes, no time.
            val myConnecting = here.mine?.connecting == true
            // My push now is urgent (the red bell): "You · Urgent" in red, in the row and the floating window's.
            val myUrgent = here.mine?.urgent == true
            // Their voice turning into video: their pill stays a moment after the voice ends, so their video, starting
            // right after, grows out of it instead of the pill leaving and a box coming.
            var theirVoiceHeld by remember(user) { mutableStateOf<VoiceSide?>(null) }
            LaunchedEffect(theirVoice) {
                if (theirVoice != null) theirVoiceHeld = theirVoice
                else {
                    // Only long enough for their video burst to follow a slide up (2026-11-25, hen: released, and
                    // still shown live here for 3 s).
                    delay(THEIR_HOLD_MS)
                    theirVoiceHeld = null
                }
            }
            // Test builds (TestBubble): the other side shown live here without a real push.
            val pretend by LivePretend.theirs.collectAsState()
            // A pretended voice push.
            val pretendVoice = if (pretend == LiveKind.Voice) VoiceSide(user, contact?.name ?: user, false, theirSince.takeIf { it > 0 } ?: System.currentTimeMillis()) else null
            LaunchedEffect(pretend) { if (pretend != LiveKind.None && theirSince == 0L) theirSince = System.currentTimeMillis() }
            val theirVoiceNow = theirVoice ?: pretendVoice ?: theirVoiceHeld?.takeIf { theirClip == null && pretend == LiveKind.None }
            val voicesNow = listOfNotNull(theirVoiceNow, myVoice)
            val theirVideo = (theirClip != null && fullVideo == null) || pretend == LiveKind.Video
            val myBox = myPanel
            val theirSinceNow = theirSince.takeIf { it > 0 } ?: System.currentTimeMillis()
            val mySinceNow = runSince.takeIf { it > 0 } ?: sendingVideo?.startedAt ?: System.currentTimeMillis()
            val theirUser = here.onScreen?.user ?: theirs?.from ?: user
            val theirName = (here.onScreen?.user ?: theirs?.from)?.let { u -> if (group != null) u else contact?.name ?: u } ?: contact?.name ?: user
            // "You're both live" only while both sides' items really show here (2026-11-25, hen: "sometimes it says that
            // we both are transmitting and I see only myself": the other was only waiting for the floor).
            val bothShown = bothLiveNow && (theirVideo || theirVoiceNow != null) && (myPanel || myVoice != null)
            val liveElsewhere = chatLive.liveElsewhere
            // The other chats I still hear, as small pills beside this chat's (OtherChats, ChatRoute): they count as
            // live at the top too (the day chip's rule is the whole row's).
            // The Talk tab (2026-11-30, hen's "row-pill" mock): no live row there; the chosen chat's row draws its pill
            // itself (TalkRowLive), its videos too (LocalLiveInRows).
            val inRows = com.chencohen.ptt.ui.talk.LocalLiveInRows.current
            val othersHere = !liveElsewhere && LocalOtherChats.current.pills.isNotEmpty() && !inRows
            val liveHere = !liveElsewhere && (theirVideo || myPanel || voicesNow.isNotEmpty() || (group != null && here.everyone.isNotEmpty()) || othersHere)
            androidx.compose.runtime.SideEffect { if (liveOnTop.value != liveHere) liveOnTop.value = liveHere }

            val faceRings = remember(here) { { u: String -> here.ringOf(u) } }
            // While I hold Push: my face's ring grey dashed until the other end plays it, as the live view says
            // (ChatLive.heardMe); one short buzz under the finger when it names a new burst played (ChatLive.heardBuzz;
            // 2026-11-30, hen).
            val myHeard = here.heardMe
            val buzzView = androidx.compose.ui.platform.LocalView.current
            LaunchedEffect(here.heardBuzz) {
                if (here.heardBuzz != null) buzzView.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
            }
            // Someone can't hear it (ChatLive.cantHearBuzz): one short rejecting buzz, once per burst.
            val myUnheard = here.unheardBy.isNotEmpty()
            LaunchedEffect(here.cantHearBuzz) {
                if (here.cantHearBuzz != null) buzzView.performHapticFeedback(android.view.HapticFeedbackConstants.REJECT)
            }
            // Someone hands-free here, or a push held with nobody hands-free (2026-12-09, hen: the lab's call in the
            // app; then "there is still the legacy chat pill sometimes"): the call at the top draws this chat's people
            // (CallTop, over the app), and the row draws nothing, also while the call at the top still holds it a
            // moment (a renewal's gap, CallHold) though this chat's own state no longer says so.
            // Every screen (2026-12-09, hen: "move them all"): the floating chat's split card and its drawer too, where
            // the call over other apps (FloatingCall, under the bar) or the drawer's own (CallInChat) draws it.
            val callOnTop = com.chencohen.ptt.talk.live.CallOfLive.onTop(here) || com.chencohen.ptt.ui.live.CallTopRoom.chat == user
            if (callOnTop) {
                // The call draws it.
            } else if (liveElsewhere) {
                // The floating chat (2026-11-25, hen: "the video and pills should appear from the top of the screen,
                // not in the chat floating window"): nothing is drawn here; the floating window's row draws this chat's
                // items from the shared FloatingView (refactor step 3: nothing is told by hand).
            } else if (group != null) {
                // Several talking at once in a group (2026-11-25, hen): everyone live in it, mine one of them.
                val pretendMembers by LivePretend.members.collectAsState()
                val pretendMine by LivePretend.mine.collectAsState()
                val me = youLabel(myUrgent)
                val others = here.everyone.map { t ->
                    GroupTalker(t.identity, t.user, t.user, t.video, t.since)
                } + pretendMembers.map { GroupTalker("${it.user}.1", it.user, it.user, it.video, it.since) }
                val mine = when {
                    myPanel || pretendMine == LiveKind.Video -> GroupTalker(com.chencohen.ptt.talk.live.LiveLayout.MINE, "", me, true, mySinceNow, mine = true)
                    myVoice != null -> GroupTalker(com.chencohen.ptt.talk.live.LiveLayout.MINE, "", me, false, myVoice.since, mine = true)
                    pretendMine == LiveKind.Voice -> GroupTalker(com.chencohen.ptt.talk.live.LiveLayout.MINE, "", me, false, mySinceNow, mine = true)
                    else -> null
                }
                if (!inRows) androidx.compose.runtime.CompositionLocalProvider(LocalMyPushConnecting provides myConnecting, LocalFaceRings provides faceRings, LocalMyHeard provides myHeard, LocalMyUnheard provides (myUnheard && group == null), LocalMyUnheardFaces provides (if (group != null) here.unheardBy.toList() else emptyList())) {
                    GroupLivePanel(
                        heldTalkers(user, others + listOfNotNull(mine)),
                        myUrgent = myUrgent,
                    )
                }
            } else {
                if (!inRows) androidx.compose.runtime.CompositionLocalProvider(LocalMyPushConnecting provides myConnecting, LocalFaceRings provides faceRings, LocalMyHeard provides myHeard, LocalMyUnheard provides (myUnheard && group == null), LocalMyUnheardFaces provides (if (group != null) here.unheardBy.toList() else emptyList())) { LivePanel(
                    theirVideo, if (group != null) (theirs?.from ?: talker?.user) else null, theirSinceNow,
                    myBox, mySinceNow,
                    theirIdentity = here.onScreen?.identity ?: LivePretend.IDENTITY.takeIf { pretend != LiveKind.None },
                    theirUser = theirUser,
                    theirName = theirName,
                    // How far behind it plays, read here as it goes (the screen's talk state doesn't carry it).
                    behindMs = theirs?.let { t -> bubbleCalls.playing()?.takeIf { it.clip == t.clip }?.behindMs },
                    voices = voicesNow,
                    myUrgent = myUrgent,
                ) }
                // No "Full screen" button under the panel any more (2026-12-01, hen: "remove the full screen button").
            }
            if (!liveElsewhere) {
                // Who can hear me while I push (2026-11-25, hen): under my pill, from what they told of this push, else
                // their presence.
                val ownNow = here.mine
                val hearOf = com.chencohen.ptt.ui.talk.LocalHear.current
                val told = ownNow?.let { talk.heard[it.clip] }.orEmpty()
                val listeners = if (group == null) {
                    listOf(com.chencohen.ptt.ui.talk.PushListener(user, contact?.name ?: user, hearOf(user), told[user] ?: 0))
                } else {
                    group.members.map { m -> com.chencohen.ptt.ui.talk.PushListener(m, m, hearOf(m), told[m] ?: 0) }
                }
                com.chencohen.ptt.ui.talk.PushHearChip(ownNow?.clip, listeners, group != null)
            }
        }
        if (contact?.changedKey != null) {
            HomeCard(
                title = stringResource(R.string.chat_key_changed, contact.user),
                body = stringResource(R.string.chat_key_changed_body),
                action = stringResource(R.string.chat_key_changed_action),
                onAction = actions.acceptKeyChange,
                warning = true,
            )
        } else if (contact?.waitingApproval == true) {
            HomeCard(
                title = stringResource(R.string.chat_approval_title, contact.name),
                body = stringResource(R.string.chat_approval_body),
                action = stringResource(R.string.chat_approval_action),
                onAction = actions.shareApproveLink,
                warning = true,
            )
        }
        Isolated {
        // The newest is item 0 (the list is upside down). At the bottom (or one item from it) a new message scrolls into
        // view; scrolled up, a "New message" chip shows instead; what this phone sends always scrolls (2026-11-22, hen).
        // Rows a screen ahead of the scroll (half a screen behind) are composed and measured between frames, so a tall
        // picture row is ready before it comes in instead of being built in the frame that shows it (2026-11-28, hen:
        // "the scroll is jaggy"; the S25 lost 14-26 ms building rows on 4% of frames).
        @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
        val list = androidx.compose.foundation.lazy.rememberLazyListState(
            cacheWindow = androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow(aheadFraction = 1f, behindFraction = 0.5f),
        )
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        var unseen by androidx.compose.runtime.remember(user) { androidx.compose.runtime.mutableStateOf(false) }
        // How many came in while scrolled up (the scroll-down button's badge).
        var unseenCount by remember(user) { androidx.compose.runtime.mutableIntStateOf(0) }
        // Their live drafts and the messages they became share one row (one key), so a draft turns into its message
        // in place (2026-11-24, hen): ChatRows gives the draft's row to its message.
        // A draft whose end comes before its message (2026-11-26, hen: "it's supposed to stay in place and transition
        // to a message"): it stays where it is for a moment, so the message lands in its place, the same item, instead
        // of the draft going and the message coming in anew.
        val heldDrafts = remember(user) { androidx.compose.runtime.mutableStateMapOf<String?, String>() }
        val lastDrafts = remember(user) { arrayOf<List<Pair<String?, String>>>(emptyList()) }
        val vanished = lastDrafts[0].filter { (w, txt) -> txt.isNotBlank() && drafts.none { it.first == w } }
        androidx.compose.runtime.SideEffect {
            vanished.forEach { (w, txt) -> heldDrafts[w] = txt }
            drafts.forEach { heldDrafts.remove(it.first) }
            lastDrafts[0] = drafts
        }
        LaunchedEffect(heldDrafts.toMap()) {
            if (heldDrafts.isEmpty()) return@LaunchedEffect
            delay(DRAFT_HOLD_MS)
            heldDrafts.clear()
        }
        val liveDrafts = drafts + (vanished + heldDrafts.toList()).distinctBy { it.first }.filter { (w, _) -> drafts.none { it.first == w } }
        // How far they read: their face beside the last message of mine they read (one-to-one; not when they hide
        // their presence).
        // A face moves only on a real receipt (2026-12-06, hen: "yes" to rings waiting for the receipt). It used to go
        // to a message sent while they had the chat in view at once (2026-11-24), so a ring showed read while the
        // bubble was still waiting for their phone to say it had it.
        // Debug builds: a chat pretended read whole by them, while they are in it (DebugTriggers "pretend_read").
        val pretendRead = ChatDebug.pretendRead.value == user
        val predictedNow = if (!pretendRead) emptyMap() else allMessages.filter { it.outgoing }.associate { it.id to setOf(user) }
        // Their faces in the gaps under my messages (2026-11-26, hen): a dashed circle under the last one their phone
        // has, a ringed face after the last one they read. Not rows of the list (rows coming and going made the chat
        // jump): each gap is part of its message's own item, with no room at all without faces, and a face that moves
        // on glides from its gap to the next while one closes and the other opens. The reader's phone decides whether
        // it tells (Messaging.sendsRead), so every receipt that came shows: presence can't say, since the server hides
        // everyone's from a user who hides their own (2026-12-05, hen saw no circle of Sharon's).
        val hiddenReaders = emptySet<String>()
        // One to one, while I see them online, their face goes to the chat's end once they read all of mine and the
        // last message is theirs (2026-12-05, hen; ReadMarks.toEnd).
        val endReaders = if (group == null && (header.presence?.online == true || pretendRead)) setOf(user) else emptySet()
        // The chat's rows (2026-11-29, hen: "I think it's architecture"): worked out whole, away from the main thread, by
        // the chat's ChatRowsController from what the chat is now, and only drawn here. Threads (the chat reads in real
        // time, hen picked Fable's C: a message stays where it was sent with the replies that came before the next
        // message, and each later run of replies comes down as a piece of its own where it came), how far each of mine
        // got, the faces' gaps (never inside a tray, hen: "remove the avatar from inside the thread"), video pairs,
        // push-to-talk runs and names are all in them. A very long history (2026-11-28, hen): only the newest messages
        // are rows, and older ones join well before the scroll reaches the oldest shown.
        // What each draft answers, kept while a draft that ended is held, so it stays in its thread until its reply lands.
        val heldReplies = remember(user) { HashMap<String, com.chencohen.ptt.messaging.ReplyRef?>() }
        drafts.forEach { (w, _) -> heldReplies[w.orEmpty()] = draftReplies[w.orEmpty()] }
        // A push's words keep their mic while the draft is held for its message.
        val heldVoices = remember(user) { HashMap<String, Long>() }
        drafts.forEach { (w, _) -> draftVoices[w.orEmpty()]?.let { heldVoices[w.orEmpty()] = it } ?: heldVoices.remove(w.orEmpty()) }
        val draftLines = liveDrafts.map { (who, text) ->
            val w = who.orEmpty()
            com.chencohen.ptt.messaging.ChatDraftLine(who, text, draftCarets[w], if (drafts.any { it.first == who }) draftReplies[w] else heldReplies[w], voiceMs = heldVoices[w] ?: -1L)
        }
        val screen = androidx.compose.ui.platform.LocalConfiguration.current
        // What was unread as the chat opened (2026-12-07, hen): a line over each run of it, the chat opening at the first
        // when it is off the screen, the scroll-down button stopping at the next. Taken before the chat is marked read
        // (HomeApp tells it's on screen after this is first drawn), and kept until the chat is left. Not in the
        // floating chat or the Talk tab.
        val unreadAtOpen = remember(user) {
            if (embeddedHeader != null || stage != null) emptySet()
            else allMessages.filter { !it.outgoing && !it.read && !it.deleted }.mapTo(HashSet()) { it.id }
        }
        // Writing in the chat (2026-11-23, hen): the draft bubble at the end of the list.
        val draft = remember(user) { ChatDraft() }
        // My draft is always the chat's last bubble (MyDraft; 2026-12-21, hen picked "A, next bubble always there"): the
        // chat screen and the floating chat, in chats I can write in; not the Talk tab (its box opens the chat) nor the
        // floating bar's merged card. My push's words fill it while I hold (no box under the chat to fill).
        // Unless I keep the old way (DraftLook: the box under the chat, typed in where it is).
        draft.lifts = com.chencohen.ptt.messaging.WritingWay.of(
            DraftLook.bubble, stage == null && writeOpens == null && split?.card != true && canWriteHere(group, contact),
        ) == com.chencohen.ptt.messaging.WritingWay.BUBBLE
        val sayingHere = talk.own?.takeIf { it.chat == user }?.words ?: talk.wordsLanding?.takeIf { it.chat == user && !it.landed }?.text
        draft.saying = sayingHere
        val myDraft = if (draft.lifted(sayingHere) || (draft.lifts && draft.sending != null)) {
            if (sayingHere != null && draft.sending == null) com.chencohen.ptt.messaging.MyDraft(sayingHere, null, open = true)
            else com.chencohen.ptt.messaging.MyDraft(draft.text, draft.caret?.takeIf { draft.focused }, draft.sending, open = draft.lifted(sayingHere))
        } else null
        // The travel between the row and the chat (ChatDraft.travel): up as the box is lifted (it took the focus), down as
        // it comes back empty; not after a Send (the bubble stayed as the message), not with the system's animations off.
        val liftedNow = draft.lifted(sayingHere)
        val travelContext = androidx.compose.ui.platform.LocalContext.current
        val still = remember { android.provider.Settings.Global.getFloat(travelContext.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
        val liftSeen = remember(user) { booleanArrayOf(false) }
        LaunchedEffect(liftedNow) {
            if (!liftSeen[0]) {
                liftSeen[0] = true
                return@LaunchedEffect
            }
            if (still || !draft.lifts) return@LaunchedEffect
            try {
                if (liftedNow) {
                    draft.bubbleAt = null
                    draft.travelUp = true
                    draft.travelling = true
                    draft.travel.snapTo(0f)
                    // The bubble laid out in the chat (its row made, room being made for it), then the move.
                    val started = System.currentTimeMillis()
                    while (draft.bubbleAt == null && System.currentTimeMillis() - started < 400) delay(16)
                    if (draft.bubbleAt == null) return@LaunchedEffect
                    travelFrames(draft.travel, 1f)
                } else {
                    // Not after a Send: the bubble stayed as the message, the box fades back in the row.
                    if (draft.sending != null || draft.sentEmpty) return@LaunchedEffect
                    draft.travelTo = draft.bubbleAt ?: return@LaunchedEffect
                    draft.travelUp = false
                    draft.travelling = true
                    draft.travel.snapTo(1f)
                    travelFrames(draft.travel, 0f)
                }
            } finally {
                draft.travelling = false
            }
        }
        // The box as the rows have it: none from Send on (its words are their chip), so the move's end, closing the box, doesn't work the rows out again (it did, one heavy frame as the move landed: hen, 17:44 "janky on the last frame").
        val rowsBox = boxUi.box.let { b -> if (b.phase == com.chencohen.ptt.messaging.ReplyBox.Phase.Sending) null else chatBox?.let { com.chencohen.ptt.messaging.SentBox(b.key.orEmpty(), it.id, it.item, "", 0) } }
        val rowsInput = remember(
            screen.screenWidthDp, screen.screenHeightDp, sentUi, rowsBox, openedFolds, allMessages, group?.members, endReaders, predictedNow, chatLive.keepVoice, chatLive.keepVideo, talk.own?.clip, talk.own?.startedAt,
            here.onScreen?.clip, talk.playing?.clip, talk.playing?.live, chatLive.liveElsewhere, draftLines, liveEdits, talk.suggestCall == user, talk.wordsHidden, myDraft,
        ) {
            com.chencohen.ptt.messaging.ChatRowsInput(
                messages = allMessages, window = ChatRowsController.WINDOW, members = group?.members, endReaders = endReaders, predicted = predictedNow,
                keepVoice = chatLive.keepVoice, keepVideo = chatLive.keepVideo, ownClip = talk.own?.clip, ownStartedAt = talk.own?.startedAt,
                talkerClip = here.onScreen?.clip, playingClip = talk.playing?.clip, playingLive = talk.playing?.live == true,
                liveElsewhere = chatLive.liveElsewhere, drafts = draftLines, liveEdits = liveEdits, suggestCall = talk.suggestCall == user, now = System.currentTimeMillis(),
                viewport = com.chencohen.ptt.messaging.ReplyFold.Viewport(screen.screenWidthDp, screen.screenHeightDp),
                opened = openedFolds,
                // Once sent, the box is its sent words' chip (and then its reply's): never a box beside them again, also after the words have landed.
                box = rowsBox,
                sentBoxes = sentUi.map { com.chencohen.ptt.messaging.SentBox(it.key, it.root, it.item, it.text, it.at) },
                unread = unreadAtOpen,
                wordsHidden = talk.wordsHidden,
                mine = myDraft,
            )
        }
        val resources = androidx.compose.ui.platform.LocalContext.current.resources
        val rowsController = remember(user) { ChatRowsController(PhoneWords(resources), rowsInput, scope, kotlinx.coroutines.Dispatchers.Default) { System.currentTimeMillis() } }
        androidx.compose.runtime.DisposableEffect(rowsController) { onDispose { rowsController.close() } }
        androidx.compose.runtime.SideEffect { rowsController.show(rowsInput) }
        val rows by rowsController.state.collectAsState()
        if (split != null) androidx.compose.runtime.SideEffect { split.rows.value = rows }
        // The words sent from my draft are its message now: let go of them (else after a while, never sent through).
        val landedWords = rows.myLandedWords
        // From Send until a little after my draft became its message, nothing glides behind it: the faces under my last
        // message move down under it in the same frame as everything else (no row trailing over it).
        var landedHold by remember(user) { mutableStateOf(false) }
        LaunchedEffect(landedWords) {
            if (landedWords != null && landedWords == draft.sending) {
                landedHold = true
                draft.sending = null
                delay(600)
                landedHold = false
            }
        }
        LaunchedEffect(draft.sending) { if (draft.sending != null) { delay(10_000); draft.sending = null } }
        val rowsNow = androidx.compose.runtime.rememberUpdatedState(rows)
        // Folding and opening in place keeps the tapped line where it is on screen, its chevron only turning (2026-12-02, hen:
        // "the chevron should be to the left with the time so it wouldn't move when open"): the row above it holds its place,
        // every frame of the move (before that frame is laid out: a scroll from inside the list's measuring crashed, hen 18:07),
        // so what changes grows and shrinks below the line. [rowKey]: the row the line is in.
        var foldHold by remember(user) { mutableStateOf<Pair<String, Int>?>(null) }
        val holdContext = androidx.compose.ui.platform.LocalContext.current
        val toggleFold: (com.chencohen.ptt.messaging.ReplyFold.Fold, String) -> Unit = { f, rowKey ->
            val inView = list.layoutInfo.visibleItemsInfo
            val line = inView.firstOrNull { it.key == rowKey }
            val above = line?.let { l -> inView.firstOrNull { it.index == l.index + 1 } }
            foldHold = above?.let { (it.key as String) to it.offset }
            setFold(f, !f.open)
        }
        // A folded original's card (G, FoldCard): it says which way, as its own move already runs; the row above holds
        // its place through that move the same way.
        val toggleCard: (com.chencohen.ptt.messaging.ReplyFold.Fold, String, Boolean) -> Unit = { f, rowKey, open ->
            val inView = list.layoutInfo.visibleItemsInfo
            val line = inView.firstOrNull { it.key == rowKey }
            val above = line?.let { l -> inView.firstOrNull { it.index == l.index + 1 } }
            foldHold = above?.let { (it.key as String) to it.offset }
            setFold(f, open)
        }
        LaunchedEffect(foldHold) {
            val hold = foldHold ?: return@LaunchedEffect
            // As long as the move, which the system's animation speed stretches (Developer options), so a slowed move is held to its end too.
            val speed = android.provider.Settings.Global.getFloat(holdContext.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f).coerceAtLeast(1f)
            val until = System.nanoTime() + (900_000_000L * speed).toLong()
            while (System.nanoTime() < until && !list.isScrollInProgress) {
                androidx.compose.runtime.withFrameNanos { }
                rowsNow.value.index[hold.first]?.let { list.requestScrollToItem(it, -hold.second) }
            }
            foldHold = null
        }
        // Each reply's chip's key (ChatRows.chipKey), read as a chip is drawn without watching the rows: a reply's key
        // is set as it comes, when its tray is drawn anew anyway.
        val chipRows = remember(user) { arrayOfNulls<ChatRows>(1) }
        chipRows[0] = rows
        val chipKey: (String) -> String = remember(user) { { id -> chipRows[0]?.chipKey(id) ?: id } }
        val looksUnread: (TextMessage) -> Boolean = remember(user) { { m -> chipRows[0]?.looksUnread(m) ?: (!m.outgoing && !m.read) } }
        // How far each reply of mine got, for its chip (drawn as my bubbles: an outline until every phone has it). A state,
        // so a chip that reads it through a derived state redraws when its own reach changes and no other does.
        val reachesNow = androidx.compose.runtime.rememberUpdatedState(rows.reaches)
        val reachOf: (String) -> ReadMarks.Reach? = remember(user) { { id -> reachesNow.value[id] } }
        // The chat as its rows show it (a moment after it changed): what the list and all that goes with it reads.
        @Suppress("NAME_SHADOWING")
        val messages = rows.messages
        // Near the oldest shown (the list is upside down: its end), older messages join; looked at again as rows come.
        LaunchedEffect(list, rowsController) {
            androidx.compose.runtime.snapshotFlow {
                val info = list.layoutInfo
                val near = info.totalItemsCount > 0 && (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - ChatRowsController.AHEAD
                near to rowsNow.value
            }.collect { (near, shown) -> if (near && shown.more) rowsController.showOlder() }
        }
        // What is on screen stays where it is as rows come and go (2026-11-29, hen: "I think it's architecture"): the
        // list holds its place by the key of its first row in view (the lowest: it is upside down), and rows keep their
        // keys as older history joins above, as a reply comes down as a part of its own, as a receipt or a reply
        // changes a row. Only where that first row itself is gone (two videos just became a pair, a part of a thread
        // starts with another reply now) is there no key to hold on to: then the next row in view that is still there
        // is put back where it was, in the same frame. At the chat's end its own rules stand (below).
        val rowsWere = remember(user) { arrayOfNulls<ChatRows>(1) }
        if (rowsWere[0] !== rows) {
            val was = rowsWere[0]
            rowsWere[0] = rows
            if (was != null) androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
                val inView = list.layoutInfo.visibleItemsInfo
                val first = inView.firstOrNull()
                if (first != null && first.index > 1 && (first.key as? String)?.let { it in rows.index } == false) {
                    val held = inView.firstOrNull { (it.key as? String)?.let { key -> key in rows.index } == true }
                    if (held != null) list.requestScrollToItem(rows.index.getValue(held.key as String), -held.offset)
                }
            }
        }
        val newest = messages.lastOrNull()
        val shownDrafts = rows.drafts
        // Their draft coming or going, or turning into its message, while the chat is at its end: the end stays in view, in
        // the same frame (2026-11-26, hen's recording at 32.4 s: as testbot started typing, the circle's item moved to the
        // end as the draft, the list kept its old anchor and jumped down two items for two seconds, the newest hidden).
        val draftsShownNow = shownDrafts.isNotEmpty()
        val draftsWere = remember(user) { booleanArrayOf(false) }
        if (draftsShownNow != draftsWere[0]) {
            draftsWere[0] = draftsShownNow
            // Not while my reply box is open or opening: their draft never moves the list then (2026-12-02, hen: "when someone is live typing i can't reply to any message until i leave the chat and return").
            if (androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { list.firstVisibleItemIndex <= 1 && boxUi.box.phase == com.chencohen.ptt.messaging.ReplyBox.Phase.Closed }) list.requestScrollToItem(0)
        }
        LaunchedEffect(newest?.id) {
            if (newest == null) return@LaunchedEffect
            // A draft that became this message is in its place already. Mine, sent with the keyboard up: my next (empty)
            // draft is under it at once, and the chat rises for it in one calm move (2026-12-21, hen: "lets keep the
            // keyboard open and all messages move up to create a space for new draft bubble").
            if (rowsNow.value.mineLanded(newest.id) && draft.editing) {
                list.glideToEnd(NEXT_DRAFT_MS)
                return@LaunchedEffect
            }
            if (rowsNow.value.landed(newest.id) || rowsNow.value.mineLanded(newest.id)) return@LaunchedEffect
            // Only a text I send takes me to the end from up the list. A push of mine (held, hands-free and its renewals,
            // a voice message) leaves the list where I am, and shows as unseen at the arrow (2026-11-30, hen: "when I
            // scrolled up and push the record button it scrolls to the end, I don't think it should").
            // While my reply box is open or opening nothing of theirs moves the list: their message counts as unseen, as
            // when scrolled up, and my own sent reply is carried by the box's Send move (2026-12-02, hen: "when someone is live typing i can't reply to any message until i leave the chat and return").
            val boxOut = boxUi.box.phase != com.chencohen.ptt.messaging.ReplyBox.Phase.Closed
            if (boxOut && newest.outgoing) return@LaunchedEffect
            val atEnd = list.firstVisibleItemIndex <= 1 && !boxOut
            if (atEnd || (newest.outgoing && newest.clip == null)) {
                list.glideToEnd()
                unseen = false
            } else {
                unseen = true
                if (!newest.outgoing) unseenCount++
            }
        }
        Isolated {
        // How far each of mine got (2026-11-26, hen): its bubble is a dashed outline until the server has it, a whole
        // outline on the server, and fills green once every participant's phone has it. (From what really came, not
        // from what is taken as read while they watch.)
        val reaches = rows.reaches
        val threading = rows.replies
        val time = rows.timeline
        val placesNow = androidx.compose.runtime.rememberUpdatedState(rows.places)
        val homes = remember(user) { MarkHomes() }
        // Faces of one thread's tray don't walk from reply to reply: they come in at their new place.
        // A gap in a thread is a reply's, its tray's top, or the foot after its replies (ReadMarks.inThreads): by the
        // message they answer.
        homes.together = { a, b ->
            fun rootOf(host: String): String? {
                val m = allMessages.firstOrNull { it.id == ReadMarks.hostMessage(host) } ?: return null
                return m.replyTo?.id ?: m.id.takeIf { host.startsWith("foot@") }
            }
            val ra = rootOf(a)
            ra != null && ra == rootOf(b) && (a.contains('@') || b.contains('@') || allMessages.firstOrNull { it.id == a }?.replyTo?.item == allMessages.firstOrNull { it.id == b }?.replyTo?.item)
        }
        val marks by remember(user) { androidx.compose.runtime.derivedStateOf { homes.shown(placesNow.value) } }
        // My last message (a reply too): its faces' room is always kept (MarkGap.keep), so their face only fades in there.
        // The line of faces under my last message, folded away while a reply is written (hen: "in writing a reply, don't show the avatars line").
        val facesLine: () -> Float = remember(boxUi) { { com.chencohen.ptt.messaging.ReplyBoxMotion.facesShown(boxUi.box.phase, boxUi.p) } }
        val lastMine = rows.lastMine
        // Every message has a gap for faces (it takes no room without one): in a group a member's face sits after the
        // last message they read, whoever wrote it (2026-12-05, hen), and one to one their face sits under their own
        // message once they wrote it after reading mine (ReadMarks.progress). One to one only mine and the chat's last
        // message had a gap until 2026-12-14, so their face under their last message was gone the moment I sent the
        // next one, until they read it (hen: "why i don't see sharon face after i sent a message").
        val gapUnder = { _: TextMessage -> true }
        // While gaps open and close, the bubbles follow them in the same frame (no glide of their own trailing).
        val gapsNow = marks.filterValues { faces -> faces.any { !it.under } }.keys
        val gapsWere = remember(user) { arrayOf(gapsNow) }
        var gapsMoving by remember(user) { mutableStateOf(false) }
        val gapsChanged = gapsWere[0] != gapsNow
        if (gapsChanged) androidx.compose.runtime.SideEffect {
            gapsWere[0] = gapsNow
            gapsMoving = true
        }
        LaunchedEffect(gapsNow) {
            delay(LINE_MS + 150L)
            gapsMoving = false
        }
        val marksAcross = marksAcross((androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp - 24).dp)
        val nameOfMark: (String) -> String = { who -> if (group == null) contact?.name ?: who else who }
        // My last message is a reply kept under message [root]: the room is kept in the gap after its replies (ReadMarks.foot).
        val lastKeptUnder = lastMine?.takeIf { it in time.kept }?.let { id -> allMessages.firstOrNull { it.id == id }?.replyTo?.id }
        // "Tell me" under my last message while it hasn't arrived a minute after sending (2026-12-17, hen; mock
        // notify-read/, only B's chip; TellWhen.chip): a tap turns on It arrives for the chat. Only where the chat has
        // its options (not the floating chat).
        val tellOptions = LocalChatOptions.current
        val lastMineMessage = lastMine?.let { id -> allMessages.lastOrNull { it.id == id } }
        // The chip's message (TellWhen.chipOn): my newest one that needs it, the one before kept until then.
        var tellNow by remember(user) { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
        val myMessages = allMessages.filter { it.outgoing && !it.deleted }
        val chipMessage = if (tellOptions == null) null else com.chencohen.ptt.messaging.TellWhen.chipOn(
            myMessages, { reaches[it] }, tellOptions.view.tellArrives, tellNow,
        )
        val chipHost = chipMessage?.id
        val tellChipBody: @Composable () -> Unit = {
            if (tellOptions != null && chipMessage != null) TellMeChip(chipMessage, reaches[chipMessage.id], tellOptions)
        }
        val tellChip: (@Composable () -> Unit)? = tellChipBody.takeIf { chipMessage != null }
        // Its row has room only while it shows (FaceRows); the minute is looked at again by the clock.
        val tellShown = chipMessage != null
        val tellChangesAt = if (tellOptions != null) com.chencohen.ptt.messaging.TellWhen.chipOnChangesAt(myMessages, { reaches[it] }, tellNow) else null
        LaunchedEffect(tellChangesAt) {
            if (tellChangesAt != null) {
                delay((tellChangesAt - System.currentTimeMillis()).coerceAtLeast(0) + 200)
                tellNow = System.currentTimeMillis()
            }
        }
        // Faces in a tray (ReadMarks.inThreads): after each reply that is in its place here (kept under the message: the
        // later ones are faced in their own part), and over the first one, who stopped at the message itself.
        val trayFaces: @Composable (TextMessage) -> Unit = { m ->
            if (m.id in time.kept) MarkGap(m.id, marks[m.id].orEmpty(), homes, marksAcross, nameOfMark, shownBy = facesLine)
        }
        // In a later part: after each of its replies but its last, whose faces are after the part (its foot).
        val pieceFaces: @Composable (TextMessage) -> Unit = { m -> if (m.id !in time.kept) MarkGap(m.id, marks[m.id].orEmpty(), homes, marksAcross, nameOfMark, shownBy = facesLine) }
        val trayTop: (List<TextMessage>) -> (@Composable () -> Unit)? = { replies ->
            replies.firstOrNull()?.takeIf { it.id in time.kept }?.let { first ->
                { ReadMarks.threadTop(first.id).let { host -> MarkGap(host, marks[host].orEmpty(), homes, marksAcross, nameOfMark, shownBy = facesLine) } }
            }
        }
        // Writing in the chat (2026-11-23, hen): the draft bubble at the end of the list.
        val canWrite = canWriteHere(group, contact)
        // The writing bubble itself (not its padded row): where the box that travels into a thread starts from, and returns to.
        draft.onPlaced = { boxUi.composer = it }
        // The chat screen's writing box is the pill (2026-12-21, hen); not the floating chat's nor the Talk tab's.
        val pillHere = split == null && !embedded && stage == null && writeOpens == null
        boxUi.homePill = pillHere
        boxUi.homeLead = if (pillHere && !draft.lifts && actions.attach != null) WRITE_PILL_LEAD else 0.dp
        // While a box is out the travelling box is the bubble; the + beside it fades with the move (ReplyBoxMotion.composerSide).
        draft.bubbleShown = { if (com.chencohen.ptt.messaging.ReplyBoxMotion.composerShown(boxUi.phase)) 1f else 0f }
        draft.sideShown = { com.chencohen.ptt.messaging.ReplyBoxMotion.composerSide(boxUi.phase, boxUi.p, boxUi.box.place) }
        val focus = remember { androidx.compose.ui.focus.FocusRequester() }
        val focusHere = androidx.compose.ui.platform.LocalFocusManager.current
        val keyboardHere = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        // Split in two windows, the writing bubble is in the bottom one: its focus and its keyboard.
        val focusManager = remember(split, focusHere) { SplitFocus { split?.focusManager ?: focusHere } }
        val keyboard: SplitKeyboard = remember(split, keyboardHere) { SplitKeyboard { split?.keyboard ?: keyboardHere } }
        // A tap on my draft's bubble: the box (its field, in the writing row) takes the focus with its caret there.
        val draftTapped: (Int) -> Unit = { at ->
            draft.caretAsk = at
            draft.editing = true
            runCatching { focus.requestFocus() }
            keyboard.show()
        }
        draft.tap = draftTapped
        if (split != null) androidx.compose.runtime.SideEffect { split.draft.value = draft }
        // The floating chat growing into the app's chat, or shrinking back (ChatHandover; 2026-11-26, hen): both show
        // the chat the same way at the moment one takes over from the other, so nothing moves then: at its end, the
        // keyboard away, the draft resting with the same words.
        LaunchedEffect(embeddedCalm) {
            if (embeddedCalm) {
                focusManager.clearFocus()
                keyboard?.hide()
                draft.editing = false
            }
        }
        // In the floating chat the window takes the keys only at its first touch (the app under it keeps its keyboard
        // until then), so the tap that starts writing comes before the window can show a keyboard: asked again as the
        // keys arrive.
        LaunchedEffect(draft.editing) {
            if (embeddedHeader != null && draft.editing) {
                repeat(3) {
                    delay(200)
                    if (draft.editing && !embeddedCalm) keyboard?.show()
                }
            }
        }
        val landing = if (embeddedHeader == null) ChatHandover.landing.value?.takeIf { it.chat == user } else null
        LaunchedEffect(landing?.at) {
            if (landing != null) {
                ChatHandover.landing.value = null
                if (System.currentTimeMillis() - landing.at > 15_000) return@LaunchedEffect
                focusManager.clearFocus()
                keyboard?.hide()
                draft.editing = false
                if (landing.draft.isNotBlank()) draft.text = landing.draft
                // From the Talk tab's writing bubble: writing at once.
                if (landing.write) draft.editing = true
                list.scrollToItem(0)
            }
        }
        Isolated {
        // The message sent from the draft: its slot is kept, unseen, while the draft flies into it.
        flight.claim(newest)
        val sentMorph = flight.id
        LaunchedEffect(flight.body) {
            if (flight.body == null) return@LaunchedEffect
            // Its slot measured (the message is in the list), or, after a second without, no flight.
            val started = System.currentTimeMillis()
            while (flight.to == null && System.currentTimeMillis() - started < 1_000) delay(16)
            // And settled: its first place is often not its last (the list keeps its end a frame later), and flying at a
            // place that moves bent the path (2026-12-12, hen's recording at 5x slow: sideways first, then up; "the
            // objects should move in straight line").
            var seen = flight.to
            var still = 0
            while (seen != null && still < 2 && System.currentTimeMillis() - started < 400) {
                androidx.compose.runtime.withFrameNanos { }
                val now = flight.to
                if (now == seen) still++ else { still = 0; seen = now }
            }
            if (flight.to != null) {
                flight.progress.snapTo(0f)
                flight.progress.animateTo(1f, androidx.compose.animation.core.tween(FLIGHT_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            }
            // The real message and no overlay, in the same frame.
            flight.land()
        }
        // Leaving the chat ends a live draft (it fades on the other phone).
        androidx.compose.runtime.DisposableEffect(user) { onDispose { actions.draft("", -1, -1) } }
        Isolated {
        // Push-to-video from the chat (2026-11-23, hen): the camera kept open while the chat shows, so a press sends
        // it at once; what this phone sends shows live in its bubble at the end of the chat, and stays as the video.
        // Released after a minute untouched (2026-11-24, hen), opened again at the next touch.
        var cameraIdle by remember(user) { mutableStateOf(false) }
        // The touches are watched here, not read in composition: each touch rebuilt the whole chat (2026-11-28).
        LaunchedEffect(pushVideo) {
            androidx.compose.runtime.snapshotFlow { flight.touches }.collectLatest {
                cameraIdle = false
                delay(60_000)
                cameraIdle = true
            }
        }
        val recordingVoice = talk.own?.takeIf { it.chat == user && it.phase == TalkPhase.VOICE } != null
        val talkingHere = here.mine != null
        // Hands-free (2026-11-24, hen): the Talk button slid up to the lock keeps sending until Stop; the server ends a
        // floor at 60 s, so my push's store lets it go and takes it again at 55 s (PushRuns, refactor step 2: the chat
        // holds no flag, no loop and no timer of its own; a quick tap, Stop being final, and the pause of a hands-free
        // run in another chat are the store's too).
        // One to one, both talk at once (2026-11-25, hen: "both parties to be able to transmit simultaneously"): a press
        // while they talk starts at once, nothing waits (2026-11-27, hen: "remove this logic").
        // (Or pretended to, in a test build: TestBubble.)
        val pretendTheirs by LivePretend.theirs.collectAsState()
        fun say(what: String) = android.util.Log.i(CHAT_TALK, what)
        val lockContext = androidx.compose.ui.platform.LocalContext.current
        val cameraBusyNote = androidx.compose.ui.res.stringResource(R.string.talk_camera_busy)
        val ownHere = talk.own?.takeIf { it.chat == user }
        val runNow by androidx.compose.runtime.rememberUpdatedState(talk.runs[user])
        /**
         * This screen locked the run (or took it back from the floating window): it is the one that hands it to the
         * floating window as it goes off the screen. Not a hands-free holder (the run is the store's): another surface
         * of the same chat (the Talk tab's page) going never touches it.
         */
        val lockedHere = remember(user) { booleanArrayOf(false) }
        // Each change of this phone's own burst here, in the log: what is sent, against what the buttons did.
        Isolated {
        LaunchedEffect(ownHere?.clip, ownHere?.phase, here.mine?.state) {
            say("own: " + (ownHere?.let { "${it.phase} ${it.clip.takeLast(6)}" } ?: "none") + " (run ${here.mine?.state} ${here.mine?.mode})")
        }
        }
        // Hands-free and the chat goes off the screen (the app to the back, or another page): the run goes on, drawn in
        // the floating window (2026-11-27, hen; FloatingStore: the chat isn't on screen any more, so the window shows
        // my run, nothing handed over); [keep]: when that can't show (the screen went off), it goes on here as before,
        // else (the chat left) it stops. The floating chat never stops it (shared rule: HandsFreeLeave).
        fun leftWhileHandsFree(why: String, keep: Boolean) {
            val leave = com.chencohen.ptt.talk.live.HandsFreeLeave.of(
                handsFree = runNow?.handsFree == true, heldHere = lockedHere[0], floatingChat = actions.floatingChat,
                floatingMayShow = actions.floatingAllowed?.invoke() == true, appLeft = keep,
            ) ?: return
            say("$why while hands-free: " + when (leave) {
                com.chencohen.ptt.talk.live.HandsFreeLeave.GOES_ON -> if (actions.floatingChat) "goes on (floating chat)" else if (keep) "goes on in the floating window" else "goes on (the call at the top)"
                com.chencohen.ptt.talk.live.HandsFreeLeave.STAYS_HERE -> "goes on here"
                com.chencohen.ptt.talk.live.HandsFreeLeave.ENDS -> "ends"
            })
            if (leave == com.chencohen.ptt.talk.live.HandsFreeLeave.STAYS_HERE) return
            lockedHere[0] = false
            if (leave == com.chencohen.ptt.talk.live.HandsFreeLeave.ENDS) actions.stopPush()
        }
        Isolated {
        androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { leftWhileHandsFree("app left", keep = true) }
        // On screen (opened, or the app back in front): my hands-free run here is this screen's to hand on as it goes
        // (the floating window for this chat goes by itself: FloatingStore).
        androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_START) {
            if (runNow?.handsFree == true && !lockedHere[0]) {
                lockedHere[0] = true
                say("on screen while hands-free: drawn here")
            }
        }
        androidx.compose.runtime.DisposableEffect(user) { onDispose { leftWhileHandsFree("chat left", keep = false) } }
        // Kept open while live hands-free (2026-11-24: after a minute untouched it was let go, so the next
        // renewal went out as voice only).
        // Hands-free video (2026-11-24, hen): the camera opens as the finger starts sliding up from the Talk button, so the
        // video starts fast at the lock.
        val myVideo = here.mine?.video == true || (pushVideo && talkingHere)
        com.chencohen.ptt.ui.talk.WarmCamera(user, canWrite && !chatLive.anyCall && (sliding || chatLive.roomCallCamera || myVideo), warmCamera)
        }
        // Both talking at once (2026-11-25: one to one, both can): I'm live and so are they, so the room can become the
        // call (hen: "how to make it a video call?").
        val bothLive = com.chencohen.ptt.talk.live.BothLive.of(here, group != null, chatLive.liveWaiting)
        // The room becomes the call: my push's runs end there (Talk.callStarted), the call carries the media.
        val makeCall: () -> Unit = {
            lockedHere[0] = false
            actions.callInChat?.invoke()
        }
        androidx.compose.runtime.SideEffect {
            bothLiveNow = bothLive
        }
        Isolated {
        // The call ended (2026-11-30, End call): mine here ended in the store too (Talk.endCall). When they ended it, the
        // live row says it with the call-ended pill (CallEnded), no words.
        val hungUp = here.hungUp
        val seenHangUp = remember(user) { arrayOf(hungUp) }
        LaunchedEffect(hungUp) {
            if (hungUp == null || hungUp == seenHangUp[0]) return@LaunchedEffect
            seenHangUp[0] = hungUp
            lockedHere[0] = false
        }
        // Home takes a video call from this chat at once while I'm hands-free here (BothLive.takesAtOnce). Both live
        // becomes a call (the setting) after BothLive.AUTO_CALL_MS both live on this screen.
        LaunchedEffect(bothLive, chatLive.autoCall) {
            if (bothLive && chatLive.autoCall && actions.callInChat != null) {
                delay(com.chencohen.ptt.talk.live.BothLive.AUTO_CALL_MS)
                makeCall()
            }
        }
        // A draft that grows (a new line) stays in view, if the list was at the bottom (2026-11-23, hen).
        // Their draft counts as a new message for scrolling: appearing or growing at the bottom, the list glides to it.
        val draftText = shownDrafts.joinToString("\n") { it.text }
        // Never while my reply box is open or opening: the glide would preempt the box's own scrolls (2026-12-02, hen: "when someone is live typing i can't reply to any message until i leave the chat and return").
        LaunchedEffect(draftText) { if (draftText.isNotEmpty() && list.firstVisibleItemIndex <= 1 && boxUi.box.phase == com.chencohen.ptt.messaging.ReplyBox.Phase.Closed) list.glideToEnd() }
        // Scroll positions are read in effects and in the small composables that show them, never in this one's
        // composition: a read here rebuilt the whole chat as the scroll crossed it (2026-11-28, hen: "the scroll in chat
        // still janky"; Perfetto on the S25: the slow frames were this screen recomposing, run in the interpreter).
        LaunchedEffect(list, user) {
            androidx.compose.runtime.snapshotFlow { list.firstVisibleItemIndex == 0 }.collect { atBottom ->
                if (atBottom) {
                    unseen = false
                    unseenCount = 0
                }
            }
        }
        }
        Isolated {
        val replies = threading
        // The pictures about to scroll in are loaded first, in the background (2026-11-28, hen): the messages' own, and
        // those a thread's later part shows, its picture across the screen or the tiny one in its corner (2026-11-29,
        // hen: "it's happening when revealing threads"; a part's picture is its message's, often far up the chat and
        // not drawn lately, and was only decoded once the part's row was being made).
        com.chencohen.ptt.ui.media.PrefetchPictures(list, rows, actions.mediaPreview) { message, item -> loadReplyThumb(message, item, actions.mediaPreview, PIECE_THUMB_SIDE) }
        // A reply that came since the chat opened, to a message up in the chat: the pill over the bottom says so.
        val seenReplies = remember(user) { HashSet<String>(replies.inThread) }
        val newReplies = remember(user) { androidx.compose.runtime.mutableStateListOf<TextMessage>() }
        LaunchedEffect(replies) {
            val fresh = messages.filter { it.id in replies.inThread && it.id !in seenReplies }
            seenReplies += fresh.map { it.id }
            newReplies += fresh.filter { !it.outgoing }
        }
        // Push-to-talk from both sides with nothing else between, ten minutes apart at most, is one session: one quiet
        // line (2026-11-24, hen: "Push-to-talk · testbot ×5, you ×4 · 21:40–21:45"), a tap lists them. Open ones by
        // their row's key (the run's first burst), which stays as bursts join the run.
        val openSessions = remember(user) { androidx.compose.runtime.mutableStateListOf<String>() }
        // A swipe to reply on a message that is several rows pulls them all (SwipeShare), by message.
        val swipes = remember(user) { MessageSwipes(scope) }
        // The draft and the buttons float over the chat (2026-11-23, hen: no band behind them): the list scrolls
        // under them to the bottom of the screen, with room at its end so its last message clears them.
        val density = androidx.compose.ui.platform.LocalDensity.current
        // More unread than fits (2026-12-07, hen picked "open right at the first unread"): the chat opens with the first
        // unread line near its top, the older ones above it; all of it on the screen, at the end as always.
        LaunchedEffect(rowsController) {
            val oldest = allMessages.firstOrNull { it.id in unreadAtOpen } ?: return@LaunchedEffect
            rowsController.showThrough(oldest.id)
            // After the opening's own glide to the end has looked (it would take the chat back down).
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            var waited = 0
            while (waited++ < 60 && (rowsNow.value.firstUnread == null || list.layoutInfo.visibleItemsInfo.isEmpty())) androidx.compose.runtime.withFrameNanos { }
            val line = rowsNow.value.firstUnread ?: return@LaunchedEffect
            if (list.isScrollInProgress || list.firstVisibleItemIndex > 1) return@LaunchedEffect
            if (list.layoutInfo.visibleItemsInfo.any { it.index == line }) return@LaunchedEffect
            list.scrollToItem(line, -list.unreadLineRoom(density))
        }
        // The part of a thread a jump just landed on, and how lit it still is (see jump below).
        var litKey by remember(user) { mutableStateOf<Any?>(null) }
        val glow = remember(user) { androidx.compose.animation.core.Animatable(0f) }
        var floatingHeight by remember { androidx.compose.runtime.mutableIntStateOf(0) }
        // As measured, every frame (no animation of its own: it moves with the keyboard and the row).
        // Split: the writing bubble and the buttons aren't over this list (they float in their own window below it).
        // The room the floating bottom takes, read where things are measured and placed (roomBelow, LiveRoom), never while the
        // screen is composed: it changes every frame while the keyboard or the writing box moves, and only layouts follow it.
        val floatingPx: () -> Int = { if (split != null) 0 else floatingHeight }
        // The solid strip behind the buttons (2026-11-26, hen), as it is now (it folds away with the keyboard).
        var stripHeight by remember { androidx.compose.runtime.mutableIntStateOf(0) }
        // How far up the chat's rows end when a box has opened: the keyboard's room over the navigation bar, less the main
        // box's seat and the button row, which the bottom gives up under them (the floating chat's bottom is another window's).
        boxUi.openRiseNow = {
            if (split != null) 0f
            else navBars.getBottom(navDensity).let { nav ->
                com.chencohen.ptt.messaging.ReplyBoxMotion.openRise((boxUi.keyboardFrom - nav).coerceAtLeast(0), (maxOf(keyboardRoom.target(), boxUi.keyboardFrom) - nav).coerceAtLeast(0), boxUi.composerSeatHeight, stripHeight)
            }
        }
        val autoplay = remember(user) { VideoAutoplay() }
        // A video playing here with sound stops (muted autoplay takes over) when another is the most visible one, or
        // it leaves the screen (2026-11-24, hen).
        val withSound = talk.playing?.takeIf { it.video && fullVideo == null }?.clip
        LaunchedEffect(withSound) {
            if (withSound == null) return@LaunchedEffect
            androidx.compose.runtime.snapshotFlow {
                val shown = list.layoutInfo.visibleItemsInfo.any { (it.key as? String)?.let { k -> k == withSound || k == "pair@$withSound" || k.endsWith(withSound) } == true }
                val other = autoplay.current?.takeIf { it != withSound }
                !shown || other != null
            }.collect { leave -> if (leave) actions.stopClip() }
        }
        Isolated {
        Box(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { autoplay.viewport = it.boundsInWindow() }) {
            // Replies sit in their thread's sheet (2026-11-29, hen: "1 · Lift"), not in the chat's flow.
            val canReply = { m: TextMessage -> canWrite && actions.replyTo != null && selected.isEmpty() && !m.deleted && m.call == null && m.media?.quiet != true }
            // In the sheet every reply is a bubble of the chat, on its own side.
            val replyRow: @Composable (TextMessage, Boolean) -> Unit = { m, rootMine ->
                val faces = if (m.outgoing) marks[m.id].orEmpty() else emptyList()
                Column(Modifier.zIndex(if (faces.isEmpty()) 0f else 1f)) {
                    SwipeToReply(canReply(m), { actions.replyTo?.invoke(m.id, "") }) {
                        val edit = edits.of(m.id)
                        if (edit != null && m.media == null) {
                            EditBubble(
                                edit,
                                change = { v ->
                                    edit.value = v
                                    actions.editLive(m.id, v.text, v.selection.start, v.selection.end)
                                },
                                done = { save -> if (save) actions.edit(m.id, edit.value.text) else actions.editLive(m.id, null, -1, -1) },
                                gone = { edits.gone(edit) },
                                filled = reaches[m.id] == ReadMarks.Reach.RECEIVED,
                            )
                        } else MemberHue(if (m.outgoing) null else m.author) {
                            Bubble(
                                m, actions, bubbleCalls, showAuthor = group != null && !m.outgoing, group = group != null, reach = reaches[m.id],
                                side = if (rootMine) Alignment.CenterEnd else Alignment.CenterStart,
                                // My reply just sent: Send's slot in the thread's page, kept unseen while the writing
                                // bubble flies into it, as in the chat (2026-11-29, hen: "i should see the bubble
                                // transform into a message with animation, just like in chat").
                                bubbleModifier = if (m.id == sentMorph) Modifier.onGloballyPositioned { flight.to = androidx.compose.ui.geometry.Rect(it.positionInWindow(), androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat())) }.graphicsLayer { alpha = 0f }
                                else Modifier.seeThrough(seeThrough),
                                liveEdit = liveEdits[m.id]?.takeIf { System.currentTimeMillis() - it.at < com.chencohen.ptt.messaging.Draft.FRESH_MS },
                                startEdit = if (m.outgoing && m.media == null && m.clip == null && m.face == 0 && !m.deleted && canWrite && selected.isEmpty()) { offset, width -> edits.start(Editing(m.id, m.body, offset, width)) } else null,
                                selected = m.id in selected,
                                select = { if (m.id in selected) selected.remove(m.id) else selected.add(m.id) },
                                selecting = selected.isNotEmpty(),
                            )
                        }
                    }
                }
            }
            // A jump to another part of a thread: at once, then the part glows for 600 ms, held 200 and fading 400, so
            // it says "this is the thread" (2026-11-29, hen: "make some brief highlight indication that this is the
            // thread, don't show full scroll animation"; Fable's mockups/replies/v5/jump-highlight.png).
            // It and the thread's line below are made once for the chat, not each time the list is built (2026-11-29,
            // hen: "I think it's architecture"): a row given a new one each time counted as changed and was built again.
            val jumpEdge = with(density) { JUMP_EDGE.toPx() }
            // A row older than the ones shown (a part's head going up to a message from days ago) isn't in the list: its
            // history joins first, and the jump waits until its row is laid out (2026-12-02, hen: "when i tap on the header
            // of segments it should go to the original message, its not working"; the tap did nothing).
            val reveal: suspend (String) -> Boolean = remember(user, rowsController) {
                { key ->
                    rowsNow.value.index[key] != null || rowsController.showThrough(key) &&
                        kotlinx.coroutines.withTimeoutOrNull(3_000) {
                            androidx.compose.runtime.snapshotFlow { rowsNow.value.index[key] }.first { it != null }
                            androidx.compose.runtime.withFrameNanos { }
                        } != null
                }
            }
            val jump: (String, Boolean) -> Unit = remember(user, list, jumpEdge, reveal) {
                { key, down ->
                    scope.launch {
                        if (!reveal(key)) return@launch
                        list.goTo(down, jumpEdge) {
                            rowsNow.value.index[key]
                        }
                        // What glows is the whole it is a row of: every row of the part, the trays of the message.
                        litKey = rowsNow.value.row(key)?.group ?: key
                        glow.snapTo(1f)
                        delay(200)
                        glow.animateTo(0f, androidx.compose.animation.core.tween(400, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
                    }
                    Unit
                }
            }
            // To the head of what a part answers: a picture message's top half (its rows go down from there), the picture, a text message; a tall one shows its start.
            // Its row is looked up once its history is shown.
            val jumpHead: (String, TextMessage, String) -> Unit = { up, root, item ->
                scope.launch {
                    if (!reveal(up)) return@launch
                    val key = if (item.isEmpty() && root.media != null && !root.deleted) com.chencohen.ptt.messaging.ChatRow.topKey(root.id) else up
                    jump(if (rowsNow.value.index[key] != null) key else up, true)
                }
            }
            // The whole message's replies in its foot (a text bubble's, a picture message's bottom half's); a tap opens
            // their page. (The replies to one picture are rows of their own: trayRow.)
            // Their live drafts written in the thread go at its end (2026-11-30, hen: "if someone live-types inside a
            // thread, I want to see it live in the thread"): [live], from the row.
            val threadLine: @Composable (TextMessage, Color, List<ChatRow.LiveDraft>) -> Unit = remember(user, jump) {
                { root, ink, live ->
                    val item = ""
                    // While its sheet is up they are there, not here (2026-11-29, hen: "hiding the replies because that
                    // information is already in the sheet").
                    if (threadSheet?.id != root.id || threadSheet?.item != item) {
                    // In the message's own colour (theirs: the member's in a group).
                    val colour = if (root.outgoing) LibraryColors.Mine else LibraryColors.Theirs
                    // Every reply, the later ones too, also in the message itself (2026-11-29, hen: "i still want to be able to see
                    // all reactions in the original bubble"); the later ones show again where they came, as pieces.
                    // Folded (ReplyFold): only its first part, then the link down; opened, the whole thread (ChatRows.trayOf).
                    val tray = rowsNow.value.trayOf(root.id, item)
                    val thread = tray?.replies.orEmpty()
                    // The dividers are made once per thread, not each time the row is composed (2026-11-29, hen: "it's
                    // happening when revealing threads").
                    val parts = tray?.parts.orEmpty()
                    val dividers = remember(thread, parts) {
                        buildMap<String, @Composable () -> Unit> {
                            thread.firstOrNull()?.let { first -> put(first.id) { LaterDivider(first.at, null) } }
                            parts.forEach { part -> put(part.first) { LaterDivider(part.at) { jump(part.key, true) } } }
                        }
                    }
                    ReplyCard(
                        thread, root.outgoing, false, ink, colour,
                        // A tray opens its own thread: one picture's, or the whole message's (2026-11-29, hen: "there
                        // should be threads on image, or whole message", a picture's showing the whole message's "is confusing").
                        { openThread(root.id, item) },
                        replyHere = { openReplyBox(root.id, item) },
                        // Over each run of replies a divider with when it came, grouping it; a later run's goes down to
                        // where it shows. The replies here show no time of their own (2026-11-29, hen: "isn't it supposed
                        // to group messages in a row?", "show time only on deviders, non on messages in the main thread").
                        dividers = dividers,
                        times = false,
                        footer = tray?.later?.let { later -> { ThreadLink(laterLabel(tray.after, tray.nextAt), { jump(later, true) }) } },
                        glow = { if (litKey == root.id) glow.value else 0f },
                        live = live,
                        faces = trayFaces,
                        top = trayTop(thread),
                        chipKey = chipKey,
                        looksUnread = looksUnread,
                        reach = reachOf,
                    )
                    }
                }
            }
            // One row of the replies under a picture (a long tray is several rows of the list, six replies each): the
            // same tray, cut where a row ends.
            val trayRow: @Composable (ChatRow.MediaTray, Boolean) -> Unit = remember(user, jump) {
                { row, end ->
                    val root = row.bubble.message
                    if (threadSheet?.id != root.id || threadSheet?.item != row.item) {
                        val colour = if (root.outgoing) LibraryColors.Mine else LibraryColors.Theirs
                        val dividers = remember(row.replies, row.parts, row.opens) {
                            buildMap<String, @Composable () -> Unit> {
                                if (row.opens) row.replies.firstOrNull()?.let { first -> put(first.id) { LaterDivider(first.at, null) } }
                                row.parts.forEach { part -> put(part.first) { LaterDivider(part.at) { jump(part.key, true) } } }
                            }
                        }
                        ReplyCard(
                            row.replies, root.outgoing, true, if (root.outgoing) LibraryColors.OnMine else LibraryColors.OnTheirs, colour,
                            { openThread(root.id, row.item) },
                            replyHere = { openReplyBox(root.id, row.item) },
                            end = end,
                            dividers = dividers,
                            times = false,
                            glow = { if (litKey == root.id) glow.value else 0f },
                            opens = row.opens, closes = row.closes,
                            footer = row.later?.let { later -> { ThreadLink(laterLabel(row.after, row.nextAt), { jump(later, true) }) } },
                            live = row.live,
                            faces = trayFaces,
                            top = if (row.opens) trayTop(row.replies) else null,
                            chipKey = chipKey,
                            looksUnread = looksUnread,
                            reach = reachOf,
                        )
                    }
                }
            }
            // A folded original's card's replies (FoldCard): its first part (opening its card, the first run's time over
            // it) or its later replies (a divider over each later run, going down to its part); the card is drawn on the
            // chat's background, so these are its windows, as an earlier part's (ThreadPiece).
            val cardTray: @Composable (TextMessage, String, List<TextMessage>, List<ChatRow.Part>, Boolean) -> Unit = remember(user, jump) {
                { root, item, replies, parts, opens ->
                    val colour = if (root.outgoing) LibraryColors.Mine else LibraryColors.Theirs
                    val dividers = remember(replies, parts, opens) {
                        buildMap<String, @Composable () -> Unit> {
                            if (opens) replies.firstOrNull()?.let { first -> put(first.id) { LaterDivider(first.at, null) } }
                            parts.forEach { part -> put(part.first) { LaterDivider(part.at) { jump(part.key, true) } } }
                        }
                    }
                    ReplyCard(
                        replies, root.outgoing, true, if (root.outgoing) LibraryColors.OnMine else LibraryColors.OnTheirs, colour,
                        { openThread(root.id, item) },
                        replyHere = { openReplyBox(root.id, item) },
                        dividers = dividers,
                        times = false,
                        glow = { if (litKey == root.id) glow.value else 0f },
                        opens = opens, closes = false,
                        side = 0.dp,
                        faces = trayFaces,
                        top = if (opens) trayTop(replies) else null,
                        chipKey = chipKey,
                        looksUnread = looksUnread,
                        reach = reachOf,
                    )
                }
            }
          // The writing box in the chat list and on the message page (2026-12-02, hen): one effect runs its moves, each one eased
          // progress that every part reads (ReplyBoxMotion): its slot's height, its travel, its turn into the chip, the composer's room.
          val place = com.chencohen.ptt.messaging.ReplyBox.Place.Chat
          val actionsNow = androidx.compose.runtime.rememberUpdatedState(actions)
          val imeBottom = androidx.compose.runtime.rememberUpdatedState(androidx.compose.foundation.layout.WindowInsets.ime.getBottom(density))
          val chatBoxKey = boxUi.box.key?.takeIf { chatBox != null }
          val chatBoxRow = chatBoxKey?.let { rows.rowOfDraft(it) }
          val chatBoxRowNow = androidx.compose.runtime.rememberUpdatedState(chatBoxRow)
          val rowsNow = androidx.compose.runtime.rememberUpdatedState(rows)
          val boxWords = boxUi.box.key?.let { pageText[com.chencohen.ptt.messaging.ReplyBox.wordsKey(it)] }.orEmpty()
          val boxWordsNow = androidx.compose.runtime.rememberUpdatedState(boxWords)
          // Send: the words go with what they answer (never what the composer answers by the time the send runs), and the box
          // turns into their chip, which has the box's key and which the reply then takes.
          val sendBox: (String) -> Unit = sendBox@{ text ->
              val target = boxUi.box.target ?: return@sendBox
              val sent = boxUi.send(text, System.currentTimeMillis()) ?: return@sendBox
              sentUi = sentUi + SentUi(sent.key, sent.root, sent.item, sent.text, sent.at, rows.replies.of(sent.root, sent.item).size)
              pageText[com.chencohen.ptt.messaging.ReplyBox.wordsKey(sent.key)] = ""
              val reply = actions.sendReply
              if (reply != null) reply(text, target.id, target.item) else { actions.replyTo?.invoke(target.id, target.item); actions.send(text) }
              // The end is laid out at once: the main box at rest, answering nothing (not once the move is over: that was
              // a jump of its own at the end).
              actions.draft("", -1, -1)
              if (reply != null && boxUi.box.place == place && pageSheet == null && threadSheet == null) actions.replyTo?.invoke(null, "")
              if (draft.text.isEmpty()) draft.editing = false
          }
          SafeBackHandler(chatBox != null && boxUi.box.answers(chatBox.id, chatBox.item, place)) { boxUi.cancel() }
          LaunchedEffect(boxUi.box.phase, boxUi.box.key) {
              val ease = androidx.compose.animation.core.tween<Float>(com.chencohen.ptt.messaging.ReplyBoxMotion.MS, easing = androidx.compose.animation.core.FastOutSlowInEasing)
              suspend fun run(to: Float) = androidx.compose.animation.core.animate(boxUi.p, to, animationSpec = ease) { v, _ -> boxUi.p = v }
              suspend fun frames(most: Int, done: () -> Boolean) { var n = 0; while (!done() && n++ < most) androidx.compose.runtime.withFrameNanos { } }
              // The move is over: closed (or opening what was asked for meanwhile); the composer answers nothing again.
              fun closed(sent: Boolean) {
                  val was = boxUi.box
                  boxUi.settled()
                  actionsNow.value.draft("", -1, -1)
                  val a = actionsNow.value
                  if (was.place == place && !boxUi.box.isIn(place) && pageSheet == null && threadSheet == null && (!sent || a.sendReply != null)) a.replyTo?.invoke(null, "")
              }
              when (boxUi.box.phase) {
                  com.chencohen.ptt.messaging.ReplyBox.Phase.Closed -> Unit
                  // The keyboard first (2026-12-02, hen): once its slot is laid out the box, unseen in it, takes the focus
                  // (PageReplyBox's focusAgain) and the keyboard rises; as it does, the box travels into the slot while the slot
                  // (the tray's border) grows and the composer gives up its room, the list keeping the slot above the keyboard.
                  com.chencohen.ptt.messaging.ReplyBox.Phase.Opening -> {
                      val target = boxUi.box.target
                      // At the chat's end as it opens: going back returns there (hen, 18:33).
                      boxAtEnd = list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset <= 2
                      if (target != null && boxUi.box.place == place) actionsNow.value.replyTo?.invoke(target.id, target.item)
                      // A box whose row is out of view (a reply to a message up in the chat lands at the chat's end; a thread
                      // scrolled past) is never laid out by itself: the list goes to it first (2026-12-02, hen 20:07: "when
                      // I'm trying to comment on a message up in the feed it doesn't scroll to bottom and I can't see the
                      // textbox"; the list's own glide to the box had gone with the opening's one move, and the box, never
                      // laid out, was given up after 45 frames). Once its row is known (its rows are worked out in a frame or
                      // three), a row not on the screen is glided to; the opening takes over from wherever that glide is.
                      val held = com.chencohen.ptt.messaging.ReplyBoxMotion.opensHeld(boxUi.box.place) && boxUi.box.place == place
                      fun rowIndex(): Int? = chatBoxRowNow.value?.let { rowsNow.value.index[it] }
                      fun rowInfo() = rowIndex()?.let { i -> list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == i } }
                      if (boxUi.box.place == place) {
                          frames(45) { rowIndex() != null }
                          val to = rowIndex()
                          sendLog { "open row=$to visible=${rowInfo() != null} first=${list.firstVisibleItemIndex}" }
                      }
                      // (Up to two seconds: a glide from far up the chat takes its time. Laid out is not enough: the box, which
                      // has the focus, is laid out beyond the list's edge before its row is on the screen.)
                      // The glide is asked again whenever none is running: anyone else's scroll (an anchoring
                      // requestScrollToItem too) ends it for good, and the box, kept composed by its focus, would open with its
                      // row off the screen. A glide that never gets there is a jump, and a row still not on the screen after
                      // that gives the box up: it never opens unseen (2026-12-03, hen: "i still cant reply on old testbot
                      // message while he livetype or was live typing").
                      fun rowOut() = boxUi.box.place == place && rowInfo() == null
                      fun there() = boxUi.bubble?.isAttached == true && !rowOut()
                      var toRow: kotlinx.coroutines.Job? = null
                      var waited = 0
                      while (!there() && waited++ < 240) {
                          val i = rowIndex()
                          if (rowOut() && i != null && toRow?.isActive != true && !list.isScrollInProgress) {
                              sendLog { "open glide to row=$i frame=$waited first=${list.firstVisibleItemIndex}" }
                              toRow = launch { keepingOn { list.animateScrollToItem(i) } }
                          }
                          androidx.compose.runtime.withFrameNanos { }
                      }
                      val jump = rowIndex()
                      if (rowOut() && jump != null) {
                          sendLog { "open jump to row=$jump" }
                          toRow?.cancel()
                          keepingOn { list.scrollToItem(jump) }
                          frames(10) { there() }
                      }
                      if (!there()) { sendLog { "open given up row=${rowIndex()} attached=${boxUi.bubble?.isAttached}" }; boxUi.cancel(); return@LaunchedEffect }
                      // The chat's opening is ONE move, the keyboard's (2026-12-02, hen 18:33 "minimum movement"; the 19:05
                      // recording): nothing moves until the keyboard does (the travelling box stands on the main box, which is
                      // hidden under it), then the progress is how far the keyboard has come and every part reads it in the
                      // keyboard's own frames: the rows drawn going up (the start stays laid out, ReplyBoxUi.listShift), the
                      // seat and the tray's border growing, the faces' line folding, the + fading, the box travelling from the
                      // main box's place into its seat. In the frame it ends the end is laid out (the keyboard's room, no
                      // composer room, the button row folded) exactly where the rows were drawn.
                      // The list goes to the box in the same move: its row comes to stand on the chat's end by the progress, on
                      // a straight line from where it is as the progress starts (a glide to a row that was out of view may
                      // still be on its way: this takes it over from where it is). Each frame the list is scrolled by how far
                      // the row is from its place on that line as it was just laid out, so what the row gains meanwhile (its
                      // seat, a part growing at the chat's end under another row) is taken up too.
                      var glide: Float? = null
                      var glideAt = 0f
                      fun offsetNow(): Float? = if (held) rowInfo()?.offset?.toFloat() else null
                      suspend fun glideTo(p: Float) {
                          if (!held || p <= 0f) return
                          val now = offsetNow() ?: return
                          val first = glide == null
                          val all = glide ?: now.also { glide = it; glideAt = p; sendLog { "open glide=$it at p=$p" } }
                          val plan = if (p >= 1f || glideAt >= 1f) 0f else all * (1f - p) / (1f - glideAt)
                          // (The first one even with nothing to go: it takes the list from a glide still on its way.)
                          if (first || now != plan) keepingOn { list.scroll { scrollBy(now - plan) } }
                      }
                      boxUi.glideLeft = { offsetNow() ?: 0f }
                      val glider = if (held) launch { while (true) { androidx.compose.runtime.withFrameNanos { }; glideTo(boxUi.p) } } else null
                      // (A keyboard up already, for the main box, has no move to follow: the move eases on its own.)
                      val was = boxUi.keyboardFrom
                      val rose = split == null && kotlinx.coroutines.withTimeoutOrNull(OPEN_KEYBOARD_WAIT_MS) { androidx.compose.runtime.snapshotFlow { keyboardRoom.raw() > was }.first { it } } != null
                      val full = keyboardRoom.target()
                      // Where the move goes is settled as it starts (the keyboard's whole height is known by now, or it isn't coming).
                      boxUi.keepRise()
                      if (rose && full > was) {
                          boxUi.drive = { com.chencohen.ptt.messaging.ReplyBoxMotion.openProgress(keyboardRoom.raw(), was, full) }
                          try {
                              kotlinx.coroutines.withTimeoutOrNull(1_000) { androidx.compose.runtime.snapshotFlow { boxUi.p }.first { it >= 1f } }
                              boxUi.p = boxUi.p
                          } finally { boxUi.drive = null }
                      }
                      if (boxUi.p < 1f) run(1f)
                      glider?.cancel()
                      glideTo(1f)
                      sendLog { "open end edge=${boxUi.edges[place]} rise=${boxUi.openRise()} shift=${boxUi.chatShift()}" }
                      boxUi.arrived()
                  }
                  // The keyboard going down closes an empty box (as Back does), so the next ask opens it fresh.
                  // The keyboard starting to go down closes an empty box (as Back does): going back is then one move with it, not
                  // the chat following the keyboard down and then the composer's room pushing it up again (hen's recording of 18:27).
                  com.chencohen.ptt.messaging.ReplyBox.Phase.Open -> {
                      // As its move starts (its target nothing), not once it has gone some way (the chat slid 26 px first: 18:48).
                      // The end's layout settles in a frame or two, drawn in place meanwhile (ReplyBoxUi.arrived).
                      frames(12) { boxUi.openSettled() }
                      boxUi.openRelease()
                      var up = false
                      androidx.compose.runtime.snapshotFlow { keyboardRoom.target() }.collect { target ->
                          if (target > 0) up = true else if (up && boxWordsNow.value.isEmpty()) boxUi.cancel()
                      }
                  }
                  // The reverse: the keyboard drops and the box loses its focus where it stands, then it travels back while its slot
                  // shrinks and the composer takes its room again.
                  // Going back is one move (hen, 18:33): its end is laid out at once (no keyboard room, the composer's room
                  // whole, the faces' line back), the list drawn from where it was, and the progress follows the keyboard down:
                  // the box travels home as its seat shrinks. At the chat's end when it opened, the list goes back to its end
                  // in the same move.
                  com.chencohen.ptt.messaging.ReplyBox.Phase.Cancelling -> {
                      val from = if (split == null) keyboardRoom.raw() else 0
                      keyboard?.hide()
                      boxUi.flying = true
                      val p0 = boxUi.p.coerceAtLeast(0.001f)
                      val endFrom = if (boxAtEnd && list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset else 0
                      val toEnd: () -> Unit = { if (endFrom > 0) list.requestScrollToItem(0, (endFrom * (boxUi.p / p0)).toInt()) }
                      val moved = from > 0 && kotlinx.coroutines.withTimeoutOrNull(150) { androidx.compose.runtime.snapshotFlow { keyboardRoom.raw() }.first { it < from } } != null
                      if (moved) {
                          boxUi.drive = { p0 * (1f - com.chencohen.ptt.messaging.ReplyBoxMotion.sendProgress(1f, keyboardRoom.raw(), from)) }
                          kotlinx.coroutines.withTimeoutOrNull(1_000) {
                              androidx.compose.runtime.snapshotFlow { keyboardRoom.raw() }.first { raw -> toEnd(); raw <= from * com.chencohen.ptt.messaging.ReplyBoxMotion.LANDED }
                          }
                          boxUi.p = boxUi.p
                          boxUi.drive = null
                      }
                      if (boxUi.p > 0f) {
                          val ease = androidx.compose.animation.core.tween<Float>(com.chencohen.ptt.messaging.ReplyBoxMotion.MS, easing = androidx.compose.animation.core.FastOutSlowInEasing)
                          androidx.compose.animation.core.animate(boxUi.p, 0f, animationSpec = ease) { v, _ -> boxUi.p = v; toEnd() }
                      }
                      boxUi.p = 0f
                      toEnd()
                      keyboardRoom.settle()
                      closed(false)
                  }
                  // Send is ONE move (2026-12-02, hen 15:44: "one move between the state with the keyboard open and the final
                  // state"). Its end is laid out at once: the reply's chip in the thread (hidden while the box turns into it), no
                  // keyboard room, the main box at rest at its place under the keyboard. One progress takes the screen there: the
                  // keyboard drops, the list is drawn from where it was to where it ends (ReplyBoxUi.listShift), the box turns into
                  // the chip, and the keyboard uncovers the main box as it goes. The progress follows the keyboard's own (never
                  // ahead of it: the list would go under it) and never runs faster than the move's ease.
                  com.chencohen.ptt.messaging.ReplyBox.Phase.Sending -> {
                      val from = if (split == null) keyboardRoom.raw() else 0
                      focusManager.clearFocus()
                      keyboard?.hide()
                      // The box stands as it is until the keyboard starts to go (the system takes ~100 ms; at most 150 ms). From
                      // then the move IS the keyboard's own animation (2026-12-02, hen: "can you get the keyboard animation and
                      // adjust to it?"): the progress is how far the keyboard has gone, read where each part is laid out and
                      // drawn, so the chat, the box turning into its reply, the Send button and the time move in the keyboard's
                      // frames, with its length and its curve (on the S25: ~160 ms, a slow start, a fast middle, a soft landing).
                      val moved = from > 0 && kotlinx.coroutines.withTimeoutOrNull(150) { androidx.compose.runtime.snapshotFlow { keyboardRoom.raw() }.first { it < from } } != null
                      if (moved) {
                          boxUi.drive = { com.chencohen.ptt.messaging.ReplyBoxMotion.sendProgress(1f, keyboardRoom.raw(), from) }
                          // Over the frame the keyboard lands (its last few pixels count as landed): from then only the reply
                          // itself is drawn, never the travelling box over it.
                          kotlinx.coroutines.withTimeoutOrNull(1_000) { androidx.compose.runtime.snapshotFlow { keyboardRoom.raw() }.first { it <= from * com.chencohen.ptt.messaging.ReplyBoxMotion.LANDED } }
                          // Landed: the progress is 1 exactly (sendProgress), drawn so for a frame before only the reply is drawn.
                          boxUi.p = boxUi.p
                          boxUi.drive = null
                          if (boxUi.p >= 1f) androidx.compose.runtime.withFrameNanos { }
                      }
                      // No keyboard to follow (it was down already, another window's, or one that doesn't animate): the
                      // move's own ease, from where it is.
                      val ease = androidx.compose.animation.core.FastOutSlowInEasing
                      val start = androidx.compose.runtime.withFrameNanos { it }
                      // From where it is (a keyboard that stopped short), not from nothing: no slow creep at the end.
                      val p0 = boxUi.p
                      while (boxUi.p < 1f) {
                          val now = androidx.compose.runtime.withFrameNanos { it }
                          val ms = (now - start) / 1_000_000f
                          val t = ease.transform((ms / com.chencohen.ptt.messaging.ReplyBoxMotion.MS).coerceIn(0f, 1f))
                          val next = com.chencohen.ptt.messaging.ReplyBoxMotion.sendProgress(t, if (split == null) keyboardRoom.raw() else 0, from)
                          boxUi.p = maxOf(boxUi.p, p0 + (1f - p0) * next)
                          // A keyboard that never says it went (another window's) is not waited on past two seconds.
                          if (boxUi.p >= 1f || ms > 2_000f) break
                      }
                      boxUi.p = 1f
                      sendLog { "end flight=${boxUi.lastFlight} chip=${boxUi.chipRect()} raw=${keyboardRoom.raw()} from=$from" }
                      keyboardRoom.settle()
                      closed(true)
                  }
              }
          }
          LaunchedEffect(chatBox != null && rows.boxPlace(chatBox.id, chatBox.item) == null) { if (chatBox != null && rows.boxPlace(chatBox.id, chatBox.item) == null) boxUi.cancel() }
          // A reply that landed has its chip (the sent one's key) already: the sent words are let go of. One that never lands
          // (it failed) is let go of after 8 s, its words back in the box when it is empty.
          LaunchedEffect(rows, sentUi) {
              val done = sentUi.filter { rows.boxLanded(it.key) }
              if (done.isNotEmpty()) sentUi = sentUi - done.toSet()
          }
          LaunchedEffect(sentUi.size) {
              if (sentUi.isEmpty()) return@LaunchedEffect
              delay(8_000)
              val now = System.currentTimeMillis()
              val stale = sentUi.filter { now - it.at >= 8_000 && !rows.boxLanded(it.key) }
              if (stale.isNotEmpty()) {
                  stale.forEach { s -> val k = com.chencohen.ptt.messaging.ReplyBox.wordsKey(s.key); if (pageText[k].isNullOrEmpty()) pageText[k] = s.text }
                  sentUi = sentUi - stale.toSet()
              }
          }
          // The writing box is a chip of its own in its thread's tray (ChatRow.LiveDraft.box): drawn here, in its seat.
          boxUi.content = { key ->
              val b = boxUi.box
              val target = b.target
              if (b.place == place && key == b.key && target != null) {
                  val words = com.chencohen.ptt.messaging.ReplyBox.wordsKey(key)
                  PageReplyBox(
                      target.item, pageText[words].orEmpty(),
                      change = { pageText[words] = it; actionsNow.value.draft(it, it.length, it.length) },
                      send = { text -> sendBox(text) },
                      scope = "chat", inTray = true,
                      focusAgain = if (b.phase == com.chencohen.ptt.messaging.ReplyBox.Phase.Open || b.phase == com.chencohen.ptt.messaging.ReplyBox.Phase.Opening) b.asks else -1,
                      leaving = b.phase == com.chencohen.ptt.messaging.ReplyBox.Phase.Cancelling,
                      seated = { boxUi.seated() },
                      onBubble = { boxUi.bubble = it },
                  )
              }
          }
          // The list's room under its rows, as it last measured it (what Send's one move reads where the rows stand).
          // A box is out, or closed less than half a second ago: the rows don't glide to their places (the list's `morphing`).
          val boxOut = boxUi.box.phase != com.chencohen.ptt.messaging.ReplyBox.Phase.Closed
          var boxSettling by remember { mutableStateOf(false) }
          LaunchedEffect(boxOut) { if (boxOut) boxSettling = true else { delay(500); boxSettling = false } }
          val chatRoom = remember(density, split) {
              LiveRoom(side = 12.dp, top = 8.dp - ROW_SPACE, topMore = { if (split == null && stage == null && !embedded) com.chencohen.ptt.ui.live.CallTopRoom.room.dp else 0.dp }) { 11.dp + with(density) { floatingPx().toDp() } }
          }
          val chatRoomPx: () -> Float = { with(density) { chatRoom.last.toPx() } }
          androidx.compose.runtime.CompositionLocalProvider(LocalVideoAutoplay provides autoplay, LocalReplyBox provides boxUi) {
            // The Talk tab: its stage where the messages are, clear of the strip.
            // Live video there fills the stage, and the pills and video are drawn in it, not over the top.
            if (stage != null) Box(Modifier.fillMaxSize().roomBelow(floatingPx)) { stage(videoPanel || myPanel) { liveOverlay() } } else
            LazyColumn(
                Modifier.fillMaxSize()
                    // Send's one move: laid out where it ends, drawn from where it was (boxShift), clipped to its place. Its rows
                    // stand on its bottom less the room it just measured under them.
                    .clipToBounds()
                    .boxShift(boxUi, com.chencohen.ptt.messaging.ReplyBox.Place.Chat) { top, height -> top + height - chatRoomPx() }
                    .graphicsLayer { if (talkMove != null && pageMove != null) translationY = 40.dp.toPx() * (1f - pageMove.shown) }
                    .pointerInput(Unit) {
                    // A tap on the chat puts the keyboard away (the draft stays).
                    detectTapGestures(onTap = {
                        focusManager.clearFocus()
                        keyboard?.hide()
                        if (chatBox != null) boxUi.cancel()
                        if (draft.text.isEmpty()) draft.editing = false
                        // A tap outside the edit cancels it (it turns back unchanged).
                        edits.abort()
                        selected.clear()
                    })
                }
                    // A touch on the chat closes +'s tray (on the + beside my draft, its own tap does).
                    .pointerInput(draft) {
                        awaitPointerEventScope {
                            while (true) {
                                val e = awaitPointerEvent()
                                if (e.changes.any { it.pressed && !it.previousPressed }) {
                                    if (!draft.trayTouch) draft.trayOpen = false
                                    draft.trayTouch = false
                                }
                            }
                        }
                    },
                state = list,
                reverseLayout = true,
                // The room between two rows is each row's own, over it (rowSpace): the rows of one message have none
                // between them. The first row's is part of the 8 dp over the chat.
                contentPadding = chatRoom,
            ) {
                // Every change eases in and out (2026-11-23, hen: "everything with a transition, no sharp changes").
                val ease = androidx.compose.animation.core.tween<Float>(200, easing = androidx.compose.animation.core.FastOutSlowInEasing)
                // While a bubble changes its size in place (an edit, Send's flight, a live draft growing), the others follow
                // it in the same frame: no placement animation of their own trailing it (2026-11-24, hen: "don't make
                // the surrounding objects move with delay"). Otherwise (one added or gone) they glide.
                // (Send's flight is not one: its slot is kept unseen, so the others make room for it in one glide.)
                // A reply's writing box is one too, from the tap until a little after it has closed (its seat grows and shrinks
                // every frame of its move, its row comes and goes, the reply lands in its seat): every row moves with the
                // thread in the very frame, none gliding after it (2026-12-02, hen 19:23: "make sure all feed move together,
                // without gaps and lag behind movements of the upper items"; in the 19:05 recording the tray above the
                // picture crept 14 px for 150 ms after going back).
                val morphing = foldAnchor != null || editing != null || edits.closing.isNotEmpty() || shownDrafts.isNotEmpty() || rows.threadDrafts.isNotEmpty() || liveEdits.isNotEmpty() || gapsChanged || gapsMoving || boxOut || boxSettling || sentUi.isNotEmpty() || draft.sending != null || landedHold
                val move = if (morphing) null else androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(220, easing = androidx.compose.animation.core.FastOutSlowInEasing)
                // The chat's rows as ChatRows worked them out, newest first: each row only draws what it is given.
                val shown = rows.rows
                val rowBody: @Composable androidx.compose.foundation.lazy.LazyItemScope.(Int) -> Unit = { at ->
                    val row = shown[at]
                    when {
                        // Both kept pushing at once: a video call may suit them (2026-11-23, hen).
                        row is ChatRow.SuggestCall -> Isolated {
                            Box(Modifier.animateItem(ease, move, ease).rowSpace(row).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text(
                                    stringResource(R.string.chat_suggest_call),
                                    color = LibraryColors.OnBackground, style = LibraryType.Small,
                                    modifier = Modifier.background(LibraryColors.Raised, androidx.compose.foundation.shape.CircleShape)
                                        .clickable(role = Role.Button) { actions.call(true) }
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                )
                            }
                        }
                        // (What this phone sends with its camera shows in the panel above the buttons now.)
                        // Their draft and the message it became: one row, so the draft fills into the message in place.
                        (row is ChatRow.LiveDraft && !row.own) || row is ChatRow.Landed -> Isolated {
                            val line = when (row) {
                                is ChatRow.LiveDraft -> LiveLine.Draft(row.who, row.text, row.caret, row.time, row.voiceMs)
                                is ChatRow.Landed -> LiveLine.Message(row.message, row.who, row.lastDraft, row.time)
                            }
                            // A draft that comes grows in from nothing as it fades in, so the messages above slide up by its height
                            // in the same 200 ms (2026-11-26, hen: "calm, one move"); the list stays pinned to its end.
                            // (Only a draft grows in: the message it became, scrolled away and back, comes whole.)
                            val who = (line as? LiveLine.Draft)?.who ?: (line as? LiveLine.Message)?.who
                            // The message it became has its gap of faces as any other (2026-12-06, hen's S25: a group message
                            // written with Live typing showed no faces while the chat stayed open, and the faces that
                            // belonged under it waited in the gap above, which looked as if nobody had it).
                            val landed = (row as? ChatRow.Landed)?.message?.takeIf { gapUnder(it) }
                            // The message it became answers as any other message does (2026-12-14, hen: "when someone live typing i
                            // still can't response on the previous message"): a swipe replies, a double tap opens the reply box, a
                            // long press selects it (the bar's Reply). It stays this row for as long as the chat is open, so it had
                            // none of them until the chat was left and opened again. The swipe is there for the draft too, only
                            // never started on it: a SwipeToReply turned on or off draws its content anew, which would cut the
                            // draft's fill into the message.
                            val sent = (row as? ChatRow.Landed)?.message
                            val answers = sent?.takeIf { canReply(it) }
                            val answersNow = androidx.compose.runtime.rememberUpdatedState(answers)
                            val sentNow = androidx.compose.runtime.rememberUpdatedState(sent)
                            val selectingNow = androidx.compose.runtime.rememberUpdatedState(selected.isNotEmpty())
                            Column(Modifier.animateItem(ease, move, ease).zIndex(if (landed != null && marks[landed.id].orEmpty().isNotEmpty()) 1f else 0f).rowSpace(row)) {
                                SwipeToReply(true, { answersNow.value?.let { actions.replyTo?.invoke(it.id, "") } }, startsAt = { answersNow.value != null }) {
                                Box(
                                    Modifier.growIn(line is LiveLine.Draft).seeThrough(seeThrough)
                                        .background(if (sent != null && sent.id in selected) LibraryColors.Accent.copy(alpha = 0.16f) else Color.Transparent, RoundedCornerShape(10.dp))
                                        .pointerInput(sent?.id) {
                                            val id = sent?.id ?: return@pointerInput
                                            fun toggle() { if (id in selected) selected.remove(id) else selected.add(id) }
                                            detectTapGestures(
                                                onTap = { if (selectingNow.value) toggle() },
                                                onDoubleTap = { if (!selectingNow.value) answersNow.value?.let { openReplyBox(it.id, "") } },
                                                onLongPress = { if (sentNow.value?.deleted == false) toggle() },
                                            )
                                        },
                                ) {
                                    // On its writer's run as any message (ChatRuns; 2026-12-19, hen): the face beside the
                                    // run's first, no name, the corners joined.
                                    val face = (row as? ChatRow.LiveDraft)?.face ?: (row as ChatRow.Landed).face
                                    val joinsAbove = (row as? ChatRow.LiveDraft)?.joinsAbove ?: (row as ChatRow.Landed).joinsAbove
                                    val joinsBelow = (row as? ChatRow.LiveDraft)?.joinsBelow ?: (row as ChatRow.Landed).joinsBelow
                                    androidx.compose.runtime.CompositionLocalProvider(LocalVoicePlay provides voicePlay) {
                                        MemberHue(who) { WriterColumn(if (group != null) who else null, face) { LiveBubble(line, group != null, named = false, joinsAbove = joinsAbove, joinsBelow = joinsBelow) } }
                                    }
                                }
                                }
                                if (landed != null) MarkGap(landed.id, marks[landed.id].orEmpty(), homes, marksAcross, nameOfMark, keep = landed.id == lastMine, shownBy = facesLine, box = boxUi, tell = tellChip.takeIf { landed.id == chipHost }, tellShown = tellShown && landed.id == chipHost)
                            }
                        }
                        // Over the first of a run that was unread as the chat opened (2026-12-07, hen), until the chat is left.
                        row is ChatRow.UnreadLine -> Isolated {
                            UnreadLineRow(row, Modifier.animateItem(ease, move, ease).rowSpace(row).testTag("unread-line"))
                        }
                        // Over the oldest message a later message's writer hadn't seen as they wrote it (2026-12-07, hen; WroteFrom).
                        row is ChatRow.WroteFrom -> Isolated {
                            WroteFromRow(row, nameOfMark, Modifier.animateItem(ease, move, ease).rowSpace(row).testTag("wrote-from"))
                        }
                        // A quiet divider where the day changes (2026-11-24, hen), above each day's first message.
                        row is ChatRow.Day -> Isolated {
                            Box(Modifier.animateItem(ease, move, ease).rowSpace(row).fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                                Text(dayLabel(row.day), color = LibraryColors.Muted, style = LibraryType.Tiny)
                            }
                        }
                        // Replies that came after other messages, where they came: a slim head names what they answer
                        // (a tap goes up to it), then the tray; under it the faces of my last reply here.
                        // A part that shows its picture across the screen and a slim one are two kinds of row: each is
                        // handed only to its like (2026-11-29, hen: "it's happening when revealing threads").
                        row is ChatRow.Piece -> Isolated {
                            val root = row.root
                            val faces = row.foot?.let { marks[it] }.orEmpty()
                            // A later part the writing box starts at the chat's end rises with the box, one move (no fade of its own), and goes with it.
                            val boxPart = boxUi.boxOfPart(row.key)
                            Column(Modifier.animateItem(if (boxPart != null) null else ease, move, ease).zIndex(if (faces.isEmpty()) 0f else 1f).then(if (boxPart != null) Modifier.boxGrow(boxUi, boxPart, fromBottom = true) else Modifier).rowSpace(row)) {
                              BoxHeld(boxPart != null) {
                                // A reply to the whole of a picture message whose message is folded above: it is whole here, over its replies.
                                if (row.showMessage) MemberHue(if (root.outgoing) null else root.author) {
                                    androidx.compose.runtime.CompositionLocalProvider(com.chencohen.ptt.ui.media.LocalTransfers provides actions.transfers, com.chencohen.ptt.ui.media.LocalClips provides actions.mediaClip, com.chencohen.ptt.ui.media.LocalEncoding provides actions.encoding) {
                                        com.chencohen.ptt.ui.media.MediaMessage(root, actions.mediaPreview, actions.openMedia, actions.retry, reach = if (root.outgoing) ReadMarks.Reach.RECEIVED else null, author = if (group != null && !root.outgoing) root.author?.let { memberName(it) } else null, modifier = Modifier.padding(bottom = 6.dp).testTag("piece-message-${root.id}"))
                                    }
                                }
                                MemberHue(if (root.outgoing) null else root.author) {
                                    ThreadPiece(
                                        root, row.item, row.replies, latest = row.latest, more = row.more,
                                        before = row.before,
                                        after = row.after, nextAt = row.nextAt,
                                        preview = actions.mediaPreview,
                                        // A tap on the head goes to what it answers, its head on screen (hen, 17:44: "when tapping on replied message header it should scroll to that header").
                                        up = { jumpHead(row.up, root, row.item) },
                                        earlier = { jump(row.earlier, false) },
                                        later = { row.later?.let { jump(it, true) } },
                                        glow = { if (litKey == row.group) glow.value else 0f },
                                        open = { openThread(root.id, row.item) },
                                        replyHere = { openReplyBox(root.id, row.item) },
                                        look = { item -> actions.openMedia(root.id, item) },
                                        live = row.live,
                                        dividers = row.dividers,
                                        chipKey = chipKey,
                                        looksUnread = looksUnread,
                                        reach = reachOf,
                                        fullText = row.fullText,
                                        big = row.wide,
                                        faces = pieceFaces,
                                    )
                                }
                                row.foot?.let { MarkGap(it, faces, homes, marksAcross, nameOfMark, keep = lastMine != null && row.replies.any { r -> r.id == lastMine }, shownBy = facesLine, box = boxUi) }
                              }
                            }
                        }
                        // More of a long part's replies: rows of its own, going on from its first.
                        row is ChatRow.PieceTray -> Isolated {
                            val root = row.root
                            val faces = row.foot?.let { marks[it] }.orEmpty()
                            Column(Modifier.animateItem(ease, move, ease).zIndex(if (faces.isEmpty()) 0f else 1f).rowSpace(row)) {
                                MemberHue(if (root.outgoing) null else root.author) {
                                    ThreadPieceMore(
                                        root, row.wide, row.replies, closes = row.closes, after = row.after, nextAt = row.nextAt,
                                        later = { row.later?.let { jump(it, true) } },
                                        open = { openThread(root.id, row.item) },
                                        replyHere = { openReplyBox(root.id, row.item) },
                                        glow = { if (litKey == row.group) glow.value else 0f },
                                        live = row.live,
                                        dividers = row.dividers,
                                        chipKey = chipKey,
                                        looksUnread = looksUnread,
                                        reach = reachOf,
                                        faces = pieceFaces,
                                    )
                                }
                                row.foot?.let { MarkGap(it, faces, homes, marksAcross, nameOfMark, keep = lastMine != null && row.replies.any { r -> r.id == lastMine }, shownBy = facesLine, box = boxUi) }
                            }
                        }
                        // A picture message, a row for each part of it (2026-11-29, hen: "I think it's architecture"; one
                        // of many pictures with their replies was a single row many screens tall): its top half bubble,
                        // each picture, the replies under a picture six to a row, its bottom half bubble. They go on from
                        // one another with no room between, and what is the whole message's is each row's: a swipe to
                        // reply pulls them all, it is selected as one, Send's slot is all of them.
                        row is ChatRow.MediaPart -> Isolated {
                            val message = row.bubble.message
                            val media = message.media
                            val slot = message.id == sentMorph
                            val grows = remember(slot) { slot && shownDrafts.isNotEmpty() }
                            val bottom = row as? ChatRow.MediaBottom
                            val faces = if (bottom != null && gapUnder(message)) marks[message.id].orEmpty() else emptyList()
                            val fresh = remember { message.outgoing && !slot && System.currentTimeMillis() - message.at < 2_000 }
                            val isSelected = message.id in selected
                            val select: () -> Unit = { pressedItem = null; if (message.id in selected) selected.remove(message.id) else selected.add(message.id) }
                            val replyItem: ((String) -> Unit)? = if (canReply(message) && !slot) ({ item -> actions.replyTo?.invoke(message.id, item) }) else null
                            Column(Modifier.animateItem(if (message.outgoing) null else ease, move, ease).zIndex(if (faces.isEmpty()) 0f else 1f).rowSpace(row)) {
                                Box((if (grows) Modifier.growIn(true, FLIGHT_MS) else Modifier).then(if (fresh) Modifier.fadeIn() else Modifier)) {
                                    MemberHue(if (message.outgoing) null else message.author) {
                                        Box(
                                            Modifier.fillMaxWidth().bleed(12.dp)
                                                // Send's slot: kept unseen while the picture of the writing box flies into it; all its rows together.
                                                .then(
                                                    if (slot) Modifier.onGloballyPositioned { flight.part(row.key, androidx.compose.ui.geometry.Rect(it.positionInWindow(), androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat()))) }.graphicsLayer { alpha = 0f }
                                                    else Modifier.seeThrough(seeThrough),
                                                )
                                                .background(if (isSelected) LibraryColors.Accent.copy(alpha = 0.16f) else Color.Transparent),
                                        ) {
                                            androidx.compose.runtime.CompositionLocalProvider(com.chencohen.ptt.ui.media.LocalTransfers provides actions.transfers, com.chencohen.ptt.ui.media.LocalClips provides actions.mediaClip, com.chencohen.ptt.ui.media.LocalEncoding provides actions.encoding) {
                                                val look = com.chencohen.ptt.ui.media.mediaLook(
                                                    message,
                                                    reach = if (message.outgoing) (if (slot) ReadMarks.Reach.SENDING else row.bubble.reach ?: ReadMarks.Reach.RECEIVED) else null,
                                                    progress = uploadOf(actions.uploads, message.id),
                                                )
                                                val pictureRow = row as? ChatRow.MediaItem
                                                val several = (media?.items?.size ?: 0) > 1
                                                // The message's picture [id], as its row shows it now: whose shadow falls on this row.
                                                val pictureOf = { id: String? -> id?.let { rows.row(ChatRow.itemKey(message.id, it)) } as? ChatRow.MediaItem }
                                                // Where the row and the picture in it lie: a swipe that starts on the picture answers that picture.
                                                val places = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(2) }
                                                val onPicture = { at: androidx.compose.ui.geometry.Offset ->
                                                    val whole = places[0]
                                                    val picture = places[1]
                                                    if (pictureRow == null || whole == null || picture == null || !whole.isAttached || !picture.isAttached) false
                                                    else {
                                                        val top = whole.localPositionOf(picture, androidx.compose.ui.geometry.Offset.Zero).y
                                                        at.y >= top && at.y < top + picture.size.height
                                                    }
                                                }
                                                // A swipe on any row moves the whole message (2026-11-29, hen: "when swiping only half of bubble
                                                // moves") and answers it; with several pictures, one on a picture moves that picture alone and
                                                // answers it (hen: "when sliding on an image with message with many images, only the image should
                                                // slide"). One picture: the whole message, which answers that picture when the swipe started on it.
                                                SwipeToReply(
                                                    replyItem != null && selected.isEmpty(), { replyItem?.invoke("") }, Modifier.fillMaxWidth(),
                                                    onReplyAt = if (pictureRow != null) ({ at -> replyItem?.invoke(if (onPicture(at)) pictureRow.item.id else "") }) else null,
                                                    startsAt = if (pictureRow != null && several) ({ at -> !onPicture(at) }) else null,
                                                    shared = swipes.of(message.id), part = row.key,
                                                ) {
                                                    // A picture that can collapse changes its height in one ease move (clipped, so it is revealed) under its line, which
                                                    // stays where it is (toggleFold).
                                                    // (A picture's own fold is its card, which moves by itself: FoldCard.)
                                                    // (A picture of several folded into their card at the message's end eases in and out with that card's move.)
                                                    val foldKey = (row as? ChatRow.MediaItem)?.let { r -> if (r.eases) "${message.id}/*" else r.takeIf { it.card == null }?.fold?.let { com.chencohen.ptt.messaging.ReplyFold.Fold.key(it.root, it.item) } }
                                                    Column(
                                                        Modifier.fillMaxWidth().onGloballyPositioned { places[0] = it }
                                                            .then(if (foldKey != null) Modifier.animateContentSize(androidx.compose.animation.core.tween(300, easing = androidx.compose.animation.core.FastOutSlowInEasing)).clipToBounds() else Modifier),
                                                        horizontalAlignment = look.side,
                                                    ) {
                                                        when (row) {
                                                            is ChatRow.MediaTop -> MediaTopPart(message, look, author = if (row.bubble.showAuthor && !message.outgoing) message.author?.let { memberName(it) } else null, over = pictureOf(media?.items?.firstOrNull()?.id)?.pictureAtTop == true)
                                                            is ChatRow.MediaItem -> {
                                                                // The replies under the picture before it reach this one, unless they are in their page now.
                                                                val before = media?.items?.getOrNull(row.at - 1)?.id
                                                                // A picture of a collapsed whole message shows nothing (its row stays, so opening is one eased move).
                                                                if (!row.hidden) MediaItemPart(
                                                                    message, row.at, look, actions.mediaPreview, actions.openMedia, actions.retry, { select(); if (message.id in selected) pressedItem = message.id to row.item.id }, selected.isNotEmpty(),
                                                                    texting = isSelected && message.outgoing,
                                                                    setText = { itemId, text -> actions.mediaText(message.id, itemId, text) },
                                                                    removeItem = { itemId -> bubbleCalls.removeItem(message.id, itemId) },
                                                                    trayBefore = row.trayBefore && !(threadSheet?.id == message.id && threadSheet?.item == before),
                                                                    under = !row.trayBefore && pictureOf(before)?.pictureAtEnd == true,
                                                                    // Folded: the slim line in the picture's place; opened: the same line, the picture under it.
                                                                    // A picture's own fold is its card (G), the picture and its whole thread in it either way.
                                                                    foldOpen = row.card == null && row.fold?.open == true,
                                                                    card = row.card != null,
                                                                    fold = if (row.card != null && row.fold != null) ({
                                                                        val f = row.fold!!
                                                                        val card = row.card!!
                                                                        val itemId = row.item.id
                                                                        val mediaNow = media
                                                                        val end = message.outgoing && mediaNow?.quiet == true && mediaNow.items.lastOrNull()?.id == itemId
                                                                        val single = (mediaNow?.items?.size ?: 0) == 1
                                                                        val title = row.item.text.trim().ifEmpty { if (single) mediaNow?.caption.orEmpty().trim() else "" }
                                                                            .ifEmpty { if (single) stringResource(if (message.outgoing) R.string.fold_single_mine else R.string.fold_single_theirs) else stringResource(R.string.fold_picture_n, row.at + 1) }
                                                                        val dayWord = dayLabel(dayOf(message.at))
                                                                        val time = remember(message.at, dayWord) { dayWord + " " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(message.at)) }
                                                                        val tag = "fold-${f.root}-${f.item}"
                                                                        MediaTrayPart(look, end, under = false, light = null) {
                                                                            FoldCard(
                                                                                com.chencohen.ptt.messaging.ReplyFold.Fold.key(f.root, f.item), tag, f.open,
                                                                                toggle = { open -> toggleCard(f, row.key, open) },
                                                                                mine = message.outgoing,
                                                                                picture = { m -> com.chencohen.ptt.ui.media.FoldPicture(message, itemId, actions.mediaPreview, open = { actions.openMedia(message.id, itemId) }, modifier = m) },
                                                                                title = title, time = time,
                                                                                first = if (card.first.isNotEmpty()) ({ cardTray(message, itemId, card.first, emptyList(), true) }) else null,
                                                                                rest = if (card.rest.isNotEmpty()) ({ cardTray(message, itemId, card.rest, card.parts, card.first.isEmpty()) }) else null,
                                                                                more = card.later?.takeIf { card.after > 0 }?.let { later -> { FoldMore(laterLabel(card.after, card.nextAt), { jump(later, true) }, "$tag-more") } },
                                                                                longPress = { select() },
                                                                                ratio = com.chencohen.ptt.ui.media.pictureRatio(message, itemId),
                                                                                light = com.chencohen.ptt.ui.media.pictureLight(message, itemId),
                                                                                // Right under another picture's card or tray: one line between them.
                                                                                topLine = row.trayBefore,
                                                                            )
                                                                        }
                                                                    }) else row.fold?.let { f ->
                                                                        {
                                                                            Box(Modifier.align(look.side).padding(horizontal = 12.dp).width(bubbleMaxWidth())) {
                                                                                CollapsedPicture(f, message, actions.mediaPreview, toggle = { toggleFold(f, row.key) }, animate = foldAnchor == com.chencohen.ptt.messaging.ReplyFold.Fold.key(f.root, f.item), open = f.open)
                                                                            }
                                                                        }
                                                                    },
                                                                ) { picture ->
                                                                    SwipeToReply(several && replyItem != null && selected.isEmpty(), { replyItem?.invoke(row.item.id) }, Modifier.onGloballyPositioned { places[1] = it }) {
                                                                        // Opened in place: ⌃ in its corner collapses it again.
                                                                        picture()
                                                                    }
                                                                }
                                                            }
                                                            is ChatRow.MediaFolded -> {
                                                                // The message's pictures collapsed to one slim line (ReplyFold); its words and tray stay.
                                                                Box(Modifier.align(look.side).padding(horizontal = 12.dp).width(bubbleMaxWidth())) {
                                                                    CollapsedPicture(row.fold, message, actions.mediaPreview, toggle = { toggleFold(row.fold, row.key) }, open = row.fold.open)
                                                                }
                                                            }
                                                            is ChatRow.MediaTray -> {
                                                                // The bubble's end only where nothing of it follows: under my last picture while its caption is still written.
                                                                val end = row.closes && message.outgoing && media?.quiet == true && media.items.lastOrNull()?.id == row.item
                                                                MediaTrayPart(look, end, under = row.opens && pictureOf(row.item)?.pictureAtEnd == true, light = com.chencohen.ptt.ui.media.pictureLight(message, row.item)) { trayRow(row, end) }
                                                            }
                                                            is ChatRow.MediaBottom -> {
                                                                val edit = edits.of(message.id)
                                                                val wholeCard = row.card
                                                                val wholeFold = row.fold
                                                                // Right under the last picture, no replies of its own between them.
                                                                val under = media?.items?.lastOrNull()?.id.let { last -> last != null && pictureOf(last)?.pictureAtEnd == true && rows.row(ChatRow.trayKey(message.id, last, 0)) == null }
                                                                if (wholeCard != null && wholeFold != null && edit == null && !(message.outgoing && media?.quiet == true)) {
                                                                    // Several pictures whose reply to the whole message goes on below (G for many pictures): the
                                                                    // card in the bottom half's place, square where it joins what is above it, the bubble's end
                                                                    // under it; its first picture hints at the others, which show above it once it is opened.
                                                                    val tag = "fold-${wholeFold.root}-"
                                                                    val firstId = media?.items?.firstOrNull()?.id
                                                                    val lastId = media?.items?.lastOrNull()?.id
                                                                    val title = androidx.compose.ui.res.pluralStringResource(R.plurals.fold_whole, wholeFold.pictures, wholeFold.caption.ifEmpty { stringResource(R.string.chat_reply_picture) }, wholeFold.pictures)
                                                                    val dayWord = dayLabel(dayOf(message.at))
                                                                    val time = remember(message.at, dayWord) { dayWord + " " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(message.at)) }
                                                                    // Under the last picture's own tray or card: one line between them.
                                                                    val afterTray = lastId != null && (rows.row(ChatRow.trayKey(message.id, lastId, 0)) != null || (rows.row(ChatRow.itemKey(message.id, lastId)) as? ChatRow.MediaItem)?.card != null)
                                                                    MediaTrayPart(look, end = true, under = under, light = com.chencohen.ptt.ui.media.pictureLight(message, lastId)) {
                                                                        FoldCard(
                                                                            com.chencohen.ptt.messaging.ReplyFold.Fold.key(wholeFold.root, wholeFold.item), tag, wholeFold.open,
                                                                            // The row above the message's top half holds: its pictures open above the card.
                                                                            toggle = { open -> toggleCard(wholeFold, ChatRow.topKey(message.id), open) },
                                                                            mine = message.outgoing,
                                                                            picture = firstId?.let { id -> { m -> com.chencohen.ptt.ui.media.FoldPicture(message, id, actions.mediaPreview, open = { actions.openMedia(message.id, id) }, modifier = m) } },
                                                                            title = title, time = time,
                                                                            first = if (wholeCard.first.isNotEmpty()) ({ cardTray(message, "", wholeCard.first, emptyList(), true) }) else null,
                                                                            rest = if (wholeCard.rest.isNotEmpty()) ({ cardTray(message, "", wholeCard.rest, wholeCard.parts, wholeCard.first.isEmpty()) }) else null,
                                                                            more = wholeCard.later?.takeIf { wholeCard.after > 0 }?.let { later -> { FoldMore(laterLabel(wholeCard.after, wholeCard.nextAt), { jump(later, true) }, "$tag-more") } },
                                                                            longPress = { select() },
                                                                            full = false,
                                                                            topLine = afterTray,
                                                                            bottomLine = true,
                                                                        )
                                                                    }
                                                                } else MediaBottomPart(
                                                                    message, look, actions.retry, under, select, selected.isNotEmpty(),
                                                                    liveEdit = liveEdits[message.id]?.takeIf { System.currentTimeMillis() - it.at < com.chencohen.ptt.messaging.Draft.FRESH_MS },
                                                                    caption = row.caption,
                                                                    startEdit = if (!slot && message.outgoing && media?.quiet != true && canWrite && selected.isEmpty()) { caret -> edits.start(Editing(message.id, media?.caption ?: message.body, caret, 0)) } else null,
                                                                    edit = edit,
                                                                    editChange = { v -> edit?.let { e -> e.value = v; actions.editLive(message.id, v.text, v.selection.start, v.selection.end) } },
                                                                    editDone = { save -> if (save && edit != null) actions.edit(message.id, edit.value.text) else actions.editLive(message.id, null, -1, -1) },
                                                                    editGone = { edit?.let { edits.gone(it) } },
                                                                    foot = if (row.thread != null || row.live.isNotEmpty()) ({ ink -> threadLine(message, ink, row.live) }) else null,
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        // (Over the message's top corner, where they were when it was one row.)
                                        if (row is ChatRow.MediaTop && message.reactions.isNotEmpty()) com.chencohen.ptt.ui.face.Reactions(message.reactions, Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                                    }
                                }
                                if (bottom != null) {
                                    if (gapUnder(message)) MarkGap(message.id, faces, homes, marksAcross, nameOfMark, keep = message.id == lastMine, shownBy = facesLine, box = boxUi, tell = tellChip.takeIf { message.id == chipHost }, tellShown = tellShown && message.id == chipHost)
                                    // After the replies kept under it: who has, or read, all of them (ReadMarks.foot).
                                    if (threading.threads.containsKey(message.id)) ReadMarks.foot(message.id).let { f -> MarkGap(f, marks[f].orEmpty(), homes, marksAcross, nameOfMark, keep = lastKeptUnder == message.id, shownBy = facesLine, box = boxUi) }
                                }
                            }
                        }
                        // Two videos at once, one each side: side by side, the later one lower by when it started.
                        row is ChatRow.Paired -> Isolated {
                            val faces = row.mine?.let { marks[it] }.orEmpty()
                            Column(Modifier.animateItem(ease, move, ease).zIndex(if (faces.isEmpty()) 0f else 1f).rowSpace(row)) {
                                Box(Modifier.seeThrough(seeThrough)) {
                                    VideoPair(row.earlier.message, row.later.message) { m ->
                                        val b = if (m.id == row.earlier.message.id) row.earlier else row.later
                                        MemberHue(if (m.outgoing) null else m.author) { Bubble(m, actions, bubbleCalls, live = b.live, showAuthor = b.showAuthor, group = group != null, reach = b.reach, compact = true) }
                                    }
                                }
                                row.mine?.let { mine -> MarkGap(mine, faces, homes, marksAcross, nameOfMark, keep = mine == lastMine, shownBy = facesLine, box = boxUi, tell = tellChip.takeIf { mine == chipHost }, tellShown = tellShown && mine == chipHost) }
                            }
                        }
                        // A burst the chat doesn't keep: nothing while it is live (the panels show it), then a muted
                        // line; a run of them is one line.
                        row is ChatRow.Trace -> Isolated {
                            val names = LocalMemberNames.current
                            val nameOf = { m: TextMessage -> if (group != null) (m.author ?: m.user).let { names[it] ?: it } else contact?.name ?: user }
                            Box(Modifier.animateItem(ease, move, ease).rowSpace(row).seeThrough(seeThrough)) {
                                if (row.run.size == 1) {
                                    TalkTrace(row.run[0], nameOf(row.run[0]))
                                } else {
                                    val open = row.key in openSessions
                                    TalkSession(row.run, nameOf, open) { if (open) openSessions -= row.key else openSessions += row.key }
                                }
                            }
                        }
                        // A message; their faces in the gap under the last one of mine they read.
                        // My draft (MyDraft, 2026-12-21, hen) is drawn here too, as the message it will be: on Send that
                        // message takes this very row (its key), so not a pixel of it moves; only its look goes on.
                        row is ChatRow.Message || (row is ChatRow.LiveDraft && row.own) -> Isolated {
                        val own = row as? ChatRow.LiveDraft
                        val message = (row as? ChatRow.Message)?.bubble?.message
                            ?: TextMessage(own!!.key, user, outgoing = true, body = own.text, at = System.currentTimeMillis(), status = MessageStatus.PENDING)
                        val bubbleRow = (row as? ChatRow.Message)?.bubble
                            ?: ChatRow.Bubble(message, false, ReadMarks.Reach.SENDING, false, null, own!!.time, joinsAbove = own.joinsAbove, joinsBelow = own.joinsBelow)
                        val rowFold = (row as? ChatRow.Message)?.fold
                        val rowCard = (row as? ChatRow.Message)?.card
                        val rowThreads = (row as? ChatRow.Message)?.threads.orEmpty()
                        val rowLive = (row as? ChatRow.Message)?.live.orEmpty()
                        // Mine since it was my draft: its faint fill stays until it fills whole.
                        val wasDraft = own != null || (row as? ChatRow.Message)?.keyAs != null
                        // Sent while their draft is at the end (2026-11-26, hen's recording at 1.8 s: the chat above jumped up
                        // by the new message's height in one frame while the draft flew): its slot grows in over the
                        // flight's time, so the messages above rise with the flight. (With no draft the list glides instead.)
                        val slot = message.id == sentMorph
                        val grows = remember(slot) { (slot && shownDrafts.isNotEmpty()) || (own != null && System.currentTimeMillis() - draft.since > 1_000) }
                        val faces = if (gapUnder(message)) marks[message.id].orEmpty() else emptyList()
                        // Mine doesn't fade in as a whole item (a fading item is cut at its own edges, and a face gliding
                        // into its gap starts outside them): only its bubble does, when it is new.
                        val fresh = remember { message.outgoing && !slot && System.currentTimeMillis() - message.at < 2_000 }
                        // (Above the other items while it has faces: one gliding in passes over the bubbles between.)
                        Column(Modifier.animateItem(if (message.outgoing) null else ease, move, ease).zIndex(if (faces.isEmpty()) 0f else 1f).rowSpace(row)) {
                          // Not switched off for Send's slot: a SwipeToReply turned on or off draws its content anew, and the
                          // bubble then came with its last look at once (2026-12-12, hen: "the solid background color should
                          // fade in"); a swipe on the unseen slot does nothing instead.
                          SwipeToReply(wasDraft || canReply(message), { if (!slot && own == null) actions.replyTo?.invoke(message.id, "") }, startsAt = { own == null && canReply(message) }) {
                          // Folding and opening in place: the bubble grows and shrinks from its bottom, which stays where it is (the list keeps
                          // its end). (Scrolling the list by the height from the bubble's size change ran inside the list's own measuring
                          // and crashed the app: "performMeasureAndLayout called during measure layout", hen 18:07.)
                          Box((if (grows) Modifier.growIn(true, if (own != null) TRAVEL_MS else FLIGHT_MS) else Modifier).then(if (fresh) Modifier.fadeIn() else Modifier)) {
                            val edit = edits.of(message.id)
                            val textFold = rowFold
                            val textCard = rowCard
                            if (edit == null && textFold != null && textCard != null && !message.deleted) {
                                // Folded where its thread goes on (G): its words clamped to two lines in the card, whole when opened.
                                val tag = "fold-${textFold.root}-"
                                Box(Modifier.fillMaxWidth().background(if (message.id in selected) LibraryColors.Accent.copy(alpha = 0.16f) else Color.Transparent, RoundedCornerShape(10.dp)), contentAlignment = if (message.outgoing) MySide else TheirSide) {
                                    androidx.compose.foundation.layout.Column(horizontalAlignment = if (message.outgoing) Alignment.End else Alignment.Start) {
                                        MemberHue(if (message.outgoing) null else message.author) {
                                            FoldCard(
                                                com.chencohen.ptt.messaging.ReplyFold.Fold.key(textFold.root, textFold.item), tag, textFold.open,
                                                toggle = { open -> toggleCard(textFold, row.key, open) },
                                                mine = message.outgoing,
                                                picture = null,
                                                title = message.body.trim(),
                                                time = bubbleRow.time,
                                                first = if (textCard.first.isNotEmpty()) ({ cardTray(message, "", textCard.first, emptyList(), true) }) else null,
                                                rest = if (textCard.rest.isNotEmpty()) ({ cardTray(message, "", textCard.rest, textCard.parts, textCard.first.isEmpty()) }) else null,
                                                more = textCard.later?.takeIf { textCard.after > 0 }?.let { later -> { FoldMore(laterLabel(textCard.after, textCard.nextAt), { jump(later, true) }, "$tag-more") } },
                                                modifier = Modifier.width(bubbleMaxWidth()).seeThrough(seeThrough),
                                                window = false,
                                                longPress = { if (message.id in selected) selected.remove(message.id) else selected.add(message.id) },
                                            )
                                        }
                                        if (message.reactions.isNotEmpty()) com.chencohen.ptt.ui.face.Reactions(message.reactions, Modifier.padding(top = 2.dp))
                                    }
                                }
                            } else if (edit != null) {
                                EditBubble(
                                    edit,
                                    change = { v ->
                                        edit.value = v
                                        actions.editLive(message.id, v.text, v.selection.start, v.selection.end)
                                    },
                                    done = { save ->
                                        if (save) actions.edit(message.id, edit.value.text) else actions.editLive(message.id, null, -1, -1)
                                    },
                                    gone = { edits.gone(edit) },
                                    filled = bubbleRow.reach == ReadMarks.Reach.RECEIVED,
                                )
                            } else {
                                // Live video shows in the panels now (2026-11-24, hen), not in its bubble.
                                val liveVideo = false
                                // A playing video stays solid while the window arrives (never drawn see-through).
                                MemberHue(if (message.outgoing) null else message.author) {
                                // A group: their bubbles in a column after the writer's face, which shows beside a run's
                                // first bubble, as tall as a one-line bubble, in place of the name (2026-12-07, hen: the
                                // group-bubbles mocks, "face by the first message").
                                WriterColumn(if (group != null && !message.outgoing) message.author else null, bubbleRow.showAuthor) {
                                Bubble(
                                    message, actions, bubbleCalls, live = bubbleRow.live, showAuthor = false, group = group != null, reach = bubbleRow.reach, held = slot, liveVideo = liveVideo, liveSince = bubbleRow.liveSince,
                                    joinsAbove = bubbleRow.joinsAbove, joinsBelow = bubbleRow.joinsBelow,
                                    // Send's slot: kept unseen while the draft flies into it; where it lies, whole (not as
                                    // clipped while it grows in).
                                    bubbleModifier = if (slot) Modifier.onGloballyPositioned {
                                        flight.joins = bubbleRow.joinsAbove to bubbleRow.joinsBelow
                                        flight.to = androidx.compose.ui.geometry.Rect(it.positionInWindow(), androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat()))
                                    }.graphicsLayer { alpha = 0f }
                                    // My draft: where it is for the travel from the box (the chat screen's own; the floating
                                    // chat's list tells its own), unseen while the drawing travels up to it.
                                    else if (own != null) Modifier.onGloballyPositioned { if (split == null) draft.bubbleAt = com.chencohen.ptt.ui.contacts.wholeFrame(it) }
                                        .graphicsLayer { alpha = if (draft.travelling) 0f else seeThrough }
                                    else Modifier.seeThrough(seeThrough),
                                    liveEdit = liveEdits[message.id]?.takeIf { System.currentTimeMillis() - it.at < com.chencohen.ptt.messaging.Draft.FRESH_MS },
                                    startEdit = if (!slot && message.outgoing && message.clip == null && message.call == null && !message.deleted && canWrite && selected.isEmpty()) { offset, width -> edits.start(Editing(message.id, message.body, offset, width)) }
                                    // My voice bubble's words (2026-12-11, hen: "i want to be able to edit voice messages
                                    // transcribes that i sent"): a double tap edits them as a text, the caret at their end.
                                    else if (!slot && message.outgoing && message.clip?.text != null && message.clip?.video != true && !message.deleted && canWrite && selected.isEmpty()) {
                                        val words = message.clip?.text.orEmpty()
                                        ({ _, width -> edits.start(Editing(message.id, words, words.length, width)) })
                                    } else null,
                                    // Edit on my own words (startEdit), sound on a video, everywhere else a reply in place (DoubleTapRule).
                                    doubleTap = if (selected.isNotEmpty()) null else if (message.clip?.video == true) { { actions.playClip(message.id) } } else if (canReply(message) && !slot) { { openReplyBox(message.id, "") } } else null,
                                    selected = message.id in selected,
                                    select = { if (message.id in selected) selected.remove(message.id) else selected.add(message.id) },
                                    selecting = selected.isNotEmpty(),
                                    foot = if (rowThreads[""] != null || rowLive.isNotEmpty()) ({ ink -> threadLine(message, ink, rowLive) }) else null,
                                    drafting = own != null,
                                    draftCaret = own?.caret,
                                    draftTap = if (own != null) { at -> draftTapped(at) } else null,
                                    draftHint = draft.hint,
                                    // (The floating chat's own list has its ↑; hen took the new-line button off it on 2026-12-21.)
                                    draftSend = if (split != null && own != null && own.text.isNotBlank() && draft.sending == null) ({ draft.send?.invoke() }) else null,
                                    draftNewLine = if (split == null && own != null && own.text.isNotBlank() && draft.sending == null) ({ draft.breakLine?.invoke() }) else null,
                                    // The bar (with its +) is away while the keyboard is up: a small + by the draft then.
                                    draftAttach = if (own != null && draft.sending == null && draft.barFade < 0.5f && actions.attach != null) ({ DraftAttach(actions, draft) }) else null,
                                )
                                }
                                }
                            }
                          }
                          }
                          // My draft keeps the room my last message's faces have (it will be my last message), so on Send
                          // nothing under it changes: the same gap, now the message's (one call, so it is the same room).
                          // My draft's row has no room (nothing is in it); the message it becomes keeps the same row, so on
                          // Send nothing opens (FaceRows).
                          if (own != null || gapUnder(message)) MarkGap(if (own != null) own.key else message.id, faces, homes, marksAcross, nameOfMark, keep = own != null || message.id == lastMine, shownBy = facesLine, box = boxUi.takeIf { own == null }, tell = tellChip.takeIf { own == null && message.id == chipHost }, tellShown = tellShown && own == null && message.id == chipHost)
                          // After the replies kept under it: who has, or read, all of them (ReadMarks.foot).
                          if (threading.threads.containsKey(message.id)) ReadMarks.foot(message.id).let { f -> MarkGap(f, marks[f].orEmpty(), homes, marksAcross, nameOfMark, keep = lastKeptUnder == message.id, shownBy = facesLine, box = boxUi) }
                        }
                        }
                    }

                }
                items(shown.size, key = { shown[it].key }, contentType = { shown[it].type }) { at -> rowBody(at) }
            }
          }
            // Messages scrolled under the header (the list is not at its oldest end), and under the buttons' strip
            // (the newest has passed the writing bubble on its way down).
            val gapPx = with(density) { 16.dp.roundToPx() }
            val underStrip by remember {
                androidx.compose.runtime.derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > floatingHeight - stripHeight + gapPx }
            }
            // The header's line (2026-11-26, hen): at the very top of the list, only while messages are beneath it.
            Box(Modifier.align(Alignment.TopCenter)) { HeaderHairline { list.canScrollForward } }
            DayPill(list, rows, Modifier.align(Alignment.TopCenter).zIndex(if (liveOnTop.value) 2f else 0f).padding(top = 6.dp), liveOnTop, dayRoom)
            // New replies to messages out of view (Fable's spec): seen once their message is in view; the oldest first.
            // Watched outside the composition (2026-11-29, hen: "the scroll is janky"): read here as a state, every row
            // coming on or leaving the screen built this whole part again, the list and each row on screen with it.
            // Nothing is worked out while no reply waits.
            LaunchedEffect(list) {
                androidx.compose.runtime.snapshotFlow {
                    newReplies.size to if (newReplies.isEmpty()) emptySet<Any>() else list.layoutInfo.visibleItemsInfo.mapTo(HashSet<Any>()) { it.key }
                }.collect { (_, visibleKeys) ->
                    if (visibleKeys.isNotEmpty()) {
                        // Any row of its message (a picture message is several).
                        val shownNow = rowsNow.value
                        val inView = visibleKeys.mapNotNullTo(HashSet()) { key -> (key as? String)?.let { shownNow.row(it)?.group } }
                        newReplies.removeAll { r -> r.replyTo?.id?.let { it in inView } == true }
                    }
                }
            }
            val oldest = newReplies.firstOrNull()
            androidx.compose.animation.AnimatedVisibility(
                oldest != null, Modifier.align(Alignment.BottomCenter).graphicsLayer { translationY = boxUi.chatShift() }.roomBelow(floatingPx).padding(bottom = 8.dp),
                enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)),
                exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150)),
            ) {
                var shown by remember { mutableStateOf(oldest) }
                oldest?.let { shown = it }
                shown?.let { reply ->
                    NewReplyPill(reply.author?.let { memberName(it) } ?: contact?.name ?: user, newReplies.size.coerceAtLeast(1)) {
                        val ref = reply.replyTo ?: return@NewReplyPill
                        newReplies.removeAll { it.replyTo?.id == ref.id }
                        // Its thread opens in its sheet, as the chat glides to what it answers.
                        sheetQuiet = true
                        threadSheet = ref
                        val index = rowsNow.value.place(ref.id, ref.item)
                        if (index != null) scope.launch { list.animateScrollToItem(index) }
                    }
                }
            }
            // Writing in a thread out of view (2026-11-30, hen): their face and ↑ at the chat's bottom; a tap glides there.
            // Which ones (ChatRows.threadHints) is looked at again as rows come on or leave the screen, only while a
            // draft is written in a thread.
            var threadHints by remember(user) { mutableStateOf(emptyList<com.chencohen.ptt.messaging.ThreadDraft>()) }
            LaunchedEffect(list) {
                androidx.compose.runtime.snapshotFlow {
                    val shownNow = rowsNow.value
                    if (shownNow.threadDrafts.isEmpty()) emptyList()
                    else shownNow.threadHints(list.layoutInfo.visibleItemsInfo.mapNotNullTo(HashSet()) { it.key as? String }, threadSheet)
                }.collect { threadHints = it }
            }
            androidx.compose.animation.AnimatedVisibility(
                threadHints.isNotEmpty(), Modifier.align(Alignment.BottomEnd).graphicsLayer { translationY = boxUi.chatShift() }.roomBelow(floatingPx).padding(end = 16.dp, bottom = 12.dp),
                enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)),
                exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150)),
            ) {
                var shownHint by remember { mutableStateOf(threadHints.firstOrNull()) }
                threadHints.firstOrNull()?.let { shownHint = it }
                shownHint?.let { hint ->
                    val who = hint.draft.who ?: user
                    ThreadDraftHint(who, if (hint.draft.who != null) memberName(who) else contact?.name ?: user) {
                        val index = hint.row?.let { rowsNow.value.index[it] }
                        if (index != null) scope.launch { list.animateScrollToItem(index) }
                    }
                }
            }
            // Scrolled up more than a screen (2026-11-24, hen): a round ⌄ above the writing bubble, on their side (the
            // right in Hebrew), with how many came in meanwhile; a tap glides to the end.
            // Unread further down (2026-12-07, hen: "a hint for next unread messages"): it glides to the next unread line
            // first, near the top, then on to the end.
            ScrollDownButton(list, rowsNow, unseen, unseenCount, Modifier.align(Alignment.BottomStart).graphicsLayer { translationY = boxUi.chatShift() }.roomBelow(floatingPx).padding(start = 16.dp, bottom = 12.dp)) { next ->
                if (next != null) scope.launch { list.animateScrollToItem(next, -list.unreadLineRoom(density)) }
                else {
                    scope.launch { list.animateScrollToItem(0) }
                    unseenCount = 0
                }
            }
            // The message page (2026-12-02, hen approved): what a tap on a thread opens, over the chat under its header, in one
            // move. The writing bubble answers the whole message, or the thread whose box is open on it.
            val closePage: () -> Unit = {
                pageSheet = null
                if (boxUi.box.isIn(com.chencohen.ptt.messaging.ReplyBox.Place.Page)) boxUi.drop()
                sheetQuiet = false
                if (actions.replying != null) actions.replyTo?.invoke(null, "")
            }
            val pageRef = pageSheet
            LaunchedEffect(pageRef?.id, pageBox) { if (pageRef != null) actions.replyTo?.invoke(pageRef.id, pageBox.orEmpty()) }
            LaunchedEffect(pageRef, actions.replying, threadSheet) {
                if (pageRef != null && threadSheet == null && actions.replying == null) actions.replyTo?.invoke(pageRef.id, pageBox.orEmpty())
            }
            val pageData = remember(pageRef?.id, allMessages, replies, sentUi) { pageRef?.let { com.chencohen.ptt.messaging.MessagePage.of(allMessages, replies, it.id, sentUi.filter { s -> s.key.startsWith("page/") }.map { s -> com.chencohen.ptt.messaging.SentBox(s.key, s.root, s.item, s.text, s.at) }) } }
            LaunchedEffect(pageRef != null && pageData == null) { if (pageRef != null && pageData == null) closePage() }
            androidx.compose.animation.AnimatedVisibility(
                pageData != null, Modifier.matchParentSize(),
                // Opaque, rising over the chat in one move: no crossfade, so the chat doesn't show through it.
                enter = androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(260, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it },
                exit = androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it },
            ) {
                var shown by remember { mutableStateOf(pageData to pageRef) }
                if (pageData != null && pageRef != null) shown = pageData to pageRef
                val (page, ref) = shown
                if (page != null && ref != null) {
                    val root = page.root
                    androidx.compose.runtime.CompositionLocalProvider(LocalReplyBox provides boxUi) {
                    MessagePageView(
                        page, ref.item, pageBox, closeBox = { boxUi.cancel() }, close = closePage, Modifier.fillMaxSize(), bottomRoom = floatingPx,
                        entry = { e ->
                            when (e) {
                                is com.chencohen.ptt.messaging.MessagePage.Picture -> Box(Modifier.fillMaxWidth()) {
                                    com.chencohen.ptt.ui.media.ThreadPicture(root, e.item, actions.mediaPreview, { actions.openMedia(root.id, e.item) })
                                    if (e.hasReplies) ExpandThreadButton(e.item, { threadSheet = com.chencohen.ptt.messaging.ReplyRef(root.id, e.item) }, Modifier.align(Alignment.TopEnd).padding(8.dp))
                                }
                                is com.chencohen.ptt.messaging.MessagePage.Run -> Column(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp).clickable(interactionSource = null, indication = null, enabled = canWrite) { openReplyBox(root.id, e.item) },
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    LaterDivider(e.at, null)
                                    e.replies.forEach { m ->
                                        // A reply that was a box keeps the box's key and chip, so the one turns into the other in place.
                                        val k = chipKey(m.id)
                                        androidx.compose.runtime.key(k) { if (k != m.id) PageChip(k, m, null, reachOf) else replyRow(m, m.outgoing) }
                                    }
                                    e.pending.forEach { p -> androidx.compose.runtime.key(p.key) { PageChip(p.key, null, p.text, reachOf) } }
                                }
                                is com.chencohen.ptt.messaging.MessagePage.Caption -> if (root.media == null) Box(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
                                    MemberHue(if (root.outgoing) null else root.author) {
                                        Bubble(root, actions, bubbleCalls, showAuthor = group != null && !root.outgoing, group = group != null, reach = reaches[root.id])
                                    }
                                } else if (e.text.isNotBlank()) Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = if (root.outgoing) androidx.compose.ui.AbsoluteAlignment.CenterLeft else androidx.compose.ui.AbsoluteAlignment.CenterRight) {
                                    // The message's words on top, above its pictures, as the top half of its bubble.
                                    Text(
                                        e.text, style = LibraryType.Message, color = if (root.outgoing) LibraryColors.OnMine else LibraryColors.OnTheirs,
                                        modifier = Modifier.width(bubbleMaxWidth()).background(if (root.outgoing) LibraryColors.Mine else LibraryColors.Theirs, RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        },
                        box = { item ->
                            // The main box arrived in this thread's seat on the page; on Send the seat closes as its chip's opens.
                            val b = boxUi.box
                            val words = "page/$item"
                            b.key?.let { key ->
                                BoxSeat(key, isBox = true) { PageReplyBox(
                                    item, pageText[words].orEmpty(),
                                    focusAgain = if (b.phase == com.chencohen.ptt.messaging.ReplyBox.Phase.Open || b.phase == com.chencohen.ptt.messaging.ReplyBox.Phase.Opening) b.asks else -1,
                                    leaving = b.phase == com.chencohen.ptt.messaging.ReplyBox.Phase.Cancelling,
                                    seated = { boxUi.seated() },
                                    onBubble = { boxUi.bubble = it },
                                    change = { pageText[words] = it; actions.draft(it, it.length, it.length) },
                                    send = { text -> sendBox(text) },
                                ) }
                            }
                        },
                    )
                    }
                }
            }
            // A thread's page (2026-11-29, hen: "the sheet need to be the whole screen with the relevant image or bubble
            // at the top", "B · Picture scrolls away"): over the chat, under its header and above the writing bubble
            // and the Push, which answer it while it is up.
            val closeSheet: () -> Unit = {
                threadSheet = null
                sheetQuiet = false
                if (actions.replying != null) actions.replyTo?.invoke(null, "")
            }
            // A swipe to reply opens the same sheet (no bar over the writing bubble).
            LaunchedEffect(actions.replying) {
                val r = actions.replying
                if (r != null && r != threadSheet && r != boxUi.box.target && !(pageSheet != null && r.id == pageSheet?.id)) {
                    // Swipe or double tap: a writing box in the chat where the reply will land, focused (2026-12-02, hen); with a
                    // message page up, at the end of that thread on the page.
                    sheetQuiet = true
                    openReplyBox(r.id, r.item)
                }
            }
            // While it is up the writing bubble answers it, again after each reply is sent.
            LaunchedEffect(threadSheet, actions.replying) {
                val t = threadSheet ?: return@LaunchedEffect
                if (actions.replying == null) actions.replyTo?.invoke(t.id, t.item)
            }
            val sheetTarget = threadSheet?.let { t -> allMessages.firstOrNull { it.id == t.id }?.let { it to t } }
            LaunchedEffect(threadSheet != null && sheetTarget == null) { if (threadSheet != null && sheetTarget == null) closeSheet() }
            val sheetMotion = androidx.compose.animation.core.tween<Float>(260, easing = androidx.compose.animation.core.FastOutSlowInEasing)
            // It comes up from the bottom as it fades in, one move.
            androidx.compose.animation.AnimatedVisibility(
                sheetTarget != null, Modifier.matchParentSize(),
                enter = androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(260, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it / 4 } + androidx.compose.animation.fadeIn(sheetMotion),
                exit = androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it / 4 } + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(220)),
            ) {
                var shown by remember { mutableStateOf(sheetTarget) }
                sheetTarget?.let { shown = it }
                shown?.let { (root, ref) ->
                    val thread = replies.of(root.id, ref.item)
                    // Their faces in the sheet as in the chat, with the chat's gaps and glides (2026-11-29, hen: "his
                    // avatar as presence in the sheet", "exactly like the chat"): ringed after the last of my replies
                    // they read, a dashed circle under the last their phone has.
                    val ids = remember(thread) { thread.map { it.id }.toSet() }
                    val readers = rows.readers
                    val sheetPlaces = rememberOffMain(readers, ids, hiddenReaders, group?.members) {
                        ReadMarks.places(readers.filter { it.id in ids }, group?.members, hiddenReaders)
                    }
                    val sheetPlacesNow = androidx.compose.runtime.rememberUpdatedState(sheetPlaces)
                    val sheetHomes = remember(root.id, ref.item) { MarkHomes() }
                    val sheetMarks by remember(sheetHomes) { androidx.compose.runtime.derivedStateOf { sheetHomes.shown(sheetPlacesNow.value) } }
                    ThreadPage(
                        root, ref.item, thread, contact?.name ?: user, actions.mediaPreview, closeSheet, Modifier.fillMaxSize(), bottomRoom = with(density) { floatingPx().toDp() },
                        // Their drafts written in this thread, at its end, as in the chat.
                        live = rows.draftsIn(root.id, ref.item),
                        chipKey = chipKey,
                        liveRow = { line, itemModifier ->
                            val who = (line as? LiveLine.Draft)?.who ?: (line as? LiveLine.Message)?.who
                            Box(itemModifier) { androidx.compose.runtime.CompositionLocalProvider(LocalVoicePlay provides voicePlay) { MemberHue(who) { LiveBubble(line, group != null) } } }
                        },
                        top = {
                            if (ref.item.isNotEmpty() && root.media?.items?.any { it.id == ref.item } == true) {
                                com.chencohen.ptt.ui.media.ThreadPicture(root, ref.item, actions.mediaPreview, { actions.openMedia(root.id, ref.item) })
                            } else Box(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
                                MemberHue(if (root.outgoing) null else root.author) {
                                    Bubble(root, actions, bubbleCalls, showAuthor = group != null && !root.outgoing, group = group != null, reach = reaches[root.id])
                                }
                            }
                        },
                    ) { m, itemModifier ->
                        val faces = if (m.outgoing) sheetMarks[m.id].orEmpty() else emptyList()
                        Column(itemModifier.zIndex(if (faces.isEmpty()) 0f else 1f)) {
                            replyRow(m, m.outgoing)
                            if (m.outgoing) MarkGap(m.id, faces, sheetHomes, marksAcross, nameOfMark, keep = m.id == thread.lastOrNull { it.outgoing }?.id, shownBy = facesLine)
                        }
                    }
                }
            }
            // The live pills and boxes, floating over the chat under the header.
            // (2026-11-25, hen: "just below the header"; they come out from under its edge.)
            // The live pills and boxes, floating over the chat under the header.
            // (2026-11-25, hen: "just below the header"; they come out from under its edge.)
            // Pushed down by the day chip's room while the chat scrolls (DayRoom), read in the layer only.
            if (stage == null) Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().graphicsLayer { translationY = dayRoom.dropPx(this) }) { liveOverlay() }
            // Floating at the bottom: this phone's draft (or a voice message's recording), then the buttons. Split, in
            // the bottom window (SplitBottom), which draws them with this chat's direction and colours.
            val bottom: @Composable () -> Unit = {
            val density = androidx.compose.ui.platform.LocalDensity.current
            // How far the keyboard is open, 0 to 1, as it animates: the button row folds away by the same amount.
            // (As far as the chat has followed it: eased in a writing box's moves, KeyboardRoom.)
            // (Opening a reply box: the keyboard's own, so the row folds as the keyboard comes over it, not before.)
            val imeNow = if (embedded) androidx.compose.foundation.layout.WindowInsets.ime.getBottom(density)
                // (its last pixels counting as come, so the row is wholly folded as the move ends: it lost its last 5 px in one frame, 18:48)
                // (The chat's opening keeps its start laid out: the row stays whole at rest and the keyboard comes over it.)
                else if (boxUi.box.phase == com.chencohen.ptt.messaging.ReplyBox.Phase.Opening && com.chencohen.ptt.messaging.ReplyBoxMotion.opensHeld(boxUi.box.place)) boxUi.keyboardFrom
                else if (boxUi.box.phase == com.chencohen.ptt.messaging.ReplyBox.Phase.Opening) keyboardRoom.target().let { t -> if (t > 0) minOf(t, (keyboardRoom.raw() / (1f - com.chencohen.ptt.messaging.ReplyBoxMotion.LANDED)).toInt()) else keyboardRoom.raw() } else keyboardRoom.px()
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            val imeFull = maxOf(
                androidx.compose.foundation.layout.WindowInsets.imeAnimationSource.getBottom(density),
                androidx.compose.foundation.layout.WindowInsets.imeAnimationTarget.getBottom(density),
                imeNow,
                // The keyboard's own height as last seen: once its move is over (source and target both nothing) while the
                // chat still follows it eased, the row is folded by how far the chat has, not wholly (hen's recording of
                // 17:50: the row was gone for the eased tail's frames and came back in one frame, as a reply box went back).
                if (embedded) 0 else keyboardRoom.full,
            )
            // Split, the buttons are on the writing bubble's line and stay with it over the keyboard.
            val keysAway = if (split == null && imeFull > 0) 1f - (imeNow.toFloat() / imeFull).coerceIn(0f, 1f) else 1f
            // One bar (ChatDraft's pushCentre; 2026-12-21, hen): the chat screen and the floating chat, where the writing
            // line is the plain box (not pictures, a caption or a voice message being recorded) and has buttons.
            val barHangUps = remember(actions.hangUps) { actions.hangUps ?: kotlinx.coroutines.flow.emptyFlow() }
                .collectAsStateWithLifecycle(emptyList()).value
            val barNote = (group != null && group.note != null) || (group == null && (contact == null || contact.blocked || !contact.paired || contact.changedKey != null || contact.waitingApproval))
            val barHere = DraftLook.bubble && stage == null && split?.card != true && canWrite && !barNote && !recordingVoice &&
                actions.mediaDraft == null && actions.mediaPreparing == null && actions.mediaCaption == null
            // With the keyboard up the bar goes, as the Push row did; while I'm hands-free or a call is live here, a slim
            // bar stays over the keyboard: Push (the microphone) and the Hang up, the rest faded.
            val liveHere = handsFree || talkingHere || barHangUps.any { it.chat == user }
            val rowShown = if (barHere && liveHere) 1f else keysAway
            androidx.compose.runtime.SideEffect {
                draft.barFade = keysAway
                draft.barHang = barHangUps.isNotEmpty()
            }
            // Opened from the Talk tab's row: the bottom starts where the tab's own bottom is (the same writing bubble and
            // buttons, above the tabs there) and comes down to its place in the chat's one move (2026-11-29, hen).
            Column(
                Modifier.fillMaxWidth().onSizeChanged { if (it.height != floatingHeight) sendLog { "floating ${floatingHeight} -> ${it.height} phase=${boxUi.box.phase}" }; floatingHeight = it.height }
                    .onGloballyPositioned {
                        val edge = it.positionInWindow().y + it.size.height
                        if (stage != null) TalkTabMove.bottomEdge = edge else bottomEdge = edge
                    }
                    .graphicsLayer {
                        alpha = seeThrough
                        if (talkMove != null && pageMove != null && TalkTabMove.bottomEdge > 0f && bottomEdge > 0f) translationY = (TalkTabMove.bottomEdge - bottomEdge) * (1f - pageMove.shown)
                    },
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    pendingDelete != null,
                    enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)) + androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(180)),
                    exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150)) + androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(150)),
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Row(
                        Modifier.padding(top = 6.dp).shadow(4.dp, androidx.compose.foundation.shape.CircleShape)
                            .background(LibraryColors.Inverse, androidx.compose.foundation.shape.CircleShape)
                            .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Kept while it fades out, so its words don't change as it goes.
                        var shownDelete by remember { mutableStateOf<PendingDelete?>(null) }
                        pendingDelete?.let { shownDelete = it }
                        val n = shownDelete?.ids?.size ?: 1
                        Text(
                            when {
                                shownDelete?.item != null -> stringResource(R.string.chat_item_removed)
                                n > 1 -> stringResource(R.string.chat_deleted_several, n)
                                else -> stringResource(R.string.chat_deleted)
                            },
                            color = LibraryColors.OnInverse, style = LibraryType.Small,
                        )
                        Text(
                            stringResource(R.string.chat_undo), color = com.chencohen.ptt.ui.style.Pink, style = LibraryType.Small,
                            modifier = Modifier.padding(start = 8.dp).clickable(role = Role.Button) {
                                pendingDelete?.let { actions.undoDelete(it.ids, it.item) }
                                pendingDelete = null
                            }.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                        // Delete now: the Undo ends and the pill goes (2026-11-28, hen: "add button delete now instead
                        // waiting 5 seconds"; it is also how the pill is dismissed).
                        Text(
                            stringResource(R.string.chat_delete_now), color = LibraryColors.OnInverse, style = LibraryType.Small,
                            modifier = Modifier.clickable(role = Role.Button) {
                                pendingDelete?.let { actions.deleteNow(it.ids, it.item) }
                                pendingDelete = null
                            }.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
                // What the writing bubble answers (2026-11-28, hen): over it, ✕ to write a plain message again.
                val replyTarget = actions.replying?.let { r -> allMessages.firstOrNull { it.id == r.id }?.let { it to r } }
                androidx.compose.animation.AnimatedVisibility(
                    false && canWrite && replyTarget != null && threadSheet == null,
                    enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)) + androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(180)),
                    exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150)) + androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(150)),
                ) {
                    var shown by remember { mutableStateOf(replyTarget) }
                    replyTarget?.let { shown = it }
                    shown?.let { (target, ref) ->
                        Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp)) {
                            ReplyBar(target, ref, contact?.name ?: user, actions.mediaPreview) { actions.replyTo?.invoke(null, "") }
                        }
                    }
                }
                // Someone here saves battery (2026-12-22, hen chose "A: note above the text box").
                com.chencohen.ptt.ui.talk.SaverNote(canWrite && split == null && stage == null && threadSheet == null && pageSheet == null)
                // A new reply: writing at once.
                LaunchedEffect(actions.replying) { if (actions.replying != null && canWrite && !sheetQuiet) draft.editing = true }
                val page = LibraryColors.Background
                val stripLine = androidx.compose.material3.MaterialTheme.colorScheme.outlineVariant
                val stripLineShown = fadeWith { underStrip }
                // Split (the floating chat): the buttons float over the app in use, with no strip behind them.
                val strip = if (split != null) Modifier else Modifier.fillMaxWidth().drawBehind {
                    drawRect(page)
                    drawRect(stripLine.copy(alpha = stripLine.alpha * stripLineShown.value), size = androidx.compose.ui.geometry.Size(size.width, 1f))
                }
                // Push and its targets go over the writing bubble, and take the touches where they meet it (2026-11-30,
                // hen: "make the textbox behind the push button interface"; the lock pill above Push was under the
                // bubble): the buttons are drawn above it (zIndex 2), and the strip behind them is drawn by the line
                // itself, under the bubble, so the bubble's shadow still falls on the strip (2026-11-29).
                val stripUnder = if (split != null) Modifier else Modifier.drawBehind {
                    if (stripHeight <= 0) return@drawBehind
                    val top = size.height - stripHeight
                    drawRect(page, topLeft = androidx.compose.ui.geometry.Offset(0f, top), alpha = rowShown)
                    drawRect(
                        stripLine.copy(alpha = stripLine.alpha * stripLineShown.value), topLeft = androidx.compose.ui.geometry.Offset(0f, top),
                        size = androidx.compose.ui.geometry.Size(size.width, 1f), alpha = rowShown,
                    )
                }
                val inCard = split?.card == true
                DraftLine(oneLine = split != null && !inCard, under = stripUnder, fills = inCard, bar = draft.takeIf { barHere }) {
                // While a reply is written in the chat's own box, the main writing box is not there (2026-12-02, hen).
                // The main box goes into the thread as the box opens (the flight is the move) and, after a Send, comes in from below the
                // screen's bottom edge.
                // It stays laid out, its room and its place read from the box's one progress (composerSeat), so the travelling box
                // always knows where home is.
                if (canWrite) Box(Modifier.zIndex(1.5f).composerSeat(boxUi).onGloballyPositioned { draft.seatAt = it }) {
                    // Its place comes straight from the keyboard's animated insets (the column's imePadding): no size or
                    // position animation of its own, so it rises and sinks with the keyboard, frame by frame.
                    // Over the buttons' strip (drawn at zIndex 1 in the page's colour), so the strip doesn't cover the lower
                    // part of its shadow (2026-11-29, hen: "the shadow around the text box is clipped").
                    Box(Modifier.zIndex(1.5f).fillMaxWidth().padding(start = 12.dp, end = if (split != null && !inCard && !barHere) 0.dp else 12.dp, top = 6.dp, bottom = 6.dp)) {
                        androidx.compose.animation.AnimatedContent(
                            recordingVoice,
                            // Not clipped to its own size (AnimatedContent's default), which cut the writing bubble's shadow
                            // to a box round it (2026-11-29, hen: "the shadow around the text box is clipped").
                            transitionSpec = {
                                (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)).togetherWith(androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150))))
                                    .using(androidx.compose.animation.SizeTransform(clip = false))
                            },
                            label = "draft or recording",
                        ) { recording ->
                            if (recording) RecordingStrip { actions.finishVoice(false) } else androidx.compose.runtime.CompositionLocalProvider(com.chencohen.ptt.ui.media.LocalDraftCeiling provides (if (split == null) headerBottom else 0f)) { PinnedDraft(draft, focus, actions, writing = { edits.abort() }, hint = writeHint, opens = writeOpens, bar = barHere, pill = pillHere, flown = { if (flight.body == null || flight.lead == 0.dp) 1f else com.chencohen.ptt.messaging.MessageBar.flown(flight.progress.value) }, said = talk.own?.takeIf { it.chat == user }?.words ?: talk.wordsLanding?.takeIf { it.chat == user && !it.landed }?.text, landing = talk.wordsLanding?.takeIf { it.chat == user && it.landed }, landed = { words, from -> if (split == null) flight.start(words.text, from, messages.lastOrNull { it.voice?.clip != words.clip }?.id, pill = pillHere, lead = boxUi.homeLead) }, flyMedia = { shot, from -> if (split == null) flight.start("", from, newest?.id, shot) }) { body, from -> if (split == null) flight.start(body, from, newest?.id, pill = pillHere, lead = boxUi.homeLead, typed = true) } }
                        }
                    }
                }
                // With the keyboard up only the chat and the draft (hen: "don't show the bottom row at all"); Back puts
                // the keyboard away (Android's own), and the row is back.
                // Behind the buttons only, a solid strip in the page's colour (2026-11-26, hen picked "D · Strip for
                // the buttons only"): as tall as the row, with a 1-px line on its top edge only while messages are
                // scrolled under it (200 ms). The writing bubble and my face float above it; messages pass beside them.
                // Split, over the bubble beside it: Push's side target comes out over it while held.
                Box(Modifier.zIndex(2f).onSizeChanged { stripHeight = it.height }.onGloballyPositioned { draft.buttonsAt = it }) {
                when {
                    group != null && group.note != null -> Box(strip) { Note(group.note) }
                    group == null && contact == null -> Box(strip) { Note(stringResource(R.string.contact_gone)) }
                    group == null && contact!!.blocked -> Box(strip) { Note(stringResource(R.string.chat_blocked, contact.user)) }
                    group == null && !contact!!.paired -> Box(strip) { Note(stringResource(R.string.contact_waiting)) }
                    group == null && contact!!.changedKey != null -> Box(strip) { Note(stringResource(R.string.chat_accept_to_write, contact.name)) }
                    group == null && contact!!.waitingApproval -> Box(strip) { Note(stringResource(R.string.chat_waiting_approval, contact.name)) }
                    // In the merged card her face is Push: no row of buttons under the writing line.
                    inCard -> Unit
                    else -> {
                    // The hang-ups, read here: a live chat keeps the row (its Hang up is in it).
                    val hangUpsNow = remember(actions.hangUps) { actions.hangUps ?: kotlinx.coroutines.flow.emptyFlow() }
                        .collectAsStateWithLifecycle(emptyList()).value
                    // Show talk button off for this chat (2026-12-04, hen: "hide the push button from chat so i don't
                    // send my mistake audio"): no Push and no row under the writing line, the chat takes its room. The
                    // row comes back while something here needs it: my push going out, a voice message recording, a
                    // Hang up. Only the full chat (with the options button); the floating chat and the Talk tab keep Push.
                    val pushShown = LocalChatOptions.current?.view?.showPush != false || split != null ||
                        talkingHere || handsFree || recordingVoice || hangUpsNow.isNotEmpty()
                    Box(
                        // Clipped only while folding away for the keyboard: otherwise the slide-up target above the Talk
                        // button shows whole, over the draft. The strip folds and fades with the row.
                        Modifier.then(if (rowShown < 1f) Modifier.clipToBounds() else Modifier).layout { measurable, constraints ->
                            val row = measurable.measure(constraints)
                            val height = (row.height * rowShown).toInt()
                            layout(row.width, height) { row.placeWithLayer(0, 0) { alpha = rowShown } }
                        },
                    ) {
                    androidx.compose.foundation.layout.Column {
                    // Without Push, only the room the gesture area needs under the writing line (ChatButtons' own inset).
                    androidx.compose.animation.AnimatedVisibility(!pushShown && !barHere, enter = androidx.compose.animation.expandVertically(), exit = androidx.compose.animation.shrinkVertically()) {
                        androidx.compose.foundation.layout.Spacer(
                            Modifier.fillMaxWidth().padding(bottom = com.chencohen.ptt.talk.live.FloatDock.BOTTOM_GAP_DP.dp)
                                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.mandatorySystemGestures.only(WindowInsetsSides.Bottom))),
                        )
                    }
                    // They're driving and share it with me (2026-12-05, hen; Status.kt): said above Push, which works as always.
                    val drivingUser = contact?.user?.takeIf { group == null }
                    val driving = drivingUser != null && com.chencohen.ptt.ui.talk.LocalPeerStatus.current(drivingUser)?.driving == true
                    androidx.compose.animation.AnimatedVisibility(pushShown && driving, enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
                        Text(
                            com.chencohen.ptt.genderedString(R.string.status_driving_hint, drivingUser, contact?.name ?: drivingUser.orEmpty()),
                            color = LibraryColors.Muted, style = LibraryType.Caption, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp).testTag("chat-driving-hint"),
                        )
                    }
                    androidx.compose.animation.AnimatedVisibility(pushShown || barHere, enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
                        // Someone here can't hear a push now (as the grey chip under my pill says it): Push's side
                        // target is then the Urgent bell instead of the hands-free microphone.
                        val someoneCantHear = here.cantHear.isNotEmpty()
                        ChatButtons(
                            false, talkingHere, recordingVoice, actions, video = false, handsFree = handsFree,
                            pushTo = pushTo,
                            // The floating chat has no × (2026-11-29, hen: "remove the x button"): a tap outside
                            // it, a swipe or Back sends it away.
                            oneLine = split != null,
                            // One bar: the writing pill on this row, Push in its middle (hidden, its place kept, where
                            // the chat's Show talk button is off).
                            bar = barHere,
                            pushHidden = !pushShown,
                            pushAt = { c ->
                                val b = draft.buttonsAt
                                if (b != null && b.isAttached && c.isAttached) {
                                    val y = b.localPositionOf(c, androidx.compose.ui.geometry.Offset(0f, c.size.height / 2f)).y
                                    if (kotlin.math.abs(y - draft.pushCentre) > 0.5f) draft.pushCentre = y
                                }
                                val half = c.size.width / 2f
                                if (kotlin.math.abs(half - draft.pushHalf) > 0.5f) draft.pushHalf = half
                            },
                            // Push with two halves, the chat's screen and the floating chat alike (PushHalves; 2026-12-21,
                            // hen: "i also want in chat screen to use the same push button ux"). Not the Talk tab ([stage]), which keeps its own.
                            half = !inCard && stage == null,
                            urgent = here.mine?.urgent == true,
                            cantHear = someoneCantHear,
                            ring = here.pushRing,
                            // The Hang up beside Push, for every chat live to me, this one or another (HangUps).
                            hangUps = hangUpsNow,
                            hangUp = actions.hangUp ?: {},
                            ownTouch = actions.ownTouch,
                            // Where the chat has the options button, their silence lives in its drawer (2026-12-02,
                            // hen: Fable's menu): no Silence beside Push, and Push stays red while they are silenced.
                            silenced = if (LocalChatOptions.current != null) false else here.muted,
                            silence = if (LocalChatOptions.current != null) null else actions.silence,
                            // At the lock: the voice so far is sent, and a video burst follows, hands-free until Stop
                            // (the store's: Lock(VIDEO)).
                            lock = {
                                say("lock: hands-free video")
                                // The camera is another app's: voice only, and said so (2026-11-25, hen: don't take it).
                                if (com.chencohen.ptt.talkVideoCapture?.cameraBusy?.value == true) {
                                    android.widget.Toast.makeText(lockContext, cameraBusyNote, android.widget.Toast.LENGTH_SHORT).show()
                                }
                                lockedHere[0] = true
                                actions.lockPush(com.chencohen.ptt.talk.live.LockKind.VIDEO)
                            },
                            sliding = { sliding = it },
                            // One preview at a time: while the panel shows my camera, the button's corner doesn't.
                            thumb = !myPanel,
                            // Mute's slide while I send hands-free (the shared MuteGesture): the camera on or off,
                            // sending on.
                            muteTarget = com.chencohen.ptt.talk.live.MuteGesture.offerFor(handsFree, here.mine?.state, here.mine?.video == true, chatLive.anyCall),
                            switchCamera = { on ->
                                say("mute slide: camera ${if (on) "on" else "off"}")
                                // The camera is another app's: voice only, and said so.
                                if (on && com.chencohen.ptt.talkVideoCapture?.cameraBusy?.value == true) {
                                    android.widget.Toast.makeText(lockContext, cameraBusyNote, android.widget.Toast.LENGTH_SHORT).show()
                                }
                                actions.lockPush(if (on) com.chencohen.ptt.talk.live.LockKind.VIDEO else com.chencohen.ptt.talk.live.LockKind.VOICE)
                            },
                            // Stop is final (the store's): nothing of the run starts after it.
                            stopLive = {
                                say("Stop (run ${here.mine?.state})")
                                lockedHere[0] = false
                                actions.stopPush()
                            },
                            press = {
                                say("finger down (hands-free $handsFree, own ${ownHere?.phase})")
                                actions.startVoice()
                            },
                            release = { lock ->
                                say("finger up (lock $lock, own ${ownHere?.phase})")
                                when (lock) {
                                    // Let go on the side target (2026-11-26, hen): the voice push goes on until Stop;
                                    // on the bell (someone can't hear now) it is urgent, and so are its renewals.
                                    PushLock.VOICE, PushLock.URGENT -> {
                                        lockedHere[0] = true
                                        actions.lockPush(if (lock == PushLock.URGENT) com.chencohen.ptt.talk.live.LockKind.URGENT else com.chencohen.ptt.talk.live.LockKind.VOICE)
                                    }
                                    // A quick tap is nothing (2026-11-29, hen: "tap shouldn't do anything"): the store
                                    // decides from its own clock (PushRuns).
                                    PushLock.NONE -> actions.finishVoice(true)
                                }
                            },
                        )
                    }
                    }
                    }
                    }
                }
                }
                }
            }
            }
            if (split == null) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) { bottom() }
            else SplitBottomOut(split, bottom) { flight.touches++ }
            // The travelling writing box, over everything (placed after the list and the bottom, from where they are this frame).
            ReplyBoxFlight(boxUi, boxUi.box.key?.let { pageText[com.chencohen.ptt.messaging.ReplyBox.wordsKey(it)] }.orEmpty())
            // My draft's travel between the row and the chat (ChatDraft.travel), over both (the floating chat draws its own).
            if (split == null) DraftTravelOverlay(draft, pill = pillHere)
        }
        }
        }
        }
        }
        }
        }
        }
    }
    SendFlightOverlay(flight)
    if (editing != null && androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current != null) {
        androidx.activity.compose.BackHandler { edits.abort() }
    }
    if ((selected.isNotEmpty() || sheet != null) && androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current != null) {
        androidx.activity.compose.BackHandler { if (sheet != null) sheet = null else selected.clear() }
    }
    ChatSheetView(sheet, allMessages, group?.members, close = { sheet = null }, delete = { ids, everyone -> deleteSoon(ids, everyone) })
    fullVideo?.let { id ->
        val playingIt = talk.playing?.clip == id
        LaunchedEffect(playingIt) { if (!playingIt) { delay(400); if (talk.playing?.clip != id) fullVideo = null } }
        // In the quick-reply window Back closes the window (no activity to ask).
        if (androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current != null) {
            androidx.activity.compose.BackHandler {
                actions.stopClip()
                fullVideo = null
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            true,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                Modifier.fillMaxSize().background(Color.Black).clickable(role = Role.Button) {
                    actions.stopClip()
                    fullVideo = null
                },
                contentAlignment = Alignment.Center,
            ) { com.chencohen.ptt.ui.talk.TalkVideoView(Modifier.fillMaxSize(), cover = false) }
        }
    }
    }
}

/** The room between two rows of the chat, over each row that doesn't go on from the one above it. */
private val ROW_SPACE = 6.dp

/** [row]'s room above it: none where it goes on from the row above (a later row of the same message). */
private fun Modifier.rowSpace(row: ChatRow): Modifier = when {
    !row.spaceAbove -> this
    // On a run of one writer's bubbles (ChatRuns): close to the one above.
    row is ChatRow.Message && row.bubble.joinsAbove -> padding(top = RUN_SPACE)
    row is ChatRow.Landed && row.joinsAbove -> padding(top = RUN_SPACE)
    row is ChatRow.LiveDraft && row.joinsAbove -> padding(top = RUN_SPACE)
    else -> padding(top = ROW_SPACE)
}

/** The room between two bubbles of one run (ChatRuns). */
private val RUN_SPACE = 2.dp

/**
 * Their bubble in a group, in a column after a gutter for its writer's face ([who]; null: mine, or one to one, with no
 * gutter): the face, when [face] (the first of a run), at the top beside it, centred on the bubble's first line and as
 * tall as that line with the bubble's padding above and below it (2026-12-07, hen: "smaller ... at the center of the
 * first text line but not bigger than one line of text with padding"), measured in the text's own size so it follows
 * the phone's font size.
 */
@Composable
private fun WriterColumn(who: String?, face: Boolean, content: @Composable () -> Unit) {
    if (who == null) { content(); return }
    // Its top on the bubble's top (2026-12-07, hen: a face 6 dp bigger, rising 3 dp over the bubble, was "a bit higher
    // than the bubble, it should be aligned, make the face smaller if needed").
    val size = oneLine()
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.width(size)) {
            if (face) Avatar(who, size, memberName(who))
        }
        androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
        Box(Modifier.weight(1f)) { content() }
    }
}

/** A line of [LibraryType.Message] (Latin and Hebrew, as a line of either is laid out) with the bubble's padding (8 dp) above and below it. */
@Composable
private fun oneLine(): androidx.compose.ui.unit.Dp {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    return remember(density.density, density.fontScale) {
        val words = measurer.measure("Agא", LibraryType.Message).size.height
        with(density) { words.toDp() } + 16.dp
    }
}

/** No upload or download going on (the progress maps are read where they are drawn, not by the screen). */
internal val NoProgress: androidx.compose.runtime.State<Map<String, Float>> = androidx.compose.runtime.mutableStateOf(emptyMap())

/** Message [id]'s upload (0 to 1), read so only a change of its own recomposes the caller. */
@Composable
private fun uploadOf(uploads: androidx.compose.runtime.State<Map<String, Float>>, id: String): Float? {
    val p by remember(uploads, id) { androidx.compose.runtime.derivedStateOf { uploads.value[id] } }
    return p
}

/** Runs [content] as a composable of its own: a part of a big screen that compiles as its own method (ART won't compile
 * a method over its instruction limit, so a giant one always runs interpreted), with its own recomposition scope. */
@Composable
internal fun Isolated(content: @Composable () -> Unit) = content()

/**
 * What a bubble does that is the chat screen's own, one instance for the chat: a video bubble's tap ([playVideo]: full
 * screen), a picture taken out of my message ([removeItem]: with its Undo), and what plays now with how far it got
 * ([playing]: read only by a row that shows it, so a clip playing builds its own row and no other).
 */
internal class BubbleCalls(
    val playVideo: (String) -> Unit,
    val removeItem: (messageId: String, itemId: String) -> Unit,
    val playing: () -> NowPlaying?,
    /** Full screen for a video already playing with sound here, going on from where it is (no new start). */
    val showFull: (String) -> Unit = playVideo,
)

/** How long their pill stays after their burst ends, so a video right after grows out of it. */
private const val THEIR_HOLD_MS = 1_000L

/** Their video in a joined pill, held over the moment after their push ends: whose, and their hands-free start. */

/**
 * [now] with whoever just went kept for [THEIR_HOLD_MS] as they were: a member whose voice turns into video (a slide up:
 * one burst ends, the next starts) stays one item whose pill grows into the box, as one to one.
 */
@Composable
private fun heldTalkers(chat: String, now: List<GroupTalker>): List<GroupTalker> {
    val seen = remember(chat) { LinkedHashMap<String, GroupTalker>() }
    var held by remember(chat) { mutableStateOf<Map<String, GroupTalker>>(emptyMap()) }
    val keys = now.map { it.key }.toSet()
    LaunchedEffect(keys) {
        held = held.filterKeys { it !in keys } + seen.filterKeys { it !in keys }
        seen.keys.retainAll(keys)
        if (held.isEmpty()) return@LaunchedEffect
        delay(THEIR_HOLD_MS)
        held = emptyMap()
    }
    now.forEach { seen[it.key] = it }
    return now + held.values.filter { it.key !in keys }
}

/** The log's tag for what the chat's Push button does and what this phone then sends. */
private const val CHAT_TALK = "ChatTalk"


/**
 * A live draft growing a line (2026-11-26, hen: smooth, the bubble's bottom anchored by the list): only its height eases
 * (160 ms), the text laid out at once at its full width and kept at the top, so the lines already there stay in view and
 * ride up with the bubble's top while the new line is revealed under them. (Kept at the bottom, the first line was hidden
 * for three frames at every wrap: hen's recording at 58.2 s, only "onto" in the bubble.) A line fewer: the same, back.
 * The width is never eased or clipped (easing it cut a Hebrew first letter as each new one came).
 */
@Composable
private fun Modifier.smoothHeight(): Modifier {
    val height = remember { androidx.compose.animation.core.Animatable(-1f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var target by remember { androidx.compose.runtime.mutableFloatStateOf(-1f) }
    LaunchedEffect(target) {
        if (target < 0f) return@LaunchedEffect
        if (height.value < 0f) height.snapTo(target) else height.animateTo(target, androidx.compose.animation.core.tween(160, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    return this.clipToBounds().layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
        val full = placeable.height.toFloat()
        if (full != target) scope.launch { target = full }
        val shown = (if (height.value < 0f) full else height.value).toInt().coerceAtLeast(0)
        layout(placeable.width, shown) { placeable.place(0, 0) }
    }
}

/**
 * Grows in from no height to its own, once, over 200 ms (the item's fade in): its content measured at once and kept at the
 * bottom, so in the upside-down list the messages above slide up with it. Its width is never eased.
 */
@Composable
private fun Modifier.growIn(grow: Boolean = true, ms: Int = 200): Modifier {
    val shown = remember { androidx.compose.animation.core.Animatable(if (grow) 0f else 1f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, androidx.compose.animation.core.tween(ms, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    return this.clipToBounds().layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val h = (placeable.height * shown.value).toInt()
        layout(placeable.width, h) { placeable.place(0, h - placeable.height) }
    }
}

/**
 * A row as see-through as the chat is while it opens over another screen. With the chat whole (as it is in a scroll)
 * the row has no layer of its own at all (2026-11-29, hen: "the scroll is still janky"): a layer per row was one more
 * thing made as each row came on screen and one more drawn every frame, for an alpha of 1.
 */
private fun Modifier.seeThrough(alpha: Float): Modifier = if (alpha >= 1f) this else graphicsLayer { this.alpha = alpha }

/** Fades in once, as it comes (a new bubble of mine: its item doesn't fade as a whole, see the list). */
@Composable
private fun Modifier.fadeIn(): Modifier {
    val shown = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, androidx.compose.animation.core.tween(200, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    return graphicsLayer { alpha = shown.value }
}

/** How long a draft stays after its end, waiting for the message it became (it lands in the draft's place). */
private const val DRAFT_HOLD_MS = 1_500L

/** The chat header's height under the status bar, and its face (2026-11-25, hen: slimmer; the live row rests below it). */
// 56 dp since its faces grew (2026-12-15, hen).
private val HEADER_HEIGHT = 56.dp

/**
 * [ring]: 2 a whole teal ring (on this chat's screen), 1 a dashed one (in its talk room), 0 none. From one to another
 * the ring itself moves (2026-11-26, hen: "a continuous animation, not a crossfade"): dashes grow out of nothing, and
 * close into the whole ring ([morphRing], the line my bubble's outline is drawn with).
 */
@Composable
internal fun Modifier.faceRing(ring: Int): Modifier = morphRing(ring, LibraryColors.TheirLine)

/**
 * The header's own edge (2026-11-25, hen chose "A · Hairline"; 2026-11-26, hen: only while messages are scrolled under
 * it): one 1-px line in the palette's outline variant at the top of the list, under the header, fading in and out over
 * 200 ms. At the chat's oldest end there is no line.
 */
@Composable
private fun HeaderHairline(shown: () -> Boolean) {
    val line = androidx.compose.material3.MaterialTheme.colorScheme.outlineVariant
    val a = fadeWith(shown)
    Box(Modifier.fillMaxWidth().height(with(androidx.compose.ui.platform.LocalDensity.current) { 1.toDp() }).drawBehind { drawRect(line.copy(alpha = line.alpha * a.value)) })
}

/** 0 to 1 over 200 ms as [shown] (a scroll position) turns, read only in an effect and in draw: nothing recomposes. */
@Composable
private fun fadeWith(shown: () -> Boolean): androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D> {
    val a = remember { androidx.compose.animation.core.Animatable(if (androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation(shown)) 1f else 0f) }
    val now by androidx.compose.runtime.rememberUpdatedState(shown)
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { now() }.collectLatest { a.animateTo(if (it) 1f else 0f, androidx.compose.animation.core.tween(200)) }
    }
    return a
}

/** The day of the topmost message on screen, floating under the header when it isn't today (2026-11-24, hen). Its own
 * composable: as the scroll changes the day, only this is rebuilt. */
@Composable
private fun DayPill(
    list: androidx.compose.foundation.lazy.LazyListState, rows: ChatRows, modifier: Modifier,
    /**
     * A live pill (or box, or a row of them) is at the top of the chat (2026-11-30, hen: "the day pill is on top of the
     * chat pill, it shouldn't. The chat pill should move down and the day pill enter, with one move, also on exit"):
     * the chip is hidden then. As the chat starts scrolling, the pills slide down by the chip's height and a gap and
     * the chip comes in above them, one move ([room]'s progress drives both); [DAY_OVER_PILL_MS] after the scrolling
     * stops, the chip leaves and the pills slide back up, the same move backwards. Read here, so a scroll starting or
     * stopping rebuilds only this.
     */
    liveOnTop: androidx.compose.runtime.State<Boolean>,
    room: DayRoom,
) {
    val live = liveOnTop.value
    val scrolling = list.isScrollInProgress
    var overPill by remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(scrolling) {
        if (scrolling) overPill = true
        else {
            delay(DAY_OVER_PILL_MS)
            overPill = false
        }
    }
    val topDay by androidx.compose.runtime.remember(rows) {
        androidx.compose.runtime.derivedStateOf {
            // The topmost row's day: its day's divider is the first one above it (further on in the rows).
            val top = list.layoutInfo.visibleItemsInfo.lastOrNull()?.key as? String ?: return@derivedStateOf null
            var at = rows.index[top] ?: return@derivedStateOf null
            while (at < rows.rows.size) {
                (rows.rows[at] as? ChatRow.Day)?.let { return@derivedStateOf it.day }
                at++
            }
            null
        }
    }
    val shownDay = topDay?.takeIf { it != dayOf(System.currentTimeMillis()) }
    // Room is made only for a chip that shows (today's messages at the top show none). animateTo from wherever it is:
    // scrolling again while the chip leaves turns it back from there.
    val open = live && overPill && shownDay != null
    LaunchedEffect(open) { room.progress.animateTo(if (open) 1f else 0f, tween(DAY_ROOM_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    DayPillIn(
        shownDay,
        modifier.onSizeChanged { if (it.height > 0) room.chipPx = it.height }.graphicsLayer {
            // With nothing live, the chip as it always was.
            if (live) {
                val p = room.progress.value
                alpha = p
                translationY = -(1f - p) * DAY_ROOM_SLIDE.toPx()
            }
        },
    )
}

/** How long the day chip stays over a live pill after the chat stops scrolling (2026-11-30, hen: 1 second). */
private const val DAY_OVER_PILL_MS = 1_000L

/** The chip's and the pills' one move, in and out (2026-11-30, hen). */
private const val DAY_ROOM_MS = 300

/** How far above its place the chip starts as it comes in (it fades in as it moves down with the pills). */
private val DAY_ROOM_SLIDE = 12.dp

/** Between the chip's bottom and the pills' top once they moved down (the chip sits 6 dp below the header, the pills 8). */
private val DAY_ROOM_GAP = 4.dp

/**
 * The day chip's room above the live pills (2026-11-30, hen): one progress, 0 (no room, the chip hidden) to 1 (the
 * pills moved down by the chip's height and a gap, the chip in above them), read by the chip and by the pills' layer.
 */
@androidx.compose.runtime.Stable
private class DayRoom {
    val progress = androidx.compose.animation.core.Animatable(0f)
    /** The chip's last measured height (it keeps it while hidden). */
    var chipPx by androidx.compose.runtime.mutableIntStateOf(0)

    fun dropPx(density: androidx.compose.ui.unit.Density): Float {
        val p = progress.value
        return if (p == 0f || chipPx == 0) 0f else p * (chipPx + with(density) { DAY_ROOM_GAP.toPx() })
    }
}

@Composable
private fun DayPillIn(shownDay: Long?, modifier: Modifier) {
    androidx.compose.animation.AnimatedVisibility(
        shownDay != null,
        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)),
        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)),
        modifier = modifier,
    ) {
        var last by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
        if (shownDay != null) last = shownDay
        androidx.compose.animation.Crossfade(last, animationSpec = androidx.compose.animation.core.tween(200), label = "day") { d ->
            Text(
                dayLabel(d), color = LibraryColors.OnBackground, style = LibraryType.Small,
                modifier = Modifier.shadow(3.dp, androidx.compose.foundation.shape.CircleShape)
                    .background(LibraryColors.Raised, androidx.compose.foundation.shape.CircleShape)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
    }
}

/** The round ⌄ shown when scrolled up more than a screen (or something came in), with how many came. Its own composable:
 * the scroll is read here only. */
@Composable
private fun ScrollDownButton(
    list: androidx.compose.foundation.lazy.LazyListState,
    rows: androidx.compose.runtime.State<ChatRows>,
    unseen: Boolean,
    unseenCount: Int,
    modifier: Modifier,
    onClick: (next: Int?) -> Unit,
) {
    val farUp by androidx.compose.runtime.remember {
        androidx.compose.runtime.derivedStateOf { list.firstVisibleItemIndex > list.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1) }
    }
    // The next unread line below the screen, and how many were unread in the runs down there.
    val next by androidx.compose.runtime.remember { androidx.compose.runtime.derivedStateOf { rows.value.nextUnread(list.firstVisibleItemIndex)?.first } }
    val below by androidx.compose.runtime.remember { androidx.compose.runtime.derivedStateOf { rows.value.unreadBelow(list.firstVisibleItemIndex) } }
    androidx.compose.animation.AnimatedVisibility(
        farUp || unseen || next != null,
        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)) + androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(180), initialScale = 0.7f),
        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150)) + androidx.compose.animation.scaleOut(androidx.compose.animation.core.tween(150), targetScale = 0.7f),
        modifier = modifier,
    ) {
        val label = if (next != null) stringResource(R.string.chat_next_unread) else stringResource(R.string.chat_new_message)
        val count = unseenCount + below
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box {
                Box(
                    Modifier.size(44.dp).shadow(6.dp, androidx.compose.foundation.shape.CircleShape)
                        .background(LibraryColors.Raised, androidx.compose.foundation.shape.CircleShape)
                        .clickable(role = Role.Button, onClickLabel = label) { onClick(next) }
                        .testTag("scroll-down"),
                    contentAlignment = Alignment.Center,
                ) { Icon(LibraryIcons.ChevronDown, label, tint = LibraryColors.OnBackground) }
                if (count > 0) {
                    Text(
                        count.toString(), color = Color.White, style = LibraryType.Tiny,
                        modifier = Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp)
                            .background(com.chencohen.ptt.ui.style.Pink, androidx.compose.foundation.shape.CircleShape)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            // Beside it while it goes to unread first: "Next unread", a tap on it the same.
            androidx.compose.animation.AnimatedVisibility(next != null) {
                Text(
                    stringResource(R.string.chat_next_unread), color = LibraryColors.Accent, style = LibraryType.Small,
                    modifier = Modifier.padding(start = 8.dp).shadow(3.dp, androidx.compose.foundation.shape.CircleShape)
                        .background(LibraryColors.Raised, androidx.compose.foundation.shape.CircleShape)
                        .clickable(role = Role.Button) { onClick(next) }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

/**
 * The line over the first of a run that was unread as the chat opened (2026-12-07, hen; ChatRow.UnreadLine): how many,
 * in the accent across the chat's width.
 */
@Composable
private fun UnreadLineRow(row: ChatRow.UnreadLine, modifier: Modifier) {
    val words = if (row.replies) pluralStringResource(R.plurals.chat_unread_replies, row.count, row.count)
    else pluralStringResource(R.plurals.chat_unread_messages, row.count, row.count)
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(1.dp).background(LibraryColors.Accent.copy(alpha = 0.6f)))
        Text(words, color = LibraryColors.Accent, style = LibraryType.Small.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), modifier = Modifier.padding(horizontal = 10.dp))
        Box(Modifier.weight(1f).height(1.dp).background(LibraryColors.Accent.copy(alpha = 0.6f)))
    }
}

/**
 * "Avi wrote from here" (2026-12-07, hen: the mock's B; ChatRow.WroteFrom): a dotted line, the words, and each writer's
 * face dashed, as a face is under what their phone has. Over the oldest message they hadn't seen as they wrote one
 * further down, after a server or a phone was offline.
 */
@Composable
private fun WroteFromRow(row: ChatRow.WroteFrom, name: (String) -> String, modifier: Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val others = row.writers.filter { it.isNotEmpty() }
    val names = others.joinToString(", ") { name(it) }
    val words = when {
        others.isEmpty() -> stringResource(R.string.chat_wrote_from_here_you)
        others.size < row.writers.size -> stringResource(R.string.chat_wrote_from_here_with_me, names)
        else -> com.chencohen.ptt.Gendered.stringFor(context, R.string.chat_wrote_from_here, others, names)
    }
    val line = LibraryColors.Muted.copy(alpha = 0.7f)
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.weight(1f).height(2.dp).drawBehind {
                val dot = 1.5.dp.toPx()
                drawLine(
                    line, androidx.compose.ui.geometry.Offset(0f, size.height / 2f), androidx.compose.ui.geometry.Offset(size.width, size.height / 2f),
                    strokeWidth = dot, cap = androidx.compose.ui.graphics.StrokeCap.Round,
                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(0.01f, dot * 2.5f)),
                )
            },
        )
        Text(words, color = LibraryColors.Muted, style = LibraryType.Tiny, maxLines = 1, modifier = Modifier.padding(horizontal = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(MARK_SPACE)) {
            row.writers.forEach { who -> MemberHue(who.ifEmpty { null }) { MarkPicture(who, read = false) } }
        }
    }
}

/**
 * How far up from the list's end (it is upside down) an unread line is put, as a scroll offset: near the top, under
 * the header, so the run below it fills the screen and a little of what came before shows over it.
 */
internal fun androidx.compose.foundation.lazy.LazyListState.unreadLineRoom(density: androidx.compose.ui.unit.Density): Int {
    val info = layoutInfo
    // Under the call at the top too, when it shows (its room is the list's top padding: afterContentPadding, reversed).
    val room = info.viewportSize.height - info.beforeContentPadding - info.afterContentPadding - with(density) { (UNREAD_LINE_HEIGHT + UNREAD_LINE_TOP).roundToPx() }
    return room.coerceAtLeast(0)
}

private val UNREAD_LINE_HEIGHT = 32.dp
private val UNREAD_LINE_TOP = 96.dp

// Bigger faces (2026-12-15, hen: "the faces in header ... will be bigger"): 44 dp, it was 32, so the header is 56 dp.
private val HEADER_FACE = 44.dp
private val GROUP_PICTURE = 40.dp

@Composable
private fun Header(user: String, contact: Contact?, header: ConversationHeader, actions: ConversationActions, canTalk: Boolean, here: Boolean = false, thread: (() -> Unit)? = null, threadSubtitle: String? = null) {
    // Their face's ring (2026-11-25, hen: "ring only, no new words"): solid while they're on this chat's screen, dashed
    // while they're in its talk room (ready to hear) without it on screen, none otherwise.
    val context = androidx.compose.ui.platform.LocalContext.current
    val live by remember { com.chencohen.ptt.liveState(context) }.collectAsState()
    val inRoom = live.room == user && user in live.present
    val ring = when {
        here -> 2
        inRoom -> 1
        else -> 0
    }
    // Slim (2026-11-25, hen: "shrink the header height"): 48 dp under the status bar, the touch targets still 48 dp.
    Row(Modifier.fillMaxWidth().height(HEADER_HEIGHT).padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(48.dp).clickable(role = Role.Button, onClick = thread ?: actions.back),
            contentAlignment = Alignment.Center,
        ) { Icon(LibraryIcons.Back, stringResource(R.string.library_back), tint = LibraryColors.OnBackground) }
        Row(
            Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button, onClick = actions.openContact),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(HEADER_FACE + 8.dp).faceRing(ring), contentAlignment = Alignment.Center) {
                com.chencohen.ptt.ui.talk.HearFace(user, HEADER_FACE) {
                    // Home or driving on her face (2026-12-05, hen: "like on phone or silent"), bottom left: the
                    // can't-hear badge keeps bottom right, so both can show.
                    Box(Modifier.size(HEADER_FACE)) {
                        Avatar(user, HEADER_FACE)
                        com.chencohen.ptt.ui.talk.StatusFaceBadge(com.chencohen.ptt.ui.talk.LocalPeerStatus.current(user), (HEADER_FACE * 0.42f).coerceIn(12.dp, 22.dp), Modifier.align(androidx.compose.ui.AbsoluteAlignment.BottomLeft))
                    }
                }
            }
            Column(Modifier.padding(start = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(contact?.name ?: user, color = LibraryColors.OnBackground, style = LibraryType.RowTitle)
                    // A shield only while their safety number isn't verified (2026-11-26, hen); a tap opens it.
                    if (contact != null && contact.paired && !contact.verified) {
                        Box(
                            Modifier.size(32.dp).clip(androidx.compose.foundation.shape.CircleShape).clickable(role = Role.Button, onClick = actions.openSafetyNumber),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(LibraryIcons.Shield, stringResource(R.string.contact_safety_unverified), tint = LibraryColors.Warning, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                // No general "online" or "last seen" (2026-11-24, hen: "useless"): whether they are in this chat shows
                // at its end, their face with a ring (ReaderCircle). Only typing is said here.
                if (header.typing) {
                    Text(com.chencohen.ptt.genderedString(R.string.chat_typing, user), color = LibraryColors.Accent, style = LibraryType.Caption)
                } else if (thread != null) {
                    Text(threadSubtitle ?: stringResource(R.string.chat_thread), color = LibraryColors.Muted, style = LibraryType.Caption, maxLines = 1)
                } else {
                    // Can't hear now (2026-11-25, hen): "Do Not Disturb", "Silent · hears it later", "In a call".
                    val hearNow = com.chencohen.ptt.ui.talk.hearLine(com.chencohen.ptt.ui.talk.LocalHear.current(user), com.chencohen.ptt.ui.talk.LocalDismissedUntil.current(user))
                    // Their shared battery beside it: at 10% or less (2026-11-30, hen: "show indicator in chat screen"), or
                    // always with the chat's "Show their battery in the chat header" on (2026-12-01).
                    val headerSaving = com.chencohen.ptt.ui.talk.LocalChatSaving.current?.takeIf { it.saving.savers.isNotEmpty() }
                    // Not while the line says they save it (2026-12-22): one battery there at a time.
                    val headerBattery = com.chencohen.ptt.ui.talk.LocalHeaderBattery.current(user).takeIf { headerSaving == null }
                    // Home or driving, as they share it with me (2026-12-05, hen; Status.kt): first on the line.
                    val headerStatus = com.chencohen.ptt.ui.talk.LocalPeerStatus.current(user)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.animation.AnimatedVisibility(headerStatus != null, enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) + androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(220)), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(220)) + androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(220))) {
                            val shown = remember { arrayOf<com.chencohen.ptt.messaging.PeerStatus?>(null) }
                            if (headerStatus != null) shown[0] = headerStatus
                            shown[0]?.let { com.chencohen.ptt.ui.talk.StatusLine(it) }
                        }
                        androidx.compose.animation.AnimatedVisibility(hearNow != null, enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) + androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(220)), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(220)) + androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(220))) {
                            val shown = remember { arrayOf("") }
                            if (hearNow != null) shown[0] = hearNow
                            Text(shown[0], color = LibraryColors.Muted, style = LibraryType.Caption, maxLines = 1)
                        }
                        if (headerSaving != null) com.chencohen.ptt.ui.talk.SavingLine(user, headerSaving)
                        androidx.compose.animation.AnimatedVisibility(headerBattery != null, enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) + androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(220)), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(220)) + androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(220))) {
                            val shown = remember { arrayOf<com.chencohen.ptt.messaging.PeerBattery?>(null) }
                            if (headerBattery != null) shown[0] = headerBattery
                            shown[0]?.let { com.chencohen.ptt.ui.talk.BatteryLine(it) }
                        }
                        // Their Talk volume, told as I entered (PeerVolume.kt; 2026-12-13, hen). While Whisper is on (2026-12-16,
                        // hen): what I will be heard at, the lower of theirs and my level (my level alone when theirs isn't
                        // known), in teal.
                        val theirVolume = com.chencohen.ptt.ui.talk.LocalHeaderVolume.current(user)?.percent
                        val whisperLevel = LocalChatOptions.current?.view?.takeIf { it.whisper }?.whisperLevel
                        val headerVolume = when {
                            whisperLevel != null -> com.chencohen.ptt.messaging.Whisper.heardAt(whisperLevel, theirVolume) to true
                            theirVolume != null -> theirVolume to false
                            else -> null
                        }
                        androidx.compose.animation.AnimatedVisibility(headerVolume != null, enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) + androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(220)), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(220)) + androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(220))) {
                            val shown = remember { arrayOf<Pair<Int, Boolean>?>(null) }
                            if (headerVolume != null) shown[0] = headerVolume
                            shown[0]?.let { (percent, whisper) -> com.chencohen.ptt.ui.talk.VolumeLine(percent, whisper) }
                        }
                    }
                }
            }
        }
    }
}

/** Voice call and video call, Signal's way, before Talk. */

@Composable
private fun GroupHeader(group: GroupChat, actions: ConversationActions, canTalk: Boolean, chat: String = "", here: Set<String> = emptySet(), thread: (() -> Unit)? = null, threadSubtitle: String? = null) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val live by remember { com.chencohen.ptt.liveState(context) }.collectAsState()
    val inRoom = if (live.room == chat) live.present else emptySet()
    Row(Modifier.fillMaxWidth().height(HEADER_HEIGHT).padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clickable(role = Role.Button, onClick = thread ?: actions.back), contentAlignment = Alignment.Center) {
            Icon(LibraryIcons.Back, stringResource(R.string.library_back), tint = LibraryColors.OnBackground)
        }
        Row(
            Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button, onClick = actions.openContact),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            com.chencohen.ptt.ui.groups.GroupAvatar(group.name, group.picture, GROUP_PICTURE, group.people)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(group.name, color = LibraryColors.OnBackground, style = LibraryType.RowTitle, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                // "2 of 4 can hear now" while someone can't (2026-11-25, hen), else the group's own line.
                val hearOf = com.chencohen.ptt.ui.talk.LocalHear.current
                val hears = group.members.map(hearOf)
                val cant = hears.any { com.chencohen.ptt.ui.talk.cantHearNow(it) }
                val (can, all) = com.chencohen.ptt.talk.CanHearRules.canHearCount(hears)
                // "With Sharon" while someone here is next to me (Together.kt, 2026-12-10, hen).
                val togetherHere = com.chencohen.ptt.ui.talk.LocalTogether.current
                val names = LocalMemberNames.current
                val with = group.members.filter { it in togetherHere }.map { names[it] ?: it }
                val savers = com.chencohen.ptt.ui.talk.LocalChatSaving.current?.saving?.waiting.orEmpty()
                if (thread == null && savers.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("header-saving")) {
                    com.chencohen.ptt.ui.talk.BatteryGlyph(com.chencohen.ptt.messaging.SaverRules.START, LibraryColors.Warning, 16.dp)
                    Text(stringResource(R.string.saver_group_count, savers.size, group.members.size), color = LibraryColors.Warning, style = LibraryType.Caption, maxLines = 1, modifier = Modifier.padding(start = 5.dp))
                } else Text(
                    if (thread != null) (threadSubtitle ?: stringResource(R.string.chat_thread)) else if (cant) stringResource(R.string.hear_group_count, can, all)
                    else if (with.isNotEmpty()) stringResource(R.string.together_with, with.joinToString(", ")) else group.line,
                    color = LibraryColors.Muted, style = LibraryType.Caption, maxLines = 1,
                )
            }
            MemberFaces(group.members, here, inRoom)
        }
    }
}

/**
 * The group's other members' faces in the header (2026-11-25, hen chose "B"): each with its ring (solid: on this
 * chat's screen; dashed: in its talk room; none: away), those here first, then those in the room, then the rest, each
 * group in its own steady order; as many as fit, then "+N". A change of state moves every face to its new place
 * together, in one move.
 */
@Composable
private fun MemberFaces(members: List<String>, here: Set<String>, inRoom: Set<String>) {
    if (members.isEmpty()) return
    val sorted = members.sortedBy { if (it in here) 0 else if (it in inRoom) 1 else 2 }
    val together = com.chencohen.ptt.ui.talk.LocalTogether.current
    // A little bigger, with a little room between them (2026-11-25, hen); bigger again (2026-12-15, hen): 44 dp, it was 36.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.widthIn(max = 216.dp).fillMaxHeight()) {
        val step = 52.dp
        val face = 44.dp
        val fit = ((maxWidth - 8.dp) / step).toInt().coerceAtLeast(1)
        val shown = if (sorted.size <= fit) sorted else sorted.take((fit - 1).coerceAtLeast(1))
        val more = sorted.size - shown.size
        val count = shown.size + if (more > 0) 1 else 0
        Box(Modifier.width(step * count + 4.dp).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
            shown.forEachIndexed { i, member ->
                androidx.compose.runtime.key(member) {
                    val x by androidx.compose.animation.core.animateDpAsState(step * i, androidx.compose.animation.core.tween(300), label = "face $member")
                    // Each member's face and ring in their own colour (2026-11-27, hen).
                    MemberHue(member) {
                    Box(Modifier.offset(x = x).size(face + 4.dp).faceRing(if (member in here) 2 else if (member in inRoom) 1 else 0), contentAlignment = Alignment.Center) {
                        // What they share with me in our own chat (2026-12-06, hen): home or driving bottom left, the
                        // battery at the bottom middle; the can't-hear badge keeps bottom right.
                        val inner = face - 2.dp
                        val status = com.chencohen.ptt.ui.talk.LocalFaceStatus.current(member)
                        // A member who saves theirs wears it low, whatever they share (2026-12-22).
                        val savesHere = com.chencohen.ptt.ui.talk.LocalChatSaving.current?.saving?.savers?.contains(member) == true
                        val battery = com.chencohen.ptt.ui.talk.LocalFaceBattery.current(member)
                        com.chencohen.ptt.ui.talk.HearFace(member, inner) {
                            Box(Modifier.size(inner)) {
                                Avatar(member, inner)
                                com.chencohen.ptt.ui.talk.StatusFaceBadge(status, (inner * 0.42f).coerceIn(12.dp, 22.dp), Modifier.align(androidx.compose.ui.AbsoluteAlignment.BottomLeft))
                                com.chencohen.ptt.ui.talk.BatteryBadge(battery, 11.dp, Modifier.align(Alignment.BottomCenter).offset(y = 3.dp).testTag("group-face-battery"), inked = true, saving = savesHere)
                                // Next to me (Together.kt, 2026-12-10, hen): the linked rings at the top end.
                                if (member in together) com.chencohen.ptt.ui.talk.TogetherMark((inner * 0.42f).coerceIn(12.dp, 18.dp), Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp))
                            }
                        }
                    }
                    }
                }
            }
            if (more > 0) {
                Box(Modifier.offset(x = step * shown.size).size(face + 4.dp), contentAlignment = Alignment.Center) {
                    Text("+$more", color = LibraryColors.Muted, style = LibraryType.Caption)
                }
            }
        }
    }
}

/** "14:05" today, else the date and time. */
private fun lastSeen(at: Long): String {
    val today = System.currentTimeMillis() - at < 20 * 3600_000L
    val format = if (today) DateFormat.getTimeInstance(DateFormat.SHORT) else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    return format.format(Date(at))
}

@Composable
internal fun Bubble(message: TextMessage, actions: ConversationActions, calls: BubbleCalls, live: Boolean = false, showAuthor: Boolean = false, group: Boolean = false, reach: ReadMarks.Reach? = null, liveVideo: Boolean = false, liveSince: Long? = null, compact: Boolean = false, bubbleModifier: Modifier = Modifier,
    /** Their text being edited live: its text as it stands (null: hidden), shown in place with a soft mark. */
    liveEdit: com.chencohen.ptt.messaging.LiveEdit? = null,
    /** Mine: a double tap edits it, the caret at the tapped character ([Int] the bubble's width now, in pixels). */
    startEdit: ((Int, Int) -> Unit)? = null,
    /** A double tap on it (a video burst: play it here with sound). */
    doubleTap: (() -> Unit)? = null,
    /** Selected (a long press; then a tap adds or removes it). */
    selected: Boolean = false,
    select: (() -> Unit)? = null,
    selecting: Boolean = false,
    /** Mine, in Send's slot while the draft flies into it: shown as still on its way, so what came meanwhile is seen once it lands. */
    held: Boolean = false,
    /** Where the bubble sits in its row; null: by who wrote it (mine at the end). */
    side: Alignment? = null,
    /** Its replies' line, in the bubble's darker foot under the time (given the bubble's ink). */
    foot: (@Composable (Color) -> Unit)? = null,
    /** Only as wide as the bubble itself, not its row (the floating chat's bubbles, each in a window of its own). */
    fit: Boolean = false,
    /** A long text is cut after this many lines (there too). */
    maxLines: Int = Int.MAX_VALUE,
    /** It goes on a run of one writer's bubbles from the one above, or into the one below (ChatRuns): those corners on the writer's side squared. */
    joinsAbove: Boolean = false,
    joinsBelow: Boolean = false,
    /** Tighter (the floating chat's compact drawer, 2026-12-12, hen picked B): 11 x 5 dp inside, the time closer. */
    dense: Boolean = false,
    /**
     * My draft, drawn as this message will be (MyDraft, 2026-12-21, hen): its caret where the box's is ([draftCaret];
     * null: the box isn't focused), its time faint; [draftTap] a tap on it, with the character there. [fillFloor]: its
     * faint fill, which the message it became keeps until it fills whole.
     */
    drafting: Boolean = false,
    draftCaret: Pair<Int, Int>? = null,
    draftTap: ((Int) -> Unit)? = null,
    fillFloor: Float = 0f,
    draftSend: (() -> Unit)? = null,
    /** In its Send's place where Enter sends (the app's own chat, 2026-12-22, hen): a line break at the box's caret. */
    draftNewLine: (() -> Unit)? = null,
    /** Beside my draft's bubble, past its Send or new line: the + while the keyboard is up (one bar). */
    draftAttach: (@Composable () -> Unit)? = null,
    /** My draft with nothing written yet: this, faint, in place of its words, the caret (when writing) before it. */
    draftHint: String? = null,
) {
    // A face made for someone (2026-12-07, hen; FaceGift): a card in both chats, not words.
    if (message.faceGift != 0 && !message.deleted) {
        Box(Modifier.fillMaxWidth().then(bubbleModifier), contentAlignment = Alignment.Center) {
            com.chencohen.ptt.ui.face.FaceGiftCard(message, actions.keepFaceGift, actions.openMyPicture)
        }
        return
    }
    // Shared media (2026-11-28, hen): as wide as the screen, outside a bubble.
    if (message.media != null && !message.deleted) {
        // (In the chat a picture message is rows of the list, drawn there part by part; this is it whole, where a
        // thread's page shows what it answers.)
        Box(Modifier.fillMaxWidth().bleed(12.dp).then(bubbleModifier)) {
            androidx.compose.runtime.CompositionLocalProvider(com.chencohen.ptt.ui.media.LocalTransfers provides actions.transfers, com.chencohen.ptt.ui.media.LocalClips provides actions.mediaClip, com.chencohen.ptt.ui.media.LocalEncoding provides actions.encoding) { com.chencohen.ptt.ui.media.MediaMessage(
                message, actions.mediaPreview, actions.openMedia, actions.retry,
                reach = if (message.outgoing) (if (held) ReadMarks.Reach.SENDING else reach ?: ReadMarks.Reach.RECEIVED) else null,
                progress = uploadOf(actions.uploads, message.id),
                author = if (showAuthor && !message.outgoing) message.author?.let { memberName(it) } else null,
                liveEdit = liveEdit,
            ) }
        }
        if (message.reactions.isNotEmpty()) com.chencohen.ptt.ui.face.Reactions(message.reactions, Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
        return
    }
    var bubbleWidth by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // Where the text lies in the bubble and its layout: a double tap anywhere on the bubble finds its character.
    val textPlace = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(2) }
    var textLayout by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    val retry = actions.retry
    val mine = message.outgoing
    // One of the author's faces instead of words (2026-11-24, hen): no bubble around it, and nothing to edit.
    val isFace = message.face > 0 && !message.deleted && message.clip == null && message.call == null
    @Suppress("NAME_SHADOWING") val startEdit = startEdit?.takeIf { !isFace }
    val highlight by androidx.compose.animation.animateColorAsState(if (selected) LibraryColors.Accent.copy(alpha = 0.16f) else Color.Transparent, androidx.compose.animation.core.tween(180), label = "selected")
    // Mine: how far it got is the bubble itself (2026-11-26, hen), no mark beside the time. A dashed outline until the
    // server has it (and when it failed, with the time in red), a whole outline on the server, whole green once every
    // participant's phone has it; the text is the page's on an outline and the bubble's on the green.
    val shownReach = if (mine) (if (held) ReadMarks.Reach.SENDING else reach ?: ReadMarks.Reach.RECEIVED) else null
    val look = shownReach?.let { rememberBubbleLook(it, fillFloor) }
    val reachLabel = when (shownReach) {
        ReadMarks.Reach.SENDING -> stringResource(R.string.chat_status_pending)
        ReadMarks.Reach.ON_SERVER -> stringResource(R.string.chat_status_sent)
        ReadMarks.Reach.RECEIVED -> stringResource(R.string.chat_status_delivered)
        ReadMarks.Reach.FAILED -> stringResource(R.string.chat_status_failed)
        null -> null
    }
    val shape = remember(mine, joinsAbove, joinsBelow) { bubbleShape(mine, joinsAbove, joinsBelow) }
    val timeShown = remember { androidx.compose.animation.core.Animatable(if (drafting) 0.45f else 1f) }
    // My draft has the live-typing look, as the other side sees my live typing (2026-12-21, hen: "it should looks like
    // live typing"): a light outline and a half fill in my colour, the words a little faint ([LiveBubble]'s, in mine);
    // sent, it turns into the message's own look in one move.
    val liveLook = remember { androidx.compose.animation.core.Animatable(if (drafting) 1f else 0f) }
    LaunchedEffect(drafting) { liveLook.animateTo(if (drafting) 1f else 0f, androidx.compose.animation.core.tween(MORPH_MS)) }
    LaunchedEffect(drafting) { timeShown.animateTo(if (drafting) 0.45f else 1f, androidx.compose.animation.core.tween(180)) }
    Box(
        (if (fit) Modifier else Modifier.fillMaxWidth()).background(highlight, RoundedCornerShape(10.dp))
            .then(if (selecting && select != null) Modifier.clickable(role = Role.Checkbox, onClick = select) else Modifier),
        contentAlignment = side ?: if (mine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Column(
            bubbleModifier
                .widthIn(max = bubbleMaxWidth())
                .onSizeChanged { bubbleWidth = it.width }
                .onGloballyPositioned { textPlace[0] = it }
                .then(
                    if (draftTap != null) Modifier.pointerInput(Unit) {
                        // My draft: a tap puts the box's caret at that character (its end off the words) and focuses it.
                        detectTapGestures(onTap = { at ->
                            val bubble = textPlace[0]
                            val text = textPlace[1]
                            val layout = textLayout
                            val offset = if (bubble != null && text != null && layout != null && bubble.isAttached && text.isAttached) {
                                val p = text.localPositionOf(bubble, at)
                                val inside = p.x >= 0f && p.y >= 0f && p.x <= text.size.width && p.y <= text.size.height
                                if (inside) layout.getOffsetForPosition(p) else message.body.length
                            } else message.body.length
                            draftTap(offset)
                        })
                    } else if (startEdit != null || select != null || doubleTap != null) Modifier.pointerInput(message.id, startEdit != null, selecting, doubleTap != null) {
                        // Anywhere on the bubble (2026-11-24, hen: a one-letter message is a small target): a long
                        // press selects it; a double tap on mine edits it, on the text the caret at that character,
                        // elsewhere the nearest place, its end; while selecting, a tap adds or removes it.
                        detectTapGestures(
                            onLongPress = if (select != null && !selecting) { _ -> select() } else null,
                            onTap = if (select != null && selecting) { _ -> select() } else null,
                            onDoubleTap = if (startEdit == null) doubleTap?.let { d -> { _: androidx.compose.ui.geometry.Offset -> d() } } else { at ->
                            val bubble = textPlace[0]
                            val text = textPlace[1]
                            val layout = textLayout
                            val offset = if (bubble != null && text != null && layout != null && bubble.isAttached && text.isAttached) {
                                val p = text.localPositionOf(bubble, at)
                                val inside = p.x >= 0f && p.y >= 0f && p.x <= text.size.width && p.y <= text.size.height
                                if (inside) layout.getOffsetForPosition(p) else message.body.length
                            } else message.body.length
                            startEdit(offset, bubbleWidth)
                        },
                        )
                    } else Modifier,
                )
                // Its fill, line and rounded corners are drawn at the size it has at each moment of a resize, and what is
                // in it shows inside them (2026-12-03, hen: opening a folded thread "should be not clipped, the rounded
                // corners with the borders should move"): drawn inside the easing size, they were at the final size and
                // cut by the growing box, straight-edged, and a closing one snapped small at once with a gap under it.
                .then(if (liveEdit != null) Modifier.border(1.dp, LibraryColors.Accent.copy(alpha = 0.6f), shape) else Modifier)
                .then(if (isFace) Modifier else if (look != null) Modifier.myBubble(look, squareTop = joinsAbove, squareBottom = joinsBelow, live = { liveLook.value }) else Modifier.background(LibraryColors.Theirs, shape))
                .then(if (isFace) Modifier else Modifier.clip(shape))
                .animateContentSize(androidx.compose.animation.core.tween(MORPH_MS))
                .then(if (reachLabel != null) Modifier.semantics { stateDescription = reachLabel } else Modifier)
                .then(if (message.status == MessageStatus.FAILED) Modifier.clickable(role = Role.Button) { retry(message.id) } else Modifier)
                .padding(horizontal = if (dense) 11.dp else 14.dp, vertical = if (dense) 5.dp else 8.dp),
        ) {
          com.chencohen.ptt.ui.style.MineInk(if (look != null && !isFace) look.ink() else LibraryColors.OnMine) {
            if (showAuthor && !mine && message.author != null) {
                Text(memberName(message.author!!), color = if (LocalMemberHues.current.isEmpty()) LibraryColors.Accent else LibraryColors.OnTheirs, style = LibraryType.Small, modifier = Modifier.padding(bottom = 2.dp))
            }
            if (message.deleted) {
                // Deleted by its author: only a faint mark is left.
                Text(
                    stringResource(R.string.chat_deleted), color = LibraryColors.Muted.copy(alpha = 0.8f),
                    style = LibraryType.Small.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic),
                )
            } else if (message.call != null) {
                com.chencohen.ptt.ui.calls.CallEntryContent(message, onInverse = mine, share = actions.shareCall, playKept = actions.playKept) { actions.call(message.call!!.video) }
            } else if (message.clip?.video == true) {
                // Live, then the video it leaves (first picture, length), in the same place.
                androidx.compose.animation.AnimatedContent(
                    liveVideo,
                    transitionSpec = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)).togetherWith(androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180))) },
                    label = "live video",
                ) { isLive ->
                    if (isLive) {
                        // Playing with sound here: a tap opens it full screen.
                        Box(Modifier.clickable(role = Role.Button) { calls.playVideo(message.id) }) { LiveVideoBubble(mine, liveSince ?: message.at, framed = false) }
                    } else {
                        VideoClipContent(message, live, onInverse = mine, play = calls.playVideo, save = actions.saveClip, compact = compact, playHere = actions.playClip, player = if (compact) null else VideoPlayer(calls.playing(), actions.playClipFrom, actions.stopClip, calls.showFull))
                    }
                }
            } else if (message.clip != null) {
                // What plays is read here, by a clip's row alone.
                ClipContent(message, calls.playing(), live, actions.playClip, actions.stopClip, onInverse = mine, save = actions.saveClip)
            } else if (isFace) {
                val author = if (mine) "" else message.author ?: message.user
                com.chencohen.ptt.ui.face.FaceSticker(author, message.face - 1, message.body)
            } else {
                if (liveEdit != null) Text(stringResource(R.string.chat_editing), color = LibraryColors.Accent, style = LibraryType.Small, modifier = Modifier.padding(bottom = 2.dp))
                val hintShown = drafting && message.body.isEmpty() && draftHint != null
                Text(
                    if (hintShown) draftHint!! else liveEdit?.text ?: message.body,
                    color = (if (mine) LibraryColors.OnMine else LibraryColors.OnTheirs).let { if (hintShown) it.copy(alpha = 0.45f) else it.copy(alpha = it.alpha * (1f - 0.25f * liveLook.value)) },
                    style = LibraryType.Message,
                    onTextLayout = { textLayout = it },
                    maxLines = maxLines, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.onGloballyPositioned { textPlace[1] = it }
                        .then(if (liveEdit?.text != null && liveEdit.selEnd >= 0) Modifier.liveCaret(textLayout, liveEdit.selStart, liveEdit.selEnd) else Modifier)
                        .then(if (drafting && draftCaret != null) (if (hintShown) Modifier.liveCaret(textLayout, 0, 0, LibraryColors.Writing) else Modifier.liveCaret(textLayout, draftCaret.first.coerceIn(0, message.body.length), draftCaret.second.coerceIn(0, message.body.length), LibraryColors.Writing)).testTag("my-draft-caret") else Modifier),
                )
                // A push sent as words (2026-12-10, hen picked B): the voice chip that plays it, under the words.
                message.voice?.let { v ->
                    com.chencohen.ptt.ui.talk.VoiceChip(v, calls.playing(), actions.playClip, actions.stopClip, if (mine) LibraryColors.OnMine.copy(alpha = 0.75f) else LibraryColors.OnTheirsMuted)
                }
            }
            // What became of my push at each listener (2026-11-25, hen): "Saved: Do Not Disturb", "URGENT ✓ Heard…".
            if (mine && !message.deleted) message.clip?.let { c ->
                com.chencohen.ptt.ui.talk.HeardLabels(c, com.chencohen.ptt.messaging.Group.idOf(message.user) != null, { it }, onInverse = true)
            }
            // 🌙 or 🔔 by the time when it was sent quietly or urgent (2026-12-01, hen), 🔉 by a whisper (2026-12-16), on both sides.
            // Sent late (2026-12-07, hen: the mock's A, then "use same color and size"): "10:06 · arrived 10:40", as the time is.
            val late = message.lateAt
            val time = com.chencohen.ptt.messaging.ChatTones.stampOf(message, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(message.shownAt))) +
                (late?.let { " · " + stringResource(R.string.chat_arrived_at, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it))) } ?: "")
            // The time, and for mine how far it got: no "read" mark (their circle says it). (On the compact line it is beside the words.)
            Row(Modifier.align(Alignment.End).padding(top = if (dense) 0.dp else 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (message.editedAt != null) {
                    Text(stringResource(R.string.chat_edited), color = if (mine) LibraryColors.OnMineMuted else LibraryColors.OnTheirsMuted, style = LibraryType.Tiny, modifier = Modifier.padding(end = 4.dp))
                }
                Text(
                    time,
                    color = when {
                        message.status == MessageStatus.FAILED && mine -> LibraryColors.Warning
                        mine -> LibraryColors.OnMineMuted
                        // In a group too, as mine (2026-12-07, hen: "it should look as my time messages"; it was the
                        // name's colour while the name was over it, since replaced by the writer's face).
                        else -> LibraryColors.OnTheirsMuted
                    },
                    style = LibraryType.Tiny,
                    // My draft's: the time it would have now, faint, in the very place the message's will be.
                    modifier = Modifier.graphicsLayer { alpha = timeShown.value },
                )
            }
            foot?.invoke(if (mine) LibraryColors.OnMine else LibraryColors.OnTheirs)
            if (message.reactions.isNotEmpty() && !message.deleted) {
                com.chencohen.ptt.ui.face.Reactions(message.reactions, Modifier.align(if (mine) Alignment.Start else Alignment.End).padding(top = 2.dp))
            }
          }
        }
        // My draft's Send, outside its bubble on my side's far edge, at its foot (MyDraft): the bubble keeps the message's
        // size. In the app's own chat Enter sends and a new-line button is there instead (2026-12-22, hen).
        if (draftSend != null) {
            val sendLabel = stringResource(R.string.chat_send)
            val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 6.dp.roundToPx() }
            Box(
                Modifier.align(if (mine) Alignment.BottomEnd else Alignment.BottomStart)
                    .offset { androidx.compose.ui.unit.IntOffset(-(bubbleWidth + gap), 0) }
                    .size(32.dp).background(LibraryColors.Writing, androidx.compose.foundation.shape.CircleShape)
                    .testTag("my-draft-send")
                    .clickable(role = Role.Button, onClickLabel = sendLabel, onClick = draftSend),
                contentAlignment = Alignment.Center,
            ) { Icon(LibraryIcons.ArrowUp, sendLabel, tint = Color.White, modifier = Modifier.size(16.dp)) }
        }
        if (draftNewLine != null) {
            val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 6.dp.roundToPx() }
            Box(
                Modifier.align(if (mine) Alignment.BottomEnd else Alignment.BottomStart)
                    .offset { androidx.compose.ui.unit.IntOffset(-(bubbleWidth + gap), 0) },
            ) {
                // The options button, which shows the chat's tone, is away with the bar while the keyboard is up: the tone's
                // badge is here.
                NewLineButton(
                    32.dp, 20.dp, Modifier.testTag("my-draft-newline"),
                    tone = com.chencohen.ptt.messaging.ChatTones.forText(LocalChatOptions.current?.view?.tone ?: com.chencohen.ptt.messaging.Tone.NORMAL),
                    onClick = draftNewLine,
                )
            }
        }
        if (draftAttach != null) {
            val step = with(androidx.compose.ui.platform.LocalDensity.current) { 6.dp.roundToPx() + (if (draftSend != null || draftNewLine != null) 38.dp.roundToPx() else 0) }
            Box(
                Modifier.align(if (mine) Alignment.BottomEnd else Alignment.BottomStart)
                    .offset { androidx.compose.ui.unit.IntOffset(-(bubbleWidth + step), 0) },
            ) { draftAttach() }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, color = LibraryColors.Muted, style = LibraryType.Caption, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(16.dp))
}


/** What their live item shows: their draft, or the message the draft became; [time] as ChatRows wrote it. */
internal sealed interface LiveLine {
    data class Draft(val who: String?, val text: String, val caret: Pair<Int, Int>?, val time: String, val voiceMs: Long = -1) : LiveLine
    data class Message(val message: TextMessage, val who: String?, val lastDraft: String?, val time: String) : LiveLine
}

/**
 * Their draft written live, laid out as the message it becomes (2026-11-30, hen picked option A: no "Writing…"): in a
 * group their name on top, their text with their caret blinking where it is (at the end when not said), and under it
 * the time as a message's, the clock's now (ChatRows moves it on as the minute turns). Outlined in their colour with a
 * faint fill; with no letters yet only the caret and the time, a one-word message's size. On send the caret goes and
 * the fill turns solid in one move ([MORPH_MS]); the text and the time stay where they are (only the time's digits
 * change if the minute did).
 */
@Composable
private fun LiveBubble(line: LiveLine, group: Boolean, named: Boolean = true, joinsAbove: Boolean = false, joinsBelow: Boolean = false) {
    val message = (line as? LiveLine.Message)?.message
    val settled = remember { androidx.compose.animation.core.Animatable(if (message != null) 1f else 0f) }
    LaunchedEffect(message != null) { settled.animateTo(if (message != null) 1f else 0f, androidx.compose.animation.core.tween(MORPH_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    val s = settled.value
    val who = (line as? LiveLine.Draft)?.who ?: (line as? LiveLine.Message)?.who
    val text = message?.body ?: (line as? LiveLine.Draft)?.text.orEmpty()
    val time = (line as? LiveLine.Draft)?.time ?: (line as LiveLine.Message).time
    val shape = bubbleShape(mine = false, joinsAbove = joinsAbove, joinsBelow = joinsBelow)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        Column(
            // Their writing follows the text at once; only the turn into the message eases its size (a message that
            // differs from the last draft).
            Modifier.widthIn(max = bubbleMaxWidth())
                .then(if (message != null) Modifier.animateContentSize(androidx.compose.animation.core.tween(MORPH_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing)) else Modifier)
                .border(1.dp, LibraryColors.TheirLine.copy(alpha = 0.5f * (1f - s)), shape)
                .background(LibraryColors.Theirs.copy(alpha = 0.5f + 0.5f * s), shape)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            // In a thread's page, a group's author's name on top, as on their replies: the same line before and after.
            // (In the chat the face beside the run's first bubble says who: WriterColumn.)
            if (who != null && named) {
                Text(memberName(who), color = if (LocalMemberHues.current.isEmpty()) LibraryColors.Accent else LibraryColors.OnTheirs, style = LibraryType.Small, modifier = Modifier.padding(bottom = 2.dp))
            }
            // While they write: the text itself, nothing around it that measures, eases or clips (2026-11-24, hen: the
            // first Hebrew letter flashed at the edge on every keystroke). Their caret where it is, or, not said (or the
            // draft ended and waits for its message), at the end: always drawn over the text, never a character in it
            // (2026-11-26, hen's recording at 23.35 s: a bar added at the draft's end pushed a full line's last word onto
            // a second line as the message landed). Then the message: if it differs from the last draft, it crossfades.
            if (message == null) {
                LiveWords(text, (line as LiveLine.Draft).caret, s, voice = line.voiceMs >= 0)
            } else {
                val differs = message.body != (line as LiveLine.Message).lastDraft
                androidx.compose.animation.AnimatedContent(
                    differs to text,
                    contentKey = { it.first },
                    // Its size follows the text at once, never eased and never clipped (2026-11-24, hen).
                    transitionSpec = {
                        androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)).togetherWith(androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)))
                            .using(androidx.compose.animation.SizeTransform(clip = false) { _, _ -> androidx.compose.animation.core.snap() })
                    },
                    label = "draft text",
                ) { (_, t) ->
                    Text(t, color = LibraryColors.OnTheirs.copy(alpha = 0.75f + 0.25f * s), style = LibraryType.Message)
                }
            }
            // Their push said as words (2026-12-10, hen picked B, "just like typing"): while they hold, the seconds in
            // teal by the time; once it lands, the voice chip that plays it.
            val voiceMs = (line as? LiveLine.Draft)?.voiceMs ?: -1L
            val voice = message?.voice
            if (voice != null) {
                val play = LocalVoicePlay.current
                Box(Modifier.align(Alignment.End).padding(top = 2.dp)) {
                    com.chencohen.ptt.ui.talk.VoiceChip(voice, play?.playing?.invoke(), { play?.play?.invoke(it) }, { play?.stop?.invoke() }, LibraryColors.OnTheirsMuted)
                }
            }
            if (voiceMs >= 0) {
                Row(Modifier.align(Alignment.End).padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(com.chencohen.ptt.ui.talk.clipLength(voiceMs), color = LibraryColors.Accent, style = LibraryType.Tiny, maxLines = 1)
                    Text(" · $time", color = if (group) LibraryColors.OnTheirs else LibraryColors.OnTheirsMuted, style = LibraryType.Tiny, maxLines = 1)
                }
            } else {
                LiveTime(time, group)
            }
        }
    }
}

/** A voice chip's play, the chat's own: what plays now, and playing or stopping a push. */
internal class VoicePlay(val playing: () -> NowPlaying?, val play: (String) -> Unit, val stop: () -> Unit)

internal val LocalVoicePlay = androidx.compose.runtime.staticCompositionLocalOf<VoicePlay?> { null }

/**
 * Their words as they write them, in a live bubble (a draft, or the caption of pictures they sent first: 2026-11-30,
 * hen: "exactly the same as live-typing a message"): the text itself, nothing around it that measures, eases or clips,
 * and their [caret] where it is, else at the end, drawn over the text. [settled]: 0 while it is written, 1 once sent.
 */
@Composable
internal fun LiveWords(text: String, caret: Pair<Int, Int>?, settled: Float, voice: Boolean = false) {
    val caretNow = caret?.takeIf { it.second >= 0 } ?: (text.length to text.length)
    var layout by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    Text(
        text,
        color = LibraryColors.OnTheirs.copy(alpha = 0.75f + 0.25f * settled), style = LibraryType.Message,
        onTextLayout = { layout = it },
        modifier = Modifier.smoothHeight().then(
            if (voice) Modifier.voiceCaret(layout, caretNow.second) else Modifier.liveCaret(layout, caretNow.first, caretNow.second, LibraryColors.TheirLine.copy(alpha = 0.7f)),
        ),
    )
}

/**
 * Words said into Push, live (2026-12-10, hen picked B): a small teal mic where the caret is, breathing instead of
 * blinking, so the words read as voice. At the line's start side in Hebrew as the caret is.
 */
@Composable
internal fun Modifier.voiceCaret(layout: androidx.compose.ui.text.TextLayoutResult?, end: Int): Modifier {
    val mic = androidx.compose.ui.graphics.vector.rememberVectorPainter(LibraryIcons.Mic)
    val breath by androidx.compose.animation.core.rememberInfiniteTransition(label = "voice caret").animateFloat(
        1f, 0.45f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween<Float>(700), androidx.compose.animation.core.RepeatMode.Reverse), label = "breath",
    )
    val accent = LibraryColors.Accent
    if (layout == null) return this
    val at = end.coerceIn(0, layout.layoutInput.text.length)
    val rect = layout.getCursorRect(at)
    val rtl = layout.getBidiRunDirection((at - 1).coerceAtLeast(0)) == androidx.compose.ui.text.style.ResolvedTextDirection.Rtl
    return this.drawWithContent {
        drawContent()
        val size = rect.height.coerceAtMost(16.dp.toPx())
        val left = if (rtl) rect.left - size - 1.dp.toPx() else rect.left + 1.dp.toPx()
        translate(left, rect.top + (rect.height - size) / 2) {
            with(mic) { draw(androidx.compose.ui.geometry.Size(size, size), alpha = breath, colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(accent)) }
        }
    }
}

/** A live bubble's time (the clock's now), from the start where and as a message's (in a group the name's colour, 2026-11-27, hen). */
@Composable
internal fun androidx.compose.foundation.layout.ColumnScope.LiveTime(time: String, group: Boolean) {
    Text(
        time,
        color = if (group) LibraryColors.OnTheirs else LibraryColors.OnTheirsMuted, style = LibraryType.Tiny, maxLines = 1,
        modifier = Modifier.align(Alignment.End).padding(top = 2.dp),
    )
}

/**
 * The list (upside down) glides to its end (2026-11-24, hen): after the new item is laid out, eased over about
 * 300 ms, landing exactly at the bottom.
 */
/** The chat rising for my next draft after a send with the keyboard up. */
internal const val NEXT_DRAFT_MS = 200

internal suspend fun androidx.compose.foundation.lazy.LazyListState.glideToEnd(ms: Int = 300) {
    androidx.compose.runtime.withFrameNanos { }
    val first = firstVisibleItemIndex
    if (first == 0 && firstVisibleItemScrollOffset == 0) return
    if (first > 1) {
        animateScrollToItem(0)
        return
    }
    // The new item sits just past the end, unmeasured: a pixel's scroll lays it out (the list is then within it, by
    // its size), and the rest glides.
    if (first == 1) scroll { scrollBy(-1f) }
    if (firstVisibleItemIndex != 0) {
        animateScrollToItem(0)
        return
    }
    val distance = firstVisibleItemScrollOffset.toFloat()
    animateScrollBy(-distance, androidx.compose.animation.core.tween(ms, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    if (firstVisibleItemIndex != 0 || firstVisibleItemScrollOffset != 0) scrollToItem(0)
}

internal const val MORPH_MS = 250

@Preview
@Composable
private fun ConversationPreview() {
    TalkTheme {
        ConversationScreen(
            "dana",
            Contact("dana", "", paired = true, verified = true, devices = 1),
            listOf(
                TextMessage("1", "dana", outgoing = false, body = "Are you coming?", at = 1_800_000_000_000),
                TextMessage("2", "dana", outgoing = true, body = "On my way", at = 1_800_000_060_000, status = MessageStatus.READ),
                TextMessage("3", "dana", outgoing = true, body = "Ten minutes", at = 1_800_000_090_000, status = MessageStatus.PENDING),
            ),
            ConversationHeader(typing = true, presence = UserPresence("dana", true, null)),
            ConversationActions(),
        )
    }
}


/** This phone's draft: what is written, whether it is open, and when typing was last told (no recomposition of the chat). */
internal class ChatDraft {
    /** When the chat opened (its first draft is just there; the next ones come in). */
    val since = System.currentTimeMillis()
    var text by mutableStateOf("")
    var editing by mutableStateOf(false)
    var lastTyping = 0L
    /** Where the draft bubble is on the screen (for the send's flight). */
    var bounds: androidx.compose.ui.geometry.Rect? = null

    /** Told the bubble's own place in the layout (the box that travels into a thread starts from it, and returns to it). */
    var onPlaced: ((androidx.compose.ui.layout.LayoutCoordinates) -> Unit)? = null

    /** How much the bubble and what stands beside it (the +) show, read as they are drawn: a reply's writing box in the chat is this bubble, away. */
    var bubbleShown: () -> Float = { 1f }
    var sideShown: () -> Float = { 1f }
    /**
     * One bar (2026-12-21, hen: "make all controls at the same bar, preferably the push button is centered"): the
     * writing pill on the buttons' row, on my bubbles' side, centred on Push ([pushCentre], px from the buttons' top;
     * [rowCentre], px from the writing line's top, its own row's middle); [pushHalf], half Push's width (with its
     * halves), so the pill ends short of it; [barFade]: how far the keyboard is away (1: closed), what stands beside
     * the pill fading with it; [facesOpen]: my faces' tray, opened from + (here or beside my draft's bubble).
     */
    var pushCentre by androidx.compose.runtime.mutableFloatStateOf(-1f)
    var rowCentre by androidx.compose.runtime.mutableFloatStateOf(-1f)
    var pushHalf by androidx.compose.runtime.mutableFloatStateOf(0f)
    var rowWidth by androidx.compose.runtime.mutableIntStateOf(0)
    var barFade by androidx.compose.runtime.mutableFloatStateOf(1f)
    var facesOpen by mutableStateOf(false)
    /** +'s tray (AttachTray), opened from + here or beside my draft's bubble; [trayTouch]: the finger that just came down is on that + (the chat's own touch leaves the tray to it). */
    var trayOpen by mutableStateOf(false)
    var trayTouch = false
    /** A Hang up is beside Push (one bar): + steps aside for it, back when the call ends (+ is beside my draft too). */
    var barHang by mutableStateOf(false)
    var buttonsAt: androidx.compose.ui.layout.LayoutCoordinates? = null
    var seatAt: androidx.compose.ui.layout.LayoutCoordinates? = null
    /**
     * My draft as a bubble at the chat's end (MyDraft; 2026-12-21, hen): this screen does it ([lifts]: the chat screen,
     * the floating chat), where the caret is, the words just sent until their message is in the chat, and a caret place
     * asked for by a tap on the bubble (the box's field takes it).
     */
    var lifts by mutableStateOf(false)
    var caret by mutableStateOf<Pair<Int, Int>?>(null)
    var sending by mutableStateOf<String?>(null)
    var caretAsk by mutableStateOf<Int?>(null)
    var focused by mutableStateOf(false)
    /** The box's Send, for my draft's bubble's own Send in the chat; its line break at the caret, for the bubble's new-line button; a tap on the bubble (the caret to that character). */
    var send: (() -> Unit)? = null
    var breakLine: (() -> Unit)? = null
    var tap: ((Int) -> Unit)? = null
    /** Just sent, still focused and nothing typed since: the box is back in the row, no new bubble until a letter comes. */
    var sentEmpty by mutableStateOf(false)
    /** My push's words now, while I hold Push here (they are the draft's, as if typed). */
    var saying by mutableStateOf<String?>(null)

    /**
     * Whether the box is up in the chat as my draft's bubble now (2026-12-21, hen: "the textbox should move from bar
     * into a new bubble when focusing"): with words in it (typed, or my push's [said]), or focused, but not just after a
     * Send (the box is back in the row then, the keyboard up, until the next letter).
     */
    fun lifted(said: String?): Boolean = lifts && (said != null || text.isNotEmpty() || (focused && !sentEmpty))

    /**
     * The travel between the box in the row and my draft's bubble in the chat (2026-12-21, hen: "it should transition
     * from the textbox to the live typing bubble"): a drawing over both moves and reshapes from one frame to the other
     * ([travel]: 0 the box's, 1 the bubble's), up as the box takes the focus (or the first letter after a Send), down
     * as it is left empty. The box and the bubble aren't drawn while it moves. [bubbleAt]: the bubble's frame in its
     * window, as the chat lays it out now; [travelTo] the one it travels from on the way down.
     */
    val travel = androidx.compose.animation.core.Animatable(1f)
    var travelling by mutableStateOf(false)
    var travelUp by mutableStateOf(true)
    var bubbleAt by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    var travelTo by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    var boxAt by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    /** Its hint ("Write a message…"), as the box shows it. */
    var hint by mutableStateOf("")
}

internal const val FLIGHT_MS = 300

/** The draft's travel between the writing row and the chat (ChatDraft.travel). */
internal const val TRAVEL_MS = 220

/**
 * One bar's pill (PinnedDraft's [bar]; 2026-12-21): if Push's place isn't measured yet, half of it is taken as this;
 * the pill keeps [BAR_PILL_GAP] from Push and is never narrower than [BAR_PILL_MIN].
 */
internal val BAR_PUSH_HALF = 66.dp
internal val BAR_PILL_GAP = 10.dp
internal val BAR_PILL_MIN = 72.dp

/**
 * Runs the draft's travel to [to] over [TRAVEL_MS], eased (LinearOutSlowIn), frame by frame: a frame that comes late
 * (the keyboard starting up, the bubble's row being made, a busy phone) counts as one frame's time, so no part of the
 * move is skipped (on the emulator a 250 ms frame took it from the start to 80% in one step).
 */
internal suspend fun travelFrames(travel: androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>, to: Float) {
    val from = travel.value
    var t = 0f
    var last = 0L
    while (t < 1f) {
        androidx.compose.runtime.withFrameNanos { now ->
            val dt = if (last == 0L) 0L else minOf(now - last, 1_000_000_000L / 60)
            last = now
            t = (t + dt / (TRAVEL_MS * 1_000_000f)).coerceAtMost(1f)
        }
        travel.snapTo(androidx.compose.ui.util.lerp(from, to, androidx.compose.animation.core.LinearOutSlowInEasing.transform(t)))
    }
}

/** Where [c] is in its window at its whole size (not cut by a row growing in round it, as its bounds are). */
internal fun wholeFrame(c: androidx.compose.ui.layout.LayoutCoordinates): androidx.compose.ui.geometry.Rect =
    androidx.compose.ui.geometry.Rect(c.positionInWindow(), androidx.compose.ui.geometry.Size(c.size.width.toFloat(), c.size.height.toFloat()))

/** Debug builds only (DebugTriggers): a chat shown as read whole by them, while they are in it (their faces under my last message). */
internal object ChatDebug {
    val pretendRead = mutableStateOf<String?>(null)
}

/**
 * How long a reply's writing box waits for the keyboard to start up before it opens on its own clock: the keyboard's
 * move is the opening's (the S25 starts it about 165 ms after the tap; a busy phone later), and nothing moves meanwhile.
 */
internal const val OPEN_KEYBOARD_WAIT_MS = 700L

/** The local day [at] falls on, as its midnight (the phone's own time zone). */
internal fun dayOf(at: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): Long {
    // The last day worked out is kept: messages come in order, so nearly every call is in it (no Calendar made).
    lastDay?.let { d -> if (d.zone == zone.id && at >= d.start && at < d.end) return d.start }
    return dayOfNew(at, zone).also { start ->
        val c = java.util.Calendar.getInstance(zone)
        c.timeInMillis = start
        c.add(java.util.Calendar.DAY_OF_MONTH, 1)
        lastDay = DayRange(zone.id, start, dayOfNew(c.timeInMillis, zone))
    }
}

private class DayRange(val zone: String, val start: Long, val end: Long)

@Volatile private var lastDay: DayRange? = null

private fun dayOfNew(at: Long, zone: java.util.TimeZone): Long {
    val c = java.util.Calendar.getInstance(zone)
    c.timeInMillis = at
    c.set(java.util.Calendar.HOUR_OF_DAY, 0)
    c.set(java.util.Calendar.MINUTE, 0)
    c.set(java.util.Calendar.SECOND, 0)
    c.set(java.util.Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

/** How far back [day] is: 0 today, 1 yesterday (calendar days, the phone's time zone). */
internal fun daysAgo(day: Long, now: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): Int {
    val a = java.util.Calendar.getInstance(zone).apply { timeInMillis = day }
    val b = java.util.Calendar.getInstance(zone).apply { timeInMillis = dayOf(now, zone) }
    var n = 0
    while (a.before(b) && n < 400) {
        a.add(java.util.Calendar.DAY_OF_MONTH, 1)
        n++
    }
    return n
}

/** A day as the chat says it: Today, Yesterday, a weekday within the last 6 days, a date this year, else a full date. */
@Composable
internal fun dayLabel(day: Long): String {
    androidx.compose.ui.platform.LocalConfiguration.current
    return dayLabel(androidx.compose.ui.platform.LocalContext.current.resources, day)
}

internal fun dayLabel(resources: android.content.res.Resources, day: Long): String {
    val now = System.currentTimeMillis()
    val locale = resources.configuration.locales[0]
    val ago = daysAgo(day, now)
    val thisYear = java.util.Calendar.getInstance().apply { timeInMillis = now }.get(java.util.Calendar.YEAR) ==
        java.util.Calendar.getInstance().apply { timeInMillis = day }.get(java.util.Calendar.YEAR)
    return when {
        ago <= 0 -> resources.getString(R.string.chat_today)
        ago == 1 -> resources.getString(R.string.chat_yesterday)
        ago <= 6 -> java.text.SimpleDateFormat("EEEE", locale).format(Date(day))
        thisYear -> java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(locale, "dMMMM"), locale).format(Date(day))
        else -> java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(locale, "dMMMMyyyy"), locale).format(Date(day))
    }
}

/** What the chat's rows say that only the phone knows (ChatWords): its days, and how it writes a day and a time. */
internal class PhoneWords(private val resources: android.content.res.Resources) : com.chencohen.ptt.messaging.ChatWords {
    // A formatter is not for two threads at once: the rows are worked out on the background's.
    private val clock = object : ThreadLocal<DateFormat>() {
        override fun initialValue(): DateFormat = DateFormat.getTimeInstance(DateFormat.SHORT)
    }

    override fun dayOf(at: Long): Long = com.chencohen.ptt.ui.contacts.dayOf(at)
    override fun dayLabel(day: Long): String = dayLabel(resources, day)
    override fun time(at: Long): String = clock.get()!!.format(Date(at))
}

/**
 * Their caret, live (2026-11-24, hen): a thin blinking bar at [end] in the text laid out as [layout] (its own layout,
 * so right to left and mixed text land right), gliding between places; [start]..[end] selected: a soft highlight.
 */
@Composable
internal fun Modifier.liveCaret(layout: androidx.compose.ui.text.TextLayoutResult?, start: Int, end: Int, color: androidx.compose.ui.graphics.Color = LibraryColors.Accent): Modifier {
    if (layout == null || end < 0) return this
    val length = layout.layoutInput.text.length
    val at = end.coerceIn(0, length)
    val rect = layout.getCursorRect(at)
    val glide = androidx.compose.animation.core.tween<Float>(120)
    val x by androidx.compose.animation.core.animateFloatAsState(rect.left, glide, label = "caret x")
    val y by androidx.compose.animation.core.animateFloatAsState(rect.top, glide, label = "caret y")
    val blink by androidx.compose.animation.core.rememberInfiniteTransition(label = "caret").animateFloat(
        1f, 0.15f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween<Float>(530), androidx.compose.animation.core.RepeatMode.Reverse), label = "blink",
    )
    val from = start.coerceIn(0, length)
    val selection = if (start >= 0 && from != at) layout.getPathForRange(minOf(from, at), maxOf(from, at)) else null
    return this.drawWithContent {
        if (selection != null) drawPath(selection, color.copy(alpha = 0.25f))
        drawContent()
        drawRect(color.copy(alpha = blink), androidx.compose.ui.geometry.Offset(x - 1.dp.toPx(), y), androidx.compose.ui.geometry.Size(2.dp.toPx(), rect.height))
    }
}

/** Messages just deleted (or [item] taken out of ids[0]), while their Undo shows. */
internal data class PendingDelete(val ids: List<String>, val forEveryone: Boolean, val item: String? = null)


/** A sheet over the chat: a message's Info, or how to delete the selected ones. */
internal sealed interface ChatSheet {
    data class Info(val id: String) : ChatSheet
    data class Delete(val ids: List<String>, val allMine: Boolean) : ChatSheet
}

// Not while a new key waits for approval on either side (2026-12-04, hen: "don't allow to send messages if both didn't
// approved").
private fun canWriteHere(group: GroupChat?, contact: Contact?) = if (group != null) group.note == null else contact != null && !contact.blocked && contact.paired && !contact.awaitsApproval

/**
 * The header while messages are selected (2026-11-24, hen, Signal's way): close and how many on the start side;
 * Edit (one text of mine), Info (one) and Delete on the end side. Icons follow the reading direction.
 */
@Composable
private fun SelectionBar(count: Int, close: () -> Unit, edit: (() -> Unit)?, info: (() -> Unit)?, delete: () -> Unit, save: (() -> Unit)? = null, reply: (() -> Unit)? = null, open: (() -> Unit)? = null, openThread: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val closeLabel = stringResource(R.string.chat_close_selection)
        Box(Modifier.size(48.dp).clickable(role = Role.Button, onClickLabel = closeLabel, onClick = close), contentAlignment = Alignment.Center) {
            Icon(LibraryIcons.Close, closeLabel, tint = LibraryColors.OnBackground)
        }
        Text(stringResource(R.string.chat_selected, count), color = LibraryColors.OnBackground, style = LibraryType.RowTitle, modifier = Modifier.weight(1f).padding(start = 4.dp))
        @Composable
        fun action(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color = LibraryColors.OnBackground, key: Color? = null, onClick: () -> Unit) =
            Box(Modifier.size(48.dp).clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
                com.chencohen.ptt.ui.style.FineIcon(icon, label, tint = tint, key = key)
            }
        androidx.compose.animation.AnimatedVisibility(reply != null) { action(LibraryIcons.Reply, stringResource(R.string.chat_reply)) { reply?.invoke() } }
        androidx.compose.animation.AnimatedVisibility(open != null) { action(LibraryIcons.Expand, stringResource(R.string.chat_open_page)) { open?.invoke() } }
        androidx.compose.animation.AnimatedVisibility(openThread != null) { action(LibraryIcons.Expand, stringResource(R.string.chat_open_thread)) { openThread?.invoke() } }
        androidx.compose.animation.AnimatedVisibility(edit != null) { action(LibraryIcons.Edit, stringResource(R.string.chat_edit)) { edit?.invoke() } }
        androidx.compose.animation.AnimatedVisibility(save != null) { action(LibraryIcons.Download, stringResource(R.string.kept_save)) { save?.invoke() } }
        androidx.compose.animation.AnimatedVisibility(info != null) { action(LibraryIcons.Info, stringResource(R.string.chat_info)) { info?.invoke() } }
        action(LibraryIcons.Trash, stringResource(R.string.chat_delete), LibraryColors.Warning, key = LibraryColors.Error, onClick = delete)
    }
}

/** The sheet over the chat (no dialog window: the quick-reply window has none to give). */
@Composable
private fun ChatSheetView(sheet: ChatSheet?, messages: List<TextMessage>, members: List<String>?, close: () -> Unit, delete: (List<String>, Boolean) -> Unit) {
    androidx.compose.animation.AnimatedVisibility(
        sheet != null,
        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)),
        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150)),
    ) {
        var shown by remember { mutableStateOf(sheet) }
        if (sheet != null) shown = sheet
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).clickable(onClickLabel = null, role = null, indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, onClick = close),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp)
                    .background(LibraryColors.Raised, LibraryShapes.Card)
                    .clickable(enabled = false) {}
                    .padding(vertical = 8.dp),
            ) {
                when (val s = shown) {
                    is ChatSheet.Info -> {
                        val m = messages.firstOrNull { it.id == s.id }
                        if (m != null) {
                            val fmt = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                            @Composable
                            fun line(label: String, at: Long?) {
                                if (at == null) return
                                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                                    Text(label, color = LibraryColors.Muted, style = LibraryType.Body, modifier = Modifier.weight(1f))
                                    Text(fmt.format(Date(at)), color = LibraryColors.OnBackground, style = LibraryType.Body)
                                }
                            }
                            // When it was sent, on the server's clock; when the server got it (where every phone files it),
                            // when it reached this phone (theirs) (2026-12-07, hen). Older messages: the time they have.
                            line(stringResource(if (m.outgoing || m.sentAt != null) R.string.chat_info_sent else R.string.chat_info_received), m.shownAt)
                            if (m.sentAt != null) line(stringResource(R.string.chat_info_server), m.at)
                            if (!m.outgoing) line(stringResource(R.string.chat_info_arrived), m.arrivedAt)
                            if (members != null) {
                                // In a group, any message, mine or not (2026-12-06, hen: "for every message, not just
                                // mine"): each other member, read and when, else received and when, else not yet. Read
                                // counts as received. The writer has it already and isn't listed.
                                members.filter { it != m.author }.map { who -> Triple(who, m.readBy[who], m.deliveredTo[who]) }
                                    .sortedWith(compareBy({ if (it.second != null) 0 else if (it.third != null) 1 else 2 }, { it.second ?: it.third ?: Long.MAX_VALUE }, { it.first }))
                                    .forEach { (who, read, got) ->
                                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                                            Text(who, color = LibraryColors.OnBackground, style = LibraryType.Body, modifier = Modifier.weight(1f))
                                            val what = when {
                                                read != null -> stringResource(R.string.chat_info_read) + " " + fmt.format(Date(read))
                                                got != null -> stringResource(R.string.chat_info_delivered) + " " + fmt.format(Date(got))
                                                else -> stringResource(R.string.chat_info_not_yet)
                                            }
                                            Text(what, color = if (read == null && got == null) LibraryColors.Muted else LibraryColors.OnBackground, style = LibraryType.Body)
                                        }
                                    }
                            } else if (m.outgoing) {
                                run {
                                    line(stringResource(R.string.chat_info_delivered), m.deliveredAt)
                                    line(stringResource(R.string.chat_info_read), m.readAt)
                                }
                            }
                            line(stringResource(R.string.chat_info_edited), m.editedAt)
                        }
                    }
                    is ChatSheet.Delete -> {
                        @Composable
                        fun choice(label: String, tint: Color, onClick: () -> Unit) = Text(
                            label, color = tint, style = LibraryType.Body,
                            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
                        )
                        if (s.allMine) choice(stringResource(R.string.chat_delete), LibraryColors.Warning) { delete(s.ids, true) }
                        choice(stringResource(R.string.chat_delete_for_me), LibraryColors.Warning) { delete(s.ids, false) }
                        choice(stringResource(R.string.chat_undo), LibraryColors.OnBackground, close)
                    }
                    null -> {}
                }
            }
        }
    }
}

/**
 * The chat's edits (2026-11-24, hen): the one in progress ([editing]) and those turning back ([closing]). A new
 * double tap, a tap or focus on the writing bubble, Back or a tap outside end the one in progress unchanged (it turns
 * back, and its cancel goes to them).
 */
internal class EditSession {
    var editing by mutableStateOf<Editing?>(null)
        private set
    val closing = androidx.compose.runtime.mutableStateListOf<Editing>()

    /** Edit [next]; one in progress turns back first. */
    fun start(next: Editing) {
        if (editing?.id == next.id) return
        abort()
        editing = next
    }

    /** The edit in progress ends unchanged (it turns back; its cancel is sent as it does). */
    fun abort() {
        val e = editing ?: return
        e.leaving = true
        closing += e
        editing = null
    }

    /** The edit for message [id], in progress or turning back. */
    fun of(id: String): Editing? = editing?.takeIf { it.id == id } ?: closing.lastOrNull { it.id == id }

    /** [e] has turned back (or was saved). */
    fun gone(e: Editing) {
        closing.remove(e)
        if (editing === e) editing = null
    }
}

/**
 * One of my texts being edited: [value] as it stands, the caret first at [caret]; [width] the bubble's width as it
 * was (its text keeps that wrap until the first change); [leaving] asks it to turn back.
 */
internal class Editing(val id: String, val original: String, caret: Int, val width: Int) {
    var value by mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(original, androidx.compose.ui.text.TextRange(caret.coerceIn(0, original.length))))
    var leaving by mutableStateOf(false)
    /** Typed in: the text may take the box's whole width. */
    var changed by mutableStateOf(false)
}

/**
 * My sent text, edited in place (2026-11-24, hen): the words don't move. The edit field lies exactly where the
 * bubble's text was (same style, padding and wrap width), and only the container turns: teal to the writing bubble's
 * look (coral outline, no label), in the bubble's own bounds, ✓ where the time and its mark were; it widens toward
 * the middle only when the typed text no longer fits, up to 85% of the row.
 * ✓ saves; Back or a tap outside turn it back unchanged (no ✕). 220 ms each way, eased.
 */
@Composable
private fun EditBubble(edit: Editing, change: (androidx.compose.ui.text.input.TextFieldValue) -> Unit, done: (save: Boolean) -> Unit, gone: () -> Unit, /** The bubble it opens from is whole green (every phone has it), not an outline. */ filled: Boolean = true) {
    val open = remember(edit.id) { androidx.compose.animation.core.Animatable(0f) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    var saving by remember(edit.id) { mutableStateOf<Boolean?>(null) }
    val ease = androidx.compose.animation.core.tween<Float>(220, easing = androidx.compose.animation.core.FastOutSlowInEasing)
    LaunchedEffect(edit.id) {
        // They see it is being edited from the first moment.
        change(edit.value)
        runCatching { focus.requestFocus() }
        open.animateTo(1f, ease)
    }
    LaunchedEffect(edit.leaving) { if (edit.leaving && saving == null) saving = false }
    LaunchedEffect(saving) {
        val save = saving ?: return@LaunchedEffect
        done(save)
        open.animateTo(0f, ease)
        gone()
    }
    val p = open.value
    val coral = LibraryColors.Writing
    val density = androidx.compose.ui.platform.LocalDensity.current
    val pad = 14.dp
    val from = with(density) { edit.width.toDp() }.coerceAtLeast(pad * 2 + 24.dp)
    // The box keeps the bubble's bounds (2026-11-24, hen): its width until the typed text wouldn't fit, then it widens
    // toward the middle, up to 85% of the row, before it wraps (editBoxWidth).
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val longest = remember(edit.value.text) {
        with(density) {
            val r = measurer.measure(edit.value.text.ifEmpty { " " }, LibraryType.Message)
            (0 until r.lineCount).maxOf { r.getLineRight(it) - r.getLineLeft(it) }.toDp()
        }
    }
    val target = editBoxWidth(from, longest + pad * 2 + 2.dp, chatRowWidth() * DRAFT_MAX)
    val boxWidth by androidx.compose.animation.core.animateDpAsState(target, androidx.compose.animation.core.tween(150), label = "edit width")
    Box(Modifier.fillMaxWidth(), contentAlignment = MySide) {
        Column(
            Modifier.width(boxWidth)
                .border(1.5.dp, coral.copy(alpha = p), LibraryShapes.Card)
                .background(androidx.compose.ui.graphics.lerp(if (filled) LibraryColors.Mine else LibraryColors.Background, LibraryColors.Background, p), LibraryShapes.Card)
                .background(coral.copy(alpha = 0.08f * p), LibraryShapes.Card)
                .padding(start = pad, end = pad, top = 8.dp, bottom = 6.dp),
        ) {
            // The text exactly where the bubble's was: same style, padding and width (its lines unchanged).
            androidx.compose.foundation.text.BasicTextField(
                value = edit.value,
                onValueChange = { v ->
                    if (v.text != edit.value.text) edit.changed = true
                    change(v.copy(text = v.text.take(4_000)))
                },
                textStyle = LibraryType.Message.copy(color = androidx.compose.ui.graphics.lerp(if (filled) LibraryColors.OnMine else LibraryColors.OnBackground, LibraryColors.OnBackground, p)),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(coral),
                maxLines = 6,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            // ✓ in the place of the time and its mark, at the end of that line (2026-11-24, hen): 6 dp under the text,
            // the box's own inset from its outline, 18 dp with a 48 dp touch area around it (the box grows a little at
            // its bottom; the text stays).
            Row(
                Modifier.align(Alignment.End).padding(top = 6.dp).height(18.dp).graphicsLayer { alpha = p },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val save = stringResource(R.string.chat_edit_save)
                val can = edit.value.text.isNotBlank()
                SmallAction(save, enabled = can && p > 0.5f, onClick = { if (saving == null) saving = true }) {
                    Box(
                        Modifier.size(18.dp).graphicsLayer { scaleX = 0.6f + 0.4f * p; scaleY = 0.6f + 0.4f * p }
                            .background(if (can) coral else coral.copy(alpha = 0.3f), androidx.compose.foundation.shape.CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Icon(LibraryIcons.Check, save, tint = Color.White, modifier = Modifier.size(12.dp)) }
                }
            }
        }
    }
}

/** A small control drawn at its own size, its touch area 48 dp around it (not taking room). */
@Composable
private fun SmallAction(label: String, enabled: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.layout { m, c ->
            val touch = 48.dp.roundToPx()
            val pl = m.measure(androidx.compose.ui.unit.Constraints.fixed(touch, touch))
            val shown = 18.dp.roundToPx()
            layout(shown, shown) { pl.place((shown - touch) / 2, (shown - touch) / 2) }
        }.clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/**
 * The edit box's width: the bubble's own ([bubble]) while the text fits in it, so its words and lines stay; wider as
 * the text needs ([needed]: its longest line with the padding), up to [most], then it wraps.
 */
internal fun editBoxWidth(bubble: androidx.compose.ui.unit.Dp, needed: androidx.compose.ui.unit.Dp, most: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp =
    if (needed <= bubble) bubble else minOf(needed, maxOf(most, bubble))

/** Bubbles, mine and theirs and the one being written: up to 78% of the screen's width (2026-11-24, hen). */
@Composable
internal fun bubbleMaxWidth(): androidx.compose.ui.unit.Dp = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp * 0.78f).dp

/** My side of the chat: the end (the left in Hebrew), where my bubbles and the one I write are anchored. */
internal val MySide = Alignment.CenterEnd
internal val TheirSide = Alignment.CenterStart

/**
 * Send's flight (2026-11-24, hen): a copy of the draft drawn over the chat moves and resizes from the draft's place
 * to its message's slot (kept unseen), the coral outline giving way to the teal fill, the label out and the time and
 * circle in; at the end the message shows and the copy goes in the same frame.
 */
internal class SendFlight {
    var body by mutableStateOf<String?>(null)
    /** Pictures sent from their writing box: a picture of the box, which flies instead of the text (2026-11-28, hen). */
    var picture by mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
    var from by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    /** The message's slot, as the list lays it out (it follows the list's scroll and the keyboard). */
    var to by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    /** The sent message, once it is in the chat. */
    var id by mutableStateOf<String?>(null)
    /** Whether its bubble joins the one above and the one below in a run (its corners on my side go small: ChatRuns). */
    var joins by mutableStateOf(false to false)
    /** It leaves from the pill: its rounded ends turn into the message's corners on the way. */
    var pill by mutableStateOf(false)
    /**
     * Room before its words as it leaves, where the wide pill has its + (0: a box without one). That box stays where it
     * is, so the copy starts unseen on its whole frame, only its words drawn, and its page and outline come as it moves
     * away (MessageBar.flown; 2026-12-21, hen's recording: a second box, cut short of the +, stood in the first).
     */
    var lead by mutableStateOf(0.dp)
    /** Typed in the wide pill: its field keeps the words at its start whatever their language (a Latin word in Hebrew too), so the copy does. */
    var typed by mutableStateOf(false)
    var origin = androidx.compose.ui.geometry.Offset.Zero
    /** Touches on the chat, counted (the camera's idle release). */
    var touches by androidx.compose.runtime.mutableIntStateOf(0)
    /** A new one for each flight: the copy waits where the draft was, never as the last flight ended. */
    var progress by mutableStateOf(androidx.compose.animation.core.Animatable(0f))
        private set

    /** What was newest in the chat as Send was pressed: the sent message comes after it (never matched by text). */
    private var before: String? = null

    /** The slot's rows, where the sent message is several (a picture message): [to] is all of them together. */
    private val parts = HashMap<String, androidx.compose.ui.geometry.Rect>()

    fun part(key: String, at: androidx.compose.ui.geometry.Rect) {
        parts[key] = at
        var all = at
        for (r in parts.values) all = androidx.compose.ui.geometry.Rect(minOf(all.left, r.left), minOf(all.top, r.top), maxOf(all.right, r.right), maxOf(all.bottom, r.bottom))
        to = all
    }

    fun start(text: String, bounds: androidx.compose.ui.geometry.Rect?, newestNow: String?, shot: androidx.compose.ui.graphics.ImageBitmap? = null, pill: Boolean = false, lead: androidx.compose.ui.unit.Dp = 0.dp, typed: Boolean = false) {
        this.pill = pill
        this.typed = typed
        this.lead = lead
        picture = shot
        progress = androidx.compose.animation.core.Animatable(0f)
        parts.clear()
        to = null
        id = null
        joins = false to false
        from = bounds
        before = newestNow
        body = text
    }

    /**
     * [newest] is the chat's newest message now: the first one of mine to come after Send (a new id, not the one that
     * was newest then) is the sent one, its slot the flight's target (2026-11-24, hen: the same text sent twice flew to
     * the earlier one).
     */
    fun claim(newest: TextMessage?) {
        if (body == null || id != null || newest == null) return
        if (newest.id == before) return
        if (newest.outgoing && newest.clip == null && newest.call == null) id = newest.id
    }

    fun land() {
        picture = null
        body = null
        from = null
        parts.clear()
        to = null
        id = null
    }
}

/**
 * The pivot on a bubble's own side (TransformOrigin is left-based, not mirrored): theirs at the start, mine at the
 * end; in Hebrew the start is the right.
 */
internal fun sideOrigin(mine: Boolean, rtl: Boolean, y: Float) = androidx.compose.ui.graphics.TransformOrigin(if (mine == rtl) 0f else 1f, y)

/** Where the flying copy goes in the chat's box: window positions are left-based in either direction. */
internal fun flightOffset(box: androidx.compose.ui.geometry.Rect, origin: androidx.compose.ui.geometry.Offset) =
    androidx.compose.ui.unit.IntOffset((box.left - origin.x).toInt(), (box.top - origin.y).toInt())

/**
 * The draft's travel between the writing row and the chat (ChatDraft.travel; 2026-12-21, hen: "it should transition
 * from the textbox to the live typing bubble", "on focus the textbox should transition to the bubble"): one drawing,
 * over the list and the row, moves and reshapes from the box's frame to my draft's bubble's (or back), the box's look
 * (its solid page, coral outline and shadow; the floating chat's faint one) turning into the live-typing look (a half
 * fill and a light outline in my colour), its words or its hint riding with it from where the box shows them to where
 * the bubble does, the bubble's faint time coming in. Neither is drawn meanwhile; at the end the one it reached shows
 * in the same frame. [dense]: the floating chat's tighter bubble. [pill]: the box is the pill, with its rounded ends.
 */
@Composable
internal fun DraftTravelOverlay(draft: ChatDraft, dense: Boolean = false, faint: Boolean = false, over: Modifier = Modifier.fillMaxSize(), pill: Boolean = false) {
    var origin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    // [over]: the room it draws in (the floating chat's window is as big as what it shows: it takes that, not more).
    Box(over.onGloballyPositioned { origin = it.positionInWindow() }) {
        if (!draft.travelling) return@Box
        val from = draft.boxAt ?: return@Box
        // Up, until the bubble is laid out in the chat (its row is being made), it waits where the box is.
        val to = (if (draft.travelUp) draft.bubbleAt else draft.travelTo) ?: from
        val p = draft.travel.value
        val rect = androidx.compose.ui.geometry.Rect(
            androidx.compose.ui.util.lerp(from.left, to.left, p), androidx.compose.ui.util.lerp(from.top, to.top, p),
            androidx.compose.ui.util.lerp(from.right, to.right, p), androidx.compose.ui.util.lerp(from.bottom, to.bottom, p),
        )
        val coral = LibraryColors.Writing
        val shape = if (pill) RoundedCornerShape(androidx.compose.ui.unit.lerp(WRITE_PILL_CORNER, 16.dp, p)) else LibraryShapes.Card
        // The box's look and the bubble's cross-fade (a mix of coral and my colour went through a murky grey).
        val boxLine = (if (faint) coral.copy(alpha = 0.35f) else coral).let { it.copy(alpha = it.alpha * (1f - p)) }
        val line = LibraryColors.MineLine.let { it.copy(alpha = it.alpha * LIVE_LINE * p) }
        val boxFill = if (faint) Color.Transparent else coral.copy(alpha = 0.08f * (1f - p))
        val fill = LibraryColors.Mine.let { it.copy(alpha = it.alpha * LIVE_FILL * p) }
        val words = draft.saying ?: draft.text
        val empty = words.isEmpty()
        val padX = if (dense) 11.dp else 14.dp
        val padY = if (dense) 5.dp else 8.dp
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val w = rect.width.toInt().coerceAtLeast(1)
                    val h = rect.height.toInt().coerceAtLeast(1)
                    val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
                    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(flightOffset(rect, origin)) }
                }
                // No shadow: through the see-through fill it darkened the whole shape.
                // The page under it at the start (the box is solid); my colour's half fill at the end, over the chat's page.
                .background(LibraryColors.Background.copy(alpha = 1f - p), shape)
                .background(boxFill, shape)
                .background(fill, shape)
                .border(1.5.dp, boxLine, shape)
                .border(1.dp, line, shape)
                .padding(start = androidx.compose.ui.unit.lerp(14.dp, padX, p), end = androidx.compose.ui.unit.lerp((8 + 8 + 36).dp, padX, p), top = androidx.compose.ui.unit.lerp(8.dp, padY, p), bottom = androidx.compose.ui.unit.lerp(8.dp, padY, p)),
        ) {
            // The words go straight from where the box shows them (centred in it) to the bubble's top line.
            val startHeight = from.height
            Text(
                if (empty) draft.hint else words,
                color = if (empty) LibraryColors.OnBackground.copy(alpha = androidx.compose.ui.util.lerp(0.5f, 0.45f, p)) else LibraryColors.OnBackground.copy(alpha = 1f - 0.25f * p),
                style = LibraryType.Message, maxLines = 6,
                modifier = Modifier.fillMaxWidth().layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minHeight = 0))
                    val room = startHeight - 16.dp.toPx()
                    val centred = ((room - placeable.height) / 2f).coerceAtLeast(0f)
                    layout(placeable.width, placeable.height) { placeable.place(0, androidx.compose.ui.util.lerp(centred, 0f, p).toInt()) }
                },
            )
            Text(
                DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(System.currentTimeMillis())),
                color = LibraryColors.OnBackground.copy(alpha = 0.6f * 0.45f * p), style = LibraryType.Tiny, maxLines = 1, softWrap = false,
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
    }
}

@Composable
private fun SendFlightOverlay(flight: SendFlight) {
    val text = flight.body ?: return
    val from = flight.from ?: return
    // Until its slot is laid out, the copy stays where the draft was.
    val to = flight.to ?: from
    val p = flight.progress.value
    val density = androidx.compose.ui.platform.LocalDensity.current
    val box = androidx.compose.ui.geometry.Rect(
        androidx.compose.ui.util.lerp(from.left, to.left, p), androidx.compose.ui.util.lerp(from.top, to.top, p),
        androidx.compose.ui.util.lerp(from.right, to.right, p), androidx.compose.ui.util.lerp(from.bottom, to.bottom, p),
    )
    // Pictures: the writing box as it was drawn moves, edge to edge, into its message's place; the message shows in
    // the same frame it lands.
    flight.picture?.let { shot ->
        androidx.compose.foundation.Image(
            shot, null, contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
            modifier = Modifier.layout { measurable, constraints ->
                val w = box.width.toInt().coerceAtLeast(1)
                val h = box.height.toInt().coerceAtLeast(1)
                val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
                layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(flightOffset(box, flight.origin)) }
            },
        )
        return
    }
    val coral = LibraryColors.Writing
    // The box's round corners turn into the message's on the way (2026-12-12, hen: "make a transition between bubble
    // and the bubble with the corner"): those on my side go small where it joins its run (bubbleShape, myBubble).
    val (joinsAbove, joinsBelow) = flight.joins
    val corner = if (flight.pill) WRITE_PILL_CORNER else 16.dp
    val plainCorner = androidx.compose.ui.unit.lerp(corner, 16.dp, p)
    val topEndCorner = androidx.compose.ui.unit.lerp(corner, if (joinsAbove) RUN_CORNER else 16.dp, p)
    val bottomEndCorner = androidx.compose.ui.unit.lerp(corner, if (joinsBelow) RUN_CORNER else 16.dp, p)
    val shape = RoundedCornerShape(topStart = plainCorner, topEnd = topEndCorner, bottomEnd = bottomEndCorner, bottomStart = plainCorner)
    // From the wide pill its words start past the + (SendFlight.lead).
    val start = with(density) { androidx.compose.ui.util.lerp((14.dp + flight.lead).toPx(), 14.dp.toPx(), p).toDp() }
    val shown = if (flight.lead > 0.dp) com.chencohen.ptt.messaging.MessageBar.flown(p) else 1f
    // It leaves as the writing box laid it out (2026-12-12, hen: "the text jumps before moving"): the box keeps Send's
    // 36 dp and its 8 dp gap at the end and centres its words, so the copy starts so too (the same line breaks, the same
    // height) and opens into the message's padding, its words rising to the top, on the way.
    val end = with(density) { androidx.compose.ui.util.lerp((8 + 8 + 36).dp.toPx(), 14.dp.toPx(), p).toDp() }
    Box(
        Modifier
            // The whole screen, so the parent's alignment (mirrored in Hebrew) plays no part; the copy is placed at the
            // window's own (left-based) position with place(), which isn't mirrored either.
            .layout { measurable, constraints ->
                val w = box.width.toInt().coerceAtLeast(1)
                val h = box.height.toInt().coerceAtLeast(1)
                val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
                layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(flightOffset(box, flight.origin)) }
            }
            // It lands as a message on its way (2026-11-26, hen): the draft's whole outline turns green as it opens
            // into dashes (the line itself moves, [drawMorphLine]); no fill.
            .background(LibraryColors.Background.copy(alpha = shown), shape)
            .background(coral.copy(alpha = 0.08f * (1f - p) * shown), shape)
            .then(
                run {
                    val line = androidx.compose.ui.graphics.lerp(coral, LibraryColors.MineLine, p).let { it.copy(alpha = it.alpha * shown) }
                    Modifier.drawBehind {
                        val w = 1.5.dp.toPx()
                        val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
                        fun c(px: Float) = androidx.compose.ui.geometry.CornerRadius((px - w / 2f).coerceAtLeast(0f))
                        val plain = c(plainCorner.toPx())
                        val topEnd = c(topEndCorner.toPx())
                        val bottomEnd = c(bottomEndCorner.toPx())
                        val path = androidx.compose.ui.graphics.Path().apply {
                            addRoundRect(
                                androidx.compose.ui.geometry.RoundRect(
                                    w / 2f, w / 2f, size.width - w / 2f, size.height - w / 2f,
                                    topLeftCornerRadius = if (rtl) topEnd else plain, topRightCornerRadius = if (rtl) plain else topEnd,
                                    bottomRightCornerRadius = if (rtl) plain else bottomEnd, bottomLeftCornerRadius = if (rtl) bottomEnd else plain,
                                ),
                            )
                        }
                        val length = androidx.compose.ui.graphics.PathMeasure().apply { setPath(path, true) }.length
                        drawMorphLine(path, length, line, w, androidx.compose.ui.util.lerp(1f, LINE_DASHED, p), 9.dp.toPx())
                    }
                },
            )
            .padding(start = start, end = end, top = 8.dp, bottom = 8.dp),
    ) {
        // The words go straight from where the box showed them to where the message shows them (2026-12-12, hen: "the
        // text suppose to move directly from the textbox into the new message"): centred in the box at the start, at
        // the message's top at the end, in a line between (their gap from the top shrinks as the copy moves, in step).
        // As wide as the box's text area, so they keep the side the writing field gave them (a Latin word on the left
        // in Hebrew, as typed; it jumped to the right). The wide pill's field keeps them at its start (SendFlight.typed).
        val startHeight = from.height
        Text(
            text, color = LibraryColors.OnBackground, style = LibraryType.Message,
            modifier = (if (flight.typed && flight.lead > 0.dp) Modifier else Modifier.fillMaxWidth()).layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minHeight = 0))
                val room = startHeight - 16.dp.toPx()
                val centred = ((room - placeable.height) / 2f).coerceAtLeast(0f)
                layout(placeable.width, placeable.height) { placeable.place(0, androidx.compose.ui.util.lerp(centred, 0f, p).toInt()) }
            },
        )
        Row(Modifier.align(Alignment.BottomEnd).graphicsLayer { alpha = p }, verticalAlignment = Alignment.CenterVertically) {
            Text(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(System.currentTimeMillis())), color = LibraryColors.OnBackground.copy(alpha = 0.6f), style = LibraryType.Tiny, maxLines = 1, softWrap = false)
        }
    }
}

/** Opens +'s tray, or closes it; my faces' own tray is never open beside it. */
private fun ChatDraft.toggleTray() {
    trayOpen = !trayOpen
    if (trayOpen) facesOpen = false
}

/** +, turned 45° into ✕ while its tray is open. */
@Composable
private fun PlusIcon(open: Boolean, label: String, size: androidx.compose.ui.unit.Dp) {
    val turn by androidx.compose.animation.core.animateFloatAsState(if (open) 45f else 0f, tween(180), label = "plus to close")
    Icon(LibraryIcons.Plus, label, tint = LibraryColors.OnBackground, modifier = Modifier.size(size).graphicsLayer { rotationZ = turn })
}

/**
 * +'s tray (2026-12-21, hen, after WhatsApp's; a small menu before): a card just over the writing line with Gallery,
 * Camera, File and my faces (their own tray, over the line too), each a round coloured button with its word under it.
 * The ✕ that + turned into, a touch on the chat, Back or a pick closes it. Its colours are the chat colours' violet,
 * pink, blue and green, in the shade white reads on (ChatHuesDeep).
 */
@Composable
private fun AttachTray(actions: ConversationActions, draft: ChatDraft) {
    val myFace = com.chencohen.ptt.ui.face.faceOf("")
    val entries = com.chencohen.ptt.messaging.MessageBar.tray(actions.attach != null, actions.camera != null, film = actions.film != null, faces = actions.sendFace != null && myFace != null)
    val open = draft.trayOpen && entries.isNotEmpty()
    SafeBackHandler(open) { draft.trayOpen = false }
    androidx.compose.animation.AnimatedVisibility(
        open,
        enter = androidx.compose.animation.fadeIn(tween(180)) + androidx.compose.animation.expandVertically(tween(180), expandFrom = Alignment.Bottom, clip = false),
        exit = androidx.compose.animation.fadeOut(tween(120)) + androidx.compose.animation.shrinkVertically(tween(150), shrinkTowards = Alignment.Bottom, clip = false),
    ) {
        val card = RoundedCornerShape(24.dp)
        Row(
            // With the keyboard up on one bar, the line under the tray is folded away: a little more room, clear of the keyboard.
            Modifier.fillMaxWidth().padding(bottom = 8.dp + 10.dp * (1f - draft.barFade).coerceIn(0f, 1f))
                .shadow(6.dp, card).background(LibraryColors.Raised, card)
                // A touch between the buttons is the card's, not the chat's behind it.
                .pointerInput(Unit) { detectTapGestures { } }
                .testTag("chat-attach-tray")
                .padding(horizontal = 8.dp, vertical = 12.dp),
        ) {
            entries.forEach { entry ->
                val deep = com.chencohen.ptt.ui.style.ChatHuesDeep
                val (word, tag, color) = when (entry) {
                    com.chencohen.ptt.messaging.MessageBar.Entry.GALLERY -> Triple(R.string.chat_attach_gallery, "chat-attach-gallery", deep[4])
                    com.chencohen.ptt.messaging.MessageBar.Entry.CAMERA -> Triple(R.string.chat_attach_camera, "chat-attach-camera", deep[5])
                    com.chencohen.ptt.messaging.MessageBar.Entry.FILM -> Triple(R.string.chat_attach_film, "chat-attach-film", deep[0])
                    com.chencohen.ptt.messaging.MessageBar.Entry.FILE -> Triple(R.string.chat_attach_file, "chat-attach-file", deep[3])
                    com.chencohen.ptt.messaging.MessageBar.Entry.FACE -> Triple(R.string.face_send, "chat-attach-face", deep[2])
                }
                val label = stringResource(word)
                Column(
                    Modifier.weight(1f).clip(LibraryShapes.Card)
                        .testTag(tag)
                        .clickable(role = Role.Button, onClickLabel = label) {
                            draft.trayOpen = false
                            when (entry) {
                                com.chencohen.ptt.messaging.MessageBar.Entry.GALLERY -> actions.attach?.invoke(true)
                                com.chencohen.ptt.messaging.MessageBar.Entry.CAMERA -> actions.camera?.invoke()
                                com.chencohen.ptt.messaging.MessageBar.Entry.FILM -> actions.film?.invoke()
                                com.chencohen.ptt.messaging.MessageBar.Entry.FILE -> actions.attach?.invoke(false)
                                com.chencohen.ptt.messaging.MessageBar.Entry.FACE -> draft.facesOpen = true
                            }
                        }
                        .padding(horizontal = 2.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(52.dp).background(color, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
                        com.chencohen.ptt.ui.style.IconsOnAccent {
                            when (entry) {
                                com.chencohen.ptt.messaging.MessageBar.Entry.GALLERY -> Icon(LibraryIcons.Photo, null, tint = Color.White, modifier = Modifier.size(24.dp))
                                com.chencohen.ptt.messaging.MessageBar.Entry.CAMERA -> Icon(LibraryIcons.Camera, null, tint = Color.White, modifier = Modifier.size(24.dp))
                                com.chencohen.ptt.messaging.MessageBar.Entry.FILM -> Icon(LibraryIcons.Video, null, tint = Color.White, modifier = Modifier.size(24.dp))
                                com.chencohen.ptt.messaging.MessageBar.Entry.FILE -> Icon(LibraryIcons.Paste, null, tint = Color.White, modifier = Modifier.size(24.dp))
                                com.chencohen.ptt.messaging.MessageBar.Entry.FACE -> if (myFace != null) androidx.compose.foundation.Image(myFace, null, Modifier.size(38.dp))
                            }
                        }
                    }
                    Text(
                        label, color = LibraryColors.OnBackground, style = LibraryType.Small, textAlign = TextAlign.Center,
                        maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}

/**
 * The small + beside my draft's bubble while the keyboard is up (one bar, 2026-12-21: the bar with its + is away then),
 * its tray the same as the bar's.
 */
@Composable
private fun DraftAttach(actions: ConversationActions, draft: ChatDraft) {
    if (actions.attach == null) return
    val plus = stringResource(if (draft.trayOpen) R.string.chat_close_selection else R.string.chat_attach)
    Box(
        Modifier.size(32.dp).shadow(3.dp, androidx.compose.foundation.shape.CircleShape)
            .background(LibraryColors.Raised, androidx.compose.foundation.shape.CircleShape)
            // Told on the way down, before the chat under it takes the same touch as its own and closes the tray.
            .pointerInput(draft) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        if (e.changes.any { it.pressed && !it.previousPressed }) draft.trayTouch = true
                    }
                }
            }
            .testTag("my-draft-attach")
            .clickable(role = Role.Button, onClickLabel = plus) { draft.toggleTray() },
        contentAlignment = Alignment.Center,
    ) { PlusIcon(draft.trayOpen, plus, 16.dp) }
}

/** The chat's room beside its rows, on each side. */
private val ROW_EDGE = 12.dp

/**
 * The options button beside the wide pill, which gets the rest of the row: exactly a full bubble's width ([bubble]), so its edge
 * is the bubbles' (2026-12-22, hen: "the textbox width to be exact like a bubble full width, the menu button should be centered in the
 * available space"): the middle of what is left up to the screen's edge. With words in it (Tell me when) it may need more;
 * then the pill gives way, 8 dp from it.
 */
private fun Modifier.besideFullBubble(bubble: androidx.compose.ui.unit.Dp) = layout { measurable, constraints ->
    val button = measurable.measure(constraints.copy(minWidth = 0))
    val gap = 8.dp.roundToPx()
    val edge = ROW_EDGE.roundToPx()
    val left = constraints.maxWidth - bubble.roundToPx()
    val fits = button.width + 2 * gap <= left + edge
    layout(if (fits) left else button.width + gap, button.height) {
        // On a narrow screen the middle is a little past the row's own edge.
        button.placeRelative(if (fits) (left + edge - button.width) / 2 - edge else 0, 0)
    }
}

/** The pinned draft: the empty bubble or the one being written; typing and live typing told from here. */
@Composable
private fun PinnedDraft(
    draft: ChatDraft,
    focus: androidx.compose.ui.focus.FocusRequester,
    actions: ConversationActions,
    /** The writing bubble was tapped or took the focus: an edit in progress ends unchanged. */
    writing: () -> Unit = {},
    hint: String? = null,
    opens: (() -> Unit)? = null,
    /** Pictures sent from their writing box: a picture of it and where it was, to fly into the chat. */
    flyMedia: (androidx.compose.ui.graphics.ImageBitmap, androidx.compose.ui.geometry.Rect) -> Unit = { _, _ -> },
    /** My push's words while I hold Push (2026-12-10, hen: "my words fill my writing box while I hold"); null: not now. */
    said: String? = null,
    /** My push's words going as a text now (2026-12-12, hen: "as if i just send the message"): the box flies into it ([landed]). */
    landing: com.chencohen.ptt.talk.WordsLanding? = null,
    landed: (com.chencohen.ptt.talk.WordsLanding, androidx.compose.ui.geometry.Rect?) -> Unit = { _, _ -> },
    /** One bar (ChatDraft's pushCentre): the box a short pill on my side of Push's row; options and + on the other. */
    bar: Boolean = false,
    /** The box is the pill (the chat screen); not on one bar, a wide one with + and the camera or new line inside it. */
    pill: Boolean = false,
    /** How far the words just sent have left the wide pill, 0 to 1 (1: none are leaving): its caret or its hint come back as they do. */
    flown: () -> Float = { 1f },
    sent: (String, androidx.compose.ui.geometry.Rect?) -> Unit,
) {
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    // The wide pill (2026-12-21, hen picked "A. One pill, menu stays put"): the old way of writing, in the chat screen.
    val wide = pill && !bar && !draft.lifts && actions.attach != null
    val hintText = hint ?: stringResource(if (bar) R.string.chat_write_short else R.string.chat_write_hint)
    androidx.compose.runtime.SideEffect { draft.hint = hintText }
    // The keyboard closed (Back, its own button) while writing here: the box lets the focus go, as a tap elsewhere does,
    // so an empty bubble goes back down into the row (2026-12-21, hen).
    val keysUp = androidx.compose.foundation.layout.WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    val keysWere = remember { booleanArrayOf(false) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(keysUp) {
        val went = keysWere[0] && !keysUp
        keysWere[0] = keysUp
        if (went && draft.lifts && draft.focused) focusManager.clearFocus()
    }
    // After a send the bubble written in flies off as the message, and a new empty one pops up here (2026-11-24,
    // hen): from 0.85 with a fade, 200 ms; the keyboard stays and so does the focus.
    val appear = remember { androidx.compose.animation.core.Animatable(1f) }
    var sends by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(sends) {
        if (sends > 0) {
            appear.snapTo(0f)
            appear.animateTo(1f, androidx.compose.animation.core.tween(200, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        }
    }
    // My push's words go as a text (Push let go): they fly from here into it, as a typed message does on Send, from
    // the box as it last showed them (by the time this runs it may be laid out empty again, narrower).
    val saidBounds = remember { arrayOfNulls<androidx.compose.ui.geometry.Rect>(1) }
    LaunchedEffect(landing?.clip) {
        val words = landing ?: return@LaunchedEffect
        if (words.text.isBlank()) return@LaunchedEffect
        // My draft is the chat's bubble: the words it showed become their message where it is (MyDraft), nothing flies.
        if (draft.lifts) {
            draft.sending = words.text
            draft.sentEmpty = true
            return@LaunchedEffect
        }
        landed(words, saidBounds[0] ?: draft.bounds)
        // The wide pill stays where it is: the words leave it.
        if (!wide) sends++
    }
    LaunchedEffect(draft.editing) {
        if (draft.editing) {
            writing()
            actions.answering()
            runCatching { focus.requestFocus() }
        }
    }
    LaunchedEffect(draft.text) {
        if (draft.text.isNotEmpty()) {
            // Stopped after a pause in typing.
            delay(6_000)
            if (draft.lastTyping != 0L) {
                actions.typing(false)
                draft.lastTyping = 0L
            }
        }
    }
    // Pictures picked here: the writing bubble holds them, the caption written under them (2026-11-28, hen).
    actions.mediaDraft?.let { mediaDraft ->
        androidx.compose.runtime.CompositionLocalProvider(com.chencohen.ptt.ui.media.LocalTransfers provides actions.transfers, com.chencohen.ptt.ui.media.LocalClips provides actions.mediaClip, com.chencohen.ptt.ui.media.LocalEncoding provides actions.encoding) {
            com.chencohen.ptt.ui.media.MediaDraftBox(
                mediaDraft, actions.mediaPreview,
                words = draft.text,
                wordsTaken = {
                    // The words are the pictures' caption now, no longer a draft of their own (nor live on their phones).
                    draft.text = ""
                    actions.draft("", -1, -1)
                    if (draft.lastTyping != 0L) actions.typing(false)
                    draft.lastTyping = 0L
                },
                wordsBack = { draft.text = it },
                fly = { shot, bounds -> flyMedia(shot, bounds) },
            )
        }
        return
    }
    actions.mediaPreparing?.let { preparing ->
        com.chencohen.ptt.ui.media.MediaPreparingBox(preparing)
        return
    }
    actions.mediaCaption?.let { caption ->
        com.chencohen.ptt.ui.media.MediaCaptionBox(caption)
        return
    }
    var faces by draft::facesOpen
    val sendFace = actions.sendFace
    val myFace = com.chencohen.ptt.ui.face.faceOf("")
    androidx.compose.foundation.layout.Column {
    AttachTray(actions, draft)
    if (sendFace != null && myFace != null) {
        androidx.compose.animation.AnimatedVisibility(faces) {
            com.chencohen.ptt.ui.face.FaceTray(current = null) { code ->
                faces = false
                sendFace(code, com.chencohen.ptt.face.Expression.of(code)?.emoji ?: "")
            }
        }
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    Row(
        (if (bar) Modifier.fillMaxWidth().onSizeChanged { draft.rowWidth = it.width }.onGloballyPositioned { c ->
            val seat = draft.seatAt
            if (seat != null && seat.isAttached && c.isAttached) {
                val y = seat.localPositionOf(c, androidx.compose.ui.geometry.Offset(0f, c.size.height / 2f)).y
                if (kotlin.math.abs(y - draft.rowCentre) > 0.5f) draft.rowCentre = y
            }
        } else Modifier),
        // The wide pill grows upward, the options button staying at the bottom beside its first line's place.
        verticalAlignment = if (wide) Alignment.Bottom else Alignment.CenterVertically,
    ) {
    // The chat's options button at the line's start, in every chat whether Push shows or not (2026-12-04, hen: "the menu
    // should be always on the same row"); + right beside the writing bubble, which stays at my side (the end): "the
    // textbox should be most right ... near it from left the plus button". Laid out in the language's direction, so in
    // Hebrew it is the other way round (hen: "in right to left it should be reversed").
    // One bar: they fade with the bar as the keyboard comes, and aren't there to touch once it is up.
    val sidesHere = !bar || draft.barFade > 0.01f
    LocalChatOptions.current?.takeIf { sidesHere }?.let { ui ->
        Box((if (wide) Modifier.besideFullBubble(bubbleMaxWidth()) else Modifier).graphicsLayer { alpha = draft.sideShown() * (if (bar) draft.barFade else 1f) }) {
            OptionsButton(48.dp, ui, androidx.compose.ui.platform.LocalLayoutDirection.current)
        }
    }
    val besideBubble: @Composable () -> Unit = {
    val attach = actions.attach
    if (attach != null) {
        // + (2026-12-01, hen): in my face's old place, beside the writing bubble. Gallery, Camera, File, and my faces
        // (the tray above), which my face's button opened before.
        val plus = stringResource(if (draft.trayOpen) R.string.chat_close_selection else R.string.chat_attach)
        // In the wide pill a plain icon, 48 dp to touch; else round, beside the box.
        if (wide) Box(
            Modifier.size(48.dp).graphicsLayer { alpha = draft.sideShown() }.clip(androidx.compose.foundation.shape.CircleShape)
                .testTag("chat-attach")
                .clickable(role = Role.Button, onClickLabel = plus) { draft.toggleTray() },
            contentAlignment = Alignment.Center,
        ) { PlusIcon(draft.trayOpen, plus, 22.dp) }
        else Box(Modifier.padding(end = 8.dp).graphicsLayer { alpha = draft.sideShown() }) {
            Box(
                Modifier.size(40.dp).shadow(6.dp, androidx.compose.foundation.shape.CircleShape)
                    .background(LibraryColors.Raised, androidx.compose.foundation.shape.CircleShape)
                    .testTag("chat-attach")
                    .clickable(role = Role.Button, onClickLabel = plus) { draft.toggleTray() },
                contentAlignment = Alignment.Center,
            ) { PlusIcon(draft.trayOpen, plus, 18.dp) }
        }
    } else if (sendFace != null && myFace != null) {
        // My faces to send (2026-11-24, hen): my own face, a tap opens them above (where there is no + here).
        val label = stringResource(R.string.face_send)
        androidx.compose.foundation.Image(
            myFace, label, contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            modifier = Modifier.padding(end = 8.dp).size(40.dp).graphicsLayer { alpha = draft.sideShown() }.clickable(role = Role.Button, onClickLabel = label) { faces = !faces },
        )
    }
    }
    val sendDraft: () -> Unit = {
        val body = draft.text.trim()
        if (body.isNotEmpty()) {
            // Up in the chat, the draft's bubble becomes the message where it is (MyDraft): nothing flies.
            if (draft.lifted(said)) {
                draft.sending = body
                // The keyboard stays and so does an empty draft: once the message takes the bubble's row, a new empty
                // bubble opens under it, the chat moving up for it (2026-12-21, hen: "lets keep the keyboard open and all
                // messages move up to create a space for new draft bubble"). Empty, it shows them nothing (live typing).
                draft.sentEmpty = false
            } else {
                sent(body, draft.bounds)
                if (!wide) sends++
            }
            actions.send(body)
            actions.draft("", -1, -1)
            draft.text = ""
            draft.lastTyping = 0L
        }
    }
    draft.send = sendDraft
    if (bar) {
        val plusShown by androidx.compose.animation.core.animateFloatAsState(if (draft.barHang) 0f else 1f, androidx.compose.animation.core.tween(300), label = "plus aside")
        if (sidesHere && plusShown > 0.01f) Box(Modifier.padding(start = 8.dp).graphicsLayer { alpha = draft.barFade * plusShown; scaleX = 0.6f + 0.4f * plusShown; scaleY = scaleX }) { besideBubble() }
        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
    }
    // On one bar the pill ends short of Push (its half and a gap), on my side, whatever is beside Push.
    val pillWidth = with(density) {
        val half = if (draft.pushHalf > 0f) draft.pushHalf else BAR_PUSH_HALF.toPx()
        (draft.rowWidth / 2f - half - BAR_PILL_GAP.toPx()).coerceAtLeast(BAR_PILL_MIN.toPx()).toDp()
    }
    Box(if (bar) Modifier.width(pillWidth).testTag("chat-write-pill") else Modifier.weight(1f)) {
    // On one bar the field is never seen while it has the focus (my draft's bubble shows it), so neither are its handles.
    val selection = androidx.compose.foundation.text.selection.LocalTextSelectionColors.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.foundation.text.selection.LocalTextSelectionColors provides
            if (bar) androidx.compose.foundation.text.selection.TextSelectionColors(Color.Transparent, selection.backgroundColor) else selection,
    ) {
    ComposeBubble(
        draft.text, draft.editing, focus, {
            if (opens != null) opens() else {
                writing()
                draft.editing = true
            }
        },
        hint = if (bar) hintText else hint,
        opens = opens != null,
        // Up in the chat, my push's words are in its bubble; the box keeps its field (the keyboard stays).
        said = if (draft.lifts) null else said,
        focused = writing,
        modifier = Modifier.graphicsLayer {
            alpha = appear.value * draft.bubbleShown()
            val scale = 0.85f + 0.15f * appear.value
            scaleX = scale
            scaleY = scale
            // From my side: the end, the left in Hebrew.
            transformOrigin = sideOrigin(mine = true, rtl = rtl, y = 0.5f)
        },
        beside = if (bar || wide) ({}) else besideBubble,
        pill = if (pill) 1f else 0f,
        plus = if (wide) besideBubble else null,
        flown = flown,
        lineBreaker = { draft.breakLine = it },
        camera = if (wide) actions.camera?.let { camera -> { draft.trayOpen = false; camera() } } else null,
        lifted = draft.lifted(said) || draft.travelling,
        snapAway = draft.sending == null,
        caretAsk = draft.caretAsk,
        caretDone = { draft.caretAsk = null },
        focusChanged = {
            if (it != draft.focused) draft.sentEmpty = false
            draft.focused = it
            // Left empty: it rests again ("Write a message…", dashed), as it comes back down into the row.
            if (!it && draft.lifts && draft.text.isEmpty()) draft.editing = false
        },
        bubbleModifier = Modifier.onGloballyPositioned {
            val box = it.boundsInWindow()
            draft.boxAt = box
            draft.bounds = box
            if (said != null) saidBounds[0] = draft.bounds
        }.then(androidx.compose.ui.Modifier.onPlacedAt { c -> draft.onPlaced?.invoke(c) }),
        caret = { value, range ->
            draft.caret = range.start to range.end
            actions.draft(value, range.start, range.end)
        },
        change = { value ->
            draft.text = value
            // The first letter after a Send takes the box up as a new bubble; from then on it is the draft's, emptied or not.
            if (value.isNotEmpty()) draft.sentEmpty = false
            val now = System.currentTimeMillis()
            if (value.isBlank()) {
                if (draft.lastTyping != 0L) actions.typing(false)
                draft.lastTyping = 0L
            } else if (now - draft.lastTyping > 4_000) {
                actions.typing(true)
                draft.lastTyping = now
            }
        },
        send = sendDraft,
    )
    }
    }
    }
    }
}

/**
 * The chat's live side (2026-11-24, hen): which bursts it keeps as messages, who is live and waiting for this user's
 * floor, and whether both live becomes a call by itself.
 */
class ChatLive(
    /** Push-to-talk kept in this chat as messages: voice bursts, video bursts (voice messages always stay). */
    val keepVoice: Boolean = true,
    val keepVideo: Boolean = true,
    val liveWaiting: Set<String> = emptySet(),
    val autoCall: Boolean = false,
    /** A call is on (any chat): the camera is the call's; push-to-video takes it back when it ends. */
    val anyCall: Boolean = false,
    /** A call in this chat's talk room with this phone's camera on: the camera stays open for it. */
    val roomCallCamera: Boolean = false,
    /**
     * The live row (voice pills, video boxes) is drawn elsewhere, not in the chat (the floating chat: TalkBubble's
     * row at the top of the screen draws the chat's FloatingView row; refactor step 3, nothing is told by hand).
     */
    val liveElsewhere: Boolean = false,
)

/** A group's members' colours (hue indexes by user), for their bubbles, faces, names and live drafts. */
internal val LocalMemberHues = androidx.compose.runtime.compositionLocalOf<Map<String, Int>> { emptyMap() }

/** A group's members as this phone names them (ChatSlice.memberNames, by user), for the names over their messages. */
internal val LocalMemberNames = androidx.compose.runtime.compositionLocalOf<Map<String, String>> { emptyMap() }

/** [user] as this phone names them in the chat: the name given their contact, else their user name. */
@Composable
internal fun memberName(user: String): String = LocalMemberNames.current[user] ?: user

/**
 * The floating chat in two windows (2026-11-29, hen: "the textbox should be floating from the bottom with dismiss
 * button, the chat should enter from the top of the screen"): the conversation screen is composed once, in the card
 * at the top, and hands its writing bubble and buttons to [content], which the window at the bottom of the screen
 * draws. Two windows and not one over the whole screen, so the app in use between them still takes touches (Android
 * drops a touch that reaches another app through an overlay window's frame, docs/screens/notifications.md).
 */
internal class SplitBottom(
    /** × beside Push: the floating chat is sent away. */
    val close: () -> Unit,
    /**
     * The chat inside the floating bar's merged card (2026-12-03): the writing line alone, its Send at its end; no Push,
     * Silence or Hang up, which are the card's own.
     */
    val card: Boolean = false,
) {
    /** What the bottom window draws; null until the card has composed it. */
    val content = androidx.compose.runtime.mutableStateOf<(@Composable () -> Unit)?>(null)
    /**
     * The chat's rows and my draft, for the drawer's own list (MyDraft, 2026-12-21, hen): my draft's bubble at its end,
     * and the message it became in its place (its row's key).
     */
    val rows = androidx.compose.runtime.mutableStateOf<com.chencohen.ptt.messaging.ChatRows?>(null)
    val draft = androidx.compose.runtime.mutableStateOf<ChatDraft?>(null)
    /** The bottom window's focus and keyboard (the writing bubble is there), set by that window. */
    var focusManager: androidx.compose.ui.focus.FocusManager? = null
    var keyboard: androidx.compose.ui.platform.SoftwareKeyboardController? = null
}

/** The focus to clear: the bottom window's when split, else this window's. */
internal class SplitFocus(private val now: () -> androidx.compose.ui.focus.FocusManager) {
    fun clearFocus() = now().clearFocus()
}

/** The keyboard to show or hide: the bottom window's when split, else this window's. */
internal class SplitKeyboard(private val now: () -> androidx.compose.ui.platform.SoftwareKeyboardController?) {
    fun show() { now()?.show() }
    fun hide() { now()?.hide() }
}

/**
 * The writing bubble and the buttons under it, or [oneLine] side by side (the floating chat, 2026-11-29, hen: "it all
 * need be in one line"): the buttons as narrow as they are at the end, the bubble filling the rest with a grey outline,
 * both centred on the line. [content] gives the bubble first (none when it can't be written in), then the buttons.
 */
@Composable
private fun DraftLine(oneLine: Boolean, under: Modifier = Modifier, fills: Boolean = false, bar: ChatDraft? = null, content: @Composable () -> Unit) {
    // One bar ([bar], ChatDraft's pushCentre): the buttons' row, and the writing line over it with its row's middle on
    // Push's; the line keeps its field and focus wherever it is (with the keyboard up the row folds away under it).
    if (bar != null) return androidx.compose.runtime.CompositionLocalProvider(
        LocalDraftFills provides oneLine,
        LocalDraftBorder provides (if (oneLine) LibraryColors.Muted else LocalDraftBorder.current),
    ) {
        androidx.compose.ui.layout.Layout(content, Modifier.fillMaxWidth().then(under)) { measurables, constraints ->
            val loose = constraints.copy(minHeight = 0)
            val buttons = measurables.last().measure(loose)
            val line = if (measurables.size > 1) measurables.first().measure(loose) else null
            val pushAt = if (bar.pushCentre >= 0f) bar.pushCentre else buttons.height / 2f
            val rowAt = if (bar.rowCentre >= 0f) bar.rowCentre else (line?.height ?: 0) / 2f
            val dy = kotlin.math.round(pushAt - rowAt).toInt()
            val top = if (line != null) minOf(0, dy) else 0
            layout(constraints.maxWidth, buttons.height - top) {
                line?.place(0, dy - top)
                buttons.place(0, -top)
            }
        }
    }
    // [fills] (the merged card): the bubble the whole line, outlined as beside the floating chat's buttons.
    if (fills) return androidx.compose.runtime.CompositionLocalProvider(LocalDraftFills provides true, LocalDraftBorder provides LibraryColors.Muted) {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().then(under)) { content() }
    }
    if (!oneLine) return androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().then(under)) { content() }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalDraftFills provides true,
        LocalDraftBorder provides LibraryColors.Muted,
    ) {
        androidx.compose.ui.layout.Layout(content, Modifier.fillMaxWidth()) { measurables, constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val buttons = measurables.last().measure(loose)
            val draft = measurables.dropLast(1).firstOrNull()?.measure(loose.copy(maxWidth = (constraints.maxWidth - buttons.width).coerceAtLeast(0)))
            val height = maxOf(buttons.height, draft?.height ?: 0)
            val ltr = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr
            layout(constraints.maxWidth, height) {
                if (draft != null) draft.place(if (ltr) 0 else constraints.maxWidth - draft.width, (height - draft.height) / 2)
                buttons.place(if (ltr) constraints.maxWidth - buttons.width else 0, (height - buttons.height) / 2)
            }
        }
    }
}

/**
 * Hands [bottom] to [split]'s window, carrying what this screen set around it (the chat's direction, its colours, the
 * members' hues, who can hear), since that window's composition is another; [touched] counts its touches as the chat's.
 */
@Composable
private fun SplitBottomOut(split: SplitBottom, bottom: @Composable () -> Unit, touched: () -> Unit) {
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    val colours = com.chencohen.ptt.ui.style.carriedChatColors()
    val hues = LocalMemberHues.current
    val names = LocalMemberNames.current
    val hear = com.chencohen.ptt.ui.talk.LocalHear.current
    val now = androidx.compose.runtime.rememberUpdatedState(bottom)
    val directionNow = androidx.compose.runtime.rememberUpdatedState(direction)
    val coloursNow = androidx.compose.runtime.rememberUpdatedState(colours)
    val huesNow = androidx.compose.runtime.rememberUpdatedState(hues)
    val namesNow = androidx.compose.runtime.rememberUpdatedState(names)
    val hearNow = androidx.compose.runtime.rememberUpdatedState(hear)
    val touchedNow = androidx.compose.runtime.rememberUpdatedState(touched)
    val out: @Composable () -> Unit = remember(split) {
        val drawn: @Composable () -> Unit = {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalLayoutDirection provides directionNow.value,
                LocalMemberHues provides huesNow.value,
                LocalMemberNames provides namesNow.value,
                com.chencohen.ptt.ui.talk.LocalHear provides hearNow.value,
            ) {
                coloursNow.value {
                    Box(
                        Modifier.fillMaxWidth().pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                    if (e.changes.any { it.pressed && !it.previousPressed }) touchedNow.value()
                                }
                            }
                        },
                    ) { now.value() }
                }
            }
        }
        drawn
    }
    androidx.compose.runtime.SideEffect { if (split.content.value !== out) split.content.value = out }
    androidx.compose.runtime.DisposableEffect(split) { onDispose { if (split.content.value === out) split.content.value = null } }
}

/** [content] in member [who]'s colour, when the chat gives them one (a group). */
@Composable
internal fun MemberHue(who: String?, content: @Composable () -> Unit) {
    val hue = who?.let { LocalMemberHues.current[it] }
    if (hue == null) content() else com.chencohen.ptt.ui.style.TheirHue(hue, content)
}

/**
 * [compute] worked out off the main thread whenever [keys] change, so the main thread only draws (2026-11-29, hen:
 * "move every logic to the background thread, ui thread should only draw the ui"). The first value is worked out at
 * once, so the screen never opens empty; after that the last value stays shown until the new one is ready (a frame or
 * two), and a newer change cancels work that is out of date.
 */
@Composable
internal fun <T> rememberOffMain(vararg keys: Any?, compute: () -> T): T {
    val latest = androidx.compose.runtime.rememberUpdatedState(compute)
    val started = remember { booleanArrayOf(false) }
    var value by remember { mutableStateOf(compute()) }
    LaunchedEffect(*keys) {
        // The first run has the keys the first value was worked out with.
        if (!started[0]) { started[0] = true; return@LaunchedEffect }
        val work = latest.value
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { work() }
    }
    return value
}

/** A reply just sent from a writing box (key as ChatRows' SentBox): until it lands, the box shows as its chip. */
internal data class SentUi(val key: String, val root: String, val item: String, val text: String, val at: Long, val count: Int)

/**
 * A scroll of the reply box's own, which anyone else's scroll may preempt (a list's scrolls share one mutex, and each new
 * one cancels the one in progress): the preempted scroll is over, the caller goes on; only a real cancel of the caller
 * ends it (2026-12-02, hen: "when someone is live typing i can't reply to any message until i leave the chat and return").
 */
internal suspend fun keepingOn(scroll: suspend () -> Unit) {
    try { scroll() } catch (e: kotlinx.coroutines.CancellationException) { if (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive == false) throw e }
}

