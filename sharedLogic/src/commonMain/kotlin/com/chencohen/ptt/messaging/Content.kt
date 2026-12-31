@file:OptIn(ExperimentalSerializationApi::class)

package com.chencohen.ptt.messaging

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber

// What travels inside the ciphertext of an envelope (docs/design.md, "Inside an envelope"): one protobuf message,
// padded to a multiple of 160 bytes before it is encrypted, so the server can't tell a pair request from a text by
// its size. Only the phones read it; the server's ptt.proto doesn't know it. Version 1: new kinds get new field numbers
// and an old phone skips what it doesn't know.

/** One message between phones. Exactly one of the kinds is set; [destination] only on copies to the sender's own devices. */
@Serializable
internal data class Content(
    @ProtoNumber(1) val pairRequest: PairRequestContent? = null,
    @ProtoNumber(2) val text: TextContent? = null,
    /** To the sender's own other phones only: what that phone now knows of a contact. */
    @ProtoNumber(3) val contact: ContactSyncContent? = null,
    /** Delivered or read: the ids of texts this phone got. */
    @ProtoNumber(4) val receipt: ReceiptContent? = null,
    /** The sender is typing (or stopped). Sent with PUSH_NONE: never wakes a phone. */
    @ProtoNumber(5) val typing: TypingContent? = null,
    /** From the group's owner's devices: the group as it is now, signed by the owner's identity key. */
    @ProtoNumber(6) val groupChange: GroupChangeContent? = null,
    /** A device's sender key for a group, to members the owner's devices named only. */
    @ProtoNumber(7) val senderKey: SenderKeyContent? = null,
    /** Inside a group message (a SENDER_KEY_MESSAGE): the group it is for, which must be the envelope's. */
    @ProtoNumber(8) val group: String = "",
    /** The "clip start" message of a talk burst, or a voice message: the clip's id and key (phase 5a). */
    @ProtoNumber(9) val clip: ClipContent? = null,
    /** The sender device's key for its live audio in the conversation's talk room (phase 5b). */
    @ProtoNumber(10) val talkKey: TalkKeyContent? = null,
    /** A video call's signalling: invite, answer, hang-up (phase 6). */
    @ProtoNumber(11) val call: CallContent? = null,
    /** On a copy for the sender's own other devices: the user the message went to. */
    @ProtoNumber(15) val destination: String = "",
    /** What the sending phone can play (ContentCodec.CAPS_*), on every message, end to end; 0: not said. */
    @ProtoNumber(16) val caps: Int = 0,
    /** "Here": the sender has this chat's Talk screen or reply bubble open now (true) or closed it (false). */
    @ProtoNumber(17) val here: HereContent? = null,
    /** The sender's own profile for a paired contact (their email, which they chose to share). */
    @ProtoNumber(18) val profile: ProfileContent? = null,
    /** A sent text edited (2026-11-24, hen), or being edited live. Older apps skip the field. */
    @ProtoNumber(19) val edit: EditContent? = null,
    /** The author deleted their message for everyone (2026-11-24, hen). Older apps skip the field. */
    @ProtoNumber(20) val delete: DeleteContent? = null,
    /** The sender has this chat open and in view, or left it ([ViewingContent]); live only. Older apps skip it. */
    @ProtoNumber(21) val viewing: ViewingContent? = null,
    /** A reaction with one of the sender's faces to a message (2026-11-24, hen). Older apps skip it. */
    @ProtoNumber(22) val reaction: ReactionContent? = null,
    /**
     * The sender wants the floor of this chat while someone holds it (2026-11-24, hen: "both live"): they are live,
     * waiting their turn; false when they stopped. Live only. Older apps skip it.
     */
    @ProtoNumber(23) val liveWaiting: ViewingContent? = null,
    /**
     * The sender opened this chat ([ViewingContent.open]; again every few minutes while it stays open) or left it
     * (2026-11-24, hen): the phone joins the chat's talk room quietly, so a push that follows starts at once. Pushed
     * as PUSH_WARM when open. Older apps skip it.
     */
    @ProtoNumber(24) val warm: ViewingContent? = null,
    /**
     * Both live became a call in the talk room itself (2026-11-25, hen: "instant"): both microphones (and cameras, if
     * live) stay open there until either ends it ([ViewingContent.open] false). Older apps skip it.
     */
    @ProtoNumber(25) val roomCall: ViewingContent? = null,
    /**
     * What became of the talker's push here (2026-11-25, hen: "who can hear you"): heard, or saved and why
     * (HeardStatus). To the talker only, live only. Older apps skip it.
     */
    @ProtoNumber(26) val talkHeard: TalkHeardContent? = null,
    /** The sender's phone's app version (2026-11-27, hen: "see what version the contact uses"). Older apps send none. */
    @ProtoNumber(27) val about: AboutContent? = null,
    /**
     * The chat colours the sender chose for our one-to-one chat (2026-11-27, hen: "when choosing colors on contact
     * screen sync it with other person phone so same person will be as the same color on both phone"), in the
     * sender's words: its [ColorsContent.mine] is the sender's bubbles, so it is "their messages" here. Older apps skip it.
     */
    @ProtoNumber(28) val colors: ColorsContent? = null,
    /**
     * Shared pictures, videos or files (2026-11-28, hen; docs/design.md, "Sharing media"): each with its own key, its
     * previews on the server, and its original kept on the sending phone until someone asks. Sent with a [text]
     * fallback ("Photo") that older apps show; newer apps show [media] and ignore that text.
     */
    @ProtoNumber(29) val media: MediaContent? = null,
    /** Asks the phone that shared an item for a part of it (its original, or a preview at this phone's width). */
    @ProtoNumber(30) val mediaRequest: MediaRequestContent? = null,
    /** The sharing phone's answer to [mediaRequest], to the whole chat: where the part is now, or why it can't come. */
    @ProtoNumber(31) val mediaReply: MediaReplyContent? = null,
    /**
     * A new install asks a contact's phone for their chat's history (2026-11-28, hen: "make it resilient by requesting
     * history from the peer"). Older apps skip it.
     */
    @ProtoNumber(32) val historyRequest: HistoryRequestContent? = null,
    /** One part of a chat's history, sent back for a [historyRequest]. */
    @ProtoNumber(33) val history: HistoryContent? = null,
    /**
     * What the sending phone holds of shared items (2026-11-28, hen: "monitor who have what in a smart way, so the app
     * could clear its cache but make sure all the original images exist somewhere"), to the chat; or asks for that.
     * Older apps skip it.
     */
    @ProtoNumber(34) val holdings: HoldingsContent? = null,
    /**
     * A message its author deleted, or took an item out of, and then undid within the Undo's seconds (2026-11-28, hen:
     * "delete them from other peer instantly", with the Undo putting it back). Older apps skip it.
     */
    @ProtoNumber(35) val restore: RestoreContent? = null,
    /**
     * The message (or the one picture of it) this [text] answers (2026-11-28, hen: "reply on a message or a specific
     * image", shown as a sub-thread under it). Older apps skip it and show the reply as a plain message.
     */
    @ProtoNumber(36) val replyTo: ReplyToContent? = null,
    /**
     * The sender dismissed this chat's pushes for [TalkDismissContent.seconds] from now, or ended that early (0)
     * (2026-11-29, hen: "i want to see that i was dismissed so i will not send more audio"). Older apps skip it.
     */
    @ProtoNumber(37) val talkDismissed: TalkDismissContent? = null,
    /**
     * The sender ended the call in this chat (2026-11-30, hen: End call, "just end the call with her, not mutes her"):
     * the receiver's own hands-free there ends too, and it shows who hung up. Nothing is muted. Older apps skip it.
     */
    @ProtoNumber(38) val talkHungUp: TalkHungUpContent? = null,
    // 39 was the words of a push sent between phones (2026-11-30, dropped 2026-12-01: each phone writes its own).
    /**
     * The sender's battery, to a chat they share it with (2026-11-30, hen; Battery.kt), or that they stopped sharing it.
     * Older apps skip it.
     */
    @ProtoNumber(40) val battery: BatteryContent? = null,
    // 41 was an ask for the receiver's battery (2026-12-01, dropped 2026-12-05: it goes through the talk room).
    /**
     * The sender's phone can't open a group message of the receiver's: it asks for their sender key again (2026-12-04,
     * hen: Sharon's key was dropped on hen's phone as she joined, and nothing she sent to the group ever opened there).
     * Older apps skip it.
     */
    @ProtoNumber(42) val senderKeyRequest: SenderKeyRequestContent? = null,
    /**
     * The sender shows the receiver's battery in their chat header, or stopped (2026-12-05, hen; Battery.kt): the
     * receiver sends it through the talk room while both are in it. Older apps skip it.
     */
    @ProtoNumber(43) val batteryWant: BatteryWantContent? = null,
    /**
     * The sender is home or driving now, or neither (2026-12-05, hen; Status.kt): only to a contact they share it
     * with, and only the word and since when, never where. Queued, never a push. Older apps skip it.
     */
    @ProtoNumber(44) val status: StatusContent? = null,
    /**
     * A face the sender made for the receiver, who had none (2026-12-07, hen: "a way to set someone else's face if he
     * hasn't generated one"): the receiver's phone takes it as their own picture, unless they have their own or turned
     * Let contacts make me a face off. Sent with a [text] that older apps show. Older apps skip it.
     */
    @ProtoNumber(45) val faceGift: FaceGiftContent? = null,
    /**
     * The sender and the receiver are next to each other now, or not any more (2026-12-10, hen; talk/Together.kt):
     * neither phone plays the other's voice. Queued, never a push. Older apps skip it.
     */
    @ProtoNumber(46) val together: com.chencohen.ptt.talk.TogetherContent? = null,
    /**
     * The volume a push from the receiver plays at here now (PeerVolume.kt; 2026-12-13, hen), in answer to their
     * entering the chat (ViewingContent) or as it changes while they are in it. Queued, never a push. Older apps skip it.
     */
    @ProtoNumber(47) val talkVolume: VolumeContent? = null,
    /**
     * One full-size face (FullFaceContent; 2026-12-15, hen: lossless), after the profile or face gift that carried its
     * small copy: one per message, as a full set doesn't fit in one. Older apps skip it and keep the small ones.
     */
    @ProtoNumber(48) val fullFace: FullFaceContent? = null,
    /**
     * The sender's "Tell me when" asks in this chat (TellAskContent; 2026-12-17, hen: "how come the client know when
     * message arrives or read? the server need to notify no?"): the receiver's phone sends the receipt that answers one
     * with a wake-up for the sender. Queued, never a push. Older apps skip it, and the ask fires when the sender's phone
     * next connects.
     */
    @ProtoNumber(49) val tellAsk: TellAskContent? = null,
    /**
     * The sender watches a live film of this chat (WatchingContent; 2026-12-22, hen: "see each user that viewing with the
     * delay"), for the phone that films it. Live only. Older apps skip it.
     */
    @ProtoNumber(50) val watching: WatchingContent? = null,
    /**
     * A private message (2026-12-22, hen; [PrivateMessages]), or an edit or a restore of one: what it says is here and
     * not in its usual fields ([sealed]), so an app from before private messages has only a line that asks for an update,
     * never the words on its screen or in its notification. [ContentCodec.decode] puts it back in those fields.
     */
    @ProtoNumber(51) val privately: PrivateContent? = null,
    /** A photo joins the sender's message ([PhotosContent]; 2026-12-28, hen), or they are taking more for it. Older apps skip it. */
    @ProtoNumber(52) val photos: PhotosContent? = null,
    /**
     * How a push from the receiver would play on the sender's phone now (PeerPhone.kt; 2026-12-31, hen), in answer to
     * their opening the chat ([warm]), or as it changes while they are in it. Live only. Older apps skip it.
     */
    @ProtoNumber(53) val phone: PhoneContent? = null,
    /**
     * Where the sender is (2026-12-31, hen; location/, docs/screens/location.md), with a [text] of its numbers that older
     * apps show; live until its time when it was sent so.
     */
    @ProtoNumber(54) val location: com.chencohen.ptt.location.LocationContent? = null,
    /**
     * A location message of the sender's as it is now: a sharper place, live or longer, over (queued, never a push), or a
     * live share's next place (live only). Older apps skip it.
     */
    @ProtoNumber(55) val place: com.chencohen.ptt.location.LocationContent? = null,
    /** The sender has this chat's map open, or closed it: whoever shares there sends each second meanwhile. Live only. Older apps skip it. */
    @ProtoNumber(56) val mapOpen: ViewingContent? = null,
    /** How close the sender is to the receiver's live share: only that, never where. Live only. Older apps skip it. */
    @ProtoNumber(57) val near: com.chencohen.ptt.location.NearContent? = null,
    /** Asks for what the sender lacks of the path of a live share of the receiver's (location/PathBook), and some of it. Queued, never a push. Older apps skip both. */
    @ProtoNumber(58) val pathAsk: com.chencohen.ptt.location.PathAskContent? = null,
    @ProtoNumber(59) val path: com.chencohen.ptt.location.PathContent? = null,
    /**
     * The chat's meeting (2026-12-31, hen; location/meet): its point, whose phone works it out, that it is over. What changes in it
     * is queued, that its planner is there is live only; never a push. Older apps skip it.
     */
    @ProtoNumber(60) val meet: com.chencohen.ptt.location.meet.MeetContent? = null,
    /** The sender's own way to that point, and how much is left of it. Live only. Older apps skip it. */
    @ProtoNumber(61) val meetWay: com.chencohen.ptt.location.meet.MeetWayContent? = null,
) {
    /** This content as it goes out for a private message: what it says moved into [privately]. */
    fun sealed(): Content {
        if (privately != null) return this
        return copy(
            text = text?.copy(body = PrivateContent.OLDER_APPS, face = 0), media = null, edit = null, location = null,
            restore = restore?.copy(body = PrivateContent.OLDER_APPS, face = 0, media = null, location = null),
            privately = PrivateContent(text?.body.orEmpty(), text?.face ?: 0, media, edit, restore, location),
        )
    }

    /** What [sealed] moved, back in its usual fields; [privately] stays, saying that it is private. */
    fun unsealed(): Content {
        val inside = privately ?: return this
        return copy(
            text = text?.copy(body = inside.body, face = inside.face), media = inside.media, edit = inside.edit ?: edit,
            restore = inside.restore ?: restore, location = inside.location,
        )
    }
}

