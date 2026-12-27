package com.chencohen.ptt.messaging

import com.chencohen.ptt.backup.BackupFile
import com.chencohen.ptt.backup.BackupFileState
import com.chencohen.ptt.backup.BackupJournal
import com.chencohen.ptt.backup.BackupProblem
import com.chencohen.ptt.backup.BackupStatus
import com.chencohen.ptt.graphql.BackUpFilesMutation
import com.chencohen.ptt.graphql.BackupQuery
import com.chencohen.ptt.graphql.BackupStatesQuery
import com.chencohen.ptt.graphql.ConnectJournalMutation
import com.chencohen.ptt.graphql.DisconnectJournalMutation
import com.chencohen.ptt.graphql.PauseBackupMutation
import com.chencohen.ptt.graphql.fragment.BackupFields
import com.chencohen.ptt.graphql.type.BackupFileInput
import com.chencohen.ptt.graphql.type.BackupKind
import com.chencohen.ptt.graphql.type.BackupMessageInput
import com.chencohen.ptt.graphql.type.BackupOriginalInput
import com.chencohen.ptt.graphql.type.BackupPart
import com.apollographql.apollo.ApolloClient
import com.apollographql.apollo.api.ApolloResponse
import com.apollographql.apollo.api.Operation
import com.apollographql.apollo.api.Optional
import com.chencohen.ptt.crypto.PrekeyBundle
import com.chencohen.ptt.crypto.PublicPrekey
import com.chencohen.ptt.crypto.SignedPublicPrekey
import com.chencohen.ptt.graphql.AcceptInviteMutation
import com.chencohen.ptt.graphql.RequestPairMutation
import com.chencohen.ptt.graphql.UserByEmailQuery
import com.chencohen.ptt.graphql.BlockMutation
import com.chencohen.ptt.graphql.CreateInviteMutation
import com.chencohen.ptt.graphql.RemoveInvitedUserMutation
import com.chencohen.ptt.graphql.WaitingInvitesQuery
import com.chencohen.ptt.graphql.CancelInviteMutation
import com.chencohen.ptt.graphql.AmIAdminQuery
import com.chencohen.ptt.graphql.CreateEnrollmentLinkMutation
import com.chencohen.ptt.graphql.CreateLinkCodeMutation
import com.chencohen.ptt.graphql.AcceptGroupInviteMutation
import com.chencohen.ptt.graphql.CreateGroupMutation
import com.chencohen.ptt.graphql.DeleteGroupMutation
import com.chencohen.ptt.graphql.GroupsQuery
import com.chencohen.ptt.graphql.InviteToGroupMutation
import com.chencohen.ptt.graphql.LeaveGroupMutation
import com.chencohen.ptt.graphql.RemoveFromGroupMutation
import com.chencohen.ptt.graphql.fragment.GroupFields
import com.chencohen.ptt.graphql.PresenceQuery
import com.chencohen.ptt.graphql.RegisterPushMutation
import com.chencohen.ptt.graphql.SetPresenceVisibleMutation
import com.chencohen.ptt.graphql.ConfirmPairMutation
import com.chencohen.ptt.graphql.ContactsQuery
import com.chencohen.ptt.graphql.MyDevicesQuery
import com.chencohen.ptt.graphql.MyIdentityKeyQuery
import com.chencohen.ptt.graphql.RevokeMyDeviceMutation
import com.chencohen.ptt.graphql.PairingTokenMutation
import com.chencohen.ptt.graphql.PrekeyBundlesQuery
import com.chencohen.ptt.graphql.PrekeyCountQuery
import com.chencohen.ptt.graphql.ReplaceIdentityKeyMutation
import com.chencohen.ptt.graphql.UnblockMutation
import com.chencohen.ptt.graphql.WatchArrivalMutation
import com.chencohen.ptt.graphql.UnpairMutation
import com.chencohen.ptt.graphql.UploadPrekeysMutation
import com.chencohen.ptt.graphql.type.PairState
import com.chencohen.ptt.graphql.type.PrekeyInput
import com.chencohen.ptt.graphql.type.SignedPrekeyInput
import com.chencohen.ptt.graphql.type.UploadPrekeysInput
import com.chencohen.ptt.server.ServerHttp
import kotlin.io.encoding.Base64

