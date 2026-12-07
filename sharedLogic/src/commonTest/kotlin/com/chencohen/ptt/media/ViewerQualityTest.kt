package com.chencohen.ptt.media

import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.MediaKind
import com.chencohen.ptt.messaging.PartContent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ViewerQualityTest {
    private val video = AttachmentContent(
        id = "v", kind = MediaKind.VIDEO, width = 3840, height = 2160, size = 280_000_000,
        clip = PartContent(width = 1920, height = 1080), poster = PartContent(width = 1920, height = 1080),
    )
    private val picture = AttachmentContent(id = "p", kind = MediaKind.IMAGE, width = 4000, height = 3000, previews = listOf(PartContent(width = 1920, height = 1440)))

    @Test
    fun aReceivedVideoPlaysItsPreviewAndOffersTheOriginal() {
        assertEquals(ViewerQuality.Preview("1080p", offer = true), ViewerQuality.of(video, null, outgoing = false, offerVideos = true))
        // Mine, or with Get original videos at once on: not offered.
        assertEquals(ViewerQuality.Preview("1080p", offer = false), ViewerQuality.of(video, null, outgoing = true, offerVideos = true))
        assertEquals(ViewerQuality.Preview("1080p", offer = false), ViewerQuality.of(video, null, outgoing = false, offerVideos = false))
    }

    @Test
    fun theOriginalComingThenHere() {
        assertEquals(ViewerQuality.Coming(null), ViewerQuality.of(video, OriginalState.Asking, false, true))
        assertEquals(ViewerQuality.Coming(37), ViewerQuality.of(video, OriginalState.Coming(106, 280), false, true))
        assertEquals(ViewerQuality.Original("4K", streamed = false), ViewerQuality.of(video, OriginalState.Ready("/x.mp4"), false, true))
        assertEquals(ViewerQuality.Original("4K", streamed = true), ViewerQuality.of(video, OriginalState.Streaming("m", "v", 1), false, true))
        assertNull(ViewerQuality.of(video, OriginalState.Failed, false, true))
        // Not on the server (2026-12-06): Ask for it, then it waits on the sharer's phone.
        assertEquals(ViewerQuality.Preview("1080p", offer = true, ask = true), ViewerQuality.of(video, null, false, true, onServer = false))
        assertEquals(ViewerQuality.Asked(WaitFor.WIFI), ViewerQuality.of(video, OriginalState.Waiting(WaitFor.WIFI), false, true))
    }

    @Test
    fun aPictureNamesItsPreview() {
        assertEquals(ViewerQuality.Preview("1440p", offer = false), ViewerQuality.of(picture, null, false, true))
        assertEquals(ViewerQuality.Original("4K", false), ViewerQuality.of(picture, OriginalState.Ready("/x.jpg"), false, true))
        assertNull(ViewerQuality.of(picture.copy(kind = MediaKind.FILE), null, false, true))
    }

    @Test
    fun labels() {
        assertEquals("4K", ViewerQuality.label(2160, 3840))
        assertEquals("1080p", ViewerQuality.label(1920, 1080))
        assertEquals("720p", ViewerQuality.label(1280, 720))
        assertEquals("320 × 240", ViewerQuality.label(320, 240))
        assertEquals("", ViewerQuality.label(0, 0))
    }
}