/** What a private message, an edit or a restore of one says ([Content.privately]). */
@Serializable
internal data class PrivateContent(
    @ProtoNumber(1) val body: String = "",
    @ProtoNumber(2) val face: Int = 0,
    @ProtoNumber(3) val media: MediaContent? = null,
    @ProtoNumber(4) val edit: EditContent? = null,
    @ProtoNumber(5) val restore: RestoreContent? = null,
    @ProtoNumber(6) val location: com.chencohen.ptt.location.LocationContent? = null,
) {
    companion object {
        /** What an app from before private messages shows in place of one. */
        const val OLDER_APPS = "הודעה פרטית. צריך לעדכן את Talk כדי לפתוח אותה.\nPrivate message. Update Talk to open it."
    }
}

/**
 * More photos for the sender's message [id] (a photo series, or photos taken while filming live; 2026-12-28, hen: "each
 * image to upload instantly to the same message"). With an [item] it joins the message, kept as any message. Without one,
 * live only: the sender is [taking] more photos for it now, said every 20 s, or no longer. A field of its own and not an
 * [EditContent]: an app from before it would take an edit it doesn't know as an emptied caption.
 */
@Serializable
internal data class PhotosContent(
    @ProtoNumber(1) val id: String = "",
    @ProtoNumber(2) val item: AttachmentContent? = null,
    @ProtoNumber(3) val taking: Boolean = false,
)

/**
 * Where in the live film of message [id] the sender is: at [atMs] of it, [moving] on by itself, or [paused], or [gone]. Said
 * when that changes and every ten seconds; only from those who show when they're online.
 */
@Serializable
internal data class WatchingContent(
    @ProtoNumber(1) val id: String = "",
    @ProtoNumber(2) val atMs: Long = 0,
    @ProtoNumber(3) val moving: Boolean = false,
    @ProtoNumber(4) val paused: Boolean = false,
    @ProtoNumber(5) val gone: Boolean = false,
    /** How much of the film's file the sender's phone has downloaded so far, in bytes; null: an app that doesn't say. */
    @ProtoNumber(6) val got: Long? = null,
    /** Which film of the message, as one can hold a few (a photo series, 2026-12-28); "": an app from before. */
    @ProtoNumber(7) val item: String = "",
)

/**
 * The sender's "Tell me when" asks in this chat as they are now (TellWhen): [arrives] (It arrives, waiting for some of
 * [ids]) and [reads] (Dana reads), for the sender's messages [ids] (oldest first; at most [MAX_IDS], the newest). Both
 * false: forget them. The
 * receiver's phone answers [arrives] at once with a delivered receipt for the ids it holds, and sends its next read
 * receipt that covers the newest of them with the same wake-up (a push of kind message for the sender alone). Nothing
 * of it is shown on the receiver's phone.
 *
 * Since 2026-12-17 the server watches for It arrives (watchArrival, ARRIVED) and this app always sends [arrives] false;
 * the field and the answer to it stay, for asks from phones on the build before (PR 400).
 */
@Serializable
internal data class TellAskContent(
    @ProtoNumber(1) val arrives: Boolean = false,
    @ProtoNumber(2) val reads: Boolean = false,
    @ProtoNumber(3) val ids: List<String> = emptyList(),
) {
    companion object {
        const val MAX_IDS = 100
    }
}

/**
 * A full-size, lossless face ([image], WebP) of picture [pictureId]: the picture itself ([code] [MAIN]) or one of its
 * expressions (an Expression code). Taken only by a phone holding that picture, in place of its small copy.
 */
@Serializable
internal data class FullFaceContent(
    @ProtoNumber(1) val pictureId: String = "",
    @ProtoNumber(2) val code: Int = MAIN,
    @ProtoNumber(3) val image: ByteArray = ByteArray(0),
) {
    override fun equals(other: Any?): Boolean = other is FullFaceContent && pictureId == other.pictureId && code == other.code && image.contentEquals(other.image)
    override fun hashCode(): Int = pictureId.hashCode() * 31 + code

    companion object {
        const val MAIN = FullFaces.MAIN
    }
}

