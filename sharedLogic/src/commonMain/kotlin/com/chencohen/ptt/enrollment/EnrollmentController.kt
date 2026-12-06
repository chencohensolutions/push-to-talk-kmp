package com.chencohen.ptt.enrollment

import com.chencohen.ptt.util.logFailures
import com.chencohen.ptt.connection.ConnectionStatus
import com.chencohen.ptt.connection.ObservationHandle
import com.apollographql.apollo.exception.ApolloNetworkException
import com.chencohen.ptt.discovery.DhtClient
import com.chencohen.ptt.discovery.KeptDiscovery
import com.chencohen.ptt.discovery.ServerId
import com.chencohen.ptt.discovery.ServerRecord
import com.chencohen.ptt.messaging.InviteMessage
import com.chencohen.ptt.discovery.answersAt
import com.chencohen.ptt.discovery.firstToAnswer
import kotlin.time.Duration.Companion.milliseconds
import com.chencohen.ptt.graphql.type.EnrollmentRejectedReason
import com.chencohen.ptt.graphql.type.InviteRejectedReason
import com.chencohen.ptt.network.MtlsHttpClientFactory
import com.chencohen.ptt.network.createApolloClient
import com.chencohen.ptt.network.describe
import com.chencohen.ptt.network.checkConnection
import com.chencohen.ptt.network.graphQlEndpoint
import com.chencohen.ptt.network.serverAddress
import com.chencohen.ptt.network.useClient
import com.chencohen.ptt.settings.EnrolledDevice
import com.chencohen.ptt.settings.PttSettings
import com.chencohen.ptt.server.askServerCa
import io.ktor.client.HttpClient
import io.ktor.http.Url
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** Wizard screens, in order. */
sealed interface EnrollmentStep {
    data object Welcome : EnrollmentStep

    /** Server address and enrollment code. [checking] while the code is looked up. */
    data class EnterCode(val checking: Boolean = false, val error: EnrollmentError? = null) : EnrollmentStep

    /** The code is valid for [user]; [minutesLeft] until it expires. */
    data class Confirm(val user: String, val minutesLeft: Int) : EnrollmentStep

    /**
     * An invite link was opened ([EnrollmentState.invite]): the friend types the six-digit passcode the inviter sent
     * with it, their name, and for an invite without an email their own if they want. [checking] while the invite is
     * looked up.
     */
    data class InviteCode(val checking: Boolean = false, val error: EnrollmentError? = null) : EnrollmentStep

    /**
     * Signing back in (2026-12-06, hen): the invite's email has an account here ([InviteInfo.account]), so "Welcome
     * back, Dana" and a sign-in link mailed to her own email ([EnrollmentController.requestSignIn]), which only this
     * phone can open. [sentTo] once it was mailed ("da••@gmail.com"), [sending] while asking, [error] what went wrong.
     */
    data class WelcomeBack(val sending: Boolean = false, val sentTo: String? = null, val error: EnrollmentError? = null) : EnrollmentStep

    data class Registering(val progress: RegistrationProgress) : EnrollmentStep

    /** [validUntil] is the certificate's expiry date (yyyy-mm-dd); [deviceNumber] the server's number for this device. */
    data class Enrolled(
        val user: String,
        val deviceName: String,
        val deviceNumber: Int,
        val serverAddress: String,
        val keyProtection: KeyProtection,
        val validUntil: String,
    ) : EnrollmentStep

    data class Failed(val error: EnrollmentError) : EnrollmentStep
}

enum class RegistrationProgress {
    CREATING_KEY,
    SENDING_REQUEST,
    SAVING_CERTIFICATE,
    TESTING_CONNECTION,
}

sealed interface EnrollmentError {
    data object MissingServerAddress : EnrollmentError
    data object MissingCode : EnrollmentError

    /**
     * Someone's Add contact code (`ptt://pair?…`) was scanned or pasted: it pairs two enrolled phones and carries no
     * server, so a phone that isn't enrolled can't use it. The screen points to an invite instead.
     */
    data object ContactCode : EnrollmentError

    /** Wrong, expired or already used code. */
    data object InvalidCode : EnrollmentError
    data object RateLimited : EnrollmentError

    /** The server could not use the certificate request; a bug rather than a user error. */
    data object RequestRejected : EnrollmentError

    /** Could not talk to the server (address, network, TLS). */
    data class Unreachable(val message: String) : EnrollmentError

    /** The device's key store could not create the key or store the certificate. */
    data class KeyStoreFailed(val message: String) : EnrollmentError

    /** The certificate was issued but signing in with it did not work. */
    data class ConnectionTestFailed(val message: String) : EnrollmentError

    /** The server turned the invite down. */
    data class Invite(val problem: InviteProblem) : EnrollmentError
}

/** Why an invite didn't work, as the screens say it. */
enum class InviteProblem {
    /** Wrong, used, canceled or expired: ask for a new link. */
    INVALID_INVITE,
    INVALID_EMAIL,
    /** The invite is for another address. */
    EMAIL_MISMATCH,
    /** This email has an account already: enroll with a code from the server's owner instead. */
    EMAIL_TAKEN,
    /** Not the invite's six digits; after 10 wrong ones the invite stops working. */
    WRONG_PASSCODE,
    MISSING_NAME,
    RATE_LIMITED,
    /** Signing back in: the server can't send the sign-in link (it has no mail set up). */
    NO_MAIL,
    /** Signing back in: the sign-in link was opened on another phone than the one that asked for it. */
    OTHER_PHONE,
    /** Signing back in: the sign-in link was used, replaced by a newer one, or is over an hour old. */
    SIGN_IN_LINK_OLD,
}

