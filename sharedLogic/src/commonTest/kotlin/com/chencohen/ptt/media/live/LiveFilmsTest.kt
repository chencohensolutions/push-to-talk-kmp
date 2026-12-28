package com.chencohen.ptt.media.live

import com.chencohen.ptt.film.LiveMp4
import com.chencohen.ptt.media.MediaPhone
import com.chencohen.ptt.messaging.Contact
import com.chencohen.ptt.messaging.FakeServer
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.MessageNotifier
import com.chencohen.ptt.messaging.MessageStatus
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.messaging.WatchingContent
import com.chencohen.ptt.talk.NoticeRules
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
    fun theMessageGoesWithTheFilmAsItsCaption() = runTest {
        val (_, hen, dana) = paired()
        val film = hen.messaging.films.begin("dana", LiveFilms.Look(1080, 1920, true, 1_000_000, 120, null, " Noa is third \n"), header)
        parts.take(3).forEach(film::add)
        pass()
        for (phone in listOf(hen, dana)) {
            val message = assertNotNull(phone.store.message(film.messageId), phone.user)
            assertEquals("Noa is third", message.media?.caption)
            assertEquals("Noa is third", message.body, "what the chat's row, a notification and an older app show")
            assertNull(message.replyTo)
        }
        film.end()
        pass()
        val over = assertNotNull(dana.store.message(film.messageId))
        assertFalse(over.media!!.items.single().filmedNow)
        assertEquals("Noa is third", over.media!!.caption, "the film's end leaves its words")

        val silent = hen.messaging.films.begin("dana", look, header)
        parts.take(3).forEach(silent::add)
        pass()
        assertEquals("", dana.store.message(silent.messageId)?.media?.caption)
        assertEquals("🎬", dana.store.message(silent.messageId)?.body)
        silent.end()
        pass()
        hen.stop()
        dana.stop()
    }

    @Test
    fun aLiveFilmHasItsOwnNotificationUntilItEnds() = runTest {
        val (_, hen, dana) = paired()
        val told = mutableListOf<String>()
        dana.messaging.notifier = object : MessageNotifier {
            override fun incoming(contact: Contact, unread: List<TextMessage>) {
                told += "came: live ${NoticeRules.liveFilm(unread) != null}, listed ${NoticeRules.listed(unread).size}"
            }
            override fun read(user: String) {}
            override fun filmOver(contact: Contact?, group: Group?, unread: List<TextMessage>) {
                told += "over with ${contact?.user}: live ${NoticeRules.liveFilm(unread) != null}, listed ${NoticeRules.listed(unread).size}"
            }
        }
        val film = hen.messaging.films.begin("dana", look, header)
        parts.take(3).forEach(film::add)
        pass()
        assertEquals(listOf("came: live true, listed 0"), told)
        hen.work.async { hen.messaging.sendText("dana", "look") }.also { pass() }.await()
        assertEquals("came: live false, listed 1", told.last(), "a text while it is live is listed without it")
        film.end()
        pass()
        assertEquals(listOf("over with hen: live false, listed 2"), told.drop(2))

        // Its original being ready tells nothing more.
        hen.work.async { hen.messaging.films.original(film, "video film") }.also { pass() }.await()
        assertEquals(3, told.size)

        val second = hen.messaging.films.begin("dana", look, header)
        parts.take(3).forEach(second::add)
        pass()
        hen.work.async { hen.messaging.deleteMessage(second.messageId) }.also { pass() }.await()
        assertEquals(listOf("came: live true, listed 2", "over with hen: live false, listed 2"), told.drop(3), "deleted while live: gone, and not listed")
        hen.stop()
        dana.stop()
    }

    @Test
    fun whatAPushSaidWhileItIsLiveIsACommentOnIt() = runTest {
        val (_, hen, dana) = paired()
        val film = hen.messaging.films.begin("dana", look, header)
        parts.take(3).forEach(film::add)
        pass()
        dana.clock = look.startedAt + 3_000
        val said = dana.work.async { dana.messaging.sendVoiceText("hen", "wave to grandma", "clip", 900) }.also { pass() }.await()
        for (phone in listOf(hen, dana)) {
            val words = assertNotNull(phone.store.message(said.id), phone.user)
            assertEquals(com.chencohen.ptt.messaging.ReplyRef(film.messageId, film.itemId), words.replyTo)
            assertEquals("clip", words.voice?.clip)
        }
        film.end()
        pass()
        dana.clock = look.startedAt + 60_000
        val after = dana.work.async { dana.messaging.sendVoiceText("hen", "that was nice", "clip2", 900) }.also { pass() }.await()
        assertNull(assertNotNull(hen.store.message(after.id)).replyTo, "over: a message as any")
        hen.stop()
        dana.stop()
    }

    @Test
    fun whoFilmsSeesWhoWatchesAndHowFarBehind() = runTest {
        val (_, hen, dana) = paired()
        val film = hen.messaging.films.begin("dana", look, header)
        parts.forEach(film::add)
        pass()
        val watch = assertNotNull(dana.messaging.films.watch(film.messageId, film.itemId))
        assertEquals(emptyList(), film.watching())
        // 20 s into the film she is at its 17th.
        hen.clock = look.startedAt + 20_000
        watch.shows(17_000, moving = true, paused = false)
        pass(1)
        assertEquals(LiveViewer("dana", film.watching().single().name, 3_000, false), film.watching().single().copy(missing = null))
        // Both go on: still 3 s, with nothing more said.
        hen.clock += 8_000
        assertEquals(3_000, film.watching().single().behindMs)
        dana.clock += 8_000
        watch.shows(5_000, moving = false, paused = true)
        pass(1)
        assertEquals(23_000, film.watching().single().behindMs)
        assertTrue(film.watching().single().paused)
        watch.left()
        pass(1)
        assertEquals(emptyList(), film.watching())
        // Hiding being online hides this too.
        dana.settings.presenceVisible = false
        dana.clock += 8_000
        watch.shows(5_000, moving = true, paused = false)
        pass(1)
        assertEquals(emptyList(), film.watching())
        hen.stop()
        dana.stop()
    }

    @Test
    fun aViewerSaysOnlyWhatChanged() {
        var clock = 0L
        val said = ArrayList<WatchingContent>()
        val report = LiveReport("m", { clock }) { said += it }
        // Four times a second for 9 s of playing on: once.
        for (i in 0 until 36) { report.at(1_000 + clock, moving = true, paused = false); clock += 250 }
        assertEquals(1, said.size)
        report.at(40_000, moving = true, paused = false)
        assertEquals(40_000, said.last().atMs)
        clock += LiveReport.EVERY_MS
        report.at(50_000, moving = true, paused = false)
        assertEquals(3, said.size)
        report.gone()
        report.gone()
        assertEquals(4, said.size)
        assertTrue(said.last().gone)
    }

    @Test
    fun whatAViewerMissedIsWhatTheirPhoneDidntDownload() {
        val got = LiveGot()
        got.add(4, 1_000)
        got.add(5, 1_000)
        got.add(4, 1_000)
        assertEquals(2_000, got.bytes, "read twice, downloaded once")
        val said = ArrayList<WatchingContent>()
        LiveReport("m", { 0 }, { got.bytes }) { said += it }.at(8_000, moving = true, paused = false)
        val viewers = LiveViewers(0, { 10_000 }) { it }
        viewers.heard("dana", said.single(), there = 6_000)
        assertEquals(4_000, viewers.all().single().missing)
        viewers.heard("old", WatchingContent("m", 8_000, moving = true), there = 6_000)
        assertEquals(null, viewers.all().last().missing, "an app that doesn't say")
    }

    @Test
    fun aViewerNotHeardOfIsGone() {
        var clock = 100_000L
        val viewers = LiveViewers(100_000, { clock }) { it }
        clock += 10_000
        viewers.heard("dana", WatchingContent("m", 8_000, moving = true))
        clock += 20_000
        assertEquals(2_000, viewers.all().single().behindMs)
        clock += 6_000
        assertEquals(emptyList(), viewers.all())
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
