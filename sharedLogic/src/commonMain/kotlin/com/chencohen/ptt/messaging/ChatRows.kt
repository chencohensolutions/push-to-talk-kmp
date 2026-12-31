package com.chencohen.ptt.messaging

import com.chencohen.ptt.media.PictureGroup
import com.chencohen.ptt.media.PictureGroups

/** What the rows say that only the phone knows: where its days start, and how it writes a day and a time. */
interface ChatWords {
    /** The start of [at]'s day in the phone's time zone (ms since 1970). */
    fun dayOf(at: Long): Long

    /** A day's divider, for the day starting at [day]: "Today", "Yesterday", "Sunday", "3 November". */
    fun dayLabel(day: Long): String

    /** A message's time as its bubble shows it ("21:40"). */
    fun time(at: Long): String
}

/**
 * One row of a chat's list, worked out whole before the screen sees it (2026-11-29, hen: "I think it's architecture";
 * the screen worked out, while it was being drawn, what each row is and what is in it, from a dozen lists that each
 * changed a frame apart). [key] is the row's own for as long as it is in the chat: it doesn't change as the chat grows,
 * as more of its history is shown, or as what the row shows changes (a draft that becomes its message, a run of pushes
 * that gets one more). [type]: its kind, by which the list hands a row that left the screen to one coming in. Two rows
 * that show the same are equal, and [ChatRows.build] then keeps the one there was.
 */
sealed interface ChatRow {
    val key: String
    val type: String

    /**
     * What the row is a part of, shared by all the rows of one message or of one later part of a thread (a picture
     * message and a long tray are several rows): the message's id, the part's key; a row that is whole, its own key.
     * What is said of the whole (it is selected, it was just jumped to, it is on screen) goes by this.
     */
    val group: String get() = key

    /** The usual room above the row; false where it goes on from the row above it (a later row of the same message). */
    val spaceAbove: Boolean get() = true

    /** A quiet divider where the day changes, above the day's first row. */
    data class Day(val day: Long, val label: String) : ChatRow {
        override val key: String get() = "day@$day"
        override val type: String get() = "day"
    }

    /**
     * The line over the first of a run of messages that were unread as the chat opened (2026-12-07, hen: "some hint that
     * there was messages or replies i didn't read"): how many the run has ([count]), and whether all of them are
     * replies. [first]: the run's oldest unread message, which names the row. Runs are split by what was read before
     * (mine too); one stays until the chat is left ([UnreadLines]).
     */
    data class UnreadLine(val first: String, val count: Int, val replies: Boolean) : ChatRow {
        override val key: String get() = "unread@$first"
        override val type: String get() = "unread"
    }

    /**
     * "Wrote from here" (2026-12-07, hen; [WroteFrom]): over the oldest message [writers] ("" this user) hadn't seen
     * as they wrote a message further down, after a server or a phone was offline; each writer's face dashed.
     * [over]: the group of rows ([ChatRow.group]) it stands over, which names it.
     */
    data class WroteFrom(val over: String, val writers: List<String>) : ChatRow {
        override val key: String get() = "wrote@$over"
        override val type: String get() = "wrote"
    }

    /**
     * What happened to a live location, at its time (2026-12-31, hen; [com.chencohen.ptt.location.LocationNote]): someone
     * came close to me, or it ended. Drawn from its message, not a message of its own; [outgoing]: my location, else
     * [author]'s (null one to one).
     */
    data class LocationLine(val note: com.chencohen.ptt.location.LocationNote, val outgoing: Boolean, val author: String?) : ChatRow {
        override val key: String get() = "location@${note.id}/${note.closeBy ?: ""}"
        override val type: String get() = "location-line"
    }

    /** Both kept pushing at once: a video call may suit them. */
    data object SuggestCall : ChatRow {
        override val key: String get() = "suggest-call"
        override val type: String get() = "suggest"
    }

    /**
     * What someone is writing now, live ([who]: null one to one), and where their caret is. Laid out as the message it
     * will be (2026-11-30, hen picked option A: no "Writing…"): their text, the caret, and under it [time], the clock's
     * time now as a message's time is written, which moves on as the minute turns while it shows ([ChatRows.nextMinute]).
     */
    /** [voiceMs]: the words of a push being said, that long so far: a microphone where the caret is, the length by the time; -1: typed. */
    /** [joinsAbove], [joinsBelow], [face]: on a run of their bubbles, as a message's ([ChatRuns]). */
    data class LiveDraft(override val key: String, val who: String?, val text: String, val caret: Pair<Int, Int>?, val time: String, val mine: Boolean = false, val box: Boolean = false, val voiceMs: Long = -1, val joinsAbove: Boolean = false, val joinsBelow: Boolean = false, val face: Boolean = false) : ChatRow {
        override val type: String get() = "live"
    }

    /**
     * The message a live draft became, in the draft's own row ([key] is the draft's): [lastDraft] is what the draft said
     * last, [time] the message's own, written as the draft's was (only its digits change if the minute did). [marked]:
     * read faces wait under it. [joinsAbove], [joinsBelow], [face]: on a run of its writer's bubbles, as a message's
     * ([ChatRuns]; 2026-12-19, hen: a message written with Live typing stood alone, named, after its writer's own).
     */
    data class Landed(override val key: String, val message: TextMessage, val who: String?, val lastDraft: String?, val time: String, val marked: Boolean = false, val joinsAbove: Boolean = false, val joinsBelow: Boolean = false, val face: Boolean = false) : ChatRow {
        override val type: String get() = "live"
    }

    /**
     * A message as its bubble shows it: whether the sender's name is over it (a group: the first of their run), how
     * far mine got, whether it is being said now (a burst: [liveSince] when this phone's own started), and its time.
     * [joinsAbove], [joinsBelow]: it goes on a run of one writer's bubbles from the one above, or into the
     * one below ([ChatRuns]): close together, their corners on the writer's side squared.
     */
    data class Bubble(val message: TextMessage, val showAuthor: Boolean, val reach: ReadMarks.Reach?, val live: Boolean, val liveSince: Long?, val time: String, val joinsAbove: Boolean = false, val joinsBelow: Boolean = false)

    /** One thread as its tray shows it: the replies to a message's [item] ("" the whole message), oldest first, and its later [parts]. */
    data class Thread(
        val item: String,
        val replies: List<TextMessage>,
        val parts: List<Part>,
        /** Under a folded message or picture (ReplyFold): how many replies its later parts hold, when the next one came and its row's key: the tray's last row, "↓ N more replies · time". */
        val after: Int = 0,
        val nextAt: Long = 0L,
        val later: String? = null,
    )

    /**
     * A folded original's thread, both ways at once (2026-12-07, hen picked G, project files
     * thread-parts/original-options.png): the card that stands for a folded picture or text message draws its collapsed
     * and its opened look from the same rows, so opening it is one move in place, not new rows. [first]: the thread's
     * first part (the replies right after the message), shown either way; [rest]: the later replies, shown opened, a
     * divider over each later run ([parts]); folded, "↓ [after] more replies · [nextAt]" goes down to the next part
     * ([later], its row's key).
     */
    data class FoldTray(
        val first: List<TextMessage>,
        val rest: List<TextMessage>,
        val parts: List<Part>,
        val after: Int,
        val nextAt: Long,
        val later: String?,
    )

    /** A later part of a thread (a [Piece] row): its row's key, when it came, and its first reply. */
    data class Part(val key: String, val at: Long, val first: String)

    /**
     * A message of the chat's own flow. [marks]: the faces in the gap under it (mine). [threads]: its threads by item
     * ("" the whole message's). [keptReply]: my last reply that stayed under it; [keptMarks]: the faces in the
     * gap after the replies kept under it (ReadMarks.foot: who has, or read, all of them), its own [marks] then empty.
     * [live]: their live drafts written in its thread, at its tray's end (a tray of their own while it has no replies).
     */
    data class Message(
        val bubble: Bubble,
        val marks: List<ReadMarks.Mark>,
        val threads: Map<String, Thread>,
        val keptReply: String?,
        val keptMarks: List<ReadMarks.Mark>,
        val live: List<LiveDraft>,
        /** Its words folded to one compact line, its latest part close below showing them whole ([ReplyFold.Fold.text]); open: the reader opened it in place. */
        val fold: ReplyFold.Fold? = null,
        /** With [fold]: its card's whole thread, folded and opened ([FoldTray]). */
        val card: FoldTray? = null,
    ) : ChatRow {
        override val key: String get() = bubble.message.id
        override val type: String get() = typeOf(bubble.message, threads.isNotEmpty())
    }

