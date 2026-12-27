package com.chencohen.ptt.backup

import com.chencohen.ptt.media.MediaCrypto
import com.chencohen.ptt.media.MediaPhone
import com.chencohen.ptt.messaging.CropContent
import com.chencohen.ptt.messaging.FakeServer
import com.chencohen.ptt.messaging.MessagingController
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.talk.ClipCrypto
import com.chencohen.ptt.talk.ClipRecords
import com.chencohen.ptt.talk.pairedPhones
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okio.ByteString.Companion.toByteString
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JournalBackupTest {
    private val link = assertNotNull(JournalLink.parse("ptt://journal?code=GOOD&id=JOURNAL&key=aa&address=203.0.113.9%3A56398&user=hen"))

    private suspend fun TestScope.paired(): Triple<FakeServer, MediaPhone, MediaPhone> {
        val server = FakeServer()
        val hen = MediaPhone(server, "hen", this, 1, 1080)
        val dana = MediaPhone(server, "dana", this, 2, 1440)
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

    private suspend fun TestScope.share(from: MediaPhone, to: String, vararg sources: String, caption: String = ""): TextMessage {
        val sent = from.work.async { from.messaging.shareMedia(to, sources.toList(), caption) }
        advanceUntilIdle()
        return assertNotNull(from.store.message(sent.await().single().id))
    }

    private fun TestScope.connect(controller: MessagingController) {
        controller.connectJournal(link)
        advanceUntilIdle()
    }

    @Test
    fun nothingIsAskedWithoutAJournalAndEverythingOnceConnected() = runTest {
        val (server, hen, dana) = paired()
        val backup = server.backupOf("hen")
        val picture = share(hen, "dana", "a", caption = "look")
        val video = share(dana, "hen", "video1")
        assertTrue(backup.asked.isEmpty(), "no key leaves the phone")

        connect(hen.controller)
        assertTrue(hen.controller.currentBackup.connected)
        assertEquals(2, backup.asked.size)
        val a = backup.asked.first { it.messageId == picture.id }
        val item = picture.media!!.items.single()
        val preview = item.previews.maxBy { it.width }
        assertEquals("${picture.id}/${preview.blob}", a.id)
        assertEquals(BackupFile.Kind.PHOTO, a.kind)
        assertEquals("a.jxl", a.fileName)
        assertEquals("look", a.caption)
        assertTrue(a.mine)
        assertEquals("dana" to "hen", a.chat to a.from)
        assertEquals("a.jpg", a.previewOf?.fileName)
        assertEquals(item.size, a.previewOf?.size)
        // The key opens that one file as it is on the server, and isn't the message's.
        assertContentEquals("preview a ${preview.width}".encodeToByteArray(), MediaCrypto.openAll(a.key, a.blob, server.files.getValue(a.blob)))
        assertFalse(a.key.contentEquals(item.key))

        val v = backup.asked.first { it.messageId == video.id }
        assertEquals(BackupFile.Kind.VIDEO to "video1.mp4", v.kind to v.fileName)
        assertFalse(v.mine)
        assertEquals("dana", v.from)
        assertContentEquals("clip video1".encodeToByteArray(), MediaCrypto.openAll(v.key, v.blob, server.files.getValue(v.blob)))
        // Dana connected nothing.
        assertTrue(server.backupOf("dana").asked.isEmpty())
        hen.stop()
        dana.stop()
    }

    @Test
    fun aNewPictureGoesByItselfAndItsOriginalLater() = runTest {
        val (server, hen, dana) = paired()
        val backup = server.backupOf("hen")
        connect(hen.controller)
        hen.settings.uploadPictures = false
        val m = share(hen, "dana", "a")
        assertEquals(listOf(m.id), backup.asked.map { it.messageId })
        assertEquals(1, hen.controller.currentBackup.waiting)
        backup.saveAll()

        // Dana opens the original: it is on the server now, and goes at the next look.
        dana.messaging.media.openOriginal(m.id, m.media!!.items.single().id)
        advanceUntilIdle()
        hen.controller.refreshBackup()
        advanceUntilIdle()
        assertEquals(2, backup.asked.size)
        val original = backup.asked[1]
        assertEquals("a.jpg" to null, original.fileName to original.previewOf)
        val opened = assertNotNull(MediaCrypto.openAll(original.key, original.blob, server.files.getValue(original.blob)))
        assertEquals(backup.asked[0].previewOf?.sha256, opened.toByteString().sha256().hex())
        // Nothing twice.
        backup.saveAll()
        hen.controller.refreshBackup()
        advanceUntilIdle()
        assertEquals(2, backup.asked.size)
        assertEquals(2 to 0, hen.controller.currentBackup.let { it.status?.saved to it.waiting })
        hen.stop()
        dana.stop()
    }

    @Test
    fun aVoiceMessageGoesWithItsOwnKey() = runTest {
        val (server, hen, dana) = pairedPhones()
        connect(hen.controller)
        hen.work.launch { hen.talk.startVoice("dana") }
        advanceUntilIdle()
        hen.mic.say(0, 50)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        val m = hen.chat("dana").single()
        val asked = server.backupOf("hen").asked.single()
        assertTrue(asked.voice)
        assertEquals(m.clip?.id, asked.blob)
        assertContentEquals(Base64.decode(m.clip!!.key), asked.key)
        assertTrue(asked.fileName.startsWith("Voice message ") && asked.fileName.endsWith(".opus"), asked.fileName)
        hen.stop()
        dana.stop()
    }

    @Test
    fun privateDeletedAndUnsentMessagesStayOutAndACropIsAPictureOfItsOwn() = runTest {
        val (_, hen, dana) = paired()
        val m = share(hen, "dana", "a")
        val files = BackupFiles(me = { "hen" }, nameOf = { it }, partKey = hen.messaging.media::keyOf, original = { _, _ -> null })
        assertEquals(1, files.of(m).size)
        assertTrue(files.of(m.copy(secret = true)).isEmpty())
        assertTrue(files.of(m.copy(deleted = true)).isEmpty())
        assertTrue(files.of(m.copy(status = com.chencohen.ptt.messaging.MessageStatus.PENDING)).isEmpty())
        val media = m.media!!
        val item = media.items.single()
        val cropped = m.copy(media = media.copy(items = listOf(item.copy(crop = CropContent(top = 1000, bottom = 1000)))))
        assertNull(files.of(cropped).single().previewOf)
        // A name the server would refuse is made one it takes.
        val odd = files.of(m.copy(media = media.copy(items = listOf(item.copy(name = "x\n/" + "é".repeat(400) + ".jpg"))))).single()
        assertTrue(odd.fileName.encodeToByteArray().size <= 300 && odd.fileName.endsWith(".jxl"), odd.fileName)
        assertEquals("Talk 20260921_141320.jxl", files.of(m.copy(media = media.copy(items = listOf(item.copy(name = ""))))).single().fileName)
        hen.stop()
        dana.stop()
    }

    @Test
    fun whatTheServerWontTakeDoesntHoldTheRestAndWhatIsGoneIsAskedAgainLater() = runTest {
        val (server, hen, dana) = paired()
        val backup = server.backupOf("hen")
        val sent = listOf("a", "b", "c", "d").map { share(hen, "dana", it) }
        val blobs = sent.map { m -> m.media!!.items.single().previews.maxBy { it.width }.blob }
        backup.refused += blobs[1]
        backup.answers[blobs[2]] = BackupFileState.GONE
        connect(hen.controller)
        assertEquals(listOf(blobs[0], blobs[2], blobs[3]), backup.asked.map { it.blob })
        assertNull(hen.controller.currentBackup.error)

        backup.answers.clear()
        hen.controller.refreshBackup()
        advanceUntilIdle()
        assertEquals(3, backup.asked.size, "too soon")
        hen.clock += 11 * 60_000L
        hen.controller.refreshBackup()
        advanceUntilIdle()
        assertEquals(blobs[2], backup.asked.last().blob)
        assertEquals(4, backup.asked.size)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aFullServerGetsTheRestWhenThereIsRoom() = runTest {
        val (server, hen, dana) = paired()
        val backup = server.backupOf("hen")
        repeat(3) { share(hen, "dana", "p$it") }
        backup.most = 2
        connect(hen.controller)
        assertEquals(2, backup.asked.size)
        assertNull(hen.controller.currentBackup.error)
        assertTrue(hen.controller.currentBackup.toAsk > 0)
        backup.saveAll()
        hen.controller.refreshBackup()
        advanceUntilIdle()
        assertEquals(3, backup.asked.map { it.id }.distinct().size)
        assertEquals(0, hen.controller.currentBackup.toAsk)
        hen.stop()
        dana.stop()
    }

    @Test
    fun disconnectingStopsItAndConnectingAgainAsksForWhatWaited() = runTest {
        val (server, hen, dana) = paired()
        val backup = server.backupOf("hen")
        val m = share(hen, "dana", "a")
        connect(hen.controller)
        hen.controller.disconnectJournal()
        advanceUntilIdle()
        assertFalse(hen.controller.currentBackup.connected)
        share(hen, "dana", "b")
        assertEquals(listOf(m.id), backup.asked.map { it.messageId })
        connect(hen.controller)
        assertEquals(3, backup.asked.size, "the first, forgotten with the connection, and the one since")

        hen.controller.pauseBackup(true)
        advanceUntilIdle()
        assertTrue(hen.controller.currentBackup.status!!.paused)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aLinkThatDoesntWorkSaysSoAndAnOlderServerIsLeftAlone() = runTest {
        val (server, hen, dana) = paired()
        hen.controller.connectJournal(JournalLink("ptt://journal?code=OLD", "hen", "JOURNAL"))
        advanceUntilIdle()
        assertEquals(BackupError.OLD_LINK, hen.controller.currentBackup.error)
        assertFalse(hen.controller.currentBackup.busy)
        hen.controller.clearBackupError()
        assertNull(hen.controller.currentBackup.error)

        server.backupOf("dana").status = null
        dana.controller.refreshBackup()
        advanceUntilIdle()
        assertTrue(dana.controller.currentBackup.unsupported)
        assertNull(dana.controller.currentBackup.error)
        hen.stop()
        dana.stop()
    }

    /** After the app starts again, what was asked for isn't asked again, and what is saved by now is known. */
    @Test
    fun anAppStartedAgainGoesOn() = runTest {
        val (server, hen, dana) = paired()
        val backup = server.backupOf("hen")
        share(hen, "dana", "a")
        connect(hen.controller)
        hen.stop()
        advanceUntilIdle()
        backup.saveAll()
        val again = MediaPhone(server, "hen", this, 1, 1080, was = hen)
        again.controller.start()
        advanceTimeBy(30_000)
        advanceUntilIdle()
        assertEquals(1, backup.asked.size)
        assertEquals(1, again.controller.currentBackup.status?.saved)
        assertEquals(BackupFileState.SAVED, again.store.backupMarks().values.single().state)
        again.stop()
        dana.stop()
    }

    /**
     * The Talk server opens voice messages for the user's own Journal: the same key, id and sound seal to the same file in
     * its `TestTheAppsFormat` (backup/open_test.go). Change both together.
     */
    @Test
    fun theServerOpensAVoiceMessageSealedHere() {
        val key = ByteArray(32) { it.toByte() }
        val clip = "000102030405060708090a0b0c0d0e0f"
        fun record(index: Int, last: Boolean, packets: List<ByteArray>) =
            ClipRecords.record(index, last, ClipCrypto.seal(key, clip, index, last, packets))
        fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }
        val file = record(0, false, listOf(bytes(0xf8, 1, 2), bytes(0xf8, 3))) + record(1, true, listOf(bytes(0xf8, 4, 5, 6)))
        assertEquals("d9da289aaeb4f9b42b471ea3d00dd93747cb062f117d0b74f9a40551e9b5f7ba", file.toByteString().sha256().hex())
    }
}