/** How many one-time prekeys the server holds for this phone, and when to upload more. */
data class PrekeyCount(val oneTimePrekeys: Int, val oneTimeKyberPrekeys: Int, val refillBelow: Int)

/** An `uploadPrekeys` call: the identity, and what to add or replace (null: keep what the server has). */
internal class PrekeyUpload(
    val identityKey: ByteArray,
    val registrationId: Int,
    val signedPrekey: SignedPublicPrekey?,
    val kyberLastResort: SignedPublicPrekey?,
    val prekeys: List<PublicPrekey>,
    val kyberPrekeys: List<SignedPublicPrekey>,
)

/** `prekeyBundles`: the user's identity key as the server has it, and one bundle per active device. */
internal class Bundles(val user: String, val identityKey: ByteArray, val devices: List<PrekeyBundle>)

/** Who has an email on the server (`userByEmail`). */
class FoundUser(val user: String, val displayName: String?, val paired: Boolean)

/** A paired user as the server lists it (`contacts`). */
internal class ServerContact(
    val user: String,
    val identityKey: ByteArray?,
    val since: String,
    val blocked: Boolean,
    val devices: Map<Int, Int>,
    /** The name they gave for themselves when they joined by an invite; null otherwise. */
    val displayName: String? = null,
)

internal class ServerContacts(val contacts: List<ServerContact>, val blocked: List<String>)

/** A LiveKit access token from talkToken or callToken: its room, the identity "user.device", the path on the server. */
class LiveToken(val token: String, val room: String, val identity: String, val path: String, val expiresAt: String)

/** A GraphQL error the server answered with; [code] is its `extensions.code` (docs/messaging.md). */
class ApiException(val code: String?, message: String) : Exception(message)

/** The server's error codes the phone acts on. */
internal object ApiCodes {
    const val MISSING_KEYS = "MISSING_KEYS"
    const val IDENTITY_KEY_MISMATCH = "IDENTITY_KEY_MISMATCH"
    const val OTHER_DEVICES_ACTIVE = "OTHER_DEVICES_ACTIVE"
    const val UNKNOWN_USER = "UNKNOWN_USER"
    const val NOT_PAIRED = "NOT_PAIRED"
    const val BLOCKED = "BLOCKED"
    const val NO_PAIRING = "NO_PAIRING"
    const val RATE_LIMITED = "RATE_LIMITED"
    const val NOT_ENROLLED = "NOT_ENROLLED"
    const val NOT_ADMIN = "NOT_ADMIN"
    const val NO_GROUP = "NO_GROUP"
    const val NOT_OWNER = "NOT_OWNER"
    const val NOT_MEMBER = "NOT_MEMBER"
    const val NOT_INVITED = "NOT_INVITED"
    const val GROUP_FULL = "GROUP_FULL"
    const val TOO_MANY_GROUPS = "TOO_MANY_GROUPS"
}

/** A group as the server lists it (`groups`): who is in it, only to route. */
internal class ServerGroup(val id: String, val owner: String, val members: List<String>, val invited: List<String>, val createdAt: String)

/** The keys, pairing and contacts part of the server's API; [ApolloMessagingApi] in the app, a fake in tests. */
internal interface MessagingApi {
    /** `me.identityKey`: the user's identity key on the server; null before any of its phones uploaded one. */
    suspend fun myIdentityKey(): ByteArray?

    suspend fun uploadPrekeys(upload: PrekeyUpload): PrekeyCount

    suspend fun prekeyCount(): PrekeyCount

    suspend fun prekeyBundles(user: String, routingToken: String?): Bundles

    suspend fun replaceIdentityKey(identityKey: ByteArray): Boolean

    /** A pairing token and when it expires (RFC 3339). */
    suspend fun pairingToken(): Pair<String, String>

    /**
     * Gives the server this device's FCM token (null: none), whether it shows notifications, and whether the app is a
     * test build, which the server pushes for main's new test build (registerPush).
     */
    suspend fun registerPush(token: String?, notificationsEnabled: Boolean, testBuild: Boolean): Boolean

    suspend fun setPresenceVisible(visible: Boolean): Boolean

    suspend fun setHearVisible(visible: Boolean): Boolean

    /** Whether each contact is online, and when last seen (milliseconds; null when unknown or hidden). */
    suspend fun presence(users: List<String>): List<UserPresence>