/** The code of the picture itself among its full-size faces (an expression's is its Expression code). */
object FullFaces {
    const val MAIN = -1
}

/** A drawn face for the receiver ([picture], a small WebP with a clear background) and its expressions ([faces]). */
@Serializable
internal data class FaceGiftContent(
    @ProtoNumber(1) val picture: ByteArray = ByteArray(0),
    @ProtoNumber(2) val faces: List<FaceImage> = emptyList(),
) {
    override fun equals(other: Any?): Boolean = other is FaceGiftContent && picture.contentEquals(other.picture) && faces == other.faces
    override fun hashCode(): Int = picture.size

    fun encode(): ByteArray = ProtoBuf.encodeToByteArray(serializer(), this)

    companion object {
        fun decode(bytes: ByteArray): FaceGiftContent? = runCatching { ProtoBuf.decodeFromByteArray(serializer(), bytes) }.getOrNull()
    }
}

/** The call in this chat was ended by the sender. */
@Serializable
internal data class TalkHungUpContent(@ProtoNumber(1) val ended: Boolean = true)

/** Pushes in this chat are dismissed by the sender for [seconds] more (0: no longer). */
@Serializable
internal data class TalkDismissContent(@ProtoNumber(1) val seconds: Int = 0)

/** What a reply answers: a message's [id], and one item of it ([item], an attachment's id) or the whole ("" ). [comment]: the reply in its thread it answers; older apps skip it. */
@Serializable
internal data class ReplyToContent(@ProtoNumber(1) val id: String = "", @ProtoNumber(2) val item: String = "", @ProtoNumber(3) val comment: String = "")

internal fun ReplyRef.toContent() = ReplyToContent(id, item, comment)
internal fun ReplyToContent.toRef(): ReplyRef? = id.takeIf { it.isNotEmpty() }?.let { ReplyRef(it, item, comment) }

/** One message of shared items: its [id] (the message's), when it was sent, a caption, and up to 30 items. */
@Serializable
data class MediaContent(
    @ProtoNumber(1) val id: String = "",
    @ProtoNumber(2) val sentAt: Long = 0,
    @ProtoNumber(3) val caption: String = "",
    @ProtoNumber(4) val items: List<AttachmentContent> = emptyList(),
    /**
     * Sent before its caption (2026-11-28, hen: "first send the pictures, then write the text"): it comes in without a
     * notification; the caption, an [EditContent] with `notify`, notifies. Older apps skip it.
     */
    @ProtoNumber(5) val quiet: Boolean = false,
    /**
     * How long the server keeps its previews and original: [FOREVER] (2026-11-28, hen: "keep forever everything"; the
     * server's 1 TB lets the least fetched go), or 0 from older apps: 30 days. A phone that got it lets its previews go
     * from the cache while the server has them.
     */
    @ProtoNumber(6) val keepDays: Int = 0,
) {
    companion object {
        const val FOREVER = -1
    }
}

/**
 * One shared item. [key] (32 random bytes) encrypts its parts (MediaCrypto); [sha256] is of the untouched original,
 * which the receiver checks, and is also the item's id on the sender's Journal server (the next phase). Sizes are the
 * upright picture's. The place and time taken come from the original's EXIF; each phone names the place itself, in
 * its own language, from [latE7]/[lonE7].
 */
@Serializable
data class AttachmentContent(
    @ProtoNumber(1) val id: String = "",
    /** One of [MediaKind]. */
    @ProtoNumber(2) val kind: Int = 0,
    @ProtoNumber(3) val key: ByteArray = ByteArray(0),
    @ProtoNumber(4) val sha256: ByteArray = ByteArray(0),
    @ProtoNumber(5) val size: Long = 0,
    @ProtoNumber(6) val mime: String = "",
    @ProtoNumber(7) val name: String = "",
    @ProtoNumber(8) val width: Int = 0,
    @ProtoNumber(9) val height: Int = 0,
    @ProtoNumber(10) val durationMs: Long = 0,
    /** When it was taken (ms since 1970, UTC) and that place's offset from UTC in minutes; 0: not known. */
    @ProtoNumber(11) val takenAt: Long = 0,
    @ProtoNumber(12) val takenOffsetMin: Int = 0,
    /** Where it was taken, in degrees times 10^7; [hasPlace] says whether they are set. */
    @ProtoNumber(13) val latE7: Int = 0,
    @ProtoNumber(14) val lonE7: Int = 0,
    @ProtoNumber(15) val hasPlace: Boolean = false,
    /** Its previews (JPEG XL), one per receiving screen width: a picture's, or a video's first frame. */
    @ProtoNumber(16) val previews: List<PartContent> = emptyList(),
    /** Not sent (a video's first frame is in [previews]). */
    @ProtoNumber(17) val poster: PartContent? = null,
    /** The sender's device that holds the original: only it answers a [MediaRequestContent]. */
    @ProtoNumber(18) val originDevice: Int = 0,
    /** A ThumbHash, about 25 bytes, drawn while the preview downloads. */
    @ProtoNumber(19) val thumb: ByteArray = ByteArray(0),
    /** Words written above this picture in the message (2026-11-28, hen: "add text above any image"). */
    @ProtoNumber(20) val text: String = "",
    /**
     * A picture's composition (2026-11-28, hen: "pick the composition of an image"): its previews show only this part
     * of the original, which [width] and [height] still describe; opening it shows the whole original. Null: all of it.
     */
    @ProtoNumber(21) val crop: CropContent? = null,
    /**
     * A video's preview (2026-11-28, hen): the whole video in 1080p HEVC at 3 Mbit/s, its own frame rate and HDR, an
     * MP4, played muted in the chat. Null: a picture, a video too long for one, or from an older app.
     */
    @ProtoNumber(22) val clip: PartContent? = null,
    /**
     * Kept on this phone only, never sent: while someone else's new [crop] waits for the sender's phone to make its
     * previews (2026-11-29, hen: "every user in the chat can edit the crop image of a message"), the composition the
     * previews it has were made for ([CropContent] with nothing trimmed: the whole picture). The chat shows [crop] cut
     * from them meanwhile. Null: the previews are [crop]'s.
     */
    @ProtoNumber(23) val previewCrop: CropContent? = null,
    /**
     * A film sent while it is filmed (Film live; hen, 2026-12-21): [clip] is then the live film, [PartContent.growing] while
     * it is filmed, and this says how to watch it from anywhere. When it ends an [EditContent.item] says so.
     */
    @ProtoNumber(24) val live: LiveContent? = null,
    /**
     * When its sender chose it to show first among the pictures taken close to it (2026-12-31, hen: "choose the main image
     * that will be shown"; PictureGroups), ms since 1970; 0: never. The latest chosen of a group is its main one. An
     * [EditContent.item] carries it, which an older app takes for one that changes nothing.
     */
    @ProtoNumber(25) val mainAt: Long = 0,
    /**
     * Whether it is one group with the item before it (2026-12-31, hen: "i want to be able to manually grouping more images
     * in that massage or split group"; PictureGroups): [BY_TIME] as the times they were taken say, [JOINED] or [APART] as the
     * sender chose. An older app doesn't know it.
     */
    @ProtoNumber(26) val together: Int = BY_TIME,
    /** When [together] was chosen, ms since 1970; 0: never. The latest wins. */
    @ProtoNumber(27) val togetherAt: Long = 0,
    /**
     * How its sender wants it in the chat (2026-12-31, hen: "make the auto crop to square in the center of the image optional";
     * ChatShape): [BY_PHONE] as each phone's own switch says, [SQUARE] or [WHOLE] for everyone. An older app doesn't know it.
     */
    @ProtoNumber(28) val shape: Int = BY_PHONE,
    /** When [shape] was chosen, ms since 1970; 0: never. The latest wins. */
    @ProtoNumber(29) val shapeAt: Long = 0,
) {
    /** The composition the previews on this phone show (null: the whole picture). */
    val drawnCrop: CropContent? get() = if (previewCrop != null) previewCrop.clean() else crop

    /** Every sealed file of it that a message names: the previews, the poster and the video's clip. */
    val parts: List<PartContent> get() = previews + listOfNotNull(poster, clip, live?.index)

    /** What goes up with the message: the previews and the video's clip. A live film goes up by itself, until it is whole. */
    val uploaded: List<PartContent> get() = previews + if (clip?.growing == true) emptyList() else listOfNotNull(clip, live?.index)

    /** It is being filmed now, as far as this phone knows. */
    val filmedNow: Boolean get() = live != null && live.endedAt == 0L

    /** The height of what the chat shows of it: the original's, less what [crop] trims. */
    val shownHeight: Int get() = crop?.let { (height.toLong() * it.kept / CropContent.WHOLE).toInt().coerceAtLeast(1) } ?: height

    /** The width of what the chat shows of it: the original's, less what [crop] trims off its sides. */
    val shownWidth: Int get() = crop?.let { (width.toLong() * it.keptWidth / CropContent.WHOLE).toInt().coerceAtLeast(1) } ?: width

    override fun equals(other: Any?): Boolean = other is AttachmentContent && id == other.id && kind == other.kind &&
        key.contentEquals(other.key) && sha256.contentEquals(other.sha256) && size == other.size && mime == other.mime &&
        name == other.name && width == other.width && height == other.height && durationMs == other.durationMs &&
        takenAt == other.takenAt && takenOffsetMin == other.takenOffsetMin && latE7 == other.latE7 &&
        lonE7 == other.lonE7 && hasPlace == other.hasPlace && previews == other.previews && poster == other.poster &&
        originDevice == other.originDevice && thumb.contentEquals(other.thumb) && text == other.text &&
        crop == other.crop && clip == other.clip && previewCrop == other.previewCrop && live == other.live && mainAt == other.mainAt &&
        together == other.together && togetherAt == other.togetherAt && shape == other.shape && shapeAt == other.shapeAt
    override fun hashCode(): Int = id.hashCode()

    companion object {
        /** [shape]: as each phone's switch says (its sender chose nothing). */
        const val BY_PHONE = 0
        /** [shape]: the largest square in it. */
        const val SQUARE = 1
        /** [shape]: its own shape. */
        const val WHOLE = 2

        /** [together]. */
        const val BY_TIME = 0
        const val JOINED = 1
        const val APART = 2
    }
}