/** The invite being redeemed: who it is from, and the address it is for (null: any). */
data class InviteInfo(
    val inviter: String,
    val inviterDisplayName: String?,
    val email: String?,
    /** The name of whoever already has [email] here: signing back in ("Welcome back, Dana"). Null for a new friend. */
    val account: String? = null,
)

data class EnrollmentState(
    val serverAddress: String,
    val code: String,
    val deviceName: String,
    val step: EnrollmentStep,
    /**
     * The server's id when the enrollment link said who it is ("T6DNBAM-IJR6WLU-…"): its key is checked against it
     * instead of the CA and the host name. Null otherwise.
     */
    val serverId: String? = null,
    /** The invite link being redeemed; null for an enrollment code. */
    val invite: InviteInfo? = null,
    /**
     * What the friend typed on the invite screen: [email] is the invite's own when it is for one (and can't be
     * changed), else theirs or empty; [passcode] the six digits.
     */
    val email: String = "",
    val passcode: String = "",
    val displayName: String = "",
)

/** What a finished enrollment hands the app (ConnectionController.useEnrolledIdentity). */
internal class EnrolledIdentity(
    val serverUrl: String,
    val identityAlias: String,
    val discovery: KeptDiscovery?,
    val serverCa: String?,
    val device: EnrolledDevice,
)

/**
 * Shared logic of the device enrollment wizard: checks an enrollment code, creates a hardware-backed
 * key, trades a certificate request for a client certificate and hands the new identity to
 * [onEnrolled]. The server side is ptt-server's enrollment (journal-server-go's docs/authentication.md); the screens are
 * docs/screens/enrollment.md.
 */