    /** An enrollment code for another phone of this user (createLinkCode) and when it expires (RFC 3339). */
    suspend fun createLinkCode(): Pair<String, String>

    /** `me.admin`: this user is one of the server's admins, who may make enrollment links for others. */
    suspend fun amIAdmin(): Boolean

    /** An enrollment code for another user, from an admin's phone (createEnrollmentLink), and when it expires. */
    suspend fun createEnrollmentLink(user: String): Pair<String, String>

    /** The user on the server with [email] (userByEmail), or null: nobody has it, or it is this user's own. */
    suspend fun userByEmail(email: String): FoundUser?

    /** A pairing token of [user] made for this user (requestPair), to ask them to pair without meeting, and when it expires. */
    suspend fun requestPair(user: String): Pair<String, String>

    /** True when the pair is made (`PAIRED`), false while the other user hasn't confirmed (`WAITING`). */
    suspend fun confirmPair(user: String): Boolean

    suspend fun unpair(user: String): Boolean

    suspend fun block(user: String): Boolean

    suspend fun unblock(user: String): Boolean

    suspend fun contacts(): ServerContacts

    /**
     * An invite from this user (for [email] when not null), with the friend's [name] as typed (or null), working
     * [hours] (null: the server's 7 days).
     */
    suspend fun createInvite(email: String?, name: String?, hours: Int?): CreatedInvite

    /** Takes out [user], who joined by this user's invite in the last 7 days ("Not Dana? Remove"). */
    suspend fun removeInvitedUser(user: String): Boolean

    /** Redeems an invite on this enrolled phone: the inviter's pairing token. */
    suspend fun acceptInvite(code: String): InvitePairing

    /** This user's invites waiting to be used, newest first. */
    suspend fun waitingInvites(): List<WaitingInvite>

    /** Stops waiting invite [id] from working; false if there was none. */
    suspend fun cancelInvite(id: String): Boolean

    // Groups (the server's docs/messaging.md, "Groups").
    suspend fun groups(): List<ServerGroup>

    suspend fun createGroup(): ServerGroup

    suspend fun inviteToGroup(group: String, user: String): ServerGroup

    suspend fun acceptGroupInvite(group: String): ServerGroup

    /** Leaves the group, or declines its invitation. */
    suspend fun leaveGroup(group: String): Boolean

    suspend fun removeFromGroup(group: String, user: String): ServerGroup

    suspend fun deleteGroup(group: String): Boolean

    /**
     * "Tell me when" › It arrives, on the server (watchArrival, 2026-12-17): sets ([on]) or cancels this device's
     * one-time watch on [peer] or [group]; the server answers with an ARRIVED envelope once what this user sent there
     * was taken. A server from before it answers with a GraphQL validation error ([ApiException]).
     */
    suspend fun watchArrival(peer: String?, group: String?, on: Boolean): Boolean =
        throw ApiException("GRAPHQL_VALIDATION_FAILED", "Cannot query field \"watchArrival\" on type \"Mutation\".")

    /** The server has LiveKit beside it (`serverInfo.liveTalk`). */
    suspend fun liveTalk(): Boolean = false

    /** A LiveKit token for the conversation's talk room (phase 5b); LIVE_OFF without LiveKit. */
    suspend fun talkToken(peer: String?, group: String?): LiveToken = throw ApiException("LIVE_OFF", "No live talk")

    /** Deletes the push buffer [id] the server kept for someone away (its talker only); NOT_FOUND when there is none. */
    suspend fun deleteTalkBuffer(id: String): Boolean = false

    /** A LiveKit token for [call]'s own room (phase 6). */
    suspend fun callToken(call: String, peer: String?, group: String?): LiveToken = throw ApiException("LIVE_OFF", "No live talk")

    /** recordCall / stopRecordingCall: the server keeps [call] from now, or stops; whether it keeps it now. */
    suspend fun recordCall(call: String, peer: String?, group: String?, on: Boolean): Boolean = false

    /** logCallEvent: an event (base64, sealed with the call's key) into the kept call's log. */
    suspend fun logCallEvent(call: String, peer: String?, group: String?, event: String): Boolean = false

    /** callRecording: the kept call's tracks this user may read (none when it wasn't kept or they weren't in it). */
    suspend fun callRecording(call: String, peer: String?, group: String?): KeptCall = KeptCall(false, emptyList())