    /**
     * A message of pictures, videos or files is several rows, so that one as tall as many screens is never made and
     * measured as a whole (2026-11-29, hen: "I think it's architecture"): its top half bubble ([MediaTop]), each item
     * ([MediaItem]) with the replies to it in rows of [ChatRows.TRAY_CHUNK] ([MediaTray]), and its bottom half bubble
     * ([MediaBottom]), whose key is the message's own. Their [group] is the message's id; all but the top go on from
     * the row above with no room between.
     */
    sealed interface MediaPart : ChatRow {
        val bubble: Bubble
        override val group: String get() = bubble.message.id
    }

    data class MediaTop(override val bubble: Bubble) : MediaPart {
        override val key: String get() = topKey(bubble.message.id)
        override val type: String get() = "media/top"
    }

    /**
     * Item [at] of a picture message (MediaContent.items). [trayBefore]: the item before it has replies under it, whose
     * tray reaches this one (no gap between them).
     */
    data class MediaItem(
        override val bubble: Bubble,
        val at: Int,
        val trayBefore: Boolean,
        val fold: ReplyFold.Fold? = null,
        /** The whole message's pictures are collapsed (ReplyFold): the first item shows their one slim line ([fold]), the others nothing; the rows stay so opening them is one eased move. */
        val hidden: Boolean = false,
        /**
         * This picture's own thread folded ([fold] of this item): its card holds the whole thread, folded and opened
         * ([FoldTray]), and no [MediaTray] rows follow it.
         */
        val card: FoldTray? = null,
        /**
         * Its message's several pictures fold into the card at its end ([MediaBottom.card]): [hidden] comes and goes
         * with that fold, and its height eases with the card's move.
         */
        val eases: Boolean = false,
        /**
         * Pictures taken close together (2026-12-31, hen; [PictureGroups]): this row is all of them, the big one and the strip
         * of small ones under it, and [at] the first of them. Which one is big is the screen's own; until it is turned, the
         * main one. The replies to each are rows under this one, and the screen shows those of the big one. Null: one item.
         */
        val pictures: PictureGroup? = null,
        /** With [pictures]: those with replies (or one being written), by item id: a small mark on them. */
        val replied: Set<String> = emptySet(),
    ) : MediaPart {
        val item: AttachmentContent get() = bubble.message.media!!.items[at]

        /** The items of [pictures], or the one. */
        val items: List<AttachmentContent> get() = pictures?.let { bubble.message.media!!.items.slice(it.places) } ?: listOf(item)

        /** The row starts with the picture itself (no words, fold line or closed card first): its shadow falls on what is over it. */
        val pictureAtTop: Boolean get() = item.kind != MediaKind.FILE && !hidden && (if (card != null) fold?.open == true else fold == null && (pictures?.let { bubble.message.media!!.items[it.main] } ?: item).text.isBlank())

        /** The row ends with the picture itself (a card ends with its replies, a video with its controls, pictures taken close together with their strip): its shadow falls on what is under it. */
        val pictureAtEnd: Boolean get() = item.kind == MediaKind.IMAGE && !hidden && card == null && pictures == null && (fold == null || fold.open)
        override val key: String get() = itemKey(bubble.message.id, item.id)
        override val type: String get() = if (item.kind == MediaKind.FILE) "media/file" else if (pictures != null) "media/group" else if (fold != null) "media/item+fold" else "media/item"
        override val spaceAbove: Boolean get() = false
    }

    /**
     * A picture message whose reply to the whole message has its latest part close below ([ReplyFold]): its pictures
     * collapsed to one slim line ([fold]: small thumbnails, its words, ⌄ to open them in place) in place of all its items;
     * its words and its tray of replies stay. Its key is the message's "all items".
     */
    data class MediaFolded(override val bubble: Bubble, val fold: ReplyFold.Fold) : MediaPart {
        override val key: String get() = itemKey(bubble.message.id, "*")
        override val type: String get() = "media/folded"
        override val spaceAbove: Boolean get() = false
    }

    /**
     * Some of the replies to one item of a picture message, under it: row [chunk] of its tray, oldest first. [opens]:
     * the tray's first row; [closes]: its last. [parts]: the thread's later parts that start here (a divider each).
     * [live]: their live drafts in the picture's thread, at the tray's end (its last row); a picture with no replies
     * yet has a tray of only them while they write.
     */
    data class MediaTray(override val bubble: Bubble, val item: String, val chunk: Int, val replies: List<TextMessage>, val opens: Boolean, val closes: Boolean, val parts: List<Part>, val live: List<LiveDraft>, val after: Int = 0, val nextAt: Long = 0L, val later: String? = null) : MediaPart {
        override val key: String get() = trayKey(bubble.message.id, item, chunk)
        override val type: String get() = "media/tray"
        override val spaceAbove: Boolean get() = false
    }

    /**
     * A picture message's bottom half bubble (its caption and time; nothing while it is mine and its caption is still
     * being written), with the whole message's thread ([thread]) in its foot and their live drafts in it at its end
     * ([live]), the faces of its gap ([marks]) and my last reply that stayed under it. Its key is the message's id.
     * [caption]: theirs sent pictures first, its caption still being written (2026-11-30, hen: "exactly the same as
     * live-typing a message"): the words so far as a live draft is, with their caret and the clock's time now, which
     * moves on as the minute turns; null once it came, or its box closed by itself (MediaSharing.shownAt).
     */
    data class MediaBottom(
        override val bubble: Bubble, val marks: List<ReadMarks.Mark>, val thread: Thread?, val keptReply: String?, val keptMarks: List<ReadMarks.Mark>, val live: List<LiveDraft>, val caption: LiveDraft?,
        /**
         * Several pictures whose reply to the WHOLE message goes on below (2026-12-07, hen's G for many pictures): the
         * card in the bottom half's place ([fold] the whole message's), its words and time and the whole message's
         * thread in it ([card]; no [thread] then); folded, its pictures are [MediaItem.hidden] and it hints at them.
         */
        val fold: ReplyFold.Fold? = null,
        val card: FoldTray? = null,
    ) : MediaPart {
        override val key: String get() = bubble.message.id
        override val type: String get() = if (card != null) "media/bottom+card" else if (thread != null) "media/bottom+tray" else "media/bottom"
        override val spaceAbove: Boolean get() = false
    }

    /** Two video bursts that overlap in time, side by side; [mine]: the one of them the faces' gap is under (its id), with [marks]. */
    data class Paired(val earlier: Bubble, val later: Bubble, val mine: String?, val marks: List<ReadMarks.Mark>) : ChatRow {
        override val key: String get() = "pair@" + earlier.message.id
        override val type: String get() = "pair"
    }

    /**
     * Push-to-talk the chat doesn't keep: one burst's muted line, or a run of them (both sides, nothing else between,
     * ten minutes apart at most) as one line. [key] is the run's first burst's, so a burst joining the run changes
     * nothing but what the line says.
     */
    data class Trace(val run: List<TextMessage>) : ChatRow {
        override val key: String get() = "trace@" + run.first().id
        override val type: String get() = "trace"
    }

    /**
     * Replies that came after other messages, where they came (Replies.Piece): what they answer ([root], its [item]),
     * the replies, this part's place in its thread ([before] it and [after] it; [latest]: the last part; [nextAt]: when
     * the next came, 0 for none), the rows a tap goes to ([earlier]: the part before, or the message; [later]: the
     * next part), whether it shows its picture across the screen ([wide]), and my last reply here with its gap's faces.
     * A long one is several rows: this one has its head and its first [ChatRows.TRAY_CHUNK] [replies], and [more] says
     * [PieceTray] rows follow with the rest (the faces are then under the last of them). [up]: the row of what it
     * answers (the picture's, or the message's). [live]: their live drafts in the thread, at the end of its latest part.
     */
    data class Piece(
        override val key: String,
        val root: TextMessage,
        val item: String,
        val replies: List<TextMessage>,
        val latest: Boolean,
        val before: Int,
        val after: Int,
        val nextAt: Long,
        val earlier: String,
        val later: String?,
        val wide: Boolean,
        val mineLast: String?,
        val marks: List<ReadMarks.Mark>,
        /** The gap after this part ([ReadMarks.foot]) where [marks] sit; null when they are under a later row of it. */
        val foot: String?,
        val more: Boolean,
        val up: String,
        val live: List<LiveDraft>,
        /** The latest part of a reply to a whole picture message whose message is folded above ([ReplyFold]): it shows the full message over its replies. */
        val showMessage: Boolean = false,
        /** A latest part that shows its whole thread (the original is folded): where each run starts, for its time divider. */
        val dividers: List<Part> = emptyList(),
        /** The latest part of a reply to a text message: its head has the message's words whole, not cut short, as a picture's latest part shows its picture (not when the reader opened the message in place close above). */
        val fullText: Boolean = false,
    ) : ChatRow {
        override val type: String get() = if (showMessage) "piece+message" else if (wide) "piece+picture" else "piece"
    }