/**
 * What makes a video a live film: [index], the small file that says where each second of it is (LiveIndex); when filming
 * began and ended, on the filming phone's clock (0: it goes on). [cut]: it ended before all of it was sent, so there is
 * only what [index] tells of.
 */
@Serializable
data class LiveContent(
    @ProtoNumber(1) val index: PartContent = PartContent(),
    @ProtoNumber(2) val startedAt: Long = 0,
    @ProtoNumber(3) val endedAt: Long = 0,
    @ProtoNumber(4) val cut: Boolean = false,
)

/**
 * The part of a picture its previews show, and its point of interest (2026-11-28, hen: "by default its the full width
 * of the image and the top and bottom border can be trimmed"), in 1/[WHOLE] of the original: [top] and [bottom] trimmed
 * off it, and the point at [focusX], [focusY] (of the whole original), set when [hasFocus]. Where a strip shows the
 * picture smaller than its crop (a grid, a reply), it is cut around that point.
 */
@Serializable
data class CropContent(
    @ProtoNumber(1) val top: Int = 0,
    @ProtoNumber(2) val bottom: Int = 0,
    @ProtoNumber(3) val focusX: Int = WHOLE / 2,
    @ProtoNumber(4) val focusY: Int = WHOLE / 2,
    @ProtoNumber(5) val hasFocus: Boolean = false,
    /**
     * Trimmed off the sides too (2026-11-28, hen: "zoom the image so also part of the sides will get cropped"). An app
     * before this shows the picture a little wider than meant, cut around the point.
     */
    @ProtoNumber(6) val left: Int = 0,
    @ProtoNumber(7) val right: Int = 0,
) {
    /** How much of the height is kept, in 1/[WHOLE]. */
    val kept: Int get() = WHOLE - top - bottom

    /** How much of the width is kept, in 1/[WHOLE]. */
    val keptWidth: Int get() = WHOLE - left - right

    /** Within bounds (at least [MIN_KEPT] kept each way, the point inside the picture); null when it changes nothing. */
    fun clean(): CropContent? {
        val t = top.coerceIn(0, WHOLE - MIN_KEPT)
        val b = bottom.coerceIn(0, WHOLE - MIN_KEPT - t)
        val l = left.coerceIn(0, WHOLE - MIN_KEPT)
        val r = right.coerceIn(0, WHOLE - MIN_KEPT - l)
        val c = CropContent(t, b, focusX.coerceIn(0, WHOLE), focusY.coerceIn(0, WHOLE), hasFocus, l, r)
        return c.takeIf { it.top > 0 || it.bottom > 0 || it.left > 0 || it.right > 0 || it.hasFocus }?.let { if (it.hasFocus) it else it.copy(focusX = WHOLE / 2, focusY = WHOLE / 2) }
    }

    /** The point of interest within the kept part, 0 to 1 across and down (the middle when none is set). */
    val focusInCrop: Pair<Float, Float>
        get() = if (!hasFocus) 0.5f to 0.5f
        else ((focusX - left).toFloat() / keptWidth.coerceAtLeast(1)).coerceIn(0f, 1f) to ((focusY - top).toFloat() / kept.coerceAtLeast(1)).coerceIn(0f, 1f)

    companion object {
        const val WHOLE = 10_000
        /** A tenth of the height stays, at least. */
        const val MIN_KEPT = 1_000
    }
}

/**
 * A composition asked for picture [item] of a message ([EditContent.cropAsk]): [crop] (null: the whole picture), at
 * [at] on the asker's clock; the latest asked wins.
 */
@Serializable
internal data class CropAskContent(
    @ProtoNumber(1) val item: String = "",
    @ProtoNumber(2) val crop: CropContent? = null,
    @ProtoNumber(3) val at: Long = 0,
)

/** `AttachmentContent.kind`. */
object MediaKind {
    const val IMAGE = 1
    const val VIDEO = 2
    const val FILE = 3
}

/**
 * One uploaded part of an item: its blob on the server, its plaintext size, its picture's size, and for a video its
 * codec and HDR. [growing]: still being uploaded when the message went (a video's preview, read with follow).
 */
@Serializable
data class PartContent(
    @ProtoNumber(1) val blob: String = "",
    @ProtoNumber(2) val size: Long = 0,
    @ProtoNumber(3) val width: Int = 0,
    @ProtoNumber(4) val height: Int = 0,
    @ProtoNumber(5) val mime: String = "",
    /** One of [MediaCodec]; 0 for a picture. */
    @ProtoNumber(6) val codec: Int = 0,
    /** One of [MediaHdr]. */
    @ProtoNumber(7) val hdr: Int = 0,
    @ProtoNumber(8) val growing: Boolean = false,
    /**
     * This part's own key (2026-11-28, hen chose "a key per file, inside each chat's message"): a part shared again in
     * another chat, a new crop, or an original that went up for a re-shared item carry theirs, so a chat gets the keys
     * of exactly the files it may read. Empty: derived from the item's key (MediaCrypto.partKey).
     */
    @ProtoNumber(9) val key: ByteArray = ByteArray(0),
    /**
     * The original came packed into a JPEG XL ([com.chencohen.ptt.media.PackedOriginal]; hen, 2026-12-28): that file's
     * SHA-256, and [size] is its size. Unpacked it is the item's original. Empty: the file as it is.
     */
    @ProtoNumber(10) val packed: ByteArray = ByteArray(0),
) {
    override fun equals(other: Any?): Boolean = other is PartContent && blob == other.blob && size == other.size &&
        width == other.width && height == other.height && mime == other.mime && codec == other.codec && hdr == other.hdr &&
        growing == other.growing && key.contentEquals(other.key) && packed.contentEquals(other.packed)

    override fun hashCode(): Int = blob.hashCode() * 31 + size.hashCode()
}


/** `PartContent.codec`. */
object MediaCodec {
    const val HEVC = 1
    const val H264 = 2
}

/** `PartContent.hdr`. */
object MediaHdr {
    const val SDR = 0
    const val HLG = 1
    const val HDR10 = 2
}

/** Which part of an item ([MediaRequestContent.part], [MediaReplyContent.part]). */
object MediaPart {
    const val PREVIEW = 1
    const val ORIGINAL = 2
    const val POSTER = 3
    const val CLIP = 4
}

/** A request for [part] of item [attachmentId] of message [messageId]; [width] for a preview, [now] from Get it now. */
@Serializable
internal data class MediaRequestContent(
    @ProtoNumber(1) val messageId: String = "",
    @ProtoNumber(2) val attachmentId: String = "",
    @ProtoNumber(3) val part: Int = 0,
    @ProtoNumber(4) val width: Int = 0,
    @ProtoNumber(5) val now: Boolean = false,
    /** The asker stopped asking for it (Cancel while it waited; 2026-12-06). */
    @ProtoNumber(6) val cancel: Boolean = false,
)

/** The answer: [status] (one of [MediaReplyStatus]) and, when ready or uploading, the part. */
@Serializable
internal data class MediaReplyContent(
    @ProtoNumber(1) val messageId: String = "",
    @ProtoNumber(2) val attachmentId: String = "",
    @ProtoNumber(3) val part: Int = 0,
    @ProtoNumber(4) val status: Int = 0,
    @ProtoNumber(5) val upload: PartContent? = null,
    /** [MediaReplyStatus.WAITING]: what it waits for, [com.chencohen.ptt.media.WaitFor] bits. */
    @ProtoNumber(6) val waitFor: Int = 0,
)

/**
 * What a phone holds of some shared items ([items]), sent to the chat when it changes; [ask]: the others answer with
 * what they hold of the same items (all their items in the chat when [items] is empty).
 */
@Serializable
internal data class HoldingsContent(
    @ProtoNumber(1) val items: List<HoldingContent> = emptyList(),
    @ProtoNumber(2) val ask: Boolean = false,
)