    /** devices: this user's phones that aren't revoked, with when each last reached the server. */
    suspend fun myDevices(): List<OwnDevice> = emptyList()

    /** myFiles: the files this user made that the server keeps, the biggest first. */
    suspend fun myFiles(): List<StoredFile> = emptyList()

    /**
     * The account kept in the user's own Journal (Settings › Backup): how it is. A server from before it answers with a
     * GraphQL validation error ([ApiException]), as to the rest of these.
     */
    suspend fun backup(): BackupStatus = throw noBackup()

    /** How far the server is with files it was asked for, by [BackupFile.id]; one it doesn't know is left out. */
    suspend fun backupStates(ids: List<String>): Map<String, BackupFileState> = throw noBackup()

    /** Connects the account to the Journal that made [link] (`ptt://journal?…`). */
    suspend fun connectJournal(link: String): BackupStatus = throw noBackup()

    suspend fun disconnectJournal(): BackupStatus = throw noBackup()

    suspend fun pauseBackup(paused: Boolean): BackupStatus = throw noBackup()

    /** Gives the server the keys of [files] (at most 100), to hand them to Journal. */
    suspend fun backUpFiles(files: List<BackupFile>): Map<String, BackupFileState> = throw noBackup()

    /** revokeMyDevice: the server's `RevokeMyDeviceResult` (REVOKED, NOT_FOUND or CURRENT_DEVICE). */
    suspend fun revokeMyDevice(deviceNumber: Int): String = "NOT_FOUND"
}

private fun noBackup() = ApiException("GRAPHQL_VALIDATION_FAILED", "Cannot query field \"backup\" on type \"Query\".")

/**
 * One of this user's phones (Settings › Your devices): its number, the name it enrolled with, when it enrolled and when
 * it last reached the server (milliseconds; [lastSeenAt] null when it never has), whether it is this phone, and where
 * its key is kept (`KeyProtection`: STRONGBOX, TEE, SECURE_ENCLAVE or SOFTWARE).
 */
data class OwnDevice(
    val deviceNumber: Int,
    val name: String,
    val registeredAt: Long?,
    val lastSeenAt: Long?,
    val current: Boolean,
    val keyProtection: String,
)

/**
 * A file this user made that the server keeps (myFiles): its blob id and size, when it was made (RFC 3339), the
 * conversations it can be read in (users and group ids), whether it is a shared original, and whether it is the only
 * copy (the phone kept none, so the server never deletes it to make room).
 */
data class StoredFile(val id: String, val size: Long, val createdAt: String, val peers: List<String>, val groups: List<String>, val media: Boolean, val only: Boolean)

/** A call the server kept (callRecording): whether it is kept now, and each participant's audio and video. */
data class KeptCall(val recording: Boolean, val tracks: List<KeptTrack>)

/**
 * One participant's stream in a kept call: read with GET /blob/[blob]; its records' times count from
 * [recordingStartedAt] (RFC 3339).
 */
data class KeptTrack(
    val blob: String,
    val identity: String,
    val kind: String,
    val codec: String,
    val recordingStartedAt: String,
    val size: Int,
    val complete: Boolean,
)

/** A contact online now, or when last connected ([lastSeen], milliseconds; null when unknown or hidden). */
data class UserPresence(
    val user: String,
    val online: Boolean,
    val lastSeen: Long?,
    /** While online: whether they can hear talk now (2026-11-25, hen); UNKNOWN when not said or hidden. */
    val hear: com.chencohen.ptt.talk.Hear = com.chencohen.ptt.talk.Hear.UNKNOWN,
)

/**
 * A new invite: its [code] (for the link), when it expires (RFC 3339), and its [passcode], the six digits this phone
 * sends beside the link.
 */
/** [onTalk]: the email has a user here already ("Dana is already on Talk": opening the invite signs her back in). */
internal class CreatedInvite(val code: String, val expiresAt: String, val passcode: String, val id: String = "", val onTalk: Boolean = false)

/** An invite of this user's that nobody used yet: who it is for (null: anyone with the link), made and ending (ms). */
data class WaitingInvite(val id: String, val email: String?, val createdAt: Long, val expiresAt: Long)

/** What redeeming an invite gave: the inviter, and their pairing token (null when the server couldn't make one). */
internal class InvitePairing(val inviter: String, val token: String?)