    /**
     * More of a long [Piece]'s replies: row [chunk] (1 and on) of the part whose key is [piece], which is this row's
     * [group]. [closes]: the last row, with the link to the thread's later replies ([after], [nextAt], [later]) and
     * the faces, and their live drafts in the thread when it is the latest part's ([live]).
     */
    data class PieceTray(
        val piece: String,
        val chunk: Int,
        val root: TextMessage,
        val item: String,
        val replies: List<TextMessage>,
        val closes: Boolean,
        val after: Int,
        val nextAt: Long,
        val later: String?,
        val mineLast: String?,
        val marks: List<ReadMarks.Mark>,
        val foot: String?,
        val wide: Boolean,
        val live: List<LiveDraft>,
        val dividers: List<Part> = emptyList(),
    ) : ChatRow {
        override val key: String get() = "$piece/$chunk"
        override val type: String get() = "piece/tray"
        override val group: String get() = piece
        override val spaceAbove: Boolean get() = false
    }

    companion object {
        /** The keys of a picture message's rows (its bottom half's is the message's id). */
        fun topKey(message: String): String = "$message/top"
        fun itemKey(message: String, item: String): String = "$message/item/$item"
        fun trayKey(message: String, item: String, chunk: Int): String = "$message/tray/$item/$chunk"

        /** A message row's kind: one with replies in it is a kind of its own (its tray is a lot to make). */
        fun typeOf(message: TextMessage, tray: Boolean): String = when {
            message.media != null -> if (tray) "media+tray" else "media"
            message.clip != null -> "clip"
            message.call != null -> "call"
            message.location != null -> if (tray) "location+tray" else "location"
            else -> if (tray) "text+tray" else "text"
        }
    }
}

/**
 * Someone's live draft as it stands ([who]: null one to one), with their caret (start to end) when they said, and what
 * it answers ([replyTo]; null: a plain message, or an older app's).
 */
/** [voiceMs]: a push's words being said, that long so far (2026-12-10, hen: B, a microphone for the caret); -1: typed. */
data class ChatDraftLine(val who: String?, val text: String, val caret: Pair<Int, Int>?, val replyTo: ReplyRef?, val voiceMs: Long = -1)

/**
 * A live draft written in a thread (2026-11-30, hen: "if someone live-types inside a thread, I want to see it live in
 * the thread"): the thread on message [root]'s [item] ("" the whole message), and the row it shows in ([row], the key
 * of the thread's latest part's last row, or of what holds the replies under the message; null: that row isn't among
 * the rows shown, so it is at the chat's end).
 */
data class ThreadDraft(val draft: ChatRow.LiveDraft, val root: String, val item: String, val row: String?)

/**
 * A reply just sent from a writing box (2026-12-02, hen: the box turns into the reply in place): the box's [key], the
 * thread it answers ([root], [item]), its [text] and when it was sent. Until the reply lands in its thread it shows as the
 * box's draft chip (mine); then the reply's chip takes the box's key ([ChatRows.chipKey]) and a later part the box
 * started takes its part row's, so nothing is removed and added.
 */
data class SentBox(val key: String, val root: String, val item: String, val text: String, val at: Long) {
    /** The reply of [thread] (its replies, oldest first) that this box became: mine, the same words (or covered: a private one), sent from [at] on. */
    fun landedIn(thread: List<TextMessage>): TextMessage? = thread.firstOrNull { it.outgoing && ((it.body == text && it.at >= at - SKEW_MS) || (it.covered && it.at >= at)) }

    companion object {
        /** A reply from a box may be stamped a little before the phone's clock says it was sent (the server's is ahead or behind). */
        const val SKEW_MS = 10_000L
    }
}

/** What a chat's rows are worked out from. */
class ChatRowsInput(
    /** The whole chat, oldest first. */
    val messages: List<TextMessage>,
    /** How many of its newest messages are shown. */
    val window: Int,
    /** A group's other members; null: one to one. */
    val members: List<String>?,
    /** One to one: the other user while I see them online (their face goes to the chat's end once they read all of mine, ReadMarks.toEnd). */
    val endReaders: Set<String>,
    /** Messages of mine taken as read by those who had the chat in view as they were sent, by message id. */
    val predicted: Map<String, Set<String>>,
    /** Push-to-talk kept here as messages: voice bursts, video bursts (voice messages always stay). */
    val keepVoice: Boolean,
    val keepVideo: Boolean,
    /** This phone's own burst now (its clip, when it started), the chat's talker's, and what plays (and whether live). */
    val ownClip: String?,
    val ownStartedAt: Long?,
    val talkerClip: String?,
    val playingClip: String?,
    val playingLive: Boolean,
    /** The live row is drawn elsewhere (the floating chat): a burst has no row here while it is live. */
    val liveElsewhere: Boolean,
    /** Their live drafts as they stand. */
    val drafts: List<ChatDraftLine>,
    /** The live edits of the chat's messages, by id (MessagingState.liveEdits): a caption being written among them. */
    val liveEdits: Map<String, LiveEdit>,
    val suggestCall: Boolean,
    val now: Long,
    /** The chat's screen in dp, for ReplyFold (a picture shown once on a screen); 0: nothing folds. */
    val viewport: ReplyFold.Viewport = ReplyFold.Viewport(0, 0),
    /** Replies just sent from a writing box ([SentBox]), until they have landed in their thread. */
    val sentBoxes: List<SentBox> = emptyList(),
    /** The writing box open in the chat (2026-12-02, hen): a chip of its own in the tray where its reply will land ([SentBox.key] is its chip's, kept when it is sent). */
    val box: SentBox? = null,
    /** The folds the reader opened in place (ReplyFold.Fold.key), kept per phone. */
    val opened: Set<String> = emptySet(),
    /** The messages (replies too) that were unread as the chat opened: a line over each run of them ([ChatRow.UnreadLine]). */
    val unread: Set<String> = emptySet(),
    /** Pushes not drawn while their words go as a text (TalkUiState.wordsHidden): the writing box or a live draft has them. */
    val wordsHidden: Set<String> = emptySet(),
) {
    /** The same, showing the newest [window] messages. */
    fun showing(window: Int): ChatRowsInput = if (window == this.window) this else with(window, now)

    /** The same, at [now] (a later clock: the minute turned while a draft shows). */
    fun at(now: Long): ChatRowsInput = if (now == this.now) this else with(window, now)

    private fun with(window: Int, now: Long) = ChatRowsInput(
        messages, window, members, endReaders, predicted, keepVoice, keepVideo, ownClip, ownStartedAt, talkerClip, playingClip, playingLive,
        liveElsewhere, drafts, liveEdits, suggestCall, now, viewport, sentBoxes, box, opened, unread, wordsHidden,
    )
}

/**
 * A chat's rows, newest first (the list is upside down: [rows]`[0]` is at its end), with what the screen needs beside
 * them. Worked out in one go by [build], away from the main thread, from the whole chat: who replied to what, how far
 * each message got, where the faces sit, which videos pair and which pushes run together are found over all of it, and
 * only then the newest [ChatRowsInput.window] messages' rows are made. So a row is the same (its key, what it shows)
 * however much of the history is shown, and showing more only adds rows above (2026-11-29, hen: "I think it's
 * architecture"; worked out over the shown part only, the rows at its edge changed under the finger as it grew).
 */