/** What the sending phone holds of item [attachmentId] of message [messageId]. */
@Serializable
internal data class HoldingContent(
    @ProtoNumber(1) val messageId: String = "",
    @ProtoNumber(2) val attachmentId: String = "",
    /** One of [HeldOriginal]. */
    @ProtoNumber(3) val original: Int = 0,
    /** The width of the preview it keeps (0: none kept). */
    @ProtoNumber(4) val previewWidth: Int = 0,
    /** Its Journal server has the original (the last phase; nothing sets it yet). */
    @ProtoNumber(5) val journal: Boolean = false,
    /** The width of every preview it keeps, widest first (filled when [parts]); [previewWidth] is the first, for older apps. */
    @ProtoNumber(6) val previewWidths: List<Int> = emptyList(),
    /** The video's 1080p clip is kept here (filled when [parts]). */
    @ProtoNumber(7) val clip: Boolean = false,
    /** [previewWidths] and [clip] are filled; an older app leaves it false, and then only [previewWidth] is known. */
    @ProtoNumber(8) val parts: Boolean = false,
)

/** `HoldingContent.original`. */
object HeldOriginal {
    const val NONE = 0
    /** The shared file itself, where it was shared from (the sharing phone). */
    const val SOURCE = 1
    /** A copy fetched when it was opened. */
    const val COPY = 2
    /** A copy kept because it is the only one known: it stays when the cache is cleared. */
    const val KEPT = 3
}

/** `MediaReplyContent.status`. */
object MediaReplyStatus {
    /** Uploaded, or uploading (the part's growing). */
    const val READY = 1
    /**
     * The sender's phone sends it later (2026-12-06, hen): on Wi-Fi while charging, or once its user says yes
     * ([MediaReplyContent.waitFor]). READY follows when it goes up, or DECLINED.
     */
    const val WAITING = 2
    /** The sender's phone no longer has the file. */
    const val GONE = 3
    /** The file there isn't the one that was shared any more (edited). */
    const val CHANGED = 4
    /** The sender chose not to send it (Don't send). */
    const val DECLINED = 5
}

/**
 * How a chat looks as the sender chose it: the chat's own colours (swatch indexes, -1 "like everyone") and its own
 * bubble brightness ([light], [dark] theme's, in hundredths, -1 "like everyone"), and what their Settings has for every
 * chat ([all]…, -1 nothing chosen); each with when (ms) they chose it, 0 for never. The brightness and Settings' came
 * 2026-12-22 (hen: "every chat screen of every user will look the same"); an older app says and takes only the first three.
 */
@Serializable
internal data class ColorsContent(
    @ProtoNumber(1) val mine: Int = -1,
    @ProtoNumber(2) val theirs: Int = -1,
    @ProtoNumber(3) val at: Long = 0,
    @ProtoNumber(4) val light: Int = -1,
    @ProtoNumber(5) val dark: Int = -1,
    @ProtoNumber(6) val brightAt: Long = 0,
    @ProtoNumber(7) val allMine: Int = -1,
    @ProtoNumber(8) val allTheirs: Int = -1,
    @ProtoNumber(9) val allAt: Long = 0,
    @ProtoNumber(10) val allLight: Int = -1,
    @ProtoNumber(11) val allDark: Int = -1,
    @ProtoNumber(12) val allBrightAt: Long = 0,
)

/**
 * About the sending phone: its app's version ("1.4.28"), and its screen in physical pixels, short side first, so a
 * phone sharing a picture makes a preview exactly as wide as this screen (2026-11-28, hen). 0: not said (older apps).
 * [urgentOk] (2026-12-02, Fable's menu): whether the sender's phone lets the receiver's urgent pushes through its Do
 * Not Disturb ([URGENT_OK], [URGENT_NOT_OK]; [URGENT_UNKNOWN]: not said), so the receiver's options card greys Urgent.
 */
@Serializable
internal data class AboutContent(
    @ProtoNumber(1) val version: String = "",
    @ProtoNumber(2) val screenWidthPx: Int = 0,
    @ProtoNumber(3) val screenHeightPx: Int = 0,
    @ProtoNumber(4) val urgentOk: Int = URGENT_UNKNOWN,
) {
    companion object {
        const val URGENT_UNKNOWN = 0
        const val URGENT_OK = 1
        const val URGENT_NOT_OK = 2
    }
}

/** A push's fate at one listener: [burstId] and one of HeardStatus. */
@Serializable
internal data class TalkHeardContent(
    @ProtoNumber(1) val burstId: String = "",
    @ProtoNumber(2) val status: Int = 0,
    /**
     * Heard: the volume it played at there, 1 to 100 (a share of the most of the volume talk plays on, after the Talk
     * volume or an urgent push raised it); 0 not known (older apps, the assistant's volume unread, saved). 2026-12-13,
     * hen: "i also want to be able to know which volume will i be played".
     */
    @ProtoNumber(3) val volume: Int = 0,
    /**
     * Played as a whisper (2026-12-16, hen; Whisper): turned down in the app to the talker's level, [volume] being what
     * it played at after that. The talker's label reads "✓ Heard as a whisper at 20%"; an older app never says it.
     */
    @ProtoNumber(4) val whisper: Boolean = false,
    /**
     * Asks the talker's phone for its whole copy of a video push ([ClipContent.wholeBlob]), [status] being 0
     * (2026-12-23, hen: "fix the push video issue"): this phone kept only its voice from the room. It says nothing of
     * why, and the talker is shown nothing. Older apps ignore a status of 0, and with it the ask.
     */
    @ProtoNumber(5) val wantsWhole: Boolean = false,
) {
    companion object {
        /** [share] as the 1 to 100 told; 0 when not known. A volume at 0 that still sounded is told as 1. */
        fun percent(share: Double?): Int =
            if (share == null || share.isNaN()) 0 else kotlin.math.round(share.coerceIn(0.0, 1.0) * 100).toInt().coerceIn(1, 100)
    }
}

/** One expression of the sender's face ([code]: Expression code), a small WebP with alpha. */
@Serializable
internal data class FaceImage(@ProtoNumber(1) val code: Int = 0, @ProtoNumber(2) val image: ByteArray = ByteArray(0)) {
    override fun equals(other: Any?): Boolean = other is FaceImage && code == other.code && image.contentEquals(other.image)
    override fun hashCode(): Int = code
}

/** The sender reacted to message [id] with their face [face] (Expression code + 1); 0 takes the reaction back. */
@Serializable
internal data class ReactionContent(@ProtoNumber(1) val id: String = "", @ProtoNumber(2) val face: Int = 0)

/**
 * What a user shares with their paired contacts about themselves: their email ("" none; Settings › Contacts), and
 * their picture (2026-11-24, hen). In a group, only the picture counts.
 */
@Serializable
internal data class ProfileContent(
    @ProtoNumber(1) val email: String = "",
    /** How the app should refer to the sender (Gender); older apps send none (not set). */
    @ProtoNumber(2) val gender: Int = 0,
    /** Which picture the sender has: "" not said (older apps), [NO_PICTURE] none, else its id. */
    @ProtoNumber(3) val pictureId: String = "",
    /** The picture itself (a small WebP with a clear background), only to whoever doesn't have [pictureId] yet; else empty. */
    @ProtoNumber(4) val picture: ByteArray = ByteArray(0),
    /**
     * The receiver was told of a picture it doesn't have (it was sent when this phone still had an app without
     * pictures): send it again. Only this flag counts in such a profile.
     */
    @ProtoNumber(5) val needPicture: Boolean = false,
    /** The face in each expression (2026-11-24, hen: the faces as emoticons), with [picture]'s bytes only. */
    @ProtoNumber(6) val faces: List<FaceImage> = emptyList(),
    /** How many expressions the sender's picture has (said with or without the bytes): a phone with fewer asks again. */
    @ProtoNumber(7) val faceCount: Int = 0,
    /** The contact who made the sender's picture for them (FaceGiftContent); "": their own, or none. */
    @ProtoNumber(8) val madeBy: String = "",
    /** The contact whose face the sender removed (their picture is gone since); "": none. */
    @ProtoNumber(9) val removedFrom: String = "",
    /** The sender turned Let contacts make me a face off: nobody's face is taken. */
    @ProtoNumber(10) val giftsOff: Boolean = false,
) {
    override fun equals(other: Any?): Boolean = other is ProfileContent && email == other.email && gender == other.gender &&
        pictureId == other.pictureId && picture.contentEquals(other.picture) && needPicture == other.needPicture

    override fun hashCode(): Int = email.hashCode() * 31 + pictureId.hashCode()

    companion object {
        const val NO_PICTURE = "-"
    }
}

/** The sender's Talk screen or reply bubble for this chat is open ([open]); said again every 20 s while it is. */
/**
 * An edit of the author's own text [id] (2026-11-24, hen). [stage] FINAL: its text is [body] now, edited at [editedAt]
 * (sent like any text, kept and pushed silently). LIVE: being edited, [body] as it stands (empty and [hidden] when the
 * author's Live typing is off: only that it is being edited); live only, never kept. CANCEL: the live edit ended
 * unchanged.
 */
