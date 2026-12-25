package com.chencohen.ptt.media

import com.chencohen.ptt.media.GallerySave.From
import com.chencohen.ptt.media.GallerySave.Saved
import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.MediaKind
import com.chencohen.ptt.messaging.PartContent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GallerySaveTest {
    private val picture = AttachmentContent(id = "p", kind = MediaKind.IMAGE, previews = listOf(PartContent(blob = "b")))
    private val video = AttachmentContent(id = "v", kind = MediaKind.VIDEO, clip = PartContent(blob = "c"))
    private val here = OriginalState.Ready("/files/original")

    @Test
    fun theBestThereIsIsSaved() {
        assertEquals(From.PREVIEW, GallerySave.from(picture, null))
        assertEquals(From.PREVIEW, GallerySave.from(video, OriginalState.Asking))
        assertEquals(From.ORIGINAL, GallerySave.from(video, here))
        assertEquals(From.STREAM, GallerySave.from(video, OriginalState.Streaming("m", "v", 5)))
    }

    @Test
    fun aVideoWithoutItsOriginalIsOffered() {
        assertTrue(GallerySave.offered(video, null, mine = false))
        assertTrue(GallerySave.offered(video, OriginalState.Failed, mine = false))
    }

    @Test
    fun aFilmStillFilmedAndAFileAreNot() {
        assertNull(GallerySave.from(video.copy(clip = PartContent(blob = "c", growing = true)), null))
        assertFalse(GallerySave.offered(AttachmentContent(id = "f", kind = MediaKind.FILE), here, mine = false))
    }

    @Test
    fun mineFromTheGalleryIsThereAlready() {
        assertFalse(GallerySave.offered(picture, null, mine = true))
        assertFalse(GallerySave.offered(picture, OriginalState.Ready("content://media/external/images/media/7", local = true), mine = true))
        assertFalse(GallerySave.offered(picture, OriginalState.Ready("content://0@media/external/images/media/7", local = true), mine = true))
        assertTrue(GallerySave.offered(picture, OriginalState.Ready("/files/shared/copy.jpg", local = true), mine = true))
        assertTrue(GallerySave.offered(picture, OriginalState.Unreadable, mine = true))
    }

    @Test
    fun aSavedPreviewGivesWayToTheOriginal() {
        assertFalse(GallerySave.isSaved(Saved.NO, picture, null))
        assertTrue(GallerySave.isSaved(Saved.PREVIEW, picture, OriginalState.Asking))
        assertFalse(GallerySave.isSaved(Saved.PREVIEW, picture, here))
        assertTrue(GallerySave.isSaved(Saved.ORIGINAL, picture, null))
    }
}
