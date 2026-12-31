package com.chencohen.ptt.messaging

import com.chencohen.ptt.relay.ClipSegment
import com.chencohen.ptt.relay.ClipSegmentFrame
import com.chencohen.ptt.relay.FrameKind
import com.chencohen.ptt.relay.TalkAckFrame
import com.chencohen.ptt.relay.TalkEndFrame
import com.chencohen.ptt.relay.TalkEndReason
import com.chencohen.ptt.relay.TalkEvent
import com.chencohen.ptt.relay.TalkStart
import com.chencohen.ptt.relay.TalkStartFrame
import com.chencohen.ptt.relay.TalkState
import com.chencohen.ptt.relay.TalkStateFrame

import com.chencohen.ptt.crypto.DeviceAddress
import com.chencohen.ptt.crypto.PrekeyBundle
import com.chencohen.ptt.crypto.PublicPrekey
import com.chencohen.ptt.crypto.SignedPublicPrekey
import com.chencohen.ptt.relay.Ack
import com.chencohen.ptt.relay.AckFrame
import com.chencohen.ptt.relay.ActiveDevice
import com.chencohen.ptt.relay.Envelope
import com.chencohen.ptt.relay.EnvelopeFrame
import com.chencohen.ptt.relay.EnvelopeType
import com.chencohen.ptt.relay.Frame
import com.chencohen.ptt.relay.FrameConnection
import com.chencohen.ptt.relay.FrameConnector
import com.chencohen.ptt.relay.Frames
import com.chencohen.ptt.relay.PushKind
import com.chencohen.ptt.relay.QueueEmpty
import com.chencohen.ptt.relay.QueueEmptyFrame
import com.chencohen.ptt.relay.Send
import com.chencohen.ptt.relay.SendFrame
import com.chencohen.ptt.relay.SendResult
import com.chencohen.ptt.relay.SendResultFrame
import com.chencohen.ptt.relay.SendStatus
import com.chencohen.ptt.relay.UserDevices
import kotlinx.coroutines.channels.Channel

/**
 * ptt-server's phase 2 rules in memory (its docs/messaging.md), for the shared tests: keys and prekey bundles,
 * pairing tokens, the pair request routed by a token, confirmPair and the PAIRED envelopes, blocks, contacts, and /ws
 * with its queue, acks, QueueEmpty and the Send checks (NOT_PAIRED, BLOCKED, STALE_DEVICES). The server's own tests
 * check the real thing; this one keeps the client honest about the contract.
 */
internal class FakeServer {
    /** Set: the server's clock, for a test whose time passes (else a millisecond on for each Send). */
    var clock: (() -> Long)? = null

    private class Keys(
        val registrationId: Int,
        var signed: SignedPublicPrekey,
        var lastResort: SignedPublicPrekey,
        val prekeys: ArrayDeque<PublicPrekey> = ArrayDeque(),
        val kyber: ArrayDeque<SignedPublicPrekey> = ArrayDeque(),
    )

    val identityKeys = mutableMapOf<String, ByteArray>()
    private val keys = mutableMapOf<DeviceAddress, Keys>()
    private val tokens = mutableMapOf<String, String>()
    private val tokenFetches = mutableMapOf<String, Int>()
    /** requestPair's tokens: who asked, the only one each pairs. */
    private val tokenRequesters = mutableMapOf<String, String>()
    /** Users' emails (userByEmail). */
    val emails = mutableMapOf<String, String>()
    private val pending = mutableMapOf<Set<String>, MutableSet<String>>()
    val pairs = mutableSetOf<Set<String>>()
    /** Invite codes and who made them (createInvite), until redeemed. */
    val invites = mutableMapOf<String, String>()
    val inviteEmails = mutableMapOf<String, String?>()
    /** Emails that have a user here: an invite to one says onTalk (signing back in). */
    val onTalkEmails = mutableSetOf<String>()
    val inviteNames = mutableMapOf<String, String?>()
    val inviteHours = mutableMapOf<String, Int?>()
    /** (inviter, user) for each removeInvitedUser. */
    val removedByInviter = mutableSetOf<Pair<String, String>>()
    val displayNames = mutableMapOf<String, String>()
    /** registerPush: each device's token and notifications flag. */
    val pushTokens = mutableMapOf<DeviceAddress, Pair<String?, Boolean>>()
    val testBuilds = mutableSetOf<DeviceAddress>()
    val presenceHidden = mutableSetOf<String>()
    /** Who hides whether they can hear (setHearVisible), and what each user's phone last said (HearState). */
    val hearHidden = mutableSetOf<String>()
    val hears = mutableMapOf<String, com.chencohen.ptt.talk.Hear>()
    /** Set: a HearState frame waits for it before it is through. */
    var stallHears: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    /** Set: a presence answer, already made, waits for it. */
    var stallPresence: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    /** The Presence frame a change of [user]'s sends to [to]. */
    internal fun tellPresence(to: DeviceAddress, user: String, hear: com.chencohen.ptt.talk.Hear) {
        connections[to]?.incoming?.trySend(Frames.encode(Frame(com.chencohen.ptt.relay.PresenceFrame(com.chencohen.ptt.relay.Presence(user = user, online = true, hear = hear.proto)))))
    }
    /** The push kind of each accepted Send, in order. */
    val pushKinds = mutableListOf<Int>()

    /** The server knows who saves battery (the Savers frame); off: one from before 2026-12-22. */
    var batterySaver = true
    /** Who said they save it, and whether they may be connected anyway. One device each here. */
    val saving = mutableMapOf<String, Boolean>()

    /** The last PUSH_WARM asked to wake a phone that saves its battery too. */
    var wokeSaving = false
        private set

    private fun saversFor(user: String) = com.chencohen.ptt.relay.SaversFrame(
        com.chencohen.ptt.relay.Savers(saving.filterKeys { it != user }.map { com.chencohen.ptt.relay.Saver(it.key, it.value) })
    )
    /** Each Send's push_user, beside [pushKinds]. */
    val pushUsers = mutableListOf<String>()
    /** Whether each Send was ephemeral (live only). */
    val ephemeral = mutableListOf<Boolean>()
    /** Each accepted Send (one to one and group), beside [pushKinds]. */
    val accepted = mutableListOf<Send>()

    /**
     * What [send] carried, opened as FakeCryptoEngine sealed it: one to one, the sender's identity key (33 bytes) and the
     * content; a group's, "SKM|<distribution id>|", a 32-byte key hash and the content.
     */
    fun contentOf(send: Send): Content? {
        val bytes = send.envelopes.firstOrNull()?.ciphertext ?: return null
        val plain = runCatching { if (send.group.isNotEmpty()) bytes.copyOfRange(4 + 36 + 1 + 32, bytes.size) else bytes.copyOfRange(33, bytes.size) }.getOrNull()
        return plain?.let { runCatching { ContentCodec.decode(it) }.getOrNull() }
    }

