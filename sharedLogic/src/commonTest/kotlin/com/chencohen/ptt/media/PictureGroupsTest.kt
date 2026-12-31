package com.chencohen.ptt.media

import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.LiveContent
import com.chencohen.ptt.messaging.MediaContent
import com.chencohen.ptt.messaging.MediaKind
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class PictureGroupsTest {
    private val base = 1_790_000_000_000

    /** A picture taken [s] seconds after [base]; null: with no time of its own. */
    private fun pic(id: String, s: Long?, mainAt: Long = 0, kind: Int = MediaKind.IMAGE) =
        AttachmentContent(id = id, kind = kind, takenAt = if (s == null) 0 else base + s * 1_000, mainAt = mainAt)

    private fun ids(items: List<AttachmentContent>) = PictureGroups.of(items).map { g -> items.slice(g.places).map { it.id } }

    @Test
    fun picturesEachWithinTwoMinutesOfTheOneBeforeAreOneGroup() {
        // A chain: the last is five minutes after the first.
        assertEquals(listOf(listOf("a", "b", "c", "d")), ids(listOf(pic("a", 0), pic("b", 100), pic("c", 200), pic("d", 300))))
        // Two minutes to the second still are; a moment more isn't.
        assertEquals(listOf(listOf("a", "b")), ids(listOf(pic("a", 0), pic("b", 120))))
        assertEquals(emptyList(), ids(listOf(pic("a", 0), pic("b", 120).copy(takenAt = base + 120_001))))
    }

    @Test
    fun aGapStartsAnotherGroup() {
        val items = listOf(pic("a", 0), pic("b", 60), pic("c", 1_800), pic("d", 3_600), pic("e", 3_650), pic("f", 3_700))
        assertEquals(listOf(listOf("a", "b"), listOf("d", "e", "f")), ids(items))
        assertEquals(listOf(PictureGroup(0, 1, 0), PictureGroup(3, 5, 3)), PictureGroups.of(items))
        assertNull(PictureGroups.with(items, "c"), "one alone is no group")
        assertEquals(PictureGroup(3, 5, 3), PictureGroups.with(items, "e"))
        assertNull(PictureGroups.with(items, "gone"))
    }

    @Test
    fun whatHasNoTimeAndWhatIsNoPictureStandsAlone() {
        assertEquals(emptyList(), ids(emptyList()))
        assertEquals(emptyList(), ids(listOf(pic("a", 0))))
        assertEquals(emptyList(), ids(listOf(pic("a", null), pic("b", null))))
        assertEquals(listOf(listOf("c", "d")), ids(listOf(pic("a", 0), pic("b", null), pic("c", 10), pic("d", 20))))
        assertEquals(listOf(listOf("c", "d")), ids(listOf(pic("a", 0), pic("b", 5, kind = MediaKind.FILE), pic("c", 10), pic("d", 20))))
        // A video plays where it stands; it ends the group before it.
        assertEquals(listOf(listOf("a", "b")), ids(listOf(pic("a", 0), pic("b", 5), pic("v", 8, kind = MediaKind.VIDEO), pic("c", 10))))
        assertEquals(emptyList(), ids(listOf(pic("a", 0), pic("f", 5, kind = MediaKind.VIDEO).copy(live = LiveContent()))))
    }

    @Test
    fun theOrderIsTheMessagesOwn() {
        // Picked the newest first: still taken close together, and in the order they were sent.
        assertEquals(listOf(listOf("c", "b", "a")), ids(listOf(pic("c", 200), pic("b", 100), pic("a", 0))))
        // Two taken together with another between them aren't next to each other.
        assertEquals(emptyList(), ids(listOf(pic("a", 0), pic("x", 9_000), pic("b", 10))))
    }

    @Test
    fun theMainOneIsTheFirstUntilAnotherIsChosen() {
        assertEquals(0, PictureGroups.of(listOf(pic("a", 0), pic("b", 1), pic("c", 2))).single().main)
        assertEquals(2, PictureGroups.of(listOf(pic("a", 0), pic("b", 1), pic("c", 2, mainAt = 5))).single().main)
        // The latest chosen wins, the first too when it is chosen again.
        assertEquals(1, PictureGroups.of(listOf(pic("a", 0), pic("b", 1, mainAt = 9), pic("c", 2, mainAt = 5))).single().main)
        assertEquals(0, PictureGroups.of(listOf(pic("a", 0, mainAt = 12), pic("b", 1, mainAt = 9), pic("c", 2, mainAt = 5))).single().main)
        // Each group has its own.
        assertEquals(listOf(1, 3), PictureGroups.of(listOf(pic("a", 0), pic("b", 1, mainAt = 9), pic("c", 900, mainAt = 3), pic("d", 901, mainAt = 4))).map { it.main })
    }

    @Test
    fun theSenderJoinsAndSplitsWhateverTheTimesSay() {
        // a and b by their times; c an hour later; d with no time; e a video.
        val items = listOf(pic("a", 0), pic("b", 60), pic("c", 3_600), pic("d", null), pic("e", 3_601, kind = MediaKind.VIDEO), pic("f", 3_602))
        assertEquals(listOf(listOf("a", "b")), ids(items))
        val joined = PictureGroups.flip(PictureGroups.flip(items, "c", 10), "d", 11)
        assertEquals(listOf(listOf("a", "b", "c", "d")), ids(joined))
        assertEquals(AttachmentContent.JOINED to 10L, joined[2].together to joined[2].togetherAt)
        val split = PictureGroups.flip(joined, "b", 12)
        assertEquals(listOf(listOf("b", "c", "d")), ids(split))
        assertEquals(AttachmentContent.APART, split[1].together)
        // Turned back to what the times say, it is by time again, chosen after the last though the clock stands still.
        val back = PictureGroups.flip(split, "b", 12)
        assertEquals(AttachmentContent.BY_TIME to 13L, back[1].together to back[1].togetherAt)
        assertEquals(ids(joined), ids(back))
        // Nothing to turn: the first, beside a video, one that isn't there.
        for (id in listOf("a", "e", "f", "gone")) assertEquals(items, PictureGroups.flip(items, id, 5), id)
        assertEquals(listOf(false, true, true, true, false, false), items.indices.map { PictureGroups.hasSeam(items, it) })
        // What is so already isn't touched.
        assertEquals(items, PictureGroups.join(items, mapOf("b" to true, "c" to false, "d" to false), 5))
        // A choice this app doesn't know of is none.
        assertEquals(listOf(listOf("a", "b")), ids(listOf(pic("a", 0), pic("b", 60).copy(together = 9))))
    }

    @Test
    fun aGroupsMainPictureStaysWhereItIsAsGroupsChange() {
        val items = listOf(pic("a", 0), pic("b", 1), pic("c", 2, mainAt = 5), pic("d", 3))
        // Split before d: c is still the first group's; d stands alone. Split before c: a leads, c leads its own.
        assertEquals(listOf(PictureGroup(0, 2, 2)), PictureGroups.of(PictureGroups.flip(items, "d", 9)))
        assertEquals(listOf(PictureGroup(0, 1, 0), PictureGroup(2, 3, 2)), PictureGroups.of(PictureGroups.flip(items, "c", 9)))
        // The star: the last chosen, nothing for one alone or the main one itself.
        assertEquals(1, PictureGroups.of(PictureGroups.first(items, "b", 1)).single().main)
        assertEquals(items, PictureGroups.first(items, "c", 9))
        assertEquals(listOf(pic("x", 0)), PictureGroups.first(listOf(pic("x", 0)), "x", 9))
    }

    @Test
    fun whenOneIsTakenOutTheOnesAroundItKeepWhatWasChosen() {
        val times = listOf(pic("a", 0), pic("b", 100), pic("c", 200))
        assertEquals(listOf(pic("a", 0), pic("c", 200)), PictureGroups.without(times, "b"), "nobody chose: their times say")
        // a | b, b - c joined: c doesn't fall to a.
        val apart = listOf(pic("a", 0), pic("b", 10).copy(together = AttachmentContent.APART, togetherAt = 7), pic("c", 20))
        assertEquals(emptyList(), ids(PictureGroups.without(apart, "b")))
        // All joined, far apart in time: still one.
        val joined = listOf(pic("a", 0), pic("b", 9_000).copy(together = AttachmentContent.JOINED, togetherAt = 7), pic("c", 9_010), pic("d", 9_020))
        val rest = PictureGroups.without(joined, "b")
        assertEquals(listOf(listOf("a", "c", "d")), ids(rest))
        assertEquals(7, rest[1].togetherAt)
        assertEquals(listOf(listOf("b", "c", "d")), ids(PictureGroups.without(joined, "a")))
        assertEquals(joined, PictureGroups.without(joined, "gone"))
    }

    @Test
    fun aDraftsChoicesGoOnItsPicturesAsTheyAreByThen() {
        val items = listOf(pic("a", 0), pic("b", 9_000), pic("c", 9_001))
        val chosen = PictureGroups.choices(PictureGroups.first(PictureGroups.flip(items, "b", 3), "c", 4))
        // Cropped since: only what was chosen is put on.
        val later = items.map { it.copy(name = "new") }
        val sent = PictureGroups.chosen(later, chosen)
        assertEquals(listOf(PictureGroup(0, 2, 2)), PictureGroups.of(sent))
        assertEquals(listOf("new", "new", "new"), sent.map { it.name })
        assertEquals(items, PictureGroups.chosen(items, emptyMap()))
    }

    @Test
    fun aSmallPictureHasItsOwnShapeWithinReason() {
        fun shape(w: Int, h: Int) = PictureGroups.smallShape(pic("a", 0).copy(width = w, height = h))
        assertEquals(1.5f, shape(300, 200))
        assertEquals(0.75f, shape(300, 400))
        assertEquals(2.2f, shape(5_000, 500), "a panorama")
        assertEquals(0.5f, shape(500, 5_000), "a long screenshot")
        assertEquals(1f, shape(0, 0))
        fun reel(w: Int, h: Int) = PictureGroups.reelShape(pic("a", 0).copy(width = w, height = h))
        assertEquals(listOf(1.5f, 2.5f, 0.4f, 1f), listOf(reel(300, 200), reel(5_000, 500), reel(500, 5_000), reel(0, 0)))
    }

    @Test
    fun aPictureIsCutToTheFrameAroundItsPoint() {
        // A tall picture in a wide frame: its width fills, its height runs over by where its point is.
        assertEquals(PictureGroups.Cover(0f, -50f, 100f, 200f), PictureGroups.cover(100f, 100f, 0.5f, 0.5f, 0.5f))
        assertEquals(PictureGroups.Cover(0f, -100f, 100f, 200f), PictureGroups.cover(100f, 100f, 0.5f, 0.5f, 1f))
        assertEquals(PictureGroups.Cover(-100f, 0f, 200f, 100f), PictureGroups.cover(100f, 100f, 2f, 1f, 0.5f))
        assertEquals(PictureGroups.Cover(0f, 0f, 100f, 50f), PictureGroups.cover(100f, 50f, 2f, 0.2f, 0.9f), "its own shape: all of it")
    }

    /** An item as an app from before the main picture reads it (fewer fields). */
    @Serializable
    private data class OlderItem(@ProtoNumber(1) val id: String = "", @ProtoNumber(11) val takenAt: Long = 0, @ProtoNumber(20) val text: String = "")

    @Serializable
    private data class OlderMedia(@ProtoNumber(1) val id: String = "", @ProtoNumber(4) val items: List<OlderItem> = emptyList())

    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun anOlderAppReadsTheMessageAndItsMessagesHaveNoMainOne() {
        val sent = MediaContent(id = "m", items = listOf(pic("a", 0), pic("b", 1, mainAt = 7).copy(together = AttachmentContent.APART, togetherAt = 8, shape = AttachmentContent.WHOLE, shapeAt = 9)))
        val bytes = ProtoBuf.encodeToByteArray(MediaContent.serializer(), sent)
        assertEquals(sent, ProtoBuf.decodeFromByteArray(MediaContent.serializer(), bytes))
        assertEquals(OlderMedia("m", listOf(OlderItem("a", base), OlderItem("b", base + 1_000))), ProtoBuf { }.decodeFromByteArray(OlderMedia.serializer(), bytes))
        val older = ProtoBuf.encodeToByteArray(OlderMedia.serializer(), OlderMedia("m", listOf(OlderItem("a", base), OlderItem("b", base))))
        assertEquals(listOf(0L, 0L), ProtoBuf.decodeFromByteArray(MediaContent.serializer(), older).items.map { it.mainAt })
        assertNotEquals(pic("b", 1), pic("b", 1, mainAt = 7), "a new main picture is a change the rows see")
        assertNotEquals(pic("b", 1), pic("b", 1).copy(together = AttachmentContent.APART), "and a seam")
        assertNotEquals(pic("b", 1), pic("b", 1).copy(shape = AttachmentContent.SQUARE), "and a square")
    }
}
