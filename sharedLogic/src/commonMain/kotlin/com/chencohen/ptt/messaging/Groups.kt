package com.chencohen.ptt.messaging

import com.chencohen.ptt.crypto.CryptoEngine
import com.chencohen.ptt.crypto.CryptoException
import com.chencohen.ptt.crypto.DeviceAddress
import com.chencohen.ptt.crypto.UntrustedIdentityException
import com.chencohen.ptt.relay.Envelope
import com.chencohen.ptt.relay.EnvelopeType
import com.chencohen.ptt.relay.ActiveDevice
import com.chencohen.ptt.relay.PushKind
import com.chencohen.ptt.relay.Send
import com.chencohen.ptt.relay.SendResult
import com.chencohen.ptt.relay.SendStatus
import com.chencohen.ptt.relay.UserDevices
import com.chencohen.ptt.settings.EnrolledDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.io.encoding.Base64
import kotlin.random.Random

/** The group isn't one this phone can do that in (gone, not a reader yet, or not the owner). */
class GroupUnavailableException(message: String) : Exception(message)

/**
 * Groups on the phone (docs/design.md, "Groups"; the server's docs/messaging.md, "Groups"). The server's `groups`
 * list only routes. Who reads a group is what its owner's devices say, in signed changes ([GroupStateContent]) sent
 * over the pairwise sessions: the name, the picture, and each member with the identity key the owner trusts. Each
 * device has a libsignal sender key per group, handed out over the pairwise sessions only to the readers the owner
 * named ([Group.readers]) and replaced when one goes or a device of theirs does. A group message is then encrypted once
 * (a group Send); when the server's devices aren't the ones it named (STALE_DEVICES), the new devices get the key and it
 * is sent again. A device on the server's list that isn't a reader's is named in the Send (the server insists) but gets
 * no key: what it is given, it can't open.
 *
 * Runs on Messaging's scope: one thing at a time. Nothing here awaits a Send from inside [receive]'s callers (the
 * read loop): what has to go out then is launched.
 */
