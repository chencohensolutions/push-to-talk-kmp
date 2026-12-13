package com.chencohen.ptt.talk

import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A media stream from 0 to 15, with what was set on it. */
internal class FakeVolume(var now: Int = 0, var dnd: Boolean = false, var music: Boolean = false) : TalkVolume {
    val sets = mutableListOf<Int>()
    override fun level() = now
    override fun max() = 15
    override fun set(level: Int) {
        sets += level
        now = level
    }
    override fun changeable() = !dnd
    override fun othersPlaying() = music
}

class TalkLoudnessTest {
    private class Saved { var share: Double? = null }

    private fun loudness(v: FakeVolume, on: Boolean = true, share: Double = TalkLoudness.DEFAULT_SHARE, saved: Saved = Saved()) =
        TalkLoudness({ v }, { on }, { share }, { saved.share = it })

    @Test
    fun theTalkVolumeIsSetWhileHeardThenTheOldOneComesBack() {
        val v = FakeVolume(now = 3)
        val l = loudness(v)
        l.begin()
        assertEquals(12, v.now, "80% of 15")
        l.begin()
        l.end()
        assertEquals(3, v.now)
        assertEquals(listOf(12, 3), v.sets)
        l.end()
        assertEquals(listOf(12, 3), v.sets, "ended once")
    }

    @Test
    fun aHigherVolumeIsSetExactlyToTheTalkVolumeToo() {
        val v = FakeVolume(now = 15)
        val l = loudness(v, share = 0.4)
        l.begin()
        assertEquals(6, v.now)
        l.end()
        assertEquals(15, v.now)
    }

    @Test
    fun aMutedPhoneIsHeardAndMutedAgain() {
        val v = FakeVolume(now = 0)
        val l = loudness(v, share = 0.0)
        l.begin()
        assertEquals(1, v.now, "never set to 0")
        l.end()
        assertEquals(0, v.now)
    }

    @Test
    fun theVolumeKeysMeanwhileSaveANewTalkVolume() {
        val v = FakeVolume(now = 5)
        val saved = Saved()
        val l = loudness(v, saved = saved)
        l.begin()
        v.now = 9 // the keys, while hen's push plays
        l.end()
        assertEquals(0.6, saved.share)
        assertEquals(5, v.now, "the volume from before comes back")
    }

    @Test
    fun untouchedNothingIsSaved() {
        val v = FakeVolume(now = 5)
        val saved = Saved()
        val l = loudness(v, saved = saved)
        l.begin()
        l.end()
        assertEquals(null, saved.share)
    }

    @Test
    fun offOrDoNotDisturbChangesNothing() {
        val off = FakeVolume(now = 4)
        loudness(off, on = false).apply { begin(); end() }
        val dnd = FakeVolume(now = 4, dnd = true)
        loudness(dnd).apply { begin(); end() }
        assertEquals(emptyList(), off.sets)
        assertEquals(emptyList(), dnd.sets)
    }

    @Test
    fun musicPlayingLeavesTheVolumeAlone() {
        // Sharon's music, 2026-12-06: the media volume is the music's too, so raising it made the music loud.
        val v = FakeVolume(now = 4, music = true)
        val l = loudness(v)
        l.begin()
        v.music = false
        l.end()
        assertEquals(emptyList(), v.sets)
    }

    @Test
    fun theOldVolumeComesBackEvenIfThePhoneCantBeChangedAnyMore() {
        // Raised on screen, then a talk session (or Do Not Disturb) began before the push ended.
        val v = FakeVolume(now = 3)
        val saved = Saved()
        val l = loudness(v, saved = saved)
        l.begin()
        assertEquals(12, v.now)
        v.dnd = true
        l.end()
        assertEquals(3, v.now)
        assertEquals(null, saved.share)
    }

