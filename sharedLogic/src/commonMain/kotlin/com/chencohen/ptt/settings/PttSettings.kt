package com.chencohen.ptt.settings

import com.chencohen.ptt.discovery.KeptDiscovery
import kotlinx.serialization.json.Json

/** Minimal persistent string storage: SharedPreferences on Android, NSUserDefaults on iOS later. */
internal interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String?)
}

/** What this phone keeps of its server and of itself (journal's `JournalSettings`, phase 1's part). */
internal class PttSettings(private val store: KeyValueStore) {
    /** The GraphQL endpoint in use, `https://host:port/query`; the one that answered last. Empty before enrolling. */
    var serverUrl: String
        get() = store.getString(KEY_SERVER_URL) ?: ""
        set(value) = store.putString(KEY_SERVER_URL, value)

    /**
     * Who the server is and where (`serverInfo.discovery`, or the enrollment QR code); null before a server told it.
     * Its fingerprint is pinned by the mTLS clients once kept.
     */
    var serverDiscovery: KeptDiscovery?
        get() = store.getString(KEY_SERVER_DISCOVERY)?.let { runCatching { json.decodeFromString(KeptDiscovery.serializer(), it) }.getOrNull() }
        set(value) = store.putString(KEY_SERVER_DISCOVERY, value?.let { json.encodeToString(KeptDiscovery.serializer(), it) })

    /** The server key's fingerprint the mTLS clients pin; null: they check the CA and the host name. */
    val serverFingerprint: String? get() = serverDiscovery?.fingerprint

    /**
     * The CA that signs the server's certificates, PEM (`serverInfo.caCertificate`): each server has its own. Once
     * kept, the mTLS clients accept a server certificate that chains to it, at any address, besides the pinned key.
     */
    var serverCa: String?
        get() = store.getString(KEY_SERVER_CA)
        set(value) = store.putString(KEY_SERVER_CA, value)

    /** Name of the client identity used for mTLS (the Android Keystore alias). */
    var identityAlias: String?
        get() = store.getString(KEY_IDENTITY_ALIAS)
        set(value) = store.putString(KEY_IDENTITY_ALIAS, value)

    /** When this device's certificate expires (epoch milliseconds); null when not known. */
    var certificateExpiresAt: Long?
        get() = store.getString(KEY_CERTIFICATE_EXPIRES_AT)?.toLongOrNull()
        set(value) = store.putString(KEY_CERTIFICATE_EXPIRES_AT, value?.toString())

    /** This device as the server knows it (enrollment, then `me`); null before enrolling. */
    var device: EnrolledDevice?
        get() = store.getString(KEY_DEVICE)?.let { runCatching { json.decodeFromString(EnrolledDevice.serializer(), it) }.getOrNull() }
        set(value) = store.putString(KEY_DEVICE, value?.let { json.encodeToString(EnrolledDevice.serializer(), it) })

    /** The server's version and build, from its last `serverInfo`; null before it answered. */
    /** serverInfo.keepsCalls: the server keeps a call while someone in it records (Record shows only then). */
    var serverKeepsCalls: Boolean
        get() = store.getString(KEY_KEEPS_CALLS) == "true"
        set(value) = store.putString(KEY_KEEPS_CALLS, value.toString())

    var serverVersion: String?
        get() = store.getString(KEY_SERVER_VERSION)
        set(value) = store.putString(KEY_SERVER_VERSION, value)

    /**
     * The inviter's Add contact code (PairCode.format) after enrolling with an invite link: the phone pairs with them
     * once its keys are on the server (Messaging.start), then forgets it. Null otherwise.
     */
    var pendingInvitePair: String?
        get() = store.getString(KEY_PENDING_INVITE_PAIR)
        set(value) = store.putString(KEY_PENDING_INVITE_PAIR, value)

    /**
     * A sign-in link asked for by a friend's invite and not opened yet (signing back in, enrollment/SignIn.kt): kept so
     * the mailed link still opens after Android ended the app while the user was in their mail app. Null otherwise.
     */
    var pendingSignIn: com.chencohen.ptt.enrollment.PendingSignIn?
        get() = store.getString(KEY_PENDING_SIGN_IN)?.let {
            runCatching { json.decodeFromString(com.chencohen.ptt.enrollment.PendingSignIn.serializer(), it) }.getOrNull()
        }
        set(value) = store.putString(KEY_PENDING_SIGN_IN, value?.let { json.encodeToString(com.chencohen.ptt.enrollment.PendingSignIn.serializer(), it) })

    /**
     * Signed back in by a mailed link: the account's key is on the old install, so this phone starts over by itself
     * (Messaging, replaceIdentityKey, which signs the old one out) instead of asking. Cleared once done.
     */
    var startOverAfterSignIn: Boolean
        get() = store.getString(KEY_START_OVER_AFTER_SIGN_IN) == "true"
        set(value) = store.putString(KEY_START_OVER_AFTER_SIGN_IN, if (value) "true" else null)

    /**
     * The Link a phone code (LinkCode.format) this phone enrolled with: Messaging asks that phone for the identity key
     * once this one is connected, then forgets it. Null otherwise.
     */
    /** This user shows contacts when they're online (setPresenceVisible), as last set from this phone. */
    var presenceVisible: Boolean
        get() = store.getString(KEY_PRESENCE_VISIBLE) != "false"
        set(value) = store.putString(KEY_PRESENCE_VISIBLE, value.toString())

    /** This phone's FCM registration token, as Firebase last gave it; null before. */
    var pushToken: String?
        get() = store.getString(KEY_PUSH_TOKEN)
        set(value) = store.putString(KEY_PUSH_TOKEN, value)

    /** What the server was last told by registerPush ("device|token|notifications"): told again only when it changes. */
    var pushRegistered: String?
        get() = store.getString(KEY_PUSH_REGISTERED)
        set(value) = store.putString(KEY_PUSH_REGISTERED, value)

    /**
     * Settings › Talk › Catch up to live (a `CatchUpMode` name); null: the default. A new key since the default became
     * Shorten pauses only (2026-12-06, hen): the old one was written with every Talk setting, so it held the old default
     * on phones that never chose. Its Off or Shorten pauses only is still kept; its "and speed up" follows the default.
     */
    var catchUp: String?
        get() = store.getString(KEY_CATCH_UP) ?: store.getString(KEY_CATCH_UP_OLD)?.takeIf { it != "SHORTEN_PAUSES_AND_SPEED_UP" }
        set(value) = store.putString(KEY_CATCH_UP, value)

    /** Settings › Talk › Stay connected: a foreground service keeps /ws open. */
    var stayConnected: Boolean
        get() = store.getString(KEY_STAY_CONNECTED) == "true"
        set(value) = store.putString(KEY_STAY_CONNECTED, value.toString())