/** acceptInvite was turned down; [reason] is the server's `InviteRejectedReason`. */
class InviteRefusedException(val reason: String) : Exception("Invite refused: $reason")

/** [MessagingApi] over the app's mTLS GraphQL client (and its finder, which follows the server to a new address). */
internal class ApolloMessagingApi(private val http: ServerHttp) : MessagingApi {
    private suspend fun <D : Operation.Data> run(block: suspend (ApolloClient) -> ApolloResponse<D>): D {
        val response = http.graphql(block) ?: throw ApiException(ApiCodes.NOT_ENROLLED, "This phone isn't registered")
        response.exception?.let { throw it }
        response.errors?.firstOrNull()?.let { error ->
            throw ApiException(error.extensions?.get("code") as? String, error.message)
        }
        return response.data ?: throw ApiException(null, "The server answered nothing")
    }

    override suspend fun myIdentityKey(): ByteArray? =
        run { it.query(MyIdentityKeyQuery()).execute() }.me.identityKey?.let(Base64::decode)

    override suspend fun uploadPrekeys(upload: PrekeyUpload): PrekeyCount {
        val input = UploadPrekeysInput(
            identityKey = Base64.encode(upload.identityKey),
            registrationId = upload.registrationId,
            signedPrekey = Optional.presentIfNotNull(upload.signedPrekey?.toInput()),
            kyberLastResortPrekey = Optional.presentIfNotNull(upload.kyberLastResort?.toInput()),
            oneTimePrekeys = Optional.presentIfNotNull(upload.prekeys.takeIf { it.isNotEmpty() }?.map { PrekeyInput(it.keyId, Base64.encode(it.publicKey)) }),
            oneTimeKyberPrekeys = Optional.presentIfNotNull(upload.kyberPrekeys.takeIf { it.isNotEmpty() }?.map { it.toInput() }),
        )
        val count = run { it.mutation(UploadPrekeysMutation(input)).execute() }.uploadPrekeys
        return PrekeyCount(count.oneTimePrekeys, count.oneTimeKyberPrekeys, count.refillBelow)
    }

    override suspend fun prekeyCount(): PrekeyCount {
        val count = run { it.query(PrekeyCountQuery()).execute() }.prekeyCount
        return PrekeyCount(count.oneTimePrekeys, count.oneTimeKyberPrekeys, count.refillBelow)
    }

    override suspend fun prekeyBundles(user: String, routingToken: String?): Bundles {
        val answer = run { it.query(PrekeyBundlesQuery(user, Optional.presentIfNotNull(routingToken))).execute() }.prekeyBundles
        return Bundles(
            user = answer.user,
            identityKey = Base64.decode(answer.identityKey),
            devices = answer.devices.map { d ->
                PrekeyBundle(
                    device = d.deviceNumber,
                    registrationId = d.registrationId,
                    signedPrekey = SignedPublicPrekey(d.signedPrekey.keyId, Base64.decode(d.signedPrekey.publicKey), Base64.decode(d.signedPrekey.signature)),
                    prekey = d.prekey?.let { PublicPrekey(it.keyId, Base64.decode(it.publicKey)) },
                    kyberPrekey = SignedPublicPrekey(d.kyberPrekey.keyId, Base64.decode(d.kyberPrekey.publicKey), Base64.decode(d.kyberPrekey.signature)),
                )
            },
        )
    }

    override suspend fun replaceIdentityKey(identityKey: ByteArray): Boolean =
        run { it.mutation(ReplaceIdentityKeyMutation(Base64.encode(identityKey))).execute() }.replaceIdentityKey

    override suspend fun pairingToken(): Pair<String, String> {
        val token = run { it.mutation(PairingTokenMutation()).execute() }.pairingToken
        return token.token to token.expiresAt
    }

    override suspend fun registerPush(token: String?, notificationsEnabled: Boolean, testBuild: Boolean): Boolean =
        run { it.mutation(RegisterPushMutation(Optional.present(token), notificationsEnabled, Optional.present(testBuild))).execute() }.registerPush

    override suspend fun setPresenceVisible(visible: Boolean): Boolean =
        run { it.mutation(SetPresenceVisibleMutation(visible)).execute() }.setPresenceVisible

    override suspend fun setHearVisible(visible: Boolean): Boolean =
        run { it.mutation(com.chencohen.ptt.graphql.SetHearVisibleMutation(visible)).execute() }.setHearVisible