    /** Link codes (createLinkCode) and whose they are. */
    val linkCodes = mutableMapOf<String, String>()
    /** Users whose phones may make enrollment links for others (config.json "admins"). */
    val admins = mutableSetOf<String>()
    /** Codes made by an admin's phone (createEnrollmentLink), by code: for whom. */
    val enrollmentCodes = mutableMapOf<String, String>()
    /** Devices revoked from another phone of their user (revokeMyDevice). */
    val revoked = mutableSetOf<DeviceAddress>()
    val blocks = mutableSetOf<Pair<String, String>>()
    val queues = mutableMapOf<DeviceAddress, MutableList<Envelope>>()
    private val connections = mutableMapOf<DeviceAddress, Connection>()
    private var nextId = 1
    var sends = 0
        private set

    private fun active(user: String): Map<Int, Int> =
        keys.filterKeys { it.user == user }.entries.associate { it.key.device to it.value.registrationId }

    private fun blocked(a: String, b: String) = (a to b) in blocks || (b to a) in blocks

    /** A group as groups.json keeps it: only who is in it. */
    class FakeGroup(val id: String, val owner: String, val members: MutableList<String>, val invited: MutableList<String> = mutableListOf())

    val groups = mutableMapOf<String, FakeGroup>()

    private fun shareGroup(a: String, b: String) = groups.values.any {
        (a in it.members && b in it.members) || (it.owner == a && b in it.invited) || (it.owner == b && a in it.invited)
    }

    private fun FakeGroup.toServer() = ServerGroup(id, owner, members.toList(), invited.toList(), "2026-11-22T10:00:00Z")

    private fun groupOf(id: String, user: String): FakeGroup {
        val g = groups[id] ?: throw ApiException(ApiCodes.NO_GROUP, "no group")
        if (user !in g.members && user !in g.invited) throw ApiException(ApiCodes.NO_GROUP, "no group")
        return g
    }

    /** GROUP_CHANGED to every device of the group's users and of [also], but [by]. */
    private fun announceGroup(g: FakeGroup, by: DeviceAddress, also: Collection<String> = emptyList()) {
        for (user in (g.members + g.invited + also).toSet()) {
            for (device in keys.keys.filter { it.user == user && it != by }) {
                enqueue(Envelope(id = "e${nextId++}", senderUser = by.user, senderDevice = by.device, recipientUser = user, recipientDevice = device.device, type = EnvelopeType.GROUP_CHANGED, group = g.id))
            }
        }
    }

    /** Adds [user] to group [id] as a member on the server's list only (as editing groups.json would). */
    fun addMemberOnServerOnly(id: String, user: String) {
        groups.getValue(id).members += user
    }

    /** The server has LiveKit beside it (serverInfo.liveTalk): talk rooms can be joined. */
    var liveTalk = false

    /** The next asks whether the server has live talk fail (the phone is offline, the server not found yet). */
    var liveTalkFails = 0

    /** Backup into Journal, by user: the Journal connected, what phones asked for in order, and each file's state. */
    class Backup {
        /** Null: a server from before backups. */
        var status: com.chencohen.ptt.backup.BackupStatus? = com.chencohen.ptt.backup.BackupStatus()
        val asked = mutableListOf<com.chencohen.ptt.backup.BackupFile>()
        val states = mutableMapOf<String, com.chencohen.ptt.backup.BackupFileState>()
        /** Files answered so instead of WAITING, by blob; and ones the server won't take at all (INVALID_FILE). */
        val answers = mutableMapOf<String, com.chencohen.ptt.backup.BackupFileState>()
        val refused = mutableSetOf<String>()
        /** At most this many wait (BACKUP_FULL). */
        var most = Int.MAX_VALUE
        var calls = 0
        var queries = 0

        fun saveAll() {
            states.keys.toList().forEach { states[it] = com.chencohen.ptt.backup.BackupFileState.SAVED }
        }
    }

    private val backups = mutableMapOf<String, Backup>()

    fun backupOf(user: String): Backup = backups.getOrPut(user) { Backup() }