@Serializable
internal data class EditContent(
    @ProtoNumber(1) val id: String = "",
    @ProtoNumber(2) val body: String = "",
    @ProtoNumber(3) val editedAt: Long = 0,
    @ProtoNumber(4) val stage: Int = FINAL,
    @ProtoNumber(5) val hidden: Boolean = false,
    /** LIVE: where the editor's caret is in [body], and the selection's end (2026-11-24, hen); -1: not said. */
    @ProtoNumber(6) val selStart: Int = -1,
    @ProtoNumber(7) val selEnd: Int = -1,
    /** FINAL, on pictures sent [MediaContent.quiet]: their caption (empty: none), which notifies as a new message. */
    @ProtoNumber(8) val notify: Boolean = false,
    /**
     * FINAL: a picture of the message with a new composition after it was sent (2026-11-28, hen: "edit the composition
     * after message sent"): the same item (its id and key), its new [AttachmentContent.crop] and the previews made for it.
     */
    @ProtoNumber(9) val item: AttachmentContent? = null,
    /**
     * FINAL: a picture, video or file taken out of the message after it was sent (2026-11-28, hen: "i want to be able
     * to delete image from message"), by item id: gone from their phone, and the server no longer gives it to them.
     */
    @ProtoNumber(10) val removedItem: String = "",
    /**
     * FINAL: a new composition for one picture of the message, asked by anyone in the chat (2026-11-29, hen: "every
     * user in the chat can edit the crop image of a message"). Only numbers: the phone that shared the picture makes
     * its previews from the original and sends them as an [item] edit, so nobody else can change what it shows.
     */
    @ProtoNumber(11) val cropAsk: CropAskContent? = null,
    /**
     * FINAL: [body] is the words of the author's own voice push or voice message, as they corrected them (2026-12-11,
     * hen: "i want to be able to edit voice messages transcribes that i sent"): they replace the words each phone wrote
     * out for itself.
     */
    @ProtoNumber(12) val words: Boolean = false,
    /**
     * FINAL: pictures of the message joined with the ones before them, or set apart from them (2026-12-31, hen). [item]
     * is one of them too, as an older app takes it for an edit that changes nothing (without it, it would take the caption off).
     */
    @ProtoNumber(13) val seams: List<SeamContent> = emptyList(),
) {
    companion object {
        const val FINAL = 0
        const val LIVE = 1
        const val CANCEL = 2
    }
}

/** What the sender chose between picture [item] and the one before it: [AttachmentContent.together] and its time. */
@Serializable
data class SeamContent(
    @ProtoNumber(1) val item: String = "",
    @ProtoNumber(2) val together: Int = AttachmentContent.BY_TIME,
    @ProtoNumber(3) val togetherAt: Long = 0,
)

/**
 * The chat is open on the sender's phone and in view ([open]), so what comes in is read at once there (2026-11-24, hen:
 * the read circle). Said again every 20 s; false when they leave it. Only from those who show when they're online.
 */
@Serializable
internal data class ViewingContent(
    @ProtoNumber(1) val open: Boolean = false,
    /** In [Content.warm]: they want this phone connected though it saves its battery (Connect anyway; [BatterySaver]). */
    @ProtoNumber(2) val anyway: Boolean = false,
    /** In [Content.warm], with [open] false: this phone was connected anyway and its user disconnected it again. */
    @ProtoNumber(3) val refused: Boolean = false,
)

/** Message [id] deleted by its author, for everyone. */
@Serializable
internal data class DeleteContent(@ProtoNumber(1) val id: String = "")

/** Message [id] as its author put it back (its words and its items, all of them). */
@Serializable
internal data class RestoreContent(
    @ProtoNumber(1) val id: String = "",
    @ProtoNumber(2) val body: String = "",
    @ProtoNumber(3) val at: Long = 0,
    @ProtoNumber(4) val editedAt: Long = 0,
    @ProtoNumber(5) val media: MediaContent? = null,
    @ProtoNumber(6) val face: Int = 0,
    /** It was a private message ([PrivateMessages]). */
    @ProtoNumber(7) val secret: Boolean = false,
    /** It was a location, over now if it was live. */
    @ProtoNumber(8) val location: com.chencohen.ptt.location.LocationContent? = null,
)

@Serializable
internal data class HereContent(@ProtoNumber(1) val open: Boolean = false)


/**
 * The first message of a pairing (docs/design.md, "Pairing"): sent by the phone that scanned an Add contact code to
 * every device of the user who showed it. [secret] is the code's secret, which only reaches whoever saw the screen.
 */
@Serializable
internal data class PairRequestContent(
    @ProtoNumber(1) val secret: ByteArray = ByteArray(0),
    @ProtoNumber(2) val user: String = "",
    @ProtoNumber(3) val identityKey: ByteArray = ByteArray(0),
) {
    override fun equals(other: Any?): Boolean = other is PairRequestContent && secret.contentEquals(other.secret) &&
        user == other.user && identityKey.contentEquals(other.identityKey)

    override fun hashCode(): Int = user.hashCode()
}

/**
 * A contact as one phone of a user knows it, for the user's other phones (docs/design.md, "Linking a phone"): paired,
 * with [identityKey] trusted, and whether the safety number was compared.
 */
@Serializable
internal data class ContactSyncContent(
    @ProtoNumber(1) val user: String = "",
    @ProtoNumber(2) val identityKey: ByteArray = ByteArray(0),
    @ProtoNumber(3) val verified: Boolean = false,
    @ProtoNumber(4) val displayName: String = "",
    /** This user's name for them ("" none); [nicknameSet]: this message says it (older phones don't). */
    @ProtoNumber(5) val nickname: String = "",
    @ProtoNumber(6) val nicknameSet: Boolean = false,
    /** Their email as this user typed it ("" none); [emailSet]: this message says it. */
    @ProtoNumber(7) val email: String = "",
    @ProtoNumber(8) val emailSet: Boolean = false,
) {
    override fun equals(other: Any?): Boolean = other is ContactSyncContent && user == other.user &&
        identityKey.contentEquals(other.identityKey) && verified == other.verified && displayName == other.displayName &&
        nickname == other.nickname && nicknameSet == other.nicknameSet && email == other.email && emailSet == other.emailSet

    override fun hashCode(): Int = user.hashCode()
}

/** A text message. Phase 2 only sends one as a test of the transport; the conversation screen is phase 3. */
@Serializable
internal data class TextContent(
    @ProtoNumber(1) val body: String = "",
    /** When it was written, milliseconds since 1970 (UTC). */
    @ProtoNumber(2) val sentAt: Long = 0,
    /** The text's own id, the same on every phone: what receipts name. */
    @ProtoNumber(3) val id: String = "",
    /** One of the sender's own faces instead of words (2026-11-24, hen): its Expression code + 1; 0 none. [body] has an emoji for older apps. */
    @ProtoNumber(4) val face: Int = 0,
    /** Sent quietly or urgent (2026-12-01, hen: the options button; [Tone]); 0 as always. Older apps skip it. */
    @ProtoNumber(5) val tone: Int = 0,
    /** What the writer's phone had of the chat as they wrote it ([WroteFrom]); null: not said (older apps). */
    @ProtoNumber(6) val seen: SeenContent? = null,
    /**
     * A push's words (2026-12-10, hen: "when I push voice i will send the text"): [body] is what the talker's phone
     * heard them say in push [VoiceContent.clip], which plays from the text's voice chip. Older apps see the words only.
     */
    @ProtoNumber(7) val voice: VoiceContent? = null,
    /**
     * Sent with "Sound for the next message" (2026-12-16, hen; [ChatBeeps]): it beeps on their phone even though the
     * chat is busy. Older apps skip it (and beep by their own rule).
     */
    @ProtoNumber(8) val sound: Boolean = false,
)

/** The push a text's words were said in: its clip (the burst's id) and its length. */
@Serializable
internal data class VoiceContent(@ProtoNumber(1) val clip: String = "", @ProtoNumber(2) val durationMs: Long = 0) {
    fun toRef(): VoiceRef? = clip.takeIf { it.isNotEmpty() }?.let { VoiceRef(it, durationMs) }
}

internal fun VoiceRef.toContent(): VoiceContent = VoiceContent(clip, durationMs)

/**
 * The newest message the writer's phone had in the chat when they sent this one (2026-12-07, hen: show a message that
 * was written before its writer had the ones above it, after a server or a phone was offline; [WroteFrom]).
 */
@Serializable
internal data class SeenContent(
    @ProtoNumber(1) val id: String = "",
    /** Its time in the chat, milliseconds since 1970 (UTC). */
    @ProtoNumber(2) val at: Long = 0,
) {
    fun toSeen(): Seen? = id.takeIf { it.isNotEmpty() }?.let { Seen(it, at) }
}

internal fun Seen.toContent(): SeenContent = SeenContent(id, at)

/**
 * [ids] of texts were delivered to a phone of the recipient, or read there ([read]). Sent back to the texts' sender;
 * the copy to the recipient's own other phones says they were read there too.
 */
@Serializable
internal data class ReceiptContent(
    @ProtoNumber(1) val read: Boolean = false,
    @ProtoNumber(2) val ids: List<String> = emptyList(),
)