    /** The conversation hardware buttons talk in (a user, or a group's chat); null: none chosen. */
    var defaultTalkChat: String?
        get() = store.getString(KEY_DEFAULT_TALK)?.takeIf { it.isNotEmpty() }
        set(value) = store.putString(KEY_DEFAULT_TALK, value)

    /** Settings › Talk › Hardware buttons: a held volume key or a headset button talks. */
    var hardwareButtons: Boolean
        get() = store.getString(KEY_HARDWARE_BUTTONS) == "true"
        set(value) = store.putString(KEY_HARDWARE_BUTTONS, value.toString())

    /** Settings › Calls › Save calls (a `SaveCalls` name); null: Off. */
    var saveCalls: String?
        get() = store.getString(KEY_SAVE_CALLS)
        set(value) = store.putString(KEY_SAVE_CALLS, value)

    /** Settings › Calls › Save calls › Download saved calls: a call this phone saved is fetched to the phone on its end. */
    var autoDownloadCalls: Boolean
        get() = store.getString(KEY_AUTO_DL) == "true"
        set(value) = store.putString(KEY_AUTO_DL, value.toString())

    /** Download saved calls only over Wi-Fi (default on). */
    var autoDownloadWifiOnly: Boolean
        get() = store.getString(KEY_AUTO_DL_WIFI) != "false"
        set(value) = store.putString(KEY_AUTO_DL_WIFI, value.toString())

    /** Download saved calls only while charging (default off). */
    var autoDownloadChargingOnly: Boolean
        get() = store.getString(KEY_AUTO_DL_CHARGING) == "true"
        set(value) = store.putString(KEY_AUTO_DL_CHARGING, value.toString())

