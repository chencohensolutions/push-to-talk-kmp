package com.chencohen.ptt.media.live

import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.Clip
import com.chencohen.ptt.messaging.ClipKind
import com.chencohen.ptt.messaging.LiveContent
import com.chencohen.ptt.messaging.MediaContent
import com.chencohen.ptt.messaging.PreviewKind
import com.chencohen.ptt.messaging.ReplyRef
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.messaging.VoiceRef
import com.chencohen.ptt.messaging.toContent
import com.chencohen.ptt.messaging.toRef
import com.chencohen.ptt.talk.live.LiveTalker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveCommentsTest {
    private fun said(id: String, author: String?, at: Long, to: ReplyRef? = ReplyRef("film", "item"), body: String = id) =
        TextMessage(id, "group", outgoing = author == null, body = body, at = at, author = author, replyTo = to)

    @Test
    fun onlyTheFilmsRepliesAreItsCommentsOldestFirstInRuns() {
        val all = LiveComments.of(
            listOf(
                said("film", "dana", 0, null), said("c", "dana", 3), said("a", "dana", 1), said("b", "dana", 2),
                said("elsewhere", "omer", 4, ReplyRef("other")), said("plain", "omer", 5, null), said("gone", "omer", 6).copy(deleted = true),
                said("mine", null, 7), said("d", "omer", 8, ReplyRef("film", "item", "a")),
            ),
            "film",
        )
        assertEquals(listOf("a", "b", "c", "mine", "d"), all.map { it.id })
        assertEquals(listOf(true, false, false, true, true), all.map { it.first })
        assertEquals(listOf(false, false, true, true, true), all.map { it.last })
        assertTrue(all[3].mine)
        assertEquals(PreviewKind.TEXT, all[0].kind)
        assertEquals("dana", all[4].answers)
        assertNull(all[0].answers)
    }

    @Test
    fun theMessageThatWentWithTheFilmIsTheFirst() {
        fun film(caption: String, author: String? = "dana") = said("film", author, 5, null, body = caption.ifEmpty { "🎬" }).copy(media = MediaContent("film", 5, caption))
        val all = LiveComments.of(listOf(film("Noa is third"), said("a", "dana", 1), said("mine", null, 7)), "film")
        assertEquals(listOf("film", "a", "mine"), all.map { it.id })
        assertEquals("Noa is third", all[0].text)
        assertNull(all[0].answers)
        assertEquals(listOf(true, false, true), all.map { it.first })
        assertTrue(LiveComments.of(listOf(film("Noa is third", null)), "film").single().mine)
        assertEquals(emptyList(), LiveComments.of(listOf(film("")), "film"))
        assertEquals(emptyList(), LiveComments.of(listOf(film("Noa").copy(deleted = true)), "film"))
        assertEquals(emptyList(), LiveComments.of(listOf(film("Noa").copy(covered = true)), "film"))
    }

    @Test
    fun aPushIsNoComment() {
        val push = said("p", "dana", 1).copy(clip = Clip("p", "key", ClipKind.BURST, durationMs = 900))
        assertEquals(emptyList(), LiveComments.of(listOf(push), "film"))
    }

    @Test
    fun aPushsWordsAreACommentThatWasSpoken() {
        val words = said("w", "dana", 1).copy(voice = VoiceRef("clip", 900))
        val c = LiveComments.of(listOf(words, said("a", "dana", 2)), "film")
        assertEquals(listOf(true, false), c.map { it.spoken })
        assertEquals(PreviewKind.TEXT, c[0].kind)
    }

    @Test
    fun aPushGoesToTheFilmThatWasLiveWhileItWasSaid() {
        fun film(id: String, at: Long, ended: Long) = said(id, "dana", at, null).copy(media = MediaContent(id, at, "", items = listOf(AttachmentContent("photo"), AttachmentContent("item-$id", live = LiveContent(startedAt = at, endedAt = ended)))))
        val day = 24 * 3_600_000L
        val old = film("old", day, day + 5_000)
        assertNull(LiveComments.filmed(listOf(old, said("a", "dana", day + 6_000)), day + 6_000))
        assertEquals(ReplyRef("old", "item-old"), LiveComments.filmed(listOf(old), day + 4_000), "it ended while I spoke")
        assertEquals(ReplyRef("now", "item-now"), LiveComments.filmed(listOf(film("now", day + 7_000, 0), old), day + 8_000))
        assertNull(LiveComments.filmed(listOf(film("now", day, 0)), 2 * day), "a phone that died while filming")
        assertNull(LiveComments.filmed(listOf(film("now", day, 0).copy(deleted = true)), day + 1))
    }

    @Test
    fun theAnsweredCommentTravels() {
        val ref = ReplyRef("film", "item", "a")
        assertEquals(ref, ref.toContent().toRef())
        assertEquals("", ReplyRef("film", "item").toContent().toRef()!!.comment)
    }

    @Test
    fun theyGoAfterAQuietWhileAndTheNextBringsThemBack() {
        var v = CommentView().came("dana", 10_000)
        assertTrue(v.seen(10_000) && v.seen(24_999))
        assertFalse(v.seen(25_000))
        assertEquals(0, v.missed)
        v = v.came("omer", 40_000)
        assertTrue(v.seen(40_001))
    }

    @Test
    fun aTapOnThePictureSendsThemAwayButNotOneJustCome() {
        val v = CommentView().came("dana", 10_000)
        assertTrue(v.pictureTapped(10_500).seen(10_500))
        assertFalse(v.pictureTapped(11_500).seen(11_500))
        assertTrue(v.pictureTapped(11_500).came("omer", 12_000).seen(12_000))
        assertTrue(v.writing(true, 11_000).pictureTapped(13_000).seen(99_000))
    }

    @Test
    fun hiddenStaysHiddenAndTheButtonSaysWhoWrote() {
        var v = CommentView().came("dana", 10_000).button(12_000)
        assertTrue(v.hidden)
        assertFalse(v.seen(12_000))
        v = v.came("omer", 13_000).came("dana", 14_000)
        assertFalse(v.seen(14_000))
        assertEquals(2, v.missed)
        assertEquals("dana", v.from)
        v = v.button(15_000)
        assertFalse(v.hidden)
        assertTrue(v.seen(29_999))
        assertEquals(0, v.missed)
        assertNull(v.from)
    }

    @Test
    fun theButtonBringsBackWhatOnlyWentAway() {
        val v = CommentView().came("dana", 10_000).pictureTapped(12_000).button(13_000)
        assertFalse(v.hidden)
        assertTrue(v.seen(13_000))
    }

    @Test
    fun mineShowsForAMomentWhileHidden() {
        val v = CommentView(hidden = true).came("", 10_000)
        assertTrue(v.seen(12_000))
        assertFalse(v.seen(14_000))
        assertEquals(0, v.missed)
    }

    @Test
    fun writingWhileHiddenShowsThemOnlyMeanwhile() {
        val v = CommentView(hidden = true).writing(true, 10_000)
        assertTrue(v.seen(90_000))
        assertFalse(v.writing(false, 90_000).seen(90_001))
        assertTrue(CommentView().writing(true, 10_000).writing(false, 90_000).seen(90_001))
    }

    @Test
    fun scrolledBackNothingMovesUntilLeftAlone() {
        var v = CommentView().came("dana", 10_000).finger(true, 11_000).scrolled(true, 11_500).finger(false, 12_000)
        v = v.came("omer", 13_000)
        assertTrue(v.back)
        assertEquals(1, v.missed)
        assertTrue(v.tick(31_999).back)
        v = v.tick(32_000)
        assertFalse(v.back)
        assertEquals(0, v.missed)
        assertTrue(v.seen(46_999))
        // Back at the newest by hand.
        assertEquals(0, CommentView(back = true, missed = 3, from = "dana").scrolled(false, 5_000).missed)
    }

    @Test
    fun aFingerRestingAtTheNewestMissesNothingOnceLifted() {
        val v = CommentView().came("dana", 10_000).finger(true, 11_000).came("omer", 12_000)
        assertEquals(1, v.missed)
        assertEquals(0, v.finger(false, 13_000).missed)
        assertTrue(v.finger(false, 13_000).seen(27_999))
    }

    @Test
    fun theBubbleIsMoreSolidOverABrightPicture() {
        assertEquals(CommentShade(0.1f, 0.55f), CommentShade.over(0f))
        val bright = CommentShade.over(1f)
        assertEquals(0.4f, bright.deeper, 0.001f)
        assertEquals(0.75f, bright.alpha, 0.001f)
    }

    private fun talker(user: String, video: Boolean) = LiveTalker(user, 1, "clip-$user", 0, handsFree = false, handsFreeSince = 0, urgent = false, video = video)

    @Test
    fun theFirstPictureIsLargeAndKeepsItsPlace() {
        val p = LivePushes()
        val dana = talker("dana", true)
        val omer = talker("omer", true)
        val noa = talker("noa", false)
        val adi = talker("adi", false)
        assertEquals("noa", p.of(listOf(noa)).large!!.user)
        assertEquals("dana", p.of(listOf(noa, dana)).large!!.user)
        var c = p.of(listOf(omer, noa, dana, adi))
        assertEquals("dana", c.large!!.user)
        assertEquals(listOf("noa", "omer"), c.small.map { it.user })
        assertEquals(1, c.more)
        p.choose(omer.identity)
        c = p.of(listOf(omer, noa, dana, adi))
        assertEquals("omer", c.large!!.user)
        assertEquals("omer", p.of(listOf(omer, noa)).large!!.user)
        assertEquals("noa", p.of(listOf(noa)).large!!.user)
        assertNull(p.of(emptyList()).large)
    }
}