    @OptIn(kotlin.time.ExperimentalTime::class)
    override suspend fun presence(users: List<String>): List<UserPresence> =
        run { it.query(PresenceQuery(users)).execute() }.presence.map { p ->
            val seen = p.lastSeen?.let { t -> runCatching { kotlin.time.Instant.parse(t.toString()).toEpochMilliseconds() }.getOrNull() }
            val hear = when (p.hear) {
                com.chencohen.ptt.graphql.type.Hear.OK -> com.chencohen.ptt.talk.Hear.OK
                com.chencohen.ptt.graphql.type.Hear.SILENT -> com.chencohen.ptt.talk.Hear.SILENT
                com.chencohen.ptt.graphql.type.Hear.DND -> com.chencohen.ptt.talk.Hear.DND
                com.chencohen.ptt.graphql.type.Hear.IN_CALL -> com.chencohen.ptt.talk.Hear.IN_CALL
                else -> com.chencohen.ptt.talk.Hear.UNKNOWN
            }
            UserPresence(p.user, p.online, seen, hear)
        }

    override suspend fun liveTalk(): Boolean = run { it.query(com.chencohen.ptt.graphql.LiveTalkQuery()).execute() }.serverInfo.liveTalk

    override suspend fun talkToken(peer: String?, group: String?): LiveToken =
        run { it.mutation(com.chencohen.ptt.graphql.TalkTokenMutation(Optional.presentIfNotNull(peer), Optional.presentIfNotNull(group))).execute() }
            .talkToken.let { LiveToken(it.token, it.room, it.identity, it.path, it.expiresAt.toString()) }

    override suspend fun deleteTalkBuffer(id: String): Boolean =
        run { it.mutation(com.chencohen.ptt.graphql.DeleteTalkBufferMutation(id)).execute() }.deleteTalkBuffer

    override suspend fun callToken(call: String, peer: String?, group: String?): LiveToken =
        run { it.mutation(com.chencohen.ptt.graphql.CallTokenMutation(call, Optional.presentIfNotNull(peer), Optional.presentIfNotNull(group))).execute() }
            .callToken.let { LiveToken(it.token, it.room, it.identity, it.path, it.expiresAt.toString()) }

    override suspend fun logCallEvent(call: String, peer: String?, group: String?, event: String): Boolean =
        run { it.mutation(com.chencohen.ptt.graphql.LogCallEventMutation(call, Optional.presentIfNotNull(peer), Optional.presentIfNotNull(group), event)).execute() }
            .logCallEvent

    override suspend fun callRecording(call: String, peer: String?, group: String?): KeptCall =
        run { it.query(com.chencohen.ptt.graphql.CallRecordingQuery(call, Optional.presentIfNotNull(peer), Optional.presentIfNotNull(group))).execute() }
            .callRecording.let { r ->
                KeptCall(r.recording, r.tracks.map { KeptTrack(it.blob, it.identity, it.kind, it.codec, it.recordingStartedAt.toString(), it.size, it.complete) })
            }

    override suspend fun recordCall(call: String, peer: String?, group: String?, on: Boolean): Boolean =
        if (on) {
            run { it.mutation(com.chencohen.ptt.graphql.RecordCallMutation(call, Optional.presentIfNotNull(peer), Optional.presentIfNotNull(group))).execute() }
                .recordCall.recording
        } else {
            run { it.mutation(com.chencohen.ptt.graphql.StopRecordingCallMutation(call, Optional.presentIfNotNull(peer), Optional.presentIfNotNull(group))).execute() }
                .stopRecordingCall.recording
        }

    override suspend fun myFiles(): List<StoredFile> =
        run { it.query(com.chencohen.ptt.graphql.MyFilesQuery()).execute() }
            .myFiles.map { StoredFile(it.id, it.size.toLong(), it.createdAt.toString(), it.peers, it.groups, it.media, it.only) }

    override suspend fun backup(): BackupStatus = run { it.query(BackupQuery()).execute() }.backup.backupFields.toStatus()

    override suspend fun backupStates(ids: List<String>): Map<String, BackupFileState> =
        run { it.query(BackupStatesQuery(ids)).execute() }.backupStates.mapNotNull { f -> fileState(f.state.rawValue)?.let { f.id to it } }.toMap()

