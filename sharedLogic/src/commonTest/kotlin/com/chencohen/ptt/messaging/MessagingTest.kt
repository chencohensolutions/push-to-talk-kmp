package com.chencohen.ptt.messaging

import kotlin.io.encoding.Base64
import com.chencohen.ptt.crypto.DeviceAddress
import com.chencohen.ptt.discovery.KeptDiscovery
import com.chencohen.ptt.relay.EnvelopeType
import com.chencohen.ptt.relay.PushKind
import com.chencohen.ptt.relay.Send
import com.chencohen.ptt.relay.SocketState
import com.chencohen.ptt.settings.EnrolledDevice
import com.chencohen.ptt.settings.KeyValueStore
import com.chencohen.ptt.settings.PttSettings
import com.chencohen.ptt.store.MemoryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class Prefs : KeyValueStore {
    val values = mutableMapOf<String, String>()
    override fun getString(key: String) = values[key]
    override fun putString(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}

private const val FINGERPRINT = "ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12"

/** One phone: its settings, engine, store and Messaging, against [server]. */
private class Phone(val server: FakeServer, val user: String, val number: Int, scope: TestScope, seed: Int, clock: () -> Long = { 1_000_000L }) {
    val settings = PttSettings(Prefs()).apply {
        serverUrl = "https://203.0.113.7:56400/query"
        identityAlias = "ptt-device-$user-$number"
        serverDiscovery = KeptDiscovery(fingerprint = FINGERPRINT, id = "ID")
        device = EnrolledDevice(user, number, "Pixel")
        // Live typing is on by default (2026-12-04): off here, as the tests that use it turn it on.
        liveTyping = false
    }
    val engine = FakeCryptoEngine(Random(seed))
    val store = MessagingStore(MemoryStore())
    val address = DeviceAddress(user, number)
    private val job = SupervisorJob()
    val work = CoroutineScope(scope.coroutineContext + job)
    val messaging = Messaging(settings, engine, store, server.api(address), server.connector(address), work, now = clock, random = Random(seed))
    val dispatcher = StandardTestDispatcher(scope.testScheduler)
    val pairing = PairingController(messaging, dispatcher, now = { 1_000_000L }, main = dispatcher, refreshCodes = false)
    val controller = MessagingController(messaging, dispatcher, main = dispatcher)

    val state get() = messaging.state.value

    fun stop() {
        pairing.close()
        controller.close()
        job.cancel()
    }
}

class MessagingTest {
    @Test
    fun anInviteLinkPairsAFriendWhoIsEnrolledAlready() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        hen.controller.start()
        dana.controller.start()
        advanceUntilIdle()

        hen.pairing.makeInvite(" Dana@Example.com ")
        advanceUntilIdle()
        val invite = assertNotNull(hen.pairing.currentState.invite)
        assertEquals("dana@example.com", invite.email)
        assertEquals("123456", invite.passcode)
        // Since 2026-12-06 the link carries its passcode: the link alone is the whole invite.
        assertEquals("123456", InviteLink.parse(invite.link)?.passcode)
        assertEquals(InviteLink.parse(invite.link), InviteLink.parse(invite.faceToFace))
        val link = assertNotNull(InviteLink.parse(invite.link))
        assertEquals("hen", link.inviter)
        assertEquals(FINGERPRINT, link.fingerprint)
        assertEquals(listOf("https://203.0.113.7:56400"), listOfNotNull(link.server))

        // Hen's own link is refused on her phone; on Dana's it asks "Pair with hen?", then pairs.
        assertTrue(hen.pairing.openInvite("Join me: ${invite.link}."))
        assertEquals(PairingStep.Failed(PairingError.OWN_CODE, "hen"), hen.pairing.currentState.step)
        // Dana, enrolled already, scans the invite's face-to-face QR code in Add contact: it redeems the invite.
        dana.pairing.scanned(invite.faceToFace)
        assertEquals(PairingStep.Scanned("hen"), dana.pairing.currentState.step)
        dana.pairing.pair()
        advanceUntilIdle()
        // Hen's phone knew the invite's secret, so it confirmed without a tap.
        assertEquals(PairingStep.Paired("hen"), dana.pairing.currentState.step)
        assertTrue(setOf("hen", "dana") in server.pairs)
        val henOnDana = assertNotNull(dana.store.contact("hen"))
        val danaOnHen = assertNotNull(hen.store.contact("dana"))
        assertTrue(henOnDana.paired && danaOnHen.paired)
        assertFalse(henOnDana.verified, "a link may have been forwarded: not verified")
        assertFalse(danaOnHen.verified)
        assertTrue(hen.state.requests.isEmpty())

        // The invite worked once.
        dana.pairing.back()
        dana.pairing.openInvite(invite.link)
        dana.pairing.pair()
        advanceUntilIdle()
        assertEquals(PairingStep.Failed(PairingError.EXPIRED, "hen"), dana.pairing.currentState.step)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aFamilyInviteCarriesTheNameAndTheInviterHearsWhoJoinedAndCanRemoveThem() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        val joined = mutableListOf<String>()
        hen.messaging.notifier = object : MessageNotifier {
            override fun incoming(contact: Contact, unread: List<TextMessage>) {}
            override fun read(user: String) {}
            override fun joined(contact: Contact) {
                joined += contact.user
            }
        }
        hen.controller.start()
        dana.controller.start()
        advanceUntilIdle()

        hen.pairing.makeFamilyInvite("  ", "dana@example.com")
        advanceUntilIdle()
        assertNull(hen.pairing.currentState.invite, "a name is needed")
        hen.pairing.makeFamilyInvite(" Dana ", "Dana@Example.com")
        advanceUntilIdle()
        val invite = assertNotNull(hen.pairing.currentState.invite)
        assertEquals("Dana", invite.name)
        val code = assertNotNull(InviteLink.parse(invite.link)).code
        assertEquals("Dana", server.inviteNames[code])
        assertEquals(24, server.inviteHours[code])
        assertEquals("dana@example.com", server.inviteEmails[code])

        dana.pairing.openInvite(invite.link)
        dana.pairing.pair()
        advanceUntilIdle()
        assertEquals(listOf("dana"), joined, "hen's phone says Dana joined")

        hen.messaging.removeInvited("dana")
        advanceUntilIdle()
        assertTrue(("hen" to "dana") in server.removedByInviter)
        assertNull(hen.store.contact("dana"))
        hen.stop()
        dana.stop()
    }

    @Test
    fun aPhoneEnrolledByAnInvitePairsWithTheInviterOnceItsKeysAreUp() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        hen.controller.start()
        advanceUntilIdle()
        val link = hen.messaging.newInvite(null).link
        server.displayNames["dana"] = "Dana Cohen"

        // What enrollWithInvite left: the inviter's code with the token the server gave.
        val dana = Phone(server, "dana", 1, this, 2)
        dana.settings.pendingInvitePair = link.pairCode(server.newToken("hen")).format()
        dana.controller.start()
        advanceUntilIdle()
        assertNull(dana.settings.pendingInvitePair)
        assertTrue(setOf("hen", "dana") in server.pairs)
        assertTrue(assertNotNull(dana.store.contact("hen")).paired)
        hen.messaging.refreshContacts()
        assertEquals("Dana Cohen", assertNotNull(hen.store.contact("dana")).displayName)
        hen.stop()
        dana.stop()
    }

    @Test
    fun anInviteLinkReadsBack() {
        val link = InviteLink(
            code = "abcdefghijklmnopqrstuv", server = "https://192.168.50.2:56400", fingerprint = FINGERPRINT,
            key = null, addresses = listOf("https://192.168.50.2:56400", "https://[2001:db8::1]:56400"), inviter = "hen",
            identityKey = byteArrayOf(5) + ByteArray(32) { it.toByte() }, secret = ByteArray(16) { 9 }, email = "dana@example.com",
            passcode = null,
        )
        assertEquals(link, InviteLink.parse(link.format()))
        // The face-to-face QR code carries the passcode too; a malformed one is left out.
        val faceToFace = link.withPasscode("042917")
        assertEquals(faceToFace, InviteLink.parse(faceToFace.format()))
        assertEquals("042917", InviteLink.parse(faceToFace.format())?.passcode)
        assertNull(InviteLink.parse(faceToFace.format().replace("p=042917", "p=0429"))?.passcode)
        assertEquals(link, InviteLink.find("Hen invited you: ${link.format()}!"))
        assertNull(InviteLink.parse(link.format().replace("v=1", "v=2")))
        assertNull(InviteLink.parse(link.format().replace("fingerprint=", "fingerprint=0")))
        assertEquals("abcdefghijklmnopqrstuv", link.enrollmentLink().code)
        assertEquals("ab12ab12ab12ab12", link.pairCode("t").server)
    }

    /** The invite's message: the steps, the link and the passcode, as Email the invite and Share send it. */
    @Test
    fun anInviteMessageCarriesTheLinkAndThePasscode() {
        val link = InviteLink(
            code = "abc123456defghijklmnop", server = "https://192.168.50.2:56400", fingerprint = "ab".repeat(32),
            key = null, addresses = emptyList(), inviter = "hen", identityKey = byteArrayOf(5) + ByteArray(32) { 3 },
            secret = ByteArray(16) { 1 }, email = "dana@example.com", passcode = null,
        ).format()
        val message = MadeInvite(link, "dana@example.com", 0, "hen", "042917", "$link&p=042917").message("Nov 29, 2026")
        assertEquals("hen invited you to Talk", message.subject)
        // In its web form, which mail and chat apps let you tap (AppLinks).
        assertContains(message.body, "Open this link on your phone: ${com.chencohen.ptt.AppLinks.web(link)}\n")
        assertContains(message.body, "type this code: 042 917")
        assertContains(message.body, "until Nov 29, 2026")

        // What the friend's phone finds in it when the whole message is pasted, and the link with it.
        assertEquals("042917", InviteMessage.passcodeIn(message.body))
        assertEquals(link, InviteLink.find(message.body)?.format())
        assertEquals("123456", InviteMessage.passcodeIn("code 123-456"))
        assertNull(InviteMessage.passcodeIn("only the link: $link"), "digits in the invite code aren't the passcode")
        assertNull(InviteMessage.passcodeIn("call 0521234567"))

        // mailto: the address, the subject and the body, percent-encoded with CRLF line ends.
        val mailto = message.mailto("dana@example.com")
        assertTrue(mailto.startsWith("mailto:dana@example.com?subject=hen%20invited%20you%20to%20Talk&body=hen%20invited"), mailto)
        assertContains(mailto, "%0D%0A%0D%0A1.%20Install")
        assertContains(mailto, "https%3A%2F%2Fchencohensolutions.github.io%2Fpush-to-talk-server-go%2Finvite%23v%3D1%26code%3Dabc123456defghijklmnop")
        assertContains(mailto, "weren%E2%80%99t")
        assertEquals(1, mailto.count { it == '&' }, "the link's own & is encoded")
    }

    @Test
    fun uploadsTheKeysOnceAndRefillsBelowTheMark() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        hen.controller.start()
        advanceUntilIdle()
        val ready = assertIs<KeysState.Ready>(hen.state.keys)
        assertEquals(100, ready.count.oneTimePrekeys)
        assertEquals(100, ready.count.oneTimeKyberPrekeys)
        assertNotNull(server.identityKeys["hen"])
        assertEquals(1, hen.engine.kyberPrekeys.count { it.value }, "one last-resort Kyber prekey")
        assertEquals(SocketState.Live, hen.state.socket)

        // Others use up all but 19 of the one-time prekeys: the next start uploads 100 more of each kind.
        val dana = server.api(DeviceAddress("dana", 1))
        server.identityKeys["dana"] = byteArrayOf(5)
        server.pairs += setOf("dana", "hen")
        repeat(81) { dana.prekeyBundles("hen", null) }
        hen.controller.stop()
        advanceUntilIdle()
        hen.controller.start()
        advanceUntilIdle()
        assertEquals(119, assertIs<KeysState.Ready>(hen.state.keys).count.oneTimePrekeys)
        assertEquals(1, hen.engine.kyberPrekeys.count { it.value }, "the last-resort key is uploaded once")
        hen.stop()
    }

    @Test
    fun aPhoneWithoutTheAccountsKeyDoesNotUploadOne() = runTest {
        val server = FakeServer()
        server.identityKeys["hen"] = byteArrayOf(0x05) + ByteArray(32) { 7 }
        val hen = Phone(server, "hen", 2, this, 1)
        hen.controller.start()
        advanceUntilIdle()
        assertEquals(KeysState.OtherIdentity, hen.state.keys)
        assertFalse(server.identityKeys["hen"]!!.contentEquals(hen.engine.identityKey()))
        hen.stop()
    }

    @Test
    fun twoUsersPairByQrCode() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        hen.controller.start()
        dana.controller.start()
        advanceUntilIdle()

        // Hen shows her code; Dana scans it. One scan pairs both (2026-12-06, hen): no "Pair with hen?" on Dana's
        // phone, and no second Pair on hen's.
        hen.pairing.open()
        advanceUntilIdle()
        val code = assertNotNull(hen.pairing.currentState.code)
        dana.pairing.scanned(code)
        assertEquals(PairingStep.Sending("hen"), dana.pairing.currentState.step)
        advanceUntilIdle()
        assertTrue(setOf("dana", "hen") in server.pairs)
        assertEquals(PairingStep.Paired("hen"), dana.pairing.currentState.step)
        assertTrue(dana.state.contacts.single().paired)
        assertTrue(dana.state.contacts.single().verified)

        // Hen's phone took the request with the code's secret by itself, says who added her, verified, with Undo.
        assertTrue(hen.state.requests.isEmpty())
        assertEquals(PairingStep.AddedBy("dana"), hen.pairing.currentState.step)
        assertTrue(hen.state.contacts.single { it.user == "dana" }.paired)
        assertTrue(hen.state.contacts.single { it.user == "dana" }.verified)
        // The server takes a code once: her screen shows a new one.
        val next = assertNotNull(hen.pairing.currentState.code)
        assertNotEquals(code, next, "a used code isn't shown again")

        // The safety numbers match, and each side's code verifies on the other.
        val henNumber = hen.messaging.safetyNumber("dana")!!
        val danaNumber = dana.messaging.safetyNumber("hen")!!
        assertEquals(henNumber.digits, danaNumber.digits)
        assertTrue(dana.messaging.verifyScanned("hen", henNumber.scannable))

        // A text goes end to end, both ways.
        dana.messaging.sendText("hen", "hello hen")
        advanceUntilIdle()
        assertEquals("hello hen", hen.state.lastMessages["dana"]?.body)
        hen.messaging.sendText("dana", "hi dana")
        advanceUntilIdle()
        assertEquals("hi dana", dana.state.lastMessages["hen"]?.body)
        assertTrue(server.queues.values.all { it.isEmpty() }, "every envelope was acknowledged")

        hen.stop()
        dana.stop()
    }

    @Test
    fun addSomeoneByEmailAsksThemAndTheirAddPairs() = runTest {
        // 2026-12-06 (hen): one door to add someone. Hen types Dana's email: she is on the server, so Add asks her, and
        // her phone shows "hen wants to add you" with Add; nothing pairs until she taps it.
        val server = FakeServer()
        server.emails["dana"] = "dana.cohen@example.com"
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        hen.controller.start()
        dana.controller.start()
        advanceUntilIdle()
        val asked = mutableListOf<String>()
        dana.messaging.notifier = object : MessageNotifier {
            override fun incoming(contact: Contact, unread: List<TextMessage>) {}
            override fun read(user: String) {}
            override fun pairAsked(user: String, displayName: String?) { asked += user }
        }

        hen.pairing.lookUp("noa@example.com")
        advanceUntilIdle()
        assertEquals(AddLookup.NotOnTalk("noa@example.com"), hen.pairing.currentState.lookup)
        hen.pairing.lookUp(" Dana.Cohen@example.com")
        advanceUntilIdle()
        assertEquals(AddLookup.Found("Dana.Cohen@example.com", "dana", null, false), hen.pairing.currentState.lookup)
        hen.pairing.ask("dana", null)
        advanceUntilIdle()
        assertEquals(AddLookup.Asked("dana", false), hen.pairing.currentState.lookup)
        assertFalse(setOf("hen", "dana") in server.pairs)
        assertEquals(listOf("hen"), asked)
        val request = dana.state.requests.single()
        assertTrue(request.asked && request.user == "hen")

        dana.pairing.answer("hen", add = true)
        advanceUntilIdle()
        assertTrue(setOf("hen", "dana") in server.pairs)
        assertTrue(dana.state.requests.isEmpty())
        assertTrue(hen.store.contact("dana")!!.paired && dana.store.contact("hen")!!.paired)
        assertFalse(hen.store.contact("dana")!!.verified, "asked by email: not verified")
        assertFalse(dana.store.contact("hen")!!.verified)
        dana.messaging.sendText("hen", "hi")
        advanceUntilIdle()
        assertEquals("hi", hen.state.lastMessages["dana"]?.body)
        hen.stop()
        dana.stop()
    }

    @Test
    fun anIgnoredAskPairsNobody() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        hen.controller.start()
        dana.controller.start()
        advanceUntilIdle()
        hen.pairing.ask("dana", "Dana Cohen")
        advanceUntilIdle()
        assertEquals("Dana Cohen", hen.store.contact("dana")?.displayName)
        dana.pairing.answer("hen", add = false)
        advanceUntilIdle()
        assertTrue(dana.state.requests.isEmpty())
        assertNull(dana.store.contact("hen"))
        assertFalse(setOf("hen", "dana") in server.pairs)
        hen.stop()
        dana.stop()
    }

    @Test
    fun undoUnpairsWhoeverScannedTheCode() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        hen.controller.start()
        dana.controller.start()
        advanceUntilIdle()
        hen.pairing.open()
        advanceUntilIdle()
        dana.pairing.scanned(assertNotNull(hen.pairing.currentState.code))
        advanceUntilIdle()
        assertEquals(PairingStep.AddedBy("dana"), hen.pairing.currentState.step)
        hen.pairing.undo()
        advanceUntilIdle()
        assertEquals(PairingStep.Showing, hen.pairing.currentState.step)
        assertFalse(setOf("hen", "dana") in server.pairs)
        hen.stop()
        dana.stop()
    }

    @Test
    fun anInviteForAGroupPutsTheFriendInItOnceTheyJoin() = runTest {
        // New group by an email nobody on the server has (2026-12-06): the invite carries the group; once the friend is
        // paired, the owner's phone invites them, and their phone joins by itself since the owner is a contact.
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        hen.controller.start()
        dana.controller.start()
        advanceUntilIdle()
        val added = mutableListOf<String>()
        dana.messaging.notifier = object : MessageNotifier {
            override fun incoming(contact: Contact, unread: List<TextMessage>) {}
            override fun read(user: String) {}
            override fun addedToGroup(group: Group) { added += group.name }
        }
        val group = hen.messaging.groups.create("Family", null)
        val made = hen.messaging.newGroupInvite("dana@example.com", "Dana", group.id)
        dana.pairing.openInvite(made.link.format())
        dana.pairing.pair()
        advanceUntilIdle()
        assertTrue(setOf("hen", "dana") in server.pairs)
        val held = dana.state.groups.single { it.id == group.id }
        assertTrue(held.isReader("dana"))
        assertFalse(held.isInvitation("dana"))
        assertEquals(listOf("Family"), added)
        hen.stop()
        dana.stop()
    }

    @Test
    fun addSomeoneSuggestsGroupMembersWhoArentContacts() {
        val me = "dana"
        val group = Group(
            "g1", "hen", name = "Family", version = 2,
            members = listOf(GroupMember("hen", "k"), GroupMember("dana", "k"), GroupMember("noa", "k"), GroupMember("eli", "k")),
            serverMembers = listOf("hen", "dana", "noa", "eli"), createdAt = 0,
        )
        val state = MessagingState(
            contacts = listOf(Contact(user = "hen", identityKey = "k", paired = true, addedAt = 0)),
            requests = listOf(PairRequest("eli", "k", 0)),
            groups = listOf(group),
        )
        assertEquals(listOf(AddSuggestion("noa", "noa", "Family")), suggestionsOf(state, me))
    }

    /** Hen and Dana paired by QR code (verified on hen's side), both phones started. */
    @Test
    fun everyPhoneFilesAMessageAtTheServersTimeAndShowsWhenItWasSent() = runTest {
        // 2026-12-07 (hen: "is it possible that the order will be consistent over all members?"): my own message moves
        // to the time the server gave it, where Dana's phone has it; both show when it was sent, on the server's clock.
        val server = FakeServer()
        // Hen's clock is 5 minutes behind; the fake server's is at about 1 000 000.
        val hen = Phone(server, "hen", 1, this, 1, clock = { 700_000L })
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        dana.messaging.sendText("hen", "hello")
        advanceUntilIdle()
        val sent = hen.messaging.sendText("dana", "hi")
        advanceUntilIdle()
        val mine = assertNotNull(hen.store.message(sent.id))
        val theirs = assertNotNull(dana.store.message(sent.id))
        assertEquals(theirs.at, mine.at, "filed at the same time on both phones")
        assertTrue(mine.at > 900_000L, "the server's time, not hen's clock")
        assertEquals(mine.sentAt, theirs.sentAt, "the same send time on both")
        // Hen's next message, written while offline, is sent at the server's time by the offset she learned.
        assertTrue(kotlin.math.abs(hen.messaging.serverClock.offset() - 300_000L) < 10_000L)
        hen.stop()
        dana.stop()
    }

    private suspend fun TestScope.pairedByQr(server: FakeServer, hen: Phone, dana: Phone) {
        hen.controller.start()
        dana.controller.start()
        advanceUntilIdle()
        hen.pairing.open()
        advanceUntilIdle()
        dana.pairing.scanned(assertNotNull(hen.pairing.currentState.code))
        dana.pairing.pair()
        advanceUntilIdle()
        hen.pairing.review("dana")
        hen.pairing.accept()
        advanceUntilIdle()
        assertTrue(setOf("dana", "hen") in server.pairs)
    }

    @Test
    fun anAdminsPhoneSharesAnEnrollmentLinkThatTheWizardReads() = runTest {
        val server = FakeServer()
        server.admins += "hen"
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)

        assertTrue(hen.messaging.isAdmin())
        assertFalse(dana.messaging.isAdmin())
        val (link, _) = hen.messaging.enrollmentLinkFor("dana")
        assertTrue(link.startsWith(com.chencohen.ptt.AppLinks.WEB + "enroll#"), link)
        val read = assertNotNull(com.chencohen.ptt.enrollment.findEnrollmentLink("Open this link: $link."))
        assertEquals("dana", server.enrollmentCodes[read.code])
        assertEquals(hen.settings.serverFingerprint, read.fingerprint)
        assertEquals(com.chencohen.ptt.AppLinks.WEB + "enroll#" + link.substringAfter('#'), com.chencohen.ptt.AppLinks.web(read.format()))

        val refused = assertFailsWith<ApiException> { dana.messaging.enrollmentLinkFor("hen") }
        assertEquals(ApiCodes.NOT_ADMIN, refused.code)
    }

    @Test
    fun aSecondPhoneLinksAndGetsTheKeyAndTheContacts() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)

        // Hen's phone shows Link a phone; her new phone enrolled with its code (device 2) and starts.
        val (code, _) = hen.messaging.newLinkCode()
        assertEquals("hen", code.user)
        assertEquals(1, code.device)
        assertEquals("LINK-${code.code.removePrefix("LINK-")}", code.code)
        assertEquals(code, LinkCode.parse(code.format()))
        val second = Phone(server, "hen", 2, this, 3)
        second.settings.pendingLink = code.format()
        second.controller.start()
        advanceUntilIdle()

        // The request reached hen's phone, which answered once: the new phone has the same identity key and Dana.
        assertNull(second.settings.pendingLink)
        assertIs<KeysState.Ready>(second.state.keys)
        assertContentEquals(hen.engine.identityKey(), second.engine.identityKey())
        assertTrue(second.engine.registrationId() != 0)
        val danaThere = second.state.contacts.single()
        assertEquals("dana", danaThere.user)
        assertTrue(danaThere.verified, "verified on hen's phone, so on the linked one too")
        assertEquals(2, hen.state.linkedDevice)
        assertTrue(hen.store.linkOffers().isEmpty(), "the code is used up")

        // Both of hen's phones get Dana's texts, and see what the other sent.
        dana.messaging.sendText("hen", "to both")
        advanceUntilIdle()
        assertEquals("to both", hen.state.lastMessages["dana"]?.body)
        assertEquals("to both", second.state.lastMessages["dana"]?.body)
        second.messaging.sendText("dana", "from the new one")
        advanceUntilIdle()
        assertEquals("from the new one", dana.state.lastMessages["hen"]?.body)
        assertTrue(hen.store.messages().any { it.outgoing && it.user == "dana" && it.body == "from the new one" }, "the copy for hen's other phone")

        // A change on one of hen's phones reaches the other: Dana no longer verified, then a new contact.
        hen.messaging.setVerified("dana", false)
        advanceUntilIdle()
        assertFalse(second.store.contact("dana")!!.verified)
        val ori = Phone(server, "ori", 1, this, 4)
        ori.controller.start()
        advanceUntilIdle()
        second.pairing.open()
        advanceUntilIdle()
        ori.pairing.scanned(assertNotNull(second.pairing.currentState.code))
        ori.pairing.pair()
        advanceUntilIdle()
        second.pairing.review("ori")
        second.pairing.accept()
        advanceUntilIdle()
        val oriOnHen = assertNotNull(hen.store.contact("ori"))
        assertTrue(oriOnHen.verified, "paired in person on the other phone: verified here too")
        assertContentEquals(ori.engine.identityKey(), hen.engine.trustedIdentity("ori"))

        listOf(hen, dana, second, ori).forEach { it.stop() }
    }

    @Test
    fun aPhoneSeesItsUsersPhonesAndRevokesAnother() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val (code, _) = hen.messaging.newLinkCode()
        val second = Phone(server, "hen", 2, this, 3)
        second.settings.pendingLink = code.format()
        second.controller.start()
        advanceUntilIdle()

        // This phone first, then by number; Dana's phone isn't hen's.
        val devices = hen.messaging.myDevices()
        assertEquals(listOf(1, 2), devices.map { it.deviceNumber })
        assertTrue(devices[0].current)
        assertFalse(devices[1].current)

        // Not itself; the other one, and then it gets nothing more.
        assertFalse(hen.messaging.revokeDevice(1))
        assertTrue(hen.messaging.revokeDevice(2))
        assertTrue(DeviceAddress("hen", 2) in server.revoked)
        assertEquals(listOf(1), hen.messaging.myDevices().map { it.deviceNumber })
        dana.messaging.sendText("hen", "only the first")
        advanceUntilIdle()
        assertEquals("only the first", hen.state.lastMessages["dana"]?.body)
        assertTrue(second.state.lastMessages["dana"]?.body != "only the first")

        listOf(hen, dana, second).forEach { it.stop() }
    }

    @Test
    fun aLinkRequestWithoutTheCodesSecretGetsNothing() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        hen.controller.start()
        advanceUntilIdle()
        val (code, _) = hen.messaging.newLinkCode()

        // Someone with a code for hen's account but not the QR code's secret (a code from the admin, say).
        val other = Phone(server, "hen", 2, this, 3)
        other.settings.pendingLink = code.copy(secret = ByteArray(LinkCode.SECRET_BYTES) { 9 }).format()
        other.controller.start()
        advanceUntilIdle()
        assertEquals(KeysState.Linking("hen", 1), other.state.keys)
        assertNull(other.engine.identityKey())
        assertNull(hen.state.linkedDevice)
        assertEquals(1, hen.store.linkOffers().size, "the real code still works")

        // Another user's phone can't send hen's phone a PROVISIONING envelope at all.
        val dana = Phone(server, "dana", 1, this, 2)
        dana.settings.pendingLink = code.format()
        dana.controller.start()
        advanceUntilIdle()
        assertNull(dana.store.linkJoin, "a code for another account is ignored")
        assertNull(hen.state.linkedDevice)

        listOf(hen, other, dana).forEach { it.stop() }
    }

    @Test
    fun linkCodesRoundTrip() {
        val code = LinkCode(
            code = "K7QM-4XPD", server = "https://203.0.113.7:56400", fingerprint = FINGERPRINT, key = null,
            addresses = listOf("https://192.168.50.2:56400"), user = "hen", device = 3, secret = ByteArray(32) { it.toByte() },
        )
        val text = code.format()
        assertTrue(text.startsWith("ptt://link?v=1&code=K7QM-4XPD"))
        assertEquals(code, LinkCode.parse(text))
        assertEquals(code, LinkCode.find("look: $text."))
        assertNull(LinkCode.parse(text.replace("v=1", "v=2")), "a newer version")
        assertNull(LinkCode.parse(text.replace("&d=3", "&d=0")))
        assertNull(LinkCode.parse(text.replace("ptt://link", "ptt://pair")))
        assertEquals(code.enrollmentLink().code, "K7QM-4XPD")
    }

    @Test
    fun textsAreDeliveredAndReadWithReceipts() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val notified = mutableListOf<String>()
        val readOn = mutableListOf<String>()
        hen.messaging.notifier = object : MessageNotifier {
            override fun incoming(contact: Contact, unread: List<TextMessage>) {
                notified += unread.joinToString("|") { it.body }
            }

            override fun read(user: String) {
                readOn += user
            }
        }

        val sent = dana.messaging.sendText("hen", "hi hen")
        advanceUntilIdle()
        assertEquals(PushKind.MESSAGE, server.pushKinds.last { it != PushKind.SYNC && it != PushKind.NONE })
        assertEquals(PushKind.NONE, server.pushKinds.last(), "the received receipt wakes no one (2026-12-06, hen)")
        val got = hen.store.messagesWith("dana").single()
        assertEquals(sent.id, got.id, "the text's own id on both phones")
        assertFalse(got.read)
        assertEquals(1, hen.state.unread["dana"])
        assertEquals(listOf("hi hen"), notified)
        assertEquals(MessageStatus.DELIVERED, dana.store.message(sent.id)!!.status)

        hen.messaging.markRead("dana")
        advanceUntilIdle()
        assertEquals(MessageStatus.READ, dana.store.message(sent.id)!!.status)
        assertNull(hen.state.unread["dana"])
        assertEquals(listOf("dana"), readOn)
        assertEquals(PushKind.SYNC to "hen", server.pushKinds.last() to server.pushUsers.last(), "a read receipt wakes only hen's own other phones")
        assertEquals(1_000_000L, dana.store.message(sent.id)!!.readAt!! / 1_000_000L * 1_000_000L, "read at the server's time")

        // A conversation on screen reads what comes in at once, with no notification.
        hen.messaging.openChat = "dana"
        val second = dana.messaging.sendText("hen", "again")
        // Not until idle: the open chat keeps telling dana it is in view (ViewingContent, every 20 s).
        advanceTimeBy(2_000)
        assertEquals(MessageStatus.READ, dana.store.message(second.id)!!.status)
        assertEquals(1, notified.size)
        hen.messaging.openChat = null
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun tellMeWhenTellsOnceWhenMyMessagesArriveAndWhenTheyAreRead() = runTest {
        // 2026-12-17 (hen: "notified somehow when the recipient read the messages or when the recipient becomes
        // available if it phone was offline"): one-time asks, this phone only.
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val told = mutableListOf<TellNotice>()
        hen.messaging.notifier = object : MessageNotifier {
            override fun incoming(contact: Contact, unread: List<TextMessage>) {}
            override fun read(user: String) {}
            override fun told(notice: TellNotice) {
                told += notice
            }
        }

        // Dana's phone is off: two texts wait on the server, and hen asks to be told when they arrive.
        dana.controller.stop()
        advanceUntilIdle()
        hen.messaging.sendText("dana", "landed! waiting for the bags")
        val second = hen.messaging.sendText("dana", "where should I meet you?")
        advanceUntilIdle()
        hen.messaging.setTell("dana", TellKind.ARRIVES, true)
        hen.messaging.setTell("dana", TellKind.READS, true)
        advanceUntilIdle()
        assertTrue("dana" in hen.state.talkSettings.tellArrives)
        assertTrue(ChatOptions.view(hen.state.talkSettings, "dana", 1_000_000L, 0).tellArrives)
        assertTrue(told.isEmpty())
        assertEquals(mapOf("dana" to TellAsk(null, 0)), hen.settings.tellArrives, "kept on the phone")

        // Her phone is back: told once, for both, and the ask is off.
        dana.controller.start()
        advanceUntilIdle()
        val arrived = told.single()
        assertEquals(TellKind.ARRIVES, arrived.kind)
        assertEquals(2, arrived.count)
        assertEquals(second.id, arrived.last.id)
        assertFalse("dana" in hen.state.talkSettings.tellArrives)
        assertTrue(hen.settings.tellArrives.isEmpty())
        assertTrue("dana" in hen.state.talkSettings.tellReads, "reading still waits")

        // She reads them: told, with the last one; no other notice comes later.
        dana.messaging.markRead("hen")
        advanceUntilIdle()
        assertEquals(listOf(TellKind.ARRIVES, TellKind.READS), told.map { it.kind })
        assertEquals(2, told[1].count)
        assertEquals(second.id, told[1].last.id)
        assertTrue(hen.state.talkSettings.tellReads.isEmpty())
        hen.messaging.sendText("dana", "here")
        advanceUntilIdle()
        assertEquals(2, told.size, "one time only")
        listOf(hen, dana).forEach { it.stop() }
    }

    /** The "Tell me when" asks [server] took, with each Send's push kind. */
    private fun FakeServer.tellAsks(): List<Pair<Send, TellAskContent>> =
        accepted.mapNotNull { send -> contentOf(send)?.tellAsk?.let { send to it } }

    /** The receipts that woke [user] alone (PUSH_MESSAGE with push_user: "Tell me when"'s answers). */
    private fun FakeServer.wakesFor(user: String): List<ReceiptContent> =
        accepted.filter { it.pushKind == PushKind.MESSAGE && it.pushUser == user }.mapNotNull { contentOf(it)?.receipt }

    /** A notifier that keeps what "Tell me when" told. */
    private fun Phone.toldList(): MutableList<TellNotice> {
        val told = mutableListOf<TellNotice>()
        messaging.notifier = object : MessageNotifier {
            override fun incoming(contact: Contact, unread: List<TextMessage>) {}
            override fun read(user: String) {}
            override fun told(notice: TellNotice) {
                told += notice
            }
        }
        return told
    }

    @Test
    fun readsIsToldToTheOtherPhoneAndItArrivesToTheServer() = runTest {
        // 2026-12-17 (hen: "how come the client know when message arrives or read? the server need to notify no?"):
        // receipts wake no one, so Dana reads goes to dana's phone, which sends the answering receipt with a wake-up for
        // hen. It arrives asks the server (hen: "why bother danas phone? can't tge server handle this?"): it tells hen's
        // phone itself (ARRIVED, with a message push), and dana's phone answers nothing for it.
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val told = hen.toldList()

        dana.controller.stop()
        advanceUntilIdle()
        val first = hen.messaging.sendText("dana", "landed")
        advanceUntilIdle()
        assertTrue(server.tellAsks().isEmpty(), "no ask, nothing told")

        // Turned on: reading is told to dana's phone, queued with no push, naming what waits; arriving to the server.
        hen.messaging.setTell("dana", TellKind.ARRIVES, true)
        hen.messaging.setTell("dana", TellKind.READS, true)
        advanceUntilIdle()
        val (askSend, ask) = server.tellAsks().last()
        assertEquals(TellAskContent(arrives = false, reads = true, ids = listOf(first.id)), ask)
        assertEquals(PushKind.NONE, askSend.pushKind)
        assertFalse(askSend.ephemeral, "queued for a phone that is away")
        assertEquals(setOf(FakeServer.Watch(hen.address, "dana", "")), server.watches)

        // A message sent while it is on: reading told again behind it, naming it; the watch set again (it waits for it too).
        val second = hen.messaging.sendText("dana", "where are you?")
        advanceUntilIdle()
        val (afterSend, again) = server.tellAsks().last()
        assertEquals(listOf(first.id, second.id), again.ids)
        assertTrue(server.accepted.indexOf(afterSend) > server.accepted.indexOfFirst { server.contentOf(it)?.text?.id == second.id })
        assertEquals(2, server.watchCalls.count { it == Triple(hen.address, "dana", true) })
        assertTrue(server.wakesFor("hen").isEmpty())

        // Hen's phone dozes, dana's is back: it takes them and answers nothing for It arrives; the server keeps hen's
        // ARRIVED, and hen's phone tells once it wakes.
        hen.controller.stop()
        advanceUntilIdle()
        dana.controller.start()
        advanceUntilIdle()
        assertTrue(server.wakesFor("hen").isEmpty(), "dana's phone woke no one")
        assertTrue(server.watches.isEmpty(), "told, once")
        assertEquals(EnvelopeType.ARRIVED, server.queues[hen.address].orEmpty().single { it.type == EnvelopeType.ARRIVED }.type)
        assertEquals(TellWake(second.id, dana.store.message(second.id)!!.at), dana.settings.tellWakes["hen"]?.get("hen"), "reading waits, kept")
        hen.controller.start()
        advanceUntilIdle()
        assertEquals(TellKind.ARRIVES, told.single().kind)
        assertEquals(2, told.single().count)
        assertEquals(second.id, told.single().last.id)
        assertFalse("dana" in hen.state.talkSettings.tellArrives, "told")

        // She reads: the usual receipt (her own other phones), then the same receipt waking hen, and it is forgotten.
        dana.messaging.markRead("hen")
        advanceUntilIdle()
        val wakes = server.wakesFor("hen")
        assertEquals(1, wakes.size)
        assertTrue(wakes[0].read)
        assertTrue(second.id in wakes[0].ids)
        assertTrue(server.accepted.any { it.pushKind == PushKind.SYNC && it.pushUser == "dana" && server.contentOf(it)?.receipt?.read == true }, "her own other phones as before")
        assertTrue(dana.settings.tellWakes.isEmpty())
        assertTrue(hen.state.talkSettings.tellReads.isEmpty())
        assertEquals(listOf(TellKind.ARRIVES, TellKind.READS), told.map { it.kind })

        // Fired asks tell nothing more: a later message read wakes no one, and no watch is set.
        val asksBefore = server.tellAsks().size
        val watchesBefore = server.watchCalls.size
        hen.messaging.sendText("dana", "here")
        advanceUntilIdle()
        dana.messaging.markRead("hen")
        advanceUntilIdle()
        assertEquals(asksBefore, server.tellAsks().size, "an ask that told isn't sent again")
        assertEquals(watchesBefore, server.watchCalls.size)
        assertEquals(1, server.wakesFor("hen").size, "only once")
        assertEquals(2, told.size)
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun itArrivesWaitsForTheNextMessageAndIsCancelledOnTheServer() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val told = hen.toldList()
        hen.messaging.sendText("dana", "one")
        advanceUntilIdle()

        // Everything of mine is there: the ask waits for my next message, and the server isn't asked until it goes.
        hen.messaging.setTell("dana", TellKind.ARRIVES, true)
        advanceUntilIdle()
        assertTrue(server.watchCalls.isEmpty())
        assertTrue(server.tellAsks().isEmpty(), "dana's phone isn't told of It arrives")
        dana.controller.stop()
        advanceUntilIdle()
        val two = hen.messaging.sendText("dana", "two")
        advanceUntilIdle()
        assertEquals(listOf(Triple(hen.address, "dana", true)), server.watchCalls)
        assertTrue(told.isEmpty())

        // Cancelled: the server forgets it, and her phone coming back tells nothing.
        hen.messaging.setTell("dana", TellKind.ARRIVES, false)
        advanceUntilIdle()
        assertEquals(Triple(hen.address, "dana", false), server.watchCalls.last())
        assertTrue(server.watches.isEmpty())
        dana.controller.start()
        advanceUntilIdle()
        assertTrue(told.isEmpty())

        // On again, with what waits already taken: the server tells at once (her delivered receipt may come first:
        // either fires it, once).
        dana.controller.stop()
        advanceUntilIdle()
        val three = hen.messaging.sendText("dana", "three")
        advanceUntilIdle()
        hen.messaging.setTell("dana", TellKind.ARRIVES, true)
        advanceUntilIdle()
        dana.controller.start()
        advanceUntilIdle()
        assertEquals(1, told.size)
        assertEquals(three.id, told.single().last.id)
        assertNotEquals(two.id, told.single().last.id)
        assertTrue(server.watches.isEmpty())
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun theServersArrivedFiresItWithoutAReceiptAndNotForAMessageItDidntSee() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val told = hen.toldList()
        // Dana's receipts never reach hen: only the server's ARRIVED can tell.
        server.refuseSendsTo += "hen"

        dana.controller.stop()
        advanceUntilIdle()
        val one = hen.messaging.sendText("dana", "one")
        advanceUntilIdle()
        hen.messaging.setTell("dana", TellKind.ARRIVES, true)
        advanceUntilIdle()
        // Hen's phone is away while dana's takes it, and writes another meanwhile (still on the phone): the ARRIVED that
        // waits was about "one" only, so it tells nothing and the watch is set again behind "two".
        hen.controller.stop()
        advanceUntilIdle()
        dana.controller.start()
        advanceUntilIdle()
        assertEquals(1, server.arrivedTold.size)
        dana.controller.stop()
        advanceUntilIdle()
        val two = hen.messaging.sendText("dana", "two")
        advanceUntilIdle()
        assertEquals(MessageStatus.PENDING, hen.store.message(two.id)!!.status)
        hen.controller.start()
        advanceUntilIdle()
        assertTrue(told.isEmpty(), "not for a message the server hadn't seen")
        assertTrue("dana" in hen.state.talkSettings.tellArrives)
        assertEquals(setOf(FakeServer.Watch(hen.address, "dana", "")), server.watches)
        assertNotEquals(MessageStatus.DELIVERED, hen.store.message(one.id)!!.status, "no receipt came")

        dana.controller.start()
        advanceUntilIdle()
        assertEquals(2, server.arrivedTold.size)
        assertEquals(2, told.single().count)
        assertEquals(two.id, told.single().last.id)
        assertFalse("dana" in hen.state.talkSettings.tellArrives)
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun itArrivesWithAServerThatCantWatchOrCantBeReached() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val told = hen.toldList()

        // Unreachable when it is set: kept, and set once connected again.
        dana.controller.stop()
        advanceUntilIdle()
        hen.messaging.sendText("dana", "one")
        advanceUntilIdle()
        server.watchFails = 1
        hen.messaging.setTell("dana", TellKind.ARRIVES, true)
        advanceUntilIdle()
        assertEquals(setOf("dana"), hen.settings.tellWatchesUnsent)
        assertTrue(server.watches.isEmpty())
        hen.controller.stop()
        advanceUntilIdle()
        hen.controller.start()
        advanceUntilIdle()
        assertTrue(hen.settings.tellWatchesUnsent.isEmpty())
        assertEquals(setOf(FakeServer.Watch(hen.address, "dana", "")), server.watches)
        dana.controller.start()
        advanceUntilIdle()
        assertEquals(1, told.size)

        // A server from before watchArrival: nothing breaks, nothing is kept to try again, and the ask fires on dana's
        // delivered receipt as before.
        server.watchesKnown = false
        dana.controller.stop()
        advanceUntilIdle()
        val two = hen.messaging.sendText("dana", "two")
        advanceUntilIdle()
        hen.messaging.setTell("dana", TellKind.ARRIVES, true)
        advanceUntilIdle()
        assertTrue(hen.settings.tellWatchesUnsent.isEmpty())
        assertTrue("dana" in hen.state.talkSettings.tellArrives)
        dana.controller.start()
        advanceUntilIdle()
        assertEquals(2, told.size)
        assertEquals(two.id, told.last().last.id)
        assertFalse("dana" in hen.state.talkSettings.tellArrives)
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun aCancelledAskIsForgottenAndReadReceiptsOffWakeNoOne() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)

        val first = hen.messaging.sendText("dana", "one")
        advanceUntilIdle()
        hen.messaging.setTell("dana", TellKind.READS, true)
        advanceUntilIdle()
        assertEquals(first.id, dana.settings.tellWakes["hen"]?.get("hen")?.id)

        // Cancelled: both off, and her phone forgets it.
        hen.messaging.setTell("dana", TellKind.READS, false)
        advanceUntilIdle()
        assertEquals(TellAskContent(arrives = false, reads = false, ids = emptyList()), server.tellAsks().last().second)
        assertTrue(dana.settings.tellWakes.isEmpty())
        dana.messaging.markRead("hen")
        advanceUntilIdle()
        assertTrue(server.wakesFor("hen").isEmpty())

        // Show I've read off for hen: nothing is kept, and reading sends nothing, as ever.
        dana.settings.hideReadChats = setOf("hen")
        val second = hen.messaging.sendText("dana", "two")
        advanceUntilIdle()
        hen.messaging.setTell("dana", TellKind.READS, true)
        advanceUntilIdle()
        assertTrue(dana.settings.tellWakes.isEmpty())
        val sendsBefore = server.accepted.size
        dana.messaging.markRead("hen")
        advanceUntilIdle()
        assertTrue(server.accepted.drop(sendsBefore).none { server.contentOf(it)?.receipt?.read == true })
        assertTrue(server.wakesFor("hen").isEmpty())
        assertTrue("dana" in hen.state.talkSettings.tellReads, "still waiting on hen's phone")
        assertNotEquals(MessageStatus.READ, hen.store.message(second.id)!!.status)
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun theReaderDecidesWhetherTheyShowTheyRead() = runTest {
        // 2026-12-05 (hen saw no read circle of Sharon's): the reader's phone decides. Hiding one's presence doesn't
        // hide reading; Show I've read off for the chat does, even for a chat on screen that reads at once.
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)

        hen.settings.presenceVisible = false
        val first = dana.messaging.sendText("hen", "one")
        advanceUntilIdle()
        hen.messaging.markRead("dana")
        advanceUntilIdle()
        assertEquals(MessageStatus.READ, dana.store.message(first.id)!!.status, "presence hidden: still told")

        hen.settings.hideReadChats = setOf("dana")
        hen.messaging.openChat = "dana"
        val second = dana.messaging.sendText("hen", "two")
        advanceTimeBy(2_000)
        assertTrue(hen.store.message(second.id)!!.read, "read here all the same")
        assertEquals(MessageStatus.DELIVERED, dana.store.message(second.id)!!.status, "Show I've read off: not told")
        hen.messaging.openChat = null

        // Shown again: what is read from here on is told.
        hen.settings.hideReadChats = emptySet()
        val third = dana.messaging.sendText("hen", "three")
        advanceUntilIdle()
        hen.messaging.markRead("dana")
        advanceUntilIdle()
        assertEquals(MessageStatus.READ, dana.store.message(third.id)!!.status)
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun anEditReplacesTheTextOnTheirPhoneAndOnlyTheAuthorCanEdit() = runTest {
        // 2026-11-24 (hen): editing a sent text.
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val sent = hen.messaging.sendText("dana", "see you at 5")
        val theirs = dana.messaging.sendText("hen", "ok")
        advanceUntilIdle()
        assertTrue(hen.messaging.editText(sent.id, "see you at 6"))
        advanceUntilIdle()
        assertEquals("see you at 6", hen.store.message(sent.id)!!.body)
        assertNotNull(hen.store.message(sent.id)!!.editedAt)
        assertEquals("see you at 6", dana.store.message(sent.id)!!.body, "their phone has the new text")
        assertEquals(hen.store.message(sent.id)!!.editedAt, dana.store.message(sent.id)!!.editedAt, "and \"edited\"")
        // Not mine: hen can't edit dana's text, and dana can't edit hen's.
        assertFalse(hen.messaging.editText(theirs.id, "nope"))
        dana.messaging.editText(sent.id, "hacked")
        advanceUntilIdle()
        assertEquals("see you at 6", hen.store.message(sent.id)!!.body)
        assertEquals("see you at 6", dana.store.message(sent.id)!!.body)
        // An id nobody has: nothing changes.
        assertFalse(hen.messaging.editText("no-such-id", "x"))
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun aDeleteRemovesItForEveryoneAndOnlyTheAuthorCanDelete() = runTest {
        // 2026-11-24 (hen): delete for everyone.
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val mine = hen.messaging.sendText("dana", "oops")
        val theirs = dana.messaging.sendText("hen", "keep this")
        advanceUntilIdle()
        // Not the author: nothing changes, on either side.
        assertFalse(hen.messaging.deleteMessage(theirs.id))
        dana.messaging.deleteMessage(mine.id)
        advanceUntilIdle()
        assertEquals("oops", hen.store.message(mine.id)?.body)
        assertEquals("oops", dana.store.message(mine.id)?.body)
        // An id nobody has: ignored.
        assertFalse(hen.messaging.deleteMessage("no-such-id"))
        // The author: gone on hen's phone, a "Message deleted" mark on dana's.
        assertTrue(hen.messaging.deleteMessage(mine.id))
        advanceUntilIdle()
        assertNull(hen.store.message(mine.id))
        val left = dana.store.message(mine.id)!!
        assertTrue(left.deleted)
        assertEquals("", left.body)
        assertEquals("keep this", hen.store.message(theirs.id)?.body)
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun deletingSeveralForEveryoneOrForMe() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val a = hen.messaging.sendText("dana", "one")
        val b = hen.messaging.sendText("dana", "two")
        val theirs = dana.messaging.sendText("hen", "three")
        advanceUntilIdle()
        assertNotNull(hen.store.message(a.id)!!.deliveredAt, "when it reached them (Info)")
        // For everyone: only mine go (theirs and an unknown id are skipped).
        assertEquals(2, hen.messaging.deleteMessages(listOf(a.id, b.id, theirs.id, "no-such-id")))
        advanceUntilIdle()
        assertNull(hen.store.message(a.id))
        assertNull(hen.store.message(b.id))
        assertTrue(dana.store.message(a.id)!!.deleted && dana.store.message(b.id)!!.deleted)
        assertEquals("three", hen.store.message(theirs.id)?.body)
        // For me: theirs, here only; nothing reaches dana.
        assertEquals(1, hen.messaging.deleteForMe(listOf(theirs.id, "no-such-id")))
        advanceUntilIdle()
        assertNull(hen.store.message(theirs.id))
        assertEquals("three", dana.store.message(theirs.id)?.body)
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun theCaretRidesWithLiveTextAndLiveEdits() = runTest {
        // 2026-11-24 (hen): where the writer's caret is, live.
        val frame = Content(edit = EditContent("m1", "hello", stage = EditContent.LIVE, selStart = 2, selEnd = 4), typing = TypingContent(true, "hey", 3, 3))
        val back = ContentCodec.decode(ContentCodec.encode(frame))!!
        assertEquals(2, back.edit!!.selStart)
        assertEquals(4, back.edit!!.selEnd)
        assertEquals(3, back.typing!!.selStart)
        // An older frame has none.
        assertEquals(-1, ContentCodec.decode(ContentCodec.encode(Content(typing = TypingContent(true, "x"))))!!.typing!!.selStart)

        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(liveTyping = true, liveTypingFor = mapOf("dana" to true)))
        val sent = hen.messaging.sendText("dana", "hello")
        advanceUntilIdle()
        hen.messaging.editLive(sent.id, "hello you", 6, 9)
        hen.messaging.draft("dana", "and", 1, 1)
        advanceTimeBy(500)
        assertEquals(6, dana.state.liveEdits[sent.id]?.selStart)
        assertEquals(9, dana.state.liveEdits[sent.id]?.selEnd)
        assertEquals(1, dana.state.drafts["hen"]?.selStart)
        // A caret move alone goes too.
        hen.messaging.draft("dana", "and", 3, 3)
        advanceTimeBy(500)
        assertEquals(3, dana.state.drafts["hen"]?.selStart)
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun aLateLiveEditAfterTheSavedEditShowsNothing() = runTest {
        // 2026-11-24 (hen): "Editing…" stayed on the other phone after the edit was saved.
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(liveTyping = true, liveTypingFor = mapOf("dana" to true)))
        val sent = hen.messaging.sendText("dana", "see you at 5")
        advanceUntilIdle()
        hen.messaging.editLive(sent.id, "see you at 6")
        advanceTimeBy(500)
        assertTrue(sent.id in dana.state.liveEdits)
        assertTrue(hen.messaging.editText(sent.id, "see you at 6"))
        advanceTimeBy(500)
        assertFalse(sent.id in dana.state.liveEdits, "the saved edit ends the live view")
        assertEquals("see you at 6", dana.store.message(sent.id)!!.body)
        // A live frame written before the save that comes late: ignored.
        val editedAt = dana.store.message(sent.id)!!.editedAt!!
        dana.messaging.takeEdit("hen", null, mine = false, EditContent(sent.id, "see you at 5:30", editedAt - 1, EditContent.LIVE))
        assertFalse(sent.id in dana.state.liveEdits, "a late live frame doesn't bring it back")
        // A new live edit after it does show.
        dana.messaging.takeEdit("hen", null, mine = false, EditContent(sent.id, "see you at 7", editedAt + 1, EditContent.LIVE))
        assertTrue(sent.id in dana.state.liveEdits)
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun theyAreViewingWhileTheChatIsOpenInFront() = runTest {
        // 2026-11-24 (hen): the read circle stays put when they have the chat open.
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        dana.messaging.openChat = "hen"
        advanceTimeBy(500)
        assertTrue("dana" in hen.state.viewing, "dana has it open")
        assertTrue(server.ephemeral.last(), "live only")
        // What hen sends is read at once there.
        val sent = hen.messaging.sendText("dana", "hi")
        advanceTimeBy(1_000)
        assertEquals(MessageStatus.READ, hen.store.message(sent.id)!!.status)
        dana.messaging.openChat = null
        advanceTimeBy(500)
        assertFalse("dana" in hen.state.viewing, "she left it")
        // The quick-reply window counts once answered there.
        dana.messaging.windowChat = "hen"
        advanceTimeBy(500)
        assertTrue("dana" in hen.state.viewing)
        dana.messaging.windowChat = null
        advanceTimeBy(500)
        // Hiding being online: not told.
        dana.messaging.setPresenceVisible(false)
        dana.messaging.openChat = "hen"
        advanceTimeBy(500)
        assertFalse("dana" in hen.state.viewing)
        dana.messaging.openChat = null
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun aChatUnderALockIsNeitherViewedNorRead() = runTest {
        // 2026-12-17 (hen): Sharon, asleep, showed as in his chat and his pushes as read. A push had woken her phone to
        // the lock view over the chat she had left open.
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        dana.messaging.openChat = "hen"
        advanceTimeBy(500)
        assertTrue("dana" in hen.state.viewing, "open in front")
        // Locked under the app: not viewing, and what comes isn't read.
        dana.messaging.setLocked(true)
        advanceTimeBy(500)
        assertFalse("dana" in hen.state.viewing, "the phone is locked")
        val sent = hen.messaging.sendText("dana", "you up?")
        advanceTimeBy(1_000)
        assertFalse(dana.store.message(sent.id)!!.read)
        assertTrue(hen.store.message(sent.id)!!.status != MessageStatus.READ, "not read on a locked phone")
        // The lock view over it, then gone with the phone still locked: still not seen.
        dana.messaging.lockView(true)
        dana.messaging.lockView(false)
        advanceTimeBy(500)
        assertFalse("dana" in hen.state.viewing)
        assertFalse(dana.store.message(sent.id)!!.read)
        // Unlocked: the chat is seen and read.
        dana.messaging.setLocked(false)
        advanceTimeBy(1_000)
        assertTrue("dana" in hen.state.viewing)
        assertEquals(MessageStatus.READ, hen.store.message(sent.id)!!.status)
        // The lock view alone (not locked) hides it too, and its going reads.
        dana.messaging.lockView(true)
        advanceTimeBy(500)
        assertFalse("dana" in hen.state.viewing)
        val second = hen.messaging.sendText("dana", "still there?")
        advanceTimeBy(1_000)
        assertFalse(dana.store.message(second.id)!!.read)
        dana.messaging.lockView(false)
        advanceTimeBy(1_000)
        assertEquals(MessageStatus.READ, hen.store.message(second.id)!!.status)
        dana.messaging.openChat = null
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun aChatFoldedUnderItsMapIsNotReadUntilItIsPulledUp() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val notified = mutableListOf<String>()
        dana.messaging.notifier = object : MessageNotifier {
            override fun incoming(contact: Contact, unread: List<TextMessage>) {
                notified += unread.joinToString("|") { it.body }
            }

            override fun read(user: String) = Unit
        }
        dana.messaging.openChat = "hen"
        dana.messaging.coverChat("hen", true)
        advanceTimeBy(500)
        assertFalse("dana" in hen.state.viewing)
        val sent = hen.messaging.sendText("dana", "at the gate")
        advanceTimeBy(1_000)
        assertEquals(1, dana.state.unread["hen"], "the drawer's badge")
        assertEquals(emptyList(), notified, "the drawer's line says it")
        // The screen says again that it shows the chat, a push and a lock come and go: still folded.
        dana.messaging.shown("hen")
        dana.messaging.markRead("hen")
        dana.messaging.setLocked(true)
        dana.messaging.setLocked(false)
        advanceTimeBy(1_000)
        assertEquals(1, dana.state.unread["hen"])
        assertEquals(MessageStatus.DELIVERED, hen.store.message(sent.id)!!.status)
        assertEquals("hen", dana.messaging.chatInFront, "open all the same: no notification, no floating window")
        // Pulled up: read, and what comes is read at once.
        dana.messaging.coverChat("hen", false)
        advanceTimeBy(1_000)
        assertTrue("dana" in hen.state.viewing)
        assertEquals(MessageStatus.READ, hen.store.message(sent.id)!!.status)
        val second = hen.messaging.sendText("dana", "by the tree")
        advanceTimeBy(1_000)
        assertEquals(MessageStatus.READ, hen.store.message(second.id)!!.status)
        // Folded again, then the chat left and Mark as read on its notification: that reads it.
        dana.messaging.coverChat("hen", true)
        val third = hen.messaging.sendText("dana", "coming?")
        advanceTimeBy(1_000)
        assertEquals(1, dana.state.unread["hen"])
        dana.messaging.markAllRead("hen")
        advanceTimeBy(1_000)
        assertEquals(MessageStatus.READ, hen.store.message(third.id)!!.status)
        dana.messaging.openChat = null
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun theFloatingChatReadsOnlyWhatItRevealed() = runTest {
        // 2026-12-10 (hen): sending, or a push from the bar's face, reads only the messages the floating chat showed.
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val above = hen.messaging.sendText("dana", "above the window")
        val shown = hen.messaging.sendText("dana", "in the window")
        advanceTimeBy(1_000)
        // The bar's face with no floating chat on it revealed nothing: nothing is read.
        dana.messaging.pushedIn("hen")
        advanceTimeBy(1_000)
        assertEquals(MessageStatus.DELIVERED, hen.store.message(shown.id)!!.status)
        dana.messaging.floatingRevealed("hen", setOf(shown.id))
        dana.messaging.pushedIn("hen")
        advanceTimeBy(1_000)
        assertEquals(MessageStatus.READ, hen.store.message(shown.id)!!.status)
        assertEquals(MessageStatus.DELIVERED, hen.store.message(above.id)!!.status, "above the window: not read")
        assertEquals(1, dana.state.unread["hen"], "still unread on her phone")
        // Writing from it reads only what it revealed too.
        dana.messaging.sendText("hen", "on my way")
        advanceTimeBy(1_000)
        assertEquals(MessageStatus.DELIVERED, hen.store.message(above.id)!!.status)
        // The chat itself (or Mark as read) reads it all.
        dana.messaging.floatingRevealed(null, emptySet())
        dana.messaging.markRead("hen")
        advanceTimeBy(1_000)
        assertEquals(MessageStatus.READ, hen.store.message(above.id)!!.status)
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun waitingInvitesAreListedAndCanBeCanceled() = runTest {
        // 2026-11-24 (hen): Invite a friend's waiting list.
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val first = hen.messaging.newInvite("friend@example.com")
        val second = hen.messaging.newInvite(null)
        advanceUntilIdle()
        val waiting = hen.messaging.waitingInvites()
        assertEquals(2, waiting.size)
        assertEquals(listOf(second.id, first.id), waiting.map { it.id }, "a made invite knows its id in the list")
        assertEquals(listOf(null, "friend@example.com"), waiting.map { it.email }, "newest first")
        assertTrue(hen.messaging.cancelInvite(waiting.first().id))
        assertEquals(listOf("friend@example.com"), hen.messaging.waitingInvites().map { it.email })
        assertFalse(dana.messaging.cancelInvite(waiting.last().id), "only one's own")
        assertFalse(hen.messaging.cancelInvite("nothing"))
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun aLiveEditShowsAndGoesOnCancelOrAfterAWhile() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val sent = hen.messaging.sendText("dana", "hello")
        advanceUntilIdle()
        // Live typing off: only that it is being edited.
        hen.messaging.editLive(sent.id, "hello th")
        advanceTimeBy(500)
        assertTrue(sent.id in dana.state.liveEdits)
        assertNull(dana.state.liveEdits[sent.id]!!.text, "no letters with Live typing off")
        assertTrue(server.ephemeral.last(), "live only")
        hen.messaging.editLive(sent.id, null)
        advanceTimeBy(500)
        assertFalse(sent.id in dana.state.liveEdits, "a cancel clears it")
        assertEquals("hello", dana.store.message(sent.id)!!.body)
        // Live typing on: the letters, then gone after a while without a word.
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(liveTyping = true, liveTypingFor = mapOf("dana" to true)))
        hen.messaging.editLive(sent.id, "hello there")
        advanceTimeBy(500)
        assertEquals("hello there", dana.state.liveEdits[sent.id]?.text)
        hen.messaging.editLive(sent.id, null)
        advanceTimeBy(500)
        // A live view whose author went quiet (no end ever came): it fades on its own.
        dana.messaging.takeEdit("hen", null, mine = false, EditContent(sent.id, "hello again", 2_000_000L, EditContent.LIVE))
        assertTrue(sent.id in dana.state.liveEdits)
        advanceTimeBy(Draft.FRESH_MS + 1_000)
        assertFalse(sent.id in dana.state.liveEdits, "it fades")
        hen.stop()
        dana.stop()
    }

    @Test
    fun writingBackReadsTheirMessagesFirst() = runTest {
        // 2026-11-24 (hen): typing or a live draft to them counts as read, the receipt before the draft.
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val first = dana.messaging.sendText("hen", "are you there?")
        advanceUntilIdle()
        assertEquals(MessageStatus.DELIVERED, dana.store.message(first.id)!!.status)
        hen.messaging.sendTyping("dana", true)
        advanceUntilIdle()
        assertEquals(MessageStatus.READ, dana.store.message(first.id)!!.status, "typing reads")
        assertNull(hen.state.unread["dana"])

        // With live typing: the receipt is there by the time the draft shows.
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(liveTyping = true, liveTypingFor = mapOf("dana" to true)))
        val second = dana.messaging.sendText("hen", "hello?")
        advanceUntilIdle()
        var readWhenDraftCame: MessageStatus? = null
        hen.messaging.draft("dana", "y")
        while (readWhenDraftCame == null) {
            advanceTimeBy(10)
            if ("hen" in dana.state.drafts) readWhenDraftCame = dana.store.message(second.id)!!.status
        }
        assertEquals(MessageStatus.READ, readWhenDraftCame, "read before the draft")
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun anOfflineTextWaitsInTheOutbox() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        dana.controller.stop()
        advanceUntilIdle()

        val waiting = dana.messaging.sendText("hen", "later")
        assertEquals(MessageStatus.PENDING, waiting.status)
        assertTrue(hen.store.messagesWith("dana").isEmpty())

        dana.controller.start()
        advanceUntilIdle()
        assertEquals("later", hen.store.messagesWith("dana").single().body)
        assertEquals(MessageStatus.DELIVERED, dana.store.message(waiting.id)!!.status)
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun aPushWakesThePhoneForItsQueue() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        hen.controller.stop()
        advanceUntilIdle()
        dana.messaging.sendText("hen", "wake up")
        advanceUntilIdle()
        assertTrue(hen.store.messagesWith("dana").isEmpty(), "asleep: nothing yet")

        hen.messaging.wake()
        advanceUntilIdle()
        assertEquals("wake up", hen.store.messagesWith("dana").single().body)
        assertEquals(com.chencohen.ptt.relay.SocketState.Stopped, hen.state.socket, "closed again after the wake-up")
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun theGenderTravelsWithTheProfile() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        dana.messaging.setMyGender(Gender.FEMALE)
        advanceUntilIdle()
        assertEquals(Gender.FEMALE, hen.state.contacts.first { it.user == "dana" }.theirGender)
        dana.messaging.setMyGender(Gender.NOT_SET)
        advanceUntilIdle()
        assertEquals(Gender.NOT_SET, hen.state.contacts.first { it.user == "dana" }.theirGender)
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun liveTypingSendsTheDraftLiveOnlyAndTheMessageReplacesIt() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)

        // Turned off (it is on by default since 2026-12-04): nothing is sent.
        dana.messaging.setTalkSettings(dana.messaging.talkSettings().copy(liveTyping = false))
        val before = server.ephemeral.size
        dana.messaging.draft("hen", "Hel")
        advanceTimeBy(500)
        assertEquals(before, server.ephemeral.size)
        assertFalse("dana" in hen.state.drafts)

        // The default turned on: hen was a contact already, so hen keeps its own (off).
        dana.messaging.setTalkSettings(dana.messaging.talkSettings().copy(liveTyping = true))
        assertFalse(dana.messaging.talkSettings().liveTypingTo("hen"), "turning the default on doesn't switch on existing contacts")
        assertTrue(dana.messaging.talkSettings().liveTypingTo("someone new"), "a new contact follows the default")
        dana.messaging.draft("hen", "Hel")
        advanceTimeBy(500)
        assertFalse("dana" in hen.state.drafts)
        // hen's own switch.
        dana.messaging.setTalkSettings(dana.messaging.talkSettings().let { it.copy(liveTypingFor = it.liveTypingFor + ("hen" to true)) })
        assertTrue(dana.messaging.talkSettings().liveTypingTo("hen"))
        dana.messaging.draft("hen", "Hel")
        dana.messaging.draft("hen", "Hello")
        advanceTimeBy(500)
        assertEquals("Hello", hen.state.drafts["dana"]?.text, "the newest text, coalesced")
        assertTrue(server.ephemeral.last(), "live only: never queued")
        assertEquals(PushKind.NONE, server.pushKinds.last())
        dana.messaging.draft("hen", "Hell")
        advanceTimeBy(500)
        assertEquals("Hell", hen.state.drafts["dana"]?.text, "a deletion shows too")
        dana.messaging.draftDone("hen")
        dana.messaging.sendText("hen", "Hello there")
        advanceUntilIdle()
        assertFalse("dana" in hen.state.drafts, "the message replaces the draft")
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun aLiveDraftCarriesWhatItAnswers() = runTest {
        // 2026-11-30, hen: "if someone live-types inside a thread, I want to see it live in the thread".
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        dana.messaging.setTalkSettings(dana.messaging.talkSettings().copy(liveTypingFor = mapOf("hen" to true)))
        hen.messaging.sendText("dana", "Dinner?")
        advanceUntilIdle()
        val root = dana.state.conversations["hen"]!!.last()
        // A plain draft answers nothing.
        dana.messaging.draft("hen", "Su")
        advanceTimeBy(500)
        assertNull(hen.state.drafts["dana"]?.replyTo)
        // Replying: the draft carries the message (and on, as the line changes).
        dana.messaging.replyTo("hen", root.id, "")
        dana.messaging.draft("hen", "Sure")
        advanceTimeBy(500)
        assertEquals("Sure", hen.state.drafts["dana"]?.text)
        assertEquals(ReplyRef(root.id, ""), hen.state.drafts["dana"]?.replyTo)
        // The reply given up while the line stays: the draft goes back to the chat with the next update.
        dana.messaging.replyTo("hen", null, "")
        advanceTimeBy(500)
        assertNull(hen.state.drafts["dana"]?.replyTo)
        dana.messaging.draftDone("hen")
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun typingAndALiveDraftGoWhenTheirSignalsStop() = runTest {
        // 2026-11-30, hen: Sharon showed as typing while she was asleep.
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        dana.messaging.setTalkSettings(dana.messaging.talkSettings().copy(liveTypingFor = mapOf("hen" to true)))
        dana.messaging.draft("hen", "Good ni")
        advanceTimeBy(500)
        assertEquals("Good ni", hen.state.drafts["dana"]?.text)
        assertTrue("dana" in hen.state.typing)
        // Her phone goes (the app killed, asleep): no end ever comes. "typing…" goes first, then the draft.
        dana.stop()
        advanceTimeBy(Messaging.TYPING_FOR + 500)
        assertFalse("dana" in hen.state.typing, "typing… ends without a word")
        advanceTimeBy(Draft.FRESH_MS)
        assertFalse("dana" in hen.state.drafts, "the draft goes on its own, not only when the screen looks")
        hen.stop()
    }

    @Test
    fun wordsLeftInTheLineStopShowingAfterAWhileThoughKeepAlivesCome() = runTest {
        // 2026-11-30, hen: "Sharon typing" while she was asleep: her phone kept saying the words she left in the line.
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1) { 1_000_000L + testScheduler.currentTime }
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val left = TypingContent(typing = true, draft = "see you")
        hen.messaging.takeTypingForTest("dana", left)
        assertEquals("see you", hen.state.drafts["dana"]?.text)
        // The same words again and again (an older app's keep-alive): past the limit they no longer count.
        var t = 0L
        while (t < Messaging.STALE_DRAFT_MS + 5_000) {
            advanceTimeBy(5_000)
            t += 5_000
            hen.messaging.takeTypingForTest("dana", left)
        }
        assertFalse("dana" in hen.state.drafts, "the draft faded")
        assertFalse("dana" in hen.state.typing, "and so did typing…")
        // New words: shown again at once.
        hen.messaging.takeTypingForTest("dana", TypingContent(typing = true, draft = "see you tomorrow"))
        assertEquals("see you tomorrow", hen.state.drafts["dana"]?.text)
        listOf(hen, dana).forEach { it.stop() }
    }

    /** hen and dana paired, dana's live typing to hen [live], both on the test's own clock; what [block] checks. */
    private fun writers(live: Boolean, block: suspend TestScope.(FakeServer, Phone, Phone) -> Unit) = runTest {
        val server = FakeServer()
        val clock = { 1_000_000L + testScheduler.currentTime }
        val hen = Phone(server, "hen", 1, this, 1, clock)
        val dana = Phone(server, "dana", 1, this, 2, clock)
        pairedByQr(server, hen, dana)
        if (live) dana.messaging.setTalkSettings(dana.messaging.talkSettings().copy(liveTypingFor = mapOf("hen" to true)))
        block(server, hen, dana)
        listOf(hen, dana).forEach { it.stop() }
    }

    /** [check] holds at every quarter of a second of [ms]. */
    private fun TestScope.throughout(ms: Long, check: () -> Unit) {
        repeat((ms / 250).toInt()) {
            advanceTimeBy(250)
            check()
        }
    }

    @Test
    fun wordsInAFocusedBoxKeepShowingThroughAPauseOfUpToHalfAMinute() = writers(live = true) { _, hen, dana ->
        // 2026-12-23, hen: "when i stop writing the live typing bubble disappearing and return after two seconds".
        dana.messaging.typing("hen", true)
        dana.messaging.draft("hen", "Good ni", 7, 7)
        advanceTimeBy(500)
        throughout(25_000) {
            assertEquals("Good ni", hen.state.drafts["dana"]?.text)
            assertTrue((hen.state.typing["dana"] ?: 0L) > 1_000_000L + testScheduler.currentTime, "typing… never blinks")
        }
        // Half a minute without a letter: gone, and it stays so.
        advanceTimeBy(6_000)
        throughout(60_000) {
            assertFalse("dana" in hen.state.drafts)
            assertFalse("dana" in hen.state.typing)
        }
        // The next letter brings it back, for half a minute more.
        dana.messaging.draft("hen", "Good nig", 8, 8)
        advanceTimeBy(500)
        assertEquals("Good nig", hen.state.drafts["dana"]?.text)
        assertTrue("dana" in hen.state.typing)
        // So does moving the caret.
        advanceTimeBy(20_000)
        dana.messaging.draft("hen", "Good nig", 2, 2)
        throughout(25_000) { assertEquals("Good nig", hen.state.drafts["dana"]?.text) }
        // The box is left with its words in it: gone at once, and for good.
        dana.messaging.typing("hen", false)
        advanceTimeBy(500)
        throughout(30_000) {
            assertFalse("dana" in hen.state.drafts)
            assertFalse("dana" in hen.state.typing)
        }
        // Come back to: the same words show again.
        dana.messaging.typing("hen", true)
        dana.messaging.draft("hen", "Good ni", 7, 7)
        advanceTimeBy(500)
        assertEquals("Good ni", hen.state.drafts["dana"]?.text)
        // Left and back within a moment: still there.
        dana.messaging.typing("hen", false)
        dana.messaging.typing("hen", true)
        dana.messaging.draft("hen", "Good ni", 7, 7)
        advanceTimeBy(1_000)
        assertEquals("Good ni", hen.state.drafts["dana"]?.text)
        dana.messaging.typing("hen", false)
    }

    @Test
    fun typingWithoutLiveTypingLastsThroughAPauseOfUpToHalfAMinute() = writers(live = false) { _, hen, dana ->
        dana.messaging.typing("hen", true)
        advanceTimeBy(500)
        throughout(25_000) { assertTrue((hen.state.typing["dana"] ?: 0L) > 1_000_000L + testScheduler.currentTime) }
        advanceTimeBy(6_000)
        throughout(20_000) { assertFalse("dana" in hen.state.typing) }
        dana.messaging.draft("hen", "Hell")
        advanceTimeBy(500)
        assertTrue("dana" in hen.state.typing)
        assertFalse("dana" in hen.state.drafts)
        // Sent: nothing more is told.
        dana.messaging.draftDone("hen")
        dana.messaging.sendText("hen", "Hello")
        advanceTimeBy(500)
        throughout(20_000) { assertFalse("dana" in hen.state.typing) }
    }

    @Test
    fun whatIsWrittenStopsShowingWhileTheAppIsInTheBack() = writers(live = true) { _, hen, dana ->
        dana.messaging.typing("hen", true)
        dana.messaging.draft("hen", "Good ni", 7, 7)
        advanceTimeBy(500)
        assertEquals("Good ni", hen.state.drafts["dana"]?.text)
        dana.controller.stop()
        advanceTimeBy(1_000)
        assertFalse("dana" in hen.state.drafts, "asleep with words in the line: not shown as typing")
        assertFalse("dana" in hen.state.typing)
        advanceTimeBy(60_000)
        assertFalse("dana" in hen.state.drafts)
        dana.controller.start()
        advanceTimeBy(Messaging.KEEP_WRITING + 1_000)
        assertEquals("Good ni", hen.state.drafts["dana"]?.text, "back in front, the box as it was")
        dana.messaging.typing("hen", false)
        advanceTimeBy(500)
        assertFalse("dana" in hen.state.drafts)
    }

    @Test
    fun theFloatingChatLeavingDoesntEndWhatTheAppTookOver() = writers(live = true) { _, hen, dana ->
        dana.messaging.typing("hen", true, Messaging.WRITES_WINDOW)
        dana.messaging.draft("hen", "Hel")
        advanceTimeBy(500)
        dana.messaging.typing("hen", true)
        dana.messaging.typing("hen", false, Messaging.WRITES_WINDOW)
        dana.messaging.draftDone("hen", Messaging.WRITES_WINDOW)
        throughout(25_000) { assertEquals("Hel", hen.state.drafts["dana"]?.text) }
        dana.messaging.typing("hen", false)
        advanceTimeBy(500)
        assertFalse("dana" in hen.state.drafts)
    }

    @Test
    fun goingOfflineClearsTheirTypingAtOnce() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        dana.messaging.setTalkSettings(dana.messaging.talkSettings().copy(liveTypingFor = mapOf("hen" to true)))
        dana.messaging.draft("hen", "Hel")
        advanceTimeBy(500)
        assertTrue("dana" in hen.state.drafts)
        dana.stop()
        server.close(dana.address, 1000)
        hen.messaging.refreshPresence()
        assertFalse(hen.state.presence["dana"]!!.online)
        assertFalse("dana" in hen.state.drafts, "offline: her draft goes at once")
        assertFalse("dana" in hen.state.typing)
        hen.stop()
    }

    @Test
    fun typingPresenceAndThePushRegistration() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)

        dana.messaging.sendTyping("hen", true)
        advanceTimeBy(500)
        assertTrue("dana" in hen.state.typing)
        assertEquals(PushKind.NONE, server.pushKinds.last())
        dana.messaging.sendText("hen", "done typing")
        advanceUntilIdle()
        assertFalse("dana" in hen.state.typing, "a text ends typing")

        hen.messaging.refreshPresence()
        assertTrue(hen.state.presence["dana"]!!.online)
        hen.messaging.setPresenceVisible(false)
        assertFalse(hen.state.presence["dana"]!!.online, "hidden works both ways")

        hen.messaging.registerPush("token-1", notificationsEnabled = true, testBuild = false)
        assertEquals("token-1" to true, server.pushTokens[hen.address])
        server.pushTokens.clear()
        hen.messaging.registerPush(null, notificationsEnabled = true, testBuild = false)
        assertTrue(server.pushTokens.isEmpty(), "unchanged: not sent again")
        hen.messaging.registerPush(null, notificationsEnabled = false, testBuild = false)
        assertEquals("token-1" to false, server.pushTokens[hen.address])
        // A test build (a debug build) says so: told again, and the server keeps it.
        hen.messaging.registerPush(null, notificationsEnabled = false, testBuild = true)
        assertTrue(hen.address in server.testBuilds)
        listOf(hen, dana).forEach { it.stop() }
    }

    @Test
    fun aPairRequestWithoutTheSecretIsDropped() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val eve = Phone(server, "eve", 1, this, 3)
        hen.controller.start()
        eve.controller.start()
        advanceUntilIdle()
        hen.pairing.open()
        advanceUntilIdle()
        val code = (PairCode.parse(hen.pairing.currentState.code!!) as PairCodeParse.Code).code
        // Eve has the token (say, from the server) but not the secret on Hen's screen.
        eve.messaging.pairWith(code.copy(secret = ByteArray(16)), verified = true)
        advanceUntilIdle()
        assertTrue(hen.state.requests.isEmpty())
        assertNull(hen.engine.trustedIdentity("eve"))
        hen.stop()
        eve.stop()
    }

    @Test
    fun keysOtherThanTheCodesAreRefused() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        hen.controller.start()
        dana.controller.start()
        advanceUntilIdle()
        hen.pairing.open()
        advanceUntilIdle()
        // The server swaps Hen's identity key for its own: Dana's phone compares it with the code's.
        server.identityKeys["hen"] = byteArrayOf(0x05) + ByteArray(32) { 9 }
        dana.pairing.scanned(hen.pairing.currentState.code!!)
        dana.pairing.pair()
        advanceUntilIdle()
        assertEquals(PairingStep.Failed(PairingError.KEYS_DIFFER, "hen"), dana.pairing.currentState.step)
        assertTrue(dana.state.contacts.isEmpty())
        assertEquals(0, server.sends)
        hen.stop()
        dana.stop()
    }

    @Test
    fun codesTheAppCantUseSayWhy() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        hen.controller.start()
        advanceUntilIdle()
        hen.pairing.scanned("https://example.com")
        assertEquals(PairingStep.Failed(PairingError.NOT_A_CODE, null), hen.pairing.currentState.step)
        hen.pairing.scanned("ptt://pair?v=2&u=dana")
        assertEquals(PairingStep.Failed(PairingError.NEWER_VERSION, null), hen.pairing.currentState.step)
        hen.pairing.open()
        advanceUntilIdle()
        hen.pairing.scanned(hen.pairing.currentState.code!!)
        assertEquals(PairingStep.Failed(PairingError.OWN_CODE, "hen"), hen.pairing.currentState.step)
        val other = PairCode("dana", byteArrayOf(0x05) + ByteArray(32), "t", ByteArray(16), "0000000000000000")
        hen.pairing.scanned(other.format())
        assertEquals(PairingStep.Failed(PairingError.OTHER_SERVER, "dana"), hen.pairing.currentState.step)
        hen.stop()
    }

    @Test
    fun unpairAndBlockAndAKeyChange() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        hen.controller.start()
        dana.controller.start()
        advanceUntilIdle()
        hen.pairing.open()
        advanceUntilIdle()
        dana.pairing.scanned(hen.pairing.currentState.code!!)
        dana.pairing.pair()
        advanceUntilIdle()
        hen.pairing.review("dana")
        hen.pairing.accept()
        advanceUntilIdle()

        hen.messaging.setBlocked("dana", true)
        advanceUntilIdle()
        assertTrue(hen.state.contacts.single().blocked)
        // Refused by the server: kept as failed, not left in the outbox.
        assertEquals(MessageStatus.FAILED, dana.messaging.sendText("hen", "hi").status)
        hen.messaging.setBlocked("dana", false)

        // Dana starts over with a new identity key: Hen's phone is told, and asks before trusting it.
        dana.messaging.replaceIdentityKey()
        advanceUntilIdle()
        hen.controller.stop()
        advanceUntilIdle()
        hen.controller.start()
        advanceUntilIdle()
        val changed = hen.state.contacts.single()
        assertNotNull(changed.changedKey)
        assertFalse(changed.verified)
        hen.messaging.acceptKeyChange("dana")
        assertNull(hen.state.contacts.single().changedKey)

        hen.messaging.unpair("dana")
        advanceUntilIdle()
        assertTrue(hen.state.contacts.isEmpty())
        dana.messaging.refreshContacts()
        assertTrue(dana.state.contacts.isEmpty(), "the other side learns it from the server's contacts")
        hen.stop()
        dana.stop()
    }

    @Test
    fun aNewInstallGetsTheHistoryFromItsContact() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val first = hen.messaging.sendText("dana", "hi dana")
        advanceUntilIdle()
        val second = dana.messaging.sendText("hen", "hi hen")
        advanceUntilIdle()
        hen.stop()
        // Her old phone is gone (wiped): the server lists it no more.
        server.api(DeviceAddress("hen", 2)).revokeMyDevice(1)

        // Hen installs the app again: a new phone with nothing on it, and a new identity key.
        val again = Phone(server, "hen", 2, this, 7)
        again.controller.start()
        advanceUntilIdle()
        again.messaging.replaceIdentityKey()
        advanceUntilIdle()
        // Dana's phone was told of the new key, and she accepts it (until then nothing from it opens there).
        assertNotNull(dana.store.contact("hen")?.changedKey)
        assertEquals(setOf("dana"), again.store.meta.historyWanted, "dana came from the server with no messages here")
        dana.messaging.acceptKeyChange("hen")
        // Asked before she accepted it, the request didn't open on her phone: the next start asks again.
        again.controller.stop()
        advanceUntilIdle()
        again.controller.start()
        advanceUntilIdle()
        val history = again.store.messagesWith("dana")
        val theirs = dana.store.messagesWith("hen")
        assertEquals(theirs.map { it.id }, history.map { it.id }, "the history, in the same order")
        assertEquals(setOf(first.id, second.id), history.map { it.id }.toSet())
        assertEquals(theirs.map { !it.outgoing }, history.map { it.outgoing }, "hen's own words as hers")
        assertEquals(theirs.map { it.body }, history.map { it.body })
        assertTrue(history.all { it.read }, "nothing comes back as unread")
        assertTrue(again.store.meta.historyWanted.isEmpty(), "answered: asked no more")
        again.stop()
        dana.stop()
    }

    @Test
    fun aFaceMadeForAContactBecomesTheirsUntilTheyRemoveIt() = runTest {
        // 2026-12-07 (hen): "a way to set someone else's face if he hasn't generated one. it should update his app face,
        // he can remove it if he wants and i could set it again."
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        fun offer() = FaceGift.offer(hen.store.contact("dana")!!, "hen", hen.state.pictures["dana"] != null)
        assertEquals(FaceGift.Offer.MAKE, offer(), "Dana has no face yet")
        val made = ByteArray(1_500) { 5 }
        val smile = ByteArray(400) { 6 }

        hen.messaging.sendFaceGift("dana", made, mapOf(1 to smile), "I made you a face")
        advanceUntilIdle()
        assertContentEquals(made, dana.messaging.picture(""), "her own picture now")
        assertContentEquals(smile, dana.messaging.face("", 1))
        assertEquals(MyFace(madeBy = "hen"), dana.state.myFace)
        val card = dana.state.conversations["hen"]!!.last()
        assertEquals(FaceGift.TAKEN, card.faceGift)
        assertEquals("I made you a face", card.body, "what an older app shows")
        assertEquals(FaceGift.SENT, hen.state.conversations["dana"]!!.last().faceGift)
        // Her phone shares it as hers: hen gets it back as Dana's face, and sees that he made it.
        assertEquals(dana.state.pictures[""], hen.state.pictures["dana"])
        assertContentEquals(made, hen.messaging.picture("dana"))
        assertEquals("hen", hen.store.contact("dana")!!.theirFaceMadeBy)
        assertEquals(FaceGift.Offer.MADE, offer())
        dana.messaging.keepFaceGift(card.id)
        assertEquals(FaceGift.KEPT, dana.state.conversations["hen"]!!.last().faceGift)

        // She removes it: gone everywhere, and hen's page says she did; he may make another.
        dana.messaging.setMyPicture(null)
        advanceUntilIdle()
        assertNull(hen.state.pictures["dana"])
        assertEquals("hen", hen.store.contact("dana")!!.theirFaceRemovedFrom)
        assertEquals(FaceGift.Offer.REMOVED, offer())
        hen.messaging.sendFaceGift("dana", ByteArray(1_200) { 7 }, emptyMap(), "I made you a face")
        advanceUntilIdle()
        assertEquals(FaceGift.Offer.MADE, offer(), "taken again")
        assertNull(hen.store.contact("dana")!!.theirFaceRemovedFrom)

        // Her own selfie wins for good: a face made for her after that isn't taken.
        val own = ByteArray(1_000) { 9 }
        dana.messaging.setMyPicture(own)
        advanceUntilIdle()
        assertEquals(FaceGift.Offer.NONE, offer())
        // 2026-12-08 (hen): "don't allow to set face for someone which already have a face that you didn't set".
        assertNull(hen.messaging.sendFaceGift("dana", made, emptyMap(), "I made you a face"), "not sent")
        advanceUntilIdle()
        assertContentEquals(own, dana.messaging.picture(""))
        assertEquals(FaceGift.SENT, hen.state.conversations["dana"]!!.last().faceGift, "no new card")
        // Only her face's id here (its bytes not yet): still hers, still not made over.
        assertEquals(FaceGift.Offer.NONE, FaceGift.offer(hen.store.contact("dana")!!, "hen", hasFace = false))
        // Her phone refuses one anyway (an older app's).
        assertTrue(!FaceGift.takes("hen", hasFace = true, madeBy = "", giftsOff = false))

        // The switch off: nobody's face is taken, and hen's page says she keeps her letter.
        dana.messaging.setMyPicture(null)
        dana.messaging.setFaceGiftsAllowed(false)
        advanceUntilIdle()
        assertEquals(FaceGift.Offer.OFF, offer())
        assertNull(hen.messaging.sendFaceGift("dana", made, emptyMap(), "I made you a face"), "not sent")
        assertTrue(!FaceGift.takes("hen", hasFace = false, madeBy = "", giftsOff = true), "and not taken if it were")
        hen.stop()
        dana.stop()
    }

    @Test
    fun fullSizeFacesFollowTheSmallOnesOnePerMessage() = runTest {
        // 2026-12-15 (hen): "save the original resolution", "all expressions should save lossless".
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val small = ByteArray(1_800) { 3 }
        val smallSmile = ByteArray(300) { 4 }
        // Together bigger than one message may carry: each goes on its own.
        val full = ByteArray(200_000) { 5 }
        val fullSmile = ByteArray(200_000) { 6 }
        hen.messaging.setMyPicture(small, mapOf(2 to smallSmile), mapOf(FullFaceContent.MAIN to full, 2 to fullSmile))
        advanceUntilIdle()
        assertContentEquals(full, hen.messaging.picture(""), "shown full size here")
        assertContentEquals(full, dana.messaging.picture("hen"), "and on Dana's phone")
        assertContentEquals(fullSmile, dana.messaging.face("hen", 2))
        assertEquals(listOf(2), dana.messaging.faceCodes("hen"))
        // The small copies stay for phones with older apps (a reinstall's face back goes inline).
        assertContentEquals(small, dana.store.smallPicture("hen"))
        assertContentEquals(smallSmile, dana.store.smallFace("hen", 2))

        // A face hen makes for someone: its full size follows the gift, and goes on to her contacts as hers.
        val sharon = Phone(server, "sharon", 1, this, 3)
        pairedByQr(server, hen, sharon)
        pairedByQr(server, dana, sharon)
        hen.messaging.sendFaceGift("sharon", ByteArray(1_500) { 7 }, mapOf(1 to ByteArray(400) { 8 }), "I made you a face", mapOf(FullFaceContent.MAIN to ByteArray(150_000) { 9 }, 1 to ByteArray(150_000) { 10 }))
        advanceUntilIdle()
        assertContentEquals(ByteArray(150_000) { 9 }, sharon.messaging.picture(""))
        assertContentEquals(ByteArray(150_000) { 10 }, sharon.messaging.face("", 1))
        assertContentEquals(ByteArray(150_000) { 9 }, dana.messaging.picture("sharon"), "passed on to her contacts")
        assertContentEquals(ByteArray(150_000) { 10 }, dana.messaging.face("sharon", 1))
    }

    @Test
    fun aNewInstallGetsItsFaceBackWithItsHistory() = runTest {
        // 2026-12-07 (hen): "when user reinstall the app and recover history from members it should recover his face
        // from the first member".
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val face = ByteArray(1_800) { 3 }
        hen.messaging.setMyPicture(face, mapOf(2 to ByteArray(300) { 4 }))
        hen.messaging.sendText("dana", "hi dana")
        advanceUntilIdle()
        val pictureId = dana.state.pictures["hen"]
        assertNotNull(pictureId)
        hen.stop()
        server.api(DeviceAddress("hen", 2)).revokeMyDevice(1)

        val again = Phone(server, "hen", 2, this, 7)
        again.controller.start()
        advanceUntilIdle()
        again.messaging.replaceIdentityKey()
        advanceUntilIdle()
        assertNull(again.state.pictures[""])
        assertEquals(pictureId, dana.state.pictures["hen"], "a new install says nothing of a picture while its face may come back")
        dana.messaging.acceptKeyChange("hen")
        again.controller.stop()
        advanceUntilIdle()
        again.controller.start()
        advanceUntilIdle()
        assertContentEquals(face, again.messaging.picture(""), "back from Dana's phone")
        assertEquals(pictureId, again.state.pictures[""], "the same picture as before")
        assertEquals(listOf(2), again.messaging.faceCodes(""))
        assertEquals(pictureId, dana.state.pictures["hen"])
        again.stop()
        dana.stop()
    }

    /** A reinstalled phone's old install, gone from the server, leaves the contact's "Their app" (2026-12-05, sharonmu). */
    @Test
    fun aPhoneGoneFromTheServerLeavesTheirApp() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        dana.messaging.takeAbout("hen", 1, "1.4.54")
        hen.stop()

        // While the server lists that phone, its version stays.
        dana.messaging.refreshContacts()
        assertEquals(setOf(1), dana.state.versions["hen"]?.keys)

        // Hen installs again (a new device number) and starts over, which signs the old install out; the new one
        // tells its version too.
        val again = Phone(server, "hen", 2, this, 7)
        again.controller.start()
        advanceUntilIdle()
        again.messaging.replaceIdentityKey()
        advanceUntilIdle()
        dana.messaging.takeAbout("hen", 2, "1.4.57")
        dana.messaging.refreshContacts()
        assertEquals(setOf(2), dana.state.versions["hen"]?.keys)
        assertEquals("1.4.57", dana.state.versions["hen"]?.get(2)?.version)
        assertEquals(setOf("2"), dana.settings.contactVersions["hen"]?.keys, "kept as forgotten")
        again.stop()
        dana.stop()
    }

    @Test
    fun startingOverGetsTheHistoryOnceTheContactAccepts() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val first = hen.messaging.sendText("dana", "hi dana")
        advanceUntilIdle()
        hen.stop()

        // Hen reinstalls (2026-12-04, sharonmu): the old install is still active on the server; Start over signs it out.
        val again = Phone(server, "hen", 2, this, 7)
        again.controller.start()
        advanceUntilIdle()
        again.messaging.replaceIdentityKey()
        advanceUntilIdle()
        assertEquals(setOf("dana"), again.store.meta.historyWanted)
        assertTrue(again.store.messagesWith("dana").isEmpty(), "dana's phone can't open the request before she accepts")
        assertTrue(again.store.contact("dana")!!.awaitsApproval, "hen's new phone can't write before she accepts")
        assertTrue(dana.store.contact("hen")!!.awaitsApproval, "nor can dana before she accepts")

        // Dana accepts the new key: the history comes with no restart on either phone.
        dana.messaging.acceptKeyChange("hen")
        advanceUntilIdle()
        assertEquals(listOf(first.id), again.store.messagesWith("dana").map { it.id })
        assertTrue(again.store.meta.historyWanted.isEmpty())
        assertFalse(again.store.contact("dana")!!.awaitsApproval)
        assertFalse(dana.store.contact("hen")!!.awaitsApproval)
        again.stop()
        dana.stop()
    }

    @Test
    fun aMessageFromTheContactAsksForTheHistoryAgain() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        val first = hen.messaging.sendText("dana", "hi dana")
        advanceUntilIdle()
        hen.stop()
        val again = Phone(server, "hen", 2, this, 7)
        again.controller.start()
        advanceUntilIdle()
        again.messaging.replaceIdentityKey()
        advanceUntilIdle()
        // Dana's phone accepts the key the way an older version does (no history sent with it), then she writes.
        dana.store.contact("hen")!!.let { dana.store.putContact(it.copy(identityKey = it.changedKey!!, changedKey = null)) }
        dana.engine.forget("hen")
        dana.engine.trustIdentity("hen", Base64.decode(dana.store.contact("hen")!!.identityKey))
        dana.messaging.sendText("hen", "are you there?")
        advanceUntilIdle()
        assertTrue(first.id in again.store.messagesWith("dana").map { it.id }, "her message set off the ask, with no restart")
        assertTrue(again.store.meta.historyWanted.isEmpty())
        again.stop()
        dana.stop()
    }

    @Test
    fun anAcceptWithNoHistoryStillOpensTheNewPhonesWriting() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        hen.stop()
        val again = Phone(server, "hen", 2, this, 7)
        again.controller.start()
        advanceUntilIdle()
        again.messaging.replaceIdentityKey()
        advanceUntilIdle()
        assertTrue(again.store.contact("dana")!!.waitingApproval)
        dana.messaging.acceptKeyChange("hen")
        advanceUntilIdle()
        assertFalse(again.store.contact("dana")!!.waitingApproval, "the empty history says she accepted")
        again.stop()
        dana.stop()
    }

    @Test
    fun anApprovalLinkApprovesOnlyTheAnnouncedKey() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        hen.stop()
        val again = Phone(server, "hen", 2, this, 7)
        again.controller.start()
        advanceUntilIdle()
        again.messaging.replaceIdentityKey()
        advanceUntilIdle()

        // A link with some other key for hen approves nothing.
        val forged = ApproveLink("hen", dana.engine.identityKey()!!)
        assertEquals(ApproveResult.MISMATCH, dana.messaging.approveByLink(forged))
        assertNotNull(dana.store.contact("hen")!!.changedKey)

        // Hen's own link, sent through another app (its web form), approves and counts as compared.
        val link = ApproveLink.parse(again.messaging.approveLink()!!)!!
        assertEquals(ApproveResult.APPROVED, dana.messaging.approveByLink(link))
        advanceUntilIdle()
        val contact = dana.store.contact("hen")!!
        assertNull(contact.changedKey)
        assertTrue(contact.verified)
        assertFalse(again.store.contact("dana")!!.waitingApproval)
        assertEquals(ApproveResult.ALREADY, dana.messaging.approveByLink(link))
        assertEquals(ApproveResult.UNKNOWN, hen.let { again.messaging.approveByLink(link) })
        again.stop()
        dana.stop()
    }

    @Test
    fun aContactsInviteApprovesBothWaysAfterStartingOver() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        hen.messaging.rename("dana", "Dana C")
        hen.stop()
        val again = Phone(server, "hen", 2, this, 7)
        again.controller.start()
        advanceUntilIdle()
        again.messaging.replaceIdentityKey()
        advanceUntilIdle()
        again.messaging.rename("dana", "Dana C")

        // Dana sends hen an invite through WhatsApp; hen's new phone opens it.
        val link = dana.messaging.newInvite(null).link
        again.messaging.acceptInvite(link)
        advanceUntilIdle()
        assertNull(dana.store.contact("hen")!!.changedKey, "her invite's secret approved hen's new key on her phone")
        val mine = again.store.contact("dana")!!
        assertFalse(mine.awaitsApproval)
        assertEquals("Dana C", mine.nickname, "the contact keeps its name")
        again.messaging.sendText("dana", "back")
        advanceUntilIdle()
        assertTrue(dana.store.messagesWith("hen").any { it.body == "back" })
        again.stop()
        dana.stop()
    }

    /**
     * Signed back in by a mailed link (2026-12-06, hen): the new install starts over by itself (no Start over card),
     * and the invite's pair request OKs it on the inviter's phone, who hears "Dana is back on Talk".
     */
    @Test
    fun signingBackInStartsOverByItselfAndTheInviterOksIt() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        val back = mutableListOf<String>()
        hen.messaging.notifier = object : MessageNotifier {
            override fun incoming(contact: Contact, unread: List<TextMessage>) {}
            override fun read(user: String) {}
            override fun cameBack(contact: Contact) {
                back += contact.user
            }
        }
        pairedByQr(server, hen, dana)
        dana.stop()

        val again = Phone(server, "dana", 2, this, 9)
        again.settings.startOverAfterSignIn = true
        again.controller.start()
        advanceUntilIdle()
        assertIs<KeysState.Ready>(again.state.keys, "started over without asking")
        assertFalse(again.settings.startOverAfterSignIn)
        assertTrue(server.identityKeys["dana"]!!.contentEquals(again.engine.identityKey()))

        val link = hen.messaging.newInvite("dana@example.com").link
        again.messaging.acceptInvite(link)
        advanceUntilIdle()
        assertNull(hen.store.contact("dana")!!.changedKey, "hen sent the link: her OK is already given")
        assertEquals(listOf("dana"), back)
        again.stop()
        hen.stop()
    }

    @Test
    fun approvalLinksRoundTrip() {
        val key = ByteArray(33) { if (it == 0) 5 else it.toByte() }
        val link = ApproveLink("hen", key)
        assertEquals(link, ApproveLink.parse(link.format()))
        assertEquals(link, ApproveLink.parse(com.chencohen.ptt.AppLinks.web(link.format())))
        assertNull(ApproveLink.parse("ptt://approve?v=1&u=hen&k=AAAA"))
        assertTrue(com.chencohen.ptt.AppLinks.route(link.format(), enrolled = true, thisServer = null) is com.chencohen.ptt.LinkRoute.Approve)
    }

    @Test
    fun historyPartsFitAnEnvelope() {
        val messages = (1..2_000).map { TextMessage("m$it", "dana", outgoing = it % 2 == 0, body = "x".repeat(400), at = it.toLong()) }
        val parts = historyParts(messages)
        assertTrue(parts.size > 1)
        assertEquals(messages.map { it.id }, parts.flatten().map { it.id }, "every message once, in order")
        assertEquals(listOf(emptyList()), historyParts(emptyList()), "nothing: one empty part")
    }

    @Test
    fun anotherAccountOnThePhoneStartsFromNothing() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        hen.controller.start()
        advanceUntilIdle()
        val first = hen.engine.identityKey()
        hen.controller.stop()
        advanceUntilIdle()
        hen.settings.device = EnrolledDevice("ruth", 1, "Pixel")
        hen.controller.start()
        advanceUntilIdle()
        assertFalse(first.contentEquals(hen.engine.identityKey()))
        assertTrue(server.identityKeys["ruth"].contentEquals(hen.engine.identityKey()))
        hen.stop()
    }

    @Test
    fun aReplyReachesThePeerUnderTheMessageItAnswers() = runTest {
        val server = FakeServer()
        val hen = Phone(server, "hen", 1, this, 1)
        val dana = Phone(server, "dana", 1, this, 2)
        pairedByQr(server, hen, dana)
        dana.messaging.sendText("hen", "sunset at the beach")
        advanceUntilIdle()
        val root = assertNotNull(hen.state.lastMessages["dana"])

        // Hen swipes Dana's message: the composer answers it, and the next text is that reply (once).
        hen.messaging.replyTo("dana", root.id, "")
        assertEquals(ReplyRef(root.id), hen.state.replying["dana"])
        hen.messaging.sendText("dana", "lovely")
        advanceUntilIdle()
        assertNull(hen.state.replying["dana"], "used up by the reply")
        val reply = assertNotNull(dana.state.lastMessages["hen"])
        assertEquals("lovely", reply.body)
        assertEquals(ReplyRef(root.id), reply.replyTo)

        // A reply to that reply answers the same message: the sub-thread stays one level deep.
        dana.messaging.replyTo("hen", reply.id, "")
        dana.messaging.sendText("hen", "thanks")
        advanceUntilIdle()
        assertEquals(ReplyRef(root.id), hen.state.lastMessages["dana"]?.replyTo)
        val replies = Replies(dana.state.conversations["hen"].orEmpty())
        // The test phones share one fixed clock, so the order is a tie here; RepliesTest checks oldest first.
        assertEquals(setOf("lovely", "thanks"), replies.of(root.id).map { it.body }.toSet())
        assertEquals(2, replies.count(root.id))

        // Cancelled: nothing answered; folded on this phone only.
        hen.messaging.replyTo("dana", root.id, "")
        hen.messaging.replyTo("dana", null, "")
        hen.messaging.sendText("dana", "plain")
        advanceUntilIdle()
        assertNull(dana.state.lastMessages["hen"]?.replyTo)
        // A thread's writing box sends with what it answers (2026-12-02): the box closes on Send and the composer
        // answers nothing by the time the send runs, and the reply is still that thread's, on both phones.
        hen.messaging.replyTo("dana", root.id, "")
        hen.messaging.replyTo("dana", null, "")
        val boxed = hen.messaging.sendReply("dana", "from the box", root.id, "")
        advanceUntilIdle()
        assertEquals(ReplyRef(root.id), boxed.replyTo)
        assertEquals(ReplyRef(root.id), dana.state.lastMessages["hen"]?.replyTo)
        assertTrue(Replies(hen.state.conversations["dana"].orEmpty()).of(root.id).any { it.body == "from the box" })
        assertTrue(Replies(dana.state.conversations["hen"].orEmpty()).of(root.id).any { it.body == "from the box" })
        // From a box on a reply: the reply's own message, one level deep.
        assertEquals(ReplyRef(root.id), hen.messaging.sendReply("dana", "deep", reply.id, "").replyTo)
        advanceUntilIdle()
        dana.messaging.foldReplies(root.id, "", folded = true)
        assertEquals(setOf(""), dana.state.conversations["hen"]!!.first { it.id == root.id }.repliesFolded)
        assertTrue(hen.state.conversations["dana"]!!.first { it.id == root.id }.repliesFolded.isEmpty())
        // My own reply opens it again.
        dana.messaging.replyTo("hen", root.id, "")
        dana.messaging.sendText("hen", "one more")
        advanceUntilIdle()
        assertTrue(dana.state.conversations["hen"]!!.first { it.id == root.id }.repliesFolded.isEmpty())

        hen.stop()
        dana.stop()
    }
}