    fun api(device: DeviceAddress): MessagingApi = object : MessagingApi {
        private fun status(): com.chencohen.ptt.backup.BackupStatus {
            val b = backupOf(device.user)
            val status = b.status ?: throw ApiException("GRAPHQL_VALIDATION_FAILED", "Cannot query field \"backup\" on type \"Query\".")
            fun count(state: com.chencohen.ptt.backup.BackupFileState) = b.states.values.count { it == state }
            return status.copy(
                waiting = count(com.chencohen.ptt.backup.BackupFileState.WAITING), saved = count(com.chencohen.ptt.backup.BackupFileState.SAVED),
                gone = count(com.chencohen.ptt.backup.BackupFileState.GONE), failed = count(com.chencohen.ptt.backup.BackupFileState.FAILED),
            )
        }

        override suspend fun backup(): com.chencohen.ptt.backup.BackupStatus {
            backupOf(device.user).queries++
            return status()
        }

        override suspend fun backupStates(ids: List<String>): Map<String, com.chencohen.ptt.backup.BackupFileState> {
            if (status().journal == null) throw ApiException("NO_JOURNAL", "no Journal")
            return backupOf(device.user).states.filterKeys { it in ids }
        }

        override suspend fun connectJournal(link: String): com.chencohen.ptt.backup.BackupStatus {
            if ("code=GOOD" !in link) throw ApiException("INVALID_CODE", "that code doesn't work")
            val b = backupOf(device.user)
            b.status = status().copy(journal = com.chencohen.ptt.backup.BackupJournal("hen", "JOURNAL", 1_000L + ++b.calls))
            return status()
        }

        override suspend fun disconnectJournal(): com.chencohen.ptt.backup.BackupStatus {
            val b = backupOf(device.user)
            b.status = status().copy(journal = null)
            b.states.entries.removeAll { it.value == com.chencohen.ptt.backup.BackupFileState.WAITING }
            return status()
        }

        override suspend fun pauseBackup(paused: Boolean): com.chencohen.ptt.backup.BackupStatus {
            backupOf(device.user).status = status().copy(paused = paused)
            return status()
        }

        override suspend fun backUpFiles(files: List<com.chencohen.ptt.backup.BackupFile>): Map<String, com.chencohen.ptt.backup.BackupFileState> {
            val b = backupOf(device.user)
            if (status().journal == null) throw ApiException("NO_JOURNAL", "no Journal")
            check(files.size <= 100) { "at most 100 files at once" }
            if (files.any { it.blob in b.refused }) throw ApiException("INVALID_FILE", "names are at most 300 bytes")
            return files.associate { f ->
                val state = b.answers[f.blob] ?: b.states[f.id]?.takeIf { it == com.chencohen.ptt.backup.BackupFileState.SAVED } ?: com.chencohen.ptt.backup.BackupFileState.WAITING
                if (state == com.chencohen.ptt.backup.BackupFileState.WAITING && b.states.values.count { it == state } >= b.most) throw ApiException("BACKUP_FULL", "full")
                b.asked += f
                b.states[f.id] = state
                f.id to state
            }
        }

        override suspend fun myIdentityKey(): ByteArray? = identityKeys[device.user]

        override suspend fun liveTalk(): Boolean {
            if (liveTalkFails > 0) {
                liveTalkFails--
                throw ApiException("NETWORK", "unreachable")
            }
            return liveTalk
        }

        override suspend fun talkToken(peer: String?, group: String?): LiveToken {
            if (!liveTalk) throw ApiException("LIVE_OFF", "No live talk")
            return LiveToken("t", "room", "${device.user}.${device.device}", "/rtc", "")
        }

        override suspend fun uploadPrekeys(upload: PrekeyUpload): PrekeyCount {
            val held = identityKeys[device.user]
            if (held != null && !held.contentEquals(upload.identityKey)) throw ApiException(ApiCodes.IDENTITY_KEY_MISMATCH, "mismatch")
            val stored = keys[device]
            if (stored == null && (upload.signedPrekey == null || upload.kyberLastResort == null)) throw ApiException(ApiCodes.MISSING_KEYS, "missing")
            identityKeys[device.user] = upload.identityKey
            val k = stored ?: Keys(upload.registrationId, upload.signedPrekey!!, upload.kyberLastResort!!).also { keys[device] = it }
            upload.signedPrekey?.let { k.signed = it }
            upload.kyberLastResort?.let { k.lastResort = it }
            k.prekeys += upload.prekeys
            k.kyber += upload.kyberPrekeys
            return prekeyCount()
        }

        override suspend fun prekeyCount(): PrekeyCount {
            val k = keys[device]
            return PrekeyCount(k?.prekeys?.size ?: 0, k?.kyber?.size ?: 0, 20)
        }

        override suspend fun prekeyBundles(user: String, routingToken: String?): Bundles {
            val identity = identityKeys[user] ?: throw ApiException(ApiCodes.UNKNOWN_USER, "unknown")
            if (blocked(device.user, user)) throw ApiException(ApiCodes.BLOCKED, "blocked")
            val allowed = user == device.user || setOf(user, device.user) in pairs || shareGroup(user, device.user) ||
                (routingToken != null && tokens[routingToken] == user && (tokenFetches[routingToken] ?: 0) < 5)
            if (!allowed) throw ApiException(ApiCodes.NOT_PAIRED, "not paired")
            routingToken?.let { tokenFetches[it] = (tokenFetches[it] ?: 0) + 1 }
            val bundles = keys.filterKeys { it.user == user && it != device }.entries.sortedBy { it.key.device }.map { (address, k) ->
                PrekeyBundle(address.device, k.registrationId, k.signed, k.prekeys.removeFirstOrNull(), k.kyber.removeFirstOrNull() ?: k.lastResort)
            }
            return Bundles(user, identity, bundles)
        }

        override suspend fun replaceIdentityKey(identityKey: ByteArray): Boolean {
            // The server revokes the user's other devices first, as revokeMyDevice does (2026-12-04).
            active(device.user).keys.filter { it != device.device }.forEach { revokeMyDevice(it) }
            identityKeys[device.user] = identityKey
            keys.keys.removeAll { it.user == device.user }
            pairs.filter { device.user in it }.flatMap { it - device.user }.forEach { contact ->
                announce(EnvelopeType.IDENTITY_KEY_CHANGED, device.user, identityKey, contact)
            }
            return true
        }

        override suspend fun pairingToken(): Pair<String, String> {
            val token = "token${nextId++}".padEnd(22, 'x')
            tokens[token] = device.user
            return token to "2026-11-21T10:10:00Z"
        }

        override suspend fun registerPush(token: String?, notificationsEnabled: Boolean, testBuild: Boolean): Boolean {
            pushTokens[device] = token to notificationsEnabled
            if (testBuild) testBuilds += device else testBuilds -= device
            return true
        }

        override suspend fun setPresenceVisible(visible: Boolean): Boolean {
            if (visible) presenceHidden -= device.user else presenceHidden += device.user
            return visible
        }

        override suspend fun setHearVisible(visible: Boolean): Boolean {
            if (visible) hearHidden -= device.user else hearHidden += device.user
            return visible
        }

        override suspend fun presence(users: List<String>): List<UserPresence> = users.filter { setOf(it, device.user) in pairs }.map { u ->
            val hidden = u in presenceHidden || device.user in presenceHidden
            val online = !hidden && connections.keys.any { it.user == u }
            UserPresence(u, online, null, if (online && u !in hearHidden) hears[u] ?: com.chencohen.ptt.talk.Hear.UNKNOWN else com.chencohen.ptt.talk.Hear.UNKNOWN)
        }.also { stallPresence?.await() }

        override suspend fun myFiles(): List<com.chencohen.ptt.messaging.StoredFile> =
            files.filterKeys { owners[it] == device.user }.map { (id, bytes) ->
                val where = shares[id].orEmpty()
                com.chencohen.ptt.messaging.StoredFile(id, bytes.size.toLong(), "2026-11-30T12:00:00Z",
                    where.filter { it !in this@FakeServer.groups }, where.filter { it in this@FakeServer.groups },
                    kept[id] == true, id in onlyCopies)
            }.sortedByDescending { it.size }

        override suspend fun myDevices(): List<OwnDevice> = keys.keys.filter { it.user == device.user }.map {
            OwnDevice(it.device, "Phone ${it.device}", 1_800_000_000_000, if (it in connections) 1_800_000_060_000 else null, it == device, "STRONGBOX")
        }

        override suspend fun revokeMyDevice(deviceNumber: Int): String {
            if (deviceNumber == device.device) return "CURRENT_DEVICE"
            val gone = DeviceAddress(device.user, deviceNumber)
            if (keys.remove(gone) == null) return "NOT_FOUND"
            queues.remove(gone)
            revoked += gone
            return "REVOKED"
        }

        override suspend fun createLinkCode(): Pair<String, String> {
            val code = "LINK-${nextId++}"
            linkCodes[code] = device.user
            return code to "2026-11-21T10:10:00Z"
        }

        override suspend fun amIAdmin(): Boolean = device.user in admins

        override suspend fun createEnrollmentLink(user: String): Pair<String, String> {
            if (device.user !in admins) throw ApiException(ApiCodes.NOT_ADMIN, "not an admin")
            val code = "ENRL-${nextId++}"
            enrollmentCodes[code] = user
            return code to "2026-11-21T10:10:00Z"
        }

        override suspend fun userByEmail(email: String): FoundUser? {
            val user = emails.entries.firstOrNull { it.value.equals(email.trim(), ignoreCase = true) }?.key ?: return null
            if (user == device.user) return null
            return FoundUser(user, displayNames[user], setOf(user, device.user) in pairs)
        }

        override suspend fun requestPair(user: String): Pair<String, String> {
            if (identityKeys[user] == null || user == device.user) throw ApiException(ApiCodes.UNKNOWN_USER, "unknown")
            if (blocked(device.user, user)) throw ApiException(ApiCodes.BLOCKED, "blocked")
            val token = "ask${nextId++}".padEnd(22, 'x')
            tokens[token] = user
            tokenRequesters[token] = device.user
            return token to "2026-11-21T10:10:00Z"
        }

        override suspend fun confirmPair(user: String): Boolean {
            val both = setOf(user, device.user)
            if (blocked(user, device.user)) throw ApiException(ApiCodes.BLOCKED, "blocked")
            if (both in pairs) return true
            val confirmed = pending[both] ?: throw ApiException(ApiCodes.NO_PAIRING, "no pairing")
            confirmed += device.user
            if (confirmed.size < 2) return false
            pending.remove(both)
            pairs += both
            announce(EnvelopeType.PAIRED, user, ByteArray(0), device.user)
            announce(EnvelopeType.PAIRED, device.user, ByteArray(0), user)
            return true
        }

        override suspend fun unpair(user: String): Boolean = pairs.remove(setOf(user, device.user))

        override suspend fun block(user: String): Boolean = blocks.add(device.user to user)

        override suspend fun unblock(user: String): Boolean = blocks.remove(device.user to user)

        override suspend fun watchArrival(peer: String?, group: String?, on: Boolean): Boolean {
            watchCalls += Triple(device, peer ?: group.orEmpty(), on)
            if (!watchesKnown) throw ApiException("GRAPHQL_VALIDATION_FAILED", "Cannot query field \"watchArrival\" on type \"Mutation\".")
            if (watchFails > 0) {
                watchFails--
                throw IllegalStateException("unreachable")
            }
            if (peer.isNullOrEmpty() == group.isNullOrEmpty()) throw ApiException(null, "name a peer or a group")
            val w = Watch(device, peer.orEmpty(), group.orEmpty())
            if (!on) {
                watches -= w
                return true
            }
            mayWatch(w)?.let { throw ApiException(it, it) }
            watches += w
            lookAt(w)
            return true
        }

        override suspend fun contacts(): ServerContacts = ServerContacts(
            contacts = pairs.filter { device.user in it }.map { pair ->
                val other = (pair - device.user).first()
                ServerContact(other, identityKeys[other], "2026-11-21T10:00:00Z", (device.user to other) in blocks, active(other), displayNames[other])
            },
            blocked = blocks.filter { it.first == device.user }.map { it.second },
        )

        override suspend fun createInvite(email: String?, name: String?, hours: Int?): CreatedInvite {
            val code = "invite${nextId++}".padEnd(22, 'i')
            invites[code] = device.user
            inviteEmails[code] = email
            inviteNames[code] = name
            inviteHours[code] = hours
            return CreatedInvite(code, "2026-11-28T10:00:00Z", "123456", code.take(8), onTalk = email != null && email in onTalkEmails)
        }

        override suspend fun removeInvitedUser(user: String): Boolean = removedByInviter.add(device.user to user)

        override suspend fun waitingInvites(): List<WaitingInvite> =
            invites.filterValues { it == device.user }.keys.reversed().map { WaitingInvite(it.take(8), inviteEmails[it], 0L, 1_795_860_000_000L) }

        override suspend fun cancelInvite(id: String): Boolean {
            val code = invites.keys.firstOrNull { it.take(8) == id && invites[it] == device.user } ?: return false
            invites.remove(code)
            return true
        }

        override suspend fun groups(): List<ServerGroup> =
            groups.values.filter { device.user in it.members || device.user in it.invited }.map { it.toServer() }

        override suspend fun createGroup(): ServerGroup {
            val g = FakeGroup("g${nextId++}".padEnd(32, '0'), device.user, mutableListOf(device.user))
            groups[g.id] = g
            announceGroup(g, device)
            return g.toServer()
        }

        override suspend fun inviteToGroup(group: String, user: String): ServerGroup {
            val g = groupOf(group, device.user)
            if (g.owner != device.user) throw ApiException(ApiCodes.NOT_OWNER, "not owner")
            if (blocked(user, device.user)) throw ApiException(ApiCodes.BLOCKED, "blocked")
            if (user !in g.members && user !in g.invited) g.invited += user
            announceGroup(g, device)
            return g.toServer()
        }

        override suspend fun acceptGroupInvite(group: String): ServerGroup {
            val g = groupOf(group, device.user)
            if (device.user !in g.invited) throw ApiException(ApiCodes.NOT_INVITED, "not invited")
            g.invited -= device.user
            g.members += device.user
            announceGroup(g, device)
            return g.toServer()
        }

        override suspend fun leaveGroup(group: String): Boolean {
            val g = groupOf(group, device.user)
            if (g.owner == device.user) throw ApiException("OWNER_CANT_LEAVE", "owner")
            g.members -= device.user
            g.invited -= device.user
            announceGroup(g, device, listOf(device.user))
            return true
        }

        override suspend fun removeFromGroup(group: String, user: String): ServerGroup {
            val g = groupOf(group, device.user)
            if (g.owner != device.user) throw ApiException(ApiCodes.NOT_OWNER, "not owner")
            g.members -= user
            g.invited -= user
            announceGroup(g, device, listOf(user))
            return g.toServer()
        }

        override suspend fun deleteGroup(group: String): Boolean {
            val g = groupOf(group, device.user)
            if (g.owner != device.user) throw ApiException(ApiCodes.NOT_OWNER, "not owner")
            groups.remove(group)
            announceGroup(FakeGroup(g.id, g.owner, mutableListOf()), device, g.members + g.invited)
            return true
        }

        override suspend fun acceptInvite(code: String): InvitePairing {
            val inviter = invites[code] ?: throw InviteRefusedException("INVALID_CODE")
            if (inviter == device.user) throw InviteRefusedException("OWN_INVITE")
            invites.remove(code)
            return InvitePairing(inviter, newToken(inviter))
        }
    }