@OptIn(ExperimentalTime::class)
class EnrollmentController internal constructor(
    private val settings: PttSettings,
    private val clientFactory: MtlsHttpClientFactory,
    private val keyStore: DeviceKeyStore,
    defaultDeviceName: String,
    /**
     * The new identity, at the GraphQL endpoint it enrolled at, with who the server is when the link said (else null),
     * the CA that signs its certificates when it told, and this device as the server knows it.
     */
    private val onEnrolled: (EnrolledIdentity) -> Unit,
    dispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
    /**
     * What an address typed without a link is trusted by, besides the system's roots. Empty: no CA is built into the
     * app (each server has its own); a link's key or a publicly trusted certificate is.
     */
    private val trustedCas: List<ByteArray> = emptyList(),
    private val clock: Clock = Clock.System,
    /** The DHT lookup, when none of the link's addresses answers. */
    private val dhtLookup: suspend (key: String, fingerprint: String) -> ServerRecord? = { key, fingerprint ->
        DhtClient().lookup(key, fingerprint)
    },
    /** The sign-in secret comes from it: the platforms pass a cryptographic source (SecureRandom). */
    private val random: kotlin.random.Random = kotlin.random.Random.Default,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher + logFailures)
    private var job: Job? = null

    /**
     * The link scanned or opened, when it said who the server is (its fingerprint): enrollment's connections trust only
     * its key ([MtlsHttpClientFactory.createPinned]). Nothing of it goes into the settings until the device is enrolled
     * ([onEnrolled]): a link opened on an enrolled phone, and left, changes nothing the phone keeps.
     */
    private var pinned: EnrollmentLink? = null

    /** The invite link opened, until enrolled or left. */
    private var inviteLink: com.chencohen.ptt.messaging.InviteLink? = null

    /** The Link a phone code scanned (another phone of the same user showed it), until enrolled or left. */
    private var linkCode: com.chencohen.ptt.messaging.LinkCode? = null

    private val _state = MutableStateFlow(
        EnrollmentState(
            serverAddress = serverAddress(settings.serverUrl),
            code = "",
            deviceName = defaultDeviceName,
            step = EnrollmentStep.Welcome,
        )
    )
    val state: StateFlow<EnrollmentState> = _state.asStateFlow()

    /** Same as `state.value`, typed for Swift. */
    val currentState: EnrollmentState get() = _state.value

    /** A sign-in being completed ([openSignIn]): its failures go back to Welcome back, not to the invite's form. */
    private var signingIn = false

    init {
        // Asked for a sign-in link, then Android ended the app while the user was in their mail: back on Welcome back.
        settings.pendingSignIn?.let { pending ->
            val link = com.chencohen.ptt.messaging.InviteLink.parse(pending.invite)
            if (settings.device != null || link == null) settings.pendingSignIn = null else restoreSignIn(pending, link)
        }
    }

    private fun restoreSignIn(pending: PendingSignIn, link: com.chencohen.ptt.messaging.InviteLink) {
        pinned = link.enrollmentLink()
        inviteLink = link
        _state.update {
            it.copy(
                serverAddress = pending.serverAddress,
                code = "",
                serverId = ServerId.format(link.fingerprint),
                invite = InviteInfo(link.inviter, null, link.email, pending.account),
                email = link.email.orEmpty(),
                passcode = pending.passcode,
                step = EnrollmentStep.WelcomeBack(sentTo = pending.sentTo),
            )
        }
    }

    fun start() {
        setStep(EnrollmentStep.EnterCode())
    }

    /** A whole enrollment link pasted into the address (or code) field opens it, as [openPasted] does. */
    fun updateServerAddress(address: String) {
        com.chencohen.ptt.messaging.InviteLink.find(address)?.let { return openInvite(it, InviteMessage.passcodeIn(address)) }
        com.chencohen.ptt.messaging.LinkCode.find(address)?.let { return openLinkCode(it) }
        findEnrollmentLink(address)?.let { return openLink(it) }
        if (isContactCode(address)) return openContactCode()
        _state.update { it.copy(serverAddress = address, step = clearedCodeError(it.step)) }
    }

    fun updateCode(code: String) {
        com.chencohen.ptt.messaging.InviteLink.find(code)?.let { return openInvite(it, InviteMessage.passcodeIn(code)) }
        com.chencohen.ptt.messaging.LinkCode.find(code)?.let { return openLinkCode(it) }
        findEnrollmentLink(code)?.let { return openLink(it) }
        if (isContactCode(code)) return openContactCode()
        _state.update { it.copy(code = cleanCode(code), step = clearedCodeError(it.step)) }
    }

    fun updateDeviceName(name: String) {
        _state.update { it.copy(deviceName = name) }
    }

    /** The friend's email, for an invite without one (an invite for an email keeps that one). */
    fun updateEmail(email: String) {
        if (_state.value.invite?.email != null) return
        _state.update { it.copy(email = email.trim(), step = clearedInviteError(it.step)) }
    }

    /** Keeps the six digits of what was typed or pasted. */
    fun updatePasscode(code: String) {
        _state.update { it.copy(passcode = cleanPasscode(code), step = clearedInviteError(it.step)) }
    }

    fun updateDisplayName(name: String) {
        _state.update { it.copy(displayName = name, step = clearedInviteError(it.step)) }
    }

    /**
     * Opens an Invite a friend link on a phone that isn't enrolled: pins the server's key from it, looks the invite up
     * (who it is from, and the email it is for), and goes to the passcode screen.
     */
    fun openInvite(link: com.chencohen.ptt.messaging.InviteLink) {
        openInvite(link, null)
    }

    /**
     * [openInvite], with the passcode filled in when the pasted message had it ([InviteMessage.passcodeIn]) or the
     * link itself carries it (the QR code shown face to face, [com.chencohen.ptt.messaging.InviteLink.passcode]).
     */
    private fun openInvite(link: com.chencohen.ptt.messaging.InviteLink, passcode: String?) {
        if (_state.value.step is EnrollmentStep.Registering) return
        job?.cancel()
        forgetPin()
        val enrollment = link.enrollmentLink()
        pinned = enrollment
        inviteLink = link
        _state.update {
            it.copy(
                serverAddress = enrollment.server ?: enrollment.addresses.firstOrNull() ?: it.serverAddress,
                code = "",
                serverId = ServerId.format(link.fingerprint),
                invite = InviteInfo(link.inviter, null, link.email),
                email = link.email ?: "",
                passcode = (passcode ?: link.passcode)?.let(::cleanPasscode).orEmpty(),
                step = EnrollmentStep.InviteCode(checking = true),
            )
        }
        val address = _state.value.serverAddress
        job = scope.launch {
            val next = try {
                val (found, preview) = reachServer(address) { previewInvite(it, link.code) }
                _state.update {
                    it.copy(
                        serverAddress = found,
                        invite = InviteInfo(preview.inviter, preview.inviterDisplayName, preview.email, preview.account),
                        email = preview.email ?: it.email,
                        // The name the inviter typed for them (Invite family): the join screen starts from it.
                        displayName = it.displayName.ifBlank { preview.name.orEmpty() },
                    )
                }
                // The email has an account: signing back in, not joining (2026-12-06, hen).
                if (preview.account != null) EnrollmentStep.WelcomeBack() else EnrollmentStep.InviteCode()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                EnrollmentStep.Failed(e.toEnrollmentError())
            }
            setStep(next)
            // Welcome back with the link's code: the sign-in link is mailed at once (2026-12-06, hen's mock).
            if (next is EnrollmentStep.WelcomeBack && _state.value.passcode.length == 6) requestSignIn()
        }
    }

    /**
     * InviteCode → Registering → Enrolled or Failed: enrolls with the invite, its passcode and the email (the invite's,
     * or the friend's when they typed one), and keeps the inviter's pairing code for Messaging to pair with once this
     * phone's keys are on the server.
     */
    fun registerWithInvite() {
        val link = inviteLink ?: return
        val current = _state.value
        val step = current.step as? EnrollmentStep.InviteCode ?: return
        if (step.checking) return
        val email = current.invite?.email ?: current.email.trim().takeIf { it.isNotEmpty() }
        when {
            current.passcode.length != 6 -> return setStep(step.copy(error = EnrollmentError.Invite(InviteProblem.WRONG_PASSCODE)))
            email != null && !email.contains('@') -> return setStep(step.copy(error = EnrollmentError.Invite(InviteProblem.INVALID_EMAIL)))
            current.displayName.isBlank() -> return setStep(step.copy(error = EnrollmentError.Invite(InviteProblem.MISSING_NAME)))
        }
        var pairing: String? = null
        runRegistration(
            current,
            enroll = { apollo, deviceName, csr, protection ->
                val issued = enrollWithInvite(
                    apollo, link.code, current.passcode, email, current.displayName.trim(), deviceName, csr, protection,
                )
                pairing = issued.pairingToken?.let { link.pairCode(it).format() }
                issued.certificate
            },
            onSaved = {
                settings.pendingInvitePair = pairing
                // Enrolled with this email: shared with contacts (Settings › Contacts › Your email can change it).
                if (settings.myEmail == null) settings.myEmail = email?.trim()?.ifBlank { null }
                inviteLink = null
            },
        )
    }

    /**
     * Welcome back → a sign-in link mailed to the account's own email (requestSignIn), bound to a new secret this phone
     * keeps ([PendingSignIn]). Again ("Send again") mails a new link; the earlier one stops working.
     */
    fun requestSignIn() {
        val link = inviteLink ?: return
        val current = _state.value
        val step = current.step as? EnrollmentStep.WelcomeBack ?: return
        if (step.sending) return
        if (current.passcode.length != 6) return setStep(step.copy(error = EnrollmentError.Invite(InviteProblem.WRONG_PASSCODE)))
        val pending = PendingSignIn(
            invite = link.withPasscode(current.passcode).format(),
            passcode = current.passcode,
            verifier = PendingSignIn.newVerifier(random),
            serverAddress = current.serverAddress,
            account = current.invite?.account.orEmpty(),
        )
        // Kept before asking: the mail may come, and be opened, before this phone hears the answer.
        settings.pendingSignIn = pending
        setStep(step.copy(sending = true, error = null))
        job = scope.launch {
            val next = try {
                val (found, sent) = reachServer(current.serverAddress) { requestSignIn(it, link.code, current.passcode, pending.challenge) }
                settings.pendingSignIn = pending.copy(serverAddress = found, sentTo = sent.email)
                _state.update { it.copy(serverAddress = found) }
                EnrollmentStep.WelcomeBack(sentTo = sent.email)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                EnrollmentStep.WelcomeBack(sentTo = step.sentTo, error = e.toEnrollmentError())
            }
            setStep(next)
        }
    }

    /**
     * The mailed sign-in link opened: enrolls as the account with this phone's secret (completeSignIn), keeps the
     * inviter's pairing code, and has Messaging start over by itself (the old install is signed out). On a phone that
     * didn't ask for it, says so ([InviteProblem.OTHER_PHONE]).
     */
    fun openSignIn(link: SignInLink) {
        if (_state.value.step is EnrollmentStep.Registering) return
        val pending = settings.pendingSignIn
        val invite = pending?.let { com.chencohen.ptt.messaging.InviteLink.parse(it.invite) }
        if (pending == null || invite == null) {
            job?.cancel()
            return setStep(EnrollmentStep.Failed(EnrollmentError.Invite(InviteProblem.OTHER_PHONE)))
        }
        job?.cancel()
        restoreSignIn(pending, invite)
        signingIn = true
        var pairing: String? = null
        runRegistration(
            _state.value,
            enroll = { apollo, deviceName, csr, protection ->
                val issued = completeSignIn(apollo, link.token, pending.verifier, deviceName, csr, protection)
                pairing = issued.pairingToken?.let { invite.pairCode(it).format() }
                issued.certificate
            },
            onSaved = {
                settings.pendingInvitePair = pairing
                settings.startOverAfterSignIn = true
                settings.pendingSignIn = null
                if (settings.myEmail == null) settings.myEmail = invite.email
                inviteLink = null
                signingIn = false
            },
        )
    }

    /** EnterCode → Confirm: looks the code up without using it. */
    fun checkCode() {
        val current = _state.value
        if (current.step !is EnrollmentStep.EnterCode || current.step.checking) return
        when {
            current.serverAddress.isBlank() -> return setStep(EnrollmentStep.EnterCode(error = EnrollmentError.MissingServerAddress))
            current.code.isBlank() -> return setStep(EnrollmentStep.EnterCode(error = EnrollmentError.MissingCode))
        }
        setStep(EnrollmentStep.EnterCode(checking = true))
        job = scope.launch {
            val next = try {
                val (address, preview) = reachServer(current.serverAddress) { previewEnrollment(it, current.code) }
                if (address != current.serverAddress) _state.update { it.copy(serverAddress = address) }
                EnrollmentStep.Confirm(preview.user, minutesUntil(preview.expiresAt))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                EnrollmentStep.EnterCode(error = e.toEnrollmentError())
            }
            setStep(next)
        }
    }

    /** Confirm → Registering → Enrolled or Failed. */
    fun register() {
        val current = _state.value
        if (current.step !is EnrollmentStep.Confirm) return
        runRegistration(
            current,
            enroll = { apollo, deviceName, csr, protection -> enrollDevice(apollo, current.code, deviceName, csr, protection) },
            onSaved = {
                // Enrolled with a Link a phone code: the identity key comes from that phone (Messaging).
                settings.pendingLink = linkCode?.takeIf { cleanCode(it.code) == current.code }?.format()
                linkCode = null
            },
        )
    }

    /**
     * Creates the key, has [enroll] trade the certificate request for a certificate where the server answers, saves
     * it, tests the connection and hands the identity over; [onSaved] runs just before [onEnrolled].
     */
    private fun runRegistration(
        current: EnrollmentState,
        enroll: suspend (com.apollographql.apollo.ApolloClient, String, ByteArray, KeyProtection) -> IssuedCertificate,
        onSaved: () -> Unit,
    ) {
        var endpoint = graphQlEndpoint(current.serverAddress)
        val alias = IDENTITY_ALIAS_PREFIX + clock.now().toEpochMilliseconds()
        val deviceName = current.deviceName.trim()

        job = scope.launch {
            var keyCreated = false
            var succeeded = false
            try {
                setStep(EnrollmentStep.Registering(RegistrationProgress.CREATING_KEY))
                val key = try {
                    withContext(workDispatcher) { keyStore.generate(alias) }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    return@launch setStep(EnrollmentStep.Failed(EnrollmentError.KeyStoreFailed(e.describe())))
                }
                keyCreated = true

                setStep(EnrollmentStep.Registering(RegistrationProgress.SENDING_REQUEST))
                val issued = try {
                    val csr = withContext(workDispatcher) {
                        CertificateRequest.build(deviceName, key.publicKeyInfo, key::sign)
                    }
                    val (address, issued) = reachServer(current.serverAddress) {
                        enroll(it, deviceName, csr, key.protection)
                    }
                    endpoint = graphQlEndpoint(address)
                    issued
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    val error = e.toEnrollmentError()
                    // Signing back in: back to Welcome back, where Send again is.
                    if (signingIn) {
                        signingIn = false
                        val shown = if (error == EnrollmentError.Invite(InviteProblem.INVALID_INVITE)) EnrollmentError.Invite(InviteProblem.SIGN_IN_LINK_OLD) else error
                        return@launch setStep(EnrollmentStep.WelcomeBack(sentTo = settings.pendingSignIn?.sentTo, error = shown))
                    }
                    // An invite's wrong passcode or email: back to typing it, with what was wrong.
                    if (inviteLink != null && error is EnrollmentError.Invite && error.problem != InviteProblem.INVALID_INVITE) {
                        return@launch setStep(EnrollmentStep.InviteCode(error = error))
                    }
                    return@launch setStep(EnrollmentStep.Failed(error))
                }

                setStep(EnrollmentStep.Registering(RegistrationProgress.SAVING_CERTIFICATE))
                try {
                    withContext(workDispatcher) { keyStore.saveCertificate(alias, issued.certificateDer) }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    return@launch setStep(EnrollmentStep.Failed(EnrollmentError.KeyStoreFailed(e.describe())))
                }

                setStep(EnrollmentStep.Registering(RegistrationProgress.TESTING_CONNECTION))
                var serverCa: String? = null
                val test = try {
                    createApolloClient(enrollmentClient(alias), endpoint).useClient {
                        checkConnection(it).status.also { status ->
                            // Each server has its own CA: kept, so the server is trusted by it from now on.
                            if (status == ConnectionStatus.Connected) serverCa = issued.caCertificate ?: askServerCa(it)
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    ConnectionStatus.Error(e.describe())
                }
                if (test != ConnectionStatus.Connected) {
                    return@launch setStep(EnrollmentStep.Failed(EnrollmentError.ConnectionTestFailed(test.describe())))
                }

                val previous = settings.identityAlias
                onSaved()
                settings.certificateExpiresAt = runCatching { Instant.parse(issued.expiresAt).toEpochMilliseconds() }.getOrNull()
                onEnrolled(
                    EnrolledIdentity(
                        serverUrl = endpoint,
                        identityAlias = alias,
                        discovery = pinned?.let { discoveryOf(it, endpoint) },
                        serverCa = serverCa,
                        device = EnrolledDevice(issued.user, issued.deviceNumber, issued.deviceName),
                    )
                )
                succeeded = true
                if (previous != null && previous != alias && previous.startsWith(IDENTITY_ALIAS_PREFIX)) {
                    withContext(workDispatcher) { runCatching { keyStore.delete(previous) } }
                }
                setStep(
                    EnrollmentStep.Enrolled(
                        user = issued.user,
                        deviceName = issued.deviceName,
                        deviceNumber = issued.deviceNumber,
                        serverAddress = serverAddress(endpoint),
                        keyProtection = key.protection,
                        validUntil = issued.expiresAt.substringBefore('T'),
                    )
                )
            } finally {
                // The key is useless without the identity being in use; don't leave it behind.
                if (keyCreated && !succeeded) {
                    withContext(NonCancellable + workDispatcher) { runCatching { keyStore.delete(alias) } }
                }
            }
        }
    }

    /** Leaves the current step; cancels a lookup or registration in progress. */
    fun back() {
        job?.cancel()
        _state.update {
            when (it.step) {
                is EnrollmentStep.EnterCode -> it.copy(step = EnrollmentStep.Welcome).also { forgetPin() }
                is EnrollmentStep.InviteCode -> it.copy(step = EnrollmentStep.Welcome).also { forgetPin() }
                is EnrollmentStep.WelcomeBack -> it.copy(step = EnrollmentStep.Welcome).also { forgetPin(); settings.pendingSignIn = null }
                is EnrollmentStep.Registering -> it.copy(
                    step = when {
                        signingIn -> EnrollmentStep.WelcomeBack(sentTo = settings.pendingSignIn?.sentTo).also { signingIn = false }
                        inviteLink != null -> EnrollmentStep.InviteCode()
                        else -> EnrollmentStep.EnterCode()
                    },
                )
                is EnrollmentStep.Confirm -> it.copy(step = EnrollmentStep.EnterCode())
                is EnrollmentStep.Failed -> when {
                    it.step.error == EnrollmentError.Invite(InviteProblem.OTHER_PHONE) && settings.pendingSignIn == null ->
                        it.copy(step = EnrollmentStep.Welcome).also { forgetPin() }
                    inviteLink != null && it.invite?.account != null -> it.copy(step = EnrollmentStep.WelcomeBack(sentTo = settings.pendingSignIn?.sentTo))
                    inviteLink != null && it.step.error is EnrollmentError.Invite -> it.copy(step = EnrollmentStep.InviteCode())
                    inviteLink != null -> it.copy(step = EnrollmentStep.Welcome).also { forgetPin() }
                    else -> it.copy(code = "", step = EnrollmentStep.EnterCode())
                }
                EnrollmentStep.Welcome, is EnrollmentStep.Enrolled -> it
            }
        }
    }

    /**
     * Fills in the code (and the server, when the link has one) from an enrollment link the server printed as a QR
     * code, and checks it: the wizard opens on Confirm, or on the code screen with what was wrong. Ignored while a
     * device is being registered.
     */
    fun openLink(link: EnrollmentLink) {
        if (_state.value.step is EnrollmentStep.Registering) return
        job?.cancel()
        forgetPin()
        pinned = link.takeIf { it.fingerprint != null }
        _state.update {
            it.copy(
                serverAddress = link.server ?: link.addresses.firstOrNull() ?: it.serverAddress,
                code = cleanCode(link.code),
                step = EnrollmentStep.EnterCode(),
                serverId = pinned?.fingerprint?.let(ServerId::format),
            )
        }
        checkCode()
    }

    /**
     * A Link a phone code (another phone of the user shows it): enrolls as that user with its code, as an enrollment
     * link does, and keeps it so that, once enrolled, this phone asks that one for the identity key.
     */
    fun openLinkCode(code: com.chencohen.ptt.messaging.LinkCode) {
        if (_state.value.step is EnrollmentStep.Registering) return
        openLink(code.enrollmentLink())
        linkCode = code
    }

    /** What a QR code scan read: an invite or enrollment link (see [openInvite], [openLink]), or else just the code. */
    fun openScanned(text: String) {
        SignInLink.parse(text)?.let { return openSignIn(it) }
        com.chencohen.ptt.messaging.InviteLink.parse(text)?.let { return openInvite(it) }
        com.chencohen.ptt.messaging.LinkCode.parse(text)?.let { return openLinkCode(it) }
        parseEnrollmentLink(text)?.let { return openLink(it) }
        if (isContactCode(text)) return openContactCode()
        updateCode(text)
    }

    /**
     * On the code screen, says that an Add contact code was read ([EnrollmentError.ContactCode]); the fields stay.
     * Scanned, pasted, or opened as a link ([com.chencohen.ptt.LinkRoute.ContactBeforeEnrolling]).
     */
    fun openContactCode() {
        if (_state.value.step is EnrollmentStep.Registering) return
        job?.cancel()
        _state.update { it.copy(step = EnrollmentStep.EnterCode(error = EnrollmentError.ContactCode)) }
    }

    /**
     * What the Paste button read from the clipboard: an enrollment link anywhere in it (as a chat app sends it, with
     * words around it) opens it as a scan does, with the server's key pinned when the link has one; else a code in it
     * fills in the code. [PasteResult.NOTHING] when it has neither, and nothing changes.
     */
    fun openPasted(text: String): PasteResult {
        SignInLink.find(text)?.let {
            openSignIn(it)
            return PasteResult.LINK
        }
        com.chencohen.ptt.messaging.InviteLink.find(text)?.let {
            // The whole invite message pasted: its passcode fills in too.
            openInvite(it, InviteMessage.passcodeIn(text))
            return PasteResult.LINK
        }
        com.chencohen.ptt.messaging.LinkCode.find(text)?.let {
            openLinkCode(it)
            return PasteResult.LINK
        }
        findEnrollmentLink(text)?.let {
            openLink(it)
            return PasteResult.LINK
        }
        if (isContactCode(text)) {
            openContactCode()
            return PasteResult.LINK
        }
        if (_state.value.step !is EnrollmentStep.EnterCode) return PasteResult.NOTHING
        // A plain eight-letter word ("tomorrow") is not a code: one from the server has a digit or its hyphen.
        val code = PASTED_CODE.findAll(text).map { it.value }.firstOrNull { c -> c.any { it == '-' || it.isDigit() } }
            ?: return PasteResult.NOTHING
        updateCode(code)
        return PasteResult.CODE
    }

    /** Back to the start, e.g. to enroll again later. */
    fun reset() {
        job?.cancel()
        forgetPin()
        settings.pendingSignIn = null
        _state.update { it.copy(code = "", serverAddress = serverAddress(settings.serverUrl), step = EnrollmentStep.Welcome) }
    }

    /** Callback-style observation for Swift; Android collects [state] directly. */
    fun observe(onChange: (EnrollmentState) -> Unit): ObservationHandle {
        val observation = scope.launch { state.collect(onChange) }
        return ObservationHandle { observation.cancel() }
    }

    fun close() {
        scope.cancel()
    }

    private suspend fun <T> anonymousApollo(serverAddress: String, block: suspend (com.apollographql.apollo.ApolloClient) -> T): T {
        val endpoint = graphQlEndpoint(serverAddress)
        val httpClient = try {
            enrollmentClient(null)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            throw EnrollmentTransportException(e.describe())
        }
        return createApolloClient(httpClient, endpoint).useClient { block(it) }
    }

    /**
     * Runs [block] on the anonymous client at [address], trusting only the link's key when it has one. When [address] doesn't
     * answer at all and the link said who the server is, the link's other addresses are tried (400 ms apart, the first
     * to answer wins), then the DHT under its key, and [block] runs where the server answered. Gives that address too.
     */
    private suspend fun <T> reachServer(address: String, block: suspend (com.apollographql.apollo.ApolloClient) -> T): Pair<String, T> {
        try {
            return address to anonymousApollo(address, block)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // No answer at all (Apollo's NoDataException around its network error), not a refusal or an HTTP error.
            val network = generateSequence<Throwable>(e) { it.cause?.takeIf { cause -> cause !== it } }.take(10).any { it is ApolloNetworkException }
            val link = pinned?.takeIf { network } ?: throw e
            val found = findElsewhere(link, KeptDiscovery.originOf(graphQlEndpoint(address))) ?: throw e
            return found to anonymousApollo(found, block)
        }
    }

    private suspend fun findElsewhere(link: EnrollmentLink, failed: String?): String? {
        val fingerprint = link.fingerprint ?: return null
        val http = try {
            clientFactory.createPinned(null, fingerprint)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            return null
        }
        try {
            val probe: suspend (String) -> Boolean = { http.answersAt(it) }
            val tries = (listOfNotNull(link.server?.let(KeptDiscovery::originOf)) + link.addresses).distinct()
            firstToAnswer(tries.filter { it != failed }, 400.milliseconds, probe)?.let { return it }
            val key = link.key ?: return null
            val record = try {
                dhtLookup(key, fingerprint)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                null
            } ?: return null
            val found = record.addresses.mapNotNull(KeptDiscovery::originOf).distinct().filter { it != failed }
            return firstToAnswer(found, 400.milliseconds, probe)
        } finally {
            http.close()
        }
    }

    /** A client as [identityAlias] (none: anonymous) that trusts the link's key only, or else [trustedCas] and what is kept. */
    private suspend fun enrollmentClient(identityAlias: String?): HttpClient =
        pinned?.fingerprint?.let { clientFactory.createPinned(identityAlias, it) } ?: clientFactory.create(identityAlias, trustedCas)

    /** Forgets the link's key (and the invite), when the user leaves without enrolling. */
    private fun forgetPin() {
        pinned = null
        inviteLink = null
        linkCode = null
        _state.update { it.copy(serverId = null, invite = null) }
    }

    private fun discoveryOf(link: EnrollmentLink, endpoint: String): KeptDiscovery {
        val fingerprint = link.fingerprint!!
        return KeptDiscovery.merge(
            old = null,
            workingUrl = endpoint,
            fingerprint = fingerprint,
            id = ServerId.format(fingerprint).orEmpty(),
            key = link.key,
            // The link's own server first: it is where the server's owner said to find it.
            addresses = (listOfNotNull(link.server?.let(KeptDiscovery::originOf)) + link.addresses).distinct(),
        )
    }

    private fun minutesUntil(timestamp: String): Int =
        runCatching { ((Instant.parse(timestamp) - clock.now()).inWholeSeconds + 59) / 60 }
            .getOrDefault(0L).toInt().coerceAtLeast(0)

    private fun setStep(step: EnrollmentStep) {
        _state.update { it.copy(step = step) }
    }

    private fun clearedCodeError(step: EnrollmentStep): EnrollmentStep =
        if (step is EnrollmentStep.EnterCode && step.error != null) step.copy(error = null) else step

    private fun clearedInviteError(step: EnrollmentStep): EnrollmentStep =
        if (step is EnrollmentStep.InviteCode && step.error != null) step.copy(error = null) else step

    private fun cleanPasscode(text: String): String = text.filter(Char::isDigit).take(6)

    companion object {
        /** Aliases of keys created by enrollment, as opposed to identities imported by the user. */
        const val IDENTITY_ALIAS_PREFIX = "ptt-device-"
    }
}

private const val CODE_LENGTH = 8
private val PASTED_CODE = Regex("""(?<![A-Za-z0-9])[A-Za-z0-9]{4}-?[A-Za-z0-9]{4}(?![A-Za-z0-9])""")

/**
 * Keeps what the user typed to letters, digits and dashes, at most [CODE_LENGTH] letters and digits.
 * Pasted text (e.g. a terminal line with "Code  K7QM-4XPD" or extra lines) is reduced to the first
 * code-shaped word in it. The server ignores case and dashes.
 */
/**
 * What an enrollment QR code holds (see `ptt-server enroll-code`). [server] is null when
 * it has none. Also who the server is and where: its key's [fingerprint] (64 hex digits; the app pins it from the
 * first connection, so an address the certificate doesn't list works), its DHT [key] and its [addresses].
 */
data class EnrollmentLink(
    val code: String,
    val server: String?,
    val fingerprint: String? = null,
    val key: String? = null,
    val addresses: List<String> = emptyList(),
) {
    /** The `ptt://enroll?…` link that [parseEnrollmentLink] reads back (at most 6 addresses, as the server's). */
    fun format(): String = io.ktor.http.URLBuilder("$LINK_SCHEME://enroll").apply {
        parameters.append("code", code)
        server?.let { parameters.append("server", it) }
        fingerprint?.let { parameters.append("fingerprint", it) }
        key?.let { parameters.append("key", it) }
        addresses.take(6).forEach { parameters.append("address", it) }
    }.buildString()
}

/**
 * `ptt://enroll?code=K7QM-4XPD&server=https%3A%2F%2Fhost%3A56400&fingerprint=…&key=…&address=…&address=…`; null
 * for any other link. A fingerprint or key that isn't 64 hex digits is left out, and addresses that aren't https.
 */
fun parseEnrollmentLink(link: String): EnrollmentLink? {
    val url = try {
        Url(com.chencohen.ptt.AppLinks.toApp(link.trim()))
    } catch (e: Exception) {
        return null
    }
    if (url.protocol.name != LINK_SCHEME || url.host != "enroll") return null
    val code = url.parameters["code"]?.takeIf { it.isNotBlank() } ?: return null
    fun hex64(name: String) = url.parameters[name]?.trim()?.lowercase()?.takeIf { v -> v.length == 64 && v.all { it in "0123456789abcdef" } }
    return EnrollmentLink(
        code = code,
        server = url.parameters["server"]?.takeIf { it.isNotBlank() },
        fingerprint = hex64("fingerprint"),
        key = hex64("key"),
        addresses = url.parameters.getAll("address").orEmpty().mapNotNull(KeptDiscovery::originOf).distinct(),
    )
}

/** What [EnrollmentController.openPasted] found in the clipboard. */
enum class PasteResult { LINK, CODE, NOTHING }

/** The scheme of enrollment links, `ptt://enroll?…` (the app opens them, AndroidManifest.xml). */
const val LINK_SCHEME = "ptt"

/** Whether [text] holds an Add contact code (`ptt://pair?…`), which only an enrolled phone can use. */
internal fun isContactCode(text: String): Boolean = com.chencohen.ptt.AppLinks.toApp(text).contains("${LINK_SCHEME}://${com.chencohen.ptt.messaging.PairCode.HOST}?")

private val LINK_IN_TEXT = Regex("""ptt://enroll\?[^\s<>"']+""")

/** The first `ptt://enroll?…` link in [text] that [parseEnrollmentLink] reads, without punctuation a sentence put after it. */
fun findEnrollmentLink(text: String): EnrollmentLink? =
    LINK_IN_TEXT.findAll(com.chencohen.ptt.AppLinks.toApp(text)).firstNotNullOfOrNull { parseEnrollmentLink(it.value.trimEnd('.', ',', ';', ')', ']', '!', '?')) }

internal fun cleanCode(input: String): String {
    val pasted = input.any(Char::isWhitespace) || input.count(Char::isLetterOrDigit) > CODE_LENGTH
    val candidate = if (pasted) PASTED_CODE.find(input)?.value ?: input else input
    var letters = 0
    return buildString {
        for (c in candidate.uppercase()) {
            when {
                c == '-' && letters in 1 until CODE_LENGTH -> append(c)
                c in 'A'..'Z' || c in '0'..'9' -> if (letters < CODE_LENGTH) append(c).also { letters++ }
            }
        }
    }
}

private fun Exception.toEnrollmentError(): EnrollmentError = when (this) {
    is InviteRejectedException -> EnrollmentError.Invite(
        when (reason) {
            InviteRejectedReason.INVALID_EMAIL -> InviteProblem.INVALID_EMAIL
            InviteRejectedReason.EMAIL_MISMATCH -> InviteProblem.EMAIL_MISMATCH
            InviteRejectedReason.EMAIL_TAKEN -> InviteProblem.EMAIL_TAKEN
            InviteRejectedReason.WRONG_PASSCODE -> InviteProblem.WRONG_PASSCODE
            InviteRejectedReason.RATE_LIMITED -> InviteProblem.RATE_LIMITED
            InviteRejectedReason.NO_MAIL -> InviteProblem.NO_MAIL
            InviteRejectedReason.OTHER_PHONE -> InviteProblem.OTHER_PHONE
            // The account was removed meanwhile: joining is the way in.
            InviteRejectedReason.NO_ACCOUNT -> InviteProblem.INVALID_INVITE
            InviteRejectedReason.INVALID_CSR -> return EnrollmentError.RequestRejected
            else -> InviteProblem.INVALID_INVITE
        }
    )
    is EnrollmentRejectedException -> when (reason) {
        EnrollmentRejectedReason.INVALID_CODE -> EnrollmentError.InvalidCode
        EnrollmentRejectedReason.RATE_LIMITED -> EnrollmentError.RateLimited
        else -> EnrollmentError.RequestRejected
    }
    else -> EnrollmentError.Unreachable(describe())
}

private fun ConnectionStatus.describe(): String = when (this) {
    is ConnectionStatus.Failed -> "HTTP $httpCode"
    is ConnectionStatus.Error -> message
    else -> toString()
}
