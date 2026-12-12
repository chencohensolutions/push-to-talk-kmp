package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.Group
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Together (2026-12-10, hen: "when i near Sharon and i push voice there is echo from her phone"; chose "Echo catch +
// quick picker"): two people next to each other don't play each other's voice.
class TogetherTest {
    /** hen pushes to testbot, ten packets, and lets go. */
    private suspend fun TestScope.push(hen: TalkPhone, to: String = "testbot"): String {
        hen.work.launch { hen.talk.press(to) }
        advanceUntilIdle()
        val id = hen.state.talk.own!!.clip
        hen.mic.say(0, 10)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        return id
    }

    /** A group of hen and testbot, both in it. */
    private suspend fun TestScope.group(hen: TalkPhone): String {
        val group = hen.messaging.groups.create("Bed and breakfast", null)
        hen.messaging.groups.invite(group.id, listOf("testbot"))
        advanceUntilIdle()
        return Group.chatOf(group.id)
    }

    @Test
    fun nextToEachOtherNeitherPhonePlaysTheOthersPushInAGroupButKeepsIt() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        val chat = group(hen)
        hen.messaging.setTogether(setOf("testbot"), TogetherEnd.OFF)
        advanceUntilIdle()
        assertEquals(setOf("testbot"), hen.state.together.keys)
        assertEquals(setOf("hen"), bot.state.together.keys, "told end to end: both ways")

        val id = push(hen, chat)
        assertTrue(bot.speaker.played.isEmpty(), "heard in person, not played")
        assertTrue(bot.host.notifiedWhy.isEmpty(), "nothing missed: no notice")
        assertEquals(HeardStatus.IN_PERSON, hen.state.talk.heard[id]?.get("testbot"))
        val kept = bot.chat(chat).single { it.id == id }
        assertNotNull(kept.clip, "kept, to play later")
        assertTrue(kept.read, "nothing waits unread")

        // Their phone ends it ("Play here"): both hear again.
        bot.messaging.endTogether("hen")
        advanceUntilIdle()
        assertTrue(hen.state.together.isEmpty())
        assertTrue(bot.state.together.isEmpty())
        push(hen, chat)
        assertEquals(1, bot.speaker.played.size)
        hen.stop()
        bot.stop()
    }

    // 2026-12-12, hen: "when i set that sharon is near me in a group i should be able to send her push in the private
    // one on one chat".
    @Test
    fun togetherInAGroupStillPlaysOurOneToOnePushes() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        group(hen)
        hen.messaging.setTogether(setOf("testbot"), TogetherEnd.OFF)
        advanceUntilIdle()
        assertTrue(bot.messaging.isTogether("hen"))

        val id = push(hen, "testbot")
        assertEquals(1, bot.speaker.played.size, "a one-to-one push plays as always")
        assertTrue(hen.state.talk.heard[id]?.get("testbot") != HeardStatus.IN_PERSON)
        assertTrue(hen.state.together.keys == setOf("testbot"), "still together in the group")
        assertTrue(TogetherRules.appliesIn(Group.chatOf("g1")))
        assertFalse(TogetherRules.appliesIn("testbot"))
        hen.stop()
        bot.stop()
    }

    @Test
    fun leavingTheWifiItBeganOnEndsItOnBothPhones() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        hen.messaging.setWifi("\"Home\"")
        bot.messaging.setWifi("\"Home\"")
        advanceUntilIdle()
        hen.messaging.setTogether(setOf("testbot"), TogetherEnd.WIFI)
        advanceUntilIdle()
        assertEquals("Home", hen.state.together["testbot"]?.wifi)
        assertEquals("Home", bot.state.together["hen"]?.wifi, "theirs watches their own Wi-Fi")
        assertTrue(bot.messaging.isTogether("hen"))

        bot.messaging.setWifi("\"Cafe\"")
        advanceUntilIdle()
        assertFalse(bot.messaging.isTogether("hen"))
        assertTrue(bot.state.together.isEmpty())
        assertTrue(hen.state.together.isEmpty(), "told: ended on both")
        hen.stop()
        bot.stop()
    }

    @Test
    fun twoHoursEndsByItself() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        hen.messaging.setTogether(setOf("testbot"), TogetherEnd.HOURS)
        advanceUntilIdle()
        assertTrue(bot.messaging.isTogether("hen"))
        hen.clock += TogetherRules.HOURS_MS + 1
        bot.clock += TogetherRules.HOURS_MS + 1
        assertFalse(hen.messaging.isTogether("testbot"), "over: their pushes play again")
        assertFalse(bot.messaging.isTogether("hen"))
        hen.stop()
        bot.stop()
    }

    @Test
    fun theRules() {
        val now = 1_000_000L
        // We leave this Wi-Fi, on none: two hours instead.
        val offWifi = TogetherRules.begin("sharon", TogetherEnd.WIFI, now, wifi = null)
        assertEquals(now + TogetherRules.FALLBACK_MS, offWifi.until)
        assertNull(offWifi.wifi)
        val onWifi = TogetherRules.begin("sharon", TogetherEnd.WIFI, now, wifi = "Home")
        assertTrue(TogetherRules.holds(onWifi, now + 10 * TogetherRules.HOURS_MS, "Home", wifiHidden = false))
        assertFalse(TogetherRules.holds(onWifi, now, "Cafe", wifiHidden = false))
        assertFalse(TogetherRules.holds(onWifi, now, null, wifiHidden = false), "off Wi-Fi: left it")
        assertTrue(TogetherRules.holds(onWifi, now, null, wifiHidden = true), "its name hidden: can't tell, holds")
        // What the other phone is told, and takes on its own Wi-Fi (or two hours when it is on none).
        val told = TogetherRules.told(onWifi, now)
        assertTrue(told.on && told.wifi && told.minutes == 0)
        assertEquals("Cafe", TogetherRules.taken("hen", told, now, "Cafe").wifi)
        assertEquals(now + TogetherRules.FALLBACK_MS, TogetherRules.taken("hen", told, now, null).until)
        val hours = TogetherRules.told(TogetherRules.begin("sharon", TogetherEnd.HOURS, now, "Home"), now)
        assertEquals(120, hours.minutes)
        assertEquals(now + 120 * 60_000L, TogetherRules.taken("hen", hours, now, "Home").until)
        // A wrong app's minutes are kept to a day.
        assertEquals(now + TogetherRules.LONGEST_MS, TogetherRules.taken("hen", TogetherContent(on = true, minutes = Int.MAX_VALUE), now, null).until)
        assertEquals(listOf("sharon", "yaakov"), TogetherRules.candidates(listOf("hen", "sharon", "yaakov", "sharon"), "hen"))
    }

    // The echo catch, on made-up speech: syllables of a voice (a pitch pulse through three formants), pauses between.

    private fun speech(seconds: Double, seed: Int): FloatArray {
        val r = Random(seed)
        val n = (seconds * 48_000).toInt()
        val out = FloatArray(n)
        var t = 0
        while (t < n) {
            val dur = (0.12 + r.nextDouble() * 0.15) * 48_000
            val gap = (if (r.nextDouble() < 0.2) 0.3 + r.nextDouble() * 0.4 else 0.05 + r.nextDouble() * 0.2) * 48_000
            val f0 = 110 + r.nextDouble() * 90
            val formants = doubleArrayOf(300 + r.nextDouble() * 600, 900 + r.nextDouble() * 1400, 2200 + r.nextDouble() * 1000)
            val st = Array(3) { DoubleArray(2) }
            var phase = 0.0
            for (i in 0 until dur.toInt()) {
                val k = t + i
                if (k >= n) break
                phase += f0 / 48_000
                val src = if (phase >= 1) { phase -= 1; 1.0 } else 0.0
                var y = 0.0
                for (f in 0 until 3) {
                    val w = 2 * PI * formants[f] / 48_000
                    val v = src + 2 * 0.97 * cos(w) * st[f][0] - 0.97 * 0.97 * st[f][1]
                    st[f][1] = st[f][0]
                    st[f][0] = v
                    y += v / (f + 1)
                }
                out[k] = (y * sin(PI * i / dur) * 600).toFloat()
            }
            t += (dur + gap).toInt()
        }
        return out
    }

    /** [voice] at the microphone, with [echo] of it [delayMs] later, and a little noise; what the catch answers. */
    private fun caught(voice: FloatArray, echo: Double, delayMs: Int, other: FloatArray? = null, seed: Int = 1): Int? {
        val r = Random(seed)
        val catch = EchoCatch()
        val frame = ShortArray(960)
        val d = delayMs * 48
        var i = 0
        while (i + 960 <= voice.size) {
            for (k in 0 until 960) {
                val j = i + k
                var v = voice[j] + r.nextDouble(-30.0, 30.0)
                if (echo > 0 && j >= d) v += voice[j - d] * echo
                if (other != null) v += other[j] * 0.3
                frame[k] = v.coerceIn(-32767.0, 32767.0).toInt().toShort()
            }
            catch.frame(frame)?.let { return it }
            i += 960
        }
        return null
    }

    @Test
    fun theEchoOfMyVoiceFromAPhoneNearbyIsCaughtAtItsLag() {
        var caught = 0
        for (seed in 1..6) {
            val lag = caught(speech(8.0, seed), echo = 0.3, delayMs = 400)
            if (lag != null) {
                caught++
                assertTrue(abs(lag - 400) <= 100, "about its lag: $lag")
            }
        }
        assertTrue(caught >= 4, "most voices: $caught of 6")
    }

    @Test
    fun noEchoOrAnotherVoiceIsNeverTakenForOne() {
        for (seed in 1..6) {
            assertNull(caught(speech(8.0, seed), echo = 0.0, delayMs = 0), "no echo, voice $seed")
            assertNull(caught(speech(8.0, seed), echo = 0.0, delayMs = 0, other = speech(8.0, seed + 100)), "a TV beside me, voice $seed")
        }
    }
}