    /** A pairing token of [user], as pairingToken and redeeming an invite make. */
    fun newToken(user: String): String {
        val token = "token${nextId++}".padEnd(22, 'x')
        tokens[token] = user
        return token
    }

    private fun announce(type: Int, about: String, payload: ByteArray, to: String) {
        for (device in keys.keys.filter { it.user == to }) {
            enqueue(Envelope(id = "e${nextId++}", senderUser = about, recipientUser = to, recipientDevice = device.device, type = type, ciphertext = payload))
        }
    }

    /** Users whose GROUP_CHANGED envelopes are held back (a slow phone) until [releaseGroupChanged]. */
    val holdGroupChanged = mutableSetOf<String>()
    private val heldGroupChanged = mutableListOf<Envelope>()

    fun releaseGroupChanged() {
        holdGroupChanged.clear()
        heldGroupChanged.toList().also { heldGroupChanged.clear() }.forEach(::enqueue)
    }

    private fun enqueue(envelope: Envelope) {
        if (envelope.type == EnvelopeType.GROUP_CHANGED && envelope.recipientUser in holdGroupChanged) {
            heldGroupChanged += envelope
            return
        }
        val to = DeviceAddress(envelope.recipientUser, envelope.recipientDevice)
        queues.getOrPut(to) { mutableListOf() } += envelope
        connections[to]?.deliver(envelope)
    }

