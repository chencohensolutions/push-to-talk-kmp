package com.chencohen.ptt.media

import kotlin.random.Random
import com.chencohen.ptt.messaging.filmedNow
import com.chencohen.ptt.messaging.MessageStatus
import com.chencohen.ptt.messaging.MediaKind
import com.chencohen.ptt.media.live.LiveFilms
import com.chencohen.ptt.film.LiveMp4
import com.chencohen.ptt.messaging.Contact
import com.chencohen.ptt.messaging.FakeServer
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.MessageNotifier
import com.chencohen.ptt.messaging.TextMessage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** A photo series between two phones: photos that join a message that already went, are taken back, wait, and stop joining. */
@OptIn(ExperimentalCoroutinesApi::class)
class PhotoSeriesTest {
    private suspend fun TestScope.paired(): Triple<FakeServer, MediaPhone, MediaPhone> {
        val server = FakeServer()
        val hen = MediaPhone(server, "hen", this, 1, screen = 1440)
        val dana = MediaPhone(server, "dana", this, 2, screen = 1080)
        hen.controller.start()
        dana.controller.start()
        advanceUntilIdle()
        val (code, _) = hen.messaging.newPairCode()
        dana.messaging.pairWith(code, verified = true)
        advanceUntilIdle()
        assertTrue(hen.messaging.accept("dana"))
        advanceUntilIdle()
        return Triple(server, hen, dana)
    }

    /** Some seconds pass; never until idle: an open camera says so again and again. */
    private fun TestScope.pass(seconds: Int = 2) {
        advanceTimeBy(seconds * 1_000L)
        runCurrent()
    }

    private fun TestScope.take(phone: MediaPhone, vararg photos: String) {
        for (photo in photos) phone.work.launch { phone.messaging.series.take("dana", photo, "") }
        pass()
    }

    private val MediaPhone.series get() = messaging.series.views.value["dana"]
    private fun MediaPhone.pictures(chat: String) = store.conversations()[chat].orEmpty().filter { it.media != null }
    private fun names(message: TextMessage) = message.media!!.items.map { it.name }