    /** The contacts whose urgent pushes play through Do Not Disturb (their page's switch; 2026-11-25, hen). */
    var urgentThroughDndChats: Set<String>
        get() = store.getString(KEY_URGENT_DND)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_URGENT_DND, json.encodeToString(value.sorted()))

    /** The contacts whose urgent texts ring loudly (their page's switch; 2026-12-05, hen; UrgentRing). */
    var urgentLoudChats: Set<String>
        get() = store.getString(KEY_URGENT_LOUD)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_URGENT_LOUD, json.encodeToString(value.sorted()))

    /** How loud they ring, a share of the alarm volume's most (UrgentRing.level). */
    var urgentLoudLevel: Double
        get() = com.chencohen.ptt.messaging.UrgentRing.level(store.getString(KEY_URGENT_LOUD_LEVEL)?.toDoubleOrNull() ?: com.chencohen.ptt.messaging.UrgentRing.DEFAULT_LEVEL)
        set(value) = store.putString(KEY_URGENT_LOUD_LEVEL, com.chencohen.ptt.messaging.UrgentRing.level(value).toString())

    /**
     * The chats whose pushes this user dismissed (2026-11-29, hen), each until when (ms): kept so a phone woken from
     * sleep by the next push still holds them.
     */
    var talkDismissals: Map<String, Long>
        get() = store.getString(KEY_DISMISSALS)?.let { runCatching { json.decodeFromString<Map<String, Long>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_DISMISSALS, json.encodeToString(value))

    /** This user shows contacts when they can't hear (setHearVisible), as last set from this phone; on by default. */
    var hearVisible: Boolean
        get() = store.getString(KEY_HEAR_VISIBLE) != "false"
        set(value) = store.putString(KEY_HEAR_VISIBLE, value.toString())

    /** The chats set to When I'm away: Notify only (the rest play aloud). */
    /**
     * Chats with Download videos at once turned off (TalkSettings.videosLater): their videos come when the chat opens.
     * A new key (2026-12-04): the old `talk_videos_at_once` kept the chats turned on, which are on by default now.
     */
    var videosLaterChats: Set<String>
        get() = store.getString(KEY_VIDEOS_LATER)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_VIDEOS_LATER, json.encodeToString(value.sorted()))

    /** Settings › Talk › Tell people when I mute them (TalkSettings.tellMuted): on unless turned off. */
    var tellMuted: Boolean
        get() = store.getString(KEY_TELL_MUTED) != "false"
        set(value) = store.putString(KEY_TELL_MUTED, value.toString())

    /** Each chat's own Tell them when I mute them, where it isn't Settings' (TalkSettings.tellMutedFor). */
    var tellMutedFor: Map<String, Boolean>
        get() = store.getString(KEY_TELL_MUTED_FOR)?.let { runCatching { json.decodeFromString<Map<String, Boolean>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_TELL_MUTED_FOR, json.encodeToString(value))

    /** Each chat's Original videos at once, where it isn't Settings' (TalkSettings.originalVideosFor). */
    var originalVideosFor: Map<String, Boolean>
        get() = store.getString(KEY_ORIGINAL_VIDEOS_FOR)?.let { runCatching { json.decodeFromString<Map<String, Boolean>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_ORIGINAL_VIDEOS_FOR, json.encodeToString(value))

    var notifyOnlyChats: Set<String>
        get() = store.getString(KEY_NOTIFY_ONLY)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_NOTIFY_ONLY, json.encodeToString(value.sorted()))

    /**
     * The chats whose push-to-talk voice, push-to-video and "both live becomes a call" are on (2026-11-24, hen: talk
     * isn't kept as messages unless the chat asks; all off by default).
     */
    var keepVoiceChats: Set<String>
        get() = store.getString(KEY_KEEP_VOICE)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_KEEP_VOICE, json.encodeToString(value.sorted()))

    /** The chats this user shares their battery with (TalkSettings.batteryShare; off unless turned on there). */
    var batteryShareChats: Set<String>
        get() = store.getString(KEY_BATTERY_SHARE)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_BATTERY_SHARE, json.encodeToString(value.sorted()))

    /** The contacts whose battery always shows in the chat header (TalkSettings.batteryHeader; off unless turned on). */
    var batteryHeaderChats: Set<String>
        get() = store.getString(KEY_BATTERY_HEADER)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_BATTERY_HEADER, json.encodeToString(value.sorted()))

    /** Settings › Talk › Battery (BatterySaver): Save battery when it's low, and Let contacts connect me anyway; both on. */
    var saveOwnBattery: Boolean
        get() = store.getString(KEY_SAVE_OWN_BATTERY) != "false"
        set(value) = store.putString(KEY_SAVE_OWN_BATTERY, value.toString())
    var connectAnyway: Boolean
        get() = store.getString(KEY_CONNECT_ANYWAY) != "false"
        set(value) = store.putString(KEY_CONNECT_ANYWAY, value.toString())

    /** This phone saves its battery now (kept across a restart: between 15% and 20% it depends on where it came from). */
    var savingBattery: Boolean
        get() = store.getString(KEY_SAVING_BATTERY) == "true"
        set(value) = store.putString(KEY_SAVING_BATTERY, value.toString())

    /** "Don't save this time", until the phone is charged. */
    var savingSkipped: Boolean
        get() = store.getString(KEY_SAVING_SKIPPED) == "true"
        set(value) = store.putString(KEY_SAVING_SKIPPED, value.toString())

    /** The groups whose header faces don't show members' battery and status (TalkSettings.groupFacesOff; on unless turned off). */
    var groupFacesOffChats: Set<String>
        get() = store.getString(KEY_GROUP_FACES_OFF)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_GROUP_FACES_OFF, json.encodeToString(value.sorted()))

    /** The groups whose faces show the battery only at 15% or less (TalkSettings.groupFacesLow). */
    var groupFacesLowChats: Set<String>
        get() = store.getString(KEY_GROUP_FACES_LOW)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_GROUP_FACES_LOW, json.encodeToString(value.sorted()))

    /** Settings › Talk › Contacts see my Talk volume: on unless turned off (2026-12-13, hen; PeerVolume.kt). */
    var shareTalkVolume: Boolean
        get() = store.getString(KEY_SHARE_TALK_VOLUME) != "false"
        set(value) = store.putString(KEY_SHARE_TALK_VOLUME, value.toString())

    /** Settings › Talk › Contacts see where Talk plays: on unless turned off (2026-12-31, hen; PeerPhone.kt). */
    var shareTalkOutput: Boolean
        get() = store.getString(KEY_SHARE_TALK_OUTPUT) != "false"
        set(value) = store.putString(KEY_SHARE_TALK_OUTPUT, value.toString())

    /** Each contact's Talk volume as they last told it: user → [percent, when (ms)]. */
    var peerVolumes: Map<String, List<Long>>
        get() = store.getString(KEY_PEER_VOLUME)?.let { runCatching { json.decodeFromString<Map<String, List<Long>>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_PEER_VOLUME, json.encodeToString(value))

    /** Each contact's battery as they last shared it: user → [percent, charging (0/1), when (ms)]. */
    var peerBatteries: Map<String, List<Long>>
        get() = store.getString(KEY_PEER_BATTERY)?.let { runCatching { json.decodeFromString<Map<String, List<Long>>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_PEER_BATTERY, json.encodeToString(value))

    /** The battery step (BatteryRules.step) last told each chat; "off" once told it stopped. */
    /** The contacts who show this phone's battery in their chat header (BatteryWantContent), for RoomBattery. */
    var batteryWantedBy: Set<String>
        get() = store.getString(KEY_BATTERY_WANTED_BY)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_BATTERY_WANTED_BY, json.encodeToString(value.sorted()))

    var batteryTold: Map<String, String>
        get() = store.getString(KEY_BATTERY_TOLD)?.let { runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_BATTERY_TOLD, json.encodeToString(value))

    /** Share when I'm home (2026-12-05, hen; Status.kt): the contacts it is turned on for (TalkSettings.homeShare). */
    var homeShareChats: Set<String>
        get() = store.getString(KEY_HOME_SHARE)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_HOME_SHARE, json.encodeToString(value.sorted()))

    /** Share when I'm driving (2026-12-05, hen): the contacts it is turned on for (TalkSettings.drivingShare). */
    var drivingShareChats: Set<String>
        get() = store.getString(KEY_DRIVING_SHARE)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_DRIVING_SHARE, json.encodeToString(value.sorted()))

    /** Settings › Status › Home Wi-Fi: its name ("" none). Kept on this phone only. */
    var homeWifi: String
        get() = store.getString(KEY_HOME_WIFI).orEmpty()
        set(value) = store.putString(KEY_HOME_WIFI, value)

    /** A live location stops by itself when we are in the same place (location/LocationSharing; 2026-12-31, hen); on. */
    var locationStopsMet: Boolean
        get() = store.getString(KEY_LOCATION_MET) != "false"
        set(value) = store.putString(KEY_LOCATION_MET, value.toString())

    /** And when this phone gets home; on, where a home Wi-Fi is chosen. */
    var locationStopsHome: Boolean
        get() = store.getString(KEY_LOCATION_HOME) != "false"
        set(value) = store.putString(KEY_LOCATION_HOME, value.toString())

    /** Whose paths the live map draws (location/MapLook); everyone's until changed. */
    var locationPaths: com.chencohen.ptt.location.MapPaths
        get() = store.getString(KEY_LOCATION_PATHS)?.let { runCatching { json.decodeFromString(com.chencohen.ptt.location.MapPaths.serializer(), it) }.getOrNull() } ?: com.chencohen.ptt.location.MapPaths()
        set(value) = store.putString(KEY_LOCATION_PATHS, json.encodeToString(com.chencohen.ptt.location.MapPaths.serializer(), value))

    /** The live map turns with the phone (location/MapTurn), in every chat; north up until turned on. */
    var locationTurns: Boolean
        get() = store.getString(KEY_LOCATION_TURNS) == "true"
        set(value) = store.putString(KEY_LOCATION_TURNS, value.toString())

    /** Settings › Privacy › Street maps: the streets under a map, from OpenStreetMap's servers (location/MapStyle); on. */
    var streetMaps: Boolean
        get() = store.getString(KEY_STREET_MAPS) != "false"
        set(value) = store.putString(KEY_STREET_MAPS, value.toString())

    /** The road data was deleted on this phone: it comes again only by a tap (location/meet/RoadData). */
    var roadsByTap: Boolean
        get() = store.getString(KEY_ROADS_BY_TAP) == "true"
        set(value) = store.putString(KEY_ROADS_BY_TAP, value.toString())

    /** This phone's own status: [home since, driving since] (ms; 0: not), kept so "since" survives a restart. */
    var ownStatus: List<Long>
        get() = store.getString(KEY_OWN_STATUS)?.let { runCatching { json.decodeFromString<List<Long>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_OWN_STATUS, json.encodeToString(value))

    /** What each chat was last told of this phone's status (StatusRules.mark). */
    var statusTold: Map<String, String>
        get() = store.getString(KEY_STATUS_TOLD)?.let { runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_STATUS_TOLD, json.encodeToString(value))

    /** Each contact's status as they last shared it: user → [kind, since (their clock), told at (ms)]. */
    var peerStatuses: Map<String, List<Long>>
        get() = store.getString(KEY_PEER_STATUS)?.let { runCatching { json.decodeFromString<Map<String, List<Long>>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_PEER_STATUS, json.encodeToString(value))

    /** Who this phone is next to now (talk/Together.kt, 2026-12-10, hen), by user. */
    var together: Map<String, com.chencohen.ptt.talk.Together>
        get() = store.getString(KEY_TOGETHER)?.let { runCatching { json.decodeFromString<Map<String, com.chencohen.ptt.talk.Together>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_TOGETHER, json.encodeToString(value))

    var keepVideoChats: Set<String>
        get() = store.getString(KEY_KEEP_VIDEO)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_KEEP_VIDEO, json.encodeToString(value.sorted()))

    var bothLiveCallChats: Set<String>
        get() = store.getString(KEY_BOTH_LIVE_CALL)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_BOTH_LIVE_CALL, json.encodeToString(value.sorted()))

    /** Kept calls already downloaded from the server (by id): their Download button is gone. */
    var downloadedCalls: Set<String>
        get() = store.getString(KEY_DOWNLOADED_CALLS)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_DOWNLOADED_CALLS, json.encodeToString(value.sorted()))

    /**
     * The chat on the Talk screen's stage last time. (The chats marked Quick talk, pinned first on that screen, were
     * kept under "talk_quick_chats" until 2026-12-04, when the switch went; that key is no longer read.)
     */
    var quickTalkPage: String?
        get() = store.getString(KEY_QUICK_TALK_PAGE)?.takeIf { it.isNotEmpty() }
        set(value) = store.putString(KEY_QUICK_TALK_PAGE, value)

    /** The chats in the Talk screen's archive and when each was archived (TalkSettings.archived; 2026-12-16, hen). */
    var archivedChats: Map<String, Long>
        get() = store.getString(KEY_ARCHIVED)?.let { runCatching { json.decodeFromString<Map<String, Long>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_ARCHIVED, json.encodeToString(value))

    /** Settings › Talk › Open Talk when someone talks to me (off unless turned on). */
    var openOnTalk: Boolean
        get() = store.getString(KEY_OPEN_ON_TALK) == "true"
        set(value) = store.putString(KEY_OPEN_ON_TALK, value.toString())


    /** Settings › Talk › Reply bubble over other apps (off unless turned on). */
    var replyBubble: Boolean
        // On unless turned off (2026-11-22, hen: "floating window as default").
        get() = defaultsV2().let { store.getString(KEY_REPLY_BUBBLE) != "false" }
        set(value) = store.putString(KEY_REPLY_BUBBLE, value.toString())

    /** Settings › Calls › Video: CallVideo's name; null (never chosen): H.265 where the phone has an encoder for it. */
    var callVideo: String?
        get() = defaultsV2().let { store.getString(KEY_CALL_VIDEO) }
        set(value) = store.putString(KEY_CALL_VIDEO, value)

    /**
     * Once, for phones from before the floating window and H.265 became the defaults (2026-11-22, hen): every setting
     * used to be written whenever one changed, so a stored "off" or "VP8" there was most likely never chosen; they
     * go back to unset. Since then only a setting that changes is written.
     */
    private fun defaultsV2() {
        if (store.getString(KEY_DEFAULTS) == "2") return
        if (store.getString(KEY_REPLY_BUBBLE) == "false") store.putString(KEY_REPLY_BUBBLE, null)
        if (store.getString(KEY_CALL_VIDEO) == "VP8") store.putString(KEY_CALL_VIDEO, null)
        store.putString(KEY_DEFAULTS, "2")
    }

    /**
     * The settings kept only once chosen, forgotten (Use recommended settings): with their values at the defaults, they
     * follow the defaults again, a later change of one too.
     */
    fun followDefaults() {
        for (key in listOf(KEY_CATCH_UP, KEY_CATCH_UP_OLD, KEY_REPLY_BUBBLE, KEY_CALL_VIDEO, KEY_KEEP_MIC_READY, KEY_TALK_OUTPUT)) store.putString(key, null)
    }

    /** Push-to-video (off unless turned on on a Talk screen), and the reply bubble showing video (on unless off). */
    var pushVideo: Boolean
        get() = store.getString(KEY_PUSH_VIDEO) == "true"
        set(value) = store.putString(KEY_PUSH_VIDEO, value.toString())
    var bubbleVideo: Boolean
        // On unless turned off (2026-11-22, hen: a received video plays by default, in the bubble too).
        get() = store.getString(KEY_BUBBLE_VIDEO) != "false"
        set(value) = store.putString(KEY_BUBBLE_VIDEO, value.toString())

    /** Settings › Talk › Talk volume (was Unmute for incoming talk): on unless turned off (2026-11-22, hen). */
    var unmuteForTalk: Boolean
        get() = store.getString(KEY_UNMUTE_FOR_TALK) != "false"
        set(value) = store.putString(KEY_UNMUTE_FOR_TALK, value.toString())

    /** Settings › Talk › Talk volume's level, a share of the media volume's most (2026-11-25, hen; TalkLoudness). */
    var talkVolume: Double
        get() = store.getString(KEY_TALK_VOLUME)?.toDoubleOrNull()?.coerceIn(0.0, 1.0) ?: com.chencohen.ptt.talk.TalkLoudness.DEFAULT_SHARE
        set(value) = store.putString(KEY_TALK_VOLUME, value.coerceIn(0.0, 1.0).toString())

    /** Settings › Talk › Urgent pushes at full volume: on unless turned off (2026-12-13, hen; TalkLoudness.urgent). */
    var urgentFullVolume: Boolean
        get() = store.getString(KEY_URGENT_FULL_VOLUME) != "false"
        set(value) = store.putString(KEY_URGENT_FULL_VOLUME, value.toString())

    /** Its level, a share of the most (the most unless lowered, never under TalkLoudness.MIN_URGENT_SHARE). */
    var urgentVolume: Double
        get() = store.getString(KEY_URGENT_VOLUME)?.toDoubleOrNull()?.takeIf { !it.isNaN() }
            ?.coerceIn(com.chencohen.ptt.talk.TalkLoudness.MIN_URGENT_SHARE, 1.0) ?: com.chencohen.ptt.talk.TalkLoudness.DEFAULT_URGENT_SHARE
        set(value) = store.putString(KEY_URGENT_VOLUME, value.coerceIn(com.chencohen.ptt.talk.TalkLoudness.MIN_URGENT_SHARE, 1.0).toString())

    /**
     * Settings › Talk › Keep the microphone ready while Push shows: off unless turned on (2026-12-06, hen: "disable the
     * keep the microphone ready"; on by default from 2026-11-30). A new key: the old one was written with every Talk
     * setting, so its "true" was mostly the old default. LiveKit's prewarm opens the recorder while Push shows and again after every push; nothing is sent
     * until a press (see docs/design.md, "The recorder is prewarmed").
     */
    var keepMicReady: Boolean
        get() = store.getString(KEY_KEEP_MIC_READY) == "true"
        set(value) = store.putString(KEY_KEEP_MIC_READY, value.toString())

    /** Settings › Talk › Boost voice: off unless turned on (2026-11-25, hen; VoiceBoost). */
    var boostVoice: Boolean
        get() = store.getString(KEY_BOOST_VOICE) == "true"
        set(value) = store.putString(KEY_BOOST_VOICE, value.toString())

    /** Settings › Talk › Play voice on (TalkSettings.talkOutput): a TalkOutput's name, null until one is chosen (2026-12-08, hen). */
    var talkOutput: String?
        get() = store.getString(KEY_TALK_OUTPUT)
        set(value) = store.putString(KEY_TALK_OUTPUT, value)

    /** Settings › Talk › Lower other audio while someone talks: on unless turned off (2026-11-25, hen; TalkDuck). */
    var lowerOthersForTalk: Boolean
        get() = store.getString(KEY_LOWER_OTHERS_FOR_TALK) != "false"
        set(value) = store.putString(KEY_LOWER_OTHERS_FOR_TALK, value.toString())

    /** Settings › Talk › Write out my missed pushes: on unless turned off (2026-11-30, hen; PushTexts). */
    var writeOutPushes: Boolean
        get() = store.getString(KEY_WRITE_OUT_PUSHES) != "false"
        set(value) = store.putString(KEY_WRITE_OUT_PUSHES, value.toString())

    /** Settings › Talk › Send my pushes as text: on unless turned off (2026-12-10, hen: "it should be enabled on the sender", "on by default"). */
    var pushWords: Boolean
        get() = store.getString(KEY_PUSH_WORDS) != "false"
        set(value) = store.putString(KEY_PUSH_WORDS, value.toString())

    /** Each chat's own My pushes as text (TalkSettings.pushWordsFor). */
    var pushWordsFor: Map<String, Boolean>
        get() = store.getString(KEY_PUSH_WORDS_FOR)?.let { runCatching { json.decodeFromString<Map<String, Boolean>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_PUSH_WORDS_FOR, json.encodeToString(value))

    /** Settings › Talk › Speech language (TalkSettings.speechLanguage): "phone" unless a language was chosen. */
    var speechLanguage: String
        get() = store.getString(KEY_SPEECH_LANGUAGE) ?: com.chencohen.ptt.talk.SpeechLanguages.PHONE
        set(value) = store.putString(KEY_SPEECH_LANGUAGE, value)

    /** Each chat's own Speech language (TalkSettings.speechLanguageFor). */
    var speechLanguageFor: Map<String, String>
        get() = store.getString(KEY_SPEECH_LANGUAGE_FOR)?.let { runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_SPEECH_LANGUAGE_FOR, json.encodeToString(value))

    /** Settings › Calls › Ringtone: Talk's soft chime unless the phone's ringtone was chosen. */
    var softRing: Boolean
        get() = store.getString(KEY_SOFT_RING) != "false"
        set(value) = store.putString(KEY_SOFT_RING, value.toString())

    /** Settings › Notifications › Message sound: Talk's soft chime unless the phone's sound was chosen. */
    var softMessage: Boolean
        get() = store.getString(KEY_SOFT_MESSAGE) != "false"
        set(value) = store.putString(KEY_SOFT_MESSAGE, value.toString())

    /** Call settings › Advanced › Show video stats: off unless turned on. */
    var videoStats: Boolean
        get() = store.getString(KEY_VIDEO_STATS) == "true"
        set(value) = store.putString(KEY_VIDEO_STATS, value.toString())

    /** Settings › Talk › Quick reply window: on unless turned off. */
    var quickReply: Boolean
        get() = store.getString(KEY_QUICK_REPLY) != "false"
        set(value) = store.putString(KEY_QUICK_REPLY, value.toString())

    /** Settings › Privacy › Live typing: on unless turned off (2026-12-04, hen: "set live typing as default"). */
    var liveTyping: Boolean
        get() = store.getString(KEY_LIVE_TYPING) != "false"
        set(value) = store.putString(KEY_LIVE_TYPING, value.toString())

    /** How the app refers to this user (Gender; Settings › Profile). */
    var myGender: Int
        get() = store.getString(KEY_MY_GENDER)?.toIntOrNull() ?: 0
        set(value) = store.putString(KEY_MY_GENDER, value.toString())

    /** Live typing per contact or group (TalkSettings.liveTypingFor). */
    var liveTypingFor: Map<String, Boolean>
        get() = store.getString(KEY_LIVE_TYPING_FOR)?.let { runCatching { json.decodeFromString<Map<String, Boolean>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_LIVE_TYPING_FOR, json.encodeToString(value))

    /** Each chat's Send quietly or Send urgent now (TalkSettings.tones; this phone only), as [com.chencohen.ptt.messaging.ChatTone] JSON. */
    var chatTones: Map<String, com.chencohen.ptt.messaging.ChatTone>
        get() = store.getString(KEY_CHAT_TONES)?.let { runCatching { json.decodeFromString<Map<String, com.chencohen.ptt.messaging.ChatTone>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_CHAT_TONES, json.encodeToString(value))

    /** Each chat's Private sending now (TalkSettings.privates; this phone only), as [com.chencohen.ptt.messaging.PrivateSending] JSON. */
    var chatPrivates: Map<String, com.chencohen.ptt.messaging.PrivateSending>
        get() = store.getString(KEY_CHAT_PRIVATES)?.let { runCatching { json.decodeFromString<Map<String, com.chencohen.ptt.messaging.PrivateSending>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_CHAT_PRIVATES, json.encodeToString(value))

    /** Each chat's Whisper level (TalkSettings.whisperLevels; this phone only; 2026-12-16, hen). */
    var whisperLevels: Map<String, Int>
        get() = store.getString(KEY_WHISPER_LEVELS)?.let { runCatching { json.decodeFromString<Map<String, Int>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_WHISPER_LEVELS, json.encodeToString(value))

    /** Each chat's "Tell me when" › It arrives ask (TalkSettings.tellArrives; this phone only; 2026-12-17, hen). */
    var tellArrives: Map<String, com.chencohen.ptt.messaging.TellAsk>
        get() = store.getString(KEY_TELL_ARRIVES)?.let { runCatching { json.decodeFromString<Map<String, com.chencohen.ptt.messaging.TellAsk>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_TELL_ARRIVES, json.encodeToString(value))

    /** Each chat's "Tell me when" › Dana reads ask (TalkSettings.tellReads). */
    var tellReads: Map<String, com.chencohen.ptt.messaging.TellAsk>
        get() = store.getString(KEY_TELL_READS)?.let { runCatching { json.decodeFromString<Map<String, com.chencohen.ptt.messaging.TellAsk>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_TELL_READS, json.encodeToString(value))

    /**
     * The other side's "Tell me when" › reads asks this phone answers (Messaging.takeTellAsk; 2026-12-17, hen): by chat,
     * then by the user who asked, the newest of their messages it covers. The next read receipt that covers it wakes them.
     */
    var tellWakes: Map<String, Map<String, com.chencohen.ptt.messaging.TellWake>>
        get() = store.getString(KEY_TELL_WAKES)?.let { runCatching { json.decodeFromString<Map<String, Map<String, com.chencohen.ptt.messaging.TellWake>>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_TELL_WAKES, json.encodeToString(value))

    /** The chats whose "Tell me when" asks changed while this phone wasn't connected: told to the chat once it is. */
    var tellAsksUnsent: Set<String>
        get() = store.getString(KEY_TELL_UNSENT)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_TELL_UNSENT, json.encodeToString(value.sorted()))

    /**
     * The chats whose It arrives watch on the server (watchArrival; 2026-12-17) couldn't be set or cancelled while away:
     * done once connected (Messaging.sendArrivalWatch).
     */
    var tellWatchesUnsent: Set<String>
        get() = store.getString(KEY_TELL_WATCH_UNSENT)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_TELL_WATCH_UNSENT, json.encodeToString(value.sorted()))

    /** The chats whose read receipts aren't sent (Show I've read off; TalkSettings.hideRead). */
    var hideReadChats: Set<String>
        get() = store.getString(KEY_HIDE_READ)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_HIDE_READ, json.encodeToString(value.sorted()))

    /** Settings › Privacy › Show I've read in new chats: on unless turned off (TalkSettings.showReadNew). */
    var showReadNew: Boolean
        get() = store.getString(KEY_READ_NEW) != "false"
        set(value) = store.putString(KEY_READ_NEW, value.toString())

    /** Settings › Talk › Enter sends the message: on unless turned off (TalkSettings.enterSends). */
    var enterSends: Boolean
        get() = store.getString(KEY_ENTER_SENDS) != "false"
        set(value) = store.putString(KEY_ENTER_SENDS, value.toString())

    /** Settings › Talk › Pictures and videos as squares: on unless turned off (TalkSettings.squares). */
    var squares: Boolean
        get() = store.getString(KEY_SQUARES) != "false"
        set(value) = store.putString(KEY_SQUARES, value.toString())

    /** The chats that show what I read whatever the default for new ones (TalkSettings.readKnown). */
    var readKnown: Set<String>
        get() = store.getString(KEY_READ_KNOWN)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_READ_KNOWN, json.encodeToString(value.sorted()))

    /** The chats whose Show talk button is off (TalkSettings.hidePush; this phone only). */
    var hidePushChats: Set<String>
        get() = store.getString(KEY_HIDE_PUSH)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_HIDE_PUSH, json.encodeToString(value.sorted()))

    /** Each chat's own Floating chat choice (TalkSettings.quickReplyFor; this phone only). */
    var quickReplyFor: Map<String, Boolean>
        get() = store.getString(KEY_QUICK_REPLY_FOR)?.let { runCatching { json.decodeFromString<Map<String, Boolean>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_QUICK_REPLY_FOR, json.encodeToString(value))

    /** The chats whose messages come without sound, until when (TalkSettings.silencedMessages; this phone only). */
    var silencedMessages: Map<String, Long>
        get() = store.getString(KEY_SILENCED_MESSAGES)?.let { runCatching { json.decodeFromString<Map<String, Long>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_SILENCED_MESSAGES, json.encodeToString(value))

    /** Each chat's chosen duration of its silence (TalkSettings.silenceLengths). */
    var silenceLengths: Map<String, Int>
        get() = store.getString(KEY_SILENCE_LENGTHS)?.let { runCatching { json.decodeFromString<Map<String, Int>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_SILENCE_LENGTHS, json.encodeToString(value))

    /** What each contact's phone said about my urgent pushes through its Do Not Disturb (AboutContent.urgentOk; TalkSettings.urgentFrom). */
    var urgentFrom: Map<String, Boolean>
        get() = store.getString(KEY_URGENT_FROM)?.let { runCatching { json.decodeFromString<Map<String, Boolean>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_URGENT_FROM, json.encodeToString(value))

    /** Settings › Storage › Cache limit in GB (TalkSettings.mediaCacheGb): 10 unless set, 1 at least. */
    var mediaCacheGb: Int
        get() = store.getString(KEY_MEDIA_CACHE_GB)?.toIntOrNull()?.coerceAtLeast(1) ?: 10
        set(value) = store.putString(KEY_MEDIA_CACHE_GB, value.coerceAtLeast(1).toString())

    /** Settings › Storage › Clear the cache when the phone has less than 2 GB free (default on). */
    var clearCacheWhenLow: Boolean
        get() = store.getString(KEY_CLEAR_CACHE_LOW) != "false"
        set(value) = store.putString(KEY_CLEAR_CACHE_LOW, value.toString())

    /** Settings › Storage › Get original videos at once (default off). */
    var originalVideosAtOnce: Boolean
        get() = store.getString(KEY_ORIGINAL_VIDEOS) == "true"
        set(value) = store.putString(KEY_ORIGINAL_VIDEOS, value.toString())

    /** Settings › Storage › Upload my originals (2026-12-06, hen: "automatically upload original disabled by default"). */
    var uploadOriginals: Boolean
        get() = store.getString(KEY_UPLOAD_ORIGINALS) == "true"
        set(value) = store.putString(KEY_UPLOAD_ORIGINALS, value.toString())

    /** Settings › Storage › Where my pictures were taken (2026-12-26, hen: on by default). */
    var sendPlaces: Boolean
        get() = store.getString(KEY_SEND_PLACES) != "false"
        set(value) = store.putString(KEY_SEND_PLACES, value.toString())

    /** Settings › Storage › Upload my original pictures (2026-12-11, hen: on by default). */
    var uploadPictures: Boolean
        get() = store.getString(KEY_UPLOAD_PICTURES) != "false"
        set(value) = store.putString(KEY_UPLOAD_PICTURES, value.toString())

    /** Settings › Storage › Only on Wi-Fi while charging (2026-12-06, hen: on by default). */
    var uploadWifiCharging: Boolean
        get() = store.getString(KEY_UPLOAD_WIFI_CHARGING) != "false"
        set(value) = store.putString(KEY_UPLOAD_WIFI_CHARGING, value.toString())

    /** Settings › Storage › When someone asks for an original: one of [com.chencohen.ptt.media.RequestedOriginals]. */
    var requestedOriginals: Int
        get() = store.getString(KEY_REQUESTED_ORIGINALS)?.toIntOrNull() ?: com.chencohen.ptt.media.RequestedOriginals.WIFI_OR_CHARGING
        set(value) = store.putString(KEY_REQUESTED_ORIGINALS, value.toString())

    /** Settings › Storage › Stream original videos (default off). */
    var streamVideos: Boolean
        get() = store.getString(KEY_STREAM_VIDEOS) == "true"
        set(value) = store.putString(KEY_STREAM_VIDEOS, value.toString())

    /** The chats there were when Live typing's default was turned on (TalkSettings.liveTypingKnown). */
    var liveTypingKnown: Set<String>
        get() = store.getString(KEY_LIVE_TYPING_KNOWN)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_LIVE_TYPING_KNOWN, json.encodeToString(value.sorted()))

    /** Chat colours per contact or group (TalkSettings.colorsFor): [mine, theirs] swatch indexes, -1 the default. */
    var colorsFor: Map<String, List<Int>>
        get() = store.getString(KEY_COLORS_FOR)?.let { runCatching { json.decodeFromString<Map<String, List<Int>>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_COLORS_FOR, json.encodeToString(value))

    /** When this phone last chose each chat's colours (ms; TalkSettings.colorsAt). */
    var colorsAt: Map<String, Long>
        get() = store.getString(KEY_COLORS_AT)?.let { runCatching { json.decodeFromString<Map<String, Long>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_COLORS_AT, json.encodeToString(value))

    /** The colours each contact synced for our chat, already as this phone sees them (TalkSettings.colorsSynced). */
    var colorsSynced: Map<String, List<Long>>
        get() = store.getString(KEY_COLORS_SYNCED)?.let { runCatching { json.decodeFromString<Map<String, List<Long>>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_COLORS_SYNCED, json.encodeToString(value))

    /** What each contact and group was last told of how our chat looks (Messaging.shareColors), as a digest. */
    var colorsToldTo: Map<String, String>
        get() = store.getString(KEY_COLORS_TOLD)?.let { runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_COLORS_TOLD, json.encodeToString(value))

    /** The contacts whose Respect synced colours is off (TalkSettings.ignoreSyncedFrom); on for everyone else. */
    var ignoreSyncedFrom: Set<String>
        get() = store.getString(KEY_IGNORE_SYNCED)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.toSet().orEmpty()
        set(value) = store.putString(KEY_IGNORE_SYNCED, json.encodeToString(value.sorted()))

    /** Each contact's phones' app versions as they told them: user → device → [version, when (ms)]. */
    var contactVersions: Map<String, Map<String, List<String>>>
        get() = store.getString(KEY_CONTACT_VERSIONS)?.let { runCatching { json.decodeFromString<Map<String, Map<String, List<String>>>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_CONTACT_VERSIONS, json.encodeToString(value))

    /** Each contact's screen width as their phone said (AboutContent; 2026-11-28, hen: previews as wide as it). */
    var contactScreens: Map<String, Int>
        get() = store.getString(KEY_CONTACT_SCREENS)?.let { runCatching { json.decodeFromString<Map<String, Int>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_CONTACT_SCREENS, json.encodeToString(value))

    /** The app version this phone last told each contact. */
    var versionToldTo: Map<String, String>
        get() = store.getString(KEY_VERSION_TOLD)?.let { runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_VERSION_TOLD, json.encodeToString(value))

    /** Chat direction per contact or group (TalkSettings.directionFor). */
    var directionFor: Map<String, Int>
        get() = store.getString(KEY_DIRECTION_FOR)?.let { runCatching { json.decodeFromString<Map<String, Int>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_DIRECTION_FOR, json.encodeToString(value))

    /** Voice or Video per contact or group (TalkSettings.videoFor). */
    var videoFor: Map<String, Boolean>
        get() = store.getString(KEY_VIDEO_FOR)?.let { runCatching { json.decodeFromString<Map<String, Boolean>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.putString(KEY_VIDEO_FOR, json.encodeToString(value))

    /** Settings › Talk › Don't turn the screen on when battery is low: on unless turned off. */
    var lowBatteryNoWake: Boolean
        get() = store.getString(KEY_LOW_BATTERY_NO_WAKE) != "false"
        set(value) = store.putString(KEY_LOW_BATTERY_NO_WAKE, value.toString())

    /** This user's email, shared with their paired contacts (Settings › Contacts › Your email); null: none. */
    var myEmail: String?
        get() = store.getString(KEY_MY_EMAIL)
        set(value) = store.putString(KEY_MY_EMAIL, value)

    var pendingLink: String?
        get() = store.getString(KEY_PENDING_LINK)
        set(value) = store.putString(KEY_PENDING_LINK, value)

    companion object {
        private const val KEY_PENDING_INVITE_PAIR = "pending_invite_pair"
        private const val KEY_PENDING_SIGN_IN = "pending_sign_in"
        private const val KEY_START_OVER_AFTER_SIGN_IN = "start_over_after_sign_in"
        private const val KEY_PENDING_LINK = "pending_link"
        private const val KEY_KEEPS_CALLS = "server_keeps_calls"
        private const val KEY_OPEN_ON_TALK = "talk_open_on_talk"
        private const val KEY_REPLY_BUBBLE = "talk_reply_bubble"
        private const val KEY_DEFAULTS = "defaults_version"
        private const val KEY_CALL_VIDEO = "call_video"
        private const val KEY_MY_EMAIL = "my_email"
        private const val KEY_PUSH_VIDEO = "talk_push_video"
        private const val KEY_VIDEO_FOR = "talk_video_for"
        private const val KEY_DIRECTION_FOR = "chat_direction_for"
        private const val KEY_COLORS_FOR = "chat_colors_for"
        private const val KEY_COLORS_AT = "chat_colors_at"
        private const val KEY_COLORS_TOLD = "chat_colors_told"
        private const val KEY_COLORS_SYNCED = "chat_colors_synced"
        private const val KEY_IGNORE_SYNCED = "chat_colors_ignore_synced"
        private const val KEY_CONTACT_VERSIONS = "contact_versions"
        private const val KEY_VERSION_TOLD = "version_told_to"
        private const val KEY_CONTACT_SCREENS = "contact_screens"
        private const val KEY_LIVE_TYPING = "live_typing"
        private const val KEY_LIVE_TYPING_FOR = "live_typing_for"
        private const val KEY_PUSH_WORDS = "push_words"
        private const val KEY_PUSH_WORDS_FOR = "push_words_for"
        private const val KEY_CHAT_TONES = "chat_tones"
        private const val KEY_CHAT_PRIVATES = "chat_privates"
        private const val KEY_WHISPER_LEVELS = "whisper_levels"
        private const val KEY_TELL_ARRIVES = "tell_arrives"
        private const val KEY_TELL_READS = "tell_reads"
        private const val KEY_TELL_WAKES = "tell_wakes"
        private const val KEY_TELL_UNSENT = "tell_asks_unsent"
        private const val KEY_TELL_WATCH_UNSENT = "tell_watches_unsent"
        private const val KEY_HIDE_READ = "hide_read_chats"
        private const val KEY_HIDE_PUSH = "hide_push_chats"
        private const val KEY_ENTER_SENDS = "enter_sends"
        private const val KEY_SQUARES = "picture_squares"
        private const val KEY_READ_NEW = "read_new_chats"
        private const val KEY_READ_KNOWN = "read_known_chats"
        private const val KEY_QUICK_REPLY_FOR = "quick_reply_for"
        private const val KEY_SILENCED_MESSAGES = "silenced_messages"
        private const val KEY_SILENCE_LENGTHS = "silence_lengths"
        private const val KEY_URGENT_FROM = "urgent_from"
        private const val KEY_MY_GENDER = "my_gender"
        private const val KEY_LIVE_TYPING_KNOWN = "live_typing_known"
        private const val KEY_MEDIA_CACHE_GB = "media_cache_gb"
        private const val KEY_CLEAR_CACHE_LOW = "media_clear_cache_low"
        private const val KEY_STREAM_VIDEOS = "media_stream_videos"
        private const val KEY_UPLOAD_ORIGINALS = "media_upload_originals"
        private const val KEY_UPLOAD_WIFI_CHARGING = "media_upload_wifi_charging"
        private const val KEY_SEND_PLACES = "media_send_places"
        private const val KEY_UPLOAD_PICTURES = "media_upload_pictures"
        private const val KEY_REQUESTED_ORIGINALS = "media_requested_originals"
        private const val KEY_ORIGINAL_VIDEOS = "media_original_videos_at_once"
        private const val KEY_BUBBLE_VIDEO = "talk_bubble_video"
        private const val KEY_UNMUTE_FOR_TALK = "unmute_for_talk"
        private const val KEY_LOWER_OTHERS_FOR_TALK = "lower_others_for_talk"
        private const val KEY_WRITE_OUT_PUSHES = "write_out_pushes"
        private const val KEY_TALK_VOLUME = "talk_volume"
        private const val KEY_URGENT_FULL_VOLUME = "urgent_full_volume"
        private const val KEY_URGENT_VOLUME = "urgent_volume"
        private const val KEY_SHARE_TALK_VOLUME = "share_talk_volume"
        private const val KEY_SHARE_TALK_OUTPUT = "share_talk_output"
        private const val KEY_PEER_VOLUME = "peer_volume"
        private const val KEY_URGENT_DND = "urgent_through_dnd"
        private const val KEY_URGENT_LOUD = "urgent_loud"
        private const val KEY_URGENT_LOUD_LEVEL = "urgent_loud_level"
        private const val KEY_DISMISSALS = "talk_dismissals"
        private const val KEY_HEAR_VISIBLE = "hear_visible"
        private const val KEY_BOOST_VOICE = "boost_voice"
        private const val KEY_TALK_OUTPUT = "talk_output"
        private const val KEY_KEEP_MIC_READY = "keep_mic_ready_v2"
        private const val KEY_SOFT_RING = "call_soft_ring"
        private const val KEY_SOFT_MESSAGE = "message_soft_sound"
        private const val KEY_VIDEO_STATS = "video_stats"
        private const val KEY_QUICK_REPLY = "quick_reply"
        private const val KEY_LOW_BATTERY_NO_WAKE = "low_battery_no_wake"
        private const val KEY_QUICK_TALK_PAGE = "talk_quick_page"
        private const val KEY_ARCHIVED = "talk_archived_chats"
        private const val KEY_CATCH_UP = "talk_catch_up_v2"
        private const val KEY_CATCH_UP_OLD = "talk_catch_up"
        private const val KEY_STAY_CONNECTED = "talk_stay_connected"
        private const val KEY_DEFAULT_TALK = "talk_default_chat"
        private const val KEY_HARDWARE_BUTTONS = "talk_hardware_buttons"
        private const val KEY_NOTIFY_ONLY = "talk_notify_only"
        private const val KEY_VIDEOS_LATER = "talk_videos_later"
        private const val KEY_ORIGINAL_VIDEOS_FOR = "media_original_videos_for"
        private const val KEY_TELL_MUTED = "talk_tell_muted"
        private const val KEY_SPEECH_LANGUAGE = "talk_speech_language"
        private const val KEY_SPEECH_LANGUAGE_FOR = "talk_speech_language_for"
        private const val KEY_TELL_MUTED_FOR = "talk_tell_muted_for"
        private const val KEY_KEEP_VOICE = "talk_keep_voice"
        private const val KEY_BATTERY_SHARE = "battery_share"
        private const val KEY_SAVE_OWN_BATTERY = "battery_save_own"
        private const val KEY_CONNECT_ANYWAY = "battery_connect_anyway"
        private const val KEY_SAVING_BATTERY = "battery_saving"
        private const val KEY_SAVING_SKIPPED = "battery_saving_skipped"
        private const val KEY_GROUP_FACES_OFF = "group_faces_off"
        private const val KEY_GROUP_FACES_LOW = "group_faces_low"
        private const val KEY_BATTERY_HEADER = "battery_header"
        private const val KEY_PEER_BATTERY = "battery_peers"
        private const val KEY_BATTERY_TOLD = "battery_told"
        private const val KEY_BATTERY_WANTED_BY = "battery_wanted_by"
        private const val KEY_HOME_SHARE = "status_home_share"
        private const val KEY_DRIVING_SHARE = "status_driving_share"
        private const val KEY_HOME_WIFI = "status_home_wifi"
        private const val KEY_TOGETHER = "talk_together"
        private const val KEY_OWN_STATUS = "status_own"
        private const val KEY_LOCATION_MET = "location_stops_met"
        private const val KEY_LOCATION_HOME = "location_stops_home"
        private const val KEY_STREET_MAPS = "street_maps"
        private const val KEY_ROADS_BY_TAP = "roads_by_tap"
        private const val KEY_LOCATION_PATHS = "location_paths"
        private const val KEY_LOCATION_TURNS = "location_turns"
        private const val KEY_STATUS_TOLD = "status_told"
        private const val KEY_PEER_STATUS = "status_peers"
        private const val KEY_KEEP_VIDEO = "talk_keep_video"
        private const val KEY_BOTH_LIVE_CALL = "talk_both_live_call"
        private const val KEY_DOWNLOADED_CALLS = "calls_downloaded"
        private const val KEY_SAVE_CALLS = "save_calls"
        private const val KEY_AUTO_DL = "call_auto_download"
        private const val KEY_AUTO_DL_WIFI = "call_auto_download_wifi"
        private const val KEY_AUTO_DL_CHARGING = "call_auto_download_charging"
        private const val KEY_PUSH_TOKEN = "push_token"
        private const val KEY_PRESENCE_VISIBLE = "presence_visible"
        private const val KEY_PUSH_REGISTERED = "push_registered"
        private val json = Json { ignoreUnknownKeys = true }
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_SERVER_DISCOVERY = "server_discovery"
        private const val KEY_SERVER_CA = "server_ca"
        private const val KEY_IDENTITY_ALIAS = "identity_alias"
        private const val KEY_CERTIFICATE_EXPIRES_AT = "certificate_expires_at"
        private const val KEY_DEVICE = "device"
        private const val KEY_SERVER_VERSION = "server_version"
    }
}

/** This device as its server knows it: whose it is, its number (1 to 127) and its name. */
@kotlinx.serialization.Serializable
data class EnrolledDevice(
    val user: String,
    val deviceNumber: Int,
    val deviceName: String,
)