    // --- Arrival watches (the server's docs/messaging.md, "Arrival watches"; 2026-12-17) ------------------------------

    /** A device's watch on [peer] one to one, or on [group]. */
    data class Watch(val asker: DeviceAddress, val peer: String, val group: String)

    /** The newest envelope a sender queued for a device in a conversation, and whether the device took it. */
    private class Arrival(val id: String, val at: Long, var taken: Boolean)

    /** By (recipient device, sender user, conversation: "" one to one, else the group). */
    private val arrivals = mutableMapOf<Triple<DeviceAddress, String, String>, Arrival>()
    val watches = mutableSetOf<Watch>()
    /** Every ARRIVED the server made, in order. */
    val arrivedTold = mutableListOf<Envelope>()
    /** Each watchArrival call: the device, its peer or group, and on. */
    val watchCalls = mutableListOf<Triple<DeviceAddress, String, Boolean>>()
    /** False: a server from before watchArrival (a GraphQL validation error). */
    var watchesKnown = true
    /** The next watchArrival calls fail as an unreachable server does. */
    var watchFails = 0

    private fun recordArrival(to: DeviceAddress, sender: String, conv: String, id: String, at: Long) {
        if (to.user != sender) arrivals[Triple(to, sender, conv)] = Arrival(id, at, false)
    }

    private fun mayWatch(w: Watch): String? {
        if (w.group.isNotEmpty()) return if (groups[w.group]?.members?.contains(w.asker.user) == true) null else ApiCodes.NOT_MEMBER
        if (identityKeys[w.peer] == null && active(w.peer).isEmpty()) return ApiCodes.UNKNOWN_USER
        if (blocked(w.asker.user, w.peer)) return ApiCodes.BLOCKED
        if (setOf(w.asker.user, w.peer) !in pairs && !shareGroup(w.asker.user, w.peer)) return ApiCodes.NOT_PAIRED
        return null
    }

    /** Some device of [user] took the newest of [sender]'s envelopes for any of its devices in [conv]. */
    private fun arrived(sender: String, user: String, conv: String): Boolean {
        val rows = arrivals.filterKeys { it.first.user == user && it.second == sender && it.third == conv }.values
        val newest = rows.maxOfOrNull { it.at } ?: return false
        return rows.any { it.taken && it.at == newest }
    }

    private fun lookAt(w: Watch) {
        if (mayWatch(w) != null) {
            watches -= w
            return
        }
        val targets = if (w.group.isEmpty()) listOf(w.peer) else groups.getValue(w.group).members.filter { it != w.asker.user }
        val conv = w.group
        if (!targets.all { arrived(w.asker.user, it, conv) }) return
        if (!watches.remove(w)) return
        val told = Envelope(id = "e${nextId++}", senderUser = w.peer, recipientUser = w.asker.user, recipientDevice = w.asker.device,
            type = EnvelopeType.ARRIVED, group = w.group, serverTimestamp = 1_000_001L + nextId)
        arrivedTold += told
        enqueue(told)
    }

    /** [device] took [ids]: the watches on what it took are looked at. */
    private fun ack(device: DeviceAddress, ids: List<String>) {
        val queue = queues[device] ?: return
        val took = queue.filter { it.id in ids }
        queue.removeAll(took)
        for (e in took) {
            val conv = e.group
            val row = arrivals[Triple(device, e.senderUser, conv)]?.takeIf { it.id == e.id } ?: continue
            row.taken = true
            watches.filter { it.asker.user == e.senderUser && (if (conv.isEmpty()) it.group.isEmpty() && it.peer == device.user else it.group == conv) }
                .forEach(::lookAt)
        }
    }

    /** Users every 1:1 Send to is refused (a phone out of reach), until taken out. */
    val refuseSendsTo = mutableSetOf<String>()