/**
 * A clip's key (docs/design.md, "Phase 5a"): sent when a burst is granted (PUSH_TALK), or with a voice message once it
 * is uploaded (PUSH_MESSAGE). [id] is the blob's on the server, 32 hex digits, and the message's in the chat.
 */
@Serializable
internal data class ClipContent(
    @ProtoNumber(1) val id: String = "",
    @ProtoNumber(2) val key: ByteArray = ByteArray(0),
    /** 1 a talk burst, 2 a voice message. */
    @ProtoNumber(3) val kind: Int = 0,
    /** When it was said, milliseconds since 1970 (UTC). */
    @ProtoNumber(4) val sentAt: Long = 0,
    /** A voice message's length; 0 for a burst, which is still being said. */
    @ProtoNumber(5) val durationMs: Long = 0,
    /** Push-to-video: the clip's packets are tagged, audio and pieces of the camera's frames (TalkVideo). */
    @ProtoNumber(6) val video: Boolean = false,
    /** An urgent push (2026-11-25, hen): may play through Do Not Disturb where the listener allows it. */
    @ProtoNumber(7) val urgent: Boolean = false,
    // 8 was saveBattery (2026-11-30 to 2026-12-22): the talker's phone chose it; a phone saves its own now (BatterySaver).
    /**
     * A quiet push (2026-12-01, hen: Send quietly): never played out loud: kept for them as a saved push with a silent
     * notice (HeardStatus.SAVED_QUIET), written out, to play later; since 2026-12-08 also where the chat is open there.
     * Never with [urgent].
     */
    @ProtoNumber(9) val quiet: Boolean = false,
    /** A voice message: what the writer's phone had of the chat as they recorded it ([TextContent.seen]). */
    @ProtoNumber(10) val seen: SeenContent? = null,
    /**
     * A push that went hands-free (2026-12-08): from its start (a hands-free run's renewal), or told again with its
     * clip start once locked. Listeners write out only pushes held all along (PushTexts).
     */
    @ProtoNumber(11) val handsFree: Boolean = false,
    /**
     * Its talker's phone sends this push's words as a text (2026-12-10, hen; [TextContent.voice]): listeners keep its
     * voice for the text's Play and don't write it out themselves.
     */
    @ProtoNumber(12) val words: Boolean = false,
    /**
     * Sent as a whisper (2026-12-16, hen; Whisper): it plays on the listener's phone at most at this percent of its full
     * loudness (10, 20 or 30), turned down inside their app, never above the volume their phone is at; 0 not a whisper.
     * A push or a voice message only, never with [urgent] or [quiet]. Older apps skip the field and play it as always.
     */
    @ProtoNumber(13) val whisper: Int = 0,
    /**
     * A video push's whole copy, as its talker's phone recorded it from the camera, is at /blob/<[wholeBlob]> (2026-12-20,
     * hen: "is it possible to save the original video, before the streaming, is it possible that the recipient will get
     * this?"): sent once the push ended and the copy went up. Listeners fetch it and keep it in place of theirs. Its own
     * blob, not /blob/<[id]>: the burst's id is the server's clip of the push, which takes no upload. "" none.
     */
    @ProtoNumber(14) val wholeBlob: String = "",
) {
    override fun equals(other: Any?): Boolean = other is ClipContent && id == other.id && key.contentEquals(other.key) &&
        kind == other.kind && sentAt == other.sentAt && durationMs == other.durationMs && video == other.video &&
        urgent == other.urgent && quiet == other.quiet && seen == other.seen &&
        handsFree == other.handsFree && words == other.words && whisper == other.whisper && wholeBlob == other.wholeBlob

    override fun hashCode(): Int = id.hashCode()

    companion object {
        const val BURST = 1
        const val VOICE = 2
    }
}

/**
 * The key a device encrypts its live audio with in a conversation's talk room (LiveKit's frame encryption, a key per
 * sender: docs/design.md, "Phase 5b"). [index] goes up with each new key of that device.
 */
@Serializable
internal data class TalkKeyContent(
    @ProtoNumber(1) val key: ByteArray = ByteArray(0),
    @ProtoNumber(2) val index: Int = 0,
    /**
     * The sender's camera picture as shown upright, width per 1000 of height (750: 3:4 portrait); 0 unknown or older
     * apps (2026-11-25, hen: the other phone grows its box straight to it when the video starts).
     */
    @ProtoNumber(3) val cameraShape: Int = 0,
) {
    override fun equals(other: Any?): Boolean = other is TalkKeyContent && key.contentEquals(other.key) && index == other.index && cameraShape == other.cameraShape

    override fun hashCode(): Int = index
}

/**
 * A call's signalling (docs/design.md, "Phase 6"): [kind] is one of the constants. An invite carries the call's id
 * (32 hex digits, its LiveKit room `c-<id>`) and its fresh media key; the others name the call.
 */
@Serializable
internal data class CallContent(
    @ProtoNumber(1) val kind: Int = 0,
    @ProtoNumber(2) val id: String = "",
    @ProtoNumber(3) val key: ByteArray = ByteArray(0),
    @ProtoNumber(4) val video: Boolean = false,
    /** When it was sent (an invite older than 30 s doesn't ring). */
    @ProtoNumber(5) val sentAt: Long = 0,
    /** With VIEW: how the sender shows [of]'s video (a user): cropped to fill its tile, or whole; and the tile's shape. */
    @ProtoNumber(7) val fill: Boolean = false,
    @ProtoNumber(8) val aspect: Float = 0f,
    @ProtoNumber(9) val of: String = "",
) {
    override fun equals(other: Any?): Boolean = other is CallContent && kind == other.kind && id == other.id &&
        key.contentEquals(other.key) && video == other.video && sentAt == other.sentAt &&
        fill == other.fill && aspect == other.aspect && of == other.of

    override fun hashCode(): Int = id.hashCode() * 31 + kind

    companion object {
        const val INVITE = 1
        const val ACCEPT = 2
        const val DECLINE = 3
        const val HANG_UP = 4
        /** Busy on another call: declined without ringing. */
        const val BUSY = 5
        /** Answered or declined on another phone of the callee: this one stops ringing. */
        const val ANSWERED_ELSEWHERE = 7
        /** How this phone shows someone's video (Fill or Fit, its tile's shape): their own preview outlines it. */
        const val VIEW = 8
    }
}

@Serializable
internal data class TypingContent(
    @ProtoNumber(1) val typing: Boolean = false,
    /**
     * Live typing (2026-11-23, hen; the sender's setting, off by default): what is in the sender's line right now, as
     * written, deletions included; "" when it was emptied. Older apps skip it and see only "typing".
     */
    @ProtoNumber(2) val draft: String? = null,
    /** Where the writer's caret is in [draft] (2026-11-24, hen), and the selection's end; -1: not said. */
    @ProtoNumber(3) val selStart: Int = -1,
    @ProtoNumber(4) val selEnd: Int = -1,
    /**
     * What the draft answers (2026-11-30, hen: "if someone live-types inside a thread, I want to see it live in the
     * thread"): the message replied to and its picture ("" the whole message), as its reply's own [Content.replyTo] will
     * be; null: a plain message. Older apps skip it and show the draft at the chat's end.
     */
    @ProtoNumber(5) val replyTo: ReplyToContent? = null,
    /**
     * The words of a push being said (2026-12-10, hen: "it will look resemble to live typing but with indication that
     * this is voice"): [draft] is what the talker's phone has heard so far, [voiceMs] how long the push has gone on.
     * Older apps show it as typing.
     */
    @ProtoNumber(6) val voice: Boolean = false,
    @ProtoNumber(7) val voiceMs: Long = 0,
)

/**
 * A group as its owner's devices say it is (docs/design.md, "Groups"): [version] goes up with every change, and a
 * phone takes only a newer one. The server's list of members is only for routing: these are the members a phone gives
 * its sender key to, each with the identity key the owner trusts for them.
 */
@Serializable
internal data class GroupStateContent(
    @ProtoNumber(1) val id: String = "",
    @ProtoNumber(2) val owner: String = "",
    @ProtoNumber(3) val version: Long = 0,
    @ProtoNumber(4) val name: String = "",
    /** A small JPEG; empty for none. */
    @ProtoNumber(5) val picture: ByteArray = ByteArray(0),
    @ProtoNumber(6) val members: List<GroupMemberContent> = emptyList(),
    @ProtoNumber(7) val invited: List<GroupMemberContent> = emptyList(),
    /** The owner deleted the group. */
    @ProtoNumber(8) val deleted: Boolean = false,
) {
    override fun equals(other: Any?): Boolean = other is GroupStateContent && id == other.id && owner == other.owner &&
        version == other.version && name == other.name && picture.contentEquals(other.picture) &&
        members == other.members && invited == other.invited && deleted == other.deleted

    override fun hashCode(): Int = id.hashCode() * 31 + version.hashCode()
}

@Serializable
internal data class GroupMemberContent(
    @ProtoNumber(1) val user: String = "",
    @ProtoNumber(2) val identityKey: ByteArray = ByteArray(0),
    /**
     * When the owner invited them (the owner's clock; 0: before 2026-12-04, not known): the group's history a member's
     * phone sends them starts there.
     */
    @ProtoNumber(3) val since: Long = 0,
) {
    override fun equals(other: Any?): Boolean = other is GroupMemberContent && user == other.user && identityKey.contentEquals(other.identityKey) && since == other.since

    override fun hashCode(): Int = user.hashCode()
}