internal class Groups(
    private val engine: CryptoEngine,
    private val store: MessagingStore,
    private val api: MessagingApi,
    private val sender: Sender,
    private val send: suspend (Send) -> SendResult,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val random: Random,
    private val me: () -> EnrolledDevice?,
    private val publish: () -> Unit,
    private val onText: (Group, TextMessage) -> Unit,
    /** Whether message [id] is private here ([Sender]'s). */
    private val secret: (id: String) -> Boolean = { false },
    /** A clip's key in a group (a burst or a voice message): from [author], at the server's time. */
    private val onClip: (group: Group, author: String, clip: ClipContent, at: Long) -> Unit = { _, _, _, _ -> },
    private val onTyping: (Group, String, TypingContent) -> Unit,
    /** [user]'s picture as this phone holds it, for their new install (HistoryContent.yourFace); null: none. */
    private val yourFace: (user: String) -> ProfileContent? = { null },
    /** This user's own picture, given back with a group's history by [from] (HistoryContent.yourFace). */
    private val onYourFace: (from: String, face: ProfileContent) -> Unit = { _, _ -> },
    /** A member asked for a shared original, or answered such a request (MediaRequestContent, MediaReplyContent). */
    private val onMedia: (group: Group, author: String, device: Int, content: Content) -> Unit = { _, _, _, _ -> },
    /** A member device's live talk key in the group's room. */
    private val onTalkKey: (group: Group, identity: String, key: TalkKeyContent) -> Unit = { _, _, _ -> },
    /** A member told what became of a push of this phone's (TalkHeardContent). */
    private val onTalkHeard: (author: String, heard: TalkHeardContent) -> Unit = { _, _ -> },
    /** A member dismissed the group's pushes for a while, or ended that (TalkDismissContent). */
    private val onTalkDismissed: (group: Group, author: String, dismiss: TalkDismissContent) -> Unit = { _, _, _ -> },
    /** "Together" sent through the group (no one-to-one chat between the two; talk/Together.kt): its users say for whom. */
    private val onTogether: (author: String, together: com.chencohen.ptt.talk.TogetherContent) -> Unit = { _, _ -> },
    /** A member ended the group's call (Content.talkHungUp). */
    private val onTalkHungUp: (group: Group, author: String) -> Unit = { _, _ -> },
    /** A call's signalling in the group, from [author]. */
    private val onCall: (group: Group, author: String, call: CallContent, at: Long) -> Unit = { _, _, _, _ -> },
    /** A member read messages in the group (2026-11-23, hen: read circles in groups). */
    private val onRead: (group: Group, author: String, ids: List<String>, at: Long) -> Unit = { _, _, _, _ -> },
    /** A member's phone got messages in the group (2026-11-26, hen: my bubble fills once every member's phone has it). */
    private val onDelivered: (group: Group, author: String, ids: List<String>, at: Long) -> Unit = { _, _, _, _ -> },
    /** An edit of a text in the group (its author's; EditContent). */
    private val onEdit: (group: Group, author: String, edit: EditContent) -> Unit = { _, _, _ -> },
    /** A message in the group deleted by its author (DeleteContent). */
    private val onDelete: (group: Group, author: String, delete: DeleteContent) -> Unit = { _, _, _ -> },
    /** A message in the group its author put back after deleting it (RestoreContent). */
    private val onRestore: (group: Group, author: String, device: Int, restore: RestoreContent) -> Unit = { _, _, _, _ -> },
    /** A member has the group's chat in view, or left it (ViewingContent). */
    private val onViewing: (group: Group, author: String, open: Boolean) -> Unit = { _, _, _ -> },
    /** A photo joins a member's message, or more are being taken for it (PhotosContent). */
    private val onPhotos: (group: Group, author: String, photos: PhotosContent) -> Unit = { _, _, _ -> },
    /** A member watches a live film of the group's (WatchingContent). */
    private val onWatching: (group: Group, author: String, watching: WatchingContent) -> Unit = { _, _, _ -> },
    /** A location message of a member's as it is now, or their live share's next place ([Content.place]). */
    private val onPlace: (group: Group, author: String, place: com.chencohen.ptt.location.LocationContent) -> Unit = { _, _, _ -> },
    /** A member has the group's map open, or closed it. */
    private val onMapOpen: (group: Group, author: String, open: Boolean) -> Unit = { _, _, _ -> },
    /** A member says how close they are to a live share in the group. */
    private val onNear: (group: Group, author: String, near: com.chencohen.ptt.location.NearContent) -> Unit = { _, _, _ -> },
    /** A member asks for the path of a live share in the group, or sends some of theirs. */
    private val onPathAsk: (group: Group, author: String, ask: com.chencohen.ptt.location.PathAskContent) -> Unit = { _, _, _ -> },
    private val onPath: (author: String, path: com.chencohen.ptt.location.PathContent) -> Unit = { _, _ -> },
    /** The group's meeting as a member has it, or a member's own way there. */
    private val onMeet: (group: Group, author: String, meet: com.chencohen.ptt.location.meet.MeetContent) -> Unit = { _, _, _ -> },
    private val onMeetWay: (group: Group, author: String, way: com.chencohen.ptt.location.meet.MeetWayContent) -> Unit = { _, _, _ -> },
    private val onProfile: (group: Group, author: String, profile: ProfileContent) -> Unit = { _, _, _ -> },
    private val onFullFace: (group: Group, author: String, face: FullFaceContent) -> Unit = { _, _, _ -> },
    private val onReaction: (group: Group, author: String, reaction: ReactionContent) -> Unit = { _, _, _ -> },
    private val onLiveWaiting: (group: Group, author: String, waiting: Boolean) -> Unit = { _, _, _ -> },
    /** A member opened (or left) the group's chat: its talk room is joined quietly (Content.warm). */
    private val onWarm: (group: Group, author: String, warm: ViewingContent) -> Unit = { _, _, _ -> },
    /** A member chose the group's chat colours (2026-11-27, hen: "it also should be working in groups"). */
    private val onColors: (group: Group, author: String, colors: ColorsContent) -> Unit = { _, _, _ -> },
    /** A member's "Tell me when" asks in the group (TellAskContent), answered with a wake-up for them. */
    private val onTellAsk: (group: Group, author: String, ask: TellAskContent) -> Unit = { _, _, _ -> },
    /**
     * A contact added this user to their group and this phone joined it by itself (2026-12-06, hen: a contact you add
     * is just in, with Leave in the notice).
     */
    private val onAddedByContact: (group: Group) -> Unit = {},
    private val attempts: Int = 3,
    /** Shared media in a message, checked (MediaSharing.accept). */
    private val acceptMedia: (MediaContent?, Int) -> MediaContent? = { _, _ -> null },
) {
    private fun self(): EnrolledDevice = me() ?: throw IllegalStateException("This phone isn't registered")

    private fun myKey(): ByteArray = engine.identityKey() ?: throw IllegalStateException("No identity key yet")

    // --- The server's list ------------------------------------------------------------------------------------------

    /**
     * Brings the groups in line with the server's `groups` (after GROUP_CHANGED, and on connecting): who the server
     * routes to, invitations, and groups this user is out of. On the owner's devices, the signed members follow the
     * server's answers: an invited user who accepted becomes a member, one who left or declined goes.
     */
    suspend fun refresh() {
        val self = me() ?: return
        val listed = try {
            api.groups()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        val byId = listed.associateBy { it.id }
        for (server in listed) {
            val old = store.group(server.id)
            store.putGroup(
                (old ?: Group(server.id, server.owner, createdAt = now())).copy(
                    // Listed, this user is in it or asked to be, unless the owner's last change left them out.
                    serverMembers = server.members, serverInvited = server.invited,
                    gone = old?.gone == true && old.version > 0 && old.member(self.user) == null,
                )
            )
        }
        for (group in store.groups()) {
            if (group.id in byId || group.gone) continue
            if (group.version == 0L) store.removeGroup(group.id) else store.putGroup(group.copy(gone = true, serverMembers = emptyList(), serverInvited = emptyList()))
        }
        publish()
        trustNamedKeys()
        for (server in listed) if (server.owner == self.user) followServer(server.id)
        // A member's key this user accepted (on a version before this was done at once): the groups follow it.
        for (contact in store.contacts()) if (contact.changedKey == null) memberKeyChanged(contact.user, contact.identityKey, acceptedNow = false)
        // This user owns a group this phone has only the server's word of: a new install of the owner's. The members'
        // phones hold its last signed state and its history: asked for them.
        for (server in listed) {
            val group = store.group(server.id) ?: continue
            if (group.owner == self.user && group.version == 0L && !group.gone && server.members.any { it != self.user } && !wantsHistory(group.id)) wantHistory(group.id)
        }
        // A member's new install that has a group only from the server's list (no name, no members): the owner's phone
        // sends its signed state when it names the new key, but only that once (2026-12-10: Yaakov started over, the
        // owner's one send didn't reach him, and the group stayed empty after every restart). Asked of the owner here.
        for (server in listed) {
            val group = store.group(server.id) ?: continue
            if (group.owner != self.user && group.version == 0L && !group.gone && self.user in server.members) askOwnerForState(group)
        }
        resendUnsent()
    }

    /** Members a change of this owner's didn't reach, by group id (memory only; a member asks again too). */
    private val unsent = mutableMapOf<String, MutableSet<String>>()

    /** The last state of each group this user owns goes again to the members its change didn't reach. */
    private suspend fun resendUnsent() {
        for ((id, users) in unsent.entries.toList()) {
            val group = store.group(id)?.takeIf { !it.gone && it.owner == me()?.user } ?: run { unsent.remove(id); continue }
            val state = group.signedState?.let(Base64::decode) ?: continue
            val change = GroupChangeContent(state, engine.sign(state))
            for (user in users.toList()) {
                if (group.member(user) == null && group.invited.none { it.user == user }) { users.remove(user); continue }
                try {
                    sender.send(user, Content(groupChange = change), pushKind = PushKind.SYNC)
                    users.remove(user)
                    println("TalkGroups: group $id's last state sent again to $user")
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            if (users.isEmpty()) unsent.remove(id)
        }
    }

    /** When this phone last asked a group's owner for its signed state, by group id. */
    private val stateAsked = mutableMapOf<String, Long>()

    /**
     * Asks [group]'s owner for the group (a history request: the owner's phone answers a member's with its signed state
     * first, then the history), at most once a [ASK_AGAIN_MS]. The group's history is wanted from then on.
     */
    private suspend fun askOwnerForState(group: Group, force: Boolean = false) {
        if (!force && group.version != 0L) return
        val at = now()
        if ((stateAsked[group.id] ?: Long.MIN_VALUE) > at - ASK_AGAIN_MS) return
        stateAsked[group.id] = at
        store.meta = store.meta.let { it.copy(groupHistoryWanted = it.groupHistoryWanted + group.id) }
        try {
            sender.send(group.owner, Content(historyRequest = HistoryRequestContent(group = group.id)), pushKind = PushKind.SYNC)
            println("TalkHistory: asked ${group.owner} for group ${group.id}, held here only from the server's list")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("TalkHistory: couldn't ask ${group.owner} for group ${group.id}: $e")
        }
    }

    /** The owner's side: the signed members follow the server's answers (accepted, left, declined). */
    private suspend fun followServer(id: String) {
        val self = self()
        val group = store.group(id)?.takeIf { it.owner == self.user && !it.gone && it.version > 0 } ?: return
        val accepted = group.invited.filter { it.user in group.serverMembers }
        val gone = (group.members + group.invited).filter { it.user != self.user && it.user !in group.serverMembers && it.user !in group.serverInvited }
        if (accepted.isEmpty() && gone.isEmpty()) return
        val goneUsers = gone.map { it.user }.toSet()
        change(
            group,
            members = group.members.filter { it.user !in goneUsers } + accepted,
            invited = group.invited.filter { it.user !in goneUsers && accepted.none { a -> a.user == it.user } },
            alsoTell = goneUsers,
        )
    }

    // --- The owner's changes ----------------------------------------------------------------------------------------

    /** A new group owned by this user, named [name], with [picture] (a small JPEG) or none. */
    suspend fun create(name: String, picture: ByteArray?): Group {
        val self = self()
        val server = api.createGroup()
        val group = Group(server.id, self.user, serverMembers = server.members, serverInvited = server.invited, createdAt = now())
        store.putGroup(group)
        return change(group, name = name.trim(), picture = picture, members = listOf(GroupMember(self.user, Base64.encode(myKey()))))
    }

    /**
     * The owner invites [users]: on the server, then in a signed change to everyone. Since 2026-12-06 (hen: groups take
     * anyone) they need not be contacts: one who isn't is named with the key this phone trusts for them (from another
     * group), or else the one the server gives once they are invited (not verified, as for anyone added by an owner).
     */
    suspend fun invite(id: String, users: List<String>): Group {
        var group = owned(id)
        val added = mutableListOf<GroupMember>()
        for (user in users.distinct()) {
            if (group.member(user) != null) continue
            val contact = store.contact(user)
            if (contact?.blocked == true) throw GroupUnavailableException("$user is blocked")
            val server = api.inviteToGroup(id, user)
            group = group.copy(serverMembers = server.members, serverInvited = server.invited)
            store.putGroup(group)
            val key = contact?.takeIf { it.paired }?.identityKey
                ?: engine.trustedIdentity(user)?.let(Base64::encode)
                ?: api.prekeyBundles(user, null).identityKey.also { engine.trustIdentity(user, it) }.let(Base64::encode)
            added += GroupMember(user, key, since = now())
        }
        if (added.isEmpty()) return group
        return change(group, invited = group.invited + added)
    }

    /** The owner takes [user] out: on the server first, so nothing more reaches them, then a signed change. */
    suspend fun remove(id: String, user: String): Group {
        var group = owned(id)
        if (user == group.owner) throw GroupUnavailableException("The owner can't be removed")
        val server = api.removeFromGroup(id, user)
        group = group.copy(serverMembers = server.members, serverInvited = server.invited)
        store.putGroup(group)
        return change(group, members = group.members.filter { it.user != user }, invited = group.invited.filter { it.user != user }, alsoTell = setOf(user))
    }

    /** The owner renames the group or changes its picture ([picture] null: keeps it; empty: none). */
    suspend fun rename(id: String, name: String, picture: ByteArray?): Group = change(owned(id), name = name.trim(), picture = picture)

    /** The owner deletes the group: everyone is told, end to end, then the server forgets it. */
    suspend fun delete(id: String) {
        val group = owned(id)
        change(group, deleted = true)
        api.deleteGroup(id)
        store.group(id)?.let { store.putGroup(it.copy(gone = true, serverMembers = emptyList(), serverInvited = emptyList())) }
        publish()
    }

    private fun owned(id: String): Group {
        val group = store.group(id) ?: throw GroupUnavailableException("No such group")
        if (group.gone) throw GroupUnavailableException("The group is gone")
        if (group.owner != self().user) throw GroupUnavailableException("Only the owner can change the group")
        return group
    }

    /**
     * A signed change from this phone (the owner's): the group one version on, kept, and sent to everyone in it, to
     * [alsoTell] (who just went) and to this user's other phones. Someone gone means a new sender key.
     */
    private suspend fun change(
        group: Group,
        name: String = group.name,
        picture: ByteArray? = null,
        members: List<GroupMember> = group.members,
        invited: List<GroupMember> = group.invited,
        deleted: Boolean = false,
        alsoTell: Set<String> = emptySet(),
    ): Group {
        val self = self()
        val state = GroupStateContent(
            id = group.id,
            owner = self.user,
            version = maxOf(group.version + 1, now()),
            name = name,
            picture = picture ?: group.picture?.let(Base64::decode) ?: ByteArray(0),
            members = members.map { GroupMemberContent(it.user, Base64.decode(it.identityKey), it.since) },
            invited = invited.map { GroupMemberContent(it.user, Base64.decode(it.identityKey), it.since) },
            deleted = deleted,
        )
        val bytes = GroupStateCodec.encode(state)
        val change = GroupChangeContent(bytes, engine.sign(bytes))
        val updated = take(group, state, change)
        publish()
        val everyone = (state.members + state.invited).map { it.user }.toSet() + alsoTell - self.user
        for (user in everyone) {
            try {
                sender.send(user, Content(groupChange = change), pushKind = PushKind.SYNC)
                unsent[group.id]?.remove(user)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Unreachable now (no phone with keys, a send refused): the group's last state goes to them again on
                // the next refresh (on connecting), until it gets through ([resendUnsent]).
                unsent.getOrPut(group.id) { mutableSetOf() } += user
            }
        }
        // Copies go to this user's other phones with every send above; alone in the group, they get one of their own.
        if (everyone.isEmpty()) runCatching { sender.send(self.user, Content(groupChange = change), pushKind = PushKind.SYNC) }
        return store.group(group.id) ?: updated
    }

    // --- Taking a change ----------------------------------------------------------------------------------------

    /**
     * A group change that came over a pairwise session from [from]: taken when it is signed by the identity key of the
     * group's owner (the user who sent it; this user's own key for a change from its other phones) and newer than the
     * one kept. Members this phone doesn't know get the key the owner named trusted (they show as "added by the owner,
     * not verified by you").
     */
    fun receiveChange(from: String, change: GroupChangeContent) {
        val self = me() ?: return
        val state = GroupStateCodec.decode(change.state) ?: return
        if (state.owner == self.user && from != self.user) return recover(from, state, change)
        if (state.id.isEmpty() || state.owner != from) return
        val ownerKey = if (from == self.user) engine.identityKey() else engine.trustedIdentity(from)
        if (ownerKey == null || !engine.verify(ownerKey, change.state, change.signature)) return
        val old = store.group(state.id)
        if (old != null && (old.owner != state.owner || state.version <= old.version)) return
        // A group this phone never held (or let go of, declining) that it isn't in: nothing to keep.
        if (old == null && (state.deleted || (state.members + state.invited).none { it.user == self.user })) return
        val taken = take(old ?: Group(state.id, state.owner, createdAt = now()), state, change)
        // Invited by a contact (paired, not blocked): this phone joins by itself (2026-12-06, hen). Someone who isn't a
        // contact still answers the invitation on its card.
        val byContact = taken.invited.any { it.user == self.user } && old?.invited?.any { it.user == self.user } != true &&
            store.contact(state.owner)?.let { it.paired && !it.blocked } == true
        // The server's list may have changed with it (an invitation): fetched again, not awaited in the read loop.
        scope.launch {
            refresh()
            if (byContact) joinByContact(taken.id)
        }
        // First held here, by a reader who was in it before now (a new install): its history is asked of the others.
        if ((old == null || old.version == 0L) && !taken.gone && store.messagesWith(taken.chat).isEmpty()) {
            val mine = taken.member(self.user)
            if (mine != null && taken.isReader(self.user) && (mine.since == 0L || mine.since < now() - JOINED_JUST_NOW_MS)) wantHistory(taken.id)
        }
    }

    private fun take(old: Group, state: GroupStateContent, change: GroupChangeContent): Group {
        val self = self()
        val members = state.members.map { GroupMember(it.user, Base64.encode(it.identityKey), it.since) }
        val invited = state.invited.map { GroupMember(it.user, Base64.encode(it.identityKey), it.since) }
        for (member in members + invited) {
            if (member.user == self.user || keepsOwnTrust(member.user)) continue
            // Not a contact: the key the owner named is the one their sessions must be on.
            val key = Base64.decode(member.identityKey)
            val trusted = engine.trustedIdentity(member.user)
            if (trusted == null) {
                engine.trustIdentity(member.user, key)
            } else if (!trusted.contentEquals(key) && !knownElsewhere(member.user, old.id)) {
                engine.forget(member.user)
                engine.trustIdentity(member.user, key)
            }
        }
        val out = state.deleted || (members + invited).none { it.user == self.user }
        var group = old.copy(
            name = state.name,
            picture = state.picture.takeIf { it.isNotEmpty() }?.let(Base64::encode),
            version = state.version,
            members = members,
            invited = invited,
            gone = out,
            signedState = Base64.encode(GroupStateCodec.encode(state)),
        )
        // Someone stopped reading: this device's sender key is replaced before the next message.
        val readersBefore = old.readers.map { it.user }.toSet()
        if ((readersBefore - group.readers.map { it.user }.toSet()).isNotEmpty() || out) group = group.copy(senderKeyId = null, keyHolders = emptyMap())
        store.putGroup(group)
        return group
    }

    /**
     * Whether this phone trusts [user]'s key on its own word rather than a group owner's: a paired contact (a changed key
     * of theirs waits for this user's approval). A contact whose pairing never finished doesn't count (2026-12-06:
     * Hadar's phone kept Sharon's old key from a pairing the server never recorded, so after Sharon started over nothing
     * of hers opened in the group).
     */
    private fun keepsOwnTrust(user: String) = store.contact(user)?.paired == true

    /**
     * Members who aren't this user's own contacts are trusted on the key their groups' owners named ([take]). One this
     * phone holds on another key (kept by a pairing that never finished, before [keepsOwnTrust] left those out) is put
     * right: their key is trusted, and the history of each group of theirs is asked of its owner, for the messages of
     * theirs that couldn't be opened meanwhile. Groups that name different keys for them are left as they are, as in [take].
     */
    private fun trustNamedKeys() {
        val self = me() ?: return
        val named = mutableMapOf<String, MutableSet<String>>()
        val groupsOf = mutableMapOf<String, MutableList<Group>>()
        for (group in store.groups()) {
            if (group.gone || group.version == 0L) continue
            for (member in group.members + group.invited) {
                if (member.user == self.user || keepsOwnTrust(member.user)) continue
                named.getOrPut(member.user) { mutableSetOf() } += member.identityKey
                groupsOf.getOrPut(member.user) { mutableListOf() } += group
            }
        }
        for ((user, keys) in named) {
            val key = Base64.decode(keys.singleOrNull() ?: continue)
            val trusted = engine.trustedIdentity(user)
            if (trusted != null && trusted.contentEquals(key)) continue
            println("TalkKeys: $user trusted on the key their groups' owners named")
            if (trusted != null) engine.forget(user)
            engine.trustIdentity(user, key)
            if (trusted == null) continue
            for (group in groupsOf[user].orEmpty()) {
                if (group.owner != self.user && group.owner != user && group.isReader(self.user) && !wantsHistory(group.id)) wantHistory(group.id)
            }
        }
    }

    /** Whether [user] is a reader of another group this phone holds (their trusted key is kept for it). */
    private fun knownElsewhere(user: String, except: String) = store.groups().any { it.id != except && !it.gone && it.member(user) != null }

    /** Whether this phone keeps a session or trust for [user] because of a group (so it isn't forgotten as a stranger). */
    fun knows(user: String): Boolean = store.groups().any { !it.gone && it.member(user) != null }

    /**
     * This user accepted [user]'s new identity key (they started over on a new install): the groups this user owns
     * name them with it again, in a signed change to everyone, so the other members trust it and their new phone gets
     * the group (2026-12-04, sharonmu's new install saw her group empty, with no members, until the owner re-added her),
     * and send them its history. When [user] owns a group this user is in and the key was [acceptedNow], it goes the
     * other way: this phone gives the owner's new install the group's last state and its history.
     */
    suspend fun memberKeyChanged(user: String, identityKey: String, acceptedNow: Boolean) {
        val self = me() ?: return
        for (group in store.groups()) {
            if (group.gone || group.version == 0L) continue
            if (group.owner == user && user != self.user && group.isReader(self.user)) {
                if (!acceptedNow) continue
                // The owner started over: their new install has the group only from the server's list. This phone
                // gives it back what it holds (they sign it again); each member's phone does, what comes twice is kept once.
                if (Base64.decode(identityKey).contentEquals(engine.trustedIdentity(user) ?: ByteArray(0)) && sentToOwner.add("${group.id}/$identityKey")) {
                    try {
                        group.signedState?.let { sender.send(user, Content(groupChange = GroupChangeContent(Base64.decode(it), ByteArray(0))), pushKind = PushKind.SYNC) }
                        sendHistory(group, user)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        println("TalkHistory: group ${group.id} not given back to its owner: $e")
                    }
                }
                continue
            }
            if (group.owner != self.user) continue
            val member = group.member(user) ?: continue
            if (member.identityKey == identityKey) continue
            fun rekey(list: List<GroupMember>) = list.map { if (it.user == user) it.copy(identityKey = identityKey) else it }
            try {
                val updated = change(group, members = rekey(group.members), invited = rekey(group.invited))
                // A new key is a new install: the owner sends it the group's history at once (2026-12-04, hen: "if her
                // key has changed then upload her the history").
                if (updated.isReader(user)) sendHistory(updated, user)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("TalkHistory: group ${group.id} not given $user's new key: $e")
            }
        }
    }

    // --- History (2026-12-04, hen: "does the history recovery work on groups? make it happen") ---------------------

    /** When this phone last asked a group's members for its history, by group id. */
    private val historyAsked = mutableMapOf<String, Long>()

    /** The groups given back to their owner's new key, by "group/key" (memory only: once a run). */
    private val sentToOwner = mutableSetOf<String>()

    /** When this phone last sent a group's history to a member, by "group/user". */
    private val historySent = mutableMapOf<String, Long>()

    private fun wantHistory(id: String) {
        store.meta = store.meta.let { it.copy(groupHistoryWanted = it.groupHistoryWanted + id) }
        scope.launch { askForHistory(id) }
    }

    /**
     * Asks the owner of each group whose history this install wants ([Meta.groupHistoryWanted]; only [only] when
     * given) for it, at most once a [ASK_AGAIN_MS] a group (2026-12-04, hen: "it's best to request the admin"). The
     * owner's phone sends it by itself when it names this install's new key; asking covers a send that was missed.
     */
    suspend fun askForHistory(only: String? = null) {
        val self = me() ?: return
        for (id in store.meta.groupHistoryWanted) {
            if (only != null && id != only) continue
            val group = store.group(id)
            val owner = group?.owner == self.user
            if (group == null || group.gone || !(owner || group.isReader(self.user))) {
                store.meta = store.meta.let { it.copy(groupHistoryWanted = it.groupHistoryWanted - id) }
                continue
            }
            val at = now()
            if ((historyAsked[id] ?: Long.MIN_VALUE) > at - ASK_AGAIN_MS) continue
            historyAsked[id] = at
            // The owner's own new install asks the members the server lists (any of them can answer); a member asks the owner.
            val ask = if (owner) group.serverMembers.filter { it != self.user } else listOf(group.owner)
            for (user in ask) {
                try {
                    sender.send(user, Content(historyRequest = HistoryRequestContent(group = id)), pushKind = PushKind.SYNC)
                    println("TalkHistory: asked $user for group $id's history")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    println("TalkHistory: couldn't ask $user for group $id's history: $e")
                }
            }
        }
    }

    /** Whether this install still wants [id]'s history (a message there from a member is a reason to ask again). */
    fun wantsHistory(id: String) = id in store.meta.groupHistoryWanted

    /**
     * A reader asked this phone, the owner's, for a group's history: sent ([sendHistory]), at most once a
     * [ASK_AGAIN_MS] each.
     */
    fun receiveHistoryRequest(from: DeviceAddress, sessionKey: ByteArray, request: HistoryRequestContent) {
        val self = me() ?: return
        var group = store.group(request.group)?.takeIf { !it.gone && it.isReader(self.user) } ?: return
        if (from.user == self.user) return
        // The owner asking, from a new install: its session opened, so this user accepted the owner's new key. What
        // this phone holds goes back: the group's last state (re-signed there) and all of its history.
        val ownerAsks = from.user == group.owner && group.owner != self.user
        if (!ownerAsks && (group.owner != self.user || !group.isReader(from.user))) return
        scope.launch {
            try {
                if (!ownerAsks && !namedInGroup(group, from.user, sessionKey)) {
                    // A member on a key this group doesn't name yet: named now when it is the key this user trusts for
                    // them as a paired contact (accepted here: their session opened on it), so the group follows.
                    val contact = store.contact(from.user)?.takeIf { it.paired && it.changedKey == null && it.identityKey == Base64.encode(sessionKey) }
                    if (contact == null) {
                        println("TalkHistory: group ${group.id}'s history not sent to ${from.user}: a key the group doesn't name")
                        return@launch
                    }
                    memberKeyChanged(from.user, contact.identityKey, acceptedNow = false)
                    group = store.group(group.id) ?: return@launch
                    if (!namedInGroup(group, from.user, sessionKey)) return@launch
                }
                if (ownerAsks) {
                    group.signedState?.let { state ->
                        sender.send(from.user, Content(groupChange = GroupChangeContent(Base64.decode(state), ByteArray(0))), pushKind = PushKind.SYNC)
                    }
                } else {
                    // A member asking may have missed the change that named their key (one send, never retried): the
                    // group's signed state goes first, so a new install that has it only from the server's list gets it.
                    group.signedState?.let { state ->
                        val bytes = Base64.decode(state)
                        sender.send(from.user, Content(groupChange = GroupChangeContent(bytes, engine.sign(bytes))), pushKind = PushKind.SYNC)
                    }
                }
                sendHistory(group, from.user, request.before)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("TalkHistory: group ${group.id}'s history to ${from.user} not sent: $e")
            }
        }
    }

    /**
     * What this phone holds of [group]'s chat from when [user] joined ([GroupMember.since], the owner's word; before
     * that was kept, from their first message here), sent to them end to end in parts, at most once a [ASK_AGAIN_MS].
     * Clips and calls stay out, as in a chat's history.
     */
    private suspend fun sendHistory(group: Group, user: String, before: Long = 0) {
        val key = "${group.id}/$user"
        val at = now()
        if ((historySent[key] ?: Long.MIN_VALUE) > at - ASK_AGAIN_MS) return
        historySent[key] = at
        val all = store.messagesWith(group.chat).filter { it.clip == null && it.call == null && !(it.media?.quiet == true && it.outgoing) }
        val since = if (user == group.owner) 0L else group.member(user)?.since?.takeIf { it > 0 } ?: all.filter { it.author == user }.minOfOrNull { it.at } ?: Long.MAX_VALUE
        val messages = all.filter { it.at >= since && (before == 0L || it.at < before) }
        val parts = historyParts(messages, group = true)
        println("TalkHistory: group ${group.id}'s history to $user: ${messages.size} messages in ${parts.size} parts")
        // Their own face goes back with the first part (2026-12-07, hen), as in a chat's history.
        val face = yourFace(user)
        for ((i, items) in parts.withIndex()) {
            sender.send(user, Content(history = HistoryContent(items, last = i == parts.lastIndex, group = group.id, yourFace = face.takeIf { i == 0 })), pushKind = PushKind.SYNC)
        }
    }

    /**
     * Part of a group's history from its owner: the messages this phone doesn't have, as they were, read, quietly;
     * done with the last part.
     */
    fun receiveHistory(from: DeviceAddress, sessionKey: ByteArray, history: HistoryContent) {
        val self = me() ?: return
        val group = store.group(history.group)?.takeIf { !it.gone } ?: return
        if (from.user == self.user) return
        val fromOwner = from.user == group.owner && named(group, from.user, sessionKey)
        // This user's own group, back on a new install: a member's phone answered (its session opened: a trusted key).
        val toOwner = group.owner == self.user && wantsHistory(group.id) && group.member(from.user) != null
        if (!fromOwner && !toOwner) return
        history.yourFace?.let { onYourFace(from.user, it) }
        var added = 0
        for (sent in history.items) {
            val item = sent.unsealed()
            if (item.id.isEmpty() || item.id.length > 64 || store.message(item.id) != null) continue
            val author = item.author.ifEmpty { if (item.fromSender) from.user else continue }
            if (group.member(author) == null && author != self.user) continue
            store.putMessage(
                TextMessage(
                    item.id, group.chat, outgoing = author == self.user, body = item.body.take(4_000), at = item.at, read = true,
                    status = MessageStatus.SENT, author = author, editedAt = item.editedAt.takeIf { it > 0 }, deleted = item.deleted,
                    face = item.face, media = acceptMedia(item.media, from.device), replyTo = item.replyTo?.toRef(), secret = item.privately != null, location = item.location?.toShared(),
                )
            )
            added++
        }
        if (history.last) store.meta = store.meta.let { it.copy(groupHistoryWanted = it.groupHistoryWanted - group.id) }
        println("TalkHistory: $added messages of group ${group.id}'s history from ${from.user}${if (history.last) " (the last part)" else ""}")
        publish()
    }

    /**
     * A member's phone sent back the last state of a group this user owns, as it holds it, to this new install of the
     * owner's (2026-12-04, hen: "if the admin phone is damaged, how can the group recover?"). Taken only while this
     * phone has nothing but the server's word of the group and the member is on the server's list of it; its signature
     * was the old key's, which this phone can't check, so this phone signs it again at once with its own new key, and
     * everyone takes that (once their user accepted the owner's new key).
     */
    private fun recover(from: String, state: GroupStateContent, change: GroupChangeContent) {
        val self = self()
        val old = store.group(state.id) ?: return
        if (old.owner != self.user || old.version != 0L || old.gone || from !in old.serverMembers) return
        if (state.deleted || (state.members + state.invited).none { it.user == from }) return
        val taken = take(old, state, change)
        val mine = Base64.encode(myKey())
        fun rekey(list: List<GroupMember>) = list.map { if (it.user == self.user) it.copy(identityKey = mine) else it }
        println("TalkHistory: group ${state.id}'s state from $from: signed again with this phone's key")
        scope.launch {
            try {
                change(taken, members = rekey(taken.members), invited = rekey(taken.invited))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("TalkHistory: group ${state.id} not signed again: $e")
            }
        }
    }

    // --- Invitations ------------------------------------------------------------------------------------------------

    /** Joins group [id], an invitation from a contact, without asking; left as an invitation when that fails. */
    private suspend fun joinByContact(id: String) {
        val group = store.group(id) ?: return
        if (!group.isInvitation(self().user)) return
        try {
            accept(id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        store.group(id)?.let(onAddedByContact)
    }

    suspend fun accept(id: String) {
        val server = api.acceptGroupInvite(id)
        store.group(id)?.let { store.putGroup(it.copy(serverMembers = server.members, serverInvited = server.invited)) }
        publish()
    }

    /** Declines an invitation (the group goes from this phone) or leaves (its chat stays, read only). */
    suspend fun leave(id: String) {
        val group = store.group(id)
        api.leaveGroup(id)
        if (group == null || group.version == 0L || group.isInvitation(self().user)) {
            store.removeGroup(id)
        } else {
            store.putGroup(group.copy(gone = true, serverMembers = emptyList(), serverInvited = emptyList(), senderKeyId = null, keyHolders = emptyMap()))
        }
        publish()
    }

    // --- Sending --------------------------------------------------------------------------------------------------

    /**
     * Sends [content] to group [id], encrypted once with this device's sender key. On STALE_DEVICES the server's
     * devices are kept, readers' new devices get the key over their pairwise sessions, and it goes again; a device
     * that is gone means a new key for everyone.
     */
    suspend fun send(id: String, content: Content, pushKind: Int, ephemeral: Boolean = false, pushUser: String = "", wakeSaving: Boolean = false) {
        @Suppress("NAME_SHADOWING") val content = content.sealedIf(secret)
        val self = self()
        repeat(attempts) {
            var group = store.group(id) ?: throw GroupUnavailableException("No such group")
            if (group.gone || !group.isReader(self.user)) throw GroupUnavailableException("Not in the group")
            if (group.senderKeyId == null) {
                group = group.copy(senderKeyId = newDistributionId(), keyHolders = emptyMap())
                store.putGroup(group)
            }
            val keyId = group.senderKeyId!!
            // Makes the key when it is new: libsignal encrypts only with a sender key it holds.
            engine.senderKeyDistribution(keyId)
            group = handOut(group)
            val ciphertext = engine.groupEncrypt(keyId, ContentCodec.encode(content.copy(group = id)))
            val devices = group.devices.keys.groupBy({ Identity.user(it) }, { Identity.device(it)!! })
            val result = send(
                Send(
                    envelopes = listOf(Envelope(type = EnvelopeType.SENDER_KEY_MESSAGE, ciphertext = ciphertext)),
                    pushKind = pushKind,
                    ephemeral = ephemeral,
                    group = id,
                    pushUser = pushUser,
                    wakeSaving = wakeSaving,
                    groupDevices = devices.entries.sortedBy { it.key }.map { (user, numbers) ->
                        UserDevices(user, numbers.sorted().map { n -> ActiveDevice(n, group.keyHolders["$user.$n"] ?: 0) })
                    },
                )
            )
            when (result.status) {
                SendStatus.ACCEPTED -> return
                SendStatus.STALE_DEVICES -> takeDevices(id, result.devices)
                else -> throw SendRefusedException(result.status, result.detail)
            }
        }
        throw SendRefusedException(SendStatus.STALE_DEVICES, "The group's devices kept changing")
    }

    /** The server's devices for the group; a key holder gone (or re-registered) means a new sender key. */
    private fun takeDevices(id: String, listed: List<UserDevices>) {
        val group = store.group(id) ?: return
        val devices = listed.flatMap { u -> u.devices.map { "${u.user}.${it.deviceNumber}" to it.registrationId } }.toMap()
        val lost = group.keyHolders.any { (device, registration) -> devices[device].let { it == null || (it != 0 && registration != 0 && it != registration) } }
        store.putGroup(if (lost) group.copy(devices = devices, senderKeyId = null, keyHolders = emptyMap()) else group.copy(devices = devices))
    }

    /** Gives the current sender key to the readers' devices (and this user's other phones) that don't have it yet. */
    private suspend fun handOut(start: Group): Group {
        val self = self()
        var group = start
        val keyId = group.senderKeyId ?: return group
        val readers = group.readers.map { it.user }.toSet() + self.user
        val missing = group.devices.keys.filter { it !in group.keyHolders }.groupBy { Identity.user(it) }
        for ((user, wanting) in missing) {
            // A device the server routes to but the owner didn't name: never given the key.
            if (user !in readers) continue
            try {
                sender.send(user, Content(senderKey = SenderKeyContent(group.id, engine.senderKeyDistribution(keyId))), pushKind = PushKind.SYNC)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // No phone with keys, or no session can be made (a changed key): that reader can't open what follows.
                continue
            }
            val given = wanting.associateWith { device -> engine.remoteRegistrationId(DeviceAddress(user, Identity.device(device)!!)) ?: 0 }
            group = (store.group(group.id) ?: group).let { it.copy(keyHolders = it.keyHolders + given) }
            store.putGroup(group)
        }
        return group
    }

    private fun newDistributionId(): String {
        val b = random.nextBytes(16)
        b[6] = ((b[6].toInt() and 0x0f) or 0x40).toByte()
        b[8] = ((b[8].toInt() and 0x3f) or 0x80).toByte()
        val hex = b.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
    }

    // --- Receiving -------------------------------------------------------------------------------------------------

    /**
     * A sender key from [from] over a pairwise session ([sessionKey]: the identity key that session is on). Taken only
     * from a reader the owner's devices named, on the key the owner named for them, or from this user's other phones.
     */
    fun receiveSenderKey(from: DeviceAddress, sessionKey: ByteArray, content: SenderKeyContent) {
        val group = store.group(content.group)?.takeIf { !it.gone } ?: return
        if (!named(group, from.user, sessionKey)) return
        try {
            engine.takeSenderKey(from, content.distribution)
        } catch (_: CryptoException) {
            return
        }
        // Group messages held for it open now (those its key came after; libsignal can't open what came before a
        // distribution sent again on request, so those stay unopened and are let go).
        val waiting = unopened.filter { it.senderUser == from.user && it.senderDevice == from.device && it.group == group.id }
        unopened.removeAll(waiting)
        waiting.forEach { open(it, held = true) }
    }

    /**
     * Whether [user]'s session on [sessionKey] is one the owner named in [group]: a member, or one invited, on the key
     * the owner named for them, or this user's own (2026-12-04: an invited user who just accepted, as the server lists
     * them, sends their key and first message at once; the owner's phone, and the others', still had them as invited
     * until their GROUP_CHANGED was taken, dropped the key, and never opened anything of theirs. The server only routes
     * a group Send from a member, so one invited who sends has accepted).
     */
    private fun named(group: Group, user: String, sessionKey: ByteArray): Boolean {
        val self = me() ?: return false
        if (user == self.user) return sessionKey.contentEquals(engine.identityKey())
        val member = group.member(user) ?: return false
        val key = Base64.encode(sessionKey)
        if (key == member.identityKey) return true
        // A member who is this user's own paired contact, on the key this user accepted for them, though this phone's
        // copy of the group still names an older one (2026-12-10: Hadar and Yaakov started over; the owner's change
        // naming their new keys didn't reach Sharon, who paired with both on their new keys, and her phone dropped their
        // sender keys, so nothing of theirs opened in the group). The owner's state is asked for again.
        if (store.contact(user)?.takeIf { it.paired && !it.blocked && it.changedKey == null && it.identityKey == key } == null) {
            // A member on a key this phone's copy doesn't name: the copy may be out of date (the owner's change naming
            // their new key was missed, 2026-12-11, hen: "how to prevent it in the future?"). The owner is asked for
            // the group's state; nothing is trusted until the owner's signed state names it.
            if (group.owner != self.user) scope.launch { runCatching { askOwnerForState(group, force = true) } }
            return false
        }
        // The owner names it now; a member asks the owner for the group's state again.
        scope.launch {
            runCatching { if (group.owner == self.user) memberKeyChanged(user, key, acceptedNow = false) else askOwnerForState(group, force = true) }
        }
        return true
    }

    /** [named] by this phone's copy of the group alone. */
    private fun namedInGroup(group: Group, user: String, sessionKey: ByteArray): Boolean =
        group.member(user)?.identityKey == Base64.encode(sessionKey)

    /** Group messages that didn't open for want of the author device's sender key, held until it comes (memory only). */
    private val unopened = ArrayDeque<Envelope>()

    /** When this phone last asked a device for its sender key, by "group/user.device/distribution id". */
    private val asked = mutableMapOf<String, Long>()

    /** When this phone last sent its sender key again on request, by "group/user". */
    private val answered = mutableMapOf<String, Long>()

    /**
     * A member's group message that doesn't open here (no sender key of theirs: it was dropped, or lost on the way):
     * held, and their key asked for over the pairwise session, at most once a [ASK_AGAIN_MS] per key. Their phone sends
     * it again ([receiveSenderKeyRequest]) and the message opens then.
     */
    private fun askForKey(group: Group, envelope: Envelope) {
        val distributionId = engine.groupMessageDistributionId(envelope.ciphertext) ?: return
        while (unopened.size >= MAX_UNOPENED) unopened.removeFirst()
        unopened.addLast(envelope)
        val key = "${group.id}/${envelope.senderUser}.${envelope.senderDevice}/$distributionId"
        val at = now()
        if ((asked[key] ?: Long.MIN_VALUE) > at - ASK_AGAIN_MS) return
        asked[key] = at
        val request = Content(senderKeyRequest = SenderKeyRequestContent(group.id, distributionId))
        scope.launch {
            try {
                sender.send(envelope.senderUser, request, pushKind = PushKind.NONE)
            } catch (e: CancellationException) {
                throw e
            } catch (_: UntrustedIdentityException) {
                // The server has a new key for them that this phone's copy of the group doesn't name: they started over
                // and the owner's change naming it was missed here. The owner is asked for the group's state.
                if (group.owner != me()?.user) runCatching { askOwnerForState(group, force = true) }
            } catch (_: Exception) {
                // Not reachable now: asked again with their next message after a while.
            }
        }
    }

    /**
     * A reader of [SenderKeyRequestContent.group] can't open this device's messages there: its current sender key goes
     * to them again (when the request names it; an older key is gone for good), at most once a [ASK_AGAIN_MS] each.
     */
    fun receiveSenderKeyRequest(from: DeviceAddress, sessionKey: ByteArray, request: SenderKeyRequestContent) {
        val group = store.group(request.group)?.takeIf { !it.gone } ?: return
        if (!named(group, from.user, sessionKey)) return
        val keyId = group.senderKeyId?.takeIf { it == request.distributionId } ?: return
        val key = "${group.id}/${from.user}"
        val at = now()
        if ((answered[key] ?: Long.MIN_VALUE) > at - ASK_AGAIN_MS) return
        answered[key] = at
        scope.launch {
            try {
                sender.send(from.user, Content(senderKey = SenderKeyContent(group.id, engine.senderKeyDistribution(keyId))), pushKind = PushKind.SYNC)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    /** A SENDER_KEY_MESSAGE the server copied to this device: opened when it comes from a reader of the group. */
    fun receiveMessage(envelope: Envelope) = open(envelope, held = false)

    private fun open(envelope: Envelope, held: Boolean) {
        val self = me() ?: return
        val group = store.group(envelope.group)?.takeIf { !it.gone } ?: return
        val author = envelope.senderUser
        // A member, or one the owner invited (the server routes a group Send only from a member: they accepted).
        if (author != self.user && group.member(author) == null) return
        val plaintext = try {
            engine.groupDecrypt(DeviceAddress(author, envelope.senderDevice), envelope.ciphertext)
        } catch (_: CryptoException) {
            if (!held) askForKey(group, envelope)
            return
        }
        val content = ContentCodec.decode(plaintext)?.takeIf { it.group == group.id } ?: return
        ContentCodec.note(author, content)
        store.noteCaps(author, content)
        // A member's message opened, and this install still wants the group's history: their phones trust it now.
        if (author != self.user && wantsHistory(group.id)) scope.launch { askForHistory(group.id) }
        content.text?.let { text ->
            val id = text.id.ifEmpty { envelope.id }
            if (store.message(id) != null) return
            val message = TextMessage(
                id, group.chat, outgoing = author == self.user, body = text.body,
                // Where every phone files it: when the server got it; its bubble shows when it was sent (2026-12-07, hen).
                at = envelope.serverTimestamp.takeIf { it > 0 } ?: text.sentAt, sentAt = text.sentAt.takeIf { it > 0 }, author = author,
                read = author == self.user, face = text.face, media = acceptMedia(content.media, envelope.senderDevice),
                replyTo = content.replyTo?.toRef(), tone = ChatTones.known(text.tone), seen = text.seen?.toSeen(),
                voice = text.voice?.toRef(), sound = text.sound, secret = content.privately != null, location = content.location?.toShared(),
            )
            onText(group, message)
        }
        content.typing?.let { if (author != self.user) onTyping(group, author, it) }
        content.edit?.let { onEdit(group, author, it) }
        content.photos?.let { onPhotos(group, author, it) }
        content.delete?.let { onDelete(group, author, it) }
        content.restore?.let { onRestore(group, author, envelope.senderDevice, it) }
        content.viewing?.let { onViewing(group, author, it.open) }
        content.place?.let { onPlace(group, author, it) }
        content.mapOpen?.let { onMapOpen(group, author, it.open) }
        content.near?.let { onNear(group, author, it) }
        content.pathAsk?.let { onPathAsk(group, author, it) }
        content.path?.let { onPath(author, it) }
        content.meet?.let { onMeet(group, author, it) }
        content.meetWay?.let { onMeetWay(group, author, it) }
        content.watching?.let { onWatching(group, author, it) }
        content.profile?.let { onProfile(group, author, it) }
        content.fullFace?.let { onFullFace(group, author, it) }
        content.reaction?.let { onReaction(group, author, it) }
        content.liveWaiting?.let { onLiveWaiting(group, author, it.open) }
        content.warm?.let { onWarm(group, author, it) }
        content.colors?.let { onColors(group, author, it) }
        content.tellAsk?.let { if (author != self.user) onTellAsk(group, author, it) }
        if (content.mediaRequest != null || content.mediaReply != null || content.holdings != null) onMedia(group, author, envelope.senderDevice, content)
        // (An older app takes only the read ones: a delivered receipt is nothing to it.)
        // At the server's time, not when this phone picked it up (receipts wake no one: 2026-12-06, hen). This user's own
        // read receipt, from another of their phones, takes the notification down here.
        content.receipt?.let {
            if (it.read) onRead(group, author, it.ids, envelope.serverTimestamp)
            else if (author != self.user) onDelivered(group, author, it.ids, envelope.serverTimestamp)
        }
        content.clip?.let { onClip(group, author, it, envelope.serverTimestamp) }
        content.talkKey?.let { onTalkKey(group, "$author.${envelope.senderDevice}", it) }
        content.talkHeard?.let { onTalkHeard(author, it) }
        content.talkDismissed?.let { onTalkDismissed(group, author, it) }
        content.together?.let { if (author != self.user) onTogether(author, it) }
        content.talkHungUp?.let { onTalkHungUp(group, author) }
        content.call?.let { onCall(group, author, it, envelope.serverTimestamp) }
    }

    private companion object {
        /** How long before the same sender key is asked for (or sent on request) again. */
        const val ASK_AGAIN_MS = 60_000L

        /** Group messages held for a sender key at most. */
        const val MAX_UNOPENED = 200

        /** A reader whose invitation is younger than this when the group first comes is new to it: no history to ask. */
        const val JOINED_JUST_NOW_MS = 10 * 60_000L
    }
}