    fun send(from: DeviceAddress, send: Send): SendResult {
        sends++
        fun result(status: Int, detail: String = "") = SendResult(send.clientId, status, detail = detail)
        if (send.group.isEmpty() && send.envelopes.any { it.recipientUser in refuseSendsTo }) return result(SendStatus.BLOCKED)
        // PROVISIONING goes alone, to another enrolled device of the sender's own user, which may have no keys yet.
        if (send.envelopes.any { it.type == EnvelopeType.PROVISIONING }) {
            val e = send.envelopes.singleOrNull()
            if (e == null || e.recipientUser != from.user || e.recipientDevice == from.device) return result(SendStatus.INVALID)
            val id = "e${nextId++}"
            enqueue(e.copy(id = id, senderUser = from.user, senderDevice = from.device, serverTimestamp = 1_000_000L + nextId))
            return SendResult(send.clientId, SendStatus.ACCEPTED, envelopeIds = listOf(id))
        }
        if (send.group.isNotEmpty()) return sendGroup(from, send)
        val others = send.envelopes.map { it.recipientUser }.filter { it != from.user }.toSet()
        if (send.envelopes.isEmpty() || others.size > 1) return result(SendStatus.INVALID)
        val other = others.firstOrNull()
        if (other != null) {
            if (identityKeys[other] == null && active(other).isEmpty()) return result(SendStatus.UNKNOWN_USER)
            if (blocked(from.user, other)) return result(SendStatus.BLOCKED)
            if (setOf(from.user, other) !in pairs && !shareGroup(from.user, other)) {
                val token = send.envelopes.filter { it.recipientUser == other }.map { it.routingToken }.toSet().singleOrNull()
                if (token == null || tokens[token] != other || tokenRequesters[token].let { it != null && it != from.user }) {
                    return result(SendStatus.NOT_PAIRED)
                }
            }
        }
        val want = (other?.let { u -> active(u).keys.map { DeviceAddress(u, it) } }.orEmpty() +
            active(from.user).keys.filter { it != from.device }.map { DeviceAddress(from.user, it) }).toSet()
        val got = send.envelopes.map { DeviceAddress(it.recipientUser, it.recipientDevice) }.toSet()
        val staleRegistration = send.envelopes.any { e ->
            e.recipientRegistrationId != 0 && keys[DeviceAddress(e.recipientUser, e.recipientDevice)]?.registrationId != e.recipientRegistrationId
        }
        if (want != got || staleRegistration) {
            return SendResult(
                send.clientId, SendStatus.STALE_DEVICES,
                devices = listOfNotNull(other, from.user).map { u -> UserDevices(u, active(u).map { (n, r) -> ActiveDevice(n, r) }) },
            )
        }
        if (other != null && setOf(from.user, other) !in pairs && !shareGroup(from.user, other)) {
            val token = send.envelopes.first { it.recipientUser == other }.routingToken
            tokens.remove(token)
            pending.getOrPut(setOf(from.user, other)) { mutableSetOf() }
        }
        // One time for the whole Send, as the server's (and said back in the result).
        val at = clock?.invoke() ?: (1_000_001L + nextId)
        val ids = send.envelopes.map { e ->
            val id = "e${nextId++}"
            if (!send.ephemeral) recordArrival(DeviceAddress(e.recipientUser, e.recipientDevice), from.user, "", id, at)
            enqueue(e.copy(id = id, senderUser = from.user, senderDevice = from.device, routingToken = "", recipientRegistrationId = 0, serverTimestamp = at))
            id
        }
        pushKinds += send.pushKind
        if (send.pushKind == PushKind.WARM) wokeSaving = send.wakeSaving
        pushUsers += send.pushUser
        ephemeral += send.ephemeral
        accepted += send
        return SendResult(send.clientId, SendStatus.ACCEPTED, envelopeIds = ids, serverTimestamp = at)
    }

    /** The group Sends accepted, in order: each envelope copied to every member device but the sender's. */
    val groupSends = mutableListOf<Send>()

    private fun sendGroup(from: DeviceAddress, send: Send): SendResult {
        val g = groups[send.group]
        if (g == null || from.user !in g.members) return SendResult(send.clientId, SendStatus.NOT_MEMBER)
        val e = send.envelopes.singleOrNull()
        if (e == null || e.type != EnvelopeType.SENDER_KEY_MESSAGE || e.recipientUser.isNotEmpty()) return SendResult(send.clientId, SendStatus.INVALID)
        val targets = g.members.filter { it == from.user || !blocked(from.user, it) }.sorted().associateWith { u ->
            active(u).filterKeys { !(u == from.user && it == from.device) }
        }
        val named = send.groupDevices.flatMap { u -> u.devices.map { DeviceAddress(u.user, it.deviceNumber) to it.registrationId } }
        val want = targets.flatMap { (u, d) -> d.keys.map { DeviceAddress(u, it) } }.toSet()
        val stale = named.map { it.first }.toSet() != want || named.size != want.size ||
            named.any { (a, r) -> r != 0 && targets[a.user]?.get(a.device) != r }
        if (stale) {
            return SendResult(send.clientId, SendStatus.STALE_DEVICES, devices = targets.map { (u, d) -> UserDevices(u, d.map { (n, r) -> ActiveDevice(n, r) }) })
        }
        groupSends += send
        val at = clock?.invoke() ?: (1_000_001L + nextId)
        val ids = want.sortedBy { it.toString() }.map { to ->
            val id = "e${nextId++}"
            if (!send.ephemeral) recordArrival(to, from.user, g.id, id, at)
            enqueue(e.copy(id = id, senderUser = from.user, senderDevice = from.device, recipientUser = to.user, recipientDevice = to.device, group = g.id, serverTimestamp = at))
            id
        }
        pushKinds += send.pushKind
        if (send.pushKind == PushKind.WARM) wokeSaving = send.wakeSaving
        pushUsers += send.pushUser
        ephemeral += send.ephemeral
        accepted += send
        return SendResult(send.clientId, SendStatus.ACCEPTED, envelopeIds = ids, serverTimestamp = at)
    }

    // --- Talk (the server's docs/messaging.md, "Talk"), one to one and in groups ------------------------------------

    /** A talker's floor: [peer] one to one, else [group]. */
    class Floor(val id: String, val talker: DeviceAddress, val peer: String, val group: String = "", val urgent: Boolean = false)

    /**
     * The floors held now, by conversation and talker: each talker a floor of their own, so everyone may talk at once,
     * one to one and in a group (the real server since 2026-11-25, hen); BUSY only for the same user's other burst.
     */
    val floors = mutableMapOf<String, Floor>()

    /** One floor for the whole conversation, as the server was before 2026-11-25 (BUSY while anyone else talks). */
    var oneFloorPerConversation = false

    private fun conversation(from: String, start: TalkStart) =
        if (start.group.isNotEmpty()) "#${start.group}" else listOf(from, start.peer).sorted().joinToString("|")

    private fun floorKey(from: String, start: TalkStart) =
        if (oneFloorPerConversation) conversation(from, start) else conversation(from, start) + "/" + from

    /** Who hears [floor]: the other side (every other member, in a group) and the talker's own other devices. */
    private fun hearers(floor: Floor): List<DeviceAddress> {
        val others = if (floor.group.isNotEmpty()) groups[floor.group]?.members.orEmpty().filter { it != floor.talker.user }.flatMap { devicesOf(it) }
        else devicesOf(floor.peer)
        return others + devicesOf(floor.talker.user).filter { it != floor.talker }
    }

    /** [floor]'s conversation as [to] sees it: the other user, one to one; the group's frames carry the group. */
    private fun stateFor(to: DeviceAddress, floor: Floor, event: Int, reason: Int = TalkEndReason.RELEASED) =
        TalkState(
            event, floor.id, floor.talker.user, floor.talker.device,
            peer = if (floor.group.isNotEmpty()) "" else if (to.user == floor.talker.user) floor.peer else floor.talker.user,
            group = floor.group, endReason = if (event == TalkEvent.ENDED) reason else 0,
            urgent = event == TalkEvent.STARTED && floor.urgent,
        )