    override suspend fun connectJournal(link: String): BackupStatus =
        run { it.mutation(ConnectJournalMutation(link)).execute() }.connectJournal.backupFields.toStatus()

    override suspend fun disconnectJournal(): BackupStatus =
        run { it.mutation(DisconnectJournalMutation()).execute() }.disconnectJournal.backupFields.toStatus()

    override suspend fun pauseBackup(paused: Boolean): BackupStatus =
        run { it.mutation(PauseBackupMutation(paused)).execute() }.pauseBackup.backupFields.toStatus()

    override suspend fun backUpFiles(files: List<BackupFile>): Map<String, BackupFileState> =
        run { it.mutation(BackUpFilesMutation(files.map { f -> f.toInput() })).execute() }
            .backUpFiles.mapNotNull { f -> fileState(f.state.rawValue)?.let { f.id to it } }.toMap()

    /** Null: a state a newer server knows; asked about again later. */
    private fun fileState(name: String): BackupFileState? = BackupFileState.entries.firstOrNull { it.name == name }

    private fun BackupFields.toStatus() = BackupStatus(
        journal = journal?.let { BackupJournal(it.owner, it.serverId, parseTime(it.connectedAt) ?: 0) },
        paused = paused, waiting = waiting, saved = saved, gone = gone, failed = failed,
        lastSavedAt = lastSavedAt?.let(::parseTime),
        // A problem a newer server knows is shown as one of Journal's.
        problem = problem?.let { p -> BackupProblem.entries.firstOrNull { it.name == p.rawValue } ?: BackupProblem.JOURNAL_ERROR },
    )

    private fun BackupFile.toInput() = BackupFileInput(
        blob = blob,
        part = if (voice) BackupPart.VOICE else BackupPart.MEDIA,
        key = Base64.encode(key),
        fileName = fileName,
        mimeType = mimeType,
        kind = BackupKind.safeValueOf(kind.name),
        takenAt = Optional.presentIfNotNull(takenAt.takeIf { it > 0 }?.let(::rfc3339)),
        width = Optional.presentIfNotNull(width.takeIf { it > 0 }),
        height = Optional.presentIfNotNull(height.takeIf { it > 0 }),
        durationMs = Optional.presentIfNotNull(durationMs.takeIf { it > 0 }?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()),
        // A size over GraphQL's Int can't be said: the preview then stays beside its original.
        previewOf = Optional.presentIfNotNull(previewOf?.takeIf { it.size <= Int.MAX_VALUE }?.let { BackupOriginalInput(it.sha256, it.size.toInt(), it.fileName) }),
        message = BackupMessageInput(
            id = messageId, item = item, chat = chat, chatName = chatName, from = from, fromName = fromName, mine = mine,
            sentAt = rfc3339(sentAt), caption = Optional.presentIfNotNull(caption.ifBlank { null }),
        ),
    )

    private fun rfc3339(at: Long): String = kotlin.time.Instant.fromEpochMilliseconds(at).toString()

    override suspend fun myDevices(): List<OwnDevice> =
        run { it.query(MyDevicesQuery()).execute() }.devices.map { d ->
            OwnDevice(d.deviceNumber, d.name, parseTime(d.registeredAt), d.lastSeenAt?.let(::parseTime), d.current, d.keyProtection.rawValue)
        }

    override suspend fun revokeMyDevice(deviceNumber: Int): String =
        run { it.mutation(RevokeMyDeviceMutation(deviceNumber)).execute() }.revokeMyDevice.rawValue

    override suspend fun createLinkCode(): Pair<String, String> {
        val code = run { it.mutation(CreateLinkCodeMutation()).execute() }.createLinkCode
        return code.code to code.expiresAt
    }

    override suspend fun amIAdmin(): Boolean = run { it.query(AmIAdminQuery()).execute() }.me.admin

    override suspend fun createEnrollmentLink(user: String): Pair<String, String> {
        val code = run { it.mutation(CreateEnrollmentLinkMutation(user)).execute() }.createEnrollmentLink
        return code.code to code.expiresAt
    }

    override suspend fun userByEmail(email: String): FoundUser? =
        run { it.query(UserByEmailQuery(email)).execute() }.userByEmail?.let { FoundUser(it.user, it.displayName, it.paired) }

    override suspend fun requestPair(user: String): Pair<String, String> {
        val token = run { it.mutation(RequestPairMutation(user)).execute() }.requestPair
        return token.token to token.expiresAt
    }