    @Test
    fun eachPhotoJoinsTheMessageTheFirstOneSent() = runTest {
        val (_, hen, dana) = paired()
        val told = mutableListOf<String>()
        dana.messaging.notifier = object : MessageNotifier {
            override fun incoming(contact: Contact, unread: List<TextMessage>) { told += "came ${unread.last().body}" }
            override fun photosJoined(contact: Contact?, group: Group?, unread: List<TextMessage>) { told += "joined ${unread.last().body}" }
            override fun read(user: String) {}
        }
        hen.messaging.series.open("dana", adds = false, words = "")
        take(hen, "photo 1")
        val sent = hen.pictures("dana").single()
        assertEquals(1, dana.pictures("hen").single().media!!.items.size, "the first one went at once")
        take(hen, "photo 2")
        take(hen, "photo 3")

        for (message in listOf(hen.pictures("dana").single(), dana.pictures("hen").single())) {
            assertEquals(sent.id, message.id)
            assertEquals(names(hen.pictures("dana").single()), names(message))
            assertEquals(3, message.media!!.items.size)
            assertNull(message.editedAt, "not an edited message")
        }
        assertEquals(listOf("came 📷", "joined 📷 ×2", "joined 📷 ×3"), told, "one notification, its line follows")
        for (item in dana.pictures("hen").single().media!!.items) assertNotNull(dana.work.async { dana.messaging.media.preview(sent.id, item.id) }.also { pass() }.await())
        assertEquals(List(3) { PhotoStep.SENT }, hen.series!!.photos.map { it.step })
        assertEquals(3, hen.series!!.inMessage)

        // While its camera is open they see that more may come.
        assertEquals(setOf(sent.id), dana.messaging.state.value.photosComing.keys)
        hen.messaging.series.leave("dana")
        pass()
        assertTrue(dana.messaging.state.value.photosComing.isEmpty())
        assertEquals(mapOf("dana" to sent.id), hen.messaging.state.value.growing)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aSeriesTakesMoreForTwoMinutesAndOnlyWhileItIsTheLastThingSent() = runTest {
        val (_, hen, dana) = paired()
        val series = hen.messaging.series
        series.open("dana", adds = false, words = "Noa's birthday")
        take(hen, "photo 1")
        series.leave("dana")
        pass(100)
        series.open("dana", adds = true, words = "")
        assertEquals("Noa's birthday", hen.series!!.words)
        take(hen, "photo 2")
        assertEquals(2, dana.pictures("hen").single().media!!.items.size)
        assertEquals("Noa's birthday", dana.pictures("hen").single().media!!.caption)
        series.leave("dana")
        pass(121)
        assertNull(hen.series)
        assertTrue(hen.messaging.state.value.growing.isEmpty())

        // Asked for more too late, it is another message.
        series.open("dana", adds = true, words = "")
        take(hen, "photo 3")
        assertEquals(listOf(2, 1), dana.pictures("hen").map { it.media!!.items.size })
        series.leave("dana")
        // Theirs doesn't end it, mine does.
        dana.work.launch { dana.messaging.sendText("hen", "wow") }
        pass()
        assertEquals(1, hen.messaging.state.value.growing.size)
        hen.clock += 1_000
        hen.work.launch { hen.messaging.sendText("dana", "more later") }
        pass()
        assertTrue(hen.messaging.state.value.growing.isEmpty())
        hen.stop()
        dana.stop()
    }

    @Test
    fun aPhotoIsTakenBackForEveryoneAndTheOnlyOneTakesItsMessage() = runTest {
        val (_, hen, dana) = paired()
        val series = hen.messaging.series
        series.open("dana", adds = false, words = "")
        take(hen, "photo 1", "photo 2")
        val first = names(hen.pictures("dana").single()).first()
        hen.work.launch { series.takeBack("dana", "photo 2") }
        pass()
        assertEquals(listOf(first), names(dana.pictures("hen").single()))
        assertEquals(listOf("photo 1"), hen.series!!.photos.map { it.source })

        hen.work.launch { series.takeBack("dana", "photo 1") }
        pass()
        assertTrue(dana.pictures("hen").isEmpty())
        assertTrue(hen.pictures("dana").isEmpty())
        take(hen, "photo 3")
        assertEquals(1, dana.pictures("hen").single().media!!.items.size, "the next one sends a message again")
        hen.stop()
        dana.stop()
    }

    @Test
    fun photosTakenOfflineWaitAndGoTogether() = runTest {
        val (server, hen, dana) = paired()
        hen.messaging.series.open("dana", adds = false, words = "")
        take(hen, "photo 1")
        assertTrue(hen.messaging.state.value.joining.isEmpty(), "whole once it went, though more can join")
        assertEquals(1, hen.messaging.state.value.growing.size)
        server.breakUploadsAt = 0
        take(hen, "photo 2", "photo 3")
        assertEquals(listOf(PhotoStep.SENT, PhotoStep.GOING, PhotoStep.GOING), hen.series!!.photos.map { it.step })
        assertEquals(1, dana.pictures("hen").single().media!!.items.size)
        assertEquals(setOf(hen.pictures("dana").single().id), hen.messaging.state.value.joining, "dashed while a photo of it waits")
        server.breakUploadsAt = Long.MAX_VALUE
        pass(90)
        assertTrue(hen.messaging.state.value.joining.isEmpty())
        assertEquals(names(hen.pictures("dana").single()), names(dana.pictures("hen").single()))
        assertEquals(3, dana.pictures("hen").single().media!!.items.size)
        assertEquals(List(3) { PhotoStep.SENT }, hen.series!!.photos.map { it.step })
        hen.stop()
        dana.stop()
    }

    @Test
    fun aFullMessageIsFollowedByAnother() = runTest {
        val (_, hen, dana) = paired()
        hen.messaging.series.open("dana", adds = false, words = "all")
        for (n in 1..MediaSharing.MAX_ITEMS + 2) take(hen, "photo $n")
        assertEquals(listOf(30, 2), dana.pictures("hen").map { it.media!!.items.size })
        assertEquals(listOf("all", ""), dana.pictures("hen").map { it.media!!.caption })
        assertEquals(2, hen.series!!.inMessage)
        hen.stop()
        dana.stop()
    }

    @Test
    fun wordsWrittenAfterTheFirstPhotoGoOnItsMessage() = runTest {
        val (_, hen, dana) = paired()
        hen.messaging.series.open("dana", adds = false, words = "")
        take(hen, "photo 1", "photo 2")
        hen.work.launch { hen.messaging.series.write("dana", "At the beach") }
        pass()
        take(hen, "photo 3")
        val message = dana.pictures("hen").single()
        assertEquals("At the beach", message.media!!.caption)
        assertEquals(3, message.media!!.items.size)
        hen.stop()
        dana.stop()
    }

    private val header = Random(3).nextBytes(900)
    private val parts = (0 until 4).map { LiveMp4.Fragment(it, it * 1_000L, 1_000L, Random(it).nextBytes(180_000)) }
    private val look = LiveFilms.Look(1080, 1920, true, 1_000_000, 120, null)
    private fun hold(phone: MediaPhone) = phone.messaging.films.begin("dana", look, header, joins = true)

    /** The button held between two photos: the film is live in the same message, then an ordinary video there. */
    @Test
    fun aFilmHeldBetweenPhotosJoinsTheirMessage() = runTest {
        val (_, hen, dana) = paired()
        hen.messaging.series.open("dana", adds = false, words = "")
        take(hen, "photo 1")
        val film = hold(hen)
        pass()
        assertEquals(1, dana.pictures("hen").single().media!!.items.size, "nothing to play yet")
        assertEquals(hen.pictures("dana").single().id, film.messageId)
        parts.take(3).forEach(film::add)
        pass(3)
        assertTrue(dana.pictures("hen").single().media!!.items.last().filmedNow)
        take(hen, "photo 2")
        assertEquals(3, dana.pictures("hen").single().media!!.items.size, "a photo taken meanwhile")
        // Who watches it is known, though the message holds more.
        val watch = assertNotNull(dana.messaging.films.watch(film.messageId, film.itemId))
        val following = dana.work.async { watch.follow() }
        pass(1)
        dana.work.launch { watch.shows(1_000, moving = true, paused = false) }
        pass(1)
        assertEquals(1, film.watching().size)
        film.end()
        pass(3)
        following.await()
        for (phone in listOf(hen, dana)) {
            val items = phone.pictures(if (phone === hen) "dana" else "hen").single().media!!.items
            assertEquals(listOf(MediaKind.IMAGE, MediaKind.VIDEO, MediaKind.IMAGE), items.map { it.kind }, phone.user)
            assertFalse(items[1].filmedNow)
            assertEquals(3_000, items[1].durationMs)
        }
        assertEquals(List(3) { PhotoStep.SENT }, hen.series!!.photos.map { it.step })

        // A second one in the same message, then taken back.
        val second = hold(hen)
        parts.take(3).forEach(second::add)
        pass(3)
        second.end()
        pass(3)
        assertEquals(4, dana.pictures("hen").single().media!!.items.size)
        hen.work.async { hen.messaging.films.original(film, "video film") }.also { pass() }.await()
        assertTrue(dana.pictures("hen").single().media!!.items[1].sha256.isNotEmpty())
        hen.work.launch { hen.messaging.series.takeBack("dana", second.itemId) }
        pass()
        assertEquals(3, dana.pictures("hen").single().media!!.items.size)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aFilmHeldFirstSendsTheMessageAndPhotosJoinIt() = runTest {
        val (_, hen, dana) = paired()
        hen.messaging.series.open("dana", adds = false, words = "Look")
        val film = hold(hen)
        pass(1)
        take(hen, "photo 1")
        assertTrue(dana.pictures("hen").isEmpty(), "waits for something to play")
        parts.take(2).forEach(film::add)
        pass(3)
        film.end()
        pass(3)
        val message = dana.pictures("hen").single()
        assertEquals("Look", message.media!!.caption)
        assertEquals(listOf(MediaKind.VIDEO, MediaKind.IMAGE), message.media!!.items.map { it.kind })
        assertFalse(message.filmedNow)
        assertTrue(hen.messaging.films.filming.value.isEmpty())
        hen.stop()
        dana.stop()
    }

    /** The app went away while the button was held, before anything of the film went: the photos stay without it. */
    @Test
    fun aFilmThatNeverWentLeavesThePhotos() = runTest {
        val (server, hen, dana) = paired()
        hen.messaging.series.open("dana", adds = false, words = "")
        take(hen, "photo 1")
        server.liveDown = true
        val film = hold(hen)
        parts.take(2).forEach(film::add)
        pass(3)
        assertEquals(2, hen.pictures("dana").single().media!!.items.size)
        hen.work.launch { film.end(); hen.messaging.films.stopLeft() }
        server.liveDown = false
        pass(5)
        assertEquals(dana.pictures("hen").single().media!!.items.map { it.id }.first(), hen.pictures("dana").single().media!!.items.first().id)
        assertFalse(hen.pictures("dana").single().filmedNow)
        assertEquals(MessageStatus.SENT, hen.pictures("dana").single().status.let { if (it == MessageStatus.DELIVERED || it == MessageStatus.READ) MessageStatus.SENT else it })
        hen.stop()
        dana.stop()
    }

    @Test
    fun onlyTheSendersPhotosJoin() = runTest {
        val (_, hen, dana) = paired()
        hen.messaging.series.open("dana", adds = false, words = "")
        take(hen, "photo 1")
        val message = dana.pictures("hen").single()
        // Dana's phone can't add to hen's message: it isn't hers there, nor here.
        assertNull(dana.work.async { dana.messaging.media.join(message.id, "photo x") }.also { pass() }.await())
        assertFalse(dana.messaging.media.takeJoined(message, message.media!!.items.single()), "the same one twice")
        hen.stop()
        dana.stop()
    }
}