    /** Each clip's records, as GET /blob answers them; and whether its last segment came. */
    val clips = mutableMapOf<String, MutableList<ByteArray>>()
    val completeClips = mutableSetOf<String>()

    /** Uploaded files (PUT /blob). */
    val files = mutableMapOf<String, ByteArray>()
    val talkAcks = mutableListOf<Pair<DeviceAddress, String>>()
    val talkStates = mutableListOf<Pair<DeviceAddress, TalkState>>()

    /** Forwarded segments are dropped (a slow phone), so it reads the clip over /blob. */
    var dropForwarded = false

    /** Talk states are lost on the way (a dropped connection's frames). */
    var dropTalkStates = false

    private fun frame(to: DeviceAddress, kind: FrameKind) {
        if (dropTalkStates && kind is TalkStateFrame) return
        if (kind is TalkStateFrame) talkStates += to to kind.talkState
        connections[to]?.incoming?.trySend(Frames.encode(Frame(kind)))
    }

    private fun devicesOf(user: String) = connections.keys.filter { it.user == user }

    /** Every start a phone asked a floor with, in order (answered or not). */
    val talkStarts = mutableListOf<String>()

    /** Starts held back (a slow answer) while true: [answerHeldStarts] takes them, in order. */
    var holdStarts = false
    private val heldStarts = mutableListOf<Pair<DeviceAddress, TalkStart>>()

    fun answerHeldStarts() {
        holdStarts = false
        val held = heldStarts.toList()
        heldStarts.clear()
        held.forEach { (from, start) -> talkStart(from, start) }
    }

    /** A phone's send of a start doesn't return until this completes (a stalled connection). */
    var stallStarts: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    /** This many of the next TalkEnds are lost on the way: their floor stays held. */
    var loseTalkEnds = 0

    private fun talkStart(from: DeviceAddress, start: TalkStart) {
        if (start.burstId !in talkStarts) talkStarts += start.burstId
        if (holdStarts) {
            heldStarts += from to start
            return
        }
        val key = floorKey(from.user, start)
        val held = floors[key]
        val group = groups[start.group]
        when {
            start.group.isNotEmpty() && (group == null || from.user !in group.members) ->
                frame(from, TalkStateFrame(TalkState(TalkEvent.REFUSED, start.burstId, refusal = SendStatus.NOT_PAIRED)))
            start.group.isEmpty() && (start.peer.isEmpty() || setOf(from.user, start.peer) !in pairs) ->
                frame(from, TalkStateFrame(TalkState(TalkEvent.REFUSED, start.burstId, refusal = SendStatus.NOT_PAIRED)))
            held != null && held.id != start.burstId -> frame(from, TalkStateFrame(TalkState(TalkEvent.BUSY, start.burstId, held.talker.user, held.talker.device, peer = start.peer, group = start.group)))
            else -> {
                val floor = Floor(start.burstId, from, start.peer, start.group, start.urgent)
                floors[key] = floor
                clips.getOrPut(start.burstId) { mutableListOf() }
                frame(from, TalkStateFrame(TalkState(TalkEvent.GRANTED, start.burstId, from.user, from.device, peer = start.peer, group = start.group)))
                for (d in hearers(floor)) frame(d, TalkStateFrame(stateFor(d, floor, TalkEvent.STARTED)))
            }
        }
    }

    /** Each segment's ciphertext size, as the server would check it (16 KB). */
    val segmentSizes = mutableListOf<Int>()

    /** Segments the server refused, as the real one does: out of order or with a gap. */
    val segmentRefusals = mutableListOf<Int>()
    private val nextSegment = HashMap<String, Int>()

    private fun clipSegment(from: DeviceAddress, segment: ClipSegment) {
        segmentSizes += segment.ciphertext.size
        val (key, floor) = floors.entries.firstOrNull { it.value.id == segment.burstId && it.value.talker == from }?.toPair() ?: return
        val next = nextSegment[segment.burstId] ?: 0
        if (segment.index != next) {
            segmentRefusals += segment.index
            frame(from, TalkStateFrame(TalkState(TalkEvent.REFUSED, segment.burstId, refusal = SendStatus.INVALID)))
            return
        }
        nextSegment[segment.burstId] = next + 1
        clips.getValue(segment.burstId) += com.chencohen.ptt.talk.ClipRecords.record(segment.index, segment.last, segment.ciphertext)
        if (!dropForwarded) for (d in hearers(floor)) frame(d, ClipSegmentFrame(segment))
        if (segment.last) {
            completeClips += segment.burstId
            endFloor(key)
        }
    }

    private fun endFloor(key: String) {
        val floor = floors.remove(key) ?: return
        for (d in hearers(floor) + floor.talker) frame(d, TalkStateFrame(stateFor(d, floor, TalkEvent.ENDED)))
    }

