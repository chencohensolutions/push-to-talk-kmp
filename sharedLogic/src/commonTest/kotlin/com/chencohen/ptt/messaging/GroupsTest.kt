package com.chencohen.ptt.messaging

import com.chencohen.ptt.crypto.DeviceAddress
import com.chencohen.ptt.discovery.KeptDiscovery
import com.chencohen.ptt.relay.EnvelopeType
import com.chencohen.ptt.relay.PushKind
import com.chencohen.ptt.settings.EnrolledDevice
import com.chencohen.ptt.settings.KeyValueStore
import com.chencohen.ptt.settings.PttSettings
import com.chencohen.ptt.store.MemoryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.io.encoding.Base64
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class GroupPrefs : KeyValueStore {
    val values = mutableMapOf<String, String>()
    override fun getString(key: String) = values[key]
    override fun putString(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}

/** One phone against [server], as in MessagingTest. */
private class GroupPhone(val server: FakeServer, val user: String, scope: TestScope, seed: Int, number: Int = 1, clock: () -> Long = { 1_000_000L }) {
    val settings = PttSettings(GroupPrefs()).apply {
        serverUrl = "https://203.0.113.7:56400/query"
        identityAlias = "ptt-device-$user-$number"
        serverDiscovery = KeptDiscovery(fingerprint = "ab".repeat(32), id = "ID")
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
    val controller = MessagingController(messaging, dispatcher, main = dispatcher)

    val state get() = messaging.state.value

    fun group(id: String) = state.groups.single { it.id == id }

    fun chat(id: String) = state.conversations[Group.chatOf(id)].orEmpty()

    fun stop() {
        controller.close()
        job.cancel()
    }
}

class GroupsTest {
    /** [a] shows an Add contact code, [b] scans it, [a] confirms. */
    private suspend fun TestScope.pair(a: GroupPhone, b: GroupPhone) {
        val (code, _) = a.messaging.newPairCode()
        b.messaging.pairWith(code, verified = true)
        advanceUntilIdle()
        assertTrue(a.messaging.accept(b.user))
        advanceUntilIdle()
        assertTrue(setOf(a.user, b.user) in a.server.pairs)
    }

    /** Hen owns "Trip" with Dana and Noa in it; Dana and Noa never paired. */
    private suspend fun TestScope.trip(server: FakeServer): Triple<GroupPhone, GroupPhone, GroupPhone> {
        val hen = GroupPhone(server, "hen", this, 1)
        val dana = GroupPhone(server, "dana", this, 2)
        val noa = GroupPhone(server, "noa", this, 3)
        listOf(hen, dana, noa).forEach { it.controller.start() }
        advanceUntilIdle()
        pair(hen, dana)
        pair(hen, noa)
        return Triple(hen, dana, noa)
    }

    private suspend fun TestScope.makeTrip(hen: GroupPhone, dana: GroupPhone, noa: GroupPhone): String {
        val group = hen.messaging.groups.create("Trip", byteArrayOf(1, 2, 3))
        hen.messaging.groups.invite(group.id, listOf("dana", "noa"))
        advanceUntilIdle()
        // The invitation, with the name the owner signed, reaches both, and as the owner is their contact their phones
        // join by themselves (2026-12-06, hen: a contact you add is just in).
        for (phone in listOf(dana, noa)) {
            val joined = phone.group(group.id)
            assertFalse(joined.isInvitation(phone.user))
            assertEquals("Trip", joined.name)
            assertEquals("hen", joined.owner)
        }
        return group.id
    }

    @Test
    fun tellMeWhenInAGroupTheServerTellsArrivalOnceAndTheFirstReaderWakesTheAsker() = runTest {
        // 2026-12-17 (hen): It arrives is the server's (once every member's phone took it, one wake-up, not one per
        // member); reading, the first reader's phone wakes hen.
        val server = FakeServer()
        val (hen, dana, noa) = trip(server)
        val id = makeTrip(hen, dana, noa)
        val chat = Group.chatOf(id)
        fun wakes() = server.accepted.filter { it.pushKind == PushKind.MESSAGE && it.pushUser == "hen" }
        fun asks() = server.accepted.mapNotNull { server.contentOf(it)?.tellAsk }

        // Noa's phone is off.
        noa.controller.stop()
        advanceUntilIdle()
        val text = hen.messaging.sendText(chat, "dinner at 8?")
        advanceUntilIdle()
        hen.messaging.setTell(chat, TellKind.ARRIVES, true)
        hen.messaging.setTell(chat, TellKind.READS, true)
        advanceUntilIdle()
        assertEquals(TellAskContent(arrives = false, reads = true, ids = listOf(text.id)), asks().last(), "reading told to their phones")
        assertEquals(setOf(FakeServer.Watch(hen.address, "", id)), server.watches, "arriving watched by the server")
        assertTrue(wakes().isEmpty(), "dana's phone answers nothing")
        assertTrue(chat in hen.state.talkSettings.tellArrives, "not at every member yet")
        assertTrue(server.arrivedTold.isEmpty())

        // Noa's phone is back: now it reached everyone, and hen is told once.
        noa.controller.start()
        advanceUntilIdle()
        assertEquals(1, server.arrivedTold.size)
        assertEquals(id, server.arrivedTold.single().group)
        assertFalse(chat in hen.state.talkSettings.tellArrives)
        assertTrue(wakes().isEmpty())
        assertEquals(setOf("hen"), dana.settings.tellWakes[chat]?.keys)
        assertEquals(setOf("hen"), noa.settings.tellWakes[chat]?.keys)

        // Dana reads first: her receipt wakes hen, whose ask is done, and the other members are told to forget it.
        dana.messaging.markRead(chat)
        advanceUntilIdle()
        assertEquals(1, wakes().size)
        assertTrue(server.contentOf(wakes().last())!!.receipt!!.read)
        assertTrue(hen.state.talkSettings.tellReads.isEmpty())
        assertEquals(TellAskContent(arrives = false, reads = false, ids = emptyList()), asks().last())
        assertTrue(noa.settings.tellWakes.isEmpty())
        assertTrue(dana.settings.tellWakes.isEmpty())

        // Noa reads later: nobody is woken for it.
        noa.messaging.markRead(chat)
        advanceUntilIdle()
        assertEquals(1, wakes().size)
        assertEquals(1, server.arrivedTold.size)
        listOf(hen, dana, noa).forEach { it.stop() }
    }

    @Test
    fun threeUsersChatInAGroup() = runTest {
        val server = FakeServer()
        val (hen, dana, noa) = trip(server)
        val id = makeTrip(hen, dana, noa)

        // Hen's phone saw them accept on the server and signed them in as members.
        val henGroup = hen.group(id)
        assertEquals(listOf("hen", "dana", "noa"), henGroup.members.map { it.user })
        assertTrue(henGroup.invited.isEmpty())
        for (phone in listOf(dana, noa)) {
            val g = phone.group(id)
            assertEquals(henGroup.version, g.version)
            assertEquals(listOf("hen", "dana", "noa"), g.readers.map { it.user })
            assertEquals(Base64.encode(byteArrayOf(1, 2, 3)), g.picture)
            assertFalse(g.isInvitation(phone.user))
        }
        // Noa isn't Dana's contact: the key the owner named is the one trusted, "not verified by you".
        assertNull(dana.store.contact("noa"))
        assertEquals(Base64.encode(noa.engine.identityKey()!!), Base64.encode(dana.engine.trustedIdentity("noa")!!))

        hen.messaging.sendText(Group.chatOf(id), "Hello trip")
        advanceUntilIdle()
        assertEquals(MessageStatus.SENT, hen.chat(id).single().status)
        // Each member's phone says it has it (2026-11-26, hen: my bubble fills once everyone's phone has it); nobody read it yet.
        assertEquals(setOf("dana", "noa"), hen.chat(id).single().deliveredTo.keys, "the members' delivered receipts in the group")
        assertTrue(hen.chat(id).single().readBy.isEmpty())
        assertEquals(ReadMarks.Reach.RECEIVED, ReadMarks.reaches(hen.chat(id), listOf("dana", "noa"))[hen.chat(id).single().id])
        assertEquals(setOf("noa"), dana.chat(id).single().deliveredTo.keys, "every member keeps who has it, never themselves (2026-12-05)")
        for (phone in listOf(dana, noa)) {
            val m = phone.chat(id).single()
            assertEquals("Hello trip", m.body)
            assertEquals("hen", m.author)
            assertFalse(m.outgoing)
        }
        // (And each member's delivered receipt: one group Send each.)
        assertEquals(1, server.groupSends.count { it.pushKind != PushKind.NONE }, "encrypted once, one group Send (after STALE_DEVICES)")
        assertEquals(3, server.groupSends.size)
        assertTrue(server.groupSends.all { it.envelopes.size == 1 })

        noa.messaging.sendText(Group.chatOf(id), "Hi from Noa")
        advanceUntilIdle()
        assertEquals("noa", dana.chat(id).last().author)
        assertEquals("Hi from Noa", hen.chat(id).last().body)
        assertEquals(2, dana.state.unread[Group.chatOf(id)])
        dana.messaging.markRead(Group.chatOf(id))
        assertNull(dana.state.unread[Group.chatOf(id)])
        advanceUntilIdle()
        // Dana's read receipt reaches Hen through the group: her circle under Hen's message.
        assertTrue("dana" in hen.chat(id).first { it.outgoing }.readBy, "a member's read receipt in the group")
        assertFalse("hen" in hen.chat(id).first { it.outgoing }.readBy)
        // And on Noa's message (2026-12-05, hen: a face sits after the last message they read, whoever wrote it); Noa's
        // phone never marks her own message as read by her.
        assertEquals(setOf("dana"), hen.chat(id).last().readBy.keys)
        // Dana's phone said it has Noa's message: kept on it too (2026-12-05, hen).
        assertEquals(setOf("dana"), hen.chat(id).last().deliveredTo.keys)
        assertTrue(noa.chat(id).last().readBy.isEmpty() || "noa" !in noa.chat(id).last().readBy)

        // Rename: everyone takes the owner's newer change.
        hen.messaging.groups.rename(id, "Trip 2026", null)
        advanceUntilIdle()
        assertEquals("Trip 2026", dana.group(id).name)
        assertEquals("Trip 2026", noa.group(id).name)
        assertTrue(server.queues.values.all { it.isEmpty() }, "every envelope was acknowledged")
        listOf(hen, dana, noa).forEach { it.stop() }
    }

    @Test
    fun aJoinersFirstWordsOpenBeforeTheOwnerHearsTheyJoined() = runTest {
        // 2026-12-04 (hen): Sharon accepted and pushed at once; hen's phone still had her as invited, dropped her sender
        // key, and nothing she sent to the group ever opened there (nor did her delivered receipts come).
        // Dana isn't hen's contact here, so she answers the invitation herself (noa, a contact, is just in).
        val server = FakeServer()
        val hen = GroupPhone(server, "hen", this, 1)
        val dana = GroupPhone(server, "dana", this, 2)
        val noa = GroupPhone(server, "noa", this, 3)
        listOf(hen, dana, noa).forEach { it.controller.start() }
        advanceUntilIdle()
        pair(hen, noa)
        val group = hen.messaging.groups.create("Trip", null)
        hen.messaging.groups.invite(group.id, listOf("dana", "noa"))
        advanceUntilIdle()
        assertTrue(dana.group(group.id).isInvitation("dana"))
        assertFalse(noa.group(group.id).isInvitation("noa"))
        server.holdGroupChanged += setOf("hen", "noa")
        dana.messaging.groups.accept(group.id)
        dana.messaging.sendText(Group.chatOf(group.id), "I'm in")
        advanceUntilIdle()
        assertFalse(hen.group(group.id).isReader("dana"), "hen's phone hasn't heard she joined")
        assertEquals("I'm in", hen.chat(group.id).single().body)
        assertEquals("I'm in", noa.chat(group.id).single().body)

        server.releaseGroupChanged()
        advanceUntilIdle()
        hen.messaging.sendText(Group.chatOf(group.id), "welcome")
        advanceUntilIdle()
        assertEquals(setOf("dana", "noa"), hen.chat(group.id).single { it.body == "welcome" }.deliveredTo.keys, "both phones say they have it")
        listOf(hen, dana, noa).forEach { it.stop() }
    }

    @Test
    fun aReinstalledMemberGetsTheGroupAndItsHistoryBack() = runTest {
        // 2026-12-04 (hen): Sharon reinstalled and started over; her new phone showed the group empty, with no members,
        // and none of its history.
        var clock = 1_000_000L
        val server = FakeServer()
        val hen = GroupPhone(server, "hen", this, 1, clock = { clock })
        val dana = GroupPhone(server, "dana", this, 2, clock = { clock })
        val noa = GroupPhone(server, "noa", this, 3, clock = { clock })
        listOf(hen, dana, noa).forEach { it.controller.start() }
        advanceUntilIdle()
        pair(hen, dana)
        pair(hen, noa)
        val id = makeTrip(hen, dana, noa)
        clock += 60_000
        hen.messaging.sendText(Group.chatOf(id), "Hello trip")
        advanceUntilIdle()
        clock += 60_000
        dana.messaging.sendText(Group.chatOf(id), "Hi all")
        advanceUntilIdle()
        clock += 60_000
        noa.messaging.sendText(Group.chatOf(id), "Hey")
        advanceUntilIdle()
        val before = hen.chat(id).map { it.id }
        assertEquals(3, before.size)
        dana.stop()

        // A day later Dana's new install starts over; Hen accepts her new key.
        clock += 86_400_000L
        val again = GroupPhone(server, "dana", this, 9, number = 2, clock = { clock })
        again.controller.start()
        advanceUntilIdle()
        again.messaging.replaceIdentityKey()
        advanceUntilIdle()
        assertEquals(0L, again.store.group(id)?.version ?: 0L, "only the server's list of it so far")
        hen.messaging.acceptKeyChange("dana")
        advanceUntilIdle()

        // The owner named her new key: her phone has the group, with its members, and its history from Hen's phone.
        val g = again.group(id)
        assertEquals(setOf("hen", "dana", "noa"), g.readers.map { it.user }.toSet())
        assertEquals(Base64.encode(again.engine.identityKey()!!), g.member("dana")!!.identityKey)
        val history = again.chat(id)
        assertEquals(before, history.map { it.id }, "the whole history, in order")
        assertEquals(setOf("hen", "dana", "noa"), history.map { it.author ?: "dana" }.toSet())
        assertTrue(history.single { it.body == "Hi all" }.outgoing, "her own words as hers")
        assertEquals(1, history.count { it.outgoing })
        assertTrue(history.all { it.read })
        assertTrue(again.store.meta.groupHistoryWanted.isEmpty())

        // And the group works on: Noa's next message opens on her new phone.
        noa.messaging.sendText(Group.chatOf(id), "Welcome back")
        advanceUntilIdle()
        assertTrue(again.chat(id).any { it.body == "Welcome back" })
        listOf(hen, noa, again).forEach { it.stop() }
    }

    @Test
    fun aReinstalledMemberWhoMissedTheOwnersChangeAsksForTheGroup() = runTest {
        // 2026-12-10 (hen): Yaakov started over; the owner's phone opened his messages (it trusted his new key) but its
        // one change naming that key never reached him, so his phone showed the group with no name, no members and no
        // history, after every restart. His phone now asks the owner, whose phone names the key and sends the group.
        var clock = 1_000_000L
        val server = FakeServer()
        val hen = GroupPhone(server, "hen", this, 1, clock = { clock })
        val dana = GroupPhone(server, "dana", this, 2, clock = { clock })
        val noa = GroupPhone(server, "noa", this, 3, clock = { clock })
        listOf(hen, dana, noa).forEach { it.controller.start() }
        advanceUntilIdle()
        pair(hen, dana)
        pair(hen, noa)
        val id = makeTrip(hen, dana, noa)
        clock += 60_000
        hen.messaging.sendText(Group.chatOf(id), "Hello trip")
        advanceUntilIdle()
        clock += 60_000
        noa.messaging.sendText(Group.chatOf(id), "Hey")
        advanceUntilIdle()
        dana.stop()

        clock += 86_400_000L
        val again = GroupPhone(server, "dana", this, 9, number = 2, clock = { clock })
        again.controller.start()
        advanceUntilIdle()
        again.messaging.replaceIdentityKey()
        advanceUntilIdle()
        // Hen's phone trusts her new key, as an accepted contact, but its group still names the old one.
        val newKey = again.engine.identityKey()!!
        hen.engine.forget("dana")
        hen.engine.trustIdentity("dana", newKey)
        hen.store.putContact(hen.store.contact("dana")!!.copy(identityKey = Base64.encode(newKey), changedKey = null))
        assertEquals(0L, again.store.group(id)?.version ?: 0L, "only the server's list of it")

        // Her phone asked when it started, before Hen's trusted her key (that went unopened); it asks again a minute on.
        clock += 120_000
        again.messaging.groups.refresh()
        advanceUntilIdle()

        val g = again.group(id)
        assertEquals(setOf("hen", "dana", "noa"), g.readers.map { it.user }.toSet(), "the group, with its members")
        assertEquals(Base64.encode(newKey), hen.group(id).member("dana")!!.identityKey, "the owner named her new key")
        assertEquals(setOf("Hello trip", "Hey"), again.chat(id).map { it.body }.toSet(), "and its history")
        listOf(hen, noa, again).forEach { it.stop() }
    }

    @Test
    fun aMemberPairedOnTheNewKeyOpensTheGroupThoughTheOwnersChangeWasMissed() = runTest {
        // 2026-12-10 (hen): Hadar and Yaakov started over; Sharon, in the group but paired with neither, missed the
        // owner's change naming their new keys, then paired with both on their new keys. Her phone still dropped their
        // sender keys (her copy of the group named the old keys), so nothing of theirs opened in the group.
        val clock = 1_000_000L
        val server = FakeServer()
        val (hen, dana, noa) = trip(server)
        val id = makeTrip(hen, dana, noa)
        val oldKey = Base64.encode(dana.engine.identityKey()!!)
        val again = danaStartsOver(server, hen, dana) { clock }
        // Noa's copy of the group still names Dana's old key, as if the owner's change never came.
        val held = noa.store.group(id)!!
        noa.store.putGroup(held.copy(version = held.version - 1, members = held.members.map { if (it.user == "dana") it.copy(identityKey = oldKey) else it }))
        // Noa paired with Dana's new install: her own trust for Dana is the new key.
        val newKey = again.engine.identityKey()!!
        server.pairs += setOf("noa", "dana")
        noa.engine.forget("dana")
        noa.engine.trustIdentity("dana", newKey)
        noa.store.putContact(Contact("dana", Base64.encode(newKey), paired = true, addedAt = clock))

        again.messaging.sendText(Group.chatOf(id), "Can you see me?")
        advanceUntilIdle()
        assertTrue(noa.chat(id).any { it.body == "Can you see me?" }, "her paired contact's key opens the group")
        assertEquals(Base64.encode(again.engine.identityKey()!!), noa.group(id).member("dana")!!.identityKey, "and the owner's state came again")
        listOf(hen, noa, again).forEach { it.stop() }
    }

    @Test
    fun aMemberWhoMissedTheOwnersChangeAsksForItWhenAKeyDoesntMatch() = runTest {
        // 2026-12-11 (hen: "how to prevent it in the future?"): Noa, not paired with Dana, missed the owner's change
        // naming Dana's new key. Her phone finds the server's key for Dana isn't the one it holds, asks the owner for
        // the group, and Dana's messages open again.
        var clock = 1_000_000L
        val server = FakeServer()
        val hen = GroupPhone(server, "hen", this, 1, clock = { clock })
        val dana = GroupPhone(server, "dana", this, 2, clock = { clock })
        val noa = GroupPhone(server, "noa", this, 3, clock = { clock })
        listOf(hen, dana, noa).forEach { it.controller.start() }
        advanceUntilIdle()
        pair(hen, dana)
        pair(hen, noa)
        val id = makeTrip(hen, dana, noa)
        val oldKey = Base64.encode(dana.engine.identityKey()!!)
        clock += 60_000
        val again = danaStartsOver(server, hen, dana) { clock }
        // Noa's copy of the group is the one before: Dana on her old key, trusted on it.
        val held = noa.store.group(id)!!
        noa.store.putGroup(held.copy(version = held.version - 1, members = held.members.map { if (it.user == "dana") it.copy(identityKey = oldKey) else it }))
        noa.engine.forget("dana")
        noa.engine.trustIdentity("dana", Base64.decode(oldKey))

        again.messaging.sendText(Group.chatOf(id), "One")
        advanceUntilIdle()
        assertEquals(Base64.encode(again.engine.identityKey()!!), noa.group(id).member("dana")!!.identityKey, "the owner's state came again")
        clock += 120_000
        again.messaging.sendText(Group.chatOf(id), "Two")
        advanceUntilIdle()
        assertTrue(noa.chat(id).any { it.body == "Two" }, "her messages open on Noa's phone again")
        listOf(hen, noa, again).forEach { it.stop() }
    }

    @Test
    fun theOwnerSendsAMissedChangeAgainOnTheNextRefresh() = runTest {
        // 2026-12-11: a change of the owner's that didn't reach a member goes to them again, until it does.
        val server = FakeServer()
        val (hen, dana, noa) = trip(server)
        val id = makeTrip(hen, dana, noa)
        server.refuseSendsTo += "noa"
        hen.messaging.groups.rename(id, "Trip 2", null)
        advanceUntilIdle()
        assertEquals("Trip", noa.group(id).name, "the change didn't reach her")
        server.refuseSendsTo -= "noa"
        hen.messaging.groups.refresh()
        advanceUntilIdle()
        assertEquals("Trip 2", noa.group(id).name, "sent again on the next refresh")
        listOf(hen, dana, noa).forEach { it.stop() }
    }

    /** Dana starts over on a new install (number 2) and Hen, the owner, accepts her new key. */
    private suspend fun TestScope.danaStartsOver(server: FakeServer, hen: GroupPhone, dana: GroupPhone, clock: () -> Long): GroupPhone {
        dana.stop()
        val again = GroupPhone(server, "dana", this, 9, number = 2, clock = clock)
        again.controller.start()
        advanceUntilIdle()
        again.messaging.replaceIdentityKey()
        advanceUntilIdle()
        hen.messaging.acceptKeyChange("dana")
        advanceUntilIdle()
        return again
    }

    @Test
    fun aMemberWhosePairingNeverFinishedIsTrustedOnTheOwnersKey() = runTest {
        // 2026-12-06 (hen): Hadar didn't see Sharon's messages in the group after Sharon started over. Hadar's phone had
        // Sharon as a contact from a pairing the server never recorded, so it kept her old key and not the owner's word.
        val clock = 1_000_000L
        val server = FakeServer()
        val (hen, dana, noa) = trip(server)
        val id = makeTrip(hen, dana, noa)
        noa.store.putContact(Contact("dana", Base64.encode(dana.engine.identityKey()!!), paired = false, addedAt = clock))
        val again = danaStartsOver(server, hen, dana) { clock }
        assertEquals(Base64.encode(again.engine.identityKey()!!), noa.group(id).member("dana")!!.identityKey)

        again.messaging.sendText(Group.chatOf(id), "I'm back")
        advanceUntilIdle()
        assertTrue(noa.chat(id).any { it.body == "I'm back" }, "her new key is the owner's, not the unfinished pairing's")
        assertTrue(hen.chat(id).any { it.body == "I'm back" })
        listOf(hen, noa, again).forEach { it.stop() }
    }

    @Test
    fun aPhoneHoldingAMembersOldKeyIsPutRight() = runTest {
        // 2026-12-06: a phone that already took the owner's change but kept the old key (an older app) trusts the named
        // key on its next refresh, gets her sender key when her next message doesn't open, and the missed ones from Hen.
        var clock = 1_000_000L
        val server = FakeServer()
        val hen = GroupPhone(server, "hen", this, 1, clock = { clock })
        val dana = GroupPhone(server, "dana", this, 2, clock = { clock })
        val noa = GroupPhone(server, "noa", this, 3, clock = { clock })
        listOf(hen, dana, noa).forEach { it.controller.start() }
        advanceUntilIdle()
        pair(hen, dana)
        pair(hen, noa)
        val id = makeTrip(hen, dana, noa)
        val oldKey = dana.engine.identityKey()!!
        clock += 60_000
        val again = danaStartsOver(server, hen, dana) { clock }
        noa.engine.forget("dana")
        noa.engine.trustIdentity("dana", oldKey)
        noa.engine.loseSenderKeysOf("dana")
        clock += 60_000
        again.messaging.sendText(Group.chatOf(id), "missed")
        advanceUntilIdle()
        assertTrue(hen.chat(id).any { it.body == "missed" })
        // (Since 2026-12-11 Noa's phone also asks Hen for the group when the server's key for Dana isn't the one it
        // trusts, so "missed" may come in the owner's history before the refresh below.)

        noa.messaging.groups.refresh()
        advanceUntilIdle()
        assertContentEquals(again.engine.identityKey(), noa.engine.trustedIdentity("dana"))
        assertTrue(noa.chat(id).any { it.body == "missed" }, "from the owner's history")
        // A minute on, her next message asks for her sender key again (once a minute at most).
        clock += 120_000
        again.messaging.sendText(Group.chatOf(id), "and now")
        advanceUntilIdle()
        assertTrue(noa.chat(id).any { it.body == "and now" })
        listOf(hen, noa, again).forEach { it.stop() }
    }

    @Test
    fun theOwnersNewInstallGetsItsGroupBackFromTheMembers() = runTest {
        // 2026-12-04 (hen): "if the admin phone is damaged, how can the group recover?"
        var clock = 1_000_000L
        val server = FakeServer()
        val hen = GroupPhone(server, "hen", this, 1, clock = { clock })
        val dana = GroupPhone(server, "dana", this, 2, clock = { clock })
        val noa = GroupPhone(server, "noa", this, 3, clock = { clock })
        listOf(hen, dana, noa).forEach { it.controller.start() }
        advanceUntilIdle()
        pair(hen, dana)
        pair(hen, noa)
        val id = makeTrip(hen, dana, noa)
        clock += 60_000
        hen.messaging.sendText(Group.chatOf(id), "Hello trip")
        advanceUntilIdle()
        clock += 60_000
        dana.messaging.sendText(Group.chatOf(id), "Hi all")
        advanceUntilIdle()
        val before = hen.chat(id).map { it.id }
        hen.stop()

        clock += 86_400_000L
        val again = GroupPhone(server, "hen", this, 9, number = 2, clock = { clock })
        again.controller.start()
        advanceUntilIdle()
        again.messaging.replaceIdentityKey()
        advanceUntilIdle()
        assertEquals(0L, again.store.group(id)?.version ?: 0L)
        // The members accept Hen's new key: their phones give the group back, and Hen's signs it again.
        dana.messaging.acceptKeyChange("hen")
        noa.messaging.acceptKeyChange("hen")
        advanceUntilIdle()

        val g = again.group(id)
        assertEquals("Trip", g.name)
        assertEquals(setOf("hen", "dana", "noa"), g.readers.map { it.user }.toSet())
        assertEquals(Base64.encode(again.engine.identityKey()!!), g.member("hen")!!.identityKey)
        // (Each phone keeps the time its own clock or the server gave a message, so the order may differ here.)
        assertEquals(before.toSet(), again.chat(id).map { it.id }.toSet(), "the history, from the members' phones")
        assertEquals(setOf("hen", "dana"), again.chat(id).map { it.author ?: "hen" }.toSet())
        assertTrue(again.chat(id).single { it.body == "Hello trip" }.outgoing, "Hen's own words as Hen's")
        assertTrue(again.store.meta.groupHistoryWanted.isEmpty())
        // The members took the state signed with the new key: the group goes on.
        assertEquals(g.version, dana.store.group(id)!!.version)
        again.messaging.sendText(Group.chatOf(id), "I'm back")
        advanceUntilIdle()
        assertTrue(dana.chat(id).any { it.body == "I'm back" && it.author == "hen" })
        assertTrue(noa.chat(id).any { it.body == "I'm back" && it.author == "hen" })
        listOf(dana, noa, again).forEach { it.stop() }
    }

    @Test
    fun aNewMemberGetsNoHistoryFromBeforeTheyJoined() = runTest {
        var clock = 1_000_000L
        val server = FakeServer()
        val hen = GroupPhone(server, "hen", this, 1, clock = { clock })
        val dana = GroupPhone(server, "dana", this, 2, clock = { clock })
        val noa = GroupPhone(server, "noa", this, 3, clock = { clock })
        listOf(hen, dana, noa).forEach { it.controller.start() }
        advanceUntilIdle()
        pair(hen, dana)
        pair(hen, noa)
        val id = makeTrip(hen, dana, noa)
        clock += 60_000
        hen.messaging.sendText(Group.chatOf(id), "Before omer")
        advanceUntilIdle()
        clock += 60_000
        val omer = GroupPhone(server, "omer", this, 4, clock = { clock })
        omer.controller.start()
        advanceUntilIdle()
        pair(hen, omer)
        hen.messaging.groups.invite(id, listOf("omer"))
        advanceUntilIdle()
        assertTrue(omer.chat(id).isEmpty(), "invited just now: nothing to ask for")
        // Even if a phone asks, the owner's phone sends only what came after it invited them.
        omer.store.meta = omer.store.meta.copy(groupHistoryWanted = setOf(id))
        omer.messaging.groups.askForHistory()
        advanceUntilIdle()
        assertTrue(omer.chat(id).none { it.body == "Before omer" })
        listOf(hen, dana, noa, omer).forEach { it.stop() }
    }

    @Test
    fun aLostSenderKeyIsAskedForAgain() = runTest {
        val server = FakeServer()
        val (hen, dana, noa) = trip(server)
        val id = makeTrip(hen, dana, noa)
        dana.messaging.sendText(Group.chatOf(id), "one")
        advanceUntilIdle()
        assertEquals("one", hen.chat(id).single().body)

        // Hen's phone lost Dana's key (dropped as she joined, on an older app): her next message asks for it.
        hen.engine.loseSenderKeysOf("dana")
        dana.messaging.sendText(Group.chatOf(id), "two")
        advanceUntilIdle()
        assertEquals(listOf("one", "two"), hen.chat(id).map { it.body }, "asked for her key, took it, opened what was held")
        dana.messaging.sendText(Group.chatOf(id), "three")
        advanceUntilIdle()
        assertTrue(hen.chat(id).any { it.body == "three" })
        hen.messaging.sendText(Group.chatOf(id), "got them")
        advanceUntilIdle()
        assertEquals(setOf("dana", "noa"), hen.chat(id).single { it.body == "got them" }.deliveredTo.keys)
        assertTrue(server.queues.values.all { it.isEmpty() }, "every envelope was acknowledged")
        listOf(hen, dana, noa).forEach { it.stop() }
    }

    @Test
    fun aRemovedMemberCantReadLaterMessages() = runTest {
        val server = FakeServer()
        val (hen, dana, noa) = trip(server)
        val id = makeTrip(hen, dana, noa)
        dana.messaging.sendText(Group.chatOf(id), "before")
        advanceUntilIdle()
        assertEquals("before", noa.chat(id).single().body)
        val oldKey = assertNotNull(dana.group(id).senderKeyId)

        hen.messaging.groups.remove(id, "noa")
        advanceUntilIdle()
        assertTrue(noa.group(id).gone, "Noa's phone knows it is out")
        assertEquals(listOf("hen", "dana"), dana.group(id).readers.map { it.user })
        assertNull(dana.group(id).senderKeyId, "Dana's key goes with Noa")

        dana.messaging.sendText(Group.chatOf(id), "after")
        advanceUntilIdle()
        assertEquals("after", hen.chat(id).last().body)
        assertEquals(listOf("before"), noa.chat(id).map { it.body })
        val newKey = assertNotNull(dana.group(id).senderKeyId)
        assertNotEquals(oldKey, newKey)
        assertFalse(noa.engine.takenSenderKeys.any { it.second == newKey }, "Noa never got Dana's new key")

        // Even a copy of the new message, had the server sent it, wouldn't open on Noa's phone.
        val sent = server.groupSends.last().envelopes.single()
        assertTrue(runCatching { noa.engine.groupDecrypt(DeviceAddress("dana", 1), sent.ciphertext) }.isFailure)
        listOf(hen, dana, noa).forEach { it.stop() }
    }

    @Test
    fun aRemovedMemberGetsNoNewTalkKey() = runTest {
        val server = FakeServer()
        val (hen, dana, noa) = trip(server)
        val id = makeTrip(hen, dana, noa)
        val chat = Group.chatOf(id)
        val before = dana.messaging.talkAudience(chat)
        assertTrue("noa" in before.split(","))

        hen.messaging.groups.remove(id, "noa")
        advanceUntilIdle()
        // Who reads Dana's talk changed: her next join makes a new talk key (LiveTalk), sent by the group's Send.
        val after = dana.messaging.talkAudience(chat)
        assertNotEquals(before, after)
        assertFalse("noa" in after.split(","))
        val newKey = ByteArray(32) { 9 }
        dana.messaging.groups.send(id, Content(talkKey = TalkKeyContent(newKey, 2)), PushKind.NONE)
        advanceUntilIdle()
        assertContentEquals(newKey, hen.messaging.live.keyOf(chat, "dana.1"))
        assertNull(noa.messaging.live.keyOf(chat, "dana.1"), "Noa never gets Dana's new talk key")
        listOf(hen, dana, noa).forEach { it.stop() }
    }

    @Test
    fun aMemberAddedOnlyOnTheServersListGetsNoSenderKey() = runTest {
        val server = FakeServer()
        val (hen, dana, noa) = trip(server)
        val id = makeTrip(hen, dana, noa)
        // Eve is enrolled with keys, and someone with the server's files put her in the group.
        val eve = GroupPhone(server, "eve", this, 4)
        eve.controller.start()
        advanceUntilIdle()
        server.addMemberOnServerOnly(id, "eve")

        hen.messaging.sendText(Group.chatOf(id), "secret plan")
        advanceUntilIdle()
        assertEquals("secret plan", dana.chat(id).single().body)
        assertEquals("secret plan", noa.chat(id).single().body)
        // The server copied it to Eve (the Send had to name her device), but no sender key went to her.
        val toEve = server.groupSends.last().groupDevices.single { it.user == "eve" }.devices.single()
        assertEquals(0, toEve.registrationId, "named for the server, given nothing")
        assertTrue(eve.engine.takenSenderKeys.isEmpty())
        assertTrue(eve.chat(id).isEmpty())
        assertTrue(runCatching { eve.engine.groupDecrypt(DeviceAddress("hen", 1), server.groupSends.last().envelopes.single().ciphertext) }.isFailure)

        // Nor do the members take hers: her sender key and group message are dropped.
        val eveSender = Sender(eve.engine, server.api(eve.address), eve.messaging.socket::send, { eve.settings.device })
        eve.engine.trustIdentity("dana", dana.engine.identityKey()!!)
        val distributionId = "00000000-0000-4000-8000-000000000001"
        eveSender.send("dana", Content(senderKey = SenderKeyContent(id, eve.engine.senderKeyDistribution(distributionId))))
        advanceUntilIdle()
        assertFalse(dana.engine.takenSenderKeys.any { it.first.user == "eve" })
        listOf(hen, dana, noa, eve).forEach { it.stop() }
    }

    @Test
    fun onlyTheOwnersSignedChangesAreTaken() = runTest {
        val server = FakeServer()
        val (hen, dana, noa) = trip(server)
        val id = makeTrip(hen, dana, noa)
        val version = noa.group(id).version

        // Dana sends Noa a change in hen's name, signed with Dana's own key: refused.
        val forged = GroupStateContent(id = id, owner = "hen", version = version + 10, name = "Dana's now", members = listOf(GroupMemberContent("dana", dana.engine.identityKey()!!)))
        val bytes = GroupStateCodec.encode(forged)
        val danaSender = Sender(dana.engine, server.api(dana.address), dana.messaging.socket::send, { dana.settings.device })
        danaSender.send("noa", Content(groupChange = GroupChangeContent(bytes, dana.engine.sign(bytes))), pushKind = PushKind.SYNC)
        advanceUntilIdle()
        assertEquals("Trip", noa.group(id).name)
        assertEquals(version, noa.group(id).version)
        listOf(hen, dana, noa).forEach { it.stop() }
    }

    @Test
    fun declineLeaveAndDelete() = runTest {
        val server = FakeServer()
        val hen = GroupPhone(server, "hen", this, 1)
        val dana = GroupPhone(server, "dana", this, 2)
        val noa = GroupPhone(server, "noa", this, 3)
        listOf(hen, dana, noa).forEach { it.controller.start() }
        advanceUntilIdle()
        pair(hen, dana)
        // Noa isn't hen's contact: she is asked (2026-12-06, groups take anyone); dana, a contact, is just in.
        val id = hen.messaging.groups.create("Family", null).id
        hen.messaging.groups.invite(id, listOf("dana", "noa"))
        advanceUntilIdle()
        assertTrue(noa.group(id).isInvitation("noa"))
        assertEquals("Family", noa.group(id).name)

        // Noa declines: the invitation goes from her phone, and hen's signed list drops her.
        noa.messaging.groups.leave(id)
        advanceUntilIdle()
        assertTrue(noa.state.groups.none { it.id == id })
        assertEquals(listOf("hen", "dana"), hen.group(id).members.map { it.user })
        assertTrue(hen.group(id).invited.isEmpty())

        // Dana leaves: her chat stays, read only; hen's list drops her.
        dana.messaging.groups.leave(id)
        advanceUntilIdle()
        assertTrue(dana.group(id).gone)
        assertEquals(listOf("hen"), hen.group(id).members.map { it.user })

        // Hen adds Dana again (she is back in by herself), then hen deletes the group.
        hen.messaging.groups.invite(id, listOf("dana"))
        advanceUntilIdle()
        assertFalse(dana.group(id).isInvitation("dana"))
        assertTrue(dana.group(id).isReader("dana"))
        assertFalse(dana.group(id).gone)
        hen.messaging.groups.delete(id)
        advanceUntilIdle()
        assertTrue(dana.group(id).gone)
        assertTrue(hen.group(id).gone)
        assertTrue(server.groups.isEmpty())
        // A text to a gone group fails at once.
        assertEquals(MessageStatus.FAILED, dana.messaging.sendText(Group.chatOf(id), "anyone?").status)
        listOf(hen, dana, noa).forEach { it.stop() }
    }

    @Test
    fun picturesReachContactsAndGroupMembers() = runTest {
        // 2026-11-24 (hen): a picture goes end to end to contacts and to each group; only once each, and its removal too.
        val server = FakeServer()
        val (hen, dana, noa) = trip(server)
        val id = makeTrip(hen, dana, noa)
        val face = ByteArray(2_000) { (it % 251).toByte() }
        hen.messaging.setMyPicture(face)
        advanceUntilIdle()
        val pictureId = hen.state.pictures[""]
        assertNotNull(pictureId)
        for (phone in listOf(dana, noa)) {
            assertEquals(pictureId, phone.state.pictures["hen"], "${phone.user} got it")
            assertContentEquals(face, phone.messaging.picture("hen"))
        }
        // Said again (the app opened): no second copy of the bytes.
        val before = server.groupSends.size
        hen.messaging.shareProfile()
        advanceUntilIdle()
        assertEquals(before, server.groupSends.size, "the group already has this picture")

        // Dana's phone lost it (it had an app without pictures then): told of it again without the bytes, it asks.
        dana.store.removePicture("hen")
        hen.store.putPictureSent("dana", pictureId!!)
        hen.messaging.shareProfile()
        advanceUntilIdle()
        assertEquals(pictureId, dana.state.pictures["hen"], "asked for and sent again")

        hen.messaging.setMyPicture(null)
        advanceUntilIdle()
        assertNull(hen.state.pictures[""])
        for (phone in listOf(dana, noa)) assertNull(phone.state.pictures["hen"], "${phone.user}: gone")
        listOf(hen, dana, noa).forEach { it.stop() }
    }

    @Test
    fun facesTravelAsStickersAndReactions() = runTest {
        // 2026-11-24 (hen): the face's expressions go with the picture; a face is sent as a message; a face reacts.
        val server = FakeServer()
        val (hen, dana, noa) = trip(server)
        val id = makeTrip(hen, dana, noa)
        val smile = ByteArray(500) { 7 }
        hen.messaging.setMyPicture(ByteArray(900) { 1 }, mapOf(1 to smile, 3 to ByteArray(400) { 3 }))
        advanceUntilIdle()
        assertEquals(listOf(1, 3), dana.messaging.faceCodes("hen"))
        assertContentEquals(smile, noa.messaging.face("hen", 1), "a group member who isn't a contact too")
        // Dana's phone had an app without faces then: told of the picture again, it asks, and gets them.
        val pictureId = dana.store.pictureId("hen")!!
        dana.store.putPicture("hen", pictureId, ByteArray(900) { 1 })
        hen.messaging.shareProfile()
        advanceUntilIdle()
        assertEquals(listOf(1, 3), dana.messaging.faceCodes("hen"), "asked for again")

        hen.messaging.sendFace("dana", 1, "x")
        advanceUntilIdle()
        val got = dana.state.conversations["hen"]!!.last()
        assertEquals(2, got.face)
        assertEquals("x", got.body, "what an app without faces shows")

        dana.messaging.react(got.id, 3)
        advanceUntilIdle()
        assertEquals(4, hen.state.conversations["dana"]!!.last().reactions["dana"])
        assertEquals(4, dana.state.conversations["hen"]!!.last().reactions[""])
        dana.messaging.react(got.id, null)
        advanceUntilIdle()
        assertTrue(hen.state.conversations["dana"]!!.last().reactions.isEmpty(), "taken back")

        hen.messaging.sendFace(Group.chatOf(id), 2, "y")
        advanceUntilIdle()
        assertEquals(3, noa.chat(id).last().face)
        listOf(hen, dana, noa).forEach { it.stop() }
    }

    @Test
    fun groupChangedEnvelopesCarryTheGroup() = runTest {
        val server = FakeServer()
        val hen = GroupPhone(server, "hen", this, 1)
        hen.controller.start()
        advanceUntilIdle()
        val id = hen.messaging.groups.create("Solo", null).id
        // Alone with one phone, a message goes to nobody and is accepted.
        hen.messaging.sendText(Group.chatOf(id), "note to self")
        advanceUntilIdle()
        assertEquals(MessageStatus.SENT, hen.chat(id).single().status)
        assertEquals(EnvelopeType.SENDER_KEY_MESSAGE, server.groupSends.single().envelopes.single().type)
        hen.stop()
    }
}