class ChatRows private constructor(
    val rows: List<ChatRow>,
    /** Where each row is in [rows], by its key. */
    val index: Map<String, Int>,
    /** The whole chat these rows were worked out from, oldest first, and how many of its newest messages are shown. */
    val messages: List<TextMessage>,
    val window: Int,
    /** Older messages than the ones shown exist. */
    val more: Boolean,
    /** The chat as the faces see it: [messages] with what is taken as read (ChatRowsInput.predicted) read. */
    val readers: List<TextMessage>,
    /** Their live drafts' rows at the chat's end (the first of [rows], after a suggested call). */
    val drafts: List<ChatRow.LiveDraft>,
    /** Their live drafts written in a thread: in the thread's own row where it is shown, else at the chat's end too. */
    val threadDrafts: List<ThreadDraft>,
    /** When the first caption box still open here closes by itself (MediaSharing.captionClosesAt); null: none open. */
    val captionClosesAt: Long?,
    /** How far each message of mine got, by id. */
    val reaches: Map<String, ReadMarks.Reach>,
    /** Every face and the gap it is in, and the faces of each gap by its message's id. */
    val places: List<ReadMarks.Place>,
    val marks: Map<String, List<ReadMarks.Mark>>,
    /** The chat's threads and how they fall in time. */
    val replies: Replies,
    val timeline: Replies.Timeline,
    /** The threads whose picture is folded in their message (ReplyFold), by message id and item ("" the whole message). */
    val folds: Map<Pair<String, String>, ReplyFold.Fold>,
    private val live: Live,
) {
    /**
     * My last message (a reply too) as these rows have it: its faces' room is always kept (2026-12-02, hen). Taken from
     * the same rows as the gaps it keeps, never from messages newer than them: a reply just sent (in the messages before
     * the rows have it) made the gap under the one before it lose its keep for the frames until the rows caught up, and
     * the chat jumped by a faces' room at the start of Send (hen's recording of 17:42).
     */
    val lastMine: String? by lazy { messages.filter { it.outgoing && !it.deleted }.maxByOrNull { it.at }?.id }

    /** The live drafts' part, carried from one build to the next: which draft a message was, so it keeps the draft's row. */
    internal class Live(
        val lastNewest: String?,
        val generation: Map<String, Int>,
        /** Messages that were drafts on screen: their row's key, and what the draft said last. */
        val landedKey: Map<String, String>,
        val landedText: Map<String, String>,
        val lastDrafts: List<ChatDraftLine>,
        /** The draft just turned into a message, until the draft itself is gone: not shown twice. */
        val guard: Map<String, Set<String>>,
        /** Replies that were drafts in their thread: the draft's key, which their chip keeps (by the reply's id). */
        val landedChip: Map<String, String>,
        /**
         * Later parts of a thread that a draft started: the draft's part row's key, which the part keeps (by its first
         * reply's id).
         */
        val landedPart: Map<String, String>,
        /** The drafts shown as the start of a later part of their thread: that part row's key, by the draft's. */
        val draftParts: Map<String, String>,
    )

    companion object {
        /** How many replies one row of a tray holds, where trays are rows of their own (a picture's, a later part's). */
        const val TRAY_CHUNK = 6
        private const val RUN_GAP_MS = 10 * 60_000L
        private const val SHORT_MS = 500L
        private const val MINUTE_MS = 60_000L

        /**
         * When the clock's minute turns next after [at] (every time zone is whole minutes off UTC): a live draft's
         * time is worked out again then, while one shows.
         */
        fun nextMinute(at: Long): Long = (at / MINUTE_MS + 1) * MINUTE_MS

        /**
         * The rows of [input]. [previous]: the rows there were (null: none yet): a row equal to the one there was under
         * its key is that very one, so whoever draws the rows has nothing to do for it; and a draft that was showing
         * gives its row to the message it became.
         */
        fun build(input: ChatRowsInput, words: ChatWords, previous: ChatRows?): ChatRows {
            // Pictures sent first whose caption box closed by itself (2026-11-30, hen's S25): from here on a message
            // like any other; the first still open says when the rows are worked out again.
            var captionClosesAt: Long? = null
            // A push whose words came as a text (2026-12-10, hen: B): the text is it, with its voice on the chip.
            // One whose words are going as a text (2026-12-12, hen): not drawn until that text lands, as if just sent.
            val voiced = input.messages.mapNotNullTo(HashSet()) { it.voice?.clip }.apply { addAll(input.wordsHidden) }
            val shownMessages = if (voiced.isEmpty()) input.messages else input.messages.filter { it.id !in voiced }
            val messages = if (shownMessages.none { it.media?.quiet == true }) shownMessages else shownMessages.map { m ->
                val signal = input.liveEdits[m.id]?.at
                val closes = com.chencohen.ptt.media.MediaSharing.captionClosesAt(m, signal) ?: return@map m
                if (input.now >= closes) com.chencohen.ptt.media.MediaSharing.shownAt(m, signal, input.now)
                else m.also { captionClosesAt = minOf(captionClosesAt ?: closes, closes) }
            }
            val members = input.members
            fun keeps(m: TextMessage): Boolean = m.clip?.let { it.kind == ClipKind.VOICE || it.missed || it.keptBlobs.isNotEmpty() || it.text != null || (if (it.video) input.keepVideo else input.keepVoice) } ?: true
            val byId = messages.associateBy { it.id }
            val place = HashMap<String, Int>(messages.size * 2)
            messages.forEachIndexed { i, m -> place[m.id] = i }

            // Over the whole chat: threads, how far each got, the faces, pairs, runs, names.
            val replies = Replies(messages) { it.clip != null && !it.deleted && keeps(it) }
            val timeline = replies.timeline(messages)
            val reaches = ReadMarks.reaches(messages, members)
            val predicted = input.predicted
            val readerMessages = if (predicted.isEmpty()) messages else messages.map { m ->
                val who = predicted[m.id] ?: return@map m
                if (members == null) {
                    if (m.status != MessageStatus.READ) m.copy(status = MessageStatus.READ, readAt = m.readAt ?: m.at) else m
                } else {
                    m.copy(readBy = who.associateWith { m.at } + m.readBy)
                }
            }
            // Every reply is a place for faces too, in its thread (ReadMarks.inThreads).
            val anchored = { it: TextMessage -> it.clip == null || it.deleted || keeps(it) }
            val places = ReadMarks.places(readerMessages, members, anchor = anchored).let { all ->
                if (members != null) return@let all
                val end = messages.lastOrNull()?.takeIf { !it.outgoing && it.id !in replies.inThread && anchored(it) }
                ReadMarks.toEnd(all, messages.lastOrNull { it.outgoing && anchored(it) && it.id !in replies.inThread }?.id, end, input.endReaders)
            }.let { ReadMarks.inThreads(it, replies, timeline) }
            val marks = ReadMarks.gaps(places)
            val pairs = ReadMarks.overlappingVideos(messages.filter { keeps(it) }, input.now)
            val pairedEarlier = pairs.values.toSet()
            val runs = traceRuns(messages, ::keeps, input.ownClip, input.talkerClip, replies.inThread)
            val named = if (members == null) emptySet() else buildSet {
                var prev: TextMessage? = null
                for (m in messages) {
                    if (!m.outgoing && (prev == null || prev.outgoing || prev.author != m.author)) add(m.id)
                    prev = m
                }
            }

            // The live drafts, and the draft the newest message was.
            val newest = messages.lastOrNull()
            val was = previous?.live ?: Live(newest?.id, emptyMap(), emptyMap(), emptyMap(), emptyList(), emptyMap(), emptyMap(), emptyMap(), emptyMap())
            var lastNewest = was.lastNewest
            var generation = was.generation
            var landedKey = was.landedKey
            var landedText = was.landedText
            var guard = was.guard
            var landedChip = was.landedChip
            var landedPart = was.landedPart
            fun draftKey(who: String?) = "draft/" + (who ?: "") + "/" + (generation[who ?: ""] ?: 0)
            if (newest != null && newest.id != lastNewest) {
                lastNewest = newest.id
                val from = if (newest.outgoing || newest.clip != null || newest.call != null || newest.location != null) null else was.lastDrafts.firstOrNull { it.who == null || it.who == newest.author }
                if (from != null) {
                    val who = from.who ?: ""
                    // A reply that goes into its thread lands there, not in the draft's row at the chat's end: written in
                    // that thread, its chip keeps the draft's key (the draft's chip becomes it), and a later part the
                    // draft started keeps the draft's part row.
                    val key = draftKey(from.who)
                    if (newest.id !in replies.inThread) {
                        landedKey = landedKey + (newest.id to key)
                        landedText = landedText + (newest.id to from.text)
                    } else if (threadOf(from.replyTo, byId)?.first?.id == replies.rootOf(newest)) {
                        landedChip = landedChip + (newest.id to key)
                        val part = was.draftParts[key]
                        if (part != null && timeline.pieces.any { it.replies.first().id == newest.id }) landedPart = landedPart + (newest.id to part)
                    }
                    generation = generation + (who to (generation[who] ?: 0) + 1)
                    guard = guard + (who to setOf(from.text, newest.body))
                }
            }
            val shownDrafts = input.drafts.filter { it.text !in guard[it.who ?: ""].orEmpty() }
            /** A later part's row key: the draft's part row's, for a part a draft started. */
            fun partKey(piece: Replies.Piece): String = landedPart[piece.replies.first().id] ?: piece.key

            fun bubble(m: TextMessage) = ChatRow.Bubble(
                m, showAuthor = m.id in named, reach = reaches[m.id], live = input.talkerClip == m.id || input.ownClip == m.id,
                liveSince = input.ownStartedAt?.takeIf { input.ownClip == m.id }, time = ChatTones.stampOf(m, words.time(m.shownAt)),
            )
            fun liveNow(m: TextMessage) = input.talkerClip == m.id || input.ownClip == m.id || (input.playingClip == m.id && input.playingLive)

            // The rows of the newest messages, newest first.
            val start = (messages.size - input.window).coerceAtLeast(0)
            val flow = ArrayList<Pair<Long, Any>>()
            for (i in start until messages.size) messages[i].let { if (it.id !in replies.inThread) flow += it.at to it }
            for (piece in timeline.pieces) if ((place[piece.replies.first().id] ?: -1) >= start) flow += piece.at to piece
            for (i in start until messages.size) for (note in com.chencohen.ptt.location.LocationNote.of(messages[i])) flow += note.at to ChatRow.LocationLine(note, messages[i].outgoing, if (members != null) messages[i].author else null)
            flow.sortBy { it.first }
            // Pictures taken close together (PictureGroups), by message. One of a group doesn't fold by itself: it is one of
            // the strip's, and its thread is whole under the group while it is the big one.
            val groups = HashMap<String, List<PictureGroup>>()
            for ((_, entry) in flow) {
                val m = entry as? TextMessage ?: continue
                val items = m.media?.items?.takeIf { it.size > 1 && !m.deleted } ?: continue
                PictureGroups.of(items).takeIf { it.isNotEmpty() }?.let { groups[m.id] = it }
            }
            fun groupAt(m: TextMessage, i: Int): PictureGroup? = groups[m.id]?.firstOrNull { i in it.places }
            val folds = ReplyFold.decide(flow, replies, timeline, input.viewport, ::partKey, { words.time(it.shownAt) }, input.opened).let { all ->
                if (groups.isEmpty()) all else all.filterKeys { (id, item) ->
                    val m = byId[id]
                    item.isEmpty() || m == null || groupAt(m, m.media?.items?.indexOfFirst { it.id == item } ?: -1) == null
                }
            }

            val rows = ArrayList<ChatRow>(flow.size + 8)
            if (input.suggestCall) rows += ChatRow.SuggestCall
            val clock = words.time(input.now)
            // Replies sent from a writing box: until they land, the box's chip in its thread; landed, the reply keeps its key.
            val boxLines = ArrayList<Pair<ChatDraftLine, ChatRow.LiveDraft>>()
            for (box in input.sentBoxes) {
                val root = byId[box.root]?.takeIf { it.replyTo == null && !it.deleted } ?: continue
                val item = box.item.takeIf { i -> i.isNotEmpty() && root.media?.items?.any { it.id == i } == true }.orEmpty()
                val landed = box.landedIn(replies.of(root.id, item).filter { (landedChip[it.id] ?: box.key) == box.key })
                if (landed != null) {
                    landedChip = landedChip + (landed.id to box.key)
                    if (timeline.pieces.any { it.replies.first().id == landed.id }) landedPart = landedPart + (landed.id to partOf(box.key))
                    continue
                }
                boxLines += ChatDraftLine(null, box.text, null, ReplyRef(root.id, item)) to ChatRow.LiveDraft(box.key, null, box.text, null, clock, mine = true)
            }
            // The writing box that is open: a chip of its own where its reply will land, which keeps its key once sent.
            input.box?.takeIf { open -> input.sentBoxes.none { it.key == open.key } }?.let { open ->
                val root = byId[open.root]?.takeIf { it.replyTo == null && !it.deleted }
                if (root != null) {
                    val item = open.item.takeIf { i -> i.isNotEmpty() && root.media?.items?.any { it.id == i } == true }.orEmpty()
                    boxLines += ChatDraftLine(null, "", null, ReplyRef(root.id, item)) to ChatRow.LiveDraft(open.key, null, "", null, clock, mine = true, box = true)
                }
            }
            val draftRows = (if (members == null) shownDrafts.take(1) else shownDrafts).map { line ->
                line to ChatRow.LiveDraft(draftKey(line.who), line.who, line.text, line.caret, clock, voiceMs = line.voiceMs)
            } + boxLines
            // A draft written in a thread (a reply being written) shows in the thread, where its reply will land: at the
            // end of its latest run (its latest later part, else under the message) when nothing came after it, else
            // at the chat's end as the start of a later part of its own; at the chat's end too when its row isn't shown.
            val newParts = ArrayList<Triple<ChatRow.LiveDraft, TextMessage, String>>()
            val threadDrafts = draftRows.mapNotNull { (line, row) ->
                val (root, item) = threadOf(line.replyTo, byId) ?: return@mapNotNull null
                if (replies.joinsLatest(messages, root.id, item)) return@mapNotNull ThreadDraft(row, root.id, item, placeOf(root, item, replies, timeline, ::partKey))
                newParts += Triple(row, root, item)
                ThreadDraft(row, root.id, item, partOf(row.key))
            }
            // A thread with a draft starting its next part: that part is its latest now, as it will be.
            val startsPart = newParts.mapTo(HashSet()) { it.second.id to it.third }
            val liveAt: Map<String, List<ChatRow.LiveDraft>> = threadDrafts.filter { it.row != null }.groupBy({ it.row!! }, { it.draft })
            val placed = HashSet<String>()
            fun liveFor(key: String): List<ChatRow.LiveDraft> = liveAt[key]?.also { placed += key }.orEmpty()
            // One picture shows big once (2026-12-07, hen: a picture's thread and a reply to its whole message showed it
            // big twice, "I thought only the last reply show the full image"): of the threads whose latest part would show
            // the same picture across the screen, only the newest part does; the others have the slim line's small hint.
            val bigPart = HashMap<Pair<String, String>, Pair<String, Int>>()
            flow.forEachIndexed { i, (_, entry) ->
                if (entry !is Replies.Piece) return@forEachIndexed
                val root = byId[entry.root] ?: return@forEachIndexed
                if (timeline.piecesOf(root.id, entry.item).lastOrNull() !== entry || (root.id to entry.item) in startsPart) return@forEachIndexed
                val picture = shownPicture(root, entry.item) ?: return@forEachIndexed
                bigPart[root.id to picture] = entry.item to i
            }
            for ((_, root, item) in newParts) shownPicture(root, item)?.let { bigPart[root.id to it] = item to Int.MAX_VALUE }
            fun showsBig(root: TextMessage, item: String): Boolean {
                val picture = shownPicture(root, item) ?: return false
                return bigPart[root.id to picture]?.first == item
            }
            val draftsAt = rows.size
            var newerDay: Long? = null
            fun divider(day: Long) {
                rows += ChatRow.Day(day, words.dayLabel(day))
            }
            for (n in flow.indices.reversed()) {
                val (at, entry) = flow[n]
                val day = words.dayOf(at)
                newerDay?.let { if (it != day) divider(it) }
                newerDay = day
                if (entry is ChatRow.LocationLine) {
                    rows += entry
                    continue
                }
                if (entry is Replies.Piece) {
                    val root = byId[entry.root] ?: continue
                    val parts = timeline.piecesOf(root.id, entry.item)
                    val at0 = parts.indexOfFirst { it === entry }
                    val later = parts.drop(at0 + 1)
                    val mineLast = entry.replies.lastOrNull { it.outgoing }
                    val foot = ReadMarks.foot(entry.replies.first().id)
                    val pieceMarks = marks[foot].orEmpty()
                    // What it answers: the picture's own row, or the message's.
                    val up = if (entry.item.isNotEmpty() && !root.deleted && root.media?.items?.any { it.id == entry.item } == true) ChatRow.itemKey(root.id, entry.item) else root.id
                    val latest = parts.lastOrNull() === entry && (root.id to entry.item) !in startsPart
                    val chunks = entry.replies.chunked(TRAY_CHUNK)
                    val key = partKey(entry)
                    val wide = latest && showsBig(root, entry.item)
                    // Newest first: the last of its rows comes first.
                    for (n in chunks.lastIndex downTo 1) {
                        val closes = n == chunks.lastIndex
                        rows += ChatRow.PieceTray(
                            piece = key, chunk = n, root = root, item = entry.item, replies = chunks[n], closes = closes,
                            after = if (closes) later.sumOf { it.replies.size } else 0,
                            nextAt = if (closes) later.firstOrNull()?.at ?: 0L else 0L,
                            later = if (closes) later.firstOrNull()?.let(::partKey) else null,
                            mineLast = if (closes) mineLast?.id else null,
                            marks = if (closes) pieceMarks else emptyList(),
                            foot = if (closes) foot else null,
                            wide = wide,
                            live = liveFor("$key/$n"),
                        )
                    }
                    val whole = chunks.size == 1
                    rows += ChatRow.Piece(
                        key = key,
                        root = root,
                        item = entry.item,
                        replies = chunks[0],
                        latest = latest,
                        before = replies.of(root.id, entry.item).count { it.at < entry.at },
                        after = later.sumOf { it.replies.size },
                        nextAt = later.firstOrNull()?.at ?: 0L,
                        earlier = parts.getOrNull(at0 - 1)?.let(::partKey) ?: up,
                        later = later.firstOrNull()?.let(::partKey),
                        wide = wide,
                        mineLast = if (whole) mineLast?.id else null,
                        marks = if (whole) pieceMarks else emptyList(),
                        foot = if (whole) foot else null,
                        more = !whole,
                        up = up,
                        live = if (whole) liveFor(key) else emptyList(),
                        // A reply to the whole of a message of several pictures, folded above: the message whole here (2026-12-06, hen).
                        showMessage = latest && entry.item.isEmpty() && !root.deleted && (root.media?.items?.size ?: 0) > 1 && folds[root.id to ""]?.open == false,
                        // As a picture's latest part always shows its picture big: unless the reader opened the message in place close above.
                        fullText = latest && entry.item.isEmpty() && !root.deleted && ReplyFold.foldsAsText(root) && folds[root.id to ""] != null,
                    )
                    continue
                }
                val message = entry as TextMessage
                val earlier = pairs[message.id]?.let { byId[it] }
                if (earlier != null) {
                    val mine = if (earlier.outgoing) earlier else message
                    rows += ChatRow.Paired(bubble(earlier), bubble(message), mine.id.takeIf { mine.outgoing }, marks[mine.id].orEmpty())
                    continue
                }
                if (message.id in pairedEarlier) continue
                val clip = message.clip
                // A burst the chat doesn't keep: nothing while it is live or still being recorded, then a muted line,
                // at the last burst of its run.
                if (clip != null && !message.deleted && !keeps(message)) {
                    if (clip.durationMs >= SHORT_MS && !liveNow(message) && message.id !in runs.second) rows += ChatRow.Trace(runs.first[message.id] ?: listOf(message))
                    continue
                }
                if (input.liveElsewhere && clip != null && !message.deleted && liveNow(message)) continue
                // The message a draft became keeps the draft's row only while it is a plain message. Once a thread grows
                // under it (a reply, the writing box opened on it, a draft written in its thread) it is a message's row
                // for good, with its tray where the box and the replies go (2026-12-14, hen: "when someone live typing i
                // still can't response on the previous message"; the box's chip had no row to stand in and fell to the
                // chat's end, and the opening gave up).
                if (message.id in landedKey && (replies.threads[message.id] != null || threadDrafts.any { it.root == message.id })) landedKey = landedKey - message.id
                val landed = landedKey[message.id]
                if (landed != null) {
                    rows += ChatRow.Landed(landed, message, if (members != null) message.author else null, landedText[message.id], ChatTones.stampOf(message, words.time(message.shownAt)), marked = marks[message.id].orEmpty().isNotEmpty())
                    continue
                }
                val keptReply = replies.threads[message.id]?.values?.flatten()?.filter { it.id in timeline.kept && it.outgoing }?.maxByOrNull { it.at }
                val threads = replies.threads[message.id]?.mapValues { (item, thread) ->
                    tray(item, thread, timeline.piecesOf(message.id, item), folds[message.id to item], ::partKey)
                }.orEmpty()
                // Theirs too: the chat's last message when their face is at the end (ReadMarks.toEnd).
                val own = marks[message.id].orEmpty()
                val media = message.media?.takeIf { !message.deleted }
                if (media != null) {
                    // A picture message, newest first: its bottom half, each item from the last with its tray's rows
                    // under it (so before it here), its top half.
                    val b = bubble(message)
                    val wholeFold = folds[message.id to ""]
                    // Several pictures: the whole message's fold is the card in the bottom half's place, the pictures above it.
                    val wholeCard = wholeFold?.takeIf { media.items.size > 1 }?.let { foldTray(replies.of(message.id, ""), timeline.piecesOf(message.id, ""), ::partKey) }
                    rows += ChatRow.MediaBottom(
                        b, own, if (wholeCard != null) null else threads[""], keptReply?.id, marks[ReadMarks.foot(message.id)].orEmpty(), liveFor(message.id), captionOf(message, members != null, input.liveEdits[message.id], clock),
                        fold = wholeFold?.takeIf { wholeCard != null }, card = wholeCard,
                    )
                    // A picture with no replies whose first is being written: a tray of the draft alone.
                    fun hasTray(i: Int) = threads[media.items[i].id] != null || ChatRow.trayKey(message.id, media.items[i].id, 0) in liveAt
                    // Collapsed whole: one slim line for all its pictures (their trays stay under it, in the bottom half's foot).
                    val collapsedAll = wholeFold != null && !wholeFold.open
                    for (i in media.items.indices.reversed()) {
                        val itemId = media.items[i].id
                        // Folded, its tray is the thread's first part only, then the link down (tray()).
                        val thread = threads[itemId]
                        // A picture's own fold: one card, its whole thread in it either way (FoldTray), no tray rows.
                        val pictureFold = folds[message.id to itemId]
                        val card = pictureFold?.takeIf { !collapsedAll }?.let { foldTray(replies.of(message.id, itemId), timeline.piecesOf(message.id, itemId), ::partKey) }
                        if (card != null) {
                            // (Nothing to put under it: the tray rows are the card's.)
                        } else if (thread != null && thread.replies.isEmpty() && thread.later != null) {
                            rows += ChatRow.MediaTray(b, itemId, 0, emptyList(), opens = true, closes = true, parts = emptyList(), live = liveFor(ChatRow.trayKey(message.id, itemId, 0)), after = thread.after, nextAt = thread.nextAt, later = thread.later)
                        } else if (thread != null) {
                            val chunks = thread.replies.chunked(TRAY_CHUNK)
                            for (n in chunks.indices.reversed()) {
                                val ids = chunks[n].mapTo(HashSet()) { it.id }
                                rows += ChatRow.MediaTray(b, thread.item, n, chunks[n], opens = n == 0, closes = n == chunks.lastIndex, parts = thread.parts.filter { it.first in ids }, live = liveFor(ChatRow.trayKey(message.id, itemId, n)), after = if (n == chunks.lastIndex) thread.after else 0, nextAt = thread.nextAt, later = if (n == chunks.lastIndex) thread.later else null)
                            }
                        } else if (hasTray(i)) {
                            rows += ChatRow.MediaTray(b, itemId, 0, emptyList(), opens = true, closes = true, parts = emptyList(), live = liveFor(ChatRow.trayKey(message.id, itemId, 0)))
                        }
                        val together = groupAt(message, i)
                        if (together != null) {
                            // One row for them all, above the replies to each.
                            if (i == together.first) rows += ChatRow.MediaItem(
                                b, i, trayBefore = i > 0 && (hasTray(i - 1) || groupAt(message, i - 1) != null), hidden = collapsedAll, eases = wholeCard != null, pictures = together,
                                replied = together.places.filter { hasTray(it) }.mapTo(LinkedHashSet()) { media.items[it].id },
                            )
                            continue
                        }
                        // (Under a group is its strip, never a picture.)
                        val trayBefore = i > 0 && (hasTray(i - 1) || groupAt(message, i - 1) != null)
                        rows += if (wholeCard != null) ChatRow.MediaItem(b, i, trayBefore = trayBefore, fold = pictureFold?.takeIf { card != null }, hidden = collapsedAll, card = card, eases = true)
                        else ChatRow.MediaItem(b, i, trayBefore = trayBefore, fold = pictureFold ?: wholeFold?.takeIf { i == 0 || collapsedAll }, hidden = collapsedAll && i > 0, card = card)
                    }
                    rows += ChatRow.MediaTop(b)
                    continue
                }
                rows += ChatRow.Message(
                    bubble = bubble(message),
                    marks = own,
                    threads = threads,
                    keptReply = keptReply?.id,
                    keptMarks = marks[ReadMarks.foot(message.id)].orEmpty(),
                    live = liveFor(message.id),
                    fold = folds[message.id to ""]?.takeIf { it.text },
                    card = folds[message.id to ""]?.takeIf { it.text }?.let { foldTray(replies.of(message.id, ""), timeline.piecesOf(message.id, ""), ::partKey) },
                )
            }
            newerDay?.let { divider(it) }
            // At the chat's end: the drafts of no thread, and those whose thread's row isn't shown; over them, the
            // drafts that start a later part of their thread, each as that part (its head, then the draft).
            val starting = newParts.map { (draft, root, item) ->
                val parts = timeline.piecesOf(root.id, item)
                val up = if (item.isNotEmpty() && root.media?.items?.any { it.id == item } == true) ChatRow.itemKey(root.id, item) else root.id
                placed += partOf(draft.key)
                ChatRow.Piece(
                    key = partOf(draft.key), root = root, item = item, replies = emptyList(), latest = true,
                    before = replies.of(root.id, item).size, after = 0, nextAt = 0L,
                    earlier = parts.lastOrNull()?.let(::partKey) ?: up, later = null,
                    wide = showsBig(root, item),
                    mineLast = null, marks = emptyList(), foot = null, more = false, up = up, live = listOf(draft),
                )
            }
            val inThread = threadDrafts.filter { it.row in placed }.mapTo(HashSet()) { it.draft.key }
            // A part a draft starts is today's: when the chat's newest is from an earlier day, today's line is over it
            // already, the very row (its key) its reply's part will have under it when it lands.
            val today = words.dayOf(input.now)
            val dayLine = if (starting.isNotEmpty() && flow.lastOrNull()?.let { words.dayOf(it.first) } != today) listOf(ChatRow.Day(today, words.dayLabel(today))) else emptyList()
            rows.addAll(draftsAt, draftRows.map { it.second }.filter { it.key !in inThread } + starting + dayLine)
            UnreadLines.insert(rows, input.unread)
            com.chencohen.ptt.messaging.WroteFrom.insert(rows, input.messages)
            ChatRuns.join(rows, group = members != null)
            val live = Live(
                lastNewest, generation, landedKey, landedText, input.drafts,
                guard.filter { (who, texts) -> input.drafts.any { (it.who ?: "") == who && it.text in texts } },
                landedChip, landedPart, newParts.associate { it.first.key to partOf(it.first.key) },
            )
            val shownThreadDrafts = threadDrafts.map { if (it.row != null && it.row !in placed) it.copy(row = null) else it }

            // The rows there were stay the ones they were, where nothing of theirs changed.
            val before = previous?.byKey
            val kept = if (before == null) rows else rows.map { row -> before[row.key]?.takeIf { it == row } ?: row }
            val index = HashMap<String, Int>(kept.size * 2)
            kept.forEachIndexed { i, row ->
                index[row.key] = i
                // Each picture of a group is found by its own key too: a jump to one goes to the row it is in.
                if (row is ChatRow.MediaItem && row.pictures != null) row.items.forEach { index[ChatRow.itemKey(row.bubble.message.id, it.id)] = i }
            }
            return ChatRows(
                kept, index, messages = messages, window = input.window, more = start > 0, readers = readerMessages,
                drafts = kept.filterIsInstance<ChatRow.LiveDraft>(), threadDrafts = shownThreadDrafts, captionClosesAt = captionClosesAt, reaches = reaches, places = places, marks = marks, replies = replies, timeline = timeline, folds = folds, live = live,
            )
        }

        /**
         * Their caption being written under pictures they sent first, as a live draft (its key the message's own, then
         * "/caption"): the words of their live edit, else those kept so far, with their caret, and the time [clock].
         */
        /**
         * The tray under a message's [item] ("" the whole message), from its [replies] and its later [pieces]. Folded
         * (ReplyFold, not opened in place): only its FIRST part, the replies that came right after the message with nothing
         * else of the chat between, then "↓ N more replies · time" to the next part, counting all the later ones; with no
         * first part, only that link (2026-12-02, hen: "it should show the first segment thread of the message with the
         * image compacted, when expanding it should show the image with all thread"; "the first segment is the replies that
         * replied right after the message without messages outside the thread"). Opened, or not folded: the whole thread
         * in time, a divider over each later run going down to its part. The parts further down are the same either way.
         */
        internal fun tray(item: String, replies: List<TextMessage>, pieces: List<Replies.Piece>, fold: ReplyFold.Fold?, partKey: (Replies.Piece) -> String): ChatRow.Thread {
            if (fold == null || fold.open || pieces.isEmpty()) return ChatRow.Thread(item, replies, pieces.map { ChatRow.Part(partKey(it), it.at, it.replies.first().id) })
            val later = pieces.flatMapTo(HashSet()) { piece -> piece.replies.map { it.id } }
            return ChatRow.Thread(item, replies.filter { it.id !in later }, emptyList(), later.size, pieces.first().at, partKey(pieces.first()))
        }

        /** A folded original's card's thread ([ChatRow.FoldTray]): its first part, and its later [pieces]' replies. */
        internal fun foldTray(replies: List<TextMessage>, pieces: List<Replies.Piece>, partKey: (Replies.Piece) -> String): ChatRow.FoldTray {
            val later = pieces.flatMapTo(HashSet()) { piece -> piece.replies.map { it.id } }
            return ChatRow.FoldTray(
                first = replies.filter { it.id !in later },
                rest = replies.filter { it.id in later },
                parts = pieces.map { ChatRow.Part(partKey(it), it.at, it.replies.first().id) },
                after = later.size,
                nextAt = pieces.firstOrNull()?.at ?: 0L,
                later = pieces.firstOrNull()?.let(partKey),
            )
        }

        private fun captionOf(message: TextMessage, group: Boolean, edit: LiveEdit?, clock: String): ChatRow.LiveDraft? {
            val media = message.media ?: return null
            if (message.outgoing || !media.quiet || com.chencohen.ptt.media.MediaSharing.captionClosesAt(message, edit?.at) == null) return null
            val text = edit?.text ?: media.caption
            val caret = if (edit?.text != null && edit.selEnd >= 0) edit.selStart to edit.selEnd else null
            return ChatRow.LiveDraft(message.id + "/caption", if (group) message.author else null, text, caret, clock)
        }

        /**
         * The thread a draft answering [ref] is written in: its message (a reply's own answers that reply's message, as
         * Messaging.replyTo makes it) and the picture ("" the whole message, also for a picture taken out since); null
         * when it answers nothing, or a message not in the chat or deleted.
         */
        private fun threadOf(ref: ReplyRef?, byId: Map<String, TextMessage>): Pair<TextMessage, String>? {
            if (ref == null) return null
            val target = byId[ref.id] ?: return null
            val up = target.replyTo
            val root = (if (up != null) byId[up.id] else target)?.takeIf { it.replyTo == null && !it.deleted } ?: return null
            val wanted = if (up != null) up.item else ref.item
            val item = wanted.takeIf { i -> i.isNotEmpty() && root.media?.items?.any { it.id == i } == true }.orEmpty()
            return root to item
        }

        /**
         * The row a draft in the thread on [root]'s [item] shows in, at its end: the last row of the thread's latest
         * later part; with none, what holds its replies under the message (the picture's tray's last row, a picture
         * message's bottom half, the message's own row).
         */
        private fun placeOf(root: TextMessage, item: String, replies: Replies, timeline: Replies.Timeline, partKey: (Replies.Piece) -> String): String {
            timeline.piecesOf(root.id, item).lastOrNull()?.let { part ->
                val last = (part.replies.size - 1) / TRAY_CHUNK
                return if (last > 0) "${partKey(part)}/$last" else partKey(part)
            }
            if (root.media != null && item.isNotEmpty()) {
                val n = replies.of(root.id, item).size
                return ChatRow.trayKey(root.id, item, ((n - 1).coerceAtLeast(0)) / TRAY_CHUNK)
            }
            return root.id
        }

        /**
         * Whether a thread's latest part on [root]'s [item] shows its picture across the screen: a picture's own thread,
         * or a reply to the whole of a message of one picture (2026-12-06, hen: its picture folded above and the part had
         * only a tiny hint, "i should see the image in full size on the last segment thread").
         */
        fun widePicture(root: TextMessage, item: String): Boolean = shownPicture(root, item) != null

        /** The picture [widePicture] shows big for the thread on [root]'s [item]: its id, or null when none. */
        private fun shownPicture(root: TextMessage, item: String): String? {
            if (root.deleted) return null
            val items = root.media?.items ?: return null
            val picture = if (item.isNotEmpty()) items.firstOrNull { it.id == item } else items.singleOrNull()
            return picture?.takeIf { it.kind != MediaKind.FILE }?.id
        }

        /** The row of the later part that draft [draft] (a writing box, a live draft) starts at the chat's end. */
        fun partOf(draft: String): String = "part@$draft"

        /**
         * Push-to-talk runs (both sides, nothing else between, ten minutes apart at most): by the last burst of each
         * run the whole run, and the bursts folded into another's line. A burst still live isn't in one yet.
         */
        private fun traceRuns(messages: List<TextMessage>, keeps: (TextMessage) -> Boolean, ownClip: String?, talkerClip: String?, inThread: Set<String>): Pair<Map<String, List<TextMessage>>, Set<String>> {
            val shownAt = HashMap<String, List<TextMessage>>()
            val hidden = HashSet<String>()
            var run = ArrayList<TextMessage>()
            fun close() {
                if (run.isEmpty()) return
                shownAt[run.last().id] = run
                for (i in 0 until run.size - 1) hidden += run[i].id
                run = ArrayList()
            }
            for (m in messages) {
                // A thread's reply shows in its thread, not between the pushes: the run goes on over it (the run's row
                // shows after the thread's piece, which pushes don't split).
                if (m.id in inThread) continue
                val c = m.clip
                val trace = c != null && !m.deleted && !keeps(m) && c.durationMs >= SHORT_MS && ownClip != m.id && talkerClip != m.id
                if (!trace) {
                    if (c == null || keeps(m) || m.deleted) close()
                    continue
                }
                val prev = run.lastOrNull()
                if (prev != null && m.at - prev.at > RUN_GAP_MS) close()
                run += m
            }
            close()
            return shownAt to hidden
        }
    }

    private val byKey: Map<String, ChatRow> = rows.associateBy { it.key }

    /** Whether the reply sent from a box under [key] (a [SentBox]) has landed: its chip has the key, so the screen lets go of the sent words. */
    fun boxLanded(key: String): Boolean = live.landedChip.containsValue(key)

    /** The row that shows draft [key] (a writing box's or a sent reply's chip): the thread's row where it stands, else the later part it starts; null: not shown. */
    fun rowOfDraft(key: String): String? = threadDrafts.firstOrNull { it.draft.key == key }?.row?.takeIf { it in index } ?: partOf(key).takeIf { it in index }

    /** The fold of message [id]'s [item] ("" the whole message), when its picture is shown once, in the thread's later part (ReplyFold). */
    fun foldOf(id: String, item: String): ReplyFold.Fold? = folds[id to item]

    /**
     * Where a reply written in place to message [id]'s [item] ("" the whole message) will land, for the writing box
     * that stands there (2026-12-02, hen): under the message or picture when it joins its thread's latest run
     * ([ReplyBoxPlace.joins]; [ReplyBoxPlace.row] is the row that holds the replies there), else at the chat's end as the
     * start of a later part (row null). Null: nothing to answer (not in the chat, deleted, itself a reply).
     */
    fun boxPlace(id: String, item: String): ReplyBoxPlace? {
        val root = messages.firstOrNull { it.id == id }?.takeIf { it.replyTo == null && !it.deleted } ?: return null
        val own = item.takeIf { i -> i.isNotEmpty() && root.media?.items?.any { it.id == i } == true }.orEmpty()
        val joins = replies.joinsLatest(messages, id, own)
        val row = if (joins) placeOf(root, own, replies, timeline, ::partKey) else null
        return ReplyBoxPlace(id, own, joins, row?.takeIf { it in index })
    }

    /** The tray under message [id]'s [item] ("" the whole message) as these rows show it ([tray]: folded, its first part only); null: no replies. */
    fun trayOf(id: String, item: String): ChatRow.Thread? =
        replies.threads[id]?.get(item)?.let { tray(item, it, timeline.piecesOf(id, item), folds[id to item], ::partKey) }

    /** The row with [key]; null when it isn't shown. */
    fun row(key: String): ChatRow? = byKey[key] ?: index[key]?.let { rows.getOrNull(it) }

    /**
     * What [key] is about in a group of pictures taken close together ([ChatRow.MediaItem.pictures]): the group's row and
     * the picture, which must be the big one there for the row to be seen (one of the group's pictures, or the replies to
     * one). Null: no group's.
     */
    fun pictureIn(key: String): Pair<ChatRow.MediaItem, String>? {
        val row = row(key) as? ChatRow.MediaPart ?: return null
        val message = row.bubble.message.id
        if (row is ChatRow.MediaTray) return (row(ChatRow.itemKey(message, row.item)) as? ChatRow.MediaItem)?.takeIf { it.pictures != null }?.let { it to row.item }
        if (row !is ChatRow.MediaItem || row.pictures == null) return null
        return row.items.firstOrNull { ChatRow.itemKey(message, it.id) == key }?.let { row to it.id }
    }

    /**
     * How many of the chat's newest messages must be shown for the row with [key] to be among the rows: a message's (its
     * top half, one of its pictures, its tray) or a later part's (by its first reply); null when no message of the chat
     * has it. A jump to a row not shown yet (a part's head going up to a message from days ago, older than the newest
     * [window]) shows the history back to it first (2026-12-02, hen: "when i tap on the header of segments it should go to
     * the original message, its not working").
     */
    fun windowFor(key: String): Int? {
        val bare = key.removePrefix("more@")
        val at = listOf(key, bare, bare.substringBefore('/')).firstNotNullOfOrNull { id ->
            messages.indexOfFirst { it.id == id }.takeIf { it >= 0 }
        } ?: return null
        return messages.size - at
    }

    /** The unread lines ([ChatRow.UnreadLine]) by their place in [rows], newest first. */
    val unreadLines: List<Pair<Int, ChatRow.UnreadLine>> by lazy {
        rows.withIndex().mapNotNull { (i, row) -> (row as? ChatRow.UnreadLine)?.let { i to it } }
    }

    /** The oldest unread line's place in [rows]: where the chat opens when it is off the screen; null: none. */
    val firstUnread: Int? get() = unreadLines.lastOrNull()?.first

    /**
     * The next unread line below the screen, whose lowest row in view is [firstVisible] (the list is upside down): the
     * nearest one under it, which the scroll-down button glides to before it goes to the end; null: none.
     */
    fun nextUnread(firstVisible: Int): Pair<Int, ChatRow.UnreadLine>? = unreadLines.lastOrNull { it.first < firstVisible }

    /** How many were unread in the runs whose line is below the screen ([firstVisible] as in [nextUnread]). */
    fun unreadBelow(firstVisible: Int): Int = unreadLines.filter { it.first < firstVisible }.sumOf { it.second.count }

    /** Where the row of message [id]'s [item] ("" the whole message) is in [rows]: the picture's own row, else the message's; null when it isn't shown. */
    fun place(id: String, item: String): Int? = (if (item.isEmpty()) null else index[ChatRow.itemKey(id, item)]) ?: index[id]

    /**
     * The drafts written in a thread whose row isn't in view ([inView]: the keys of the rows on screen), but for the
     * thread whose page is open ([open]), which shows them itself: the chat's bottom hints at them ("writing in a
     * thread", their face and ↑; a tap goes to [ThreadDraft.row]). One at the chat's end isn't hinted at.
     */
    fun threadHints(inView: Set<String>, open: ReplyRef?): List<ThreadDraft> = threadDrafts.filter { d ->
        !d.draft.mine && d.row != null && d.row !in inView && !(open != null && open.id == d.root && open.item == d.item)
    }

    /** The live drafts written in the thread on message [id]'s [item] ("" the whole message): its page shows them at its end. */
    fun draftsIn(id: String, item: String): List<ChatRow.LiveDraft> = threadDrafts.filter { it.root == id && it.item == item && !it.draft.mine }.map { it.draft }

    /**
     * The key of reply [id]'s chip in its tray: the key of the draft it was in its thread (so the draft's chip becomes
     * it in place), else its own id.
     */
    fun chipKey(id: String): String = live.landedChip[id] ?: id

    /**
     * Whether reply [m]'s chip looks unread (bold): theirs and not read, unless it was their draft here, watched as it was
     * written, so it doesn't turn bold as the draft becomes it (2026-11-30, hen). Only its look: it is read as before.
     */
    fun looksUnread(m: TextMessage): Boolean = !m.outgoing && !m.read && m.id !in live.landedChip

    /** A later part's row key ([ChatRow.Piece.key]): the row of the draft that started it, else its own. */
    fun partKey(piece: Replies.Piece): String = live.landedPart[piece.replies.first().id] ?: piece.key

    /**
     * Whether a list of these rows is at the chat's end, or one row from it: [first] is the key of its lowest row in view,
     * [at] that row's place in the list, for one that isn't in these rows. Asked of the rows there were as a message comes:
     * a video or an album adds several rows under the lowest one at once (2026-12-23).
     */
    fun atEnd(first: String?, at: Int): Boolean = (index[first] ?: at) <= 1

    /**
     * The key of a line of a live location ("Dana is close to you", that it ended) that came under everything said since
     * [was], as the newest of the chat; null: none did. It is no message, so the newest message doesn't change with it:
     * a list at its end goes down to it by this, as to a new message (2026-12-31: it stayed hidden behind the writing box).
     */
    fun lineCame(was: ChatRows): String? =
        rows.firstOrNull { it != ChatRow.SuggestCall && it !is ChatRow.LiveDraft }?.takeIf { it is ChatRow.LocationLine && it.key !in was.index }?.key

    /** Whether message [id] was a live draft on screen and has the draft's row (a [ChatRow.Landed]). */
    fun landed(id: String): Boolean = id in live.landedKey
}
