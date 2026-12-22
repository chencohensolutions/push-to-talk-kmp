package com.chencohen.ptt.media.live

import com.chencohen.ptt.film.LiveMp4
import com.chencohen.ptt.media.MediaPhone
import com.chencohen.ptt.messaging.FakeServer
import com.chencohen.ptt.messaging.MessageStatus
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Film live between two phones: the message, the film while it grows, its end, and a phone that went away in the middle. */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveFilmsTest {
    private val header = Random(3).nextBytes(900)
    private val parts = (0 until 6).map { LiveMp4.Fragment(it, it * 1_000L, 1_000L, Random(it).nextBytes(180_000)) }
    private val look = LiveFilms.Look(1080, 1920, true, 1_000_000, 120, null)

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

    /** Some seconds pass; never until idle, as a film being sent looks at its clock all the time. */
    private fun TestScope.pass(seconds: Int = 3) {
        advanceTimeBy(seconds * 1_000L)
        runCurrent()
    }

    private suspend fun TestScope.seen(phone: MediaPhone, film: LiveFilm): ByteArray {
        val watch = assertNotNull(phone.messaging.films.watch(film.messageId, film.itemId))
        val stream = watch.open(0)
        val got = phone.work.async {
            var all = ByteArray(0)
            while (true) all += stream.read() ?: break
            all
        }
        pass()
        return got.await()
    }

    @Test
    fun aFilmIsAMessageOnceItCanBePlayedAndAnOrdinaryVideoOnceItEnds() = runTest {
        val (server, hen, dana) = paired()
        val film = hen.messaging.films.begin("dana", look, header)
        pass()
        assertNotNull(hen.store.message(film.messageId), "in my chat at once")
        assertNull(dana.store.message(film.messageId), "nothing to play yet")

        parts.take(3).forEach(film::add)
        pass()
        val came = assertNotNull(dana.store.message(film.messageId)?.media?.items?.single())
        assertTrue(came.filmedNow)
        assertTrue(came.clip!!.growing)
        assertTrue(came.previews.isNotEmpty(), "its first picture stands for it")
        assertFalse(dana.work.async { dana.messaging.media.fetchClip(film.messageId, film.itemId) }.also { pass() }.await(), "a film still filmed isn't kept")
        val watch = assertNotNull(dana.messaging.films.watch(film.messageId, film.itemId))
        val following = dana.work.async { watch.follow() }
        pass(1)
        assertTrue(watch.timeline.value.lengthMs >= 2_000)
        assertFalse(watch.timeline.value.over)

        parts.drop(3).forEach(film::add)
        film.end()
        pass()
        following.await()
        assertTrue(watch.timeline.value.ended)
        assertEquals(6_000, watch.timeline.value.lengthMs)
        val whole = parts.fold(header) { all, p -> all + p.bytes }
        for (phone in listOf(hen, dana)) {
            val item = phone.store.message(film.messageId)!!.media!!.items.single()
            assertFalse(item.filmedNow, phone.user)
            assertEquals(6_000, item.durationMs)
            assertEquals(whole.size.toLong(), item.clip!!.size)
            assertFalse(item.clip!!.growing)
            assertContentEquals(whole, seen(phone, film))
        }
        assertTrue(hen.messaging.films.filming.value.isEmpty())

        // The original, found on the phone that filmed it, can be asked for.
        hen.work.async { hen.messaging.films.original(film, "video film") }.also { pass() }.await()
        val item = dana.store.message(film.messageId)!!.media!!.items.single()
        assertTrue(item.sha256.isNotEmpty() && item.size > 0)
        assertEquals(6_000, item.durationMs)
        assertFalse(server.files.isEmpty())
        hen.stop()
        dana.stop()
    }

    @Test
    fun aFilmBegunWithNoConnectionGoesWholeLater() = runTest {
        val (server, hen, dana) = paired()
        server.liveDown = true
        val film = hen.messaging.films.begin("dana", look, header)
        parts.forEach(film::add)
        film.end()
        pass(20)
        assertNull(dana.store.message(film.messageId))
        assertTrue(film.messageId in hen.messaging.mediaSends.value, "it goes on in the back")
        server.liveDown = false
        pass(20)
        val item = assertNotNull(dana.store.message(film.messageId)?.media?.items?.single())
        assertFalse(item.filmedNow)
        assertContentEquals(parts.fold(header) { all, p -> all + p.bytes }, seen(dana, film))
        assertTrue(hen.messaging.mediaSends.value.isEmpty())
        hen.stop()
        dana.stop()
    }

    @Test
    fun aFilmWhosePhoneWentAwayEndsWhereTheServerHasIt() = runTest {
        val (server, hen, dana) = paired()
        val film = hen.messaging.films.begin("dana", look, header)
        parts.take(4).forEach(film::add)
        pass()
        assertTrue(dana.store.message(film.messageId)!!.media!!.items.single().filmedNow)
        hen.stop()
        val again = MediaPhone(server, "hen", this, 1, screen = 1440, was = hen)
        again.controller.start()
        pass(10)
        val item = dana.store.message(film.messageId)!!.media!!.items.single()
        assertFalse(item.filmedNow)
        assertTrue(item.live!!.cut)
        val watch = assertNotNull(dana.messaging.films.watch(film.messageId, film.itemId))
        dana.work.async { watch.follow() }.also { pass() }.await()
        assertTrue(watch.timeline.value.cut)
        assertTrue(watch.timeline.value.lengthMs >= 3_000)
        assertTrue(seen(dana, film).size >= header.size + 2 * 180_000)
        again.stop()
        dana.stop()
    }

    @Test
    fun aDeletedFilmStopsGoing() = runTest {
        val (server, hen, dana) = paired()
        val film = hen.messaging.films.begin("dana", look, header)
        parts.take(3).forEach(film::add)
        pass()
        val clip = hen.store.message(film.messageId)!!.media!!.items.single().clip!!.blob
        assertTrue(clip in server.files)
        hen.work.async { hen.messaging.deleteMessage(film.messageId) }
        pass(30)
        parts.drop(3).forEach(film::add)
        pass(30)
        assertFalse(clip in server.files)
        assertTrue(hen.messaging.films.filming.value.isEmpty())
        assertEquals(null, dana.store.message(film.messageId)?.takeIf { !it.deleted && it.status != MessageStatus.FAILED })
        hen.stop()
        dana.stop()
    }
}