    @Test
    fun overlappingPushesKeepItUpUntilTwoSecondsAfterTheLast() = runTest {
        val v = FakeVolume(now = 2)
        val l = loudness(v)
        val dimmer = TalkDuck(backgroundScope, { null }, { l.begin() }, { l.end() })
        dimmer.heard("hen-burst-1")
        dimmer.heard("testbot-burst-2")
        assertEquals(12, v.now)
        dimmer.quiet("hen-burst-1")
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(12, v.now, "testbot still talking")
        dimmer.quiet("testbot-burst-2")
        advanceTimeBy(1_500)
        runCurrent()
        assertEquals(12, v.now, "within the 2 s")
        advanceTimeBy(600)
        runCurrent()
        assertEquals(2, v.now)
        assertEquals(listOf(12, 2), v.sets)
    }

    @Test
    fun levelsRoundAndStayInRange() {
        assertEquals(12, TalkLoudness.levelFor(0.8, 15))
        assertEquals(15, TalkLoudness.levelFor(1.5, 15))
        assertEquals(1, TalkLoudness.levelFor(-1.0, 15))
        assertTrue(TalkLoudness.levelFor(0.8, 25) == 20)
    }

    /** The call stream, 1 to 7, the one talk plays on by default. */
    private class FakeStream(var now: Int) : TalkStream {
        val sets = mutableListOf<Int>()
        override fun level() = now
        override fun max() = 7
        override fun set(level: Int) {
            sets += level
            now = level
        }
    }

    private class UrgentVolume(val stream: FakeStream?, now: Int = 3) : TalkVolume by FakeVolume(now) {
        override fun urgentStream(): TalkStream? = stream
    }

    @Test
    fun anUrgentPushRaisesTheVolumeTalkPlaysOnToFullThenItComesBack() {
        val call = FakeStream(now = 2)
        val l = TalkLoudness({ UrgentVolume(call) }, { false }, { 0.8 }, {}, { TalkLoudness.DEFAULT_URGENT_SHARE })
        l.urgent()
        assertEquals(emptyList(), call.sets, "nothing heard yet")
        l.begin()
        l.urgent()
        assertEquals(7, call.now, "full")
        l.urgent()
        assertEquals(listOf(7), call.sets, "once per stretch")
        l.end()
        assertEquals(2, call.now, "back")
    }

    @Test
    fun anUrgentPushNeverLowersAndFollowsTheUsersLevel() {
        val call = FakeStream(now = 6)
        var share: Double? = 0.5
        val l = TalkLoudness({ UrgentVolume(call) }, { false }, { 0.8 }, {}, { share })
        l.begin()
        l.urgent()
        assertEquals(emptyList(), call.sets, "6 of 7 is over half already")
        l.end()
        call.now = 1
        l.begin()
        l.urgent()
        assertEquals(4, call.now, "half of 7")
        l.end()
        assertEquals(1, call.now)
        share = null
        l.begin()
        l.urgent()
        l.end()
        assertEquals(listOf(4, 1), call.sets, "off: left alone")
    }

    @Test
    fun anUrgentPushOnTheMediaVolumeComesBackBeforeTheTalkVolume() {
        val media = FakeVolume(now = 3)
        val stream = object : TalkStream {
            override fun level() = media.level()
            override fun max() = media.max()
            override fun set(level: Int) = media.set(level)
        }
        val v = object : TalkVolume by media {
            override fun urgentStream(): TalkStream = stream
        }
        val saved = Saved()
        val l = TalkLoudness({ v }, { true }, { 0.8 }, { saved.share = it }, { 1.0 })
        l.begin()
        assertEquals(12, media.now)
        l.urgent()
        assertEquals(15, media.now)
        l.end()
        assertEquals(listOf(12, 15, 12, 3), media.sets)
        assertEquals(null, saved.share, "the urgent raise isn't a new Talk volume")
    }

    @Test
    fun theVolumeToldIsAPercent() {
        assertEquals(0, com.chencohen.ptt.messaging.TalkHeardContent.percent(null))
        assertEquals(1, com.chencohen.ptt.messaging.TalkHeardContent.percent(0.0))
        assertEquals(43, com.chencohen.ptt.messaging.TalkHeardContent.percent(3.0 / 7))
        assertEquals(100, com.chencohen.ptt.messaging.TalkHeardContent.percent(1.0))
    }
}
