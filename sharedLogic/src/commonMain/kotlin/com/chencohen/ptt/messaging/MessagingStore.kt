package com.chencohen.ptt.messaging

import com.chencohen.ptt.backup.BackupMark
import com.chencohen.ptt.store.SecureStore
import com.chencohen.ptt.store.Spaces
import com.chencohen.ptt.util.SyncLock
import com.chencohen.ptt.util.locked
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A paired user, or one this phone asked to pair with and is waiting for ([paired] false). [identityKey] (base64) is
 * the key this phone trusts for them: from their QR code, from their checked pair request, or (for a contact the
 * server lists that this phone didn't pair itself) from the server, until the safety number is compared.
 */
@Serializable
data class Contact(
    val user: String,
    val identityKey: String,
    val paired: Boolean,
    /** When the pair was made, as the server says (RFC 3339); null while waiting. */
    val since: String? = null,
    val blocked: Boolean = false,
    /** The safety number was compared (their code scanned, or marked by hand). */
    val verified: Boolean = false,
    /** A new identity key the server announced or listed for them, not accepted yet (base64). */
    val changedKey: String? = null,
    /**
     * This phone started over with a new identity key and they haven't accepted it yet: nothing of theirs has opened
     * under it. Writing waits until both sides accepted (2026-12-04, hen: "don't allow to send messages if both didn't
     * approved").
     */
    val waitingApproval: Boolean = false,
    /** How many of their devices the server lists as active. */
    val devices: Int = 0,
    /** When this phone first saw them, milliseconds since 1970. */
    val addedAt: Long = 0,
    /** The name they gave for themselves when they joined by an invite (the server's `displayName`); null otherwise. */
    val displayName: String? = null,
    /** The name this user gave them (Rename; 2026-11-22, hen), on all of this user's phones; null: none. */
    val nickname: String? = null,
    /** Their email as this user typed it (on all of this user's phones); null: none. */
    val email: String? = null,
    /** The email their own phone shared (ProfileContent, end to end); null: not shared. */
    val theirEmail: String? = null,
    /** How they want to be referred to (Gender), from their own phone (ProfileContent). */
    val theirGender: Int = 0,
    /** Who made their picture for them, as their phone says (ProfileContent.madeBy); null: their own, or none. */
    val theirFaceMadeBy: String? = null,
    /** Whose made face they removed, as their phone says (ProfileContent.removedFrom); null: none. */
    val theirFaceRemovedFrom: String? = null,
    /** They turned Let contacts make me a face off (ProfileContent.giftsOff). */
    val theirFaceGiftsOff: Boolean = false,
    /** When this user last sent them a face they made (FaceGiftContent), until their phone answers with its profile; 0: none. */
    val faceGiftAt: Long = 0,
    /**
     * The picture id their phone last said it has (ProfileContent.pictureId); null: none, or not said. Their picture's
     * bytes can be missing here (asked again with needPicture) while they have one: they still have a face
     * (2026-12-08, hen: "don't allow to set face for someone which already have a face that you didn't set").
     */
    val theirPictureId: String? = null,
) {
    /** Writing to them waits: their new key isn't accepted here, or they haven't accepted this phone's new key. */
    val awaitsApproval: Boolean get() = changedKey != null || waitingApproval

    /** The email shown and put in Android Contacts: this user's, else theirs. */
    val shownEmail: String? get() = email?.takeIf { it.isNotBlank() } ?: theirEmail?.takeIf { it.isNotBlank() }

    /** How they are shown: this user's name for them, else their own, else their user name. */
    val name: String get() = nickname?.takeIf { it.isNotBlank() } ?: displayName?.takeIf { it.isNotBlank() } ?: user
}


/** Someone scanned this phone's Add contact code and asks to pair; waits for the user to confirm or decline. */
@Serializable
data class PairRequest(
    val user: String,
    val identityKey: String,
    val receivedAt: Long,
    /** It carried the secret of an invite link this phone made, which may have been forwarded: not verified. */
    val viaLink: Boolean = false,
    /**
     * They asked by this user's email, without a code of this phone's (2026-12-06, Add someone): "<user> wants to add
     * you", confirmed only when this user taps Add; not verified.
     */
    val asked: Boolean = false,
)

/** Where a text this phone sent stands. */
enum class MessageStatus {
    /** Not on the server yet: in the outbox, sent when the phone is connected. */
    PENDING,

    /** The server took it. */
    SENT,

    /** A phone of theirs has it. */
    DELIVERED,

    /** They read it. */
    READ,

    /** The server refused it, or it can't be encrypted for them (a changed key, blocked): not tried again. */
    FAILED,
}

/** It brings a film of Film live that is still being filmed. */
val TextMessage.filmedNow: Boolean get() = media?.items?.any { it.filmedNow } == true

/**
 * A text in a conversation with [user]: [id] is the text's own, the same on every phone. [status] is for one this
 * phone's user sent ([outgoing]), from any of their phones; [read] for one they got.
 */
@Serializable
data class TextMessage(
    val id: String,
    val user: String,
    val outgoing: Boolean,
    val body: String,
    val at: Long,
    val status: MessageStatus = MessageStatus.SENT,
    val read: Boolean = false,
    /** In a group chat ([user] is then [Group.chatOf] its id): who wrote it. */
    val author: String? = null,
    /** A talk burst or a voice message instead of a text ([body] is then empty). */
    val clip: Clip? = null,
    /** A call instead of a text ([id] is the call's, [outgoing] this user called; phase 6). */
    val call: CallEntry? = null,
    /** When the other user read it (this phone's clock as their receipt came; 2026-11-23, hen: a tap on their circle). */
    val readAt: Long? = null,
    /** In a group: who has read it (mine only), and when (this phone's clock as each receipt came). */
    val readBy: Map<String, Long> = emptyMap(),
    /** Edited by its author (2026-11-24, hen): when, on the author's clock; the chat says "edited". */
    val editedAt: Long? = null,
    /** When it reached their phone (this phone's clock as the receipt came; mine, one-to-one). */
    val deliveredAt: Long? = null,
    /** In a group: whose phone has it (mine only), and when (this phone's clock as each receipt came; 2026-11-26, hen). */
    val deliveredTo: Map<String, Long> = emptyMap(),
    /** Deleted by its author (2026-11-24, hen): only "Message deleted" is left of it here. */
    val deleted: Boolean = false,
    /** One of the author's faces instead of words (Expression code + 1; 2026-11-24, hen); 0: a text. */
    val face: Int = 0,
    /** Reactions with faces, by who reacted ("" this user): their Expression code + 1. */
    val reactions: Map<String, Int> = emptyMap(),
    /** Shared pictures, videos or files ([body] is then the caption, or the fallback older apps show; 2026-11-28, hen). */
    val media: MediaContent? = null,
    /** A reply (2026-11-28, hen): the message, or the one picture of it, this answers; shown in a sub-thread under it. */
    val replyTo: ReplyRef? = null,
    /**
     * Its sub-threads folded here to one line each (2026-11-28, hen: "collapse the replies"), by item ("" the whole
     * message's); this phone only.
     */
    val repliesFolded: Set<String> = emptySet(),
    /**
     * Mine, sent pictures first (MediaContent.quiet) from this phone: its caption box was opened here, and the caption
     * (or the pictures alone) hasn't reached the chat yet. Read at start: a box this phone's app was killed with is
     * committed empty then (2026-11-30, hen's S25: Sharon's pictures stayed "writing…" for hours). This phone only.
     */
    val captionHere: Boolean = false,
    /**
     * Theirs, sent pictures first and their caption still open: when its last word came (this phone's clock), with the
     * words so far in [media]'s caption. The box closes [com.chencohen.ptt.media.MediaSharing.CAPTION_IDLE_MS] after
     * this (or after [at]), restart or not. This phone only.
     */
    val captionAt: Long? = null,
    /** Sent quietly or urgent ([Tone]; 2026-12-01, hen): the chat shows 🌙 or 🔔 by its time, on both sides. 0 as always. */
    val tone: Int = 0,
    /**
     * The newest message its writer's phone had in the chat as they wrote it (2026-12-07, hen; [WroteFrom]): what came
     * between that and this one, from others, they hadn't seen. Null: not known (older apps, calls).
     */
    val seen: Seen? = null,
    /**
     * A face its author made for the receiver (FaceGiftContent; 2026-12-07, hen), shown as a card, not words
     * ([FaceGift]); 0: not one.
     */
    val faceGift: Int = 0,
    /**
     * When its writer sent it, on the server's clock (2026-12-07, hen: "when the phone sent the message ... relative to
     * server time so it will feel consistent to everyone"; [ServerClock]): what its bubble shows. [at] is where it is
     * filed: when the server got it, the same on every phone, so every phone has the chat in one order (hen chose "by
     * arrival"). Null: not known (older messages), [at] then.
     */
    val sentAt: Long? = null,
    /**
     * Theirs: when it reached this phone, on the server's clock (2026-12-07, hen: "how can i see the time the message
     * arrived the device? will it be in info?"). Shown in its Info only; null: not known (older messages, mine).
     */
    val arrivedAt: Long? = null,
    /** A push's words sent as a text (2026-12-10, hen): the push they were said in, which its voice chip plays. */
    val voice: VoiceRef? = null,
    /** Sent with "Sound for the next message" ([TextContent.sound], [ChatBeeps]): it beeps even in a busy chat. */
    val sound: Boolean = false,
    /**
     * Theirs, [read] here without their phone being told: a push's words heard here as they came (2026-12-16, hen:
     * "push message shouldn't mark as read"). No badge or notification, but only a delivered receipt, so the writer's
     * ringed face stays on what was opened; the read receipt goes when the chat is read. This phone only.
     */
    val readUntold: Boolean = false,
    /** Sent as a private message (2026-12-22, hen; [PrivateMessages]): covered until the phone's fingerprint or PIN opens it. */
    val secret: Boolean = false,
    /** Where its writer was, or is while it is live (2026-12-31, hen; location/); [body] is what older apps show. */
    val location: com.chencohen.ptt.location.SharedLocation? = null,
    /** What the screens get in place of a private message that isn't open ([PrivateMessages.cover]); never in the store. */
    @kotlinx.serialization.Transient val covered: Boolean = false,
)

/** The time a message's bubble shows: when it was sent, on the server's clock ([TextMessage.sentAt]). */
val TextMessage.shownAt: Long get() = sentAt ?: at

/** How late a message may reach the server before its bubble says so ([lateAt]). */
const val LATE_MS = 60_000L

/**
 * When a message that reached the server late did (2026-12-07, hen chose A in project files send-time/): its bubble's
 * time has (2026-12-07, hen: "use same color and size") "· arrived 10:40" beside it, so a 10:06 under a 10:38 doesn't look like a wrong clock; null
 * when it went on time (or its send time isn't known).
 */
val TextMessage.lateAt: Long? get() = sentAt?.let { sent -> at.takeIf { it - sent >= LATE_MS } }

/** A message of a chat as a writer's phone had it: its [id] and its time there ([TextMessage.at]). */
@Serializable
data class Seen(val id: String, val at: Long)

/**
 * What a reply answers: the message [id] (always a thread's first message: a reply to a reply answers that one's), and
 * [item], the id of one picture, video or file of it, or "" for the whole message. [comment]: in a thread, the reply it
 * answers (2026-12-24: a comment on a live film answers another's); "" none.
 */
@Serializable
data class ReplyRef(val id: String, val item: String = "", val comment: String = "")

/** The push a text's words were said in ([TextMessage.voice]): the burst's [clip] id and its length. */
@Serializable
data class VoiceRef(val clip: String, val durationMs: Long)

/** How a call went, for the chat and the Calls tab. */
enum class CallOutcome {
    /** Someone answered; [CallEntry.durationMs] is how long it ran. */
    ANSWERED,
    MISSED,
    DECLINED,
    /** Nobody answered this phone's call. */
    NO_ANSWER,
    BUSY,
    /** The caller hung up before anyone answered. */
    CANCELLED,
    /** Answered or declined on another phone of this user. */
    ELSEWHERE,
    /** The room couldn't be reached. */
    FAILED,
}

@Serializable
data class CallEntry(
    val video: Boolean,
    val outcome: CallOutcome,
    val durationMs: Long = 0,
    /** Saved on this phone (Save calls): the file's name in the app's calls folder. */
    val savedAs: String? = null,
    /**
     * The server kept this call (someone recorded it): the call's key, base64, which only the phones have, to download
     * and decrypt it later (docs/screens/calls.md, "Playing a kept call"). Null when the server never kept it.
     */
    val keptKey: String? = null,
)

/** What a clip is: a burst said with the Talk button, or a voice message recorded in the composer. */
enum class ClipKind { BURST, VOICE }

/**
 * A clip in a conversation (docs/design.md, "Phase 5a"): [id] is the blob's on the server and the message's, [key]
 * (base64) the AES-256-GCM key only the phones have.
 */
@Serializable
data class Clip(
    val id: String,
    val key: String,
    val kind: ClipKind,
    /** How long it is; 0 until it is whole. */
    val durationMs: Long = 0,
    /** This phone keeps the whole clip (ClipFiles), so it plays without the server. */
    val kept: Boolean = false,
    /** A voice message this phone sent: on the server (PUT /blob) already. */
    val uploaded: Boolean = false,
    /** An incoming clip was played here. */
    val heard: Boolean = false,
    /** Push-to-video: the camera too (TalkVideo). */
    val video: Boolean = false,
    /** An urgent push (2026-11-25, hen). */
    val urgent: Boolean = false,
    /** A push this phone said: what became of it at each listener ("user" to HeardStatus), as they told it. */
    val heardBy: Map<String, Int> = emptyMap(),
    /** Of [heardBy], the volume it played at for each who heard it, 1 to 100 (TalkHeardContent.volume), as they told it. */
    val heardAt: Map<String, Int> = emptyMap(),
    /** Of [heardAt], those who played it as a whisper (TalkHeardContent.whisper; 2026-12-16, hen), as they told it. */
    val heardWhisper: Set<String> = emptySet(),
    /** A push's words, written out on its talker's phone (PushTexts); null: none (yet). */
    val text: String? = null,
    /** When each word of [text] starts, in milliseconds from the clip's start; empty: not known. */
    val textStarts: List<Int> = emptyList(),
    /** An incoming push kept here that was neither played nor heard live when it came: a missed push, shown as its bubble. */
    val missed: Boolean = false,
    /**
     * A push this phone said that the server kept for someone who wasn't in the room (its blobs: audio and video are
     * one each): it shows here as a bubble and deleting it for everyone takes the blobs off the server (2026-12-01, hen).
     */
    val keptBlobs: List<String> = emptyList(),
    /**
     * Sent as a whisper (2026-12-16, hen; Whisper): the level, percent of the listener's full loudness; 0 not. Shown as
     * 🔉 by its time on both sides ([ChatTones.stampOf]), and a listener's phone plays it at most that loud.
     */
    val whisper: Int = 0,
    /**
     * A video push's whole copy as its talker's phone recorded it (2026-12-20, hen: "is it possible that the recipient
     * will get this?"): on the talker's phone, uploaded to /blob/<id> and told; on a listener's, fetched and kept in
     * place of what came through the room.
     */
    val whole: Boolean = false,
)

/** A member of a group as the owner's devices named them: the user and the identity key the owner trusts (base64). */
@Serializable
data class GroupMember(
    val user: String,
    val identityKey: String,
    /** When the owner invited them (GroupMemberContent.since; 0: not known). */
    val since: Long = 0,
)

/**
 * A group this phone's user is in or invited to (docs/design.md, "Groups"). [name], [picture], [members] and [invited]
 * are what the owner's devices said, signed, at [version] (0: nothing from them yet); [serverMembers] and
 * [serverInvited] are the server's list, which only routes. A phone gives its sender key only to [readers].
 */
@Serializable
data class Group(
    val id: String,
    val owner: String,
    val name: String = "",
    /** A small JPEG, base64; null for none. */
    val picture: String? = null,
    val version: Long = 0,
    val members: List<GroupMember> = emptyList(),
    val invited: List<GroupMember> = emptyList(),
    val serverMembers: List<String> = emptyList(),
    val serverInvited: List<String> = emptyList(),
    /** Deleted, or this user left or was taken out: its chat stays, read only. */
    val gone: Boolean = false,
    val createdAt: Long = 0,
    /** The owner's last signed change, as it came (base64): what this phone checks a newer one against. */
    val signedState: String? = null,
    /** This device's current sender key's distribution id; null until the next message makes a new one. */
    val senderKeyId: String? = null,
    /** The devices ("user.device") that have that sender key, with the registration id they had then. */
    val keyHolders: Map<String, Int> = emptyMap(),
    /** The devices a group Send goes to, as the server last listed them ("user.device" to registration id). */
    val devices: Map<String, Int> = emptyMap(),
) {
    /**
     * Who reads the group: the members the owner's devices named, and those they invited who accepted on the server.
     * A user only on the server's list isn't one.
     */
    val readers: List<GroupMember> get() = members + invited.filter { it.user in serverMembers && members.none { m -> m.user == it.user } }

    fun isReader(user: String): Boolean = readers.any { it.user == user }

    fun member(user: String): GroupMember? = readers.firstOrNull { it.user == user } ?: invited.firstOrNull { it.user == user }

    /** This user is asked to join and hasn't answered. */
    fun isInvitation(me: String): Boolean = !gone && me in serverInvited && me !in serverMembers

    val chat: String get() = chatOf(id)

    companion object {
        /** The conversation key of a group's chat: user names have no '#'. */
        fun chatOf(id: String): String = "#$id"

        fun idOf(chat: String): String? = chat.takeIf { it.startsWith("#") }?.substring(1)
    }
}

/**
 * The secret of an Add contact code this phone showed, or of an invite link it made ([viaLink]; [token] is then the
 * invite's code), kept a week past its end so a late pair request is still recognised.
 */
@Serializable
internal data class Invite(
    val secret: String,
    val token: String,
    val expiresAt: Long,
    val madeAt: Long,
    val viaLink: Boolean = false,
    /** The group this invite also puts the friend in, once they joined and paired (2026-12-06, New group by email). */
    val group: String? = null,
) {
    /** Until when a pair request with its secret is taken: a week past whichever is later, made or expired. */
    fun keptUntil(): Long = maxOf(expiresAt, madeAt) + 7 * 24 * 3600_000L
}

/**
 * A Link a phone code this phone showed: its [secret] (base64url, the key it is kept by) and this phone's X25519 key
 * for that linking (base64). Used once; dropped an hour after it expires.
 */
@Serializable
internal data class LinkOffer(
    val secret: String,
    val privateKey: String,
    val publicKey: String,
    val expiresAt: Long,
)

/**
 * This phone scanned a Link a phone code and enrolled with it: it asks [user]'s device [device] for the identity key,
 * with its own X25519 key for that linking (base64), until the answer comes.
 */
@Serializable
internal data class LinkJoin(
    val user: String,
    val device: Int,
    val secret: String,
    val privateKey: String,
    val publicKey: String,
    val startedAt: Long,
)

/** This phone's counters and flags. */
@Serializable
internal data class Meta(
    /** Whose store this is: the server's fingerprint and the user. Another one wipes it. */
    val owner: String? = null,
    /** "user/device" the full key set was uploaded for; another one uploads it again. */
    val uploadedFor: String? = null,
    val nextPrekeyId: Int = 1,
    val nextKyberId: Int = 1,
    val nextSignedId: Int = 1,
    val signedId: Int = 0,
    val signedAt: Long = 0,
    /** Contacts this new install asked for their chat's history, not answered yet (asked again on each start). */
    val historyWanted: Set<String> = emptySet(),
    /** Groups this new install asked their history of (by id), not answered yet (asked again on each start). */
    val groupHistoryWanted: Set<String> = emptySet(),
    /** When this phone last started over with a new identity key (0: never): contacts are waiting for approval. */
    val keyReplacedAt: Long = 0,
    /** The server's clock minus this phone's, as the last accepted Send showed it ([ServerClock]). */
    val serverOffset: Long = 0,
    /** The contact who made this user's picture (FaceGiftContent); "": their own, or none. */
    val faceMadeBy: String = "",
    /** The contact whose made face this user removed; "": none (shared, so they see it on this user's page). */
    val faceRemovedFrom: String = "",
    /** Let contacts make me a face is off (2026-12-07, hen; on by default). */
    val faceGiftsOff: Boolean = false,
    /**
     * This user set or removed their picture on this install: a face from a contact's history (HistoryContent.yourFace)
     * is no longer taken, and having none is said as none.
     */
    val faceSetHere: Boolean = false,
)

/** The shared code's part of the [SecureStore], as JSON values. */
/** A buffered push held for its late key: where and whose, and its packets (base64) with which are audio. */
@kotlinx.serialization.Serializable
internal data class LateHeld(
    val chat: String,
    val from: String,
    val video: Boolean,
    val at: Long,
    val packets: List<String>,
    val audio: List<Boolean>,
)

private const val LATE_KEYS = "late_keys"

/** Not a user (users have no "!"): where a face made for a user waits among the pictures ([MessagingStore.faceGift]). */
private const val FACE_GIFT = "!gift/"
private const val FACE_GIFT_FULL = "!giftfull/"
/** The small copy of a face kept beside its full-size one (FullFaceContent), for phones with older apps. */
private const val SMALL = "~s/"

/** Not a message id (ids have no #): where [MessagingStore.draftUploads] are kept among the media sources. */
private const val DRAFT_UPLOADS = "#drafts"

internal class MessagingStore(val store: SecureStore) {
    /** Every place of the live shares, by message: gone when their message is for good (Messaging's deletes, [removeMessagesOf]). */
    val paths = com.chencohen.ptt.location.PathBook(store)

    private val json = Json { ignoreUnknownKeys = true }

    private fun <T> read(space: String, key: String, serializer: KSerializer<T>): T? =
        store.get(space, key)?.let { decode(serializer, it) }

    private fun <T> write(space: String, key: String, serializer: KSerializer<T>, value: T) =
        store.put(space, key, json.encodeToString(serializer, value).encodeToByteArray())

    private fun <T> decode(serializer: KSerializer<T>, bytes: ByteArray): T? =
        runCatching { json.decodeFromString(serializer, bytes.decodeToString()) }.getOrNull()

    private fun <T> all(space: String, serializer: KSerializer<T>): List<T> = store.entries(space).mapNotNull { decode(serializer, it.second) }

    var meta: Meta
        get() = read(Spaces.META, "meta", Meta.serializer()) ?: Meta()
        set(value) = write(Spaces.META, "meta", Meta.serializer(), value)

    /** What this phone asked the server to back up into Journal (JournalBackup), by file, and for which connection. */
    fun backupMarks(): Map<String, BackupMark> =
        store.entries(Spaces.BACKUP).mapNotNull { (id, bytes) -> decode(BackupMark.serializer(), bytes)?.let { id to it } }.toMap()

    fun putBackupMark(id: String, mark: BackupMark) = write(Spaces.BACKUP, id, BackupMark.serializer(), mark)

    fun removeBackupMark(id: String) = store.remove(Spaces.BACKUP, id)

    fun clearBackupMarks() = store.clear(Spaces.BACKUP)

    var backupJournal: String?
        get() = store.get(Spaces.META, "backup_journal")?.decodeToString()
        set(value) = if (value == null) store.remove(Spaces.META, "backup_journal") else store.put(Spaces.META, "backup_journal", value.encodeToByteArray())

    /** Buffered pushes read before their key came (Talk; 2026-11-26, hen), by burst: kept here, encrypted, until it does. */
    fun lateKey(id: String): LateHeld? = read(LATE_KEYS, id, LateHeld.serializer())

    fun putLateKey(id: String, held: LateHeld) = write(LATE_KEYS, id, LateHeld.serializer(), held)

    fun removeLateKey(id: String) = store.remove(LATE_KEYS, id)

    fun lateKeys(): List<String> = store.keys(LATE_KEYS)

    /** Whether [user]'s phone last said it unpacks an original ([ContentCodec.CAPS_UNPACKS]); null: it never said anything. */
    fun unpacks(user: String): Boolean? = store.get(Spaces.META, "unpacks:$user")?.let { it.firstOrNull() == 1.toByte() }

    /** Keeps what [content] from [user] says of it, so it is known after a restart too. */
    fun noteCaps(user: String, content: Content) {
        if (content.caps and ContentCodec.CAPS_SAID == 0) return
        val unpacks = content.caps and ContentCodec.CAPS_UNPACKS != 0
        if (unpacks(user) != unpacks) store.put(Spaces.META, "unpacks:$user", byteArrayOf(if (unpacks) 1 else 0))
    }

    fun contacts(): List<Contact> = all(Spaces.CONTACTS, Contact.serializer())

    fun contact(user: String): Contact? = read(Spaces.CONTACTS, user, Contact.serializer())

    fun putContact(contact: Contact) = write(Spaces.CONTACTS, contact.user, Contact.serializer(), contact)

    fun removeContact(user: String) = store.remove(Spaces.CONTACTS, user)

    fun requests(): List<PairRequest> = all(Spaces.REQUESTS, PairRequest.serializer())

    fun putRequest(request: PairRequest) = write(Spaces.REQUESTS, request.user, PairRequest.serializer(), request)

    fun removeRequest(user: String) = store.remove(Spaces.REQUESTS, user)

    fun invites(): List<Invite> = all(Spaces.INVITES, Invite.serializer())

    fun putInvite(invite: Invite) = write(Spaces.INVITES, invite.token, Invite.serializer(), invite)

    fun removeInvite(invite: Invite) = store.remove(Spaces.INVITES, invite.token)

    fun linkOffers(): List<LinkOffer> = store.keys(Spaces.LINKS).filter { it != JOIN }.mapNotNull { read(Spaces.LINKS, it, LinkOffer.serializer()) }

    fun putLinkOffer(offer: LinkOffer) = write(Spaces.LINKS, offer.secret, LinkOffer.serializer(), offer)

    fun removeLinkOffer(offer: LinkOffer) = store.remove(Spaces.LINKS, offer.secret)

    var linkJoin: LinkJoin?
        get() = read(Spaces.LINKS, JOIN, LinkJoin.serializer())
        set(value) = if (value == null) store.remove(Spaces.LINKS, JOIN) else write(Spaces.LINKS, JOIN, LinkJoin.serializer(), value)

    /** Messages are keyed by time, so the space's sorted keys are the order they came in. */
    // The messages, kept in memory as well, in the store's order (2026-11-26: every message(id) read and decoded the
    // whole table, so storing one incoming message took 1-5 s and publish() as long again). Writes go to both.
    private val messageLock = SyncLock()
    private var messageCache: MutableMap<String, TextMessage>? = null
    private val keyById = mutableMapOf<String, String>()

    // Each chat's message keys in order, and its list as last handed out (2026-11-28, hen: "the chats should support
    // very very long history"): a write touches only its own chat (a binary search, no sort), and publishing hands out
    // the other chats' lists as they were, so its cost doesn't grow with the history.
    private val keysByUser = mutableMapOf<String, ArrayList<String>>()
    private val listByUser = mutableMapOf<String, List<TextMessage>>()

    private fun messageKey(message: TextMessage) = message.at.toString().padStart(15, '0') + "-" + message.id

    private fun cache(): MutableMap<String, TextMessage> = messageCache ?: run {
        val loaded = mutableMapOf<String, TextMessage>()
        // The whole history in one read of the store (a query per message made a long history slow to open).
        store.entries(Spaces.MESSAGES).forEach { (key, bytes) -> decode(TextMessage.serializer(), bytes)?.let { loaded[key] = it } }
        keyById.clear()
        keysByUser.clear()
        listByUser.clear()
        loaded.forEach { (key, m) ->
            keyById[m.id] = key
            keysByUser.getOrPut(m.user) { ArrayList() }.add(key)
        }
        keysByUser.values.forEach { it.sort() }
        messageCache = loaded
        loaded
    }

    private fun indexed(user: String, key: String) {
        val keys = keysByUser.getOrPut(user) { ArrayList() }
        val at = keys.binarySearch(key)
        if (at < 0) keys.add(-at - 1, key)
        listByUser.remove(user)
    }

    private fun unindexed(user: String, key: String) {
        val keys = keysByUser[user] ?: return
        val at = keys.binarySearch(key)
        if (at >= 0) keys.removeAt(at)
        if (keys.isEmpty()) keysByUser.remove(user)
        listByUser.remove(user)
    }

    fun putMessage(given: TextMessage) = messageLock.locked {
        // A covered copy is for the screens only: kept, it would take the place of the message itself.
        check(!given.covered) { "A covered message isn't kept" }
        val message = given
        val key = messageKey(message)
        write(Spaces.MESSAGES, key, TextMessage.serializer(), message)
        val c = cache()
        // The same message under another time: the old row goes (it was kept twice before).
        keyById[message.id]?.takeIf { it != key }?.let { old ->
            c.remove(old)?.let { unindexed(it.user, old) }
            store.remove(Spaces.MESSAGES, old)
        }
        c[key]?.takeIf { it.user != message.user }?.let { unindexed(it.user, key) }
        c[key] = message
        keyById[message.id] = key
        indexed(message.user, key)
    }

    fun messages(): List<TextMessage> = messageLock.locked { cache().entries.sortedBy { it.key }.map { it.value } }

    /** [user]'s messages, oldest first; the same list object until one of them changes. */
    fun messagesWith(user: String): List<TextMessage> = messageLock.locked { chatList(user) }

    private fun chatList(user: String): List<TextMessage> {
        val c = cache()
        return listByUser[user] ?: keysByUser[user].orEmpty().mapNotNull { c[it] }.also { listByUser[user] = it }
    }

    /** Every chat's messages, oldest first (lists of chats that didn't change are the ones handed out before). */
    fun conversations(): Map<String, List<TextMessage>> = messageLock.locked {
        cache()
        keysByUser.keys.associateWith { chatList(it) }
    }

    fun message(id: String): TextMessage? = messageLock.locked { val c = cache(); keyById[id]?.let { c[it] } }

    fun removeMessage(message: TextMessage) = messageLock.locked {
        val key = keyById[message.id] ?: messageKey(message)
        store.remove(Spaces.MESSAGES, key)
        cache().remove(key)?.let { unindexed(it.user, key) }
        keyById.remove(message.id)
    }

    fun removeMessagesOf(user: String) = messageLock.locked {
        val c = cache()
        keysByUser[user].orEmpty().toList().forEach { key ->
            store.remove(Spaces.MESSAGES, key)
            c.remove(key)?.let {
                keyById.remove(it.id)
                if (it.location != null) paths.remove(it.id)
            }
        }
        keysByUser.remove(user)
        listByUser.remove(user)
    }

    /** [user]'s picture (this user's own: ""), a small WebP with a clear background; null: none. */
    fun picture(user: String): ByteArray? = store.get(Spaces.PICTURES, user)

    /** Which picture [user] has (this user's own: ""); null: none. */
    fun pictureId(user: String): String? = store.get(Spaces.PICTURE_IDS, user)?.decodeToString()

    /** Every user with a picture here, with its id. */
    fun pictureIds(): Map<String, String> = store.keys(Spaces.PICTURE_IDS).associateWith { pictureId(it).orEmpty() }

    fun putPicture(user: String, id: String, bytes: ByteArray, faces: Map<Int, ByteArray> = emptyMap()) {
        removeFaces(user)
        removeSmall(user)
        store.put(Spaces.PICTURES, user, bytes)
        for ((code, image) in faces) store.put(Spaces.PICTURES, "$user#$code", image)
        store.put(Spaces.PICTURE_IDS, user, id.encodeToByteArray())
    }

    fun removePicture(user: String) {
        removeFaces(user)
        removeSmall(user)
        store.remove(Spaces.PICTURES, user)
        store.remove(Spaces.PICTURE_IDS, user)
    }

    /** [user]'s face in expression [code] (the Expression code); null: none. */
    fun face(user: String, code: Int): ByteArray? = store.get(Spaces.PICTURES, "$user#$code")

    /** The expressions [user] has faces for. */
    fun faceCodes(user: String): List<Int> = store.keys(Spaces.PICTURES).filter { it.startsWith("$user#") }.mapNotNull { it.substringAfter('#').toIntOrNull() }.sorted()

    /**
     * [user]'s full-size face [code] (FullFaceContent.MAIN: the picture itself), lossless (2026-12-15, hen), in place
     * of the small one, which is kept beside it for phones with older apps. A face not in the picture is skipped.
     */
    fun putFullFace(user: String, code: Int, bytes: ByteArray) {
        val key = if (code == FullFaceContent.MAIN) user else "$user#$code"
        val small = store.get(Spaces.PICTURES, key) ?: return
        if (store.get(Spaces.PICTURES, "$SMALL$key") == null) store.put(Spaces.PICTURES, "$SMALL$key", small)
        store.put(Spaces.PICTURES, key, bytes)
    }

    /** [user]'s picture as sent inline (ProfileContent, FaceGiftContent): the small copy when a full-size one is here. */
    fun smallPicture(user: String): ByteArray? = store.get(Spaces.PICTURES, "$SMALL$user") ?: picture(user)

    /** [user]'s face [code] as sent inline: the small copy when a full-size one is here. */
    fun smallFace(user: String, code: Int): ByteArray? = store.get(Spaces.PICTURES, "$SMALL$user#$code") ?: face(user, code)

    /** [user]'s full-size faces here, by code (FullFaceContent.MAIN: the picture). */
    fun fullFaces(user: String): Map<Int, ByteArray> = store.keys(Spaces.PICTURES).mapNotNull { k ->
        when {
            k == "$SMALL$user" -> FullFaceContent.MAIN
            k.startsWith("$SMALL$user#") -> k.substringAfter("$SMALL$user#").toIntOrNull()
            else -> null
        }
    }.mapNotNull { code -> (if (code == FullFaceContent.MAIN) picture(user) else face(user, code))?.let { code to it } }.toMap()

    private fun removeSmall(user: String) {
        store.keys(Spaces.PICTURES).filter { it == "$SMALL$user" || it.startsWith("$SMALL$user#") }.forEach { store.remove(Spaces.PICTURES, it) }
    }

    /** The full-size faces of the face this user last made for [user], sent after it (FullFaceContent). */
    internal fun faceGiftFull(user: String): Map<Int, ByteArray> = store.keys(Spaces.PICTURES).filter { it.startsWith("$FACE_GIFT_FULL$user#") }
        .mapNotNull { k -> k.substringAfterLast('#').toIntOrNull()?.let { c -> store.get(Spaces.PICTURES, k)?.let { c to it } } }.toMap()

    internal fun putFaceGiftFull(user: String, faces: Map<Int, ByteArray>) {
        store.keys(Spaces.PICTURES).filter { it.startsWith("$FACE_GIFT_FULL$user#") }.forEach { store.remove(Spaces.PICTURES, it) }
        for ((code, bytes) in faces) store.put(Spaces.PICTURES, "$FACE_GIFT_FULL$user#$code", bytes)
    }

    private fun removeFaces(user: String) {
        store.keys(Spaces.PICTURES).filter { it.startsWith("$user#") }.forEach { store.remove(Spaces.PICTURES, it) }
    }

    /** The face this user last made for [user] (FaceGiftContent), kept until it went, for its send to be tried again. */
    internal fun faceGift(user: String): FaceGiftContent? = store.get(Spaces.PICTURES, "$FACE_GIFT$user")?.let(FaceGiftContent::decode)

    internal fun putFaceGift(user: String, gift: FaceGiftContent?) {
        if (gift == null) store.remove(Spaces.PICTURES, "$FACE_GIFT$user")
        else store.put(Spaces.PICTURES, "$FACE_GIFT$user", gift.encode())
    }

    /** The id of this user's picture last sent to [chat] (a contact or a group), or NO_PICTURE; null: never. */
    fun pictureSent(chat: String): String? = store.get(Spaces.PICTURE_SENT, chat)?.decodeToString()

    fun putPictureSent(chat: String, id: String) = store.put(Spaces.PICTURE_SENT, chat, id.encodeToByteArray())

    /**
     * Where the original of shared item [item] of message [message] is on this phone (a content URI this phone sent
     * it from; the app holds the permission to read it, and keeps no copy; 2026-11-27, hen).
     */
    fun mediaSource(message: String, item: String): String? = store.get(Spaces.MEDIA_SOURCES, "$message/$item")?.decodeToString()

    fun putMediaSource(message: String, item: String, source: String) = store.put(Spaces.MEDIA_SOURCES, "$message/$item", source.encodeToByteArray())

    /** The messages with an item kept under its id and [suffix] ([putMediaSource]). */
    fun mediaSourcesEnding(suffix: String): Set<String> = store.keys(Spaces.MEDIA_SOURCES).filter { it.endsWith(suffix) }.mapTo(HashSet()) { it.substringBefore('/') }

    fun removeMediaSource(message: String, item: String) = store.remove(Spaces.MEDIA_SOURCES, "$message/$item")

    /**
     * Previews a draft (not sent yet) put on the server, blob to chat (2026-12-06, hen: "yes", clean them up): a draft
     * lives only in memory, so one the app was closed with is found here on the next start, and its files deleted.
     */
    fun draftUploads(): Map<String, String> = store.keys(Spaces.MEDIA_SOURCES).filter { it.startsWith("$DRAFT_UPLOADS/") }
        .associate { key -> key.removePrefix("$DRAFT_UPLOADS/") to (store.get(Spaces.MEDIA_SOURCES, key)?.decodeToString() ?: "") }

    fun putDraftUpload(blob: String, chat: String) = putMediaSource(DRAFT_UPLOADS, blob, chat)

    fun removeDraftUpload(blob: String) = removeMediaSource(DRAFT_UPLOADS, blob)

    fun groups(): List<Group> = all(Spaces.GROUPS, Group.serializer())

    fun group(id: String): Group? = read(Spaces.GROUPS, id, Group.serializer())

    fun putGroup(group: Group) = write(Spaces.GROUPS, group.id, Group.serializer(), group)

    fun removeGroup(id: String) {
        store.remove(Spaces.GROUPS, id)
        removeMessagesOf(Group.chatOf(id))
    }

    private companion object {
        const val JOIN = "join"
    }
}
