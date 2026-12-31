package com.chencohen.ptt.messaging

import com.chencohen.ptt.crypto.CryptoEngine
import com.chencohen.ptt.crypto.CryptoException
import com.chencohen.ptt.crypto.DeviceAddress
import com.chencohen.ptt.crypto.SafetyNumber
import com.chencohen.ptt.discovery.KeptDiscovery
import com.chencohen.ptt.network.describe
import com.chencohen.ptt.relay.Envelope
import com.chencohen.ptt.relay.EnvelopeType
import com.chencohen.ptt.relay.FrameConnector
import com.chencohen.ptt.relay.PushKind
import com.chencohen.ptt.relay.RelaySocket
import com.chencohen.ptt.relay.Savers
import com.chencohen.ptt.relay.SavingBattery
import com.chencohen.ptt.relay.SavingBatteryFrame
import com.chencohen.ptt.relay.SocketState
import com.chencohen.ptt.settings.EnrolledDevice
import com.chencohen.ptt.settings.PttSettings
import com.chencohen.ptt.talk.BlobApi
import com.chencohen.ptt.talk.BlobException
import com.chencohen.ptt.talk.CatchUpMode
import com.chencohen.ptt.talk.ClipFiles
import com.chencohen.ptt.talk.MemoryClipFiles
import com.chencohen.ptt.talk.Talk
import com.chencohen.ptt.talk.TalkPrefs
import com.chencohen.ptt.talk.TalkUiState
import com.chencohen.ptt.talk.live.FullScreen
import com.chencohen.ptt.talk.live.FullScreenOpen
import com.chencohen.ptt.talk.live.PushEvent
import com.chencohen.ptt.util.SyncLock
import com.chencohen.ptt.util.locked
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.io.encoding.Base64
import kotlin.random.Random
import kotlin.time.Duration.Companion.days

/** What the messaging screens render: the keys, the connection, the contacts, the pair requests, the last texts. */
data class MessagingState(
    val keys: KeysState = KeysState.Unknown,
    val socket: SocketState = SocketState.Stopped,
    /** Paired contacts and the ones waiting to confirm, by name. */
    val contacts: List<Contact> = emptyList(),
    /** Pair requests waiting for the user, oldest first. */
    val requests: List<PairRequest> = emptyList(),
    /** The last text of each contact, by user (phase 2's test of the transport). */
    val lastMessages: Map<String, TextMessage> = emptyMap(),
    /** The device number of the last phone this one linked (it sent it the identity key); null when none yet. */
    val linkedDevice: Int? = null,
    /** Who made this user's picture, and their Let contacts make me a face switch (FaceGift; 2026-12-07, hen). */
    val myFace: MyFace = MyFace(),
    /** Contacts online now, or when last seen, by user (presence; only contacts who show theirs). */
    val presence: Map<String, UserPresence> = emptyMap(),
    /**
     * Whether each contact can hear a push, as shown (SteadyHear: a change shows once it held 2 s; 2026-11-27, hen:
     * the Do Not Disturb badge flickered while a phone kept reconnecting).
     */
    val hearShown: Map<String, com.chencohen.ptt.talk.Hear> = emptyMap(),
    /** Whether this phone's user can hear talk now (setHear; 2026-11-25, hen). */
    val hearNow: com.chencohen.ptt.talk.Hear = com.chencohen.ptt.talk.Hear.OK,
    /** Contacts typing to this user now: until when, milliseconds since 1970. */
    val typing: Map<String, Long> = emptyMap(),
    /**
     * Live typing from others (their setting): what each is writing now, by the same keys as [typing]; gone when the
     * message comes, the line is emptied, or after [Messaging.DRAFT_FOR] without a word.
     */
    val drafts: Map<String, Draft> = emptyMap(),
    /**
     * Texts being edited by their author right now (2026-11-24, hen), by message id: the text as it stands ([Draft.text]
     * null when the author keeps it hidden: only that it is being edited). Gone at the edit, its cancel, or after
     * [Draft.FRESH_MS] without a word.
     */
    val liveEdits: Map<String, LiveEdit> = emptyMap(),
    /** My photo series that can still grow ([com.chencohen.ptt.media.PhotoSeries]): its message, by chat. */
    val growing: Map<String, String> = emptyMap(),
    /** My messages with a photo that joined them and hasn't gone yet. */
    val joining: Set<String> = emptySet(),
    /** Their messages that more photos are being taken for now: by message id, when that was last said. */
    val photosComing: Map<String, Long> = emptyMap(),
    /** Contacts whose Talk screen or reply bubble for this chat is open now (HereContent): until when. */
    val here: Map<String, Long> = emptyMap(),
    /** Each contact's phones' app versions, as they told them (AboutContent): user → device → version and when. */
    val versions: Map<String, Map<Int, DeviceVersion>> = emptyMap(),
    /**
     * Contacts (a group's members: "chat/author") who have the chat with this user open and in view now, so what this
     * user sends is read at once (ViewingContent; 2026-11-24, hen: the read circle): until when.
     */
    val viewing: Map<String, Long> = emptyMap(),
    /** Contacts (a group's members: "chat/author") live and waiting for this user's floor in the chat now: until when. */
    val liveWaiting: Map<String, Long> = emptyMap(),
    /** How many texts from each contact aren't read yet. */
    val unread: Map<String, Int> = emptyMap(),
    /** Each conversation's texts, oldest first, by user (a group's by [Group.chat]). */
    val conversations: Map<String, List<TextMessage>> = emptyMap(),
    /** The groups this user is in, invited to, or was in (gone), oldest first. */
    val groups: List<Group> = emptyList(),
    /** Push-to-talk: who talks where, this phone's own talking, what plays. */
    val talk: TalkUiState = TalkUiState(),
    val talkSettings: TalkSettings = TalkSettings(),
    /** The live path: the room this phone is in, the last press-to-hear. */
    val live: com.chencohen.ptt.talk.LiveState = com.chencohen.ptt.talk.LiveState(),
    /** The call on this phone (phase 6); null when none. */
    val call: com.chencohen.ptt.calls.CallUi? = null,
    /**
     * Who has a picture (2026-11-24, hen), with its id, by user; this user's own under "". The picture itself:
     * [Messaging.picture].
     */
    val pictures: Map<String, String> = emptyMap(),
    /**
     * What the composer of each chat answers now (2026-11-28, hen: replies as sub-threads): set by a swipe on a message
     * or one picture, or Reply after a long press; the next text or face sent there is that reply.
     */
    val replying: Map<String, ReplyRef> = emptyMap(),
    /**
     * The chats whose next text, face or pictures I send go with sound even though the chat is busy (2026-12-16, hen;
     * the drawer's "Sound for the next message", [ChatBeeps]). This phone only, until sent or turned off.
     */
    val soundNext: Set<String> = emptySet(),
    /** The chats whose private messages are open now (2026-12-22, hen; [PrivateMessages]); in every other one they are covered. */
    val privateOpen: Set<String> = emptySet(),
    /**
     * What is on screen (refactor step 3, D8): the app in front, and the chat each surface shows (Messaging.showing,
     * start and stop). The floating window's content (FloatingStore) and "is this chat in front" read it.
     */
    val front: com.chencohen.ptt.talk.live.Front = com.chencohen.ptt.talk.live.Front(),
    /** The live talk full screen, open on a chat (refactor step 6: the app's LiveFull before), or null. */
    val fullScreen: com.chencohen.ptt.talk.live.FullScreenOpen? = null,
    /** Who may set the audio mode now (refactor step 6, P9): a call's, talk's, or nobody's ([Messaging.audioOwner]). */
    val audioOwner: com.chencohen.ptt.calls.AudioOwner = com.chencohen.ptt.calls.AudioOwner.NONE,
    /** Each contact's battery as they last shared it (BatteryContent; 2026-11-30, hen), by user. */
    val battery: Map<String, PeerBattery> = emptyMap(),
    /** Who saves battery now, this phone too (BatterySaver.kt; 2026-12-22, hen). */
    val saver: BatterySaver = BatterySaver(),
    /** Each contact's Talk volume as they told it on entering their chat (VolumeContent; 2026-12-13, hen), by user. */
    val volume: Map<String, PeerVolume> = emptyMap(),
    /** How each contact's phone would play my push, as it told it on my opening their chat (PhoneContent; 2026-12-31, hen), by user. */
    val phones: Map<String, PeerPhone> = emptyMap(),
    /** Each contact's home or driving status as they last shared it (StatusContent; 2026-12-05, hen), by user. */
    val status: Map<String, PeerStatus> = emptyMap(),
    /** This phone's own status and Wi-Fi, for Settings › Status. */
    val ownStatus: OwnStatus = OwnStatus(null, false, 0, 0),
    /** Who this phone is next to now (talk/Together.kt, 2026-12-10, hen): neither plays the other's voice. */
    val together: Map<String, com.chencohen.ptt.talk.Together> = emptyMap(),
    /** A short note that "together" began or ended (the echo caught, the other phone set it), shown for a few seconds. */
    val togetherNote: com.chencohen.ptt.talk.TogetherNote? = null,
)

/** Settings › Talk, and each chat's When I'm away. */
data class TalkSettings(
    val catchUp: CatchUpMode = CatchUpMode.SHORTEN_PAUSES,
    val stayConnected: Boolean = false,
    /** The conversation hardware buttons talk in; null: none. */
    val defaultChat: String? = null,
    val hardwareButtons: Boolean = false,
    /** Chats set to Notify only. */
    val notifyOnly: Set<String> = emptySet(),
    /**
     * Chats whose shared videos wait until the chat is opened: Download videos at once turned off on their page. The
     * switch is on by default (2026-12-04, hen: "use download videos immediately enabled by default"; it was off by
     * default from 2026-11-28), so every other chat's videos are fetched as soon as they come. Pictures always come at
     * once.
     */
    val videosLater: Set<String> = emptySet(),
    /** Contacts whose urgent pushes play through Do Not Disturb (their page; off unless turned on). */
    val urgentThroughDnd: Set<String> = emptySet(),
    /** Contacts whose urgent texts ring loudly (their page, under urgentThroughDnd; 2026-12-05, hen; [UrgentRing]). */
    val urgentLoud: Set<String> = emptySet(),
    /** How loud they ring: a share of the alarm volume's most ([UrgentRing.level]). */
    val urgentLoudLevel: Double = UrgentRing.DEFAULT_LEVEL,
    /** Kept calls already downloaded from the server (by id): their Download button is gone. */
    val downloadedCalls: Set<String> = emptySet(),
    /** Settings › Calls › Save calls (phase 6). */
    val saveCalls: com.chencohen.ptt.calls.SaveCalls = com.chencohen.ptt.calls.SaveCalls.OFF,
    /** Settings › Calls › Save calls › Download saved calls: a call this phone saved is fetched to the phone on its end. */
    val autoDownloadCalls: Boolean = false,
    /** Download saved calls only over Wi-Fi (default on). */
    val autoDownloadWifiOnly: Boolean = true,
    /** Download saved calls only while charging (default off). */
    val autoDownloadChargingOnly: Boolean = false,
    /** The chat on the Talk screen's stage last time; null: the latest. */
    val quickTalkPage: String? = null,
    /** The chats in the Talk screen's archive, with when each was archived ([ChatArchive]; this phone only). */
    val archived: Map<String, Long> = emptyMap(),
    /** Settings › Talk › Open Talk when someone talks to me: the screen turns on with that Talk screen (off by default). */
    val openOnTalk: Boolean = false,
    /**
     * Settings › Talk › Reply bubble over other apps (off by default): while the phone is in use, a burst shows a bar at
     * the bottom of the screen with the sender and a Talk button, for the burst and the reply window after it.
     */
    val replyBubble: Boolean = true,
    /**
     * Settings › Calls › Video: VP8 (standard) or H.265 (smaller and sharper; 2026-11-22, hen), offered only on a phone
     * with a hardware H.265 encoder. Phones that can't take H.265 get VP8 from the same sender (a backup codec).
     */
    val callVideo: com.chencohen.ptt.calls.CallVideo = com.chencohen.ptt.calls.CallVideo.H265,
    /** Push-to-video (2026-11-22, hen; off by default): a press on a Talk screen sends the camera too. */
    val pushVideo: Boolean = false,
    /** The reply bubble shows a burst's video (on by default; its Video switch turns it off). */
    val bubbleVideo: Boolean = true,
    /** Settings › Talk › Talk volume, on (on by default; TalkLoudness). */
    val unmuteForTalk: Boolean = true,
    /** Settings › Talk › Talk volume's level, a share of the media volume's most (TalkLoudness). */
    val talkVolume: Double = com.chencohen.ptt.talk.TalkLoudness.DEFAULT_SHARE,
    /** Settings › Talk › Urgent pushes at full volume (on by default; 2026-12-13, hen; TalkLoudness.urgent). */
    val urgentFullVolume: Boolean = true,
    /** Its level, a share of the most of the volume talk plays on (the most unless lowered). */
    val urgentVolume: Double = com.chencohen.ptt.talk.TalkLoudness.DEFAULT_URGENT_SHARE,
    /** Settings › Talk › Contacts see my Talk volume (on by default; 2026-12-13, hen; PeerVolume.kt). */
    val shareTalkVolume: Boolean = true,
    /** Settings › Talk › Contacts see where Talk plays (on by default; 2026-12-31, hen; PeerPhone.kt). */
    val shareTalkOutput: Boolean = true,
    /** Settings › Talk › Boost voice (off by default; VoiceBoost). */
    val boostVoice: Boolean = false,
    /**
     * Settings › Talk › Play voice on (2026-12-08, hen): the call volume on the speaker by default; or the assistant's
     * volume (Samsung's mixer calls it "Digital assistant"); or media's, as before.
     */
    val talkOutput: com.chencohen.ptt.talk.TalkOutput = com.chencohen.ptt.talk.TalkOutput.CALL,
    /** Settings › Talk › Keep the microphone ready while Push shows (off by default, see PttSettings.keepMicReady). */
    val keepMicReady: Boolean = false,
    /** Settings › Talk › Lower other audio while someone talks (on by default; TalkDuck). */
    val lowerOthersForTalk: Boolean = true,
    /** Settings › Talk › Write out my missed pushes (on by default; 2026-11-30, hen; PushTexts). */
    val writeOutPushes: Boolean = true,
    /**
     * Settings › Talk › Send my pushes as text (on by default; 2026-12-10, hen: "it should be enabled on the sender"):
     * while I hold Push my phone writes my words and sends them live, and on release they land as a text with my voice.
     */
    val pushWords: Boolean = true,
    /**
     * Settings › Talk › Enter sends the message (on by default; 2026-12-26, hen: "when enabled, the enter button on the
     * keyboard is sent and in the textbox is breakline. when disabled is other way"): this phone only.
     */
    val enterSends: Boolean = true,
    /**
     * Settings › Talk › Pictures and videos as squares (on by default; 2026-12-31, hen: "everything should fallback to square
     * by default"): how this phone's chats show those whose sender chose nothing and cropped nothing (ChatShape).
     */
    val squares: Boolean = true,
    /** A chat's own My pushes as text (its page and options drawer); a chat not in it follows [pushWords]. */
    val pushWordsFor: Map<String, Boolean> = emptyMap(),
    /** Settings › Talk › Speech language: [com.chencohen.ptt.talk.SpeechLanguages.PHONE] (the phone's language, the default; 2026-12-01, hen), or a language's code. */
    val speechLanguage: String = com.chencohen.ptt.talk.SpeechLanguages.PHONE,
    /** A chat's own Speech language (its page; a chat not in it follows [speechLanguage]): a language's code. */
    val speechLanguageFor: Map<String, String> = emptyMap(),
    /** Settings › Calls › Ringtone: Talk's soft chime (the default; 2026-11-22, hen), or the phone's own ringtone. */
    val softRing: Boolean = true,
    /** Settings › Notifications › Message sound: Talk's soft chime (the default; 2026-11-22, hen), or the phone's sound. */
    val softMessage: Boolean = true,
    /** Call settings › Advanced › Show video stats (off by default; 2026-11-22, hen): a Stats button in video calls. */
    val videoStats: Boolean = false,
    /** Settings › Talk › Quick reply window (on by default; 2026-11-23, hen): a message shows its chat over other apps. */
    val quickReply: Boolean = true,
    /**
     * A chat's own Floating chat choice, against [quickReply] (2026-12-04, hen: the chat's options, "the first option is
     * the global setting, the second option is the inverse"); a chat not here follows Settings. Read through
     * [quickReplyIn]. Off for a chat: its messages come as notifications only.
     */
    val quickReplyFor: Map<String, Boolean> = emptyMap(),
    /** Settings › Talk › Don't turn the screen on when battery is low (on by default; 2026-11-23, hen): under 20%, not charging. */
    val lowBatteryNoWake: Boolean = true,
    /**
     * Settings › Privacy › Live typing (2026-11-23, hen; off by default): what is written in a chat goes to the
     * contact as it is written, deletions too, before Send.
     */
    val liveTyping: Boolean = true,
    /** Live typing to each contact or group, its own switch (2026-11-23, hen; off unless turned on there). */
    val liveTypingFor: Map<String, Boolean> = emptyMap(),
    /**
     * Each chat's Send quietly or Send urgent now (2026-12-01, hen: the options button; [ChatTones]): local, expires by
     * itself. Read through [ChatTones.mode], never directly: an expired one is still here until the next write.
     */
    val tones: Map<String, ChatTone> = emptyMap(),
    /**
     * Each chat's Private sending (2026-12-22, hen; [PrivateMessages]). Read through [PrivateMessages.active], as [tones].
     * This phone only.
     */
    val privates: Map<String, PrivateSending> = emptyMap(),
    /**
     * Each chat's Whisper level, percent of their phone's full loudness (2026-12-16, hen; [Whisper]): 10, 20 or 30,
     * remembered while Whisper is off too; a chat not here has [Whisper.DEFAULT_LEVEL]. This phone only.
     */
    val whisperLevels: Map<String, Int> = emptyMap(),
    /**
     * "Tell me when" (2026-12-17, hen; [TellWhen]): each chat's one-time asks, It arrives and Dana reads, until they
     * fire or are turned off. This phone only; nothing is sent, the other side is never told.
     */
    val tellArrives: Map<String, TellAsk> = emptyMap(),
    val tellReads: Map<String, TellAsk> = emptyMap(),
    /** The chats whose "Show I've read" is off: no read receipt goes to them (2026-12-01, hen). */
    val hideRead: Set<String> = emptySet(),
    /**
     * Settings › Privacy › Show I've read in new chats (2026-12-06, hen: the settings reorganization; on by default):
     * off, a chat without its own choice sends no read receipts. As [liveTyping], turning it off doesn't change the
     * chats there are: they are kept in [readKnown] and go on showing. Read through [showsReadTo].
     */
    val showReadNew: Boolean = true,
    /** The chats there were when [showReadNew] was turned off, and those whose own Show I've read was turned on. */
    val readKnown: Set<String> = emptySet(),
    /**
     * The chats whose "Show talk button" is off (2026-12-04, hen: "hide the push button from chat so i don't send my
     * mistake audio"): no Push under the chat, its bar gone; Talk mode and the floating bar keep theirs. On by default.
     */
    val hidePush: Set<String> = emptySet(),
    /**
     * The chats whose messages come without sound now, until when (2026-12-02, hen: the options card's Messages tile,
     * [ChatSilences]); an urgent one still sounds. Read through [ChatSilences.messagesSilenced]: an ended one stays
     * until the next write.
     */
    val silencedMessages: Map<String, Long> = emptyMap(),
    /** Each chat's chosen duration of its silence ([SilenceLength]; until turned off when not here). */
    val silenceLengths: Map<String, Int> = emptyMap(),
    /**
     * What each contact's phone said about my urgent pushes (AboutContent.urgentOk): true, they come through its Do Not
     * Disturb; false, they don't (the options card's Urgent is greyed). Not here: not said. Theirs to say: read only,
     * [Messaging.setTalkSettings] never writes it.
     */
    val urgentFrom: Map<String, Boolean> = emptyMap(),
    /** The chats there were when [liveTyping] (the default for new ones) was turned on: they keep their own choice. */
    val liveTypingKnown: Set<String> = emptySet(),
    /** Settings › Storage › Cache limit, in GB (2026-11-28, hen: 10 by default, 1 at least). */
    val mediaCacheGb: Int = 10,
    /** Settings › Storage › Clear the cache when the phone has less than 2 GB free (on by default). */
    val clearCacheWhenLow: Boolean = true,
    /** Settings › Storage › Stream original videos: played from the server, none kept here (off by default). */
    val streamVideos: Boolean = false,
    /**
     * Settings › Storage › Upload my originals (2026-12-06, hen): what I share goes up to the server by itself, so it
     * opens with my phone off. Off (the default, 2026-12-06, hen): an original goes up only when someone asks.
     */
    val uploadOriginals: Boolean = false,
    /**
     * Settings › Storage › Upload my original pictures (2026-12-11, hen: "images should upload the original by
     * default"): a picture's original goes up at once, on any network, so it opens sharp for everyone. On by default;
     * [uploadOriginals] is then for videos and files only.
     */
    val uploadPictures: Boolean = true,
    /**
     * Settings › Storage › Where my pictures were taken (2026-12-26, hen: "the preview in talk will also have the
     * location", for everyone in the chat): what is sent from here on says where. On by default; off, the originals
     * go without it too.
     */
    val sendPlaces: Boolean = true,
    /** Settings › Storage › Only on Wi-Fi while charging (2026-12-06, hen: on by default); off, at once on any network. */
    val uploadWifiCharging: Boolean = true,
    /** Settings › Storage › When someone asks for an original (2026-12-06, hen): one of [com.chencohen.ptt.media.RequestedOriginals]. */
    val requestedOriginals: Int = com.chencohen.ptt.media.RequestedOriginals.WIFI_OR_CHARGING,
    /**
     * Settings › Storage › Get original videos at once (2026-11-28, hen: "download the original video is disabled by
     * default, add option in settings to request the original video automatically"): off, a video opened full screen
     * plays its preview, and its original comes only when asked for there.
     */
    val originalVideosAtOnce: Boolean = false,
    /**
     * A chat's own Original videos (its page, 2026-11-28, hen: "add download original video settings in contact
     * settings screen, respect global, on, off"): true or false there; a chat not in it follows [originalVideosAtOnce].
     */
    val originalVideosFor: Map<String, Boolean> = emptyMap(),
    /**
     * Tell people when I mute them (2026-11-29, hen: "the user should know he is being mute"; "'tell people I mute
     * them' enabled by default"): Mute, Hang up and Dismiss send talkDismissed to the chat's talkers. Off, they are
     * muted here all the same and told nothing.
     */
    val tellMuted: Boolean = true,
    /** A chat's own choice for it (its page: As in Settings, On, Off); a chat not in it follows [tellMuted]. */
    val tellMutedFor: Map<String, Boolean> = emptyMap(),
    /**
     * Voice or Video per contact or group (2026-11-23, hen: "remember that setting for that contact"): what the Talk
     * screen's and the reply bubble's Voice | Video chose last for it; [pushVideo] for one never chosen.
     */
    val videoFor: Map<String, Boolean> = emptyMap(),
    /**
     * Chat direction per contact or group (2026-11-24, hen): [ChatDirection.FOLLOW] (the phone's; the default),
     * [ChatDirection.RTL] or [ChatDirection.LTR]. This phone's only; never sent.
     */
    val directionFor: Map<String, Int> = emptyMap(),
    /**
     * Chat colours per contact or group (2026-11-27, hen: "customize the two colors of a chat screen messages"): my
     * bubbles' and theirs, as ChatColors swatch indexes ([mine, theirs], -1 the default); under [brightKey], the bubbles'
     * brightness ([light, dark] in hundredths). As this phone chose them; the others in the chat are told ([colorsSaid]).
     */
    val colorsFor: Map<String, List<Int>> = emptyMap(),
    /** When this phone chose each of [colorsFor] (ms, the same keys): a synced choice that came later wins. */
    val colorsAt: Map<String, Long> = emptyMap(),
    /**
     * The colours each contact chose for our chat and synced (2026-11-27, hen: "sync it with other person phone so same
     * person will be as the same color on both phone"), already as this phone sees them: [mine, theirs, when (ms)], so
     * what they chose for their own bubbles is "their messages" here. A group member's, in their words, under
     * "chat>member"; a chat's brightness ([light, dark, when]) under its [brightKey], and what someone's Settings has for
     * every chat, in their words, under "*>user" and "*bright>user" ("*>chat>member" in a group).
     */
    val colorsSynced: Map<String, List<Long>> = emptyMap(),
    /**
     * The contacts whose Respect synced colours is off (2026-11-27, hen: "enabled by default", and "i thought the
     * respect colors is per contact setting"): their synced colours don't show here, mine stay (mine are still sent).
     */
    val ignoreSyncedFrom: Set<String> = emptySet(),
    /**
     * Push-to-talk kept in the chat as messages (2026-11-24, hen): voice and video each per chat, off by default; off,
     * a burst leaves only a muted line once it ends. Voice messages from the mic button always stay.
     */
    val keepVoice: Set<String> = emptySet(),
    val keepVideo: Set<String> = emptySet(),
    /** Both sides hands-free in the chat becomes a video call after 10 s, without asking (off by default). */
    val bothLiveCall: Set<String> = emptySet(),
    /**
     * Share my battery (2026-11-30, hen: "set in chat settings to allow share my battery"): the contacts this user's
     * battery goes to, each turned on on its own page; off by default.
     */
    val batteryShare: Set<String> = emptySet(),
    /**
     * Settings › Talk › Battery (2026-12-22, hen: "each user handles their own battery saving strategy, not me"): at 15%
     * or less and not charging this phone saves its battery ([SaverRules]), and contacts may connect it all the same.
     * Both on by default.
     */
    val saveOwnBattery: Boolean = true,
    val connectAnyway: Boolean = true,
    /**
     * Show their battery in the chat header (2026-12-01, hen; off by default): the contacts whose shared battery shows
     * there always, not only at 10% or less.
     */
    val batteryHeader: Set<String> = emptySet(),
    /**
     * A group's header faces with what each member shares with me in our own chat (2026-12-06, hen: "add an option in
     * group settings to show the battery on avatars, enabled by default"; "also include home or driving status"): the
     * groups it is turned off for. Nothing goes to the group: it is the reading this phone already has from each
     * member's own chat.
     */
    val groupFacesOff: Set<String> = emptySet(),
    /** The groups whose faces show the battery only at 15% or less (2026-12-06, hen: "show the battery only on 15 percent or lower"). */
    val groupFacesLow: Set<String> = emptySet(),
    /** Share when I'm home (2026-12-05, hen; Status.kt): the contacts told while this phone is on the home Wi-Fi; off by default. */
    val homeShare: Set<String> = emptySet(),
    /** Share when I'm driving (2026-12-05, hen): the contacts told while Android Auto is connected; off by default. */
    val drivingShare: Set<String> = emptySet(),
    /** Settings › Status › Home Wi-Fi, by name ("" none): kept on this phone, never sent. */
    val homeWifi: String = "",
    /**
     * A live location of mine stops by itself (2026-12-31, hen; location/LocationSharing): when we are in the same place
     * for 2 minutes, and when this phone gets home ([homeWifi]). Both on by default.
     */
    val locationStopsMet: Boolean = true,
    val locationStopsHome: Boolean = true,
    /** Whose whole paths the live map draws, in every chat: as they were left on this phone. */
    val locationPaths: com.chencohen.ptt.location.MapPaths = com.chencohen.ptt.location.MapPaths(),
    /** The live map turns with the phone, so what is ahead is up; as it was left on this phone. */
    val locationTurns: Boolean = false,
    /** Settings › Privacy › Street maps: off, a map asks nobody for its streets and is drawn without them. */
    val streetMaps: Boolean = true,
) {
    /** [chat]'s shared [battery] as its header shows it: always with [batteryHeader] on, else only while low; null: none. */
    fun headerBattery(chat: String, battery: PeerBattery?, now: Long): PeerBattery? =
        battery?.takeIf { chat in batteryHeader || it.low(now) }

    /** Whether [group]'s header shows its members' shared battery, home and driving on their faces (on unless turned off). */
    fun groupFaces(group: String): Boolean = Group.idOf(group) != null && group !in groupFacesOff

    /** A member's shared [battery] as [group]'s header faces show it: always, or only at 15% or less; null: none. */
    fun faceBattery(group: String, battery: PeerBattery?, now: Long): PeerBattery? =
        battery?.takeIf { groupFaces(group) && (group !in groupFacesLow || it.lowFor(BatteryRules.FACES_LOW, now)) }

    /** Whether [clip]'s burst in [chat] stays as a message (voice messages always do). */
    fun keeps(chat: String, clip: Clip): Boolean = clip.kind == ClipKind.VOICE || clip.keptBlobs.isNotEmpty() || clip.text != null || (if (clip.video) chat in keepVideo else chat in keepVoice)

    /** [chat]'s direction (ChatDirection). */
    fun directionOf(chat: String): Int = directionFor[chat] ?: ChatDirection.FOLLOW

    /** [chat]'s colours as chosen on this phone ([GLOBAL_COLORS]: Settings' for every chat); -1 is "like everyone". */
    fun chosenColorsOf(chat: String): Pair<Int, Int> = colorsFor[chat]?.let { (it.getOrNull(0) ?: -1) to (it.getOrNull(1) ?: -1) } ?: (-1 to -1)

    /**
     * When this phone chose [key] of [colorsFor]; 0 for never. One chosen before the times were kept counts as the
     * oldest choice there is.
     */
    private fun atOf(key: String): Long = colorsAt[key] ?: if (key in colorsFor) 1L else 0L

    /**
     * [chat]'s own colours: the contact's synced ones when they chose after this phone did (and synced colours are
     * respected), else this phone's choice; -1 is "like everyone".
     */
    fun ownColorsOf(chat: String): Pair<Int, Int> {
        if (Group.idOf(chat) != null) return groupColorsOf(chat)
        val synced = colorsSynced[chat]?.takeIf { chat !in ignoreSyncedFrom && it.size >= 3 }
        if (synced != null && synced[2] > atOf(chat)) return synced[0].toInt() to synced[1].toInt()
        return chosenColorsOf(chat)
    }

    /**
     * Group [chat]'s colours (2026-11-27, hen: "it also should be working in groups"): mine as I chose them; theirs (the
     * members without a colour of their own) the newest "their messages" chosen in the group, by me or by a member who
     * synced it (while synced colours are respected there). A member's "Like everyone" there is no choice for the others.
     */
    private fun groupColorsOf(chat: String): Pair<Int, Int> {
        val mine = chosenColorsOf(chat)
        if (chat in ignoreSyncedFrom) return mine
        val newest = membersSynced(chat).values.filter { it[1] >= 0 }.maxByOrNull { it[2] }
        return if (newest != null && newest[2] > atOf(chat)) mine.first to newest[1].toInt() else mine
    }

    /** What each member of group [chat] synced there, in their words: member → [mine, theirs, when]. */
    private fun membersSynced(chat: String): Map<String, List<Long>> =
        colorsSynced.filterKeys { it.startsWith("$chat>") }.filterValues { it.size >= 3 }.mapKeys { it.key.substringAfter('>') }

    /** [member]'s own colour in group [chat], as they synced it there or for every chat; -1 for none (or not respected there). */
    fun memberOwnColor(chat: String, member: String): Int =
        if (chat in ignoreSyncedFrom) -1
        else (membersSynced(chat)[member]?.get(0)?.takeIf { it >= 0 } ?: colorsSynced["$GLOBAL_COLORS>$chat>$member"]?.getOrNull(0))?.toInt() ?: -1

    /**
     * What is chosen in Settings for every chat ([key]: [GLOBAL_COLORS] or its [brightKey]), by me and by whoever is in
     * [chat] and synced it (2026-12-22, hen: "every chat screen of every user will look the same"), newest first: each
     * in its chooser's words, with whether it is mine. Two chosen at the same time come in the same order on every phone.
     */
    private fun everyChatChoices(chat: String, key: String): List<Pair<Boolean, List<Long>>> {
        val mine = colorsFor[key]?.let { listOf(true to listOf((it.getOrNull(0) ?: -1).toLong(), (it.getOrNull(1) ?: -1).toLong(), atOf(key))) }.orEmpty()
        val theirs = if (chat == GLOBAL_COLORS || chat in ignoreSyncedFrom) emptyList() else {
            // A group's are kept for that group, each member's.
            (if (Group.idOf(chat) == null) listOfNotNull(colorsSynced["$key>$chat"]) else colorsSynced.filterKeys { it.startsWith("$key>$chat>") }.values)
                .filter { it.size >= 3 }.map { false to it }
        }
        return (mine + theirs).sortedWith(compareByDescending<Pair<Boolean, List<Long>>> { it.second[2] }.thenByDescending { it.second[0] }.thenByDescending { it.second[1] })
    }

    /**
     * [chat]'s own bubble brightness ([light, dark] in hundredths, -1 "like everyone"), the newest chosen for it by
     * anyone in it (mine alone while synced looks aren't respected there), or null for none.
     */
    fun ownBrightOf(chat: String): List<Int>? {
        val key = brightKey(chat)
        val mine = colorsFor[key]
        if (chat == GLOBAL_COLORS || chat in ignoreSyncedFrom) return mine
        val newest = (if (Group.idOf(chat) == null) listOfNotNull(colorsSynced[key]) else colorsSynced.filterKeys { it.startsWith("$key>") }.values)
            .filter { it.size >= 3 }.maxWithOrNull(compareBy({ it[2] }, { it[0] }, { it[1] }))
        if (newest == null || newest[2] <= atOf(key)) return mine
        return listOf(newest[0].toInt(), newest[1].toInt()).takeIf { it != listOf(-1, -1) }
    }

    /** The brightness [chat] takes where it has none of its own: the newest in anyone's Settings; -1 the default. */
    fun everyBrightOf(chat: String): List<Int> {
        val all = everyChatChoices(chat, brightKey(GLOBAL_COLORS))
        return listOf(0, 1).map { side -> all.firstOrNull { it.second[side] >= 0 }?.second?.get(side)?.toInt() ?: -1 }
    }

    /** [chat]'s bubble brightness as shown ([light, dark] in hundredths, -1 the default), or null for the default. */
    fun brightOf(chat: String): List<Int>? {
        val own = ownBrightOf(chat)
        val every = everyBrightOf(chat)
        return listOf(0, 1).map { side -> own?.getOrNull(side)?.takeIf { it >= 0 } ?: every[side] }.takeIf { it != listOf(-1, -1) }
    }

    /**
     * With [chat]'s own bubble brightness ([light], [dark] in hundredths; -1 "like everyone"; both -1 takes it out),
     * chosen [at] (ms), or just now ([JUST_NOW], until it is stamped).
     */
    fun withBright(chat: String, light: Int, dark: Int, at: Long = JUST_NOW): TalkSettings {
        val key = brightKey(chat)
        return copy(
            colorsFor = if (light < 0 && dark < 0) colorsFor - key else colorsFor + (key to listOf(light, dark)),
            colorsAt = colorsAt + (key to at),
        )
    }

    /**
     * [chat]'s colours as shown: its own, each one "like everyone" (-1) taking Settings' for every chat (2026-11-27,
     * hen: "add this as global settings for all contacts"), mine or the contact's, whoever chose last (2026-12-22); -1
     * left means the default look. In a group mine are my own: each member's are theirs ([memberHues]).
     */
    fun colorsOf(chat: String): Pair<Int, Int> {
        val own = ownColorsOf(chat)
        if (Group.idOf(chat) != null) {
            val all = chosenColorsOf(GLOBAL_COLORS)
            return (if (own.first >= 0) own.first else all.first) to (if (own.second >= 0) own.second else all.second)
        }
        val all = everyChatChoices(chat, GLOBAL_COLORS)
        // Theirs are in their words: their "my messages" are my "their messages".
        fun every(mine: Boolean) = all.map { (isMine, c) -> c[if (isMine == mine) 0 else 1] }.firstOrNull { it >= 0 }?.toInt() ?: -1
        return (if (own.first >= 0) own.first else every(true)) to (if (own.second >= 0) own.second else every(false))
    }

    /**
     * Each member's colour in group [chat] (2026-11-27, hen: "in group chat there should be color for every contact";
     * 2026-12-04, hen: "doesn't all members are with different colors? and that it synced with all members?"), for
     * [members], everyone in the group, [me] too. The same on every member's phone, with nothing more to sync: what a
     * member chose for their own messages there (synced to the group; mine as I chose it), or in their Settings for every
     * chat (2026-12-22); else one of the five hues
     * besides my green, dealt out in the order of the members' names from a place the group's id picks, skipping the
     * ones members chose, so every member has a different one while there are enough. Not the contact page's colour,
     * nor the group's "their messages", which would differ from phone to phone or make everyone alike.
     */
    fun memberHues(chat: String, members: List<String>, me: String): Map<String, Int> {
        val hues = CHAT_HUES
        val sorted = (members + me).distinct().sorted()
        fun own(m: String) = if (m == me) chosenColorsOf(chat).first.takeIf { it >= 0 } ?: chosenColorsOf(GLOBAL_COLORS).first else memberOwnColor(chat, m)
        val chosen = sorted.map { own(it) }.filter { it >= 0 }.map { it % hues }.toSet()
        val others = (0 until hues).filter { it != DEFAULT_MINE_HUE }
        val free = others.filter { it !in chosen }.ifEmpty { others }
        // The same number on every phone (String.hashCode's sum, written out so no platform can differ).
        val start = (chat.fold(0) { h, c -> 31 * h + c.code } and 0x7fffffff) % free.size
        var next = 0
        return sorted.associateWith { m ->
            val own = own(m)
            if (own >= 0) own % hues else free[(start + next++) % free.size]
        }
    }

    /** With [chat]'s colours set (both default takes them out), chosen [at] (ms), or just now ([JUST_NOW], until it is stamped). */
    fun withColors(chat: String, mine: Int, theirs: Int, at: Long = JUST_NOW): TalkSettings = copy(
        colorsFor = if (mine < 0 && theirs < 0) colorsFor - chat else colorsFor + (chat to listOf(mine, theirs)),
        colorsAt = colorsAt + (chat to at),
    )

    /** The keys of [colorsFor] chosen since [before]: changed, or chosen again (over a synced choice, say). */
    internal fun colorsChosenSince(before: TalkSettings): Set<String> =
        (before.colorsFor.keys + colorsFor.keys).filter { before.colorsFor[it] != colorsFor[it] }.toSet() + colorsAt.filterValues { it == JUST_NOW }.keys

    /** How [chat] looks as this phone chose it, for the others in it; null while nothing was ever chosen. */
    internal fun colorsSaid(chat: String): ColorsContent? {
        val every = brightKey(GLOBAL_COLORS)
        val (mine, theirs) = chosenColorsOf(chat)
        val (allMine, allTheirs) = chosenColorsOf(GLOBAL_COLORS)
        val bright = colorsFor[brightKey(chat)]
        val all = colorsFor[every]
        return ColorsContent(
            mine, theirs, atOf(chat), bright?.getOrNull(0) ?: -1, bright?.getOrNull(1) ?: -1, atOf(brightKey(chat)),
            allMine, allTheirs, atOf(GLOBAL_COLORS), all?.getOrNull(0) ?: -1, all?.getOrNull(1) ?: -1, atOf(every),
        ).takeIf { it != ColorsContent() }
    }

    /** With [key]'s synced choice ([first], [second], [at]), if there is one and it is newer than the one before. */
    private fun withNewer(key: String, first: Int, second: Int, at: Long): TalkSettings =
        if (at <= 0 || at <= (colorsSynced[key]?.getOrNull(2) ?: 0L)) this
        else copy(colorsSynced = colorsSynced + (key to listOf(first.toLong(), second.toLong(), at)))

    /** With what [who]'s Settings has for every chat ([said], in their words); [who] is a contact, or "group>member". */
    private fun withEverySynced(who: String, said: ColorsContent): TalkSettings =
        withNewer("$GLOBAL_COLORS>$who", hue(said.allMine), hue(said.allTheirs), said.allAt)
            .withNewer("${brightKey(GLOBAL_COLORS)}>$who", shade(said.allLight), shade(said.allDark), said.allBrightAt)

    private fun hue(i: Int) = i.coerceIn(-1, 11)
    private fun shade(v: Int) = v.coerceIn(-1, 100)

    /** With what [member] synced in group [chat] ([said], in their words), each part if newer than before. */
    internal fun withGroupSynced(chat: String, member: String, said: ColorsContent): TalkSettings =
        withNewer("$chat>$member", hue(said.mine), hue(said.theirs), said.at)
            .withNewer("${brightKey(chat)}>$member", shade(said.light), shade(said.dark), said.brightAt)
            .withEverySynced("$chat>$member", said)

    /** With what [contact] synced for our chat ([said], in their words: its "mine" is their bubbles), each part if newer than before. */
    internal fun withSynced(contact: String, said: ColorsContent): TalkSettings =
        withNewer(contact, hue(said.theirs), hue(said.mine), said.at)
            .withNewer(brightKey(contact), shade(said.light), shade(said.dark), said.brightAt)
            .withEverySynced(contact, said)

    /** With [chat]'s direction set ([ChatDirection.FOLLOW] takes it out). */
    fun withDirection(chat: String, direction: Int): TalkSettings =
        copy(directionFor = if (direction == ChatDirection.FOLLOW) directionFor - chat else directionFor + (chat to direction))

    /**
     * Whether what is written to [chat] goes live: its own switch; one never set follows Settings › Privacy › Live
     * typing only if it came after that was turned on (turning it on never switches on the chats there were).
     */
    /** Whether [chat] is told what this phone read: its own Show I've read, else Settings' default for new chats. */
    fun showsReadTo(chat: String): Boolean = chat !in hideRead && (showReadNew || chat in readKnown)

    fun liveTypingTo(chat: String): Boolean = liveTypingFor[chat] ?: (liveTyping && chat !in liveTypingKnown)

    /** Whether my held pushes in [chat] go out as text too: its own choice, else Settings › Talk › Send my pushes as text. */
    fun pushWordsTo(chat: String): Boolean = pushWordsFor[chat] ?: pushWords

    /** Whether a message in [chat] may open the floating chat: its own choice, else Settings › Talk › Quick reply window. */
    fun quickReplyIn(chat: String): Boolean = quickReplyFor[chat] ?: quickReply

    /** Whether a press to [chat] sends the camera too. */
    fun pushVideoFor(chat: String?): Boolean = chat?.let { videoFor[it] } ?: pushVideo

    /** [chat]'s Voice | Video set to [video]. */
    fun withVideoFor(chat: String, video: Boolean): TalkSettings = copy(videoFor = videoFor + (chat to video))

    /** Whether a video in [chat] asks for its original as it opens: the chat's own choice, else Settings'. */
    /** [chat]'s shared videos are fetched as soon as they come (Download videos at once, on unless turned off). */
    fun videosAtOnceIn(chat: String): Boolean = chat !in videosLater

    fun originalVideosIn(chat: String?): Boolean = chat?.let { originalVideosFor[it] } ?: originalVideosAtOnce

    /** Whether [chat]'s talkers are told when I mute them: the chat's own choice, else Settings'. */
    fun tellsMuted(chat: String): Boolean = tellMutedFor[chat] ?: tellMuted

    /** The language [chat]'s voice is written out in, on a phone set to [phoneLanguage] (a code such as "he"). */
    fun speechLanguageIn(chat: String, phoneLanguage: String): com.chencohen.ptt.talk.SpeechLanguage =
        com.chencohen.ptt.talk.SpeechLanguages.of(speechLanguage, speechLanguageFor[chat], phoneLanguage)

    /** The languages anything is written out in here: Settings' and each chat's own; their models are the ones to have. */
    fun speechLanguagesInUse(phoneLanguage: String): Set<com.chencohen.ptt.talk.SpeechLanguage> =
        setOf(com.chencohen.ptt.talk.SpeechLanguages.of(speechLanguage, null, phoneLanguage)) +
            speechLanguageFor.values.mapNotNull { com.chencohen.ptt.talk.SpeechLanguages.parse(it) }
}

/** A draft written live by someone ([MessagingState.drafts]): its text and when it last changed. */
/** A contact's phone's app version as it told it, and when (ms). */
data class DeviceVersion(val version: String, val at: Long)

/** TalkSettings.colorsFor's key for Settings' chat colours, for every chat. */
const val GLOBAL_COLORS = "*"

/** [TalkSettings.colorsAt] of a choice just made, until setTalkSettings stamps it with the time: newer than any. */
internal const val JUST_NOW = Long.MAX_VALUE

/** The chat hues the colour cards offer (orange, lime, green, blue, violet, pink). */
const val CHAT_HUES = 6

/** My messages' green, the default look's: a group's members aren't given it automatically. */
const val DEFAULT_MINE_HUE = 2

/** How long a delete, or a picture taken out of a message, can be undone (2026-11-28, hen: "5 seconds grace"). */
const val UNDO_MS = 5_000L

/** TalkSettings.colorsFor's key for [chat]'s bubble brightness ("*bright" for every chat's). */
fun brightKey(chat: String): String = if (chat == GLOBAL_COLORS) "*bright" else "$chat*bright"

internal fun versionsOf(saved: Map<String, Map<String, List<String>>>): Map<String, Map<Int, DeviceVersion>> =
    saved.mapValues { (_, devices) ->
        devices.mapNotNull { (d, v) -> d.toIntOrNull()?.let { n -> v.getOrNull(0)?.let { n to DeviceVersion(it, v.getOrNull(1)?.toLongOrNull() ?: 0L) } } }.toMap()
    }

/** A chat's layout direction (TalkSettings.directionFor). */
object ChatDirection {
    const val FOLLOW = 0
    const val RTL = 1
    const val LTR = 2
}

/** A text being edited live: [text] as it stands (null: hidden), as of [at]; the editor's caret/selection (-1: none). */
data class LiveEdit(val text: String?, val at: Long, val selStart: Int = -1, val selEnd: Int = -1)

/** What is written live and where the caret is in it (-1: not said), and what it answers (null: a plain message). */
internal data class LiveText(val text: String, val start: Int = -1, val end: Int = -1, val replyTo: ReplyRef? = null)

/** Someone's live draft as of [at], their caret (-1: not said), and what it answers ([replyTo]; null: a plain message). */
/** [voiceMs]: the words of a push being said, this long so far (2026-12-10, hen: B, a microphone for the caret); -1: typed. */
data class Draft(val text: String, val at: Long, val selStart: Int = -1, val selEnd: Int = -1, val replyTo: ReplyRef? = null, val voiceMs: Long = -1) {
    companion object {
        /** A live draft fades this long after its last word. */
        const val FRESH_MS = 20_000L
    }
}

/**
 * What the app shows outside its screens (Android's notifications): a text came in, or a conversation was read
 * (here or on another phone of the user), so its notification goes.
 */
interface MessageNotifier {
    fun incoming(contact: Contact, unread: List<TextMessage>)

    fun read(user: String)

    /** A group message came in; [unread] are the group chat's unread ones. */
    fun incomingGroup(group: Group, unread: List<TextMessage>) {}

    /**
     * A film someone streamed to this user is over, or deleted, before it was seen: its live notification goes, and
     * [unread], what is unread in that chat of [contact] or [group], lists it as any other message, without a sound.
     */
    fun filmOver(contact: Contact?, group: Group?, unread: List<TextMessage>) {}

    /** More photos joined a message in that chat of [contact] or [group]: its notification, if it is still there, says so, without a sound. */
    fun photosJoined(contact: Contact?, group: Group?, unread: List<TextMessage>) {}

    /**
     * [contact]'s safety number changed (a new install of theirs): shown until accepted, so nobody misses it
     * (2026-12-04, hen: "the approval step in chat with a notification so no one misses it").
     */
    fun keyChanged(contact: Contact) {}

    /** The change was accepted (here or on another phone of this user): its notification goes. */
    fun keyAccepted(user: String) {}

    /**
     * [contact] joined by an invite link from this user and is paired (2026-12-06, hen: "Dana joined" with Say hi and
     * Remove, since the link alone lets them in).
     */
    fun joined(contact: Contact) {}

    /**
     * [user] asked to add this user by their email (2026-12-06, hen: one door to add someone): "<user> wants to add
     * you" with Add and Ignore. [displayName] is how they named themselves, when known.
     */
    fun pairAsked(user: String, displayName: String?) {}

    /** The ask from [user] was answered (here or on another phone) or withdrawn: its notification goes. */
    fun pairAskAnswered(user: String) {}

    /**
     * [contact] scanned this phone's code in person and is paired at once, verified (2026-12-06, hen: one scan, no
     * second Pair): "<user> added you" with Undo.
     */
    fun addedInPerson(contact: Contact) {}

    /** A contact added this user to [group] and this phone joined it: "<owner> added you to <group>" with Open and Leave. */
    fun addedToGroup(group: Group) {}

    /**
     * [contact], already a contact, signed back in on a new phone with an invite link from this user, so their new key
     * is OK'd here without a tap (2026-12-06, hen: "Dana is back on Talk").
     */
    fun cameBack(contact: Contact) {}

    /**
     * Requests for my originals in [chat] wait ([waiting], each with who asked; empty: none any more, the notification
     * goes): 2026-12-06, hen. [askMe]: When someone asks is "Ask me each time", so the notification asks; else it says
     * they go on Wi-Fi while charging, with Send now and Don't send.
     */
    fun originalsAsked(chat: String, chatName: String, waiting: List<com.chencohen.ptt.media.WaitingUpload>, askMe: Boolean) {}

    /**
     * A "Tell me when" ask fired (2026-12-17, hen; [TellWhen]): "Dana's phone is back · Your 2 messages arrived", or
     * "Dana read your messages" with the last one's line, in that chat's notification style; with the chat open and in
     * view ([TellNotice.inView]) only a soft buzz. Android only for now.
     */
    fun told(notice: TellNotice) {}

    /** The words of push [clip], heard here, came ([text], read already): its chat's notification shows them (HeardPushes). */
    fun heardWords(clip: String, text: String) {}
}

/**
 * The phone's side of keys, pairing and messages (docs/design.md, phase 2), under [MessagingController] and
 * [PairingController]. Everything runs on [scope], whose dispatcher runs one thing at a time: the crypto engine and the
 * store aren't thread-safe.
 */
internal class Messaging(
    private val settings: PttSettings,
    private val engine: CryptoEngine,
    val store: MessagingStore,
    private val api: MessagingApi,
    connector: FrameConnector,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    /** Keys and secrets come from it: a cryptographic source (SecureRandom on Android), never Random.Default. */
    private val random: Random,
    private val onRevoked: () -> Unit = {},
    clipFiles: ClipFiles = MemoryClipFiles(),
    blobApi: BlobApi? = null,
    mediaFiles: com.chencohen.ptt.media.MediaFiles = com.chencohen.ptt.media.MemoryMediaFiles(),
    /** What plans the ways of a meeting (location/meet). */
    routePlanner: com.chencohen.ptt.location.meet.RoutePlanner = com.chencohen.ptt.location.meet.StraightPlanner,
    /** The road data on this phone, for Settings and the meeting's card; null: it can't plan by roads. */
    val roads: com.chencohen.ptt.location.meet.Roads? = null,
) {
    /** Android's notifications; set by the app. */
    var notifier: MessageNotifier? = null

    /** The app is on screen ([start] to [stop]): a background wake-up then leaves the socket alone. */
    private var foreground = false
        set(value) {
            field = value
            publishFront()
        }

    /** The conversation on screen, whose texts are read as they come in; null when none is. */
    var openChat: String? = null
        set(value) {
            val was = field
            field = value
            updateViewing()
            publishFront()
            if (was != value) {
                was?.let {
                    sendWarm(it, false)
                    // Connected anyway "until you leave this chat".
                    if (it in _state.value.saver.connected) _state.update { s -> s.copy(saver = s.saver.copy(connected = s.saver.connected - it)) }
                }
                value?.let { sendWarm(it, true) }
            }
        }

    /** The chat this phone said it opened (Content.warm), and its refresh while it stays open. */
    private var warmSent: String? = null
    private var warmRefresh: Job? = null

    /**
     * Tells [chat]'s other phones this user opened it ([open]: they join its talk room quietly; again every 5 min while
     * it stays open and the app is in front) or left it (2026-11-24, hen: the silent warm-up). Pushed as PUSH_WARM, so
     * a sleeping phone wakes for it without showing anything; not to a blocked or unpaired contact.
     */
    private fun sendWarm(chat: String, open: Boolean) {
        // Only with a room to warm (the app's LiveKit; not in tests).
        if ((!LIVE_TALK_VIDEO && !LIVE_TALK_AUDIO) || live.transport == null) return
        if (open) {
            warmSent = chat
            warmRefresh?.cancel()
            warmRefresh = scope.launch {
                while (true) {
                    sendWarmNow(chat, true)
                    delay(WARM_REFRESH)
                    if (!foreground || openChat != chat) break
                }
            }
        } else if (warmSent == chat) {
            warmSent = null
            warmRefresh?.cancel()
            scope.launch { sendWarmNow(chat, false) }
        }
    }

    private suspend fun sendWarmNow(chat: String, open: Boolean) {
        try {
            kotlinx.coroutines.withTimeoutOrNull(30_000) { socket.state.first { it is SocketState.Live } } ?: return
            val anyway = open && chat in _state.value.saver.connected
            val content = Content(warm = ViewingContent(open, anyway = anyway))
            Group.idOf(chat)?.let { id ->
                groups.send(id, content, if (open) PushKind.WARM else PushKind.NONE, wakeSaving = anyway)
                return
            }
            val contact = store.contact(chat)?.takeIf { it.paired && !it.blocked } ?: return
            // They save battery: their phone isn't brought into the room, unless I connect it anyway (2026-12-22, hen).
            if (open && savesBattery(chat)) return
            sender.send(contact.user, content, pushKind = if (open) PushKind.WARM else PushKind.NONE, wakeSaving = anyway)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    /**
     * [from] opened or left [chat] (Content.warm): its room is joined quietly, or let go as usual. While this phone saves
     * its battery only for who connects it anyway, where its user allows that and hasn't disconnected them ([BatterySaver]).
     */
    internal fun takeWarm(chat: String, from: String, warm: ViewingContent) {
        if (warm.refused) {
            val others = Group.idOf(chat)?.let { id -> store.group(id)?.readers?.map { it.user } }.orEmpty().ifEmpty { listOf(from) }
            _state.update {
                val saver = it.saver.copy(stayed = it.saver.stayed + from)
                // Nobody left to connect here: my Connect anyway is over, and isn't said again.
                it.copy(saver = if (saver.of(chat, others).canConnect) saver else saver.copy(connected = saver.connected - chat))
            }
            return
        }
        if (_state.value.saver.own && !takesWarmSaving(chat, from, warm)) return
        val open = warm.open
        // They look at our chat: where I am, if I share it there, is fresh.
        if (open) location.wanted(chat)
        // Before the room, which this phone may not join (held, or nothing may sound off screen: LiveTalk.warm).
        if (open) answerInvite(chat, from)
        if (!LIVE_TALK_VIDEO && !LIVE_TALK_AUDIO) return
        if (open) {
            if (live.warm(chat)) host?.warm(chat, true)
        } else {
            live.cool(chat)
            host?.warm(chat, false)
        }
    }

    /**
     * "Make it a call" while both are live (2026-11-25, hen: instant, no reconnect): the chat's talk room becomes the call.
     * Floor bursts stop, both microphones (and cameras, [video]) stay open in the room, the other phones are told
     * (Content.roomCall) and do the same. False when this phone isn't in that room (the usual call starts instead).
     */
    suspend fun startRoomCall(chat: String, video: Boolean, tell: Boolean = true): Boolean {
        val current = talk.state.value.roomCall
        if (!LIVE_TALK_AUDIO || current?.chat == chat) return current?.chat == chat
        // My push and its runs end here: nothing renews into the call (PushRuns).
        talk.callStarted()
        if (!live.call(chat, true, video)) return false
        talk.setRoomCall(com.chencohen.ptt.talk.live.RoomCall(chat, now(), video, microphone = true, camera = video))
        if (tell) sendRoomCall(chat, true)
        return true
    }

    /** The room call ends ([tell]: the others are told): the media mute, and the call log gets its line. */
    suspend fun endRoomCall(tell: Boolean = true) {
        val c = talk.state.value.roomCall ?: return
        talk.setRoomCall(null)
        live.call(c.chat, false, false)
        if (tell) sendRoomCall(c.chat, false)
        store.putMessage(
            TextMessage(
                id = "room-" + c.chat + "-" + c.since, user = c.chat, outgoing = true, body = "", at = c.since, read = true,
                call = CallEntry(c.video, CallOutcome.ANSWERED, now() - c.since),
            ),
        )
        publish()
    }

    /** In a room call: this phone's microphone and camera on or off. */
    suspend fun setRoomCallMedia(microphone: Boolean, camera: Boolean) {
        val c = talk.state.value.roomCall ?: return
        live.callMedia(microphone, camera)
        talk.setRoomCall(c.copy(microphone = microphone, camera = camera))
    }

    private suspend fun sendRoomCall(chat: String, open: Boolean) {
        try {
            val content = Content(roomCall = ViewingContent(open))
            Group.idOf(chat)?.let { id ->
                groups.send(id, content, PushKind.NONE)
                return
            }
            val contact = store.contact(chat)?.takeIf { it.paired && !it.blocked } ?: return
            sender.send(contact.user, content, pushKind = PushKind.NONE)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    /** The other side made it a call ([open]) or ended it. */
    internal fun takeRoomCall(chat: String, open: Boolean) {
        scope.launch {
            if (open) {
                startRoomCall(chat, video = talk.sendVideo(chat), tell = false)
            } else if (talk.state.value.roomCall?.chat == chat) {
                endRoomCall(tell = false)
            }
        }
    }

    /** The Android side: a quiet foreground service keeps the process while warm (TalkReadyService). */
    var host: WarmHost? = null

    /**
     * Whether Talk may sound from the background now (2026-11-30; Android: AndroidSoundRights). Null (iOS): always.
     * Rooms for others' sake and the talker's HEARING follow it (HeardRules).
     */
    var soundRights: com.chencohen.ptt.talk.SoundRights? = null
        set(value) {
            field = value
            talk.soundRights = value
        }

    /**
     * The quick-reply window's chat once its user has answered there (2026-11-24, hen): from then on what comes in is
     * read at once, as on the chat's screen, and they count as viewing it. Null: none.
     */
    var windowChat: String? = null
        set(value) {
            field = value
            updateViewing()
        }

    /** What comes in to [chat] is read at once: on screen in front, or answered in the quick-reply window. */
    private fun readsAtOnce(chat: String): Boolean = chatSeen() == chat || windowChat == chat

    /**
     * The chat whose own screen is open but whose messages are covered: folded under its full map (MapDrawer.covers;
     * 2026-12-31, hen). It stays open and in front (its pushes play, no notification comes), but isn't read or viewed.
     */
    private var coveredChat: String? = null

    /** [chat] is folded under its map, in front: the drawer's line says what came, so no notification does. */
    private fun saidByMap(chat: String): Boolean = chat == coveredChat && openChat == chat && seenInFront()

    /** The open chat whose messages are really seen. */
    private fun chatSeen(): String? = openChat?.takeIf { seenInFront() && it != coveredChat }

    /** [chat]'s messages are covered ([on]) or seen again, when all of it is read. */
    suspend fun coverChat(chat: String, on: Boolean) {
        val was = coveredChat == chat
        if (was == on) return
        coveredChat = if (on) chat else null
        updateViewing()
        if (!on && chatSeen() == chat) markAllRead(chat)
    }

    /** [chat] came on screen: all of it is read, unless it is covered. */
    suspend fun shown(chat: String) {
        if (chat != coveredChat) markAllRead(chat)
    }

    /**
     * The app's screen is in front and really seen: not under the lock view, and the phone not locked (2026-12-17, hen:
     * Sharon, asleep, showed as in his chat and his pushes as read: a push woke her phone to the lock view over the
     * chat she had left open, and that chat counted as open: read at once, and "viewing" sent).
     */
    private fun seenInFront(): Boolean = foreground && !lockView && !locked

    /** The phone is locked under the app (Android: the keyguard while the app shows over it; [setLocked]). */
    private var locked = false

    /**
     * The phone locked under the app ([on]: the app shows over the lock screen, for a push or a call), or unlocked:
     * the chat open under it isn't seen while locked, and is read once it is unlocked.
     */
    suspend fun setLocked(on: Boolean) {
        if (locked == on) return
        locked = on
        updateViewing()
        if (!on) chatSeen()?.let { markAllRead(it) }
    }

    /**
     * A push's words that came as a text ([voice]: the push they were said in) and the push was heard here: read as it
     * comes, no unread count and no notification (Talk.heardHere; 2026-12-12, hen). Silenced or missed: unread as ever.
     */
    private fun heardAsVoice(voice: VoiceRef?): Boolean {
        voice ?: return false
        if (talk.heardHere(voice.clip)) return true
        // Not heard: its words wait unread, and stand for it, so one push counts once (its voice chip plays it).
        store.message(voice.clip)?.takeIf { !it.read && !it.outgoing }?.let { store.putMessage(it.copy(read = true, readUntold = true)) }
        return false
    }

    private var viewingChat: String? = null
    private var viewingJob: kotlinx.coroutines.Job? = null


    /** The contacts whose header shows their battery were last told so (BatteryWantContent) at, this run. */
    private val wantTold = mutableMapOf<String, Long>()

    /** Tells [user] whether their battery is in this phone's header for them ([on]); queued, no push. */
    private fun tellBatteryWant(user: String, on: Boolean) {
        val contact = store.contact(user)?.takeIf { it.paired && !it.blocked } ?: return
        wantTold[user] = now()
        scope.launch {
            try {
                sender.send(contact.user, Content(batteryWant = BatteryWantContent(on)), pushKind = PushKind.NONE)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                wantTold.remove(user)
            }
        }
    }

    /** [user] shows this phone's battery in their header, or stopped ([BatteryWantContent]). */
    private fun takeBatteryWant(user: String, on: Boolean) {
        val wanted = settings.batteryWantedBy
        if ((user in wanted) == on) return
        settings.batteryWantedBy = if (on) wanted + user else wanted - user
        if (on && live.inRoomWith(user, user)) roomBatteryFor(user, user)
    }

    /** Whether this phone's battery goes to [user] through the room: they want it, it is shared with them, it is known. */
    private fun sendsRoomBattery(user: String): Boolean =
        user in settings.batteryWantedBy && user in talkSettings().batteryShare && ownPercent >= 0

    private val roomBatteryJobs = mutableMapOf<String, kotlinx.coroutines.Job>()
    private val roomBatteryAt = mutableMapOf<String, Long>()

    /**
     * [user] is in [chat]'s room with this phone: while both stay in it, this phone's battery goes to them through it
     * every 5 minutes (RoomBattery; 2026-12-05, hen: "if she is in the room and all requirements applied she sent me her
     * battery once in 5 minutes"). One-to-one chats only.
     */
    private fun roomBatteryFor(chat: String, user: String) {
        if (chat != user || Group.idOf(chat) != null || !sendsRoomBattery(user)) return
        if (roomBatteryJobs[user]?.isActive == true) return
        roomBatteryJobs[user] = scope.launch {
            while (live.inRoomWith(chat, user) && sendsRoomBattery(user)) {
                val last = roomBatteryAt[user]
                if (last == null || now() - last >= BatteryRules.ROOM_EVERY_MS) {
                    if (live.tellBattery(chat, user, ownPercent, ownCharging)) {
                        roomBatteryAt[user] = now()
                        println("TalkBattery: told $user $ownPercent% through the room")
                    }
                }
                kotlinx.coroutines.delay(BatteryRules.ROOM_EVERY_MS)
            }
        }
    }

    /** The answer on its way to who opened our chat ([answerInvite]): a wake-up waits for it ([wakeNow]). */
    private var inviteAnswer: Job? = null

    /**
     * [user] opened our one-to-one [chat] (Content.warm): how this phone is goes back to them at once, whether or not it
     * then joins the room (2026-12-30, hen: "can i get the status when inviting to room?"): its battery, its Talk volume
     * and how a push would play here ([PhoneContent]; 2026-12-31), each only while its own switch lets them see it. Live
     * only, so a reading that waited never looks new.
     */
    private fun answerInvite(chat: String, user: String) {
        if (chat != user || Group.idOf(chat) != null) return
        val contact = store.contact(user)?.takeIf { it.paired && !it.blocked } ?: return
        val phone = phoneFor(user)
        val content = Content(
            battery = if (answersBattery(chat, user)) BatteryContent(ownPercent, ownCharging) else null,
            talkVolume = if (settings.shareTalkVolume) volumeHere().takeIf { it > 0 }?.let { VolumeContent(it) } else null,
            phone = phone,
        )
        if (content == Content()) return
        phone?.let { phoneTold[user] = it }
        inviteAnswer = scope.launch {
            try {
                sender.send(contact.user, content, pushKind = PushKind.NONE, ephemeral = true)
                println("TalkInvite: answered $user's open chat")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Their next refresh asks again.
            }
        }
    }

    /** The answer to [user]'s open [chat] has the battery: to whom the room's goes ([sendsRoomBattery]), unless the room tells them. */
    private fun answersBattery(chat: String, user: String): Boolean {
        if (!sendsRoomBattery(user)) return false
        // The room's turn comes every 5 minutes, as their refresh of the warm-up does: a minute over, so they don't race.
        val byRoom = roomBatteryAt[user]
        return !(live.inRoomWith(chat, user) && byRoom != null && now() - byRoom < BatteryRules.ROOM_EVERY_MS + 60_000L)
    }

    /** What [user] may know of how their push would play here now; null: nothing. */
    private fun phoneFor(user: String): PhoneContent? {
        val route = if (settings.shareTalkOutput) runCatching { talk.volume?.route() }.getOrNull()?.inCar(autoConnected)?.code ?: 0 else 0
        // As the server hides it with either switch off.
        val said = settings.hearVisible && settings.presenceVisible
        val late = said && !foreground && runCatching { soundRights?.playsLate(user) }.getOrNull() == true
        return PhoneContent(if (said) hearNow.proto else 0, late, route).takeIf { it != PhoneContent() }
    }

    /** What each contact was last told of this phone ([phoneFor]). */
    private val phoneTold = mutableMapOf<String, PhoneContent>()
    private var phoneSettle: Job? = null

    /** Where talk plays may have changed (headphones on or off): each contact in our chat now hears of it, once it rests. */
    fun phoneChanged() {
        scope.launch {
            phoneSettle?.cancel()
            phoneSettle = scope.launch {
                delay(VolumeRules.SETTLE_MS)
                val now = now()
                for (user in _state.value.viewing.filter { (key, until) -> until > now && '/' !in key }.keys) {
                    if (Group.idOf(user) != null) continue
                    val contact = store.contact(user)?.takeIf { it.paired && !it.blocked } ?: continue
                    // Nothing to say any more (a switch turned off) goes too: what they were told is taken back.
                    val phone = phoneFor(user) ?: PhoneContent()
                    if ((phoneTold[user] ?: PhoneContent()) == phone) continue
                    phoneTold[user] = phone
                    try {
                        sender.send(contact.user, Content(phone = phone), pushKind = PushKind.NONE, ephemeral = true)
                    } catch (e: CancellationException) {
                        phoneTold.remove(user)
                        throw e
                    } catch (_: Exception) {
                        phoneTold.remove(user)
                    }
                }
            }
        }
    }

    /** [user]'s phone told how my push would play there now ([PhoneContent]). */
    private fun takePhone(user: String, content: PhoneContent) {
        val phone = PeerPhone(com.chencohen.ptt.talk.Hear.fromProto(content.hear), content.late, com.chencohen.ptt.talk.TalkRoute.of(content.route))
        _state.update { it.copy(phones = it.phones + (user to phone)) }
        phoneFades.remove(user)?.cancel()
        phoneFades[user] = scope.launch {
            delay(PeerPhone.FRESH_MS)
            _state.update { it.copy(phones = it.phones - user) }
        }
    }

    private val phoneFades = mutableMapOf<String, Job>()

    /** Tells the chat in view that it is (and the one left that it isn't); not when this user hides being online. */
    private fun updateViewing() {
        val target = (chatSeen() ?: windowChat)?.takeIf { settings.presenceVisible }
        if (target == viewingChat) return
        val old = viewingChat
        viewingChat = target
        viewingJob?.cancel()
        if (old != null) scope.launch { sendViewing(old, false) }
        if (target != null) {
            viewingJob = scope.launch {
                while (true) {
                    // Not sent (not connected yet, or it failed): again in a second, not at the next refresh 20 s on
                    // (2026-11-26: back in hen's chat, testbot's ring on hen's phone stayed dashed for up to 20 s).
                    if (sendViewing(target, true)) kotlinx.coroutines.delay(HERE_EVERY) else kotlinx.coroutines.delay(1_000)
                }
            }
        }
    }

    /** True when it went out (or there's no one to tell). */
    private suspend fun sendViewing(chat: String, open: Boolean): Boolean {
        if (socket.state.value !is SocketState.Live) return false
        val content = Content(viewing = ViewingContent(open))
        return try {
            Group.idOf(chat)?.let { id ->
                groups.send(id, content, PushKind.NONE, ephemeral = true)
                return true
            }
            val contact = store.contact(chat)?.takeIf { it.paired && !it.blocked } ?: return true
            sender.send(contact.user, content, pushKind = PushKind.NONE, ephemeral = true)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    /** Tells [chat] where in its live film this user is; not when they hide being online. */
    private suspend fun sendWatching(chat: String, watching: WatchingContent) {
        if (socket.state.value !is SocketState.Live || !settings.presenceVisible) return
        val content = Content(watching = watching)
        try {
            Group.idOf(chat)?.let { id ->
                groups.send(id, content, PushKind.NONE, ephemeral = true)
                return
            }
            val contact = store.contact(chat)?.takeIf { it.paired && !it.blocked } ?: return
            sender.send(contact.user, content, pushKind = PushKind.NONE, ephemeral = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Said again in ten seconds.
        }
    }

    /** Tells [chat] that more photos are being taken for my message there, or no longer. */
    private suspend fun sendTaking(chat: String, messageId: String, taking: Boolean) {
        if (socket.state.value !is SocketState.Live) return
        val content = Content(photos = PhotosContent(messageId, taking = taking))
        try {
            Group.idOf(chat)?.let { id ->
                groups.send(id, content, PushKind.NONE, ephemeral = true)
                return
            }
            val contact = store.contact(chat)?.takeIf { it.paired && !it.blocked } ?: return
            sender.send(contact.user, content, pushKind = PushKind.NONE, ephemeral = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Said again in twenty seconds.
        }
    }

    /**
     * A photo joins a message of [author] (in [chat]), or they take more for it: only their own ([mine]: this user's, from
     * another phone). Silent: the first photo's message was the notification, which now counts them all.
     */
    private fun takePhotos(chat: String, author: String?, mine: Boolean, photos: PhotosContent) {
        val message = store.message(photos.id)
        if (message != null && (message.user != chat || message.outgoing != mine || message.deleted || author != null && !mine && message.author != author)) return
        if (photos.item != null) {
            if (message == null || !media.takeJoined(message, photos.item)) return
            scope.launch { runCatching { media.fetchPreviews(message.id, videos = false) } }
            if (mine || message.read) return
            val group = Group.idOf(chat)?.let { store.group(it) ?: return }
            val contact = if (group == null) store.contact(chat) ?: return else null
            notifier?.photosJoined(contact, group, unreadShown(chat))
            return
        }
        if (mine) return
        val at = now()
        _state.update { it.copy(photosComing = if (photos.taking) it.photosComing + (photos.id to at) else it.photosComing - photos.id) }
        if (photos.taking) scope.launch {
            delay(com.chencohen.ptt.media.PhotoSeries.SAID_MS)
            _state.update { s -> if (s.photosComing[photos.id] == at) s.copy(photosComing = s.photosComing - photos.id) else s }
        }
    }

    /** Tells [chat] this user is live and waiting for the floor there ([waiting]), or not any more. */
    fun sendLiveWaiting(chat: String, waiting: Boolean) {
        scope.launch {
            if (socket.state.value !is SocketState.Live) return@launch
            val content = Content(liveWaiting = ViewingContent(waiting))
            try {
                Group.idOf(chat)?.let { id ->
                    groups.send(id, content, PushKind.NONE, ephemeral = true)
                    return@launch
                }
                val contact = store.contact(chat)?.takeIf { it.paired && !it.blocked } ?: return@launch
                sender.send(contact.user, content, pushKind = PushKind.NONE, ephemeral = true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private fun takeLiveWaiting(key: String, waiting: Boolean) {
        val until = now() + HERE_FOR
        _state.update { it.copy(liveWaiting = if (waiting) it.liveWaiting + (key to until) else it.liveWaiting - key) }
    }

    /** [key] (a contact, or a group's "chat/author") viewing the chat with this user, or not. */
    private fun takeViewing(key: String, open: Boolean) {
        val until = now() + HERE_FOR
        val was = _state.value.viewing[key]?.let { it > now() } == true
        _state.update { it.copy(viewing = if (open) it.viewing + (key to until) else it.viewing - key) }
        // They entered our chat: the volume their pushes play at here (PeerVolume.kt).
        if (open && !was) {
            volumeTold.remove(key)
            tellVolume(key)
        }
        if (!open) volumeTold.remove(key)
    }

    /** The Talk volume last told each contact in their chat now (VolumeContent); forgotten as they leave it. */
    private val volumeTold = mutableMapOf<String, Int>()
    private var volumeSettle: kotlinx.coroutines.Job? = null

    /**
     * This phone's volume may have changed (the platform tells it at each change): each contact in our chat now hears
     * of it, once it rests ([VolumeRules.SETTLE_MS]).
     */
    fun volumeChanged() {
        scope.launch {
            volumeSettle?.cancel()
            volumeSettle = scope.launch {
                kotlinx.coroutines.delay(VolumeRules.SETTLE_MS)
                val now = now()
                _state.value.viewing.filter { (key, until) -> until > now && '/' !in key }.keys.forEach { tellVolume(it) }
            }
        }
    }

    /** Tells [user] (a contact in our chat now) the volume their pushes play at here, when it isn't what they have. */
    private fun tellVolume(user: String) {
        if (Group.idOf(user) != null || '/' in user || !settings.shareTalkVolume) return
        val percent = volumeHere()
        if (percent == 0 || volumeTold[user] == percent) return
        val contact = store.contact(user)?.takeIf { it.paired && !it.blocked } ?: return
        volumeTold[user] = percent
        scope.launch {
            try {
                sender.send(contact.user, Content(talkVolume = VolumeContent(percent)), pushKind = PushKind.NONE)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (volumeTold[user] == percent) volumeTold.remove(user)
            }
        }
    }

    /** The volume a push would play at here now, 1 to 100; 0: not known. */
    private fun volumeHere(): Int {
        val t = talkSettings()
        return TalkHeardContent.percent(runCatching { talk.volume?.expectedShare(t.talkVolume.takeIf { t.unmuteForTalk }) }.getOrNull())
    }

    /** [user] told the volume my pushes play at on their phone now. */
    internal fun takeVolume(user: String, volume: VolumeContent) {
        if (volume.percent !in 1..100) return
        val all = settings.peerVolumes + (user to listOf(volume.percent.toLong(), now()))
        settings.peerVolumes = all
        _state.update { it.copy(volume = volumesOf(all)) }
    }

    private fun volumesOf(all: Map<String, List<Long>>): Map<String, PeerVolume> =
        all.filterValues { it.size >= 2 }.mapValues { (_, v) -> PeerVolume(v[0].toInt(), v[1]) }

    /** The chat on the app's screen: the one open, else the Talk tab's chosen chat (whether or not the app is in front). */
    private fun chatShown(): String? = openChat ?: hereFrom[HERE_SCREEN]

    /**
     * Whose room is joined for being shown: the open chat, or home's chosen one, but not that while this phone saves its
     * battery: home chooses someone by itself, and only a chat the user opens connects a phone that saves (2026-12-22).
     */
    private fun chatJoined(): String? = openChat ?: hereFrom[HERE_SCREEN]?.takeUnless { savesOwn(it) }

    /**
     * The conversation open on the app's screen while the app is in front; null otherwise (QuickReply). The Talk tab's
     * chosen chat counts too (2026-11-26: its row shows them live, so the floating window doesn't). Worked out on
     * Messaging's thread as what it comes from changes, and read from any (2026-11-30, refactor step 0: it was read
     * from the main thread while the work thread changed it).
     */
    @kotlin.concurrent.Volatile
    var chatInFront: String? = null
        private set

    /** The floating chat's chat and full screen's (Showing(FLOATING_CHAT), Showing(FULL_SCREEN)); null: not showing. */
    private var floatingChat: String? = null
    private var fullScreenChat: String? = null

    /**
     * [surface] shows [chat] now (null: none, or it closed): the one way a screen says what it shows (refactor step 3,
     * FrontEvent.Showing). A chat's screen is [openChat] (read at once, warm, viewing), the Talk tab's is [setHere]'s
     * screen; all of it is published as [MessagingState.front].
     */
    fun showing(surface: com.chencohen.ptt.talk.live.Surface, chat: String?) {
        when (surface) {
            com.chencohen.ptt.talk.live.Surface.CHAT -> openChat = chat
            com.chencohen.ptt.talk.live.Surface.TALK_TAB -> setHere(chat, HERE_SCREEN)
            com.chencohen.ptt.talk.live.Surface.FLOATING_CHAT -> {
                floatingChat = chat
                publishFront()
            }
            com.chencohen.ptt.talk.live.Surface.FULL_SCREEN -> {
                fullScreenChat = chat
                publishFront()
            }
        }
    }

    /**
     * Full screen opens on [chat] ([fromFloating]: from the floating window's Full screen, else the chat's): it shows
     * there (Showing(FULL_SCREEN)), and a press of mine still held in [chat] goes on hands-free (FullScreen.lockAtOpen).
     */
    fun openFullScreen(chat: String, fromFloating: Boolean) {
        FullScreen.lockAtOpen(talk.state.value.runs[chat])?.let { talk.send(PushEvent.Lock(it)) }
        _state.update { it.copy(fullScreen = FullScreenOpen(chat, fromFloating, now())) }
        showing(com.chencohen.ptt.talk.live.Surface.FULL_SCREEN, chat)
    }

    /**
     * Full screen closes ([keepRun]: back to the floating window with my run as it is); otherwise
     * my sending there ends first (back to the chat).
     */
    fun closeFullScreen(keepRun: Boolean) {
        val open = _state.value.fullScreen ?: return
        val run = talk.state.value.runs[open.chat]
        if (!keepRun && run?.handsFree == true && run.state != com.chencohen.ptt.talk.live.PushState.PAUSED) talk.send(PushEvent.Stop(open.chat))
        _state.update { it.copy(fullScreen = null) }
        showing(com.chencohen.ptt.talk.live.Surface.FULL_SCREEN, null)
    }

    /** What this phone shows of [talker]'s ("user.device") video in [chat], told to them through the room (RoomView). */
    suspend fun showView(chat: String, talker: String, seen: com.chencohen.ptt.talk.RoomView.Seen) {
        live.tellView(chat, talker, seen)
    }

    /** Full screen's microphone and camera buttons (FullScreen.media): my run in its chat goes hands-free, or stops. */
    fun fullScreenMedia(microphone: Boolean, camera: Boolean) {
        val chat = _state.value.fullScreen?.chat ?: return
        FullScreen.media(chat, talk.state.value.runs[chat], microphone, camera).forEach { talk.send(it) }
    }

    /** Full screen's Hang up (D16): the floating bar's End call in its chat (Talk.endCall), and full screen closes. */
    fun hangUpFullScreen() {
        val open = _state.value.fullScreen ?: return
        talk.send(PushEvent.EndCall(open.chat))
        _state.update { it.copy(fullScreen = null) }
        showing(com.chencohen.ptt.talk.live.Surface.FULL_SCREEN, null)
    }

    private var lockView = false

    /** The lock view covers the app, or went (FrontEvent.LockView). */
    suspend fun lockView(on: Boolean) {
        lockView = on
        updateViewing()
        publishFront()
        // Gone with the phone unlocked: the chat under it is seen now (still locked: not yet, [setLocked]).
        if (!on) chatSeen()?.let { markAllRead(it) }
    }

    private fun publishFront() {
        val shown = buildMap {
            openChat?.let { put(com.chencohen.ptt.talk.live.Surface.CHAT, it) }
            hereFrom[HERE_SCREEN]?.let { put(com.chencohen.ptt.talk.live.Surface.TALK_TAB, it) }
            floatingChat?.let { put(com.chencohen.ptt.talk.live.Surface.FLOATING_CHAT, it) }
            fullScreenChat?.let { put(com.chencohen.ptt.talk.live.Surface.FULL_SCREEN, it) }
        }
        val front = com.chencohen.ptt.talk.live.Front(foreground, shown, lockView)
        chatInFront = front.chatInFront
        if (_state.value.front != front) _state.update { it.copy(front = front) }
    }
    private val _state = MutableStateFlow(
        // Saving its battery when the app last ran: until the battery's first news says otherwise.
        MessagingState(saver = BatterySaver(own = settings.savingBattery)),
    )

    private val _addedInPerson = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** Someone scanned this phone's code in person and is paired (the Add contact screen turns into "<user> added you"). */
    val addedInPerson: SharedFlow<String> = _addedInPerson.asSharedFlow()

    init {
        // The contacts' app versions as last told (AboutContent).
        _state.update { it.copy(versions = runCatching { versionsOf(settings.contactVersions) }.getOrDefault(emptyMap())) }
        _state.update { it.copy(battery = runCatching { batteriesOf(settings.peerBatteries) }.getOrDefault(emptyMap())) }
        _state.update { it.copy(volume = runCatching { volumesOf(settings.peerVolumes) }.getOrDefault(emptyMap())) }
        _state.update { it.copy(status = runCatching { statusesOf(settings.peerStatuses) }.getOrDefault(emptyMap())) }
        runCatching { settings.ownStatus }.getOrNull()?.takeIf { it.size >= 2 }?.let { own ->
            _state.update { it.copy(ownStatus = it.ownStatus.copy(homeSince = own[0], drivingSince = own[1])) }
        }
    }
    val state: StateFlow<MessagingState> = _state.asStateFlow()

    private val keys = KeyUploader(engine, api, store, now)

    val socket: RelaySocket = RelaySocket(
        scope = scope,
        connector = connector,
        url = { wsUrl(settings.serverUrl) },
        onEnvelope = ::receive,
        // A phone waiting to be linked has no keys to check: uploading would make an identity of its own.
        beforeConnect = {
            saversKnown = false
            if (store.linkJoin == null && engine.identityKey() != null) {
                deviceKey()?.let { keys.check(it) }?.let { count -> _state.update { it.copy(keys = KeysState.Ready(count)) } }
            }
        },
        onRevoked = onRevoked,
        onPresence = { p -> updatePresence(UserPresence(p.user, p.online, p.lastSeen.takeIf { it > 0 }, com.chencohen.ptt.talk.Hear.fromProto(p.hear))) },
        onSavers = { list -> scope.launch { takeSavers(list) } },
        onTalk = { talk.onFrame(it) },
        onLive = {
            // Whether this user can hear talk, again for this connection (the server forgets it with the last one).
            scope.launch { sendHear(newConnection = true) }
            // Floors whose end may have been missed while away, and an end of mine that didn't go out.
            scope.launch { talk.reconnected() }
            scope.launch {
                // The groups first: a message waiting for a group needs its devices and readers.
                groups.refresh()
                // What was read while away goes before what was written then (2026-12-07, hen, Yakov's "ok" from the
                // floating window with no read receipt for what came before): writing reads first, as sendText says.
                sendPendingReads()
                flushOutbox()
                sendUnsentTellAsks()
                sendUnsentWatches()
                finishCaptions()
            }
            scope.launch { films.finishLeft() }
            scope.launch { location.connected(store.messages()) }
            scope.launch { media.tellAllJoined() }
            backup.connected()
            scope.launch { refreshPresence() }
            // Not awaited either: the request's SendResult comes through the same read loop.
            if (store.linkJoin != null) scope.launch { sendLinkRequest() }
            refreshContacts()
            // Not awaited here: the pair request's SendResult comes through the very read loop onLive runs in.
            scope.launch { pairPendingInvite() }
        },
    )

    /** The server's clock as this phone knows it: the time a message is sent at, the same on every phone. */
    internal val serverClock: ServerClock = ServerClock(store, now)

    /**
     * Every Send of a message, through the socket: an accepted one tells how far this phone's clock is off, and the
     * message being sent the server's time it got ([AcceptedAt]).
     */
    private suspend fun timedSend(send: com.chencohen.ptt.relay.Send): com.chencohen.ptt.relay.SendResult {
        val asked = now()
        val result = socket.send(send)
        if (result.status == com.chencohen.ptt.relay.SendStatus.ACCEPTED && result.serverTimestamp > 0) {
            serverClock.heard(result.serverTimestamp, asked, now())
            kotlin.coroutines.coroutineContext[AcceptedAt]?.at = result.serverTimestamp
        }
        return result
    }

    private val sender: Sender = Sender(engine, api, ::timedSend, { settings.device }, secret = ::isSecret)

    val groups: Groups = Groups(
        acceptMedia = { m, d -> media.accept(m, d) },
        onAddedByContact = { group -> notifier?.addedToGroup(group) },
        onMedia = { group, author, device, content -> media.took(group.chat, author, device, content) },
        engine = engine, store = store, api = api, sender = sender, send = ::timedSend, scope = scope, now = now, random = random,
        me = ::device, publish = ::publish, secret = ::isSecret,
        onText = { group, message ->
            val readNow = message.outgoing || readsAtOnce(group.chat)
            val heard = !readNow && heardAsVoice(message.voice)
            val read = readNow || heard
            // A private one seen covered: here without a badge, but not told read until it is opened.
            val coveredHere = readNow && !message.outgoing && staysCovered(message)
            store.putMessage(message.copy(read = read, readUntold = heard || coveredHere, arrivedAt = if (message.outgoing) null else serverClock.serverNow()))
            _state.update { it.copy(typing = it.typing - typingKey(group.chat, message.author.orEmpty()), drafts = it.drafts - typingKey(group.chat, message.author.orEmpty())) }
            if (!read && message.media?.quiet != true && !saidByMap(group.chat)) notifier?.incomingGroup(group, unreadShown(group.chat))
            if (heard) message.voice?.let { notifier?.heardWords(it.clip, message.body) }
            store.message(message.id)?.let { location.note(it) }
            if (!message.outgoing) scope.launch {
                previewsHere(group.chat, message.id)
                sendArrived(group.chat, message.id, readNow && !coveredHere)
            }
        },
        onClip = { group, author, clip, at ->
            val mine = author == device()?.user
            val fresh = store.message(clip.id) == null
            talk.receiveClip(group.chat, author, clip, at, outgoingCopy = mine)
            if (fresh && !mine) {
                val readNow = readsAtOnce(group.chat)
                scope.launch {
                    sendArrived(group.chat, clip.id, readNow)
                }
                if (readNow) store.message(clip.id)?.let { store.putMessage(it.copy(read = true)) }
                else if (clip.kind == ClipContent.VOICE && !saidByMap(group.chat)) notifier?.incomingGroup(group, unreadShown(group.chat))
            }
        },
        onTalkKey = { group, identity, key -> live.takeKey(group.chat, identity, key) },
        onTalkHeard = { author, heard -> talk.takeHeard(author, heard) },
        onTalkDismissed = { group, author, dismiss -> talk.takeDismissed(group.chat, author, dismiss) },
        onTogether = { author, together -> takeTogether(author, together, viaGroup = true) },
        onTalkHungUp = { group, author -> talk.takeHungUp(group.chat, author) },
        onCall = { group, author, call, at -> calls.receive(group.chat, author, call, at, ownCopy = author == device()?.user) },
        onRead = onRead@{ group, author, ids, at ->
            // Read on another phone of this user: read here too, and its notification goes.
            if (author == device()?.user) {
                ids.mapNotNull(store::message).filter { it.user == group.chat && !it.outgoing && !it.read }.forEach { store.putMessage(it.copy(read = true)) }
                notifier?.read(group.chat)
                // That phone woke whoever asked to be told (it had their ask too): this one forgets it.
                forgetTellWakes(group.chat, ids)
                publish()
                return@onRead
            }
            var changed = false
            for (id in ids) {
                // Others' messages too (2026-12-05, hen): a member's face sits after the last message they read, whoever
                // wrote it; never on their own.
                val m = store.message(id)?.takeIf { it.user == group.chat && it.author != author && author !in it.readBy } ?: continue
                store.putMessage(m.copy(readBy = m.readBy + (author to at)))
                changed = true
            }
            if (changed) publish()
        },
        onDelivered = { group, author, ids, at ->
            var changed = false
            for (id in ids) {
                // Others' messages too (2026-12-05, hen: "can I see if someone didn't receive someone else's messages?"):
                // a member's dashed circle sits under the last message their phone has, whoever wrote it.
                val m = store.message(id)?.takeIf { it.user == group.chat && it.author != author && author !in it.deliveredTo } ?: continue
                store.putMessage(m.copy(deliveredTo = m.deliveredTo + (author to at)))
                changed = true
            }
            if (changed) publish()
        },
        onEdit = { group, author, edit -> takeEdit(group.chat, author, mine = author == device()?.user, edit) },
        onDelete = { group, author, delete -> takeDelete(group.chat, author, mine = author == device()?.user, delete) },
        onRestore = { group, author, device, restore -> takeRestore(group.chat, author, mine = author == device()?.user, device, restore) },
        onViewing = { group, author, open ->
            if (author != device()?.user) {
                takeViewing(typingKey(group.chat, author), open)
                if (open) location.wanted(group.chat)
            }
        },
        onPlace = { group, author, place -> location.take(group.chat, author, mine = author == device()?.user, place) },
        onMapOpen = { group, author, open -> if (author != device()?.user) location.takeWatching(group.chat, author, open) },
        onNear = { _, author, near -> if (author != device()?.user) location.takeNear(author, near) },
        onPathAsk = { _, author, ask -> location.takePathAsk(author, mine = author == device()?.user, ask) },
        onPath = { author, path -> location.takePath(author, mine = author == device()?.user, path) },
        onMeet = { group, author, meet -> location.meetings.take(group.chat, if (author == device()?.user) "" else author, meet) },
        onMeetWay = { group, author, way -> location.meetings.takeWay(group.chat, if (author == device()?.user) "" else author, way) },
        onWatching = { group, author, watching -> if (author != device()?.user) films.heard(group.chat, author, watching) },
        onPhotos = { group, author, photos -> takePhotos(group.chat, author, mine = author == device()?.user, photos) },
        onLiveWaiting = { group, author, waiting -> if (author != device()?.user) takeLiveWaiting(typingKey(group.chat, author), waiting) },
        onWarm = { group, author, warm -> if (author != device()?.user) takeWarm(group.chat, author, warm) },
        onColors = { group, author, colors -> if (author != device()?.user) takeGroupColors(group.chat, author, colors) },
        onTellAsk = { group, author, ask -> if (store.contact(author)?.blocked != true) takeTellAsk(group.chat, author, ask) },
        onReaction = { group, author, reaction -> takeReaction(group.chat, if (author == device()?.user) null else author, reaction) },
        onProfile = { _, author, profile -> if (author != device()?.user) takePicture(author, profile, contact = store.contact(author)?.paired == true) },
        onFullFace = { _, author, face -> if (author != device()?.user) takeFullFace(author, face) },
        onTyping = { group, author, typing ->
            takeTyping(typingKey(group.chat, author), typing)
        },
        yourFace = { user -> yourFace(user) },
        onYourFace = { from, face -> takeYourFace(from, face) },
    )

    // --- My location (2026-12-31, hen; docs/screens/location.md) ---------------------------------------------------

    /** Where I am, sent and live, and what the others share ([com.chencohen.ptt.location.LocationSharing]). */
    internal val location: com.chencohen.ptt.location.LocationSharing = com.chencohen.ptt.location.LocationSharing(
        object : com.chencohen.ptt.location.LocationLink {
            override fun now(): Long = serverClock.serverNow()
            override fun clock(): Long = serverClock.serverNow() - this@Messaging.now()
            override fun message(id: String): TextMessage? = store.message(id)
            override fun put(message: TextMessage) = store.putMessage(message)
            override fun publish() = this@Messaging.publish()
            override fun live(): List<TextMessage> = store.messages().filter { m -> !m.deleted && m.location?.let { it.wasLive && it.endedAt == 0L } == true }

            override fun canShare(chat: String): Boolean = Group.idOf(chat)?.let { id -> store.group(id)?.let { g -> !g.gone && g.isReader(device()?.user.orEmpty()) } == true }
                ?: (store.contact(chat)?.let { it.paired && !it.blocked } == true)

            override fun inChat(chat: String, user: String): Boolean = Group.idOf(chat)?.let { id -> store.group(id)?.isReader(user) == true } ?: (chat == user)

            override suspend fun create(chat: String, location: com.chencohen.ptt.location.SharedLocation): TextMessage {
                markRead(chat)
                val message = TextMessage(newId(), chat, outgoing = true, body = location.place.fallback(), at = this@Messaging.now(), status = MessageStatus.PENDING, secret = takePrivate(chat), replyTo = takeReplying(chat), tone = takeTone(chat), sound = takeSound(chat), location = location)
                store.putMessage(message)
                this@Messaging.publish()
                return message
            }

            override suspend fun deliver(id: String) {
                store.message(id)?.let { this@Messaging.deliver(it) }
            }

            override fun sent(id: String): Boolean = store.message(id)?.let { it.status != MessageStatus.PENDING && it.status != MessageStatus.FAILED } == true

            override suspend fun tell(chat: String, content: com.chencohen.ptt.location.LocationContent, live: Boolean): Boolean = tellPlace(chat, Content(place = content), live)

            override suspend fun tellWatching(chat: String, open: Boolean) {
                tellPlace(chat, Content(mapOpen = ViewingContent(open)), live = true)
            }

            override suspend fun tellNear(chat: String, user: String, near: com.chencohen.ptt.location.NearContent): Boolean =
                tellPlace(alone(user) ?: chat, Content(near = near), live = true)

            /** [user]'s own chat, where I can write to them alone. */
            private fun alone(user: String): String? = user.takeIf { store.contact(it)?.let { c -> c.paired && !c.blocked } == true }

            override val paths: com.chencohen.ptt.location.PathBook get() = store.paths
            override fun messageIds(): Set<String> = store.messages().filter { it.location != null && !it.deleted }.mapTo(HashSet()) { it.id } + undoable.keys

            override suspend fun askPath(chat: String, user: String, ask: com.chencohen.ptt.location.PathAskContent): Boolean =
                tellPlace(alone(user) ?: chat, Content(pathAsk = ask), live = false)

            override suspend fun tellPath(chat: String, user: String, path: com.chencohen.ptt.location.PathContent): Boolean =
                tellPlace(alone(user) ?: chat, Content(path = path), live = false)

            override fun me(): String = device()?.user.orEmpty()
            override fun newId(): String = this@Messaging.newId()

            override suspend fun tellMeet(chat: String, content: com.chencohen.ptt.location.meet.MeetContent, live: Boolean): Boolean = tellPlace(chat, Content(meet = content), live)

            override suspend fun tellWay(chat: String, content: com.chencohen.ptt.location.meet.MeetWayContent): Boolean = tellPlace(chat, Content(meetWay = content), live = true)

            override fun home(): Boolean = homeSince > 0
            override fun ends(chat: String) = com.chencohen.ptt.location.LocationRules.ends(_state.value, chat)
            override fun stopsMet(): Boolean = _state.value.talkSettings.locationStopsMet
            override fun stopsHome(): Boolean = _state.value.talkSettings.locationStopsHome
            override fun front(): Boolean = foreground

            override suspend fun hold(on: Boolean) {
                placesGoOut = on
                if (on) { if (!foreground) open() } else if (idleInBack() && waking == 0) socket.stop()
            }

            override fun wentLive(message: TextMessage) {
                val group = Group.idOf(message.user)?.let { store.group(it) ?: return }
                val contact = if (group == null) store.contact(message.user) ?: return else null
                notifier?.photosJoined(contact, group, unreadShown(message.user))
            }
        },
        scope, routePlanner,
    )

    /** Where this phone is, read [ageMs] ago ([MessagingController.placeHere]). */
    internal fun placeHere(place: com.chencohen.ptt.location.Place, ageMs: Long) = location.here(place.copy(at = serverClock.serverNow() - ageMs.coerceAtLeast(0)))

    /** [content] (where I am, how close, that I look at the map) to [chat], never a push; [live]: only to the phones connected now. False: it didn't go. */
    private suspend fun tellPlace(chat: String, content: Content, live: Boolean): Boolean {
        if (live && socket.state.value !is SocketState.Live) return false
        return try {
            val group = Group.idOf(chat)
            if (group != null) groups.send(group, content, PushKind.NONE, ephemeral = live)
            else {
                val contact = store.contact(chat)?.takeIf { it.paired && !it.blocked } ?: return false
                sender.send(contact.user, content, pushKind = PushKind.NONE, ephemeral = live)
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    /** Stay connected's service runs: bursts play without the app on screen. */
    var stayConnected = false

    /** The blobs on the server (a buffered push is read from here too). */
    internal val blobs: BlobApi = blobApi ?: object : BlobApi {
        override suspend fun read(id: String, onBytes: suspend (ByteArray) -> Unit) = throw BlobException(0, "No server")
        override suspend fun put(id: String, peer: String?, group: String?, bytes: ByteArray) = throw BlobException(0, "No server")
    }

    /** The tracks the server kept of the call [message] (its id is the call's), that this user may read. */
    suspend fun keptCall(message: TextMessage): KeptCall {
        val group = Group.idOf(message.user)
        return api.callRecording(message.id, if (group == null) message.user else null, group)
    }

    /** Reads blob [id] (a kept call's track) from the server, as it arrives. */
    suspend fun readBlob(id: String, onBytes: suspend (ByteArray) -> Unit) = blobs.read(id, onBytes)

    val talk: Talk = Talk(
        scope = scope, store = store, clips = clipFiles,
        blobs = blobs,
        sendFrame = socket::sendFrame,
        connected = { socket.state.value is SocketState.Live || socket.state.value is SocketState.Syncing },
        sendContent = { chat, content, pushKind ->
            val group = Group.idOf(chat)
            // An urgent push, and one to a chat I connected anyway, wakes a phone that saves its battery too.
            val wakes = content.clip?.urgent == true || chat in _state.value.saver.connected
            if (group != null) groups.send(group, content, pushKind, wakeSaving = wakes) else sender.send(chat, content, pushKind = pushKind, wakeSaving = wakes)
        },
        me = ::device, now = now, random = random, serverNow = { serverClock.serverNow() },
        prefs = object : TalkPrefs {
            override val catchUp: CatchUpMode
                get() = settings.catchUp?.let { name -> CatchUpMode.entries.firstOrNull { it.name == name } } ?: CatchUpMode.SHORTEN_PAUSES

            override fun notifyOnly(chat: String): Boolean = chat in settings.notifyOnlyChats
            override fun urgentThroughDnd(chat: String): Boolean = chat in settings.urgentThroughDndChats
            override fun dismissals(): Map<String, Long> = settings.talkDismissals
            override fun saveDismissals(all: Map<String, Long>) {
                settings.talkDismissals = all
            }

            override val unmute: Boolean get() = settings.unmuteForTalk
            override val talkVolume: Double get() = settings.talkVolume
            override fun saveTalkVolume(share: Double) {
                settings.talkVolume = share
                _state.update { it.copy(talkSettings = it.talkSettings.copy(talkVolume = share)) }
            }
            override val lowerOthers: Boolean get() = settings.lowerOthersForTalk
            override val urgentVolume: Double? get() = settings.urgentVolume.takeIf { settings.urgentFullVolume }
        },
        publish = ::publish,
        awake = { foreground || stayConnected },
    ).also {
        it.hearNow = { hearNow }
        it.texts.enabled = { settings.writeOutPushes }
        it.pushWords = { chat -> _state.value.talkSettings.pushWordsTo(chat) }
        it.sendVoiceDraft = { chat, text, ms -> sendVoiceDraft(chat, text, ms) }
        it.sendVoiceText = { chat, words, clip, ms -> sendVoiceText(chat, words, clip, ms) }
        it.texts.language = { chat -> _state.value.talkSettings.speechLanguageIn(chat, phoneLanguage()) }
    }

    /** The phone's language as a code ("he", "en", "de"; the platform sets it): Settings' Speech language "Phone's language". */
    var phoneLanguage: () -> String = { "en" }

    /** This phone's screen, physical pixels, short side first (the platform sets it): told to contacts (AboutContent). */
    var screenWidthPx = 0
    var screenHeightPx = 0

    /** Shared pictures, videos and files (2026-11-28, hen). */
    val media: com.chencohen.ptt.media.MediaSharing = com.chencohen.ptt.media.MediaSharing(
        store = store, files = mediaFiles, blobs = blobs, random = random, now = now,
        screens = ::screensIn, myScreen = { screenWidthPx }, publish = ::publish, newId = ::newId,
        scope = scope,
        send = { chat, content, pushKind, pushUser ->
            val group = Group.idOf(chat)
            if (group != null) groups.send(group, content, pushKind, pushUser = pushUser) else sender.send(chat, content, pushKind = pushKind, pushUser = pushUser)
        },
        cacheLimit = { _state.value.talkSettings.mediaCacheGb.coerceAtLeast(1) * com.chencohen.ptt.media.MediaSharing.GB },
        clearWhenLow = { _state.value.talkSettings.clearCacheWhenLow },
        streamVideos = { _state.value.talkSettings.streamVideos },
        unmetered = { unmetered() },
        charging = { charging() },
        pluggedIn = { if (ownPercent < 0) false else charging() },
        saving = { _state.value.saver.own },
        uploadPolicy = {
            _state.value.talkSettings.let { com.chencohen.ptt.media.UploadPolicy(it.uploadOriginals, it.uploadWifiCharging, it.requestedOriginals, it.uploadPictures) }
        },
        myFiles = { api.myFiles() },
        unpacks = ::unpacks,
    )

    /** Whether every app that may open an original shared in [chat] unpacks it: its readers', and this user's other phones unless they said no. */
    private fun unpacks(chat: String): Boolean {
        val me = device()?.user ?: return false
        val readers = Group.idOf(chat)?.let { id -> store.group(id)?.readers?.map { it.user } ?: return false } ?: listOf(chat)
        return store.unpacks(me) != false && readers.filter { it != me }.all { store.unpacks(it) == true }
    }

    /** Film live (hen, 2026-12-21): the films sent while they are filmed, and watching them. */
    val films: com.chencohen.ptt.media.live.LiveFilms = com.chencohen.ptt.media.live.LiveFilms(
        store = store, media = media, files = mediaFiles, blobs = blobs, random = random, now = now, newId = ::newId, scope = scope,
        screens = ::screensIn, publish = ::publish, deliver = { deliver(it) },
        send = { chat, content ->
            val group = Group.idOf(chat)
            if (group != null) groups.send(group, content, PushKind.SYNC) else sender.send(chat, content, pushKind = PushKind.SYNC)
        },
        // What is left to send after filming goes on in the back, with the sending notification.
        onLeft = { id, left -> _mediaSends.update { if (left) it + id else it - id } },
        tellWatching = ::sendWatching,
        nameOf = { user -> store.contact(user)?.name?.ifBlank { null } ?: user },
    ).also { films -> media.onRevoked = films::dropped }

    /** Photo series (hen, 2026-12-28): photos that join one message as they are taken. */
    val series: com.chencohen.ptt.media.PhotoSeries = com.chencohen.ptt.media.PhotoSeries(
        store = store, media = media, now = now, scope = scope, deliver = { deliver(it) },
        delete = { deleteMessage(it) }, write = { id, words -> editText(id, words) }, tellTaking = ::sendTaking,
        onGrowing = { growing -> _state.update { it.copy(growing = growing) } },
    ).also { films.series = it }

    /** Photo [source], taken while film [messageId] is streamed, joins the film's message; a full one is followed by another message. */
    suspend fun joinFilm(chat: String, messageId: String, source: String) {
        if (media.join(messageId, source) != null) media.tellJoined(messageId) else shareMedia(chat, listOf(source), "")
    }

    /** The account kept in the user's own Journal (hen, 2026-12-25): this phone's part of it. */
    internal val backup = com.chencohen.ptt.backup.JournalBackup(
        scope = scope, store = store, api = api, now = now,
        files = com.chencohen.ptt.backup.BackupFiles(
            me = { device()?.user },
            nameOf = { who -> (Group.idOf(who)?.let { store.group(it)?.name } ?: store.contact(who)?.name)?.ifBlank { null } ?: who },
            partKey = media::keyOf,
            original = media::originalOnServer,
        ),
    )

    /** Originals of mine wait for Wi-Fi and a charger: the platform runs [uploadOriginalsNow] when both are there, or ([either]) one. */
    var scheduleOriginalUploads: (either: Boolean) -> Unit = {}

    init {
        media.onAsks = { chat ->
            val waiting = media.waiting().filter { it.chat == chat && it.askers.isNotEmpty() && !it.uploading }
            val name = Group.idOf(chat)?.let { store.group(it)?.name } ?: store.contact(chat)?.name ?: chat
            notifier?.originalsAsked(chat, name, waiting, talkSettings().requestedOriginals == com.chencohen.ptt.media.RequestedOriginals.ASK)
        }
        media.onWaitingForConditions = { either -> scheduleOriginalUploads(either) }
    }

    /**
     * The platform's run for originals that waited for Wi-Fi and a charger (Android's WorkManager, with the app closed
     * too): they start, and the connection stays while they go up.
     */
    suspend fun uploadOriginalsNow() {
        media.uploadPending()
        wake()
    }

    /** The buttons on the requests' notification: [now] at once; else on Wi-Fi while charging, or ([decline]) not at all. */
    fun answerOriginalRequests(chat: String, now: Boolean, decline: Boolean) {
        scope.launch { media.answerRequests(chat, now, decline) }
    }

    // Declared before the init below that watches it (2026-12-10: declared further down, it was still null there and
    // that watch died at every start with a NullPointerException).
    private val _mediaSends = MutableStateFlow<Set<String>>(emptySet())

    init {
        // Photos that join a message go on in the back too, with the sending notification.
        media.onJoining = { id, going -> _mediaSends.update { if (going) it + id else it - id } }
        // The last original got (or given up) with the app in the back: the connection kept for it closes (2026-12-01).
        scope.launch {
            media.originals.map { all -> all.values.any { it.busy } }.distinctUntilChanged().drop(1).collect { getting ->
                if (!getting && idleInBack() && waking == 0) socket.stop()
            }
        }
        // The last of my media sends ended with the app in the back: the connection kept for it closes (2026-12-06).
        scope.launch {
            _mediaSends.map { it.isNotEmpty() }.distinctUntilChanged().drop(1).collect { going ->
                if (!going && idleInBack() && waking == 0) socket.stop()
            }
        }
    }

    /** Whether the phone is on Wi-Fi or another network that isn't metered (the platform sets it): originals go up then. */
    var unmetered: () -> Boolean = { false }

    /**
     * Whether the phone is charging, for originals that go up only while it is (2026-12-06, hen). A phone whose
     * battery isn't told (setBattery never called: iOS for now) counts as charging, so its originals don't wait forever.
     */
    var charging: () -> Boolean = { ownPercent < 0 || ownCharging }

    /**
     * What this phone keeps of a shared item, and who else holds what (the viewer's Info): the one who shared it has the
     * original; everyone else the preview made for their screen, reached them when their receipt came (mine), unknown
     * otherwise.
     */
    fun mediaKeeping(messageId: String, itemId: String): com.chencohen.ptt.media.MediaKeeping? {
        val kept = media.keeping(messageId, itemId) ?: return null
        val message = store.message(messageId) ?: return kept
        val item = message.media?.items?.firstOrNull { it.id == itemId } ?: return kept
        val me = device()?.user
        val owner = if (message.outgoing) me else message.author ?: message.user
        val chat = message.user
        val others = Group.idOf(chat)?.let { id -> store.group(id)?.readers?.map { it.user }.orEmpty() } ?: listOf(chat)
        val told = settings.contactScreens
        val peers = (listOfNotNull(owner) + others).distinct().filter { it != me }.map { user ->
            if (user == owner) com.chencohen.ptt.media.PeerHolds(user, original = true, previewWidth = 0, has = true)
            else {
                val width = com.chencohen.ptt.media.PreviewSpec.pick(item.previews, told[user] ?: com.chencohen.ptt.media.PreviewSpec.DEFAULT_WIDTH)?.width ?: 0
                val has = when {
                    !message.outgoing -> null
                    Group.idOf(chat) != null -> user in message.deliveredTo || user in message.readBy
                    else -> message.deliveredAt != null || message.readAt != null || message.status == MessageStatus.DELIVERED || message.status == MessageStatus.READ
                }
                com.chencohen.ptt.media.PeerHolds(user, original = false, previewWidth = width, has = has)
            }
        }
        // What each phone said it holds wins over what is inferred; a user's phones each get a line.
        val holders = media.holdersOf(messageId, itemId).filter { it.device != (device()?.deviceNumber ?: -1) || it.user != me }
        val reported = holders.groupBy { it.user }
        val merged = peers.flatMap { peer ->
            reported[peer.user]?.map { h ->
                peer.copy(original = h.original == HeldOriginal.SOURCE, device = h.device, held = h.original, keptWidth = h.previewWidth, journal = h.journal, toldAt = h.at, keptWidths = keptWidths(h), keptClip = h.clip, has = peer.has ?: (h.previewWidth > 0 || h.original != HeldOriginal.NONE))
            } ?: listOf(peer)
        } + reported.filterKeys { u -> peers.none { it.user == u } }.values.flatten().map { h ->
            com.chencohen.ptt.media.PeerHolds(h.user, h.original == HeldOriginal.SOURCE, 0, true, h.device, h.original, h.previewWidth, h.journal, h.at, keptWidths(h), h.clip)
        }
        return kept.copy(peers = merged)
    }

    /** Every preview width [h]'s phone said it keeps; an old report only has its widest. */
    private fun keptWidths(h: com.chencohen.ptt.media.MediaSharing.Holder): List<Int> =
        h.widths.ifEmpty { listOfNotNull(h.previewWidth.takeIf { it > 0 }) }

    /** Asks the chat's phones what they hold of an item (the viewer's Info, so it is fresh). */
    fun askHoldings(messageId: String, itemId: String) = media.askHoldings(messageId, itemId)

    /** The screen widths of the phones that see [chat]: this phone's, and the contact's or each member's as told. */
    private fun screensIn(chat: String): List<Int> {
        val told = settings.contactScreens
        val others = Group.idOf(chat)?.let { id -> store.group(id)?.readers?.map { it.user }.orEmpty() } ?: listOf(chat)
        val me = device()?.user
        return (others.filter { it != me }.map { told[it] ?: com.chencohen.ptt.media.PreviewSpec.DEFAULT_WIDTH } +
            (screenWidthPx.takeIf { it > 0 } ?: com.chencohen.ptt.media.PreviewSpec.DEFAULT_WIDTH)).distinct()
    }

    /**
     * Shares [sources] (content URIs the user picked or shared to Talk) in [chat]: read, previews made for the screens
     * there, kept as messages and sent (uploaded first). Answers the messages.
     */
    /** Reads [sources] for [chat] into a draft: shown in the chat with its caption written in place, not sent yet. */
    suspend fun draftMedia(chat: String, sources: List<String>, ready: (index: Int) -> Unit = {}): List<TextMessage> =
        media.prepare(chat, sources, "", keep = false, ready = ready)

    /**
     * Picture [itemId] of message [messageId] (a draft, or sent, mine or anyone's in the chat: 2026-11-29, hen) given the
     * composition [crop] (null: all of it). Shared from this phone: previews made again from the original; otherwise the
     * chat is asked, and the phone that shared it makes them. Quiet either way. Answers the item now; null: not done.
     */
    suspend fun recrop(messageId: String, itemId: String, crop: CropContent?): AttachmentContent? = media.recrop(messageId, itemId, crop)

    /** The words above item [itemId] of my message [messageId], set after sending (a quiet edit). */
    suspend fun setMediaText(messageId: String, itemId: String, text: String): Boolean = media.setText(messageId, itemId, text)

    /** Picture [itemId] of my message [messageId] shows first in its group, for everyone (a quiet edit; MediaSharing.showFirst). */
    suspend fun showFirst(messageId: String, itemId: String): Boolean = media.showFirst(messageId, itemId)

    /** Picture or video [itemId] of my message [messageId] shown as a [square] or whole, for everyone (a quiet edit; MediaSharing.setSquare). */
    suspend fun setSquare(messageId: String, itemId: String, square: Boolean): Boolean = media.setSquare(messageId, itemId, square)

    /** Pictures of my message [messageId] joined with the ones before them or set apart, for everyone (a quiet edit; MediaSharing.group). */
    suspend fun groupPictures(messageId: String, wanted: Map<String, Boolean>): Boolean = media.group(messageId, wanted)

    /** Takes item [itemId] out of my message [messageId] for everyone (a message's last item: delete the message instead). */
    suspend fun removeMediaItem(messageId: String, itemId: String): Boolean = media.removeItem(messageId, itemId)

    /** Puts item [itemId] back into my message [messageId], within the Undo's seconds (MediaSharing.undoRemoval). */
    suspend fun undoRemoval(messageId: String, itemId: String): Boolean = media.undoRemoval(messageId, itemId)

    /** Ends the Undo of item [itemId] taken out of [messageId] now (MediaSharing.removeNow). */
    suspend fun removeNow(messageId: String, itemId: String) = media.removeNow(messageId, itemId)

    /** Sends a draft [draftMedia] made, with [caption]. */
    suspend fun sendDraft(drafts: List<TextMessage>, caption: String, removed: Set<String> = emptySet(), texts: Map<String, String> = emptyMap(), choices: Map<String, com.chencohen.ptt.media.PictureChoice> = emptyMap()): List<TextMessage> =
        media.keep(drafts, caption, removed, texts = texts, choices = choices).map { deliver(it) }

    /**
     * Sends a draft's pictures before their caption (2026-11-28, hen, option A): they come in quietly (no notification,
     * a silent push); [commitCaption] sends the caption, and that notifies. Answers the messages, kept at once (their
     * delivery goes on in the background), so the caption box can join the first.
     */
    fun sendPicturesFirst(drafts: List<TextMessage>, removed: Set<String> = emptySet(), texts: Map<String, String> = emptyMap(), choices: Map<String, com.chencohen.ptt.media.PictureChoice> = emptyMap()): List<TextMessage> {
        val kept = media.keep(drafts, "", removed, quiet = true, texts = texts, choices = choices)
        kept.firstOrNull { it.media?.quiet == true }?.let { captionsOpen += it.id }
        scope.launch { for (m in kept) deliver(m) }
        return kept
    }

    /** The caption boxes open on this phone's screen now (sent first, not committed), and what each holds. */
    private val captionsOpen = LinkedHashSet<String>()
    private val captionWords = HashMap<String, String>()

    /**
     * The caption of pictures sent with [sendPicturesFirst] (empty: none): here at once, then to the chat as an edit
     * that notifies. If the pictures haven't gone yet, they go with it (deliver reads the message again).
     */
    suspend fun commitCaption(id: String, caption: String): Boolean {
        captionsOpen.remove(id)
        captionWords.remove(id)
        val message = store.message(id)?.takeIf { it.outgoing && it.media?.quiet == true } ?: return false
        val text = caption.trim().take(com.chencohen.ptt.media.MediaSharing.MAX_CAPTION)
        val shared = message.media!!.copy(caption = text, quiet = false)
        val gone = message.status == MessageStatus.SENT || message.status == MessageStatus.DELIVERED || message.status == MessageStatus.READ
        // Not gone yet: they go whole, caption and all. Gone: the caption follows, and is tried again on the next
        // connection until it went (captionHere).
        store.putMessage(message.copy(media = shared, body = com.chencohen.ptt.media.MediaSharing.fallback(shared), captionHere = gone && message.captionHere))
        publish()
        editWanted.remove(id)
        if (!gone) return true
        return sendCaption(message.user, id, text).also { if (it) captionWent(id) }
    }

    private fun captionWent(id: String) {
        store.message(id)?.takeIf { it.captionHere }?.let { store.putMessage(it.copy(captionHere = false)) }
    }

    /**
     * The caption boxes this phone opened that aren't on its screen (2026-11-30, hen's S25): one the app was killed
     * with is committed empty (the pictures alone, which notifies them), and a caption committed while offline goes
     * now. Once connected.
     */
    internal suspend fun finishCaptions() {
        for (m in store.messages()) {
            if (!m.outgoing || !m.captionHere || m.id in captionsOpen) continue
            when {
                m.media?.quiet == true -> commitCaption(m.id, "")
                m.status == MessageStatus.SENT || m.status == MessageStatus.DELIVERED || m.status == MessageStatus.READ ->
                    if (sendCaption(m.user, m.id, m.media?.caption.orEmpty())) captionWent(m.id)
                else -> captionWent(m.id)
            }
        }
    }

    private suspend fun sendCaption(chat: String, id: String, text: String): Boolean {
        val at = now()
        val content = Content(edit = EditContent(id, text, at, EditContent.FINAL, notify = true))
        return try {
            val group = Group.idOf(chat)
            if (group != null) groups.send(group, content, PushKind.MESSAGE) else sender.send(chat, content, pushKind = PushKind.MESSAGE)
            sendEdit(chat, EditContent(id, editedAt = at, stage = EditContent.CANCEL))
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("TalkEdit: caption of $id not sent: $e")
            false
        }
    }

    suspend fun shareMedia(chat: String, sources: List<String>, caption: String): List<TextMessage> {
        val messages = media.prepare(chat, sources, caption)
        return messages.map { deliver(it) }
    }

    val live: com.chencohen.ptt.talk.LiveTalk = com.chencohen.ptt.talk.LiveTalk(
        scope = scope,
        tokens = { peer, group -> api.talkToken(peer, group) },
        available = { api.liveTalk() },
        serverUrl = { settings.serverUrl },
        sendContent = { chat, content, pushKind ->
            val group = Group.idOf(chat)
            if (group != null) groups.send(group, content, pushKind) else sender.send(chat, content, pushKind = pushKind)
        },
        now = now, random = random,
        audio = LIVE_TALK_AUDIO,
        busy = { talk.busy },
        cameraShape = { talk.videoCapture?.uprightShape ?: 0 },
        audience = { chat -> talkAudience(chat) },
        keyStore = store.store,
    )

    init {
        // Who this phone is next to, kept across a restart (Together.kt); the first Wi-Fi word checks it again.
        val kept = runCatching { settings.together }.getOrDefault(emptyMap())
        if (kept.isNotEmpty()) {
            _state.update { it.copy(together = kept) }
            live.holdUsers(kept.keys)
        }
        talk.togetherWith = { chat, user -> com.chencohen.ptt.talk.TogetherRules.appliesIn(chat) && isTogether(user) }
        talk.onEcho = { chat, users -> echoCaught(chat, users) }
    }

    /**
     * Who reads what this phone sends to [chat], for its talk key (LiveTalk): a group's readers and the devices its
     * Send goes to; a pair's devices with a session, theirs and my other ones (registration ids: a device replaced).
     */
    internal fun talkAudience(chat: String): String {
        Group.idOf(chat)?.let { id ->
            val group = store.group(id) ?: return ""
            return (group.readers.map { it.user }.sorted() + group.devices.entries.sortedBy { it.key }.map { "${it.key}:${it.value}" }).joinToString(",")
        }
        return listOfNotNull(chat, device()?.user).distinct().flatMap { user ->
            engine.sessionDevices(user).sorted().map { d -> "$user.$d:${engine.remoteRegistrationId(DeviceAddress(user, d)) ?: 0}" }
        }.joinToString(",")
    }

    val calls: com.chencohen.ptt.calls.Calls = com.chencohen.ptt.calls.Calls(
        scope = scope,
        me = { device()?.user },
        tokens = { call, peer, group -> api.callToken(call, peer, group) },
        serverUrl = { settings.serverUrl },
        sendContent = { chat, content, pushKind ->
            val group = Group.idOf(chat)
            if (group != null) groups.send(group, content, pushKind) else sender.send(chat, content, pushKind = pushKind)
        },
        putEntry = { entry ->
            store.putMessage(entry)
            publish()
        },
        entry = { id -> store.message(id) },
        saveCalls = { talkSettings().saveCalls },
        keepOnServer = { call, peer, group, on -> api.recordCall(call, peer, group, on) },
        serverKeepsCalls = { settings.serverKeepsCalls },
        logEvent = { call, peer, group, event -> api.logCallEvent(call, peer, group, event) },
        onCall = {
            talk.callStarted()
            live.leaveNow()
            // The call has the audio from here on, before its room is joined (P9).
            followAudio()
        },
        now = now, random = random,
    )

    /**
     * Push-to-video in [chat] may go as H.265: chosen in Settings › Calls › Video, and every other phone there said
     * it decodes H.265 (ContentCodec.caps); otherwise VP8. One format per burst, no second copy.
     */
    fun videoH265For(chat: String?): Boolean {
        if (chat == null || talkSettings().callVideo != com.chencohen.ptt.calls.CallVideo.H265) return false
        val me = device()?.user
        val users = Group.idOf(chat)?.let { id -> store.group(id)?.readers?.map { it.user }?.filter { it != me } } ?: listOf(chat)
        return users.isNotEmpty() && users.all { ContentCodec.decodesH265(it) }
    }

    // Before init: its collectors may run at once (an immediate dispatcher) and follow the audio owner.
    private val _audioOwner = MutableStateFlow(com.chencohen.ptt.calls.AudioOwner.NONE)

    /**
     * Who may set the phone's audio mode now (refactor step 6, P9; [com.chencohen.ptt.calls.AudioOwner]): a call of
     * Calls' while it rings, is placed or on; talk while a room is joined, a press is on or a push plays; else nobody.
     * Android's talk audio (SpeakerphoneMic, the room's call speaker, the Telecom talk session) follows it.
     */
    val audioOwner: StateFlow<com.chencohen.ptt.calls.AudioOwner> = _audioOwner.asStateFlow()

    /** The platform follows [audioOwner] at once, on Messaging's thread (Android: TalkAudio.follow). */
    var onAudioOwner: (com.chencohen.ptt.calls.AudioOwner) -> Unit = {}

    init {
        if (LIVE_TALK_AUDIO || LIVE_TALK_VIDEO) talk.live = live
        live.held = { chat -> talk.isDismissed(chat) }
        live.forOthers = { com.chencohen.ptt.talk.HeardRules.roomsForOthers(foreground, soundRights?.granted() ?: true) }
        live.mineIn = { talk.runs.activeChat }
        live.pausedIn = { talk.runs.pausedChats }
        // Live for exactly as long as they transmit (2026-11-25, hen): their beats, and their microphone going quiet.
        live.onBeat = { identity, beat -> talk.onBeat(identity, beat.burstId, beat.handsFree, beat.handsFreeAgeMs, beat.stopped) }
        talk.tellsMuted = { chat -> _state.value.talkSettings.tellsMuted(chat) }
        // "Playing now" through the room (RoomHeard), ahead of the chat message that says it.
        live.onHeard = { c, i, b, s -> talk.onRoomHeard(c, i, b, s) }
        // Batteries through the room (RoomBattery): mine to who wants it as they come in, theirs as it comes.
        live.onJoined = { chat, user -> roomBatteryFor(chat, user) }
        live.onBattery = { chat, identity, level ->
            val user = Identity.user(identity)
            if (chat == user && Group.idOf(chat) == null && store.contact(user)?.let { it.paired && !it.blocked } == true) {
                takeBattery(user, BatteryContent(level.percent, level.charging), byRoom = true)
            }
        }
        // What the others show of my video (RoomView): the lines on my picture held in full screen.
        live.onView = { chat, identity, seen -> com.chencohen.ptt.talk.RoomViews.heard(chat, identity, seen, now()) }
        live.onStopped = { identity -> talk.onStopped(identity) }
        live.onLost = { chat -> talk.onRoomLost(chat) }
        live.msSinceShownLive = { talk.msSinceMicShownLive() }
        talk.sendVideo = { chat -> talkSettings().pushVideoFor(chat) }
        talk.keepsVideo = { chat -> chat in settings.keepVideoChats }
        // A call carries the media (a call placed or on, or the talk room turned into one): no push touches it.
        talk.inCall = { com.chencohen.ptt.calls.CallStage.of(calls.state.value, talk.state.value.roomCall).carriesMedia }
        talk.foreground = { foreground }
        talk.pushTone = { chat -> toneOf(chat) }
        // Whisper is my voice's only (2026-12-16, hen): pictures and files go as Normal, and don't use it up.
        talk.whisperLevel = { chat -> Whisper.levelNow(talkSettings(), chat, now()) }
        media.toneOf = { chat -> ChatTones.forText(toneOf(chat)) }
        media.toneUsed = { chat -> toneUsed(chat) }
        media.takeSound = { chat -> takeSound(chat) }
        media.takePrivate = { chat -> takePrivate(chat) }
        talk.toneUsed = { chat -> toneUsed(chat) }
        talk.chatOnScreen = { chat -> readsAtOnce(chat) || (openChat == chat && seenInFront()) }
        talk.savesOwn = { chat -> savesOwn(chat) }
        // While this phone saves its battery, their pill's Push after a saved push doesn't hold the room either: a press joins.
        live.savingFor = { chat -> savesOwn(chat) || talk.savingFrom(chat) }
        // No talk room while a call has the media (P9): the plan joins none, and looks again when it ends.
        live.phoneCall = { com.chencohen.ptt.calls.CallStage.of(calls.state.value, null).carriesMedia }
        scope.launchCollect(calls.state) { c ->
            val was = _state.value.call != null
            val hadMedia = com.chencohen.ptt.calls.CallStage.of(_state.value.call, null).carriesMedia
            _state.update { it.copy(call = c) }
            if (was != (c != null)) applyWarmCamera()
            if (hadMedia != com.chencohen.ptt.calls.CallStage.of(c, null).carriesMedia) live.replan()
            followAudio()
        }
        scope.launchCollect(live.state) { l ->
            _state.update { it.copy(live = l) }
            followAudio()
        }
        _state.update { it.copy(talkSettings = talkSettings()) }
        scope.launchCollect(socket.state) { socket ->
            _state.update { it.copy(socket = socket) }
            // Connected: the contacts whose battery is in my headers hear it (again), at most hourly each, so a switch
            // turned on before this version, or a reinstall on their side, still gets their battery through the room
            // (2026-12-05, Sharon: the switch had been on since before 1.4.58, so hen's phone never learned it).
            if (socket is SocketState.Live) {
                settings.batteryHeaderChats.filter { Group.idOf(it) == null && wantTold[it]?.let { at -> now() - at < BatteryRules.WANT_AGAIN_MS } != true }
                    .forEach { tellBatteryWant(it, true) }
            }
        }
        scope.launchCollect(talk.state) { talk ->
            _state.update { it.copy(talk = talk) }
            followAudio()
        }
    }

    private fun followAudio() {
        val t = talk.state.value
        val talkInUse = live.state.value.room != null || t.own != null || t.playing != null || t.alsoPlaying.isNotEmpty() || t.roomCall != null
        val owner = com.chencohen.ptt.calls.AudioOwner.of(com.chencohen.ptt.calls.CallStage.of(calls.state.value, null), talkInUse)
        if (_audioOwner.value == owner) return
        _audioOwner.value = owner
        _state.update { it.copy(audioOwner = owner) }
        runCatching { onAudioOwner(owner) }
    }

    private fun device(): EnrolledDevice? = settings.device?.takeIf { it.deviceNumber > 0 }

    /** This device as the server knows it; null before enrolling. */
    fun self(): EnrolledDevice? = device()

    /** The server part of this phone's codes (PairCode.server). */
    fun serverPart(): String? = PairCode.serverOf(settings.serverFingerprint)

    private fun deviceKey(): String? = device()?.let { "${it.user}/${it.deviceNumber}" }

    /** The app came to the front: keys, /ws, and the push registration. */
    private var sourcesCheckedAt = Long.MIN_VALUE / 2

    suspend fun start() {
        foreground = true
        location.resume()
        updateViewing()
        // A push isn't late here any more.
        phoneChanged()
        resumeWriting()
        // Back in front on a chat: its room again, and the others warmed again.
        // The Talk tab's chosen chat counts as on screen too (its room joined again as media if it was call audio).
        chatJoined()?.let { chat ->
            if (LIVE_TALK_AUDIO || LIVE_TALK_VIDEO) live.show(chat)
            if (warmSent != chat) sendWarm(chat, true)
        }
        open()
        // Once a run: this phone's app version to contacts not told it yet.
        if (!aboutShared) {
            aboutShared = true
            scope.launch {
                socket.state.first { it is SocketState.Live }
                shareAbout()
                shareColors()
            }
        }
        // Plugged in or unplugged while the app was away.
        scope.launch {
            kotlinx.coroutines.withTimeoutOrNull(30_000) { socket.state.first { it is SocketState.Live } } ?: return@launch
            shareBattery()
            shareStatus()
        }
        // Coming to the front at most once a day: the files this phone shared are checked to be where they were (who
        // holds what).
        // Coming to the front: the cache kept within its limit (and cleared when the phone runs low).
        scope.launch { runCatching { media.trimCache() } }
        // And the originals of what I shared that haven't gone up yet, on Wi-Fi.
        scope.launch {
            socket.state.first { it is SocketState.Live }
            runCatching { media.uploadPending() }
            // Drafts the app was closed with: their previews go from the server.
            runCatching { media.dropLeftDrafts() }
        }
        if (now() - sourcesCheckedAt >= SOURCES_CHECK_EVERY) {
            sourcesCheckedAt = now()
            scope.launch {
                socket.state.first { it is SocketState.Live }
                runCatching { media.checkSources() }
            }
        }
        // Once a run: history not answered yet is asked for again.
        if (!historyAskedThisRun && (store.meta.historyWanted.isNotEmpty() || store.meta.groupHistoryWanted.isNotEmpty())) {
            historyAskedThisRun = true
            scope.launch {
                socket.state.first { it is SocketState.Live }
                askForHistory()
                groups.askForHistory()
            }
        }
        // Once a run: this user's email to contacts (some paired since it was last said).
        if (!profileShared && (settings.myEmail != null || settings.myGender != Gender.NOT_SET || store.pictureId("") != null || store.meta.faceGiftsOff)) {
            profileShared = true
            scope.launch {
                socket.state.first { it is SocketState.Live }
                shareProfile()
            }
        }
    }

    private var profileShared = false
    private var aboutShared = false
    private var historyAskedThisRun = false
    private val historyAskedAt = mutableMapOf<String, Long>()

    // --- History from contacts (2026-11-28, hen: "if someone installs the app new, it requests the full history from
    // the peer"; "for now make it resilient by requesting history from the peer") -------------------------------------

    /**
     * Asks each contact this install wants history from ([Meta.historyWanted]: paired here with no messages, as a new
     * install is) for their chat's history. Asked again each run until they answer: their phone can open it only once
     * its user accepted this install's new key.
     */
    internal suspend fun askForHistory(only: String? = null) {
        val wanted = store.meta.historyWanted
        for (user in wanted) {
            if (only != null && user != only) continue
            val contact = store.contact(user)?.takeIf { it.paired && !it.blocked }
            if (contact == null) {
                store.meta = store.meta.let { it.copy(historyWanted = it.historyWanted - user) }
                continue
            }
            try {
                sender.send(user, Content(historyRequest = HistoryRequestContent()), pushKind = PushKind.SYNC)
                println("TalkHistory: asked $user for our history")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("TalkHistory: couldn't ask $user: $e")
            }
        }
    }

    /** Contacts that came from the server with no messages here: this install wants their history. */
    private fun wantHistoryFrom(users: List<String>) {
        val fresh = users.filter { store.messagesWith(it).isEmpty() }
        if (fresh.isEmpty()) return
        store.meta = store.meta.let { it.copy(historyWanted = it.historyWanted + fresh) }
        scope.launch {
            socket.state.first { it is SocketState.Live }
            askForHistory()
        }
    }

    /**
     * [contact] asked for our chat's history: sent back end to end, in parts that fit an envelope, oldest first; an
     * empty last part when there is none. (Their message opened here, so this phone trusts the key it came with: a new
     * install's is trusted once this user accepted it.)
     */
    private suspend fun sendHistory(contact: Contact, request: HistoryRequestContent) {
        val messages = store.messagesWith(contact.user).filter {
            it.clip == null && it.call == null && (request.before == 0L || it.at < request.before) && !(it.media?.quiet == true && it.outgoing)
        }
        val parts = historyParts(messages)
        println("TalkHistory: ${contact.user} asked for our history: ${messages.size} messages in ${parts.size} parts")
        // Their own face goes back with the first part (2026-12-07, hen): the first phone to answer gives it.
        val face = yourFace(contact.user)
        for ((i, items) in parts.withIndex()) {
            sender.send(contact.user, Content(history = HistoryContent(items, last = i == parts.lastIndex, yourFace = face.takeIf { i == 0 })), pushKind = PushKind.SYNC)
        }
    }

    /**
     * Part of the history from [contact]: the messages this phone doesn't have yet, as they were, read, quietly (no
     * notification). Pictures keep their shape, when and where they were taken, so the chat lays them out at once;
     * only the last [HISTORY_PREVIEW_DAYS] days' previews are fetched now, the older as they scroll into view
     * (2026-11-28, hen: "it should feel seamless, in the background").
     */
    private fun takeHistory(contact: Contact, history: HistoryContent, originDevice: Int) {
        history.yourFace?.let { takeYourFace(contact.user, it) }
        var added = 0
        val recent = mutableListOf<String>()
        for (sent in history.items) {
            val item = sent.unsealed()
            if (!validId(item.id) || store.message(item.id) != null) continue
            val media = media.accept(item.media, originDevice)
            store.putMessage(
                TextMessage(
                    item.id, contact.user, outgoing = !item.fromSender, body = item.body.take(4_000), at = item.at, read = true,
                    status = if (item.fromSender) MessageStatus.SENT else MessageStatus.DELIVERED,
                    editedAt = item.editedAt.takeIf { it > 0 }, deleted = item.deleted, face = item.face, media = media,
                    replyTo = item.replyTo?.toRef(), secret = item.privately != null, location = item.location?.toShared(),
                ),
            )
            added++
            if (media != null && now() - item.at < HISTORY_PREVIEW_DAYS * 86_400_000L) recent += item.id
        }
        if (recent.isNotEmpty()) scope.launch {
            // Newest first: what the chat shows first.
            for (id in recent.asReversed()) runCatching { this@Messaging.media.fetchPreviews(id, videos = false) }
        }
        if (history.last) store.meta = store.meta.let { it.copy(historyWanted = it.historyWanted - contact.user) }
        println("TalkHistory: ${added} messages of our history from ${contact.user}${if (history.last) " (the last part)" else ""}")
        publish()
    }

    private fun validId(id: String) = id.isNotEmpty() && id.length <= 64

    /** This phone's app version ("1.4.28"), told to contacts (AboutContent); "" when the platform didn't set it. */
    var appVersion: String = ""

    /**
     * Tells each paired contact this phone's app version, when it isn't the one last told them, and whether their urgent
     * pushes come through Do Not Disturb here (urgentOk).
     */
    internal fun shareAbout() {
        val version = appVersion.ifEmpty { return }
        // The screen goes with it (2026-11-28): told again when either changes.
        val base = if (screenWidthPx > 0) "$version|${screenWidthPx}x$screenHeightPx" else version
        // And, per contact, whether I let their urgent through (2026-12-02, Fable's menu): told again when it changes.
        val allowed = settings.urgentThroughDndChats
        fun urgentOk(user: String) = if (user in allowed) AboutContent.URGENT_OK else AboutContent.URGENT_NOT_OK
        fun said(user: String) = "$base|u${urgentOk(user)}"
        val told = settings.versionToldTo
        val contacts = store.contacts().filter { it.paired && !it.blocked && told[it.user] != said(it.user) }
        if (contacts.isEmpty()) return
        scope.launch {
            for (c in contacts) {
                try {
                    sender.send(c.user, Content(about = AboutContent(version, screenWidthPx, screenHeightPx, urgentOk(c.user))), pushKind = PushKind.NONE)
                    settings.versionToldTo = settings.versionToldTo + (c.user to said(c.user))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }

    /** This phone's battery as the platform last said it ([setBattery]); -1: not said. */
    private var ownPercent = -1
    private var batteryWaking = false
    private var ownCharging = false

    /**
     * This phone's battery now (the platform tells it as it changes): recorded, and told to a chat only when it is
     * plugged in or unplugged (shareBattery); the level itself goes only in answer to an ask (2026-12-02, hen).
     */
    fun setBattery(percent: Int, charging: Boolean) {
        val p = percent.coerceIn(0, 100)
        // On Messaging's own thread (the platform tells it from wherever its news comes).
        scope.launch {
            if (p == ownPercent && charging == ownCharging) return@launch
            val plugged = charging != ownCharging || ownPercent < 0
            ownPercent = p
            ownCharging = charging
            shareBattery()
            checkSaving()
            // Plugged in or out: originals that wait for a charger go up, or pause until the next one.
            if (plugged) runCatching { media.conditionsChanged() }
        }
    }

    // --- Saving battery (BatterySaver.kt) -------------------------------------------------------------------------

    /** The server said who saves battery on this connection, so it takes this phone's word too (an older one doesn't). */
    private var saversKnown = false

    /** Whom this phone's user disconnected again while it saves (they aren't let in until it is charged). */
    private val disconnected = mutableSetOf<String>()

    /** Until when each chat stays connected anyway without another word of who connected it (LiveTalk.WARM_FOR). */
    private val connectedUntil = mutableMapOf<String, Long>()

    /** This phone saves its battery, and nobody connected it in [chat] all the same. */
    private fun savesOwn(chat: String): Boolean = _state.value.saver.let { it.own && chat !in it.connectedBy }

    /** [chat]'s contact saves battery and I haven't connected them: a push of mine waits for them as a message. */
    fun savesBattery(chat: String): Boolean = _state.value.saver.of(chat, listOf(chat)).waiting.isNotEmpty()

    /** Works out whether this phone saves its battery now, and does what follows when that changed. */
    private fun checkSaving() {
        val before = _state.value.saver
        if (ownPercent >= 0 && SaverRules.over(ownPercent, ownCharging)) {
            if (settings.savingSkipped) settings.savingSkipped = false
            disconnected.clear()
        }
        val saves = SaverRules.saves(settings.savingBattery, ownPercent, ownCharging, talkSettings().saveOwnBattery, settings.savingSkipped)
        if (saves != settings.savingBattery) settings.savingBattery = saves
        if (saves == before.own) {
            if (saves && before.percent != ownPercent) _state.update { it.copy(saver = it.saver.copy(percent = ownPercent)) }
            return
        }
        connectedUntil.clear()
        _state.update { it.copy(saver = it.saver.copy(own = saves, percent = ownPercent, connectedBy = emptyMap())) }
        // The room someone's open chat keeps this phone in is let go of.
        if (saves) live.warmIn()?.let { chat ->
            live.cool(chat)
            host?.warm(chat, false)
        }
        // Home's chosen chat: its room is left, or joined again now that it no longer saves.
        if (foreground && openChat == null && hereFrom[HERE_SCREEN] != null && (LIVE_TALK_AUDIO || LIVE_TALK_VIDEO)) live.show(chatJoined())
        tellSaving()
        scope.launch { runCatching { media.conditionsChanged() } }
    }

    /**
     * Tells the server whether this phone saves its battery. In the background with the connection closed it opens for
     * it (twice a charge at most), since it is while away that the wake-ups matter; [takeSavers] says it then.
     */
    private fun tellSaving() {
        if (saversKnown && socket.state.value.let { it is SocketState.Live || it is SocketState.Syncing }) {
            val saving = _state.value.saver.own
            scope.launch { socket.sendFrame(SavingBatteryFrame(SavingBattery(saving, connect = saving && talkSettings().connectAnyway))) }
        } else if (!foreground && device() != null) {
            scope.launch { wake(15_000) }
        }
    }

    /** Who saves battery, from the server: first on every connection, which is when this phone says its own. */
    private fun takeSavers(list: Savers) {
        if (!saversKnown) {
            saversKnown = true
            tellSaving()
        }
        val before = _state.value.saver
        val savers = list.users.associate { it.user to it.connect }
        _state.update { it.copy(saver = it.saver.copy(savers = savers, stayed = it.saver.stayed.filterTo(mutableSetOf()) { u -> u in savers })) }
        // The open chat's contact stopped saving: warmed now, as when it was opened.
        openChat?.takeIf { foreground && it in before.savers && it !in savers }?.let { sendWarm(it, true) }
    }

    /**
     * Connect anyway (2026-12-22, hen: "the other user can force the user join the server if he thinks its important"):
     * who saves battery in [chat] is brought into its talk room all the same, until I leave the chat. Their phone says
     * that I did, and may disconnect.
     */
    fun connectAnyway(chat: String) {
        if (openChat != chat) return
        _state.update { it.copy(saver = it.saver.copy(connected = it.saver.connected + chat)) }
        sendWarm(chat, true)
    }

    /** "Don't save this time": this phone doesn't save its battery until it was charged. */
    fun skipSaving() {
        settings.savingSkipped = true
        checkSaving()
    }

    /** Someone's Content.warm while this phone saves its battery: whether it is taken. */
    private fun takesWarmSaving(chat: String, from: String, warm: ViewingContent): Boolean {
        val by = _state.value.saver.connectedBy[chat]
        if (!warm.open) {
            if (by != null && by != from) return false
            endConnected(chat)
            return true
        }
        if (!warm.anyway) return by != null
        if (!talkSettings().connectAnyway || from in disconnected) {
            sendRefused(chat)
            return false
        }
        val until = now() + com.chencohen.ptt.talk.LiveTalk.WARM_FOR
        connectedUntil[chat] = until
        _state.update { it.copy(saver = it.saver.copy(connectedBy = it.saver.connectedBy + (chat to (by ?: from)))) }
        scope.launch {
            delay(com.chencohen.ptt.talk.LiveTalk.WARM_FOR)
            if (connectedUntil[chat] == until) endConnected(chat)
        }
        return true
    }

    private fun endConnected(chat: String) {
        connectedUntil -= chat
        if (chat in _state.value.saver.connectedBy) _state.update { it.copy(saver = it.saver.copy(connectedBy = it.saver.connectedBy - chat)) }
    }

    /** Disconnect: this phone, connected in [chat] though it saves its battery, leaves its room, and they are told. */
    fun disconnectSaving(chat: String) {
        val by = _state.value.saver.connectedBy[chat] ?: return
        disconnected += by
        endConnected(chat)
        live.cool(chat)
        if (openChat != chat) live.hangUp(chat)
        host?.warm(chat, false)
        sendRefused(chat)
    }

    private fun sendRefused(chat: String) {
        scope.launch {
            runCatching {
                val content = Content(warm = ViewingContent(open = false, refused = true))
                val group = Group.idOf(chat)
                if (group != null) groups.send(group, content, PushKind.NONE) else sender.send(chat, content, pushKind = PushKind.NONE)
            }.onFailure { if (it is CancellationException) throw it }
        }
    }

    /**
     * Tells each chat this user shares their battery with, and was already told it, that the phone was plugged in or
     * unplugged (2026-12-02, hen: "keep the plug and unplug"); level steps are not told (they go in answer to an
     * ask). One never told (sharing just turned on) gets the reading now: that is how their phone learns it may ask
     * (2026-12-03, hen: asks go only to those who share). And those it was turned off for that it stopped. Sent as a message (queued, never a wake-up push), so the
     * latest reaches a phone that was away.
     */
    internal fun shareBattery() {
        val shared = talkSettings().batteryShare.filter { Group.idOf(it) == null }.toSet()
        val told = settings.batteryTold
        val tell = shared.filter { chat ->
            val last = told[chat]
            ownPercent >= 0 && (last == null || last == OFF || last.startsWith("c") != ownCharging)
        }.map { it to BatteryContent(ownPercent, ownCharging) } +
            told.keys.filter { it !in shared && told[it] != OFF }.map { it to BatteryContent(-1) }
        if (tell.isEmpty()) return
        if (socket.state.value !is SocketState.Live) {
            // In the background with the connection closed: it opens for a plug or unplug (rare), as a push would
            // open it, and closes again. Not for the one-off "stopped sharing".
            if (!foreground && tell.any { it.second.percent >= 0 } && !batteryWaking && device() != null) {
                batteryWaking = true
                scope.launch {
                    try {
                        kotlinx.coroutines.coroutineScope {
                            launch { wake(15_000) }
                            if (kotlinx.coroutines.withTimeoutOrNull(15_000) { socket.state.first { it is SocketState.Live } } != null) shareBattery()
                        }
                    } finally {
                        batteryWaking = false
                    }
                }
            }
            return
        }
        scope.launch {
            for ((chat, content) in tell) {
                val contact = store.contact(chat)?.takeIf { it.paired && !it.blocked }
                try {
                    if (contact != null) sender.send(contact.user, Content(battery = content), pushKind = PushKind.NONE)
                    val said = if (content.percent < 0) OFF else BatteryRules.step(content.percent, content.charging)
                    settings.batteryTold = settings.batteryTold + (chat to said)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }

    /** The Wi-Fi this phone is on (its name; null: none), and whether Android hides its name; as the platform last said. */
    private var wifiNow: String? = null
    private var wifiHidden = false
    private var wifiSaid = false

    /** Home and Driving since (ms; 0: not), kept across a restart; the platform's first word sets them again. */
    private var homeSince = runCatching { settings.ownStatus.getOrNull(0) }.getOrNull() ?: 0L
    private var drivingSince = runCatching { settings.ownStatus.getOrNull(1) }.getOrNull() ?: 0L
    private var autoConnected = drivingSince > 0
    private var statusWaking = false

    /**
     * The Wi-Fi this phone is on now (2026-12-05, hen: Home while on the home Wi-Fi): [ssid] as Android gives it, null
     * when not on Wi-Fi. A name Android hides ([StatusRules.HIDDEN_SSID]: no location permission) keeps Home as it was:
     * it can't be told either way. Only compared here, never sent.
     */
    fun setWifi(ssid: String?) {
        scope.launch {
            val hidden = ssid != null && StatusRules.clean(ssid) == null
            val name = ssid?.let { StatusRules.clean(it) }
            if (wifiSaid && name == wifiNow && hidden == wifiHidden) return@launch
            // On or off Wi-Fi now (not only another one): originals waiting for Wi-Fi go up, or pause.
            val joined = (name != null || hidden) != (wifiNow != null || wifiHidden)
            wifiSaid = true
            wifiNow = name
            wifiHidden = hidden
            placeChanged()
            checkTogether()
            if (joined) runCatching { media.conditionsChanged() }
        }
    }

    /** Android Auto connected or disconnected (2026-12-05, hen: "only when android auto is connected or disconnected"). */
    fun setDriving(connected: Boolean) {
        scope.launch {
            if (connected == autoConnected) return@launch
            autoConnected = connected
            placeChanged()
        }
    }

    /** Home and Driving worked out again from the Wi-Fi and Android Auto, kept, and told where they changed. */
    private fun placeChanged() {
        val homeWifi = talkSettings().homeWifi
        val home = when {
            wifiHidden -> homeSince > 0 && homeWifi.isNotEmpty()
            else -> StatusRules.isHome(wifiNow, homeWifi)
        }
        if (home && homeSince == 0L) homeSince = now() else if (!home) homeSince = 0L
        if (autoConnected && drivingSince == 0L) drivingSince = now() else if (!autoConnected) drivingSince = 0L
        settings.ownStatus = listOf(homeSince, drivingSince)
        val own = OwnStatus(wifiNow, wifiHidden, homeSince, drivingSince)
        if (_state.value.ownStatus != own) _state.update { it.copy(ownStatus = own) }
        shareStatus()
    }

    /**
     * Tells each contact this phone shares a status with what it is now, where that changed since it was last told, and
     * those it was turned off for that there is nothing to show. A message (queued, never a wake-up push), so the
     * latest reaches a phone that was away; in the background with the connection closed it opens for it, as for a plug.
     */
    internal fun shareStatus() {
        val talk = talkSettings()
        val told = settings.statusTold
        val chats = (talk.homeShare + talk.drivingShare + told.keys).filter { Group.idOf(it) == null }.toSet()
        val tell = chats.mapNotNull { chat ->
            val content = StatusRules.toldTo(chat, talk.homeShare, talk.drivingShare, homeSince, drivingSince)
            val mark = StatusRules.mark(content)
            // Never told and nothing to say: nothing to clear either.
            if (told[chat] == mark || (told[chat] == null && content.kind == 0)) null else chat to content
        }
        if (tell.isEmpty()) return
        if (socket.state.value !is SocketState.Live) {
            if (!foreground && !statusWaking && device() != null) {
                statusWaking = true
                scope.launch {
                    try {
                        kotlinx.coroutines.coroutineScope {
                            launch { wake(15_000) }
                            if (kotlinx.coroutines.withTimeoutOrNull(15_000) { socket.state.first { it is SocketState.Live } } != null) shareStatus()
                        }
                    } finally {
                        statusWaking = false
                    }
                }
            }
            return
        }
        scope.launch {
            for ((chat, content) in tell) {
                val contact = store.contact(chat)?.takeIf { it.paired && !it.blocked }
                try {
                    if (contact != null) sender.send(contact.user, Content(status = content), pushKind = PushKind.NONE)
                    settings.statusTold = settings.statusTold + (chat to StatusRules.mark(content))
                    println("TalkStatus: told $chat ${StatusKind.of(content.kind)}")
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }

    // Together (talk/Together.kt; 2026-12-10, hen: "suggest smart way to prevent my voice on her phone in a group when
    // we near each other", then chose "Echo catch + quick picker"). Kept here, by user; Talk asks [isTogether] for each
    // push, LiveTalk keeps their voice silent in every group's room (never in our one-to-one chat, 2026-12-12). Told end
    // to end, never a push.

    /** Whether this phone is next to [user] now (their pushes aren't played here). */
    fun isTogether(user: String): Boolean =
        _state.value.together[user]?.let { com.chencohen.ptt.talk.TogetherRules.holds(it, now(), wifiNow, wifiHidden) } == true

    private var togetherTimer: Job? = null

    private fun putTogether(all: Map<String, com.chencohen.ptt.talk.Together>) {
        settings.together = all
        _state.update { it.copy(together = all) }
        live.holdUsers(all.keys)
        // The next one whose time is up ends by itself then.
        togetherTimer?.cancel()
        val next = all.values.map { it.until }.filter { it > 0 }.minOrNull() ?: return
        togetherTimer = scope.launch {
            kotlinx.coroutines.delay((next - now()).coerceAtLeast(0) + 1)
            checkTogether()
        }
    }

    private fun noteTogether(user: String, on: Boolean, echo: Boolean, mine: Boolean) {
        val note = com.chencohen.ptt.talk.TogetherNote(user, on, echo, mine, now())
        _state.update { it.copy(togetherNote = note) }
        scope.launch {
            kotlinx.coroutines.delay(com.chencohen.ptt.talk.TogetherRules.NOTE_MS)
            _state.update { if (it.togetherNote == note) it.copy(togetherNote = null) else it }
        }
    }

    /** The note is closed by hand. */
    fun dismissTogetherNote() {
        _state.update { it.copy(togetherNote = null) }
    }

    /**
     * Who's with me? (the sheet's Done): this phone is together with [users] from now, for [end]; anyone left out is
     * no longer. Each one told, theirs set the same.
     */
    fun setTogether(users: Set<String>, end: com.chencohen.ptt.talk.TogetherEnd) {
        scope.launch {
            val me = device()?.user
            val picked = users.filter { it != me }.toSet()
            val before = _state.value.together
            val at = now()
            val wifi = wifiNow.takeIf { !wifiHidden }
            val next = picked.associateWith { com.chencohen.ptt.talk.TogetherRules.begin(it, end, at, wifi) }
            putTogether(next)
            println("TalkTogether: with ${picked.sorted()} (${end.name}), ended ${(before.keys - picked).sorted()}")
            for ((user, t) in next) tellTogether(user, com.chencohen.ptt.talk.TogetherRules.told(t, at))
            for (user in before.keys - picked) tellTogether(user, com.chencohen.ptt.talk.TogetherContent(on = false))
        }
    }

    /** No longer next to [user] (Undo, Play here, the sheet): their voice plays here again, and theirs is told. */
    fun endTogether(user: String) {
        scope.launch {
            val all = _state.value.together
            if (user !in all) return@launch
            putTogether(all - user)
            println("TalkTogether: ended with $user by hand")
            tellTogether(user, com.chencohen.ptt.talk.TogetherContent(on = false))
        }
    }

    /**
     * My push's echo came back from a phone nearby (Talk's EchoCatch): [users] are the listeners who could have played
     * it. One: together with them now (until we leave this Wi-Fi), with a note and Undo. More than one can't be told
     * apart: the note asks who's with me instead.
     */
    private fun echoCaught(chat: String, users: List<String>) {
        scope.launch {
            val fresh = users.filter { !isTogether(it) }
            println("TalkTogether: echo in $chat, could be ${users.sorted()}")
            if (fresh.size != 1) {
                if (fresh.size > 1) {
                    val note = com.chencohen.ptt.talk.TogetherNote("", on = true, echo = true, mine = true, at = now(), chat = chat)
                    _state.update { it.copy(togetherNote = note) }
                    kotlinx.coroutines.delay(com.chencohen.ptt.talk.TogetherRules.NOTE_MS * 2)
                    _state.update { if (it.togetherNote == note) it.copy(togetherNote = null) else it }
                }
                return@launch
            }
            val user = fresh.single()
            val at = now()
            val t = com.chencohen.ptt.talk.TogetherRules.begin(user, com.chencohen.ptt.talk.TogetherEnd.WIFI, at, wifiNow.takeIf { !wifiHidden }, echo = true)
            putTogether(_state.value.together + (user to t))
            noteTogether(user, on = true, echo = true, mine = true)
            tellTogether(user, com.chencohen.ptt.talk.TogetherRules.told(t, at))
        }
    }

    /** Tells [user] ([content]): in our one-to-one chat, else through each group we share (no chat between us). */
    private suspend fun tellTogether(user: String, content: com.chencohen.ptt.talk.TogetherContent) {
        try {
            val contact = store.contact(user)?.takeIf { it.paired && !it.blocked }
            if (contact != null) {
                sender.send(contact.user, Content(together = content), pushKind = PushKind.NONE)
                return
            }
            val shared = store.groups().filter { g -> !g.gone && g.members.any { it.user == user } }
            for (g in shared) {
                runCatching { groups.send(g.id, Content(together = content.copy(users = listOf(user))), PushKind.NONE) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("TalkTogether: $user not told: $e")
        }
    }

    /** [from] says we're together now, or not any more ([viaGroup]: through a group, for its [TogetherContent.users]). */
    internal fun takeTogether(from: String, content: com.chencohen.ptt.talk.TogetherContent, viaGroup: Boolean) {
        val me = device()?.user ?: return
        if (viaGroup && me !in content.users) return
        if (from == me) return
        val all = _state.value.together
        if (content.on) {
            val had = from in all
            putTogether(all + (from to com.chencohen.ptt.talk.TogetherRules.taken(from, content, now(), wifiNow.takeIf { !wifiHidden })))
            if (!had) noteTogether(from, on = true, echo = content.echo, mine = false)
            println("TalkTogether: $from says together${if (content.echo) " (echo)" else ""}")
        } else if (from in all) {
            putTogether(all - from)
            noteTogether(from, on = false, echo = false, mine = false)
            println("TalkTogether: $from says no longer together")
        }
    }

    /** Ends each "together" that no longer holds (a Wi-Fi left, its time up), and tells them. */
    private fun checkTogether() {
        val all = _state.value.together
        if (all.isEmpty()) return
        val at = now()
        val ended = all.filterValues { !com.chencohen.ptt.talk.TogetherRules.holds(it, at, wifiNow, wifiHidden) }.keys
        if (ended.isEmpty()) return
        putTogether(all - ended)
        println("TalkTogether: ended with ${ended.sorted()} (Wi-Fi left, or time up)")
        for (user in ended) {
            noteTogether(user, on = false, echo = false, mine = true)
            scope.launch { tellTogether(user, com.chencohen.ptt.talk.TogetherContent(on = false)) }
        }
    }

    /** [user] is home, driving or neither now ([StatusContent]), or stopped sharing it. */
    internal fun takeStatus(user: String, status: StatusContent) {
        val all = settings.peerStatuses
        settings.peerStatuses = if (status.kind == 0) all - user
        else all + (user to listOf(status.kind.toLong(), status.since, now()))
        _state.update { it.copy(status = statusesOf(settings.peerStatuses)) }
    }

    private fun statusesOf(all: Map<String, List<Long>>): Map<String, PeerStatus> =
        all.filterValues { it.size >= 3 }.mapValues { (_, v) -> PeerStatus(StatusKind.of(v[0].toInt()), v[1], v[2]) }
            .filterValues { it.kind != StatusKind.NONE }

    /** [user] shared their battery ([BatteryContent]), or stopped sharing it. */
    internal fun takeBattery(user: String, battery: BatteryContent, byRoom: Boolean = false) {
        // Their phone shares: it learns (again) that its battery is in this phone's header, at most hourly (a reinstall
        // there forgets it).
        if (!byRoom && battery.percent >= 0 && user in settings.batteryHeaderChats &&
            wantTold[user]?.let { now() - it < BatteryRules.WANT_AGAIN_MS } != true
        ) tellBatteryWant(user, true)
        val all = settings.peerBatteries
        settings.peerBatteries = if (battery.percent < 0) all - user
        else all + (user to listOf(battery.percent.coerceIn(0, 100).toLong(), if (battery.charging) 1L else 0L, now()))
        _state.update { it.copy(battery = batteriesOf(settings.peerBatteries)) }
        // They started sharing while their chat is open: asked from now on (or no more, when they stopped).
    }

    private fun batteriesOf(all: Map<String, List<Long>>): Map<String, PeerBattery> =
        all.filterValues { it.size >= 3 }.mapValues { (_, v) -> PeerBattery(v[0].toInt(), v[1] == 1L, v[2]) }

    /** [user]'s phone [device] runs [version] (it said so now). */
    internal fun takeAbout(user: String, device: Int, version: String, screenWidth: Int = 0, urgentOk: Int = AboutContent.URGENT_UNKNOWN) {
        if (screenWidth in 240..8192 && settings.contactScreens[user] != screenWidth) settings.contactScreens = settings.contactScreens + (user to screenWidth)
        // Whether my urgent pushes come through their Do Not Disturb (the options card greys Urgent when not); an older
        // app says nothing, and what was said stays.
        if (urgentOk == AboutContent.URGENT_OK || urgentOk == AboutContent.URGENT_NOT_OK) {
            val ok = urgentOk == AboutContent.URGENT_OK
            if (settings.urgentFrom[user] != ok) {
                settings.urgentFrom = settings.urgentFrom + (user to ok)
                _state.update { it.copy(talkSettings = it.talkSettings.copy(urgentFrom = settings.urgentFrom)) }
            }
        }
        val v = version.trim().take(32).ifEmpty { return }
        val all = settings.contactVersions
        val mine = all[user].orEmpty() + (device.toString() to listOf(v, now().toString()))
        settings.contactVersions = all + (user to mine)
        _state.update { it.copy(versions = versionsOf(settings.contactVersions)) }
    }

    /**
     * Forgets the app versions of phones the server no longer lists for a contact ([listed]: each listed contact's
     * device numbers). A reinstalled phone enrolls as a new device and the old one is revoked (Start over), but the
     * version the old one told stayed under its number, so the contact's page showed two phones for one (2026-12-05,
     * hen: Sharon's 1.4.54 on "Phone 3" beside her 1.4.57 on "Phone 4"). A contact listed with no device at all keeps
     * what was told (that is a gap, not a phone gone), and one not listed is left alone.
     */
    private fun dropGoneVersions(listed: Map<String, Set<Int>>) {
        val all = settings.contactVersions
        val kept = all.mapValues { (user, devices) ->
            val now = listed[user]?.takeIf { it.isNotEmpty() } ?: return@mapValues devices
            devices.filterKeys { it.toIntOrNull() in now }
        }
        if (kept == all) return
        settings.contactVersions = kept
        _state.update { it.copy(versions = versionsOf(kept)) }
    }

    /** The app went to the back. */
    fun stop() {
        foreground = false
        location.frontChanged()
        coverPrivate(null)
        updateViewing()
        // The app went to the back with a chat open (2026-11-25, hen: "when going to background, leave the room"): as
        // leaving the chat; a room this phone is warm in for someone else's open chat stays.
        live.background()
        // A caption box left empty (2026-11-30, hen's S25): the pictures go alone now, so nobody sees it open for
        // hours; one with words in it waits for its writer to come back.
        val empty = captionsOpen.filter { captionWords[it].isNullOrBlank() }
        // The app left: the warmed phones are told (then the connection closes, unless something keeps it).
        val warm = warmSent
        val writers = leaveWriting()
        if (warm != null || empty.isNotEmpty() || writers.isNotEmpty()) {
            if (warm != null) sendWarm(warm, false)
            scope.launch {
                for (chat in writers) tellTyping(chat, false)
                for (id in empty) commitCaption(id, "")
                if (warm != null) delay(1_500)
                if (idleInBack()) socket.stop()
            }
            return
        }
        if (idleInBack()) socket.stop()
    }

    /**
     * In the back with nothing that needs /ws: no Stay connected, no burst going on, no warm room, no floating
     * bar whose Push shows ([pushShowing]), and no original on its way, nor a live location of mine. Only then is the connection closed.
     */
    private fun idleInBack() = !foreground && !filmOpen && !stayConnected && !talk.busy && live.warmFor() <= now() && live.pushShown == null && !media.gettingOriginals &&
        !placesGoOut && _mediaSends.value.isEmpty()

    /** A live location of mine goes out ([location]): /ws stays open in the back for it. */
    private var placesGoOut = false

    private var filmOpen = false

    /** Film live's camera is open ([on]), a screen of its own over the app's: /ws stays open for its messages. */
    suspend fun filmCamera(on: Boolean) {
        filmOpen = on
        if (on) open() else if (idleInBack() && waking == 0) socket.stop()
    }

    /**
     * The floating bar's Push shows for [chat] (null: the bar went, or the screen turned off or locked under it). While
     * it shows, its chat's room is held with the microphone ready (LiveTalk.pushShowing, RoomPlan) and /ws stays open
     * in the back, so a press on the bar goes out at once, as in the chat, and Push's ring says so (2026-11-30, hen's
     * S25: seconds after his hands-free on the bar its ring was grey, "why the grey circle, im in the room": the room
     * had been left, then a wake-up closed /ws, and his next press was refused as offline).
     */
    suspend fun pushShowing(chat: String?) {
        live.pushShowing(chat)
        // The background microphone stays for it too, with no run going (Settings › Talk › Keep the microphone ready).
        talk.runs.holdMic(chat != null && settings.keepMicReady)
        if (chat != null) {
            if (!foreground) open()
        } else if (idleInBack() && waking == 0) {
            socket.stop()
        }
    }

    /**
     * A push woke the phone (FCM's onMessageReceived): opens /ws if the app isn't on screen, takes the queue (texts,
     * receipts, notifications through [notifier]), sends what the outbox holds, and closes again. Returns once done,
     * or after [limit] milliseconds.
     */
    suspend fun wake(limit: Long = 20_000) {
        if (foreground || device() == null) return
        waking++
        try {
            wakeNow(limit)
        } finally {
            waking--
        }
    }

    /**
     * The wake-ups running now. A second push while one is still held (a burst playing, its reply time, a warm room)
     * runs its own beside it and ends within seconds: it must not close the connection the first still uses
     * (2026-11-27: a push to a connected phone that is slow to say it plays also sends it a talk push, so a run of
     * pushes left a line of wake-ups, and each closed /ws and the next opened it again, 15 times in 25 seconds).
     */
    private var waking = 0

    private suspend fun wakeNow(limit: Long) {
        open()
        kotlinx.coroutines.withTimeoutOrNull(limit) {
            socket.state.first { it is SocketState.Live || it is SocketState.Revoked || it is SocketState.Replaced }
            // The receipts and the outbox go out after the queue: give them a moment.
            kotlinx.coroutines.delay(1_500)
            inviteAnswer?.join()
        }
        // A burst that plays (or is about to), and the reply time after it: the connection stays for them.
        kotlinx.coroutines.withTimeoutOrNull(TALK_WAKE_LIMIT) {
            var heard = false
            var quietSince = now()
            while (true) {
                if (talk.busy) {
                    heard = true
                    quietSince = now()
                } else if (!heard || now() - quietSince >= TALK_REPLY_WAIT) {
                    break
                }
                kotlinx.coroutines.delay(500)
            }
        }
        // Warmed (someone has this chat open): the connection and the room stay, quietly, until they leave it, its
        // refresh stops coming, or nobody talks for 10 minutes.
        while (!foreground && live.warmFor() > now()) kotlinx.coroutines.delay(1_000)
        // Someone asked for an original this phone shared: the connection stays while it uploads.
        kotlinx.coroutines.withTimeoutOrNull(MEDIA_WAKE_LIMIT) { while (!foreground && media.sending) kotlinx.coroutines.delay(1_000) }
        // Another wake-up still holds the connection: it closes it when it is done.
        if (waking > 1) return
        host?.warm(null, false)
        // Not under the floating bar's Push: a press there goes out at once ([pushShowing]).
        if (!foreground && !filmOpen && !stayConnected && live.pushShown == null && !media.gettingOriginals && !placesGoOut && _mediaSends.value.isEmpty()) socket.stop()
    }

    fun talkSettings(): TalkSettings = TalkSettings(
        catchUp = settings.catchUp?.let { name -> CatchUpMode.entries.firstOrNull { it.name == name } } ?: CatchUpMode.SHORTEN_PAUSES,
        stayConnected = settings.stayConnected,
        defaultChat = settings.defaultTalkChat,
        hardwareButtons = settings.hardwareButtons,
        notifyOnly = settings.notifyOnlyChats,
        videosLater = settings.videosLaterChats,
        urgentThroughDnd = settings.urgentThroughDndChats,
        urgentLoud = settings.urgentLoudChats,
        urgentLoudLevel = settings.urgentLoudLevel,
        downloadedCalls = settings.downloadedCalls,
        saveCalls = settings.saveCalls?.let { name -> com.chencohen.ptt.calls.SaveCalls.entries.firstOrNull { it.name == name } } ?: com.chencohen.ptt.calls.SaveCalls.OFF,
        autoDownloadCalls = settings.autoDownloadCalls,
        autoDownloadWifiOnly = settings.autoDownloadWifiOnly,
        autoDownloadChargingOnly = settings.autoDownloadChargingOnly,
        quickTalkPage = settings.quickTalkPage,
        archived = settings.archivedChats,
        openOnTalk = settings.openOnTalk,
        replyBubble = settings.replyBubble,
        callVideo = com.chencohen.ptt.calls.CallVideo.entries.firstOrNull { it.name == settings.callVideo } ?: com.chencohen.ptt.calls.CallVideo.H265,
        pushVideo = settings.pushVideo,
        bubbleVideo = settings.bubbleVideo,
        unmuteForTalk = settings.unmuteForTalk,
        lowerOthersForTalk = settings.lowerOthersForTalk,
        writeOutPushes = settings.writeOutPushes,
        pushWords = settings.pushWords,
        enterSends = settings.enterSends,
        squares = settings.squares,
        pushWordsFor = settings.pushWordsFor,
        speechLanguage = settings.speechLanguage,
        speechLanguageFor = settings.speechLanguageFor,
        talkVolume = settings.talkVolume,
        urgentFullVolume = settings.urgentFullVolume,
        urgentVolume = settings.urgentVolume,
        shareTalkVolume = settings.shareTalkVolume,
        shareTalkOutput = settings.shareTalkOutput,
        boostVoice = settings.boostVoice,
        talkOutput = com.chencohen.ptt.talk.TalkOutput.entries.firstOrNull { it.name == settings.talkOutput } ?: com.chencohen.ptt.talk.TalkOutput.CALL,
        keepMicReady = settings.keepMicReady,
        softRing = settings.softRing,
        softMessage = settings.softMessage,
        videoStats = settings.videoStats,
        quickReply = settings.quickReply,
        quickReplyFor = settings.quickReplyFor,
        lowBatteryNoWake = settings.lowBatteryNoWake,
        videoFor = settings.videoFor,
        directionFor = settings.directionFor,
        colorsFor = settings.colorsFor,
        colorsAt = settings.colorsAt,
        colorsSynced = settings.colorsSynced,
        ignoreSyncedFrom = settings.ignoreSyncedFrom,
        keepVoice = settings.keepVoiceChats,
        keepVideo = settings.keepVideoChats,
        bothLiveCall = settings.bothLiveCallChats,
        batteryShare = settings.batteryShareChats,
        saveOwnBattery = settings.saveOwnBattery,
        connectAnyway = settings.connectAnyway,
        batteryHeader = settings.batteryHeaderChats,
        groupFacesOff = settings.groupFacesOffChats,
        groupFacesLow = settings.groupFacesLowChats,
        homeShare = settings.homeShareChats,
        drivingShare = settings.drivingShareChats,
        homeWifi = settings.homeWifi,
        locationStopsMet = settings.locationStopsMet,
        locationStopsHome = settings.locationStopsHome,
        locationPaths = settings.locationPaths,
        locationTurns = settings.locationTurns,
        streetMaps = settings.streetMaps,
        liveTyping = settings.liveTyping,
        liveTypingFor = settings.liveTypingFor,
        tones = settings.chatTones,
        privates = settings.chatPrivates,
        whisperLevels = settings.whisperLevels,
        tellArrives = settings.tellArrives,
        tellReads = settings.tellReads,
        hideRead = settings.hideReadChats,
        showReadNew = settings.showReadNew,
        readKnown = settings.readKnown,
        hidePush = settings.hidePushChats,
        silencedMessages = settings.silencedMessages,
        silenceLengths = settings.silenceLengths,
        urgentFrom = settings.urgentFrom,
        liveTypingKnown = settings.liveTypingKnown,
        mediaCacheGb = settings.mediaCacheGb,
        clearCacheWhenLow = settings.clearCacheWhenLow,
        streamVideos = settings.streamVideos,
        uploadOriginals = settings.uploadOriginals,
        uploadPictures = settings.uploadPictures,
        sendPlaces = settings.sendPlaces,
        uploadWifiCharging = settings.uploadWifiCharging,
        requestedOriginals = settings.requestedOriginals,
        originalVideosAtOnce = settings.originalVideosAtOnce,
        originalVideosFor = settings.originalVideosFor,
        tellMuted = settings.tellMuted,
        tellMutedFor = settings.tellMutedFor,
    )

    /**
     * Settings › Advanced › Use recommended settings ([RecommendedSettings]): today's defaults, and the settings kept
     * only once chosen forgotten again, so a default changed later reaches this phone too.
     */
    fun useRecommendedSettings() {
        setTalkSettings(RecommendedSettings.of(_state.value.talkSettings))
        settings.followDefaults()
    }

    fun setTalkSettings(talk: TalkSettings) {
        // Written only when changed, so a phone that never chose follows the default (Shorten pauses only).
        if (talk.catchUp != _state.value.talkSettings.catchUp) settings.catchUp = talk.catchUp.name
        settings.stayConnected = talk.stayConnected
        settings.defaultTalkChat = talk.defaultChat
        settings.hardwareButtons = talk.hardwareButtons
        settings.notifyOnlyChats = talk.notifyOnly
        settings.videosLaterChats = talk.videosLater
        settings.urgentThroughDndChats = talk.urgentThroughDnd
        settings.urgentLoudChats = talk.urgentLoud
        settings.urgentLoudLevel = talk.urgentLoudLevel
        settings.downloadedCalls = talk.downloadedCalls
        settings.saveCalls = talk.saveCalls.name
        settings.autoDownloadCalls = talk.autoDownloadCalls
        settings.autoDownloadWifiOnly = talk.autoDownloadWifiOnly
        settings.autoDownloadChargingOnly = talk.autoDownloadChargingOnly
        settings.quickTalkPage = talk.quickTalkPage
        if (talk.archived != _state.value.talkSettings.archived) settings.archivedChats = talk.archived
        settings.openOnTalk = talk.openOnTalk
        // Written only when changed, so one never chosen keeps following the default.
        val before = _state.value.talkSettings
        if (talk.replyBubble != before.replyBubble) settings.replyBubble = talk.replyBubble
        if (talk.callVideo != before.callVideo) settings.callVideo = talk.callVideo.name
        settings.pushVideo = talk.pushVideo
        settings.bubbleVideo = talk.bubbleVideo
        settings.unmuteForTalk = talk.unmuteForTalk
        settings.lowerOthersForTalk = talk.lowerOthersForTalk
        settings.writeOutPushes = talk.writeOutPushes
        settings.pushWords = talk.pushWords
        if (talk.pushWordsFor != before.pushWordsFor) settings.pushWordsFor = talk.pushWordsFor
        settings.speechLanguage = talk.speechLanguage
        if (talk.speechLanguageFor != before.speechLanguageFor) settings.speechLanguageFor = talk.speechLanguageFor
        settings.talkVolume = talk.talkVolume
        if (talk.urgentFullVolume != before.urgentFullVolume) settings.urgentFullVolume = talk.urgentFullVolume
        if (talk.urgentVolume != before.urgentVolume) settings.urgentVolume = talk.urgentVolume
        if (talk.shareTalkVolume != before.shareTalkVolume) settings.shareTalkVolume = talk.shareTalkVolume
        if (talk.shareTalkOutput != before.shareTalkOutput) {
            settings.shareTalkOutput = talk.shareTalkOutput
            phoneChanged()
        }
        // Play voice on or the Talk volume changed: a contact in our chat now hears the new level.
        if (talk.talkOutput != before.talkOutput || talk.talkVolume != before.talkVolume || talk.unmuteForTalk != before.unmuteForTalk) volumeChanged()
        settings.boostVoice = talk.boostVoice
        if (talk.talkOutput != before.talkOutput) settings.talkOutput = talk.talkOutput.name
        if (talk.keepMicReady != before.keepMicReady) settings.keepMicReady = talk.keepMicReady
        settings.softRing = talk.softRing
        settings.softMessage = talk.softMessage
        settings.videoStats = talk.videoStats
        settings.quickReply = talk.quickReply
        settings.lowBatteryNoWake = talk.lowBatteryNoWake
        if (talk.videoFor != before.videoFor) settings.videoFor = talk.videoFor
        if (talk.directionFor != before.directionFor) settings.directionFor = talk.directionFor
        if (talk.colorsFor != before.colorsFor) settings.colorsFor = talk.colorsFor
        if (talk.colorsSynced != before.colorsSynced) settings.colorsSynced = talk.colorsSynced
        if (talk.ignoreSyncedFrom != before.ignoreSyncedFrom) settings.ignoreSyncedFrom = talk.ignoreSyncedFrom
        // A chat's look chosen here goes to whoever is in it (2026-11-27, hen: "sync it with other person phone"), stamped now.
        val stamped = stampColors(before, talk)
        if (stamped != before.colorsAt) settings.colorsAt = stamped
        settings.keepVoiceChats = talk.keepVoice
        settings.keepVideoChats = talk.keepVideo
        settings.bothLiveCallChats = talk.bothLiveCall
        if (talk.saveOwnBattery != before.saveOwnBattery) settings.saveOwnBattery = talk.saveOwnBattery
        if (talk.connectAnyway != before.connectAnyway) settings.connectAnyway = talk.connectAnyway
        if (talk.groupFacesOff != before.groupFacesOff) settings.groupFacesOffChats = talk.groupFacesOff
        if (talk.groupFacesLow != before.groupFacesLow) settings.groupFacesLowChats = talk.groupFacesLow
        if (talk.batteryHeader != before.batteryHeader) {
            settings.batteryHeaderChats = talk.batteryHeader
            // Their phone learns it, so it sends its battery through the room while we're both in it (RoomBattery).
            (talk.batteryHeader - before.batteryHeader).forEach { tellBatteryWant(it, true) }
            (before.batteryHeader - talk.batteryHeader).forEach { tellBatteryWant(it, false) }
        }
        if (talk.batteryShare != before.batteryShare) {
            settings.batteryShareChats = talk.batteryShare
            // Turned on: told now; turned off: told it stopped (shareBattery reads the new set).
            _state.update { it.copy(talkSettings = it.talkSettings.copy(batteryShare = talk.batteryShare)) }
            shareBattery()
            (talk.batteryShare - before.batteryShare).forEach { if (live.inRoomWith(it, it)) roomBatteryFor(it, it) }
        }
        if (talk.homeShare != before.homeShare || talk.drivingShare != before.drivingShare || talk.homeWifi != before.homeWifi) {
            settings.homeShareChats = talk.homeShare
            settings.drivingShareChats = talk.drivingShare
            settings.homeWifi = talk.homeWifi
            // Turned on: told now; turned off: told to clear it (shareStatus reads the new sets). A new home Wi-Fi: home
            // again as the Wi-Fi now says.
            _state.update { it.copy(talkSettings = it.talkSettings.copy(homeShare = talk.homeShare, drivingShare = talk.drivingShare, homeWifi = talk.homeWifi)) }
            if (talk.homeWifi != before.homeWifi) placeChanged() else shareStatus()
        }
        settings.liveTyping = talk.liveTyping
        if (talk.liveTypingFor != before.liveTypingFor) settings.liveTypingFor = talk.liveTypingFor
        if (talk.tones != before.tones) settings.chatTones = talk.tones
        if (talk.privates != before.privates) settings.chatPrivates = talk.privates
        if (talk.whisperLevels != before.whisperLevels) settings.whisperLevels = talk.whisperLevels
        if (talk.tellArrives != before.tellArrives) settings.tellArrives = talk.tellArrives
        if (talk.tellReads != before.tellReads) settings.tellReads = talk.tellReads
        if (talk.hideRead != before.hideRead) settings.hideReadChats = talk.hideRead
        if (talk.enterSends != before.enterSends) settings.enterSends = talk.enterSends
        if (talk.squares != before.squares) settings.squares = talk.squares
        if (talk.showReadNew != before.showReadNew) settings.showReadNew = talk.showReadNew
        // Show I've read's default turned off: the chats there are now keep showing, only new ones follow it.
        val readKnown = if (!talk.showReadNew && before.showReadNew) talk.readKnown + knownChats() else talk.readKnown
        if (readKnown != before.readKnown) settings.readKnown = readKnown
        if (talk.hidePush != before.hidePush) settings.hidePushChats = talk.hidePush
        if (talk.quickReplyFor != before.quickReplyFor) settings.quickReplyFor = talk.quickReplyFor
        if (talk.silencedMessages != before.silencedMessages) settings.silencedMessages = talk.silencedMessages
        if (talk.silenceLengths != before.silenceLengths) settings.silenceLengths = talk.silenceLengths
        // The default turned on: the chats there are now keep theirs (off unless set), only new ones follow it.
        val known = if (talk.liveTyping && !before.liveTyping) knownChats() else talk.liveTypingKnown
        if (known != before.liveTypingKnown) settings.liveTypingKnown = known
        settings.mediaCacheGb = talk.mediaCacheGb.coerceAtLeast(1)
        settings.clearCacheWhenLow = talk.clearCacheWhenLow
        settings.streamVideos = talk.streamVideos
        // Written only when changed, so a later change of the default reaches phones that never chose.
        if (talk.uploadOriginals != before.uploadOriginals) settings.uploadOriginals = talk.uploadOriginals
        if (talk.uploadPictures != before.uploadPictures) settings.uploadPictures = talk.uploadPictures
        if (talk.sendPlaces != before.sendPlaces) settings.sendPlaces = talk.sendPlaces
        if (talk.uploadWifiCharging != before.uploadWifiCharging) settings.uploadWifiCharging = talk.uploadWifiCharging
        if (talk.requestedOriginals != before.requestedOriginals) settings.requestedOriginals = talk.requestedOriginals
        settings.originalVideosAtOnce = talk.originalVideosAtOnce
        settings.originalVideosFor = talk.originalVideosFor
        settings.tellMuted = talk.tellMuted
        // Written only when changed, so one never chosen keeps following the default.
        if (talk.locationStopsMet != before.locationStopsMet) settings.locationStopsMet = talk.locationStopsMet
        if (talk.locationStopsHome != before.locationStopsHome) settings.locationStopsHome = talk.locationStopsHome
        if (talk.locationPaths != before.locationPaths) settings.locationPaths = talk.locationPaths
        if (talk.locationTurns != before.locationTurns) settings.locationTurns = talk.locationTurns
        if (talk.streetMaps != before.streetMaps) settings.streetMaps = talk.streetMaps
        if (talk.tellMutedFor != before.tellMutedFor) settings.tellMutedFor = talk.tellMutedFor
        val talk = talk.copy(liveTypingKnown = known, readKnown = readKnown, colorsAt = stamped, mediaCacheGb = talk.mediaCacheGb.coerceAtLeast(1), urgentFrom = settings.urgentFrom)
        _state.update { it.copy(talkSettings = talk) }
        if (stamped != before.colorsAt) shareColors()
        if (talk.saveOwnBattery != before.saveOwnBattery) checkSaving()
        else if (talk.connectAnyway != before.connectAnyway && _state.value.saver.own) tellSaving()
        // The rules for my originals changed: what waits may go now, or stop until its conditions come.
        if (talk.uploadOriginals != before.uploadOriginals || talk.uploadPictures != before.uploadPictures || talk.uploadWifiCharging != before.uploadWifiCharging || talk.requestedOriginals != before.requestedOriginals) {
            scope.launch { runCatching { media.conditionsChanged() } }
        }
        // Whom I let through Do Not Disturb changed: the contacts are told (AboutContent.urgentOk), so their card knows.
        if (talk.urgentThroughDnd != before.urgentThroughDnd) shareAbout()
        if (talk.mediaCacheGb < before.mediaCacheGb || (talk.clearCacheWhenLow && !before.clearCacheWhenLow)) scope.launch { runCatching { media.trimCache() } }
    }

    /** The times of [after]'s colours and brightnesses, the ones chosen since [before] stamped now. */
    private fun stampColors(before: TalkSettings, after: TalkSettings): Map<String, Long> {
        val chosen = after.colorsChosenSince(before)
        if (chosen.isEmpty()) return after.colorsAt
        val at = now()
        return after.colorsAt + chosen.associateWith { at }
    }

    private val colorsLock = kotlinx.coroutines.sync.Mutex()

    /**
     * Tells each contact and each group how our chat looks as this phone chose it ([ColorsContent]: its colours and
     * brightness, and Settings' for every chat), where that isn't what they were last told, so it looks the same on every
     * phone (2026-12-22, hen). Again when a group's members or a contact's key changed: a phone that came later, or
     * started over, wasn't told.
     */
    internal fun shareColors() {
        scope.launch {
            colorsLock.withLock {
                val self = device()?.user ?: return@withLock
                val talk = _state.value.talkSettings
                val contacts = store.contacts().filter { it.paired && !it.blocked }
                val inGroups = store.groups().filter { !it.gone && it.isReader(self) }
                for ((chat, who) in contacts.map { it.user to it.identityKey } + inGroups.map { g -> g.chat to g.readers.map { it.user }.sorted().joinToString() }) {
                    val said = talk.colorsSaid(chat) ?: continue
                    val now = okio.ByteString.of(*"$said|$who".encodeToByteArray()).sha256().hex()
                    if (settings.colorsToldTo[chat] == now) continue
                    try {
                        val content = Content(colors = said)
                        Group.idOf(chat)?.let { groups.send(it, content, PushKind.NONE) } ?: sender.send(chat, content, pushKind = PushKind.NONE)
                        settings.colorsToldTo = settings.colorsToldTo + (chat to now)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    /** [member] chose how group [chat] looks ([colors], in their words). */
    internal fun takeGroupColors(chat: String, member: String, colors: ColorsContent) = keepSynced { it.withGroupSynced(chat, member, colors) }

    /** [user] chose how our chat looks ([colors], in their words). */
    internal fun takeColors(user: String, colors: ColorsContent) = keepSynced { it.withSynced(user, colors) }

    private fun keepSynced(change: (TalkSettings) -> TalkSettings) {
        val talk = _state.value.talkSettings
        val next = change(talk)
        if (next == talk) return
        settings.colorsSynced = next.colorsSynced
        _state.update { it.copy(talkSettings = next) }
    }

    /** Records that a kept call was downloaded from the server, so its Download button is gone (idempotent). */
    fun markCallDownloaded(id: String) {
        val talk = _state.value.talkSettings
        if (id in talk.downloadedCalls) return
        setTalkSettings(talk.copy(downloadedCalls = talk.downloadedCalls + id))
    }

    /** Stay connected's service started ([on]) or stopped: /ws stays open in the background while it runs. */
    suspend fun keepConnected(on: Boolean) {
        stayConnected = on
        if (on) open() else if (!foreground && !filmOpen && live.pushShown == null && !media.gettingOriginals && !placesGoOut && _mediaSends.value.isEmpty()) socket.stop()
    }

    /** Uploads the keys if needed and opens /ws. */
    private suspend fun open() {
        val self = device() ?: return
        claim(self)
        takePendingLink(self)
        publish()
        store.linkJoin?.let { join ->
            // Enrolled by a Link a phone code: no keys of its own until that phone sends the identity key.
            if (engine.identityKey() == null) {
                _state.update { it.copy(keys = KeysState.Linking(join.user, join.device)) }
                socket.start()
                return
            }
            store.linkJoin = null
        }
        _state.update { it.copy(keys = if (it.keys is KeysState.Ready) it.keys else KeysState.Uploading) }
        val result = try {
            keys.ensure(deviceKey()!!)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            KeysState.Failed(e.describe())
        }
        // Signed back in by a friend's invite (2026-12-06, hen): the account's key is on the old install, and this
        // phone starts over by itself, which signs that one out; the inviter's OK comes with the invite's pair request.
        if (result is KeysState.OtherIdentity && settings.startOverAfterSignIn) {
            settings.startOverAfterSignIn = false
            println("TalkKeys: signed back in by an invite: starting over")
            try {
                return replaceIdentityKey()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Asked again at the next start; meanwhile home offers Start over by hand.
                settings.startOverAfterSignIn = true
                _state.update { it.copy(keys = KeysState.OtherIdentity) }
                return
            }
        }
        if (result is KeysState.Ready) settings.startOverAfterSignIn = false
        _state.update { it.copy(keys = result) }
        // Without keys nobody can open a session with this phone, but what is queued for it can still be read.
        if (result !is KeysState.OtherIdentity) socket.start()
    }

    /** Stops for good (the app's process ends). */
    fun close() {
        socket.stop()
        scope.cancel()
    }

    /**
     * The store belongs to one user on one server: enrolled as another (Register again), everything of the old one
     * (keys, sessions, contacts, messages) is forgotten.
     */
    private fun claim(self: EnrolledDevice) {
        val owner = "${settings.serverFingerprint.orEmpty()}/${self.user}"
        val meta = store.meta
        if (meta.owner == owner) return
        if (meta.owner != null) {
            engine.wipe()
            store.store.clearAll()
        }
        store.meta = Meta(owner = owner)
    }

    /** Starts over with a new identity key (every other phone of the user revoked), then uploads the keys. */
    suspend fun replaceIdentityKey() {
        val self = device() ?: return
        val identity = engine.createIdentity()
        store.meta = store.meta.copy(uploadedFor = null)
        api.replaceIdentityKey(identity)
        // Every session was opened with the old identity: they start again (the contacts' trusted keys stay). Each
        // contact must accept the new key before either side writes; their answer to the history request says so.
        store.meta = store.meta.let { m ->
            m.copy(keyReplacedAt = now(), historyWanted = m.historyWanted + store.contacts().filter { it.paired && !it.blocked }.map { it.user })
        }
        for (contact in store.contacts()) {
            engine.forget(contact.user)
            engine.trustIdentity(contact.user, Base64.decode(contact.identityKey))
            if (contact.paired) store.putContact(contact.copy(waitingApproval = true))
        }
        publish()
        val result = keys.ensure("${self.user}/${self.deviceNumber}")
        _state.update { it.copy(keys = result) }
        socket.start()
        // Asked before this had keys, the history requests couldn't go: asked now, under the new key.
        if (store.meta.historyWanted.isNotEmpty() || store.meta.groupHistoryWanted.isNotEmpty()) scope.launch {
            socket.state.first { it is SocketState.Live }
            askForHistory()
            groups.askForHistory()
        }
    }

    // --- Push and presence --------------------------------------------------------------------------------------

    /**
     * Tells the server this phone's FCM [token] (null: none), whether it shows notifications and whether the app is a
     * [testBuild] (a debug build: the server pushes it for main's new test build), when that changed since it was last
     * told (registerPush). Network errors are thrown; the app tries again at the next start.
     */
    suspend fun registerPush(token: String?, notificationsEnabled: Boolean, testBuild: Boolean) {
        val key = deviceKey() ?: return
        if (token != null) settings.pushToken = token
        val wanted = "$key|${token ?: settings.pushToken.orEmpty()}|$notificationsEnabled" + if (testBuild) "|test" else ""
        if (settings.pushRegistered == wanted) return
        api.registerPush(token ?: settings.pushToken, notificationsEnabled, testBuild)
        settings.pushRegistered = wanted
    }

    /** Whether this user shows contacts when they're online, as last set here. */
    val presenceVisible: Boolean get() = settings.presenceVisible

    suspend fun setPresenceVisible(visible: Boolean): Boolean {
        val shown = api.setPresenceVisible(visible)
        settings.presenceVisible = shown
        refreshPresence()
        return shown
    }

    /** Asks the server who of the contacts is online (a phone that was offline missed the Presence frames). */
    suspend fun refreshPresence() {
        val users = store.contacts().filter { it.paired }.map { it.user }
        if (users.isEmpty()) return
        val before = presenceLock.locked { presenceFrames.toMap() }
        val answer = try {
            api.presence(users)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        presenceLock.locked {
            // A Presence frame that came while asking is newer than the answer.
            val current = answer.filter { presenceFrames[it.user] == before[it.user] }
            val newer = answer.map { it.user } - current.map { it.user }.toSet()
            _state.update { s -> s.copy(presence = current.associateBy { it.user } + s.presence.filterKeys { it in newer }) }
            // What shows follows the answer too (2026-12-23, hen: "why sharon seems at call and she isn't in call"): the
            // frame that ended her call was missed while this phone was away, and only frames changed what shows.
            current.forEach(::showHear)
            current
        }.filter { !it.online }.forEach { forgetTyping(it.user) }
    }

    private fun updatePresence(p: UserPresence) {
        presenceLock.locked {
            presenceFrames[p.user] = (presenceFrames[p.user] ?: 0) + 1
            // What their phone told as it was woken is over once they come online anew; while online, their presence is newer.
            _state.update {
                val told = it.phones[p.user]
                val phones = when {
                    told == null || !p.online -> it.phones
                    it.presence[p.user]?.online == false -> it.phones - p.user
                    p.hear != com.chencohen.ptt.talk.Hear.UNKNOWN -> it.phones + (p.user to told.copy(hear = p.hear))
                    else -> it.phones
                }
                it.copy(presence = it.presence + (p.user to p), phones = phones)
            }
            showHear(p)
        }
        if (!p.online) forgetTyping(p.user)
    }

    /** What shows of whether [p]'s user can hear, held steady ([SteadyHear]). Holding [presenceLock]. */
    private fun showHear(p: UserPresence) {
        val (shown, waiting) = steadyHear.offer(p.user, com.chencohen.ptt.talk.Hear.of(p.online, p.hear), now())
        if (_state.value.hearShown[p.user] != shown) _state.update { it.copy(hearShown = it.hearShown + (p.user to shown)) }
        if (waiting) scope.launch {
            delay(com.chencohen.ptt.talk.SteadyHear.HOLD_MS)
            presenceLock.locked {
                val settled = steadyHear.settle(p.user, now())
                if (settled != null && _state.value.hearShown[p.user] != settled) _state.update { it.copy(hearShown = it.hearShown + (p.user to settled)) }
            }
        }
    }

    /** Over [steadyHear] and [presenceFrames]: the frames and the server's answers come on different threads. */
    private val presenceLock = SyncLock()
    private val steadyHear = com.chencohen.ptt.talk.SteadyHear()

    /** How many Presence frames came of each user. */
    private val presenceFrames = mutableMapOf<String, Int>()

    // --- Who can hear you (2026-11-25, hen) -------------------------------------------------------------------

    /** Whether this user can hear talk now, as the platform sees it (Android: ringer, Do Not Disturb, a call). */
    @kotlin.concurrent.Volatile
    private var hearNow: com.chencohen.ptt.talk.Hear = com.chencohen.ptt.talk.Hear.OK

    /** What this connection's server was last told; read and written holding [hearLock]. */
    private var hearSent: com.chencohen.ptt.talk.Hear? = null
    private val hearLock = kotlinx.coroutines.sync.Mutex()

    /**
     * The platform's word on whether this user can hear talk now: pushes that come while they can't are saved
     * (Talk), and their contacts are told (HearState), when it changed.
     */
    fun setHear(hear: com.chencohen.ptt.talk.Hear) {
        hearNow = hear
        _state.update { it.copy(hearNow = hear) }
        scope.launch { sendHear() }
    }

    /**
     * Tells the server [hearNow] if it wasn't told. One at a time, looking again after each send: a change while one was
     * going out (a call that ended at once) was taken as already told, and contacts kept seeing the call (2026-12-23).
     * [newConnection]: the server forgot what the last connection told it.
     */
    private suspend fun sendHear(newConnection: Boolean = false) = hearLock.withLock {
        if (newConnection) hearSent = null
        while (socket.state.value is SocketState.Live) {
            val h = hearNow
            if (hearSent == h) break
            if (!socket.sendFrame(com.chencohen.ptt.relay.HearStateFrame(com.chencohen.ptt.relay.HearState(h.proto)))) break
            hearSent = h
        }
    }

    /** Whether this user shows contacts when they can't hear (Settings › Privacy › Show when I can't hear). */
    val hearVisible: Boolean get() = settings.hearVisible

    suspend fun setHearVisible(visible: Boolean): Boolean {
        val shown = api.setHearVisible(visible)
        settings.hearVisible = shown
        return shown
    }

    // --- Push-to-video's camera --------------------------------------------------------------------------------

    /** The chat whose Talk screen wants the camera warm (push-to-video on); null: none. */
    private var warmWanted: String? = null

    /**
     * Keeps push-to-video's camera open for [chat]'s Talk screen (null: lets it go). Never during a call: the call's
     * camera is the same one, and opening it for the Talk screen under the call (it opened again when a rotation laid
     * the screen out anew) took it from the call, whose video stopped until its camera was turned off and on
     * (2026-11-22, hen). It warms again once the call ends, if the screen still wants it.
     */
    fun warmCamera(chat: String?) {
        warmWanted = chat
        applyWarmCamera()
    }

    /** A let-go of the camera that waits a moment ([COOL_AFTER_MS]), cancelled by a new warm. */
    private var cooling: Job? = null

    private fun applyWarmCamera() {
        val camera = talk.videoCapture ?: return
        // The screen asks for it (sliding up toward the video target, live video): no Voice | Video
        // setting to check any more (2026-11-24, hen).
        val chat = warmWanted?.takeIf { _state.value.call == null }
        cooling?.cancel()
        cooling = null
        if (chat != null) {
            if (talk.videoChat != chat) camera.cool()
            talk.videoChat = chat
            camera.warm()
        } else if (_state.value.call == null) {
            // Let go a moment later: the chat going off the screen lets go of it, and the floating window that takes
            // its live video over asks for it again just after; the camera stays open between (2026-11-27, hen: "the
            // video should stay as a floating window, without remounting the camera").
            cooling = scope.launch {
                // Not under my video burst still going (taken over by the floating window or full screen).
                do delay(COOL_AFTER_MS) while (talk.sendingVideo)
                if (warmWanted != null && _state.value.call == null) return@launch
                talk.videoChat = null
                camera.cool()
                live.readyVideo(null)
            }
            return
        } else {
            talk.videoChat = null
            camera.cool()
        }
        // The talk room's camera track reads the camera too while it's warm (muted until a video burst), so the
        // picture goes live there at once.
        live.readyVideo(chat)
    }

    // --- Your devices (docs/screens/devices.md) ----------------------------------------------------------------

    /** This user's phones that aren't revoked, this one first, then by number. */
    suspend fun myDevices(): List<OwnDevice> = api.myDevices().sortedWith(compareBy({ !it.current }, { it.deviceNumber }))

    /** Revokes another phone of this user: true when it is revoked (or was already gone), false for this phone. */
    suspend fun revokeDevice(deviceNumber: Int): Boolean {
        if (device()?.deviceNumber == deviceNumber) return false
        return api.revokeMyDevice(deviceNumber) != "CURRENT_DEVICE"
    }

    // --- Enrollment links from an admin's phone (docs/screens/contacts.md, "Send enrollment link") ---------------

    /** Whether this user is one of the server's admins (me.admin); kept once the server said, false when it can't. */
    suspend fun isAdmin(): Boolean {
        admin?.let { return it }
        return runCatching { api.amIAdmin() }.getOrNull()?.also { admin = it } ?: false
    }

    private var admin: Boolean? = null

    /**
     * An enrollment link for [user], from an admin's phone: a one-time code the server made for them (10 minutes), and
     * where the server is, as a Link a phone code has it. Its web form, which chat apps make tappable.
     */
    suspend fun enrollmentLinkFor(user: String): Pair<String, Long> {
        val discovery = settings.serverDiscovery ?: throw IllegalStateException("The server hasn't said who it is yet")
        val (code, expiresAt) = api.createEnrollmentLink(user)
        val link = com.chencohen.ptt.enrollment.EnrollmentLink(
            code = code,
            server = KeptDiscovery.originOf(settings.serverUrl),
            fingerprint = discovery.fingerprint,
            key = discovery.key,
            addresses = discovery.candidates(),
        )
        return com.chencohen.ptt.AppLinks.web(link.format()) to (parseTime(expiresAt) ?: (now() + 10 * 60_000))
    }

    // --- Linking a phone ------------------------------------------------------------------------------------------

    /**
     * A new Link a phone code (docs/design.md, "Linking a phone"): an enrollment code for this user from the server,
     * where the server is, and a secret and an X25519 key kept to answer the new phone's request once.
     */
    suspend fun newLinkCode(): Pair<LinkCode, Long> {
        val self = device() ?: throw IllegalStateException("This phone isn't registered")
        if (engine.exportIdentity() == null) throw IllegalStateException("No identity key yet")
        val discovery = settings.serverDiscovery ?: throw IllegalStateException("The server hasn't said who it is yet")
        val (code, expiresAt) = api.createLinkCode()
        val secret = random.nextBytes(LinkCode.SECRET_BYTES)
        val (private, public) = engine.newAgreementKey()
        val expires = parseTime(expiresAt) ?: (now() + 10 * 60_000)
        store.linkOffers().filter { now() > it.expiresAt + LINK_GRACE }.forEach(store::removeLinkOffer)
        store.putLinkOffer(LinkOffer(PairCode.base64Url.encode(secret), Base64.encode(private), Base64.encode(public), expires))
        val link = LinkCode(
            code = code,
            server = KeptDiscovery.originOf(settings.serverUrl),
            fingerprint = discovery.fingerprint,
            key = discovery.key,
            addresses = discovery.candidates(),
            user = self.user,
            device = self.deviceNumber,
            secret = secret,
        )
        return link to expires
    }

    /**
     * A phone enrolled already, whose account's key is on another phone (KeysState.OtherIdentity), scanned that phone's
     * Link a phone code: it asks for the key as if it had enrolled with the code. False for a code it can't use (another
     * account, or itself).
     */
    suspend fun linkWithScanned(text: String): Boolean {
        val self = device() ?: return false
        val code = LinkCode.find(text) ?: return false
        if (code.user != self.user || code.device == self.deviceNumber || code.fingerprint != settings.serverFingerprint) return false
        store.linkJoin = null
        // Its own key (unused: the server holds another) goes; the one from the other phone takes its place.
        if (engine.identityKey() != null) engine.wipe()
        settings.pendingLink = code.format()
        socket.stop()
        start()
        return true
    }

    /** The Link a phone code this phone enrolled with (settings.pendingLink) becomes a [LinkJoin] with its own key. */
    private fun takePendingLink(self: EnrolledDevice) {
        val text = settings.pendingLink ?: return
        settings.pendingLink = null
        val code = LinkCode.parse(text) ?: return
        if (code.user != self.user || code.device == self.deviceNumber || engine.identityKey() != null) return
        if (code.fingerprint != settings.serverFingerprint) return
        val (private, public) = engine.newAgreementKey()
        store.linkJoin = LinkJoin(code.user, code.device, PairCode.base64Url.encode(code.secret), Base64.encode(private), Base64.encode(public), now())
    }

    /** The new phone's side: asks the phone that showed the code for the identity key, proving it saw the code. */
    private suspend fun sendLinkRequest() {
        val self = device() ?: return
        val join = store.linkJoin ?: return
        val public = Base64.decode(join.publicKey)
        val mac = LinkCrypto.requestMac(PairCode.base64Url.decode(join.secret), public, self.user, self.deviceNumber)
        try {
            sendProvisioning(join.device, Provisioning(request = LinkRequest(public, mac)))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Asked again on the next connection.
        }
    }

    private suspend fun sendProvisioning(device: Int, content: Provisioning) {
        val self = device() ?: return
        val result = socket.send(
            com.chencohen.ptt.relay.Send(
                envelopes = listOf(Envelope(recipientUser = self.user, recipientDevice = device, type = EnvelopeType.PROVISIONING, ciphertext = LinkCrypto.encode(content))),
            )
        )
        if (result.status != com.chencohen.ptt.relay.SendStatus.ACCEPTED) throw SendRefusedException(result.status, result.detail)
    }

    /** A PROVISIONING envelope, from another phone of this user only: a request to answer, or the answer awaited. */
    private fun receiveProvisioning(envelope: Envelope) {
        val self = device() ?: return
        if (envelope.senderUser != self.user || envelope.senderDevice == self.deviceNumber) return
        val content = LinkCrypto.decode(envelope.ciphertext) ?: return
        content.request?.let { answerLinkRequest(self, envelope.senderDevice, it) }
        content.answer?.let { takeLinkAnswer(envelope.senderDevice, it) }
    }

    /**
     * The phone that showed the code: when the request's MAC is one of its codes' (whoever sent it saw the screen), it
     * seals the identity key pair and the contacts to the new phone's key and sends them. Each code answers once.
     */
    private fun answerLinkRequest(self: EnrolledDevice, from: Int, request: LinkRequest) {
        val pair = engine.exportIdentity() ?: return
        val offer = store.linkOffers().firstOrNull { offer ->
            now() <= offer.expiresAt + LINK_GRACE &&
                LinkCrypto.macMatches(LinkCrypto.requestMac(PairCode.base64Url.decode(offer.secret), request.publicKey, self.user, from), request.mac)
        } ?: return
        store.removeLinkOffer(offer)
        val key = try {
            LinkCrypto.sealKey(engine.agree(Base64.decode(offer.privateKey), request.publicKey), PairCode.base64Url.decode(offer.secret))
        } catch (_: CryptoException) {
            return
        }
        val contacts = store.contacts().filter { it.paired }.map {
            LinkedContact(it.user, Base64.decode(it.identityKey), it.verified, it.displayName.orEmpty())
        }
        val nonce = random.nextBytes(com.chencohen.ptt.discovery.Seal.NONCE_SIZE)
        val answer = LinkAnswer(Base64.decode(offer.publicKey), nonce, LinkCrypto.seal(key, nonce, LinkData(pair, contacts)))
        scope.launch {
            try {
                sendProvisioning(from, Provisioning(answer = answer))
                _state.update { it.copy(linkedDevice = from) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The code is used up: the new phone shows a new one's QR code again.
            }
        }
    }

    /** The new phone: the answer opens with this linking's key, so it is the identity key; then the keys go up. */
    private fun takeLinkAnswer(from: Int, answer: LinkAnswer) {
        val join = store.linkJoin ?: return
        if (from != join.device) return
        val data = try {
            val key = LinkCrypto.sealKey(engine.agree(Base64.decode(join.privateKey), answer.publicKey), PairCode.base64Url.decode(join.secret))
            LinkCrypto.open(key, answer.nonce, answer.sealed)
        } catch (_: CryptoException) {
            null
        } ?: return
        try {
            engine.importIdentity(data.identityKeyPair)
        } catch (_: CryptoException) {
            return
        }
        for (linked in data.contacts) {
            val identity = linked.identityKey
            engine.trustIdentity(linked.user, identity)
            val old = store.contact(linked.user)
            store.putContact(
                Contact(
                    user = linked.user, identityKey = Base64.encode(identity), paired = true, since = old?.since,
                    verified = linked.verified, displayName = linked.displayName.ifEmpty { null } ?: old?.displayName,
                    addedAt = old?.addedAt ?: now(),
                )
            )
        }
        store.linkJoin = null
        store.meta = store.meta.copy(uploadedFor = null)
        publish()
        scope.launch {
            val result = try {
                keys.ensure(deviceKey()!!)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                KeysState.Failed(e.describe())
            }
            _state.update { it.copy(keys = result) }
            refreshContacts()
        }
    }

    // --- Your own phones ----------------------------------------------------------------------------------------

    /**
     * Tells this user's other phones what this one now knows of [user] (paired, its key, verified), so a contact
     * paired or verified on one phone is the same on all of them. Nothing to do without other phones.
     */
    private fun syncContact(user: String) {
        val contact = store.contact(user)?.takeIf { it.paired } ?: return
        val self = device() ?: return
        scope.launch {
            try {
                sender.send(
                    self.user,
                    Content(
                        contact = ContactSyncContent(
                            contact.user, Base64.decode(contact.identityKey), contact.verified, contact.displayName.orEmpty(),
                            contact.nickname.orEmpty(), nicknameSet = true, email = contact.email.orEmpty(), emailSet = true,
                        ),
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // No other phone with keys, or not reachable now: the next change or the server's contact list catches up.
            }
        }
    }

    /** What another phone of this user said of a contact: its key and verified flag win over the server's list. */
    private fun takeContactSync(sync: ContactSyncContent) {
        if (sync.user.isEmpty() || sync.identityKey.size != 33) return
        val key = Base64.encode(sync.identityKey)
        val old = store.contact(sync.user)
        if (old == null || old.identityKey != key) {
            engine.forget(sync.user)
            engine.trustIdentity(sync.user, sync.identityKey)
        }
        store.putContact(
            (old ?: Contact(user = sync.user, identityKey = key, paired = true, addedAt = now())).copy(
                identityKey = key,
                paired = true,
                verified = sync.verified,
                changedKey = old?.changedKey?.takeIf { it != key },
                displayName = sync.displayName.ifEmpty { null } ?: old?.displayName,
                nickname = if (sync.nicknameSet) sync.nickname.ifBlank { null } else old?.nickname,
                email = if (sync.emailSet) sync.email.ifBlank { null } else old?.email,
            )
        )
    }

    // --- Pairing -------------------------------------------------------------------------------------------------

    /** A new Add contact code for this phone: a pairing token and a secret kept to recognise the pair request. */
    suspend fun newPairCode(): Pair<PairCode, Long> {
        val self = device() ?: throw IllegalStateException("This phone isn't registered")
        val identity = engine.identityKey() ?: throw IllegalStateException("No identity key yet")
        val (token, expiresAt) = api.pairingToken()
        val secret = random.nextBytes(PairCode.SECRET_BYTES)
        val expires = parseTime(expiresAt) ?: (now() + 10 * 60_000)
        store.putInvite(Invite(PairCode.base64Url.encode(secret), token, expires, now()))
        dropOldInvites()
        return PairCode(self.user, identity, token, secret, PairCode.serverOf(settings.serverFingerprint)) to expires
    }

    /** Old secrets go after the week a pairing may wait on the server. */
    private fun dropOldInvites() {
        store.invites().filter { now() > it.keptUntil() }.forEach(store::removeInvite)
    }

    /**
     * A new Invite a friend link from this phone (for [email] when not null): the server's invite code, where the
     * server is, and this phone's pairing part, with a secret kept to recognise the friend's pair request. Gives the
     * link, when it expires, and the invite's passcode, which goes beside the link (not in it).
     */
    /** This user's invites waiting to be used (Invite a friend's list). */
    suspend fun waitingInvites(): List<WaitingInvite> = api.waitingInvites()

    /** Stops invite [id]; true when it was waiting. */
    suspend fun cancelInvite(id: String): Boolean = api.cancelInvite(id)

    /**
     * A new invite (see [newInvite]) for a family member (2026-12-06, hen): [name] and [email] as the inviter typed
     * them, working [INVITE_HOURS] hours, with its passcode in the link, so the link alone is the whole invite.
     */
    suspend fun newFamilyInvite(email: String, name: String): NewInvite = newInvite(email, name.trim(), INVITE_HOURS)

    suspend fun newInvite(email: String?): NewInvite = newInvite(email, null, null)

    /**
     * An invite for [name] at [email] that also puts them in [group], which this user owns (New group or Add members
     * with an email nobody on the server has, 2026-12-06): once they joined and paired, this phone invites them, and
     * their phone joins by itself since the owner is a contact.
     */
    suspend fun newGroupInvite(email: String, name: String, group: String): NewInvite = newInvite(email, name.trim(), INVITE_HOURS, group)

    private suspend fun newInvite(email: String?, name: String?, hours: Int?, group: String? = null): NewInvite {
        val self = device() ?: throw IllegalStateException("This phone isn't registered")
        val identity = engine.identityKey() ?: throw IllegalStateException("No identity key yet")
        val discovery = settings.serverDiscovery ?: throw IllegalStateException("The server hasn't said who it is yet")
        val wanted = email?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val created = api.createInvite(wanted, name?.takeIf { it.isNotEmpty() }, hours)
        val code = created.code
        val secret = random.nextBytes(PairCode.SECRET_BYTES)
        val expires = parseTime(created.expiresAt) ?: (now() + 7.days.inWholeMilliseconds)
        store.putInvite(Invite(PairCode.base64Url.encode(secret), code, expires, now(), viaLink = true, group = group))
        dropOldInvites()
        val link = InviteLink(
            code = code,
            server = KeptDiscovery.originOf(settings.serverUrl),
            fingerprint = discovery.fingerprint,
            key = discovery.key,
            addresses = discovery.candidates(),
            inviter = self.user,
            identityKey = identity,
            secret = secret,
            email = wanted,
            // In the link since 2026-12-06 (hen): one tap joins; the inviter's phone says who joined, with Remove.
            passcode = created.passcode,
        )
        return NewInvite(link, expires, created.passcode, created.id, name?.takeIf { it.isNotEmpty() }, created.onTalk)
    }

    /** Redeems [link] on this enrolled phone and pairs with the inviter. True when the pair is made. */
    suspend fun acceptInvite(link: InviteLink): Boolean {
        val pairing = api.acceptInvite(link.code)
        val token = pairing.token ?: throw ApiException(ApiCodes.RATE_LIMITED, "The server couldn't make a pairing token")
        return pairWith(link.pairCode(token), verified = false)
    }

    /**
     * After enrolling with an invite link: pairs with the inviter (settings.pendingInvitePair) once the socket is live,
     * and forgets it when that worked or can't work any more. Not verified: the link may have been forwarded.
     */
    private suspend fun pairPendingInvite() {
        val text = settings.pendingInvitePair ?: return
        val code = (PairCode.parse(text) as? PairCodeParse.Code)?.code
        if (code == null || device() == null) {
            settings.pendingInvitePair = null
            return
        }
        if (_state.value.keys !is KeysState.Ready) return
        try {
            pairWith(code, verified = false)
            settings.pendingInvitePair = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Kept for the next connection when the server or the socket wasn't there; else it can't work any more.
            if (e.toPairingError() != PairingError.UNREACHABLE) settings.pendingInvitePair = null
        }
    }

    /**
     * Pairs with whoever showed [code]: trusts the identity key from it, sends the pair request (with the code's
     * secret) to their devices through the server, and confirms. True when the pair is made, false while they haven't
     * confirmed.
     */
    suspend fun pairWith(code: PairCode, verified: Boolean): Boolean {
        val self = device() ?: throw IllegalStateException("This phone isn't registered")
        val identity = engine.identityKey() ?: throw IllegalStateException("No identity key yet")
        // A new start: the key from the code replaces whatever was trusted for them.
        engine.forget(code.user)
        engine.trustIdentity(code.user, code.identityKey)
        val key = Base64.encode(code.identityKey)
        val old = store.contact(code.user)
        val stillPaired = old?.paired == true && old.identityKey == key
        // Their code scanned in person; a link (an invite) may have been forwarded.
        val checked = verified || (old?.verified == true && old.identityKey == key)
        store.putContact(
            // A contact already known keeps their names and email (a new install pairing again by their invite).
            old?.copy(identityKey = key, paired = stillPaired, verified = checked, changedKey = null, waitingApproval = false)
                ?: Contact(user = code.user, identityKey = key, paired = stillPaired, verified = checked, addedAt = now())
        )
        publish()
        try {
            sender.send(code.user, Content(pairRequest = PairRequestContent(code.secret, self.user, identity)), code.token)
        } catch (e: Exception) {
            // Nothing reached them: back to what was there before.
            engine.forget(code.user)
            if (old == null) {
                store.removeContact(code.user)
            } else {
                store.putContact(old)
                engine.trustIdentity(old.user, Base64.decode(old.identityKey))
            }
            publish()
            throw e
        }
        val paired = api.confirmPair(code.user)
        if (paired) markPaired(code.user)
        return paired
    }

    // --- Add someone by email (2026-12-06, hen: one door to add someone) ------------------------------------------

    /** Who has [email] on this server: null when nobody does (Add someone then offers an invite). */
    suspend fun lookUp(email: String): FoundUser? = api.userByEmail(email.trim())

    /**
     * Asks [user] to pair without meeting: the server gives a pairing token of theirs made for this user, their key
     * comes from their prekey bundles (not verified, as a link), and the pair request goes as after a scan, with no
     * secret, so their phone asks them. True when the pair is made (they had asked this user too), false while
     * waiting for their Add.
     */
    suspend fun askToPair(user: String, displayName: String?): Boolean {
        val self = device() ?: throw IllegalStateException("This phone isn't registered")
        if (user == self.user) throw IllegalStateException("That's this user")
        // They asked first: their request is taken.
        if (store.requests().any { it.user == user }) return accept(user)
        val (token, _) = api.requestPair(user)
        val bundles = api.prekeyBundles(user, token)
        val paired = pairWith(PairCode(user, bundles.identityKey, token, ByteArray(0), null), verified = false)
        if (displayName != null) store.contact(user)?.let { if (it.displayName == null) store.putContact(it.copy(displayName = displayName)) }
        publish()
        return paired
    }

    /** Confirms [user]'s pair request. True when the pair is made. */
    suspend fun accept(user: String): Boolean {
        // Taken already (an in-person scan or an invite confirms by itself): true when they are a contact.
        val request = store.requests().firstOrNull { it.user == user } ?: return store.contact(user)?.paired == true
        val paired = api.confirmPair(user)
        val old = store.contact(user)
        store.putContact(
            Contact(
                user = user,
                identityKey = request.identityKey,
                paired = paired,
                since = old?.since,
                // The request carried the secret of this phone's code: whoever sent it saw the screen. An invite
                // link's secret may have been forwarded, so that one isn't verified.
                verified = !request.viaLink || (old?.verified == true && old.identityKey == request.identityKey),
                addedAt = old?.addedAt ?: now(),
            )
        )
        store.removeRequest(user)
        notifier?.pairAskAnswered(user)
        publish()
        if (paired) {
            refreshContacts()
            syncContact(user)
        }
        return paired
    }

    fun decline(user: String) {
        store.removeRequest(user)
        notifier?.pairAskAnswered(user)
        if (store.contact(user) == null && !groups.knows(user)) engine.forget(user)
        publish()
    }

    private fun markPaired(user: String) {
        store.contact(user)?.let { store.putContact(it.copy(paired = true)) }
        publish()
        syncContact(user)
    }

    // --- Contacts ------------------------------------------------------------------------------------------------

    /**
     * Brings the contacts in line with the server's `contacts`: who is paired, blocked, since when, with how many
     * devices, and whether the server lists another identity key than the one trusted.
     */
    suspend fun refreshContacts() {
        if (device() == null) return
        val answer = try {
            api.contacts()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        val listed = answer.contacts.associateBy { it.user }
        for (contact in store.contacts()) {
            val server = listed[contact.user]
            if (server == null) {
                // Unpaired by the other side (or removed); one still waiting stays for the week a pairing may wait.
                if (contact.paired || now() - contact.addedAt > 7.days.inWholeMilliseconds) forgetContact(contact.user)
                continue
            }
            val serverKey = server.identityKey?.let(Base64::encode)
            store.putContact(
                contact.copy(
                    displayName = server.displayName ?: contact.displayName,
                    paired = true,
                    since = server.since,
                    blocked = server.blocked,
                    devices = server.devices.size,
                    changedKey = serverKey?.takeIf { it != contact.identityKey } ?: contact.changedKey?.takeIf { serverKey == null },
                )
            )
        }
        // Paired elsewhere (or this phone's store is new): trusted from the server until the safety number is compared.
        val arrived = mutableListOf<String>()
        for (server in answer.contacts) {
            if (store.contact(server.user) != null) continue
            arrived += server.user
            val key = server.identityKey ?: continue
            engine.trustIdentity(server.user, key)
            store.putContact(
                Contact(
                    user = server.user, displayName = server.displayName, identityKey = Base64.encode(key), paired = true, since = server.since,
                    blocked = server.blocked, devices = server.devices.size, verified = false, addedAt = now(),
                    waitingApproval = store.meta.keyReplacedAt > 0,
                )
            )
        }
        dropGoneVersions(answer.contacts.associate { it.user to it.devices.keys })
        publish()
        // A contact this phone didn't know, with no messages here (a new install): our history is asked of them.
        wantHistoryFrom(arrived)
    }

    suspend fun unpair(user: String) {
        api.unpair(user)
        forgetContact(user)
        publish()
    }

    /**
     * Takes [user] out of the server: someone who joined by this user's invite in the last 7 days and wasn't who it was
     * meant for ("Not Dana? Remove"). The server signs their phone out and drops their pairs; here they are forgotten.
     */
    suspend fun removeInvited(user: String) {
        api.removeInvitedUser(user)
        forgetContact(user)
        publish()
    }

    suspend fun setBlocked(user: String, blocked: Boolean) {
        if (blocked) api.block(user) else api.unblock(user)
        store.contact(user)?.let { store.putContact(it.copy(blocked = blocked)) }
        publish()
    }

    /** Trusts the new identity key the server announced for [user]; the safety number must be compared again. */
    fun acceptKeyChange(user: String) = acceptKey(user, keepSessions = false)

    /** [acceptKeyChange]; [keepSessions] when a message under the new key just opened a session worth keeping. */
    private fun acceptKey(user: String, keepSessions: Boolean) {
        val contact = store.contact(user) ?: return
        val key = contact.changedKey ?: return
        if (!keepSessions) engine.forget(user)
        engine.trustIdentity(user, Base64.decode(key))
        store.putContact(contact.copy(identityKey = key, changedKey = null, verified = false))
        publish()
        notifier?.keyAccepted(user)
        syncContact(user)
        scope.launch { runCatching { groups.memberKeyChanged(user, key, acceptedNow = true) } }
        // A new key is a new install (Start over): it asked for our history, but that request couldn't open here
        // until now. Sent without waiting for it to ask again (2026-12-04, hen: "it should happen automatically");
        // their phone keeps only what it doesn't have.
        // Sent even with no messages (an empty last part): it tells their phone this one accepted its key, so its
        // writing box opens.
        val accepted = store.contact(user) ?: return
        scope.launch {
            socket.state.first { it is SocketState.Live }
            try {
                sendHistory(accepted, HistoryRequestContent())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("TalkHistory: our history to $user not sent: $e")
            }
        }
    }

    fun safetyNumber(user: String): SafetyNumber? {
        val self = device() ?: return null
        val contact = store.contact(user) ?: return null
        return engine.safetyNumber(self.user, user, Base64.decode(contact.identityKey))
    }

    /** Compares their safety number code with ours; marks the contact verified when they match. */
    fun verifyScanned(user: String, scanned: ByteArray): Boolean {
        val self = device() ?: return false
        val contact = store.contact(user) ?: return false
        val matches = try {
            engine.matchesScanned(self.user, user, Base64.decode(contact.identityKey), scanned)
        } catch (_: Exception) {
            false
        }
        if (matches) setVerified(user, true)
        return matches
    }

    /** Their email as this user knows it ([email] blank: none), on all of this user's phones. */
    fun setEmail(user: String, email: String) {
        store.contact(user)?.let { store.putContact(it.copy(email = email.trim().take(254).ifBlank { null })) }
        publish()
        syncContact(user)
    }

    val myEmail: String? get() = settings.myEmail

    /** How the app refers to this user (Gender), shared with contacts. */
    val myGender: Int get() = settings.myGender

    fun setMyGender(gender: Int) {
        if (gender == settings.myGender) return
        settings.myGender = gender
        shareProfile()
    }

    /** This user's own email ([email] blank: none), shared with every paired contact (ProfileContent). */
    fun setMyEmail(email: String) {
        settings.myEmail = email.trim().take(254).ifBlank { null }
        shareProfile()
    }

    /**
     * Tells each paired contact this user's email, gender and picture (also when the app opens, for contacts paired
     * since); each group gets the picture. The picture itself goes only where its id wasn't sent yet.
     */
    fun shareProfile() {
        val email = settings.myEmail.orEmpty()
        val contacts = store.contacts().filter { it.paired && !it.blocked }
        val inGroups = store.groups().filter { !it.gone && it.members.isNotEmpty() }
        if (contacts.isEmpty() && inGroups.isEmpty()) return
        scope.launch {
            // A new install getting its chats back says nothing of a picture until it has one, or the user chose: a
            // contact's phone may still give this user's face back (HistoryContent.yourFace), so theirs isn't removed.
            val id = store.pictureId("") ?: if (faceComing()) "" else ProfileContent.NO_PICTURE
            val bytes = store.smallPicture("")
            val meta = store.meta
            fun picture(chat: String) = if (bytes != null && id != ProfileContent.NO_PICTURE && store.pictureSent(chat) != id) bytes else ByteArray(0)
            val faces = store.faceCodes("").mapNotNull { code -> store.smallFace("", code)?.let { FaceImage(code, it) } }
            fun faces(chat: String) = if (picture(chat).isNotEmpty()) faces else emptyList()
            // Read at each send: a face gift's full-size faces may still be arriving (takeFullFace passes them on).
            fun full() = store.fullFaces("").takeIf { store.pictureId("") == id }.orEmpty()
            for (c in contacts) {
                try {
                    val profile = ProfileContent(
                        email, settings.myGender, id, picture(c.user), faces = faces(c.user), faceCount = faces.size,
                        madeBy = meta.faceMadeBy, removedFrom = meta.faceRemovedFrom, giftsOff = meta.faceGiftsOff,
                    )
                    sender.send(c.user, Content(profile = profile), pushKind = PushKind.NONE)
                    if (profile.picture.isNotEmpty()) sendFullFaces(c.user, id, full())
                    store.putPictureSent(c.user, id)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            for (g in inGroups) {
                if (store.pictureSent(g.chat) == id || id.isEmpty()) continue
                try {
                    val sending = picture(g.chat)
                    groups.send(g.id, Content(profile = ProfileContent(pictureId = id, picture = sending, faces = faces(g.chat), faceCount = faces.size)), PushKind.NONE)
                    if (sending.isNotEmpty()) sendFullFaces(g.chat, id, full())
                    store.putPictureSent(g.chat, id)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }

    /** [user]'s picture (this user's own: ""), a small WebP with a clear background; null: none. */
    fun picture(user: String): ByteArray? = store.picture(user)

    /** This user's picture ([image] null: none), shown on their contacts' and groups' phones too, end to end. */
    fun setMyPicture(image: ByteArray?, faces: Map<Int, ByteArray> = emptyMap(), full: Map<Int, ByteArray> = emptyMap()) {
        // This user's own choice: a face a contact made is theirs no more, and one removed is said to its maker.
        val removing = image == null || image.isEmpty()
        store.meta = store.meta.let { m ->
            m.copy(faceMadeBy = "", faceRemovedFrom = if (removing && store.pictureId("") != null) m.faceMadeBy else "", faceSetHere = true)
        }
        if (removing) store.removePicture("")
        else {
            store.putPicture("", random.nextBytes(8).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }, image.copyOf(), faces)
            for ((code, bytes) in full) if (fullFaceOk(code, bytes)) store.putFullFace("", code, bytes.copyOf())
        }
        publish()
        shareProfile()
    }

    /**
     * Sends [chat] (a contact, or a group's chat) the full-size faces [full] of picture [id], one per message, after the
     * profile with their small copies (FullFaceContent; 2026-12-15, hen). A face that doesn't go is left: the small one stays.
     */
    private suspend fun sendFullFaces(chat: String, id: String, full: Map<Int, ByteArray>) {
        val group = Group.idOf(chat)
        for ((code, bytes) in full) {
            if (!fullFaceOk(code, bytes)) continue
            try {
                val content = Content(fullFace = FullFaceContent(id, code, bytes))
                if (group != null) groups.send(group, content, PushKind.NONE) else sender.send(chat, content, pushKind = PushKind.NONE)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private fun fullFaceOk(code: Int, bytes: ByteArray): Boolean = bytes.isNotEmpty() && bytes.size <= MAX_FULL_FACE_BYTES &&
        (code == FullFaceContent.MAIN || com.chencohen.ptt.face.Expression.of(code) != null)

    /**
     * A full-size face from [from]: of their picture, or of this user's own when [from] made it (a face gift), taken
     * in place of the small copy. This user's own goes on to the chats that have the picture already.
     */
    private fun takeFullFace(from: String, face: FullFaceContent) {
        if (face.pictureId.isEmpty() || !fullFaceOk(face.code, face.image)) return
        val user = when (face.pictureId) {
            store.pictureId(from) -> from
            store.pictureId("") -> if (store.meta.faceMadeBy == from) "" else return
            else -> return
        }
        store.putFullFace(user, face.code, face.image.copyOf())
        publish()
        if (user == "") {
            val chats = store.contacts().filter { it.paired && !it.blocked && store.pictureSent(it.user) == face.pictureId }.map { it.user } +
                store.groups().filter { !it.gone && it.members.isNotEmpty() && store.pictureSent(it.chat) == face.pictureId }.map { it.chat }
            if (chats.isNotEmpty()) scope.launch { for (chat in chats) sendFullFaces(chat, face.pictureId, mapOf(face.code to face.image)) }
        }
    }

    /** [user]'s face in expression [code] (this user's own: ""); null: none. */
    fun face(user: String, code: Int): ByteArray? = store.face(user, code)

    // --- A face for someone who hasn't made one (FaceGift; 2026-12-07, hen) ----------------------------------------

    /**
     * Sends [user] (a paired contact) a face this user made for them from a photo ([image] and its expressions
     * [faces]), as a message whose card both chats show; older apps see [fallback]. Their phone takes it as their own
     * picture unless they have their own or turned it off; until it answers, their page says it is waiting.
     */
    suspend fun sendFaceGift(user: String, image: ByteArray, faces: Map<Int, ByteArray>, fallback: String, full: Map<Int, ByteArray> = emptyMap()): TextMessage? {
        val contact = store.contact(user)?.takeIf { it.paired && !it.blocked } ?: return null
        // Never over a face they have that this user didn't make (2026-12-08, hen); their phone refuses it too.
        if (!FaceGift.mayMake(contact, device()?.user.orEmpty(), store.pictureId(user) != null)) return null
        if (image.isEmpty() || image.size > MAX_PICTURE_BYTES) return null
        val gift = FaceGiftContent(image.copyOf(), faces.filter { (code, b) -> b.isNotEmpty() && b.size <= MAX_PICTURE_BYTES && com.chencohen.ptt.face.Expression.of(code) != null }.entries.take(12).map { FaceImage(it.key, it.value) })
        store.putFaceGift(user, gift)
        store.putFaceGiftFull(user, full.filter { (code, b) -> fullFaceOk(code, b) })
        store.putContact(contact.copy(faceGiftAt = now()))
        val message = TextMessage(newId(), user, outgoing = true, body = fallback, at = now(), status = MessageStatus.PENDING, faceGift = FaceGift.SENT)
        store.putMessage(message)
        publish()
        return deliver(message)
    }

    /** The Keep it on the card of a face made for this user ([id]): the card stays, without its buttons. */
    fun keepFaceGift(id: String) {
        val message = store.message(id)?.takeIf { it.faceGift == FaceGift.TAKEN } ?: return
        store.putMessage(message.copy(faceGift = FaceGift.KEPT))
        publish()
    }

    /** Let contacts make me a face ([on]; on by default), said to every contact. */
    fun setFaceGiftsAllowed(on: Boolean) {
        if (store.meta.faceGiftsOff == !on) return
        store.meta = store.meta.copy(faceGiftsOff = !on)
        publish()
        shareProfile()
    }

    /**
     * A face [from] made for this user, in message [id]: taken as this user's picture (FaceGift.takes), and shared
     * with every contact and group as theirs. Its picture id comes from the message's, so each of this user's phones
     * that takes it has the same one. Returns what the chat's card says (FaceGift.TAKEN or NOT_TAKEN).
     */
    private fun takeFaceGift(from: String, id: String, gift: FaceGiftContent): Int {
        val meta = store.meta
        val ok = gift.picture.isNotEmpty() && gift.picture.size <= MAX_PICTURE_BYTES &&
            FaceGift.takes(from, store.pictureId("") != null, meta.faceMadeBy, meta.faceGiftsOff)
        if (ok) {
            val faces = gift.faces.filter { it.image.isNotEmpty() && it.image.size <= MAX_PICTURE_BYTES && com.chencohen.ptt.face.Expression.of(it.code) != null }.take(12)
            store.putPicture("", "g" + id.take(60), gift.picture, faces.associate { it.code to it.image })
            store.meta = store.meta.copy(faceMadeBy = from, faceRemovedFrom = "", faceSetHere = true)
            println("TalkFace: took the face $from made")
        } else {
            println("TalkFace: kept this user's own picture over the face $from made")
            // Their page waits for an answer: this user's profile says why nothing changed.
            store.putPictureSent(from, "")
        }
        publish()
        shareProfile()
        return if (ok) FaceGift.TAKEN else FaceGift.NOT_TAKEN
    }

    /**
     * This user's picture as a contact's phone holds it, with their history ([HistoryContent.yourFace]): taken on a new
     * install that has none yet and where the user hasn't chosen, from the first phone that gives it.
     */
    private fun takeYourFace(from: String, face: ProfileContent) {
        if (!faceComing()) return
        val meta = store.meta
        if (face.picture.isNotEmpty() && face.picture.size <= MAX_PICTURE_BYTES) {
            val faces = face.faces.filter { it.image.isNotEmpty() && it.image.size <= MAX_PICTURE_BYTES && com.chencohen.ptt.face.Expression.of(it.code) != null }.take(12)
            // Its id as before: the contacts that have it needn't take it again.
            store.putPicture("", face.pictureId.takeIf { it.isNotEmpty() && it != ProfileContent.NO_PICTURE && it.length <= 64 } ?: newPictureId(), face.picture, faces.associate { it.code to it.image })
            store.meta = meta.copy(faceMadeBy = face.madeBy.take(256), faceGiftsOff = face.giftsOff, faceSetHere = true)
            println("TalkFace: this user's face came back from $from")
        } else if (face.giftsOff && !meta.faceGiftsOff) {
            store.meta = meta.copy(faceGiftsOff = true)
        } else {
            return
        }
        publish()
        shareProfile()
    }

    /** A new install whose user hasn't chosen a picture, while its chats still come back: a contact may give it back. */
    private fun faceComing(): Boolean = store.pictureId("") == null && !store.meta.faceSetHere &&
        (store.meta.historyWanted.isNotEmpty() || store.meta.groupHistoryWanted.isNotEmpty())

    /** [user]'s picture as this phone holds it, for their new install ([HistoryContent.yourFace]); null: none. */
    private fun yourFace(user: String): ProfileContent? {
        val bytes = store.smallPicture(user) ?: return null
        val id = store.pictureId(user) ?: return null
        val contact = store.contact(user)
        val faces = store.faceCodes(user).mapNotNull { code -> store.smallFace(user, code)?.let { FaceImage(code, it) } }
        return ProfileContent(pictureId = id, picture = bytes, faces = faces, faceCount = faces.size, madeBy = contact?.theirFaceMadeBy.orEmpty(), giftsOff = contact?.theirFaceGiftsOff == true)
    }

    private fun newPictureId(): String = random.nextBytes(8).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    /** The expressions [user] has faces for (this user's own: ""). */
    fun faceCodes(user: String): List<Int> = store.faceCodes(user)

    /** Sends this user's face [code] (an Expression code) to [user] as a message; older apps see [fallback]. */
    suspend fun sendFace(user: String, code: Int, fallback: String): TextMessage {
        val message = TextMessage(newId(), user, outgoing = true, body = fallback, at = now(), status = MessageStatus.PENDING, face = code + 1, secret = takePrivate(user), replyTo = takeReplying(user), tone = takeTone(user), sound = takeSound(user))
        store.putMessage(message)
        publish()
        return deliver(message)
    }

    /** Reacts to message [id] with this user's face [code] (an Expression code); null takes the reaction back. */
    suspend fun react(id: String, code: Int?) {
        val message = store.message(id) ?: return
        val face = code?.plus(1) ?: 0
        store.putMessage(message.copy(reactions = if (face == 0) message.reactions - "" else message.reactions + ("" to face)))
        publish()
        val content = Content(reaction = ReactionContent(id, face))
        try {
            Group.idOf(message.user)?.let { groups.send(it, content, PushKind.SYNC) } ?: sender.send(message.user, content, pushKind = PushKind.SYNC)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    /** A reaction from [author] (null: this user, from another of their phones) to a message in [chat]. */
    private fun takeReaction(chat: String, author: String?, reaction: ReactionContent) {
        val message = store.message(reaction.id)?.takeIf { it.user == chat } ?: return
        val who = author ?: ""
        store.putMessage(message.copy(reactions = if (reaction.face == 0) message.reactions - who else message.reactions + (who to reaction.face)))
        publish()
    }

    /**
     * [user]'s picture as their phone said ([ProfileContent]): kept, gone, or unchanged. [contact]: they are a paired
     * contact, so a picture named without its bytes that this phone doesn't have is asked for again.
     */
    private fun takePicture(user: String, profile: ProfileContent, contact: Boolean) {
        val id = profile.pictureId
        when {
            id.isEmpty() -> return
            id == ProfileContent.NO_PICTURE -> if (store.pictureId(user) != null) store.removePicture(user) else return
            profile.picture.isNotEmpty() && profile.picture.size <= MAX_PICTURE_BYTES -> if (store.pictureId(user) != id || store.faceCodes(user).size < profile.faces.size) {
                val faces = profile.faces.filter { it.image.isNotEmpty() && it.image.size <= MAX_PICTURE_BYTES && com.chencohen.ptt.face.Expression.of(it.code) != null }.take(12)
                store.putPicture(user, id, profile.picture, faces.associate { it.code to it.image })
            } else return
            (store.pictureId(user) != id || store.faceCodes(user).size < profile.faceCount) && contact -> {
                scope.launch {
                    try {
                        sender.send(user, Content(profile = ProfileContent(needPicture = true)), pushKind = PushKind.NONE)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
                return
            }
            else -> return
        }
        publish()
    }

    /** This user's own name for [user] ([name] blank: back to theirs), on all of this user's phones. */
    fun rename(user: String, name: String) {
        store.contact(user)?.let { store.putContact(it.copy(nickname = name.trim().take(60).ifBlank { null })) }
        publish()
        syncContact(user)
    }

    /** This phone's approval link (ApproveLink): sent to contacts that haven't accepted its new key yet. */
    fun approveLink(): String? {
        val self = device() ?: return null
        val key = engine.identityKey() ?: return null
        return com.chencohen.ptt.AppLinks.web(ApproveLink(self.user, key).format())
    }

    /**
     * Opens an approval link [link] from a contact (ApproveLink): their new key is accepted when it is the one the
     * server announced, and the safety number counts as compared (the key came from them through another app). The
     * server is asked again first when nothing is announced yet.
     */
    suspend fun approveByLink(link: ApproveLink): ApproveResult {
        val self = device() ?: return ApproveResult.UNKNOWN
        if (link.user == self.user) return ApproveResult.UNKNOWN
        val key = Base64.encode(link.identityKey)
        if (store.contact(link.user)?.let { it.changedKey != key && it.identityKey != key } == true) refreshContacts()
        val contact = store.contact(link.user)?.takeIf { it.paired } ?: return ApproveResult.UNKNOWN
        return when (key) {
            contact.changedKey -> {
                acceptKeyChange(link.user)
                setVerified(link.user, true)
                ApproveResult.APPROVED
            }
            contact.identityKey -> {
                setVerified(link.user, true)
                ApproveResult.ALREADY
            }
            else -> ApproveResult.MISMATCH
        }
    }

    fun setVerified(user: String, verified: Boolean) {
        store.contact(user)?.let { store.putContact(it.copy(verified = verified)) }
        publish()
        syncContact(user)
    }

    private fun forgetContact(user: String) {
        store.removeContact(user)
        store.removeRequest(user)
        store.removeMessagesOf(user)
        engine.forget(user)
        // Still in a group with them: the key the owner named stays trusted, for the sender keys.
        store.groups().firstNotNullOfOrNull { g -> g.member(user)?.takeIf { !g.gone } }?.let { engine.trustIdentity(user, Base64.decode(it.identityKey)) }
    }

    // --- Messages ------------------------------------------------------------------------------------------------

    /**
     * Sends [body] to [user], encrypted end to end. It is kept first ([MessageStatus.PENDING]): when the phone isn't
     * connected it waits in the outbox and goes when it is ([flushOutbox]).
     */
    suspend fun sendText(user: String, body: String): TextMessage {
        // Writing in a chat, from its screen or the floating window, reads what came before (2026-12-06, hen): the read
        // receipt goes first, so the others' phones see it before the message.
        markRead(user)
        val message = TextMessage(newId(), user, outgoing = true, body = body, at = now(), status = MessageStatus.PENDING, secret = takePrivate(user), replyTo = takeReplying(user), tone = takeTone(user), sound = takeSound(user))
        store.putMessage(message)
        publish()
        return deliver(message)
    }

    /**
     * Sends [body] in [chat] as a reply to message [id] (its item [item], "" the whole message): what a writing box in
     * a thread sends. What it answers goes with the call, so it doesn't depend on what the composer answers by the time
     * the send runs (2026-12-02: a box that closed on Send cleared it first, and its reply went as a plain message). A
     * reply to a reply answers that one's message, as [replyTo]; a message not in the chat any more: a plain message.
     * [comment]: the one in the thread it answers, where that is said (a live film's comments); "" none.
     */
    suspend fun sendReply(chat: String, body: String, id: String, item: String, comment: String = ""): TextMessage {
        markRead(chat)
        val ref = replyRef(chat, id, item)?.copy(comment = comment)
        if (ref != null) store.message(ref.id)?.takeIf { ref.item in it.repliesFolded }?.let { store.putMessage(it.copy(repliesFolded = it.repliesFolded - ref.item)) }
        val message = TextMessage(newId(), chat, outgoing = true, body = body, at = now(), status = MessageStatus.PENDING, secret = takePrivate(chat), replyTo = ref, tone = takeTone(chat), sound = takeSound(chat))
        store.putMessage(message)
        publish()
        return deliver(message)
    }

    /** What a reply to message [id]'s [item] in [chat] answers: its own message when it is a reply, the picture only when the message has it; null when it isn't there. */
    private fun replyRef(chat: String, id: String?, item: String): ReplyRef? {
        val target = id?.let { store.message(it) }?.takeIf { it.user == chat && !it.deleted }
        return target?.let { it.replyTo?.copy(comment = "") ?: ReplyRef(it.id, item.takeIf { i -> it.media?.items?.any { a -> a.id == i } == true }.orEmpty()) }
    }

    // --- Quiet and urgent (2026-12-01, hen: the options button; ChatTones) ------------------------------------------

    /** [chat]'s Send quietly or Send urgent now ([Tone]). */
    fun toneOf(chat: String): Int = ChatTones.mode(talkSettings().tones, chat, now())

    /**
     * This phone's time zone: the local clock's lead over UTC at an instant (ms), for Whisper's until 7:00
     * (ChatTones.nextSeven). Set by the platform (Android's TimeZone, iOS's NSTimeZone); UTC until then.
     */
    var localOffset: (at: Long) -> Long = { 0L }

    /** Turns [chat]'s [mode] on with its default length, or off ([Tone.NORMAL]); the other ones go off with it. */
    fun setTone(chat: String, mode: Int) = writeTones { ChatTones.set(it, chat, mode, now(), localOffset) }

    /** [option] of [chat]'s options card turned on or off (2026-12-01, hen). */
    fun setChatOption(chat: String, option: ChatOption, on: Boolean) {
        setTalkSettings(ChatOptions.set(talkSettings(), chat, option, on, now(), localOffset))
        // What of mine shows there as it is written is taken away: it is private from here on.
        if (option == ChatOption.PRIVATE && on) draft(chat, "")
    }

    /** How long [chat]'s Private stays on ([ToneLength]; [PrivateMessages.lengths]). */
    fun setPrivateLength(chat: String, length: Int) =
        setTalkSettings(talkSettings().let { it.copy(privates = PrivateMessages.setLength(it.privates, chat, length, now())) })

    // --- Private messages (2026-12-22, hen; PrivateMessages) ----------------------------------------------------------

    /** Whether what I send in [chat] now is private. */
    private fun sendsPrivately(chat: String): Boolean = PrivateMessages.active(talkSettings().privates, chat, now()) != null

    /** Whether the message being sent in [chat] now is private, and used: "just the next one" is over. */
    private fun takePrivate(chat: String): Boolean {
        val privately = sendsPrivately(chat)
        val talk = talkSettings()
        val next = PrivateMessages.sent(talk.privates, chat, now())
        if (next != talk.privates) setTalkSettings(talk.copy(privates = next))
        return privately
    }

    /** Whether message [id], as kept here, is private: the senders seal what it says. */
    private fun isSecret(id: String): Boolean = store.message(id)?.secret == true

    /** Whether [message] is covered in its chat now, so seeing it there isn't reading it. */
    private fun staysCovered(message: TextMessage): Boolean = message.secret && !message.deleted && message.user !in _state.value.privateOpen

    /** [chat]'s unread messages as its notification may say them: a private one covered, whatever is open. */
    private fun unreadShown(chat: String): List<TextMessage> =
        PrivateMessages.coverAll(store.messagesWith(chat).filter { !it.outgoing && !it.read })

    private val privateCovers = PrivateCovers()

    /** What covers each open chat's private messages again, [PrivateMessages.OPEN_MS] after its last touch. */
    private val privateTimers = mutableMapOf<String, Job>()

    /**
     * [chat]'s private messages open: its user was recognized (fingerprint, face or PIN). All of them, until [chat] is
     * left, the app goes to the back or the screen off ([stop]), they are covered by hand, or [PrivateMessages.OPEN_MS]
     * without a touch. What was seen covered is told read now.
     */
    fun openPrivate(chat: String) {
        if (chat !in _state.value.privateOpen) {
            _state.update { it.copy(privateOpen = it.privateOpen + chat) }
            publish()
            scope.launch { markAllRead(chat) }
        }
        touchPrivate(chat)
    }

    /** [chat] was touched while its private messages are open: they stay a while longer. */
    fun touchPrivate(chat: String) {
        if (chat !in _state.value.privateOpen) return
        privateTimers.remove(chat)?.cancel()
        privateTimers[chat] = scope.launch {
            delay(PrivateMessages.OPEN_MS)
            privateTimers.remove(chat)
            coverPrivate(chat)
        }
    }

    /** [chat]'s private messages covered again (null: every chat's). */
    fun coverPrivate(chat: String?) {
        val going = _state.value.privateOpen.filter { chat == null || it == chat }
        if (going.isEmpty()) return
        for (c in going) privateTimers.remove(c)?.cancel()
        _state.update { it.copy(privateOpen = it.privateOpen - going.toSet()) }
        publish()
    }

    /** The length of what is on for [chat] ([ToneLength]). */
    fun setToneLength(chat: String, length: Int) = setTalkSettings(ChatOptions.setLength(talkSettings(), chat, length, now(), localOffset))

    /**
     * [chat] moved to the Talk screen's archive ([on]) or back to the list (2026-12-16, hen; [ChatArchive]). A new
     * message, push or call in it brings it back by itself.
     */
    fun setArchived(chat: String, on: Boolean) {
        val latest = _state.value.lastMessages
        setTalkSettings(talkSettings().copy(archived = ChatArchive.with(talkSettings().archived, chat, on, now()) { latest[it]?.at }))
    }

    /** [chat]'s Whisper level (10, 20 or 30 percent; 2026-12-16, hen), kept for the chat whether Whisper is on or not. */
    fun setWhisperLevel(chat: String, level: Int) = setTalkSettings(ChatOptions.setWhisperLevel(talkSettings(), chat, level))

    /**
     * [chat]'s silence as the options card asks (2026-12-02, hen: Fable's menu; [ChatSilences.change]): their voice
     * muted here ([voice], Talk's mute, which tells them as any mute does) and their messages without sound
     * ([messages]), for [length] ([SilenceLength]); both off ends it.
     */
    fun setSilence(chat: String, voice: Boolean, messages: Boolean, length: Int) {
        val at = now()
        val talkNow = talkSettings()
        val current = ChatSilences.of(talkNow, chat, talk.dismissedUntil(chat), at)
        val next = ChatSilences.change(current, voice, messages, length, at)
        if (next.voiceUntil == 0L && current.voiceUntil > 0L) talk.undismiss(chat)
        else if (next.voiceUntil > 0L && next.voiceUntil != current.voiceUntil) talk.dismiss(chat, next.voiceUntil - at)
        setTalkSettings(ChatOptions.withSilence(talkNow, chat, next, at))
    }

    /**
     * How a text from [from] in [chat], sent with [tone], is notified now ([ChatSilences.noticeTone]): quiet while
     * the chat's messages or its voice are silenced here, urgent only where let through Do Not Disturb.
     */
    fun noticeTone(chat: String, from: String, tone: Int): Int =
        ChatSilences.noticeTone(talkSettings(), chat, from, tone, talk.dismissedUntil(chat), now())

    /** Whether a chat's newest unread makes a sound, or comes silently after another within five minutes ([ChatBeeps]). */
    fun chatBeeps(chat: String): Boolean = ChatBeeps.beeps(store.messagesWith(chat))

    /** A message or push in [chat] used its tone: "just the next one" is over. */
    internal fun toneUsed(chat: String) = writeTones { ChatTones.sent(it, chat, now()) }

    /**
     * [chat]'s tone for the text (face, push's words) being sent now, and used. Whisper is the voice's only (2026-12-16,
     * hen): a text goes as Normal, with no stamp, and doesn't use up Whisper's "next message".
     */
    private fun takeTone(chat: String): Int = ChatTones.forText(toneOf(chat)).also { if (it != Tone.NORMAL) toneUsed(chat) }

    /**
     * "Sound for the next message" in [chat] (2026-12-16, hen; [ChatBeeps]): the next text, face or pictures I send
     * there beep on their phone even though the chat is busy; [on] false takes it back.
     */
    fun setSoundNext(chat: String, on: Boolean) =
        _state.update { it.copy(soundNext = if (on) it.soundNext + chat else it.soundNext - chat) }

    /**
     * "Tell me when" in [chat] (2026-12-17, hen; [TellWhen]): [kind]'s one-time ask turned [on], covering what of mine
     * waits now (or the next one I send), or off. Kept on this phone; it turns itself off once it has told
     * ([checkTells]).
     */
    fun setTell(chat: String, kind: TellKind, on: Boolean) {
        val talk = talkSettings()
        val messages = store.conversations()[chat].orEmpty()
        val members = tellMembers(chat)
        val next = when (kind) {
            TellKind.ARRIVES -> talk.copy(tellArrives = TellWhen.with(talk.tellArrives, chat, on) { TellWhen.ask(kind, messages, members) })
            TellKind.READS -> talk.copy(tellReads = TellWhen.with(talk.tellReads, chat, on) { TellWhen.ask(kind, messages, members) })
        }
        setTalkSettings(next)
        when (kind) {
            // The server watches for It arrives (2026-12-17, hen: "can't tge server handle this?"; [sendArrivalWatch]).
            TellKind.ARRIVES -> watchSoon(chat)
            // Their phones are told Dana reads, so the receipt that answers it wakes this one (a cancel: they forget it).
            TellKind.READS -> tellAskSoon(chat)
        }
    }

    /** Chats whose asks are about to be told ([tellAskSoon]): changes made together go as one. */
    private val tellAskDue = mutableSetOf<String>()

    /** Chats whose It arrives watch is about to be set or cancelled on the server ([watchSoon]). */
    private val watchDue = mutableSetOf<String>()

    /** [sendArrivalWatch] for [chat] in a moment, once for every change made until then. */
    private fun watchSoon(chat: String) {
        if (!watchDue.add(chat)) return
        scope.launch {
            watchDue.remove(chat)
            sendArrivalWatch(chat)
        }
    }

    /**
     * Sets or cancels [chat]'s It arrives watch on the server (watchArrival, 2026-12-17: the server tells this phone
     * with an ARRIVED envelope, [takeArrived], once the contact's phone, or every member's, took what this user sent
     * there, so their phone is bothered with nothing). Set while the ask is on and covers messages that all reached the
     * server (one still sending: after its send, [tellAfterSend]); an ask waiting for my next message sets it after that
     * send. Cancelled once the ask is off. Not reachable now: done once connected. Refused, or a server from before it
     * (a GraphQL validation error): left; the ask then fires on the delivered receipt, as before.
     */
    private suspend fun sendArrivalWatch(chat: String) {
        val ask = talkSettings().tellArrives[chat]
        val covered = ask?.let { TellWhen.covered(it, store.messagesWith(chat)) }.orEmpty()
        if (ask != null && (covered.isEmpty() || covered.any { it.status == MessageStatus.PENDING })) return
        val on = ask != null
        val group = Group.idOf(chat)
        try {
            api.watchArrival(if (group == null) chat else null, group, on)
            println("TalkTell: the server ${if (on) "watches" else "no longer watches"} $chat")
            if (chat in settings.tellWatchesUnsent) settings.tellWatchesUnsent -= chat
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            println("TalkTell: the server didn't take the watch on $chat: ${e.code} ${e.message}")
            if (chat in settings.tellWatchesUnsent) settings.tellWatchesUnsent -= chat
        } catch (_: Exception) {
            settings.tellWatchesUnsent += chat
        }
    }

    /** The watches that couldn't be set or cancelled while away ([sendArrivalWatch]); once connected. */
    private suspend fun sendUnsentWatches() {
        for (chat in settings.tellWatchesUnsent) sendArrivalWatch(chat)
    }

    /**
     * The server says what this user sent in [envelope]'s chat (its sender one to one, its group) was taken there
     * (ARRIVED, [sendArrivalWatch]): It arrives fires now, as a delivered receipt would fire it ([checkTells]), unless
     * it is no longer on, or a message of mine it covers went after the server looked or is still on this phone (it was
     * then about less than the ask covers now: the watch is set again, behind that one).
     */
    private fun takeArrived(envelope: Envelope) {
        val chat = if (envelope.group.isNotEmpty()) Group.chatOf(envelope.group) else envelope.senderUser.takeIf { it.isNotEmpty() } ?: return
        val ask = talkSettings().tellArrives[chat] ?: return
        val messages = store.messagesWith(chat)
        val covered = TellWhen.covered(ask, messages)
        val last = covered.lastOrNull() ?: return
        if (covered.any { it.status == MessageStatus.PENDING || it.at >= envelope.serverTimestamp }) {
            println("TalkTell: ARRIVED in $chat is older than my last message there")
            watchSoon(chat)
            return
        }
        val fresh = talkSettings()
        setTalkSettings(fresh.copy(tellArrives = fresh.tellArrives - chat))
        tell(listOf(TellNotice(chat, TellKind.ARRIVES, covered.size, last, null, false)))
    }

    /** [sendTellAsk] for [chat] in a moment, once for every change made until then (both asks turned on at once). */
    private fun tellAskSoon(chat: String) {
        if (!tellAskDue.add(chat)) return
        scope.launch {
            tellAskDue.remove(chat)
            sendTellAsk(chat)
        }
    }

    /**
     * Tells [chat] (a contact, or a group's members) this phone's "Tell me when" › reads ask there as it is now
     * ([TellAskContent]): whether it is on, and my messages it covers. Queued for their phones with no push, behind what I
     * sent before it, so a phone that takes it has those already. Not connected: sent once it is.
     */
    private suspend fun sendTellAsk(chat: String) {
        val talk = talkSettings()
        val reads = talk.tellReads[chat]
        val messages = store.messagesWith(chat)
        val covered = listOfNotNull(reads).flatMap { TellWhen.covered(it, messages) }.mapTo(HashSet()) { it.id }
        val ids = messages.filter { it.id in covered }.map { it.id }.takeLast(TellAskContent.MAX_IDS)
        // It arrives isn't told to their phones any more (2026-12-17): the server watches for it ([sendArrivalWatch]).
        // The field stays false, so a phone on the build that answered it (PR 400) doesn't.
        val content = Content(tellAsk = TellAskContent(arrives = false, reads = reads != null, ids = ids))
        try {
            val group = Group.idOf(chat)
            if (group != null) groups.send(group, content, PushKind.NONE) else sender.send(chat, content, pushKind = PushKind.NONE)
            if (chat in settings.tellAsksUnsent) settings.tellAsksUnsent -= chat
        } catch (e: CancellationException) {
            throw e
        } catch (_: com.chencohen.ptt.relay.SocketUnavailableException) {
            settings.tellAsksUnsent += chat
        } catch (_: Exception) {
            // Refused (blocked, not paired, out of the group): the ask fires when a receipt comes, as before.
        }
    }

    /** The asks that couldn't be told while away ([sendTellAsk]); once connected. */
    private suspend fun sendUnsentTellAsks() {
        for (chat in settings.tellAsksUnsent) sendTellAsk(chat)
    }

    /**
     * A message of mine went in [chat]: Dana reads is told again, now naming it too ([sendTellAsk]), and It arrives'
     * watch is set ([sendArrivalWatch]: the server then waits for this one too).
     */
    private fun tellAfterSend(chat: String) {
        val talk = talkSettings()
        if (chat in talk.tellReads) tellAskSoon(chat)
        if (chat in talk.tellArrives) watchSoon(chat)
    }

    /**
     * [asker]'s "Tell me when" asks in [chat] ([TellAskContent]; one to one [chat] is [asker]): this phone answers with
     * the receipt and a wake-up for [asker] alone ([sendTellWake]), and shows nothing. It arrives: at once, for the
     * named messages this phone holds (everything queued before the ask came first), once their previews are here as
     * for any delivered receipt. Dana reads: the next read receipt that covers the newest of them ([answerTellWakes]),
     * kept until then; at once when they were read already. With Show I've read off for the chat nothing is kept and no
     * read receipt goes, as ever. Both off: forgotten.
     */
    private fun takeTellAsk(chat: String, asker: String, ask: TellAskContent) {
        val group = Group.idOf(chat) != null
        val held = TellWakes.held(ask.ids.takeLast(TellAskContent.MAX_IDS), store.messagesWith(chat), asker, group)
        val newest = held.lastOrNull()
        var keep: TellWake? = null
        var readNow: List<String> = emptyList()
        if (ask.reads && newest != null && sendsRead(chat)) {
            if (newest.read && !newest.readUntold) readNow = held.filter { it.read && !it.readUntold }.map { it.id } else keep = TellWake(newest.id, newest.at)
        }
        val wakes = settings.tellWakes
        val before = wakes[chat].orEmpty()
        val after = if (keep != null) before + (asker to keep) else before - asker
        if (after != before) settings.tellWakes = if (after.isEmpty()) wakes - chat else wakes + (chat to after)
        println("TalkTell: $asker asks in $chat (arrives ${ask.arrives}, reads ${ask.reads}), ${held.size} held here")
        // Read says arrived too: one receipt answers both.
        if (readNow.isNotEmpty()) answerTellAsk(chat, asker, read = true, readNow)
        else if (ask.arrives && held.isNotEmpty()) answerTellAsk(chat, asker, read = false, held.map { it.id })
    }

    /** Answers on their way ([answerTellAsk]), by chat, asker and whether read: the ids each will name. */
    private val tellAnswers = mutableMapOf<Triple<String, String, Boolean>, LinkedHashSet<String>>()

    /**
     * Answers [asker]'s ask in [chat] with a receipt ([read] or delivered) for [ids] and a wake-up ([sendTellWake]),
     * once this phone has taken everything queued for it: asks that waited for it together (each turn and each message
     * sent while one is on told it again) get one answer, so the asker is woken once. A delivered one waits for the
     * messages' previews, as any delivered receipt does.
     */
    private fun answerTellAsk(chat: String, asker: String, read: Boolean, ids: List<String>) {
        val key = Triple(chat, asker, read)
        tellAnswers[key]?.let { it += ids; return }
        tellAnswers[key] = LinkedHashSet(ids)
        scope.launch {
            kotlinx.coroutines.withTimeoutOrNull(TELL_ANSWER_WAIT_MS) { socket.state.first { it is SocketState.Live } }
            val all = tellAnswers.remove(key)?.toList() ?: return@launch
            if (!read) all.forEach { previewsHere(chat, it) }
            sendTellWake(chat, ReceiptContent(read = read, ids = all), asker)
        }
    }

    /**
     * Sends [receipt] to [chat] with a wake-up for [asker] alone: PUSH_MESSAGE with push_user, the kind that wakes a
     * dozing phone at once (high priority; `sync` may wait long in Doze), and honest, as their phone then notifies
     * ("Tell me when"). Everyone else's copy is queued with no push. True when the server took it.
     */
    private suspend fun sendTellWake(chat: String, receipt: ReceiptContent, asker: String): Boolean {
        val content = Content(receipt = receipt)
        return try {
            val group = Group.idOf(chat)
            if (group != null) groups.send(group, content, PushKind.MESSAGE, pushUser = asker) else sender.send(chat, content, pushKind = PushKind.MESSAGE, pushUser = asker)
            println("TalkTell: woke $asker in $chat (${if (receipt.read) "read" else "arrived"})")
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    /**
     * A read receipt naming [ids] went to [chat]: each kept ask it answers ([TellWakes.answers]) gets the same receipt
     * again with its wake-up ([sendTellWake]), and is forgotten. A second Send, so the first still wakes only this
     * user's own other phones (to take the notification down) and this one only the asker.
     */
    private suspend fun answerTellWakes(chat: String, ids: List<String>) {
        val kept = settings.tellWakes[chat] ?: return
        val group = Group.idOf(chat) != null
        for ((asker, wake) in kept) {
            if (!TellWakes.answers(wake, ids, asker, group, store::message)) continue
            if (sendTellWake(chat, ReceiptContent(read = true, ids = ids), asker)) forgetTellWake(chat, asker)
        }
    }

    private fun forgetTellWake(chat: String, asker: String) {
        val wakes = settings.tellWakes
        val left = wakes[chat].orEmpty() - asker
        settings.tellWakes = if (left.isEmpty()) wakes - chat else wakes + (chat to left)
    }

    /** Another phone of this user read [ids] in [chat] and woke whoever asked (it had the ask too): forgotten here. */
    private fun forgetTellWakes(chat: String, ids: List<String>) {
        val kept = settings.tellWakes[chat] ?: return
        val group = Group.idOf(chat) != null
        for ((asker, wake) in kept) if (TellWakes.answers(wake, ids, asker, group, store::message)) forgetTellWake(chat, asker)
    }

    /** A group's other members, for "Tell me when" (null: a one-to-one chat). */
    private fun tellMembers(chat: String): Collection<String>? = Group.idOf(chat)?.let { id ->
        val me = device()?.user
        store.group(id)?.readers?.map { it.user }.orEmpty().filter { it != me }
    }

    /**
     * The "Tell me when" asks that are due now ([TellWhen.dueAll]): each turns itself off, and is told (a soft buzz
     * where its chat is open and in view). Run after each publish: a receipt that came is in the store by then.
     */
    private fun checkTells(conversations: Map<String, List<TextMessage>>) {
        val talk = _state.value.talkSettings
        if (talk.tellArrives.isEmpty() && talk.tellReads.isEmpty()) return
        val fired = TellWhen.dueAll(talk.tellArrives, talk.tellReads, conversations, ::tellMembers)
        if (fired.isEmpty()) return
        val arrived = fired.filter { it.kind == TellKind.ARRIVES }.mapTo(HashSet()) { it.chat }
        val read = fired.filter { it.kind == TellKind.READS }.mapTo(HashSet()) { it.chat }
        val fresh = talkSettings()
        setTalkSettings(fresh.copy(tellArrives = fresh.tellArrives - arrived, tellReads = fresh.tellReads - read))
        // A group's first reader told: the other members' phones, which keep the ask too, forget it, so their reading
        // later wakes no one for nothing. (One to one the reader's phone forgot it as it woke this one.)
        for (chat in read) if (Group.idOf(chat) != null) tellAskSoon(chat)
        // Told by a receipt before the server's ARRIVED came: the server's watch is cancelled.
        for (chat in arrived) watchSoon(chat)
        tell(TellWhen.toTell(fired))
    }

    /** Tells each of [notices] (a soft buzz where its chat is open and in view). */
    private fun tell(notices: List<TellNotice>) {
        val front = _state.value.front
        for (notice in notices) {
            val inView = front.chatInFront == notice.chat || front.floatingChat == notice.chat
            println("TalkTell: ${notice.kind} in ${notice.chat}, ${notice.count} message(s)${if (inView) ", in view" else ""}")
            notifier?.told(notice.copy(inView = inView))
        }
    }

    /** Whether the message being sent now in [chat] goes with sound ([setSoundNext]), and used. */
    private fun takeSound(chat: String): Boolean {
        if (chat !in _state.value.soundNext) return false
        _state.update { it.copy(soundNext = it.soundNext - chat) }
        return true
    }

    private fun writeTones(change: (Map<String, ChatTone>) -> Map<String, ChatTone>) {
        val talk = talkSettings()
        val next = change(talk.tones)
        if (next != talk.tones) setTalkSettings(talk.copy(tones = next))
    }

    /**
     * The composer of [chat] answers message [id] now, or its item [item] ("" the whole message); null [id]: not any
     * more. A reply to a reply answers that one's message and item, so a sub-thread stays one level deep.
     */
    fun replyTo(chat: String, id: String?, item: String) {
        val ref = replyRef(chat, id, item)
        _state.update { it.copy(replying = if (ref == null) it.replying - chat else it.replying + (chat to ref)) }
        // A live draft going out now moves with it, into the thread or out of it.
        draftWanted[chat]?.let { draftWanted[chat] = it.copy(replyTo = ref) }
    }

    /** What [chat]'s composer answers, taken for the message being sent now. */
    private fun takeReplying(chat: String): ReplyRef? {
        val ref = _state.value.replying[chat] ?: return null
        _state.update { it.copy(replying = it.replying - chat) }
        // My own reply opens its folded sub-thread (a new reply of theirs doesn't).
        store.message(ref.id)?.takeIf { ref.item in it.repliesFolded }?.let { store.putMessage(it.copy(repliesFolded = it.repliesFolded - ref.item)) }
        return ref
    }

    /** Folds the sub-thread under message [id] (its item [item], "" the whole) to one line, or opens it (this phone only). */
    fun foldReplies(id: String, item: String, folded: Boolean) {
        val message = store.message(id) ?: return
        if ((item in message.repliesFolded) == folded) return
        store.putMessage(message.copy(repliesFolded = if (folded) message.repliesFolded + item else message.repliesFolded - item))
        publish()
    }

    /** Sends one kept text; answers it with its new status. */
    private suspend fun deliver(message: TextMessage): TextMessage {
        var sentMedia: MediaContent? = null
        if (message.clip != null) {
            talk.deliverVoice(message.id)
            val sent = store.message(message.id) ?: message
            if (sent.status != MessageStatus.PENDING && sent.status != MessageStatus.FAILED) tellAfterSend(sent.user)
            return sent
        }
        // What this phone has of the chat as the message is written ([WroteFrom]): taken at its first try, which is its
        // Send (a picture's caption written meanwhile was in view), and kept for the outbox's later tries.
        // When it was sent, on the server's clock ([ServerClock]): what its bubble shows here and on every phone, and
        // where it is filed until the server says when it got it ([AcceptedAt]).
        if (message.outgoing && message.seen == null) store.message(message.id)?.let { kept ->
            val sentAt = serverClock.serverNow()
            store.putMessage(kept.copy(seen = WroteFrom.seenIn(store.messagesWith(kept.user), kept.id), sentAt = sentAt, at = sentAt))
        }
        val accepted = AcceptedAt()
        val status = try {
            // Shared media: its previews go up first (again after a broken upload), then the message that names them.
            if (message.outgoing && message.media != null) uploadMedia(message)
            // Read again: pictures sent first may have had their caption written while they uploaded.
            val going = store.message(message.id) ?: message
            // A photo that joined it while the others went up follows by itself ([MediaSharing.tellJoined]).
            sentMedia = media.ready(going)
            val gift = if (going.faceGift == FaceGift.SENT && Group.idOf(message.user) == null) store.faceGift(message.user) else null
            val text = Content(text = TextContent(if (sentMedia !== going.media) com.chencohen.ptt.media.MediaSharing.fallback(sentMedia!!) else going.body, going.shownAt, going.id, face = going.face, tone = going.tone, seen = going.seen?.toContent(), voice = going.voice?.toContent(), sound = going.sound), location = going.location?.let { com.chencohen.ptt.location.LocationContent.of(it) }, media = sentMedia, replyTo = going.replyTo?.toContent(), faceGift = gift).let { if (going.secret) it.sealed() else it }
            val push = if (going.media?.quiet == true) PushKind.SYNC else PushKind.MESSAGE
            val group = Group.idOf(message.user)
            kotlinx.coroutines.withContext(accepted) { if (group != null) groups.send(group, text, push) else sender.send(message.user, text, pushKind = push) }
            MessageStatus.SENT
        } catch (e: CancellationException) {
            throw e
        } catch (e: com.chencohen.ptt.relay.SocketUnavailableException) {
            MessageStatus.PENDING
        } catch (e: GroupUnavailableException) {
            MessageStatus.FAILED
        } catch (e: com.chencohen.ptt.media.MissingPreviewException) {
            MessageStatus.FAILED
        } catch (e: SendStoppedException) {
            MessageStatus.FAILED
        } catch (e: BlobException) {
            // Refused for good (not allowed now, too big); otherwise (no network, the server down) tried again later.
            if (e.status in 400..499 && e.status != 408 && e.status != 409 && e.status != 429) MessageStatus.FAILED else MessageStatus.PENDING
        } catch (e: SendRefusedException) {
            if (e.status == com.chencohen.ptt.relay.SendStatus.NOT_MEMBER || e.toPairingError() != PairingError.UNREACHABLE) MessageStatus.FAILED else MessageStatus.PENDING
        } catch (e: Exception) {
            // Refused (blocked, unpaired), or no session can be made (their key changed): not tried again by itself.
            if (e.toPairingError() == PairingError.UNREACHABLE) MessageStatus.PENDING else MessageStatus.FAILED
        }
        // Deleted while it went (a send stopped by the delete): it stays deleted.
        if (store.message(message.id) == null) return message
        // A receipt may have come first.
        val now = store.message(message.id) ?: message
        // Filed where every phone files it: when the server got it (2026-12-07, hen: one order for everyone).
        val updated = now.copy(status = if (now.status.ordinal > status.ordinal && status != MessageStatus.FAILED) now.status else status, at = accepted.at.takeIf { it > 0 } ?: now.at)
        store.putMessage(updated)
        publish()
        // "Tell me when" is on in the chat: told again behind this message, naming it.
        if (status == MessageStatus.SENT) tellAfterSend(updated.user)
        if (status == MessageStatus.SENT) sentMedia?.let { media.went(updated, it) }
        // A location that changed while it went (sharper, live, over).
        if (status == MessageStatus.SENT && updated.location?.untold == true) location.catchUp(updated.id)
        // A film that ended while its message waited to go.
        if (status == MessageStatus.SENT && updated.media != null) films.tell(updated.id)
        // A face made for them went: its bytes needn't be kept for another try.
        if (status == MessageStatus.SENT && updated.faceGift == FaceGift.SENT) {
            store.putFaceGift(updated.user, null)
            // Its full-size faces follow, under the picture id their phone gives it (takeFaceGift).
            val full = store.faceGiftFull(updated.user)
            store.putFaceGiftFull(updated.user, emptyMap())
            if (full.isNotEmpty()) sendFullFaces(updated.user, "g" + updated.id.take(60), full)
        }
        // Quiet pictures whose caption was committed while they were going: the caption follows, and notifies.
        if (status == MessageStatus.SENT && sentMedia?.quiet == true && updated.media?.quiet == false) {
            sendCaption(updated.user, updated.id, updated.media.caption)
        }
        return updated
    }

    /**
     * My messages with media whose clips are being made and previews uploaded now, before the message goes (2026-12-06,
     * hen: "use notification so it will be processed in background, with stop button"). The connection stays open in
     * the back while there are any, and Android's sending notification shows them ([MediaSends]).
     */
    val mediaSends: StateFlow<Set<String>> = _mediaSends.asStateFlow()

    private val mediaSendJobs = mutableMapOf<String, Job>()
    private val stoppedSends = mutableSetOf<String>()

    /** [message]'s clips made and previews uploaded, as a job [stopMediaSends] can stop; then it fails, with Retry. */
    private suspend fun uploadMedia(message: TextMessage) = kotlinx.coroutines.coroutineScope {
        val job = launch { media.upload(message) }
        mediaSendJobs[message.id] = job
        _mediaSends.update { it + message.id }
        try {
            job.join()
        } finally {
            if (mediaSendJobs[message.id] === job) mediaSendJobs.remove(message.id)
            _mediaSends.update { it - message.id }
        }
        if (stoppedSends.remove(message.id) && job.isCancelled) throw SendStoppedException()
    }

    /**
     * Stops every send in [mediaSends] (the notification's Stop): its clips stop being made and its uploads stop, and
     * the message is failed, so its bubble offers Retry, which goes on from what is already on the server.
     */
    fun stopMediaSends() {
        for (id in mediaSendJobs.keys.toList()) stopMediaSend(id)
        scope.launch { films.stopLeft() }
    }

    private fun stopMediaSend(id: String) {
        val job = mediaSendJobs[id] ?: return
        stoppedSends += id
        media.stopSending(id)
        job.cancel()
    }

    /** Sends what waits in the outbox, oldest first; once connected. */
    suspend fun flushOutbox() {
        for (message in store.messages().filter { it.outgoing && it.status == MessageStatus.PENDING && !films.waits(it.id) }) {
            if (deliver(message).status == MessageStatus.PENDING) return
        }
    }

    /** Tries a text that failed again (the user's Retry). */
    suspend fun retry(id: String) {
        val message = store.message(id)?.takeIf { it.outgoing && it.status == MessageStatus.FAILED } ?: return
        // Dashed again while it goes (a video's clip is made again then, if a Stop left it unmade).
        val pending = message.copy(status = MessageStatus.PENDING)
        store.putMessage(pending)
        publish()
        deliver(pending)
    }

    /**
     * The floating chat shows [chat] and has revealed [ids] of its messages (FloatingReads); null: it shows none. While
     * it does, what reads that chat there reads only those (2026-12-10, hen: "mark only the revealed messages on screen
     * as read so that if there are many messages that opt out up of the window ... he know that he missed messages";
     * Fable's option A, docs/screens/notifications.md): sending, a push, live typing. The chat's own screen in front,
     * a notification's Mark as read, still read it all ([markAllRead]).
     */
    fun floatingRevealed(chat: String?, ids: Set<String>) {
        floatingSeen = chat?.let { it to ids }
    }

    private var floatingSeen: Pair<String, Set<String>>? = null

    /** What [markRead] in [chat] may read: null everything, else only these ids (the floating chat's revealed ones; none while it is covered by its map). */
    private fun readLimit(chat: String): Set<String>? = if (chat == coveredChat && openChat == chat && foreground) emptySet() else
        floatingSeen?.takeIf { it.first == chat && !(openChat == chat && foreground) }?.second

    /**
     * My push in [chat] from the floating bar's face reads it, as sending from the floating chat does (2026-12-10, hen:
     * Yaakov pushed from the bar and his face stayed up the chat): only what the floating chat revealed, so nothing
     * when it isn't open on that chat. The receipt goes on its own, so the push never waits for it.
     */
    fun pushedIn(chat: String) {
        scope.launch { markReadOnly(chat, floatingSeen?.takeIf { it.first == chat }?.second ?: emptySet()) }
    }

    /**
     * The conversation with [user] is read: its texts, or, while the floating chat shows it, only those it revealed
     * ([floatingRevealed]). A read receipt goes to them (and, as a copy, to this user's other phones, which take their
     * notifications down).
     */
    suspend fun markRead(user: String) {
        val limit = readLimit(user)
        if (limit == null) markAllRead(user) else markReadOnly(user, limit)
    }

    /** All of [user]'s chat is read (on screen, a notification's Mark as read), whatever the floating chat revealed. */
    suspend fun markAllRead(user: String) {
        // A push's words heard here ([TextMessage.readUntold]) are told read now too.
        // A private one still covered is seen, not read: no badge or notification, and nothing is told until it opens.
        val unread = store.messagesWith(user).filter { !it.outgoing && (!it.read || (it.readUntold && !staysCovered(it))) }
        if (unread.isEmpty()) return
        unread.forEach { store.putMessage(it.copy(read = true, readUntold = staysCovered(it))) }
        publish()
        notifier?.read(user)
        val told = unread.filter { !staysCovered(it) }
        if (told.isNotEmpty()) sendReceipt(user, read = true, told.map { it.id })
    }

    /**
     * Only [ids] of [user]'s chat are read: the receipt names them alone, so their faces on the writers' phones stop
     * there and what was skipped shows as not read yet (ReadMarks). Its notification stays while some are left unread.
     */
    suspend fun markReadOnly(user: String, ids: Set<String>) {
        val untold = store.messagesWith(user).filter { !it.outgoing && (!it.read || (it.readUntold && !staysCovered(it))) }
        val all = untold.filter { !it.read }
        val unread = untold.filter { it.id in ids }
        if (unread.isEmpty()) return
        unread.forEach { store.putMessage(it.copy(read = true, readUntold = staysCovered(it))) }
        publish()
        if (unread.count { !it.read } == all.size) notifier?.read(user)
        val told = unread.filter { !staysCovered(it) }
        if (told.isNotEmpty()) sendReceipt(user, read = true, told.map { it.id })
    }

    /**
     * A message of theirs is on this phone, in a group or one to one alike: read at once (the chat on screen), one read
     * receipt, which says received too (2026-12-06, hen: "read is also meant received"); else a received one. Only
     * [sendReceipt]'s delivery differs between a group and one to one.
     */
    private suspend fun sendArrived(chat: String, id: String, readNow: Boolean) =
        sendReceipt(chat, read = readNow && sendsRead(chat), listOf(id))

    /**
     * Whether this phone tells [chat] what it read: not with Show I've read off for it (2026-12-01, hen: the options
     * card; read here, nothing is told). Hiding one's presence doesn't hide reading (2026-12-05: the writer's phone used
     * to hide the circle of anyone whose presence it couldn't see, and a user who hides their own sees nobody's, so hen
     * saw no one's). The reader's phone decides; the writer's shows every receipt that comes.
     */
    private fun sendsRead(chat: String): Boolean =
        chat !in settings.hideReadChats && (settings.showReadNew || chat in settings.readKnown)

    /** Read receipts that couldn't go yet (not connected), by user; sent once connected. */
    private val pendingReads = mutableMapOf<String, MutableSet<String>>()

    /**
     * Delivered receipts that couldn't go yet, by user; sent once connected (2026-12-05: a phone woken by a push often
     * closed before its receipt went, and the writer's dashed circle stayed a few messages up).
     */
    private val pendingDelivered = mutableMapOf<String, MutableSet<String>>()

    /**
     * Waits until message [id]'s previews are on this phone, if it shares media: its pictures fetched now, its videos
     * now too when [chat] has Download videos at once, else when the chat is opened and shows them.
     */
    private suspend fun previewsHere(chat: String, id: String) {
        if (store.message(id)?.media == null) return
        media.fetchPreviews(id, videos = talkSettings().videosAtOnceIn(chat))
        media.allPreviews(id)
    }

    /**
     * Sends a receipt to [user] (a contact or a group's chat), the same for both. It wakes no one but this user's own
     * other phones, and those only for a read one, so they take its notification down (2026-12-06, hen: "why the phone
     * need to wake up for this?"); the others pick it up when they next connect, at the server's time. Not connected:
     * it waits for the connection.
     */
    private suspend fun sendReceipt(user: String, read: Boolean, ids: List<String>) {
        if (read && !sendsRead(user)) return
        val content = Content(receipt = ReceiptContent(read, ids))
        val me = device()?.user
        val push = if (read && me != null) PushKind.SYNC else PushKind.NONE
        val wake = if (push == PushKind.SYNC) me.orEmpty() else ""
        try {
            val group = Group.idOf(user)
            if (group != null) groups.send(group, content, push, pushUser = wake) else sender.send(user, content, pushKind = push, pushUser = wake)
            ReceiptTrace.log { "sent ${if (read) "read" else "delivered"} to $user: ${ReceiptTrace.ids(ids)}" }
            // Someone asked to be told when this is read ("Tell me when"): it goes again, waking them.
            if (read) answerTellWakes(user, ids)
        } catch (e: CancellationException) {
            throw e
        } catch (e: com.chencohen.ptt.relay.SocketUnavailableException) {
            // It waits for the connection (a notification's Mark as read, a phone woken by a push that closed again).
            (if (read) pendingReads else pendingDelivered).getOrPut(user) { mutableSetOf() } += ids
            ReceiptTrace.log { "${if (read) "read" else "delivered"} to $user waits for the connection: ${ReceiptTrace.ids(ids)}" }
        } catch (_: Exception) {
            ReceiptTrace.log { "${if (read) "read" else "delivered"} to $user refused: ${ReceiptTrace.ids(ids)}" }
            // Refused: they see "sent" instead of "delivered" or "read".
        }
    }

    private suspend fun sendPendingReads() {
        val delivered = pendingDelivered.toMap()
        pendingDelivered.clear()
        val waiting = pendingReads.toMap()
        pendingReads.clear()
        // A read one says delivered too: only what wasn't read since goes as delivered.
        delivered.forEach { (user, ids) -> (ids - waiting[user].orEmpty()).takeIf { it.isNotEmpty() }?.let { sendReceipt(user, read = false, it.toList()) } }
        waiting.forEach { (user, ids) -> sendReceipt(user, read = true, ids.toList()) }
    }

    /** This user is typing to [user] (or stopped): sent with no wake-up, and only when connected. */
    private var hereChat: String? = null
    /** What each of the Talk screen and the bubble shows ([setHere]); on Messaging's thread only, as all of [setHere]. */
    private val hereFrom = mutableMapOf<String, String>()
    private var hereJob: kotlinx.coroutines.Job? = null

    /**
     * This phone's Talk screen or reply bubble for [chat] is open (null: closed): the other user is told, end to end,
     * again every 20 s while it stays open, so their phone can offer a quick video call (2026-11-22, hen). One-to-one
     * chats only.
     */
    fun setHere(chat: String?, from: String = HERE_SCREEN) {
        // A Talk screen and the bubble each say what they show; the screen wins while both do.
        if (chat == null) hereFrom.remove(from) else hereFrom[from] = chat
        publishFront()
        // The Talk tab's chosen chat (2026-11-27): its room is the one on screen, as a chat's is (joined, as media when
        // the app is in front, the microphone ready), unless a chat itself is open.
        if (from == HERE_SCREEN && openChat == null && (LIVE_TALK_AUDIO || LIVE_TALK_VIDEO)) live.show(chatJoined())
        val target = (hereFrom[HERE_SCREEN] ?: hereFrom[HERE_BUBBLE])?.takeIf { Group.idOf(it) == null }
        if (target == hereChat) return
        val old = hereChat
        hereChat = target
        hereJob?.cancel()
        if (old != null) scope.launch { sendHere(old, false) }
        if (target != null) {
            hereJob = scope.launch {
                while (true) {
                    sendHere(target, true)
                    kotlinx.coroutines.delay(HERE_EVERY)
                }
            }
        }
    }

    private suspend fun sendHere(user: String, open: Boolean) {
        if (socket.state.value !is SocketState.Live) return
        val contact = store.contact(user)?.takeIf { it.paired && !it.blocked } ?: return
        try {
            sender.send(contact.user, Content(here = HereContent(open)), pushKind = PushKind.NONE)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    suspend fun sendTyping(user: String, typing: Boolean) {
        // Writing to them means what they wrote was read (2026-11-24, hen): the receipt goes first, so their read
        // circle moves to the end before "typing…" or the draft shows.
        if (typing) markRead(user)
        tellTyping(user, typing)
    }

    /** One "typing" (or its end) to [user]; nothing is read by it. */
    private suspend fun tellTyping(user: String, typing: Boolean) {
        if (socket.state.value !is SocketState.Live) return
        Group.idOf(user)?.let { id ->
            try {
                groups.send(id, Content(typing = TypingContent(typing)), PushKind.NONE)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            return
        }
        val contact = store.contact(user)?.takeIf { it.paired && !it.blocked } ?: return
        try {
            sender.send(contact.user, Content(typing = TypingContent(typing)), pushKind = PushKind.NONE)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    /** A writing box with words in it and the focus: whose it is ([WRITES_APP], [WRITES_WINDOW]) and what keeps it told. */
    private class Writing(val from: String, val job: Job) {
        /** Half a minute without a change ([WRITE_IDLE]): they were told it ended, and the next change starts it again. */
        var idle = false
    }

    /** What was being written as the app went to the back; [typing]: its box had told "typing" ([typing] below). */
    private class LeftWriting(val typing: Boolean, val words: LiveText?)

    private val writing = HashMap<String, Writing>()
    /** When what is written to each chat last changed (its caret too), or its box was come to. */
    private val wroteAt = HashMap<String, Long>()
    private val writingLeft = HashMap<String, LeftWriting>()

    /**
     * The writing box to [user] has words and the focus ([on]), or no longer (2026-12-23, hen: "the live typing bubble
     * should stay as long as the textbox is focused and have some text"; a pause of 6 s used to end it, and the draft's
     * next keep-alive brought it back). While it is on they are told again every [KEEP_WRITING], by the live draft where
     * one goes, until nothing was written for [WRITE_IDLE] (hen the same day: "or 30 seconds");
     * the next letter starts it again. The app going to the back ends it there and coming back starts it again.
     *
     * [from]: whose box it is. As the floating chat grows into the app's chat both have a box for a moment, and the one
     * leaving doesn't end what the other has taken over.
     */
    suspend fun typing(user: String, on: Boolean, from: String = WRITES_APP) {
        if (!on) {
            if (writing[user]?.from.let { it != null && it != from }) return
            endWriting(user)
            tellTyping(user, false)
            return
        }
        keepWriting(user, from)
        sendTyping(user, true)
    }

    private fun keepWriting(user: String, from: String) {
        writingLeft.remove(user)
        writing.remove(user)?.job?.cancel()
        wroteAt[user] = now()
        writing[user] = Writing(from, scope.launch {
            while (true) {
                delay((wroteAt.getValue(user) + WRITE_IDLE - now()).coerceIn(1, KEEP_WRITING))
                if (now() - wroteAt.getValue(user) >= WRITE_IDLE) {
                    writing[user]?.idle = true
                    draftWanted.remove(user)
                    draftAgain += user
                    tellTyping(user, false)
                    return@launch
                }
                // A live draft says it itself.
                if (draftWanted[user]?.text.isNullOrEmpty()) tellTyping(user, true)
            }
        })
    }

    /** Nothing more is told of what is written to [user]. */
    private fun endWriting(user: String) {
        writingLeft.remove(user)
        writing.remove(user)?.job?.cancel()
        draftWanted.remove(user)
        draftAgain += user
    }

    /** The app goes to the back: what is written in its chats stops showing there, kept for [resumeWriting]. The chats to tell. */
    private fun leaveWriting(): Set<String> {
        val chats = (writing.keys + draftWanted.filterValues { it.text.isNotEmpty() }.keys).filter { writing[it]?.from != WRITES_WINDOW && writing[it]?.idle != true }.toSet()
        for (chat in chats) {
            val left = LeftWriting(writing[chat] != null, draftWanted[chat])
            endWriting(chat)
            writingLeft[chat] = left
        }
        return chats
    }

    /** The app is in front again: what was being written shows again (its box kept its focus). It reads nothing by itself. */
    private fun resumeWriting() {
        val left = writingLeft.toMap()
        writingLeft.clear()
        for ((chat, was) in left) {
            if (was.typing) {
                keepWriting(chat, WRITES_APP)
                scope.launch { tellTyping(chat, true) }
            }
            was.words?.takeIf { it.text.isNotEmpty() }?.let { draft(chat, it.text, it.start, it.end, reads = false) }
        }
    }

    /**
     * Their typing (and live draft) under [key] (a contact, or "group/author"): it lasts only while fresh signals come.
     * "typing…" goes [TYPING_FOR] after the last one, the draft [Draft.FRESH_MS] after its last word, here in the state
     * itself (2026-11-30, hen: Sharon showed as typing while asleep: the chat screen's clock stopped when "typing…"
     * ended, before the draft's freshness ran out, so her last draft stayed for good). Never kept on the phone.
     */
    /** Their draft (its caret too) unchanged for [STALE_DRAFT_MS]: its keep-alives no longer keep it (or "typing…") showing. */
    private val staleDrafts = HashSet<String>()
    private val staleTimers = HashMap<String, Job>()
    /** The last words and caret heard from each writer (shown or faded): what "the same words again" is measured against. */
    private val lastWords = HashMap<String, String>()

    /** Tests: their typing signal for [key] as if it came. */
    internal fun takeTypingForTest(key: String, typing: TypingContent) = takeTyping(key, typing)

    private fun takeTyping(key: String, typing: TypingContent) {
        // A phone that left words in the line (asleep, the app in the back) went on saying them every few seconds,
        // and showed as typing for good (2026-11-30, hen: "Sharon typing" while asleep). Their keep-alives of the same
        // words stop counting after [STALE_DRAFT_MS]: the draft and "typing…" go then (2026-12-23, hen: "there could be
        // events of lost communication that will keep the livetype forever"). Older apps
        // keep sending them, so this is decided here, on the phone that shows it.
        val words = typing.draft
        val said = "${typing.selStart}/${typing.selEnd}/$words"
        val before = lastWords[key]
        if (typing.typing && words != null && words.isNotEmpty() && said == before && key in staleDrafts) return
        // It ended: the same words written again later are news.
        if (!typing.typing) {
            lastWords.remove(key)
            staleDrafts.remove(key)
            staleTimers.remove(key)?.cancel()
        }
        if (words != null) {
            if (words.isEmpty() || !typing.typing) lastWords.remove(key) else lastWords[key] = said
        }
        if (words != null && said != before) {
            staleDrafts.remove(key)
            staleTimers.remove(key)?.cancel()
            if (typing.typing && !words.isNullOrEmpty()) {
                staleTimers[key] = scope.launch {
                    delay(STALE_DRAFT_MS)
                    staleDrafts += key
                    _state.update { it.copy(typing = it.typing - key, drafts = it.drafts - key) }
                }
            }
        }
        _state.update { it.copy(typing = if (typing.typing) it.typing + (key to now() + TYPING_FOR) else it.typing - key, drafts = withDraft(it.drafts, key, typing.typing, typing.draft, typing.selStart, typing.selEnd, typing.replyTo?.toRef(), if (typing.voice) typing.voiceMs else -1L)) }
        if (!typing.typing) return
        val until = _state.value.typing[key]
        scope.launch {
            delay(TYPING_FOR)
            // Unless a newer signal came meanwhile (a new end time).
            _state.update { st -> if (st.typing[key] == until) st.copy(typing = st.typing - key) else st }
        }
        val draftAt = _state.value.drafts[key]?.at ?: return
        scope.launch {
            delay(Draft.FRESH_MS)
            _state.update { st -> if (st.drafts[key]?.at == draftAt) st.copy(drafts = st.drafts - key) else st }
        }
    }

    /** [user] went offline: their typing and live drafts go at once, in every chat. */
    private fun forgetTyping(user: String) {
        fun theirs(key: String) = key == user || key.endsWith("/$user")
        val st = _state.value
        if (st.typing.keys.none(::theirs) && st.drafts.keys.none(::theirs)) return
        _state.update { it.copy(typing = it.typing.filterKeys { k -> !theirs(k) }, drafts = it.drafts.filterKeys { k -> !theirs(k) }) }
    }

    private fun withDraft(drafts: Map<String, Draft>, key: String, typing: Boolean, draft: String?, selStart: Int = -1, selEnd: Int = -1, replyTo: ReplyRef? = null, voiceMs: Long = -1): Map<String, Draft> = when {
        !typing || draft?.isEmpty() == true -> drafts - key
        draft != null -> drafts + (key to Draft(draft.take(4_000), now(), selStart, selEnd, replyTo, voiceMs))
        else -> drafts
    }

    private val draftWanted = HashMap<String, LiveText>()
    /** Whom my live draft shows to now (words sent, not yet taken away by an empty one). */
    private val draftShownThere = HashSet<String>()
    private val draftSending = HashSet<String>()
    /** Whose draft ended there: the same words written again are news (a box left and come back to). */
    private val draftAgain = HashSet<String>()
    /** When my push's words last went to each chat: what I had typed there isn't said over them. */
    private val voiceDraftAt = HashMap<String, Long>()

    /**
     * Live typing (when on): [text] is what is in the line to [user] now. Sent end to end, live only (an ephemeral
     * Send: never stored, never pushed), at most every [DRAFT_EVERY] with the latest text; again every [KEEP_WRITING]
     * while it stays, so it doesn't fade on the other phone, until the box is emptied, sent or left ([draftDone],
     * [typing]), nothing is written for [WRITE_IDLE], or the app goes to the back. [reads]: writing to them reads what they wrote.
     */
    fun draft(user: String, text: String, selStart: Int = -1, selEnd: Int = -1, reads: Boolean = true) {
        if (text.isNotEmpty()) {
            wroteAt[user] = now()
            // Written again after half a minute of nothing.
            writing[user]?.takeIf { it.idle }?.let {
                keepWriting(user, it.from)
                scope.launch { tellTyping(user, true) }
            }
        }
        if (!talkSettings().liveTypingTo(user)) return
        // What will be private never shows there as it is written.
        @Suppress("NAME_SHADOWING") val text = if (sendsPrivately(user)) "" else text
        // An empty draft is mine only (2026-12-21, hen: "when draft is empty the other members will not see live
        // typing"): nothing goes for it, unless words of mine show there now, which it takes away.
        if (text.isEmpty() && user !in draftShownThere && draftWanted[user] == null) return
        // A battery being saved (2026-11-30, hen: "both stop livetype when she low on battery"): theirs, or mine.
        if (savesBattery(user) || savesOwn(user)) return
        // What the composer answers goes with it, so a reply being written shows in its thread over there.
        draftWanted[user] = LiveText(text, selStart, selEnd, _state.value.replying[user])
        if (!draftSending.add(user)) return
        scope.launch {
            var sent: LiveText? = null
            var sentAt = 0L
            // Read before the draft shows (as for typing).
            if (reads && text.isNotEmpty()) markRead(user)
            try {
                while (true) {
                    val want = draftWanted[user] ?: break
                    val again = draftAgain.remove(user)
                    val changed = again || want != sent
                    val keepAlive = !changed && want.text.isNotEmpty() && now() - sentAt >= KEEP_WRITING &&
                        now() - (wroteAt[user] ?: 0L) < WRITE_IDLE &&
                        now() - (voiceDraftAt[user] ?: Long.MIN_VALUE / 2) >= KEEP_WRITING
                    if (changed || keepAlive) {
                        sendDraft(user, want)
                        if (want.text.isEmpty()) draftShownThere -= user else draftShownThere += user
                        sent = want
                        sentAt = now()
                    }
                    if (want.text.isEmpty()) break
                    kotlinx.coroutines.delay(DRAFT_EVERY)
                    if (draftWanted[user] == sent && now() - sentAt < KEEP_WRITING) {
                        // Nothing new: wait for a change (or the keep-alive).
                        kotlinx.coroutines.delay(DRAFT_EVERY)
                    }
                }
            } finally {
                draftSending.remove(user)
                draftWanted.remove(user)
            }
        }
    }

    /**
     * The words of my push in [chat] so far (2026-12-10, hen: "when I push voice i will send the text, it will look
     * resemble to live typing but with indication that this is voice"): sent as a live draft marked as voice ([voiceMs]:
     * how long the push has gone on), where Live typing goes to [chat]; "" ends it. Ephemeral, as typing's drafts.
     */
    suspend fun sendVoiceDraft(chat: String, text: String, voiceMs: Long) {
        if (!talkSettings().liveTypingTo(chat)) return
        if (savesBattery(chat) || savesOwn(chat)) return
        if (socket.state.value !is SocketState.Live) return
        val content = Content(typing = TypingContent(typing = text.isNotEmpty(), draft = text, voice = true, voiceMs = voiceMs))
        voiceDraftAt[chat] = now()
        try {
            Group.idOf(chat)?.let { id ->
                groups.send(id, content, PushKind.NONE, ephemeral = true)
                return
            }
            val contact = store.contact(chat)?.takeIf { it.paired && !it.blocked } ?: return
            sender.send(contact.user, content, pushKind = PushKind.NONE, ephemeral = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    /**
     * My push [clip] in [chat] ended, held, and these are its [words] (2026-12-10, hen: "when i release the push button
     * the message will commit"): a text of mine with the push's voice on its chip ([TextMessage.voice]), sent as any
     * text (its live draft lands in it over there). Said while a film is live here, it is a comment on the film, as what is
     * written on it is: who films has it on the camera's screen, and no notification comes for it.
     */
    suspend fun sendVoiceText(chat: String, words: String, clip: String, durationMs: Long): TextMessage {
        val film = com.chencohen.ptt.media.live.LiveComments.filmed(store.messagesWith(chat), now() - durationMs)?.let { replyRef(chat, it.id, it.item) }
        val message = TextMessage(newId(), chat, outgoing = true, body = words, at = now(), status = MessageStatus.PENDING, replyTo = film, tone = takeTone(chat), voice = VoiceRef(clip, durationMs))
        store.putMessage(message)
        publish()
        return deliver(message)
    }

    /** Every contact and group chat this phone has now. */
    private fun knownChats(): Set<String> = (store.contacts().map { it.user } + store.groups().map { it.chat }).toSet()

    /** The line to [user] was sent or left: no more drafts, and no more "typing" ([from] as [typing]'s). */
    fun draftDone(user: String, from: String = WRITES_APP) {
        if (writing[user]?.from.let { it != null && it != from }) return
        endWriting(user)
    }

    private suspend fun sendDraft(user: String, live: LiveText) {
        if (socket.state.value !is SocketState.Live) return
        val text = live.text
        val content = Content(typing = TypingContent(typing = text.isNotEmpty(), draft = text, selStart = live.start, selEnd = live.end, replyTo = live.replyTo?.toContent()))
        try {
            Group.idOf(user)?.let { id ->
                groups.send(id, content, PushKind.NONE, ephemeral = true)
                return
            }
            val contact = store.contact(user)?.takeIf { it.paired && !it.blocked } ?: return
            sender.send(contact.user, content, pushKind = PushKind.NONE, ephemeral = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    /**
     * Edits this user's own text [id] to [body] (2026-11-24, hen): here at once ("edited"), then end to end to the chat
     * (its people and this user's other phones), kept and pushed silently like a text. Texts, and the words of my voice
     * pushes and voice messages ([editWords]); no call.
     */
    suspend fun editText(id: String, body: String): Boolean {
        store.message(id)?.takeIf { it.outgoing && it.clip != null }?.let { return editWords(it, body) }
        val message = store.message(id)?.takeIf { it.outgoing && it.clip == null && it.call == null && it.location == null } ?: return false
        // Pictures' caption (2026-11-28, hen: double tap to edit): it may be emptied; one not sent yet is committed.
        val media = message.media
        if (media?.quiet == true) return commitCaption(id, body)
        val text = body.trim().take(if (media != null) com.chencohen.ptt.media.MediaSharing.MAX_CAPTION else 4_000)
        if ((text.isEmpty() && media == null) || text == (media?.caption ?: message.body)) {
            editLive(id, null)
            return false
        }
        val at = now()
        if (media != null) {
            val shared = media.copy(caption = text)
            store.putMessage(message.copy(media = shared, body = com.chencohen.ptt.media.MediaSharing.fallback(shared), editedAt = at))
        } else store.putMessage(message.copy(body = text, editedAt = at))
        publish()
        editWanted.remove(id)
        val content = Content(edit = EditContent(id, text, at, EditContent.FINAL))
        try {
            val group = Group.idOf(message.user)
            if (group != null) groups.send(group, content, PushKind.SYNC) else sender.send(message.user, content, pushKind = PushKind.SYNC)
            println("TalkEdit: edit of $id sent")
            // And the live view's end (2026-11-24, hen: "Editing…" stayed on their phone after the edit).
            sendEdit(message.user, EditContent(id, editedAt = at, stage = EditContent.CANCEL))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("TalkEdit: edit of $id not sent: $e")
            return false
        }
        return true
    }

    /**
     * Deletes this user's own message [id] for everyone (2026-11-24, hen): gone here, then end to end to the chat (its
     * people and this user's other phones), kept and pushed silently like a text.
     *
     * The others are told at once (2026-11-28, hen: "delete them from other peer instantly, don't wait 5 seconds"),
     * while what this phone and the server keep of it (its clip's file, its pictures' previews and original) waits
     * [UNDO_MS] for [undoDelete], which puts it back for everyone. A clip or a call can't be put back on the others'
     * phones (they drop its audio), so its delete is sent only once the Undo has passed.
     */
    suspend fun deleteMessage(id: String): Boolean {
        val message = store.message(id)?.takeIf { it.outgoing && !it.deleted } ?: return false
        editWanted.remove(id)
        location.gone(id)
        store.removeMessage(message)
        publish()
        // Still being made ready and uploaded (2026-12-06, hen: "if i cancel the message after everything is
        // uploaded, will it get removed from server?"): its send stops, so it never goes; what went up is removed below.
        stopMediaSend(id)
        val tellLater = message.clip != null || message.call != null
        wait(message) {
            if (message.location != null) store.paths.remove(id)
            if (message.clip != null) talk.forgetClip(id)
            // A push the server kept for someone away: taken off it too, so a phone that comes online later never gets it.
            message.clip?.keptBlobs?.forEach { blob -> deleteTalkBuffer(blob) }
            // Shared pictures deleted for everyone: no one has them any more (2026-11-28, hen): their previews and
            // original go from the server, and the others' phones drop what they kept.
            if (message.media != null) media.revoke(message)
            if (tellLater) tellDeleted(message)
        }
        return tellLater || tellDeleted(message)
    }

    /** Deletes the server's copy of my push [blob]; NOT_FOUND (read to its end, expired) counts as done; tried twice. */
    private suspend fun deleteTalkBuffer(blob: String) {
        repeat(2) {
            try {
                api.deleteTalkBuffer(blob)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.code == "NOT_FOUND") return
            } catch (_: Exception) {
            }
            delay(2000)
        }
    }

    private suspend fun tellDeleted(message: TextMessage): Boolean {
        val content = Content(delete = DeleteContent(message.id))
        try {
            Group.idOf(message.user)?.let { group -> groups.send(group, content, PushKind.SYNC) } ?: sender.send(message.user, content, pushKind = PushKind.SYNC)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
        return true
    }

    /** Deleted moments ago (for everyone, or for me), kept for their Undo, with what waits for it to pass. */
    private class Undoable(val message: TextMessage, val job: Job, val finish: suspend () -> Unit)

    private val undoable = HashMap<String, Undoable>()

    /** [finish] runs once the Undo's [UNDO_MS] have passed, or at once on [deleteNow]; [undoDelete] drops it. */
    private fun wait(message: TextMessage, finish: suspend () -> Unit) {
        undoable.remove(message.id)?.job?.cancel()
        val job = scope.launch {
            delay(UNDO_MS)
            if (undoable[message.id]?.message === message) undoable.remove(message.id)
            finish()
        }
        undoable[message.id] = Undoable(message, job, finish)
    }

    /**
     * Ends the Undo of [ids] now (2026-11-28, hen: "add button delete now instead waiting 5 seconds"): what waited for
     * it (files, the server's copies, a clip's delete) goes at once.
     */
    suspend fun deleteNow(ids: List<String>) {
        for (id in ids) {
            val waiting = undoable.remove(id) ?: continue
            waiting.job.cancel()
            forMe.remove(id)
            waiting.finish()
        }
    }

    /** Deletes [ids] for everyone: only this user's own (each as [deleteMessage]); how many went. */
    suspend fun deleteMessages(ids: List<String>): Int = ids.count { deleteMessage(it) }

    /** Deletes [ids] from this phone only (2026-11-24, hen: "Delete for me"): anyone's, nothing is sent. Undoable as [deleteMessage]. */
    fun deleteForMe(ids: List<String>): Int {
        var gone = 0
        for (id in ids) {
            val message = store.message(id) ?: continue
            editWanted.remove(id)
            location.goneForMe(id)
            store.removeMessage(message)
            // Mine, still being made ready to send: it never goes (no one else has it, so "for me" is for everyone).
            stopMediaSend(id)
            val unsent = message.outgoing && (message.status == MessageStatus.PENDING || message.status == MessageStatus.FAILED)
            wait(message) {
                if (message.location != null) store.paths.remove(id)
                if (message.clip != null) talk.forgetClip(id)
                // What it uploaded before it went is removed from the server too.
                if (unsent && message.media != null) media.revoke(message)
            }
            forMe += id
            gone++
        }
        if (gone > 0) publish()
        return gone
    }

    /** Of [undoable], those deleted for me only: nothing was sent, nothing to send back. */
    private val forMe = HashSet<String>()

    /**
     * Puts back messages [ids] deleted within the last [UNDO_MS] (2026-11-28, hen: "allow to undo deleted image or
     * message in 5 seconds grace"): here, and, deleted for everyone, on the others' phones too (RestoreContent), which
     * fetch its pictures again from the server, which still has them.
     */
    suspend fun undoDelete(ids: List<String>): Int {
        var back = 0
        for (id in ids) {
            val waiting = undoable.remove(id) ?: continue
            waiting.job.cancel()
            // A live location comes back over: its phone let it go when it was deleted.
            val message = waiting.message.let { m -> m.copy(location = m.location?.ended(serverClock.serverNow())) }
            // Never went (deleted while it was sending, or failed): back as failed, for Retry; nobody has it to restore.
            if (message.outgoing && (message.status == MessageStatus.PENDING || message.status == MessageStatus.FAILED)) {
                store.putMessage(message.copy(status = MessageStatus.FAILED))
                forMe.remove(id)
                back++
                continue
            }
            store.putMessage(message)
            back++
            if (forMe.remove(id) || message.clip != null || message.call != null) continue
            sendRestore(message)
        }
        if (back > 0) publish()
        return back
    }

    /** [message] (mine) as it is now, to its chat: the others put it back (RestoreContent). */
    internal suspend fun sendRestore(message: TextMessage) {
        val content = Content(restore = RestoreContent(message.id, message.body, message.at, message.editedAt ?: 0L, media.ready(message), message.face, message.secret, message.location?.let { com.chencohen.ptt.location.LocationContent.of(it) })).let { if (message.secret) it.sealed() else it }
        try {
            Group.idOf(message.user)?.let { group -> groups.send(group, content, PushKind.SYNC) } ?: sender.send(message.user, content, pushKind = PushKind.SYNC)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("TalkDelete: restore of ${message.id} not sent: $e")
        }
        // A photo that joined it just before it was deleted.
        scope.launch { media.tellJoined(message.id) }
    }

    /**
     * A message [author] (in [chat]) deleted, or took an item out of, and put back: as it is now, here too. Only theirs
     * ([mine]: this user's own, from another phone), and only one that is gone or a mark of a delete, or has pictures.
     */
    private fun takeRestore(chat: String, author: String?, mine: Boolean, device: Int, restore: RestoreContent) {
        if (!validId(restore.id)) return
        val found = store.message(restore.id)
        if (found != null && (found.user != chat || found.outgoing != mine || (author != null && !mine && found.author != author))) return
        if (found != null && !found.deleted && found.media == null) return
        if (found != null && (found.clip != null || found.call != null)) return
        val shared = media.accept(restore.media, device)
        if (shared == null && restore.body.isBlank()) return
        val base = found ?: TextMessage(
            restore.id, chat, outgoing = mine, body = "", at = restore.at, read = true,
            status = if (mine) MessageStatus.SENT else MessageStatus.DELIVERED, author = if (mine) null else author,
        )
        store.putMessage(base.copy(body = restore.body.take(4_000), media = shared, deleted = false, face = restore.face, location = restore.location?.toShared(), editedAt = restore.editedAt.takeIf { it > 0 }, secret = restore.secret || base.secret))
        publish()
        println("TalkDelete: ${restore.id} put back in $chat")
        if (shared != null) scope.launch { runCatching { media.fetchPreviews(restore.id, videos = false) } }
    }

    /** A delete from [author] in [chat] (as [takeEdit]): this user's own on another phone goes; theirs leaves a mark. */
    private fun takeDelete(chat: String, author: String?, mine: Boolean, delete: DeleteContent) {
        val message = store.message(delete.id)?.takeIf {
            it.user == chat && it.outgoing == mine && !it.deleted && (author == null || mine || it.author == author)
        } ?: return
        if (message.clip != null) talk.forgetClip(message.id)
        // Shared pictures deleted by their sender: this phone no longer has them (2026-11-28, hen).
        if (message.media != null) media.forgetTaken(message)
        location.gone(message.id)
        store.paths.remove(message.id)
        // Pictures taken back before their caption leave no mark: they were never announced.
        if (mine || message.media?.quiet == true) store.removeMessage(message) else store.putMessage(message.copy(body = "", clip = null, media = null, location = null, deleted = true, editedAt = null))
        _state.update { it.copy(liveEdits = it.liveEdits - delete.id) }
        publish()
        if (!mine && message.filmedNow) filmOver(chat)
    }

    private fun filmOver(chat: String) {
        val group = Group.idOf(chat)?.let { store.group(it) ?: return }
        val contact = if (group == null) store.contact(chat) ?: return else null
        notifier?.filmOver(contact, group, unreadShown(chat).filter { !it.deleted })
    }

    private val editWanted = HashMap<String, LiveText?>()
    private val editSending = HashSet<String>()

    /**
     * Editing [id] live: [text] as it stands now, null when the edit ended unchanged (cancel). Live only, as live
     * typing: the letters go when Live typing is on for the chat, else only that it is being edited.
     */
    /**
     * The words of my own voice push or voice message [message], corrected to [body] (2026-12-11, hen: "i want to be
     * able to edit voice messages transcribes that i sent"): here at once ("edited"; the words' timing goes, as it was
     * the old words'), then end to end to the chat, where they replace the words that phone wrote out for itself. Not
     * a video, nor a clip with no words yet; not emptied.
     */
    private suspend fun editWords(message: TextMessage, body: String): Boolean {
        val clip = message.clip ?: return false
        if (clip.video || clip.text == null || message.deleted) return false
        val text = body.trim().take(4_000)
        if (text.isEmpty() || text == clip.text) return false
        val at = now()
        store.putMessage(message.copy(clip = clip.copy(text = text, textStarts = emptyList()), editedAt = at))
        publish()
        val content = Content(edit = EditContent(message.id, text, at, EditContent.FINAL, words = true))
        try {
            val group = Group.idOf(message.user)
            if (group != null) groups.send(group, content, PushKind.SYNC) else sender.send(message.user, content, pushKind = PushKind.SYNC)
            println("TalkEdit: words of ${message.id} sent")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("TalkEdit: words of ${message.id} not sent: $e")
            return false
        }
        return true
    }

    fun editLive(id: String, text: String?, selStart: Int = -1, selEnd: Int = -1) {
        // A voice bubble's words go only when saved ([editWords]): nothing live.
        val message = store.message(id)?.takeIf { it.outgoing && it.clip == null && it.call == null && it.location == null } ?: return
        if (text == null) {
            editWanted.remove(id)
            scope.launch { sendEdit(message.user, EditContent(id, editedAt = now(), stage = EditContent.CANCEL)) }
            return
        }
        if (id in captionsOpen) captionWords[id] = text
        val shown = talkSettings().liveTypingTo(message.user) && !message.secret
        // The caret goes with the letters only (Live typing on).
        editWanted[id] = if (shown) LiveText(text, selStart, selEnd) else LiveText("")
        if (!editSending.add(id)) return
        scope.launch {
            var sent: LiveText? = null
            var sentAt = 0L
            try {
                while (true) {
                    val want = editWanted[id] ?: break
                    if (want != sent || now() - sentAt > DRAFT_FOR / 2) {
                        // Stamped with when it was written: one that arrives after the saved edit is too old to show.
                        sendEdit(message.user, EditContent(id, want.text, now(), stage = EditContent.LIVE, hidden = !shown, selStart = want.start, selEnd = want.end))
                        sent = want
                        sentAt = now()
                    }
                    kotlinx.coroutines.delay(DRAFT_EVERY)
                    if (editWanted[id] == sent && now() - sentAt < DRAFT_FOR / 2) kotlinx.coroutines.delay(DRAFT_EVERY)
                }
            } finally {
                editSending.remove(id)
            }
        }
    }

    private suspend fun sendEdit(user: String, edit: EditContent) {
        if (socket.state.value !is SocketState.Live) {
            println("TalkEdit: live edit of ${edit.id} not sent: not connected")
            return
        }
        val content = Content(edit = edit)
        try {
            Group.idOf(user)?.let { id ->
                groups.send(id, content, PushKind.NONE, ephemeral = true)
                return
            }
            val contact = store.contact(user)?.takeIf { it.paired && !it.blocked } ?: return
            sender.send(contact.user, content, pushKind = PushKind.NONE, ephemeral = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("TalkEdit: live edit of ${edit.id} not sent: $e")
        }
    }

    /**
     * An edit came from [author] (in [chat]): applied only to a text of theirs ([mine]: this user's own, from another
     * of their phones) that this phone has; any other id is ignored.
     */
    /** For each message, when the last saved edit or live view's end was written (the author's clock). */
    private val editEnded = HashMap<String, Long>()

    internal fun takeEdit(chat: String, author: String?, mine: Boolean, edit: EditContent) {
        val found = store.message(edit.id)
        // A new composition for a picture, which anyone in the chat may ask for (2026-11-29, hen): the message only has
        // to be in this chat; the phone that shared the picture makes its previews.
        edit.cropAsk?.let { ask ->
            println("TalkEdit: crop asked for ${edit.id}/${ask.item} in $chat: ${if (found?.user == chat) "taken" else "not in this chat"}")
            if (found != null && edit.stage == EditContent.FINAL) media.takeCropAsk(chat, found, ask)
            return
        }
        // The words of their voice push or voice message, as they corrected them (2026-12-11, hen).
        if (edit.words) {
            val voiced = found?.takeIf {
                it.user == chat && it.outgoing == mine && it.clip != null && !it.clip.video && (author == null || mine || it.author == author)
            }
            println("TalkEdit: words for ${edit.id} from $chat: ${if (voiced != null) "applied" else "not taken"}")
            if (voiced == null || edit.stage != EditContent.FINAL || edit.body.isBlank()) return
            if ((voiced.editedAt ?: 0L) <= edit.editedAt) {
                store.putMessage(voiced.copy(clip = voiced.clip!!.copy(text = edit.body.take(4_000), textStarts = emptyList()), editedAt = edit.editedAt))
                publish()
            }
            return
        }
        val message = found?.takeIf {
            it.user == chat && it.outgoing == mine && it.clip == null && it.call == null && it.location == null && (author == null || mine || it.author == author)
        }
        println("TalkEdit: stage ${edit.stage} for ${edit.id} from $chat: ${if (message != null) "applied" else if (found == null) "no such message" else "not theirs"}")
        if (message == null) return
        when (edit.stage) {
            EditContent.FINAL -> {
                // One item taken out of the message by its sender (2026-11-28, hen).
                if (edit.removedItem.isNotEmpty()) {
                    media.takeRemoval(message, edit.removedItem)
                    return
                }
                // Pictures joined or set apart (2026-12-31, hen); its item is one of them, there for older apps.
                if (edit.seams.isNotEmpty()) {
                    media.takeSeams(message, edit.seams)
                    return
                }
                // A picture's new composition, or the words above a picture or video (2026-11-28, hen).
                if (edit.item != null) {
                    media.takeRecrop(message, edit.item, edit.editedAt)
                    if (!mine && message.filmedNow && store.message(message.id)?.filmedNow == false) filmOver(chat)
                    return
                }
                if (edit.notify && message.media != null) return takeCaption(chat, mine, message, edit)
                if (edit.body.isBlank() && message.media == null) return
                editEnded[edit.id] = maxOf(editEnded[edit.id] ?: 0L, edit.editedAt)
                if ((message.editedAt ?: 0L) <= edit.editedAt) {
                    val media = message.media
                    if (media != null) {
                        // A caption edited after it was sent: no new notification.
                        val shared = media.copy(caption = edit.body.take(com.chencohen.ptt.media.MediaSharing.MAX_CAPTION))
                        store.putMessage(message.copy(media = shared, body = com.chencohen.ptt.media.MediaSharing.fallback(shared), editedAt = edit.editedAt))
                    } else store.putMessage(message.copy(body = edit.body.take(4_000), editedAt = edit.editedAt))
                }
                _state.update { it.copy(liveEdits = it.liveEdits - edit.id) }
                publish()
            }
            EditContent.LIVE -> {
                if (mine) return
                // Written before the edit was saved or ended (it came late): nothing to show.
                if (edit.editedAt != 0L && edit.editedAt < (editEnded[edit.id] ?: 0L)) return
                val at = now()
                if (!mine && message.media?.quiet == true) keepCaptionWords(message, edit, at)
                _state.update { it.copy(liveEdits = it.liveEdits + (edit.id to LiveEdit(if (edit.hidden) null else edit.body.take(4_000), at, if (edit.hidden) -1 else edit.selStart, if (edit.hidden) -1 else edit.selEnd))) }
                scope.launch {
                    kotlinx.coroutines.delay(Draft.FRESH_MS)
                    var ended = false
                    _state.update { s -> if (s.liveEdits[edit.id]?.at == at) s.copy(liveEdits = s.liveEdits - edit.id).also { ended = true } else s }
                    // Their caption's words stay, and its box closes from the time of the last (MediaSharing.shownAt).
                    if (ended) store.message(edit.id)?.takeIf { !it.outgoing && it.media?.quiet == true }?.let { m ->
                        if ((m.captionAt ?: 0L) < at) store.putMessage(m.copy(captionAt = at))
                        publish()
                    }
                }
            }
            else -> {
                if (edit.editedAt != 0L) editEnded[edit.id] = maxOf(editEnded[edit.id] ?: 0L, edit.editedAt)
                _state.update { it.copy(liveEdits = it.liveEdits - edit.id) }
            }
        }
    }

    /**
     * Their caption as it is written (pictures sent first): its words and when they came, kept, so the box closes on time
     * and with them after a restart too (2026-11-30, hen's S25). Not shown from here (the live edit is): kept at most
     * every [CAPTION_KEEP_EVERY] while the words stay the same.
     */
    private fun keepCaptionWords(message: TextMessage, edit: EditContent, at: Long) {
        val media = message.media ?: return
        val words = if (edit.hidden) media.caption else edit.body.take(com.chencohen.ptt.media.MediaSharing.MAX_CAPTION)
        if (words == media.caption && at - (message.captionAt ?: 0L) < CAPTION_KEEP_EVERY) return
        store.putMessage(message.copy(media = media.copy(caption = words), captionAt = at))
    }

    /** The caption of pictures that came quietly: kept, and notified now as the new message it is (unless read). */
    private fun takeCaption(chat: String, mine: Boolean, message: TextMessage, edit: EditContent) {
        val shared = message.media!!.copy(caption = edit.body.take(com.chencohen.ptt.media.MediaSharing.MAX_CAPTION), quiet = false)
        store.putMessage(message.copy(media = shared, body = com.chencohen.ptt.media.MediaSharing.fallback(shared), at = if (mine) message.at else maxOf(message.at, now())))
        editEnded[edit.id] = maxOf(editEnded[edit.id] ?: 0L, edit.editedAt)
        _state.update { it.copy(liveEdits = it.liveEdits - edit.id) }
        publish()
        if (mine || message.read) return
        val group = Group.idOf(chat)
        if (group != null) store.group(group)?.let { g -> notifier?.incomingGroup(g, unreadShown(chat)) }
        else store.contact(chat)?.let { c -> notifier?.incoming(c, unreadShown(chat)) }
    }

    private fun newId(): String = random.nextBytes(12).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    /** One envelope from /ws; true once it is handled (stored, or dropped for good), so it is acknowledged. */
    suspend fun receive(envelope: Envelope): Boolean {
        when (envelope.type) {
            EnvelopeType.PREKEY_MESSAGE, EnvelopeType.MESSAGE -> receiveMessage(envelope)
            EnvelopeType.IDENTITY_KEY_CHANGED -> {
                val contact = store.contact(envelope.senderUser)
                val key = Base64.encode(envelope.ciphertext)
                if (contact != null && key != contact.identityKey) {
                    val changed = contact.copy(changedKey = key, verified = false)
                    store.putContact(changed)
                    notifier?.keyChanged(changed)
                }
            }
            EnvelopeType.PAIRED -> {
                markPaired(envelope.senderUser)
                refreshContacts()
            }
            EnvelopeType.PROVISIONING -> receiveProvisioning(envelope)
            EnvelopeType.SENDER_KEY_MESSAGE -> groups.receiveMessage(envelope)
            // Not awaited: refreshing may send the owner's changes, whose SendResults come through this read loop.
            EnvelopeType.GROUP_CHANGED -> scope.launch { groups.refresh() }
            EnvelopeType.ARRIVED -> takeArrived(envelope)
            else -> Unit
        }
        publish()
        return true
    }

    private fun receiveMessage(envelope: Envelope) {
        val self = device() ?: return
        val from = DeviceAddress(envelope.senderUser, envelope.senderDevice)
        val decrypted = try {
            engine.decrypt(from, envelope.type, envelope.ciphertext)
        } catch (_: CryptoException) {
            // Can't be opened now or ever (corrupt, replayed, an untrusted key): dropped, so it isn't sent again. Unless
            // it is a contact who started over, redeeming an invite of ours ([underInvite]).
            underInvite(from, envelope) ?: return
        }
        val content = ContentCodec.decode(decrypted.plaintext) ?: return
        ContentCodec.note(envelope.senderUser, content)
        store.noteCaps(envelope.senderUser, content)
        content.groupChange?.let { return groups.receiveChange(envelope.senderUser, it) }
        content.senderKey?.let { return groups.receiveSenderKey(from, decrypted.senderIdentityKey, it) }
        content.senderKeyRequest?.let { return groups.receiveSenderKeyRequest(from, decrypted.senderIdentityKey, it) }
        content.historyRequest?.takeIf { it.group.isNotEmpty() }?.let { return groups.receiveHistoryRequest(from, decrypted.senderIdentityKey, it) }
        content.history?.takeIf { it.group.isNotEmpty() }?.let { return groups.receiveHistory(from, decrypted.senderIdentityKey, it) }
        if (envelope.senderUser == self.user) {
            content.contact?.let { return takeContactSync(it) }
            // A copy of what another phone of this user sent.
            val to = content.destination.takeIf { it.isNotEmpty() } ?: return
            content.text?.let { text ->
                val id = text.id.ifEmpty { envelope.id }
                if (store.message(id) == null) store.putMessage(TextMessage(id, to, outgoing = true, secret = content.privately != null, body = text.body, at = envelope.serverTimestamp.takeIf { it > 0 } ?: text.sentAt, sentAt = text.sentAt.takeIf { it > 0 }, face = text.face, media = media.accept(content.media, envelope.senderDevice), replyTo = content.replyTo?.toRef(), tone = ChatTones.known(text.tone), seen = text.seen?.toSeen(), faceGift = if (content.faceGift != null) FaceGift.SENT else 0, voice = text.voice?.toRef(), sound = text.sound, location = content.location?.toShared()))
                store.message(id)?.let { location.note(it) }
                // A face made on another phone of this user: this one's page waits for their answer too.
                if (content.faceGift != null) store.contact(to)?.let { store.putContact(it.copy(faceGiftAt = now())) }
            }
            content.reaction?.let { takeReaction(to, null, it) }
            content.edit?.let { takeEdit(to, null, mine = true, it) }
            content.photos?.let { takePhotos(to, null, mine = true, it) }
            content.delete?.let { takeDelete(to, null, mine = true, it) }
            content.restore?.let { takeRestore(to, null, mine = true, envelope.senderDevice, it) }
            content.place?.let { location.take(to, null, mine = true, it) }
            content.pathAsk?.let { location.takePathAsk(self.user, mine = true, it) }
            content.path?.let { location.takePath(self.user, mine = true, it) }
            content.meet?.let { location.meetings.take(to, "", it) }
            content.meetWay?.let { location.meetings.takeWay(to, "", it) }
            content.clip?.let { talk.receiveClip(to, self.user, it, envelope.serverTimestamp, outgoingCopy = true) }
            content.talkKey?.let { live.takeKey(to, "${self.user}.${envelope.senderDevice}", it) }
            content.call?.let { calls.receive(to, self.user, it, envelope.serverTimestamp, ownCopy = true) }
            // Read on another phone of this user: read here too, and its notification goes.
            content.receipt?.takeIf { it.read }?.let { receipt ->
                receipt.ids.mapNotNull(store::message).filter { !it.outgoing && !it.read }.forEach { store.putMessage(it.copy(read = true)) }
                notifier?.read(to)
                forgetTellWakes(to, receipt.ids)
            }
            return
        }
        content.pairRequest?.let { return pairRequest(envelope.senderUser, it, decrypted.senderIdentityKey) }
        val contact = store.contact(envelope.senderUser)?.takeIf { it.paired && !it.blocked } ?: return
        // Something of theirs opened under this phone's new key: they accepted it, so writing to them opens.
        if (contact.waitingApproval) {
            store.putContact(contact.copy(waitingApproval = false))
            println("TalkKeys: ${contact.user} accepted this phone's new key")
        }
        content.text?.let { text ->
            val id = text.id.ifEmpty { envelope.id }
            if (store.message(id) != null) return
            val readNow = readsAtOnce(contact.user)
            // A push's words heard here: no badge, but not told read (readUntold; 2026-12-16, hen).
            val heard = !readNow && heardAsVoice(text.voice?.toRef())
            val read = readNow || heard
            if (heard) text.voice?.toRef()?.let { notifier?.heardWords(it.clip, text.body) }
            val gift = content.faceGift?.let { takeFaceGift(contact.user, id, it) } ?: 0
            val secret = content.privately != null
            val coveredHere = readNow && secret && contact.user !in _state.value.privateOpen
            store.putMessage(TextMessage(id, contact.user, secret = secret, outgoing = false, body = text.body, at = envelope.serverTimestamp, sentAt = text.sentAt.takeIf { it > 0 }, arrivedAt = serverClock.serverNow(), read = read, face = text.face, media = media.accept(content.media, envelope.senderDevice), replyTo = content.replyTo?.toRef(), tone = ChatTones.known(text.tone), seen = text.seen?.toSeen(), faceGift = gift, voice = text.voice?.toRef(), sound = text.sound, location = content.location?.toShared(), readUntold = heard || coveredHere))
            store.message(id)?.let { location.note(it) }
            _state.update { it.copy(typing = it.typing - contact.user, drafts = it.drafts - contact.user) }
            scope.launch {
                // Shared media is received once its previews are on this phone (2026-11-28, hen): only then the face.
                previewsHere(contact.user, id)
                sendArrived(contact.user, id, readNow && !coveredHere)
            }
            if (!read && content.media?.quiet != true && !saidByMap(contact.user)) notifier?.incoming(contact, unreadShown(contact.user))
        }
        content.edit?.let { takeEdit(contact.user, null, mine = false, it) }
        content.photos?.let { takePhotos(contact.user, null, mine = false, it) }
        content.delete?.let { takeDelete(contact.user, null, mine = false, it) }
        content.restore?.let { takeRestore(contact.user, null, mine = false, envelope.senderDevice, it) }
        content.place?.let { location.take(contact.user, null, mine = false, it) }
        content.mapOpen?.let { location.takeWatching(contact.user, contact.user, it.open) }
        content.near?.let { location.takeNear(contact.user, it) }
        content.pathAsk?.let { location.takePathAsk(contact.user, mine = false, it) }
        content.path?.let { location.takePath(contact.user, mine = false, it) }
        content.meet?.let { location.meetings.take(contact.user, contact.user, it) }
        content.meetWay?.let { location.meetings.takeWay(contact.user, contact.user, it) }
        content.historyRequest?.let { request ->
            scope.launch {
                try {
                    sendHistory(contact, request)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    println("TalkHistory: our history to ${contact.user} not sent: $e")
                }
            }
        }
        content.history?.let { takeHistory(contact, it, envelope.senderDevice) }
        // Something of theirs opened while their history is still wanted: their phone trusts this install's key now,
        // so the request it dropped before is sent again (once a minute at most).
        if (content.history == null && contact.user in store.meta.historyWanted && now() - (historyAskedAt[contact.user] ?: 0L) > 60_000L) {
            historyAskedAt[contact.user] = now()
            scope.launch { runCatching { askForHistory(contact.user) } }
        }
        content.talkKey?.let { live.takeKey(contact.user, "${contact.user}.${envelope.senderDevice}", it) }
        content.talkHeard?.let { talk.takeHeard(contact.user, it) }
        content.talkDismissed?.let { talk.takeDismissed(contact.user, contact.user, it) }
        content.talkHungUp?.let { talk.takeHungUp(contact.user, contact.user) }
        content.call?.let { calls.receive(contact.user, contact.user, it, envelope.serverTimestamp, ownCopy = false) }
        content.clip?.let { clip ->
            val fresh = store.message(clip.id) == null
            talk.receiveClip(contact.user, contact.user, clip, envelope.serverTimestamp, outgoingCopy = false)
            if (fresh) {
                val read = readsAtOnce(contact.user)
                scope.launch { sendArrived(contact.user, clip.id, read) }
                if (read) store.message(clip.id)?.let { store.putMessage(it.copy(read = true)) }
                else if (clip.kind == ClipContent.VOICE && !saidByMap(contact.user)) notifier?.incoming(contact, unreadShown(contact.user))
            }
        }
        content.receipt?.let { receipt ->
            ReceiptTrace.log { "got ${if (receipt.read) "read" else "delivered"} from ${contact.user}: ${ReceiptTrace.ids(receipt.ids)}" }
            // Read the moment it came: they have the chat in view (2026-11-26, hen: "the message is being read but his
            // presence was dashed"); their own "here" may still be on its way.
            val at = envelope.serverTimestamp
            if (receipt.read && now() - at < READ_IN_VIEW_MS && receipt.ids.mapNotNull(store::message).any { it.outgoing && at - it.at < READ_IN_VIEW_MS }) takeViewing(contact.user, true)
            val status = if (receipt.read) MessageStatus.READ else MessageStatus.DELIVERED
            for (id in receipt.ids) {
                val message = store.message(id)?.takeIf { it.outgoing && it.user == contact.user } ?: continue
                if (message.status.ordinal < status.ordinal || message.status == MessageStatus.PENDING) {
                    store.putMessage(
                        message.copy(
                            status = status,
                            // The server's time: the receipt may be picked up long after (no push wakes this phone for it).
                            readAt = if (status == MessageStatus.READ) at else message.readAt,
                            deliveredAt = message.deliveredAt ?: at,
                        ),
                    )
                }
            }
        }
        content.typing?.let { typing -> takeTyping(contact.user, typing) }
        content.tellAsk?.let { takeTellAsk(contact.user, contact.user, it) }
        content.reaction?.let { takeReaction(contact.user, contact.user, it) }
        content.about?.let { takeAbout(contact.user, envelope.senderDevice, it.version, it.screenWidthPx, it.urgentOk) }
        content.colors?.let { takeColors(contact.user, it) }
        content.battery?.let { takeBattery(contact.user, it) }
        content.talkVolume?.let { takeVolume(contact.user, it) }
        content.phone?.let { takePhone(contact.user, it) }
        content.batteryWant?.let { takeBatteryWant(contact.user, it.on) }
        content.status?.let { takeStatus(contact.user, it) }
        content.together?.let { takeTogether(contact.user, it, viaGroup = false) }
        if (content.mediaRequest != null || content.mediaReply != null || content.holdings != null) media.took(contact.user, contact.user, envelope.senderDevice, content)
        content.fullFace?.let { takeFullFace(contact.user, it) }
        content.profile?.let { profile ->
            if (profile.needPicture) {
                // They don't have this user's picture after all: it goes again.
                store.putPictureSent(contact.user, "")
                shareProfile()
                return@let
            }
            takePicture(contact.user, profile, contact = true)
            store.contact(contact.user)?.let { c ->
                val email = profile.email.trim().take(254).ifBlank { null }
                val gender = profile.gender.takeIf { it == Gender.MALE || it == Gender.FEMALE } ?: Gender.NOT_SET
                // Who made their face, whose they removed, their switch (FaceGift); and a face sent them is answered.
                val madeBy = profile.madeBy.take(256).ifEmpty { null }
                val removedFrom = profile.removedFrom.take(256).ifEmpty { null }
                // The picture they say they have, even before its bytes are here (FaceGift.offer).
                val pictureId = when (profile.pictureId) {
                    "" -> c.theirPictureId
                    ProfileContent.NO_PICTURE -> null
                    else -> profile.pictureId.take(256)
                }
                val updated = c.copy(
                    theirEmail = email, theirGender = gender, theirFaceMadeBy = madeBy, theirFaceRemovedFrom = removedFrom,
                    theirFaceGiftsOff = profile.giftsOff, faceGiftAt = 0, theirPictureId = pictureId,
                )
                if (updated != c) {
                    store.putContact(updated)
                    publish()
                }
            }
        }
        content.viewing?.let {
            takeViewing(contact.user, it.open)
            if (it.open) location.wanted(contact.user)
        }
        content.watching?.let { films.heard(contact.user, contact.user, it) }
        content.liveWaiting?.let { takeLiveWaiting(contact.user, it.open) }
        if (!contact.blocked) content.warm?.let { takeWarm(contact.user, contact.user, it) }
        if (!contact.blocked) content.roomCall?.let { takeRoomCall(contact.user, it.open) }
        content.here?.let { here ->
            // From when the server took it: one that waited (this phone was away) is already over.
            val until = minOf(now(), envelope.serverTimestamp.takeIf { it > 0 } ?: now()) + HERE_FOR
            _state.update { it.copy(here = if (here.open && until > now()) it.here + (contact.user to until) else it.here - contact.user) }
        }
    }

    /**
     * A pair request: kept for the user to confirm when it carries the secret of one of this phone's codes, names its
     * sender, and holds the identity key its session was opened with. Anything else is dropped.
     */
    /**
     * A first message under a contact's new key (not accepted here) while this user has an invite out: opened with that
     * key trusted for a moment, and kept only when it is a pair request carrying the invite's secret, which approves
     * the key ([pairRequest]). Anything else is dropped and the old key trusted again.
     */
    private fun underInvite(from: DeviceAddress, envelope: Envelope): com.chencohen.ptt.crypto.Decrypted? {
        if (envelope.type != EnvelopeType.PREKEY_MESSAGE) return null
        val contact = store.contact(from.user)?.takeIf { it.paired && it.changedKey != null } ?: return null
        val invites = store.invites().filter { now() <= it.keptUntil() }
        if (invites.isEmpty()) return null
        engine.forget(from.user)
        engine.trustIdentity(from.user, Base64.decode(contact.changedKey!!))
        val opened = runCatching { engine.decrypt(from, envelope.type, envelope.ciphertext) }.getOrNull()
        val request = opened?.let { ContentCodec.decode(it.plaintext) }?.pairRequest
        if (request != null && invites.any { it.secret == PairCode.base64Url.encode(request.secret) }) return opened
        engine.forget(from.user)
        engine.trustIdentity(from.user, Base64.decode(contact.identityKey))
        return null
    }

    private fun pairRequest(sender: String, request: PairRequestContent, sessionKey: ByteArray) {
        if (request.secret.isEmpty() && request.user == sender && request.identityKey.contentEquals(sessionKey)) {
            return askedToPair(sender, sessionKey)
        }
        val secret = PairCode.base64Url.encode(request.secret)
        val invite = store.invites().firstOrNull { it.secret == secret && now() <= it.keptUntil() }
        if (invite == null || request.user != sender || !request.identityKey.contentEquals(sessionKey)) {
            if (store.contact(sender) == null && !groups.knows(sender)) engine.forget(sender)
            return
        }
        store.removeInvite(invite)
        // A contact who started over, redeeming an invite this user sent them (2026-12-04, hen: "a new user will need
        // to get invite links in WhatsApp ... that way to skip the approval"): the link's secret says it is them, so
        // their new key is approved here, as an approval link would.
        val known = store.contact(sender)?.takeIf { it.paired }
        if (known != null) {
            val key = Base64.encode(sessionKey)
            if (known.identityKey != key) {
                store.putContact(known.copy(changedKey = key))
                acceptKey(sender, keepSessions = true)
            }
            println("TalkKeys: $sender redeemed our invite: their key is approved")
            store.contact(sender)?.let { notifier?.cameBack(it) }
            return
        }
        engine.trustIdentity(sender, sessionKey)
        store.putRequest(PairRequest(sender, Base64.encode(sessionKey), now(), viaLink = invite.viaLink))
        // Making the invite was the decision, and so was showing the code in person (2026-12-06, hen: one scan pairs
        // both, no second Pair): the request is confirmed without asking, and the notice has Remove or Undo.
        scope.launch {
            try {
                if (!accept(sender)) return@launch
                val contact = store.contact(sender) ?: return@launch
                if (invite.viaLink) notifier?.joined(contact) else {
                    notifier?.addedInPerson(contact)
                    _addedInPerson.tryEmit(sender)
                }
                invite.group?.let { joinGroupByInvite(it, sender) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Left as a request: the user confirms it by hand.
            }
        }
    }

    /** An invite that also put [user] in [group]: this phone, the owner's, invites them now that they are a contact. */
    private suspend fun joinGroupByInvite(group: String, user: String) {
        val held = store.group(group)?.takeIf { !it.gone && it.owner == device()?.user } ?: return
        if (held.member(user) != null) return
        try {
            groups.invite(group, listOf(user))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
        publish()
    }

    /**
     * A pair request with no secret: [sender] asked by this user's email (requestPair). Kept for this user to answer
     * (Add or Ignore), not verified; nothing changes for one who is a contact already.
     */
    private fun askedToPair(sender: String, sessionKey: ByteArray) {
        val known = store.contact(sender)
        if (known?.paired == true) return
        if (known?.blocked == true) return
        val key = Base64.encode(sessionKey)
        // This user asked them too (both tapped Add): confirmed at once.
        val askedThemToo = known != null && known.identityKey == key
        engine.trustIdentity(sender, sessionKey)
        store.putRequest(PairRequest(sender, key, now(), viaLink = true, asked = true))
        publish()
        if (askedThemToo) {
            scope.launch {
                try {
                    accept(sender)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        } else {
            notifier?.pairAsked(sender, null)
        }
    }

    /**
     * Unread counts. A chat is walked from its newest message back until [UNREAD_LOOKBACK] read or sent ones in a row,
     * so a very long history isn't walked through on every change.
     */
    private fun unreadIn(conversations: Map<String, List<TextMessage>>): Map<String, Int> =
        conversations.mapValues { (_, list) ->
            var n = 0
            var quiet = 0
            for (i in list.indices.reversed()) {
                val m = list[i]
                if (m.outgoing || m.read) {
                    if (++quiet > UNREAD_LOOKBACK) break
                } else {
                    quiet = 0
                    n++
                }
            }
            n
        }.filterValues { it > 0 }

    /** [publish] has run once: from then on a chat's new last message is known as new. */
    private var published = false

    /** Publishes what the store holds now. */
    fun publish() {
        // Each chat's list as the store keeps it (only a changed chat's is made again): no sort of the whole history.
        val conversations = store.conversations()
        val before = _state.value.lastMessages
        // Private messages covered: always on home, and in their chat until it is opened there.
        val lastNow = conversations.mapValues { (_, list) -> PrivateMessages.cover(list.last()) }
        val open = _state.value.privateOpen
        val shown = conversations.mapValues { (chat, list) -> privateCovers.shown(chat, list, chat in open) }
        // A new message, push or call in an archived chat brings it back to the list (ChatArchive.cameBack).
        // Not on the first publish: what was there before isn't known yet.
        var archived = settings.archivedChats
        if (published && archived.isNotEmpty()) {
            val back = archived.keys.filter { ChatArchive.cameBack(before[it], lastNow[it]) }
            if (back.isNotEmpty()) {
                archived = archived - back.toSet()
                settings.archivedChats = archived
            }
        }
        published = true
        val joining = media.unsent()
        _state.update { state ->
            state.copy(
                talkSettings = if (state.talkSettings.archived == archived) state.talkSettings else state.talkSettings.copy(archived = archived),
                contacts = store.contacts().sortedBy { it.user.lowercase() },
                requests = store.requests().sortedBy { it.receivedAt },
                lastMessages = lastNow,
                conversations = shown,
                joining = joining,
                unread = unreadIn(conversations),
                groups = store.groups().sortedBy { it.createdAt },
                pictures = store.pictureIds(),
                myFace = store.meta.let { MyFace(it.faceMadeBy.ifEmpty { null }, it.faceGiftsOff) },
            )
        }
        checkTells(conversations)
        backup.changed(conversations)
        series.look()
    }

    companion object {
        /** BatteryTold's mark for a chat told the sharing stopped. */
        private const val OFF = "off"

        /** How long an answer to a "Tell me when" ask waits for the rest of the queue ([answerTellAsk]) at most. */
        const val TELL_ANSWER_WAIT_MS = 30_000L

        /** A history's pictures from these last days have their previews fetched as it comes; older ones on scroll. */
        const val HISTORY_PREVIEW_DAYS = 30

        /** How often this phone checks that the files it shared are still where they were shared from. */
        const val SOURCES_CHECK_EVERY = 24L * 60 * 60 * 1000

        /** Read or sent messages in a row after which older ones aren't looked at for the unread count. */
        const val UNREAD_LOOKBACK = 500

        /** How long the camera stays open after the last screen let go of it, for the next to take it over. */
        const val COOL_AFTER_MS = 1_500L

        /** A woken phone stays connected this long after the last burst it played, so a reply can follow. */
        const val TALK_REPLY_WAIT = 20_000L

        /** How often an open chat says so again (Content.warm), while the app is in front. */
        const val WARM_REFRESH = 5 * 60_000L

        /** The longest a talk wake-up keeps the connection. */
        const val TALK_WAKE_LIMIT = 120_000L
        /** How long a wake-up keeps the connection while this phone uploads an original someone asked for. */
        const val MEDIA_WAKE_LIMIT = 30L * 60 * 1000

        /** How long "typing…" shows after the last typing message, unless a text or a stop comes first. */
        const val TYPING_FOR = 8_000L

        /** The largest picture taken from a contact or group member (pictures are made at about 20 KB). */
        const val MAX_PICTURE_BYTES = 96_000
        /** A full-size face (FullFaceContent), one per message: under the server's 256 KiB envelope with room to spare. */
        const val MAX_FULL_FACE_BYTES = 240_000

        /** Live typing: at most one draft this often (about ten a second), the newest text. */
        const val DRAFT_EVERY = 100L

        /** How often their caption's time is kept while its words stay the same (keepCaptionWords). */
        const val CAPTION_KEEP_EVERY = 10_000L

        /** Whose writing box it is ([typing]): the app's chat, or the floating chat over other apps. */
        const val WRITES_APP = "app"
        const val WRITES_WINDOW = "window"

        /** What is being written is told again this often while its box has the focus: under [TYPING_FOR], so "typing…" never blinks. */
        const val KEEP_WRITING = 5_000L

        /** Nothing written for this long (2026-12-23, hen: "a timeout of a minute of inactivity", then "or 30 seconds"): the others are told it ended. */
        const val WRITE_IDLE = 30_000L

        /** And whatever their phone says, or fails to, the same words don't show longer than that here. */
        const val STALE_DRAFT_MS = WRITE_IDLE

        /** A live draft fades this long after its last word. */
        const val DRAFT_FOR = Draft.FRESH_MS

        /** The key in [MessagingState.typing] of [author] typing in a group's chat. */
        /** "Here" lasts this long after the last word of it; it is said again every HERE_EVERY. */
        const val HERE_FOR = 30_000L
        const val HERE_SCREEN = "screen"
        const val HERE_BUBBLE = "bubble"
        const val HERE_EVERY = 20_000L

        /** A message of mine read within this of its sending: they have the chat in view. */
        const val READ_IN_VIEW_MS = 10_000L

        fun typingKey(chat: String, author: String): String = "$chat/$author"

        /** How long past its end a Link a phone code still answers: the new phone may connect a while after enrolling. */
        private const val LINK_GRACE = 60 * 60_000L

        /** `wss://host:port/ws` for the GraphQL endpoint `https://host:port/query`; null before enrolling. */
        fun wsUrl(serverUrl: String): String? {
            if (!serverUrl.startsWith("https://")) return null
            val origin = serverUrl.removePrefix("https://").substringBefore('/')
            return "wss://$origin/ws"
        }
    }
}

/** [Messaging.newInvite]'s answer. */
internal class NewInvite(val link: InviteLink, val expiresAt: Long, val passcode: String, val id: String = "", val name: String? = null, val onTalk: Boolean = false)

/** How long a family invite works (2026-12-06, hen): it carries its passcode, so it is kept short. */
internal const val INVITE_HOURS = 24

@OptIn(kotlin.time.ExperimentalTime::class)
internal fun parseTime(rfc3339: String): Long? = runCatching { kotlin.time.Instant.parse(rfc3339).toEpochMilliseconds() }.getOrNull()

private fun <T> CoroutineScope.launchCollect(flow: StateFlow<T>, block: (T) -> Unit) {
    launch { flow.collect { block(it) } }
}

/**
 * Talk audio through LiveKit rooms (phase 5b), off from 1.4.0 (2026-11-22, hen: bursts started late and ended early),
 * on again since 2026-11-25 (hen) the other way: the microphone's track is published once, muted, while the chat is
 * on screen, unmuted at the press and muted 300 ms after the release; the clip keeps recording the same samples (with
 * the 300 ms before the press) and stays the record; the listener plays the room's audio only once it is unmuted and
 * decrypting, else the clip. What follows is the 1.4.0 note.
 * In a room a press published a new microphone track, which took a moment to start, so the first words were lost,
 * and the release took it down at once, so the listener lost the end still on its way; the listener, hearing it
 * live, didn't play the clip. Now every burst goes by the clip path: the app's own microphone, kept open on the Talk
 * screens with the last 300 ms before the press, recorded from the press and sent once the floor is granted, and
 * the listener plays all of it to the end.
 */
internal const val LIVE_TALK_AUDIO = true

/**
 * Push-to-video's pictures through the conversation's LiveKit room (2026-11-24, hen: "do it"): the room is joined as
 * for live talk, but carries only the camera; the voice stays on the clip path (LIVE_TALK_AUDIO).
 */
internal const val LIVE_TALK_VIDEO = true

/** The silent warm-up's Android side (2026-11-24, hen): a quiet foreground service keeps the process while warm. */
interface WarmHost {
    /** [chat] warmed this phone ([on]), or the warm-up ended ([chat] null: all). Shows nothing, lights nothing. */
    fun warm(chat: String?, on: Boolean)
}



/** A media send stopped by its user (the sending notification's Stop): the message fails, with Retry. */
class SendStoppedException : Exception("Stopped")
