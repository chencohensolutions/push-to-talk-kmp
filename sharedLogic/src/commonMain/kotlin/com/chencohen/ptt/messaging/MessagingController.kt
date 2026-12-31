package com.chencohen.ptt.messaging

import com.chencohen.ptt.util.logFailures
import com.chencohen.ptt.connection.ObservationHandle
import com.chencohen.ptt.network.describe
import com.chencohen.ptt.talk.live.LockKind
import com.chencohen.ptt.talk.live.PushEvent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/** What a contact's page shows of the safety number: its digits in 12 groups of 5 and the code to scan. */
data class SafetyNumberView(val groups: List<String>, val code: String)

/** A Link a phone code to show: the QR code's text, and when it expires (milliseconds since 1970). */
data class ShownLinkCode(val code: String, val expiresAt: Long)

/** What became of an action on a contact; the screens post it as a message. */
sealed interface ContactResult {
    data object Done : ContactResult
    data class Failed(val message: String) : ContactResult
}

/**
 * Keys, /ws, contacts and pair requests for the screens (docs/screens/contacts.md): [start] when the app comes to the
 * front (uploads the keys if needed, opens /ws), [stop] when it goes to the back. The pairing itself is
 * [PairingController]'s.
 */
class MessagingController internal constructor(
    private val messaging: Messaging,
    /** Messaging's own: one thing at a time (the crypto engine and the store aren't thread-safe). */
    private val work: CoroutineDispatcher,
    /** Where the callbacks run (the UI's thread). */
    main: CoroutineDispatcher = Dispatchers.Main,
    /** For long work on what was read (an ended location bubble's map). */
    private val compute: CoroutineDispatcher = Dispatchers.Default,
) {
    private val scope = CoroutineScope(SupervisorJob() + main + logFailures)

    val state: StateFlow<MessagingState> = messaging.state

    /** Same as `state.value`, typed for Swift. */
    val currentState: MessagingState get() = state.value

    private var startJob: Job? = null

    fun start() {
        if (startJob?.isActive == true) return
        startJob = scope.launch { withContext(work) { messaging.start() } }
    }

    fun stop() {
        startJob?.cancel()
        scope.launch { withContext(work) { messaging.stop() } }
    }

    /** Settings › Backup (docs/screens/backup.md): the account kept in the user's own Journal. */
    val backup: StateFlow<com.chencohen.ptt.backup.BackupState> = messaging.backup.state

    /** Same as `backup.value`, typed for Swift. */
    val currentBackup: com.chencohen.ptt.backup.BackupState get() = backup.value

    /** The Backup page came on screen: how the backup is, and what the server wasn't asked for yet. */
    fun refreshBackup() = onWork { messaging.backup.refresh() }

    /** The page's numbers again, while it is on screen and files wait. */
    fun glanceBackup() = onWork { messaging.backup.glance() }

    fun connectJournal(link: com.chencohen.ptt.backup.JournalLink) = onWork { messaging.backup.connect(link) }

    fun disconnectJournal() = onWork { messaging.backup.disconnect() }

    fun pauseBackup(paused: Boolean) = onWork { messaging.backup.pause(paused) }

    fun clearBackupError() = messaging.backup.clearError()

    fun refreshContacts() {
        scope.launch { withContext(work) { messaging.refreshContacts() } }
    }

    fun accept(user: String, done: (ContactResult) -> Unit) = act(done) { messaging.accept(user) }

    fun decline(user: String) {
        scope.launch { withContext(work) { messaging.decline(user) } }
    }

    /** This phone's Talk screen or reply bubble for [chat] is open (null: closed); the other user's phone is told. */
    fun setHere(chat: String?) = showing(com.chencohen.ptt.talk.live.Surface.TALK_TAB, chat)

    /** Their email as this user knows it (blank: none), for Android Contacts. */
    fun setContactEmail(user: String, email: String) = onWork { messaging.setEmail(user, email) }

    val myEmail: String? get() = messaging.myEmail

    /** This user's own email, shared with their paired contacts (blank: none). */
    fun setMyEmail(email: String) = onWork { messaging.setMyEmail(email) }

    /** How the app refers to this user (Gender), shared with contacts. */
    val myGender: Int get() = messaging.myGender

    fun setMyGender(gender: Int) = onWork { messaging.setMyGender(gender) }

    /** Rename: this user's own name for [user] (blank: back to theirs). */
    fun renameContact(user: String, name: String) {
        scope.launch { withContext(work) { messaging.rename(user, name) } }
    }

    fun unpair(user: String, done: (ContactResult) -> Unit) = act(done) { messaging.unpair(user) }

    /** Takes out [user], who joined by this user's invite and wasn't who it was for (the joined notice's Remove). */
    fun removeInvited(user: String, done: (ContactResult) -> Unit) = act(done) { messaging.removeInvited(user) }

    fun setBlocked(user: String, blocked: Boolean, done: (ContactResult) -> Unit) = act(done) { messaging.setBlocked(user, blocked) }

    fun acceptKeyChange(user: String) {
        scope.launch { withContext(work) { messaging.acceptKeyChange(user) } }
    }

    /** This phone's approval link, for contacts that haven't accepted its new key ([done] gets null before keys exist). */
    fun approveLink(done: (String?) -> Unit) {
        scope.launch { done(withContext(work) { runCatching { messaging.approveLink() }.getOrNull() }) }
    }

    /** Opens a contact's approval link; [done] says whether it approved their new key. */
    fun approveByLink(link: ApproveLink, done: (ApproveResult) -> Unit) {
        scope.launch { done(withContext(work) { runCatching { messaging.approveByLink(link) }.getOrDefault(ApproveResult.UNKNOWN) }) }
    }

    fun setVerified(user: String, verified: Boolean) {
        scope.launch { withContext(work) { messaging.setVerified(user, verified) } }
    }

    /** The safety number with [user], made on the work thread; null when there is no such contact. */
    fun safetyNumber(user: String, done: (SafetyNumberView?) -> Unit) {
        scope.launch {
            val number = withContext(work) { runCatching { messaging.safetyNumber(user) }.getOrNull() }
            done(number?.let { SafetyNumberView(it.digits.chunked(5), SafetyCode.format(it.scannable)) })
        }
    }

    /** What the camera read on their safety number screen: true when it is the same safety number (now verified). */
    fun verifyScanned(user: String, text: String, done: (Boolean) -> Unit) {
        scope.launch {
            val scanned = SafetyCode.parse(text)
            done(scanned != null && withContext(work) { messaging.verifyScanned(user, scanned) })
        }
    }

    /** Sends [body] to [user] end to end; offline, it waits in the outbox. [done] says Failed only for an error before it was kept. */
    fun sendText(user: String, body: String, done: (ContactResult) -> Unit) = act(done) { messaging.sendText(user, body) }

    /** Sends [body] in [chat] as a reply to message [id] (its item [item], "" the whole): a thread's writing box. What it answers goes with the call. */
    fun sendReply(chat: String, body: String, id: String, item: String, done: (ContactResult) -> Unit) = act(done) { messaging.sendReply(chat, body, id, item) }

    /** [chat]'s composer answers message [id] (its item [item], "" the whole), or nothing ([id] null): a reply. */
    fun replyTo(chat: String, id: String?, item: String) = messaging.replyTo(chat, id, item)

    /** Folds the sub-thread under message [id] (its item [item], "" the whole) to one line, or opens it. */
    fun foldReplies(id: String, item: String, folded: Boolean) = messaging.foldReplies(id, item, folded)

    /**
     * Shares [sources] (content URIs: pictures, videos, files) in [chat] with [caption] (2026-11-28, hen): previews made
     * for the screens there, then sent. [done] gets how many messages went (0: nothing could be read).
     */
    /** Reads what the user picked for [chat] into a draft (shown in the chat, its caption written there); [done] gets it. */
    fun draftMedia(chat: String, sources: List<String>, done: (List<TextMessage>) -> Unit) = draftMedia(chat, sources, {}, done)

    /** As [draftMedia], with [ready] told (here, on the controller's thread) each source's place once it is ready. */
    fun draftMedia(chat: String, sources: List<String>, ready: (index: Int) -> Unit, done: (List<TextMessage>) -> Unit) {
        scope.launch {
            val drafts = withContext(work) {
                try {
                    messaging.draftMedia(chat, sources) { i -> scope.launch { ready(i) } }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            }
            done(drafts)
        }
    }

    /** Sends a draft with [caption]. */
    fun sendDraft(drafts: List<TextMessage>, caption: String, removed: Set<String> = emptySet(), texts: Map<String, String> = emptyMap(), choices: Map<String, com.chencohen.ptt.media.PictureChoice> = emptyMap()) {
        scope.launch { withContext(work) { runCatching { messaging.sendDraft(drafts, caption, removed, texts, choices) } } }
    }

    /** Sends a draft's pictures before their caption (quietly); [done] gets the first message's id. */
    fun sendPicturesFirst(drafts: List<TextMessage>, removed: Set<String> = emptySet(), texts: Map<String, String> = emptyMap(), done: (String?) -> Unit) {
        scope.launch {
            val kept = withContext(work) { runCatching { messaging.sendPicturesFirst(drafts, removed, texts) }.getOrDefault(emptyList()) }
            done(kept.firstOrNull()?.id)
        }
    }

    /** The caption of pictures sent first (empty: none); it notifies them. */
    fun commitCaption(id: String, caption: String) {
        scope.launch { withContext(work) { runCatching { messaging.commitCaption(id, caption) } } }
    }

    /**
     * New compositions for pictures of my messages (2026-11-28, hen), by (message id, item id), null: the whole
     * picture; [done] gets each item as it is now (the same one when it couldn't be changed), on the main thread.
     */
    /** Sets the words above item [itemId] of my message [messageId] (sent: a quiet edit to the chat). */
    fun setMediaText(messageId: String, itemId: String, text: String) {
        scope.launch { withContext(work) { runCatching { messaging.setMediaText(messageId, itemId, text) } } }
    }

    /** Picture [itemId] of my message [messageId] shows first in its group, for everyone; [done]: whether it does, on the main thread. */
    fun showFirst(messageId: String, itemId: String, done: (Boolean) -> Unit) {
        scope.launch { done(withContext(work) { runCatching { messaging.showFirst(messageId, itemId) }.getOrDefault(false) }) }
    }

    /** Picture or video [itemId] of my message [messageId] shown as a [square] or whole, for everyone; [done]: whether it is, on the main thread. */
    fun setSquare(messageId: String, itemId: String, square: Boolean, done: (Boolean) -> Unit) {
        scope.launch { done(withContext(work) { runCatching { messaging.setSquare(messageId, itemId, square) }.getOrDefault(false) }) }
    }

    /**
     * Pictures of my message [messageId] joined with the one before them (true) or set apart from it, by item id, for
     * everyone; [done]: whether they are, on the main thread.
     */
    fun groupPictures(messageId: String, wanted: Map<String, Boolean>, done: (Boolean) -> Unit) {
        scope.launch { done(withContext(work) { runCatching { messaging.groupPictures(messageId, wanted) }.getOrDefault(false) }) }
    }

    /** Takes item [itemId] out of my message [messageId] for everyone. */
    fun removeMediaItem(messageId: String, itemId: String) {
        scope.launch { withContext(work) { runCatching { messaging.removeMediaItem(messageId, itemId) } } }
    }

    fun recrop(crops: Map<Pair<String, String>, CropContent?>, done: (List<Pair<String, AttachmentContent>>) -> Unit) {
        scope.launch {
            val out = withContext(work) {
                crops.mapNotNull { (at, crop) ->
                    runCatching { messaging.recrop(at.first, at.second, crop) }.getOrNull()?.let { at.first to it }
                }
            }
            done(out)
        }
    }

    /** Where item [itemId] of my message [messageId] was shared from, to show its original in the crop editor. */
    fun mediaSource(messageId: String, itemId: String): String? = messaging.media.sourceOf(messageId, itemId)

    /** Drops a draft. */
    fun dropDraft(drafts: List<TextMessage>) {
        scope.launch { withContext(work) { messaging.media.drop(drafts) } }
    }

    /** How far each of this phone's media messages being sent got uploading (0 to 1), by message id. */
    val uploads: kotlinx.coroutines.flow.StateFlow<Map<String, Float>> get() = messaging.media.uploads

    /** Each shared item's preview going up or coming down now (0 to 1), by item id. */
    val transfers: kotlinx.coroutines.flow.StateFlow<Map<String, Float>> get() = messaging.media.transfers

    /** Each video of mine whose clip is being made now, 0 to 1, by item id. */
    val encoding: kotlinx.coroutines.flow.StateFlow<Map<String, Float>> get() = messaging.media.encoding

    fun shareMedia(chat: String, sources: List<String>, caption: String, done: (Int) -> Unit = {}) {
        scope.launch {
            val sent = withContext(work) {
                try {
                    messaging.shareMedia(chat, sources, caption).size
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    0
                }
            }
            done(sent)
        }
    }

    /** The preview of item [itemId] of message [messageId] for this screen, opened (JPEG XL); null: can't be had now. */
    suspend fun mediaPreview(messageId: String, itemId: String): ByteArray? = withContext(work) { messaging.media.preview(messageId, itemId) }

    /** Keeps video [itemId]'s clip (its 1080p HEVC preview) on this phone, read in pieces; false: none, or can't be had now. */
    suspend fun fetchClip(messageId: String, itemId: String): Boolean = withContext(work) { messaging.media.fetchClip(messageId, itemId) }

    /** The originals asked for on this phone, by "message/item" (the viewer's progress pill). */
    val originals: kotlinx.coroutines.flow.StateFlow<Map<String, com.chencohen.ptt.media.OriginalState>> get() = messaging.media.originals

    /** Opens the original of a shared item: here at once, or fetched quietly from the phone that shared it. */
    fun openOriginal(messageId: String, itemId: String) {
        scope.launch { withContext(work) { messaging.media.openOriginal(messageId, itemId) } }
    }

    /** An original video read from the server from byte [position] as it plays (OriginalState.Streaming). */
    fun streamOriginal(messageId: String, itemId: String, position: Long): com.chencohen.ptt.media.OriginalStream? =
        messaging.media.streamOriginal(messageId, itemId, position)

    /** A video's preview clip read from byte [position] as it plays, opened chunk by chunk (the viewer's player). */
    fun streamClip(messageId: String, itemId: String, position: Long): com.chencohen.ptt.media.OriginalStream? =
        messaging.media.streamClip(messageId, itemId, position)

    /** Film live's film [itemId] of [messageId], to be watched while it is filmed or after; null: it isn't one. */
    fun watchFilm(messageId: String, itemId: String): com.chencohen.ptt.media.live.LiveFilmWatch? = messaging.films.watch(messageId, itemId)

    /** A message as kept, for the viewer. */
    fun mediaMessage(id: String): TextMessage? =
        messaging.media.message(id)?.takeUnless { PrivateMessages.cover(it).covered && it.user !in currentState.privateOpen }

    /** Where a shared item is kept, here and on the others' phones (the viewer's Info). */
    suspend fun mediaKeeping(messageId: String, itemId: String): com.chencohen.ptt.media.MediaKeeping? = withContext(work) { messaging.mediaKeeping(messageId, itemId) }

    /** What the server has of a shared item, part by part (the viewer's Info, "On the server"). */
    suspend fun serverParts(messageId: String, itemId: String): List<com.chencohen.ptt.media.ServerPart> = withContext(work) { messaging.media.serverParts(messageId, itemId) }

    /** Asks the chat's phones what they hold of an item (the viewer's Info). */
    fun askHoldings(messageId: String, itemId: String) = messaging.askHoldings(messageId, itemId)

    /** What this phone keeps of [chat]'s shared media (the chat's settings, Storage). */
    suspend fun chatStorage(chat: String): com.chencohen.ptt.media.ChatStorage = withContext(work) { messaging.media.chatStorage(chat) }

    /** Clears what of [chat]'s shared media can come again; answers what is kept then. */
    /** What the cache of pictures and videos got takes now (Settings › Storage). */
    suspend fun cacheBytes(): Long = withContext(work) { messaging.media.cacheBytes() }

    /** Settings › Storage › On the server: what the server keeps of mine, by chat, the biggest first. */
    suspend fun serverFiles(): com.chencohen.ptt.media.ServerFiles = withContext(work) { messaging.media.serverFiles() }

    /** Deletes [item] from the server (Settings › Storage › On the server). */
    suspend fun deleteFromServer(item: com.chencohen.ptt.media.ServerItem) = withContext(work) { messaging.media.deleteFromServer(item) }

    suspend fun clearChatStorage(chat: String): com.chencohen.ptt.media.ChatStorage = withContext(work) { messaging.media.clearChat(chat) }

    /** Every request for an original this phone got in [chat], oldest first (logged, refused ones too). */
    suspend fun originalRequests(chat: String): List<com.chencohen.ptt.media.OriginalRequest> = withContext(work) { messaging.media.originalRequests(chat) }

    /** Stops fetching an original (Cancel). */
    fun cancelOriginal(messageId: String, itemId: String) {
        scope.launch { withContext(work) { messaging.media.cancelOriginal(messageId, itemId) } }
    }

    /** Settings › Storage › Waiting to upload: my originals not on the server yet (2026-12-06, hen). */
    suspend fun waitingUploads(): List<com.chencohen.ptt.media.WaitingUpload> = withContext(work) { messaging.media.waiting() }

    /** How much of each original going up the server has, by "message/item" (Waiting to upload's bars). */
    val uploadDone: kotlinx.coroutines.flow.StateFlow<Map<String, Long>> get() = messaging.media.uploadDone

    /** Waiting to upload › Upload now: at once, on any network. */
    fun uploadNow(messageId: String, itemId: String) {
        scope.launch { withContext(work) { messaging.media.uploadNow(messageId, itemId) } }
    }

    /** Whether a shared item's original is on the server, as this phone knows (the viewer: Get, or Ask for it). */
    fun originalOnServer(messageId: String, itemId: String): Boolean = messaging.media.onServer(messageId, itemId)

    /** Tries a text that failed again. */
    fun retry(id: String) {
        scope.launch { withContext(work) { messaging.retry(id) } }
    }

    /**
     * [surface] shows [chat] now (null: none, or it closed; refactor step 3, FrontEvent.Showing): the one way a screen
     * says what it shows. The app in front or not is [start] and [stop] (FrontEvent.AppFront).
     */
    fun showing(surface: com.chencohen.ptt.talk.live.Surface, chat: String?) {
        scope.launch {
            withContext(work) {
                messaging.showing(surface, chat)
                if (surface == com.chencohen.ptt.talk.live.Surface.CHAT) {
                    // Its talk room is joined while it is on screen (phase 5b).
                    if (LIVE_TALK_AUDIO || LIVE_TALK_VIDEO) messaging.live.show(chat)
                    if (chat != null) messaging.shown(chat)
                }
            }
        }
    }

    /** The lock view covers the app, or went (FrontEvent.LockView): no chat counts as on screen under it. */
    fun lockView(on: Boolean) {
        scope.launch { withContext(work) { messaging.lockView(on) } }
    }

    /** The phone is locked under the app ([on]) or unlocked (Messaging.setLocked): a chat under a lock isn't read. */
    fun setLocked(on: Boolean) {
        scope.launch { withContext(work) { messaging.setLocked(on) } }
    }

    /** The conversation with [user] is on screen ([user] null: none is): its texts are read as they come. Showing(CHAT). */
    fun openChat(user: String?) = showing(com.chencohen.ptt.talk.live.Surface.CHAT, user)

    /** [chat]'s messages are covered by its full map ([on]), so nothing there is read, or are seen again (Messaging.coverChat). */
    fun coverChat(chat: String, on: Boolean) {
        scope.launch { withContext(work) { messaging.coverChat(chat, on) } }
    }

    /** Live typing: the line to [user] is [text] now (sent only when the setting is on; throttled there). */
    fun draft(user: String, text: String, selStart: Int = -1, selEnd: Int = -1) = onWork { messaging.draft(user, text, selStart, selEnd) }

    /** The line to [user] was sent: no more drafts for it. */
    fun draftDone(user: String) = onWork { messaging.draftDone(user) }

    /** Edit my sent text [id] (2026-11-24, hen). */
    fun editText(id: String, body: String) = onWork { messaging.editText(id, body) }

    /** The quick-reply window's chat, once answered there (Messaging.windowChat); null when it closes. */
    fun setWindowChat(chat: String?) = onWork { messaging.windowChat = chat }

    /** Delete my message [id] for everyone (2026-11-24, hen). */
    fun deleteMessage(id: String) = onWork { messaging.deleteMessage(id) }

    /** Delete [ids] for everyone (mine only) or from this phone only. */
    fun deleteMessages(ids: List<String>, forEveryone: Boolean) = onWork { if (forEveryone) messaging.deleteMessages(ids) else messaging.deleteForMe(ids) }

    /** Undo (within UNDO_MS): messages [ids] deleted, or (with [item]) that item taken out of message ids[0], put back. */
    fun deleteNow(ids: List<String>, item: String?) = onWork { if (item != null) messaging.removeNow(ids.first(), item) else messaging.deleteNow(ids) }

    fun undoDelete(ids: List<String>, item: String?) = onWork { if (item != null) messaging.undoRemoval(ids.first(), item) else messaging.undoDelete(ids) }

    /** Editing [id] live (null: cancelled). */
    fun editLive(id: String, text: String?, selStart: Int = -1, selEnd: Int = -1) = onWork { messaging.editLive(id, text, selStart, selEnd) }

    /** The writing box to [user] has words and the focus, or no longer (Messaging.typing keeps it told meanwhile). */
    fun typing(user: String, typing: Boolean) {
        scope.launch { withContext(work) { messaging.typing(user, typing) } }
    }

    fun refreshPresence() {
        scope.launch { withContext(work) { messaging.refreshPresence() } }
    }

    /** Whether this user shows contacts when they're online (Settings). */
    val presenceVisible: Boolean get() = messaging.presenceVisible

    /** Settings › Privacy › Show when I can't hear (on by default). */
    val hearVisible: Boolean get() = messaging.hearVisible

    /** Shows or hides this user's presence; [done] gets the setting now, or null when the server couldn't be told. */
    fun setPresenceVisible(visible: Boolean, done: (Boolean?) -> Unit) {
        scope.launch {
            val shown = withContext(work) { runCatching { messaging.setPresenceVisible(visible) }.getOrNull() }
            done(shown)
        }
    }

    /** This user's phones (Settings › Your devices); null with the error's message when they couldn't be read. */
    fun loadDevices(done: (List<OwnDevice>?, String?) -> Unit) {
        scope.launch {
            val result = try {
                withContext(work) { messaging.myDevices() } to null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null to e.describe()
            }
            done(result.first, result.second)
        }
    }

    /** Revokes another phone of this user; [done] gets null when it is, else why not. */
    fun revokeDevice(deviceNumber: Int, done: (String?) -> Unit) {
        scope.launch {
            val error = try {
                if (withContext(work) { messaging.revokeDevice(deviceNumber) }) null else "This phone can't revoke itself"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.describe()
            }
            done(error)
        }
    }

    /** Whether this user is one of the server's admins, who see Send enrollment link on a contact's page. */
    fun isAdmin(done: (Boolean) -> Unit) {
        scope.launch { done(withContext(work) { messaging.isAdmin() }) }
    }

    /**
     * An enrollment link for [user] to share (Send enrollment link, admins only): the link and when it expires, or
     * null with the error's message.
     */
    fun makeEnrollmentLink(user: String, done: (ShownLinkCode?, String?) -> Unit) {
        scope.launch {
            val result = try {
                val (link, expires) = withContext(work) { messaging.enrollmentLinkFor(user) }
                ShownLinkCode(link, expires) to null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null to e.describe()
            }
            done(result.first, result.second)
        }
    }

    /**
     * A new Link a phone code (docs/screens/link-phone.md); null with the error's message when it couldn't be made.
     * [MessagingState.linkedDevice] says when a phone was linked with it.
     */
    fun makeLinkCode(done: (ShownLinkCode?, String?) -> Unit) {
        scope.launch {
            val result = try {
                val (code, expires) = withContext(work) { messaging.newLinkCode() }
                ShownLinkCode(code.format(), expires) to null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null to e.describe()
            }
            done(result.first, result.second)
        }
    }

    /** A Link a phone code scanned on this phone, enrolled already (KeysState.OtherIdentity): false when it can't use it. */
    fun linkWithScanned(text: String, done: (Boolean) -> Unit) {
        scope.launch { done(withContext(work) { messaging.linkWithScanned(text) }) }
    }

    /** Starts over with a new identity key, when every other phone of the user is revoked (KeysState.OtherIdentity). */
    fun replaceIdentityKey(done: (ContactResult) -> Unit) = act(done) { messaging.replaceIdentityKey() }

    // --- Groups (docs/screens/groups.md) ------------------------------------------------------------------------

    /**
     * A new group named [name] with [picture] (a small JPEG, or null), owned by this user, with [members] (paired
     * contacts) invited. [done] gets the group's chat key ([Group.chat]), or the error's message.
     */
    fun createGroup(name: String, picture: ByteArray?, members: List<String>, done: (String?, String?) -> Unit) {
        scope.launch {
            val result = try {
                val chat = withContext(work) {
                    val group = messaging.groups.create(name, picture)
                    if (members.isNotEmpty()) messaging.groups.invite(group.id, members)
                    group.chat
                }
                chat to null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null to e.describe()
            }
            done(result.first, result.second)
        }
    }

    fun inviteToGroup(id: String, users: List<String>, done: (ContactResult) -> Unit) = act(done) { messaging.groups.invite(id, users) }

    fun removeFromGroup(id: String, user: String, done: (ContactResult) -> Unit) = act(done) { messaging.groups.remove(id, user) }

    /** Renames the group; [picture] null keeps the picture, an empty one takes it away. */
    fun renameGroup(id: String, name: String, picture: ByteArray?, done: (ContactResult) -> Unit) = act(done) { messaging.groups.rename(id, name, picture) }

    fun deleteGroup(id: String, done: (ContactResult) -> Unit) = act(done) { messaging.groups.delete(id) }

    fun acceptGroup(id: String, done: (ContactResult) -> Unit) = act(done) { messaging.groups.accept(id) }

    /** Declines an invitation, or leaves the group. */
    fun leaveGroup(id: String, done: (ContactResult) -> Unit) = act(done) { messaging.groups.leave(id) }

    fun refreshGroups() {
        scope.launch { withContext(work) { messaging.groups.refresh() } }
    }

    // --- Talk (docs/design.md, "Phase 5a") -----------------------------------------------------------------------

    private fun onWork(block: suspend () -> Unit) {
        scope.launch { withContext(work) { block() } }
    }

    // --- My location (docs/screens/location.md) ---------------------------------------------------------------------

    /** Live shares, mine and theirs, and where this phone is: apart from [state], since it moves each second. */
    val location: StateFlow<com.chencohen.ptt.location.LocationState> get() = messaging.location.state
    val currentLocation: com.chencohen.ptt.location.LocationState get() = messaging.location.state.value

    /** Location in +'s tray ([liveMinutes] 0), or Start sharing; [done] says what came of it. */
    fun sendLocation(chat: String, liveMinutes: Int, done: (com.chencohen.ptt.location.LocationSend) -> Unit) {
        scope.launch { done(withContext(work) { messaging.location.send(chat, liveMinutes) }) }
    }

    /** Share live: my location message [id] is live from now for [minutes]. */
    fun keepLocation(id: String, minutes: Int) = onWork { messaging.location.keep(id, minutes) }

    /** Share live until I am home or back there, or we are together ([com.chencohen.ptt.location.LocationRules.ends] has those offered). */
    fun keepLocationUntil(id: String, ends: com.chencohen.ptt.location.ShareEnd) = onWork { messaging.location.keepUntil(id, ends) }

    /** My live share in [chat] goes on until then instead. */
    fun runLocationUntil(chat: String, ends: com.chencohen.ptt.location.ShareEnd) = onWork { messaging.location.runUntil(chat, ends) }
    fun extendLocation(chat: String, minutes: Int) = onWork { messaging.location.extend(chat, minutes) }
    fun stopLocation(chat: String) = onWork { messaging.location.stop(chat) }
    fun stopAllLocations() = onWork { messaging.location.stopAll() }

    /** Keep going: being in the same place doesn't stop my share in [chat]. */
    fun keepLocationGoing(chat: String) = onWork { messaging.location.keepGoing(chat) }

    /** [chat]'s map is on screen (null: closed). */
    fun locationMap(chat: String?) = onWork { messaging.location.mapOpen(chat) }

    /** Someone's location that isn't live, message [id], is on screen ([on]) or no more: how far it is needs this phone's place, read once. */
    fun looksAtLocation(id: String, on: Boolean) = onWork { messaging.location.looksAt(id, on) }

    /** The whole paths of live shares [ids] (their messages) are on screen (none: closed): read, and what is missing asked for. */
    fun showLocationPaths(ids: Set<String>) = onWork { messaging.location.showPaths(ids) }

    /** Meet, on [chat]'s map: everyone who shares live there is given one point to meet at (location/meet). */
    fun meet(chat: String) = onWork { messaging.location.meetings.start(chat) }

    /** Meet here: the point is at [place] for everyone, until [bestMeetingPoint]. */
    fun meetHere(chat: String, place: com.chencohen.ptt.location.TrailPoint) = onWork { messaging.location.meetings.here(chat, place) }
    fun bestMeetingPoint(chat: String) = onWork { messaging.location.meetings.best(chat) }

    /** How I move there. */
    fun meetBy(chat: String, by: com.chencohen.ptt.location.meet.MoveBy) = onWork { messaging.location.meetings.by(chat, by) }
    fun stopMeeting(chat: String) = onWork { messaging.location.meetings.stop(chat) }

    /** The roads on this phone, for the ways to a meeting point (location/meet/RoadData). */
    val roads: StateFlow<com.chencohen.ptt.location.meet.RoadsState> =
        messaging.roads?.state ?: kotlinx.coroutines.flow.MutableStateFlow(com.chencohen.ptt.location.meet.RoadsState())

    /** Get them, whatever the network; Settings are on screen; Delete (or a download given up). */
    fun fetchRoads() = messaging.roads?.get() ?: Unit
    fun refreshRoads() = messaging.roads?.refresh() ?: Unit
    fun deleteRoads() = messaging.roads?.delete() ?: Unit

    private val bubblePaths = com.chencohen.ptt.location.BubblePathsKept()

    /** An ended location bubble's map, when it was made already; null: [makeBubblePaths] makes it. */
    fun keptBubblePaths(ask: com.chencohen.ptt.location.BubbleAsk): com.chencohen.ptt.location.BubblePaths? = bubblePaths.get(ask)

    /** Reads the paths of an ended location bubble and makes its map, all off the screen's thread; one path at a time, so messages get their turn. */
    fun makeBubblePaths(ask: com.chencohen.ptt.location.BubbleAsk, done: (com.chencohen.ptt.location.BubblePaths) -> Unit) {
        scope.launch {
            val made = bubblePaths.get(ask) ?: ask.span.ids.associateWith { id -> withContext(work) { messaging.location.path(id) to messaging.location.meets(id) } }
                .let { kept -> withContext(compute) { com.chencohen.ptt.location.BubblePaths.of(ask, kept.mapValues { it.value.first }, kept.mapValues { it.value.second }) } }
                .also { bubblePaths.put(ask, it) }
            done(made)
        }
    }

    /** Ended bubbles with the paths of [ids] are on screen: what this phone lacks of them is asked for. */
    fun lookAtLocationPaths(ids: Set<String>) = onWork { messaging.location.lookAtPaths(ids) }

    /** Where this phone is, read [ageMs] ago (the place's own time isn't looked at). */
    fun placeHere(place: com.chencohen.ptt.location.Place, ageMs: Long) = onWork { messaging.placeHere(place, ageMs) }

    /** Calls [chat] (a user, or a group's chat); [video] with the camera on (phase 6). */
    /** Connect anyway, over the writing box of a chat whose people save battery (BatterySaver; 2026-12-22, hen). */
    fun connectAnyway(chat: String) = onWork { messaging.connectAnyway(chat) }

    /** Don't save this time: this phone's own saving, until it was charged. */
    fun skipSaving() = onWork { messaging.skipSaving() }

    /** Disconnect: this phone leaves the room someone connected it to while it saves its battery. */
    fun disconnectSaving(chat: String) = onWork { messaging.disconnectSaving(chat) }

    fun startCall(chat: String, video: Boolean) = onWork { messaging.calls.start(chat, video) }

    fun acceptCall() = onWork { messaging.calls.accept() }

    fun declineCall() = onWork { messaging.calls.decline() }

    fun hangUp() = onWork { messaging.calls.hangUp() }

    fun setCallMicrophone(on: Boolean) = onWork { messaging.calls.setMicrophone(on) }

    fun setCallCamera(on: Boolean) = onWork { messaging.calls.setCamera(on) }

    /** The call screen shows [user]'s video cropped ([fill]) or whole, in a tile [aspect] wide for 1 high. */
    fun setCallView(user: String, fill: Boolean, aspect: Float) = onWork { messaging.calls.setView(user, fill, aspect) }

    /** A kept call's tracks (callRecording); only the server is asked, so it runs off Messaging's own thread. */
    suspend fun keptCall(message: TextMessage): KeptCall = messaging.keptCall(message)

    /** Reads a kept call's track from the server. */
    suspend fun readBlob(id: String, onBytes: suspend (ByteArray) -> Unit) = messaging.readBlob(id, onBytes)

    fun switchCallCamera() = onWork { messaging.calls.switchCamera() }

    /** Saving this call starts or stops (Save calls, or the call screen's Save). */
    fun setCallSaving(on: Boolean) = onWork { messaging.calls.setRecording(on) }

    /** "Save this call?" answered Not now. */
    fun dismissSaveAsk() = onWork { messaging.calls.dismissAsk() }

    /** "Call ended" goes now (Back, or the app opening on it). */
    fun dismissEndedCall() = onWork { messaging.calls.dismissEnded() }

    // My push (refactor step 2): every press, lock and stop is a PushEvent to the shared store (PushRuns), which
    // decides tap or hold, hands-free, the renewals and the pause of a hands-free run elsewhere.

    /** Any of my push's events (PushEvent), on Messaging's thread. */
    fun sendPush(event: PushEvent) = onWork { messaging.talk.send(event) }

    /** The Talk button went down in [chat] (a user, or a group's chat), on the chat's Voice | Video. */
    fun pressTalk(chat: String) = sendPush(PushEvent.PushDown(chat, null))

    /** A press in [chat] with my camera ([video]) or without, whatever push-to-video says. */
    fun pressTalkWith(chat: String, video: Boolean) = sendPush(PushEvent.PushDown(chat, video))

    /** The press went hands-free ([kind]: the side microphone, the bell, the slide up), or switches voice and video. */
    fun lockTalk(kind: LockKind) = sendPush(PushEvent.Lock(kind))

    /** Hands-free from the start in [chat] (full screen's microphone on), with my camera ([video]) or not. */
    fun handsFreeTalk(chat: String, video: Boolean) = onWork {
        messaging.talk.send(PushEvent.PushDown(chat, video))
        messaging.talk.send(PushEvent.Lock(if (video) LockKind.VIDEO else LockKind.VOICE))
    }

    /** Stop sending in [chat]: final. */
    fun stopTalk(chat: String) = sendPush(PushEvent.Stop(chat))

    /** The press slid onto the red bell (2026-11-25, hen): an urgent push. */
    fun markUrgent() = sendPush(PushEvent.MarkUrgent)

    /** Shows or hides whether this user can hear (Settings › Privacy); [done] gets the setting now, or null. */
    fun setHearVisible(visible: Boolean, done: (Boolean?) -> Unit) {
        scope.launch {
            val shown = withContext(work) { runCatching { messaging.setHearVisible(visible) }.getOrNull() }
            done(shown)
        }
    }

    /** This user is live and waiting for [chat]'s floor (both live), or not. */
    fun sendLiveWaiting(chat: String, waiting: Boolean) = onWork { messaging.sendLiveWaiting(chat, waiting) }

    /** "Make it a call" in [chat]'s talk room; [fallback] runs when this phone isn't in that room (the usual call). */
    fun startRoomCall(chat: String, video: Boolean, fallback: () -> Unit) {
        scope.launch {
            val ok = withContext(work) { messaging.startRoomCall(chat, video) }
            if (!ok) fallback()
        }
    }

    fun endRoomCall() = onWork { messaging.endRoomCall() }

    fun setRoomCallMedia(microphone: Boolean, camera: Boolean) = onWork { messaging.setRoomCallMedia(microphone, camera) }

    /**
     * The Talk screen of [chat] shows (null: it left): with push-to-video on, the camera opens ahead of a press (in
     * that chat's format), else it closes.
     */
    fun warmCamera(chat: String?) = onWork { messaging.warmCamera(chat) }

    /** Push-to-video's codec for [chat] (H.265 only when chosen and every phone there plays it). */
    fun videoH265For(chat: String?): Boolean = messaging.videoH265For(chat)

    /** The Talk button (PushUp: a tap sends nothing), or the composer's microphone, came up; [send] false cancels. */
    fun releaseTalk(send: Boolean) = onWork { messaging.talk.letGo(send) }

    /** The live talk full screen opens on [chat] (Messaging.openFullScreen); [fromFloating]: from the floating window. */
    fun openFullScreen(chat: String, fromFloating: Boolean) = onWork { messaging.openFullScreen(chat, fromFloating) }

    /** Full screen closes; [keepRun] (from the floating window, which can show): my run there goes on, else my sending there ends. */
    fun closeFullScreen(keepRun: Boolean) = onWork { messaging.closeFullScreen(keepRun) }

    /** Full screen's microphone and camera (FullScreen.media). */
    fun fullScreenMedia(microphone: Boolean, camera: Boolean) = onWork { messaging.fullScreenMedia(microphone, camera) }

    /** What this phone shows of [talker]'s video in [chat] (RoomView), told to them through the room. */
    fun showView(chat: String, talker: String, seen: com.chencohen.ptt.talk.RoomView.Seen) = onWork { messaging.showView(chat, talker, seen) }

    /** Full screen's Hang up: the floating bar's End call (Talk.endCall), and full screen closes (D16). */
    fun hangUpFullScreen() = onWork { messaging.hangUpFullScreen() }

    /** End call in [chat] (Talk.endCall): mine ends, the room is left, they are told; nobody is muted. */
    fun endCall(chat: String) = sendPush(PushEvent.EndCall(chat))

    /** The composer's microphone went down: a voice message to [chat]. */
    fun startVoice(chat: String) = onWork { messaging.talk.startVoice(chat) }

    /** Plays a burst or voice message from the chat. */
    fun playClip(id: String) = onWork { messaging.talk.play(id) }

    /** Plays [id] from [fromMs] into it (a video bubble's seek bar, or Play after Pause). */
    fun playClipFrom(id: String, fromMs: Long) = onWork { messaging.talk.play(id, fromMs) }

    fun stopPlaying() = onWork { messaging.talk.stopPlaying() }

    /** Dismisses [chat]'s pushes for 5 minutes (2026-11-29, hen): what plays stops; urgent ones still play. */
    fun dismissTalk(chat: String) = onWork { messaging.talk.dismiss(chat) }

    /** Ends [chat]'s dismissal early (Undo). */
    fun undismissTalk(chat: String) = onWork { messaging.talk.undismiss(chat) }

    /** The Talk settings and each chat's When I'm away, as kept on this phone. */
    val talkSettings: TalkSettings get() = messaging.talkSettings()

    fun setTalkSettings(settings: TalkSettings) = onWork { messaging.setTalkSettings(settings) }

    /** Settings › Advanced › Use recommended settings (Messaging.useRecommendedSettings). */
    fun useRecommendedSettings() = onWork { messaging.useRecommendedSettings() }

    /** The options card's switch [option] of [chat] (2026-12-01, hen); Quiet and Urgent turn each other off. */
    fun setChatOption(chat: String, option: ChatOption, on: Boolean) = onWork { messaging.setChatOption(chat, option, on) }

    /** Who's with me? (talk/Together.kt): together with [users] from now, for [end]; anyone else no longer. */
    fun setTogether(users: Set<String>, end: com.chencohen.ptt.talk.TogetherEnd) = onWork { messaging.setTogether(users, end) }

    /** No longer together with [user] (Undo, Play here): their voice plays here again. */
    fun endTogether(user: String) = onWork { messaging.endTogether(user) }

    /** The together note closed by hand. */
    fun dismissTogetherNote() = onWork { messaging.dismissTogetherNote() }

    /** The duration of [chat]'s Quiet or Urgent ([ToneLength]). */
    fun setToneLength(chat: String, length: Int) = onWork { messaging.setToneLength(chat, length) }
    /** How long [chat]'s Private stays on ([PrivateMessages.lengths]). */
    fun setPrivateLength(chat: String, length: Int) = onWork { messaging.setPrivateLength(chat, length) }
    /** [chat]'s private messages opened (the phone recognized its user), kept open by a touch, or covered again ([PrivateMessages]). */
    fun openPrivate(chat: String) = onWork { messaging.openPrivate(chat) }
    fun touchPrivate(chat: String) = onWork { messaging.touchPrivate(chat) }
    fun coverPrivate(chat: String) = onWork { messaging.coverPrivate(chat) }
    /** "Sound for the next message" in [chat] (2026-12-16, hen; ChatBeeps). */
    fun setSoundNext(chat: String, on: Boolean) = onWork { messaging.setSoundNext(chat, on) }
    /** "Tell me when" in [chat]: [kind]'s one-time ask on or off (2026-12-17, hen; TellWhen). */
    fun setTell(chat: String, kind: TellKind, on: Boolean) = onWork { messaging.setTell(chat, kind, on) }
    /** [chat] to the Talk screen's archive or back to the list (2026-12-16, hen; ChatArchive). */
    fun setArchived(chat: String, on: Boolean) = onWork { messaging.setArchived(chat, on) }
    /** Whisper's level for a chat: 10, 20 or 30 (2026-12-16, hen; ChatOptions.setWhisperLevel). */
    fun setWhisperLevel(chat: String, level: Int) = onWork { messaging.setWhisperLevel(chat, level) }

    /** [chat]'s silence from the options card: their voice and their messages, for [length] ([SilenceLength]). */
    fun setSilence(chat: String, voice: Boolean, messages: Boolean, length: Int) = onWork { messaging.setSilence(chat, voice, messages, length) }

    /** Records that a kept call was downloaded from the server, so its Download button is gone. */
    fun markCallDownloaded(id: String) = onWork { messaging.markCallDownloaded(id) }

    private fun act(done: (ContactResult) -> Unit, block: suspend () -> Unit) {
        scope.launch {
            val result = try {
                withContext(work) { block() }
                ContactResult.Done
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ContactResult.Failed(e.describe())
            }
            done(result)
        }
    }

    /** Callback-style observation for Swift; Android collects [state] directly. */
    fun observe(onChange: (MessagingState) -> Unit): ObservationHandle {
        val job = scope.launch { state.collect(onChange) }
        return ObservationHandle { job.cancel() }
    }

    /** The screens are gone; the hub stays for the push service, with its socket closed. */
    fun close() {
        scope.cancel()
        messaging.stop()
    }
}
