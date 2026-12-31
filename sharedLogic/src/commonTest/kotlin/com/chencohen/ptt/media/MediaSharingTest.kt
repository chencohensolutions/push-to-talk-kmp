package com.chencohen.ptt.media

import com.chencohen.ptt.messaging.MediaPart
import com.chencohen.ptt.messaging.MediaRequestContent
import com.chencohen.ptt.messaging.Content
import com.chencohen.ptt.messaging.ContentCodec
import com.chencohen.ptt.messaging.HeldOriginal
import com.chencohen.ptt.crypto.DeviceAddress
import com.chencohen.ptt.discovery.KeptDiscovery
import com.chencohen.ptt.messaging.FakeCryptoEngine
import com.chencohen.ptt.messaging.FakeServer
import com.chencohen.ptt.messaging.MediaContent
import com.chencohen.ptt.messaging.MediaKind
import com.chencohen.ptt.messaging.MessageStatus
import com.chencohen.ptt.messaging.Messaging
import com.chencohen.ptt.messaging.MessagingController
import com.chencohen.ptt.messaging.MessagingStore
import com.chencohen.ptt.settings.EnrolledDevice
import com.chencohen.ptt.settings.KeyValueStore
import com.chencohen.ptt.settings.PttSettings
import com.chencohen.ptt.store.MemoryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class MediaPrefs : KeyValueStore {
    val values = mutableMapOf<String, String>()
    override fun getString(key: String) = values[key]
    override fun putString(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}

/** The bytes of the original at [source]: a few chunks, the last one short. */
private fun originalOf(source: String): ByteArray = ByteArray(3 * MediaCrypto.CHUNK + 1234) { (it * 31 + source.hashCode()).toByte() }

private fun sha256(bytes: ByteArray): ByteArray = okio.ByteString.of(*bytes).sha256().toByteArray()

/** A picture 4000 wide whose previews are bytes naming their width; its original is [originalOf] until changed. */
internal class FakePreparer : MediaPreparer {
    val asked = mutableListOf<List<Int>>()
    /** What is at each source now (gone: absent); starts as [originalOf]. */
    val files = mutableMapOf<String, ByteArray>()
    var opened = 0
    /** Reads no time or place (as an app before they were read right). */
    var untimed = false

    override suspend fun takenWhere(source: String): TakenWhere? =
        if (untimed || (files[source] ?: files["content://media/$source"]) == null) null
        else TakenWhere(takenAt = 1_790_000_000_000, hasPlace = true, latE7 = 320_000_000, lonE7 = 340_000_000)

    override suspend fun prepare(source: String, widths: (originalWidth: Int) -> List<Int>): PreparedItem? {
        if (source == "gone") return null
        val w = widths(4000).also { asked += it }
        val original = originalOf(source).also { files["content://media/$source"] = it }
        return PreparedItem(
            kind = if (source.startsWith("video")) MediaKind.VIDEO else MediaKind.IMAGE,
            mime = if (source.startsWith("video")) "video/mp4" else "image/jpeg", name = "$source.jpg", size = original.size.toLong(), width = 4000, height = 3000,
            sha256 = sha256(original),
            takenAt = if (untimed) 0 else 1_790_000_000_000, hasPlace = !untimed, latE7 = if (untimed) 0 else 320_000_000, lonE7 = if (untimed) 0 else 340_000_000,
            previews = w.map { PreparedPreview(it, PreviewSpec.heightAt(4000, 3000, it), "preview $source $it".encodeToByteArray()) },
            source = "content://media/$source",
        )
    }

    override suspend fun crop(source: String, crop: com.chencohen.ptt.messaging.CropContent, widths: (croppedWidth: Int) -> List<Int>): PreparedCrop? {
        if ((files[source] ?: files["content://media/$source"]) == null) return null
        val height = 3000 * crop.kept / com.chencohen.ptt.messaging.CropContent.WHOLE
        return PreparedCrop(widths(4000).map { PreparedPreview(it, PreviewSpec.heightAt(4000, height, it), "crop $source ${crop.top} ${crop.bottom} $it".encodeToByteArray()) })
    }

    override suspend fun still(film: ByteArray, widths: (originalWidth: Int) -> List<Int>): List<PreparedPreview> =
        widths(1080).map { PreparedPreview(it, it * 16 / 9, "still of ${film.size} at $it".encodeToByteArray()) }

    /** Clips made, and a gate a test can hold them at. */
    var clips = 0
    var clipGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    /** Clips being made at once now, and the most there ever were. */
    var making = 0
    var mostAtOnce = 0

    /** The clip's bytes for a source (a test sets a long one); "clip <name>" when unset. */
    var clipBytes: ((String) -> ByteArray)? = null

    /** Clips disposed of once sealed. */
    var disposed = 0

    override suspend fun clip(source: String, width: Int, height: Int, durationMs: Long, progress: (Float) -> Unit): PreparedClip? {
        making++
        mostAtOnce = maxOf(mostAtOnce, making)
        progress(0.5f)
        try {
            clipGate?.await()
        } finally {
            making--
        }
        clips++
        val name = source.removePrefix("content://media/")
        val bytes = clipBytes?.invoke(name) ?: "clip $name".encodeToByteArray()
        return PreparedClip(1440, 1080, bytes.size.toLong(), "video/mp4", open = {
            object : OriginalReader {
                var at = 0
                override val size: Long = bytes.size.toLong()
                override suspend fun read(max: Int): ByteArray? {
                    if (at >= bytes.size) return null
                    val n = minOf(max, 7000, bytes.size - at)
                    return bytes.copyOfRange(at, at + n).also { at += n }
                }
                override fun sha256(): ByteArray = ByteArray(0)
                override fun close() = Unit
            }
        }, dispose = { disposed++ })
    }

    /** Whether this phone packs JPEGs ([PackedOriginal]), and whether what it packs comes back wrong. */
    var packs = false
    var packsBadly = false
    var packed = 0

    override suspend fun pack(jpeg: ByteArray): ByteArray? {
        if (!packs) return null
        packed++
        return jpeg.copyOf(jpeg.size * 4 / 5).also { it[0] = 1; packedOnes[it.size to sha256(it).toList()] = jpeg.copyOf() }
    }

    override suspend fun unpack(packed: ByteArray): ByteArray? =
        packedOnes[packed.size to sha256(packed).toList()]?.copyOf()?.also { if (packsBadly) it[5]++ }

    companion object {
        /** What every phone of a test packed, by the packed file. */
        private val packedOnes = mutableMapOf<Pair<Int, List<Byte>>, ByteArray>()
    }

    override suspend fun sizeOf(source: String): Long = (files[source] ?: files["content://media/$source"])?.size?.toLong() ?: -1

    /** Sources named copy… are the phone's temporary copies (SharedSources); the ones deleted. */
    val dropped = mutableListOf<String>()

    override fun temporaryCopy(source: String): Boolean = source.startsWith("content://media/copy")

    override fun dropCopy(source: String) {
        dropped += source
        files.remove(source)
    }

    override suspend fun open(source: String): OriginalReader? {
        val bytes = files[source] ?: files["content://media/$source"] ?: return null
        opened++
        return object : OriginalReader {
            var at = 0
            override val size: Long = bytes.size.toLong()
            override suspend fun read(max: Int): ByteArray? {
                if (at >= bytes.size) return null
                // In odd pieces, as a file system may give them.
                val n = minOf(max, 7000, bytes.size - at)
                return bytes.copyOfRange(at, at + n).also { at += n }
            }
            override fun sha256(): ByteArray = sha256(bytes.copyOfRange(0, at))
            override fun close() = Unit
        }
    }
}

/**
 * A phone in these tests. [was]: the same phone's app started again (killed, then opened): its settings, store, keys
 * and files are the ones it kept, its app (Messaging) a new one.
 */
internal class MediaPhone(val server: FakeServer, val user: String, scope: TestScope, seed: Int, screen: Int, was: MediaPhone? = null) {
    /** The phone's clock (ms since 1970): still unless a test moves it. */
    var clock: Long = was?.clock ?: 1_000_000L
    val settings: PttSettings = was?.settings ?: PttSettings(MediaPrefs()).apply {
        serverUrl = "https://203.0.113.7:56400/query"
        identityAlias = "ptt-device-$user-1"
        serverDiscovery = KeptDiscovery(fingerprint = "ab".repeat(32), id = "ID")
        device = EnrolledDevice(user, 1, "Pixel")
        // Live typing is on by default (2026-12-04): off here, as the tests that use it turn it on.
        liveTyping = false
        // A requested original goes at once here, as before 2026-12-06; the tests of waiting choose the default.
        requestedOriginals = RequestedOriginals.AT_ONCE
        // Pictures' originals go up at once by default (2026-12-11): off here, so the tests of asking still ask.
        uploadPictures = false
    }
    val address = DeviceAddress(user, 1)
    private val job = SupervisorJob()
    val work = CoroutineScope(scope.coroutineContext + job)
    val files: MemoryMediaFiles = was?.files ?: MemoryMediaFiles()
    val store: MessagingStore = was?.store ?: MessagingStore(MemoryStore())
    val engine: FakeCryptoEngine = was?.engine ?: FakeCryptoEngine(Random(seed))
    val messaging = Messaging(
        settings, engine, store, server.api(address), server.connector(address), work,
        now = { clock }, random = Random(seed + (if (was != null) 100 else 0)), blobApi = server.blobs(address), mediaFiles = files,
    ).also {
        it.screenWidthPx = screen
        it.screenHeightPx = screen * 2
        it.appVersion = "1.4.32"
        it.media.preparer = FakePreparer()
    }
    val dispatcher = StandardTestDispatcher(scope.testScheduler)
    val controller = MessagingController(messaging, dispatcher, main = dispatcher)
    val state get() = messaging.state.value

    fun stop() {
        controller.close()
        job.cancel()
    }
}

/** Video [itemId]'s clip as [phone] plays it: kept there first, then read a chunk at a time ([MediaSharing.streamClip]). */
private suspend fun TestScope.clipOf(phone: MediaPhone, messageId: String, itemId: String): ByteArray? {
    val kept = phone.work.async { phone.messaging.media.fetchClip(messageId, itemId) }.also { advanceUntilIdle() }.await()
    if (!kept) return null
    val stream = phone.messaging.media.streamClip(messageId, itemId, 0) ?: return null
    val got = phone.work.async {
        var out = ByteArray(0)
        while (true) out += stream.read() ?: break
        out
    }
    advanceUntilIdle()
    return got.await().also { stream.close() }
}

class MediaSharingTest {
    @Test
    fun aClipOfManyChunksIsSealedKeptAndFetchedInPieces() = runTest {
        val (server, hen, dana) = paired()
        val preparer = hen.messaging.media.preparer as FakePreparer
        // Longer than a chunk many times over, and not a whole number of them (2026-12-11, hen: clips of any length).
        val long = ByteArray(5 * MediaCrypto.CHUNK + 1234) { (it * 31 + 7).toByte() }
        preparer.clipBytes = { long }
        val sent = hen.work.async { hen.messaging.shareMedia("dana", listOf("video1"), "") }
        advanceUntilIdle()
        val message = sent.await().single()
        val item = message.media!!.items.single()
        val clip = assertNotNull(hen.store.message(message.id)?.media?.items?.single()?.clip)
        assertEquals(long.size.toLong(), clip.size)
        assertEquals(MediaCrypto.sealedSize(long.size.toLong()), hen.files.sizeOf(clip.blob), "kept sealed on hen's phone")
        assertContentEquals(hen.files.read(clip.blob), server.files[clip.blob], "and uploaded as kept")
        assertEquals(1, preparer.disposed, "the made file is let go once sealed")
        dana.messaging.media.clear(sent = false)
        assertContentEquals(long, clipOf(dana, message.id, item.id))
        assertEquals(MediaCrypto.sealedSize(long.size.toLong()), dana.files.sizeOf(clip.blob), "kept sealed on dana's phone")
        hen.stop()
        dana.stop()
    }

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

    /**
     * Many pictures shared at once are got ready one at a time, in their order, and the chat is told which are ready
     * as they come (2026-12-11, hen: they took long to show "without any indication of what happens").
     */
    @Test
    fun aDraftOfManyTellsHowManyAreReadyAndKeepsTheirOrder() = runTest {
        val (_, hen, dana) = paired()
        val sources = (1..7).map { "p$it" } + "gone"
        val told = mutableListOf<Int>()
        val drafts = hen.work.async { hen.messaging.draftMedia("dana", sources) { told += it } }
        advanceUntilIdle()
        val items = drafts.await().flatMap { it.media!!.items }
        assertEquals((1..7).map { "p$it.jpg" }, items.map { it.name }, "in the order shared; the unreadable one left out")
        assertEquals((0..7).toSet(), told.toSet(), "each one told as it is ready, the unreadable one too")
        assertEquals(8, told.size)
        hen.stop()
        dana.stop()
    }

    @Test
    fun picturesGoWithAPreviewForEachScreenAndOpenOnTheOtherPhone() = runTest {
        val (server, hen, dana) = paired()
        // Each phone told the other its screen when it connected (About).
        hen.messaging.shareAbout()
        dana.messaging.shareAbout()
        advanceUntilIdle()
        assertEquals(1080, hen.settings.contactScreens["dana"])

        val sent = hen.work.async { hen.messaging.shareMedia("dana", listOf("a", "gone", "b"), "the sea") }
        advanceUntilIdle()
        val message = sent.await().single()
        assertEquals(MessageStatus.DELIVERED, hen.store.message(message.id)?.status, "dana's phone has it")
        assertEquals(listOf(listOf(1080, 1440), listOf(1080, 1440)), (hen.messaging.media.preparer as FakePreparer).asked, "dana's and hen's widths")
        assertEquals("the sea", message.body)
        assertEquals("content://media/a", hen.store.mediaSource(message.id, message.media!!.items[0].id), "the original stays where it is")

        // On the server: only sealed previews, never the picture's bytes or the original.
        val previews = message.media!!.items.flatMap { it.previews }
        assertEquals(4, previews.size)
        for (p in previews) {
            val kept = assertNotNull(server.files[p.blob])
            assertEquals(MediaCrypto.sealedSize(p.size), kept.size.toLong())
            assertTrue("preview".encodeToByteArray().let { needle -> kept.toList().windowed(needle.size).none { it == needle.toList() } })
        }

        // Dana's phone has the message, and shows the 1080 preview, fetched once and kept.
        val got = assertNotNull(dana.store.message(message.id))
        assertEquals(2, got.media?.items?.size)
        assertEquals("the sea", got.media?.caption)
        val item = got.media!!.items[0]
        assertEquals(true, item.hasPlace)
        assertEquals(1, item.originDevice)
        val picture = dana.work.async { dana.messaging.media.preview(message.id, item.id) }
        advanceUntilIdle()
        assertContentEquals("preview a 1080".encodeToByteArray(), picture.await())
        assertTrue(dana.messaging.media.hasPreview(message.id, item.id))

        // Dana clears the cache: it comes again, quietly. Hen's phone shows its own 1440 one from what it kept.
        dana.messaging.media.clear(sent = false)
        val again = dana.work.async { dana.messaging.media.preview(message.id, item.id) }
        advanceUntilIdle()
        assertContentEquals("preview a 1080".encodeToByteArray(), again.await())
        server.files.clear()
        val own = hen.work.async { hen.messaging.media.preview(message.id, item.id) }
        advanceUntilIdle()
        assertContentEquals("preview a 1440".encodeToByteArray(), own.await())
        hen.stop()
        dana.stop()
    }

    @Test
    fun aVideosClipIsMadeWhileTheCaptionIsWrittenAndSendWaitsForIt() = runTest {
        val (server, hen, dana) = paired()
        val preparer = hen.messaging.media.preparer as FakePreparer
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        preparer.clipGate = gate
        val draft = hen.work.async { hen.messaging.draftMedia("dana", listOf("video1")) }
        advanceUntilIdle()
        val drafts = draft.await()
        val item = drafts.single().media!!.items.single()
        assertNull(item.clip, "the draft shows before its clip is made")
        assertEquals(0.5f, hen.messaging.media.encoding.value[item.id], "and says how far the clip got")
        assertTrue(item.previews.all { it.blob in server.files }, "its first frame went up meanwhile")

        // Send before it is ready: the message waits for it, and goes with it.
        val sent = hen.work.async { hen.messaging.sendDraft(drafts, "") }
        advanceUntilIdle()
        assertNull(dana.store.message(drafts.single().id), "not yet")
        gate.complete(Unit)
        advanceUntilIdle()
        val message = sent.await().single()
        assertTrue(hen.messaging.media.encoding.value.isEmpty())
        val clip = assertNotNull(dana.store.message(message.id)?.media?.items?.single()?.clip)
        assertTrue(clip.blob in server.files)
        assertContentEquals("clip video1".encodeToByteArray(), clipOf(dana, message.id, item.id))
        assertEquals(1, preparer.clips)
    }

    @Test
    fun stoppingASendWhileItsClipIsMadeFailsItAndRetryMakesTheClip() = runTest {
        val (server, hen, dana) = paired()
        val preparer = hen.messaging.media.preparer as FakePreparer
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        preparer.clipGate = gate
        val drafts = hen.work.async { hen.messaging.draftMedia("dana", listOf("video1")) }.also { advanceUntilIdle() }.await()
        val id = drafts.single().id
        val item = drafts.single().media!!.items.single()

        // Sent while its clip is made: it waits, and the notification shows it encoding.
        val sent = hen.work.async { hen.messaging.sendDraft(drafts, "") }
        advanceUntilIdle()
        assertEquals(setOf(id), hen.messaging.mediaSends.value)
        val send = assertNotNull(MediaSend.of(listOf(hen.store.message(id)!!), hen.messaging.media.encoding.value, hen.messaging.media.uploads.value))
        assertEquals(MediaSend.Step.ENCODING, send.step)
        assertEquals(0.5f, send.done)
        assertEquals(1, send.videos)

        // Stop: the clip stops, nothing goes, and the message fails (Retry).
        hen.messaging.stopMediaSends()
        advanceUntilIdle()
        assertEquals(MessageStatus.FAILED, sent.await().single().status)
        assertTrue(hen.messaging.mediaSends.value.isEmpty())
        assertTrue(hen.messaging.media.encoding.value.isEmpty())
        assertNull(dana.store.message(id))
        assertEquals(0, preparer.clips)

        // Retry makes the clip and sends it with the message.
        gate.complete(Unit)
        hen.work.async { hen.messaging.retry(id) }.also { advanceUntilIdle() }.await()
        assertTrue(hen.store.message(id)!!.status.ordinal >= MessageStatus.SENT.ordinal, "it went")
        val clip = assertNotNull(dana.store.message(id)?.media?.items?.single()?.clip)
        assertTrue(clip.blob in server.files)
        assertEquals(1, preparer.clips)
        assertEquals(item.id, dana.store.message(id)!!.media!!.items.single().id)
    }

    @Test
    fun videosAreMadeIntoClipsOneAtATime() = runTest {
        val (_, hen, dana) = paired()
        val preparer = hen.messaging.media.preparer as FakePreparer
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        preparer.clipGate = gate
        val first = hen.work.async { hen.messaging.draftMedia("dana", listOf("video1", "video2")) }.also { advanceUntilIdle() }.await()
        val second = hen.work.async { hen.messaging.draftMedia("dana", listOf("video3")) }.also { advanceUntilIdle() }.await()
        val sent = hen.work.async { hen.messaging.sendDraft(first, "") + hen.messaging.sendDraft(second, "") }
        advanceUntilIdle()
        assertEquals(1, preparer.making, "one is made, the others wait their turn")
        assertEquals(3, hen.messaging.media.encoding.value.size, "all three show, the waiting ones at 0")
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, preparer.mostAtOnce)
        assertEquals(3, preparer.clips)
        for (m in sent.await()) assertTrue(dana.store.message(m.id)!!.media!!.items.all { it.clip != null })
    }

    @Test
    fun wordsAboveEachPictureOrVideoCanBeSetAfterSending() = runTest {
        val (_, hen, dana) = paired()
        val sent = hen.work.async { hen.messaging.shareMedia("dana", listOf("a", "video1"), "") }
        advanceUntilIdle()
        val message = sent.await().single()
        val (picture, video) = message.media!!.items
        assertTrue(hen.work.async { hen.messaging.setMediaText(message.id, video.id, "  the waves ") }.also { advanceUntilIdle() }.await())
        assertTrue(hen.work.async { hen.messaging.setMediaText(message.id, picture.id, "the sea") }.also { advanceUntilIdle() }.await())
        assertEquals(listOf("the sea", "the waves"), dana.store.message(message.id)!!.media!!.items.map { it.text })
        assertEquals(listOf("the sea", "the waves"), hen.store.message(message.id)!!.media!!.items.map { it.text })
        // Taken off again.
        hen.work.async { hen.messaging.setMediaText(message.id, picture.id, "") }.also { advanceUntilIdle() }.await()
        assertEquals("", dana.store.message(message.id)!!.media!!.items.first().text)
        // Not on someone else's message.
        assertFalse(dana.work.async { dana.messaging.setMediaText(message.id, picture.id, "mine") }.also { advanceUntilIdle() }.await())
    }

    @Test
    fun aDraftUploadsWhileWrittenAndGoesOnSend() = runTest {
        val (server, hen, dana) = paired()
        val draft = hen.work.async { hen.messaging.draftMedia("dana", listOf("a", "b")) }
        advanceUntilIdle()
        val drafts = draft.await()
        assertEquals(1, drafts.size)
        assertNull(hen.store.message(drafts[0].id), "a draft isn't a message yet")
        val previews = drafts[0].media!!.items.flatMap { it.previews }.map { it.blob }
        assertTrue(previews.all { it in server.files }, "its previews go up while the caption is written")
        val unread = dana.store.message(drafts[0].id)
        assertNull(unread, "but nothing reaches Dana before Send")
        val sent = hen.work.async { hen.messaging.sendDraft(drafts, " the sea ") }
        advanceUntilIdle()
        val message = sent.await().single()
        assertEquals("the sea", message.media?.caption)
        assertEquals("the sea", dana.store.message(message.id)?.media?.caption)
        assertTrue(hen.messaging.media.uploads.value.isEmpty())

        // A dropped draft leaves nothing behind.
        val other = hen.work.async { hen.messaging.draftMedia("dana", listOf("c")) }
        advanceUntilIdle()
        val dropped = other.await()
        val blob = dropped[0].media!!.items[0].previews[0].blob
        assertNotNull(hen.files.read(blob))
        assertTrue(blob in server.files)
        hen.messaging.media.drop(dropped)
        advanceUntilIdle()
        assertNull(hen.files.read(blob))
        assertTrue(blob !in server.files, "a dropped draft's previews are deleted from the server")
        hen.stop()
        dana.stop()
    }

    @Test
    fun picturesSentFirstComeQuietlyAndTheCaptionNotifies() = runTest {
        val (_, hen, dana) = paired()
        val notified = mutableListOf<String>()
        dana.messaging.notifier = object : com.chencohen.ptt.messaging.MessageNotifier {
            override fun incoming(contact: com.chencohen.ptt.messaging.Contact, unread: List<com.chencohen.ptt.messaging.TextMessage>) {
                notified += unread.joinToString("|") { it.body }
            }

            override fun read(user: String) {}
        }
        val draft = hen.work.async { hen.messaging.draftMedia("dana", listOf("a")) }
        advanceUntilIdle()
        val first = hen.messaging.sendPicturesFirst(draft.await()).single()
        advanceUntilIdle()
        val got = dana.store.message(first.id)
        assertNotNull(got, "the pictures are there")
        assertEquals(true, got.media?.quiet)
        assertTrue(notified.isEmpty(), "but no notification yet")

        val sent = hen.work.async { hen.messaging.commitCaption(first.id, " the sea ") }
        advanceUntilIdle()
        assertTrue(sent.await())
        assertEquals("the sea", dana.store.message(first.id)?.media?.caption)
        assertEquals(false, dana.store.message(first.id)?.media?.quiet)
        assertEquals(listOf("the sea"), notified, "the caption notifies")
        assertEquals(false, hen.store.message(first.id)?.media?.quiet)
        hen.stop()
        dana.stop()
    }

    private fun MediaPhone.notified(): MutableList<String> {
        val notified = mutableListOf<String>()
        messaging.notifier = object : com.chencohen.ptt.messaging.MessageNotifier {
            override fun incoming(contact: com.chencohen.ptt.messaging.Contact, unread: List<com.chencohen.ptt.messaging.TextMessage>) {
                notified += unread.joinToString("|") { it.body }
            }

            override fun read(user: String) {}
        }
        return notified
    }

    private suspend fun TestScope.picturesFirst(hen: MediaPhone): com.chencohen.ptt.messaging.TextMessage {
        val draft = hen.work.async { hen.messaging.draftMedia("dana", listOf("a")) }
        advanceUntilIdle()
        val first = hen.messaging.sendPicturesFirst(draft.await()).single()
        advanceUntilIdle()
        return first
    }

    @Test
    fun anEmptyCaptionBoxSendsThePicturesAloneWhenTheAppGoesToTheBack() = runTest {
        // hen's S25 (2026-11-30): Sharon's phone never ended her caption box, and it said "writing…" for hours.
        val (_, hen, dana) = paired()
        val notified = dana.notified()
        val first = picturesFirst(hen)
        assertEquals(true, hen.store.message(first.id)?.captionHere, "the box is this phone's")
        assertEquals(true, dana.store.message(first.id)?.media?.quiet)
        hen.messaging.stop()
        advanceUntilIdle()
        assertEquals(false, hen.store.message(first.id)?.media?.quiet, "the pictures went alone")
        assertEquals(false, hen.store.message(first.id)?.captionHere)
        assertEquals(false, dana.store.message(first.id)?.media?.quiet, "and came as a message")
        assertEquals("", dana.store.message(first.id)?.media?.caption)
        assertEquals(1, notified.size, "which notifies them")
        hen.stop()
        dana.stop()
    }

    @Test
    fun aCaptionBoxWithWordsInItWaitsForItsWriter() = runTest {
        val (_, hen, dana) = paired()
        val first = picturesFirst(hen)
        hen.messaging.editLive(first.id, "the s", 5, 5)
        runCurrent()
        hen.messaging.stop()
        runCurrent()
        val open = hen.store.message(first.id)?.media?.quiet
        // (Her live edit goes on until the caption is committed below.)
        if (open != true) { hen.stop(); dana.stop() }
        assertEquals(true, open, "words in the box: it stays open")
        // Sent while the connection is closed: here at once, and to the chat as soon as it is open again.
        val sent = hen.work.async { hen.messaging.commitCaption(first.id, "the sea") }
        advanceUntilIdle()
        assertFalse(sent.await())
        assertEquals(true, hen.store.message(first.id)?.captionHere, "still to go")
        assertEquals(true, dana.store.message(first.id)?.media?.quiet)
        hen.controller.start()
        advanceUntilIdle()
        assertEquals("the sea", dana.store.message(first.id)?.media?.caption)
        assertEquals(false, dana.store.message(first.id)?.media?.quiet)
        assertEquals(false, hen.store.message(first.id)?.captionHere)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aCaptionBoxTheAppWasKilledWithGoesOnTheNextStart() = runTest {
        val (server, hen, dana) = paired()
        val notified = dana.notified()
        val first = picturesFirst(hen)
        // Killed with the box open: nothing more of it.
        hen.stop()
        advanceUntilIdle()
        assertEquals(true, dana.store.message(first.id)?.media?.quiet)
        val again = MediaPhone(server, "hen", this, 1, screen = 1440, was = hen)
        again.controller.start()
        advanceUntilIdle()
        assertEquals(false, again.store.message(first.id)?.media?.quiet, "committed alone on start")
        assertEquals(false, again.store.message(first.id)?.captionHere)
        assertEquals(false, dana.store.message(first.id)?.media?.quiet)
        assertEquals(1, notified.size)
        again.stop()
        dana.stop()
    }

    @Test
    fun theirCaptionsWordsAndTimeAreKeptSoItClosesAfterARestart() = runTest {
        val (server, hen, dana) = paired()
        val first = picturesFirst(hen)
        // Live typing on: her letters go with her live edit.
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(liveTyping = true, liveTypingFor = mapOf("dana" to true)))
        dana.clock = 1_030_000
        hen.messaging.editLive(first.id, "the sea", 7, 7)
        runCurrent()
        // Her live edits stop (as her phone did): what Dana's phone kept stays.
        hen.stop()
        runCurrent()
        val kept = try {
            assertNotNull(dana.store.message(first.id))
        } finally {
            dana.stop()
        }
        assertEquals(true, kept.media?.quiet)
        assertEquals("the sea", kept.media?.caption, "their words so far are kept")
        assertEquals(1_030_000L, kept.captionAt)
        assertEquals(1_150_000L, MediaSharing.captionClosesAt(kept, null))
        // Dana's app starts again: the box closes from the kept time, with her words.
        val danaAgain = MediaPhone(server, "dana", this, 2, screen = 1080, was = dana)
        val message = try {
            assertNotNull(danaAgain.store.message(first.id))
        } finally {
            danaAgain.stop()
        }
        assertEquals(true, MediaSharing.shownAt(message, null, 1_149_999).media?.quiet, "open until two minutes after her last word")
        val shown = MediaSharing.shownAt(message, null, 1_150_000)
        assertEquals(false, shown.media?.quiet)
        assertEquals("the sea", shown.body)
    }

    @Test
    fun wordsAboveAPictureGoWithIt() = runTest {
        val (_, hen, dana) = paired()
        val draft = hen.work.async { hen.messaging.draftMedia("dana", listOf("a")) }
        advanceUntilIdle()
        val drafts = draft.await()
        val item = drafts.single().media!!.items.single()
        val sent = hen.work.async { hen.messaging.sendDraft(drafts, "the end", texts = mapOf(item.id to " first the sea ")) }
        advanceUntilIdle()
        val message = sent.await().single()
        assertEquals("first the sea", dana.store.message(message.id)?.media?.items?.single()?.text)
        assertEquals("the end", dana.store.message(message.id)?.media?.caption)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aDraftsPictureIsCroppedBeforeItGoes() = runTest {
        val (server, hen, dana) = paired()
        val draft = hen.work.async { hen.messaging.draftMedia("dana", listOf("a", "b")) }
        advanceUntilIdle()
        val drafts = draft.await()
        val item = drafts.single().media!!.items[0]
        val old = item.previews.map { it.blob }
        val crop = com.chencohen.ptt.messaging.CropContent(top = 2_000, bottom = 3_000, focusX = 6_200, focusY = 4_000, hasFocus = true)
        val cropped = hen.work.async { hen.messaging.recrop(drafts[0].id, item.id, crop) }
        advanceUntilIdle()
        val now = assertNotNull(cropped.await())
        assertEquals(crop, now.crop)
        assertEquals(1500, now.shownHeight, "the chat shows half its height")
        assertTrue(now.previews.none { it.blob in old }, "new previews")
        assertTrue(now.previews.all { it.blob in server.files }, "and they go up")
        assertTrue(old.none { it in server.files } && old.all { hen.files.read(it) == null }, "the old ones are gone")
        // Sent from the list the screen held, made before the crop.
        val sent = hen.work.async { hen.messaging.sendDraft(drafts, "") }
        advanceUntilIdle()
        val message = sent.await().single()
        val there = dana.store.message(message.id)!!.media!!.items[0]
        assertEquals(crop, there.crop)
        assertEquals(now.previews.map { it.blob }, there.previews.map { it.blob })
        assertEquals(3000, there.height, "the original's size stays")
        assertNull(dana.store.message(message.id)!!.media!!.items[1].crop, "the other one is whole")
        val bytes = dana.work.async { dana.messaging.media.preview(message.id, there.id) }
        advanceUntilIdle()
        assertTrue(bytes.await()!!.decodeToString().startsWith("crop "), "their preview is the cropped one")
        hen.stop()
        dana.stop()
    }

    @Test
    fun aSentPicturesCompositionChangesQuietlyOnTheirPhone() = runTest {
        val (server, hen, dana) = paired()
        val sent = hen.work.async { hen.messaging.shareMedia("dana", listOf("a"), "the sea") }
        advanceUntilIdle()
        val message = sent.await().single()
        val item = message.media!!.items.single()
        val shown = dana.work.async { dana.messaging.media.preview(message.id, item.id) }
        advanceUntilIdle()
        assertNotNull(shown.await())
        val old = item.previews.map { it.blob }
        val crop = com.chencohen.ptt.messaging.CropContent(top = 1_000)
        val cropped = hen.work.async { hen.messaging.recrop(message.id, item.id, crop) }
        advanceUntilIdle()
        val now = assertNotNull(cropped.await())
        val there = dana.store.message(message.id)!!.media!!.items.single()
        assertEquals(crop, there.crop)
        assertEquals(now.previews.map { it.blob }, there.previews.map { it.blob })
        assertTrue(old.none { dana.files.read(it) != null }, "the old previews are gone from their phone")
        assertTrue(old.none { it in server.files }, "and from the server")
        assertEquals("the sea", dana.store.message(message.id)?.media?.caption)
        val bytes = dana.work.async { dana.messaging.media.preview(message.id, item.id) }
        advanceUntilIdle()
        assertTrue(bytes.await()!!.decodeToString().startsWith("crop "))

        // Only the sender can (takeEdit checks the author), and an edit never changes the item's key.
        val forged = there.copy(key = ByteArray(32) { 7 }, crop = com.chencohen.ptt.messaging.CropContent(top = 5_000))
        val theirs = dana.store.message(message.id)!!
        dana.messaging.media.takeRecrop(theirs, forged)
        assertContentEquals(item.key, dana.store.message(message.id)!!.media!!.items.single().key, "the item's key stays")

        // Back to the whole picture.
        val whole = hen.work.async { hen.messaging.recrop(message.id, item.id, null) }
        advanceUntilIdle()
        assertNull(assertNotNull(whole.await()).crop)
        assertNull(dana.store.message(message.id)!!.media!!.items.single().crop)
        hen.stop()
        dana.stop()
    }

    @Test
    fun anyoneInTheChatCropsAPictureAndTheSendersPhoneDrawsIt() = runTest {
        val (_, hen, dana) = paired()
        val sent = hen.work.async { hen.messaging.shareMedia("dana", listOf("a"), "") }
        advanceUntilIdle()
        val message = sent.await().single()
        val item = message.media!!.items.single()
        dana.work.async { dana.messaging.media.preview(message.id, item.id) }.also { advanceUntilIdle() }.await()

        // Dana asks; Hen's phone, which shared it, makes the previews and tells the chat.
        val crop = com.chencohen.ptt.messaging.CropContent(top = 2_000)
        val asked = dana.work.async { dana.messaging.recrop(message.id, item.id, crop) }
        advanceUntilIdle()
        assertEquals(crop, assertNotNull(asked.await()).crop)
        val mine = hen.store.message(message.id)!!.media!!.items.single()
        assertEquals(crop, mine.crop)
        assertNull(mine.previewCrop)
        assertTrue(mine.previews.map { it.blob } != item.previews.map { it.blob }, "new previews")
        val theirs = dana.store.message(message.id)!!.media!!.items.single()
        assertEquals(crop, theirs.crop)
        assertNull(theirs.previewCrop, "the previews are the new crop's")
        assertEquals(mine.previews.map { it.blob }, theirs.previews.map { it.blob })
        assertContentEquals(item.key, theirs.key)
        val bytes = dana.work.async { dana.messaging.media.preview(message.id, item.id) }
        advanceUntilIdle()
        assertTrue(bytes.await()!!.decodeToString().startsWith("crop "))

        // An older ask than the last one taken changes nothing.
        dana.messaging.takeEdit("dana", null, mine = false, com.chencohen.ptt.messaging.EditContent(message.id, cropAsk = com.chencohen.ptt.messaging.CropAskContent(item.id, null, 1)))
        assertEquals(crop, dana.store.message(message.id)!!.media!!.items.single().crop)
        hen.messaging.takeEdit("dana", null, mine = false, com.chencohen.ptt.messaging.EditContent(message.id, cropAsk = com.chencohen.ptt.messaging.CropAskContent(item.id, null, 1)))
        advanceUntilIdle()
        assertEquals(crop, hen.store.message(message.id)!!.media!!.items.single().crop)

        // While the sender's phone hasn't drawn it, the asker shows the new crop cut from the previews it has.
        val later = com.chencohen.ptt.messaging.CropContent(top = 3_000, bottom = 1_000)
        hen.stop()
        val again = dana.work.async { dana.messaging.recrop(message.id, item.id, later) }
        advanceUntilIdle()
        assertNotNull(again.await())
        val waiting = dana.store.message(message.id)!!.media!!.items.single()
        assertEquals(later, waiting.crop)
        assertEquals(crop, waiting.previewCrop)
        assertEquals(crop, waiting.drawnCrop)
        dana.stop()
    }

    @Test
    fun whenAndWhereAPictureWasTakenStayThroughCropsBeforeAndAfterItGoes() = runTest {
        val (_, hen, dana) = paired()
        val draft = hen.work.async { hen.messaging.draftMedia("dana", listOf("a")) }
        advanceUntilIdle()
        val drafts = draft.await()
        val item = drafts.single().media!!.items.single()
        assertTrue(item.takenAt > 0 && item.hasPlace, "the draft has them")
        for (crop in listOf(com.chencohen.ptt.messaging.CropContent(top = 389, bottom = 4_361), com.chencohen.ptt.messaging.CropContent(top = 739, bottom = 618))) {
            hen.work.async { hen.messaging.recrop(drafts[0].id, item.id, crop) }.also { advanceUntilIdle() }.await()
        }
        val sent = hen.work.async { hen.messaging.sendDraft(drafts, "a dog") }
        advanceUntilIdle()
        val message = sent.await().single()
        hen.work.async { hen.messaging.recrop(message.id, item.id, null) }.also { advanceUntilIdle() }.await()
        for ((who, phone) in listOf("mine" to hen, "theirs" to dana)) {
            val there = phone.store.message(message.id)!!.media!!.items.single()
            assertEquals(item.takenAt, there.takenAt, "$who: when")
            assertTrue(there.hasPlace && there.latE7 == item.latE7 && there.lonE7 == item.lonE7, "$who: where")
        }
        hen.stop()
        dana.stop()
    }

    @Test
    fun aPictureSharedAgainGetsTheTimeAndPlaceItWasFirstSentWithout() = runTest {
        val (_, hen, dana) = paired()
        val preparer = hen.messaging.media.preparer as FakePreparer
        preparer.untimed = true
        val first = hen.work.async { hen.messaging.shareMedia("dana", listOf("a"), "") }.also { advanceUntilIdle() }.await().single()
        assertEquals(0, first.media!!.items.single().takenAt)
        preparer.untimed = false
        val again = hen.work.async { hen.messaging.shareMedia("dana", listOf("a"), "") }.also { advanceUntilIdle() }.await().single()
        assertEquals(1, preparer.asked.size, "shared again as the same item, nothing made again")
        val there = dana.store.message(again.id)!!.media!!.items.single()
        assertEquals(first.media!!.items.single().previews.map { it.blob }, there.previews.map { it.blob })
        assertEquals(1_790_000_000_000, there.takenAt)
        assertTrue(there.hasPlace && there.latE7 == 320_000_000)
        hen.stop()
        dana.stop()
    }

    @Test
    fun theSenderChoosesWhichPictureOfAGroupShowsFirst() = runTest {
        val (server, hen, dana) = paired()
        val message = hen.work.async { hen.messaging.shareMedia("dana", listOf("a", "b", "c"), "three") }.also { advanceUntilIdle() }.await().single()
        val (a, b, c) = message.media!!.items
        fun main(phone: MediaPhone) = phone.store.message(message.id)!!.media!!.items.let { items -> items[PictureGroups.of(items).single().main].id }
        fun order(phone: MediaPhone) = phone.store.message(message.id)!!.media!!.items.map { it.id }
        assertEquals(a.id, main(hen))
        assertEquals(a.id, main(dana))
        val previews = server.files.keys.toSet()

        // Hers isn't mine to choose in.
        assertFalse(dana.work.async { dana.messaging.showFirst(message.id, b.id) }.also { advanceUntilIdle() }.await())
        assertEquals(a.id, main(dana))

        assertTrue(hen.work.async { hen.messaging.showFirst(message.id, c.id) }.also { advanceUntilIdle() }.await())
        for (phone in listOf(hen, dana)) {
            assertEquals(c.id, main(phone))
            assertEquals(listOf(a.id, b.id, c.id), order(phone), "the order stays")
        }
        assertEquals("three", dana.store.message(message.id)!!.media!!.caption)
        assertEquals(previews, server.files.keys.toSet(), "nothing is made or uploaded again")

        // The first again: the last chosen wins, though the clock stands still.
        assertTrue(hen.work.async { hen.messaging.showFirst(message.id, a.id) }.also { advanceUntilIdle() }.await())
        assertEquals(a.id, main(hen))
        assertEquals(a.id, main(dana))
        assertTrue(hen.work.async { hen.messaging.showFirst(message.id, b.id) }.also { advanceUntilIdle() }.await())

        // Words above it, and a new crop, keep it; so does an edit from an app that knows nothing of it.
        hen.work.async { hen.messaging.setMediaText(message.id, b.id, "here") }.also { advanceUntilIdle() }.await()
        hen.work.async { hen.messaging.recrop(message.id, b.id, com.chencohen.ptt.messaging.CropContent(top = 1_000)) }.also { advanceUntilIdle() }.await()
        assertEquals(b.id, main(dana))
        val there = dana.store.message(message.id)!!
        assertEquals("here", there.media!!.items[1].text)
        dana.messaging.takeEdit("hen", null, mine = false, com.chencohen.ptt.messaging.EditContent(message.id, item = there.media!!.items[1].copy(text = "there", mainAt = 0)))
        assertEquals("there", dana.store.message(message.id)!!.media!!.items[1].text)
        assertEquals(b.id, main(dana))

        // Only its writer's edit counts: on hen's phone one that says it is dana's changes nothing.
        hen.messaging.takeEdit("dana", null, mine = false, com.chencohen.ptt.messaging.EditContent(message.id, item = c.copy(mainAt = Long.MAX_VALUE)))
        assertEquals(b.id, main(hen))

        // Shared again, it is a message of its own: its first shows first.
        val again = hen.work.async { hen.messaging.shareMedia("dana", listOf("a", "b"), "") }.also { advanceUntilIdle() }.await().single()
        assertEquals(listOf(0L, 0L), dana.store.message(again.id)!!.media!!.items.map { it.mainAt })
        hen.stop()
        dana.stop()
    }

    @Test
    fun theSenderChoosesASquareOrWholeBeforeAndAfterSending() = runTest {
        val (server, hen, dana) = paired()
        var drafts = emptyList<com.chencohen.ptt.messaging.TextMessage>()
        hen.work.async { drafts = hen.messaging.draftMedia("dana", listOf("a", "b")) }.also { advanceUntilIdle() }.await()
        val (a, b) = drafts.single().media!!.items
        val whole = com.chencohen.ptt.messaging.AttachmentContent.WHOLE
        val square = com.chencohen.ptt.messaging.AttachmentContent.SQUARE
        // Before sending: a whole, nothing for b, so each phone's switch decides there.
        assertTrue(ChatShape.canChoose(a))
        val message = hen.work.async { hen.messaging.sendDraft(drafts, "two", choices = PictureGroups.choices(ChatShape.choose(listOf(a, b), a.id, square = false, at = 5))) }.also { advanceUntilIdle() }.await().single()
        fun items(phone: MediaPhone) = phone.store.message(message.id)!!.media!!.items
        for (phone in listOf(hen, dana)) assertEquals(listOf(whole to 5L, 0 to 0L), items(phone).map { it.shape to it.shapeAt })
        val previews = server.files.keys.toSet()

        // Hers isn't mine to choose for, nor does an edit that says it is.
        assertFalse(dana.work.async { dana.messaging.setSquare(message.id, b.id, true) }.also { advanceUntilIdle() }.await())
        hen.messaging.takeEdit("dana", null, mine = false, com.chencohen.ptt.messaging.EditContent(message.id, item = items(hen)[0].copy(shape = square, shapeAt = Long.MAX_VALUE)))
        for (phone in listOf(hen, dana)) assertEquals(listOf(whole, 0), items(phone).map { it.shape })

        // After: for everyone, the last choice wins though the clock stands still, and nothing else changes.
        assertTrue(hen.work.async { hen.messaging.setSquare(message.id, a.id, true) }.also { advanceUntilIdle() }.await())
        for (phone in listOf(hen, dana)) assertEquals(listOf(square, 0), items(phone).map { it.shape })
        assertTrue(hen.work.async { hen.messaging.setSquare(message.id, a.id, false) }.also { advanceUntilIdle() }.await())
        assertTrue(hen.work.async { hen.messaging.setSquare(message.id, b.id, true) }.also { advanceUntilIdle() }.await())
        for (phone in listOf(hen, dana)) {
            assertEquals(listOf(whole, square), items(phone).map { it.shape })
            assertEquals("two", phone.store.message(message.id)!!.media!!.caption)
        }
        assertEquals(previews, server.files.keys.toSet(), "nothing is made or uploaded again")

        // Words from an app that knows nothing of it take nothing back, and an older choice that comes late neither.
        val there = items(dana)[0]
        dana.messaging.takeEdit("hen", null, mine = false, com.chencohen.ptt.messaging.EditContent(message.id, item = there.copy(text = "there", shape = 0, shapeAt = 0)))
        assertEquals("there" to whole, items(dana)[0].let { it.text to it.shape })
        dana.messaging.takeEdit("hen", null, mine = false, com.chencohen.ptt.messaging.EditContent(message.id, item = items(dana)[0].copy(shape = square, shapeAt = 1)))
        assertEquals(whole, items(dana)[0].shape)

        // Trimmed by hand there is nothing to choose.
        hen.work.async { hen.messaging.recrop(message.id, b.id, com.chencohen.ptt.messaging.CropContent(top = 1_000)) }.also { advanceUntilIdle() }.await()
        assertFalse(hen.work.async { hen.messaging.setSquare(message.id, b.id, false) }.also { advanceUntilIdle() }.await())
        // Shared again, it is a message of its own.
        val again = hen.work.async { hen.messaging.shareMedia("dana", listOf("a"), "") }.also { advanceUntilIdle() }.await().single()
        assertEquals(0 to 0L, dana.store.message(again.id)!!.media!!.items.single().let { it.shape to it.shapeAt })
        hen.stop()
        dana.stop()
    }

    @Test
    fun theSenderJoinsAndSplitsAGroupBeforeAndAfterSending() = runTest {
        val (_, hen, dana) = paired()
        // Before sending: a | b - c, c shows first.
        var drafts = emptyList<com.chencohen.ptt.messaging.TextMessage>()
        hen.work.async { drafts = hen.messaging.draftMedia("dana", listOf("a", "b", "c")) }.also { advanceUntilIdle() }.await()
        val (a, b, c) = drafts.single().media!!.items
        val chosen = PictureGroups.first(PictureGroups.flip(drafts.single().media!!.items, b.id, 5), c.id, 6)
        val message = hen.work.async { hen.messaging.sendDraft(drafts, "three", choices = PictureGroups.choices(chosen)) }.also { advanceUntilIdle() }.await().single()
        fun items(phone: MediaPhone) = phone.store.message(message.id)!!.media!!.items
        for (phone in listOf(hen, dana)) assertEquals(listOf(PictureGroup(1, 2, 2)), PictureGroups.of(items(phone)))

        // Hers isn't mine to turn, nor does an edit that says it is.
        assertFalse(dana.work.async { dana.messaging.groupPictures(message.id, mapOf(b.id to true)) }.also { advanceUntilIdle() }.await())
        hen.messaging.takeEdit("dana", null, mine = false, com.chencohen.ptt.messaging.EditContent(message.id, item = c, seams = listOf(com.chencohen.ptt.messaging.SeamContent(c.id, 2, Long.MAX_VALUE))))
        assertEquals(listOf(PictureGroup(1, 2, 2)), PictureGroups.of(items(hen)))

        // After: two seams at once, for everyone, the caption as it was.
        assertTrue(hen.work.async { hen.messaging.groupPictures(message.id, mapOf(b.id to true, c.id to false)) }.also { advanceUntilIdle() }.await())
        for (phone in listOf(hen, dana)) {
            assertEquals(listOf(PictureGroup(0, 1, 0)), PictureGroups.of(items(phone)))
            assertEquals("three", phone.store.message(message.id)!!.media!!.caption)
            assertEquals(listOf(a.id, b.id, c.id), items(phone).map { it.id })
        }
        // As it is: nothing to tell.
        val before = items(hen)
        assertTrue(hen.work.async { hen.messaging.groupPictures(message.id, mapOf(b.id to true, c.id to false)) }.also { advanceUntilIdle() }.await())
        assertEquals(before, items(hen))

        // Words written by an app that knows nothing of seams take none back.
        dana.messaging.takeEdit("hen", null, mine = false, com.chencohen.ptt.messaging.EditContent(message.id, item = items(dana)[2].copy(text = "there", together = 0, togetherAt = 0)))
        assertEquals("there", items(dana)[2].text)
        assertEquals(listOf(PictureGroup(0, 1, 0)), PictureGroups.of(items(dana)))

        // The middle one out: c was apart from it, and is from a too, on both phones; back, all is as it was.
        val was = items(hen).map { it.together to it.togetherAt }
        hen.work.async { hen.messaging.removeMediaItem(message.id, b.id) }.also { runCurrent() }.await()
        runCurrent()
        for (phone in listOf(hen, dana)) assertEquals(emptyList(), PictureGroups.of(items(phone)))
        assertTrue(hen.work.async { hen.messaging.undoRemoval(message.id, b.id) }.also { runCurrent() }.await())
        advanceUntilIdle()
        for (phone in listOf(hen, dana)) assertEquals(was, items(phone).map { it.together to it.togetherAt })
        hen.stop()
        dana.stop()
    }

    @Test
    fun onePictureTakenOutOfASentMessageIsGoneForThemAndFromTheServer() = runTest {
        val (server, hen, dana) = paired()
        val message = hen.work.async { hen.messaging.shareMedia("dana", listOf("a", "b"), "two") }.also { advanceUntilIdle() }.await().single()
        val (keep, gone) = message.media!!.items
        val shown = dana.work.async { dana.messaging.media.preview(message.id, gone.id) }
        advanceUntilIdle()
        assertNotNull(shown.await())
        val blobs = gone.previews.map { it.blob }
        assertTrue(blobs.all { it in server.files })
        assertTrue(hen.work.async { hen.messaging.removeMediaItem(message.id, gone.id) }.also { advanceUntilIdle() }.await())
        for (phone in listOf(hen, dana)) {
            val items = phone.store.message(message.id)!!.media!!.items
            assertEquals(listOf(keep.id), items.map { it.id })
            assertTrue(blobs.none { phone.files.read(it) != null }, "its previews are gone from the phone")
        }
        assertTrue(blobs.none { it in server.files }, "and from the server: the key alone opens nothing")
        assertEquals("two", dana.store.message(message.id)!!.media!!.caption)
        // The last one is deleting the message, not this.
        assertFalse(hen.work.async { hen.messaging.removeMediaItem(message.id, keep.id) }.also { advanceUntilIdle() }.await())
        hen.stop()
        dana.stop()
    }

    @Test
    fun aPictureTakenOutIsGoneForThemAtOnceAndUndoPutsItBack() = runTest {
        val (server, hen, dana) = paired()
        val message = hen.work.async { hen.messaging.shareMedia("dana", listOf("a", "b"), "two") }.also { advanceUntilIdle() }.await().single()
        val (keep, gone) = message.media!!.items
        val blobs = gone.previews.map { it.blob }
        assertTrue(hen.work.async { hen.messaging.removeMediaItem(message.id, gone.id) }.also { runCurrent() }.await())
        // Gone for dana at once; the server keeps it for the Undo's seconds.
        assertEquals(listOf(keep.id), dana.store.message(message.id)!!.media!!.items.map { it.id })
        assertTrue(blobs.all { it in server.files })
        assertTrue(hen.work.async { hen.messaging.undoRemoval(message.id, gone.id) }.also { advanceUntilIdle() }.await())
        for (phone in listOf(hen, dana)) assertEquals(listOf(keep.id, gone.id), phone.store.message(message.id)!!.media!!.items.map { it.id })
        assertTrue(blobs.all { it in server.files }, "kept on the server: put back, nothing to delete")
        assertNotNull(dana.work.async { dana.messaging.media.preview(message.id, gone.id) }.also { advanceUntilIdle() }.await(), "dana opens it again")
        hen.stop()
        dana.stop()
    }

    @Test
    fun deletingAMessageWhileItIsSendingStopsItAndRemovesWhatWentUp() = runTest {
        val (server, hen, dana) = paired()
        val preparer = hen.messaging.media.preparer as FakePreparer
        preparer.clipGate = kotlinx.coroutines.CompletableDeferred()
        val drafts = hen.work.async { hen.messaging.draftMedia("dana", listOf("a", "video1")) }.also { advanceUntilIdle() }.await()
        val id = drafts.single().id
        val previews = drafts.single().media!!.items.flatMap { it.previews }.map { it.blob }
        val sent = hen.work.async { hen.messaging.sendDraft(drafts, "") }
        advanceUntilIdle()
        assertTrue(previews.all { it in server.files }, "its previews went up while the clip is made")
        assertEquals(setOf(id), hen.messaging.mediaSends.value)

        // Deleted while it is still sending: it stops, never reaches dana, and doesn't come back.
        hen.work.async { hen.messaging.deleteMessage(id) }.also { runCurrent() }.await()
        advanceUntilIdle()
        sent.await()
        assertTrue(hen.messaging.mediaSends.value.isEmpty())
        assertTrue(hen.messaging.media.encoding.value.isEmpty())
        assertNull(hen.store.message(id), "it stays deleted")
        assertNull(dana.store.message(id)?.takeIf { !it.deleted }, "dana never got it")
        assertTrue(previews.none { it in server.files }, "what went up is removed from the server")
        assertEquals(0, preparer.clips)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aDraftsPreviewsAreDeletedFromTheServerWhenTheAppWasClosedWithIt() = runTest {
        val (server, hen, dana) = paired()
        val drafts = hen.work.async { hen.messaging.draftMedia("dana", listOf("a")) }.also { advanceUntilIdle() }.await()
        val previews = drafts.single().media!!.items.single().previews.map { it.blob }
        assertTrue(previews.all { it in server.files }, "they go up while the caption is written")
        // A picture sent, beside it, keeps its own.
        val sent = hen.work.async { hen.messaging.shareMedia("dana", listOf("b"), "") }.also { advanceUntilIdle() }.await().single()
        val kept = sent.media!!.items.single().previews.map { it.blob }

        // Android kills the app with the draft open; it starts again.
        hen.stop()
        val again = MediaPhone(server, "hen", this, 1, screen = 1440, was = hen)
        again.controller.start()
        advanceUntilIdle()
        assertTrue(previews.none { it in server.files }, "the draft's are gone from the server")
        assertTrue(kept.all { it in server.files }, "the sent message's stay")
        assertTrue(again.store.draftUploads().isEmpty())
        again.stop()
        dana.stop()
    }

    @Test
    fun undoingTheDeleteOfAMessageThatNeverWentPutsItBackForRetry() = runTest {
        val (_, hen, dana) = paired()
        val preparer = hen.messaging.media.preparer as FakePreparer
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        preparer.clipGate = gate
        val drafts = hen.work.async { hen.messaging.draftMedia("dana", listOf("video1")) }.also { advanceUntilIdle() }.await()
        val id = drafts.single().id
        val sent = hen.work.async { hen.messaging.sendDraft(drafts, "") }
        advanceUntilIdle()
        hen.work.async { hen.messaging.deleteMessage(id) }.also { runCurrent() }.await()
        runCurrent()
        assertEquals(1, hen.work.async { hen.messaging.undoDelete(listOf(id)) }.also { runCurrent() }.await())
        advanceUntilIdle()
        sent.await()
        assertEquals(MessageStatus.FAILED, hen.store.message(id)!!.status, "back, for Retry")
        assertNull(dana.store.message(id), "nothing went")
        gate.complete(Unit)
        hen.work.async { hen.messaging.retry(id) }.also { advanceUntilIdle() }.await()
        assertNotNull(dana.store.message(id)?.media?.items?.single()?.clip)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aDeletedMessageIsGoneForThemAtOnceAndUndoPutsItBack() = runTest {
        val (server, hen, dana) = paired()
        val message = hen.work.async { hen.messaging.shareMedia("dana", listOf("a"), "the sea") }.also { advanceUntilIdle() }.await().single()
        val blobs = message.media!!.items.single().previews.map { it.blob }
        assertTrue(hen.work.async { hen.messaging.deleteMessage(message.id) }.also { runCurrent() }.await())
        assertNull(hen.store.message(message.id))
        assertTrue(dana.store.message(message.id)!!.deleted, "a mark of the delete on dana's phone at once")
        assertTrue(blobs.all { it in server.files })
        assertEquals(1, hen.work.async { hen.messaging.undoDelete(listOf(message.id)) }.also { advanceUntilIdle() }.await())
        for (phone in listOf(hen, dana)) {
            val back = phone.store.message(message.id)!!
            assertFalse(back.deleted)
            assertEquals("the sea", back.media!!.caption)
        }
        assertTrue(blobs.all { it in server.files })
        // Deleted again, then Delete now: gone from the server without waiting for the Undo to pass.
        hen.work.async { hen.messaging.deleteMessage(message.id) }.also { runCurrent() }.await()
        assertTrue(blobs.all { it in server.files })
        hen.work.async { hen.messaging.deleteNow(listOf(message.id)) }.also { runCurrent() }.await()
        runCurrent()
        assertTrue(blobs.none { it in server.files })
        assertEquals(0, hen.work.async { hen.messaging.undoDelete(listOf(message.id)) }.also { advanceUntilIdle() }.await())
        hen.stop()
        dana.stop()
    }

    @Test
    fun aCropKeepsATenthAtLeast() {
        val c = com.chencohen.ptt.messaging.CropContent(top = 8_000, bottom = 5_000).clean()!!
        assertEquals(8_000, c.top)
        assertEquals(1_000, c.bottom)
        assertNull(com.chencohen.ptt.messaging.CropContent().clean(), "nothing trimmed and no point: no crop")
        assertEquals(0.5f to 0.25f, com.chencohen.ptt.messaging.CropContent(top = 2_000, bottom = 0, focusX = 5_000, focusY = 4_000, hasFocus = true).focusInCrop)
        // The sides too (zoomed in): a tenth of the width stays, and the point is placed within the kept part.
        val sides = com.chencohen.ptt.messaging.CropContent(left = 9_500, right = 2_000).clean()!!
        assertEquals(9_000, sides.left)
        assertEquals(0, sides.right)
        assertEquals(1_000, sides.keptWidth)
        val zoomed = com.chencohen.ptt.messaging.CropContent(left = 2_000, right = 4_000, focusX = 4_000, focusY = 5_000, hasFocus = true)
        assertEquals(0.5f, zoomed.focusInCrop.first)
        val item = com.chencohen.ptt.messaging.AttachmentContent(width = 4000, height = 3000, crop = zoomed)
        assertEquals(1600, item.shownWidth)
        assertEquals(3000, item.shownHeight)
    }

    @Test
    fun aSentCaptionIsEditedQuietly() = runTest {
        val (_, hen, dana) = paired()
        val sent = hen.work.async { hen.messaging.shareMedia("dana", listOf("a"), "the sea") }
        advanceUntilIdle()
        val message = sent.await().single()
        val edited = hen.work.async { hen.messaging.editText(message.id, " the red sea ") }
        advanceUntilIdle()
        assertTrue(edited.await())
        assertEquals("the red sea", hen.store.message(message.id)?.media?.caption)
        val there = dana.store.message(message.id)
        assertEquals("the red sea", there?.media?.caption, "the caption changes on their phone")
        assertNotNull(there?.editedAt)
        assertEquals(1, there?.media?.items?.size, "the pictures stay")
        val emptied = hen.work.async { hen.messaging.editText(message.id, "") }
        advanceUntilIdle()
        assertTrue(emptied.await(), "a caption may be taken off")
        assertEquals("", dana.store.message(message.id)?.media?.caption)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aChangedPreviewOnTheServerIsRefused() = runTest {
        val (server, hen, dana) = paired()
        val sent = hen.work.async { hen.messaging.shareMedia("dana", listOf("a"), "") }
        advanceUntilIdle()
        val message = sent.await().single()
        assertEquals("📷", message.body, "older apps see what it is")
        val item = message.media!!.items.single()
        val blob = PreviewSpec.pick(item.previews, 1080)!!.blob
        server.files[blob] = server.files[blob]!!.copyOf().also { it[3] = (it[3] + 1).toByte() }
        // Dana's phone fetched it as it came (its receipt waits for that): gone from her phone, it is fetched again.
        assertNotNull(dana.files.read(blob))
        dana.files.delete(blob)
        val picture = dana.work.async { dana.messaging.media.preview(message.id, item.id) }
        advanceUntilIdle()
        assertNull(picture.await())
        hen.stop()
        dana.stop()
    }
}

class MediaOriginalTest {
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

    private suspend fun TestScope.shared(hen: MediaPhone): Pair<String, String> {
        val sent = hen.work.async { hen.messaging.shareMedia("dana", listOf("a"), "") }
        advanceUntilIdle()
        val message = sent.await().single()
        return message.id to message.media!!.items.single().id
    }

    @Test
    fun aVideoGoesWithItsClipWhichTheOtherPhoneOpensAndGetsBackWhenTheServerLetItGo() = runTest {
        val (server, hen, dana) = paired()
        // Download videos at once is on by default (2026-12-04): dana turns it off for hen, so the clip waits until opened.
        dana.messaging.setTalkSettings(dana.messaging.talkSettings().copy(videosLater = setOf("hen")))
        val sent = hen.work.async { hen.messaging.shareMedia("dana", listOf("video1"), "") }
        advanceUntilIdle()
        val message = sent.await().single()
        val item = message.media!!.items.single()
        val clip = assertNotNull(item.clip, "the video's clip goes with it")
        assertEquals("video/mp4", clip.mime)
        assertTrue(clip.blob in server.files, "uploaded with the previews")
        val theirs = dana.store.message(message.id)!!.media!!.items.single()
        assertEquals(clip, theirs.clip)
        assertFalse(dana.messaging.media.hasClip(message.id, item.id))
        assertContentEquals("clip video1".encodeToByteArray(), clipOf(dana, message.id, item.id))
        assertTrue(dana.messaging.media.hasClip(message.id, item.id))

        // Let go on the server and on dana's phone: hen's phone puts the same sealed file back.
        val sealed = server.files.getValue(clip.blob)
        server.files.remove(clip.blob)
        dana.files.delete(clip.blob)
        assertContentEquals("clip video1".encodeToByteArray(), clipOf(dana, message.id, item.id))
        assertContentEquals(sealed, server.files[clip.blob])
    }

    @Test
    fun aPreviewTheServerRemovedIsPutBackByThePhoneThatSharedIt() = runTest {
        val (server, hen, dana) = paired()
        val (message, item) = shared(hen)
        val part = PreviewSpec.pick(hen.store.message(message)!!.media!!.items.single().previews, 1080)!!
        val sealed = server.files.getValue(part.blob)
        // Removed on the server to make room, and not on dana's phone (a new install, or cleared).
        server.files.remove(part.blob)
        dana.files.delete(part.blob)
        val got = dana.work.async { dana.messaging.media.preview(message, item) }
        advanceUntilIdle()
        assertNotNull(got.await(), "hen's phone put it back and dana opened it")
        assertContentEquals(sealed, server.files[part.blob], "the same sealed file, so the key in the message opens it")
        assertTrue("dana" in server.shares[part.blob].orEmpty())

        // Gone again at once: not asked again within the hour.
        server.files.remove(part.blob)
        dana.files.delete(part.blob)
        val again = dana.work.async { dana.messaging.media.preview(message, item) }
        advanceUntilIdle()
        assertNull(again.await(), "asked at most once an hour")
        assertNull(server.files[part.blob])
    }

    @Test
    fun openingAPictureFetchesItsUntouchedOriginalFromThePhoneThatSharedIt() = runTest {
        val (server, hen, dana) = paired()
        val (message, item) = shared(hen)
        val preparer = hen.messaging.media.preparer as FakePreparer
        assertEquals(0, preparer.opened, "nothing but previews went")

        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        val state = dana.messaging.media.originals.value["$message/$item"]
        assertTrue(state is OriginalState.Ready, "got $state")
        val blob = state.path.removePrefix("memory:")
        assertContentEquals(originalOf("a"), dana.files.originals[blob])
        // On the server: sealed, kept media_days, and not the picture's bytes.
        val onServer = assertNotNull(server.files[blob])
        assertEquals(MediaCrypto.sealedSize(originalOf("a").size.toLong()), onServer.size.toLong())
        assertEquals(true, server.kept[blob])

        // Opened again: here already, nothing asked. On hen's own phone: where it is.
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        assertEquals(1, preparer.opened)
        hen.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        assertEquals(OriginalState.Ready("content://media/a", local = true), hen.messaging.media.originals.value["$message/$item"])
        // No longer readable on hen's phone (the gallery's pass ended): said, not shown as ready.
        val kept = preparer.files.remove("content://media/a")!!
        hen.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        assertEquals(OriginalState.Unreadable, hen.messaging.media.originals.value["$message/$item"])
        assertTrue(hen.messaging.media.keeping(message, item)!!.sourceUnreadable)
        // Readable again (access to all photos given): ready, and told.
        preparer.files["content://media/a"] = kept
        hen.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        assertEquals(OriginalState.Ready("content://media/a", local = true), hen.messaging.media.originals.value["$message/$item"])
        assertEquals(HeldOriginal.SOURCE, dana.messaging.media.holdersOf(message, item).single { it.user == "hen" }.original)

        // Dana's cache cleared: fetched again from the server, without asking hen's phone.
        val opened = preparer.opened
        dana.messaging.media.clear(sent = false)
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        assertTrue(dana.messaging.media.originals.value["$message/$item"] is OriginalState.Ready)
        assertEquals(opened, preparer.opened)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aFileChangedOrGoneSinceItWasSharedDoesNotCome() = runTest {
        val (server, hen, dana) = paired()
        val (message, item) = shared(hen)
        val preparer = hen.messaging.media.preparer as FakePreparer
        val before = server.files.keys.toSet()
        preparer.files["content://media/a"] = originalOf("a").copyOf().also { it[100] = (it[100] + 1).toByte() }
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        assertEquals(OriginalState.Changed, dana.messaging.media.originals.value["$message/$item"])
        assertEquals(before, server.files.keys, "what was uploaded of it is deleted")

        preparer.files.remove("content://media/a")
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        assertEquals(OriginalState.Gone, dana.messaging.media.originals.value["$message/$item"])
        hen.stop()
        dana.stop()
    }

    @Test
    fun everyRequestForAnOriginalIsLoggedAndOnlyMineInThatChatAreAnswered() = runTest {
        val (_, hen, dana) = paired()
        val (message, item) = shared(hen)
        val preparer = hen.messaging.media.preparer as FakePreparer
        // Dana's own picture, to hen.
        val danas = dana.work.async { dana.messaging.shareMedia("hen", listOf("b"), "") }
        advanceUntilIdle()
        val theirs = danas.await().single()
        val opened = preparer.opened
        fun ask(chat: String, author: String, messageId: String, itemId: String) {
            hen.messaging.media.took(chat, author, 1, Content(mediaRequest = MediaRequestContent(messageId, itemId, MediaPart.ORIGINAL)))
        }
        ask("dana", "dana", "no-such-message", "x")
        ask("erin", "erin", message, item) // hen's picture to dana, asked for from another chat
        ask("dana", "dana", theirs.id, theirs.media!!.items.single().id) // dana's own, not hen's
        ask("dana", "dana", message, "no-such-item")
        advanceUntilIdle()
        assertEquals(opened, preparer.opened, "no file was read for a refused request")
        ask("dana", "dana", message, item)
        advanceUntilIdle()
        ask("dana", "dana", message, item)
        advanceUntilIdle()
        hen.messaging.deleteMessage(message)
        advanceUntilIdle()
        ask("dana", "dana", message, item)
        advanceUntilIdle()
        val log = hen.messaging.media.originalRequests()
        assertEquals(
            listOf(RequestResult.UNKNOWN, RequestResult.OTHER_CHAT, RequestResult.NOT_MINE, RequestResult.UNKNOWN, RequestResult.SENT, RequestResult.ON_SERVER, RequestResult.UNKNOWN),
            log.map { it.result },
        )
        assertEquals(listOf("dana", "erin", "dana", "dana", "dana", "dana", "dana"), log.map { it.user })
        assertEquals(6, hen.messaging.media.originalRequests("dana").size)
        hen.stop()
        dana.stop()
    }

    @Test
    fun eachPhoneTellsWhatItHoldsAndTheOnlyCopyIsKept() = runTest {
        val (_, hen, dana) = paired()
        val (message, item) = shared(hen)
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        val blob = (dana.messaging.media.originals.value["$message/$item"] as OriginalState.Ready).path.removePrefix("memory:")
        // Each phone told the chat what it holds: hen the shared file, dana a copy (in the cache: hen has the file).
        assertEquals(HeldOriginal.COPY, hen.messaging.media.holdersOf(message, item).single { it.user == "dana" }.original)
        assertEquals(HeldOriginal.SOURCE, dana.messaging.media.holdersOf(message, item).single { it.user == "hen" }.original)
        assertTrue(blob !in dana.files.keptOriginals)
        val info = assertNotNull(dana.messaging.mediaKeeping(message, item))
        assertEquals(HeldOriginal.SOURCE, info.peers.single { it.user == "hen" }.held)
        assertTrue(info.originalElsewhere)

        // Hen's file is deleted: hen's phone finds it, tells the chat, and dana's copy is now the only one: kept.
        (hen.messaging.media.preparer as FakePreparer).files.remove("content://media/a")
        hen.messaging.media.checkSources()
        advanceUntilIdle()
        assertEquals(HeldOriginal.NONE, dana.messaging.media.holdersOf(message, item).single { it.user == "hen" }.original)
        assertTrue(blob in dana.files.keptOriginals)
        assertEquals(HeldOriginal.KEPT, hen.messaging.media.holdersOf(message, item).single { it.user == "dana" }.original)

        // Clearing keeps it, the whole cache or the chat's.
        dana.messaging.media.clear(sent = false)
        assertNotNull(dana.files.originals[blob])
        val storage = dana.messaging.media.clearChat("hen")
        assertNotNull(dana.files.originals[blob])
        assertEquals(1, storage.onlyCount)
        assertEquals(0, storage.lost)
        assertEquals(1, hen.messaging.media.chatStorage("dana").let { if (it.lost == 0) 1 else 0 }, "dana's copy counts as the original")
        hen.stop()
        dana.stop()
    }

    @Test
    fun aPhoneTellsEveryPreviewAndTheClipItKeepsAndAnOldLineStillReads() = runTest {
        val (_, hen, dana) = paired()
        hen.messaging.shareAbout()
        dana.messaging.shareAbout()
        advanceUntilIdle()
        val sent = hen.work.async { hen.messaging.shareMedia("dana", listOf("video1"), "") }
        advanceUntilIdle()
        val message = sent.await().single()
        val item = message.media!!.items.single()
        assertEquals(listOf(1080, 1440), item.previews.map { it.width }.sorted(), "two previews and a clip")
        assertNotNull(item.clip)

        // Dana keeps the preview for her screen and the clip; she tells what she holds when asked.
        dana.work.async { dana.messaging.media.preview(message.id, item.id) }.also { advanceUntilIdle() }.await()
        clipOf(dana, message.id, item.id)
        hen.messaging.askHoldings(message.id, item.id)
        advanceUntilIdle()
        val hers = hen.messaging.media.holdersOf(message.id, item.id).single { it.user == "dana" }
        assertEquals(listOf(1080), hers.widths)
        assertEquals(1080, hers.previewWidth)
        assertEquals(true, hers.clip)
        val info = assertNotNull(hen.messaging.mediaKeeping(message.id, item.id))
        val peer = info.peers.single { it.user == "dana" }
        assertEquals(listOf(1080), peer.keptWidths)
        assertEquals(true, peer.keptClip)
        // Hen's phone keeps both previews it made and the clip.
        assertEquals(listOf(1080, 1440), info.parts.filter { !it.poster && !it.clip && it.here }.map { it.width }.sorted())
        assertTrue(info.parts.single { it.clip }.here)

        // A line kept by an older app (six fields) reads, with no widths and the clip not told; the peer falls back to its widest.
        hen.store.putMediaSource(message.id, "${item.id}#holders", "dana|1|2|1440|0|123")
        val old = hen.messaging.media.holdersOf(message.id, item.id).single()
        assertEquals(1440, old.previewWidth)
        assertEquals(emptyList(), old.widths)
        assertNull(old.clip)
        val oldPeer = assertNotNull(hen.messaging.mediaKeeping(message.id, item.id)).peers.single { it.user == "dana" }
        assertEquals(listOf(1440), oldPeer.keptWidths)
        assertNull(oldPeer.keptClip)
        hen.stop()
        dana.stop()
    }

    @Test
    fun theServersPartsAreAskedOneByOne() = runTest {
        val (server, hen, dana) = paired()
        hen.messaging.shareAbout()
        dana.messaging.shareAbout()
        advanceUntilIdle()
        val sent = hen.work.async { hen.messaging.shareMedia("dana", listOf("video1"), "") }
        advanceUntilIdle()
        val message = sent.await().single()
        val item = message.media!!.items.single()
        val clip = assertNotNull(item.clip)

        // Present: the previews and the clip, with the server's own sizes; no original was asked for yet.
        val first = hen.messaging.media.serverParts(message.id, item.id)
        assertEquals(1 + item.previews.size, first.size)
        assertTrue(first.none { it.kind == ServerPart.ORIGINAL })
        assertTrue(first.all { it.there == true })
        assertEquals(server.files.getValue(clip.blob).size.toLong(), first.single { it.kind == ServerPart.CLIP }.bytes)
        assertEquals(clip.height, first.single { it.kind == ServerPart.CLIP }.height)

        // Evicted: the server lets one go, and says gone with the part's own size.
        val preview = item.previews.first()
        server.files.remove(preview.blob)
        val after = hen.messaging.media.serverParts(message.id, item.id)
        val gone = after.single { it.kind == ServerPart.PREVIEW && it.width == preview.width }
        assertEquals(false, gone.there)
        assertEquals(preview.size, gone.bytes)
        assertTrue(after.filter { it !== gone }.all { it.there == true })

        // The original, once it went up for dana.
        dana.messaging.media.openOriginal(message.id, item.id)
        advanceUntilIdle()
        val uploaded = hen.messaging.media.serverParts(message.id, item.id).single { it.kind == ServerPart.ORIGINAL }
        assertEquals(true, uploaded.there)
        assertEquals(item.width, uploaded.width)
        assertTrue(uploaded.bytes > 0)
        hen.stop()
        dana.stop()
    }

    @Test
    fun theOriginalOnTheServerCountsAsKeptSomewhere() = runTest {
        val (_, hen, dana) = paired()
        val (message, item) = shared(hen)
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        // Hen's file is gone and no phone's report is known: only the server's copy is left.
        (hen.messaging.media.preparer as FakePreparer).files.remove("content://media/a")
        hen.messaging.media.checkSources()
        advanceUntilIdle()
        hen.store.removeMediaSource(message, "$item#holders")
        val info = assertNotNull(hen.messaging.mediaKeeping(message, item))
        assertNull(info.originalPath)
        assertTrue(info.originalOnServerUntil > hen.clock)
        assertTrue(info.originalElsewhere, "the server keeps the uploaded original")
        // A message whose original never went up has no such word.
        val other = hen.work.async { hen.messaging.shareMedia("dana", listOf("b"), "") }.also { advanceUntilIdle() }.await().single()
        hen.store.removeMediaSource(other.id, "${other.media!!.items.single().id}#holders")
        assertEquals(0L, assertNotNull(hen.messaging.mediaKeeping(other.id, other.media!!.items.single().id)).originalOnServerUntil)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aChatsStorageClearsWhatCanComeAgain() = runTest {
        val (_, hen, dana) = paired()
        val (message, item) = shared(hen)
        dana.messaging.media.preview(message, item)
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        val before = dana.messaging.media.chatStorage("hen")
        assertEquals(1, before.copiesCount)
        assertTrue(before.gotCount >= 1)
        val after = dana.messaging.media.clearChat("hen")
        assertEquals(0, after.copiesCount, "hen's phone has the file")
        assertEquals(0, after.gotCount, "the preview is still on the server")
        // Both come again.
        assertNotNull(dana.messaging.media.preview(message, item))
        hen.stop()
        dana.stop()
    }

    @Test
    fun theCacheKeepsToItsLimitByLastReadAndClearsWhenThePhoneRunsLow() = runTest {
        val (_, hen, dana) = paired()
        val shared = listOf("a", "b", "c").map { source ->
            val sent = hen.work.async { hen.messaging.shareMedia("dana", listOf(source), "") }
            advanceUntilIdle()
            sent.await().single().let { it.id to it.media!!.items.single().id }
        }
        for ((m, i) in shared) dana.messaging.media.preview(m, i)
        for ((m, i) in shared) dana.messaging.media.openOriginal(m, i)
        advanceUntilIdle()
        // The first picture's original opened again: read last now.
        dana.messaging.media.openOriginal(shared[0].first, shared[0].second)
        advanceUntilIdle()
        // Each part counted as 400 MB: 3 previews and 3 originals, 2.4 GB, within the default 10 GB.
        dana.files.claimedBytes = 400L shl 20
        assertEquals(6, dana.files.cached().size)
        assertEquals(0, dana.messaging.media.trimCache())
        // 1 GB: the previews go first (read longest ago), then the original of b, the longest unread one.
        dana.messaging.setTalkSettings(dana.messaging.state.value.talkSettings.copy(mediaCacheGb = 0))
        advanceUntilIdle()
        assertEquals(1, dana.messaging.state.value.talkSettings.mediaCacheGb, "1 GB at least")
        val left = dana.files.cached()
        assertEquals(2, left.size, "$left")
        assertTrue(left.all { it.original })
        assertNull(dana.messaging.media.originals.value["${shared[1].first}/${shared[1].second}"], "b's copy is gone")
        assertTrue(dana.messaging.media.originals.value["${shared[0].first}/${shared[0].second}"] is OriginalState.Ready)
        // Bigger now: c goes (a was read after it).
        dana.files.claimedBytes = 600L shl 20
        dana.messaging.media.trimCache()
        assertEquals(1, dana.files.cached().size, "within 1 GB again")
        assertTrue(dana.messaging.media.originals.value["${shared[0].first}/${shared[0].second}"] is OriginalState.Ready)
        // Under 2 GB free on the phone: all of it goes, and all of it comes again.
        dana.files.free = 1L shl 30
        dana.messaging.media.trimCache()
        assertTrue(dana.files.cached().isEmpty())
        for ((m, i) in shared) assertNotNull(dana.messaging.media.preview(m, i))
        // Turned off: kept again, however little is free.
        dana.messaging.setTalkSettings(dana.messaging.state.value.talkSettings.copy(clearCacheWhenLow = false, mediaCacheGb = 10))
        advanceUntilIdle()
        assertEquals(0, dana.messaging.media.trimCache())
        assertEquals(3, dana.files.cached().size)
        hen.stop()
        dana.stop()
    }

    @Test
    fun onWiFiAnOriginalGoesUpRightAfterSharingKeptForever() = runTest {
        val (server, hen, dana) = paired()
        // Upload my originals is off by default (2026-12-06, hen): turned on here.
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(uploadOriginals = true))
        hen.messaging.unmetered = { true }
        val (message, item) = shared(hen)
        val preparer = hen.messaging.media.preparer as FakePreparer
        assertEquals(1, preparer.opened, "read once, to upload it")
        val sent = hen.store.message(message)!!.media!!
        assertEquals(MediaContent.FOREVER, sent.keepDays, "kept on the server forever")
        for (part in sent.items.single().previews) assertEquals(true, server.kept[part.blob])
        val original = server.kept.keys.single { k -> sent.items.single().previews.none { it.blob == k } }
        // Dana opens it straight from the server: hen's phone isn't asked.
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        assertTrue(dana.messaging.media.originals.value["$message/$item"] is OriginalState.Ready)
        assertContentEquals(originalOf("a"), dana.files.originals[original])
        assertEquals(1, preparer.opened)
        assertTrue(hen.messaging.media.originalRequests().isEmpty(), "nothing was asked")
        // Off Wi-Fi: it waits, and goes once on Wi-Fi while charging (2026-12-06, hen).
        hen.messaging.unmetered = { false }
        hen.messaging.charging = { false }
        val (second, _) = hen.work.async { hen.messaging.shareMedia("dana", listOf("b"), "") }.let { advanceUntilIdle(); it.await().single().let { m -> m.id to m.media!!.items.single().id } }
        assertEquals(1, preparer.opened)
        assertEquals(WaitFor.WIFI or WaitFor.CHARGING, hen.messaging.media.waiting().single { it.messageId == second }.waitFor)
        hen.messaging.unmetered = { true }
        hen.messaging.media.conditionsChanged()
        advanceUntilIdle()
        assertEquals(1, preparer.opened, "on Wi-Fi, still not charging")
        hen.messaging.charging = { true }
        hen.messaging.media.conditionsChanged()
        advanceUntilIdle()
        assertEquals(2, preparer.opened)
        assertTrue(hen.messaging.media.waiting().isEmpty())
        // With Upload my originals off (the default) nothing goes by itself.
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(uploadOriginals = false))
        hen.work.async { hen.messaging.shareMedia("dana", listOf("c"), "") }.let { advanceUntilIdle(); it.await() }
        assertEquals(2, preparer.opened)
        assertTrue(hen.messaging.media.waiting().isEmpty(), "nothing waits: it goes only when someone asks")
        hen.stop()
        dana.stop()
    }

    /** Hen and Dana, their pictures' originals going up at once; [dana]: her app says it unpacks. Hen has heard from her. */
    private suspend fun TestScope.packing(dana: Boolean = true, test: suspend (FakeServer, MediaPhone, MediaPhone, FakePreparer) -> Unit) {
        val before = ContentCodec.myCaps
        try {
            ContentCodec.myCaps = ContentCodec.CAPS_SAID or if (dana) ContentCodec.CAPS_UNPACKS else 0
            val (server, hen, her) = paired()
            hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(uploadOriginals = true))
            hen.messaging.unmetered = { true }
            her.work.async { her.messaging.sendText("hen", "hi") }.let { advanceUntilIdle(); it.await() }
            val preparer = hen.messaging.media.preparer as FakePreparer
            preparer.packs = true
            test(server, hen, her, preparer)
            hen.stop()
            her.stop()
        } finally {
            ContentCodec.myCaps = before
        }
    }

    @Test
    fun aJpegOriginalGoesPackedAndComesOutTheSameFile() = runTest {
        packing { server, hen, dana, preparer ->
            val (message, item) = shared(hen)
            assertEquals(1, preparer.packed)
            val previews = hen.store.message(message)!!.media!!.items.single().previews.map { it.blob }
            val blob = server.kept.keys.single { it !in previews }
            assertEquals(MediaCrypto.sealedSize(originalOf("a").size.toLong() * 4 / 5), server.files.getValue(blob).size.toLong(), "the packed file is what went")
            dana.messaging.media.openOriginal(message, item)
            advanceUntilIdle()
            assertTrue(dana.messaging.media.originals.value["$message/$item"] is OriginalState.Ready)
            assertContentEquals(originalOf("a"), dana.files.originals[blob])

            // Fetched again after her cache was cleared: the same.
            dana.messaging.media.clear(sent = false)
            dana.files.deleteOriginal(blob)
            dana.messaging.media.openOriginal(message, item)
            advanceUntilIdle()
            assertContentEquals(originalOf("a"), dana.files.originals[blob])
        }
    }

    @Test
    fun aJpegGoesAsItIsToAnAppThatDoesntUnpackOrWhenItDoesntComeBackTheSame() = runTest {
        packing(dana = false) { server, hen, _, preparer ->
            val (message, _) = shared(hen)
            assertEquals(0, preparer.packed)
            val previews = hen.store.message(message)!!.media!!.items.single().previews.map { it.blob }
            assertEquals(MediaCrypto.sealedSize(originalOf("a").size.toLong()), server.files.getValue(server.kept.keys.single { it !in previews }).size.toLong())
        }
        packing { server, hen, dana, preparer ->
            preparer.packsBadly = true
            val (message, item) = shared(hen)
            assertEquals(1, preparer.packed, "packed, checked and left")
            val previews = hen.store.message(message)!!.media!!.items.single().previews.map { it.blob }
            val blob = server.kept.keys.single { it !in previews }
            assertEquals(MediaCrypto.sealedSize(originalOf("a").size.toLong()), server.files.getValue(blob).size.toLong())
            dana.messaging.media.openOriginal(message, item)
            advanceUntilIdle()
            assertContentEquals(originalOf("a"), dana.files.originals[blob])
        }
    }

    @Test
    fun aPackedOriginalGoesUpAgainAsItIsForAnAppThatDoesntUnpack() = runTest {
        packing { server, hen, dana, _ ->
            val (message, item) = shared(hen)
            // Dana went back to an older app, which says so with its next message and then asks.
            ContentCodec.myCaps = ContentCodec.CAPS_SAID
            dana.work.async { dana.messaging.sendText("hen", "older now") }.let { advanceUntilIdle(); it.await() }
            dana.messaging.media.openOriginal(message, item)
            advanceUntilIdle()
            // (The first copy, told packed, was enough for this test's Dana; an older app asks because it couldn't open it.)
            dana.messaging.media.took("hen", "hen", 1, Content())
            hen.messaging.media.took("dana", "dana", 1, Content(mediaRequest = MediaRequestContent(message, item, MediaPart.ORIGINAL)))
            advanceUntilIdle()
            val whole = MediaCrypto.sealedSize(originalOf("a").size.toLong())
            assertEquals(1, server.files.values.count { it.size.toLong() == whole }, "the JPEG as it is went up too")
        }
    }

    /**
     * With On Wi-Fi while charging an original someone asks for goes up with both, without asking its sharer (2026-12-06,
     * hen): the asker hears it waits, and gets it once the sharer's phone is on Wi-Fi and charging.
     */
    @Test
    fun aRequestedOriginalWaitsForWifiAndChargingThenComes() = runTest {
        val (_, hen, dana) = paired()
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(requestedOriginals = RequestedOriginals.WIFI_CHARGING))
        hen.messaging.unmetered = { false }
        hen.messaging.charging = { false }
        val asked = mutableListOf<Int>()
        hen.messaging.notifier = object : com.chencohen.ptt.messaging.MessageNotifier {
            override fun incoming(contact: com.chencohen.ptt.messaging.Contact, unread: List<com.chencohen.ptt.messaging.TextMessage>) {}
            override fun read(user: String) {}
            override fun originalsAsked(chat: String, chatName: String, waiting: List<WaitingUpload>, askMe: Boolean) {
                assertEquals(false, askMe)
                asked += waiting.size
            }
        }
        val (message, item) = shared(hen)
        val preparer = hen.messaging.media.preparer as FakePreparer
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        assertEquals(OriginalState.Waiting(WaitFor.WIFI or WaitFor.CHARGING), dana.messaging.media.originals.value["$message/$item"])
        assertEquals(0, preparer.opened)
        assertEquals(listOf("dana:1"), hen.messaging.media.waiting().single().askers)
        assertEquals(RequestResult.WAITING, hen.messaging.media.originalRequests().last().result)
        assertEquals(listOf(1), asked, "hen is told, quietly")

        hen.messaging.unmetered = { true }
        hen.messaging.charging = { true }
        hen.messaging.media.conditionsChanged()
        advanceUntilIdle()
        val state = dana.messaging.media.originals.value["$message/$item"]
        assertTrue(state is OriginalState.Ready, "got $state")
        assertContentEquals(originalOf("a"), dana.files.originals[state.path.removePrefix("memory:")])
        assertEquals(RequestResult.SENT, hen.messaging.media.originalRequests().last().result)
        assertEquals(listOf(1, 0), asked, "the notification goes")
        assertTrue(dana.messaging.media.onServer(message, item))
        hen.stop()
        dana.stop()
    }

    /**
     * By default Wi-Fi or a charger is enough, without asking the sharer (2026-12-22, hen); a phone saving its battery
     * waits for the charger even on Wi-Fi.
     */
    @Test
    fun aRequestedOriginalGoesOnWifiOrChargingByDefault() = runTest {
        for (case in listOf("wifi", "charger", "saving")) {
            val (_, hen, dana) = paired()
            hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(requestedOriginals = RequestedOriginals.WIFI_OR_CHARGING))
            hen.messaging.unmetered = { false }
            hen.messaging.setBattery(if (case == "saving") 10 else 50, false)
            advanceUntilIdle()
            val scheduled = mutableListOf<Boolean>()
            hen.messaging.scheduleOriginalUploads = { either -> scheduled += either }
            val (message, item) = shared(hen)
            val preparer = hen.messaging.media.preparer as FakePreparer
            dana.messaging.media.openOriginal(message, item)
            advanceUntilIdle()
            assertEquals(OriginalState.Waiting(EITHER_WAITS), dana.messaging.media.originals.value["$message/$item"], case)
            assertEquals(setOf(true), scheduled.toSet(), "$case: the runs for one of the two wait")
            assertTrue(hen.messaging.media.leftFor(either = true))
            assertFalse(hen.messaging.media.leftFor(either = false))
            assertEquals(0, preparer.opened)

            if (case == "charger") hen.messaging.setBattery(50, true)
            else {
                hen.messaging.unmetered = { true }
                hen.messaging.media.conditionsChanged()
            }
            advanceUntilIdle()
            if (case == "saving") {
                assertEquals(0, preparer.opened, "on Wi-Fi, saving battery")
                assertEquals(WaitFor.CHARGING or WaitFor.EITHER, hen.messaging.media.waiting().single().waitFor)
                assertTrue(hen.messaging.media.leftFor(either = true))
                hen.messaging.setBattery(16, true)
                advanceUntilIdle()
            }
            assertTrue(dana.messaging.media.originals.value["$message/$item"] is OriginalState.Ready, case)
            assertEquals(1, preparer.opened)
            assertFalse(hen.messaging.media.leftFor(either = true))
            hen.stop()
            dana.stop()
        }
    }

    /** "Ask me each time": the sharer chooses; Don't send tells the asker, and Cancel stops asking. */
    @Test
    fun askMeEachTimeWaitsForTheSharersAnswer() = runTest {
        val (_, hen, dana) = paired()
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(requestedOriginals = RequestedOriginals.ASK))
        hen.messaging.unmetered = { true }
        val (message, item) = shared(hen)
        val preparer = hen.messaging.media.preparer as FakePreparer
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        assertEquals(OriginalState.Waiting(WaitFor.ANSWER), dana.messaging.media.originals.value["$message/$item"], "on Wi-Fi, it still waits for hen")
        hen.messaging.media.answerRequests("dana", atOnce = false, decline = true)
        advanceUntilIdle()
        assertEquals(OriginalState.Declined, dana.messaging.media.originals.value["$message/$item"])
        assertEquals(RequestResult.DECLINED, hen.messaging.media.originalRequests().last().result)
        assertEquals(0, preparer.opened)

        // Asked again, then Cancel: hen's phone forgets the request.
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        assertEquals(1, hen.messaging.media.waiting().size)
        dana.messaging.media.cancelOriginal(message, item)
        advanceUntilIdle()
        assertTrue(hen.messaging.media.waiting().isEmpty())

        // Asked again, and hen says Send now: it comes.
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        hen.messaging.media.answerRequests("dana", atOnce = true, decline = false)
        advanceUntilIdle()
        assertTrue(dana.messaging.media.originals.value["$message/$item"] is OriginalState.Ready)
        assertEquals(1, preparer.opened)
        hen.stop()
        dana.stop()
    }

    /** An upload that broke off goes on from what the server has (2026-12-06, hen: "can be stopped and resume"). */
    @Test
    fun aBrokenUploadGoesOnFromWhatTheServerHas() = runTest {
        val (server, hen, dana) = paired()
        val (message, item) = shared(hen)
        val total = MediaCrypto.sealedSize(originalOf("a").size.toLong())
        server.breakUploadsAt = 100_000
        val before = server.putBytes
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        assertEquals(1, hen.messaging.media.waiting().size, "it waits to go on")

        server.breakUploadsAt = Long.MAX_VALUE
        hen.messaging.media.uploadPending()
        advanceUntilIdle()
        assertEquals(total, server.putBytes - before, "nothing sent twice")
        assertTrue(hen.messaging.media.waiting().isEmpty())
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        val state = dana.messaging.media.originals.value["$message/$item"]
        assertTrue(state is OriginalState.Ready, "got $state")
        assertContentEquals(originalOf("a"), dana.files.originals[state.path.removePrefix("memory:")])
        hen.stop()
        dana.stop()
    }

    @Test
    fun whatAnOriginalWaitsFor() {
        val default = UploadPolicy()
        assertEquals(WaitFor.NEVER, OriginalUploads.ahead(default, picture = false, unmetered = true, charging = true), "Upload my originals is off by default")
        assertEquals(0, OriginalUploads.ahead(default, picture = true, unmetered = false, charging = false), "a picture's goes at once by default")
        assertEquals(WaitFor.NEVER, OriginalUploads.ahead(default.copy(pictures = false), picture = true, unmetered = true, charging = true))
        assertTrue(com.chencohen.ptt.messaging.TalkSettings().uploadPictures, "on by default")
        assertTrue(com.chencohen.ptt.messaging.TalkSettings().sendPlaces, "everyone in the chat sees where, by default")
        val on = default.copy(ahead = true)
        assertEquals(WaitFor.CHARGING, OriginalUploads.ahead(on, picture = false, unmetered = true, charging = false))
        assertEquals(0, OriginalUploads.ahead(on.copy(wifiCharging = false), picture = false, unmetered = false, charging = false))
        val both = default.copy(requests = RequestedOriginals.WIFI_CHARGING)
        assertEquals(WaitFor.WIFI, OriginalUploads.requested(both, unmetered = false, charging = true, answered = false, now = false))
        // By default Wi-Fi or a charger is enough (2026-12-22, hen).
        assertEquals(RequestedOriginals.WIFI_OR_CHARGING, com.chencohen.ptt.messaging.TalkSettings().requestedOriginals)
        assertEquals(RequestedOriginals.WIFI_OR_CHARGING, PttSettings(MediaPrefs()).requestedOriginals)
        assertEquals(0, OriginalUploads.requested(default, unmetered = true, charging = false, answered = false, now = false))
        assertEquals(0, OriginalUploads.requested(default, unmetered = false, charging = true, answered = false, now = false))
        assertEquals(EITHER_WAITS, OriginalUploads.requested(default, unmetered = false, charging = false, answered = false, now = false))
        assertEquals(EITHER_WAITS, OriginalUploads.requested(default, false, true, answered = false, now = false, plugged = false), "a phone that doesn't tell its battery waits for Wi-Fi")
        assertEquals(0, OriginalUploads.requested(default.copy(requests = RequestedOriginals.AT_ONCE), false, false, answered = false, now = false))
        assertEquals(WaitFor.ANSWER, OriginalUploads.requested(default.copy(requests = RequestedOriginals.ASK), true, true, answered = false, now = false))
        assertEquals(WaitFor.WIFI, OriginalUploads.requested(default.copy(requests = RequestedOriginals.ASK), false, true, answered = true, now = false))
        assertEquals(0, OriginalUploads.requested(default, false, false, answered = false, now = true))
    }

    /**
     * By default a picture's original goes up at once, on any network, and opens for the other phone from the server;
     * a video's waits until someone asks (2026-12-11, hen).
     */
    @Test
    fun picturesOriginalsGoUpAtOnceVideosWait() = runTest {
        val (_, hen, dana) = paired()
        hen.messaging.setTalkSettings(hen.messaging.talkSettings().copy(uploadPictures = true, sendPlaces = false))
        assertFalse(hen.settings.sendPlaces, "kept")
        hen.messaging.unmetered = { false }
        advanceUntilIdle()
        val preparer = hen.messaging.media.preparer as FakePreparer
        val (message, item) = hen.work.async { hen.messaging.shareMedia("dana", listOf("a"), "") }
            .let { advanceUntilIdle(); it.await().single().let { m -> m.id to m.media!!.items.single().id } }
        advanceUntilIdle()
        assertEquals(1, preparer.opened, "the picture's original went up off Wi-Fi")
        assertTrue(hen.messaging.media.onServer(message, item), "it is on the server")
        hen.work.async { hen.messaging.shareMedia("dana", listOf("video1"), "") }.let { advanceUntilIdle(); it.await() }
        advanceUntilIdle()
        assertEquals(1, preparer.opened, "videos' originals wait")
        // With Hen's phone gone, Dana's opens the picture's original from the server.
        hen.stop()
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        val state = dana.messaging.media.originals.value["$message/$item"]
        assertTrue(state is OriginalState.Ready, "got $state")
        assertContentEquals(originalOf("a"), dana.files.originals[state.path.removePrefix("memory:")])
        dana.stop()
    }

    /**
     * A file Talk couldn't read again later is shared from a copy (2026-11-30, hen). Its original waits like any other
     * (2026-12-11, hen: "don't upload the original video by default"): the copy stays until someone asks for it, then it
     * goes up, the copy is deleted, and the original is read from the server from then on, by everyone.
     */
    @Test
    fun aTemporaryCopyWaitsLikeAnyOriginalAndIsDeletedOnceUp() = runTest {
        val (server, hen, dana) = paired()
        hen.messaging.unmetered = { false }
        val preparer = hen.messaging.media.preparer as FakePreparer
        val (message, item) = hen.work.async { hen.messaging.shareMedia("dana", listOf("copy1"), "") }
            .let { advanceUntilIdle(); it.await().single().let { m -> m.id to m.media!!.items.single().id } }
        advanceUntilIdle()
        assertEquals(0, preparer.opened, "not uploaded by itself: Upload my originals is off")
        assertTrue(preparer.dropped.isEmpty(), "the copy stays until its original is up")
        assertTrue(hen.messaging.media.waiting().isEmpty(), "nothing waits until someone asks")
        // Dana asks; it goes up (at once here: these phones send a requested original at once).
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        assertEquals(1, preparer.opened, "uploaded once asked")
        assertEquals(listOf("content://media/copy1"), preparer.dropped, "the copy is deleted once the server has it")
        assertNull(hen.store.mediaSource(message, item), "read from the server from now on")
        val sent = hen.store.message(message)!!.media!!
        assertTrue(server.kept.keys.any { k -> sent.items.single().previews.none { it.blob == k } }, "the original is on the server")
        assertEquals(1, server.onlyCopies.size, "the server is told it holds the only copy")
        assertTrue(sent.items.single().previews.none { it.blob in server.onlyCopies }, "only the original is the only copy")
        // Both phones open it from the server.
        hen.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        assertTrue(dana.messaging.media.originals.value["$message/$item"] is OriginalState.Ready)
        assertTrue(hen.messaging.media.originals.value["$message/$item"] is OriginalState.Ready)
        assertContentEquals(originalOf("copy1"), dana.files.originals.values.single())
        hen.stop()
        dana.stop()
    }

    @Test
    fun onTheServerListsMyItemsByChatAndDeletesThem() = runTest {
        val (server, hen, dana) = paired()
        hen.messaging.unmetered = { true }
        val (message, item) = hen.work.async { hen.messaging.shareMedia("dana", listOf("copy1"), "") }
            .let { advanceUntilIdle(); it.await().single().let { m -> m.id to m.media!!.items.single().id } }
        advanceUntilIdle()
        // Its original goes up once Dana asks for it (on Wi-Fi while charging), and its copy goes.
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        dana.messaging.media.clear(sent = false)
        val files = hen.messaging.media.serverFiles()
        val chat = files.chats.single()
        assertEquals("dana", chat.chat)
        val row = chat.items.single()
        assertEquals(message, row.messageId)
        assertEquals(item, row.itemId)
        assertEquals(ServerItem.PICTURE, row.kind)
        assertTrue(row.only, "its original is the only copy")
        assertTrue(row.blobs.size >= 2, "its previews and original are one row")
        assertEquals(files.bytes, row.bytes)
        assertTrue(dana.messaging.media.serverFiles().chats.isEmpty(), "only my own files")

        hen.messaging.media.deleteFromServer(row)
        assertTrue(row.blobs.none { it in server.files }, "deleted from the server")
        assertTrue(hen.messaging.media.serverFiles().chats.isEmpty())
        // Asked for again, the original is gone for good.
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        assertTrue(dana.messaging.media.originals.value["$message/$item"] is OriginalState.Gone)
        hen.stop()
        dana.stop()
    }

    @Test
    fun anOriginalThatIsntTheOneSharedIsThrownAway() = runTest {
        val (server, hen, dana) = paired()
        val (message, item) = shared(hen)
        // Hen's file changes after the original went up, sealed with the right key (anyone in the chat holds it).
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        val ready = dana.messaging.media.originals.value["$message/$item"] as OriginalState.Ready
        val blob = ready.path.removePrefix("memory:")
        val attachment = dana.store.message(message)!!.media!!.items.single()
        val other = ByteArray(originalOf("a").size) { 7 }
        val partKey = MediaCrypto.partKey(attachment.key, blob, MediaCrypto.Part.ORIGINAL)
        val chunks = MediaCrypto.chunkCount(other.size.toLong())
        server.files[blob] = (0 until chunks).fold(ByteArray(0)) { acc, i ->
            val from = (i * MediaCrypto.CHUNK).toInt()
            acc + MediaCrypto.sealChunk(partKey, blob, i, i == chunks - 1, other.copyOfRange(from, minOf(other.size, from + MediaCrypto.CHUNK)))
        }
        dana.messaging.media.clear(sent = false)
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        assertEquals(OriginalState.Changed, dana.messaging.media.originals.value["$message/$item"])
        assertTrue(dana.files.originals.isEmpty(), "not kept")
        hen.stop()
        dana.stop()
    }

    @Test
    fun everySealTakesANewBlobId() = runTest {
        val (_, hen, _) = paired()
        val sent = hen.work.async { hen.messaging.shareMedia("dana", listOf("a", "b", "c"), "") }
        advanceUntilIdle()
        val blobs = sent.await().flatMap { m -> m.media!!.items.flatMap { it.previews.map { p -> p.blob } } }
        assertEquals(blobs.size, blobs.toSet().size)
        hen.stop()
    }

    @Test
    fun anOriginalStreamsFromTheServerFromAnyByteWithoutBeingKept() = runTest {
        val (_, hen, dana) = paired()
        val (message, item) = shared(hen)
        // Fetched once, so the server has it; then cleared from dana's phone.
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        dana.messaging.media.clear(sent = false)
        assertTrue(dana.files.originals.isEmpty())
        val from = MediaCrypto.CHUNK + 1000L
        val stream = assertNotNull(dana.messaging.media.streamOriginal(message, item, from))
        val whole = originalOf("a")
        assertEquals(whole.size - from, stream.length)
        val got = dana.work.async {
            var out = ByteArray(0)
            while (true) out += stream.read() ?: break
            out
        }
        advanceUntilIdle()
        assertContentEquals(whole.copyOfRange(from.toInt(), whole.size), got.await())
        stream.close()
        assertTrue(dana.files.originals.isEmpty(), "nothing kept")
        assertTrue(dana.files.partials.isEmpty())
        hen.stop()
        dana.stop()
    }

    @Test
    fun aVideosClipStreamsFromAnyByteFromTheServerOrFromWhatIsKept() = runTest {
        val (_, hen, dana) = paired()
        val sent = hen.work.async { hen.messaging.shareMedia("dana", listOf("video1"), "") }
        advanceUntilIdle()
        val message = sent.await().single()
        val item = message.media!!.items.single()
        val whole = "clip video1".encodeToByteArray()
        suspend fun TestScope.streamed(from: Long): ByteArray {
            val stream = assertNotNull(dana.messaging.media.streamClip(message.id, item.id, from))
            assertEquals(whole.size - from, stream.length)
            val got = dana.work.async {
                var out = ByteArray(0)
                while (true) out += stream.read() ?: break
                out
            }
            advanceUntilIdle()
            return got.await().also { stream.close() }
        }
        // Not kept on dana's phone: read from the server as it plays.
        dana.messaging.media.clear(sent = false)
        assertContentEquals(whole.copyOfRange(3, whole.size), streamed(3))
        // Kept here: read from the sealed copy.
        clipOf(dana, message.id, item.id)
        assertContentEquals(whole, streamed(0))
        hen.stop()
        dana.stop()
    }

    @Test
    fun aPictureDeletedByItsSenderIsGoneForEveryone() = runTest {
        val (server, hen, dana) = paired()
        val (message, item) = shared(hen)
        dana.messaging.media.preview(message, item)
        dana.messaging.media.openOriginal(message, item)
        advanceUntilIdle()
        val parts = hen.store.message(message)!!.media!!.items.single().previews.map { it.blob }
        assertTrue(hen.messaging.deleteMessage(message))
        advanceUntilIdle()
        assertTrue(parts.none { it in server.files }, "its previews are gone from the server")
        assertTrue(dana.files.originals.isEmpty(), "dana's copy of the original is gone")
        assertTrue(parts.none { dana.files.has(it) }, "and the previews dana kept")
        assertNull(dana.store.message(message)?.media)
        assertNull(dana.messaging.media.originals.value["$message/$item"])
        hen.stop()
        dana.stop()
    }

    @Test
    fun aPictureSharedToAnotherChatIsStoredOnce() = runTest {
        val (server, hen, dana) = paired()
        val erin = MediaPhone(server, "erin", this, 3, screen = 1080)
        erin.controller.start()
        advanceUntilIdle()
        val (code, _) = hen.messaging.newPairCode()
        erin.messaging.pairWith(code, verified = true)
        advanceUntilIdle()
        assertTrue(hen.messaging.accept("erin"))
        advanceUntilIdle()

        val (toDana, danaItem) = shared(hen)
        dana.messaging.media.openOriginal(toDana, danaItem)
        advanceUntilIdle()
        val preparer = hen.messaging.media.preparer as FakePreparer
        val blobsBefore = server.files.keys.toSet()

        // The same picture to erin (picked again, so known by its size and SHA-256): the same sealed previews,
        // nothing made or uploaded again.
        val sent = hen.work.async { hen.messaging.shareMedia("erin", listOf("a"), "") }
        advanceUntilIdle()
        val toErin = sent.await().single()
        val erinItem = toErin.media!!.items.single()
        val first = hen.store.message(toDana)!!.media!!.items.single()
        assertEquals(first.previews.map { it.blob }, erinItem.previews.map { it.blob })
        assertTrue(erinItem.id != first.id)
        // Not dana's chat's item key: erin's message carries the key of each file it names, and only those.
        assertTrue(erinItem.key.isEmpty(), "the item key stays in dana's chat")
        assertTrue(erinItem.previews.all { it.key.size == MediaCrypto.KEY_BYTES })
        assertTrue(erin.store.message(toErin.id)!!.media!!.items.single().key.isEmpty())
        assertEquals(1, preparer.asked.size, "prepared once")
        assertEquals(blobsBefore, server.files.keys, "nothing new on the server")
        assertTrue(first.previews.all { "erin" in server.shares[it.blob].orEmpty() })
        assertNotNull(erin.messaging.media.preview(toErin.id, erinItem.id))
        val opened = preparer.opened

        // Erin's original is the one already on the server for dana: shared, not read from the file again.
        erin.messaging.media.openOriginal(toErin.id, erinItem.id)
        advanceUntilIdle()
        assertTrue(erin.messaging.media.originals.value["${toErin.id}/${erinItem.id}"] is OriginalState.Ready)
        assertEquals(opened, preparer.opened)
        assertEquals(blobsBefore, server.files.keys)
        assertContentEquals(originalOf("a"), erin.files.originals.values.single())

        // Deleted in dana's chat: gone for dana, still erin's.
        assertTrue(hen.messaging.deleteMessage(toDana))
        advanceUntilIdle()
        assertTrue(first.previews.all { it.blob in server.files }, "erin's chat still has them")
        assertTrue(first.previews.all { "dana" !in server.shares[it.blob].orEmpty() })
        assertTrue(first.previews.all { hen.files.has(it.blob) }, "hen's phone keeps what erin's message names")
        assertNull(dana.store.message(toDana)?.media)
        assertNotNull(erin.store.message(toErin.id)?.media)
        // A new crop in erin's chat: new previews with keys of their own, which dana's chat's key doesn't open.
        val crop = com.chencohen.ptt.messaging.CropContent(top = 1000, bottom = 9000)
        val recropped = assertNotNull(hen.work.async { hen.messaging.media.recrop(toErin.id, erinItem.id, crop) }.also { advanceUntilIdle() }.await())
        for (p in recropped.previews) {
            assertEquals(MediaCrypto.KEY_BYTES, p.key.size)
            val sealed = assertNotNull(server.files[p.blob])
            assertNull(MediaCrypto.openAll(MediaCrypto.partKey(first.key, p.blob, MediaCrypto.Part.PREVIEW), p.blob, sealed))
        }
        assertNotNull(erin.messaging.media.preview(toErin.id, erinItem.id))

        // And then in erin's: gone from the server.
        assertTrue(hen.messaging.deleteMessage(toErin.id))
        advanceUntilIdle()
        assertTrue(first.previews.none { it.blob in server.files })
        hen.stop()
        dana.stop()
        erin.stop()
    }
}

