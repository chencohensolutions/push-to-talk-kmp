package com.chencohen.ptt.messaging

import com.chencohen.ptt.crypto.DeviceAddress
import com.chencohen.ptt.discovery.KeptDiscovery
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
import kotlinx.serialization.protobuf.ProtoBuf
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private class PrivatePrefs : KeyValueStore {
    val values = mutableMapOf<String, String>()
    override fun getString(key: String) = values[key]
    override fun putString(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}

/** What each notification was given to say. */
private class Told : MessageNotifier {
    val bodies = mutableListOf<List<TextMessage>>()
    override fun incoming(contact: Contact, unread: List<TextMessage>) {
        bodies += listOf(unread)
    }

    override fun read(user: String) {}

    override fun incomingGroup(group: Group, unread: List<TextMessage>) {
        bodies += listOf(unread)
    }
}

private class PrivatePhone(val server: FakeServer, val user: String, scope: TestScope, seed: Int, number: Int = 1) {
    val settings = PttSettings(PrivatePrefs()).apply {
        serverUrl = "https://203.0.113.7:56400/query"
        identityAlias = "ptt-device-$user-$number"
        serverDiscovery = KeptDiscovery(fingerprint = "ab".repeat(32), id = "ID")
        device = EnrolledDevice(user, number, "Pixel")
        liveTyping = false
    }
    val store = MessagingStore(MemoryStore())
    private val job = SupervisorJob()
    val messaging = Messaging(
        settings, FakeCryptoEngine(Random(seed)), store, server.api(DeviceAddress(user, number)), server.connector(DeviceAddress(user, number)),
        CoroutineScope(scope.coroutineContext + job), now = { 1_000_000L }, random = Random(seed),
    )
    val told = Told().also { messaging.notifier = it }
    private val dispatcher = StandardTestDispatcher(scope.testScheduler)
    val controller = MessagingController(messaging, dispatcher, main = dispatcher)
    val state get() = messaging.state.value

    fun chat(name: String) = state.conversations[name].orEmpty()
    fun private(chat: String) = messaging.setChatOption(chat, ChatOption.PRIVATE, true)
    fun isPrivate(chat: String) = ChatOptions.view(messaging.talkSettings(), chat, 1_000_000L, 0).privateOn

    fun stop() {
        controller.close()
        job.cancel()
    }
}

class PrivateMessagesTest {
    private suspend fun TestScope.pair(a: PrivatePhone, b: PrivatePhone) {
        val (code, _) = a.messaging.newPairCode()
        b.messaging.pairWith(code, verified = true)
        advanceUntilIdle()
        assertTrue(a.messaging.accept(b.user))
        advanceUntilIdle()
    }

    /** hen and dana, paired and connected. */
    private fun two(body: suspend TestScope.(FakeServer, PrivatePhone, PrivatePhone) -> Unit) = runTest {
        val server = FakeServer()
        val hen = PrivatePhone(server, "hen", this, 1)
        val dana = PrivatePhone(server, "dana", this, 2)
        hen.controller.start()
        dana.controller.start()
        advanceUntilIdle()
        pair(hen, dana)
        body(server, hen, dana)
        hen.stop()
        dana.stop()
    }

    @Test
    fun theLengths() {
        val hour = ChatTones.HOUR_MS
        val on = PrivateMessages.set(emptyMap(), "dana", true)
        assertEquals(PrivateSending(ToneLength.NEXT), PrivateMessages.active(on, "dana", 0), "the next message, to begin with")
        assertNull(PrivateMessages.active(on, "gil", 0))
        assertEquals(emptyMap(), PrivateMessages.sent(on, "dana", 0), "used by one message")

        val timed = PrivateMessages.setLength(on, "dana", ToneLength.HOUR, 10)
        assertEquals(timed, PrivateMessages.sent(timed, "dana", 20))
        assertNotNull(PrivateMessages.active(timed, "dana", 9 + hour))
        assertNull(PrivateMessages.active(timed, "dana", 10 + hour))
        assertEquals(emptyMap(), PrivateMessages.sent(timed, "dana", 10 + hour))

        val stays = PrivateMessages.setLength(on, "dana", ToneLength.UNTIL_OFF, 10)
        assertEquals(stays, PrivateMessages.sent(stays, "dana", 100 * hour))
        assertEquals(on, PrivateMessages.setLength(on, "dana", ToneLength.EIGHT_HOURS, 0), "not one it offers")
        assertEquals(emptyMap(), PrivateMessages.setLength(emptyMap(), "dana", ToneLength.HOUR, 0), "not on")
        assertEquals(emptyMap(), PrivateMessages.set(stays, "dana", false))
    }

    @Test
    fun privateIsBesideTheTone() {
        var talk = ChatOptions.set(TalkSettings(), "dana", ChatOption.URGENT, true, 0)
        talk = ChatOptions.set(talk, "dana", ChatOption.PRIVATE, true, 0)
        val view = ChatOptions.view(talk, "dana", 0, 0)
        assertTrue(view.urgent && view.privateOn)
        assertEquals(ToneLength.NEXT, view.privateLength)
        assertNull(view.privateEndsAt)
        assertFalse(ChatOptions.view(ChatOptions.set(talk, "dana", ChatOption.PRIVATE, false, 0), "dana", 0, 0).privateOn)
    }

    @Test
    fun anOlderAppNeverHasTheWords() {
        val content = Content(text = TextContent("the secret", 5, "m1", face = 3, tone = Tone.URGENT), media = MediaContent("m1", 5, "a caption"))
        val sent = content.sealed()
        assertEquals("m1", sent.text?.id)
        assertEquals(Tone.URGENT, sent.text?.tone)
        assertEquals(PrivateContent.OLDER_APPS, sent.text?.body)
        assertEquals(0, sent.text?.face)
        assertNull(sent.media)
        assertEquals(content.copy(caps = ContentCodec.myCaps), ContentCodec.decode(ContentCodec.encode(sent))?.copy(privately = null), "this app puts them back")

        val edit = Content(edit = EditContent("m1", "the new secret")).sealed()
        assertNull(edit.edit)
        assertEquals("the new secret", edit.unsealed().edit?.body)
        val restore = Content(restore = RestoreContent("m1", "the secret", face = 2, secret = true)).sealed()
        assertEquals(PrivateContent.OLDER_APPS, restore.restore?.body)
        assertEquals(RestoreContent("m1", "the secret", face = 2, secret = true), restore.unsealed().restore)
    }

    @Test
    fun aPrivateTextIsCoveredOnBothPhonesUntilOpened() = two { server, hen, dana ->
        hen.private("dana")
        assertTrue(hen.isPrivate("dana"))
        hen.messaging.sendText("dana", "the secret")
        hen.messaging.sendText("dana", "not a secret")
        advanceUntilIdle()
        assertFalse(hen.isPrivate("dana"), "only the next message")

        // Both phones keep it, and neither screen has it.
        for ((phone, chat) in listOf(hen to "dana", dana to "hen")) {
            val (first, second) = phone.chat(chat)
            assertTrue(first.secret && first.covered)
            assertEquals("", first.body)
            assertEquals("not a secret", second.body)
            assertFalse(second.secret)
            assertEquals("the secret", phone.store.messagesWith(chat).first().body)
        }
        assertFalse(dana.told.bodies.flatten().any { "the secret" in it.body })
        assertTrue(dana.told.bodies.first().single().covered)
        val wire = server.accepted.mapNotNull { server.contentOf(it) }.single { it.privately != null }
        assertEquals("the secret", wire.text?.body)

        // Opened: hers alone, and all of them; the next one too while it is open.
        dana.messaging.openPrivate("hen")
        assertEquals("the secret", dana.chat("hen").first().body)
        assertFalse(dana.chat("hen").first().covered)
        assertTrue(hen.chat("dana").first().covered)
        dana.messaging.coverPrivate("hen")
        assertTrue(dana.chat("hen").first().covered)
    }

    @Test
    fun openOnesAreCoveredAgainAfterAMinuteOrWhenTheAppGoesBack() = two { _, hen, _ ->
        hen.private("dana")
        hen.messaging.sendText("dana", "the secret")
        advanceUntilIdle()
        hen.messaging.openPrivate("dana")
        advanceTimeBy(50_000)
        hen.messaging.touchPrivate("dana")
        advanceTimeBy(50_000)
        assertFalse(hen.chat("dana").single().covered, "touched since")
        advanceTimeBy(11_000)
        assertTrue(hen.chat("dana").single().covered)

        hen.messaging.openPrivate("dana")
        assertFalse(hen.chat("dana").single().covered)
        hen.messaging.stop()
        assertTrue(hen.chat("dana").single().covered)
        assertEquals(emptySet(), hen.state.privateOpen)
    }

    @Test
    fun homeAlwaysHasItCovered() = two { _, hen, _ ->
        hen.private("dana")
        hen.messaging.sendText("dana", "the secret")
        advanceUntilIdle()
        hen.messaging.openPrivate("dana")
        val last = assertNotNull(hen.state.lastMessages["dana"])
        assertTrue(last.covered)
        assertEquals(PreviewKind.PRIVATE, MessagePreview.of(last).kind)
    }

    @Test
    fun seenCoveredIsNotReadUntilItOpens() = two { _, hen, dana ->
        dana.messaging.start()
        dana.messaging.openChat = "hen"
        hen.private("dana")
        hen.messaging.sendText("dana", "the secret")
        hen.messaging.sendText("dana", "hello")
        advanceTimeBy(2_000)
        assertEquals(emptyMap(), dana.state.unread, "no badge")
        assertEquals(listOf(MessageStatus.DELIVERED, MessageStatus.READ), hen.chat("dana").map { it.status })
        // Looking at the chat again tells nothing more.
        dana.messaging.markAllRead("hen")
        advanceTimeBy(2_000)
        assertEquals(MessageStatus.DELIVERED, hen.chat("dana").first().status)

        dana.messaging.openPrivate("hen")
        // (Not until idle: a minute later it is covered.)
        advanceTimeBy(1_000)
        assertEquals(MessageStatus.READ, hen.chat("dana").first().status)
    }

    @Test
    fun oneThatCameWithTheChatClosedIsReadOnlyWhenOpenedToo() = two { _, hen, dana ->
        hen.private("dana")
        hen.messaging.sendText("dana", "the secret")
        advanceUntilIdle()
        assertEquals(mapOf("hen" to 1), dana.state.unread)
        dana.messaging.markAllRead("hen")
        advanceUntilIdle()
        assertEquals(emptyMap(), dana.state.unread)
        assertEquals(MessageStatus.DELIVERED, hen.chat("dana").single().status)
        dana.messaging.openPrivate("hen")
        advanceTimeBy(1_000)
        assertEquals(MessageStatus.READ, hen.chat("dana").single().status)
    }

    @Test
    fun nothingShowsAsItIsWritten() = two { server, hen, dana ->
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(liveTyping = true, liveTypingFor = mapOf("dana" to true)))
        hen.messaging.draft("dana", "not yet pri")
        advanceTimeBy(500)
        assertEquals("not yet pri", dana.state.drafts["hen"]?.text)
        hen.private("dana")
        advanceTimeBy(500)
        assertNull(dana.state.drafts["hen"]?.text?.takeIf { it.isNotEmpty() }, "taken away")
        hen.messaging.draft("dana", "the secret")
        advanceTimeBy(500)
        assertNull(dana.state.drafts["hen"]?.text?.takeIf { it.isNotEmpty() })
        val sent = hen.messaging.sendText("dana", "the secret")
        advanceTimeBy(500)

        // Nor as it is edited; the edit goes sealed.
        hen.messaging.editLive(sent.id, "the new sec")
        advanceTimeBy(500)
        assertNull(dana.state.liveEdits[sent.id]?.text)
        hen.messaging.editText(sent.id, "the new secret")
        advanceTimeBy(500)
        assertEquals("the new secret", dana.store.message(sent.id)?.body)
        assertTrue(dana.store.message(sent.id)!!.secret)
        assertEquals("", dana.chat("hen").single().body)
        assertNull(dana.chat("hen").single().editedAt)
        val edits = server.accepted.mapNotNull { server.contentOf(it) }.filter { it.edit?.id == sent.id }
        assertTrue(edits.isNotEmpty() && edits.all { it.privately != null })
    }

    @Test
    fun aFaceIsCoveredAndAReplyToItToo() = two { _, hen, dana ->
        hen.private("dana")
        val face = hen.messaging.sendFace("dana", 2, "🙂")
        advanceUntilIdle()
        assertEquals(0, dana.chat("hen").single().face)
        assertEquals(3, dana.store.message(face.id)?.face)
        dana.private("hen")
        dana.messaging.sendReply("hen", "my secret", face.id, "")
        advanceUntilIdle()
        val reply = hen.chat("dana").last()
        assertTrue(reply.covered)
        assertEquals(face.id, reply.replyTo?.id)
    }

    @Test
    fun deletedAndPutBackItIsStillPrivate() = two { _, hen, dana ->
        hen.private("dana")
        val sent = hen.messaging.sendText("dana", "the secret")
        advanceUntilIdle()
        hen.messaging.deleteMessage(sent.id)
        advanceTimeBy(1_000)
        assertTrue(dana.chat("hen").single().deleted)
        assertFalse(dana.chat("hen").single().covered, "only that it was deleted")
        hen.messaging.undoDelete(listOf(sent.id))
        advanceUntilIdle()
        assertTrue(dana.chat("hen").single().covered)
        assertEquals("the secret", dana.store.message(sent.id)?.body)
    }

    @Test
    fun inAGroupAndOnMyOtherPhone() = runTest {
        val server = FakeServer()
        val hen = PrivatePhone(server, "hen", this, 1)
        val dana = PrivatePhone(server, "dana", this, 2)
        hen.controller.start()
        dana.controller.start()
        advanceUntilIdle()
        pair(hen, dana)
        val group = hen.messaging.groups.create("Family", null)
        hen.messaging.groups.invite(group.id, listOf("dana"))
        advanceUntilIdle()
        val chat = Group.chatOf(group.id)
        hen.private(chat)
        hen.messaging.sendText(chat, "the secret")
        advanceUntilIdle()
        assertTrue(dana.chat(chat).single().covered)
        assertEquals("hen", dana.chat(chat).single().author)
        assertEquals("the secret", dana.store.messagesWith(chat).single().body)
        assertTrue(dana.told.bodies.last().single().covered)
        dana.messaging.markAllRead(chat)
        advanceUntilIdle()
        assertEquals(emptyMap(), hen.chat(chat).single().readBy)
        dana.messaging.openPrivate(chat)
        advanceTimeBy(1_000)
        assertEquals(setOf("dana"), hen.chat(chat).single().readBy.keys)
        assertEquals("the secret", dana.chat(chat).single().body)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aHistoryKeepsThemPrivate() {
        val messages = listOf(TextMessage("a", "dana", true, "the secret", 1, secret = true), TextMessage("b", "dana", true, "hello", 2))
        val (a, b) = historyParts(messages).single()
        assertEquals(PrivateContent.OLDER_APPS, a.body)
        assertEquals("the secret", a.unsealed().body)
        assertNotNull(a.unsealed().privately)
        assertEquals("hello", b.unsealed().body)
        assertNull(b.privately)
    }

    @Test
    fun whatDidntChangeIsHandedOutAgain() {
        val covers = PrivateCovers()
        val plain = listOf(TextMessage("b", "dana", true, "hello", 2))
        assertSame(plain, covers.shown("gil", plain, open = false))
        val secret = TextMessage("a", "dana", true, "the secret", 1, secret = true, media = MediaContent("a", 1))
        val reply = TextMessage("c", "dana", false, "nice", 3, replyTo = ReplyRef("a", "picture"))
        val list = listOf(secret, reply)
        val shown = covers.shown("dana", list, open = false)
        assertSame(shown, covers.shown("dana", list, open = false))
        assertNull(shown.first().media)
        assertEquals(ReplyRef("a"), shown.last().replyTo, "its pictures aren't there to answer")
        val more = covers.shown("dana", list + plain, open = false)
        assertSame(shown.first(), more.first())
        assertSame(list, covers.shown("dana", list, open = true))
    }

    @Test
    fun aCoveredCopyIsNeverWritten() {
        // Written without its flag, so one that reached the store would come back as an empty message.
        val covered = PrivateMessages.cover(TextMessage("a", "dana", true, "the secret", 1, secret = true))
        assertTrue(covered.covered)
        assertTrue(runCatching { MessagingStore(MemoryStore()).putMessage(covered) }.isFailure)
        assertFalse(ProtoBuf.decodeFromByteArray(TextMessage.serializer(), ProtoBuf.encodeToByteArray(TextMessage.serializer(), covered)).covered)
    }
}