class ContentTest {
    @Test
    fun padsToBlocksAndBack() {
        val content = Content(text = TextContent("hello", 42))
        val padded = ContentCodec.encode(content)
        assertEquals(0, padded.size % ContentCodec.BLOCK)
        // Every message says what its phone can play.
        assertEquals(content.copy(caps = ContentCodec.myCaps), ContentCodec.decode(padded))
        assertNull(ContentCodec.decode(ByteArray(160)))
    }

    @Test
    fun pairCodesRoundTrip() {
        val code = PairCode("hen.c", byteArrayOf(0x05) + ByteArray(32) { it.toByte() }, "AbCdEfGhIjKlMnOpQrStUv", ByteArray(16) { (it * 7).toByte() }, "ab12ab12ab12ab12")
        val text = code.format()
        assertTrue(text.startsWith("ptt://pair?v=1&u=hen.c&k="), text)
        assertEquals(PairCodeParse.Code(code), PairCode.parse(text))
        assertEquals(PairCodeParse.NotACode, PairCode.parse("ptt://pair?v=1&u=hen&k=AAAA&t=x&s=y"))
        val scannable = byteArrayOf(1, 2, 3)
        assertTrue(SafetyCode.parse(SafetyCode.format(scannable))!!.contentEquals(scannable))
    }
}