    fun blobs(device: DeviceAddress): com.chencohen.ptt.talk.BlobApi = object : com.chencohen.ptt.talk.BlobApi {
        override suspend fun read(id: String, onBytes: suspend (ByteArray) -> Unit) {
            files[id]?.let { return onBytes(it) }
            val records = clips[id] ?: throw com.chencohen.ptt.talk.BlobException(404, "no such blob")
            records.toList().forEach { onBytes(it) }
        }

        override suspend fun put(id: String, peer: String?, group: String?, bytes: ByteArray) {
            if (peer != null && setOf(device.user, peer) !in pairs) throw com.chencohen.ptt.talk.BlobException(403, "not paired")
            // As the server: a burst's id is its clip blob, which takes segments, never an upload.
            if (id in talkStarts || id in clips) throw com.chencohen.ptt.talk.BlobException(400, "upload broke off")
            files[id] = bytes
            shares.getOrPut(id) { mutableSetOf() } += (group ?: peer.orEmpty())
        }

        override suspend fun readFrom(id: String, offset: Long, follow: Boolean, onBytes: suspend (ByteArray) -> Unit) {
            val bytes = files[id] ?: throw com.chencohen.ptt.talk.BlobException(404, "no such blob")
            if (offset < bytes.size) onBytes(bytes.copyOfRange(offset.toInt(), bytes.size))
        }

        override suspend fun putPiece(id: String, peer: String?, group: String?, keepMedia: Boolean, total: Long, offset: Long, bytes: ByteArray): Long {
            if (peer != null && setOf(device.user, peer) !in pairs) throw com.chencohen.ptt.talk.BlobException(403, "not paired")
            val have = files[id] ?: ByteArray(0)
            if (offset != have.size.toLong()) return have.size.toLong()
            // The network broken off from here (a test of an upload that goes on later): what arrived is kept.
            if (have.size + bytes.size > breakUploadsAt) {
                val fits = (breakUploadsAt - have.size).toInt().coerceIn(0, bytes.size)
                files[id] = have + bytes.copyOf(fits)
                putBytes += fits
                throw com.chencohen.ptt.talk.BlobException(502, "broken off")
            }
            putBytes += bytes.size
            if (have.size + bytes.size > total) throw com.chencohen.ptt.talk.BlobException(413, "too large")
            files[id] = have + bytes
            owners[id] = device.user
            shares.getOrPut(id) { mutableSetOf() } += (group ?: peer.orEmpty())
            kept[id] = keepMedia
            return offset + bytes.size
        }

        override suspend fun putMediaPiece(id: String, peer: String?, group: String?, keepDays: Int, only: Boolean, total: Long, offset: Long, bytes: ByteArray): Long =
            putPiece(id, peer, group, true, total, offset, bytes).also {
                keptDays[id] = keepDays
                if (only) onlyCopies += id
            }

        override suspend fun putLive(id: String, peer: String?, group: String?, offset: Long, bytes: ByteArray, last: Boolean): Long {
            if (peer != null && setOf(device.user, peer) !in pairs) throw com.chencohen.ptt.talk.BlobException(403, "not paired")
            if (liveDown) throw IllegalStateException("no network")
            val have = files[id] ?: ByteArray(0)
            if (offset != have.size.toLong() || id in wholeFilms) return have.size.toLong()
            files[id] = have + bytes
            if (last) wholeFilms += id
            shares.getOrPut(id) { mutableSetOf() } += (group ?: peer.orEmpty())
            return offset + bytes.size
        }

        override suspend fun state(id: String): com.chencohen.ptt.talk.BlobState? {
            if (liveDown) return null
            return files[id]?.let { com.chencohen.ptt.talk.BlobState(it.size.toLong(), id in wholeFilms) } ?: throw com.chencohen.ptt.talk.BlobException(404, "no such blob")
        }

        override suspend fun delete(id: String) {
            files.remove(id)
            shares.remove(id)
        }

        override suspend fun size(id: String): Long? = (files[id]?.size ?: clips[id]?.sumOf { it.size })?.toLong() ?: -1

        override suspend fun uploaded(id: String): Long? = files[id]?.size?.toLong() ?: -1

        override suspend fun share(id: String, peer: String?, group: String?): Boolean {
            if (id !in files) return false
            shareCalls += id
            shares.getOrPut(id) { mutableSetOf() } += (group ?: peer.orEmpty())
            return true
        }

        override suspend fun unshare(id: String, peer: String?, group: String?) {
            val left = shares[id] ?: return delete(id)
            left -= (group ?: peer.orEmpty())
            if (left.isEmpty()) delete(id)
        }
    }

    /** The live films (and their indexes) that ended, and whether none can be sent now. */
    val wholeFilms = mutableSetOf<String>()
    var liveDown = false

    /** Uploads break off once a blob would pass this many bytes (a test's broken network). */
    var breakUploadsAt: Long = Long.MAX_VALUE

    /** Every byte the server took in pieces (putPiece). */
    var putBytes: Long = 0

    /** The conversations each blob is readable in (its upload's and the shares'), and every share asked for. */
    val shares = mutableMapOf<String, MutableSet<String>>()
    val shareCalls = mutableListOf<String>()

    /** Whether each blob was uploaded as a shared original (?keep=media). */
    val kept = mutableMapOf<String, Boolean>()

    /** Who made each blob uploaded in pieces (myFiles). */
    val owners = mutableMapOf<String, String>()

    /** The blobs uploaded as the only copy (&only=true). */
    val onlyCopies = mutableSetOf<String>()

    /** The days each shared media blob was asked to be kept (&days=N). */
    val keptDays = mutableMapOf<String, Int>()

    /** Closes [device]'s connection with [code], as the server does on 4001 and 4003. */
    fun close(device: DeviceAddress, code: Int) {
        connections.remove(device)?.end(code)
    }

    fun connector(device: DeviceAddress): FrameConnector = FrameConnector {
        connections.remove(device)?.end(4001)
        Connection(device).also { c ->
            connections[device] = c
            if (batterySaver) c.incoming.trySend(Frames.encode(Frame(saversFor(device.user))))
            queues[device].orEmpty().forEach(c::deliver)
            c.incoming.trySend(Frames.encode(Frame(QueueEmptyFrame(QueueEmpty()))))
        }
    }

    private inner class Connection(val device: DeviceAddress) : FrameConnection {
        val incoming = Channel<ByteArray>(Channel.UNLIMITED)
        private var code: Int? = null

        fun deliver(envelope: Envelope) {
            incoming.trySend(Frames.encode(Frame(EnvelopeFrame(envelope))))
        }

        fun end(code: Int) {
            this.code = code
            incoming.close()
        }

        override suspend fun receive(): ByteArray? = incoming.receiveCatching().getOrNull()

        override suspend fun send(bytes: ByteArray) {
            when (val kind = Frames.decode(bytes)?.kind) {
                is AckFrame -> ack(device, kind.ack.ids)
                is SendFrame -> incoming.trySend(Frames.encode(Frame(SendResultFrame(send(device, kind.send)))))
                is TalkStartFrame -> {
                    stallStarts?.await()
                    talkStart(device, kind.talkStart)
                }
                is ClipSegmentFrame -> clipSegment(device, kind.clipSegment)
                is TalkAckFrame -> talkAcks += device to kind.talkAck.burstId
                is com.chencohen.ptt.relay.HearStateFrame -> {
                    stallHears?.await()
                    hears[device.user] = com.chencohen.ptt.talk.Hear.fromProto(kind.hearState.hear)
                }
                is com.chencohen.ptt.relay.SavingBatteryFrame -> {
                    check(batterySaver) { "an older server closes the connection on this frame" }
                    if (kind.savingBattery.saving) saving[device.user] = kind.savingBattery.connect else saving -= device.user
                    for ((d, c) in connections.toMap()) if (d.user != device.user) c.incoming.trySend(Frames.encode(Frame(saversFor(d.user))))
                }
                is TalkEndFrame -> if (loseTalkEnds > 0) loseTalkEnds-- else floors.entries.firstOrNull { it.value.id == kind.talkEnd.burstId && it.value.talker == device }?.let { endFloor(it.key) }
                else -> Unit
            }
        }

        override suspend fun close() {
            if (connections[device] === this) connections.remove(device)
            incoming.close()
        }

        override suspend fun closeCode(): Int? = code
    }

}