/** [state] is an encoded [GroupStateContent]; [signature] the owner's identity key's over those bytes. */
@Serializable
internal data class GroupChangeContent(
    @ProtoNumber(1) val state: ByteArray = ByteArray(0),
    @ProtoNumber(2) val signature: ByteArray = ByteArray(0),
) {
    override fun equals(other: Any?): Boolean = other is GroupChangeContent && state.contentEquals(other.state) && signature.contentEquals(other.signature)

    override fun hashCode(): Int = state.contentHashCode()
}

/** libsignal's sender key distribution message of the sending device, for [group]. */
@Serializable
internal data class SenderKeyContent(
    @ProtoNumber(1) val group: String = "",
    @ProtoNumber(2) val distribution: ByteArray = ByteArray(0),
) {
    override fun equals(other: Any?): Boolean = other is SenderKeyContent && group == other.group && distribution.contentEquals(other.distribution)

    override fun hashCode(): Int = group.hashCode()
}

/** Asks for the receiver's sender key in [group], the one with [distributionId] that a message came in. */
@Serializable
internal data class SenderKeyRequestContent(
    @ProtoNumber(1) val group: String = "",
    @ProtoNumber(2) val distributionId: String = "",
)

internal object GroupStateCodec {
    fun encode(state: GroupStateContent): ByteArray = ProtoBuf.encodeToByteArray(GroupStateContent.serializer(), state)

    fun decode(bytes: ByteArray): GroupStateContent? = try {
        ProtoBuf.decodeFromByteArray(GroupStateContent.serializer(), bytes)
    } catch (_: Exception) {
        null
    }
}

internal object ContentCodec {
    const val BLOCK = 160

    /** Said: the caps below are this phone's (a phone that doesn't say is taken to play nothing extra). */
    const val CAPS_SAID = 0x80
    /** It decodes H.265, so push-to-video may send it H.265 (2026-11-22). */
    const val CAPS_H265 = 1
    /** It takes shared media (2026-11-28): a sender gives it previews and originals, not only a text fallback. */
    const val CAPS_MEDIA = 2
    /** It plays 10-bit HEVC (HDR video previews keep their HDR for it; otherwise it gets an SDR preview). */
    const val CAPS_HEVC10 = 4
    /** It unpacks an original that comes as a JPEG XL ([com.chencohen.ptt.media.PackedOriginal]; 2026-12-28). */
    const val CAPS_UNPACKS = 8

    /** This phone's caps, sent with everything it sends (the platform sets them). */
    var myCaps = CAPS_SAID

    /** The caps each user's phones last said; a user's several phones: the last one heard. */
    private val heard = mutableMapOf<String, Int>()

    fun note(user: String, content: Content) {
        if (content.caps and CAPS_SAID != 0) heard[user] = content.caps
    }

    /**
     * This phone's H.265 decoder failed for real (2026-11-26, hen: "if one phone can't play H.265, fall back both
     * phones to VP8"): it no longer says it decodes H.265, so everyone sends it VP8 from their next push or call (the
     * caps go with everything it sends). [onH265Failed] keeps it so (the platform remembers it).
     */
    fun h265Failed() {
        if (myCaps and CAPS_H265 == 0) return
        myCaps = myCaps and CAPS_H265.inv()
        onH265Failed?.invoke()
    }

    var onH265Failed: (() -> Unit)? = null

    /** Whether [user]'s phone said it decodes H.265 (unknown: no). */
    fun decodesH265(user: String): Boolean = (heard[user] ?: 0) and CAPS_H265 != 0

    /** Whether [user]'s phone said it takes shared media (unknown: no). */
    fun takesMedia(user: String): Boolean = (heard[user] ?: 0) and CAPS_MEDIA != 0

    /** Whether [user]'s phone said it plays 10-bit HEVC (unknown: no). */
    fun playsHevc10(user: String): Boolean = (heard[user] ?: 0) and CAPS_HEVC10 != 0

    /** [content] encoded and padded: a 0x80 byte after it, then zeros to a multiple of [BLOCK] (Signal's padding). */
    fun encode(content: Content): ByteArray {
        val bytes = ProtoBuf.encodeToByteArray(Content.serializer(), content.copy(caps = myCaps))
        val padded = ByteArray(((bytes.size + 1 + BLOCK - 1) / BLOCK) * BLOCK)
        bytes.copyInto(padded)
        padded[bytes.size] = 0x80.toByte()
        return padded
    }

    /** The content of a decrypted message; null when it isn't padded content. */
    fun decode(padded: ByteArray): Content? {
        var end = padded.size - 1
        while (end >= 0 && padded[end] == 0.toByte()) end--
        if (end < 0 || padded[end] != 0x80.toByte()) return null
        return try {
            ProtoBuf.decodeFromByteArray(Content.serializer(), padded.copyOf(end)).unsealed()
        } catch (_: Exception) {
            null
        }
    }
}

/** "Send me our chat's history": this phone has none of it (a new install). */
@Serializable
internal data class HistoryRequestContent(
    /** Only messages before this time (0: all). */
    @ProtoNumber(1) val before: Long = 0,
    /** A group's history instead of our one-to-one chat's (2026-12-04, hen): from when the asker joined it. */
    @ProtoNumber(2) val group: String = "",
)

/** Part of a chat's history, oldest first; [last] on the final part (an empty last part: nothing to send). */
@Serializable
internal data class HistoryContent(
    @ProtoNumber(1) val items: List<HistoryItem> = emptyList(),
    @ProtoNumber(2) val last: Boolean = false,
    /** The group whose history this is ([HistoryRequestContent.group]); empty: our one-to-one chat's. */
    @ProtoNumber(3) val group: String = "",
    /**
     * On the first part: the asker's own picture as this phone holds it, with who made it and their switch (2026-12-07,
     * hen: "when user reinstall the app and recover history from members it should recover his face from the first
     * member"). Null: none here. Older apps skip it.
     */
    @ProtoNumber(4) val yourFace: ProfileContent? = null,
)

/** One message of a history, as its sender's phone keeps it. */
@Serializable
internal data class HistoryItem(
    @ProtoNumber(1) val id: String = "",
    /** Written by the phone sending the history (its user); else by the one asking. */
    @ProtoNumber(2) val fromSender: Boolean = false,
    @ProtoNumber(3) val body: String = "",
    @ProtoNumber(4) val at: Long = 0,
    @ProtoNumber(5) val face: Int = 0,
    @ProtoNumber(6) val media: MediaContent? = null,
    @ProtoNumber(7) val editedAt: Long = 0,
    @ProtoNumber(8) val deleted: Boolean = false,
    @ProtoNumber(9) val replyTo: ReplyToContent? = null,
    /** In a group's history: who wrote it. */
    @ProtoNumber(10) val author: String = "",
    /** A private message: what it says, here and not in [body], [face] and [media] (as [Content.privately]). */
    @ProtoNumber(11) val privately: PrivateContent? = null,
    /** A location, with the last place this phone has of it. */
    @ProtoNumber(12) val location: com.chencohen.ptt.location.LocationContent? = null,
) {
    fun sealed(): HistoryItem = copy(body = PrivateContent.OLDER_APPS, face = 0, media = null, location = null, privately = PrivateContent(body, face, media, location = location))
    fun unsealed(): HistoryItem = privately?.let { copy(body = it.body, face = it.face, media = it.media, location = it.location) } ?: this
}

/** The bytes of history items in one part: well under the server's 256 KiB envelope, after padding and encryption. */
internal const val HISTORY_PART_BYTES = 160 * 1024

/**
 * [messages] (a chat's, oldest first, as this phone keeps them) as history parts that each fit an envelope; one empty
 * part when there are none, so the asking phone knows it is done.
 */
internal fun historyParts(messages: List<TextMessage>, group: Boolean = false): List<List<HistoryItem>> {
    val parts = mutableListOf<List<HistoryItem>>()
    var part = mutableListOf<HistoryItem>()
    var bytes = 0
    for (m in messages) {
        val item = HistoryItem(
            id = m.id, fromSender = m.outgoing, body = if (m.deleted) "" else m.body, at = m.at, face = m.face,
            media = if (m.deleted) null else m.media, editedAt = m.editedAt ?: 0, deleted = m.deleted,
            replyTo = m.replyTo?.toContent(), author = if (group) m.author.orEmpty() else "",
            location = m.location?.takeIf { !m.deleted }?.let { com.chencohen.ptt.location.LocationContent.of(it) },
        ).let { if (m.secret && !m.deleted) it.sealed() else it }
        val size = kotlinx.serialization.protobuf.ProtoBuf.encodeToByteArray(HistoryItem.serializer(), item).size + 8
        if (size > HISTORY_PART_BYTES) continue
        if (bytes + size > HISTORY_PART_BYTES && part.isNotEmpty()) {
            parts += part
            part = mutableListOf()
            bytes = 0
        }
        part += item
        bytes += size
    }
    parts += part
    return parts
}