class PreviewSpecTest {
    @Test
    fun oneWidthPerScreenNoWiderThanThePicture() {
        assertEquals(listOf(1080, 1440), PreviewSpec.widths(listOf(1440, 1080, 1080), 4000))
        assertEquals(listOf(800), PreviewSpec.widths(listOf(1440, 1080), 800))
        assertEquals(listOf(1080), PreviewSpec.widths(emptyList(), 4000))
        assertEquals(listOf(1080, 1440, 2160), PreviewSpec.widths(listOf(720, 1080, 1440, 2160), 4000))
        assertEquals(3000, PreviewSpec.heightAt(4000, 3000, 4000))
        assertEquals(810, PreviewSpec.heightAt(4000, 3000, 1080))
    }

    @Test
    fun theOriginalIsOnTheServerUntilItsMessagesKeepDaysSay() {
        val day = MediaSharing.DAY
        // Never uploaded: no line.
        assertEquals(0L, MediaSharing.onServerUntil(0, MediaContent.FOREVER))
        // Kept for good (2026-11-28): no date (Info used to say 29 days from the upload).
        assertEquals(Long.MAX_VALUE, MediaSharing.onServerUntil(1_000, MediaContent.FOREVER))
        // Its own days, a day less to be safe; an older app's 0: the server's 30, a day less.
        assertEquals(1_000 + 6 * day, MediaSharing.onServerUntil(1_000, 7))
        assertEquals(1_000 + day, MediaSharing.onServerUntil(1_000, 1))
        assertEquals(1_000 + 29 * day, MediaSharing.onServerUntil(1_000, 0))
    }
}

/** Neither Wi-Fi nor a charger, one being enough. */
private const val EITHER_WAITS = WaitFor.WIFI or WaitFor.CHARGING or WaitFor.EITHER