    override suspend fun confirmPair(user: String): Boolean =
        run { it.mutation(ConfirmPairMutation(user)).execute() }.confirmPair == PairState.PAIRED

    override suspend fun unpair(user: String): Boolean = run { it.mutation(UnpairMutation(user)).execute() }.unpair

    override suspend fun block(user: String): Boolean = run { it.mutation(BlockMutation(user)).execute() }.block

    override suspend fun unblock(user: String): Boolean = run { it.mutation(UnblockMutation(user)).execute() }.unblock

    override suspend fun watchArrival(peer: String?, group: String?, on: Boolean): Boolean =
        run { it.mutation(WatchArrivalMutation(Optional.presentIfNotNull(peer), Optional.presentIfNotNull(group), on)).execute() }.watchArrival

    override suspend fun contacts(): ServerContacts {
        val data = run { it.query(ContactsQuery()).execute() }
        return ServerContacts(
            contacts = data.contacts.map { c ->
                ServerContact(
                    user = c.user,
                    displayName = c.displayName,
                    identityKey = c.identityKey?.let(Base64::decode),
                    since = c.since,
                    blocked = c.blocked,
                    devices = c.devices.associate { it.deviceNumber to it.registrationId },
                )
            },
            blocked = data.blocked,
        )
    }

    override suspend fun createInvite(email: String?, name: String?, hours: Int?): CreatedInvite {
        val created = run {
            it.mutation(CreateInviteMutation(Optional.presentIfNotNull(email), Optional.presentIfNotNull(name), Optional.presentIfNotNull(hours))).execute()
        }.createInvite
        return CreatedInvite(created.code, created.invite.expiresAt, created.passcode, created.invite.id, created.invite.onTalk)
    }

    override suspend fun removeInvitedUser(user: String): Boolean = run { it.mutation(RemoveInvitedUserMutation(user)).execute() }.removeInvitedUser

    override suspend fun waitingInvites(): List<WaitingInvite> =
        run { it.query(WaitingInvitesQuery()).execute() }.invites.map {
            WaitingInvite(it.id, it.email, parseTime(it.createdAt.toString()) ?: 0L, parseTime(it.expiresAt.toString()) ?: 0L)
        }

    override suspend fun cancelInvite(id: String): Boolean = run { it.mutation(CancelInviteMutation(id)).execute() }.cancelInvite

    override suspend fun acceptInvite(code: String): InvitePairing {
        val answer = run { it.mutation(AcceptInviteMutation(code)).execute() }.acceptInvite
        answer.onInviteRejected?.let { throw InviteRefusedException(it.reason.rawValue) }
        val pairing = answer.onInvitePairing ?: throw ApiException(null, "Unexpected answer ${answer.__typename}")
        return InvitePairing(pairing.inviter, pairing.pairingToken?.token)
    }

    private fun GroupFields.toGroup() = ServerGroup(id, owner, members, invited, createdAt.toString())

    override suspend fun groups(): List<ServerGroup> = run { it.query(GroupsQuery()).execute() }.groups.map { it.groupFields.toGroup() }

    override suspend fun createGroup(): ServerGroup = run { it.mutation(CreateGroupMutation()).execute() }.createGroup.groupFields.toGroup()

    override suspend fun inviteToGroup(group: String, user: String): ServerGroup =
        run { it.mutation(InviteToGroupMutation(group, user)).execute() }.inviteToGroup.groupFields.toGroup()

    override suspend fun acceptGroupInvite(group: String): ServerGroup =
        run { it.mutation(AcceptGroupInviteMutation(group)).execute() }.acceptGroupInvite.groupFields.toGroup()

    override suspend fun leaveGroup(group: String): Boolean = run { it.mutation(LeaveGroupMutation(group)).execute() }.leaveGroup

    override suspend fun removeFromGroup(group: String, user: String): ServerGroup =
        run { it.mutation(RemoveFromGroupMutation(group, user)).execute() }.removeFromGroup.groupFields.toGroup()

    override suspend fun deleteGroup(group: String): Boolean = run { it.mutation(DeleteGroupMutation(group)).execute() }.deleteGroup

    private fun SignedPublicPrekey.toInput() = SignedPrekeyInput(keyId, Base64.encode(publicKey), Base64.encode(signature))
}
